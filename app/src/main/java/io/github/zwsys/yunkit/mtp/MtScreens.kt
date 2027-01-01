package io.github.zwsys.yunkit.mtp

import android.app.AlertDialog
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.zwsys.yunkit.screens.PickFileScreen
import io.github.zwsys.yunkit.screens.TextEditorScreen
import io.github.zwsys.yunkit.ui.C
import io.github.zwsys.yunkit.ui.Centered
import io.github.zwsys.yunkit.ui.IconBtn
import io.github.zwsys.yunkit.ui.Ic
import io.github.zwsys.yunkit.ui.Line
import io.github.zwsys.yunkit.ui.Nav
import io.github.zwsys.yunkit.ui.Page
import io.github.zwsys.yunkit.ui.Screen
import io.github.zwsys.yunkit.ui.Ui
import io.github.zwsys.yunkit.ui.io
import java.io.File

// ================================================================================================
// 插件管理
// ================================================================================================

class MtPluginsScreen : Screen() {
    private var list by mutableStateOf(MtPlugins.list())
    private var ver by mutableIntStateOf(0)

    companion object {
        /** Install flow used by the file manager when a .mtp is tapped. */
        fun installFile(f: File, after: () -> Unit = {}) {
            Ui.task("正在读取插件…") {
                val p = io { MtPlugins.inspect(f) }
                val old = MtPlugins.list().firstOrNull { it.id == p.id }
                val what = buildString {
                    appendLine(p.description.ifEmpty { "（没有说明）" }); appendLine()
                    appendLine("ID：${p.id}")
                    appendLine("版本：${p.versionName}（${p.versionCode}）" + (old?.let { "，已安装 ${it.versionName}" } ?: ""))
                    append("插件系统：v${p.sdk}" + if (p.sdk <= 2) "（需要在手机上编译 Java 源码，第一次可能要十几秒）" else "")
                    appendLine(); appendLine(); append("插件的代码会在云匣里运行，能联网、读写云匣能访问的文件。只安装你信任的插件。")
                }
                Ui.confirm((if (old != null) "更新插件：" else "安装插件：") + p.name, what, if (old != null) "更新" else "安装") {
                    Ui.task("正在安装 ${p.name}…") {
                        val r = io { MtPlugins.install(f) { Ui.progress(it) } }
                        after()
                        Ui.message("已安装", "${r.name} ${r.versionName}\n\n" + exportsText(r), "查看插件") { Nav.push(MtPluginsScreen()) }
                    }
                }
            }
        }

        fun exportsText(p: MtPlugins.Plugin): String {
            val e = try { MtPlugins.exportsOf(p) } catch (t: Throwable) { return "加载失败：${Ui.errText(t)}" }
            if (e.isEmpty()) return "没有可用的功能（可能是不支持的接口，详情看插件日志）。"
            return e.groupBy { it.kind }.entries.joinToString("\n") { (k, l) -> "$k：" + l.joinToString("、") { it.label } } +
                "\n\n翻译引擎在 APK「翻译模式」右上角使用；快捷功能 / 菜单在文本编辑器「更多 → 插件」里使用。"
        }
    }

    @Composable
    override fun Content() {
        @Suppress("UNUSED_EXPRESSION") ver
        Page("MT 插件", "兼容 MT 管理器插件 v2 / v3", large = true, actions = {
            IconBtn(Ic.Plus, "安装 .mtp", {
                Nav.push(PickFileScreen("选择 MT 插件（.mtp）", accept = { it.name.endsWith(".mtp", true) }) { f -> installFile(f) { list = MtPlugins.list() } })
            })
        }) { mod ->
            LazyColumn(Modifier.fillMaxSize().then(mod)) {
                if (list.isEmpty()) item {
                    Centered("还没有安装插件", "点右上角 + 选择 .mtp 文件，或者在文件管理里直接点 .mtp。\n支持翻译引擎、文本编辑器快捷功能 / 工具菜单 / 浮动菜单、插件设置。")
                }
                items(list.size) { i ->
                    val p = list[i]
                    Row(Modifier.fillMaxWidth().clickable { menu(p) }.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        val bmp = p.icon?.let { try { BitmapFactory.decodeFile(it.path) } catch (_: Throwable) { null } }
                        if (bmp != null) Image(bmp.asImageBitmap(), null, Modifier.size(40.dp)) else io.github.zwsys.yunkit.ui.FileIcon(io.github.zwsys.yunkit.fs.Kind.Archive, null, 40.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(p.name, fontSize = 15.sp, color = if (p.enabled) C.Text else C.Text3, fontWeight = FontWeight.Medium)
                            Text("${p.versionName} · v${p.sdk}" + if (!p.enabled) " · 已停用" else "", fontSize = 12.sp, color = C.Text3)
                            if (p.description.isNotEmpty()) Text(p.description, fontSize = 12.sp, color = C.Text2, maxLines = 2)
                        }
                    }
                }
            }
        }
    }

