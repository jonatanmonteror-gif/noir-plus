#!/usr/bin/env python3
"""Mueve el mando en la tele simulada y comprueba qué tiene el foco."""
import os, re, subprocess, sys, time, xml.etree.ElementTree as ET
OUT, NEW = sys.argv[1], sys.argv[2] == "nueva"
PKG = "com.noirplus.tv"
os.makedirs(OUT, exist_ok=True); fails = []; n = 0
def adb(*a, t=60):
    try: return subprocess.run(["adb", *a], capture_output=True, timeout=t).stdout
    except subprocess.TimeoutExpired: return b""
def sh(c, t=60): return adb("shell", c, t=t).decode(errors="replace")
def key(k, w=0.7): sh(f"input keyevent {k}"); time.sleep(w)
U, D, L, R, OK, BACK, HOME = 19, 20, 21, 22, 23, 4, 3
def shot(name):
    global n; n += 1
    b = adb("exec-out", "screencap", "-p"); open(f"{OUT}/{n:02d}-{name}.png", "wb").write(b)
def tree():
    for _ in range(4):
        s = sh("uiautomator dump /sdcard/u.xml >/dev/null 2>&1; cat /sdcard/u.xml; rm -f /sdcard/u.xml")
        if "<hierarchy" in s:
            try: return ET.fromstring(s[s.index("<?xml") if "<?xml" in s else s.index("<hierarchy"):])
            except ET.ParseError: pass
        time.sleep(0.5)
    return None
def texts(t): return [e.get("text") or e.get("content-desc") for e in t.iter("node") if e.get("text") or e.get("content-desc")] if t is not None else []
def foc():
    t = tree()
    if t is None: return ("?", [])
    best = None
    for e in t.iter("node"):
        if e.get("focused") == "true": best = e
    if best is None: return (None, [])
    y = [int(v) for v in re.findall(r"\d+", best.get("bounds"))]
    return (y, texts(best))
def log(m): print("PRUEBA", m, flush=True)
def check(name, ok, info=""):
    log(f"{'BIEN' if ok else 'MAL '} {name} {info}")
    if not ok: fails.append(name)
def start(): sh(f"am start -n {PKG}/.MainActivity")
def alive(): return bool(sh(f"pidof {PKG}").strip())
def sounding():
    pid = sh(f"pidof {PKG}").strip()
    return any("state:started" in l and pid in l for l in sh("dumpsys audio | grep -i 'state:'").splitlines())
MENU = ["Mi Noir+", "Buscar", "Inicio", "Series", "Películas", "Directo", "Programación", "Próximos", "Ajustes", "Volver al vídeo"]
def in_menu(f): return f[0] not in (None, "?") and f[0][0] < 40 and any(x in MENU for x in f[1])
def goto(label):
    """Abre el menú lateral con Atrás, busca la sección con arriba/abajo y entra con OK."""
    for _ in range(5):
        if in_menu(foc()): break
        key(BACK, 1.2)
    if not in_menu(foc()): return False
    for _ in range(11): key(U, 0.15)
    time.sleep(0.6)
    for _ in range(12):
        f = foc()
        if label in f[1]: key(OK, 3.5); return True
        key(D, 0.4)
    return False

# 0. Tiempos, igual para las dos versiones y sin tocar el mando: recién instalada y con las listas ya guardadas
def opciones():
    """Las opciones mientras ves algo: abajo y centradas."""
    tiene = lambda t: any(t in (x or "") for x in foc()[1])
    centro = lambda f: f[0] not in (None, "?") and f[0][1] > 600
    key(U, 2); f = foc(); shot("opciones-audio"); check("flecha arriba abre las opciones, abajo", tiene("Audio") and centro(f), str(f))
    key(L, .5); check("izquierda no se sale", tiene("Audio"), str(foc()))
    key(U, .7); f = foc(); check("arriba pasa a los audios", centro(f) and not tiene("Audio"), str(f)); key(R, .6); key(OK, 2.5); f = foc(); shot("opciones-otro-audio"); check("cambia de audio y el foco sigue", tiene("Inglés") and sounding(), str(f)); key(L, .6); key(OK, 2.5)
    key(D, .7); check("abajo vuelve a Audio", tiene("Audio"), str(foc()))
    key(R, .7); check("derecha va a Subtitulos", tiene("Subtítulos"), str(foc())); key(OK, .8); key(R, .5); key(OK, 2.5); shot("opciones-subtitulos"); f = foc(); check("pone subtitulos", tiene("Español"), str(f))
    key(D, .6); key(R, .7); check("Velocidad", tiene("Velocidad"), str(foc())); key(R, .7); check("Apagar", tiene("Apagar"), str(foc())); key(R, .7); f = foc(); shot("opciones-mas"); check("Más, al final", tiene("Más"), str(f)); key(R, .5); check("derecha no se sale", tiene("Más"), str(foc()))
    key(OK, 1.2); check("dentro de Más: Sonido", tiene("Sonido"), str(foc())); key(U, .6); key(R, .5); key(R, .5); key(OK, 1.5); shot("opciones-noche"); lg = adb("logcat", "-d", "-s", "NoirSonido").decode(errors="replace"); check("modo noche en marcha", tiene("Modo noche") and "modo 2, 6 canales" in lg and sounding(), lg[-300:]); key(L, .5); key(L, .5); key(OK, .8); key(D, .6)
    key(R, .7); check("Imagen", tiene("Imagen"), str(foc())); key(U, .6); key(R, .5); key(OK, 1); shot("opciones-imagen"); check("rellenar", tiene("Rellenar"), str(foc())); key(L, .5); key(OK, .6); key(D, .6)
    key(R, .7); check("Ajustar subtítulos", tiene("Ajustar subtítulos"), str(foc())); shot("opciones-mas-subtitulos"); key(OK, 1.2); f = foc(); check("ajustar: foco en Retardo", tiene("Retardo"), str(f))
    for i in range(3): key(R, .5)
    check("ajustar: Tamaño", tiene("Tamaño"), str(foc())); key(U, .6); key(R, .5)
    for i in range(4): key(OK, .4)
    shot("opciones-ajustar"); check("agranda la letra", any("24" == x for x in texts(tree())), str([x for x in texts(tree()) if x][:30]))
    key(BACK, 1.2); check("Atras vuelve a Ajustar subtítulos", tiene("Ajustar subtítulos"), str(foc())); key(BACK, 1.2); check("Atras vuelve a Más", tiene("Más"), str(foc()))
    key(L, .7); key(L, .7); check("Velocidad otra vez", tiene("Velocidad"), str(foc())); key(U, .6); check("arriba va a la que hay puesta", tiene("1×"), str(foc())); tx = [x for x in texts(tree()) if x and x.endswith("×") and len(x) < 6]; check("solo las cuatro velocidades", set(tx) == {"0,75×", "1×", "1,25×", "1,5×"}, str(tx)); key(R, .5); key(R, .5); key(OK, 1); shot("opciones-velocidad"); check("velocidad 1,5", tiene("1,5×"), str(foc()))
