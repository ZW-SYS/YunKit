package io.github.zwsys.yunkit.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.zwsys.yunkit.YunKitApp
import io.github.zwsys.yunkit.apk.ApkMore
import io.github.zwsys.yunkit.dex.DexTools
import io.github.zwsys.yunkit.fs.FileOps
import io.github.zwsys.yunkit.fs.FileTypes
import io.github.zwsys.yunkit.fs.Prefs
import io.github.zwsys.yunkit.ui.ArrowRow
import io.github.zwsys.yunkit.ui.C
import io.github.zwsys.yunkit.ui.CardGroup
import io.github.zwsys.yunkit.ui.Centered
import io.github.zwsys.yunkit.ui.Chip
import io.github.zwsys.yunkit.ui.DialogButtons
import io.github.zwsys.yunkit.ui.Field
import io.github.zwsys.yunkit.ui.Ic
import io.github.zwsys.yunkit.ui.IconBtn
import io.github.zwsys.yunkit.ui.Lang
import io.github.zwsys.yunkit.ui.Line
import io.github.zwsys.yunkit.ui.ListRow
import io.github.zwsys.yunkit.ui.Loading
import io.github.zwsys.yunkit.ui.MxDialog
import io.github.zwsys.yunkit.ui.Nav
import io.github.zwsys.yunkit.ui.Page
import io.github.zwsys.yunkit.ui.PrimaryButton
import io.github.zwsys.yunkit.ui.Screen
import io.github.zwsys.yunkit.ui.Text
import io.github.zwsys.yunkit.ui.Ui
import io.github.zwsys.yunkit.ui.bigStack
import io.github.zwsys.yunkit.ui.io
import kotlinx.coroutines.launch
import java.io.File

// ================================================================================================
// AXml：APK 里任意 xml（布局、清单、drawable…）查看和编辑，保存进新 APK
// ================================================================================================

class XmlListScreen(private val apk: File) : Screen() {
    private var list by mutableStateOf<List<String>?>(null)
    private var q by mutableStateOf("")
    @Composable
    override fun Content() {
        LaunchedEffect(Unit) { list = try { io { ApkMore.xmlEntries(apk) } } catch (e: Throwable) { Ui.error(e); emptyList() } }
        val l = list?.filter { q.isEmpty() || it.contains(q, true) }
        Page("XML 编辑", apk.name, actions = { IconBtn(Ic.Search, "XML 搜索", { Nav.push(XmlSearchScreen(apk)) }) }) { mod ->
            Box(Modifier.padding(12.dp).fillMaxWidth().background(C.Fill, RoundedCornerShape(10.dp))) { SmallField(q, { q = it }, "过滤文件名，如 layout/activity") }
            Line()
            if (l == null) Loading() else LazyColumn(Modifier.fillMaxSize().then(mod)) {
                items(l, key = { it }) { p -> ListRow(p.substringAfterLast('/'), p, icon = Ic.FileCode) { editXml(apk, p) } }
            }
        }
    }

    companion object {
        fun editXml(apk: File, path: String, line: Int = 0) {
            var out: File? = null
            Nav.push(TextEditorScreen(path.substringAfterLast('/'), apk.name + " · " + path, Lang.Xml,
                loader = { io { if (path == "AndroidManifest.xml") io.github.zwsys.yunkit.apk.ApkEdit.manifestXml(apk) else io.github.zwsys.yunkit.apk.ApkEdit.xmlEntry(apk, path) } },
                saver = { text ->
                    val o = out ?: ApkActions.outFile(apk, "xml").also { out = it }
                    io { ApkMore.saveXml(apk, o, path, text) }
                    ApkActions.done("已写入新 APK", o, "$path 已重新编码。原 APK 未改动；再次保存会覆盖这个输出文件。")
                }))
        }
    }
}

class XmlSearchScreen(private val apk: File) : Screen() {
    private var q by mutableStateOf("")
    private var mode by mutableIntStateOf(0)
    private var regex by mutableStateOf(false)
    private var hits by mutableStateOf<List<ApkMore.XmlHit>?>(null)
    private var prog by mutableStateOf("")
    private val modes = listOf("代码", "资源 ID", "颜色", "整数")

