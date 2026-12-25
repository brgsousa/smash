package com.bruno.smash;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;

/** Rede local (LAN) do S.M.A.S.H.: descoberta UDP broadcast + host autoritativo UDP. */
public class Net {
    public static final int DISCOVERY_PORT = 47777;
    public static final int GAME_PORT = 47778;
    private static final String MAGIC = "SMASH1";

    public interface Listener {
        void onRoomFound(Room room);
        void onJoinAccepted(int slot);
        void onJoinRejected(String reason);
        void onLobbyChanged();
        /** Estado da partida (STATE) recebido e aceito: a MainActivity usa
         *  para sair do lobby e entrar na arena mesmo se o pacote LOBBY de
         *  início se perdeu (correção da v1.5). Sob a trava de estado. */
        void onStateChanged();
        void onHostLost();
        void onClientJoined(int slot);
        void onClientLeft(int slot);
        /** Tabela de pontuação mudou após merge com a de outro celular:
         *  a MainActivity persiste. Chamado sob a trava de estado. */
        void onScoreChanged();
    }

    public static class Room {
        public String hostName, version, ip;
        public int players, max, port;
        public long lastSeen;
    }

    private final Game game;
    private final Listener listener;
    private final Object lock; // trava unica de estado (a mesma da MainActivity)
    private final Score score; // tabela de pontuacao compartilhada com a MainActivity
    private volatile String myDeviceId = "";
    public volatile boolean isHost = false;
    public volatile boolean running = false;
    public volatile int mySlot = -1;
    private DatagramSocket socket;
    private Thread rxThread, discoveryThread;
    private InetAddress hostAddr;
    private int hostPort = GAME_PORT;
    private volatile long lastHostPacket = 0;
    private final ConcurrentHashMap<Integer, Long> clientSeen = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Integer, InetAddress> clientAddr = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Integer, Integer> clientPort = new ConcurrentHashMap<>();
    private volatile boolean scanning = false;
    // Sequência monotônica dos pacotes LOBBY/STATE do host: o cliente
    // ignora pacote velho/fora de ordem (ex.: um LOBBY "phase=lobby"
    // atrasado chegando depois do início não joga o cliente de volta).
    private long txSeq = 0;
    private long rxSeq = -1;
    // Slots que já confirmaram ter entrado na partida atual (ACK via
    // INPUT/IN com o ID da partida). O host segura a contagem até todos
    // entrarem (ou dar timeout) — ninguém fica preso no lobby (v1.5).
    private final java.util.Set<Integer> enteredSlots =
        java.util.Collections.newSetFromMap(new ConcurrentHashMap<>());
    // Sequência do SET (robô/pronto) por cliente: pacote fora de ordem
    // não desfaz um aceite/troca mais novo (v1.6, preparação de 15 s).
    private final ConcurrentHashMap<Integer, Long> lastSetSeq = new ConcurrentHashMap<>();
    private long txSetSeq = 0;

    public Net(Game game, Listener listener, Object lock, Score score) {
        this.game = game; this.listener = listener; this.lock = lock; this.score = score;
    }

    public void setMyDeviceId(String id) { myDeviceId = id == null ? "" : id; }

    public static String localIp() {
        try {
            Enumeration<NetworkInterface> ifs = NetworkInterface.getNetworkInterfaces();
            String fallback = null;
            while (ifs.hasMoreElements()) {
                NetworkInterface ni = ifs.nextElement();
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (InterfaceAddress ia : ni.getInterfaceAddresses()) {
                    InetAddress a = ia.getAddress();
                    if (a instanceof java.net.Inet4Address) {
                        String ip = a.getHostAddress();
                        if (ip.startsWith("192.168.") || ip.startsWith("10.") || ip.startsWith("172."))
                            return ip;
                        fallback = ip;
                    }
                }
            }
            if (fallback != null) return fallback;
        } catch (Exception ignored) {}
        return "sem rede";
    }

    private static List<InetAddress> broadcastAddresses() {
        List<InetAddress> out = new ArrayList<>();
        try {
            Enumeration<NetworkInterface> ifs = NetworkInterface.getNetworkInterfaces();
            while (ifs.hasMoreElements()) {
                NetworkInterface ni = ifs.nextElement();
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (InterfaceAddress ia : ni.getInterfaceAddresses()) {
                    if (ia.getBroadcast() != null) out.add(ia.getBroadcast());
                }
            }
            out.add(InetAddress.getByName("255.255.255.255"));
        } catch (Exception ignored) {}
        return out;
    }

    private void send(DatagramSocket s, String msg, InetAddress addr, int port) {
        try {
            byte[] data = msg.getBytes(StandardCharsets.UTF_8);
            s.send(new DatagramPacket(data, data.length, addr, port));
        } catch (Exception ignored) {}
    }

    // ---------------- HOST ----------------
    public boolean startHost() {
        stop();
        try {
            socket = new DatagramSocket(GAME_PORT);
            socket.setBroadcast(true);
            socket.setSoTimeout(500);
        } catch (Exception e) {
            try { socket = new DatagramSocket(); socket.setBroadcast(true); socket.setSoTimeout(500); }
            catch (Exception e2) { return false; }
        }
        isHost = true; running = true; mySlot = 0;
        rxThread = new Thread(this::hostLoop, "smash-host");
        rxThread.setDaemon(true); rxThread.start();
        discoveryThread = new Thread(this::discoveryResponder, "smash-discovery");
        discoveryThread.setDaemon(true); discoveryThread.start();
        return true;
    }

