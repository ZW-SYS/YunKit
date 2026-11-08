package io.github.zwsys.yunkit.fs

import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.FilterOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.util.Calendar
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream

/**
 * A small, self-contained ZIP reader/rewriter written for YunKit.
 *
 * Unlike java.util.zip it copies untouched entries byte-for-byte (no recompression), which is what
 * APK editing needs: STORED resources.arsc / .so files stay STORED, and every entry can be re-aligned
 * (zipalign) while being copied. ZIP64 archives are not supported.
 */
class ZipRec(
    val name: String,
    val rawName: ByteArray,
    val verMade: Int,
    val verNeed: Int,
    val flags: Int,
    val method: Int,
    val time: Int,
    val date: Int,
    val crc: Long,
    val csize: Long,
    val usize: Long,
    val intAttr: Int,
    val extAttr: Long,
    val localOffset: Long,
    val cdExtra: ByteArray,
    val comment: ByteArray,
) {
    val isDir get() = name.endsWith("/")
    val mtime: Long get() = dosToMillis(date, time)
}

class ZipIndex private constructor(val file: File, val entries: List<ZipRec>, val comment: ByteArray) {
    val byName: Map<String, ZipRec> by lazy { entries.associateBy { it.name } }

    fun dataOffset(raf: RandomAccessFile, e: ZipRec): Long {
        raf.seek(e.localOffset)
        val h = ByteArray(30); raf.readFully(h)
        if (le32(h, 0) != 0x04034b50L) throw IOException("本地文件头损坏：${e.name}")
        return e.localOffset + 30 + le16(h, 26) + le16(h, 28)
    }

    /** Streams the uncompressed bytes of [e]. Caller closes the stream. */
    fun open(e: ZipRec): InputStream {
        val raf = RandomAccessFile(file, "r")
        val off = dataOffset(raf, e)
        val raw = RafSlice(raf, off, e.csize)
        return when (e.method) {
            0 -> raw
            8 -> object : InflaterInputStream(raw, Inflater(true), 65536) {
                override fun close() { super.close(); inf.end() }
            }
            else -> { raw.close(); throw IOException("不支持的压缩方式 ${e.method}：${e.name}") }
        }
    }

    fun readBytes(name: String): ByteArray {
        val e = byName[name] ?: throw IOException("压缩包中没有 $name")
        return open(e).use { it.readBytes() }
    }

    fun extract(e: ZipRec, to: File) {
        to.parentFile?.mkdirs()
        open(e).use { inp -> FileOutputStream(to).use { inp.copyTo(it, 65536) } }
        if (e.mtime > 0) to.setLastModified(e.mtime)
    }

    companion object {
        fun read(file: File): ZipIndex = RandomAccessFile(file, "r").use { raf ->
            val len = raf.length()
            val tailLen = minOf(len, 65557L).toInt()
            val tail = ByteArray(tailLen)
            raf.seek(len - tailLen); raf.readFully(tail)
            var eocd = -1
            for (i in tailLen - 22 downTo 0) if (le32(tail, i) == 0x06054b50L) { eocd = i; break }
            if (eocd < 0) throw IOException("不是有效的 ZIP 文件（找不到目录结尾）")
            val count = le16(tail, eocd + 10)
            val cdSize = le32(tail, eocd + 12)
            val cdOff = le32(tail, eocd + 16)
            val cLen = le16(tail, eocd + 20)
            val comment = tail.copyOfRange(eocd + 22, minOf(tailLen, eocd + 22 + cLen))
            if (cdOff == 0xFFFFFFFFL || count == 0xFFFF) throw IOException("暂不支持 ZIP64 压缩包")
            val cd = ByteArray(cdSize.toInt())
            raf.seek(cdOff); raf.readFully(cd)
            val list = ArrayList<ZipRec>(count)
            var p = 0
            while (p + 46 <= cd.size && le32(cd, p) == 0x02014b50L) {
                val n = le16(cd, p + 28); val x = le16(cd, p + 30); val c = le16(cd, p + 32)
                val flags = le16(cd, p + 8)
                val raw = cd.copyOfRange(p + 46, p + 46 + n)
                list += ZipRec(
                    name = decodeName(raw, flags), rawName = raw,
                    verMade = le16(cd, p + 4), verNeed = le16(cd, p + 6), flags = flags, method = le16(cd, p + 10),
                    time = le16(cd, p + 12), date = le16(cd, p + 14), crc = le32(cd, p + 16),
                    csize = le32(cd, p + 20), usize = le32(cd, p + 24), intAttr = le16(cd, p + 36), extAttr = le32(cd, p + 38),
                    localOffset = le32(cd, p + 42),
                    cdExtra = cd.copyOfRange(p + 46 + n, p + 46 + n + x),
                    comment = cd.copyOfRange(p + 46 + n + x, p + 46 + n + x + c),
                )
                p += 46 + n + x + c
            }
            ZipIndex(file, list, comment)
        }

        private fun decodeName(raw: ByteArray, flags: Int): String {
            val utf = String(raw, Charsets.UTF_8)
            if (flags and 0x800 != 0 || !utf.contains('\uFFFD')) return utf
            return try { String(raw, charset("GBK")) } catch (_: Exception) { utf }
        }
    }
}

