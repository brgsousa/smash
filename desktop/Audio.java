package com.bruno.smash;

import javax.sound.sampled.*;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/** Usa WAVs do APK e as trilhas Vorbis decodificadas no empacotamento.
 * Sem dispositivo de áudio, o jogo continua em silêncio. */
class Audio {
    volatile boolean muted;
    private boolean musicActive, unavailable;
    private final Clip[] clips = new Clip[Game.EV_PICKUP_SLOW+1];
    private Clip music;
    private boolean musicLoop;
    private final Rotation rotation;
    private float intensityDb=-8f;
    private float musicVolume=1f, effectsVolume=1f;

    /** Uma rodada percorre todas as faixas; nem a transição entre rodadas repete. */
    static final class Rotation {
        private final List<String> tracks;
        private final Random random;
        private final ArrayList<String> queue=new ArrayList<>();
        private String last;
        Rotation(List<String> tracks,Random random) {
            this.tracks=new ArrayList<>(tracks);this.random=random;
        }
        String next() {
            if(queue.isEmpty()) {
                queue.addAll(tracks);
                Collections.shuffle(queue,random);
                if(queue.size()>1 && queue.get(0).equals(last))Collections.swap(queue,0,1);
            }
            if(queue.isEmpty())return null;
            last=queue.remove(0);
            return last;
        }
        int size(){return tracks.size();}
    }

    Audio(Platform app) {
        List<String> tracks=new ArrayList<>();
        for(int i=1;i<=3;i++) {
            String name="musica_"+i;
            if(getClass().getResource("/raw/"+name+".wav")!=null)tracks.add(name);
        }
        if(tracks.isEmpty())tracks.add("musica");
        rotation=new Rotation(tracks,new Random());
        String[] names = {"click","batida","explosao","serra","turbo","martelo","onda",
            "missil","mina","tesla","emp",null,"contagem","vai","vitoria","explosao",
            "pickup_health","pickup_shield","vortex","fortress","blink","drain","combo","tesla",null,"emp"};
        for (int i=0;i<names.length;i++) if (names[i]!=null) clips[i] = load("sfx_"+names[i]);
    }
    private Clip load(String name) {
        Clip clip=null;
        try (var stream = AudioSystem.getAudioInputStream(getClass().getResource("/raw/"+name+".wav"))) {
            clip = AudioSystem.getClip();
            clip.open(stream);
            return clip;
        } catch (Exception unavailable) {
            if(clip!=null)clip.close();
            return null;
        }
    }
    synchronized void playEvent(int code) {
        if (muted || effectsVolume==0f || code<0 || code>=clips.length || clips[code]==null) return;
        try {
            Clip c=clips[code];
            c.stop();c.setFramePosition(0);
            applyGain(c,0f,effectsVolume);
            c.start();
        } catch(Exception ignored){}
    }
    void click() { playEvent(0); }

    static float clampVolume(float value) {
        return Float.isNaN(value)?0f:Math.max(0f,Math.min(1f,value));
    }
    static float gainDb(float base,float volume) {
        return volume<=0f?Float.NEGATIVE_INFINITY:base+20f*(float)Math.log10(volume);
    }

    private static void applyGain(Clip clip,float base,float volume) {
        if(clip==null)return;
        try {
            if(clip.isControlSupported(FloatControl.Type.MASTER_GAIN)) {
                FloatControl ctrl=(FloatControl)clip.getControl(FloatControl.Type.MASTER_GAIN);
                ctrl.setValue(Math.max(ctrl.getMinimum(),Math.min(ctrl.getMaximum(),gainDb(base,volume))));
            }else if(clip.isControlSupported(FloatControl.Type.VOLUME)){
                FloatControl ctrl=(FloatControl)clip.getControl(FloatControl.Type.VOLUME);
                float linear=(float)Math.pow(10,base/20f)*volume;
                ctrl.setValue(Math.max(ctrl.getMinimum(),Math.min(ctrl.getMaximum(),linear)));
            }
        }catch(Exception ignored){}
    }
    private void applyMusicGain(){applyGain(music,intensityDb,musicVolume);}
    synchronized void setMusicVolume(float value){
        float previous=musicVolume;
        musicVolume=clampVolume(value);
        applyMusicGain();
        // Ganho mínimo do mixer não é necessariamente silêncio. Pausamos
        // enquanto o slider está em zero, sem alterar a preferência de mudo.
        if(musicVolume==0f){if(music!=null)music.stop();}
        else if(previous==0f&&musicActive&&!muted)startMusic();
    }
    synchronized void setEffectsVolume(float value){
        effectsVolume=clampVolume(value);
        for(Clip clip:clips)if(clip!=null){
            if(effectsVolume==0f||muted)clip.stop();
            else applyGain(clip,0f,effectsVolume);
        }
    }
    private boolean openTrack(String name) {
        if(name==null)return false;
        Clip next=load(name);
        if(next==null)return false;
        music=next;
        try {
            applyMusicGain();
            next.addLineListener(e->{
                if(e.getType()!=LineEvent.Type.STOP)return;
                // Complete natural playback only. STOP from pause/release is ignored.
                synchronized(Audio.this){
                    if(next==music && musicActive && !muted && musicVolume>0f
                        && next.getFramePosition()>=next.getFrameLength()-1)playNextTrack();
                }
            });
            musicLoop=rotation.size()==1||"musica".equals(name);
            if(musicLoop)next.loop(Clip.LOOP_CONTINUOUSLY);
            else next.start();
            return true;
        }catch(Exception ignored){
            music=null;next.close();return false;
        }
    }
    private synchronized void playNextTrack() {
        if(!musicActive||muted||unavailable||musicVolume==0f)return;
        Clip previous=music;music=null;
        if(previous!=null)previous.close();
        for(int i=0;i<rotation.size();i++)if(openTrack(rotation.next()))return;
        if(openTrack("musica"))return;
        unavailable=true;
    }
    synchronized void startMusic() {
        if(muted||unavailable)return;
        musicActive=true;
        if(musicVolume==0f)return;
        if(music==null || music.getFramePosition()>=music.getFrameLength()-1)playNextTrack();
        else if(!music.isRunning()){if(musicLoop)music.loop(Clip.LOOP_CONTINUOUSLY);else music.start();}
    }
    synchronized void pauseMusic() {
        musicActive=false;
        if(music!=null)music.stop();
    }
    synchronized void setMuted(boolean m){
        muted=m;
        if(m){pauseMusic();for(Clip clip:clips)if(clip!=null)clip.stop();}
        else startMusic();
    }
    synchronized void setMusicIntensity(boolean arena){intensityDb=arena?-4f:-8f;applyMusicGain();}
    synchronized void release() {
        musicActive=false;
        Clip previous=music;music=null;
        if(previous!=null)previous.close();
        for(Clip clip:clips)if(clip!=null)clip.close();
    }
}
