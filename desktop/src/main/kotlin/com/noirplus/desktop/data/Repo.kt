package com.noirplus.desktop.data

import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.sync.withLock

/** Origen de datos activo (Xtream o M3U) creado a partir de la cuenta guardada. */
object Repo {
    var source by mutableStateOf<Source?>(null)
        private set
    /** Sube cuando se recargan las listas, para refrescar pantallas. */
    val dataVersion = mutableIntStateOf(0)

    fun rebuild() {
        launchedAt = System.currentTimeMillis()
        source = when (Store.type) {
            "xtream" -> CachedSource(XtreamSource(Store.server, Store.user, Store.pass) { Store.liveFormat },
                "x|${Store.server}|${Store.user}|${Store.liveFormat}")
            "m3u" -> CachedSource(M3uSource(Store.m3u), "m|${Store.m3u}")
            else -> null
        }
        dataVersion.intValue++
        Sync.request(2000)
    }

    fun refresh() {
        source?.clear(null)
        dataVersion.intValue++
    }

    /** Vuelve a descargar las listas del servidor ahora mismo. Devuelve un resumen (con lo nuevo) o lanza el error. */
    suspend fun refreshNow(): String {
        val src = source ?: throw IllegalStateException("no hay ninguna cuenta")
        val since = Store.lastListRefresh
        if (src is CachedSource) {
            src.prepareReload()
            val fails = Kind.entries.mapNotNull { k ->
                try { src.reload(k); null } catch (c: kotlinx.coroutines.CancellationException) { throw c } catch (t: Throwable) { t }
            }
            if (fails.size == Kind.entries.size) throw fails.first()
        } else src.clear(null)
        val all = Kind.entries.associateWith { k -> src.all(k) }
        Store.lastListRefresh = System.currentTimeMillis()
        dataVersion.intValue++
        fun newOf(k: Kind) = all[k].orEmpty().count { (if (it.added > 100_000_000_000L) it.added else it.added * 1000) > since }
        val base = "Listas actualizadas: ${all[Kind.MOVIE]?.size ?: 0} películas, ${all[Kind.SERIES]?.size ?: 0} series y ${all[Kind.LIVE]?.size ?: 0} canales."
        return if (since > 0) "$base\nNuevo desde la última actualización: ${newOf(Kind.MOVIE)} películas, ${newOf(Kind.SERIES)} series y ${newOf(Kind.LIVE)} canales."
        else base
    }