    private void discoveryResponder() {
        DatagramSocket ds = null;
        try {
            ds = new DatagramSocket(DISCOVERY_PORT);
            ds.setBroadcast(true); ds.setSoTimeout(500);
            byte[] buf = new byte[1024];
            while (running && isHost) {
                DatagramPacket p = new DatagramPacket(buf, buf.length);
                try { ds.receive(p); } catch (Exception e) { continue; }
                String msg = new String(p.getData(), 0, p.getLength(), StandardCharsets.UTF_8);
                String[] f = msg.split("\\|", -1);
                if (f.length >= 2 && f[0].equals(MAGIC) && f[1].equals("DISCOVER")) {
                    String reply;
                    synchronized (lock) {
                        String hostName = game.players[0] != null ? game.players[0].name : "Host";
                        reply = MAGIC + "|ROOM|" + Game.VERSION + "|" + hostName + "|"
                            + game.playerCount() + "|" + Game.MAX_PLAYERS + "|" + socket.getLocalPort()
                            + "|" + (game.phase == Game.PH_LOBBY ? "lobby" : "jogando");
                    }
                    send(ds, reply, p.getAddress(), p.getPort());
                }
            }
        } catch (Exception ignored) {
        } finally { if (ds != null) ds.close(); }
    }

    private void hostLoop() {
        byte[] buf = new byte[8192];
        while (running && isHost) {
            DatagramPacket p = new DatagramPacket(buf, buf.length);
            try { socket.receive(p); }
            catch (Exception e) {
                synchronized (lock) {
                    if (!running || !isHost) return;
                    checkClientTimeouts();
                }
                continue;
            }
            String msg = new String(p.getData(), 0, p.getLength(), StandardCharsets.UTF_8);
            String[] f = msg.split("\\|", -1);
            if (f.length < 2 || !f[0].equals(MAGIC)) continue;
            try {
              synchronized (lock) {
                  if (!running || !isHost) return;
                  handleHostMessage(f, p);
              }
            } catch (Exception ignored) {}
        }
    }

    /** Trata uma mensagem de cliente. Chamado sob a trava de estado;
     *  separado do loop de socket para testar o protocolo headless. */
    void handleHostMessage(String[] f, DatagramPacket p) {
                switch (f[1]) {
                    case "JOIN": handleJoin(f, p); break;
                    case "SET": {
                        int slot = Integer.parseInt(f[2]);
                        if (validClient(slot, p) && game.players[slot] != null) {
                            // SET|slot|tipo|pronto|seq — ignora pacote velho
                            long seq = f.length > 5 ? parseLong(f[5]) : -1;
                            Long last = lastSetSeq.get(slot);
                            if (seq >= 0 && last != null && seq <= last) break;
                            if (seq >= 0) lastSetSeq.put(slot, seq);
                            // robô pode trocar no lobby e na preparação;
                            // o pronto que vale é o que o cliente mandou
                            // (trocar de robô na preparação desmarca lá)
                            if (game.phase == Game.PH_LOBBY || game.phase == Game.PH_PREP)
                                game.players[slot].type = Game.clampType(Integer.parseInt(f[3]));
                            game.players[slot].ready = f[4].equals("1");
                            clientSeen.put(slot, System.currentTimeMillis());
                            broadcastLobby();
                            // se a partida já começou (ou está na
                            // preparação), manda também o estado: cliente
                            // ainda no lobby entra/sincroniza na hora
                            if (game.phase != Game.PH_LOBBY) sendStateTo(slot);
                            listener.onLobbyChanged();
                        }
                        break;
                    }
                    case "INPUT": {
                        int slot = Integer.parseInt(f[2]);
                        if (validClient(slot, p)) {
                            clientSeen.put(slot, System.currentTimeMillis());
                            // INPUT só é enviado da tela da arena e carrega o
                            // ID da partida: é o ACK de "entrei na partida"
                            if (f.length > 7 && game.phase != Game.PH_LOBBY
                                    && !game.matchId.isEmpty() && f[7].equals(game.matchId)) {
                                enteredSlots.add(slot);
                                game.setInput(slot, Float.parseFloat(f[3]), Float.parseFloat(f[4]),
                                    f[5].equals("1"), f[6].equals("1"), f.length > 8 && f[8].equals("1"));
                            }
                            // cliente na arena mas host voltou ao lobby
                            // (revanche): devolve o lobby para ele acompanhar
                            if (game.phase == Game.PH_LOBBY) sendLobbyTo(slot);
                        }
                        break;
                    }
                    case "IN": {
                        // ACK explícito de entrada na partida (IN|slot|matchId)
                        int slot = Integer.parseInt(f[2]);
                        if (validClient(slot, p)) {
                            clientSeen.put(slot, System.currentTimeMillis());
                            if (f.length > 3 && game.phase != Game.PH_LOBBY
                                    && !game.matchId.isEmpty() && f[3].equals(game.matchId))
                                enteredSlots.add(slot);
                        }
                        break;
                    }
                    case "LEAVE": {
                        int slot = Integer.parseInt(f[2]);
                        if (validClient(slot, p)) removeClient(slot);
                        break;
                    }
                    case "PING": {
                        int slot = Integer.parseInt(f[2]);
                        if (validClient(slot, p)) {
                            clientSeen.put(slot, System.currentTimeMillis());
                            // Cliente no lobby pinga a cada 1 s. Se a partida
                            // já começou (ele perdeu o pacote de início),
                            // responde com lobby+estado atuais para ele
                            // entrar na arena — nunca fica preso (v1.5).
                            if (game.phase != Game.PH_LOBBY) {
                                sendLobbyTo(slot);
                                sendStateTo(slot);
                            }
                        }
                        break;
                    }
                    case "SCORE": {
                        // tabela de pontuacao de um cliente: merge e, se mudou,
                        // repassa para todos (propaga o ponto novo na hora)
                        int slot = Integer.parseInt(f[2]);
                        if (validClient(slot, p)) {
                            clientSeen.put(slot, System.currentTimeMillis());
                            if (f.length > 3 && score.merge(Score.deserialize(f[3]))) {
                                listener.onScoreChanged();
                                broadcastScore();
                            }
                        }
                        break;
                    }
                }
                checkClientTimeouts();
    }

