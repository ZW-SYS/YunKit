package io.github.zwsys.yunkit.docs

import io.github.zwsys.yunkit.docs.Px.attr
import io.github.zwsys.yunkit.docs.Px.children
import io.github.zwsys.yunkit.docs.Px.local
import io.github.zwsys.yunkit.docs.Px.skip
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.util.zip.ZipFile

/** .docx / .docm / .dotx reader → [DocModel]. Text, run formatting, headings, lists, tables, images. */
object Docx {
    private val HIGHLIGHT = mapOf(
        "yellow" to 0xFFFFFF00.toInt(), "green" to 0xFF00FF00.toInt(), "cyan" to 0xFF00FFFF.toInt(), "magenta" to 0xFFFF00FF.toInt(),
        "blue" to 0xFF0000FF.toInt(), "red" to 0xFFFF0000.toInt(), "darkBlue" to 0xFF000080.toInt(), "darkCyan" to 0xFF008080.toInt(),
        "darkGreen" to 0xFF008000.toInt(), "darkMagenta" to 0xFF800080.toInt(), "darkRed" to 0xFF800000.toInt(), "darkYellow" to 0xFF808000.toInt(),
        "darkGray" to 0xFF808080.toInt(), "lightGray" to 0xFFC0C0C0.toInt(), "black" to 0xFF000000.toInt(),
    )

    private class Ctx(val z: ZipFile, val rels: Map<String, String>, val headings: Map<String, Int>, val numbered: MutableMap<String, Int> = HashMap())

    fun read(f: File): DocModel = ZipFile(f).use { z ->
        val main = "word/document.xml"
        if (z.getEntry(main) == null) throw java.io.IOException("不是有效的 Word 文档（缺少 word/document.xml）")
        val ctx = Ctx(z, Px.rels(z, main), headingStyles(z))
        val blocks = ArrayList<Block>()
        z.getInputStream(z.getEntry(main)).use { ins ->
            val p = Px.parser(ins)
            while (p.next() != XmlPullParser.END_DOCUMENT) {
                if (p.eventType == XmlPullParser.START_TAG && p.local == "body") { body(p, ctx, blocks); break }
            }
        }
        // Images are loaded lazily from the zip later, so keep a copy of the file path rather than the open zip.
        DocModel(blocks.map { relink(it, f) }, info = "Word 文档")
    }

    private fun relink(b: Block, f: File): Block = when (b) {
        is Block.Image -> b
        is Block.Table -> Block.Table(b.rows.map { r -> r.map { c -> c.map { relink(it, f) } } })
        else -> b
    }

    /** styleId → heading level from styles.xml ("heading 1" / "标题 1" / outlineLvl). */
    private fun headingStyles(z: ZipFile): Map<String, Int> {
        val txt = Px.zipText(z, "word/styles.xml") ?: return emptyMap()
        val out = HashMap<String, Int>()
        val p = Px.parser(txt)
        var id: String? = null
        while (p.next() != XmlPullParser.END_DOCUMENT) {
            if (p.eventType != XmlPullParser.START_TAG) continue
            when (p.local) {
                "style" -> id = p.attr("styleId")
                "name" -> {
                    val n = (p.attr("val") ?: "").lowercase()
                    val lvl = Regex("(heading|标题)\\s*(\\d)").find(n)?.groupValues?.get(2)?.toIntOrNull()
                    if (id != null) { if (lvl != null) out[id!!] = lvl.coerceIn(1, 6) else if (n == "title" || n == "标题") out[id!!] = -1 }
                }
                "outlineLvl" -> { val l = p.attr("val")?.toIntOrNull(); if (id != null && l != null && l < 6 && id !in out) out[id!!] = l + 1 }
            }
        }
        return out
    }

    private fun body(p: XmlPullParser, c: Ctx, out: MutableList<Block>) {
        p.children { n ->
            when (n) {
                "p" -> para(p, c, out)
                "tbl" -> out += table(p, c)
                "sdt" -> sdt(p, c, out)
                else -> p.skip()
            }
        }
    }

    private fun sdt(p: XmlPullParser, c: Ctx, out: MutableList<Block>) {
        p.children { n -> if (n == "sdtContent") body(p, c, out) else p.skip() }
    }

    private fun table(p: XmlPullParser, c: Ctx): Block.Table {
        val rows = ArrayList<List<List<Block>>>()
        p.children { n ->
            if (n == "tr") {
                val cells = ArrayList<List<Block>>()
                p.children { cn ->
                    when (cn) {
                        "tc" -> { val cell = ArrayList<Block>(); body(p, c, cell); cells += cell }
                        "sdt" -> p.children { x -> if (x == "sdtContent") p.children { y -> if (y == "tc") { val cell = ArrayList<Block>(); body(p, c, cell); cells += cell } else p.skip() } else p.skip() }
                        else -> p.skip()
                    }
                }
                rows += cells
            } else p.skip()
        }
        return Block.Table(rows)
    }

    private class RunProps(var b: Boolean = false, var i: Boolean = false, var u: Boolean = false, var s: Boolean = false,
                           var color: Int? = null, var size: Float? = null, var hl: Int? = null, var sup: Boolean = false, var sub: Boolean = false)

    private fun on(p: XmlPullParser) = p.attr("val").let { it == null || (it != "0" && it != "false" && it != "none") }

