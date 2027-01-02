package io.github.zwsys.yunkit.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.zwsys.yunkit.MainActivity
import io.github.zwsys.yunkit.YunKitApp
import io.github.zwsys.yunkit.fs.FileOps
import io.github.zwsys.yunkit.fs.FileTypes
import io.github.zwsys.yunkit.fs.Kind
import io.github.zwsys.yunkit.fs.Prefs
import io.github.zwsys.yunkit.fs.Trash
import io.github.zwsys.yunkit.ui.ArrowRow
import io.github.zwsys.yunkit.ui.C
import io.github.zwsys.yunkit.ui.CardGroup
import io.github.zwsys.yunkit.ui.Centered
import io.github.zwsys.yunkit.ui.CheckRow
import io.github.zwsys.yunkit.ui.Chip
import io.github.zwsys.yunkit.ui.FileIcon
import io.github.zwsys.yunkit.ui.Ic
import io.github.zwsys.yunkit.ui.IconBtn
import io.github.zwsys.yunkit.ui.KV
import io.github.zwsys.yunkit.ui.Line
import io.github.zwsys.yunkit.ui.ListRow
import io.github.zwsys.yunkit.ui.Loading
import io.github.zwsys.yunkit.ui.Nav
import io.github.zwsys.yunkit.ui.Page
import io.github.zwsys.yunkit.ui.PrimaryButton
import io.github.zwsys.yunkit.ui.Screen
import io.github.zwsys.yunkit.ui.SecondaryButton
import io.github.zwsys.yunkit.ui.Text
import io.github.zwsys.yunkit.ui.Ui
import io.github.zwsys.yunkit.ui.io
import java.io.File
import kotlinx.coroutines.launch

// ================================================================================================
// 回收站
// ================================================================================================

class TrashScreen(private val fm: FileManagerScreen?) : Screen() {
    private var items by mutableStateOf<List<Trash.Item>?>(null)
    private val sel = mutableStateListOf<String>()

    private fun load() = Ui.scope.launch2 { items = io { Trash.list() } }

    @Composable
    override fun Content() {
        LaunchedEffect(Unit) { load() }
        val list = items
        Page("回收站", list?.let { "${it.size} 项 · ${FileOps.size(Trash.totalSize(it))} · ${if (Trash.keepDays > 0) "保留 ${Trash.keepDays} 天" else "永久保留"}" }, actions = {
            if (sel.isNotEmpty()) {
                IconBtn(Ic.Undo, "还原", { restore(list!!.filter { it.id in sel }) })
                IconBtn(Ic.Delete, "彻底删除", { purge(list!!.filter { it.id in sel }) }, tint = C.Red)
            } else {
                IconBtn(Ic.Settings, "设置", { settings() })
                IconBtn(Ic.Delete, "清空回收站", { if (!list.isNullOrEmpty()) purge(list, all = true) }, tint = C.Red)
            }
        }) { mod ->
            when {
                list == null -> Loading()
                list.isEmpty() -> Centered("回收站是空的", if (Trash.enabled) "删除的文件会先放到这里，${Trash.keepDays} 天后自动清掉" else "回收站已关闭：删除会直接删掉。点右上角设置打开")
                else -> LazyColumn(Modifier.fillMaxSize().then(mod)) {
                    items(list, key = { it.id }) { t ->
                        val on = t.id in sel
                        ListRow(t.name, "${FileOps.date(t.time)} 删除 · ${FileOps.size(t.size)} · ${t.origin}", selected = on,
                            leading = { FileIcon(FileTypes.kind(t.name, t.isDir), null, 30.dp) },
                            onLongClick = { if (on) sel.remove(t.id) else sel.add(t.id) }) {
                            if (sel.isNotEmpty()) { if (on) sel.remove(t.id) else sel.add(t.id) }
                            else Ui.choose(t.name, listOf("还原到原位置", "彻底删除", "多选")) { i -> when (i) { 0 -> restore(listOf(t)); 1 -> purge(listOf(t)); else -> sel.add(t.id) } }
                        }
                    }
                }
            }
        }
    }

    private fun restore(ts: List<Trash.Item>) = Ui.task("正在还原…") {
        val out = io { ts.map { Trash.restore(it) } }
        sel.clear(); load(); fm?.panes?.forEach { it.refresh() }
        if (out.size == 1) Ui.message("已还原", out[0].path, "定位") { FileManagerScreen.locate(out[0]) } else Ui.toast("已还原 ${out.size} 项")
    }

    private fun purge(ts: List<Trash.Item>, all: Boolean = false) = Ui.confirm(if (all) "清空回收站？" else "彻底删除 ${ts.size} 项？", "共 ${FileOps.size(Trash.totalSize(ts))}，删除后无法恢复。", "删除", danger = true) {
        Ui.task("正在删除…") { io { ts.forEach { Ui.progress(it.name); Trash.drop(it) } }; sel.clear(); load() }
    }

    private fun settings() {
        val days = listOf(7, 15, 30, 60, 0)
        Ui.choose("回收站", listOf((if (Trash.enabled) "✓ " else "") + "开启回收站（删除先放这里）") + days.map { (if (Trash.keepDays == it) "✓ " else "") + if (it == 0) "永久保留，手动清空" else "保留 $it 天后自动清掉" }) { i ->
            if (i == 0) { Trash.enabled = !Trash.enabled; Ui.toast(if (Trash.enabled) "回收站已开启" else "回收站已关闭，删除将直接删掉") }
            else { Trash.keepDays = days[i - 1]; Trash.purgeOld(); load() }
        }
    }
}