def listas():
    # Géneros, y sin «Continuar viendo» en Películas
    if foc()[0] and foc()[0] != "?" and alive(): key(BACK, 1.5)
    check("vuelve a Peliculas", goto("Películas")); time.sleep(1.5); key(R, .8); key(OK, 7); tx = " / ".join(x for x in texts(tree()) if x)
    check("generos con filas", "Drama" in tx, tx[:400]); check("sin Continuar viendo en Peliculas", "Continuar viendo" not in tx); key(D, 2); f = foc(); shot("generos"); check("baja a un genero", f[0] not in (None, "?") and f[0][1] > 300, str(f))
    # Lista completa: cambiar el orden
    for i in range(4):
        if any((x or "") in ("Géneros",) for x in foc()[1]): break
        key(U, 1)
    key(R, .8); key(R, .8); log(f"ver todas: {foc()}"); key(OK, 9); f = foc(); check("entra en la primera caratula", any((x or "").startswith("ES|") for x in f[1]), str(f)); shot("ver-todas")
    def titles(): return [x for x in texts(tree()) if x and x.startswith("ES|")][:5]
    t1 = titles(); names = {}
    for i in range(4):
        if any((x or "") in ("Fecha de estreno",) for x in foc()[1]): break
        key(U, 1)
    f = foc(); check("se llega al orden", "Fecha de estreno" in f[1], str(f))
    key(R, .8); key(OK, 6); shot("orden-subido"); t2 = titles(); key(R, .8); key(OK, 6); shot("orden-valoradas"); t3 = titles()
    check("cada orden cambia la lista", bool(t1 and t2 and t3) and t1 != t2 and t2 != t3 and t1 != t3, f"{t1} {t2} {t3}")
    key(D, 1.2); f = foc(); check("baja a la lista", f[0] not in (None, "?") and any((x or "").startswith("ES|") for x in f[1]), str(f)); a0 = f
    key(U, 1.2); f = foc(); check("subir desde la lista llega al orden", "Mejor valoradas" in f[1], str(f))
    key(R, .8); f = foc(); check("derecha llega a los filtros", any("Géneros" in (x or "") for x in f[1]), str(f)); key(OK, 1.5); shot("menu-generos"); key(D, .6); key(OK, 1); key(BACK, 6); f = foc(); shot("genero-elegido"); log(f"tras elegir genero: {f}")
    check("cerrar el menu deja en el filtro", any("▾" in (x or "") for x in f[1]), str(f)); key(OK, 1.5); key(U, .6); key(U, .6); key(OK, 1); key(BACK, 5); shot("genero-quitado")
    key(D, 1.5); a0 = f = foc(); check("y se vuelve a la lista", any((x or "").startswith("ES|") for x in f[1]), str(f))
    tx = " / ".join(x for x in texts(tree()) if x); check("filtros con nombre", "Géneros" in tx and "Plataformas" in tx, tx[:300])
    key(OK, 4); key(OK, 5); tx = " / ".join(x for x in texts(tree()) if x); shot("dolby"); check("Dolby 5.1 se oye y sin aviso", "no admite" not in tx and sounding(), tx[:300])
    opciones(); time.sleep(10); v = [x.split("NoirVel")[-1] for x in adb("logcat", "-d", "-s", "NoirVel").decode(errors="replace").splitlines() if "real" in x]; r = float(v[-1].split("real")[-1]) if v else 0
    check("la velocidad cambia de verdad con Dolby", 1.35 < r < 1.65 and sounding(), str(v[-2:])); key(BACK, 1)
    for i in range(3):
        key(BACK, 2)
        if any((x or "").startswith("ES|") for x in foc()[1]): break
    f = foc(); shot("vuelta-lista"); check("al volver sigue en la misma", f[1][:1] == a0[1][:1], f"{a0} {f}"); key(BACK, 2)
def largo_atras(): sh("input keyevent --longpress 4"); time.sleep(2)
def tiene(t): return any(t in (x or "") for x in foc()[1])
def modo(nombre):
    """Ajustes › Reproducción › dónde sigue el vídeo."""
    ok = goto("Ajustes")
    for i in range(10):
        if foc()[1][:1] == ["Reproducción"]: break
        key(D, .5)
    key(OK, 2.5)
    for i in range(8):
        if tiene(nombre): break
        key(D, .7)
    ok = ok and tiene(nombre); key(OK, 1); check("ajuste: " + nombre, ok and tiene("En uso"), str(foc()))
def canal():
    goto("Directo"); key(D, 1.2); key(OK, 6); return sounding()
def mini():
    """Al salir de un canal, el vídeo sigue (los cuatro sitios y que se pare)."""
    key(BACK, 3); shot("esquina"); f = foc(); check("al salir, el canal sigue sonando", sounding()); check("esquina: el mando sigue en la lista", f[0] not in (None, "?") and not in_menu(f), str(f))
    check("esquina: llega a Peliculas", goto("Películas")); time.sleep(8); shot("esquina-peliculas"); check("esquina: sigue en Peliculas", sounding())
    check("menu: Volver al video", goto("Volver al vídeo")); shot("esquina-vuelve"); check("vuelve entero y sin cortes", sounding()); key(D, 5); shot("esquina-otro-canal"); check("y se puede cambiar de canal", sounding())
    key(BACK, 3); check("otra vez en pequeño", sounding()); largo_atras(); shot("esquina-cerrada"); check("Atras mantenido lo cierra", not sounding() and alive())
    modo("En la portada"); check("portada: canal", canal()); key(BACK, 3); check("portada: llega a Inicio", goto("Inicio")); time.sleep(1); shot("portada-video"); f = foc()
    check("portada: suena y foco en Pantalla completa", sounding() and "Pantalla completa" in f[1], str(f)); key(D, 2); shot("portada-bajando"); key(U, 1.5); key(OK, 4); shot("portada-entera"); check("portada: vuelve entero", sounding()); key(BACK, 2); largo_atras()
    modo("De fondo"); check("fondo: canal", canal()); key(BACK, 2); shot("fondo-menu"); f = foc(); check("fondo: menu encima y foco en el canal", "VIENDO" in f[1] and sounding(), str(f))
    key(R, .8); a = foc(); key(OK, 6); shot("fondo-otro-canal"); check("fondo: cambia de canal", sounding(), str(a)); key(BACK, 2); key(L, .6); key(L, .8); f = foc(); shot("fondo-izquierda"); log(f"fondo izquierda: {f}")
    for i in range(8):
        if tiene("Películas"): break
        key(D if i > 3 else U, .5)
    check("fondo: menu con el mando", tiene("Películas"), str(foc())); key(OK, 6); shot("fondo-peliculas"); f = foc(); check("fondo: sigue detras de Peliculas", sounding() and f[0] not in (None, "?") and not in_menu(f), str(f)); largo_atras(); shot("fondo-cerrado"); check("fondo: se cierra", not sounding())
    modo("Barra abajo"); check("barra: canal", canal()); key(BACK, 3); goto("Series"); time.sleep(6); shot("barra"); check("barra: suena", sounding())
    goto("Próximos"); time.sleep(2)
    for i in range(14):
        if any(x in ("Pausa", "Pantalla completa", "Cerrar el vídeo") for x in foc()[1]): break
        key(D, .6)
    f = foc(); shot("barra-botones"); check("barra: se llega a sus botones", any(x in ("Pausa", "Pantalla completa", "Cerrar el vídeo") for x in f[1]), str(f)); largo_atras(); check("barra: se cierra", not sounding())
    modo("Que se pare"); check("parar: canal", canal()); key(BACK, 3); check("parar: se para al salir", not sounding())
    modo("En una esquina")
