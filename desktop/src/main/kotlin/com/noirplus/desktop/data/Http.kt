package com.noirplus.desktop.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

object Http {
    const val UA = "Mozilla/5.0 (Linux; Android 11; Android TV) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36"

    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        // Guía, estrenos y plataformas: primero de GitHub, donde se preparan; tu web queda de reserva. Si solo se
        // mirase la web y esta se quedase con una copia vieja (pasó el 26 dic 2026), nadie se enteraría.
        .addInterceptor { chain ->
            val req = chain.request()
            val f = if (req.url.host == "jonatanmontero.es") req.url.queryParameter("f")?.removePrefix("catalog/") else null
            if (f == null || f.contains('/')) return@addInterceptor chain.proceed(req)
            val direct = req.newBuilder().url("https://github.com/jonatanmonteror-gif/noir-plus/releases/download/catalog/$f").build()
            val r = try { chain.proceed(direct) } catch (e: IOException) { if (chain.call().isCanceled()) throw e else null }
            if (r != null && r.isSuccessful) r else { r?.close(); chain.proceed(req) }
        }
        .build()

    suspend fun get(url: String): String = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(url).header("User-Agent", UA).build()
        client.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw IOException("El servidor respondió con error ${r.code}")
            r.body?.string() ?: ""
        }
    }
}
