package io.github.zwsys.yunkit.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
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
import androidx.compose.foundation.verticalScroll
import io.github.zwsys.yunkit.ui.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.zwsys.yunkit.BuildConfig
import io.github.zwsys.yunkit.fs.FileOps
import io.github.zwsys.yunkit.fs.FileTypes
import io.github.zwsys.yunkit.fs.Prefs
import io.github.zwsys.yunkit.ui.C
import io.github.zwsys.yunkit.ui.Centered
import io.github.zwsys.yunkit.ui.Chip
import io.github.zwsys.yunkit.ui.FileIcon
import io.github.zwsys.yunkit.ui.Ic
import io.github.zwsys.yunkit.ui.IconBtn
import io.github.zwsys.yunkit.ui.KV
import io.github.zwsys.yunkit.ui.Line
import io.github.zwsys.yunkit.ui.ListRow
import io.github.zwsys.yunkit.ui.Loading
import io.github.zwsys.yunkit.ui.Nav
import io.github.zwsys.yunkit.ui.PrimaryButton
import io.github.zwsys.yunkit.ui.Screen
import io.github.zwsys.yunkit.ui.Section
import io.github.zwsys.yunkit.ui.TopBar
import io.github.zwsys.yunkit.ui.Page
import io.github.zwsys.yunkit.ui.CardGroup
import io.github.zwsys.yunkit.ui.ArrowRow
import io.github.zwsys.yunkit.ui.Ui
import io.github.zwsys.yunkit.ui.io
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

/** Minimal local file picker used by tools (choose APK / dex / keystore / output dir). */
class PickFileScreen(
    private val title: String,
    start: File = storageRoot,
    private val accept: (File) -> Boolean,
    private val pickDir: Boolean = false,
    private val onPick: (File) -> Unit,
) : Screen() {
    private var dir by mutableStateOf(start)
    private var items by mutableStateOf<List<File>>(emptyList())
    private var err by mutableStateOf<String?>(null)

    override fun onBack(): Boolean {
        val p = dir.parentFile ?: return false
        if (dir.path == "/") return false
        dir = p; return true
    }

    @Composable
    override fun Content() {
        LaunchedEffect(dir) {
            try {
                items = io { (io.github.zwsys.yunkit.fs.PathFallback.list(dir) ?: throw java.io.IOException("无法读取此文件夹（可点右上角输入路径跳转）")).filter { Prefs.showHidden || !it.name.startsWith(".") }
                    .filter { it.isDirectory || (!pickDir && accept(it)) }
                    .sortedWith(compareByDescending<File> { it.isDirectory }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }) }
                err = null
            } catch (e: Throwable) { err = Ui.errText(e); items = emptyList() }
        }
        Column(Modifier.fillMaxSize().background(C.Bg)) {
            TopBar(title, dir.path) {
                IconBtn(Ic.Edit, "输入路径", {
                    Ui.input("跳转到目录", dir.path, "输入绝对路径，~ 表示内部存储") { raw ->
                        val f = io.github.zwsys.yunkit.fs.PathFallback.resolve(raw, dir) ?: return@input
                        if (f.isFile) { if (pickDir || !accept(f)) dir = f.parentFile ?: dir else { Nav.pop(); onPick(f) } }
                        else dir = f
                    }
                })
                if (pickDir) IconBtn(Ic.Check, "选择此文件夹", { Nav.pop(); onPick(dir) }, tint = C.Blue)
            }
            if (pickDir) Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("当前：${dir.path}", fontSize = 12.sp, color = C.Text3, maxLines = 2, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                PrimaryButton("选择此文件夹") { Nav.pop(); onPick(dir) }
            }
            Line()
            if (err != null) Centered("无法打开", err)
            LazyColumn(Modifier.fillMaxSize()) {
                if (dir.parentFile != null) item { ListRow("..", "上级目录", Ic.Up) { dir = dir.parentFile!! } }
                items(items, key = { it.path }) { f ->
                    val k = FileTypes.kind(f.name, f.isDirectory)
                    ListRow(f.name, if (f.isDirectory) null else FileOps.size(f.length()), leading = { FileIcon(k, f, 26.dp) }) {
                        if (f.isDirectory) dir = f else { Nav.pop(); onPick(f) }
                    }
                }
            }
        }
    }
}