    private fun menu(p: MtPlugins.Plugin) {
        val opts = listOfNotNull(if (p.mainPreference != null) "设置" else null, "功能列表", if (p.enabled) "停用" else "启用", "查看日志", "卸载")
        Ui.choose(p.name, opts) { i ->
            when (opts[i]) {
                "设置" -> MtPrefs.open(p, null)
                "功能列表" -> Ui.message(p.name, exportsText(p))
                "停用", "启用" -> { MtPlugins.setEnabled(p, !p.enabled); list = MtPlugins.list() }
                "查看日志" -> { if (!p.log.exists()) p.log.writeText(""); Nav.push(TextEditorScreen.forFile(p.log, p.name + " 日志", p.log.path, readOnly = true)) }
                "卸载" -> Ui.confirm("卸载 ${p.name}？", "插件的设置也会一起删除。", "卸载", danger = true) { MtPlugins.uninstall(p); list = MtPlugins.list() }
            }
        }
    }
}

// ================================================================================================
// 插件设置界面（v2 / v3 的 PluginPreference）
// ================================================================================================

object MtPrefs {
    class Item(val type: String, var title: CharSequence, val key: String?) {
        var summary: CharSequence? = null; var summaryOn: CharSequence? = null; var summaryOff: CharSequence? = null
        var def: Any? = null; var url: String? = null; var valueAsSummary = false; var inputType = 0; var validator: Any? = null
        var visible = true; var enabled = true; var onClick: Any? = null; var intercept: Any? = null; var hint: CharSequence? = null
        val options = ArrayList<Triple<CharSequence, String?, CharSequence?>>()
        lateinit var proxy: Any
    }

    fun open(p: MtPlugins.Plugin, className: String?) {
        val cn = className ?: p.mainPreference ?: run { Ui.toast("这个插件没有设置界面"); return }
        try { Nav.push(PrefScreen(p, cn)) } catch (t: Throwable) { Ui.error(t) }
    }

    class PrefScreen(val p: MtPlugins.Plugin, val cn: String) : Screen() {
        private var title by mutableStateOf(p.name)
        private var subtitle by mutableStateOf<String?>(null)
        private var items by mutableStateOf<List<Item>>(emptyList())
        private var err by mutableStateOf<String?>(null)
        private var tick by mutableIntStateOf(0)
        private val prefs = MtPlugins.prefs(p)
        private val ctx = MtPlugins.context(p)
        private val ui by lazy { MtUi((ctx as? bin.mt.plugin.api.PluginContext) ?: MtContextV3(p)) }
        private var changeListener: Any? = null
        private var local: Any? = null

        init { MtDialogs.registerServices(); build() }

        private fun str(v: Any?): CharSequence? {
            val s = v as? CharSequence ?: return null
            val t = s.toString()
            if (t.startsWith("{") && t.endsWith("}") && local != null) return try { MtReflect.call(local!!, "get", t.substring(1, t.length - 1)) as String } catch (_: Throwable) { t }
            return s
        }

