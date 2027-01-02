package io.github.zwsys.yunkit.apps

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import io.github.zwsys.yunkit.YunKitApp
import io.github.zwsys.yunkit.fs.FileOps
import io.github.zwsys.yunkit.ui.Ui
import java.io.File
import java.io.IOException
import java.util.zip.ZipFile

/**
 * 安装 APK / APKS / XAPK / APKM / 拆分 APK 文件夹（1.5.0，来自 SAI / App Manager）。
 * 用系统的 PackageInstaller 会话一次把 base 和所有 split 写进去，系统弹出确认框。
 * XAPK 里的 OBB 数据包会复制到 Android/obb/<包名>/（装了安装权限的应用可以写这个目录）。
 */
object Installer {
    const val ACTION = "io.github.zwsys.yunkit.INSTALL_STATUS"

    class Bundle(val apks: List<File>, val obbs: List<Pair<File, String>>, val pkg: String?, val tmp: File?)

    /** Unpacks [f] (apk / apks / xapk / apkm / folder) into a list of APK files. */
    fun unpack(f: File, progress: (String) -> Unit = {}): Bundle {
        if (f.isDirectory) return Bundle(f.listFiles { x -> x.name.endsWith(".apk", true) }?.sortedBy { it.name }.orEmpty().ifEmpty { throw IOException("文件夹里没有 APK") }, emptyList(), null, null)
        if (f.name.endsWith(".apk", true)) return Bundle(listOf(f), emptyList(), null, null)
        val tmp = File(FileOps.cacheDir("install"), System.nanoTime().toString()).apply { mkdirs() }
        val apks = ArrayList<File>(); val obbs = ArrayList<Pair<File, String>>()
        var pkg: String? = null
        try {
            ZipFile(f).use { z ->
                z.getEntry("info.json")?.let { e -> // apkm
                    val j = org.json.JSONObject(z.getInputStream(e).bufferedReader().readText())
                    pkg = j.optString("pname").ifEmpty { null }
                }
                z.getEntry("manifest.json")?.let { e -> // xapk
                    val j = org.json.JSONObject(z.getInputStream(e).bufferedReader().readText())
                    pkg = j.optString("package_name").ifEmpty { pkg }
                }
                for (e in z.entries()) {
                    if (e.isDirectory) continue
                    val n = e.name
                    if (n.contains("..")) continue
                    if (n.endsWith(".apk", true) && !n.contains('/')) {
                        progress(n)
                        val t = File(tmp, n.substringAfterLast('/'))
                        z.getInputStream(e).use { i -> t.outputStream().use { o -> i.copyTo(o, 1 shl 16) } }
                        apks += t
                    } else if (n.endsWith(".obb", true)) {
                        progress(n)
                        val t = File(tmp, n.substringAfterLast('/'))
                        z.getInputStream(e).use { i -> t.outputStream().use { o -> i.copyTo(o, 1 shl 16) } }
                        obbs += t to n.substringAfterLast('/')
                    }
                }
            }
        } catch (e: java.util.zip.ZipException) { tmp.deleteRecursively(); throw IOException("打不开这个安装包（新版 APKM 是加密的，云匣无法安装）：${e.message}") }
        if (apks.isEmpty()) { tmp.deleteRecursively(); throw IOException("包里没有找到 APK") }
        // base.apk first
        apks.sortBy { if (it.name.equals("base.apk", true) || !it.name.contains("split", true) && !it.name.contains("config.", true)) 0 else 1 }
        return Bundle(apks, obbs, pkg, tmp)
    }

    fun canInstall(ctx: Context = YunKitApp.app) = Build.VERSION.SDK_INT < 26 || ctx.packageManager.canRequestPackageInstalls()

