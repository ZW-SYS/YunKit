package io.github.zwsys.yunkit.screens

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import io.github.zwsys.yunkit.MainActivity
import io.github.zwsys.yunkit.ui.C
import io.github.zwsys.yunkit.ui.CompactBar
import io.github.zwsys.yunkit.ui.Ic
import io.github.zwsys.yunkit.ui.IconBtn
import io.github.zwsys.yunkit.ui.Nav
import io.github.zwsys.yunkit.ui.Screen
import io.github.zwsys.yunkit.ui.Ui
import java.io.File

/**
 * Renders a local HTML page (JavaScript on, relative images / CSS / scripts resolved from the file's
 * folder) — or an in-memory document such as converted Markdown. Web links open in the browser
 * (云匣 has no network permission of its own).
 */
class HtmlScreen(
    private val title: String,
    private val file: File?,
    private val html: String? = null,
    private val baseDir: File? = file?.parentFile,
    private val onSource: (() -> Unit)? = null,
    private val sourceLabel: String = "查看源码",
) : Screen() {
    private var web: WebView? = null
    private var progress by mutableIntStateOf(0)
    private var pageTitle by mutableStateOf<String?>(null)

    override fun onBack(): Boolean {
        val w = web ?: return false
        if (w.canGoBack()) { w.goBack(); return true }
        return false
    }

    override fun onClose() { web?.let { it.stopLoading(); it.destroy() }; web = null }

    @SuppressLint("SetJavaScriptEnabled")
    private fun create(ctx: android.content.Context) = WebView(ctx).apply {
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.allowFileAccess = true
        @Suppress("DEPRECATION") settings.allowFileAccessFromFileURLs = true
        @Suppress("DEPRECATION") settings.allowUniversalAccessFromFileURLs = true
        settings.builtInZoomControls = true
        settings.displayZoomControls = false
        settings.useWideViewPort = true
        settings.loadWithOverviewMode = true
        settings.mediaPlaybackRequiresUserGesture = false
        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean {
                val u = req.url
                if (u.scheme == "http" || u.scheme == "https" || u.scheme == "mailto" || u.scheme == "tel") {
                    try { context.startActivity(Intent(Intent.ACTION_VIEW, u)) } catch (e: Exception) { Ui.toast("没有可打开链接的应用") }
                    return true
                }
                return false
            }
        }
        webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, p: Int) { this@HtmlScreen.progress = p }
            override fun onReceivedTitle(view: WebView, t: String?) { if (!t.isNullOrBlank() && !t.startsWith("file:") && !t.startsWith("data:")) this@HtmlScreen.pageTitle = t }
        }
        if (html != null) loadDataWithBaseURL(baseDir?.let { Uri.fromFile(it).toString() + "/" } ?: "about:blank", html, "text/html", "utf-8", null)
        else if (file != null) loadUrl(Uri.fromFile(file).toString())
        web = this
    }

    @Composable
    override fun Content() {
        Column(Modifier.fillMaxSize().background(C.Card)) {
            CompactBar(title, pageTitle ?: file?.parent) {
                if (onSource != null) IconBtn(Ic.Code, sourceLabel, { onSource.invoke() })
                IconBtn(Ic.Refresh, "刷新", { web?.reload() })
                if (file != null) IconBtn(Ic.Open, "用其他应用打开", { MainActivity.openExternal(file) })
            }
            val p by animateFloatAsState(progress / 100f, label = "wp")
            val barAlpha by animateFloatAsState(if (progress in 1..99) 1f else 0f, label = "wa")
            Box(Modifier.fillMaxWidth().height(2.dp)) {
                Box(Modifier.fillMaxWidth(p).fillMaxHeight().graphicsLayer { alpha = barAlpha }.background(C.Blue))
            }
            AndroidView(factory = { ctx -> web?.also { w -> (w.parent as? android.view.ViewGroup)?.removeView(w) } ?: create(ctx) }, modifier = Modifier.fillMaxSize())
        }
    }

    companion object {
        fun markdown(f: File, text: String, onEdit: () -> Unit) =
            HtmlScreen(f.name, null, Markdown.page(text), f.parentFile, onEdit, "编辑")
    }
}

/** Small Markdown → HTML converter (CommonMark-ish subset) for previews. */
object Markdown {
    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    private fun inline(s0: String): String {
        val codes = ArrayList<String>()
        var s = Regex("`([^`]+)`").replace(s0) { codes += "<code>" + esc(it.groupValues[1]) + "</code>"; "\u0000${codes.size - 1}\u0000" }
        s = esc(s)
        s = Regex("!\\[([^\\]]*)]\\(([^)\\s]+)(?:\\s+\"[^\"]*\")?\\)").replace(s) { "<img alt=\"${it.groupValues[1]}\" src=\"${it.groupValues[2]}\">" }
        s = Regex("\\[([^\\]]+)]\\(([^)\\s]+)(?:\\s+\"[^\"]*\")?\\)").replace(s) { "<a href=\"${it.groupValues[2]}\">${it.groupValues[1]}</a>" }
        s = Regex("\\*\\*(.+?)\\*\\*|__(.+?)__").replace(s) { "<strong>" + (it.groupValues[1].ifEmpty { it.groupValues[2] }) + "</strong>" }
        s = Regex("(?<![*\\w])\\*(?!\\s)(.+?)(?<!\\s)\\*(?!\\*)").replace(s) { "<em>${it.groupValues[1]}</em>" }
        s = Regex("~~(.+?)~~").replace(s) { "<del>${it.groupValues[1]}</del>" }
        s = Regex("(?<![\"=])(https?://[^\\s<]+)").replace(s) { "<a href=\"${it.value}\">${it.value}</a>" }
        s = Regex("\u0000(\\d+)\u0000").replace(s) { codes[it.groupValues[1].toInt()] }
        return s
    }

