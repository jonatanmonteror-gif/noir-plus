package com.noirplus.tv.data

import android.content.Context
import androidx.compose.runtime.mutableIntStateOf
import org.json.JSONArray
import org.json.JSONObject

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
            key = o.optString("key"), title = o.optString("title"), image = o.str("image"),
            url = o.optString("url"), position = o.optLong("pos"), duration = o.optLong("dur"),
            time = o.optLong("time"), parent = o.str("parent"),
        )
    }
}

/** Valoración propia: 0,5 a 5 estrellas y comentario opcional. */
data class Rating(
    val key: String,
    val title: String,
    val image: String?,
    val stars: Float,
    val text: String,
    val time: Long,
    val item: Item?,
    val label: String,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("key", key).put("title", title).put("image", image ?: "").put("stars", stars.toDouble())
        .put("text", text).put("time", time).put("label", label).apply { item?.let { put("item", it.toJson()) } }

    companion object {
        fun fromJson(o: JSONObject) = Rating(
            key = o.optString("key"), title = o.optString("title"), image = o.str("image"),
            stars = o.optDouble("stars", 0.0).toFloat(), text = o.optString("text"), time = o.optLong("time"),
            item = o.optJSONObject("item")?.let { Item.fromJson(it) }, label = o.optString("label"),
        )
    }
}

const val SUB_MIN = 14
const val SUB_MAX = 26

class Prefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("noirplus", Context.MODE_PRIVATE)

    /** Se incrementa con cada cambio para que la interfaz se refresque. */
    val changes = mutableIntStateOf(0)
    private fun bump() { changes.intValue = changes.intValue + 1 }

    private fun s(k: String): String = sp.getString(k, "") ?: ""

    /** ¿Es una tele (Android TV / Google TV)? */
    val isTv: Boolean = runCatching {
        (ctx.getSystemService(Context.UI_MODE_SERVICE) as android.app.UiModeManager).currentModeType ==
            android.content.res.Configuration.UI_MODE_TYPE_TELEVISION ||
            ctx.packageManager.hasSystemFeature("android.software.leanback")
    }.getOrDefault(false)

    /** Equipo con poca memoria (muchas teles): se evitan tareas pesadas en segundo plano. */
    val isLowEnd: Boolean = isTv || runCatching {
        (ctx.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager).isLowRamDevice
    }.getOrDefault(false)

    /** Último cierre inesperado ya mostrado al usuario (para no repetir el aviso). */
    /** Última vez que se actualizaron todas las listas. */
    var lastListRefresh: Long
        get() = sp.getLong("lastListRefresh", 0L)
        set(v) { sp.edit().putLong("lastListRefresh", v).apply() }

    /** Última versión cuyas novedades ya se han enseñado. */
    /** Ya se vio la bienvenida a la versión 2.0. */
    var seen20: Boolean
        get() = sp.getBoolean("seen20", false)
        set(v) { sp.edit().putBoolean("seen20", v).apply() }

    var notesSeen: Int
        get() = sp.getInt("notesSeen", 0)
        set(v) { sp.edit().putInt("notesSeen", v).apply() }

    var lastCrashSeen: Long
        get() = sp.getLong("lastCrashSeen", 0L)
        set(v) { sp.edit().putLong("lastCrashSeen", v).apply() }

    /** Valoraciones visibles. Por defecto: sí en el móvil, no en la tele. */
    var ratingsEnabled: Boolean
        get() = if (sp.contains("ratingsVisible")) sp.getBoolean("ratingsVisible", true) else !isTv
        set(v) { sp.edit().putBoolean("ratingsVisible", v).apply(); bump() }

    // Credenciales por perfil: cada perfil tiene su propia lista, salvo que comparta la de otro (ck).
    val type: String get() = s(ck("type"))
    val server: String get() = s(ck("server"))
    val user: String get() = s(ck("user"))
    val pass: String get() = s(ck("pass"))
    val m3u: String get() = s(ck("m3u"))

    /** Reserva de vídeo del reproductor (la pone el panel): "normal", "grande" o "max". */
    var bufferLevel: String
        get() = s("bufferLevel").ifEmpty { "normal" }
        set(v) { sp.edit().putString("bufferLevel", v).apply() }

    /** Permitir cambiar la velocidad en la tele (fuerza audio PCM; el Dolby se oye en estéreo). De serie, no. */
    var speedOnTv: Boolean
        get() = sp.getBoolean("speedOnTv", false)
        set(v) { sp.edit().putBoolean("speedOnTv", v).apply(); bump() }

    /** Tele: dónde sigue el vídeo al salir del reproductor (ver ui/Mini.kt): "esquina", "portada", "fondo", "barra" o "no" (se para). */
    var miniMode: String
        get() = s("miniMode").ifEmpty { "esquina" }
        set(v) { sp.edit().putString("miniMode", v).apply(); bump() }

    /** Tele: poner la pantalla a los fotogramas de la película (24, 25…). */
    var matchFps: Boolean
        get() = sp.getBoolean("matchFps", true)
        set(v) { sp.edit().putBoolean("matchFps", v).apply(); bump() }

    /** "Mi contenido": URL del índice de tus vídeos (R2, etc.). */
    var myContentUrl: String
        get() = s("myContentUrl")
        set(v) { sp.edit().putString("myContentUrl", v.trim()).apply(); bump(); Sync.request() }
    /** "Mi contenido" activado en ESTE aparato (de serie, no). Lo controla el panel por dispositivo. */
    var myContentOn: Boolean
        get() = sp.getBoolean("myContentOn", false)
        set(v) { sp.edit().putBoolean("myContentOn", v).apply(); bump(); Sync.request() }

    var liveFormat: String
        get() = s("liveFormat").ifEmpty { "m3u8" }
        set(v) { sp.edit().putString("liveFormat", v).apply(); bump() }

    /** App para abrir los tráilers: "auto" (prioriza sin anuncios), "youtube", "smarttube", "newpipe". */
    var trailerApp: String
        get() = s("trailerApp").ifEmpty { "auto" }
        set(v) { sp.edit().putString("trailerApp", v).apply(); bump() }

    fun hasAccount() = type.isNotEmpty()

    /** Ya se ha metido el código de acceso en este aparato (los que tenían cuenta cuentan como dentro). */
    var accessOk: Boolean
        get() = sp.getBoolean("accessOk", false) || hasAccount()
        set(v) { sp.edit().putBoolean("accessOk", v).apply() }

    /** Última vez que se entró a la app (ms), para contar novedades. */
    var lastVisit: Long
        get() = sp.getLong("lastVisit", 0L)
        set(v) { sp.edit().putLong("lastVisit", v).apply() }

    /** Clave de TMDB (API key v3 o token de lectura v4) para saber en qué plataforma está cada título. */
    var tmdbKey: String
        get() = s("tmdbKey")
        set(v) { sp.edit().putString("tmdbKey", v.trim()).apply(); bump() }

    /** Accesos rápidos del reproductor (botones junto a la ruedita). */
    /** Tele: dónde va cada opción del reproductor. 0 = en la barra, 1 = en «Más», 2 = no se enseña. */
    fun barPlace(k: String): Int = sp.getInt("bar_$k", if (k == "sound" || k == "format" || k == "subs" || k == "intro") 1 else 0)
    fun setBarPlace(k: String, v: Int) { sp.edit().putInt("bar_$k", v.coerceIn(0, 2)).apply(); bump() }

    fun quick(k: String): Boolean = sp.getBoolean("quick_$k", false)
    fun setQuick(k: String, v: Boolean) { sp.edit().putBoolean("quick_$k", v).apply(); bump() }

    // ---------- Perfil ----------
    var name: String
        get() = s("name")
        set(v) { sp.edit().putString("name", v.trim()).apply(); bump() }

    // ---------- Perfiles (cada uno con su «Continuar viendo», Mi lista y valoraciones) ----------
    /** [avatar]: nombre de la imagen de perfil (vacío = la inicial). */
    // listFrom = id del perfil cuya lista usa este perfil (comparte credenciales). -1 = lista propia.
    data class Profile(val id: Int, val name: String, val kids: Boolean, val avatar: String = "", val listFrom: Int = -1, val myContent: Boolean = false)

    private fun extraProfiles(): List<Profile> = runCatching {
        val a = JSONArray(sp.getString("profiles", "[]") ?: "[]")
        (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { Profile(it.optInt("id"), it.optString("name"), it.optBoolean("kids"), it.optString("avatar"), it.optInt("listFrom", -1), it.optBoolean("mc", false)) } }
            .filter { it.id > 0 }
    }.getOrDefault(emptyList())

    private fun writeProfiles(list: List<Profile>) {
        val a = JSONArray()
        list.forEach { a.put(JSONObject().put("id", it.id).put("name", it.name).put("kids", it.kids).put("avatar", it.avatar).put("listFrom", it.listFrom).put("mc", it.myContent)) }
        sp.edit().putString("profiles", a.toString()).apply(); bump()
    }

    /** Perfil «principal» de ESTE aparato (marca local, NO se sincroniza). 0 = el de siempre. */
    var mainId: Int
        get() = sp.getInt("mainId", 0).let { id -> if (id == 0 || extraProfiles().any { it.id == id }) id else 0 }
        set(v) { sp.edit().putInt("mainId", v).apply(); bump() }
    /** Ocultar el perfil de siempre (id 0) en ESTE aparato. Solo si hay otro principal. Local, reversible, no borra datos. */
    var baseHidden: Boolean
        get() = sp.getBoolean("baseHidden", false) && mainId != 0
        set(v) { sp.edit().putBoolean("baseHidden", v).apply(); bump() }

    /** El principal (id 0, usa los datos de siempre) y los demás. El id 0 se oculta si así se eligió en este aparato. */
    fun profiles(): List<Profile> =
        (if (baseHidden) emptyList() else listOf(Profile(0, name.ifBlank { "Principal" }, false, mainAvatar, myContent = mainMyContent))) + extraProfiles()

    /** Lista para la sincronización: SIEMPRE incluye el id 0 aunque esté oculto, para que ocultarlo aquí no lo borre en otros aparatos. */
    fun syncProfiles(): List<Profile> = listOf(Profile(0, name.ifBlank { "Principal" }, false, mainAvatar, myContent = mainMyContent)) + extraProfiles()

    /** Marca otro perfil como principal de este aparato (local). id 0 = volver al de siempre y dejar de ocultarlo. */
    fun setMainProfile(id: Int) {
        if (id == 0) { baseHidden = false; mainId = 0 }
        else if (extraProfiles().any { it.id == id }) mainId = id
    }

    var mainAvatar: String
        get() = sp.getString("avatar0", "") ?: ""
        set(v) { sp.edit().putString("avatar0", v).apply(); bump() }

    /** ¿El perfil principal ve "Mi contenido"? (de serie, sí: es el tuyo). */
    var mainMyContent: Boolean
        get() = sp.getBoolean("mc0", true)
        set(v) { sp.edit().putBoolean("mc0", v).apply(); bump() }

    /** Marca si un perfil ve "Mi contenido". */
    fun setMyContent(id: Int, on: Boolean) {
        if (id == 0) mainMyContent = on else writeProfiles(extraProfiles().map { if (it.id == id) it.copy(myContent = on) else it })
        Sync.request()
    }

    /** Limpia este aparato para que use los perfiles de SU lista: borra los perfiles que quedaron
     *  de otra lista y re-ancla la sincronización a la lista actual. Útil en una tele donde
     *  aparecieron perfiles de otra persona. No afecta a los otros aparatos. */
    fun resetProfilesToList() {
        val sv = server
        if (sv.isNotBlank()) sp.edit().putString(pk("syncServer"), sv).apply()  // re-anclar a la lista actual
        tombstoneProfiles(extraProfiles().map { it.id })
        writeProfiles(emptyList())
        profileId = 0
        Sync.request()
    }

    fun setAvatar(id: Int, avatar: String) {
        if (id == 0) mainAvatar = avatar else writeProfiles(extraProfiles().map { if (it.id == id) it.copy(avatar = avatar) else it })
        Sync.request()
    }

    var profileId: Int
        get() = sp.getInt("profile", mainId).let { id -> if (profiles().any { it.id == id }) id else mainId }
        set(v) { sp.edit().putInt("profile", v).apply(); unlocked = false; bump() }

    val profile: Profile get() = profiles().firstOrNull { it.id == profileId } ?: profiles().first()

    /** Perfil infantil: sin Adultos, sin carpetas con PIN y sin carpetas +18. */
    val isKids: Boolean get() = profile.kids

    /** Clave de los datos propios de cada perfil (el principal usa las de siempre, sin migrar nada). */
    private fun pk(k: String): String = (pkOverride ?: profileId).let { if (it == 0) k else "p${it}_$k" }

    /** Perfil cuya LISTA (credenciales) usa el perfil actual: el suyo propio, o el de otro si comparte lista. */
    private fun credId(): Int {
        val id = pkOverride ?: profileId
        if (id == 0) return 0
        val lf = extraProfiles().firstOrNull { it.id == id }?.listFrom ?: -1
        return if (lf >= 0) lf else id
    }
    /** Clave de las CREDENCIALES/lista (se comparten si el perfil usa la lista de otro). */
    private fun ck(k: String): String = credId().let { if (it == 0) k else "p${it}_$k" }

    /** Para la sincronización: leer o escribir los datos de otro perfil sin cambiar el que está en uso. */
    private var pkOverride: Int? = null
    fun <T> withProfile(id: Int, block: () -> T): T {
        val old = pkOverride
        pkOverride = id
        try { return block() } finally { pkOverride = old }
    }

    /** La lista de perfiles tal cual llega de otro aparato (la sincronización). */
    /** Perfiles borrados por el administrador: «lápidas» para que no resuciten al sincronizar con otra cuenta. */
    fun deletedProfiles(): Set<Int> = runCatching {
        val a = JSONArray(sp.getString("profilesDeleted", "[]") ?: "[]")
        (0 until a.length()).map { a.getInt(it) }.toSet()
    }.getOrDefault(emptySet())

    /** Marca ids como borrados (se guarda y filtra siempre). Se conservan los últimos 200. */
    fun tombstoneProfiles(ids: Collection<Int>) {
        val cur = deletedProfiles()
        val add = ids.filter { it > 0 && it !in cur }
        if (add.isEmpty()) return
        val merged = (cur.toList() + add).takeLast(200)
        sp.edit().putString("profilesDeleted", JSONArray(merged).toString()).apply()
    }

    fun replaceProfiles(list: List<Profile>) {
        // La sincronización NUNCA borra un perfil local. La lápida es SOLO local: evita que un perfil
        // que borraste EN ESTE aparato vuelva a aparecer porque otro aparato aún lo tenga. No borra en otros.
        val dead = deletedProfiles()
        val incoming = list.filter { it.id > 0 && it.id !in dead }
        val localOnly = extraProfiles().filter { p -> incoming.none { it.id == p.id } }
        writeProfiles(incoming + localOnly)
    }

    fun addProfile(name: String, kids: Boolean, avatar: String = "", listFrom: Int = -1): Int {
        val list = extraProfiles()
        val dead = deletedProfiles()
        // Número al azar: así dos aparatos que crean perfiles a la vez no chocan al sincronizar (y que no caiga en una lápida)
        var id: Int
        do { id = kotlin.random.Random.nextInt(1000, 1_000_000_000) } while (list.any { it.id == id } || id in dead)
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
        // Quitar el perfil de siempre (id 0) de ESTE aparato: solo si hay otro principal.
        // No borra sus datos ni afecta a otros aparatos: se oculta aquí (reversible).
        if (id == 0) {
            if (mainId == 0) return
            if (profileId == 0) profileId = mainId
            baseHidden = true
            return
        }
        if (id == mainId) return // no se borra el principal actual; primero elige otro principal
        if (profileId == id) profileId = mainId
        // Se borra también la lista propia del usuario y sus datos
        sp.edit().remove("p${id}_favs").remove("p${id}_history").remove("p${id}_ratings")
            .remove("p${id}_type").remove("p${id}_server").remove("p${id}_syncServer").remove("p${id}_user")
            .remove("p${id}_pass").remove("p${id}_m3u").remove("p${id}_servers").remove("p${id}_syncState").apply()
        writeProfiles(extraProfiles().filter { it.id != id })
        tombstoneProfiles(listOf(id))  // que no vuelva a aparecer al sincronizar con otra cuenta
        Sync.request()
    }

    // ---------- Subtítulos ----------
    /** Retardo en ms (−2000…+2000). Positivo = salen más tarde. */
    var subDelayMs: Int
        get() = sp.getInt("subDelay", 0)
        set(v) { sp.edit().putInt("subDelay", v.coerceIn(-2000, 2000)).apply(); bump() }

    /** 0 = abajo, 1 = centro, 2 = arriba */
    var subPos: Int
        get() = sp.getInt("subPos", 0)
        set(v) { sp.edit().putInt("subPos", v.coerceIn(0, 2)).apply(); bump() }

    /** Ajuste fino de altura en dp (−60…+60). Positivo = más arriba. */
    var subOffset: Int
        get() = sp.getInt("subOffset", 0)
        set(v) { sp.edit().putInt("subOffset", v.coerceIn(-60, 60)).apply(); bump() }

    /** 0 = pequeño, 1 = normal, 2 = grande */
    var subSize: Int
        get() = sp.getInt("subSize", 1)
        set(v) { sp.edit().putInt("subSize", v.coerceIn(0, 2)).apply(); bump() }

    /** Tamaño del texto en sp (14…26). Por defecto, según el antiguo pequeño/normal/grande. */
    var subSizeSp: Int
        get() = sp.getInt("subSizeSp", when (sp.getInt("subSize", 1)) { 0 -> 16; 2 -> 26; else -> 20 })
        set(v) { sp.edit().putInt("subSizeSp", v.coerceIn(SUB_MIN, SUB_MAX)).apply(); bump() }

    /** Tipografía: 0 Inter, 1 Sistema, 2 Clásica, 3 Playfair, 4 Mono */
    var subFont: Int
        get() = sp.getInt("subFont", 0)
        set(v) { sp.edit().putInt("subFont", v.coerceIn(0, 4)).apply(); bump() }

    /** 0 = sin fondo (con sombra), 1 = caja semitransparente */
    var subBg: Int
        get() = sp.getInt("subBg", 0)
        set(v) { sp.edit().putInt("subBg", v.coerceIn(0, 1)).apply(); bump() }

    // ---------- Reproducción ----------
    var autoNext: Boolean
        get() = sp.getBoolean("autoNext", true)
        set(v) { sp.edit().putBoolean("autoNext", v).apply(); bump() }

    /** Pestaña «Programación» (guía de TV): desactivada de serie, se activa desde Ajustes. */
    var guideEnabled: Boolean
        get() = sp.getBoolean("guideEnabled", false)
        set(v) { sp.edit().putBoolean("guideEnabled", v).apply(); bump() }

    /** Columnas en las cuadrículas del móvil (2 o 3). */
    /** Orden de películas y series en las filas y en «Ver todo». Por defecto, por fecha de estreno. */
    var defaultSort: com.noirplus.tv.ui.SortMode
        get() = runCatching { com.noirplus.tv.ui.SortMode.valueOf(s("defaultSort")) }.getOrDefault(com.noirplus.tv.ui.SortMode.RECENT)
            // El antiguo «Original» es ahora «Subido por el proveedor»
            .let { if (it == com.noirplus.tv.ui.SortMode.DEFAULT) com.noirplus.tv.ui.SortMode.ADDED else it }
        set(v) { sp.edit().putString("defaultSort", v.name).apply(); bump() }

    var gridCols: Int
        get() = sp.getInt("gridCols", 3).coerceIn(2, 4)
        set(v) { sp.edit().putInt("gridCols", v.coerceIn(2, 4)).apply(); bump() }

    /** Cómo se ve Películas/Series: "plat" (por plataforma), "genre" (por género) o "folders" (carpetas del proveedor). */
    fun browseMode(kind: Kind): String = sp.getString("browse_${kind.name}", "folders") ?: "folders"

    /** Títulos por fila (el resto, en «Ver todo»). Fijo. */
    val rowLimit: Int get() = 20
    fun setBrowseMode(kind: Kind, v: String) { sp.edit().putString("browse_${kind.name}", v).apply(); bump() }

    // ---------- Valoraciones propias ----------
    fun ratings(): List<Rating> {
        val a = readArr(pk("ratings"))
        return (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { Rating.fromJson(it) } }.sortedByDescending { it.time }
    }

    fun rating(key: String): Rating? = ratings().firstOrNull { it.key == key }

    fun saveRating(r: Rating) {
        val list = ratings().filter { it.key != r.key }.toMutableList()
        list.add(0, r)
        val arr = JSONArray()
        list.take(500).forEach { arr.put(it.toJson()) }
        sp.edit().putString(pk("ratings"), arr.toString()).apply(); bump()
        Sync.request()
    }

    fun removeRating(key: String) {
        val arr = JSONArray()
        ratings().filter { it.key != key }.forEach { arr.put(it.toJson()) }
        sp.edit().putString(pk("ratings"), arr.toString()).apply(); bump()
        Sync.request()
    }

    // ---------- Carpetas ocultas y protegidas ----------
    private fun set(k: String): Set<String> = sp.getStringSet(k, emptySet())?.toSet() ?: emptySet()

    val hidden: Set<String> get() = set("hiddenCats")
    val locked: Set<String> get() = set("lockedCats")

    fun toggleHidden(key: String) {
        val cur = hidden.toMutableSet()
        if (!cur.add(key)) cur.remove(key)
        sp.edit().putStringSet("hiddenCats", cur).apply(); bump(); Sync.request()
    }

    fun toggleLocked(key: String) {
        val cur = locked.toMutableSet()
        if (!cur.add(key)) cur.remove(key)
        sp.edit().putStringSet("lockedCats", cur).apply(); bump(); Sync.request()
    }

    var pin: String
        get() = s("pin")
        set(v) { sp.edit().putString("pin", v).apply(); bump() }

    /** Desbloqueo del contenido protegido solo mientras la app está abierta. */
    var unlocked: Boolean = false
        set(v) { field = v; bump() }

    /** ¿Se debe mostrar esta carpeta? (ni oculta ni protegida sin desbloquear) */
    fun visible(kind: Kind, catId: String): Boolean {
        val k = "${kind.name}:$catId"
        if (k in hidden) return false
        if (isKids && (k in locked || CatNames.adult(kind, catId))) return false
        if (k in locked && !(unlocked || pin.isEmpty())) return false
        return true
    }

    fun saveXtream(server: String, user: String, pass: String) {
        // La sincronización va con el servidor con el que se entró: si luego se cambia solo de servidor, no se pierde nada
        val keepSync = user == this.user && s(pk("type")) == "xtream" && s(pk("syncServer")).isNotBlank()
        sp.edit().putString(pk("type"), "xtream").putString(pk("server"), server)
            .putString(pk("user"), user).putString(pk("pass"), pass)
            .apply { if (!keepSync) putString(pk("syncServer"), server) }.apply()
        bump()
    }

    /** Servidor con el que se identifica la cuenta para sincronizar (el de entrada, aunque luego se cambie de servidor). */
    val syncServer: String get() = s(ck("syncServer")).ifBlank { server }

    /** Otros servidores del proveedor (vienen del panel): si el actual deja de ir, se prueban por orden. */
    var servers: List<String>
        get() = s(ck("servers")).split('\n').map { it.trim() }.filter { it.isNotEmpty() }
        set(v) { sp.edit().putString(pk("servers"), v.map { it.trim() }.filter { it.isNotEmpty() }.distinct().joinToString("\n")).apply() }

    /** Cambia al servidor [server] sin tocar la cuenta ni la sincronización. */
    fun switchServer(server: String) {
        if (s(pk("syncServer")).isBlank()) sp.edit().putString(pk("syncServer"), this.server).apply()
        sp.edit().putString(pk("server"), server).apply()
        bump()
    }

    fun saveM3u(url: String) {
        sp.edit().putString(pk("type"), "m3u").putString(pk("m3u"), url).apply()
        bump()
    }

    fun clearAccount() {
        sp.edit().remove(pk("type")).remove(pk("server")).remove(pk("syncServer")).remove(pk("user"))
            .remove(pk("pass")).remove(pk("m3u")).remove(pk("servers")).remove(pk("favs")).remove(pk("history")).remove(pk("syncState")).apply()
        bump()
    }

    private fun readArr(k: String): JSONArray =
        runCatching { JSONArray(sp.getString(k, "[]") ?: "[]") }.getOrDefault(JSONArray())

    // ---------- Favoritos ("Mi lista") ----------
    fun favorites(): List<Item> {
        val a = readArr(pk("favs"))
        return (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { Item.fromJson(it) } }
    }

    fun isFavorite(key: String) = favorites().any { it.key == key }

    fun toggleFavorite(item: Item): Boolean {
        val list = favorites().toMutableList()
        val existed = list.removeAll { it.key == item.key }
        if (!existed) list.add(0, item)
        val arr = JSONArray()
        list.forEach { arr.put(it.toJson()) }
        sp.edit().putString(pk("favs"), arr.toString()).apply()
        bump()
        Sync.request()
        return !existed
    }

    // ---------- Continuar viendo ----------
    fun history(): List<Progress> {
        val a = readArr(pk("history"))
        return (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { Progress.fromJson(it) } }
            .sortedByDescending { it.time }
    }

    fun progress(key: String): Progress? = history().firstOrNull { it.key == key }
    fun lastOf(parent: String): Progress? = history().firstOrNull { it.parent == parent }

    private fun writeHistory(list: List<Progress>) {
        val arr = JSONArray()
        list.forEach { arr.put(it.toJson()) }
        sp.edit().putString(pk("history"), arr.toString()).apply()
        bump()
    }

    fun saveProgress(p: Progress) {
        val list = history().filter { it.key != p.key && (p.parent == null || it.parent != p.parent) }.toMutableList()
        list.add(0, p)
        writeHistory(list.take(60))
    }

    fun removeProgress(key: String) { writeHistory(history().filter { it.key != key }); Sync.request() }
    fun clearHistory() { writeHistory(emptyList()); Sync.request() }

    /** Lo que has terminado (peli o serie, por su clave): señal para "Recomendados para ti". Se guardan 150. */
    fun watched(): List<String> {
        val a = readArr(pk("watched"))
        return (0 until a.length()).mapNotNull { a.optString(it).takeIf { s -> s.isNotBlank() } }
    }
    fun markWatched(key: String) {
        if (key.isBlank()) return
        keepOldWatched()
        val merged = (listOf(key) + watched().filter { it != key }).take(150)
        sp.edit().putString(pk("watched"), JSONArray(merged).toString()).apply()
        bump(); Sync.request()
    }
    /** Reemplaza la lista de «terminados» (al sincronizar entre aparatos). */
    fun replaceWatched(keys: List<String>) {
        sp.edit().putString(pk("watched"), JSONArray(keys.filter { it.isNotBlank() }.distinct().take(150)).toString()).apply()
        bump()
    }

    // ---------- Gustos ----------
    /** Lo visto de verdad de cada título (ver Seen y Taste). */
    var tasteText: String
        get() = sp.getString(pk("taste"), "") ?: ""
        set(v) { sp.edit().putString(pk("taste"), v).apply() }

    /** Lo terminado antes de llevar la cuenta de lo visto de verdad: se guarda una vez. */
    fun keepOldWatched() { if (!sp.contains(pk("tasteOld"))) sp.edit().putString(pk("tasteOld"), JSONArray(watched()).toString()).apply() }
    val oldWatched: Set<String> get() { keepOldWatched(); val a = readArr(pk("tasteOld")); return (0 until a.length()).map { a.optString(it) }.toSet() }

    /** Lo que has dicho que no te interesa: no se recomienda. */
    var noInterest: Set<String>
        get() { val a = readArr(pk("noInterest")); return (0 until a.length()).map { a.optString(it) }.toSet() }
        set(v) { sp.edit().putString(pk("noInterest"), JSONArray(v.toList().takeLast(500)).toString()).apply(); bump() }

    // ---------- Sincronización ----------
    fun has(k: String) = sp.contains(k)
    fun str(k: String, def: String = ""): String = sp.getString(k, def) ?: def
    fun putStr(k: String, v: String) { sp.edit().putString(k, v).apply(); bump() }
    fun bool(k: String, def: Boolean): Boolean = sp.getBoolean(k, def)
    fun putBool(k: String, v: Boolean) { sp.edit().putBoolean(k, v).apply(); bump() }
    fun strSet(k: String): Set<String> = set(k)
    fun putStrSet(k: String, v: Set<String>) { sp.edit().putStringSet(k, v).apply(); bump() }

    fun replaceFavorites(list: List<Item>) {
        val arr = JSONArray(); list.forEach { arr.put(it.toJson()) }
        sp.edit().putString(pk("favs"), arr.toString()).apply(); bump()
    }

    fun replaceRatings(list: List<Rating>) {
        val arr = JSONArray(); list.take(500).forEach { arr.put(it.toJson()) }
        sp.edit().putString(pk("ratings"), arr.toString()).apply(); bump()
    }

    fun replaceHistory(list: List<Progress>) = writeHistory(list.take(60))

    // ---------- Canales por temática ----------
    /** Temáticas elegidas a mano: clave del canal → temática. */
    fun liveThemes(): Map<String, String> = runCatching {
        val o = JSONObject(sp.getString("liveThemes", "{}") ?: "{}")
        o.keys().asSequence().associateWith { o.getString(it) }
    }.getOrDefault(emptyMap())

    fun setLiveTheme(channelKey: String, theme: String) {
        val o = runCatching { JSONObject(sp.getString("liveThemes", "{}") ?: "{}") }.getOrDefault(JSONObject())
        o.put(channelKey, theme)
        sp.edit().putString("liveThemes", o.toString()).apply(); bump()
    }

    /** Carpeta Movistar+: versión elegida a mano para cada número del dial (dial → clave del canal). */
    fun mplusPicks(): Map<Int, String> = runCatching {
        val o = JSONObject(sp.getString("mplusPicks", "{}") ?: "{}")
        o.keys().asSequence().associate { it.toInt() to o.getString(it) }
    }.getOrDefault(emptyMap())

    fun setMplusPick(dial: Int, channelKey: String) {
        val o = runCatching { JSONObject(sp.getString("mplusPicks", "{}") ?: "{}") }.getOrDefault(JSONObject())
        o.put(dial.toString(), channelKey)
        sp.edit().putString("mplusPicks", o.toString()).apply(); bump()
    }

    // ---------- Idioma por serie ----------
    /** Audio y subtítulos elegidos la última vez en una serie: (idioma de audio, idioma de subtítulos u "off"). */
    fun seriesTracks(parent: String): Pair<String?, String?>? = runCatching {
        val o = JSONObject(sp.getString("seriesTracks", "{}") ?: "{}").optJSONObject(parent) ?: return null
        Pair(o.optString("a").ifEmpty { null }, o.optString("t").ifEmpty { null })
    }.getOrNull()

    fun setSeriesTrack(parent: String, audio: String? = null, text: String? = null) {
        val all = runCatching { JSONObject(sp.getString("seriesTracks", "{}") ?: "{}") }.getOrDefault(JSONObject())
        val o = all.optJSONObject(parent) ?: JSONObject()
        audio?.let { o.put("a", it) }
        text?.let { o.put("t", it) }
        all.put(parent, o)
        // Sin bump(): no hace falta redibujar nada
        sp.edit().putString("seriesTracks", all.toString()).apply()
    }

    // ---------- Velocidad por serie o película ----------
    /** Velocidad a la que viste por última vez esta serie o película (1 = normal). */
    fun speedOf(key: String): Float = runCatching {
        JSONObject(sp.getString("speeds", "{}") ?: "{}").optDouble(key, 1.0).toFloat().coerceIn(0.5f, 2f)
    }.getOrDefault(1f)

    fun setSpeedOf(key: String, v: Float) {
        val all = runCatching { JSONObject(sp.getString("speeds", "{}") ?: "{}") }.getOrDefault(JSONObject())
        if (v == 1f && !all.has(key)) return
        all.remove(key)
        if (v != 1f) all.put(key, Math.round(v * 100) / 100.0)
        while (all.length() > 200) all.remove(all.keys().next())
        sp.edit().putString("speeds", all.toString()).apply()
    }

    /** Sonido mientras ves algo en la tele: 0 normal, 1 voces claras, 2 modo noche. */
    var soundMode: Int
        get() = sp.getInt("soundMode", 0)
        set(v) { sp.edit().putInt("soundMode", v.coerceIn(0, 2)).apply(); bump() }

    // ---------- Intro por serie ----------
    /** Dónde empieza y acaba la intro de una serie (ms), aprendido de lo que saltaste tú. */
    fun introOf(parent: String): Pair<Long, Long>? = runCatching {
        val o = JSONObject(sp.getString("intros", "{}") ?: "{}").optJSONArray(parent) ?: return null
        o.getLong(0) to o.getLong(1)
    }.getOrNull()

    /** El botón «Saltar intro», en todas las series. */
    var introButton: Boolean
        get() = sp.getBoolean("introButton", true)
        set(v) { sp.edit().putBoolean("introButton", v).apply(); bump() }

    /** Series en las que no se ofrece (la intro cambia de sitio en cada capítulo). */
    fun introOff(parent: String): Boolean = parent in (sp.getStringSet("introOff", null) ?: emptySet())
    fun setIntroOff(parent: String, off: Boolean) {
        val all = (sp.getStringSet("introOff", null) ?: emptySet()).toMutableSet()
        if (off) all.add(parent) else all.remove(parent)
        sp.edit().putStringSet("introOff", all).apply(); bump()
    }

    /**
     * Has saltado un trozo al principio de un capítulo. Solo se da por intro si en otro capítulo saltaste
     * casi lo mismo y en el mismo sitio: así no se confunde con un resumen ni con una intro que va cambiando.
     */
    fun learnIntro(parent: String, episode: String, from: Long, to: Long) {
        if (introOf(parent) != null) { if (near(introOf(parent)!!, from, to)) setIntro(parent, from, to); return }
        val all = runCatching { JSONObject(sp.getString("introTry", "{}") ?: "{}") }.getOrDefault(JSONObject())
        val old = all.optJSONArray(parent)
        if (old != null && old.optString(0) != episode && near(old.optLong(1) to old.optLong(2), from, to)) { setIntro(parent, from, to); all.remove(parent) }
        else all.put(parent, JSONArray().put(episode).put(from).put(to))
        while (all.length() > 60) all.remove(all.keys().next())
        sp.edit().putString("introTry", all.toString()).apply()
    }

    private fun near(a: Pair<Long, Long>, from: Long, to: Long) = kotlin.math.abs(a.first - from) < 25_000 && kotlin.math.abs(a.second - to) < 25_000

    fun setIntro(parent: String, from: Long, to: Long) {
        val all = runCatching { JSONObject(sp.getString("intros", "{}") ?: "{}") }.getOrDefault(JSONObject())
        all.put(parent, JSONArray().put(from).put(to))
        sp.edit().putString("intros", all.toString()).apply()
    }

    // ---------- Buscador ----------
    /** Últimas búsquedas de este perfil (la más reciente primero). */
    var recentSearches: List<String>
        get() { val a = readArr(pk("searches")); return (0 until a.length()).map { a.optString(it) }.filter { it.isNotBlank() } }
        set(v) { sp.edit().putString(pk("searches"), JSONArray(v.take(8)).toString()).apply(); bump() }

    /** «Continuar viendo» también en la pantalla de inicio de la tele. */
    var watchNext: Boolean
        get() = sp.getBoolean("watchNext", true)
        set(v) { sp.edit().putBoolean("watchNext", v).apply(); bump() }

    /** Animaciones: 2 completas, 1 suaves, 0 ninguna. En aparatos con muy poca memoria se empieza en suaves. */
    private val animDefault: Int = runCatching {
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
        val mi = android.app.ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        if (am.isLowRamDevice || mi.totalMem < 1_600_000_000L) 1 else 2
    }.getOrDefault(1)
    var animLevel: Int
        get() = sp.getInt("animLevel", animDefault).coerceIn(0, 2)
        set(v) { sp.edit().putInt("animLevel", v).apply(); bump() }

    /** Canales en lista ("list", de entrada) o en cajas ("grid"). */
    var liveView: String
        get() = sp.getString("liveViewMode", "list") ?: "list"
        set(v) { sp.edit().putString("liveViewMode", v).apply(); bump() }
}

/** Nombres de las carpetas del proveedor, para reconocer las de adultos en el perfil infantil. */
object CatNames {
    private val m = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val WORDS = listOf("xxx", "adult", "+18", "18+", "porn", "erotic", "erótic")
    fun put(kind: Kind, list: List<Category>) { list.forEach { m["${kind.name}:${it.id}"] = it.name } }
    fun adult(kind: Kind, id: String): Boolean {
        val n = (m["${kind.name}:$id"] ?: id).lowercase()
        return WORDS.any { n.contains(it) }
    }
}
