package io.github.zwsys.yunkit.net

import io.github.zwsys.yunkit.YunKitApp
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException

/**
 * 网盘（1.5.0，来自 Round Sync）：云匣内置了 rclone（MIT 许可，rclone.org），支持 OneDrive、Google Drive、Dropbox、
 * pCloud、Box、MEGA、PikPak、Yandex、Koofr、各家 S3 兼容对象存储（阿里云 OSS、腾讯云 COS、七牛、Cloudflare R2…）、
 * Backblaze B2、WebDAV（坚果云、Nextcloud、群晖）、SFTP、FTP、SMB 等 70 多种存储。
 *
 * 浏览：`rclone serve webdav <远程>:` 在 127.0.0.1 上开一个临时 WebDAV，再用云匣已有的 WebDAV 浏览器打开（复制、上传、下载全都能用）。
 * 添加：用 rclone 的非交互配置协议（`config create … --non-interactive --all`），一问一答；需要网页登录的（OneDrive、Google Drive…）
 * rclone 会在 127.0.0.1:53682 上等浏览器回调，云匣帮你打开登录页。
 */
object Rclone {
    val bin: File get() = File(YunKitApp.app.applicationInfo.nativeLibraryDir, "librclone.so")
    val available get() = bin.exists()
    private val home get() = File(YunKitApp.app.filesDir, "rclone").apply { mkdirs() }
    val conf get() = File(home, "rclone.conf")

    /** DNS servers of the active network (Go has no resolv.conf on Android). */
    private fun dns(): String = try {
        val cm = YunKitApp.app.getSystemService(android.net.ConnectivityManager::class.java)
        cm.getLinkProperties(cm.activeNetwork)?.dnsServers?.joinToString(",") { it.hostAddress ?: "" } ?: ""
    } catch (_: Throwable) { "" }

    fun process(vararg args: String): ProcessBuilder {
        if (!available) throw IOException("这台手机的 CPU 架构没有内置 rclone（只支持 ARM 64 / 32 位）")
        val pb = ProcessBuilder(listOf(bin.path) + args.toList() + listOf("--config", conf.path))
        pb.environment().apply {
            put("HOME", home.path); put("TMPDIR", YunKitApp.app.cacheDir.path); put("YUNKIT_DNS", dns())
            put("RCLONE_CACHE_DIR", File(YunKitApp.app.cacheDir, "rclone").path)
            put("SSL_CERT_DIR", "/system/etc/security/cacerts")
        }
        pb.directory(home)
        return pb
    }

    class Out(val code: Int, val out: String, val err: String)

    /** Runs rclone to completion. */
    fun run(vararg args: String, timeoutSec: Long = 600): Out {
        val p = process(*args).start()
        val err = StringBuilder()
        val t = Thread { try { p.errorStream.bufferedReader().forEachLine { err.appendLine(it) } } catch (_: Throwable) {} }.apply { start() }
        val out = p.inputStream.bufferedReader().readText()
        if (!p.waitFor(timeoutSec, java.util.concurrent.TimeUnit.SECONDS)) { p.destroy(); throw IOException("rclone 超时") }
        t.join(2000)
        return Out(p.exitValue(), out, err.toString())
    }

    fun version(): String = try { run("version").out.lineSequence().firstOrNull() ?: "" } catch (e: Throwable) { e.message ?: "" }

    class Remote(val name: String, val type: String)

    fun remotes(): List<Remote> {
        if (!conf.exists()) return emptyList()
        val r = run("config", "dump")
        if (r.code != 0) throw IOException(r.err.trim())
        val o = JSONObject(r.out.ifBlank { "{}" })
        return o.keys().asSequence().map { Remote(it, o.getJSONObject(it).optString("type")) }.sortedBy { it.name.lowercase() }.toList()
    }

    fun delete(name: String) = run("config", "delete", name)

    /** The storage types most people want, in the order shown. (type, 显示名, 说明) */
    val TYPES = listOf(
        Triple("onedrive", "OneDrive", "微软账号网页登录"),
        Triple("drive", "Google Drive", "谷歌账号网页登录（国内需要能访问谷歌）"),
        Triple("dropbox", "Dropbox", "网页登录"),
        Triple("webdav", "WebDAV", "坚果云、Nextcloud、群晖、Alist 等"),
        Triple("s3", "S3 对象存储", "阿里云 OSS、腾讯云 COS、七牛、R2、MinIO、AWS…"),
        Triple("pikpak", "PikPak", "账号密码"),
        Triple("mega", "MEGA", "账号密码"),
        Triple("pcloud", "pCloud", "网页登录"),
        Triple("box", "Box", "网页登录"),
        Triple("yandex", "Yandex Disk", "网页登录"),
        Triple("koofr", "Koofr", "账号 + 应用密码"),
        Triple("b2", "Backblaze B2", "Key ID + Application Key"),
        Triple("sftp", "SFTP", "SSH 服务器"),
        Triple("smb", "SMB", "Windows 共享 / NAS"),
        Triple("ftp", "FTP", ""),
        Triple("seafile", "Seafile", ""),
        Triple("protondrive", "Proton Drive", "账号密码"),
        Triple("jottacloud", "Jottacloud", ""),
        Triple("opendrive", "OpenDrive", ""),
        Triple("http", "HTTP 目录", "只读，网页目录列表"),
        Triple("crypt", "加密盘（crypt）", "把另一个网盘里的一个文件夹加密使用"),
        Triple("union", "合并盘（union）", "把几个网盘合成一个"),
    )