/** A new entry to put into an archive. [src] null + name ending in "/" = directory; null otherwise = empty file. */
class ZipAdd(val name: String, val src: File?, val store: Boolean? = null)

object ZipWriter {
    /**
     * Rebuilds [src] into [dst]: entries for which [remove] is true are dropped, names pass through
     * [rename], [adds] are appended (replacing same-named entries). With [align] > 0 every STORED entry's
     * data is aligned to [align] bytes (4096 for lib/ .so files when [pageAlignSo]) — this is zipalign.
     * The APK Signing Block is not carried over, so a rewritten APK must be signed again.
     */
    fun rewrite(
        src: File, dst: File,
        remove: (String) -> Boolean = { false },
        rename: (String) -> String = { it },
        adds: List<ZipAdd> = emptyList(),
        align: Int = 4,
        pageAlignSo: Boolean = true,
        onEntry: (String) -> Unit = {},
    ) {
        val idx = if (src.exists() && src.length() > 0) ZipIndex.read(src) else null
        val addNames = adds.map { it.name }.toSet()
        val tmp = File(dst.parentFile, ".${dst.name}.yk-tmp")
        val central = java.io.ByteArrayOutputStream()
        var count = 0
        val raf = if (idx != null) RandomAccessFile(src, "r") else null
        try {
            CountingStream(BufferedOutputStream(FileOutputStream(tmp), 1 shl 17)).use { out ->
                if (idx != null && raf != null) for (e in idx.entries) {
                    if (remove(e.name)) continue
                    val newName = rename(e.name)
                    if (newName in addNames) continue
                    onEntry(newName)
                    val nameBytes = if (newName == e.name) e.rawName else newName.toByteArray(Charsets.UTF_8)
                    val flags = (e.flags and 0x8.inv()).let { if (newName != e.name) it or 0x800 else it }
                    raf.seek(e.localOffset)
                    val h = ByteArray(30); raf.readFully(h)
                    if (le32(h, 0) != 0x04034b50L) throw IOException("本地文件头损坏：${e.name}")
                    val ln = le16(h, 26); val lx = le16(h, 28)
                    val lextraRaw = ByteArray(lx); raf.seek(e.localOffset + 30 + ln); raf.readFully(lextraRaw)
                    val dataStart = e.localOffset + 30 + ln + lx
                    val extra = padExtra(cleanExtra(lextraRaw), out.count + 30 + nameBytes.size, e.method, newName, align, pageAlignSo)
                    val offset = out.count
                    writeLocal(out, e.verNeed, flags, e.method, e.time, e.date, e.crc, e.csize, e.usize, nameBytes, extra)
                    copyRaw(raf, dataStart, e.csize, out)
                    writeCentral(central, e.verMade, e.verNeed, flags, e.method, e.time, e.date, e.crc, e.csize, e.usize,
                        nameBytes, e.cdExtra, e.comment, e.intAttr, e.extAttr, offset)
                    count++
                }
                for (a in adds) {
                    onEntry(a.name)
                    val nameBytes = a.name.toByteArray(Charsets.UTF_8)
                    val (dt, tm) = millisToDos(a.src?.lastModified() ?: System.currentTimeMillis())
                    val isDirEntry = a.name.endsWith("/")
                    val store = isDirEntry || a.src == null || (a.store ?: shouldStore(a.name))
                    var crc = 0L; var usize = 0L
                    var payload: File? = null
                    if (!isDirEntry && a.src != null) {
                        val c = CRC32()
                        FileInputStream(a.src).use { inp ->
                            val buf = ByteArray(65536)
                            while (true) { val r = inp.read(buf); if (r < 0) break; c.update(buf, 0, r); usize += r }
                        }
                        crc = c.value
                        payload = if (store) a.src else File(dst.parentFile, ".yk-deflate.tmp").also { t ->
                            val d = Deflater(Deflater.DEFAULT_COMPRESSION, true)
                            FileInputStream(a.src).use { inp -> DeflaterOutputStream(FileOutputStream(t), d, 65536).use { inp.copyTo(it, 65536) } }
                            d.end()
                        }
                    }
                    val method = if (store) 0 else 8
                    val csize = payload?.length() ?: 0L
                    val extra = padExtra(ByteArray(0), out.count + 30 + nameBytes.size, method, a.name, align, pageAlignSo)
                    val offset = out.count
                    writeLocal(out, 20, 0x800, method, tm, dt, crc, csize, usize, nameBytes, extra)
                    if (payload != null) FileInputStream(payload).use { it.copyTo(out, 65536) }
                    if (payload != null && payload != a.src) payload.delete()
                    writeCentral(central, 20 or (3 shl 8), 20, 0x800, method, tm, dt, crc, csize, usize, nameBytes,
                        ByteArray(0), ByteArray(0), 0, if (isDirEntry) (0x41ED.toLong() shl 16) or 0x10 else (0x81A4.toLong() shl 16), offset)
                    count++
                }
                if (count > 0xFFFF) throw IOException("条目过多（ZIP64 暂不支持）")
                val cdOffset = out.count
                central.writeTo(out)
                val cdSize = out.count - cdOffset
                if (out.count > 0xFFFFFFFFL) throw IOException("文件过大（ZIP64 暂不支持）")
                val eocd = ByteArray(22)
                put32(eocd, 0, 0x06054b50L); put16(eocd, 8, count); put16(eocd, 10, count)
                put32(eocd, 12, cdSize); put32(eocd, 16, cdOffset)
                val comment = idx?.comment ?: ByteArray(0)
                put16(eocd, 20, comment.size)
                out.write(eocd); out.write(comment)
            }
        } catch (t: Throwable) {
            tmp.delete(); throw t
        } finally { raf?.close() }
        if (dst.exists() && !dst.delete()) { tmp.delete(); throw IOException("无法覆盖 ${dst.path}") }
        if (!tmp.renameTo(dst)) { tmp.copyTo(dst, true); tmp.delete() }
    }

