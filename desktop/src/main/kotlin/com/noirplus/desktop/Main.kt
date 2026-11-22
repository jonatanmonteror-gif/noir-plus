@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.noirplus.desktop

import androidx.compose.runtime.*
import androidx.compose.ui.input.key.*
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.*
import coil3.ImageLoader
import coil3.compose.setSingletonImageLoaderFactory
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import com.noirplus.desktop.data.AppDirs
import com.noirplus.desktop.data.Http
import com.noirplus.desktop.data.Repo
import com.noirplus.desktop.ui.App
import com.noirplus.desktop.ui.KeyBus
import com.noirplus.desktop.ui.NoirTheme
import okio.Path.Companion.toOkioPath
import java.io.File

/** Estado de la ventana, accesible desde el reproductor para la pantalla completa. */
val LocalWindowState = staticCompositionLocalOf<WindowState> { error("sin ventana") }

fun main() {
    com.noirplus.desktop.data.Startup.mainAt = System.currentTimeMillis()
    com.noirplus.desktop.data.ErrorLog.install()
    Thread { com.noirplus.desktop.data.Fonts.installForUser() }.start()
    System.setProperty("skiko.renderApi", System.getProperty("skiko.renderApi") ?: "DIRECT3D")
    Repo.rebuild()
    application {
        val changes = com.noirplus.desktop.data.Store.changes.intValue
        val mode = remember(changes) { com.noirplus.desktop.data.Store.windowMode }
        // Cada modo crea su ventana: con barra de título (ventana) o sin ella (pantalla completa)
        key(mode) {
            val state = rememberWindowState(
                placement = WindowPlacement.Maximized,
                // Se abre en el monitor donde estaba la última vez (y no salta al principal al cambiar de modo)
                position = WinScreen.startPosition(),
                size = androidx.compose.ui.unit.DpSize(1440.dp, 900.dp),
            )
            Window(
                onCloseRequest = { com.noirplus.desktop.ui.quitApp() },
                state = state,
                title = "Noir+",
                icon = painterResource("icon.png"),
                undecorated = mode != "window",
                onPreviewKeyEvent = { KeyBus.dispatch(it) },
            ) {
                window.minimumSize = java.awt.Dimension(1000, 640)
                DisposableEffect(window) { WinScreen.attach(window); onDispose { WinScreen.detach(window) } }
                LaunchedEffect(Unit) {
                    if (com.noirplus.desktop.data.Startup.windowAt == 0L) com.noirplus.desktop.data.Startup.windowAt = System.currentTimeMillis()
                }
                setSingletonImageLoaderFactory { ctx ->
                    ImageLoader.Builder(ctx)
                        .components { add(OkHttpNetworkFetcherFactory(callFactory = { Http.client })) }
                        .memoryCache { MemoryCache.Builder().maxSizePercent(ctx, 0.25).build() }
                        .diskCache {
                            DiskCache.Builder().directory(File(AppDirs.root, "img").toOkioPath())
                                .maxSizeBytes(300L * 1024 * 1024).build()
                        }
                        .crossfade(true)
                        .build()
                }
                // Si algo falla dentro de la ventana: se guarda el informe y se avisa en lugar de cerrarse sin más
                val handler = androidx.compose.ui.window.WindowExceptionHandlerFactory { w ->
                    androidx.compose.ui.window.WindowExceptionHandler { e ->
                        com.noirplus.desktop.data.ErrorLog.note("Error en pantalla", e)
                        javax.swing.JOptionPane.showMessageDialog(w,
                            "Noir+ ha tenido un problema y se va a cerrar.\nAl volver a abrirlo podrás copiar el informe para enviarlo.",
                            "Noir+", javax.swing.JOptionPane.WARNING_MESSAGE)
                        kotlin.system.exitProcess(1)
                    }
                }
                CompositionLocalProvider(LocalWindowState provides state, LocalWindowMode provides mode,
                    androidx.compose.ui.window.LocalWindowExceptionHandlerFactory provides handler) {
                    NoirTheme { App() }
                }
            }
        }
    }
}

/** Modo de ventana actual ("full" o "window"). */
val LocalWindowMode = staticCompositionLocalOf { "full" }

/**
 * Monitor de la ventana: recuerda en cuál está Noir+ para abrirse ahí y hace la pantalla
 * completa del reproductor en ese mismo monitor (con varios monitores no salta al principal).
 */
object WinScreen {
    private var awt: java.awt.Frame? = null
    private var saved: java.awt.Rectangle? = null
    private var savedState = java.awt.Frame.NORMAL
    var full by mutableStateOf(false)
        private set

    private val tracker = object : java.awt.event.ComponentAdapter() {
        override fun componentMoved(e: java.awt.event.ComponentEvent) = remember()
        override fun componentResized(e: java.awt.event.ComponentEvent) = remember()
    }

    fun attach(w: java.awt.Frame) { awt = w; full = false; w.addComponentListener(tracker) }
    fun detach(w: java.awt.Frame) { w.removeComponentListener(tracker); if (awt === w) awt = null }

    private fun bounds(): java.awt.Rectangle? = runCatching { awt?.graphicsConfiguration?.bounds }.getOrNull()

    private fun remember() {
        if (full) return
        val b = bounds() ?: return
        val v = "${b.x},${b.y}"
        if (com.noirplus.desktop.data.Store.lastScreen != v) com.noirplus.desktop.data.Store.lastScreen = v
    }

    /** Posición inicial dentro del último monitor usado, si sigue conectado. */
    fun startPosition(): WindowPosition {
        val p = com.noirplus.desktop.data.Store.lastScreen.split(",").mapNotNull { it.trim().toIntOrNull() }
        if (p.size != 2) return WindowPosition.PlatformDefault
        val ok = runCatching {
            java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices
                .any { it.defaultConfiguration.bounds.contains(p[0] + 1, p[1] + 1) }
        }.getOrDefault(false)
        return if (ok) WindowPosition((p[0] + 40).dp, (p[1] + 40).dp) else WindowPosition.PlatformDefault
    }

    /** Pantalla completa en el monitor actual: la ventana ocupa todo ese monitor. */
    fun enterFull() {
        val w = awt ?: return
        if (full) return
        val b = bounds() ?: return
        saved = w.bounds; savedState = w.extendedState
        full = true
        w.extendedState = java.awt.Frame.NORMAL
        w.bounds = b
        w.toFront()
    }

    fun exitFull() {
        val w = awt ?: return
        if (!full) return
        full = false
        saved?.let { w.bounds = it }
        w.extendedState = savedState
    }

    fun toggle() = if (full) exitFull() else enterFull()
}