/** Small helper so screens can start a coroutine without importing launch everywhere. */
internal fun kotlinx.coroutines.CoroutineScope.launch2(block: suspend () -> Unit): kotlinx.coroutines.Job =
    launch { try { block() } catch (t: Throwable) { if (t !is kotlinx.coroutines.CancellationException) Ui.error(t) } }

// ================================================================================================
// 文件哈希：MD5 / SHA-1 / SHA-256 / SHA-512 / CRC32，并可粘贴一个值校验
// ================================================================================================

class HashScreen(private val f: File) : Screen() {
    private var res by mutableStateOf<List<Pair<String, String>>?>(null)
    private var check by mutableStateOf("")
    private var err by mutableStateOf<String?>(null)

    @Composable
    override fun Content() {
        LaunchedEffect(Unit) {
            try {
                res = io {
                    val mds = listOf("MD5", "SHA-1", "SHA-256", "SHA-512").map { it to java.security.MessageDigest.getInstance(it) }
                    val crc = java.util.zip.CRC32()
                    val buf = ByteArray(1 shl 16); var done = 0L; val total = f.length()
                    f.inputStream().use { i ->
                        while (true) {
                            val n = i.read(buf); if (n < 0) break
                            mds.forEach { it.second.update(buf, 0, n) }; crc.update(buf, 0, n); done += n
                            if (Thread.currentThread().isInterrupted) throw InterruptedException()
                        }
                    }
                    mds.map { (n, md) -> n to md.digest().joinToString("") { "%02x".format(it) } } + ("CRC32" to "%08x".format(crc.value))
                }
            } catch (e: Throwable) { err = Ui.errText(e) }
        }
        Page("文件哈希", f.name + " · " + FileOps.size(f.length())) { _ ->
            val r = res
            when {
                err != null -> Centered("计算失败", err)
                r == null -> Loading("正在计算（大文件要等一会）…")
                else -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    val c = check.trim().lowercase()
                    CardGroup("点按复制") {
                        r.forEach { (n, v) ->
                            Column(Modifier.fillMaxWidth().clickable { copy(v); Ui.toast("已复制 $n") }.background(if (c.isNotEmpty() && c == v) C.BlueSoft else androidx.compose.ui.graphics.Color.Transparent).padding(horizontal = 16.dp, vertical = 9.dp)) {
                                Text(n + if (c.isNotEmpty() && c == v) "  ✓ 一致" else "", fontSize = 13.sp, color = if (c == v) C.Blue else C.Text3)
                                Text(v, fontSize = 13.sp, color = C.Text, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, raw = true)
                            }
                        }
                    }
                    CardGroup("校验") {
                        Box(Modifier.padding(12.dp)) { io.github.zwsys.yunkit.ui.Field(check, { check = it }, "粘贴网站给的哈希值") }
                        if (c.isNotEmpty()) Text(if (r.any { it.second == c }) "✓ 一致：文件完整、没被改过" else "✗ 不一致：文件可能下载不完整或被改过",
                            color = if (r.any { it.second == c }) C.Blue else C.Red, fontSize = 14.sp, modifier = Modifier.padding(start = 16.dp, bottom = 12.dp))
                    }
                    CardGroup {
                        ArrowRow("复制全部", null, Ic.Copy) { copy(r.joinToString("\n") { "${it.first}: ${it.second}" } + "\n" + f.name); Ui.toast("已复制") }
                    }
                }
            }
        }
    }

    private fun copy(s: String) {
        YunKitApp.app.getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(android.content.ClipData.newPlainText("hash", s))
    }
}

// ================================================================================================
// 文件夹同步（Ghost Commander 式）：比较两个文件夹，预览差异后单向 / 双向同步
// ================================================================================================

object FolderSync {
    enum class Act(val label: String) { CopyAB("A → B 复制"), CopyBA("B → A 复制"), UpdateAB("A → B 覆盖（A 更新）"), UpdateBA("B → A 覆盖（B 更新）"), DeleteB("删除 B 里多出的"), DeleteA("删除 A 里多出的"), Same("相同") }
    class Diff(val rel: String, val a: File?, val b: File?, var act: Act)

    /** mode: 0 = A→B 镜像（B 多出的删掉）, 1 = A→B 只新增和更新, 2 = 双向（新的覆盖旧的，都保留）, 3 = B→A 只新增和更新 */
    fun compare(a: File, b: File, mode: Int): List<Diff> {
        val out = ArrayList<Diff>()
        fun walk(rel: String) {
            val da = File(a, rel); val db = File(b, rel)
            val na = (da.listFiles() ?: emptyArray()).associateBy { it.name }
            val nb = (db.listFiles() ?: emptyArray()).associateBy { it.name }
            for (name in (na.keys + nb.keys).sorted()) {
                if (Thread.currentThread().isInterrupted) throw InterruptedException()
                if (name == ".YunKitTrash") continue
                val fa = na[name]; val fb = nb[name]; val r = if (rel.isEmpty()) name else "$rel/$name"
                if (fa != null && fb != null && fa.isDirectory && fb.isDirectory) { walk(r); continue }
                val act = when {
                    fa != null && fb == null -> if (mode == 3) Act.Same else Act.CopyAB
                    fa == null && fb != null -> when (mode) { 0 -> Act.DeleteB; 2, 3 -> Act.CopyBA; else -> Act.Same }
                    fa != null && fb != null -> {
                        val same = fa.length() == fb.length() && Math.abs(fa.lastModified() - fb.lastModified()) < 2000
                        if (same) Act.Same else when (mode) {
                            0 -> Act.UpdateAB
                            1 -> if (fa.lastModified() > fb.lastModified()) Act.UpdateAB else Act.Same
                            2 -> if (fa.lastModified() >= fb.lastModified()) Act.UpdateAB else Act.UpdateBA
                            else -> if (fb.lastModified() > fa.lastModified()) Act.UpdateBA else Act.Same
                        }
                    }
                    else -> Act.Same
                }
                out += Diff(r, fa, fb, act)
            }
        }
        walk("")
        return out
    }

