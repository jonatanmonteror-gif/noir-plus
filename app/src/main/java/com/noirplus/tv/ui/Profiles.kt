package com.noirplus.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.noirplus.tv.data.Prefs
import com.noirplus.tv.data.Repo
import kotlinx.coroutines.delay

/** Se pregunta «¿Quién está viendo?» una vez por cada vez que se abre la app (si hay más de un perfil). */
object ProfileGate {
    var asked = false
    /** Abrir la pantalla a pantalla completa desde Ajustes. */
    val open = androidx.compose.runtime.mutableStateOf(false)
}

/** Colores de los avatares (por número de perfil). */
private val AVATAR = listOf(
    Color(0xFF3A6EA5), Color(0xFFB5523B), Color(0xFF5E8C4A), Color(0xFF8A5BA8), Color(0xFFC08A2E), Color(0xFF3F8F8A),
)

fun avatarColor(id: Int): Color = AVATAR[id.mod(AVATAR.size)]

/**
 * Cambia de perfil. Para salir de un perfil infantil a otro de adultos hace falta el PIN (si hay PIN).
 * Devuelve false si hace falta pedir el PIN antes.
 */
fun needsPinToSwitch(target: Prefs.Profile): Boolean {
    val p = Repo.prefs
    return p.isKids && !target.kids && p.pin.isNotEmpty()
}

fun switchProfile(id: Int) {
    val p = Repo.prefs
    if (p.profileId == id) return
    p.profileId = id
    Memo.clear()
    // Cada perfil tiene su propia lista: se reconstruye la fuente con la de este usuario
    Repo.rebuild()
}

/** Imágenes de perfil (originales de Noir+, en tools/avatars). */
val AVATARS: List<Pair<String, Int>> = listOf(
    "astronauta" to com.noirplus.tv.R.drawable.av_astronauta, "mago" to com.noirplus.tv.R.drawable.av_mago,
    "detective" to com.noirplus.tv.R.drawable.av_detective, "pirata" to com.noirplus.tv.R.drawable.av_pirata,
    "robot" to com.noirplus.tv.R.drawable.av_robot, "vampiro" to com.noirplus.tv.R.drawable.av_vampiro,
    "ninja" to com.noirplus.tv.R.drawable.av_ninja, "caballero" to com.noirplus.tv.R.drawable.av_caballero,
    "heroina" to com.noirplus.tv.R.drawable.av_heroina, "zombi" to com.noirplus.tv.R.drawable.av_zombi,
    "alien" to com.noirplus.tv.R.drawable.av_alien, "vaquero" to com.noirplus.tv.R.drawable.av_vaquero,
    "guerrera" to com.noirplus.tv.R.drawable.av_guerrera, "dragon" to com.noirplus.tv.R.drawable.av_dragon,
    "gato" to com.noirplus.tv.R.drawable.av_gato, "zorro" to com.noirplus.tv.R.drawable.av_zorro,
    // Infantil
    "osito" to com.noirplus.tv.R.drawable.av_osito, "conejito" to com.noirplus.tv.R.drawable.av_conejito,
    "dino" to com.noirplus.tv.R.drawable.av_dino, "estrellita" to com.noirplus.tv.R.drawable.av_estrellita,
    // Terror
    "fantasma" to com.noirplus.tv.R.drawable.av_fantasma, "calavera" to com.noirplus.tv.R.drawable.av_calavera,
    "bruja" to com.noirplus.tv.R.drawable.av_bruja, "monstruo" to com.noirplus.tv.R.drawable.av_monstruo,
    "momia" to com.noirplus.tv.R.drawable.av_momia,
    // Animación
    "panda" to com.noirplus.tv.R.drawable.av_panda, "pingui" to com.noirplus.tv.R.drawable.av_pingui,
    "unicornio" to com.noirplus.tv.R.drawable.av_unicornio, "buho" to com.noirplus.tv.R.drawable.av_buho,
    // Superhéroes
    "heroe" to com.noirplus.tv.R.drawable.av_heroe, "villano" to com.noirplus.tv.R.drawable.av_villano,
)

