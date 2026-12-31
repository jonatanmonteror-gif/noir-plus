package com.noirplus.tv.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.sync.withLock

/**
 * TMDB (The Movie Database): en qué plataformas está cada película o serie en España.
 * Datos de "watch providers" de TMDB (origen JustWatch). Necesita una clave gratuita de TMDB.
 */
object Tmdb {
    data class Provider(val name: String, val logo: String?)

    private val cache = ConcurrentHashMap<String, List<Provider>>()

    /** Clave incluida en la app: así funciona en todos los dispositivos sin configurar nada. */
    private const val BUILT_IN_KEY = "b5a63bce5d9e66d0a925f9736bd5d403"
    /** Clave en uso: la que el usuario haya puesto en Ajustes, o la incluida. */
    val key: String get() = Repo.prefs.tmdbKey.ifBlank { BUILT_IN_KEY.takeUnless { it.startsWith("__") } ?: "" }

    fun configured(): Boolean = key.isNotBlank()
    fun clear() = cache.clear()

    // --- Memoria en disco de las plataformas de cada título (para filtrar sin volver a preguntar) ---
    private const val WEEK = 7L * 24 * 3600 * 1000
    private var file: File? = null
    /** Carpeta de caché (la misma de los catálogos). */
    fun cacheDir(): File? = file?.parentFile
    private val names = ConcurrentHashMap<String, Pair<Long, List<String>>>()
    @Volatile private var dirty = false

    // --- Carátula de respaldo (TMDB) para cuando el proveedor no trae imagen ---
    private val posters = ConcurrentHashMap<String, String>()   // item.key -> URL ("" = buscada y sin resultado esta sesión)
    private var postersFile: File? = null
    @Volatile private var postersDirty = false
    private val posterGate = Semaphore(6)   // no saturar TMDB cuando una pantalla pide muchas a la vez

    fun init(ctx: android.content.Context) {
        file = File(ctx.filesDir, "tmdb_platforms.json")
        genreFile = File(ctx.filesDir, "tmdb_genres.json")
        loadGenres()
        runCatching {
            val o = JSONObject(file!!.readText())
            val now = System.currentTimeMillis()
            for (k in o.keys()) {
                val e = o.optJSONObject(k) ?: continue
                val t = e.optLong("t")
                if (now - t > WEEK) continue // las plataformas cambian: se renuevan cada semana
                val arr = e.optJSONArray("p")
                names[k] = t to (0 until (arr?.length() ?: 0)).map { arr!!.optString(it) }
            }
        }
        postersFile = File(ctx.filesDir, "tmdb_posters.json")
        runCatching {
            val o = JSONObject(postersFile!!.readText())
            for (k in o.keys()) { val u = o.optString(k); if (u.isNotBlank()) posters[k] = u }
        }
    }

    private fun remember(key: String, list: List<Provider>) {
        names[key] = System.currentTimeMillis() to list.map { it.name }
        dirty = true
    }

    fun save() {
        val f = file
        if (f != null && dirty) {
            dirty = false
            runCatching {
                val o = JSONObject()
                for ((k, v) in names) o.put(k, JSONObject().put("t", v.first).put("p", org.json.JSONArray(v.second)))
                f.writeText(o.toString())
            }
        }
        val pf = postersFile
        if (pf != null && postersDirty) {
            postersDirty = false
            runCatching {
                val o = JSONObject()
                for ((k, v) in posters) if (v.isNotEmpty()) o.put(k, v)
                pf.writeText(o.toString())
            }
        }
    }

    /** Plataformas ya conocidas de un título (null = aún no se ha consultado). */
    fun known(item: Item): List<String>? = cache[item.key]?.map { it.name } ?: names[item.key]?.second

    // --- Catálogo de cada plataforma en España (para el filtro) ---
    // En vez de preguntar título a título, se descarga una vez la lista de lo que hay en
    // la plataforma (unas decenas de páginas en paralelo) y se cruza con tu lista al instante.

    /** Una película o serie del catálogo de TMDB: año y géneros. */
    /** [last]: fecha del último capítulo emitido (solo series; 0 si no se sabe). [since]: desde cuándo está en esa plataforma (películas; 0 si no se sabe). */
    class Entry(val year: Int, val genres: List<Int>, val date: Int = year * 10000, val last: Int = 0, val rank: Int = 0, val season: Int = 0, val since: Int = 0)

    /** Lo que hay en una plataforma: fichas por id de TMDB y, por cada título normalizado, sus ids. */
    class Catalog(val entries: Map<String, Entry>, val titles: Map<String, List<String>>) {
        /** Id de TMDB de un título de tu lista dentro de este catálogo, o null si no está. */
        fun match(item: Item): String? = match(prep(item))

        /** Igual, con el título ya limpiado (mucho más rápido para listas grandes). */
        fun match(p: Prep): String? {
            p.tmdb?.let { if (entries.containsKey(it)) return it }
            val ids = titles[p.key] ?: return null
            val year = p.year ?: return ids.firstOrNull()
            return ids.firstOrNull { val e = entries[it]; e == null || e.year == 0 || kotlin.math.abs(e.year - year) <= 1 }
        }
        fun has(item: Item): Boolean = match(item) != null
        fun genresOf(item: Item): List<Int>? = match(item)?.let { entries[it]?.genres }
        /** Fecha de estreno (aaaammdd) de un título de tu lista, o 0. */
        fun dateOf(item: Item): Int = match(item)?.let { entries[it]?.date } ?: 0
        /** Puesto en Tendencias (1 = lo más visto), o 0. */
        fun rankOf(p: Prep): Int = match(p)?.let { entries[it]?.rank } ?: 0
    }

    /** Título de tu lista ya preparado para cruzarlo con los catálogos (se calcula una vez). */
    class Prep(val item: Item, val key: String, val year: Int?, val tmdb: String?)

    private val preps = ConcurrentHashMap<String, Prep>()
    fun prep(item: Item): Prep {
        val k = item.key + "|" + item.name
        preps[k]?.let { p ->
            if (p.item === item) return p
            // La lista se ha actualizado: el título ya está limpio, pero la ficha tiene que ser la nueva
            if (p.item.year == item.year && p.item.tmdb == item.tmdb) return Prep(item, p.key, p.year, p.tmdb).also { preps[k] = it }
        }
        val (q, y) = clean(item.name)
        return Prep(item, titleKey(q), (item.year ?: y)?.take(4)?.toIntOrNull(), item.tmdb?.takeIf { it.isNotBlank() && it != "0" })
            .also { preps[k] = it; prepNew.incrementAndGet() }
    }

    // Títulos ya limpios, guardados en el aparato: limpiar decenas de miles en cada arranque retrasaba la primera fila
    private val prepNew = AtomicInteger(0)
    private val prepRead = java.util.Collections.synchronizedSet(HashSet<Kind>())
    private fun prepFile(kind: Kind): File? = file?.parentFile?.let { File(it, "titulos1-${kind.name}.tsv") }

    /** Carga los títulos limpios de la última vez (solo se usan si el nombre no ha cambiado). */
    fun loadPreps(kind: Kind, list: List<Item>) {
        if (kind == Kind.LIVE || !prepRead.add(kind)) return
        val f = prepFile(kind)?.takeIf { it.exists() } ?: return
        runCatching {
            val saved = HashMap<String, Pair<String, Int>>(list.size * 2)
            f.useLines { lines ->
                for (l in lines) { val p = l.split('\t'); if (p.size == 3) saved[p[0]] = p[1] to (p[2].toIntOrNull() ?: 0) }
            }
            for (i in list) {
                val k = i.key + "|" + i.name
                val s = saved[k] ?: continue
                if (preps.containsKey(k)) continue
                val year = i.year?.take(4)?.toIntOrNull() ?: s.second.takeIf { it > 0 }
                preps[k] = Prep(i, s.first, year, i.tmdb?.takeIf { it.isNotBlank() && it != "0" })
            }
        }
    }

