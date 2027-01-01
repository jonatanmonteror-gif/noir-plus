package com.noirplus.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.focus.focusRequester
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.noirplus.tv.BuildConfig
import com.noirplus.tv.data.Kind
import com.noirplus.tv.data.SUB_MAX
import com.noirplus.tv.data.SUB_MIN
import com.noirplus.tv.data.Repo
import com.noirplus.tv.data.Sync
import com.noirplus.tv.data.Updater
import kotlinx.coroutines.launch

private val LocalSectionTitles = androidx.compose.runtime.compositionLocalOf { false }

@Composable
private fun Section(title: String, flat: Boolean = false, content: @Composable () -> Unit) {
    // Tele: nada de desplegables; un rótulo si el apartado tiene varias partes, y las filas a la vista
    if (LocalDims.current.tv) {
        Column(Modifier.fillMaxWidth()) {
            if (LocalSectionTitles.current) Text(title, color = Color(0xFFA0A0A8), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 14.dp, top = 16.dp, bottom = 8.dp))
            else Spacer(Modifier.height(6.dp))
            content()
        }
        return
    }
    // En modo "directo" no hay desplegable: el contenido se ve tal cual (para categorías de una sola sección).
    if (flat) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Col.Surface).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) { content() }
        return
    }
    // Recogida por defecto: se despliega al pulsar el título.
    var open by androidx.compose.runtime.saveable.rememberSaveable(title) { mutableStateOf(false) }
    val rot by androidx.compose.animation.core.animateFloatAsState(if (open) 90f else 0f, label = "chev")
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Col.Surface)) {
        Focusable(Modifier.fillMaxWidth(), key = "sec-$title", shape = RoundedCornerShape(14.dp), focusScale = 1f, onClick = { open = !open }) { focused ->
            Row(
                Modifier.fillMaxWidth().background(if (focused) Color.White else Color.Transparent).padding(horizontal = 16.dp, vertical = 15.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(title, color = if (focused) Color.Black else Col.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f))
                Text("›", color = if (focused) Color.Black else Col.Sub, fontSize = 20.sp,
                    modifier = Modifier.graphicsLayer { rotationZ = rot })
            }
        }
        val tv = LocalDims.current.tv
        androidx.compose.animation.AnimatedVisibility(
            visible = open,
            enter = if (tv) androidx.compose.animation.EnterTransition.None else androidx.compose.animation.expandVertically() + androidx.compose.animation.fadeIn(),
            exit = if (tv) androidx.compose.animation.ExitTransition.None else androidx.compose.animation.shrinkVertically() + androidx.compose.animation.fadeOut(),
        ) {
            Column(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) { content() }
        }
    }
}

@Composable
private fun Note(text: String) {
    if (LocalDims.current.tv) Text(text, color = Color(0xFFA0A0A8), fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.widthIn(max = 820.dp).padding(horizontal = 14.dp, vertical = 8.dp))
    else Text(text, color = Col.Sub, fontSize = 12.sp, lineHeight = 16.sp)
}

