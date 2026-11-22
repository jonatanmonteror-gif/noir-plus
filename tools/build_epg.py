#!/usr/bin/env python3
"""
Guía de programación (EPG) para Noir+.

Descarga la guía pública de canales de España (EPG dobleM, formato XMLTV) y la deja en un archivo pequeño
(epg.tsv.gz) con lo que se emite desde hace 3 horas hasta dentro de 2 días. Las apps lo bajan de una vez.

Formato (una línea por registro, separado por tabuladores):
  G  <generado, segundos epoch>
  C  <n.º canal>  <nombre>  <logo>  <claves separadas por comas>
  P  <n.º canal>  <inicio, minutos epoch>  <duración, minutos>  <título>  <tipo>  <ficha>  <sinopsis>
Las «claves» se calculan igual que LiveIndex.groupKey de la app, para emparejar con los canales de tu lista.
"""
import gzip
import re
import sys
import time
import unicodedata
import urllib.request
import xml.etree.ElementTree as ET
from datetime import datetime

SOURCES = [
    # La versión sin comprimir trae la ficha («Cine,Drama | 2021 | +16 | *6.2/10»); la .gz no
    "https://raw.githubusercontent.com/davidmuma/EPG_dobleM/master/guiatv.xml",
    "https://raw.githubusercontent.com/davidmuma/EPG_dobleM/master/guiatv.xml.gz",
]
BEFORE_H = 3
AFTER_H = 48
QUALITY = {"hd", "fhd", "uhd", "sd", "4k", "hdr", "1080", "1080p", "720", "720p", "hevc", "h265"}
DROP = {"tv", "channel", "chanel", "canal", "orange", "sat", "op", "the"}


def norm(s: str) -> str:
    s = unicodedata.normalize("NFD", s.lower())
    s = "".join(c for c in s if unicodedata.category(c) != "Mn")
    s = s.replace("+", " plus ")
    s = re.sub(r"[^a-z0-9]+", " ", s)
    return s.strip()


def group_key(name: str) -> str:
    """Copia de LiveIndex.groupKey (Kotlin), sin la calidad (HD, FHD, 4K…)."""
    toks = [t for t in norm(name).split(" ") if t and t not in QUALITY]
    if len(toks) > 2 and toks[0] == "m" and toks[1] == "plus":
        toks = toks[2:]
    elif len(toks) > 2 and toks[0] == "movistar" and toks[1] == "plus":
        toks = toks[2:]
    elif len(toks) > 1 and toks[0] in ("m", "movistar"):
        toks = toks[1:]
    k = "".join(t for t in toks if t not in DROP) or "".join(toks)
    k = (k.replace("laliga", "liga").replace("ligadecampeones", "ligacampeones").replace("lcampeones", "ligacampeones")
         .replace("orange", "").replace("movistar", ""))
    if len(k) > 4 and k.endswith("tv"):
        k = k[:-2]
    if len(k) > 9 and k.endswith("channel"):
        k = k[:-7]
    if k.isdigit():
        k = norm(name).replace(" ", "")
    return k or norm(name).replace(" ", "")


def fetch() -> bytes:
    for url in SOURCES:
        try:
            req = urllib.request.Request(url, headers={"User-Agent": "NoirPlus-EPG"})
            data = urllib.request.urlopen(req, timeout=120).read()
            if url.endswith(".gz") or data[:2] == b"\x1f\x8b":
                data = gzip.decompress(data)
            if b"<tv" in data[:2000]:
                return data
        except Exception as e:  # probar la siguiente
            print("No se pudo bajar", url, e, file=sys.stderr)
    sys.exit("No hay guía")


def ts(s: str) -> int:
    """«20261122065800 +0100» → minutos epoch."""
    return int(datetime.strptime(s.strip()[:20], "%Y%m%d%H%M%S %z").timestamp() // 60)


def clean(s: str) -> str:
    return re.sub(r"\s+", " ", (s or "").replace("\t", " ")).strip()


BORING = ("sin detalles", "espacio reservado", "por determinar")


def split_desc(desc: str):
    """Primera línea: «Cine,Drama | 2021 | +16 | *6.2/10» (ficha); luego «· …» (sinopsis y créditos)."""
    lines = [l.strip() for l in (desc or "").split("\n") if l.strip()]
    info, syn, kind = "", "", ""
    rest = lines
    if lines and not lines[0].startswith("·"):
        info = clean(lines[0])
        rest = lines[1:]
        kind = clean(info.split("|")[0].split(",")[0])
    for l in rest:
        t = clean(l.lstrip("·").strip())
        if not t or any(b in t.lower() for b in BORING):
            continue
        if re.match(r"^(País|Dirección|Productora|Guion|Música|Reparto|Presenta|Intérpretes)\s*:", t):
            continue
        syn = t
        break
    if any(b in info.lower() for b in BORING):
        info = ""
    return kind[:30], info[:90], syn[:260]


def main():
    root = ET.fromstring(fetch())
    now = int(time.time() // 60)
    lo, hi = now - BEFORE_H * 60, now + AFTER_H * 60
    chans = {}
    order = []
    for c in root.iter("channel"):
        cid = c.get("id")
        if not cid or cid in chans:
            continue
        names = [clean(d.text) for d in c.findall("display-name") if d.text]
        icon = c.find("icon")
        keys = []
        for n in [cid] + names:
            k = group_key(n)
            if k and k not in keys:
                keys.append(k)
        chans[cid] = {"n": names[0] if names else cid, "i": icon.get("src") if icon is not None else "", "k": keys, "p": []}
        order.append(cid)
    for p in root.iter("programme"):
        ch = chans.get(p.get("channel"))
        if ch is None:
            continue
        try:
            a, b = ts(p.get("start")), ts(p.get("stop"))
        except Exception:
            continue
        if b <= lo or a >= hi or b <= a:
            continue
        title = clean(p.findtext("title"))
        if not title:
            continue
        kind, info, syn = split_desc(p.findtext("desc") or "")
        ch["p"].append((a, b - a, title[:120], kind, info, syn))
    out = [f"G\t{int(time.time())}"]
    n = 0
    for cid in order:
        ch = chans[cid]
        if not ch["p"]:
            continue
        ch["p"].sort()
        out.append("\t".join(["C", str(n), clean(ch["n"]), ch["i"], ",".join(ch["k"])]))
        for a, d, t, k, inf, s in ch["p"]:
            out.append("\t".join(["P", str(n), str(a), str(d), t, k, inf, s]))
        n += 1
    with gzip.open("epg.tsv.gz", "wt", encoding="utf-8", compresslevel=9) as f:
        f.write("\n".join(out) + "\n")
    print(f"{n} canales, {len(out) - n - 1} programas")


if __name__ == "__main__":
    main()
