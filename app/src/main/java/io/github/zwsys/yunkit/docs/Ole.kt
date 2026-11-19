package io.github.zwsys.yunkit.docs

import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Minimal reader for the OLE2 / Compound File Binary format (old .doc / .ppt / .xls / .wps).
 * Read-only, whole file in memory; enough to pull out named streams.
 */
class Ole(private val data: ByteArray) {
    class Entry(val name: String, val type: Int, val start: Int, val size: Long, val left: Int, val right: Int, val child: Int)

    private val bb = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
    private val secSize: Int
    private val miniSecSize: Int
    private val miniCutoff: Int
    private val fat: IntArray
    private val miniFat: IntArray
    val entries: List<Entry>
    private val miniStream: ByteArray

    init {
        if (data.size < 512 || bb.getLong(0) != MAGIC) throw IOException("不是 OLE2 复合文档（可能是新格式或已损坏）")
        secSize = 1 shl (bb.getShort(0x1E).toInt() and 0xFFFF)
        miniSecSize = 1 shl (bb.getShort(0x20).toInt() and 0xFFFF)
        val nFat = bb.getInt(0x2C)
        val dirStart = bb.getInt(0x30)
        miniCutoff = bb.getInt(0x38)
        val miniFatStart = bb.getInt(0x3C)
        var difatStart = bb.getInt(0x44)
        val nDifat = bb.getInt(0x48)

        val fatSecs = ArrayList<Int>()
        for (i in 0 until 109) { val s = bb.getInt(0x4C + i * 4); if (s >= 0) fatSecs += s }
        var guard = 0
        repeat(nDifat) {
            if (difatStart < 0 || guard++ > 10000) return@repeat
            val off = secOff(difatStart)
            val per = secSize / 4 - 1
            for (i in 0 until per) { val s = bb.getInt(off + i * 4); if (s >= 0) fatSecs += s }
            difatStart = bb.getInt(off + per * 4)
        }
        val per = secSize / 4
        fat = IntArray(fatSecs.size.coerceAtMost(nFat.coerceAtLeast(fatSecs.size)) * per)
        var k = 0
        for (s in fatSecs) { val off = secOff(s); if (off + secSize > data.size) break; for (i in 0 until per) fat[k++] = bb.getInt(off + i * 4) }

        val dir = chain(dirStart)
        val es = ArrayList<Entry>()
        var o = 0
        while (o + 128 <= dir.size) {
            val d = ByteBuffer.wrap(dir, o, 128).order(ByteOrder.LITTLE_ENDIAN)
            val nameLen = (d.getShort(o + 0x40).toInt() and 0xFFFF).coerceIn(0, 64)
            val name = String(dir, o, (nameLen - 2).coerceAtLeast(0), Charsets.UTF_16LE)
            es += Entry(name, dir[o + 0x42].toInt(), d.getInt(o + 0x74), d.getInt(o + 0x78).toLong() and 0xFFFFFFFFL,
                d.getInt(o + 0x44), d.getInt(o + 0x48), d.getInt(o + 0x4C))
            o += 128
        }
        entries = es
        miniFat = if (miniFatStart >= 0) chain(miniFatStart).let { b -> IntArray(b.size / 4) { ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).getInt(it * 4) } } else IntArray(0)
        val root = es.firstOrNull()
        miniStream = if (root != null && root.start >= 0) chain(root.start) else ByteArray(0)
    }

    private fun secOff(s: Int) = (s + 1) * secSize

    private fun chain(start: Int, limit: Long = Long.MAX_VALUE): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        var s = start; var n = 0
        while (s >= 0 && s < fat.size && n++ < 2_000_000 && out.size() < limit) {
            val off = secOff(s)
            if (off >= data.size) break
            out.write(data, off, minOf(secSize, data.size - off))
            s = fat[s]
        }
        return out.toByteArray()
    }

    private fun miniChain(start: Int, size: Long): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        var s = start; var n = 0
        while (s >= 0 && n++ < 2_000_000 && out.size() < size) {
            val off = s * miniSecSize
            if (off >= miniStream.size) break
            out.write(miniStream, off, minOf(miniSecSize, miniStream.size - off))
            s = if (s < miniFat.size) miniFat[s] else -2
        }
        return out.toByteArray()
    }

    fun has(name: String) = entries.any { it.type == 2 && it.name.equals(name, true) }

    fun stream(name: String): ByteArray? {
        val e = entries.firstOrNull { it.type == 2 && it.name.equals(name, true) } ?: return null
        val raw = if (e.size < miniCutoff) miniChain(e.start, e.size) else chain(e.start, e.size)
        return if (raw.size > e.size) raw.copyOf(e.size.toInt()) else raw
    }

    companion object {
        private const val MAGIC = -0x1ee54e5e1fee3030L // D0 CF 11 E0 A1 B1 1A E1 little-endian
        fun isOle(head: ByteArray) = head.size >= 8 && ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN).getLong(0) == MAGIC
    }
}
