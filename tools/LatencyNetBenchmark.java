package com.bruno.smash;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;

/** Microbenchmark do snapshot LAN de quatro robôs com efeitos simultâneos.
 *  Opcionalmente compile Net.java da versão anterior renomeada NetBaseline
 *  e passe "com.bruno.smash.NetBaseline" ao executar este teste.
 *  Mede serialização + UTF-8; não mede a rede Wi-Fi nem FPS. */
public final class LatencyNetBenchmark {
    private static volatile int sink;
    static Game scene(){
        Game g=new Game();g.obstaclesEnabled=false;g.comboEnabled=true;
        for(int i=0;i<4;i++)g.addPlayer("Jogador "+i,i,false);
        g.matchId="12345678901234567890123456789012";g.startMatch();g.phase=Game.PH_FIGHT;
        g.phaseTimer=0;
        for(int i=0;i<4;i++){
            Game.Robot r=g.robots[i];r.x+=13.37f*i;r.y+=27.61f*i;
            r.vx=313.6f-i*107.24f;r.vy=-51.5f+i*63.17f;
            r.angle=.32f+i*.765432f;r.cd1=3.4f-i*.3f;r.cd2=1.28f+i*.75f;
            r.cd3=3.7f;r.cd4=17.71f;r.hp-=12.6f*i;
            Game.Projectile proj=new Game.Projectile();
            proj.x=500.23f+i*60.57f;proj.y=300.52f+i*31.97f;proj.angle=i*.765432f;proj.owner=i;
            g.projectiles.add(proj);
            Game.Mine m=new Game.Mine();m.x=100+i*230.62f;m.y=750.34f-i*30.8f;m.owner=i;
            g.mines.add(m);
        }
        g.obstaclesEnabled=true;
        g.obstacles.add(new Game.Obstacle(Game.Obstacle.FIRE,730,580));
        g.powerupsEnabled=true;g.powerups.add(new Game.Powerup(Game.Powerup.HEALTH,1130,600,4.22f));
        for(int i=0;i<8;i++)g.events.add(new Game.Event(Game.EV_DAMAGE,440.37f+i*71.99f,610.51f-i*37.64f,11.98f,i%4));
        return g;
    }
    static double run(Object net,int n,String label)throws Exception{
        Method state=net.getClass().getDeclaredMethod("stateMessage");state.setAccessible(true);
        int length=0;
        for(int i=0;i<800;i++)sink^=((String)state.invoke(net)).getBytes(StandardCharsets.UTF_8).length;
        long start=System.nanoTime();
        for(int i=0;i<n;i++){
            byte[] data=((String)state.invoke(net)).getBytes(StandardCharsets.UTF_8);
            length=data.length;sink^=length;
        }
        double us=(System.nanoTime()-start)/1000.0/n;
        System.out.printf(java.util.Locale.US,"%s: %.2f us/snapshot, %d bytes (%d amostras)%n",label,us,length,n);
        return us;
    }
    public static void main(String[] args)throws Exception{
        Net fast=new Net(scene(),new Regression(),new Object(),new Score());
        // Listener nulo basta para medir o método de serialização privado.
        if(args.length>0){
            Class<?> baseline=Class.forName(args[0]);
            Class<?> listener=Class.forName(args[0]+"$Listener");
            Constructor<?> ctor=baseline.getConstructor(Game.class,listener,Object.class,Score.class);
            Object old=ctor.newInstance(scene(),null,new Object(),new Score());
            double before=run(old,4000,"3.4");
            double after=run(fast,12000,"3.5");
            System.out.printf(java.util.Locale.US,"Aceleração de serialização aproximada: %.1fx%n",before/after);
        }else run(fast,12000,"snapshot atual");
    }
}
