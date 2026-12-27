package com.bruno.smash;
public class CountdownRegression {
    static void check(boolean pass,String text){if(!pass)throw new AssertionError(text);}
    public static void main(String[] args){
        for(int t=0;t<4;t++){
            Game g=new Game();g.addPlayer("Jogador",t,false);g.addPlayer("Oponente",0,false);
            g.startMatch();g.obstacles.clear();
            Game.Robot r=g.robots[0];
            r.x=r.rx=500;r.y=r.ry=500;r.angle=r.rangle=0;
            g.robots[1].x=g.robots[1].rx=1300;g.robots[1].y=g.robots[1].ry=500;
            g.phaseTimer=.2f;
            g.setInput(0,1,0,true,true,true);
            check(r.jx==1&&!r.wantP1&&!r.wantP2&&!r.wantP3,"só direção na contagem");
            g.update(.1f);
            check(r.x==500&&r.y==500&&r.vx==0&&r.angle==0&&g.phase==Game.PH_COUNTDOWN,"imóvel");
            g.update(.1f);
            check(r.x==500&&r.y==500&&g.phase==Game.PH_FIGHT,"imóvel até zero");
            g.update(.02f);
            check(r.x>500&&r.vx>0&&r.cd1<=0&&r.cd2<=0&&r.cd3<=0,"anda sem novo toque nem dispara automaticamente");
            check(Game.POWER_NAMES[t].length==3,"só três poderes");
            // Soltar enquanto ainda conta não deixa entrada presa.
            g.startMatch();g.obstacles.clear();r=g.robots[0];
            r.x=r.rx=500;r.y=r.ry=500;
            g.phaseTimer=.1f;
            g.setInput(0,1,0,false,false,false);g.update(.04f);
            g.setInput(0,0,0,false,false,false);g.update(.06f);g.update(.02f);g.update(.02f);
            check(r.x==500&&r.y==500&&r.vx==0,"soltar cancela movimento");
        }
        System.out.println("OK - quatro robôs, três poderes, direção antes da largada e liberação no primeiro tick");
    }
}
