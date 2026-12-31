package com.noirplus.desktop.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/** Actores, directores y títulos parecidos (de TMDB), cruzados con tu lista. Igual que en Android. */
object People {
    class Person(val id: String, val name: String, val job: String)
    /** Un título de TMDB para buscarlo en tu lista (sus nombres, ya limpios). */
    class Credit(val id: String, val kind: Kind, val keys: List<String>, val year: Int, val date: Int)

    private val found = ConcurrentHashMap<String, List<Person>>()
    private val credits = ConcurrentHashMap<String, List<Credit>>()
    private fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
    private suspend fun get(path: String, vararg p: Pair<String, String>): JSONObject? = withContext(Dispatchers.IO) {
        runCatching { Imdb.tmdbJson(path, mapOf("language" to "es-ES") + p) }.getOrNull()
    }

    /** Gente del cine con ese nombre, de más a menos conocida. */
    suspend fun search(query: String): List<Person> {
        val q = Tmdb.titleKey(query)
        if (q.length < 3) return emptyList()
        found[q]?.let { return it }
        val o = get("search/person", "query" to query.trim(), "include_adult" to "false") ?: return emptyList()
        val words = q.split(' ')
        return o.optJSONArray("results").objects().mapNotNull { p ->
            val name = p.optString("name"); val dep = p.optString("known_for_department"); val woman = p.optInt("gender") == 1
            val k = Tmdb.titleKey(name)
            if (name.isBlank() || p.optString("id").isBlank() || !words.all { it in k } || (dep != "Acting" && dep != "Directing")) null
            else Person(p.optString("id"), name, if (dep == "Directing") { if (woman) "Directora" else "Director" } else if (woman) "Actriz" else "Actor")
        }.take(8).also { if (found.size > 200) found.clear(); found[q] = it }
    }

    private fun credit(o: JSONObject, kind: Kind): Credit? {
        val id = o.optString("id").takeIf { it.isNotBlank() } ?: return null
        val s = kind == Kind.SERIES
        val names = listOf(o.optString(if (s) "name" else "title"), o.optString(if (s) "original_name" else "original_title"))
        val date = o.optString(if (s) "first_air_date" else "release_date").replace("-", "").take(8).toIntOrNull() ?: 0
        return Credit(id, kind, names.map { Tmdb.titleKey(Tmdb.clean(it).first) }.filter { it.isNotBlank() }.distinct(), date / 10000, date)
    }

    /** Todo lo que ha hecho una persona, como intérprete o en la dirección (sin concursos, noticias ni entrevistas). */
    suspend fun credits(id: String): List<Credit> {
        credits["p$id"]?.let { return it }
        val o = get("person/$id/combined_credits") ?: return emptyList()
        val skip = setOf(10763, 10764, 10767)
        val all = o.optJSONArray("cast").objects().filter { c ->
            val g = c.optJSONArray("genre_ids"); (0 until (g?.length() ?: 0)).none { g?.optInt(it) in skip } && !c.optString("character").contains("Self")
        } + o.optJSONArray("crew").objects().filter { it.optString("job") == "Director" || it.optString("job") == "Creator" }
        return all.mapNotNull { credit(it, if (it.optString("media_type") == "tv") Kind.SERIES else Kind.MOVIE) }
            .distinctBy { it.kind.name + it.id }.sortedByDescending { it.date }.also { credits["p$id"] = it }
    }

    /** Id de TMDB de un título de tu lista: el del proveedor o, si no lo trae, buscándolo por su nombre. */
    private suspend fun idOf(item: Item): String? {
        item.tmdb?.takeIf { it.isNotBlank() && it != "0" }?.let { return it }
        val tv = item.kind == Kind.SERIES
        val (q, year) = Tmdb.clean(item.name)
        if (q.isBlank()) return null
        val p = mutableListOf("query" to q, "include_adult" to "false")
        year?.let { p += (if (tv) "first_air_date_year" else "year") to it }
        return get("search/" + if (tv) "tv" else "movie", *p.toTypedArray())?.optJSONArray("results")?.optJSONObject(0)?.optString("id")?.takeIf { it.isNotBlank() }
    }

    /** Lo que TMDB recomienda a quien ha visto este título, en su orden. */
    suspend fun similar(item: Item): List<Credit> {
        val k = "s" + item.key
        credits[k]?.let { return it }
        val base = (if (item.kind == Kind.SERIES) "tv/" else "movie/") + (idOf(item) ?: return emptyList())
        val out = ArrayList<Credit>()
        for (page in 1..2) (get("$base/recommendations", "page" to "$page") ?: break).optJSONArray("results").objects().forEach { o -> credit(o, item.kind)?.let { out += it } }
        get("$base/similar")?.optJSONArray("results").objects().forEach { o -> credit(o, item.kind)?.let { out += it } }
        return out.distinctBy { it.id }.also { if (it.isNotEmpty()) credits[k] = it }
    }

    /** De unos títulos de TMDB, los que hay en tu lista, en el mismo orden. */
    suspend fun inMyList(kind: Kind, wanted: List<Credit>, skip: Set<String> = emptySet()): List<Item> {
        val l = wanted.filter { it.kind == kind }
        val src = Repo.source
        if (l.isEmpty() || src == null) return emptyList()
        val byId = HashMap<String, Int>()
        val byTitle = HashMap<String, MutableList<Int>>()
        l.forEachIndexed { i, c -> byId[c.id] = i; c.keys.forEach { byTitle.getOrPut(it) { ArrayList(1) }.add(i) } }
        val hit = arrayOfNulls<Item>(l.size)
        for (m in src.all(kind)) {
            if (m.key in skip) continue
            val p = Tmdb.prep(m)
            val i = if (p.tmdb != null) byId[p.tmdb]
                else byTitle[p.key]?.firstOrNull { val y = l[it].year; val mine = p.year; mine == null || y == 0 || kotlin.math.abs(y - mine) <= 1 }
            if (i != null && hit[i] == null) hit[i] = m
        }
        return hit.filterNotNull()
    }

    /** Para la fila «Porque viste…»: lo último que has terminado y de lo que hay al menos 5 títulos parecidos en tu lista. */
    suspend fun because(): Item? = withContext(Dispatchers.Default) {
        val src = Repo.source ?: return@withContext null
        val keys = Store.watched().take(6)
        if (keys.isEmpty()) return@withContext null
        val mine = HashMap<String, Item>()
        for (k in listOf(Kind.MOVIE, Kind.SERIES)) src.all(k).forEach { if (it.key in keys) mine[it.key] = it }
        keys.firstNotNullOfOrNull { k -> mine[k]?.takeIf { Library.items(it.kind, Library.BECAUSE + it.key).size >= 5 } }
    }
}
