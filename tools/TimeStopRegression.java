package com.bruno.smash;

/** Duração, física, relógios e independência dos poderes de todos os robôs. */
public class TimeStopRegression {
    private static void check(boolean okay,String label){if(!okay)throw new AssertionError(label);}
    public static void main(String[] args) {
        Game g=new Game();
        g.addPlayer("Lançador",2,false);
        g.addPlayer("Martelo",1,false);
        g.addPlayer("Outro",2,false);
        g.powerupsEnabled=true;
        g.startRound(); g.phase=Game.PH_FIGHT;
        Game.Robot a=g.robots[0], b=g.robots[1], c=g.robots[2];
        b.vx=80; b.cd1=3; b.hammerAge=.1f; b.pickupShieldTime=4;
        b.pickupShield=12; c.cd2=4;
        Game.Obstacle fire=new Game.Obstacle(Game.Obstacle.FIRE,800,400);fire.timer=.5f;g.obstacles.add(fire);
        Game.Powerup item=new Game.Powerup(Game.Powerup.HEALTH,1100,500,4);g.powerups.add(item);
        g.setInput(1,1,0,true,false,false);
        g.setInput(2,0,1,false,false,false);
        g.setInput(0,1,0,true,true,true);
        float bx=b.x, by=b.y, cx=c.x, cy=c.y, ax=a.x;
        g.update(.02f);
        check(g.timeStopOwner==0 && g.timeStopLeft==Game.TIME_STOP_DURATION,"um único dono");
        check(a.x>ax && b.x==bx && b.y==by && c.x==cx && c.y==cy,"só dono anda");
        check(b.vx==80 && b.cd1==3 && b.hammerAge==.1f && b.pickupShieldTime==4 && c.cd2==4,"relógios e inércia congelados");
        check(!b.wantP1 && !c.wantP3 && c.cd3==0,"ataques de outros não disparam");
        check(g.projectiles.size()==1 && g.mines.size()==1,"mantém poderes existentes");
        Game.Projectile shot=g.projectiles.get(0);
        Game.Mine mine=g.mines.get(0);
        float px=shot.x, life=shot.life, arm=mine.armTime;
        for(int i=0;i<20;i++) {
            g.setInput(1,1,0,true,true,false);
            g.setInput(2,0,1,false,true,true);
            g.update(.1f);
        }
        check(g.timeStopped() && g.timeStopLeft<.51f && g.timeStopLeft>.49f,"duração");
        check(shot.x==px && shot.life==life && mine.armTime==arm && fire.timer==.5f && item.life==4,"arena e itens suspensos");
        check(b.x==bx && b.y==by && b.vx==80 && b.cd1==3,"posição fixa");
        check(!b.wantP1 && !b.wantP2 && !c.wantP3,"sem ataques acumulados");
        for(int i=0;i<6;i++)g.update(.1f);
        check(!g.timeStopped() && b.x!=bx && b.cd1<3 && item.life<4 && fire.timer<.5f,"retoma simulação");
        check(a.cd3>15 && a.cd3<18,"recarga");
        g.setInput(0,0,0,false,false,true);g.update(.01f);
        check(!g.timeStopped(),"recarga impede abuso");
        a.cd3=0;g.setInput(0,0,0,false,false,true);g.update(.01f);
        check(!g.timeStopped() && g.timeStopGrace>0,"sem cadeia de congelamentos");
        for(int i=0;i<16;i++)g.update(.1f);
        g.setInput(0,0,0,false,false,true);g.update(.01f);
        check(g.timeStopped(),"poder novamente");
        g.startRound();
        check(!g.timeStopped() && g.robots[0].cd3==0,"reset do round");
        g.phase=Game.PH_FIGHT;
        g.setInput(1,0,0,false,false,true);g.update(.01f);
        check(g.timeStopOwner==1,"Martelo também congela o tempo");
        g.startRound();g.phase=Game.PH_FIGHT;
        // A colisão não arrasta o robô congelado.
        a=g.robots[0];b=g.robots[1];
        a.x=500;a.y=500;a.vx=350;b.x=595;b.y=500;b.vx=-75;
        g.setInput(0,1,0,false,false,true);g.update(.05f);
        check(b.x==595 && b.y==500 && b.vx==-75 && a.x<=503,"contato sólido sem mover congelado");
        g.damage(a,1000,-1);g.update(.01f);check(!g.timeStopped(),"morte encerra a suspensão");
        for(int type=0;type<4;type++) {
            Game match=new Game();
            match.addPlayer("Dono",type,false);
            match.addPlayer("Adversário",1,false);
            match.startRound();match.phase=Game.PH_FIGHT;
            Game.Robot owner=match.robots[0],target=match.robots[1];
            owner.x=500;owner.y=500;owner.angle=0;
            target.x=615;target.y=500;target.vx=35;
            float hp=target.hp;
            match.setInput(0,0,0,true,false,true);
            for(int j=0;j<25;j++)match.update(.02f);
            check(match.timeStopOwner==0 && owner.cd3>17 && match.frozen(target),"poder para tipo "+type);
            check(target.x==615 && target.y==500 && target.vx==35,"inércia do congelado "+type);
            if(type!=2) check(target.hp<hp,"arma do dono continua funcionando "+type);
            else check(match.projectiles.size()==1,"projétil em suspensão");
        }
        Game both=new Game();
        for(int i=0;i<4;i++)both.addPlayer("R"+i,i,false);
        both.startRound();both.phase=Game.PH_FIGHT;
        for(int i=0;i<4;i++)both.setInput(i,0,0,false,false,true);
        both.update(.02f);
        int spent=0;for(Game.Robot r:both.robots)if(r.cd3>0)spent++;
        check(both.timeStopped() && spent==1,"ativação simultânea consome apenas a recarga do vencedor");
        int other=(both.timeStopOwner+1)%4;
        both.setInput(other,0,0,false,false,true);
        both.timeStopLeft=.01f;both.update(.02f);
        check(!both.timeStopped() && both.timeStopGrace>0 && both.robots[other].cd3==0,"sem ativação enfileirada");
        System.out.println("OK - tempo parado em todos os robôs, armas, relógios, recarga, intervalo, colisão, reset e morte");
    }
}
