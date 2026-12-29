package com.bruno.smash;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import javax.sound.sampled.Clip;
import javax.sound.sampled.FloatControl;

/** Exercita os controles de volume via Clip simulado, sem hardware de áudio. */
public class AudioVolumeRegression {
    static final class FakeClip {
        boolean running;
        int starts;
        final FloatControl gain=new FloatControl(FloatControl.Type.MASTER_GAIN,-80,6,.1f,1,0,"dB"){};
        final Clip clip=(Clip)Proxy.newProxyInstance(Clip.class.getClassLoader(),new Class<?>[]{Clip.class},
            (proxy,method,args)->{
                switch(method.getName()){
                    case "isControlSupported":return args[0]==FloatControl.Type.MASTER_GAIN;
                    case "getControl":return gain;
                    case "getFramePosition":return 0;
                    case "getFrameLength":return 100;
                    case "isRunning":return running;
                    case "start":
                    case "loop":running=true;starts++;return null;
                    case "stop":
                    case "close":running=false;return null;
                    case "setFramePosition":return null;
                    default:throw new AssertionError("Chamada inesperada: "+method);
                }
            });
    }
    static Field field(String name)throws Exception{
        Field f=Audio.class.getDeclaredField(name);f.setAccessible(true);return f;
    }
    static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    static void near(float value,float expected,String label){
        check(Math.abs(value-expected)<.02f,label+": "+value+" != "+expected);
    }
    public static void main(String[] args)throws Exception{
        Audio audio=new Audio(null);
        FakeClip music=new FakeClip(), sfx=new FakeClip();
        field("music").set(audio,music.clip);
        ((Clip[])field("clips").get(audio))[Game.EV_HIT]=sfx.clip;
        audio.startMusic();
        check(music.running,"Música inicial");
        audio.playEvent(Game.EV_HIT);
        check(sfx.running,"Efeito inicial");
        audio.setMusicVolume(.5f);
        near(music.gain.getValue(),-14.0206f,"Música 50% no menu");
        near(sfx.gain.getValue(),0f,"Música não afeta efeitos");
        audio.setMusicIntensity(true);
        near(music.gain.getValue(),-10.0206f,"Intensidade na arena preserva volume");
        audio.setEffectsVolume(.25f);
        near(sfx.gain.getValue(),-12.0412f,"Efeitos 25%");
        near(music.gain.getValue(),-10.0206f,"Efeitos não afetam música");
        audio.setEffectsVolume(0f);
        check(!sfx.running&&music.running,"Zerar efeitos não para música");
        audio.playEvent(Game.EV_HIT);
        check(!sfx.running,"Novo efeito não toca em zero");
        audio.setEffectsVolume(.25f);
        audio.playEvent(Game.EV_HIT);
        check(sfx.running,"Efeitos retornaram");
        near(sfx.gain.getValue(),-12.0412f,"Ganho reaplicado");
        audio.setMusicVolume(0f);
        check(!music.running&&sfx.running,"Zerar música não para efeitos");
        audio.setMusicVolume(.5f);
        check(music.running,"Retomar música");
        near(music.gain.getValue(),-10.0206f,"Ganho retomado");
        audio.setMuted(true);
        check(!music.running&&!sfx.running,"Mudo geral para canais");
        audio.playEvent(Game.EV_HIT);
        check(!sfx.running,"Mudo geral bloqueia efeitos");
        audio.setMuted(false);
        audio.playEvent(Game.EV_HIT);
        check(music.running&&sfx.running,"Desmutar restaura canais");
        near(music.gain.getValue(),-10.0206f,"Mudo não altera escolha de música");
        near(sfx.gain.getValue(),-12.0412f,"Mudo não altera escolha de efeitos");
        audio.pauseMusic();
        audio.setMusicVolume(0f);
        audio.setMusicVolume(.9f);
        check(!music.running,"Ajustes não retomam música pausada explicitamente");
        audio.setEffectsVolume(-1f);
        check(!sfx.running,"Volume negativo limitado");
        audio.setMusicVolume(2f);
        near(music.gain.getValue(),-4f,"Volume acima de 100% limitado");
        audio.release();
        System.out.println("OK: volumes individuais, intensidade, zero, pausa e mudo geral");
    }
}
