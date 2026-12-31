package com.noirplus.desktop.data

import androidx.compose.runtime.mutableIntStateOf
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Dónde vive todo lo de Noir+ en el PC: %APPDATA%\NoirPlus */
object AppDirs {
    val root: File by lazy {
        val base = System.getenv("APPDATA")?.let { File(it) } ?: File(System.getProperty("user.home"), ".noirplus")
        File(base, "NoirPlus").apply { mkdirs() }
    }
}

/** Lo visto a medias, para "Continuar viendo". */
data class Progress(
    val key: String,
    val title: String,
    val image: String?,
    val url: String,
    val position: Long,
    val duration: Long,
    val time: Long,
    val parent: String? = null,
) {
    val fraction: Float get() = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f

    fun toJson(): JSONObject = JSONObject()
        .put("key", key).put("title", title).put("image", image ?: "").put("url", url)
        .put("pos", position).put("dur", duration).put("time", time).put("parent", parent ?: "")

    companion object {
        fun fromJson(o: JSONObject) = Progress(
            o.optString("key"), o.optString("title"), o.str("image"), o.optString("url"),
            o.optLong("pos"), o.optLong("dur"), o.optLong("time"), o.str("parent"),
        )
    }
}

/**
 * Ajustes y datos de la app guardados en un archivo JSON del PC (no en el código).
 * Cada cambio sube [changes] para que la interfaz se refresque.
 */
object Store {
    private val file = File(AppDirs.root, "settings.json")
    private var o: JSONObject = runCatching { JSONObject(file.readText()) }.getOrDefault(JSONObject())
    val changes = mutableIntStateOf(0)

    @Synchronized
    private fun save() {
        runCatching {
            val tmp = File(file.parentFile, "settings.tmp")
            tmp.writeText(o.toString())
            if (file.exists()) file.delete()
            tmp.renameTo(file)
        }
        changes.intValue++
    }

    private fun s(k: String) = o.optString(k, "")
    // Datos propios de cada perfil (el principal usa las claves de siempre)
    private fun sp(k: String) = o.optString(pk(k), "")
    // Credenciales/lista: se comparten si el perfil usa la lista de otro.
    private fun cp(k: String) = o.optString(ck(k), "")

    // ---------- Cuenta (por perfil; la lista puede ser propia o compartida) ----------
    val type: String get() = cp("type")
    val server: String get() = cp("server")
    val user: String get() = cp("user")
    val pass: String get() = cp("pass")
    val m3u: String get() = cp("m3u")
    val hasAccount: Boolean get() = type == "xtream" || (type == "m3u" && m3u.isNotBlank())
    /** Ya se metió el código de acceso en este PC (si ya había cuenta, cuenta como dentro). */
    var accessOk: Boolean
        get() = o.optBoolean("accessOk", false) || hasAccount
        set(v) { o.put("accessOk", v); save() }

    fun saveXtream(server: String, user: String, pass: String) {
        // La sincronización va con el servidor con el que se entró: si luego se cambia solo de servidor, no se pierde nada
        val keepSync = user == this.user && type == "xtream" && sp("syncServer").isNotBlank()
        o.put(pk("type"), "xtream").put(pk("server"), server).put(pk("user"), user).put(pk("pass"), pass)
        if (!keepSync) o.put(pk("syncServer"), server)
        save()
    }

    /** Servidor con el que se identifica la cuenta para sincronizar (el de entrada, aunque luego se cambie de servidor). */
    val syncServer: String get() = cp("syncServer").ifBlank { server }

    /** Otros servidores del proveedor (vienen del panel): si el actual deja de ir, se prueban por orden. */
    var servers: List<String>
        get() = cp("servers").split('\n').map { it.trim() }.filter { it.isNotEmpty() }
        set(v) { o.put(pk("servers"), v.map { it.trim() }.filter { it.isNotEmpty() }.distinct().joinToString("\n")); save() }

