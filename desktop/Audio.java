package com.bruno.smash;

import javax.sound.sampled.*;

/** Usa os mesmos WAV do APK. Sem dispositivo de áudio, o jogo continua em silêncio. */
class Audio {
    boolean muted;
    private final Clip[] clips = new Clip[16];
    private final Clip music;
    Audio(Platform app) {
        music = load("musica");
        String[] names = {"click","batida","explosao","serra","turbo","martelo","onda",
            "missil","mina","tesla","emp",null,"contagem","vai","vitoria","explosao"};
        for (int i=0;i<names.length;i++) if (names[i]!=null) clips[i] = load("sfx_"+names[i]);
        setMusicIntensity(false);
    }
    private Clip load(String name) {
        try (var stream = AudioSystem.getAudioInputStream(getClass().getResource("/raw/"+name+".wav"))) {
            Clip clip = AudioSystem.getClip();
            clip.open(stream);
            return clip;
        } catch (Exception unavailable) { return null; }
    }
    void playEvent(int code) {
        if (muted || code<0 || code>=clips.length || clips[code]==null) return;
        Clip c = clips[code];
        c.stop();
        c.setFramePosition(0);
        c.start();
    }
    void click() { playEvent(0); }
    void startMusic() { if (!muted && music!=null) music.loop(Clip.LOOP_CONTINUOUSLY); }
    void pauseMusic() { if (music!=null) music.stop(); }
    void setMuted(boolean m) { muted=m; if(m) pauseMusic(); else startMusic(); }
    void setMusicIntensity(boolean arena) {
        if (music!=null && music.isControlSupported(FloatControl.Type.MASTER_GAIN))
            ((FloatControl)music.getControl(FloatControl.Type.MASTER_GAIN)).setValue(arena ? -4f : -8f);
    }
    void release() {
        if (music!=null) music.close();
        for (Clip c:clips) if(c!=null) c.close();
    }
}
