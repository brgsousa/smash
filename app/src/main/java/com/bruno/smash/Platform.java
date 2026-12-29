package com.bruno.smash;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Build;
import android.net.wifi.WifiManager;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.InputFilter;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.view.View;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.Toast;

import java.io.*;

/** Integração com o Android. A versão de PC fornece outra implementação. */
abstract class Platform extends Activity {
    static final boolean DESKTOP = false;
    SharedPreferences prefs;
    private ArenaGL arenaGL;
    private boolean advancedGraphicsRequested=true;
    private AppUpdater updater;
    private WifiManager.WifiLock lanWifiLock;
    final Handler ui = new Handler(Looper.getMainLooper());
    boolean requestAddress() { return false; }
    abstract void initialize();
    abstract void resumeGame();
    abstract void pauseGame();
    abstract void closeGame();
    abstract boolean back();
    abstract void registrarErro(String contexto, Throwable t);
    abstract void confirmarNome(String nome, boolean primeiraVez);
    abstract boolean updateMenuAvailable();
    boolean supportsUpdates(){return true;}
    boolean supportsExit(){return true;}
    void exitApplication(){finishAndRemoveTask();}

    /** Android 10+: modo de baixa latência solicitado ao driver enquanto uma
     * sessão LAN está em primeiro plano. Em versões antigas, high-perf pede
     * que o rádio não durma. Não altera a rede do usuário nem força Wi-Fi ON.
     * isHeld significa solicitação adquirida, não garantia de suporte do rádio. */
    @SuppressWarnings("deprecation")
    void setLanLatencyMode(boolean enabled){
        if(!enabled){
            if(lanWifiLock!=null){
                try{if(lanWifiLock.isHeld())lanWifiLock.release();}catch(RuntimeException ignored){}
                lanWifiLock=null;
            }
            return;
        }
        if(lanLatencyModeRequested())return;
        try{
            WifiManager wifi=(WifiManager)getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            if(wifi==null)return;
            int mode=Build.VERSION.SDK_INT>=29?WifiManager.WIFI_MODE_FULL_LOW_LATENCY:WifiManager.WIFI_MODE_FULL_HIGH_PERF;
            lanWifiLock=wifi.createWifiLock(mode,"Smash:LAN-interativa");
            lanWifiLock.setReferenceCounted(false);
            lanWifiLock.acquire();
        }catch(RuntimeException unavailable){
            setLanLatencyMode(false); // funciona normalmente em dispositivos sem suporte
        }
    }
    boolean lanLatencyModeRequested(){
        try{return lanWifiLock!=null&&lanWifiLock.isHeld();}catch(RuntimeException unavailable){return false;}
    }
    void checkUpdates(){if(updater!=null)ui.post(updater::manualCheck);}
    void updateMenuEntered(){if(updater!=null)ui.postDelayed(updater::menuEntered,900);}

    static class Surface extends View {
        Surface(Context context) { super(context); }
    }

    // A superfície GL fica atrás da interface Canvas. O HUD mantém a mesma
    // lógica de hitboxes/gestos; o renderizador nunca acessa a simulação.
    void setContentView(Surface view) {
        FrameLayout root=new FrameLayout(this);
        try {
            ActivityManager am=(ActivityManager)getSystemService(ACTIVITY_SERVICE);
            if(am!=null && am.getDeviceConfigurationInfo().reqGlEsVersion>=0x20000) {
                arenaGL=new ArenaGL(this);
                arenaGL.setAdvancedGraphics(advancedGraphicsRequested);
                root.addView(arenaGL,new FrameLayout.LayoutParams(-1,-1));
            }
        }catch(RuntimeException unavailable) { arenaGL=null; }
        root.addView(view,new FrameLayout.LayoutParams(-1,-1));
        super.setContentView(root);
    }
    void setAdvancedGraphics(boolean advanced){
        advancedGraphicsRequested=advanced;
        if(arenaGL!=null)arenaGL.setAdvancedGraphics(advanced);
    }
    float controlDensity() { return getResources().getDisplayMetrics().density; }
    boolean drawArena3D(ArenaScene scene) {
        return arenaGL!=null && arenaGL.submit(scene);
    }

    Bitmap image(String name) {
        int id = getResources().getIdentifier(name, "drawable", getPackageName());
        return BitmapFactory.decodeResource(getResources(), id);
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        instalarRegistroDeErro();
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        prefs = getSharedPreferences("smash", MODE_PRIVATE);
        updater=new AppUpdater(this);
        initialize();
        hideSystemUi();
    }

    @Override protected void onResume() { super.onResume(); if(arenaGL!=null) arenaGL.onResume(); hideSystemUi(); resumeGame(); if(updater!=null)updater.resume(); }
    @Override protected void onPause() { if(updater!=null)updater.pause(); super.onPause(); pauseGame(); if(arenaGL!=null) arenaGL.onPause(); }
    @Override protected void onDestroy() { if(updater!=null)updater.dispose(); closeGame(); super.onDestroy(); }
    @Override public void onWindowFocusChanged(boolean focused){
        super.onWindowFocusChanged(focused);
        if(focused)updateMenuEntered();
    }
    @Override protected void onActivityResult(int request,int result,android.content.Intent data){
        super.onActivityResult(request,result,data);
        if(updater!=null)updater.activityResult(request,result);
    }
    @Override public void onBackPressed() { if (!back()) super.onBackPressed(); }

