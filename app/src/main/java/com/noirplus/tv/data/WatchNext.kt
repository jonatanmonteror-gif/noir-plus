package com.noirplus.tv.data

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.tv.TvContract
import android.os.Build
import androidx.annotation.RequiresApi
import com.noirplus.tv.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** «Continuar viendo» en la pantalla de inicio de Android TV / Google TV (Android 8 o más). */
object WatchNext {
    const val EXTRA_KEY = "noir_play_key"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Pone al día la fila de la tele con lo que está a medias en el perfil en uso. */
    fun sync(ctx: Context) {
        val prefs = Repo.prefs
        if (!prefs.isTv || Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val app = ctx.applicationContext
        // Del perfil infantil no se enseña nada fuera de la app
        val list = if (prefs.watchNext && !prefs.isKids && prefs.hasAccount()) Seen.continuing(prefs.history()).take(8) else emptyList()
        scope.launch { runCatching { write(app, list) }.onFailure { ErrorLog.note("Continuar viendo en la tele", it) } }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    @Synchronized
    private fun write(ctx: Context, list: List<Progress>) {
        val cr = ctx.contentResolver
        val uri = TvContract.WatchNextPrograms.CONTENT_URI
        cr.delete(uri, null, null) // solo borra los de esta app
        for (p in list) {
            val open = Intent(ctx, MainActivity::class.java).setAction(Intent.ACTION_VIEW).putExtra(EXTRA_KEY, p.key)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val v = ContentValues().apply {
                put(TvContract.WatchNextPrograms.COLUMN_TYPE,
                    if (p.parent != null) TvContract.WatchNextPrograms.TYPE_TV_EPISODE else TvContract.WatchNextPrograms.TYPE_MOVIE)
                put(TvContract.WatchNextPrograms.COLUMN_WATCH_NEXT_TYPE,
                    if (p.position > 0) TvContract.WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE else TvContract.WatchNextPrograms.WATCH_NEXT_TYPE_NEXT)
                put(TvContract.WatchNextPrograms.COLUMN_TITLE, p.title)
                p.image?.takeIf { it.isNotBlank() }?.let { put(TvContract.WatchNextPrograms.COLUMN_POSTER_ART_URI, it) }
                put(TvContract.WatchNextPrograms.COLUMN_LAST_ENGAGEMENT_TIME_UTC_MILLIS, p.time)
                if (p.duration > 0) {
                    put(TvContract.WatchNextPrograms.COLUMN_LAST_PLAYBACK_POSITION_MILLIS, p.position.toInt())
                    put(TvContract.WatchNextPrograms.COLUMN_DURATION_MILLIS, p.duration.toInt())
                }
                put(TvContract.WatchNextPrograms.COLUMN_INTENT_URI, open.toUri(Intent.URI_INTENT_SCHEME))
            }
            cr.insert(uri, v)
        }
    }
}