/** Fila que abre algo o ejecuta una acción, con valor a la derecha y flecha. */
@Composable
private fun LinkRow(label: String, value: String? = null, key: String, danger: Boolean = false, note: String? = null, onClick: () -> Unit) {
    if (LocalDims.current.tv) { TvDivider(); TvRow(label, value, note, key, danger, chevron = true, onClick = onClick); return }
    Focusable(Modifier.fillMaxWidth(), key = key, shape = RoundedCornerShape(10.dp), focusScale = 1f, onClick = onClick) { focused ->
        Row(
            Modifier.fillMaxWidth().background(if (focused) Color.White else Color.Transparent).padding(horizontal = 8.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, color = if (focused) Color.Black else if (danger) Col.Error else Col.Text, fontSize = 14.sp,
                fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = if (value == null) Modifier.weight(1f) else Modifier)
            value?.let {
                Spacer(Modifier.width(8.dp))
                Text(it, color = if (focused) Color.Black.copy(alpha = 0.6f) else Col.Sub, fontSize = 13.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
            }
            Text("  ›", color = if (focused) Color.Black else Col.Sub, fontSize = 16.sp)
        }
    }
}

@Composable
fun SettingsContent() {
    val prefs = Repo.prefs
    val nav = LocalNav.current
    val d = LocalDims.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val changes = prefs.changes.intValue
    val info by produceState<String?>(null) { value = Repo.source?.accountInfo() ?: "No se pudo comprobar la cuenta" }
    var nameEdit by remember { mutableStateOf(prefs.name) }
    var pinDialog by remember { mutableStateOf<String?>(null) } // "set", "unlock", "remove"
    var nameDialog by remember { mutableStateOf(false) }
    var profDialog by remember { mutableStateOf<Int?>(null) } // id del perfil, -1 = nuevo
    var syncDialog by remember { mutableStateOf<String?>(null) } // "url", "name", "home"
    var isoConfirm by remember { mutableStateOf(false) }
    var myContentDialog by remember { mutableStateOf(false) }
    var notesList by remember { mutableStateOf<List<com.noirplus.tv.data.Updater.Notes>?>(null) }
    LaunchedEffect(Unit) { Sync.request(0) }
    LaunchedEffect(Unit) { Quick.clearOld() }
    val updStatus by Quick.updStatus
    val updRelease by Quick.updRelease
    val updProgress by Quick.updProgress

    val refreshStatus by Quick.refreshStatus
    val quickSrv by Quick.server
    val lastUpd = Quick.listText()
    fun refresh(kinds: List<Kind>?) = Quick.refresh(kinds)
    fun checkUpdates() = Quick.checkUpdates(ctx)
    fun installUpdate(rel: Updater.Release) = Quick.installUpdate(ctx, rel)

    val secQuick: @Composable () -> Unit = {
            Section("Ajustes rápidos", flat = true) {
                Column {
                    LinkRow("Actualizar la lista", lastUpd, key = "q-list", note = if (d.tv) "Trae lo último de tu proveedor. Se hace sola cada vez que abres Noir+." else null) { refresh(null) }
                    refreshStatus?.let { Box(Modifier.padding(start = 8.dp, bottom = 6.dp)) { Note(it) } }
                    // Busca y, si hay versión nueva, la descarga y abre el instalador de una vez
                    LinkRow("Actualizar la aplicación", Quick.appText(), key = "q-app", note = if (d.tv) "Busca una versión nueva y, si la hay, la instala." else null) { Quick.updateApp(ctx) }
                    updStatus?.let { Box(Modifier.padding(start = 8.dp, bottom = 6.dp)) { Note(it) } }
                    updProgress?.let {
                        Box(Modifier.padding(horizontal = 8.dp).padding(bottom = 8.dp).fillMaxWidth().height(4.dp).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.2f))) {
                            Box(Modifier.fillMaxWidth(it).height(4.dp).clip(RoundedCornerShape(50)).background(Color.White))
                        }
                    }
                    if (prefs.type == "xtream") LinkRow("Comprobar el servidor", quickSrv ?: "", key = "q-srv", note = if (d.tv) "Si va lento o no carga: prueba los demás y se queda con uno que funcione." else null) { Quick.checkServer() }
                    if (Sync.enabled && !prefs.isKids) LinkRow("Sincronizar con tus aparatos", Sync.status.value ?: "", key = "q-sync") { Sync.request(0) }
                    if (prefs.profiles().size > 1) LinkRow("Cambiar de perfil", prefs.profile.name, key = "q-prof") { ProfileGate.open.value = true }
                    if (prefs.pin.isNotEmpty() && prefs.unlocked) LinkRow("Volver a bloquear lo protegido con PIN", "Desbloqueado", key = "q-lock") { prefs.unlocked = false }
                }
                ChoiceRow("Siguiente episodio automático", listOf("Sí", "No"), if (prefs.autoNext) 0 else 1, "q-an") { prefs.autoNext = it == 0 }
                if (d.tv) ChoiceRow("Igualar la pantalla a la película", listOf("Sí", "No"), if (prefs.matchFps) 0 else 1, "q-mfps") { prefs.matchFps = it == 0 }
                if (!d.tv) Note("La lista se actualiza sola cada vez que abres Noir+.")
            }
    }
    val secProfiles: @Composable () -> Unit = {
            Section("Perfiles", flat = !d.compact) {
                Column {
                    if (prefs.isKids) {
                        LinkRow("Cambiar de perfil", prefs.profile.name, key = "prof-switch") { ProfileGate.open.value = true }
                    } else {
                        prefs.profiles().forEach { p ->
                            val hasList = prefs.withProfile(p.id) { prefs.hasAccount() }
                            LinkRow(p.name, listOfNotNull(
                                "En uso".takeIf { p.id == prefs.profileId }, "Sin lista".takeIf { !hasList }, "Infantil".takeIf { p.kids },
                                "Principal".takeIf { p.id == prefs.mainId },
                            ).joinToString(" · "), key = "prof-${p.id}") { profDialog = p.id }
                        }
                        if ((prefs.profileId == prefs.mainId || prefs.profileId == 0) && prefs.profiles().size < 4) LinkRow("Añadir perfil", key = "prof-add") { profDialog = -1 }
                        if (prefs.profiles().size > 1) LinkRow("¿Quién está viendo?", key = "prof-who") { ProfileGate.open.value = true }
                    }
                }
                Note("Los perfiles van con la lista de este aparato (como en Netflix): comparten la misma lista, cada uno con su «Continuar viendo», Mi lista y valoraciones. Al abrir la app eliges con cuál entras. El infantil no ve Adultos, ni carpetas con PIN, ni +18. Se sincronizan con tus otros aparatos que tengan la misma lista.")
            }
    }
    val secAccount: @Composable () -> Unit = {
            if (!prefs.isKids) Section("Cuenta", flat = !d.compact) {
                Column {
                    Text(if (prefs.type == "xtream") "Xtream Codes · ${prefs.user}" else "Lista M3U", color = Col.Text, fontSize = if (d.tv) 16.sp else 14.sp,
                        fontWeight = FontWeight.Medium, modifier = Modifier.padding(start = if (d.tv) 14.dp else 0.dp))
                    // La dirección del servidor solo la ven los aparatos de desarrollador
                    if (prefs.type == "xtream" && com.noirplus.tv.data.DeviceGate.admin.value) Note(prefs.server)
                    Note(info ?: "Comprobando cuenta…")
                }
                // Servidores: si el proveedor tiene varios, se puede elegir (y la app cambia sola si uno deja de ir)
                if (prefs.type == "xtream") {
                    val servers = remember(prefs.server, prefs.servers) { Repo.knownServers() }
                    var srvMsg by remember { mutableStateOf<String?>(null) }
                    if (servers.size > 1) Column {
                        if (!d.tv) Text("Servidor", color = Col.Text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        servers.forEachIndexed { i, s ->
                            val host = runCatching { android.net.Uri.parse(s).host }.getOrNull() ?: s
                            val inUse = i == 0
                            LinkRow("Servidor ${i + 1}" + if (inUse) "  ·  en uso" else "", host.takeIf { com.noirplus.tv.data.DeviceGate.admin.value }, key = "srv-$i") {
                                if (inUse || srvMsg?.startsWith("Probando") == true) return@LinkRow
                                srvMsg = "Probando el servidor ${i + 1}…"
                                scope.launch {
                                    val ok = Repo.testServer(s)
                                    if (ok != null) { Repo.useServer(ok); srvMsg = "Ahora usas el servidor ${i + 1}." }
                                    else srvMsg = "El servidor ${i + 1} no responde con tu cuenta. Sigues en el que estabas."
                                }
                            }
                        }
                        LinkRow("Probar y elegir uno que funcione", key = "srv-auto") {
                            if (srvMsg?.startsWith("Probando") == true) return@LinkRow
                            srvMsg = "Probando servidores…"
                            scope.launch {
                                srvMsg = if (Repo.checkServer(force = true)) Repo.serverNotice.value.also { Repo.serverNotice.value = null }
                                else "El servidor en uso funciona bien (o ninguno de los otros responde)."
                            }
                        }
                        Note(srvMsg ?: "Si el servidor en uso deja de dar la lista, Noir+ prueba los demás solo y se queda con el que funcione.")
                    }
                }
                Column {
                    LinkRow("Cambiar de lista", key = "set-logout", danger = true) {
                        prefs.clearAccount()
                        Repo.rebuild()
                        nav.reset(Screen.Setup)
                    }
                }
            }
    }
    // Tele: qué pasa con el vídeo al salir del reproductor
    val secMini: @Composable () -> Unit = {
        Section("Al salir de un vídeo o de un canal") {
            listOf(
                Triple(Mini.CORNER, "En una esquina", "Sigue en pequeño abajo a la derecha, estés donde estés."),
                Triple(Mini.HERO, "En la portada", "Ocupa la cabecera de Inicio. En las demás secciones, en la esquina."),
                Triple(Mini.BACK, "De fondo", "Sigue a pantalla completa, con el menú y los otros canales encima."),
                Triple(Mini.BAR, "Barra abajo", "Una franja fina con pausa, pantalla completa y cerrar."),
                Triple(Mini.OFF, "Que se pare", "Al salir, el vídeo se cierra."),
            ).forEach { (id, name, what) ->
                TvDivider()
                TvRow(name, if (prefs.miniMode == id) "En uso" else null, what, "mini-$id") { prefs.miniMode = id; if (id == Mini.OFF) Mini.close() }
            }
            Note("Para cerrarlo, mantén pulsado Atrás. Para volver a verlo entero, «Volver al vídeo» en el menú.")
        }
    }
    val secPlayer: @Composable () -> Unit = {
            Section("Reproductor") {
                if (d.tv) {
                    Note("La botonera que sale con la flecha arriba mientras ves algo. Elige qué va en la barra, qué se guarda en «Más» y qué no quieres ver.")
                    listOf("eps" to "Capítulos", "audio" to "Audio", "cc" to "Subtítulos", "subs" to "Ajustar subtítulos", "speed" to "Velocidad",
                        "sleep" to "Apagar", "intro" to "Saltar intro", "sound" to "Sonido", "format" to "Imagen").forEach { (k, label) ->
                        val at = remember(prefs.changes.intValue) { prefs.barPlace(k) }
                        ChoiceRow(label, listOf("En la barra", "En «Más»", "Oculto"), at, "bar-$k") { prefs.setBarPlace(k, it) }
                    }
                } else {
                    Note("Cada opción va en un sitio: como botón en pantalla o dentro de la ruedita, nunca en los dos. Dentro de la ruedita cada opción se despliega al pulsarla.")
                    QuickToggle("Audio (idioma)", "audio")
                    QuickToggle("Subtítulos (elegir pista)", "cc")
                    QuickToggle("Opciones de subtítulos", "subopts")
                    QuickToggle("Velocidad", "speed")
                    QuickToggle("Formato de imagen", "format")
                }
                ChoiceRow("Botón «Saltar intro»", listOf("Sí", "No"), if (prefs.introButton) 0 else 1, "introb",
                    note = "Sale unos segundos en las series en las que ya has saltado la misma intro en dos capítulos. Con «No», no sale en ninguna.") { prefs.introButton = it == 0 }
                if (d.tv) ChoiceRow("Igualar la pantalla a la película", listOf("Sí", "No"), if (prefs.matchFps) 0 else 1, "mfps",
                    note = "Películas y series sin tironcitos en los movimientos de cámara. Al empezar y al salir, la pantalla puede quedarse en negro un segundo. Si te molesta, quítalo.") { prefs.matchFps = it == 0 }
                if (d.tv) {
                    val act = androidx.compose.ui.platform.LocalContext.current.findActivity()
                    LinkRow("Vídeo de prueba HDR", key = "hdrtest", note = remember { VideoInfo.screenText(act) } + " Ponlo para comprobar que la tele pasa a HDR y ajustar la imagen mientras se ve.") { nav.push(Screen.Player(hdrTest())) }
                }
                if (d.tv) ChoiceRow("Cambiar velocidad en la tele", listOf("Sí", "No"), if (prefs.speedOnTv) 0 else 1, "sptv",
                    note = "Permite acelerar o ralentizar en la tele (en las opciones, mientras ves algo). Mientras esté activado, el Dolby no va tal cual a la barra de sonido: lo descodifica la app. Sal y vuelve a entrar en la peli tras cambiarlo.") { prefs.speedOnTv = it == 0 }
            }
    }
    val secSubs: @Composable () -> Unit = {
            Section("Subtítulos") {
                SubtitlePreview(prefs.subPos, prefs.subOffset, prefs.subSizeSp, prefs.subBg == 1, prefs.subFont,
                    (if (d.tv) Modifier.padding(start = 14.dp, bottom = 12.dp).width(420.dp) else Modifier.fillMaxWidth()).aspectRatio(16f / 6.5f))
                ChoiceRow("Posición", SubPositions, prefs.subPos, "sp") { prefs.subPos = it }
                StepperRow("Altura", "${if (prefs.subOffset > 0) "+" else ""}${prefs.subOffset}", { prefs.subOffset -= 4 }, { prefs.subOffset += 4 }, "so",
                    note = "Ajuste fino dentro de la posición elegida.")
                StepperRow("Retardo", fmtDelay(prefs.subDelayMs), { prefs.subDelayMs -= 100 }, { prefs.subDelayMs += 100 }, "sd",
                    note = "Entre −2 y +2 s. Positivo = salen más tarde.")
                StepperRow("Tamaño", "${prefs.subSizeSp}", { prefs.subSizeSp -= 1 }, { prefs.subSizeSp += 1 }, "ss",
                    note = "Entre $SUB_MIN y $SUB_MAX.")
                SettingRow("Tipografía") { FontPicker(prefs.subFont, "sf") { prefs.subFont = it } }
                ChoiceRow("Fondo", listOf("Sombra", "Caja semitransparente"), prefs.subBg, "sb") { prefs.subBg = it }
            }
    }
    val secEpisodes: @Composable () -> Unit = {
            Section("Episodios y canales") {
                ChoiceRow("Pestaña «Programación»", listOf("Sí", "No"), if (prefs.guideEnabled) 0 else 1, "gde",
                    note = "La guía de TV. Desactivada de serie; actívala si la quieres ver.") { prefs.guideEnabled = it == 0 }
                ChoiceRow("Siguiente episodio automático", listOf("Sí", "No"), if (prefs.autoNext) 0 else 1, "an") { prefs.autoNext = it == 0 }
                ChoiceRow("Formato de canales", listOf("HLS", "TS"), if (prefs.liveFormat == "ts") 1 else 0, "lf",
                    note = "Si un canal no arranca, prueba el otro.") { prefs.liveFormat = if (it == 1) "ts" else "m3u8" }
                run {
                    val apps = listOf("auto", "youtube", "smarttube", "newpipe")
                    ChoiceRow("App para tráilers", listOf("Automático", "YouTube", "SmartTube", "NewPipe"),
                        apps.indexOf(prefs.trailerApp).coerceAtLeast(0), "tapp",
                        note = "SmartTube y NewPipe abren el tráiler sin anuncios. En «Automático» se usa la que esté instalada (primero las sin anuncios).") {
                        prefs.trailerApp = apps[it]
                    }
                }
                if (d.tv) ChoiceRow("«Continuar viendo» en el inicio de la tele", listOf("Sí", "No"), if (prefs.watchNext) 0 else 1, "wn",
                    note = "Lo que tienes a medias sale también en la pantalla de inicio de Android TV, si tu tele lo admite.") { prefs.watchNext = it == 0 }
                LinkRow("Borrar «Continuar viendo»", key = "set-clearh") { prefs.clearHistory() }
            }
    }
    val secLook: @Composable () -> Unit = {
            Section("Aspecto", flat = !d.compact) {
                if (d.tv) ChoiceRow("Animaciones", listOf("Completas", "Suaves", "Ninguna"), 2 - prefs.animLevel, "anim",
                    note = "Si notas tirones, pon «Suaves» o «Ninguna».") { prefs.animLevel = 2 - it }
                ChoiceRow("Valoraciones", listOf("Mostrar", "Ocultar"), if (prefs.ratingsEnabled) 0 else 1, "rt",
                    note = "Pestaña de valoraciones y opción «Valorar» en las fichas.") { prefs.ratingsEnabled = it == 0 }
                val sortOpts = listOf(SortMode.RECENT, SortMode.RATING, SortMode.ADDED)
                ChoiceRow("Orden de películas y series", listOf("Estreno", "Valoradas", "Subido"),
                    sortOpts.indexOf(prefs.defaultSort).coerceAtLeast(0), "ds",
                    note = "En Plataformas, en Géneros y al abrir «Ver todo». Estreno: lo último estrenado (en series, el último capítulo). Valoradas: las de mejor nota. Subido: lo último que ha añadido tu proveedor.") {
                    prefs.defaultSort = sortOpts[it]
                }
                ChoiceRow("Columnas en las carpetas", listOf("2", "3", "4"), prefs.gridCols - 2, "gc",
                    note = "En el móvil, al abrir «Ver todo» o «Todas». También se cambia dentro de la propia lista.") { prefs.gridCols = it + 2 }
            }
    }
    val secLists: @Composable () -> Unit = {
            Section("Actualizar listas") {
                Note("Tu proveedor añade contenido a diario. Actualiza para traer lo último sin cerrar la app.")
                Column {
                    LinkRow("Actualizar todo", lastUpd, key = "upd-all") { refresh(null) }
                    LinkRow("Solo películas", key = "upd-mov") { refresh(listOf(Kind.MOVIE)) }
                    LinkRow("Solo series", key = "upd-ser") { refresh(listOf(Kind.SERIES)) }
                    LinkRow("Solo canales en directo", key = "upd-live") { refresh(listOf(Kind.LIVE)) }
                }
                refreshStatus?.let { Note(it) }
            }
    }
    val secRecent: @Composable () -> Unit = {
            Section("Recién subido") {
                Note("Lo último que ha añadido tu proveedor en los últimos 3 meses, de lo más nuevo a lo más antiguo (aunque sean títulos antiguos).")
                Column {
                    LinkRow("Películas recién subidas", key = "new-mov") {
                        nav.push(Screen.Category(Kind.MOVIE, com.noirplus.tv.data.Category(com.noirplus.tv.data.Library.NEW + "0-90", "Películas recién subidas")))
                    }
                    LinkRow("Series recién subidas", key = "new-ser") {
                        nav.push(Screen.Category(Kind.SERIES, com.noirplus.tv.data.Category(com.noirplus.tv.data.Library.NEW + "0-90", "Series recién subidas")))
                    }
                }
            }
    }
    val secMyContent: @Composable () -> Unit = {
            Section("Mi contenido") {
                Note("Tus propios vídeos, aparte de la lista del proveedor. Aparecen en Inicio en sus propias filas. Pega el enlace de tu índice (por ejemplo, tu bucket de Cloudflare R2) y actívalo en este aparato.")
                run {
                    val url = prefs.myContentUrl
                    LinkRow("Enlace de tus vídeos", if (url.isBlank()) "Sin configurar" else url.take(42) + if (url.length > 42) "…" else "",
                        key = "mc-url") { myContentDialog = true }
                }
                ChoiceRow("Mostrar en este aparato", listOf("Sí", "No"), if (prefs.myContentOn) 0 else 1, "mc-on",
                    note = "De serie viene desactivado.") { prefs.myContentOn = it == 0 }
            }
    }
    val secPlatforms: @Composable () -> Unit = {
            Section("Plataformas", flat = !d.compact) {
                Note("Cada película y serie muestra en qué plataforma está en España. Datos de TMDB (themoviedb.org) y JustWatch. Este producto usa la API de TMDB pero no está respaldado ni certificado por TMDB.")
            }
    }
    val secSync: @Composable () -> Unit = {
            if (!prefs.isKids) Section("Sincronización") {
                val sv = Sync.version.intValue
                Note("Recuerda lo que has visto, Mi lista, tus valoraciones y algunos ajustes entre la tele, el móvil y Windows con la misma cuenta.")
                Column {
                    LinkRow("Nombre de este aparato", Sync.deviceName, key = "sync-name") { syncDialog = "name" }
                }
                Note("Los perfiles van con la lista (como en Netflix): si metes la misma lista en la tele y en el móvil, salen los mismos perfiles. Una lista distinta tiene los suyos.")
                Column {
                    LinkRow("Limpiar perfiles de este aparato", "", key = "iso") { isoConfirm = true }
                }
                Note("Borra los perfiles que no sean de la lista de este aparato (útil si aparecieron perfiles de otra persona de cuando se configuró).")
                ChoiceRow("Sincronizar este aparato", listOf("Sí", "No"), if (Sync.enabled) 0 else 1, "sync-on") { Sync.enabled = it == 0 }
                if (Sync.enabled) {
                    ChoiceRow("Continuar viendo", listOf("Sí", "No"), if (Sync.section("progress")) 0 else 1, "sync-p") { Sync.setSection("progress", it == 0) }
                    ChoiceRow("Mi lista", listOf("Sí", "No"), if (Sync.section("favs")) 0 else 1, "sync-f") { Sync.setSection("favs", it == 0) }
                    ChoiceRow("Valoraciones", listOf("Sí", "No"), if (Sync.section("ratings")) 0 else 1, "sync-r") { Sync.setSection("ratings", it == 0) }
                    ChoiceRow("Ajustes (orden, carpetas ocultas, PIN)", listOf("Sí", "No"), if (Sync.section("settings")) 0 else 1, "sync-s") { Sync.setSection("settings", it == 0) }
                    Column {
                        LinkRow("Sincronizar ahora", Sync.status.value ?: "", key = "sync-now") { Sync.request(0) }
                    }
                    val devs = Sync.devices.value
                    if (devs.isNotEmpty()) {
                        Text("Aparatos", color = Col.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Note("Un aparato excluido no comparte ni recibe nada hasta que lo vuelvas a incluir desde otro.")
                        Column {
                            val me = Sync.deviceId
                            devs.forEach { dv ->
                                val kindTxt = when (dv.kind) { "tv" -> "Tele"; "movil" -> "Móvil"; "windows" -> "Windows"; else -> "" }
                                val label = dv.name + if (dv.id == me) " (este)" else ""
                                val value = listOf(kindTxt, if (dv.blocked) "Excluido" else "Incluido").filter { it.isNotEmpty() }.joinToString(" · ")
                                if (dv.id == me) LinkRow(label, value, key = "dev-${dv.id}") { Sync.request(0) }
                                else LinkRow(label + if (dv.blocked) " · pulsa para incluir" else " · pulsa para excluir", value, key = "dev-${dv.id}") {
                                    Sync.setBlocked(dv.id, !dv.blocked)
                                }
                            }
                        }
                    }
                    if (sv < 0) Spacer(Modifier)
                }
            }
    }
    val secParental: @Composable () -> Unit = {
            if (!prefs.isKids) Section("Contenido y control parental") {
                Column {
                    LinkRow("Ocultar y proteger carpetas", key = "set-folders") { nav.push(Screen.Folders) }
                    if (prefs.pin.isEmpty()) {
                        LinkRow("Crear PIN", "Sin PIN", key = "set-pin") { pinDialog = "set" }
                    } else {
                        if (prefs.unlocked) LinkRow("Volver a bloquear", "Desbloqueado", key = "set-lock") { prefs.unlocked = false }
                        else LinkRow("Desbloquear contenido protegido", "Bloqueado", key = "set-unlock") { pinDialog = "unlock" }
                        LinkRow("Cambiar PIN", key = "set-pinch") { pinDialog = "set" }
                        LinkRow("Quitar PIN", key = "set-pinrm", danger = true) { pinDialog = "remove" }
                    }
                }
            }
    }
    val secErrors: @Composable () -> Unit = {
            Section("Registro de errores") {
                val ev = com.noirplus.tv.data.ErrorLog.version.intValue
                val n = remember(ev) { com.noirplus.tv.data.ErrorLog.count() }
                val ctx = androidx.compose.ui.platform.LocalContext.current
                Note(if (n == 0) "No hay errores registrados." else "$n errores registrados. Cópialos o compártelos para revisarlos. No incluyen tu usuario, contraseña ni servidor.")
                if (n > 0) {
                    LinkRow("Copiar al portapapeles", key = "err-copy") {
                        val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                        cm.setPrimaryClip(android.content.ClipData.newPlainText("Noir+ errores", com.noirplus.tv.data.ErrorLog.read()))
                        android.widget.Toast.makeText(ctx, "Copiado", android.widget.Toast.LENGTH_SHORT).show()
                    }
                    LinkRow("Compartir", key = "err-share") {
                        val i = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
                            .putExtra(android.content.Intent.EXTRA_SUBJECT, "Noir+ · registro de errores")
                            .putExtra(android.content.Intent.EXTRA_TEXT, com.noirplus.tv.data.ErrorLog.read())
                        runCatching { ctx.startActivity(android.content.Intent.createChooser(i, "Compartir registro").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    }
                    if (!LocalDims.current.compact) {
                        // En la tele: verlo en pantalla (últimos errores)
                        Text(com.noirplus.tv.data.ErrorLog.read().takeLast(1500), color = Col.Sub, fontSize = 10.sp, lineHeight = 13.sp,
                            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
                    }
                    LinkRow("Borrar registro", key = "err-clear", danger = true) { com.noirplus.tv.data.ErrorLog.clear() }
                }
            }
    }
    val secUpdates: @Composable () -> Unit = {
            Section("Actualizaciones") {
                val rel = updRelease
                Column {
                    // Una sola fila que cambia de texto: así el foco de la tele no salta a otra parte
                    LinkRow(if (rel == null) "Buscar actualizaciones" else "Descargar e instalar", rel?.name ?: BuildConfig.VERSION_NAME,
                        key = "set-upd") { if (rel == null) checkUpdates() else installUpdate(rel) }
                    LinkRow("Novedades de cada versión", key = "set-notes") {
                        scope.launch { notesList = Updater.changelog() }
                    }
                }
                updStatus?.let { Note(it) }
                updProgress?.let {
                    Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.2f))) {
                        Box(Modifier.fillMaxWidth(it).height(4.dp).clip(RoundedCornerShape(50)).background(Color.White))
                    }
                }
                Note("Cada versión se comprueba con su huella SHA-256 antes de instalarse.")
                if (d.tv) LinkRow("Pantalla de inicio para el proyector", null, key = "proy",
                    note = "Instala «Noir Inicio» en este aparato: reloj y tus aplicaciones, en lugar del inicio que trae.") {
                    val u = "https://github.com/jonatanmonteror-gif/noir-plus/releases/download/proyector/NoirInicio.apk"
                    Quick.installUpdate(ctx, Updater.Release(0, "Noir Inicio", u, "$u.sha256"))
                }
            }
    }
    val secDev: @Composable () -> Unit = {
            if (com.noirplus.tv.data.DeviceGate.admin.value) Section("Desarrollador · Aparatos") {
                Note("Quién usa Noir+ y desde dónde (ubicación aproximada). Elige uno para permitirlo o bloquearlo.")
                DevicesAdmin()
            }
    }

    Box(Modifier.fillMaxSize()) {
        // Dos columnas en la tele: categorías a la izquierda, sus opciones a la derecha.
        // En el móvil sigue siendo una lista que se desliza.
        val groups: List<Pair<String, @Composable () -> Unit>> = listOfNotNull(
            "Ajustes rápidos" to {
            secQuick()
            },
            "Perfiles" to {
            secProfiles()
            },
            if (!prefs.isKids) "Cuenta" to {
            secAccount()
            } else null,
            "Reproducción" to {
            secPlayer()
            secSubs()
            secEpisodes()
            },
            "Imagen" to {
            secLook()
            },
            "Listas" to {
            secLists()
            secRecent()
            secMyContent()
            secPlatforms()
            },
            "Avanzado" to {
            secSync()
            secParental()
            secErrors()
            secUpdates()
            secDev()
            },
        )

        // Cada apartado con sus partes; si solo tiene una, sin rótulo (ya lo dice el icono)
        fun page(name: String, icon: androidx.compose.ui.graphics.vector.ImageVector, vararg parts: @Composable () -> Unit) = SettingsPage(name, icon,
            if (parts.size == 1) parts.toList()
            else parts.map { part ->
                val titled: @Composable () -> Unit = { androidx.compose.runtime.CompositionLocalProvider(LocalSectionTitles provides true) { part() } }
                titled
            })
        if (d.tv) {
            val kids = prefs.isKids
            TvSettingsPages(listOfNotNull(
                page("Rápidos", SetIcons.Bolt, secQuick),
                page("Perfiles", SetIcons.User, secProfiles),
                if (kids) null else page("Cuenta", SetIcons.Key, secAccount),
                page("Reproducción", SetIcons.Play, secMini, secPlayer, secEpisodes),
                page("Subtítulos", SetIcons.Subs, secSubs),
                page("Imagen", SetIcons.Image, secLook),
                page("Contenido", SetIcons.Folder, secParental, secMyContent, secRecent, secLists, secPlatforms),
                if (kids && !com.noirplus.tv.data.DeviceGate.admin.value) null else page("Aparatos", SetIcons.Devices, secSync, secDev),
                page("Acerca de", SetIcons.Info, secUpdates, secErrors),
            ))
        } else if (d.compact) {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                    .padding(start = d.edge, end = d.edge, top = 12.dp, bottom = d.bottomPad),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (changes < 0) Spacer(Modifier)
                groups.forEach { it.second() }
            Text("Noir+  ·  ${BuildConfig.VERSION_NAME}", color = Col.Sub, fontSize = 12.sp, modifier = Modifier.padding(start = 4.dp))
            }
        } else {
            var sel by rememberSaveable { mutableStateOf(0) }
            val cur = sel.coerceIn(0, groups.size - 1)
            Row(Modifier.fillMaxSize()) {
                Column(
                    Modifier.width(236.dp).fillMaxHeight().verticalScroll(rememberScrollState())
                        .padding(start = d.edge, end = 10.dp, top = 18.dp, bottom = d.bottomPad),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text("Ajustes", color = Col.Text, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 14.dp, bottom = 8.dp))
                    groups.forEachIndexed { i, grp -> CatItem(grp.first, i == cur) { sel = i } }
                    Text("Noir+  ·  ${BuildConfig.VERSION_NAME}", color = Col.Sub, fontSize = 11.sp, modifier = Modifier.padding(start = 14.dp, top = 10.dp))
                }
                Column(
                    Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).widthIn(max = 760.dp)
                        .padding(start = 18.dp, end = d.edge, top = 18.dp, bottom = d.bottomPad),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (changes < 0) Spacer(Modifier)
                    groups[cur].second()
                }
            }
        }

        notesList?.let { NotesDialog("Novedades de Noir+", it) { notesList = null } }
        syncDialog?.let { which ->
            if (which == "url") NameDialog(Sync.url.removePrefix("https://"), title = "Dirección del servidor (tu dominio)", maxLen = 200, url = true,
                onCancel = { syncDialog = null }) { Sync.setUrl(it); syncDialog = null }
            else NameDialog(Sync.deviceName, title = "Nombre de este aparato", maxLen = 40, onCancel = { syncDialog = null }) { Sync.deviceName = it; syncDialog = null }
        }
        if (isoConfirm) ConfirmDialog(
            title = "¿Limpiar perfiles de este aparato?",
            body = "Se borrarán los perfiles que no sean de la lista de este aparato y volverá a usar los de su propia lista. El «continuar viendo» y Mi lista de este aparato se quedan. No afecta a tus otros aparatos.",
            confirm = "Sí, limpiar",
            onCancel = { isoConfirm = false }) { prefs.resetProfilesToList(); isoConfirm = false }
        if (myContentDialog) {
            NameDialog(prefs.myContentUrl, title = "Enlace de tus vídeos", maxLen = 300, url = true,
                onCancel = { myContentDialog = false }) { prefs.myContentUrl = it; myContentDialog = false }
        }
        profDialog?.let { id -> ProfileDialog(id) { profDialog = null } }
        if (nameDialog) NameDialog(prefs.name, onCancel = { nameDialog = false }) { prefs.name = it; nameEdit = it; nameDialog = false }
        pinDialog?.let { mode ->
            PinDialog(
                title = when (mode) {
                    "set" -> "Nuevo PIN (4 cifras)"
                    "remove" -> "PIN actual para quitarlo"
                    else -> "Introduce el PIN"
                },
                onCancel = { pinDialog = null },
            ) { pin ->
                when (mode) {
                    "set" -> { prefs.pin = pin; prefs.unlocked = false; null }
                    "remove" -> if (pin == prefs.pin) { prefs.pin = ""; prefs.unlocked = false; null } else "PIN incorrecto"
                    else -> if (pin == prefs.pin) { prefs.unlocked = true; null } else "PIN incorrecto"
                }.also { if (it == null) pinDialog = null }
            }
        }
    }
}

