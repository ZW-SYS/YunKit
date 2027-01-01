package io.github.zwsys.yunkit.priv

import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.zwsys.yunkit.YunKitApp
import io.github.zwsys.yunkit.fs.Node
import rikka.shizuku.Shizuku
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Elevated (Shizuku or root) shell for looking at folders the app itself cannot read (/data, /data/data …)
 * on the user's own device. Nothing here runs until the user explicitly authorises it: Shizuku permission is
 * only requested from 工具 → Shizuku / Root 授权 or from the "提权查看" button on a folder that failed to open,
 * and `su` is never executed before the user picks Root there.
 */
object Elevated {
    enum class Mode(val label: String) { None("未授权"), Shizuku("Shizuku"), Root("Root") }

    private const val SHIZUKU_PKG = "moe.shizuku.privileged.api"
    private const val REQ = 4207
    private val prefs get() = YunKitApp.app.getSharedPreferences("elevated", Context.MODE_PRIVATE)

    /** The backend the user authorised in this session (Shizuku is remembered, root is not). */
    var mode by mutableStateOf(Mode.None)
        private set
    val ready get() = mode != Mode.None

    private var pending: ((Boolean) -> Unit)? = null
    private val listener = Shizuku.OnRequestPermissionResultListener { code, result ->
        if (code != REQ) return@OnRequestPermissionResultListener
        val ok = result == PackageManager.PERMISSION_GRANTED
        if (ok) { mode = Mode.Shizuku; prefs.edit().putBoolean("shizuku", true).apply() }
        pending?.invoke(ok); pending = null
    }
    private var listening = false

    /** Restore an earlier Shizuku authorisation without prompting (only if Shizuku still reports it granted). */
    fun restore() {
        if (mode == Mode.None && prefs.getBoolean("shizuku", false) && shizukuGranted()) mode = Mode.Shizuku
    }

    fun shizukuInstalled(): Boolean = try {
        YunKitApp.app.packageManager.getPackageInfo(SHIZUKU_PKG, 0); true
    } catch (_: Throwable) { false }

    fun shizukuRunning(): Boolean = try { Shizuku.pingBinder() } catch (_: Throwable) { false }

    fun shizukuGranted(): Boolean = try {
        shizukuRunning() && !Shizuku.isPreV11() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    } catch (_: Throwable) { false }

    fun shizukuUid(): Int = try { Shizuku.getUid() } catch (_: Throwable) { -1 }

    /** Asks Shizuku for permission (shows Shizuku's own dialog). [done] gets true when granted. */
    fun requestShizuku(done: (Boolean) -> Unit) {
        if (!shizukuRunning()) { done(false); return }
        if (shizukuGranted()) { mode = Mode.Shizuku; prefs.edit().putBoolean("shizuku", true).apply(); done(true); return }
        if (Shizuku.isPreV11()) { done(false); return }
        if (!listening) { Shizuku.addRequestPermissionResultListener(listener); listening = true }
        pending = done
        Shizuku.requestPermission(REQ)
    }

    private val suPaths = listOf("/system/bin/su", "/system/xbin/su", "/sbin/su", "/su/bin/su", "/system_ext/bin/su",
        "/debug_ramdisk/su", "/data/adb/ksu/bin/su", "/data/adb/ap/bin/su", "/vendor/bin/su")

    /** Whether an `su` binary seems present. Only checks files — never executes su. */
    fun rootLikely(): Boolean = suPaths.any { try { File(it).exists() } catch (_: Throwable) { false } } ||
        (System.getenv("PATH") ?: "").split(':').any { try { File(it, "su").exists() } catch (_: Throwable) { false } }

    /** Runs `su -c id` (the root manager shows its prompt). Blocking — call off the main thread. */
    fun requestRoot(): Boolean {
        val ok = try {
            val p = ProcessBuilder("su", "-c", "id").redirectErrorStream(true).start()
            val out = p.inputStream.bufferedReader().readText()
            p.waitFor(60, TimeUnit.SECONDS) && p.exitValue() == 0 && out.contains("uid=0")
        } catch (_: Throwable) { false }
        if (ok) mode = Mode.Root
        return ok
    }

    fun revoke() { mode = Mode.None; prefs.edit().putBoolean("shizuku", false).apply() }

    // ---- shell ------------------------------------------------------------------------------------

    class Result(val code: Int, val out: ByteArray, val err: String) {
        val text get() = String(out)
    }