    /** Cambia al servidor [server] sin tocar la cuenta ni la sincronización. */
    fun switchServer(server: String) {
        if (sp("syncServer").isBlank()) o.put(pk("syncServer"), this.server)
        o.put(pk("server"), server); save()
    }
    fun saveM3u(url: String) { o.put(pk("type"), "m3u").put(pk("m3u"), url); save() }
    fun logout() {
        listOf("type", "server", "syncServer", "user", "pass", "m3u", "servers", "favs", "history", "syncState").forEach { o.remove(pk(it)) }; save()
    }

    var name: String
        get() = s("name")
        set(v) { o.put("name", v.trim()); save() }

    /** Formato de los canales en directo: "ts" o "m3u8". */
    /** Reserva de vídeo del reproductor (la pone el panel): "normal", "grande" o "max". */
    var bufferLevel: String
        get() = s("bufferLevel").ifBlank { "normal" }
        set(v) { o.put("bufferLevel", v); save() }

    var liveFormat: String
        get() = s("liveFormat").ifBlank { "ts" }
        set(v) { o.put("liveFormat", v); save() }

    /** "Mi contenido": enlace del índice de tus vídeos (R2, etc.). */
    var myContentUrl: String
        get() = s("myContentUrl")
        set(v) { o.put("myContentUrl", v.trim()); save(); Sync.request() }
    /** "Mi contenido" activado en ESTE aparato (de serie, no). Lo controla el panel por dispositivo. */
    var myContentOn: Boolean
        get() = o.optBoolean("myContentOn", false)
        set(v) { o.put("myContentOn", v); save(); Sync.request() }

    /** Tamaño de los subtítulos en el reproductor (escala de VLC). */
    var subScale: Int
        get() = o.optInt("subScale", 100)
        set(v) { o.put("subScale", v.coerceIn(30, 200)); save() }

    /** ¿Esta opción del reproductor va como botón en pantalla? (si no, va dentro de la ruedita). Por defecto, todo en la ruedita. */
    /** Botones rápidos del reproductor: audio, subtítulos y velocidad vienen puestos de entrada (como en la tele y el móvil). */
    fun quick(k: String): Boolean = (o.optJSONObject("quick")?.takeIf { it.has(k) }?.optBoolean(k)) ?: (k in setOf("audio", "cc", "speed"))
    fun setQuick(k: String, v: Boolean) {
        val q = o.optJSONObject("quick") ?: JSONObject().also { o.put("quick", it) }
        q.put(k, v); save()
    }

    /** Orden de películas y series: "release" (estreno), "rating" (mejor valoradas) o "added" (subido por el proveedor). */
    var rowSort: String
        get() = s("rowSort").takeIf { it == "rating" || it == "added" } ?: "release"
        set(v) { o.put("rowSort", v); save() }

    /** Animaciones: 2 completas, 1 suaves, 0 ninguna. */
    var animLevel: Int
        get() = o.optInt("animLevel", 2).coerceIn(0, 2)
        set(v) { o.put("animLevel", v); save() }

    /** Ventana: "full" (pantalla completa, por defecto) o "window". El antiguo modo inmersivo pasa a pantalla completa. */
    var windowMode: String
        get() = s("windowMode").takeIf { it == "window" } ?: "full"
        set(v) { o.put("windowMode", v); save() }

    /** Esquina del último monitor donde estaba la ventana ("x,y"), para abrirse en ese mismo. */
    var lastScreen: String
        get() = s("lastScreen")
        set(v) { o.put("lastScreen", v); save() }