    private void instalarRegistroDeErro() {
        final Thread.UncaughtExceptionHandler anterior = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, erro) -> {
            registrarErro("crash (thread " + thread.getName() + ")", erro);
            if (anterior != null) anterior.uncaughtException(thread, erro);
        });
    }

    void mostrarErroAnteriorSeHouver() {
        try {
            File f = new File(getFilesDir(), "ultimo_erro.txt");
            if (!f.exists() || f.length() == 0) return;
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            FileInputStream in = new FileInputStream(f);
            byte[] buf = new byte[4096]; int n;
            while ((n = in.read(buf)) > 0 && baos.size() < 60000) baos.write(buf, 0, n);
            in.close();
            final String erro = baos.toString("UTF-8");
            String[] linhas = erro.split("\n");
            StringBuilder resumo = new StringBuilder();
            for (int i = 0; i < Math.min(7, linhas.length); i++) resumo.append(linhas[i]).append("\n");
            new AlertDialog.Builder(this)
                .setTitle("Registrei um erro na sessão anterior")
                .setMessage("Se o jogo fechou sozinho, toque em COPIAR ERRO e cole o texto na conversa "
                    + "com a Muse para eu corrigir.\n\n" + resumo)
                .setPositiveButton("COPIAR ERRO", (d, w) -> {
                    try {
                        ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                        cm.setPrimaryClip(ClipData.newPlainText("erro S.M.A.S.H.", erro));
                        Toast.makeText(this, "Erro copiado! Cole na conversa com a Muse.", Toast.LENGTH_LONG).show();
                    } catch (Exception ignored) {}
                    f.delete(); hideSystemUi();
                })
                .setNegativeButton("FECHAR", (d, w) -> { f.delete(); hideSystemUi(); })
                .setOnCancelListener(d -> { f.delete(); hideSystemUi(); })
                .show();
        } catch (Exception ignored) {}
    }

    private void hideSystemUi() {
        getWindow().getDecorView().setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN
            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
    }

    void toast(String msg) {
        ui.post(() -> Toast.makeText(this, msg, Toast.LENGTH_LONG).show());
    }

    /**
     * Sugestão de nickname a partir do nome do dono registrado no aparelho,
     * sem pedir nenhuma permissão: nome do dispositivo ("Galaxy de Bruno"),
     * nome do Bluetooth (em Android 12+ pode lançar SecurityException sem a
     * permissão de Bluetooth — capturamos e seguimos, sem pedir a permissão)
     * e a chave bluetooth_name das configurações. Se for só modelo
     * ("SM-S918B"), Nickname devolve null e o campo vem sem sugestão.
     */
    String sugerirNicknameDoAparelho() {
        String nomeDispositivo = null, nomeBluetooth = null, nomeBluetoothCfg = null;
        try {
            nomeDispositivo = Settings.Global.getString(getContentResolver(), "device_name");
        } catch (Exception ignored) {}
        try {
            BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
            if (adapter != null) nomeBluetooth = adapter.getName();
        } catch (Exception ignored) {}
        try {
            nomeBluetoothCfg = Settings.Secure.getString(getContentResolver(), "bluetooth_name");
        } catch (Exception ignored) {}
        return Nickname.melhorSugestao(nomeDispositivo, nomeBluetooth, nomeBluetoothCfg);
    }

    void mostrarDialogoNickname(boolean primeiraVez, String valorInicial,
                                        boolean veioDeSugestao) {
        final String fallback = valorInicial;
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setHint("Seu nickname");
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(14)});
        input.setText(valorInicial);
        if (!valorInicial.isEmpty()) input.setSelection(0, valorInicial.length());

        String mensagem = "É esse nome que os outros jogadores vão ver no lobby, "
            + "na arena e na tabela de pontuação.";
        if (primeiraVez) {
            mensagem = "Escolha o nickname que você quer usar no jogo. " + mensagem
                + " Depois dá para trocar no menu principal, tocando no seu nome.";
            if (veioDeSugestao)
                mensagem += "\n\nJá deixei preenchido com o nome que encontrei "
                    + "registrado no aparelho — apague e escreva outro se preferir.";
        }

        AlertDialog.Builder builder = new AlertDialog.Builder(this)
            .setTitle(primeiraVez ? "Bem-vindo ao S.M.A.S.H.!" : "Editar nickname")
            .setMessage(mensagem)
            .setView(input)
            .setCancelable(!primeiraVez)
            .setPositiveButton(primeiraVez ? "JOGAR COM ESSE NOME" : "SALVAR", null);
        if (!primeiraVez)
            builder.setNegativeButton("CANCELAR", (d, w) -> hideSystemUi());
        AlertDialog dialog = builder.create();
        dialog.setOnCancelListener(d -> hideSystemUi());
        dialog.show();
        // Validação própria: não confirma vazio. Se apagar tudo, vale a
        // sugestão/nome atual (fallback); sem fallback, o diálogo fica aberto.
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String escolhido = Nickname.resolverConfirmacao(
                input.getText().toString(), fallback);
            if (escolhido == null) {
                Toast.makeText(this, "Escreva um nickname para continuar.",
                    Toast.LENGTH_SHORT).show();
                input.requestFocus();
                return;
            }
            confirmarNome(escolhido, primeiraVez);
            dialog.dismiss();
            hideSystemUi();
        });
        input.requestFocus();
        if (dialog.getWindow() != null)
            dialog.getWindow().setSoftInputMode(
                WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
    }

}
