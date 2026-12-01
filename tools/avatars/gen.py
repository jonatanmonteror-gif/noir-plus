# Avatares originales de Noir+, estilo "plano" (fondo liso, cara grande y gráfica).
# No copian ningún personaje real ni de ninguna obra.
import os, subprocess, shutil

S = 512

def bg(c):
    return f'<rect width="{S}" height="{S}" fill="{c}"/>'

def wrap(body):
    return (f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {S} {S}" width="{S}" height="{S}">'
            f'{body}</svg>')

def eyes(y=248, dx=56, r=17, c="#20202a", shine=True):
    s = (f'<circle cx="{256-dx+5}" cy="{y-6}" r="5" fill="#fff"/>'
         f'<circle cx="{256+dx+5}" cy="{y-6}" r="5" fill="#fff"/>') if shine else ""
    return (f'<circle cx="{256-dx}" cy="{y}" r="{r}" fill="{c}"/>'
            f'<circle cx="{256+dx}" cy="{y}" r="{r}" fill="{c}"/>{s}')

def smile(y=312, w=46, c="#20202a", sw=13):
    return f'<path d="M{256-w} {y} Q256 {y+w*0.9} {256+w} {y}" stroke="{c}" stroke-width="{sw}" fill="none" stroke-linecap="round"/>'

def cheeks(y=300, dx=92, r=18, c="#ff7a7a", op=0.45):
    return (f'<circle cx="{256-dx}" cy="{y}" r="{r}" fill="{c}" opacity="{op}"/>'
            f'<circle cx="{256+dx}" cy="{y}" r="{r}" fill="{c}" opacity="{op}"/>')

AV = {}

# ============ CIENCIA FICCIÓN ============
AV["astronauta"] = bg("#2d3a7a") + \
  '<circle cx="256" cy="262" r="172" fill="#eef2f8"/><circle cx="256" cy="262" r="132" fill="#1b2744"/>' + \
  '<path d="M164 236 Q256 150 348 236" stroke="#6ea8ff" stroke-width="24" fill="none" stroke-linecap="round" opacity="0.75"/>' + \
  '<circle cx="306" cy="306" r="30" fill="#6ea8ff" opacity="0.45"/>' + \
  '<rect x="212" y="372" width="88" height="34" rx="12" fill="#ff6b4a"/>' + \
  '<circle cx="104" cy="120" r="6" fill="#fff"/><circle cx="410" cy="150" r="5" fill="#fff"/><circle cx="130" cy="380" r="4" fill="#fff"/>'

AV["alien"] = bg("#0f6f58") + \
  '<path d="M256 96 Q396 120 396 268 Q396 420 256 440 Q116 420 116 268 Q116 120 256 96 Z" fill="#8ff0bf"/>' + \
  '<ellipse cx="204" cy="262" rx="40" ry="56" fill="#0c1a14" transform="rotate(-16 204 262)"/>' + \
  '<ellipse cx="308" cy="262" rx="40" ry="56" fill="#0c1a14" transform="rotate(16 308 262)"/>' + \
  '<circle cx="196" cy="244" r="11" fill="#fff"/><circle cx="300" cy="244" r="11" fill="#fff"/>' + \
  smile(y=352, w=40, c="#0c6b4e", sw=12)

AV["robot"] = bg("#2a4a58") + \
  '<rect x="120" y="150" width="272" height="240" rx="56" fill="#cfd9df"/>' + \
  '<rect x="158" y="200" width="196" height="120" rx="36" fill="#17262e"/>' + \
  '<circle cx="212" cy="260" r="26" fill="#49e3ff"/><circle cx="300" cy="260" r="26" fill="#49e3ff"/>' + \
  '<rect x="222" y="300" width="68" height="12" rx="6" fill="#49e3ff"/>' + \
  '<rect x="236" y="104" width="40" height="46" rx="12" fill="#cfd9df"/><circle cx="256" cy="98" r="18" fill="#ff5a5a"/>' + \
  '<rect x="96" y="232" width="26" height="80" rx="12" fill="#9fb0b9"/><rect x="390" y="232" width="26" height="80" rx="12" fill="#9fb0b9"/>'

