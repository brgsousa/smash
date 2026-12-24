package com.bruno.smash;

/** Exercita o golpe no tempo, o alcance frontal, esquiva, bloqueio e snapshot. */
public final class HammerRegression {
    static void check(boolean ok,String label){if(!ok)throw new AssertionError(label);}
    static Game setup(float x,float y){
        Game g=new Game();
        g.addPlayer("Martelo",1,false); g.addPlayer("Alvo",0,false);
        g.startMatch(); g.phase=Game.PH_FIGHT;
        Game.Robot r=g.robots[0], o=g.robots[1];
        r.x=r.rx=650; r.y=r.ry=500; r.angle=r.rangle=0;
        o.x=o.rx=x; o.y=o.ry=y; o.angle=o.rangle=0;
        return g;
    }
    static void ticks(Game g,int n){for(int i=0;i<n;i++)g.update(.02f);}
    static void start(Game g){g.setInput(0,0,0,true,false);ticks(g,1);}
    public static void main(String[] args){
        Game g=setup(770,500); Game.Robot r=g.robots[0], o=g.robots[1];
        float hp=o.hp; start(g); ticks(g,15);
        check(o.hp==hp && r.hammerAge>0 && r.hammerAge<Game.HAMMER_IMPACT,"sem dano durante preparação");
        ArenaScene snapshot=new ArenaScene(g,960,540,1,0,0,0,new float[0]);
        check(snapshot.robots[8]==r.hammerAge,"estado visual do golpe");
        ticks(g,9);
        check(Math.abs(o.hp-(hp-Game.HAMMER_DAMAGE))<.001f,"48 de dano frontal");
        check(g.events.stream().filter(e->e.code==Game.EV_HAMMER).count()==1,"um impacto");
        ticks(g,25);
        check(o.hp==hp-Game.HAMMER_DAMAGE && r.hammerAge<0,"dano único e retorno");
        for(float[] xy:new float[][]{{530,500},{650,625},{850,500}}){
            g=setup(xy[0],xy[1]);hp=g.robots[1].hp; start(g);ticks(g,30);
            check(g.robots[1].hp==hp,"não atinge atrás, ao lado ou longe");
        }
        g=setup(770,500);hp=g.robots[1].hp;start(g);ticks(g,7);
        g.robots[1].y=680; ticks(g,25);
        check(g.robots[1].hp==hp,"esquiva antes do impacto");
        g=setup(770,500);hp=g.robots[1].hp;start(g);g.robots[0].stunTime=.6f;ticks(g,30);
        check(g.robots[1].hp==hp,"EMP cancela preparação");
        check(Game.hammerPitch(-1)>1 && Game.hammerPitch(Game.HAMMER_IMPACT)<0 &&
            Game.hammerPitch(Game.HAMMER_DURATION)==Game.hammerPitch(-1),"movimento vertical");
        System.out.println("OK - preparação, dano frontal, esquiva, impacto único e animação");
    }
}
