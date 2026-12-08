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


    // ───────── Panel de control: calidad, cuenta, velocidad, ajustes y mensajes ─────────

    /** Calidad de reproducción desde el último aviso (arranque, cortes y errores), para el panel. */
    object Qos {
        private var t0 = 0L; private var started = false; private var lastStall = 0L
        private var plays = 0; private var startSum = 0L; private var stalls = 0; private var errors = 0; private var lastErr = ""
        @Synchronized fun begin() { t0 = System.currentTimeMillis(); started = false }
        @Synchronized fun ready() { if (!started && t0 > 0) { started = true; plays++; startSum += (System.currentTimeMillis() - t0).coerceIn(0, 120_000) } }
        @Synchronized fun stall() { val n = System.currentTimeMillis(); if (started && n - lastStall > 3000) { stalls++; lastStall = n } }
        @Synchronized fun error(code: String) { errors++; lastErr = code.replace(Regex("[^A-Za-z0-9 _.:-]"), "").take(40) }
        @Synchronized fun take(): String {
            if (plays == 0 && stalls == 0 && errors == 0) return ""
            val s = "p=$plays;s=${if (plays > 0) startSum / plays else 0};b=$stalls;e=$errors;x=" + URLEncoder.encode(lastErr, "UTF-8")
            plays = 0; startSum = 0; stalls = 0; errors = 0; lastErr = ""
            return s
        }
    }

    // Caducidad y conexiones de la cuenta (se pregunta al proveedor como mucho cada 30 minutos)
    private var accountTxt = ""
    private var accountAt = 0L
    private suspend fun accountStats(): String {
        if (prefs.type != "xtream" || prefs.user.isBlank()) return ""
        if (accountTxt.isNotEmpty() && System.currentTimeMillis() - accountAt < 30 * 60_000L) return accountTxt
        accountAt = System.currentTimeMillis()
        runCatching {
            val ui = XtreamSource(prefs.server, prefs.user, prefs.pass).login().getJSONObject("user_info")
            accountTxt = "exp=${ui.optString("exp_date").toLongOrNull() ?: 0};max=${ui.optString("max_connections").toIntOrNull() ?: 0}" +
                ";act=${ui.optString("active_cons").toIntOrNull() ?: 0};st=" + URLEncoder.encode(ui.optString("status"), "UTF-8")
        }
        return accountTxt
    }

    // Prueba de velocidad pedida desde el panel: descarga unos segundos de una película desde su servidor
    @Volatile private var speedResult = ""
    @Volatile private var speedDone = ""
    private fun startSpeedTest(id: String) {
        if (id == speedDone) return
        speedDone = id
        pingScope.launch {
            speedResult = runCatching { speedTest(id) }.getOrElse { "$id;err;0" }
            runCatching { check() }
        }
    }
    private suspend fun speedTest(id: String): String = withContext(Dispatchers.IO) {
        if (playing.isNotEmpty()) return@withContext "$id;busy;0"
        val src = Repo.source ?: return@withContext "$id;err;0"
        val t0 = System.currentTimeMillis()
        runCatching { XtreamSource(prefs.server, prefs.user, prefs.pass).login() }
        val ping = System.currentTimeMillis() - t0
        val item = runCatching { src.all(Kind.MOVIE).firstOrNull() }.getOrNull()
            ?: runCatching { src.all(Kind.LIVE).firstOrNull() }.getOrNull() ?: return@withContext "$id;err;$ping"
        val req = Request.Builder().url(src.streamUrl(item)).header("User-Agent", Http.UA).build()
        var bytes = 0L
        val s0 = System.currentTimeMillis()
        Http.client.newCall(req).execute().use { r ->
            val inp = r.body?.byteStream() ?: return@use
            val buf = ByteArray(64 * 1024)
            while (System.currentTimeMillis() - s0 < 7000 && bytes < 60_000_000) { val n = inp.read(buf); if (n < 0) break; bytes += n }
        }
        val secs = (System.currentTimeMillis() - s0).coerceAtLeast(1) / 1000.0
        "$id;" + String.format(java.util.Locale.US, "%.1f", bytes * 8 / secs / 1_000_000) + ";$ping"
    }

    /** Mensaje del panel para enseñar en pantalla. */
    class Msg(val id: String, val text: String)
    val message = mutableStateOf<Msg?>(null)
    private val shownMsgs = HashSet<String>()
    fun ackMessage(m: Msg) {
        message.value = null
        pingScope.launch { runCatching { Http.client.newCall(request("?msgack=" + URLEncoder.encode(m.id, "UTF-8"))).execute().close() } }
    }

    /** Ajustes del reproductor puestos desde el panel para este aparato. */
    private fun applyCfg(cfg: JSONObject?) {
        val buf = cfg?.optString("buffer")?.takeIf { it in listOf("normal", "grande", "max") } ?: "normal"
        if (prefs.bufferLevel != buf) prefs.bufferLevel = buf
        cfg?.optString("live")?.takeIf { it == "ts" || it == "m3u8" }?.let { if (prefs.liveFormat != it) prefs.liveFormat = it }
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
                val qos = Qos.take()
                val acc = accountStats()
                val sentSpeed = speedResult
                val req = Request.Builder().url(URL)
                    .header("X-Noir-Qos", qos)
                    .header("X-Noir-Account", acc)
                    .header("X-Noir-Speed", sentSpeed)
                    .header("User-Agent", "NoirPlus")
                    .header("X-Noir-App", "noirplus-sync-v1")
                    .header("X-Noir-Device", Sync.deviceId)
                    .header("X-Noir-Device-Name", enc(Sync.deviceName))
                    .header("X-Noir-Device-Kind", "windows")
                    .header("X-Noir-User", enc(if (prefs.type == "m3u") "Lista M3U" else prefs.user))
                    .header("X-Noir-Version", com.noirplus.desktop.BuildInfo.DISPLAY)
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
                    if (sentSpeed.isNotEmpty() && speedResult == sentSpeed) speedResult = ""
                    applyCfg(o.optJSONObject("cfg"))
                    // "Mi contenido" controlado desde el panel por aparato (si el panel lo manda, manda el panel)
                    o.optJSONObject("mycontent")?.let { mc ->
                        mc.optString("url").takeIf { it.isNotBlank() }?.let { if (it != prefs.myContentUrl) prefs.myContentUrl = it }
                        val on = mc.optBoolean("on", prefs.myContentOn)
                        if (on != prefs.myContentOn) prefs.myContentOn = on
                    }
                    o.optString("speed").takeIf { it.isNotBlank() }?.let { startSpeedTest(it) }
                    o.optJSONObject("msg")?.let { m ->
                        val id = m.optString("id")
                        if (id.isNotBlank() && shownMsgs.add(id)) message.value = Msg(id, m.optString("text"))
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
