package com.noirplus.tv.data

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

    fun isVirtual(catId: String) = catId.startsWith("__")
    fun isPlatformList(catId: String) = catId.startsWith(PLAT) || catId == NO_PLAT

    private suspend fun visibleAll(kind: Kind): List<Item> {
        val src = Repo.source ?: return emptyList()
        val prefs = Repo.prefs
        return src.all(kind).filter { prefs.visible(kind, it.categoryId) }
    }

    private fun List<Item>.newest() =
        sortedWith(compareByDescending<Item> { it.added }.thenByDescending { it.year?.toIntOrNull() ?: 0 })

    /** Fecha (aaaammdd) de hace n días, para los tramos de Estrenos. */
    private fun ymdDaysAgo(n: Int): Int {
        val c = java.util.Calendar.getInstance()
        c.add(java.util.Calendar.DAY_OF_YEAR, -n)
        return c.get(java.util.Calendar.YEAR) * 10000 + (c.get(java.util.Calendar.MONTH) + 1) * 100 + c.get(java.util.Calendar.DAY_OF_MONTH)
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

    /** Títulos de una carpeta real o virtual. */
    suspend fun items(kind: Kind, catId: String): List<Item> = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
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
                    .mapNotNull { p -> c.match(p)?.let { _ -> p to Tmdb.releaseDate(p.item) } }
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
                val seedKeys = need + favKeys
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
                if (weight.isEmpty()) return@withContext items(kind, TREND).filter { it.key !in seen }.take(40)
                val cats = Tmdb.allCatalogs(kind).values
                visibleAll(kind).asSequence()
                    .filter { it.key !in seen && !it.image.isNullOrBlank() }
                    .mapNotNull { i -> val g = Tmdb.genresOf(i, cats) ?: return@mapNotNull null
                        val s = g.sumOf { weight[it] ?: 0 }; if (s > 0) i to s else null }
                    .distinctBy { Tmdb.prep(it.first).key }
                    .sortedWith(compareByDescending<Pair<Item, Int>> { it.second }.thenByDescending { it.first.added })
                    .map { it.first }.take(40).toList()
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
                val base = visibleAll(kind).filter { !it.image.isNullOrBlank() }
                when {
                    // Series nuevas: estrenadas de cero (temporada 1, capítulo 1) en los últimos N días,
                    // por la fecha de estreno de la propia serie (no por el último capítulo).
                    spec.startsWith("new") -> {
                        val from = ymdDaysAgo(spec.removePrefix("new").toIntOrNull() ?: 90)
                        base.asSequence().map { it to Tmdb.firstReleaseDate(it) }
                            .filter { it.second >= from && it.second % 10000 != 0 }
                            .sortedByDescending { it.second }
                            .map { it.first }.toList()
                    }
                    // Tramo por fecha de estreno real: "w<desde>-<hasta>" en días.
                    // En series cuenta el último capítulo emitido (releaseDate ya hace ese máximo).
                    spec.startsWith("w") -> {
                        val r = spec.removePrefix("w").split('-')
                        val hi = ymdDaysAgo(r.getOrNull(0)?.toIntOrNull() ?: 0)
                        val lo = ymdDaysAgo(r.getOrNull(1)?.toIntOrNull() ?: 7)
                        base.asSequence().map { it to Tmdb.releaseDate(it) }
                            .filter { it.second in lo..hi }
                            .sortedByDescending { it.second }
                            .map { it.first }.toList()
                    }
                    // Compatibilidad con ids antiguos por año ("2026", "<2023")
                    else -> {
                        val pred: (Int) -> Boolean = if (spec.startsWith("<")) {
                            val m = spec.drop(1).toIntOrNull() ?: 0; { it in 1..m }
                        } else {
                            val y = spec.toIntOrNull() ?: 0; { it == y }
                        }
                        Tmdb.byRelease(base.filter { pred(it.year?.toIntOrNull() ?: 0) })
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
                visibleAll(kind).filter { i -> val p = Tmdb.prep(i); cats.none { it.match(p) != null } }.newest()
            }
            catId.startsWith(GENRE) -> {
                val g = catId.removePrefix(GENRE).toIntOrNull() ?: return@withContext emptyList()
                val cats = Tmdb.allCatalogs(kind).values
                visibleAll(kind).filter { Tmdb.genresOf(it, cats)?.contains(g) == true }
                    .distinctBy { Tmdb.prep(it).key }.newest()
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
