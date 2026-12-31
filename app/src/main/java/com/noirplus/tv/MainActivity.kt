package com.noirplus.tv

import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.noirplus.tv.data.Repo
import com.noirplus.tv.ui.App

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Repo.init(this)
        com.noirplus.tv.data.DeviceGate.init()
        // En el móvil la app va en vertical; el reproductor pasa a horizontal al ver y vuelve a vertical al salir.
        if (!com.noirplus.tv.ui.isTvDevice(this) && resources.configuration.smallestScreenWidthDp < 600) {
            requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
        hideSystemBars()
        if (savedInstanceState == null) takePlayKey(intent)
        setContent { App() }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        takePlayKey(intent)
    }

    /** Abierta desde «Continuar viendo» de la pantalla de inicio de la tele. */
    private fun takePlayKey(i: android.content.Intent?) {
        i?.getStringExtra(com.noirplus.tv.data.WatchNext.EXTRA_KEY)?.let { pendingPlay.value = it }
    }

    private var stoppedAt = 0L

    override fun onStop() {
        super.onStop()
        stoppedAt = System.currentTimeMillis()
        com.noirplus.tv.data.DeviceGate.foreground = false
        com.noirplus.tv.data.WatchNext.sync(this)
        com.noirplus.tv.data.Sync.request(0)
    }

    override fun onDestroy() {
        com.noirplus.tv.ui.Mini.close()
        super.onDestroy()
    }

    override fun onStart() {
        super.onStart()
        Repo.resumeCount.intValue = Repo.resumeCount.intValue + 1
        com.noirplus.tv.data.DeviceGate.foreground = true
        // La app no se cerró mientras estabas fuera: no hace falta el punto de vuelta
        if (stoppedAt > 0) com.noirplus.tv.ui.ResumePoint.clear()
        com.noirplus.tv.data.Sync.request(300)
        // Si la app vuelve tras más de 4 horas en segundo plano, saludo de nuevo y listas frescas.
        if (stoppedAt > 0 && System.currentTimeMillis() - stoppedAt > 4 * 3600_000L) {
            Repo.welcomeRequest.intValue = Repo.welcomeRequest.intValue + 1
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    /** Pantalla completa: oculta la barra de navegación y la de estado (se muestran deslizando desde el borde). */
    private fun hideSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    private var lastRepeatAt = 0L

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && event.keyCode in arrowKeys) KeyClock.last = android.os.SystemClock.uptimeMillis()
        val handler = keyHandler
        if (handler != null && handler(event)) return true
        if (handler == null && miniKey(event)) return true
        // Al mantener pulsada una flecha, el mando repite muy rápido y las filas se quedaban
        // "moviéndose solas" después de soltar. Se deja pasar como mucho un paso cada 130 ms.
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount > 0 && event.keyCode in arrowKeys) {
            val now = android.os.SystemClock.uptimeMillis()
            if (now - lastRepeatAt < 110) return true
            lastRepeatAt = now
        }
        return super.dispatchKeyEvent(event)
    }

    /** Con un vídeo en pequeño: Atrás mantenido lo cierra, y los botones de pausa y parar del mando van a él. */
    private var eatBack = false
    private fun miniKey(ev: KeyEvent): Boolean {
        val down = ev.action == KeyEvent.ACTION_DOWN
        if (ev.keyCode == KeyEvent.KEYCODE_BACK && eatBack) { if (!down) eatBack = false; return true }
        val mini = com.noirplus.tv.ui.Mini
        if (!mini.active) return false
        when (ev.keyCode) {
            KeyEvent.KEYCODE_BACK -> if (down && ev.repeatCount > 0) { eatBack = true; mini.close(); return true }
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE -> { if (down && ev.repeatCount == 0) mini.toggle(); return true }
            KeyEvent.KEYCODE_MEDIA_STOP -> { if (down) mini.close(); return true }
        }
        return false
    }

    private val arrowKeys = setOf(
        KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
    )

    companion object {
        /** El reproductor lo usa para capturar el mando (cambiar de canal, avanzar, etc.). */
        var keyHandler: ((KeyEvent) -> Boolean)? = null
        /** Clave de «Continuar viendo» que se ha pedido abrir desde fuera de la app. */
        val pendingPlay = androidx.compose.runtime.mutableStateOf<String?>(null)
    }
}

/** Cuándo se pulsó por última vez una flecha del mando (para distinguir el foco que mueves tú del que cae solo). */
object KeyClock {
    @Volatile var last = 0L
    fun arrowRecently(): Boolean = android.os.SystemClock.uptimeMillis() - last < 500
}
