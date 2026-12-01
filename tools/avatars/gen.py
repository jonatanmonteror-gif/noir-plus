# Avatares originales de Noir+ (personajes de género: no copian ningún personaje real ni de ninguna obra)
import os, subprocess
S = 512
def wrap(bg1, bg2, body, glow="#ffffff"):
    return f'''<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {S} {S}" width="{S}" height="{S}">
<defs>
 <linearGradient id="bg" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="{bg1}"/><stop offset="1" stop-color="{bg2}"/></linearGradient>
 <radialGradient id="gl" cx="0.5" cy="0.35" r="0.6"><stop offset="0" stop-color="{glow}" stop-opacity="0.28"/><stop offset="1" stop-color="{glow}" stop-opacity="0"/></radialGradient>
 <linearGradient id="sh" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#000" stop-opacity="0"/><stop offset="1" stop-color="#000" stop-opacity="0.35"/></linearGradient>
</defs>
<rect width="{S}" height="{S}" fill="url(#bg)"/>
<rect width="{S}" height="{S}" fill="url(#gl)"/>
{body}
<rect width="{S}" height="{S}" fill="url(#sh)"/>
</svg>'''

def face(skin, eyes="#1b1b1f", mouth="smile", cheek=True, y=250, r=96):
    m = {
      "smile": f'<path d="M{256-30} {y+38} Q256 {y+64} {256+30} {y+38}" stroke="#2a1a14" stroke-width="9" fill="none" stroke-linecap="round"/>',
      "flat": f'<path d="M{256-24} {y+44} L{256+24} {y+44}" stroke="#2a1a14" stroke-width="9" stroke-linecap="round"/>',
      "grin": f'<path d="M{256-34} {y+34} Q256 {y+76} {256+34} {y+34} Z" fill="#2a1a14"/><path d="M{256-22} {y+38} L{256+22} {y+38}" stroke="#fff" stroke-width="8"/>',
      "fang": f'<path d="M{256-30} {y+38} Q256 {y+60} {256+30} {y+38}" stroke="#2a1a14" stroke-width="8" fill="none" stroke-linecap="round"/><path d="M{256-16} {y+46} l6 16 l6 -14 Z M{256+4} {y+46} l6 14 l6 -16 Z" fill="#fff"/>',
      "none": "",
    }[mouth]
    ck = f'<circle cx="{256-52}" cy="{y+28}" r="14" fill="#ff7a7a" opacity="0.35"/><circle cx="{256+52}" cy="{y+28}" r="14" fill="#ff7a7a" opacity="0.35"/>' if cheek else ""
    return f'''<circle cx="256" cy="{y}" r="{r}" fill="{skin}"/>
<circle cx="{256-34}" cy="{y-6}" r="11" fill="{eyes}"/><circle cx="{256+34}" cy="{y-6}" r="11" fill="{eyes}"/>
<circle cx="{256-30}" cy="{y-10}" r="3.5" fill="#fff"/><circle cx="{256+38}" cy="{y-10}" r="3.5" fill="#fff"/>
{ck}{m}'''

def body(color, y=420, w=170):
    return f'<path d="M{256-w} {S} Q{256-w} {y-40} 256 {y-50} Q{256+w} {y-40} {256+w} {S} Z" fill="{color}"/>'

AV = {}
# 1 Astronauta
AV["astronauta"] = wrap("#1d2b64", "#0b1026", body("#e9edf5") + '<circle cx="256" cy="245" r="128" fill="#dfe6f2"/><circle cx="256" cy="245" r="104" fill="#13203f"/>' + face("#f2c9a5", y=250, r=78) +
  '<path d="M180 190 Q256 140 332 190" stroke="#9fd3ff" stroke-width="10" fill="none" opacity="0.5" stroke-linecap="round"/><circle cx="380" cy="120" r="6" fill="#fff"/><circle cx="110" cy="90" r="4" fill="#fff"/><circle cx="420" cy="300" r="3" fill="#fff"/><rect x="226" y="420" width="60" height="30" rx="8" fill="#ff6b4a"/>', "#7fb2ff")
