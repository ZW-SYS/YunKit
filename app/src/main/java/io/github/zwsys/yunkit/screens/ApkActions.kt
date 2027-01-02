package io.github.zwsys.yunkit.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import io.github.zwsys.yunkit.ui.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.size
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.zwsys.yunkit.YunKitApp
import io.github.zwsys.yunkit.apk.ApkEdit
import io.github.zwsys.yunkit.apk.ApkSign
import io.github.zwsys.yunkit.apk.Keys
import io.github.zwsys.yunkit.dex.ToastInject
import io.github.zwsys.yunkit.fs.FileOps
import io.github.zwsys.yunkit.fs.FileTypes
import io.github.zwsys.yunkit.ui.C
import io.github.zwsys.yunkit.ui.CardGroup
import io.github.zwsys.yunkit.ui.Centered
import io.github.zwsys.yunkit.ui.CheckRow
import io.github.zwsys.yunkit.ui.Chip
import io.github.zwsys.yunkit.ui.Field
import io.github.zwsys.yunkit.ui.IconBtn
import io.github.zwsys.yunkit.ui.Ic
import io.github.zwsys.yunkit.ui.Lang
import io.github.zwsys.yunkit.ui.Line
import io.github.zwsys.yunkit.ui.Loading
import io.github.zwsys.yunkit.ui.Nav
import io.github.zwsys.yunkit.ui.Page
import io.github.zwsys.yunkit.ui.PrimaryButton
import io.github.zwsys.yunkit.ui.Screen
import io.github.zwsys.yunkit.ui.Ui
import io.github.zwsys.yunkit.ui.appearIn
import io.github.zwsys.yunkit.ui.bigStack
import io.github.zwsys.yunkit.ui.io
import java.io.File

/**
 * The APK 功能 menu (what OpenManager / MT show on tapping an APK), in YunKit's own Miuix style.
 * Every editing action writes a NEW unsigned APK beside the original and then offers
 * 「用默认密钥签名」 / 「定位」, so nothing is ever overwritten.
 */
object ApkActions {
    val SPLIT_EXTS = setOf("apks", "xapk", "apkm")

    /** MT-style: an info card (icon, name, version, package, size) with 查看 / 功能 / 安装 underneath. */
    fun menu(f: File, browse: ((File) -> Unit)? = null) {
        if (FileTypes.ext(f.name) in SPLIT_EXTS) { splitMenu(f, browse); return }
        Ui.dialog.value = { ApkDialog(f, browse) }
    }

    private val FEATURES = listOf(
        "快速编辑" to Ic.Edit, "克隆 APK" to Ic.Copy, "查看组件" to Ic.List,
        "AndroidManifest.xml" to Ic.FileCode, "翻译模式（resources.arsc）" to Ic.Text, "Dex 编辑" to Ic.Dex,
        "反编译为 Java" to Ic.Java, "Apktool 反编译" to Ic.Extract, "注入 Toast" to Ic.Info,
        "签名" to Ic.Key, "校验签名" to Ic.Check, "Zipalign 对齐" to Ic.Align,
        "资源表 ARSC" to Ic.Grid, "RES 混淆" to Ic.Key,
        "XML 编辑" to Ic.FileCode, "XML 搜索" to Ic.Search, "资源查询" to Ic.Search,
        "Dex 工具" to Ic.Dex, "跟踪器扫描" to Ic.Eye, "计算哈希" to Ic.Check,
    )

