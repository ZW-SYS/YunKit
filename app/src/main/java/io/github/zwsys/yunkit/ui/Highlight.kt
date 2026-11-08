package io.github.zwsys.yunkit.ui

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import io.github.zwsys.yunkit.fs.FileTypes

enum class Lang { Plain, Smali, Java, Xml, Json, Script }

/**
 * A small single-pass highlighter. Works line by line (a block comment that spans lines is tracked
 * via [State]) so the large-file viewer can highlight only the lines that are on screen.
 */
object Highlight {
    fun langFor(name: String): Lang = when (FileTypes.ext(name)) {
        "smali" -> Lang.Smali
        "java", "kt", "kts", "gradle", "c", "cpp", "h", "hpp", "js", "ts", "go", "rs", "php", "css" -> Lang.Java
        "xml", "html", "htm", "svg" -> Lang.Xml
        "json" -> Lang.Json
        "sh", "py", "yml", "yaml", "toml", "properties", "prop", "pro", "ini", "cfg", "conf", "rc", "mf", "sf", "lua", "sql", "bat" -> Lang.Script
        else -> Lang.Plain
    }

    private val javaKw = ("abstract assert boolean break byte case catch char class const continue default do double else enum extends final finally " +
        "float for goto if implements import instanceof int interface long native new package private protected public return short static " +
        "strictfp super switch synchronized this throw throws transient try void volatile while var val fun object when is in as typealias " +
        "true false null let const function def import from return elif lambda None True False self struct fn impl mut pub use mod match").split(' ').toSet()
    private val smaliKw = setOf("public", "private", "protected", "static", "final", "abstract", "synthetic", "constructor", "bridge", "varargs",
        "native", "interface", "enum", "annotation", "volatile", "transient", "declared-synchronized", "synchronized", "strictfp", "system", "build", "runtime")

    class State { var inBlockComment = false }

    private val sKw get() = SpanStyle(color = SyntaxColors.Keyword)
    private val sStr get() = SpanStyle(color = SyntaxColors.String)
    private val sCom get() = SpanStyle(color = SyntaxColors.Comment, fontStyle = FontStyle.Italic)
    private val sNum get() = SpanStyle(color = SyntaxColors.Number)
    private val sType get() = SpanStyle(color = SyntaxColors.Type)
    private val sDir get() = SpanStyle(color = SyntaxColors.Directive)
    private val sReg get() = SpanStyle(color = SyntaxColors.Register)
    private val sTag get() = SpanStyle(color = SyntaxColors.Tag)
    private val sAttr get() = SpanStyle(color = SyntaxColors.Attr)

    fun line(text: String, lang: Lang, st: State = State()): AnnotatedString = buildAnnotatedString {
        append(text)
        if (lang == Lang.Plain || text.length > 4000) return@buildAnnotatedString
        spans(text, lang, st) { s, a, b -> addStyle(s, a, b) }
    }

    /** Whole-text highlight for the editor (capped by caller). */
    fun all(text: String, lang: Lang): AnnotatedString = buildAnnotatedString {
        append(text)
        if (lang == Lang.Plain) return@buildAnnotatedString
        val st = State()
        var start = 0
        while (start <= text.length) {
            var end = text.indexOf('\n', start)
            if (end < 0) end = text.length
            if (end - start <= 4000) {
                val l = text.substring(start, end)
                val base = start
                spans(l, lang, st) { s, a, b -> addStyle(s, base + a, base + b) }
            }
            start = end + 1
        }
    }

    private inline fun spans(t: String, lang: Lang, st: State, add: (SpanStyle, Int, Int) -> Unit) {
        when (lang) {
            Lang.Xml -> xml(t, add)
            else -> code(t, lang, st, add)
        }
    }