/** Categoría del menú de Ajustes de la tele (columna izquierda). */
@Composable
private fun CatItem(label: String, selected: Boolean, onSelect: () -> Unit) {
    Focusable(
        key = "cat:$label",
        shape = RoundedCornerShape(10.dp),
        focusScale = 1f,
        onFocus = { if (com.noirplus.tv.KeyClock.arrowRecently()) onSelect() },
        onClick = onSelect,
    ) { focused ->
        Box(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                .background(if (focused) Color.White else if (selected) Color.White.copy(alpha = 0.10f) else Color.Transparent)
                .padding(horizontal = 14.dp, vertical = 11.dp),
        ) {
            Text(label, color = if (focused) Color.Black else Col.Text, fontSize = 15.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium)
        }
    }
}

@Composable
fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = Color.White,
    unfocusedBorderColor = Col.Surface2,
    focusedTextColor = Col.Text,
    unfocusedTextColor = Col.Text,
    focusedLabelColor = Col.Text,
    unfocusedLabelColor = Col.Sub,
    cursorColor = Col.Text,
)

/** Diálogo de PIN. onDone devuelve un error o null si es correcto. */
@Composable
fun PinDialog(title: String, onCancel: () -> Unit, onDone: (String) -> String?) {
    var pin by remember { mutableStateOf("") }
    var err by remember { mutableStateOf<String?>(null) }
    androidx.activity.compose.BackHandler { onCancel() }
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 360.dp).clip(RoundedCornerShape(16.dp)).background(Col.Surface2).padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(title, color = Col.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            OutlinedTextField(
                value = pin,
                onValueChange = { v -> pin = v.filter { it.isDigit() }.take(4) },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                modifier = Modifier.fillMaxWidth(),
                colors = fieldColors(),
            )
            err?.let { Text(it, color = Col.Error, fontSize = 13.sp) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DialogButton("Aceptar", primary = true, modifier = Modifier.weight(1f)) {
                    err = if (pin.length != 4) "Tienen que ser 4 cifras" else onDone(pin)
                }
                DialogButton("Cancelar", modifier = Modifier.weight(1f)) { onCancel() }
            }
        }
    }
}