    @Composable
    private fun ApkDialog(f: File, browse: ((File) -> Unit)?) {
        var b by androidx.compose.runtime.remember { mutableStateOf<ApkEdit.Basic?>(null) }
        var showAll by androidx.compose.runtime.remember { mutableStateOf(false) }
        LaunchedEffect(f.path) { b = try { io { ApkEdit.basic(f) } } catch (_: Throwable) { null } }
        io.github.zwsys.yunkit.ui.MxDialog(b?.label?.ifEmpty { null } ?: f.name) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                io.github.zwsys.yunkit.ui.FileIcon(io.github.zwsys.yunkit.fs.Kind.Apk, f, 52.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    val x = b
                    Text(x?.packageName ?: "正在读取…", fontSize = 13.sp, color = C.Text, fontFamily = FontFamily.Monospace, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (x != null) Text("版本 ${x.versionName}（${x.versionCode}）· SDK ${x.minSdk}–${x.targetSdk}", fontSize = 12.sp, color = C.Text2)
                    Text(FileOps.size(f.length()) + (x?.let { " · ${it.dexCount} 个 dex" } ?: "") + (if (x?.split != null) " · 拆分包" else ""), fontSize = 12.sp, color = C.Text3)
                }
            }
            Spacer(Modifier.height(14.dp))
            // 3 × N grid of feature tiles (collapsed to the first 6 until 「更多」).
            val list = if (showAll) FEATURES else FEATURES.take(6)
            list.chunked(3).forEach { row ->
                Row(Modifier.fillMaxWidth()) {
                    row.forEach { (label, icon) ->
                        Column(Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).clickable { Ui.dismiss(); run(f, label, browse) }.padding(vertical = 10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally) {
                            androidx.compose.material3.Icon(icon, null, tint = C.Blue, modifier = Modifier.size(24.dp))
                            Text(label.substringBefore("（").replace("AndroidManifest.xml", "清单"), fontSize = 12.sp, color = C.Text, maxLines = 1, modifier = Modifier.padding(top = 4.dp))
                        }
                    }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
            if (!showAll) Text("更多功能 ▾", fontSize = 13.sp, color = C.Blue, modifier = Modifier.align(Alignment.CenterHorizontally).clickable { showAll = true }.padding(8.dp))
            Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp)) {
                top.yukonga.miuix.kmp.basic.TextButton("信息", { Ui.dismiss(); Nav.push(ApkInfoScreen(f)) }, modifier = Modifier.weight(1f))
                if (browse != null) top.yukonga.miuix.kmp.basic.TextButton("查看", { Ui.dismiss(); browse(f) }, modifier = Modifier.weight(1f))
                top.yukonga.miuix.kmp.basic.TextButton("安装", { Ui.dismiss(); io.github.zwsys.yunkit.MainActivity.install(f) }, modifier = Modifier.weight(1f),
                    colors = top.yukonga.miuix.kmp.basic.ButtonDefaults.textButtonColorsPrimary())
            }
        }
    }

    private fun run(f: File, what: String, browse: ((File) -> Unit)?) {
        when (what) {
            "APK 信息" -> Nav.push(ApkInfoScreen(f))
            "浏览内容" -> browse?.invoke(f)
            "快速编辑" -> Nav.push(QuickEditScreen(f, clone = false))
            "克隆 APK" -> Nav.push(QuickEditScreen(f, clone = true))
            "查看组件" -> Nav.push(ComponentsScreen(f))
            "AndroidManifest.xml" -> manifest(f)
            "翻译模式（resources.arsc）" -> TranslateScreen.open(f)
            "Dex 编辑" -> DexClassesScreen.openApk(f)
            "反编译为 Java" -> { Ui.toast("选中一个类后点「查看 Java」"); DexClassesScreen.openApk(f) }
            "Apktool 反编译" -> decompile(f)
            "注入 Toast" -> toast(f)
            "签名" -> Nav.push(SignScreen(f))
            "校验签名" -> ApkTools.verify(f)
            "Zipalign 对齐" -> ApkTools.zipalign(f)
            "资源表 ARSC" -> Nav.push(ArscEditScreen(f))
            "RES 混淆" -> protect(f)
            "XML 编辑" -> Nav.push(XmlListScreen(f))
            "XML 搜索" -> Nav.push(XmlSearchScreen(f))
            "资源查询" -> Nav.push(ArscQueryScreen(f))
            "Dex 工具" -> DexToolsUi.menu(f)
            "跟踪器扫描" -> Nav.push(TrackerScreen(f.name, listOf(f)))
            "计算哈希" -> Nav.push(HashScreen(f))
            "安装" -> io.github.zwsys.yunkit.MainActivity.install(f)
        }
    }

    private fun protect(f: File) {
        Ui.dialog.value = {
            var keepManifest by androidx.compose.runtime.remember { mutableStateOf(true) }
            var zip by androidx.compose.runtime.remember { mutableStateOf(false) }
            io.github.zwsys.yunkit.ui.MxDialog("RES 资源混淆", "重命名资源目录 / 文件、混淆资源表，增加反编译难度。只对你自己的 APK 用，别拿去改别人的包。") {
            io.github.zwsys.yunkit.ui.CheckRow("保留 AndroidManifest（更稳，推荐）", keepManifest) { keepManifest = it }
            io.github.zwsys.yunkit.ui.CheckRow("混淆 ZIP 结构（更强，可能有兼容问题）", zip) { zip = it }
            io.github.zwsys.yunkit.ui.DialogButtons("开始混淆") {
                Ui.dismiss()
                Ui.task("正在混淆…") {
                    val out = outFile(f, "protected")
                    val km = keepManifest; val z = zip
                    io { ApkEdit.protect(f, out, km, z) { Ui.progress(it) } }
                    done("混淆完成", out, "签名后即可安装。注意：混淆过的包仍可被静态分析，只是更麻烦。")
                }
            }
        } }
    }

    private fun splitMenu(f: File, browse: ((File) -> Unit)?) {
        val opts = listOfNotNull("直接安装（所有拆分一起装）", "AntiSplit：合并为单个 APK", if (browse != null) "浏览内容" else null)
        Ui.choose(f.name, opts) { i -> when { opts[i].startsWith("直接安装") -> io.github.zwsys.yunkit.apps.Installer.start(f); opts[i].startsWith("AntiSplit") -> antiSplit(f); else -> browse?.invoke(f) } }
    }

    // ---- output helpers ---------------------------------------------------------------------------

    /** A free output file beside [src] (or in YunKit/out when that folder is read-only, e.g. /data/app). */
    fun outFile(src: File, suffix: String, ext: String = "apk"): File {
        val base = if (src.name == "base.apk" && src.parentFile?.path?.startsWith("/data/") == true) "app" else src.name.substringBeforeLast('.')
        val dir = src.parentFile?.takeIf { it.canWrite() } ?: File(storageRoot, "YunKit/out").apply { mkdirs() }
        return FileOps.unique(dir, "${base}_$suffix.$ext")
    }

    /** Result dialog for a freshly written unsigned APK: sign it with the default key, or locate it. */
    fun done(title: String, out: File, detail: String = "") {
        Ui.dialog.value = {
            io.github.zwsys.yunkit.ui.MessageDialog(title,
                "输出：${out.path}\n大小：${FileOps.size(out.length())}" + (if (detail.isNotEmpty()) "\n\n$detail" else "") +
                    "\n\n输出未签名，安装前需要签名。",
                listOf("用默认密钥签名" to { signDefault(out) }, "定位" to { FileManagerScreen.locate(out) }))
        }
    }

    fun signDefault(apk: File) {
        val out = FileOps.unique(apk.parentFile!!, apk.name.substringBeforeLast('.').removeSuffix("_unsigned") + "_signed.apk")
        Ui.task("正在签名…") {
            val key = io { Keys.defaultKey(ApkTools.keyDir()) }
            io { ApkSign.sign(apk, out, key, ApkSign.Options(true, true, true)) }
            val r = io { ApkSign.verify(out) }
            Ui.message(if (r.ok) "签名完成" else "签名后校验未通过",
                "输出：${out.path}\n校验：" + (if (r.ok) "通过（${r.schemes.joinToString(" + ")}）" else r.errors.take(5).joinToString("\n")) +
                    "\n\n用的是云匣默认测试密钥；它和原应用的签名不同，需要先卸载原应用才能覆盖安装（克隆的包名不同则可并存）。",
                "安装") { io.github.zwsys.yunkit.MainActivity.install(out) }
        }
    }

    // ---- actions ------------------------------------------------------------------------------------

    fun manifest(f: File) {
        var out: File? = null
        Nav.push(io.github.zwsys.yunkit.screens.TextEditorScreen("AndroidManifest.xml", f.name + " · 资源名已解析", Lang.Xml,
            loader = {
                io {
                    try { ApkEdit.manifestXml(f) }
                    catch (e: Throwable) { "<!-- 资源表解析失败，退回基础解码：${e.message} -->\n" + io.github.zwsys.yunkit.apk.Axml.decode(io.github.zwsys.yunkit.fs.ZipIndex.read(f).readBytes("AndroidManifest.xml")) }
                }
            },
            saver = { text ->
                val o = out ?: outFile(f, "manifest").also { out = it }
                io { ApkEdit.saveManifest(f, o, text) }
                done("清单已写入新 APK", o, "原 APK 未改动。再次保存会覆盖这个输出文件。")
            }))
    }

    fun decompile(f: File) {
        val def = FileOps.unique(f.parentFile?.takeIf { it.canWrite() } ?: File(storageRoot, "YunKit/out").apply { mkdirs() },
            (if (f.name == "base.apk") "app" else f.name.substringBeforeLast('.')) + "_src")
        Ui.confirm("Apktool 反编译", "把资源解码为 XML、代码反汇编为 smali，输出到：\n${def.path}\n\n改完后对该文件夹用「更多 → Apktool 回编译」打包。大应用可能需要几分钟。", "开始") {
            Ui.task("正在反编译…") {
                io { bigStack { ApkEdit.decompile(f, def) { Ui.progress(it) } } }
                Ui.message("反编译完成", "输出：${def.path}\n\n· AndroidManifest.xml、resources/（资源 XML）\n· smali/（代码）\n· root/（其他文件）\n\n改完后对该文件夹用「更多 → Apktool 回编译」。", "定位") { FileManagerScreen.locate(def) }
            }
        }
    }

    fun rebuild(dir: File) {
        if (!ApkEdit.isDecompiledDir(dir)) { Ui.message("不是反编译目录", "该文件夹里没有云匣 / APKEditor 反编译生成的 AndroidManifest.xml 与 resources / smali 目录。"); return }
        val out = FileOps.unique(dir.parentFile!!, dir.name.removeSuffix("_src") + "_rebuilt.apk")
        Ui.task("正在回编译…") {
            io { bigStack { ApkEdit.build(dir, out) { Ui.progress(it) } } }
            done("回编译完成", out)
        }
    }

    fun antiSplit(input: File) {
        val out = FileOps.unique(input.parentFile?.takeIf { it.canWrite() } ?: File(storageRoot, "YunKit/out").apply { mkdirs() },
            input.name.substringBeforeLast('.').ifEmpty { input.name } + "_merged.apk")
        Ui.confirm("AntiSplit 合并", "把 ${input.name} 里的 base 与各个拆分 APK（语言、屏幕密度、架构）合并成一个可直接安装的 APK：\n${out.name}", "合并") {
            Ui.task("正在合并…") {
                io { ApkEdit.antiSplit(input, out) { Ui.progress(it) } }
                done("合并完成", out)
            }
        }
    }

    fun toast(f: File) {
        Ui.task("正在读取清单…") {
            val b = io { ApkEdit.basic(f) }
            val act = b.mainActivity ?: throw java.io.IOException("这个 APK 没有启动 Activity（没有桌面图标的应用无法注入）")
            Ui.choose("注入 Toast · ${act.substringAfterLast('.')}", listOf("注入：启动时显示一条提示", "移除云匣注入的提示")) { c ->
                if (c == 1) inject(f, act, "", remove = true)
                else Ui.input("提示内容", "由云匣修改", "启动 ${act.substringAfterLast('.')} 时弹出") { msg ->
                    if (msg.isBlank()) Ui.toast("内容为空") else inject(f, act, msg, remove = false)
                }
            }
        }
    }

    private fun inject(f: File, act: String, msg: String, remove: Boolean) {
        val out = outFile(f, if (remove) "notoast" else "toast")
        Ui.task(if (remove) "正在移除…" else "正在注入…") {
            try { io { bigStack { ToastInject.apply(f, out, act, msg, long = true, remove = remove) { Ui.progress(it) } } } }
            catch (e: Throwable) { out.delete(); throw e }
            done(if (remove) "已移除" else "已注入", out, "启动 Activity：$act")
        }
    }
}

