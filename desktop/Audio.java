package com.bruno.smash;

import javax.sound.sampled.*;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/** Usa WAVs do APK e as trilhas Vorbis decodificadas no empacotamento.
 * Sem dispositivo de áudio, o jogo continua em silêncio. */
class Audio {
    boolean muted;
    private boolean musicActive, unavailable;
    private final Clip[] clips = new Clip[Game.EV_COMBO+1];
    private Clip music;
    private final Rotation rotation;
    private float gain=-8f;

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
            "pickup_health","pickup_shield","vortex","fortress","blink","drain","combo"};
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
    void playEvent(int code) {
        if (muted || code<0 || code>=clips.length || clips[code]==null) return;
        try {
            Clip c=clips[code];
            c.stop();c.setFramePosition(0);c.start();
        } catch(Exception ignored){}
    }
    void click() { playEvent(0); }

    private void applyGain() {
        try {
            if(music!=null && music.isControlSupported(FloatControl.Type.MASTER_GAIN)) {
                FloatControl ctrl=(FloatControl)music.getControl(FloatControl.Type.MASTER_GAIN);
                ctrl.setValue(Math.max(ctrl.getMinimum(),Math.min(ctrl.getMaximum(),gain)));
            }
        }catch(Exception ignored){}
    }
    private boolean openTrack(String name) {
        if(name==null)return false;
        Clip next=load(name);
        if(next==null)return false;
        music=next;
        try {
            applyGain();
            next.addLineListener(e->{
                if(e.getType()!=LineEvent.Type.STOP)return;
                // Complete natural playback only. STOP from pause/release is ignored.
                synchronized(Audio.this){
                    if(next==music && musicActive && !muted
                        && next.getFramePosition()>=next.getFrameLength()-1)playNextTrack();
                }
            });
            if(rotation.size()==1||"musica".equals(name))next.loop(Clip.LOOP_CONTINUOUSLY);
            else next.start();
            return true;
        }catch(Exception ignored){
            music=null;next.close();return false;
        }
    }
    private synchronized void playNextTrack() {
        if(!musicActive||muted||unavailable)return;
        Clip previous=music;music=null;
        if(previous!=null)previous.close();
        for(int i=0;i<rotation.size();i++)if(openTrack(rotation.next()))return;
        if(openTrack("musica"))return;
        unavailable=true;
    }
    synchronized void startMusic() {
        if(muted||unavailable)return;
        musicActive=true;
        if(music==null || music.getFramePosition()>=music.getFrameLength()-1)playNextTrack();
        else if(!music.isRunning())music.start();
    }
    synchronized void pauseMusic() {
        musicActive=false;
        if(music!=null)music.stop();
    }
    synchronized void setMuted(boolean m){muted=m;if(m)pauseMusic();else startMusic();}
    synchronized void setMusicIntensity(boolean arena){gain=arena?-4f:-8f;applyGain();}
    synchronized void release() {
        musicActive=false;
        Clip previous=music;music=null;
        if(previous!=null)previous.close();
        for(Clip clip:clips)if(clip!=null)clip.close();
    }
}