        private fun build() {
            try {
                val cl = MtPlugins.loader(p)
                val c = cl.loadClass(cn)
                val obj = c.getDeclaredConstructor().apply { isAccessible = true }.newInstance()
                val builderIfc = cl.loadClass(if (p.sdk <= 2) "bin.mt.plugin.api.preference.PluginPreference\$Builder" else "bin.mt.plugin.api.preference.PluginPreference\$Builder")
                val out = ArrayList<Item>()
                fun itemProxy(it: Item, ifcName: String): Any {
                    val ifc = cl.loadClass("bin.mt.plugin.api.preference.PluginPreference\$$ifcName")
                    return java.lang.reflect.Proxy.newProxyInstance(cl, arrayOf(ifc)) { px, m, a0 ->
                        val a = a0 ?: emptyArray()
                        val o = MtReflect.objectMethod(px, m, a) { "Pref($ifcName)" }
                        if (o !== MtReflect.NO) return@newProxyInstance o
                        when (m.name) {
                            "summary" -> it.summary = str(a[0]); "summaryOn" -> it.summaryOn = str(a[0]); "summaryOff" -> it.summaryOff = str(a[0])
                            "defaultValue" -> it.def = a[0]; "url" -> it.url = a[0] as String?; "valueAsSummary" -> it.valueAsSummary = true
                            "inputType" -> it.inputType = a[0] as Int; "validator" -> it.validator = a[0]; "hint" -> it.hint = str(a[0])
                            "visible" -> it.visible = a[0] as Boolean; "enable" -> it.enabled = a[0] as Boolean
                            "onClick" -> it.onClick = a[0]; "interceptClick" -> it.intercept = a[0]
                            "addItem" -> { it.options += Triple(str(a[0]) ?: "", a[1] as String?, null)
                                return@newProxyInstance itemProxy(it, "List\$Item").also { ip -> /* Item.summary targets last option */ } }
                        }
                        if (ifcName == "List\$Item" && m.name == "summary") { val last = it.options.removeLastOrNull(); if (last != null) it.options += Triple(last.first, last.second, str(a[0])) }
                        if (m.returnType.isInstance(px)) px else MtReflect.default(m, px)
                    }
                }
                lateinit var bp: Any
                bp = java.lang.reflect.Proxy.newProxyInstance(cl, arrayOf(builderIfc)) { px, m, a0 ->
                    val a = a0 ?: emptyArray()
                    val o = MtReflect.objectMethod(px, m, a) { "PluginPreference.Builder" }
                    if (o !== MtReflect.NO) return@newProxyInstance o
                    fun add(type: String, ifc: String?): Any? {
                        val it = Item(type, str(a[0]) ?: "", a.getOrNull(1) as String?)
                        out += it
                        if (ifc == null) return null
                        it.proxy = itemProxy(it, ifc); return it.proxy
                    }
                    when (m.name) {
                        "title" -> { title = str(a[0]).toString(); px }
                        "subtitle" -> { subtitle = str(a[0]).toString(); px }
                        "setLocalString" -> { local = a[0]; null }
                        "addHeader" -> add("header", if (m.returnType == Void.TYPE) null else "Header")
                        "addText" -> add("text", "Text")
                        "addInput" -> add("input", "Input")
                        "addSwitch" -> add("switch", "Switch")
                        "addList" -> add("list", "List")
                        "onPreferenceChange" -> { changeListener = a[0]; px }
                        "onCreated" -> px
                        else -> if (m.returnType.isInstance(px)) px else MtReflect.default(m, px)
                    }
                }
                MtReflect.call(obj, "onBuild", ctx, bp)
                items = out
            } catch (t: Throwable) { MtPlugins.log(p, "设置界面 $cn 失败", t); err = Ui.errText(t) }
        }

        private fun itemObj(it: Item): Any {
            val cl = MtPlugins.loader(p)
            val ifc = try { cl.loadClass("bin.mt.plugin.api.preference.PluginPreference\$PreferenceItem") } catch (_: Throwable) { return it }
            return java.lang.reflect.Proxy.newProxyInstance(cl, arrayOf(ifc)) { px, m, a0 ->
                val a = a0 ?: emptyArray()
                when (m.name) {
                    "getKey" -> it.key; "getTitle" -> it.title; "getSummary" -> it.summary
                    "isEnabled" -> it.enabled; "setEnabled" -> { it.enabled = a[0] as Boolean; tick++; null }
                    "isVisible" -> it.visible; "setVisible" -> { it.visible = a[0] as Boolean; tick++; null }
                    "setTitle" -> { it.title = a[0] as CharSequence; tick++; null }
                    "setSummary" -> { it.summary = a[0] as CharSequence?; tick++; null }
                    else -> MtReflect.objectMethod(px, m, a) { "PreferenceItem" }.takeIf { r -> r !== MtReflect.NO } ?: MtReflect.default(m, px)
                }
            }
        }