    private inline fun code(t: String, lang: Lang, st: State, add: (SpanStyle, Int, Int) -> Unit) {
        var i = 0
        val n = t.length
        val cStyle = lang == Lang.Java || lang == Lang.Json
        if (st.inBlockComment) {
            val e = t.indexOf("*/")
            if (e < 0) { add(sCom, 0, n); return }
            add(sCom, 0, e + 2); i = e + 2; st.inBlockComment = false
        }
        while (i < n) {
            val c = t[i]
            when {
                lang == Lang.Smali && c == '#' -> { add(sCom, i, n); return }
                lang == Lang.Script && (c == '#' || (c == ';' && i == 0)) && (i == 0 || t[i - 1].isWhitespace()) -> { add(sCom, i, n); return }
                cStyle && c == '/' && i + 1 < n && t[i + 1] == '/' -> { add(sCom, i, n); return }
                cStyle && c == '/' && i + 1 < n && t[i + 1] == '*' -> {
                    val e = t.indexOf("*/", i + 2)
                    if (e < 0) { add(sCom, i, n); st.inBlockComment = true; return }
                    add(sCom, i, e + 2); i = e + 2
                }
                c == '"' || (c == '\'' && lang != Lang.Smali) -> {
                    var j = i + 1
                    while (j < n && t[j] != c) { if (t[j] == '\\') j++; j++ }
                    val e = minOf(n, j + 1)
                    add(sStr, i, e); i = e
                }
                lang == Lang.Smali && c == '.' && (i == 0 || t[i - 1].isWhitespace()) -> {
                    var j = i + 1; while (j < n && (t[j].isLetterOrDigit() || t[j] == '-')) j++
                    add(sDir, i, j); i = j
                }
                lang == Lang.Smali && c == 'L' && (i == 0 || !t[i - 1].isLetterOrDigit()) && t.indexOf(';', i) > i && !t.substring(i, t.indexOf(';', i)).contains(' ') -> {
                    val e = t.indexOf(';', i) + 1
                    add(sType, i, e); i = e
                }
                lang == Lang.Smali && (c == 'v' || c == 'p') && (i == 0 || !t[i - 1].isLetterOrDigit()) && i + 1 < n && t[i + 1].isDigit() -> {
                    var j = i + 1; while (j < n && t[j].isDigit()) j++
                    if (j >= n || !t[j].isLetterOrDigit()) { add(sReg, i, j); i = j } else i = j
                }
                lang == Lang.Smali && c == ':' -> {
                    var j = i + 1; while (j < n && (t[j].isLetterOrDigit() || t[j] == '_')) j++
                    add(sKw, i, j); i = maxOf(j, i + 1)
                }
                c.isDigit() && (i == 0 || !t[i - 1].isLetterOrDigit() && t[i - 1] != '_') -> {
                    var j = i + 1; while (j < n && (t[j].isLetterOrDigit() || t[j] == '.')) j++
                    add(sNum, i, j); i = j
                }
                c == '-' && lang == Lang.Smali && i + 1 < n && t[i + 1].isDigit() -> {
                    var j = i + 1; while (j < n && (t[j].isLetterOrDigit())) j++
                    add(sNum, i, j); i = j
                }
                c.isLetter() || c == '_' || c == '@' -> {
                    var j = i + 1; while (j < n && (t[j].isLetterOrDigit() || t[j] == '_' || (lang == Lang.Smali && (t[j] == '-' || t[j] == '/')))) j++
                    val w = t.substring(i, j)
                    when {
                        lang == Lang.Smali && w in smaliKw -> add(sKw, i, j)
                        lang == Lang.Smali && i > 0 && t.substring(0, i).isBlank() -> add(sKw, i, j) // opcode
                        lang != Lang.Smali && w in javaKw -> add(sKw, i, j)
                        lang == Lang.Java && w[0] == '@' -> add(sDir, i, j)
                        lang == Lang.Java && w[0].isUpperCase() -> add(sType, i, j)
                    }
                    i = j
                }
                else -> i++
            }
        }
    }

    private inline fun xml(t: String, add: (SpanStyle, Int, Int) -> Unit) {
        var i = 0; val n = t.length
        while (i < n) {
            val c = t[i]
            if (t.startsWith("<!--", i)) { val e = t.indexOf("-->", i); val end = if (e < 0) n else e + 3; add(sCom, i, end); i = end; continue }
            if (c == '<') {
                var j = i + 1; if (j < n && (t[j] == '/' || t[j] == '?' || t[j] == '!')) j++
                while (j < n && !t[j].isWhitespace() && t[j] != '>' && t[j] != '/') j++
                add(sTag, i, j); i = j; continue
            }
            if (c == '"') { var j = i + 1; while (j < n && t[j] != '"') j++; val e = minOf(n, j + 1); add(sStr, i, e); i = e; continue }
            if (c.isLetter() && i > 0 && (t[i - 1].isWhitespace())) {
                var j = i; while (j < n && t[j] != '=' && !t[j].isWhitespace() && t[j] != '>') j++
                if (j < n && t[j] == '=') add(sAttr, i, j)
                i = maxOf(j, i + 1); continue
            }
            i++
        }
    }

    /** VisualTransformation for BasicTextField; identity offsets, so it is cheap to apply. */
    class Transform(private val lang: Lang) : VisualTransformation {
        private var lastText: String? = null
        private var last: AnnotatedString? = null
        override fun filter(text: AnnotatedString): TransformedText {
            val s = text.text
            val out = if (s === lastText || s == lastText) last!! else (if (s.length > 300_000) AnnotatedString(s) else all(s, lang)).also { lastText = s; last = it }
            return TransformedText(out, OffsetMapping.Identity)
        }
    }
}