def ready(limit=240):
    t = time.time()
    while time.time()-t < limit:
        if len({x for x in texts(tree()) if x and x.startswith("ES|")}) >= 4: return time.time()-t
        time.sleep(0.5)
CORTA = "corta" in os.environ.get("GITHUB_REF_NAME", "")
start(); log(f"TIEMPO recien instalada: {ready()}")
time.sleep(12)
for n_ in range(0 if CORTA or "intro" in os.environ.get("GITHUB_REF_NAME", "") or "hdr" in os.environ.get("GITHUB_REF_NAME", "") or "barra" in os.environ.get("GITHUB_REF_NAME", "") else 2):
    sh(f"am force-stop {PKG}"); time.sleep(4); start(); log(f"TIEMPO con listas guardadas: {ready()}"); time.sleep(6)
sh(f"am force-stop {PKG}"); time.sleep(4)

# Recomendaciones y «Continuar viendo» (ramas con «gustos»): se parte de un historial inventado
if "gustos" in os.environ.get("GITHUB_REF_NAME", ""):
    import json as J, base64, html
    ms = int(time.time()*1000); MIN = 60000
    def tit(i):
        P = "sombra rio fuego casa noche mar viento reina lobo ciudad invierno secreto camino luz guerra jardin espejo tren isla piedra".split()
        return f"{P[i%20].capitalize()} {P[(i//20)%20]} {P[(i//400)%20]} {i}"
    def prog(k, t, pos, dur, parent=""): return {"key": k, "title": t, "image": "", "url": "http://10.0.2.2:8080/movie/x/x/1.mp4", "pos": pos, "dur": dur, "time": ms - 3600000, "parent": parent}
    # Serie 11: tres capítulos enteros. Serie 31: diez minutos y fuera. Peli 201: entera. Peli 301: entera, con una estrella
    taste = "\n".join("\t".join(l) for l in [["SERIES:31", str(10*MIN), str(ms-9000000), "", "", "EP:3111=600000"], ["MOVIE:201", str(90*MIN), str(ms-8000000), "f", "", ""],
        ["MOVIE:301", str(90*MIN), str(ms-7500000), "f", "", ""], ["SERIES:11", str(130*MIN), str(ms-7000000), "", "EP:a,EP:b,EP:c", ""]]) + "\n"
    extra = {"taste": taste, "tasteOld": "[]", "watched": J.dumps(["SERIES:11", "MOVIE:301", "MOVIE:201"]),
        "history": J.dumps([prog("MOVIE:401", tit(400), 2*MIN, 90*MIN), prog("MOVIE:501", tit(500), 12*MIN, 90*MIN)]),
        "ratings": J.dumps([{"key": "MOVIE:301", "title": "x", "image": "", "stars": 1, "text": "", "time": ms, "label": "Película"}])}
    x = sh(f"run-as {PKG} cat shared_prefs/noirplus.xml"); add = "".join(f'<string name="{k}">{html.escape(v, quote=False).replace(chr(9), "&#9;").replace(chr(10), "&#10;")}</string>' for k, v in extra.items())
    open("/tmp/np.xml", "w").write(x.replace("</map>", add + "</map>")); adb("push", "/tmp/np.xml", "/data/local/tmp/np.xml"); sh(f"run-as {PKG} cp /data/local/tmp/np.xml shared_prefs/noirplus.xml")
    has = lambda t: any(t in (x or "") for x in foc()[1]); todo = lambda: " / ".join(x for x in texts(tree()) if x)
    def inicio(n=9):
        goto("Inicio"); time.sleep(9); out = todo()
        for i in range(n): key(D, 1.2); out += " / " + todo()
        return out
    start(); ready(); time.sleep(20); tx = inicio(); shot("inicio-gustos"); lg = [l.split("NoirGustos:")[-1] for l in adb("logcat", "-d", "-s", "NoirGustos").decode(errors="replace").splitlines() if "->" in l]
    for l in lg: log("GUSTOS " + l[:420])
    check("Continuar viendo: sale la de 12 minutos", tit(500) in tx, tx[:300]); check("Continuar viendo: no sale la de 2 minutos", tit(400) not in tx)
    j = " ".join(lg); check("3 capitulos cuentan y 10 minutos no", tit(10) + "=3.0" in j and tit(30) not in j.split("->")[0], j[:300]); check("la peli con 1 estrella resta", tit(300) + " " in j and "=-6.0" in j or "=-" in j, j[:300])
    check("filas de recomendadas", "Series recomendadas para ti" in tx and "Películas recomendadas para ti" in tx); check("Porque viste, con la serie que sigues", "Porque viste " + tit(10) in tx, tx[tx.find("Porque"):][:200])
    # No me interesa
    for i in range(14): key(U, .3)
    for i in range(10):
        if has("ES|") and "recomendadas" in todo(): break
        key(D, 1.2)
    for i in range(6):
        f = foc()
        if any((x or "").startswith("ES|") for x in f[1]): break
        key(D, 1.2)
    f = foc(); nm = next((x for x in f[1] if (x or "").startswith("ES|")), "?"); sh("input keyevent --longpress 23"); time.sleep(1.5); shot("no-me-interesa"); check("menu con No me interesa", "No me interesa" in todo(), todo()[-300:])
    key(D, .6)
    if not has("No me interesa"): key(D, .6)
    check("se llega a No me interesa", has("No me interesa"), str(foc())); key(OK, 6); shot("ya-no-sale"); f2 = foc(); log(f"antes {nm}, ahora {f2}"); check("desaparece de la fila", nm != "?" and nm not in todo(), nm)
    # Ver de verdad: un rato corto no la deja en «Continuar viendo»; cinco minutos, sí
    goto("Películas"); time.sleep(2); key(D, 1.5); key(D, 1.5); f = foc(); peli = next((x for x in f[1] if (x or "").startswith("ES|")), "?"); corto = peli[4:].split(" (")[0]
    key(OK, 4); key(OK, 6); check("la peli suena", sounding()); time.sleep(25); key(BACK, 1.5); key(BACK, 3); largo_atras()
    for i in range(5):
        if in_menu(foc()): break
        key(BACK, 2)
    tx = inicio(1); check("tras 30 segundos no sale", corto not in tx, corto)
    goto("Películas"); time.sleep(2); key(D, 1.5); key(D, 1.5); key(OK, 4); key(OK, 5); key(U, 1.5); key(R, .5); key(R, .5); key(U, .6); key(R, .4); key(R, .4); key(OK, 1); key(BACK, 1)
    for i in range(12): sh("input keyevent 22")
    shot("a-ver-cinco"); time.sleep(290); key(BACK, 1.5); key(BACK, 3); largo_atras()
    for i in range(5):
        if in_menu(foc()): break
        key(BACK, 2)
    tx = inicio(1); shot("cinco-minutos"); check("tras 5 minutos de verdad, si", corto in tx, tx[:300])
    lg = sh(f"run-as {PKG} cat shared_prefs/noirplus.xml"); m = re.search(r'name="taste">([^<]*)<', lg); log("cuenta: " + (m.group(1)[-160:].replace("&#9;", " ").replace("&#10;", " / ").replace("\t", " ").replace("\n", " / ") if m else "nada"))
    crash = adb("logcat", "-d", "-b", "crash").decode(errors="replace"); check("sin cierres", PKG not in crash and alive(), crash[:2500]); log(f"FIN fallos={fails}"); sys.exit()