    private fun start(cmd: String): Process = when (mode) {
        Mode.Shizuku -> {
            // Shizuku 13 keeps newProcess private (UserService is the "full" API); the remote process is a
            // plain java.lang.Process and is exactly what a file-listing shell needs.
            val m = Shizuku::class.java.getDeclaredMethod("newProcess", Array<String>::class.java, Array<String>::class.java, String::class.java)
            m.isAccessible = true
            m.invoke(null, arrayOf("sh", "-c", cmd), null, null) as Process
        }
        Mode.Root -> ProcessBuilder("su", "-c", cmd).start()
        Mode.None -> throw IOException("未授权 Shizuku / Root")
    }

    /** An interactive elevated `sh` (terminal). */
    fun interactive(): Process = when (mode) {
        Mode.Shizuku -> start("sh")
        Mode.Root -> ProcessBuilder("su").redirectErrorStream(true).start()
        Mode.None -> throw IOException("未授权 Shizuku / Root")
    }

    /** Runs [cmd] in the elevated shell; stdout either collected or streamed to [sink]. Blocking. */
    fun exec(cmd: String, sink: java.io.OutputStream? = null, timeoutSec: Long = 120): Result {
        val p = start(cmd)
        try { p.outputStream.close() } catch (_: Throwable) {}
        val errBuf = java.io.ByteArrayOutputStream()
        val errT = Thread { try { p.errorStream.copyTo(errBuf) } catch (_: Throwable) {} }.apply { start() }
        val out = java.io.ByteArrayOutputStream()
        p.inputStream.use { it.copyTo(sink ?: out, 1 shl 16) }
        // Shizuku's remote process does not support Process.waitFor(timeout, unit): the JDK default polls
        // exitValue(), and the remote side throws "process hasn't exited" as a non-IllegalThreadState error
        // until the process really ends. Use the plain blocking waitFor() on a watchdog thread instead.
        val code = waitExit(p, timeoutSec)
        errT.join(2000)
        return Result(code, out.toByteArray(), errBuf.toString().trim())
    }

    private fun waitExit(p: Process, timeoutSec: Long): Int {
        var code: Int? = null
        var err: Throwable? = null
        val t = Thread { try { code = p.waitFor() } catch (e: Throwable) { err = e } }.apply { isDaemon = true; start() }
        t.join(timeoutSec * 1000)
        if (t.isAlive) { try { p.destroy() } catch (_: Throwable) {}; throw IOException("提权命令超时") }
        code?.let { return it }
        // waitFor itself failed: poll exitValue a few times, tolerating "not exited yet" from the remote side.
        repeat(50) {
            try { return p.exitValue() } catch (_: Throwable) { Thread.sleep(40) }
        }
        throw IOException("提权命令未正常结束：" + (err?.message ?: "未知"))
    }

    fun q(s: String) = "'" + s.replace("'", "'\\''") + "'"

    /** Lists [dir] through the elevated shell. Node.file carries the real path (not readable directly). */
    fun list(dir: String, showHidden: Boolean): List<Node> {
        val base = dir.trimEnd('/').ifEmpty { "/" }
        val prefix = if (base == "/") "/" else "$base/"
        // stat -L follows symlinks so linked folders open as folders; broken links simply drop out.
        val r = exec("find ${q(base)} -mindepth 1 -maxdepth 1 -exec stat -L -c '%F|%s|%Y|%n' {} + 2>/dev/null")
        var nodes = r.text.lineSequence().filter { it.isNotBlank() }.mapNotNull { line ->
            val parts = line.split('|', limit = 4)
            if (parts.size < 4) return@mapNotNull null
            val path = parts[3]
            val name = path.removePrefix(prefix).ifEmpty { return@mapNotNull null }
            if (name.contains('/')) return@mapNotNull null
            val isDir = parts[0].startsWith("directory")
            Node(name, isDir, if (isDir) 0 else parts[1].toLongOrNull() ?: 0, (parts[2].toLongOrNull() ?: 0) * 1000, File(path), null, -1)
        }.toList()
        if (nodes.isEmpty()) {
            // Fallback for shells without find/stat: names only, '/' marks folders.
            val r2 = exec("ls -1Ap ${q(base)}")
            if (r2.code != 0 && r2.text.isBlank()) {
                if (r2.err.contains("Permission denied", true) && mode == Mode.Shizuku && shizukuUid() != 0)
                    throw IOException("Shizuku 当前以 adb 身份运行（uid ${shizukuUid()}），安卓系统本身不允许这个身份读取 $base。\n" +
                        "要看这里需要 Root，或让 Shizuku 以 root 方式启动。\n" +
                        "adb 身份能打开的：Android/data、Android/obb、/data/local/tmp、/system、/vendor 等。")
                throw IOException("提权列目录失败：" + r2.err.ifEmpty { "退出码 ${r2.code}" })
            }
            nodes = r2.text.lineSequence().filter { it.isNotBlank() }.map { n ->
                val d = n.endsWith("/"); val name = n.trimEnd('/')
                Node(name, d, 0, 0, File(prefix + name), null, -1)
            }.toList()
        }
        return nodes.filter { showHidden || !it.name.startsWith(".") }
    }