/** Cuadro del avatar: imagen elegida o la inicial sobre un degradado. */
@Composable
fun AvatarTile(avatar: String, letter: String, colorId: Int, size: Int, modifier: Modifier = Modifier) {
    val c = avatarColor(colorId)
    val res = AVATARS.firstOrNull { it.first == avatar }?.second
    Box(
        modifier.size(size.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape((size * 0.22f).dp))
            .background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(lerpColor(c, Color.White, 0.18f), lerpColor(c, Color.Black, 0.35f)))),
        contentAlignment = Alignment.Center,
    ) {
        if (res != null) androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(res), null,
            contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.fillMaxSize())
        else Text(letter.trim().take(1).uppercase().ifEmpty { "?" }, color = Color.White, fontSize = (size * 0.40f).sp,
            fontFamily = InterDisplay, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun ProfileAvatar(p: Prefs.Profile, size: Int, focused: Boolean = false, current: Boolean = false) {
    // El marco va por fuera, separado y con las esquinas siguiendo a las del avatar
    val gap = 5
    val inner = size - gap * 2
    val ring = androidx.compose.foundation.shape.RoundedCornerShape((inner * 0.22f + gap).dp)
    Box(contentAlignment = Alignment.BottomCenter) {
        Box(
            Modifier.size(size.dp).then(when {
                focused -> Modifier.border(3.dp, Color.White, ring)
                current -> Modifier.border(1.5.dp, Color.White.copy(alpha = 0.4f), ring)
                else -> Modifier
            }),
            contentAlignment = Alignment.Center,
        ) { AvatarTile(p.avatar, p.name, p.id, inner) }
        if (p.kids) Text(
            "NIÑOS", color = Color.Black, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp,
            modifier = Modifier.padding(bottom = 1.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(50))
                .background(Color.White).padding(horizontal = 7.dp, vertical = 2.dp),
        )
    }
}

private fun lerpColor(a: Color, b: Color, t: Float) = androidx.compose.ui.graphics.lerp(a, b, t)

/** Pantalla «¿Quién está viendo?» (a pantalla completa). */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun WhoIsWatching(onDone: () -> Unit) {
    val prefs = Repo.prefs
    val d = LocalDims.current
    val list = remember(prefs.changes.intValue) { prefs.profiles() }
    var pinFor by remember { mutableStateOf<Prefs.Profile?>(null) }
    val firstFr = remember { FocusRequester() }
    // Al abrirse la ventana, el sistema enfoca la PRIMERA tarjeta; recién después movemos el foco al perfil
    // actual, y eso hacía que el círculo blanco pasara medio segundo por el primer perfil antes de ir al
    // correcto. Solución: el contenido está invisible hasta que el foco ya está en el perfil actual, y solo
    // entonces entra en fundido. Así el círculo aparece directamente en el perfil correcto.
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(120)
        runCatching { firstFr.requestFocus() }
        delay(30)
        shown = true
    }
    val enter by animateFloatAsState(if (shown) 1f else 0f, tween(200), label = "qv-enter")
    fun pick(p: Prefs.Profile) {
        if (needsPinToSwitch(p)) pinFor = p else { switchProfile(p.id); onDone() }
    }
    val size = if (d.compact) 94 else 114
    // Ventana propia: así el mando de la tele no se escapa a lo de detrás
    androidx.compose.ui.window.Dialog(
        onDismissRequest = { if (pinFor != null) pinFor = null else onDone() },
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
    Box(
        Modifier.fillMaxSize().background(Col.Bg)
            .background(androidx.compose.ui.graphics.Brush.radialGradient(
                listOf(avatarColor(prefs.profileId).copy(alpha = 0.22f), Color.Transparent),
                radius = if (d.compact) 1400f else 2200f,
            ))
            .pointerInput(Unit) { detectTapGestures { } },
    ) {
        Box(Modifier.align(Alignment.TopCenter).padding(top = if (d.compact) 56.dp else 40.dp)) { Logo(28) }
        Column(Modifier.align(Alignment.Center).graphicsLayer { alpha = enter }.padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("¿Quién está viendo?", color = Col.Text, fontFamily = InterDisplay, fontSize = if (d.compact) 22.sp else 24.sp,
                fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(if (d.compact) 26.dp else 32.dp))
            androidx.compose.foundation.layout.FlowRow(
                horizontalArrangement = Arrangement.spacedBy(if (d.compact) 18.dp else 28.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(20.dp),
                maxItemsInEachRow = if (d.compact) 2 else 6,
            ) {
                list.forEachIndexed { i, p ->
                    val current = p.id == prefs.profileId
                    Focusable(
                        Modifier.width((size + 16).dp), shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp), focusScale = 1f,
                        focusRequester = if (current || (i == 0 && list.none { it.id == prefs.profileId })) firstFr else null,
                        onClick = { pick(p) },
                    ) { focused ->
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                            ProfileAvatar(p, size, focused = focused && d.tv, current = current)
                            Spacer(Modifier.height(10.dp))
                            Text(p.name, color = if (focused || current) Color.White else Col.Text.copy(alpha = 0.75f), fontSize = 14.sp,
                                fontWeight = if (focused || current) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1,
                                overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                            val hasList = remember(p.id, prefs.changes.intValue) { prefs.withProfile(p.id) { prefs.hasAccount() } }
                            if (!hasList) Text("Añadir lista", color = Color(0xFFE8B04F), fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
                        }
                    }
                }
            }
        }
        Text("Los perfiles van con la lista de este aparato · se crean y editan en Ajustes → Perfiles", color = Col.Sub, fontSize = 11.sp, textAlign = TextAlign.Center,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = if (d.compact) 34.dp else 26.dp, start = 24.dp, end = 24.dp))
    }
    pinFor?.let { target ->
        PinDialog("PIN para salir del perfil infantil", onCancel = { pinFor = null }) { pin ->
            if (pin == prefs.pin) { pinFor = null; switchProfile(target.id); onDone(); null } else "PIN incorrecto"
        }
    }
    }
}