# 2 Mago
AV["mago"] = wrap("#4b1d6b", "#1b0b2e", body("#5b2a86") + face("#f3d1b4", y=275) + '<path d="M150 210 L256 40 L362 210 Z" fill="#6c35a0"/><path d="M130 215 Q256 180 382 215 Q256 240 130 215 Z" fill="#7d43b8"/><path d="M200 330 Q256 420 312 330 Q300 400 256 430 Q212 400 200 330" fill="#e8e2f0"/><circle cx="290" cy="110" r="10" fill="#ffd34d"/><circle cx="240" cy="160" r="7" fill="#ffd34d"/>', "#c38bff")
# 3 Detective
AV["detective"] = wrap("#3a3226", "#141110", body("#7a6248") + '<path d="M200 380 L256 450 L312 380" fill="#efe9df"/>' + face("#e9be98", mouth="flat", y=265) + '<path d="M140 215 Q256 190 372 215 L360 230 Q256 210 152 230 Z" fill="#5a4630"/><path d="M178 214 Q186 120 256 118 Q326 120 334 214 Z" fill="#6b5338"/><rect x="178" y="196" width="156" height="16" fill="#2b2118"/><circle cx="356" cy="330" r="34" fill="none" stroke="#c9a46a" stroke-width="10"/><path d="M380 356 L420 400" stroke="#c9a46a" stroke-width="14" stroke-linecap="round"/>', "#ffd9a0")
# 4 Pirata
AV["pirata"] = wrap("#0f4c5c", "#08222a", body("#b5332e") + face("#d9a77f", mouth="grin", y=265) + '<path d="M150 220 Q256 120 362 220 Z" fill="#1a1a1a"/><path d="M150 220 Q256 200 362 220" stroke="#d4af37" stroke-width="8" fill="none"/><circle cx="256" cy="180" r="14" fill="#fff"/><path d="M200 248 L240 270 M190 240 L330 230" stroke="#111" stroke-width="7"/><ellipse cx="222" cy="260" rx="22" ry="18" fill="#111"/>', "#4fd1c5")
# 5 Robot
AV["robot"] = wrap("#24424f", "#0c1a20", body("#8aa1ad") + '<rect x="166" y="160" width="180" height="170" rx="40" fill="#c7d3da"/><rect x="190" y="200" width="132" height="70" rx="24" fill="#16242b"/><circle cx="226" cy="235" r="14" fill="#55e6ff"/><circle cx="286" cy="235" r="14" fill="#55e6ff"/><rect x="226" y="290" width="60" height="10" rx="5" fill="#16242b"/><path d="M256 160 L256 110" stroke="#c7d3da" stroke-width="10"/><circle cx="256" cy="104" r="14" fill="#ff5a5a"/><rect x="146" y="220" width="20" height="50" rx="8" fill="#9fb0b9"/><rect x="346" y="220" width="20" height="50" rx="8" fill="#9fb0b9"/>', "#55e6ff")
# 6 Vampiro
AV["vampiro"] = wrap("#4a0d17", "#14040a", '<path d="M86 512 L130 330 L256 400 L382 330 L426 512 Z" fill="#1b0f14"/><path d="M130 330 L256 420 L382 330 L360 300 L256 370 L152 300 Z" fill="#8b1424"/>' + face("#e6e1e8", mouth="fang", cheek=False, y=255) + '<path d="M160 230 Q170 150 256 140 Q342 150 352 230 Q320 180 256 205 Q192 180 160 230 Z" fill="#141014"/>', "#ff4d6d")
# 7 Ninja
AV["ninja"] = wrap("#1e1e24", "#09090c", body("#22222a") + '<circle cx="256" cy="255" r="100" fill="#26262f"/><rect x="170" y="220" width="172" height="56" rx="26" fill="#f0c6a0"/><path d="M200 248 Q222 236 244 248" stroke="#1b1b1f" stroke-width="10" fill="none" stroke-linecap="round"/><path d="M268 248 Q290 236 312 248" stroke="#1b1b1f" stroke-width="10" fill="none" stroke-linecap="round"/><path d="M156 230 L350 214 L350 236 L156 252 Z" fill="#d7263d"/><path d="M350 220 L420 200 L410 240 Z" fill="#d7263d"/>', "#ff5470")
# 8 Caballero
AV["caballero"] = wrap("#2d3a4a", "#10161e", body("#8d99a6") + '<path d="M156 280 Q156 140 256 136 Q356 140 356 280 L356 330 Q256 360 156 330 Z" fill="#b7c1cc"/><rect x="186" y="232" width="140" height="18" rx="6" fill="#1b2430"/><path d="M256 136 L256 340" stroke="#97a3af" stroke-width="8"/><path d="M256 136 Q300 80 360 70 Q320 110 300 140" fill="#c0392b"/>', "#b7d4ff")
# 9 Heroína enmascarada (genérica)
AV["heroina"] = wrap("#ff6a3d", "#7a1238", body("#2c3e9e") + '<path d="M190 420 L256 470 L322 420" fill="#ffd34d"/>' + face("#c98b62", y=255) + '<path d="M164 240 Q170 150 256 146 Q342 150 348 240 Q352 300 330 340 L340 250 Q300 190 256 200 Q212 190 172 250 L182 340 Q160 300 164 240 Z" fill="#2b1a14"/><path d="M184 240 Q256 210 328 240 L320 262 Q290 250 256 262 Q222 250 192 262 Z" fill="#2c3e9e"/>', "#ffd34d")
# 10 Zombi
AV["zombi"] = wrap("#3d5a2a", "#141f0d", body("#5d4b3a") + face("#9cbf7a", mouth="flat", cheek=False, y=260) + '<path d="M180 200 L200 170 L220 196 L246 160 L262 194 L292 166 L306 198 L334 178 L330 210 Q256 180 182 212 Z" fill="#3b2f26"/><path d="M300 290 L330 300 M300 300 L320 280" stroke="#5a2a2a" stroke-width="6" stroke-linecap="round"/>', "#c6ff7a")
# 11 Alien
AV["alien"] = wrap("#0d5c4a", "#03201a", body("#2fa37f") + '<ellipse cx="256" cy="240" rx="110" ry="120" fill="#7ee0b0"/><ellipse cx="210" cy="240" rx="34" ry="46" fill="#0b1a14" transform="rotate(-18 210 240)"/><ellipse cx="302" cy="240" rx="34" ry="46" fill="#0b1a14" transform="rotate(18 302 240)"/><circle cx="200" cy="225" r="8" fill="#fff"/><circle cx="292" cy="225" r="8" fill="#fff"/><path d="M236 320 Q256 332 276 320" stroke="#0b1a14" stroke-width="7" fill="none" stroke-linecap="round"/><path d="M210 130 L190 80 M302 130 L322 80" stroke="#7ee0b0" stroke-width="8"/><circle cx="188" cy="74" r="12" fill="#ffe066"/><circle cx="324" cy="74" r="12" fill="#ffe066"/>', "#7effc8")
# 12 Vaquero
AV["vaquero"] = wrap("#c4702a", "#4a2410", body("#3f6ea8") + '<path d="M210 390 L256 430 L302 390" fill="#c0392b"/>' + face("#e2ae84", y=268) + '<path d="M110 218 Q256 250 402 218 Q380 240 256 248 Q132 240 110 218 Z" fill="#6b3f1f"/><path d="M180 222 Q176 140 216 130 Q256 150 296 130 Q336 140 332 222 Z" fill="#7d4a24"/><rect x="180" y="200" width="152" height="14" fill="#3b2412"/>', "#ffd08a")
# 13 Guerrera
AV["guerrera"] = wrap("#6b2d5c", "#220a1d", body("#7b8794") + face("#f0c9a8", y=262) + '<path d="M150 270 Q140 140 256 130 Q372 140 362 270 Q380 360 340 400 Q350 300 330 230 Q300 180 256 186 Q212 180 182 230 Q162 300 172 400 Q132 360 150 270 Z" fill="#c45a2a"/><path d="M180 196 Q256 160 332 196 L326 214 Q256 186 186 214 Z" fill="#d4af37"/><circle cx="256" cy="186" r="10" fill="#4fd1c5"/>', "#ff9ad5")
# 14 Dragón
AV["dragon"] = wrap("#7a1f1f", "#1f0606", body("#a83232") + '<path d="M180 180 L150 90 L210 160 Z M332 180 L362 90 L302 160 Z" fill="#f2c14e"/><ellipse cx="256" cy="255" rx="112" ry="104" fill="#d9483b"/><ellipse cx="256" cy="300" rx="64" ry="44" fill="#f08a5d"/><ellipse cx="214" cy="228" rx="18" ry="22" fill="#ffe066"/><ellipse cx="298" cy="228" rx="18" ry="22" fill="#ffe066"/><rect x="209" y="214" width="10" height="28" rx="5" fill="#1b1b1f"/><rect x="293" y="214" width="10" height="28" rx="5" fill="#1b1b1f"/><circle cx="238" cy="296" r="7" fill="#7a1f1f"/><circle cx="274" cy="296" r="7" fill="#7a1f1f"/>', "#ffb347")
# 15 Gato espía
AV["gato"] = wrap("#2b2f45", "#0d0f19", body("#1f2233") + '<path d="M170 200 L180 110 L240 170 Z M342 200 L332 110 L272 170 Z" fill="#f29e4c"/><circle cx="256" cy="255" r="104" fill="#f29e4c"/><path d="M176 236 Q216 212 246 236 L246 256 Q216 270 176 256 Z M266 236 Q296 212 336 236 L336 256 Q296 270 266 256 Z" fill="#111"/><path d="M246 244 L266 244" stroke="#111" stroke-width="6"/><path d="M244 296 L256 306 L268 296" stroke="#3a1d0b" stroke-width="7" fill="none" stroke-linecap="round"/><path d="M160 300 L210 296 M160 316 L210 306 M352 300 L302 296 M352 316 L302 306" stroke="#fff" stroke-width="4" opacity="0.8"/>', "#ffc27a")
# 16 Zorro aventurero
AV["zorro"] = wrap("#2e6b3f", "#0b2414", body("#6b4a2b") + '<path d="M168 220 L170 110 L236 176 Z M344 220 L342 110 L276 176 Z" fill="#e8742f"/><path d="M152 240 Q256 150 360 240 Q340 330 256 350 Q172 330 152 240 Z" fill="#e8742f"/><path d="M200 290 Q256 270 312 290 Q300 350 256 352 Q212 350 200 290 Z" fill="#fbe9d7"/><circle cx="218" cy="248" r="11" fill="#1b1b1f"/><circle cx="294" cy="248" r="11" fill="#1b1b1f"/><ellipse cx="256" cy="300" rx="13" ry="10" fill="#1b1b1f"/><path d="M150 236 Q256 196 362 236 L362 252 Q256 214 150 252 Z" fill="#c0392b"/>', "#ffcf87")

