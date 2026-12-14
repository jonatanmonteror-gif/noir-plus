@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package com.noirplus.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.noirplus.desktop.data.Repo
import com.noirplus.desktop.data.Store

/** «¿Quién está viendo?»: al abrir (si hay más de un perfil) o desde Ajustes. */
object ProfileGate {
    var asked = false
    val open = mutableStateOf(false)
}

private val AVATAR = listOf(
    Color(0xFF3A6EA5), Color(0xFFB5523B), Color(0xFF5E8C4A), Color(0xFF8A5BA8), Color(0xFFC08A2E), Color(0xFF3F8F8A),
)

fun avatarColor(id: Int): Color = AVATAR[id.mod(AVATAR.size)]

fun switchProfile(id: Int) {
    if (Store.profileId == id) return
    Store.profileId = id
    // Cada perfil tiene su propia lista: se reconstruye la fuente con la de este usuario
    Repo.rebuild()
    Repo.dataVersion.intValue++
}

/** Imágenes de perfil (originales de Noir+, en tools/avatars). */
val AVATARS = listOf("astronauta", "mago", "detective", "pirata", "robot", "vampiro", "ninja", "caballero",
    "heroina", "zombi", "alien", "vaquero", "guerrera", "dragon", "gato", "zorro",
    "osito", "conejito", "dino", "estrellita", "fantasma", "calavera", "bruja", "monstruo", "momia",
    "panda", "pingui", "unicornio", "buho", "heroe", "villano")