    /** zipalign: same entries, data of STORED entries aligned. */
    fun align(src: File, dst: File, pageAlignSo: Boolean = true) {
        if (src.canonicalPath == dst.canonicalPath) {
            val t = File(src.parentFile, ".${src.name}.align-src")
            src.copyTo(t, true)
            try { rewrite(t, dst, align = 4, pageAlignSo = pageAlignSo) } finally { t.delete() }
        } else rewrite(src, dst, align = 4, pageAlignSo = pageAlignSo)
    }

    /** Returns names of STORED entries whose data is not aligned (empty list = aligned, zipalign -c). */
    fun checkAlign(file: File, pageAlignSo: Boolean = true): List<String> {
        val idx = ZipIndex.read(file)
        val bad = ArrayList<String>()
        RandomAccessFile(file, "r").use { raf ->
            for (e in idx.entries) {
                if (e.method != 0 || e.csize == 0L) continue
                val a = alignmentFor(e.name, 4, pageAlignSo)
                if (idx.dataOffset(raf, e) % a != 0L) bad += e.name
            }
        }
        return bad
    }

    fun shouldStore(name: String): Boolean {
        val n = name.lowercase()
        return n == "resources.arsc" || n.endsWith(".so") ||
            listOf(".png", ".jpg", ".jpeg", ".webp", ".gif", ".mp3", ".mp4", ".ogg", ".zip", ".jar", ".apk").any { n.endsWith(it) }
    }

    private fun alignmentFor(name: String, align: Int, pageAlignSo: Boolean) =
        if (pageAlignSo && name.endsWith(".so") && name.startsWith("lib/")) 4096 else align