# «Saltar intro» (ramas con «intro»): aprender en dos capítulos, que se quite solo, y quitarlo con Atrás
if "intro" in os.environ.get("GITHUB_REF_NAME", ""):
    todo = lambda: " / ".join(x for x in texts(tree()) if x)
    def salta(): sh("input keyevent 22 22 22 22"); time.sleep(11)   # 40 s de una vez
    def capitulo(n):
        """Abre el capítulo n de la temporada 1 desde «Capítulos»."""
        key(U, 1.5)
        for i in range(3): key(L, .5)
        key(U, .8)
        for i in range(8): key(L, .3)
        for i in range(n - 1): key(R, .4)
        log(f"capitulo {n}: {foc()[1][:3]}"); key(OK, 4)
    pref = lambda: sh("run-as com.noirplus.tv cat shared_prefs/noirplus.xml")
    intros = lambda: [l.strip()[:200] for l in pref().splitlines() if "intro" in l]
    start(); ready(); time.sleep(3); goto("Series"); time.sleep(2); key(D, 1.5); key(D, 1.5); key(OK, 5); key(OK, 6); check("suena", sounding()); time.sleep(3); salta(); log(f"tras uno: {intros()}")
    check("un solo salto no basta", any("introTry" in l for l in intros()) and not any('"intros"' in l for l in intros()), str(intros()))
    capitulo(2); time.sleep(5); salta(); log(f"tras dos: {intros()}"); check("dos iguales si", any('"intros"' in l for l in intros()), str(intros()))
    capitulo(3); time.sleep(5); shot("intro-sale"); tx = todo(); check("sale el boton", "Saltar intro" in tx and "no en esta serie" in tx, tx[:300])
    time.sleep(14); tx = todo(); shot("intro-se-va"); check("se quita solo", "Saltar intro" not in tx, tx[:300]); key(OK, 2); check("y OK vuelve a pausar", not sounding()); key(OK, 2); shot("intro-sigue"); check("y a seguir", sounding()); key(82, 1.5); key(BACK, 6)
    capitulo(4); time.sleep(4); shot("intro-otra"); key(BACK, 1.5); shot("intro-quitada"); tx = todo(); check("Atras lo quita y sigue el video", "ya no saldrá" in tx and "no en esta serie" not in tx and sounding(), tx[:300])
    capitulo(5); time.sleep(6); tx = todo(); check("ya no sale en la serie", "Saltar intro" not in tx, tx[:300])
    key(U, 1.5)
    for i in range(8):
        if tiene("Más"): break
        key(R, .4)
    key(OK, 1.2)
    for i in range(5):
        if tiene("Saltar intro"): break
        key(R, .4)
    check("en Mas esta Saltar intro", tiene("Saltar intro"), str(foc())); key(U, .7); shot("intro-opcion"); log(str(foc())); key(L, .5); key(OK, 1); log(f"al final: {intros()}"); tx = pref(); check("se recupera", "SERIES" not in tx.split('name="introOff"')[-1][:60] if 'name="introOff"' in tx else True, tx.split('name="introOff"')[-1][:120]); key(BACK, 1); key(BACK, 1)
    crash = adb("logcat", "-d", "-b", "crash").decode(errors="replace"); check("sin cierres", PKG not in crash and alive(), crash[:2500]); log(f"FIN fallos={fails}"); sys.exit()

# Etiqueta de HDR y vídeo de prueba (ramas con «hdr»)
if "hdr" in os.environ.get("GITHUB_REF_NAME", ""):
    todo = lambda: " / ".join(x for x in texts(tree()) if x)
    def fuera():
        for i in range(6):
            if in_menu(foc()): break
            key(BACK, 2)
    def traza(): return [l.split("NoirHdr")[-1][:260] for l in adb("logcat", "-d", "-s", "NoirHdr").decode(errors="replace").splitlines() if "NoirHdr" in l]
    start(); ready(); time.sleep(3); goto("Ajustes")
    for i in range(10):
        if foc()[1][:1] == ["Reproducción"]: break
        key(D, .5)
    key(OK, 2.5)
    for i in range(24):
        if tiene("Vídeo de prueba HDR"): break
        key(D, .6)
    check("fila del vídeo de prueba", tiene("Vídeo de prueba HDR"), str(foc())); shot("hdr-ajustes"); adb("logcat", "-c")
    key(OK, 3); shot("hdr-1"); t1 = todo(); time.sleep(2); shot("hdr-2"); lg = traza(); log(f"traza {lg} pantalla {t1[:300]}")
    check("detecta HDR10", any("HDR10" in l for l in lg) or "HDR10" in t1, t1[:300]); check("avisa si la pantalla no puede", "no admite HDR10" in t1 or "no admite HDR10" in todo() or "no puede con este vídeo (4K · HDR10)" in t1, t1[:300])
    time.sleep(14); key(D, 1); shot("hdr-controles"); log("controles " + todo()[:300]); key(BACK, 1); key(BACK, 3); tx = todo(); shot("hdr-vuelta"); check("vuelve a Ajustes", "Reproducción" in tx, tx[:200]); fuera(); goto("Inicio"); time.sleep(3)
    tx = todo(); check("no sale en Continuar viendo", "prueba HDR" not in tx, tx[:300])
    # Dos películas: una se ve (marcada como HDR) y la otra es un .mkv de 10 bits que esta tele no puede descodificar
    for n in (0, 1):
        adb("logcat", "-c"); goto("Películas"); time.sleep(2); key(D, 1.5); key(D, 1.5)
        for _ in range(n): key(R, .6)
        key(OK, 5); key(OK, 1); shot(f"peli-{n}-a"); t1 = todo(); shot(f"peli-{n}-b"); t1 += " / " + todo(); time.sleep(3); lg = traza(); log(f"peli {n} {lg} {t1[:300]}")
        check(f"peli {n}: dice HDR10", "HDR10" in t1, t1[:300]); check(f"peli {n}: avisa", "no admite HDR10" in t1 or "no puede con este vídeo (SD · HDR10)" in t1, t1[:300])
        time.sleep(8); key(D, 1); shot(f"peli-{n}-controles"); key(BACK, 1); fuera(); largo_atras()
    adb("logcat", "-c"); goto("Series"); time.sleep(2); key(D, 1.5); key(D, 1.5); key(OK, 5); key(OK, 4); t1 = todo(); shot("normal"); time.sleep(3); lg = traza(); log(f"normal {lg} {t1[:200]}")
    check("vídeo normal sin HDR", bool(lg) and all("normal" in l for l in lg), str(lg)); time.sleep(8); key(D, 1); shot("normal-controles")
    crash = adb("logcat", "-d", "-b", "crash").decode(errors="replace"); check("sin cierres", PKG not in crash and alive(), crash[:2500]); log(f"FIN fallos={fails}"); sys.exit()

