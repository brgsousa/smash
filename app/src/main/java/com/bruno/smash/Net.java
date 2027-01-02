package com.bruno.smash;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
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
    // A leitura UDP do convidado independe da trava de desenho/simulação.
    // Um receptor por conexão, com mailbox limitado e um consumidor sob lock.
    private volatile ClientSession clientSession;
    private static final int CLIENT_STATE_LIMIT = 4, CLIENT_INBOX_LIMIT = 64;
    private static final class Received {
        final String[] fields;
        final long receivedNs;
        Received(String[] fields,long receivedNs){this.fields=fields;this.receivedNs=receivedNs;}
        String kind(){return fields[1];}
        long stateSeq(){return fields.length>13?parseLong(fields[13]):-1;}
    }
    private static final class ClientSession {
        final DatagramSocket socket;
        final InetAddress host;
        final int port;
        final ArrayDeque<Received> inbox=new ArrayDeque<>();
        long lastReceivedNs=System.nanoTime();
        ClientSession(DatagramSocket socket,InetAddress host,int port){
            this.socket=socket;this.host=host;this.port=port;
        }
    }
    private static final int HOST_CONTROLS_LIMIT = 64, HOST_MATCH_LIMIT = 2, HOST_EDGES_LIMIT = 32;
    private final Object telemetryLock = new Object();
    private volatile HostSession hostSession;
    // Identidade imutável do endpoint por conexão (não apenas uma vaga);
    // mensagens recebidas antes de uma reconexão não valem na nova sessão.
    private final ConcurrentHashMap<Integer, Peer> peers = new ConcurrentHashMap<>();
    private static final class DelaySample {
        final long atNs; final int ms;
        DelaySample(long atNs,int ms){this.atNs=atNs;this.ms=ms;}
    }
    private static final class Peer {
        final InetAddress addr; final int port;
        volatile long lastSeenNs=System.nanoTime();
        volatile DelaySample processing;
        Peer(InetAddress addr,int port){this.addr=addr;this.port=port;}
        boolean matches(DatagramPacket p){return addr.equals(p.getAddress())&&port==p.getPort();}
        synchronized void touch(long now){if(now-lastSeenNs>0)lastSeenNs=now;}
    }
    private static final class HostMessage {
        final String[] f; final long receivedNs; final InetAddress addr; final int port; final Peer peer;
        HostMessage(String[] f,long receivedNs,DatagramPacket p,Peer peer){
            this.f=f;this.receivedNs=receivedNs;addr=p.getAddress();port=p.getPort();this.peer=peer;
        }
        int slot(){return parseInt(f[2]);}
        long seq(){return f.length>10?parseLong(f[10]):-1;}
        int round(){return f.length>11?parseInt(f[11]):-1;}
        boolean edge(){return f[5].equals("1")||f[6].equals("1")||(f.length>8&&f[8].equals("1"))||(f.length>9&&f[9].equals("1"));}
        DatagramPacket packet(){return new DatagramPacket(new byte[0],0,addr,port);}
    }
    private static final class InputBatch {
        HostMessage latest;
        long directionSince;
        final ArrayDeque<HostMessage> edges=new ArrayDeque<>();
        boolean sameMatch(HostMessage m){
            return latest.peer==m.peer&&latest.f[7].equals(m.f[7])&&latest.round()==m.round();
        }
        void add(HostMessage m){
            // Heartbeats idênticos não mascaram há quanto tempo a direção
            // efetivamente espera para ser aplicada.
            if(latest==null || m.seq()>latest.seq() || (m.seq()<0&&latest.seq()<0)){
                boolean same=latest!=null&&latest.f[3].equals(m.f[3])&&latest.f[4].equals(m.f[4]);
                if(!same)directionSince=m.receivedNs;
                latest=m;
            }
            if(m.edge()){
                for(HostMessage e:edges)if(m.seq()>=0&&e.seq()==m.seq())return;
                if(edges.size()>=HOST_EDGES_LIMIT)edges.removeFirst();
                edges.addLast(m);
            }
        }
    }
    private static final class HostSession {
        final DatagramSocket socket;
        final ArrayDeque<HostMessage> controls=new ArrayDeque<>();
        final List<InputBatch>[] inputs;
        @SuppressWarnings("unchecked") HostSession(DatagramSocket socket){
            this.socket=socket;inputs=(List<InputBatch>[])new List<?>[Game.MAX_PLAYERS];
            for(int i=0;i<inputs.length;i++)inputs[i]=new ArrayList<>(HOST_MATCH_LIMIT);
        }
        boolean hasInput(){for(List<InputBatch> list:inputs)if(!list.isEmpty())return true;return false;}
    }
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
    private long txInputSeq = 0;
    // Joystick: somente a sequência mais recente prevalece. Bits de ações
    // descartadas por reordenação ainda podem chegar uma vez, sem rebobinar o
    // direcional. Janela curta evita ativar poderes muito atrasados.
    private final long[] lastInputSeq = new long[Game.MAX_PLAYERS];
    private final int[] inputWindow = new int[Game.MAX_PLAYERS];
    private static final long FRESH_NS = 5_000_000_000L;
    private boolean pingPending, haveRtt, haveState, haveProcessing;
    private long pingSentNs, rttAtNs, stateAtNs, processingAtNs;
    private int lastRtt = -1, lastProcessing = -1;
    private final int[] guestRtt = new int[Game.MAX_PLAYERS];
    private final long[] guestRttAt = new long[Game.MAX_PLAYERS];
    // LOBBY pode antecipar o ID/fase do STATE; comparamos só snapshots.
    private String lastStateMatch = "";
    private int lastStateRound = -1;

    public Net(Game game, Listener listener, Object lock, Score score) {
        this.game = game; this.listener = listener; this.lock = lock; this.score = score;
        resetMeasurements();
    }

    public void setMyDeviceId(String id) { myDeviceId = id == null ? "" : id; }

    private void resetSlotMeasures(int slot) {
        lastInputSeq[slot] = -1;
        inputWindow[slot] = 0;
        synchronized(telemetryLock){
            guestRtt[slot] = -1;
            guestRttAt[slot] = 0;
        }
    }

    private void resetMeasurements() {
        for (int i = 0; i < Game.MAX_PLAYERS; i++) resetSlotMeasures(i);
        pingPending = haveRtt = haveState = haveProcessing = false;
        lastRtt = lastProcessing = -1; lastStateRound = -1; lastStateMatch = "";
        txInputSeq = 0;
    }

    private static boolean fresh(long now, long then) {
        long elapsed = now - then;
        return elapsed >= 0 && elapsed <= FRESH_NS;
    }

    /** RTT real do convidado; no host, o maior RTT humano recente. */
    public int latencyMs() {
        synchronized (lock) {
            long now = System.nanoTime();
            if (!isHost) return haveRtt && fresh(now, rttAtNs) ? lastRtt : -1;
            synchronized(telemetryLock) {
                boolean connectedGuest = false;
                int max = -1;
                for (int i = 1; i < Game.MAX_PLAYERS; i++) {
                    Game.Player p = game.players[i];
                    if (p == null || p.ai || !p.connected || !peers.containsKey(i)) continue;
                    connectedGuest = true;
                    if (guestRtt[i] >= 0 && fresh(now, guestRttAt[i]))
                        max = Math.max(max, guestRtt[i]);
                }
                return connectedGuest ? max : 0;
            }
        }
    }

    /** Espera medida no host entre receber um comando e aplicá-lo. Não
     *  mistura latência do Wi-Fi nem tempo de ida/volta do pacote. */
    public int processingDelayMs() {
        synchronized(lock){
            long now=System.nanoTime();
            if(!isHost) return haveProcessing&&fresh(now,processingAtNs)?lastProcessing:-1;
            int max=-1;
            for(int i=1;i<Game.MAX_PLAYERS;i++){
                Peer peer=peers.get(i);Game.Player p=game.players[i];
                if(peer==null||p==null||p.ai||!p.connected)continue;
                DelaySample sample=peer.processing;
                if(sample!=null&&fresh(now,sample.atNs))max=Math.max(max,sample.ms);
            }
            return max;
        }
    }

    /** Idade do último snapshot aceito; -1 sem snapshot recente. */
    public int stateAgeMs() {
        synchronized (lock) {
            long now = System.nanoTime();
            return haveState && fresh(now, stateAtNs) ? (int)((now - stateAtNs)/1_000_000L) : -1;
        }
    }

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
        send(s,msg.getBytes(StandardCharsets.UTF_8),addr,port);
    }
    private void send(DatagramSocket s, byte[] data, InetAddress addr, int port) {
        try {
            s.send(new DatagramPacket(data, data.length, addr, port));
        } catch (Exception ignored) {}
    }

    // Solicitação de baixa latência ao SO; não depende dela nem presume
    // prioridade no AP/roteador.
    private static void requestLowDelay(DatagramSocket s){
        try{s.setTrafficClass(0x10);}catch(Exception ignored){}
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
        requestLowDelay(socket);
        isHost = true; running = true; mySlot = 0;
        HostSession session=new HostSession(socket);hostSession=session;
        rxThread = new Thread(()->hostLoop(session), "smash-host-rx");
        rxThread.setDaemon(true); rxThread.start();
        Thread dispatcher=new Thread(()->hostDispatch(session),"smash-host-input");
        dispatcher.setDaemon(true);dispatcher.start();
        discoveryThread = new Thread(()->discoveryResponder(session), "smash-discovery");
        discoveryThread.setDaemon(true); discoveryThread.start();
        return true;
    }

    private void discoveryResponder(HostSession session) {
        DatagramSocket ds = null;
        try {
            ds = new DatagramSocket(DISCOVERY_PORT);
            ds.setBroadcast(true); ds.setSoTimeout(500);
            byte[] buf = new byte[1024];
            while (currentHost(session)) {
                DatagramPacket p = new DatagramPacket(buf, buf.length);
                try { ds.receive(p); } catch (Exception e) { continue; }
                String msg = new String(p.getData(), 0, p.getLength(), StandardCharsets.UTF_8);
                String[] f = msg.split("\\|", -1);
                if (f.length >= 2 && f[0].equals(MAGIC) && f[1].equals("DISCOVER")) {
                    String reply;
                    synchronized (lock) {
                        if(!currentHost(session))return;
                        String hostName = game.players[0] != null ? game.players[0].name : "Host";
                        reply = MAGIC + "|ROOM|" + Game.VERSION + "|" + hostName + "|"
                            + game.playerCount() + "|" + Game.MAX_PLAYERS + "|" + session.socket.getLocalPort()
                            + "|" + (game.phase == Game.PH_LOBBY ? "lobby" : "jogando");
                    }
                    send(ds, reply, p.getAddress(), p.getPort());
                }
            }
        } catch (Exception ignored) {
        } finally { if (ds != null) ds.close(); }
    }

    private boolean currentHost(HostSession session){
        return hostSession==session&&running&&isHost&&!session.socket.isClosed();
    }
    private void touchPeer(int slot,long receivedNs){
        Peer peer=peers.get(slot);
        if(peer!=null)peer.touch(receivedNs);
    }

    /** Recebe continuamente mesmo quando o host pinta um quadro demorado;
     *  PING só mede ida/volta do enlace e INPUT nunca forma backlog de direção. */
    private void hostLoop(HostSession session){
        byte[] buf=new byte[8192];
        while(currentHost(session)){
            DatagramPacket p=new DatagramPacket(buf,buf.length);
            try{session.socket.receive(p);}catch(Exception e){if(!currentHost(session))return;continue;}
            long now=System.nanoTime();
            String[] f=new String(p.getData(),0,p.getLength(),StandardCharsets.UTF_8).split("\\|",-1);
            if(f.length<3||!MAGIC.equals(f[0]))continue;
            try{
                String kind=f[1];int slot=kind.equals("JOIN")?-1:parseInt(f[2]);
                Peer peer=slot>=1&&slot<Game.MAX_PLAYERS?peers.get(slot):null;
                if(!kind.equals("JOIN")&&(peer==null||!peer.matches(p)))continue;
                if(peer!=null)peer.touch(now);
                if(kind.equals("PING")&&f.length>=6){
                    // Leitura/eco sem a trava da cena. O atraso medido de
                    // aplicação do INPUT, se existente, segue no PONG.
                    if(!currentHost(session)||peers.get(slot)!=peer)continue;
                    echoPing(session.socket,p,slot,peer,f,now);
                    if(!f[5].equals("1"))continue; // recuperação é a única tarefa de jogo
                }
                HostMessage m=new HostMessage(f,now,p,peer);
                synchronized(session.controls){
                    if(!currentHost(session))return;
                    if(kind.equals("INPUT")&&f.length>=8){
                        List<InputBatch> list=session.inputs[slot];
                        InputBatch batch=null;
                        for(InputBatch candidate:list)if(candidate.sameMatch(m)){batch=candidate;break;}
                        if(batch==null){
                            if(list.size()>=HOST_MATCH_LIMIT)list.remove(0);
                            batch=new InputBatch();list.add(batch);
                        }
                        batch.add(m);
                    }else{
                        if(!(kind.equals("JOIN")||kind.equals("SET")||kind.equals("IN")
                          ||kind.equals("LEAVE")||kind.equals("PING")||kind.equals("SCORE")))continue;
                        // Pings de recuperação/joins repetidos são idempotentes;
                        // não ocupam toda a fila durante um bloqueio de render.
                        if(kind.equals("PING")||kind.equals("JOIN")){
                            HostMessage duplicate=null;
                            for(HostMessage old:session.controls)
                                if(old.f[1].equals(kind)&&old.addr.equals(m.addr)&&old.port==m.port){duplicate=old;break;}
                            if(duplicate!=null)session.controls.remove(duplicate);
                        }
                        if(session.controls.size()>=HOST_CONTROLS_LIMIT){
                            HostMessage victim=null;
                            for(HostMessage old:session.controls)
                                if(!old.f[1].equals("JOIN")&&!old.f[1].equals("LEAVE")){victim=old;break;}
                            if(victim==null)victim=session.controls.peekFirst();
                            session.controls.remove(victim);
                        }
                        session.controls.addLast(m);
                    }
                    session.controls.notifyAll();
                }
            }catch(Exception ignored){}
        }
    }

    private void echoPing(DatagramSocket sock,DatagramPacket p,int slot,Peer peer,String[] f,long now){
        long stamp;
        try{stamp=Long.parseLong(f[3]);}catch(NumberFormatException bad){return;}
        synchronized(telemetryLock){
            if(peers.get(slot)!=peer)return;
            int report=parseInt(f[4]);
            guestRtt[slot]=report>=0&&report<=5000?report:-1;
            guestRttAt[slot]=now;
        }
        DelaySample sample=peer.processing;
        int delay=sample!=null&&fresh(now,sample.atNs)?sample.ms:-1;
        send(sock,MAGIC+"|PONG|"+stamp+"|"+delay,p.getAddress(),p.getPort());
    }

    private void hostDispatch(HostSession session){
        while(currentHost(session)){
            synchronized(session.controls){
                if(currentHost(session)&&session.controls.isEmpty()&&!session.hasInput())
                    try{session.controls.wait(500);}catch(InterruptedException e){return;}
            }
            synchronized(lock){
                if(!currentHost(session))return;
                HostMessage control;
                List<InputBatch> work=new ArrayList<>(Game.MAX_PLAYERS);
                synchronized(session.controls){
                    // JOIN/LEAVE em ordem: respeita a identidade da conexão.
                    control=session.controls.pollFirst();
                    for(List<InputBatch> list:session.inputs){
                        for(InputBatch batch:list){
                            boolean leaving=false;
                            for(HostMessage queued:session.controls)
                                if(queued.peer==batch.latest.peer&&queued.f[1].equals("LEAVE")){leaving=true;break;}
                            if(!leaving)work.add(batch);
                        }
                        list.clear();
                    }
                }
                if(control!=null&&(control.f[1].equals("JOIN")||control.f[1].equals("LEAVE"))){
                    dispatchControl(control);
                    control=null;
                }
                // Prioriza comandos atuais dos pilotos antes de SCORE etc.
                for(InputBatch batch:work)try{applyBatch(batch);}catch(Exception ignored){}
                if(control!=null)dispatchControl(control);
                checkClientTimeouts();
            }
        }
    }

    private void dispatchControl(HostMessage m){
        try{
            if(m.peer!=null&&peers.get(m.slot())!=m.peer)return;
            handleHostMessage(m.f,m.packet(),m.receivedNs,true);
        }catch(Exception ignored){}
    }

    private void applyBatch(InputBatch batch){
        HostMessage m=batch.latest;int slot=m.slot();
        if(peers.get(slot)!=m.peer)return;
        if(game.phase==Game.PH_LOBBY){sendLobbyTo(slot);return;}
        if(game.matchId.isEmpty()||!m.f[7].equals(game.matchId)
          ||(m.round()>=0&&m.round()!=game.round))return;
        enteredSlots.add(slot);
        long oldest=Long.MAX_VALUE;
        boolean applied=applyInput(slot,m.f);
        if(applied)oldest=batch.directionSince;
        // Depois de aplicar a direção mais nova, a janela de sequências
        // preserva cada ação única recente sem rebobinar o direcional.
        for(HostMessage edge:batch.edges){
            if(edge==m)continue;
            if(applyInput(slot,edge.f)){
                oldest=Math.min(oldest,edge.receivedNs);applied=true;
            }
        }
        if(applied){
            long now=System.nanoTime(),elapsed=Math.max(0,now-oldest);
            int ms=(int)Math.min(9999,(elapsed+500_000L)/1_000_000L);
            DelaySample previous=m.peer.processing;
            // Conserva o pico por 1,5 s: um heartbeat rápido logo depois
            // não esconde uma fila longa antes do próximo PING.
            if(previous==null||now-previous.atNs>1_500_000_000L||ms>=previous.ms)
                m.peer.processing=new DelaySample(now,ms);
        }
    }

    /** Trata uma mensagem de cliente. Chamado sob a trava de estado;
     *  separado do loop de socket para testar o protocolo headless. */
    void handleHostMessage(String[] f, DatagramPacket p) {
        handleHostMessage(f,p,System.nanoTime(),false);
    }
    private void handleHostMessage(String[] f,DatagramPacket p,long receivedNs,boolean fastPing) {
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
                            touchPeer(slot,receivedNs);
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
                            touchPeer(slot,receivedNs);
                            // INPUT só é enviado da tela da arena e carrega o
                            // ID da partida: é o ACK de "entrei na partida"
                            if (f.length > 7 && game.phase != Game.PH_LOBBY
                                    && !game.matchId.isEmpty() && f[7].equals(game.matchId)) {
                                enteredSlots.add(slot);
                                applyInput(slot,f);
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
                            touchPeer(slot,receivedNs);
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
                            touchPeer(slot,receivedNs);
                            // Na rede real o receptor já ecoou imediatamente.
                            // Fixtures diretas preservam o mesmo comportamento.
                            if(!fastPing&&f.length>=6)echoPing(socket,p,slot,peers.get(slot),f,receivedNs);
                            // Só se o cliente estiver tentando recuperar o
                            // lobby; ping na arena não dispara outro snapshot.
                            boolean recoverLobby = f.length < 6 || f[5].equals("1");
                            if (recoverLobby && game.phase != Game.PH_LOBBY) {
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
                            touchPeer(slot,receivedNs);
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

    private boolean applyInput(int slot, String[] f) {
        Game.Robot r = game.robots[slot];
        if (r == null || (f.length>11&&parseInt(f[11])!=game.round)) return false;
        long seq = f.length > 10 ? parseLong(f[10]) : -1;
        boolean newer = true;
        if (seq >= 0) {
            long last = lastInputSeq[slot];
            if (last < 0 || seq > last) {
                long step = last < 0 ? 32 : seq-last;
                inputWindow[slot] = (step >= 32 ? 0 : inputWindow[slot] << (int)step) | 1;
                lastInputSeq[slot] = seq;
            } else {
                long ago = last-seq;
                if (ago >= 32) return false;
                int mask = 1 << (int)ago;
                if ((inputWindow[slot] & mask) != 0) return false; // duplicado
                inputWindow[slot] |= mask;
                newer = false;
            }
        } else if (lastInputSeq[slot] >= 0 || f.length > 10) {
            // Não permita que um pacote sem sequência desfaça estado novo.
            // Fixtures/formatos antigos são aceitos até receber uma sequência.
            return false;
        }
        game.setInput(slot,newer?Float.parseFloat(f[3]):r.jx,
            newer?Float.parseFloat(f[4]):r.jy,
            f[5].equals("1"),f[6].equals("1"),f.length>8&&f[8].equals("1"),
            f.length>9&&f[9].equals("1"));
        return true;
    }

    private boolean validClient(int slot, DatagramPacket p) {
        Peer peer=peers.get(slot);
        return peer!=null&&peer.matches(p);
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
                if (!validClient(s, p)) {
                    peers.remove(s);lastSetSeq.remove(s);resetSlotMeasures(s);
                    peers.put(s,new Peer(p.getAddress(),p.getPort()));
                }
                clientAddr.put(s, p.getAddress());
                clientPort.put(s, p.getPort());
                touchPeer(s,System.nanoTime());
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
        resetSlotMeasures(pl.slot);
        clientAddr.put(pl.slot, p.getAddress());
        clientPort.put(pl.slot, p.getPort());
        peers.put(pl.slot,new Peer(p.getAddress(),p.getPort()));
        send(socket, MAGIC + "|ACCEPT|" + pl.slot + "|" + Game.VERSION, p.getAddress(), p.getPort());
        sendScoreTo(pl.slot); // tabela unificada chega junto com a entrada no lobby
        broadcastLobby();
        listener.onClientJoined(pl.slot);
        listener.onLobbyChanged();
    }

    private void removeClient(int slot) {
        peers.remove(slot); clientAddr.remove(slot); clientPort.remove(slot);
        enteredSlots.remove(slot);
        lastSetSeq.remove(slot);
        resetSlotMeasures(slot);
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
        long now=System.nanoTime();
        for(int slot=1;slot<Game.MAX_PLAYERS;slot++){
            Peer peer=peers.get(slot);
            if(peer!=null&&now-peer.lastSeenNs>7_000_000_000L)removeClient(slot);
        }
    }

    /** Começa a esperar a confirmação de entrada dos clientes nesta
     *  partida (chamado pelo host ao iniciar/revanche). */
    public void beginMatchWait() {
        synchronized (lock) {
            enteredSlots.clear();
            // Novo matchId invalida os pacotes antigos e abre outra janela.
            for (int i=1; i<Game.MAX_PLAYERS; i++) {
                lastInputSeq[i] = -1; inputWindow[i] = 0;
            }
        }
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
        StringBuilder sb = new StringBuilder(400).append(MAGIC).append("|LOBBY|").append(game.phase)
            .append("|").append(++txSeq)
            .append("|").append(game.matchId == null ? "" : game.matchId)
            .append(",");
        appendFixed(sb,game.phaseTimer,2)
            .append(",").append(game.obstaclesEnabled ? 1 : 0)
            .append(",").append(game.powerupsEnabled ? 1 : 0).append(",").append(game.fillBots ? 1 : 0)
            .append(",").append(game.comboEnabled ? 1 : 0).append(",").append(game.bestOf);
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
        byte[] msg = lobbyMessage().getBytes(StandardCharsets.UTF_8);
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
        StringBuilder sb = new StringBuilder(1500).append(MAGIC).append("|STATE|")
            .append(game.phase).append("|").append(game.round).append("|");
        appendFixed(sb,game.phaseTimer,2).append("|")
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
            sb.append(i).append(",").append(r.type).append(",");
            appendFixed(sb,r.x,1).append(",");
            appendFixed(sb,r.y,1).append(",");
            appendFixed(sb,r.angle,3).append(",");
            appendFixed(sb,r.hp,1).append(",");
            appendFixed(sb,r.maxHp,1).append(",").append(r.alive ? 1 : 0).append(",");
            appendFixed(sb,r.cd1,1).append(",");
            appendFixed(sb,r.cd2,1).append(",")
              .append(r.shieldTime > 0 ? 1 : 0).append(",").append(r.stunTime > 0 ? 1 : 0).append(",")
              .append(r.sawTime > 0 ? 1 : 0).append(",").append(Math.round(r.hammerAge*1000)).append(",");
            appendFixed(sb,r.pickupShield,1).append(",").append(Math.round(r.pickupShieldTime*1000)).append(",");
            appendFixed(sb,r.cd3,1).append(",");
            appendFixed(sb,r.cd4,1).append(",");
            appendFixed(sb,r.vx,1).append(",");
            appendFixed(sb,r.vy,1).append(",").append(Math.round(r.slowTime*1000));
        }
        sb.append("|");
        first = true;
        for (Game.Projectile p : game.projectiles) {
            if (!first) sb.append(";");
            first = false;
            appendFixed(sb,p.x,1).append(",");
            appendFixed(sb,p.y,1).append(",");
            appendFixed(sb,p.angle,3).append(",").append(p.owner);
        }
        sb.append("|");
        first = true;
        for (Game.Mine m : game.mines) {
            if (!first) sb.append(";");
            first = false;
            appendFixed(sb,m.x,1).append(",");
            appendFixed(sb,m.y,1).append(",").append(m.owner).append(",").append(m.armTime > 0 ? 0 : 1);
        }
        sb.append("|");
        first = true;
        for (Game.Event e : game.events) {
            if (!first) sb.append(";");
            first = false;
            sb.append(e.code).append(",");
            appendFixed(sb,e.x,1).append(",");
            appendFixed(sb,e.y,1).append(",");
            appendFixed(sb,e.amount,1).append(",").append(e.slot);
        }
        sb.append("|").append(game.matchId == null ? "" : game.matchId);
        sb.append("|").append(++txSeq).append("|").append(game.obstaclesEnabled ? 1 : 0);
        for (Game.Obstacle o : game.obstacles)
            sb.append(";").append(o.type).append(",").append((int)o.x).append(",").append((int)o.y)
              .append(",").append(Math.round(o.timer * 1000));
        sb.append("|").append(game.startedReady ? 1 : 0);
        sb.append("|").append(game.powerupsEnabled ? 1 : 0).append(",").append(game.fillBots ? 1 : 0)
            .append(",").append(game.rankedMatch ? 1 : 0).append(",").append(game.comboEnabled ? 1 : 0).append(",").append(game.bestOf);
        sb.append("|");
        first = true;
        for (Game.Powerup item : game.powerups) {
            if (!first) sb.append(";");
            first = false;
            sb.append(item.type).append(",");
            appendFixed(sb,item.x,1).append(",");
            appendFixed(sb,item.y,1).append(",").append(Math.round(item.life*1000));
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
        return sb.toString();
    }

    public void broadcastState() {
      synchronized (lock) {
        if (!isHost || socket == null) return;
        byte[] msg = stateMessage().getBytes(StandardCharsets.UTF_8);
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

    /** Decimal fixo sem Formatter, boxing ou strings temporárias por número.
     *  Zeros decimais finais são omitidos (o parser já aceita inteiros):
     *  menos bytes por snapshot, inclusive em quatro jogadores. */
    static StringBuilder appendFixed(StringBuilder out, float value, int digits) {
        int scale = digits == 3 ? 1000 : digits == 2 ? 100 : 10;
        // Valores de jogo têm magnitude pequena; fallback evita overflow.
        if (!Float.isFinite(value) || Math.abs(value) > 1.e12f) return out.append(value);
        long n = Math.round(Math.abs((double)value)*scale);
        if (value < 0 && n != 0) out.append('-');
        out.append(n/scale);
        long fractional = n%scale;
        if (fractional == 0) return out;
        out.append('.');
        for (int divisor = scale/10; divisor > 0; divisor /= 10) {
            out.append((int)(fractional/divisor));
            fractional %= divisor;
            if (fractional == 0) break;
        }
        return out;
    }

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
        requestLowDelay(socket);
        isHost = false; running = true; mySlot = -1;
        ClientSession session=new ClientSession(socket,hostAddr,hostPort);
        clientSession=session;
        rxThread = new Thread(()->clientLoop(session), "smash-client-rx");
        rxThread.setDaemon(true); rxThread.start();
        Thread dispatcher = new Thread(()->clientDispatch(session), "smash-client-state");
        dispatcher.setDaemon(true); dispatcher.start();
        // tenta entrar algumas vezes (UDP pode perder pacote)
        Thread joiner = new Thread(() -> {
            for (int i = 0; i < 8 && currentSession(session) && mySlot < 0; i++) {
                send(session.socket, MAGIC + "|JOIN|" + Game.VERSION + "|" + Game.sanitize(name) + "|" + type
                    + "|" + myDeviceId, session.host, session.port);
                try { Thread.sleep(600); } catch (InterruptedException ignored) {}
            }
            synchronized(lock) {
                if (currentSession(session) && mySlot < 0)
                    listener.onJoinRejected("Sem resposta do host. Confira se estão na mesma rede Wi-Fi.");
            }
        }, "smash-join");
        joiner.setDaemon(true); joiner.start();
        return true;
    }

    private boolean currentSession(ClientSession session) {
        return clientSession==session && running && !isHost && !session.socket.isClosed();
    }

    /** Leitura contínua, mesmo quando um quadro de renderização está lento.
     *  Não toca Game, Score ou listeners e nunca tenta adquirir stateLock.
     *  Em sobrecarga só guardamos os quatro snapshots mais recentes. */
    private void clientLoop(ClientSession session) {
        byte[] buf=new byte[8192];
        while (currentSession(session)) {
            DatagramPacket p=new DatagramPacket(buf,buf.length);
            try { session.socket.receive(p); }
            catch(Exception e){
                if (!currentSession(session)) return;
                long now=System.nanoTime();
                if (mySlot>=0 && now-session.lastReceivedNs>7_000_000_000L) {
                    // O callback deve continuar sob a trava de estado.
                    enqueue(session,new Received(new String[]{MAGIC,"HOST_LOST"},now));
                    return;
                }
                continue;
            }
            long receivedNs=System.nanoTime();
            if (!p.getAddress().equals(session.host) || p.getPort()!=session.port) continue;
            String msg=new String(p.getData(),0,p.getLength(),StandardCharsets.UTF_8);
            String[] f=msg.split("\\|",-1);
            if (f.length<2 || !f[0].equals(MAGIC)) continue;
            switch(f[1]){
                case "ACCEPT":case "SCORE":case "REJECT":case "PONG":case "LOBBY":case "STATE":
                    session.lastReceivedNs=receivedNs;
                    enqueue(session,new Received(f,receivedNs));
                    break;
                default:break;
            }
        }
    }

    private void enqueue(ClientSession session,Received msg) {
        synchronized(session.inbox) {
            if (!currentSession(session)) return;
            if (msg.kind().equals("STATE")) {
                int states=0;Received oldest=null;
                for(Received existing:session.inbox) if(existing.kind().equals("STATE")){
                    states++;
                    if(oldest==null || existing.stateSeq()<oldest.stateSeq()) oldest=existing;
                }
                if(states>=CLIENT_STATE_LIMIT){
                    // Se o UDP reordenou um pacote ainda mais antigo, nem entre
                    // com ele na fila. Só eventos visuais desse snapshot se perdem.
                    if(msg.stateSeq()<=oldest.stateSeq())return;
                    session.inbox.remove(oldest);
                }
            }
            if(session.inbox.size()>=CLIENT_INBOX_LIMIT){
                // Protege ACCEPT/REJECT, timeout e ao menos um STATE. SCORE e
                // LOBBY são retransmitidos periodicamente, PONG a cada ping.
                Received victim=null;
                int states=0;
                for(Received existing:session.inbox) if(existing.kind().equals("STATE"))states++;
                if(states>1)for(Received existing:session.inbox)if(existing.kind().equals("STATE")){victim=existing;break;}
                if(victim==null)for(Received existing:session.inbox){
                    String kind=existing.kind();
                    if(kind.equals("SCORE")||kind.equals("LOBBY")||kind.equals("PONG")){victim=existing;break;}
                }
                if(victim==null){
                    // Patológico (mais de 64 mensagens de controle repetidas):
                    // não cresça indefinidamente nem remova o snapshot único.
                    for(Received existing:session.inbox) if(!existing.kind().equals("STATE")){victim=existing;break;}
                }
                if(victim!=null)session.inbox.remove(victim);
                else return;
            }
            session.inbox.addLast(msg);
            session.inbox.notifyAll();
        }
    }

    private void clientDispatch(ClientSession session) {
        while(currentSession(session)) {
            // Espera sem adquirir lock de estado. Ao consegui-lo, RETIRA o
            // pacote então (nunca segura um snapshot velho enquanto espera).
            synchronized(session.inbox){
                while(currentSession(session)&&session.inbox.isEmpty()){
                    try{session.inbox.wait();}catch(InterruptedException e){return;}
                }
            }
            synchronized(lock){
                if(!currentSession(session))return;
                Received msg;
                synchronized(session.inbox){msg=session.inbox.pollFirst();}
                if(msg==null)continue;
                try{
                    if(msg.kind().equals("HOST_LOST")){
                        running=false;listener.onHostLost();return;
                    }
                    handleClientMessage(msg.fields,msg.receivedNs);
                }catch(Exception ignored){}
            }
        }
    }

    /** Trata uma mensagem do host. Chamado sob a trava de estado;
     *  separado do loop de socket para testar o protocolo headless. */
    void handleClientMessage(String[] f) {
        handleClientMessage(f,System.nanoTime());
    }
    private void handleClientMessage(String[] f,long receivedNs) {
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
                    case "PONG":
                        if (f.length > 2 && pingPending && parseLong(f[2]) == pingSentNs) {
                            long elapsed = receivedNs - pingSentNs;
                            pingPending = false;
                            if (elapsed >= 0 && elapsed <= FRESH_NS) {
                                lastRtt = (int)((elapsed + 500_000L)/1_000_000L);
                                rttAtNs = receivedNs; haveRtt = true;
                                int delay=f.length>3?parseInt(f[3]):-1;
                                haveProcessing=delay>=0&&delay<=9999;
                                lastProcessing=haveProcessing?delay:-1;processingAtNs=receivedNs;
                            }
                        }
                        break;
                    case "LOBBY": if (parseLobby(f)) listener.onLobbyChanged(); break;
                    case "STATE": if (parseState(f,receivedNs)) listener.onStateChanged(); break;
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
        // LOBBY|phase|seq|matchId,timer,obstaculos,powerups,bots,combo;slot,nome,tipo,pronto,ia,vitorias,conectado,idCelular,pontosTotal;...
        if (f.length < 5 || !acceptSeq(parseLong(f[3]))) return false;
        game.phase = parseInt(f[2]);
        String[] head = f[4].split(";", -1);
        if (head.length > 0) {
            String[] cab = head[0].split(",", -1);
            game.matchId = cab[0].trim();
            if (game.phase == Game.PH_LOBBY || !lastStateMatch.equals(game.matchId)) haveState = false;
            if (cab.length > 1) game.phaseTimer = parseFloat(cab[1]);
            game.obstaclesEnabled = cab.length > 2 && cab[2].equals("1");
            game.powerupsEnabled = cab.length > 3 && cab[3].equals("1");
            game.fillBots = cab.length > 4 && cab[4].equals("1");
            game.comboEnabled = cab.length > 5 && cab[5].equals("1");
            game.bestOf = cab.length>6?Game.normalizeBestOf(parseInt(cab[6])):3;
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

    private boolean parseState(String[] f,long receivedNs) {
        // STATE|phase|round|timer|roundWinner|champion|wins,|robots|projectiles|mines|events|matchId|seq|ativados;tipo,x,y,tempoMs|todosProntos
        if (f.length < 16 || !acceptSeq(parseLong(f[13]))) return false;
        game.phase = parseInt(f[2]);
        game.round = parseInt(f[3]);
        String incomingMatch = f[12].trim();
        boolean newRound = !incomingMatch.equals(lastStateMatch) || game.round != lastStateRound;
        game.phaseTimer = parseFloat(f[4]);
        game.roundWinner = parseInt(f[5]);
        game.champion = parseInt(f[6]);
        game.comboEnabled = false;
        game.bestOf=3;
        if (f.length > 16) {
            String[] options=f[16].split(",",-1);
            game.powerupsEnabled=options.length>0 && options[0].equals("1");
            game.fillBots=options.length>1 && options[1].equals("1");
            game.rankedMatch=options.length>2 && options[2].equals("1");
            game.comboEnabled=options.length>3 && options[3].equals("1");
            game.bestOf=options.length>4?Game.normalizeBestOf(parseInt(options[4])):3;
        }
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
                boolean snap = newRound || r == null;
                if (r == null) { r = new Game.Robot(); r.slot = slot; game.robots[slot] = r; }
                int type = Game.clampType(parseInt(c[1]));
                boolean alive = c[7].equals("1");
                snap |= r.alive != alive || r.type != type;
                r.type = type;
                r.x = parseFloat(c[2]); r.y = parseFloat(c[3]); r.angle = parseFloat(c[4]);
                r.hp = parseFloat(c[5]); r.maxHp = parseFloat(c[6]);
                r.alive = alive;
                r.cd1 = parseFloat(c[8]); r.cd2 = parseFloat(c[9]);
                r.shieldTime = c[10].equals("1") ? 1f : 0f;
                r.stunTime = c[11].equals("1") ? 1f : 0f;
                r.sawTime = c[12].equals("1") ? 1f : 0f;
                r.hammerAge = c.length > 13 ? parseInt(c[13])/1000f : -1f;
                r.pickupShield = c.length > 14 ? Math.max(0,parseFloat(c[14])) : 0f;
                r.pickupShieldTime = c.length > 15 ? Math.max(0,parseInt(c[15])/1000f) : 0f;
                float superCd = c.length > 16 ? Math.max(0,parseFloat(c[16])) : 0f;
                float comboCd=game.comboEnabled && c.length>17?Math.max(0,parseFloat(c[17])):0f;
                snap |= r.type==2 && (superCd>r.cd3+1 || comboCd>r.cd4+1);
                r.cd3=superCd;
                r.cd4=comboCd;
                r.vx = c.length > 18 ? finiteFloat(c[18]) : 0f;
                r.vy = c.length > 19 ? finiteFloat(c[19]) : 0f;
                r.slowTime=c.length>20?Math.min(Game.Powerup.SLOW_SECONDS,Math.max(0,parseInt(c[20])/1000f)):0f;
                if (!r.alive) { r.vx = r.vy = 0; }
                if (snap) { r.rx=r.x;r.ry=r.y;r.rangle=r.angle; r.resetVisualPrediction=true; }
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
                if (game.events.size() < 120 && (game.comboEnabled || parseInt(c[0]) != Game.EV_COMBO))
                    game.events.add(new Game.Event(parseInt(c[0]), parseFloat(c[1]), parseFloat(c[2]),
                        parseFloat(c[3]), parseInt(c[4])));
            }
        }
        game.matchId = incomingMatch;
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
        game.powerups.clear();
        if(game.powerupsEnabled && f.length>17 && !f[17].isEmpty()) {
            for(String item:f[17].split(";",-1)) {
                String[] fields=item.split(",",-1);
                if(fields.length!=4 || game.powerups.size()>=4) continue;
                int type=parseInt(fields[0]);
                float x=parseFloat(fields[1]), y=parseFloat(fields[2]), life=parseInt(fields[3])/1000f;
                if((type>=0 && type<Game.Powerup.TYPES) && Float.isFinite(x) && Float.isFinite(y)
                    && x>=Game.WALL && x<=Game.ARENA_W-Game.WALL && y>=Game.WALL && y<=Game.ARENA_H-Game.WALL && life>0)
                    game.powerups.add(new Game.Powerup(type,x,y,life));
            }
        }
        lastStateMatch = incomingMatch;
        lastStateRound = game.round;
        stateAtNs = receivedNs; haveState = true;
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
        for (String msg : scoreMessages(0)) {
            byte[] data = msg.getBytes(StandardCharsets.UTF_8);
            for (Integer slot : clientAddr.keySet())
                send(socket, data, clientAddr.get(slot), clientPort.get(slot));
        }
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
        sendInput(jx,jy,p1,p2,p3,false);
    }
    public void sendInput(float jx,float jy,boolean p1,boolean p2,boolean p3,boolean p4) {
        if (isHost || socket == null || mySlot < 0 || hostAddr == null) return;
        // o ID da partida no INPUT é o ACK de entrada: o host sabe que
        // este celular já está na arena desta partida (v1.5)
        StringBuilder sb=new StringBuilder(80).append(MAGIC).append("|INPUT|").append(mySlot).append("|");
        appendFixed(sb,jx,2).append("|");
        appendFixed(sb,jy,2).append("|").append(p1?1:0).append("|").append(p2?1:0)
            .append("|").append(game.matchId == null ? "" : game.matchId)
            .append("|").append(p3?1:0).append("|").append(p4&&game.comboEnabled?1:0)
            .append("|").append(++txInputSeq).append("|").append(game.round);
        send(socket,sb.toString(),hostAddr,hostPort);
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

    public void sendPing() { sendPing(true); }
    public void sendPing(boolean recoverLobby) {
        synchronized (lock) {
            if (isHost || socket == null || mySlot < 0 || hostAddr == null) return;
            long now=System.nanoTime();
            pingPending=true; pingSentNs=now;
            int report=haveRtt && fresh(now,rttAtNs) ? lastRtt : -1;
            send(socket,MAGIC+"|PING|"+mySlot+"|"+now+"|"+report+"|"+(recoverLobby?1:0),hostAddr,hostPort);
        }
    }

    public void stop() {
      synchronized(lock) {
        stopScan();
        if (!isHost && socket != null && mySlot >= 0 && hostAddr != null)
            send(socket, MAGIC + "|LEAVE|" + mySlot, hostAddr, hostPort);
        running = false;
        ClientSession old=clientSession;clientSession=null;
        HostSession oldHost=hostSession;hostSession=null;
        if (socket != null) { socket.close(); socket = null; }
        if(old!=null) synchronized(old.inbox){old.inbox.clear();old.inbox.notifyAll();}
        if(oldHost!=null) synchronized(oldHost.controls){
            oldHost.controls.clear();for(List<InputBatch> list:oldHost.inputs)list.clear();
            oldHost.controls.notifyAll();
        }
        peers.clear(); clientAddr.clear(); clientPort.clear();
        enteredSlots.clear(); lastSetSeq.clear(); rxSeq = -1;
        resetMeasurements();
        mySlot = -1; hostAddr = null;
      }
    }

    private static int parseInt(String s) { try { return Integer.parseInt(s.trim()); } catch (Exception e) { return 0; } }
    private static long parseLong(String s) { try { return Long.parseLong(s.trim()); } catch (Exception e) { return -1; } }
    private static float parseFloat(String s) { try { return Float.parseFloat(s.trim()); } catch (Exception e) { return 0f; } }
    private static float finiteFloat(String s) { float v=parseFloat(s); return Float.isFinite(v)?v:0f; }

    public List<Integer> clientSlots() {
        List<Integer> out = new ArrayList<>(clientAddr.keySet());
        Collections.sort(out);
        return out;
    }
}