    @Composable
    override fun Content() {
        Page("XML 搜索", apk.name) { mod ->
            Column(Modifier.padding(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f).background(C.Fill, RoundedCornerShape(10.dp))) { SmallField(q, { q = it }, "搜索内容") }
                    Spacer(Modifier.width(8.dp)); PrimaryButton("搜索", enabled = q.isNotBlank()) { run() }
                }
                Row(Modifier.padding(top = 8.dp).horizontalScroll(rememberScrollState())) { modes.forEachIndexed { i, t -> Chip(t, mode == i) { mode = i } }; Chip("正则", regex) { regex = !regex } }
            }
            Line()
            val h = hits
            when {
                h == null && prog.isNotEmpty() -> Loading("正在搜索… $prog")
                h == null -> Centered("在 APK 的所有 xml 里搜索", "代码：反编译成文本后按字面找；资源 ID 填 7f0a0012；颜色填 ff0000")
                h.isEmpty() -> Centered("没有找到")
                else -> LazyColumn(Modifier.fillMaxSize().then(mod)) {
                    items(h.size) { i -> val x = h[i]; ListRow(x.text, "${x.path} · 第 ${x.line} 行", icon = Ic.FileCode) { XmlListScreen.editXml(apk, x.path, x.line) } }
                }
            }
        }
    }

    private fun run() { hits = null; prog = "…"; Ui.scope.launch2 { hits = io { ApkMore.searchXml(apk, q.trim(), mode, regex, { prog = it }) }; prog = "" } }
}

// ================================================================================================
// Arsc 资源查询 / Arsc 对比
// ================================================================================================

class ArscQueryScreen(private val apk: File) : Screen() {
    private var all by mutableStateOf<List<ApkMore.ResAll>?>(null)
    private var q by mutableStateOf("")
    @Composable
    override fun Content() {
        LaunchedEffect(Unit) { all = try { io { ApkMore.resAll(apk) } } catch (e: Throwable) { Ui.error(e); emptyList() } }
        val qq = q.trim().lowercase().removePrefix("0x").removePrefix("@")
        val l = all?.let { a -> if (qq.isEmpty()) a.take(300) else a.filter { it.name.lowercase().contains(qq) || it.value.lowercase().contains(qq) || "%08x".format(it.id).contains(qq) || it.type.contains(qq) }.take(2000) }
        Page("资源查询", apk.name + (all?.let { " · ${it.size} 项" } ?: "")) { mod ->
            Box(Modifier.padding(12.dp).fillMaxWidth().background(C.Fill, RoundedCornerShape(10.dp))) { SmallField(q, { q = it }, "名称 / 值 / 资源 ID（7f0a…）/ 类型") }
            Line()
            if (l == null) Loading() else LazyColumn(Modifier.fillMaxSize().then(mod)) {
                items(l.size) { i -> val r = l[i]
                    ListRow("${r.type}/${r.name}", "0x%08x · %s · %s".format(r.id, r.config, r.value.take(120)), icon = Ic.Grid) {
                        YunKitApp.app.getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(android.content.ClipData.newPlainText("res", "@${r.type}/${r.name}  0x%08x  ${r.value}".format(r.id)))
                        Ui.toast("已复制")
                    }
                }
            }
        }
    }
}

class ArscDiffScreen(private val a: File, private val b: File) : Screen() {
    private var d by mutableStateOf<ApkMore.ArscDiff?>(null)
    private var tab by mutableIntStateOf(0)
    @Composable
    override fun Content() {
        LaunchedEffect(Unit) { d = try { io { ApkMore.arscDiff(a, b) } } catch (e: Throwable) { Ui.error(e); null } }
        val x = d
        Page("Arsc 对比", "${a.name} ↔ ${b.name}") { mod ->
            if (x == null) Loading("正在解析两个资源表…") else {
                Row(Modifier.padding(12.dp).horizontalScroll(rememberScrollState())) {
                    Chip("修改 ${x.changed.size}", tab == 0) { tab = 0 }; Chip("新增 ${x.added.size}", tab == 1) { tab = 1 }; Chip("删除 ${x.removed.size}", tab == 2) { tab = 2 }
                }
                Text("相同 ${x.same} 项", fontSize = 12.sp, color = C.Text3, modifier = Modifier.padding(horizontal = 16.dp))
                Line()
                LazyColumn(Modifier.fillMaxSize().then(mod)) {
                    when (tab) {
                        0 -> items(x.changed.size) { i -> val (o, n) = x.changed[i]; ListRow(o.key, "A：${o.value.take(80)}\nB：${n.value.take(80)}", icon = Ic.Edit) { Ui.message(o.key, "A（${a.name}）：\n${o.value}\n\nB（${b.name}）：\n${n.value}") } }
                        1 -> items(x.added.size) { i -> val r = x.added[i]; ListRow(r.key, r.value.take(120), icon = Ic.Plus, iconTint = C.Blue) {} }
                        else -> items(x.removed.size) { i -> val r = x.removed[i]; ListRow(r.key, r.value.take(120), icon = Ic.Delete, iconTint = C.Red) {} }
                    }
                }
            }
        }
    }
}