# ===== Nuevos avatares por género (originales, no copian a nadie) =====

# --- Infantil ---
AV["osito"] = wrap("#b4793f", "#4e2f14", body("#8a5a2e") +
  '<circle cx="180" cy="180" r="46" fill="#8a5a2e"/><circle cx="332" cy="180" r="46" fill="#8a5a2e"/><circle cx="180" cy="180" r="24" fill="#c89b6e"/><circle cx="332" cy="180" r="24" fill="#c89b6e"/>' +
  '<circle cx="256" cy="260" r="110" fill="#b07c45"/><ellipse cx="256" cy="300" rx="60" ry="46" fill="#e8cfa6"/>' +
  '<circle cx="216" cy="238" r="12" fill="#2a1a10"/><circle cx="296" cy="238" r="12" fill="#2a1a10"/>' +
  '<ellipse cx="256" cy="286" rx="18" ry="13" fill="#2a1a10"/><path d="M256 299 Q238 322 220 312 M256 299 Q274 322 292 312" stroke="#2a1a10" stroke-width="7" fill="none" stroke-linecap="round"/>', "#ffd9a0")

AV["conejito"] = wrap("#8ec5e8", "#2f5f86", body("#f2f2f5") +
  '<path d="M214 180 Q196 60 226 56 Q256 70 246 184 Z" fill="#f2f2f5"/><path d="M298 180 Q316 60 286 56 Q256 70 266 184 Z" fill="#f2f2f5"/><path d="M220 170 Q210 90 228 84 Q240 96 238 172 Z" fill="#ffc0cb"/><path d="M292 170 Q302 90 284 84 Q272 96 274 172 Z" fill="#ffc0cb"/>' +
  '<circle cx="256" cy="268" r="104" fill="#fafafa"/><circle cx="218" cy="252" r="12" fill="#2a1a1a"/><circle cx="294" cy="252" r="12" fill="#2a1a1a"/>' +
  '<path d="M256 288 l-12 10 h24 Z" fill="#ff8fa3"/><path d="M256 300 Q238 318 224 308 M256 300 Q274 318 288 308" stroke="#2a1a1a" stroke-width="6" fill="none" stroke-linecap="round"/><path d="M190 300 L150 292 M190 312 L150 316 M322 300 L362 292 M322 312 L362 316" stroke="#cfd8df" stroke-width="4"/>', "#ffffff")