    /** Los guarda si hay bastantes nuevos. */
    fun savePreps(kind: Kind, list: List<Item>) {
        if (kind == Kind.LIVE || prepNew.get() < 200) return
        prepNew.set(0)
        bg.launch {
            val f = prepFile(kind) ?: return@launch
            runCatching {
                val tmp = File(f.path + ".tmp")
                tmp.bufferedWriter().use { w ->
                    for (i in list) {
                        val k = i.key + "|" + i.name
                        val p = preps[k] ?: continue
                        if (k.any { it == '\t' || it == '\n' || it == '\r' }) continue
                        w.write(k); w.write("\t"); w.write(p.key); w.write("\t"); w.write((p.year ?: 0).toString()); w.write("\n")
                    }
                }
                f.delete(); tmp.renameTo(f)
            }
        }
    }

    private val catalogs = ConcurrentHashMap<String, Catalog>()
    /** Sube cada vez que se carga un catálogo (para reordenar listas). */
    val catalogsVersion = androidx.compose.runtime.mutableIntStateOf(0)

    /**
     * Fecha de estreno según TMDB (aaaammdd) de un título de tu lista, buscándolo en los catálogos ya cargados.
     * Si no aparece en ninguno, se usa el año que da el proveedor (o 0).
     */
    fun releaseDate(item: Item): Int {
        val first = firstReleaseDate(item)
        return if (item.kind == Kind.SERIES) maxOf(first, lastEpisodeDate(item)) else first
    }

    /** Fecha del primer estreno (película, o primer capítulo de la serie). */
    fun firstReleaseDate(item: Item): Int {
        val p = prep(item)
        val type = if (item.kind == Kind.SERIES) "tv:" else "movie:"
        var best = 0
        for ((k, c) in catalogs) {
            if (!k.startsWith(type)) continue
            val d = c.match(p)?.let { c.entries[it]?.date } ?: continue
            if (d > best) best = d
        }
        if (best > 0) return best
        dates[item.key]?.takeIf { it > 0 }?.let { return it }
        return (p.year ?: 0) * 10000
    }

    /**
     * Series: fecha del último capítulo emitido que tu proveedor ya tiene. Si el capítulo salió ayer pero el
     * proveedor no ha actualizado la serie desde antes, se usa el día de esa última actualización. 0 si no se sabe.
     */
    fun lastEpisodeDate(item: Item): Int {
        if (item.kind != Kind.SERIES) return 0
        val p = prep(item)
        var last = 0
        for ((k, c) in catalogs) {
            if (!k.startsWith("tv:")) continue
            val d = c.match(p)?.let { c.entries[it]?.last } ?: continue
            if (d > last) last = d
        }
        if (last == 0) return 0
        val upd = providerDay(item.added)
        return if (upd > 0) minOf(last, upd) else last
    }

    /** Fecha en que empezó la temporada en curso (solo si no es la primera), o 0. */
    private fun seasonDate(item: Item): Int {
        val p = prep(item)
        var best = 0
        for ((k, c) in catalogs) {
            if (!k.startsWith("tv:")) continue
            val d = c.match(p)?.let { c.entries[it]?.season } ?: continue
            if (d > best) best = d
        }
        return best
    }

    /** Etiqueta de la carátula: «Estreno», «Nueva temporada» o «Nuevo capítulo». Null si no hay nada reciente. */
    fun newsLabel(item: Item): String? {
        if (item.kind == Kind.LIVE) return null
        val first = firstReleaseDate(item)
        val today = Library.daysAgo(0)
        // Solo con fecha completa: con el año suelto no se sabe si es reciente
        if (first % 10000 != 0 && first in Library.daysAgo(if (item.kind == Kind.SERIES) 30 else 14)..today) return "Estreno"
        if (item.kind != Kind.SERIES) return null
        val last = lastEpisodeDate(item)
        if (last == 0) return null
        val season = seasonDate(item)
        // Que el proveedor ya la tenga: su último capítulo es de esa temporada
        if (season in Library.daysAgo(21)..today && last >= season) return "Nueva temporada"
        return if (last in Library.daysAgo(7)..today) "Nuevo capítulo" else null
    }

    /** Fecha (aaaammdd) de una marca de tiempo del proveedor (segundos o milisegundos). */
    private fun providerDay(t: Long): Int {
        if (t <= 0) return 0
        val ms = if (t > 100_000_000_000L) t else t * 1000
        val c = java.util.Calendar.getInstance().apply { timeInMillis = ms }
        return c.get(java.util.Calendar.YEAR) * 10000 + (c.get(java.util.Calendar.MONTH) + 1) * 100 + c.get(java.util.Calendar.DAY_OF_MONTH)
    }

    /**
     * Fecha de estreno para la ficha, p. ej. «14 mar 2024». Primero la de TMDB; si no, la del proveedor; si no, el año.
     */
    fun releaseLabel(item: Item, details: Details?): String? {
        val first = firstLabel(item, details) ?: return null
        val last = lastEpisodeDate(item)
        val lastTxt = if (last > 0 && last > firstReleaseDate(item)) fmtDate(last) else null
        return if (lastTxt != null) "$first · Último capítulo: $lastTxt" else first
    }

    private val movieDatesCache = ConcurrentHashMap<String, Pair<Int, Int>>()

    /** Películas: (estreno en cines en España, estreno en plataformas/digital en España), aaaammdd o 0. */
    suspend fun movieDates(item: Item, tmdbHint: String?): Pair<Int, Int>? {
        if (item.kind != Kind.MOVIE) return null
        movieDatesCache[item.key]?.let { return it }
        val p = prep(item)
        var id = tmdbHint?.takeIf { it.isNotBlank() && it != "0" } ?: p.tmdb
            ?: catalogs.entries.firstNotNullOfOrNull { (k, c) -> if (k.startsWith("movie:")) c.match(p) else null }
        if (id == null) {
            val (q, y) = clean(item.name)
            val r = get("/search/movie", "query=${enc(q)}&include_adult=false" + (y?.let { "&year=$it" } ?: ""))
            id = r?.optJSONArray("results")?.optJSONObject(0)?.optInt("id")?.takeIf { it > 0 }?.toString()
        }
        id ?: return null
        val o = get("/movie/$id/release_dates") ?: return null
        val arr = o.optJSONArray("results") ?: return null
        var cine = 0; var digital = 0
        for (i in 0 until arr.length()) {
            val c = arr.optJSONObject(i) ?: continue
            if (c.optString("iso_3166_1") != "ES") continue
            val ds = c.optJSONArray("release_dates") ?: continue
            for (k in 0 until ds.length()) {
                val r = ds.optJSONObject(k) ?: continue
                val d = r.optString("release_date").take(10).replace("-", "").toIntOrNull() ?: continue
                when (r.optInt("type")) {
                    2, 3 -> if (cine == 0 || d < cine) cine = d
                    4, 6 -> if (digital == 0 || d < digital) digital = d
                }
            }
        }
        return (cine to digital).also { movieDatesCache[item.key] = it }
    }

