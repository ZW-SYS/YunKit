package io.github.zwsys.yunkit.screens

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.os.IBinder
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.zwsys.yunkit.YunKitApp
import io.github.zwsys.yunkit.fs.FileOps
import io.github.zwsys.yunkit.fs.Prefs
import io.github.zwsys.yunkit.net.Http
import io.github.zwsys.yunkit.ui.C
import io.github.zwsys.yunkit.ui.DialogButtons
import io.github.zwsys.yunkit.ui.Field
import io.github.zwsys.yunkit.ui.MxDialog
import io.github.zwsys.yunkit.ui.Text
import io.github.zwsys.yunkit.ui.Ui
import io.github.zwsys.yunkit.ui.io
import org.json.JSONObject
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File

/** 视频后台播放时挂一个前台通知，系统就不会把云匣杀掉。 */
class BgPlayService : android.app.Service() {
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val title = intent?.getStringExtra("t") ?: ""
        val nm = getSystemService(NotificationManager::class.java)
        if (android.os.Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel("bgplay", io.github.zwsys.yunkit.ui.L.tr("后台播放"), NotificationManager.IMPORTANCE_LOW))
        val pi = PendingIntent.getActivity(this, 1, Intent(this, io.github.zwsys.yunkit.MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = androidx.core.app.NotificationCompat.Builder(this, "bgplay").setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(io.github.zwsys.yunkit.ui.L.tr("云匣正在后台播放")).setContentText(title).setContentIntent(pi).setOngoing(true).build()
        try {
            if (android.os.Build.VERSION.SDK_INT >= 29) startForeground(72, n, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK) else startForeground(72, n)
        } catch (_: Throwable) { stopSelf() }
        return START_NOT_STICKY
    }

    companion object {
        fun start(title: String) = try { androidx.core.content.ContextCompat.startForegroundService(YunKitApp.app, Intent(YunKitApp.app, BgPlayService::class.java).putExtra("t", title)) } catch (_: Throwable) { null }
        fun stop() { try { YunKitApp.app.stopService(Intent(YunKitApp.app, BgPlayService::class.java)) } catch (_: Throwable) {} }
    }
}

/**
 * 在线字幕搜索：assrt.net（伪射手，中文字幕多）和 OpenSubtitles。两家都要求每个用户自己注册拿 Token / API Key（免费），
 * 云匣不内置任何人的密钥。下载的字幕放在视频旁边，和视频同名，下次自动加载。
 */
object SubtitleSearch {
    class Hit(val title: String, val lang: String, val source: String, val fetch: () -> List<Pair<String, ByteArray>>)

    fun open(video: File, onFile: (File) -> Unit) {
        val assrt = Prefs.getString("sub.assrt"); val os = Prefs.getString("sub.os")
        if (assrt.isNullOrBlank() && os.isNullOrBlank()) { keys { open(video, onFile) }; return }
        val guess = video.nameWithoutExtension.replace(Regex("[._]"), " ").replace(Regex("(?i)\\b(1080p|2160p|720p|4k|x264|x265|hevc|h264|h265|web-?dl|bluray|hdr|aac|10bit)\\b.*"), "").trim()
        Ui.input("搜索字幕", guess, "片名，可以加季集如 S01E02") { q ->
            Ui.task("正在搜索…") {
                val hits = io { search(q.trim(), assrt, os) }
                if (hits.isEmpty()) { Ui.message("没找到", "换个关键字试试（英文片名往往更好搜）。"); return@task }
                Ui.choose("选择字幕（${hits.size}）", hits.map { "[${it.source}] ${it.lang} · ${it.title}" } + "修改 Token / API Key") { i ->
                    if (i == hits.size) { keys { }; return@choose }
                    Ui.task("正在下载字幕…") {
                        val files = io { hits[i].fetch() }
                        val subs = files.filter { io.github.zwsys.yunkit.fs.FileTypes.ext(it.first) in VideoScreen.SUB_EXTS }
                        if (subs.isEmpty()) { Ui.message("下载的包里没有字幕文件", files.joinToString("\n") { it.first }); return@task }
                        val pick = { k: Int ->
                            val (n, b) = subs[k]
                            val out = io.github.zwsys.yunkit.fs.FileOps.unique(video.parentFile ?: storageRoot, video.nameWithoutExtension + "." + n.substringBeforeLast('.').takeLast(12).replace(Regex("[^A-Za-z0-9\u4e00-\u9fa5]"), "") + "." + io.github.zwsys.yunkit.fs.FileTypes.ext(n))
                            out.writeBytes(b); onFile(out)
                        }
                        if (subs.size == 1) pick(0) else Ui.choose("压缩包里有 ${subs.size} 个字幕", subs.map { it.first }) { k -> pick(k) }
                    }
                }
            }
        }
    }

