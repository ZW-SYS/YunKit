package io.github.zwsys.yunkit.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.zwsys.yunkit.fs.FileOps
import io.github.zwsys.yunkit.fs.FileTypes
import io.github.zwsys.yunkit.fs.Prefs
import io.github.zwsys.yunkit.ui.C
import io.github.zwsys.yunkit.ui.Chip
import io.github.zwsys.yunkit.ui.FileIcon
import io.github.zwsys.yunkit.ui.Line
import io.github.zwsys.yunkit.ui.ListRow
import io.github.zwsys.yunkit.ui.Nav
import io.github.zwsys.yunkit.ui.PrimaryButton
import io.github.zwsys.yunkit.ui.Screen
import io.github.zwsys.yunkit.ui.SecondaryButton
import io.github.zwsys.yunkit.ui.TopBar
import io.github.zwsys.yunkit.ui.Ui
import io.github.zwsys.yunkit.ui.io
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

/**
 * Search (OpenManager-style): file name with wildcards * and ? (or a regex), in sub-folders or not,
 * case-sensitive or not, optional advanced filters (size, modified within N days, files / folders),
 * and 「在文件中搜索文本」 with optional replace-all. Results stream in while the walk goes on.
 */
class SearchScreen(private val root: File, private val textMode: Boolean = false, private val reveal: (File) -> Unit) : Screen() {
    class Hit(val file: File, val count: Int = 0, val preview: String? = null)

    private var q by mutableStateOf("")
    private var text by mutableStateOf("")
    private var replace by mutableStateOf("")
    private var subdirs by mutableStateOf(true)
    private var caseSens by mutableStateOf(false)
    private var regex by mutableStateOf(false)
    private var advanced by mutableStateOf(false)
    private var inText by mutableStateOf(textMode)
    private var minKb by mutableStateOf("")
    private var maxKb by mutableStateOf("")
    private var days by mutableStateOf("")
    private var only by mutableStateOf(0) // 0 all, 1 files, 2 folders
    private val results = mutableStateListOf<Hit>()
    private var running by mutableStateOf(false)
    private var scanned by mutableStateOf(0)
    private var job: Job? = null

    override fun onClose() { job?.cancel() }

    private fun globToRegex(g: String): String = buildString {
        append('^')
        for (ch in g) when (ch) { '*' -> append(".*"); '?' -> append('.'); else -> append(Regex.escape(ch.toString())) }
        append('$')
    }

    private fun nameMatcher(): ((String) -> Boolean)? {
        val query = q.trim()
        if (query.isEmpty()) return { true }
        val opts = if (caseSens) emptySet() else setOf(RegexOption.IGNORE_CASE)
        return try {
            when {
                regex -> Regex(query, opts).let { r -> { n: String -> r.containsMatchIn(n) } }
                query.contains('*') || query.contains('?') -> Regex(globToRegex(query), opts).let { r -> { n: String -> r.matches(n) } }
                else -> { n: String -> n.contains(query, !caseSens) }
            }
        } catch (e: Exception) { Ui.toast("表达式有误：${e.message}"); null }
    }

    private fun textRegex(): Regex? {
        if (text.isEmpty()) return null
        val opts = if (caseSens) emptySet() else setOf(RegexOption.IGNORE_CASE)
        return try { if (regex) Regex(text, opts) else Regex(Regex.escape(text), opts) } catch (e: Exception) { Ui.toast("表达式有误"); null }
    }

    private fun start() {
        job?.cancel()
        results.clear(); scanned = 0
        val nm = nameMatcher() ?: return
        val tr = if (inText) (textRegex() ?: run { if (text.isEmpty()) Ui.toast("请输入要查找的文本"); return }) else null
        if (!inText && q.isBlank() && !advanced) { Ui.toast("请输入文件名"); return }
        val min = minKb.toLongOrNull()?.times(1024); val max = maxKb.toLongOrNull()?.times(1024)
        val since = days.toLongOrNull()?.let { System.currentTimeMillis() - it * 86_400_000L }
        val o = only; val deep = subdirs
        running = true
        job = Ui.scope.launch {
            try {
                io {
                    val batch = ArrayList<Hit>()
                    var last = System.currentTimeMillis()
                    val seq = if (deep) root.walkTopDown().onEnter { Prefs.showHidden || !it.name.startsWith(".") || it == root }
                              else (root.listFiles()?.asSequence() ?: emptySequence())
                    for (f in seq) {
                        if (!kotlin.coroutines.coroutineContext.isActive) break
                        if (f == root) continue
                        scanned++
                        if (!Prefs.showHidden && f.name.startsWith(".")) continue
                        val dir = f.isDirectory
                        if (o == 1 && dir || o == 2 && !dir) continue
                        if (!nm(f.name)) continue
                        if (!dir && (min != null && f.length() < min || max != null && f.length() > max)) continue
                        if (since != null && f.lastModified() < since) continue
                        if (tr != null) {
                            if (dir || f.length() > 8_000_000 || !FileTypes.isTextual(FileTypes.kind(f.name))) continue
                            val t = try { f.readText() } catch (_: Exception) { continue }
                            val all = tr.findAll(t).take(10_000).toList()
                            if (all.isEmpty()) continue
                            val m = all.first()
                            val ls = t.lastIndexOf('\n', m.range.first).let { it + 1 }
                            val le = t.indexOf('\n', m.range.last).let { if (it < 0) t.length else it }
                            val line = t.substring(0, m.range.first).count { it == '\n' } + 1
                            batch += Hit(f, all.size, "第 $line 行：" + t.substring(ls, le).trim().take(120))
                        } else batch += Hit(f)
                        if (System.currentTimeMillis() - last > 250 && batch.isNotEmpty()) {
                            val copy = ArrayList(batch); batch.clear(); last = System.currentTimeMillis()
                            Ui.scope.launch { results.addAll(copy) }
                        }
                        if (results.size + batch.size >= 5000) break
                    }
                    val copy = ArrayList(batch)
                    Ui.scope.launch { results.addAll(copy) }
                }
            } finally { running = false }
        }
    }