        private fun changed(it: Item, v: Any?) { tick++; changeListener?.let { l -> try { MtReflect.call(l, "onChange", ui.pluginUI, itemObj(it), v) } catch (t: Throwable) { MtPlugins.log(p, "onChange", t) } } }

        private fun intercepted(it: Item): Boolean = it.intercept?.let { l -> try { MtReflect.call(l, "onClick", ui.pluginUI, itemObj(it)) as? Boolean } catch (t: Throwable) { MtPlugins.log(p, "interceptClick", t); false } } ?: false

        private fun click(it: Item) {
            if (!it.enabled || intercepted(it)) return
            when (it.type) {
                "text" -> when {
                    it.onClick != null -> try { MtReflect.call(it.onClick!!, "onClick", ui.pluginUI, itemObj(it)) } catch (t: Throwable) { Ui.error(t) }
                    it.url != null -> MtMain.browser(it.url!!)
                }
                "switch" -> { val v = !prefs.getBoolean(it.key, it.def as? Boolean ?: false); prefs.edit().putBoolean(it.key, v).apply(); changed(it, v) }
                "input" -> {
                    val cur = prefs.getString(it.key, it.def?.toString() ?: "") ?: ""
                    Ui.input(it.title.toString(), cur, it.hint?.toString() ?: it.summary?.toString() ?: "") { v ->
                        val err = it.validator?.let { va -> try { MtReflect.call(va, "validate", v) as String? } catch (_: Throwable) { null } }
                        if (err != null) { Ui.toast(err); return@input }
                        prefs.edit().putString(it.key, v).apply(); changed(it, v)
                    }
                }
                "list" -> {
                    if (it.options.isEmpty()) return
                    Ui.choose(it.title.toString(), it.options.map { o -> o.first.toString() + (o.third?.let { s -> "\n$s" } ?: "") }) { k ->
                        prefs.edit().putString(it.key, it.options[k].second).apply(); changed(it, it.options[k].second)
                    }
                }
            }
        }

        private fun summaryOf(it: Item): String? = when (it.type) {
            "switch" -> { val on = prefs.getBoolean(it.key, it.def as? Boolean ?: false); ((if (on) it.summaryOn else it.summaryOff) ?: it.summary)?.toString() }
            "input" -> if (it.valueAsSummary) prefs.getString(it.key, it.def?.toString() ?: "")?.ifEmpty { it.summary?.toString() } else it.summary?.toString()
            "list" -> { val v = prefs.getString(it.key, it.def?.toString()); it.options.firstOrNull { o -> o.second == v }?.first?.toString() ?: it.summary?.toString() }
            else -> it.summary?.toString()
        }

        @Composable
        override fun Content() {
            @Suppress("UNUSED_EXPRESSION") tick
            Page(title, subtitle ?: p.name, large = true) { mod ->
                if (err != null) { Centered("设置界面打不开", err); return@Page }
                LazyColumn(Modifier.fillMaxSize().then(mod)) {
                    val vis = items.filter { it.visible }
                    items(vis.size) { i ->
                        val it = vis[i]
                        if (it.type == "header") Text(it.title.toString(), fontSize = 13.sp, color = C.Blue, modifier = Modifier.padding(start = 18.dp, top = 18.dp, bottom = 6.dp))
                        else Row(Modifier.fillMaxWidth().clickable(enabled = it.enabled) { click(it) }.padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(it.title.toString(), fontSize = 16.sp, color = if (it.enabled) C.Text else C.Text3)
                                summaryOf(it)?.takeIf { s -> s.isNotEmpty() }?.let { s -> Text(s, fontSize = 13.sp, color = C.Text3) }
                            }
                            if (it.type == "switch") top.yukonga.miuix.kmp.basic.Switch(checked = prefs.getBoolean(it.key, it.def as? Boolean ?: false), onCheckedChange = { _ -> click(it) }, enabled = it.enabled)
                        }
                    }
                }
            }
        }
    }
}

// ================================================================================================
// 翻译模式里调用插件的翻译引擎
// ================================================================================================