    private boolean validClient(int slot, DatagramPacket p) {
        InetAddress a = clientAddr.get(slot);
        return a != null && a.equals(p.getAddress())
            && Integer.valueOf(p.getPort()).equals(clientPort.get(slot));
    }

    private void handleJoin(String[] f, DatagramPacket p) {
        // JOIN|versao|nome|tipo|idDoCelular
        String version = f.length > 2 ? f[2] : "?";
        if (!version.equals(Game.VERSION)) {
            send(socket, MAGIC + "|REJECT|Versão diferente! O host está na v" + Game.VERSION
                + " e você na v" + version + ". Atualizem para a mesma versão do S.M.A.S.H.",
                p.getAddress(), p.getPort());
            return;
        }
        String deviceId = f.length > 5 ? f[5].trim() : "";
        if (deviceId.length() > 64) deviceId = "";
        // reconexao: mesmo celular (ID) ou mesmo endereco volta para o slot dele
        for (int s = 1; s < Game.MAX_PLAYERS; s++) {
            if (game.players[s] == null || game.players[s].ai) continue;
            boolean sameDevice = !deviceId.isEmpty() && deviceId.equals(game.players[s].deviceId);
            InetAddress a = clientAddr.get(s);
            boolean sameAddr = a != null && a.equals(p.getAddress());
            if (sameDevice || (sameAddr && deviceId.isEmpty())) {
                // Uma nova conexão reinicia a sequência. JOIN repetido não.
                if (!validClient(s, p)) lastSetSeq.remove(s);
                clientAddr.put(s, p.getAddress());
                clientPort.put(s, p.getPort());
                clientSeen.put(s, System.currentTimeMillis());
                game.players[s].connected = true;
                if (!deviceId.isEmpty()) game.players[s].deviceId = deviceId;
                if (f.length > 3) game.players[s].name = Game.sanitize(f[3]);
                send(socket, MAGIC + "|ACCEPT|" + s + "|" + Game.VERSION, p.getAddress(), p.getPort());
                sendScoreTo(s);
                broadcastLobby();
                return;
            }
        }
        if (game.phase != Game.PH_LOBBY) {
            send(socket, MAGIC + "|REJECT|" + (game.phase == Game.PH_PREP
                ? "A partida está para começar (preparação). Aguarde a próxima."
                : "A partida já começou. Aguarde a próxima."), p.getAddress(), p.getPort());
            return;
        }
        String name = f.length > 3 ? f[3] : "Jogador";
        int type = 0; try { type = Integer.parseInt(f[4]); } catch (Exception ignored) {}
        Game.Player pl = game.addPlayer(name, type, false);
        if (pl == null) {
            send(socket, MAGIC + "|REJECT|Sala cheia (máximo de 4 jogadores).", p.getAddress(), p.getPort());
            return;
        }
        pl.deviceId = deviceId;
        clientAddr.put(pl.slot, p.getAddress());
        clientPort.put(pl.slot, p.getPort());
        clientSeen.put(pl.slot, System.currentTimeMillis());
        send(socket, MAGIC + "|ACCEPT|" + pl.slot + "|" + Game.VERSION, p.getAddress(), p.getPort());
        sendScoreTo(pl.slot); // tabela unificada chega junto com a entrada no lobby
        broadcastLobby();
        listener.onClientJoined(pl.slot);
        listener.onLobbyChanged();
    }

    private void removeClient(int slot) {
        clientAddr.remove(slot); clientPort.remove(slot); clientSeen.remove(slot);
        enteredSlots.remove(slot);
        lastSetSeq.remove(slot);
        if (game.phase == Game.PH_LOBBY) {
            game.players[slot] = null;
        } else if (game.players[slot] != null) {
            game.players[slot].connected = false;
            game.setInput(slot, 0, 0, false, false);
        }
        broadcastLobby();
        listener.onClientLeft(slot);
        listener.onLobbyChanged();
    }

    private void checkClientTimeouts() {
        long now = System.currentTimeMillis();
        for (Integer slot : new ArrayList<>(clientSeen.keySet())) {
            Long seen = clientSeen.get(slot);
            if (seen != null && now - seen > 7000) removeClient(slot);
        }
    }

    /** Começa a esperar a confirmação de entrada dos clientes nesta
     *  partida (chamado pelo host ao iniciar/revanche). */
    public void beginMatchWait() {
        synchronized (lock) { enteredSlots.clear(); }
    }

