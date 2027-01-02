package com.bruno.smash;

import android.graphics.*;
import android.view.MotionEvent;
import java.io.File;
import java.io.FileWriter;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.UUID;

/** S.M.A.S.H. — briga de robôs em arena, multiplayer na rede local (LAN). */
public class MainActivity extends Platform implements Net.Listener {
    private enum Screen { MENU, SETTINGS, DIAGNOSTIC, DIAG_ADDRESS, SCAN, LOBBY, TRAIN_SETUP, GAME, SCORE }

    private Game game;
    private Net net;
    private Audio audio;
    private GameView view;
    private Screen screen = Screen.MENU;
    private int musicVolume = 100, effectsVolume = 100;
    private boolean advancedGraphics = true;
    private boolean diagnosticLowLatency = true;
    private final NetworkDiagnostic diagnostic = new NetworkDiagnostic();
    private NetworkDiagnostic.Snapshot lastDiagnostic;
    private String diagnosticAddress = "";
    private String diagnosticError = "";
    private String playerName = "Jogador";
    /** ID único de instalação deste celular (UUID gerado na primeira abertura
     *  desta função e guardado internamente). Identifica o jogador na tabela
     *  de pontuação entre celulares; nunca aparece na tela. */
    private String myId = "";
    /** Tabela unificada de pontuação do multiplayer (ver Score.java). */
    private final Score score = new Score();
    private int myType = 0;
    private boolean myReady = false;
    private int trainBots = 3;
    private boolean trainObstacles = true;
    private boolean trainPowerups = true;
    private boolean trainCombo = false;
    private int trainBestOf=3;
    private Game.BotDifficulty trainDifficulty = Game.BotDifficulty.MEDIUM;
    private final List<Net.Room> rooms = new ArrayList<>();
    private String statusMsg = "";
    private long statusUntil = 0;
    /** Host aguardando os clientes confirmarem que entraram na partida
     *  (v1.5): a contagem fica congelada e a tela mostra quem falta, com
     *  opção de voltar ao lobby; após o prazo, começa mesmo assim e quem
     *  faltou entra ao receber o estado. Sob a stateLock. */
    private boolean waitingStart = false;
    private long waitStartDeadline = 0;
    /** Última fase vista pelo cliente, para reagir às transições da
     *  preparação de até 15 s. O
     *  cancelamento pelo host volta ao lobby normal. Sob a stateLock. */
    private int lastPhaseSeen = Game.PH_LOBBY;
    private volatile boolean loopRunning = false;
    private Thread loopThread;
    /** Trava única de estado: loop do jogo, desenho, toque e rede acessam
     *  game/screen/partículas sempre sob ela (na v1.0 as listas eram mutadas
     *  pelo loop enquanto a UI desenhava -> ConcurrentModificationException). */
    private final Object stateLock = new Object();
    private volatile boolean erroRegistradoNestaSessao = false;

    // Pausa é exclusivamente local: jamais altera a fase ou o relógio da LAN.
    private boolean trainPaused = false;
    private boolean backgrounded = false;

    // input local
    private float joyX = 0, joyY = 0;
    private boolean pressP1 = false, pressP2 = false, pressP3 = false, pressP4 = false;

    @Override void initialize() {
        playerName = prefs.getString("nome", "Jogador");
        myType = Game.clampType(prefs.getInt("robo", 0));
        carregarPontuacao();
        game = new Game();
        net = new Net(game, this, stateLock, score);
        net.setMyDeviceId(myId);
        audio = new Audio(this);
        audio.muted = prefs.getBoolean("mudo", false);
        musicVolume = Math.max(0, Math.min(100, prefs.getInt("volume_musica",100)));
        effectsVolume = Math.max(0, Math.min(100, prefs.getInt("volume_efeitos",100)));
        advancedGraphics = prefs.getBoolean("graficos_avancados",true);
        diagnosticAddress = prefs.getString("ip_teste_rede","");
        audio.setMusicVolume(musicVolume/100f);
        audio.setEffectsVolume(effectsVolume/100f);
        view = new GameView(this);
        setContentView(view);
        setAdvancedGraphics(advancedGraphics);

        if (Nickname.devePedir(prefs.getBoolean("nome_escolhido", false)))
            ui.postDelayed(this::pedirNicknamePrimeiraVez, DESKTOP ? 0 : 400);
        else ui.postDelayed(this::mostrarErroAnteriorSeHouver, 700);
    }

