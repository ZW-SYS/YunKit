package io.github.zwsys.yunkit.net

import io.github.zwsys.yunkit.fs.Prefs
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody

/** One remote entry. [path] is absolute on the server ("/a/b.txt"). */
class RFile(val name: String, val path: String, val isDir: Boolean, val size: Long, val mtime: Long)

/** A saved connection (密码只存在云匣私有目录，不备份、不上传). */
data class Conn(
    val id: String, val type: String, val name: String, val host: String, val port: Int,
    val user: String, val pass: String, val path: String = "/", val tls: Boolean = false,
) {
    val title get() = name.ifBlank { "$user@$host" }
    fun json() = JSONObject().put("id", id).put("type", type).put("name", name).put("host", host).put("port", port)
        .put("user", user).put("pass", pass).put("path", path).put("tls", tls)

    companion object {
        val TYPES = listOf("sftp" to "SFTP（SSH）", "ftp" to "FTP / FTPS", "webdav" to "WebDAV", "smb" to "SMB（Windows 共享）")
        fun defPort(type: String, tls: Boolean) = when (type) { "sftp" -> 22; "ftp" -> 21; "smb" -> 445; else -> if (tls) 443 else 80 }
        fun from(o: JSONObject) = Conn(o.getString("id"), o.getString("type"), o.optString("name"), o.getString("host"), o.getInt("port"),
            o.optString("user"), o.optString("pass"), o.optString("path", "/"), o.optBoolean("tls"))

        var all: List<Conn>
            get() = try { JSONArray(Prefs.getString("remote.conns") ?: "[]").let { a -> (0 until a.length()).map { from(a.getJSONObject(it)) } } } catch (_: Exception) { emptyList() }
            set(v) = Prefs.putString("remote.conns", JSONArray().apply { v.forEach { put(it.json()) } }.toString())
    }
}

/** What every remote protocol offers to the browser screen. Calls block; run them off the main thread. */
interface RemoteFs : AutoCloseable {
    fun list(path: String): List<RFile>
    fun read(path: String): InputStream
    fun write(path: String, input: InputStream, size: Long)
    fun delete(f: RFile)
    fun mkdir(path: String)
    fun rename(from: String, to: String)

    fun download(f: RFile, dst: File, onBytes: (Long) -> Unit = {}) {
        read(f.path).use { i -> dst.outputStream().use { o -> copy(i, o, onBytes) } }
    }

    fun upload(src: File, path: String) = src.inputStream().use { write(path, it, src.length()) }

    companion object {
        fun open(c: Conn): RemoteFs = when (c.type) {
            "sftp" -> SftpFs(c)
            "ftp" -> FtpFs(c)
            "webdav" -> WebDavFs(c)
            "smb" -> SmbFs(c)
            else -> throw IOException("未知协议 ${c.type}")
        }

        fun copy(i: InputStream, o: OutputStream, onBytes: (Long) -> Unit) {
            val buf = ByteArray(1 shl 16); var t = 0L; var last = 0L
            while (true) {
                if (Thread.currentThread().isInterrupted) throw InterruptedException()
                val n = i.read(buf); if (n < 0) break
                o.write(buf, 0, n); t += n
                if (t - last > 256 * 1024) { onBytes(t); last = t }
            }
            onBytes(t)
        }

        fun join(dir: String, name: String) = (if (dir.endsWith("/")) dir else "$dir/") + name
        fun parent(p: String): String = p.trimEnd('/').substringBeforeLast('/', "").ifEmpty { "/" }
    }
}

// ---- SFTP (JSch, mwiede fork) -------------------------------------------------------------------

class SftpFs(c: Conn) : RemoteFs {
    private val session: com.jcraft.jsch.Session
    private val ch: com.jcraft.jsch.ChannelSftp

    init {
        val j = com.jcraft.jsch.JSch()
        session = j.getSession(c.user, c.host, c.port).apply {
            setPassword(c.pass)
            // First-use trust (like most mobile SFTP clients); the fingerprint is shown in the connection title.
            setConfig("StrictHostKeyChecking", "no")
            setConfig("PreferredAuthentications", "password,keyboard-interactive")
            connect(15000)
        }
        ch = (session.openChannel("sftp") as com.jcraft.jsch.ChannelSftp).apply { connect(15000) }
    }

