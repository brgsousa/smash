package com.bruno.smash;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.util.List;
import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;

/** Runs the same Canvas overlay used by Android (desktop adapter) with
 * real Game.Event records and checks visual output, lifetimes and performance bounds. */
public class VfxRegression {
    static MainActivity app;
    static Platform.Surface surface;
    static Game g;
    static Method consume,update;
    static File out;
    static Field field(Class<?> cls,String name)throws Exception{
        Field f=cls.getDeclaredField(name);f.setAccessible(true);return f;
    }
    static Object get(Object o,String name)throws Exception{return field(o.getClass(),name).get(o);}
    static void check(boolean condition,String label){
        if(!condition)throw new AssertionError(label);
    }
    static void event(int code,float x,float y,float amount,int slot){
        g.events.add(new Game.Event(code,x,y,amount,slot));
    }
    static void tick(float dt)throws Exception{
        consume.invoke(surface,true);
        update.invoke(surface,dt);
    }
    static BufferedImage render(String label)throws Exception{
        BufferedImage img=new BufferedImage(surface.getWidth(),surface.getHeight(),BufferedImage.TYPE_INT_RGB);
        Graphics2D d=img.createGraphics();
        surface.paint(d);d.dispose();
        check(!(boolean)get(app,"erroRegistradoNestaSessao"),"draw "+label);
        if(label!=null)ImageIO.write(img,"png",new File(out,label+".png"));
        return img;
    }
    static void changed(BufferedImage a,BufferedImage b,String label){
        int n=0;
        for(int y=0;y<a.getHeight();y+=2)for(int x=0;x<a.getWidth();x+=2){
            int c=a.getRGB(x,y),d=b.getRGB(x,y);
            int diff=Math.abs((c&255)-(d&255))+Math.abs(((c>>8)&255)-((d>>8)&255))
                +Math.abs(((c>>16)&255)-((d>>16)&255));
            if(diff>35)n++;
        }
        check(n>100,label+" visible pixels "+n);
        System.out.println(label+" changed pixels (quarter sampling): "+n);
    }
    static List<?> list(String name)throws Exception{return (List<?>)get(surface,name);}
    static double benchFrames(int n)throws Exception{
        BufferedImage img=new BufferedImage(surface.getWidth(),surface.getHeight(),BufferedImage.TYPE_INT_RGB);
        Graphics2D d=img.createGraphics();
        try{
            for(int i=0;i<10;i++)surface.paint(d);
            long start=System.nanoTime();
            for(int i=0;i<n;i++)surface.paint(d);
            return (System.nanoTime()-start)/1e6/n;
        }finally{d.dispose();}
    }
    static void reset()throws Exception{
        g.round++;
        tick(0);
        for(Game.Robot r:g.robots)if(r!=null){
            r.sawTime=r.shieldTime=r.stunTime=r.hitFlash=0;
            r.pickupShield=r.pickupShieldTime=r.slowTime=0;
        }
        check(list("particles").isEmpty()&&list("pulses").isEmpty(),"round reset");
    }

