package io.github.zwsys.yunkit.net

import java.io.BufferedInputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.concurrent.Executors

object NetUtil {
    /** LAN IPv4 addresses (Wi-Fi / hotspot / USB tethering), best first. */
    fun lanIps(): List<String> = try {
        NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }
            .sortedBy { if (it.name.startsWith("wlan")) 0 else if (it.name.startsWith("ap") || it.name.startsWith("swlan")) 1 else 2 }
            .flatMap { it.inetAddresses.toList() }.filterIsInstance<Inet4Address>().map { it.hostAddress ?: "" }.filter { it.isNotEmpty() }
    } catch (_: Exception) { emptyList() }
}

/**
 * 浏览器访问：a tiny HTTP server on the LAN. Browse folders, download (with Range, so videos seek),
 * upload (multipart) and make folders under [root]. Every request needs the 6-digit access code
 * (cookie after the first ?code=… or the login form). Nothing is reachable outside the local network
 * unless the user forwards the port themselves.
 */
class ShareServer(private val root: File, val port: Int, val code: String, private val allowWrite: Boolean, private val log: (String) -> Unit) {
    private var server: ServerSocket? = null
    private val pool = Executors.newFixedThreadPool(8)
    @Volatile var running = false; private set

    fun start() {
        val s = ServerSocket(port); server = s; running = true
        Thread {
            while (running) {
                val c = try { s.accept() } catch (_: Exception) { break }
                pool.execute { try { handle(c) } catch (_: Throwable) {} finally { try { c.close() } catch (_: Exception) {} } }
            }
        }.apply { isDaemon = true; start() }
    }

    fun stop() { running = false; try { server?.close() } catch (_: Exception) {}; pool.shutdownNow() }

    private class Req(val method: String, val path: String, val query: Map<String, String>, val headers: Map<String, String>, val body: InputStream)

    private fun readLine(i: InputStream): String? {
        val sb = StringBuilder()
        while (true) { val b = i.read(); if (b < 0) return if (sb.isEmpty()) null else sb.toString(); if (b == '\n'.code) return sb.toString().trimEnd('\r'); sb.append(b.toChar()); if (sb.length > 16384) return null }
    }

    private fun parseQuery(q: String) = q.split('&').filter { it.contains('=') }.associate { URLDecoder.decode(it.substringBefore('='), "UTF-8") to URLDecoder.decode(it.substringAfter('='), "UTF-8") }

    private fun handle(sock: Socket) {
        sock.soTimeout = 60_000
        val inp = BufferedInputStream(sock.getInputStream(), 1 shl 16)
        val out = sock.getOutputStream()
        val line = readLine(inp) ?: return
        val parts = line.split(' ')
        if (parts.size < 2) return
        val headers = HashMap<String, String>()
        while (true) { val h = readLine(inp) ?: break; if (h.isEmpty()) break; headers[h.substringBefore(':').trim().lowercase()] = h.substringAfter(':').trim() }
        val rawPath = parts[1].substringBefore('?')
        val req = Req(parts[0], URLDecoder.decode(rawPath.replace("+", "%2B"), "UTF-8"), parseQuery(parts[1].substringAfter('?', "")), headers, inp)
        log("${sock.inetAddress.hostAddress} ${req.method} ${req.path}")

        val cookieOk = headers["cookie"]?.split(';')?.any { it.trim() == "ykcode=$code" } == true
        if (!cookieOk) {
            val given = req.query["code"] ?: if (req.method == "POST" && rawPath == "/__login") parseQuery(String(readBody(req, 1024))).get("code") else null
            if (given == code) { redirect(out, req.query["to"] ?: "/", "ykcode=$code; Path=/; HttpOnly"); return }
            html(out, 401, page("云匣 · 访问码", """<form method="post" action="/__login"><p>请输入手机上「浏览器访问」页面显示的 6 位访问码</p>
                <input name="code" inputmode="numeric" autofocus style="font-size:24px;width:8em"> <button style="font-size:20px">进入</button></form>""")); return
        }
        val f = File(root, req.path).canonicalFile
        if (!f.path.startsWith(root.canonicalPath)) { html(out, 403, page("403", "禁止访问")); return }
        when {
            req.method == "POST" && req.query.containsKey("mkdir") && allowWrite -> {
                val n = parseQuery(String(readBody(req, 4096)))["name"].orEmpty().replace('/', '_').trim()
                if (n.isNotEmpty()) File(f, n).mkdirs()
                redirect(out, rawPath, null)
            }
            req.method == "POST" && allowWrite -> { upload(req, f); redirect(out, rawPath, null) }
            f.isDirectory -> html(out, 200, listing(f, rawPath))
            f.isFile -> sendFile(out, f, req.headers["range"], req.query.containsKey("dl"))
            else -> html(out, 404, page("404", "没有这个文件"))
        }
    }