/** 快速编辑 / 克隆：manifest fields (and the app name in resources) without a full decompile. */
class QuickEditScreen(private val f: File, private val clone: Boolean) : Screen() {
    private var info by mutableStateOf<ApkEdit.Basic?>(null)
    private var err by mutableStateOf<String?>(null)
    private var label by mutableStateOf("")
    private var pkg by mutableStateOf("")
    private var vcode by mutableStateOf("")
    private var vname by mutableStateOf("")
    private var minSdk by mutableStateOf("")
    private var targetSdk by mutableStateOf("")
    private var debuggable by mutableStateOf(false)
    private var extractLibs by mutableStateOf(false)
    private var signAfter by mutableStateOf(true)

    @Composable
    override fun Content() {
        LaunchedEffect(Unit) {
            if (info != null) return@LaunchedEffect
            try {
                val b = io { ApkEdit.basic(f) }
                info = b
                label = if (clone) b.label + " 分身" else b.label
                pkg = if (clone) ApkEdit.suggestClonePackage(b.packageName) else b.packageName
                vcode = b.versionCode.toString(); vname = b.versionName
                minSdk = b.minSdk.toString(); targetSdk = b.targetSdk.toString()
                debuggable = b.debuggable; extractLibs = b.extractNativeLibs ?: false
            } catch (e: Throwable) { err = Ui.errText(e) }
        }
        Page(if (clone) "克隆 APK" else "快速编辑", f.name, large = true) { mod ->
            val b = info
            when {
                err != null -> Centered("无法读取", err)
                b == null -> Loading("正在解析清单…")
                else -> Column(Modifier.fillMaxSize().then(mod).verticalScroll(rememberScrollState())) {
                    if (b.split != null) Text("这是拆分 APK（split: ${b.split}），修改它通常没有意义。请先对整个 .apks 做 AntiSplit。",
                        fontSize = 12.sp, color = C.Red, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
                    CardGroup(if (clone) "新的身份" else "基本") {
                        Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                            Field(label, { label = it }, "应用名" + if (b.labelIsResource) "（资源字符串，所有语言一起改）" else "")
                            Spacer(Modifier.height(8.dp))
                            Field(pkg, { pkg = it.trim() }, "包名")
                            if (clone || pkg != b.packageName) Text("改包名会同时改 provider authorities、应用自定义权限和 taskAffinity，相对类名先补全。用了签名校验 / 硬编码包名的应用可能无法运行。",
                                fontSize = 12.sp, color = C.Text3, modifier = Modifier.padding(top = 4.dp))
                        }
                    }
                    if (!clone) {
                        CardGroup("版本与 SDK") {
                            Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                                Row {
                                    Field(vcode, { vcode = it.filter(Char::isDigit) }, "版本号", Modifier.weight(1f))
                                    Spacer(Modifier.width(8.dp))
                                    Field(vname, { vname = it }, "版本名", Modifier.weight(1f))
                                }
                                Spacer(Modifier.height(8.dp))
                                Row {
                                    Field(minSdk, { minSdk = it.filter(Char::isDigit) }, "最低 SDK", Modifier.weight(1f))
                                    Spacer(Modifier.width(8.dp))
                                    Field(targetSdk, { targetSdk = it.filter(Char::isDigit) }, "目标 SDK", Modifier.weight(1f))
                                }
                            }
                        }
                        CardGroup("开关") {
                            CheckRow("可调试（android:debuggable）", debuggable) { debuggable = it }
                            CheckRow("安装时解压原生库（extractNativeLibs）", extractLibs) { extractLibs = it }
                        }
                    }
                    CardGroup("输出") {
                        CheckRow("完成后用云匣默认密钥签名", signAfter) { signAfter = it }
                        Text("原 APK 不会被修改；输出写在同一文件夹（只读位置则写到 YunKit/out）。", fontSize = 12.sp, color = C.Text3,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                        PrimaryButton(if (clone) "生成克隆" else "保存修改", Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) { save(b) }
                    }
                    Spacer(Modifier.height(40.dp))
                }
            }
        }
    }

