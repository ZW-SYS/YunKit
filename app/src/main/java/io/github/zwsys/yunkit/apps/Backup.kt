package io.github.zwsys.yunkit.apps

import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import io.github.zwsys.yunkit.YunKitApp
import io.github.zwsys.yunkit.priv.Elevated
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException

/**
 * 应用备份与恢复（1.5.0，来自 Amaze / App Manager）。三档，界面上会写清楚每档备份了什么：
 *
 * 无 Root：只备份「安装包」——base.apk + 所有拆分 APK + 能读到的 OBB 数据包 + 已授予的权限列表。
 *          恢复 = 重新安装同一个版本。**不含**登录状态、聊天记录、设置、存档（这些在 /data/data 里，普通应用读不到）。
 * Shizuku：在上面基础上再备份「外部数据」Android/data/<包名>（很多应用把下载的资源、缓存的图片放这里；少数游戏存档也在这）。
 * Root：   再加「内部数据」/data/data/<包名> 和 /data/user_de/0/<包名>——账号登录、聊天记录、设置、游戏存档都在这里，
 *          恢复后基本等于原样搬回来（有的应用绑定设备或做了安全校验，换机后仍可能要重新登录）。
 *
 * 备份放在 内部存储/YunKit/backup/<应用名>_<包名>/<版本>_<时间>/：apks/、obb/、data.tar.gz、ext.tar、meta.json
 */
object Backup {
    enum class Level(val label: String, val what: String) {
        Apk("仅安装包（无需 Root）", "base.apk 和所有拆分 APK、OBB 数据包、权限列表。恢复 = 重新安装这个版本，不含登录、聊天记录、设置和存档。"),
        External("安装包 + 外部数据（Shizuku 或 Root）", "再加 Android/data/<包名>：应用下载的资源、图片缓存、部分游戏存档。仍不含登录和聊天记录。"),
        Full("完整备份（需要 Root）", "再加 /data/data/<包名>：账号登录、聊天记录、设置、游戏存档都在这里，恢复后基本原样。"),
    }

    val root: File get() = File(android.os.Environment.getExternalStorageDirectory(), "YunKit/backup")

    fun available(): List<Level> = buildList {
        add(Level.Apk)
        if (Elevated.ready) add(Level.External)
        if (Elevated.mode == Elevated.Mode.Root) add(Level.Full)
    }

    class Saved(val dir: File, val meta: JSONObject) {
        val pkg get() = meta.getString("package")
        val label get() = meta.optString("label", pkg)
        val version get() = meta.optString("versionName")
        val level get() = Level.valueOf(meta.optString("level", "Apk"))
        val time get() = meta.optLong("time")
        val size get() = dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        val apks get() = File(dir, "apks").listFiles { f -> f.name.endsWith(".apk") }?.sortedBy { if (it.name == "base.apk") 0 else 1 }.orEmpty()
    }

    private fun safe(s: String) = s.replace(Regex("[\\\\/:*?\"<>|\\s]"), "_").take(40)

