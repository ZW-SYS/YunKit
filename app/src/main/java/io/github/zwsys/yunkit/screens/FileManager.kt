package io.github.zwsys.yunkit.screens

import android.os.Build
import android.os.Environment
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.zwsys.yunkit.fs.FileOps
import io.github.zwsys.yunkit.fs.FileTypes
import io.github.zwsys.yunkit.fs.Kind
import io.github.zwsys.yunkit.fs.Loc
import io.github.zwsys.yunkit.fs.Node
import io.github.zwsys.yunkit.fs.Prefs
import io.github.zwsys.yunkit.fs.Vfs
import io.github.zwsys.yunkit.ui.BottomAction
import io.github.zwsys.yunkit.ui.C
import io.github.zwsys.yunkit.ui.Centered
import io.github.zwsys.yunkit.ui.Chip
import io.github.zwsys.yunkit.ui.FileIcon
import io.github.zwsys.yunkit.ui.FileIcons
import io.github.zwsys.yunkit.ui.Ic
import io.github.zwsys.yunkit.ui.IconBtn
import io.github.zwsys.yunkit.ui.Line
import io.github.zwsys.yunkit.ui.ListRow
import io.github.zwsys.yunkit.ui.Loading
import io.github.zwsys.yunkit.ui.Nav
import io.github.zwsys.yunkit.ui.PrimaryButton
import io.github.zwsys.yunkit.ui.Screen
import io.github.zwsys.yunkit.ui.Ui
import io.github.zwsys.yunkit.ui.io
import kotlinx.coroutines.launch
import java.io.File

val storageRoot: File get() = Environment.getExternalStorageDirectory()

fun hasStorageAccess(): Boolean = if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager()
else androidx.core.content.ContextCompat.checkSelfPermission(io.github.zwsys.yunkit.YunKitApp.app, android.Manifest.permission.WRITE_EXTERNAL_STORAGE) == android.content.pm.PackageManager.PERMISSION_GRANTED

/** One of the two panes. */
class Pane(val id: Int) {
    var loc by mutableStateOf<Loc>(Loc.Local(Prefs.lastPath(id)?.let { File(it) }?.takeIf { it.isDirectory } ?: storageRoot))
    var items by mutableStateOf<List<Node>>(emptyList())
    var loading by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    val selected = mutableStateListOf<String>()
    var filter by mutableStateOf("")
    var filterRegex by mutableStateOf(false)
    val list = LazyListState()
    private val scrollMemory = HashMap<String, Int>()
    private var gen = 0

    val selecting get() = selected.isNotEmpty()

    fun visible(): List<Node> {
        if (filter.isEmpty()) return items
        val re = if (filterRegex) try { Regex(filter, RegexOption.IGNORE_CASE) } catch (_: Exception) { null } else null
        return items.filter { if (filterRegex) re?.containsMatchIn(it.name) ?: false else it.name.contains(filter, true) }
    }

    fun selectedNodes(): List<Node> = items.filter { it.name in selected }

    fun go(l: Loc) {
        scrollMemory[loc.display] = list.firstVisibleItemIndex
        loc = l; selected.clear(); filter = ""
        if (l is Loc.Local) Prefs.setLastPath(id, l.dir.path)
        refresh(restoreScroll = true)
    }

    fun refresh(restoreScroll: Boolean = false) {
        val my = ++gen
        loading = true; error = null
        Ui.scope.launch {
            try {
                val r = io { Vfs.sort(Vfs.list(loc, Prefs.showHidden), Prefs.sort) }
                if (my != gen) return@launch
                items = r
                selected.retainAll(r.map { it.name }.toSet())
                if (restoreScroll) list.scrollToItem(scrollMemory[loc.display] ?: 0)
            } catch (e: Throwable) {
                if (my == gen) { items = emptyList(); error = Ui.errText(e) }
            } finally { if (my == gen) loading = false }
        }
    }

    fun up(): Boolean {
        val p = loc.parent() ?: return false
        go(p); return true
    }
}


class FileManagerScreen : Screen() {
    val panes = listOf(Pane(0), Pane(1))
    var active by mutableStateOf(0)
    private var showFilter by mutableStateOf(false)
    private var started = false
    val cur get() = panes[active]
    val other get() = panes[1 - active]

    private var permOk by mutableStateOf(hasStorageAccess())

    override fun onResume() {
        val now = hasStorageAccess()
        if (now != permOk) permOk = now
        if (started) panes.forEach { it.refresh() }
    }

