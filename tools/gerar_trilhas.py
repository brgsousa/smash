#!/usr/bin/env python3
"""Três composições originais de S.M.A.S.H. — sintetizadores, bateria e orquestra híbrida.

Sem amostras externas. Reproduzível com NumPy, SciPy e FFmpeg/libvorbis.
As partituras são progressões, melodias e arranjos escritos para este jogo.
Os WAVs intermediários ficam em diretório temporário; apenas Vorbis estéreo vai no APK.
"""
from dataclasses import dataclass
from pathlib import Path
import math
import subprocess
import tempfile
import wave

import numpy as np
from scipy import signal, ndimage

SR = 32000
TAU = 2 * np.pi
OUT = Path(__file__).resolve().parent.parent / "app/src/main/res/raw"

def hz(midi):
    return 440 * 2 ** ((midi - 69) / 12)

def time(n):
    return np.arange(max(1, int(SR * n)), dtype=np.float32) / SR

def band(x, f1, f2=None):
    sos = signal.butter(2, [f1, f2] if f2 else f1,
                        "bandpass" if f2 else "highpass", fs=SR, output="sos")
    return signal.sosfilt(sos, x).astype(np.float32)

def envelope(t, attack, release, length):
    return np.minimum(1., t / max(.001, attack)) * np.minimum(1., (length-t) / max(.001, release))

def sat(x, amount=1.0):
    return np.tanh(x * amount) / np.tanh(amount)

def norm(x):
    return x / max(.0001, float(np.max(np.abs(x))))

