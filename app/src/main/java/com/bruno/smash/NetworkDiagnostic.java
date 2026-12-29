package com.bruno.smash;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.PortUnreachableException;
import java.net.SocketTimeoutException;
import java.nio.ByteBuffer;
import java.security.SecureRandom;
import java.util.Arrays;

/**
 * Diagnóstico UDP independente da partida: 30 sondas por segundo, cada uma
 * com tamanho semelhante a um STATE (704 bytes), janela de respostas
 * simultâneas e eco imediato. Todos os tempos usam o relógio monotônico do
 * próprio aparelho; nunca subtraímos relógios de dois dispositivos.
 */
public final class NetworkDiagnostic implements AutoCloseable {
    public static final int PORT = 47779;
    static final int PROBE_BYTES = 704;
    static final int TYPE_OFFSET = 5;
    static final byte REQUEST = 1, REPLY = 2;
    private static final int MAGIC = 0x534D4447; // SMDG
    private static final byte PROTOCOL = 1;
    private static final long NS = 1_000_000L;
    private static final long INTERVAL_NS = 1_000_000_000L / 30;
    private static final long TIMEOUT_NS = 2_000L * NS;
    private static final long PEER_TIMEOUT_NS = 5_000L * NS;
    private static final long SNAPSHOT_NS = 250L * NS;
    private static final int WINDOW = 900, OUTSTANDING = 128;

    /** RTT/jitter/p95 nos últimos 900 ecos (cerca de 30 s em rede saudável).
     * Perdas são cumulativas, contabilizadas somente após 2 s sem resposta.
     * No servidor, os números RTT/perdas são os últimos reportados pelo
     * cliente; hostReceived/hostEchoed/gap são medidos diretamente no servidor. */
    public static final class Snapshot {
        public final boolean running, host, connected;
        public final String peer, error;
        public final long sent, received, lost, elapsedMs, ageMs;
        public final double minMs, avgMs, p95Ms, maxMs, jitterMs, lossPercent;
        public final double rttMs, hostGapMs;
        public final long hostReceived, hostEchoed;
        Snapshot(boolean running, boolean host, boolean connected, String peer,
                 String error, long sent, long received, long lost,
                 long elapsedMs, long ageMs, double minMs, double avgMs,
                 double p95Ms, double maxMs, double jitterMs, double rttMs,
                 long hostReceived, long hostEchoed, double hostGapMs) {
            this.running = running; this.host = host; this.connected = connected;
            this.peer = peer; this.error = error; this.sent = sent;
            this.received = received; this.lost = lost;
            this.elapsedMs = elapsedMs; this.ageMs = ageMs;
            this.minMs = minMs; this.avgMs = avgMs; this.p95Ms = p95Ms;
            this.maxMs = maxMs; this.jitterMs = jitterMs; this.rttMs = rttMs;
            long total = received + lost;
            this.lossPercent = total == 0 ? -1 : (100.0 * lost / total);
            this.hostReceived = hostReceived; this.hostEchoed = hostEchoed;
            this.hostGapMs = hostGapMs;
        }
        Snapshot stopped(String message) {
            return new Snapshot(false, host, false, peer, message, sent, received,
                    lost, elapsedMs, ageMs, minMs, avgMs, p95Ms, maxMs,
                    jitterMs, rttMs, hostReceived, hostEchoed, hostGapMs);
        }
        static Snapshot empty(boolean running, boolean host, String peer) {
            return new Snapshot(running, host, false, peer, "", 0, 0, 0, 0,
                    -1, -1, -1, -1, -1, -1, -1, 0, 0, -1);
        }
    }

    private static final class Session {
        volatile DatagramSocket socket;
        final boolean host;
        final long startedNs = System.nanoTime();
        volatile boolean active = true;
        volatile Snapshot latest;

        Session(boolean host, String peer) {
            this.host = host;
            latest = Snapshot.empty(true, host, peer);
        }
        synchronized boolean attachSocket(DatagramSocket opened) {
            if (!active) { opened.close(); return false; }
            socket = opened;
            return true;
        }
        synchronized void publish(Snapshot value) {
            if (active) latest=value;
        }
        synchronized void finish(String error) {
            if (!active) return;
            active = false;
            if (socket != null) socket.close();
            latest = latest.stopped(error);
        }
    }

    // Permite verificar em testes que a criação e as operações do socket
    // nunca acontecem na thread chamadora (UI Android / EDT Windows).
    interface SocketFactory { DatagramSocket create() throws IOException; }
    private final SocketFactory socketFactory;
    public NetworkDiagnostic() { this(() -> new DatagramSocket(null)); }
    NetworkDiagnostic(SocketFactory socketFactory) { this.socketFactory=socketFactory; }

