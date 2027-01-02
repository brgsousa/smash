package com.bruno.smash;

    /*-[
    #import <AVFoundation/AVFoundation.h>
    static NSMutableDictionary *sounds;
    static NSMutableDictionary<NSString *,NSNumber *> *soundLevels;
    static float smashEffectsLevel=1.f;
    static AVAudioPlayer *smashMusic;
    static NSMutableArray<NSString *> *smashQueue;
    static NSArray<NSString *> *smashTracks;
    static NSString *smashLast;
    static BOOL smashMusicActive;
    static float smashMusicLevel=.42f;
    static void SmashNextTrack(void);

    @interface SmashMusicDelegate : NSObject <AVAudioPlayerDelegate>
    @end
    @implementation SmashMusicDelegate
    - (void)audioPlayerDidFinishPlaying:(AVAudioPlayer *)player successfully:(BOOL)ok {
        if(player==smashMusic && smashMusicActive) SmashNextTrack();
    }
    @end
    static SmashMusicDelegate *smashDelegate;

    static void SmashFindTracks(void) {
        if(smashTracks) return;
        NSMutableArray<NSString *> *list=[NSMutableArray array];
        for(int i=1;i<=3;i++){
            NSString *key=[NSString stringWithFormat:@"musica_%d",i];
            if([NSBundle.mainBundle URLForResource:key withExtension:@"wav"]) [list addObject:key];
        }
        if(!list.count)[list addObject:@"musica"];
        smashTracks=[list copy];smashQueue=[NSMutableArray array];
    }
    static NSString *SmashPickTrack(void) {
        if(!smashQueue.count){
            [smashQueue addObjectsFromArray:smashTracks];
            for(NSUInteger i=smashQueue.count;i>1;i--)
                [smashQueue exchangeObjectAtIndex:i-1 withObjectAtIndex:arc4random_uniform((uint32_t)i)];
            if(smashQueue.count>1 && [smashQueue.firstObject isEqualToString:smashLast])
                [smashQueue exchangeObjectAtIndex:0 withObjectAtIndex:1];
        }
        NSString *key=smashQueue.firstObject;
        if(key)[smashQueue removeObjectAtIndex:0];
        return key;
    }
    static BOOL SmashOpenTrack(NSString *key) {
        if(!key)return NO;
        NSURL *url=[NSBundle.mainBundle URLForResource:key withExtension:@"wav"];
        if(!url)return NO;
        AVAudioPlayer *p=[[AVAudioPlayer alloc] initWithContentsOfURL:url error:nil];
        if(!p)return NO;
        if(!smashDelegate)smashDelegate=[SmashMusicDelegate new];
        p.delegate=smashDelegate;p.volume=smashMusicLevel;
        p.numberOfLoops=(smashTracks.count==1 || [key isEqualToString:@"musica"])?-1:0;
        smashMusic=p;
        if(![p play]){smashMusic=nil;return NO;}
        smashLast=key;return YES;
    }
    static void SmashNextTrack(void) {
        if(!smashMusicActive)return;
        smashMusic.delegate=nil;[smashMusic stop];smashMusic=nil;
        SmashFindTracks();
        for(NSUInteger i=0;i<smashTracks.count;i++)if(SmashOpenTrack(SmashPickTrack()))return;
        SmashOpenTrack(@"musica");
    }
    ]-*/

class Audio {
    volatile boolean muted;
    private float intensity=.42f;
    private float musicVolume=1f, effectsVolume=1f;
    private float musicGain(){return intensity*musicVolume;}
    private static float clampVolume(float value){
        return Float.isNaN(value)?0f:Math.max(0f,Math.min(1f,value));
    }
    private final String[] soundsByCode={"click","batida","explosao","serra","turbo","martelo",
        "onda","missil","mina","tesla","emp",null,"contagem","vai","vitoria","explosao",
        "pickup_health","pickup_shield","vortex","fortress","blink","drain","combo","tesla",null,"emp"};
    Audio(Platform app){}
    private native void play(String key,float level) /*-[
        dispatch_async(dispatch_get_main_queue(),^{
            if(!sounds) sounds=[NSMutableDictionary dictionary];
            if(!soundLevels) soundLevels=[NSMutableDictionary dictionary];
            if(smashEffectsLevel==0.f)return;
            AVAudioPlayer *player=sounds[key];
            if(!player){
                NSURL *url=[NSBundle.mainBundle URLForResource:key withExtension:@"wav"];
                if(!url) return;
                player=[[AVAudioPlayer alloc] initWithContentsOfURL:url error:nil];
                if(!player)return;
                sounds[key]=player;
            }
            soundLevels[key]=@(level);
            player.volume=level*smashEffectsLevel;player.numberOfLoops=0;player.currentTime=0;
            [player play];
        });
    ]-*/;
    private native void controlEffects(float level,boolean stop) /*-[
        dispatch_async(dispatch_get_main_queue(),^{
            smashEffectsLevel=level;
            for(NSString *key in sounds) {
                AVAudioPlayer *player=sounds[key];
                if(stop)[player stop];
                else player.volume=[soundLevels[key] floatValue]*level;
            }
        });
    ]-*/;
    private native void controlMusic(int action,float level) /*-[
        dispatch_async(dispatch_get_main_queue(),^{
            smashMusicLevel=level;
            switch(action){
                case 0:
                    smashMusicActive=NO;[smashMusic pause];break;
                case 1:
                    smashMusicActive=YES;
                    if(!smashMusic || smashMusic.currentTime>=smashMusic.duration)SmashNextTrack();
                    else {smashMusic.volume=level;[smashMusic play];}
                    break;
                case 2:
                    smashMusic.volume=level;break;
                case 3:
                    smashMusicActive=NO;smashMusic.delegate=nil;[smashMusic stop];smashMusic=nil;
                    smashTracks=nil;smashQueue=nil;smashLast=nil;smashDelegate=nil;
                    for(AVAudioPlayer *p in sounds.allValues)[p stop];sounds=nil;soundLevels=nil;break;
            }
        });
    ]-*/;
    void playEvent(int n){
        if(!muted && effectsVolume>0f && n>=0 && n<soundsByCode.length && soundsByCode[n]!=null)
            play("sfx_"+soundsByCode[n],n==Game.EV_BLINK||n==Game.EV_DRAIN?.58f:.8f);
    }
    void click(){playEvent(0);}
    void setMusicVolume(float value){musicVolume=clampVolume(value);controlMusic(2,musicGain());}
    void setEffectsVolume(float value){effectsVolume=clampVolume(value);controlEffects(effectsVolume,muted);}
    void setMuted(boolean m){muted=m;if(m){pauseMusic();controlEffects(effectsVolume,true);}else startMusic();}
    void startMusic(){if(!muted)controlMusic(1,musicGain());}
    void pauseMusic(){controlMusic(0,musicGain());}
    void setMusicIntensity(boolean arena){intensity=arena?.62f:.42f;controlMusic(2,musicGain());}
    void release(){controlMusic(3,musicGain());}
}
