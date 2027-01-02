package io.github.zwsys.yunkit.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.zwsys.yunkit.fs.FileOps
import io.github.zwsys.yunkit.fs.FileTypes
import io.github.zwsys.yunkit.fs.Prefs
import io.github.zwsys.yunkit.net.Downloads
import io.github.zwsys.yunkit.ui.C
import io.github.zwsys.yunkit.ui.Centered
import io.github.zwsys.yunkit.ui.Chip
import io.github.zwsys.yunkit.ui.DialogButtons
import io.github.zwsys.yunkit.ui.Field
import io.github.zwsys.yunkit.ui.FileIcon
import io.github.zwsys.yunkit.ui.Ic
import io.github.zwsys.yunkit.ui.IconBtn
import io.github.zwsys.yunkit.ui.MxDialog
import io.github.zwsys.yunkit.ui.Nav
import io.github.zwsys.yunkit.ui.Page
import io.github.zwsys.yunkit.ui.PrimaryButton
import io.github.zwsys.yunkit.ui.Screen
import io.github.zwsys.yunkit.ui.Text
import io.github.zwsys.yunkit.ui.Ui
import java.io.File

/** 下载管理器界面：新建下载、进度、暂停 / 继续、打开、定位、删除。 */
class DownloadsScreen(private val preset: String? = null) : Screen() {
    @Composable
    override fun Content() {
        LaunchedEffect(Unit) { Downloads.load(); if (preset != null) newDownload(preset) }
        @Suppress("UNUSED_VARIABLE") val tick = Downloads.tick
        val l = Downloads.tasks.toList()
        Page("下载管理", "多线程 · 断点续传 · GitHub 自动加速", actions = {
            IconBtn(Ic.Plus, "新建下载", { newDownload(null) })
            IconBtn(Ic.Delete, "清除已完成", { Downloads.tasks.filter { it.state == "完成" }.forEach { Downloads.remove(it, false) } })
        }) { mod ->
            if (l.isEmpty()) Centered("没有下载任务", "点右上角 + 粘贴链接。在别的应用里把链接「分享」给云匣也能直接下载。") { Spacer(Modifier.height(12.dp)); PrimaryButton("新建下载") { newDownload(null) } }
            else LazyColumn(Modifier.fillMaxSize().then(mod)) {
                items(l, key = { it.id }) { t ->
                    val frac = if (t.total > 0) (t.done.get().toFloat() / t.total).coerceIn(0f, 1f) else 0f
                    val sub = when (t.state) {
                        "下载中" -> "${FileOps.size(t.done.get())} / ${if (t.total > 0) FileOps.size(t.total) else "?"} · ${FileOps.size(t.speed)}/s" + if (t.total > 0 && t.speed > 0) " · 剩 ${(t.total - t.done.get()) / t.speed} 秒" else ""
                        "完成" -> "完成 · ${FileOps.size(File(t.file).length())}"
                        "失败" -> "失败：${t.error}"
                        else -> "${t.state} · ${FileOps.size(t.done.get())}" + if (t.total > 0) " / ${FileOps.size(t.total)}" else ""
                    }
                    Column(Modifier.fillMaxWidth()) {
                        io.github.zwsys.yunkit.ui.ListRow(t.name, sub, leading = { FileIcon(FileTypes.kind(t.name), null, 30.dp) }) { menu(t) }
                        if (t.state != "完成") androidx.compose.material3.LinearProgressIndicator(progress = { frac }, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 8.dp),
                            color = if (t.state == "失败") C.Red else C.Blue, trackColor = C.Fill)
                    }
                }
            }
        }
    }

    private fun menu(t: Downloads.Task) {
        val opts = buildList {
            if (t.state == "下载中" || t.state == "等待") add("暂停") else if (t.state != "完成") add("继续")
            if (t.state == "完成") { add("打开"); add("定位") }
            add("复制链接"); add("删除任务"); add("删除任务和文件")
        }
        Ui.choose(t.name, opts) { i ->
            when (opts[i]) {
                "暂停" -> Downloads.pause(t)
                "继续" -> Downloads.start(t)
                "打开" -> Opener.open(File(t.file))
                "定位" -> FileManagerScreen.locate(File(t.file))
                "复制链接" -> { io.github.zwsys.yunkit.YunKitApp.app.getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(android.content.ClipData.newPlainText("url", t.url)); Ui.toast("已复制") }
                "删除任务" -> Downloads.remove(t, false)
                else -> Ui.confirm("删除任务和文件？", t.file, "删除", danger = true) { Downloads.remove(t, true) }
            }
        }
    }

    companion object {
        fun newDownload(preset: String?) {
            val dir = File(Prefs.getString("dl.dir") ?: File(storageRoot, "Download/YunKit").path)
            Ui.dialog.value = {
                var url by remember { mutableStateOf(preset ?: clip()) }
                var name by remember { mutableStateOf("") }
                var threads by remember { mutableStateOf(Prefs.getInt("dl.threads", 4)) }
                var d by remember { mutableStateOf(dir) }
                MxDialog("新建下载") {
                    Field(url, { url = it }, "链接（http / https）", singleLine = false)
                    Spacer(Modifier.height(6.dp))
                    Field(name, { name = it }, "文件名（可空，自动识别）")
                    Text("保存到：${d.path}", fontSize = 12.sp, color = C.Blue, modifier = Modifier.padding(top = 8.dp).then(Modifier.padding(vertical = 4.dp)).then(
                        Modifier.clickableNoRipple { Ui.dismiss(); Nav.push(PickFileScreen("保存到", start = d.takeIf { it.isDirectory } ?: storageRoot, accept = { false }, pickDir = true) { f -> Prefs.putString("dl.dir", f.path); newDownload(url) }) }))
                    Text("线程数", fontSize = 12.sp, color = C.Text3, modifier = Modifier.padding(top = 6.dp))
                    androidx.compose.foundation.layout.Row { listOf(1, 2, 4, 8, 16).forEach { n -> Chip("$n", threads == n) { threads = n } } }
                    DialogButtons("下载") {
                        val u = url.trim()
                        if (!u.startsWith("http://") && !u.startsWith("https://")) { Ui.toast("请输入 http / https 链接"); return@DialogButtons }
                        Ui.dismiss(); Prefs.putInt("dl.threads", threads)
                        Downloads.add(u, d, name, threads)
                        if (Nav.top !is DownloadsScreen) Nav.push(DownloadsScreen())
                    }
                }
            }
        }

        private fun clip(): String = try {
            val c = io.github.zwsys.yunkit.YunKitApp.app.getSystemService(android.content.ClipboardManager::class.java)?.primaryClip
            c?.getItemAt(0)?.text?.toString()?.trim()?.takeIf { it.startsWith("http") && !it.contains(' ') } ?: ""
        } catch (_: Exception) { "" }
    }
}

private fun Modifier.clickableNoRipple(onClick: () -> Unit): Modifier = this.clickable(onClick = onClick)
