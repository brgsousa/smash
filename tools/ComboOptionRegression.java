package com.bruno.smash;

import java.net.DatagramPacket;
import java.net.InetAddress;
import java.lang.reflect.Field;
import java.util.Random;
import java.util.function.BooleanSupplier;

/** Opção COMBO: regras, relógios independentes, bloqueio e sincronização LAN real. */
public class ComboOptionRegression extends Regression {
    static void check(boolean ok,String label) { if(!ok)throw new AssertionError(label); }
    static boolean near(float a,float b) { return Math.abs(a-b)<.03f; }
    static Game setup(int type, boolean enabled) {
        Game g=new Game();g.comboEnabled=enabled;g.powerupsEnabled=false;
        g.addPlayer("Combo",type,false);g.addPlayer("Alvo",0,false);
        g.startMatch();g.phase=Game.PH_FIGHT;
        Game.Robot r=g.robots[0],o=g.robots[1];
        r.x=r.rx=600;r.y=r.ry=500;r.angle=r.rangle=0;
        o.x=o.rx=type==1?730:type==2?1200:810;o.y=o.ry=500;
        o.angle=o.rangle=0;
        return g;
    }
    static long eventCount(Game g,int code) { return g.events.stream().filter(e->e.code==code).count(); }
    static void combo(Game g) { g.setInput(0,0,0,false,false,false,true);g.update(.02f); }
    static void testCore() throws Exception {
        Game defaults=new Game();
        check(defaults.powerupsEnabled && !defaults.comboEnabled,"novas opções por padrão");
        int[][] expected={{Game.EV_SAW,Game.EV_TURBO,Game.EV_VORTEX},
            {Game.EV_HAMMER,Game.EV_WAVE,Game.EV_FORTRESS},
            {Game.EV_MISSILE,Game.EV_MINE,Game.EV_BLINK},
            {Game.EV_TESLA,Game.EV_EMP,Game.EV_DRAIN}};
        for(int type=0;type<4;type++) {
            Game g=setup(type,true); Game.Robot r=g.robots[0];
            r.hp-=20;
            r.cd1=2;r.cd2=3;r.cd3=4;
            combo(g);
            check(near(r.cd4,Game.CD4)&&Game.CD4==26 && eventCount(g,Game.EV_COMBO)==1,"combo usa recarga independente");
            check(near(r.cd1,1.98f)&&near(r.cd2,2.98f)&&near(r.cd3,3.98f),"não altera outras recargas");
            // Combo do Martelo conclui golpe e onda no impacto, sem afastar o alvo antes.
            if(type==1) {
                check(eventCount(g,Game.EV_HAMMER)==0&&eventCount(g,Game.EV_WAVE)==0,"onda aguarda martelada");
                for(int i=0;i<25;i++)g.update(.02f);
            }
            for(int e:expected[type])check(eventCount(g,e)>0,"combo ativa poder "+e+" do chassi "+type);
            float cd4=r.cd4;
            combo(g);
            check(eventCount(g,Game.EV_COMBO)==1 && r.cd4<cd4,"recarga impede repetição");

            g=setup(type,false);r=g.robots[0];
            float initialHP=g.robots[1].hp;
            combo(g);
            check(!r.wantP4 && r.cd4==0 && eventCount(g,Game.EV_COMBO)==0 &&
                g.robots[1].hp==initialHP,"combo desligado bloqueia tecla");
            // Também bloqueia flag injetada diretamente (representa entrada residual).
            r.wantP4=true;r.cd4=5;g.update(.02f);
            check(!r.wantP4 && r.cd4==0 && eventCount(g,Game.EV_COMBO)==0,"combo desligado bloqueia comando residual");

            g=setup(type,true);r=g.robots[0];
            g.phase=Game.PH_COUNTDOWN;g.phaseTimer=.02f;
            g.setInput(0,1,0,true,true,true,true);
            check(!r.wantP1&&!r.wantP2&&!r.wantP3&&!r.wantP4&&r.jx==1,"direção sem poderes na contagem");
            float x=r.x;g.update(.02f);
            check(g.phase==Game.PH_FIGHT && r.x==x,"contagem imóvel");
            g.update(.02f);
            check(r.x>x && r.cd4==0 && eventCount(g,Game.EV_COMBO)==0,"direção imediata sem combo enfileirado");

            g=setup(type,true);r=g.robots[0];
            r.stunTime=1;combo(g);
            check(r.cd4==0 && eventCount(g,Game.EV_COMBO)==0,"atordoado não usa combo");
        }
        // Bot difícil em oportunidade idêntica com semente conhecida.
        Field rf=Game.class.getDeclaredField("rnd");rf.setAccessible(true);
        for(boolean enabled:new boolean[]{false,true}) {
            Game g=setup(0,enabled);
            g.training=true;g.botDifficulty=Game.BotDifficulty.HARD;
            g.players[0].ai=true;Game.Robot r=g.robots[0];
            ((Random)rf.get(g)).setSeed(71);
            for(int i=0;i<32 && r.cd4==0;i++) {
                r.aiThink=0;r.cd1=r.cd2=r.cd3=0;r.x=r.rx=600;r.y=r.ry=500;
                r.vx=r.vy=r.angle=r.rangle=0;
                Game.Robot o=g.robots[1];o.x=o.rx=810;o.y=o.ry=500;o.vx=o.vy=0;o.hp=o.maxHp;
                g.update(.02f);
            }
            check((eventCount(g,Game.EV_COMBO)>0)==enabled,"bot obedece opção "+enabled);
        }
    }
    static final Object lock=new Object();
    static void await(BooleanSupplier ok,String label) throws Exception {
        for(int i=0;i<150;i++) {
            synchronized(lock){if(ok.getAsBoolean())return;}
            Thread.sleep(20);
        }
        throw new AssertionError(label);
    }
    static void testUdp() throws Exception {
        Game a=new Game(),b=new Game();
        Net host=new Net(a,new ComboOptionRegression(),lock,new Score());
        Net guest=new Net(b,new ComboOptionRegression(),lock,new Score());
        try {
            synchronized(lock) {
                host.setMyDeviceId("host-combo");guest.setMyDeviceId("guest-combo");
                a.addPlayer("Host",0,false).deviceId="host-combo";
                check(host.startHost(),"host UDP");
                Net.Room room=new Net.Room();room.ip="127.0.0.1";
                check(guest.joinRoom(room,"Convidado",2),"convidado UDP");
            }
            await(()->guest.mySlot==1 && a.playerCount()==2,"entrada");
            synchronized(lock) {
                a.comboEnabled=true; host.broadcastLobby();
            }
            await(()->b.comboEnabled && b.powerupsEnabled,"combo e powerups propagados no lobby");
            synchronized(lock) {a.comboEnabled=false;a.powerupsEnabled=false;host.broadcastLobby();}
            await(()->!b.comboEnabled&&!b.powerupsEnabled,"desativação propagada no lobby");
            synchronized(lock) {
                // STATE sozinho precisa definir opções, sem depender de nova mensagem LOBBY.
                a.comboEnabled=true;a.powerupsEnabled=true;a.matchId="combo-teste";
                a.startMatch();host.beginMatchWait();host.broadcastState();
            }
            await(()->b.phase==Game.PH_COUNTDOWN&&b.comboEnabled&&b.powerupsEnabled,"estado sincroniza opções");
            synchronized(lock) {guest.sendInput(1,0,true,true,true,true);}
            await(()->host.allClientsEntered()&&a.robots[1].jx==1,"direcional UDP na contagem");
            synchronized(lock) {
                Game.Robot r=a.robots[1];
                check(!r.wantP1&&!r.wantP2&&!r.wantP3&&!r.wantP4,"LAN bloqueia poderes na contagem");
                a.phase=Game.PH_FIGHT;a.robots[1].x=a.robots[1].rx=600;
                a.robots[1].y=a.robots[1].ry=500;a.robots[1].angle=a.robots[1].rangle=0;
                a.robots[0].x=a.robots[0].rx=1200;a.robots[0].y=a.robots[0].ry=500;
                host.broadcastState();
            }
            await(()->b.phase==Game.PH_FIGHT,"luta sincronizada");
            synchronized(lock) {guest.sendInput(0,0,false,false,false,true);}
            await(()->a.robots[1].wantP4,"UDP transmite quarto botão");
            synchronized(lock) {a.update(.02f);host.broadcastState();}
            await(()->b.robots[1].cd4>25 && eventCount(b,Game.EV_COMBO)>0 && b.robots[1].rx==b.robots[1].x,
                "cooldown, evento e salto do combo sincronizados");
            synchronized(lock) {
                a.comboEnabled=false;host.broadcastState();
            }
            await(()->!b.comboEnabled&&b.robots[1].cd4==0,"STATE desliga combo e limpa recarga");
            synchronized(lock){guest.sendInput(0,0,true,false,false,true);}
            await(()->a.robots[1].wantP1,"UDP continua recebendo outros poderes");
            synchronized(lock) {
                check(!a.robots[1].wantP4,"cliente sem combo não envia quarto botão");
                a.update(.02f);check(eventCount(a,Game.EV_COMBO)==1,"host não dispara outro combo");
            }
        } finally { synchronized(lock){guest.stop();host.stop();} }
    }
    static void testForgedInput() throws Exception {
        Game g=new Game();Net n=new Net(g,new ComboOptionRegression(),lock,new Score());
        DatagramPacket p=new DatagramPacket(new byte[0],0,InetAddress.getLoopbackAddress(),20003);
        g.addPlayer("Host",0,false);
        n.handleHostMessage(("SMASH1|JOIN|"+Game.VERSION+"|A|2|fake").split("[|]",-1),p);
        check(g.playerCount()==2,"cliente simulado entrou");
        g.matchId="forjado";g.startMatch();g.phase=Game.PH_FIGHT;
        n.handleHostMessage("SMASH1|INPUT|1|0|0|0|0|forjado|0|1".split("[|]",-1),p);
        check(!g.robots[1].wantP4,"host bloqueia pacote P4 com combo desativado");
        g.comboEnabled=true;
        n.handleHostMessage("SMASH1|INPUT|1|0|0|0|0|forjado|0|1".split("[|]",-1),p);
        check(g.robots[1].wantP4,"host aceita pacote P4 quando permitido");
    }
    public static void main(String[] args) throws Exception {
        testCore();testForgedInput();testUdp();
        System.out.println("OK - combo opcional (quatro chassis, IA, recargas, contagem, host e cliente UDP)");
    }
}