    // ---------- Subtítulos (los dibuja VLC con estas opciones) ----------
    var subFont: String
        get() = s("subFont").takeIf { it in listOf("Segoe UI", "Inter", "Atkinson Hyperlegible", "Verdana", "Arial", "Georgia") } ?: "Segoe UI"
        set(v) { o.put("subFont", v); save() }
    /** Color del texto en RGB. */
    var subColor: Int
        get() = o.optInt("subColor", 0xFFFFFF)
        set(v) { o.put("subColor", v); save() }
    /** Fondo: 0 sin fondo, 1 sombra, 2 caja semitransparente. */
    var subBg: Int
        get() = o.optInt("subBg", 1)
        set(v) { o.put("subBg", v.coerceIn(0, 2)); save() }
    /** Posición: 0 abajo, 1 centro, 2 arriba. */
    var subPos: Int
        get() = o.optInt("subPos", 0)
        set(v) { o.put("subPos", v.coerceIn(0, 2)); save() }
    /** Ajuste fino de altura (píxeles del vídeo). */
    var subMargin: Int
        get() = o.optInt("subMargin", 40)
        set(v) { o.put("subMargin", v.coerceIn(0, 600)); save() }
    /** Contorno: 0 ninguno, 1 fino, 2 normal, 3 grueso. */
    var subOutline: Int
        get() = o.optInt("subOutline", 2)
        set(v) { o.put("subOutline", v.coerceIn(0, 3)); save() }
    /** Retardo por defecto en milisegundos. */
    var subDelayMs: Int
        get() = o.optInt("subDelayMs", 0)
        set(v) { o.put("subDelayMs", v.coerceIn(-5000, 5000)); save() }
    /** Versión del estilo: sube con cada cambio para volver a preparar el reproductor. */
    val subStyleKey: String get() = "$subScale|$subFont|$subColor|$subBg|$subMargin|$subOutline|$subPos"

    /** Vista de Películas/Series: "plat" (plataformas, por defecto), "genre" o "folders". */
    fun browseMode(kind: Kind): String = s("browse_${kind.name}").takeIf { it == "genre" || it == "new" } ?: "plat"
    fun setBrowseMode(kind: Kind, v: String) { o.put("browse_${kind.name}", v); save() }

    /** Columnas de Próximos estrenos: 2 (por defecto) o 3. Se guarda para las siguientes veces. */
    fun upcomingColumns(): Int = o.optInt("upColumns", 2).let { if (it == 3) 3 else 2 }
    fun setUpcomingColumns(v: Int) { o.put("upColumns", v); save() }

    /** Última vez que se actualizaron todas las listas. */
    var lastListRefresh: Long
        get() = o.optLong("lastListRefresh", 0L)
        set(v) { o.put("lastListRefresh", v); save() }

    /** Última versión cuyas novedades ya se han enseñado. */
    /** Ya se vio la bienvenida a la versión 2.0. */
    var seen20: Boolean
        get() = o.optBoolean("seen20", false)
        set(v) { o.put("seen20", v); save() }

    var notesSeen: Int
        get() = o.optInt("notesSeen", 0)
        set(v) { o.put("notesSeen", v); save() }

    var lastCrashSeen: Long
        get() = o.optLong("lastCrashSeen", 0L)
        set(v) { o.put("lastCrashSeen", v); save() }

    var volume: Int
        get() = o.optInt("volume", 100)
        set(v) { o.put("volume", v.coerceIn(0, 150)); o.toString().let { runCatching { file.writeText(it) } } }

    // ---------- Perfiles (cada uno con su «Continuar viendo» y Mi lista) ----------
    // listFrom = id del perfil cuya lista usa este perfil (comparte credenciales). -1 = lista propia.
    data class Profile(val id: Int, val name: String, val kids: Boolean, val avatar: String = "", val listFrom: Int = -1, val myContent: Boolean = false)

    private fun extraProfiles(): List<Profile> {
        val a = o.optJSONArray("profiles") ?: return emptyList()
        return (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { Profile(it.optInt("id"), it.optString("name"), it.optBoolean("kids"), it.optString("avatar"), it.optInt("listFrom", -1), it.optBoolean("mc", false)) } }
            .filter { it.id > 0 }
    }