    override fun list(path: String): List<RFile> {
        @Suppress("UNCHECKED_CAST")
        val v = ch.ls(path) as java.util.Vector<com.jcraft.jsch.ChannelSftp.LsEntry>
        return v.filter { it.filename != "." && it.filename != ".." }.map {
            RFile(it.filename, RemoteFs.join(path, it.filename), it.attrs.isDir, it.attrs.size, it.attrs.mTime * 1000L)
        }
    }
    override fun read(path: String): InputStream = ch.get(path)
    override fun write(path: String, input: InputStream, size: Long) = ch.put(input, path)
    override fun delete(f: RFile) { if (f.isDir) rmrf(f.path) else ch.rm(f.path) }
    private fun rmrf(p: String) { list(p).forEach { if (it.isDir) rmrf(it.path) else ch.rm(it.path) }; ch.rmdir(p) }
    override fun mkdir(path: String) = ch.mkdir(path)
    override fun rename(from: String, to: String) = ch.rename(from, to)
    override fun close() { try { ch.disconnect() } catch (_: Exception) {}; try { session.disconnect() } catch (_: Exception) {} }
}

// ---- FTP / FTPS (Apache Commons Net) ------------------------------------------------------------

class FtpFs(c: Conn) : RemoteFs {
    private val f: org.apache.commons.net.ftp.FTPClient = if (c.tls) org.apache.commons.net.ftp.FTPSClient(false) else org.apache.commons.net.ftp.FTPClient()

    init {
        f.controlEncoding = "UTF-8"
        f.connectTimeout = 15000
        f.connect(c.host, c.port)
        if (!org.apache.commons.net.ftp.FTPReply.isPositiveCompletion(f.replyCode)) { f.disconnect(); throw IOException("FTP 服务器拒绝连接：${f.replyString}") }
        if (!f.login(c.user.ifEmpty { "anonymous" }, c.pass.ifEmpty { "yunkit@" })) throw IOException("登录失败：${f.replyString.trim()}")
        (f as? org.apache.commons.net.ftp.FTPSClient)?.run { execPBSZ(0); execPROT("P") }
        f.enterLocalPassiveMode()
        f.setFileType(org.apache.commons.net.ftp.FTP.BINARY_FILE_TYPE)
        try { f.sendCommand("OPTS UTF8 ON") } catch (_: Exception) {}
    }

    private fun ok(b: Boolean, what: String) { if (!b) throw IOException("$what 失败：${f.replyString.trim()}") }

    override fun list(path: String): List<RFile> = f.listFiles(path).filter { it.name != "." && it.name != ".." }.map {
        RFile(it.name, RemoteFs.join(path, it.name), it.isDirectory, it.size, it.timestamp?.timeInMillis ?: 0L)
    }
    override fun read(path: String): InputStream {
        val s = f.retrieveFileStream(path) ?: throw IOException("下载失败：${f.replyString.trim()}")
        return object : java.io.FilterInputStream(s) { override fun close() { super.close(); f.completePendingCommand() } }
    }
    override fun write(path: String, input: InputStream, size: Long) = ok(f.storeFile(path, input), "上传")
    override fun delete(x: RFile) { if (x.isDir) { list(x.path).forEach { delete(it) }; ok(f.removeDirectory(x.path), "删除文件夹") } else ok(f.deleteFile(x.path), "删除") }
    override fun mkdir(path: String) = ok(f.makeDirectory(path), "新建文件夹")
    override fun rename(from: String, to: String) = ok(f.rename(from, to), "重命名")
    override fun close() { try { f.logout() } catch (_: Exception) {}; try { f.disconnect() } catch (_: Exception) {} }
}

// ---- WebDAV (OkHttp; PROPFIND / MKCOL / MOVE / PUT / DELETE) -------------------------------------

