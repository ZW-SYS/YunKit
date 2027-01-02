package io.github.zwsys.yunkit.screens

import android.os.Build
import android.os.Environment
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.border
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import io.github.zwsys.yunkit.ui.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.animation.togetherWith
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
import io.github.zwsys.yunkit.priv.Elevated
import io.github.zwsys.yunkit.ui.BottomBar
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
    /** True when the current folder was listed through the Shizuku / root shell (read-only view). */
    var elevatedView by mutableStateOf(false)
    /** List the current folder through the elevated shell even if the normal listing works. */
    var forceElevated = false
    /** Name to highlight + scroll to after the next listing (「定位」). */
    var highlight by mutableStateOf<String?>(null)
    /** "已用 / 总容量" of the volume holding the current folder. */
    var storage by mutableStateOf("")
    private val scrollMemory = HashMap<String, Int>()
    private var gen = 0

    val selecting get() = selected.isNotEmpty()

    fun visible(): List<Node> {
        if (filter.isEmpty()) return items
        val re = if (filterRegex) try { Regex(filter, RegexOption.IGNORE_CASE) } catch (_: Exception) { null } else null
        return items.filter { if (filterRegex) re?.containsMatchIn(it.name) ?: false else it.name.contains(filter, true) }
    }

    fun selectedNodes(): List<Node> = items.filter { it.name in selected }

    /** Bumped on every folder change so the list replays its enter animation; +1 = deeper, -1 = up. */
    var navGen by mutableStateOf(0)
    var navDir = 1f

    val back = ArrayList<Loc>()
    val fwd = ArrayList<Loc>()

    /** 1.5.0 多标签页（Amaze）：每个窗格可以开几个标签，各记各的位置。 */
    val tabs = mutableStateListOf<Loc>().also { it += loc }
    var tab by mutableStateOf(0)
    fun newTab(l: Loc = loc) { tabs[tab] = loc; tabs += l; tab = tabs.lastIndex; go(l, record = false) }
    fun switchTab(i: Int) { if (i == tab || i !in tabs.indices) return; tabs[tab] = loc; tab = i; back.clear(); fwd.clear(); go(tabs[i], record = false) }
    fun closeTab(i: Int) {
        if (tabs.size <= 1) return
        tabs[tab] = loc
        tabs.removeAt(i)
        if (tab >= tabs.size || i < tab) tab = (tab - (if (i < tab) 1 else 0)).coerceIn(0, tabs.lastIndex)
        go(tabs[tab], record = false)
    }
    var histGen by mutableStateOf(0)

    fun goBack(): Boolean { val l = back.removeLastOrNull() ?: return false; fwd += loc; go(l, record = false); return true }
    fun goForward(): Boolean { val l = fwd.removeLastOrNull() ?: return false; back += loc; go(l, record = false); return true }

    fun go(l: Loc, record: Boolean = true) {
        if (record && l.display != loc.display) { back += loc; if (back.size > 100) back.removeAt(0); fwd.clear() }
        histGen++
        navDir = if (l.display.length >= loc.display.length) 1f else -1f
        navGen++
        scrollMemory[loc.display] = list.firstVisibleItemIndex
        loc = l; selected.clear(); filter = ""; forceElevated = false; highlight = null
        if (tab in tabs.indices) tabs[tab] = l
        if (l is Loc.Local) { Prefs.setLastPath(id, l.dir.path); History.visitDir(l.dir.path) }
        refresh(restoreScroll = true)
    }

    fun refresh(restoreScroll: Boolean = false) {
        val my = ++gen
        loading = true; error = null
        Ui.scope.launch {
            try {
                val l = loc
                var elev = false
                val r = io {
                    Elevated.restore()
                    val unreadable = l is Loc.Local && (!l.dir.canRead() || l.dir.list() == null)
                    val raw = if (l is Loc.Local && (forceElevated || unreadable) && Elevated.ready) { elev = true; Elevated.list(l.dir.path, Prefs.showHidden) }
                    else try { Vfs.list(l, Prefs.showHidden) } catch (e: Throwable) {
                        // A folder the app may not read (/data, /data/data/…): fall back to the elevated shell
                        // only when the user has already authorised Shizuku / root.
                        if (l is Loc.Local && Elevated.ready) { elev = true; Elevated.list(l.dir.path, Prefs.showHidden) } else throw e
                    }
                    Vfs.sort(raw, Prefs.sortFor((l as? Loc.Local)?.dir?.path))
                }
                val st = io { if (l is Loc.Local) storageOf(l.dir) else "" }
                if (my != gen) return@launch
                items = r; elevatedView = elev; storage = st
                selected.retainAll(r.map { it.name }.toSet())
                val h = highlight
                if (h != null) { val i = visible().indexOfFirst { it.name == h }; if (i >= 0) list.scrollToItem((i - 3).coerceAtLeast(0)) }
                else if (restoreScroll) list.scrollToItem(scrollMemory[loc.display] ?: 0)
            } catch (e: Throwable) {
                if (my == gen) { items = emptyList(); elevatedView = false; error = Ui.errText(e) }
            } finally { if (my == gen) loading = false }
        }
    }

    private fun storageOf(dir: File): String = try {
        val st = android.os.StatFs(dir.path)
        val total = st.blockCountLong * st.blockSizeLong
        val free = st.availableBlocksLong * st.blockSizeLong
        if (total <= 0) "" else "${FileOps.size(total - free)}/${FileOps.size(total)}"
    } catch (_: Throwable) { "" }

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

    fun changeLayout(v: Boolean) { Prefs.split = v; split = v; Ui.scope.launch { peek.snapTo(active.toFloat()) } }

    override fun onResume() {
        val now = hasStorageAccess()
        if (now != permOk) permOk = now
        if (started) panes.forEach { it.refresh() }
    }

    override fun onBack(): Boolean {
        val p = cur
        if (menuOpen) { menuOpen = false; return true }
        if (drawer) { drawer = false; return true }
        if (p.selecting) { p.selected.clear(); return true }
        if (showFilter || p.filter.isNotEmpty()) { showFilter = false; p.filter = ""; return true }
        val l = p.loc
        if (l is Loc.InZip) { p.up(); return true }
        if (l is Loc.Local && l.dir.canonicalPath != storageRoot.canonicalPath && l.dir.parentFile != null) { p.up(); return true }
        return false
    }

    private var drawer by mutableStateOf(false)
    private var split by mutableStateOf(Prefs.split)
    /** 0 = left pane in view, 1 = right pane in view (single-pane layout). */
    private val peek = androidx.compose.animation.core.Animatable(0f)

    /** Composition scope: animations need its frame clock (Ui.scope has none → crash on ⇄ in 1.3.0). */
    private var animScope: kotlinx.coroutines.CoroutineScope? = null

    private fun focus(i: Int) {
        active = i
        if (!split) animScope?.launch { peek.animateTo(i.toFloat(), io.github.zwsys.yunkit.ui.Motion.soft()) }
            ?: Ui.scope.launch { peek.snapTo(i.toFloat()) }
    }

    @Composable
    override fun Content() {
        LaunchedEffect(Unit) { if (!started) { started = true; panes.forEach { it.refresh() } } }
        animScope = androidx.compose.runtime.rememberCoroutineScope()
        LaunchedEffect(Unit) { peek.snapTo(active.toFloat()) }
        Box(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().background(C.Bg)) {
                TopBar()
                if (!permOk) PermissionBanner()
                if (split) SplitPanes() else PeekPanes()
                if (cur.selecting) SelectionBar() else NormalBar()
            }
            MenuPopup()
            Drawer()
        }
    }

    /** Both panes side by side (the 1.0–1.2 layout), kept as an option. */
    @Composable
    private fun androidx.compose.foundation.layout.ColumnScope.SplitPanes() {
        Row(Modifier.weight(1f).fillMaxWidth()) {
            for (i in 0..1) {
                val bg by androidx.compose.animation.animateColorAsState(if (i == active) C.Card else C.Bg, androidx.compose.animation.core.tween(220), label = "pbg")
                Box(Modifier.weight(1f).fillMaxHeight().background(bg)
                    .pointerInput(i) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false, pass = androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                            if (active != i) active = i
                        }
                    }) { PaneView(panes[i], i) }
                if (i == 0) Box(Modifier.width(0.8.dp).fillMaxHeight().background(C.Line))
            }
        }
    }

    /**
     * MT-style: one pane fills the screen, the other peeks in from the side; swipe (or ⇄, or tap the
     * peeking strip) to switch.
     */
    @Composable
    private fun androidx.compose.foundation.layout.ColumnScope.PeekPanes() {
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().background(C.Card)) {
            val w = constraints.maxWidth.toFloat()
            val paneW = w * 0.88f
            val travel = w * 2 * 0.88f - w
            val drag = androidx.compose.foundation.gestures.rememberDraggableState { d ->
                Ui.scope.launch { peek.snapTo((peek.value - d / travel).coerceIn(0f, 1f)) }
            }
            Row(Modifier.fillMaxHeight().wrapContentWidth(Alignment.Start, unbounded = true)
                .graphicsLayer { translationX = -peek.value * travel }
                .draggable(drag, androidx.compose.foundation.gestures.Orientation.Horizontal, onDragStopped = { v ->
                    val target = when { v < -800f -> 1; v > 800f -> 0; else -> if (peek.value > 0.5f) 1 else 0 }
                    active = target
                    peek.animateTo(target.toFloat(), io.github.zwsys.yunkit.ui.Motion.soft(), initialVelocity = -v / travel)
                })) {
                for (i in 0..1) {
                    Box(Modifier.width(with(androidx.compose.ui.platform.LocalDensity.current) { paneW.toDp() }).fillMaxHeight()
                        .pointerInput(i) {
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false, pass = androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                                if (active != i) focus(i)
                            }
                        }) {
                        PaneView(panes[i], i)
                        // dim the pane that is only peeking
                        val dim = if (i == 0) peek.value else 1f - peek.value
                        if (dim > 0.01f) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.06f * dim)))
                    }
                    if (i == 0) Box(Modifier.width(0.8.dp).fillMaxHeight().background(C.Line))
                }
            }
        }
    }

    /** MT-style top bar: ☰ · path + counts/storage · ⋮. Tap the path to type a new one. */
    @Composable
    private fun TopBar() {
        val p = cur
        Column(Modifier.fillMaxWidth().background(C.Card).statusBarsPaddingCompat()) {
            Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
                if (p.selecting) {
                    IconBtn(Ic.Close, "退出多选", { p.selected.clear() })
                    Text("已选 ${p.selected.size} 项", fontSize = 17.sp, color = C.Text, modifier = Modifier.weight(1f))
                    IconBtn(Ic.SelectAll, "全选", { p.selected.clear(); p.selected.addAll(p.visible().map { it.name }) })
                } else {
                    IconBtn(Ic.Menu, "菜单", { drawer = true })
                    Column(Modifier.weight(1f).clickable { jumpTo(p) }.padding(vertical = 4.dp)) {
                        androidx.compose.animation.AnimatedContent(p.loc.display, transitionSpec = {
                            androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(160)) togetherWith androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(100))
                        }, label = "path") { d ->
                            Text(d, fontSize = 16.sp, lineHeight = 20.sp, color = C.Text, maxLines = 1, fontWeight = FontWeight.Medium,
                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState(Int.MAX_VALUE)))
                        }
                        val dirs = p.items.count { it.isDir }
                        val files = p.items.size - dirs
                        val info = buildString {
                            append(if (p.loading && p.items.isEmpty()) "读取中…" else "文件夹:$dirs 文件:$files")
                            if (p.storage.isNotEmpty()) append(" 储存:").append(p.storage)
                            if (p.elevatedView) append(" · ${Elevated.mode.label}")
                        }
                        Text(info, fontSize = 11.sp, lineHeight = 14.sp, color = C.Text3, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    IconBtn(Ic.More, "更多", { moreMenu() })
                }
            }
            if (showFilter) Row(Modifier.fillMaxWidth().background(C.Fill).padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                SmallField(cur.filter, { cur.filter = it }, if (cur.filterRegex) "正则过滤（不区分大小写）" else "按名称过滤", Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                Chip("正则", cur.filterRegex) { cur.filterRegex = !cur.filterRegex }
                IconBtn(Ic.Close, "关闭过滤", { showFilter = false; cur.filter = "" })
            }
            Line()
        }
    }

    @Composable
    private fun Modifier.statusBarsPaddingCompat(): Modifier = this

    private val egg = io.github.zwsys.yunkit.ui.TripleTap { drawer = false; Nav.push(MissingChildrenScreen()) }
    private var hiddenTools by mutableStateOf(Prefs.hiddenTools)
    private var collapsed by mutableStateOf(Prefs.collapsed)
    private var bmGen by mutableStateOf(0)

    class Tool(val id: String, val title: String, val icon: androidx.compose.ui.graphics.vector.ImageVector, val color: Color, val sub: String? = null, val run: () -> Unit)

    private fun tools(): List<Tool> = listOf(
        Tool("apps", "已安装应用", Ic.Apps, Color(0xFF2F9E44), "提取 / 备份 / 信息") { Nav.push(InstalledAppsScreen()) },
        Tool("proc", "运行中的进程", Ic.Cpu, Color(0xFF5F3DC4)) { Nav.push(ProcessesScreen()) },
        Tool("disk", "磁盘分析", Ic.Pie, Color(0xFFE8590C), "看看空间都被谁占了") { Nav.push(DiskUsageScreen((cur.loc as? Loc.Local)?.dir ?: storageRoot)) },
        Tool("search", "搜索文件", Ic.Search, Color(0xFF1C7ED6)) { searchHere() },
        Tool("textsearch", "在文件中搜索文本", Ic.FileText, Color(0xFF0B7285), "支持替换") { textSearchHere() },
        Tool("dup", "查找重复文件", Ic.Copy, Color(0xFFC2255C), "含相似图片 / 视频") { Nav.push(DuplicatesScreen((cur.loc as? Loc.Local)?.dir ?: storageRoot)) },
        Tool("editor", "文本编辑器", Ic.Edit, Color(0xFF3482FF), "新建一个临时文本") { scratchEditor() },
        Tool("terminal", "终端", Ic.Terminal, Color(0xFF343A40)) { Nav.push(TerminalScreen((cur.loc as? Loc.Local)?.dir)) },
        Tool("remote", "远程连接", Ic.Globe, Color(0xFF1971C2), "SFTP / FTP / WebDAV / SMB") { Nav.push(RemoteListScreen(this@FileManagerScreen)) },
        Tool("localsend", "LocalSend 互传", Ic.Wifi, Color(0xFF0CA678), "局域网收发文件和文字") { Nav.push(LocalSendScreen()) },
        Tool("share", "浏览器访问", Ic.Link, Color(0xFFF08C00), "电脑浏览器管理手机文件") { Nav.push(ShareScreen()) },
        Tool("ftp", "FTP 服务", Ic.Upload, Color(0xFF7048E8)) { Nav.push(FtpServerScreen()) },
        Tool("decoders", "解码器检测", Ic.Video, Color(0xFFD6336C)) { Nav.push(DecodersScreen()) },
        Tool("plugins", "插件与商店", Ic.Puzzle, Color(0xFF12B886), "MT 插件 · 插件商店") { Nav.push(io.github.zwsys.yunkit.mtp.MtPluginsScreen()) },
        Tool("scripts", "脚本插件", Ic.Code, Color(0xFF495057)) { Nav.push(PluginsScreen()) },
        Tool("trash", "回收站", Ic.Delete, Color(0xFF868E96), "删除的文件先放这里") { Nav.push(TrashScreen(this@FileManagerScreen)) },
        Tool("recent", "最近访问", Ic.List, Color(0xFF1C7ED6), "打开过的文件和文件夹") { Nav.push(HistoryScreen(this@FileManagerScreen)) },
        Tool("cloud", "网盘", Ic.Globe, Color(0xFF0B7285), "OneDrive / Google Drive / S3 / WebDAV…") { Nav.push(CloudScreen(this@FileManagerScreen)) },
        Tool("sync", "定时同步", Ic.Refresh, Color(0xFF2F9E44), "文件夹自动同步到网盘 / NAS") { Nav.push(SyncListScreen()) },
        Tool("downloads", "下载管理", Ic.Download, Color(0xFF1971C2), "多线程 · 断点续传") { Nav.push(DownloadsScreen()) },
        Tool("vault", "保险库", Ic.Lock, Color(0xFF5F3DC4), "加密的私密空间") { Nav.push(VaultScreen(this@FileManagerScreen)) },
        Tool("junk", "清理垃圾", Ic.Delete, Color(0xFFE8590C), "缓存、空文件夹、旧安装包…") { Nav.push(JunkScreen()) },
        Tool("photos", "图片归类", Ic.Image, Color(0xFFD6336C), "模糊、太暗、截图、表情包、合影") { Nav.push(PhotoSortScreen((cur.loc as? Loc.Local)?.dir ?: storageRoot)) },
        Tool("backup", "应用备份", Ic.Save, Color(0xFF2B8A3E), "写清楚 Root / 无 Root 备份了什么") { Nav.push(BackupScreen()) },
        Tool("foldersync", "文件夹同步", Ic.Swap, Color(0xFF495057), "比较两个文件夹再同步") { Nav.push(FolderSyncScreen((cur.loc as? Loc.Local)?.dir, (other.loc as? Loc.Local)?.dir)) },
        Tool("more", "更多工具", Ic.Tool, Color(0xFF868E96), "APK / Dex / 签名 / 压缩 / 哈希 / 数据库…") { Nav.push(ToolsScreen(this@FileManagerScreen)) },
    )

    private fun scratchEditor() {
        val f = FileOps.unique(File(storageRoot, "YunKit/notes").apply { mkdirs() }, "新建文本_" + java.text.SimpleDateFormat("MMdd_HHmm", java.util.Locale.US).format(java.util.Date()) + ".txt")
        f.writeText("")
        Nav.push(TextEditorScreen.forFile(f, f.name, f.parent))
    }

    fun textSearchHere() {
        val l = cur.loc as? Loc.Local ?: run { Ui.toast("请先进入普通文件夹"); return }
        Nav.push(SearchScreen(l.dir, textMode = true) { dir -> cur.go(Loc.Local(dir)) })
    }

    private fun toggleSection(id: String) {
        collapsed = if (id in collapsed) collapsed - id else collapsed + id
        Prefs.collapsed = collapsed
    }

    /** Left drawer (OpenManager-style): logo + name + theme switch · 本地 · 书签 · 工具 (with icons) · 关于 / 退出. */
    @Composable
    private fun Drawer() {
        val scrim by androidx.compose.animation.core.animateFloatAsState(if (drawer) 0.32f else 0f, androidx.compose.animation.core.tween(220), label = "scrim")
        if (scrim > 0.001f) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = scrim)).clickable(
            interactionSource = androidx.compose.runtime.remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null) { drawer = false })
        androidx.compose.animation.AnimatedVisibility(drawer,
            enter = androidx.compose.animation.slideInHorizontally(io.github.zwsys.yunkit.ui.Motion.soft()) { -it },
            exit = androidx.compose.animation.slideOutHorizontally(androidx.compose.animation.core.tween(200)) { -it }) {
            Column(Modifier.fillMaxHeight().fillMaxWidth(0.84f).background(C.Card)) {
                DrawerTop()
                Line()
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                    SectionHead("local", "本地")
                    androidx.compose.animation.AnimatedVisibility("local" !in collapsed) {
                        Column {
                            StorageRow("根目录", File("/"), Ic.Phone)
                            StorageRow("内部存储", storageRoot, Ic.Phone)
                            secondaryVolumes().forEach { StorageRow(it.second, it.first, Ic.Save) }
                            PlainRow(Ic.Download, "下载", File(storageRoot, "Download").path) { goDrawer(File(storageRoot, "Download")) }
                            PlainRow(Ic.Folder, "Android/data", "应用数据（Android/data）") { goDrawer(File(storageRoot, "Android/data")) }
                            Prefs.home?.let { File(it) }?.takeIf { it.isDirectory && it.path != storageRoot.path }?.let { h -> PlainRow(Ic.Home, "主页", h.path) { goDrawer(h) } }
                            Prefs.extraStorages.forEach { x -> PlainRow(Ic.Folder, File(x).name.ifEmpty { x }, x, onLong = {
                                Ui.confirm("移除存储入口？", x, "移除") { Prefs.extraStorages = Prefs.extraStorages - x; bmGen++ } }) { goDrawer(File(x)) } }
                            PlainRow(Ic.Plus, "添加存储", null, tint = C.Blue) { addStorage() }
                        }
                    }
                    @Suppress("UNUSED_VARIABLE") val g = bmGen
                    val bms = Prefs.bookmarks
                    SectionHead("bm", "书签（${bms.size}）")
                    androidx.compose.animation.AnimatedVisibility("bm" !in collapsed) {
                        Column {
                            if (bms.isEmpty()) Text("在文件夹里点右上角菜单 → 书签 → 添加", fontSize = 12.sp, color = C.Text3, modifier = Modifier.padding(start = 58.dp, top = 4.dp, bottom = 8.dp))
                            bms.forEach { b -> PlainRow(Ic.Bookmark, File(b).name.ifEmpty { b }, b, onLong = {
                                Ui.confirm("删除书签？", b, "删除") { Prefs.toggleBookmark(b); bmGen++ } }) { goDrawer(File(b)) } }
                        }
                    }
                    SectionHead("tools", "工具", onLong = {
                        if (hiddenTools.isEmpty()) Ui.toast("长按某个工具可以把它从列表里隐藏")
                        else Ui.confirm("恢复全部工具？", "已隐藏 ${hiddenTools.size} 个工具。", "恢复") { hiddenTools = emptySet(); Prefs.hiddenTools = emptySet() }
                    })
                    androidx.compose.animation.AnimatedVisibility("tools" !in collapsed) {
                        Column {
                            tools().filter { it.id !in hiddenTools }.forEach { t ->
                                ToolRow(t)
                            }
                            if (hiddenTools.isNotEmpty()) Text("已隐藏 ${hiddenTools.size} 个 · 长按「工具」恢复", fontSize = 11.sp, color = C.Text3, modifier = Modifier.padding(start = 58.dp, top = 2.dp, bottom = 6.dp))
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                }
                Line()
                Row(Modifier.fillMaxWidth().height(52.dp), verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f).fillMaxHeight().clickable { drawer = false; Nav.push(AboutScreen()) }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = androidx.compose.foundation.layout.Arrangement.Center) {
                        Icon(Ic.Info, null, tint = C.Text2, modifier = Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)); Text("关于", fontSize = 14.sp, color = C.Text)
                    }
                    Row(Modifier.weight(1f).fillMaxHeight().clickable { drawer = false; Nav.push(SettingsScreen(this@FileManagerScreen)) }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = androidx.compose.foundation.layout.Arrangement.Center) {
                        Icon(Ic.Settings, null, tint = C.Text2, modifier = Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)); Text("设置", fontSize = 14.sp, color = C.Text)
                    }
                    Row(Modifier.weight(1f).fillMaxHeight().clickable { io.github.zwsys.yunkit.MainActivity.activity()?.finishAndRemoveTask() }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = androidx.compose.foundation.layout.Arrangement.Center) {
                        Icon(Ic.Exit, null, tint = C.Text2, modifier = Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)); Text("退出", fontSize = 14.sp, color = C.Text)
                    }
                }
            }
        }
    }

    @Composable
    private fun DrawerTop() {
        val look = io.github.zwsys.yunkit.ui.Look
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, top = 14.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(io.github.zwsys.yunkit.R.drawable.ic_app_badge), "云匣",
                modifier = Modifier.size(44.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                    .clickable(interactionSource = androidx.compose.runtime.remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null) { egg.tap() })
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("云匣", fontSize = 19.sp, fontWeight = FontWeight.Bold, color = C.Text)
                Text("YunKit v" + io.github.zwsys.yunkit.BuildConfig.VERSION_NAME, fontSize = 11.sp, color = C.Text3)
            }
            val (icon, label) = when (look.mode) { 1 -> Ic.Sun to "浅色"; 2 -> Ic.Moon to "深色"; else -> Ic.Auto to "跟随系统" }
            IconBtn(icon, "外观：$label（点按切换）", { look.chooseMode((look.mode + 1) % 3); Ui.toast("外观：" + when (look.mode) { 1 -> "浅色"; 2 -> "深色"; else -> "跟随系统" }) })
            IconBtn(Ic.Palette, "主题色", { accentPicker() })
        }
    }

    private fun accentPicker() {
        val look = io.github.zwsys.yunkit.ui.Look
        Ui.dialog.value = {
            io.github.zwsys.yunkit.ui.MxDialog("主题色", "整个云匣的强调色，深色和浅色都适用") {
                androidx.compose.foundation.lazy.grid.LazyVerticalGrid(androidx.compose.foundation.lazy.grid.GridCells.Fixed(4), Modifier.fillMaxWidth().height(200.dp)) {
                    items(look.accents.size) { i ->
                        val a = look.accents[i]
                        Column(Modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp)).clickable { look.chooseAccent(i) }.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(Modifier.size(40.dp).background(if (io.github.zwsys.yunkit.ui.SyntaxColors.dark) a.third else a.second, androidx.compose.foundation.shape.CircleShape), contentAlignment = Alignment.Center) {
                                if (look.accent == i) Icon(Ic.Check, null, tint = Color.White, modifier = Modifier.size(22.dp))
                            }
                            Text(a.first, fontSize = 11.sp, color = C.Text2, modifier = Modifier.padding(top = 4.dp))
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                    listOf("跟随系统", "浅色", "深色").forEachIndexed { i, t -> Chip(t, look.mode == i) { look.chooseMode(i) } }
                }
                io.github.zwsys.yunkit.ui.DialogButtons("好", cancel = null) { Ui.dismiss() }
            }
        }
    }

    private fun goDrawer(f: File) {
        drawer = false
        if (!f.isDirectory) { Ui.toast("不存在：${f.path}"); return }
        cur.go(Loc.Local(f))
    }

    private fun addStorage() {
        drawer = false
        Nav.push(PickFileScreen("选择要加入「本地」的文件夹", storageRoot, { it.isDirectory }, pickDir = true) { d ->
            Prefs.extraStorages = Prefs.extraStorages + d.path; bmGen++; Ui.toast("已添加：${d.path}")
        })
    }

    /** SD cards / USB drives (the volumes besides internal storage). */
    private fun secondaryVolumes(): List<Pair<File, String>> = try {
        io.github.zwsys.yunkit.YunKitApp.app.getExternalFilesDirs(null).drop(1).filterNotNull().mapNotNull { d ->
            val root = d.path.substringBefore("/Android/").let { File(it) }
            if (root.isDirectory) root to "外置存储（${root.name}）" else null
        }
    } catch (_: Throwable) { emptyList() }

    @OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
    @Composable
    private fun SectionHead(id: String, t: String, onLong: (() -> Unit)? = null) {
        val open = id !in collapsed
        val rot by androidx.compose.animation.core.animateFloatAsState(if (open) 90f else 0f, label = "chev")
        Row(Modifier.fillMaxWidth().combinedClickable(onClick = { toggleSection(id) }, onLongClick = onLong).padding(start = 18.dp, end = 14.dp, top = 12.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(t, fontSize = 13.sp, color = C.Blue, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
            Icon(Ic.Chevron, null, tint = C.Text3, modifier = Modifier.size(16.dp).graphicsLayer { rotationZ = rot })
        }
    }

    @OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
    @Composable
    private fun PlainRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, sub: String?, tint: Color = C.Text2, onLong: (() -> Unit)? = null, onClick: () -> Unit) {
        Row(Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = onLong).padding(horizontal = 18.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = tint, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(18.dp))
            Column(Modifier.weight(1f)) {
                Text(title, fontSize = 15.sp, color = if (tint == C.Blue) C.Blue else C.Text)
                if (sub != null) Text(sub, fontSize = 11.sp, color = C.Text3, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
            }
        }
    }

    @OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
    @Composable
    private fun ToolRow(t: Tool) {
        Row(Modifier.fillMaxWidth().combinedClickable(onClick = { drawer = false; t.run() }, onLongClick = {
            Ui.confirm("隐藏「${t.title}」？", "长按侧边栏的「工具」标题可以全部恢复。", "隐藏") { hiddenTools = hiddenTools + t.id; Prefs.hiddenTools = hiddenTools }
        }).padding(horizontal = 16.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(30.dp).background(t.color, androidx.compose.foundation.shape.RoundedCornerShape(9.dp)), contentAlignment = Alignment.Center) {
                Icon(t.icon, null, tint = Color.White, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(t.title, fontSize = 15.sp, color = C.Text)
                if (t.sub != null) Text(t.sub, fontSize = 11.sp, color = C.Text3, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }

    @Composable
    private fun StorageRow(label: String, f: File, icon: androidx.compose.ui.graphics.vector.ImageVector) {
        val (used, total) = androidx.compose.runtime.remember(f.path) {
            try { val st = android.os.StatFs(f.path); val t = st.blockCountLong * st.blockSizeLong; (t - st.availableBlocksLong * st.blockSizeLong) to t } catch (_: Throwable) { 0L to 0L }
        }
        Row(Modifier.fillMaxWidth().clickable { goDrawer(f) }.padding(horizontal = 18.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = C.Text2, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(18.dp))
            Column(Modifier.weight(1f)) {
                Text(label, fontSize = 15.sp, color = C.Text)
                if (total > 0) {
                    Box(Modifier.padding(vertical = 4.dp).fillMaxWidth().height(3.dp).background(C.Fill, androidx.compose.foundation.shape.RoundedCornerShape(2.dp))) {
                        Box(Modifier.fillMaxHeight().fillMaxWidth((used.toFloat() / total).coerceIn(0f, 1f)).background(C.Blue, androidx.compose.foundation.shape.RoundedCornerShape(2.dp)))
                    }
                    val free = total - used
                    Text(if (free <= 0L) "${FileOps.size(used)} · 系统分区（只读）" else "${FileOps.size(used)} 已用，${FileOps.size(free)} 可用（${used * 100 / total}%）", fontSize = 11.sp, color = C.Text3)
                }
            }
        }
    }

    /** Tap the path bar: type any absolute path and jump the active pane there. */
    private fun jumpTo(p: Pane) {
        val init = (p.loc as? Loc.Local)?.dir?.path ?: storageRoot.path
        Ui.input("跳转到目录", init, "输入绝对路径，如 /storage/emulated/0/Download") { raw ->
            val f = io.github.zwsys.yunkit.fs.PathFallback.resolve(raw, (p.loc as? Loc.Local)?.dir ?: storageRoot) ?: return@input
            // A file path opens its folder and highlights the file.
            if (f.isFile) { p.go(Loc.Local(f.parentFile ?: f)); p.highlight = f.name; p.refresh() }
            else p.go(Loc.Local(f))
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
            // MT-style: no per-pane path bar any more — the single PathBar above shows the active pane.
            // A thin accent line marks which pane is active.
            val lineW by androidx.compose.animation.core.animateFloatAsState(if (index == active) 1f else 0f, io.github.zwsys.yunkit.ui.Motion.soft(), label = "acc")
            if (split) Box(Modifier.fillMaxWidth().height(2.dp)) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(lineW.coerceIn(0f, 1f)).align(Alignment.Center).background(C.Blue))
            }
            if (p.tabs.size > 1) TabStrip(p, index)
            val vis = p.visible()
            when {
                p.loading && p.items.isEmpty() -> Loading()
                p.error != null -> Centered("无法打开", p.error) {
                    Spacer(Modifier.height(12.dp))
                    PrimaryButton("返回上级") { active = index; p.up() }
                    if (p.loc is Loc.Local && !(Elevated.ready && (p.error ?: "").let { it.contains("Shizuku 当前以 adb") || it.contains("提权") })) {
                        Spacer(Modifier.height(8.dp))
                        PrimaryButton(if (Elevated.ready) "用 ${Elevated.mode.label} 查看" else "提权查看（Shizuku / Root）") {
                            active = index
                            ElevateUi.authorize { p.forceElevated = true; p.refresh() }
                        }
                    }
                }
                vis.isEmpty() -> Centered(if (p.filter.isNotEmpty()) "没有匹配的文件" else "空文件夹")
                else -> androidx.compose.runtime.key(p.navGen) {
                    // New folder: the list slides in from the side it came from and fades up.
                    val a = androidx.compose.runtime.remember { androidx.compose.animation.core.Animatable(0f) }
                    LaunchedEffect(Unit) { a.animateTo(1f, androidx.compose.animation.core.spring(dampingRatio = 0.9f, stiffness = 420f)) }
                    val dir = p.navDir
                    LazyColumn(state = p.list, modifier = Modifier.fillMaxSize().graphicsLayer {
                        alpha = (0.25f + 0.75f * a.value).coerceIn(0f, 1f)
                        translationX = (1f - a.value) * 36f * density * dir
                    }) {
                        if (p.loc.parent() != null) item(key = "\u0000..") { UpRow(p, index) }
                        items(vis, key = { it.name }) { n -> Box(Modifier.animateItem()) { NodeRow(p, index, n) } }
                    }
                }
            }
        }
    }

    @Composable
    private fun TabStrip(p: Pane, index: Int) {
        Row(Modifier.fillMaxWidth().background(C.Fill).horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp, vertical = 3.dp)) {
            p.tabs.forEachIndexed { i, l ->
                val on = i == p.tab
                Row(Modifier.padding(end = 4.dp).background(if (on) C.Card else Color.Transparent, androidx.compose.foundation.shape.RoundedCornerShape(8.dp))
                    .clickable { active = index; p.switchTab(i) }.padding(start = 8.dp, end = 2.dp, top = 3.dp, bottom = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(l.display.trimEnd('/').substringAfterLast('/').ifEmpty { "/" }, fontSize = 12.sp, color = if (on) C.Blue else C.Text2, maxLines = 1, raw = true,
                        modifier = Modifier.widthIn(max = 110.dp), overflow = TextOverflow.Ellipsis)
                    Icon(Ic.Close, "关闭标签", tint = C.Text3, modifier = Modifier.size(16.dp).clickable { active = index; p.closeTab(i) })
                }
            }
            Icon(Ic.Plus, "新标签页", tint = C.Blue, modifier = Modifier.padding(start = 2.dp, top = 3.dp).size(18.dp).clickable { active = index; p.newTab() })
        }
    }

    /** The 「..」 row at the top of every pane (OpenManager): tap to go up one folder. */
    @Composable
    private fun UpRow(p: Pane, index: Int) {
        Row(Modifier.fillMaxWidth().clickable { active = index; p.up() }.padding(horizontal = if (split) 9.dp else 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(if (split) 27.dp else 30.dp).background(Color(0xFFF5A524), androidx.compose.foundation.shape.RoundedCornerShape(7.dp)), contentAlignment = Alignment.Center) {
                Icon(Ic.Up, "上一级", tint = Color.White, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(if (split) 9.dp else 12.dp))
            Column {
                Text("..", fontSize = if (split) 14.5.sp else 15.sp, color = C.Text)
                Text("上一级", fontSize = 11.sp, color = C.Text3)
            }
        }
    }

    @OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
    @Composable
    private fun NodeRow(p: Pane, index: Int, n: Node) {
        val sel = n.name in p.selected
        val sub = if (n.isDir) (if (n.childCount >= 0) "${n.childCount} 项" else "文件夹") + (if (n.mtime > 0) " · " + FileOps.date(n.mtime) else "")
        else FileOps.size(n.size) + (if (n.mtime > 0) " · " + FileOps.date(n.mtime) else "")
        val bg by androidx.compose.animation.animateColorAsState(when { sel || n.name == p.highlight -> C.BlueSoft; else -> Color.Transparent }, androidx.compose.animation.core.tween(180), label = "rowbg")
        val src = androidx.compose.runtime.remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
        val sc = io.github.zwsys.yunkit.ui.pressedScale(src)
        Row(
            Modifier.fillMaxWidth().graphicsLayer { scaleX = sc; scaleY = sc }.background(bg)
                .combinedClickable(interactionSource = src, indication = androidx.compose.foundation.LocalIndication.current,
                    onClick = {
                        active = index
                        if (p.selecting) { if (sel) p.selected.remove(n.name) else p.selected.add(n.name) }
                        else open(p, n)
                    },
                    onLongClick = { active = index; if (sel) p.selected.remove(n.name) else p.selected.add(n.name) },
                )
                .padding(horizontal = if (split) 9.dp else 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Side-by-side: a little bigger than 1.2 (13 → 14.5 sp); single pane: full MT size.
            val iconSize = if (split) 27.dp else 30.dp
            val thumbable = n.kind == Kind.Apk || n.kind == Kind.Image || n.kind == Kind.Video
            if (Prefs.monoIcons && !thumbable) FileIcon(n.kind, null, iconSize, tint = C.Text2)
            else FileIcon(n.kind, if (thumbable) n.file else null, iconSize, stamp = n.mtime xor n.size)
            Spacer(Modifier.width(if (split) 9.dp else 12.dp))
            Column(Modifier.weight(1f)) {
                Text(n.name, fontSize = if (split) 14.5.sp else 15.sp, lineHeight = if (split) 18.sp else 19.sp, color = if (n.name == p.highlight) C.Blue else C.Text, maxLines = 1, overflow = TextOverflow.MiddleEllipsis, raw = true)
                Text(sub, fontSize = 11.sp, lineHeight = 14.sp, color = C.Text3, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }

    @Composable
    private fun NormalBar() {
        val p = cur
        @Suppress("UNUSED_VARIABLE") val g = p.histGen
        // MT: ‹ › + ⇄ ↑ — icons only, no labels.
        BottomBar {
            BarIcon(Ic.Back, "后退", p.back.isNotEmpty()) { p.goBack() }
            BarIcon(Ic.Chevron, "前进", p.fwd.isNotEmpty()) { p.goForward() }
            BarIcon(Ic.Plus, "新建") { newItem() }
            BarIcon(Ic.Swap, "切换窗格") { focus(1 - active) }
            BarIcon(Ic.Home, "主页") { p.go(Loc.Local(Prefs.home?.let { File(it) }?.takeIf { it.isDirectory } ?: storageRoot)) }
        }
    }

    @Composable
    private fun androidx.compose.foundation.layout.RowScope.BarIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, desc: String, enabled: Boolean = true, onClick: () -> Unit) {
        Box(Modifier.weight(1f).height(48.dp).clickable(enabled = enabled, onClick = onClick), contentAlignment = Alignment.Center) {
            Icon(icon, desc, tint = if (enabled) C.Text else C.Text3.copy(alpha = 0.5f), modifier = Modifier.size(22.dp))
        }
    }

    @Composable
    private fun SelectionBar() {
        val p = cur
        BottomBar {
            run {
                BottomAction(Ic.Invert, "反选") { val all = p.visible().map { it.name }; val now = p.selected.toSet(); p.selected.clear(); p.selected.addAll(all.filter { it !in now }) }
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
        if (src.elevatedView) {
            val d = dst.loc
            if (move) { Ui.toast("提权视图为只读：只能复制出来"); return }
            if (d !is Loc.Local) { Ui.toast("请让另一窗格停在普通文件夹"); return }
            Ui.confirm("复制 ${nodes.size} 项（${Elevated.mode.label}）", "从受限目录复制到另一窗格：\n${d.display}", "复制") {
                Ui.task("正在复制…") {
                    io { Elevated.copyOut(nodes.map { it.file!!.path }, d.dir) { Ui.progress(it) } }
                    src.selected.clear(); dst.refresh()
                    Ui.message("已复制", "${nodes.size} 项 → ${d.dir.path}", "定位") { reveal(d.dir, nodes.first().name) }
                }
            }
            return
        }
        if (dst.elevatedView && src.loc is Loc.Local) {
            val d = (dst.loc as Loc.Local).dir
            Ui.confirm("复制 ${nodes.size} 项到受限目录（${Elevated.mode.label}）", d.path, "复制") {
                Ui.task("正在复制…") {
                    io { Elevated.copyIn(nodes.map { it.file!! }, d.path) { Ui.progress(it) }; if (move) nodes.forEach { FileOps.delete(it.file!!) } }
                    src.selected.clear(); src.refresh(); dst.refresh(); Ui.toast("已复制")
                }
            }
            return
        }
        val verb = if (move) "移动" else "复制"
        Ui.confirm("$verb ${nodes.size} 项", "到另一窗格：\n${dst.loc.display}", verb) {
            Ui.task("正在$verb…") {
                io { transferNodes(src.loc, nodes, dst.loc, move) }
                src.selected.clear(); src.refresh(); dst.refresh()
                val lx = lastXfer; lastXfer = null
                Ui.toast("已$verb ${nodes.size} 项" + (lx?.let { "（${it.first} 个文件，${FileOps.size(it.second)}）" } ?: ""))
            }
        }
    }

    @Volatile private var lastXfer: Pair<Int, Long>? = null

    private fun transferNodes(from: Loc, nodes: List<Node>, to: Loc, move: Boolean) {
        val step: (String) -> Unit = { Ui.progress(it) }
        when {
            from is Loc.Local && to is Loc.Local -> {
                val (nf, nb) = FileOps.count(nodes.map { it.file!! })
                lastXfer = nf to nb
                FileOps.meter = io.github.zwsys.yunkit.fs.CopyMeter(nb, nf) { m ->
                    Ui.bars(Ui.BusyBars(m.fileName + "  " + FileOps.size(m.fileDone) + " / " + FileOps.size(m.fileSize), m.fileFrac, m.totalFrac,
                        "共 ${m.files} / ${m.totalFiles} 个文件 · ${FileOps.size(m.done)} / ${FileOps.size(m.totalBytes)}"))
                }
                try { nodes.forEach { if (move) FileOps.move(it.file!!, to.dir, step) else FileOps.copy(it.file!!, to.dir, step) } }
                finally { FileOps.meter = null }
            }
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
        if (p.elevatedView) {
            Ui.confirm("用 ${Elevated.mode.label} 删除 ${nodes.size} 项？", nodes.take(6).joinToString("\n") { it.file!!.path } + "\n\n受限目录里的文件删了可能影响系统或应用，无法恢复。", "删除", danger = true) {
                Ui.task("正在删除…") { io { Elevated.rm(nodes.map { it.file!!.path }) }; p.selected.clear(); p.refresh() }
            }
            return
        }
        val toTrash = p.loc is Loc.Local && nodes.all { io.github.zwsys.yunkit.fs.Trash.canTrash(it.file!!) }
        Ui.confirm("删除 ${nodes.size} 项？", nodes.take(6).joinToString("\n") { it.name } + (if (nodes.size > 6) "\n…" else "") +
            if (toTrash) "\n\n会先放进回收站，${io.github.zwsys.yunkit.fs.Trash.keepDays} 天内可以还原。" else "\n\n删除后无法恢复。", "删除", danger = !toTrash) {
            Ui.task(if (toTrash) "正在移入回收站…" else "正在删除…") {
                io {
                    when (val l = p.loc) {
                        is Loc.Local -> nodes.forEach { Ui.progress(it.name); if (toTrash) Deleter.remove(it.file!!) else FileOps.delete(it.file!!) }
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
        if (p.elevatedView) {
            val eo = listOfNotNull("复制到另一窗格", if (one != null) "重命名" else null, "删除",
                if (one != null && !one.isDir && FileTypes.isTextual(one.kind)) "编辑并写回" else null, if (one != null && !one.isDir) "打开副本" else null)
            Ui.choose("更多操作（${Elevated.mode.label}）", eo) { i ->
                when (eo[i]) {
                    "复制到另一窗格" -> transfer(false)
                    "打开方式…" -> withLocal(p, one!!) { f, putBack -> OpenWith.show(f, one.name, putBack, browse = { file -> p.go(Loc.InZip(file, "", p.loc)) }) }
                "用 LocalSend 发送" -> Nav.push(LocalSendScreen(nodes.map { it.file!! }))
                "分享" -> io.github.zwsys.yunkit.MainActivity.share(nodes.map { it.file!! })
                "重命名" -> rename(p, one!!)
                    "删除" -> deleteSelected()
                    "编辑并写回" -> Ui.task("正在读取…") {
                        val f = io { Elevated.readToCache(one!!.file!!.path) }
                        Nav.push(TextEditorScreen.forFile(f, one!!.name, one.file!!.path + "（保存时用 ${Elevated.mode.label} 写回）", onSaved = { edited -> io { Elevated.writeBack(edited, one.file!!.path) } }))
                    }
                    else -> open(p, one!!)
                }
            }
            return
        }
        val opts = buildList {
            if (one != null && !one.isDir) add("打开方式…")
            if (one != null) add("重命名")
            if (nodes.isNotEmpty() && (one != null || p.loc is Loc.Local)) add("属性")
            if (p.loc is Loc.Local && nodes.isNotEmpty()) add("用 LocalSend 发送")
            if (p.loc is Loc.Local && nodes.isNotEmpty()) add("分享")
            if (p.loc is Loc.Local && nodes.isNotEmpty()) { add("压缩为 ZIP"); add("压缩为 tar.gz") }
            if (p.loc is Loc.InZip) add("解压到另一窗格")
            if (one != null && !one.isDir) add("用文本编辑器打开")
            if (one != null && one.isDir && p.loc is Loc.Local) add("添加到书签")
            if (one != null && one.isDir && p.loc is Loc.Local) { add("Apktool 回编译"); add("AntiSplit：合并文件夹里的拆分 APK"); add("查找重复文件") }
            if (p.loc is Loc.Local && nodes.size > 1) add("批量重命名")
            if (p.loc is Loc.Local && compareTarget(nodes) != null) add("比较文件")
            if (one != null && p.loc is Loc.Local) add("插件…")
            if (one != null && !one.isDir) add("十六进制编辑")
            if (one != null && !one.isDir && p.loc is Loc.Local && FileTypes.kind(one.name) in setOf(Kind.Video, Kind.Audio)) add("解码器检测")
            if (one != null && p.loc is Loc.Local) { add("权限（chmod）"); add("在另一窗格创建符号链接") }
            if (one != null && !one.isDir && p.loc is Loc.Local) {
                add("分割文件")
                if (FileExtras.isFirstPart(one.name)) add("合并分卷")
            }
            // ---- 1.5.0
            val locals = p.loc is Loc.Local
            if (one != null && !one.isDir) add("计算哈希（MD5 / SHA）")
            if (locals && nodes.isNotEmpty() && nodes.all { !it.isDir }) {
                if (nodes.all { FileTypes.ext(it.name) == io.github.zwsys.yunkit.fs.Crypto.EXT }) add("解密") else add("加密（AES-256）")
            }
            if (locals && nodes.isNotEmpty()) add("移入保险库")
            if (locals && one != null) add("添加到桌面")
            if (locals && one != null && !one.isDir && Printing.canPrint(one.file!!)) add("打印")
            if (locals && one != null && one.isDir) add("与另一窗格同步")
            if (locals && one != null && !one.isDir && FileTypes.ext(one.name) in setOf("apk", "apks", "xapk", "apkm")) add("安装")
            if (locals && one != null && one.isDir && (one.file!!.listFiles()?.any { it.name.endsWith(".apk") } == true)) add("安装文件夹里的拆分 APK")
            if (locals && one != null && !one.isDir && FileTypes.ext(one.name) == "apk") { add("跟踪器与库扫描"); add("XML 编辑（任意 xml）"); add("XML 搜索"); add("资源查询（ARSC）") }
            if (locals && one != null && !one.isDir && FileTypes.ext(one.name) in setOf("apk", "dex")) add("Dex 工具（修复 / 混淆对抗 / 重新划分）")
            if (locals && compareTarget(nodes)?.let { (x, y) -> FileTypes.ext(x.name) == "apk" && FileTypes.ext(y.name) == "apk" } == true) add("Arsc 对比")
            if (locals && one != null && !one.isDir && FileTypes.kind(one.name) == Kind.Keystore) add("生成新的签名密钥（在此文件夹）")
        }
        Ui.choose("更多操作", opts) { i ->
            when (opts[i]) {
                "打开方式…" -> withLocal(p, one!!) { f, putBack -> OpenWith.show(f, one.name, putBack, browse = { file -> p.go(Loc.InZip(file, "", p.loc)) }) }
                "用 LocalSend 发送" -> Nav.push(LocalSendScreen(nodes.map { it.file!! }))
                "分享" -> io.github.zwsys.yunkit.MainActivity.share(nodes.map { it.file!! })
                "重命名" -> rename(p, one!!)
                "属性" -> if (one != null) properties(p, one) else multiProperties(nodes.map { it.file!! })
                "压缩为 ZIP" -> zipSelected(p, nodes)
                "压缩为 tar.gz" -> {
                    val dir = (p.loc as Loc.Local).dir
                    Ui.input("压缩为", (if (nodes.size == 1) nodes[0].name else dir.name) + ".tar.gz") { n ->
                        Ui.task("正在压缩…") { io { io.github.zwsys.yunkit.fs.Archives.tarGz(nodes.map { it.file!! }, FileOps.unique(dir, FileOps.validName(n))) { Ui.progress(it) } }; p.selected.clear(); p.refresh() }
                    }
                }
                "解压到另一窗格" -> transfer(false)
                "用文本编辑器打开" -> withLocal(p, one!!) { f, putBack -> Opener.text(f, one.name, putBack) }
                "添加到书签" -> { Prefs.toggleBookmark(one!!.file!!.path); Ui.toast("已添加书签") }
                "查找重复文件" -> Nav.push(DuplicatesScreen(one!!.file!!))
                "批量重命名" -> Nav.push(BatchRenameScreen((p.loc as Loc.Local).dir, nodes.map { it.file!! }) { p.selected.clear(); p.refresh() })
                "比较文件" -> compareTarget(nodes)?.let { (x, y) -> Nav.push(CompareScreen(x, y)) }
                "解码器检测" -> Nav.push(CodecCheckScreen(one!!.file!!))
                "插件…" -> Plugins.menu(one!!.file!!) { p.refresh() }
                "十六进制编辑" -> withLocal(p, one!!) { f, putBack -> Nav.push(HexScreen(f, one.name, putBack)) }
                "权限（chmod）" -> FileExtras.chmod(one!!.file!!) { p.refresh() }
                "在另一窗格创建符号链接" -> (other.loc as? Loc.Local)?.let { d -> FileExtras.symlink(one!!.file!!, d.dir) { other.refresh() } } ?: Ui.toast("另一窗格请停在普通文件夹")
                "分割文件" -> FileExtras.split(one!!.file!!) { p.refresh() }
                "合并分卷" -> FileExtras.merge(one!!.file!!) { p.refresh() }
                "Apktool 回编译" -> ApkActions.rebuild(one!!.file!!)
                "计算哈希（MD5 / SHA）" -> withLocal(p, one!!) { f, _ -> Nav.push(HashScreen(f)) }
                "加密（AES-256）" -> FileCrypt.encrypt(nodes.map { it.file!! }) { p.selected.clear(); p.refresh() }
                "解密" -> FileCrypt.decrypt(nodes.map { it.file!! }) { p.selected.clear(); p.refresh() }
                "移入保险库" -> VaultScreen.importFrom(nodes.map { it.file!! }, this) { p.selected.clear(); p.refresh() }
                "添加到桌面" -> ShortcutIcon.dialog(one!!.file!!)
                "打印" -> Printing.print(one!!.file!!)
                "与另一窗格同步" -> Nav.push(FolderSyncScreen(one!!.file!!, (other.loc as? Loc.Local)?.dir))
                "安装", "安装文件夹里的拆分 APK" -> io.github.zwsys.yunkit.apps.Installer.start(one!!.file!!)
                "跟踪器与库扫描" -> Nav.push(TrackerScreen(one!!.name, listOf(one.file!!)))
                "XML 编辑（任意 xml）" -> Nav.push(XmlListScreen(one!!.file!!))
                "XML 搜索" -> Nav.push(XmlSearchScreen(one!!.file!!))
                "资源查询（ARSC）" -> Nav.push(ArscQueryScreen(one!!.file!!))
                "Dex 工具（修复 / 混淆对抗 / 重新划分）" -> DexToolsUi.menu(one!!.file!!)
                "Arsc 对比" -> compareTarget(nodes)?.let { (x, y) -> Nav.push(ArscDiffScreen(x, y)) }
                "生成新的签名密钥（在此文件夹）" -> KeyGen.dialog((p.loc as Loc.Local).dir)
                "AntiSplit：合并文件夹里的拆分 APK" -> ApkActions.antiSplit(one!!.file!!)
            }
        }
    }

    /** Two selected files in this pane, or one here + one selected in the other pane. */
    private fun compareTarget(nodes: List<Node>): Pair<File, File>? {
        val files = nodes.filter { !it.isDir }.mapNotNull { it.file }
        if (files.size == 2 && nodes.size == 2) return files[0] to files[1]
        if (files.size == 1 && nodes.size == 1 && other.loc is Loc.Local) {
            val o = other.selectedNodes().filter { !it.isDir }.mapNotNull { it.file }
            if (o.size == 1) return files[0] to o[0]
        }
        return null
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

    private fun rename(p: Pane, n: Node) = if (p.elevatedView) Ui.input("重命名（${Elevated.mode.label}）", n.name) { name ->
        Ui.task("正在重命名…") { io { Elevated.mv(n.file!!.path, File(n.file!!.parentFile, FileOps.validName(name)).path) }; p.selected.clear(); p.refresh() }
    } else Ui.input("重命名", n.name) { name ->
        Ui.task("正在重命名…") {
            io { when (val l = p.loc) { is Loc.Local -> FileOps.rename(n.file!!, name); is Loc.InZip -> Vfs.renameInZip(l, n, name) } }
            p.selected.clear(); p.refresh()
        }
    }

    /** Several files / folders at once (OpenManager 3.8.42): count, total size, and each item's size. */
    private fun multiProperties(fs: List<File>) {
        Ui.task("正在统计…") {
            val text = io {
                var files = 0; var dirs = 0; var bytes = 0L
                val each = fs.map { f ->
                    val (n, b) = FileOps.count(listOf(f))
                    if (f.isDirectory) dirs++ else files++
                    bytes += b
                    Triple(f, n, b)
                }.sortedByDescending { it.third }
                buildString {
                    appendLine("已选：${fs.size} 项（$dirs 个文件夹，$files 个文件）")
                    appendLine("包含文件：${each.sumOf { it.second }} 个")
                    appendLine("总大小：${FileOps.size(bytes)}（$bytes 字节）")
                    appendLine("位置：${fs.first().parent}")
                    appendLine()
                    each.forEach { (f, n, b) -> appendLine((if (f.isDirectory) "📁 " else "") + f.name + "  " + FileOps.size(b) + if (f.isDirectory) "（$n 个文件）" else "") }
                }
            }
            Ui.message("属性", text.trimEnd())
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
        if (p.elevatedView) {
            val d = (p.loc as Loc.Local).dir
            Ui.choose("新建（${Elevated.mode.label}）", listOf("新建文件夹", "新建空文件")) { i ->
                Ui.input(if (i == 0) "新建文件夹" else "新建空文件", if (i == 0) "新建文件夹" else "新建文件.txt") { name ->
                    Ui.task("正在创建…") { io { val t = File(d, FileOps.validName(name)).path; if (i == 0) Elevated.mkdir(t) else Elevated.touch(t) }; p.refresh() }
                }
            }
            return
        }
        val l = p.loc
        // MT-style: 新建文本文件 opens the editor on a blank document that saves into the current folder.
        val opts = if (l is Loc.Local) listOf("新建文件夹", "新建文本文件", "新建空文件") else listOf("新建文件夹", "新建空文件")
        Ui.choose("新建", opts) { i ->
            when (opts[i]) {
                "新建文本文件" -> Nav.push(TextEditorScreen.newDocument((l as Loc.Local).dir) { saved -> panes.forEach { pn -> if ((pn.loc as? Loc.Local)?.dir?.path == saved.parent) pn.refresh() } })
                else -> {
                    val dir = opts[i] == "新建文件夹"
                    Ui.input(opts[i], if (dir) "新建文件夹" else "新建文件.txt") { name ->
                        Ui.task("正在创建…") {
                            io {
                                when (l) {
                                    is Loc.Local -> {
                                        val f = File(l.dir, FileOps.validName(name))
                                        if (f.exists()) throw java.io.IOException("已存在：${f.name}")
                                        val ok = if (dir) f.mkdirs() else f.createNewFile()
                                        if (!ok) throw java.io.IOException("创建失败（没有写入权限？）")
                                    }
                                    is Loc.InZip -> if (dir) Vfs.mkdirInZip(l, name) else Vfs.newFileInZip(l, name)
                                }
                            }
                            p.highlight = FileOps.validName(name)
                            p.refresh()
                        }
                    }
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

    private var menuOpen by mutableStateOf(false)
    private fun moreMenu() { menuOpen = true }

    private class MItem(val icon: androidx.compose.ui.graphics.vector.ImageVector, val label: String, val check: Boolean? = null, val run: () -> Unit)

    private fun menuItems(): List<MItem> {
        val p = cur
        val curPath = (p.loc as? Loc.Local)?.dir?.path
        val inBm = curPath != null && curPath in Prefs.bookmarks
        return listOf(
            MItem(Ic.Refresh, "刷新") { p.refresh() },
            MItem(Ic.Plus, "新标签页") { p.newTab() },
            MItem(Ic.List, "最近访问…") { Nav.push(HistoryScreen(this)) },
            MItem(Ic.Delete, "回收站…") { Nav.push(TrashScreen(this)) },
            MItem(Ic.Search, "搜索文件…") { searchHere() },
            MItem(Ic.FileText, "在文件中搜索文本（替换）…") { textSearchHere() },
            MItem(Ic.Copy, "查找重复文件…") { (p.loc as? Loc.Local)?.let { Nav.push(DuplicatesScreen(it.dir)) } ?: Ui.toast("请先进入普通文件夹") },
            MItem(Ic.Filter, "筛选") { showFilter = true },
            MItem(Ic.Sort, "排序与视图…") { sortDialog() },
            MItem(Ic.SelectAll, "全选") { p.selected.clear(); p.selected.addAll(p.visible().map { it.name }); if (p.items.isEmpty()) Ui.toast("当前目录为空") },
            MItem(Ic.Grid, "按类型选择…") { selectByType(p) },
            MItem(Ic.Eye, "隐藏的文件和文件夹", Prefs.showHidden) {
                val flip = { Prefs.showHidden = !Prefs.showHidden; panes.forEach { it.refresh() } }
                if (!Prefs.showHidden && AppLock.enabled && AppLock.lockHidden) AppLock.verify("显示隐藏文件") { flip() } else flip()
            },
            MItem(Ic.Swap, "交换窗口") { val x = panes[0].loc; val y = panes[1].loc; panes[0].go(y); panes[1].go(x) },
            MItem(Ic.Pane, "另一窗格打开同一目录") { other.go(p.loc) },
            MItem(Ic.Bookmark, if (inBm) "移除书签" else "添加书签") { curPath?.let { val added = Prefs.toggleBookmark(it); bmGen++; Ui.toast(if (added) "已添加书签" else "已移除书签") } ?: Ui.toast("压缩包内不能加书签") },
            MItem(Ic.List, "书签…") { bookmarks() },
            MItem(Ic.Home, "设为主页") { curPath?.let { Prefs.home = it; Ui.toast("已设为主页，底栏 ⌂ 直达") } },
            MItem(Ic.Phone, "把此文件夹添加到桌面") { curPath?.let { ShortcutIcon.dialog(File(it)) } ?: Ui.toast("压缩包内不能添加") },
            MItem(Ic.Swap, "与另一窗格同步…") { val a = (p.loc as? Loc.Local)?.dir; val b = (other.loc as? Loc.Local)?.dir; Nav.push(FolderSyncScreen(a, b)) },
            MItem(Ic.Save, "导出文件列表") { exportList(p) },
            MItem(Ic.Terminal, "在此打开终端") { Nav.push(TerminalScreen((p.loc as? Loc.Local)?.dir)) },
            MItem(Ic.Key, "提权查看（Shizuku / Root）") { if (p.loc is Loc.Local) ElevateUi.authorize { p.forceElevated = true; p.refresh() } else Ui.toast("压缩包内无需提权") },
            MItem(Ic.Settings, "设置") { Nav.push(SettingsScreen(this)) },
        )
    }

    /** OpenManager-style dropdown from the ⋮ button: icons, a check box for hidden files. */
    @Composable
    private fun MenuPopup() {
        val shown = menuOpen
        if (shown) Box(Modifier.fillMaxSize().clickable(interactionSource = androidx.compose.runtime.remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null) { menuOpen = false })
        androidx.compose.animation.AnimatedVisibility(shown, modifier = Modifier.fillMaxSize().wrapContentSize(Alignment.TopEnd).padding(top = 50.dp, end = 8.dp),
            enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(120)) + androidx.compose.animation.scaleIn(androidx.compose.animation.core.tween(160), initialScale = 0.85f, transformOrigin = androidx.compose.ui.graphics.TransformOrigin(1f, 0f)),
            exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(100))) {
            Column(Modifier.width(262.dp).heightIn(max = 560.dp)
                .shadow(14.dp, androidx.compose.foundation.shape.RoundedCornerShape(16.dp))
                .background(C.Card, androidx.compose.foundation.shape.RoundedCornerShape(16.dp))
                .verticalScroll(rememberScrollState()).padding(vertical = 6.dp)) {
                menuItems().forEach { m ->
                    Row(Modifier.fillMaxWidth().clickable { menuOpen = false; m.run() }.padding(horizontal = 16.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(m.icon, null, tint = C.Text2, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(14.dp))
                        Text(m.label, fontSize = 14.5.sp, color = C.Text, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (m.check != null) Box(Modifier.size(18.dp).border(1.5.dp, if (m.check) C.Blue else C.Text3, androidx.compose.foundation.shape.RoundedCornerShape(4.dp))
                            .background(if (m.check) C.Blue else Color.Transparent, androidx.compose.foundation.shape.RoundedCornerShape(4.dp)), contentAlignment = Alignment.Center) {
                            if (m.check) Icon(Ic.Check, null, tint = Color.White, modifier = Modifier.size(14.dp))
                        }
                    }
                }
            }
        }
    }

    /** 排序与视图: order + 应用到（此文件夹 / 此文件夹和子文件夹 / 所有文件夹, OpenManager 3.8.43）+ 缩略图. */
    private fun sortDialog() {
        val p = cur
        val dir = (p.loc as? Loc.Local)?.dir?.path
        val sorts = listOf("名称", "修改时间", "大小", "类型")
        var pick by mutableStateOf(Prefs.sortFor(dir))
        var scope by mutableStateOf(if (dir != null && Prefs.folderSorts.any { it.substringBefore('\t') == dir }) Prefs.folderSorts.first { it.substringBefore('\t') == dir }.split('\t')[2].toInt() else if (Prefs.smartSort) 1 else 0)
        var thumbs by mutableStateOf(Prefs.thumbs)
        Ui.dialog.value = {
            io.github.zwsys.yunkit.ui.MxDialog("排序与视图", dir) {
                Text("排序方式", fontSize = 13.sp, color = C.Text3)
                Row(Modifier.padding(vertical = 6.dp).horizontalScroll(rememberScrollState())) { sorts.forEachIndexed { i, t -> Chip(t, pick == i) { pick = i } } }
                Text("应用到", fontSize = 13.sp, color = C.Text3, modifier = Modifier.padding(top = 6.dp))
                Row(Modifier.padding(vertical = 6.dp).horizontalScroll(rememberScrollState())) {
                    Chip("仅此文件夹", scope == 1) { scope = 1 }
                    Chip("此文件夹和子文件夹", scope == 2) { scope = 2 }
                    Chip("所有文件夹", scope == 0) { scope = 0 }
                }
                if (Prefs.smartSort) Text("现在是智能排序：根目录按名称、文件夹里按时间。选「所有文件夹」会关掉它。", fontSize = 11.sp, color = C.Text3)
                Text("视图", fontSize = 13.sp, color = C.Text3, modifier = Modifier.padding(top = 6.dp))
                Row(Modifier.padding(vertical = 6.dp)) { Chip("图片 / 视频缩略图", thumbs) { thumbs = !thumbs } }
                io.github.zwsys.yunkit.ui.DialogButtons("确定") {
                    Ui.dismiss()
                    Prefs.setSort(dir, pick, if (dir == null) 0 else scope)
                    Prefs.thumbs = thumbs
                    panes.forEach { it.refresh() }
                }
            }
        }
    }

    /** 导出文件列表: the visible list as a text file in the same folder (name, size, modified). */
    private fun exportList(p: Pane) {
        val l = p.loc
        val dir = (l as? Loc.Local)?.dir?.takeIf { it.canWrite() } ?: File(storageRoot, "Download")
        val vis = p.visible()
        Ui.task("正在导出…") {
            val out = io {
                val f = FileOps.unique(dir, "文件列表_" + java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US).format(java.util.Date()) + ".txt")
                f.writeText(buildString {
                    appendLine("# ${l.display}  （${vis.size} 项，导出于 ${FileOps.date(System.currentTimeMillis())}）")
                    appendLine("名称\t类型\t大小\t字节\t修改时间")
                    vis.forEach { n -> appendLine("${n.name}\t${if (n.isDir) "文件夹" else n.kind.name}\t${if (n.isDir) "" else FileOps.size(n.size)}\t${if (n.isDir) "" else n.size}\t${if (n.mtime > 0) FileOps.date(n.mtime) else ""}") }
                })
                f
            }
            p.refresh(); other.refresh()
            Ui.message("已导出", out.path, "定位") { FileManagerScreen.locate(out) }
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
        if (p.elevatedView && !n.isDir) {
            Ui.task("正在读取（${Elevated.mode.label}）…") {
                val f = io { Elevated.readToCache(n.file!!.path) }
                if (FileTypes.isTextual(n.kind)) Nav.push(TextEditorScreen.forFile(f, n.name, n.file!!.path + "（只读副本）", readOnly = true))
                else Opener.open(f, n.name, null, null)
            }
            return
        }
        if (n.isDir && p.elevatedView && l is Loc.Local) { p.go(Loc.Local(n.file!!)); p.forceElevated = true; p.refresh(); return }
        if (n.isDir) {
            when (l) {
                is Loc.Local -> p.go(Loc.Local(n.file!!))
                is Loc.InZip -> p.go(Loc.InZip(l.archive, n.entry!!, l.back))
            }
            return
        }
        // .apks / .xapk / .apkm: offer AntiSplit first (browsing stays one tap away).
        if (l is Loc.Local && FileTypes.ext(n.name) in ApkActions.SPLIT_EXTS) { ApkActions.menu(n.file!!) { file -> p.go(Loc.InZip(file, "", l)) }; return }
        if (l is Loc.Local && FileTypes.kind(n.name) == Kind.Archive && FileTypes.isBrowsableArchive(n.name)) { p.go(Loc.InZip(n.file!!, "", l)); return }
        withLocal(p, n) { f, putBack ->
            Opener.open(f, n.name, putBack, browse = { file -> p.go(Loc.InZip(file, "", p.loc)) })
        }
    }

    /** 「定位」: show [dir] in the active pane and highlight [name]. */
    fun reveal(dir: File, name: String?) {
        while (Nav.stack.size > 1 && Nav.top !== this) Nav.pop()
        val p = cur
        val same = (p.loc as? Loc.Local)?.dir?.path == dir.path
        if (!same) p.go(Loc.Local(dir))
        p.highlight = name
        p.filter = ""
        p.refresh()   // re-list after setting highlight so the new file shows up and gets scrolled to
    }

    companion object {
        fun iconFor(k: Kind) = FileIcons.icon(k)

        /** Jump to the file manager (root of the back stack) at [file]'s folder with the file highlighted. */
        fun locate(file: File) {
            val fm = Nav.stack.firstOrNull() as? FileManagerScreen ?: return
            if (file.isDirectory) fm.reveal(file, null) else fm.reveal(file.parentFile ?: storageRoot, file.name)
        }
    }
}

/** Decides what to do with a file by type. Shared by the file manager and search results. */
object Opener {
    fun open(f: File, name: String = f.name, putBack: (suspend (File) -> Unit)? = null, browse: ((File) -> Unit)? = null) {
        lastBrowse = browse
        History.openFile(f.path)
        if (FileTypes.ext(name) == io.github.zwsys.yunkit.fs.Crypto.EXT) {
            Ui.choose(name, listOf("解密查看（不保存明文）", "解密到同一文件夹", "作为普通文件打开")) { i ->
                when (i) { 0 -> FileCrypt.openEncrypted(f); 1 -> FileCrypt.decrypt(listOf(f)) { (Nav.stack.firstOrNull() as? FileManagerScreen)?.panes?.forEach { it.refresh() } }; else -> other(f, name, putBack) }
            }
            return
        }
        if (FileTypes.ext(name) == "mtp") {
            Ui.choose(name, listOf("安装 MT 插件", "作为压缩包查看")) { i -> if (i == 0) io.github.zwsys.yunkit.mtp.MtPluginsScreen.installFile(f) else if (browse != null) browse(f) else other(f, name, putBack) }
            return
        }
        if (FileTypes.ext(name) in Sqlite.EXTS || (FileTypes.kind(name) == Kind.Other && Sqlite.isSqlite(f))) {
            if (Sqlite.isSqlite(f)) { Nav.push(SqliteScreen(f, name, putBack)); return }
        }
        when (FileTypes.kind(name)) {
            Kind.Apk -> apkMenu(f, browse)
            Kind.Archive -> when {
                io.github.zwsys.yunkit.fs.Archives.supported(name) -> archive(f, name)
                !FileTypes.isBrowsableArchive(name) -> other(f, name, putBack)
                browse != null -> browse(f)
                else -> Ui.toast("请在文件管理中打开压缩包")
            }
            Kind.Dex -> Nav.push(DexClassesScreen(f))
            Kind.Image -> Nav.push(ImageScreen(f, name))
            Kind.Pdf -> Nav.push(PdfScreen(f, name))
            Kind.Html -> Nav.push(HtmlScreen(name, f, onSource = { text(f, name, putBack) }))
            Kind.Doc, Kind.Slides, Kind.Sheet, Kind.Ebook -> office(f, name, putBack)
            Kind.Text -> when (FileTypes.ext(name)) {
                "txt" -> text(f, name, putBack)   // 1.4: plain editor by default; 小说阅读器 is in 打开方式
                "md", "markdown", "mdown" -> Ui.task("正在读取…") {
                    val t = io { TextIO.load(f).text }
                    Nav.push(HtmlScreen.markdown(f, t) { text(f, name, putBack) })
                }
                "csv", "tsv" -> Nav.push(SheetScreen(f, name) { listOf(io.github.zwsys.yunkit.docs.Sheets.csv(TextIO.load(f).text)) })
                else -> text(f, name, putBack)
            }
            Kind.Code -> text(f, name, putBack)
            Kind.Video -> Nav.push(VideoScreen(f, name))
            Kind.Audio -> Nav.push(AudioScreen(f, name))
            Kind.Font -> Ui.choose(name, listOf("用其他应用打开", "作为文本打开")) { i ->
                if (i == 0) io.github.zwsys.yunkit.MainActivity.openExternal(f) else text(f, name, putBack)
            }
            Kind.Keystore -> Ui.message("密钥库", "可在「工具 → APK 签名」中选择此文件作为签名密钥库。")
            else -> other(f, name, putBack)
        }
    }

    /** 7z / tar / gz / bz2 / xz: look inside, extract here or into a folder. */
    fun archive(f: File, name: String) {
        val A = io.github.zwsys.yunkit.fs.Archives
        val dir = f.parentFile?.takeIf { it.canWrite() } ?: File(storageRoot, "YunKit/out")
        val sub = FileOps.unique(dir, A.baseName(name))
        val opts = listOf("解压到 ${sub.name}/", "解压到当前文件夹", "查看内容", "用其他应用打开")
        Ui.choose(name, opts) { i ->
            when (i) {
                0, 1 -> {
                    val dest = if (i == 0) sub else dir
                    lateinit var go: (CharArray?) -> Unit
                    go = { pw ->
                        Ui.task("正在解压…") {
                            try {
                                val n = io { A.extract(f, dest, pw ?: pw7z[f.path]) { Ui.progress(it) } }
                                Ui.message("解压完成", "$n 个文件 → ${dest.path}", "定位") { FileManagerScreen.locate(dest) }
                            } catch (t: Throwable) {
                                if (A.needsPassword(t)) askPassword(name, pw != null) { p -> pw7z[f.path] = p; go(p) } else throw t
                            }
                        }
                    }
                    go(null)
                }
                2 -> {
                    lateinit var look: (CharArray?) -> Unit
                    look = { pw ->
                        Ui.task("正在读取…") {
                            try {
                                val l = io { A.list(f, password = pw ?: pw7z[f.path]) }
                                Ui.message("${name}（${l.size} 个文件）", l.take(300).joinToString("\n") { (n, s) -> if (s >= 0) "$n  ${FileOps.size(s)}" else n } + if (l.size > 300) "\n…" else "")
                            } catch (t: Throwable) {
                                if (A.needsPassword(t)) askPassword(name, pw != null) { p -> pw7z[f.path] = p; look(p) } else throw t
                            }
                        }
                    }
                    look(null)
                }
                3 -> io.github.zwsys.yunkit.MainActivity.openExternal(f)
            }
        }
    }

    /** Passwords typed this session, so a 7z asks only once (OpenManager 3.8.42). */
    private val pw7z = HashMap<String, CharArray>()

    private fun askPassword(name: String, wrong: Boolean, then: (CharArray) -> Unit) =
        Ui.input(if (wrong) "密码不对，再试一次" else "「$name」需要密码", "", "压缩包密码") { p -> if (p.isNotEmpty()) then(p.toCharArray()) }

    /** TXT → novel reader (with an 「编辑」 button that opens the text editor). */
    fun reader(f: File, name: String, putBack: (suspend (File) -> Unit)?) {
        Nav.push(ReaderScreen(f, name, { io.github.zwsys.yunkit.docs.Books.txt(TextIO.load(f).text, name.substringBeforeLast('.')) }) { text(f, name, putBack) })
    }

    private fun head(f: File, n: Int = 8): ByteArray = try { f.inputStream().use { val b = ByteArray(n); val r = it.read(b); b.copyOf(maxOf(r, 0)) } } catch (_: Exception) { ByteArray(0) }

    /** Office & e-book files. The real format is sniffed: many ".doc" files are really DOCX, RTF or HTML. */
    fun office(f: File, name: String, putBack: (suspend (File) -> Unit)?) {
        val h = head(f)
        val zip = h.size >= 2 && h[0] == 'P'.code.toByte() && h[1] == 'K'.code.toByte()
        val ole = io.github.zwsys.yunkit.docs.Ole.isOle(h)
        val textStart = String(h, Charsets.ISO_8859_1).trimStart()
        val ext = FileTypes.ext(name)
        val D = io.github.zwsys.yunkit.docs.Legacy
        fun unsupported(what: String) = Ui.choose("$what 暂不支持内置预览", listOf("用其他应用打开", "作为文本打开")) { i ->
            if (i == 0) io.github.zwsys.yunkit.MainActivity.openExternal(f) else text(f, name, putBack)
        }
        when (FileTypes.kind(name)) {
            Kind.Doc -> when {
                ext == "odt" && zip -> Nav.push(DocScreen(f, name) { D.odt(f) })
                zip -> Nav.push(DocScreen(f, name) { io.github.zwsys.yunkit.docs.Docx.read(f) })
                ole -> Nav.push(DocScreen(f, name) { D.doc(f) })
                textStart.startsWith("{\\rtf") -> Nav.push(DocScreen(f, name) { D.rtf(f) })
                textStart.startsWith("<") || textStart.startsWith("MIME") -> Nav.push(HtmlScreen(name, f, onSource = { text(f, name, putBack) }))
                else -> unsupported("这种文档格式")
            }
            Kind.Slides -> when {
                zip && ext != "odp" -> Nav.push(SlidesScreen(f, name, { io.github.zwsys.yunkit.docs.Pptx.read(f) }))
                ole -> Nav.push(SlidesScreen(f, name, { legacyDeck(D.ppt(f)) }, note = "旧版 .ppt 只显示每页文字，不显示图片和版式"))
                else -> unsupported("这种演示文稿格式")
            }
            Kind.Sheet -> when {
                zip && ext != "ods" -> Nav.push(SheetScreen(f, name) { io.github.zwsys.yunkit.docs.Sheets.xlsx(f) })
                !zip && !ole && (textStart.startsWith("<")) -> Nav.push(HtmlScreen(name, f, onSource = { text(f, name, putBack) }))
                !zip && !ole -> Nav.push(SheetScreen(f, name) { listOf(io.github.zwsys.yunkit.docs.Sheets.csv(TextIO.load(f).text)) })
                else -> unsupported("旧版 .xls / .et / .ods 表格")
            }
            Kind.Ebook -> when {
                ext == "epub" && zip -> Nav.push(ReaderScreen(f, name, { io.github.zwsys.yunkit.docs.Books.epub(f) }))
                else -> unsupported("${ext.uppercase()} 电子书")
            }
            else -> text(f, name, putBack)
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

    private fun other(f: File, name: String, putBack: (suspend (File) -> Unit)?) = OpenWith.show(f, name, putBack, lastBrowse)

    /** The file manager's "browse as archive" callback for the file being opened (for 打开方式 → 压缩包). */
    private var lastBrowse: ((File) -> Unit)? = null

    fun apkMenu(f: File, browse: ((File) -> Unit)?) = ApkActions.menu(f, browse)
}

