package com.noirplus.tv.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * "Mi contenido": vídeos propios de Jonatan, aparte de la lista del proveedor.
 * Lee un índice JSON (p. ej. generado desde un bucket de Cloudflare R2) con la forma:
 *   { "items": [ { "title": "...", "group": "Clases de baile", "url": "https://.../v.mp4", "image": "https://.../v.jpg" } ] }
 * Cada "group" se convierte en una fila. Todo sale de un sitio que controla el usuario.
 */
object MyContent {
    suspend fun load(url: String): List<Item> = withContext(Dispatchers.Default) {
        if (url.isBlank()) return@withContext emptyList()
        val txt = runCatching { Http.get(url) }.getOrNull() ?: return@withContext emptyList()
        val root = runCatching { JSONObject(txt) }.getOrNull() ?: return@withContext emptyList()
        val arr = root.optJSONArray("items") ?: return@withContext emptyList()
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val vurl = o.optString("url").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val title = o.optString("title").ifBlank { vurl.substringAfterLast('/').substringBeforeLast('.').replace('_', ' ').replace('-', ' ').trim() }
            val group = o.optString("group").ifBlank { "Mi contenido" }
            Item(
                id = "MC" + Integer.toHexString(vurl.hashCode()),
                name = title,
                image = o.optString("image").takeIf { it.isNotBlank() },
                kind = Kind.MOVIE,
                categoryId = group,
                url = vurl,
            )
        }
    }

    /** Agrupado por carpeta ("group"), conservando el orden de aparición. */
    suspend fun groups(url: String): List<Pair<String, List<Item>>> {
        val items = load(url)
        val order = LinkedHashMap<String, MutableList<Item>>()
        for (it in items) order.getOrPut(it.categoryId) { mutableListOf() }.add(it)
        return order.map { it.key to it.value }
    }
}