AV["mago"] = bg("#5a2a88") + \
  '<path d="M120 212 L256 36 L392 212 Z" fill="#3a1a60"/><path d="M100 214 Q256 182 412 214 Q256 246 100 214 Z" fill="#4a2278"/>' + \
  '<circle cx="312" cy="120" r="12" fill="#ffd23f"/><circle cx="214" cy="150" r="8" fill="#ffd23f"/>' + \
  '<circle cx="256" cy="300" r="120" fill="#f0caa6"/>' + \
  eyes(y=288, dx=48) + smile(y=346) + \
  '<path d="M196 400 Q256 470 316 400 Q300 452 256 460 Q212 452 196 400 Z" fill="#e8e2f0"/>'

# ============ AVENTURA ============
AV["detective"] = bg("#3f3626") + \
  '<circle cx="256" cy="300" r="128" fill="#e9be98"/>' + \
  '<path d="M128 226 Q256 196 384 226 L372 248 Q256 220 140 248 Z" fill="#5a4630"/>' + \
  '<path d="M172 226 Q182 132 256 130 Q330 132 340 226 Z" fill="#6b5338"/><rect x="172" y="208" width="168" height="18" fill="#2b2118"/>' + \
  eyes(y=300, dx=44) + smile(y=352, w=36) + \
  '<circle cx="372" cy="356" r="40" fill="none" stroke="#d4af37" stroke-width="12"/><path d="M400 384 L440 424" stroke="#d4af37" stroke-width="16" stroke-linecap="round"/>'

AV["pirata"] = bg("#0f5c6c") + \
  '<circle cx="256" cy="296" r="132" fill="#d9a77f"/>' + \
  '<path d="M124 232 Q256 128 388 232 Q256 212 124 232 Z" fill="#1a1a1a"/><path d="M124 232 Q256 206 388 232" stroke="#d4af37" stroke-width="10" fill="none"/>' + \
  '<circle cx="300" cy="300" r="16" fill="#1b1b1f"/>' + \
  '<ellipse cx="212" cy="300" rx="30" ry="26" fill="#111"/><path d="M182 288 L182 420" stroke="#111" stroke-width="8"/>' + \
  smile(y=356, w=40, c="#6b3f2a")

AV["ninja"] = bg("#20202a") + \
  '<circle cx="256" cy="286" r="150" fill="#2b2b36"/>' + \
  '<rect x="150" y="248" width="212" height="70" rx="34" fill="#f0c6a0"/>' + \
  eyes(y=283, dx=40, r=15) + \
  '<path d="M140 240 L360 222 L360 250 L140 268 Z" fill="#d7263d"/><path d="M360 230 L440 206 L428 258 Z" fill="#d7263d"/>'

AV["vaquero"] = bg("#c4702a") + \
  '<circle cx="256" cy="306" r="126" fill="#e2ae84"/>' + \
  '<path d="M96 232 Q256 268 416 232 Q256 254 96 232 Z" fill="#6b3f1f"/>' + \
  '<path d="M172 236 Q168 146 216 136 Q256 158 296 136 Q344 146 340 236 Z" fill="#7d4a24"/><rect x="172" y="214" width="168" height="16" fill="#3b2412"/>' + \
  eyes(y=306, dx=46) + smile(y=360, w=40, c="#7a4a2e")