class Synth:
    def __init__(self, seed):
        self.rng = np.random.default_rng(seed)

    def noise(self, t):
        return self.rng.standard_normal(len(t)).astype(np.float32)

    def kick(self):
        t = time(.58)
        # Exponential pitch drop, separately shaped transient and resonant sub body.
        p = TAU * (48*t + (150/42.)*(1-np.exp(-42*t)))
        sub = np.sin(p)*np.exp(-t*9.1)
        beater = norm(band(self.noise(t), 2100, 9000))*np.exp(-t*185)
        return sat((.98*sub+.16*beater)*np.minimum(1,t/.0015), 1.35)

    def snare(self, big=False):
        n = .48 if big else .32
        t = time(n)
        body = np.sin(TAU*(180*t+2.4*(1-np.exp(-30*t))))*np.exp(-t*27)
        wire = norm(band(self.noise(t), 740, 10500))*np.exp(-t*(10 if big else 17))
        clap = np.zeros_like(t)
        for d in [0,.013,.026]:
            j=int(d*SR); u=t[:len(t)-j]
            clap[j:] += norm(band(self.noise(u), 950, 7000))*np.exp(-u*47)*.23
        return sat((.43*body+wire*.76+clap)*np.minimum(1,t/.0025),1.05)

    def hat(self, opened=False):
        t = time(.46 if opened else .105)
        metallic = sum(np.sin(TAU*f*t+1.7*np.sin(TAU*g*t)) for f,g in
                       [(6103,1847),(7846,2053),(4821,3895),(9037,1451)])/4
        airy=norm(band(self.noise(t), 5100, 14500))
        return (.54*airy+.46*metallic)*np.exp(-t*(10 if opened else 37))*np.minimum(1,t/.002)

    def tom(self, note=43):
        t=time(.46); f=hz(note)
        p=TAU*(f*t + f*.52/13*(1-np.exp(-13*t)))
        return sat((np.sin(p)+.17*np.sin(2.2*p)+.07*norm(band(self.noise(t),900,6000))*np.exp(-t*110))*np.exp(-t*11)*np.minimum(1,t/.002),1.25)

    def metal(self, pitch=360):
        t=time(.75); x=np.zeros_like(t)
        for i, r in enumerate([1,1.38,1.91,2.72,3.83,5.47]):
            x+=np.sin(TAU*pitch*r*t+(1.7/(i+1))*np.exp(-t*9)*np.sin(TAU*pitch*.719*t))*np.exp(-t*(6+i*2))/(i+1)
        return norm(x)*np.minimum(1,t/.0025)

    def impact(self):
        t=time(1.85)
        low=np.sin(TAU*(38*t+68/9*(1-np.exp(-t*9))))*np.exp(-t*4)
        hiss=norm(band(self.noise(t),220,7600))*np.exp(-t*3.3)
        return sat((low*.8+hiss*.5)*np.minimum(1,t/.006),1.4)

    def swell(self, length):
        t=time(length); ramp=(t/length)**2
        wind=norm(band(self.noise(t),350,9500))
        resonance=np.sin(TAU*(160*t+100*t*t/max(.1,length)))
        return (.6*wind+.16*resonance)*ramp*np.minimum(1,(length-t)/.035)

    def bass(self, note, length, mode="pulse"):
        release=.12 if mode=="reese" else .075
        t=time(length+release); f=hz(note)
        e=envelope(t,.012,release,length+release)
        bend=TAU*(f*t+f*.003*np.sin(TAU*3.4*t))
        sub=np.sin(bend)
        cut=(950 if mode=="pulse" else 1650)*(np.exp(-t*1.6)*.73+.27)
        upper=np.zeros_like(t); limit=min(18,int(14000/f))
        for h in range(2,limit):
            damp=1/(1+(f*h/cut)**3)
            upper += np.sin(bend*h+.3*np.sin(TAU*.65*t))*damp/h
            if mode=="reese":
                upper += np.sin(TAU*f*1.006*h*t)*damp/h*.45
                upper += np.sin(TAU*f*.994*h*t)*damp/h*.45
        return sat((.9*sub+.64*upper)*e,1.12)

    def pad(self, note, length, kind="analog"):
        rel=.85 if kind=="strings" else 1.1
        t=time(length+rel); f=hz(note); out=np.zeros_like(t)
        attack=.32 if kind=="strings" else .47
        e=envelope(t,attack,rel,length+rel)
        # Gentle bow/oscillator instability rather than square-wave "chip" timbre.
        wobble=.18*np.sin(TAU*(4.6+note*.008)*t)*(1-np.exp(-t*.9))
        if kind=="strings":cutoff=2400*(.7+.3*np.sin(t*.8)**2)
        else:cutoff=1300*(.54+.46*np.sin(t*.64+.3)**2)
        for d in [-.005,0,.004]:
            phase=TAU*f*(1+d)*t+wobble+self.rng.uniform(0,TAU)
            for h in range(1,min(12,int(13500/f))):
                weight=1/(h**(1.2 if kind=="strings" else 1.5))
                damp=1/(1+(f*h/cutoff)**2)
                out += np.sin(h*phase)*weight*damp
        return out*.30*e*(.86+.14*np.sin(TAU*.42*t+note))

    def pluck(self, note, length, dark=False):
        t=time(length+.28); f=hz(note)
        p=TAU*f*t
        mod=(2.8 if not dark else 1.45)*np.exp(-t*7)
        x=.7*np.sin(p+mod*np.sin(p*2.002))+.24*np.sin(2.003*p+.7*np.sin(p*.997))
        x += .14*np.sin(p*1.003+1.2)
        return x*np.exp(-t*(4.6 if dark else 3.4))*envelope(t,.012,.22,length+.28)

    def lead(self, note, length, kind="synth"):
        rel=.19 if kind=="synth" else .34
        t=time(length+rel); f=hz(note)
        env=envelope(t,.055 if kind=="synth" else .13,rel,length+rel)
        vib=.22*np.sin(TAU*5.1*t)*(1-np.exp(-t*3.2))
        p=TAU*f*t+vib
        x=np.sin(p)*.74
        if kind=="brass":
            swell=1-np.exp(-t*5)
            x+=np.sin(2*p)*.35*swell + np.sin(3*p)*.19*swell + np.sin(4*p)*.08*swell
            x+=np.sin(TAU*f*.996*t)*.30+np.sin(TAU*f*1.004*t)*.30
        else:
            for h in range(2,min(9,int(13000/f))):
                x += np.sin(p*h)/(h**1.6)*(1/(1+(f*h/3500)**2))
            x += np.sin(TAU*f*.995*t)*.27 + np.sin(TAU*f*1.004*t)*.25
        return sat(x*.66*env,1.12)