/** Ventanita de confirmación (sí/no) con un texto explicativo. */
@Composable
private fun ConfirmDialog(title: String, body: String, confirm: String, onCancel: () -> Unit, onConfirm: () -> Unit) {
    androidx.activity.compose.BackHandler { onCancel() }
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 420.dp).clip(RoundedCornerShape(16.dp)).background(Col.Surface2).padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(title, color = Col.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            Text(body, color = Col.Sub, fontSize = 13.sp, lineHeight = 18.sp)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DialogButton(confirm, primary = true, modifier = Modifier.weight(1f)) { onConfirm() }
                DialogButton("Cancelar", modifier = Modifier.weight(1f)) { onCancel() }
            }
        }
    }
}

/** Ventanita para escribir el nombre con el mando: el teclado se abre solo y «Hecho» guarda. */
@Composable
private fun NameDialog(current: String, title: String = "Tu nombre", maxLen: Int = 30, url: Boolean = false, onCancel: () -> Unit, onSave: (String) -> Unit) {
    var name by remember { mutableStateOf(current) }
    val fr = remember { androidx.compose.ui.focus.FocusRequester() }
    val kb = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    androidx.activity.compose.BackHandler { onCancel() }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(250)
        runCatching { fr.requestFocus() }
        kb?.show()
    }
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 420.dp).clip(RoundedCornerShape(16.dp)).background(Col.Surface2).padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(title, color = Col.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            OutlinedTextField(
                value = name, onValueChange = { name = it.take(maxLen) }, singleLine = true,
                keyboardOptions = if (url) KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = androidx.compose.ui.text.input.ImeAction.Done)
                else KeyboardOptions(capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Words,
                    imeAction = androidx.compose.ui.text.input.ImeAction.Done),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { kb?.hide(); onSave(name.trim()) }),
                modifier = Modifier.fillMaxWidth().focusRequester(fr), colors = fieldColors(),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DialogButton("Guardar", primary = true, modifier = Modifier.weight(1f)) { onSave(name.trim()) }
                DialogButton("Cancelar", modifier = Modifier.weight(1f)) { onCancel() }
            }
        }
    }
}