    fun apply(a: File, b: File, diffs: List<Diff>, progress: (String) -> Unit) {
        for (d in diffs) {
            if (Thread.currentThread().isInterrupted) throw InterruptedException()
            progress(d.rel)
            when (d.act) {
                Act.CopyAB, Act.UpdateAB -> copyOver(d.a!!, File(b, d.rel))
                Act.CopyBA, Act.UpdateBA -> copyOver(d.b!!, File(a, d.rel))
                Act.DeleteB -> Deleter.remove(d.b!!)
                Act.DeleteA -> Deleter.remove(d.a!!)
                Act.Same -> {}
            }
        }
    }

    private fun copyOver(src: File, dst: File) {
        if (src.isDirectory) { src.copyRecursively(dst, true); return }
        dst.parentFile?.mkdirs()
        val tmp = File(dst.parentFile, ".yk-sync-" + System.nanoTime())
        src.copyTo(tmp, true); tmp.setLastModified(src.lastModified())
        if (dst.exists()) dst.delete()
        if (!tmp.renameTo(dst)) { tmp.copyTo(dst, true); tmp.delete() }
        dst.setLastModified(src.lastModified())
    }
}

class FolderSyncScreen(a0: File?, b0: File?) : Screen() {
    private var a by mutableStateOf(a0)
    private var b by mutableStateOf(b0)
    private var mode by mutableStateOf(1)
    private var diffs by mutableStateOf<List<FolderSync.Diff>?>(null)
    private val modes = listOf("A → B 镜像（B 多出的会删掉）", "A → B 只新增和更新", "双向同步（新的覆盖旧的）", "B → A 只新增和更新")