    /** Slots de clientes conectados que ainda não confirmaram ter
     *  entrado na partida atual. Vazio = todos dentro. */
    public List<Integer> pendingEntrants() {
        synchronized (lock) {
            List<Integer> out = new ArrayList<>();
            for (Integer slot : clientAddr.keySet()) {
                Game.Player p = slot >= 0 && slot < Game.MAX_PLAYERS ? game.players[slot] : null;
                if (p != null && p.connected && !p.ai && !enteredSlots.contains(slot))
                    out.add(slot);
            }
            Collections.sort(out);
            return out;
        }
    }

    public boolean allClientsEntered() { return pendingEntrants().isEmpty(); }

    private String lobbyMessage() {
        StringBuilder sb = new StringBuilder(MAGIC).append("|LOBBY|").append(game.phase)
            .append("|").append(++txSeq)
            .append("|").append(game.matchId == null ? "" : game.matchId)
            .append(",").append(String.format(Locale.US, "%.2f", game.phaseTimer))
            .append(",").append(game.obstaclesEnabled ? 1 : 0)
            .append(",").append(game.powerupsEnabled ? 1 : 0).append(",").append(game.fillBots ? 1 : 0);
        for (int i = 0; i < Game.MAX_PLAYERS; i++) {
            Game.Player p = game.players[i];
            if (p == null) continue;
            sb.append(";").append(i).append(",").append(p.name).append(",").append(p.type)
              .append(",").append(p.ready ? 1 : 0).append(",").append(p.ai ? 1 : 0)
              .append(",").append(p.wins).append(",").append(p.connected ? 1 : 0)
              .append(",").append(p.deviceId == null ? "" : p.deviceId)
              .append(",").append(score.winsOf(p.deviceId));
        }
        return sb.toString();
    }

    public void broadcastLobby() {
      synchronized (lock) {
        if (!isHost || socket == null) return;
        String msg = lobbyMessage();
        for (Integer slot : clientAddr.keySet())
            send(socket, msg, clientAddr.get(slot), clientPort.get(slot));
      }
    }

    private void sendLobbyTo(int slot) {
        InetAddress a = clientAddr.get(slot);
        Integer port = clientPort.get(slot);
        if (a == null || port == null || socket == null) return;
        send(socket, lobbyMessage(), a, port);
    }

    private String stateMessage() {
        StringBuilder sb = new StringBuilder(MAGIC).append("|STATE|")
            .append(game.phase).append("|").append(game.round).append("|")
            .append(String.format(Locale.US, "%.2f", game.phaseTimer)).append("|")
            .append(game.roundWinner).append("|").append(game.champion).append("|");
        for (int i = 0; i < Game.MAX_PLAYERS; i++)
            sb.append(game.players[i] == null ? 0 : game.players[i].wins).append(",");
        sb.append("|");
        boolean first = true;
        for (int i = 0; i < Game.MAX_PLAYERS; i++) {
            Game.Robot r = game.robots[i];
            if (r == null) continue;
            if (!first) sb.append(";");
            first = false;
            sb.append(i).append(",").append(r.type).append(",")
              .append(fmt(r.x)).append(",").append(fmt(r.y)).append(",").append(fmt(r.angle)).append(",")
              .append(fmt(r.hp)).append(",").append(fmt(r.maxHp)).append(",").append(r.alive ? 1 : 0).append(",")
              .append(fmt(r.cd1)).append(",").append(fmt(r.cd2)).append(",")
              .append(r.shieldTime > 0 ? 1 : 0).append(",").append(r.stunTime > 0 ? 1 : 0).append(",")
              .append(r.sawTime > 0 ? 1 : 0).append(",").append(Math.round(r.hammerAge*1000)).append(",").append(fmt(r.pickupShield))
              .append(",").append(Math.round(r.pickupShieldTime*1000)).append(",").append(fmt(r.cd3));
        }
        sb.append("|");
        first = true;
        for (Game.Projectile p : game.projectiles) {
            if (!first) sb.append(";");
            first = false;
            sb.append(fmt(p.x)).append(",").append(fmt(p.y)).append(",").append(fmt(p.angle)).append(",").append(p.owner);
        }
        sb.append("|");
        first = true;
        for (Game.Mine m : game.mines) {
            if (!first) sb.append(";");
            first = false;
            sb.append(fmt(m.x)).append(",").append(fmt(m.y)).append(",").append(m.owner).append(",").append(m.armTime > 0 ? 0 : 1);
        }
        sb.append("|");
        first = true;
        for (Game.Event e : game.events) {
            if (!first) sb.append(";");
            first = false;
            sb.append(e.code).append(",").append(fmt(e.x)).append(",").append(fmt(e.y))
              .append(",").append(fmt(e.amount)).append(",").append(e.slot);
        }
        sb.append("|").append(game.matchId == null ? "" : game.matchId);
        sb.append("|").append(++txSeq).append("|").append(game.obstaclesEnabled ? 1 : 0);
        for (Game.Obstacle o : game.obstacles)
            sb.append(";").append(o.type).append(",").append((int)o.x).append(",").append((int)o.y)
              .append(",").append(Math.round(o.timer * 1000));
        sb.append("|").append(game.startedReady ? 1 : 0);
        sb.append("|").append(game.powerupsEnabled ? 1 : 0).append(",").append(game.fillBots ? 1 : 0)
            .append(",").append(game.rankedMatch ? 1 : 0);
        sb.append("|");
        first = true;
        for (Game.Powerup item : game.powerups) {
            if (!first) sb.append(";");
            first = false;
            sb.append(item.type).append(",").append(fmt(item.x)).append(",").append(fmt(item.y))
                .append(",").append(Math.round(item.life*1000));
        }
        // STATE contém a lista de bots: se o pacote LOBBY de início for perdido,
        // o cliente ainda sabe quem ocupa cada vaga e seus nomes no placar.
        sb.append("|");
        first = true;
        for (Game.Player bot : game.players) if (bot != null && bot.ai) {
            if (!first) sb.append(";");
            first = false;
            sb.append(bot.slot).append(",").append(bot.name).append(",").append(bot.type);
        }
        sb.append("|").append(game.timeStopOwner).append(",").append(Math.round(game.timeStopLeft*1000)).append(",").append(Math.round(game.timeStopGrace*1000));
        return sb.toString();
    }