AV["caballero"] = bg("#39485a") + \
  '<path d="M138 300 Q138 138 256 132 Q374 138 374 300 Q374 376 320 410 L192 410 Q138 376 138 300 Z" fill="#c2ccd6"/>' + \
  '<rect x="186" y="238" width="140" height="20" rx="8" fill="#141c26"/>' + \
  '<path d="M256 132 L256 410" stroke="#9aa6b2" stroke-width="8"/>' + \
  '<path d="M256 132 Q306 70 372 60 Q330 108 306 142 Z" fill="#c0392b"/>' + \
  '<rect x="204" y="300" width="20" height="40" rx="6" fill="#141c26"/><rect x="288" y="300" width="20" height="40" rx="6" fill="#141c26"/>'

AV["guerrera"] = bg("#6b2d5c") + \
  '<path d="M138 300 Q128 150 256 140 Q384 150 374 300 Q392 392 348 432 Q360 320 336 244 Q302 196 256 202 Q210 196 176 244 Q152 320 164 432 Q120 392 138 300 Z" fill="#c45a2a"/>' + \
  '<circle cx="256" cy="300" r="112" fill="#f0c9a8"/>' + \
  '<path d="M172 236 Q256 200 340 236 L332 256 Q256 226 180 256 Z" fill="#d4af37"/>' + \
  eyes(y=296, dx=46) + smile(y=352) + '<circle cx="256" cy="212" r="12" fill="#4fd1c5"/>'

# ============ TERROR ============
AV["vampiro"] = bg("#4a0d1a") + \
  '<circle cx="256" cy="296" r="140" fill="#e9e3ec"/>' + \
  '<path d="M150 246 Q166 150 256 142 Q346 150 362 246 Q318 196 256 216 Q194 196 150 246 Z" fill="#161016"/>' + \
  eyes(y=288, dx=50, r=16, c="#8b1424") + \
  '<path d="M216 338 Q256 360 296 338" stroke="#5a1020" stroke-width="10" fill="none" stroke-linecap="round"/>' + \
  '<path d="M232 346 l8 26 l8 -22 Z" fill="#fff"/><path d="M264 346 l8 22 l8 -26 Z" fill="#fff"/>'

AV["zombi"] = bg("#2c4420") + \
  '<circle cx="256" cy="296" r="138" fill="#9cc47a"/>' + \
  '<path d="M150 210 L176 180 L198 206 L230 170 L250 204 L286 174 L306 206 L338 184 L336 222 Q256 192 162 224 Z" fill="#43351f"/>' + \
  '<circle cx="204" cy="290" r="18" fill="#20202a"/><ellipse cx="308" cy="290" rx="20" ry="14" fill="#20202a"/>' + \
  '<path d="M204 352 L344 344" stroke="#3a4a20" stroke-width="10" stroke-linecap="round"/>' + \
  '<path d="M300 318 l26 10 M300 330 l22 -16" stroke="#5a2a2a" stroke-width="6" stroke-linecap="round"/>'

AV["fantasma"] = bg("#2a2550") + \
  '<path d="M128 470 L128 256 Q128 112 256 112 Q384 112 384 256 L384 470 L340 428 L298 470 L256 428 L214 470 L172 428 Z" fill="#f4f4fa"/>' + \
  '<ellipse cx="212" cy="262" rx="26" ry="34" fill="#20202a"/><ellipse cx="300" cy="262" rx="26" ry="34" fill="#20202a"/>' + \
  '<ellipse cx="256" cy="336" rx="24" ry="30" fill="#20202a"/>'

AV["calavera"] = bg("#3b4047") + \
  '<path d="M138 260 Q138 120 256 120 Q374 120 374 260 Q374 334 328 364 L328 410 L304 410 L304 374 L282 374 L282 410 L230 410 L230 374 L208 374 L208 410 L184 410 L184 364 Q138 334 138 260 Z" fill="#eef0f2"/>' + \
  '<ellipse cx="208" cy="256" rx="40" ry="48" fill="#15181c"/><ellipse cx="304" cy="256" rx="40" ry="48" fill="#15181c"/>' + \
  '<path d="M256 292 l-20 48 l20 12 l20 -12 Z" fill="#15181c"/>' + \
  '<path d="M212 366 L212 410 M240 370 L240 410 M272 370 L272 410 M300 366 L300 410" stroke="#15181c" stroke-width="8"/>'