    private fun writeProfiles(list: List<Profile>) {
        o.put("profiles", JSONArray(list.map { JSONObject().put("id", it.id).put("name", it.name).put("kids", it.kids).put("avatar", it.avatar).put("listFrom", it.listFrom).put("mc", it.myContent) })); save()
    }

    /** El principal (id 0, con los datos de siempre) y los demás. */
    fun profiles(): List<Profile> = listOf(Profile(0, name.ifBlank { "Principal" }, false, mainAvatar, myContent = mainMyContent)) + extraProfiles()

    var mainAvatar: String
        get() = o.optString("avatar0", "")
        set(v) { o.put("avatar0", v); save() }

    /** ¿El perfil principal ve "Mi contenido"? (de serie, sí: es el tuyo). */
    var mainMyContent: Boolean
        get() = o.optBoolean("mc0", true)
        set(v) { o.put("mc0", v); save() }

    /** Marca si un perfil ve "Mi contenido". */
    fun setMyContent(id: Int, on: Boolean) {
        if (id == 0) mainMyContent = on else writeProfiles(extraProfiles().map { if (it.id == id) it.copy(myContent = on) else it })
        Sync.request()
    }

    /** Limpia este aparato para que use los perfiles de SU lista: borra los perfiles que quedaron
     *  de otra lista y re-ancla la sincronización a la lista actual. No afecta a los otros aparatos. */
    fun resetProfilesToList() {
        if (server.isNotBlank()) { o.put(pk("syncServer"), server); save() }
        writeProfiles(emptyList())
        profileId = 0
        Sync.request()
    }

    fun setAvatar(id: Int, avatar: String) {
        if (id == 0) mainAvatar = avatar else writeProfiles(extraProfiles().map { if (it.id == id) it.copy(avatar = avatar) else it })
        Sync.request()
    }

    var profileId: Int
        get() = o.optInt("profile", 0).let { id -> if (id == 0 || extraProfiles().any { it.id == id }) id else 0 }
        set(v) { o.put("profile", v); save() }

    val profile: Profile get() = profiles().firstOrNull { it.id == profileId } ?: profiles().first()

    /** Perfil infantil: sin Adultos ni carpetas +18. */
    val isKids: Boolean get() = profile.kids

    private fun pk(k: String): String = (pkOverride ?: profileId).let { if (it == 0) k else "p${it}_$k" }

    /** Perfil cuya LISTA (credenciales) usa el perfil actual: el suyo, o el de otro si comparte lista. */
    private fun credId(): Int {
        val id = pkOverride ?: profileId
        if (id == 0) return 0
        val lf = extraProfiles().firstOrNull { it.id == id }?.listFrom ?: -1
        return if (lf >= 0) lf else id
    }
    private fun ck(k: String): String = credId().let { if (it == 0) k else "p${it}_$k" }

    /** Para la sincronización: leer o escribir los datos de otro perfil sin cambiar el que está en uso. */
    private var pkOverride: Int? = null
    fun <T> withProfile(id: Int, block: () -> T): T {
        val old = pkOverride
        pkOverride = id
        try { return block() } finally { pkOverride = old }
    }

    /** La lista de perfiles tal cual llega de otro aparato (la sincronización). */
    fun replaceProfiles(list: List<Profile>) {
        // La sincronización NO borra perfiles locales que no traiga (evita perder un perfil al cambiar de cuenta/perfil).
        val incoming = list.filter { it.id > 0 }
        val localOnly = extraProfiles().filter { p -> incoming.none { it.id == p.id } }
        writeProfiles(incoming + localOnly)
    }

    fun addProfile(name: String, kids: Boolean, avatar: String = "", listFrom: Int = -1): Int {
        val list = extraProfiles()
        // Número al azar: así dos aparatos que crean perfiles a la vez no chocan al sincronizar
        var id: Int
        do { id = kotlin.random.Random.nextInt(1000, 1_000_000_000) } while (list.any { it.id == id })
        writeProfiles(list + Profile(id, name.trim().ifBlank { "Perfil" }.take(20), kids, avatar, listFrom))
        Sync.request()
        return id
    }