    override fun onBack(): Boolean {
        val p = cur
        if (p.selecting) { p.selected.clear(); return true }
        if (showFilter || p.filter.isNotEmpty()) { showFilter = false; p.filter = ""; return true }
        val l = p.loc
        if (l is Loc.InZip) { p.up(); return true }
        if (l is Loc.Local && l.dir.canonicalPath != storageRoot.canonicalPath && l.dir.parentFile != null) { p.up(); return true }
        return false
    }

    @Composable
    override fun Content() {
        LaunchedEffect(Unit) { if (!started) { started = true; panes.forEach { it.refresh() } } }
        Column(Modifier.fillMaxSize().background(Color.White)) {
            Header()
            if (!permOk) PermissionBanner()
            // MT-style: both panes always side by side, at every width (phone portrait included).
            // Tapping anywhere in a pane focuses it; tapping a row focuses that pane *and* acts on the row.
            Row(Modifier.weight(1f).fillMaxWidth()) {
                for (i in 0..1) {
                    Box(Modifier.weight(1f).fillMaxHeight().background(if (i == active) Color.White else PaneInactive)
                        .clickable(enabled = active != i) { active = i }) { PaneView(panes[i], i) }
                    if (i == 0) Box(Modifier.width(0.8.dp).fillMaxHeight().background(C.Line))
                }
            }
            if (cur.selecting) SelectionBar() else NormalBar()
        }
    }

    @Composable
    private fun Header() {
        Row(Modifier.fillMaxWidth().height(56.dp).padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (cur.selecting) {
                IconBtn(Ic.Close, "退出多选", { cur.selected.clear() })
                Text("已选 ${cur.selected.size} 项", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            } else {
                Text("云匣", style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold), modifier = Modifier.weight(1f))
                IconBtn(Ic.Filter, "过滤", { showFilter = !showFilter; if (!showFilter) cur.filter = "" }, tint = if (showFilter) C.Blue else C.Text)
                IconBtn(Ic.Search, "搜索", { searchHere() })
                IconBtn(Ic.Bookmark, "书签", { bookmarks() })
                IconBtn(Ic.More, "更多", { moreMenu() })
            }
        }
        if (showFilter) Column(Modifier.fillMaxWidth().background(C.Fill).padding(horizontal = 12.dp, vertical = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SmallField(cur.filter, { cur.filter = it }, if (cur.filterRegex) "正则过滤（不区分大小写）" else "按名称过滤", Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                Chip("正则", cur.filterRegex) { cur.filterRegex = !cur.filterRegex }
            }
        }
    }

    @Composable
    private fun PermissionBanner() {
        Column(Modifier.fillMaxWidth().background(C.BlueSoft).padding(16.dp)) {
            Text("需要「所有文件访问权限」才能管理存储中的文件。", style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(8.dp))
            PrimaryButton("去授权") { io.github.zwsys.yunkit.MainActivity.requestStorage() }
        }
    }

    @Composable
    private fun PaneView(p: Pane, index: Int) {
        Column(Modifier.fillMaxSize()) {
            // path bar (per pane; the active pane's bar is highlighted)
            val on = index == active
            Row(Modifier.fillMaxWidth().height(36.dp).background(if (on) C.BlueSoft else PaneInactive).padding(end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(36.dp).clickable(enabled = p.loc.parent() != null) { active = index; p.up() }, contentAlignment = Alignment.Center) {
                    Icon(Ic.Up, "上级", tint = if (p.loc.parent() == null) C.Text3 else if (on) C.Blue else C.Text2, modifier = Modifier.size(18.dp))
                }
                Text(p.loc.display, fontSize = 11.sp, color = if (on) C.Blue else C.Text2, maxLines = 1,
                    fontWeight = if (on) FontWeight.Medium else FontWeight.Normal,
                    modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState(Int.MAX_VALUE)))
                if (p.loading && p.items.isNotEmpty()) Text("…", fontSize = 11.sp, color = C.Text3)
            }
            Line()
            val vis = p.visible()
            when {
                p.loading && p.items.isEmpty() -> Loading()
                p.error != null -> Centered("无法打开", p.error) {
                    Spacer(Modifier.height(12.dp))
                    PrimaryButton("返回上级") { p.up() }
                }
                vis.isEmpty() -> Centered(if (p.filter.isNotEmpty()) "没有匹配的文件" else "空文件夹")
                else -> LazyColumn(state = p.list, modifier = Modifier.fillMaxSize()) {
                    items(vis, key = { it.name }) { n -> NodeRow(p, index, n) }
                }
            }
        }
    }

