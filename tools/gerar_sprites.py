#!/usr/bin/env python3
"""Gera sprites dos robos (4 tipos x 4 cores), textura da arena e icone do S.M.A.S.H."""
import math, os, random
from PIL import Image, ImageDraw, ImageFilter

random.seed(42)
OUT = os.path.join(os.path.dirname(__file__), "../app/src/main/res/drawable-nodpi")
os.makedirs(OUT, exist_ok=True)
S = 256  # sprite size, robo aponta para CIMA (norte); rotacionado no jogo
COLORS = [(220, 40, 40), (40, 110, 240), (40, 190, 80), (245, 190, 30)]  # vermelho azul verde amarelo

def shade(c, f):
    return tuple(max(0, min(255, int(v * f))) for v in c)

def metal(draw, box, base, radius=18):
    x0, y0, x1, y1 = box
    h = max(1, y1 - y0)
    for i in range(h):
        t = i / h
        f = 1.25 - 0.55 * t
        draw.line([(x0, y0 + i), (x1, y0 + i)], fill=shade(base, f) + (255,))
    mask = Image.new("L", (S, S), 0)
    ImageDraw.Draw(mask).rounded_rectangle(box, radius=radius, fill=255)
    return mask

def bolt(d, x, y, r=5):
    d.ellipse([x - r, y - r, x + r, y + r], fill=(60, 62, 68, 255), outline=(20, 20, 24, 255))
    d.line([(x - r + 2, y), (x + r - 2, y)], fill=(150, 155, 165, 255), width=2)