    private fun save(b: ApkEdit.Basic) {
        val p = pkg.trim()
        try { ApkEdit.checkPackageName(p) } catch (e: Exception) { Ui.toast(e.message ?: "包名不对"); return }
        if (clone && p == b.packageName) { Ui.toast("克隆需要换一个包名"); return }
        val e = ApkEdit.Edit(
            label = label.takeIf { it != b.label && it.isNotBlank() },
            packageName = p.takeIf { it != b.packageName },
            versionCode = vcode.toIntOrNull()?.takeIf { it != b.versionCode && !clone },
            versionName = vname.takeIf { it != b.versionName && !clone },
            minSdk = minSdk.toIntOrNull()?.takeIf { it != b.minSdk && !clone },
            targetSdk = targetSdk.toIntOrNull()?.takeIf { it != b.targetSdk && !clone },
            debuggable = debuggable.takeIf { it != b.debuggable && !clone },
            extractNativeLibs = extractLibs.takeIf { it != (b.extractNativeLibs ?: false) && !clone },
        )
        if (e == ApkEdit.Edit()) { Ui.toast("没有修改"); return }
        val out = ApkActions.outFile(f, if (clone) "clone" else "edited")
        Ui.task(if (clone) "正在生成克隆…" else "正在写入…") {
            try { io { ApkEdit.quickEdit(f, out, e) } } catch (t: Throwable) { out.delete(); throw t }
            if (signAfter) {
                val signed = FileOps.unique(out.parentFile!!, out.name.substringBeforeLast('.') + "_signed.apk")
                val key = io { Keys.defaultKey(ApkTools.keyDir()) }
                io { ApkSign.sign(out, signed, key, ApkSign.Options(true, true, true)) }
                io { out.delete() }
                Ui.message(if (clone) "克隆完成" else "修改完成", "输出（已用默认密钥签名）：\n${signed.path}" +
                    if (clone) "\n\n新包名 $p，可以和原应用同时安装。" else "\n\n签名与原应用不同，覆盖安装前需先卸载原应用。",
                    "安装") { io.github.zwsys.yunkit.MainActivity.install(signed) }
            } else ApkActions.done(if (clone) "克隆完成" else "修改完成", out)
        }
    }
}