AV["dino"] = wrap("#43a047", "#14401a", body("#4caf50") +
  '<path d="M150 300 Q150 150 256 142 Q362 150 362 300 Q362 360 320 392 L192 392 Q150 360 150 300 Z" fill="#66bb6a"/>' +
  '<path d="M256 140 l-14 -34 l-14 30 l-16 -30 l-10 34 Z" fill="#2e7d32"/>' +
  '<ellipse cx="256" cy="320" rx="70" ry="44" fill="#b9f6ca"/>' +
  '<circle cx="214" cy="236" r="26" fill="#fff"/><circle cx="298" cy="236" r="26" fill="#fff"/><circle cx="214" cy="238" r="12" fill="#1b1b1f"/><circle cx="298" cy="238" r="12" fill="#1b1b1f"/>' +
  '<path d="M224 318 Q256 338 288 318" stroke="#2e7d32" stroke-width="7" fill="none" stroke-linecap="round"/><circle cx="208" cy="300" r="12" fill="#ff8a80" opacity="0.5"/><circle cx="304" cy="300" r="12" fill="#ff8a80" opacity="0.5"/>', "#b9f6ca")

AV["estrellita"] = wrap("#3b2c7a", "#120c2e",
  '<path d="M256 96 L300 214 L426 214 L324 290 L362 410 L256 336 L150 410 L188 290 L86 214 L212 214 Z" fill="#ffd23f"/>' +
  '<circle cx="224" cy="250" r="13" fill="#2a1a10"/><circle cx="288" cy="250" r="13" fill="#2a1a10"/>' +
  '<path d="M224 284 Q256 310 288 284" stroke="#2a1a10" stroke-width="8" fill="none" stroke-linecap="round"/>' +
  '<circle cx="200" cy="276" r="13" fill="#ff8a80" opacity="0.55"/><circle cx="312" cy="276" r="13" fill="#ff8a80" opacity="0.55"/>', "#fff1a8")