# Qué va en la barra (ramas con «barra»): se cambia en Ajustes y se mira en el reproductor
if "barra" in os.environ.get("GITHUB_REF_NAME", ""):
    has = lambda t: any(t in (x or "") for x in foc()[1]); todo = lambda: " / ".join(x for x in texts(tree()) if x)
    def fuera():
        for i in range(6):
            if in_menu(foc()): break
            key(BACK, 2)
    def ver(n):
        goto("Series"); time.sleep(2); key(D, 1.5); key(D, 1.5); key(OK, 5); key(OK, 6); key(OK, 2) if not sounding() else None; time.sleep(6); key(82, 2); shot(n); return todo()
    start(); ready(); time.sleep(3); tx = ver("barra-antes"); check("de serie", "Ajustar subtítulos" not in tx and all(t in tx for t in ("Capítulos", "Audio", "Subtítulos", "Velocidad", "Apagar", "Más")), tx[:300]); key(BACK, 1); fuera(); largo_atras()
    ok = goto("Ajustes")
    for i in range(10):
        if foc()[1][:1] == ["Reproducción"]: break
        key(D, .5)
    key(OK, 2.5)
    def fila(nombre):
        """Baja hasta la fila de esa opción (su texto queda a la altura del foco)."""
        for i in range(22):
            t = tree(); f = foc()
            y = [int(re.findall(r"\d+", e.get("bounds"))[1]) for e in t.iter("node") if (e.get("text") or "") == nombre] if t is not None else []
            if f[0] not in (None, "?") and y and any(f[0][1] - 40 < v < f[0][3] + 20 for v in y) and any(x in ("En la barra", "En «Más»", "Oculto") for x in f[1]): return True
            key(D, .6)
        return False
    check("fila Ajustar subtítulos", fila("Ajustar subtítulos"), str(foc())); shot("ajustes-barra")
    for i in range(3):
        if has("En la barra"): break
        key(L, .4)
    check("en la barra", has("En la barra"), str(foc())); key(OK, .8)
    check("fila Apagar", fila("Apagar"), str(foc()))
    for i in range(3):
        if has("Oculto"): break
        key(R, .4)
    check("oculto", has("Oculto"), str(foc())); key(OK, .8); shot("ajustes-barra-cambiada"); fuera()
    tx = ver("barra-despues"); check("cambia la barra", "Ajustar subtítulos" in tx and "Apagar" not in tx, tx[:300])
    key(R, .5); key(R, .5); check("se llega", has("Ajustar subtítulos"), str(foc())); key(OK, 1.2); check("se abre", has("Retardo"), str(foc())); shot("barra-ajustar"); key(BACK, 1.2); check("Atras vuelve a la barra", has("Ajustar subtítulos") and "Velocidad" in todo(), str(foc()))
    for i in range(4):
        if has("Más"): break
        key(R, .5)
    key(OK, 1.2); tx = todo(); check("en Más quedan Sonido e Imagen", has("Sonido") and "Imagen" in tx and "Ajustar" not in tx, tx[:300]); key(BACK, 1.2); check("Atras vuelve a Más", has("Más"), str(foc()))
    crash = adb("logcat", "-d", "-b", "crash").decode(errors="replace"); check("sin cierres", PKG not in crash and alive(), crash[:2500]); log(f"FIN fallos={fails}"); sys.exit()

