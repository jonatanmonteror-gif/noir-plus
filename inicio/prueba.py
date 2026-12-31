"""Prueba de la pantalla de inicio en un aparato simulado: se maneja con el mando y se mira qué hay en pantalla."""
import re, subprocess, sys, time
import xml.etree.ElementTree as ET
PKG = "com.noirplus.inicio"; mal = []; n = 0
def adb(*a): return subprocess.run(["adb", *a], capture_output=True).stdout
def sh(c): return adb("shell", c).decode(errors="replace")
def key(k, w=.8, largo=False): sh(f"input keyevent {'--longpress ' if largo else ''}{k}"); time.sleep(w)
U, D, L, R, OK, BACK, HOME = 19, 20, 21, 22, 23, 4, 3
def shot(x):
    global n; n += 1; open(f"/tmp/c/{n:02d}-{x}.png", "wb").write(adb("exec-out", "screencap", "-p"))
def arbol():
    for _ in range(4):
        sh("uiautomator dump /sdcard/u.xml"); x = adb("exec-out", "cat", "/sdcard/u.xml")
        try: return ET.fromstring(x)
        except ET.ParseError: time.sleep(1)
    return ET.fromstring("<h/>")
def textos(e=None): return [x.get("text") for x in (e if e is not None else arbol()).iter() if x.get("text")]
def foco():
    t = arbol()
    for x in t.iter():
        if x.get("focused") == "true":
            b = list(map(int, re.findall(r"\d+", x.get("bounds")))); return b, textos(x)
    return None, []
def delante(): m = re.search(r"mResumedActivity.*? (\S+)/", sh("dumpsys activity activities")); return m[1] if m else "?"
def ok(q, c, extra=""):
    print("PRUEBA", "BIEN" if c else "MAL ", q, "" if c else str(extra)[:500], flush=True)
    if not c: mal.append(q)
def nombre():
    """Nombre de la casilla enfocada (va debajo, en su propio texto)."""
    b, t = foco()
    if not b: return None
    for x in arbol().iter():
        if x.get("text"):
            c = list(map(int, re.findall(r"\d+", x.get("bounds"))))
            if c[1] >= b[3] - 2 and c[1] < b[3] + 60 and abs((c[0] + c[2]) / 2 - (b[0] + b[2]) / 2) < 12: return x.get("text")
    return None

# El inicio de Google TV tiene prioridad de sistema: hay que desactivarlo para que mande otro
sh("pm disable-user --user 0 com.google.android.tvlauncher"); sh(f"cmd package set-home-activity {PKG}/.MainActivity"); key(HOME, 6); key(HOME, 3); shot("inicio"); t = textos()
ok("es la pantalla de inicio", delante() == PKG, delante()); ok("reloj y fecha", any(re.fullmatch(r"\d{1,2}:\d\d", x) for x in t) and any(" de " in x for x in t), t)
ok("cinco casillas", all(x in t for x in ("Noir+", "YouTube", "Netflix", "HDMI", "Ajustes")), t); ok("foco en Noir+", nombre() == "Noir+", (foco(), nombre()))
v = []
for i in range(5): v.append(nombre()); key(R)
ok("se recorre con la derecha", v == ["Noir+", "YouTube", "Netflix", "HDMI", "Ajustes"], v); shot("ajustes-foco")
key(OK, 1.5); shot("ajustes"); t = textos(); ok("panel de ajustes", "Wi-Fi" in t and "Bluetooth" in t and "Imagen" in t, t); ok("ya es el inicio: no lo pide", "Usar como pantalla de inicio" not in t, t)
key(L); ok("no se sale del panel", "Wi-Fi" in foco()[1], foco())
key(OK, 3); shot("wifi"); ok("abre el Wi-Fi del sistema", delante() != PKG, delante()); key(HOME, 2); ok("Inicio vuelve y cierra el panel", delante() == PKG and "Bluetooth" not in textos() and nombre() == "Noir+", (delante(), nombre()))
key(BACK, 1.5); ok("Atras no hace nada", delante() == PKG and nombre() == "Noir+", (delante(), nombre()))
key(OK, 1.5); shot("no-instalada"); ok("avisa si no esta instalada", any("no está instalada" in x for x in textos()), textos())
key(R); key(R); key(OK, 1.5, largo=True); shot("menu"); t = textos(); ok("mantener OK abre su menu", "Quitar del inicio" in t and "Cambiar por otra aplicación" in t, t)
key(D); key(OK, 4); key(R); shot("elegir"); a = foco()[1]; ok("lista de aplicaciones", bool(a), textos()); key(OK, 2); shot("cambiada"); ok("la casilla cambia", bool(a) and nombre() == a[0], (a, nombre()))
key(OK, 4); ok("y abre esa aplicacion", delante() != PKG, delante()); key(HOME, 2)
key(R); key(R); key(R); key(OK, 2.5); shot("hdmi"); print("PRUEBA hdmi:", textos(), delante(), flush=True); key(HOME, 1.5)
key(R); key(R); key(OK, 1.5, largo=True); key(D); key(D); key(OK, 2); shot("movida"); t = [x for x in textos()]; ok("se mueve", nombre() == a[0], nombre())
sh(f"am force-stop {PKG}"); key(HOME, 4); ok("se acuerda al reiniciar", a and a[0] in textos(), textos())
c = adb("logcat", "-d", "-b", "crash").decode(errors="replace"); ok("sin cierres", PKG not in c, c[:1500])
print("PRUEBA FIN fallos=" + str(mal), flush=True)