// ================================================================================================
// 生成签名密钥
// ================================================================================================

object KeyGen {
    fun dialog(dir: File) {
        Ui.dialog.value = {
            var alias by remember { mutableStateOf("key0") }
            var pass by remember { mutableStateOf("") }
            var cn by remember { mutableStateOf("") }
            var org by remember { mutableStateOf("") }
            var years by remember { mutableIntStateOf(30) }
            var bits by remember { mutableIntStateOf(2048) }
            var name by remember { mutableStateOf("release.p12") }
            MxDialog("生成签名密钥", "RSA 自签名证书，保存为 PKCS12（.p12），云匣和 apksigner 都能用") {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Field(name, { name = it }, "文件名"); Spacer(Modifier.height(6.dp))
                    Field(alias, { alias = it }, "别名（alias）"); Spacer(Modifier.height(6.dp))
                    Field(pass, { pass = it }, "密码（至少 6 位，密钥和密钥库同一个）", password = true); Spacer(Modifier.height(6.dp))
                    Field(cn, { cn = it }, "名字（CN），如 你的名字或网名"); Spacer(Modifier.height(6.dp))
                    Field(org, { org = it }, "组织（O），可空")
                    Row(Modifier.padding(top = 8.dp)) { listOf(25, 30, 50).forEach { y -> Chip("$y 年", years == y) { years = y } }; listOf(2048, 4096).forEach { b -> Chip("RSA $b", bits == b) { bits = b } } }
                    Text("密钥一旦用来发布应用就不要丢：换了密钥，用户就没法覆盖更新。请把 .p12 和密码另外备份。", fontSize = 11.sp, color = C.Text3, modifier = Modifier.padding(top = 6.dp))
                }
                DialogButtons("生成") {
                    if (pass.length < 6) { Ui.toast("密码至少 6 位"); return@DialogButtons }
                    if (cn.isBlank()) { Ui.toast("请填名字"); return@DialogButtons }
                    Ui.dismiss()
                    Ui.task("正在生成 RSA-$bits…") {
                        val f = FileOps.unique(dir, FileOps.validName(name.ifBlank { "release.p12" }).let { if (it.endsWith(".p12") || it.endsWith(".pfx")) it else "$it.p12" })
                        io { ApkMore.generateKeystore(f, alias.trim().ifEmpty { "key0" }, pass.toCharArray(), "CN=${cn.trim()}" + if (org.isNotBlank()) ", O=${org.trim()}" else "", years, bits) }
                        Ui.message("已生成", "${f.path}\n别名：$alias\n\n签名时在「APK 签名」里选这个文件，输入密码即可。", "定位") { FileManagerScreen.locate(f) }
                    }
                }
            }
        }
    }
}

// ================================================================================================
// Dex 修复 / 混淆对抗 / 重新划分
// ================================================================================================

object DexToolsUi {
    fun menu(f: File) = Ui.choose("Dex 工具 · ${f.name}", listOf("Dex 修复（修头部校验、去无效数据）", "Dex 混淆对抗（oO0 / 不可见字符 → abc）", "Dex 重新划分（合并 / 拆分）")) { i ->
        when (i) {
            0 -> run(f, "repair", "Dex 修复") { out, work, log -> DexTools.repair(f, out, work, log) }
            1 -> run(f, "deobf", "Dex 混淆对抗") { out, work, log -> DexTools.deobfuscate(f, out, work, log) }
            else -> Ui.choose("重新划分", listOf("合并成尽量少的 dex", "拆成 2 个", "拆成 4 个", "拆成 8 个")) { k ->
                val n = listOf(0, 2, 4, 8)[k]
                run(f, if (n == 0) "merged" else "split$n", "Dex 重新划分") { out, work, log -> DexTools.repartition(f, out, work, n, log) }
            }
        }
    }

