package com.noirplus.inicio

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.provider.Settings
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    /** Sube al volver a la pantalla o al pulsar Inicio. */
    private val vuelta = mutableIntStateOf(0)
    private val casa = mutableIntStateOf(0)

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = 0x1706 // sin barras
        setContent {
            // Todo se dibuja sobre un lienzo de 1280 × 720, sea cual sea la resolución del proyector
            BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
                val u = constraints.maxWidth / 1280f
                CompositionLocalProvider(LocalDensity provides Density(u, 1f)) { Inicio(vuelta.intValue, casa.intValue) }
            }
        }
    }

    override fun onResume() { super.onResume(); vuelta.intValue++ }
    override fun onNewIntent(i: Intent) { super.onNewIntent(i); casa.intValue++ }
}

private val Titular = FontFamily(Font(R.font.inter_display_bold))
private val Media = FontFamily(Font(R.font.inter_medium))
private val Semi = FontFamily(Font(R.font.inter_semi_bold))
private val Gris = Color(0xFF9B9BA3)
private val Casi = Color(0xFF1D1D21)
private val ES = Locale("es", "ES")

@Composable
private fun T(s: String, size: Int, color: Color = Color.White, font: FontFamily = Media, modifier: Modifier = Modifier, lines: Int = 1, align: TextAlign = TextAlign.Start, spacing: TextUnit = 0.sp) =
    BasicText(s, modifier, TextStyle(color = color, fontSize = size.sp, lineHeight = (size * 1.28f).sp, fontFamily = font, textAlign = align, letterSpacing = spacing), maxLines = lines, overflow = TextOverflow.Ellipsis)

@Composable
private fun I(v: ImageVector, size: Int, color: Color) = Image(rememberVectorPainter(v), null, Modifier.size(size.dp), colorFilter = ColorFilter.tint(color))

/** Algo que se elige con el mando. Pulsar = al soltar OK; mantener OK = [onLong]. */
@Composable
private fun Pulsable(modifier: Modifier = Modifier, fr: FocusRequester? = null, radio: Int = 20, onFocus: (Boolean) -> Unit = {}, onLong: (() -> Unit)? = null, onClick: () -> Unit, content: @Composable BoxScope.(Boolean) -> Unit) {
    var f by remember { mutableStateOf(false) }
    val estado = remember { intArrayOf(0) } // 0 suelto, 1 pulsado, 2 ya se ha contado como mantenido
    val click by rememberUpdatedState(onClick)
    val largo by rememberUpdatedState(onLong)
    Box(modifier.then(if (fr != null) Modifier.focusRequester(fr) else Modifier).onFocusChanged { f = it.isFocused; if (!f) estado[0] = 0; onFocus(f) }
        .onKeyEvent { e ->
            val k = e.nativeKeyEvent
            if (k.keyCode != KeyEvent.KEYCODE_DPAD_CENTER && k.keyCode != KeyEvent.KEYCODE_ENTER && k.keyCode != KeyEvent.KEYCODE_NUMPAD_ENTER) return@onKeyEvent false
            if (k.action == KeyEvent.ACTION_DOWN) {
                if (k.repeatCount == 0) estado[0] = 1
                else if (estado[0] == 1 && largo != null) { estado[0] = 2; largo?.invoke() }
            } else { val era = estado[0]; estado[0] = 0; if (era == 1) click() }
            true
        }
        .clip(RoundedCornerShape(radio.dp)).focusable()
        .pointerInput(Unit) { detectTapGestures(onLongPress = { largo?.invoke() }) { click() } }) { content(f) }
}

private sealed interface Hoja {
    data object Ajustes : Hoja
    data object Todas : Hoja
    data class Menu(val i: Int) : Hoja
    data class Elegir(val i: Int) : Hoja
    /** Varias pantallas posibles (HDMI, imagen…): se elige una y se recuerda. */
    data class Cual(val que: String, val titulo: String, val l: List<Pantalla>) : Hoja
}

