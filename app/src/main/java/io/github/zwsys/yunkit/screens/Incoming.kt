package io.github.zwsys.yunkit.screens

import android.net.Uri
import android.provider.OpenableColumns
import io.github.zwsys.yunkit.YunKitApp
import io.github.zwsys.yunkit.fs.FileOps
import io.github.zwsys.yunkit.ui.Nav
import io.github.zwsys.yunkit.ui.Ui
import io.github.zwsys.yunkit.ui.io
import java.io.File

/** Files coming from other apps: 「用云匣打开」(VIEW) and 「保存到云匣」(SEND / SEND_MULTIPLE). */
object Incoming {
    private fun nameOf(u: Uri): String {
        if (u.scheme == "file") return File(u.path ?: "file").name
        try {
            YunKitApp.app.contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0)?.takeIf { it.isNotBlank() }?.let { return FileOps.validName(it) }
            }
        } catch (_: Throwable) {}
        return u.lastPathSegment?.substringAfterLast('/')?.let { FileOps.validName(it) } ?: "shared_${System.currentTimeMillis()}"
    }

    /** A real path behind a content Uri, when the provider exposes one we can read directly. */
    private fun directPath(u: Uri): File? {
        if (u.scheme == "file") return u.path?.let { File(it) }?.takeIf { it.canRead() }
        val p = u.path ?: return null
        // common providers: /root/storage/..., /external_files/..., /storage/emulated/0/...
        val cands = listOf(p, p.substringAfter("/root", ""), p.replaceFirst(Regex("^/(external_files|external|primary)"), storageRoot.path))
        return cands.filter { it.startsWith("/") }.map { File(it) }.firstOrNull { it.isFile && it.canRead() }
    }

    fun view(u: Uri) {
        directPath(u)?.let { f -> Opener.open(f, f.name, null); return }
        Ui.task("正在读取…") {
            val name = nameOf(u)
            val f = io {
                val d = File(FileOps.cacheDir("incoming"), System.nanoTime().toString()).apply { mkdirs() }
                File(d, name).also { out -> YunKitApp.app.contentResolver.openInputStream(u)!!.use { i -> out.outputStream().use { i.copyTo(it) } } }
            }
            Opener.open(f, name, null)
        }
    }

    fun save(uris: List<Uri>, text: String?, subject: String?, ask: Boolean = true) {
        if (uris.isEmpty() && text.isNullOrEmpty()) return
        // 1.5.0: a shared link → offer the download manager
        val link = text?.trim()?.let { t -> Regex("https?://\\S+").find(t)?.value }
        if (uris.isEmpty() && link != null && ask) {
            Ui.choose("分享来的链接", listOf("用下载管理下载", "保存为文本文件")) { i -> if (i == 0) DownloadsScreen.newDownload(link) else save(uris, text, subject, ask = false) }
            return
        }
        val start = File(storageRoot, "Download").takeIf { it.isDirectory } ?: storageRoot
        val what = if (uris.isNotEmpty()) "${uris.size} 个文件" else "一段文字"
        Nav.push(PickFileScreen("保存到云匣：选择文件夹（$what）", start, { it.isDirectory }, pickDir = true) { dir ->
            Ui.task("正在保存…") {
                val saved = io {
                    if (uris.isEmpty()) {
                        val base = FileOps.validName((subject ?: text!!.lineSequence().first()).take(40).ifBlank { "分享的文字" })
                        listOf(FileOps.unique(dir, "$base.txt").also { it.writeText(text!!) })
                    } else uris.map { u ->
                        val out = FileOps.unique(dir, nameOf(u))
                        Ui.progress(out.name)
                        YunKitApp.app.contentResolver.openInputStream(u)!!.use { i -> out.outputStream().use { i.copyTo(it, 1 shl 16) } }
                        out
                    }
                }
                FileManagerScreen.locate(saved.first())
                val first = saved.first()
                val acts = mutableListOf<Pair<String, () -> Unit>>("定位" to { FileManagerScreen.locate(first) })
                if (saved.size == 1) acts += "打开" to { Opener.open(first) }
                acts += "完成" to {}
                Ui.dialog.value = { io.github.zwsys.yunkit.ui.MessageDialog("已保存到云匣",
                    (if (saved.size == 1) first.name else "${saved.size} 个文件：" + saved.take(5).joinToString("、") { it.name } + (if (saved.size > 5) " 等" else "")) + "\n\n位置：${dir.path}\n\n已在文件列表里定位并高亮。", acts) }
            }
        })
    }
}
