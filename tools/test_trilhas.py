#!/usr/bin/env python3
"""Regressão das trilhas e rotação. FFmpeg/FFprobe, NumPy e JDK 17+.
Testa o Audio.java Android real usando doubles de mídia (sem dispositivo físico),
o shuffle desktop e a leitura PCM do empacotamento Java.
"""
import json
import re
import shutil
import subprocess
import tempfile
from pathlib import Path

import numpy as np

ROOT=Path(__file__).resolve().parent.parent
RAW=ROOT/"app/src/main/res/raw"
CORE=ROOT/"app/src/main/java/com/bruno/smash"

def run(*args):
    return subprocess.check_output(args)

def java_compile(out,*files):
    javac=shutil.which("javac")
    cmd=[javac] if javac else ["java","-m","jdk.compiler/com.sun.tools.javac.Main"]
    subprocess.run(cmd+["-encoding","UTF-8","-d",str(out)]+list(map(str,files)),check=True)

def inspect():
    titles=set();fingerprints=[]
    for i in range(1,4):
        file=RAW/f"musica_{i}.ogg"
        data=json.loads(run("ffprobe","-v","error","-show_streams","-of","json",str(file)))
        a=data["streams"][0]
        assert a["codec_name"]=="vorbis" and int(a["sample_rate"])==32000 and a["channels"]==2
        assert 60<float(a["duration"])<95
        title=a["tags"]["title"];titles.add(title)
        x=np.frombuffer(run("ffmpeg","-v","error","-i",str(file),"-f","f32le","-acodec","pcm_f32le","-"),dtype="<f4").reshape(-1,2)
        peak=float(abs(x).max())
        rms=float(np.sqrt(np.mean(x*x)))
        side=float(np.sqrt(np.mean((x[:,0]-x[:,1])**2)))
        chunks=x[:(len(x)//128000)*128000].reshape(-1,128000,2)
        dynamics=np.sqrt(np.mean(chunks*chunks,axis=(1,2)))
        assert .4<peak<.93 and .06<rms<.30
        assert side>rms*.14, "not a meaningful stereo mix"
        assert dynamics.max()>dynamics.min()*1.4
        assert not (np.abs(x)>=1).any()
        assert np.sqrt(np.mean(x[-1600:]**2))<.015
        assert file.stat().st_size<1100000
        fingerprints.append(np.abs(np.fft.rfft(x[32000:64000,0]))[:1000])
        print(f"{title}: {a['duration']} s / {file.stat().st_size//1024} KiB / pico {peak:.3f} / RMS {rms:.3f} / estéreo {side:.3f}")
    assert len(titles)==3
    for i in range(3):
        for j in range(i):
            assert np.corrcoef(fingerprints[i],fingerprints[j])[0,1]<.85
    for name in ["pickup_health","pickup_shield","vortex","fortress","blink","drain","combo"]:
        import wave
        with wave.open(str(RAW/f"sfx_{name}.wav"),"rb") as w:
            assert w.getnchannels()==1 and w.getframerate()==22050 and w.getsampwidth()==2
            assert 0.2<w.getnframes()/22050<1
            x=np.frombuffer(w.readframes(w.getnframes()),dtype="<i2")
            assert 2000<np.max(np.abs(x.astype(np.int32)))<32000

def write(path,data):
    path.parent.mkdir(parents=True,exist_ok=True)
    path.write_text(data,encoding="utf-8")
    return path

def rotation(tmp):
    src=tmp/"src"
    constants=dict((k,int(v)) for k,v in re.findall(r"\b(EV_[A-Z0-9_]+)\s*=\s*(\d+)",(CORE/"Game.java").read_text()))
    game=write(src/"com/bruno/smash/Game.java","package com.bruno.smash; public class Game {"+
        "".join(f" public static final int {k}={v};" for k,v in constants.items())+"}")
    resnames=sorted(p.stem for p in RAW.iterdir() if p.suffix in (".wav",".ogg"))
    r=write(src/"com/bruno/smash/R.java","package com.bruno.smash; public class R { public static class raw {"+
        "".join(f" public static final int {name}={n+1};" for n,name in enumerate(resnames))+"}}")
    files=[game,r,
      write(src/"android/content/Context.java",'''package android.content;
        public class Context {
          private final Resources res; public Context(boolean modern){res=new Resources(modern);}
          public Resources getResources(){return res;} public String getPackageName(){return "com.bruno.smash";}
        }'''),
      write(src/"android/content/Resources.java",'''package android.content;
        import com.bruno.smash.R;
        public class Resources { boolean modern; Resources(boolean b){modern=b;}
          public int getIdentifier(String n,String type,String pkg){
            try{return modern?R.raw.class.getField(n).getInt(null):0;}catch(Exception e){return 0;}
          }
        }'''),
      write(src/"android/media/AudioAttributes.java",'''package android.media;
        public class AudioAttributes {public static final int USAGE_GAME=1,CONTENT_TYPE_SONIFICATION=2,CONTENT_TYPE_MUSIC=3;
          public static class Builder { public Builder setUsage(int x){return this;}
            public Builder setContentType(int x){return this;} public AudioAttributes build(){return new AudioAttributes();}}
        }'''),
      write(src/"android/media/MediaPlayer.java",'''package android.media;
        import android.content.Context;
        public class MediaPlayer {public static MediaPlayer latest; public static int updates;
          public static int reject=0; public int id; public boolean looping,playing,released;public float volume;
          interface Listener {void done(MediaPlayer p);} private OnCompletionListener listener;
          public interface OnCompletionListener {void onCompletion(MediaPlayer p);}
          public static MediaPlayer create(Context c,int id,AudioAttributes a,int s){
            if(id==reject)return null; MediaPlayer p=new MediaPlayer();p.id=id;latest=p;updates++;return p;}
          public void setLooping(boolean b){looping=b;} public void setVolume(float l,float r){volume=l;}
          public void setOnCompletionListener(OnCompletionListener l){listener=l;}
          public void start(){playing=true;}public void pause(){playing=false;}
          public boolean isPlaying(){return playing;}public void release(){released=true;playing=false;}
          public void complete(){playing=false;if(listener!=null)listener.onCompletion(this);}
        }'''),
      write(src/"android/media/SoundPool.java",'''package android.media;
        import android.content.Context;
        public class SoundPool {public static int last;public static boolean released;public static float gain;public static int stream,stops;
          public static class Builder {public Builder setMaxStreams(int n){return this;}public Builder setAudioAttributes(AudioAttributes a){return this;}
            public SoundPool build(){return new SoundPool();}}
          public int load(Context c,int id,int priority){return id;}
          public int play(int id,float l,float r,int pri,int loop,float speed){last=id;gain=l;return ++stream;}public void setVolume(int id,float l,float r){gain=l;}public void stop(int id){stops++;}public void release(){released=true;}
        }'''),
      write(src/"com/bruno/smash/MusicAndroidTest.java",'''package com.bruno.smash;
        import android.content.Context; import android.media.MediaPlayer; import android.media.SoundPool; import java.util.*;
        public class MusicAndroidTest {
          static void check(boolean b){if(!b)throw new AssertionError();}
          public static void main(String[] args){
            Audio a=new Audio(new Context(true));a.startMusic();
            Set<Integer> expected=Set.of(R.raw.musica_1,R.raw.musica_2,R.raw.musica_3);
            int prev=0;
            for(int r=0;r<30;r++){
                Set<Integer> seen=new HashSet<>();
                for(int n=0;n<3;n++){
                    MediaPlayer p=MediaPlayer.latest;check(p.id!=prev&&expected.contains(p.id)&&p.playing&&!p.looping&&!p.released);
                    seen.add(p.id);prev=p.id;p.complete();check(p.released);
                }
                check(seen.equals(expected));
            }
            MediaPlayer p=MediaPlayer.latest; int updates=MediaPlayer.updates;
            a.setMusicIntensity(true);check(Math.abs(p.volume-.62f)<.001f);
            a.pauseMusic();check(!p.playing);p.complete();check(MediaPlayer.updates==updates);
            a.startMusic();check(p.playing&&MediaPlayer.latest==p);
            a.setMuted(true);check(!p.playing);SoundPool.last=0;a.playEvent(Game.EV_COMBO);check(SoundPool.last==0);
            a.setMuted(false);check(p.playing);
            int[] cues={R.raw.sfx_pickup_health,R.raw.sfx_pickup_shield,R.raw.sfx_vortex,R.raw.sfx_fortress,R.raw.sfx_blink,R.raw.sfx_drain,R.raw.sfx_combo};
            for(int i=0;i<cues.length;i++){a.playEvent(16+i);check(SoundPool.last==cues[i]);}
            a.setMusicIntensity(false);check(Math.abs(p.volume-.42f)<.001f);
            a.setMusicVolume(.5f);check(Math.abs(p.volume-.21f)<.001f);
            a.setEffectsVolume(.25f);a.playEvent(Game.EV_HIT);check(Math.abs(SoundPool.gain-.1375f)<.001f);
            check(Math.abs(p.volume-.21f)<.001f);
            a.setEffectsVolume(0f);check(SoundPool.gain==0f);SoundPool.last=0;a.click();check(SoundPool.last==0);
            a.setMusicVolume(0);check(p.volume==0f);
            a.setEffectsVolume(1);a.click();check(SoundPool.last!=0&&p.volume==0f);
            a.setMuted(true);check(!p.playing&&SoundPool.stops>0);
            a.setMuted(false);check(p.playing&&p.volume==0f);
            a.setMusicVolume(1f);check(Math.abs(p.volume-.42f)<.001f);
            a.release();check(p.released&&SoundPool.released);
            Audio legacy=new Audio(new Context(false));legacy.startMusic();check(MediaPlayer.latest.id==R.raw.musica&&MediaPlayer.latest.looping);legacy.release();
            MediaPlayer.reject=R.raw.musica_2;Audio partial=new Audio(new Context(true));partial.startMusic();
            for(int i=0;i<12;i++){check(MediaPlayer.latest.id!=MediaPlayer.reject);MediaPlayer.latest.complete();}
            partial.release();System.out.println("OK Android: 30 rodadas sem repetição, pausa, mudo, volume, 7 SFX e reservas.");
          }
        }''')]
    out=tmp/"android-classes";out.mkdir()
    java_compile(out,*(files+[CORE/"Audio.java"]))
    subprocess.run(["java","-cp",str(out),"com.bruno.smash.MusicAndroidTest"],check=True)

    desktop=tmp/"desktop-classes";desktop.mkdir()
    platform=write(src/"com/bruno/smash/Platform.java","package com.bruno.smash; class Platform {}")
    test=write(src/"com/bruno/smash/MusicDesktopTest.java",'''package com.bruno.smash;
        import java.util.*;import javax.sound.sampled.*;import java.io.File;
        public class MusicDesktopTest {
          static void check(boolean b){if(!b)throw new AssertionError();}
          public static void main(String[] args)throws Exception {
            List<String> tracks=List.of("a","b","c"); Audio.Rotation r=new Audio.Rotation(tracks,new Random(123));
            String prev="";
            for(int i=0;i<100;i++){Set<String> seen=new HashSet<>();
                for(int n=0;n<3;n++){String next=r.next();check(!prev.equals(next));seen.add(next);prev=next;}
                check(seen.equals(new HashSet<>(tracks)));
            }
            Audio.Rotation one=new Audio.Rotation(List.of("legacy"),new Random(1));check(one.next().equals(one.next()));
            for(int i=1;i<=3;i++)try(AudioInputStream in=AudioSystem.getAudioInputStream(new File(args[0],"musica_"+i+".wav"))){
                check(in.getFormat().getChannels()==2);check(in.getFormat().getSampleRate()==22050);check(in.getFrameLength()>22050*60);
            }
            System.out.println("OK desktop: 100 rodadas sem repetição; 3 WAVs lidos pelo Java Sound.");
          }
        }''')
    pcm=tmp/"pcm"
    subprocess.run(["bash",str(ROOT/"tools/preparar_trilhas.sh"),str(pcm)],check=True)
    java_compile(desktop,game,platform,ROOT/"desktop/Audio.java",test)
    subprocess.run(["java","-cp",str(desktop),"com.bruno.smash.MusicDesktopTest",str(pcm)],check=True)

if __name__=="__main__":
    inspect()
    with tempfile.TemporaryDirectory(prefix="smash-music-test-") as folder:
        rotation(Path(folder))
    print("OK trilhas e playlist.")
