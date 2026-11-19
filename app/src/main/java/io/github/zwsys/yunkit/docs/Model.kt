package io.github.zwsys.yunkit.docs

/** Rich-text document model shared by the Word / ODT / RTF / old-DOC readers. */
data class Run(
    val text: String,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val underline: Boolean = false,
    val strike: Boolean = false,
    /** ARGB or null for default. */
    val color: Int? = null,
    /** Font size in points or null. */
    val size: Float? = null,
    val highlight: Int? = null,
    val sup: Boolean = false,
    val sub: Boolean = false,
)

sealed class Block {
    class Para(
        val runs: List<Run>,
        /** 0 start, 1 center, 2 end, 3 justify */
        val align: Int = 0,
        /** 0 = body, 1..6 = heading level, -1 = title */
        val heading: Int = 0,
        /** List marker ("•", "1.") or null. */
        val bullet: String? = null,
        /** Left indent in points. */
        val indent: Float = 0f,
        val firstLine: Float = 0f,
    ) : Block() {
        val plain: String get() = runs.joinToString("") { it.text }
    }
    class Table(val rows: List<List<List<Block>>>) : Block()
    class Image(val load: () -> ByteArray?, val widthPt: Float = 0f, val heightPt: Float = 0f) : Block()
    object PageBreak : Block()
}

class DocModel(val blocks: List<Block>, val info: String = "", val note: String? = null) {
    val textLength: Int by lazy { blocks.sumOf { len(it) } }
    private fun len(b: Block): Int = when (b) {
        is Block.Para -> b.plain.length
        is Block.Table -> b.rows.sumOf { r -> r.sumOf { c -> c.sumOf { len(it) } } }
        else -> 0
    }
}

/** Reader model shared by TXT novels and EPUB. */
class Book(val title: String, val chapters: List<Chapter>) {
    class Chapter(val title: String, val paragraphs: List<String>)
}

object Xml {
    fun unescape(s: String): String {
        if (!s.contains('&')) return s
        val sb = StringBuilder()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '&') {
                val semi = s.indexOf(';', i)
                if (semi in (i + 2)..(i + 10)) {
                    val ent = s.substring(i + 1, semi)
                    val r: String? = when {
                        ent == "amp" -> "&"; ent == "lt" -> "<"; ent == "gt" -> ">"; ent == "quot" -> "\""; ent == "apos" -> "'"
                        ent == "nbsp" -> "\u00A0"; ent == "mdash" -> "—"; ent == "ndash" -> "–"; ent == "hellip" -> "…"
                        ent == "ldquo" -> "“"; ent == "rdquo" -> "”"; ent == "lsquo" -> "‘"; ent == "rsquo" -> "’"; ent == "middot" -> "·"
                        ent.startsWith("#x") || ent.startsWith("#X") -> ent.substring(2).toIntOrNull(16)?.let { String(Character.toChars(it)) }
                        ent.startsWith("#") -> ent.substring(1).toIntOrNull()?.let { String(Character.toChars(it)) }
                        else -> null
                    }
                    if (r != null) { sb.append(r); i = semi + 1; continue }
                }
            }
            sb.append(c); i++
        }
        return sb.toString()
    }

    /** Very forgiving HTML → paragraphs (EPUB chapters, which are often not well-formed XML). */
    fun htmlParagraphs(html: String): Pair<String?, List<String>> {
        var h = html
        h = h.replace(Regex("(?is)<(script|style|head)[^>]*>.*?</\\1>"), " ")
        val title = Regex("(?is)<h[1-3][^>]*>(.*?)</h[1-3]>").find(h)?.groupValues?.get(1)
            ?.replace(Regex("<[^>]+>"), "")?.let { unescape(it).trim() }?.takeIf { it.isNotEmpty() && it.length < 80 }
        h = h.replace(Regex("(?i)<br\\s*/?>"), "\n")
        h = h.replace(Regex("(?i)</(p|div|h[1-6]|li|tr|blockquote|section|article|pre)>"), "\n")
        h = h.replace(Regex("(?i)<(p|div|h[1-6]|li|tr|blockquote|section|article|pre)(?=[\\s>/])"), "\n<$1")
        h = h.replace(Regex("(?s)<[^>]*>"), "")
        val paras = unescape(h).split('\n').map { it.replace('\u00A0', ' ').trim() }.filter { it.isNotEmpty() }
        return title to paras
    }
}
