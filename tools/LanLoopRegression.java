package com.bruno.smash;

import java.awt.image.BufferedImage;
import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;

/** Two actual game loops and UDP sockets, including guest HUD, latency and
 * control delivery. Runs without Android hardware via desktop Canvas adapter. */
public final class LanLoopRegression {
    static final class WifiTestActivity extends MainActivity {
        volatile boolean requested;
        @Override void setLanLatencyMode(boolean enabled){requested=enabled;}
        @Override boolean lanLatencyModeRequested(){return requested;}
    }
    static WifiTestActivity host,guest;
    static Field field(Object o,String key)throws Exception{
        for(Class<?> c=o.getClass();c!=null;c=c.getSuperclass()){
            try{Field f=c.getDeclaredField(key);f.setAccessible(true);return f;}
            catch(NoSuchFieldException ignored){}
        }
        throw new NoSuchFieldException(key);
    }
    static Object get(Object o,String key)throws Exception{return field(o,key).get(o);}
    static void set(Object o,String key,Object value)throws Exception{field(o,key).set(o,value);}
    static void call(MainActivity a,String method)throws Exception{
        Method m=MainActivity.class.getDeclaredMethod(method);m.setAccessible(true);
        synchronized(get(a,"stateLock")){m.invoke(a);}
    }
    interface CheckedBool{boolean value()throws Exception;}
    static void await(CheckedBool condition,String reason,int ms)throws Exception{
        long start=System.nanoTime();
        while(System.nanoTime()-start<ms*1_000_000L){
            if(condition.value())return;
            Thread.sleep(6);
        }
        throw new AssertionError(reason);
    }
    static void check(boolean ok,String label){if(!ok)throw new AssertionError(label);}
    static Game game(MainActivity a)throws Exception{return (Game)get(a,"game");}
    static Net net(MainActivity a)throws Exception{return (Net)get(a,"net");}
    static boolean phase(MainActivity a,int p)throws Exception{
        synchronized(get(a,"stateLock")){return game(a).phase==p;}
    }
    static void create()throws Exception{
        host=new WifiTestActivity();
        host.prefs.edit().putBoolean("nome_escolhido",true).putBoolean("mudo",true)
            .putString("meu_id","host-loop-test").putString("nome","Host").apply();
        host.initialize();host.surface.setSize(1280,720);
        guest=new WifiTestActivity();
        guest.prefs.edit().putBoolean("nome_escolhido",true).putBoolean("mudo",true)
            .putString("meu_id","guest-loop-test").putString("nome","Convidado").apply();
        guest.initialize();guest.surface.setSize(1280,720);
        call(host,"createRoom");
        guest.openAddress("127.0.0.1");
        host.resumeGame();guest.resumeGame();
    }
    static boolean hasTwoPlayers()throws Exception{
        synchronized(get(host,"stateLock")){if(game(host).playerCount()!=2)return false;}
        synchronized(get(guest,"stateLock")){return net(guest).mySlot==1&&get(guest,"screen").toString().equals("LOBBY");}
    }
    static boolean allReady()throws Exception{
        synchronized(get(host,"stateLock")){return game(host).players[1]!=null&&game(host).players[1].ready;}
    }
    static long seq()throws Exception{
        synchronized(get(guest,"stateLock")){return (long)get(net(guest),"rxSeq");}
    }
    static float inputX()throws Exception{
        synchronized(get(host,"stateLock")){return game(host).robots[1].jx;}
    }
    static void test()throws Exception{
        SwingUtilities.invokeAndWait(()->{try{create();}catch(Exception e){throw new RuntimeException(e);}});
        await(LanLoopRegression::hasTwoPlayers,"guest join",5000);
        check(host.requested&&guest.requested,"solicita Wi-Fi LL no anfitrião e convidado");
        synchronized(get(guest,"stateLock")){
            set(guest,"myReady",true);
            net(guest).sendSet(0,true);
        }
        await(LanLoopRegression::allReady,"ready clock",2000);
        call(host,"hostStartMatch");
        await(()->phase(host,Game.PH_COUNTDOWN)&&phase(guest,Game.PH_COUNTDOWN),"countdown on both",3000);
        await(()->net(host).allClientsEntered(),"entrance acknowledged",3000);
        synchronized(get(host,"stateLock")){game(host).phaseTimer=.05f;}
        await(()->phase(host,Game.PH_FIGHT)&&phase(guest,Game.PH_FIGHT),"fight synced",2000);
        await(()->net(guest).latencyMs()>=0&&net(host).latencyMs()>=0,"guest and host RTT",4000);
        check(net(guest).stateAgeMs()>=0&&net(guest).stateAgeMs()<180,"fresh snapshot");
        // Actual elapsed time and packet sequences (lobby packets account for ~1/sec).
        long startSeq=seq(), start=System.nanoTime();
        Thread.sleep(1500);
        long packets=seq()-startSeq;
        double hz=packets/((System.nanoTime()-start)/1e9);
        check(hz>=25&&hz<40,"30Hz snapshot cadence: "+hz);
        long sent=System.nanoTime();
        guest.controls(1,0,false,false,false,false);
        await(()->inputX()>.95f,"host received movement",220);
        double inputMs=(System.nanoTime()-sent)/1e6;
        guest.controls(0,0,false,false,false,false);
        await(()->Math.abs(inputX())<.01f,"release without stale movement",220);
        System.out.printf(java.util.Locale.US,"Real UDP localhost: snapshots %.1f/s, input to host %.1f ms, guest RTT %d ms, host max RTT %d ms%n",
            hz,inputMs,net(guest).latencyMs(),net(host).latencyMs());
        // Capture guest UI with actual latency data (HUD paint from real screen).
        SwingUtilities.invokeAndWait(()->{
            try{
                BufferedImage img=new BufferedImage(1280,720,BufferedImage.TYPE_INT_RGB);
                var d=img.createGraphics();guest.surface.paint(d);d.dispose();
                check(!(boolean)get(guest,"erroRegistradoNestaSessao"),"guest HUD");
                File dir=new File("build/desktop-tests");dir.mkdirs();
                ImageIO.write(img,"png",new File(dir,"guest-latency.png"));
            }catch(Exception e){throw new RuntimeException(e);}
        });
        // First headless paint is intentionally expensive. Reader must not let
        // a long sequence of obsolete snapshots keep the client behind.
        await(()->net(guest).stateAgeMs()>=0&&net(guest).stateAgeMs()<100,
            "fresh state after Canvas draw",500);
        guest.pauseGame();
        check(!guest.requested&&host.requested&&!((boolean)get(guest,"trainPaused")),
            "minimizar libera Wi-Fi LL sem pausar multiplayer");
        guest.resumeGame();
        check(guest.requested,"retoma Wi-Fi LL");
        guest.back();host.back();
        check(!guest.requested&&!host.requested,"sair da LAN libera os dois locks");
    }
    public static void main(String[] args)throws Exception{
        System.setProperty("user.home",Files.createTempDirectory("smash-lan-loop").toString());
        try{test();System.out.println("OK: dois loops reais, ping, contador e direção");}
        finally{if(guest!=null)guest.closeGame();if(host!=null)host.closeGame();}
        System.exit(0);
    }
}