object MtTranslate {
    /** Lets the user pick an engine and languages, then translates [texts] (id → source text). [done] gets id → translation. */
    fun run(texts: Map<Int, String>, done: (Map<Int, String>) -> Unit) {
        if (texts.isEmpty()) { Ui.toast("没有需要翻译的字符串"); return }
        MtDialogs.registerServices()
        val engines = MtPlugins.all(MtPlugins.KIND_TRANSLATE)
        if (engines.isEmpty()) { Ui.confirm("没有翻译插件", "先安装 MT 翻译插件（.mtp），比如 MT 官方的百度 / 谷歌 / 必应翻译插件。", "插件管理") { Nav.push(MtPluginsScreen()) }; return }
        Ui.choose("选择翻译引擎（${texts.size} 条）", engines.map { it.label + " · " + it.plugin.name }) { i ->
            val e = engines[i]; val o = e.obj
            fun name(code: String) = try { MtReflect.call(o, "getLanguageDisplayName", code)?.toString()?.takeIf { it.isNotEmpty() && it != code } } catch (_: Throwable) { null } ?: MtLocal.LANGUAGE_NAMES[code] ?: code
            val src = try { @Suppress("UNCHECKED_CAST") (MtReflect.call(o, "loadSourceLanguages") as List<String>) } catch (t: Throwable) { Ui.error(t); return@choose }
            Ui.choose("源语言", src.map { "${name(it)}  ($it)" }) { si ->
                val from = src[si]
                val dst = try { @Suppress("UNCHECKED_CAST") (MtReflect.call(o, "loadTargetLanguages", from) as List<String>) } catch (t: Throwable) { Ui.error(t); return@choose }
                Ui.choose("目标语言", dst.map { "${name(it)}  ($it)" }) { ti -> translate(e, texts, from, dst[ti], done) }
            }
        }
    }

    private fun translate(e: MtPlugins.Export, texts: Map<Int, String>, from: String, to: String, done: (Map<Int, String>) -> Unit) {
        val o = e.obj
        val out = LinkedHashMap<Int, String>()
        Ui.task("正在用 ${e.label} 翻译…") {
            var failed: Throwable? = null
            try { MtReflect.call(o, "beforeStart") } catch (_: Throwable) {}
            io {
                try { MtReflect.call(o, "onStart") } catch (_: Throwable) {}
                val entries = texts.entries.toList()
                val batch = try { Class.forName("bin.mt.plugin.api.translation.BatchTranslationEngine", false, o.javaClass.classLoader).isInstance(o) } catch (_: Throwable) { false }
                var n = 0
                if (batch) {
                    val strategy = MtReflect.call(o, "createBatchingStrategy")
                    var i = 0
                    while (i < entries.size && failed == null) {
                        MtReflect.call(strategy!!, "reset")
                        val group = ArrayList<Map.Entry<Int, String>>()
                        while (i < entries.size) {
                            val ok = MtReflect.call(strategy, "tryAdd", entries[i].value) as Boolean
                            if (ok || group.isEmpty()) { group += entries[i]; i++ } else break
                        }
                        try {
                            @Suppress("UNCHECKED_CAST") val r = MtReflect.call(o, "batchTranslate", group.map { it.value }.toTypedArray(), from, to) as Array<String?>
                            group.forEachIndexed { k, en -> r.getOrNull(k)?.let { out[en.key] = it } }
                        } catch (t: Throwable) { if (!(try { MtReflect.call(o, "onError", t as? Exception ?: Exception(t)) as Boolean } catch (_: Throwable) { false })) failed = t }
                        n += group.size; Ui.progress("$n / ${entries.size}")
                    }
                } else for (en in entries) {
                    if (failed != null) break
                    try { out[en.key] = MtReflect.call(o, "translate", en.value, from, to) as String }
                    catch (t: Throwable) { if (!(try { MtReflect.call(o, "onError", t as? Exception ?: Exception(t)) as Boolean } catch (_: Throwable) { false })) failed = t }
                    n++; if (n % 3 == 0 || n == entries.size) Ui.progress("$n / ${entries.size}")
                }
                try { MtReflect.call(o, "onFinish") } catch (_: Throwable) {}
            }
            try { MtReflect.call(o, "afterFinish") } catch (_: Throwable) {}
            done(out)
            if (failed != null) Ui.message("翻译中断", "已翻译 ${out.size} / ${texts.size} 条，其余没有改动。\n\n" + Ui.errText(failed!!))
            else Ui.toast("已翻译 ${out.size} 条，检查无误后点保存写入 APK")
        }
    }
}