    private volatile Session current;
    private volatile Snapshot stopped = Snapshot.empty(false, false, "");

    public Snapshot snapshot() {
        Session session = current;
        return session == null ? stopped : session.latest;
    }

    public synchronized void startHost() throws IOException {
        close();
        launch(new Session(true, ""), null);
    }

    /** Endereço IPv4 literal, sem DNS, sem tráfego a servidores externos. */
    public synchronized void startClient(String ipv4) throws IOException {
        InetAddress address = parseLanAddress(ipv4);
        close();
        launch(new Session(false, address.getHostAddress()), address);
    }

    static String errorDetail(Throwable error) {
        String detail = error.getMessage();
        String type = error.getClass().getSimpleName();
        return detail == null || detail.trim().isEmpty() ? type : type + ": " + detail;
    }

    private void launch(Session session, InetAddress address) {
        Thread worker = new Thread(() -> {
            String error = "", step = "abrir socket UDP";
            try {
                if (!session.active) return;
                DatagramSocket socket=socketFactory.create();
                if (!session.attachSocket(socket)) return;
                step = "vincular porta UDP";
                socket.bind(new InetSocketAddress(session.host ? PORT : 0));
                step = "configurar socket";
                configure(socket, session.host ? 100 : 5);
                step = session.host ? "receber/enviar eco UDP" : "enviar/receber sonda UDP";
                // Nunca usar DatagramSocket.connect() na UI. O diagnóstico
                // usa o mesmo caminho UDP não conectado do jogo; cada pacote
                // é endereçado explicitamente e cada eco valida origem+nonce.
                if (session.active) {
                    if (session.host) hostLoop(session); else clientLoop(session, address);
                }
            } catch (IOException | RuntimeException e) {
                if (session.active) error = (session.host ? "Servidor" : "Cliente")
                        + " — " + step + ": " + errorDetail(e);
            } finally {
                session.finish(error);
            }
        }, session.host ? "smash-diag-host" : "smash-diag-client");
        worker.setDaemon(true);
        current = session;
        try {
            worker.start();
        } catch (RuntimeException e) {
            session.finish("Não foi possível iniciar a thread: " + errorDetail(e));
            throw e;
        }
    }

    @Override public synchronized void close() {
        Session session = current;
        if (session != null) {
            session.finish(session.latest.error); // fecha socket e desbloqueia receive
            stopped = session.latest.stopped(session.latest.error);
            current = null;
        }
    }

    public synchronized void reset() {
        close();
        stopped = Snapshot.empty(false, false, "");
    }

    private static void configure(DatagramSocket socket, int timeout) throws IOException {
        socket.setSoTimeout(timeout);
        // Igual ao tráfego do jogo: pedido de baixa demora, sem garantia do SO.
        try { socket.setTrafficClass(0x10); } catch (IOException | RuntimeException ignored) {}
    }

    private static boolean isLanAddress(InetAddress address) {
        if (!(address instanceof Inet4Address)) return false;
        if (address.isLoopbackAddress() || address.isLinkLocalAddress()
                || address.isSiteLocalAddress()) return true;
        byte[] b = address.getAddress(); // espaço compartilhado (CGNAT)
        return (b[0] & 255) == 100 && (b[1] & 255) >= 64 && (b[1] & 255) <= 127;
    }

    static InetAddress parseLanAddress(String value) throws IOException {
        String[] parts = value == null ? new String[0] : value.trim().split("\\.", -1);
        if (parts.length != 4) throw new IOException("Informe o IPv4 local do servidor.");
        byte[] bytes = new byte[4];
        for (int i = 0; i < bytes.length; i++) {
            if (parts[i].isEmpty() || parts[i].length() > 3) {
                throw new IOException("Endereço IPv4 inválido.");
            }
            int n = 0;
            for (int j = 0; j < parts[i].length(); j++) {
                char c = parts[i].charAt(j);
                if (c < '0' || c > '9') throw new IOException("Endereço IPv4 inválido.");
                n = 10 * n + c - '0';
            }
            if (n > 255) throw new IOException("Endereço IPv4 inválido.");
            bytes[i] = (byte)n;
        }
        InetAddress address = InetAddress.getByAddress(bytes);
        if (!isLanAddress(address) || (bytes[3] & 255) == 255
                || address.isMulticastAddress() || address.isAnyLocalAddress()) {
            throw new IOException("Informe um endereço unicast da rede local.");
        }
        return address;
    }

