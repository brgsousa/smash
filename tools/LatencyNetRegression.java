package com.bruno.smash;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.function.BooleanSupplier;

/** Exercita o protocolo, incluindo reordenação e PING/PONG UDP real. */
public class LatencyNetRegression extends Regression {
    static final Object lock=new Object();
    private static void check(boolean ok,String label){if(!ok)throw new AssertionError(label);}
    private static boolean near(float a,float b){return Math.abs(a-b)<.051f;}
    private static void await(BooleanSupplier ok,String label)throws Exception{
        for(int i=0;i<150;i++){
            synchronized(lock){if(ok.getAsBoolean())return;}
            Thread.sleep(20);
        }
        throw new AssertionError(label);
    }
    private static Field field(String name)throws Exception{
        Field f=Net.class.getDeclaredField(name);f.setAccessible(true);return f;
    }
    private static Method method(String name)throws Exception{
        Method m=Net.class.getDeclaredMethod(name);m.setAccessible(true);return m;
    }
    private static String msg(Net n,String name)throws Exception{
        return (String)method(name).invoke(n);
    }
    private static void input(Net n,DatagramPacket packet,String content){
        n.handleHostMessage(("SMASH1|"+content).split("[|]",-1),packet);
    }
    private static class CountingListener extends Regression{
        int states,lobbies;
        @Override public void onStateChanged(){states++;}
        @Override public void onLobbyChanged(){lobbies++;}
    }

    private static void reorder()throws Exception{
        Game g=new Game();Net host=new Net(g,new Regression(),lock,new Score());
        g.addPlayer("Host",0,false);
        DatagramPacket p=new DatagramPacket(new byte[0],0,InetAddress.getLoopbackAddress(),22001);
        input(host,p,"JOIN|"+Game.VERSION+"|Guest|1|guest");
        g.matchId="match";g.startMatch();host.beginMatchWait();g.phase=Game.PH_FIGHT;
        Game.Robot r=g.robots[1];
        input(host,p,"INPUT|1|0.55|0|0|0|match|0|0|20");
        check(near(r.jx,.55f),"novo direcional");
        input(host,p,"INPUT|1|-0.90|0|0|1|match|0|0|19");
        check(near(r.jx,.55f)&&r.wantP2,"poder independente chega uma vez; direcional não retrocede");
        r.wantP2=false;
        input(host,p,"INPUT|1|-0.90|0|0|1|match|0|0|19");
        check(!r.wantP2,"duplicata não reaplica poder");
        input(host,p,"INPUT|1|0|0|0|0|match|0|0|62");
        input(host,p,"INPUT|1|1|0|1|0|match|0|0|21");
        check(r.jx==0&&!r.wantP1,"pacote demasiado atrasado descartado");
        input(host,p,"INPUT|1|0|1|1|0|antigo|0|0|63");
        check(r.jy==0&&!r.wantP1,"partida antiga descartada");
        input(host,p,"INPUT|1|0|1|0|0|match|0|0");
        check(r.jy==0,"sem seq não sobrescreve estado novo");
        g.matchId="revanche";host.beginMatchWait();
        input(host,p,"INPUT|1|0|1|0|0|revanche|0|0|1");
        check(r.jy==1,"nova partida aceita sequência");
        host.stop();
    }