# Solo las opciones del reproductor (ramas con «menu»)
if "menu" in os.environ.get("GITHUB_REF_NAME", ""):
    start(); ready(); time.sleep(3)
    def reproductor():
        goto("Películas"); time.sleep(3); key(D, 1.5); key(D, 1.5); key(OK, 4); key(OK, 6); shot("peli"); check("la peli suena", sounding()); opciones()
        time.sleep(10); v = [x.split("NoirVel")[-1] for x in adb("logcat", "-d", "-s", "NoirVel").decode(errors="replace").splitlines() if "real" in x]; r = float(v[-1].split("real")[-1]) if v else 0
        check("la velocidad cambia de verdad", 1.35 < r < 1.65, str(v[-2:]))
        log(f"IMAGEN 1,5: {adb('logcat', '-d', '-s', 'NoirImagen').decode(errors='replace').splitlines()[-1:]}")
        key(L, .5); key(L, .5); key(OK, 14); log(f"IMAGEN 1,25: {adb('logcat', '-d', '-s', 'NoirImagen').decode(errors='replace').splitlines()[-1:]}"); shot("opciones-125")
        key(BACK, 1.5); f = foc(); shot("opciones-cerradas"); check("Atras las cierra y la peli sigue", sounding() and "Velocidad" not in str(texts(tree())), str(f))
        key(D, 1.2); key(OK, 2); f = foc(); shot("desde-la-ruedita"); check("la ruedita abre las opciones", any("Audio" in (x or "") for x in f[1]), str(f)); key(BACK, 1.5)
    # Con «dos» en el nombre, solo series, búsqueda y «Porque viste…»
    if "dos" not in os.environ.get("GITHUB_REF_NAME", ""): reproductor()
    has = lambda t: any(t in (x or "") for x in foc()[1])
    todo = lambda: " / ".join(x for x in texts(tree()) if x)
    # Con «mas», solo cómo queda la fila en una serie y se acaba
    if "mas" in os.environ.get("GITHUB_REF_NAME", ""):
        for i in range(5):
            key(BACK, 2)
            if in_menu(foc()): break
        goto("Series"); time.sleep(2); key(D, 1.5); key(D, 1.5); key(OK, 5); key(OK, 6); key(U, 1.5); key(L, 1.2); shot("serie-capitulos"); check("Capitulos", has("Capítulos"), str(foc())); key(R, .5); key(R, .5); key(R, .5); key(U, .5); key(R, .5); key(OK, 1); key(D, .5); key(R, .5); key(U, .5); key(R, .5); key(OK, 1); key(D, .6); shot("serie-todo-puesto"); check("cabe todo con valores", "Capítulos" in todo() and "Más" in todo(), todo()[:300])
        crash = adb("logcat", "-d", "-b", "crash").decode(errors="replace"); check("sin cierres", PKG not in crash and alive(), crash[:2500]); log(f"FIN fallos={fails}"); sys.exit()
    # Serie: capítulos sin salir, velocidad recordada y apagado al acabar
    goto("Series"); time.sleep(3); key(D, 1.5); key(D, 1.5); key(OK, 5); f = foc(); log(f"ficha de serie: {f}"); key(OK, 6); check("la serie suena", sounding())
    key(U, 1.5); key(L, 1.2); f = foc(); shot("capitulos"); check("boton Capitulos", has("Capítulos"), str(f)); tx = todo(); check("salen los capitulos y las temporadas", "Capitulo 1" in tx and "Temporada 2" in tx and "Viendo" in tx, tx[:500])
    key(U, .8); f = foc(); check("arriba va al que estas viendo", has("Viendo"), str(f)); key(U, .8); check("arriba otra vez, las temporadas", has("Temporada 1"), str(foc())); key(R, .5); key(OK, 1); key(D, .8); key(R, .6); f = foc(); shot("capitulos-t2"); check("capitulos de la temporada 2", has("2. Capitulo 2"), str(f))
    key(D, .6); check("abajo vuelve a Capitulos", has("Capítulos"), str(foc())); key(U, .6); check("y arriba al mismo capitulo", has("2. Capitulo 2"), str(foc())); key(OK, 6); key(U, 1.5); tx = todo(); shot("t2e2"); check("salta al T2 E2", "T2 E2" in tx and sounding(), tx[:300])
    key(R, .5); key(R, .5); key(U, .5); key(R, .4); key(R, .4); key(R, .5); key(OK, 1); check("serie a 1,25", has("1,25×"), str(foc())); key(BACK, 1); key(BACK, 3); f = foc(); log(f"fuera: {f}"); largo_atras()
    for i in range(6):
        if in_menu(foc()): break
        key(BACK, 2)
    goto("Series"); time.sleep(2); key(D, 1.5); key(D, 1.5); key(OK, 5); key(OK, 5); key(OK, 4); key(U, 1.5); tx = todo(); shot("serie-otra-vez"); check("se abre otra vez a 1,25", "1,25×" in tx, tx[:400])
    for i in range(6):
        if has("Apagar"): break
        key(R, .5)
    check("Apagar", has("Apagar"), str(foc())); key(U, .5); key(R, .5); key(OK, 1); shot("apagar"); check("al acabar el capitulo", has("Al acabar"), str(foc())); key(BACK, 1.5)
    for i in range(62): sh("input keyevent 22")
    t = time.time()
    while time.time() - t < 200 and sounding(): time.sleep(2)
    time.sleep(3); tx = todo(); shot("apagado"); time.sleep(12); shot("apagado-luego"); check("se para al acabar y no salta al siguiente", "Vídeo parado" in tx and "A CONTINUACI" not in tx and not sounding(), f"{time.time()-t:.0f}s {tx[:300]}")
    key(OK, 6); shot("apagado-sigue"); check("OK sigue con el siguiente", sounding(), todo()[:200]); key(BACK, 2); largo_atras()
    for i in range(6):
        if in_menu(foc()): break
        key(BACK, 2)
    # «Porque viste…»: la serie que se acaba de terminar
    goto("Inicio"); time.sleep(9); vista = ""
    for i in range(9):
        tx = todo()
        if "Porque viste" in tx: vista = tx[tx.index("Porque viste"):][:200]; break
        key(D, 1.5)
    shot("porque-viste"); check("fila Porque viste", bool(vista), vista)
    # Actriz desde la ficha y desde Buscar
    goto("Películas"); time.sleep(2); key(D, 1.5); key(D, 1.5); key(OK, 6)
    for i in range(6):
        if has("Reparto"): break
        key(R, .6)
    check("boton Reparto", has("Reparto"), str(foc())); key(OK, 2); shot("reparto"); f = foc(); check("menu con los nombres", "Marta Nieto" in todo() and "Directora Inventada" in todo(), str(f)); key(D, .6); check("baja a la actriz", has("Marta Nieto"), str(foc())); key(OK, 7); shot("actriz"); tx = todo(); f = foc()
    check("lo que hay de la actriz", "6 títulos" in tx and "Series" in tx, tx[:400]); check("foco en la primera", has("ES|"), str(f)); key(OK, 4); key(BACK, 2.5); check("Atras vuelve a la actriz", "títulos en tu lista" in todo(), str(foc()))
    for i in range(6):
        if in_menu(foc()): break
        key(BACK, 2)
    goto("Buscar"); time.sleep(1); sh("input text Marta%sNieto"); time.sleep(4); shot("buscar-actriz"); tx = todo(); check("sale en Buscar", "Actores y directores" in tx and "Actriz" in tx, tx[:400]); key(66, 1.5)
    for i in range(4):
        if has("Marta Nieto  ·"): break
        key(D, .8)
    check("se llega al nombre", has("Marta Nieto  ·"), str(foc())); key(OK, 6); check("abre lo suyo", "6 títulos" in todo(), todo()[:300])
    for i in range(8):
        if in_menu(foc()): break
        key(BACK, 2)
    goto("Directo"); key(D, 1.2); key(OK, 6); key(82, 2); shot("canal-opciones"); f = foc(); check("en un canal tambien", any("Audio" in (x or "") for x in f[1]) and sounding(), str(f)); key(BACK, 1.5); check("se cierran y el canal sigue", sounding())
    crash = adb("logcat", "-d", "-b", "crash").decode(errors="replace"); check("sin cierres", PKG not in crash and alive(), crash[:2500]); log(f"FIN fallos={fails}"); sys.exit()

