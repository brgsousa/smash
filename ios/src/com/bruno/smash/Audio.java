package com.bruno.smash;

    /*-[
    #import <AVFoundation/AVFoundation.h>
    static NSMutableDictionary *sounds;
    ]-*/

class Audio {

    boolean muted;
    private float volume=.42f;
    private final String[] soundsByCode={"click","batida","explosao","serra","turbo","martelo",
        "onda","missil","mina","tesla","emp",null,"contagem","vai","vitoria","explosao"};
    Audio(Platform app){}
    private native void play(String key,float level,boolean loop) /*-[
        dispatch_async(dispatch_get_main_queue(),^{
            if(!sounds) sounds=[NSMutableDictionary dictionary];
            AVAudioPlayer *player=sounds[key];
            if(!player && level>0){
                NSURL *url=[NSBundle.mainBundle URLForResource:key withExtension:@"wav"];
                if(!url) return;
                player=[[AVAudioPlayer alloc] initWithContentsOfURL:url error:nil];
                sounds[key]=player;
            }
            if(level<=0){[player pause];return;}
            player.volume=level;
            player.numberOfLoops=loop?-1:0;
            if(!loop) player.currentTime=0;
            [player play];
        });
    ]-*/;
    void playEvent(int n){
        if(!muted && n>=0 && n<soundsByCode.length && soundsByCode[n]!=null)
            play("sfx_"+soundsByCode[n],.8f,false);
    }
    void click(){playEvent(0);}
    void setMuted(boolean m){muted=m;if(m)pauseMusic();else startMusic();}
    void startMusic(){if(!muted)play("musica",volume,true);}
    void pauseMusic(){play("musica",0,true);}
    void setMusicIntensity(boolean arena){volume=arena?.62f:.42f;startMusic();}
    void release(){pauseMusic();}
}
