package com.noirplus.tv.data

import com.noirplus.tv.ui.sortedFor
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit

/**
 * Listas "virtuales" de Películas/Series además de las carpetas del proveedor:
 * por plataforma (Netflix, Disney+…), fuera de plataformas y por género. Todo sale de tu propia lista,
 * cruzada con los catálogos de TMDB.
 */
object Library {
    const val PLAT = "__plat:"
    const val GENRE = "__genre:"
    const val NO_PLAT = "__noplat"
    /** Lo último subido al servidor en los últimos N días (aunque sean títulos antiguos). */
    const val NEW = "__new:"
    /** Estrenos: por año de estreno ("__rel:2026" un año, "__rel:<2023" ese año y anteriores). */
    const val REL = "__rel:"
    /** Lo más visto ahora en plataformas en España que hay en tu lista, en orden. */
    const val TREND = "__trend"
    /** Recomendados para ti: por afinidad de géneros de lo que ves (Mi lista, valoraciones, terminado, continuar viendo). */
    const val RECO = "__reco"

    /** Lo que ha hecho una persona ("__person:<id de TMDB>") y hay en tu lista. */
    const val PERSON = "__person:"
    /** Parecido a algo que has terminado ("__because:<clave>"). */
    const val BECAUSE = "__because:"

    fun isVirtual(catId: String) = catId.startsWith("__")
    fun isPlatformList(catId: String) = catId.startsWith(PLAT) || catId == NO_PLAT

    private suspend fun visibleAll(kind: Kind): List<Item> {
        val src = Repo.source ?: return emptyList()
        val prefs = Repo.prefs
        return src.all(kind).filter { prefs.visible(kind, it.categoryId) }
    }

    /** Fecha (aaaammdd) de hace n días, para los tramos de Estrenos. */
    fun daysAgo(n: Int): Int {
        val c = java.util.Calendar.getInstance()
        c.add(java.util.Calendar.DAY_OF_YEAR, -n)
        return c.get(java.util.Calendar.YEAR) * 10000 + (c.get(java.util.Calendar.MONTH) + 1) * 100 + c.get(java.util.Calendar.DAY_OF_MONTH)
    }

    /** De unos títulos de TMDB, los que hay en tu lista, en el mismo orden. */
    private suspend fun inMyList(kind: Kind, wanted: List<Tmdb.Credit>, skip: Set<String> = emptySet()): List<Item> {
        val l = wanted.filter { it.kind == kind }
        if (l.isEmpty()) return emptyList()
        val byId = HashMap<String, Int>()
        val byTitle = HashMap<String, MutableList<Int>>()
        l.forEachIndexed { i, c -> byId[c.id] = i; c.keys.forEach { byTitle.getOrPut(it) { ArrayList(1) }.add(i) } }
        val found = arrayOfNulls<Item>(l.size)
        for (m in visibleAll(kind)) {
            if (m.key in skip) continue
            val p = Tmdb.prep(m)
            val i = p.tmdb?.let { byId[it] } ?: if (p.tmdb != null) null
                else byTitle[p.key]?.firstOrNull { val y = l[it].year; val mine = p.year; mine == null || y == 0 || kotlin.math.abs(y - mine) <= 1 }
            if (i != null && found[i] == null) found[i] = m
        }
        return found.filterNotNull()
    }

