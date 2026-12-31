package com.noirplus.desktop.data

import androidx.compose.runtime.mutableIntStateOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.text.Normalizer
import java.util.concurrent.ConcurrentHashMap

/**
 * Plataformas y géneros (datos de TMDB). Cada día GitHub prepara un archivo pequeño por plataforma
 * (lo mismo que usa la app de Android) y aquí se cruza con tu lista: rápido y sin miles de consultas.
 */
object Tmdb {
    val platforms = listOf("Netflix", "Disney+", "Max", "Prime Video", "Apple TV+", "Movistar Plus+", "SkyShowtime", "Filmin")

    /** Si un título está en varias plataformas, solo sale en la primera de esta lista (Netflix, HBO Max, Disney+, Apple TV+…). */
    val priority = listOf("Netflix", "Max", "Disney+", "Apple TV+", "Prime Video", "Movistar Plus+", "SkyShowtime", "Filmin")
    private val slugs = mapOf(
        "Netflix" to "netflix", "Disney+" to "disney", "Max" to "max", "Prime Video" to "prime", "Apple TV+" to "apple",
        "Movistar Plus+" to "movistar", "SkyShowtime" to "skyshowtime", "Filmin" to "filmin", TRENDING to "tendencias",
    )
    /** Lista especial: lo más visto ahora en plataformas en España (no es una plataforma). */
    const val TRENDING = "Tendencias"
    private const val URL = "https://jonatanmontero.es/noir/dl.php?f=catalog/"
    private val dir by lazy { File(AppDirs.root, "tmdb").apply { mkdirs() } }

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

    /** [last]: fecha del último capítulo emitido (solo series; 0 si no se sabe). */
    class Entry(val date: Int, val genres: List<Int>, val last: Int = 0, val rank: Int = 0, val season: Int = 0, val since: Int = 0) { val year get() = date / 10000 }

    class Catalog(val entries: Map<String, Entry>, val titles: Map<String, List<String>>) {
        fun match(p: Prep): String? {
            p.tmdb?.let { if (entries.containsKey(it)) return it }
            val ids = titles[p.key] ?: return null
            val year = p.year ?: return ids.firstOrNull()
            return ids.firstOrNull { val e = entries[it]; e == null || e.year == 0 || kotlin.math.abs(e.year - year) <= 1 }
        }
    }

