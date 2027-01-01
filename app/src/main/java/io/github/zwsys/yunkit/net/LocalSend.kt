package io.github.zwsys.yunkit.net

import android.content.Context
import android.net.wifi.WifiManager
import android.os.Build
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import io.github.zwsys.yunkit.YunKitApp
import io.github.zwsys.yunkit.fs.FileOps
import io.github.zwsys.yunkit.fs.Prefs
import io.github.zwsys.yunkit.ui.Ui
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.DatagramPacket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/**
 * LocalSend-compatible send / receive on the local network (protocol v2, https://github.com/localsend/protocol).
 * Re-implemented from the public protocol; not made by LocalSend.
 *
 *  - Discovery: multicast announce on 224.0.0.167:53317 + answering announces via POST /register,
 *    plus an optional subnet scan for networks that drop multicast.
 *  - Sending: POST /prepare-upload → POST /upload per file (https peers: their self-signed cert is accepted,
 *    as LocalSend itself does — the fingerprint identifies the device).
 *  - Receiving (off by default): our own plain-HTTP endpoint (protocol "http"); every incoming transfer is
 *    confirmed by the user; optional PIN. Files go to Download/LocalSend.
 */
object LocalSend {
    const val PORT = 53317
    const val GROUP = "224.0.0.167"
    const val API = "/api/localsend/v2"

    data class Device(val alias: String, val ip: String, val port: Int, val https: Boolean, val model: String?, val type: String?, val fingerprint: String) {
        val base get() = (if (https) "https" else "http") + "://$ip:$port$API"
    }
    class Received(val name: String, val path: String?, val text: String?, val from: String, val time: Long)

    val devices = mutableStateListOf<Device>()
    val received = mutableStateListOf<Received>()
    val receiving = mutableStateOf(false)
    val status = mutableStateOf("")

    var alias: String
        get() = Prefs.getString("ls_alias") ?: ("云匣 · " + (Build.MODEL ?: "Android"))
        set(v) = Prefs.putString("ls_alias", v.trim().ifEmpty { "云匣" })
    var pin: String
        get() = Prefs.getString("ls_pin") ?: ""
        set(v) = Prefs.putString("ls_pin", v.trim())
    val fingerprint: String by lazy { Prefs.getString("ls_fp") ?: UUID.randomUUID().toString().replace("-", "").also { Prefs.putString("ls_fp", it) } }
    val saveDir: File get() = File(io.github.zwsys.yunkit.screens.storageRoot, "Download/LocalSend").apply { mkdirs() }

    private fun me(announce: Boolean? = null) = JSONObject().apply {
        put("alias", alias); put("version", "2.1"); put("deviceModel", Build.MODEL ?: "Android"); put("deviceType", "mobile")
        put("fingerprint", fingerprint); put("port", PORT); put("protocol", "http"); put("download", false)
        if (announce != null) put("announce", announce)
    }

    // ---- HTTP client (accepts LocalSend's self-signed certificates) ---------------------------------

    private val trustAll = object : X509TrustManager {
        override fun checkClientTrusted(c: Array<out X509Certificate>?, a: String?) {}
        override fun checkServerTrusted(c: Array<out X509Certificate>?, a: String?) {}
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }
    private val client: okhttp3.OkHttpClient by lazy {
        val ssl = SSLContext.getInstance("TLS").apply { init(null, arrayOf<TrustManager>(trustAll), SecureRandom()) }
        okhttp3.OkHttpClient.Builder().sslSocketFactory(ssl.socketFactory, trustAll).hostnameVerifier { _, _ -> true }
            .connectTimeout(4, TimeUnit.SECONDS).readTimeout(0, TimeUnit.SECONDS).writeTimeout(0, TimeUnit.SECONDS).build()
    }
    private val quick: okhttp3.OkHttpClient by lazy { client.newBuilder().connectTimeout(700, TimeUnit.MILLISECONDS).readTimeout(1500, TimeUnit.MILLISECONDS).build() }
    private val JSON = "application/json; charset=utf-8".toMediaType()

    // ---- discovery ------------------------------------------------------------------------------------

    @Volatile private var mcast: MulticastSocket? = null
    private var lock: WifiManager.MulticastLock? = null
    private var users = 0

