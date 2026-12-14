package com.noirplus.tv.data

import android.os.Build
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.UUID

/**
 * Sincronización con tu propio servidor (sync.php en tu hosting):
 * «Continuar viendo», Mi lista, valoraciones y algunos ajustes, entre tele, móvil y Windows con la misma cuenta.
 */
object Sync {
    /** Dirección por defecto del servidor (vacía: hay que escribirla en Ajustes). */
    const val DEFAULT_URL = "https://jonatanmontero.es/noir/sync.php"

    data class Device(val id: String, val name: String, val kind: String, val seen: Long, val blocked: Boolean)

    /** Estado para la pantalla de Ajustes. */
    val status = mutableStateOf<String?>(null)
    val devices = mutableStateOf<List<Device>>(emptyList())
    val blocked = mutableStateOf(false)
    val version = mutableIntStateOf(0)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main + CoroutineExceptionHandler { _, t -> ErrorLog.note("sync", t) })
    private val lock = Mutex()
    private var pending: Job? = null
    private val pendingDevices = JSONObject()

    private val prefs get() = Repo.prefs

    // ---------- Preferencias ----------
    val url: String get() = prefs.str("syncUrl", DEFAULT_URL).trim().ifBlank { DEFAULT_URL }
    var enabled: Boolean
        get() = prefs.bool("syncOn", true)
        set(v) { prefs.putBool("syncOn", v); if (v) request(0) }

    fun section(sec: String): Boolean = prefs.bool("sync_$sec", true)
    fun setSection(sec: String, v: Boolean) { prefs.putBool("sync_$sec", v); if (v) request(0) }

    val deviceId: String
        get() = prefs.str("syncDevice").ifEmpty { UUID.randomUUID().toString().also { prefs.putStr("syncDevice", it) } }

    val kind: String get() = if (prefs.isTv) "tv" else "movil"

    var deviceName: String
        get() = prefs.str("syncName").ifBlank { if (prefs.isTv) "Tele" else listOf(Build.MANUFACTURER.replaceFirstChar { it.uppercase() }, Build.MODEL).distinct().joinToString(" ").take(40) }
        set(v) { prefs.putStr("syncName", v.trim().take(40)); request(0) }

    fun setUrl(v: String) {
        var u = v.trim()
        if (u.isNotEmpty() && !u.startsWith("http")) u = "https://$u"
        if (u.isNotEmpty() && !u.endsWith(".php")) u = u.trimEnd('/') + "/noir-sync/sync.php"
        prefs.putStr("syncUrl", u)
        request(0)
    }

    /** Se sincronizan todos los perfiles (y la lista de perfiles), sea cual sea el que está en uso. */
    fun active(): Boolean = enabled && url.isNotEmpty() && identity() != null

    private fun identity() = SyncCore.identity(prefs.type, prefs.syncServer, prefs.user, prefs.pass, prefs.m3u)

    // ---------- Datos locales ----------
    private val local = object : SyncLocal {
        override fun snapshot(section: String): Map<String, Pair<JSONObject, Long?>> = when (section) {
            // Perfil principal: claves de siempre. Los demás: «p<n>~clave».
            "progress" -> perProfile { prefs.history().associate { it.key to (it.toJson() to it.time) } }
            "favs" -> perProfile { prefs.favorites().associate { it.key to (it.toJson() to null) } }
            "ratings" -> perProfile { prefs.ratings().associate { it.key to (it.toJson() to it.time) } }
            "watched" -> perProfile { prefs.watched().associate { it to (JSONObject().put("k", it) to null) } }
            "settings" -> {
                val m = mutableMapOf<String, Pair<JSONObject, Long?>>()
                fun add(k: String, v: Any) { m[k] = Pair(JSONObject().put("v", v), null) }
                // Perfiles: uno por clave, para que crear uno en la tele y otro en el móvil no se pisen.
                // NO se envían lápidas: borrar un perfil es local de cada aparato y nunca borra en otros.
                // syncProfiles() SIEMPRE incluye el id 0 aunque esté oculto aquí, para no borrarlo en otros aparatos.
                prefs.syncProfiles().forEach { p ->
                    m["prof:${p.id}"] = Pair(JSONObject().put("name", if (p.id == 0) prefs.name else p.name).put("kids", p.kids).put("avatar", p.avatar).put("listFrom", p.listFrom).put("mc", p.myContent), null)
                }
                // "Mi contenido" va con la lista: se sincroniza siempre (no depende del interruptor de ajustes).
                // Solo lo envía quien lo tiene puesto, para que un aparato en blanco no borre el enlace de los demás.
                if (prefs.myContentUrl.isNotBlank()) {
                    add("mcUrl", prefs.myContentUrl)
                    add("mcOn", prefs.myContentOn)
                }
                if (section("settings")) {
                    if (prefs.has("defaultSort")) add("sort", prefs.str("defaultSort"))
                    if (prefs.has("autoNext")) add("autoNext", prefs.autoNext)
                    if (prefs.has("hiddenCats")) add("hidden", JSONArray(prefs.hidden.sorted()))
                    if (prefs.has("lockedCats")) add("locked", JSONArray(prefs.locked.sorted()))
                    if (prefs.has("pin")) add("pin", prefs.pin)
                }
                // Lo que no se usa aquí (o con la opción apagada) se devuelve tal cual llegó: nunca se borra del servidor
                val raw = runCatching { JSONObject(prefs.str("syncSettingsRaw", "{}")) }.getOrDefault(JSONObject())
                val known = setOf("sort", "autoNext", "hidden", "locked", "pin", "mcUrl", "mcOn")
                for (k in raw.keys()) if (!m.containsKey(k) && !k.startsWith("prof:") && !(section("settings") && k in known)) raw.optJSONObject(k)?.let { m[k] = Pair(it, null) }
                m
            }
            else -> emptyMap()
        }

        override fun apply(section: String, items: List<Pair<String, JSONObject>>) {
            when (section) {
                "progress" -> applyPerProfile(items) { prefs.replaceHistory(it.map { p -> Progress.fromJson(p) }) }
                "favs" -> applyPerProfile(items) { prefs.replaceFavorites(it.map { p -> Item.fromJson(p) }) }
                "ratings" -> applyPerProfile(items) { prefs.replaceRatings(it.map { p -> Rating.fromJson(p) }) }
                "watched" -> applyPerProfile(items) { prefs.replaceWatched(it.map { p -> p.optString("k") }) }
                "settings" -> {
                    val profs = items.filter { it.first.startsWith("prof:") }
                    if (profs.isNotEmpty()) {
                        profs.firstOrNull { it.first == "prof:0" }?.second?.let { o ->
                            o.optString("name").let { n -> if (n != prefs.name) prefs.name = n }
                            o.optString("avatar").let { a -> if (a != prefs.mainAvatar) prefs.mainAvatar = a }
                            if (o.has("mc")) o.optBoolean("mc", prefs.mainMyContent).let { v -> if (v != prefs.mainMyContent) prefs.mainMyContent = v }
                        }
                        // Las lápidas que lleguen de otros aparatos se IGNORAN: nunca borran un perfil local.
                        prefs.replaceProfiles(profs.mapNotNull { (k, o) ->
                            val id = k.removePrefix("prof:").toIntOrNull()?.takeIf { it > 0 } ?: return@mapNotNull null
                            if (o.optBoolean("deleted")) return@mapNotNull null
                            Prefs.Profile(id, o.optString("name").ifBlank { "Perfil" }, o.optBoolean("kids"), o.optString("avatar"), o.optInt("listFrom", -1), o.optBoolean("mc", false))
                        })
                    }
                    val raw = JSONObject()
                    for ((k, o) in items) if (!k.startsWith("prof:")) raw.put(k, o)
                    prefs.putStr("syncSettingsRaw", raw.toString())
                    // "Mi contenido" (enlace y on/off) va con la lista: se aplica siempre.
                    for ((k, o) in items) when (k) {
                        "mcUrl" -> o.optString("v").let { if (it != prefs.myContentUrl) prefs.myContentUrl = it }
                        "mcOn" -> o.optBoolean("v").let { if (it != prefs.myContentOn) prefs.myContentOn = it }
                    }
                    if (section("settings")) for ((k, o) in items) {
                    fun set(a: JSONArray?) = (0 until (a?.length() ?: 0)).map { a!!.optString(it) }.toSet()
                    when (k) {
                        "sort" -> o.optString("v").takeIf { it.isNotEmpty() }?.let { prefs.putStr("defaultSort", it) }
                        "autoNext" -> prefs.autoNext = o.optBoolean("v", true)
                        "hidden" -> prefs.putStrSet("hiddenCats", set(o.optJSONArray("v")))
                        "locked" -> prefs.putStrSet("lockedCats", set(o.optJSONArray("v")))
                        "pin" -> o.optString("v").let { if (it.isEmpty() || it.length == 4) prefs.pin = it }
                    }
                    }
                }
            }
        }
    }

    private fun perProfile(read: () -> Map<String, Pair<JSONObject, Long?>>): Map<String, Pair<JSONObject, Long?>> {
        val out = LinkedHashMap<String, Pair<JSONObject, Long?>>()
        for (p in prefs.profiles()) {
            val m = prefs.withProfile(p.id) { read() }
            for ((k, v) in m) out[if (p.id == 0) k else "p${p.id}~$k"] = v
        }
        return out
    }

    /** Reparte por perfil lo que llega (en orden) y lo guarda en cada uno. */
    private fun applyPerProfile(items: List<Pair<String, JSONObject>>, write: (List<JSONObject>) -> Unit) {
        val by = LinkedHashMap<Int, MutableList<JSONObject>>()
        for ((k, v) in items) {
            val id = if (k.startsWith("p") && k.contains('~')) k.substring(1, k.indexOf('~')).toIntOrNull() ?: continue else 0
            by.getOrPut(id) { mutableListOf() } += v
        }
        for (p in prefs.profiles()) prefs.withProfile(p.id) { write(by[p.id] ?: emptyList()) }
    }

    // ---------- Aparatos ----------
    fun setBlocked(id: String, block: Boolean) {
        pendingDevices.put(id, JSONObject().put("t", System.currentTimeMillis()).put("blocked", block))
        devices.value = devices.value.map { if (it.id == id) it.copy(blocked = block) else it }
        request(0)
    }

    // ---------- Sincronizar ----------
    /** Pide sincronizar dentro de un momento (varias peticiones seguidas se juntan en una). */
    fun request(delayMs: Long = 1500) {
        if (!active()) {
            if (enabled && url.isEmpty()) status.value = "Falta la dirección del servidor"
            return
        }
        pending?.cancel()
        pending = scope.launch {
            delay(delayMs)
            runCatching { syncNow() }.onFailure {
                status.value = "No se pudo sincronizar: ${it.message ?: "sin conexión"}"
            }
        }
    }

    private suspend fun syncNow() = lock.withLock {
        val (id, token) = identity() ?: return@withLock
        // Los perfiles viajan en «settings»: esa sección va siempre (con la opción apagada solo lleva los perfiles)
        val sections = SyncCore.ALL.filter { section(it) || it == "settings" }
        val state = runCatching { JSONObject(prefs.str("syncState", "{}")) }.getOrDefault(JSONObject())
        val out = SyncCore.buildOutgoing(local, sections, state, System.currentTimeMillis())
        val devChanges = JSONObject(pendingDevices.toString())
        if (devChanges.length() > 0) out.body.put("devices", devChanges)
        status.value = "Sincronizando…"

        val target = url
        val resp = withContext(Dispatchers.IO) {
            val req = Request.Builder().url(target)
                .header("User-Agent", "NoirPlus")
                .header("X-Noir-App", "noirplus-sync-v1")
                .header("X-Noir-Id", id)
                .header("X-Noir-Token", token)
                .header("X-Noir-Device", deviceId)
                .header("X-Noir-Device-Name", URLEncoder.encode(deviceName, "UTF-8").replace("+", "%20"))
                .header("X-Noir-Device-Kind", kind)
                .post(out.body.toString().toRequestBody("application/json".toMediaType()))
                .build()
            Http.client.newCall(req).execute().use { r ->
                val txt = r.body?.string() ?: ""
                if (r.code == 401) throw IllegalStateException("la cuenta está ligada a otra contraseña")
                if (!r.isSuccessful) throw IllegalStateException("el servidor respondió ${r.code}")
                JSONObject(txt)
            }
        }
        for (k in devChanges.keys()) pendingDevices.remove(k)

        val isBlocked = resp.optBoolean("blocked")
        blocked.value = isBlocked
        val dev = resp.optJSONObject("devices") ?: JSONObject()
        devices.value = dev.keys().asSequence().mapNotNull { k ->
            val o = dev.optJSONObject(k) ?: return@mapNotNull null
            Device(k, o.optString("name", "Aparato"), o.optString("kind"), o.optLong("seen") * 1000, o.optBoolean("blocked"))
        }.sortedByDescending { it.seen }.toList()

        if (!isBlocked) {
            val newState = SyncCore.applyIncoming(local, sections, resp, state, out)
            // Las secciones desactivadas conservan su estado anterior
            for (k in state.keys()) if (!newState.has(k)) newState.put(k, state.get(k))
            prefs.putStr("syncState", newState.toString())
            status.value = "Sincronizado " + java.text.SimpleDateFormat("HH:mm", java.util.Locale("es", "ES")).format(java.util.Date())
        } else {
            status.value = "Este aparato está excluido. Vuelve a incluirlo desde otro aparato."
        }
        version.intValue = version.intValue + 1
    }
}
