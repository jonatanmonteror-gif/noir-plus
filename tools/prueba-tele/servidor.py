#!/usr/bin/env python3
"""Proveedor inventado para probar la app en una tele simulada. No contiene datos de nadie."""
import gzip, json, os, random, sys, time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import urlparse, parse_qs
random.seed(7)
W = sys.argv[1]; NOW = int(time.time()); DAY = 86400
N_MOV, N_SER = 30000, 9000
PAL = "sombra rio fuego casa noche mar viento reina lobo ciudad invierno secreto camino luz guerra jardin espejo tren isla piedra".split()
def ymd(t): return time.strftime("%Y%m%d", time.localtime(t))
def title(i): return f"{PAL[i%20].capitalize()} {PAL[(i//20)%20]} {PAL[(i//400)%20]} {i}"
BASE = os.environ.get("BASE", "http://10.0.2.2:8080")
movies = [{"stream_id": i+1, "name": f"ES| {title(i)} ({2026-i%30}) 4K", "stream_icon": f"{BASE}/p.png", "category_id": str(i%12+1),
  "rating": str(5+(i*7%45)/10), "container_extension": "mp4", "added": str(NOW-(i*7919%N_MOV)*600), "tmdb": str(100000+i) if i%3 else ""} for i in range(N_MOV)]
series = [{"series_id": i+1, "name": f"ES| {title(i)}", "cover": f"{BASE}/p.png", "category_id": str(i%8+1), "rating": "8",
  "last_modified": str(NOW-i*1800), "releaseDate": f"{2026-i%20}-05-01", "tmdb": str(500000+i)} for i in range(N_SER)]
