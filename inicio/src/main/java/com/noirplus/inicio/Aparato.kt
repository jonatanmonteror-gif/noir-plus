package com.noirplus.inicio

import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.Build
import android.provider.Settings
import org.json.JSONArray
import org.json.JSONObject

/** Una casilla del inicio. [ref]: el paquete de una app, o "paquete/actividad" de una pantalla del proyector. */
data class Casilla(val tipo: String, val nombre: String, val ref: String = "")

class App(val pkg: String, val nombre: String, val icono: Drawable?)

/** Pantalla interna del proyector (entrada HDMI, corrección de imagen…). */
class Pantalla(val ref: String, val nombre: String)

/** Lo que se sabe del aparato: qué aplicaciones tiene y qué pantallas propias se pueden abrir. */
object Aparato {
    private const val PREFS = "inicio"

    private val NOIR = listOf("com.noirplus.tv")
    private val YOUTUBE = listOf("com.google.android.youtube.tv", "com.teamsmart.videomanager.tv", "com.liskovsoft.smarttubetv.beta", "com.liskovsoft.smarttubetv", "org.smarttube.stable", "org.smarttube.beta", "com.google.android.youtube")
    private val NETFLIX = listOf("com.netflix.ninja", "com.netflix.mediaclient")

    fun esApp(ctx: Context, pkg: String) = lanzar(ctx, pkg) != null

    private fun lanzar(ctx: Context, pkg: String): Intent? =
        ctx.packageManager.getLeanbackLaunchIntentForPackage(pkg) ?: ctx.packageManager.getLaunchIntentForPackage(pkg)

    private fun primera(ctx: Context, l: List<String>) = l.firstOrNull { esApp(ctx, it) } ?: ""

    fun guardar(ctx: Context, l: List<Casilla>) {
        val a = JSONArray()
        l.forEach { a.put(JSONObject().put("t", it.tipo).put("n", it.nombre).put("r", it.ref)) }
        ctx.getSharedPreferences(PREFS, 0).edit().putString("casillas", a.toString()).apply()
    }

    fun casillas(ctx: Context): List<Casilla> {
        val txt = ctx.getSharedPreferences(PREFS, 0).getString("casillas", null)
        val l = if (txt == null) listOf(Casilla("app", "Noir+"), Casilla("app", "YouTube"), Casilla("app", "Netflix"), Casilla("hdmi", "HDMI"))
        else runCatching { JSONArray(txt).let { a -> (0 until a.length()).map { i -> a.getJSONObject(i).let { Casilla(it.getString("t"), it.getString("n"), it.getString("r")) } } } }.getOrDefault(emptyList())
        // Las de siempre se buscan solas: si instalas la app más tarde, la casilla empieza a funcionar
        return l.map { c ->
            if (c.tipo != "app" || (c.ref.isNotEmpty() && esApp(ctx, c.ref))) c
            else when (c.nombre) {
                "Noir+" -> c.copy(ref = primera(ctx, NOIR)); "YouTube" -> c.copy(ref = primera(ctx, YOUTUBE)); "Netflix" -> c.copy(ref = primera(ctx, NETFLIX)); else -> c
            }
        }
    }

    fun apps(ctx: Context): List<App> {
        val pm = ctx.packageManager
        val l = listOf(Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER).flatMap { pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(it), 0) }
        return l.map { it.activityInfo.packageName }.distinct().filter { it != ctx.packageName }.mapNotNull { p ->
            runCatching { pm.getApplicationInfo(p, 0) }.getOrNull()?.let { App(p, pm.getApplicationLabel(it).toString(), runCatching { pm.getApplicationIcon(it) }.getOrNull()) }
        }.sortedBy { it.nombre.lowercase() }
    }

    fun abrir(ctx: Context, ref: String): Boolean = runCatching {
        val i = if ('/' in ref) Intent(Intent.ACTION_MAIN).setComponent(ComponentName.unflattenFromString(ref)) else lanzar(ctx, ref)!!
        ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.isSuccess

    fun ajuste(ctx: Context, accion: String): Boolean = runCatching { ctx.startActivity(Intent(accion).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess

    private val HDMI = Regex("hdmi|tvinput|inputsource|sourceselect|signalsource", RegexOption.IGNORE_CASE)
    private val IMAGEN = Regex("keystone|trapez|correct(ion)?activity|autofocus|projection|projector.*(set|adjust)|focus(ing)?activity|imageset|picturemode", RegexOption.IGNORE_CASE)
    private val MOVIL = Regex("miracast|airplay|castrec|screencast|eshare|mirror|wifidisplay", RegexOption.IGNORE_CASE)

    fun hdmi(ctx: Context) = pantallas(ctx, HDMI)
    fun imagen(ctx: Context) = pantallas(ctx, IMAGEN)
    fun movil(ctx: Context) = pantallas(ctx, MOVIL)

    /**
     * Cada proyector llama a sus pantallas a su manera, así que se buscan por el nombre entre las que se pueden abrir
     * desde fuera. La que elijas se recuerda.
     */
    private fun pantallas(ctx: Context, que: Regex): List<Pantalla> {
        val pm = ctx.packageManager
        @Suppress("DEPRECATION")
        val pk = runCatching { pm.getInstalledPackages(PackageManager.GET_ACTIVITIES) }.getOrDefault(emptyList())
        return pk.filter { it.packageName != ctx.packageName }.flatMap { p ->
            (p.activities ?: emptyArray()).filter { it.exported && it.enabled && (it.permission == null || pm.checkPermission(it.permission, ctx.packageName) == PackageManager.PERMISSION_GRANTED) &&
                que.containsMatchIn(it.name.substringAfterLast('.') + " " + p.packageName.substringAfterLast('.')) }
                .map { Pantalla(p.packageName + "/" + it.name, runCatching { it.loadLabel(pm).toString() }.getOrDefault("").ifBlank { it.name.substringAfterLast('.') } + "  ·  " + it.name.substringAfterLast('.')) }
        }.distinctBy { it.ref }
    }

    fun recordada(ctx: Context, que: String): String? = ctx.getSharedPreferences(PREFS, 0).getString("p-$que", null)
    fun recordar(ctx: Context, que: String, ref: String?) { ctx.getSharedPreferences(PREFS, 0).edit().putString("p-$que", ref).apply() }

    fun inicioActual(ctx: Context): String? = ctx.packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
    fun soyInicio(ctx: Context) = inicioActual(ctx) == ctx.packageName

    /** El inicio que traía el proyector (para volver a él cuando haga falta). */
    fun original(ctx: Context): String? = ctx.packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)
        .map { it.activityInfo }.firstOrNull { it.packageName != ctx.packageName && !it.packageName.startsWith("com.android.settings") && !it.name.contains("FallbackHome") }?.let { it.packageName + "/" + it.name }

    /** Pide al sistema ser la pantalla de inicio. */
    fun pedirInicio(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 29) runCatching {
            val rm = ctx.getSystemService(RoleManager::class.java)
            if (rm.isRoleAvailable(RoleManager.ROLE_HOME)) { (ctx as android.app.Activity).startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_HOME), 1); return true }
        }
        return ajuste(ctx, Settings.ACTION_HOME_SETTINGS)
    }
}
