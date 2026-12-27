package com.bruno.smash;

/** Tests visual latency compensation without a network, clock skew,
 * or physical Android. Real UDP/protocol covered by LatencyNetRegression. */
public final class ClientVisualRegression {
    static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);}
    static Game setup(){
        Game g=new Game();g.powerupsEnabled=false;
        g.addPlayer("Host",0,false);g.addPlayer("Client",1,false);
        g.startMatch();g.phase=Game.PH_FIGHT;
        Game.Robot r=g.robots[0],o=g.robots[1];
        r.x=r.rx=450;r.y=r.ry=400;r.angle=r.rangle=0;
        o.x=o.rx=1300;o.y=o.ry=800;
        return g;
    }
    static void checkPrediction(){
        Game g=setup();Game.Robot r=g.robots[0];
        // Input is felt before a new host state. The visual transform is
        // intentionally separate from real position/velocity and power rules.
        float x=r.x,y=r.y,hp=r.hp;
        for(int i=0;i<6;i++)g.updateClientVisualPose(1f/60f,10+i*16,60,0,1,0);
        check(r.rx>x+3,"joystick previsto antes do próximo snapshot");
        check(r.x==x&&r.y==y&&r.hp==hp&&r.vx==0&&r.cd1==0,"sem alterar simulação autoritativa");
        check(r.rx-x<=65,"previsão limitada");
        // Countdown cannot be predicted away; robot remains at the spawn.
        g.phase=Game.PH_COUNTDOWN;
        g.updateClientVisualPose(.016f,40,80,0,1,0);
        check(r.rx==x&&r.ry==y,"contagem imóvel");
        g.phase=Game.PH_FIGHT;
        r.stunTime=1f;g.updateClientVisualPose(.04f,100,80,0,1,0);
        check(r.rx==x,"atordoado não recebe previsão de direção");
        r.stunTime=0;r.hammerAge=.1f;g.updateClientVisualPose(.04f,100,80,0,1,0);
        check(r.rx==x,"preparação do martelo bloqueia movimento previsto");
        r.hammerAge=-1;
        // Wall and robot/obstacle constraints, even at very high RTT.
        r.x=r.rx=Game.ARENA_W-Game.WALL-r.radius()-5;r.vx=550;
        g.updateClientVisualPose(.05f,2000,2000,0,1,0);
        check(r.rx<=Game.ARENA_W-Game.WALL-r.radius(),"parede");
        r.x=r.rx=500;r.y=r.ry=400;r.vx=320;
        Game.Robot o=g.robots[1];o.x=o.rx=r.x+r.radius()+o.radius()+4;o.y=o.ry=r.y;
        g.updateClientVisualPose(.05f,100,70,0,1,0);
        check(r.rx==r.x,"não antecipa sobre o outro robô");
        o.x=o.rx=1300;o.y=o.ry=800;
        g.obstacles.add(new Game.Obstacle(Game.Obstacle.SPIKES,r.x+Game.Obstacle.SPIKE_RADIUS+r.radius()+4,r.y));
        g.updateClientVisualPose(.05f,100,100,0,1,0);
        check(r.rx==r.x,"não prevê para dentro da roda");
        g.obstacles.clear();
        r.vx=350;
        for(int i=0;i<60;i++)g.updateClientVisualPose(.016f,900,1000,-1,0,0);
        check(r.rx-r.x<=65,"sem deriva mesmo com estado atrasado");
        g.updateClientVisualPose(.016f,-1,-1,0,1,0);
        check(r.rx==r.x,"sem snapshot, não inventa estado");
    }

    static void compare(){
        // Same 30-Hz snapshots and 30-ms one-way delay for both methods.
        // The old smoothing was f=dt*14; measure error vs true moving robot.
        Game g=setup();Game.Robot r=g.robots[0];
        final float speed=250,origin=350,dt=1f/120f,send=1f/30f,oneWay=.030f;
        r.x=r.rx=origin;r.vx=speed;
        float old=origin,lastDelivery=0,nextSnapshot=0;
        double oldError=0,newError=0;int n=0;
        for(int frame=1;frame<=420;frame++){
            float t=frame*dt;
            while(nextSnapshot+oneWay<=t+.000001f){
                r.x=origin+speed*nextSnapshot;
                lastDelivery=nextSnapshot+oneWay;nextSnapshot+=send;
            }
            old+=(r.x-old)*Math.min(1,dt*14f);
            g.updateClientVisualPose(dt,Math.max(0,Math.round((t-lastDelivery)*1000)),60,-1,0,0);
            float truth=origin+speed*t;
            if(t>.35f){oldError+=Math.abs(truth-old);newError+=Math.abs(truth-r.rx);n++;}
        }
        double oldLag=oldError/n/speed*1000,newLag=newError/n/speed*1000;
        System.out.printf(java.util.Locale.US,"Visual simulado, RTT 60ms, 30Hz: erro temporal aparente antigo %.1fms, novo %.1fms%n",oldLag,newLag);
        check(newLag<oldLag*.5,"redução mensurável do atraso visual");
    }
    public static void main(String[] args){checkPrediction();compare();System.out.println("OK previsão local limitada, sem interferir na simulação");}
}