    public void broadcastState() {
      synchronized (lock) {
        if (!isHost || socket == null) return;
        String msg = stateMessage();
        for (Integer slot : clientAddr.keySet())
            send(socket, msg, clientAddr.get(slot), clientPort.get(slot));
      }
    }

    private void sendStateTo(int slot) {
        InetAddress a = clientAddr.get(slot);
        Integer port = clientPort.get(slot);
        if (a == null || port == null || socket == null) return;
        send(socket, stateMessage(), a, port);
    }

    private static String fmt(float v) { return String.format(Locale.US, "%.1f", v); }

    // ---------------- CLIENTE ----------------
    public void scanRooms() {
        if (scanning) return;
        scanning = true;
        Thread t = new Thread(() -> {
            DatagramSocket ds = null;
            try {
                ds = new DatagramSocket();
                ds.setBroadcast(true); ds.setSoTimeout(400);
                String req = MAGIC + "|DISCOVER|" + Game.VERSION;
                long end = System.currentTimeMillis() + 3500;
                long nextSend = 0;
                byte[] buf = new byte[1024];
                while (System.currentTimeMillis() < end && scanning) {
                    if (System.currentTimeMillis() >= nextSend) {
                        for (InetAddress b : broadcastAddresses()) send(ds, req, b, DISCOVERY_PORT);
                        nextSend = System.currentTimeMillis() + 700;
                    }
                    DatagramPacket p = new DatagramPacket(buf, buf.length);
                    try { ds.receive(p); } catch (Exception e) { continue; }
                    String msg = new String(p.getData(), 0, p.getLength(), StandardCharsets.UTF_8);
                    String[] f = msg.split("\\|", -1);
                    if (f.length >= 7 && f[0].equals(MAGIC) && f[1].equals("ROOM")) {
                        Room r = new Room();
                        r.version = f[2]; r.hostName = f[3];
                        r.players = parseInt(f[4]); r.max = parseInt(f[5]); r.port = parseInt(f[6]);
                        r.ip = p.getAddress().getHostAddress();
                        r.lastSeen = System.currentTimeMillis();
                        listener.onRoomFound(r);
                    }
                }
            } catch (Exception ignored) {
            } finally { if (ds != null) ds.close(); scanning = false; }
        }, "smash-scan");
        t.setDaemon(true); t.start();
    }

    public void stopScan() { scanning = false; }

    public boolean joinRoom(Room room, String name, int type) {
        stop();
        try {
            socket = new DatagramSocket();
            socket.setBroadcast(true); socket.setSoTimeout(500);
            hostAddr = InetAddress.getByName(room.ip);
            hostPort = room.port > 0 ? room.port : GAME_PORT;
        } catch (Exception e) { return false; }
        isHost = false; running = true; mySlot = -1;
        lastHostPacket = System.currentTimeMillis();
        rxThread = new Thread(this::clientLoop, "smash-client");
        rxThread.setDaemon(true); rxThread.start();
        // tenta entrar algumas vezes (UDP pode perder pacote)
        Thread joiner = new Thread(() -> {
            for (int i = 0; i < 8 && running && mySlot < 0; i++) {
                send(socket, MAGIC + "|JOIN|" + Game.VERSION + "|" + Game.sanitize(name) + "|" + type
                    + "|" + myDeviceId, hostAddr, hostPort);
                try { Thread.sleep(600); } catch (InterruptedException ignored) {}
            }
            if (running && mySlot < 0) listener.onJoinRejected("Sem resposta do host. Confira se estão na mesma rede Wi-Fi.");
        }, "smash-join");
        joiner.setDaemon(true); joiner.start();
        return true;
    }

    private void clientLoop() {
        byte[] buf = new byte[8192];
        while (running && !isHost) {
            DatagramPacket p = new DatagramPacket(buf, buf.length);
            try { socket.receive(p); }
            catch (Exception e) {
                synchronized (lock) {
                    if (!running || isHost) return;
                    if (mySlot < 0 || System.currentTimeMillis() - lastHostPacket <= 7000) continue;
                    running = false;
                    listener.onHostLost();
                }
                continue;
            }
            String msg = new String(p.getData(), 0, p.getLength(), StandardCharsets.UTF_8);
            String[] f = msg.split("\\|", -1);
            if (f.length < 2 || !f[0].equals(MAGIC)) continue;
            try {
              synchronized (lock) {
                  if (!running || isHost) return;
                  if (!p.getAddress().equals(hostAddr) || p.getPort() != hostPort) continue;
                  lastHostPacket = System.currentTimeMillis();
                  handleClientMessage(f);
              }
            } catch (Exception ignored) {}
        }
    }

