package io.github.zwsys.yunkit.net

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.IBinder
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import io.github.zwsys.yunkit.YunKitApp
import io.github.zwsys.yunkit.fs.Prefs
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.util.concurrent.atomic.AtomicLong

/**
 * 下载管理器（1.5.0）：HTTP / HTTPS 多线程分段下载、断点续传（暂停、断网、重启云匣后都能接着下）、
 * GitHub 链接自动走「GitHub 加速」。下载时有一个前台通知，关掉界面也会继续。
 */
object Downloads {
    class Task(val id: String, var url: String, var file: String, var threads: Int) {
        @Volatile var total = -1L
        val done = AtomicLong(0)
        @Volatile var state = "等待"   // 等待 / 下载中 / 已暂停 / 完成 / 失败
        @Volatile var error = ""
        @Volatile var speed = 0L
        /** (start, end inclusive, downloaded) per segment; empty = single stream without Range support. */
        var segs = mutableListOf<LongArray>()
        @Volatile var thread: Thread? = null
        fun json() = JSONObject().put("id", id).put("url", url).put("file", file).put("threads", threads).put("total", total).put("done", done.get())
            .put("state", if (state == "下载中" || state == "等待") "已暂停" else state).put("error", error)
            .put("segs", JSONArray().apply { segs.forEach { s -> put(JSONArray().put(s[0]).put(s[1]).put(s[2])) } })
        val name get() = File(file).name
    }

    val tasks = mutableStateListOf<Task>()
    var tick by androidx.compose.runtime.mutableIntStateOf(0)
    private var loaded = false