# Prueba corta (ramas con «corta»): solo listas completas, reproductor y Directo
if CORTA:
    start(); ready(); time.sleep(3); key(BACK, 1.5); listas()
    if foc()[0] and foc()[0] != "?" and alive(): key(BACK, 1.5)
    check("llega a Directo", goto("Directo")); key(D, 1.2); key(OK, 6); check("el canal se reproduce", sounding()); shot("canal"); mini()
    crash = adb("logcat", "-d", "-b", "crash").decode(errors="replace"); check("sin cierres", PKG not in crash and alive(), crash[:1500])
    def has(f, t): return any(t in (x or "") for x in f[1])
    def todo(): return " / ".join(x for x in texts(tree()) if x)
    check("abre el panel de ajustes", goto("Ajustes")); time.sleep(1); shot("ajustes-rapidos"); tx = todo(); f = foc()
    check("ajustes rapidos", "Actualizar lista" in tx and "Actualizar app" in tx and "Todos los ajustes" in tx, tx[:500]); check("foco en Actualizar lista", has(f, "Actualizar lista"), str(f))
    key(OK, 1.2); shot("lista-actualizando"); time.sleep(20); tx = todo(); shot("lista-actualizada")
    check("actualiza la lista", "Listo" in tx or "Ahora mismo" in tx, tx[:500]); f = foc(); check("el foco sigue ahi", has(f, "Actualizar lista"), str(f))
    for i in range(6):
        if has(foc(), "Igualar pantalla") or has(foc(), "Siguiente"): break
        key(D, .7)
    a = foc(); key(OK, 1); b = foc(); shot("activado-desactivado"); key(OK, 1); c = foc()
    check("activado / desactivado al pulsar", a[1] == c[1] and a[1] != b[1] and "ctivado" in str(a) + str(b), f"{a} {b} {c}")
    key(L, .5); key(L, .5); key(L, .5); check("izquierda no se sale del panel", foc()[0] not in (None, "?") and "Todos los ajustes" in todo() and not in_menu(foc()), str(foc()))
    key(BACK, 1.5); f = foc(); shot("panel-cerrado"); check("Atras cierra el panel", "Todos los ajustes" not in todo() and f[0] not in (None, "?") and not in_menu(f), str(f))
    check("se vuelve a abrir", goto("Ajustes"))
    for i in range(12):
        if has(foc(), "Todos los ajustes"): break
        key(D, .5)
    f = foc(); check("baja hasta Todos los ajustes", has(f, "Todos los ajustes"), str(f)); shot("panel-abajo"); key(OK, 2.5); f = foc(); shot("todos-rapidos"); check("foco en el icono Rapidos", has(f, "Rápidos"), str(f))
    for nm in ("Perfiles", "Cuenta", "Reproducción", "Subtítulos", "Imagen", "Contenido", "Aparatos", "Acerca de"):
        key(R, 1.2); f = foc(); shot("todos-" + nm.split()[0]); check("icono " + nm, has(f, nm), str(f))
    for i in range(5): key(L, .7)
    f = foc(); check("vuelve a Reproduccion o Subtitulos", has(f, "Reproducción") or has(f, "Subtítulos"), str(f))
    if not has(f, "Subtítulos"): key(R, 1)
    ys = []
    for i in range(7): key(D, .8); f = foc(); ys.append(f[0] and f[0] != "?" and f[0][1])
    shot("subtitulos-abajo"); log(f"subtitulos hacia abajo: {ys}"); check("baja por las filas", all(ys) and len(set(ys)) >= 4, str(ys))
    key(BACK, 1.2); f = foc(); check("Atras sube a los iconos", has(f, "Subtítulos"), str(f)); key(L, 1); key(D, .8)
    for i in range(10):
        if has(foc(), "Igualar"): break
        key(D, .7)
    a = foc(); key(OK, 1); b = foc(); shot("fila-activado"); key(OK, 1); check("fila activado / desactivado", a[1] != b[1] and has(a, "Igualar"), f"{a} {b}")
    key(BACK, 1.2); key(BACK, 1.2); f = foc(); check("Atras otra vez abre el menu", in_menu(f), str(f))
    # Entrar directo a un apartado
    check("panel otra vez", goto("Ajustes"))
    for i in range(12):
        if foc()[1][:1] == ["Subtítulos"]: break
        key(D, .5)
    key(OK, 2.5); f = foc(); shot("directo-a-subtitulos"); check("entra en Subtitulos", has(f, "Subtítulos") and "Tipografía" in todo(), str(f))
    crash = adb("logcat", "-d", "-b", "crash").decode(errors="replace"); check("sin cierres en ajustes", PKG not in crash and alive(), crash[:1500])
    # La web va atrasada y GitHub tiene una versión nueva: se tiene que enterar
    import urllib.request
    urllib.request.urlopen("http://localhost:8080/gh/publicar", timeout=5).read()
    goto("Ajustes"); key(R, .6); key(OK, 5); f = foc(); tx = todo(); shot("version-nueva"); check("encuentra la version nueva aunque la web vaya atrasada", tiene("Actualizar app") and ("Hay una nueva" in tx or "Descargando" in tx or "2.0.9894" in tx or "404" in tx), f"{f} {tx[-400:]}"); key(BACK, 1.5)
    check("sin saludo", "Buen" not in todo())
    # Al volver a abrir se actualiza sola (se retrasa la hora guardada quitando la espera de 3 minutos)
    time.sleep(170); sh(f"am force-stop {PKG}"); time.sleep(2); start(); seen = ""
    for i in range(40):
        tx = " / ".join(x for x in texts(tree()) if x)
        m = re.search(r"(Actualizando la lista…|Lista actualizada[^/]*|No se ha podido actualizar la lista)", tx)
        if m: seen += m.group(1) + " | "; shot("aviso-lista")
        if "Lista actualizada" in seen: break
        time.sleep(1)
    check("al abrir se actualiza sola", "Lista actualizada" in seen, seen[:300])
    crash = adb("logcat", "-d", "-b", "crash").decode(errors="replace"); check("sin cierres al final", PKG not in crash and alive(), crash[:1500])
    log(f"FIN fallos={fails}"); sys.exit()

# 1. Arranque: cuánto tarda en salir la primera carátula y si se puede bajar mientras carga
t0 = time.time(); start(); time.sleep(2.5)
for i in range(4): key(D, 0.4)
f = foc(); shot("arranque"); log(f"foco tras bajar nada mas abrir ({time.time()-t0:.0f}s): {f}")
if NEW: check("se puede bajar mientras carga", f[0] not in (None, "?") and f[0][1] > 150, str(f))
first = None
while time.time()-t0 < 240:
    tx = texts(tree())
    # Una fila lista = varias carátulas en pantalla (la cabecera solo enseña un título)
    if len({x for x in tx if x and x.startswith("ES|")}) >= 4: first = time.time()-t0; break
    time.sleep(1)
log(f"primera fila lista a los {first and round(first)} s"); shot("inicio-cargado")
check("cargan las filas", first is not None)
time.sleep(4)
for i in range(3): key(U, 0.8)
t1 = time.time()
ys = []
for i in range(7): 
    key(D, 1.2); f = foc()
    if NEW and i > 0 and not f[1]:
        w = time.time()
        while time.time()-w < 90 and not f[1]: time.sleep(1); f = foc()
        log(f"  fila {i}: esperando {time.time()-w:.0f} s a que cargue")
    ys.append(f)
