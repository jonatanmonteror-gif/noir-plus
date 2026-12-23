package com.noirplus.tv.data

import org.json.JSONArray
import org.json.JSONObject

/** Avisos de programas de la guía de TV. Se guardan en el aparato y saltan mientras la app está abierta. */
object ProgramReminders {
    data class Reminder(val channel: Item, val number: Int, val title: String, val start: Long) {
        val id: String get() = channel.key + "@" + start
    }

    private const val KEY = "progReminders"
    /** Se avisa desde un minuto antes hasta 15 minutos después de empezar. */
    private const val EARLY = 60_000L
    private const val LATE = 15 * 60_000L

    fun all(): List<Reminder> = runCatching {
        val a = JSONArray(Repo.prefs.str(KEY, "[]"))
        (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map {
            Reminder(Item.fromJson(it.getJSONObject("ch")), it.optInt("n"), it.optString("t"), it.optLong("s"))
        }
    }.getOrDefault(emptyList())

    private fun write(list: List<Reminder>) {
        val a = JSONArray()
        list.sortedBy { it.start }.take(100).forEach {
            a.put(JSONObject().put("ch", it.channel.toJson()).put("n", it.number).put("t", it.title).put("s", it.start))
        }
        Repo.prefs.putStr(KEY, a.toString())
    }

    fun has(channel: Item, start: Long): Boolean = all().any { it.channel.key == channel.key && it.start == start }

    /** Pone o quita el aviso. Devuelve true si ha quedado puesto. */
    fun toggle(channel: Item, number: Int, title: String, start: Long): Boolean {
        val now = System.currentTimeMillis()
        val cur = all().filter { it.start > now - LATE }
        val r = Reminder(channel, number, title, start)
        val on = cur.none { it.id == r.id }
        write(if (on) cur + r else cur.filter { it.id != r.id })
        return on
    }

    fun remove(r: Reminder) = write(all().filter { it.id != r.id })

    /** El que toca avisar ahora, si hay. Los que ya han pasado se borran solos. */
    fun due(now: Long = System.currentTimeMillis()): Reminder? {
        val list = all()
        if (list.any { it.start < now - LATE }) write(list.filter { it.start >= now - LATE })
        return list.firstOrNull { now >= it.start - EARLY && now <= it.start + LATE }
    }
}
