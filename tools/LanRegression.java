package com.bruno.smash;

import java.util.function.BooleanSupplier;

/** Dois pares UDP reais na mesma máquina, sem depender do broadcast do roteador. */
public class LanRegression extends Regression {
    private static final Object lock = new Object();
    private static void await(BooleanSupplier ok, String label) throws Exception {
        for (int i=0;i<150;i++) {
            synchronized (lock) { if (ok.getAsBoolean()) return; }
            Thread.sleep(20);
        }
        throw new AssertionError(label);
    }

    public static void main(String[] args) throws Exception {
        Game a = new Game(), b = new Game();
        Score sa = new Score(), sb = new Score();
        Net host = new Net(a,new LanRegression(),lock,sa);
        Net guest = new Net(b,new LanRegression(),lock,sb);
        try {
            synchronized (lock) {
                sa.setSelfId("a");
                sb.setSelfId("b");
                host.setMyDeviceId("a");
                guest.setMyDeviceId("b");
                a.addPlayer("Anfitrião",1,false).deviceId = "a";
                if (!host.startHost()) throw new AssertionError("host");
                Net.Room room = new Net.Room();
                room.ip = "127.0.0.1";
                if (!guest.joinRoom(room,"Convidado",2)) throw new AssertionError("convidado");
            }
            await(() -> guest.mySlot==1 && a.playerCount()==2,"entrada");
            synchronized (lock) {
                a.startPreparation();
                host.broadcastLobby();
            }
            await(() -> b.phase==Game.PH_PREP,"preparação");
            synchronized (lock) { guest.sendSet(3,true); }
            await(() -> a.players[1].type==3 && a.players[1].ready,"aceite");
            synchronized (lock) {
                a.matchId="teste";
                a.startMatch();
                host.beginMatchWait();
                host.broadcastLobby();
                host.broadcastState();
            }
            await(() -> b.phase==Game.PH_COUNTDOWN && "teste".equals(b.matchId),"estado");
            synchronized (lock) { guest.sendInput(1,0,true,false); }
            await(() -> host.allClientsEntered() && a.robots[1].jx==1 && a.robots[1].wantP1,"controle");
            synchronized (lock) {
                sb.awardChampion("teste","b","Convidado",System.currentTimeMillis());
                guest.sendScoreTable();
            }
            await(() -> sa.winsOf("b")==1,"pontuação");
            System.out.println("OK - host e cliente UDP, preparação, entrada, controle e pontuação");
        } finally {
            synchronized (lock) { guest.stop(); host.stop(); }
        }
    }
}