@Composable
private fun Inicio(vuelta: Int, casa: Int) {
    val ctx = LocalContext.current
    var casillas by remember(vuelta) { mutableStateOf(Aparato.casillas(ctx)) }
    var hoja by remember { mutableStateOf<Hoja?>(null) }
    var aviso by remember { mutableStateOf<String?>(null) }
    var sel by remember { mutableIntStateOf(0) }
    val frs = remember { List(12) { FocusRequester() } }
    LaunchedEffect(casa) { hoja = null; if (casa > 0) sel = 0 }
    // Al cerrar un panel, el sistema pone el foco en la primera casilla: hasta devolverlo a la suya no se apunta
    var apunta by remember { mutableStateOf(false) }
    LaunchedEffect(hoja, vuelta, casa) {
        apunta = false
        if (hoja == null) for (n in 0 until 20) { delay(40); if (runCatching { frs[sel.coerceIn(0, casillas.size)].requestFocus() }.isSuccess) break }
        apunta = hoja == null
    }
    LaunchedEffect(aviso) { if (aviso != null) { delay(6000); aviso = null } }
    BackHandler { hoja = when (hoja) { is Hoja.Todas -> Hoja.Ajustes; else -> null } } // en el inicio, Atrás no hace nada

    fun cambiar(l: List<Casilla>) { Aparato.guardar(ctx, l); casillas = Aparato.casillas(ctx) }
    fun interna(que: String, titulo: String, l: () -> List<Pantalla>, falta: String) {
        Aparato.recordada(ctx, que)?.let { if (Aparato.abrir(ctx, it)) return }
        val p = l()
        when {
            p.isEmpty() -> { hoja = null; aviso = falta }
            p.size == 1 && Aparato.abrir(ctx, p[0].ref) -> Aparato.recordar(ctx, que, p[0].ref)
            else -> hoja = Hoja.Cual(que, titulo, p)
        }
    }
    fun abrir(c: Casilla) {
        when {
            c.tipo == "hdmi" -> interna("hdmi", "¿Cuál es la entrada HDMI?", { Aparato.hdmi(ctx) }, "No encuentro la entrada HDMI de este proyector. Ábrela desde Ajustes › Inicio original.")
            c.ref.isEmpty() || !Aparato.abrir(ctx, c.ref) -> aviso = "${c.nombre} no está instalada. Mantén pulsado OK para poner otra aplicación aquí."
        }
    }

    Box(Modifier.fillMaxSize()) {
        // Reloj
        var ahora by remember { mutableStateOf(Date()) }
        DisposableEffect(Unit) {
            val r = object : BroadcastReceiver() { override fun onReceive(c: Context?, i: Intent?) { ahora = Date() } }
            ctx.registerReceiver(r, IntentFilter().apply { addAction(Intent.ACTION_TIME_TICK); addAction(Intent.ACTION_TIME_CHANGED); addAction(Intent.ACTION_TIMEZONE_CHANGED) })
            onDispose { ctx.unregisterReceiver(r) }
        }
        LaunchedEffect(vuelta) { ahora = Date() }
        Column(Modifier.fillMaxWidth().padding(top = 96.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            T(SimpleDateFormat("H:mm", ES).format(ahora), 172, font = Titular, spacing = (-0.04).em)
            T(SimpleDateFormat("EEEE, d 'de' MMMM", ES).format(ahora).replaceFirstChar { it.uppercase() }, 24, Gris)
        }
        // Casillas
        Row(Modifier.align(Alignment.BottomCenter).padding(bottom = 74.dp).focusGroup(), horizontalArrangement = Arrangement.spacedBy(22.dp)) {
            casillas.forEachIndexed { i, c ->
                Tile(c.nombre, icono(c), c.tipo == "app" && c.ref.isEmpty(), frs[i], { if (it && apunta) sel = i }, onLong = { hoja = Hoja.Menu(i) }) { abrir(c) }
            }
            Tile("Ajustes", Ic.Gear, false, frs[casillas.size], { if (it && apunta) sel = casillas.size }) { hoja = Hoja.Ajustes }
        }
        aviso?.let { T(it, 17, Color.White, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 26.dp)) }

        // Hojas
        val h = hoja
        if (h != null) Panel {
            when (h) {
                Hoja.Ajustes -> Lista("Ajustes", listOfNotNull(
                    if (!Aparato.soyInicio(ctx)) Fila(Ic.House, "Usar como pantalla de inicio", "Para que salga al encender y con el botón Inicio") { if (!Aparato.pedirInicio(ctx)) { hoja = null; aviso = "Este proyector no deja cambiar la pantalla de inicio desde aquí." } } else null,
                    Fila(Ic.Wifi, "Wi-Fi") { Aparato.ajuste(ctx, Settings.ACTION_WIFI_SETTINGS) || Aparato.ajuste(ctx, Settings.ACTION_SETTINGS) },
                    Fila(Ic.Bt, "Bluetooth", "Altavoces, mandos…") { Aparato.ajuste(ctx, Settings.ACTION_BLUETOOTH_SETTINGS) || Aparato.ajuste(ctx, Settings.ACTION_SETTINGS) },
                    Fila(Ic.Focus, "Imagen", "Enfoque y corrección de la proyección") { interna("imagen", "¿Cuál es la de la imagen?", { Aparato.imagen(ctx) }, "No encuentro los ajustes de imagen. Ábrelos desde Ajustes › Inicio original.") },
                    Fila(Ic.Cast, "Duplicar el móvil") { interna("movil", "¿Cuál es la de duplicar el móvil?", { Aparato.movil(ctx) }, "No encuentro la función de duplicar el móvil.") },
                    Fila(Ic.App, "Todas las aplicaciones") { hoja = Hoja.Todas },
                    if (casillas.size < 7) Fila(Ic.Plus, "Añadir al inicio", "Otra aplicación junto a las tuyas") { hoja = Hoja.Elegir(-1) } else null,
                    Fila(Ic.Gear, "Ajustes del proyector", "Los de siempre, completos") { Aparato.ajuste(ctx, Settings.ACTION_SETTINGS) },
                    Aparato.original(ctx)?.let { o -> Fila(Ic.Undo, "Inicio original", "Abre la pantalla que traía el proyector") { Aparato.abrir(ctx, o) } },
                    if (listOf("hdmi", "imagen", "movil").any { Aparato.recordada(ctx, it) != null }) Fila(Ic.Trash, "Volver a buscar HDMI e imagen", "Si se eligió la que no era") { listOf("hdmi", "imagen", "movil").forEach { Aparato.recordar(ctx, it, null) }; hoja = null; aviso = "Hecho. La próxima vez se vuelve a preguntar." } else null,
                ))
                is Hoja.Menu -> casillas.getOrNull(h.i)?.let { c ->
                    Lista(c.nombre, listOfNotNull(
                        Fila(Ic.Play, "Abrir") { hoja = null; abrir(c) },
                        Fila(Ic.Swap, "Cambiar por otra aplicación") { hoja = Hoja.Elegir(h.i) },
                        if (h.i > 0) Fila(Ic.Left, "Mover a la izquierda") { cambiar(casillas.toMutableList().apply { add(h.i - 1, removeAt(h.i)) }); sel = h.i - 1; hoja = null } else null,
                        if (h.i < casillas.size - 1) Fila(Ic.Right, "Mover a la derecha") { cambiar(casillas.toMutableList().apply { add(h.i + 1, removeAt(h.i)) }); sel = h.i + 1; hoja = null } else null,
                        if (casillas.size > 1) Fila(Ic.Trash, "Quitar del inicio", "La aplicación no se borra") { cambiar(casillas.filterIndexed { k, _ -> k != h.i }); sel = 0; hoja = null } else null,
                    ))
                }
                is Hoja.Cual -> Lista(h.titulo, h.l.map { p -> Fila(Ic.Play, p.nombre) { if (Aparato.abrir(ctx, p.ref)) { Aparato.recordar(ctx, h.que, p.ref); hoja = null } else { hoja = null; aviso = "Esa pantalla no se deja abrir." } } })
                Hoja.Todas -> Apps("Todas las aplicaciones") { a -> Aparato.abrir(ctx, a.pkg) }
                is Hoja.Elegir -> Apps(if (h.i < 0) "¿Cuál añado?" else "¿Cuál pongo aquí?") { a ->
                    val n = Casilla("app", a.nombre, a.pkg)
                    cambiar(if (h.i < 0) casillas + n else casillas.mapIndexed { k, c -> if (k == h.i) n else c })
                    sel = if (h.i < 0) casillas.size - 1 else h.i; hoja = null
                }
            }
        }
    }
}

