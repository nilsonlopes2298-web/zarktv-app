"""Gera a biblioteca LOCAL de imagens de teste (arte própria, sem direitos de terceiros) para as capturas automáticas.
Capas 2:3, banners 16:9, estádio, escudos e logos de canais fictícios. Uso: python3 ferramentas/gerar_imagens_teste.py"""
import math, os, random
from PIL import Image, ImageDraw, ImageFilter, ImageFont
D = os.path.join(os.path.dirname(__file__), '..', 'app', 'src', 'test', 'resources', 'imagens')
os.makedirs(D, exist_ok=True)
def fonte(t):
    for f in ['/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf', '/usr/share/fonts/dejavu/DejaVuSans-Bold.ttf']:
        if os.path.exists(f): return ImageFont.truetype(f, t)
    return ImageFont.load_default()
GENEROS = {  # paleta e "forma" por gênero
    'acao': ((200, 60, 20), (20, 10, 10)), 'ficcao': ((40, 90, 200), (5, 10, 30)), 'drama': ((140, 100, 70), (20, 15, 15)),
    'animacao': ((250, 170, 40), (120, 40, 160)), 'comedia': ((250, 210, 60), (230, 80, 90)), 'suspense': ((60, 60, 70), (5, 5, 8)),
    'terror': ((120, 0, 10), (0, 0, 0)), 'documentario': ((40, 140, 110), (10, 30, 30)),
}
def degrade(w, h, c1, c2):
    im = Image.new('RGB', (w, h)); dr = ImageDraw.Draw(im)
    for y in range(h):
        t = y / h; dr.line([(0, y), (w, y)], fill=tuple(int(c1[i] * (1 - t) + c2[i] * t) for i in range(3)))
    return im
def arte(w, h, gen, seed):
    r = random.Random(seed); c1, c2 = GENEROS[gen]; im = degrade(w, h, c1, c2); dr = ImageDraw.Draw(im, 'RGBA')
    for _ in range(14):  # formas de luz
        x, y, s = r.randint(0, w), r.randint(0, h), r.randint(w // 8, w // 2)
        dr.ellipse([x - s, y - s, x + s, y + s], fill=(255, 255, 255, r.randint(8, 28)))
    # silhueta de horizonte / personagem
    pts = [(0, h)] + [(i * w // 8, int(h * (0.62 + 0.12 * math.sin(i + seed)))) for i in range(9)] + [(w, h)]
    dr.polygon(pts, fill=(0, 0, 0, 150))
    cx = w // 2 + r.randint(-w // 6, w // 6)
    dr.ellipse([cx - w // 10, int(h * 0.42), cx + w // 10, int(h * 0.42) + w // 5], fill=(0, 0, 0, 200))
    dr.rectangle([cx - w // 7, int(h * 0.42) + w // 6, cx + w // 7, h], fill=(0, 0, 0, 200))
    return im.filter(ImageFilter.GaussianBlur(0.6))
CAPAS = [('p_duna', 'ficcao'), ('p_divertida', 'animacao'), ('p_oppen', 'drama'), ('p_auto', 'comedia'), ('p_ainda', 'drama'), ('p_glad', 'acao'),
         ('p_tlou', 'suspense'), ('p_round6', 'suspense'), ('p_cdd', 'acao'), ('p_bear', 'comedia'), ('p_kids1', 'animacao'), ('p_doc', 'documentario')]
for i, (n, g) in enumerate(CAPAS):
    arte(300, 450, g, i).save(os.path.join(D, n + '.jpg'), quality=78)
    arte(960, 540, g, i + 50).save(os.path.join(D, n.replace('p_', 'b_') + '.jpg'), quality=72)
# Estádio noturno (foto "realista" gerada: céu, refletores, arquibancada, gramado listrado)
w, h = 1280, 720; im = degrade(w, h, (8, 12, 22), (14, 20, 34)); dr = ImageDraw.Draw(im, 'RGBA')
for y in range(int(h * .18), int(h * .52), 6):
    for x in range(0, w, 7):
        if random.random() < .5: dr.point((x, y), fill=(255, 255, 255, random.randint(10, 60)))
for x0 in (60, w - 60):
    dr.polygon([(x0, 0), (w // 2 - 260, h), (w // 2 + 260, h)], fill=(255, 255, 240, 14))
    for k in range(4): dr.ellipse([x0 - 40 + k * 22, 8, x0 - 28 + k * 22, 20], fill=(255, 255, 230, 230))
top = int(h * .52)
for i in range(10):
    y0 = top + (h - top) * i / 10; y1 = top + (h - top) * (i + 1) / 10
    cor = (24, 92, 44) if i % 2 == 0 else (30, 108, 52)
    l0 = w * .2 - (w * .4) * (y0 - top) / (h - top); l1 = w * .2 - (w * .4) * (y1 - top) / (h - top)
    dr.polygon([(l0, y0), (w - l0, y0), (w - l1, y1), (l1, y1)], fill=cor)
dr.line([(w // 2, top), (w // 2, h)], fill=(255, 255, 255, 90), width=3)
dr.ellipse([w // 2 - 120, int(h * .7), w // 2 + 120, int(h * .86)], outline=(255, 255, 255, 90), width=3)
im.filter(ImageFilter.GaussianBlur(1.2)).save(os.path.join(D, 'estadio.jpg'), quality=75)
# Escudos e logos de canais fictícios
def escudo(n, c, sig):
    im = Image.new('RGBA', (160, 160)); dr = ImageDraw.Draw(im)
    dr.polygon([(80, 6), (150, 28), (142, 96), (80, 154), (18, 96), (10, 28)], fill=c, outline=(255, 255, 255), width=6)
    dr.rectangle([20, 108, 140, 118], fill=(255, 255, 255, 70)); dr.text((80, 66), sig, font=fonte(38), fill='white', anchor='mm')
    im.save(os.path.join(D, n + '.png'))
for n, c, s in [('e_aurora', (200, 30, 40), 'AFC'), ('e_litoral', (20, 90, 180), 'LEC'), ('e_serra', (30, 130, 60), 'SRA'), ('e_vale', (90, 40, 150), 'VAL')]:
    escudo(n, c, s)
for n, c, t in [('c_cine', (200, 20, 40), 'CINE+'), ('c_esporte', (10, 120, 60), 'ESP 1'), ('c_kids', (250, 150, 20), 'KIDS'), ('c_news', (20, 60, 160), 'NEWS')]:
    im = Image.new('RGBA', (240, 140)); dr = ImageDraw.Draw(im); dr.rounded_rectangle([8, 20, 232, 120], 18, fill=c); dr.text((120, 70), t, font=fonte(44), fill='white', anchor='mm')
    im.save(os.path.join(D, n + '.png'))
print('ok', len(os.listdir(D)), 'imagens em', os.path.abspath(D))
# Estádio também vai para o APP (imagem local otimizada, ~40 KB), usada como fundo da Central de Esportes.
RES = os.path.join(os.path.dirname(__file__), '..', 'app', 'src', 'main', 'res', 'drawable-nodpi')
os.makedirs(RES, exist_ok=True)
Image.open(os.path.join(D, 'estadio.jpg')).resize((960, 540)).save(os.path.join(RES, 'estadio_noite.webp'), 'WEBP', quality=62)
print('estádio do app:', os.path.getsize(os.path.join(RES, 'estadio_noite.webp')) // 1024, 'KB')