# --- Terror ---
AV["fantasma"] = wrap("#2a2550", "#0a0820",
  '<path d="M140 470 L140 250 Q140 120 256 120 Q372 120 372 250 L372 470 L332 430 L292 470 L256 430 L220 470 L180 430 Z" fill="#f4f4fa"/>' +
  '<ellipse cx="214" cy="236" rx="22" ry="30" fill="#1b1b2a"/><ellipse cx="298" cy="236" rx="22" ry="30" fill="#1b1b2a"/>' +
  '<ellipse cx="256" cy="300" rx="20" ry="26" fill="#1b1b2a"/>', "#cfc8ff")

AV["calavera"] = wrap("#3a3f46", "#0e1114",
  '<path d="M150 250 Q150 120 256 120 Q362 120 362 250 Q362 320 320 350 L320 392 L300 392 L300 360 L280 360 L280 392 L232 392 L232 360 L212 360 L212 392 L192 392 L192 350 Q150 320 150 250 Z" fill="#eef0f2"/>' +
  '<ellipse cx="212" cy="244" rx="34" ry="40" fill="#15181c"/><ellipse cx="300" cy="244" rx="34" ry="40" fill="#15181c"/>' +
  '<path d="M256 276 l-18 44 l18 10 l18 -10 Z" fill="#15181c"/>' +
  '<path d="M214 352 L214 392 M240 356 L240 392 M272 356 L272 392 M298 352 L298 392" stroke="#15181c" stroke-width="7"/>', "#dfe6ff")

AV["bruja"] = wrap("#4a1d6b", "#160826", body("#2a1540") +
  '<path d="M120 210 L256 20 L392 210 Z" fill="#1c1030"/><path d="M96 212 Q256 176 416 212 Q256 240 96 212 Z" fill="#241640"/><circle cx="300" cy="120" r="12" fill="#ffd23f"/>' +
  face("#9ccc7a", mouth="grin", cheek=False, y=272, r=90) +
  '<path d="M300 300 q22 6 20 26" stroke="#5a7a3a" stroke-width="5" fill="none"/>', "#c38bff")

