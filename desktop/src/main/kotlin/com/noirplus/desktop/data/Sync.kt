package com.noirplus.desktop.data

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
import kotlinx.coroutines.swing.Swing
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.net.URLEncoder
import java.util.UUID

/**
 * Sincronización con tu propio servidor (sync.php en tu hosting): «Continuar viendo» y Mi lista
 * entre Windows, la tele y el móvil con la misma cuenta.
 */
object Sync {
    const val DEFAULT_URL = "https://jonatanmontero.es/noir/sync.php"
    /** En Windows no hay valoraciones ni carpetas ocultas: solo se comparte lo que existe aquí. */
    /** «settings» va primero: trae la lista de perfiles antes que sus datos (aquí solo se usan los perfiles). */
    val SECTIONS = listOf("settings", "progress", "favs", "watched")

    data class Device(val id: String, val name: String, val kind: String, val seen: Long, val blocked: Boolean)

    val status = mutableStateOf<String?>(null)
    val devices = mutableStateOf<List<Device>>(emptyList())
    val blocked = mutableStateOf(false)
    val version = mutableIntStateOf(0)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Swing + CoroutineExceptionHandler { _, t -> ErrorLog.note("sync", t) })
    private val lock = Mutex()
    private var pending: Job? = null
    private val pendingDevices = JSONObject()

    val url: String get() = Store.str("syncUrl", DEFAULT_URL).trim().ifBlank { DEFAULT_URL }
    var enabled: Boolean
        get() = Store.bool("syncOn", true)
        set(v) { Store.putBool("syncOn", v); if (v) request(0) }

    fun section(sec: String): Boolean = Store.bool("sync_$sec", true)
    fun setSection(sec: String, v: Boolean) { Store.putBool("sync_$sec", v); if (v) request(0) }

    val deviceId: String
        get() = Store.str("syncDevice").ifEmpty { UUID.randomUUID().toString().also { Store.putStr("syncDevice", it) } }

    var deviceName: String
        get() = Store.str("syncName").ifBlank { (System.getenv("COMPUTERNAME") ?: "PC").lowercase().replaceFirstChar { it.uppercase() }.take(40) }
        set(v) { Store.putStr("syncName", v.trim().take(40)); request(0) }

    fun setUrl(v: String) {
        var u = v.trim()
        if (u.isNotEmpty() && !u.startsWith("http")) u = "https://$u"
        if (u.isNotEmpty() && !u.endsWith(".php")) u = u.trimEnd('/') + "/noir-sync/sync.php"
        Store.putStr("syncUrl", u)
        request(0)
    }

    private fun identity() = SyncCore.identity(Store.type, Store.syncServer, Store.user, Store.pass, Store.m3u)
    /** Se sincronizan todos los perfiles (y la lista de perfiles), sea cual sea el que está en uso. */
    fun active(): Boolean = enabled && url.isNotEmpty() && identity() != null

    private val local = object : SyncLocal {
        override fun snapshot(section: String): Map<String, Pair<JSONObject, Long?>> = when (section) {
            // Perfil principal: claves de siempre. Los demás: «p<n>~clave».
            "progress" -> perProfile { Store.history().associate { it.key to (it.toJson() to it.time) } }
            "favs" -> perProfile { Store.favorites().associate { it.key to (it.toJson() to null) } }
            "watched" -> perProfile { Store.watched().associate { it to (JSONObject().put("k", it) to null) } }
            "settings" -> {
                val m = mutableMapOf<String, Pair<JSONObject, Long?>>()
                Store.profiles().forEach { p ->
                    m["prof:${p.id}"] = Pair(JSONObject().put("name", if (p.id == 0) Store.name else p.name).put("kids", p.kids).put("avatar", p.avatar).put("listFrom", p.listFrom).put("mc", p.myContent), null)
                }
                // Los ajustes de la tele y el móvil se devuelven tal cual llegaron: nunca se borran del servidor
                val raw = runCatching { JSONObject(Store.str("syncSettingsRaw", "{}")) }.getOrDefault(JSONObject())
                for (k in raw.keys()) if (!k.startsWith("prof:")) raw.optJSONObject(k)?.let { m[k] = Pair(it, null) }
                // "Mi contenido" va con la lista: solo lo envía quien lo tiene puesto (no borra el de los demás).
                if (Store.myContentUrl.isNotBlank()) {
                    m["mcUrl"] = Pair(JSONObject().put("v", Store.myContentUrl), null)
                    m["mcOn"] = Pair(JSONObject().put("v", Store.myContentOn), null)
                }
                m
            }
            else -> emptyMap()
        }

        override fun apply(section: String, items: List<Pair<String, JSONObject>>) {
            when (section) {
                "progress" -> applyPerProfile(items) { Store.replaceHistory(it.map { p -> Progress.fromJson(p) }) }
                "favs" -> applyPerProfile(items) { Store.replaceFavorites(it.map { p -> Item.fromJson(p) }) }
                "watched" -> applyPerProfile(items) { Store.replaceWatched(it.map { p -> p.optString("k") }) }
                "settings" -> {
                    val raw = JSONObject()
                    for ((k, o) in items) if (!k.startsWith("prof:")) raw.put(k, o)
                    Store.putStr("syncSettingsRaw", raw.toString())
                    // "Mi contenido" (enlace y on/off) va con la lista: se aplica siempre.
                    for ((k, o) in items) when (k) {
                        "mcUrl" -> o.optString("v").let { if (it != Store.myContentUrl) Store.myContentUrl = it }
                        "mcOn" -> o.optBoolean("v").let { if (it != Store.myContentOn) Store.myContentOn = it }
                    }
                    val profs = items.filter { it.first.startsWith("prof:") }
                    if (profs.isNotEmpty()) {
                        profs.firstOrNull { it.first == "prof:0" }?.second?.let { o ->
                            o.optString("name").let { n -> if (n != Store.name) Store.name = n }
                            o.optString("avatar").let { a -> if (a != Store.mainAvatar) Store.mainAvatar = a }
                            if (o.has("mc")) o.optBoolean("mc", Store.mainMyContent).let { v -> if (v != Store.mainMyContent) Store.mainMyContent = v }
                        }
                        Store.replaceProfiles(profs.mapNotNull { (k, o) ->
                            val id = k.removePrefix("prof:").toIntOrNull()?.takeIf { it > 0 } ?: return@mapNotNull null
                            Store.Profile(id, o.optString("name").ifBlank { "Perfil" }, o.optBoolean("kids"), o.optString("avatar"), o.optInt("listFrom", -1), o.optBoolean("mc", false))
                        })
                    }
                }
            }
        }
    }

    private fun perProfile(read: () -> Map<String, Pair<JSONObject, Long?>>): Map<String, Pair<JSONObject, Long?>> {
        val out = LinkedHashMap<String, Pair<JSONObject, Long?>>()
        for (p in Store.profiles()) {
            val m = Store.withProfile(p.id) { read() }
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
        for (p in Store.profiles()) Store.withProfile(p.id) { write(by[p.id] ?: emptyList()) }
    }

    fun setBlocked(id: String, block: Boolean) {
        pendingDevices.put(id, JSONObject().put("t", System.currentTimeMillis()).put("blocked", block))
        devices.value = devices.value.map { if (it.id == id) it.copy(blocked = block) else it }
        request(0)
    }

    fun request(delayMs: Long = 1500) {
        if (!active()) {
            if (enabled && url.isEmpty()) status.value = "Falta la dirección del servidor"
            return
        }
        pending?.cancel()
        pending = scope.launch {
            delay(delayMs)
            runCatching { syncNow() }.onFailure { status.value = "No se pudo sincronizar: ${it.message ?: "sin conexión"}" }
        }
    }

    /** Sincroniza ya y espera a que termine (como mucho [timeoutMs]); para antes de cerrar. */
    fun flush(timeoutMs: Long) {
        if (!active()) return
        pending?.cancel()
        runCatching {
            kotlinx.coroutines.runBlocking {
                kotlinx.coroutines.withTimeoutOrNull(timeoutMs) { syncNow() }
            }
        }
    }

    private suspend fun syncNow() = lock.withLock {
        val (id, token) = identity() ?: return@withLock
        val sections = SECTIONS.filter { section(it) || it == "settings" }
        val state = runCatching { JSONObject(Store.str("syncState", "{}")) }.getOrDefault(JSONObject())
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
                .header("X-Noir-Device-Kind", "windows")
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
            for (k in state.keys()) if (!newState.has(k)) newState.put(k, state.get(k))
            Store.putStr("syncState", newState.toString())
            status.value = "Sincronizado " + java.text.SimpleDateFormat("HH:mm").format(java.util.Date())
        } else {
            status.value = "Este aparato está excluido. Vuelve a incluirlo desde otro aparato."
        }
        version.intValue = version.intValue + 1
    }
}
