package com.bruno.smash;

import java.net.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.nio.charset.StandardCharsets;

public class Regression implements Net.Listener {
    private final CountDownLatch joined = new CountDownLatch(1);
    public void onJoinAccepted(int slot) { joined.countDown(); }
    public void onRoomFound(Net.Room r) {}
    public void onJoinRejected(String reason) {}
    public void onLobbyChanged() {}
    public void onStateChanged() {}
    public void onHostLost() {}
    public void onClientJoined(int slot) {}
    public void onClientLeft(int slot) {}
    public void onScoreChanged() {}

    private static void check(boolean ok, String test) {
        if (!ok) throw new AssertionError(test);
    }

    private static void message(Net host, DatagramPacket p, String data) {
        host.handleHostMessage(("SMASH1|" + data).split("[|]", -1), p);
    }

    private void testHost() throws Exception {
        Game g = new Game();
        Net host = new Net(g, this, this, new Score());
        g.addPlayer("Host", 0, false);
        DatagramPacket p = new DatagramPacket(new byte[0], 0, InetAddress.getLoopbackAddress(), 20001);
        message(host, p, "JOIN|0.1|A|0|a");
        check(g.playerCount() == 1, "versão incompatível");
        message(host, p, "JOIN|" + Game.VERSION + "|A|0|a");
        message(host, p, "SET|1|2|1|9");
        message(host, p, "SET|1|1|0|8");
        check(g.players[1].type == 2, "SET atrasado");
        message(host, p, "LEAVE|1");
        p.setPort(20002);
        message(host, p, "JOIN|" + Game.VERSION + "|B|0|b");
        message(host, p, "SET|1|3|1|1");
        check(g.players[1].type == 3, "nova sequência na vaga");
        p.setPort(20001);
        message(host, p, "LEAVE|1");
        check(g.playerCount() == 2, "saída atrasada");
        p.setPort(20002);
        g.startPreparation();
        check(g.updatePreparation(.1f) == Game.PREP_CONTINUA, "aguardar aceite");
        g.players[0].ready = g.players[1].ready = true;
        check(g.updatePreparation(.1f) == Game.PREP_COMECA, "todos prontos");
        g.chooseType(1, 2);
        check(!g.players[1].ready, "trocar robô");
        g.cancelPreparation();
        check(g.matchId.isEmpty() && g.phase == Game.PH_LOBBY, "cancelar");
        g.startPreparation();
        for (int i = 0; i < 149; i++)
            check(g.updatePreparation(.1f) == Game.PREP_CONTINUA, "tempo mínimo");
        check(g.updatePreparation(.1f) == Game.PREP_COMECA, "entrada forçada");
        g.matchId = "nova";
        g.startMatch();
        host.beginMatchWait();
        message(host, p, "INPUT|1|1|0|1|0|antiga");
        check(!host.allClientsEntered() && g.robots[1].jx == 0 && !g.robots[1].wantP1, "revanche");
        message(host, p, "INPUT|1|1|0|1|0|nova");
        check(host.allClientsEntered() && g.robots[1].jx == 1, "entrada e movimento");
    }

    private void testUdp() throws Exception {
        Net client = new Net(new Game(), this, this, new Score());
        try (DatagramSocket server = new DatagramSocket(0, InetAddress.getByName("127.0.0.1"))) {
            server.setSoTimeout(3000);
            Net.Room room = new Net.Room();
            room.ip = "127.0.0.1";
            room.port = server.getLocalPort();
            check(client.joinRoom(room, "Teste", 1), "abrir UDP");
            DatagramPacket request = new DatagramPacket(new byte[512], 512);
            server.receive(request);
            String data = new String(request.getData(), 0, request.getLength(), StandardCharsets.UTF_8);
            check(data.startsWith("SMASH1|JOIN|" + Game.VERSION + "|"), "JOIN UDP");
            byte[] reply = ("SMASH1|ACCEPT|1|" + Game.VERSION).getBytes(StandardCharsets.UTF_8);
            server.send(new DatagramPacket(reply, reply.length, request.getSocketAddress()));
            check(joined.await(3, TimeUnit.SECONDS) && client.mySlot == 1, "ACCEPT UDP");
        } finally {
            synchronized (this) { client.stop(); }
        }
    }

    public static void main(String[] args) throws Exception {
        check(Game.championOf(new int[]{2,0}, 2) == -1, "mínimo de rounds");
        check(Game.championOf(new int[]{1,0}, 4) == -1, "mínimo de vitórias");
        check(Game.championOf(new int[]{2,2}, 4) == -1, "empate");
        check(Game.championOf(new int[]{2,3}, 5) == 1, "desempate");
        Score score = new Score();
        check(!score.awardChampion("", "a", "A", 1), "treino");
        check(score.awardChampion("m", "a", "A", 2), "vitória");
        Score saved = Score.deserialize(score.serialize());
        saved.loadCounted(score.serializeCounted());
        check(!saved.awardChampion("m", "a", "A", 3) && saved.get("a").wins == 1, "duplicação");
        Regression tests = new Regression();
        synchronized (tests) { tests.testHost(); }
        tests.testUdp();
        System.out.println("OK - regras, pontuação, preparação, rede e UDP local");
    }
}
