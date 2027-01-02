package io.github.zwsys.yunkit.screens

import androidx.compose.foundation.clickable
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import io.github.zwsys.yunkit.ui.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.zwsys.yunkit.dex.Decompiler
import io.github.zwsys.yunkit.dex.DexProject
import io.github.zwsys.yunkit.dex.DexSearch
import io.github.zwsys.yunkit.dex.Hit
import io.github.zwsys.yunkit.dex.SmaliException
import io.github.zwsys.yunkit.fs.FileOps
import io.github.zwsys.yunkit.ui.C
import io.github.zwsys.yunkit.ui.Centered
import io.github.zwsys.yunkit.ui.Chip
import io.github.zwsys.yunkit.ui.Ic
import io.github.zwsys.yunkit.ui.IconBtn
import io.github.zwsys.yunkit.ui.Lang
import io.github.zwsys.yunkit.ui.Line
import io.github.zwsys.yunkit.ui.ListRow
import io.github.zwsys.yunkit.ui.Loading
import io.github.zwsys.yunkit.ui.Nav
import io.github.zwsys.yunkit.ui.PrimaryButton
import io.github.zwsys.yunkit.ui.Screen
import io.github.zwsys.yunkit.ui.TopBar
import io.github.zwsys.yunkit.ui.Ui
import io.github.zwsys.yunkit.ui.bigStack
import io.github.zwsys.yunkit.ui.io
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.File

/** Dex editor: package tree of classes → smali editor; full-text search; recompile and write back. */
class DexClassesScreen(private val source: File, private val entries: List<String>? = null) : Screen() {
    companion object {
        fun openApk(f: File) {
            Ui.task("正在读取…") {
                val dexes = io { DexProject.dexEntries(f) }
                when {
                    dexes.isEmpty() -> Ui.message("没有 Dex", "${f.name} 中没有 classes.dex。")
                    dexes.size == 1 -> Nav.push(DexClassesScreen(f, dexes))
                    else -> {
                        val opts = listOf("全部（${dexes.size} 个）") + dexes
                        Ui.choose("选择 Dex", opts) { i -> Nav.push(DexClassesScreen(f, if (i == 0) dexes else listOf(dexes[i - 1]))) }
                    }
                }
            }
        }
    }

    private var project by mutableStateOf<DexProject?>(null)
    private var err by mutableStateOf<String?>(null)
    private var pkg by mutableStateOf("L")          // current package prefix, e.g. "Lcom/example/"
    private var filter by mutableStateOf("")
    private var version by mutableStateOf(0)       // bump to recompute lists after edits
    private val work get() = FileOps.cacheDir("dex")

    override fun onBack(): Boolean {
        if (filter.isNotEmpty()) { filter = ""; return true }
        if (pkg != "L") { pkg = pkg.dropLast(1).substringBeforeLast('/', "L").let { if (it == "L") "L" else "$it/" }; return true }
        if (project?.dirty == true) {
            Ui.confirm("放弃修改？", "有已编译但尚未写回文件的修改。", "放弃", danger = true) { project = null; Nav.pop() }
            return true
        }
        return false
    }

    @Composable
    override fun Content() {
        LaunchedEffect(Unit) {
            if (project != null || err != null) return@LaunchedEffect
            try { project = io { DexProject.open(source, entries) } } catch (e: Throwable) { err = Ui.errText(e) }
        }
        val p = project
        Column(Modifier.fillMaxSize().background(C.Bg)) {
            TopBar("Dex 编辑器" + if (p?.dirty == true) " •" else "", subtitle = source.name + (entries?.let { " · " + if (it.size == 1) it[0] else "${it.size} 个 dex" } ?: ""),
                onBack = { if (!onBack()) Nav.pop() }) {
                IconBtn(Ic.Search, "全文搜索", { p?.let { Nav.push(DexSearchScreen(it) { t, line -> openClass(it, t, line) }) } }, enabled = p != null)
                IconBtn(Ic.Save, "编译并保存", { save() }, tint = if (p?.dirty == true) C.Blue else C.Text, enabled = p?.dirty == true)
            }
            Row(Modifier.fillMaxWidth().background(C.Fill).padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                SmallField(filter, { filter = it }, "按类名过滤（全部包）", Modifier.weight(1f))
            }
            Line()
            when {
                err != null -> Centered("无法打开 Dex", err)
                p == null -> Loading("正在解析 Dex…")
                else -> Tree(p)
            }
        }
    }