AV["monstruo"] = wrap("#6a1b9a", "#1a0628", body("#8e24aa") +
  '<path d="M156 300 Q140 150 256 140 Q372 150 356 300 Q372 360 330 392 L182 392 Q140 360 156 300 Z" fill="#ab47bc"/>' +
  '<circle cx="256" cy="250" r="56" fill="#fff"/><circle cx="256" cy="256" r="28" fill="#1b1b1f"/><circle cx="246" cy="246" r="8" fill="#fff"/>' +
  '<path d="M206 322 L226 322 L236 338 L246 322 L266 322 L276 338 L286 322 L306 322" stroke="#3a0d4a" stroke-width="8" fill="none" stroke-linejoin="round"/>' +
  '<path d="M200 150 l-16 -40 M312 150 l16 -40" stroke="#ab47bc" stroke-width="12" stroke-linecap="round"/><circle cx="182" cy="104" r="12" fill="#e1bee7"/><circle cx="330" cy="104" r="12" fill="#e1bee7"/>', "#e1aaff")

AV["momia"] = wrap("#6d5a3a", "#231a0e", body("#d8cdb0") +
  '<circle cx="256" cy="252" r="112" fill="#e8dec6"/>' +
  '<g stroke="#b7a884" stroke-width="7" fill="none" opacity="0.9"><path d="M150 206 Q256 190 362 210"/><path d="M148 244 Q256 232 364 250"/><path d="M152 286 Q256 300 360 288"/><path d="M160 322 Q256 338 352 320"/><path d="M150 168 Q256 158 360 172"/></g>' +
  '<rect x="196" y="236" width="52" height="26" rx="8" fill="#15140f"/><rect x="266" y="236" width="52" height="26" rx="8" fill="#15140f"/><circle cx="222" cy="249" r="9" fill="#9fe0c0"/><circle cx="292" cy="249" r="9" fill="#9fe0c0"/>', "#d8e8c0")

# --- Animación ---
AV["panda"] = wrap("#9fb1bd", "#2b343a", body("#2b2b2f") +
  '<circle cx="178" cy="176" r="48" fill="#1b1b1f"/><circle cx="334" cy="176" r="48" fill="#1b1b1f"/>' +
  '<circle cx="256" cy="262" r="112" fill="#fafafa"/>' +
  '<ellipse cx="212" cy="252" rx="34" ry="42" fill="#1b1b1f" transform="rotate(-12 212 252)"/><ellipse cx="300" cy="252" rx="34" ry="42" fill="#1b1b1f" transform="rotate(12 300 252)"/>' +
  '<circle cx="216" cy="250" r="12" fill="#fff"/><circle cx="296" cy="250" r="12" fill="#fff"/>' +
  '<ellipse cx="256" cy="298" rx="16" ry="11" fill="#1b1b1f"/><path d="M256 309 Q240 326 226 318 M256 309 Q272 326 286 318" stroke="#1b1b1f" stroke-width="6" fill="none" stroke-linecap="round"/>', "#eef5f8")

AV["pingui"] = wrap("#29b6f6", "#063a56", body("#1b1b24") +
  '<ellipse cx="256" cy="268" rx="118" ry="130" fill="#20232b"/><ellipse cx="256" cy="300" rx="78" ry="98" fill="#fafafa"/>' +
  '<circle cx="216" cy="232" r="16" fill="#fff"/><circle cx="296" cy="232" r="16" fill="#fff"/><circle cx="216" cy="234" r="8" fill="#1b1b1f"/><circle cx="296" cy="234" r="8" fill="#1b1b1f"/>' +
  '<path d="M238 258 L256 282 L274 258 Z" fill="#ff9800"/>', "#9fe0ff")

