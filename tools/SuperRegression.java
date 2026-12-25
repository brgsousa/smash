package com.bruno.smash;

/** Exercita habilidades reais, incluindo dano, recarga, deslocamento seguro e ausência de pausa. */
public class SuperRegression {
    static void check(boolean ok,String label){if(!ok)throw new AssertionError(label);}
    static Game setup(int type,float x,float y){
        Game g=new Game();g.addPlayer("Super",type,false);g.addPlayer("Alvo",0,false);
        g.startMatch();g.phase=Game.PH_FIGHT;
        Game.Robot r=g.robots[0],o=g.robots[1];
        r.x=r.rx=600;r.y=r.ry=500;r.angle=r.rangle=0;
        o.x=o.rx=x;o.y=o.ry=y;o.angle=o.rangle=0;
        return g;
    }
    static void superpower(Game g){g.setInput(0,0,0,false,false,true);g.update(.02f);}
    static void tick(Game g,float sec){for(int i=0;i<sec/.02f;i++)g.update(.02f);}
    public static void main(String[] args){
        Game g=setup(0,810,500);Game.Robot r=g.robots[0],o=g.robots[1];float hp=o.hp;
        superpower(g);check(o.hp==hp-12 && o.vx<0 && r.cd3==Game.CD3[0],"vórtice atrai e danifica");
        superpower(g);check(o.hp==hp-12,"recarga impede repetição");
        g=setup(0,1200,500);hp=g.robots[1].hp;superpower(g);check(g.robots[1].hp==hp,"alcance limitado");
        g=setup(1,1100,500);r=g.robots[0];superpower(g);hp=r.hp;
        g.damage(r,20,1);check(Math.abs(r.hp-(hp-7))<.001,"fortaleza reduz dano");
        tick(g,3.7f);hp=r.hp;g.damage(r,20,1);check(Math.abs(r.hp-(hp-20))<.001,"fortaleza expira");
        g=setup(2,1250,500);r=g.robots[0];superpower(g);check(Math.abs(r.x-900)<1 && r.cd3>10,"salto livre");
        g=setup(2,900,500);r=g.robots[0];g.obstacles.add(new Game.Obstacle(Game.Obstacle.SPIKES,750,500));
        superpower(g);check(r.x==600 && r.cd3==0,"salto bloqueado sem destino seguro");
        g=setup(2,1250,500);r=g.robots[0];g.obstacles.add(new Game.Obstacle(Game.Obstacle.SPIKES,900,500));
        superpower(g);check(r.x<765 && r.x>600,"salto encurta para evitar roda");
        g=setup(3,805,500);r=g.robots[0];o=g.robots[1];r.hp=60;hp=o.hp;
        superpower(g);check(r.hp==76 && o.hp==hp-22 && r.cd3>13,"dreno converte dano em vida");
        g=setup(3,1100,500);r=g.robots[0];r.hp=80;superpower(g);check(r.cd3==0 && r.hp==80,"dreno distante não consome");
        g=setup(3,805,500);r=g.robots[0];o=g.robots[1];r.hp=60;o.shieldTime=4;hp=o.hp;
        superpower(g);check(Math.abs(r.hp-67.7)<.01 && Math.abs(o.hp-(hp-7.7))<.01,"dreno respeita armadura");
        g=setup(1,1100,500);r=g.robots[0];r.stunTime=1;superpower(g);check(r.cd3==0,"atordoado não usa super");
        // Bots difíceis usam a habilidade em condições próprias de cada chassi.
        for(int t=0;t<4;t++){
            g=setup(t,800,500);r=g.robots[0];
            g.players[0].ai=true;g.training=true;g.botDifficulty=Game.BotDifficulty.HARD;
            r.cd1=r.cd2=100;r.hp=r.maxHp-20;
            if(t==2)r.angle=r.rangle=(float)Math.PI;
            java.lang.reflect.Field rng;
            try {rng=Game.class.getDeclaredField("rnd");rng.setAccessible(true);((java.util.Random)rng.get(g)).setSeed(7);}
            catch(Exception e){throw new AssertionError(e);}
            for(int k=0;k<20 && r.cd3<=0;k++){r.aiThink=0;g.update(.02f);}
            check(r.cd3>0,"bot usa "+Game.POWER_NAMES[t][2]);
        }
        for(int t=0;t<4;t++)check(Game.POWER_NAMES[t].length==3 && !Game.POWER_NAMES[t][2].equals("TEMPO"),"poder único sem tempo");
        System.out.println("OK - quatro superpoderes, dano, recarga, escudo, salto seguro e dreno");
    }
}
