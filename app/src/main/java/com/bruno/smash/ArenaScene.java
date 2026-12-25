package com.bruno.smash;

/** Immutable visual snapshot; no networking, collision or simulation logic on the render thread. */
final class ArenaScene {
    final int width,height;
    final float scale,offsetX,offsetY,time;
    // x,z,angle,type,slot,flash,saw,shield,hammer age (negative=not swinging).
    final float[] robots, obstacles, mines, shots, wrecks, powerups;
    ArenaScene(Game game,int width,int height,float scale,float ox,float oy,float time,
               float[] wrecks) {
        this.width=width; this.height=height; this.scale=scale; offsetX=ox; offsetY=oy; this.time=time;
        this.wrecks=wrecks;
        int alive=0;
        for (Game.Robot r:game.robots) if(r!=null&&r.alive) alive++;
        robots=new float[alive*9];
        int k=0;
        for (Game.Robot r:game.robots) if(r!=null&&r.alive) {
            robots[k++]=r.rx;robots[k++]=r.ry;robots[k++]=r.rangle;robots[k++]=r.type;
            robots[k++]=r.slot;robots[k++]=r.hitFlash;robots[k++]=r.sawTime;
            robots[k++]=r.shieldTime;robots[k++]=r.hammerAge;
        }
        obstacles=new float[game.obstacles.size()*4];k=0;
        for(Game.Obstacle o:game.obstacles) {
            obstacles[k++]=o.x;obstacles[k++]=o.y;obstacles[k++]=o.type;obstacles[k++]=o.timer;
        }
        mines=new float[game.mines.size()*4];k=0;
        for(Game.Mine m:game.mines) {
            mines[k++]=m.x;mines[k++]=m.y;mines[k++]=m.owner;mines[k++]=m.armTime;
        }
        powerups=new float[game.powerups.size()*4];k=0;
        for(Game.Powerup item:game.powerups){
            powerups[k++]=item.x;powerups[k++]=item.y;powerups[k++]=item.type;powerups[k++]=item.life;
        }
        shots=new float[game.projectiles.size()*4];k=0;
        for(Game.Projectile p:game.projectiles) {
            shots[k++]=p.x;shots[k++]=p.y;shots[k++]=p.angle;shots[k++]=p.owner;
        }
    }
}