private fun icono(c: Casilla): ImageVector? = when {
    c.tipo == "hdmi" -> Ic.Hdmi
    c.nombre == "Noir+" -> Ic.Noir
    c.nombre.contains("youtube", true) || c.nombre.contains("smarttube", true) -> Ic.Play
    c.nombre == "Netflix" -> Ic.Film
    else -> null
}

@Composable
private fun Tile(nombre: String, icono: ImageVector?, falta: Boolean, fr: FocusRequester, onFocus: (Boolean) -> Unit, onLong: (() -> Unit)? = null, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    val z by animateFloatAsState(if (f) 1f else 0f, tween(140), label = "foco")
    Column(Modifier.width(144.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Pulsable(Modifier.size(124.dp), fr, radio = 32, onFocus = { f = it; onFocus(it) }, onLong = onLong, onClick = onClick) {
            Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.lerp(Casi, Color.White, z)), contentAlignment = Alignment.Center) {
                val ink = if (f) Color.Black else if (falta) Color(0xFF6A6A72) else Color.White
                if (icono != null) I(icono, 52, ink) else T(nombre.take(1).uppercase(), 52, ink, Titular)
            }
        }
        T(nombre, 20, if (f) Color.White else Gris, Semi, Modifier.padding(top = 14.dp), align = TextAlign.Center)
    }
}

