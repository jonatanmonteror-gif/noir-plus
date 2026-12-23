#!/usr/bin/env python3
"""Maneja Noir+ de PC con ratón y teclado en una pantalla simulada, con el proveedor inventado."""
import glob, json, os, subprocess, sys, time, unicodedata
from PIL import Image
MODO = sys.argv[1]; C = "/tmp/capturas"; NOW = int(time.time() * 1000)
D = os.path.expanduser("~/.noirplus/NoirPlus"); os.makedirs(D, exist_ok=True); S = D + "/settings.json"
json.dump({"type": "xtream", "server": "http://localhost:8080", "syncServer": "http://localhost:8080", "user": "prueba", "pass": "prueba", "gateOk": True, "gateLegacy": True,
  "accessOk": True, "seen20": True, "notesSeen": 99999, "windowMode": "full", "start_SERIES": "plat", "start_MOVIE": "plat",
  "history": [{"key": "EP:125", "title": "Sombra sombra sombra 0 · T2 E5", "image": "", "url": "http://localhost:8080/series/prueba/prueba/125.mp4", "pos": 10000, "dur": 600000, "time": NOW, "parent": "SERIES:1"}],
  "progReminders": json.dumps([{"ch": {"id": "2", "name": "La 2", "kind": "LIVE", "image": ""}, "n": 2, "t": "Programa con aviso", "s": NOW + 75000}])}, open(S, "w"))
sh = lambda *a: subprocess.run(a, capture_output=True, text=True).stdout
fallos = []; n = [0]
def di(*a): print("PRUEBA", *a, flush=True)
def foto(nombre):
    n[0] += 1; f = f"{C}/{n[0]:02d}-{nombre}.png"; sh("import", "-window", "root", f); return f
