package com.bruno.smash;

import android.app.AlertDialog;
import android.content.ClipData;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.net.Uri;
import android.os.Build;
import android.os.SystemClock;
import android.provider.Settings;
import android.widget.ProgressBar;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.*;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/** Atualizações opcionais no Android distribuído pelo GitHub, fora das partidas.
 * Todas as transições de UI na thread principal; HTTPS, hash e APK em worker.
 * O instalador do sistema sempre solicita a confirmação do usuário. */
final class AppUpdater {
    static final int REQUEST_SOURCES=1427;
    static final int REQUEST_INSTALL=1428;
    private static final String OFFICIAL_CERT="8780a9af07b6035c44f46fd8e1650580edad44bf99da96804630aa66c5928cf8";
    private static final long AUTO_INTERVAL=6L*60*60*1000, RETRY_INTERVAL=15L*60*1000;
    private final Platform activity;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private boolean foreground,disposed,busy,waitingSettings;
    private long nextCheck;
    private String offeredTag="";
    private UpdateRelease available,ready;
    private AlertDialog dialog;
    private AtomicBoolean cancellation;

    AppUpdater(Platform activity){this.activity=activity;}

    void resume() {
        foreground=true;
        activity.ui.postDelayed(this::menuEntered,1600);
    }
    void pause(){foreground=false;}
    void dispose(){
        disposed=true;
        if(cancellation!=null)cancellation.set(true);
        if(dialog!=null)dialog.dismiss();
        worker.shutdownNow();
    }
    private boolean canShow(){
        return !disposed && foreground && !activity.isFinishing() && activity.updateMenuAvailable();
    }
    void menuEntered(){
        if(!canShow()||!activity.hasWindowFocus()||busy||dialog!=null||waitingSettings)return;
        if(ready!=null&&!ready.tag.equals(offeredTag)){
            offeredTag=ready.tag;
            offerInstall();
            return;
        }
        if(available!=null&&!available.tag.equals(offeredTag)){
            offerLatest();
            return;
        }
        if(SystemClock.elapsedRealtime()>=nextCheck)check(false);
    }
    void manualCheck(){
        if(!canShow())return;
        if(busy){activity.toast("Consulta ou download em andamento.");return;}
        if(dialog!=null||waitingSettings)return;
        check(true);
    }
    private void check(boolean manual){
        if(!canShow()||busy)return;
        busy=true;
        if(manual)activity.toast("Consultando atualizações no GitHub…");
        worker.execute(()->{
            UpdateRelease latest=null;Exception error=null;boolean cached=false;
            try {
                latest=UpdateRelease.fetchLatest(Game.VERSION);
                // Ao retornar de Configurações (inclusive se o Android reiniciou
                // o processo), reaproveitar apenas um APK íntegro e compatível.
                File file=UpdateApkProvider.apk(activity);
                if(latest!=null) {
                    try {if(latest.matchesFile(file)){verifyApk(file,latest);cached=true;}}
                    catch(Exception ignored) {}
                }else if(file.isFile())file.delete(); // cache de uma atualização já instalada
            }catch(Exception e){error=e;}
            final UpdateRelease result=latest;final Exception failure=error;final boolean verifiedCache=cached;
            activity.ui.post(()->{
                if(disposed)return;
                busy=false;
                nextCheck=SystemClock.elapsedRealtime()+(failure==null?AUTO_INTERVAL:RETRY_INTERVAL);
                if(failure!=null){
                    if(manual&&canShow()){if(ready!=null)offerInstall();else activity.toast("Não foi possível verificar atualizações. Confira a internet e tente novamente.");}
                    return;
                }
                available=result;ready=verifiedCache?result:null;
                if(result==null){
                    if(manual&&canShow())activity.toast("Você já tem a versão mais recente.");
                    return;
                }
                if(canShow()&&activity.hasWindowFocus()&&(manual||!result.tag.equals(offeredTag))){
                    if(ready!=null){offeredTag=result.tag;offerInstall();}else offerLatest();
                }
            });
        });
    }

    private void show(AlertDialog.Builder builder) {
        if(!canShow())return;
        final AlertDialog d=builder.create();
        dialog=d;
        d.setOnDismissListener(ignored->{if(dialog==d)dialog=null;});
        d.show();
    }
    private void offerLatest(){
        final UpdateRelease r=available;
        if(r==null||!canShow()||dialog!=null)return;
        offeredTag=r.tag;
        String message="Versão instalada: "+Game.VERSION+"\nNova versão: "+r.version+
            "\nTamanho: "+String.format(Locale.US,"%.1f MB",r.size/1048576.0)+
            "\n\nO APK oficial será baixado do GitHub. Você decidirá se deseja instalá-lo.";
        if(!r.notes.isEmpty())message+="\n\n"+r.notes;
        show(new AlertDialog.Builder(activity).setTitle("Atualização disponível")
            .setMessage(message).setNegativeButton("MAIS TARDE",null)
            .setPositiveButton("BAIXAR",(d,w)->activity.ui.post(()->beginDownload(r))));
    }