    @OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
    @Composable
    private fun NodeRow(p: Pane, index: Int, n: Node) {
        val sel = n.name in p.selected
        val sub = if (n.isDir) (if (n.childCount >= 0) "${n.childCount} 项" else "文件夹") + (if (n.mtime > 0) " · " + FileOps.date(n.mtime) else "")
        else FileOps.size(n.size) + (if (n.mtime > 0) " · " + FileOps.date(n.mtime) else "")
        val bg = when { sel -> C.BlueSoft; index == active -> Color.White; else -> PaneInactive }
        Row(
            Modifier.fillMaxWidth().background(bg)
                .combinedClickable(
                    onClick = {
                        active = index
                        if (p.selecting) { if (sel) p.selected.remove(n.name) else p.selected.add(n.name) }
                        else open(p, n)
                    },
                    onLongClick = { active = index; if (sel) p.selected.remove(n.name) else p.selected.add(n.name) },
                )
                .padding(horizontal = 8.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FileIcon(n.kind, if (n.kind == Kind.Apk) n.file else null, 24.dp, stamp = n.mtime xor n.size)
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(n.name, fontSize = 13.sp, lineHeight = 16.sp, color = C.Text, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                Text(sub, fontSize = 10.sp, lineHeight = 13.sp, color = C.Text3, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }

    @Composable
    private fun NormalBar() {
        Column {
            Line()
            Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(vertical = 2.dp), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceEvenly) {
                BottomAction(Ic.Home, "主目录") { cur.go(Loc.Local(storageRoot)) }
                BottomAction(Ic.Plus, "新建") { newItem() }
                BottomAction(Ic.SelectAll, "全选") { cur.selected.addAll(cur.visible().map { it.name }); if (cur.items.isEmpty()) Ui.toast("当前目录为空") }
                BottomAction(Ic.Settings, "工具") { Nav.push(ToolsScreen(this@FileManagerScreen)) }
                BottomAction(Ic.Pane, "另一窗格") { active = 1 - active }
            }
        }
    }

    @Composable
    private fun SelectionBar() {
        val p = cur
        Column {
            Line()
            Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(vertical = 2.dp), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceEvenly) {
                BottomAction(Ic.SelectAll, "全选") { p.selected.clear(); p.selected.addAll(p.visible().map { it.name }) }
                BottomAction(Ic.Invert, "反选") { val all = p.visible().map { it.name }; val now = p.selected.toSet(); p.selected.clear(); p.selected.addAll(all.filter { it !in now }) }
                BottomAction(Ic.Filter, "按类型") { selectByType(p) }
                BottomAction(Ic.Copy, "复制") { transfer(move = false) }
                BottomAction(Ic.Move, "移动") { transfer(move = true) }
                BottomAction(Ic.Delete, "删除") { deleteSelected() }
                BottomAction(Ic.More, "更多") { selectionMore() }
            }
        }
    }

    // ---- actions --------------------------------------------------------------------------------

    private fun selectByType(p: Pane) {
        val exts = p.visible().map { if (it.isDir) "文件夹" else FileTypes.ext(it.name).ifEmpty { "(无扩展名)" } }.distinct().sorted()
        Ui.choose("选择类型", exts) { i ->
            val e = exts[i]
            p.selected.clear()
            p.selected.addAll(p.visible().filter { (if (it.isDir) "文件夹" else FileTypes.ext(it.name).ifEmpty { "(无扩展名)" }) == e }.map { it.name })
        }
    }

    private fun transfer(move: Boolean) {
        val src = cur; val dst = other
        val nodes = src.selectedNodes()
        if (nodes.isEmpty()) return
        val verb = if (move) "移动" else "复制"
        Ui.confirm("$verb ${nodes.size} 项", "到另一窗格：\n${dst.loc.display}", verb) {
            Ui.task("正在$verb…") {
                io { transferNodes(src.loc, nodes, dst.loc, move) }
                src.selected.clear(); src.refresh(); dst.refresh()
                Ui.toast("已$verb ${nodes.size} 项")
            }
        }
    }

    private fun transferNodes(from: Loc, nodes: List<Node>, to: Loc, move: Boolean) {
        val step: (String) -> Unit = { Ui.progress(it) }
        when {
            from is Loc.Local && to is Loc.Local -> nodes.forEach { if (move) FileOps.move(it.file!!, to.dir, step) else FileOps.copy(it.file!!, to.dir, step) }
            from is Loc.Local && to is Loc.InZip -> {
                Vfs.addToZip(to, nodes.map { it.file!! }, step)
                if (move) nodes.forEach { FileOps.delete(it.file!!) }
            }
            from is Loc.InZip && to is Loc.Local -> {
                Vfs.extract(from, nodes, to.dir, step)
                if (move) Vfs.deleteInZip(from, nodes)
            }
            from is Loc.InZip && to is Loc.InZip -> {
                val tmp = File(FileOps.cacheDir("xfer"), System.nanoTime().toString())
                try {
                    Vfs.extract(from, nodes, tmp, step)
                    Vfs.addToZip(to, tmp.listFiles()!!.toList(), step)
                    if (move) Vfs.deleteInZip(from, nodes)
                } finally { tmp.deleteRecursively() }
            }
        }
    }

    private fun deleteSelected() {
        val p = cur
        val nodes = p.selectedNodes()
        if (nodes.isEmpty()) return
        Ui.confirm("删除 ${nodes.size} 项？", nodes.take(6).joinToString("\n") { it.name } + (if (nodes.size > 6) "\n…" else "") + "\n\n删除后无法恢复。", "删除", danger = true) {
            Ui.task("正在删除…") {
                io {
                    when (val l = p.loc) {
                        is Loc.Local -> nodes.forEach { Ui.progress(it.name); FileOps.delete(it.file!!) }
                        is Loc.InZip -> Vfs.deleteInZip(l, nodes)
                    }
                }
                p.selected.clear(); p.refresh()
            }
        }
    }

    private fun selectionMore() {
        val p = cur
        val nodes = p.selectedNodes()
        val one = nodes.singleOrNull()
        val opts = buildList {
            if (one != null) { add("重命名"); add("属性") }
            if (p.loc is Loc.Local && nodes.isNotEmpty()) add("压缩为 ZIP")
            if (p.loc is Loc.InZip) add("解压到另一窗格")
            if (one != null && !one.isDir) add("用文本编辑器打开")
            if (one != null && one.isDir && p.loc is Loc.Local) add("添加到书签")
        }
        Ui.choose("更多操作", opts) { i ->
            when (opts[i]) {
                "重命名" -> rename(p, one!!)
                "属性" -> properties(p, one!!)
                "压缩为 ZIP" -> zipSelected(p, nodes)
                "解压到另一窗格" -> transfer(false)
                "用文本编辑器打开" -> withLocal(p, one!!) { f, putBack -> Opener.text(f, one.name, putBack) }
                "添加到书签" -> { Prefs.toggleBookmark(one!!.file!!.path); Ui.toast("已添加书签") }
            }
        }
    }

    private fun zipSelected(p: Pane, nodes: List<Node>) {
        val dir = (p.loc as Loc.Local).dir
        val def = (if (nodes.size == 1) nodes[0].name.substringBeforeLast('.') else dir.name) + ".zip"
        Ui.input("压缩为", def) { name ->
            Ui.task("正在压缩…") {
                io {
                    val out = FileOps.unique(dir, FileOps.validName(name))
                    Vfs.addToZip(Loc.InZip(out, "", p.loc), nodes.map { it.file!! }) { Ui.progress(it) }
                }
                p.selected.clear(); p.refresh()
            }
        }
    }

    private fun rename(p: Pane, n: Node) = Ui.input("重命名", n.name) { name ->
        Ui.task("正在重命名…") {
            io { when (val l = p.loc) { is Loc.Local -> FileOps.rename(n.file!!, name); is Loc.InZip -> Vfs.renameInZip(l, n, name) } }
            p.selected.clear(); p.refresh()
        }
    }

    private fun properties(p: Pane, n: Node) {
        Ui.task("正在读取属性…") {
            val text = io {
                buildString {
                    appendLine("名称：${n.name}")
                    when (val l = p.loc) {
                        is Loc.Local -> {
                            val f = n.file!!
                            appendLine("路径：${f.path}")
                            appendLine("大小：${FileOps.size(FileOps.dirSize(f))}" + if (f.isDirectory) "" else "（${f.length()} 字节）")
                            appendLine("修改时间：${FileOps.date(f.lastModified())}")
                            appendLine("权限：" + (if (f.canRead()) "r" else "-") + (if (f.canWrite()) "w" else "-") + (if (f.canExecute()) "x" else "-"))
                            if (f.isFile && f.length() < 512L * 1024 * 1024) {
                                appendLine("MD5：${FileOps.hash(f, "MD5")}")
                                appendLine("SHA-1：${FileOps.hash(f, "SHA-1")}")
                                append("SHA-256：${FileOps.hash(f, "SHA-256")}")
                            }
                        }
                        is Loc.InZip -> {
                            appendLine("位置：${l.archive.path}!/${n.entry}")
                            if (!n.isDir) {
                                val e = io.github.zwsys.yunkit.fs.ZipIndex.read(l.archive).byName[n.entry]
                                if (e != null) {
                                    appendLine("原始大小：${FileOps.size(e.usize)}")
                                    appendLine("压缩后：${FileOps.size(e.csize)}（${if (e.method == 0) "存储" else "Deflate"}）")
                                    appendLine("CRC32：%08x".format(e.crc))
                                    append("修改时间：${FileOps.date(e.mtime)}")
                                }
                            }
                        }
                    }
                }
            }
            Ui.message("属性", text)
        }
    }

    private fun newItem() {
        val p = cur
        Ui.choose("新建", listOf("文件夹", "文件")) { i ->
            Ui.input(if (i == 0) "新建文件夹" else "新建文件", if (i == 0) "新建文件夹" else "新建文件.txt") { name ->
                Ui.task("正在创建…") {
                    io {
                        when (val l = p.loc) {
                            is Loc.Local -> {
                                val f = File(l.dir, FileOps.validName(name))
                                if (f.exists()) throw java.io.IOException("已存在：${f.name}")
                                val ok = if (i == 0) f.mkdirs() else f.createNewFile()
                                if (!ok) throw java.io.IOException("创建失败（没有写入权限？）")
                            }
                            is Loc.InZip -> if (i == 0) Vfs.mkdirInZip(l, name) else Vfs.newFileInZip(l, name)
                        }
                    }
                    p.refresh()
                }
            }
        }
    }

    fun bookmarks() {
        val quick = listOf("内部存储" to storageRoot.path,
            "下载" to File(storageRoot, "Download").path,
            "根目录 /" to "/")
        val bms = Prefs.bookmarks
        val l = cur.loc
        val curPath = (l as? Loc.Local)?.dir?.path
        val opts = quick.map { "${it.first}  ${it.second}" } + bms.map { "★ $it" } +
            listOfNotNull(curPath?.let { if (it in bms) "移除当前目录书签" else "将当前目录加入书签" })
        Ui.choose("书签", opts) { i ->
            when {
                i < quick.size -> cur.go(Loc.Local(File(quick[i].second)))
                i < quick.size + bms.size -> cur.go(Loc.Local(File(bms[i - quick.size])))
                else -> { val added = Prefs.toggleBookmark(curPath!!); Ui.toast(if (added) "已添加书签" else "已移除书签") }
            }
        }
    }

    private fun searchHere() {
        val l = cur.loc
        if (l !is Loc.Local) { showFilter = true; return }
        Nav.push(SearchScreen(l.dir) { dir -> cur.go(Loc.Local(dir)) })
    }

    private fun moreMenu() {
        val sorts = listOf("名称", "时间", "大小", "类型")
        val opts = listOf("刷新", if (Prefs.showHidden) "隐藏隐藏文件" else "显示隐藏文件", "排序：${sorts[Prefs.sort]}", "两个窗格打开同一目录", "关于云匣")
        Ui.choose("更多", opts) { i ->
            when (i) {
                0 -> cur.refresh()
                1 -> { Prefs.showHidden = !Prefs.showHidden; panes.forEach { it.refresh() } }
                2 -> Ui.choose("排序方式", sorts) { s -> Prefs.sort = s; panes.forEach { it.refresh() } }
                3 -> other.go(cur.loc)
                4 -> Nav.push(AboutScreen())
            }
        }
    }

    // ---- opening --------------------------------------------------------------------------------

    /** Gives the callback a real file; for archive entries also a "put back" function for edits. */
    private fun withLocal(p: Pane, n: Node, block: (File, (suspend (File) -> Unit)?) -> Unit) {
        when (val l = p.loc) {
            is Loc.Local -> block(n.file!!, null)
            is Loc.InZip -> Ui.task("正在解压…") {
                val f = io { Vfs.materialize(l, n) }
                block(f) { edited -> io { Vfs.putBack(l.archive, n.entry!!, edited) }; p.refresh() }
            }
        }
    }

    private fun open(p: Pane, n: Node) {
        val l = p.loc
        if (n.isDir) {
            when (l) {
                is Loc.Local -> p.go(Loc.Local(n.file!!))
                is Loc.InZip -> p.go(Loc.InZip(l.archive, n.entry!!, l.back))
            }
            return
        }
        if (l is Loc.Local && FileTypes.kind(n.name) == Kind.Archive && FileTypes.isBrowsableArchive(n.name)) { p.go(Loc.InZip(n.file!!, "", l)); return }
        withLocal(p, n) { f, putBack ->
            Opener.open(f, n.name, putBack, browse = { file -> p.go(Loc.InZip(file, "", p.loc)) })
        }
    }

    companion object {
        fun iconFor(k: Kind) = FileIcons.icon(k)
        /** Faint fill for the inactive pane (MT-style focus cue). */
        val PaneInactive = Color(0xFFF7F8FA)
    }
}

/** Decides what to do with a file by type. Shared by the file manager and search results. */
object Opener {
    fun open(f: File, name: String = f.name, putBack: (suspend (File) -> Unit)? = null, browse: ((File) -> Unit)? = null) {
        when (FileTypes.kind(name)) {
            Kind.Apk -> apkMenu(f, browse)
            Kind.Archive -> when {
                !FileTypes.isBrowsableArchive(name) -> other(f, name, putBack)
                browse != null -> browse(f)
                else -> Ui.toast("请在文件管理中打开压缩包")
            }
            Kind.Dex -> Nav.push(DexClassesScreen(f))
            Kind.Image -> Nav.push(ImageScreen(f, name))
            Kind.Text, Kind.Code, Kind.Html -> text(f, name, putBack)
            Kind.Video, Kind.Audio, Kind.Pdf, Kind.Font -> Ui.choose(name, listOf("用其他应用打开", "作为文本打开")) { i ->
                if (i == 0) io.github.zwsys.yunkit.MainActivity.openExternal(f) else text(f, name, putBack)
            }
            Kind.Keystore -> Ui.message("密钥库", "可在「工具 → APK 签名」中选择此文件作为签名密钥库。")
            else -> other(f, name, putBack)
        }
    }

    fun text(f: File, name: String, putBack: (suspend (File) -> Unit)?) {
        // Binary XML (e.g. AndroidManifest.xml from an APK) is decoded read-only.
        val head = try { f.inputStream().use { val b = ByteArray(8); val r = it.read(b); b.copyOf(maxOf(r, 0)) } } catch (_: Exception) { ByteArray(0) }
        if (io.github.zwsys.yunkit.apk.Axml.isBinaryXml(head)) {
            Nav.push(readOnlyText(name, "二进制 XML（只读解码）", io.github.zwsys.yunkit.ui.Lang.Xml) { io { io.github.zwsys.yunkit.apk.Axml.decode(f.readBytes()) } })
            return
        }
        Nav.push(TextEditorScreen.forFile(f, name, f.parent, onSaved = putBack))
    }

    private fun other(f: File, name: String, putBack: (suspend (File) -> Unit)?) {
        Ui.choose(name, listOf("作为文本打开", "作为图片打开", "作为压缩包浏览", "用其他应用打开")) { i ->
            when (i) {
                0 -> text(f, name, putBack)
                1 -> Nav.push(ImageScreen(f, name))
                2 -> Ui.toast("请把文件扩展名改为 .zip 后在文件管理中打开")
                3 -> io.github.zwsys.yunkit.MainActivity.openExternal(f)
            }
        }
    }

    fun apkMenu(f: File, browse: ((File) -> Unit)?) {
        val opts = listOfNotNull("APK 信息", if (browse != null) "浏览内容" else null, "Dex 编辑", "签名", "Zipalign 对齐", "安装")
        Ui.choose(f.name, opts) { i ->
            when (opts[i]) {
                "APK 信息" -> Nav.push(ApkInfoScreen(f))
                "浏览内容" -> browse?.invoke(f)
                "Dex 编辑" -> DexClassesScreen.openApk(f)
                "签名" -> Nav.push(SignScreen(f))
                "Zipalign 对齐" -> ApkTools.zipalign(f)
                "安装" -> io.github.zwsys.yunkit.MainActivity.install(f)
            }
        }
    }
}

