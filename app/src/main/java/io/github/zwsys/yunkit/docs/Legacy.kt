package io.github.zwsys.yunkit.docs

import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Old binary Office formats: text only (formatting of .doc / .ppt is not reproduced). */
object Legacy {
    private fun le(b: ByteArray) = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)

    // ---- Word 97-2003 (.doc / .dot / .wps) -------------------------------------------------------

    fun doc(f: File): DocModel {
        val ole = Ole(f.readBytes())
        val wd = ole.stream("WordDocument") ?: throw IOException("文档中没有 WordDocument 流（不是 Word 97-2003 格式）")
        val w = le(wd)
        if ((w.getShort(0).toInt() and 0xFFFF) != 0xA5EC) throw IOException("不支持的 Word 版本（只支持 Word 97 及以后）")
        val flags = w.getShort(0x0A).toInt()
        if (flags and 0x0100 != 0) throw IOException("文档已加密，无法打开")
        val table = ole.stream(if (flags and 0x0200 != 0) "1Table" else "0Table") ?: throw IOException("缺少表格流")
        val text = pieceText(wd, table) ?: simpleText(wd)
        return DocModel(textToBlocks(text), info = "Word 97-2003 文档", note = "旧版 .doc 只显示文字和表格内容，不显示图片和排版")
    }

    /** Text via the piece table (CLX) — the reliable way for anything saved by Word / WPS. */
    private fun pieceText(wd: ByteArray, table: ByteArray): String? {
        val w = le(wd)
        // FibRgFcLcb97 starts after: base(32) + csw(2) + fibRgW(28) + cslw(2) + fibRgLw(88) + cbRgFcLcb(2) = 154
        val csw = w.getShort(32).toInt() and 0xFFFF
        val rgLwOff = 34 + csw * 2
        val cslw = w.getShort(rgLwOff).toInt() and 0xFFFF
        val fcLcbOff = rgLwOff + 2 + cslw * 4 + 2
        val ccpText = w.getInt(rgLwOff + 2 + 3 * 4)
        // fcClx / lcbClx is pair #33 (0-based) in FibRgFcLcb97.
        val fcClx = w.getInt(fcLcbOff + 33 * 8)
        val lcbClx = w.getInt(fcLcbOff + 33 * 8 + 4)
        if (fcClx <= 0 || lcbClx <= 0 || fcClx + lcbClx > table.size) return null
        val t = le(table)
        var i = fcClx
        val end = fcClx + lcbClx
        while (i < end && table[i].toInt() == 1) { val cb = t.getShort(i + 1).toInt() and 0xFFFF; i += 3 + cb }
        if (i >= end || table[i].toInt() != 2) return null
        val lcb = t.getInt(i + 1)
        val plc = i + 5
        val n = (lcb - 4) / 12
        if (n <= 0) return null
        val sb = StringBuilder()
        for (k in 0 until n) {
            val cpStart = t.getInt(plc + k * 4)
            val cpEnd = t.getInt(plc + (k + 1) * 4)
            if (cpStart >= ccpText && ccpText > 0) break
            val len = (minOf(cpEnd, if (ccpText > 0) ccpText else cpEnd) - cpStart).coerceAtLeast(0)
            val pcd = plc + (n + 1) * 4 + k * 8
            val fcRaw = t.getInt(pcd + 2)
            val compressed = fcRaw and 0x40000000 != 0
            val fc = fcRaw and 0x3FFFFFFF
            if (compressed) {
                val off = fc / 2
                for (j in 0 until len) { val idx = off + j; if (idx >= wd.size) break; sb.append(cp1252(wd[idx].toInt() and 0xFF)) }
            } else {
                val e = minOf(fc + len * 2, wd.size)
                if (fc < e) sb.append(String(wd, fc, e - fc, Charsets.UTF_16LE))
            }
        }
        return sb.toString()
    }

    private fun simpleText(wd: ByteArray): String {
        val w = le(wd)
        val fcMin = w.getInt(0x18); val fcMac = w.getInt(0x1C)
        if (fcMin in 0 until fcMac && fcMac <= wd.size) return String(wd, fcMin, fcMac - fcMin, Charsets.UTF_16LE)
        throw IOException("无法定位正文")
    }

    private fun cp1252(b: Int): Char = if (b in 0x80..0x9F) String(byteArrayOf(b.toByte()), charset("windows-1252"))[0] else b.toChar()

    /** Word's control characters → paragraphs + tables (cell mark 0x07, field codes 0x13..0x15). */
    private fun textToBlocks(raw: String): List<Block> {
        val sb = StringBuilder()
        var fieldDepth = 0; val showResult = ArrayList<Boolean>()
        for (ch in raw) {
            when (ch.code) {
                0x13 -> { fieldDepth++; showResult += false }
                0x14 -> if (showResult.isNotEmpty()) showResult[showResult.lastIndex] = true
                0x15 -> { if (fieldDepth > 0) { fieldDepth--; showResult.removeAt(showResult.lastIndex) } }
                else -> if (fieldDepth == 0 || showResult.lastOrNull() == true) sb.append(ch)
            }
        }
        val blocks = ArrayList<Block>()
        var rows = ArrayList<List<List<Block>>>()
        var cells = ArrayList<List<Block>>()
        val pending = ArrayList<String>()
        val cur = StringBuilder()
        var prevMark = false
        fun p(t: String) = Block.Para(listOf(Run(clean(t))))
        fun inTable() = rows.isNotEmpty() || cells.isNotEmpty()
        fun closeTable() {
            if (cells.isNotEmpty()) { rows += cells; cells = ArrayList() }
            if (rows.isNotEmpty()) { blocks += Block.Table(rows); rows = ArrayList() }
        }
        for (ch in sb) {
            when (ch) {
                '\u0007' -> {
                    if (cur.isEmpty() && pending.isEmpty() && prevMark && cells.isNotEmpty()) { rows += cells; cells = ArrayList(); prevMark = true; continue }
                    if (inTable() && cells.isEmpty() && pending.size > 3) {
                        // Too much text between rows: the previous table ended, a new one starts here.
                        closeTable(); pending.dropLast(1).forEach { blocks += p(it) }
                        val last = pending.last(); pending.clear(); pending += last
                    }
                    val cell = (pending + cur.toString()).map { p(it) }
                    pending.clear(); cur.setLength(0)
                    cells += cell; prevMark = true
                }
                '\r', '\u000B' -> {
                    prevMark = false
                    if (inTable()) pending += cur.toString() else blocks += p(cur.toString())
                    cur.setLength(0)
                }
                '\u000C' -> { prevMark = false; if (!inTable()) { if (cur.isNotEmpty()) { blocks += p(cur.toString()); cur.setLength(0) }; blocks += Block.PageBreak } }
                else -> { cur.append(ch); prevMark = false }
            }
        }
        closeTable()
        pending.forEach { blocks += p(it) }
        if (cur.isNotEmpty()) blocks += p(cur.toString())
        return blocks
    }

    private fun clean(s: String) = s.replace(Regex("[\\x00-\\x08\\x0E-\\x1F]"), "").replace('\u0001', ' ')

    // ---- PowerPoint 97-2003 (.ppt / .pps / .dps) ---------------------------------------------------

    fun ppt(f: File): List<List<String>> {
        val ole = Ole(f.readBytes())
        val doc = ole.stream("PowerPoint Document") ?: throw IOException("不是 PowerPoint 97-2003 演示文稿")
        val b = le(doc)
        val slides = ArrayList<MutableList<String>>()
        var inSlideList = false
        fun walk(start: Int, end: Int, depth: Int) {
            var o = start
            while (o + 8 <= end) {
                val verInst = b.getShort(o).toInt() and 0xFFFF
                val type = b.getShort(o + 2).toInt() and 0xFFFF
                val len = b.getInt(o + 4)
                if (len < 0 || o + 8 + len > end) return
                val ver = verInst and 0xF
                val inst = verInst ushr 4
                when {
                    type == 0x0FF0 -> { // SlideListWithText
                        val prev = inSlideList
                        inSlideList = inst == 0
                        walk(o + 8, o + 8 + len, depth + 1)
                        inSlideList = prev
                    }
                    type == 0x03F3 && inSlideList -> { slides.add(ArrayList()) } // SlidePersistAtom
                    (type == 0x0FA0 || type == 0x0FA8 || type == 0x0FBA) && inSlideList && slides.isNotEmpty() -> {
                        val s = if (type == 0x0FA8) String(doc, o + 8, len, Charsets.ISO_8859_1) else String(doc, o + 8, len, Charsets.UTF_16LE)
                        val t = s.replace('\u000B', '\n').replace('\r', '\n').trim()
                        if (t.isNotEmpty() && t != "*") slides.last() += t
                    }
                    ver == 0xF && depth < 12 -> walk(o + 8, o + 8 + len, depth + 1)
                }
                o += 8 + len
            }
        }
        // Incrementally saved files hold several DocumentContainers (0x03E8); the last one is current.
        var lastDoc = -1; run { var o = 0; while (o + 8 <= doc.size) { val t = b.getShort(o + 2).toInt() and 0xFFFF; val l = b.getInt(o + 4); if (l < 0 || o + 8 + l > doc.size) break; if (t == 0x03E8) lastDoc = o; o += 8 + l } }
        if (lastDoc >= 0) walk(lastDoc, lastDoc + 8 + b.getInt(lastDoc + 4), 0) else walk(0, doc.size, 0)
        if (slides.none { it.isNotEmpty() }) {
            // Newer writers keep text only inside the slide drawings: collect per Slide container (0x03EE).
            slides.clear()
            fun walk2(start: Int, end: Int, cur: MutableList<String>?, depth: Int) {
                var o = start
                while (o + 8 <= end) {
                    val verInst = b.getShort(o).toInt() and 0xFFFF
                    val type = b.getShort(o + 2).toInt() and 0xFFFF
                    val len = b.getInt(o + 4)
                    if (len < 0 || o + 8 + len > end) return
                    when {
                        type == 0x03EE -> { val l = ArrayList<String>(); slides += l; walk2(o + 8, o + 8 + len, l, depth + 1) }
                        type == 0x03F8 || type == 0x03F0 || type == 0x0FC9 -> {} // masters, notes, handout
                        (type == 0x0FA0 || type == 0x0FA8) && cur != null -> {
                            val s = if (type == 0x0FA8) String(doc, o + 8, len, Charsets.ISO_8859_1) else String(doc, o + 8, len, Charsets.UTF_16LE)
                            val t = s.replace('\u000B', '\n').replace('\r', '\n').trim(); if (t.isNotEmpty() && t != "*") cur += t
                        }
                        (verInst and 0xF) == 0xF && depth < 14 -> walk2(o + 8, o + 8 + len, cur, depth + 1)
                    }
                    o += 8 + len
                }
            }
            walk2(0, doc.size, null, 0)
        }
        return slides
    }

    // ---- RTF -----------------------------------------------------------------------------------

    fun rtf(f: File): DocModel {
        val s = String(f.readBytes(), Charsets.ISO_8859_1)
        if (!s.startsWith("{\\rtf")) throw IOException("不是 RTF 文档")
        val out = StringBuilder()
        var i = 0; var depth = 0
        val skipDepth = ArrayList<Int>()
        var charset = charset("GBK")
        val pending = java.io.ByteArrayOutputStream()
        fun flushBytes() { if (pending.size() > 0) { out.append(String(pending.toByteArray(), charset)); pending.reset() } }
        var uc = 1; var skipChars = 0
        while (i < s.length) {
            val c = s[i]
            val skipping = skipDepth.isNotEmpty()
            when (c) {
                '{' -> { flushBytes(); depth++; i++ }
                '}' -> { flushBytes(); if (skipDepth.lastOrNull() == depth) skipDepth.removeAt(skipDepth.lastIndex); depth--; i++ }
                '\\' -> {
                    if (i + 1 >= s.length) break
                    val n = s[i + 1]
                    when {
                        n == '\'' -> { if (!skipping) { if (skipChars > 0) skipChars-- else s.substring(i + 2, minOf(i + 4, s.length)).toIntOrNull(16)?.let { pending.write(it) } }; i += 4 }
                        n == '*' -> { if (skipDepth.lastOrNull() != depth) skipDepth += depth; i += 2 }
                        n == '\\' || n == '{' || n == '}' -> { flushBytes(); if (!skipping) out.append(n); i += 2 }
                        n.isLetter() -> {
                            var j = i + 1
                            while (j < s.length && s[j].isLetter()) j++
                            val word = s.substring(i + 1, j)
                            var k = j
                            if (k < s.length && (s[k] == '-' || s[k].isDigit())) { k++; while (k < s.length && s[k].isDigit()) k++ }
                            val param = s.substring(j, k).toIntOrNull()
                            if (k < s.length && s[k] == ' ') k++
                            flushBytes()
                            when (word) {
                                "fonttbl", "colortbl", "stylesheet", "info", "pict", "header", "footer", "themedata", "colorschememapping", "latentstyles", "datastore", "xmlnstbl", "listtable", "listoverridetable", "rsidtbl", "generator" ->
                                    if (skipDepth.lastOrNull() != depth) skipDepth += depth
                                "par", "line", "sect" -> if (!skipping) out.append('\n')
                                "tab" -> if (!skipping) out.append('\t')
                                "cell" -> if (!skipping) out.append('\t')
                                "row" -> if (!skipping) out.append('\n')
                                "page" -> if (!skipping) out.append('\u000C')
                                "uc" -> uc = param ?: 1
                                "u" -> if (!skipping && param != null) { out.append((if (param < 0) param + 65536 else param).toChar()); skipChars = uc }
                                "ansicpg" -> charset = try { charset("cp$param") } catch (_: Exception) { charset }
                                "emdash" -> if (!skipping) out.append('—')
                                "endash" -> if (!skipping) out.append('–')
                                "bullet" -> if (!skipping) out.append('•')
                                "lquote" -> if (!skipping) out.append('‘'); "rquote" -> if (!skipping) out.append('’')
                                "ldblquote" -> if (!skipping) out.append('“'); "rdblquote" -> if (!skipping) out.append('”')
                            }
                            i = k
                        }
                        else -> i += 2
                    }
                }
                '\r', '\n' -> i++
                else -> { flushBytes(); if (!skipping) { if (skipChars > 0) skipChars-- else out.append(c) }; i++ }
            }
        }
        flushBytes()
        val blocks = ArrayList<Block>()
        for (line in out.split('\n')) {
            if (line.contains('\u000C')) { blocks += Block.PageBreak; continue }
            if (line.contains('\t') && line.count { it == '\t' } >= 2) {
                val cells = line.trimEnd('\t').split('\t').map { listOf<Block>(Block.Para(listOf(Run(it)))) }
                val last = blocks.lastOrNull()
                if (last is Block.Table) blocks[blocks.lastIndex] = Block.Table(last.rows + listOf(cells)) else blocks += Block.Table(listOf(cells))
            } else blocks += Block.Para(listOf(Run(line)))
        }
        return DocModel(blocks, info = "RTF 文档", note = "RTF 只显示文字内容")
    }

    // ---- OpenDocument text (.odt) ----------------------------------------------------------------

    fun odt(f: File): DocModel = java.util.zip.ZipFile(f).use { z ->
        val xml = Px.zipText(z, "content.xml") ?: throw IOException("不是 OpenDocument 文档")
        val p = Px.parser(xml)
        val blocks = ArrayList<Block>()
        var sb: StringBuilder? = null; var heading = 0
        var depthTable = 0
        val rows = ArrayList<List<List<Block>>>(); var row = ArrayList<List<Block>>(); var cellBuf = ArrayList<Block>()
        while (p.next() != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
            val name = if (p.eventType == org.xmlpull.v1.XmlPullParser.START_TAG || p.eventType == org.xmlpull.v1.XmlPullParser.END_TAG) p.name.substringAfter(':') else ""
            when (p.eventType) {
                org.xmlpull.v1.XmlPullParser.START_TAG -> when (name) {
                    "p" -> { sb = StringBuilder(); heading = 0 }
                    "h" -> { sb = StringBuilder(); heading = (0 until p.attributeCount).firstOrNull { p.getAttributeName(it).endsWith("outline-level") }?.let { p.getAttributeValue(it).toIntOrNull() } ?: 1 }
                    "s" -> sb?.append(' '); "tab" -> sb?.append('\t'); "line-break" -> sb?.append('\n')
                    "table" -> { depthTable++; rows.clear() }
                    "table-row" -> row = ArrayList()
                    "table-cell" -> cellBuf = ArrayList()
                }
                org.xmlpull.v1.XmlPullParser.TEXT -> sb?.append(p.text)
                org.xmlpull.v1.XmlPullParser.END_TAG -> when (name) {
                    "p", "h" -> { val para = Block.Para(listOf(Run(sb.toString())), heading = heading.coerceIn(0, 6)); if (depthTable > 0) cellBuf += para else blocks += para; sb = null }
                    "table-cell" -> row += cellBuf
                    "table-row" -> rows += row
                    "table" -> { depthTable--; blocks += Block.Table(rows.toList()) }
                }
            }
        }
        DocModel(blocks, info = "OpenDocument 文档")
    }
}
