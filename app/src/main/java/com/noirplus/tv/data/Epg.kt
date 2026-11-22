package com.noirplus.tv.data

import androidx.compose.runtime.mutableIntStateOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File

/**
 * Guía de programación (EPG) de los canales de España. Se prepara cada 6 horas en GitHub (tools/build_epg.py)
 * a partir de la guía pública EPG dobleM, y aquí se baja de una vez (≈1 MB). No toca el servidor del proveedor.
 */
object Epg {
    private const val URL = "https://github.com/jonatanmonteror-gif/noir-plus/releases/download/catalog/epg.tsv.gz"
    private const val MAX_AGE = 6 * 3600_000L

    class Prog(val start: Long, val end: Long, val title: String, val kind: String, val info: String, val desc: String) {
        fun airing(t: Long) = t >= start && t < end
        fun progress(t: Long) = ((t - start).toFloat() / (end - start).coerceAtLeast(1)).coerceIn(0f, 1f)
    }

    class Chan(val name: String, val icon: String?, val progs: List<Prog>) {
        /** Lo que se emite en el momento [t] (búsqueda binaria: la lista va ordenada). */
        fun at(t: Long): Prog? {
            var lo = 0; var hi = progs.lastIndex
            while (lo <= hi) {
                val m = (lo + hi) ushr 1
                val p = progs[m]
                when {
                    t < p.start -> hi = m - 1
                    t >= p.end -> lo = m + 1
                    else -> return p
                }
            }
            return null
        }
        fun next(t: Long): Prog? = progs.firstOrNull { it.start > t }
    }

    /** Sube cada vez que se carga una guía nueva (para refrescar las pantallas). */
    val version = mutableIntStateOf(0)
    @Volatile private var byKey: Map<String, Chan> = emptyMap()
    private var fileTime = 0L
    private var checkedAt = 0L
    private val lock = Mutex()

    val loaded: Boolean get() = byKey.isNotEmpty()

    /** Carga la guía (del disco o de internet si tiene más de 6 h). Nunca lanza errores. */
    suspend fun ensure() = lock.withLock {
        if (loaded && System.currentTimeMillis() - checkedAt < 20 * 60_000L) return@withLock
        withContext(Dispatchers.IO) {
            runCatching {
                checkedAt = System.currentTimeMillis()
                val dir = Tmdb.cacheDir() ?: File(System.getProperty("java.io.tmpdir") ?: "/tmp")
                val f = File(dir, "epg.tsv.gz")
                if (!f.exists() || System.currentTimeMillis() - f.lastModified() > MAX_AGE) download(f, dir)
                if (f.exists() && (f.lastModified() != fileTime || !loaded)) {
                    byKey = parse(f)
                    fileTime = f.lastModified()
                    version.intValue++
                }
            }.onFailure { ErrorLog.note("guia", it) }
        }
    }

    private fun download(f: File, dir: File) = runCatching {
        val req = Request.Builder().url(URL).header("User-Agent", Http.UA).build()
        Http.client.newCall(req).execute().use { r ->
            if (!r.isSuccessful) return@use
            val tmp = File(dir, "epg.tmp")
            r.body?.byteStream()?.use { i -> tmp.outputStream().use { i.copyTo(it) } }
            if (tmp.length() > 1000) { f.delete(); tmp.renameTo(f) } else tmp.delete()
        }
    }

    private fun parse(f: File): Map<String, Chan> {
        // Solo lo que enseña la parrilla (de hace 1 h a dentro de 27 h): menos memoria en teles modestas
        val from = System.currentTimeMillis() - 3600_000L
        val until = System.currentTimeMillis() + 27 * 3600_000L
        val names = HashMap<Int, Triple<String, String?, List<String>>>()
        val progs = HashMap<Int, ArrayList<Prog>>()
        java.util.zip.GZIPInputStream(f.inputStream()).bufferedReader().useLines { lines ->
            for (line in lines) {
                val c = line.split('\t')
                when (c.getOrNull(0)) {
                    "C" -> if (c.size >= 5) names[c[1].toInt()] = Triple(c[2], c[3].ifBlank { null }, c[4].split(',').filter { it.isNotBlank() })
                    "P" -> if (c.size >= 5) {
                        val start = c[2].toLong() * 60_000L
                        val end = start + c[3].toLong() * 60_000L
                        if (end < from || start > until) continue
                        progs.getOrPut(c[1].toInt()) { ArrayList() } +=
                            Prog(start, end, c[4], c.getOrElse(5) { "" }, c.getOrElse(6) { "" }, c.getOrElse(7) { "" })
                    }
                }
            }
        }
        val out = HashMap<String, Chan>()
        for ((i, n) in names) {
            val p = progs[i] ?: continue
            val ch = Chan(n.first, n.second, p.sortedBy { it.start })
            for (k in n.third) out.putIfAbsent(k, ch)
        }
        return out
    }

    /** La guía de un canal de tu lista (por su nombre y, si es del dial de Movistar+, por sus otros nombres). */
    fun of(ch: LiveIndex.Channel, extraNames: List<String> = emptyList()): Chan? {
        val m = byKey
        if (m.isEmpty()) return null
        if (ch.country != null && ch.country != "ES") return null
        m[ch.key.substringBefore('#').substringAfter('|')]?.let { return it }
        m[LiveIndex.groupKey(ch.name)]?.let { return it }
        for (n in extraNames) m[LiveIndex.groupKey(n)]?.let { return it }
        return null
    }

    /** «Cine,Drama | 2021 | +16 | *6.2/10» → «Cine · Drama · 2021 · +16 · ★ 6,2». */
    fun prettyInfo(info: String): String = info.split('|').map { it.trim() }.filter { it.isNotEmpty() }.joinToString("  ·  ") { part ->
        if (part.startsWith("*")) "★ " + part.removePrefix("*").substringBefore('/').replace('.', ',')
        else part.replace(",", " · ")
    }
}