// ================================================================================================
// 文本编辑器：插件的快捷功能 / 工具菜单 / 浮动菜单
// ================================================================================================

/** What the editor exposes to plugins. */
interface MtEditorAccess {
    val text: String
    val selStart: Int
    val selEnd: Int
    fun set(text: String, selStart: Int, selEnd: Int)
    fun select(start: Int, end: Int)
    val fileName: String
    val filePath: String?
    val changed: Boolean
    val readOnly: Boolean
    val syntax: String
}

object MtEditor {
    fun menu(ed: MtEditorAccess) {
        MtDialogs.registerServices()
        val all = MtPlugins.all(MtPlugins.KIND_FUNCTION) + MtPlugins.all(MtPlugins.KIND_TOOL_MENU) + MtPlugins.all(MtPlugins.KIND_FLOATING_MENU)
        if (all.isEmpty()) { Ui.confirm("没有编辑器插件", "安装带「文本编辑器快捷功能 / 工具菜单 / 浮动菜单」的 MT v3 插件后会出现在这里。", "插件管理") { Nav.push(MtPluginsScreen()) }; return }
        val proxy = editorProxy(ed)
        val usable = all.filter { e -> e.kind == MtPlugins.KIND_FUNCTION || try { MtReflect.call(e.obj, "checkVisible", proxy) as? Boolean ?: true } catch (_: Throwable) { true } }
        Ui.choose("插件", usable.map { "${it.label}  ·  ${it.kind}" }) { i ->
            val e = usable[i]
            val ui = MtUi(MtPlugins.context(e.plugin) as bin.mt.plugin.api.PluginContext)
            try {
                if (e.kind != MtPlugins.KIND_FUNCTION) { MtReflect.call(e.obj, "onMenuClick", ui.pluginUI, proxy); return@choose }
                val view = MtReflect.call(e.obj, "buildOptionsView", ui.pluginUI, null)
                if (view == null) { MtReflect.call(e.obj, "doFunction", ui.pluginUI, proxy, null); return@choose }
                AlertDialog.Builder(ui.themed).setTitle(e.label).setView(ui.hostView(view)).setNegativeButton("取消", null)
                    .setPositiveButton("执行") { _, _ ->
                        try {
                            val data = MtReflect.call(e.obj, "getOptionsData", ui.pluginUI, view)
                            val failed = try { data != null && data === Class.forName("bin.mt.plugin.api.editor.TextEditorFunction").getField("VALIDATION_FAILED").get(null) } catch (_: Throwable) { false }
                            if (!failed) MtReflect.call(e.obj, "doFunction", ui.pluginUI, proxy, data)
                        } catch (t: Throwable) { MtPlugins.log(e.plugin, "doFunction", t); Ui.error(t) }
                    }.show()
            } catch (t: Throwable) { MtPlugins.log(e.plugin, e.kind, t); Ui.error(t) }
        }
    }

