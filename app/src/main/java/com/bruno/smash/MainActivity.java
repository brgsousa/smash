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
    private enum Screen { MENU, SCAN, LOBBY, TRAIN_SETUP, GAME, SCORE }

    private Game game;
    private Net net;
    private Audio audio;
    private GameView view;
    private Screen screen = Screen.MENU;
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
    private boolean trainObstacles = false;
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

    // input local
    private float joyX = 0, joyY = 0;
    private boolean pressP1 = false, pressP2 = false;

    @Override void initialize() {
        playerName = prefs.getString("nome", "Jogador");
        myType = Game.clampType(prefs.getInt("robo", 0));
        carregarPontuacao();
        game = new Game();
        net = new Net(game, this, stateLock, score);
        net.setMyDeviceId(myId);
        audio = new Audio(this);
        audio.muted = prefs.getBoolean("mudo", false);
        view = new GameView(this);
        setContentView(view);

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

    @Override void resumeGame() { audio.startMusic(); startLoop(); }
    @Override void pauseGame() { audio.pauseMusic(); }
    @Override void closeGame() {
        loopRunning = false;
        synchronized (stateLock) { net.stop(); audio.release(); }
    }

    @Override boolean back() {
        synchronized (stateLock) {
            if (screen == Screen.MENU) return false;
            leaveToMenu();
            return true;
        }
    }

    void controls(float x, float y, boolean first, boolean second) {
        synchronized (stateLock) {
            if (screen != Screen.GAME) return;
            joyX = x;
            joyY = y;
            if (game.phase == Game.PH_FIGHT) {
                pressP1 |= first;
                pressP2 |= second;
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
        if (game.playerCount() < 2) { score.markCounted(game.matchId); salvarPontuacao(); return; }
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
        joyX = joyY = 0;
        pressP1 = pressP2 = false;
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
        Game.Player me = game.addPlayer(playerName, myType, false);
        myReady = me.ready = true;
        me.deviceId = myId;
        if (!net.startHost()) { toast("Não consegui abrir a sala (porta ocupada?). Tente de novo."); return; }
        net.mySlot = 0;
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
    }

    private void startTraining() {
        resetGame();
        game.training = true;
        game.obstaclesEnabled = trainObstacles;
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
        if (game.playerCount() < 2) { toast("Precisa de pelo menos 2 jogadores."); return; }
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

    private void leaveToMenu() {
        resetGame();
        screen = Screen.MENU;
        audio.setMusicIntensity(false);
    }

    private void rematchToLobby() {
        // host volta todos ao lobby mantendo jogadores; cliente aguarda o host
        waitingStart = false;
        game.phase = Game.PH_LOBBY;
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
            toast(reason); if (screen != Screen.SCAN) screen = Screen.MENU;
        } });
    }

    /** Cliente: a tela segue a fase que o host transmite. É chamado ao
     *  receber LOBBY, ao receber STATE e a cada frame do loop — se o
     *  pacote de início se perder, o próximo estado (25 Hz) tira o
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
        ui.post(() -> { synchronized (stateLock) { syncScreenWithPhase(); } });
    }

    @Override public void onStateChanged() {
        ui.post(() -> { synchronized (stateLock) { syncScreenWithPhase(); } });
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
                                game.setInput(0, joyX, joyY, pressP1, pressP2);
                                pressP1 = false; pressP2 = false;
                                game.update(dt);
                                netAcc += dt;
                                if (!game.training && netAcc >= 0.04f) { // 25 Hz
                                    netAcc = 0f;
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
                            if (netAcc >= 0.04f) {
                                netAcc = 0f;
                                net.sendInput(joyX, joyY, pressP1, pressP2);
                                pressP1 = false; pressP2 = false;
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
                            } else if (netAcc >= 1.0f) { netAcc = 0f; net.sendPing(); }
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
                        if (scoreAcc >= 3.0f) {
                            scoreAcc = 0f;
                            if (!game.training && net.running && net.mySlot >= 0
                                    && (screen == Screen.LOBBY || screen == Screen.GAME))
                                net.sendScoreTable();
                        }
                        view.consumeEvents(false);
                        view.updateVisuals(dt);
                    }
                    view.postInvalidate();
                } catch (Throwable t) {
                    // Um frame com erro não fecha o jogo: registra e continua.
                    registrarErro("loop do jogo", t);
                    last = System.nanoTime();
                    try { Thread.sleep(50); } catch (InterruptedException ignored) {}
                }
                try {
                    if (DESKTOP) {
                        // Desconte o tempo da simulação e da espera por stateLock.
                        // Se atrasar, retome daqui sem acumular quadros pendentes.
                        nextFrame += 1_000_000_000L / 60;
                        long now = System.nanoTime();
                        long remaining = nextFrame - now;
                        if (remaining > 0)
                            Thread.sleep(remaining / 1_000_000, (int)(remaining % 1_000_000));
                        else nextFrame = now;
                    } else Thread.sleep(16);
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
        private final Bitmap[] sprites = new Bitmap[16];
        private Bitmap arenaBmp, menuBmp;
        private final List<RectF> btnRects = new ArrayList<>();
        private final List<String> btnIds = new ArrayList<>();
        private int joyPointer = -1, p1Pointer = -1, p2Pointer = -1;
        private float joyBaseX, joyBaseY, joyKnobX, joyKnobY;
        private RectF p1Rect = new RectF(), p2Rect = new RectF();
        private float shake = 0f, timeSec = 0f;
        private String displayedIp;
        private long ipUpdatedAt;
        private final Random rnd = new Random();

        private class Particle {
            float x, y, vx, vy, life, maxLife, size; int color; boolean smoke;
        }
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
        private static final float HAMMER_DURATION = 0.48f;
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
                }
            for (int i = 0; i < hammerBases.length; i++)
                hammerBases[i] = image("hammer_base_" + i);
            arenaBmp = image("arena_floor");
            menuBmp = image("menu_bg");
            textPaint.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        }

        void consumeEvents(boolean force) {
            // Chamado sempre sob a stateLock. Host em rede: eventos só são
            // consumidos depois do broadcast (force), para não duplicar
            // som/efeito nem perder eventos dos clientes.
            if (net.isHost && !game.training && !force) return;
            if (game.events.isEmpty()) return;
            List<Game.Event> evs = new ArrayList<>(game.events);
            game.events.clear();
            Game.Event previousArc = null;
            for (Game.Event e : evs) {
                audio.playEvent(e.code);
                switch (e.code) {
                    case Game.EV_EXPLOSION:
                        spawnExplosion(e.x, e.y, 90);
                        spawnWreck(e.slot, e.x, e.y);
                        shake = Math.min(22f, shake + 16f);
                        break;
                    case Game.EV_MINE_BOOM: spawnExplosion(e.x, e.y, 34); shake = Math.min(16f, shake + 7f); break;
                    case Game.EV_HIT: spawnSparks(e.x, e.y, 10, 0xFFFFC040); break;
                    case Game.EV_HAMMER:
                        if (e.slot >= 0 && e.slot < Game.MAX_PLAYERS) {
                            hammerHits[e.slot] = e;
                            hammerAge[e.slot] = 0;
                            shake = Math.min(22f, shake + 5f);
                        }
                        break;
                    case Game.EV_WAVE: spawnRing(e.x, e.y, 0xFFFFAA33); break;
                    case Game.EV_EMP: pulses.add(new Pulse(e, null, Game.EMP_RADIUS)); break;
                    case Game.EV_TESLA:
                        // amount indica a origem (0) ou a ordem do alvo (1 a 3).
                        pulses.add(new Pulse(e, e.amount == 0 ? null : previousArc,
                            e.amount == 0 ? Game.ARC_RADIUS : e.amount < 3 ? Game.CHAIN_RADIUS : 0));
                        previousArc = e;
                        spawnSparks(e.x, e.y, 8, 0xFF99E6FF);
                        break;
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

        void updateVisuals(float dt) {
            timeSec += dt;
            if (screen != Screen.GAME || game.round != wreckRound) pulses.clear();
            for (Iterator<Pulse> it = pulses.iterator(); it.hasNext();) {
                Pulse pulse = it.next();
                pulse.age += dt;
                if (pulse.age >= 0.65f) it.remove();
            }
            if (shake > 0) shake = Math.max(0, shake - dt * 42f);
            for (int i = 0; i < hammerHits.length; i++) {
                if (hammerHits[i] == null) continue;
                hammerAge[i] += dt;
                if (screen != Screen.GAME || game.round != wreckRound || hammerAge[i] >= HAMMER_DURATION)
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
            // interpolacao do cliente
            if (!net.isHost && !game.training) {
                float f = Math.min(1f, dt * 14f);
                for (Game.Robot r : game.robots) {
                    if (r == null) continue;
                    r.rx += (r.x - r.rx) * f;
                    r.ry += (r.y - r.ry) * f;
                    r.rangle = Game.turnToward(r.rangle, r.angle, dt * 10f);
                    if (r.hitFlash > 0) r.hitFlash -= dt;
                }
            }
            // fumaca/fogo conforme dano + rastro de missil
            if (screen == Screen.GAME && game.phase == Game.PH_FIGHT) {
                for (Game.Robot r : game.robots) {
                    if (r == null || !r.alive) continue;
                    float frac = r.hp / Math.max(1f, r.maxHp);
                    if (frac < 0.45f && rnd.nextFloat() < dt * 22f) spawnSmoke(r.rx, r.ry, frac < 0.22f);
                    if (r.sawTime > 0 && rnd.nextFloat() < dt * 30f)
                        spawnSparks(r.rx + (float) Math.cos(r.rangle) * 80f,
                            r.ry + (float) Math.sin(r.rangle) * 80f, 2, 0xFFFFDD66);
                }
                for (Game.Projectile p : game.projectiles)
                    if (rnd.nextFloat() < dt * 40f) spawnSmoke(p.x, p.y, true);
            }
            Iterator<Particle> it = particles.iterator();
            while (it.hasNext()) {
                Particle p = it.next();
                p.life -= dt;
                if (p.life <= 0) { it.remove(); continue; }
                p.x += p.vx * dt; p.y += p.vy * dt;
                p.vx *= (1 - dt * 2.2f); p.vy *= (1 - dt * 2.2f);
                if (p.smoke) p.y -= 46f * dt;
            }
            Iterator<FloatText> ft = floatTexts.iterator();
            while (ft.hasNext()) {
                FloatText t = ft.next();
                t.life -= dt; t.y -= 62f * dt;
                if (t.life <= 0) ft.remove();
            }
        }

        private void spawnSparks(float x, float y, int n, int color) {
            for (int i = 0; i < n && particles.size() < 700; i++) {
                Particle p = new Particle();
                double a = rnd.nextDouble() * Math.PI * 2;
                float sp = 140 + rnd.nextFloat() * 420;
                p.x = x; p.y = y; p.vx = (float) Math.cos(a) * sp; p.vy = (float) Math.sin(a) * sp;
                p.maxLife = p.life = 0.25f + rnd.nextFloat() * 0.4f;
                p.size = 2.5f + rnd.nextFloat() * 4f; p.color = color;
                particles.add(p);
            }
        }

        private void spawnExplosion(float x, float y, int n) {
            for (int i = 0; i < n && particles.size() < 800; i++) {
                Particle p = new Particle();
                double a = rnd.nextDouble() * Math.PI * 2;
                float sp = 60 + rnd.nextFloat() * 560;
                p.x = x; p.y = y; p.vx = (float) Math.cos(a) * sp; p.vy = (float) Math.sin(a) * sp;
                p.maxLife = p.life = 0.4f + rnd.nextFloat() * 0.9f;
                p.size = 4f + rnd.nextFloat() * 13f;
                p.color = rnd.nextBoolean() ? 0xFFFF7722 : (rnd.nextBoolean() ? 0xFFFFCC33 : 0xFF555555);
                p.smoke = p.color == 0xFF555555;
                particles.add(p);
            }
        }

        private void spawnRing(float x, float y, int color) {
            for (int i = 0; i < 42 && particles.size() < 700; i++) {
                Particle p = new Particle();
                double a = i * Math.PI * 2 / 42;
                p.x = x; p.y = y;
                p.vx = (float) Math.cos(a) * 520f; p.vy = (float) Math.sin(a) * 520f;
                p.maxLife = p.life = 0.45f; p.size = 6f; p.color = color;
                particles.add(p);
            }
        }

        private void spawnSmoke(float x, float y, boolean fire) {
            if (particles.size() >= 700) return;
            Particle p = new Particle();
            p.x = x + (rnd.nextFloat() - 0.5f) * 30f;
            p.y = y + (rnd.nextFloat() - 0.5f) * 30f;
            p.vx = (rnd.nextFloat() - 0.5f) * 40f; p.vy = -30f;
            p.maxLife = p.life = 0.7f + rnd.nextFloat() * 0.7f;
            p.size = 9f + rnd.nextFloat() * 15f;
            p.color = fire && rnd.nextBoolean() ? 0xFFFF8822 : 0xFF3A3A3A;
            p.smoke = true;
            particles.add(p);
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
                    case SCAN: drawScan(canvas, w, h); break;
                    case LOBBY: drawLobby(canvas, w, h, false); break;
                    case TRAIN_SETUP: drawLobby(canvas, w, h, true); break;
                    case GAME: drawGame(canvas, w, h); break;
                    case SCORE: drawScore(canvas, w, h); break;
                }
                if (System.currentTimeMillis() < statusUntil && !statusMsg.isEmpty())
                    drawStatusPill(canvas, w, h);
                } catch (Throwable t) {
                    registrarErro("desenho da tela", t);
                } finally {
                    canvas.restoreToCount(1);
                }
            }
        }

        private void bgImage(Canvas c, Bitmap bmp, int w, int h) {
            if (bmp != null) c.drawBitmap(bmp, null, new RectF(0, 0, w, h), paint);
            else c.drawColor(0xFF10131C);
        }

        private void title(Canvas c, int w, int h, float y) {
            textPaint.setTextAlign(Paint.Align.CENTER);
            textPaint.setTextSize(h * 0.17f);
            textPaint.setColor(0xFF000000);
            c.drawText("S.M.A.S.H.", w / 2f + 5, y + 6, textPaint);
            textPaint.setShader(new LinearGradient(0, y - h * 0.15f, 0, y,
                0xFFFFE259, 0xFFFF7518, Shader.TileMode.CLAMP));
            c.drawText("S.M.A.S.H.", w / 2f, y, textPaint);
            textPaint.setShader(null);
            textPaint.setTextSize(h * 0.038f);
            textPaint.setColor(0xFFDDE6F2);
            c.drawText("BRIGA DE ROBÔS NA ARENA  •  MULTIPLAYER NA REDE LOCAL", w / 2f, y + h * 0.055f, textPaint);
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
                case TRAIN_SETUP: cy = h * 0.825f; break; // entre dificuldade e LUTAR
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
            paint.setColor(0xD910131C);
            c.drawRoundRect(r, pillH / 2, pillH / 2, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(2.5f);
            paint.setColor(0xFFFFC93C);
            c.drawRoundRect(r, pillH / 2, pillH / 2, paint);
            paint.setStyle(Paint.Style.FILL);
            textPaint.setTextAlign(Paint.Align.CENTER);
            textPaint.setColor(0xFFFFE28A);
            c.drawText(msg, w / 2f, cy + h * 0.011f, textPaint);
        }

        private void button(Canvas c, String id, String label, float cx, float cy, float bw, float bh, int color, boolean enabled) {
            RectF r = new RectF(cx - bw / 2, cy - bh / 2, cx + bw / 2, cy + bh / 2);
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
            if (!DESKTOP) return Net.localIp();
            // No PC, evite enumerar as interfaces de rede a cada quadro.
            long now = System.nanoTime();
            if (displayedIp == null || now - ipUpdatedAt >= 1_000_000_000L) {
                displayedIp = Net.localIp();
                ipUpdatedAt = now;
            }
            return displayedIp;
        }

        private void drawMenu(Canvas c, int w, int h) {
            bgImage(c, menuBmp, w, h);
            title(c, w, h, h * 0.24f);
            float bw = w * 0.46f, bh = h * 0.098f, cx = w / 2f;
            button(c, "nome", "Nickname: " + playerName + "  ✎ EDITAR", cx, h * 0.385f, bw, bh * 0.82f, 0xFF2A4A7F, true);
            button(c, "criar", "CRIAR PARTIDA (ser o host)", cx, h * 0.500f, bw, bh, 0xFFC22E2E, true);
            button(c, "procurar", "PROCURAR PARTIDAS NA REDE", cx, h * 0.615f, bw, bh, 0xFF1E6FB8, true);
            button(c, "treino", "TREINO CONTRA ROBÔS IA (solo)", cx, h * 0.730f, bw, bh, 0xFF2E8B4F, true);
            button(c, "pontuacao", "PONTUAÇÃO  ★ " + score.winsOf(myId), cx, h * 0.845f, bw, bh, 0xFF8A6D1F, true);
            button(c, "mudo", audio.muted ? "SOM: DESLIGADO" : "SOM: LIGADO", w * 0.115f, h * 0.93f, w * 0.20f, bh * 0.72f, 0xFF444B5A, true);
            textPaint.setTextAlign(Paint.Align.RIGHT);
            textPaint.setTextSize(h * 0.032f);
            textPaint.setColor(0xFFB9C4D6);
            c.drawText("v" + Game.VERSION + "  •  IP: " + displayedIp() + "  •  todos na mesma Wi-Fi e mesma versão",
                w * 0.985f, h * 0.955f, textPaint);
            // robos decorativos
            for (int t = 0; t < 4; t++) {
                Bitmap s = sprites[t * 4 + t];
                if (s == null) continue;
                float size = h * 0.30f;
                float x = w * (0.10f + t * 0.0f) ;
                float rx = (t < 2) ? w * 0.045f : w * 0.955f - size;
                float ry = (t % 2 == 0) ? h * 0.30f : h * 0.62f;
                c.save();
                c.rotate((float) Math.sin(timeSec * 1.4 + t) * 7f, rx + size / 2, ry + size / 2);
                c.drawBitmap(s, null, new RectF(rx, ry, rx + size, ry + size), paint);
                c.restore();
            }
        }

        private void drawScore(Canvas c, int w, int h) {
            bgImage(c, menuBmp, w, h);
            textPaint.setTextAlign(Paint.Align.CENTER);
            textPaint.setTextSize(h * 0.075f);
            textPaint.setColor(0xFFFFE259);
            c.drawText("PONTUAÇÃO", w / 2f, h * 0.125f, textPaint);
            textPaint.setTextSize(h * 0.031f);
            textPaint.setColor(0xFFDDE6F2);
            c.drawText("Partidas vencidas no multiplayer com pessoas (campeão do melhor de 3 = +1 ponto).",
                w / 2f, h * 0.172f, textPaint);
            c.drawText("Treino contra robôs IA não conta. A tabela é sincronizada nas partidas em rede.",
                w / 2f, h * 0.210f, textPaint);

            List<Score.Entry> table = score.sorted();
            float rowH = h * 0.058f;
            float top = h * 0.245f;
            float left = w * 0.28f, right = w * 0.72f;
            int maxRows = 9;
            int myPos = -1;
            for (int i = 0; i < table.size(); i++)
                if (table.get(i).id.equals(myId)) { myPos = i; break; }
            for (int i = 0; i < table.size() && i < maxRows; i++) {
                Score.Entry e = table.get(i);
                boolean mine = e.id.equals(myId);
                float y = top + i * rowH;
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(mine ? 0xCC8A6D1F : 0xB310131C);
                c.drawRoundRect(new RectF(left, y, right, y + rowH * 0.86f), 12, 12, paint);
                if (mine) {
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(3.5f);
                    paint.setColor(0xFFFFC93C);
                    c.drawRoundRect(new RectF(left, y, right, y + rowH * 0.86f), 12, 12, paint);
                    paint.setStyle(Paint.Style.FILL);
                }
                textPaint.setTextSize(h * 0.036f);
                textPaint.setColor(0xFFFFE259);
                textPaint.setTextAlign(Paint.Align.LEFT);
                c.drawText((i + 1) + "º", left + w * 0.025f, y + rowH * 0.62f, textPaint);
                textPaint.setColor(0xFFFFFFFF);
                // nickname truncado para não invadir o ★ vitórias (v1.5)
                String winsTxt = "★ " + e.wins;
                float nickAvail = (right - w * 0.025f - textPaint.measureText(winsTxt) - w * 0.02f)
                    - (left + w * 0.085f);
                String nickTxt = mine
                    ? fitText(e.nick, nickAvail - textPaint.measureText("  (você)")) + "  (você)"
                    : fitText(e.nick, nickAvail);
                c.drawText(nickTxt, left + w * 0.085f, y + rowH * 0.62f, textPaint);
                textPaint.setTextAlign(Paint.Align.RIGHT);
                textPaint.setColor(0xFFFFE28A);
                c.drawText(winsTxt, right - w * 0.025f, y + rowH * 0.62f, textPaint);
            }
            float below = top + Math.min(table.size(), maxRows) * rowH + h * 0.035f;
            textPaint.setTextAlign(Paint.Align.CENTER);
            textPaint.setTextSize(h * 0.032f);
            textPaint.setColor(0xFFDDE6F2);
            if (table.size() <= 1) {
                drawCenteredFit(c, "Você ainda não jogou multiplayer com pessoas: vença uma partida na rede local para somar o primeiro ponto!",
                    w / 2f, below, w * 0.96f, h * 0.032f, h * 0.022f);
            } else if (myPos >= maxRows) {
                drawCenteredFit(c, "Você está em " + (myPos + 1) + "º lugar, com ★ " + score.winsOf(myId) + ".",
                    w / 2f, below, w * 0.96f, h * 0.032f, h * 0.022f);
            }
            button(c, "voltar", "VOLTAR", w / 2f, h * 0.915f, w * 0.34f, h * 0.10f, 0xFF444B5A, true);
        }

        private void drawScan(Canvas c, int w, int h) {
            bgImage(c, menuBmp, w, h);
            textPaint.setTextAlign(Paint.Align.CENTER);
            textPaint.setTextSize(h * 0.075f);
            textPaint.setColor(0xFFFFE259);
            c.drawText("SALAS NA REDE LOCAL", w / 2f, h * 0.13f, textPaint);
            textPaint.setTextSize(h * 0.034f);
            textPaint.setColor(0xFFDDE6F2);
            c.drawText("Toque numa sala para entrar. Todos precisam estar na mesma Wi-Fi e com a mesma versão (v"
                + Game.VERSION + ").", w / 2f, h * 0.185f, textPaint);
            long now = System.currentTimeMillis();
            float y = h * 0.30f;
            if (rooms.isEmpty()) {
                textPaint.setTextSize(h * 0.045f);
                textPaint.setColor(0xFFFFFFFF);
                String dots = repetir(".", 1 + (int) (timeSec * 2) % 3);
                c.drawText("Procurando" + dots + "  (alguém precisa tocar em CRIAR PARTIDA)", w / 2f, y, textPaint);
            }
            for (int i = 0; i < rooms.size() && i < 5; i++) {
                Net.Room r = rooms.get(i);
                boolean fresh = now - r.lastSeen < 6000;
                boolean sameVersion = r.version.equals(Game.VERSION);
                String suffix = "   •   " + r.players + "/" + r.max
                    + " jogadores   •   v" + r.version + (sameVersion ? "" : "  (VERSÃO DIFERENTE!)")
                    + (fresh ? "" : "  (sem sinal)");
                // nome do host truncado preservando jogadores/versão (v1.5)
                textPaint.setTextSize(h * 0.105f * 0.40f);
                float labelAvail = w * 0.78f * 0.92f;
                String label = fitText("Sala de " + r.hostName,
                    labelAvail - textPaint.measureText(suffix)) + suffix;
                button(c, "sala" + i, label, w / 2f, y, w * 0.78f, h * 0.105f,
                    sameVersion ? 0xFF1E6FB8 : 0xFF7A3A2E, fresh);
                y += h * 0.135f;
            }
            button(c, "rescan", "PROCURAR DE NOVO", w * 0.30f, h * 0.90f, w * 0.34f, h * 0.10f, 0xFF2E8B4F, true);
            button(c, "voltar", "VOLTAR", w * 0.70f, h * 0.90f, w * 0.34f, h * 0.10f, 0xFF444B5A, true);
        }

        private void drawRobotCards(Canvas c, int w, int h, float topY) {
            float cardW = w * 0.225f, cardH = h * 0.40f;
            for (int t = 0; t < 4; t++) {
                float cx = w * 0.135f + t * w * 0.243f;
                RectF r = new RectF(cx - cardW / 2, topY, cx + cardW / 2, topY + cardH);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(t == myType ? 0xE63A4A66 : 0xCC161B26);
                c.drawRoundRect(r, 18, 18, paint);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(t == myType ? 6f : 2.5f);
                paint.setColor(t == myType ? 0xFFFFC93C : 0xFF3A4356);
                c.drawRoundRect(r, 18, 18, paint);
                paint.setStyle(Paint.Style.FILL);
                Bitmap s = sprites[t * 4 + Math.max(0, net.mySlot)];
                if (s != null) {
                    float size = cardH * 0.56f;
                    c.drawBitmap(s, null, new RectF(cx - size / 2, topY + cardH * 0.03f,
                        cx + size / 2, topY + cardH * 0.03f + size), paint);
                }
                textPaint.setTextAlign(Paint.Align.CENTER);
                textPaint.setTextSize(h * 0.042f);
                textPaint.setColor(0xFFFFFFFF);
                c.drawText(Game.TYPE_NAMES[t], cx, topY + cardH * 0.72f, textPaint);
                textPaint.setTextSize(h * 0.027f);
                textPaint.setColor(0xFFB9C4D6);
                drawCenteredFit(c, Game.TYPE_DESC[t], cx, topY + cardH * 0.815f,
                    cardW * 0.94f, h * 0.027f, h * 0.019f);
                textPaint.setTextSize(h * 0.026f);
                c.drawText("Vida " + (int) Game.TYPE_HP[t] + "  •  Vel. " + (int) Game.TYPE_SPEED[t],
                    cx, topY + cardH * 0.90f, textPaint);
                btnRects.add(r); btnIds.add("robo" + t);
            }
        }

        private void drawLobby(Canvas c, int w, int h, boolean training) {
            bgImage(c, menuBmp, w, h);
            boolean prep = !training && game.phase == Game.PH_PREP;
            int prepSeg = Math.max(0, (int) Math.ceil(game.phaseTimer));
            textPaint.setTextAlign(Paint.Align.CENTER);
            textPaint.setColor(prep && prepSeg <= 3 ? 0xFFFF5544 : 0xFFFFE259);
            if (prep) {
                // contagem grande da preparação, igual nos dois celulares
                // (relógio do host, transmitido no lobby/estado)
                drawCenteredFit(c, "PREPARAÇÃO — RESTAM ATÉ " + prepSeg + "s",
                    w / 2f, h * 0.105f, w * 0.96f, h * 0.068f, h * 0.040f);
            } else {
                textPaint.setTextSize(h * 0.068f);
                c.drawText(training ? "TREINO CONTRA IA" : (net.isHost ? "SUA SALA (HOST)" : "SALA"),
                    w / 2f, h * 0.105f, textPaint);
            }
            textPaint.setTextSize(h * 0.032f);
            textPaint.setColor(0xFFDDE6F2);
            if (prep) {
                drawCenteredFit(c, myReady ? "Você já está pronto. Assim que todos aceitarem, a partida começa!"
                        : "Escolha seu robô e toque em ACEITAR E ENTRAR. Se o tempo acabar, você entra com o robô selecionado.",
                    w / 2f, h * 0.155f, w * 0.96f, h * 0.032f, h * 0.022f);
                // barra do tempo restante da preparação
                float barW = w * 0.70f, barH = h * 0.014f;
                float frac = Math.max(0f, Math.min(1f, game.phaseTimer / Game.PREP_SECONDS));
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(0xFF2A3040);
                c.drawRoundRect(new RectF(w / 2f - barW / 2, h * 0.168f,
                    w / 2f + barW / 2, h * 0.168f + barH), barH / 2, barH / 2, paint);
                paint.setColor(prepSeg <= 3 ? 0xFFFF5544 : 0xFF2ECC71);
                if (frac > 0f)
                    c.drawRoundRect(new RectF(w / 2f - barW / 2, h * 0.168f,
                        w / 2f - barW / 2 + barW * frac, h * 0.168f + barH), barH / 2, barH / 2, paint);
            } else if (training) {
                drawCenteredFit(c, "Escolha seu robô. Os robôs IA usam os outros modelos.",
                    w / 2f, h * 0.155f, w * 0.96f, h * 0.032f, h * 0.022f);
            } else if (net.isHost) {
                drawCenteredFit(c, "IP desta sala: " + displayedIp() + "  •  Peça para os outros tocarem em PROCURAR PARTIDAS (mesma Wi-Fi, v"
                    + Game.VERSION + ")", w / 2f, h * 0.155f, w * 0.96f, h * 0.032f, h * 0.022f);
            } else {
                drawCenteredFit(c, "Escolha seu robô e toque em PRONTO. O host começa a partida.",
                    w / 2f, h * 0.155f, w * 0.96f, h * 0.032f, h * 0.022f);
            }
            drawRobotCards(c, w, h, h * 0.19f);
            // lista de jogadores
            float y = h * 0.665f;
            textPaint.setTextSize(h * 0.036f);
            if (training) {
                textPaint.setTextAlign(Paint.Align.CENTER);
                textPaint.setColor(0xFFFFFFFF);
                c.drawText("Robôs IA: " + trainBots, w * 0.23f, h * 0.675f, textPaint);
                button(c, "bots-", "−", w * 0.07f, h * 0.665f, w * 0.08f, h * 0.085f, 0xFF444B5A, trainBots > 1);
                button(c, "bots+", "+", w * 0.39f, h * 0.665f, w * 0.08f, h * 0.085f, 0xFF444B5A, trainBots < 3);
                button(c, "treinoObstaculos", trainObstacles ? "OBSTÁCULOS ✓" : "SEM OBSTÁCULOS",
                    w * 0.72f, h * 0.665f, w * 0.43f, h * 0.085f, trainObstacles ? 0xFF24744A : 0xFF36567C, true);

                textPaint.setTextSize(h * 0.034f);
                textPaint.setColor(0xFFFFFFFF);
                c.drawText("Dificuldade:", w * 0.12f, h * 0.775f, textPaint);
                Game.BotDifficulty[] levels = Game.BotDifficulty.values();
                for (int i = 0; i < levels.length; i++) {
                    Game.BotDifficulty level = levels[i];
                    boolean selected = trainDifficulty == level;
                    button(c, "dificuldade" + i, level.label + (selected ? " ✓" : ""),
                        w * (0.365f + 0.247f * i), h * 0.765f, w * 0.216f, h * 0.085f,
                        selected ? 0xFF24744A : 0xFF36567C, true);
                }
                button(c, "lutar", "LUTAR!", w / 2f, h * 0.905f, w * 0.36f, h * 0.11f, 0xFFC22E2E, true);
                button(c, "voltar", "VOLTAR", w * 0.13f, h * 0.905f, w * 0.20f, h * 0.10f, 0xFF444B5A, true);
            } else {
                // Cada slot ocupa a mesma coluna do card acima (largura
                // fixa de 1/4 da área útil) e todo o texto é medido/
                // truncado para caber nela — nickname longo + nome do
                // robô + ✓ nunca invadem o slot vizinho (v1.5).
                for (int i = 0; i < Game.MAX_PLAYERS; i++) {
                    Game.Player p = game.players[i];
                    float colX = w * (0.0225f + i * 0.243f);
                    float colW = w * 0.225f;
                    paint.setStyle(Paint.Style.FILL);
                    paint.setColor(Game.SLOT_COLORS[i]);
                    c.drawCircle(colX + h * 0.022f, y - h * 0.012f, h * 0.018f, paint);
                    float textX = colX + h * 0.052f;
                    float avail = colX + colW - textX - w * 0.006f;
                    textPaint.setTextAlign(Paint.Align.LEFT);
                    textPaint.setColor(p == null ? 0xFF77808F : 0xFFFFFFFF);
                    String label;
                    if (p == null) {
                        textPaint.setTextSize(h * 0.034f);
                        label = fitText("aguardando...", avail);
                    } else {
                        String suffix = " • " + Game.TYPE_NAMES[p.type] + (p.ready ? "  ✓" : "  ...");
                        // encolhe a fonte um pouco antes de truncar o nome
                        float size = h * 0.034f;
                        textPaint.setTextSize(size);
                        while (size > h * 0.026f
                                && textPaint.measureText(p.name + suffix) > avail) {
                            size *= 0.92f;
                            textPaint.setTextSize(size);
                        }
                        if (textPaint.measureText(p.name + suffix) <= avail) {
                            label = p.name + suffix;
                        } else {
                            // encurta o nickname, preservando robô e ✓
                            float nameAvail = avail - textPaint.measureText(suffix);
                            label = nameAvail > textPaint.measureText("…") * 2
                                ? fitText(p.name, nameAvail) + suffix
                                : fitText(p.name + suffix, avail);
                        }
                    }
                    c.drawText(label, textX, y, textPaint);
                    if (p != null) {
                        textPaint.setTextSize(h * 0.028f);
                        textPaint.setColor(0xFFFFE28A);
                        c.drawText(fitText("★ " + score.winsOf(p.deviceId) + " na pontuação", avail),
                            textX, y + h * 0.042f, textPaint);
                    }
                }
                if (prep) {
                    // aceitar a entrada vale para host e convidados; quem
                    // já aceitou aparece com ✓ na linha de jogadores
                    button(c, "aceitar", myReady
                            ? "PRONTO ✓ — AGUARDANDO"
                            : "ACEITAR E ENTRAR",
                        w / 2f, h * 0.83f, w * 0.52f, h * 0.115f, myReady ? 0xFF2E8B4F : 0xFFC22E2E, true);
                } else if (net.isHost) {
                    boolean canStart = game.playerCount() >= 2;
                    button(c, "iniciar", canStart ? "INICIAR PARTIDA (" + game.playerCount() + " jogadores)"
                            : "AGUARDANDO JOGADORES...",
                        w / 2f, h * 0.83f, w * 0.52f, h * 0.115f, 0xFFC22E2E, canStart);
                } else {
                    button(c, "pronto", myReady ? "PRONTO ✓ (tocar p/ desfazer)" : "ESTOU PRONTO!",
                        w / 2f, h * 0.83f, w * 0.52f, h * 0.115f, myReady ? 0xFF2E8B4F : 0xFFC22E2E, true);
                }
                if (!prep) {
                    button(c, "obstaculos", game.obstaclesEnabled ? "OBSTÁCULOS ✓" : "SEM OBSTÁCULOS",
                        w * 0.878f, h * 0.83f, w * 0.22f, h * 0.078f, game.obstaclesEnabled ? 0xFF24744A : 0xFF36567C, net.isHost);
                }
                if (prep && net.isHost) {
                    // host pode cancelar a preparação e voltar ao lobby
                    button(c, "cancelarPrep", "CANCELAR", w * 0.10f, h * 0.93f, w * 0.16f, h * 0.09f, 0xFF444B5A, true);
                } else {
                    button(c, "voltar", "SAIR", w * 0.10f, h * 0.93f, w * 0.16f, h * 0.09f, 0xFF444B5A, true);
                }
                // rodapé centrado na área livre à direita do botão SAIR/
                // CANCELAR, medido/truncado para nunca ficar atrás (v1.5)
                textPaint.setColor(0xFF9FB0C6);
                drawCenteredFit(c, prep
                        ? "Quem não aceitar em 15 s entra com o robô selecionado • trocar de robô desmarca o pronto"
                        : "Melhor de 3 • quem vencer 2 rounds é campeão • último sobrevivente vence o round",
                    w * 0.59f, h * 0.955f, w * 0.76f, h * 0.028f, h * 0.020f);
            }
        }

        private final Paint fx = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final List<Pulse> pulses = new ArrayList<>();
        private class Pulse {
            final Game.Event hit, from;
            final float radius;
            float age;
            Pulse(Game.Event hit, Game.Event from, float radius) {
                this.hit = hit;
                this.from = from;
                this.radius = radius;
                age = -0.055f * hit.amount;
            }
        }

        private void drawPulse(Canvas c, Pulse pulse) {
            if (pulse.age < 0 || pulse.radius == 0) return;
            float fade = Math.min(1, (0.65f - pulse.age) / 0.32f);
            float r = pulse.radius;
            int color = pulse.hit.code == Game.EV_EMP ? 0xFFBA8AFF : 0xFF52E9FF;
            c.save();
            c.translate(pulse.hit.x, pulse.hit.y);
            fx.setStyle(Paint.Style.FILL);
            fx.setColor(color);
            fx.setAlpha((int)(fade * (pulse.from == null ? 36 : 16)));
            c.drawCircle(0, 0, r, fx);
            fx.setStyle(Paint.Style.STROKE);
            fx.setStrokeWidth(pulse.from == null ? 6 : 3);
            fx.setAlpha((int)(fade * (pulse.from == null ? 240 : 145)));
            c.drawCircle(0, 0, r, fx);
            float progress = Math.min(1, pulse.age / 0.32f);
            fx.setAlpha((int)(180 * (1 - progress)));
            fx.setStrokeWidth(12);
            c.drawCircle(0, 0, r * progress, fx);
            fx.setColor(0xFFEFFFFF);
            fx.setAlpha((int)(230 * fade));
            fx.setStrokeWidth(4);
            for (int i = 0; i < 8; i++)
                c.drawArc(-r, -r, r, r, i * 45 + pulse.age * 120, 13, false, fx);
            c.restore();
        }

        private void drawBolt(Canvas c, Pulse pulse) {
            if (pulse.age < 0 || pulse.age > 0.38f) return;
            float dx = pulse.hit.x - pulse.from.x, dy = pulse.hit.y - pulse.from.y;
            float length = (float)Math.hypot(dx, dy);
            c.save();
            c.translate(pulse.from.x, pulse.from.y);
            c.rotate((float)Math.toDegrees(Math.atan2(dy, dx)));
            Path bolt = new Path();
            bolt.moveTo(0, 0);
            for (int i = 1; i < 10; i++)
                bolt.lineTo(length * i / 10, 14 * (float)Math.sin(3.5 * i + timeSec * 44));
            bolt.lineTo(length, 0);
            fx.setStyle(Paint.Style.STROKE);
            fx.setColor(0xAA00A6FF);
            fx.setStrokeWidth(15);
            c.drawPath(bolt, fx);
            fx.setColor(0xFFFFFFFF);
            fx.setStrokeWidth(5);
            c.drawPath(bolt, fx);
            c.restore();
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

        private void drawFlames(Canvas c, Game.Obstacle o) {
            float t = (o.timer + Game.Obstacle.COOLDOWN) / Game.Obstacle.FLASH;
            float height = 140 * (float)Math.sin(Math.PI * t);
            fx.setStyle(Paint.Style.FILL);
            fx.setColor(0xAAFF4A00);
            c.drawCircle(o.x, o.y, Game.Obstacle.PAD_RADIUS, fx);
            for (int i = -2; i <= 2; i++) {
                float x = o.x + i * 23, y = o.y + 30;
                float h = height * (0.85f + 0.25f * (float)Math.sin(i * 5 + timeSec * 32));
                fx.setColor(0xFFFF6918);
                c.drawOval(new RectF(x-23, y-h, x+23, y), fx);
                fx.setColor(0xFFFFE462);
                c.drawOval(new RectF(x-14, y-h*0.62f, x+14, y), fx);
            }
        }

        // ---------- arena ----------
        private void drawGame(Canvas c, int w, int h) {
            c.drawColor(0xFF0A0C11);
            // No PC, reserve margens para o placar e os comandos.
            float scale = Math.min(w / Game.ARENA_W, h / Game.ARENA_H);
            if (DESKTOP) scale *= 0.77f;
            float ox = (w - Game.ARENA_W * scale) / 2f;
            float oy = DESKTOP ? h * 0.135f : (h - Game.ARENA_H * scale) / 2f;
            c.save();
            if (shake > 0.3f)
                c.translate((rnd.nextFloat() - 0.5f) * shake, (rnd.nextFloat() - 0.5f) * shake);
            c.translate(ox, oy);
            c.scale(scale, scale);
            // piso
            if (arenaBmp != null)
                c.drawBitmap(arenaBmp, null, new RectF(0, 0, Game.ARENA_W, Game.ARENA_H), paint);
            // paredes com profundidade
            drawWalls(c);
            for (Game.Obstacle o : game.obstacles) drawObstacle(c, o);
            for (Pulse pulse : pulses) drawPulse(c, pulse);
            // destroços no chão: camada abaixo de minas, partículas e robôs
            // vivos — quem passa por cima aparece por cima do destroço
            for (Wreck wk : wrecks) drawWreck(c, wk);
            for (Game.Event hit : hammerHits)
                if (hit != null) drawHammerImpact(c, hit);
            // minas
            for (Game.Mine m : game.mines) drawMine(c, m);
            // particulas atras
            drawParticles(c, true);
            // robôs vivos (o morto vira destroço no chão, desenhado acima)
            for (Game.Robot r : game.robots) if (r != null && r.alive) drawRobot(c, r);
            for (Game.Obstacle o : game.obstacles)
                if (o.type == Game.Obstacle.FIRE && o.timer < -Game.Obstacle.COOLDOWN + Game.Obstacle.FLASH)
                    drawFlames(c, o);
            for (Pulse pulse : pulses) if (pulse.from != null) drawBolt(c, pulse);
            // misseis
            for (Game.Projectile p : game.projectiles) drawMissile(c, p);
            drawParticles(c, false);
            // textos flutuantes
            textPaint.setTextAlign(Paint.Align.CENTER);
            textPaint.setTextSize(34f);
            for (FloatText t : floatTexts) {
                textPaint.setColor(t.color);
                textPaint.setAlpha(Math.max(0, Math.min(255, (int) (255 * Math.min(1f, t.life / 0.5f)))));
                c.drawText(t.txt, t.x, t.y, textPaint);
            }
            textPaint.setAlpha(255);
            c.restore();

            drawHud(c, w, h);
            if (game.phase == Game.PH_COUNTDOWN) drawCountdown(c, w, h);
            if (game.phase == Game.PH_ROUND_END) drawRoundEnd(c, w, h);
            if (game.phase == Game.PH_MATCH_END) drawMatchEnd(c, w, h);
            if (waitingStart && net.isHost) drawWaitingStart(c, w, h);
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

        private void drawMine(Canvas c, Game.Mine m) {
            paint.setColor(0x55000000);
            c.drawOval(new RectF(m.x - 26, m.y - 14, m.x + 26, m.y + 18), paint);
            paint.setColor(0xFF3C414B);
            c.drawCircle(m.x, m.y, 24, paint);
            paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(4);
            paint.setColor(Game.SLOT_COLORS[corSlot(m.owner)]);
            c.drawCircle(m.x, m.y, 24, paint);
            paint.setStyle(Paint.Style.FILL);
            boolean blink = m.armTime <= 0 && ((int) (timeSec * 4) % 2 == 0);
            paint.setColor(blink ? 0xFFFF2222 : 0xFF771111);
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
            float size = 150f;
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

        // O dano é instantâneo. O limite permanece no ponto registrado pelo host.
        private void drawHammerImpact(Canvas c, Game.Event hit) {
            float t = hammerAge[hit.slot] / HAMMER_DURATION;
            float fade = Math.min(1f, (1f - t) * 2.5f);
            float radius = Game.HAMMER_RADIUS;
            Paint p = hammerPaint;
            c.save();
            c.translate(hit.x, hit.y);
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xFFFF7800);
            p.setAlpha((int) ((54 + 65 * Math.max(0f, 1 - t * 5)) * fade));
            c.drawCircle(0, 0, radius, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(10);
            p.setColor(0xFF762400);
            p.setAlpha((int) (200 * fade));
            c.drawCircle(0, 0, radius, p);
            p.setStrokeWidth(5);
            p.setColor(0xFFFFE163);
            p.setAlpha((int) (255 * fade));
            c.drawCircle(0, 0, radius, p);
            for (int i = 0; i < 12; i++) {
                c.drawLine(radius - 14, 0, radius, 0, p);
                c.rotate(30);
            }
            c.restore();
        }

        private void drawHammer(Canvas c, Game.Robot r) {
            float t = hammerAge[r.slot] / HAMMER_DURATION;
            float extension = Math.min(1f, Math.min(t * 6, (1 - t) * 5));
            float length = 65 + (Game.HAMMER_RADIUS - 85) * extension;
            Paint p = hammerPaint;
            c.save();
            c.rotate(45 + 360 * t * t * (3 - 2 * t));
            // Rastro da cabeça, em coordenadas locais do braço.
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(32);
            p.setColor(0xFFFFA000);
            p.setAlpha((int) (120 * extension));
            c.drawArc(-length, -length, length, length, -100, 100, false, p);
            p.setStrokeWidth(5);
            p.setColor(0xFFFFF2A0);
            p.setAlpha((int) (235 * extension));
            c.drawArc(-length, -length, length, length, -75, 75, false, p);
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xFF20232B);
            c.drawRect(0, -9, length, 9, p);
            c.drawCircle(0, 0, 13, p);
            p.setColor(0xFFADB6C1);
            c.drawRect(0, -5, length, 5, p);
            c.drawCircle(0, 0, 9, p);
            c.translate(length, 0);
            p.setColor(0xFF20232B);
            c.drawRoundRect(-18, -32, 18, 32, 5, 5, p);
            p.setColor(0xFF9BA6B4);
            c.drawRect(-14, -28, 14, 28, p);
            p.setColor(Game.SLOT_COLORS[r.slot]);
            c.drawRect(-14, -28, 14, -14, p);
            c.drawRect(-14, 14, 14, 28, p);
            p.setColor(0xFFFFEEA0);
            c.drawRect(-14, 24, 14, 28, p);
            c.restore();
        }

        private void drawRobot(Canvas c, Game.Robot r) {
            if (!r.alive) return; // morto é destroço no chão (drawWreck), não robô
            Game.Player p = game.players[r.slot];
            // anel da cor do jogador
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(6f);
            paint.setColor(Game.SLOT_COLORS[r.slot]);
            paint.setAlpha(210);
            c.drawCircle(r.rx, r.ry, 58f, paint);
            paint.setAlpha(255);
            paint.setStyle(Paint.Style.FILL);
            // sombra
            paint.setColor(0x66000000);
            c.drawOval(new RectF(r.rx - 52, r.ry - 30, r.rx + 58, r.ry + 56), paint);
            Bitmap s = sprites[r.type * 4 + r.slot];
            boolean swinging = r.type == 1 && hammerHits[r.slot] != null;
            if (swinging) s = hammerBases[r.slot];
            float size = 150f;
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
            // serra girando
            if (r.sawTime > 0) {
                float fx = r.rx + (float) Math.cos(r.rangle) * 84f;
                float fy = r.ry + (float) Math.sin(r.rangle) * 84f;
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(7f);
                paint.setColor(0xCCFFE28A);
                float start = (timeSec * 900f) % 360f;
                c.drawArc(new RectF(fx - 42, fy - 42, fx + 42, fy + 42), start, 250f, false, paint);
                paint.setStyle(Paint.Style.FILL);
            }
            // escudo
            if (r.shieldTime > 0) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(5f);
                paint.setColor(0xAA66CCFF);
                c.drawCircle(r.rx, r.ry, 72f + (float) Math.sin(timeSec * 8) * 4f, paint);
                paint.setStyle(Paint.Style.FILL);
            }
            // atordoado: estrelas girando
            if (r.stunTime > 0) {
                textPaint.setTextAlign(Paint.Align.CENTER);
                textPaint.setTextSize(30f);
                textPaint.setColor(0xFFFFE259);
                for (int i = 0; i < 3; i++) {
                    double a = timeSec * 5 + i * 2.1;
                    c.drawText("★", r.rx + (float) Math.cos(a) * 44f, r.ry - 58f + (float) Math.sin(a) * 10f, textPaint);
                }
            }
            drawNamePlate(c, r, p);
        }

        private void drawNamePlate(Canvas c, Game.Robot r, Game.Player p) {
            textPaint.setTextAlign(Paint.Align.CENTER);
            textPaint.setTextSize(27f);
            String name = fitText(p == null ? "?" : p.name, 190f);
            textPaint.setColor(0xFF000000);
            c.drawText(name, r.rx + 2, r.ry - 76f + 2, textPaint);
            textPaint.setColor(Game.SLOT_COLORS[r.slot]);
            c.drawText(name, r.rx, r.ry - 76f, textPaint);
            // barra de vida
            float bw = 104f, bh = 13f, x = r.rx - bw / 2, y = r.ry - 68f;
            paint.setColor(0xCC000000);
            c.drawRoundRect(new RectF(x - 2, y - 2, x + bw + 2, y + bh + 2), 6, 6, paint);
            float frac = Math.max(0f, r.hp / Math.max(1f, r.maxHp));
            paint.setColor(frac > 0.5f ? 0xFF3ED957 : (frac > 0.25f ? 0xFFFFC93C : 0xFFFF4444));
            if (frac > 0) c.drawRoundRect(new RectF(x, y, x + bw * frac, y + bh), 5, 5, paint);
        }

        private void drawParticles(Canvas c, boolean smokeOnly) {
            for (Particle p : particles) {
                if (p.smoke != smokeOnly) continue;
                float a = Math.max(0f, Math.min(1f, p.life / p.maxLife));
                paint.setColor(p.color);
                paint.setAlpha((int) (a * (p.smoke ? 130 : 255)));
                float size = p.smoke ? p.size * (1.6f - a * 0.6f) : p.size;
                c.drawCircle(p.x, p.y, size, paint);
            }
            paint.setAlpha(255);
        }

        private void drawHud(Canvas c, int w, int h) {
            // placar de rounds no topo
            textPaint.setTextAlign(Paint.Align.CENTER);
            textPaint.setTextSize(h * 0.040f);
            textPaint.setColor(0xFFFFFFFF);
            c.drawText("ROUND " + Math.max(1, game.round), w / 2f, h * 0.055f, textPaint);
            float chipW = w * 0.20f;
            for (int i = 0; i < Game.MAX_PLAYERS; i++) {
                Game.Player p = game.players[i];
                if (p == null) continue;
                float cx = w / 2f + (i - (game.playerCount() - 1) / 2f) * chipW;
                paint.setColor(0xB310131C);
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
            button(c, "sairjogo", "SAIR", w * 0.055f, h * 0.055f, w * 0.10f, h * 0.075f, 0xAA444B5A, true);
            button(c, "mudo", audio.muted ? "SOM ✕" : "SOM ✓", w * 0.945f, h * 0.055f, w * 0.10f, h * 0.075f, 0xAA444B5A, true);

            Game.Robot me = (net.mySlot >= 0 && net.mySlot < 4) ? game.robots[net.mySlot] : null;
            boolean iPlay = me != null && me.alive && game.phase == Game.PH_FIGHT;
            if (DESKTOP) {
                textPaint.setTextAlign(Paint.Align.CENTER);
                textPaint.setTextSize(h * 0.026f);
                textPaint.setColor(0xFFB9C4D6);
                c.drawText("MOVER", w * 0.077f, h * 0.43f, textPaint);
                for (int i = 0; i < 4; i++) {
                    float x = w * 0.077f + (i == 0 ? 0 : i - 2) * h * 0.069f;
                    float y = h * (i == 0 ? 0.50f : 0.57f);
                    float half = h * 0.030f;
                    paint.setColor(0xFF30394A);
                    c.drawRoundRect(x-half, y-half, x+half, y+half, 6, 6, paint);
                    textPaint.setColor(Color.WHITE);
                    c.drawText("WASD".substring(i, i+1), x, y + h * 0.010f, textPaint);
                }
            } else {
                // joystick
                float joyR = h * 0.16f;
                float baseX = joyPointer >= 0 ? joyBaseX : w * 0.14f;
                float baseY = joyPointer >= 0 ? joyBaseY : h * 0.76f;
                paint.setColor(0x553A4356);
                c.drawCircle(baseX, baseY, joyR, paint);
                paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(3f);
                paint.setColor(0xAAFFFFFF);
                c.drawCircle(baseX, baseY, joyR, paint);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(0xCCFFFFFF);
                float knobX = joyPointer >= 0 ? joyKnobX : baseX;
                float knobY = joyPointer >= 0 ? joyKnobY : baseY;
                c.drawCircle(knobX, knobY, joyR * 0.42f, paint);
            }
            // botoes de poder
            float btnR = h * 0.105f;
            float p2x = w * 0.915f, p2y = h * 0.80f;
            float p1x = w * 0.775f, p1y = h * 0.865f;
            if (DESKTOP) {
                p1x = p2x = w * 0.923f;
                p1y = h * 0.38f;
                p2y = h * 0.66f;
            }
            p1Rect.set(p1x - btnR, p1y - btnR, p1x + btnR, p1y + btnR);
            p2Rect.set(p2x - btnR, p2y - btnR, p2x + btnR, p2y + btnR);
            drawPowerButton(c, p1x, p1y, btnR, 1, me, iPlay);
            drawPowerButton(c, p2x, p2y, btnR, 2, me, iPlay);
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
            String label = me != null ? Game.POWER_NAMES[me.type][which - 1] : ("PODER " + which);
            float cd = me == null ? 0 : (which == 1 ? me.cd1 : me.cd2);
            float cdMax = me == null ? 1 : (which == 1 ? Game.CD1[me.type] : Game.CD2[me.type]);
            paint.setColor(cd > 0 ? 0xAA2A2F3A : (which == 1 ? 0xD9C22E2E : 0xD91E6FB8));
            c.drawCircle(cx, cy, r, paint);
            paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(4f);
            paint.setColor(0xFFFFFFFF);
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
            textPaint.setColor(0xFFFFFFFF);
            c.drawText(fitText(label, r * 1.9f), cx, cy + r * 0.12f, textPaint);
            if (DESKTOP) {
                textPaint.setTextSize(r * 0.25f);
                c.drawText(which == 1 ? "J / ESQ." : "K / DIR.", cx, cy - r * 0.33f, textPaint);
            }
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
                Bitmap s = sprites[champ.type * 4 + champ.slot];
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
            if (game.training) {
                textPaint.setColor(0xFF9FB0C6);
                drawCenteredFit(c, "Treino contra IA não conta pontos na tabela.",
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
                    // botoes de tela primeiro
                    for (int i = btnRects.size() - 1; i >= 0; i--) {
                        if (btnRects.get(i).contains(x, y)) {
                            handleButton(btnIds.get(i));
                            return true;
                        }
                    }
                    if (DESKTOP) return false;
                    if (screen == Screen.GAME) {
                        if (p1Rect.contains(x, y) && p1Pointer < 0) { p1Pointer = pid; pressP1 = true; return true; }
                        if (p2Rect.contains(x, y) && p2Pointer < 0) { p2Pointer = pid; pressP2 = true; return true; }
                        if (x < w * 0.55f && joyPointer < 0) {
                            joyPointer = pid;
                            joyBaseX = x; joyBaseY = y; joyKnobX = x; joyKnobY = y;
                            joyX = 0; joyY = 0;
                            return true;
                        }
                    }
                } else if (action == MotionEvent.ACTION_MOVE) {
                    for (int i = 0; i < e.getPointerCount(); i++) {
                        if (e.getPointerId(i) == joyPointer) {
                            float px = e.getX(i), py = e.getY(i);
                            float dx = px - joyBaseX, dy = py - joyBaseY;
                            float max = h * 0.16f;
                            float m = (float) Math.hypot(dx, dy);
                            if (m > max) { dx *= max / m; dy *= max / m; }
                            joyKnobX = joyBaseX + dx; joyKnobY = joyBaseY + dy;
                            joyX = dx / max; joyY = dy / max;
                            if (Math.hypot(joyX, joyY) < 0.14f) { joyX = 0; joyY = 0; }
                        }
                    }
                } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP
                        || action == MotionEvent.ACTION_CANCEL) {
                    if (pid == joyPointer) { joyPointer = -1; joyX = 0; joyY = 0; }
                    if (pid == p1Pointer) p1Pointer = -1;
                    if (pid == p2Pointer) p2Pointer = -1;
                }
                return true;
                } catch (Throwable t) {
                    registrarErro("toque na tela", t);
                }
            }
            return true;
        }

        private void handleButton(String id) {
            audio.click();
            switch (id) {
                case "nome": editName(); break;
                case "criar": createRoom(); break;
                case "procurar": openScan(); break;
                case "treino": screen = Screen.TRAIN_SETUP; break;
                case "pontuacao": screen = Screen.SCORE; break;
                case "rescan": if (requestAddress()) break; rooms.clear(); net.scanRooms(); setStatus("Procurando salas na rede local..."); break;
                case "voltar": case "sairjogo": leaveToMenu(); break;
                case "mudo":
                    audio.setMuted(!audio.muted);
                    prefs.edit().putBoolean("mudo", audio.muted).apply();
                    break;
                case "obstaculos":
                    if (net.isHost && game.phase == Game.PH_LOBBY) {
                        game.obstaclesEnabled = !game.obstaclesEnabled;
                        net.broadcastLobby();
                    }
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
                case "treinoObstaculos":
                    if (screen == Screen.TRAIN_SETUP) trainObstacles = !trainObstacles;
                    break;
                case "dificuldade0": case "dificuldade1": case "dificuldade2":
                    if (screen == Screen.TRAIN_SETUP)
                        trainDifficulty = Game.BotDifficulty.values()[id.charAt(id.length() - 1) - '0'];
                    break;
                case "bots-": trainBots = Math.max(1, trainBots - 1); break;
                case "bots+": trainBots = Math.min(3, trainBots + 1); break;
                case "revanche": rematchToLobby(); break;
                default:
                    if (id.startsWith("robo")) chooseType(Integer.parseInt(id.substring(4)));
                    else if (id.startsWith("sala")) {
                        int i = Integer.parseInt(id.substring(4));
                        if (i < rooms.size()) joinRoom(rooms.get(i));
                    }
                    break;
            }
        }
    }
}
