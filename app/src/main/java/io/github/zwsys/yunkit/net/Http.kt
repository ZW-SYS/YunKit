package io.github.zwsys.yunkit.net

import java.util.concurrent.TimeUnit

/** Shared HTTP client for update checks, the plugin store, LocalSend and the 寻亲 page. */
object Http {
    const val UA = "YunKit (Android; +https://github.com/ZW-SYS/YunKit)"
    val client: okhttp3.OkHttpClient by lazy {
        okhttp3.OkHttpClient.Builder().connectTimeout(7, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS)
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

    // ---------------------------------------------------------------- GitHub 加速（国内直连 github.com 常常连不上）
    /** Known public GitHub proxies (prefix + full URL). The user can add their own in 设置 → GitHub 加速. */
    val PROXIES = listOf("https://ghfast.top/", "https://gh-proxy.com/", "https://ghproxy.net/", "https://gh.llkk.cc/")
    private fun isGh(u: String) = Regex("^https://(github\\.com|raw\\.githubusercontent\\.com|objects\\.githubusercontent\\.com|gist\\.githubusercontent\\.com)/").containsMatchIn(u)

    /** raw.githubusercontent.com/o/r/branch/path → jsDelivr (cached CDN, reachable in China). */
    private fun jsdelivr(u: String): String? {
        val m = Regex("^https://raw\\.githubusercontent\\.com/([^/]+)/([^/]+)/([^/]+)/(.+)$").find(u) ?: return null
        val (o, r, b, path) = m.destructured
        return "https://cdn.jsdelivr.net/gh/$o/$r@$b/$path"
    }

    /** Candidate URLs for [u] in the order to try, honouring 设置 → GitHub 加速. The last one that worked goes first. */
    fun candidates(u: String): List<String> {
        if (!isGh(u)) return listOf(u)
        val mode = io.github.zwsys.yunkit.fs.Prefs.getString("ghMirror") ?: "auto"
        val custom = io.github.zwsys.yunkit.fs.Prefs.getString("ghMirrorCustom")?.trim()?.takeIf { it.startsWith("http") }?.let { if (it.endsWith("/")) it else "$it/" }
        val proxies = (listOfNotNull(custom) + PROXIES).distinct()
        val jd = jsdelivr(u)
        val list = when (mode) {
            "direct" -> listOf(u)
            "auto" -> {
                val good = io.github.zwsys.yunkit.fs.Prefs.getString("ghMirrorGood")
                val all = listOfNotNull(jd) + listOf(u) + proxies.map { it + u }
                if (good == null) all else all.sortedBy { c -> if (good == "direct" && c == u || good != "direct" && c.startsWith(good)) 0 else 1 }
            }
            else -> listOf(mode + u) + listOfNotNull(jd) + listOf(u)
        }
        return list.distinct()
    }

    private fun remember(c: String, u: String) {
        val key = when { c == u -> "direct"; c.startsWith("https://cdn.jsdelivr.net/") -> "https://cdn.jsdelivr.net/"; else -> c.removeSuffix(u) }
        io.github.zwsys.yunkit.fs.Prefs.putString("ghMirrorGood", key)
    }

    /** GET through the GitHub mirrors when the URL is on GitHub. */
    fun getGh(u: String, headers: Map<String, String> = emptyMap()): String {
        var last: Throwable? = null
        for (c in candidates(u)) try { return get(c, headers).also { remember(c, u) } } catch (t: Throwable) { last = t }
        throw friendly(last)
    }

    /** Download through the GitHub mirrors; reports which route is being tried. */
    fun downloadGh(u: String, out: java.io.File, route: (String) -> Unit = {}, progress: (Long, Long) -> Unit = { _, _ -> }) {
        var last: Throwable? = null
        for (c in candidates(u)) {
            try {
                route(if (c == u) "直连 GitHub" else "经 " + java.net.URI(c).host)
                download(c, out, progress); remember(c, u); return
            } catch (e: InterruptedException) { throw e } catch (t: Throwable) { last = t }
        }
        throw friendly(last)
    }

    private fun friendly(t: Throwable?): Throwable {
        val m = t?.message ?: ""
        val net = t is java.net.UnknownHostException || t is java.net.SocketTimeoutException || t is java.net.ConnectException ||
            m.contains("timeout", true) || m.contains("failed to connect", true) || m.contains("resolve host", true)
        return if (net) java.io.IOException("连不上 GitHub，几个加速线路也都没通。\n可以换个网络（比如流量 / 开代理）再试，或者到 设置 → GitHub 加速 里换线路、填自己的加速地址。\n\n原始错误：$m")
        else t ?: java.io.IOException("无法连接")
    }

    private fun done(f: java.io.File) = f.length()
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
            if (done(tmp) < 64) { tmp.delete(); throw java.io.IOException("下载的文件是空的") }
            if (!tmp.renameTo(out)) { tmp.copyTo(out, true); tmp.delete() }
        }
    }
}
