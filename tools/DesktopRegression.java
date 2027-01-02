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
    static void checkDisplayScale() throws Exception {
        int w = panel.getWidth(), h = panel.getHeight();
        for (double scale : new double[]{1.25, 1.5, 1}) {
            int right = 12 + (int)(w*scale), bottom = 8 + (int)(h*scale);
            var img = new BufferedImage(right+1,bottom+1,BufferedImage.TYPE_INT_ARGB);
            var g = img.createGraphics();
            try {
                g.translate(12,8);
                g.scale(scale,scale);
                panel.paint(g);
            } finally { g.dispose(); }
            check(img.getRGB(11,8)==0 && img.getRGB(right,bottom-1)==0,"limites da janela");
            check(img.getRGB(12,8)!=0 && img.getRGB(right-1,bottom-1)!=0,"cobertura em escala "+scale);
            check(!(boolean)get("erroRegistradoNestaSessao"),"desenho em escala "+scale);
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
            checkDisplayScale();
            click(.5,.845,1);
            check(get("screen").toString().equals("SCORE"),"pontuação");
            render(null);
            app.back();
            render(null);
            click(.5,.5,1);
            render("lobby");
            Game room = (Game)get("game");
            check(room.obstaclesEnabled && room.powerupsEnabled && !room.fillBots && !room.comboEnabled,"padrão da sala LAN");
            click(.17,.778,1);
            check(!room.obstaclesEnabled && room.powerupsEnabled,"desativar obstáculos");
            click(.17,.778,1);
            click(.38,.778,1);
            check(!room.powerupsEnabled,"desativar power-ups");
            click(.38,.778,1);
            click(.62,.778,1);
            click(.86,.778,1);
            check(room.obstaclesEnabled && room.powerupsEnabled && room.fillBots && room.comboEnabled,"opções independentes da sala LAN");
            check(room.playerCount()==1,"bots não ocupam vagas no lobby");
            click(.875,.9,1);check(room.bestOf==5,"host escolhe melhor de 5");
            var netField = MainActivity.class.getDeclaredField("net");
            netField.setAccessible(true);
            Net net = (Net)netField.get(app);
            net.isHost=false; render("lobby-cliente");
            var buttonField = panel.getClass().getDeclaredField("btnIds");
            buttonField.setAccessible(true);
            java.util.List<?> lobbyButtons = (java.util.List<?>)buttonField.get(panel);
            check(!lobbyButtons.contains("obstaculos") && !lobbyButtons.contains("powerups")
                && !lobbyButtons.contains("preencherBots") && !lobbyButtons.contains("combo") && !lobbyButtons.contains("bestOf"),"opções do host somente leitura para cliente");
            net.isHost=true;
            room.addPlayer("Convidado",3,false).ready=true;
            render("prontos");
            click(.5,.908,1);
            check(room.phase==Game.PH_COUNTDOWN && room.bestOf==5 && !room.obstacles.isEmpty(),"pular preparação");
            check(room.playerCount()==4 && room.powerupsEnabled && room.comboEnabled && room.players[2].ai && room.players[3].ai,
                "preencher vagas ao começar");
            render("largada");
            app.back();
            render(null);
            click(.5,.5,1);
            render(null);
            Game solo=(Game)get("game");
            click(.5,.908,1);
            check(solo.phase==Game.PH_LOBBY,"sem bots, multiplayer aguarda outro humano");
            click(.62,.778,1);
            render("lobby-solo-bots");
            click(.5,.908,1);
            check(solo.phase==Game.PH_LOBBY && solo.playerCount()==1 && solo.connectedHumans()==1,
                "host sozinho não pode iniciar mesmo com bots");
            app.back();
            render(null);
            click(.5,.73,1);
            render("treino");
            check(get("trainDifficulty") == Game.BotDifficulty.MEDIUM, "médio padrão");
            check((boolean)get("trainObstacles"), "obstáculos ativos na entrada do treino");
            check((boolean)get("trainPowerups") && !(boolean)get("trainCombo"), "power-ups ligados, combo desligado no treino novo");
            click(.061,.661,1);
            click(.38,.665,1);
            click(.62,.665,1);
            check(!(boolean)get("trainPowerups"),"power-ups podem ser desligados");
            click(.62,.665,1);
            click(.86,.665,1);
            check(!(boolean)get("trainObstacles") && (boolean)get("trainPowerups")
                && get("trainDifficulty") == Game.BotDifficulty.MEDIUM,
                "interruptor separado da dificuldade");
            click(.30,.765,1);
            render("treino-facil");
            check(get("trainDifficulty") == Game.BotDifficulty.EASY && !(boolean)get("trainObstacles"),
                "selecionar fácil sem alterar obstáculos");
            click(.38,.665,1);
            click(.65,.765,1);
            click(.86,.765,1); // melhor de 5
            render("treino-dificil");
            click(.375,.35,1);
            render(null);
            click(.5,.905,1);
            Game game=(Game)get("game");
            check(game.training && game.robots[0].type==1,"treino com martelo");
            check(game.playerCount()==3 && game.bestOf==5 && game.botDifficulty==Game.BotDifficulty.HARD
                && game.obstaclesEnabled && !game.obstacles.isEmpty() && game.powerupsEnabled && game.comboEnabled,"opções aplicadas ao treino");
            var rematch = MainActivity.class.getDeclaredMethod("rematchToLobby");
            rematch.setAccessible(true);
            rematch.invoke(app);
            render(null);
            check(get("trainDifficulty") == Game.BotDifficulty.HARD && (boolean)get("trainObstacles")
                && (boolean)get("trainPowerups") && (boolean)get("trainCombo"), "revanche mantém opções");
            click(.38,.665,1);
            click(.47,.765,1);
            click(.86,.665,1);
            render(null);
            click(.5,.905,1);
            game=(Game)get("game");
            check(game.botDifficulty==Game.BotDifficulty.MEDIUM && game.obstacles.isEmpty() && !game.comboEnabled, "opções alteradas na revanche");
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
            Game game = (Game)get("game");
            game.obstacles.add(new Game.Obstacle(Game.Obstacle.HORIZONTAL,470,350));
            game.obstacles.add(new Game.Obstacle(Game.Obstacle.SPIKES,800,700));
            Game.Obstacle pad = new Game.Obstacle(Game.Obstacle.FIRE,1100,500);
            game.obstacles.add(pad);
            pad.timer = .45f;
            game.events.add(new Game.Event(Game.EV_TESLA,650,450,0,0));
            game.events.add(new Game.Event(Game.EV_TESLA,900,350,1,1));
            var consume = panel.getClass().getDeclaredMethod("consumeEvents",boolean.class);
            consume.setAccessible(true);
            consume.invoke(panel,true);
            var update = panel.getClass().getDeclaredMethod("updateVisuals",float.class);
            update.setAccessible(true);
            update.invoke(panel,.18f);
            render("tesla");
            pad.timer = -2.3f;
            render("chama");
            Game.Robot target = game.robots[1];
            target.alive = false;
            game.events.add(new Game.Event(Game.EV_EXPLOSION,target.rx,target.ry,0,target.slot));
            consume.invoke(panel,true);
            checkDisplayScale();
            update.invoke(panel,3.5f);
            render("destroco");
            click(.5,.5,1);
            key(KeyEvent.VK_K);
            check((boolean)get("pressP1") && (boolean)get("pressP2"),"K e mouse esquerdo");
            key(KeyEvent.VK_ESCAPE);
            check(get("screen").toString().equals("MENU"),"Esc");
            render(null);
            click(.5,.73,1);
            render(null);
            check((boolean)get("trainObstacles") && (boolean)get("trainPowerups") && !(boolean)get("trainCombo"), "nova sessão restaura opções");
        }
        // Percorre a UI real e o ciclo de vida compartilhado com Android.
        Game practice;
        float timer, hp, x, cooldown;
        synchronized (get("stateLock")) {
            click(.5,.905,1);
            practice=(Game)get("game");
            render(null);
            click(.174,.055,1);
            check((boolean)get("trainPaused"),"botão pausa durante a largada");
            timer=practice.phaseTimer;
            render("pausa");
        }
        Thread.sleep(230);
        synchronized (get("stateLock")) {
            check(practice.phaseTimer==timer,"contagem regressiva congelada");
            app.controls(1,0,true,true,true);
            check((float)get("joyX")==0 && !(boolean)get("pressP1") && !(boolean)get("pressP2") && !(boolean)get("pressP3"),"entrada bloqueada durante pausa");
            click(.5,.57,1);
            check(!(boolean)get("trainPaused"),"continuar");
            // O teclado já prepara o movimento durante a contagem, mas o robô não anda.
            practice.phase=Game.PH_COUNTDOWN;
            practice.phaseTimer=.08f;
            float before=practice.robots[0].x;
            app.controls(1,0,true,true,true);
            check((float)get("joyX")==1f && !(boolean)get("pressP1") && !(boolean)get("pressP2") && !(boolean)get("pressP3"),"entrada direcional durante contagem, sem poderes");
            practice.setInput(0,(float)get("joyX"),(float)get("joyY"),false,false,false);
            practice.update(.04f);
            check(practice.robots[0].x==before,"imóvel durante contagem");
            practice.update(.05f);
            check(practice.phase==Game.PH_FIGHT&&practice.robots[0].x==before,"imóvel até fim da contagem");
            practice.update(.02f);
            check(practice.robots[0].x>before,"movimento na largada sem novo comando");
            app.controls(0,0,false,false,false);
            int savedType=practice.robots[0].type;
            for(int type=0;type<Game.TYPE_NAMES.length;type++){
                check(Game.POWER_NAMES[type].length==3,"três poderes para "+Game.TYPE_NAMES[type]);
                practice.robots[0].type=type;
                render("tres-poderes-"+type);
            }
            practice.robots[0].type=savedType;
            app.controls(0,0,false,false,false,true);
            check(!(boolean)get("pressP4"),"U bloqueado quando combo desligado");
            practice.comboEnabled=true;
            render("quatro-poderes");
            key(KeyEvent.VK_U);
            check((boolean)get("pressP4"),"U dispara combo quando ligado");
            key(KeyEvent.VK_L);
            check((boolean)get("pressP3") && !(boolean)get("pressP1") && !(boolean)get("pressP2"),"L ativa somente superpoder");
            practice.robots[0].cd1=2f;
            app.pauseGame(); // Android onPause / minimização
            check((boolean)get("trainPaused"),"pausa automática ao minimizar");
            hp=practice.robots[0].hp; x=practice.robots[0].x; cooldown=practice.robots[0].cd1;
        }
        Thread.sleep(230);
        synchronized (get("stateLock")) {
            app.resumeGame();
            check((boolean)get("trainPaused"),"continua pausado ao retornar");
            check(practice.robots[0].hp==hp && practice.robots[0].x==x && practice.robots[0].cd1==cooldown,"simulação e cooldown congelados");
            render("pausa-retorno");
            click(.5,.57,1);
        }
        Thread.sleep(230);
        synchronized (get("stateLock")) {
            check(practice.robots[0].cd1<cooldown,"simulação retoma após continuar");
            render(null);
            click(.174,.055,1);
            render(null);
            click(.5,.695,1);
            check(get("screen").toString().equals("MENU") && !(boolean)get("trainPaused"),"sair limpa pausa");
            render(null);
            click(.5,.5,1);
            Game lan=(Game)get("game");
            lan.addPlayer("Convidado",1,false).ready=true;
            render(null);
            click(.5,.908,1);
            check(lan.phase==Game.PH_COUNTDOWN && !lan.training,"partida LAN");
            render("lan-sem-pausa");
            var buttons = panel.getClass().getDeclaredField("btnIds");
            buttons.setAccessible(true);
            check(!((java.util.List<?>)buttons.get(panel)).contains("pausarTreino"),"multiplayer não tem botão de pausa");
            lan.phase=Game.PH_FIGHT;
            lan.robots[0].cd1=2f;
            app.pauseGame();
            check(!(boolean)get("trainPaused"),"multiplayer não pausa ao minimizar");
            cooldown=lan.robots[0].cd1;
        }
        Thread.sleep(230);
        synchronized (get("stateLock")) {
            Game lan=(Game)get("game");
            check(lan.robots[0].cd1<cooldown,"simulação LAN continua ao minimizar");
            app.resumeGame();
            app.back();
        }
        app.closeGame();
    }
    public static void main(String[] args) throws Exception {
        System.setProperty("user.home",Files.createTempDirectory("smash-test").toString());
        SwingUtilities.invokeAndWait(() -> {
            try { test(); }
            catch (Throwable t) { t.printStackTrace(); System.exit(1); }
        });
        System.out.println("OK - menu, pontuação, treino, martelo, controles, pausa manual e automática; LAN sem pausa");
        System.exit(0);
    }
}