    private fun rPr(p: XmlPullParser, into: RunProps) {
        p.children { n ->
            when (n) {
                "b", "bCs" -> if (n == "b") into.b = on(p)
                "i" -> into.i = on(p)
                "u" -> into.u = on(p)
                "strike", "dstrike" -> into.s = on(p)
                "color" -> into.color = Px.hexColor(p.attr("val"))
                "sz" -> into.size = p.attr("val")?.toFloatOrNull()?.div(2f)
                "highlight" -> into.hl = HIGHLIGHT[p.attr("val")]
                "shd" -> if (into.hl == null) into.hl = Px.hexColor(p.attr("fill"))
                "vertAlign" -> { val v = p.attr("val"); into.sup = v == "superscript"; into.sub = v == "subscript" }
            }
            p.skip()
        }
    }

    private fun para(p: XmlPullParser, c: Ctx, out: MutableList<Block>) {
        val runs = ArrayList<Run>()
        var align = 0; var heading = 0; var bullet: String? = null; var indent = 0f; var firstLine = 0f
        var paraMarkSize: Float? = null
        val images = ArrayList<Block.Image>()
        var pageBreakAfter = false

        fun run(rp: XmlPullParser) {
            val props = RunProps()
            val sb = StringBuilder()
            rp.children { n ->
                when (n) {
                    "rPr" -> rPr(rp, props)
                    "t" -> { sb.append(rp.nextText()) }
                    "tab" -> { sb.append('\t'); rp.skip() }
                    "br", "cr" -> { if (rp.attr("type") == "page") pageBreakAfter = true else sb.append('\n'); rp.skip() }
                    "noBreakHyphen" -> { sb.append('-'); rp.skip() }
                    "sym" -> { rp.attr("char")?.toIntOrNull(16)?.let { ch -> if (ch in 0x20..0xEFFF && ch !in 0xF000..0xF0FF) sb.appendCodePoint(ch) else sb.append('•') }; rp.skip() }
                    "drawing", "pict", "object" -> {
                        // Find any blip / imagedata reference inside.
                        val d = rp.depth
                        var w = 0f; var h = 0f
                        while (!(rp.next() == XmlPullParser.END_TAG && rp.depth == d)) {
                            if (rp.eventType == XmlPullParser.END_DOCUMENT) break
                            if (rp.eventType != XmlPullParser.START_TAG) continue
                            when (rp.local) {
                                "extent" -> { w = (rp.attr("cx")?.toFloatOrNull() ?: 0f) / 12700f; h = (rp.attr("cy")?.toFloatOrNull() ?: 0f) / 12700f }
                                "blip", "imagedata" -> {
                                    val rid = rp.attr("embed") ?: rp.attr("id")
                                    val path = rid?.let { c.rels[it] }
                                    if (path != null) {
                                        val zf = c.z.name
                                        images += Block.Image({ try { ZipFile(zf).use { Px.zipBytes(it, path) } } catch (_: Throwable) { null } }, w, h)
                                    }
                                }
                            }
                        }
                    }
                    else -> rp.skip()
                }
            }
            if (sb.isNotEmpty()) runs += Run(sb.toString(), props.b, props.i, props.u, props.s, props.color, props.size, props.hl, props.sup, props.sub)
        }

        fun inline(ip: XmlPullParser) {
            ip.children { n ->
                when (n) {
                    "r" -> run(ip)
                    "hyperlink", "ins", "smartTag", "fldSimple", "customXml", "bdo", "dir" -> inline(ip)
                    "sdt" -> ip.children { x -> if (x == "sdtContent") inline(ip) else ip.skip() }
                    "pPr" -> {
                        ip.children { pn ->
                            when (pn) {
                                "pStyle" -> { val id = ip.attr("val"); heading = c.headings[id] ?: 0; ip.skip() }
                                "jc" -> { align = when (ip.attr("val")) { "center" -> 1; "right", "end" -> 2; "both", "distribute" -> 3; else -> 0 }; ip.skip() }
                                "numPr" -> {
                                    var numId = "0"; var lvl = 0
                                    ip.children { nn -> when (nn) { "numId" -> numId = ip.attr("val") ?: "0"; "ilvl" -> lvl = ip.attr("val")?.toIntOrNull() ?: 0 }; ip.skip() }
                                    if (numId != "0") bullet = if (lvl % 2 == 0) "•" else "◦"
                                    indent += lvl * 18f
                                }
                                "ind" -> {
                                    indent += ((ip.attr("left") ?: ip.attr("start"))?.toFloatOrNull() ?: 0f) / 20f
                                    firstLine = (ip.attr("firstLine")?.toFloatOrNull() ?: 0f) / 20f - (ip.attr("hanging")?.toFloatOrNull() ?: 0f) / 20f
                                    ip.skip()
                                }
                                "outlineLvl" -> { ip.attr("val")?.toIntOrNull()?.let { if (it < 6 && heading == 0) heading = it + 1 }; ip.skip() }
                                "rPr" -> { val rp = RunProps(); rPr(ip, rp); paraMarkSize = rp.size }
                                "pageBreakBefore" -> { if (on(ip)) out += Block.PageBreak; ip.skip() }
                                else -> ip.skip()
                            }
                        }
                    }
                    else -> ip.skip()
                }
            }
        }
        inline(p)
        out += Block.Para(runs, align, heading, bullet, indent.coerceIn(0f, 200f), firstLine.coerceIn(-60f, 60f))
        out.addAll(images)
        if (pageBreakAfter) out += Block.PageBreak
    }
}