    private fun addDevice(j: JSONObject, ip: String) {
        val fp = j.optString("fingerprint"); if (fp.isEmpty() || fp == fingerprint) return
        val d = Device(j.optString("alias", ip), ip, j.optInt("port", PORT), j.optString("protocol", "https") != "http",
            j.optString("deviceModel").ifEmpty { null }, j.optString("deviceType").ifEmpty { null }, fp)
        Ui.scope.launch {
            val i = devices.indexOfFirst { it.fingerprint == fp || (it.ip == ip && it.port == d.port) }
            if (i >= 0) devices[i] = d else devices += d
        }
    }

    /** Start listening / announcing (reference-counted: the LocalSend page and 「接收」 each hold one). */
    @Synchronized fun startDiscovery() {
        users++
        if (mcast != null) { announce(); return }
        try {
            val wm = YunKitApp.app.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            lock = wm.createMulticastLock("yunkit-localsend").apply { setReferenceCounted(false); acquire() }
        } catch (_: Throwable) {}
        try {
            val s = MulticastSocket(null).apply { reuseAddress = true; bind(InetSocketAddress(PORT)); @Suppress("DEPRECATION") joinGroup(InetAddress.getByName(GROUP)); soTimeout = 0 }
            mcast = s
            Thread({
                val buf = ByteArray(8192)
                while (!s.isClosed) try {
                    val p = DatagramPacket(buf, buf.size); s.receive(p)
                    val j = JSONObject(String(p.data, 0, p.length, Charsets.UTF_8))
                    val ip = p.address.hostAddress ?: continue
                    addDevice(j, ip)
                    if (j.optBoolean("announce", j.optBoolean("announcement", false)) && j.optString("fingerprint") != fingerprint) respond(j, ip)
                } catch (_: Throwable) { if (s.isClosed) break }
            }, "ls-mcast").apply { isDaemon = true; start() }
            announce()
        } catch (e: Throwable) { status.value = "无法监听局域网广播：${e.message}" }
    }

    @Synchronized fun stopDiscovery() {
        users = (users - 1).coerceAtLeast(0)
        if (users > 0 || receiving.value) return
        try { mcast?.close() } catch (_: Throwable) {}
        mcast = null
        try { lock?.release() } catch (_: Throwable) {}
        lock = null
    }

    fun announce() {
        Thread {
            val data = me(true).toString().toByteArray()
            repeat(3) { n ->
                try { (mcast ?: MulticastSocket()).send(DatagramPacket(data, data.size, InetAddress.getByName(GROUP), PORT)) } catch (_: Throwable) {}
                Thread.sleep(if (n == 0) 100 else 500)
            }
        }.apply { isDaemon = true; start() }
    }

    /** Answer an announce: POST our info to its /register; if that fails, answer on multicast. */
    private fun respond(j: JSONObject, ip: String) {
        Thread {
            val https = j.optString("protocol", "https") != "http"
            val url = (if (https) "https" else "http") + "://$ip:${j.optInt("port", PORT)}$API/register"
            try { quick.newCall(okhttp3.Request.Builder().url(url).post(me().toString().toRequestBody(JSON)).build()).execute().use { r ->
                if (r.isSuccessful) r.body?.string()?.let { b -> try { addDevice(JSONObject(b), ip) } catch (_: Throwable) {} }
            } } catch (_: Throwable) {
                try { val d = me(false).toString().toByteArray(); mcast?.send(DatagramPacket(d, d.size, InetAddress.getByName(GROUP), PORT)) } catch (_: Throwable) {}
            }
        }.apply { isDaemon = true; start() }
    }

    /** For networks that drop multicast: ask every host of our /24 for /register (both protocols). */
    fun scanSubnet(onDone: () -> Unit = {}) {
        val ips = NetUtil.lanIps().filter { it.count { c -> c == '.' } == 3 }
        if (ips.isEmpty()) { Ui.toast("没有连接局域网（Wi-Fi / 热点）"); onDone(); return }
        status.value = "正在扫描 ${ips.first().substringBeforeLast('.')}.*…"
        val pool = Executors.newFixedThreadPool(48)
        val body = me().toString()
        for (my in ips.take(2)) {
            val prefix = my.substringBeforeLast('.')
            for (h in 1..254) {
                val ip = "$prefix.$h"; if (ip == my) continue
                pool.execute {
                    for (proto in listOf("https", "http")) try {
                        quick.newCall(okhttp3.Request.Builder().url("$proto://$ip:$PORT$API/register").post(body.toRequestBody(JSON)).build()).execute().use { r ->
                            if (r.isSuccessful) { addDevice(JSONObject(r.body!!.string()), ip); return@execute }
                        }
                    } catch (_: Throwable) {}
                }
            }
        }
        Thread { pool.shutdown(); pool.awaitTermination(30, TimeUnit.SECONDS); Ui.scope.launch { status.value = "扫描完成，找到 ${devices.size} 台设备"; onDone() } }.start()
    }