    /** Trata uma mensagem do host. Chamado sob a trava de estado;
     *  separado do loop de socket para testar o protocolo headless. */
    void handleClientMessage(String[] f) {
                switch (f[1]) {
                    case "ACCEPT":
                        mySlot = Integer.parseInt(f[2]);
                        sendScoreTable(); // manda minha tabela para o host fazer merge
                        listener.onJoinAccepted(mySlot);
                        break;
                    case "SCORE":
                        // tabela do host (ja unificada): merge local
                        if (f.length > 3 && score.merge(Score.deserialize(f[3])))
                            listener.onScoreChanged();
                        break;
                    case "REJECT":
                        listener.onJoinRejected(f.length > 2 ? f[2] : "Recusado pelo host.");
                        break;
                    case "LOBBY": if (parseLobby(f)) listener.onLobbyChanged(); break;
                    case "STATE": if (parseState(f)) listener.onStateChanged(); break;
                }
    }

    /** Aceita só pacote LOBBY/STATE mais novo que o último visto:
     *  pacote velho ou fora de ordem não desfaz a transição de tela. */
    private boolean acceptSeq(long seq) {
        if (seq <= rxSeq) return false;
        rxSeq = seq;
        return true;
    }

    private boolean parseLobby(String[] f) {
        // LOBBY|phase|seq|matchId,timer,obstaculos;slot,nome,tipo,pronto,ia,vitorias,conectado,idCelular,pontosTotal;...
        if (f.length < 5 || !acceptSeq(parseLong(f[3]))) return false;
        game.phase = parseInt(f[2]);
        if (game.phase != Game.PH_FIGHT) { game.timeStopOwner=-1; game.timeStopLeft=0; game.timeStopGrace=0; }
        String[] head = f[4].split(";", -1);
        if (head.length > 0) {
            String[] cab = head[0].split(",", -1);
            game.matchId = cab[0].trim();
            if (cab.length > 1) game.phaseTimer = parseFloat(cab[1]);
            game.obstaclesEnabled = cab.length > 2 && cab[2].equals("1");
            game.powerupsEnabled = cab.length > 3 && cab[3].equals("1");
            game.fillBots = cab.length > 4 && cab[4].equals("1");
        }
        boolean[] seen = new boolean[Game.MAX_PLAYERS];
        for (int i = 1; i < head.length; i++) {
            String[] c = head[i].split(",", -1);
            if (c.length < 7) continue;
            int slot = parseInt(c[0]);
            if (slot < 0 || slot >= Game.MAX_PLAYERS) continue;
            seen[slot] = true;
            if (game.players[slot] == null) game.players[slot] = new Game.Player(slot);
            Game.Player p = game.players[slot];
            p.name = c[1]; p.type = Game.clampType(parseInt(c[2]));
            p.ready = c[3].equals("1"); p.ai = c[4].equals("1");
            p.wins = parseInt(c[5]); p.connected = c[6].equals("1");
            if (c.length > 7) p.deviceId = c[7].trim();
            // pontos totais vindos do host entram na tabela (merge maior-vence)
            if (c.length > 8 && !p.deviceId.isEmpty()) {
                Score.Entry e = new Score.Entry(p.deviceId, p.name, parseInt(c[8]), 0);
                Score one = Score.deserialize(e.id + "," + e.nick + "," + e.wins + ",0");
                if (score.merge(one)) listener.onScoreChanged();
            }
        }
        for (int i = 0; i < Game.MAX_PLAYERS; i++)
            if (!seen[i] && game.phase == Game.PH_LOBBY) game.players[i] = null;
        return true;
    }

