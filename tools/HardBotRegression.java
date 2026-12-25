package com.bruno.smash;

import java.lang.reflect.Field;
import java.util.Random;

/** Testa partidas reais da simulação, sem poderes, para isolar a navegação. */
public class HardBotRegression {
    private static void check(boolean b,String label){if(!b)throw new AssertionError(label);}
    private static Game scenario(Game.BotDifficulty difficulty,float sx,float sy,float tx,float ty,float vx,float vy,
                                 float[][] wheels) throws Exception {
        Game g=new Game();g.training=true;g.botDifficulty=difficulty;
        Field rnd=Game.class.getDeclaredField("rnd");rnd.setAccessible(true);((Random)rnd.get(g)).setSeed(7);
        g.addPlayer("Alvo",1,false);g.addPlayer("Bot",0,true);
        g.startRound();g.phase=Game.PH_FIGHT;
        Game.Robot t=g.robots[0],r=g.robots[1];
        r.x=sx;r.y=sy;r.vx=vx;r.vy=vy;
        t.x=tx;t.y=ty;
        for(Game.Robot b:g.robots)if(b!=null)b.cd1=b.cd2=b.cd3=100;
        for(float[] w:wheels)g.obstacles.add(new Game.Obstacle(Game.Obstacle.SPIKES,w[0],w[1]));
        return g;
    }
    private static void testRoute(String label,float sx,float sy,float tx,float ty,float vx,float vy,float[][] wheels) throws Exception {
        Game g=scenario(Game.BotDifficulty.HARD,sx,sy,tx,ty,vx,vy,wheels);
        Game.Robot bot=g.robots[1],target=g.robots[0];
        float safe=Float.POSITIVE_INFINITY, nearest=(float)Math.hypot(bot.x-target.x,bot.y-target.y);
        int hits=0;boolean reached=false;
        for(int i=0;i<600;i++){
            g.update(.02f);
            for(Game.Obstacle wheel:g.obstacles)
                safe=Math.min(safe,(float)Math.hypot(bot.x-wheel.x,bot.y-wheel.y));
            for(Game.Event e:g.events)if(e.code==Game.EV_HIT && e.slot==bot.slot && e.amount==12)hits++;
            g.events.clear();
            float dist=(float)Math.hypot(bot.x-target.x,bot.y-target.y);
            nearest=Math.min(nearest,dist);
            if(dist<145){reached=true;break;}
        }
        System.out.println(label+": min roda="+safe+" min alvo="+nearest+" hits="+hits+" chegou="+reached);
        check(hits==0 && safe>=bot.radius()+Game.Obstacle.SPIKE_RADIUS-.1f,label+": não colide com roda");
        check(reached,label+": contorna e alcança alvo");
    }

    public static void main(String[] args) throws Exception {
        testRoute("frontal",300,500,1300,500,0,0,new float[][]{{800,500}});
        testRoute("inércia",490,520,1250,510,450,-20,new float[][]{{800,500}});
        testRoute("diagonal",300,250,1300,750,0,0,new float[][]{{800,500}});
        testRoute("junto à borda",310,275,1300,275,0,0,new float[][]{{800,275}});
        testRoute("duas rodas",220,500,1370,500,0,0,new float[][]{{600,480},{950,580}});
        testRoute("três rodas",220,500,1370,500,0,0,new float[][]{{430,430},{785,560},{1140,490}});
        // Regressão determinística com layouts/velocidades variados da arena.
        Random random=new Random(9191);
        for(int n=0;n<150;n++) {
            float sy=220+random.nextInt(560),vx=random.nextInt(400),ty=220+random.nextInt(560);
            float[][] wheels=new float[1+n%3][2];
            for(int i=0;i<wheels.length;i++){
                wheels[i][0]=430+355*i+random.nextInt(31);
                wheels[i][1]=275+random.nextInt(451);
            }
            Game g=scenario(Game.BotDifficulty.HARD,220,sy,1380,ty,vx,0,wheels);
            Game.Robot bot=g.robots[1],target=g.robots[0];
            boolean reached=false;
            for(int frame=0;frame<800;frame++){
                g.update(.02f);
                for(Game.Obstacle o:g.obstacles)
                    check(Math.hypot(bot.x-o.x,bot.y-o.y)>116.1,"layout "+n+": roda");
                g.events.clear();
                if(Math.hypot(bot.x-target.x,bot.y-target.y)<145){reached=true;break;}
            }
            check(reached,"layout "+n+": perseguiu o alvo");
        }
        System.out.println("OK - 150 layouts variados sem colisão com espinhos e com perseguição");
        Game easy=scenario(Game.BotDifficulty.EASY,300,500,1300,500,0,0,new float[][]{{800,500}});
        float best=Float.POSITIVE_INFINITY;
        for(int i=0;i<260;i++){
            easy.update(.02f);
            best=Math.min(best,(float)Math.hypot(easy.robots[1].x-800,easy.robots[1].y-500));
            easy.events.clear();
        }
        check(best<145,"a rota inteligente é exclusiva do difícil");
        check(Game.BotDifficulty.HARD.thinkMin+Game.BotDifficulty.HARD.thinkVariation < Game.BotDifficulty.MEDIUM.thinkMin
            && Game.BotDifficulty.HARD.aimError<Game.BotDifficulty.MEDIUM.aimError,"difícil mais rápido e preciso");
        System.out.println("OK - desvio preditivo e rotas difíceis sem imunidade ou aumento de velocidade");
    }
}