    fun load() {
        if (loaded) return; loaded = true
        try {
            val a = JSONArray(Prefs.getString("dl.tasks") ?: "[]")
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                val t = Task(o.getString("id"), o.getString("url"), o.getString("file"), o.optInt("threads", 4))
                t.total = o.optLong("total", -1); t.done.set(o.optLong("done")); t.state = o.optString("state", "已暂停"); t.error = o.optString("error")
                o.optJSONArray("segs")?.let { s -> for (k in 0 until s.length()) { val x = s.getJSONArray(k); t.segs += longArrayOf(x.getLong(0), x.getLong(1), x.getLong(2)) } }
                tasks += t
            }
        } catch (_: Exception) {}
    }

    @Synchronized fun persist() = Prefs.putString("dl.tasks", JSONArray().apply { tasks.forEach { put(it.json()) } }.toString())

    fun add(url: String, dir: File, name: String?, threads: Int): Task {
        load()
        val n = io.github.zwsys.yunkit.fs.FileOps.validName(name?.takeIf { it.isNotBlank() } ?: guessName(url))
        val f = io.github.zwsys.yunkit.fs.FileOps.unique(dir.apply { mkdirs() }, n)
        val t = Task(System.currentTimeMillis().toString(), url.trim(), f.path, threads.coerceIn(1, 16))
        tasks.add(0, t); persist(); start(t)
        return t
    }

    fun guessName(url: String): String = try {
        java.net.URLDecoder.decode(url.substringBefore('?').substringBefore('#').trimEnd('/').substringAfterLast('/'), "UTF-8").ifBlank { "download" }
    } catch (_: Exception) { "download" }

    fun start(t: Task) {
        if (t.thread?.isAlive == true) return
        t.state = "等待"; t.error = ""
        Service.ensure()
        t.thread = Thread({ run(t) }, "yk-dl-${t.id}").apply { start() }
    }

    fun pause(t: Task) { t.thread?.interrupt(); if (t.state != "完成") t.state = "已暂停"; persist() }

    fun remove(t: Task, deleteFile: Boolean) {
        val finished = t.state == "完成"
        pause(t); tasks.remove(t); persist()
        if (deleteFile || !finished) File(t.file + ".ykdl").delete()
        if (deleteFile) File(t.file).delete()
    }

    private fun client() = Http.client.newBuilder().readTimeout(30, java.util.concurrent.TimeUnit.SECONDS).build()

    private fun request(url: String, range: String?) = okhttp3.Request.Builder().url(url).header("User-Agent", Http.UA).apply { if (range != null) header("Range", range) }.build()

    /** GitHub links go through the acceleration settings; the first candidate that answers is used. */
    private fun resolve(url: String): String {
        val c = Http.candidates(url)
        if (c.size <= 1) return url
        for (u in c) try { client().newCall(request(u, "bytes=0-0")).execute().use { if (it.isSuccessful) return u } } catch (_: Exception) {}
        return url
    }

    private fun run(t: Task) {
        val part = File(t.file + ".ykdl")
        try {
            t.state = "下载中"; tick++
            val url = resolve(t.url)
            if (t.total < 0 || t.segs.isEmpty() && t.done.get() == 0L) {
                // probe size and range support
                client().newCall(request(url, "bytes=0-")).execute().use { r ->
                    if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
                    val len = r.header("Content-Range")?.substringAfter('/')?.toLongOrNull() ?: r.body?.contentLength() ?: -1
                    t.total = len
                    val ranges = r.code == 206 && len > 0
                    t.segs.clear()
                    if (ranges && t.threads > 1 && len > 2L * 1024 * 1024) {
                        val n = t.threads; val step = len / n
                        for (i in 0 until n) t.segs += longArrayOf(i * step, if (i == n - 1) len - 1 else (i + 1) * step - 1, 0)
                    } else if (ranges) t.segs += longArrayOf(0, len - 1, 0)
                    // also fix the file name from Content-Disposition when we guessed it
                    r.header("Content-Disposition")?.let { cd -> Regex("filename\\*?=(?:UTF-8'')?\"?([^\";]+)").find(cd)?.groupValues?.get(1)?.let { fn ->
                        val dec = try { java.net.URLDecoder.decode(fn, "UTF-8") } catch (_: Exception) { fn }
                        if (File(t.file).name == guessName(t.url) && t.done.get() == 0L) { val nf = io.github.zwsys.yunkit.fs.FileOps.unique(File(t.file).parentFile!!, io.github.zwsys.yunkit.fs.FileOps.validName(dec)); t.file = nf.path }
                    } }
                }
                persist()
            }
            val target = File(t.file + ".ykdl")
            if (t.segs.isEmpty()) {
                // no range support: single stream from the start
                t.done.set(0)
                client().newCall(request(url, null)).execute().use { r ->
                    if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
                    r.body!!.byteStream().use { i -> target.outputStream().use { o -> copy(i, o, t, null) } }
                }
            } else {
                RandomAccessFile(target, "rw").use { if (t.total > 0 && it.length() != t.total) it.setLength(t.total) }
                val workers = t.segs.filter { it[0] + it[2] <= it[1] }.map { s ->
                    Thread {
                        var tries = 0
                        while (s[0] + s[2] <= s[1] && !Thread.currentThread().isInterrupted) {
                            try {
                                client().newCall(request(url, "bytes=${s[0] + s[2]}-${s[1]}")).execute().use { r ->
                                    if (r.code != 206) throw IOException("服务器不支持分段（HTTP ${r.code}）")
                                    RandomAccessFile(target, "rw").use { raf -> raf.seek(s[0] + s[2]); r.body!!.byteStream().use { i -> copy(i, null, t, s, raf) } }
                                }
                            } catch (e: InterruptedException) { break } catch (e: java.io.InterruptedIOException) { if (Thread.currentThread().isInterrupted) break; if (++tries > 5) throw e }
                            catch (e: IOException) { if (++tries > 5) { t.error = e.message ?: "网络错误"; break }; Thread.sleep(1500L * tries) }
                        }
                    }.apply { start() }
                }
                try { workers.forEach { it.join() } } catch (e: InterruptedException) { workers.forEach { it.interrupt() }; workers.forEach { it.join(3000) }; throw e }
                if (t.segs.any { it[0] + it[2] <= it[1] }) throw IOException(t.error.ifEmpty { "下载中断" })
            }
            if (Thread.currentThread().isInterrupted) throw InterruptedException()
            val dst = File(t.file)
            if (dst.exists()) dst.delete()
            if (!target.renameTo(dst)) throw IOException("无法保存文件")
            t.state = "完成"; t.speed = 0
            Service.notifyDone(t)
        } catch (e: InterruptedException) { t.state = "已暂停" }
        catch (e: Throwable) { if (t.state != "已暂停") { t.state = "失败"; t.error = e.message ?: e.javaClass.simpleName } }
        finally { t.speed = 0; persist(); tick++; Service.refresh() }
    }

    private fun copy(i: java.io.InputStream, o: java.io.OutputStream?, t: Task, seg: LongArray?, raf: RandomAccessFile? = null) {
        val buf = ByteArray(1 shl 16)
        var last = System.currentTimeMillis(); var lastDone = t.done.get()
        while (true) {
            if (Thread.currentThread().isInterrupted) throw InterruptedException()
            val n = i.read(buf); if (n < 0) break
            if (raf != null) raf.write(buf, 0, n) else o!!.write(buf, 0, n)
            t.done.addAndGet(n.toLong()); if (seg != null) seg[2] += n
            val now = System.currentTimeMillis()
            if (now - last > 800) { t.speed = (t.done.get() - lastDone) * 1000 / (now - last); last = now; lastDone = t.done.get(); tick++; persist(); Service.refresh() }
        }
    }

    /** Keeps the process alive with a notification while anything downloads. */
    class Service : android.app.Service() {
        override fun onBind(intent: Intent?): IBinder? = null
        override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
            val n = build()
            try {
                if (android.os.Build.VERSION.SDK_INT >= 29) startForeground(71, n, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else startForeground(71, n)
            } catch (_: Throwable) {}
            instance = this
            return START_NOT_STICKY
        }
        override fun onDestroy() { instance = null; super.onDestroy() }

        private fun build(): Notification {
            val nm = getSystemService(NotificationManager::class.java)
            if (android.os.Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel("dl", io.github.zwsys.yunkit.ui.L.tr("下载"), NotificationManager.IMPORTANCE_LOW))
            val running = tasks.filter { it.state == "下载中" || it.state == "等待" }
            val done = running.sumOf { it.done.get() }; val total = running.sumOf { maxOf(it.total, 0) }
            val pi = PendingIntent.getActivity(this, 0, Intent(this, io.github.zwsys.yunkit.MainActivity::class.java).putExtra("open", "downloads"), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            return androidx.core.app.NotificationCompat.Builder(this, "dl").setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle(io.github.zwsys.yunkit.ui.L.tr("正在下载") + " ${running.size}")
                .setContentText(running.firstOrNull()?.name ?: "").setOnlyAlertOnce(true).setOngoing(true).setContentIntent(pi)
                .setProgress(100, if (total > 0) (done * 100 / total).toInt() else 0, total <= 0).build()
        }

        companion object {
            private var instance: Service? = null
            private var lastRefresh = 0L
            fun ensure() {
                val ctx = YunKitApp.app
                try { androidx.core.content.ContextCompat.startForegroundService(ctx, Intent(ctx, Service::class.java)) } catch (_: Throwable) {}
            }
            fun refresh() {
                val s = instance ?: return
                val now = System.currentTimeMillis(); if (now - lastRefresh < 1000) return; lastRefresh = now
                if (tasks.none { it.state == "下载中" || it.state == "等待" }) { s.stopForeground(STOP_FOREGROUND_REMOVE); s.stopSelf(); return }
                s.getSystemService(NotificationManager::class.java).notify(71, s.build())
            }
            fun notifyDone(t: Task) {
                val ctx = YunKitApp.app
                val nm = ctx.getSystemService(NotificationManager::class.java)
                if (android.os.Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel("dl", io.github.zwsys.yunkit.ui.L.tr("下载"), NotificationManager.IMPORTANCE_LOW))
                val pi = PendingIntent.getActivity(ctx, t.id.hashCode(), Intent(ctx, io.github.zwsys.yunkit.MainActivity::class.java).putExtra(io.github.zwsys.yunkit.screens.Shortcuts.EXTRA, t.file), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                try { nm.notify(t.id.hashCode(), androidx.core.app.NotificationCompat.Builder(ctx, "dl").setSmallIcon(android.R.drawable.stat_sys_download_done)
                    .setContentTitle(io.github.zwsys.yunkit.ui.L.tr("下载完成")).setContentText(t.name).setAutoCancel(true).setContentIntent(pi).build()) } catch (_: SecurityException) {}
            }
        }
    }
}
