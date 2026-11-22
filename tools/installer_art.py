#!/usr/bin/env python3
"""Imágenes del instalador de Windows (Inno Setup): panel lateral y logo pequeño, en varios tamaños para pantallas con zoom."""
import os
from PIL import Image, ImageDraw, ImageFont, ImageFilter

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
FONTS = os.path.join(ROOT, "desktop/src/main/resources/font")
OUT = os.path.join(ROOT, "desktop/packaging/installer")
PLAYFAIR = os.path.join(FONTS, "playfair_regular.ttf")
INTER = os.path.join(FONTS, "inter_semi_bold.otf")
INTER_R = os.path.join(FONTS, "inter_regular.otf")

def panel(w, h):
    s = w / 164
    im = Image.new("RGB", (w, h), (8, 8, 10))
    # Brillo suave arriba, como el inicio de la app
    glow = Image.new("L", (w, h), 0)
    d = ImageDraw.Draw(glow)
    d.ellipse((-w * 0.6, -h * 0.25, w * 1.6, h * 0.55), fill=70)
    glow = glow.filter(ImageFilter.GaussianBlur(40 * s))
    tint = Image.new("RGB", (w, h), (60, 72, 110))
    im = Image.composite(tint, im, glow)
    d = ImageDraw.Draw(im)
    # Logo apilado: Noir / línea / PLUS
    f1 = ImageFont.truetype(PLAYFAIR, int(46 * s))
    f2 = ImageFont.truetype(INTER, int(10 * s))
    cx, y = w / 2, h * 0.34
    d.text((cx, y), "Noir", font=f1, fill=(245, 245, 247), anchor="ms")
    d.line((cx - 34 * s, y + 10 * s, cx + 34 * s, y + 10 * s), fill=(245, 245, 247), width=max(1, int(1 * s)))
    plus = "P L U S"
    d.text((cx, y + 27 * s), plus, font=f2, fill=(245, 245, 247), anchor="ms")
    # Pie
    f3 = ImageFont.truetype(INTER_R, int(9 * s))
    d.text((cx, h - 22 * s), "Películas, series y directo", font=f3, fill=(150, 150, 158), anchor="ms")
    return im

def small(n):
    im = Image.new("RGB", (n, n), (8, 8, 10))
    d = ImageDraw.Draw(im)
    s = n / 55
    f1 = ImageFont.truetype(PLAYFAIR, int(22 * s))
    f2 = ImageFont.truetype(INTER, int(6 * s))
    d.text((n / 2, n * 0.56), "Noir", font=f1, fill=(245, 245, 247), anchor="ms")
    d.line((n / 2 - 15 * s, n * 0.64, n / 2 + 15 * s, n * 0.64), fill=(245, 245, 247), width=max(1, int(s)))
    d.text((n / 2, n * 0.80), "P L U S", font=f2, fill=(245, 245, 247), anchor="ms")
    return im

os.makedirs(OUT, exist_ok=True)
for i, (w, h) in enumerate([(164, 314), (205, 393), (246, 471), (287, 550), (328, 628)]):
    panel(w, h).save(os.path.join(OUT, f"panel-{i}.bmp"))
for i, n in enumerate([55, 69, 83, 97, 110]):
    small(n).save(os.path.join(OUT, f"logo-{i}.bmp"))
panel(328, 628).save("/tmp/panel-preview.png")
print("ok")
