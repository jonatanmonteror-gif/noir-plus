"""Vídeo de prueba HDR10 de la app (app/src/main/assets/prueba-hdr10.mp4).
Uso: python3 hdr10.py | ffmpeg ... (orden completa en hdr10.sh)"""
import sys
import numpy as np
from PIL import Image, ImageDraw, ImageFont

W, H, N = 3840, 2160, 24 * 16


def pq(n):
    """Nits -> señal PQ (SMPTE 2084)."""
    y = np.clip(np.asarray(n, dtype=np.float64) / 10000, 0, 1) ** (2610 / 16384)
    return ((3424 / 4096 + 2413 / 128 * y) / (1 + 2392 / 128 * y)) ** (2523 / 32)


base = np.zeros((H, W, 3), np.float32)  # nits, colores BT.2020
def rect(x0, y0, x1, y1, c): base[y0:y1, x0:x1] = c

M709 = np.array([[.6274, .3293, .0433], [.0691, .9195, .0114], [.0164, .0880, .8956]])
P3 = np.array([[.7538, .1986, .0476], [.0457, .9418, .0125], [-.0012, .0176, .9836]])
nits = [100, 300, 600, 1000, 2000]
xs = np.linspace(240, 3600, 6).astype(int)
for i, n in enumerate(nits): rect(xs[i], 420, xs[i + 1] - 60, 860, (n,) * 3)
black = [0.005, 0.02, 0.05, 0.1, 0.2, 0.4, 0.8, 1.5]
xb = np.linspace(240, 3600, 9).astype(int)
for i, n in enumerate(black): rect(xb[i], 1060, xb[i + 1], 1280, (n,) * 3)
cols = [(1, 0, 0), (1, .35, 0), (1, 1, 0), (0, 1, 0), (0, 1, 1), (0, 0, 1), (1, 0, 1)]
xc = np.linspace(240, 3600, 8).astype(int)
for i, c in enumerate(cols):
    rect(xc[i], 1480, xc[i + 1] - 30, 1610, np.clip(M709 @ np.array(c) * 150, 0, None))
    rect(xc[i], 1610, xc[i + 1] - 30, 1740, np.clip(P3 @ np.array(c) * 400, 0, None))

im = Image.new("L", (W, H)); d = ImageDraw.Draw(im)
def f(s, w="SemiBold"): return ImageFont.truetype(f"/usr/share/fonts/opentype/inter/Inter-{w}.otf", s)
d.text((240, 120), "HDR10", font=f(96, "Bold"), fill=255)
d.text((600, 162), "Vídeo de prueba de Noir+", font=f(46, "Regular"), fill=190)
d.text((240, 335), "Brillo: los cuadros de la derecha deben brillar más que el primero", font=f(46), fill=230)
for i, n in enumerate(nits): d.text((xs[i], 876), "Blanco normal" if i == 0 else f"{n} nits", font=f(40, "Regular"), fill=200)
d.text((240, 975), "Negros: las barras se aclaran hacia la derecha; es normal no ver las primeras", font=f(46), fill=230)
d.text((240, 1390), "Color: la fila de abajo debe verse más viva que la de arriba", font=f(46), fill=230)
base += (np.asarray(im, dtype=np.float32)[..., None] / 255) ** 2.2 * 180

e = pq(base)
y = e @ np.array([.2627, .6780, .0593])
def half(c): return np.round((c[::2, ::2] + c[1::2, ::2] + c[::2, 1::2] + c[1::2, 1::2]) / 4).astype("<u2")
u = half(512 + 896 * (e[..., 2] - y) / 1.8814).tobytes()
v = half(512 + 896 * (e[..., 0] - y) / 1.4746).tobytes()
y = np.round(64 + 876 * y).astype("<u2")
# Un punto muy brillante que va y viene por lo oscuro
yy, xx = np.mgrid[-130:130, -130:130]
spot = np.round(64 + 876 * pq(np.clip(1.15 - np.sqrt(xx ** 2 + yy ** 2) / 110, 0, 1) ** 1.5 * 1000)).astype("<u2")
for k in range(N):
    p = y.copy(); cx = int(1920 - 1500 * np.cos(2 * np.pi * k / N))
    p[1820:2080, cx - 130:cx + 130] = spot
    sys.stdout.buffer.write(p.tobytes() + u + v)