    /** Película: la plataforma en la que entró primero y desde cuándo, si se sabe. */
    private fun platformSince(item: Item): Pair<String, Int>? {
        val p = prep(item)
        return catalogs.entries.filter { it.key.startsWith("movie:") }
            .mapNotNull { (k, c) -> c.match(p)?.let { c.entries[it]?.since }?.takeIf { it > 0 }?.let { k.removePrefix("movie:") to it } }
            .minByOrNull { it.second }
    }

    /**
     * Ficha de película: «Estreno en cines: 12 mar 2025 · En Netflix: 4 jul 2025». La segunda fecha es, por este orden:
     * el día en que entró en la plataforma, el estreno digital de TMDB o, si no hay nada, cuándo la subió tu proveedor.
     */
    suspend fun movieReleaseLine(item: Item, details: Details?): String? {
        val (cine, digital) = movieDates(item, details?.tmdbId) ?: return null
        val since = platformSince(item)
        val first = if (cine > 0) fmtDate(cine)?.let { "Estreno en cines: $it" } else null
        val added = providerDay(item.added)
        val second = when {
            since != null -> "En ${since.first}: ${fmtDate(since.second)}"
            digital > 0 -> fmtDate(digital)?.let { (if (first == null) "Estreno en plataformas: " else "En plataformas: ") + it }
            first != null && added > cine -> "En tu lista: ${fmtDate(added)}"
            else -> null
        }
        return listOfNotNull(first, second).takeIf { it.isNotEmpty() }?.joinToString(" · ")
    }

    private val MONTHS = listOf("ene", "feb", "mar", "abr", "may", "jun", "jul", "ago", "sep", "oct", "nov", "dic")
    private fun fmt(y: Int, m: Int, d: Int): String? = when {
        y < 1900 -> null
        m !in 1..12 -> "$y"
        d !in 1..31 -> "${MONTHS[m - 1]} $y"
        else -> "$d ${MONTHS[m - 1]} $y"
    }
    private fun fmtDate(t: Int): String? = fmt(t / 10000, t / 100 % 100, t % 100)

    private fun firstLabel(item: Item, details: Details?): String? {
        val t = runCatching { firstReleaseDate(item) }.getOrDefault(0)
        if (t % 10000 != 0) fmtDate(t)?.let { return it }
        details?.release?.let { r ->
            Regex("""(\d{4})-(\d{1,2})-(\d{1,2})""").find(r)?.let { m ->
                val (y, mo, d) = m.destructured
                fmt(y.toInt(), mo.toInt(), d.toInt())?.let { return it }
            }
        }
        return (details?.year ?: item.year)?.takeIf { it.isNotBlank() }
    }

    /** Ordena por fecha de estreno (la más reciente primero); a igualdad, lo último añadido. */
    fun byRelease(list: List<Item>): List<Item> =
        list.map { it to releaseDate(it) }
            .sortedWith(compareByDescending<Pair<Item, Int>> { it.second }.thenByDescending { it.first.added })
            .map { it.first }

    /** Fechas de estreno encontradas al clasificar por géneros (títulos que no están en plataformas). */
    private val dates = ConcurrentHashMap<String, Int>()

    // --- Catálogo preparado cada día en GitHub: un archivo pequeño por plataforma ---
    private const val CAT_URL = "https://jonatanmontero.es/noir/dl.php?f=catalog/"
    private val SLUGS = mapOf(
        "Netflix" to "netflix", "Disney+" to "disney", "Max" to "max", "Prime Video" to "prime", "Apple TV+" to "apple",
        "Movistar Plus+" to "movistar", "SkyShowtime" to "skyshowtime", "Filmin" to "filmin",
        TRENDING to "tendencias",
    )
    /** Lista especial: lo más visto ahora en plataformas en España (no es una plataforma). */
    const val TRENDING = "Tendencias"
    /** Se carga una plataforma cada vez (así la tele nunca se queda sin memoria). */
    private val loadLock = kotlinx.coroutines.sync.Mutex()

    private val catFailed = ConcurrentHashMap<String, Long>()
    /** Esperas cortas: una plataforma lenta no puede dejar todas las filas sin cargar. */
    private val catClient by lazy {
        Http.client.newBuilder().connectTimeout(8, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(15, java.util.concurrent.TimeUnit.SECONDS).callTimeout(25, java.util.concurrent.TimeUnit.SECONDS).build()
    }
    /** Los archivos bajados antes de esta fecha no traen el inicio de temporada: se bajan otra vez. */
    private const val CAT_SINCE = 1798023600_000L
    private object NullOut : java.io.OutputStream() {
        override fun write(b: Int) {}
        override fun write(b: ByteArray, off: Int, len: Int) {}
    }

    /**
     * Descarga (como mucho una vez al día) el archivo ya preparado de una plataforma y lo lee línea a línea,
     * guardando solo lo imprescindible. Devuelve null si no hay archivo (sin conexión, etc.).
     */
    private suspend fun loadPrepared(type: String, group: String): Catalog? = withContext(Dispatchers.IO) {
        val slug = SLUGS[group] ?: return@withContext null
        val dir = file?.parentFile ?: return@withContext null
        val name = "cat-$type-$slug.tsv.gz"
        val f = File(dir, name)
        val fresh = f.exists() && f.lastModified() > CAT_SINCE && System.currentTimeMillis() - f.lastModified() < 24L * 3600 * 1000
        // Si hace poco ha fallado, no se vuelve a esperar por ella: se usa la copia guardada
        val failedAgo = System.currentTimeMillis() - (catFailed[name] ?: 0L)
        if (!fresh && failedAgo > 5 * 60_000L) {
            catFailed[name] = System.currentTimeMillis()
            runCatching {
            val req = Request.Builder().url(CAT_URL + name).header("User-Agent", Http.UA).build()
            catClient.newCall(req).execute().use { r ->
                if (r.isSuccessful) {
                    val tmp = File(dir, "$name.tmp")
                    r.body?.byteStream()?.use { input -> tmp.outputStream().use { input.copyTo(it) } }
                    // Solo se acepta si es un archivo comprimido de verdad (no una página de error)
                    val ok = tmp.length() > 20 && runCatching { java.util.zip.GZIPInputStream(tmp.inputStream()).use { it.copyTo(NullOut) } }.isSuccess
                    if (ok) { f.delete(); tmp.renameTo(f); catFailed.remove(name) } else tmp.delete()
                }
            }
            }
        }
        if (!f.exists()) return@withContext null
        runCatching {
            val entries = HashMap<String, Entry>(4096)
            val titles = HashMap<String, MutableList<String>>(8192)
            java.util.zip.GZIPInputStream(f.inputStream()).bufferedReader().useLines { lines ->
                for (line in lines) {
                    val p = line.split('\t')
                    if (p.size < 4) continue
                    val id = p[0]
                    val date = p[1].toIntOrNull() ?: 0
                    val genres = if (p[2].isEmpty()) emptyList() else p[2].split(',').mapNotNull { it.toIntOrNull() }
                    val last = p.getOrNull(4)?.toIntOrNull() ?: 0
                    val rank = p.getOrNull(5)?.toIntOrNull() ?: 0
                    entries[id] = Entry(date / 10000, genres, date, last, rank, p.getOrNull(6)?.toIntOrNull() ?: 0, p.getOrNull(7)?.toIntOrNull() ?: 0)
                    if (p[3].isNotEmpty()) for (t in p[3].split('|')) titles.getOrPut(t) { ArrayList(1) }.add(id)
                }
            }
            Catalog(entries, titles)
        }.getOrNull()
    }
    private val marks = Regex("\\p{Mn}+")
    fun titleKey(s: String): String =
        marks.replace(java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD), "").lowercase()
            .replace(RX_NOT_ALNUM, " ").trim()