    private fun readBody(r: Req, max: Int): ByteArray {
        val len = r.headers["content-length"]?.toIntOrNull() ?: 0
        val n = minOf(len, max); val b = ByteArray(n); var o = 0
        while (o < n) { val k = r.body.read(b, o, n - o); if (k < 0) break; o += k }
        return b
    }

    /** Streaming multipart/form-data parser (one or more files). */
    private fun upload(r: Req, dir: File) {
        val ct = r.headers["content-type"] ?: return
        val boundary = ("--" + ct.substringAfter("boundary=", "").trim('"')).toByteArray()
        if (boundary.size <= 2) return
        val total = r.headers["content-length"]?.toLongOrNull() ?: return
        val body = object : InputStream() {
            var left = total
            override fun read(): Int { if (left <= 0) return -1; val b = r.body.read(); if (b >= 0) left--; return b }
        }
        val pushback = java.io.PushbackInputStream(body, boundary.size + 4)
        // skip preamble up to the first boundary line
        readLine(pushback)
        while (true) {
            val hdrs = HashMap<String, String>()
            while (true) { val h = readLine(pushback) ?: return; if (h.isEmpty()) break; hdrs[h.substringBefore(':').trim().lowercase()] = h.substringAfter(':').trim() }
            val disp = hdrs["content-disposition"] ?: return
            val name = Regex("filename=\"([^\"]*)\"").find(disp)?.groupValues?.get(1)?.substringAfterLast('/')?.substringAfterLast('\\')
            val sink: OutputStream = if (!name.isNullOrBlank()) {
                val t = io.github.zwsys.yunkit.fs.FileOps.unique(dir, io.github.zwsys.yunkit.fs.FileOps.validName(name)); log("上传 ${t.name}"); t.outputStream().buffered(1 shl 16)
            } else object : OutputStream() { override fun write(b: Int) {} }
            val delim = "\r\n".toByteArray() + boundary
            // KMP streaming match: bytes that can no longer start the delimiter are written straight through.
            val fail = IntArray(delim.size)
            run { var k = 0; for (i in 1 until delim.size) { while (k > 0 && delim[i] != delim[k]) k = fail[k - 1]; if (delim[i] == delim[k]) k++; fail[i] = k } }
            sink.use { o ->
                var j = 0
                while (true) {
                    val r = pushback.read(); if (r < 0) return
                    val b = r.toByte()
                    while (j > 0 && delim[j] != b) { val nj = fail[j - 1]; o.write(delim, 0, j - nj); j = nj }
                    if (delim[j] == b) { j++; if (j == delim.size) break } else o.write(r)
                }
            }
            val tail = readLine(pushback) ?: return
            if (tail.startsWith("--")) return
        }
    }

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
    private fun enc(s: String) = s.split('/').joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }

    private fun page(title: String, body: String) = """<!doctype html><html lang="zh"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
        <title>${esc(title)}</title><style>body{font-family:system-ui,sans-serif;margin:0;background:#f6f7f9;color:#1c1c1e}header{background:#3482ff;color:#fff;padding:14px 18px;font-size:18px}
        main{padding:12px 18px}a{color:#2569e6;text-decoration:none}table{width:100%;border-collapse:collapse;background:#fff;border-radius:12px;overflow:hidden}
        td{padding:10px;border-bottom:1px solid #eee;font-size:14px}td.s{color:#888;text-align:right;white-space:nowrap}form{margin:12px 0}</style></head>
        <body><header>云匣 · ${esc(title)}</header><main>$body</main></body></html>"""

    private fun listing(dir: File, raw: String): String {
        val rel = "/" + dir.path.removePrefix(root.canonicalPath).trimStart('/')
        val items = (dir.listFiles() ?: emptyArray()).filter { !it.name.startsWith(".") }.sortedWith(compareBy<File>({ !it.isDirectory }, { it.name.lowercase() }))
        val base = if (raw.endsWith("/")) raw else "$raw/"
        val rows = StringBuilder()
        if (rel != "/") rows.append("""<tr><td><a href="${enc(io.github.zwsys.yunkit.net.RemoteFs.parent(rel))}">⬆ 上一级</a></td><td></td></tr>""")
        items.forEach { f ->
            val href = base + URLEncoder.encode(f.name, "UTF-8").replace("+", "%20")
            rows.append(if (f.isDirectory) """<tr><td>📁 <a href="$href/">${esc(f.name)}</a></td><td class="s"></td></tr>"""
                else """<tr><td>📄 <a href="$href">${esc(f.name)}</a></td><td class="s">${io.github.zwsys.yunkit.fs.FileOps.size(f.length())} · <a href="$href?dl">下载</a></td></tr>""")
        }
        val write = if (!allowWrite) "" else """<form method="post" enctype="multipart/form-data"><input type="file" name="f" multiple> <button>上传到这里</button></form>
            <form method="post" action="?mkdir"><input name="name" placeholder="新文件夹名称"> <button>新建文件夹</button></form>"""
        return page(rel, "$write<table>$rows</table>")
    }

    private fun sendFile(out: OutputStream, f: File, range: String?, download: Boolean) {
        val len = f.length()
        var start = 0L; var end = len - 1; var partial = false
        if (range != null && range.startsWith("bytes=")) {
            val r = range.removePrefix("bytes=").substringBefore(',')
            val a = r.substringBefore('-').toLongOrNull(); val b = r.substringAfter('-').toLongOrNull()
            if (a != null) { start = a; end = b ?: (len - 1) } else if (b != null) { start = len - b }
            end = end.coerceAtMost(len - 1); partial = true
        }
        val mime = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(f.extension.lowercase()) ?: "application/octet-stream"
        val h = StringBuilder(if (partial) "HTTP/1.1 206 Partial Content\r\n" else "HTTP/1.1 200 OK\r\n")
        h.append("Content-Type: $mime\r\nAccept-Ranges: bytes\r\nContent-Length: ${end - start + 1}\r\nConnection: close\r\n")
        if (partial) h.append("Content-Range: bytes $start-$end/$len\r\n")
        if (download) h.append("Content-Disposition: attachment; filename*=UTF-8''${URLEncoder.encode(f.name, "UTF-8").replace("+", "%20")}\r\n")
        h.append("\r\n")
        out.write(h.toString().toByteArray())
        java.io.RandomAccessFile(f, "r").use { r ->
            r.seek(start); var left = end - start + 1; val buf = ByteArray(1 shl 16)
            while (left > 0) { val n = r.read(buf, 0, minOf(buf.size.toLong(), left).toInt()); if (n < 0) break; out.write(buf, 0, n); left -= n }
        }
        out.flush()
    }

    private fun html(out: OutputStream, code: Int, body: String) {
        val b = body.toByteArray()
        out.write("HTTP/1.1 $code OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${b.size}\r\nConnection: close\r\n\r\n".toByteArray()); out.write(b); out.flush()
    }

    private fun redirect(out: OutputStream, to: String, cookie: String?) {
        out.write(("HTTP/1.1 303 See Other\r\nLocation: $to\r\nContent-Length: 0\r\nConnection: close\r\n" + (cookie?.let { "Set-Cookie: $it\r\n" } ?: "") + "\r\n").toByteArray()); out.flush()
    }
}