@dataclass
class Form:
    title: str
    bpm: int
    bars: int
    style: str
    seed: int
    # Chords are explicit midi-note voicings, not generated random melodies.
    chords: tuple
    roots: tuple
    melody: tuple
    response: tuple

FORMS = [
    Form("Forja elétrica", 126, 40, "techno", 341,
         ((53,57,60,64),(53,58,62,69),(53,57,60,67),(52,55,60,62),
          (53,57,60,64),(55,58,62,65),(52,57,61,67),(52,55,58,61)),
         (38,34,41,36,38,43,33,33),
         ((0,69,.64),(1.5,65,.42),(2.25,64,.58),(3.25,72,.56),
          (4.0,70,.83),(5.5,65,.42),(6.25,67,.50),(7.25,64,.55),
          (8,69,1.22),(9.75,72,.36),(10.5,74,.84),(12,67,.72),
          (13.5,65,.52),(14.5,64,1.13)),
         ((0,74,1.20),(2.0,69,.5),(3,76,.7),(4.5,77,.47),(5.25,74,.55),
          (6.25,72,1.5),(8.0,81,.66),(9.5,77,.8),(11,76,.52),(12,74,1.7),(14.5,69,1.1))),
    Form("Circuito de fuga", 144, 40, "breakbeat", 822,
         ((54,57,61,64),(55,59,62,66),(52,56,59,64),(54,57,61,69),
          (54,57,61,64),(54,59,62,66),(55,59,62,67),(53,57,59,65)),
         (42,43,40,42,42,35,43,37),
         ((0.25,73,.44),(1.0,69,.42),(2.5,71,.72),(3.5,66,.34),
          (4.5,67,.38),(5.25,71,.55),(6.5,74,.65),(7.5,73,.36),
          (8.5,68,.56),(9.5,71,.42),(10.75,76,.74),(12,73,.5),(13,69,.38),(14.5,66,1.15)),
         ((0,66,1.4),(2.25,69,.6),(3.25,73,.4),(4,74,.85),(5.5,78,.44),
          (6.5,76,.65),(8.0,80,.75),(9.75,76,.42),(10.5,71,.65),(12,73,1.08),(13.75,69,.52),(14.75,68,.90))),
    Form("Horizonte de ferro", 112, 36, "hybrid", 1703,
         ((55,58,62,69),(54,57,60,62),(55,58,63,67),(55,60,63,70),
          (55,58,62,67),(57,60,65,69),(55,58,63,67),(54,57,62,69)),
         (43,42,39,36,43,41,39,38),
         ((0,62,1.30),(2,67,.75),(3.25,65,.62),(4.0,66,1.5),(6.25,69,1.4),
          (8,70,1.4),(10,67,.65),(11,74,.7),(12,72,1.35),(14.0,67,1.65)),
         ((0,79,1.42),(2,74,1.2),(4,69,.65),(5,72,.5),(6.0,78,1.65),
          (8,77,1.22),(9.75,74,.65),(11.0,70,.7),(12,72,1.2),(14,69,1.4)))
]

