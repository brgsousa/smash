package com.bruno.smash;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.media.SoundPool;
import java.util.ArrayList;
import java.util.Collections;

/** Trilha em rotação aleatória + efeitos sonoros do S.M.A.S.H. */
public class Audio {
    private final Context ctx;
    private SoundPool pool;
    private MediaPlayer music;
    private final AudioAttributes musicAttrs = new AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_GAME)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build();
    private final ArrayList<Integer> tracks=new ArrayList<>(), queue=new ArrayList<>();
    private int lastTrack;
    private boolean musicActive=false;
    private float musicIntensity=.42f;
    private float musicVolume=1f, effectsVolume=1f;
    // SoundPool toca até dez amostras simultâneas, mas efeitos curtos podem
    // terminar antes dos mais antigos. Guardamos os últimos IDs e encerramos
    // um ID antes de descartá-lo; assim nunca ficam efeitos ativos sem controle.
    private final int[] streamIds=new int[128];
    private final float[] streamGains=new float[128];
    private int nextStream;
    public volatile boolean muted = false;
    private final int[] sfx = new int[Game.EV_PICKUP_SLOW+1]; // indexado pelo codigo de evento do Game
    private int clickId;

    public Audio(Context ctx) {
        this.ctx = ctx;
        // As três faixas novas formam o repertório normal. A trilha legada
        // só serve como reserva em builds sem recursos de música moderna.
        for(int i=1;i<=3;i++){
            int id=ctx.getResources().getIdentifier("musica_"+i,"raw",ctx.getPackageName());
            if(id!=0)tracks.add(id);
        }
        if(tracks.isEmpty())tracks.add(R.raw.musica);
        AudioAttributes attrs = new AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_GAME)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build();
        pool = new SoundPool.Builder().setMaxStreams(10).setAudioAttributes(attrs).build();
        clickId = pool.load(ctx, R.raw.sfx_click, 1);
        sfx[Game.EV_HIT] = pool.load(ctx, R.raw.sfx_batida, 1);
        sfx[Game.EV_EXPLOSION] = pool.load(ctx, R.raw.sfx_explosao, 1);
        sfx[Game.EV_SAW] = pool.load(ctx, R.raw.sfx_serra, 1);
        sfx[Game.EV_TURBO] = pool.load(ctx, R.raw.sfx_turbo, 1);
        sfx[Game.EV_HAMMER] = pool.load(ctx, R.raw.sfx_martelo, 1);
        sfx[Game.EV_WAVE] = pool.load(ctx, R.raw.sfx_onda, 1);
        sfx[Game.EV_MISSILE] = pool.load(ctx, R.raw.sfx_missil, 1);
        sfx[Game.EV_MINE] = pool.load(ctx, R.raw.sfx_mina, 1);
        sfx[Game.EV_TESLA] = pool.load(ctx, R.raw.sfx_tesla, 1);
        sfx[Game.EV_EMP] = pool.load(ctx, R.raw.sfx_emp, 1);
        sfx[Game.EV_COUNT] = pool.load(ctx, R.raw.sfx_contagem, 1);
        sfx[Game.EV_GO] = pool.load(ctx, R.raw.sfx_vai, 1);
        sfx[Game.EV_VICTORY] = pool.load(ctx, R.raw.sfx_vitoria, 1);
        sfx[Game.EV_MINE_BOOM] = pool.load(ctx, R.raw.sfx_explosao, 1);
        sfx[Game.EV_PICKUP_HEALTH] = pool.load(ctx, R.raw.sfx_pickup_health, 1);
        sfx[Game.EV_PICKUP_SHIELD] = pool.load(ctx, R.raw.sfx_pickup_shield, 1);
        sfx[Game.EV_VORTEX] = pool.load(ctx, R.raw.sfx_vortex, 1);
        sfx[Game.EV_FORTRESS] = pool.load(ctx, R.raw.sfx_fortress, 1);
        sfx[Game.EV_BLINK] = pool.load(ctx, R.raw.sfx_blink, 1);
        sfx[Game.EV_DRAIN] = pool.load(ctx, R.raw.sfx_drain, 1);
        sfx[Game.EV_COMBO] = pool.load(ctx, R.raw.sfx_combo, 1);
        sfx[Game.EV_PICKUP_LIGHTNING]=sfx[Game.EV_TESLA];
        sfx[Game.EV_PICKUP_SLOW]=sfx[Game.EV_EMP];
    }

    public synchronized void playEvent(int code) {
        if (muted || effectsVolume == 0f || pool == null || code <= 0 || code >= sfx.length || sfx[code] == 0) return;
        float vol = (code == Game.EV_EXPLOSION || code == Game.EV_MINE_BOOM) ? 1f : 0.8f;
        if (code == Game.EV_HIT) vol = 0.55f;
        if (code == Game.EV_BLINK || code == Game.EV_DRAIN) vol = 0.58f;
        playEffect(sfx[code],vol,0.96f + (float) Math.random() * 0.08f);
    }

    public synchronized void click() {
        playEffect(clickId,.7f,1f);
    }

    private void playEffect(int sample,float gain,float speed){
        if(muted||pool==null||effectsVolume==0f||sample==0)return;
        float vol=gain*effectsVolume;
        try{
            int stream=pool.play(sample,vol,vol,1,0,speed);
            if(stream!=0){
                if(streamIds[nextStream]!=0)pool.stop(streamIds[nextStream]);
                streamIds[nextStream]=stream;streamGains[nextStream]=gain;
                nextStream=(nextStream+1)%streamIds.length;
            }
        }catch(Exception ignored){}
    }

    private static float clampVolume(float value) {
        return Float.isNaN(value)?0f:Math.max(0f,Math.min(1f,value));
    }

    public synchronized void setMusicVolume(float value){
        musicVolume=clampVolume(value);
        applyMusicGain();
    }

    public synchronized void setEffectsVolume(float value){
        effectsVolume=clampVolume(value);
        if(pool!=null){
            for(int i=0;i<streamIds.length;i++)if(streamIds[i]!=0){
                float gain=muted?0f:streamGains[i]*effectsVolume;
                try{pool.setVolume(streamIds[i],gain,gain);}catch(Exception ignored){}
            }
        }
    }

    private void stopEffects(){
        if(pool==null)return;
        for(int i=0;i<streamIds.length;i++)if(streamIds[i]!=0){
            try{pool.stop(streamIds[i]);}catch(Exception ignored){}
            streamIds[i]=0;
        }
    }

    private void applyMusicGain(){
        float vol=musicIntensity*musicVolume;
        try{if(music!=null)music.setVolume(vol,vol);}catch(Exception ignored){}
    }

    private int nextTrack() {
        if(queue.isEmpty()){
            queue.addAll(tracks);Collections.shuffle(queue);
            if(queue.size()>1&&queue.get(0)==lastTrack)Collections.swap(queue,0,1);
        }
        return queue.remove(0);
    }
    private synchronized void playNextTrack() {
        if(!musicActive||muted)return;
        if(music!=null){try{music.release();}catch(Exception ignored){}music=null;}
        // Um recurso ilegível não interrompe o jogo nem impede as outras faixas.
        for(int i=0;i<tracks.size();i++) {
            if(openTrack(nextTrack()))return;
        }
        if(!tracks.contains(R.raw.musica)) openTrack(R.raw.musica);
    }
    private boolean openTrack(int id) {
        MediaPlayer candidate=null;
        try {
            candidate=MediaPlayer.create(ctx,id,musicAttrs,0);
            if(candidate==null)return false;
            candidate.setLooping(tracks.size()==1 || id==R.raw.musica);
            float vol=musicIntensity*musicVolume;
            candidate.setVolume(vol,vol);
            candidate.setOnCompletionListener(player->{
                synchronized(Audio.this){
                    if(player==music&&musicActive&&!muted)playNextTrack();
                }
            });
            music=candidate;
            music.start();
            lastTrack=id;
            return true;
        } catch(Exception ignored) {
            try{if(candidate!=null)candidate.release();}catch(Exception ignoredAgain){}
            music=null;
            return false;
        }
    }
    public synchronized void startMusic() {
        if(muted)return;
        musicActive=true;
        try{
            if(music==null)playNextTrack();else if(!music.isPlaying())music.start();
        }catch(Exception ignored){}
    }
    public synchronized void setMusicIntensity(boolean arena) {
        musicIntensity=arena?.62f:.42f;
        applyMusicGain();
    }
    public synchronized void pauseMusic() {
        musicActive=false;
        try{if(music!=null&&music.isPlaying())music.pause();}catch(Exception ignored){}
    }
    public synchronized void setMuted(boolean m) {
        muted=m;
        if(m){pauseMusic();stopEffects();} else startMusic();
    }

    public synchronized void release() {
        musicActive=false;
        try { if (music != null) { music.release(); music = null; } } catch (Exception ignored) {}
        try { if (pool != null) { pool.release(); pool = null; } } catch (Exception ignored) {}
    }
}