@Composable
fun AvatarTile(avatar: String, letter: String, colorId: Int, size: Int, modifier: Modifier = Modifier) {
    val c = avatarColor(colorId)
    Box(
        modifier.size(size.dp).clip(RoundedCornerShape((size * 0.22f).dp))
            .background(Brush.linearGradient(listOf(lerp(c, Color.White, 0.18f), lerp(c, Color.Black, 0.35f)))),
        contentAlignment = Alignment.Center,
    ) {
        if (avatar in AVATARS) androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource("avatars/$avatar.png"), null,
            contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.fillMaxSize())
        else Text(letter.trim().take(1).uppercase().ifEmpty { "?" }, color = Color.White, fontSize = (size * 0.40f).sp,
            fontFamily = InterDisplay, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun ProfileAvatar(p: Store.Profile, size: Int, hovered: Boolean = false, current: Boolean = false) {
    // El marco va por fuera, separado y con las esquinas siguiendo a las del avatar
    val gap = 5
    val inner = size - gap * 2
    val ring = RoundedCornerShape((inner * 0.22f + gap).dp)
    Box(contentAlignment = Alignment.BottomCenter) {
        Box(
            Modifier.size(size.dp).then(when {
                hovered -> Modifier.border(3.dp, Color.White, ring)
                current -> Modifier.border(1.5.dp, Color.White.copy(alpha = 0.4f), ring)
                else -> Modifier
            }),
            contentAlignment = Alignment.Center,
        ) { AvatarTile(p.avatar, p.name, p.id, inner) }
        if (p.kids) Text(
            "NIÑOS", color = Color.Black, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp,
            modifier = Modifier.padding(bottom = 1.dp).clip(RoundedCornerShape(50)).background(Color.White)
                .padding(horizontal = 7.dp, vertical = 2.dp),
        )
    }
}

@Composable
fun WhoIsWatching(onDone: () -> Unit) {
    val list = remember(Store.changes.intValue) { Store.profiles() }
    KeyHandler { e ->
        if (e.type == KeyEventType.KeyDown && e.key == Key.Escape) { onDone(); true } else false
    }
    Box(
        Modifier.fillMaxSize().background(Col.Bg)
            .background(Brush.radialGradient(listOf(avatarColor(Store.profileId).copy(alpha = 0.22f), Color.Transparent), radius = 2200f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { },
    ) {
        Box(Modifier.align(Alignment.TopCenter).padding(top = 48.dp)) { Logo(40) }
        Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("¿Quién está viendo?", color = Col.Text, fontFamily = InterDisplay, fontSize = 34.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(48.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(36.dp)) {
                list.forEach { p ->
                    val src = remember { MutableInteractionSource() }
                    val hovered by src.collectIsHoveredAsState()
                    val current = p.id == Store.profileId
                    Column(
                        Modifier.width(150.dp).hoverable(src).clickable(interactionSource = src, indication = null) { switchProfile(p.id); onDone() }
                            .pointerHoverIcon(PointerIcon.Hand),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        ProfileAvatar(p, 136, hovered, current)
                        Spacer(Modifier.height(12.dp))
                        Text(p.name, color = if (hovered || current) Color.White else Col.Text.copy(alpha = 0.75f), fontSize = 16.sp,
                            fontWeight = if (hovered || current) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1,
                            overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                        val hasList = remember(p.id) { Store.withProfile(p.id) { Store.hasAccount } }
                        if (!hasList) Text("Añadir lista", color = Color(0xFFE8B04F), fontSize = 12.sp, modifier = Modifier.padding(top = 3.dp))
                    }
                }
            }
        }
        Text("Cada perfil tiene su propia lista · se crean y editan en Ajustes → Perfiles", color = Col.Sub, fontSize = 13.sp,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 36.dp))
    }
}

/** Ajustes → Perfiles: lista, añadir, renombrar, infantil, usar y borrar. */
@Composable
fun ProfilesSettings() {
    Store.changes.intValue
    var editing by remember { mutableStateOf<Int?>(null) } // id, −1 = nuevo
    var name by remember { mutableStateOf("") }
    var kids by remember { mutableStateOf(false) }
    var avatar by remember { mutableStateOf("") }
    var mc by remember { mutableStateOf(false) }
    var confirmDel by remember { mutableStateOf(false) }
    var listFrom by remember { mutableStateOf(-1) }  // -1 = lista nueva; id de otro perfil = compartir su lista
    fun edit(id: Int) {
        val p = Store.profiles().firstOrNull { it.id == id }
        editing = id; name = if (id == 0 && Store.name.isBlank()) "" else p?.name ?: ""; kids = p?.kids ?: false; avatar = p?.avatar ?: ""; mc = p?.myContent ?: false; confirmDel = false; listFrom = -1
    }
    Text("Cada perfil tiene su propia lista (p. ej. una para ti y otra para tu padre) y su propio «Continuar viendo» y Mi lista. Al abrir la app eliges con cuál entras. El infantil no ve la temática Adultos ni las carpetas +18. Los perfiles se sincronizan con tus otros aparatos; la lista de cada uno se añade en cada aparato.",
        color = Col.Sub, fontSize = 12.sp, lineHeight = 17.sp)
    Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
        Store.profiles().forEach { p ->
            val src = remember(p.id) { MutableInteractionSource() }
            val hovered by src.collectIsHoveredAsState()
            Column(
                Modifier.width(96.dp).hoverable(src).clickable(interactionSource = src, indication = null) { edit(p.id) }.pointerHoverIcon(PointerIcon.Hand),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                ProfileAvatar(p, 76, hovered || editing == p.id, p.id == Store.profileId)
                Text(p.name, color = Col.Text, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                val hasList = remember(p.id, Store.changes.intValue) { Store.withProfile(p.id) { Store.hasAccount } }
                Text(when { p.id == Store.profileId -> "En uso"; !hasList -> "Sin lista"; p.id == 0 -> "Principal"; else -> "" },
                    color = if (!hasList && p.id != Store.profileId) Color(0xFFE8B04F) else Col.Sub, fontSize = 11.sp)
            }
        }
        if (Store.profileId == 0 && Store.profiles().size < 6) {
            Column(
                Modifier.width(96.dp).clickable { edit(-1) }.pointerHoverIcon(PointerIcon.Hand),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(Modifier.size(76.dp).padding(5.dp).clip(RoundedCornerShape(16.dp)).border(1.5.dp, Col.Sub, RoundedCornerShape(16.dp)),
                    contentAlignment = Alignment.Center) { Text("+", color = Col.Sub, fontSize = 30.sp) }
                Text("Añadir", color = Col.Sub, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
            }
        }
    }
    editing?.let { id ->
        val exists = id >= 0
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Col.Surface2).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(if (exists) "Editar perfil" else "Nuevo perfil", color = Col.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Field("Nombre", name) { name = it.take(20) }
            Text("Imagen", color = Col.Sub, fontSize = 12.sp)
            androidx.compose.foundation.layout.FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                (listOf("") + AVATARS).forEach { a ->
                    AvatarTile(a, name.ifBlank { "?" }, if (id > 0) id else 7, 56,
                        Modifier.border(if (a == avatar) 3.dp else 0.dp, if (a == avatar) Color.White else Color.Transparent, RoundedCornerShape(14.dp))
                            .clickable { avatar = a }.pointerHoverIcon(PointerIcon.Hand))
                }
            }
            if (!exists) {
                // Solo perfiles con lista PROPIA (usuario/contraseña reales); no se puede basar en uno que ya comparte otra.
                val bases = remember(Store.changes.intValue) { Store.profiles().filter { p -> p.listFrom == -1 && Store.withProfile(p.id) { Store.hasAccount } } }
                Text("Lista", color = Col.Sub, fontSize = 12.sp)
                Seg(listOf("Lista nueva" to "-1") + bases.map { it.name to it.id.toString() }, { listFrom.toString() }) { listFrom = it.toInt() }
                Text(if (listFrom == -1) "Se añadirá una lista nueva (con el QR)." else "Compartirá la lista del perfil elegido, con su propio «Continuar viendo» y Mi lista.",
                    color = Col.Sub, fontSize = 11.sp)
            }
            if (id != 0) Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Perfil infantil", color = Col.Text, fontSize = 14.sp, modifier = Modifier.weight(1f))
                Seg(listOf("Sí" to "1", "No" to "0"), { if (kids) "1" else "0" }) { kids = it == "1" }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Ve «Mi contenido»", color = Col.Text, fontSize = 14.sp)
                    Text("Si está en Sí, este perfil ve la pestaña con tus vídeos propios.", color = Col.Sub, fontSize = 11.sp)
                }
                Seg(listOf("Sí" to "1", "No" to "0"), { if (mc) "1" else "0" }) { mc = it == "1" }
            }
            if (exists) {
                val hasList = remember(id, Store.changes.intValue) { Store.withProfile(id) { Store.hasAccount } }
                Text(if (hasList) "Lista: configurada en este aparato." else "Este perfil aún no tiene lista en este aparato.",
                    color = if (hasList) Col.Sub else Color(0xFFE8B04F), fontSize = 12.sp)
            }
            if (confirmDel) {
                Text("Se borrarán su lista, su «Continuar viendo» y Mi lista en este aparato. No se puede deshacer.", color = Col.Sub, fontSize = 13.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    NButton("Borrar", primary = true) { Store.deleteProfile(id); Repo.rebuild(); editing = null }
                    NButton("Cancelar") { confirmDel = false }
                }
            } else Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                NButton("Guardar", primary = true) {
                    if (exists) {
                        Store.updateProfile(id, name, kids); Store.setAvatar(id, avatar); Store.setMyContent(id, mc)
                        if (id == Store.profileId) Repo.dataVersion.intValue++
                        editing = null
                    } else {
                        // Perfil nuevo: se crea y se entra en él. Lista nueva -> el PC pide el alta (QR); comparte -> directo.
                        val newId = Store.addProfile(name, kids, avatar, listFrom)
                        Store.setMyContent(newId, mc)
                        editing = null
                        switchProfile(newId)
                    }
                }
                if (exists && id != Store.profileId) {
                    val hasList = remember(id, Store.changes.intValue) { Store.withProfile(id) { Store.hasAccount } }
                    NButton(if (hasList) "Entrar como este perfil" else "Añadir su lista", primary = !hasList) { switchProfile(id); editing = null }
                }
                if (exists && id != 0 && Store.profileId == 0) NButton("Borrar perfil") { confirmDel = true }
                NButton("Cancelar") { editing = null }
            }
        }
    }
    if (Store.profiles().size > 1) NButton("¿Quién está viendo?") { ProfileGate.open.value = true }
}