    fun backup(pkg: String, level: Level, progress: (String) -> Unit): File {
        val pm = YunKitApp.app.packageManager
        @Suppress("DEPRECATION") val pi: PackageInfo = pm.getPackageInfo(pkg, PackageManager.GET_PERMISSIONS)
        val ai: ApplicationInfo = pi.applicationInfo ?: throw IOException("读不到应用信息")
        val label = ai.loadLabel(pm).toString()
        val stamp = java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US).format(java.util.Date())
        val dir = File(root, safe(label) + "_" + pkg + "/" + safe(pi.versionName ?: "v") + "_" + stamp)
        val apkDir = File(dir, "apks").apply { mkdirs() }
        try {
            progress("复制 base.apk")
            File(ai.sourceDir).copyTo(File(apkDir, "base.apk"), true)
            ai.splitSourceDirs?.forEach { s -> val f = File(s); progress("复制 ${f.name}"); f.copyTo(File(apkDir, f.name), true) }
            // OBB
            val obb = File(android.os.Environment.getExternalStorageDirectory(), "Android/obb/$pkg")
            val obbFiles = try { obb.listFiles()?.toList().orEmpty() } catch (_: Exception) { emptyList() }
            if (obbFiles.isNotEmpty()) {
                val od = File(dir, "obb").apply { mkdirs() }
                obbFiles.forEach { progress("复制数据包 ${it.name}"); it.copyTo(File(od, it.name), true) }
            } else if (Elevated.ready && level != Level.Apk) {
                progress("复制数据包")
                Elevated.exec("[ -d ${Elevated.q(obb.path)} ] && mkdir -p ${Elevated.q(File(dir, "obb").path)} && cp -r ${Elevated.q(obb.path)}/. ${Elevated.q(File(dir, "obb").path)}/", timeoutSec = 3600)
            }
            val perms = JSONArray()
            pi.requestedPermissions?.forEachIndexed { i, p -> if ((pi.requestedPermissionsFlags?.getOrNull(i) ?: 0) and PackageInfo.REQUESTED_PERMISSION_GRANTED != 0) perms.put(p) }
            if (level != Level.Apk) {
                val ext = "${android.os.Environment.getExternalStorageDirectory().path}/Android/data"
                progress("打包外部数据 Android/data/$pkg")
                val r = Elevated.exec("cd ${Elevated.q(ext)} && [ -d ${Elevated.q(pkg)} ] && tar -cf ${Elevated.q(File(dir, "ext.tar").path)} --exclude=$pkg/cache ${Elevated.q(pkg)} || echo NOEXT", timeoutSec = 7200)
                if (r.code != 0 && !r.text.contains("NOEXT")) throw IOException("外部数据打包失败：" + r.err)
            }
            if (level == Level.Full) {
                progress("打包内部数据 /data/data/$pkg")
                Elevated.exec("am force-stop ${Elevated.q(pkg)}")
                val out = File(dir, "data.tar.gz").path
                val r = Elevated.exec("cd /data/data && tar -czf ${Elevated.q(out)} --exclude=$pkg/cache --exclude=$pkg/code_cache --exclude=$pkg/lib ${Elevated.q(pkg)}", timeoutSec = 7200)
                if (r.code != 0) throw IOException("内部数据打包失败：" + r.err)
                Elevated.exec("[ -d /data/user_de/0/${pkg} ] && cd /data/user_de/0 && tar -czf ${Elevated.q(File(dir, "user_de.tar.gz").path)} --exclude=$pkg/cache --exclude=$pkg/code_cache ${Elevated.q(pkg)}", timeoutSec = 3600)
            }
            File(dir, "meta.json").writeText(JSONObject().put("package", pkg).put("label", label).put("versionName", pi.versionName)
                .put("versionCode", androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(pi)).put("level", level.name).put("time", System.currentTimeMillis())
                .put("permissions", perms).put("splits", ai.splitSourceDirs?.size ?: 0).put("by", "YunKit " + io.github.zwsys.yunkit.BuildConfig.VERSION_NAME).toString(2))
            File(dir, "说明.txt").writeText(buildString {
                appendLine("$label（$pkg）${pi.versionName}")
                appendLine("备份方式：${level.label}")
                appendLine("包含：${level.what}")
                appendLine()
                appendLine("用云匣 → 工具 → 应用备份 → 已有备份 里点它就能恢复。")
                appendLine("apks 文件夹里的 APK 也可以用任何支持拆分包的安装器（如 SAI）直接安装。")
            })
        } catch (e: Throwable) { dir.deleteRecursively(); throw e }
        return dir
    }

    fun list(): List<Saved> = (root.listFiles() ?: emptyArray()).flatMap { app -> (app.listFiles() ?: emptyArray()).mapNotNull { d ->
        val m = File(d, "meta.json"); if (!m.isFile) null else try { Saved(d, JSONObject(m.readText())) } catch (_: Exception) { null }
    } }.sortedByDescending { it.time }

    fun installed(pkg: String): Boolean = try { YunKitApp.app.packageManager.getApplicationInfo(pkg, 0); true } catch (_: Exception) { false }

    /** Restores data (after the APKs are installed). Returns a log. */
    fun restoreData(s: Saved, progress: (String) -> Unit): String {
        val pkg = s.pkg
        val log = StringBuilder()
        val uid = YunKitApp.app.packageManager.getApplicationInfo(pkg, 0).uid
        val q = Elevated.q(pkg)
        Elevated.exec("am force-stop $q")
        val ext = File(s.dir, "ext.tar")
        if (ext.isFile) {
            progress("恢复外部数据")
            val cmd = if (Elevated.mode == Elevated.Mode.Root) "mkdir -p /data/media/0/Android/data && cd /data/media/0/Android/data && tar -xf ${Elevated.q(ext.path)} && chown -R $uid:1078 $q && restorecon -RF $q 2>/dev/null; echo ok"
                else "cd ${Elevated.q(android.os.Environment.getExternalStorageDirectory().path + "/Android/data")} && tar -xf ${Elevated.q(ext.path)}"
            val r = Elevated.exec(cmd, timeoutSec = 7200); log.appendLine("外部数据：" + if (r.code == 0) "已恢复" else "失败 " + r.err)
        }
        val data = File(s.dir, "data.tar.gz")
        if (data.isFile) {
            if (Elevated.mode != Elevated.Mode.Root) log.appendLine("内部数据：需要 Root 才能恢复，已跳过")
            else {
                progress("恢复内部数据")
                val r = Elevated.exec("cd /data/data && tar -xzf ${Elevated.q(data.path)} && chown -R $uid:$uid $q && restorecon -RF /data/data/$pkg", timeoutSec = 7200)
                log.appendLine("内部数据：" + if (r.code == 0) "已恢复" else "失败 " + r.err)
                val de = File(s.dir, "user_de.tar.gz")
                if (de.isFile) Elevated.exec("cd /data/user_de/0 && tar -xzf ${Elevated.q(de.path)} && chown -R $uid:$uid $q && restorecon -RF /data/user_de/0/$pkg")
            }
        }
        val perms = s.meta.optJSONArray("permissions")
        if (perms != null && perms.length() > 0 && Elevated.ready) {
            progress("恢复权限")
            var ok = 0
            for (i in 0 until perms.length()) if (Elevated.exec("pm grant $q ${Elevated.q(perms.getString(i))} 2>/dev/null").code == 0) ok++
            log.appendLine("权限：重新授予 $ok 项（只有运行时权限能这样授予）")
        }
        if (log.isEmpty()) log.appendLine("这个备份只有安装包，安装好就恢复完了。")
        return log.toString().trim()
    }
}