class WebDavFs(private val c: Conn) : RemoteFs {
    private val http = okhttp3.OkHttpClient.Builder()
        .connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS).readTimeout(60, java.util.concurrent.TimeUnit.SECONDS)
        .build()
    private val base = (if (c.tls) "https://" else "http://") + c.host + ":" + c.port
    private val auth = okhttp3.Credentials.basic(c.user, c.pass, Charsets.UTF_8)

    private fun url(path: String) = base + path.split('/').joinToString("/") { java.net.URLEncoder.encode(it, "UTF-8").replace("+", "%20") }
    private fun req(path: String) = okhttp3.Request.Builder().url(url(path)).header("Authorization", auth)
    private fun exec(r: okhttp3.Request): okhttp3.Response {
        val resp = http.newCall(r).execute()
        if (!resp.isSuccessful && resp.code != 207) { val m = "${resp.code} ${resp.message}"; resp.close(); throw IOException("WebDAV 请求失败：$m") }
        return resp
    }

    override fun list(path: String): List<RFile> {
        val dir = if (path.endsWith("/")) path else "$path/"
        val body = """<?xml version="1.0"?><d:propfind xmlns:d="DAV:"><d:prop><d:resourcetype/><d:getcontentlength/><d:getlastmodified/></d:prop></d:propfind>"""
        val xml = exec(req(dir).header("Depth", "1").method("PROPFIND", body.toRequestBody("application/xml; charset=utf-8".toMediaType())).build()).use { it.body!!.string() }
        val p = org.xmlpull.v1.XmlPullParserFactory.newInstance().apply { isNamespaceAware = true }.newPullParser()
        p.setInput(java.io.StringReader(xml))
        val out = ArrayList<RFile>()
        var href = ""; var isDir = false; var size = 0L; var mtime = 0L; var text = StringBuilder()
        while (p.next() != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
            when (p.eventType) {
                org.xmlpull.v1.XmlPullParser.START_TAG -> { text = StringBuilder(); when (p.name) { "response" -> { href = ""; isDir = false; size = 0; mtime = 0 }; "collection" -> isDir = true } }
                org.xmlpull.v1.XmlPullParser.TEXT -> text.append(p.text)
                org.xmlpull.v1.XmlPullParser.END_TAG -> when (p.name) {
                    "href" -> href = java.net.URLDecoder.decode(text.toString().trim(), "UTF-8").let { h -> if (h.startsWith("http")) java.net.URI(h).path else h }
                    "getcontentlength" -> size = text.toString().trim().toLongOrNull() ?: 0
                    "getlastmodified" -> mtime = try { java.text.SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", java.util.Locale.US).parse(text.toString().trim())?.time ?: 0 } catch (_: Exception) { 0 }
                    "response" -> {
                        val h = href.trimEnd('/')
                        if (h.isNotEmpty() && h != dir.trimEnd('/')) out += RFile(h.substringAfterLast('/'), h, isDir, size, mtime)
                    }
                }
            }
        }
        return out
    }
    override fun read(path: String): InputStream = exec(req(path).get().build()).body!!.byteStream()
    override fun write(path: String, input: InputStream, size: Long) {
        val b = object : okhttp3.RequestBody() {
            override fun contentType() = "application/octet-stream".toMediaType()
            override fun contentLength() = size
            override fun writeTo(sink: okio.BufferedSink) { input.copyTo(sink.outputStream(), 1 shl 16) }
        }
        exec(req(path).put(b).build()).close()
    }
    override fun delete(f: RFile) = exec(req(f.path).delete().build()).close()
    override fun mkdir(path: String) = exec(req(path).method("MKCOL", null).build()).close()
    override fun rename(from: String, to: String) = exec(req(from).method("MOVE", null).header("Destination", url(to)).header("Overwrite", "F").build()).close()
    override fun close() {}

}


// ---- SMB / CIFS (smbj) --------------------------------------------------------------------------

/** SMB2/3 share. [Conn.path] is /Share/sub/dir; the first segment is the share name. */
class SmbFs(c: Conn) : RemoteFs {
    private val client = com.hierynomus.smbj.SMBClient()
    private val conn = client.connect(c.host, if (c.port > 0) c.port else 445)
    private val session: com.hierynomus.smbj.session.Session
    private val shares = HashMap<String, com.hierynomus.smbj.share.DiskShare>()

    init {
        val dom = if (c.user.contains('\\')) c.user.substringBefore('\\') else if (c.user.contains('/')) c.user.substringBefore('/') else ""
        val user = c.user.substringAfterLast('\\').substringAfterLast('/')
        val ac = if (user.isBlank()) com.hierynomus.smbj.auth.AuthenticationContext.anonymous()
            else com.hierynomus.smbj.auth.AuthenticationContext(user, c.pass.toCharArray(), dom)
        session = conn.authenticate(ac)
    }

    private fun share(name: String): com.hierynomus.smbj.share.DiskShare = shares.getOrPut(name) { session.connectShare(name) as com.hierynomus.smbj.share.DiskShare }
    private fun split(path: String): Pair<String, String> {
        val p = path.trim('/')
        if (p.isEmpty()) return "" to ""
        val i = p.indexOf('/')
        return if (i < 0) p to "" else p.substring(0, i) to p.substring(i + 1).replace('/', '\\')
    }

