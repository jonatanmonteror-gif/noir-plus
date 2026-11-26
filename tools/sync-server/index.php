<?php
/** Noir+ · página de descargas (jonatanmontero.es/noir). Atajos: ?apk descarga Android y ?exe descarga Windows. */
if (isset($_GET['apk'])) { header('Location: dl.php?f=android/NoirPlus.apk', true, 302); exit; }
if (isset($_GET['exe'])) { header('Location: dl.php?f=windows/NoirPlus-Setup.exe', true, 302); exit; }
header('Content-Type: text/html; charset=utf-8');
?><!doctype html>
<html lang="es"><head>
<meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<meta name="robots" content="noindex,nofollow">
<title>Noir+ · Descargas</title>
<style>
:root{--bg:#0b0b0d;--card:#141417;--card2:#1c1c21;--line:#26262c;--tx:#f4f4f6;--sub:#9a9aa3;--gold:#e0a43a}
*{box-sizing:border-box}html,body{margin:0}body{background:radial-gradient(1200px 600px at 50% -200px,#1d1a14 0%,var(--bg) 60%);color:var(--tx);font:15px/1.5 Inter,-apple-system,"Segoe UI",Roboto,sans-serif;min-height:100vh}
.wrap{max-width:980px;margin:0 auto;padding:56px 22px 40px}
.brand{display:flex;align-items:center;gap:14px;margin-bottom:10px}.logo{width:52px;height:52px;border-radius:14px;background:linear-gradient(135deg,#f1c06a,#b47a1c);color:#141414;font-weight:800;font-size:20px;display:grid;place-items:center;letter-spacing:-1px}
h1{font-size:34px;margin:0;letter-spacing:-.5px}.lead{color:var(--sub);margin:4px 0 36px;font-size:16px}
.grid{display:grid;grid-template-columns:repeat(auto-fit,minmax(300px,1fr));gap:16px}
.card{background:var(--card);border:1px solid var(--line);border-radius:20px;padding:24px;display:flex;flex-direction:column}
.card h2{margin:0;font-size:20px;display:flex;align-items:center;gap:10px}.ic{font-size:26px}
.ver{color:var(--sub);font-size:13px;margin:6px 0 18px}.ver b{color:var(--tx)}
.btn{display:flex;align-items:center;justify-content:center;gap:8px;background:var(--tx);color:#111;text-decoration:none;font-weight:700;padding:14px 18px;border-radius:14px;transition:transform .15s,opacity .15s}
.btn:hover{transform:translateY(-1px);opacity:.92}.btn.gold{background:linear-gradient(135deg,#f1c06a,#c98d2a)}
.how{margin:18px 0 0;padding:0;list-style:none;color:var(--sub);font-size:13.5px}.how li{padding:6px 0;border-top:1px solid var(--line)}.how li:first-child{border-top:0}
code{background:var(--card2);color:var(--tx);padding:2px 7px;border-radius:6px;font-size:13px}
.news{margin-top:18px;background:var(--card2);border-radius:14px;padding:12px 14px;font-size:13px;color:var(--sub)}.news b{color:var(--tx);font-size:12px;text-transform:uppercase;letter-spacing:.5px}
.news ul{margin:6px 0 0;padding-left:18px}.news li{margin:3px 0}
.note{margin-top:28px;color:var(--sub);font-size:13px;text-align:center}
</style></head><body><div class="wrap">
<div class="brand"><div class="logo">N+</div><h1>Noir+</h1></div>
<p class="lead">Descarga la última versión para tu tele, tu móvil o tu ordenador.</p>
<div class="grid">
  <div class="card">
    <h2><span class="ic">📺</span> Android TV y móvil</h2>
    <div class="ver" id="av">Versión <b>…</b></div>
    <a class="btn gold" href="?apk">⬇ Descargar para Android</a>
    <ul class="how">
      <li><b>En la tele:</b> abre la app <b>Downloader</b> y escribe <code>jonatanmontero.es/noir/?apk</code></li>
      <li><b>En el móvil:</b> pulsa el botón y abre el archivo descargado. Si te lo pide, permite instalar apps de esta fuente.</li>
    </ul>
    <div class="news" id="an" hidden></div>
  </div>
  <div class="card">
    <h2><span class="ic">💻</span> Windows</h2>
    <div class="ver" id="wv">Versión <b>…</b></div>
    <a class="btn" href="?exe">⬇ Descargar para Windows</a>
    <ul class="how">
      <li>Abre <b>NoirPlus-Setup.exe</b> y sigue los pasos.</li>
      <li>Si Windows avisa, pulsa <b>Más información → Ejecutar de todas formas</b>.</li>
    </ul>
    <div class="news" id="wn" hidden></div>
  </div>
</div>
<p class="note">Las apps se actualizan solas. Para entrar necesitas que te den acceso desde el panel de Noir+.</p>
</div>
<script>
(function(){
  var D = "dl.php?f=";
  function disp(v, base){ var p = v.split("."), n = +p[p.length-1]; return n >= base ? p.slice(0,-1).join(".") + "." + (n - base) : v; }
  function news(el, arr){ if(!arr||!arr[0]||!arr[0].items||!arr[0].items.length) return; var h = "<b>Novedades</b><ul>";
    arr[0].items.slice(0,4).forEach(function(i){ var x=document.createElement("span"); x.textContent=i; h += "<li>"+x.innerHTML+"</li>"; }); el.innerHTML = h + "</ul>"; el.hidden = false; }
  fetch(D+"android/latest.json").then(function(r){return r.json()}).then(function(j){ document.querySelector("#av b").textContent = disp(j.tag.replace(/^v/,""),105); }).catch(function(){});
  fetch(D+"android/changelog.json").then(function(r){return r.json()}).then(function(a){ news(document.getElementById("an"), a); }).catch(function(){});
  fetch(D+"windows/windows-version.txt").then(function(r){return r.text()}).then(function(v){ document.querySelector("#wv b").textContent = disp(v.trim(),58); }).catch(function(){});
  fetch(D+"windows/changelog-windows.json").then(function(r){return r.json()}).then(function(a){ news(document.getElementById("wn"), a); }).catch(function(){});
})();
</script>
</body></html>
