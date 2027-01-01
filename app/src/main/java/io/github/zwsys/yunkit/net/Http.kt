package io.github.zwsys.yunkit.net

import java.util.concurrent.TimeUnit

/** Shared HTTP client for update checks, the plugin store, LocalSend and the 寻亲 page. */
object Http {
    const val UA = "YunKit (Android; +https://github.com/ZW-SYS/YunKit)"
    val client: okhttp3.OkHttpClient by lazy {
        okhttp3.OkHttpClient.Builder().connectTimeout(12, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true).followSslRedirects(true).build()
    }

    fun get(url: String, headers: Map<String, String> = emptyMap()): String {
        val b = okhttp3.Request.Builder().url(url).header("User-Agent", UA)
        headers.forEach { (k, v) -> b.header(k, v) }
        client.newCall(b.build()).execute().use { r ->
            if (!r.isSuccessful) throw java.io.IOException("HTTP ${r.code}：$url")
            return r.body!!.string()
        }
    }

    /** First URL that answers wins. */
    fun getAny(vararg urls: String): String {
        var last: Throwable? = null
        for (u in urls) try { return get(u) } catch (t: Throwable) { last = t }
        throw last ?: java.io.IOException("无法连接")
    }

    fun download(url: String, out: java.io.File, progress: (Long, Long) -> Unit = { _, _ -> }) {
        val r = client.newCall(okhttp3.Request.Builder().url(url).header("User-Agent", UA).build()).execute()
        r.use {
            if (!it.isSuccessful) throw java.io.IOException("下载失败：HTTP ${it.code}")
            val body = it.body!!
            val total = body.contentLength()
            val tmp = java.io.File(out.path + ".part")
            body.byteStream().use { i -> tmp.outputStream().use { o ->
                val buf = ByteArray(1 shl 16); var done = 0L
                while (true) {
                    if (Thread.currentThread().isInterrupted) throw InterruptedException()
                    val n = i.read(buf); if (n < 0) break
                    o.write(buf, 0, n); done += n; progress(done, total)
                }
            } }
            if (!tmp.renameTo(out)) { tmp.copyTo(out, true); tmp.delete() }
        }
    }
}
