<?php
/** Noir+ · página de descargas (jonatanmontero.es/noir). Atajos: ?apk descarga Android y ?exe descarga Windows. */
if (isset($_GET['apk'])) { header('Location: dl.php?f=android/NoirPlus.apk', true, 302); exit; }
if (isset($_GET['exe'])) { header('Location: dl.php?f=windows/NoirPlus-Setup.exe', true, 302); exit; }
header('Content-Type: text/html; charset=utf-8');
$year = date('Y');
?><!doctype html>
<html lang="es"><head>
<meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<meta name="robots" content="noindex,nofollow">
<meta name="theme-color" content="#0a0a0c">
<title>Noir+ · Descargas</title>
<style>
:root{--bg:#0a0a0c;--card:rgba(255,255,255,.035);--card2:rgba(255,255,255,.06);--line:rgba(255,255,255,.08);--tx:#f5f5f7;--sub:#a1a1aa;--mute:#71717a;--gold:#e8b04f;--gold2:#b9791d}
*{box-sizing:border-box}html{scroll-behavior:smooth}html,body{margin:0}
body{background:var(--bg);color:var(--tx);font:15px/1.6 Inter,-apple-system,BlinkMacSystemFont,"Segoe UI",Roboto,sans-serif;-webkit-font-smoothing:antialiased;overflow-x:hidden}
.glow{position:fixed;left:50%;top:-35vh;width:120vw;height:80vh;transform:translateX(-50%);background:radial-gradient(closest-side,rgba(232,176,79,.16),transparent 70%);pointer-events:none;z-index:0}
.wrap{position:relative;z-index:1;max-width:1040px;margin:0 auto;padding:0 24px}
nav{display:flex;align-items:center;justify-content:space-between;padding:22px 0}
.brand{display:flex;align-items:center;gap:10px;font-weight:700;font-size:17px;color:var(--tx);text-decoration:none}
.logo{width:34px;height:34px;border-radius:10px;background:linear-gradient(135deg,#f6cd7c,var(--gold2));color:#141414;font-weight:800;font-size:13px;display:grid;place-items:center;box-shadow:0 6px 24px rgba(232,176,79,.25)}
nav .links a{color:var(--sub);text-decoration:none;font-size:14px;margin-left:22px}nav .links a:hover{color:var(--tx)}
.hero{text-align:center;padding:72px 0 60px}
.pill{display:inline-flex;align-items:center;gap:8px;font-size:12.5px;color:var(--sub);border:1px solid var(--line);background:var(--card);padding:6px 13px;border-radius:999px}
.pill i{width:7px;height:7px;border-radius:50%;background:#34d399;box-shadow:0 0 10px #34d399}.pill b{color:var(--tx);font-weight:600}
h1{font-size:clamp(40px,7vw,70px);line-height:1.03;letter-spacing:-2px;margin:22px 0 16px;font-weight:800}
h1 span{background:linear-gradient(135deg,#fde3a7,var(--gold) 45%,var(--gold2));-webkit-background-clip:text;background-clip:text;color:transparent}
.hero p{color:var(--sub);font-size:18px;max-width:560px;margin:0 auto 32px}
.cta{display:flex;gap:12px;justify-content:center;flex-wrap:wrap}
.btn{display:inline-flex;align-items:center;justify-content:center;gap:10px;text-decoration:none;font-weight:700;font-size:15px;padding:14px 22px;border-radius:14px;transition:transform .15s,box-shadow .15s;border:1px solid transparent}
.btn:hover{transform:translateY(-2px)}
.btn.gold{background:linear-gradient(135deg,#f6cd7c,var(--gold) 50%,var(--gold2));color:#161106;box-shadow:0 10px 30px rgba(232,176,79,.25)}
.btn.ghost{background:var(--card2);border-color:var(--line);color:var(--tx)}
section{padding:46px 0}
.sec-t{font-size:12.5px;text-transform:uppercase;letter-spacing:1.6px;color:var(--gold);font-weight:700;margin:0 0 8px}
h2{font-size:30px;letter-spacing:-.6px;margin:0 0 24px}
.feat{display:grid;grid-template-columns:repeat(auto-fit,minmax(220px,1fr));gap:14px}
.f{background:var(--card);border:1px solid var(--line);border-radius:18px;padding:22px}
.f .e{font-size:22px;width:46px;height:46px;border-radius:12px;background:var(--card2);display:grid;place-items:center;margin-bottom:14px}
.f h3{margin:0 0 6px;font-size:16px}.f p{margin:0;color:var(--sub);font-size:14px}
.grid{display:grid;grid-template-columns:repeat(auto-fit,minmax(290px,1fr));gap:16px}
.card{background:linear-gradient(180deg,rgba(255,255,255,.05),rgba(255,255,255,.02));border:1px solid var(--line);border-radius:22px;padding:26px;display:flex;flex-direction:column}
.card .top{display:flex;align-items:center;justify-content:space-between;gap:10px;margin-bottom:4px}
.card h3{margin:0;font-size:19px}
.tag{font-size:12px;color:var(--sub);background:var(--card2);border:1px solid var(--line);padding:3px 10px;border-radius:999px;white-space:nowrap}.tag b{color:var(--tx)}
.card .desc{color:var(--sub);font-size:14px;margin:6px 0 20px}
.steps{list-style:none;margin:16px 0 0;padding:0;counter-reset:s}
.steps li{counter-increment:s;display:flex;gap:12px;padding:10px 0;border-top:1px solid var(--line);color:var(--sub);font-size:14px}
.steps li:first-child{border-top:0}
.steps li:before{content:counter(s);flex:0 0 22px;height:22px;border-radius:50%;background:var(--card2);color:var(--tx);font-size:12px;font-weight:700;display:grid;place-items:center;margin-top:1px}
.steps b{color:var(--tx)}
code{font-family:ui-monospace,SFMono-Regular,Menlo,monospace;background:rgba(232,176,79,.12);color:#f6cd7c;padding:2px 8px;border-radius:6px;font-size:12.5px;white-space:nowrap}
.news{margin-top:18px;border-top:1px dashed var(--line);padding-top:14px;font-size:13px;color:var(--sub)}
.news b{display:block;color:var(--tx);font-size:11.5px;text-transform:uppercase;letter-spacing:1px;margin-bottom:4px}
.news ul{margin:0;padding-left:18px}.news li{margin:3px 0}
.note{display:flex;gap:14px;align-items:flex-start;background:var(--card);border:1px solid var(--line);border-radius:18px;padding:20px 22px;color:var(--sub);font-size:14px}
.note .e{font-size:20px;line-height:1}.note b{color:var(--tx)}.note p{margin:0 0 8px}.note p:last-child{margin:0}
footer{border-top:1px solid var(--line);margin-top:30px;padding:26px 0 40px;color:var(--mute);font-size:13px;display:flex;justify-content:space-between;flex-wrap:wrap;gap:10px}
footer a{color:var(--sub);text-decoration:none;margin-left:16px}
@media(max-width:600px){nav .links{display:none}.hero{padding:40px 0 36px}h2{font-size:25px}}
</style></head><body><div class="glow"></div><div class="wrap">

<nav><a class="brand" href="#"><span class="logo">N+</span>Noir+</a>
  <div class="links"><a href="#descargas">Descargas</a><a href="#instalar">Cómo instalar</a><a href="#listas">Tus listas</a><a href="#privacidad">Privacidad</a></div></nav>

<header class="hero">
  <span class="pill"><i></i>Última versión · Android <b id="hv">…</b> · Windows <b id="hw">…</b></span>
  <h1>Tu tele, <span>a tu manera.</span></h1>
  <p>Un reproductor elegante para la tele, el móvil y el ordenador, con guía de programación y próximos estrenos.</p>
  <div class="cta"><a class="btn gold" href="#descargas">⬇ Descargar Noir+</a><a class="btn ghost" href="#instalar">Cómo instalar</a></div>
</header>

<section>
  <p class="sec-t">Qué ofrece</p><h2>Pensado para verlo todo cómodo</h2>
  <div class="feat">
    <div class="f"><div class="e">📅</div><h3>Guía de programación</h3><p>Qué echan ahora y a continuación, con la parrilla del día.</p></div>
    <div class="f"><div class="e">🎬</div><h3>Próximos estrenos</h3><p>Lo que llega a las plataformas, con su ficha y fecha de estreno.</p></div>
    <div class="f"><div class="e">📺</div><h3>Hecho para el mando</h3><p>Se maneja con las flechas de la tele, con el dedo en el móvil y con el teclado en Windows.</p></div>
    <div class="f"><div class="e">🔄</div><h3>Siempre al día</h3><p>Se actualiza sola y recuerda por dónde ibas en cada aparato.</p></div>
  </div>
</section>

<section id="descargas">
  <p class="sec-t">Descargas</p><h2>Elige tu aparato</h2>
  <div class="grid">
    <div class="card">
      <div class="top"><h3>📺 Android TV y móvil</h3><span class="tag">v<b id="av">…</b></span></div>
      <p class="desc">Teles con Android TV o Google TV, Fire TV, y móviles o tablets Android.</p>
      <a class="btn gold" href="?apk">⬇ Descargar APK</a>
      <div class="news" id="an" hidden></div>
    </div>
    <div class="card">
      <div class="top"><h3>💻 Windows</h3><span class="tag">v<b id="wv">…</b></span></div>
      <p class="desc">Windows 10 y 11. En pantalla completa o en ventana, con atajos de teclado.</p>
      <a class="btn ghost" href="?exe">⬇ Descargar instalador</a>
      <div class="news" id="wn" hidden></div>
    </div>
  </div>
</section>

<section id="instalar">
  <p class="sec-t">Cómo instalar</p><h2>En un par de minutos</h2>
  <div class="grid">
    <div class="card"><h3>📺 En la tele</h3>
      <ol class="steps"><li><span>Instala la app <b>Downloader</b> desde la tienda de tu tele.</span></li>
        <li><span>Ábrela y escribe <code>jonatanmontero.es/noir/?apk</code></span></li>
        <li><span>Pulsa <b>Instalar</b>. Si te lo pide, permite instalar apps desde Downloader.</span></li></ol></div>
    <div class="card"><h3>📱 En el móvil</h3>
      <ol class="steps"><li><span>Pulsa <b>Descargar APK</b> desde el móvil.</span></li>
        <li><span>Abre el archivo descargado.</span></li>
        <li><span>Si te lo pide, permite instalar apps de esta fuente y pulsa <b>Instalar</b>.</span></li></ol></div>
    <div class="card"><h3>💻 En Windows</h3>
      <ol class="steps"><li><span>Descarga y abre <b>NoirPlus-Setup.exe</b>.</span></li>
        <li><span>Si Windows avisa, pulsa <b>Más información → Ejecutar de todas formas</b>.</span></li>
        <li><span>Sigue los pasos y abre Noir+ desde el escritorio.</span></li></ol></div>
  </div>
</section>

<section id="listas">
  <p class="sec-t">Tus listas</p><h2>Las listas las pones tú</h2>
  <div class="note"><span class="e">📺</span><div>
    <p><b>Noir+ es solo un reproductor.</b> No incluye canales, películas ni series, y no proporciona, vende ni gestiona listas de reproducción.</p>
    <p>Cada persona añade su propia lista al abrir la app por primera vez. Quien la añade es el único responsable de que esa lista sea legal y de tener derecho a ver lo que contiene.</p>
  </div></div>
</section>

<section id="privacidad">
  <p class="sec-t">Privacidad</p><h2>Uso privado</h2>
  <div class="note"><span class="e">🔒</span><div>
    <p><b>Noir+ es de uso privado.</b> La primera vez que abras la app, tu aparato tiene que ser aprobado antes de poder usarla.</p>
    <p>Para eso se guardan solo algunos datos técnicos de cada aparato: modelo y nombre, versión de la app y cuándo se conectó por última vez. Para poder ayudarte si algo falla, también se ve el usuario de la lista que has puesto, el servidor y si tu cuenta está activa y hasta cuándo, <b>nunca la contraseña</b>. <b>No se guarda qué ves.</b> Lo único que se recuerda es por dónde vas en una película o serie, para que puedas seguir en otro de tus aparatos.</p>
    <p><b>La ubicación no es exacta.</b> Solo se usa una zona aproximada que sale de la dirección de internet de la conexión (normalmente un punto de la red de tu operador, no tu casa). Sirve, entre otras cosas, para evitar conexiones malintencionadas desde fuera del país.</p>
    <p>Estos datos solo se usan para dar acceso, proteger el servicio y resolver problemas. No se venden ni se ceden a nadie, y puedes pedir que se borren los de tu aparato cuando quieras.</p>
  </div></div>
</section>

<footer><span>© <?= $year ?> Noir+</span><span><a href="#descargas">Descargas</a><a href="#listas">Tus listas</a><a href="#privacidad">Privacidad</a></span></footer>
</div>
<script>
(function(){
  var D = "dl.php?f=";
  function disp(v, base){ var p = v.split("."), n = +p[p.length-1]; return n >= base ? p.slice(0,-1).join(".") + "." + (n - base) : v; }
  function set(ids, v){ ids.forEach(function(id){ var e = document.getElementById(id); if (e) e.textContent = v; }); }
  function news(el, arr){ if(!arr||!arr[0]||!arr[0].items||!arr[0].items.length) return; var h = "<b>Novedades</b><ul>";
    arr[0].items.slice(0,3).forEach(function(i){ var x=document.createElement("span"); x.textContent=i; h += "<li>"+x.innerHTML+"</li>"; }); el.innerHTML = h + "</ul>"; el.hidden = false; }
  fetch(D+"android/latest.json").then(function(r){return r.json()}).then(function(j){ set(["av","hv"], disp(j.tag.replace(/^v/,""),105)); }).catch(function(){});
  fetch(D+"android/changelog.json").then(function(r){return r.json()}).then(function(a){ news(document.getElementById("an"), a); }).catch(function(){});
  fetch(D+"windows/windows-version.txt").then(function(r){return r.text()}).then(function(v){ set(["wv","hw"], disp(v.trim(),58)); }).catch(function(){});
  fetch(D+"windows/changelog-windows.json").then(function(r){return r.json()}).then(function(a){ news(document.getElementById("wn"), a); }).catch(function(){});
})();
</script>
</body></html>