class Track:
    def __init__(self, form):
        self.f=form;self.s=Synth(form.seed);self.rng=self.s.rng
        self.beat=60/form.bpm;self.length=form.bars*4*self.beat+1.3
        self.n=int(self.length*SR)
        self.drums=np.zeros((self.n,2),np.float32)
        self.low=np.zeros_like(self.drums);self.harmony=np.zeros_like(self.drums)
        self.lead=np.zeros_like(self.drums);self.fx=np.zeros_like(self.drums)
        self.kicks=[]
        s=self.s
        self.samples=dict(kick=s.kick(),snare=s.snare(),big=s.snare(True),
                          hat=s.hat(),open=s.hat(True),tom_hi=s.tom(48),tom_lo=s.tom(39),
                          metal=s.metal(),metal2=s.metal(421),impact=s.impact())

    def add(self, group, snd, beat, amp, pan=0):
        offset=int(round(beat*self.beat*SR))
        if offset<0:
            snd=snd[-offset:];offset=0
        if offset>=self.n:return
        end=min(self.n,offset+len(snd));a=snd[:end-offset]*amp
        pan=float(np.clip(pan,-1,1))
        group[offset:end,0]+=a*math.sqrt((1-pan)/2)
        group[offset:end,1]+=a*math.sqrt((1+pan)/2)

    def hit(self, name, beat, gain, pan=0):
        if name=="kick":self.kicks.append(beat)
        self.add(self.drums,self.samples[name],beat,gain,pan)

    def music(self):
        f=self.f
        sections=("intro","groove","drive","air","final","outro")
        for b in range(f.bars):
            if b<4:section=sections[0]
            elif b<12:section=sections[1]
            elif b<20:section=sections[2]
            elif b<26:section=sections[3]
            elif b<f.bars-2:section=sections[4]
            else:section=sections[5]
            # Intro and closing establish/resolve the tonic. The rest uses 8-bar arcs.
            ch=(b if b<20 else b-20)%8
            if b==f.bars-1:ch=0
            root=f.roots[ch];voicing=f.chords[ch];t0=b*4
            active=section in ("groove","drive","final")
            lift=section in ("drive","final")
            air=section=="air"
            if b in [0,4,12,26]:
                if b>0:
                    self.add(self.fx,self.s.swell(self.beat*2),t0-2,.21,-.18)
                self.add(self.fx,self.samples["impact"],t0,.31 if b else .21,.0)
                self.hit("open",t0+.06,.22,-.3)
            if b in [19,25,f.bars-3]:
                self.add(self.fx,self.s.swell(self.beat*2.5),t0+1.5,.18,.22)
            # Legato pad voicings with spacing between octaves.
            harmon_amp={"intro":.095,"groove":.080,"drive":.105,"air":.125,"final":.115,"outro":.105}[section]
            for i,n in enumerate(voicing):
                self.add(self.harmony,self.s.pad(n,self.beat*(3.94 if b!=f.bars-1 else 3.7),
                                                "strings" if f.style=="hybrid" else "analog"),t0,harmon_amp,
                         [-.72,.30,-.30,.72][i])
            if lift or air:
                self.add(self.harmony,self.s.pad(voicing[0]+12,self.beat*3.65,"strings"),t0+.14,harmon_amp*.42,-.49)
                self.add(self.harmony,self.s.pad(voicing[-1]+12,self.beat*3.45,"analog"),t0+.26,harmon_amp*.30,.57)
            if f.style=="techno":
                self.techno(b,t0,root,voicing,active,lift,air)
            elif f.style=="breakbeat":
                self.breakbeat(b,t0,root,voicing,active,lift,air)
            else:
                self.hybrid(b,t0,root,voicing,active,lift,air)
            # Melodic themes repeat as composed phrases with responses and changed arrangement.
            if b in [4,8,12,16,26,30,34] and b+3<f.bars:
                theme=f.melody if b in [4,12,26] else f.response
                gain=.115 if b<12 else .145
                for pos,n,d in theme:
                    if pos+d>16: d=16-pos
                    snd=self.s.lead(n,d*self.beat,"brass" if f.style=="hybrid" else "synth")
                    self.add(self.lead,snd,t0+pos,gain,-.19 if b in [4,12,26] else .18)
                    if b>=26:
                        self.add(self.lead,self.s.pluck(n+12,min(.95,d)*self.beat,True),t0+pos+.035,.033,.57)
            if b in [20,22,24]:
                for k,n in enumerate([voicing[1]+12,voicing[2]+12,voicing[3]+12]):
                    self.add(self.lead,self.s.pluck(n,self.beat*.8,True),t0+k*1.25+.20,.092,(-1)**k*.54)
            if b==f.bars-1:
                self.add(self.lead,self.s.lead(voicing[0]+12,self.beat*2.7,"brass" if f.style=="hybrid" else "synth"),t0,.085,0)
        return self.mix()

    def techno(self,b,t,root,ch,active,lift,air):
        if active:
            for q in range(4):self.hit("kick",t+q,.65 if lift else .59)
            for q in (1,3):self.hit("snare",t+q,.39,.05)
            for k in range(8):
                self.hit("open" if k==7 else "hat",t+k*.5+.015*(k%2),
                         (.17 if k%2 else .10)*(1+.14*self.rng.random()),(-1)**k*.42)
            if lift:
                for k in [1,3,7,11,13,15]:self.hit("hat",t+k*.25,.075,(-1)**(k//2)*.65)
                for q,n in [(1.5,"metal"),(3.75,"metal2")]:self.hit(n,t+q,.09,.43 if q<2 else -.53)
            pattern=[(.45,root,.40),(1.45,root,.33),(2.23,root+12,.20),(2.75,root,.29),(3.48,root+(7 if b%2 else 0),.36)]
            if lift:pattern += [(0.12,root,.23),(1.88,root+12,.18)]
            for q,n,d in pattern:
                self.add(self.low,self.s.bass(n,d*self.beat),t+q,.25 if lift else .22)
        else:
            if b in (0,2,3,24,25):self.hit("kick",t,.43)
            if b<4 or b>=22:
                self.add(self.low,self.s.bass(root,2.9*self.beat),t,.19)
            for q in (0.5,2.5):self.hit("metal",t+q,.11,-.32)
        # Filtered arpeggio, rhythm evolves from spacious to propulsive.
        steps=[(0,ch[1]+12),(1.5,ch[3]+12),(2.5,ch[2]+12)] if not lift else [
            (.25,ch[0]+12),(.75,ch[2]+12),(1.5,ch[3]+12),(2.0,ch[1]+12),(2.75,ch[2]+12),(3.5,ch[3]+12)]
        for q,n in steps:self.add(self.lead,self.s.pluck(n,self.beat*.43),t+q,.064 if active else .078,(-1)**int(q*4)*.37)
        if b%4==3 and active:
            for q in [3,3.5,3.75]:self.hit("tom_lo" if q<3.5 else "tom_hi",t+q,.19,-.3+q%1*.8)

    def breakbeat(self,b,t,root,ch,active,lift,air):
        if active:
            kicks=[0,1.75,2.25,3.5] if b%2==0 else [0,.75,2.5,3.75]
            if b%4==3:kicks=[0,.5,2.0,2.75]
            for i,q in enumerate(kicks):self.hit("kick",t+q,.66-(i%2)*.1)
            self.hit("big",t+1,.49,-.08);self.hit("snare",t+3,.47,.08)
            if lift:self.hit("snare",t+2.75,.15,.42)
            for i in range(16):
                if i%2==0 or lift or (i in (3,7,15)):
                    self.hit("open" if i in (6,14) else "hat",t+i*.25+.025*(i%2),(.14 if i%4==2 else .072)+(i%2)*.025,(-1)**i*.47)
            for q,d,n in [(0,1.25,root), (1.5,.5,root+12),(2.03,1.1,root),(3.25,.58,root+(5 if b%2 else 0))]:
                self.add(self.low,self.s.bass(n,d*self.beat,"reese"),t+q,.30 if lift else .24)
            if lift:
                self.hit("metal2",t+.75,.10,-.55);self.hit("metal",t+2.5,.095,.57)
        else:
            if b in (0,2,3,24,25):
                self.hit("kick",t,.45)
                self.add(self.low,self.s.bass(root,2.5*self.beat,"reese"),t,.21)
            self.hit("metal",t+2,.14,.5)
        arp=[(.5,ch[2]+12),(1.75,ch[1]+12),(2.25,ch[3]+12),(3.5,ch[0]+24)]
        for q,n in arp:self.add(self.lead,self.s.pluck(n,self.beat*.30,True),t+q,.082 if not air else .11,(-1)**int(q*4)*.54)
        if b%4==3 and active:
            for i,q in enumerate([3,3.5,3.75]):self.hit("tom_hi" if i!=2 else "tom_lo",t+q,.20+.045*i,.32-i*.30)

    def hybrid(self,b,t,root,ch,active,lift,air):
        # Syncopated hybrid trailer percussion and rhythmic bowed ostinato.
        if active:
            for q in ([0,1.5,2.5,3.25] if b%2==0 else [0,1.25,2,3.5]):self.hit("kick",t+q,.59)
            for q in [1,3]:self.hit("big",t+q,.46,.07)
            for i,q in enumerate([.5,1.75,2.5,3.75]):self.hit("tom_lo" if i%2==0 else "tom_hi",t+q,.30 if lift else .21,(-1)**i*.45)
            for i in range(8):self.hit("hat" if i<7 else "open",t+.5*i,.095 if i%2==0 else .13,(-1)**i*.35)
            for q,n,d in [(0,root,.79),(1,root+12,.42),(1.5,root,.78),(2.75,root+7,.42),(3.35,root,.46)]:
                self.add(self.low,self.s.bass(n,self.beat*d),t+q,.22 if lift else .21)
        else:
            self.add(self.low,self.s.bass(root,3.15*self.beat,"reese"),t,.17)
            if b in (0,3,20,24,25):self.hit("tom_lo",t,.33,-.12)
            self.hit("metal2",t+2.5,.12,.55)
        # Alternating plucked strings and chamber brass accents.
        melody=[(0,ch[0]+12),(.75,ch[1]+12),(1.5,ch[2]+12),(2.25,ch[1]+12),
                (3,ch[3]+12),(3.5,ch[2]+12)]
        for i,(q,n) in enumerate(melody):
            self.add(self.lead,self.s.pluck(n,self.beat*.35,True),t+q,.075 if active else .060,(-1)**i*.55)
        if lift:
            for i,n in enumerate([ch[0],ch[2],ch[3]]):
                self.add(self.harmony,self.s.lead(n,self.beat*1.4,"brass"),t+.04*i,.047,(-1)**i*.32)
        if b%4==3 and active:
            for i,q in enumerate([2.5,3,3.25,3.5,3.75]):self.hit("tom_hi" if i<3 else "tom_lo",t+q,.22+i*.02,.7-i*.32)

    def echo(self,src,taps):
        dst=np.zeros_like(src)
        for beat,gain,swap in taps:
            d=int(beat*self.beat*SR)
            if d and d<len(src):dst[d:]+=src[:-d,::-1] * gain if swap else src[:-d] * gain
        return dst

    def mix(self):
        # Kick sidechain opens up space, independent of gain staging or game volume.
        duck=np.ones(self.n,dtype=np.float32)
        dur=int(SR*.24);v=np.arange(dur,dtype=np.float32)/SR
        shape=1-.54*np.exp(-v*16)
        for b in self.kicks:
            i=int(b*self.beat*SR);j=min(i+dur,self.n)
            duck[i:j]=np.minimum(duck[i:j],shape[:j-i])
        self.low*=duck[:,None]
        self.harmony*=((1+duck)*.5)[:,None]
        # Cross-fed delays plus diffusion taps, wider harmony and melody without widening sub.
        wet=self.echo(self.lead,[(.75,.20,True),(1.5,.09,False),(2.25,.045,True)])
        wet+=self.echo(self.harmony,[(.21,.095,True),(.43,.067,False),(.69,.042,True)])
        wet+=self.echo(self.drums,[(.095,.040,True),(.28,.026,False)])
        wet+=self.echo(self.fx,[(.36,.08,True),(.71,.05,False)])
        out=self.drums+self.low+self.harmony+self.lead+self.fx+wet
        hp=signal.butter(2,28,btype="highpass",fs=SR,output="sos")
        out=signal.sosfilt(hp,out,axis=0).astype(np.float32)
        # Slow bus compressor, deliberately modest ratio. No brutal clipping.
        block=640; count=int(np.ceil(len(out)/block));v=np.zeros(count,dtype=np.float32)
        for i in range(count):
            q=out[i*block:(i+1)*block]
            v[i]=np.sqrt(np.mean(q*q))
        sm=ndimage.gaussian_filter1d(v,2.2)
        gain=np.minimum(1.,(.19/np.maximum(.001,sm))**.30)
        out*=np.interp(np.arange(len(out)),np.arange(count)*block,gain).astype(np.float32)[:,None]
        out=np.tanh(out*1.11)*.91
        # Natural instrumental tails; only a short fade prevents abrupt boundaries.
        fade1=int(.13*SR);fade2=int(1.23*SR)
        out[:fade1]*=np.linspace(0,1,fade1,dtype=np.float32)[:,None]
        out[-fade2:]*=np.linspace(1,0,fade2,dtype=np.float32)[:,None]
        peak=float(np.max(np.abs(out)))
        if peak>.91:out*=.91/peak
        return out

def write(form,i,tmp):
    print(f"Renderizando {form.title} ({form.bpm} BPM, {form.bars} compassos)...",flush=True)
    track=Track(form)
    x=track.music()
    wav=tmp/f"track{i}.wav"
    with wave.open(str(wav),"wb") as wf:
        wf.setnchannels(2);wf.setsampwidth(2);wf.setframerate(SR)
        wf.writeframes(np.round(x*32767).astype("<i2").tobytes())
    dest=OUT/f"musica_{i}.ogg"
    # 32 kHz stereo; modest bitrate, replay gain around -16 LUFS, conservative true peak.
    subprocess.run(["ffmpeg","-hide_banner","-loglevel","error","-y","-i",str(wav),
                    "-af","loudnorm=I=-16:TP=-1.5:LRA=9",
                    "-ar",str(SR),"-ac","2","-c:a","libvorbis","-q:a","2.8",
                    "-metadata",f"title={form.title}","-metadata","artist=S.M.A.S.H. - Trilha original",
                    "-metadata","album=Forjas de Aço","-metadata",f"track={i}",str(dest)],check=True)
    print(f"{dest.name}: {track.length:.1f}s, {dest.stat().st_size/1024:.0f} KiB",flush=True)

# Original short cues for the newer game events. Separate from the soundtrack, so
# music can be paused or shuffled without disturbing immediate action feedback.
def event_cues():
    synth=Synth(7019)
    def chirp(length,f0,f1,amp,metal=.0):
        t=time(length);k=math.log(f1/f0)/length
        p=TAU*f0/k*(np.exp(k*t)-1) if abs(k)>1e-6 else TAU*f0*t
        y=np.sin(p+metal*np.sin(p*1.813)*np.exp(-t*6))
        return y*amp*envelope(t,.018,.10,length)*np.exp(-t*2.8)
    def combine(parts,length):
        out=np.zeros(int(length*SR),np.float32)
        for at,x in parts:
            i=int(at*SR);j=min(len(out),i+len(x));out[i:j]+=x[:j-i]
        return np.tanh(out*1.14)*.78
    def pitched(notes,length=.55):
        return combine([(at,synth.pluck(n,d,True)*a) for at,n,d,a in notes],length)
    cues={
      "pickup_health":pitched([(0,72,.26,.55),(.09,76,.27,.46),(.18,81,.26,.40)],.54),
      "pickup_shield":combine([(0,chirp(.48,190,720,.55,1.0)),(.12,synth.pluck(76,.29,True)*.32),(.16,synth.pluck(83,.28,True)*.24)],.62),
      "vortex":combine([(0,chirp(.57,850,70,.56,2.1)),(0,synth.swell(.38)*.36),(.36,synth.tom(39)*.40)],.80),
      "fortress":combine([(0,synth.impact()*.46),(0,synth.metal(184)*.46),(.11,chirp(.62,240,580,.27,1.1))],.82),
      "blink":combine([(0,chirp(.21,370,1600,.55,1.8)),(.12,chirp(.19,1450,270,.38,1.1))],.33),
      "drain":combine([(0,chirp(.50,1050,115,.40,2.3)),(.035,chirp(.43,550,75,.38,1.65)),(.20,synth.pluck(58,.26)*.40)],.65),
      "combo":pitched([(0,62,.24,.58),(.07,69,.31,.52),(.15,74,.35,.44),(.22,77,.34,.28)],.66)
    }
    for name,x in cues.items():
        x[-int(.045*SR):]*=np.linspace(1,0,int(.045*SR),dtype=np.float32)
        x=signal.resample_poly(x,441,640).astype(np.float32)  # 32000 -> 22050
        dest=OUT/f"sfx_{name}.wav"
        with wave.open(str(dest),"wb") as w:
            w.setnchannels(1);w.setsampwidth(2);w.setframerate(22050)
            w.writeframes(np.round(np.clip(x,-.94,.94)*32767).astype("<i2").tobytes())
        print(f"{dest.name}: {len(x)/22050:.2f}s, {dest.stat().st_size/1024:.0f} KiB",flush=True)

if __name__=="__main__":
    OUT.mkdir(exist_ok=True)
    with tempfile.TemporaryDirectory(prefix="smash-music-") as folder:
        for i,form in enumerate(FORMS,1):write(form,i,Path(folder))
    event_cues()