    // ---- sending ------------------------------------------------------------------------------------------

    class Item(val id: String, val file: File?, val name: String, val size: Long, val type: String, val text: String? = null)

    fun itemsFor(files: List<File>): List<Item> {
        val out = ArrayList<Item>()
        fun add(f: File, rel: String) {
            if (f.isDirectory) f.listFiles()?.forEach { add(it, "$rel/${it.name}") }
            else if (f.isFile) out += Item(UUID.randomUUID().toString(), f, rel, f.length(),
                android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(f.extension.lowercase()) ?: "application/octet-stream")
        }
        files.forEach { add(it, it.name) }
        return out
    }

    fun textItem(text: String) = Item(UUID.randomUUID().toString(), null, "文字_${System.currentTimeMillis() / 1000}.txt", text.toByteArray().size.toLong(), "text/plain", text)

    class Rejected(msg: String) : Exception(msg)
    class NeedPin : Exception("对方设置了 PIN")

    /**
     * Sends [items] to [d]; [progress] gets (file name, file done, file size, total done, total size).
     * Blocking — call from a background thread.
     */
    fun send(d: Device, items: List<Item>, pinCode: String?, progress: (String, Long, Long, Long, Long) -> Unit) {
        val files = JSONObject()
        items.forEach { it0 ->
            files.put(it0.id, JSONObject().apply {
                put("id", it0.id); put("fileName", it0.name); put("size", it0.size); put("fileType", it0.type)
                if (it0.text != null) put("preview", it0.text)
            })
        }
        val body = JSONObject().put("info", me()).put("files", files).toString()
        val url = d.base + "/prepare-upload" + (pinCode?.takeIf { it.isNotEmpty() }?.let { "?pin=" + java.net.URLEncoder.encode(it, "UTF-8") } ?: "")
        val resp = client.newCall(okhttp3.Request.Builder().url(url).post(body.toRequestBody(JSON)).build()).execute().use { r ->
            when (r.code) {
                200 -> JSONObject(r.body!!.string())
                204 -> return   // the receiver needs nothing more (e.g. a text it just showed)
                401 -> throw NeedPin()
                403 -> throw Rejected("对方拒绝了")
                409 -> throw Rejected("对方正在接收别的文件")
                429 -> throw Rejected("请求太频繁，稍后再试")
                else -> throw Rejected("对方返回 HTTP ${r.code}")
            }
        }
        val session = resp.getString("sessionId")
        val tokens = resp.getJSONObject("files")
        val total = items.filter { tokens.has(it.id) }.sumOf { it.size }
        var done = 0L
        for (it0 in items) {
            val token = tokens.optString(it0.id).ifEmpty { null } ?: continue
            val u = d.base + "/upload?sessionId=" + session + "&fileId=" + it0.id + "&token=" + token
            val start = done
            val rb = object : okhttp3.RequestBody() {
                override fun contentType() = it0.type.toMediaTypeOrNull()
                override fun contentLength() = it0.size
                override fun writeTo(sink: okio.BufferedSink) {
                    val src: InputStream = it0.file?.inputStream() ?: (it0.text ?: "").toByteArray().inputStream()
                    src.use { i ->
                        val buf = ByteArray(1 shl 16); var fd = 0L; var last = 0L
                        while (true) {
                            if (Thread.currentThread().isInterrupted) throw InterruptedException()
                            val n = i.read(buf); if (n < 0) break
                            sink.write(buf, 0, n); fd += n
                            val t = System.currentTimeMillis()
                            if (t - last > 150) { last = t; progress(it0.name, fd, it0.size, start + fd, total) }
                        }
                    }
                }
            }
            try {
                client.newCall(okhttp3.Request.Builder().url(u).post(rb).build()).execute().use { r ->
                    if (!r.isSuccessful) throw Rejected("上传 ${it0.name} 失败：HTTP ${r.code}")
                }
            } catch (e: Throwable) {
                try { client.newCall(okhttp3.Request.Builder().url(d.base + "/cancel?sessionId=$session").post("".toRequestBody(JSON)).build()).execute().close() } catch (_: Throwable) {}
                throw e
            }
            done += it0.size
            progress(it0.name, it0.size, it0.size, done, total)
        }
    }

    // ---- receiving (HTTP server) ----------------------------------------------------------------------------