    /** Streams one file out through the elevated shell into a private cache copy. */
    fun readToCache(path: String): File {
        val dir = File(YunKitApp.app.cacheDir, "elevated/" + path.hashCode().toUInt().toString(16)).apply { mkdirs() }
        val out = File(dir, File(path).name)
        out.outputStream().use { o ->
            val r = exec("cat ${q(path)}", sink = o, timeoutSec = 600)
            if (r.code != 0) throw IOException("读取失败：" + r.err.ifEmpty { "退出码 ${r.code}" })
        }
        return out
    }

    /** Copies files/folders (recursively) from restricted paths into a normal folder. */
    fun copyOut(paths: List<String>, dstDir: File, onFile: (String) -> Unit) {
        dstDir.mkdirs()
        for (p in paths) {
            onFile(File(p).name)
            val r = exec("cp -R ${q(p)} ${q(dstDir.path)}/", timeoutSec = 3600)
            if (r.code != 0) {
                // Shizuku runs as the shell user, which can write shared storage; root may hit FUSE ownership quirks.
                if (File(p).name.isNotEmpty() && !File(dstDir, File(p).name).exists()) throw IOException("复制失败：${File(p).name}\n" + r.err)
            }
        }
    }

    // ---- 提权写入 (受限目录里的删除 / 重命名 / 新建 / 写回 / 复制进去) ------------------------------------

    private fun run(cmd: String, what: String, timeout: Long = 600) {
        val r = exec(cmd, timeoutSec = timeout)
        if (r.code != 0) throw IOException("$what 失败：" + r.err.ifEmpty { "退出码 ${r.code}" } +
            if (r.err.contains("Read-only file system", true)) "\n（这个分区是只读挂载的，如 /system，需要 Root 并重新挂载为可写）" else "")
    }

    fun rm(paths: List<String>) = paths.forEach { run("rm -rf ${q(it)}", "删除 ${File(it).name}") }
    fun mv(from: String, to: String) = run("mv ${q(from)} ${q(to)}", "重命名")
    fun mkdir(path: String) = run("mkdir -p ${q(path)}", "新建文件夹")
    fun touch(path: String) = run("touch ${q(path)}", "新建文件")

    /** Copies normal (app-readable) files into a restricted folder. Staged on shared storage so the shell user can read them. */
    fun copyIn(srcs: List<File>, dstDir: String, onFile: (String) -> Unit) {
        for (f in srcs) {
            onFile(f.name)
            val src = stageReadable(f)
            try { run("cp -R ${q(src.path)} ${q(dstDir.trimEnd('/') + "/" + f.name)}", "复制 ${f.name}", 3600) }
            finally { if (src != f) src.deleteRecursively() }
        }
    }

    /** Writes an edited private copy back over [target] (keeps the target's owner / mode where possible). */
    fun writeBack(local: File, target: String) {
        val src = stageReadable(local)
        try { run("cat ${q(src.path)} > ${q(target)}", "写回 ${File(target).name}") } finally { if (src != local) src.delete() }
    }

    /** The shell user (Shizuku adb) cannot read YunKit's private dir; put a copy on shared storage first. */
    private fun stageReadable(f: File): File {
        if (!f.path.startsWith(YunKitApp.app.filesDir.parent ?: "/data/")) return f
        val dir = File(android.os.Environment.getExternalStorageDirectory(), ".YunKitTmp").apply { mkdirs() }
        val t = File(dir, System.nanoTime().toString() + "-" + f.name)
        if (f.isDirectory) f.copyRecursively(t, true) else f.copyTo(t, true)
        return t
    }

    fun statusText(): String = buildString {
        appendLine("当前：${mode.label}")
        appendLine("Shizuku：" + when {
            !shizukuInstalled() && !shizukuRunning() -> "未安装"
            !shizukuRunning() -> "已安装，未运行（请先在 Shizuku 应用中启动服务）"
            shizukuGranted() -> "运行中，已授权（uid ${shizukuUid()}${if (shizukuUid() == 0) "，root 模式" else "，adb/shell 模式"}）"
            else -> "运行中，未授权"
        })
        append("Root：" + if (rootLikely()) "检测到 su（点「使用 Root」时才会请求）" else "未检测到 su")
    }
}