def leer(f):
    """Texto en pantalla con su sitio (se lee normal y en negativo: hay botones blancos y fondo negro)."""
    r = []
    for neg in (["-negate"], []):
        sh("convert", f, "-colorspace", "Gray", *neg, "-resize", "200%", "/tmp/ocr.png")
        for l in sh("tesseract", "/tmp/ocr.png", "-", "-l", "spa", "--psm", "11", "tsv").splitlines()[1:]:
            p = l.split("\t")
            if len(p) > 11 and p[11].strip(): r.append((p[11].strip(), (int(p[6]) + int(p[8]) // 2) // 2, (int(p[7]) + int(p[9]) // 2) // 2))
    return r
def clic(x, y, t=1.5): sh("xdotool", "mousemove", str(x), str(y)); time.sleep(.25); sh("xdotool", "click", "1"); time.sleep(t)
def busca(pal, xmin=0, ymin=0, f=None):
    w = [i for i in leer(f or foto("mira-" + pal)) if plano(i[0]).startswith(plano(pal)) and i[1] >= xmin and i[2] >= ymin]
    return sorted(w, key=lambda i: i[2])[0] if w else None
def pulsa(pal, xmin=0, ymin=0, t=1.5):
    p = busca(pal, xmin, ymin)
    if not p: fallos.append("no encuentro " + pal); di("NO ENCUENTRO", pal); return False
    clic(p[1], p[2], t); return True
def tecla(k, t=.4): sh("xdotool", "key", k); time.sleep(t)
def comprueba(nombre, ok): di("OK  " if ok else "FALLO", nombre); ok or fallos.append(nombre)
plano = lambda t: unicodedata.normalize("NFD", t).encode("ascii", "ignore").decode().lower()
def hay(f, *pal):
    t = plano(" ".join(i[0] for i in leer(f))); ok = all(plano(p) in t for p in pal)
    if not ok: di("  leído:", t[:500])
    return ok
def rueda(b, k): sh("xdotool", "mousemove", "900", "600", *(["click", str(b)] * k)); time.sleep(1.2)
def ajustes(): 
    try: return json.load(open(S))
    except Exception: time.sleep(.3); return json.load(open(S))
MENU = {"Inicio": 122, "Directo": 172, "Programacion": 222, "Peliculas": 272, "Series": 322, "Buscar": 472}
def menu(k, t=1.0): clic(100, MENU[k], t)
def caratulas(tope=60):
    """Segundos hasta que se ven carátulas en pantalla."""
    t0 = time.time()
    while time.time() - t0 < tope:
        sh("import", "-window", "root", "/tmp/c.png"); im = Image.open("/tmp/c.png").convert("RGB").crop((240, 190, 1600, 430)).resize((136, 24), 0)
        k = sum(1 for p in im.getdata() if abs(p[0]-0x33) < 9 and abs(p[1]-0x55) < 9 and abs(p[2]-0x77) < 9)
        if k > 1200: return round(time.time() - t0, 1)
        time.sleep(.1)
    return None
exe = [f for f in glob.glob(os.environ["GITHUB_WORKSPACE"] + "/desktop/build/compose/binaries/main/app/*/bin/*")][0]
subprocess.Popen(["openbox"]); time.sleep(1)
app = subprocess.Popen([exe], env={**os.environ, "JAVA_TOOL_OPTIONS": "-Dskiko.renderApi=SOFTWARE"}, stdout=open("/tmp/w/app.log", "w"), stderr=subprocess.STDOUT)
time.sleep(25); foto("inicio"); clic(1448, 835, 1)
if MODO == "nueva":
    f = foto("aviso"); comprueba("salta el aviso del programa", hay(f, "programa", "aviso")); pulsa("Cerrar", 240, 0)
menu("Inicio", 2); menu("Series", 0); di("TIEMPO Series · Plataformas (primera vez):", caratulas())
time.sleep(6); foto("series-plataformas")
menu("Inicio", 2); menu("Peliculas", 0); di("TIEMPO Películas · Plataformas (primera vez):", caratulas())
time.sleep(6)
menu("Inicio", 2); menu("Series", 0); di("TIEMPO Series · Plataformas (al volver):", caratulas()); time.sleep(3)
if MODO == "nueva":
    clic(425, 97, .1); di("TIEMPO Estrenos:", caratulas()); time.sleep(4)
    f = foto("estrenos"); comprueba("Estrenos por fecha y series nuevas", hay(f, "esta semana", "nuevas"))
    sh("xdotool", "mousemove", "900", "700", *(["click", "5"] * 12)); time.sleep(2); foto("estrenos-abajo")
    menu("Buscar", 2); sh("xdotool", "type", "--delay", "60", "sombra"); time.sleep(3); f = foto("buscar")
    comprueba("buscador por tipos", hay(f, "películas", "series"))
    sh("xdotool", "type", "--delay", "60", " sombra sombra 0"); time.sleep(2.5)
    pulsa("Series", 240, 100); time.sleep(1); foto("buscar-series"); clic(365, 330, 6)
    foto("ficha"); rueda(5, 8); f = foto("ficha-lista"); comprueba("la ficha abre por la temporada 2 y marca el capítulo 5", hay(f, "vas por aqui", "capitulo 5"))
    rueda(4, 40)
    pulsa("Continuar", 240, 0, 6); foto("reproduciendo")
    for _ in range(4): tecla("Right")
    time.sleep(10); a = ajustes().get("intros"); di("intro aprendida:", a); comprueba("aprende la intro", bool(a))
    tecla("n", 14); f = foto("intro"); comprueba("sale Saltar intro", hay(f, "saltar intro"))
    tecla("i", 3); sh("xdotool", "mousemove", "700", "400"); time.sleep(.4); f = foto("intro-saltada"); comprueba("se quita al saltarla", not hay(f, "saltar intro"))
    tecla("Escape", 3); f = foto("ficha-vuelta"); comprueba("al salir, la ficha sigue por el capítulo 6", hay(f, "t2 e6"))
    w = [i for i in leer(foto("temporadas")) if i[0].startswith("Temporada")]
    if w: x = min(w, key=lambda i: i[1]); clic(x[1], x[2], 2)
    rueda(5, 4); foto("temporada1"); pulsa("Capitulo", 240, 200, 3); foto("corto")
    time.sleep(20); f = foto("continuacion"); comprueba("sale A continuación", hay(f, "continuación"))
    tecla("Escape", 2); f = foto("cancelado"); comprueba("Esc la cancela y el vídeo sigue", not hay(f, "continuación") and not hay(f, "temporada 1"))
    time.sleep(12); f = foto("cancelado-sigue"); comprueba("no salta de capítulo tras cancelar", not hay(f, "continuación"))
    time.sleep(14); f = foto("final"); tecla("Escape", 3); f = foto("tras-final"); comprueba("al final, cancelar vuelve a la ficha", hay(f, "temporada"))
    menu("Directo", 6); f = foto("directo"); comprueba("ahora y después en la lista", hay(f, "despu", "programa"))
    pulsa("La", 330, 100, 5); foto("canal"); tecla("5", .5); f = foto("numero"); time.sleep(3.5)
    sh("xdotool", "mousemove", "720", "420"); time.sleep(.5); f = foto("canal5"); comprueba("el número 5 lleva a Telecinco con su programa", hay(f, "telecinco"))
    tecla("Escape", 2); tecla("Escape", 1)
    menu("Programacion", 5); clic(1250, 520, 2); f = foto("guia")
    comprueba("la guía pone el aviso", len(json.loads(ajustes().get("progReminders", "[]"))) == 1 and hay(f, "aviso"))
    menu("Buscar", 2); f = foto("recientes"); comprueba("búsquedas recientes", hay(f, "recientes", "sombra"))
comprueba("sigue abierta", app.poll() is None)
di("fallos:", fallos)
for f in ("/tmp/w/app.log", D + "/errors.log"):
    if os.path.exists(f): print("PRUEBA registro", f); print("\n".join("PRUEBA | " + l for l in open(f, errors="replace").read().splitlines()[-25:]))
app.kill()
