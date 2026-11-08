package io.github.zwsys.yunkit.apk

import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Read-only decoder for Android binary XML (AndroidManifest.xml and res/ xml inside an APK) → text.
 * Resource references are shown as @0x7f… (no resources.arsc lookup in this version).
 */
object Axml {
    private const val RES_XML = 0x0003
    private const val STRING_POOL = 0x0001
    private const val RES_MAP = 0x0180
    private const val NS_START = 0x0100
    private const val NS_END = 0x0101
    private const val TAG_START = 0x0102
    private const val TAG_END = 0x0103
    private const val TEXT = 0x0104

    fun isBinaryXml(b: ByteArray) = b.size > 8 && b[0].toInt() == 0x03 && b[1].toInt() == 0x00 && b[2].toInt() == 0x08 && b[3].toInt() == 0x00

    fun decode(bytes: ByteArray): String {
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        if ((bb.getShort(0).toInt() and 0xFFFF) != RES_XML) throw IOException("不是二进制 XML")
        var strings: List<String> = emptyList()
        var resIds = IntArray(0)
        val sb = StringBuilder("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n")
        val nsPending = ArrayList<Pair<String, String>>()
        val nsMap = HashMap<String, String>()
        var depth = 0
        var p = bb.getShort(2).toInt() and 0xFFFF
        fun str(i: Int) = if (i < 0 || i >= strings.size) "" else strings[i]
        while (p + 8 <= bytes.size) {
            val type = bb.getShort(p).toInt() and 0xFFFF
            val hdr = bb.getShort(p + 2).toInt() and 0xFFFF
            val size = bb.getInt(p + 4)
            if (size <= 0) break
            when (type) {
                STRING_POOL -> strings = pool(bb, p)
                RES_MAP -> resIds = IntArray((size - hdr) / 4) { bb.getInt(p + hdr + it * 4) }
                NS_START -> {
                    val pre = str(bb.getInt(p + 16)); val uri = str(bb.getInt(p + 20))
                    nsPending += pre to uri; nsMap[uri] = pre
                }
                NS_END -> {}
                TAG_START -> {
                    val ns = bb.getInt(p + 16); val name = str(bb.getInt(p + 20))
                    val attrStart = bb.getShort(p + 24).toInt() and 0xFFFF
                    val attrSize = bb.getShort(p + 26).toInt() and 0xFFFF
                    val count = bb.getShort(p + 28).toInt() and 0xFFFF
                    sb.append("    ".repeat(depth)).append('<').append(qn(ns, name, ::str, nsMap))
                    for ((pre, uri) in nsPending) sb.append("\n").append("    ".repeat(depth + 2)).append("xmlns:$pre=\"${esc(uri)}\"")
                    nsPending.clear()
                    val base = p + 16 + attrStart
                    for (i in 0 until count) {
                        val a = base + i * attrSize
                        val ans = bb.getInt(a); val anIdx = bb.getInt(a + 4); val raw = bb.getInt(a + 8)
                        val dtype = bb.get(a + 15).toInt() and 0xFF; val data = bb.getInt(a + 16)
                        var an = str(anIdx)
                        if (an.isEmpty() && anIdx in resIds.indices) an = "attr_0x%08x".format(resIds[anIdx])
                        val v = if (raw >= 0) str(raw) else value(dtype, data, ::str)
                        sb.append("\n").append("    ".repeat(depth + 2)).append(qn(ans, an, ::str, nsMap)).append("=\"").append(esc(v)).append('"')
                    }
                    sb.append(">\n"); depth++
                }
                TAG_END -> {
                    depth = (depth - 1).coerceAtLeast(0)
                    sb.append("    ".repeat(depth)).append("</").append(qn(bb.getInt(p + 16), str(bb.getInt(p + 20)), ::str, nsMap)).append(">\n")
                }
                TEXT -> sb.append("    ".repeat(depth)).append(esc(str(bb.getInt(p + 16)))).append('\n')
            }
            p += size
        }
        return sb.toString()
    }

    private fun qn(ns: Int, name: String, str: (Int) -> String, nsMap: Map<String, String>): String {
        if (ns < 0) return name
        val pre = nsMap[str(ns)] ?: return name
        return "$pre:$name"
    }

    private fun value(t: Int, d: Int, str: (Int) -> String): String = when (t) {
        0x01 -> "@0x%08x".format(d)
        0x02 -> "?0x%08x".format(d)
        0x03 -> str(d)
        0x04 -> java.lang.Float.intBitsToFloat(d).toString()
        0x05 -> dim(d, listOf("px", "dp", "sp", "pt", "in", "mm"))
        0x06 -> dim(d, listOf("%", "%p"))
        0x10 -> d.toString()
        0x11 -> "0x%08x".format(d)
        0x12 -> if (d != 0) "true" else "false"
        in 0x1c..0x1f -> "#%08x".format(d)
        0x00 -> ""
        else -> "0x%08x".format(d)
    }

    private fun dim(d: Int, units: List<String>): String {
        val radix = floatArrayOf(1f / (1 shl 8), 1f / (1 shl 15), 1f / (1 shl 23), 1f / (1L shl 31).toFloat())
        val v = (d shr 8) * radix[(d shr 4) and 3]
        return "%s%s".format(if (v == v.toInt().toFloat()) v.toInt().toString() else v.toString(), units.getOrElse(d and 0xF) { "" })
    }

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace("\"", "&quot;")

    private fun pool(bb: ByteBuffer, p: Int): List<String> {
        val count = bb.getInt(p + 8)
        val flags = bb.getInt(p + 16)
        val strStart = bb.getInt(p + 20)
        val utf8 = flags and (1 shl 8) != 0
        val hdr = bb.getShort(p + 2).toInt() and 0xFFFF
        return List(count) { i ->
            val off = p + strStart + bb.getInt(p + hdr + i * 4)
            try {
                if (utf8) {
                    var o = off
                    val l1 = bb.get(o).toInt() and 0xFF; o += if (l1 and 0x80 != 0) 2 else 1
                    var n = bb.get(o).toInt() and 0xFF
                    if (n and 0x80 != 0) { n = ((n and 0x7F) shl 8) or (bb.get(o + 1).toInt() and 0xFF); o += 2 } else o += 1
                    String(bb.array(), o, n, Charsets.UTF_8)
                } else {
                    var o = off
                    var n = bb.getShort(o).toInt() and 0xFFFF
                    if (n and 0x8000 != 0) { n = ((n and 0x7FFF) shl 16) or (bb.getShort(o + 2).toInt() and 0xFFFF); o += 4 } else o += 2
                    String(bb.array(), o, n * 2, Charsets.UTF_16LE)
                }
            } catch (_: Exception) { "" }
        }
    }
}
