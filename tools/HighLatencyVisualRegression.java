package com.bruno.smash;

import java.util.ArrayDeque;

/** Reproduz um RTT de 128 ms simulado, como o reportado no celular,
 * sem pretender medir ou modificar o Wi-Fi físico. */
public final class HighLatencyVisualRegression {
    static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);}
    static Game setup(){
        Game g=new Game();g.powerupsEnabled=false;
        g.addPlayer("Guest",0,false);g.addPlayer("Host",1,false);
        g.startMatch();g.phase=Game.PH_FIGHT;
        Game.Robot r=g.robots[0],o=g.robots[1];
        r.x=r.rx=450;r.y=r.ry=400;r.angle=r.rangle=0;
        o.x=o.rx=1300;o.y=o.ry=800;
        return g;
    }
    static final class State {
        final float when,x,y,vx,vy,angle;
        State(float when,Game.Robot r){
            this.when=when;x=r.x;y=r.y;vx=r.vx;vy=r.vy;angle=r.angle;
        }
        void apply(Game.Robot r){r.x=x;r.y=y;r.vx=vx;r.vy=vy;r.angle=angle;}
    }
    public static void main(String[] args){
        Game host=setup(),client=setup();
        Game.Robot real=host.robots[0],render=client.robots[0];
        float origin=real.x,dt=1f/120f,network=.064f,processing=.020f,send=1f/30f;
        float t0=.25f,release=.9f;
        float nextSend=0,lastReceive=0,lastX=render.rx;
        float firstVisual=-1,firstHost=-1,maxOffset=0,maxBacktrack=0;
        ArrayDeque<State> packets=new ArrayDeque<>();
        for(int frame=0;frame<420;frame++){
            float t=frame*dt;
            float jx=t>=t0&&t<release?1:0;
            float actualInput=t>=t0+network+processing&&t<release+network+processing?1:0;
            host.setInput(0,actualInput,0,false,false,false,false);
            host.update(dt);
            if(real.x>origin+.2f&&firstHost<0)firstHost=t;
            while(nextSend<=t+.0001f){
                packets.addLast(new State(nextSend+network,real));nextSend+=send;
            }
            while(!packets.isEmpty()&&packets.peekFirst().when<=t+.0001f){
                State s=packets.removeFirst();s.apply(render);lastReceive=s.when;
            }
            float authoritativeX=render.x,hp=render.hp;
            client.updateClientVisualPose(dt,Math.max(0,Math.round((t-lastReceive)*1000)),128,20,0,jx,0);
            check(render.x==authoritativeX&&render.hp==hp,"predição não altera autoridade");
            maxOffset=Math.max(maxOffset,Math.abs(render.rx-render.x));
            if(t>=t0&&t<release)maxBacktrack=Math.max(maxBacktrack,lastX-render.rx);
            if(t>=t0&&render.rx>origin+.2f&&firstVisual<0)firstVisual=t;
            lastX=render.rx;
        }
        check(firstVisual>=0&&firstHost>=0&&firstVisual<firstHost,"feedback visual anterior ao comando chegar ao host");
        check(maxOffset<=65.1f,"previsão não extrapola a distância permitida");
        check(maxBacktrack<1.5f,"sem recuo perceptível ao receber snapshots antigos enquanto mantém a direção");
        check(Math.abs(render.rx-real.x)<3,"reconciliação após soltar");
        // Teleporte/novo round reinicia a velocidade visual persistente.
        render.x=render.rx=500;render.y=render.ry=500;render.vx=render.vy=0;render.resetVisualPrediction=true;
        client.phase=Game.PH_COUNTDOWN;
        client.updateClientVisualPose(.016f,1,128,0,0,1,0);
        check(render.rx==500&&render.ry==500,"contagem não antecipa deslocamento");
        System.out.printf(java.util.Locale.US,"RTT128ms + fila20ms simulados: movimento visual %.1fms antes do host; offset máximo %.1f; recuo %.3f%n",
            (firstHost-firstVisual)*1000,maxOffset,maxBacktrack);
        System.out.println("OK previsão local contínua, limitada e reconciliada");
    }
}