    private fun run(f: File, suffix: String, title: String, job: (File, File, (String) -> Unit) -> DexTools.Report) {
        val isDex = FileTypes.ext(f.name) == "dex"
        val out = ApkActions.outFile(f, suffix, if (isDex) "dex" else "apk")
        Ui.task("$title…") {
            val r = io { bigStack { job(out, File(FileOps.cacheDir("dextools"), System.nanoTime().toString())) { Ui.progress(it) } } }
            if (isDex) Ui.message(title, r.lines.joinToString("\n") + "\n\n输出：${out.path}", "定位") { FileManagerScreen.locate(out) }
            else ApkActions.done(title + "完成", out, r.lines.joinToString("\n"))
        }
    }
}

// ================================================================================================
// 代码流程图
// ================================================================================================

class FlowScreen(private val title: String, private val blocks: List<DexTools.Block>) : Screen() {
    @Composable
    override fun Content() {
        val st = rememberLazyListState()
        val scope = rememberCoroutineScope()
        Page("流程图", title) { mod ->
            if (blocks.isEmpty()) Centered("这个方法没有代码（抽象 / native）")
            else LazyColumn(Modifier.fillMaxSize().then(mod), state = st) {
                items(blocks, key = { it.id }) { b ->
                    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
                        Column(Modifier.fillMaxWidth().border(1.dp, if (b.id == 0) C.Blue else C.Line, RoundedCornerShape(10.dp)).background(C.Card, RoundedCornerShape(10.dp)).padding(10.dp)) {
                            Text("块 ${b.id}" + if (b.id == 0) " · 入口" else "", fontSize = 12.sp, color = C.Blue)
                            Text(b.lines.take(40).joinToString("\n") + if (b.lines.size > 40) "\n…（${b.lines.size - 40} 行）" else "", fontSize = 11.sp, lineHeight = 14.sp, fontFamily = FontFamily.Monospace, color = C.Text, raw = true)
                        }
                        if (b.next.isEmpty()) Text("⏹ 结束（return / throw）", fontSize = 11.sp, color = C.Text3, modifier = Modifier.padding(start = 12.dp, top = 2.dp))
                        Row(Modifier.padding(start = 8.dp, top = 2.dp).horizontalScroll(rememberScrollState())) {
                            b.next.forEach { (to, why) ->
                                val down = to == b.id + 1 && why.isEmpty()
                                Text((if (down) "↓ " else "→ 块 $to") + if (why.isNotEmpty()) "（$why）" else "", fontSize = 12.sp,
                                    color = when (why) { "条件成立" -> Color(0xFF2F9E44); "否则" -> C.Red; "异常" -> Color(0xFFE8590C); else -> C.Blue },
                                    modifier = Modifier.padding(end = 10.dp).clickable { scope.launch { st.animateScrollToItem(to) } }.padding(4.dp))
                            }
                        }
                    }
                }
            }
        }
    }

    companion object {
        /** Pick a method from a class's smali and show its flow. */
        fun pick(classTitle: String, smali: String) {
            val ms = DexTools.methods(smali)
            if (ms.isEmpty()) { Ui.toast("这个类没有方法"); return }
            Ui.choose("选择方法", ms.map { it.first }) { i -> Nav.push(FlowScreen(classTitle.substringAfterLast('/') + " · " + ms[i].first.substringBefore('('), DexTools.flow(ms[i].second))) }
        }
    }
}

// ================================================================================================
// 编辑器快捷功能栏：自定义 + 导出 / 导入
// ================================================================================================

object QuickBar {
    var gen by mutableIntStateOf(0)
    private val DEF = listOf("⇥", "{", "}", "(", ")", ";", "=", "\"", "'", "<", ">", "/", "[", "]", ":", ",", ".", "+", "-", "*", "&", "|", "!", "?", "#", "$", "_", "%")

