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
        check(g.players[0].ready && g.players[1].ready, "preservar aceite do lobby");
        check(g.updatePreparation(0) == Game.PREP_COMECA, "início imediato");
        message(host, p, "SET|1|3|0|2");
        check(g.updatePreparation(.1f) == Game.PREP_CONTINUA, "aguardar aceite");
        message(host, p, "SET|1|3|1|3");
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

    static void finishRound(Game g, int winner) {
        check(g.phase == Game.PH_COUNTDOWN, "contagem do round " + g.round);
        g.phaseTimer = 0;
        g.update(.02f);
        for (Game.Robot r : g.robots) if (r != null) r.alive = r.slot == winner;
        g.update(.02f);
        check(g.phase == Game.PH_ROUND_END && g.roundWinner == winner, "resultado do round " + g.round);
        g.phaseTimer = 0;
        g.update(.02f);
    }

    private static void testMatch() {
        Game g = new Game();
        for (int i = 0; i < Game.MAX_PLAYERS; i++) g.addPlayer("Piloto " + i, i, false);
        g.startMatch();
        finishRound(g, 3);
        check(g.round == 2 && g.champion == -1, "uma vitória não decide a partida");
        finishRound(g, 3);
        check(g.phase == Game.PH_MATCH_END && g.round == 2 && g.champion == 3, "vitória em dois rounds");

        g.startMatch();
        finishRound(g, 0);
        finishRound(g, 1);
        check(g.round == 3 && g.champion == -1, "1 a 1 exige terceiro round");
        finishRound(g, 2);
        check(g.round == 4 && g.champion == -1, "três vencedores exigem desempate");
        finishRound(g, -1);
        check(g.round == 5 && g.champion == -1, "empate sem sobreviventes");
        finishRound(g, 1);
        check(g.phase == Game.PH_MATCH_END && g.champion == 1, "campeão no desempate");
    }

    private static void testArena() {
        Game g = new Game();
        g.addPlayer("A", 3, false);
        g.addPlayer("B", 0, false);
        g.startMatch();
        check(g.obstacles.isEmpty(), "pista livre por padrão");
        g.obstaclesEnabled = true;
        for (int i = 0; i < 200; i++) {
            g.startRound();
            check(!g.obstacles.isEmpty() && g.obstacles.size() <= 3, "limite de obstáculos");
            for (Game.Obstacle o : g.obstacles) {
                for (Game.Robot r : g.robots) if (r != null)
                    check(Math.hypot(o.x-r.x, o.y-r.y) > 160, "largada livre");
                for (Game.Obstacle other : g.obstacles) if (o != other)
                    check(Math.hypot(o.x-other.x, o.y-other.y) > 316, "passagem entre obstáculos");
            }
        }
        g.obstacles.clear();
        g.phase = Game.PH_FIGHT;
        Game.Robot a = g.robots[0], b = g.robots[1];
        a.x = 800; a.y = 421; a.vy = 200;
        g.obstacles.add(new Game.Obstacle(Game.Obstacle.HORIZONTAL,800,500));
        g.update(.02f);
        check(a.y <= 420 && a.vy < 0, "rebote no muro");
        g.obstacles.clear();
        g.obstacles.add(new Game.Obstacle(Game.Obstacle.SPIKES,800,500));
        a.y = 385; a.vy = 100;
        g.update(.02f);
        check(a.hp == a.maxHp-12 && a.vy < 0, "motor com espinhos");
        g.obstacles.clear();
        Game.Obstacle pad = new Game.Obstacle(Game.Obstacle.FIRE,800,500);
        g.obstacles.add(pad);
        a.y = 500; a.vy = 0;
        g.update(.02f);
        check(pad.timer > 0 && a.hp == a.maxHp-12, "aviso de chama");
        a.x = 500; b.x = 800; b.y = 500;
        for (int i=0; i<12; i++) g.update(.1f);
        check(a.hp == a.maxHp-12 && b.hp == b.maxHp-22 && pad.timer < 0, "chama só no ocupante");
        g.obstaclesEnabled = false;
        g.startRound();
        check(g.obstacles.isEmpty(), "desligar obstáculos");
    }

    private static void testTrainingDifficulty() throws Exception {
        var ai = Game.class.getDeclaredMethod("aiControl", Game.Robot.class, float.class);
        ai.setAccessible(true);
        var random = Game.class.getDeclaredField("rnd");
        random.setAccessible(true);
        check(new Game().botDifficulty == Game.BotDifficulty.MEDIUM, "treino médio por padrão");
        float[] reaction = new float[3];
        float[] movement = new float[3];
        int[] firstPower = new int[3], secondPower = new int[3];
        for (Game.BotDifficulty level : Game.BotDifficulty.values()) {
            Game g = new Game();
            g.training = true;
            g.botDifficulty = level;
            g.addPlayer("Humano", 0, false);
            g.addPlayer("IA", 3, true);
            g.obstaclesEnabled = true;
            g.startMatch();
            check(!g.obstacles.isEmpty(), "obstáculos no treino");
            g.startRound();
            check(!g.obstacles.isEmpty() && g.botDifficulty == level, "opções mantidas entre rounds");
            g.obstaclesEnabled = false;
            g.startRound();
            check(g.obstacles.isEmpty(), "treino sem obstáculos");
            ((java.util.Random)random.get(g)).setSeed(1234);
            Game.Robot human = g.robots[0], bot = g.robots[1];
            human.x = 800; human.y = 450;
            bot.x = 600; bot.y = 450;
            human.vx = 100;
            for (int i = 0; i < 1000; i++) {
                bot.aiThink = 0; bot.wantP1 = bot.wantP2 = false;
                ai.invoke(g, bot, .016f);
                int n = level.ordinal();
                reaction[n] += bot.aiThink;
                movement[n] += (float)Math.hypot(bot.jx, bot.jy);
                if (bot.wantP1) firstPower[n]++;
                if (bot.wantP2) secondPower[n]++;
            }
        }
        check(reaction[0] > reaction[1] && reaction[1] > reaction[2], "tempo de reação da IA");
        check(movement[0] < movement[1] && Math.abs(movement[1] - movement[2]) < .01f, "movimento fácil");
        check(firstPower[0] < firstPower[1] && firstPower[1] < firstPower[2], "frequência do poder 1");
        check(secondPower[0] < secondPower[1] && secondPower[1] < secondPower[2], "frequência do poder 2");
        Game.BotDifficulty medium = Game.BotDifficulty.MEDIUM;
        check(medium.thinkMin == .25f && medium.thinkVariation == .3f && medium.aimError == 130f
            && medium.prediction == .35f && medium.power1Chance == .75f && medium.power2Chance == .6f
            && medium.movement == 1f, "mesma dificuldade da v1.8");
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
        check(Game.championOf(new int[]{2,0}, 2) == 0, "2 a 0");
        check(Game.championOf(new int[]{1,2}, 3) == 1, "2 a 1");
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
        testMatch();
        testArena();
        testTrainingDifficulty();
        tests.testUdp();
        System.out.println("OK - regras, pontuação, preparação, rede e UDP local");
    }
}