AV["bruja"] = bg("#4a1d6b") + \
  '<path d="M112 206 L256 20 L400 206 Z" fill="#1c1030"/><path d="M88 208 Q256 170 424 208 Q256 240 88 208 Z" fill="#241640"/>' + \
  '<circle cx="312" cy="120" r="12" fill="#ffd23f"/>' + \
  '<circle cx="256" cy="302" r="118" fill="#9ccc7a"/>' + \
  eyes(y=290, dx=46) + \
  '<path d="M214 352 Q256 384 298 352" stroke="#3a5a24" stroke-width="11" fill="none" stroke-linecap="round"/>' + \
  '<path d="M300 332 l10 22 l-22 -6 Z" fill="#3a5a24"/>'

AV["monstruo"] = bg("#6a1b9a") + \
  '<path d="M150 300 Q134 150 256 140 Q378 150 362 300 Q380 384 332 424 L180 424 Q132 384 150 300 Z" fill="#ab47bc"/>' + \
  '<path d="M204 146 l-18 -46 M308 146 l18 -46" stroke="#ab47bc" stroke-width="14" stroke-linecap="round"/>' + \
  '<circle cx="180" cy="90" r="14" fill="#e1bee7"/><circle cx="332" cy="90" r="14" fill="#e1bee7"/>' + \
  '<circle cx="256" cy="268" r="66" fill="#fff"/><circle cx="256" cy="274" r="34" fill="#20202a"/><circle cx="244" cy="262" r="10" fill="#fff"/>' + \
  '<path d="M196 350 L218 350 L230 368 L242 350 L270 350 L282 368 L294 350 L316 350" stroke="#3a0d4a" stroke-width="10" fill="none" stroke-linejoin="round"/>'

AV["momia"] = bg("#6d5a3a") + \
  '<circle cx="256" cy="296" r="140" fill="#e8dec6"/>' + \
  '<g stroke="#b7a884" stroke-width="9" fill="none" opacity="0.9"><path d="M128 230 Q256 210 384 234"/><path d="M126 282 Q256 266 386 288"/><path d="M132 334 Q256 352 380 332"/><path d="M130 180 Q256 166 382 186"/><path d="M150 384 Q256 400 362 382"/></g>' + \
  '<rect x="186" y="268" width="60" height="30" rx="10" fill="#15140f"/><rect x="266" y="268" width="60" height="30" rx="10" fill="#15140f"/>' + \
  '<circle cx="216" cy="283" r="11" fill="#9fe0c0"/><circle cx="296" cy="283" r="11" fill="#9fe0c0"/>'

# ============ ANIMACIÓN / INFANTIL ============
AV["gato"] = bg("#2d3350") + \
  '<path d="M156 206 L168 96 L240 172 Z M356 206 L344 96 L272 172 Z" fill="#f29e4c"/>' + \
  '<circle cx="256" cy="300" r="134" fill="#f29e4c"/>' + \
  '<path d="M160 280 Q210 250 250 282 L250 306 Q210 324 160 306 Z" fill="#111"/>' + \
  '<path d="M352 280 Q302 250 262 282 L262 306 Q302 324 352 306 Z" fill="#111"/>' + \
  '<circle cx="205" cy="290" r="11" fill="#ffd23f"/><circle cx="307" cy="290" r="11" fill="#ffd23f"/>' + \
  '<path d="M256 326 l-14 14 h28 Z" fill="#3a1d0b"/>' + \
  '<path d="M150 342 L210 336 M150 362 L210 350 M362 342 L302 336 M362 362 L302 350" stroke="#fff" stroke-width="4" opacity="0.8"/>'