    @Composable
    private fun Tree(p: DexProject) {
        @Suppress("UNUSED_VARIABLE") val v = version
        val all = androidx.compose.runtime.remember(p, version) { p.allTypes() }
        if (filter.isNotEmpty()) {
            val hits = all.filter { it.contains(filter, true) }.take(1000)
            LazyColumn(Modifier.fillMaxSize()) {
                item { Text("找到 ${hits.size} 个类" + if (hits.size >= 1000) "（只显示前 1000 个）" else "", fontSize = 12.sp, color = C.Text2, modifier = Modifier.padding(16.dp, 8.dp)) }
                items(hits) { t -> ClassRow(p, t, t.removePrefix("L").removeSuffix(";").replace('/', '.')) }
            }
            return
        }
        val here = all.filter { it.startsWith(pkg) }
        val subs = here.map { it.removePrefix(pkg) }.filter { it.contains('/') }.map { it.substringBefore('/') }.groupingBy { it }.eachCount().toSortedMap()
        val classes = here.filter { !it.removePrefix(pkg).contains('/') }
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                Text((if (pkg == "L") "根包" else pkg.removePrefix("L").trimEnd('/').replace('/', '.')) + " · 共 ${all.size} 个类",
                    fontSize = 12.sp, color = C.Text2, modifier = Modifier.padding(16.dp, 8.dp))
            }
            items(subs.keys.toList()) { s -> ListRow(s, "${subs[s]} 个类", Ic.Folder) { pkg = "$pkg$s/" } }
            items(classes) { t -> ClassRow(p, t, t.removePrefix(pkg).removeSuffix(";")) }
        }
    }

    @Composable
    private fun ClassRow(p: DexProject, t: String, label: String) {
        val edited = p.units.any { t in it.edited }
        ListRow(label, if (edited) "已修改" else null, Ic.FileCode, iconTint = if (edited) C.Blue else C.Text2,
            onLongClick = { classMenu(p, t) }) { openClass(p, t, -1) }
    }

    private fun classMenu(p: DexProject, t: String) {
        Ui.choose(t, listOf("编辑 Smali", "查看 Java（jadx）", "复制类名", "删除此类", "查看方法流程图")) { i ->
            when (i) {
                4 -> Ui.task("正在反汇编…") { val sm = io { bigStack { p.unitOf(t)!!.smali(t) } }; FlowScreen.pick(t, sm) }
                0 -> openClass(p, t, -1)
                1 -> showJava(p, t)
                2 -> { copyToClipboard(t); Ui.toast("已复制") }
                3 -> Ui.confirm("删除类？", t, "删除", danger = true) {
                    p.unitOf(t)?.let { u -> u.removed += t; u.edited.remove(t) }; version++
                }
            }
        }
    }

    fun openClass(p: DexProject, t: String, line: Int) {
        val u = p.unitOf(t) ?: run { Ui.toast("类不存在"); return }
        var currentType = t
        val ed = TextEditorScreen(t.removePrefix("L").removeSuffix(";").substringAfterLast('/'), u.name + " · Smali", Lang.Smali,
            loader = { bigStack { u.smali(currentType) } },
            saver = { text ->
                try {
                    currentType = bigStack { u.update(currentType, text) }
                    version++
                } catch (e: SmaliException) {
                    throw java.io.IOException("Smali 编译失败：\n" + e.errors.take(12).joinToString("\n"))
                }
            },
            extra = listOf("查看 Java（jadx）" to { _ -> showJava(p, currentType) }),
        )
        Nav.push(ed)
        if (line > 0) ed.jumpTo(line)
    }

    private fun showJava(p: DexProject, t: String) {
        Nav.push(readOnlyText(t.removePrefix("L").removeSuffix(";").substringAfterLast('/') + ".java", "jadx 反编译 · 只读", Lang.Java) {
            bigStack { Decompiler.decompile(p, t, File(work, "jadx")) }
        })
    }

    private fun save() {
        val p = project ?: return
        Ui.confirm("编译并保存", if (p.inArchive) "将重新生成修改过的 dex 并写回 ${source.name}（原文件备份为 .bak）。\n\n写回后 APK 的签名会失效，需要重新签名才能安装。"
            else "将重新生成 ${source.name}（原文件备份为 .bak）。", "保存") {
            Ui.task("正在编译 Dex…") {
                bigStack { p.save(File(work, "build")) { Ui.progress(it) } }
                // Reload so the saved dex becomes the new baseline.
                project = io { DexProject.open(source, entries) }
                version++
                if (p.inArchive) Ui.confirm("已保存", "已写回 ${source.name}。现在签名？", "去签名") { Nav.push(SignScreen(source)) }
                else Ui.toast("已保存")
            }
        }
    }
}

