package com.noirplus.desktop.data

import org.json.JSONArray
import org.json.JSONObject

/** Avisos de programas de la guía de TV. Se guardan en el PC y saltan mientras Noir+ está abierto. */
object ProgramReminders {
    data class Reminder(val channel: Item, val number: Int, val title: String, val start: Long) {
        val id: String get() = channel.key + "@" + start
    }

    private const val KEY = "progReminders"
    /** Se avisa desde un minuto antes hasta 15 minutos después de empezar. */
    private const val EARLY = 60_000L
    private const val LATE = 15 * 60_000L

    fun all(): List<Reminder> = runCatching {
        val a = JSONArray(Store.str(KEY, "[]"))
        (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map {
            Reminder(Item.fromJson(it.getJSONObject("ch")), it.optInt("n"), it.optString("t"), it.optLong("s"))
        }
    }.getOrDefault(emptyList())

    private fun write(list: List<Reminder>) {
        val a = JSONArray()
        list.sortedBy { it.start }.take(100).forEach {
            a.put(JSONObject().put("ch", it.channel.toJson()).put("n", it.number).put("t", it.title).put("s", it.start))
        }
        Store.putStr(KEY, a.toString())
    }

    /** Pone o quita el aviso. */
    fun toggle(channel: Item, number: Int, title: String, start: Long) {
        val cur = all().filter { it.start > System.currentTimeMillis() - LATE }
        val r = Reminder(channel, number, title, start)
        write(if (cur.none { it.id == r.id }) cur + r else cur.filter { it.id != r.id })
    }

    fun remove(r: Reminder) = write(all().filter { it.id != r.id })

    /** El que toca avisar ahora, si hay. Los que ya han pasado se borran solos. */
    fun due(now: Long = System.currentTimeMillis()): Reminder? {
        val list = all()
        if (list.any { it.start < now - LATE }) write(list.filter { it.start >= now - LATE })
        return list.firstOrNull { now >= it.start - EARLY && now <= it.start + LATE }
    }
}