    private static boolean header(ByteBuffer b, byte type) {
        return b.getInt() == MAGIC && b.get() == PROTOCOL && b.get() == type
                && b.getShort() == 0;
    }

    private static long age(long now, long then) {
        return then == 0 ? -1 : Math.max(0, (now - then) / NS);
    }

    private static final class ClientStats {
        final long[] pendingSeq = new long[OUTSTANDING], pendingTime = new long[OUTSTANDING];
        final double[] samples = new double[WINDOW], sorted = new double[WINDOW];
        long sent, received, lost, lastRx;
        int sampleSize, sampleAt;
        double lastRtt = -1, min = -1, avg = -1, p95 = -1, max = -1, jitter = -1;

        long send(long now) {
            long seq = ++sent;
            int i = (int)(seq % OUTSTANDING);
            // Por segurança, se o SO ficar suspenso e sair da janela.
            if (pendingSeq[i] != 0) lost++;
            pendingSeq[i] = seq; pendingTime[i] = now;
            return seq;
        }

        void expire(long now) {
            for (int i = 0; i < OUTSTANDING; i++) {
                if (pendingSeq[i] != 0 && now - pendingTime[i] >= TIMEOUT_NS) {
                    pendingSeq[i] = 0; lost++;
                }
            }
        }

        void echo(long seq, long now) {
            if (seq <= 0 || seq > sent) return;
            int i = (int)(seq % OUTSTANDING);
            if (pendingSeq[i] != seq) return; // duplicado, velho ou falso
            long dt = now - pendingTime[i];
            pendingSeq[i] = 0;
            if (dt < 0 || dt >= TIMEOUT_NS) { lost++; return; }
            double ms = dt / (double)NS;
            lastRx = now; lastRtt = ms; received++;
            samples[sampleAt] = ms;
            sampleAt = (sampleAt + 1) % WINDOW;
            if (sampleSize < WINDOW) sampleSize++;
        }

        void summarize() {
            if (sampleSize == 0) return;
            double sum = 0, delta = 0, prev = 0;
            int first = (sampleAt + WINDOW - sampleSize) % WINDOW;
            for (int j = 0; j < sampleSize; j++) {
                double value = samples[(first + j) % WINDOW];
                sorted[j] = value; sum += value;
                if (j > 0) delta += Math.abs(value - prev);
                prev = value;
            }
            Arrays.sort(sorted, 0, sampleSize);
            min = sorted[0]; max = sorted[sampleSize - 1];
            p95 = sorted[(int)Math.ceil(sampleSize * .95) - 1];
            avg = sum / sampleSize;
            jitter = sampleSize > 1 ? delta / (sampleSize - 1) : -1;
        }

        Snapshot snapshot(Session session, long now, String peer) {
            summarize();
            long age = age(now, lastRx);
            return new Snapshot(true, false, age >= 0 && age < 1500, peer, "",
                    sent, received, lost, age(now, session.startedNs), age,
                    min, avg, p95, max, jitter, lastRtt, 0, 0, -1);
        }

        void payload(ByteBuffer b) {
            b.putLong(sent - 1).putLong(received).putLong(lost)
                    .putDouble(min).putDouble(avg).putDouble(p95).putDouble(max)
                    .putDouble(jitter).putDouble(lastRtt);
        }
    }

    private static void clientLoop(Session session, InetAddress host) throws IOException {
        DatagramSocket socket = session.socket;
        long nonce = new SecureRandom().nextLong();
        ClientStats stats = new ClientStats();
        byte[] tx = new byte[PROBE_BYTES], rx = new byte[PROBE_BYTES + 1];
        ByteBuffer out = ByteBuffer.wrap(tx), in = ByteBuffer.wrap(rx);
        DatagramPacket send = new DatagramPacket(tx, tx.length, host, PORT);
        DatagramPacket packet = new DatagramPacket(rx, rx.length);
        long next = System.nanoTime(), nextSnapshot = next;
        String peer = host.getHostAddress();
        while (session.active) {
            long now = System.nanoTime();
            stats.expire(now);
            if (now >= nextSnapshot) {
                session.publish(stats.snapshot(session, now, peer));
                nextSnapshot = now + SNAPSHOT_NS;
            }
            if (now >= next) {
                long seq = stats.send(now);
                out.clear();
                out.putInt(MAGIC).put(PROTOCOL).put(REQUEST).putShort((short)0)
                        .putLong(nonce).putLong(seq);
                stats.payload(out);
                try { socket.send(send); } catch (PortUnreachableException ignored) {
                    // Host não iniciado ou reiniciado; a sonda expira normalmente.
                }
                next += INTERVAL_NS;
                if (next <= now) next = now + INTERVAL_NS; // não gerar rajada após pausa
            }
            packet.setLength(rx.length);
            try {
                socket.receive(packet);
                long receivedNs = System.nanoTime();
                if (packet.getLength() != PROBE_BYTES || !host.equals(packet.getAddress())
                        || packet.getPort() != PORT) continue;
                in.clear();
                if (!header(in, REPLY) || in.getLong() != nonce) continue;
                stats.echo(in.getLong(), receivedNs);
            } catch (SocketTimeoutException | PortUnreachableException ignored) {}
        }
    }