    /** Para la fila «Porque viste…»: lo último que has terminado y de lo que hay al menos 5 títulos parecidos en tu lista. */
    suspend fun because(): Item? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
        if (!Tmdb.configured()) return@withContext null
        val src = Repo.source ?: return@withContext null
        val keys = Repo.prefs.watched().take(6)
        if (keys.isEmpty()) return@withContext null
        val mine = HashMap<String, Item>()
        for (k in listOf(Kind.MOVIE, Kind.SERIES)) visibleAll(k).forEach { if (it.key in keys) mine[it.key] = it }
        keys.firstNotNullOfOrNull { k -> mine[k]?.takeIf { items(it.kind, BECAUSE + it.key).size >= 5 } }
    }

    private val sagaCache = java.util.concurrent.ConcurrentHashMap<String, List<Item>>()
    /** Otras películas de la misma saga/colección que están en TU lista, en orden de estreno (incluye la actual). Vacío si no hay. */
    suspend fun saga(item: Item, tmdbId: String?): List<Item> = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
        if (item.kind != Kind.MOVIE) return@withContext emptyList()
        sagaCache[item.key]?.let { return@withContext it }
        val parts = Tmdb.collectionParts(item, tmdbId) ?: run { sagaCache[item.key] = emptyList(); return@withContext emptyList() }
        val cat = visibleAll(Kind.MOVIE)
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
    // Cruzar tu lista entera con los catálogos cuesta mucho en la tele. Cada fila se calcula una vez y se
    // guarda hasta que cambien las listas, el perfil, las carpetas ocultas o el día.
    private class Hit(val stamp: String, val at: Long, val list: List<Item>)
    private val hits = java.util.concurrent.ConcurrentHashMap<String, Hit>()
    /** En la tele, las filas se calculan de una en una (en orden), para que la primera salga cuanto antes. */
    private val gate by lazy { Semaphore(if (Repo.prefs.isLowEnd) 1 else 3) }

    private fun baseStamp(): String {
        val p = Repo.prefs
        return listOf(Repo.dataVersion.intValue, p.profileId, p.isKids, p.hidden.hashCode(), p.locked.hashCode(),
            p.unlocked || p.pin.isEmpty(), System.identityHashCode(Repo.source), daysAgo(0)).joinToString("|")
    }

    private fun stamp(catId: String): String = baseStamp() + when {
        catId.startsWith(GENRE) -> "|g" + Tmdb.genreVersion.intValue
        catId == RECO -> "|r" + Repo.prefs.changes.intValue
        else -> ""
    } + if (sortable(catId)) "|o" + Repo.prefs.defaultSort.name else ""

    /** Filas que siguen el orden elegido en Ajustes: plataformas, géneros y carpetas del proveedor. */
    private fun sortable(catId: String) = catId.startsWith(PLAT) || catId.startsWith(GENRE) || catId == NO_PLAT || !isVirtual(catId)

    /** Todas salen ya por fecha de estreno: solo se reordena si en Ajustes hay otra cosa. */
    private suspend fun ordered(kind: Kind, catId: String, l: List<Item>): List<Item> {
        val m = Repo.prefs.defaultSort
        if (kind == Kind.LIVE || m == com.noirplus.tv.ui.SortMode.RECENT || !sortable(catId)) return l
        return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { l.sortedFor(m) }
    }

    /** Lo ya calculado de una fila, al momento (para pintar sin esperar al volver atrás), o null. */
    fun peek(kind: Kind, catId: String): List<Item>? {
        val h = hits["$kind|$catId"] ?: return null
        val same = if (catId == RECO) h.stamp.startsWith(baseStamp()) else h.stamp == stamp(catId)
        return h.list.takeIf { same && it.isNotEmpty() }
    }

    /** Títulos de una carpeta real o virtual. */
    suspend fun items(kind: Kind, catId: String): List<Item> {
        val key = "$kind|$catId"
        val st = stamp(catId)
        fun saved() = hits[key]?.takeIf { it.stamp == st && (it.list.isNotEmpty() || System.currentTimeMillis() - it.at < 60_000L) }?.list
        saved()?.let { return it }
        // Las descargas se esperan fuera del turno, para no parar a las demás filas
        prefetch(kind, catId)
        val asked = System.currentTimeMillis()
        return gate.withPermit {
            saved() ?: run {
                val t = System.currentTimeMillis()
                val whole = if (kind == Kind.LIVE || catId.startsWith(NEW)) null
                    else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { runCatching { visibleAll(kind) }.getOrNull()?.also { Tmdb.loadPreps(kind, it) } }
                ordered(kind, catId, compute(kind, catId)).also {
                    if (whole != null) Tmdb.savePreps(kind, whole)
                    hits[key] = Hit(st, System.currentTimeMillis(), it)
                    android.util.Log.d("NoirFilas", "$key: ${it.size} en ${System.currentTimeMillis() - t} ms (turno: ${t - asked} ms)")
                }
            }
        }
    }

    private suspend fun prefetch(kind: Kind, catId: String) {
        if (kind == Kind.LIVE || !Tmdb.configured()) return
        try {
            when {
                catId == TREND -> Tmdb.catalog(kind, Tmdb.TRENDING)
                catId.startsWith(PERSON) -> Tmdb.personCredits(catId.removePrefix(PERSON))
                catId.startsWith(BECAUSE) -> { val k = catId.removePrefix(BECAUSE); Repo.source?.all(kind)?.firstOrNull { it.key == k }?.let { Tmdb.similar(it) } }
                catId == RECO -> { Tmdb.allCatalogs(Kind.MOVIE); Tmdb.allCatalogs(Kind.SERIES); Tmdb.catalog(kind, Tmdb.TRENDING) }
                catId.startsWith(PLAT) -> {
                    val g = catId.removePrefix(PLAT)
                    Tmdb.catalog(kind, g)
                    Platforms.priority.takeWhile { it != g }.forEach { Tmdb.catalog(kind, it) }
                }
                catId == NO_PLAT || catId.startsWith(GENRE) || catId.startsWith(REL) -> Tmdb.allCatalogs(kind)
            }
        } catch (c: kotlinx.coroutines.CancellationException) { throw c } catch (_: Throwable) {}
    }

    /** Fechas de estreno de toda la lista, calculadas una vez para todos los tramos de Estrenos. */
    private class Dated(val item: Item, val first: Int, val latest: Int)
    private var datedStamp = HashMap<Kind, String>()
    private val dated = HashMap<Kind, List<Dated>>()
    private val datedLock = Mutex()
    private suspend fun datedAll(kind: Kind): List<Dated> = datedLock.withLock {
        val st = baseStamp() + "|c" + Tmdb.catalogsVersion.intValue
        dated[kind]?.takeIf { datedStamp[kind] == st } ?: visibleAll(kind)
            .filter { !it.image.isNullOrBlank() }
            .map { Dated(it, Tmdb.firstReleaseDate(it), Tmdb.releaseDate(it)) }
            .also { dated[kind] = it; datedStamp[kind] = st }
    }

    private suspend fun compute(kind: Kind, catId: String): List<Item> = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
        val src = Repo.source ?: return@withContext emptyList()
        when {
            catId == com.noirplus.tv.ui.ALL_ID -> visibleAll(kind)
            catId.startsWith(PLAT) -> {
                val g = catId.removePrefix(PLAT)
                val c = Tmdb.catalog(kind, g) ?: return@withContext emptyList()
                // Sin repetir: lo que también está en una plataforma más importante solo sale allí
                val higher = Platforms.priority.takeWhile { it != g }.mapNotNull { runCatching { Tmdb.catalog(kind, it) }.getOrNull() }
                // Lo último estrenado primero (por fecha de estreno, no por cuándo lo añadió el proveedor)
                visibleAll(kind).asSequence().map { Tmdb.prep(it) }
                    .filter { p -> c.match(p) != null && higher.none { it.match(p) != null } }
                    .map { p -> p to Tmdb.releaseDate(p.item) }
                    .distinctBy { it.first.key }
                    .sortedByDescending { it.second }
                    .map { it.first.item }.toList()
            }
            catId == RECO -> {
                if (kind == Kind.LIVE) return@withContext emptyList()
                val prefs = Repo.prefs
                // El gusto sale de lo que has visto COMPLETO (>=95%) y de lo que tienes en Mi lista
                val need = prefs.watched().toSet()
                val favKeys = prefs.favorites().map { it.key }.toSet()
                // Si aún no hay nada de eso (tele nueva, p. ej.), vale lo que tienes a medias
                val seedKeys = (need + favKeys).ifEmpty { prefs.history().map { it.parent ?: it.key }.toSet() }
                if (seedKeys.isEmpty()) return@withContext emptyList()
                val seeds = ArrayList<Item>()
                for (k in listOf(Kind.MOVIE, Kind.SERIES)) seeds += src.all(k).filter { it.key in seedKeys }
                // No recomendar lo que ya has visto, lo que tienes a medias ni lo que está en Mi lista
                val seen = (need + prefs.history().map { it.parent ?: it.key } + prefs.history().map { it.key } + prefs.favorites().map { it.key }).toSet()
                // Peso por género de TMDB a partir de todo lo que te gusta (de pelis y series)
                val weight = HashMap<Int, Int>()
                for (k in listOf(Kind.MOVIE, Kind.SERIES)) {
                    val cats = runCatching { Tmdb.allCatalogs(k) }.getOrNull()?.values ?: continue
                    seeds.filter { it.kind == k }.forEach { s -> Tmdb.genresOf(s, cats)?.forEach { g -> weight[g] = (weight[g] ?: 0) + 1 } }
                }
                // Mientras TMDB aún no sabe los géneros de lo que terminaste, mostramos lo que está
                // en tendencia (sin lo ya visto) para que la fila no salga vacía; luego se afina por gustos.
                if (weight.isEmpty()) return@withContext compute(kind, TREND).filter { it.key !in seen }.take(40)
                val cats = Tmdb.allCatalogs(kind).values
                visibleAll(kind).asSequence()
                    .filter { it.key !in seen && !it.image.isNullOrBlank() }
                    .mapNotNull { i -> val g = Tmdb.genresOf(i, cats) ?: return@mapNotNull null
                        val s = g.sumOf { weight[it] ?: 0 }; if (s > 0) i to s else null }
                    .distinctBy { Tmdb.prep(it.first).key }
                    .sortedWith(compareByDescending<Pair<Item, Int>> { it.second }.thenByDescending { it.first.added })
                    .map { it.first }.take(40).toList()
            }
            catId.startsWith(PERSON) -> inMyList(kind, Tmdb.personCredits(catId.removePrefix(PERSON)))
            catId.startsWith(BECAUSE) -> {
                val k = catId.removePrefix(BECAUSE)
                val it = src.all(kind).firstOrNull { it.key == k } ?: return@withContext emptyList()
                // Sin lo que ya has visto o tienes a medias
                val seen = (Repo.prefs.watched() + Repo.prefs.history().map { h -> h.parent ?: h.key } + k).toSet()
                inMyList(kind, Tmdb.similar(it), seen).take(40)
            }
            catId == TREND -> {
                val c = Tmdb.catalog(kind, Tmdb.TRENDING) ?: return@withContext emptyList()
                visibleAll(kind).asSequence().map { Tmdb.prep(it) }
                    .mapNotNull { p -> c.rankOf(p).takeIf { it > 0 }?.let { p to it } }
                    .distinctBy { it.first.key }
                    .sortedBy { it.second }
                    .map { it.first.item }.toList()
            }
            catId.startsWith(REL) -> {
                if (kind != Kind.LIVE && Tmdb.configured()) runCatching { Tmdb.allCatalogs(kind) }
                val spec = catId.removePrefix(REL)
                // Solo las que tienen carátula, para que Estrenos no salga con huecos
                val all = datedAll(kind)
                when {
                    // Series nuevas: estrenadas de cero (temporada 1, capítulo 1) en los últimos N días,
                    // por la fecha de estreno de la propia serie (no por el último capítulo).
                    spec.startsWith("new") -> {
                        val from = daysAgo(spec.removePrefix("new").toIntOrNull() ?: 90)
                        val today = daysAgo(0)
                        all.filter { it.first in from..today && it.first % 10000 != 0 }.sortedByDescending { it.first }.map { it.item }
                    }
                    // Tramo por fecha de estreno real: "w<desde>-<hasta>" en días, sin repetir el día del borde.
                    // En series cuenta el último capítulo emitido.
                    spec.startsWith("w") -> {
                        val r = spec.removePrefix("w").split('-')
                        val a = r.getOrNull(0)?.toIntOrNull() ?: 0
                        val hi = daysAgo(if (a == 0) 0 else a + 1)
                        val lo = daysAgo(r.getOrNull(1)?.toIntOrNull() ?: 7)
                        all.filter { it.latest in lo..hi }.sortedByDescending { it.latest }.map { it.item }
                    }
                    // Compatibilidad con ids antiguos por año ("2026", "<2023")
                    else -> {
                        val old = spec.startsWith("<")
                        val y = spec.removePrefix("<").toIntOrNull() ?: 0
                        all.filter { val iy = it.item.year?.toIntOrNull() ?: 0; if (old) iy in 1..y else iy == y }
                            .sortedByDescending { it.latest }.map { it.item }
                    }
                }
            }
            catId.startsWith(NEW) -> {
                // "__new:desde-hasta" en días (p. ej. 1-7 = de ayer a hace una semana)
                val (a, b) = catId.removePrefix(NEW).split('-').map { it.toLongOrNull() ?: 0 }.let { it.getOrElse(0) { 0 } to it.getOrElse(1) { 7 } }
                val now = System.currentTimeMillis() / 1000
                visibleAll(kind).filter { it.added in (now - b * 86_400)..(now - a * 86_400) }.sortedByDescending { it.added }
            }
            catId == NO_PLAT -> {
                val cats = Tmdb.allCatalogs(kind).values
                visibleAll(kind).filter { i -> val p = Tmdb.prep(i); cats.none { it.match(p) != null } }.let { Tmdb.byRelease(it) }
            }
            catId.startsWith(GENRE) -> {
                val g = catId.removePrefix(GENRE).toIntOrNull() ?: return@withContext emptyList()
                val cats = Tmdb.allCatalogs(kind).values
                // Por fecha de estreno, como en Plataformas (en series cuenta el último capítulo)
                Tmdb.byRelease(visibleAll(kind).filter { Tmdb.genresOf(it, cats)?.contains(g) == true }
                    .distinctBy { Tmdb.prep(it).key })
            }
            else -> {
                // Carpetas del proveedor: también por fecha de estreno de TMDB
                if (kind != Kind.LIVE && Tmdb.configured()) runCatching { Tmdb.allCatalogs(kind) }
                val l = src.items(kind, catId)
                if (kind == Kind.LIVE) l else Tmdb.byRelease(l)
            }
        }
    }
}