/** FTP 服务：Apache FtpServer over [root]; anonymous read-only or a user/password with write access. */
class FtpServerHost(private val root: File, val port: Int, private val user: String, private val pass: String, private val anonymous: Boolean) {
    private var server: org.apache.ftpserver.FtpServer? = null

    fun start() {
        val f = org.apache.ftpserver.FtpServerFactory()
        val lf = org.apache.ftpserver.listener.ListenerFactory().apply { port = this@FtpServerHost.port }
        f.addListener("default", lf.createListener())
        val um = org.apache.ftpserver.usermanager.PropertiesUserManagerFactory().apply {
            passwordEncryptor = org.apache.ftpserver.usermanager.ClearTextPasswordEncryptor()
            file = null
        }.createUserManager()
        val write = listOf<org.apache.ftpserver.ftplet.Authority>(org.apache.ftpserver.usermanager.impl.WritePermission())
        if (anonymous) um.save(org.apache.ftpserver.usermanager.impl.BaseUser().apply { name = "anonymous"; homeDirectory = root.path; authorities = emptyList() })
        if (user.isNotBlank()) um.save(org.apache.ftpserver.usermanager.impl.BaseUser().apply { name = user; password = pass; homeDirectory = root.path; authorities = write })
        f.userManager = um
        f.connectionConfig = org.apache.ftpserver.ConnectionConfigFactory().apply { isAnonymousLoginEnabled = anonymous; maxLogins = 16 }.createConnectionConfig()
        server = f.createServer().also { it.start() }
    }

    fun stop() { try { server?.stop() } catch (_: Exception) {}; server = null }
}