    // --- Logos de las plataformas (para el título de cada fila) ---
    private val logos = ConcurrentHashMap<String, String>()
    @Volatile private var logosLoaded = false
    private val logoLock = kotlinx.coroutines.sync.Mutex()

    /** Logo de una plataforma (Netflix, Disney+…) en España. Se pide una vez y se guarda. */
    suspend fun logo(group: String): String? {
        if (!configured()) return null
        logos[group]?.let { return it }
        if (logosLoaded) return null
        logoLock.withLock {
            if (logosLoaded) return logos[group]
            val f = file?.parentFile?.let { File(it, "tmdb_logos.json") }
            runCatching {
                if (f != null && f.exists() && System.currentTimeMillis() - f.lastModified() < 30 * WEEK / 7) {
                    val o = JSONObject(f.readText()); for (k in o.keys()) logos[k] = o.optString(k)
                }
            }
            if (logos.isEmpty()) {
                for (type in listOf("movie", "tv")) {
                    val arr = get("/watch/providers/$type", "watch_region=ES")?.optJSONArray("results") ?: continue
                    // Por prioridad de TMDB: el logo principal de cada plataforma va primero
                    val list = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
                        .sortedBy { it.optJSONObject("display_priorities")?.optInt("ES", 999) ?: it.optInt("display_priority", 999) }
                    for (o in list) {
                        val g = Platforms.group(o.optString("provider_name"))
                        val path = o.optString("logo_path").takeIf { it.isNotBlank() } ?: continue
                        logos.putIfAbsent(g, "https://image.tmdb.org/t/p/w92$path")
                    }
                }
                if (logos.isNotEmpty()) runCatching { f?.writeText(JSONObject(logos.toMap()).toString()) }
            }
            logosLoaded = true
        }
        return logos[group]
    }

    /** Carátula de respaldo (TMDB) cuando el proveedor no trae imagen. Se busca una vez por título y se guarda. */
    suspend fun poster(item: Item): String? {
        if (!configured() || item.kind == Kind.LIVE) return null
        posters[item.key]?.let { return it.ifEmpty { null } }
        return posterGate.withPermit {
            posters[item.key]?.let { return@withPermit it.ifEmpty { null } }   // otra tarjeta pudo resolverla mientras esperábamos
            val type = if (item.kind == Kind.SERIES) "tv" else "movie"
            var path: String? = null
            val id = item.tmdb?.takeIf { it.isNotBlank() && it != "0" }
            if (id != null) path = get("/$type/$id")?.str("poster_path")
            if (path == null) {
                val (q, year) = clean(item.name)
                if (q.isNotBlank()) {
                    val yp = year?.let { if (type == "tv") "&first_air_date_year=$it" else "&year=$it" } ?: ""
                    path = get("/search/$type", "query=${enc(q)}&include_adult=false$yp")
                        ?.optJSONArray("results")?.optJSONObject(0)?.str("poster_path")
                    if (path == null && year != null) {
                        path = get("/search/$type", "query=${enc(q)}&include_adult=false")
                            ?.optJSONArray("results")?.optJSONObject(0)?.str("poster_path")
                    }
                }
            }
            val url = path?.let { "https://image.tmdb.org/t/p/w500$it" } ?: ""
            posters[item.key] = url
            if (url.isNotEmpty()) postersDirty = true
            url.ifEmpty { null }
        }
    }

    // --- Imagen grande y logo del título (portada y fichas) ---
    class Art(val backdrop: String?, val logo: String?)
    private val arts = ConcurrentHashMap<String, Art>()
    private val artGate = Semaphore(2)
    @Volatile private var artsLoaded = false
    private fun artFile() = file?.parentFile?.let { File(it, "imagenes.tsv") }
    private fun loadArts() {
        if (artsLoaded) return
        synchronized(arts) {
            if (artsLoaded) return
            runCatching {
                val f = artFile()
                // Cada 60 días se empieza de cero: salen imágenes nuevas y el archivo no crece sin fin
                if (f != null && f.exists()) {
                    if (f.length() > 2_000_000 || System.currentTimeMillis() - f.lastModified() > 60L * 24 * 3600 * 1000) f.delete()
                    else f.forEachLine { l -> val p = l.split('\t'); if (p.size == 3) arts[p[0]] = Art(p[1].ifEmpty { null }, p[2].ifEmpty { null }) }
                }
            }
            artsLoaded = true
        }
    }
    /** Lo ya buscado, al momento (o null si aún no se ha mirado). */
    fun artCached(item: Item): Art? = arts[item.key]

    /** Imagen sin letras y logo del título en TMDB (español, si no inglés). Se busca una vez y se guarda. */
    suspend fun art(item: Item, hint: String? = null): Art? {
        if (!configured() || item.kind == Kind.LIVE) return null
        withContext(Dispatchers.IO) { loadArts() }
        arts[item.key]?.let { return it }
        return artGate.withPermit {
            arts[item.key]?.let { return@withPermit it }
            val type = if (item.kind == Kind.SERIES) "tv" else "movie"
            val p = prep(item)
            var id = hint?.takeIf { it.isNotBlank() && it != "0" } ?: p.tmdb
                ?: catalogs.entries.firstNotNullOfOrNull { (k, c) -> if (k.startsWith("$type:")) c.match(p) else null }
            if (id == null) {
                val (q, y) = clean(item.name)
                if (q.isBlank()) return@withPermit null
                val yp = y?.let { if (type == "tv") "&first_air_date_year=$it" else "&year=$it" } ?: ""
                val r = get("/search/$type", "query=${enc(q)}&include_adult=false$yp") ?: return@withPermit null
                id = r.optJSONArray("results")?.optJSONObject(0)?.str("id")
            }
            val o = id?.let { get("/$type/$it/images", "include_image_language=es,en,null") ?: return@withPermit null }
            fun pick(list: String, langs: List<String?>): String? {
                val a = o?.optJSONArray(list) ?: return null
                val all = (0 until a.length()).mapNotNull { a.optJSONObject(it) }
                    .map { (if (it.isNull("iso_639_1")) null else it.optString("iso_639_1")) to it.optString("file_path") }
                    .filter { it.second.isNotBlank() && !it.second.endsWith(".svg") }
                return langs.firstNotNullOfOrNull { l -> all.firstOrNull { it.first == l }?.second } ?: all.firstOrNull()?.second
            }
            val art = Art(
                pick("backdrops", listOf(null, "es", "en"))?.let { "https://image.tmdb.org/t/p/w1280$it" },
                pick("logos", listOf("es", "en", null))?.let { "https://image.tmdb.org/t/p/w500$it" },
            )
            arts[item.key] = art
            withContext(Dispatchers.IO) {
                runCatching { synchronized(arts) { artFile()?.appendText("${item.key}\t${art.backdrop ?: ""}\t${art.logo ?: ""}\n") } }
            }
            art
        }
    }

    // --- Tráiler en español (YouTube) ---
    /**
     * Enlace al tráiler en español: primero de España, luego cualquier español; si TMDB no tiene ninguno,
     * null (y se buscará en YouTube por título).
     */
    suspend fun trailer(item: Item, tmdbId: String?): String? {
        if (!configured() || item.kind == Kind.LIVE) return null
        val type = if (item.kind == Kind.SERIES) "tv" else "movie"
        var id = item.tmdb?.takeIf { it.isNotBlank() && it != "0" } ?: tmdbId?.takeIf { it.isNotBlank() && it != "0" }
        if (id == null) {
            val (q, year) = clean(item.name)
            if (q.isBlank()) return null
            val yp = year?.let { if (type == "tv") "&first_air_date_year=$it" else "&year=$it" } ?: ""
            id = get("/search/$type", "query=${enc(q)}&include_adult=false$yp")?.optJSONArray("results")
                ?.optJSONObject(0)?.optString("id")?.takeIf { it.isNotBlank() } ?: return null
        }
        return trailerById(type, id)
    }

