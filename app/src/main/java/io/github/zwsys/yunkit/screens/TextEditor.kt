package io.github.zwsys.yunkit.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import io.github.zwsys.yunkit.ui.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.zwsys.yunkit.fs.Prefs
import io.github.zwsys.yunkit.ui.C
import io.github.zwsys.yunkit.ui.Centered
import io.github.zwsys.yunkit.ui.CheckRow
import io.github.zwsys.yunkit.ui.Highlight
import io.github.zwsys.yunkit.ui.Ic
import io.github.zwsys.yunkit.ui.IconBtn
import io.github.zwsys.yunkit.ui.Lang
import io.github.zwsys.yunkit.ui.Line
import io.github.zwsys.yunkit.ui.Loading
import io.github.zwsys.yunkit.ui.Nav
import io.github.zwsys.yunkit.ui.Screen
import io.github.zwsys.yunkit.ui.SyntaxColors
import io.github.zwsys.yunkit.ui.TopBar
import io.github.zwsys.yunkit.ui.Ui
import io.github.zwsys.yunkit.ui.io
import io.github.zwsys.yunkit.ui.pinchZoom
import kotlinx.coroutines.launch
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/** Text file I/O with encoding detection (BOM → strict UTF-8 → GBK). */
object TextIO {
    const val MAX = 32L * 1024 * 1024

    class Loaded(val text: String, val charset: Charset, val bom: ByteArray, val binary: Boolean)

    fun load(f: File): Loaded {
        if (f.length() > MAX) throw java.io.IOException("文件过大（${f.length() / 1048576} MB），文本编辑器最多打开 32 MB")
        val b = f.readBytes()
        return decode(b)
    }

    fun decode(b: ByteArray): Loaded {
        val binary = b.take(8192).any { it.toInt() == 0 }
        if (b.size >= 3 && b[0] == 0xEF.toByte() && b[1] == 0xBB.toByte() && b[2] == 0xBF.toByte())
            return Loaded(String(b, 3, b.size - 3, Charsets.UTF_8), Charsets.UTF_8, b.copyOf(3), binary)
        if (b.size >= 2 && b[0] == 0xFF.toByte() && b[1] == 0xFE.toByte()) return Loaded(String(b, 2, b.size - 2, Charsets.UTF_16LE), Charsets.UTF_16LE, b.copyOf(2), false)
        if (b.size >= 2 && b[0] == 0xFE.toByte() && b[1] == 0xFF.toByte()) return Loaded(String(b, 2, b.size - 2, Charsets.UTF_16BE), Charsets.UTF_16BE, b.copyOf(2), false)
        try {
            val s = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(b)).toString()
            return Loaded(s, Charsets.UTF_8, ByteArray(0), binary)
        } catch (_: Exception) {}
        val gbk = try { Charset.forName("GBK") } catch (_: Exception) { Charsets.ISO_8859_1 }
        return Loaded(String(b, gbk), gbk, ByteArray(0), binary)
    }

    fun encode(text: String, l: Loaded?): ByteArray = (l?.bom ?: ByteArray(0)) + text.toByteArray(l?.charset ?: Charsets.UTF_8)
}

/**
 * Syntax-highlighting text editor.
 * - Up to [EDIT_LIMIT] chars: a real editable field (undo/redo, find/replace, go to line).
 * - Larger: "大文件模式" — a lazily rendered, line-numbered view; tap a line to edit just that line.
 */
