package com.bruno.smash;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.SocketTimeoutException;
import java.net.SocketAddress;
import java.net.SocketException;
import java.net.InetSocketAddress;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.Arrays;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

/** Testa UDP real, controle de tamanho, timeout, perda, reordenação e restart. */
public class NetworkDiagnosticRegression {
    private static final String LOOPBACK = "127.0.0.1";
    private static final InetAddress LOCAL;
    static {
        try { LOCAL = InetAddress.getByName(LOOPBACK); }
        catch (IOException e) { throw new AssertionError(e); }
    }
    private static void check(boolean ok, String reason) {
        if (!ok) throw new AssertionError(reason);
    }
    private static void await(BooleanSupplier condition, long timeoutMs, String reason) throws Exception {
        long deadline = System.nanoTime() + timeoutMs * 1_000_000L;
        while (System.nanoTime() < deadline) {
            if (condition.getAsBoolean()) return;
            Thread.sleep(20);
        }
        throw new AssertionError(reason);
    }
    private static void badIp(String ip) throws Exception {
        try {
            NetworkDiagnostic.parseLanAddress(ip);
            throw new AssertionError("IPv4 deveria ser recusado: " + ip);
        } catch (IOException expected) {}
    }
    private static void addressValidation() throws Exception {
        for (String ip : new String[]{"127.0.0.1","192.168.43.1"," 10.0.0.2 ","172.20.10.1",
                "169.254.1.2", "100.64.1.2"}) check(NetworkDiagnostic.parseLanAddress(ip) != null, ip);
        for (String ip : new String[]{null,"","localhost","8.8.8.8","224.0.0.1","255.255.255.255",
                "0.0.0.0","192.168.0.255","192.168.0.999","192.168.-1.2","::1","192.168.0"}) badIp(ip);
    }
    private static void realPair() throws Exception {
        try (NetworkDiagnostic host = new NetworkDiagnostic(); NetworkDiagnostic client = new NetworkDiagnostic()) {
            host.startHost();
            // Datagramas estranhos não recebem resposta.
            try (DatagramSocket bad = new DatagramSocket()) {
                byte[] bytes = new byte[NetworkDiagnostic.PROBE_BYTES];
                bad.send(new DatagramPacket(bytes, bytes.length, LOCAL, NetworkDiagnostic.PORT));
                bad.setSoTimeout(150);
                try {
                    bad.receive(new DatagramPacket(bytes, bytes.length));
                    throw new AssertionError("eco de datagrama inválido");
                } catch (SocketTimeoutException expected) {}
            }
            check(!host.snapshot().connected, "servidor espera cliente");
            client.startClient(LOOPBACK);
            await(() -> client.snapshot().received >= 35 && host.snapshot().received >= 25,
                    3500, "ondas UDP sustentadas entre processos");
            NetworkDiagnostic.Snapshot c = client.snapshot(), h = host.snapshot();
            check(c.running && c.connected && h.running && h.host && h.connected,
                    "sessões conectadas");
            check(c.sent >= c.received && c.sent - c.received < 8 &&
                    c.lost == 0 && c.lossPercent == 0, "sem perda em loopback");
            check(c.minMs >= 0 && c.avgMs >= c.minMs && c.p95Ms <= c.maxMs &&
                    c.jitterMs >= 0 && c.rttMs >= 0 && c.ageMs < 1000, "métricas de RTT presentes");
            check(h.hostReceived >= 25 && h.hostEchoed == h.hostReceived &&
                    h.avgMs >= 0 && h.hostGapMs > 0 && h.peer.equals(LOOPBACK),
                    "servidor recebe telemetria do cliente e conta ecos");
            check(c.sent * 1000.0 / c.elapsedMs > 25 && c.sent * 1000.0 / c.elapsedMs < 35,
                    "cadência de 30 sondas/s");
            // Outro cliente não pode tomar a sessão ativa.
            try (NetworkDiagnostic second = new NetworkDiagnostic()) {
                second.startClient(LOOPBACK);
                Thread.sleep(350);
                check(second.snapshot().received == 0 && client.snapshot().connected,
                        "único cliente por sessão");
            }
            client.close();
            check(!client.snapshot().running && client.snapshot().received >= c.received,
                    "fechar mantém resultados");
            host.close();
            check(!host.snapshot().running, "host fechado");
            // Fecha o socket imediatamente e permite novo teste na mesma porta.
            host.startHost();
            client.startClient(LOOPBACK);
            await(() -> client.snapshot().received >= 5, 2000, "reinício real da sessão");
            check(client.snapshot().sent < c.sent, "reinício zera contadores");
            host.close();
            await(() -> client.snapshot().lost >= 5 && !client.snapshot().connected,
                    5000, "timeout contabiliza perdas após servidor sair");
        }
    }
    private static void simulatedLink() throws Exception {
        try (DatagramSocket server = new DatagramSocket(NetworkDiagnostic.PORT);
             NetworkDiagnostic client = new NetworkDiagnostic()) {
            ScheduledExecutorService echoes = Executors.newSingleThreadScheduledExecutor();
            AtomicReference<Throwable> error = new AtomicReference<>();
            Thread serverThread = new Thread(() -> {
                byte[] bytes = new byte[NetworkDiagnostic.PROBE_BYTES + 1];
                DatagramPacket p = new DatagramPacket(bytes, bytes.length);
                int n = 0;
                try {
                    while (!server.isClosed()) {
                        p.setLength(bytes.length);
                        server.receive(p);
                        check(p.getLength() == NetworkDiagnostic.PROBE_BYTES, "tamanho real da sonda");
                        final int seq = ++n;
                        if (seq % 4 == 0) continue; // 25% perda determinística
                        byte[] reply = Arrays.copyOf(bytes, p.getLength());
                        reply[NetworkDiagnostic.TYPE_OFFSET] = NetworkDiagnostic.REPLY;
                        DatagramPacket e = new DatagramPacket(reply, reply.length, p.getAddress(), p.getPort());
                        // Latência alternada causa reordenação; 80,25,25 ms.
                        long delay = seq % 4 == 1 ? 80 : 25;
                        Runnable send = () -> {
                            try { server.send(e); } catch (IOException ignored) {}
                        };
                        echoes.schedule(send, delay, TimeUnit.MILLISECONDS);
                        if (seq % 7 == 0) echoes.schedule(send, delay + 5, TimeUnit.MILLISECONDS);
                    }
                } catch (Throwable ex) {
                    if (!server.isClosed()) error.set(ex);
                }
            }, "simulated-udp-debug");
            serverThread.setDaemon(true);
            try {
                serverThread.start();
                client.startClient(LOOPBACK);
                await(() -> client.snapshot().lost >= 22 && client.snapshot().received >= 90,
                        7000, "latência/perda/reordenação controladas");
                NetworkDiagnostic.Snapshot s = client.snapshot();
                check(s.lossPercent > 14 && s.lossPercent < 32,
                        "perda calculada sem contar sondas pendentes: " + s.lossPercent);
                check(s.avgMs >= 30 && s.avgMs < 95 && s.p95Ms >= 70 && s.jitterMs > 10,
                        "latência/jitter conhecidos: avg=" + s.avgMs + " p95=" + s.p95Ms + " jitter=" + s.jitterMs);
                check(s.received + s.lost <= s.sent, "ecos duplicados não são contados");
                check(error.get() == null, "servidor simulado sem falhas");
                System.out.printf("Link simulado: RTT médio %.1f ms, p95 %.1f ms, jitter %.1f ms, perda %.1f%%%n",
                        s.avgMs, s.p95Ms, s.jitterMs, s.lossPercent);
            } finally {
                client.close();
                server.close();
                echoes.shutdownNow();
                serverThread.join(1000);
            }
        }
    }
    /** Simula a proibição Android de abrir/conectar/enviar na UI.
     * Continua utilizando sockets UDP reais; qualquer connect() é proibido. */
    private static void workerOnly() throws Exception {
        Thread calling = Thread.currentThread();
        AtomicReference<Thread> hostThread=new AtomicReference<>(),clientThread=new AtomicReference<>();
        NetworkDiagnostic.SocketFactory guarded = () -> {
            check(Thread.currentThread()!=calling,"criação de socket na thread de UI");
            AtomicReference<Thread> own=Thread.currentThread().getName().contains("host")?hostThread:clientThread;
            own.set(Thread.currentThread());
            return new DatagramSocket((SocketAddress)null) {
                private void assertWorker() { check(Thread.currentThread()==own.get(),"I/O fora do worker"); }
                @Override public void bind(SocketAddress address)throws SocketException{assertWorker();super.bind(address);}
                @Override public void connect(InetAddress addr,int port){throw new AssertionError("UDP connect não deve ser usado");}
                @Override public void connect(SocketAddress address)throws SocketException{throw new AssertionError("UDP connect não deve ser usado");}
                @Override public void setSoTimeout(int timeout)throws SocketException{assertWorker();super.setSoTimeout(timeout);}
                @Override public void send(DatagramPacket p)throws IOException{assertWorker();super.send(p);}
                @Override public void receive(DatagramPacket p)throws IOException{assertWorker();super.receive(p);}
            };
        };
        try(NetworkDiagnostic host=new NetworkDiagnostic(guarded);NetworkDiagnostic client=new NetworkDiagnostic(guarded)){
            host.startHost();client.startClient(LOOPBACK);
            await(()->client.snapshot().received>=20,3000,"UDP em workers, sem connect");
            check(hostThread.get()!=null&&clientThread.get()!=null&&hostThread.get()!=clientThread.get(),"threads separadas");
            check(client.snapshot().lost==0,"sem perdas no par");
        }
        try(NetworkDiagnostic fail=new NetworkDiagnostic(()->{throw new IllegalStateException();})){
            fail.startClient("10.0.0.155");
            await(()->!fail.snapshot().running,1500,"falha sem mensagem não some");
            check(fail.snapshot().error.contains("Cliente")&&fail.snapshot().error.contains("IllegalStateException")
                    &&fail.snapshot().error.contains("abrir socket"),"etapa e classe preservadas");
            fail.reset();check(fail.snapshot().sent==0&&fail.snapshot().error.isEmpty(),"nova tentativa limpa métricas/erro");
        }
        // Minimizar/voltar imediatamente: a criação bloqueada não trava a UI
        // nem deixa o socket aberto quando o worker finalmente acordar.
        CountDownLatch opening=new CountDownLatch(1),release=new CountDownLatch(1);
        AtomicReference<DatagramSocket> cancelledSocket=new AtomicReference<>();
        try(NetworkDiagnostic diag=new NetworkDiagnostic(()->{
            opening.countDown();
            try{if(!release.await(2,TimeUnit.SECONDS))throw new IOException("timeout");}
            catch(InterruptedException e){throw new IOException(e);}
            DatagramSocket socket=new DatagramSocket((SocketAddress)null);cancelledSocket.set(socket);return socket;
        })){
            diag.startClient(LOOPBACK);
            check(opening.await(1,TimeUnit.SECONDS),"worker chegou à abertura");
            diag.close();check(!diag.snapshot().running,"cancelamento durante abertura");
            release.countDown();
            await(()->cancelledSocket.get()!=null&&cancelledSocket.get().isClosed(),1500,"socket cancelado fechado");
        }finally{release.countDown();}
        // Um bind recusado deve aparecer como falha de inicialização clara.
        try(DatagramSocket occupied=new DatagramSocket(NetworkDiagnostic.PORT);
            NetworkDiagnostic diag=new NetworkDiagnostic()){
            diag.startHost();await(()->!diag.snapshot().running,1500,"porta ocupada");
            check(diag.snapshot().error.contains("vincular porta UDP"),"expõe etapa da falha de bind");
        }
    }

    /** Reenvia um eco correto de outro endpoint: cliente deve ignorá-lo. */
    private static void wrongSource() throws Exception {
        try(DatagramSocket server=new DatagramSocket(NetworkDiagnostic.PORT);
            DatagramSocket impostor=new DatagramSocket();
            NetworkDiagnostic client=new NetworkDiagnostic()){
            client.startClient(LOOPBACK);server.setSoTimeout(1000);
            byte[] b=new byte[NetworkDiagnostic.PROBE_BYTES];
            DatagramPacket packet=new DatagramPacket(b,b.length);
            server.receive(packet); b[NetworkDiagnostic.TYPE_OFFSET]=NetworkDiagnostic.REPLY;
            DatagramPacket response=new DatagramPacket(b,b.length,packet.getAddress(),packet.getPort());
            impostor.send(response);
            Thread.sleep(350);
            check(client.snapshot().received==0,"eco com nonce certo e porta errada descartado");
            server.send(response);
            await(()->client.snapshot().received==1,1200,"eco da origem correta aceito");
        }
    }
    public static void main(String[] args) throws Exception {
        addressValidation(); workerOnly(); realPair(); wrongSource(); simulatedLink();
        System.out.println("NetworkDiagnosticRegression OK");
    }
}