/** Panel a la derecha, como el de los ajustes rápidos de Noir+. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun Panel(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.72f))) {
        Box(Modifier.align(Alignment.CenterEnd).padding(24.dp).width(540.dp).fillMaxHeight().clip(RoundedCornerShape(26.dp)).background(Color(0xFF151518))
            .focusProperties { exit = { FocusRequester.Cancel } }.focusGroup().padding(22.dp)) { content() }
    }
}

private class Fila(val icono: ImageVector, val nombre: String, val nota: String? = null, val accion: () -> Unit)

@Composable
private fun Lista(titulo: String, filas: List<Fila>) {
    val fr = remember(titulo) { FocusRequester() }
    LaunchedEffect(titulo) { repeat(20) { delay(30); if (runCatching { fr.requestFocus() }.isSuccess) return@LaunchedEffect } }
    Column {
        T(titulo, 26, font = Titular, modifier = Modifier.padding(start = 14.dp, top = 4.dp, bottom = 14.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            itemsIndexed(filas) { i, x ->
                Pulsable(Modifier.fillMaxWidth(), if (i == 0) fr else null, radio = 14, onClick = x.accion) { f ->
                    val ink = if (f) Color.Black else Color.White
                    Row(Modifier.fillMaxWidth().background(if (f) Color.White else Color.Transparent).heightIn(min = 54.dp).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        I(x.icono, 24, ink)
                        Column(Modifier.padding(start = 18.dp)) {
                            T(x.nombre, 19, ink, Semi)
                            x.nota?.let { T(it, 15, ink.copy(alpha = 0.62f)) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Apps(titulo: String, onPick: (App) -> Unit) {
    val ctx = LocalContext.current
    val l by produceState<List<App>?>(null) { value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Aparato.apps(ctx) } }
    val fr = remember { FocusRequester() }
    LaunchedEffect(l) { if (!l.isNullOrEmpty()) repeat(20) { delay(30); if (runCatching { fr.requestFocus() }.isSuccess) return@LaunchedEffect } }
    Column {
        T(titulo, 26, font = Titular, modifier = Modifier.padding(start = 14.dp, top = 4.dp, bottom = 14.dp))
        LazyVerticalGrid(GridCells.Fixed(4), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(l ?: emptyList()) { i, a ->
                Pulsable(Modifier.fillMaxWidth(), if (i == 0) fr else null, radio = 16, onClick = { onPick(a) }) { f ->
                    Column(Modifier.fillMaxWidth().background(if (f) Color.White else Color.Transparent).padding(vertical = 14.dp, horizontal = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        val bmp = remember(a.pkg) { runCatching { a.icono?.toBitmap(112, 112)?.asImageBitmap() }.getOrNull() }
                        if (bmp != null) Image(bmp, null, Modifier.size(56.dp).clip(RoundedCornerShape(14.dp))) else Box(Modifier.size(56.dp))
                        T(a.nombre, 15, if (f) Color.Black else Color.White, modifier = Modifier.padding(top = 8.dp), align = TextAlign.Center)
                    }
                }
            }
        }
    }
}