    static void test()throws Exception{
        app=new MainActivity();
        app.prefs.edit().putBoolean("nome_escolhido",true).putBoolean("mudo",true).apply();
        app.initialize();
        surface=app.surface;surface.setSize(1280,720);
        Method start=MainActivity.class.getDeclaredMethod("startTraining");start.setAccessible(true);
        synchronized(get(app,"stateLock")){
            start.invoke(app);g=(Game)get(app,"game");g.phase=Game.PH_FIGHT;g.obstacles.clear();
            g.powerups.clear();
            for(int i=0;i<4;i++){
                Game.Robot r=g.robots[i];
                r.rx=r.x=470+(i%2)*610;
                r.ry=r.y=280+(i/2)*410;
                r.rangle=r.angle=i%2==0?0:(float)Math.PI;
            }
            consume=surface.getClass().getDeclaredMethod("consumeEvents",boolean.class);consume.setAccessible(true);
            update=surface.getClass().getDeclaredMethod("updateVisuals",float.class);update.setAccessible(true);
            tick(0);
            BufferedImage baseline=render("vfx-baseline");

            // Actual packet/event structure: Tesla's origin then chain.
            event(Game.EV_TESLA,470,280,0,3);
            event(Game.EV_TESLA,690,390,1,0);
            event(Game.EV_TESLA,920,340,2,1);
            event(Game.EV_DRAIN,1080,690,0,3);
            event(Game.EV_DRAIN,845,570,1,2);
            tick(.12f);changed(baseline,render("vfx-lightning-drain"),"Tesla and drain");

            reset();event(Game.EV_VORTEX,600,480,0,0);event(Game.EV_WAVE,1050,450,0,1);
            tick(.14f);changed(baseline,render("vfx-vortex-wave"),"Vortex and shockwave");

            reset();event(Game.EV_EMP,470,280,0,3);event(Game.EV_FORTRESS,1080,280,0,1);
            g.robots[1].shieldTime=3.5f;g.robots[3].shieldTime=2f;
            event(Game.EV_COMBO,840,640,0,0);tick(.13f);
            changed(baseline,render("vfx-shields-emp-combo"),"EMP Fortress combo");

            reset();event(Game.EV_TURBO,470,280,0,0);g.robots[0].sawTime=2f;
            event(Game.EV_SAW,470,280,0,0);
            event(Game.EV_MISSILE,470,690,0,2);event(Game.EV_MINE,540,760,0,2);
            event(Game.EV_BLINK,770,570,0,2);event(Game.EV_BLINK,1060,450,1,2);
            Game.Projectile p=new Game.Projectile();p.x=830;p.y=695;p.angle=0;p.owner=2;p.life=2;g.projectiles.add(p);
            Game.Mine m=new Game.Mine();m.x=710;m.y=740;m.owner=2;m.armTime=.4f;g.mines.add(m);
            tick(.1f);changed(baseline,render("vfx-blink-turbo-missile"),"Blink turbo missile saw mine");
            g.projectiles.clear();g.mines.clear();

            reset();event(Game.EV_EXPLOSION,820,430,0,0);event(Game.EV_MINE_BOOM,1100,700,0,2);
            event(Game.EV_HAMMER,985,270,0,1);event(Game.EV_PICKUP_HEALTH,470,690,18,2);
            event(Game.EV_PICKUP_SHIELD,470,280,18,0);tick(.09f);
            changed(baseline,render("vfx-impact-explosion"),"Impact explosion pickups");

            reset();
            g.powerups.add(new Game.Powerup(Game.Powerup.LIGHTNING,780,450,5f));
            g.powerups.add(new Game.Powerup(Game.Powerup.SLOW,950,450,5f));
            event(Game.EV_PICKUP_LIGHTNING,470,280,0,0);
            event(Game.EV_LIGHTNING_STRIKE,1080,280,0,1);
            event(Game.EV_LIGHTNING_STRIKE,470,690,0,2);
            event(Game.EV_PICKUP_SLOW,1080,690,4,3);
            g.robots[1].slowTime=g.robots[2].slowTime=3.5f;
            tick(.12f);changed(baseline,render("vfx-novos-powerups"),"Raio global e lentidão");
            g.powerups.clear();
            reset();
            double quiet=benchFrames(45);
            field(surface.getClass(),"lowFxDetail").setBoolean(surface,false);
            field(surface.getClass(),"fpsDisplay").setInt(surface,60);
            for(int i=0;i<420;i++)event(Game.EV_COMBO,400+i%8*100,270+i%6*85,0,i%4);
            tick(.016f);
            check(list("particles").size()<=320,"bounded particles");
            check(list("pulses").size()<=28,"bounded timed pulses");
            render("vfx-stress");
            double burst=benchFrames(45);
            reset();check(list("recycledParticles").size()<=320,"bounded recycled pool");
            field(surface.getClass(),"fpsDisplay").setInt(surface,28);
            tick(1.4f);
            check((boolean)get(surface,"lowFxDetail"),"adaptive low detail under sustained slow rendering");
            for(int i=0;i<420;i++)event(Game.EV_COMBO,400+i%8*100,270+i%6*85,0,i%4);
            tick(.016f);
            check(list("particles").size()<=180,"adaptive particle cap");
            double reduced=benchFrames(45);
            reset();field(surface.getClass(),"fpsDisplay").setInt(surface,60);
            tick(2.1f);
            check(!(boolean)get(surface,"lowFxDetail"),"restore high detail");
            System.out.printf(java.util.Locale.US,"Desktop 1280x720 CPU paints: quiet %.2f ms, synthetic overload %.2f ms, adaptive %.2f ms%n",quiet,burst,reduced);
            System.out.println("Visual regression: 12 powers, combo, impacts, pickups, 420-event pressure and round cleanup OK.");
        }
        app.closeGame();
    }
    public static void main(String[] args)throws Exception{
        System.setProperty("user.home",Files.createTempDirectory("smash-vfx").toString());
        out=new File(args.length>0?args[0]:"/tmp/smash-vfx-captures");out.mkdirs();
        final Throwable[] err={null};
        SwingUtilities.invokeAndWait(()->{try{test();}catch(Throwable t){err[0]=t;}});
        if(err[0]!=null){err[0].printStackTrace();System.exit(1);}
        System.exit(0);
    }
}
