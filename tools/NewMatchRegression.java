package com.bruno.smash;

import java.lang.reflect.*;
import java.util.*;
public class NewMatchRegression {
    static void check(boolean b,String s){if(!b)throw new AssertionError(s);}
    static void eq(float a,float b,String s){check(Math.abs(a-b)<.015f,s+" "+a+" != "+b);}
    static Game setup(boolean bots) {
        Game g=new Game();g.training=bots;g.powerupsEnabled=true;
        for(int t=0;t<4;t++)g.addPlayer("R"+t,t,bots&&t>0);
        check(g.startMatch(),"start");g.phase=Game.PH_FIGHT;return g;
    }
    static void place(Game g,int kind,Game.Robot r){
        g.powerups.clear();g.powerups.add(new Game.Powerup(kind,r.x,r.y,Game.Powerup.LIFETIME));
    }
    public static void main(String[] args)throws Exception {
        Game g=setup(true);
        for(int i=0;i<4;i++)eq(g.robots[i].hp,Game.TYPE_HP[i]*(i==0?1:2),"HP por slot");
        g.startRound();eq(g.robots[3].hp,2*Game.TYPE_HP[3],"HP duplo no próximo round");
        for(int h=0;h<4;h++){
            Game t=new Game();t.training=true;t.addPlayer("H",h,false);t.addPlayer("B",h,true);t.startMatch();
            eq(t.robots[0].hp,Game.TYPE_HP[h],"humano normal");eq(t.robots[1].hp,2*Game.TYPE_HP[h],"bot dobro");
        }
        Game room=new Game();room.addPlayer("H",0,false);room.fillBots=true;
        check(!room.startMatch(),"solo multiplayer bloqueado");
        room.addPlayer("Outro",1,false);room.startPreparation();room.players[1].connected=false;
        room.phaseTimer=0;check(room.updatePreparation(.1f)==Game.PREP_CANCELA&&!room.startMatch(),"desconectou na preparação");
        check(Game.championOf(new int[]{2,0},2,5)==-1,"MD5 joga terceira");
        check(Game.championOf(new int[]{3,0},3,5)==0,"MD5 3 a 0");
        check(Game.championOf(new int[]{3,3,0,0},6,5)==-1,"MD5 empate prolonga");
        check(Game.championOf(new int[]{3,4,0,0},7,5)==1,"MD5 desempate");
        g=setup(false);Game.Robot collector=g.robots[0];float hp=collector.hp;
        place(g,Game.Powerup.LIGHTNING,collector);g.update(.016f);
        eq(collector.hp,hp,"coletor imune ao raio");
        for(int i=1;i<4;i++)eq(g.robots[i].hp,g.robots[i].maxHp-Game.Powerup.LIGHTNING_DAMAGE,"raio em todos");
        check(g.events.stream().filter(e->e.code==Game.EV_LIGHTNING_STRIKE).count()==3,"três descargas");
        g.robots[2].pickupShield=18;g.robots[2].pickupShieldTime=5;
        float before=g.robots[2].hp;place(g,Game.Powerup.LIGHTNING,collector);g.update(.016f);
        eq(g.robots[2].hp,before-Game.Powerup.LIGHTNING_DAMAGE*(1-Game.Powerup.SHIELD_MITIGATION),"respeita escudo");
        // A lentidão não atinge o coletor, não retira HP e não impede comandos.
        place(g,Game.Powerup.SLOW,collector);g.update(.016f);
        eq(collector.slowTime,0,"coletor não fica lento");
        for(int i=1;i<4;i++)eq(g.robots[i].slowTime,4,"quatro segundos");
        float slowHp=g.robots[1].hp;g.robots[1].x=500;g.robots[1].y=500;
        g.setInput(1,1,0,false,false);for(int i=0;i<16;i++)g.update(.05f);
        check(g.robots[1].vx>0&&g.robots[1].vx<=Game.TYPE_SPEED[1]*1.55f*Game.Powerup.SLOW_FACTOR+.01f,"velocidade reduzida mas ainda anda");
        eq(g.robots[1].hp,slowHp,"sem dano de lentidão");
        g.setInput(1,0,0,false,false);for(int i=0;i<67;i++)g.update(.05f);
        eq(g.robots[1].slowTime,0,"expira exatamente após quatro segundos");
        g.startRound();for(Game.Robot r:g.robots)eq(r.slowTime,0,"novo round sem lentidão");
        g=setup(false);for(int i=1;i<4;i++)g.robots[i].hp=5;
        place(g,Game.Powerup.LIGHTNING,g.robots[0]);g.update(.016f);
        check(g.phase==Game.PH_ROUND_END&&g.roundWinner==0,"raio finaliza round no mesmo tick");
        // Sorteio real, com delays independentes por item e bot.
        g=setup(true);Method spawn=Game.class.getDeclaredMethod("spawnPowerup");spawn.setAccessible(true);
        Method ai=Game.class.getDeclaredMethod("aiControl",Game.Robot.class,float.class);ai.setAccessible(true);
        Set<Integer> delays=new HashSet<>();
        for(int n=0;n<80;n++){
            Game.Powerup item=(Game.Powerup)spawn.invoke(g);check(item!=null,"item criado");
            for(int i=1;i<4;i++){
                float d=item.noticeDelay[i];check(d>=0&&d<2,"delay 0..2s");delays.add((int)(d*100));
            }
        }
        check(delays.size()>100,"variabilidade individual e por aparecimento");
        Game.Powerup item=new Game.Powerup(Game.Powerup.SLOW,800,500,6);
        item.noticeDelay[1]=.25f;item.noticeDelay[2]=1f;item.noticeDelay[3]=1.9f;
        g.powerups.add(item);
        for(int i=1;i<4;i++)ai.invoke(g,g.robots[i],.01f);
        check(!item.noticed[1]&&!item.noticed[2]&&!item.noticed[3],"sem corrida imediata");
        item.life=5.7f;for(int i=1;i<4;i++)ai.invoke(g,g.robots[i],.01f);
        check(item.noticed[1]&&!item.noticed[2]&&!item.noticed[3],"primeiro bot percebe sozinho");
        item.life=4.95f;for(int i=1;i<4;i++)ai.invoke(g,g.robots[i],.01f);
        check(item.noticed[2]&&!item.noticed[3],"segundo percebe individualmente");
        item.life=4.05f;ai.invoke(g,g.robots[3],.01f);check(item.noticed[3],"último percebe em dois segundos");
        System.out.println("OK - dois humanos, HP duplo, MD5, raio, lentidão, percepção individual");
    }
}