shot("inicio-bajando"); log("recorrido hacia abajo: " + " | ".join(str(x) for x in ys))
check("baja por las filas", len({str(x[1]) for x in ys if x[1]}) >= 4 and all(x[0] not in (None, "?") for x in ys))
if NEW:
    key(BACK, 1.2); f = foc(); shot("atras-al-menu"); check("Atras abre el menu", in_menu(f) and "Inicio" in f[1], str(f))
    key(BACK, 0.8); shot("atras-aviso"); check("Atras en Inicio no cierra a la primera", alive() and PKG in sh("dumpsys activity activities | grep -m1 -i resumedactivity"))
    time.sleep(3)
    key(R, 1.5); shot("portada"); f = foc(); check("derecha cierra el menu y deja en Reproducir", any("Reproducir" in (x or "") for x in f[1]), str(f))
    key(L, 1.2); f = foc(); shot("izquierda-menu"); check("izquierda abre el menu", in_menu(f), str(f))
    key(D, .5); key(D, .5); f = foc(); check("se mueve por el menu", in_menu(f) and "Películas" in f[1], str(f)); shot("menu-peliculas")
    key(R, 1.2); f = foc(); check("derecha vuelve sin cambiar de seccion", any("Reproducir" in (x or "") for x in f[1]), str(f))
    key(R, .5); key(R, .5); f = foc(); check("llega a Ver ficha", "Ver ficha" in f[1], str(f)); key(R, 2.5); shot("siguiente-destacado"); f = foc(); check("sigue en Ver ficha", "Ver ficha" in f[1], str(f))
    key(D, 1.5); shot("primera-fila"); key(R, .5); key(R, .5); a_ = foc(); key(L, .5); key(L, .8); a0 = foc(); key(L, 1.2); f = foc(); shot("menu-desde-fila")
    check("izquierda en la primera caratula abre el menu", in_menu(f), str(f)); key(R, 1.2); f = foc(); check("y derecha vuelve a la misma", f == a0 and a_ != a0, f"{a0} {f}")
    key(D, 1); key(D, 1); key(L, 1.2); f = foc(); check("tambien desde filas de abajo", in_menu(f), str(f)); key(R, 1.2)
    # Peliculas
    check("llega a Peliculas", goto("Películas")); time.sleep(1.5); f = foc(); shot("abre-en-plataformas"); check("se abre en Plataformas", any("Plataformas" in (x or "") for x in f[1]), str(f)); check("sin Estrenos", "Estrenos" not in texts(tree()))
    time.sleep(4)
    key(D, 1.5); f = foc(); shot("peliculas-netflix"); check("baja a Netflix", f[0] not in (None, "?") and f[0][1] > 300, str(f))
    key(OK, 3); shot("ficha"); key(OK, 6); shot("video")
    key(R, 0.5); shot("video-toque"); time.sleep(2)
    sh("input keyevent --longpress 22"); time.sleep(1); shot("video-mantener"); time.sleep(3)
    b4 = sounding(); check("el video se reproduce", b4); key(HOME, 4)
    check("Home para el video", b4 and not sounding())
    start(); time.sleep(3); shot("vuelta-de-home"); key(BACK, 1); key(BACK, 2); f = foc(); shot("vuelta-ficha"); log(f"vuelta: {f}")
    key(BACK, 2); f = foc(); shot("vuelta-peliculas"); check("al volver el foco sigue en su sitio", f[0] not in (None, "?") and f[0][1] > 300, str(f))
    # Pulsaciones al azar por las filas: el foco no puede desaparecer nunca
    import random; random.seed(3); lost = []; path = []
    for i in range(60):
        k_ = random.choice([D, D, D, U, U, R, R, L]); path.append({D: "D", U: "U", R: "R", L: "L"}[k_]); key(k_, 0.35)
        if i % 3 == 2:
            time.sleep(0.4); f = foc()
            if f[0] is None: lost.append("".join(path)); log(f"  FOCO PERDIDO tras {lost[-1]}")
    shot("al-azar"); check("60 pulsaciones al azar sin perder el foco", not lost, str(foc()))
    # Series
    check("llega a Series", goto("Series")); key(D, 2); key(OK, 4); f = foc(); shot("ficha-serie")
    check("la ficha abre en Ver", any("T1 E1" in (x or "") for x in f[1]), str(f))
    key(OK, 5); shot("capitulo-1"); time.sleep(19); shot("a-continuacion"); key(OK, 2); shot("a-continuacion-cancelado")
    time.sleep(9); shot("sigue-mismo-capitulo"); check("Cancelar no pasa de capitulo", sounding())
    time.sleep(17); shot("fin-capitulo"); key(L, 1); shot("ver-ahora"); key(OK, 5); shot("siguiente-capitulo")
    key(BACK, 1.5); key(BACK, 2.5); f = foc(); shot("ficha-serie-vuelta"); log(f"vuelta a la serie: {f}")
    # Mi Noir+: lo que está a medias, con la ficha en el menú de mantener pulsado
    if foc()[0] and foc()[0] != "?" and alive(): key(BACK, 1.5)
    check("llega a Mi Noir+", goto("Mi Noir+")); time.sleep(2); shot("mi-noir"); tx = " / ".join(x for x in texts(tree()) if x)
    check("Mi Noir+ junta lo tuyo", "Continuar viendo" in tx, tx[:400])
    sh("input keyevent --longpress 23"); time.sleep(1.5); shot("menu-continuar"); tx = " / ".join(x for x in texts(tree()) if x)
    check("ofrece Ir a la ficha", "Ir a la ficha" in tx, tx[-200:]); key(OK, 4); shot("ficha-desde-continuar")
    tx = " / ".join(x for x in texts(tree()) if x); check("abre la ficha", "Tráiler" in tx, tx[:300]); key(BACK, 2)
    check("vuelve a Inicio", goto("Inicio")); tx = " / ".join(x for x in texts(tree()) if x); shot("inicio-etiquetas"); check("boton Ver ficha", "Ver ficha" in tx)
    reco = "recomendadas para ti" in tx
    for i in range(3): key(D, 1.5); reco = reco or any("recomendadas para ti" in (x or "") for x in texts(tree()))
    shot("recomendadas"); check("salen las recomendadas", reco)
    seen = set()
    for i in range(8): seen |= {x for x in texts(tree()) if x in ("Estreno", "Nueva temporada", "Nuevo capítulo")}; key(D, 1.5)
    shot("etiquetas"); check("etiquetas en las caratulas", len(seen) >= 2, str(seen))
    listas()
    # Directo
    if foc()[0] and foc()[0] != "?" and alive(): key(BACK, 1.5)
    check("llega a Directo", goto("Directo")); shot("directo"); log(f"directo: {foc()}"); key(D, 1.2); shot("directo-foco"); key(OK, 6); shot("canal")
    check("el canal se reproduce", sounding())
    key(12, 0.3); shot("marcando-5"); time.sleep(4); shot("canal-5")
    for i in range(3): key(D, 0.1)
    time.sleep(2.5); shot("zapping"); key(BACK, 2)
    # Buscador
    check("llega a Buscar", goto("Buscar")); log(f"buscar: {foc()}"); sh("input text lobo"); time.sleep(8); shot("buscar-teclado"); key(BACK, 2); shot("buscar-resultados")
    tx = " / ".join(x for x in texts(tree()) if x); log("busqueda: " + tx[:300]); check("busca por tipo", "Películas" in tx and "Series" in tx and "Lobo" in tx)
    check("llega a Ajustes", goto("Ajustes")); f = foc(); shot("ajustes"); check("foco en Ajustes", f[0] not in (None, "?") and not in_menu(f), str(f))
    check("llega a Proximos", goto("Próximos")); f = foc(); shot("proximos"); log(f"proximos: {f}")
crash = adb("logcat", "-d", "-b", "crash").decode(errors="replace")
check("sin cierres", PKG not in crash and alive(), crash[:1500])
open(f"{OUT}/logcat.txt", "wb").write(adb("logcat", "-d", t=90)[-400000:])
log(f"FIN fallos={fails}")
