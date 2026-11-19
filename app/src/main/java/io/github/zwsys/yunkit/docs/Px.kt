package io.github.zwsys.yunkit.docs

import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.InputStream
import java.util.zip.ZipFile

/** Thin helpers over a namespace-unaware pull parser: names are matched by local part. */
object Px {
    fun parser(input: InputStream): XmlPullParser =
        XmlPullParserFactory.newInstance().apply { isNamespaceAware = false }.newPullParser().apply {
            setInput(input, null)
        }

    fun parser(text: String): XmlPullParser =
        XmlPullParserFactory.newInstance().apply { isNamespaceAware = false }.newPullParser().apply {
            setInput(java.io.StringReader(text))
        }

    val XmlPullParser.local: String get() = name.substringAfter(':')

    fun XmlPullParser.attr(local: String): String? {
        for (i in 0 until attributeCount) if (getAttributeName(i).substringAfter(':') == local) return getAttributeValue(i)
        return null
    }

    /** Skip the current element (parser on its START_TAG) including children. */
    fun XmlPullParser.skip() {
        var depth = 1
        while (depth > 0) {
            when (next()) {
                XmlPullParser.START_TAG -> depth++
                XmlPullParser.END_TAG -> depth--
                XmlPullParser.END_DOCUMENT -> return
            }
        }
    }

    /** Iterate the children of the current element; [block] must consume each child it is given (or call skip). */
    inline fun XmlPullParser.children(block: (String) -> Unit) {
        val d = depth
        while (true) {
            val t = next()
            if (t == XmlPullParser.END_DOCUMENT) return
            if (t == XmlPullParser.END_TAG && depth == d) return
            if (t == XmlPullParser.START_TAG) {
                val before = depth
                block(local)
                // If the handler didn't consume the element, skip it.
                if (depth == before && eventType == XmlPullParser.START_TAG) skip()
            }
        }
    }

    fun zipText(z: ZipFile, path: String): String? = z.getEntry(path)?.let { e -> z.getInputStream(e).use { String(it.readBytes(), Charsets.UTF_8) } }
    fun zipBytes(z: ZipFile, path: String): ByteArray? = z.getEntry(path)?.let { e -> z.getInputStream(e).use { it.readBytes() } }

    /** OPC relationships: Id → resolved zip path. */
    fun rels(z: ZipFile, partPath: String): Map<String, String> {
        val dir = partPath.substringBeforeLast('/', "")
        val relPath = (if (dir.isEmpty()) "" else "$dir/") + "_rels/" + partPath.substringAfterLast('/') + ".rels"
        val txt = zipText(z, relPath) ?: return emptyMap()
        val out = HashMap<String, String>()
        val p = parser(txt)
        while (p.next() != XmlPullParser.END_DOCUMENT) {
            if (p.eventType == XmlPullParser.START_TAG && p.local == "Relationship") {
                val id = p.attr("Id") ?: continue
                val target = p.attr("Target") ?: continue
                if (p.attr("TargetMode") == "External") continue
                out[id] = resolve(dir, target)
            }
        }
        return out
    }

    fun resolve(baseDir: String, target: String): String {
        if (target.startsWith("/")) return target.trimStart('/')
        val parts = (if (baseDir.isEmpty()) emptyList() else baseDir.split('/')).toMutableList()
        for (seg in target.split('/')) when (seg) { ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.lastIndex); ".", "" -> {}; else -> parts += seg }
        return parts.joinToString("/")
    }

    fun hexColor(v: String?): Int? {
        if (v == null || v.equals("auto", true) || v.length != 6) return null
        return v.toIntOrNull(16)?.let { (0xFF shl 24) or it }
    }
}
