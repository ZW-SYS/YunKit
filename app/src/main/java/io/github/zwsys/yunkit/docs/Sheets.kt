package io.github.zwsys.yunkit.docs

import io.github.zwsys.yunkit.docs.Px.attr
import io.github.zwsys.yunkit.docs.Px.local
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.util.zip.ZipFile

/** .xlsx / .csv → simple cell grids (values only). */
object Sheets {
    class Sheet(val name: String, val rows: List<List<String>>, val truncated: Boolean)

    const val MAX_ROWS = 5000
    const val MAX_COLS = 100

    fun xlsx(f: File): List<Sheet> = ZipFile(f).use { z ->
        val wbPath = "xl/workbook.xml"
        val wb = Px.zipText(z, wbPath) ?: throw java.io.IOException("不是有效的 Excel 工作簿")
        val rels = Px.rels(z, wbPath)
        val shared = ArrayList<String>()
        Px.zipText(z, "xl/sharedStrings.xml")?.let { t ->
            val p = Px.parser(t)
            var sb: StringBuilder? = null; var inRph = false
            while (p.next() != XmlPullParser.END_DOCUMENT) {
                when (p.eventType) {
                    XmlPullParser.START_TAG -> when (p.local) { "si" -> sb = StringBuilder(); "rPh" -> inRph = true; "t" -> if (!inRph) sb?.append(p.nextText()) }
                    XmlPullParser.END_TAG -> when (p.local) { "si" -> { shared += sb.toString(); sb = null }; "rPh" -> inRph = false }
                }
            }
        }
        val sheets = ArrayList<Pair<String, String>>()
        run {
            val p = Px.parser(wb)
            while (p.next() != XmlPullParser.END_DOCUMENT) {
                if (p.eventType == XmlPullParser.START_TAG && p.local == "sheet") {
                    val rid = (0 until p.attributeCount).firstOrNull { p.getAttributeName(it).endsWith(":id") }?.let { p.getAttributeValue(it) }
                    val path = rid?.let { rels[it] } ?: continue
                    sheets += (p.attr("name") ?: "Sheet") to path
                }
            }
        }
        sheets.map { (name, path) ->
            val rows = ArrayList<MutableList<String>>()
            var truncated = false
            z.getEntry(path)?.let { e ->
                z.getInputStream(e).use { ins ->
                    val p = Px.parser(ins)
                    var col = 0; var type: String? = null; var v: String? = null; var rowIdx = -1
                    loop@ while (p.next() != XmlPullParser.END_DOCUMENT) {
                        when (p.eventType) {
                            XmlPullParser.START_TAG -> when (p.local) {
                                "row" -> {
                                    rowIdx = (p.attr("r")?.toIntOrNull() ?: (rows.size + 1)) - 1
                                    if (rowIdx >= MAX_ROWS) { truncated = true; break@loop }
                                    while (rows.size <= rowIdx) rows.add(ArrayList())
                                    col = 0
                                }
                                "c" -> { type = p.attr("t"); v = null; p.attr("r")?.let { col = colIndex(it) } }
                                "v" -> v = p.nextText()
                                "t" -> v = (v ?: "") + p.nextText()
                            }
                            XmlPullParser.END_TAG -> if (p.local == "c" && rowIdx >= 0) {
                                if (col < MAX_COLS) {
                                    val text = when (type) {
                                        "s" -> v?.toIntOrNull()?.let { shared.getOrNull(it) } ?: ""
                                        "b" -> if (v == "1") "TRUE" else "FALSE"
                                        else -> v?.let { num(it) } ?: ""
                                    }
                                    val r = rows[rowIdx]
                                    while (r.size <= col) r += ""
                                    r[col] = text
                                } else truncated = true
                                col++
                            }
                        }
                    }
                }
            }
            Sheet(name, rows, truncated)
        }
    }

    private fun num(s: String): String {
        val d = s.toDoubleOrNull() ?: return s
        return if (d == Math.floor(d) && Math.abs(d) < 1e15) d.toLong().toString() else s
    }

    fun colIndex(ref: String): Int {
        var n = 0
        for (ch in ref) { if (ch in 'A'..'Z') n = n * 26 + (ch - 'A' + 1) else if (ch in 'a'..'z') n = n * 26 + (ch - 'a' + 1) else break }
        return (n - 1).coerceAtLeast(0)
    }

    fun colName(i: Int): String { var n = i + 1; val sb = StringBuilder(); while (n > 0) { val r = (n - 1) % 26; sb.insert(0, ('A' + r)); n = (n - 1) / 26 }; return sb.toString() }

    fun csv(text: String, sep: Char = if (text.take(4000).count { it == '\t' } > text.take(4000).count { it == ',' }) '\t' else ','): Sheet {
        val rows = ArrayList<List<String>>()
        var row = ArrayList<String>(); val cell = StringBuilder(); var q = false; var i = 0
        while (i < text.length && rows.size < MAX_ROWS) {
            val ch = text[i]
            if (q) { if (ch == '"') { if (i + 1 < text.length && text[i + 1] == '"') { cell.append('"'); i++ } else q = false } else cell.append(ch) }
            else when (ch) {
                '"' -> q = true
                sep -> { row += cell.toString(); cell.setLength(0) }
                '\n' -> { row += cell.toString().trimEnd('\r'); cell.setLength(0); rows += row; row = ArrayList() }
                else -> cell.append(ch)
            }
            i++
        }
        if (cell.isNotEmpty() || row.isNotEmpty()) { row += cell.toString(); rows += row }
        return Sheet("表格", rows, i < text.length)
    }
}