class ToolsScreen(private val fm: FileManagerScreen? = null) : Screen() {
    @Composable
    override fun Content() {
        Page("工具", large = true) { mod ->
            Column(Modifier.fillMaxSize().then(mod).verticalScroll(rememberScrollState())) {
                CardGroup("可用") {
                    ArrowRow("APK 签名", "默认密钥或导入 JKS / PKCS12 / BKS，V1–V3", Ic.Key) { pickApk("选择要签名的 APK") { Nav.push(SignScreen(it)) } }
                    ArrowRow("APK 优化（Zipalign 对齐）", "4 字节对齐，.so 按 4096 页对齐", Ic.Align) { pickApk("选择要对齐的 APK / ZIP") { ApkTools.zipalign(it) } }
                    ArrowRow("APK 信息", "包名、版本、权限、签名证书", Ic.Info) { pickApk("选择 APK") { Nav.push(ApkInfoScreen(it)) } }
                    ArrowRow("签名校验", "用 apksig 校验 APK 签名", Ic.Check) { pickApk("选择 APK") { ApkTools.verify(it) } }
                    ArrowRow("APK 快速编辑", "应用名、包名、版本、SDK，不用反编译", Ic.Edit) { pickApk("选择 APK") { Nav.push(QuickEditScreen(it, clone = false)) } }
                    ArrowRow("克隆 APK", "换包名生成分身，可与原应用并存", Ic.Copy) { pickApk("选择 APK") { Nav.push(QuickEditScreen(it, clone = true)) } }
                    ArrowRow("翻译模式", "resources.arsc 字符串逐条翻译", Ic.Text) { pickApk("选择 APK") { TranslateScreen.open(it) } }
                    ArrowRow("安装 APKS / XAPK / APKM", "拆分包一次装好，XAPK 的 OBB 数据包自动放好", Ic.Download) {
                        Nav.push(PickFileScreen("选择安装包", accept = { FileTypes.ext(it.name) in setOf("apk", "apks", "xapk", "apkm") }) { io.github.zwsys.yunkit.apps.Installer.start(it) })
                    }
                    ArrowRow("跟踪器与库扫描", "广告 / 统计 / 推送 SDK、开发框架、加固", Ic.Eye) { pickApk("选择 APK") { Nav.push(TrackerScreen(it.name, listOf(it))) } }
                    ArrowRow("XML 编辑", "APK 里任意 xml（布局、清单…）反编译、修改、回写", Ic.FileCode) { pickApk("选择 APK") { Nav.push(XmlListScreen(it)) } }
                    ArrowRow("XML 搜索", "在所有 xml 里搜代码、资源 ID、颜色、整数", Ic.Search) { pickApk("选择 APK") { Nav.push(XmlSearchScreen(it)) } }
                    ArrowRow("生成签名密钥", "RSA 自签名，保存为 .p12", Ic.Key) { Nav.push(PickFileScreen("选择保存的文件夹", accept = { false }, pickDir = true) { KeyGen.dialog(it) }) }
                    ArrowRow("AntiSplit 合并", ".apks / .xapk / .apkm 合并为单个 APK", Ic.Archive) {
                        Nav.push(PickFileScreen("选择拆分包", accept = { FileTypes.ext(it.name) in ApkActions.SPLIT_EXTS }) { ApkActions.antiSplit(it) })
                    }
                    ArrowRow("Apktool 反编译", "资源转 XML、代码转 smali，输出到文件夹", Ic.Extract) { pickApk("选择 APK") { ApkActions.decompile(it) } }
                    ArrowRow("Apktool 回编译", "选择反编译文件夹打包成 APK", Ic.Archive) {
                        Nav.push(PickFileScreen("选择反编译文件夹", accept = { false }, pickDir = true) { ApkActions.rebuild(it) })
                    }
                    ArrowRow("注入 Toast", "启动时弹出一条提示（smali 注入）", Ic.Info) { pickApk("选择 APK") { ApkActions.toast(it) } }
                    ArrowRow("Dex 编辑器", "Smali 浏览、搜索、编辑、回编译", Ic.Dex) { pickDex() }
                    ArrowRow("Smali 转 Java", "在 Dex 编辑器中选类 →「查看 Java（jadx）」", Ic.Java) { pickDex() }
                    ArrowRow("已安装应用", "列出本机应用，查看信息、提取 APK", Ic.Apps) { Nav.push(InstalledAppsScreen()) }
                    ArrowRow("文本编辑器", "新建空白文档，输入内容后保存到任意文件夹", Ic.Edit) {
                        val dir = (fm?.cur?.loc as? io.github.zwsys.yunkit.fs.Loc.Local)?.dir?.takeIf { it.canWrite() } ?: storageRoot
                        Nav.push(TextEditorScreen.newDocument(dir) { saved -> fm?.panes?.forEach { p -> if ((p.loc as? io.github.zwsys.yunkit.fs.Loc.Local)?.dir?.path == saved.parent) p.refresh() } })
                    }
                    ArrowRow("打开文件编辑", "选择已有的文本 / 代码文件", Ic.FileText) {
                        Nav.push(PickFileScreen("选择要编辑的文件", accept = { true }) { f -> Opener.text(f, f.name, null) })
                    }
                    ArrowRow("查找重复文件", "按大小 + 哈希找出内容相同的文件", Ic.Copy) {
                        Nav.push(PickFileScreen("选择要扫描的文件夹", accept = { false }, pickDir = true) { Nav.push(DuplicatesScreen(it)) })
                    }
                    ArrowRow("SQLite 数据库", "浏览表、改单元格、执行 SQL", Ic.Grid) {
                        Nav.push(PickFileScreen("选择数据库", accept = { FileTypes.ext(it.name) in Sqlite.EXTS || !it.name.contains('.') }) { Nav.push(SqliteScreen(it)) })
                    }
                    ArrowRow("十六进制编辑", "任意文件按字节查看、搜索、修改", Ic.Code) {
                        Nav.push(PickFileScreen("选择文件", accept = { true }) { Nav.push(HexScreen(it)) })
                    }
                    ArrowRow("搜索", "在内部存储中按名称 / 正则 / 内容搜索", Ic.Search) {
                        Nav.push(SearchScreen(storageRoot) { dir -> if (fm != null) { Nav.pop(); fm.cur.go(io.github.zwsys.yunkit.fs.Loc.Local(dir)) } })
                    }
                    if (fm != null) ArrowRow("书签", "常用目录与已收藏的文件夹", Ic.Bookmark) { Nav.pop(); fm.bookmarks() }
                }
                CardGroup("文件（1.5.0）") {
                    ArrowRow("回收站", "删除的文件先放这里，可以还原", Ic.Delete) { Nav.push(TrashScreen(fm)) }
                    ArrowRow("最近访问", "打开过的文件和进过的文件夹", Ic.List) { Nav.push(HistoryScreen(fm)) }
                    ArrowRow("文件哈希", "MD5 / SHA-1 / SHA-256 / SHA-512 / CRC32，可校验", Ic.Check) { Nav.push(PickFileScreen("选择文件", accept = { true }) { Nav.push(HashScreen(it)) }) }
                    ArrowRow("文件夹同步", "比较两个文件夹，预览差异后同步", Ic.Swap) { Nav.push(FolderSyncScreen(null, null)) }
                    ArrowRow("清理垃圾", "缓存、空文件夹、日志、已安装过的安装包…", Ic.Delete) { Nav.push(JunkScreen()) }
                    ArrowRow("图片归类", "模糊、太暗、截图、表情包、自拍、合影", Ic.Image) { Nav.push(PhotoSortScreen(storageRoot)) }
                    ArrowRow("打印", "图片、PDF、文本、网页", Ic.FileText) { Nav.push(PickFileScreen("选择要打印的文件", accept = { Printing.canPrint(it) }) { Printing.print(it) }) }
                    ArrowRow("下载管理", "多线程、断点续传、GitHub 加速", Ic.Download) { Nav.push(DownloadsScreen()) }
                }
                CardGroup("安全") {
                    ArrowRow("应用锁", "数字密码 / 指纹，锁云匣或隐藏文件", Ic.Lock) { Nav.push(AppLockScreen()) }
                    ArrowRow("文件加密", "AES-256，选文件加密成 .yenc", Ic.Key) { Nav.push(PickFileScreen("选择要加密的文件", accept = { true }) { FileCrypt.encrypt(listOf(it)) {} }) }
                    ArrowRow("保险库", "加密的私密空间，系统文件选择器里也能用", Ic.Lock) { Nav.push(VaultScreen(fm)) }
                }
                CardGroup("网络") {
                    ArrowRow("网盘", "rclone：OneDrive / Google Drive / Dropbox / S3 / WebDAV…", Ic.Globe) { Nav.push(CloudScreen(fm)) }
                    ArrowRow("定时同步", "文件夹自动同步到网盘 / NAS / 另一个文件夹", Ic.Refresh) { Nav.push(SyncListScreen()) }
                    ArrowRow("远程连接", "SFTP / FTP / WebDAV 浏览、下载、上传", Ic.Folder) { Nav.push(RemoteListScreen(fm)) }
                    ArrowRow("浏览器访问", "电脑浏览器管理手机文件（同一 Wi-Fi）", Ic.Html) { Nav.push(ShareScreen()) }
                    ArrowRow("FTP 服务", "手机作为 FTP 服务器", Ic.Swap) { Nav.push(FtpServerScreen()) }
                }
                CardGroup("系统") {
                    ArrowRow("终端", "应用权限的 sh，可执行命令", Ic.Code) { Nav.push(TerminalScreen((fm?.cur?.loc as? io.github.zwsys.yunkit.fs.Loc.Local)?.dir)) }
                    ArrowRow("提权终端", "Shizuku / Root 下的 sh", Ic.Code, trailingText = io.github.zwsys.yunkit.priv.Elevated.mode.label) {
                        if (io.github.zwsys.yunkit.priv.Elevated.ready) Nav.push(TerminalScreen((fm?.cur?.loc as? io.github.zwsys.yunkit.fs.Loc.Local)?.dir, elevated = true)) else Nav.push(PrivScreen(fm))
                    }
                    ArrowRow("解码器检测", "选一个视频，看本机哪一项解不了", Ic.Video) {
                        Nav.push(PickFileScreen("选择视频", accept = { FileTypes.kind(it.name) in setOf(io.github.zwsys.yunkit.fs.Kind.Video, io.github.zwsys.yunkit.fs.Kind.Audio) }) { Nav.push(CodecCheckScreen(it)) })
                    }
                    ArrowRow("本机解码器列表", "所有音视频解码器及最大分辨率", Ic.List) { Nav.push(DecodersScreen()) }
                    ArrowRow("运行中的进程", "内存占用、结束进程（需 Shizuku / Root）", Ic.List) { Nav.push(ProcessesScreen()) }
                    ArrowRow("Logcat 日志", "实时日志，过滤、导出", Ic.Terminal) { Nav.push(LogcatScreen()) }
                    ArrowRow("预装应用卸载", "按品牌列出，标注能不能卸（需 Shizuku / Root）", Ic.Delete) { Nav.push(DebloatScreen()) }
                    ArrowRow("应用备份", "写清楚 Root / 无 Root 各备份了什么", Ic.Save) { Nav.push(BackupScreen()) }
                    ArrowRow("Intent 拦截器", if (io.github.zwsys.yunkit.InterceptActivity.enabled) "已开启：分享 / 打开方式里会出现「Intent 拦截」" else "已关闭：打开后可以看别的应用发出的 Intent", Ic.Eye) {
                        val on = !io.github.zwsys.yunkit.InterceptActivity.enabled
                        io.github.zwsys.yunkit.InterceptActivity.enabled = on
                        Ui.toast(if (on) "已开启 Intent 拦截器" else "已关闭 Intent 拦截器"); Nav.replace(ToolsScreen(fm))
                    }
                }
                CardGroup("权限") {
                    ArrowRow("Shizuku / Root 授权", "提权查看 / 删除 / 重命名 / 写回受限目录", Ic.Key,
                        trailingText = io.github.zwsys.yunkit.priv.Elevated.mode.label) { Nav.push(PrivScreen(fm)) }
                }
                CardGroup("逆向") {
                    ArrowRow("Dex 对比", "两个 APK / DEX 的新增、删除、修改的类", Ic.Dex) {
                        Nav.push(PickFileScreen("选择旧版（A）", accept = { FileTypes.ext(it.name) in setOf("apk", "dex", "jar") }) { a ->
                            Nav.push(PickFileScreen("选择新版（B）", start = a.parentFile, accept = { FileTypes.ext(it.name) in setOf("apk", "dex", "jar") }) { b -> Nav.push(DexDiffScreen(a, b)) })
                        })
                    }
                    ArrowRow("资源表编辑（ARSC）", "浏览 / 修改所有资源值", Ic.Grid) { pickApk("选择 APK") { Nav.push(ArscEditScreen(it)) } }
                    ArrowRow("资源查询（ARSC）", "按名称 / 值 / 资源 ID 搜索", Ic.Search) { pickApk("选择 APK") { Nav.push(ArscQueryScreen(it)) } }
                    ArrowRow("Arsc 对比", "两个 APK 的资源新增、删除、修改", Ic.Grid) {
                        Nav.push(PickFileScreen("选择旧版（A）", accept = { FileTypes.ext(it.name) == "apk" }) { a ->
                            Nav.push(PickFileScreen("选择新版（B）", start = a.parentFile ?: storageRoot, accept = { FileTypes.ext(it.name) == "apk" }) { b -> Nav.push(ArscDiffScreen(a, b)) })
                        })
                    }
                    ArrowRow("Dex 修复 / 混淆对抗 / 重新划分", "修头部校验、oO0 改成 abc、合并或拆分 dex", Ic.Dex) {
                        Nav.push(PickFileScreen("选择 APK 或 DEX", accept = { FileTypes.ext(it.name) in setOf("apk", "dex") }) { DexToolsUi.menu(it) })
                    }
                    ArrowRow("RES 资源混淆", "重命名资源目录 / 文件，增加反编译难度", Ic.Key) { pickApk("选择 APK") { ApkActions.menu(it) } }
                    ArrowRow("MT 插件", "安装 MT 管理器的 .mtp 插件（v2 / v3）：翻译引擎、编辑器功能", Ic.Plus) { Nav.push(io.github.zwsys.yunkit.mtp.MtPluginsScreen()) }
                    ArrowRow("脚本插件", "自己写的 shell 脚本，出现在文件菜单里", Ic.Code) { Nav.push(PluginsScreen()) }
                }
                CardGroup("开发中") {
                    ArrowRow("Dex 字符串解密", "没有通用办法（要运行 App 自己的解密代码），暂不提供", enabled = false, trailingText = "暂不提供") {}
                }
                Spacer(Modifier.height(32.dp))
            }
        }
    }