    private var server: ServerSocket? = null
    private class Session(val id: String, val from: String, val files: Map<String, Pair<String, Long>>, val tokens: Map<String, String>) { val done = java.util.concurrent.atomic.AtomicInteger(0) }
    private val sessions = ConcurrentHashMap<String, Session>()
    private val busy = java.util.concurrent.atomic.AtomicBoolean(false)

    fun setReceiving(on: Boolean) {
        if (on == receiving.value) return
        if (on) {
            try {
                val s = ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(PORT)) }
                server = s; receiving.value = true
                startDiscovery()
                Thread({
                    while (!s.isClosed) try { val c = s.accept(); Thread({ handle(c) }, "ls-conn").apply { isDaemon = true; start() } } catch (_: Throwable) { if (s.isClosed) break }
                }, "ls-server").apply { isDaemon = true; start() }
                status.value = "正在接收：其他设备现在能看到「$alias」"
            } catch (e: Throwable) { receiving.value = false; Ui.message("无法开启接收", "端口 $PORT 被占用或没有网络：${e.message}") }
        } else {
            try { server?.close() } catch (_: Throwable) {}
            server = null; receiving.value = false; sessions.clear(); busy.set(false)
            stopDiscovery()
            status.value = "接收已关闭"
        }
    }

    private fun readLine(i: InputStream): String? {
        val sb = StringBuilder(); var c: Int
        while (true) { c = i.read(); if (c < 0) return if (sb.isEmpty()) null else sb.toString(); if (c == '\n'.code) break; if (c != '\r'.code) sb.append(c.toChar()) ; if (sb.length > 16384) return null }
        return sb.toString()
    }

    private fun reply(o: OutputStream, code: Int, body: String? = null) {
        val text = when (code) { 200 -> "OK"; 204 -> "No Content"; 400 -> "Bad Request"; 401 -> "Unauthorized"; 403 -> "Forbidden"; 404 -> "Not Found"; 409 -> "Conflict"; else -> "Error" }
        val b = body?.toByteArray() ?: ByteArray(0)
        o.write(("HTTP/1.1 $code $text\r\nContent-Type: application/json\r\nContent-Length: ${b.size}\r\nConnection: close\r\n\r\n").toByteArray())
        o.write(b); o.flush()
    }

    /** Ask the user on screen; blocks the connection thread until they answer (60 s → declined). */
    private fun askUser(title: String, text: String, ok: String): Boolean {
        val latch = CountDownLatch(1); var yes = false
        Ui.scope.launch {
            Ui.dialog.value = { io.github.zwsys.yunkit.ui.MxDialog(title) {
                androidx.compose.material3.Text(text, color = io.github.zwsys.yunkit.ui.C.Text2)
                io.github.zwsys.yunkit.ui.DialogButtons(ok, cancel = "拒绝", onCancel = { Ui.dismiss(); latch.countDown() }) { yes = true; Ui.dismiss(); latch.countDown() }
            } }
        }
        val answered = latch.await(60, TimeUnit.SECONDS)
        if (!answered) Ui.scope.launch { Ui.dismiss() }
        return yes
    }

    private fun handle(c: Socket) {
        c.use { sock ->
            sock.soTimeout = 30_000
            val i = BufferedInputStream(sock.getInputStream()); val o = sock.getOutputStream()
            val line = readLine(i) ?: return
            val parts = line.split(' '); if (parts.size < 2) return
            val method = parts[0]; val target = parts[1]
            val headers = HashMap<String, String>()
            while (true) { val h = readLine(i) ?: break; if (h.isEmpty()) break; val k = h.substringBefore(':').trim().lowercase(); headers[k] = h.substringAfter(':').trim() }
            val path = target.substringBefore('?')
            val q = target.substringAfter('?', "").split('&').filter { it.contains('=') }.associate { URLDecoder.decode(it.substringBefore('='), "UTF-8") to URLDecoder.decode(it.substringAfter('='), "UTF-8") }
            val len = headers["content-length"]?.toLongOrNull() ?: 0L
            val ip = sock.inetAddress.hostAddress ?: "?"
            fun body(): String { if (len <= 0 || len > 4_000_000) return ""; val b = ByteArray(len.toInt()); var r = 0; while (r < b.size) { val n = i.read(b, r, b.size - r); if (n < 0) break; r += n }; return String(b, 0, r, Charsets.UTF_8) }
            when {
                path == "$API/register" && method == "POST" -> { try { addDevice(JSONObject(body()), ip) } catch (_: Throwable) {}; reply(o, 200, me().toString()) }
                path == "$API/info" -> reply(o, 200, me().toString())
                path == "$API/prepare-upload" && method == "POST" -> {
                    val j = try { JSONObject(body()) } catch (_: Throwable) { reply(o, 400); return }
                    if (pin.isNotEmpty() && q["pin"] != pin) { reply(o, 401); return }
                    if (!busy.compareAndSet(false, true)) { reply(o, 409); return }
                    try {
                        val info = j.optJSONObject("info"); val from = info?.optString("alias") ?: ip
                        info?.let { addDevice(it, ip) }
                        val fj = j.getJSONObject("files")
                        val files = LinkedHashMap<String, Pair<String, Long>>(); var onlyText: String? = null
                        for (k in fj.keys()) {
                            val f = fj.getJSONObject(k)
                            files[k] = f.optString("fileName", k) to f.optLong("size")
                            if (fj.length() == 1 && f.optString("fileType").startsWith("text/") && f.has("preview")) onlyText = f.optString("preview")
                        }
                        if (onlyText != null) {
                            val ok = askUser("「$from」发来一段文字", onlyText.take(2000), "复制")
                            if (ok) {
                                val cm = YunKitApp.app.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                                Ui.scope.launch { cm.setPrimaryClip(android.content.ClipData.newPlainText("LocalSend", onlyText)); Ui.toast("已复制") }
                            }
                            Ui.scope.launch { received.add(0, Received("文字", null, onlyText, from, System.currentTimeMillis())) }
                            reply(o, 204); busy.set(false); return
                        }
                        val total = files.values.sumOf { it.second }
                        val list = files.values.take(8).joinToString("\n") { "• ${it.first}（${FileOps.size(it.second)}）" } + if (files.size > 8) "\n…" else ""
                        if (!askUser("接收「$from」的 ${files.size} 个文件？", "共 ${FileOps.size(total)}，保存到 Download/LocalSend\n\n$list", "接收")) { reply(o, 403); busy.set(false); return }
                        val sid = UUID.randomUUID().toString()
                        val tokens = files.keys.associateWith { UUID.randomUUID().toString().take(12) }
                        sessions[sid] = Session(sid, from, files, tokens)
                        reply(o, 200, JSONObject().put("sessionId", sid).put("files", JSONObject(tokens)).toString())
                        Ui.scope.launch { status.value = "正在接收「$from」的 ${files.size} 个文件…" }
                    } catch (e: Throwable) { busy.set(false); try { reply(o, 500) } catch (_: Throwable) {} }
                }
                path == "$API/upload" && method == "POST" -> {
                    val s = sessions[q["sessionId"]] ?: run { reply(o, 403); return }
                    val fid = q["fileId"] ?: ""; if (s.tokens[fid] != q["token"]) { reply(o, 403); return }
                    val (name, _) = s.files[fid] ?: run { reply(o, 400); return }
                    val safe = name.split('/', '\\').filter { it.isNotEmpty() && it != ".." && it != "." }.map { FileOps.validName(it) }
                    val dir = safe.dropLast(1).fold(saveDir) { d, p -> File(d, p) }.apply { mkdirs() }
                    val out = FileOps.unique(dir, safe.lastOrNull() ?: "file")
                    try {
                        out.outputStream().use { fo ->
                            val buf = ByteArray(1 shl 16); var left = len
                            while (left > 0) { val n = i.read(buf, 0, minOf(buf.size.toLong(), left).toInt()); if (n < 0) break; fo.write(buf, 0, n); left -= n }
                            if (left > 0) throw java.io.IOException("连接中断")
                        }
                        reply(o, 200)
                        Ui.scope.launch { received.add(0, Received(out.name, out.path, null, s.from, System.currentTimeMillis())) }
                    } catch (e: Throwable) { out.delete(); try { reply(o, 500) } catch (_: Throwable) {} }
                    // session ends when every file arrived
                    if (s.done.incrementAndGet() >= s.files.size) { sessions.remove(s.id); busy.set(false); Ui.scope.launch { status.value = "已收到「${s.from}」的文件 → Download/LocalSend"; Ui.toast("LocalSend：接收完成") } }
                }
                path == "$API/cancel" -> { sessions.remove(q["sessionId"]); busy.set(false); reply(o, 200); Ui.scope.launch { status.value = "对方取消了发送" } }
                else -> reply(o, 404)
            }
        }
    }
}
