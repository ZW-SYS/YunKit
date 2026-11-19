package io.github.zwsys.yunkit.docs

import io.github.zwsys.yunkit.docs.Px.attr
import io.github.zwsys.yunkit.docs.Px.local
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.util.zip.ZipFile

/** TXT novels (chapter detection) and EPUB → [Book]. */
object Books {
    private val CHAPTER = Regex(
        "^[ \\t\\u3000]*(" +
            "第[0-9０-９零〇一二两三四五六七八九十百千万壹贰叁肆伍陆柒捌玖拾佰仟]{1,9}[章节回卷集部篇幕话][^\\n]{0,40}" +
            "|(?:序章|序言|序|楔子|引子|前言|番外|尾声|后记|终章|完本感言|内容简介|简介|作品相关)(?:[ \\t\\u3000：:·、—\\-]+[^\\n]{0,30})?" +
            "|(?i:chapter|part)\\s*[0-9ivxlc]+[^\\n]{0,40}" +
            ")[ \\t\\u3000]*$",
        RegexOption.MULTILINE,
    )

    fun txt(text: String, title: String): Book {
        val ms = CHAPTER.findAll(text).filter { val v = it.value.trim(); v.length <= 50 && !v.endsWith("。") && !v.endsWith("，") }.toList()
        val chapters = ArrayList<Book.Chapter>()
        if (ms.size >= 2) {
            val first = ms.first().range.first
            if (first > 0) {
                val pre = paragraphs(text.substring(0, first))
                if (pre.isNotEmpty()) chapters += Book.Chapter("开篇", pre)
            }
            ms.forEachIndexed { i, m ->
                val start = m.range.last + 1
                val end = if (i + 1 < ms.size) ms[i + 1].range.first else text.length
                chapters += Book.Chapter(m.value.trim().replace(Regex("\\s+"), " "), paragraphs(text.substring(start.coerceAtMost(end), end)))
            }
        } else {
            // No chapter headings: split into ~5000-character sections at paragraph boundaries.
            val all = paragraphs(text)
            var cur = ArrayList<String>(); var n = 0
            for (p in all) {
                cur += p; n += p.length
                if (n > 5000) { chapters += Book.Chapter("第 ${chapters.size + 1} 节", cur); cur = ArrayList(); n = 0 }
            }
            if (cur.isNotEmpty() || chapters.isEmpty()) chapters += Book.Chapter(if (chapters.isEmpty()) title else "第 ${chapters.size + 1} 节", cur)
        }
        return Book(title, chapters)
    }

    private fun paragraphs(s: String): List<String> =
        s.split('\n').map { it.trim { c -> c == ' ' || c == '\t' || c == '\u3000' || c == '\r' || c == '\u00A0' } }.filter { it.isNotEmpty() }

    fun epub(f: File): Book = ZipFile(f).use { z ->
        val container = Px.zipText(z, "META-INF/container.xml") ?: throw java.io.IOException("不是有效的 EPUB（缺少 container.xml）")
        val opfPath = Regex("full-path=\"([^\"]+)\"").find(container)?.groupValues?.get(1) ?: throw java.io.IOException("EPUB 缺少 OPF")
        val opf = Px.zipText(z, opfPath) ?: throw java.io.IOException("EPUB 缺少 OPF")
        val base = opfPath.substringBeforeLast('/', "")
        val manifest = HashMap<String, Pair<String, String>>() // id -> href, media-type
        val spine = ArrayList<String>()
        var title = f.nameWithoutExtension
        var tocId: String? = null; var navHref: String? = null
        run {
            val p = Px.parser(opf)
            while (p.next() != XmlPullParser.END_DOCUMENT) {
                if (p.eventType != XmlPullParser.START_TAG) continue
                when (p.local) {
                    "title" -> p.nextText().trim().takeIf { it.isNotEmpty() }?.let { title = it }
                    "item" -> {
                        val id = p.attr("id") ?: continue
                        val href = java.net.URLDecoder.decode(p.attr("href") ?: continue, "UTF-8")
                        manifest[id] = Px.resolve(base, href) to (p.attr("media-type") ?: "")
                        if ((p.attr("properties") ?: "").contains("nav")) navHref = Px.resolve(base, href)
                    }
                    "spine" -> tocId = p.attr("toc")
                    "itemref" -> p.attr("idref")?.let { spine += it }
                }
            }
        }
        // Titles from the NCX (EPUB 2) or nav document (EPUB 3).
        val titles = HashMap<String, String>()
        tocId?.let { manifest[it]?.first }?.let { ncxPath ->
            Px.zipText(z, ncxPath)?.let { ncx ->
                val nb = ncxPath.substringBeforeLast('/', "")
                Regex("(?s)<navPoint[^>]*>.*?<text>(.*?)</text>.*?<content[^>]*src=\"([^\"]+)\"").findAll(ncx).forEach { m ->
                    val key = Px.resolve(nb, java.net.URLDecoder.decode(m.groupValues[2].substringBefore('#'), "UTF-8"))
                    if (key !in titles) titles[key] = Xml.unescape(m.groupValues[1]).trim()
                }
            }
        }
        if (titles.isEmpty()) navHref?.let { np ->
            Px.zipText(z, np)?.let { nav ->
                val nb = np.substringBeforeLast('/', "")
                Regex("(?s)<a[^>]*href=\"([^\"]+)\"[^>]*>(.*?)</a>").findAll(nav).forEach { m ->
                    val key = Px.resolve(nb, java.net.URLDecoder.decode(m.groupValues[1].substringBefore('#'), "UTF-8"))
                    if (key !in titles) titles[key] = Xml.unescape(m.groupValues[2].replace(Regex("<[^>]+>"), "")).trim()
                }
            }
        }
        val chapters = ArrayList<Book.Chapter>()
        for (id in spine) {
            val (href, type) = manifest[id] ?: continue
            if (!type.contains("html") && !href.endsWith("html") && !href.endsWith("htm")) continue
            val html = Px.zipText(z, href) ?: continue
            val (h1, paras) = Xml.htmlParagraphs(html)
            if (paras.isEmpty()) continue
            val t = titles[href] ?: h1 ?: "第 ${chapters.size + 1} 节"
            val body = if (paras.firstOrNull() == t) paras.drop(1) else paras
            if (body.isEmpty()) continue
            chapters += Book.Chapter(t, body)
        }
        if (chapters.isEmpty()) throw java.io.IOException("EPUB 中没有可显示的正文")
        Book(title, chapters)
    }
}