    private static final class HostStats {
        InetAddress peer;
        int port;
        long nonce, lastSeq, lastRx, received, echoed, reportedSent, reportedRx, reportedLost;
        long rateStarted, rateCount;
        double min = -1, avg = -1, p95 = -1, max = -1, jitter = -1,
                rtt = -1, gap = -1;

        boolean accept(DatagramPacket p, long nonce, long now) {
            boolean same = peer != null && peer.equals(p.getAddress())
                    && port == p.getPort() && this.nonce == nonce;
            if (!same && peer != null && now - lastRx < PEER_TIMEOUT_NS) return false;
            if (!same) {
                peer = p.getAddress(); port = p.getPort(); this.nonce = nonce;
                received = echoed = lastSeq = lastRx = reportedSent = reportedRx = reportedLost = 0;
                min = avg = p95 = max = jitter = rtt = gap = -1;
            }
            // Impede inundação; a taxa esperada é de 30/s e o eco não amplifica.
            if (rateCount == 0 || now - rateStarted >= 1_000L * NS) { rateStarted = now; rateCount = 0; }
            if (rateCount >= 120) return false;
            rateCount++;
            return true;
        }
        void receive(ByteBuffer b, long seq, long now) {
            if (lastRx != 0) {
                double interval = (now - lastRx) / (double)NS;
                // Média móvel dos intervalos entre chegadas, não é RTT.
                gap = gap < 0 ? interval : .9 * gap + .1 * interval;
            }
            lastRx = now; received++;
            if (seq <= lastSeq) return;
            long sent = b.getLong(), rx = b.getLong(), lost = b.getLong();
            double m1 = b.getDouble(), m2 = b.getDouble(), m3 = b.getDouble(),
                    m4 = b.getDouble(), j = b.getDouble(), r = b.getDouble();
            if (sent < reportedSent || sent < 0 || sent >= seq || rx < reportedRx
                    || lost < reportedLost || rx < 0 || lost < 0 || rx > sent
                    || lost > sent - rx || !valid(m1) || !valid(m2)
                    || !valid(m3) || !valid(m4) || !valid(j) || !valid(r)) return;
            lastSeq = seq;
            reportedSent = sent; reportedRx = rx; reportedLost = lost;
            min = m1; avg = m2; p95 = m3; max = m4; jitter = j; rtt = r;
        }
        private static boolean valid(double v) { return v == -1 || (v >= 0 && v < 2000); }
        Snapshot snapshot(Session session, long now) {
            long age = age(now, lastRx);
            return new Snapshot(true, true, age >= 0 && age < 1500,
                    peer == null ? "" : peer.getHostAddress(), "", reportedSent,
                    reportedRx, reportedLost, age(now, session.startedNs), age,
                    min, avg, p95, max, jitter, rtt, received, echoed, gap);
        }
    }

    private static void hostLoop(Session session) throws IOException {
        DatagramSocket socket = session.socket;
        HostStats stats = new HostStats();
        byte[] rx = new byte[PROBE_BYTES + 1];
        ByteBuffer b = ByteBuffer.wrap(rx);
        DatagramPacket packet = new DatagramPacket(rx, rx.length);
        long nextSnapshot = System.nanoTime();
        while (session.active) {
            long now = System.nanoTime();
            if (now >= nextSnapshot) {
                session.publish(stats.snapshot(session, now));
                nextSnapshot = now + SNAPSHOT_NS;
            }
            packet.setLength(rx.length);
            try { socket.receive(packet); } catch (SocketTimeoutException ignored) { continue; }
            now = System.nanoTime();
            if (packet.getLength() != PROBE_BYTES || !isLanAddress(packet.getAddress())) continue;
            b.clear();
            if (!header(b, REQUEST)) continue;
            long nonce = b.getLong(), seq = b.getLong();
            if (seq <= 0 || !stats.accept(packet, nonce, now)) continue;
            stats.receive(b, seq, now);
            rx[TYPE_OFFSET] = REPLY;
            socket.send(packet); // resposta imediata ao mesmo endpoint e do mesmo tamanho
            stats.echoed++;
        }
    }
}