    private boolean parseState(String[] f) {
        // STATE|phase|round|timer|roundWinner|champion|wins,|robots|projectiles|mines|events|matchId|seq|ativados;tipo,x,y,tempoMs|todosProntos
        if (f.length < 16 || !acceptSeq(parseLong(f[13]))) return false;
        game.phase = parseInt(f[2]);
        game.round = parseInt(f[3]);
        game.phaseTimer = parseFloat(f[4]);
        game.roundWinner = parseInt(f[5]);
        game.champion = parseInt(f[6]);
        if (f.length > 18) {
            boolean[] bots = new boolean[Game.MAX_PLAYERS];
            if (!f[18].isEmpty()) for (String entry : f[18].split(";", -1)) {
                String[] fields=entry.split(",", -1);
                if (fields.length!=3) continue;
                int slot=parseInt(fields[0]);
                if (slot<1 || slot>=Game.MAX_PLAYERS || slot==mySlot) continue;
                bots[slot]=true;
                Game.Player bot=game.players[slot];
                if (bot==null || !bot.ai) bot=new Game.Player(slot);
                bot.ai=true; bot.ready=true; bot.connected=true; bot.deviceId="";
                bot.name=Game.sanitize(fields[1]); bot.type=Game.clampType(parseInt(fields[2]));
                game.players[slot]=bot;
            }
            for (int slot=1;slot<Game.MAX_PLAYERS;slot++)
                if (!bots[slot] && game.players[slot]!=null && game.players[slot].ai) game.players[slot]=null;
        }
        String[] wins = f[7].split(",", -1);
        for (int i = 0; i < Math.min(4, wins.length); i++)
            if (game.players[i] != null) game.players[i].wins = parseInt(wins[i]);
        boolean[] seen = new boolean[Game.MAX_PLAYERS];
        if (f.length > 8 && !f[8].isEmpty()) {
            for (String rs : f[8].split(";", -1)) {
                String[] c = rs.split(",", -1);
                if (c.length < 13) continue;
                int slot = parseInt(c[0]);
                if (slot < 0 || slot >= Game.MAX_PLAYERS) continue;
                seen[slot] = true;
                Game.Robot r = game.robots[slot];
                if (r == null) { r = new Game.Robot(); r.slot = slot; game.robots[slot] = r; r.rx = parseFloat(c[2]); r.ry = parseFloat(c[3]); r.rangle = parseFloat(c[4]); }
                r.type = Game.clampType(parseInt(c[1]));
                r.x = parseFloat(c[2]); r.y = parseFloat(c[3]); r.angle = parseFloat(c[4]);
                r.hp = parseFloat(c[5]); r.maxHp = parseFloat(c[6]);
                r.alive = c[7].equals("1");
                r.cd1 = parseFloat(c[8]); r.cd2 = parseFloat(c[9]);
                r.shieldTime = c[10].equals("1") ? 1f : 0f;
                r.stunTime = c[11].equals("1") ? 1f : 0f;
                r.sawTime = c[12].equals("1") ? 1f : 0f;
                r.hammerAge = c.length > 13 ? parseInt(c[13])/1000f : -1f;
                r.pickupShield = c.length > 14 ? Math.max(0,parseFloat(c[14])) : 0f;
                r.pickupShieldTime = c.length > 15 ? Math.max(0,parseInt(c[15])/1000f) : 0f;
                r.cd3 = c.length > 16 ? Math.max(0,parseFloat(c[16])) : 0f;
            }
        }
        for (int i = 0; i < Game.MAX_PLAYERS; i++) if (!seen[i]) game.robots[i] = null;
        game.projectiles.clear();
        if (f.length > 9 && !f[9].isEmpty()) {
            for (String ps : f[9].split(";", -1)) {
                String[] c = ps.split(",", -1);
                if (c.length < 4) continue;
                Game.Projectile p = new Game.Projectile();
                p.x = parseFloat(c[0]); p.y = parseFloat(c[1]); p.angle = parseFloat(c[2]); p.owner = parseInt(c[3]);
                game.projectiles.add(p);
            }
        }
        game.mines.clear();
        if (f.length > 10 && !f[10].isEmpty()) {
            for (String ms : f[10].split(";", -1)) {
                String[] c = ms.split(",", -1);
                if (c.length < 4) continue;
                Game.Mine m = new Game.Mine();
                m.x = parseFloat(c[0]); m.y = parseFloat(c[1]); m.owner = parseInt(c[2]);
                m.armTime = c[3].equals("1") ? 0f : 1f;
                game.mines.add(m);
            }
        }
        if (f.length > 11 && !f[11].isEmpty()) {
            for (String es : f[11].split(";", -1)) {
                String[] c = es.split(",", -1);
                if (c.length < 5) continue;
                if (game.events.size() < 120)
                    game.events.add(new Game.Event(parseInt(c[0]), parseFloat(c[1]), parseFloat(c[2]),
                        parseFloat(c[3]), parseInt(c[4])));
            }
        }
        game.matchId = f[12].trim();
        game.startedReady = f[15].equals("1");
        String[] layout = f[14].split(";");
        game.obstaclesEnabled = layout.length > 0 && layout[0].equals("1");
        game.obstacles.clear();
        for (int i = 1; game.obstaclesEnabled && i < layout.length && i <= Game.MAX_OBSTACLES; i++) {
            String[] fields = layout[i].split(",");
            if (fields.length != 4) continue;
            Game.Obstacle o = new Game.Obstacle(parseInt(fields[0]), parseInt(fields[1]), parseInt(fields[2]));
            o.timer = parseInt(fields[3]) / 1000f;
            game.obstacles.add(o);
        }
        if (f.length > 16) {
            String[] options=f[16].split(",",-1);
            game.powerupsEnabled=options.length>0 && options[0].equals("1");
            game.fillBots=options.length>1 && options[1].equals("1");
            game.rankedMatch=options.length>2 && options[2].equals("1");
        }
        game.powerups.clear();
        if(game.powerupsEnabled && f.length>17 && !f[17].isEmpty()) {
            for(String item:f[17].split(";",-1)) {
                String[] fields=item.split(",",-1);
                if(fields.length!=4 || game.powerups.size()>=4) continue;
                int type=parseInt(fields[0]);
                float x=parseFloat(fields[1]), y=parseFloat(fields[2]), life=parseInt(fields[3])/1000f;
                if((type==Game.Powerup.HEALTH || type==Game.Powerup.SHIELD) && Float.isFinite(x) && Float.isFinite(y)
                    && x>=Game.WALL && x<=Game.ARENA_W-Game.WALL && y>=Game.WALL && y<=Game.ARENA_H-Game.WALL && life>0)
                    game.powerups.add(new Game.Powerup(type,x,y,life));
            }
        }
        game.timeStopOwner = -1; game.timeStopLeft = 0; game.timeStopGrace = 0;
        if (game.phase == Game.PH_FIGHT && f.length > 19) {
            String[] ts = f[19].split(",",-1);
            if (ts.length >= 2) {
                if (ts.length >= 3) game.timeStopGrace=Math.max(0,Math.min(Game.TIME_STOP_GRACE,parseInt(ts[2])/1000f));
                int owner = parseInt(ts[0]); float left = parseInt(ts[1])/1000f;
                if (owner >= 0 && owner < Game.MAX_PLAYERS && left > 0 &&
                        game.robots[owner] != null && game.robots[owner].alive) {
                    game.timeStopOwner=owner; game.timeStopLeft=Math.min(Game.TIME_STOP_DURATION,left);
                    for (Game.Robot robot : game.robots) if (game.frozen(robot)) {
                        robot.rx=robot.x; robot.ry=robot.y; robot.rangle=robot.angle;
                    }
                }
            }
        }
        return true;
    }