def wheel(d, cx, cy, w=34, h=58):
    d.rounded_rectangle([cx - w // 2, cy - h // 2, cx + w // 2, cy + h // 2], radius=10,
                        fill=(22, 22, 26, 255), outline=(70, 72, 80, 255), width=3)
    for i in range(-2, 3):
        y = cy + i * 11
        d.line([(cx - w // 2 + 4, y), (cx + w // 2 - 4, y - 6)], fill=(95, 98, 108, 255), width=4)
    d.ellipse([cx - 8, cy - 8, cx + 8, cy + 8], fill=(120, 125, 135, 255), outline=(40, 40, 46, 255), width=2)

def scratches(img, n=26):
    d = ImageDraw.Draw(img, "RGBA")
    for _ in range(n):
        x, y = random.randint(50, 206), random.randint(40, 216)
        ln, a = random.randint(6, 26), random.uniform(0, 6.28)
        d.line([(x, y), (x + ln * math.cos(a), y + ln * math.sin(a))],
               fill=(255, 255, 255, random.randint(25, 70)), width=1)

def robot(tipo, cor, sem_arma=False):
    img = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    d = ImageDraw.Draw(img, "RGBA")
    accent = COLORS[cor]
    # rodas
    for cx, cy in [(46, 74), (210, 74), (46, 186), (210, 186)]:
        wheel(d, cx, cy)
    # chassi
    body = (118, 124, 134)
    layer = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    ld = ImageDraw.Draw(layer)
    mask = metal(ld, [58, 44, 198, 214], body, 22)
    img.paste(layer, (0, 0), mask)
    d = ImageDraw.Draw(img, "RGBA")
    d.rounded_rectangle([58, 44, 198, 214], radius=22, outline=(28, 30, 36, 255), width=5)
    # placa frontal colorida (cor do jogador)
    d.rounded_rectangle([66, 52, 190, 96], radius=14, fill=accent + (255,), outline=(25, 25, 30, 255), width=3)
    for i in range(5):
        x = 78 + i * 26
        d.polygon([(x, 90), (x + 13, 60), (x + 26, 90)], fill=shade(accent, 0.62) + (255,))
    # painel central
    d.rounded_rectangle([84, 108, 172, 176], radius=12, fill=(74, 79, 88, 255), outline=(30, 32, 38, 255), width=3)
    d.rounded_rectangle([94, 118, 162, 142], radius=6, fill=(38, 42, 50, 255))
    for i in range(4):
        d.ellipse([102 + i * 17, 124, 112 + i * 17, 134], fill=(120, 230, 255, 255))
    # escapamentos traseiros
    for cx in (88, 168):
        d.rounded_rectangle([cx - 11, 196, cx + 11, 226], radius=6, fill=(52, 54, 60, 255), outline=(20, 20, 24, 255), width=3)
        d.ellipse([cx - 7, 214, cx + 7, 226], fill=(12, 12, 14, 255))
    for x, y in [(70, 56), (186, 56), (70, 202), (186, 202)]:
        bolt(d, x, y)
    if sem_arma:
        return img
    # arma caracteristica
    if tipo == 0:  # TRITURADOR: serra frontal
        cx, cy, r = 128, 34, 40
        d.rectangle([112, 30, 144, 70], fill=(70, 74, 82, 255), outline=(28, 30, 36, 255), width=3)
        teeth = []
        for i in range(36):
            a = i * math.pi / 18
            rr = r if i % 2 == 0 else r - 9
            teeth.append((cx + rr * math.cos(a), cy + rr * math.sin(a)))
        d.polygon(teeth, fill=(196, 202, 212, 255), outline=(70, 74, 84, 255))
        d.ellipse([cx - 22, cy - 22, cx + 22, cy + 22], fill=(150, 156, 168, 255), outline=(70, 74, 84, 255), width=3)
        d.ellipse([cx - 9, cy - 9, cx + 9, cy + 9], fill=accent + (255,), outline=(30, 30, 36, 255), width=3)
    elif tipo == 1:  # MARTELO: braco + cabeca de martelo
        d.line([(128, 120), (196, 52)], fill=(66, 70, 78, 255), width=22)
        d.line([(128, 120), (196, 52)], fill=(110, 116, 126, 255), width=10)
        d.ellipse([112, 104, 144, 136], fill=(90, 95, 105, 255), outline=(30, 32, 38, 255), width=3)
        hx, hy = 204, 44
        d.rounded_rectangle([hx - 34, hy - 24, hx + 34, hy + 24], radius=8, fill=(96, 100, 110, 255),
                            outline=(26, 28, 34, 255), width=4)
        d.rectangle([hx - 34, hy - 24, hx - 14, hy + 24], fill=accent + (255,))
        d.rectangle([hx + 14, hy - 24, hx + 34, hy + 24], fill=accent + (255,))
        for dx in (-24, 24):
            bolt(d, hx + dx, hy, 6)
    elif tipo == 2:  # LANCADOR: tubos de missil
        for cx in (92, 164):
            d.rounded_rectangle([cx - 20, 18, cx + 20, 108], radius=10, fill=(84, 89, 99, 255),
                                outline=(28, 30, 36, 255), width=4)
            d.ellipse([cx - 15, 20, cx + 15, 44], fill=(16, 17, 20, 255), outline=accent + (255,), width=4)
            d.rectangle([cx - 20, 78, cx + 20, 92], fill=accent + (255,))
            for yy in (54, 66):
                d.line([(cx - 17, yy), (cx + 17, yy)], fill=(50, 53, 60, 255), width=3)
        d.polygon([(128, 96), (112, 128), (144, 128)], fill=accent + (255,), outline=(28, 30, 36, 255))
    else:  # TESLA: bobina com esfera
        cx, cy = 128, 104
        for r in (52, 42, 32):
            d.ellipse([cx - r, cy - r, cx + r, cy + r], outline=(150, 105, 60, 255), width=7)
        d.ellipse([cx - 26, cy - 26, cx + 26, cy + 26], fill=(70, 160, 230, 255), outline=(220, 245, 255, 255), width=3)
        d.ellipse([cx - 13, cy - 16, cx + 4, cy + 2], fill=(210, 245, 255, 235))
        for a in (0.4, 2.2, 3.6, 5.4):
            x1, y1 = cx + 26 * math.cos(a), cy + 26 * math.sin(a)
            mx, my = cx + 40 * math.cos(a + 0.35), cy + 40 * math.sin(a + 0.35)
            x2, y2 = cx + 56 * math.cos(a), cy + 56 * math.sin(a)
            d.line([(x1, y1), (mx, my), (x2, y2)], fill=(170, 235, 255, 255), width=4)
        for dx in (-62, 62):
            d.rounded_rectangle([128 + dx - 10, 40, 128 + dx + 10, 84], radius=6, fill=(84, 89, 99, 255),
                                outline=(28, 30, 36, 255), width=3)
            d.ellipse([128 + dx - 9, 32, 128 + dx + 9, 50], fill=accent + (255,), outline=(28, 30, 36, 255), width=3)
    scratches(img)
    return img

for t in range(4):
    for c in range(4):
        robot(t, c).save(os.path.join(OUT, f"robot_t{t}_c{c}.png"))

# ---- arena 1600x1000 ----
W, H = 1600, 1000
arena = Image.new("RGB", (W, H), (52, 55, 62))
d = ImageDraw.Draw(arena, "RGBA")
for gy in range(0, H, 100):
    for gx in range(0, W, 100):
        v = random.randint(-7, 7)
        d.rectangle([gx, gy, gx + 99, gy + 99], fill=(56 + v, 59 + v, 66 + v))
        d.rectangle([gx, gy, gx + 99, gy + 99], outline=(34, 36, 42), width=3)
        for dx, dy in [(10, 10), (90, 10), (10, 90), (90, 90)]:
            d.ellipse([gx + dx - 4, gy + dy - 4, gx + dx + 4, gy + dy + 4], fill=(88, 92, 100), outline=(30, 32, 38))
for _ in range(240):  # arranhoes / sujeira
    x, y = random.randint(0, W), random.randint(0, H)
    ln, a = random.randint(15, 90), random.uniform(0, 6.28)
    d.line([(x, y), (x + ln * math.cos(a), y + ln * math.sin(a))],
           fill=(0, 0, 0, random.randint(18, 55)), width=random.randint(1, 3))
for _ in range(46):  # manchas de oleo
    x, y, r = random.randint(0, W), random.randint(0, H), random.randint(18, 70)
    d.ellipse([x - r, y - r // 2, x + r, y + r // 2], fill=(10, 10, 14, random.randint(28, 70)))
# circulo central + marcacoes
d.ellipse([W//2 - 260, H//2 - 260, W//2 + 260, H//2 + 260], outline=(230, 190, 40, 200), width=10)
d.ellipse([W//2 - 190, H//2 - 190, W//2 + 190, H//2 + 190], outline=(230, 190, 40, 90), width=4)
d.line([(W//2, 60), (W//2, H - 60)], fill=(255, 255, 255, 46), width=6)
# faixas de perigo nas bordas internas
for i in range(0, W, 64):
    d.polygon([(i, 0), (i + 32, 0), (i + 64, 34), (i + 32, 34)], fill=(235, 185, 30, 190))
    d.polygon([(i, H), (i + 32, H), (i + 64, H - 34), (i + 32, H - 34)], fill=(235, 185, 30, 190))
for i in range(0, H, 64):
    d.polygon([(0, i), (34, i + 32), (34, i + 64), (0, i + 32)], fill=(235, 185, 30, 190))
    d.polygon([(W, i), (W - 34, i + 32), (W - 34, i + 64), (W, i + 32)], fill=(235, 185, 30, 190))
# luzes de canto (brilho radial)
glow = Image.new("RGBA", (W, H), (0, 0, 0, 0))
gd = ImageDraw.Draw(glow)
for cx, cy, col in [(180, 140, (120, 190, 255)), (W - 180, 140, (255, 170, 90)),
                    (180, H - 140, (255, 170, 90)), (W - 180, H - 140, (120, 190, 255))]:
    for r in range(300, 0, -20):
        gd.ellipse([cx - r, cy - r, cx + r, cy + r], fill=col + (int(26 * (1 - r / 300)),))
arena = Image.alpha_composite(arena.convert("RGBA"), glow.filter(ImageFilter.GaussianBlur(30)))
arena.convert("RGB").save(os.path.join(OUT, "arena_floor.png"))

# ---- fundo do menu (arena escurecida + brilho) ----
menu = arena.resize((1280, 800)).filter(ImageFilter.GaussianBlur(2))
dark = Image.new("RGBA", menu.size, (6, 8, 16, 150))
menu = Image.alpha_composite(menu, dark)
menu.convert("RGB").save(os.path.join(OUT, "menu_bg.png"))

# ---- icone ----
icon = Image.new("RGBA", (512, 512), (18, 20, 28, 255))
idraw = ImageDraw.Draw(icon)
for i in range(0, 512, 42):
    idraw.polygon([(i, 512), (i + 21, 512), (i + 42, 470), (i + 21, 470)], fill=(235, 185, 30, 255))
r = robot(0, 0).resize((430, 430))
icon.alpha_composite(r, (41, 18))
icon.save(os.path.join(OUT, "ic_launcher.png"))
for c in range(4):
    robot(1, c, sem_arma=True).save(os.path.join(OUT, f"hammer_base_{c}.png"))
print("sprites OK:", sorted(os.listdir(OUT)))