    private static void snapshots()throws Exception{
        Game g=new Game(),c=new Game();g.powerupsEnabled=false;
        Net host=new Net(g,new Regression(),lock,new Score()),guest=new Net(c,new Regression(),lock,new Score());
        g.addPlayer("Host",0,false);g.addPlayer("Guest",2,false);
        g.matchId="snap";g.startMatch();g.phase=Game.PH_FIGHT;
        Game.Robot r=g.robots[1];
        r.x=723.4f;r.y=419.2f;r.angle=.12378f;r.vx=174.5f;r.vy=-89.3f;
        guest.handleClientMessage(msg(host,"stateMessage").split("[|]",-1));
        Game.Robot cr=c.robots[1];
        check(near(cr.x,r.x)&&near(cr.y,r.y)&&near(cr.vx,r.vx)&&near(cr.vy,r.vy),"posição e velocidade");
        check(Math.abs(cr.angle-r.angle)<.0006f,"precisão angular");
        check(cr.rx==cr.x&&cr.ry==cr.y&&cr.rangle==cr.angle,"primeiro snapshot encaixa pose");
        check(guest.stateAgeMs()>=0,"idade monotônica presente");
        String previous=msg(host,"stateMessage");
        cr.rx=711;cr.ry=391;cr.rangle=.2f;
        r.x=741;r.y=428;
        guest.handleClientMessage(msg(host,"stateMessage").split("[|]",-1));
        check(cr.rx==711&&cr.ry==391&&cr.x==741,"mesmo round preserva pose renderizada");
        field("stateAtNs").setLong(guest,System.nanoTime()-6_000_000_000L);
        check(guest.stateAgeMs()==-1,"snapshot velho expira");
        guest.handleClientMessage(previous.split("[|]",-1));
        check(guest.stateAgeMs()==-1&&cr.x==741,"pacote reordenado não rejuvenesce idade");
        g.round++;r.x=900;r.y=700;
        guest.handleClientMessage(msg(host,"stateMessage").split("[|]",-1));
        check(cr.rx==900&&cr.ry==700,"troca round encaixa pose");
        cr.rx=800;r.cd3=10;r.x=1100;
        guest.handleClientMessage(msg(host,"stateMessage").split("[|]",-1));
        check(cr.rx==1100,"teletransporte encaixa pose");
        cr.rx=950;r.alive=false;r.hp=0;r.x=1200;
        guest.handleClientMessage(msg(host,"stateMessage").split("[|]",-1));
        check(cr.rx==1200&&cr.vx==0&&cr.vy==0,"morte encaixa pose e zera velocidade");
        // LOBBY já pode informar novo matchId antes do primeiro STATE.
        cr.rx=1300;g.matchId="novo";r.alive=true;r.hp=100;r.x=400;r.y=500;r.cd3=0;
        guest.handleClientMessage(msg(host,"lobbyMessage").split("[|]",-1));
        check(guest.stateAgeMs()==-1,"novo lobby invalida idade de partida antiga");
        guest.handleClientMessage(msg(host,"stateMessage").split("[|]",-1));
        check(cr.rx==400&&cr.ry==500,"novo matchId encaixa apesar do LOBBY adiantado");
        // Estado sem as novas duas colunas ainda é aceito para fixtures antigas.
        String[] state=msg(host,"stateMessage").split("[|]",-1);
        String[] roster=state[8].split(";",-1);
        for(int i=0;i<roster.length;i++){
            String[] robot=roster[i].split(",",-1);
            roster[i]=String.join(",",java.util.Arrays.copyOf(robot,18));
        }
        state[8]=String.join(";",roster);
        guest.handleClientMessage(state);
        check(cr.vx==0&&cr.vy==0,"compatibilidade estado antigo sem velocidade");
        guest.stop();host.stop();
    }

