package com.bruno.smash;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.media.SoundPool;
import java.util.ArrayList;
import java.util.Collections;

/** Música em loop + efeitos sonoros do S.M.A.S.H. */
public class Audio {
    private final Context ctx;
    private SoundPool pool;
    private MediaPlayer music;
    private final ArrayList<Integer> tracks=new ArrayList<>(), queue=new ArrayList<>();
    private int lastTrack;
    private boolean musicActive=false;
    private float musicVolume=.42f;
    public boolean muted = false;
    private final int[] sfx = new int[16]; // indexado pelo codigo de evento do Game
    private int clickId;

    public Audio(Context ctx) {
        this.ctx = ctx;
        // A trilha legada permanece no repertório. Faixas adicionais são opcionais,
        // para que builds sem novos arquivos de áudio continuem funcionando.
        tracks.add(R.raw.musica);
        for(int i=1;i<=3;i++){
            int id=ctx.getResources().getIdentifier("musica_"+i,"raw",ctx.getPackageName());
            if(id!=0)tracks.add(id);
        }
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
    }

    public void playEvent(int code) {
        if (muted || pool == null || code <= 0 || code >= sfx.length || sfx[code] == 0) return;
        float vol = (code == Game.EV_EXPLOSION || code == Game.EV_MINE_BOOM) ? 1f : 0.8f;
        if (code == Game.EV_HIT) vol = 0.55f;
        try { pool.play(sfx[code], vol, vol, 1, 0, 0.96f + (float) Math.random() * 0.08f); }
        catch (Exception ignored) {}
    }

    public void click() {
        if (!muted && pool != null) {
            try { pool.play(clickId, 0.7f, 0.7f, 1, 0, 1f); } catch (Exception ignored) {}
        }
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
        try{
            if(music!=null){music.release();music=null;}
            lastTrack=nextTrack();
            music=MediaPlayer.create(ctx,lastTrack);
            if(music==null)return;
            music.setLooping(tracks.size()==1);
            music.setVolume(musicVolume,musicVolume);
            music.setOnCompletionListener(player->{
                synchronized(Audio.this){
                    if(player==music&&musicActive&&!muted)playNextTrack();
                }
            });
            music.start();
        }catch(Exception ignored){}
    }
    public synchronized void startMusic() {
        if(muted)return;
        musicActive=true;
        try{
            if(music==null)playNextTrack();else if(!music.isPlaying())music.start();
        }catch(Exception ignored){}
    }
    public synchronized void setMusicIntensity(boolean arena) {
        musicVolume=arena?.62f:.42f;
        try{if(music!=null)music.setVolume(musicVolume,musicVolume);}catch(Exception ignored){}
    }
    public synchronized void pauseMusic() {
        musicActive=false;
        try{if(music!=null&&music.isPlaying())music.pause();}catch(Exception ignored){}
    }
    public synchronized void setMuted(boolean m) {
        muted=m;
        if(m)pauseMusic(); else startMusic();
    }

    public synchronized void release() {
        musicActive=false;
        try { if (music != null) { music.release(); music = null; } } catch (Exception ignored) {}
        try { if (pool != null) { pool.release(); pool = null; } } catch (Exception ignored) {}
    }
}