    /** Grava o primeiro erro da sessão em arquivo interno, para o Bruno poder
     *  copiar e mandar se o jogo fechar de novo. Nunca lança exceção. */
    void registrarErro(String contexto, Throwable t) {
        if (erroRegistradoNestaSessao) return;
        erroRegistradoNestaSessao = true;
        try {
            StringWriter sw = new StringWriter();
            t.printStackTrace(new PrintWriter(sw));
            String cabecalho = "S.M.A.S.H. v" + Game.VERSION + " — erro em " + contexto + " — "
                + new SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.US).format(new Date()) + "\n\n";
            FileWriter fw = new FileWriter(new File(getFilesDir(), "ultimo_erro.txt"));
            fw.write(cabecalho + sw.toString());
            fw.close();
        } catch (Exception ignored) {}
    }

    /** String.repeat só existe no Android 13+; este funciona em qualquer versão. */
    private static String repetir(String s, int vezes) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < vezes; i++) sb.append(s);
        return sb.toString();
    }

    private static int corSlot(int slot) { return Math.max(0, Math.min(3, slot)); }

    @Override void resumeGame() {
        synchronized (stateLock) {
            backgrounded = false;
            setLanLatencyMode(net!=null&&net.running&&!game.training);
            if (!trainPaused) audio.startMusic();
        }
        startLoop();
    }
    @Override void pauseGame() {
        synchronized (stateLock) {
            backgrounded = true;
            if(view!=null)view.sliderPointer=-1;
            stopDiagnostic();
            setLanLatencyMode(false);
            if (canPauseTraining()) setTrainingPaused(true);
            audio.pauseMusic();
        }
    }

    private boolean canPauseTraining() {
        return screen == Screen.GAME && game.training && game.phase != Game.PH_MATCH_END;
    }

    private void clearLocalControls() {
        joyX = joyY = 0;
        pressP1 = pressP2 = pressP3 = pressP4 = false;
        if (view != null) view.joyPointer = view.p1Pointer = view.p2Pointer = view.p3Pointer = view.p4Pointer = -1;
        if (game != null && game.training && game.robots[0] != null) {
            Game.Robot r = game.robots[0];
            r.jx = r.jy = 0;
            r.wantP1 = r.wantP2 = r.wantP3 = r.wantP4 = false;
        }
    }

    private void setTrainingPaused(boolean paused) {
        if (!canPauseTraining()) return;
        trainPaused = paused;
        clearLocalControls();
        if (paused || backgrounded) audio.pauseMusic();
        else audio.startMusic();
        if (view != null) view.postInvalidate();
    }
    @Override void closeGame() {
        loopRunning = false;
        synchronized (stateLock) { stopDiagnostic(); setLanLatencyMode(false); net.stop(); audio.release(); }
    }

    @Override boolean back() {
        synchronized (stateLock) {
            if (screen == Screen.MENU) return false;
            if(screen==Screen.DIAG_ADDRESS){screen=Screen.DIAGNOSTIC;return true;}
            if(screen==Screen.DIAGNOSTIC){stopDiagnostic();screen=Screen.SETTINGS;updateMenuEntered();return true;}
            if(screen==Screen.SETTINGS){view.sliderPointer=-1;screen=Screen.MENU;return true;}
            leaveToMenu();
            return true;
        }
    }

    void controls(float x,float y,boolean first,boolean second) {
        controls(x,y,first,second,false);
    }
    void controls(float x, float y, boolean first, boolean second, boolean third) {
        controls(x,y,first,second,third,false);
    }
    void controls(float x, float y, boolean first, boolean second, boolean third, boolean fourth) {
        synchronized (stateLock) {
            if (screen != Screen.GAME || trainPaused) return;
            joyX = x;
            joyY = y;
            if (game.phase == Game.PH_FIGHT) {
                pressP1 |= first;
                pressP2 |= second;
                pressP3 |= third;
                pressP4 |= fourth && game.comboEnabled;
            }
        }
    }

    private void setStatus(String msg) {
        statusMsg = msg; statusUntil = System.currentTimeMillis() + 5000;
    }

    // ---------------- pontuação do multiplayer ----------------
    /** Primeira abertura: gera o ID único deste celular e guarda. Depois só
     *  carrega ID, tabela e partidas já contabilizadas (sobrevive a fechar o
     *  app e a instalar versão nova por cima). */
    private void carregarPontuacao() {
        myId = prefs.getString("meu_id", "");
        if (myId == null || myId.isEmpty()) {
            myId = UUID.randomUUID().toString();
            prefs.edit().putString("meu_id", myId).apply();
        }
        score.setSelfId(myId);
        score.merge(Score.deserialize(prefs.getString("tabela_pontos", "")));
        score.loadCounted(prefs.getString("partidas_contadas", ""));
        if (score.touchSelf(myId, playerName, System.currentTimeMillis()))
            salvarPontuacao();
    }

    /** Persiste tabela + partidas contabilizadas. Chamar sob a stateLock
     *  (ou na criação, antes das threads). */
    private void salvarPontuacao() {
        prefs.edit()
            .putString("tabela_pontos", score.serialize())
            .putString("partidas_contadas", score.serializeCounted())
            .apply();
    }

    @Override public void onScoreChanged() {
        // chamado sob a stateLock (thread de rede): só persiste, sem UI
        salvarPontuacao();
    }

    /**
     * Ao sair o campeão de uma partida LAN com pessoas: se EU sou o campeão,
     * somo +1 no meu registro (uma única vez, pelo ID da partida) e transmito
     * a tabela atualizada na hora para todos verem. Treino contra IA nunca
     * pontua. Chamado no loop, sob a stateLock.
     */
    private void conferirPontoDoCampeao() {
        if (game.training || game.phase != Game.PH_MATCH_END) return;
        if (game.champion < 0 || game.matchId == null || game.matchId.isEmpty()) return;
        if (score.alreadyCounted(game.matchId)) return;
        Game.Player champ = game.players[game.champion];
        if (champ == null || champ.ai) { score.markCounted(game.matchId); salvarPontuacao(); return; }
        if (!game.rankedMatch) { score.markCounted(game.matchId); salvarPontuacao(); return; }
        if (game.champion == net.mySlot) {
            if (score.awardChampion(game.matchId, myId, playerName, System.currentTimeMillis())) {
                salvarPontuacao();
                net.sendScoreTable(); // todos veem o ponto novo sem reconectar
                setStatus("Você venceu a partida: +1 ponto na tabela!");
            }
        } else {
            // ponto é somado no celular do campeão e chega pela sincronização;
            // aqui só marco a partida como contabilizada neste celular
            score.markCounted(game.matchId);
            salvarPontuacao();
        }
    }

    // ---------------- fluxo de telas ----------------
    private void resetGame() {
        setLanLatencyMode(false);
        clearLocalControls();
        boolean wasPaused = trainPaused;
        trainPaused = false;
        if (wasPaused && !backgrounded) audio.startMusic();
        waitingStart = false;
        lastPhaseSeen = Game.PH_LOBBY;
        net.stop();
        statusUntil = 0;
        game = new Game();
        net = new Net(game, this, stateLock, score);
        net.setMyDeviceId(myId);
        myReady = false;
    }

    private void createRoom() {
        resetGame();
        game.training = false;
        game.obstaclesEnabled = true;
        game.powerupsEnabled = true;
        game.comboEnabled = false;
        Game.Player me = game.addPlayer(playerName, myType, false);
        myReady = me.ready = true;
        me.deviceId = myId;
        if (!net.startHost()) { toast("Não consegui abrir a sala (porta ocupada?). Tente de novo."); return; }
        net.mySlot = 0;
        setLanLatencyMode(!backgrounded);
        screen = Screen.LOBBY;
        setStatus("Sala criada! IP: " + Net.localIp() + " — aguardando jogadores na mesma Wi-Fi.");
    }

    // Entrada direta para plataformas sem permissão de broadcast.
    void openAddress(String ip) {
        synchronized (stateLock) {
            if (!ip.matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}")) {
                toast("Informe o endereço IPv4 exibido pelo anfitrião.");
                return;
            }
            for (String part : ip.split("\\."))
                if (Integer.parseInt(part) > 255) { toast("Endereço IPv4 inválido."); return; }
            Net.Room room = new Net.Room();
            room.ip = room.hostName = ip;
            room.version = Game.VERSION; // O host valida a versão real no JOIN.
            screen = Screen.SCAN;
            joinRoom(room);
        }
    }

    private void openScan() {
        if (requestAddress()) return;
        resetGame();
        rooms.clear();
        screen = Screen.SCAN;
        setStatus("Procurando salas na rede local...");
        net.scanRooms();
    }

    private void joinRoom(Net.Room room) {
        if (!room.version.equals(Game.VERSION)) {
            toast("Versão diferente! Sala na v" + room.version + ", você na v" + Game.VERSION
                + ". Atualizem para a mesma versão do S.M.A.S.H.");
            return;
        }
        resetGame();
        setStatus("Conectando em " + room.hostName + "...");
        if (!net.joinRoom(room, playerName, myType)) toast("Falha ao conectar. Confira a rede Wi-Fi.");
        else setLanLatencyMode(!backgrounded);
    }

    private void startTraining() {
        resetGame();
        game.training = true;
        game.obstaclesEnabled = trainObstacles;
        game.powerupsEnabled = trainPowerups;
        game.comboEnabled = trainCombo;
        game.bestOf=trainBestOf;
        game.botDifficulty = trainDifficulty;
        Game.Player me = game.addPlayer(playerName, myType, false);
        me.ready = true;
        String[] botNames = {"FÚRIA", "TITÂNIO", "VOLTAGEM"};
        int[] botTypes = {(myType + 1) % 4, (myType + 2) % 4, (myType + 3) % 4};
        for (int i = 0; i < trainBots; i++) game.addPlayer(botNames[i], botTypes[i], true);
        net.isHost = true; net.mySlot = 0; // simulação local, sem rede
        game.matchId = ""; // treino contra IA não conta ponto
        game.startMatch();
        screen = Screen.GAME;
        audio.setMusicIntensity(true);
    }

    private void hostStartMatch() {
        if (!game.canStartMatch()) {
            toast("Precisa de pelo menos 2 jogadores humanos conectados."); return;
        }
        if (game.phase == Game.PH_PREP) return;
        game.startPreparation();
        myReady = true;
        if (game.updatePreparation(0) == Game.PREP_COMECA) {
            beginMatchNow();
            return;
        }
        net.broadcastLobby();
        net.broadcastState();
        setStatus("Aguardando os outros jogadores…");
    }

    /** Host cancelou a preparação: volta ao lobby normal, sem partida
     *  nem ponto (o ID da partida nem chegou a nascer). */
    private void hostCancelPreparation(String aviso) {
        game.cancelPreparation();
        myReady = true; // host consta pronto no lobby, como sempre
        net.broadcastLobby();
        net.broadcastState();
        setStatus(aviso);
    }

    /** A partida começa de verdade: todos aceitaram ou o tempo da
     *  preparação acabou (quem não aceitou entra com o robô selecionado). */
    private void beginMatchNow() {
        if(!game.canStartMatch()){hostCancelPreparation("Precisa de pelo menos 2 humanos conectados.");return;}
        game.matchId = UUID.randomUUID().toString(); // partida nova, ID novo (revanche conta de novo)
        statusUntil = 0;
        game.startMatch();
        // v1.5: segura a contagem até cada cliente confirmar que entrou
        // (ACK pelo INPUT/IN com o ID da partida). Enquanto espera, o loop
        // retransmite lobby+estado; se alguém não entrar em 8 s, começa
        // mesmo assim avisando — e o atrasado entra ao receber o estado.
        net.beginMatchWait();
        waitingStart = !net.allClientsEntered();
        waitStartDeadline = System.currentTimeMillis() + 8000;
        net.broadcastLobby();
        net.broadcastState();
        net.sendScoreTable();
        screen = Screen.GAME;
        audio.setMusicIntensity(true);
    }

    /** Nomes dos clientes que ainda não confirmaram entrada na partida. */
    private String nomesPendentes() {
        StringBuilder sb = new StringBuilder();
        for (int slot : net.pendingEntrants()) {
            Game.Player p = game.players[slot];
            if (sb.length() > 0) sb.append(", ");
            sb.append(p != null ? p.name : ("jogador " + (slot + 1)));
        }
        return sb.length() == 0 ? "ninguém" : sb.toString();
    }

    boolean updateMenuAvailable(){
        synchronized(stateLock){return screen==Screen.SETTINGS&&!backgrounded&&prefs.getBoolean("nome_escolhido",false);}
    }

    private void changeVolume(boolean music, int value) {
        int v=Math.max(0,Math.min(100,value));
        if(music){
            if(v==musicVolume)return;
            musicVolume=v;audio.setMusicVolume(v/100f);
            prefs.edit().putInt("volume_musica",v).apply();
        }else{
            if(v==effectsVolume)return;
            effectsVolume=v;audio.setEffectsVolume(v/100f);
            prefs.edit().putInt("volume_efeitos",v).apply();
        }
    }

    private void chooseGraphics(boolean advanced) {
        advancedGraphics=advanced;
        setAdvancedGraphics(advanced);
        prefs.edit().putBoolean("graficos_avancados",advanced).apply();
    }

    private void stopDiagnostic(){
        NetworkDiagnostic.Snapshot snap=diagnostic.snapshot();
        if(snap.running)lastDiagnostic=snap;
        diagnostic.close();
        if(screen==Screen.DIAGNOSTIC||screen==Screen.DIAG_ADDRESS)setLanLatencyMode(false);
    }

    private void startDiagnostic(boolean host) {
        stopDiagnostic();
        diagnostic.reset();
        diagnosticError="";
        lastDiagnostic=null;
        try{
            if(host)diagnostic.startHost();
            else{
                diagnostic.startClient(diagnosticAddress);
                prefs.edit().putString("ip_teste_rede",diagnosticAddress).apply();
            }
            setLanLatencyMode(!backgrounded&&diagnosticLowLatency);
            screen=Screen.DIAGNOSTIC;
        }catch(Exception e){
            diagnosticError=(host?"Servidor: ":"Cliente: ")+NetworkDiagnostic.errorDetail(e);
            setLanLatencyMode(false);
            screen=Screen.DIAGNOSTIC;
        }
    }

    private void leaveToMenu() {
        stopDiagnostic();
        resetGame();
        screen = Screen.MENU;
        audio.setMusicIntensity(false);
        updateMenuEntered();
    }

    private void rematchToLobby() {
        clearLocalControls();
        // host volta todos ao lobby mantendo jogadores; cliente aguarda o host
        trainPaused = false;
        waitingStart = false;
        game.phase = Game.PH_LOBBY;
        if (!game.training) game.clearFillBots();
        game.round = 0; game.champion = -1;
        game.matchId = ""; // próxima partida ganha ID novo ao iniciar
        for (Game.Player p : game.players) if (p != null) { p.wins = 0; p.ready = p.ai || p.slot == 0; }
        myReady = net.mySlot == 0;
        if (net.isHost && !game.training) net.broadcastLobby();
        screen = game.training ? Screen.TRAIN_SETUP : Screen.LOBBY;
        audio.setMusicIntensity(false);
    }

    // ---------------- callbacks de rede (threads de rede -> UI) ----------------
    @Override public void onRoomFound(Net.Room room) {
        ui.post(() -> { synchronized (stateLock) {
            for (Net.Room r : rooms) {
                if (r.ip.equals(room.ip) && r.port == room.port) {
                    r.players = room.players; r.hostName = room.hostName; r.version = room.version;
                    r.lastSeen = room.lastSeen; return;
                }
            }
            rooms.add(room);
            audio.click();
        } });
    }

    @Override public void onJoinAccepted(int slot) {
        ui.post(() -> { synchronized (stateLock) {
            screen = Screen.LOBBY;
            myReady = false;
            setStatus("Conectado! Escolha seu robô e toque em PRONTO.");
        } });
    }

    @Override public void onJoinRejected(String reason) {
        ui.post(() -> { synchronized (stateLock) {
            if(!net.isHost&&net.mySlot<0){net.stop();setLanLatencyMode(false);}
            toast(reason); if (screen != Screen.SCAN) screen = Screen.MENU;
        } });
    }

    /** Cliente: a tela segue a fase que o host transmite. É chamado ao
     *  receber LOBBY, ao receber STATE e a cada frame do loop — se o
     *  pacote de início se perder, o próximo estado (30 Hz) tira o
     *  cliente do lobby e coloca na arena (correção da v1.5: antes só o
     *  LOBBY, enviado uma única vez, fazia essa transição). Sob a stateLock. */
    private void syncScreenWithPhase() {
        if (game.training || net.isHost || net.mySlot < 0) return;
        if (game.phase != lastPhaseSeen) {
            if (game.phase == Game.PH_PREP) {
                setStatus(myReady ? "Aguardando os outros jogadores…"
                    : "Escolha seu robô e toque em ACEITAR E ENTRAR.");
                audio.click();
            } else if (game.phase == Game.PH_LOBBY && lastPhaseSeen == Game.PH_PREP) {
                Game.Player me = game.players[net.mySlot];
                myReady = me != null && me.ready;
                setStatus("Preparação cancelada pelo host.");
            }
            lastPhaseSeen = game.phase;
        }
        boolean naArena = game.phase != Game.PH_LOBBY && game.phase != Game.PH_PREP;
        if (naArena && screen == Screen.LOBBY) {
            screen = Screen.GAME;
            audio.setMusicIntensity(true);
            net.sendEntered(); // ACK: entrei na partida
            statusUntil = 0;
        } else if (!naArena && screen == Screen.GAME) {
            screen = Screen.LOBBY;
            myReady = false;
            audio.setMusicIntensity(false);
        }
    }

    @Override public void onLobbyChanged() {
        synchronized(stateLock){syncScreenWithPhase();}
    }

    @Override public void onStateChanged() {
        // STATE chega 30 vezes/s. A transição usa apenas estado protegido e
        // o loop já invalida a View; não enfileire dezenas de tarefas na UI.
        synchronized(stateLock){syncScreenWithPhase();}
    }

    @Override public void onHostLost() {
        ui.post(() -> { synchronized (stateLock) {
            toast("Conexão com o host perdida (ele saiu ou a rede caiu).");
            leaveToMenu();
        } });
    }

    @Override public void onClientJoined(int slot) {
        ui.post(() -> { synchronized (stateLock) {
            Game.Player p = slot >= 0 && slot < Game.MAX_PLAYERS ? game.players[slot] : null;
            if (p != null) setStatus(p.name + " entrou na sala!");
            audio.click();
        } });
    }

    @Override public void onClientLeft(int slot) {
        ui.post(() -> { synchronized (stateLock) { setStatus("Um jogador saiu/desconectou."); } });
    }

    // ---------------- loop principal ----------------
    private void startLoop() {
        if (loopRunning && loopThread != null && loopThread.isAlive()) return;
        loopRunning = true;
        loopThread = new Thread(() -> {
            long last = System.nanoTime();
            long nextFrame = last;
            float netAcc = 0f;
            float scoreAcc = 0f;
            float lobbyAcc = 0f;
            float lastSentX=Float.NaN,lastSentY=Float.NaN;
            long lastPing=0;
            final float STATE_INTERVAL=1f/30f, INPUT_HEARTBEAT=1f/30f;
            while (loopRunning) {
                try {
                    long now = System.nanoTime();
                    float dt = Math.min(0.05f, (now - last) / 1e9f);
                    last = now;
                    synchronized (stateLock) {
                        boolean iAmHost = net.isHost || game.training;
                        // cliente: tela sempre seguindo a fase do host,
                        // mesmo se algum callback/pacote se perder (v1.5)
                        syncScreenWithPhase();
                        // Ping medido por relógio monotônico, em jogo e lobby.
                        // O pedido de recuperação do lobby não é enviado durante
                        // o combate, portanto não provoca snapshots extras.
                        if(!iAmHost && net.running && net.mySlot>=0 &&
                                (screen==Screen.LOBBY||screen==Screen.GAME) &&
                                (lastPing==0||now-lastPing>=800_000_000L)){
                            lastPing=now;
                            net.sendPing(screen==Screen.LOBBY);
                        }
                        // Enquanto pausado, o relógio do loop segue sem acumular dt.
                        // A simulação, efeitos, cooldowns e contagens ficam congelados.
                        if (!(trainPaused && canPauseTraining())) {
                            if (screen == Screen.GAME && iAmHost) {
                                if (waitingStart) {
                                    // contagem congelada até todos entrarem;
                                    // retransmite lobby+estado para quem perdeu
                                    // o pacote de início entrar (v1.5)
                                    if (net.allClientsEntered()) {
                                        waitingStart = false;
                                    } else if (System.currentTimeMillis() > waitStartDeadline) {
                                        waitingStart = false;
                                        setStatus("Começando mesmo assim: "
                                            + nomesPendentes() + " ainda não entrou.");
                                    }
                                    netAcc += dt;
                                    if (netAcc >= 0.25f) {
                                        netAcc = 0f;
                                        net.broadcastLobby();
                                        net.broadcastState();
                                        view.consumeEvents(true);
                                    }
                                } else {
                                    game.setInput(0, joyX, joyY, pressP1, pressP2, pressP3, pressP4);
                                    pressP1 = pressP2 = pressP3 = pressP4 = false;
                                    game.update(dt);
                                    netAcc += dt;
                                    if (!game.training && netAcc >= STATE_INTERVAL) { // 30 Hz reais
                                        // Mantém a fração que sobrou de cada frame.
                                        // Resetar para zero quantizava 40ms para 3 frames (20Hz).
                                        netAcc = Math.min(STATE_INTERVAL,Math.max(0f,netAcc-STATE_INTERVAL));
                                        net.broadcastState();
                                        view.consumeEvents(true); // consome e limpa após transmitir
                                    }
                                    // lobby retransmitido 1x/s durante a partida:
                                    // cliente que ficou para trás se sincroniza
                                    lobbyAcc += dt;
                                    if (!game.training && lobbyAcc >= 1.0f) {
                                        lobbyAcc = 0f;
                                        net.broadcastLobby();
                                    }
                                }
                            } else if (screen == Screen.GAME && !iAmHost) {
                                netAcc += dt;
                                // Mudanças de direção e poderes saem no primeiro
                                // tick (até 60 Hz); comandos estáveis a 30 Hz, inclusive
                                // soltar o joystick. Nenhum atraso artificial de 40–50 ms.
                                boolean changed=!Float.isFinite(lastSentX)||Math.abs(joyX-lastSentX)>.004f||
                                    Math.abs(joyY-lastSentY)>.004f;
                                if(changed||pressP1||pressP2||pressP3||pressP4||netAcc>=INPUT_HEARTBEAT){
                                    netAcc=netAcc>=INPUT_HEARTBEAT?
                                        Math.min(INPUT_HEARTBEAT,Math.max(0f,netAcc-INPUT_HEARTBEAT)):0f;
                                    net.sendInput(joyX, joyY, pressP1, pressP2, pressP3, pressP4);
                                    lastSentX=joyX;lastSentY=joyY;
                                    pressP1 = pressP2 = pressP3 = pressP4 = false;
                                }
                            } else if (screen == Screen.LOBBY && net.isHost && !game.training
                                    && game.phase == Game.PH_PREP) {
                                // preparação de 15 s (v1.6): relógio do host;
                                // transmite lobby+estado 4x/s para o cliente
                                // ver a contagem e entrar nela mesmo se perder
                                // pacotes. Todos aceitando (ou o tempo
                                // acabando) começa; sobrando <2, cancela.
                                int prep = game.updatePreparation(dt);
                                netAcc += dt;
                                if (netAcc >= 0.25f) {
                                    netAcc = 0f;
                                    net.broadcastLobby();
                                    net.broadcastState();
                                    view.consumeEvents(true); // bips dos últimos 3 s
                                }
                                if (prep == Game.PREP_COMECA) beginMatchNow();
                                else if (prep == Game.PREP_CANCELA)
                                    hostCancelPreparation("Preparação cancelada: ficou menos de 2 jogadores conectados.");
                            } else if (screen == Screen.LOBBY && !net.isHost && net.mySlot >= 0) {
                                // relógio da preparação anda localmente entre
                                // pacotes; o valor do host sempre sobrescreve
                                if (game.phase == Game.PH_PREP)
                                    game.phaseTimer = Math.max(0f, game.phaseTimer - dt);
                                netAcc += dt;
                                // Repete a escolha se o SET se perdeu antes de chegar ao host.
                                Game.Player me = game.players[net.mySlot];
                                if (me != null && (me.ready != myReady || me.type != myType) && netAcc >= 0.25f) {
                                    net.sendSet(myType, myReady);
                                    netAcc = 0;
                                } else if (netAcc >= 1.0f) { netAcc=0f; } // ping separado do SET
                            } else if (screen == Screen.LOBBY && net.isHost && !game.training) {
                                // host no lobby retransmite 1x/s: garante que
                                // cliente vindo da revanche volte ao lobby e que
                                // quem acabou de entrar veja a sala atualizada
                                lobbyAcc += dt;
                                if (lobbyAcc >= 1.0f) { lobbyAcc = 0f; net.broadcastLobby(); }
                            }
                            conferirPontoDoCampeao();
                            // sincronização periódica da tabela enquanto conectado
                            // (lobby e partida): garante convergência mesmo se um
                            // pacote UDP se perder; merge é idempotente
                            scoreAcc += dt;
                            // A tabela inteira não precisa disputar a rede a cada
                            // três segundos no combate. Vitória/join ainda sincronizam
                            // na hora; reconciliação periódica continua idempotente.
                            if (scoreAcc >= (screen==Screen.GAME?12f:3f)) {
                                scoreAcc = 0f;
                                if (!game.training && net.running && net.mySlot >= 0
                                        && (screen == Screen.LOBBY || screen == Screen.GAME))
                                    net.sendScoreTable();
                            }
                            view.consumeEvents(false);
                            view.updateVisuals(dt);
                        }
                    }
                    view.postInvalidate();
                } catch (Throwable t) {
                    // Um frame com erro não fecha o jogo: registra e continua.
                    registrarErro("loop do jogo", t);
                    last = System.nanoTime();
                    try { Thread.sleep(50); } catch (InterruptedException ignored) {}
                }
                try {
                    // Meta de 60 FPS, descontando simulação e desenho. Sem acumular atraso.
                    nextFrame += 1_000_000_000L / 60;
                    long now = System.nanoTime(), remaining = nextFrame - now;
                    if (remaining > 0)
                        Thread.sleep(remaining / 1_000_000, (int)(remaining % 1_000_000));
                    else nextFrame = now;
                } catch (InterruptedException ignored) {}
            }
        }, "smash-loop");
        loopThread.setDaemon(true);
        loopThread.start();
    }

    /** Primeira abertura: pede o nickname (pré-preenchido com o nome salvo de
     *  versão anterior ou com a sugestão do aparelho). Não dá para pular sem
     *  confirmar; a flag "nome_escolhido" só é marcada na confirmação. */
    private void pedirNicknamePrimeiraVez() {
        String nomeSalvo = prefs.contains("nome") ? playerName : null;
        String sugestao = nomeSalvo == null ? sugerirNicknameDoAparelho() : null;
        mostrarDialogoNickname(true, Nickname.valorInicial(nomeSalvo, sugestao),
            sugestao != null);
    }

    private void editName() {
        mostrarDialogoNickname(false, playerName, false);
    }

    @Override void confirmarNome(String escolhido, boolean primeiraVez) {
        synchronized (stateLock) {
            playerName = escolhido;
            // nickname novo na tabela, pontos mantidos (mesmo ID interno)
            if (score.touchSelf(myId, playerName, System.currentTimeMillis()))
                salvarPontuacao();
            if (net.running && !game.training) net.sendScoreTable();
        }
        prefs.edit().putString("nome", playerName).putBoolean("nome_escolhido", true).apply();
        if (primeiraVez) ui.postDelayed(this::mostrarErroAnteriorSeHouver, 500);
        updateMenuEntered();
    }

    private void chooseType(int type) {
        myType = Game.clampType(type);
        prefs.edit().putInt("robo", myType).apply();
        audio.click();
        if (screen == Screen.LOBBY) {
            // na preparação, trocar de robô desmarca o pronto: precisa
            // aceitar de novo com o robô novo (v1.6)
            if (game.phase == Game.PH_PREP) myReady = false;
            if (net.isHost) {
                game.chooseType(0, myType);
                net.broadcastLobby();
                if (game.phase == Game.PH_PREP) net.broadcastState();
            } else if (net.mySlot >= 0) {
                net.sendSet(myType, myReady);
            }
        }
    }

    // ================= VIEW =================
    private class GameView extends Surface {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        // Separate menu font so HUD/combat typography and its sizing remain unchanged.
        private final Paint uiBody = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Bitmap[] sprites = new Bitmap[16];
        private final Bitmap[] previews = new Bitmap[16];
        private long fpsSince=0; private int fpsFrames=0, fpsDisplay=0;
        private Bitmap arenaBmp, menuBmp;
        private final List<RectF> btnRects = new ArrayList<>();
        private final List<String> btnIds = new ArrayList<>();
        private int joyPointer = -1, p1Pointer = -1, p2Pointer = -1, p3Pointer = -1, p4Pointer = -1;
        private float joyBaseX, joyBaseY, joyKnobX, joyKnobY;
        private RectF p1Rect = new RectF(), p2Rect = new RectF(), p3Rect = new RectF(), p4Rect = new RectF();
        private float shake = 0f, timeSec = 0f;
        private String displayedIp;
        private long ipUpdatedAt;
        private final Random rnd = new Random();

        // Only eye candy: no collision, state replication, or damage changes.
        // Hard bounds and a recycler protect the frame loop even in four-way combos.
        private static final int FX_PARTICLE_LIMIT=320, FX_PULSE_LIMIT=28;
        private static final int SPARK=0, SMOKE=1, EMBER=2, DEBRIS=3;
        private static final int GLOW_AMBER=0,GLOW_CYAN=1,GLOW_VIOLET=2,GLOW_GREEN=3,GLOW_PINK=4;
        private static final int TEX_SMOKE=5,TEX_FIRE=6;
        private class Particle {
            float x,y,vx,vy,life,maxLife,size,spin,rotation;
            int color,kind;
        }
        private final List<Particle> recycledParticles=new ArrayList<>(FX_PARTICLE_LIMIT);
        private final Bitmap[] effectTextures=new Bitmap[7];
        private final RectF effectRect=new RectF();
        private final float[] boltXs=new float[16], boltYs=new float[16];
        private final float[] boostFx=new float[Game.MAX_PLAYERS];
        private int effectsRound=-1;
        private boolean lowFxDetail=false;
        private float slowFxTime=0,fastFxTime=0;
        private class FloatText {
            float x, y, life; String txt; int color;
        }
        // Destroço de robô morto: fica no chão (camada abaixo dos robôs vivos)
        // por alguns segundos e some com fade-out. Só visual, sem colisão.
        private static final float WRECK_LIFE = 4.0f;  // segundos até sumir
        private static final float WRECK_FADE = 1.0f;  // último segundo é fade-out
        private class Wreck {
            float x, y, angle, life;
            int slot, type;
        }
        private final List<Particle> particles = new ArrayList<>();
        private final List<FloatText> floatTexts = new ArrayList<>();
        private final List<Wreck> wrecks = new ArrayList<>();
        private final boolean[] prevAlive = new boolean[Game.MAX_PLAYERS];
        private static final float HAMMER_FX_DURATION = .40f;
        private final Bitmap[] hammerBases = new Bitmap[Game.MAX_PLAYERS];
        private final Paint hammerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Game.Event[] hammerHits = new Game.Event[Game.MAX_PLAYERS];
        private final float[] hammerAge = new float[Game.MAX_PLAYERS];
        private int wreckRound = -1;
        private final LightingColorFilter wreckFilter =
            new LightingColorFilter(0xFF6A6A6A, 0x00000000);

        GameView(Platform ctx) {
            super(ctx);
            for (int t = 0; t < 4; t++)
                for (int c = 0; c < 4; c++) {
                    sprites[t * 4 + c] = image("robot_t" + t + "_c" + c);
                    previews[t * 4 + c] = image("robot_preview_t" + t + "_c" + c);
                }
            for (int i = 0; i < hammerBases.length; i++)
                hammerBases[i] = image("hammer_base_" + i);
            arenaBmp = image("arena_floor");
            menuBmp = image("menu_bg");
            String[] fxAssets={"fx_glow_amber","fx_glow_cyan","fx_glow_violet",
                "fx_glow_green","fx_glow_pink","fx_smoke","fx_fire"};
            for(int i=0;i<fxAssets.length;i++) effectTextures[i]=image(fxAssets[i]);
            textPaint.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
            uiBody.setTypeface(Typeface.create(Typeface.SANS_SERIF, 0));
        }

        void consumeEvents(boolean force) {
            // Chamado sempre sob a stateLock. Host em rede: eventos só são
            // consumidos depois do broadcast (force), para não duplicar
            // som/efeito nem perder eventos dos clientes.
            if (net.isHost && !game.training && !force) return;
            if (game.events.isEmpty()) return;
            List<Game.Event> evs = new ArrayList<>(game.events);
            game.events.clear();
            resetEffectsIfNeeded();
            Game.Event previousArc = null, previousDrain = null;
            Game.Event[] blinkStart = new Game.Event[Game.MAX_PLAYERS];
            for (Game.Event e : evs) {
                // BLINK e DRENO enviam também o destino/alvo; toque a nova
                // assinatura sonora apenas na origem, não duplique a reprodução.
                if(e.code!=Game.EV_LIGHTNING_STRIKE&&((e.code!=Game.EV_BLINK&&e.code!=Game.EV_DRAIN)||e.amount==0))audio.playEvent(e.code);
                switch (e.code) {
                    case Game.EV_EXPLOSION:
                        addPulse(e,null,190f);
                        spawnExplosion(e.x,e.y,76);
                        spawnWreck(e.slot,e.x,e.y);
                        shake=Math.min(22f,shake+16f);
                        break;
                    case Game.EV_MINE_BOOM:
                        addPulse(e,null,128f);
                        spawnExplosion(e.x,e.y,42);
                        shake=Math.min(16f,shake+7f);
                        break;
                    case Game.EV_HIT:
                        addPulse(e,null,42f);
                        spawnSparks(e.x,e.y,12,0xFFFFC875);
                        break;
                    case Game.EV_SAW: {
                        float a=effectHeading(e.slot);
                        float x=e.x+76f*(float)Math.cos(a),y=e.y+76f*(float)Math.sin(a);
                        spawnSparks(x,y,16,0xFFFFE0A0);
                        break;
                    }
                    case Game.EV_TURBO: {
                        float a=effectHeading(e.slot);
                        if(e.slot>=0&&e.slot<boostFx.length)boostFx[e.slot]=.58f;
                        float x=e.x-43f*(float)Math.cos(a),y=e.y-43f*(float)Math.sin(a);
                        spawnDirectional(x,y,a+(float)Math.PI,.60f,18,0xFF80E6FF);
                        spawnRing(x,y,0xFF64D4FF,16);
                        break;
                    }
                    case Game.EV_MISSILE: {
                        float a=effectHeading(e.slot);
                        float x=e.x+44f*(float)Math.cos(a),y=e.y+44f*(float)Math.sin(a);
                        addPulse(new Game.Event(e.code,x,y,0,e.slot),null,75);
                        spawnDirectional(x,y,a,.55f,13,0xFFFFC064);
                        break;
                    }
                    case Game.EV_MINE:
                        addPulse(e,null,48f);
                        spawnSparks(e.x,e.y,9,0xFFFFBF63);
                        break;
                    case Game.EV_HAMMER:
                        if(e.slot>=0&&e.slot<Game.MAX_PLAYERS){
                            hammerHits[e.slot]=e;
                            hammerAge[e.slot]=0;
                            spawnExplosion(e.x,e.y,22);
                            spawnSparks(e.x,e.y,20,0xFFFFE2A1);
                            shake=Math.min(22f,shake+10f);
                        }
                        break;
                    case Game.EV_WAVE:
                        addPulse(e,null,300f);
                        spawnRing(e.x,e.y,0xFFFFAA50,30);
                        break;
                    case Game.EV_EMP:
                        addPulse(e,null,Game.EMP_RADIUS);
                        spawnRing(e.x,e.y,0xFFBE90FF,28);
                        break;
                    case Game.EV_TESLA:
                        // amount = origem (0) ou elo da corrente de raios (1..3).
                        addPulse(e,e.amount==0?null:previousArc,
                            e.amount==0?Game.ARC_RADIUS:e.amount<3?Game.CHAIN_RADIUS:0);
                        previousArc=e;
                        spawnSparks(e.x,e.y,e.amount==0?18:12,0xFF80E9FF);
                        break;
                    case Game.EV_COMBO:
                        addPulse(e,null,150f);
                        spawnRing(e.x,e.y,0xFFEA79FF,30);
                        spawnSparks(e.x,e.y,32,0xFFFFA1F2);
                        FloatText combo=new FloatText();
                        combo.x=e.x;combo.y=e.y-90;combo.txt="COMBO!";combo.color=0xFFF5B5FF;combo.life=1.1f;
                        if(floatTexts.size()<40)floatTexts.add(combo);
                        break;
                    case Game.EV_VORTEX:
                        addPulse(e,null,Game.VORTEX_RADIUS);
                        spawnVortex(e.x,e.y);break;
                    case Game.EV_FORTRESS:
                        addPulse(e,null,104f);
                        spawnRing(e.x,e.y,0xFFFFD678,24);
                        spawnSparks(e.x,e.y,14,0xFFFFD678);break;
                    case Game.EV_BLINK:
                        Game.Event origin=e.slot>=0&&e.slot<blinkStart.length?blinkStart[e.slot]:null;
                        if(e.amount==0&&e.slot>=0&&e.slot<blinkStart.length)blinkStart[e.slot]=e;
                        addPulse(e,e.amount!=0?origin:null,88f);
                        spawnRing(e.x,e.y,0xFFB79AFF,22);
                        spawnSparks(e.x,e.y,15,0xFFCBB3FF);break;
                    case Game.EV_DRAIN:
                        if(e.amount==0){
                            previousDrain=e;
                            addPulse(e,null,Game.DRAIN_RADIUS);
                        }else if(previousDrain!=null){
                            // A energia volta do alvo para o emissor.
                            addPulse(previousDrain,e,0);
                        }
                        spawnSparks(e.x,e.y,14,0xFF4DFFA8);break;
                    case Game.EV_PICKUP_LIGHTNING:
                    case Game.EV_PICKUP_SLOW: {
                        boolean lightning=e.code==Game.EV_PICKUP_LIGHTNING;
                        int color=lightning?0xFFFFDC62:0xFFB9A0FF;
                        spawnRing(e.x,e.y,color,25);spawnSparks(e.x,e.y,16,color);
                        addPulse(e,null,100);
                        FloatText ft=new FloatText();ft.x=e.x;ft.y=e.y-65;ft.life=1.1f;
                        ft.txt=lightning?"RAIO!":"LENTIDÃO!";ft.color=color;
                        if(floatTexts.size()<40)floatTexts.add(ft);
                        break;
                    }
                    case Game.EV_LIGHTNING_STRIKE:
                        // A descarga vem de cima de cada adversário, não do coletor.
                        addPulse(e,new Game.Event(e.code,e.x-35,e.y-210,0,e.slot),100);
                        spawnSparks(e.x,e.y,20,0xFFFFE38B);shake=Math.min(22,shake+4);break;
                    case Game.EV_PICKUP_HEALTH:
                    case Game.EV_PICKUP_SHIELD: {
                        boolean heal=e.code==Game.EV_PICKUP_HEALTH;
                        int color=heal?0xFFFF718B:0xFF63D5FF;
                        spawnSparks(e.x,e.y,18,color);
                        addPulse(e,null,78f);
                        FloatText ft=new FloatText();
                        ft.x=e.x; ft.y=e.y-65; ft.life=1.1f;
                        ft.txt=heal?"+"+Math.round(e.amount)+" HP":"ESCUDO";
                        ft.color=color;
                        if(floatTexts.size()<40) floatTexts.add(ft);
                        break;
                    }
                    case Game.EV_DAMAGE: {
                        FloatText ft = new FloatText();
                        ft.x = e.x; ft.y = e.y; ft.life = 0.9f;
                        ft.txt = "-" + Math.round(e.amount);
                        ft.color = 0xFFFF5544;
                        if (floatTexts.size() < 40) floatTexts.add(ft);
                        break;
                    }
                    default: break;
                }
            }
        }

        // Cria o destroço no local da morte. Chamado sempre sob a stateLock:
        // pelo evento de explosão (host, treino e clientes LAN recebem o mesmo
        // evento) ou, como reserva, pela transição vivo->morto em updateVisuals
        // (caso um pacote UDP com o evento se perca no cliente). A deduplicação
        // por slot evita destroço dobrado se os dois caminhos dispararem.
        private void spawnWreck(int slot, float x, float y) {
            if (!Float.isFinite(x) || !Float.isFinite(y)) return;
            for (Wreck wk : wrecks)
                if (wk.slot == slot && wk.life > WRECK_LIFE - 0.6f) return;
            Wreck wk = new Wreck();
            wk.x = x; wk.y = y; wk.life = WRECK_LIFE; wk.slot = slot;
            Game.Robot r = (slot >= 0 && slot < Game.MAX_PLAYERS) ? game.robots[slot] : null;
            wk.type = r != null ? Game.clampType(r.type) : 0;
            wk.angle = r != null ? r.rangle : 0f;
            if (wrecks.size() >= 8) wrecks.remove(0); // teto: lista nunca cresce sem limite
            wrecks.add(wk);
        }

        private float effectHeading(int slot) {
            Game.Robot r=slot>=0&&slot<game.robots.length?game.robots[slot]:null;
            return r!=null?r.rangle:0;
        }

        private void resetEffectsIfNeeded() {
            int next=screen==Screen.GAME?game.round:-1;
            if(next==effectsRound)return;
            effectsRound=next;
            recycledParticles.addAll(particles);
            particles.clear();
            pulses.clear();
            floatTexts.clear();
            for(int i=0;i<boostFx.length;i++)boostFx[i]=0;
        }

        void updateVisuals(float dt) {
            timeSec += dt;
            resetEffectsIfNeeded();
            for(int i=pulses.size()-1;i>=0;i--){
                Pulse pulse=pulses.get(i);
                pulse.age+=dt;
                if(pulse.age>=pulse.duration)pulses.remove(i);
            }
            for(int i=0;i<boostFx.length;i++)boostFx[i]=Math.max(0,boostFx[i]-dt);
            // Hysteresis avoids oscillation between quality modes. Keep the
            // important rings and beams, reduce density if rendering slows.
            if(!advancedGraphics){lowFxDetail=true;slowFxTime=fastFxTime=0;}
            else if(screen==Screen.GAME&&fpsDisplay>0){
                if(fpsDisplay<40){slowFxTime+=dt;fastFxTime=0;}
                else if(fpsDisplay>=50){fastFxTime+=dt;slowFxTime=0;}
                else {slowFxTime=0;fastFxTime=0;}
                if(slowFxTime>1.25f)lowFxDetail=true;
                if(fastFxTime>2f)lowFxDetail=false;
            }
            if (shake > 0) shake = Math.max(0, shake - dt * 42f);
            for (int i = 0; i < hammerHits.length; i++) {
                if (hammerHits[i] == null) continue;
                hammerAge[i] += dt;
                if (screen != Screen.GAME || game.round != wreckRound || hammerAge[i] >= HAMMER_FX_DURATION)
                    hammerHits[i] = null;
            }
            // destroços: limpa ao sair do jogo ou virar o round; reserva para
            // cliente que perdeu o evento de explosão; envelhece e some no fade
            if (screen != Screen.GAME) {
                wrecks.clear();
                wreckRound = -1;
                for (int i = 0; i < prevAlive.length; i++) prevAlive[i] = false;
            } else {
                if (game.round != wreckRound) {
                    wrecks.clear();
                    wreckRound = game.round;
                }
                for (int i = 0; i < Game.MAX_PLAYERS; i++) {
                    Game.Robot r = game.robots[i];
                    if (r == null) { prevAlive[i] = false; continue; }
                    if (prevAlive[i] && !r.alive) spawnWreck(i, r.rx, r.ry);
                    prevAlive[i] = r.alive;
                }
                Iterator<Wreck> wit = wrecks.iterator();
                while (wit.hasNext()) {
                    Wreck wk = wit.next();
                    wk.life -= dt;
                    if (wk.life <= 0) { wit.remove(); continue; }
                    float fade = Math.min(1f, wk.life / WRECK_FADE);
                    if (rnd.nextFloat() < dt * 9f * fade) spawnSmoke(wk.x, wk.y, false);
                }
            }
            // Compensação visual limitada: o cliente continua a receber
            // posições e velocidades autoritativas, sem simular dano/regras.
            if (!net.isHost && !game.training)
                game.updateClientVisualPose(dt,net.stateAgeMs(),net.latencyMs(),net.processingDelayMs(),net.mySlot,joyX,joyY);
            // Emissores contínuos, limitados por tempo e massa global de partículas.
            if(screen==Screen.GAME&&game.phase==Game.PH_FIGHT){
                for(Game.Robot r:game.robots){
                    if(r==null||!r.alive)continue;
                    float frac=r.hp/Math.max(1,r.maxHp);
                    if(frac<.45f&&rnd.nextFloat()<dt*14f)spawnSmoke(r.rx,r.ry,frac<.22f);
                    float cs=(float)Math.cos(r.rangle),sn=(float)Math.sin(r.rangle);
                    if(r.sawTime>0&&rnd.nextFloat()<dt*23f)
                        spawnSparks(r.rx+cs*80f,r.ry+sn*80f,2,0xFFFFD884);
                    if(boostFx[r.slot]>0&&rnd.nextFloat()<dt*48f) {
                        float x=r.rx-cs*44,y=r.ry-sn*44;
                        spawnDirectional(x,y,r.rangle+(float)Math.PI,.36f,2,0xFF85EAFF);
                        if(rnd.nextBoolean())spawnSmoke(x,y,false);
                    }
                }
                for(Game.Projectile p:game.projectiles){
                    if(rnd.nextFloat()<dt*30f){
                        float x=p.x-(float)Math.cos(p.angle)*22f,y=p.y-(float)Math.sin(p.angle)*22f;
                        spawnSmoke(x,y,true);
                        spawnDirectional(x,y,p.angle+(float)Math.PI,.28f,1,0xFFFFBE57);
                    }
                }
            }
            for(int i=particles.size()-1;i>=0;i--){
                Particle p=particles.get(i);
                p.life-=dt;
                if(p.life<=0){
                    int last=particles.size()-1;
                    if(i!=last)particles.set(i,particles.get(last));
                    particles.remove(last);
                    recycledParticles.add(p);
                    continue;
                }
                p.x+=p.vx*dt;p.y+=p.vy*dt;
                float drag=Math.max(0,1f-dt*(p.kind==SMOKE?1.35f:2.3f));
                p.vx*=drag;p.vy*=drag;
                if(p.kind==SMOKE)p.y-=30f*dt;
                p.rotation+=p.spin*dt;
            }
            Iterator<FloatText> ft = floatTexts.iterator();
            while (ft.hasNext()) {
                FloatText t = ft.next();
                t.life -= dt; t.y -= 62f * dt;
                if (t.life <= 0) ft.remove();
            }
        }

        private int particleBudget(){return !advancedGraphics?120:lowFxDetail?180:FX_PARTICLE_LIMIT;}
        private Particle particle(float x,float y,float vx,float vy,float life,float size,int color,int kind){
            if(particles.size()>=particleBudget())return null;
            Particle p=recycledParticles.isEmpty()?new Particle():recycledParticles.remove(recycledParticles.size()-1);
            p.x=x;p.y=y;p.vx=vx;p.vy=vy;p.maxLife=p.life=life;p.size=size;p.color=color;p.kind=kind;
            p.rotation=rnd.nextFloat()*360f;p.spin=(rnd.nextFloat()-.5f)*500f;
            particles.add(p);
            return p;
        }

        private void spawnDirectional(float x,float y,float angle,float spread,int n,int color){
            for(int i=0;i<n&&particles.size()<particleBudget();i++){
                float a=angle+(rnd.nextFloat()-.5f)*spread*2f;
                float speed=170+rnd.nextFloat()*440;
                particle(x,y,(float)Math.cos(a)*speed,(float)Math.sin(a)*speed,
                    .18f+rnd.nextFloat()*.34f,2f+rnd.nextFloat()*3.5f,color,SPARK);
            }
        }
        private void spawnSparks(float x,float y,int n,int color){
            spawnDirectional(x,y,0,(float)Math.PI,n,color);
        }
        private void spawnExplosion(float x,float y,int n){
            for(int i=0;i<n&&particles.size()<particleBudget();i++){
                double a=rnd.nextDouble()*Math.PI*2;
                float cs=(float)Math.cos(a),sn=(float)Math.sin(a);
                int kind=i%7==0?SMOKE:i%5==0?DEBRIS:i%3==0?EMBER:SPARK;
                float speed=kind==SMOKE?45+rnd.nextFloat()*115:100+rnd.nextFloat()*580;
                float life=kind==SMOKE?.85f+rnd.nextFloat()*.65f:.28f+rnd.nextFloat()*.57f;
                float size=kind==SMOKE?38+rnd.nextFloat()*33:kind==EMBER?9+rnd.nextFloat()*13:3+rnd.nextFloat()*5f;
                int col=kind==DEBRIS?0xFFA49380:kind==EMBER?0xFFFF8D45:0xFFFFC571;
                particle(x+cs*4,y+sn*4,cs*speed,sn*speed,life,size,col,kind);
            }
        }
        private void spawnVortex(float x,float y){
            for(int i=0;i<36&&particles.size()<particleBudget();i++){
                double a=i*Math.PI*2/36;
                float cs=(float)Math.cos(a),sn=(float)Math.sin(a);
                float r=Game.VORTEX_RADIUS*(.74f+rnd.nextFloat()*.26f);
                particle(x+cs*r,y+sn*r,-cs*720-sn*170,-sn*720+cs*170,
                    .42f+rnd.nextFloat()*.16f,3+rnd.nextFloat()*3,0xFFFFAC64,SPARK);
            }
        }
        private void spawnRing(float x,float y,int color,int count){
            for(int i=0;i<count&&particles.size()<particleBudget();i++){
                double a=(i+rnd.nextFloat()*.5f)*Math.PI*2/count;
                float speed=270+rnd.nextFloat()*300;
                particle(x,y,(float)Math.cos(a)*speed,(float)Math.sin(a)*speed,
                    .32f+rnd.nextFloat()*.23f,3f+rnd.nextFloat()*3f,color,SPARK);
            }
        }
        private void spawnSmoke(float x,float y,boolean fire){
            if(particles.size()>=particleBudget())return;
            boolean hot=fire&&rnd.nextFloat()<.34f;
            particle(x+(rnd.nextFloat()-.5f)*15,y+(rnd.nextFloat()-.5f)*15,
                (rnd.nextFloat()-.5f)*45f,-14f+rnd.nextFloat()*15,
                hot?.24f+rnd.nextFloat()*.38f:.64f+rnd.nextFloat()*.70f,
                hot?12+rnd.nextFloat()*15:23+rnd.nextFloat()*23,hot?0xFFFFA458:0xFF56616B,
                hot?EMBER:SMOKE);
        }

        // ---------- desenho ----------
        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            synchronized (stateLock) {
                try {
                btnRects.clear(); btnIds.clear();
                int w = getWidth(), h = getHeight();
                if (w == 0 || h == 0) return;
                switch (screen) {
                    case MENU: drawMenu(canvas, w, h); break;
                    case SETTINGS: drawSettings(canvas,w,h); break;
                    case DIAGNOSTIC: drawDiagnostic(canvas,w,h); break;
                    case DIAG_ADDRESS: drawDiagnosticAddress(canvas,w,h); break;
                    case SCAN: drawScan(canvas, w, h); break;
                    case LOBBY: drawLobby(canvas, w, h, false); break;
                    case TRAIN_SETUP: drawLobby(canvas, w, h, true); break;
                    case GAME: drawGame(canvas, w, h); break;
                    case SCORE: drawScore(canvas, w, h); break;
                }
                if (screen != Screen.LOBBY && System.currentTimeMillis() < statusUntil && !statusMsg.isEmpty())
                    drawStatusPill(canvas, w, h);
                } catch (Throwable t) {
                    registrarErro("desenho da tela", t);
                } finally {
                    canvas.restoreToCount(1);
                }
            }
        }

        // Solid-color, high-contrast industrial interface. All primitives are supported
        // by the shared Android / Java2D / Core Graphics adapters.
        private static final int UI_INK = 0xFFEAF5F5, UI_MUTED = 0xFF93AFB8;
        private static final int UI_TEAL = 0xFF61E4D3, UI_ORANGE = 0xFFFF8A53;
        private static final int UI_PANEL = 0xEC10212B, UI_EDGE = 0xFF35535D;

        private void uiRect(Canvas c, float x, float y, float r, float b, int color) {
            paint.setShader(null); paint.setStyle(Paint.Style.FILL); paint.setColor(color);
            c.drawRect(x,y,r,b,paint);
        }

        private void uiLine(Canvas c, float x, float y, float a, float b, float width, int color) {
            paint.setShader(null); paint.setStyle(Paint.Style.FILL); paint.setStrokeWidth(width);
            paint.setColor(color); c.drawLine(x,y,a,b,paint);
        }

        private void uiPanel(Canvas c, RectF r, float radius, float width, int fill, int edge) {
            paint.setShader(null); paint.setStyle(Paint.Style.FILL); paint.setColor(fill);
            c.drawRoundRect(r,radius,radius,paint);
            if ((edge >>> 24) != 0) {
                paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(width); paint.setColor(edge);
                c.drawRoundRect(r,radius,radius,paint);
                paint.setStyle(Paint.Style.FILL);
            }
        }

        private String uiFit(Paint p, String value, float maxW) {
            if (value == null || maxW <= 0) return "";
            if (p.measureText(value) <= maxW) return value;
            String ell = "…";
            if (p.measureText(ell) > maxW) return "";
            int lo = 0, hi = value.length();
            while (lo < hi) {
                int mid = (lo + hi + 1) / 2;
                if (p.measureText(value.substring(0, mid) + ell) <= maxW) lo = mid;
                else hi = mid - 1;
            }
            return value.substring(0,lo).trim() + ell;
        }

        private void uiLabel(Canvas c, String label, float x, float baseline, float size,
                             float width, int color, Paint.Align align, boolean bold) {
            Paint p = bold ? textPaint : uiBody;
            p.setShader(null); p.setTextSize(size); p.setTextAlign(align); p.setColor(color);
            float trial=size;
            while (trial>size*.83f && label!=null && p.measureText(label)>width) {
                trial*=.94f; p.setTextSize(trial);
            }
            c.drawText(uiFit(p,label,width),x,baseline,p);
        }

        /** Minimal background with faint texture, technical grid and edge markers. */
        private void menuBackground(Canvas c, int w, int h) {
            paint.setShader(null); paint.setStyle(Paint.Style.FILL); paint.setColor(0xFFFFFFFF);
            if (menuBmp != null) c.drawBitmap(menuBmp, null, new RectF(0,0,w,h), paint);
            else c.drawColor(0xFF07131B);
            paint.setShader(new LinearGradient(0,0,w,h,0xF007141D,0xE30B202A,Shader.TileMode.CLAMP));
            c.drawRect(0,0,w,h,paint); paint.setShader(null);
            float step = Math.max(20f, h * .15f);
            for (float x = 0; x < w; x += step) uiLine(c,x,0,x,h,1,0x102D7B8A);
            for (float y = 0; y < h; y += step) uiLine(c,0,y,w,y,1,0x102D7B8A);
            uiRect(c,0,0,w,h*.008f,UI_ORANGE);
            uiRect(c,0,h*.994f,w,h,0xFF1D3E46);
        }

        private void menuHeading(Canvas c, int w, int h, String title, String detail, int accent) {
            uiLabel(c,"S M A S H   /   ARENA",w*.027f,h*.050f,h*.028f,w*.25f,UI_TEAL,Paint.Align.LEFT,true);
            uiLabel(c,"COMBATE MECÂNICO",w*.973f,h*.050f,h*.025f,w*.24f,UI_MUTED,Paint.Align.RIGHT,false);
            uiLabel(c,title,w*.5f,h*.112f,h*.066f,w*.82f,accent,Paint.Align.CENTER,true);
            uiLabel(c,detail,w*.5f,h*.155f,h*.031f,w*.93f,UI_MUTED,Paint.Align.CENTER,false);
        }

        private void uiBar(Canvas c, float x, float y, float width, float height, float fraction, int color) {
            uiRect(c,x,y,x+width,y+height,0xFF29424D);
            uiRect(c,x,y,x+width*Math.max(0,Math.min(1,fraction)),y+height,color);
        }

        /** Trunca com reticências para caber em maxW, na fonte/tamanho
         *  atuais do textPaint. Texto dinâmico longo (nickname de 14
         *  caracteres etc.) nunca invade o vizinho (v1.5). */
        private String fitText(String s, float maxW) {
            if (s == null) return "";
            if (maxW <= 0) return "";
            if (textPaint.measureText(s) <= maxW) return s;
            String ell = "…";
            float ellW = textPaint.measureText(ell);
            if (ellW > maxW) return "";
            int lo = 0, hi = s.length();
            while (lo < hi) {
                int mid = (lo + hi + 1) / 2;
                if (textPaint.measureText(s.substring(0, mid)) + ellW <= maxW) lo = mid;
                else hi = mid - 1;
            }
            return s.substring(0, lo).trim() + ell;
        }

        /** Desenha texto centrado encolhendo a fonte até caber em maxW
         *  (mínimo minSize; abaixo disso, trunca com reticências). */
        private void drawCenteredFit(Canvas c, String s, float cx, float y,
                                     float maxW, float baseSize, float minSize) {
            float size = baseSize;
            textPaint.setTextSize(size);
            while (size > minSize && textPaint.measureText(s) > maxW) {
                size *= 0.92f;
                textPaint.setTextSize(size);
            }
            textPaint.setTextAlign(Paint.Align.CENTER);
            c.drawText(fitText(s, maxW), cx, y, textPaint);
        }

        /** Aviso temporário ("X entrou na sala!" etc.) em faixa própria com
         *  fundo semitransparente, sem sobrepor rodapé nem botões (v1.5:
         *  antes era desenhado sobre o texto fixo do rodapé do lobby). */
        private void drawStatusPill(Canvas c, int w, int h) {
            float cy;
            switch (screen) {
                case LOBBY: cy = h * 0.745f; break;      // entre jogadores e INICIAR
                case TRAIN_SETUP: cy = h * 0.838f; break; // entre dificuldade e LUTAR
                case GAME: cy = h * 0.158f; break;        // abaixo do placar do HUD
                default: cy = h * 0.042f; break;          // topo, acima dos títulos
            }
            textPaint.setTextSize(h * 0.032f);
            String msg = fitText(statusMsg, w * 0.90f);
            float tw = textPaint.measureText(msg);
            float padX = h * 0.030f, pillH = h * 0.052f;
            RectF r = new RectF(w / 2f - tw / 2 - padX, cy - pillH / 2,
                                w / 2f + tw / 2 + padX, cy + pillH / 2);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xED0D2029);
            c.drawRoundRect(r, pillH / 2, pillH / 2, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(2.5f);
            paint.setColor(UI_TEAL);
            c.drawRoundRect(r, pillH / 2, pillH / 2, paint);
            paint.setStyle(Paint.Style.FILL);
            textPaint.setTextAlign(Paint.Align.CENTER);
            textPaint.setColor(UI_INK);
            c.drawText(msg, w / 2f, cy + h * 0.011f, textPaint);
        }

        private void button(Canvas c, String id, String label, float cx, float cy, float bw, float bh, int color, boolean enabled) {
            RectF r = new RectF(cx - bw / 2, cy - bh / 2, cx + bw / 2, cy + bh / 2);
            if (screen != Screen.GAME) {
                boolean selected = color == 0xFF24744A || color == 0xFF2E8B4F && (id.equals("pronto") || id.equals("aceitar"));
                boolean primary = id.equals("criar") || id.equals("lutar") || id.equals("iniciar")
                    || id.equals("aceitar") || id.equals("pronto");
                boolean caution = color == 0xFF7A3A2E;
                int accent = selected ? UI_TEAL : primary || caution ? UI_ORANGE : UI_TEAL;
                int fill = !enabled ? 0xE91A2A30 : primary ? (selected ? UI_TEAL : UI_ORANGE)
                    : selected ? 0xFF20443F : 0xF0162933;
                int edge = !enabled ? 0xFF34454B : primary || selected ? accent : UI_EDGE;
                uiPanel(c,r,bh*.13f,Math.max(1f,bh*.022f),fill,edge);
                int labelColor = !enabled ? 0xFF647A82 : primary ? 0xFF102129 : UI_INK;
                if (enabled && !primary && bw > bh*1.55f) {
                    uiRect(c,cx-bw/2+bh*.06f,cy-bh*.30f,cx-bw/2+bh*.105f,cy+bh*.30f,accent);
                }
                uiLabel(c,label,cx,cy+bh*.135f,bh*.37f,bw-bh*.25f,labelColor,Paint.Align.CENTER,true);
                if (enabled) { btnRects.add(r); btnIds.add(id); }
                return;
            }
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(enabled ? color : 0xFF3A3F4A);
            c.drawRoundRect(r, bh * 0.28f, bh * 0.28f, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(3f);
            paint.setColor(0xFF0B0D12);
            c.drawRoundRect(r, bh * 0.28f, bh * 0.28f, paint);
            paint.setStyle(Paint.Style.FILL);
            textPaint.setTextAlign(Paint.Align.CENTER);
            textPaint.setTextSize(bh * 0.40f);
            textPaint.setColor(enabled ? Color.WHITE : 0xFF9AA3B2);
            c.drawText(fitText(label, bw * 0.92f), cx, cy + bh * 0.145f, textPaint);
            if (enabled) { btnRects.add(r); btnIds.add(id); }
        }

        private String displayedIp() {
            // Evita enumerar interfaces de rede a cada quadro, inclusive no Android.
            long now = System.nanoTime();
            if (displayedIp == null || now - ipUpdatedAt >= 1_000_000_000L) {
                displayedIp = Net.localIp();
                ipUpdatedAt = now;
            }
            return displayedIp;
        }

        private void drawMenu(Canvas c, int w, int h) {
            menuBackground(c,w,h);
            float x = w*.035f;
            uiRect(c,x,h*.048f,x+w*.075f,h*.059f,UI_TEAL);
            uiLabel(c,"S M A S H   /   SISTEMA DE ARENA",x,h*.105f,h*.029f,w*.405f,UI_MUTED,Paint.Align.LEFT,true);
            uiLabel(c,"SMASH",x,h*.258f,Math.min(h*.185f,w*.102f),w*.425f,UI_INK,Paint.Align.LEFT,true);
            uiLabel(c,"COMBATE MECÂNICO",x,h*.308f,h*.041f,w*.405f,UI_ORANGE,Paint.Align.LEFT,true);
            // Hero bay: large portrait of the selected robot framed like a launch gantry.
            RectF bay = new RectF(x,h*.344f,w*.442f,h*.887f);
            uiPanel(c,bay,h*.020f,h*.0028f,UI_PANEL,UI_EDGE);
            uiLabel(c,"01    //    HANGAR",x+w*.022f,h*.393f,h*.025f,w*.33f,UI_TEAL,Paint.Align.LEFT,true);
            float cx = w*.2385f, cy = h*.600f, rad = Math.min(w*.155f,h*.196f);
            paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(h*.002f);
            paint.setColor(0x8034525C); c.drawCircle(cx,cy,rad,paint); c.drawCircle(cx,cy,rad*.77f,paint);
            paint.setColor(0xC756AFAF);
            c.drawArc(cx-rad,cy-rad,cx+rad,cy+rad,25,73,false,paint);
            c.drawArc(cx-rad,cy-rad,cx+rad,cy+rad,205,73,false,paint);
            paint.setStyle(Paint.Style.FILL);
            Bitmap model = previews[Game.clampType(myType)*4 + Game.clampType(myType)];
            if (model != null) {
                float size = Math.min(w*.35f,h*.437f);
                paint.setColor(0xFFFFFFFF);
                c.save();
                c.rotate((float)Math.sin(timeSec*.85f)*3f,cx,cy);
                c.drawBitmap(model,null,new RectF(cx-size/2,cy-size/2,cx+size/2,cy+size/2),paint);
                c.restore();
            }
            uiLabel(c,Game.TYPE_NAMES[myType],x+w*.022f,h*.820f,h*.041f,w*.36f,UI_INK,Paint.Align.LEFT,true);
            uiLabel(c,"CHASSI ATIVO  /  PRONTO PARA COMBATE",x+w*.022f,h*.861f,h*.022f,w*.36f,UI_MUTED,Paint.Align.LEFT,false);

            float rx = w*.482f, mid = w*.725f, bw = w*.47f, bh = h*.095f;
            uiLabel(c,"02    //    CENTRAL DE COMANDO",rx,h*.105f,h*.029f,w*.47f,UI_TEAL,Paint.Align.LEFT,true);
            uiLabel(c,"Entre na arena",rx,h*.206f,h*.076f,w*.47f,UI_INK,Paint.Align.LEFT,true);
            uiLabel(c,"Escolha o modo de combate para iniciar.",rx,h*.259f,h*.032f,w*.47f,UI_MUTED,Paint.Align.LEFT,false);
            uiLine(c,rx,h*.295f,w*.96f,h*.295f,h*.002f,UI_EDGE);
            button(c,"nome","OPERADOR  /  "+playerName+"  ✎",mid,h*.385f,bw,bh*.82f,0xFF2A4A7F,true);
            button(c,"criar","CRIAR PARTIDA  ›",mid,h*.500f,bw,bh,0xFFC22E2E,true);
            button(c,"procurar","ENTRAR EM PARTIDA NA REDE",mid,h*.615f,bw,bh,0xFF1E6FB8,true);
            button(c,"treino","CENTRO DE TREINAMENTO  /  IA",mid,h*.730f,bw,bh,0xFF2E8B4F,true);
            button(c,"pontuacao","RANKING  /  "+score.winsOf(myId)+" VITÓRIAS",mid,h*.845f,bw,bh,0xFF8A6D1F,true);
            button(c,"mudo",audio.muted ? "SOM: OFF" : "SOM: ON",w*.090f,h*.951f,w*.15f,bh*.65f,0xFF444B5A,true);
            button(c,"config","CONFIGURAÇÕES",w*.275f,h*.951f,w*.195f,bh*.65f,0xFF245D60,true);
            if(supportsExit())button(c,"sairapp","SAIR DO JOGO",w*.465f,h*.951f,w*.165f,bh*.65f,0xFF733D44,true);
            uiLabel(c,"v"+Game.VERSION+"  /  IP "+displayedIp()+"   •   MESMA WI-FI E VERSÃO",w*.963f,h*.965f,h*.027f,w*.405f,UI_MUTED,Paint.Align.RIGHT,false);
        }

        private final RectF musicSlider=new RectF(), effectsSlider=new RectF();
        private int sliderPointer=-1;
        private float sliderSpan;
        private boolean sliderMusic;
        private void volumeSlider(Canvas c, int w,int h,float y,String name,int val,boolean music){
            float l=w*.07f,r=w*.457f;
            uiLabel(c,name,l,y,h*.043f,r-l,UI_INK,Paint.Align.LEFT,true);
            uiLabel(c,val+"%",r,y,h*.043f,w*.12f,UI_TEAL,Paint.Align.RIGHT,true);
            RectF slider=music?musicSlider:effectsSlider;
            slider.set(l+h*.12f,y+h*.035f,r-h*.12f,y+h*.145f);
            float cy=slider.centerY();
            float start=l+h*.12f;sliderSpan=r-l-h*.24f;
            uiBar(c,start,cy-h*.009f,sliderSpan,h*.018f,val/100f,UI_TEAL);
            paint.setShader(null);paint.setStyle(Paint.Style.FILL);paint.setColor(UI_TEAL);
            c.drawCircle(start+sliderSpan*val/100f,cy,h*.028f,paint);
            button(c,music?"music-":"effects-","−",l+h*.048f,cy,h*.092f,h*.092f,0xFF245D60,true);
            button(c,music?"music+":"effects+","+",r-h*.048f,cy,h*.092f,h*.092f,0xFF245D60,true);
        }
        private void sliderAt(float x,boolean music){
            RectF r=music?musicSlider:effectsSlider;
            changeVolume(music,Math.round(100*Math.max(0,Math.min(1,(x-r.centerX()+sliderSpan/2)/Math.max(1,sliderSpan)))));
        }

        private void drawSettings(Canvas c,int w,int h){
            menuBackground(c,w,h);
            menuHeading(c,w,h,"CONFIGURAÇÕES","Personalize seu Smash. Preferências salvas neste aparelho.",UI_INK);
            float m=w*.034f;
            uiPanel(c,new RectF(m,h*.20f,w*.49f,h*.835f),h*.019f,h*.0028f,UI_PANEL,UI_EDGE);
            uiPanel(c,new RectF(w*.51f,h*.20f,w-m,h*.835f),h*.019f,h*.0028f,UI_PANEL,UI_EDGE);
            uiLabel(c,"01  /  ÁUDIO",w*.07f,h*.26f,h*.031f,w*.38f,UI_TEAL,Paint.Align.LEFT,true);
            volumeSlider(c,w,h,h*.342f,"Música",musicVolume,true);
            volumeSlider(c,w,h,h*.557f,"Efeitos sonoros",effectsVolume,false);
            button(c,"mudo",audio.muted?"SOM GERAL: DESLIGADO":"SOM GERAL: LIGADO",w*.263f,h*.767f,w*.386f,h*.079f,audio.muted?0xFF444B5A:0xFF24744A,true);
            uiLabel(c,"02  /  GRÁFICOS",w*.545f,h*.26f,h*.031f,w*.38f,UI_TEAL,Paint.Align.LEFT,true);
            button(c,"graphicsSimple","SIMPLES",w*.643f,h*.365f,w*.196f,h*.105f,advancedGraphics?0xFF444B5A:0xFF24744A,true);
            button(c,"graphicsAdvanced","AVANÇADOS",w*.847f,h*.365f,w*.196f,h*.105f,advancedGraphics?0xFF24744A:0xFF444B5A,true);
            uiLabel(c,advancedGraphics?"Qualidade completa • iluminação e efeitos":"Mais leve • 3D com menos efeitos",w*.745f,h*.457f,h*.032f,w*.402f,UI_MUTED,Paint.Align.CENTER,false);
            uiLine(c,w*.545f,h*.495f,w*.945f,h*.495f,h*.002f,UI_EDGE);
            uiLabel(c,"03  /  SISTEMA",w*.545f,h*.553f,h*.030f,w*.38f,UI_TEAL,Paint.Align.LEFT,true);
            button(c,"diagnostic","DIAGNÓSTICO DE REDE  ›",w*.745f,h*.625f,w*.40f,h*.09f,0xFF245D60,true);
            if(supportsUpdates())button(c,"atualizacoes","VERIFICAR ATUALIZAÇÕES",w*.745f,h*.748f,w*.40f,h*.09f,0xFF245D60,true);
            else uiLabel(c,"Versão instalada: "+Game.VERSION,w*.745f,h*.751f,h*.034f,w*.40f,UI_MUTED,Paint.Align.CENTER,false);
            button(c,"backSettings","‹  VOLTAR",w*.15f,h*.929f,w*.22f,h*.088f,0xFF444B5A,true);
            uiLabel(c,"SMASH  /  v"+Game.VERSION,w*.963f,h*.942f,h*.03f,w*.38f,UI_MUTED,Paint.Align.RIGHT,true);
        }

        private String ms(double n){return n<0||!Double.isFinite(n)?"—":String.format(Locale.US,"%.1f ms",n);}
        private void diagMetric(Canvas c,int w,int h,int col,int row,String name,String value,int color){
            float l=w*(.047f+col*.303f),t=h*(.425f+row*.163f);
            uiPanel(c,new RectF(l,t,l+w*.292f,t+h*.149f),h*.016f,h*.002f,0xF0162933,UI_EDGE);
            uiLabel(c,name,l+w*.014f,t+h*.04f,h*.026f,w*.26f,UI_MUTED,Paint.Align.LEFT,true);
            uiLabel(c,value,l+w*.014f,t+h*.112f,h*.056f,w*.26f,color,Paint.Align.LEFT,true);
        }
        private void drawDiagnostic(Canvas c,int w,int h){
            menuBackground(c,w,h);
            menuHeading(c,w,h,"DIAGNÓSTICO LAN","No mesmo Wi-Fi: inicie o servidor em um aparelho e o cliente no outro.",UI_INK);
            NetworkDiagnostic.Snapshot current=diagnostic.snapshot();
            boolean running=current.running;
            if(!running&&lanLatencyModeRequested())setLanLatencyMode(false);
            NetworkDiagnostic.Snapshot d=running?current:lastDiagnostic!=null?lastDiagnostic:current;
            button(c,"diagHost","INICIAR SERVIDOR",w*.185f,h*.245f,w*.275f,h*.09f,0xFF24744A,!running);
            button(c,"diagClient","CONECTAR CLIENTE",w*.5f,h*.245f,w*.275f,h*.09f,0xFF245D60,!running);
            button(c,"diagStop","PARAR TESTE",w*.815f,h*.245f,w*.275f,h*.09f,0xFF7A3A2E,running);
            uiLabel(c,"IP LOCAL: "+displayedIp()+"  /  UDP "+NetworkDiagnostic.PORT,w*.047f,h*.331f,h*.032f,w*.51f,UI_TEAL,Paint.Align.LEFT,true);
            button(c,"diagWifi",diagnosticLowLatency?"WI-FI BAIXA LATÊNCIA: ON":"WI-FI BAIXA LATÊNCIA: OFF",w*.77f,h*.331f,w*.36f,h*.067f,diagnosticLowLatency?0xFF24744A:0xFF444B5A,!running);
            String status=running?(current.host?"SERVIDOR":"CLIENTE")+"  •  "+(current.connected?"Recebendo pacotes de "+current.peer:current.host?"Aguardando cliente…":"Aguardando resposta de "+current.peer):lastDiagnostic!=null?"TESTE ENCERRADO • último resultado":"PRONTO PARA TESTE";
            String err=!diagnosticError.isEmpty()?diagnosticError:current.error;
            if(err!=null&&!err.isEmpty())status=err;
            String lock=running&&lanLatencyModeRequested()?"  •  WI-FI LL ✓":"";
            uiLabel(c,status+lock,w*.5f,h*.406f,h*.033f,w*.90f,err!=null&&!err.isEmpty()?UI_ORANGE:UI_INK,Paint.Align.CENTER,true);
            // Se o sistema devolver mensagem longa, o detalhe continua acessível
            // sem depender do rótulo curto que pode ser truncado pela largura.
            if(err!=null&&!err.isEmpty())
                button(c,"diagError","DETALHES DO ERRO",w*.80f,h*.94f,w*.30f,h*.078f,0xFF7A3A2E,true);
            int pingColor=d.avgMs<0?UI_MUTED:d.avgMs<40?UI_TEAL:d.avgMs<100?0xFFFFCB5D:UI_ORANGE;
            diagMetric(c,w,h,0,0,"RTT MÉDIO",ms(d.avgMs),pingColor);
            diagMetric(c,w,h,1,0,"RTT P95",ms(d.p95Ms),UI_INK);
            diagMetric(c,w,h,2,0,"PICO RTT",ms(d.maxMs),UI_INK);
            diagMetric(c,w,h,0,1,"RTT MÍNIMO",ms(d.minMs),UI_INK);
            diagMetric(c,w,h,1,1,"JITTER",ms(d.jitterMs),UI_INK);
            diagMetric(c,w,h,2,1,"PERDA DE PACOTES",d.lossPercent<0?"—":String.format(Locale.US,"%.1f%%",d.lossPercent),d.lossPercent>1?UI_ORANGE:UI_INK);
            uiLabel(c,"Enviados: "+d.sent+"   •   Recebidos: "+d.received+"   •   Perdidos: "+d.lost+"   •   "+(d.elapsedMs/1000)+" s",w*.50f,h*.792f,h*.037f,w*.89f,UI_INK,Paint.Align.CENTER,true);
            uiLabel(c,"RTT atual: "+ms(d.rttMs)+"   •   Último pacote: "+(d.ageMs<0?"—":d.ageMs+" ms")+(d.host?"   •   Intervalo no host: "+ms(d.hostGapMs):""),w*.50f,h*.835f,h*.029f,w*.90f,UI_MUTED,Paint.Align.CENTER,false);
            uiLabel(c,(d.host?"Host: "+d.hostReceived+" recebidos / "+d.hostEchoed+" ecos   •   ":"")+"UDP 30 Hz, sem partida nem renderização 3D",w*.50f,h*.875f,h*.028f,w*.90f,UI_MUTED,Paint.Align.CENTER,false);
            button(c,"backDiagnostic","‹  CONFIGURAÇÕES",w*.16f,h*.939f,w*.255f,h*.078f,0xFF444B5A,true);
            if(err==null||err.isEmpty())uiLabel(c,"Compare ON/OFF em ambos os aparelhos por 30–60 s.",w*.963f,h*.951f,h*.03f,w*.65f,UI_TEAL,Paint.Align.RIGHT,false);
        }
        private void drawDiagnosticAddress(Canvas c,int w,int h){
            menuBackground(c,w,h);
            menuHeading(c,w,h,"ENDEREÇO DO SERVIDOR","Digite o IP exibido no outro aparelho com o servidor iniciado.",UI_INK);
            uiPanel(c,new RectF(w*.23f,h*.19f,w*.77f,h*.31f),h*.015f,h*.003f,UI_PANEL,UI_TEAL);
            uiLabel(c,diagnosticAddress.isEmpty()?"ex.: 192.168.1.10":diagnosticAddress,w*.5f,h*.272f,h*.064f,w*.50f,diagnosticAddress.isEmpty()?UI_MUTED:UI_TEAL,Paint.Align.CENTER,true);
            String[] keys={"1","2","3","4","5","6","7","8","9",".","0","⌫"};
            for(int i=0;i<keys.length;i++)
                button(c,"ipKey"+i,keys[i],w*(.32f+(i%3)*.18f),h*(.394f+(i/3)*.125f),w*.163f,h*.10f,0xFF245D60,true);
            button(c,"backAddress","VOLTAR",w*.125f,h*.94f,w*.20f,h*.085f,0xFF444B5A,true);
            button(c,"clearAddress","LIMPAR",w*.5f,h*.94f,w*.20f,h*.085f,0xFF444B5A,true);
            button(c,"submitAddress","CONECTAR",w*.84f,h*.94f,w*.25f,h*.085f,0xFF24744A,!diagnosticAddress.isEmpty());
        }

        private void drawScore(Canvas c, int w, int h) {
            menuBackground(c,w,h);
            menuHeading(c,w,h,"RANKING","Apenas vitórias no multiplayer com pessoas valem pontos.",UI_INK);
            List<Score.Entry> table = score.sorted();
            float top = h*.265f, rowH = h*.057f, left=w*.19f, right=w*.81f;
            uiPanel(c,new RectF(left-h*.016f,h*.19f,right+h*.016f,h*.807f),h*.015f,h*.002f,UI_PANEL,UI_EDGE);
            uiLabel(c,"POSIÇÃO",left+w*.02f,h*.235f,h*.025f,w*.1f,UI_TEAL,Paint.Align.LEFT,true);
            uiLabel(c,"OPERADOR",left+w*.16f,h*.235f,h*.025f,w*.25f,UI_TEAL,Paint.Align.LEFT,true);
            uiLabel(c,"VITÓRIAS",right-w*.02f,h*.235f,h*.025f,w*.12f,UI_TEAL,Paint.Align.RIGHT,true);
            int maxRows = 9, myPos = -1;
            for (int i=0;i<table.size();i++) if(table.get(i).id.equals(myId)){myPos=i;break;}
            for (int i=0;i<table.size() && i<maxRows;i++) {
                Score.Entry e=table.get(i); boolean mine=e.id.equals(myId);
                float y=top+i*rowH, baseline=y+rowH*.60f;
                uiPanel(c,new RectF(left,y,right,y+rowH*.88f),h*.008f,h*.002f,
                    mine?0xFF21433F:0xFF132A34,mine?UI_TEAL:0xFF1B3641);
                uiLabel(c,(i<9?"0":"")+(i+1),left+w*.022f,
                    baseline,h*.033f,w*.10f,mine?UI_TEAL:UI_MUTED,Paint.Align.LEFT,true);
                uiLabel(c,e.nick+(mine?"  (você)":""),left+w*.16f,baseline,h*.033f,w*.32f,UI_INK,Paint.Align.LEFT,true);
                uiLabel(c,Integer.toString(e.wins),right-w*.022f,baseline,h*.033f,w*.095f,UI_TEAL,Paint.Align.RIGHT,true);
            }
            if(table.size()<=1) uiLabel(c,"Vença sua primeira partida em rede para subir no ranking.",
                w*.5f,h*.83f,h*.029f,w*.85f,UI_MUTED,Paint.Align.CENTER,false);
            else if(myPos>=maxRows) uiLabel(c,"Sua posição: "+(myPos+1)+"º  /  "+score.winsOf(myId)+" vitórias",
                w*.5f,h*.83f,h*.029f,w*.85f,UI_MUTED,Paint.Align.CENTER,false);
            else uiLabel(c,"Treinos não contam pontos. A tabela é sincronizada nas partidas em rede.",
                w*.5f,h*.83f,h*.027f,w*.86f,UI_MUTED,Paint.Align.CENTER,false);
            button(c,"voltar","‹  VOLTAR",w*.5f,h*.915f,w*.34f,h*.10f,0xFF444B5A,true);
        }

        private void drawScan(Canvas c, int w, int h) {
            menuBackground(c,w,h);
            menuHeading(c,w,h,"SALAS NA REDE","Toque numa sala para entrar • Mesma Wi-Fi e mesma versão (v"+Game.VERSION+").",UI_INK);
            long now=System.currentTimeMillis();
            float y=h*.30f;
            if(rooms.isEmpty()) {
                uiPanel(c,new RectF(w*.15f,h*.22f,w*.85f,h*.75f),h*.018f,h*.002f,UI_PANEL,UI_EDGE);
                float cx=w*.5f, cy=h*.43f, r=h*.12f;
                paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(h*.004f);paint.setColor(0xFF315C65);
                c.drawCircle(cx,cy,r,paint);c.drawCircle(cx,cy,r*.60f,paint);
                paint.setColor(UI_TEAL);c.drawArc(cx-r,cy-r,cx+r,cy+r,timeSec*120f,58,false,paint);
                paint.setStyle(Paint.Style.FILL);paint.setColor(UI_TEAL);c.drawCircle(cx,cy,h*.012f,paint);
                uiLabel(c,"PROCURANDO SALAS"+repetir(".",1+(int)(timeSec*2)%3),cx,h*.62f,h*.045f,w*.65f,UI_INK,Paint.Align.CENTER,true);
                uiLabel(c,"Outro jogador precisa tocar em CRIAR PARTIDA.",cx,h*.68f,h*.033f,w*.65f,UI_MUTED,Paint.Align.CENTER,false);
            }
            for(int i=0;i<rooms.size() && i<5;i++) {
                Net.Room r=rooms.get(i);boolean fresh=now-r.lastSeen<6000, same=r.version.equals(Game.VERSION);
                String suffix="   /   "+r.players+"/"+r.max+"    v"+r.version+(same?"":"   VERSÃO DIFERENTE")+(fresh?"":"   Sem sinal");
                textPaint.setTextSize(h*.105f*.37f);
                float available=w*.78f-h*.105f*.25f;
                String label=uiFit(textPaint,"Sala de "+r.hostName,available-textPaint.measureText(suffix))+suffix;
                button(c,"sala"+i,label,w*.5f,y,w*.78f,h*.103f,same?0xFF1E6FB8:0xFF7A3A2E,fresh);
                y+=h*.120f;
            }
            button(c,"rescan","BUSCAR NOVAMENTE",w*.30f,h*.90f,w*.34f,h*.10f,0xFF2E8B4F,true);
            button(c,"voltar","‹  VOLTAR",w*.70f,h*.90f,w*.34f,h*.10f,0xFF444B5A,true);
        }

        private void drawRobotCards(Canvas c, int w, int h, float topY) {
            float cardW=w*.225f,cardH=h*.40f;
            for(int t=0;t<4;t++) {
                float cx=w*.135f+t*w*.243f, left=cx-cardW/2, right=cx+cardW/2;
                boolean selected=t==myType;
                RectF r=new RectF(left,topY,right,topY+cardH);
                uiPanel(c,r,h*.016f,h*(selected?.004f:.002f),
                    selected?0xF517343B:0xF013252F,selected?UI_TEAL:UI_EDGE);
                uiRect(c,left+cardW*.04f,topY+cardH*.045f,left+cardW*.20f,topY+cardH*.06f,selected?UI_TEAL:0xFF42626D);
                uiLabel(c,"0"+(t+1),left+cardW*.06f,topY+cardH*.135f,h*.031f,cardW*.15f,UI_MUTED,Paint.Align.LEFT,true);
                uiLabel(c,selected?"ATIVO":"CHASSI",right-cardW*.07f,topY+cardH*.13f,h*.021f,cardW*.55f,selected?UI_TEAL:UI_MUTED,Paint.Align.RIGHT,true);
                float cy=topY+cardH*.36f,rad=Math.min(cardW*.37f,cardH*.252f);
                paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(h*.002f);paint.setColor(selected?0xA756B7B2:0x8043616A);
                c.drawCircle(cx,cy,rad,paint); c.drawCircle(cx,cy,rad*.80f,paint);paint.setStyle(Paint.Style.FILL);
                Bitmap portrait=previews[t*4+Math.max(0,Math.min(3,net.mySlot))];
                if(portrait!=null){
                    float size=Math.min(cardW*.91f,cardH*.60f);
                    paint.setColor(0xFFFFFFFF);c.drawBitmap(portrait,null,new RectF(cx-size/2,cy-size/2,cx+size/2,cy+size/2),paint);
                }
                uiLabel(c,Game.TYPE_NAMES[t],cx,topY+cardH*.68f,h*.043f,cardW*.91f,UI_INK,Paint.Align.CENTER,true);
                uiLabel(c,Game.TYPE_DESC[t],cx,topY+cardH*.765f,h*.023f,cardW*.90f,UI_MUTED,Paint.Align.CENTER,false);
                uiLabel(c,"★ "+Game.POWER_NAMES[t][2]+" · "+Game.SUPER_DESC[t],cx,topY+cardH*.835f,h*.023f,cardW*.93f,0xFFFFD785,Paint.Align.CENTER,true);
                float barW=cardW*.38f, x1=left+cardW*.07f,x2=left+cardW*.55f;
                uiLabel(c,"VIDA  "+(int)Game.TYPE_HP[t],x1,topY+cardH*.886f,h*.022f,barW,UI_MUTED,Paint.Align.LEFT,true);
                uiLabel(c,"VEL  "+(int)Game.TYPE_SPEED[t],x2,topY+cardH*.886f,h*.022f,barW,UI_MUTED,Paint.Align.LEFT,true);
                uiBar(c,x1,topY+cardH*.92f,barW,cardH*.022f,Game.TYPE_HP[t]/150f,UI_TEAL);
                uiBar(c,x2,topY+cardH*.92f,barW,cardH*.022f,Game.TYPE_SPEED[t]/355f,UI_ORANGE);
                btnRects.add(r);btnIds.add("robo"+t);
            }
        }

        /** Cartão de opção com interruptor visual; clientes só consultam o valor do host. */
        private void drawOptionToggle(Canvas c, int w, int h, float left, float right,
                float top, float bottom, String id, String title, String onText, String offText,
                boolean checked, boolean editable) {
            RectF card=new RectF(left*w,top*h,right*w,bottom*h);
            uiPanel(c,card,h*.009f,h*.002f,UI_PANEL,UI_EDGE);
            float switchR=h*.023f, switchCX=right*w-h*.060f, switchY=(top+bottom)*h*.5f;
            RectF toggle=new RectF(switchCX-switchR*1.8f,switchY-switchR,
                switchCX+switchR*1.8f,switchY+switchR);
            float tx=left*w+h*.024f, textW=switchCX-switchR*1.8f-tx-h*.012f;
            uiLabel(c,title,tx,h*(top+(bottom-top)*.40f),h*.027f,textW,UI_INK,Paint.Align.LEFT,true);
            uiLabel(c,checked?onText:offText,tx,h*(top+(bottom-top)*.79f),h*.022f,textW,
                checked?UI_TEAL:UI_MUTED,Paint.Align.LEFT,true);
            int edge=checked?UI_TEAL:UI_EDGE;
            uiPanel(c,toggle,switchR,h*.002f,checked?0xFF28685D:0xFF263942,editable?edge:UI_EDGE);
            paint.setColor(checked?UI_TEAL:UI_MUTED);
            c.drawCircle(switchCX+(checked?1f:-1f)*switchR*.80f,switchY,switchR*.73f,paint);
            if(editable) { btnRects.add(card); btnIds.add(id); }
        }

        private void drawTrainingControls(Canvas c, int w, int h) {
            // Quantidade de bots e opções independentes de arena na mesma linha.
            uiPanel(c,new RectF(w*.0225f,h*.610f,w*.2525f,h*.712f),h*.009f,h*.002f,UI_PANEL,UI_EDGE);
            uiLabel(c,"ADVERSÁRIOS",w*.1375f,h*.638f,h*.022f,w*.155f,UI_MUTED,Paint.Align.CENTER,true);
            uiLabel(c,Integer.toString(trainBots),w*.1375f,h*.691f,h*.047f,w*.10f,UI_INK,Paint.Align.CENTER,true);
            button(c,"bots-","−",w*.058f,h*.661f,w*.048f,h*.077f,0xFF444B5A,trainBots>1);
            button(c,"bots+","+",w*.217f,h*.661f,w*.048f,h*.077f,0xFF444B5A,trainBots<3);

            drawOptionToggle(c,w,h,.265f,.495f,.610f,.712f,"treinoObstaculos",
                "OBSTÁCULOS","ATIVADOS","DESATIVADOS",trainObstacles,true);
            drawOptionToggle(c,w,h,.5075f,.7375f,.610f,.712f,"treinoPowerups",
                "POWER-UPS","ATIVADOS","DESATIVADOS",trainPowerups,true);
            drawOptionToggle(c,w,h,.75f,.9775f,.610f,.712f,"treinoCombo",
                "COMBO","ATIVADO","DESATIVADO",trainCombo,true);

            // Seletor segmentado: os três níveis compartilham o mesmo trilho e
            // o destaque âmbar diferencia a dificuldade do interruptor verde da arena.
            RectF difficultyCard=new RectF(w*.0225f,h*.724f,w*.7375f,h*.817f);
            uiPanel(c,difficultyCard,h*.009f,h*.002f,UI_PANEL,UI_EDGE);
            uiLabel(c,"DIFICULDADE",w*.045f,h*.766f,h*.032f,w*.17f,UI_INK,Paint.Align.LEFT,true);
            uiLabel(c,"INTELIGÊNCIA DOS BOTS",w*.045f,h*.797f,h*.019f,w*.17f,UI_MUTED,Paint.Align.LEFT,false);
            float left=w*.225f,right=w*.722f,top=h*.737f,bottom=h*.804f;
            uiPanel(c,new RectF(left,top,right,bottom),h*.014f,h*.002f,0xFF0B1820,UI_EDGE);
            Game.BotDifficulty[] levels=Game.BotDifficulty.values();
            float segmentW=(right-left)/levels.length;
            for(int i=0;i<levels.length;i++){
                Game.BotDifficulty level=levels[i];
                boolean selected=trainDifficulty==level;
                float x=left+i*segmentW, mid=x+segmentW*.5f;
                if (selected) uiPanel(c,new RectF(x+h*.004f,top+h*.004f,x+segmentW-h*.004f,bottom-h*.004f),
                    h*.010f,0,UI_ORANGE,0);
                else if(i>0 && trainDifficulty!=levels[i-1])
                    uiLine(c,x,top+h*.012f,x,bottom-h*.012f,h*.002f,UI_EDGE);
                uiLabel(c,level.label,mid,h*.781f,h*.036f,segmentW-h*.014f,selected?0xFF102129:UI_MUTED,
                    Paint.Align.CENTER,true);
                btnRects.add(new RectF(x,h*.724f,x+segmentW,h*.817f));
                btnIds.add("dificuldade"+i);
            }
            drawOptionToggle(c,w,h,.75f,.9775f,.724f,.817f,"treinoBestOf","PARTIDA","MELHOR DE 5","MELHOR DE 3",trainBestOf==5,true);
        }

        private void drawLobby(Canvas c, int w, int h, boolean training) {
            menuBackground(c,w,h);
            boolean prep=!training && game.phase==Game.PH_PREP;
            int prepSeg=Math.max(0,(int)Math.ceil(game.phaseTimer));
            String title=prep?"PREPARAÇÃO  /  "+prepSeg+"s":training?"CENTRO DE TREINAMENTO":net.isHost?"SUA SALA  /  HOST":"SALA DE COMBATE";
            String detail=prep?(myReady?"Pronto! Aguardando todos os jogadores.":"Selecione um robô e toque em ACEITAR E ENTRAR."):
                training?"Escolha seu robô  •  Configure os adversários e a arena":
                net.isHost?"IP da sala: "+displayedIp()+"  •  Seus amigos devem procurar partidas na mesma Wi-Fi":
                "Escolha seu robô e toque em PRONTO. O host começa a partida.";
            // Notificações do lobby usam a linha do cabeçalho; nunca cobrem os interruptores.
            if (!training && !prep && System.currentTimeMillis()<statusUntil && !statusMsg.isEmpty())
                detail=statusMsg;
            menuHeading(c,w,h,title,detail,prep && prepSeg<=3?UI_ORANGE:UI_INK);
            if(prep) uiBar(c,w*.15f,h*.168f,w*.70f,h*.014f,game.phaseTimer/Game.PREP_SECONDS,prepSeg<=3?UI_ORANGE:UI_TEAL);
            drawRobotCards(c,w,h,h*.19f);
            if(training) {
                drawTrainingControls(c,w,h);
                button(c,"lutar","LUTAR  ›",w*.5f,h*.905f,w*.36f,h*.11f,0xFFC22E2E,true);
                button(c,"voltar","‹  VOLTAR",w*.13f,h*.905f,w*.20f,h*.10f,0xFF444B5A,true);
            } else {
                for(int i=0;i<Game.MAX_PLAYERS;i++){
                    Game.Player p=game.players[i];float left=w*(.0225f+i*.243f), right=left+w*.225f;
                    uiPanel(c,new RectF(left,h*.605f,right,h*.716f),h*.009f,h*.002f,UI_PANEL,UI_EDGE);
                    uiRect(c,left+h*.008f,h*.619f,left+h*.016f,h*.703f,Game.SLOT_COLORS[i]);
                    uiLabel(c,p==null?"VAGA LIVRE":p.name,left+h*.028f,h*.647f,h*.034f,right-left-h*.080f,p==null?UI_MUTED:UI_INK,Paint.Align.LEFT,true);
                    String info=p==null?(game.fillBots?"BOT AO INICIAR":"AGUARDANDO"):
                        p.ai?Game.TYPE_NAMES[p.type]+"  •  BOT":Game.TYPE_NAMES[p.type]+"  •  "+score.winsOf(p.deviceId)+" V";
                    uiLabel(c,info,left+h*.028f,h*.691f,h*.023f,right-left-h*.07f,UI_MUTED,Paint.Align.LEFT,false);
                    if(p!=null && p.ready) uiLabel(c,"✓",right-h*.012f,h*.648f,h*.032f,h*.04f,UI_TEAL,Paint.Align.RIGHT,true);
                }
                // Configuração do host fica sempre visível; durante preparação está bloqueada.
                boolean editable=net.isHost && !prep;
                drawOptionToggle(c,w,h,.0225f,.2525f,.728f,.828f,"obstaculos",
                    "OBSTÁCULOS","ATIVADOS","DESATIVADOS",game.obstaclesEnabled,editable);
                drawOptionToggle(c,w,h,.265f,.495f,.728f,.828f,"powerups",
                    "POWER-UPS","ATIVADOS","DESATIVADOS",game.powerupsEnabled,editable);
                drawOptionToggle(c,w,h,.5075f,.7375f,.728f,.828f,"preencherBots",
                    "VAGAS LIVRES","COM BOTS","SÓ HUMANOS",game.fillBots,editable);
                drawOptionToggle(c,w,h,.75f,.9775f,.728f,.828f,"combo",
                    "COMBO","ATIVADO","DESATIVADO",game.comboEnabled,editable);

                if(prep) button(c,"aceitar",myReady?"PRONTO ✓  /  AGUARDANDO":"ACEITAR E ENTRAR  ›",
                    w*.5f,h*.908f,w*.52f,h*.115f,myReady?0xFF2E8B4F:0xFFC22E2E,true);
                else if(net.isHost){
                    boolean canStart=game.connectedHumans()>=2;
                    String startLabel=canStart?"INICIAR PARTIDA  /  "+(game.fillBots?Game.MAX_PLAYERS:game.playerCount())+" JOGADORES":
                        "AGUARDANDO 2 HUMANOS";
                    button(c,"iniciar",startLabel,w*.5f,h*.908f,w*.52f,h*.115f,0xFFC22E2E,canStart);
                } else button(c,"pronto",myReady?"PRONTO ✓  /  DESFAZER":"ESTOU PRONTO  ›",
                    w*.5f,h*.908f,w*.52f,h*.115f,myReady?0xFF2E8B4F:0xFFC22E2E,true);
                if(prep && net.isHost) button(c,"cancelarPrep","CANCELAR",w*.10f,h*.908f,w*.16f,h*.09f,0xFF444B5A,true);
                else button(c,"voltar","‹  SAIR",w*.10f,h*.908f,w*.16f,h*.09f,0xFF444B5A,true);
                drawOptionToggle(c,w,h,.782f,.9775f,.85f,.96f,"bestOf","PARTIDA",
                    "MELHOR DE 5","MELHOR DE 3",game.bestOf==5,editable);
            }
        }

        // Effects use cached sprites plus a few vector passes.  No per-frame
        // shaders, bitmap generation, framebuffer copies or lighting changes.
        private final Paint fx = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final List<Pulse> pulses = new ArrayList<>(FX_PULSE_LIMIT);
        private class Pulse {
            final Game.Event hit,from;
            final float radius,duration;
            float age;
            Pulse(Game.Event hit,Game.Event from,float radius){
                this.hit=hit;this.from=from;this.radius=radius;
                int code=hit.code;
                duration=code==Game.EV_EXPLOSION?.90f:code==Game.EV_MINE_BOOM?.72f:
                    code==Game.EV_HIT?.21f:code==Game.EV_MISSILE?.30f:code==Game.EV_MINE?.44f:
                    code==Game.EV_VORTEX?.82f:code==Game.EV_FORTRESS?.60f:code==Game.EV_BLINK?.52f:
                    code==Game.EV_DRAIN?.74f:code==Game.EV_COMBO?.76f:.62f;
                age=code==Game.EV_TESLA?-.04f*hit.amount:0;
            }
        }
        private void addPulse(Game.Event hit,Game.Event from,float radius){
            if(pulses.size()>=(advancedGraphics?FX_PULSE_LIMIT:16))pulses.remove(0);
            pulses.add(new Pulse(hit,from,radius));
        }
        private float sat(float x){return Math.max(0,Math.min(1,x));}
        private float easeOut(float t){float a=1-sat(t);return 1-a*a*a;}
        private void fxColor(int color,float alpha){
            fx.setColor((color&0x00ffffff)|((int)(255*sat(alpha))<<24));
        }
        private void fxStamp(Canvas c,int texture,float x,float y,float radius,float alpha){
            if(radius<=.2f||alpha<=.005f)return;
            fx.setStyle(Paint.Style.FILL);
            Bitmap image=effectTextures[texture];
            if(image!=null){
                fx.setColor(0xffffffff);fx.setAlpha((int)(255*sat(alpha)));
                effectRect.set(x-radius,y-radius,x+radius,y+radius);
                c.drawBitmap(image,null,effectRect,fx);
            }else{
                int color=texture==GLOW_CYAN?0x58dcff:texture==GLOW_VIOLET?0xc49aff:
                    texture==GLOW_GREEN?0x64ffbe:texture==GLOW_PINK?0xff80cf:
                    texture==TEX_SMOKE?0x48515c:0xffa84b;
                fxColor(color,alpha*.22f);c.drawCircle(x,y,radius,fx);
                fxColor(color,alpha*.40f);c.drawCircle(x,y,radius*.55f,fx);
                fxColor(0xffffff,alpha*.60f);c.drawCircle(x,y,radius*.23f,fx);
            }
            fx.setAlpha(255);
        }
        private void fxCircle(Canvas c,float x,float y,float radius,float width,int color,float alpha){
            if(radius<=1||alpha<=.005f)return;
            fx.setStyle(Paint.Style.STROKE);fx.setStrokeWidth(Math.max(1,width));fxColor(color,alpha);
            c.drawCircle(x,y,radius,fx);
        }
        private void fxArc(Canvas c,float x,float y,float radius,float start,float sweep,float width,int color,float alpha){
            if(radius<=1||alpha<=.005f)return;
            fx.setStyle(Paint.Style.STROKE);fx.setStrokeWidth(Math.max(1,width));fxColor(color,alpha);
            c.drawArc(x-radius,y-radius,x+radius,y+radius,start,sweep,false,fx);
        }
        private void fxLine(Canvas c,float x,float y,float x2,float y2,float width,int color,float alpha){
            if(alpha<=.005f)return;
            fx.setStyle(Paint.Style.STROKE);fx.setStrokeWidth(Math.max(1,width));fxColor(color,alpha);
            c.drawLine(x,y,x2,y2,fx);
        }
        private void energyRing(Canvas c,float x,float y,float radius,int color,float fade,float width){
            if(!lowFxDetail)fxCircle(c,x,y,radius,width*3f,color,fade*.12f);
            fxCircle(c,x,y,radius,width*1.25f,color,fade*.48f);
            fxCircle(c,x,y,radius,width*.42f,0xfff7e9,fade*.86f);
        }
        private void segmentedRing(Canvas c,float x,float y,float r,int count,float angle,int color,float fade){
            for(int i=0;i<count;i++)
                fxArc(c,x,y,r,angle+i*360f/count,210f/count,3,color,fade);
        }
        private void radialSpikes(Canvas c,float x,float y,float r,float length,int n,float angle,int color,float fade){
            for(int i=0;i<n;i++){
                double a=angle+i*Math.PI*2/n;
                float cs=(float)Math.cos(a),sn=(float)Math.sin(a);
                fxLine(c,x+cs*r,y+sn*r,x+cs*(r+length),y+sn*(r+length),2.4f,color,fade);
            }
        }

        private void drawPulse(Canvas c,Pulse p){
            if(p.age<0||p.radius<=0)return;
            float t=sat(p.age/p.duration),fade=(1-t)*(1-t);
            float x=p.hit.x,y=p.hit.y,r=p.radius,progress=easeOut(t);
            int code=p.hit.code;
            switch(code){
                case Game.EV_EXPLOSION:
                case Game.EV_MINE_BOOM: {
                    float flash=sat(1-t*3.4f);
                    fxStamp(c,TEX_FIRE,x,y,r*(.23f+.50f*progress),flash);
                    fxStamp(c,GLOW_AMBER,x,y,r*(.42f+.45f*progress),flash*.9f);
                    float rr=Math.max(12,r*progress);
                    energyRing(c,x,y,rr,0xffa455,fade,10);
                    fxCircle(c,x,y,rr*.88f,16,0xff8044,fade*.24f);
                    segmentedRing(c,x,y,rr*1.03f,12,15,0xffd890,fade*.72f);
                    break;
                }
                case Game.EV_HIT:
                case Game.EV_MISSILE:
                case Game.EV_MINE: {
                    fxStamp(c,code==Game.EV_MISSILE?TEX_FIRE:GLOW_AMBER,x,y,r*(.65f+.8f*t),fade*.9f);
                    energyRing(c,x,y,r*progress,0xffbc69,fade,4);
                    break;
                }
                case Game.EV_WAVE: {
                    float rr=r*progress;
                    fxStamp(c,GLOW_AMBER,x,y,105,fade*.6f);
                    energyRing(c,x,y,rr,0xff9b34,fade,11);
                    energyRing(c,x,y,rr*.77f,0xffd478,fade*.5f,5);
                    segmentedRing(c,x,y,rr*1.015f,14,t*48,0xffe6aa,fade*.8f);
                    radialSpikes(c,x,y,rr,22*(1-t),14,t*.9f,0xffd58f,fade*.5f);
                    break;
                }
                case Game.EV_EMP: {
                    float rr=r*progress;
                    fxStamp(c,GLOW_VIOLET,x,y,122,fade*.72f);
                    energyRing(c,x,y,rr,0xb37dff,fade,9);
                    segmentedRing(c,x,y,rr*.84f,16,-t*110,0xeacaff,fade*.84f);
                    segmentedRing(c,x,y,rr*.58f,9,t*140,0x925dff,fade*.64f);
                    radialSpikes(c,x,y,rr,22*(1-t),12,-t*.9f,0xdcb8ff,fade*.45f);
                    break;
                }
                case Game.EV_VORTEX: {
                    float rr=r*(1-t*.87f);
                    fxStamp(c,GLOW_AMBER,x,y,118,fade*.75f);
                    fxCircle(c,x,y,rr,9,0xffa05a,fade*.6f);
                    // Three curled plasma arms spin inward with the visual pull.
                    for(int arm=0;arm<3;arm++){
                        Path path=new Path();
                        int segments=lowFxDetail?14:21;
                        for(int j=0;j<=segments;j++){
                            float q=j/(float)segments;
                            float rad=22+rr*(1-q)*.94f;
                            double a=arm*Math.PI*2/3+q*4.5f+p.age*8;
                            float xx=x+rad*(float)Math.cos(a),yy=y+rad*(float)Math.sin(a);
                            if(j==0)path.moveTo(xx,yy);else path.lineTo(xx,yy);
                        }
                        fx.setStyle(Paint.Style.STROKE);fx.setStrokeWidth(15);fxColor(0xff7432,fade*.20f);c.drawPath(path,fx);
                        fx.setStrokeWidth(6);fxColor(0xffb36a,fade*.86f);c.drawPath(path,fx);
                        fx.setStrokeWidth(2.1f);fxColor(0xffedbe,fade*.68f);c.drawPath(path,fx);
                    }
                    energyRing(c,x,y,rr*.45f,0xffc07d,fade*.72f,5);
                    break;
                }
                case Game.EV_TESLA:
                    fxStamp(c,GLOW_CYAN,x,y,p.from==null?115:78,fade*.75f);
                    for(int i=0;i<6;i++)fxArc(c,x,y,44+t*38,i*60+p.age*190,26,4,0xc6faff,fade*.9f);
                    if(p.from==null)segmentedRing(c,x,y,r,16,-p.age*40,0x5ce1ff,fade*.34f);
                    break;
                case Game.EV_DRAIN:
                    fxStamp(c,GLOW_GREEN,x,y,110,fade*.76f);
                    energyRing(c,x,y,82*(1-t)+27,0x56ffb5,fade,6);
                    segmentedRing(c,x,y,r*(1-t*.65f),12,-p.age*95,0x73ffc7,fade*.45f);
                    break;
                case Game.EV_BLINK: {
                    float rr=p.hit.amount==0?r*(1-progress*.7f):r*progress;
                    fxStamp(c,GLOW_VIOLET,x,y,r*1.42f,fade*.75f);
                    energyRing(c,x,y,rr,0xc19aff,fade,7);
                    segmentedRing(c,x,y,rr*.81f,8,p.age*230,0xf0dfff,fade*.86f);
                    radialSpikes(c,x,y,rr,24*(1-t),10,p.age*4,0xd7bbff,fade*.76f);
                    break;
                }
                case Game.EV_FORTRESS:
                    fxStamp(c,GLOW_AMBER,x,y,134,fade*.66f);
                    energyRing(c,x,y,r*progress,0xffd176,fade,7);
                    segmentedRing(c,x,y,r*(.75f+.25f*t),6,30,0xfff0ba,fade*.9f);
                    break;
                case Game.EV_COMBO:
                    fxStamp(c,GLOW_PINK,x,y,145,fade*.75f);
                    energyRing(c,x,y,r*progress,0xff78cb,fade,11);
                    segmentedRing(c,x,y,r*progress*.78f,10,t*180,0xffd4ec,fade);
                    radialSpikes(c,x,y,r*progress,35*(1-t),10,t*1.7f,0xffb6e7,fade*.8f);
                    break;
                case Game.EV_PICKUP_LIGHTNING:
                case Game.EV_LIGHTNING_STRIKE:
                case Game.EV_PICKUP_SLOW: {
                    boolean slow=code==Game.EV_PICKUP_SLOW;
                    int color=slow?0xc0a0ff:0xffdc55;
                    fxStamp(c,slow?GLOW_VIOLET:GLOW_AMBER,x,y,145,fade*.85f);
                    energyRing(c,x,y,r*progress,color,fade,7);
                    radialSpikes(c,x,y,r*progress,25*(1-t),9,t*2,color,fade*.8f);break;
                }
                case Game.EV_PICKUP_HEALTH:
                case Game.EV_PICKUP_SHIELD: {
                    boolean heal=code==Game.EV_PICKUP_HEALTH;
                    int color=heal?0xff8aa8:0x57dfff;
                    fxStamp(c,heal?GLOW_PINK:GLOW_CYAN,x,y,112,fade*.62f);
                    energyRing(c,x,y,r*progress,color,fade,5);
                    segmentedRing(c,x,y,r*(.5f+.5f*t),6,-p.age*100,color,fade*.7f);
                    break;
                }
                default:break;
            }
            fx.setStyle(Paint.Style.FILL);fx.setAlpha(255);
        }

        private void boltStroke(Canvas c,Path line,int color,float fade){
            fx.setStyle(Paint.Style.STROKE);
            if(!lowFxDetail){fx.setStrokeWidth(24);fxColor(color,fade*.14f);c.drawPath(line,fx);}
            fx.setStrokeWidth(10);fxColor(color,fade*.62f);c.drawPath(line,fx);
            fx.setStrokeWidth(3.3f);fxColor(0xf8ffff,fade*.98f);c.drawPath(line,fx);
        }
        private void drawBolt(Canvas c,Pulse p){
            if(p.age<0||p.age>=p.duration*.82f||p.from==null)return;
            float t=sat(p.age/(p.duration*.82f)),fade=1-t;
            float dx=p.hit.x-p.from.x,dy=p.hit.y-p.from.y;
            float length=(float)Math.hypot(dx,dy);
            if(length<3)return;
            float nx=-dy/length,ny=dx/length;
            int code=p.hit.code;
            if(code==Game.EV_BLINK){
                // Streak of the teleport path; rapidly disappears behind destination.
                for(int k=0;k<3;k++){
                    float off=(k-1)*9;
                    fxLine(c,p.from.x+nx*off,p.from.y+ny*off,p.hit.x+nx*off,p.hit.y+ny*off,24-k*5,0xb68cff,fade*.16f);
                    fxLine(c,p.from.x+nx*off,p.from.y+ny*off,p.hit.x+nx*off,p.hit.y+ny*off,2.5f,0xf3dfff,fade*.74f);
                }
                for(int i=0;i<5;i++){
                    float q=(i+.5f)/5;
                    fxStamp(c,GLOW_VIOLET,p.from.x+dx*q,p.from.y+dy*q,37,fade*.65f);
                }
                return;
            }
            if(code==Game.EV_DRAIN){
                // Braided, flowing green stream: beads travel from victim into caster.
                for(int k=0;k<2;k++){
                    Path stream=new Path();stream.moveTo(p.from.x,p.from.y);
                    for(int i=1;i<13;i++){
                        float q=i/13f,amp=19*(float)Math.sin(Math.PI*q);
                        float wiggle=amp*(float)Math.sin(q*11-p.age*18+k*Math.PI);
                        stream.lineTo(p.from.x+dx*q+nx*wiggle,p.from.y+dy*q+ny*wiggle);
                    }
                    stream.lineTo(p.hit.x,p.hit.y);
                    boltStroke(c,stream,0x32fca3,fade*.74f);
                }
                for(int i=0;i<6;i++){
                    float q=(i/6f+t*1.65f)%1f;
                    fxStamp(c,GLOW_GREEN,p.from.x+dx*q,p.from.y+dy*q,25,fade*.86f);
                }
                fxStamp(c,GLOW_GREEN,p.hit.x,p.hit.y,76,fade*.82f);
                return;
            }
            // Multi-strand lightning, flickering at deterministic visual time.
            int n=Math.max(7,Math.min(15,(int)(length/22f)+3));
            float[] bx=boltXs,by=boltYs;
            Path bolt=new Path();bolt.moveTo(p.from.x,p.from.y);
            bx[0]=p.from.x;by[0]=p.from.y;
            for(int j=1;j<n;j++){
                float q=j/(float)n;
                float noise=(float)Math.sin(j*17.57f+(int)(p.age*43)*2.56f+p.hit.slot*6.1f);
                float off=22f*noise*(float)Math.sin(Math.PI*q);
                bx[j]=p.from.x+dx*q+nx*off;by[j]=p.from.y+dy*q+ny*off;
                bolt.lineTo(bx[j],by[j]);
            }
            bx[n]=p.hit.x;by[n]=p.hit.y;
            bolt.lineTo(p.hit.x,p.hit.y);
            boltStroke(c,bolt,code==Game.EV_LIGHTNING_STRIKE?0xffd86a:0x259fff,fade);
            for(int i=0;i<(lowFxDetail?2:3);i++){
                int j=1+i*(n-2)/3;
                float side=i%2==0?1:-1;
                Path branch=new Path();branch.moveTo(bx[j],by[j]);
                branch.lineTo(bx[j]+dx*.055f+nx*24*side,by[j]+dy*.055f+ny*24*side);
                branch.lineTo(bx[j]+dx*.11f+nx*43*side,by[j]+dy*.11f+ny*43*side);
                fx.setStyle(Paint.Style.STROKE);fx.setStrokeWidth(8);fxColor(0x4bcaff,fade*.21f);c.drawPath(branch,fx);
                fx.setStrokeWidth(2);fxColor(0xc5faff,fade*.75f);c.drawPath(branch,fx);
            }
            fxStamp(c,GLOW_CYAN,p.from.x,p.from.y,56,fade*.85f);
            fxStamp(c,GLOW_CYAN,p.hit.x,p.hit.y,75,fade*.85f);
        }

        private void drawObstacle(Canvas c, Game.Obstacle o) {
            c.save();
            c.translate(o.x, o.y);
            fx.setStyle(Paint.Style.FILL);
            fx.setColor(0xFF10141D);
            if (o.type == Game.Obstacle.FIRE) {
                float r = Game.Obstacle.PAD_RADIUS;
                c.drawCircle(0, 0, r, fx);
                fx.setStyle(Paint.Style.STROKE);
                fx.setStrokeWidth(8);
                fx.setColor(o.timer < 0 ? 0xFF515967 : 0xFFFF852C);
                c.drawCircle(0, 0, r - 4, fx);
                if (o.timer > 0) {
                    fx.setColor(0xFFFFEF68);
                    c.drawArc(8-r, 8-r, r-8, r-8, -90, 360 * o.timer / Game.Obstacle.DELAY, false, fx);
                }
                fx.setStyle(Paint.Style.FILL);
                fx.setColor(o.timer > 0 ? 0xFFFF3920 : o.timer < 0 ? 0xFF343B46 : 0xFF9E3916);
                c.drawCircle(0, 0, 56, fx);
                fx.setColor(0xFF191E26);
                for (int i = -2; i <= 2; i++)
                    c.drawRoundRect(-37, i*16-5, 37, i*16+5, 4, 4, fx);
            } else if (o.type == Game.Obstacle.SPIKES) {
                c.rotate(timeSec * 210);
                Path tooth = new Path();
                tooth.moveTo(-14, -41);
                tooth.lineTo(8, -Game.Obstacle.SPIKE_RADIUS);
                tooth.lineTo(12, -41);
                tooth.close();
                fx.setColor(0xFFE3EAF4);
                for (int i = 0; i < 12; i++) {
                    c.drawPath(tooth, fx);
                    c.rotate(30);
                }
                fx.setColor(0xFF171D28);
                c.drawCircle(0, 0, 49, fx);
                fx.setColor(0xFFE33B23);
                c.drawCircle(0, 0, 40, fx);
                fx.setColor(0xFF4D5968);
                c.drawCircle(0, 0, 29, fx);
                fx.setColor(0xFFE3EAF4);
                c.drawRect(-12, -12, 12, 12, fx);
            } else {
                if (o.type == Game.Obstacle.VERTICAL) c.rotate(90);
                float r = Game.Obstacle.WALL_RADIUS, end = Game.Obstacle.HALF_LENGTH + r;
                c.drawRoundRect(-end, -r, end, r, r, r, fx);
                fx.setColor(0xFF7E8996);
                c.drawRoundRect(-end+5, -r+4, end-5, r-10, r-6, r-6, fx);
                fx.setColor(0xFF222933);
                c.drawRect(-70, -22, 70, 16, fx);
                c.drawCircle(-88, -3, 8, fx);
                c.drawCircle(88, -3, 8, fx);
                fx.setColor(0xFFFFBD24);
                fx.setStrokeWidth(12);
                for (int i = -60; i < 60; i += 24) c.drawLine(i, 14, i+15, -20, fx);
            }
            c.restore();
        }

        private void drawFlames(Canvas c,Game.Obstacle o){
            float t=sat((o.timer+Game.Obstacle.COOLDOWN)/Game.Obstacle.FLASH);
            float flare=(float)Math.sin(Math.PI*t);
            fxStamp(c,GLOW_AMBER,o.x,o.y,108,flare*.72f);
            energyRing(c,o.x,o.y,Game.Obstacle.PAD_RADIUS,0xff973c,flare,.8f+flare*5);
            for(int i=-2;i<=2;i++){
                float flicker=.8f+.2f*(float)Math.sin(timeSec*37+i*7);
                float h=145*flare*flicker;
                float x=o.x+i*26,y=o.y+8;
                fxStamp(c,TEX_FIRE,x+(float)Math.sin(timeSec*13+i)*9,y-h*.52f,
                    (20+h*.38f)*flicker,flare*.92f);
                fxStamp(c,GLOW_AMBER,x,y-h*.73f,20+flare*18,flare*.65f);
            }
        }

        // ---------- arena ----------
        private void drawGame(Canvas c, int w, int h) {
            // No PC, reserve margens para o placar e os comandos.
            float scale = Math.min(w / Game.ARENA_W, h / Game.ARENA_H);
            if (DESKTOP) scale *= 0.77f;
            else scale *= .94f; // margem para a altura das paredes 3D e controles
            float ox = (w - Game.ARENA_W * scale) / 2f;
            float oy = DESKTOP ? h * 0.135f : (h - Game.ARENA_H * scale) / 2f;
            if(shake > 0.3f && !trainPaused) {
                ox+=(rnd.nextFloat()-.5f)*shake; oy+=(rnd.nextFloat()-.5f)*shake;
            }
            float[] wreckData=new float[wrecks.size()*6]; int idx=0;
            for(Wreck wk:wrecks) {
                wreckData[idx++]=wk.x;wreckData[idx++]=wk.y;wreckData[idx++]=wk.angle;
                wreckData[idx++]=wk.type;wreckData[idx++]=corSlot(wk.slot);wreckData[idx++]=wk.life;
            }
            boolean gpu=drawArena3D(new ArenaScene(game,w,h,scale,ox,oy,timeSec,wreckData));
            if(!gpu) c.drawColor(0xFF070B12);
            c.save();
            c.translate(ox, oy);
            c.scale(scale, scale);
            if(!gpu) {
                if (arenaBmp != null)
                    c.drawBitmap(arenaBmp, null, new RectF(0, 0, Game.ARENA_W, Game.ARENA_H), paint);
                else drawWalls(c);
                for (Game.Obstacle o : game.obstacles) drawObstacle(c, o);
            }
            for (Pulse pulse : pulses) drawPulse(c, pulse);
            // destroços no chão: camada abaixo de minas, partículas e robôs
            // vivos — quem passa por cima aparece por cima do destroço
            if(!gpu) for (Wreck wk : wrecks) drawWreck(c, wk);
            for (Game.Event hit : hammerHits)
                if (hit != null) drawHammerImpact(c, hit);
            // minas
            for(Game.Mine m:game.mines){
                if(!gpu)drawMine(c,m);
                drawMineFx(c,m);
            }
            for(Game.Powerup item:game.powerups) drawPickup(c,item,gpu);
            // particulas atras
            drawParticles(c, true);
            // robôs vivos (o morto vira destroço no chão, desenhado acima)
            for (Game.Robot r : game.robots) if (r != null && r.alive) drawRobot(c, r, gpu);
            for (Game.Obstacle o : game.obstacles)
                if (o.type == Game.Obstacle.FIRE && o.timer < -Game.Obstacle.COOLDOWN + Game.Obstacle.FLASH)
                    drawFlames(c, o);
            for (Pulse pulse : pulses) if (pulse.from != null) drawBolt(c, pulse);
            // misseis
            for(Game.Projectile p:game.projectiles){
                if(!gpu)drawMissile(c,p);
                drawProjectileFx(c,p);
            }
            drawParticles(c,false);
            // textos flutuantes
            textPaint.setTextAlign(Paint.Align.CENTER);
            textPaint.setTextSize(34f);
            for (FloatText t : floatTexts) {
                int alpha=(int)(255*sat(t.life/.5f));
                textPaint.setColor(0xff081018);textPaint.setAlpha(alpha);
                c.drawText(t.txt,t.x+1.8f,t.y+2.8f,textPaint);
                textPaint.setColor(t.color);textPaint.setAlpha(alpha);
                c.drawText(t.txt,t.x,t.y,textPaint);
            }
            textPaint.setAlpha(255);
            c.restore();

            long now=System.nanoTime();
            if(fpsSince==0||now-fpsSince>2_000_000_000L){fpsSince=now;fpsFrames=0;}
            fpsFrames++;
            if(now-fpsSince>=1_000_000_000L){fpsDisplay=(int)Math.round(fpsFrames*1e9/(now-fpsSince));fpsFrames=0;fpsSince=now;}
            drawHud(c, w, h);
            if (game.phase == Game.PH_COUNTDOWN) drawCountdown(c, w, h);
            if (game.phase == Game.PH_ROUND_END) drawRoundEnd(c, w, h);
            if (game.phase == Game.PH_MATCH_END) drawMatchEnd(c, w, h);
            if (waitingStart && net.isHost) drawWaitingStart(c, w, h);
            if (trainPaused && canPauseTraining()) drawTrainingPause(c, w, h);
        }

        private void drawTrainingPause(Canvas c, int w, int h) {
            // A sobreposição captura todo toque; nenhuma ação da arena fica acessível.
            btnRects.clear(); btnIds.clear();
            uiRect(c,0,0,w,h,0xAA071118);
            RectF box = new RectF(w*.285f,h*.25f,w*.715f,h*.76f);
            uiPanel(c,box,h*.025f,Math.max(1f,h*.003f),0xFB122630,UI_TEAL);
            uiLabel(c,"CENTRO DE TREINAMENTO",w*.5f,h*.337f,h*.029f,w*.38f,UI_MUTED,Paint.Align.CENTER,true);
            uiLabel(c,"PAUSADO",w*.5f,h*.465f,h*.085f,w*.38f,UI_INK,Paint.Align.CENTER,true);
            button(c,"retomarTreino","CONTINUAR  ›",w*.5f,h*.57f,w*.32f,h*.10f,0xFF21796E,true);
            button(c,"sairjogo","SAIR DO TREINO",w*.5f,h*.695f,w*.32f,h*.083f,0xFF344956,true);
        }

        /** Host esperando os clientes entrarem na partida (v1.5): aviso
         *  claro de quem falta, contagem congelada e volta ao lobby. */
        private void drawWaitingStart(Canvas c, int w, int h) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xB3000000);
            c.drawRect(0, h * 0.24f, w, h * 0.78f, paint);
            textPaint.setColor(0xFFFFE259);
            drawCenteredFit(c, "Aguardando " + nomesPendentes() + " entrar...",
                w / 2f, h * 0.42f, w * 0.92f, h * 0.062f, h * 0.036f);
            long restam = Math.max(0, (waitStartDeadline - System.currentTimeMillis() + 999) / 1000);
            textPaint.setColor(0xFFDDE6F2);
            drawCenteredFit(c, "A contagem começa quando todos estiverem na arena"
                    + " (ou automaticamente em " + restam + " s).",
                w / 2f, h * 0.495f, w * 0.92f, h * 0.034f, h * 0.024f);
            button(c, "cancelarInicio", "VOLTAR AO LOBBY", w / 2f, h * 0.63f,
                w * 0.38f, h * 0.105f, 0xFF444B5A, true);
        }

        private void drawWalls(Canvas c) {
            float W = Game.ARENA_W, H = Game.ARENA_H, t = Game.WALL;
            paint.setStyle(Paint.Style.FILL);
            // sombra interna
            paint.setColor(0x66000000);
            c.drawRect(0, t, W, t + 16, paint);
            c.drawRect(0, H - t - 16, W, H - t, paint);
            c.drawRect(t, 0, t + 16, H, paint);
            c.drawRect(W - t - 16, 0, W - t, H, paint);
            // corpo da parede
            paint.setShader(new LinearGradient(0, 0, 0, t, 0xFF6B7280, 0xFF2E333D, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, W, t, paint);
            paint.setShader(new LinearGradient(0, H - t, 0, H, 0xFF2E333D, 0xFF6B7280, Shader.TileMode.CLAMP));
            c.drawRect(0, H - t, W, H, paint);
            paint.setShader(new LinearGradient(0, 0, t, 0, 0xFF6B7280, 0xFF2E333D, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, t, H, paint);
            paint.setShader(new LinearGradient(W - t, 0, W, 0, 0xFF2E333D, 0xFF6B7280, Shader.TileMode.CLAMP));
            c.drawRect(W - t, 0, W, H, paint);
            paint.setShader(null);
            // luzes da parede pulsando
            for (int i = 0; i < 10; i++) {
                float x = 110 + i * (W - 220) / 9f;
                int col = ((int) (timeSec * 2) + i) % 2 == 0 ? 0xFFFF4444 : 0xFF771111;
                paint.setColor(col);
                c.drawCircle(x, t / 2, 9, paint);
                c.drawCircle(x, H - t / 2, 9, paint);
            }
            for (int i = 0; i < 6; i++) {
                float y = 110 + i * (H - 220) / 5f;
                int col = ((int) (timeSec * 2) + i) % 2 == 0 ? 0xFF4488FF : 0xFF113377;
                paint.setColor(col);
                c.drawCircle(t / 2, y, 9, paint);
                c.drawCircle(W - t / 2, y, 9, paint);
            }
        }

        private void drawPickup(Canvas c,Game.Powerup item,boolean gpu) {
            boolean heal=item.type==Game.Powerup.HEALTH;
            int col=heal?0xFFFF607B:item.type==Game.Powerup.SHIELD?0xFF64D7FF:item.type==Game.Powerup.LIGHTNING?0xFFFFD552:0xFFB393FF;
            float x=item.x,y=item.y;
            // Disco e símbolo também no modo compatível. O aro indica o tempo restante.
            if(!gpu){
                paint.setColor(0xDD14232E);
                c.drawCircle(x,y,29,paint);
                paint.setColor(col);
                c.save(); c.translate(x,y);
                if(heal){
                    c.drawCircle(-9,-7,11,paint);c.drawCircle(9,-7,11,paint);
                    Path heart=new Path();heart.moveTo(-19,-3);heart.lineTo(19,-3);heart.lineTo(0,20);heart.close();c.drawPath(heart,paint);
                }else if(item.type==Game.Powerup.LIGHTNING){
                    Path bolt=new Path();bolt.moveTo(3,-23);bolt.lineTo(-16,4);bolt.lineTo(-3,4);
                    bolt.lineTo(-8,24);bolt.lineTo(17,-5);bolt.lineTo(4,-5);bolt.close();c.drawPath(bolt,paint);
                }else if(item.type==Game.Powerup.SLOW){
                    paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(4);
                    c.drawCircle(0,0,19,paint);c.drawLine(0,0,0,-13,paint);c.drawLine(0,0,9,6,paint);
                    paint.setStyle(Paint.Style.FILL);
                }else{
                    Path shield=new Path();shield.moveTo(-18,-15);shield.lineTo(0,-20);shield.lineTo(18,-15);
                    shield.lineTo(15,6);shield.lineTo(0,21);shield.lineTo(-15,6);shield.close();c.drawPath(shield,paint);
                } c.restore();
            }
            paint.setStyle(Paint.Style.STROKE);
            paint.setColor(0xBB08151E);paint.setStrokeWidth(7);
            c.drawCircle(x,y,36,paint);
            paint.setColor(col);paint.setStrokeWidth(5);
            float remaining=Math.min(1,Math.max(0,item.life/Game.Powerup.LIFETIME));
            c.drawArc(new RectF(x-36,y-36,x+36,y+36),-90,360*remaining,false,paint);
            paint.setStyle(Paint.Style.FILL);
        }

        private void drawMine(Canvas c, Game.Mine m) {
            paint.setColor(0x55000000);
            c.drawOval(new RectF(m.x - 26, m.y - 14, m.x + 26, m.y + 18), paint);
            paint.setColor(Game.SLOT_COLORS[corSlot(m.owner)]);
            c.drawCircle(m.x, m.y, 24, paint);
            paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(4);
            paint.setColor(Game.SLOT_COLORS[corSlot(m.owner)]);
            c.drawCircle(m.x, m.y, 24, paint);
            paint.setStyle(Paint.Style.FILL);
            boolean blink = m.armTime <= 0 && ((int) (timeSec * 4) % 2 == 0);
            paint.setColor(blink ? 0xFFF2F5F9 : 0xFF232B34);
            c.drawCircle(m.x, m.y, 8, paint);
        }

        private void drawMissile(Canvas c, Game.Projectile p) {
            c.save();
            c.translate(p.x, p.y);
            c.rotate((float) Math.toDegrees(p.angle));
            paint.setColor(0xFFFFAA22);
            Path flame = new Path();
            flame.moveTo(-16, -7); flame.lineTo(-34 - rnd.nextFloat() * 16, 0); flame.lineTo(-16, 7); flame.close();
            c.drawPath(flame, paint);
            paint.setColor(0xFFD8DEE8);
            c.drawRoundRect(new RectF(-18, -8, 20, 8), 7, 7, paint);
            paint.setColor(Game.SLOT_COLORS[corSlot(p.owner)]);
            c.drawRect(6, -8, 14, 8, paint);
            paint.setColor(0xFFC22E2E);
            Path tip = new Path();
            tip.moveTo(20, -8); tip.lineTo(34, 0); tip.lineTo(20, 8); tip.close();
            c.drawPath(tip, paint);
            c.restore();
        }

        private void drawMineFx(Canvas c,Game.Mine m){
            float t=m.armTime>0?1-sat(m.armTime/.8f):.5f+.5f*(float)Math.sin(timeSec*8);
            int color=m.armTime>0?0xffc45f:0xff705a;
            fxStamp(c,GLOW_AMBER,m.x,m.y,38+9*t,.24f+.42f*t);
            fxArc(c,m.x,m.y,31,-90,m.armTime>0?360*t:360,3.5f,color,.5f+.5f*t);
            if(m.armTime<=0)fxCircle(c,m.x,m.y,36+7*t,2.5f,color,(1-t)*.46f);
        }
        private void drawProjectileFx(Canvas c,Game.Projectile p){
            float cs=(float)Math.cos(p.angle),sn=(float)Math.sin(p.angle);
            float flame=25+9*(float)Math.sin(timeSec*39+p.owner);
            float x=p.x-cs*24,y=p.y-sn*24;
            fxStamp(c,GLOW_AMBER,x,y,28,.74f);
            fxLine(c,x,y,x-cs*flame,y-sn*flame,11,0xff8d32,.5f);
            fxLine(c,x,y,x-cs*flame*.72f,y-sn*flame*.72f,4.5f,0xffe4a2,.94f);
            fxStamp(c,TEX_FIRE,x-cs*flame*.6f,y-sn*flame*.6f,22,.82f);
        }

        // Destroço no chão: marca de queimado + sprite do robô escurecido,
        // com fade-out no último segundo. Sem nome/vida (o robô já morreu).
        private void drawWreck(Canvas c, Wreck wk) {
            float fade = Math.max(0f, Math.min(1f, wk.life / WRECK_FADE));
            paint.setStyle(Paint.Style.FILL);
            // marca de queimado no piso
            paint.setColor(0xFF0B0C0F);
            paint.setAlpha((int) (150f * fade));
            c.drawOval(new RectF(wk.x - 62, wk.y - 44, wk.x + 62, wk.y + 48), paint);
            // anel fraco da cor do jogador, para saber de quem era
            if (wk.slot >= 0 && wk.slot < Game.MAX_PLAYERS) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(5f);
                paint.setColor(Game.SLOT_COLORS[wk.slot]);
                paint.setAlpha((int) (70f * fade));
                c.drawCircle(wk.x, wk.y, 58f, paint);
                paint.setStyle(Paint.Style.FILL);
            }
            // sprite escurecido ("a cara que morreu"), na posição/ângulo da morte
            int colorIdx = (wk.slot >= 0 && wk.slot < Game.MAX_PLAYERS) ? wk.slot : 0;
            Bitmap s = sprites[wk.type * 4 + colorIdx];
            float size = 160f;
            c.save();
            c.translate(wk.x, wk.y);
            c.rotate((float) Math.toDegrees(wk.angle) + 90f);
            paint.setColor(0xFFFFFFFF);
            paint.setAlpha((int) (235f * fade));
            paint.setColorFilter(wreckFilter);
            if (s != null) c.drawBitmap(s, null, new RectF(-size / 2, -size / 2, size / 2, size / 2), paint);
            paint.setColorFilter(null);
            // borrões de fuligem por cima do sprite
            paint.setColor(0xFF17191F);
            paint.setAlpha((int) (150f * fade));
            c.drawCircle(-14, 8, 26f, paint);
            c.drawCircle(18, -10, 20f, paint);
            c.restore();
            paint.setAlpha(255);
        }

        // Metal impact: a compact hot flash, ground ring and temporary fissures
        // centered at the real impact point, not at the whole robot.
        private void drawHammerImpact(Canvas c,Game.Event hit){
            float t=sat(hammerAge[hit.slot]/HAMMER_FX_DURATION),fade=(1-t)*(1-t);
            float x=hit.x,y=hit.y,rr=Game.HAMMER_RADIUS+62*easeOut(t);
            fxStamp(c,GLOW_AMBER,x,y,95,fade*.9f);
            fxStamp(c,TEX_FIRE,x,y,42,fade*.72f);
            energyRing(c,x,y,rr,0xffb05b,fade,8);
            energyRing(c,x,y,rr*.65f,0xffdb99,fade*.65f,4);
            for(int j=0;j<7;j++){
                double a=j*Math.PI*2/7+hit.slot*.34;
                float cs=(float)Math.cos(a),sn=(float)Math.sin(a);
                Path crack=new Path();crack.moveTo(x+cs*11,y+sn*11);
                float k=22+j%3*6;
                crack.lineTo(x+cs*k-sn*5,y+sn*k+cs*5);
                crack.lineTo(x+cs*(k+18),y+sn*(k+18));
                fx.setStyle(Paint.Style.STROKE);fx.setStrokeWidth(5);fxColor(0x1c1c24,fade*.8f);c.drawPath(crack,fx);
                fx.setStrokeWidth(2);fxColor(0xffcc7a,fade*.88f);c.drawPath(crack,fx);
            }
            fx.setStyle(Paint.Style.FILL);fx.setAlpha(255);
        }

        // Projeção superior do mesmo movimento vertical no fallback Canvas.
        private void drawHammer(Canvas c, Game.Robot r) {
            float pitch = Game.hammerPitch(r.hammerAge);
            float length = 105f*(float)Math.cos(pitch);
            float height = 48f+105f*(float)Math.sin(pitch);
            Paint p = hammerPaint;
            c.save();
            p.setStyle(Paint.Style.FILL); p.setAlpha(255);
            p.setColor(0xFF252D37);
            c.drawLine(0,0,length,0,p);
            p.setColor(0xFFADB6C1);
            p.setStrokeWidth(10); c.drawLine(0,0,length,0,p);
            c.translate(length,0);
            p.setColor(0x55232F3A);
            c.drawRoundRect(-16+height*.08f,-29+height*.08f,16+height*.08f,29+height*.08f,4,4,p);
            p.setColor(0xFF252D37); c.drawRoundRect(-16,-29,16,29,5,5,p);
            p.setColor(Game.SLOT_COLORS[r.slot]); c.drawRoundRect(-12,-25,12,25,4,4,p);
            p.setColor(0xFFBAC9D6); c.drawRect(-8,-20,8,20,p);
            c.restore();
        }

        private void drawRobot(Canvas c, Game.Robot r, boolean gpu) {
            if (!r.alive) return; // morto é destroço no chão (drawWreck), não robô
            // anel da cor do jogador
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(gpu?3.5f:6f);
            paint.setColor(Game.SLOT_COLORS[r.slot]);
            paint.setAlpha(210);
            c.drawCircle(r.rx, r.ry, 58f, paint);
            paint.setAlpha(255);
            paint.setStyle(Paint.Style.FILL);
            if(!gpu) {
            // sombra
            paint.setColor(0x66000000);
            c.drawOval(new RectF(r.rx - 52, r.ry - 30, r.rx + 58, r.ry + 56), paint);
            Bitmap s = sprites[r.type * 4 + r.slot];
            boolean swinging = r.type == 1;
            if (swinging) s = hammerBases[r.slot];
            float size = 160f;
            c.save();
            c.translate(r.rx, r.ry);
            c.rotate((float) Math.toDegrees(r.rangle) + 90f);
            if (s != null) c.drawBitmap(s, null, new RectF(-size / 2, -size / 2, size / 2, size / 2), paint);
            if (r.hitFlash > 0) {
                paint.setColor(0x88FFFFFF);
                c.drawCircle(0, 0, 52f, paint);
            }
            c.restore();
            if (swinging) {
                c.save();
                c.translate(r.rx, r.ry);
                c.rotate((float) Math.toDegrees(r.rangle));
                drawHammer(c, r);
                c.restore();
            }
            }
            // Blade is animated in the 3D scene; this low-overdraw corona
            // adds speed, heat and fine streaks without hiding the metal.
            if(r.sawTime>0){
                float x=r.rx+(float)Math.cos(r.rangle)*84f,y=r.ry+(float)Math.sin(r.rangle)*84f;
                float a=timeSec*1060f;
                fxStamp(c,GLOW_AMBER,x,y,61,.50f);
                for(int j=0;j<3;j++){
                    fxArc(c,x,y,41,a+j*120,76,13,0xffa03c,.16f);
                    fxArc(c,x,y,41,a+j*120,76,5,0xffd187,.82f);
                    fxArc(c,x,y,41,a+j*120+8,33,2.5f,0xffffe4,.98f);
                }
            }
            if(boostFx[r.slot]>0){
                float fade=sat(boostFx[r.slot]/.58f);
                float cs=(float)Math.cos(r.rangle),sn=(float)Math.sin(r.rangle);
                for(int j=-1;j<=1;j+=2){
                    float x=r.rx-cs*42-sn*j*17,y=r.ry-sn*42+cs*j*17;
                    float len=(52+36*fade)*(1+.12f*(float)Math.sin(timeSec*32+j));
                    fxStamp(c,GLOW_CYAN,x,y,45,fade*.81f);
                    fxLine(c,x,y,x-cs*len,y-sn*len,15,0x2dc8ff,fade*.35f);
                    fxLine(c,x,y,x-cs*len*.76f,y-sn*len*.76f,5,0xd3faff,fade*.95f);
                }
            }
            // Distinct barriers: Tesla's blue energy shell, hammer's golden
            // armor plates, and the collectable shield's finite arc.
            if(r.shieldTime>0)drawShieldFx(c,r);
            if(r.pickupShield>0&&r.pickupShieldTime>0){
                float frac=sat(r.pickupShield/Game.Powerup.SHIELD_HP);
                fxCircle(c,r.rx,r.ry,81,3,0x59dfff,.28f);
                fxArc(c,r.rx,r.ry,81,-90,360*frac,16,0x36cfff,.22f);
                fxArc(c,r.rx,r.ry,81,-90,360*frac,6,0xb4f6ff,.9f);
            }
            if(r.slowTime>0){
                float frac=sat(r.slowTime/Game.Powerup.SLOW_SECONDS);
                fxCircle(c,r.rx,r.ry,65,4,0xb393ff,.42f);
                fxArc(c,r.rx,r.ry,65,-90,360*frac,6,0xd8c5ff,.95f);
                textPaint.setColor(0xFFD8C5FF);textPaint.setTextSize(22);textPaint.setTextAlign(Paint.Align.CENTER);
                c.drawText("LENTO "+(int)Math.ceil(r.slowTime)+"s",r.rx,r.ry+77,textPaint);
            }
            // Stun: short orbiting discharges in addition to the familiar stars.
            if (r.stunTime > 0) {
                for(int j=0;j<3;j++)fxArc(c,r.rx,r.ry,61,timeSec*210+j*120,35,4,0xdab7ff,.76f);
                textPaint.setTextAlign(Paint.Align.CENTER);
                textPaint.setTextSize(30f);
                textPaint.setColor(0xFFFFE259);
                for (int i = 0; i < 3; i++) {
                    double a = timeSec * 5 + i * 2.1;
                    c.drawText("★", r.rx + (float) Math.cos(a) * 44f, r.ry - 58f + (float) Math.sin(a) * 10f, textPaint);
                }
            }
            drawRobotHealth(c, r);
        }

        private void drawShieldFx(Canvas c,Game.Robot r){
            boolean fortress=r.type==1;
            int color=fortress?0xffcb6a:0x58ccff;
            float radius=72+(float)Math.sin(timeSec*8)*2.5f;
            float fade=sat(r.shieldTime/.32f);
            fxCircle(c,r.rx,r.ry,radius,16,color,fade*.15f);
            fxCircle(c,r.rx,r.ry,radius,5,color,fade*.82f);
            for(int i=0;i<6;i++){
                double a=i*Math.PI/3+(fortress?.52f:timeSec*.55f),b=a+Math.PI/3;
                float x=r.rx+radius*(float)Math.cos(a),y=r.ry+radius*(float)Math.sin(a);
                float x2=r.rx+radius*(float)Math.cos(b),y2=r.ry+radius*(float)Math.sin(b);
                if(fortress){
                    fxLine(c,x,y,x2,y2,10,color,fade*.20f);
                    fxLine(c,x,y,x2,y2,3.5f,0xffe9b8,fade*.93f);
                }else fxArc(c,r.rx,r.ry,radius+5,(float)Math.toDegrees(a),29,3,0xcaf8ff,fade*.90f);
                fxStamp(c,fortress?GLOW_AMBER:GLOW_CYAN,x,y,13,fade*.68f);
            }
            fx.setStyle(Paint.Style.FILL);fx.setAlpha(255);
        }

        private void drawRobotHealth(Canvas c, Game.Robot r) {
            // barra de vida
            float bw = 104f, bh = 9f, x = r.rx - bw / 2, y = r.ry - 68f;
            paint.setColor(0xCC000000);
            c.drawRoundRect(new RectF(x - 2, y - 2, x + bw + 2, y + bh + 2), 6, 6, paint);
            float frac = Math.max(0f, r.hp / Math.max(1f, r.maxHp));
            paint.setColor(frac > 0.5f ? 0xFF3ED957 : (frac > 0.25f ? 0xFFFFC93C : 0xFFFF4444));
            if (frac > 0) c.drawRoundRect(new RectF(x, y, x + bw * frac, y + bh), 5, 5, paint);
        }

        private void drawParticles(Canvas c,boolean smokeOnly){
            for(Particle p:particles){
                if((p.kind==SMOKE)!=smokeOnly)continue;
                float a=sat(p.life/p.maxLife),age=1-a;
                if(p.kind==SMOKE){
                    // Textured soft-edge volume, grows as opacity dissipates.
                    fxStamp(c,TEX_SMOKE,p.x,p.y,p.size*(.70f+age*1.35f),
                        .63f*(float)Math.sqrt(a)*sat(age*9+.2f));
                }else if(p.kind==EMBER){
                    fxStamp(c,TEX_FIRE,p.x,p.y,p.size*(.68f+age*.60f),a*.85f);
                }else if(p.kind==DEBRIS){
                    float cs=(float)Math.cos(Math.toRadians(p.rotation)),sn=(float)Math.sin(Math.toRadians(p.rotation));
                    float xx=p.size*cs,yy=p.size*sn;
                    fxLine(c,p.x-xx,p.y-yy,p.x+xx,p.y+yy,p.size*.94f,0x453f39,a*.80f);
                    fxLine(c,p.x-xx,p.y-yy,p.x+xx,p.y+yy,2.2f,0xefd1a2,a*.83f);
                }else{
                    // Motion elongated sparks, warm/cool core and broad dim streak.
                    float len=.014f+.017f*a;
                    float x=p.x-p.vx*len,y=p.y-p.vy*len;
                    if(!lowFxDetail)fxLine(c,x,y,p.x,p.y,p.size*2f,p.color,a*.24f);
                    fxLine(c,x,y,p.x,p.y,Math.max(1.3f,p.size*.64f),p.color,a*.84f);
                    fx.setStyle(Paint.Style.FILL);fxColor(0xffffef,a*.94f);
                    c.drawCircle(p.x,p.y,Math.max(1,p.size*.45f),fx);
                }
            }
            fx.setStyle(Paint.Style.FILL);fx.setAlpha(255);
        }

        // Mantém o tamanho familiar no celular, mas limita a escala em tablets,
        // monitores e telas de muitos pixels. Densidade protege áreas de toque
        // em celulares de alta densidade; coordenadas são da View, não do FBO.
        private float controlHeight(int h) {
            float density = Math.max(1f, controlDensity());
            float cap = Math.max(320f*density, Math.min(480f*density,960f));
            return Math.min(h,cap);
        }
        private float joystickRadius(int w, int h) {
            return Math.min(controlHeight(h)*.16f,w*.13f);
        }
        private void powerRect(RectF rect,float x,float y,float radius) {
            rect.set(x-radius,y-radius,x+radius,y+radius);
        }
        private float layoutPowerButtons(int w,int h) {
            if (DESKTOP) {
                float r = Math.min(h*(game.comboEnabled?.082f:.095f),64f);
                float x = w*.923f;
                if (game.comboEnabled) {
                    powerRect(p1Rect,x,h*.25f,r);
                    powerRect(p2Rect,x,h*.46f,r);
                    powerRect(p3Rect,x,h*.67f,r);
                    powerRect(p4Rect,x,h*.88f,r);
                } else {
                    powerRect(p1Rect,x,h*.38f,r);
                    powerRect(p2Rect,x,h*.66f,r);
                    powerRect(p3Rect,x,h*.89f,r);
                    p4Rect.set(0,0,0,0);
                }
                return r;
            }
            float r=Math.min(controlHeight(h)*.105f,w*.074f);
            float margin=r*.35f;
            float right=w-r-margin,bottom=h-r-margin;
            float left=right-r*2.30f,upper=bottom-r*2.30f;
            powerRect(p1Rect,left,bottom,r);
            powerRect(p2Rect,right,bottom,r);
            powerRect(p3Rect,right,upper,r);
            if(game.comboEnabled) powerRect(p4Rect,left,upper,r);
            else p4Rect.set(0,0,0,0);
            return r;
        }
        private void drawHud(Canvas c, int w, int h) {
            // placar de rounds no topo
            textPaint.setTextAlign(Paint.Align.CENTER);
            textPaint.setTextSize(h * 0.040f);
            textPaint.setColor(0xFFFFFFFF);
            c.drawText("ROUND " + Math.max(1, game.round)+"  •  MD"+game.bestOf, w / 2f, h * 0.055f, textPaint);
            float chipW = w * 0.20f;
            for (int i = 0; i < Game.MAX_PLAYERS; i++) {
                Game.Player p = game.players[i];
                if (p == null) continue;
                float cx = w / 2f + (i - (game.playerCount() - 1) / 2f) * chipW;
                paint.setColor(0xDF0A151F);
                c.drawRoundRect(new RectF(cx - chipW / 2 + 4, h * 0.068f, cx + chipW / 2 - 4, h * 0.128f), 12, 12, paint);
                paint.setColor(Game.SLOT_COLORS[i]);
                c.drawCircle(cx - chipW / 2 + h * 0.032f, h * 0.098f, h * 0.016f, paint);
                textPaint.setTextSize(h * 0.032f);
                textPaint.setColor(p.connected ? 0xFFFFFFFF : 0xFF8892A4);
                String stars = repetir("★", Math.min(5, p.wins));
                // nickname truncado dentro do chip, estrelas preservadas
                float chipAvail = chipW - h * 0.075f;
                String chipTxt = stars.isEmpty() ? fitText(p.name, chipAvail)
                    : fitText(p.name, chipAvail - textPaint.measureText("  " + stars)) + "  " + stars;
                c.drawText(chipTxt, cx + h * 0.02f, h * 0.110f, textPaint);
            }
            // botoes pequenos: sair / som
            boolean pauseAvailable = canPauseTraining();
            float scale=DESKTOP?1f:controlHeight(h)/Math.max(1,h);
            float topH=h*(pauseAvailable?.060f:.075f)*scale;
            float topY=h*(pauseAvailable?.006f:.0175f)+topH*.5f;
            float topW=w*.10f*scale, pauseW=w*.124f*scale, edge=w*.005f;
            button(c, "sairjogo", "SAIR", edge+topW*.5f, topY, topW, topH, 0xCC243B4B, true);
            button(c, "mudo", audio.muted ? "SOM ✕" : "SOM ✓", w-edge-topW*.5f, topY, topW, topH, 0xCC243B4B, true);
            if (pauseAvailable)
                button(c, "pausarTreino", "Ⅱ  PAUSAR", edge+topW+w*.007f+pauseW*.5f, topY, pauseW, topH, 0xFF245D60, true);

            // Métricas lado a lado em um pequeno painel: FPS mede desenho,
            // PING mede ida e volta pelo protocolo (inclui espera por processamento).
            float metricX=w*.945f,metricWidth=w*.097f;
            textPaint.setTextAlign(Paint.Align.CENTER);
            textPaint.setTextSize(h*.024f);
            textPaint.setColor(0xFF76D9E3);
            c.drawText(fitText(fpsDisplay>0?fpsDisplay+" FPS":"— FPS",metricWidth),metricX,h*.111f,textPaint);
            int latency=game.training?0:net.latencyMs();
            textPaint.setColor(latency<0?0xFF9BA9B4:latency<=60?0xFF72E69C:latency<=120?0xFFFFD168:0xFFFF777C);
            String label=game.training?"LOCAL 0 ms":(net.isHost?"MAX ":"PING ")+(latency<0?"—":String.valueOf(latency))+" ms";
            c.drawText(fitText(label,metricWidth),metricX,h*.137f,textPaint);
            if(!game.training){
                // PING = rede/eco rápido. HOST = tempo em fila até o comando
                // ser aplicado à simulação, medido separadamente no anfitrião.
                int hostDelay=net.processingDelayMs();
                textPaint.setTextSize(h*.019f);
                textPaint.setColor(hostDelay<0?0xFF9BA9B4:hostDelay<=18?0xFF72E69C:hostDelay<=40?0xFFFFD168:0xFFFF777C);
                String hostDelayText="HOST "+(hostDelay<0?"—":("+"+hostDelay))+" ms";
                c.drawText(fitText(hostDelayText,metricWidth),metricX,h*.157f,textPaint);
                float line=.178f;
                if(!net.isHost&&net.mySlot>=0){
                    int age=net.stateAgeMs();
                    if(age>200||age<0){
                        textPaint.setColor(0xFFFF777C);
                        c.drawText(fitText(age<0?"SEM ESTADO":"ESTADO "+age+" ms",metricWidth),metricX,h*line,textPaint);
                        line+=.020f;
                    }
                }
                if(lanLatencyModeRequested()){
                    textPaint.setColor(0xFF76D9E3);
                    c.drawText("WI-FI LL ✓",metricX,h*line,textPaint);
                }
            }
            Game.Robot me = (net.mySlot >= 0 && net.mySlot < 4) ? game.robots[net.mySlot] : null;
            boolean iPlay = me != null && me.alive && game.phase == Game.PH_FIGHT && !trainPaused;
            if (DESKTOP) {
                textPaint.setTextAlign(Paint.Align.CENTER);
                textPaint.setTextSize(h * 0.026f);
                textPaint.setColor(0xFFB9C4D6);
                c.drawText("MOVER", w * 0.077f, h * 0.43f, textPaint);
                for (int i = 0; i < 4; i++) {
                    float x = w * 0.077f + (i == 0 ? 0 : i - 2) * h * 0.069f;
                    float y = h * (i == 0 ? 0.50f : 0.57f);
                    float half = h * 0.030f;
                    paint.setColor(0xFF203747);
                    c.drawRoundRect(x-half, y-half, x+half, y+half, 6, 6, paint);
                    textPaint.setColor(Color.WHITE);
                    c.drawText("WASD".substring(i, i+1), x, y + h * 0.010f, textPaint);
                }
            } else {
                // joystick
                float joyR = joystickRadius(w,h);
                float baseX = joyPointer >= 0 ? joyBaseX : joyR*1.55f;
                float baseY = joyPointer >= 0 ? joyBaseY : h-joyR*1.50f;
                paint.setColor(0x66334F60);
                c.drawCircle(baseX, baseY, joyR, paint);
                paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(3f);
                paint.setColor(0xA06BD5E1);
                c.drawCircle(baseX, baseY, joyR, paint);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(0xD1C7F6F8);
                float knobX = joyPointer >= 0 ? joyKnobX : baseX;
                float knobY = joyPointer >= 0 ? joyKnobY : baseY;
                c.drawCircle(knobX, knobY, joyR * 0.42f, paint);
            }
            // Mesmas caixas para desenho e toque; COMBO não reserva botão quando desligado.
            float btnR=layoutPowerButtons(w,h);
            drawPowerButton(c,p1Rect.centerX(),p1Rect.centerY(),btnR,1,me,iPlay);
            drawPowerButton(c,p2Rect.centerX(),p2Rect.centerY(),btnR,2,me,iPlay);
            drawPowerButton(c,p3Rect.centerX(),p3Rect.centerY(),btnR,3,me,iPlay);
            if(game.comboEnabled) drawPowerButton(c,p4Rect.centerX(),p4Rect.centerY(),btnR,4,me,iPlay);
            // minha vida
            if (me != null) {
                float bw = w * 0.30f, bh = h * 0.035f, x = w / 2f - bw / 2, y = h * (DESKTOP ? 0.96f : 0.945f);
                paint.setColor(0xCC000000);
                c.drawRoundRect(new RectF(x - 3, y - 3, x + bw + 3, y + bh + 3), 8, 8, paint);
                float frac = Math.max(0f, me.hp / Math.max(1f, me.maxHp));
                paint.setColor(frac > 0.5f ? 0xFF3ED957 : (frac > 0.25f ? 0xFFFFC93C : 0xFFFF4444));
                if (frac > 0) c.drawRoundRect(new RectF(x, y, x + bw * frac, y + bh), 7, 7, paint);
                textPaint.setTextSize(h * 0.030f);
                textPaint.setColor(0xFFFFFFFF);
                c.drawText(Game.TYPE_NAMES[me.type] + "  " + (int) Math.ceil(me.hp) + " HP",
                    w / 2f, y - h * 0.014f, textPaint);
                if (!me.alive && game.phase == Game.PH_FIGHT) {
                    textPaint.setTextSize(h * 0.055f);
                    textPaint.setColor(0xFFFF6666);
                    c.drawText("VOCÊ EXPLODIU! Aguardando o fim do round...", w / 2f, h * 0.30f, textPaint);
                }
            }
        }

        private void drawPowerButton(Canvas c, float cx, float cy, float r, int which, Game.Robot me, boolean enabled) {
            String label = which==4 ? "COMBO" : me != null ? Game.POWER_NAMES[me.type][which - 1] : ("PODER " + which);
            float cd = me == null ? 0 : (which == 1 ? me.cd1 : which==2?me.cd2:which==3?me.cd3:me.cd4);
            float cdMax = me == null ? 1 : (which == 1 ? Game.CD1[me.type] : which==2?Game.CD2[me.type]:which==3?Game.CD3[me.type]:Game.CD4);
            paint.setColor(!enabled || cd > 0 ? 0xAA2A2F3A : (which == 1 ? 0xD9C22E2E : which==2?0xD91E6FB8:which==3?0xEDA57019:0xDE7C3EBE));
            c.drawCircle(cx, cy, r, paint);
            paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(4f);
            paint.setColor(!enabled?0xFF7B8795:which==3?0xFFFFDA84:which==4?0xFFD9A8FF:0xFFFFFFFF);
            c.drawCircle(cx, cy, r, paint);
            if (cd > 0) {
                paint.setColor(0xFFFFC93C);
                paint.setStrokeWidth(8f);
                float frac = 1f - cd / cdMax;
                c.drawArc(new RectF(cx - r, cy - r, cx + r, cy + r), -90f, frac * 360f, false, paint);
            }
            paint.setStyle(Paint.Style.FILL);
            textPaint.setTextAlign(Paint.Align.CENTER);
            textPaint.setTextSize(r * 0.34f);
            float labelWidth=textPaint.measureText(label);
            if(labelWidth>r*1.78f)textPaint.setTextSize(r*.34f*r*1.78f/labelWidth);
            textPaint.setColor(0xFFFFFFFF);
            c.drawText(label, cx, cy + r * 0.12f, textPaint);
            if (DESKTOP) {
                textPaint.setTextSize(r * 0.25f);
                c.drawText(which == 1 ? "J / ESQ." : which==2?"K / DIR.":which==3?"L / SUPER":"U / COMBO", cx, cy - r * 0.33f, textPaint);
            }
            if(which==4&&!DESKTOP){textPaint.setTextSize(r*.23f);textPaint.setColor(0xFFE6C5FF);c.drawText("3 EM 1",cx,cy-r*.34f,textPaint);}
            if(which==3&&!DESKTOP){textPaint.setTextSize(r*.23f);textPaint.setColor(0xFFFFE7AE);c.drawText("★ SUPER",cx,cy-r*.34f,textPaint);}
            if (cd > 0) {
                textPaint.setTextSize(r * 0.30f);
                textPaint.setColor(0xFFFFE28A);
                c.drawText(String.format(java.util.Locale.US, "%.1f", cd), cx, cy + r * 0.55f, textPaint);
            }
        }

        private void drawCountdown(Canvas c, int w, int h) {
            float t = game.phaseTimer;
            String txt = t > 2.6f ? "3" : t > 1.6f ? "2" : t > 0.6f ? "1" : "SMASH!";
            float frac = t > 0.6f ? (t - 0.6f) % 1f : t / 0.6f;
            float size = h * (txt.equals("SMASH!") ? 0.24f : 0.34f) * (1.25f - frac * 0.25f);
            textPaint.setTextAlign(Paint.Align.CENTER);
            textPaint.setTextSize(size);
            textPaint.setColor(0xFF000000);
            c.drawText(txt, w / 2f + 6, h * 0.52f + 6, textPaint);
            textPaint.setColor(txt.equals("SMASH!") ? 0xFFFF4444 : 0xFFFFE259);
            c.drawText(txt, w / 2f, h * 0.52f, textPaint);
            textPaint.setTextSize(h * 0.045f);
            textPaint.setColor(0xFFFFFFFF);
            String title = "ROUND " + game.round + " — último sobrevivente vence!";
            if (game.round == 1 && !game.training)
                title = game.startedReady ? "TODOS PRONTOS! VAMOS COMEÇAR!" : "TEMPO ESGOTADO! VAMOS COMEÇAR!";
            drawCenteredFit(c, title, w / 2f, h * 0.19f, w * 0.76f, h * 0.045f, h * 0.030f);
            textPaint.setColor(0xFFE0F3F2);
            drawCenteredFit(c, "Prepare o direcional para a largada", w/2f, h*.63f, w*.54f, h*.032f, h*.023f);
        }

        private void drawRoundEnd(Canvas c, int w, int h) {
            paint.setColor(0x88000000);
            c.drawRect(0, h * 0.30f, w, h * 0.62f, paint);
            textPaint.setTextAlign(Paint.Align.CENTER);
            textPaint.setTextSize(h * 0.085f);
            if (game.roundWinner >= 0 && game.players[game.roundWinner] != null) {
                textPaint.setColor(Game.SLOT_COLORS[game.roundWinner]);
                drawCenteredFit(c, game.players[game.roundWinner].name + " VENCEU O ROUND " + game.round + "!",
                    w / 2f, h * 0.43f, w * 0.94f, h * 0.085f, h * 0.045f);
            } else {
                textPaint.setColor(0xFFFFFFFF);
                c.drawText("EMPATE! Ninguém pontuou.", w / 2f, h * 0.43f, textPaint);
            }
            textPaint.setColor(0xFFFFFFFF);
            StringBuilder sb = new StringBuilder("Placar:  ");
            for (int i = 0; i < Game.MAX_PLAYERS; i++) {
                Game.Player p = game.players[i];
                if (p != null) sb.append(p.name).append(" ").append(repetir("★", p.wins)).append("   ");
            }
            drawCenteredFit(c, sb.toString().trim(), w / 2f, h * 0.53f, w * 0.94f, h * 0.042f, h * 0.026f);
        }

        private void drawMatchEnd(Canvas c, int w, int h) {
            paint.setColor(0xAA000000);
            c.drawRect(0, 0, w, h, paint);
            Game.Player champ = game.champion >= 0 ? game.players[game.champion] : null;
            textPaint.setTextAlign(Paint.Align.CENTER);
            textPaint.setTextSize(h * 0.16f);
            c.drawText("🏆", w / 2f, h * 0.30f, textPaint);
            textPaint.setColor(champ != null ? Game.SLOT_COLORS[champ.slot] : 0xFFFFFFFF);
            drawCenteredFit(c, champ != null ? champ.name + " É O CAMPEÃO!" : "FIM DA PARTIDA",
                w / 2f, h * 0.46f, w * 0.94f, h * 0.095f, h * 0.050f);
            if (champ != null) {
                Bitmap s = previews[champ.type * 4 + champ.slot];
                if (s != null) {
                    float size = h * 0.25f;
                    c.save();
                    c.rotate((float) Math.sin(timeSec * 3) * 8f, w / 2f, h * 0.615f);
                    c.drawBitmap(s, null, new RectF(w / 2f - size / 2, h * 0.49f, w / 2f + size / 2, h * 0.49f + size), paint);
                    c.restore();
                }
            }
            textPaint.setColor(0xFFFFFFFF);
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < Game.MAX_PLAYERS; i++) {
                Game.Player p = game.players[i];
                if (p != null) sb.append(p.name).append(": ").append(p.wins).append(" vitória(s)   ");
            }
            drawCenteredFit(c, sb.toString().trim(), w / 2f, h * 0.785f, w * 0.94f, h * 0.040f, h * 0.025f);
            // pontuação total (multiplayer com pessoas; treino não conta)
            if (game.training || !game.rankedMatch) {
                textPaint.setColor(0xFF9FB0C6);
                drawCenteredFit(c, game.training?"Treino contra IA não conta pontos na tabela.":"Partida sem outro humano não conta pontos.",
                    w / 2f, h * 0.835f, w * 0.94f, h * 0.034f, h * 0.024f);
            } else {
                textPaint.setColor(0xFFFFE28A);
                StringBuilder tot = new StringBuilder("Pontuação total:  ");
                for (int i = 0; i < Game.MAX_PLAYERS; i++) {
                    Game.Player p = game.players[i];
                    if (p != null && !p.ai)
                        tot.append(p.name).append(" ★ ").append(score.winsOf(p.deviceId)).append("   ");
                }
                drawCenteredFit(c, tot.toString().trim(), w / 2f, h * 0.835f, w * 0.94f, h * 0.034f, h * 0.022f);
            }
            if (net.isHost || game.training) {
                button(c, "revanche", "JOGAR DE NOVO", w * 0.36f, h * 0.925f, w * 0.30f, h * 0.10f, 0xFFC22E2E, true);
            } else {
                textPaint.setTextSize(h * 0.036f);
                textPaint.setColor(0xFFDDE6F2);
                c.drawText("Aguardando o host...", w * 0.36f, h * 0.935f, textPaint);
            }
            button(c, "sairjogo", "MENU", w * 0.66f, h * 0.925f, w * 0.30f, h * 0.10f, 0xFF444B5A, true);
        }

        // ---------- toque ----------
        @Override public boolean onTouchEvent(MotionEvent e) {
            synchronized (stateLock) {
                try {
                int action = e.getActionMasked();
                int idx = e.getActionIndex();
                int pid = e.getPointerId(idx);
                float x = e.getX(idx), y = e.getY(idx);
                int w = getWidth(), h = getHeight();

                if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) {
                    if(screen==Screen.SETTINGS && sliderPointer<0 &&
                            (musicSlider.contains(x,y)||effectsSlider.contains(x,y))){
                        sliderMusic=musicSlider.contains(x,y);
                        sliderPointer=DESKTOP?-1:pid;sliderAt(x,sliderMusic);if(DESKTOP&&!sliderMusic)audio.click();return true;
                    }
                    // botoes de tela primeiro
                    for (int i = btnRects.size() - 1; i >= 0; i--) {
                        if (btnRects.get(i).contains(x, y)) {
                            handleButton(btnIds.get(i));
                            return true;
                        }
                    }
                    if (trainPaused) return true;
                    if (screen == Screen.GAME &&
                            (game.phase == Game.PH_COUNTDOWN || game.phase == Game.PH_FIGHT)) {
                        boolean fighting = game.phase == Game.PH_FIGHT;
                        layoutPowerButtons(w,h);
                        if (DESKTOP) {
                            if (!fighting) return false;
                            if(game.comboEnabled && p4Rect.contains(x,y)) { pressP4=true; return true; }
                            if (p3Rect.contains(x,y)) { pressP3=true; return true; }
                            if (p2Rect.contains(x,y)) { pressP2=true; return true; }
                            if (p1Rect.contains(x,y)) { pressP1=true; return true; }
                            return false;
                        }
                        if (fighting) {
                            if(game.comboEnabled && p4Rect.contains(x,y) && p4Pointer<0) {p4Pointer=pid;pressP4=true;return true;}
                            if (p1Rect.contains(x, y) && p1Pointer < 0) { p1Pointer = pid; pressP1 = true; return true; }
                            if (p2Rect.contains(x, y) && p2Pointer < 0) { p2Pointer = pid; pressP2 = true; return true; }
                            if (p3Rect.contains(x, y) && p3Pointer < 0) { p3Pointer = pid; pressP3=true;return true; }
                        }
                        if (x < w * 0.55f && joyPointer < 0) {
                            joyPointer = pid;
                            joyBaseX = x; joyBaseY = y; joyKnobX = x; joyKnobY = y;
                            joyX = 0; joyY = 0;
                            return true;
                        }
                    }
                } else if (action == MotionEvent.ACTION_MOVE && screen==Screen.SETTINGS && sliderPointer>=0) {
                    for(int i=0;i<e.getPointerCount();i++)if(e.getPointerId(i)==sliderPointer)sliderAt(e.getX(i),sliderMusic);
                    return true;
                } else if (action == MotionEvent.ACTION_MOVE && !trainPaused) {
                    for (int i = 0; i < e.getPointerCount(); i++) {
                        if (e.getPointerId(i) == joyPointer) {
                            float px = e.getX(i), py = e.getY(i);
                            float dx = px - joyBaseX, dy = py - joyBaseY;
                            float max = joystickRadius(w,h);
                            float m = (float) Math.hypot(dx, dy);
                            if (m > max) { dx *= max / m; dy *= max / m; }
                            joyKnobX = joyBaseX + dx; joyKnobY = joyBaseY + dy;
                            joyX = dx / max; joyY = dy / max;
                            if (Math.hypot(joyX, joyY) < 0.14f) { joyX = 0; joyY = 0; }
                        }
                    }
                } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP
                        || action == MotionEvent.ACTION_CANCEL) {
                    if (action==MotionEvent.ACTION_CANCEL||pid==sliderPointer){
                        if(screen==Screen.SETTINGS && !sliderMusic && sliderPointer>=0)audio.click();
                        sliderPointer=-1;
                    }
                    if (action == MotionEvent.ACTION_CANCEL || pid == joyPointer) { joyPointer = -1; joyX = 0; joyY = 0; }
                    if (action == MotionEvent.ACTION_CANCEL || pid == p1Pointer) p1Pointer = -1;
                    if (action == MotionEvent.ACTION_CANCEL || pid == p2Pointer) p2Pointer = -1;
                    if (action == MotionEvent.ACTION_CANCEL || pid == p3Pointer) p3Pointer = -1;
                    if (action == MotionEvent.ACTION_CANCEL || pid == p4Pointer) p4Pointer = -1;
                }
                return true;
                } catch (Throwable t) {
                    registrarErro("toque na tela", t);
                }
            }
            return true;
        }

        private void handleButton(String id) {
            if (trainPaused && !id.equals("retomarTreino") && !id.equals("sairjogo")) return;
            audio.click();
            sliderPointer=-1;
            switch (id) {
                case "nome": editName(); break;
                case "config": if(screen==Screen.MENU){screen=Screen.SETTINGS;updateMenuEntered();}break;
                case "atualizacoes": if(screen==Screen.SETTINGS)checkUpdates();break;
                case "backSettings": if(screen==Screen.SETTINGS)screen=Screen.MENU;break;
                case "music-": changeVolume(true,musicVolume-5);break;
                case "music+": changeVolume(true,musicVolume+5);break;
                case "effects-": changeVolume(false,effectsVolume-5);break;
                case "effects+": changeVolume(false,effectsVolume+5);audio.click();break;
                case "graphicsSimple": chooseGraphics(false);lowFxDetail=true;break;
                case "graphicsAdvanced": chooseGraphics(true);lowFxDetail=false;slowFxTime=fastFxTime=0;break;
                case "diagnostic":
                    if(screen==Screen.SETTINGS){screen=Screen.DIAGNOSTIC;diagnosticError="";}
                    break;
                case "backDiagnostic":
                    if(screen==Screen.DIAGNOSTIC){stopDiagnostic();screen=Screen.SETTINGS;updateMenuEntered();}
                    break;
                case "diagHost": if(screen==Screen.DIAGNOSTIC){startDiagnostic(true);}break;
                case "diagClient": if(screen==Screen.DIAGNOSTIC){screen=Screen.DIAG_ADDRESS;diagnosticError="";}break;
                case "diagStop": if(screen==Screen.DIAGNOSTIC){stopDiagnostic();}break;
                case "diagError":
                    if(screen==Screen.DIAGNOSTIC)toast(!diagnosticError.isEmpty()?diagnosticError:diagnostic.snapshot().error);
                    break;
                case "diagWifi":
                    if(screen==Screen.DIAGNOSTIC&&!diagnostic.snapshot().running){
                        diagnosticLowLatency=!diagnosticLowLatency;
                        setLanLatencyMode(!backgrounded&&diagnostic.snapshot().running&&diagnosticLowLatency);
                    }
                    break;
                case "clearAddress": diagnosticAddress="";break;
                case "backAddress": screen=Screen.DIAGNOSTIC;break;
                case "submitAddress": if(screen==Screen.DIAG_ADDRESS){startDiagnostic(false);}break;
                case "sairapp": if(screen==Screen.MENU&&supportsExit())exitApplication();break;
                case "criar": createRoom(); break;
                case "procurar": openScan(); break;
                case "treino":
                    // Nova sessão começa com obstáculos ligados; revanche conserva as escolhas.
                    trainObstacles = true;
                    trainPowerups = true;
                    trainCombo = false;
                    trainBestOf=3;
                    screen = Screen.TRAIN_SETUP;
                    break;
                case "pontuacao": screen = Screen.SCORE; break;
                case "rescan": if (requestAddress()) break; rooms.clear(); net.scanRooms(); setStatus("Procurando salas na rede local..."); break;
                case "voltar": case "sairjogo": leaveToMenu(); break;
                case "mudo":
                    audio.setMuted(!audio.muted);
                    prefs.edit().putBoolean("mudo", audio.muted).apply();
                    break;
                case "obstaculos":
                case "powerups":
                case "combo":
                case "preencherBots":
                    if (screen == Screen.LOBBY && net.isHost && game.phase == Game.PH_LOBBY) {
                        if (id.equals("obstaculos")) game.obstaclesEnabled = !game.obstaclesEnabled;
                        else if (id.equals("powerups")) game.powerupsEnabled = !game.powerupsEnabled;
                        else if (id.equals("combo")) game.comboEnabled = !game.comboEnabled;
                        else game.fillBots = !game.fillBots;
                        net.broadcastLobby();
                        net.broadcastState();
                    }
                    break;
                case "bestOf":
                    if(screen==Screen.LOBBY&&net.isHost&&game.phase==Game.PH_LOBBY){
                        game.bestOf=game.bestOf==3?5:3;net.broadcastLobby();net.broadcastState();
                    }
                    break;
                case "treinoBestOf":
                    if(screen==Screen.TRAIN_SETUP)trainBestOf=trainBestOf==3?5:3;
                    break;
                case "iniciar": hostStartMatch(); break;
                case "aceitar":
                    myReady = !myReady;
                    if (net.isHost) {
                        if (game.players[0] != null) game.players[0].ready = myReady;
                        net.broadcastLobby();
                        net.broadcastState();
                    } else {
                        net.sendSet(myType, myReady);
                    }
                    break;
                case "cancelarPrep":
                    if (net.isHost && game.phase == Game.PH_PREP)
                        hostCancelPreparation("Preparação cancelada. Voltamos ao lobby.");
                    break;
                case "cancelarInicio": rematchToLobby(); break;
                case "pronto":
                    myReady = !myReady;
                    net.sendSet(myType, myReady);
                    break;
                case "lutar": startTraining(); break;
                case "pausarTreino": setTrainingPaused(true); break;
                case "retomarTreino": setTrainingPaused(false); break;
                case "treinoObstaculos":
                    if (screen == Screen.TRAIN_SETUP) trainObstacles = !trainObstacles;
                    break;
                case "treinoPowerups":
                    if (screen == Screen.TRAIN_SETUP) trainPowerups = !trainPowerups;
                    break;
                case "treinoCombo":
                    if (screen == Screen.TRAIN_SETUP) trainCombo = !trainCombo;
                    break;
                case "dificuldade0": case "dificuldade1": case "dificuldade2":
                    if (screen == Screen.TRAIN_SETUP)
                        trainDifficulty = Game.BotDifficulty.values()[id.charAt(id.length() - 1) - '0'];
                    break;
                case "bots-": trainBots = Math.max(1, trainBots - 1); break;
                case "bots+": trainBots = Math.min(3, trainBots + 1); break;
                case "revanche": rematchToLobby(); break;
                default:
                    if(screen==Screen.DIAG_ADDRESS&&id.startsWith("ipKey")){
                        int k=Integer.parseInt(id.substring(5));
                        if(k==11){if(!diagnosticAddress.isEmpty())diagnosticAddress=diagnosticAddress.substring(0,diagnosticAddress.length()-1);}
                        else if(diagnosticAddress.length()<15)diagnosticAddress+=k==9?".":k==10?"0":String.valueOf(k+1);
                    }else if (id.startsWith("robo")) chooseType(Integer.parseInt(id.substring(4)));
                    else if (id.startsWith("sala")) {
                        int i = Integer.parseInt(id.substring(4));
                        if (i < rooms.size()) joinRoom(rooms.get(i));
                    }
                    break;
            }
        }
    }
}