AV["zorro"] = bg("#2e6b3f") + \
  '<path d="M150 230 L152 104 L232 180 Z M362 230 L360 104 L280 180 Z" fill="#e8742f"/>' + \
  '<path d="M130 266 Q256 150 382 266 Q358 392 256 414 Q154 392 130 266 Z" fill="#e8742f"/>' + \
  '<path d="M196 330 Q256 304 316 330 Q300 400 256 404 Q212 400 196 330 Z" fill="#fbe9d7"/>' + \
  '<circle cx="214" cy="286" r="13" fill="#20202a"/><circle cx="298" cy="286" r="13" fill="#20202a"/>' + \
  '<ellipse cx="256" cy="344" rx="16" ry="12" fill="#20202a"/>' + \
  '<path d="M140 262 Q256 214 372 262 L372 282 Q256 234 140 282 Z" fill="#c0392b"/>'

AV["dragon"] = bg("#7a1f1f") + \
  '<path d="M176 196 L142 90 L214 170 Z M336 196 L370 90 L298 170 Z" fill="#f2c14e"/>' + \
  '<circle cx="256" cy="300" r="138" fill="#d9483b"/>' + \
  '<ellipse cx="256" cy="352" rx="78" ry="52" fill="#f08a5d"/>' + \
  '<ellipse cx="208" cy="270" rx="22" ry="28" fill="#ffe066"/><ellipse cx="304" cy="270" rx="22" ry="28" fill="#ffe066"/>' + \
  '<rect x="201" y="252" width="12" height="36" rx="6" fill="#20202a"/><rect x="297" y="252" width="12" height="36" rx="6" fill="#20202a"/>' + \
  '<circle cx="230" cy="348" r="8" fill="#7a1f1f"/><circle cx="282" cy="348" r="8" fill="#7a1f1f"/>'

AV["panda"] = bg("#9fb1bd") + \
  '<circle cx="168" cy="186" r="54" fill="#1b1b1f"/><circle cx="344" cy="186" r="54" fill="#1b1b1f"/>' + \
  '<circle cx="256" cy="302" r="140" fill="#fafafa"/>' + \
  '<ellipse cx="206" cy="288" rx="40" ry="50" fill="#1b1b1f" transform="rotate(-12 206 288)"/>' + \
  '<ellipse cx="306" cy="288" rx="40" ry="50" fill="#1b1b1f" transform="rotate(12 306 288)"/>' + \
  '<circle cx="210" cy="286" r="13" fill="#fff"/><circle cx="302" cy="286" r="13" fill="#fff"/>' + \
  '<ellipse cx="256" cy="344" rx="18" ry="12" fill="#1b1b1f"/>' + smile(y=372, w=30, c="#1b1b1f", sw=8)

AV["pingui"] = bg("#29a6e6") + \
  '<ellipse cx="256" cy="298" rx="150" ry="166" fill="#20232b"/>' + \
  '<ellipse cx="256" cy="330" rx="98" ry="124" fill="#fafafa"/>' + \
  '<circle cx="210" cy="252" r="20" fill="#fff"/><circle cx="302" cy="252" r="20" fill="#fff"/>' + \
  '<circle cx="210" cy="254" r="10" fill="#1b1b1f"/><circle cx="302" cy="254" r="10" fill="#1b1b1f"/>' + \
  '<path d="M230 286 L256 320 L282 286 Z" fill="#ff9800"/>'

AV["unicornio"] = bg("#ff8fcf") + \
  '<circle cx="256" cy="304" r="130" fill="#fdfdff"/>' + \
  '<path d="M256 182 L232 70 L256 182 L280 70 Z" fill="#ffd23f"/><path d="M244 182 L238 84 L256 182 Z" fill="#ffe082"/>' + \
  '<path d="M160 200 Q138 128 192 108 Q186 178 212 220 Z" fill="#b388ff"/>' + \
  '<path d="M352 200 Q374 128 320 108 Q326 178 300 220 Z" fill="#7ec8ff"/>' + \
  '<circle cx="216" cy="298" r="12" fill="#20202a"/><circle cx="296" cy="298" r="12" fill="#20202a"/>' + \
  '<ellipse cx="256" cy="352" rx="16" ry="11" fill="#ff80ab"/>' + cheeks(y=338, dx=86) + smile(y=360, w=26, sw=8)

