package com.noirplus.tv.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Lleva la cuenta de lo que ves de verdad (sin lo que adelantas), por perfil. Las reglas están en [Taste]. */
object Seen {
    private var pid = -1
    private var recs: LinkedHashMap<String, Taste.Rec> = LinkedHashMap()
    private var lastKey = ""; private var lastPos = 0L; private var lastAt = 0L
    private var dirty = false

    private fun load(): LinkedHashMap<String, Taste.Rec> {
        val p = Repo.prefs
        if (pid != p.profileId) { pid = p.profileId; recs = Taste.read(p.tasteText); dirty = false; p.keepOldWatched() }
        return recs
    }

    @Synchronized fun <T> read(f: (Map<String, Taste.Rec>) -> T): T = f(load())

    /** Se llama cada segundo mientras el vídeo avanza. */
    @Synchronized fun tick(r: PlayRequest, pos: Long, dur: Long) {
        if (r.isLive) return
        val now = System.currentTimeMillis()
        val moved = if (r.key == lastKey) Taste.played(lastPos, pos, now - lastAt) else 0L
        lastKey = r.key; lastPos = pos; lastAt = now
        if (moved == 0L) return
        val all = load()
        val title = r.parent ?: r.key
        val before = if (title in all) 0L else Repo.prefs.progress(r.key)?.position ?: 0L
        val ep = r.episodes.getOrNull(r.episodeIndex); val next = r.episodes.getOrNull(r.episodeIndex + 1)
        val last = ep != null && (next == null || next.season != ep.season)
        val crossed = (all[title]?.ms ?: 0L) < Taste.MIN_SHOW
        val finished = Taste.add(all, title, r.key, moved, pos, dur, last, before, now)
        dirty = true
        if (finished || (crossed && (all[title]?.ms ?: 0L) >= Taste.MIN_SHOW)) flush()
    }

    @Synchronized fun flush() {
        if (!dirty || pid != Repo.prefs.profileId) return
        dirty = false
        Repo.prefs.tasteText = Taste.write(recs)
    }

    /** Lo que sale en «Continuar viendo»: con 5 minutos vistos de verdad, o de una serie que ya sigues. */
    fun continuing(list: List<Progress>): List<Progress> = read { m -> list.filter { Taste.shows(m[it.parent ?: it.key], it.time, it.position, it.duration) } }
}

/**
 * Recomendaciones: cada título que has visto, puntuado o guardado pesa según [Taste]. Con eso se mira qué se parece a lo que
 * te gustó, tus géneros y la gente que se repite, y se ordena tu lista.
 */
object Reco {
    class Seed(val item: Item, val weight: Double, val viewed: Double, val time: Long, val stars: Float)

    private class Raw(val weight: Double, val viewed: Double, val time: Long, val stars: Float)

    private fun raw(): Map<String, Raw> {
        val p = Repo.prefs
        val now = System.currentTimeMillis()
        val stars = p.ratings().filter { !it.key.startsWith("EP:") }.associateBy { it.key }
        val favs = p.favorites().filter { it.kind != Kind.LIVE }.map { it.key }.toSet()
        val watched = p.watched()
        val base = p.oldWatched
        return Seen.read { recs ->
            // Lo terminado antes de llevar la cuenta, o en otro aparato: una peli cuenta; de una serie no se sabe cuánto, salvo por dónde vas
            val old = watched.withIndex().filter { (_, k) -> k in base || k !in recs }.associate { (i, k) ->
                val ep = if (k.startsWith("SERIES:")) p.lastOf(k)?.title?.let { Regex("T(\\d+) E(\\d+)$").find(it.trim()) } else null
                val much = !k.startsWith("SERIES:") || (ep != null && (ep.groupValues[1].toInt() > 1 || ep.groupValues[2].toInt() >= 4))
                k to ((if (much) 3.0 else 0.5) to now - i * 60_000L - 30L * 86_400_000L)
            }
            (recs.keys + stars.keys + favs + old.keys).associateWith { k ->
                val r = recs[k]; val o = old[k]; val s = stars[k]
                Raw(Taste.weight(r, o?.first ?: 0.0, k in favs, (s?.stars ?: 0f).toDouble(), s?.time ?: 0L, now),
                    maxOf(Taste.viewed(r), o?.first ?: 0.0), if (Taste.viewed(r) > 0) r!!.time else o?.second ?: 0L, s?.stars ?: 0f)
            }.filterValues { it.weight != 0.0 }
        }
    }

    /** Cambia solo cuando cambia algo que cuenta (no con cada ajuste ni con cada minuto visto). */
    fun stamp(): String = (raw().entries.map { "${it.key}:${Math.round(it.value.weight * 2)}" }.sorted() + Repo.prefs.noInterest.sorted()).hashCode().toString()

    private suspend fun seeds(): List<Seed> {
        val src = Repo.source ?: return emptyList()
        val raw = raw()
        if (raw.isEmpty()) return emptyList()
        return listOf(Kind.MOVIE, Kind.SERIES).flatMap { k -> src.all(k).filter { it.key in raw } }.distinctBy { it.key }
            .map { val r = raw.getValue(it.key); Seed(it, r.weight, r.viewed, r.time, r.stars) }
    }

