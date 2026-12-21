package com.bruno.smash;

import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;

/** Testa as telas e os eventos de entrada em um perfil temporário, sem abrir janelas. */
public class DesktopRegression {
    static MainActivity app;
    static Platform.Surface panel;
    static Object get(String key) throws Exception {
        var f = MainActivity.class.getDeclaredField(key);
        f.setAccessible(true);
        return f.get(app);
    }
    static void check(boolean ok,String label) {
        if (!ok) throw new AssertionError(label);
    }
    static void render(String name) throws Exception {
        BufferedImage img = new BufferedImage(panel.getWidth(),panel.getHeight(),BufferedImage.TYPE_INT_RGB);
        var g = img.createGraphics();
        panel.paint(g);
        g.dispose();
        check(!(boolean)get("erroRegistradoNestaSessao"),"desenho de "+name);
        if (name!=null) {
            File dir = new File("build/desktop-tests");
            Files.createDirectories(dir.toPath());
            ImageIO.write(img,"png",new File(dir,name+".png"));
        }
    }
    static void click(double x,double y,int button) {
        var event = new MouseEvent(panel,MouseEvent.MOUSE_PRESSED,0,0,
            (int)(panel.getWidth()*x),(int)(panel.getHeight()*y),1,false,button);
        for (var listener:panel.getMouseListeners()) listener.mousePressed(event);
    }
    static void key(int key) {
        var event = new KeyEvent(panel,KeyEvent.KEY_PRESSED,0,0,key,KeyEvent.CHAR_UNDEFINED);
        for (var listener:panel.getKeyListeners()) listener.keyPressed(event);
    }
    static void test() throws Exception {
        app = new MainActivity();
        app.prefs.edit().putBoolean("nome_escolhido",true).putBoolean("mudo",true).apply();
        app.initialize();
        panel=app.surface;
        panel.setSize(960,540);
        synchronized (get("stateLock")) {
            render("menu");
            click(.5,.845,1);
            check(get("screen").toString().equals("SCORE"),"pontuação");
            render(null);
            app.back();
            render(null);
            click(.5,.73,1);
            render("treino");
            click(.375,.35,1);
            render(null);
            click(.5,.905,1);
            Game game=(Game)get("game");
            check(game.training && game.robots[0].type==1,"treino com martelo");
            render(null);
        }
        app.resumeGame();
        Thread.sleep(150);
        synchronized (get("stateLock")) {
            Game game=(Game)get("game");
            game.phase = Game.PH_FIGHT;
            panel.setSize(1280,720);
            render(null);
            key(KeyEvent.VK_D);
            key(KeyEvent.VK_W);
            key(KeyEvent.VK_J);
            click(.5,.5,3);
            check((float)get("joyX")>.7 && (float)get("joyY")<-.7,"WASD");
            check((boolean)get("pressP1") && (boolean)get("pressP2"),"J e mouse direito");
            for (var f:panel.getFocusListeners()) f.focusLost(new FocusEvent(panel,FocusEvent.FOCUS_LOST));
            check((float)get("joyX")==0 && (float)get("joyY")==0,"perda de foco");
        }
        Thread.sleep(170);
        synchronized (get("stateLock")) {
            Game.Robot r=((Game)get("game")).robots[0];
            check(r.cd1>0,"golpe");
            render("arena");
            click(.5,.5,1);
            key(KeyEvent.VK_K);
            check((boolean)get("pressP1") && (boolean)get("pressP2"),"K e mouse esquerdo");
            key(KeyEvent.VK_ESCAPE);
            check(get("screen").toString().equals("MENU"),"Esc");
        }
        app.closeGame();
    }
    public static void main(String[] args) throws Exception {
        System.setProperty("user.home",Files.createTempDirectory("smash-test").toString());
        SwingUtilities.invokeAndWait(() -> {
            try { test(); }
            catch (Throwable t) { t.printStackTrace(); System.exit(1); }
        });
        System.out.println("OK - menu, pontuação, treino, martelo, teclado, mouse, redimensionamento e Esc");
        System.exit(0);
    }
}