    /** (label, text to insert). Lines are `label` or `label|insert` (\n and \t allowed in insert). */
    fun items(): List<Pair<String, String>> = (Prefs.getString("editor.quick")?.split('\n')?.filter { it.isNotEmpty() } ?: DEF).map { l ->
        if (l == "⇥") "⇥" to "    " else if (l.contains('|') && l.length > 1) l.substringBefore('|') to l.substringAfter('|').replace("\\n", "\n").replace("\\t", "\t") else l to l
    }

    fun edit() {
        Ui.dialog.value = {
            var t by remember { mutableStateOf(Prefs.getString("editor.quick") ?: DEF.joinToString("\n")) }
            MxDialog("快捷功能栏", "一行一个。写「显示|插入内容」可以插入一段代码，\\n 表示换行，如：log|Log.d(\"TAG\", \"\");") {
                Field(t, { t = it }, "按钮", singleLine = false, modifier = Modifier.height(260.dp))
                Row(Modifier.padding(top = 8.dp)) {
                    io.github.zwsys.yunkit.ui.SecondaryButton("导出", Modifier.weight(1f)) { export(t) }
                    io.github.zwsys.yunkit.ui.SecondaryButton("导入", Modifier.weight(1f)) { Ui.dismiss(); Nav.push(PickFileScreen("选择快捷栏文件", accept = { it.name.endsWith(".txt") }) { f -> Prefs.putString("editor.quick", f.readText().trim()); gen++; Ui.toast("已导入") }) }
                    io.github.zwsys.yunkit.ui.SecondaryButton("恢复默认", Modifier.weight(1f)) { t = DEF.joinToString("\n") }
                }
                DialogButtons("保存") { Prefs.putString("editor.quick", t.trim().ifEmpty { null }); gen++; Ui.dismiss() }
            }
        }
    }

    private fun export(t: String) {
        val f = FileOps.unique(File(storageRoot, "YunKit").apply { mkdirs() }, "快捷功能栏.txt")
        f.writeText(t); Ui.toast("已导出到 " + f.path)
    }
}

// ================================================================================================
// 云匣设置备份（对应 MT 的用户数据云备份）：设置、书签、远程连接、打开方式、同步任务… 导出到文件或网盘
// ================================================================================================

object SettingsBackup {
    private val files = listOf("yunkit", "elevated")

    fun export(): File {
        val o = org.json.JSONObject().put("app", "YunKit").put("version", io.github.zwsys.yunkit.BuildConfig.VERSION_NAME).put("time", System.currentTimeMillis())
        for (n in files) {
            val sp = YunKitApp.app.getSharedPreferences(n, android.content.Context.MODE_PRIVATE)
            val j = org.json.JSONObject()
            for ((k, v) in sp.all) {
                if (k.startsWith("lock.")) continue   // 应用锁不跟着走
                when (v) {
                    is Boolean -> j.put(k, org.json.JSONObject().put("t", "b").put("v", v))
                    is Int -> j.put(k, org.json.JSONObject().put("t", "i").put("v", v))
                    is Long -> j.put(k, org.json.JSONObject().put("t", "l").put("v", v))
                    is Float -> j.put(k, org.json.JSONObject().put("t", "f").put("v", v.toDouble()))
                    is String -> j.put(k, org.json.JSONObject().put("t", "s").put("v", v))
                    is Set<*> -> j.put(k, org.json.JSONObject().put("t", "ss").put("v", org.json.JSONArray(v.map { it.toString() })))
                }
            }
            o.put(n, j)
        }
        val rc = io.github.zwsys.yunkit.net.Rclone.conf
        if (rc.exists()) o.put("rclone.conf", rc.readText())
        val dir = File(storageRoot, "YunKit/settings").apply { mkdirs() }
        val f = File(dir, "云匣设置_" + java.text.SimpleDateFormat("yyyyMMdd_HHmm", java.util.Locale.US).format(java.util.Date()) + ".json")
        f.writeText(o.toString(1))
        return f
    }