    private fun pickDex() = Nav.push(PickFileScreen("选择 APK 或 DEX", accept = { FileTypes.ext(it.name) in setOf("apk", "dex", "jar", "zip") }) { f ->
        if (FileTypes.ext(f.name) == "dex") Nav.push(DexClassesScreen(f)) else DexClassesScreen.openApk(f)
    })

    private fun pickApk(title: String, then: (File) -> Unit) =
        Nav.push(PickFileScreen(title, accept = { FileTypes.ext(it.name) in setOf("apk", "apks", "zip", "jar", "aab") }, onPick = then))
}

/** Installed packages via PackageManager: label, package, version, icon; info / extract base APK. */
class InstalledAppsScreen : Screen() {
    private class App(val label: String, val pkg: String, val version: String, val system: Boolean, val ai: android.content.pm.ApplicationInfo)

    private var all by mutableStateOf<List<App>?>(null)
    private var err by mutableStateOf<String?>(null)
    private var showSystem by mutableStateOf(false)
    private var q by mutableStateOf("")

    @Composable
    override fun Content() {
        LaunchedEffect(all == null) {
            if (all != null) return@LaunchedEffect
            try {
                all = io {
                    val pm = io.github.zwsys.yunkit.YunKitApp.app.packageManager
                    @Suppress("DEPRECATION")
                    pm.getInstalledPackages(0).mapNotNull { pi ->
                        val ai = pi.applicationInfo ?: return@mapNotNull null
                        val label = try { ai.loadLabel(pm).toString() } catch (_: Throwable) { pi.packageName }
                        App(label, pi.packageName, pi.versionName ?: "", (ai.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0, ai)
                    }.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.label })
                }
            } catch (e: Throwable) { err = Ui.errText(e) }
        }
        val list = all?.filter { (showSystem || !it.system) && (q.isEmpty() || it.label.contains(q, true) || it.pkg.contains(q, true)) }
        Page("已安装应用", list?.let { "${it.size} 个" }, large = true) { mod ->
            Column(Modifier.padding(horizontal = 16.dp)) {
                Box(Modifier.fillMaxWidth().background(C.Fill, androidx.compose.foundation.shape.RoundedCornerShape(10.dp))) { SmallField(q, { q = it }, "按名称或包名过滤") }
                Row(Modifier.padding(vertical = 8.dp)) { Chip("显示系统应用", showSystem) { showSystem = !showSystem } }
            }
            Line()
            when {
                err != null -> Centered("无法读取应用列表", err)
                list == null -> Loading()
                list.isEmpty() -> Centered("没有匹配的应用")
                else -> LazyColumn(Modifier.fillMaxSize().then(mod)) {
                    items(list, key = { it.pkg }) { a ->
                        ListRow(a.label, a.pkg + (if (a.version.isNotEmpty()) " · " + a.version else ""), leading = { AppIcon(a.ai) }) { menu(a) }
                    }
                }
            }
        }
    }

    @Composable
    private fun AppIcon(ai: android.content.pm.ApplicationInfo) {
        var bmp by androidx.compose.runtime.remember(ai.packageName) { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
        LaunchedEffect(ai.packageName) { bmp = io.github.zwsys.yunkit.ui.ApkIcons.loadInstalled(ai) }
        val b = bmp
        if (b != null) androidx.compose.foundation.Image(b, null, modifier = Modifier.size(30.dp))
        else androidx.compose.material3.Icon(Ic.Android, null, tint = io.github.zwsys.yunkit.ui.FileIcons.color(io.github.zwsys.yunkit.fs.Kind.Apk), modifier = Modifier.size(30.dp))
    }

    private fun extract(a: App, src: File, dir: File) = Ui.task("正在提取…") {
        val splits = a.ai.splitSourceDirs?.size ?: 0
        val out = io {
            dir.mkdirs()
            val name = (a.label.replace(Regex("[\\\\/:*?\"<>|]"), "_") + "_" + a.version.ifEmpty { a.pkg }).take(80) + ".apk"
            val t = FileOps.unique(dir, name)
            src.inputStream().use { inp -> t.outputStream().use { o -> inp.copyTo(o, 1 shl 16) } }
            t
        }
        Ui.message("已提取", out.path + if (splits > 0) "\n\n注意：此应用还有 ${splits} 个拆分 APK（split），这里只提取了 base.apk。" else "", "定位") {
            FileManagerScreen.locate(out)
        }
    }

    private fun menu(a: App) {
        val src = File(a.ai.sourceDir ?: "")
        val opts = listOf("APK 信息", "提取 APK…（选择保存位置）", "提取 APK 到 YunKit/apks", "复制包名", "APK 功能…（组件、清单、克隆…）",
            "管理（强制停止 / 停用 / 卸载，需 Shizuku 或 Root）", "打开应用", "系统应用详情页",
            "应用详情（组件 / 权限 / AppOps / 冻结）", "备份", "跟踪器与库扫描", "SharedPreferences 编辑（Root）", "查看日志（Logcat）")
        Ui.choose(a.label, opts) { i ->
            when (i) {
                8 -> Nav.push(AppDetailScreen(a.pkg))
                9 -> BackupScreen.start(a.pkg)
                10 -> TrackerScreen.forPackage(a.pkg)
                11 -> if (io.github.zwsys.yunkit.priv.Elevated.ready) Nav.push(PrefsListScreen(a.pkg)) else Nav.push(PrivScreen(null))
                12 -> Nav.push(LogcatScreen(a.pkg))
                4 -> ApkActions.menu(src)
                5 -> AppAdmin.menu(a.label, a.pkg, a.ai.enabled) { all = null }
                6 -> io.github.zwsys.yunkit.YunKitApp.app.packageManager.getLaunchIntentForPackage(a.pkg)?.let {
                    it.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK); io.github.zwsys.yunkit.YunKitApp.app.startActivity(it)
                } ?: Ui.toast("这个应用没有启动入口")
                7 -> io.github.zwsys.yunkit.YunKitApp.app.startActivity(android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    android.net.Uri.parse("package:" + a.pkg)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                0 -> Nav.push(ApkInfoScreen(src))
                1 -> {
                    val def = File(storageRoot, "YunKit/apks").apply { mkdirs() }
                    Nav.push(PickFileScreen("选择提取到的文件夹", start = if (def.isDirectory) def else storageRoot, accept = { false }, pickDir = true) { dir -> extract(a, src, dir) })
                }
                2 -> extract(a, src, File(storageRoot, "YunKit/apks"))
                3 -> {
                    val cm = io.github.zwsys.yunkit.YunKitApp.app.getSystemService(android.content.ClipboardManager::class.java)
                    cm?.setPrimaryClip(android.content.ClipData.newPlainText("package", a.pkg)); Ui.toast("已复制包名")
                }
            }
        }
    }
}