    /** Lo que no se recomienda: lo ya visto, lo que tienes a medias, Mi lista y lo que no te interesa. */
    fun skip(): Set<String> {
        val p = Repo.prefs
        val done = Seen.read { m -> m.filterValues { Taste.viewed(it) > 0 }.keys.toSet() }
        return p.watched().toSet() + done + p.noInterest + Seen.continuing(p.history()).map { it.parent ?: it.key } +
            p.favorites().map { it.key } + p.ratings().map { it.key }
    }

    /** Lo que hace falta de TMDB, pedido antes para no parar a las demás filas. */
    suspend fun prefetch(kind: Kind) {
        val s = seeds()
        liked(s, kind).forEach { Tmdb.similar(it.item) }
        disliked(s, kind).forEach { Tmdb.similar(it.item) }
        people(s).keys.forEach { Tmdb.personCredits(it) }
    }

    private fun liked(s: List<Seed>, kind: Kind) = s.filter { it.item.kind == kind && it.weight >= 1 }.sortedByDescending { it.weight }.take(10)
    private fun disliked(s: List<Seed>, kind: Kind) = s.filter { it.item.kind == kind && it.weight < 0 }.sortedBy { it.weight }.take(3)

    /** Actores y directores de lo que más te gustó; primero, los que se repiten. */
    private suspend fun people(s: List<Seed>): Map<String, Double> {
        val w = HashMap<String, Double>()
        s.filter { it.weight >= 3 }.sortedByDescending { it.weight }.take(6).forEach { x -> Tmdb.mainPeople(x.item).forEach { id -> w[id] = (w[id] ?: 0.0) + x.weight } }
        val top = w.entries.sortedByDescending { it.value }.take(4)
        val max = top.firstOrNull()?.value ?: return emptyMap()
        return top.associate { it.key to it.value / max }
    }

    suspend fun items(kind: Kind): List<Item> = withContext(Dispatchers.Default) {
        val s = seeds()
        // Sin nada que diga qué te gusta, no se inventa: para eso ya está la fila de tendencias
        if (s.none { it.weight > 0 }) return@withContext emptyList()
        val genres = HashMap<Int, Double>()
        for (k in listOf(Kind.MOVIE, Kind.SERIES)) {
            val cats = runCatching { Tmdb.allCatalogs(k) }.getOrNull()?.values ?: continue
            s.filter { it.item.kind == k }.forEach { x -> Tmdb.genresOf(x.item, cats)?.forEach { g -> genres[g] = (genres[g] ?: 0.0) + x.weight } }
        }
        // Lo parecido: cuantas más cosas que te gustaron lo señalan, y más arriba, mejor
        val near = LinkedHashMap<String, Double>()
        val credits = HashMap<String, Tmdb.Credit>()
        fun point(l: List<Tmdb.Credit>, w: Double) = l.forEachIndexed { i, c -> credits[c.id] = c; near[c.id] = (near[c.id] ?: 0.0) + w * (1 - 0.6 * i / l.size) }
        liked(s, kind).forEach { point(Tmdb.similar(it.item), it.weight) }
        disliked(s, kind).forEach { point(Tmdb.similar(it.item), it.weight * 0.5) }
        val known = HashMap<String, Double>()
        people(s).forEach { (id, w) -> Tmdb.personCredits(id).filter { it.kind == kind }.forEach { c -> credits[c.id] = c; known[c.id] = minOf(1.0, (known[c.id] ?: 0.0) + w) } }
        val top = near.values.maxOfOrNull { kotlin.math.abs(it) }?.takeIf { it > 0 } ?: 1.0
        val match = Library.matching(kind, credits.values.toList())
        val cats = Tmdb.allCatalogs(kind).values
        val skip = skip()
        Library.visibleAll(kind).asSequence().filter { it.key !in skip && !it.image.isNullOrBlank() }
            .mapNotNull { i ->
                val c = match[i.key]
                val g = Tmdb.genresOf(i, cats)
                if (c == null && g == null) return@mapNotNull null
                val n = (c?.let { near[it] } ?: 0.0) / top; val p = c?.let { known[it] } ?: 0.0; val a = Taste.genres(g, genres)
                if (n <= 0 && p <= 0 && a <= 0) null else i to Taste.score(a, n, p, i.rating?.replace(',', '.')?.toDoubleOrNull() ?: 0.0)
            }
            .sortedWith(compareByDescending<Pair<Item, Double>> { it.second }.thenByDescending { it.first.added })
            .map { it.first }.distinctBy { Tmdb.prep(it).key }.take(40).toList()
            .also { l -> android.util.Log.d("NoirGustos", "$kind: ${s.sortedByDescending { it.weight }.take(8).joinToString { "${it.item.name}=${Math.round(it.weight * 10) / 10.0}" }} -> ${l.take(6).joinToString { it.name }}") }
    }

    /** Para «Porque viste…»: lo último que viste en serio (peli entera o 3 capítulos), que no puntuaste mal, y con 5 parecidos en tu lista. */
    suspend fun because(): Item? = withContext(Dispatchers.Default) {
        if (!Tmdb.configured()) return@withContext null
        seeds().filter { it.viewed >= 3 && (it.stars == 0f || it.stars >= 3f) }.sortedByDescending { it.time }.take(6)
            .firstOrNull { Library.items(it.item.kind, Library.BECAUSE + it.item.key).size >= 5 }?.item
    }
}
