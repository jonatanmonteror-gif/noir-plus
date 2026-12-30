package com.noirplus.tv.data

import android.content.Context
import androidx.compose.runtime.mutableIntStateOf
import coil.Coil
import coil.ImageLoader
import coil.disk.DiskCache
import coil.memory.MemoryCache
import kotlinx.coroutines.sync.withLock

object Repo {
    lateinit var prefs: Prefs
        private set
    var source: Source? = null
        private set

    /** Se incrementa cuando hay que volver a mostrar la bienvenida (app abierta tras varias horas). */
    val welcomeRequest = mutableIntStateOf(0)
    /** Sube cada vez que la app vuelve a primer plano (para volver a mirar si hay actualización). */
    val resumeCount = mutableIntStateOf(0)

    /** Cambia cada vez que se actualizan las listas: las pantallas lo usan para recargar. */
    val dataVersion = mutableIntStateOf(0)

    /** Momento de la última carga completa o vaciado de caché. */
    var loadedAt: Long = System.currentTimeMillis()
        private set

    /** Las listas se consideran viejas a las 6 horas. */
    fun isStale(): Boolean = System.currentTimeMillis() - loadedAt > 6 * 3600_000L

    fun invalidate(kind: Kind? = null) {
        source?.clear(kind)
        Platforms.clear()
        loadedAt = System.currentTimeMillis()
        dataVersion.intValue = dataVersion.intValue + 1
    }

    data class RefreshStep(val kind: Kind, val count: Int?, val error: String? = null, val new: Int? = null)

    /** Horas fijas de actualización automática: cada 6 horas desde las 8 de la mañana. */
    private val SLOTS = listOf(2, 8, 14, 20)