    private void beginDownload(UpdateRelease r){
        if(!canShow()||busy)return;
        busy=true;
        final AtomicBoolean cancel=new AtomicBoolean(false);
        cancellation=cancel;
        LinearLayout layout=new LinearLayout(activity);
        layout.setOrientation(LinearLayout.VERTICAL);
        int pad=(int)(24*activity.controlDensity());
        layout.setPadding(pad,pad/2,pad,pad/2);
        final TextView statusText=new TextView(activity);statusText.setText("Preparando download…");
        final ProgressBar bar=new ProgressBar(activity,null,android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);bar.setIndeterminate(false);
        layout.addView(statusText);layout.addView(bar);
        final AlertDialog progress=new AlertDialog.Builder(activity).setTitle("Baixando Smash "+r.version)
            .setView(layout).setCancelable(false).setNegativeButton("CANCELAR",null).create();
        dialog=progress;
        progress.setOnDismissListener(d->{if(dialog==progress)dialog=null;});
        progress.show();
        progress.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener(v->{
            cancel.set(true);statusText.setText("Cancelando…");
            progress.getButton(AlertDialog.BUTTON_NEGATIVE).setEnabled(false);
        });
        worker.execute(()->{
            boolean success=false;Exception error=null;File temp=null;
            try{
                File apk=UpdateApkProvider.apk(activity);
                File dir=apk.getParentFile();
                if(dir==null||(!dir.isDirectory()&&!dir.mkdirs()))throw new IOException("Cache indisponível");
                if(!r.matchesFile(apk)){
                    temp=File.createTempFile("smash-part-",".apk",dir);
                    r.download(temp,new UpdateRelease.Status(){
                        public boolean cancelled(){return cancel.get()||Thread.currentThread().isInterrupted();}
                        public void progress(long done,long total){
                            activity.ui.post(()->{
                                if(disposed||cancel.get())return;
                                int pct=(int)(done*100/total);
                                bar.setProgress(pct);statusText.setText(pct+"% • "+String.format(Locale.US,"%.1f MB",done/1048576.0));
                            });
                        }
                    });
                    if(cancel.get())throw new InterruptedIOException("Cancelado");
                    verifyApk(temp,r);
                    if(apk.exists()&&!apk.delete())throw new IOException("Não foi possível substituir o download anterior");
                    if(!temp.renameTo(apk))throw new IOException("Não foi possível preparar o APK");
                }else verifyApk(apk,r);
                if(cancel.get())throw new InterruptedIOException("Cancelado");
                success=true;
            }catch(Exception e){error=e;}
            finally{if(temp!=null&&temp.exists())temp.delete();}
            final boolean ok=success;final Exception failure=error;
            activity.ui.post(()->{
                if(disposed)return;
                busy=false;cancellation=null;
                if(progress.isShowing())progress.dismiss();
                if(dialog==progress)dialog=null;
                if(ok&&!cancel.get()){
                    ready=r;offeredTag=""; // se minimizado, oferecer quando voltar ao menu
                    if(canShow()){offeredTag=r.tag;offerInstall();}
                }else if(!cancel.get()&&canShow()){
                    show(new AlertDialog.Builder(activity).setTitle("Atualização não concluída")
                        .setMessage("O APK não foi instalado. "+safeError(failure)+"\nTente novamente pelo menu de atualizações.")
                        .setPositiveButton("OK",null));
                }
            });
        });
    }

    private static String safeError(Exception e){
        if(e instanceof SecurityException)return "A versão não possui a assinatura oficial ou os metadados esperados.";
        return "Não foi possível baixar ou validar o arquivo oficial.";
    }

    private long versionCode(PackageInfo p){
        return Build.VERSION.SDK_INT>=28?p.getLongVersionCode():p.versionCode;
    }
    private Signature[] signers(PackageInfo info){
        if(Build.VERSION.SDK_INT>=28)return info.signingInfo==null?null:info.signingInfo.getApkContentsSigners();
        return info.signatures;
    }
    private boolean official(PackageInfo p)throws Exception{
        Signature[] s=signers(p);
        if(s==null||s.length!=1)return false;
        return OFFICIAL_CERT.equals(UpdateRelease.hex(MessageDigest.getInstance("SHA-256").digest(s[0].toByteArray())));
    }