    /** Writes all APKs of [b] into one session and commits it; the result arrives in [Receiver]. */
    fun install(b: Bundle, progress: (String) -> Unit = {}) {
        val ctx = YunKitApp.app
        val pi = ctx.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        if (Build.VERSION.SDK_INT >= 31) params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        val total = b.apks.sumOf { it.length() }
        params.setSize(total)
        val id = pi.createSession(params)
        pi.openSession(id).use { s ->
            b.apks.forEachIndexed { i, f ->
                progress("写入 ${f.name}（${i + 1}/${b.apks.size}）")
                f.inputStream().use { inp -> s.openWrite("${i}_" + f.name, 0, f.length()).use { out -> inp.copyTo(out, 1 shl 16); s.fsync(out) } }
            }
            // OBB: copy before committing so the game finds them on first start
            if (b.obbs.isNotEmpty()) {
                val pkg = b.pkg ?: packageOf(b.apks.first())
                if (pkg != null) {
                    val dir = File(android.os.Environment.getExternalStorageDirectory(), "Android/obb/$pkg")
                    try {
                        dir.mkdirs()
                        b.obbs.forEach { (f, n) -> progress("复制数据包 $n"); f.copyTo(File(dir, n), true) }
                    } catch (e: Exception) { Ui.message("数据包没复制成功", "请手动把 OBB 文件放到 ${dir.path}\n\n${e.message}") }
                }
            }
            val intent = Intent(ctx, Receiver::class.java).setAction(ACTION)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            s.commit(PendingIntent.getBroadcast(ctx, id, intent, flags).intentSender)
        }
    }

    fun packageOf(apk: File): String? = try { @Suppress("DEPRECATION") YunKitApp.app.packageManager.getPackageArchiveInfo(apk.path, 0)?.packageName } catch (_: Exception) { null }

    class Receiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
            when (status) {
                PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                    @Suppress("DEPRECATION")
                    val confirm = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java) else intent.getParcelableExtra(Intent.EXTRA_INTENT)
                    confirm?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    try { (io.github.zwsys.yunkit.MainActivity.activity() ?: context).startActivity(confirm) } catch (e: Exception) { Ui.toast("无法打开安装确认：${e.message}") }
                }
                PackageInstaller.STATUS_SUCCESS -> Ui.message("安装成功", intent.getStringExtra(PackageInstaller.EXTRA_PACKAGE_NAME) ?: "")
                else -> {
                    val msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: ""
                    val why = when (status) {
                        PackageInstaller.STATUS_FAILURE_ABORTED -> "已取消"
                        PackageInstaller.STATUS_FAILURE_BLOCKED -> "被系统拦截了"
                        PackageInstaller.STATUS_FAILURE_CONFLICT -> "和已安装的版本冲突（签名不同，或者版本更低）。先卸载旧版再装"
                        PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> "和这台手机不兼容（系统版本或 CPU 架构不符）"
                        PackageInstaller.STATUS_FAILURE_INVALID -> "安装包无效（没签名、拆分包不全，或文件损坏）"
                        PackageInstaller.STATUS_FAILURE_STORAGE -> "存储空间不够"
                        else -> "安装失败"
                    }
                    if (status != PackageInstaller.STATUS_FAILURE_ABORTED) Ui.message("安装失败", "$why\n\n$msg")
                }
            }
        }
    }

    /** UI entry: unpack, then install, with permission check and cleanup. */
    fun start(f: File) {
        if (!canInstall()) {
            Ui.confirm("需要安装权限", "请允许云匣安装应用，然后再试一次。", "去设置") {
                io.github.zwsys.yunkit.MainActivity.activity()?.startActivity(Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, android.net.Uri.parse("package:" + YunKitApp.app.packageName)))
            }
            return
        }
        Ui.task("正在准备安装…") {
            val b = io.github.zwsys.yunkit.ui.io { unpack(f) { Ui.progress(it) } }
            try { io.github.zwsys.yunkit.ui.io { install(b) { Ui.progress(it) } } }
            finally { b.tmp?.let { t -> Thread { Thread.sleep(120_000); t.deleteRecursively() }.start() } }
        }
    }
}