    fun toHtml(md: String): String {
        val out = StringBuilder()
        val lines = md.replace("\r\n", "\n").split('\n')
        var i = 0
        val para = ArrayList<String>()
        fun flush() { if (para.isNotEmpty()) { out.append("<p>").append(para.joinToString("<br>") { inline(it) }).append("</p>\n"); para.clear() } }
        while (i < lines.size) {
            val l = lines[i]
            val t = l.trim()
            when {
                t.startsWith("```") || t.startsWith("~~~") -> {
                    flush(); val fence = t.take(3); i++
                    val sb = StringBuilder()
                    while (i < lines.size && !lines[i].trim().startsWith(fence)) { sb.append(esc(lines[i])).append('\n'); i++ }
                    out.append("<pre><code>").append(sb).append("</code></pre>\n")
                }
                t.isEmpty() -> flush()
                Regex("^#{1,6}\\s").containsMatchIn(t) -> { flush(); val n = t.takeWhile { it == '#' }.length; out.append("<h$n>").append(inline(t.drop(n).trim().trimEnd('#').trim())).append("</h$n>\n") }
                Regex("^(-{3,}|\\*{3,}|_{3,})$").matches(t) -> { flush(); out.append("<hr>\n") }
                t.startsWith(">") -> {
                    flush(); val sb = ArrayList<String>()
                    while (i < lines.size && lines[i].trim().startsWith(">")) { sb += lines[i].trim().removePrefix(">").trim(); i++ }
                    out.append("<blockquote>").append(toHtml(sb.joinToString("\n"))).append("</blockquote>\n"); continue
                }
                Regex("^([-*+]|\\d+[.)])\\s").containsMatchIn(t) -> {
                    flush(); val ordered = t[0].isDigit()
                    out.append(if (ordered) "<ol>" else "<ul>")
                    while (i < lines.size && Regex("^\\s*([-*+]|\\d+[.)])\\s").containsMatchIn(lines[i])) {
                        var item = lines[i].trim().replaceFirst(Regex("^([-*+]|\\d+[.)])\\s+"), "")
                        val task = Regex("^\\[([ xX])]\\s").find(item)
                        if (task != null) item = (if (task.groupValues[1].isBlank()) "☐ " else "☑ ") + item.substring(task.value.length)
                        out.append("<li>").append(inline(item)).append("</li>"); i++
                    }
                    out.append(if (ordered) "</ol>\n" else "</ul>\n"); continue
                }
                t.startsWith("|") && i + 1 < lines.size && Regex("^\\|?\\s*:?-{2,}").containsMatchIn(lines[i + 1].trim()) -> {
                    flush()
                    fun cells(s: String) = s.trim().trim('|').split('|').map { it.trim() }
                    out.append("<table><thead><tr>"); cells(t).forEach { out.append("<th>").append(inline(it)).append("</th>") }; out.append("</tr></thead><tbody>")
                    i += 2
                    while (i < lines.size && lines[i].trim().startsWith("|")) { out.append("<tr>"); cells(lines[i]).forEach { out.append("<td>").append(inline(it)).append("</td>") }; out.append("</tr>"); i++ }
                    out.append("</tbody></table>\n"); continue
                }
                else -> para += t
            }
            i++
        }
        flush()
        return out.toString()
    }

    fun page(md: String) = """<!doctype html><html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<style>
:root{color-scheme:light dark}
body{font:16px/1.7 -apple-system,"PingFang SC","Noto Sans CJK SC",sans-serif;margin:0;padding:18px 20px 60px;color:#1f2328;background:#fff;word-wrap:break-word}
h1,h2{border-bottom:1px solid #d8dee4;padding-bottom:.3em}
h1{font-size:1.7em}h2{font-size:1.4em}h3{font-size:1.2em}
a{color:#0969da;text-decoration:none}
code{background:rgba(129,139,152,.15);padding:.15em .4em;border-radius:6px;font:.88em ui-monospace,monospace}
pre{background:#f6f8fa;padding:14px;border-radius:10px;overflow:auto}pre code{background:none;padding:0}
blockquote{margin:0;padding:0 1em;color:#59636e;border-left:.25em solid #d1d9e0}
table{border-collapse:collapse;display:block;overflow:auto}th,td{border:1px solid #d1d9e0;padding:6px 12px}th{background:#f6f8fa}
img{max-width:100%;border-radius:8px}hr{border:0;height:1px;background:#d8dee4}
@media (prefers-color-scheme:dark){body{background:#000;color:#e6edf3}pre,th{background:#161b22}a{color:#4493f8}h1,h2{border-color:#30363d}td,th{border-color:#30363d}blockquote{color:#9198a1;border-color:#30363d}}
</style></head><body>${toHtml(md)}</body></html>"""
}