    private static void ping()throws Exception{
        Game a=new Game(),b=new Game(),c=new Game();
        CountingListener cb=new CountingListener(),cc=new CountingListener();
        Net host=new Net(a,new Regression(),lock,new Score());
        Net guest=new Net(b,cb,lock,new Score()),other=new Net(c,cc,lock,new Score());
        try{
            synchronized(lock){
                a.addPlayer("Host",0,false).deviceId="host";
                host.setMyDeviceId("host");guest.setMyDeviceId("guest");other.setMyDeviceId("other");
                check(host.startHost(),"host UDP");
                check(host.latencyMs()==0,"host sozinho");
                Net.Room room=new Net.Room();room.ip="127.0.0.1";
                room.port=((DatagramSocket)field("socket").get(host)).getLocalPort();
                check(guest.joinRoom(room,"Guest",1)&&other.joinRoom(room,"Other",2),"entradas reais");
            }
            await(()->guest.mySlot>0&&other.mySlot>0&&a.playerCount()==3,"conectados");
            synchronized(lock){
                check(host.latencyMs()==-1&&guest.latencyMs()==-1,"sem RTT inicial");
                a.matchId="latencia";a.startMatch();host.beginMatchWait();host.broadcastState();
            }
            await(()->b.phase==Game.PH_COUNTDOWN&&c.phase==Game.PH_COUNTDOWN,"estado");
            synchronized(lock){guest.sendPing(false);other.sendPing(false);}
            await(()->guest.latencyMs()>=0&&other.latencyMs()>=0,"PING/PONG RTT real");
            int firstStates,firstLobbies;
            synchronized(lock){
                firstStates=cb.states;firstLobbies=cb.lobbies;
                // Valores artificiais conhecidos no próximo ping: testa agregação sem depender de ruído de loopback.
                field("lastRtt").setInt(guest,31);
                field("lastRtt").setInt(other,87);
                guest.sendPing(false);other.sendPing(false);
            }
            await(()->host.latencyMs()==87,"host exibe maior RTT dos humanos");
            synchronized(lock){
                check(cb.states==firstStates&&cb.lobbies==firstLobbies,"ping da arena não dispara snapshots");
                // Expira só o maior: usa o menor recente; depois ambos ficam desconhecidos.
                long[] samples=(long[])field("guestRttAt").get(host);
                samples[other.mySlot]=System.nanoTime()-6_000_000_000L;
                check(host.latencyMs()==31,"ignora RTT velho");
                samples[guest.mySlot]=System.nanoTime()-6_000_000_000L;
                check(host.latencyMs()==-1,"sem RTT humano recente");
                field("rttAtNs").setLong(guest,System.nanoTime()-6_000_000_000L);
                check(guest.latencyMs()==-1,"RTT velho no convidado");
                guest.sendPing(); // recuperação de lobby legada
            }
            await(()->cb.states>firstStates&&cb.lobbies>firstLobbies&&guest.latencyMs()>=0,"recuperação de lobby ainda funciona");
            synchronized(lock){
                // A resposta falsa/antiga não pode substituir a medição.
                field("lastRtt").setInt(guest,42);
                guest.handleClientMessage("SMASH1|PONG|1".split("[|]",-1));
                check(guest.latencyMs()==42,"PONG sem solicitação ignorado");
            }
        }finally{synchronized(lock){guest.stop();other.stop();host.stop();}}
        check(guest.latencyMs()==-1&&guest.stateAgeMs()==-1,"stop limpa medidas");
    }
    /** Simula uma renderização lenta: a trava do convidado fica ocupada, mas
     *  a leitura UDP deve continuar, sem acumular snapshots de um segundo. */
    private static void inboxStress()throws Exception{
        Object hostLock=new Object(),guestLock=new Object();
        Game a=new Game(),b=new Game();
        CountingListener cb=new CountingListener();
        Net host=new Net(a,new Regression(),hostLock,new Score()),guest=new Net(b,cb,guestLock,new Score());
        try{
            synchronized(hostLock){
                a.addPlayer("Host",0,false).deviceId="lat-host";
                host.setMyDeviceId("lat-host");
                check(host.startHost(),"host stress");
            }
            Net.Room room=new Net.Room();room.ip="127.0.0.1";
            room.port=((DatagramSocket)field("socket").get(host)).getLocalPort();
            synchronized(guestLock){
                guest.setMyDeviceId("lat-guest");
                check(guest.joinRoom(room,"Guest",1),"guest stress");
            }
            await(()->{synchronized(guestLock){return guest.mySlot==1;}},"guest conectado");
            synchronized(hostLock){
                a.matchId="inbox";a.startMatch();a.phase=Game.PH_FIGHT;
                host.beginMatchWait();host.broadcastState();
            }
            await(()->{synchronized(guestLock){return b.robots[1]!=null&&b.phase==Game.PH_FIGHT;}},"snapshot inicial");
            int statesBefore,lobbiesBefore;Object oldSession;Field inboxField;
            synchronized(guestLock){
                statesBefore=cb.states;lobbiesBefore=cb.lobbies;
                oldSession=field("clientSession").get(guest);
                inboxField=oldSession.getClass().getDeclaredField("inbox");inboxField.setAccessible(true);
                guest.sendPing(false);
                for(int i=1;i<=120;i++){
                    synchronized(hostLock){
                        a.robots[1].x=500+i;
                        a.robots[1].y=550;
                        host.broadcastState();
                        if(i==60)host.broadcastLobby(); // controle intercalado deve sobreviver
                    }
                    Thread.sleep(3);
                }
                // Último snapshot chega ANTES de liberar lock; idade e RTT
                // não devem ser calculados no instante da aplicação tardia.
                Thread.sleep(220);
                java.util.Collection<?> queue=(java.util.Collection<?>)inboxField.get(oldSession);
                synchronized(queue){
                    check(queue.size()>=4 && queue.size()<=7,"mailbox limitada apesar de 120 estados: "+queue.size());
                    int states=0;
                    for(Object msg:queue){
                        Field f=msg.getClass().getDeclaredField("fields");f.setAccessible(true);
                        if(((String[])f.get(msg))[1].equals("STATE"))states++;
                    }
                    check(states==4,"apenas quatro snapshots recentes");
                }
                check(cb.states==statesBefore,"dispatcher realmente bloqueado pela renderização");
            }
            long start=System.nanoTime();
            await(()->{synchronized(guestLock){return b.robots[1].x==620;}},"aplica logo a última pose");
            long applyMs=(System.nanoTime()-start)/1_000_000L;
            synchronized(guestLock){
                check(applyMs<300,"sem atraso do backlog: "+applyMs+" ms");
                check(cb.states-statesBefore<=4,"não reaplica snapshots velhos");
                check(cb.lobbies>lobbiesBefore,"mensagem de controle preservada");
                check(guest.stateAgeMs()>=170,"idade usa timestamp de recepção");
                check(guest.latencyMs()>=0&&guest.latencyMs()<300,"RTT não mede espera do render: "+guest.latencyMs());
                guest.stop();
                java.util.Collection<?> queue=(java.util.Collection<?>)inboxField.get(oldSession);
                synchronized(queue){check(queue.isEmpty(),"stop limpa mailbox");}
                check(guest.joinRoom(room,"Guest",1),"reconexão");
            }
            await(()->{synchronized(guestLock){return guest.mySlot==1;}},"nova sessão aceita");
            synchronized(hostLock){a.robots[1].x=900;host.broadcastState();}
            await(()->{synchronized(guestLock){return b.robots[1].x==900;}},"nova sessão recebe estado independente");
            check(oldSession!=field("clientSession").get(guest),"sessões distintas");
            System.out.println("MailBox: 120 snapshots sob trava, <=4 aplicados; último em "+applyMs+" ms");
        }finally{guest.stop();host.stop();}
    }
    private static void formatter(){
        float[] values={0,-1,-.1234f,1.23456f,999.999f,1600,-.044f,-0.0f};
        for(int d=1;d<=3;d++)for(float v:values){
            float fast=Float.parseFloat(Net.appendFixed(new StringBuilder(),v,d).toString());
            float old=Float.parseFloat(String.format(java.util.Locale.US,"%."+d+"f",v));
            check(Math.abs(fast-old)<.0001f,"serializador decimal "+v+" / "+d);
        }
    }
    public static void main(String[] args)throws Exception{
        formatter();reorder();snapshots();ping();inboxStress();
        System.out.println("OK - RTT real (host e convidados), idade, snapshots, velocidade, reordenação e poderes");
    }
}
