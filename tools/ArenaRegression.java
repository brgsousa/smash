package com.bruno.smash;

/** Valida os buffers 3D e a independência entre simulação e renderização. */
public class ArenaRegression {
    static void check(boolean value,String label){if(!value)throw new AssertionError(label);}
    static void mesh(float[] a,int max,String name){
        check(a!=null&&a.length>0&&a.length%27==0,name+" formato");
        check(a.length/27<=max,name+" orçamento de triângulos");
        for(int i=0;i<a.length;i+=9){
            for(int j=0;j<9;j++) check(Float.isFinite(a[i+j]),name+" valor finito");
            float n=a[i+3]*a[i+3]+a[i+4]*a[i+4]+a[i+5]*a[i+5];
            check(Math.abs(1-n)<.02f,name+" normal");
            for(int j=6;j<9;j++) check(a[i+j]>=0&&a[i+j]<=1,name+" cor");
        }
    }
    public static void main(String[] args){
        mesh(ArenaModels.arena(),8000,"arena");
        for(int t=0;t<4;t++){
            mesh(ArenaModels.obstacle(t),1000,"obstáculo");
            mesh(ArenaModels.hammer(t),500,"martelo");
            for(int slot=0;slot<4;slot++){
                mesh(ArenaModels.robot(t,slot),1600,"robô");
                mesh(ArenaModels.wreck(t,slot),1600,"destroço");
                check(ArenaModels.robot(t,slot)==ArenaModels.robot(t,slot),"cache");
            }
        }
        for(int slot=0;slot<4;slot++) mesh(ArenaModels.mine(slot),500,"mina");
        mesh(ArenaModels.projectile(),400,"projétil");
        for(int i=0;i<2;i++) mesh(ArenaModels.powerup(i),400,"power-up");
        Game g=new Game();g.training=true;g.obstaclesEnabled=true;
        g.addPlayer("A",0,false);g.addPlayer("B",1,true);g.startMatch();
        g.powerups.add(new Game.Powerup(0,800,500,4));
        ArenaScene f=new ArenaScene(g,1280,720,.7f,80,10,0,new float[0]);
        check(f.robots.length==18&&f.obstacles.length>=4 && f.powerups.length==4 && f.powerups[3]==4,"snapshot");
        float x=f.robots[0];g.robots[0].rx+=100;
        check(f.robots[0]==x,"render não lê estado mutável");
        System.out.println("OK - malhas 3D, normais, cache, orçamento e snapshots");
    }
}