@Composable
private fun QuickToggle(label: String, k: String) {
    val prefs = Repo.prefs
    val on = remember(prefs.changes.intValue) { prefs.quick(k) }
    ChoiceRow(label, listOf("Botón", "En la ruedita"), if (on) 0 else 1, "q-$k") { prefs.setQuick(k, it == 0) }
}


/** Editar (o crear, con id −1) un perfil: nombre, infantil, usarlo o borrarlo. Va en su propia ventana (el mando se queda dentro). */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun ProfileDialog(id: Int, onClose: () -> Unit) {
    val prefs = Repo.prefs
    val nav = LocalNav.current
    val dims = LocalDims.current
    val cur = prefs.profiles().firstOrNull { it.id == id }
    var name by remember { mutableStateOf(cur?.name?.takeIf { id != 0 || prefs.name.isNotBlank() } ?: "") }
    var kids by remember { mutableStateOf(cur?.kids ?: false) }
    var avatar by remember { mutableStateOf(cur?.avatar ?: "") }
    var mc by remember { mutableStateOf(cur?.myContent ?: false) }
    var confirmDel by remember { mutableStateOf(false) }
    val listFrom = 0  // los perfiles van con la lista del aparato (modelo Netflix): comparten la lista principal
    val nameFr = remember { androidx.compose.ui.focus.FocusRequester() }
    val initFr = remember { androidx.compose.ui.focus.FocusRequester() }
    // Al CREAR un perfil nuevo sí ponemos el foco en el nombre (para escribirlo); al EDITAR uno
    // existente NO, para que no salte el teclado solo. Ahí el foco va al botón Guardar.
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(250)
        runCatching { (if (cur == null) nameFr else initFr).requestFocus() }
    }
    fun save() {
        if (cur == null) {
            // Perfil nuevo: usa la lista del aparato (comparte la principal) y entra en él.
            val newId = prefs.addProfile(name, kids, avatar, listFrom)
            prefs.setMyContent(newId, mc)
            onClose()
            switchProfile(newId)
            nav.reset(Screen.Main)
        } else {
            prefs.updateProfile(id, name, kids); if (avatar != cur.avatar) prefs.setAvatar(id, avatar); prefs.setMyContent(id, mc)
            if (id == prefs.profileId) Memo.clear()
            onClose()
        }
    }
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose) {
        val compact = dims.compact
        Column(
            (if (compact) Modifier.fillMaxWidth() else Modifier.width(460.dp))
                .heightIn(max = 560.dp).clip(RoundedCornerShape(18.dp)).background(Color(0xFF1C1C1F))
                .verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(if (cur == null) "Nuevo perfil" else "Editar perfil", color = Col.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            OutlinedTextField(
                value = name, onValueChange = { name = it.take(20) }, singleLine = true,
                placeholder = { Text("Nombre", color = Col.Sub) },
                keyboardOptions = KeyboardOptions(capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Words,
                    imeAction = androidx.compose.ui.text.input.ImeAction.Done),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { }),
                modifier = Modifier.fillMaxWidth().focusRequester(nameFr), colors = fieldColors(),
            )
            if (id != 0) {
                Text("Perfil infantil", color = Col.Sub, fontSize = 12.sp)
                Toggle(if (kids) "Sí, es infantil" else "No, perfil normal", kids) { kids = !kids }
                if (kids) Text("Sin Adultos, sin carpetas con PIN y sin +18.", color = Col.Sub, fontSize = 11.sp)
            }
            // "Mi contenido" solo se ofrece en aparatos donde está configurado (tu enlace).
            if (prefs.myContentOn && prefs.myContentUrl.isNotBlank()) {
                Text("Mi contenido", color = Col.Sub, fontSize = 12.sp)
                Toggle(if (mc) "Sí, ve «Mi contenido»" else "No lo ve", mc) { mc = !mc }
                Text("Si está en Sí, este perfil ve la pestaña con tus vídeos propios.", color = Col.Sub, fontSize = 11.sp)
            }
            if (cur != null) {
                val hasList = prefs.withProfile(id) { prefs.hasAccount() }
                Text(if (hasList) "Lista configurada en este aparato." else "Este perfil aún no tiene lista en este aparato.",
                    color = if (hasList) Col.Sub else Color(0xFFE8B04F), fontSize = 12.sp)
            }
            Text("Imagen", color = Col.Sub, fontSize = 12.sp)
            androidx.compose.foundation.layout.FlowRow(
                maxItemsInEachRow = if (compact) 5 else 6,
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                (listOf("") + AVATARS.map { it.first }).forEach { a ->
                    Focusable(Modifier, shape = RoundedCornerShape(14.dp), focusScale = 1.08f, onClick = { avatar = a }) { focused ->
                        AvatarTile(a, name.ifBlank { cur?.name ?: "?" }, if (cur?.id != null) cur.id else 7, 52,
                            Modifier.border(if (focused || a == avatar) 3.dp else 0.dp,
                                if (focused) Color.White else if (a == avatar) Color(0xFF4F9DE8) else Color.Transparent, RoundedCornerShape(12.dp)))
                    }
                }
            }
            Spacer(Modifier.height(2.dp))
            val canManage = prefs.profileId == prefs.mainId || prefs.profileId == 0
            val isMainNow = id == prefs.mainId
            if (confirmDel) {
                val hideBase = id == 0
                Text(
                    if (hideBase) "Se quitará este perfil de ESTE aparato. No se borran sus datos y puedes recuperarlo volviéndolo a hacer principal. No afecta a tus otros aparatos."
                    else "Se borrará este perfil y su «Continuar viendo», Mi lista y valoraciones en este aparato. No se puede deshacer. No afecta a la lista ni a tus otros aparatos.",
                    color = Col.Sub, fontSize = 12.sp,
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DialogButton(if (hideBase) "Quitar" else "Borrar", primary = true, modifier = Modifier.weight(1f)) { prefs.deleteProfile(id); Memo.clear(); Repo.rebuild(); onClose() }
                    DialogButton("Cancelar", modifier = Modifier.weight(1f)) { confirmDel = false }
                }
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DialogButton("Guardar", primary = true, modifier = Modifier.weight(1f), focusRequester = initFr) { save() }
                    DialogButton("Cancelar", modifier = Modifier.weight(1f)) { onClose() }
                }
                if (cur != null && id != prefs.profileId) {
                    val hasList = prefs.withProfile(id) { prefs.hasAccount() }
                    DialogButton(if (hasList) "Entrar como este perfil" else "Añadir su lista", modifier = Modifier.fillMaxWidth()) {
                        switchProfile(id); onClose()
                        nav.reset(if (prefs.hasAccount()) Screen.Main else Screen.Setup)
                    }
                }
                // Hacer principal (en este aparato): deja de serlo el actual y pasa a serlo este.
                if (cur != null && !isMainNow && canManage) {
                    DialogButton("Hacer principal", modifier = Modifier.fillMaxWidth()) { prefs.setMainProfile(id); Memo.clear(); Repo.rebuild(); onClose() }
                }
                // Borrar un perfil extra, o quitar el de siempre de este aparato (solo si ya no es el principal).
                if (cur != null && !isMainNow && canManage && (id != 0 || prefs.mainId != 0)) {
                    DialogButton(if (id == 0) "Quitar de este aparato" else "Borrar perfil", modifier = Modifier.fillMaxWidth()) { confirmDel = true }
                }
            }
        }
    }
}

/** Botón de dos opciones: blanco el elegido; con el mando, borde blanco en el que tienes encima. */
@Composable
private fun Toggle(label: String, on: Boolean, onClick: () -> Unit) {
    Focusable(Modifier, shape = RoundedCornerShape(50), focusScale = 1.04f, onClick = onClick) { focused ->
        Text(label, color = if (on) Color.Black else Col.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.background(if (on) Color.White else Color.White.copy(alpha = 0.12f))
                .then(if (focused) Modifier.border(2.dp, if (on) Color.Black.copy(alpha = 0.5f) else Color.White, RoundedCornerShape(50)) else Modifier)
                .padding(horizontal = 22.dp, vertical = 9.dp))
    }
}
