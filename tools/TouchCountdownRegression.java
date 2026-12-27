package com.bruno.smash;

import android.view.MotionEvent;
import javax.swing.SwingUtilities;
import java.nio.file.Files;

/** Executado com o adaptador de desktop no modo toque (ver test-touch-countdown.sh). */
public class TouchCountdownRegression extends DesktopRegression {
    static void touch(int action,int id,float x,float y) {
        panel.onTouchEvent(new MotionEvent(x,y,action,id));
    }
    static void touchTest() throws Exception {
        app=new MainActivity();
        app.prefs.edit().putBoolean("nome_escolhido",true).putBoolean("mudo",true).apply();
        app.initialize();panel=app.surface;panel.setSize(960,540);
        synchronized(get("stateLock")){
            render(null);
            click(.5,.73,1);
            render(null);
            click(.5,.905,1);
            Game game=(Game)get("game");
            check(game.phase==Game.PH_COUNTDOWN,"tela real na contagem");
            render(null);
            Game.Robot r=game.robots[0];
            float x=r.x,y=r.y;
            // Tocar e arrastar o analógico ainda com a contagem na tela.
            touch(MotionEvent.ACTION_DOWN,4,130,405);
            touch(MotionEvent.ACTION_MOVE,4,210,405);
            check((float)get("joyX")>.8f,"direcional responde ao dedo durante contagem");
            // Um segundo dedo em um botão de poder não dispara nem enfileira.
            touch(MotionEvent.ACTION_POINTER_DOWN,5,795,465);
            check(!(boolean)get("pressP1")&&!(boolean)get("pressP2")&&!(boolean)get("pressP3"),"poderes bloqueados");
            game.setInput(0,(float)get("joyX"),(float)get("joyY"),false,false,false);
            game.phaseTimer=.08f;
            game.update(.04f);
            check(r.x==x&&r.y==y&&r.vx==0,"robô parado durante contagem");
            render("direcional-contagem");
            game.update(.05f);game.update(.02f);
            check(r.x>x,"robô anda assim que termina, dedo ainda pressionado");
            touch(MotionEvent.ACTION_UP,4,210,405);
            check((float)get("joyX")==0f,"soltar libera direcional");
            touch(MotionEvent.ACTION_DOWN,6,130,405);
            touch(MotionEvent.ACTION_MOVE,6,210,405);
            touch(MotionEvent.ACTION_CANCEL,7,210,405);
            check((float)get("joyX")==0f,"cancelamento não deixa direcional preso");
        }
        app.closeGame();
    }
    public static void main(String[] args)throws Exception {
        System.setProperty("user.home",Files.createTempDirectory("smash-touch-test").toString());
        SwingUtilities.invokeAndWait(()->{try{touchTest();}catch(Throwable e){e.printStackTrace();System.exit(1);}});
        System.out.println("OK - toque real da interface compartilhada durante contagem, largada e soltura");
        System.exit(0);
    }
}