    fun import(f: File) {
        val o = org.json.JSONObject(f.readText())
        if (o.optString("app") != "YunKit") throw java.io.IOException("不是云匣的设置备份")
        for (n in files) {
            val j = o.optJSONObject(n) ?: continue
            val e = YunKitApp.app.getSharedPreferences(n, android.content.Context.MODE_PRIVATE).edit()
            for (k in j.keys()) {
                val x = j.getJSONObject(k)
                when (x.getString("t")) {
                    "b" -> e.putBoolean(k, x.getBoolean("v")); "i" -> e.putInt(k, x.getInt("v")); "l" -> e.putLong(k, x.getLong("v"))
                    "f" -> e.putFloat(k, x.getDouble("v").toFloat()); "s" -> e.putString(k, x.getString("v"))
                    "ss" -> e.putStringSet(k, x.getJSONArray("v").let { a -> (0 until a.length()).map { a.getString(it) }.toSet() })
                }
            }
            e.apply()
        }
        o.optString("rclone.conf").takeIf { it.isNotBlank() }?.let { io.github.zwsys.yunkit.net.Rclone.conf.writeText(it) }
    }

    fun menu() = Ui.choose("设置备份与恢复", listOf("导出到内部存储", "导出并上传到网盘…", "从文件恢复…")) { i ->
        when (i) {
            0 -> Ui.task("正在导出…") { val f = io { export() }; Ui.message("已导出", f.path + "\n\n包含设置、书签、远程连接（含密码）、网盘、同步任务、打开方式。不包含应用锁密码。文件里有密码，请妥善保管。", "定位") { FileManagerScreen.locate(f) } }
            1 -> {
                val rs = try { io.github.zwsys.yunkit.net.Rclone.remotes() } catch (_: Throwable) { emptyList() }
                if (rs.isEmpty()) { Ui.toast("还没有添加网盘"); return@choose }
                Ui.choose("上传到", rs.map { it.name }) { k ->
                    Ui.task("正在上传…") {
                        val f = io { export() }
                        val r = io { io.github.zwsys.yunkit.net.Rclone.run("copy", f.path, rs[k].name + ":YunKit-settings") }
                        if (r.code == 0) Ui.message("已上传", "${rs[k].name}:YunKit-settings/${f.name}") else Ui.message("上传失败", r.err.takeLast(600))
                    }
                }
            }
            else -> Nav.push(PickFileScreen("选择设置备份", start = File(storageRoot, "YunKit/settings").takeIf { it.isDirectory } ?: storageRoot, accept = { it.name.endsWith(".json") }) { f ->
                Ui.confirm("恢复设置？", "会覆盖现在的设置、书签和连接，然后重启界面。", "恢复") {
                    Ui.task("正在恢复…") { io { import(f) }; io.github.zwsys.yunkit.MainActivity.activity()?.recreate() }
                }
            })
        }
    }
}

// ================================================================================================
// 快捷方式自定义图标
// ================================================================================================

object ShortcutIcon {
    val COLORS = listOf(0xFF3482FF, 0xFF2F9E44, 0xFFE8590C, 0xFFC2255C, 0xFF7048E8, 0xFF0CA678, 0xFFF08C00, 0xFF343A40).map { it.toInt() }
    val GLYPHS = listOf("📁", "⭐", "❤", "🎵", "🎬", "📷", "📄", "💾", "🔒", "⬇", "🏠", "💼")

    fun dialog(f: File) {
        Ui.dialog.value = {
            var color by remember { mutableIntStateOf(COLORS[0]) }
            var glyph by remember { mutableStateOf(if (f.isDirectory) "📁" else "📄") }
            var label by remember { mutableStateOf(f.name.ifEmpty { "/" }.take(24)) }
            MxDialog("添加到桌面") {
                Field(label, { label = it }, "名称")
                Text("颜色", fontSize = 12.sp, color = C.Text3, modifier = Modifier.padding(top = 8.dp))
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    COLORS.forEach { c -> Box(Modifier.padding(4.dp).size(32.dp).background(Color(c), CircleShape).border(if (c == color) 3.dp else 0.dp, C.Text, CircleShape).clickable { color = c }) }
                }
                Text("中间的小图标", fontSize = 12.sp, color = C.Text3, modifier = Modifier.padding(top = 8.dp))
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    GLYPHS.forEach { g -> Text(g, fontSize = 22.sp, modifier = Modifier.padding(4.dp).background(if (g == glyph) C.BlueSoft else Color.Transparent, RoundedCornerShape(8.dp)).clickable { glyph = g }.padding(6.dp), raw = true) }
                }
                DialogButtons("添加") { Ui.dismiss(); Shortcuts.pinCustom(f, label.ifBlank { f.name }, color, glyph) }
            }
        }
    }
}