class AboutScreen : Screen() {
    private val egg = io.github.zwsys.yunkit.ui.TripleTap { Nav.push(MissingChildrenScreen()) }
    @Composable
    override fun Content() {
        Page("关于云匣", subtitle = "YunKit ${BuildConfig.VERSION_NAME}（${BuildConfig.VERSION_CODE}）", large = true) { mod ->
            Column(Modifier.fillMaxSize().then(mod).verticalScroll(rememberScrollState())) {
                Text("开源的文件管理器与 APK 逆向工具箱。界面与代码为云匣自写，核心能力来自下列开源项目。", fontSize = 14.sp, color = C.Text2,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
                Row(Modifier.fillMaxWidth().padding(vertical = 14.dp), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.Center) {
                    androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(io.github.zwsys.yunkit.R.drawable.ic_app_badge), null,
                        modifier = Modifier.size(84.dp).clickable { egg.tap() })
                }
                Text("为人民服务", fontSize = 13.sp, color = C.Text3, modifier = Modifier.fillMaxWidth(), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                CardGroup("更新") {
                    io.github.zwsys.yunkit.ui.ArrowRow("检查更新", "从 GitHub（ZW-SYS/YunKit）获取最新版本", Ic.Update) { io.github.zwsys.yunkit.net.Updater.checkNow() }
                    io.github.zwsys.yunkit.ui.ArrowRow("GitHub 仓库", "github.com/ZW-SYS/YunKit", Ic.Globe) { io.github.zwsys.yunkit.MainActivity.openUrl("https://github.com/ZW-SYS/YunKit") }
                    io.github.zwsys.yunkit.ui.ArrowRow("更新记录", "所有版本的发布说明", Ic.List) { io.github.zwsys.yunkit.MainActivity.openUrl("https://github.com/ZW-SYS/YunKit/releases") }
                }
                CardGroup("支持云匣") {
                    io.github.zwsys.yunkit.ui.ArrowRow("喜欢就到 GitHub 点个 Star", "云匣完全免费、开源，一个 Star 就是最好的支持", Ic.Star) { io.github.zwsys.yunkit.MainActivity.openUrl("https://github.com/ZW-SYS/YunKit") }
                }
                CardGroup("作者的其他软件") {
                    AuthorApps.list.forEach { a -> io.github.zwsys.yunkit.ui.ArrowRow(a.name, a.desc, Ic.Star) { io.github.zwsys.yunkit.MainActivity.openUrl(a.url) } }
                }
                CardGroup("项目") {
                    KV("维护者", "张云安（ZW-SYS）")
                    KV("联系邮箱", "cranecloud@hotmail.com")
                    KV("许可证", "GNU GPL-3.0")
                    KV("包名", BuildConfig.APPLICATION_ID, mono = true)
                }
                CardGroup("参考与致谢") {
                    KV("OpenManager", "GPL-3.0 · uamo11（1.1.0 起的 APK 功能菜单、1.4.0 的侧边栏 / 插件商店 / 打开方式 / LocalSend 参照其设计）")
                    KV("LocalSend 协议", "Apache-2.0 / MIT · localsend.org（1.4.0 按公开协议重新实现，不是 LocalSend 官方出品）")
                    KV("MT 管理器插件接口", "mt-plugin-api 3.0.0 · Apache-2.0（L-JINBIN）")
                    KV("Material Files", "GPL-3.0 · Hai Zhang（OpenManager 的基础）")
                    KV("APKEditor / ARSCLib", "Apache-2.0 · REAndroid（清单 / 资源表编辑、AntiSplit、反编译 / 回编译引擎）")
                }
                CardGroup("开源库致谢") {
                    KV("smali / baksmali", "BSD-3-Clause · Google（原作者 JesusFreke）")
                    KV("dexlib2", "BSD-3-Clause")
                    KV("jadx-core", "Apache-2.0 · skylot")
                    KV("apksig", "Apache-2.0 · AOSP")
                    KV("Miuix", "Apache-2.0 · compose-miuix-ui（界面组件）")
                    KV("Shizuku API", "Apache-2.0 · RikkaApps")
                    KV("Jetpack Compose", "Apache-2.0 · Google")
                    KV("Kotlin 协程", "Apache-2.0 · JetBrains")
                    KV("Guava / ANTLR3", "Apache-2.0 / BSD")
                }
                CardGroup("说明") {
                    Text("云匣只提供通用的文件与逆向工具，不包含任何针对特定应用的破解脚本。请只在你有权处理的文件上使用。提权（Shizuku / Root）只在你手动授权后用于查看本机目录。",
                        fontSize = 12.sp, color = C.Text3, modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
                }
                Spacer(Modifier.height(40.dp))
            }
        }
    }
}


/** 推荐作者（张云安 / ZW-SYS）的其他开源软件，点开是 GitHub 仓库。 */
object AuthorApps {
    class App(val name: String, val desc: String, val url: String)
    val list = listOf(
        App("云梭 YunSuo", "安卓多线程下载器，免费 32 线程", "https://github.com/ZW-SYS/YunSuo"),
        App("YunHub", "开源的 GitHub 安卓客户端", "https://github.com/ZW-SYS/YunHub"),
        App("Daphne", "Shizuku 管理器（融合 Shizuku-Next / Dhizuku / 冻结）", "https://github.com/ZW-SYS/Daphne"),
        App("阅读 Max", "legado-with-MD3 二次开发的阅读", "https://github.com/ZW-SYS/legado-with-MD3-Max"),
        App("Deekseep-Custom", "适配 DeepSeek 安卓版的 LSPosed 模块", "https://github.com/ZW-SYS/Deekseep-Custom"),
        App("Kokoro-82M-Android-Plus", "离线语音合成，加了历史记录、深色模式", "https://github.com/ZW-SYS/Kokoro-82M-Android-Plus"),
        App("云安 OS（SereneCloud OS）", "基于 Debian 的 Linux 桌面系统", "https://github.com/ZW-SYS/SereneCloud-OS"),
        App("qwen3-tts-on-termux", "在安卓 ZeroTermux 里跑 Qwen3-TTS（实验）", "https://github.com/ZW-SYS/qwen3-tts-on-termux"),
    )
}

/** MT-style plain settings list. */
class SettingsScreen(private val fm: FileManagerScreen?) : Screen() {
    private var split by mutableStateOf(io.github.zwsys.yunkit.fs.Prefs.split)
    private var mono by mutableStateOf(io.github.zwsys.yunkit.fs.Prefs.monoIcons)
    private var thumbs by mutableStateOf(io.github.zwsys.yunkit.fs.Prefs.thumbs)
    private var hidden by mutableStateOf(io.github.zwsys.yunkit.fs.Prefs.showHidden)
    private var dec by mutableStateOf(io.github.zwsys.yunkit.fs.Prefs.getInt("video.dec", 0))

    @Composable
    override fun Content() {
        val P = io.github.zwsys.yunkit.fs.Prefs
        Page("设置") { mod ->
            Column(Modifier.fillMaxSize().then(mod).verticalScroll(rememberScrollState())) {
                SetHeader("外观")
                run {
                    val LL = io.github.zwsys.yunkit.ui.L
                    val cur = LL.choices.firstOrNull { it.first == LL.setting }?.second ?: LL.setting
                    SetItem("语言 / Language", cur) {
                        Ui.choose("语言 / Language", LL.choices.map { it.second }) { i ->
                            LL.set(LL.choices[i].first)
                            io.github.zwsys.yunkit.MainActivity.activity()?.recreate()
                        }
                    }
                }
                val L = io.github.zwsys.yunkit.ui.Look
                val modes0 = listOf("跟随系统", "浅色", "深色")
                SetItem("深色模式", modes0[L.mode]) { Ui.choose("深色模式", modes0) { i -> L.chooseMode(i) } }
                SetItem("主题色", L.accents[L.accent].first) { Ui.choose("主题色", L.accents.map { it.first }) { i -> L.chooseAccent(i) } }
                SetHeader("界面")
                SetSwitch("左右双窗格并排", "默认开；关掉则单窗格铺满、另一个窗格露边滑动切换", split) { split = it; fm?.changeLayout(it) ?: run { P.split = it } }
                SetSwitch("图片 / 视频缩略图", "在文件列表里直接显示图片和视频的预览", thumbs) { thumbs = it; P.thumbs = it; fm?.panes?.forEach { p -> p.refresh() } }
                SetSwitch("单色文件图标", "像 MT 一样只用灰色图标（APK 仍显示应用图标）", mono) { mono = it; P.monoIcons = it; fm?.panes?.forEach { p -> p.refresh() } }
                SetHeader("文件")
                SetSwitch("显示隐藏文件", "以 . 开头的文件和文件夹", hidden) { hidden = it; P.showHidden = it; fm?.panes?.forEach { p -> p.refresh() } }
                var smart by androidx.compose.runtime.remember { mutableStateOf(P.smartSort) }
                SetSwitch("智能排序", "内部存储根目录按名称，进到文件夹里按修改时间（新的在前）", smart) { smart = it; P.smartSort = it; fm?.panes?.forEach { p -> p.refresh() } }
                SetItem("排序方式", if (smart) "智能排序（已开启）" else listOf("名称", "时间", "大小", "类型")[P.sort]) {
                    Ui.choose("排序方式（所有文件夹）", listOf("名称", "时间", "大小", "类型")) { s -> P.sort = s; P.smartSort = false; smart = false; fm?.panes?.forEach { p -> p.refresh() } }
                }
                SetItem("主页（底栏 ⌂）", P.home ?: "内部存储") { Ui.confirm("重置主页？", "在文件列表右上角菜单里用「设为主页」可设置。", "重置") { P.home = null } }
                SetHeader("媒体")
                val modes = listOf("自动", "硬件优先", "仅硬件（强制硬解）", "软件优先")
                SetItem("视频解码方式", modes[dec]) { Ui.choose("视频解码方式", modes) { i -> dec = i; P.putInt("video.dec", i) } }
                SetItem("本机解码器", "查看所有音视频解码器") { Nav.push(DecodersScreen()) }
                SetHeader("安全与回收站")
                SetItem("应用锁", if (AppLock.enabled) "已开启" else "未开启 · 数字密码 / 指纹") { Nav.push(AppLockScreen()) }
                var trashOn by androidx.compose.runtime.remember { mutableStateOf(io.github.zwsys.yunkit.fs.Trash.enabled) }
                SetSwitch("回收站", "删除的文件先放进回收站，${io.github.zwsys.yunkit.fs.Trash.keepDays} 天后自动清掉", trashOn) { trashOn = it; io.github.zwsys.yunkit.fs.Trash.enabled = it }
                SetItem("打开回收站", null) { Nav.push(TrashScreen(fm)) }
                var histOn by androidx.compose.runtime.remember { mutableStateOf(History.on) }
                SetSwitch("记录最近访问", "打开过的文件和进过的文件夹", histOn) { histOn = it; History.on = it; if (!it) History.clear() }
                SetItem("设置备份与恢复", "导出到文件或网盘，换手机一键恢复") { SettingsBackup.menu() }
                SetHeader("视频播放")
                var bgOn by androidx.compose.runtime.remember { mutableStateOf(P.getBool("video.bg", false)) }
                SetSwitch("后台继续播放", "切走或锁屏还有声音", bgOn) { bgOn = it; P.putBool("video.bg", it) }
                var pipOn by androidx.compose.runtime.remember { mutableStateOf(P.getBool("video.autoPip", false)) }
                SetSwitch("按 Home 键自动画中画", "播放视频时回桌面变成小窗", pipOn) { pipOn = it; P.putBool("video.autoPip", it) }
                SetItem("在线字幕 Token / API Key", "assrt.net / OpenSubtitles，自己注册填一次") { SubtitleSearch.keys {} }
                SetHeader("权限")
                SetItem("Shizuku / Root 授权", io.github.zwsys.yunkit.priv.Elevated.mode.label) { Nav.push(PrivScreen(fm)) }
                SetHeader("网络")
                run {
                    val H = io.github.zwsys.yunkit.net.Http
                    val opts = listOf("自动（推荐）" to "auto", "直连 GitHub" to "direct") + H.PROXIES.map { java.net.URI(it).host to it } + listOf("自定义加速地址…" to "custom")
                    var cur by androidx.compose.runtime.remember { mutableStateOf(P.getString("ghMirror") ?: "auto") }
                    val label = opts.firstOrNull { it.second == cur }?.first ?: P.getString("ghMirrorCustom") ?: cur
                    SetItem("GitHub 加速", "$label · 插件商店、检查更新、下载都走这里") {
                        Ui.choose("GitHub 加速", opts.map { it.first }) { i ->
                            val v = opts[i].second
                            if (v == "custom") Ui.input("自定义加速地址", P.getString("ghMirrorCustom") ?: "https://", "形如 https://xxx.com/ ，云匣会把 GitHub 链接拼在后面") { t ->
                                val u = t.trim(); if (u.startsWith("http")) { P.putString("ghMirrorCustom", u); val pre = if (u.endsWith("/")) u else "$u/"; P.putString("ghMirror", pre); cur = pre }
                            } else { P.putString("ghMirror", v); P.putString("ghMirrorGood", null); cur = v }
                        }
                    }
                }
                SetHeader("更新")
                var auto by androidx.compose.runtime.remember { mutableStateOf(P.autoUpdateCheck) }
                SetSwitch("自动检查更新", "每天打开云匣时看一次 GitHub 上有没有新版本", auto) { auto = it; P.autoUpdateCheck = it }
                SetItem("立即检查更新", "当前 v" + io.github.zwsys.yunkit.BuildConfig.VERSION_NAME) { io.github.zwsys.yunkit.net.Updater.checkNow() }
                SetHeader("作者的其他软件")
                AuthorApps.list.forEach { a -> SetItem(a.name, a.desc) { io.github.zwsys.yunkit.MainActivity.openUrl(a.url) } }
                SetItem("全部开源项目", "github.com/ZW-SYS") { io.github.zwsys.yunkit.MainActivity.openUrl("https://github.com/ZW-SYS?tab=repositories") }
                SetHeader("其他")
                SetItem("关于云匣", "v" + io.github.zwsys.yunkit.BuildConfig.VERSION_NAME) { Nav.push(AboutScreen()) }
                Spacer(Modifier.height(32.dp))
            }
        }
    }

    @Composable private fun SetHeader(t: String) = io.github.zwsys.yunkit.ui.Text(t, fontSize = 13.sp, color = io.github.zwsys.yunkit.ui.C.Blue,
        modifier = Modifier.padding(start = 18.dp, top = 18.dp, bottom = 4.dp))

    @Composable private fun SetItem(title: String, sub: String?, onClick: () -> Unit) {
        Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 12.dp)) {
            io.github.zwsys.yunkit.ui.Text(title, fontSize = 16.sp, color = io.github.zwsys.yunkit.ui.C.Text)
            if (sub != null) io.github.zwsys.yunkit.ui.Text(sub, fontSize = 12.sp, color = io.github.zwsys.yunkit.ui.C.Text3)
        }
    }

    @Composable private fun SetSwitch(title: String, sub: String, on: Boolean, set: (Boolean) -> Unit) {
        Row(Modifier.fillMaxWidth().clickable { set(!on) }.padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                io.github.zwsys.yunkit.ui.Text(title, fontSize = 16.sp, color = io.github.zwsys.yunkit.ui.C.Text)
                io.github.zwsys.yunkit.ui.Text(sub, fontSize = 12.sp, color = io.github.zwsys.yunkit.ui.C.Text3)
            }
            top.yukonga.miuix.kmp.basic.Switch(on, set)
        }
    }
}
