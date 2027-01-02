package io.github.zwsys.yunkit.net

import io.github.zwsys.yunkit.BuildConfig
import io.github.zwsys.yunkit.fs.FileOps
import io.github.zwsys.yunkit.fs.Prefs
import io.github.zwsys.yunkit.ui.Ui
import io.github.zwsys.yunkit.ui.io
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File

/**
 * 检查更新：the app is linked to its GitHub repository (ZW-SYS/YunKit). Reads the latest release
 * (api.github.com, falling back to update.json through jsDelivr for networks where GitHub is slow),
 * compares versions, shows the changelog and downloads + installs the signed APK.
 */
object Updater {
    const val REPO = "ZW-SYS/YunKit"
    const val PAGE = "https://github.com/$REPO/releases/latest"

    data class Release(val version: String, val notes: String, val apkUrl: String?, val page: String, val size: Long)

    /** 1.10.0 > 1.9.3; ignores a leading v and any -suffix. */
    fun newer(a: String, b: String): Boolean {
        fun parts(v: String) = v.trim().removePrefix("v").substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
        val x = parts(a); val y = parts(b)
        for (i in 0 until maxOf(x.size, y.size)) { val d = x.getOrElse(i) { 0 } - y.getOrElse(i) { 0 }; if (d != 0) return d > 0 }
        return false
    }

    /** Which APK this phone needs: 64-bit ARM (almost every phone since 2017) or 32-bit ARM. */
    val abiTag: String get() = if (android.os.Build.SUPPORTED_ABIS.any { it == "arm64-v8a" || it == "x86_64" }) "arm64" else "armv7"

    fun fetch(): Release {
        try {
            val j = JSONObject(Http.get("https://api.github.com/repos/$REPO/releases/latest", mapOf("Accept" to "application/vnd.github+json")))
            val assets = j.optJSONArray("assets")
            var url: String? = null; var size = 0L; var best = -1
            // 1.5.1+: one APK per CPU type (…-arm64-signed.apk / …-armv7-signed.apk); pick the one for this phone
            if (assets != null) for (i in 0 until assets.length()) {
                val a = assets.getJSONObject(i); val n = a.optString("name")
                if (!n.endsWith(".apk")) continue
                val score = (if (n.contains("signed") && !n.contains("unsigned")) 1 else 0) + when { n.contains(abiTag) -> 4; n.contains("arm64") || n.contains("armv7") -> -8; else -> 0 }
                if (score > best) { best = score; url = a.optString("browser_download_url"); size = a.optLong("size") }
            }
            return Release(j.optString("tag_name").removePrefix("v"), j.optString("body"), url, j.optString("html_url", PAGE), size)
        } catch (e: Throwable) {
            val j = JSONObject(Http.getGh("https://raw.githubusercontent.com/$REPO/main/update.json"))
            val apk = (if (abiTag == "armv7") j.optString("apk_armv7") else "").ifBlank { j.optString("apk") }
            return Release(j.optString("version"), j.optString("notes"), apk.ifBlank { null }, j.optString("page", PAGE), j.optLong("size"))
        }
    }

    /** Once a day on start, quietly; only speaks up when there is something newer (and not skipped). */
    fun autoCheck() {
        if (!Prefs.autoUpdateCheck) return
        if (System.currentTimeMillis() - Prefs.lastUpdateCheck < 20 * 3600_000L) return
        Ui.scope.launch {
            try {
                val r = io { fetch() }
                Prefs.lastUpdateCheck = System.currentTimeMillis()
                if (newer(r.version, BuildConfig.VERSION_NAME) && r.version != Prefs.skipVersion) offer(r)
            } catch (_: Throwable) {}
        }
    }

    /** From 关于 / 设置: always reports. */
    fun checkNow() = Ui.task("正在检查更新…") {
        val r = io { fetch() }
        Prefs.lastUpdateCheck = System.currentTimeMillis()
        if (newer(r.version, BuildConfig.VERSION_NAME)) offer(r)
        else Ui.message("已是最新版本", "当前 v${BuildConfig.VERSION_NAME}，GitHub 上最新 v${r.version}。")
    }

    private fun offer(r: Release) {
        val notes = r.notes.replace(Regex("(?m)^#+\\s*"), "").replace("**", "").trim().take(3000)
        val sizeText = if (r.size > 0) "（${FileOps.size(r.size)}）" else ""
        val body = "当前 v${BuildConfig.VERSION_NAME} → 新版 v${r.version}$sizeText\n\n$notes\n\n" +
            "提示：GitHub 上的安装包用云匣的固定签名。如果你装的是自己签名的版本，系统会提示签名不一致，需要先卸载再装（数据会清空）。"
        val acts = mutableListOf<Pair<String, () -> Unit>>()
        if (r.apkUrl != null) acts += "下载并安装" to { download(r) }
        acts += "打开发布页" to { io.github.zwsys.yunkit.MainActivity.openUrl(r.page) }
        acts += "跳过这个版本" to { Prefs.skipVersion = r.version; Ui.toast("不再提醒 v${r.version}") }
        Ui.dialog.value = { io.github.zwsys.yunkit.ui.MessageDialog("发现新版本 v${r.version}", body, acts) }
    }

    private fun download(r: Release) = Ui.task("正在下载 v${r.version}…") {
        val out = File(FileOps.cacheDir("update"), "YunKit-${r.version}.apk")
        io { Http.downloadGh(r.apkUrl!!, out, { route -> Ui.progress("正在下载（$route）…") }) { d, t -> Ui.progress(if (t > 0) "${FileOps.size(d)} / ${FileOps.size(t)}（${d * 100 / t}%）" else FileOps.size(d)) } }
        io.github.zwsys.yunkit.MainActivity.install(out)
    }
}