/** 查看组件：activities / services / receivers / providers with exported state and intent actions. */
class ComponentsScreen(private val f: File) : Screen() {
    private var list by mutableStateOf<List<ApkEdit.Component>?>(null)
    private var perms by mutableStateOf<List<String>>(emptyList())
    private var err by mutableStateOf<String?>(null)
    private var kind by mutableStateOf("activity")
    private var q by mutableStateOf("")

    private val kinds = listOf("activity" to "Activity", "service" to "服务", "receiver" to "广播接收器", "provider" to "内容提供器", "activity-alias" to "别名", "perm" to "权限")

    @Composable
    override fun Content() {
        LaunchedEffect(Unit) {
            if (list != null) return@LaunchedEffect
            try { list = io { ApkEdit.components(f) }; perms = io { ApkEdit.permissions(f) } } catch (e: Throwable) { err = Ui.errText(e) }
        }
        val all = list
        Page("查看组件", f.name, large = true) { mod ->
            Column(Modifier.padding(horizontal = 16.dp)) {
                androidx.compose.foundation.layout.Box(Modifier.fillMaxWidth().background(C.Fill, RoundedCornerShape(10.dp))) { SmallField(q, { q = it }, "按类名 / action 过滤") }
                Row(Modifier.padding(vertical = 8.dp).horizontalScroll(rememberScrollState())) {
                    kinds.forEach { (k, n) ->
                        val c = if (k == "perm") perms.size else all?.count { it.kind == k } ?: 0
                        Chip("$n $c", kind == k) { kind = k }
                    }
                }
            }
            Line()
            when {
                err != null -> Centered("无法读取", err)
                all == null -> Loading("正在解析清单…")
                kind == "perm" -> {
                    val ps = perms.filter { q.isEmpty() || it.contains(q, true) }
                    if (ps.isEmpty()) Centered("没有权限") else LazyColumn(Modifier.fillMaxSize().then(mod)) {
                        items(ps) { p -> Row(Modifier.fillMaxWidth().clickable { copy(p) }.padding(horizontal = 16.dp, vertical = 10.dp)) { Text(p, fontSize = 13.sp, fontFamily = FontFamily.Monospace) } }
                    }
                }
                else -> {
                    val items = all.filter { it.kind == kind && (q.isEmpty() || it.name.contains(q, true) || it.actions.any { a -> a.contains(q, true) }) }
                    if (items.isEmpty()) Centered("没有此类组件") else LazyColumn(Modifier.fillMaxSize().then(mod)) {
                        items(items, key = { it.kind + it.name }) { c ->
                            Column(Modifier.fillMaxWidth().clickable { menu(c) }.padding(horizontal = 16.dp, vertical = 9.dp)) {
                                Text(c.name.substringAfterLast('.'), fontSize = 15.sp, color = if (c.enabled) C.Text else C.Text3, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(c.name, fontSize = 11.sp, color = C.Text3, fontFamily = FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                                val tags = buildList {
                                    when (c.exported) { true -> add("已导出"); false -> add("未导出"); null -> if (c.actions.isNotEmpty()) add("隐式导出") }
                                    if (!c.enabled) add("已禁用")
                                    if ("android.intent.action.MAIN" in c.actions) add("启动入口")
                                    c.extra?.let { add(it) }
                                }
                                if (tags.isNotEmpty()) Text(tags.joinToString(" · "), fontSize = 11.sp, color = if (c.exported == true || (c.exported == null && c.actions.isNotEmpty())) C.Blue else C.Text2)
                                c.actions.take(3).forEach { Text(it, fontSize = 11.sp, color = C.Text2, fontFamily = FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                                if (c.actions.size > 3) Text("… 共 ${c.actions.size} 个 action", fontSize = 11.sp, color = C.Text3)
                            }
                        }
                    }
                }
            }
        }
    }

    private fun menu(c: ApkEdit.Component) {
        Ui.choose(c.name.substringAfterLast('.'), listOf("复制类名", "在 Dex 编辑器中查找")) { i ->
            if (i == 0) copy(c.name) else { copy(c.name); Ui.toast("类名已复制，可在 Dex 编辑器里过滤"); DexClassesScreen.openApk(f) }
        }
    }

    private fun copy(s: String) {
        val cm = YunKitApp.app.getSystemService(android.content.ClipboardManager::class.java)
        cm?.setPrimaryClip(android.content.ClipData.newPlainText("text", s)); Ui.toast("已复制")
    }
}

/** 翻译模式：every string resource next to its translation in one locale; edit, then write a new APK. */
class TranslateScreen(f0: File, private val locale: String) : Screen() {
    /** Base APK: the original first, then the last written output so later saves keep earlier ones. */
    private var f = f0
    companion object {
        private val COMMON = listOf("zh-rCN" to "简体中文", "zh-rTW" to "繁体中文（台湾）", "zh-rHK" to "繁体中文（香港）", "en" to "英语", "ja" to "日语", "ko" to "韩语",
            "ru" to "俄语", "es" to "西班牙语", "fr" to "法语", "de" to "德语", "pt-rBR" to "葡萄牙语（巴西）", "vi" to "越南语", "in" to "印尼语")

        fun open(f: File) {
            Ui.task("正在读取资源表…") {
                val have = io { ApkEdit.stringLocales(f) }
                val opts = have.map { q -> "$q  " + (COMMON.firstOrNull { it.first == q }?.second ?: "已有") } +
                    COMMON.filter { it.first !in have }.map { "${it.first}  ${it.second}（新增）" } + listOf("其他语言代码…")
                Ui.choose("翻译成哪种语言", opts) { i ->
                    if (i == opts.lastIndex) Ui.input("语言限定符", "zh-rCN", "如 zh-rCN、ja、pt-rBR") { q -> if (q.isNotBlank()) Nav.push(TranslateScreen(f, q.trim())) }
                    else Nav.push(TranslateScreen(f, opts[i].substringBefore("  ")))
                }
            }
        }
    }

    private var list by mutableStateOf<List<ApkEdit.Str>?>(null)
    private var err by mutableStateOf<String?>(null)
    private val edits = mutableStateMapOf<Int, String>()
    private var q by mutableStateOf("")
    private var onlyMissing by mutableStateOf(false)

    override fun onBack(): Boolean {
        if (edits.isEmpty()) return false
        Ui.confirm("放弃 ${edits.size} 条修改？", "还没有写入 APK。", "放弃", danger = true) { edits.clear(); Nav.pop() }
        return true
    }

    @Composable
    override fun Content() {
        LaunchedEffect(Unit) {
            if (list != null) return@LaunchedEffect
            try { list = io { ApkEdit.strings(f, locale) } } catch (e: Throwable) { err = Ui.errText(e) }
        }
        val all = list
        Page("翻译模式 · $locale", all?.let { "${it.size} 条字符串 · 已改 ${edits.size}" } ?: f.name, large = true, onBack = { if (!onBack()) Nav.pop() },
            actions = { IconBtn(Ic.Save, "写入 APK", { save() }, tint = if (edits.isEmpty()) C.Text3 else C.Blue) }) { mod ->
            Column(Modifier.padding(horizontal = 16.dp)) {
                androidx.compose.foundation.layout.Box(Modifier.fillMaxWidth().background(C.Fill, RoundedCornerShape(10.dp))) { SmallField(q, { q = it }, "搜索名称 / 原文 / 译文") }
                Row(Modifier.padding(vertical = 8.dp)) {
                    Chip("只看未翻译", onlyMissing) { onlyMissing = !onlyMissing }
                    Chip("用原文填充未翻译", false) { fillMissing() }
                    Chip("插件翻译", false) { pluginTranslate() }
                }
            }
            Line()
            when {
                err != null -> Centered("无法读取", err)
                all == null -> Loading("正在读取字符串…")
                else -> {
                    val items = all.filter { s ->
                        val t = edits[s.id] ?: s.translated
                        (!onlyMissing || t == null) && (q.isEmpty() || s.name.contains(q, true) || s.base.contains(q, true) || (t?.contains(q, true) ?: false))
                    }
                    if (items.isEmpty()) Centered("没有匹配的字符串") else LazyColumn(Modifier.fillMaxSize().then(mod)) {
                        items(items, key = { it.id }) { s ->
                            val t = edits[s.id] ?: s.translated
                            Column(Modifier.fillMaxWidth().clickable { edit(s) }.padding(horizontal = 16.dp, vertical = 8.dp)) {
                                Text(s.name, fontSize = 11.sp, color = C.Text3, fontFamily = FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(s.base, fontSize = 14.sp, color = C.Text2, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                Text(t ?: "未翻译", fontSize = 14.sp, color = when { s.id in edits -> C.Blue; t == null -> C.Red; else -> C.Text }, maxLines = 3, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }

    private fun edit(s: ApkEdit.Str) {
        Ui.input(s.name, edits[s.id] ?: s.translated ?: s.base, "原文：" + s.base.take(80)) { v -> edits[s.id] = v }
    }

    /** MT 翻译插件：翻译当前还没有译文（也没有手改）的字符串。 */
    private fun pluginTranslate() {
        val l = list ?: return
        val todo = l.filter { it.translated == null && it.id !in edits && it.base.isNotBlank() }.associate { it.id to it.base }
        if (todo.isEmpty()) { Ui.toast("没有未翻译的字符串"); return }
        io.github.zwsys.yunkit.mtp.MtTranslate.run(todo) { res -> edits.putAll(res) }
    }

    private fun fillMissing() {
        val l = list ?: return
        var n = 0
        l.forEach { s -> if (s.translated == null && s.id !in edits) { edits[s.id] = s.base; n++ } }
        Ui.toast("已填充 $n 条")
    }

    private fun save() {
        if (edits.isEmpty()) { Ui.toast("没有修改"); return }
        val out = ApkActions.outFile(f, "translated")
        val snapshot = edits.toMap()
        Ui.task("正在写入 ${snapshot.size} 条译文…") {
            try { io { ApkEdit.saveStrings(f, out, locale, snapshot) } } catch (t: Throwable) { out.delete(); throw t }
            edits.clear()
            f = out
            list = io { ApkEdit.strings(out, locale) }
            ApkActions.done("译文已写入", out, "语言：$locale，共 ${snapshot.size} 条。继续修改会在这个输出的基础上另存新文件。")
        }
    }
}

// ================================================================================================
// ARSC 资源表编辑器（全量）
// ================================================================================================

class ArscEditScreen(private val f: File) : Screen() {
    private var types by androidx.compose.runtime.mutableStateOf<List<ApkEdit.ResType>?>(null)
    private var err by androidx.compose.runtime.mutableStateOf<String?>(null)
    private var work = f

    @androidx.compose.runtime.Composable
    override fun Content() {
        androidx.compose.runtime.LaunchedEffect(work) { try { types = io { ApkEdit.resTypes(work) } } catch (e: Throwable) { err = Ui.errText(e) } }
        io.github.zwsys.yunkit.ui.Page("资源表（ARSC）", work.name) { mod ->
            val t = types
            when {
                err != null -> Centered("打不开资源表", err)
                t == null -> Loading()
                t.isEmpty() -> Centered("这个 APK 没有 resources.arsc")
                else -> androidx.compose.foundation.lazy.LazyColumn(androidx.compose.ui.Modifier.fillMaxSize().then(mod)) {
                    items(t.size) { i ->
                        val rt = t[i]
                        io.github.zwsys.yunkit.ui.ArrowRow("${rt.type}", "${rt.pkg} · ${rt.count} 条") { Nav.push(TypeScreen(rt.pkg, rt.type)) }
                    }
                }
            }
        }
    }

    inner class TypeScreen(private val pkg: String, private val type: String) : Screen() {
        private var rows by androidx.compose.runtime.mutableStateOf<List<ApkEdit.ResRow>?>(null)
        private var q by androidx.compose.runtime.mutableStateOf("")
        private suspend fun load() { rows = io { ApkEdit.resEntries(work, pkg, type) } }
        @androidx.compose.runtime.Composable
        override fun Content() {
            androidx.compose.runtime.LaunchedEffect(Unit) { try { load() } catch (e: Throwable) { Ui.error(e) } }
            io.github.zwsys.yunkit.ui.Page(type, pkg) { mod ->
                androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxWidth().background(C.Fill)) { SmallField(q, { q = it }, "过滤资源名") }
                val r = rows?.filter { q.isEmpty() || it.name.contains(q, true) }
                if (r == null) Loading() else androidx.compose.foundation.lazy.LazyColumn(androidx.compose.ui.Modifier.fillMaxSize().then(mod)) {
                    items(r.size) { i ->
                        val row = r[i]
                        androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.fillMaxWidth().clickable { edit(row) }.padding(horizontal = 16.dp, vertical = 9.dp)) {
                            androidx.compose.foundation.layout.Row {
                                Text("@$type/${row.name}", fontSize = 14.sp, color = C.Text, modifier = androidx.compose.ui.Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                                Text(row.config, fontSize = 11.sp, color = C.Blue)
                            }
                            Text("0x%08X  ·  %s".format(row.resId, row.value), fontSize = 11.sp, color = C.Text3, fontFamily = FontFamily.Monospace, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
        private fun edit(row: ApkEdit.ResRow) {
            if (row.complex) { Ui.message("复合值", "@$type/${row.name} 是样式 / 数组 / 插件等复合值，暂不支持在这里直接改。可用「翻译模式」或 Apktool。"); return }
            Ui.input("@$type/${row.name}（${row.config}）", row.value, "新的值") { v ->
                Ui.task("正在保存…") {
                    val out = ApkActions.outFile(f, "arsc")
                    io { ApkEdit.setResValue(work, out, row.resId, row.config, v) }
                    work = out; load()
                    Ui.message("已写入新 APK", "输出：${out.path}\n未签名，安装前需签名。", "签名") { ApkActions.signDefault(out) }
                }
            }
        }
    }
}