    /** Partes de la saga/colección de una peli en TMDB (id, título, año), en orden de estreno. null si no tiene saga. */
    suspend fun collectionParts(item: Item, tmdbId: String?): List<Triple<String, String, Int?>>? = withContext(Dispatchers.IO) {
        if (!configured() || item.kind != Kind.MOVIE) return@withContext null
        var id = item.tmdb?.takeIf { it.isNotBlank() && it != "0" } ?: tmdbId?.takeIf { it.isNotBlank() && it != "0" }
        if (id == null) {
            val (q, year) = clean(item.name)
            if (q.isBlank()) return@withContext null
            val yp = year?.let { "&year=$it" } ?: ""
            id = get("/search/movie", "query=${enc(q)}&include_adult=false$yp")?.optJSONArray("results")
                ?.optJSONObject(0)?.optString("id")?.takeIf { it.isNotBlank() } ?: return@withContext null
        }
        val cid = get("/movie/$id")?.optJSONObject("belongs_to_collection")?.optInt("id")?.takeIf { it > 0 } ?: return@withContext null
        val parts = get("/collection/$cid")?.optJSONArray("parts") ?: return@withContext null
        (0 until parts.length()).mapNotNull { parts.optJSONObject(it) }
            .map { Triple(it.optString("id"), it.optString("title"), it.optString("release_date").take(4).toIntOrNull()) }
            .filter { it.first.isNotBlank() && it.second.isNotBlank() }
            .sortedBy { it.third ?: 9999 }
    }

    /** Tráiler en español (de España si lo hay) de un título de TMDB. */
    /** Datos extra de un estreno para su ficha: lema, duración o temporadas, nota y reparto. */
    data class UpExtra(val tagline: String, val overview: String, val runtime: String, val rating: Double, val cast: List<String>, val director: String)

    suspend fun upExtra(type: String, id: String): UpExtra? {
        val o = get("/$type/$id", "append_to_response=credits") ?: return null
        val runtime = if (type == "tv") {
            val s = o.optInt("number_of_seasons"); if (s > 0) "$s temporada" + (if (s == 1) "" else "s") else ""
        } else o.optInt("runtime").takeIf { it > 0 }?.let { "${it / 60} h ${it % 60} min".removePrefix("0 h ") } ?: ""
        val credits = o.optJSONObject("credits")
        val castArr = credits?.optJSONArray("cast")
        val cast = (0 until minOf(castArr?.length() ?: 0, 8)).mapNotNull { castArr?.optJSONObject(it)?.optString("name")?.takeIf { n -> n.isNotBlank() } }
        val crew = credits?.optJSONArray("crew")
        val director = if (type == "tv") {
            val cr = o.optJSONArray("created_by"); (0 until (cr?.length() ?: 0)).mapNotNull { cr?.optJSONObject(it)?.optString("name") }.take(2).joinToString(", ")
        } else (0 until (crew?.length() ?: 0)).mapNotNull { crew?.optJSONObject(it) }.firstOrNull { it.optString("job") == "Director" }?.optString("name") ?: ""
        return UpExtra(o.optString("tagline"), o.optString("overview"), runtime, o.optDouble("vote_average", 0.0), cast, director)
    }

    suspend fun trailerById(type: String, id: String): String? {
        // Pedimos vídeos en español, inglés y sin idioma: así también salen tráilers de pelis
        // extranjeras (p. ej. estrenos que aún solo tienen el tráiler en inglés).
        val arr = get("/$type/$id/videos", "include_video_language=es,en,null")?.optJSONArray("results") ?: return null
        val vids = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
            .filter { it.optString("site") == "YouTube" && it.optString("key").isNotBlank() }
        fun score(o: JSONObject): Int =
            // El idioma manda: si hay cualquier tráiler en español, se usa ese; el inglés solo
            // aparece cuando NO hay ninguno en español; el resto, en último lugar.
            (when (o.optString("iso_639_1")) { "es" -> 0; "en" -> 100; else -> 200 }) +
                when (o.optString("type")) { "Trailer" -> 0; "Teaser" -> 2; else -> 3 } +
                (if (o.optBoolean("official")) 0 else 1)
        val best = vids.minByOrNull { score(it) } ?: return null
        return "https://www.youtube.com/watch?v=" + best.optString("key")
    }

    /** Ids de TMDB de todas las variantes de una plataforma en España (p. ej. Netflix y Netflix con anuncios). */
    private suspend fun providerIds(type: String, group: String): String? {
        val arr = get("/watch/providers/$type", "watch_region=ES")?.optJSONArray("results") ?: return null
        val ids = (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            o.optString("provider_id").takeIf { Platforms.group(o.optString("provider_name")) == group }
        }
        return ids.takeIf { it.isNotEmpty() }?.joinToString("|")
    }

    /** Catálogo de una plataforma (se guarda una semana). onProgress(hechas, total) en páginas. */
    private fun catFile(kind: Kind, group: String): File? {
        val type = if (kind == Kind.SERIES) "tv" else "movie"
        return file?.parentFile?.let { File(it, "tmdb_cat3_" + titleKey("$type:$group").replace(' ', '_') + ".json") }
    }

    private fun isFresh(kind: Kind, group: String): Boolean =
        catFile(kind, group)?.let { it.exists() && System.currentTimeMillis() - it.lastModified() < WEEK } == true