    /** Horas fijas de actualización automática: cada 6 horas desde las 8 de la mañana. */
    private val SLOTS = listOf(2, 8, 14, 20)
    fun lastSlot(now: Long = System.currentTimeMillis()): Long {
        val c = java.util.Calendar.getInstance().apply { timeInMillis = now; set(java.util.Calendar.MINUTE, 0); set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0) }
        val h = java.util.Calendar.getInstance().apply { timeInMillis = now }.get(java.util.Calendar.HOUR_OF_DAY)
        val slot = SLOTS.lastOrNull { it <= h }
        if (slot != null) c.set(java.util.Calendar.HOUR_OF_DAY, slot)
        else { c.add(java.util.Calendar.DAY_OF_YEAR, -1); c.set(java.util.Calendar.HOUR_OF_DAY, SLOTS.last()) }
        return c.timeInMillis
    }

    private var autoBusy = false
    private var launchedAt = 0L
    /** Noir+ se acaba de abrir: toca actualizar aunque no hayan pasado 30 minutos. */
    private var justOpened = true
    /** La actualización automática solo salta si una hora fija pasa con Noir+ abierto (al abrir no se descarga nada). */
    private val startedAt = System.currentTimeMillis()
    /** Al abrir siempre (salvo que hayan pasado menos de 3 minutos) y luego cada 30 minutos: al abrir Noir+ y mientras está abierto, actualiza en segundo plano. */
    suspend fun autoRefreshIfDue() {
        if (source == null || autoBusy) return
        // Viendo algo no se descargan listas: quitaría red al vídeo. Se hace al terminar.
        if (DeviceGate.playing.isNotEmpty()) return
        val opened = justOpened
        justOpened = false
        // Cuenta nueva: las listas se acaban de bajar al abrir. Se apunta la hora, para que la próxima vez sí se actualicen.
        if (Store.lastListRefresh == 0L) { Store.lastListRefresh = launchedAt; return }
        if (System.currentTimeMillis() - Store.lastListRefresh < (if (opened) 3 else 30) * 60_000L) return
        autoBusy = true
        try { runCatching { checkServer() }; refreshNow() } finally { autoBusy = false }
    }


    /** Aviso de que se ha cambiado solo de servidor (se enseña una vez). */
    val serverNotice = androidx.compose.runtime.mutableStateOf<String?>(null)
    private var lastServerCheck = 0L
    private val serverLock = kotlinx.coroutines.sync.Mutex()

    /** Todos los servidores conocidos: el actual primero y luego los del panel. */
    fun knownServers(): List<String> =
        (listOf(Store.server) + Store.servers).map { normalizeServer(it) }.filter { it.isNotBlank() }.distinctBy { it.lowercase() }

    /** ¿Responde [server] con esta cuenta? Devuelve la dirección buena (puede cambiar https→http) o null. */
    suspend fun testServer(server: String): String? =
        runCatching { kotlinx.coroutines.withTimeout(15_000) { xtreamLoginAuto(server, Store.user, Store.pass) } }.getOrNull()

    /**
     * Si el servidor actual no responde, prueba los demás por orden y se queda con el primero que funcione
     * (la próxima vez ya arranca en ese). Solo comprueba la entrada a la cuenta: no toca el reproductor.
     * Como mucho una vez cada 10 minutos salvo [force]. Devuelve true si ha cambiado de servidor.
     */
    suspend fun checkServer(force: Boolean = false): Boolean = serverLock.withLock {
        if (Store.type != "xtream" || Store.user.isBlank()) return@withLock false
        val now = System.currentTimeMillis()
        if (!force && now - lastServerCheck < 10 * 60_000L) return@withLock false
        lastServerCheck = now
        val all = knownServers()
        if (all.size < 2) return@withLock false
        if (testServer(all.first()) != null) return@withLock false
        for ((i, alt) in all.drop(1).withIndex()) {
            val ok = testServer(alt) ?: continue
            useServer(ok)
            serverNotice.value = "El servidor no respondía: Noir+ se ha cambiado solo al servidor ${i + 2}."
            ErrorLog.note("Cambio automático de servidor", Exception("Servidor ${i + 2} de ${all.size}"))
            return@withLock true
        }
        false
    }


    private var prefTried = ""
    private var prefTriedAt = 0L

    /**
     * El panel recomienda [server] (lo ha comprobado y funciona): si no es el que usamos, se prueba con la cuenta
     * y, si entra, se cambia. No se cambia mientras se está reproduciendo; si falla, se vuelve a intentar a los 10 min.
     */
    suspend fun followPreferred(server: String) = serverLock.withLock {
        if (Store.type != "xtream" || Store.user.isBlank()) return@withLock
        val pref = normalizeServer(server)
        if (pref.equals(normalizeServer(Store.server), true)) return@withLock
        if (DeviceGate.playing.isNotEmpty()) return@withLock
        val now = System.currentTimeMillis()
        if (pref == prefTried && now - prefTriedAt < 10 * 60_000L) return@withLock
        prefTried = pref; prefTriedAt = now
        val ok = testServer(pref) ?: return@withLock
        useServer(ok)
        serverNotice.value = "Noir+ se ha pasado al servidor recomendado, que es el que mejor funciona ahora."
    }

    /** Pasa a usar [server] (misma cuenta) y recarga las listas. */
    fun useServer(server: String) {
        Store.switchServer(server)
        rebuild()
    }

    /** Lo último añadido de un tipo (para la portada e Inicio). */
    suspend fun recent(kind: Kind, n: Int): List<Item> = runCatching {
        source?.all(kind).orEmpty().sortedByDescending { it.added }.take(n)
    }.getOrDefault(emptyList())
}