    private fun replaceAll() {
        val tr = textRegex() ?: return
        val files = results.filter { it.file.isFile }
        if (files.isEmpty()) return
        val total = files.sumOf { it.count }
        Ui.confirm("替换 ${files.size} 个文件中的 $total 处？", "「$text」→「$replace」\n\n会直接改写文件（保持原编码），无法撤销。", "全部替换", danger = true) {
            Ui.task("正在替换…") {
                var n = 0
                io {
                    for (h in files) {
                        Ui.progress(h.file.name)
                        val l = TextIO.load(h.file)
                        val out = if (regex) tr.replace(l.text, replace) else tr.replace(l.text, Regex.escapeReplacement(replace))
                        if (out != l.text) { h.file.writeBytes(TextIO.encode(out, l)); n++ }
                    }
                }
                Ui.message("替换完成", "已改写 $n 个文件。")
                start()
            }
        }
    }

    @Composable
    override fun Content() {
        Column(Modifier.fillMaxSize().background(C.Bg)) {
            TopBar(if (inText) "在文件中搜索文本" else "搜索文件", root.path)
            Column(Modifier.padding(horizontal = 16.dp)) {
                Field(q, { q = it }, if (inText) "文件名（可留空，支持 * ? 通配）" else "文件名或扩展名，支持 * ? 通配，如 *.mtp")
                if (inText) {
                    Spacer(Modifier.padding(top = 6.dp))
                    Field(text, { text = it }, "要查找的文本")
                    Spacer(Modifier.padding(top = 6.dp))
                    Field(replace, { replace = it }, "替换为（可选）")
                }
                Row(Modifier.padding(top = 8.dp).horizontalScroll(rememberScrollState())) {
                    Chip("搜索子目录", subdirs) { subdirs = !subdirs }
                    Chip("区分大小写", caseSens) { caseSens = !caseSens }
                    Chip("正则表达式", regex) { regex = !regex }
                    Chip("文本内容", inText) { inText = !inText }
                    Chip("高级", advanced) { advanced = !advanced }
                }
                if (advanced) {
                    Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.weight(1f)) { Field(minKb, { minKb = it.filter(Char::isDigit) }, "最小 KB") }
                        Box(Modifier.weight(1f)) { Field(maxKb, { maxKb = it.filter(Char::isDigit) }, "最大 KB") }
                        Box(Modifier.weight(1f)) { Field(days, { days = it.filter(Char::isDigit) }, "几天内修改") }
                    }
                    Row(Modifier.padding(top = 6.dp)) {
                        Chip("全部", only == 0) { only = 0 }
                        Chip("只要文件", only == 1) { only = 1 }
                        Chip("只要文件夹", only == 2) { only = 2 }
                    }
                }
                Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (running) "已扫描 $scanned 项，找到 ${results.size} 个…" else if (scanned > 0) "扫描 $scanned 项，找到 ${results.size} 个" else "",
                        fontSize = 12.sp, color = C.Text2, modifier = Modifier.weight(1f))
                    if (inText && !running && results.isNotEmpty() && text.isNotEmpty()) { SecondaryButton("全部替换") { replaceAll() }; Spacer(Modifier.width(8.dp)) }
                    PrimaryButton(if (running) "停止" else "搜索") { if (running) job?.cancel() else start() }
                }
            }
            Line()
            LazyColumn(Modifier.fillMaxSize()) {
                items(results, key = { it.file.path }) { h ->
                    val f = h.file
                    val k = FileTypes.kind(f.name, f.isDirectory)
                    val sub = h.preview?.let { "${h.count} 处 · $it" } ?: (f.parent ?: "") + if (f.isFile) " · " + FileOps.size(f.length()) else ""
                    ListRow(f.name, sub, leading = { FileIcon(k, f, 26.dp) },
                        onLongClick = { Nav.pop(); reveal(f.parentFile ?: f); FileManagerScreen.locate(f) }) {
                        if (f.isDirectory) { Nav.pop(); reveal(f) } else Opener.open(f)
                    }
                }
            }
        }
    }

    @Composable
    private fun Field(v: String, on: (String) -> Unit, hint: String) {
        Box(Modifier.fillMaxWidth().background(C.Fill, RoundedCornerShape(10.dp))) { SmallField(v, on, hint) }
    }
}
