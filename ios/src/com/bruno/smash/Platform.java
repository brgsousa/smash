package com.bruno.smash;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.MotionEvent;
import java.io.File;

    /*-[
    #import <UIKit/UIKit.h>
    #import "java/lang/Runnable.h"
    extern void SmashPrompt(BOOL address, BOOL first, NSString *initial);
    extern void SmashMessage(NSString *message);
    ]-*/

abstract class Platform {

    static final boolean DESKTOP=false;
    final Settings prefs=new Settings();
    final Ui ui=new Ui();
    Surface viewIOS;
    abstract void initialize();
    abstract void closeGame();
    abstract boolean back();
    abstract void resumeGame();
    abstract void pauseGame();
    abstract void confirmarNome(String name,boolean first);
    abstract void openAddress(String ip);

    public void launch(){initialize();resumeGame();}
    public void pause(){pauseGame();}
    public void resume(){resumeGame();}
    public void render(int w,int h){
        viewIOS.width=w;
        viewIOS.height=h;
        viewIOS.onDraw(new Canvas());
    }
    public void touch(int action,int finger,float x,float y){
        viewIOS.onTouchEvent(new MotionEvent(action,finger,x,y));
    }
    public void accept(String value,boolean address,boolean first){
        if(address){openAddress(value.trim());return;}
        String name=Nickname.resolverConfirmacao(value,null);
        if(name!=null) confirmarNome(name,first);
        else mostrarDialogoNickname(first,"",false);
    }
    void setContentView(Surface panel){viewIOS=panel;}
    // Java2D/Quartz already use pre-rendered assets; shared Canvas
    // effect quality is controlled by MainActivity on these platforms.
    void setAdvancedGraphics(boolean advanced){}
    float controlDensity() { return 1f; }
    boolean supportsUpdates(){return false;}
    void setLanLatencyMode(boolean enabled){}
    boolean lanLatencyModeRequested(){return false;}
    boolean supportsExit(){return false;}
    void exitApplication(){}
    void checkUpdates(){}
    void updateMenuEntered(){}
    boolean drawArena3D(ArenaScene scene) { return false; }
    Bitmap image(String name){return new Bitmap(name);}
    String sugerirNicknameDoAparelho(){return null;}
    private native String documents() /*-[
        return NSSearchPathForDirectoriesInDomains(NSDocumentDirectory,NSUserDomainMask,YES).firstObject;
    ]-*/;
    File getFilesDir(){return new File(documents());}
    void mostrarErroAnteriorSeHouver(){
        File log=new File(getFilesDir(),"ultimo_erro.txt");
        if(log.exists() && log.renameTo(new File(getFilesDir(),"erro_anterior.txt")))
            toast("Foi registrado um erro na sessão anterior.");
    }
    native void toast(String msg) /*-[
        dispatch_async(dispatch_get_main_queue(),^{ SmashMessage(msg); });
    ]-*/;
    native void mostrarDialogoNickname(boolean first,String initial,boolean suggested) /*-[
        dispatch_async(dispatch_get_main_queue(),^{ SmashPrompt(NO,first,initial); });
    ]-*/;
    boolean requestAddress(){askIP();return true;}
    private native void askIP() /*-[
        dispatch_async(dispatch_get_main_queue(),^{ SmashPrompt(YES,NO,@""); });
    ]-*/;

    static class Surface {
        int width,height;
        Surface(Platform app){}
        int getWidth(){return width;}
        int getHeight(){return height;}
        void postInvalidate(){} // CADisplayLink desenha na thread principal.
        protected void onDraw(Canvas c){}
        public boolean onTouchEvent(MotionEvent e){return false;}
    }
    static class Ui {
        void post(Runnable r){postDelayed(r,0);}
        native void postDelayed(Runnable task,int delay) /*-[
            dispatch_after(dispatch_time(DISPATCH_TIME_NOW,(int64_t)delay*NSEC_PER_MSEC),
                dispatch_get_main_queue(),^{[task run];});
        ]-*/;
    }
    static class Settings {
        native String getString(String k,String fallback) /*-[
            return [NSUserDefaults.standardUserDefaults stringForKey:k] ?: fallback;
        ]-*/;
        boolean contains(String k){return getString(k,null)!=null;}
        int getInt(String k,int d){return Integer.parseInt(getString(k,""+d));}
        boolean getBoolean(String k,boolean d){return Boolean.parseBoolean(getString(k,""+d));}
        Settings edit(){return this;}
        void apply(){} // NSUserDefaults persiste cada alteração.
        private native void save(String k,String v) /*-[
            [NSUserDefaults.standardUserDefaults setObject:v forKey:k];
        ]-*/;
        Settings putString(String k,String v){save(k,v);return this;}
        Settings putInt(String k,int v){return putString(k,""+v);}
        Settings putBoolean(String k,boolean v){return putString(k,""+v);}
    }
}
