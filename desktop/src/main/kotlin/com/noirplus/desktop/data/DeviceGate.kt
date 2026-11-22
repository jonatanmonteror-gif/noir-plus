package com.noirplus.desktop.data

import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder

/**
 * Permiso por aparato: al abrirse, la app pregunta a tu servidor si este aparato puede usar Noir+.
 * Un aparato nuevo se queda esperando hasta que lo apruebes desde el email; uno bloqueado no puede entrar.
 * Si el servidor no responde, un aparato que ya estaba aprobado sigue funcionando (no se bloquea por un fallo de internet).
 */
object DeviceGate {
    private const val URL = "https://jonatanmontero.es/noir/gate.php"

    enum class State { CHECKING, ALLOWED, PENDING, BLOCKED, OFFLINE }

    private val prefs get() = Store
    val state = mutableStateOf(if (Store.bool("gateOk", false)) State.ALLOWED else State.CHECKING)

    /** Al arrancar: los aparatos que ya usaban la app antes de los permisos se aprueban solos (una sola vez). */
    private var inited = false
    fun init() {
        if (inited) return
        inited = true
        if (!prefs.has("gateLegacy")) prefs.putBool("gateLegacy", prefs.accessOk)
        state.value = if (prefs.bool("gateOk", false)) State.ALLOWED else State.CHECKING
    }

    suspend fun check() {
        // La prueba de arranque de GitHub (al compilar) no se apunta como aparato
        if (System.getenv("GITHUB_ACTIONS") == "true") return
        val r = withContext(Dispatchers.IO) {
            runCatching {
                fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
                val req = Request.Builder().url(URL)
                    .header("User-Agent", "NoirPlus")
                    .header("X-Noir-App", "noirplus-sync-v1")
                    .header("X-Noir-Device", Sync.deviceId)
                    .header("X-Noir-Device-Name", enc(Sync.deviceName))
                    .header("X-Noir-Device-Kind", "windows")
                    .header("X-Noir-User", enc(if (prefs.type == "m3u") "Lista M3U" else prefs.user))
                    .header("X-Noir-Version", com.noirplus.desktop.BuildInfo.DISPLAY)
                    .header("X-Noir-Legacy", if (prefs.bool("gateLegacy", false)) "1" else "0")
                    .build()
                Http.client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) error("servidor ${resp.code}")
                    JSONObject(resp.body?.string() ?: "{}").optString("status")
                }
            }
        }
        val s = r.getOrNull()
        state.value = when (s) {
            "allowed" -> { prefs.putBool("gateOk", true); State.ALLOWED }
            "blocked" -> { prefs.putBool("gateOk", false); State.BLOCKED }
            "pending" -> { prefs.putBool("gateOk", false); State.PENDING }
            // Sin respuesta: si ya estaba aprobado, sigue entrando
            else -> if (prefs.bool("gateOk", false)) State.ALLOWED else State.OFFLINE
        }
    }
}