    fun updateProfile(id: Int, name: String, kids: Boolean) {
        if (id == 0) { this.name = name; Sync.request(); return }
        writeProfiles(extraProfiles().map { if (it.id == id) it.copy(name = name.trim().ifBlank { it.name }.take(20), kids = kids) else it })
        Sync.request()
    }

    fun deleteProfile(id: Int) {
        if (id == 0) return
        if (profileId == id) o.put("profile", 0)
        // Se borra también la lista propia del usuario y sus datos
        listOf("favs", "history", "type", "server", "syncServer", "user", "pass", "m3u", "servers", "syncState").forEach { o.remove("p${id}_$it") }
        writeProfiles(extraProfiles().filter { it.id != id })
        Sync.request()
    }

    // ---------- Idioma por serie ----------
    /** Pistas elegidas la última vez en una serie (por su nombre en VLC): audio y subtítulos ("off" = sin subtítulos). */
    fun seriesTracks(parent: String): Pair<String?, String?>? =
        o.optJSONObject("seriesTracks")?.optJSONObject(parent)?.let { Pair(it.optString("a").ifEmpty { null }, it.optString("t").ifEmpty { null }) }

    fun setSeriesTrack(parent: String, audio: String? = null, text: String? = null) {
        val all = o.optJSONObject("seriesTracks") ?: JSONObject().also { o.put("seriesTracks", it) }
        val j = all.optJSONObject(parent) ?: JSONObject().also { all.put(parent, it) }
        audio?.let { j.put("a", it) }
        text?.let { j.put("t", it) }
        runCatching { file.writeText(o.toString()) }
    }

    // ---------- Velocidad por serie o película ----------
    /** Velocidad a la que viste por última vez esta serie o película (1 = normal). */
    fun speedOf(key: String): Float = (o.optJSONObject("speeds")?.optDouble(key, 1.0) ?: 1.0).toFloat().coerceIn(0.5f, 2f)

    fun setSpeedOf(key: String, v: Float) {
        val all = o.optJSONObject("speeds") ?: JSONObject().also { o.put("speeds", it) }
        all.remove(key)
        if (v != 1f) all.put(key, Math.round(v * 100) / 100.0)
        while (all.length() > 200) all.remove(all.keys().next())
        runCatching { file.writeText(o.toString()) }
    }

    // ---------- Intro por serie ----------
    /** Dónde empieza y acaba la intro de una serie (ms), aprendido de lo que saltaste tú. */
    fun introOf(parent: String): Pair<Long, Long>? =
        o.optJSONObject("intros")?.optJSONArray(parent)?.takeIf { it.length() == 2 }?.let { it.optLong(0) to it.optLong(1) }

    @Synchronized
    fun setIntro(parent: String, from: Long, to: Long) {
        val all = o.optJSONObject("intros") ?: JSONObject().also { o.put("intros", it) }
        all.put(parent, JSONArray().put(from).put(to))
        runCatching { file.writeText(o.toString()) }
    }

    // ---------- Buscador ----------
    /** Últimas búsquedas de este perfil (la más reciente primero). */
    var recentSearches: List<String>
        get() = o.optJSONArray(pk("searches"))?.let { a -> (0 until a.length()).map { a.optString(it) }.filter { it.isNotBlank() } } ?: emptyList()
        set(v) { o.put(pk("searches"), JSONArray(v.take(8))); save() }

    // ---------- Continuar viendo ----------
    fun history(): List<Progress> {
        val a = o.optJSONArray(pk("history")) ?: return emptyList()
        return (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(Progress::fromJson) }
            .filter { it.duration <= 0 || it.fraction < 0.95f }
            .sortedByDescending { it.time }
    }

    fun progress(key: String): Progress? = history().firstOrNull { it.key == key }