    fun keys(then: () -> Unit) {
        Ui.dialog.value = {
            var a by remember { mutableStateOf(Prefs.getString("sub.assrt") ?: "") }
            var o by remember { mutableStateOf(Prefs.getString("sub.os") ?: "") }
            MxDialog("在线字幕", "两家任选一家填，都是免费注册") {
                Text("assrt.net（射手网·伪，中文字幕多）：注册后在「用户面板」里能看到 API Token。", fontSize = 12.sp, color = C.Text3)
                Field(a, { a = it }, "assrt Token")
                Spacer(Modifier.height(8.dp))
                Text("OpenSubtitles.com：注册后在 Consumers 里建一个 API Key（每天能下载 5 个）。", fontSize = 12.sp, color = C.Text3)
                Field(o, { o = it }, "OpenSubtitles API Key")
                DialogButtons("保存") { Prefs.putString("sub.assrt", a.trim().ifEmpty { null }); Prefs.putString("sub.os", o.trim().ifEmpty { null }); Ui.dismiss(); then() }
            }
        }
    }

    private fun search(q: String, assrt: String?, os: String?): List<Hit> {
        val out = ArrayList<Hit>()
        if (!assrt.isNullOrBlank()) try {
            val j = JSONObject(Http.get("https://api.assrt.net/v1/sub/search?token=$assrt&cnt=20&q=" + java.net.URLEncoder.encode(q, "UTF-8")))
            val subs = j.optJSONObject("sub")?.optJSONArray("subs")
            if (subs != null) for (i in 0 until subs.length()) {
                val s = subs.getJSONObject(i); val id = s.getLong("id")
                val lang = s.optJSONObject("lang")?.optString("desc") ?: ""
                out += Hit(s.optString("native_name").ifEmpty { s.optString("videoname") }, lang, "assrt") {
                    val d = JSONObject(Http.get("https://api.assrt.net/v1/sub/detail?token=$assrt&id=$id")).getJSONObject("sub").getJSONArray("subs").getJSONObject(0)
                    val list = d.optJSONArray("filelist")
                    if (list != null && list.length() > 0) (0 until list.length()).map { list.getJSONObject(it) }.map { it.getString("f") to bytes(it.getString("url")) }
                    else unpack(d.optString("filename", "sub.zip"), bytes(d.getString("url")))
                }
            }
        } catch (_: Exception) {}
        if (!os.isNullOrBlank()) try {
            val h = mapOf("Api-Key" to os, "Accept" to "application/json")
            val j = JSONObject(Http.get("https://api.opensubtitles.com/api/v1/subtitles?query=" + java.net.URLEncoder.encode(q, "UTF-8") + "&languages=zh-cn,zh-tw,en", h))
            val data = j.optJSONArray("data")
            if (data != null) for (i in 0 until minOf(data.length(), 20)) {
                val a = data.getJSONObject(i).getJSONObject("attributes")
                val file = a.optJSONArray("files")?.optJSONObject(0) ?: continue
                val fid = file.getLong("file_id")
                out += Hit(a.optString("release").ifEmpty { file.optString("file_name") }, a.optString("language"), "OpenSubtitles") {
                    val body = JSONObject().put("file_id", fid).toString().toRequestBody("application/json".toMediaTypeOrNull())
                    val req = okhttp3.Request.Builder().url("https://api.opensubtitles.com/api/v1/download").header("Api-Key", os).header("User-Agent", Http.UA).header("Accept", "application/json").post(body).build()
                    val link = Http.client.newCall(req).execute().use { r -> if (!r.isSuccessful) throw java.io.IOException("OpenSubtitles：HTTP ${r.code}（可能今天的下载次数用完了）"); JSONObject(r.body!!.string()) }
                    listOf(link.optString("file_name", "sub.srt") to bytes(link.getString("link")))
                }
            }
        } catch (_: Exception) {}
        return out
    }

    private fun bytes(url: String): ByteArray = Http.client.newCall(okhttp3.Request.Builder().url(url).header("User-Agent", Http.UA).build()).execute().use { r ->
        if (!r.isSuccessful) throw java.io.IOException("HTTP ${r.code}"); r.body!!.bytes()
    }

    /** zip / 7z / rar-less archives → entries; a plain subtitle stays as is. */
    private fun unpack(name: String, b: ByteArray): List<Pair<String, ByteArray>> {
        val e = io.github.zwsys.yunkit.fs.FileTypes.ext(name)
        if (e == "zip") return java.util.zip.ZipInputStream(b.inputStream()).use { z -> generateSequence { z.nextEntry }.filter { !it.isDirectory }.map { it.name.substringAfterLast('/') to z.readBytes() }.toList() }
        if (e == "7z") {
            val f = File(FileOps.cacheDir("subs"), "s.7z").apply { writeBytes(b) }
            val out = ArrayList<Pair<String, ByteArray>>()
            org.apache.commons.compress.archivers.sevenz.SevenZFile.builder().setFile(f).get().use { z ->
                var en = z.nextEntry
                while (en != null) { if (!en.isDirectory) out += en.name.substringAfterLast('/') to z.getInputStream(en).readBytes(); en = z.nextEntry }
            }
            return out
        }
        return listOf(name to b)
    }
}
