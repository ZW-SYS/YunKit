package io.github.zwsys.yunkit.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit

/**
 * 界面语言（简体 / 繁體 / English）。
 *
 * 云匣的界面文字直接写在代码里（简体中文）。这里在显示前把它换成所选语言：
 * 词典在 assets/i18n/<lang>.tsv，由 scripts/i18n-extract.py + i18n-build.py 从源码里的中文字符串生成。
 * 1) 整句精确匹配；2) 带变量的句子（⟦0⟧ 占位）用正则匹配，变量里的中文再递归翻译；
 * 3) 用 + 拼起来的句子按已知片段替换，替换后不再含中文才采用（避免把文件名翻一半）。
 */
object L {
    const val AUTO = "auto"
    val choices = listOf(AUTO to "跟随系统 / Auto", "zh" to "简体中文", "zh-TW" to "繁體中文", "en" to "English")

    var lang = "zh"; private set
    private var exact: Map<String, String> = emptyMap()
    private class Tpl(val re: Regex, val order: List<Int>, val out: String)
    private var tpls: List<Tpl> = emptyList()
    private var pieces: Map<Char, List<Pair<String, String>>> = emptyMap()
    private val cache = object : LinkedHashMap<String, String>(512, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, String>?) = size > 6000
    }

    val setting: String get() = io.github.zwsys.yunkit.fs.Prefs.getString("lang") ?: AUTO

    fun set(v: String) { io.github.zwsys.yunkit.fs.Prefs.putString("lang", v); init() }

    fun init() {
        val want = setting.let { if (it == AUTO) systemLang() else it }
        lang = want
        synchronized(cache) { cache.clear() }
        if (want == "zh") { exact = emptyMap(); tpls = emptyList(); pieces = emptyMap(); return }
        val m = HashMap<String, String>(4096)
        val t = ArrayList<Tpl>()
        try {
            io.github.zwsys.yunkit.YunKitApp.app.assets.open("i18n/$want.tsv").bufferedReader().useLines { lines ->
                for (line in lines) {
                    val tab = line.indexOf('\t'); if (tab <= 0) continue
                    val k = unesc(line.substring(0, tab)); val v = unesc(line.substring(tab + 1))
                    if (k.contains('⟦')) tpl(k, v)?.let { t += it } else m[k] = v
                }
            }
        } catch (_: Throwable) {}
        exact = m
        tpls = t.sortedByDescending { it.re.pattern.length }   // most specific first
        pieces = m.entries.filter { it.key.length >= 2 }.map { it.key to it.value }
            .groupBy { it.first[0] }.mapValues { e -> e.value.sortedByDescending { it.first.length } }
    }

    private fun systemLang(): String {
        val l = java.util.Locale.getDefault()
        if (l.language != "zh") return "en"
        val tw = l.script == "Hant" || l.country in setOf("TW", "HK", "MO")
        return if (tw) "zh-TW" else "zh"
    }

    private fun unesc(s: String): String {
        if (!s.contains('\\')) return s
        val b = StringBuilder(s.length); var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) { when (val e = s[i + 1]) { 'n' -> b.append('\n'); 't' -> b.append('\t'); else -> b.append(e) }; i += 2 }
            else { b.append(c); i++ }
        }
        return b.toString()
    }

    private fun tpl(k: String, v: String): Tpl? = try {
        val ph = Regex("⟦(\\d)⟧")
        val order = ph.findAll(k).map { it.groupValues[1].toInt() }.toList()
        val parts = k.split(ph)
        val sb = StringBuilder("^")
        parts.forEachIndexed { i, p -> sb.append(Regex.escape(p)); if (i < parts.size - 1) sb.append("(.*?)") }
        sb.append("$")
        Tpl(Regex(sb.toString(), RegexOption.DOT_MATCHES_ALL), order, v)
    } catch (_: Throwable) { null }

    private fun hasCjk(s: String): Boolean { for (c in s) if (c in '\u4e00'..'\u9fff') return true; return false }

    /** Translate a UI string for the current language (no-op for 简体中文 or strings without Chinese). */
    fun tr(s: String): String {
        if (lang == "zh" || s.isEmpty() || !hasCjk(s)) return s
        synchronized(cache) { cache[s]?.let { return it } }
        val r = translate(s, 0)
        synchronized(cache) { cache[s] = r }
        return r
    }

    private fun translate(s: String, depth: Int): String {
        exact[s]?.let { return it }
        // surrounding whitespace / trailing punctuation the dictionary doesn't have
        val trimmed = s.trim()
        if (trimmed != s && trimmed.isNotEmpty()) exact[trimmed]?.let { return s.replace(trimmed, it) }
        if (depth < 2) for (t in tpls) {
            val m = t.re.matchEntire(s) ?: continue
            var out = t.out
            t.order.forEachIndexed { gi, n ->
                val g = m.groupValues[gi + 1]
                out = out.replace("⟦$n⟧", if (hasCjk(g)) translate(g, depth + 1) else g)
            }
            return out
        }
        // pieces joined with +: replace known fragments, keep the result only if nothing Chinese is left
        val b = StringBuilder(); var i = 0; var hit = false
        while (i < s.length) {
            val cands = pieces[s[i]]
            val p = cands?.firstOrNull { s.startsWith(it.first, i) }
            if (p != null) { b.append(p.second); i += p.first.length; hit = true } else { b.append(s[i]); i++ }
        }
        val r = b.toString()
        return if (hit && !hasCjk(r)) r else s
    }

    val isEnglish get() = lang == "en"
}

/** Drop-in for material3 Text that shows the string in the chosen language. [raw] = user content (file names…), never translated. */
@Composable
fun Text(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontStyle: FontStyle? = null,
    fontWeight: FontWeight? = null,
    fontFamily: FontFamily? = null,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    textDecoration: TextDecoration? = null,
    textAlign: TextAlign? = null,
    lineHeight: TextUnit = TextUnit.Unspecified,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    minLines: Int = 1,
    onTextLayout: ((TextLayoutResult) -> Unit)? = null,
    style: TextStyle = androidx.compose.material3.LocalTextStyle.current,
    raw: Boolean = false,
) = androidx.compose.material3.Text(
    text = if (raw) text else L.tr(text), modifier = modifier, color = color, fontSize = fontSize, fontStyle = fontStyle, fontWeight = fontWeight,
    fontFamily = fontFamily, letterSpacing = letterSpacing, textDecoration = textDecoration, textAlign = textAlign, lineHeight = lineHeight,
    overflow = overflow, softWrap = softWrap, maxLines = maxLines, minLines = minLines, onTextLayout = onTextLayout, style = style
)

@Composable
fun Text(
    text: AnnotatedString,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontStyle: FontStyle? = null,
    fontWeight: FontWeight? = null,
    fontFamily: FontFamily? = null,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    textDecoration: TextDecoration? = null,
    textAlign: TextAlign? = null,
    lineHeight: TextUnit = TextUnit.Unspecified,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    minLines: Int = 1,
    onTextLayout: (TextLayoutResult) -> Unit = {},
    style: TextStyle = androidx.compose.material3.LocalTextStyle.current,
) = androidx.compose.material3.Text(
    text = text, modifier = modifier, color = color, fontSize = fontSize, fontStyle = fontStyle, fontWeight = fontWeight,
    fontFamily = fontFamily, letterSpacing = letterSpacing, textDecoration = textDecoration, textAlign = textAlign, lineHeight = lineHeight,
    overflow = overflow, softWrap = softWrap, maxLines = maxLines, minLines = minLines, onTextLayout = onTextLayout, style = style
)