    // ---------------- pontuação (tabela unificada) ----------------
    /** Envia minha tabela: host transmite para todos os clientes;
     *  cliente manda para o host (que faz merge e repassa se mudar).
     *  Vai em partes para nenhum pacote UDP ficar grande demais. */
    public void sendScoreTable() {
      synchronized (lock) {
        if (socket == null || !running) return;
        if (isHost) broadcastScore();
        else if (mySlot >= 0 && hostAddr != null)
            for (String msg : scoreMessages(mySlot))
                send(socket, msg, hostAddr, hostPort);
      }
    }

    private void broadcastScore() {
        if (!isHost || socket == null) return;
        for (String msg : scoreMessages(0))
            for (Integer slot : clientAddr.keySet())
                send(socket, msg, clientAddr.get(slot), clientPort.get(slot));
    }

    private void sendScoreTo(int slot) {
        InetAddress a = clientAddr.get(slot);
        Integer port = clientPort.get(slot);
        if (a == null || port == null || socket == null) return;
        for (String msg : scoreMessages(0)) send(socket, msg, a, port);
    }

    private List<String> scoreMessages(int fromSlot) {
        String payload = score.serializeForSync(myDeviceId);
        List<String> out = new ArrayList<>();
        if (payload.isEmpty()) return out;
        StringBuilder chunk = new StringBuilder();
        for (String entry : payload.split(";", -1)) {
            if (chunk.length() > 0 && chunk.length() + entry.length() + 1 > 2800) {
                out.add(MAGIC + "|SCORE|" + fromSlot + "|" + chunk);
                chunk.setLength(0);
            }
            if (chunk.length() > 0) chunk.append(';');
            chunk.append(entry);
        }
        if (chunk.length() > 0) out.add(MAGIC + "|SCORE|" + fromSlot + "|" + chunk);
        return out;
    }

    public void sendInput(float jx, float jy, boolean p1, boolean p2) {
        sendInput(jx,jy,p1,p2,false);
    }
    public void sendInput(float jx, float jy, boolean p1, boolean p2, boolean p3) {
        if (isHost || socket == null || mySlot < 0 || hostAddr == null) return;
        // o ID da partida no INPUT é o ACK de entrada: o host sabe que
        // este celular já está na arena desta partida (v1.5)
        send(socket, MAGIC + "|INPUT|" + mySlot + "|"
            + String.format(Locale.US, "%.2f", jx) + "|" + String.format(Locale.US, "%.2f", jy)
            + "|" + (p1 ? 1 : 0) + "|" + (p2 ? 1 : 0)
            + "|" + (game.matchId == null ? "" : game.matchId) + "|" + (p3 ? 1 : 0), hostAddr, hostPort);
    }

    /** ACK explícito ao entrar na arena (o INPUT periódico reforça). */
    public void sendEntered() {
        if (isHost || socket == null || mySlot < 0 || hostAddr == null) return;
        send(socket, MAGIC + "|IN|" + mySlot + "|"
            + (game.matchId == null ? "" : game.matchId), hostAddr, hostPort);
    }

    public void sendSet(int type, boolean ready) {
        if (isHost || socket == null || mySlot < 0 || hostAddr == null) return;
        send(socket, MAGIC + "|SET|" + mySlot + "|" + type + "|" + (ready ? 1 : 0)
            + "|" + (++txSetSeq), hostAddr, hostPort);
    }

    public void sendPing() {
        if (isHost || socket == null || mySlot < 0 || hostAddr == null) return;
        send(socket, MAGIC + "|PING|" + mySlot, hostAddr, hostPort);
    }

    public void stop() {
        stopScan();
        if (!isHost && socket != null && mySlot >= 0 && hostAddr != null)
            send(socket, MAGIC + "|LEAVE|" + mySlot, hostAddr, hostPort);
        running = false;
        if (socket != null) { socket.close(); socket = null; }
        clientAddr.clear(); clientPort.clear(); clientSeen.clear();
        enteredSlots.clear(); lastSetSeq.clear(); rxSeq = -1;
        mySlot = -1; hostAddr = null;
    }

    private static int parseInt(String s) { try { return Integer.parseInt(s.trim()); } catch (Exception e) { return 0; } }
    private static long parseLong(String s) { try { return Long.parseLong(s.trim()); } catch (Exception e) { return -1; } }
    private static float parseFloat(String s) { try { return Float.parseFloat(s.trim()); } catch (Exception e) { return 0f; } }

    public List<Integer> clientSlots() {
        List<Integer> out = new ArrayList<>(clientAddr.keySet());
        Collections.sort(out);
        return out;
    }
}
