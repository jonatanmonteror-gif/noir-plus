package com.noirplus.desktop.data

import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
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
    /** Este aparato es de desarrollador: puede ver y dar permisos desde la app. */
    val admin = mutableStateOf(false)
    /** Aparatos esperando permiso (solo para el desarrollador). */
    val pending = mutableStateOf(0)

    class Dev(val id: String, val name: String, val kind: String, val user: String, val status: String, val admin: Boolean,
              val me: Boolean, val place: String, val isp: String, val hosting: Boolean, val ip: String, val ver: String,
              val first: Long, val seen: Long)

    private fun request(query: String): okhttp3.Request {
        fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
        return Request.Builder().url(URL + query)
            .header("User-Agent", "NoirPlus")
            .header("X-Noir-App", "noirplus-sync-v1")
            .header("X-Noir-Device", Sync.deviceId)
            .header("X-Noir-Device-Name", enc(Sync.deviceName))
            .build()
    }

    /** Desarrollador: todos los aparatos (los que esperan, primero). [set] = (aparato, "allowed"|"blocked") para cambiar uno. */
    suspend fun devices(set: Pair<String, String>? = null): List<Dev>? = withContext(Dispatchers.IO) {
        runCatching {
            val q = if (set == null) "?api=list" else "?api=set&d=" + URLEncoder.encode(set.first, "UTF-8") + "&s=" + set.second
            Http.client.newCall(request(q)).execute().use { r ->
                if (!r.isSuccessful) return@use null
                val a = JSONObject(r.body?.string() ?: "{}").optJSONArray("devices") ?: return@use null
                (0 until a.length()).mapNotNull { i -> a.optJSONObject(i) }.map { o ->
                    Dev(o.optString("id"), o.optString("name"), o.optString("kind"), o.optString("user"), o.optString("status"),
                        o.optBoolean("admin"), o.optBoolean("me"), o.optString("place"), o.optString("isp"), o.optBoolean("hosting"),
                        o.optString("ip"), o.optString("ver"), o.optLong("first") * 1000, o.optLong("seen") * 1000)
                }
            }
        }.getOrNull()?.also { l -> pending.value = l.count { it.status == "pending" } }
    }

    val state = mutableStateOf(if (Store.bool("gateOk", false)) State.ALLOWED else State.CHECKING)

    /** La app está a la vista (en la tele/móvil: no en segundo plano). */
    @Volatile var foreground = true
    /** Qué se está reproduciendo ahora: "Directo", "Película", "Serie" o "" (para «Viendo ahora» del panel). */
    @Volatile var playing = ""
    /** Título de lo que se reproduce (para «Viendo ahora» del panel). */
    @Volatile var title = ""

    private val pingScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)
    /** Avisa al panel ya mismo (al empezar o dejar de reproducir). */
    fun reportPlaying(kind: String, what: String) {
        playing = kind; title = what.take(90)
        pingScope.launch { runCatching { check() } }
    }

    /** Cuenta del proveedor enviada desde el panel: el aparato pide confirmación antes de activarla. */
    class Offer(val id: String, val server: String, val user: String, val pass: String)
    val offer = mutableStateOf<Offer?>(null)

    /** Avisa al panel de que la cuenta se ha activado ([ok]) o se ha rechazado. */
    suspend fun answerOffer(o: Offer, ok: Boolean) {
        offer.value = null
        withContext(Dispatchers.IO) {
            runCatching {
                val q = "?offer=" + (if (ok) "ok" else "no") + "&id=" + URLEncoder.encode(o.id, "UTF-8")
                Http.client.newCall(request(q)).execute().close()
            }
        }
    }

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
                    .header("X-Noir-Playing", playing)
                    .header("X-Noir-Title", enc(if (playing.isEmpty()) "" else title))
                    // Solo la dirección del servidor en uso (sin usuario ni contraseña), para verlo en el panel
                    .header("X-Noir-Server", enc(if (prefs.type == "xtream") runCatching { java.net.URI(normalizeServer(prefs.server)).let { u -> u.scheme + "://" + u.host + (if (u.port > 0) ":" + u.port else "") } }.getOrDefault("") else ""))
                    .header("X-Noir-Legacy", if (prefs.bool("gateLegacy", false)) "1" else "0")
                    .build()
                Http.client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) error("servidor ${resp.code}")
                    val o = JSONObject(resp.body?.string() ?: "{}")
                    admin.value = o.optBoolean("admin")
                    pending.value = o.optInt("pending")
                    // Servidores del proveedor guardados en el panel (para cambiar solo si uno deja de ir)
                    o.optJSONArray("servers")?.let { a ->
                        val list = (0 until a.length()).map { a.optString(it) }.filter { it.isNotBlank() }
                        if (list.isNotEmpty() && list != Store.servers) Store.servers = list
                    }
                    // Servidor recomendado por el panel (el primero de la lista que funciona): la app se pasa sola
                    o.optString("preferred").takeIf { it.isNotBlank() }?.let { pref ->
                        pingScope.launch { runCatching { Repo.followPreferred(pref) } }
                    }
                    offer.value = o.optJSONObject("offer")?.let { f ->
                        Offer(f.optString("id"), f.optString("server"), f.optString("user"), f.optString("pass"))
                            .takeIf { it.id.isNotBlank() && it.server.isNotBlank() && it.user.isNotBlank() }
                    }
                    o.optString("status")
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
