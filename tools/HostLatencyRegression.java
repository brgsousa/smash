package com.bruno.smash;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.lang.reflect.Field;
import java.util.Collection;
import java.util.List;
import java.util.function.BooleanSupplier;

/** Reproduz contenção da simulação do HOST com UDP real:
 *  PONG retorna durante o bloqueio, e o comando mais recente não fica
 *  atrás de dezenas de direções antigas. */
public final class HostLatencyRegression extends Regression {
    private static void check(boolean ok,String label){if(!ok)throw new AssertionError(label);}
    private static void await(BooleanSupplier condition,String text)throws Exception{
        for(int i=0;i<150;i++){if(condition.getAsBoolean())return;Thread.sleep(10);}
        throw new AssertionError(text);
    }
    private static Field field(Class<?> type,String name)throws Exception{
        Field f=type.getDeclaredField(name);f.setAccessible(true);return f;
    }
    private static float x(Game g,Object lock){synchronized(lock){return g.robots[1].jx;}}
    static class Counter extends Regression{
        int states,lobbies;
        @Override public void onStateChanged(){states++;}
        @Override public void onLobbyChanged(){lobbies++;}
    }
    private static void sendRaw(DatagramSocket channel,int port,String msg)throws Exception{
        byte[] b=msg.getBytes(StandardCharsets.UTF_8);
        channel.send(new DatagramPacket(b,b.length,InetAddress.getLoopbackAddress(),port));
    }
    public static void main(String[] args)throws Exception{
        Object hostLock=new Object(),guestLock=new Object();
        Game a=new Game(),b=new Game();Counter cb=new Counter();
        Net host=new Net(a,new Regression(),hostLock,new Score());
        Net guest=new Net(b,cb,guestLock,new Score());
        try{
            synchronized(hostLock){
                a.addPlayer("Host",0,false).deviceId="host-36";host.setMyDeviceId("host-36");
                check(host.startHost(),"abre host");
            }
            Net.Room room=new Net.Room();room.ip="127.0.0.1";
            room.port=((DatagramSocket)field(Net.class,"socket").get(host)).getLocalPort();
            synchronized(guestLock){
                guest.setMyDeviceId("guest-36");
                check(guest.joinRoom(room,"Guest",1),"abre convidado");
            }
            await(()->guest.mySlot==1,"entrada aceita");
            synchronized(hostLock){
                a.comboEnabled=true;a.matchId="fila-host";a.startMatch();
                a.phase=Game.PH_FIGHT;host.beginMatchWait();host.broadcastState();
            }
            await(()->{synchronized(guestLock){return b.phase==Game.PH_FIGHT;}}, "primeiro estado");
            int rttWhileLocked, controlSize, batches, edgeCount;
            synchronized(hostLock){
                // O RTT antigo esperava a trava do host. Agora PONG volta
                // antes de sair deste synchronized, mesmo sob bloqueio longo.
                synchronized(guestLock){guest.sendPing(false);}
                await(()->guest.latencyMs()>=0,"PONG durante stateLock do host");
                rttWhileLocked=guest.latencyMs();
                check(rttWhileLocked<250,"RTT do enlace não inclui trava: "+rttWhileLocked);
                int statesBefore; synchronized(guestLock){statesBefore=cb.states;}
                for(int i=0;i<160;i++){
                    synchronized(guestLock){guest.sendInput(i%2==0?1:-1,0,false,false,false,false);}
                    if(i%8==0)Thread.sleep(2);
                }
                long p1Seq;
                synchronized(guestLock){
                    guest.sendInput(.2f,.1f,true,false,false,false);
                    p1Seq=field(Net.class,"txInputSeq").getLong(guest);
                    guest.sendInput(.3f,.1f,false,true,false,false);
                    guest.sendInput(.25f,-.5f,false,false,true,false);
                    // Vários heartbeats idênticos não escondem a espera.
                    for(int i=0;i<6;i++)guest.sendInput(.25f,-.5f,false,false,false,false);
                    sendRaw((DatagramSocket)field(Net.class,"socket").get(guest),room.port,
                        "SMASH1|INPUT|1|-1|0|1|0|fila-host|0|0|"+p1Seq+"|"+b.round);
                }
                Thread.sleep(220);
                check(a.robots[1].jx==0&&!a.robots[1].wantP1,"a simulação ainda está bloqueada");
                synchronized(guestLock){check(cb.states==statesBefore,"ping normal sem STATE extra");}
                Object session=field(Net.class,"hostSession").get(host);
                Collection<?> controls=(Collection<?>)field(session.getClass(),"controls").get(session);
                synchronized(controls){
                    controlSize=controls.size();
                    List<?>[] pending=(List<?>[])field(session.getClass(),"inputs").get(session);
                    batches=pending[1].size();
                    check(batches==1,"fila coalescida em um lote para o piloto");
                    Object batch=pending[1].get(0);
                    Collection<?> edges=(Collection<?>)field(batch.getClass(),"edges").get(batch);
                    edgeCount=edges.size();
                    check(edgeCount==3,"arestas de poderes únicas e deduplicadas");
                    check(controlSize<=64,"fila de controle limitada");
                }
                // Pacotes de origem não reconhecida jamais recebem resposta.
                try(DatagramSocket outsider=new DatagramSocket()){
                    outsider.setSoTimeout(150);
                    sendRaw(outsider,room.port,"SMASH1|PING|1|1234|0|0");
                    boolean got=false;
                    try{outsider.receive(new DatagramPacket(new byte[128],128));got=true;}
                    catch(SocketTimeoutException expected){}
                    check(!got,"PING só responde endpoint conhecido");
                }
            }
            long start=System.nanoTime();
            await(()->x(a,hostLock)==.25f,"última direção aplicada sem backlog");
            long apply=(System.nanoTime()-start)/1_000_000L;
            synchronized(hostLock){
                Game.Robot r=a.robots[1];
                check(r.jx==.25f&&r.jy==-.5f,"direção recente prevalece");
                check(r.wantP1&&r.wantP2&&r.wantP3&&!r.wantP4,"preserva cada poder recente");
                check(apply<250,"aplica lote imediatamente");
                check(host.processingDelayMs()>=200,"mede espera real em stateLock: "+host.processingDelayMs());
                // Limpa somente as flags para poder demonstrar que um pacote
                // duplicado tardio não repete o efeito.
                r.wantP1=r.wantP2=r.wantP3=false;
            }
            synchronized(guestLock){guest.sendPing(false);}
            await(()->guest.processingDelayMs()>=200,"PONG comunica atraso do host ao convidado");
            int reported=guest.processingDelayMs();
            synchronized(hostLock){
                // Round seguinte: o cliente ainda está no round antigo.
                a.round++;
                synchronized(guestLock){guest.sendInput(-1,0,false,false,true,false);}
                Thread.sleep(60);
            }
            Thread.sleep(70);
            synchronized(hostLock){
                check(a.robots[1].jx==.25f&&!a.robots[1].wantP3,"round velho não aplica direção/poder");
                host.broadcastState();
            }
            await(()->{synchronized(guestLock){return b.round==a.round;}},"novo round sincronizado");
            synchronized(guestLock){guest.sendInput(-.5f,0,false,false,false,false);}
            await(()->x(a,hostLock)==-.5f,"comando novo round");
            // Uma conexão nova com o mesmo ID não herda entrada enfileirada
            // nem janela de sequências da conexão anterior.
            synchronized(hostLock){
                synchronized(guestLock){
                    guest.sendInput(1,0,false,false,false,true);
                    Thread.sleep(30);
                    guest.stop();
                    check(guest.joinRoom(room,"Guest",1),"reconecta");
                }
                Thread.sleep(80);
            }
            await(()->guest.mySlot==1,"reconexão aceita");
            synchronized(hostLock){host.broadcastState();}
            await(()->{synchronized(guestLock){return b.round==a.round;}}, "snap da reconexão");
            synchronized(guestLock){guest.sendInput(.75f,0,false,false,false,false);}
            await(()->x(a,hostLock)==.75f,"nova conexão aceita seq baixa");
            synchronized(hostLock){check(!a.robots[1].wantP4,"poder da sessão encerrada não herda");}
            System.out.println("Host bloqueado: RTT de enlace "+rttWhileLocked+" ms; fila medida "+reported+" ms; "+batches+" lote, "+edgeCount+" poderes; última direção "+apply+" ms após liberar");
            System.out.println("OK - fila de entrada limitada, PING independente, atraso da aplicação, round e reconexão");
        }finally{
            synchronized(guestLock){guest.stop();}
            synchronized(hostLock){host.stop();}
        }
    }
}