AV["unicornio"] = wrap("#ff9ad5", "#5a1b4a", body("#fafafa") +
  '<circle cx="256" cy="262" r="108" fill="#fdfdff"/>' +
  '<path d="M256 150 L238 60 L256 150 L274 60 Z" fill="#ffd23f"/><path d="M246 150 L240 70 L256 150 Z" fill="#ffe082"/>' +
  '<path d="M170 170 Q150 110 196 92 Q190 150 210 186 Z" fill="#b388ff"/><path d="M342 170 Q362 110 316 92 Q322 150 302 186 Z" fill="#ff80ab"/>' +
  '<circle cx="222" cy="252" r="11" fill="#1b1b1f"/><circle cx="290" cy="252" r="11" fill="#1b1b1f"/>' +
  '<ellipse cx="256" cy="300" rx="14" ry="10" fill="#ff80ab"/><path d="M226 300 Q256 320 286 300" stroke="#1b1b1f" stroke-width="6" fill="none" stroke-linecap="round"/><circle cx="200" cy="284" r="11" fill="#ff8a80" opacity="0.5"/><circle cx="312" cy="284" r="11" fill="#ff8a80" opacity="0.5"/>', "#ffd0ec")

AV["buho"] = wrap("#8d6e63", "#2e1f1a", body("#6d4c41") +
  '<path d="M150 280 Q150 150 256 142 Q362 150 362 280 Q362 350 256 372 Q150 350 150 280 Z" fill="#8d6e63"/>' +
  '<path d="M168 168 L150 110 L214 150 Z M344 168 L362 110 L298 150 Z" fill="#6d4c41"/>' +
  '<circle cx="214" cy="244" r="46" fill="#fdf6e3"/><circle cx="298" cy="244" r="46" fill="#fdf6e3"/><circle cx="214" cy="246" r="22" fill="#1b1b1f"/><circle cx="298" cy="246" r="22" fill="#1b1b1f"/><circle cx="222" cy="238" r="7" fill="#fff"/><circle cx="306" cy="238" r="7" fill="#fff"/>' +
  '<path d="M256 268 L238 292 L256 300 L274 292 Z" fill="#ff9800"/>' +
  '<path d="M196 318 Q256 340 316 318" stroke="#5a3d34" stroke-width="6" fill="none"/>', "#ffe9a8")

# --- Superhéroes ---
AV["heroe"] = wrap("#1e88e5", "#0a2a52", body("#1565c0") +
  face("#e0a878", y=256) +
  '<path d="M150 232 Q150 150 256 146 Q362 150 362 232 Q362 258 338 268 L174 268 Q150 258 150 232 Z" fill="#1565c0"/>' +
  '<path d="M194 236 Q226 220 254 240 L222 256 Z" fill="#fff"/><path d="M318 236 Q286 220 258 240 L290 256 Z" fill="#fff"/>' +
  '<path d="M250 392 l-18 44 l20 -6 l-10 40 l34 -58 l-20 6 l12 -36 Z" fill="#ffd23f"/>', "#8fc7ff")

AV["villano"] = wrap("#37474f", "#10171a", body("#263238") +
  face("#cbb89a", mouth="grin", cheek=False, y=256) +
  '<path d="M150 232 Q150 150 256 146 Q362 150 362 232 Q362 262 336 272 L176 272 Q150 262 150 232 Z" fill="#1b1b22"/>' +
  '<path d="M196 230 L250 248 L214 262 Z" fill="#8e24aa"/><path d="M316 230 L262 248 L298 262 Z" fill="#8e24aa"/>' +
  '<path d="M150 150 Q120 120 150 96 Q170 130 200 150 Z M362 150 Q392 120 362 96 Q342 130 312 150 Z" fill="#1b1b22"/>', "#b388ff")

# ===== Render e instalación en las dos plataformas =====
import shutil
ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
ANDROID = os.path.join(ROOT, "app/src/main/res/drawable-nodpi")
DESKTOP = os.path.join(ROOT, "desktop/src/main/resources/avatars")
out = "/tmp/av/png"; os.makedirs(out, exist_ok=True)
os.makedirs(ANDROID, exist_ok=True); os.makedirs(DESKTOP, exist_ok=True)
for k, svg in AV.items():
    open(f"/tmp/av/{k}.svg", "w").write(svg)
    subprocess.run(["rsvg-convert", "-w", "256", "-h", "256", f"/tmp/av/{k}.svg", "-o", f"{out}/{k}.png"], check=True)
    shutil.copyfile(f"{out}/{k}.png", os.path.join(ANDROID, f"av_{k}.png"))
    shutil.copyfile(f"{out}/{k}.png", os.path.join(DESKTOP, f"{k}.png"))
print(len(AV), "avatares -> Android:", ANDROID, "| Desktop:", DESKTOP)