    /** Título de tu lista preparado para cruzarlo (se calcula una vez). */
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
            .also { preps[k] = it }
    }

    private val marks = Regex("\\p{Mn}+")
    // Se preparan una sola vez: antes se creaban de nuevo para cada título de la lista (decenas de miles de veces)
    private val RX_YEAR = Regex("""\b(19|20)\d{2}\b""")
    private val RX_PREFIX = Regex("""^\s*[A-Za-z]{2,3}\s*[\|:\-]\s*""")
    private val RX_BRACKETS = Regex("""[\(\[].*?[\)\]]""")
    private val RX_QUALITY = Regex("""\b(4K|UHD|FHD|HD|SD|HDR|VOSE|VO|DUAL|LATINO|CASTELLANO)\b""", RegexOption.IGNORE_CASE)
    private val RX_SPACES = Regex("""\s+""")
    private val RX_NOT_ALNUM = Regex("[^a-z0-9]+")
    fun titleKey(s: String): String =
        marks.replace(Normalizer.normalize(s, Normalizer.Form.NFD), "").lowercase().replace(RX_NOT_ALNUM, " ").trim()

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

    private val catalogs = ConcurrentHashMap<String, Catalog>()
    private val locks = ConcurrentHashMap<String, Mutex>()
    /** Sube cada vez que llega un catálogo (para reordenar y rellenar filas). */
    val version = mutableIntStateOf(0)

    private fun type(kind: Kind) = if (kind == Kind.SERIES) "tv" else "movie"

    /** Catálogo de una plataforma: archivo del día (se descarga como mucho una vez al día). */
    suspend fun catalog(kind: Kind, group: String): Catalog? {
        val id = type(kind) + ":" + group
        catalogs[id]?.let { return it }
        return locks.getOrPut(id) { Mutex() }.withLock {
            catalogs[id]?.let { return@withLock it }
            load(type(kind), group)?.also { catalogs[id] = it; synchronized(version) { version.intValue++ } }
        }
    }

    /** Los archivos bajados antes de esta fecha no traen el inicio de temporada: se bajan otra vez. */
    private const val CAT_SINCE = 1798023600_000L
    private val failedAt = ConcurrentHashMap<String, Long>()
    /** Esperas cortas: una plataforma lenta no puede dejar todas las filas sin cargar. */
    private val catClient by lazy {
        Http.client.newBuilder().connectTimeout(8, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(15, java.util.concurrent.TimeUnit.SECONDS).callTimeout(30, java.util.concurrent.TimeUnit.SECONDS).build()
    }

    private suspend fun load(type: String, group: String): Catalog? = withContext(Dispatchers.IO) {
        val slug = slugs[group] ?: return@withContext null
        val name = "cat-$type-$slug.tsv.gz"
        val f = File(dir, name)
        val fresh = f.exists() && f.lastModified() > CAT_SINCE && System.currentTimeMillis() - f.lastModified() < 24L * 3600 * 1000
        // Si hace poco ha fallado, no se vuelve a esperar por ella: se usa la copia guardada
        if (!fresh && System.currentTimeMillis() - (failedAt[name] ?: 0L) > 5 * 60_000L) {
            failedAt[name] = System.currentTimeMillis()
            runCatching {
                val req = Request.Builder().url(URL + name).header("User-Agent", "NoirPlus-Desktop").build()
                catClient.newCall(req).execute().use { r ->
                    if (r.isSuccessful) {
                        val tmp = File(dir, "$name.tmp")
                        r.body?.byteStream()?.use { i -> tmp.outputStream().use { i.copyTo(it) } }
                        // Solo se acepta un archivo comprimido entero (no una página de error ni media descarga)
                        val ok = tmp.length() > 20 && runCatching {
                            java.util.zip.GZIPInputStream(tmp.inputStream()).use { it.copyTo(java.io.OutputStream.nullOutputStream()) }
                        }.isSuccess
                        if (ok) { f.delete(); tmp.renameTo(f); failedAt.remove(name) } else tmp.delete()
                    }
                }
            }
        }
        if (!f.exists()) return@withContext null
        runCatching {
            val entries = HashMap<String, Entry>(8192)
            val titles = HashMap<String, MutableList<String>>(16384)
            java.util.zip.GZIPInputStream(f.inputStream()).bufferedReader().useLines { lines ->
                for (line in lines) {
                    val p = line.split('\t')
                    if (p.size < 4) continue
                    val date = p[1].toIntOrNull() ?: 0
                    val genres = if (p[2].isEmpty()) emptyList() else p[2].split(',').mapNotNull { it.toIntOrNull() }
                    entries[p[0]] = Entry(date, genres, p.getOrNull(4)?.toIntOrNull() ?: 0, p.getOrNull(5)?.toIntOrNull() ?: 0, p.getOrNull(6)?.toIntOrNull() ?: 0, p.getOrNull(7)?.toIntOrNull() ?: 0)
                    if (p[3].isNotEmpty()) for (t in p[3].split('|')) titles.getOrPut(t) { ArrayList(1) }.add(p[0])
                }
            }
            Catalog(entries, titles)
        }.getOrNull()
    }

    // --- Logos de las plataformas (los prepara GitHub junto al catálogo) ---
    private var logos: Map<String, String>? = null
    private val logoLock = Mutex()
    suspend fun logo(group: String): String? {
        logos?.let { return it[group] }
        return logoLock.withLock {
            logos?.let { return@withLock it[group] }
            val f = File(dir, "logos.json")
            val m = withContext(Dispatchers.IO) {
                if (!(f.exists() && System.currentTimeMillis() - f.lastModified() < 7L * 24 * 3600 * 1000)) runCatching {
                    val req = Request.Builder().url(URL + "logos.json").header("User-Agent", "NoirPlus-Desktop").build()
                    Http.client.newCall(req).execute().use { r -> if (r.isSuccessful) r.body?.string()?.let { f.writeText(it) } }
                }
                runCatching { org.json.JSONObject(f.readText()).let { o -> o.keys().asSequence().associateWith { o.getString(it) } } }
                    .getOrDefault(emptyMap())
            }
            if (m.isNotEmpty()) logos = m
            m[group]
        }
    }

    // --- Carátula de respaldo (TMDB) cuando el proveedor no trae imagen ---
    private const val POSTER_KEY = "b5a63bce5d9e66d0a925f9736bd5d403"
    private val posterGate = Semaphore(6)
    private val posters = ConcurrentHashMap<String, String>()   // item.key -> URL ("" = buscada y sin resultado esta sesión)
    private val posterFile by lazy { File(dir, "posters.tsv") }
    @Volatile private var postersLoaded = false

    private fun loadPosters() {
        if (postersLoaded) return
        postersLoaded = true
        runCatching { if (posterFile.exists()) posterFile.forEachLine { l -> val p = l.split('\t'); if (p.size == 2 && p[1].isNotEmpty()) posters[p[0]] = p[1] } }
    }

    private fun tmdbGet(path: String, query: String): org.json.JSONObject? {
        val url = "https://api.themoviedb.org/3/$path?api_key=$POSTER_KEY&$query"
        val req = Request.Builder().url(url).header("User-Agent", "NoirPlus-Desktop").build()
        return runCatching { Http.client.newCall(req).execute().use { r -> if (r.isSuccessful) org.json.JSONObject(r.body!!.string()) else null } }.getOrNull()
    }

    // --- Imagen grande y logo del título (portada y fichas) ---
    class Art(val backdrop: String?, val logo: String?)
    private val arts = ConcurrentHashMap<String, Art>()
    private val artGate = Semaphore(3)
    private val artFile by lazy { File(dir, "imagenes.tsv") }
    private val artsLoaded by lazy {
        runCatching {
            // Cada 60 días se empieza de cero: salen imágenes nuevas y el archivo no crece sin fin
            if (artFile.exists()) {
                if (artFile.length() > 4_000_000 || System.currentTimeMillis() - artFile.lastModified() > 60L * 24 * 3600 * 1000) artFile.delete()
                else artFile.forEachLine { l -> val p = l.split('\t'); if (p.size == 3) arts[p[0]] = Art(p[1].ifEmpty { null }, p[2].ifEmpty { null }) }
            }
        }
        true
    }
    /** Lo ya buscado, al momento (o null si aún no se ha mirado). */
    fun artCached(item: Item): Art? = arts[item.key]

    /** Imagen sin letras y logo del título en TMDB (español, si no inglés). Se busca una vez y se guarda. */
    suspend fun art(item: Item, hint: String? = null): Art? {
        if (item.kind == Kind.LIVE) return null
        return withContext(Dispatchers.IO) {
            artsLoaded
            arts[item.key]?.let { return@withContext it }
            artGate.withPermit {
                arts[item.key]?.let { return@withPermit it }
                val t = type(item.kind)
                val p = prep(item)
                var id = hint?.takeIf { it.isNotBlank() && it != "0" } ?: p.tmdb ?: loaded(item.kind).firstNotNullOfOrNull { it.second.match(p) }
                if (id == null) {
                    val (q, y) = clean(item.name)
                    if (q.isBlank()) return@withPermit null
                    val yp = y?.let { "&" + (if (t == "tv") "first_air_date_year" else "year") + "=" + it } ?: ""
                    val r = tmdbGet("search/$t", "language=es-ES&include_adult=false&query=${java.net.URLEncoder.encode(q, "UTF-8")}$yp") ?: return@withPermit null
                    id = r.optJSONArray("results")?.optJSONObject(0)?.optString("id")?.takeIf { it.isNotBlank() }
                }
                val o = id?.let { tmdbGet("$t/$it/images", "include_image_language=es,en,null") ?: return@withPermit null }
                fun pick(list: String, langs: List<String?>): String? {
                    val a = o?.optJSONArray(list) ?: return null
                    val all = (0 until a.length()).mapNotNull { a.optJSONObject(it) }
                        .map { (if (it.isNull("iso_639_1")) null else it.optString("iso_639_1")) to it.optString("file_path") }
                        .filter { it.second.isNotBlank() && !it.second.endsWith(".svg") }
                    return langs.firstNotNullOfOrNull { l -> all.firstOrNull { it.first == l }?.second } ?: all.firstOrNull()?.second
                }
                val art = Art(pick("backdrops", listOf(null, "es", "en"))?.let { "https://image.tmdb.org/t/p/w1280$it" },
                    pick("logos", listOf("es", "en", null))?.let { "https://image.tmdb.org/t/p/w500$it" })
                arts[item.key] = art
                runCatching { synchronized(arts) { artFile.appendText("${item.key}\t${art.backdrop ?: ""}\t${art.logo ?: ""}\n") } }
                art
            }
        }
    }

    /** Carátula de respaldo (TMDB) cuando el proveedor no trae imagen. Se busca una vez por título y se guarda. */
    suspend fun poster(item: Item): String? {
        if (item.kind == Kind.LIVE) return null
        return withContext(Dispatchers.IO) {
            loadPosters()
            posters[item.key]?.let { return@withContext it.ifEmpty { null } }
            posterGate.withPermit {
                posters[item.key]?.let { return@withPermit it.ifEmpty { null } }
                val t = type(item.kind)
                var path: String? = null
                val id = item.tmdb?.takeIf { it.isNotBlank() && it != "0" }
                if (id != null) path = tmdbGet("$t/$id", "language=es-ES")?.optString("poster_path")?.takeIf { it.isNotBlank() }
                if (path == null) {
                    val (q, year) = clean(item.name)
                    if (q.isNotBlank()) {
                        val enc = java.net.URLEncoder.encode(q, "UTF-8")
                        val yp = year?.let { "&" + (if (t == "tv") "first_air_date_year" else "year") + "=" + it } ?: ""
                        path = tmdbGet("search/$t", "language=es-ES&include_adult=false&query=$enc$yp")
                            ?.optJSONArray("results")?.optJSONObject(0)?.optString("poster_path")?.takeIf { it.isNotBlank() }
                        if (path == null && year != null) {
                            path = tmdbGet("search/$t", "language=es-ES&include_adult=false&query=$enc")
                                ?.optJSONArray("results")?.optJSONObject(0)?.optString("poster_path")?.takeIf { it.isNotBlank() }
                        }
                    }
                }
                val url = path?.let { "https://image.tmdb.org/t/p/w500$it" } ?: ""
                posters[item.key] = url
                if (url.isNotEmpty()) runCatching { synchronized(this@Tmdb) { posterFile.appendText("${item.key}\t$url\n") } }
                url.ifEmpty { null }
            }
        }
    }

    suspend fun allCatalogs(kind: Kind): Map<String, Catalog> = coroutineScope {
        platforms.map { g -> async { g to catalog(kind, g) } }.awaitAll().mapNotNull { (g, c) -> c?.let { g to it } }.toMap()
    }

    private fun loaded(kind: Kind): List<Pair<String, Catalog>> {
        val t = type(kind) + ":"
        return catalogs.entries.filter { it.key.startsWith(t) }.map { it.key.removePrefix(t) to it.value }
    }

    /** Película: la plataforma en la que entró primero y desde cuándo, si se sabe. */
    fun platformSince(item: Item): Pair<String, Int>? {
        val p = prep(item)
        return loaded(Kind.MOVIE).mapNotNull { (g, c) -> c.match(p)?.let { c.entries[it]?.since }?.takeIf { it > 0 }?.let { g to it } }.minByOrNull { it.second }
    }

    /** Plataformas (de las ya cargadas) en las que está un título. */
    fun platformsOf(item: Item): List<String> {
        val p = prep(item)
        return loaded(item.kind).filter { it.first in platforms && it.second.match(p) != null }.map { it.first }
            .sortedBy { platforms.indexOf(it) }
    }

    /** Número de TMDB del título, si está en algún catálogo ya cargado. */
    fun tmdbIdOf(item: Item): String? {
        val p = prep(item)
        for ((_, c) in loaded(item.kind)) c.match(p)?.let { return it }
        return null
    }

    fun genresOf(item: Item): List<Int>? {
        val p = prep(item)
        for ((_, c) in loaded(item.kind)) c.match(p)?.let { id -> c.entries[id]?.genres?.let { return it } }
        return null
    }

    /** Fecha para «Últimos estrenos»: películas por su estreno; series por su último capítulo ya disponible. */
    fun releaseDate(item: Item): Int {
        val first = firstReleaseDate(item)
        return if (item.kind == Kind.SERIES) maxOf(first, lastEpisodeDate(item)) else first
    }

    /** Fecha de estreno de TMDB (aaaammdd); si no se conoce, el año del proveedor. */
    fun firstReleaseDate(item: Item): Int {
        val p = prep(item)
        var best = 0
        for ((_, c) in loaded(item.kind)) {
            val d = c.match(p)?.let { c.entries[it]?.date } ?: continue
            if (d > best) best = d
        }
        return if (best > 0) best else (p.year ?: 0) * 10000
    }

    /**
     * Series: fecha del último capítulo emitido que tu proveedor ya tiene (si salió ayer pero el proveedor no ha
     * actualizado la serie desde antes, cuenta el día de esa última actualización). 0 si no se sabe.
     */
    fun lastEpisodeDate(item: Item): Int {
        if (item.kind != Kind.SERIES) return 0
        val p = prep(item)
        var last = 0
        for ((_, c) in loaded(item.kind)) {
            val d = c.match(p)?.let { c.entries[it]?.last } ?: continue
            if (d > last) last = d
        }
        if (last == 0) return 0
        val t = item.added
        if (t <= 0) return last
        val ms = if (t > 100_000_000_000L) t else t * 1000
        val c = java.util.Calendar.getInstance().apply { timeInMillis = ms }
        val upd = c.get(java.util.Calendar.YEAR) * 10000 + (c.get(java.util.Calendar.MONTH) + 1) * 100 + c.get(java.util.Calendar.DAY_OF_MONTH)
        return minOf(last, upd)
    }

    /** Fecha en que empezó la temporada en curso (solo si no es la primera), o 0. */
    private fun seasonDate(item: Item): Int {
        val p = prep(item)
        var best = 0
        for ((_, c) in loaded(item.kind)) {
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

    private val MONTHS = listOf("ene", "feb", "mar", "abr", "may", "jun", "jul", "ago", "sep", "oct", "nov", "dic")
    fun fmtDay(t: Int): String? = fmt(t / 10000, t / 100 % 100, t % 100)
    private fun fmt(y: Int, m: Int, d: Int): String? = when {
        y < 1900 -> null
        m !in 1..12 -> "$y"
        d !in 1..31 -> "${MONTHS[m - 1]} $y"
        else -> "$d ${MONTHS[m - 1]} $y"
    }

    /** Para la ficha: «14 mar 2024», y en series con capítulos nuevos «2024 · Último capítulo: 12 nov 2026». */
    fun releaseLabel(item: Item, details: Details?): String? {
        val first = run {
            val t = runCatching { firstReleaseDate(item) }.getOrDefault(0)
            if (t % 10000 != 0) fmt(t / 10000, t / 100 % 100, t % 100)?.let { return@run it }
            details?.release?.let { r ->
                Regex("""(\d{4})-(\d{1,2})-(\d{1,2})""").find(r)?.let { m ->
                    val (y, mo, d) = m.destructured
                    fmt(y.toInt(), mo.toInt(), d.toInt())?.let { return@run it }
                }
            }
            (details?.year ?: item.year)?.takeIf { it.isNotBlank() }
        } ?: return null
        val last = lastEpisodeDate(item)
        return if (last > 0 && last > firstReleaseDate(item)) "$first · Último capítulo: " + (fmt(last / 10000, last / 100 % 100, last % 100) ?: "") else first
    }

    /** Lo más reciente primero (por fecha de estreno); a igualdad, lo último añadido. */
    fun byRelease(list: List<Item>): List<Item> =
        list.map { it to releaseDate(it) }
            .sortedWith(compareByDescending<Pair<Item, Int>> { it.second }.thenByDescending { it.first.added })
            .map { it.first }
}

/** Listas por plataforma / género / fuera de plataformas, a partir de tu propia lista. */
object Library {
    const val PLAT = "__plat:"
    const val GENRE = "__genre:"
    const val NO_PLAT = "__noplat"
    const val ALL = "__all"
    /** Lo último subido al servidor: "__new:desde-hasta" en días. */
    const val NEW = "__new:"
    /**
     * Estrenos por fecha real: "__rel:w0-7" (de hace 0 a 7 días; en series cuenta el último capítulo) y
     * "__rel:new90" (series que empezaron en los últimos 90 días).
     */
    const val REL = "__rel:"
    /** Recomendados para ti: por afinidad de géneros de lo que ves (Mi lista, terminado, continuar viendo). */
    const val RECO = "__reco"
    /** Lo más visto ahora en plataformas en España. */
    const val TREND = "__trend"

    /** Lo que ha hecho una persona ("__person:<id de TMDB>") y hay en tu lista. */
    const val PERSON = "__person:"
    /** Parecido a algo que has terminado ("__because:<clave>"). */
    const val BECAUSE = "__because:"

    fun isVirtual(id: String) = id.startsWith("__")
    fun isPlatform(id: String) = id.startsWith(PLAT) || id == NO_PLAT

    private val sagaCache = java.util.concurrent.ConcurrentHashMap<String, List<Item>>()
    /** Otras películas de la misma saga/colección que están en TU lista, en orden de estreno (incluye la actual). Vacío si no hay. */
    suspend fun saga(item: Item, tmdbId: String?): List<Item> = withContext(Dispatchers.Default) {
        if (item.kind != Kind.MOVIE) return@withContext emptyList()
        sagaCache[item.key]?.let { return@withContext it }
        val src = Repo.source ?: return@withContext emptyList()
        val parts = Imdb.collectionParts(item, tmdbId) ?: run { sagaCache[item.key] = emptyList(); return@withContext emptyList() }
        val cat = src.all(Kind.MOVIE)
        val cats = runCatching { Tmdb.allCatalogs(Kind.MOVIE) }.getOrNull()?.values ?: emptyList()
        val byId = HashMap<String, Item>()
        val byTitle = HashMap<String, Item>()
        for (m in cat) {
            val p = Tmdb.prep(m)
            val tid = p.tmdb ?: cats.firstNotNullOfOrNull { it.match(p) }
            if (tid != null && tid !in byId) byId[tid] = m
            if (p.key !in byTitle) byTitle[p.key] = m
        }
        val out = ArrayList<Item>()
        for ((tid, title, _) in parts) {
            val m = byId[tid] ?: byTitle[Tmdb.titleKey(Tmdb.clean(title).first)]
            if (m != null && out.none { it.key == m.key }) out += m
        }
        val res = if (out.size >= 2) out else emptyList()
        sagaCache[item.key] = res
        res
    }

    // ---------- Resultados guardados ----------
    // Cruzar tu lista entera con los catálogos cuesta: cada fila se calcula una vez y se guarda hasta que
    // cambien las listas, el perfil o el día. Así, al volver de una ficha, sale al momento.
    private class Hit(val stamp: String, val at: Long, val list: List<Item>)
    private val hits = ConcurrentHashMap<String, Hit>()
    private val gate = Semaphore(3)

    private fun baseStamp() = listOf(Repo.dataVersion.intValue, Store.profileId, Store.isKids, System.identityHashCode(Repo.source), daysAgo(0)).joinToString("|")
    private fun stamp(catId: String) = baseStamp() + when {
        // Solo cambia si cambia lo que ves o tu lista (no con cada ajuste que se guarda)
        catId == RECO -> "|r" + listOf(Store.watched(), Store.favorites().map { it.key }, Store.history().map { it.parent ?: it.key }.sorted()).hashCode() + "|" + Tmdb.version.intValue
        catId.startsWith(PLAT) || catId.startsWith(NEW) || catId == TREND || catId.startsWith(PERSON) || catId.startsWith(BECAUSE) -> ""
        else -> "|" + Tmdb.version.intValue
    } + if (sortable(catId)) "|o" + Store.rowSort else ""

    /** Filas que siguen el orden elegido en Ajustes: plataformas, géneros y carpetas del proveedor. */
    fun sortable(catId: String) = isPlatform(catId) || catId.startsWith(GENRE) || !isVirtual(catId)

    /** Todas salen ya por fecha de estreno: solo se reordena si en Ajustes hay otra cosa. */
    private suspend fun ordered(catId: String, l: List<Item>): List<Item> {
        val m = Store.rowSort
        if (m == "release" || !sortable(catId)) return l
        return withContext(Dispatchers.Default) {
            if (m == "added") l.sortedByDescending { it.added }
            else l.map { it to (Imdb.cached(it)?.rating ?: it.rating?.replace(',', '.')?.toFloatOrNull() ?: 0f) }
                .sortedWith(compareByDescending<Pair<Item, Float>> { it.second }.thenByDescending { it.first.added }).map { it.first }
        }
    }

    /** Lo ya calculado de una fila, al momento, o null. */
    fun peek(kind: Kind, catId: String): List<Item>? =
        hits["$kind|$catId"]?.takeIf { it.stamp == stamp(catId) && it.list.isNotEmpty() }?.list

    /** Fecha (aaaammdd) de hace n días. */
    fun daysAgo(n: Int): Int = java.time.LocalDate.now().minusDays(n.toLong()).let { it.year * 10000 + it.monthValue * 100 + it.dayOfMonth }

    suspend fun items(kind: Kind, catId: String): List<Item> {
        if (kind == Kind.LIVE) return compute(kind, catId)
        val key = "$kind|$catId"
        fun saved() = hits[key]?.takeIf { it.stamp == stamp(catId) && (it.list.isNotEmpty() || System.currentTimeMillis() - it.at < 60_000L) }?.list
        saved()?.let { return it }
        // Los catálogos se esperan fuera del turno, para no parar a las demás filas
        if (catId == TREND) Tmdb.catalog(kind, Tmdb.TRENDING) 
        else if (catId.startsWith(PERSON)) People.credits(catId.removePrefix(PERSON))
        else if (catId.startsWith(BECAUSE)) { val k = catId.removePrefix(BECAUSE); Repo.source?.all(kind)?.firstOrNull { it.key == k }?.let { People.similar(it) } }
        else if (!catId.startsWith(NEW)) Tmdb.allCatalogs(kind)
        return gate.withPermit {
            saved() ?: run {
                val base = baseStamp()
                ordered(catId, compute(kind, catId)).also { if (base == baseStamp()) hits[key] = Hit(stamp(catId), System.currentTimeMillis(), it) }
            }
        }
    }

    /** Fechas de toda la lista, calculadas una vez para todos los tramos de Estrenos. */
    private class Dated(val item: Item, val first: Int, val latest: Int)
    private val dated = HashMap<Kind, Pair<String, List<Dated>>>()
    private val datedLock = Mutex()
    private suspend fun datedAll(kind: Kind, src: Source): List<Dated> = datedLock.withLock {
        val st = baseStamp() + "|" + Tmdb.version.intValue
        dated[kind]?.takeIf { it.first == st }?.second ?: src.all(kind).filter { !it.image.isNullOrBlank() }
            .map { Dated(it, Tmdb.firstReleaseDate(it), Tmdb.releaseDate(it)) }.also { dated[kind] = st to it }
    }

    private suspend fun compute(kind: Kind, catId: String): List<Item> = withContext(Dispatchers.Default) {
        val src = Repo.source ?: return@withContext emptyList()
        if (kind == Kind.LIVE) return@withContext if (catId == ALL) src.all(kind) else src.items(kind, catId)
        when {
            catId == RECO -> {
                // El gusto sale de lo que has visto COMPLETO (>=95%) y de lo que tienes en Mi lista
                val need = Store.watched().toSet()
                val favKeys = Store.favorites().map { it.key }.toSet()
                // Si aún no hay nada de eso (aparato nuevo, p. ej.), vale lo que tienes a medias
                val seedKeys = (need + favKeys).ifEmpty { Store.history().map { it.parent ?: it.key }.toSet() }
                if (seedKeys.isEmpty()) return@withContext emptyList()
                val seeds = ArrayList<Item>()
                for (k in listOf(Kind.MOVIE, Kind.SERIES)) seeds += src.all(k).filter { it.key in seedKeys }
                val seen = (need + Store.history().map { it.parent ?: it.key } + Store.history().map { it.key } + Store.favorites().map { it.key }).toSet()
                // Peso por género de TMDB a partir de todo lo que te gusta (pelis y series)
                val weight = HashMap<Int, Int>()
                for (k in listOf(Kind.MOVIE, Kind.SERIES)) {
                    runCatching { Tmdb.allCatalogs(k) }
                    seeds.filter { it.kind == k }.forEach { s -> Tmdb.genresOf(s)?.forEach { g -> weight[g] = (weight[g] ?: 0) + 1 } }
                }
                // Mientras TMDB aún no sabe los géneros de lo que terminaste, mostramos lo más reciente
                // (sin lo ya visto) para que la fila no salga vacía; luego se afina por gustos.
                if (weight.isEmpty()) return@withContext src.all(kind).asSequence()
                    .filter { it.key !in seen && !it.image.isNullOrBlank() }
                    .distinctBy { Tmdb.prep(it).key }
                    .sortedByDescending { it.added }
                    .map { it }.take(40).toList()
                runCatching { Tmdb.allCatalogs(kind) }
                src.all(kind).asSequence()
                    .filter { it.key !in seen && !it.image.isNullOrBlank() }
                    .mapNotNull { i -> val g = Tmdb.genresOf(i) ?: return@mapNotNull null
                        val s = g.sumOf { weight[it] ?: 0 }; if (s > 0) i to s else null }
                    .distinctBy { Tmdb.prep(it.first).key }
                    .sortedWith(compareByDescending<Pair<Item, Int>> { it.second }.thenByDescending { it.first.added })
                    .map { it.first }.take(40).toList()
            }
            catId.startsWith(PERSON) -> People.inMyList(kind, People.credits(catId.removePrefix(PERSON)))
            catId.startsWith(BECAUSE) -> {
                val k = catId.removePrefix(BECAUSE)
                val seed = src.all(kind).firstOrNull { it.key == k } ?: return@withContext emptyList()
                // Sin lo que ya has visto o tienes a medias
                val seen = (Store.watched() + Store.history().map { h -> h.parent ?: h.key } + k).toSet()
                People.inMyList(kind, People.similar(seed), seen).take(40)
            }
            catId == TREND -> {
                val c = Tmdb.catalog(kind, Tmdb.TRENDING) ?: return@withContext emptyList()
                src.all(kind).asSequence().map { Tmdb.prep(it) }
                    .mapNotNull { p -> c.match(p)?.let { c.entries[it]?.rank }?.takeIf { it > 0 }?.let { p to it } }
                    .distinctBy { it.first.key }.sortedBy { it.second }.map { it.first.item }.toList()
            }
            catId.startsWith(PLAT) -> {
                val g = catId.removePrefix(PLAT)
                val c = Tmdb.catalog(kind, g) ?: return@withContext emptyList()
                // Sin repetir: lo que también está en una plataforma más importante solo sale allí
                val higher = Tmdb.priority.takeWhile { it != g }.mapNotNull { runCatching { Tmdb.catalog(kind, it) }.getOrNull() }
                src.all(kind).asSequence().map { Tmdb.prep(it) }
                    .filter { p -> higher.none { it.match(p) != null } }
                    .mapNotNull { p -> c.match(p)?.let { _ -> p to Tmdb.releaseDate(p.item) } }
                    .distinctBy { it.first.key }.sortedByDescending { it.second }.map { it.first.item }.toList()
            }
            catId.startsWith(REL) -> {
                val spec = catId.removePrefix(REL)
                Tmdb.allCatalogs(kind)
                // Solo las que tienen carátula, para que Estrenos no salga con huecos
                val all = datedAll(kind, src)
                if (spec.startsWith("new")) {
                    val from = daysAgo(spec.removePrefix("new").toIntOrNull() ?: 90); val today = daysAgo(0)
                    all.filter { it.first in from..today && it.first % 10000 != 0 }.sortedByDescending { it.first }.map { it.item }
                } else {
                    // Tramos seguidos, sin repetir el día del borde
                    val r = spec.removePrefix("w").split('-').map { it.toIntOrNull() ?: 0 }
                    val x = r.getOrElse(0) { 0 }
                    val hi = daysAgo(if (x == 0) 0 else x + 1); val lo = daysAgo(r.getOrElse(1) { 7 })
                    all.filter { it.latest in lo..hi }.sortedByDescending { it.latest }.map { it.item }
                }
            }
            catId.startsWith(NEW) -> {
                val r = catId.removePrefix(NEW).split('-').map { it.toLongOrNull() ?: 0 }
                val now = System.currentTimeMillis() / 1000
                src.all(kind).filter { it.added in (now - r.getOrElse(1) { 7 } * 86_400)..(now - r.getOrElse(0) { 0 } * 86_400) }
                    .sortedByDescending { it.added }
            }
            catId == NO_PLAT -> {
                val cats = Tmdb.allCatalogs(kind).values
                Tmdb.byRelease(src.all(kind).filter { i -> val p = Tmdb.prep(i); cats.none { it.match(p) != null } })
            }
            catId.startsWith(GENRE) -> {
                val g = catId.removePrefix(GENRE).toIntOrNull() ?: return@withContext emptyList()
                Tmdb.allCatalogs(kind)
                Tmdb.byRelease(src.all(kind).filter { Tmdb.genresOf(it)?.contains(g) == true }.distinctBy { Tmdb.prep(it).key })
            }
            else -> {
                Tmdb.allCatalogs(kind)
                Tmdb.byRelease(if (catId == ALL) src.all(kind) else src.items(kind, catId))
            }
        }
    }
}