    /** Metadados e certificado obtidos pelo PackageManager; a instalação final
     * ainda aplica a verificação criptográfica e a política de atualização do Android. */
    private void verifyApk(File apk,UpdateRelease r)throws Exception{
        PackageManager pm=activity.getPackageManager();
        int flags=Build.VERSION.SDK_INT>=28?PackageManager.GET_SIGNING_CERTIFICATES:PackageManager.GET_SIGNATURES;
        PackageInfo installed=pm.getPackageInfo(activity.getPackageName(),flags);
        PackageInfo downloaded=pm.getPackageArchiveInfo(apk.getAbsolutePath(),flags);
        if(downloaded==null || !activity.getPackageName().equals(downloaded.packageName) ||
            !r.version.equals(downloaded.versionName) || versionCode(downloaded)<=versionCode(installed) ||
            !official(downloaded)||!official(installed))
            throw new SecurityException("APK incompatível ou sem assinatura oficial");
    }

    private void offerInstall(){
        final UpdateRelease r=ready;
        if(r==null||!canShow()||dialog!=null)return;
        if(!UpdateApkProvider.apk(activity).isFile()){
            ready=null;offeredTag="";offerLatest();return;
        }
        show(new AlertDialog.Builder(activity).setTitle("APK verificado")
            .setMessage("Smash "+r.version+" baixado e verificado. A instalação atualiza o jogo sem apagar seu nickname ou sua pontuação. O Android solicitará confirmação.")
            .setNegativeButton("MAIS TARDE",null)
            .setPositiveButton("INSTALAR",(d,w)->activity.ui.post(this::requestInstall)));
    }

    private void requestInstall(){
        if(!canShow()||ready==null||busy)return;
        if(Build.VERSION.SDK_INT>=26&&!activity.getPackageManager().canRequestPackageInstalls()){
            show(new AlertDialog.Builder(activity).setTitle("Permissão de instalação")
                .setMessage("O Android exige autorização para instalar atualizações fora da Play Store. Nas configurações, permita a instalação a partir do Smash. Depois volte para confirmar a instalação.")
                .setNegativeButton("CANCELAR",null)
                .setPositiveButton("ABRIR CONFIGURAÇÕES",(d,w)->{
                    try {
                        waitingSettings=true;
                        activity.startActivityForResult(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            Uri.parse("package:"+activity.getPackageName())),REQUEST_SOURCES);
                    } catch(Exception e){waitingSettings=false;activity.toast("Não consegui abrir as configurações de instalação.");}
                }));
            return;
        }
        // Revalidar antes de compartilhar o arquivo (por exemplo, após voltar das configurações).
        final UpdateRelease r=ready;
        busy=true;
        worker.execute(()->{
            boolean ok=false;
            try {File f=UpdateApkProvider.apk(activity);if(r.matchesFile(f)){verifyApk(f,r);ok=true;}}catch(Exception ignored){}
            final boolean valid=ok;
            activity.ui.post(()->{
                if(disposed)return;
                busy=false;
                if(!canShow())return;
                if(!valid){
                    ready=null;offeredTag="";activity.toast("APK ausente ou inválido. Baixe novamente.");offerLatest();return;
                }
                try {
                    Intent install=new Intent(Intent.ACTION_INSTALL_PACKAGE);
                    install.setData(UpdateApkProvider.APK_URI);
                    install.setClipData(ClipData.newRawUri("APK do Smash",UpdateApkProvider.APK_URI));
                    install.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    install.putExtra(Intent.EXTRA_RETURN_RESULT,true);
                    activity.startActivityForResult(install,REQUEST_INSTALL);
                }catch(Exception e){activity.toast("Não consegui abrir o instalador do Android.");}
            });
        });
    }

    void activityResult(int request,int result) {
        if(disposed)return;
        if(request==REQUEST_SOURCES){
            waitingSettings=false;
            activity.ui.postDelayed(()->{
                if(!canShow())return;
                if(Build.VERSION.SDK_INT<26||activity.getPackageManager().canRequestPackageInstalls())offerInstall();
                else activity.toast("Instalação ainda não autorizada. Você pode tentar novamente mais tarde.");
            },500);
        }else if(request==REQUEST_INSTALL && result!=android.app.Activity.RESULT_OK){
            activity.toast("Atualização não instalada. Você pode tentar novamente pelo menu.");
        }
    }
}