AV["buho"] = bg("#7a5a4a") + \
  '<path d="M150 170 L132 100 L206 148 Z M362 170 L380 100 L306 148 Z" fill="#5a3d34"/>' + \
  '<path d="M138 290 Q138 150 256 142 Q374 150 374 290 Q374 374 256 398 Q138 374 138 290 Z" fill="#8d6e63"/>' + \
  '<circle cx="210" cy="276" r="54" fill="#fdf6e3"/><circle cx="302" cy="276" r="54" fill="#fdf6e3"/>' + \
  '<circle cx="210" cy="278" r="26" fill="#20202a"/><circle cx="302" cy="278" r="26" fill="#20202a"/>' + \
  '<circle cx="219" cy="269" r="8" fill="#fff"/><circle cx="311" cy="269" r="8" fill="#fff"/>' + \
  '<path d="M256 300 L234 328 L256 338 L278 328 Z" fill="#ff9800"/>'

AV["osito"] = bg("#b4793f") + \
  '<circle cx="172" cy="188" r="52" fill="#8a5a2e"/><circle cx="340" cy="188" r="52" fill="#8a5a2e"/>' + \
  '<circle cx="172" cy="188" r="28" fill="#c89b6e"/><circle cx="340" cy="188" r="28" fill="#c89b6e"/>' + \
  '<circle cx="256" cy="302" r="140" fill="#b07c45"/>' + \
  '<ellipse cx="256" cy="344" rx="70" ry="54" fill="#e8cfa6"/>' + \
  eyes(y=286, dx=50, r=14) + \
  '<ellipse cx="256" cy="330" rx="20" ry="14" fill="#2a1a10"/>' + smile(y=356, w=28, c="#2a1a10", sw=8)

AV["conejito"] = bg("#8ec5e8") + \
  '<path d="M214 200 Q194 56 228 50 Q258 66 248 204 Z" fill="#fafafa"/><path d="M298 200 Q318 56 284 50 Q254 66 264 204 Z" fill="#fafafa"/>' + \
  '<path d="M220 186 Q210 92 230 84 Q244 96 240 182 Z" fill="#ffc0cb"/><path d="M292 186 Q302 92 282 84 Q268 96 272 182 Z" fill="#ffc0cb"/>' + \
  '<circle cx="256" cy="310" r="128" fill="#fafafa"/>' + \
  eyes(y=300, dx=48, r=14) + \
  '<path d="M256 330 l-12 10 h24 Z" fill="#ff8fa3"/>' + smile(y=352, w=26, sw=8) + \
  '<path d="M196 342 L152 334 M196 356 L152 360 M316 342 L360 334 M316 356 L360 360" stroke="#cfd8df" stroke-width="4"/>'

AV["dino"] = bg("#2f9e44") + \
  '<path d="M138 304 Q138 150 256 142 Q374 150 374 304 Q374 380 320 414 L192 414 Q138 380 138 304 Z" fill="#66bb6a"/>' + \
  '<path d="M256 140 l-16 -38 l-16 34 l-18 -34 l-12 38 Z" fill="#2e7d32"/>' + \
  '<ellipse cx="256" cy="350" rx="76" ry="48" fill="#b9f6ca"/>' + \
  '<circle cx="210" cy="272" r="30" fill="#fff"/><circle cx="302" cy="272" r="30" fill="#fff"/>' + \
  '<circle cx="210" cy="274" r="14" fill="#20202a"/><circle cx="302" cy="274" r="14" fill="#20202a"/>' + \
  smile(y=352, w=36, c="#2e7d32") + cheeks(y=330, dx=92, c="#ff8a80")