class TextEditorScreen(
    title: String,
    subtitle: String?,
    lang: Lang,
    private val loader: suspend () -> String,
    saver: (suspend (String) -> Unit)?,
    private val extra: List<Pair<String, (String) -> Unit>> = emptyList(),
) : Screen() {
    companion object {
        const val EDIT_LIMIT = 600_000

        fun forFile(f: File, displayName: String = f.name, sub: String? = f.parent, onSaved: (suspend (File) -> Unit)? = null, readOnly: Boolean = false): TextEditorScreen {
            var loaded: TextIO.Loaded? = null
            return TextEditorScreen(displayName, sub, Highlight.langFor(displayName),
                loader = { io { TextIO.load(f).also { loaded = it }.text } },
                saver = if (readOnly) null else { t -> io { f.writeBytes(TextIO.encode(t, loaded)); onSaved?.invoke(f) } })
                .also { if (onSaved == null) it.boundFile = f }
        }

        /**
         * A brand-new, unsaved document. The first 保存 asks for a file name and a destination folder
         * (prefilled with [dir]); after that the editor is bound to the written file and saves overwrite it.
         */
        fun newDocument(dir: File = storageRoot, onSaved: ((File) -> Unit)? = null): TextEditorScreen =
            TextEditorScreen("未命名", "新文档 · 未保存", Highlight.langFor("untitled.txt"), loader = { "" }, saver = null).also {
                it.newDocDir = dir; it.onNewSaved = onSaved
            }
    }

    private var title by mutableStateOf(title)
    private var subtitle by mutableStateOf(subtitle)
    private var lang by mutableStateOf(lang)
    private var saver by mutableStateOf(saver)
    /** Set while this is an unsaved new document: the default destination folder. */
    private var newDocDir by mutableStateOf<File?>(null)
    private var onNewSaved: ((File) -> Unit)? = null
    /** The real file this editor writes to (for 「定位」), when known. */
    var boundFile: File? = null

    private var value by mutableStateOf(TextFieldValue(""))
    private var lines by mutableStateOf<List<String>>(emptyList())
    private var loaded by mutableStateOf(false)
    private var loadError by mutableStateOf<String?>(null)
    private var big by mutableStateOf(false)
    private var dirty by mutableStateOf(false)
    private var showFind by mutableStateOf(false)
    private var query by mutableStateOf("")
    private var replace by mutableStateOf("")
    private var regex by mutableStateOf(false)
    private var ignoreCase by mutableStateOf(true)
    private var wrap by mutableStateOf(Prefs.wrap)
    /** Editor font size (sp); pinch with two fingers to change it, like MT. */
    private var font by androidx.compose.runtime.mutableFloatStateOf(Prefs.editorFont)
    private val undo = ArrayDeque<TextFieldValue>()
    private val redo = ArrayDeque<TextFieldValue>()
    private var lastPush = 0L
    private var scrollTarget by mutableIntStateOf(-1)
    private var lineTarget by mutableIntStateOf(-1)
    private var layout: TextLayoutResult? = null
    private val readOnly get() = saver == null && newDocDir == null
    private var pendingLine = -1

    /** Jump to a 1-based line once the text is loaded. */
    fun jumpTo(line: Int) { pendingLine = line }

    private fun applyPendingLine() {
        val n = pendingLine; if (n <= 0) return
        pendingLine = -1
        if (big) { lineTarget = (n - 1).coerceIn(0, lines.lastIndex.coerceAtLeast(0)); return }
        val t = value.text
        var off = 0; var line = 1
        while (line < n) { val i = t.indexOf('\n', off); if (i < 0) break; off = i + 1; line++ }
        val end = t.indexOf('\n', off).let { if (it < 0) t.length else it }
        value = value.copy(selection = TextRange(off, end)); scrollTarget = off
    }

    fun text(): String = if (big) lines.joinToString("\n") else value.text

    override fun onBack(): Boolean {
        if (showFind) { showFind = false; return true }
        if (dirty) {
            Ui.confirm("放弃修改？", "有未保存的修改。", "放弃", danger = true) { dirty = false; Nav.pop() }
            return true
        }
        return false
    }

    private fun save(after: () -> Unit = {}) {
        val nd = newDocDir
        if (saver == null && nd != null) { saveAs("untitled.txt", nd, after); return }
        val s = saver ?: return
        val t = text()
        Ui.task("正在保存…") { s(t); dirty = false; Ui.toast("已保存"); after() }
    }

    /** Save dialog for a new document: file name + destination folder (folder picker), collision handling. */
    private fun saveAs(name: String, dir: File, after: () -> Unit = {}) {
        Ui.dialog.value = { SaveAsDialog(name, dir, after) }
    }

    @Composable
    private fun SaveAsDialog(initialName: String, dir: File, after: () -> Unit) {
        var name by remember { mutableStateOf(initialName) }
        io.github.zwsys.yunkit.ui.MxDialog("保存新文件") {
            io.github.zwsys.yunkit.ui.Field(name, { name = it }, "文件名")
            androidx.compose.foundation.layout.Spacer(Modifier.padding(top = 10.dp))
            Text("保存到", fontSize = 12.sp, color = C.Text3)
            Row(Modifier.fillMaxWidth().background(C.Fill, androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                .clickable {
                    Ui.dismiss()
                    Nav.push(PickFileScreen("选择保存位置", start = dir, accept = { false }, pickDir = true) { d -> saveAs(name, d, after) })
                }.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text(dir.path, fontSize = 13.sp, color = C.Text, modifier = Modifier.weight(1f))
                Text("更改", fontSize = 13.sp, color = C.Blue)
            }
            io.github.zwsys.yunkit.ui.DialogButtons("保存") {
                val n = try { io.github.zwsys.yunkit.fs.FileOps.validName(name.trim()) } catch (e: Exception) { Ui.toast(Ui.errText(e)); return@DialogButtons }
                Ui.dismiss()
                val target = File(dir, n)
                if (target.exists()) {
                    val alt = io.github.zwsys.yunkit.fs.FileOps.unique(dir, n)
                    Ui.choose("已存在「$n」", listOf("覆盖原文件", "另存为「${alt.name}」", "换个名字")) { i ->
                        when (i) {
                            0 -> if (target.isDirectory) Ui.toast("同名的是文件夹，不能覆盖") else writeNew(target, after)
                            1 -> writeNew(alt, after)
                            else -> saveAs(n, dir, after)
                        }
                    }
                } else writeNew(target, after)
            }
        }
    }

    private fun writeNew(f: File, after: () -> Unit) {
        val t = text()
        Ui.task("正在保存…") {
            io { f.parentFile?.mkdirs(); f.writeBytes(TextIO.encode(t, null)) }
            // Bind the editor to the new file: later saves overwrite it.
            saver = { s -> io { f.writeBytes(TextIO.encode(s, null)) } }
            newDocDir = null; boundFile = f
            title = f.name; subtitle = f.parent; lang = Highlight.langFor(f.name)
            dirty = false
            onNewSaved?.invoke(f)
            Ui.toast("已保存到 ${f.path}")
            after()
        }
    }

    /** What MT editor plugins see and change. */
    private val mtAccess = object : io.github.zwsys.yunkit.mtp.MtEditorAccess {
        override val text get() = value.text
        override val selStart get() = value.selection.start
        override val selEnd get() = value.selection.end
        override fun set(text: String, selStart: Int, selEnd: Int) {
            if (readOnly) { Ui.toast("只读文件，插件的修改没有应用"); return }
            io.github.zwsys.yunkit.ui.Ui.scope.launch { edit(TextFieldValue(text, androidx.compose.ui.text.TextRange(selStart.coerceIn(0, text.length), selEnd.coerceIn(0, text.length)))); lastPush = 0 }
        }
        override fun select(start: Int, end: Int) { io.github.zwsys.yunkit.ui.Ui.scope.launch { value = value.copy(selection = androidx.compose.ui.text.TextRange(start, end)) } }
        override val fileName get() = title
        override val filePath get() = boundFile?.path
        override val changed get() = dirty
        override val readOnly get() = this@TextEditorScreen.readOnly
        override val syntax get() = lang.toString()
    }

    private fun edit(v: TextFieldValue) {
        if (v.text != value.text) {
            val now = System.currentTimeMillis()
            if (now - lastPush > 700 || undo.isEmpty()) { undo.addLast(value); if (undo.size > 200) undo.removeFirst(); redo.clear() }
            lastPush = now
            dirty = true
        }
        value = v
    }

    private fun matcher(): Regex? = try {
        if (query.isEmpty()) null else if (regex) Regex(query, if (ignoreCase) setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE) else setOf(RegexOption.MULTILINE))
        else Regex(Regex.escape(query), if (ignoreCase) setOf(RegexOption.IGNORE_CASE) else emptySet())
    } catch (e: Exception) { Ui.toast("正则表达式有误：${e.message}"); null }

    private fun findNext(back: Boolean = false) {
        val re = matcher() ?: return
        if (big) {
            val start = if (lineTarget < 0) 0 else lineTarget + (if (back) -1 else 1)
            val idx = if (back) (start downTo 0).firstOrNull { re.containsMatchIn(lines.getOrElse(it) { "" }) } ?: lines.indices.lastOrNull { re.containsMatchIn(lines[it]) }
            else (start until lines.size).firstOrNull { re.containsMatchIn(lines[it]) } ?: lines.indices.firstOrNull { re.containsMatchIn(lines[it]) }
            if (idx == null) Ui.toast("未找到") else lineTarget = idx
            return
        }
        val t = value.text
        val m = if (back) re.findAll(t).lastOrNull { it.range.first < value.selection.min } ?: re.findAll(t).lastOrNull()
        else re.find(t, value.selection.max.coerceAtMost(t.length)) ?: re.find(t, 0)
        if (m == null || m.value.isEmpty()) { Ui.toast("未找到"); return }
        value = value.copy(selection = TextRange(m.range.first, m.range.last + 1))
        scrollTarget = m.range.first
    }

    private fun replaceOne() {
        if (readOnly || big) return
        val re = matcher() ?: return
        val sel = value.text.substring(value.selection.min, value.selection.max)
        if (sel.isNotEmpty() && re.matches(sel)) {
            val rep = if (regex) re.replace(sel, replace) else replace
            val t = value.text.replaceRange(value.selection.min, value.selection.max, rep)
            edit(TextFieldValue(t, TextRange(value.selection.min + rep.length)))
        }
        findNext()
    }

    private fun replaceAll() {
        val re = matcher() ?: return
        if (readOnly) return
        if (big) {
            var n = 0
            lines = lines.map { l -> if (re.containsMatchIn(l)) { n++; if (regex) re.replace(l, replace) else re.replace(l, Regex.escapeReplacement(replace)) } else l }
            if (n > 0) dirty = true
            Ui.toast("已替换 $n 行"); return
        }
        val cnt = re.findAll(value.text).count()
        if (cnt == 0) { Ui.toast("未找到"); return }
        edit(TextFieldValue(if (regex) re.replace(value.text, replace) else re.replace(value.text, Regex.escapeReplacement(replace))))
        Ui.toast("已替换 $cnt 处")
    }

    private fun gotoLine() = Ui.input("跳转到行", hint = "行号") { s ->
        val n = s.trim().toIntOrNull() ?: return@input
        if (big) { lineTarget = (n - 1).coerceIn(0, lines.lastIndex.coerceAtLeast(0)); return@input }
        val t = value.text
        var off = 0; var line = 1
        while (line < n) { val i = t.indexOf('\n', off); if (i < 0) break; off = i + 1; line++ }
        value = value.copy(selection = TextRange(off)); scrollTarget = off
    }

    @Composable
    override fun Content() {
        LaunchedEffect(Unit) {
            if (loaded || loadError != null) return@LaunchedEffect
            try {
                val t = loader()
                if (t.length > EDIT_LIMIT) { big = true; lines = io { t.split('\n') } } else value = TextFieldValue(t)
                loaded = true
                applyPendingLine()
                if (!big) afterLoad?.let { a -> afterLoad = null; a(mtAccess) }
            } catch (e: Throwable) { loadError = Ui.errText(e) }
        }
        Column(Modifier.fillMaxSize().background(C.Card).imePadding()) {
            io.github.zwsys.yunkit.ui.CompactBar(title + if (dirty) " •" else "", (if (big) "大文件模式 · " else "") + (if (readOnly) "只读 · " else "") + (subtitle ?: ""), onBack = { if (!onBack()) Nav.pop() }) {
                if (!big && !readOnly) {
                    IconBtn(Ic.Undo, "撤销", { undo.removeLastOrNull()?.let { redo.addLast(value); value = it; dirty = true } }, enabled = undo.isNotEmpty())
                    IconBtn(Ic.Redo, "重做", { redo.removeLastOrNull()?.let { undo.addLast(value); value = it; dirty = true } }, enabled = redo.isNotEmpty())
                }
                if (!big && mtExports.isNotEmpty()) IconBtn(Ic.Puzzle, "插件", { io.github.zwsys.yunkit.mtp.MtEditor.menu(mtAccess) })
                IconBtn(Ic.Search, "查找", { showFind = !showFind })
                if (!readOnly) IconBtn(Ic.Save, "保存", { save() }, tint = if (dirty || newDocDir != null) C.Blue else C.Text)
                IconBtn(Ic.More, "更多", {
                    val bf = boundFile
                    val opts = mutableListOf("跳转到行", if (wrap) "关闭自动换行" else "自动换行", "复制全部文本", "字号：${font.toInt()}（双指缩放可调）")
                    if (bf != null) opts += "在文件管理中定位"
                    if (bf != null && (title.endsWith(".html", true) || title.endsWith(".htm", true))) opts += "预览网页"
                    if (!big) opts += "插件"
                    val base = opts.size
                    opts += extra.map { it.first }
                    Ui.choose("更多", opts) { i ->
                        when {
                            i == 0 -> gotoLine()
                            i == 1 -> { wrap = !wrap; Prefs.wrap = wrap }
                            i == 2 -> { copyToClipboard(text()); Ui.toast("已复制") }
                            i == 3 -> Ui.choose("字号", listOf("10", "12", "13（默认）", "15", "17", "20")) { k -> font = listOf(10f, 12f, 13f, 15f, 17f, 20f)[k]; Prefs.editorFont = font }
                            opts[i] == "插件" -> io.github.zwsys.yunkit.mtp.MtEditor.menu(mtAccess)
                            opts[i] == "预览网页" -> if (dirty) Ui.toast("请先保存") else Nav.push(HtmlScreen(bf!!.name, bf))
                            bf != null && i == 4 -> {
                                if (dirty) Ui.toast("请先保存") else FileManagerScreen.locate(bf)
                            }
                            else -> extra[i - base].second(text())
                        }
                    }
                })
            }
            if (showFind) FindBar()
            Line()
            if (loaded && !big) StatusLine()
            Box(Modifier.weight(1f)) {
            when {
                loadError != null -> Centered("无法打开", loadError)
                !loaded -> Loading()
                big -> BigView()
                else -> EditView()
            }
            io.github.zwsys.yunkit.ui.ZoomBadge(font / 13f, Modifier.align(androidx.compose.ui.Alignment.Center))
            }
            if (loaded && !big && value.selection.length > 0) FloatingPlugins()
            if (loaded && !big && !readOnly) SymbolBar()
        }
    }

    @Composable
    private fun StatusLine() {
        val caret = value.selection.start
        val pos = androidx.compose.runtime.remember(value.text, caret) {
            val t = value.text; var line = 1; var ls = 0
            val end = caret.coerceIn(0, t.length)
            for (k in 0 until end) if (t[k] == '\n') { line++; ls = k + 1 }
            "$line:${end - ls + 1}"
        }
        Row(Modifier.fillMaxWidth().background(C.Fill).padding(horizontal = 12.dp, vertical = 3.dp)) {
            Text(title, fontSize = 11.sp, color = C.Text2, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.MiddleEllipsis, modifier = Modifier.weight(1f))
            Text("$pos   ${value.text.length} 字符" + if (value.selection.length > 0) "   已选 ${value.selection.length}" else "", fontSize = 11.sp, color = C.Text3)
        }
    }

    /** Run once the text is in the editor (file menu → 插件 → an MT plugin). */
    var afterLoad: ((io.github.zwsys.yunkit.mtp.MtEditorAccess) -> Unit)? = null

    /** MT plugins for this editor, loaded once when the editor opens. */
    private val mtExports: List<io.github.zwsys.yunkit.mtp.MtPlugins.Export> by lazy { io.github.zwsys.yunkit.mtp.MtEditor.editorExports() }

    /** MT's 浮动菜单: shown while text is selected, one chip per floating-menu plugin entry. */
    @Composable
    private fun FloatingPlugins() {
        val fl = mtExports.filter { it.kind == io.github.zwsys.yunkit.mtp.MtPlugins.KIND_FLOATING_MENU }
        if (fl.isEmpty()) return
        androidx.compose.foundation.lazy.LazyRow(Modifier.fillMaxWidth().background(C.Fill).padding(horizontal = 6.dp, vertical = 4.dp)) {
            items(fl.size) { k ->
                val e = fl[k]
                Row(Modifier.padding(end = 6.dp).background(C.Card, androidx.compose.foundation.shape.RoundedCornerShape(14.dp))
                    .clickable { io.github.zwsys.yunkit.mtp.MtEditor.run(e, mtAccess) }.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    androidx.compose.material3.Icon(Ic.Puzzle, null, tint = C.Blue, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(e.label, fontSize = 13.sp, color = C.Text)
                }
            }
        }
    }

    /** MT-style quick symbol row above the keyboard; plugin 快捷功能 come first. */
    @OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
    @Composable
    private fun SymbolBar() {
        val fns = mtExports.filter { it.kind == io.github.zwsys.yunkit.mtp.MtPlugins.KIND_FUNCTION }
        if (fns.isNotEmpty()) androidx.compose.foundation.lazy.LazyRow(Modifier.fillMaxWidth().background(C.Card).padding(horizontal = 6.dp, vertical = 3.dp)) {
            items(fns.size) { k ->
                val e = fns[k]
                Text("⚡" + e.label, fontSize = 13.sp, color = C.Blue, maxLines = 1,
                    modifier = Modifier.padding(end = 6.dp).background(C.BlueSoft, androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                        .clickable { io.github.zwsys.yunkit.mtp.MtEditor.run(e, mtAccess) }.padding(horizontal = 10.dp, vertical = 5.dp))
            }
        }
        @Suppress("UNUSED_VARIABLE") val g = QuickBar.gen
        val syms = QuickBar.items()
        androidx.compose.foundation.lazy.LazyRow(Modifier.fillMaxWidth().background(C.Card)) {
            items(syms.size) { k ->
                val (label, ins) = syms[k]
                Text(label, fontSize = 16.sp, color = C.Text, textAlign = TextAlign.Center, fontFamily = FontFamily.Monospace, raw = true,
                    modifier = Modifier.widthIn(min = 40.dp).combinedClickable(onLongClick = { QuickBar.edit() }) { insert(ins) }.padding(vertical = 10.dp, horizontal = 6.dp))
            }
            item { Text("✎", fontSize = 16.sp, color = C.Blue, modifier = Modifier.widthIn(min = 40.dp).clickable { QuickBar.edit() }.padding(vertical = 10.dp, horizontal = 6.dp)) }
        }
    }

    private fun insert(s: String) {
        val v = value
        val t = v.text.replaceRange(v.selection.min, v.selection.max, s)
        edit(TextFieldValue(t, TextRange(v.selection.min + s.length)))
    }

    @Composable
    private fun FindBar() {
        Column(Modifier.fillMaxWidth().background(C.Fill).padding(horizontal = 8.dp, vertical = 4.dp)) {
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                SmallField(query, { query = it }, "查找", Modifier.weight(1f))
                IconBtn(Ic.Up, "上一个", { findNext(true) })
                IconBtn(Ic.Chevron, "下一个", { findNext() })
            }
            if (!readOnly) Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                SmallField(replace, { replace = it }, "替换为", Modifier.weight(1f))
                Text("替换", color = C.Blue, fontSize = 14.sp, modifier = Modifier.clickable { replaceOne() }.padding(10.dp))
                Text("全部", color = C.Blue, fontSize = 14.sp, modifier = Modifier.clickable { replaceAll() }.padding(10.dp))
            }
            Row {
                Box(Modifier.weight(1f)) { CheckRow("正则", regex) { regex = it } }
                Box(Modifier.weight(1f)) { CheckRow("忽略大小写", ignoreCase) { ignoreCase = it } }
            }
        }
    }

    @Composable
    private fun EditView() {
        val vs = rememberScrollState()
        val hs = rememberScrollState()
        val scope = rememberCoroutineScope()
        val transform = remember(lang, SyntaxColors.dark) { Highlight.Transform(lang) }
        val style = TextStyle(fontFamily = FontFamily.Monospace, fontSize = font.sp, lineHeight = (font * 1.46f).sp, color = C.Text)
        LaunchedEffect(scrollTarget) {
            if (scrollTarget >= 0) {
                var tries = 0
                while (layout == null && tries++ < 40) kotlinx.coroutines.delay(50)
                val l = layout
                if (l != null && scrollTarget <= l.layoutInput.text.length) {
                    val y = l.getCursorRect(scrollTarget).top.toInt()
                    scope.launch { vs.animateScrollTo((y - 300).coerceAtLeast(0)) }
                }
                scrollTarget = -1
            }
        }
        val lineCount = remember(value.text) { value.text.count { it == '\n' } + 1 }
        Row(Modifier.fillMaxSize().pinchZoom(onEnd = { Prefs.editorFont = font }) { z -> font = (font * z).coerceIn(7f, 34f) }.verticalScroll(vs)) {
            if (!wrap) Text((1..lineCount).joinToString("\n"), style = style.copy(color = C.Text3, textAlign = TextAlign.End),
                modifier = Modifier.background(C.Fill).padding(horizontal = 6.dp, vertical = 8.dp).widthIn(min = 28.dp))
            val fieldMod = if (wrap) Modifier.fillMaxWidth() else Modifier.horizontalScroll(hs)
            BasicTextField(
                value = value, onValueChange = { if (!readOnly) edit(it) else value = it.copy(text = value.text) },
                textStyle = style, readOnly = readOnly,
                visualTransformation = transform,
                cursorBrush = SolidColor(C.Blue),
                onTextLayout = { layout = it },
                modifier = fieldMod.padding(horizontal = 8.dp, vertical = 8.dp).widthIn(min = 300.dp),
            )
        }
    }

    @Composable
    private fun BigView() {
        val ls = rememberLazyListState()
        val hs = rememberScrollState()
        LaunchedEffect(lineTarget) { if (lineTarget >= 0) ls.scrollToItem((lineTarget - 5).coerceAtLeast(0)) }
        val style = TextStyle(fontFamily = FontFamily.Monospace, fontSize = font.sp, lineHeight = (font * 1.46f).sp, color = C.Text)
        val gutterW = (lines.size.toString().length * font * 0.62f + 12).dp
        Box(Modifier.fillMaxSize().pinchZoom(onEnd = { Prefs.editorFont = font }) { z -> font = (font * z).coerceIn(7f, 34f) }.then(if (wrap) Modifier else Modifier.horizontalScroll(hs))) {
            LazyColumn(state = ls, modifier = if (wrap) Modifier.fillMaxSize() else Modifier.fillMaxSize().widthIn(min = 2000.dp)) {
                itemsIndexed(lines) { i, l ->
                    Row(Modifier.background(if (i == lineTarget) C.BlueSoft else C.Card).clickable(enabled = !readOnly) { editLine(i) }) {
                        Text("${i + 1}", style = style.copy(color = C.Text3, textAlign = TextAlign.End), modifier = Modifier.background(C.Fill).padding(end = 6.dp).widthIn(min = gutterW))
                        Text(Highlight.line(l, lang), style = style, softWrap = wrap, modifier = Modifier.padding(start = 8.dp))
                    }
                }
            }
        }
    }

    private fun editLine(i: Int) {
        Ui.input("编辑第 ${i + 1} 行", lines[i]) { s ->
            lines = lines.toMutableList().also { l -> l.removeAt(i); l.addAll(i, s.split('\n')) }
            dirty = true
        }
    }
}

@Composable
fun SmallField(v: String, on: (String) -> Unit, hint: String, modifier: Modifier = Modifier) {
    Box(modifier.background(C.Card, androidx.compose.foundation.shape.RoundedCornerShape(8.dp)).padding(horizontal = 10.dp, vertical = 9.dp)) {
        if (v.isEmpty()) Text(hint, color = C.Text3, fontSize = 14.sp)
        BasicTextField(v, on, singleLine = true, textStyle = TextStyle(fontSize = 14.sp, color = C.Text), cursorBrush = SolidColor(C.Blue), modifier = Modifier.fillMaxWidth())
    }
}

fun copyToClipboard(s: String) {
    val cm = io.github.zwsys.yunkit.YunKitApp.app.getSystemService(android.content.ClipboardManager::class.java)
    cm.setPrimaryClip(android.content.ClipData.newPlainText("YunKit", if (s.length > 900_000) s.take(900_000) else s))
}

/** Read-only code page (decompiled Java, decoded manifest…) built on the same editor. */
fun readOnlyText(title: String, sub: String?, lang: Lang, load: suspend () -> String) = TextEditorScreen(title, sub, lang, load, null)