class DexSearchScreen(private val p: DexProject, private val open: (String, Int) -> Unit) : Screen() {
    private var q by mutableStateOf("")
    private var regex by mutableStateOf(false)
    private var ignoreCase by mutableStateOf(true)
    private val hits = mutableStateListOf<Hit>()
    private var status by mutableStateOf("")
    private var job: Job? = null
    @Volatile private var cancelled = false

    override fun onClose() { cancelled = true; job?.cancel() }

    private fun run() {
        if (q.isBlank()) return
        cancelled = false; hits.clear(); status = "搜索中…"
        val query = q; val re = regex; val ic = ignoreCase
        job = Ui.scope.launch {
            try {
                val r = bigStack { DexSearch.search(p, query, re, ic, 500, { cancelled }) { i, n -> Ui.scope.launch { status = "搜索中… $i / $n" } } }
                hits.addAll(r)
                status = "找到 ${r.size} 处" + if (r.size >= 500) "（只显示前 500 处）" else ""
            } catch (e: Throwable) { status = Ui.errText(e) }
        }
    }

    @Composable
    override fun Content() {
        Column(Modifier.fillMaxSize().background(C.Bg)) {
            TopBar("Dex 全文搜索", "在 Smali 中查找字符串、方法、字段")
            Column(Modifier.padding(horizontal = 16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.foundation.layout.Box(Modifier.weight(1f).background(C.Fill, androidx.compose.foundation.shape.RoundedCornerShape(10.dp))) {
                        SmallField(q, { q = it }, "如 const-string、方法名、Lcom/…;")
                    }
                    Spacer(Modifier.width(8.dp))
                    PrimaryButton("搜索") { run() }
                }
                Row(Modifier.padding(vertical = 8.dp)) {
                    Chip("正则", regex) { regex = !regex }
                    Chip("忽略大小写", ignoreCase) { ignoreCase = !ignoreCase }
                }
                Text(status, fontSize = 12.sp, color = C.Text2)
            }
            Line()
            LazyColumn(Modifier.fillMaxSize()) {
                items(hits) { h ->
                    ListRow(h.text, "${h.type} : ${h.line}", null) { open(h.type, h.line) }
                }
            }
        }
    }
}

// ================================================================================================
// Dex 对比：两个 APK / DEX 的类级差异（新增 / 删除 / 修改），点修改的类看 smali 逐行差异
// ================================================================================================

class DexDiffScreen(private val a: File, private val b: File) : Screen() {
    private class Res(val added: List<String>, val removed: List<String>, val changed: List<String>, val same: Int)
    private var res by mutableStateOf<Res?>(null)
    private var err by mutableStateOf<String?>(null)
    private var tab by mutableStateOf(2)
    private var pa: DexProject? = null
    private var pb: DexProject? = null