    override fun list(path: String): List<RFile> {
        val (sh, rel) = split(path)
        if (sh.isEmpty()) throw IOException("请把共享名写进路径，如 /共享名 或 /共享名/子目录")
        val d = share(sh)
        return d.list(rel).filter { it.fileName != "." && it.fileName != ".." }.map {
            val dir = com.hierynomus.msfscc.FileAttributes.FILE_ATTRIBUTE_DIRECTORY.value
            val isDir = (it.fileAttributes and dir) != 0L
            RFile(it.fileName, RemoteFs.join(path, it.fileName), isDir, it.endOfFile, it.lastWriteTime?.toEpochMillis() ?: 0L)
        }
    }
    override fun read(path: String): InputStream {
        val (sh, rel) = split(path)
        val f = share(sh).openFile(rel, java.util.EnumSet.of(com.hierynomus.msdtyp.AccessMask.GENERIC_READ),
            null, com.hierynomus.mssmb2.SMB2ShareAccess.ALL, com.hierynomus.mssmb2.SMB2CreateDisposition.FILE_OPEN, null)
        val size = try { f.fileInformation.standardInformation.endOfFile } catch (_: Throwable) { -1L }
        // 1.4.0: several reads in flight (like OpenManager 3.8.42) — servers that only hand out 64 KB per request
        // were limited by one round-trip per block.
        if (size > 4L * 1024 * 1024) return PipelinedSmbStream(f, size)
        return object : java.io.FilterInputStream(f.inputStream) { override fun close() { super.close(); f.close() } }
    }

    /** Reads [size] bytes of [f] with up to 6 chunks (512 KB each) fetched in parallel, delivered in order. */
    private class PipelinedSmbStream(private val f: com.hierynomus.smbj.share.File, private val size: Long) : InputStream() {
        private val chunk = 512 * 1024
        private val pool = java.util.concurrent.Executors.newFixedThreadPool(6)
        private val pending = java.util.ArrayDeque<java.util.concurrent.Future<ByteArray>>()
        private var nextOffset = 0L
        private var cur: ByteArray? = null
        private var pos = 0
        init { repeat(6) { schedule() } }

        private fun schedule() {
            if (nextOffset >= size) return
            val off = nextOffset; val len = minOf(chunk.toLong(), size - off).toInt()
            nextOffset += len
            pending.add(pool.submit<ByteArray> {
                val b = ByteArray(len); var got = 0
                while (got < len) { val n = f.read(b, off + got, got, len - got); if (n <= 0) break; got += n }
                if (got < len) b.copyOf(got) else b
            })
        }

        private fun fill(): Boolean {
            while (cur == null || pos >= cur!!.size) {
                val fut = pending.pollFirst() ?: return false
                cur = try { fut.get() } catch (e: java.util.concurrent.ExecutionException) { throw IOException(e.cause?.message ?: "SMB 读取失败", e.cause) }
                pos = 0
                schedule()
            }
            return true
        }

        override fun read(): Int = if (!fill()) -1 else (cur!![pos++].toInt() and 0xff)
        override fun read(b: ByteArray, o: Int, l: Int): Int {
            if (l == 0) return 0
            if (!fill()) return -1
            val n = minOf(l, cur!!.size - pos)
            System.arraycopy(cur!!, pos, b, o, n); pos += n
            return n
        }
        override fun close() { pool.shutdownNow(); try { f.close() } catch (_: Throwable) {} }
    }
    override fun write(path: String, input: InputStream, size: Long) {
        val (sh, rel) = split(path)
        val f = share(sh).openFile(rel, java.util.EnumSet.of(com.hierynomus.msdtyp.AccessMask.GENERIC_WRITE),
            null, com.hierynomus.mssmb2.SMB2ShareAccess.ALL, com.hierynomus.mssmb2.SMB2CreateDisposition.FILE_OVERWRITE_IF, null)
        f.use { it.outputStream.use { o -> input.copyTo(o, 1 shl 16) } }
    }
    override fun delete(x: RFile) { val (sh, rel) = split(x.path); if (x.isDir) share(sh).rmdir(rel, true) else share(sh).rm(rel) }
    override fun mkdir(path: String) { val (sh, rel) = split(path); share(sh).mkdir(rel) }
    override fun rename(from: String, to: String) {
        val (sh, rel) = split(from); val (_, relTo) = split(to)
        val f = share(sh).openFile(rel, java.util.EnumSet.of(com.hierynomus.msdtyp.AccessMask.GENERIC_ALL),
            null, com.hierynomus.mssmb2.SMB2ShareAccess.ALL, com.hierynomus.mssmb2.SMB2CreateDisposition.FILE_OPEN, null)
        f.use { it.rename(relTo, true) }
    }
    override fun close() { shares.values.forEach { try { it.close() } catch (_: Exception) {} }; try { session.close() } catch (_: Exception) {}; try { conn.close() } catch (_: Exception) {}; try { client.close() } catch (_: Exception) {} }
}