    @Composable
    override fun Content() {
        Page("文件夹同步", "比较两个文件夹，看清差异再同步") { _ ->
            Column(Modifier.fillMaxSize()) {
                CardGroup {
                    ArrowRow("A（源）", a?.path ?: "点按选择", Ic.Folder) { pick { a = it; diffs = null } }
                    ArrowRow("B（目标）", b?.path ?: "点按选择", Ic.Folder) { pick { b = it; diffs = null } }
                    ArrowRow("方式", modes[mode], Ic.Swap) { Ui.choose("同步方式", modes) { mode = it; diffs = null } }
                }
                Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                    PrimaryButton("比较", Modifier.weight(1f), enabled = a != null && b != null) { compare() }
                    Spacer(Modifier.width(10.dp))
                    PrimaryButton("开始同步", Modifier.weight(1f), enabled = diffs?.any { it.act != FolderSync.Act.Same } == true) { run() }
                }
                val d = diffs
                if (d != null) {
                    val todo = d.filter { it.act != FolderSync.Act.Same }
                    Text("共 ${d.size} 个文件，要处理 ${todo.size} 个（点一行可改动作）", fontSize = 12.sp, color = C.Text3, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                    Line()
                    LazyColumn(Modifier.fillMaxSize()) {
                        items(todo, key = { it.rel }) { x ->
                            ListRow(x.rel, x.act.label, leading = { FileIcon(FileTypes.kind(x.rel, (x.a ?: x.b)?.isDirectory == true), null, 26.dp) }) {
                                val acts = FolderSync.Act.entries.filter { act -> when (act) {
                                    FolderSync.Act.CopyAB, FolderSync.Act.UpdateAB, FolderSync.Act.DeleteA -> x.a != null
                                    FolderSync.Act.CopyBA, FolderSync.Act.UpdateBA, FolderSync.Act.DeleteB -> x.b != null
                                    else -> true } }
                                Ui.choose(x.rel, acts.map { it.label.replace("相同", "跳过") }) { i -> x.act = acts[i]; diffs = d.toList() }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun pick(then: (File) -> Unit) = Nav.push(PickFileScreen("选择文件夹", accept = { false }, pickDir = true, onPick = then))

    private fun compare() {
        val x = a ?: return; val y = b ?: return
        if (x.canonicalPath == y.canonicalPath || y.canonicalPath.startsWith(x.canonicalPath + "/") || x.canonicalPath.startsWith(y.canonicalPath + "/")) { Ui.toast("A 和 B 不能是同一个文件夹，也不能互相包含"); return }
        Ui.task("正在比较…") { diffs = io { FolderSync.compare(x, y, mode) } }
    }

    private fun run() {
        val d = diffs ?: return; val todo = d.filter { it.act != FolderSync.Act.Same }
        val del = todo.count { it.act == FolderSync.Act.DeleteA || it.act == FolderSync.Act.DeleteB }
        Ui.confirm("开始同步？", "处理 ${todo.size} 个文件" + (if (del > 0) "，其中删除 $del 个（放进回收站）" else "") + "。", "同步") {
            Ui.task("正在同步…") { io { FolderSync.apply(a!!, b!!, todo) { Ui.progress(it) } }; diffs = null; Ui.toast("同步完成") }
        }
    }
}

// ================================================================================================
// 清理垃圾（来自 Amaze File Utilities）：缓存、空文件夹、缩略图缓存、日志 / 临时文件、旧下载、旧截图录屏、已安装过的安装包、大文件
// ================================================================================================

class JunkScreen : Screen() {
    class Group(val id: String, val title: String, val desc: String, val files: List<File>, val defaultOn: Boolean) {
        val size = files.sumOf { if (it.isDirectory) FileOps.dirSize(it) else it.length() }
    }
    private var groups by mutableStateOf<List<Group>?>(null)
    private val on = mutableStateListOf<String>()
    private var scanning by mutableStateOf("")

    @Composable
    override fun Content() {
        LaunchedEffect(Unit) { if (groups == null) scan() }
        val g = groups
        Page("清理垃圾", g?.let { "可清理 " + FileOps.size(it.filter { x -> x.id in on }.sumOf { x -> x.size }) }) { mod ->
            when {
                g == null -> Loading("正在扫描… $scanning")
                else -> Column(Modifier.fillMaxSize()) {
                    LazyColumn(Modifier.weight(1f).then(mod)) {
                        items(g, key = { it.id }) { x ->
                            Row(Modifier.fillMaxWidth().clickable { if (x.id in on) on.remove(x.id) else on.add(x.id) }.padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                top.yukonga.miuix.kmp.basic.Checkbox(if (x.id in on) androidx.compose.ui.state.ToggleableState.On else androidx.compose.ui.state.ToggleableState.Off, { if (x.id in on) on.remove(x.id) else on.add(x.id) })
                                Spacer(Modifier.width(8.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(x.title + " · " + x.files.size + " 项", fontSize = 15.sp, color = C.Text)
                                    Text(x.desc, fontSize = 11.sp, color = C.Text3)
                                }
                                Text(FileOps.size(x.size), fontSize = 13.sp, color = C.Text2)
                                IconBtn(Ic.List, "查看", { Nav.push(FileListScreen(x.title, x.files)) })
                            }
                        }
                    }
                    Row(Modifier.padding(12.dp)) {
                        SecondaryButton("重新扫描", Modifier.weight(1f)) { groups = null; scan() }
                        Spacer(Modifier.width(10.dp))
                        PrimaryButton("清理选中", Modifier.weight(1f), enabled = on.isNotEmpty()) { clean() }
                    }
                }
            }
        }
    }

    private fun scan() = Ui.scope.launch2 {
        val root = storageRoot
        val res = io {
            val now = System.currentTimeMillis(); val day = 86_400_000L
            val emptyDirs = ArrayList<File>(); val logs = ArrayList<File>(); val thumbs = ArrayList<File>(); val big = ArrayList<File>(); val apks = ArrayList<File>()
            fun walk(d: File, depth: Int) {
                if (depth > 12) return
                scanning = d.path.removePrefix(root.path)
                val ch = d.listFiles() ?: return
                if (ch.isEmpty() && d != root && depth > 0) { emptyDirs += d; return }
                for (f in ch) {
                    if (Thread.currentThread().isInterrupted) throw InterruptedException()
                    val n = f.name
                    if (f.isDirectory) {
                        if (n == "Android" && depth == 0) continue
                        if (n == ".YunKitTrash" || n == ".YunKitVault") continue
                        if (n == ".thumbnails" || n == ".thumbcache" || n == ".Thumbs") { thumbs += f; continue }
                        walk(f, depth + 1)
                    } else {
                        val e = FileTypes.ext(n)
                        if (e == "log" || e == "tmp" || e == "temp" || n.endsWith(".log.1") || n == ".DS_Store" || n == "Thumbs.db") logs += f
                        else if (e == "apk") apks += f
                        if (f.length() > 200L * 1024 * 1024) big += f
                    }
                }
            }
            walk(root, 0)
            val pm = YunKitApp.app.packageManager
            val installedApks = apks.filter { f ->
                try {
                    @Suppress("DEPRECATION") val pi = pm.getPackageArchiveInfo(f.path, 0) ?: return@filter false
                    @Suppress("DEPRECATION") val inst = pm.getPackageInfo(pi.packageName, 0)
                    androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(inst) >= androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(pi)
                } catch (_: Exception) { false }
            }
            fun old(dir: File, days: Int) = (dir.listFiles() ?: emptyArray()).filter { it.isFile && now - it.lastModified() > days * day }
            val shots = listOf("DCIM/Screenshots", "Pictures/Screenshots", "Movies/ScreenRecorder", "DCIM/ScreenRecorder", "Pictures/ScreenRecorder", "MIUI/ScreenRecorder")
                .flatMap { old(File(root, it), 90) }
            // app caches: Android/data/*/cache is only reachable through Shizuku / root on Android 11+
            val caches = ArrayList<File>()
            (File(root, "Android/data").listFiles() ?: emptyArray()).forEach { p -> File(p, "cache").takeIf { it.isDirectory && (it.list()?.isNotEmpty() == true) }?.let { caches += it } }
            listOfNotNull(
                Group("cache", "应用缓存", if (caches.isEmpty()) "Android 11 起要 Shizuku / Root 才能看到别的应用的缓存；这里只有能访问的" else "Android/data/*/cache，删了应用会自己重新生成", caches, true),
                Group("thumbs", "缩略图缓存", ".thumbnails 等，相册会重新生成", thumbs, true),
                Group("empty", "空文件夹", "里面什么都没有的文件夹", emptyDirs, true),
                Group("logs", "日志和临时文件", ".log / .tmp / Thumbs.db / .DS_Store", logs, true),
                Group("apks", "已安装过的安装包", "手机上已经装了同版本或更新版本的 APK", installedApks, true),
                Group("olddl", "旧下载", "Download 里 90 天没动过的文件", old(File(root, "Download"), 90), false),
                Group("shots", "旧截图和录屏", "90 天以前的截图 / 录屏", shots, false),
                Group("big", "大文件（> 200 MB）", "只是列出来，确认没用再勾", big.sortedByDescending { it.length() }, false),
            ).filter { it.files.isNotEmpty() }
        }
        on.clear(); on.addAll(res.filter { it.defaultOn }.map { it.id })
        groups = res
    }

    private fun clean() {
        val g = groups ?: return
        val pick = g.filter { it.id in on }
        Ui.confirm("清理 ${pick.sumOf { it.files.size }} 项？", "共 ${FileOps.size(pick.sumOf { it.size })}。" + if (Trash.enabled) "旧下载、截图和大文件会先放进回收站，其余直接删除。" else "", "清理", danger = true) {
            Ui.task("正在清理…") {
                io {
                    pick.forEach { x ->
                        x.files.forEach { f ->
                            Ui.progress(f.name)
                            try { if (x.id in setOf("olddl", "shots", "big", "apks")) Deleter.remove(f) else FileOps.delete(f) } catch (_: Exception) {}
                        }
                    }
                }
                groups = null; scan(); Ui.toast("清理完成")
            }
        }
    }
}

/** A plain list of files (junk group, photo category) with open / locate / select-delete. */
class FileListScreen(private val title: String, files: List<File>) : Screen() {
    private var list by mutableStateOf(files)
    private val sel = mutableStateListOf<String>()
    @Composable
    override fun Content() {
        Page(title, "${list.size} 项" + if (sel.isNotEmpty()) " · 已选 ${sel.size}" else "", actions = {
            if (sel.isNotEmpty()) IconBtn(Ic.Delete, "删除", { del() }, tint = C.Red)
            IconBtn(Ic.SelectAll, "全选", { if (sel.size == list.size) sel.clear() else { sel.clear(); sel.addAll(list.map { it.path }) } })
        }) { mod ->
            LazyColumn(Modifier.fillMaxSize().then(mod)) {
                items(list, key = { it.path }) { f ->
                    val on = f.path in sel
                    ListRow(f.name, FileOps.size(if (f.isDirectory) FileOps.dirSize(f) else f.length()) + " · " + f.parent, selected = on,
                        leading = { FileIcon(FileTypes.kind(f.name, f.isDirectory), f.takeIf { FileTypes.kind(it.name) == Kind.Image || FileTypes.kind(it.name) == Kind.Video }, 34.dp) },
                        onLongClick = { if (on) sel.remove(f.path) else sel.add(f.path) }) {
                        if (sel.isNotEmpty()) { if (on) sel.remove(f.path) else sel.add(f.path) }
                        else Ui.choose(f.name, listOf("打开", "定位", "删除")) { i -> when (i) { 0 -> Opener.open(f); 1 -> FileManagerScreen.locate(f); else -> { sel.clear(); sel.add(f.path); del() } } }
                    }
                }
            }
        }
    }
    private fun del() = Ui.confirm("删除 ${sel.size} 项？", if (Trash.enabled) "会先放进回收站。" else "删除后无法恢复。", "删除", danger = true) {
        Ui.task("正在删除…") { val s = sel.toSet(); io { list.filter { it.path in s }.forEach { Deleter.remove(it) } }; list = list.filter { it.path !in s }; sel.clear() }
    }
}

// ================================================================================================
// 图片归类（来自 Amaze File Utilities）：模糊、太暗、截图、表情包 / 贴纸、自拍 / 人像、合影
// ================================================================================================

class PhotoSortScreen(private val root: File) : Screen() {
    private var cats by mutableStateOf<Map<String, List<File>>?>(null)
    private var prog by mutableStateOf("")
    private val order = listOf("模糊", "太暗", "截图", "表情包 / 贴纸", "自拍 / 人像", "合影（3 人以上）")
    private val descs = mapOf("模糊" to "对焦失败、手抖拍糊的", "太暗" to "几乎看不清的暗照片", "截图" to "截屏文件夹里的", "表情包 / 贴纸" to "GIF、小尺寸 WebP 和聊天软件的表情",
        "自拍 / 人像" to "画面里有一张大脸", "合影（3 人以上）" to "检测到 3 张以上的脸")

    @Composable
    override fun Content() {
        LaunchedEffect(Unit) { if (cats == null) scan() }
        val c = cats
        Page("图片归类", root.path) { mod ->
            if (c == null) Loading("正在分析… $prog")
            else if (c.values.all { it.isEmpty() }) Centered("没找到可以归类的图片")
            else Column(Modifier.fillMaxSize().then(mod).verticalScroll(rememberScrollState())) {
                Text("在本机离线分析，不上传任何图片。人脸用的是系统自带的检测器，不识别是谁。", fontSize = 12.sp, color = C.Text3, modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp))
                CardGroup {
                    order.forEach { k -> val l = c[k].orEmpty(); if (l.isNotEmpty()) ArrowRow(k, descs[k] + " · " + FileOps.size(l.sumOf { it.length() }), trailingText = "${l.size}") { Nav.push(FileListScreen(k, l)) } }
                }
            }
        }
    }

    private fun scan() = Ui.scope.launch2 {
        cats = io {
            val out = order.associateWith { ArrayList<File>() }
            val imgs = ArrayList<File>()
            fun walk(d: File, depth: Int) {
                if (depth > 10) return
                (d.listFiles() ?: return).forEach { f ->
                    if (f.name.startsWith(".")) return@forEach
                    if (f.isDirectory) { if (!(depth == 0 && f.name == "Android")) walk(f, depth + 1) }
                    else if (FileTypes.kind(f.name) == Kind.Image) imgs += f
                }
            }
            walk(root, 0)
            imgs.forEachIndexed { i, f ->
                if (Thread.currentThread().isInterrupted) throw InterruptedException()
                prog = "${i + 1} / ${imgs.size}"
                val p = f.path.lowercase(); val e = FileTypes.ext(f.name)
                if (p.contains("screenshot") || p.contains("截屏") || p.contains("截图")) { out.getValue("截图") += f; return@forEachIndexed }
                val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                android.graphics.BitmapFactory.decodeFile(f.path, o)
                val w = o.outWidth; val h = o.outHeight
                if (w <= 0 || h <= 0) return@forEachIndexed
                val sticker = e == "gif" || (e == "webp" && maxOf(w, h) <= 512) || p.contains("sticker") || p.contains("emoji") || p.contains("表情") || (maxOf(w, h) <= 300 && f.length() < 200_000)
                if (sticker) { out.getValue("表情包 / 贴纸") += f; return@forEachIndexed }
                val scale = Integer.highestOneBit(maxOf(1, maxOf(w, h) / 480))
                val bmp = android.graphics.BitmapFactory.decodeFile(f.path, android.graphics.BitmapFactory.Options().apply { inSampleSize = scale; inPreferredConfig = android.graphics.Bitmap.Config.RGB_565 }) ?: return@forEachIndexed
                try {
                    val (lum, sharp) = analyse(bmp)
                    when {
                        lum < 28 -> out.getValue("太暗") += f
                        sharp < 45 -> out.getValue("模糊") += f
                        else -> {
                            val faces = faces(bmp)
                            if (faces.first >= 3) out.getValue("合影（3 人以上）") += f
                            else if (faces.first >= 1 && faces.second > 0.16f) out.getValue("自拍 / 人像") += f
                        }
                    }
                } finally { bmp.recycle() }
            }
            out
        }
    }

    /** Mean luminance and variance of the Laplacian (low = blurry) on a grey copy. */
    private fun analyse(b: android.graphics.Bitmap): Pair<Double, Double> {
        val w = b.width; val h = b.height
        val px = IntArray(w * h); b.getPixels(px, 0, w, 0, 0, w, h)
        val g = IntArray(w * h) { val c = px[it]; ((c shr 16 and 255) * 299 + (c shr 8 and 255) * 587 + (c and 255) * 114) / 1000 }
        val mean = g.average()
        var s = 0.0; var s2 = 0.0; var n = 0
        for (y in 1 until h - 1 step 2) for (x in 1 until w - 1 step 2) {
            val i = y * w + x
            val l = 4 * g[i] - g[i - 1] - g[i + 1] - g[i - w] - g[i + w]
            s += l; s2 += l.toDouble() * l; n++
        }
        if (n == 0) return mean to 1000.0
        val m = s / n
        return mean to (s2 / n - m * m)
    }

    /** android.media.FaceDetector (built in since API 1): number of faces and the biggest face's share of the width. */
    private fun faces(b: android.graphics.Bitmap): Pair<Int, Float> = try {
        val w = b.width and 1.inv(); val h = b.height
        val bb = if (w == b.width && b.config == android.graphics.Bitmap.Config.RGB_565) b else android.graphics.Bitmap.createBitmap(b, 0, 0, w, h).copy(android.graphics.Bitmap.Config.RGB_565, false)
        val arr = arrayOfNulls<android.media.FaceDetector.Face>(8)
        val n = android.media.FaceDetector(w, h, 8).findFaces(bb, arr)
        val biggest = (0 until n).maxOfOrNull { arr[it]!!.eyesDistance() * 2.4f / w } ?: 0f
        if (bb !== b) bb.recycle()
        n to biggest
    } catch (_: Throwable) { 0 to 0f }
}

// ================================================================================================
// 打印（来自 Fossify）：图片用 PrintHelper，PDF 直接交给系统打印，文本 / 网页经 WebView 排版
// ================================================================================================

object Printing {
    fun canPrint(f: File) = FileTypes.kind(f.name) in setOf(Kind.Image, Kind.Pdf, Kind.Text, Kind.Code, Kind.Html)

    fun print(f: File) {
        val a = MainActivity.activity() ?: return
        val pm = a.getSystemService(android.print.PrintManager::class.java) ?: run { Ui.toast("这台设备没有打印服务"); return }
        try {
            when (FileTypes.kind(f.name)) {
                Kind.Image -> {
                    val bmp = android.graphics.BitmapFactory.decodeFile(f.path, android.graphics.BitmapFactory.Options().apply {
                        inJustDecodeBounds = true; android.graphics.BitmapFactory.decodeFile(f.path, this)
                        inSampleSize = Integer.highestOneBit(maxOf(1, maxOf(outWidth, outHeight) / 3000)); inJustDecodeBounds = false
                    }) ?: throw java.io.IOException("图片读不出来")
                    androidx.print.PrintHelper(a).apply { scaleMode = androidx.print.PrintHelper.SCALE_MODE_FIT }.printBitmap(f.nameWithoutExtension, bmp)
                }
                Kind.Pdf -> pm.print(f.nameWithoutExtension, object : android.print.PrintDocumentAdapter() {
                    override fun onLayout(o: android.print.PrintAttributes?, n: android.print.PrintAttributes?, c: android.os.CancellationSignal?, cb: LayoutResultCallback, e: android.os.Bundle?) {
                        cb.onLayoutFinished(android.print.PrintDocumentInfo.Builder(f.name).setContentType(android.print.PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).build(), true)
                    }
                    override fun onWrite(pages: Array<out android.print.PageRange>?, d: android.os.ParcelFileDescriptor, c: android.os.CancellationSignal?, cb: WriteResultCallback) {
                        try { f.inputStream().use { i -> java.io.FileOutputStream(d.fileDescriptor).use { o -> i.copyTo(o) } }; cb.onWriteFinished(arrayOf(android.print.PageRange.ALL_PAGES)) }
                        catch (e: Exception) { cb.onWriteFailed(e.message) }
                    }
                }, null)
                else -> {
                    val wv = android.webkit.WebView(a)
                    wv.webViewClient = object : android.webkit.WebViewClient() {
                        override fun onPageFinished(view: android.webkit.WebView, url: String?) {
                            pm.print(f.nameWithoutExtension, view.createPrintDocumentAdapter(f.nameWithoutExtension), null)
                            held = view
                        }
                    }
                    if (FileTypes.kind(f.name) == Kind.Html) wv.loadDataWithBaseURL("file://" + f.parent + "/", f.readText(), "text/html", "utf-8", null)
                    else {
                        val t = android.text.Html.escapeHtml(f.readText().take(2_000_000))
                        wv.loadDataWithBaseURL(null, "<html><body style='font-family:monospace;font-size:10pt;white-space:pre-wrap'>$t</body></html>", "text/html", "utf-8", null)
                    }
                    held = wv
                }
            }
        } catch (e: Exception) { Ui.error(e) }
    }
    private var held: android.webkit.WebView? = null
}

// ================================================================================================
// 桌面快捷方式（来自 Fossify）：把文件夹 / 文件固定到桌面，点了直接在云匣里打开
// ================================================================================================

object Shortcuts {
    const val EXTRA = "io.github.zwsys.yunkit.OPEN_PATH"

    fun pin(f: File) {
        val ctx = YunKitApp.app
        if (!androidx.core.content.pm.ShortcutManagerCompat.isRequestPinShortcutSupported(ctx)) { Ui.toast("这个桌面不支持添加快捷方式"); return }
        val intent = android.content.Intent(ctx, MainActivity::class.java).setAction(android.content.Intent.ACTION_MAIN)
            .putExtra(EXTRA, f.absolutePath).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val icon = iconFor(f)
        val info = androidx.core.content.pm.ShortcutInfoCompat.Builder(ctx, "path:" + f.absolutePath.hashCode())
            .setShortLabel(f.name.ifEmpty { "/" }.take(24)).setLongLabel(f.absolutePath.take(60)).setIcon(icon).setIntent(intent).build()
        androidx.core.content.pm.ShortcutManagerCompat.requestPinShortcut(ctx, info, null)
        Ui.toast("已请求添加到桌面")
    }

    /** MT VIP「创建快捷方式时自定义图标」：自选底色 + 中间的小图标 + 名称。 */
    fun pinCustom(f: File, label: String, color: Int, glyph: String) {
        val ctx = YunKitApp.app
        if (!androidx.core.content.pm.ShortcutManagerCompat.isRequestPinShortcutSupported(ctx)) { Ui.toast("这个桌面不支持添加快捷方式"); return }
        val s = 288
        val bmp = android.graphics.Bitmap.createBitmap(s, s, android.graphics.Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(bmp)
        c.drawColor(color)
        val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { textSize = s * 0.34f; textAlign = android.graphics.Paint.Align.CENTER }
        val fm = p.fontMetrics
        c.drawText(glyph, s / 2f, s / 2f - (fm.ascent + fm.descent) / 2, p)
        val intent = android.content.Intent(ctx, MainActivity::class.java).setAction(android.content.Intent.ACTION_MAIN)
            .putExtra(EXTRA, f.absolutePath).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val info = androidx.core.content.pm.ShortcutInfoCompat.Builder(ctx, "path:" + f.absolutePath.hashCode() + ":" + System.currentTimeMillis())
            .setShortLabel(label.take(24)).setLongLabel(f.absolutePath.take(60))
            .setIcon(androidx.core.graphics.drawable.IconCompat.createWithAdaptiveBitmap(bmp)).setIntent(intent).build()
        androidx.core.content.pm.ShortcutManagerCompat.requestPinShortcut(ctx, info, null)
        Ui.toast("已请求添加到桌面")
    }

    private fun iconFor(f: File): androidx.core.graphics.drawable.IconCompat {
        val k = FileTypes.kind(f.name, f.isDirectory)
        val size = 192
        val bmp = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(bmp)
        val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        val col = io.github.zwsys.yunkit.ui.FileIcons.color(k)
        p.color = android.graphics.Color.WHITE; c.drawCircle(size / 2f, size / 2f, size / 2f, p)
        p.color = android.graphics.Color.argb(255, (col.red * 255).toInt(), (col.green * 255).toInt(), (col.blue * 255).toInt())
        if (k == Kind.Dir) {
            val r = android.graphics.RectF(size * 0.22f, size * 0.32f, size * 0.78f, size * 0.72f)
            c.drawRoundRect(r, 14f, 14f, p)
            c.drawRoundRect(android.graphics.RectF(size * 0.22f, size * 0.26f, size * 0.46f, size * 0.38f), 10f, 10f, p)
        } else {
            c.drawRoundRect(android.graphics.RectF(size * 0.3f, size * 0.22f, size * 0.7f, size * 0.78f), 14f, 14f, p)
            p.color = android.graphics.Color.WHITE; p.textSize = size * 0.16f; p.textAlign = android.graphics.Paint.Align.CENTER; p.isFakeBoldText = true
            c.drawText(FileTypes.ext(f.name).take(4).uppercase(), size / 2f, size * 0.56f, p)
        }
        return androidx.core.graphics.drawable.IconCompat.createWithAdaptiveBitmap(padForAdaptive(bmp))
    }

    private fun padForAdaptive(b: android.graphics.Bitmap): android.graphics.Bitmap {
        val s = (b.width * 1.5f).toInt()
        val out = android.graphics.Bitmap.createBitmap(s, s, android.graphics.Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(out); c.drawColor(android.graphics.Color.WHITE)
        c.drawBitmap(b, (s - b.width) / 2f, (s - b.height) / 2f, null)
        return out
    }

    /** Called by MainActivity for a shortcut tap. */
    fun handle(path: String) {
        val f = File(path)
        if (!f.exists()) { Ui.toast("找不到：$path"); return }
        if (f.isDirectory) FileManagerScreen.locate(f) else { FileManagerScreen.locate(f); Opener.open(f) }
    }
}

// ================================================================================================
// 最近访问（来自 Amaze）：进过的文件夹和打开过的文件
// ================================================================================================

object History {
    private const val MAX = 60
    fun dirs(): List<String> = Prefs.getString("hist.dirs")?.split('\n')?.filter { it.isNotBlank() } ?: emptyList()
    fun files(): List<String> = Prefs.getString("hist.files")?.split('\n')?.filter { it.isNotBlank() } ?: emptyList()
    var on: Boolean
        get() = Prefs.getBool("hist.on", true)
        set(v) = Prefs.putBool("hist.on", v)
    fun visitDir(p: String) { if (on) Prefs.putString("hist.dirs", (listOf(p) + dirs().filter { it != p }).take(MAX).joinToString("\n")) }
    fun openFile(p: String) {
        if (!on || p.startsWith(YunKitApp.app.cacheDir.path) || p.startsWith(YunKitApp.app.filesDir.parent ?: "/data/")) return
        Prefs.putString("hist.files", (listOf(p) + files().filter { it != p }).take(MAX).joinToString("\n"))
    }
    fun clear() { Prefs.putString("hist.dirs", null); Prefs.putString("hist.files", null) }
}

class HistoryScreen(private val fm: FileManagerScreen?) : Screen() {
    private var tab by mutableStateOf(0)
    private var gen by mutableStateOf(0)
    @Composable
    override fun Content() {
        @Suppress("UNUSED_VARIABLE") val g = gen
        val list = (if (tab == 0) History.files() else History.dirs()).map { File(it) }
        Page("最近访问", actions = {
            IconBtn(Ic.Delete, "清空", { Ui.confirm("清空最近访问？", "只清除记录，不删除文件。", "清空") { History.clear(); gen++ } })
            IconBtn(Ic.Settings, "设置", { History.on = !History.on; Ui.toast(if (History.on) "已开启记录" else "已关闭记录（不再记下访问过的位置）"); gen++ })
        }) { mod ->
            Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) { Chip("文件", tab == 0) { tab = 0 }; Chip("文件夹", tab == 1) { tab = 1 } }
            Line()
            if (!History.on) Text("记录已关闭，点右上角 ⚙ 打开", fontSize = 12.sp, color = C.Text3, modifier = Modifier.padding(16.dp))
            if (list.isEmpty()) Centered("还没有记录")
            else LazyColumn(Modifier.fillMaxSize().then(mod)) {
                items(list, key = { it.path }) { f ->
                    ListRow(f.name.ifEmpty { f.path }, f.parent ?: "", leading = { FileIcon(FileTypes.kind(f.name, tab == 1), if (tab == 0) f else null, 28.dp) }) {
                        if (!f.exists()) { Ui.toast("已不存在"); return@ListRow }
                        if (tab == 1) { Nav.pop(); FileManagerScreen.locate(f) } else Opener.open(f)
                    }
                }
            }
        }
    }
}