    /** Keep well-formed extra records except old alignment padding (0xD935); drop malformed tails. */
    private fun cleanExtra(x: ByteArray): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        var p = 0
        while (p + 4 <= x.size) {
            val id = le16(x, p); val sz = le16(x, p + 2)
            if (p + 4 + sz > x.size) break
            if (id != 0xD935 && id != 0) out.write(x, p, 4 + sz)
            p += 4 + sz
        }
        return out.toByteArray()
    }

    private fun padExtra(extra: ByteArray, dataPosWithoutExtra: Long, method: Int, name: String, align: Int, pageAlignSo: Boolean): ByteArray {
        if (align <= 0 || method != 0) return extra
        val a = alignmentFor(name, align, pageAlignSo)
        val pos = dataPosWithoutExtra + extra.size
        var pad = ((a - pos % a) % a).toInt()
        if (pad == 0) return extra
        while (pad < 6) pad += a
        val rec = ByteArray(pad)
        put16(rec, 0, 0xD935); put16(rec, 2, pad - 4); put16(rec, 4, a)
        return extra + rec
    }

    private fun writeLocal(out: OutputStream, verNeed: Int, flags: Int, method: Int, time: Int, date: Int, crc: Long, csize: Long, usize: Long, name: ByteArray, extra: ByteArray) {
        val h = ByteArray(30)
        put32(h, 0, 0x04034b50L); put16(h, 4, verNeed); put16(h, 6, flags); put16(h, 8, method)
        put16(h, 10, time); put16(h, 12, date); put32(h, 14, crc); put32(h, 18, csize); put32(h, 22, usize)
        put16(h, 26, name.size); put16(h, 28, extra.size)
        out.write(h); out.write(name); out.write(extra)
    }

    private fun writeCentral(out: OutputStream, verMade: Int, verNeed: Int, flags: Int, method: Int, time: Int, date: Int, crc: Long, csize: Long, usize: Long,
                             name: ByteArray, extra: ByteArray, comment: ByteArray, intAttr: Int, extAttr: Long, offset: Long) {
        val h = ByteArray(46)
        put32(h, 0, 0x02014b50L); put16(h, 4, verMade); put16(h, 6, verNeed); put16(h, 8, flags); put16(h, 10, method)
        put16(h, 12, time); put16(h, 14, date); put32(h, 16, crc); put32(h, 20, csize); put32(h, 24, usize)
        put16(h, 28, name.size); put16(h, 30, extra.size); put16(h, 32, comment.size)
        put16(h, 36, intAttr); put32(h, 38, extAttr); put32(h, 42, offset)
        out.write(h); out.write(name); out.write(extra); out.write(comment)
    }

    private fun copyRaw(raf: RandomAccessFile, from: Long, len: Long, out: OutputStream) {
        raf.seek(from)
        val buf = ByteArray(1 shl 16)
        var left = len
        while (left > 0) {
            val r = raf.read(buf, 0, minOf(left, buf.size.toLong()).toInt())
            if (r < 0) throw IOException("压缩包被截断")
            out.write(buf, 0, r); left -= r
        }
    }
}

private class CountingStream(out: OutputStream) : FilterOutputStream(out) {
    var count = 0L
    override fun write(b: Int) { out.write(b); count++ }
    override fun write(b: ByteArray, off: Int, len: Int) { out.write(b, off, len); count += len }
}

private class RafSlice(private val raf: RandomAccessFile, start: Long, private val len: Long) : InputStream() {
    private var pos = 0L
    init { raf.seek(start) }
    override fun read(): Int { if (pos >= len) return -1; pos++; return raf.read() }
    override fun read(b: ByteArray, off: Int, n: Int): Int {
        if (pos >= len) return -1
        val r = raf.read(b, off, minOf(n.toLong(), len - pos).toInt())
        if (r > 0) pos += r
        return r
    }
    override fun available(): Int = minOf(Int.MAX_VALUE.toLong(), len - pos).toInt()
    override fun close() = raf.close()
}

internal fun le16(b: ByteArray, o: Int) = (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8)
internal fun le32(b: ByteArray, o: Int) = (le16(b, o).toLong()) or (le16(b, o + 2).toLong() shl 16)
internal fun put16(b: ByteArray, o: Int, v: Int) { b[o] = v.toByte(); b[o + 1] = (v shr 8).toByte() }
internal fun put32(b: ByteArray, o: Int, v: Long) { put16(b, o, (v and 0xFFFF).toInt()); put16(b, o + 2, ((v shr 16) and 0xFFFF).toInt()) }

fun dosToMillis(date: Int, time: Int): Long {
    if (date == 0) return 0
    val c = Calendar.getInstance()
    c.set(((date shr 9) and 0x7F) + 1980, ((date shr 5) and 0xF) - 1, date and 0x1F, (time shr 11) and 0x1F, (time shr 5) and 0x3F, (time and 0x1F) * 2)
    c.set(Calendar.MILLISECOND, 0)
    return c.timeInMillis
}

fun millisToDos(ms: Long): Pair<Int, Int> {
    val c = Calendar.getInstance().apply { timeInMillis = ms }
    val y = c.get(Calendar.YEAR).coerceIn(1980, 2107)
    val date = ((y - 1980) shl 9) or ((c.get(Calendar.MONTH) + 1) shl 5) or c.get(Calendar.DAY_OF_MONTH)
    val time = (c.get(Calendar.HOUR_OF_DAY) shl 11) or (c.get(Calendar.MINUTE) shl 5) or (c.get(Calendar.SECOND) / 2)
    return date to time
}