    /** One question of rclone's non-interactive config protocol. */
    class Question(val state: String, val name: String, val help: String, val default: String, val required: Boolean, val password: Boolean,
                   val examples: List<Pair<String, String>>, val exclusive: Boolean, val type: String, val error: String)

    private fun parseQ(out: String): Question? {
        val js = out.trim().let { s -> val a = s.indexOf('{'); val b = s.lastIndexOf('}'); if (a < 0 || b < a) return null; s.substring(a, b + 1) }
        val o = JSONObject(js)
        val state = o.optString("State")
        if (state.isEmpty()) { val e = o.optString("Error"); if (e.isNotEmpty()) throw IOException(e); return null }
        val op = o.optJSONObject("Option") ?: return null
        val ex = op.optJSONArray("Examples") ?: JSONArray()
        return Question(state, op.optString("Name"), op.optString("Help"), op.opt("DefaultStr")?.toString() ?: op.opt("Default")?.toString()?.takeIf { it != "null" } ?: "",
            op.optBoolean("Required"), op.optBoolean("IsPassword"),
            (0 until ex.length()).map { ex.getJSONObject(it) }.map { it.optString("Value") to it.optString("Help") }, op.optBoolean("Exclusive"),
            op.optString("Type"), o.optString("Error"))
    }

    /** Starts configuring a new remote; returns the first question (or null when done). */
    fun createStart(name: String, type: String): Question? {
        val r = run("config", "create", name, type, "--non-interactive", "--all", timeoutSec = 120)
        if (r.code != 0 && r.out.isBlank()) throw IOException(r.err.trim().ifEmpty { "rclone 出错" })
        return parseQ(r.out)
    }

    /**
     * Answers a question. OAuth steps block while rclone waits for the browser: [onUrl] gets the login page to open.
     */
    fun answer(name: String, q: Question, result: String, onUrl: (String) -> Unit): Question? {
        // Password answers must already be obscured (rclone stores them as given).
        val value = if (q.password && result.isNotEmpty()) obscure(result) else result
        val p = process("config", "update", name, "--continue", "--state", q.state, "--result", value, "--non-interactive", "--all").start()
        val err = StringBuilder()
        val t = Thread {
            try {
                p.errorStream.bufferedReader().forEachLine { l ->
                    err.appendLine(l)
                    Regex("(http://127\\.0\\.0\\.1:53682/auth\\S*)").find(l)?.let { onUrl(it.groupValues[1]) }
                }
            } catch (_: Throwable) {}
        }.apply { start() }
        val out = p.inputStream.bufferedReader().readText()
        p.waitFor(); t.join(2000)
        if (p.exitValue() != 0 && out.isBlank()) throw IOException(err.toString().trim().lines().lastOrNull { it.isNotBlank() } ?: "rclone 出错")
        return parseQ(out)
    }

    // ---- serve webdav for browsing ----------------------------------------------------------------

    private var served: Process? = null
    private var servedName: String? = null
    var servedPort = 0; private set
    var servedUser = ""; private set
    var servedPass = ""; private set

    /** Starts (or reuses) `rclone serve webdav name:` on a free localhost port; returns a Conn for the WebDAV browser. */
    fun serve(name: String): Conn {
        if (servedName != name || served?.isAlive != true) {
            stopServe()
            val port = java.net.ServerSocket(0).use { it.localPort }
            val user = "yk"; val pass = java.util.UUID.randomUUID().toString().take(16)
            val p = process("serve", "webdav", "$name:", "--addr", "127.0.0.1:$port", "--user", user, "--pass", pass, "--vfs-cache-mode", "writes", "--dir-cache-time", "30s").redirectErrorStream(true).start()
            Thread { try { p.inputStream.bufferedReader().forEachLine { } } catch (_: Throwable) {} }.start()
            // wait until it listens
            val until = System.currentTimeMillis() + 15000
            while (System.currentTimeMillis() < until) {
                if (!p.isAlive) throw IOException("rclone 启动失败（网盘配置可能已失效，试试删掉重新添加）")
                try { java.net.Socket("127.0.0.1", port).close(); break } catch (_: Exception) { Thread.sleep(200) }
            }
            served = p; servedName = name; servedPort = port; servedUser = user; servedPass = pass
        }
        return Conn("rclone-$name", "webdav", name, "127.0.0.1", servedPort, servedUser, servedPass, "/", false)
    }

    fun stopServe() { try { served?.destroy() } catch (_: Throwable) {}; served = null; servedName = null }

    /** rclone obscure (for remotes written from YunKit's own saved connections). */
    fun obscure(s: String): String = run("obscure", s).out.trim()

    /** A remote spec for one of YunKit's saved connections (SFTP / FTP / WebDAV / SMB), using rclone's on-the-fly `:type,k=v:` syntax. */
    fun specFor(c: Conn): String {
        fun q(v: String) = "\"" + v.replace("\"", "\"\"") + "\""
        val pass = if (c.pass.isNotEmpty()) ",pass=" + q(obscure(c.pass)) else ""
        val path = c.path.trimStart('/')
        return when (c.type) {
            "sftp" -> ":sftp,host=${q(c.host)},port=${c.port},user=${q(c.user)}$pass:$path"
            "ftp" -> ":ftp,host=${q(c.host)},port=${c.port},user=${q(c.user)}$pass${if (c.tls) ",explicit_tls=true" else ""}:$path"
            "webdav" -> ":webdav,url=${q((if (c.tls) "https://" else "http://") + c.host + ":" + c.port + "/")},user=${q(c.user)}$pass:$path"
            "smb" -> ":smb,host=${q(c.host)},port=${c.port},user=${q(c.user)}$pass:$path"
            else -> throw IOException("不支持 ${c.type}")
        }
    }
}