canales = ["La 1", "La 2", "Antena 3", "Cuatro", "Telecinco", "laSexta", "Teledeporte", "Clan", "24 Horas", "Neox"]
live = [{"stream_id": i+1, "name": f"ES| {n} HD", "stream_icon": f"{BASE}/p.png", "category_id": "1"} for i, n in enumerate(canales)]
def cats(n, p): return [{"category_id": str(i+1), "category_name": f"{p} {i+1}"} for i in range(n)]
def key(t): return t.lower()
def cat_file(typ, k):
    out = []
    n, base = (N_MOV, 100000) if typ == "movie" else (N_SER, 500000)
    for i in range(k, n, 9):
        first = NOW - (i*DAY//20) - (400*DAY if typ == "tv" and i % 2 else 0)
        last = ymd(NOW - (i % 60)*DAY) if typ == "tv" else ""
        out.append("\t".join([str(base+i), ymd(first), "18,80", key(title(i)), last, str(i//9+1) if k == 8 and i < 900 else "0",
            ymd(NOW - (i % 60 + 3)*DAY) if typ == "tv" and i % 4 == 1 else ""]))
    return gzip.compress("\n".join(out).encode())
NAMES = ["netflix", "disney", "max", "prime", "apple", "movistar", "skyshowtime", "filmin", "tendencias"]
FILES = {f"cat-{t}-{n}.tsv.gz": cat_file(t, k) for t in ("movie", "tv") for k, n in enumerate(NAMES)}
def epg():
    m = NOW//60//30*30; o = [f"G\t{NOW}"]
    for i, n in enumerate(canales):
        o.append("\t".join(["C", str(i), n, "", n.lower().replace(" ", "") + "," + n.lower()]))
        for h in range(-2, 40): o.append("\t".join(["P", str(i), str(m+h*30), "30", f"Programa {h+2} de {n}", "Cine", "", ""]))
    return gzip.compress("\n".join(o).encode())
FILES["epg.tsv.gz"] = epg()
PNG = open(os.path.join(W, "p.png"), "rb").read()
J = lambda x: json.dumps(x).encode()
MOV, SER = J(movies), J(series)
SYNC = {"updated": NOW, "blocked": False}
NUEVA = []
class H(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"
    def log_message(self, f, *a): print(time.strftime("%H:%M:%S"), f % a, flush=True)
    def out(self, b, t="application/json", code=200, extra=()):
        self.send_response(code); self.send_header("Content-Type", t); self.send_header("Content-Length", str(len(b)))
        for k, v in extra: self.send_header(k, v)
        self.end_headers()
        if self.command != "HEAD":
            try: self.wfile.write(b)
            except OSError: pass
    def media(self, path, t):
        b = open(path, "rb").read(); r = self.headers.get("Range")
        if r:
            a, _, z = r.split("=")[1].partition("-"); a = int(a or 0); z = int(z) if z else len(b)-1
            return self.out(b[a:z+1], t, 206, [("Content-Range", f"bytes {a}-{z}/{len(b)}"), ("Accept-Ranges", "bytes")])
        self.out(b, t, 200, [("Accept-Ranges", "bytes")])
    do_HEAD = lambda s: s.do_GET()
    # La sincronización hace como un servidor antiguo, que no conoce «watched»: la app no puede perder lo suyo
    def do_POST(self):
        b = self.rfile.read(int(self.headers.get("Content-Length") or 0))
        if "sync.php" not in self.path: return self.out(b"{}", code=503)
        try: d = json.loads(b)
        except ValueError: d = {}
        for s in ("progress", "favs", "ratings", "settings"):
            for k, v in (d.get(s) or {}).items():
                o = SYNC.setdefault(s, {}).get(k)
                if not o or v["t"] >= o["t"]: SYNC[s][k] = v
        self.out(J(SYNC))
    do_PUT = do_POST
    def do_HEAD(self):
        p = urlparse(self.path).path
        if p == "/gh/releases/latest" and NUEVA: self.send_response(302); self.send_header("Location", "/gh/releases/tag/v2.0.9999")
        else: self.send_response(200 if p.startswith("/gh/releases/tag/") else 404)
        self.send_header("Content-Length", "0"); self.end_headers()
    def do_GET(self):
        u = urlparse(self.path); q = {k: v[0] for k, v in parse_qs(u.query).items()}
        if u.path == "/p.png": return self.out(PNG, "image/png")
        if u.path.endswith("/player_api.php"):
            a = q.get("action")
            if not a: return self.out(J({"user_info": {"auth": 1, "status": "Active", "exp_date": str(NOW+90*DAY), "max_connections": "1"}, "server_info": {}}))
            if a == "get_vod_streams": return self.out(MOV)
            if a == "get_series": return self.out(SER)
            if a == "get_live_streams": return self.out(J(live))
            if a == "get_vod_categories": return self.out(J(cats(12, "PELICULAS")))
            if a == "get_series_categories": return self.out(J(cats(8, "SERIES")))
            if a == "get_live_categories": return self.out(J([{"category_id": "1", "category_name": "ES| TDT"}]))
            if a == "get_vod_info": return self.out(J({"info": {"plot": "Una historia inventada para la prueba.", "cast": "Marta Nieto, Otro Actor Inventado", "director": "Directora Inventada", "genre": "Drama", "duration": "01:30:00"}}))
            if a == "get_series_info":
                s = q.get("series_id")
                return self.out(J({"info": {"plot": "Serie inventada."}, "episodes": {str(t): [{"id": f"{s}{t}{e}", "title": f"Capitulo {e}", "season": t, "episode_num": e, "container_extension": "mp4", "info": {}} for e in range(1, 9)] for t in range(1, 4)}}))
            return self.out(b"[]")
        # TMDB inventado: imagen grande y logo (uno de cada cuatro no tiene logo, y otro lo tiene negro)
        if u.path.startswith("/tmdb/"):
            m = u.path.split("/")
            if u.path.endswith("/images"):
                k = int(m[-2]) % 4 if m[-2].isdigit() else 0
                return self.out(J({"backdrops": [{"iso_639_1": None, "file_path": f"/b{k}.jpg"}], "logos": [] if k == 3 else [{"iso_639_1": "es", "file_path": f"/l{k}.png"}]}))
            # Una actriz inventada, con películas y series de la lista (una sin id de TMDB, para buscarla por el nombre)
            if u.path.endswith("/search/person"):
                return self.out(J({"results": [{"id": 77, "name": "Marta Nieto", "gender": 1, "known_for_department": "Acting"}] if "marta" in q.get("query", "").lower() else []}))
            if u.path.endswith("/person/77/combined_credits"):
                def pel(i): return {"id": 100000+i if i % 3 else 1, "media_type": "movie", "title": title(i), "release_date": f"{2026-i%30}-05-05", "genre_ids": [18], "character": "X"}
                return self.out(J({"cast": [pel(i) for i in (1, 2, 3, 40, 41, 99999)] + [{"id": 500004, "media_type": "tv", "name": title(4), "first_air_date": "2022-05-01", "genre_ids": [18]}, {"id": 500005, "media_type": "tv", "name": title(5), "genre_ids": [10767]}], "crew": []}))
            if u.path.endswith("/recommendations") and q.get("page") == "1":
                return self.out(J({"results": [{"id": 500000+i, "name": title(i), "first_air_date": "2020-01-01"} if m[2] == "tv" else {"id": 100000+i, "title": title(i), "release_date": "2020-01-01"} for i in range(20, 36)]}))
            return self.out(b"{}")
        if u.path.startswith("/img/"):
            f = os.path.join(W, os.path.basename(u.path))
            if os.path.exists(f): return self.out(open(f, "rb").read(), "image/png" if f.endswith("png") else "image/jpeg")
            return self.out(PNG, "image/png")
        # GitHub: sin versión nueva hasta que la prueba la «publica» (la web, mientras, sigue diciendo que no hay)
        if u.path == "/gh/publicar": NUEVA.append(1); return self.out(b"ok", "text/plain")
        if u.path.startswith("/gh/"): return self.out(b"no", "text/plain", 404)
        if "dl.php" in u.path:
            n = q.get("f", "").split("/")[-1]
            if n in FILES: return self.out(FILES[n], "application/gzip")
            if n == "latest.json": return self.out(J({"tag": "v2.0.1", "code": 1}))
            return self.out(b"no", "text/plain", 404)
        if u.path.startswith("/movie/") and "hdr" in os.environ.get("GITHUB_REF_NAME", ""): return self.media(os.path.join(W, "hdr.mkv" if int(u.path.split("/")[-1].split(".")[0]) % 2 else "hdrpq.mp4"), "video/x-matroska" if int(u.path.split("/")[-1].split(".")[0]) % 2 else "video/mp4")
        # Películas con sonido DTS, que la tele simulada no admite: las pares traen además otra pista en inglés
        if u.path.startswith("/movie/") and os.path.exists(os.path.join(W, "dts1.mkv")):
            i = u.path.split("/")[-1].split(".")[0]
            if i.isdigit() and (int(i) > 5000 or "menu" in os.environ.get("GITHUB_REF_NAME", "")): return self.media(os.path.join(W, "dts2.mkv" if int(i) % 2 == 0 else "dts1.mkv"), "video/x-matroska")
        if u.path.startswith("/movie/"): return self.media(os.path.join(W, "largo.mp4"), "video/mp4")
        # En el PC, la temporada 2 dura 10 minutos (para probar «Saltar intro»)
        if u.path.startswith("/series/") and os.environ.get("BASE") and u.path.split("/")[-1].split(".")[0][-2:-1] == "2": return self.media(os.path.join(W, "largo.mp4"), "video/mp4")
        if u.path.startswith("/series/") and any(x in os.environ.get("GITHUB_REF_NAME", "") for x in ("menu", "intro")): return self.media(os.path.join(W, "largo.mp4"), "video/mp4")
        if u.path.startswith("/series/"): return self.media(os.path.join(W, "corto.mp4"), "video/mp4")
        if u.path.startswith("/live/"):
            return self.media(os.path.join(W, "live.m3u8"), "application/vnd.apple.mpegurl") if u.path.endswith("m3u8") else self.media(os.path.join(W, "seg0.ts"), "video/mp2t")
        if u.path.endswith(".ts"): return self.media(os.path.join(W, os.path.basename(u.path)), "video/mp2t")
        self.out(J({"status": "allowed"}))
ThreadingHTTPServer(("0.0.0.0", 8080), H).serve_forever()