    fun saveProgress(p: Progress, notify: Boolean = false) {
        val list = history().filter { it.key != p.key && (p.parent == null || it.parent != p.parent) }.toMutableList()
        if (p.duration <= 0 || p.fraction < 0.95f) list.add(0, p)
        o.put(pk("history"), JSONArray(list.take(60).map { it.toJson() }))
        if (notify) save() else runCatching { file.writeText(o.toString()) }
    }

    fun removeProgress(key: String) {
        o.put(pk("history"), JSONArray(history().filter { it.key != key }.map { it.toJson() })); save()
        Sync.request()
    }

    // ---------- Mi lista ----------
    fun favorites(): List<Item> {
        val a = o.optJSONArray(pk("favs")) ?: return emptyList()
        return (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(Item::fromJson) }
    }
    fun isFavorite(item: Item) = favorites().any { it.key == item.key }
    fun toggleFavorite(item: Item) {
        val l = favorites().toMutableList()
        if (l.removeAll { it.key == item.key }.not()) l.add(0, item)
        o.put(pk("favs"), JSONArray(l.map { it.toJson() })); save()
        Sync.request()
    }

    // ---------- Terminados (señal para "Recomendados para ti") ----------
    fun watched(): List<String> {
        val a = o.optJSONArray(pk("watched")) ?: return emptyList()
        return (0 until a.length()).mapNotNull { a.optString(it).takeIf { s -> s.isNotBlank() } }
    }
    fun markWatched(key: String) {
        if (key.isBlank()) return
        val merged = (listOf(key) + watched().filter { it != key }).take(150)
        o.put(pk("watched"), JSONArray(merged)); save(); Sync.request()
    }
    /** Reemplaza la lista de «terminados» (al sincronizar entre aparatos). */
    fun replaceWatched(keys: List<String>) {
        o.put(pk("watched"), JSONArray(keys.filter { it.isNotBlank() }.distinct().take(150))); save()
    }

    fun strSet(k: String): Set<String> = o.optJSONArray(k)?.let { a -> (0 until a.length()).map { a.optString(it) }.toSet() } ?: emptySet()
    fun putStrSet(k: String, v: Set<String>) { o.put(k, JSONArray(v.toList())); save() }

    // ---------- Canales por temática ----------
    fun liveThemes(): Map<String, String> = o.optJSONObject("liveThemes")?.let { j -> j.keys().asSequence().associateWith { j.getString(it) } } ?: emptyMap()
    fun setLiveTheme(channelKey: String, theme: String) {
        val j = o.optJSONObject("liveThemes") ?: JSONObject().also { o.put("liveThemes", it) }
        j.put(channelKey, theme); save()
    }
    /** Carpeta Movistar+: versión elegida a mano para cada número del dial. */
    fun mplusPicks(): Map<Int, String> = o.optJSONObject("mplusPicks")?.let { j ->
        j.keys().asSequence().associate { it.toInt() to j.getString(it) } } ?: emptyMap()
    fun setMplusPick(dial: Int, channelKey: String) {
        val j = o.optJSONObject("mplusPicks") ?: JSONObject().also { o.put("mplusPicks", it) }
        j.put(dial.toString(), channelKey); save()
    }
    var liveView: String
        get() = o.optString("liveViewMode", "list")
        set(v) { o.put("liveViewMode", v); save() }

    // ---------- Sincronización ----------
    fun str(k: String, def: String = ""): String = o.optString(k, def)
    fun putStr(k: String, v: String) { o.put(k, v); save() }
    fun bool(k: String, def: Boolean): Boolean = o.optBoolean(k, def)
    fun has(k: String): Boolean = o.has(k)
    fun putBool(k: String, v: Boolean) { o.put(k, v); save() }
    fun replaceHistory(list: List<Progress>) { o.put(pk("history"), JSONArray(list.take(60).map { it.toJson() })); save() }
    fun replaceFavorites(list: List<Item>) { o.put(pk("favs"), JSONArray(list.map { it.toJson() })); save() }
}