    private fun fingerprint(p: DexProject, t: String): String {
        val c = p.unitOf(t)?.current(t) ?: return ""
        val md = java.security.MessageDigest.getInstance("MD5")
        fun u(s: Any?) = md.update((s?.toString() ?: "∅").toByteArray())
        u(c.accessFlags); u(c.superclass); c.interfaces.forEach(::u)
        c.fields.forEach { u(it.name); u(it.type); u(it.accessFlags); u(it.initialValue) }
        c.methods.forEach { m ->
            u(m.name); u(m.returnType); m.parameterTypes.forEach(::u); u(m.accessFlags)
            m.implementation?.instructions?.forEach { ins ->
                u(ins.opcode)
                (ins as? com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction)?.let { r -> u(r.reference) }
                (ins as? com.android.tools.smali.dexlib2.iface.instruction.WideLiteralInstruction)?.let { l -> u(l.wideLiteral) }
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    @Composable
    override fun Content() {
        LaunchedEffect(Unit) {
            if (res != null) return@LaunchedEffect
            try {
                res = io {
                    val x = DexProject.open(a).also { pa = it }; val y = DexProject.open(b).also { pb = it }
                    val ta = x.allTypes().toSet(); val tb = y.allTypes().toSet()
                    val common = ta intersect tb
                    var n = 0
                    val changed = common.filter { t -> if (++n % 200 == 0) Ui.progress("比较 $n / ${common.size}"); fingerprint(x, t) != fingerprint(y, t) }.sorted()
                    Res((tb - ta).sorted(), (ta - tb).sorted(), changed, common.size - changed.size)
                }
            } catch (e: Throwable) { err = Ui.errText(e) }
        }
        io.github.zwsys.yunkit.ui.Page("Dex 对比", "${a.name} → ${b.name}") { mod ->
            val r = res
            when {
                err != null -> Centered("对比失败", err)
                r == null -> Loading("正在逐个类比较…")
                else -> {
                    Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                        io.github.zwsys.yunkit.ui.Chip("新增 ${r.added.size}", tab == 0) { tab = 0 }
                        io.github.zwsys.yunkit.ui.Chip("删除 ${r.removed.size}", tab == 1) { tab = 1 }
                        io.github.zwsys.yunkit.ui.Chip("修改 ${r.changed.size}", tab == 2) { tab = 2 }
                    }
                    Text("相同的类：${r.same}", fontSize = 11.sp, color = C.Text3, modifier = Modifier.padding(horizontal = 14.dp))
                    val list = when (tab) { 0 -> r.added; 1 -> r.removed; else -> r.changed }
                    LazyColumn(Modifier.fillMaxSize().then(mod)) {
                        items(list.size) { i ->
                            val t = list[i]
                            Text(t.removePrefix("L").removeSuffix(";").replace('/', '.'), fontSize = 13.sp, fontFamily = FontFamily.Monospace,
                                color = when (tab) { 0 -> Color(0xFF1E9E4A); 1 -> C.Red; else -> C.Text }, maxLines = 1, overflow = TextOverflow.MiddleEllipsis,
                                modifier = Modifier.fillMaxWidth().clickable { open(t) }.padding(horizontal = 14.dp, vertical = 8.dp))
                        }
                    }
                }
            }
        }
    }

    private fun open(t: String) = Ui.task("正在反汇编…") {
        val dir = FileOps.cacheDir("dexdiff")
        val name = t.removePrefix("L").removeSuffix(";").substringAfterLast('/')
        val fa = File(dir, "A_$name.smali"); val fb = File(dir, "B_$name.smali")
        io {
            fa.writeText(pa?.unitOf(t)?.smali(t) ?: "（A 中没有这个类）")
            fb.writeText(pb?.unitOf(t)?.smali(t) ?: "（B 中没有这个类）")
        }
        Nav.push(CompareScreen(fa, fb))
    }
}