    /**
     * Precarga en segundo plano de todos los catálogos, poco a poco (≈4 consultas por segundo),
     * empezando unos segundos después de abrir la app. Solo descarga los que tienen más de una semana.
     */
    fun preloadLater() {
        // En la tele (poca memoria y procesador justo) no se precarga nada: se carga solo cuando se usa.
        if (runCatching { Repo.prefs.isLowEnd }.getOrDefault(true)) return
        if (preloadStarted) return
        preloadStarted = true
        bg.launch {
            kotlinx.coroutines.delay(12_000)
            for (kind in listOf(Kind.MOVIE, Kind.SERIES)) for (group in Platforms.main) {
                if (!configured()) return@launch
                val type = if (kind == Kind.SERIES) "tv" else "movie"
                if (isFresh(kind, group) || catalogs.containsKey("$type:$group")) continue
                runCatching { catalog(kind, group, slow = true) }
                kotlinx.coroutines.delay(2_000)
            }
            // Después, los géneros de lo que no está en ninguna plataforma
            if (Repo.source != null) { indexGenres(Kind.MOVIE); genreJobs[Kind.MOVIE]?.join(); indexGenres(Kind.SERIES) }
        }
    }
    @Volatile private var preloadStarted = false
    // Tareas de fondo: un fallo se apunta en el registro de errores y nunca cierra la app
    private val bg = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO +
        kotlinx.coroutines.CoroutineExceptionHandler { _, e -> ErrorLog.note("Tarea de fondo (TMDB)", e) })

    suspend fun catalog(kind: Kind, group: String, slow: Boolean = false, onProgress: (Int, Int) -> Unit = { _, _ -> }): Catalog? = coroutineScope {
        val type = if (kind == Kind.SERIES) "tv" else "movie"
        val id = "$type:$group"
        catalogs[id]?.let { return@coroutineScope it }
        // Lo más rápido y ligero: el archivo ya preparado de esa plataforma (de una en una)
        loadLock.withLock {
            catalogs[id]?.let { return@coroutineScope it }
            loadPrepared(type, group)?.let { catalogs[id] = it; catalogsVersion.intValue++; return@coroutineScope it }
        }
        // En la tele no se usa el método pesado (miles de consultas): mejor no mostrar la fila que cerrar la app
        if (runCatching { Repo.prefs.isLowEnd }.getOrDefault(true)) return@coroutineScope null
        val f = catFile(kind, group)
        // Copia guardada en el móvil/tele
        runCatching {
            if (f != null && f.exists() && System.currentTimeMillis() - f.lastModified() < WEEK) {
                val o = JSONObject(f.readText())
                val eO = o.getJSONObject("e")
                val tO = o.getJSONObject("t")
                val entries = HashMap<String, Entry>()
                for (k in eO.keys()) {
                    val a = eO.getJSONArray(k)
                    val g = a.optJSONArray(1)
                    entries[k] = Entry(a.optInt(0), (0 until (g?.length() ?: 0)).map { g!!.optInt(it) }, a.optInt(2))
                }
                val titles = HashMap<String, List<String>>()
                for (k in tO.keys()) { val a = tO.getJSONArray(k); titles[k] = (0 until a.length()).map { a.optString(it) } }
                return@coroutineScope Catalog(entries, titles).also { catalogs[id] = it; catalogsVersion.intValue++ }
            }
        }
        val prov = providerIds(type, group) ?: return@coroutineScope null
        val base = "watch_region=ES&with_watch_providers=${enc(prov)}&with_watch_monetization_types=${enc("flatrate|free|ads")}&sort_by=popularity.desc"
        val first = get("/discover/$type", "$base&page=1") ?: return@coroutineScope null
        val pages = first.optInt("total_pages", 1).coerceIn(1, 500)
        val results = ConcurrentHashMap<Int, org.json.JSONArray>()
        first.optJSONArray("results")?.let { results[1] = it }
        val done = AtomicInteger(1)
        onProgress(1, pages)
        val sem = Semaphore(if (slow) 2 else 4)
        (2..pages).map { pg ->
            async(Dispatchers.IO) {
                sem.withPermit {
                    if (slow) kotlinx.coroutines.delay(400)
                    var r: JSONObject? = null
                    for (attempt in 0 until 3) { r = get("/discover/$type", "$base&page=$pg"); if (r != null) break; kotlinx.coroutines.delay(400L * (attempt + 1)) }
                    r?.optJSONArray("results")?.let { results[pg] = it }
                }
                onProgress(done.incrementAndGet(), pages)
            }
        }.awaitAll()
        val entries = HashMap<String, Entry>()
        val titles = HashMap<String, MutableList<String>>()
        for (arr in results.values) for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val tid = o.optString("id").takeIf { it.isNotBlank() } ?: continue
            val rd = o.optString(if (type == "tv") "first_air_date" else "release_date")
            val year = rd.take(4).toIntOrNull() ?: 0
            val date = rd.replace("-", "").take(8).toIntOrNull() ?: (year * 10000)
            val g = o.optJSONArray("genre_ids")
            entries[tid] = Entry(year, (0 until (g?.length() ?: 0)).map { g!!.optInt(it) }, date)
            for (k in listOf("title", "original_title", "name", "original_name")) {
                val t = o.optString(k).takeIf { it.isNotBlank() } ?: continue
                val key = titleKey(t)
                if (key.isNotEmpty()) titles.getOrPut(key) { ArrayList() }.let { if (tid !in it) it.add(tid) }
            }
        }
        val cat = Catalog(entries, titles)
        catalogs[id] = cat
        catalogsVersion.intValue++
        // Solo se guarda si llegaron casi todas las páginas
        if (f != null && results.size >= pages * 9 / 10) runCatching {
            val eO = JSONObject()
            for ((k, v) in entries) eO.put(k, org.json.JSONArray().put(v.year).put(org.json.JSONArray(v.genres)).put(v.date))
            val tO = JSONObject()
            for ((k, v) in titles) tO.put(k, org.json.JSONArray(v))
            f.writeText(JSONObject().put("e", eO).put("t", tO).toString())
        }
        cat
    }

    /** Catálogos de todas las plataformas de un tipo (de disco si están, si no se descargan). */
    suspend fun allCatalogs(kind: Kind): Map<String, Catalog> = coroutineScope {
        Platforms.main.map { g -> async { g to runCatching { catalog(kind, g) }.getOrNull() } }.awaitAll()
            .mapNotNull { (g, c) -> c?.let { g to it } }.toMap()
    }

    // --- Géneros de cada título de tu lista ---
    // Primero se miran los catálogos de plataformas (ya traen los géneros). Lo que no esté en ninguna
    // plataforma (estrenos de cine, etc.) se busca en TMDB poco a poco en segundo plano y se guarda.

    val movieGenres = linkedMapOf(
        28 to "Acción", 12 to "Aventura", 16 to "Animación", 35 to "Comedia", 80 to "Crimen", 99 to "Documental",
        18 to "Drama", 10751 to "Familia", 14 to "Fantasía", 36 to "Historia", 27 to "Terror", 10402 to "Música",
        9648 to "Misterio", 10749 to "Romance", 878 to "Ciencia ficción", 53 to "Suspense", 10752 to "Bélica", 37 to "Western",
    )
    val tvGenres = linkedMapOf(
        10759 to "Acción y aventura", 16 to "Animación", 35 to "Comedia", 80 to "Crimen", 99 to "Documental",
        18 to "Drama", 10751 to "Familia", 10762 to "Infantil", 9648 to "Misterio", 10764 to "Reality",
        10765 to "Ciencia ficción y fantasía", 10768 to "Bélica y política", 37 to "Western", 10766 to "Telenovela",
    )
    fun genreNames(kind: Kind) = if (kind == Kind.SERIES) tvGenres else movieGenres

    private val genreMeta = ConcurrentHashMap<String, List<Int>>() // item.key → géneros (vacío = no encontrado)
    private var genreFile: File? = null
    @Volatile private var genreDirty = false
    /** Sube cada vez que se clasifican más títulos, para refrescar las filas de géneros. */
    val genreVersion = androidx.compose.runtime.mutableIntStateOf(0)
    /** Progreso de la clasificación en segundo plano: (hechos, total) o null si no hay ninguna en marcha. */
    val genreProgress = androidx.compose.runtime.mutableStateOf<Pair<Int, Int>?>(null)

    private fun loadGenres() {
        val f = genreFile ?: return
        runCatching {
            val o = JSONObject(f.readText())
            for (k in o.keys()) { val a = o.getJSONArray(k); genreMeta[k] = (0 until a.length()).map { a.optInt(it) } }
        }
        runCatching {
            datesFile()?.takeIf { it.exists() }?.forEachLine { l ->
                val p = l.split('\t'); if (p.size == 2) p[1].toIntOrNull()?.let { dates[p[0]] = it }
            }
        }
    }

    /** Las fechas de estreno se guardan aparte, para que el orden no se pierda al cerrar la app. */
    private fun datesFile(): File? = genreFile?.parentFile?.let { File(it, "tmdb_fechas.tsv") }

    private fun saveGenres() {
        val f = genreFile ?: return
        if (!genreDirty) return
        genreDirty = false
        runCatching {
            val o = JSONObject()
            for ((k, v) in genreMeta) o.put(k, org.json.JSONArray(v))
            f.writeText(o.toString())
        }
        runCatching {
            val df = datesFile() ?: return
            val tmp = File(df.path + ".tmp")
            tmp.bufferedWriter().use { w -> for ((k, v) in dates) { w.write(k); w.write("\t"); w.write(v.toString()); w.write("\n") } }
            df.delete(); tmp.renameTo(df)
        }
    }

    /** Géneros de un título: de los catálogos (si se pasan) o de lo ya clasificado. null = aún sin clasificar. */
    fun genresOf(item: Item, cats: Collection<Catalog>): List<Int>? {
        val p = prep(item)
        for (c in cats) c.match(p)?.let { id -> c.entries[id]?.genres?.let { return it } }
        return genreMeta[item.key]
    }

    private val genreJobs = ConcurrentHashMap<Kind, kotlinx.coroutines.Job>()

    /** Clasifica por géneros, poco a poco, lo que no esté en ningún catálogo de plataforma. */
    fun indexGenres(kind: Kind) {
        if (!configured() || kind == Kind.LIVE) return
        if (genreJobs[kind]?.isActive == true) return
        genreJobs[kind] = bg.launch {
            val src = Repo.source ?: return@launch
            val items = runCatching { src.all(kind) }.getOrNull() ?: return@launch
            val cats = allCatalogs(kind).values
            // También lo reciente ya clasificado sin fecha exacta: si no, dentro del año saldría desordenado
            val since = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR) - 1
            val pending = items.filter {
                genresOf(it, cats) == null || (!dates.containsKey(it.key) && !genreMeta[it.key].isNullOrEmpty() && (prep(it).year ?: 0) >= since && cats.none { c -> c.has(it) })
            }
            if (pending.isEmpty()) return@launch
            val type = if (kind == Kind.SERIES) "tv" else "movie"
            val sem = Semaphore(2)
            val done = AtomicInteger(0)
            genreProgress.value = 0 to pending.size
            try {
                pending.map { item ->
                    async {
                        sem.withPermit {
                            kotlinx.coroutines.delay(400)
                            val (q, year) = clean(item.name)
                            if (q.isNotBlank()) {
                                val yp = year?.let { if (type == "tv") "&first_air_date_year=$it" else "&year=$it" } ?: ""
                                val r = get("/search/$type", "query=${enc(q)}&include_adult=false$yp")
                                if (r != null) {
                                    val first = r.optJSONArray("results")?.optJSONObject(0)
                                    dates[item.key] = (first?.optString(if (type == "tv") "first_air_date" else "release_date") ?: "")
                                        .replace("-", "").take(8).toIntOrNull() ?: 0
                                    val g = first?.optJSONArray("genre_ids")
                                    genreMeta[item.key] = (0 until (g?.length() ?: 0)).map { g!!.optInt(it) }
                                    genreDirty = true
                                }
                            }
                        }
                        val n = done.incrementAndGet()
                        if (n % 25 == 0 || n == pending.size) {
                            saveGenres()
                            genreProgress.value = n to pending.size
                            genreVersion.intValue++
                        }
                    }
                }.awaitAll()
            } finally {
                saveGenres()
                genreProgress.value = null
                genreVersion.intValue++
            }
        }
    }

    // --- Personas y «Porque viste…» ---
    /** Un actor, actriz, director o directora. */
    class Person(val id: String, val name: String, val job: String)
    /** Un título de TMDB para buscarlo en tu lista (sus nombres, ya limpios). */
    class Credit(val id: String, val kind: Kind, val keys: List<String>, val year: Int, val date: Int)

    private val peopleFound = ConcurrentHashMap<String, List<Person>>()
    private val credits = ConcurrentHashMap<String, List<Credit>>()
    private val mainOf = ConcurrentHashMap<String, List<String>>()

    // Parecidos, filmografías y repartos se guardan 30 días en el aparato: si no, habría que pedirlos en cada arranque
    private const val KEEP = 30L * 86_400_000L
    private val saved = ConcurrentHashMap<String, Pair<Long, String>>()
    @Volatile private var savedLoaded = false
    private fun savedFile() = file?.parentFile?.let { File(it, "parecidos1.tsv") }
    @Synchronized private fun loadSaved() {
        if (savedLoaded) return
        savedLoaded = true
        runCatching { savedFile()?.takeIf { it.exists() }?.forEachLine { l -> val p = l.split('\t', limit = 3); val t = p.getOrNull(1)?.toLongOrNull() ?: 0L; if (p.size == 3 && System.currentTimeMillis() - t < KEEP) saved[p[0]] = t to p[2] } }
    }
    private fun kept(k: String): String? { loadSaved(); return saved[k]?.second }
    @Synchronized private fun keep(k: String, v: String) {
        saved[k] = System.currentTimeMillis() to v
        while (saved.size > 150) saved.entries.minByOrNull { it.value.first }?.let { saved.remove(it.key) } ?: break
        runCatching { savedFile()?.writeText(saved.entries.joinToString("\n") { "${it.key}\t${it.value.first}\t${it.value.second}" }) }
    }
    private fun pack(l: List<Credit>) = l.joinToString(";") { "${it.id},${if (it.kind == Kind.SERIES) 's' else 'm'},${it.date},${it.keys.joinToString("|")}" }
    private fun unpack(t: String): List<Credit> = t.split(';').mapNotNull { x ->
        val p = x.split(',', limit = 4); val d = p.getOrNull(2)?.toIntOrNull() ?: return@mapNotNull null
        if (p.size < 4) null else Credit(p[0], if (p[1] == "s") Kind.SERIES else Kind.MOVIE, p[3].split('|').filter { it.isNotBlank() }, d / 10000, d)
    }

    /** Dirección y los cuatro primeros del reparto (sus id de TMDB). */
    suspend fun mainPeople(item: Item): List<String> {
        val k = "g" + item.key
        mainOf[k]?.let { return it }
        kept(k)?.let { t -> return t.split(',').filter { it.isNotBlank() }.also { mainOf[k] = it } }
        val series = item.kind == Kind.SERIES
        val o = get((if (series) "/tv/" else "/movie/") + (idOf(item) ?: return emptyList()), "append_to_response=credits") ?: return emptyList()
        val c = o.optJSONObject("credits")
        val head = if (series) o.optJSONArray("created_by").objects() else c?.optJSONArray("crew").objects().filter { it.optString("job") == "Director" }
        return (head.take(2) + c?.optJSONArray("cast").objects().take(4)).map { it.optString("id") }.filter { it.isNotBlank() }.distinct()
            .also { mainOf[k] = it; keep(k, it.joinToString(",")) }
    }

    private fun org.json.JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

    /** Gente del cine con ese nombre, de más a menos conocida. */
    suspend fun people(query: String): List<Person> {
        val q = titleKey(query)
        if (!configured() || q.length < 3) return emptyList()
        peopleFound[q]?.let { return it }
        val o = get("/search/person", "query=${enc(query.trim())}&include_adult=false") ?: return emptyList()
        val words = q.split(' ')
        return o.optJSONArray("results").objects().mapNotNull { p ->
            val name = p.optString("name")
            val dep = p.optString("known_for_department")
            val woman = p.optInt("gender") == 1
            val k = titleKey(name)
            if (name.isBlank() || p.optString("id").isBlank() || !words.all { it in k } || (dep != "Acting" && dep != "Directing")) null
            else Person(p.optString("id"), name, if (dep == "Directing") { if (woman) "Directora" else "Director" } else if (woman) "Actriz" else "Actor")
        }.take(8).also { if (peopleFound.size > 200) peopleFound.clear(); peopleFound[q] = it }
    }

    private fun credit(o: JSONObject, kind: Kind): Credit? {
        val id = o.optString("id").takeIf { it.isNotBlank() } ?: return null
        val series = kind == Kind.SERIES
        val names = listOf(o.optString(if (series) "name" else "title"), o.optString(if (series) "original_name" else "original_title"))
        val date = o.optString(if (series) "first_air_date" else "release_date").replace("-", "").take(8).toIntOrNull() ?: 0
        return Credit(id, kind, names.map { titleKey(clean(it).first) }.filter { it.isNotBlank() }.distinct(), date / 10000, date)
    }

    /** Todo lo que ha hecho una persona, como intérprete o en la dirección (sin concursos, noticias ni entrevistas). */
    suspend fun personCredits(id: String): List<Credit> {
        credits["p$id"]?.let { return it }
        kept("p$id")?.let { t -> return unpack(t).also { credits["p$id"] = it } }
        val o = get("/person/$id/combined_credits") ?: return emptyList()
        val skip = setOf(10763, 10764, 10767)
        val all = o.optJSONArray("cast").objects().filter { c ->
            val g = c.optJSONArray("genre_ids"); (0 until (g?.length() ?: 0)).none { g?.optInt(it) in skip } && !c.optString("character").contains("Self")
        } + o.optJSONArray("crew").objects().filter { it.optString("job") == "Director" || it.optString("job") == "Creator" }
        return all.mapNotNull { credit(it, if (it.optString("media_type") == "tv") Kind.SERIES else Kind.MOVIE) }
            .distinctBy { it.kind.name + it.id }.sortedByDescending { it.date }.also { credits["p$id"] = it; keep("p$id", pack(it)) }
    }

    /** Lo que TMDB recomienda a quien ha visto este título, en su orden. */
    suspend fun similar(item: Item): List<Credit> {
        val k = "s" + item.key
        credits[k]?.let { return it }
        kept(k)?.let { t -> return unpack(t).also { credits[k] = it } }
        val type = if (item.kind == Kind.SERIES) "tv" else "movie"
        val id = idOf(item) ?: return emptyList()
        val out = ArrayList<Credit>()
        for (page in 1..2) (get("/$type/$id/recommendations", "page=$page") ?: break).optJSONArray("results").objects().forEach { o -> credit(o, item.kind)?.let { out += it } }
        get("/$type/$id/similar")?.optJSONArray("results").objects().forEach { o -> credit(o, item.kind)?.let { out += it } }
        return out.distinctBy { it.id }.also { if (it.isNotEmpty()) { credits[k] = it; keep(k, pack(it)) } }
    }

    /** Id de TMDB de un título de tu lista: el del proveedor o, si no lo trae, buscándolo por su nombre. */
    suspend fun idOf(item: Item): String? {
        item.tmdb?.takeIf { it.isNotBlank() && it != "0" }?.let { return it }
        if (!configured() || item.kind == Kind.LIVE) return null
        val type = if (item.kind == Kind.SERIES) "tv" else "movie"
        val (q, year) = clean(item.name)
        if (q.isBlank()) return null
        val yp = year?.let { if (type == "tv") "&first_air_date_year=$it" else "&year=$it" } ?: ""
        return get("/search/$type", "query=${enc(q)}&include_adult=false$yp")?.optJSONArray("results")?.optJSONObject(0)?.optString("id")?.takeIf { it.isNotBlank() }
    }

    private suspend fun get(path: String, params: String = "", key: String = this.key): JSONObject? = withContext(Dispatchers.IO) {
        if (key.isBlank()) return@withContext null
        val v4 = key.length > 40 // el token de lectura (v4) es largo; la API key (v3) tiene 32 caracteres
        val q = buildString {
            append("https://api.themoviedb.org/3").append(path).append("?language=es-ES")
            if (params.isNotEmpty()) append("&").append(params)
            if (!v4) append("&api_key=").append(key)
        }
        val req = Request.Builder().url(q).header("Accept", "application/json").apply {
            if (v4) header("Authorization", "Bearer $key")
        }.build()
        runCatching {
            Http.client.newCall(req).execute().use { r -> if (r.isSuccessful) JSONObject(r.body?.string() ?: "{}") else null }
        }.getOrNull()
    }

    /** Comprueba que la clave funciona. */
    suspend fun test(key: String): Boolean = get("/configuration", key = key.trim()) != null

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    // Las expresiones se preparan una sola vez: antes se creaban de nuevo para cada título de la lista
    // (decenas de miles de veces) y en la tele las filas tardaban muchísimo en aparecer.
    private val RX_YEAR = Regex("""\b(19|20)\d{2}\b""")
    private val RX_PREFIX = Regex("""^\s*[A-Za-z]{2,3}\s*[\|:\-]\s*""")
    private val RX_BRACKETS = Regex("""[\(\[].*?[\)\]]""")
    private val RX_QUALITY = Regex("""\b(4K|UHD|FHD|HD|SD|HDR|VOSE|VO|DUAL|LATINO|CASTELLANO)\b""", RegexOption.IGNORE_CASE)
    private val RX_SPACES = Regex("""\s+""")
    private val RX_NOT_ALNUM = Regex("[^a-z0-9]+")

    /** Título limpio para buscar: sin año, calidad, idioma ni corchetes. */
    fun clean(title: String): Pair<String, String?> {
        val year = RX_YEAR.find(title)?.value
        val t = title
            .replace(RX_PREFIX, "")
            .replace(RX_BRACKETS, " ")
            .replace(RX_YEAR, " ")
            .replace(RX_QUALITY, " ")
            .replace(RX_SPACES, " ")
            .trim(' ', '-', '|', ':')
        return t to year
    }

    suspend fun providers(item: Item, fast: Boolean = false): List<Provider> {
        if (!configured() || item.kind == Kind.LIVE) return emptyList()
        cache[item.key]?.let { return it }
        val type = if (item.kind == Kind.SERIES) "tv" else "movie"
        val src = Repo.source
        var id: String? = item.tmdb?.takeIf { it.isNotBlank() && it != "0" } ?: if (fast) null else runCatching {
            if (item.kind == Kind.MOVIE) src?.movieDetails(item)?.tmdbId else src?.seriesDetails(item)?.details?.tmdbId
        }.getOrNull()?.takeIf { it.isNotBlank() && it != "0" }
        if (id == null) {
            val (q, year) = clean(item.name)
            if (q.isBlank()) return emptyList()
            val yp = year?.let { if (type == "tv") "&first_air_date_year=$it" else "&year=$it" } ?: ""
            val res = (get("/search/$type", "query=${enc(q)}&include_adult=false$yp") ?: return emptyList()).optJSONArray("results")
            id = res?.optJSONObject(0)?.optString("id")?.takeIf { it.isNotBlank() }
        }
        if (id == null) return emptyList<Provider>().also { cache[item.key] = it; remember(item.key, it) }
        val es = (get("/$type/$id/watch/providers") ?: return emptyList()).optJSONObject("results")?.optJSONObject("ES")
        val list = ArrayList<Provider>()
        for (kindKey in listOf("flatrate", "free", "ads")) {
            val arr = es?.optJSONArray(kindKey) ?: continue
            for (i in 0 until arr.length()) {
                val p = arr.optJSONObject(i) ?: continue
                val name = p.optString("provider_name")
                if (name.isBlank()) continue
                if (list.none { it.name == name }) {
                    list.add(Provider(name, p.optString("logo_path").takeIf { it.isNotBlank() }?.let { "https://image.tmdb.org/t/p/w92$it" }))
                }
            }
        }
        cache[item.key] = list
        remember(item.key, list)
        return list
    }
}