AV["estrellita"] = bg("#3b2c7a") + \
  '<path d="M256 84 L306 222 L452 222 L334 308 L378 448 L256 362 L134 448 L178 308 L60 222 L206 222 Z" fill="#ffd23f"/>' + \
  eyes(y=258, dx=36, r=14) + smile(y=300, w=34) + cheeks(y=292, dx=72, c="#ff8a80", op=0.5)

# ============ SUPERHÉROES ============
AV["heroina"] = bg("#ff5a3d") + \
  '<path d="M138 300 Q128 150 256 140 Q384 150 374 300 Q390 360 366 404 L372 300 Q322 216 256 226 Q190 216 140 300 L146 404 Q122 360 138 300 Z" fill="#2b1a14"/>' + \
  '<circle cx="256" cy="300" r="118" fill="#d79a6e"/>' + \
  '<path d="M138 276 Q150 196 256 190 Q362 196 374 276 Q372 298 348 306 L164 306 Q140 298 138 276 Z" fill="#2c3e9e"/>' + \
  '<path d="M184 280 Q214 262 244 282 L210 300 Z" fill="#fff"/><path d="M328 280 Q298 262 268 282 L302 300 Z" fill="#fff"/>' + \
  smile(y=352, w=38)

AV["heroe"] = bg("#1e78e5") + \
  '<circle cx="256" cy="304" r="126" fill="#e0a878"/>' + \
  '<path d="M138 280 Q150 196 256 190 Q362 196 374 280 Q372 304 346 312 L166 312 Q140 304 138 280 Z" fill="#1550b0"/>' + \
  '<path d="M184 284 Q216 266 246 286 L212 304 Z" fill="#fff"/><path d="M328 284 Q296 266 266 286 L300 304 Z" fill="#fff"/>' + \
  smile(y=356, w=38, c="#7a4a2e") + \
  '<path d="M248 392 l-20 48 l22 -8 l-12 44 l38 -64 l-22 8 l14 -40 Z" fill="#ffd23f"/>'

AV["villano"] = bg("#37474f") + \
  '<circle cx="256" cy="304" r="124" fill="#cbb89a"/>' + \
  '<path d="M138 150 Q108 118 138 92 Q160 128 196 150 Z M374 150 Q404 118 374 92 Q352 128 316 150 Z" fill="#1b1b22"/>' + \
  '<path d="M138 276 Q150 192 256 186 Q362 192 374 276 Q372 302 346 312 L166 312 Q140 302 138 276 Z" fill="#1b1b22"/>' + \
  '<path d="M184 272 L244 292 L206 308 Z" fill="#8e24aa"/><path d="M328 272 L268 292 L306 308 Z" fill="#8e24aa"/>' + \
  '<path d="M214 356 Q256 340 298 356" stroke="#5a3a24" stroke-width="11" fill="none" stroke-linecap="round"/>'

# ============ Render e instalación en las dos plataformas ============
ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
ANDROID = os.path.join(ROOT, "app/src/main/res/drawable-nodpi")
DESKTOP = os.path.join(ROOT, "desktop/src/main/resources/avatars")
out = "/tmp/av/png"; os.makedirs(out, exist_ok=True)
os.makedirs(ANDROID, exist_ok=True); os.makedirs(DESKTOP, exist_ok=True)
for k, body in AV.items():
    svg = wrap(body)
    open(f"/tmp/av/{k}.svg", "w").write(svg)
    subprocess.run(["rsvg-convert", "-w", "256", "-h", "256", f"/tmp/av/{k}.svg", "-o", f"{out}/{k}.png"], check=True)
    shutil.copyfile(f"{out}/{k}.png", os.path.join(ANDROID, f"av_{k}.png"))
    shutil.copyfile(f"{out}/{k}.png", os.path.join(DESKTOP, f"{k}.png"))
print(len(AV), "avatares (estilo plano) -> Android + Desktop")