    /** Momento de la última hora fija ya pasada (hoy o ayer). */
    fun lastSlot(now: Long = System.currentTimeMillis()): Long {
        val c = java.util.Calendar.getInstance().apply { timeInMillis = now; set(java.util.Calendar.MINUTE, 0); set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0) }
        val h = java.util.Calendar.getInstance().apply { timeInMillis = now }.get(java.util.Calendar.HOUR_OF_DAY)
        val slot = SLOTS.lastOrNull { it <= h }
        if (slot != null) c.set(java.util.Calendar.HOUR_OF_DAY, slot)
        else { c.add(java.util.Calendar.DAY_OF_YEAR, -1); c.set(java.util.Calendar.HOUR_OF_DAY, SLOTS.last()) }
        return c.timeInMillis
    }

    /** Se están actualizando las listas solas (para no bajarlas dos veces a la vez desde Ajustes). */
    val autoBusyState = androidx.compose.runtime.mutableStateOf(false)
    private var autoBusy: Boolean
        get() = autoBusyState.value
        set(v) { autoBusyState.value = v }
    /** La app se acaba de abrir (o de volver a abrir): toca actualizar aunque no hayan pasado los 30 minutos. */
    @Volatile var justOpened = false
    /** Aviso discreto de la tele: «Actualizando la lista…» y, al acabar, lo nuevo que hay. */
    val listNotice = androidx.compose.runtime.mutableStateOf<String?>(null)
    private var launchedAt = 0L
    /** Cuándo se abrió la app: la actualización automática solo salta si una hora fija pasa con la app abierta. */
    private val startedAt = System.currentTimeMillis()

    /**
     * Cada vez que se abre la app (salvo que se hayan actualizado hace menos de 3 minutos, para no machacar al proveedor
     * al entrar y salir) y, mientras está abierta, cada 30 minutos. Siempre en segundo plano.
     */
    suspend fun autoRefreshIfDue() {
        if (source == null || autoBusy) return
        // Viendo algo no se descargan listas: quitaría red y procesador al vídeo. Se hace al salir.
        if (DeviceGate.playing.isNotEmpty()) return
        val opened = justOpened
        justOpened = false
        // Cuenta nueva: las listas se acaban de bajar al abrir, no se bajan otra vez nada más empezar.
        // Se apunta la hora: antes no, y si nunca tenías la app abierta 10 minutos seguidos, no se actualizaban nunca.
        if (prefs.lastListRefresh == 0L) { prefs.lastListRefresh = launchedAt; return }
        if (System.currentTimeMillis() - prefs.lastListRefresh < (if (opened) 3 else 30) * 60_000L) return
        autoBusy = true
        listNotice.value = "Actualizando la lista…"
        try {
            runCatching { checkServer() }
            var ok = 0
            val news = mutableListOf<String>()
            refresh(null) { st ->
                if (st.count != null) {
                    ok++
                    if ((st.new ?: 0) > 0) news += "${st.new} " + when (st.kind) {
                        Kind.MOVIE -> if (st.new == 1) "película" else "películas"
                        Kind.SERIES -> if (st.new == 1) "serie" else "series"
                        Kind.LIVE -> if (st.new == 1) "canal" else "canales"
                    }
                }
            }
            listNotice.value = when {
                ok == 0 -> "No se ha podido actualizar la lista"
                news.isEmpty() -> "Lista actualizada"
                else -> "Lista actualizada  ·  Nuevo: " + news.joinToString(", ")
            }
        } catch (c: kotlinx.coroutines.CancellationException) {
            listNotice.value = null; justOpened = opened
            throw c
        } finally { autoBusy = false }
    }


    /** Aviso de que se ha cambiado solo de servidor (se enseña una vez). */
    val serverNotice = androidx.compose.runtime.mutableStateOf<String?>(null)
    private var lastServerCheck = 0L
    private val serverLock = kotlinx.coroutines.sync.Mutex()

    /** Todos los servidores conocidos: el actual primero y luego los del panel. */
    fun knownServers(): List<String> =
        (listOf(prefs.server) + prefs.servers).map { normalizeServer(it) }.filter { it.isNotBlank() }.distinctBy { it.lowercase() }

    /** ¿Responde [server] con esta cuenta? Devuelve la dirección buena (puede cambiar https→http) o null. */
    suspend fun testServer(server: String): String? =
        runCatching { kotlinx.coroutines.withTimeout(15_000) { xtreamLoginAuto(server, prefs.user, prefs.pass) } }.getOrNull()

    /**
     * Si el servidor actual no responde, prueba los demás por orden y se queda con el primero que funcione
     * (la próxima vez ya arranca en ese). Solo comprueba la entrada a la cuenta: no toca el reproductor.
     * Como mucho una vez cada 10 minutos salvo [force]. Devuelve true si ha cambiado de servidor.
     */
    suspend fun checkServer(force: Boolean = false): Boolean = serverLock.withLock {
        if (prefs.type != "xtream" || prefs.user.isBlank()) return@withLock false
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
        if (prefs.type != "xtream" || prefs.user.isBlank()) return@withLock
        val pref = normalizeServer(server)
        if (pref.equals(normalizeServer(prefs.server), true)) return@withLock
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
        prefs.switchServer(server)
        rebuild()
        invalidate()
    }

    /** Vuelve a descargar las listas indicadas (todas si kinds es null) y avisa del progreso. */
    suspend fun refresh(kinds: List<Kind>? = null, onStep: (RefreshStep) -> Unit = {}) {
        val src = source ?: return
        val list = kinds ?: Kind.entries.toList()
        // Lo «nuevo» es lo que tu proveedor ha añadido desde la actualización anterior
        val since = prefs.lastListRefresh
        for (k in list) {
            onStep(RefreshStep(k, null))
            var newCount: Int? = null
            val r = runCatching {
                src.reload(k)
                val all = src.all(k)
                if (since > 0) newCount = all.count { (if (it.added > 100_000_000_000L) it.added else it.added * 1000) > since }
                all.size
            }
            r.exceptionOrNull()?.let { ErrorLog.note("Actualizar lista (${k.name})", it) }
            onStep(RefreshStep(k, r.getOrNull(), r.exceptionOrNull()?.let { friendlyError(it) }, newCount))
        }
        Platforms.clear()
        if (kinds == null) prefs.lastListRefresh = System.currentTimeMillis()
        loadedAt = System.currentTimeMillis()
        dataVersion.intValue = dataVersion.intValue + 1
    }

    fun init(ctx: Context) {
        if (!::prefs.isInitialized) {
            ErrorLog.init(ctx.applicationContext)
            ListDisk.root = java.io.File(ctx.applicationContext.filesDir, "listas").apply { mkdirs() }
            prefs = Prefs(ctx.applicationContext)
            setupImages(ctx.applicationContext)
            Tmdb.init(ctx.applicationContext)
            Tmdb.preloadLater()
            rebuild()
        }
    }

    /** Crea de nuevo el origen (vacía cachés). */
    fun rebuild() {
        launchedAt = System.currentTimeMillis()
        dataVersion.intValue = dataVersion.intValue + 1
        loadedAt = System.currentTimeMillis()
        val p = prefs
        source = when (p.type) {
            "xtream" -> XtreamSource(p.server, p.user, p.pass) { p.liveFormat }
            "m3u" -> M3uSource(p.m3u)
            else -> null
        }
        Sync.request(2000)
    }

    /**
     * Imágenes: fundido suave al aparecer, caché en memoria y en disco (no se vuelven a descargar)
     * y formato de color ligero para no saturar la memoria de la TV.
     */
    private fun setupImages(ctx: Context) {
        // En la tele (Fire Stick: poca CPU/RAM) bajamos las descargas/decodificaciones simultáneas de
        // portadas para que no se sature y dé tirones; en móvil/PC se dejan altas, que van sobrados.
        if (prefs.isTv) ImageTuning.client.dispatcher.apply { maxRequests = 10; maxRequestsPerHost = 6 }
        Coil.setImageLoader(
            ImageLoader.Builder(ctx)
                .okHttpClient(ImageTuning.client)
                .components { add(ImageTuning.interceptor) }
                .crossfade(if (prefs.isTv) 0 else 150)
                .allowRgb565(true)
                .respectCacheHeaders(false)
                .memoryCache { MemoryCache.Builder(ctx).maxSizePercent(if (prefs.isTv) 0.15 else 0.20).build() }
                .diskCache { DiskCache.Builder().directory(ctx.cacheDir.resolve("img")).maxSizeBytes(200L * 1024 * 1024).build() }
                .build()
        )
    }
}
