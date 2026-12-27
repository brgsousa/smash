package com.bruno.smash;

import android.view.MotionEvent;
import android.graphics.RectF;
import javax.swing.SwingUtilities;
import java.nio.file.Files;

/** Executado com o adaptador de desktop no modo toque (ver test-touch-countdown.sh). */
public class TouchCountdownRegression extends DesktopRegression {
    static void touch(int action,int id,float x,float y) {
        panel.onTouchEvent(new MotionEvent(x,y,action,id));
    }
    static RectF hitbox(String name) throws Exception {
        var f=panel.getClass().getDeclaredField(name); f.setAccessible(true);
        return (RectF)f.get(panel);
    }
    static void touchTest() throws Exception {
        app=new MainActivity();
        app.prefs.edit().putBoolean("nome_escolhido",true).putBoolean("mudo",true).apply();
        app.initialize();panel=app.surface;panel.setSize(960,540);
        synchronized(get("stateLock")){
            render(null);
            click(.5,.73,1);
            render(null);
            check((boolean)get("trainPowerups") && !(boolean)get("trainCombo"),
                "treino: power-ups padrão ligados, COMBO desligado");
            click(.86,.661,1);
            check((boolean)get("trainCombo"), "interruptor combo separado");
            click(.5,.905,1);
            Game game=(Game)get("game");
            check(game.phase==Game.PH_COUNTDOWN && game.comboEnabled && game.powerupsEnabled,"tela real na contagem e opções");
            render(null);
            Game.Robot r=game.robots[0];
            float x=r.x,y=r.y;
            // Tocar e arrastar o analógico ainda com a contagem na tela.
            touch(MotionEvent.ACTION_DOWN,4,130,405);
            touch(MotionEvent.ACTION_MOVE,4,210,405);
            check((float)get("joyX")>.8f,"direcional responde ao dedo durante contagem");
            // Um segundo dedo em um botão de poder não dispara nem enfileira.
            touch(MotionEvent.ACTION_POINTER_DOWN,5,795,465);
            RectF combo=hitbox("p4Rect");
            touch(MotionEvent.ACTION_POINTER_DOWN,8,combo.centerX(),combo.centerY());
            check(!(boolean)get("pressP1")&&!(boolean)get("pressP2")&&!(boolean)get("pressP3")&&!(boolean)get("pressP4"),"poderes bloqueados");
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
            render(null);
            float small=hitbox("p1Rect").width;
            panel.setSize(1920,1080);
            render("tablet-combo");
            combo=hitbox("p4Rect");
            check(combo.width>0 && combo.centerX()>960 && combo.centerY()<1080,"combo visível e acessível");
            check(hitbox("p1Rect").width/1080f<small/540f*.8f,"botões proporcionalmente menores em tela grande");
            touch(MotionEvent.ACTION_DOWN,9,combo.centerX(),combo.centerY());
            check((boolean)get("pressP4"),"toque aciona COMBO na caixa desenhada");
            touch(MotionEvent.ACTION_UP,9,combo.centerX(),combo.centerY());
            // Desligar a partida remove o botão e impede qualquer toque no lugar antigo.
            game.comboEnabled=false;
            var f=MainActivity.class.getDeclaredField("pressP4");f.setAccessible(true);f.setBoolean(app,false);
            float cx=combo.centerX(),cy=combo.centerY();
            render("tablet-sem-combo");
            check(hitbox("p4Rect").width==0,"combo removido");
            touch(MotionEvent.ACTION_DOWN,10,cx,cy);
            check(!(boolean)get("pressP4"),"toque em botão ausente não dispara");
            touch(MotionEvent.ACTION_UP,10,cx,cy);
            touch(MotionEvent.ACTION_DOWN,11,130,950);
            touch(MotionEvent.ACTION_MOVE,11,210,950);
            check((float)get("joyX")>.9f,"joystick em tela grande também usa escala reduzida");
            touch(MotionEvent.ACTION_UP,11,210,950);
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
