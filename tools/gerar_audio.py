#!/usr/bin/env python3
"""Sintetiza musica agressiva (loop) + SFX do S.M.A.S.H. em WAV 22050Hz mono."""
import math, os, random, struct, wave

random.seed(7)
OUT = os.path.expanduser("~/workspace/smash/app/src/main/res/raw")
os.makedirs(OUT, exist_ok=True)
SR = 22050

def save(name, samples):
    peak = max(0.001, max(abs(s) for s in samples))
    gain = min(1.0, 0.92 / peak)
    with wave.open(os.path.join(OUT, name), "wb") as w:
        w.setnchannels(1); w.setsampwidth(2); w.setframerate(SR)
        w.writeframes(b"".join(struct.pack("<h", int(max(-1, min(1, s * gain)) * 32767)) for s in samples))
    print(name, round(len(samples) / SR, 2), "s")

def tone(freq, dur, vol=0.5, shape="sin", slide=0.0, decay=0.0):
    n = int(SR * dur); out = []
    phase = 0.0
    for i in range(n):
        t = i / SR
        f = freq * (1 + slide * t / dur)
        phase += 2 * math.pi * f / SR
        if shape == "sin": v = math.sin(phase)
        elif shape == "saw": v = 2 * (phase / (2 * math.pi) % 1) - 1
        elif shape == "square": v = 1.0 if math.sin(phase) >= 0 else -1.0
        else: v = random.uniform(-1, 1)
        env = math.exp(-decay * t) if decay else min(1.0, (n - i) / (0.02 * SR), i / (0.005 * SR) + 0.01)
        out.append(v * vol * env)
    return out

def mix(*tracks):
    n = max(len(t) for t in tracks)
    out = [0.0] * n
    for t in tracks:
        for i, v in enumerate(t):
            out[i] += v
    return out

def place(buf, snd, at):
    i0 = int(at * SR)
    for i, v in enumerate(snd):
        if i0 + i < len(buf):
            buf[i0 + i] += v

def noise(dur, vol=0.5, decay=4.0, lp=0.0):
    n = int(SR * dur); out = []; last = 0.0
    for i in range(n):
        v = random.uniform(-1, 1)
        if lp:
            last += lp * (v - last); v = last * (1 + lp)
        out.append(v * vol * math.exp(-decay * i / SR))
    return out

# ---------- MUSICA: 8 compassos, 142 BPM, Mi menor agressivo ----------
BPM = 142; BEAT = 60 / BPM; BAR = BEAT * 4; BARS = 8
music = [0.0] * int(SR * BAR * BARS)
kick = mix(tone(120, 0.22, 0.95, "sin", slide=-0.75, decay=14), noise(0.03, 0.25, 60))
snare = mix(noise(0.16, 0.55, 22, lp=0.35), tone(190, 0.08, 0.3, "sin", decay=30))
hat = noise(0.045, 0.22, 70, lp=0.06)
hat_open = noise(0.22, 0.18, 16, lp=0.06)
roots = [82.41, 82.41, 98.0, 73.42, 82.41, 82.41, 110.0, 123.47]  # E E G D E E A B
riff = [0, 0, 12, 0, 0, 10, 0, 0, 0, 0, 12, 0, 15, 12, 10, 7]     # semitons, colcheias
for bar in range(BARS):
    t0 = bar * BAR; root = roots[bar]
    for beat in range(4):
        place(music, kick, t0 + beat * BEAT)
        if beat in (1, 3):
            place(music, snare, t0 + beat * BEAT)
    for step in range(16):
        place(music, hat_open if step == 14 else hat, t0 + step * BEAT / 4)
    for step in range(16):  # baixo/guitarra palm-mute em semicolcheias
        semi = riff[step] if bar % 2 == 0 else riff[step] * 0 + (0 if step % 4 else 12)
        f = root * (2 ** (semi / 12))
        place(music, tone(f, BEAT / 4 * 0.92, 0.34, "saw", decay=9), t0 + step * BEAT / 4)
        place(music, tone(f / 2, BEAT / 4 * 0.92, 0.30, "square", decay=9), t0 + step * BEAT / 4)
    if bar in (3, 7):  # power chord de virada
        for semi in (0, 7, 12):
            place(music, tone(root * 2 * (2 ** (semi / 12)), BAR * 0.9, 0.16, "saw", decay=2.2), t0)
# compressao suave
music = [math.tanh(s * 1.15) * 0.9 for s in music]
save("musica.wav", music)

# ---------- SFX ----------
save("sfx_click.wav", tone(880, 0.07, 0.4, "square", decay=25))
save("sfx_serra.wav", mix(tone(1400, 0.7, 0.30, "saw", slide=0.5, decay=1.2),
                          tone(2100, 0.7, 0.18, "square", slide=-0.3, decay=1.2), noise(0.7, 0.20, 2.0, lp=0.2)))
save("sfx_turbo.wav", mix(noise(0.55, 0.5, 3.0, lp=0.25), tone(220, 0.55, 0.3, "saw", slide=2.2, decay=2.0)))
save("sfx_martelo.wav", mix(tone(300, 0.35, 0.4, "saw", slide=1.6, decay=3),
                            tone(90, 0.4, 0.8, "sin", slide=-0.6, decay=10), noise(0.25, 0.4, 14, lp=0.3)))
save("sfx_onda.wav", mix(tone(70, 0.8, 0.95, "sin", slide=-0.5, decay=5), noise(0.8, 0.45, 5, lp=0.12)))
save("sfx_missil.wav", mix(noise(0.8, 0.45, 2.2, lp=0.3), tone(500, 0.8, 0.22, "saw", slide=1.8, decay=1.6)))
save("sfx_mina.wav", mix(tone(1560, 0.09, 0.4, "square", decay=8), tone(1560, 0.09, 0.4, "square", decay=8)))
save("sfx_tesla.wav", mix(noise(0.5, 0.5, 4, lp=0.05), tone(2400, 0.5, 0.25, "saw", slide=-0.7, decay=3)))
save("sfx_emp.wav", mix(tone(1400, 0.7, 0.45, "sin", slide=-0.92, decay=2.5), noise(0.5, 0.3, 6, lp=0.1)))
save("sfx_batida.wav", mix(noise(0.18, 0.6, 18, lp=0.25), tone(240, 0.22, 0.5, "square", slide=-0.5, decay=16),
                           tone(620, 0.3, 0.25, "sin", decay=12)))
save("sfx_explosao.wav", mix(noise(1.4, 0.95, 2.6, lp=0.08), tone(60, 1.4, 0.95, "sin", slide=-0.55, decay=2.6),
                             noise(0.5, 0.6, 8, lp=0.3)))
save("sfx_contagem.wav", tone(660, 0.16, 0.5, "square", decay=6))
save("sfx_vai.wav", mix(tone(990, 0.45, 0.5, "square", decay=3), tone(1320, 0.45, 0.3, "square", decay=3)))
victory = [0.0] * int(SR * 1.8)
for i, f in enumerate([523.25, 659.25, 783.99, 1046.5]):
    place(victory, mix(tone(f, 0.55, 0.4, "square", decay=3), tone(f / 2, 0.55, 0.3, "saw", decay=3)), i * 0.22)
place(victory, mix(tone(1046.5, 0.9, 0.4, "square", decay=2), tone(1318.5, 0.9, 0.25, "square", decay=2)), 0.95)
save("sfx_vitoria.wav", victory)
print("audio OK")