    fun editorProxy(ed: MtEditorAccess): Any {
        var batch = false
        fun lineStart(t: String, pos: Int) = t.lastIndexOf('\n', (pos - 1).coerceAtLeast(-1)).let { if (pos == 0) 0 else it + 1 }
        fun lc(t: String, pos: Int): IntArray { val p = pos.coerceIn(0, t.length); var line = 0; for (i in 0 until p) if (t[i] == '\n') line++; return intArrayOf(line, p - lineStart(t, p)) }
        fun buffered(): Any {
            val t = ed.text
            return MtReflect.proxy(Class.forName("bin.mt.plugin.api.editor.BufferedText")) { p, m, a ->
                val o = MtReflect.objectMethod(p, m, a) { t }
                if (o !== MtReflect.NO) return@proxy o
                when (m.name) {
                    "length" -> t.length; "charAt" -> t[a[0] as Int]; "subSequence" -> t.subSequence(a[0] as Int, a[1] as Int); "toString" -> t
                    "getChars" -> { t.toCharArray(a[2] as CharArray, a[3] as Int, a[0] as Int, a[1] as Int); null }
                    "reset" -> null
                    "indexOf", "lastIndexOf" -> {
                        val fwd = m.name == "indexOf"
                        val needle = a[0].toString()
                        when (a.size) {
                            1 -> if (fwd) t.indexOf(needle) else t.lastIndexOf(needle)
                            2 -> if (fwd) t.indexOf(needle, a[1] as Int) else t.lastIndexOf(needle, a[1] as Int)
                            else -> { val s = a[1] as Int; val e = (a[2] as Int).coerceAtMost(t.length); val sub = t.substring(s.coerceAtLeast(0), e); (if (fwd) sub.indexOf(needle) else sub.lastIndexOf(needle)).let { if (it < 0) -1 else it + s } }
                        }
                    }
                    "count" -> t.substring(a[0] as Int, a[1] as Int).count { it == a[2] as Char }
                    "findLineStart" -> lineStart(t, a[0] as Int)
                    "findLineEnd" -> t.indexOf('\n', a[0] as Int).let { if (it < 0) t.length else it }
                    "matcher" -> { val pat = if (a[0] is String) MtRegexImpl.pattern(java.util.regex.Pattern.compile(a[0] as String)) else a[0]!!; MtReflect.call(pat, "matcher", t) }
                    else -> MtReflect.find(String::class.java, m.name, a)?.invoke(t, *a) ?: MtReflect.default(m, p)
                }
            }
        }
        return MtReflect.proxy(Class.forName("bin.mt.plugin.api.editor.TextEditor")) { p, m, a ->
            val o = MtReflect.objectMethod(p, m, a) { "TextEditor(${ed.fileName})" }
            if (o !== MtReflect.NO) return@proxy o
            val t = ed.text
            fun clamp(x: Any?) = (x as Int).coerceIn(0, ed.text.length)
            fun replace(s: Int, e: Int, cs: CharSequence) { val tx = ed.text; val ns = tx.substring(0, s) + cs + tx.substring(e); ed.set(ns, s + cs.length, s + cs.length) }
            when (m.name) {
                "getContext" -> null
                "getSelectionStart", "getRawSelectionStart" -> ed.selStart
                "getSelectionEnd", "getRawSelectionEnd" -> ed.selEnd
                "hasTextSelected" -> ed.selStart != ed.selEnd
                "setSelection" -> { if (a.size == 2) ed.select(clamp(a[0]), clamp(a[1])) else clamp(a[0]).let { ed.select(it, it) }; null }
                "getPositionFromLineColumn" -> { var pos = 0; var line = 0; while (line < a[0] as Int) { val n = t.indexOf('\n', pos); if (n < 0) break; pos = n + 1; line++ }; (pos + a[1] as Int).coerceAtMost(t.length) }
                "getLineColumnFromPosition" -> if (a.size == 2) { lc(t, a[0] as Int).copyInto(a[1] as IntArray); true } else lc(t, a[0] as Int)
                "getBufferedText" -> buffered()
                "length" -> t.length
                "replaceText" -> { val cs = a[2] as CharSequence; replace(clamp(a[0]), clamp(a[1]), if (a.size == 5) cs.subSequence(a[3] as Int, a[4] as Int) else cs); null }
                "insertText" -> { replace(clamp(a[0]), clamp(a[0]), a[1] as CharSequence); null }
                "deleteText" -> { replace(clamp(a[0]), clamp(a[1]), ""); null }
                "subText" -> t.substring(clamp(a[0]), clamp(a[1]))
                "getSelectedText" -> t.substring(minOf(ed.selStart, ed.selEnd).coerceIn(0, t.length), maxOf(ed.selStart, ed.selEnd).coerceIn(0, t.length))
                "startLargeBatchEditingMode" -> { batch = true; null }
                "finishLargeBatchEditingMode" -> { batch = false; null }
                "getFileName" -> ed.fileName
                "getFilePath" -> ed.filePath
                "isChanged" -> ed.changed
                "isPaginationMode" -> false
                "getPageCount" -> 1
                "getCurrentPageIndex" -> 0
                "isReadOnly" -> ed.readOnly
                "getTabSize" -> 4
                "isIndentWithTabs" -> false
                "getBracketPositions" -> null
                "getAnotherBracketPosition" -> -1
                "getHighlightColorAt" -> 0
                "getSyntaxName" -> ed.syntax
                "getTypeface" -> android.graphics.Typeface.MONOSPACE
                "isFocused", "requestFocus", "requestFocusAndShowIME" -> true
                "isEditTextView" -> false
                else -> MtReflect.default(m, p)
            }
        }
    }
}
