package io.github.zwsys.yunkit.docs

import io.github.zwsys.yunkit.docs.Px.attr
import io.github.zwsys.yunkit.docs.Px.children
import io.github.zwsys.yunkit.docs.Px.local
import io.github.zwsys.yunkit.docs.Px.skip
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.util.zip.ZipFile

/** .pptx reader → positioned shapes per slide (EMU coordinates), enough to draw a faithful preview. */
object Pptx {
    class TRun(val text: String, val size: Float?, val bold: Boolean, val italic: Boolean, val underline: Boolean, val color: Int?)
    class TPara(val runs: List<TRun>, val align: Int, val bullet: Boolean, val level: Int)
    class Shape(
        val x: Long, val y: Long, val w: Long, val h: Long,
        val fill: Int? = null, val line: Int? = null,
        val paras: List<TPara> = emptyList(),
        /** 0 top, 1 middle, 2 bottom */
        val anchor: Int = 0,
        val image: (() -> ByteArray?)? = null,
        val isTitle: Boolean = false,
        val ellipse: Boolean = false,
        val rot: Float = 0f,
    )
    class Slide(val shapes: List<Shape>, val bg: Int?, val notes: String?)
    class Deck(val cx: Long, val cy: Long, val slides: List<Slide>)

    private class Ph(val type: String, val idx: String?)
    private class Xf(val x: Long, val y: Long, val w: Long, val h: Long)

    fun read(f: File): Deck = ZipFile(f).use { z ->
        val presPath = "ppt/presentation.xml"
        val pres = Px.zipText(z, presPath) ?: throw java.io.IOException("不是有效的 PowerPoint 演示文稿")
        val presRels = Px.rels(z, presPath)
        var cx = 9144000L; var cy = 6858000L
        val order = ArrayList<String>()
        run {
            val p = Px.parser(pres)
            while (p.next() != XmlPullParser.END_DOCUMENT) {
                if (p.eventType != XmlPullParser.START_TAG) continue
                when (p.local) {
                    "sldSz" -> { cx = p.attr("cx")?.toLongOrNull() ?: cx; cy = p.attr("cy")?.toLongOrNull() ?: cy }
                    "sldId" -> { val rid = (0 until p.attributeCount).firstOrNull { p.getAttributeName(it).endsWith(":id") }?.let { p.getAttributeValue(it) }; if (rid != null) order += rid }
                }
            }
        }
        val theme = theme(z, presRels.values.firstOrNull { it.contains("theme") } ?: "ppt/theme/theme1.xml")
        val zipName = z.name
        val slides = order.mapNotNull { presRels[it] }.map { path ->
            val rels = Px.rels(z, path)
            val layoutPath = rels.values.firstOrNull { it.contains("slideLayout") }
            val masterPath = layoutPath?.let { lp -> Px.rels(z, lp).values.firstOrNull { it.contains("slideMaster") } }
            val layoutPh = layoutPath?.let { placeholders(z, it) } ?: emptyMap()
            val masterPh = masterPath?.let { placeholders(z, it) } ?: emptyMap()
            val ctx = Ctx(zipName, rels, theme, layoutPh, masterPh)
            val xml = Px.zipText(z, path) ?: ""
            var bg = background(xml, theme)
            if (bg == null && layoutPath != null) bg = background(Px.zipText(z, layoutPath) ?: "", theme)
            if (bg == null && masterPath != null) bg = background(Px.zipText(z, masterPath) ?: "", theme)
            val shapes = shapes(xml, ctx)
            val notes = rels.values.firstOrNull { it.contains("notesSlide") }?.let { np ->
                Px.zipText(z, np)?.let { Regex("<a:t>([^<]*)</a:t>").findAll(it).map { m -> Xml.unescape(m.groupValues[1]) }.filter { t -> !t.matches(Regex("\\d+")) }.joinToString("") }
            }?.takeIf { it.isNotBlank() }
            Slide(shapes, bg, notes)
        }
        Deck(cx, cy, slides)
    }

    private class Ctx(val zip: String, val rels: Map<String, String>, val theme: Map<String, Int>, val layout: Map<String, Xf>, val master: Map<String, Xf>)

    private fun theme(z: ZipFile, path: String): Map<String, Int> {
        val t = Px.zipText(z, path) ?: return emptyMap()
        val out = HashMap<String, Int>()
        val p = Px.parser(t)
        var cur: String? = null
        val names = setOf("dk1", "lt1", "dk2", "lt2", "accent1", "accent2", "accent3", "accent4", "accent5", "accent6", "hlink", "folHlink")
        while (p.next() != XmlPullParser.END_DOCUMENT) {
            if (p.eventType == XmlPullParser.START_TAG) {
                val n = p.local
                if (n in names) cur = n
                else if (cur != null && n == "srgbClr") { Px.hexColor(p.attr("val"))?.let { out[cur!!] = it }; cur = null }
                else if (cur != null && n == "sysClr") { Px.hexColor(p.attr("lastClr"))?.let { out[cur!!] = it }; cur = null }
            }
        }
        out["tx1"] = out["dk1"] ?: 0xFF000000.toInt(); out["bg1"] = out["lt1"] ?: -1
        out["tx2"] = out["dk2"] ?: 0xFF1F1F1F.toInt(); out["bg2"] = out["lt2"] ?: 0xFFEEEEEE.toInt()
        return out
    }

    private fun phKey(type: String, idx: String?) = "$type#${idx ?: ""}"

    /** Placeholder positions of a layout / master, keyed by type#idx and by type alone. */
    private fun placeholders(z: ZipFile, path: String): Map<String, Xf> {
        val xml = Px.zipText(z, path) ?: return emptyMap()
        val out = HashMap<String, Xf>()
        val p = Px.parser(xml)
        var ph: Ph? = null
        var inSp = 0
        while (p.next() != XmlPullParser.END_DOCUMENT) {
            if (p.eventType == XmlPullParser.START_TAG) when (p.local) {
                "sp" -> { inSp++; ph = null }
                "ph" -> ph = Ph(normType(p.attr("type")), p.attr("idx"))
                "off" -> if (ph != null && inSp > 0) {
                    val x = p.attr("x")?.toLongOrNull() ?: 0; val y = p.attr("y")?.toLongOrNull() ?: 0
                    p.next(); while (p.eventType != XmlPullParser.START_TAG && p.eventType != XmlPullParser.END_DOCUMENT) p.next()
                    if (p.local == "ext") {
                        val xf = Xf(x, y, p.attr("cx")?.toLongOrNull() ?: 0, p.attr("cy")?.toLongOrNull() ?: 0)
                        out[phKey(ph!!.type, ph!!.idx)] = xf
                        if (!out.containsKey(ph!!.type)) out[ph!!.type] = xf
                        ph!!.idx?.let { i -> if (!out.containsKey("#$i")) out["#$i"] = xf }
                    }
                }
            } else if (p.eventType == XmlPullParser.END_TAG && p.local == "sp") inSp--
        }
        return out
    }

    private fun normType(t: String?) = when (t) { null, "obj" -> "body"; "ctrTitle" -> "title"; "subTitle" -> "body"; else -> t }

    private fun background(xml: String, theme: Map<String, Int>): Int? {
        val i = xml.indexOf("<p:bg>"); if (i < 0) return null
        val j = xml.indexOf("</p:bg>", i); if (j < 0) return null
        val seg = xml.substring(i, j)
        Regex("srgbClr val=\"([0-9A-Fa-f]{6})\"").find(seg)?.let { return Px.hexColor(it.groupValues[1]) }
        Regex("schemeClr val=\"(\\w+)\"").find(seg)?.let { return theme[it.groupValues[1]] }
        return null
    }

    private fun color(p: XmlPullParser, theme: Map<String, Int>): Int? {
        // p is on a fill-like element (solidFill); look at its first colour child.
        var c: Int? = null
        p.children { n ->
            when (n) {
                "srgbClr" -> { c = Px.hexColor(p.attr("val")); alphaMods(p) }
                "schemeClr" -> { c = theme[p.attr("val")]; alphaMods(p) }
                "sysClr" -> { c = Px.hexColor(p.attr("lastClr")); p.skip() }
                "prstClr" -> { c = when (p.attr("val")) { "black" -> 0xFF000000.toInt(); "white" -> -1; "red" -> 0xFFFF0000.toInt(); else -> null }; p.skip() }
                else -> p.skip()
            }
        }
        return c
    }

    private fun alphaMods(p: XmlPullParser) { p.skip() }

    private fun shapes(xml: String, c: Ctx): List<Shape> {
        val out = ArrayList<Shape>()
        val p = Px.parser(xml)
        while (p.next() != XmlPullParser.END_DOCUMENT) {
            if (p.eventType == XmlPullParser.START_TAG && p.local == "spTree") { tree(p, c, out, Grp.ID); break }
        }
        return out
    }

    /** Group transform: child coordinates → slide coordinates. */
    private class Grp(val ox: Long, val oy: Long, val cx0: Long, val cy0: Long, val sx: Double, val sy: Double, val parent: Grp?) {
        fun map(x: Long, y: Long, w: Long, h: Long): Xf {
            var xf = Xf(ox + ((x - cx0) * sx).toLong(), oy + ((y - cy0) * sy).toLong(), (w * sx).toLong(), (h * sy).toLong())
            var g = parent
            while (g != null) { xf = Xf(g.ox + ((xf.x - g.cx0) * g.sx).toLong(), g.oy + ((xf.y - g.cy0) * g.sy).toLong(), (xf.w * g.sx).toLong(), (xf.h * g.sy).toLong()); g = g.parent }
            return xf
        }
        companion object { val ID = Grp(0, 0, 0, 0, 1.0, 1.0, null) }
    }

    private fun tree(p: XmlPullParser, c: Ctx, out: MutableList<Shape>, g: Grp) {
        p.children { n ->
            when (n) {
                "sp" -> shape(p, c, out, g)
                "pic" -> pic(p, c, out, g)
                "grpSp" -> group(p, c, out, g)
                "graphicFrame" -> frame(p, c, out, g)
                else -> p.skip()
            }
        }
    }

    private fun readXfrm(p: XmlPullParser): LongArray {
        // returns x,y,w,h, chx,chy,chw,chh, rot
        val r = LongArray(9)
        r[8] = (p.attr("rot")?.toLongOrNull() ?: 0)
        p.children { n ->
            when (n) {
                "off" -> { r[0] = p.attr("x")?.toLongOrNull() ?: 0; r[1] = p.attr("y")?.toLongOrNull() ?: 0 }
                "ext" -> { r[2] = p.attr("cx")?.toLongOrNull() ?: 0; r[3] = p.attr("cy")?.toLongOrNull() ?: 0 }
                "chOff" -> { r[4] = p.attr("x")?.toLongOrNull() ?: 0; r[5] = p.attr("y")?.toLongOrNull() ?: 0 }
                "chExt" -> { r[6] = p.attr("cx")?.toLongOrNull() ?: 0; r[7] = p.attr("cy")?.toLongOrNull() ?: 0 }
            }
            p.skip()
        }
        return r
    }

    private fun group(p: XmlPullParser, c: Ctx, out: MutableList<Shape>, g: Grp) {
        var gg = g
        val inner = ArrayList<Shape>()
        // grpSpPr comes first; children follow.
        p.children { n ->
            when (n) {
                "grpSpPr" -> p.children { k ->
                    if (k == "xfrm") {
                        val r = readXfrm(p)
                        val sx = if (r[6] > 0) r[2].toDouble() / r[6] else 1.0
                        val sy = if (r[7] > 0) r[3].toDouble() / r[7] else 1.0
                        gg = Grp(r[0], r[1], r[4], r[5], sx, sy, if (g === Grp.ID) null else g)
                    } else p.skip()
                }
                "sp" -> shape(p, c, inner, gg)
                "pic" -> pic(p, c, inner, gg)
                "grpSp" -> group(p, c, inner, gg)
                "graphicFrame" -> frame(p, c, inner, gg)
                else -> p.skip()
            }
        }
        out.addAll(inner)
    }

    private fun shape(p: XmlPullParser, c: Ctx, out: MutableList<Shape>, g: Grp) {
        var ph: Ph? = null
        var xf: LongArray? = null
        var fill: Int? = null; var line: Int? = null; var ellipse = false
        var paras: List<TPara> = emptyList(); var anchor = 0
        p.children { n ->
            when (n) {
                "nvSpPr" -> p.children { a -> if (a == "nvPr") p.children { b -> if (b == "ph") ph = Ph(normType(p.attr("type")), p.attr("idx")); p.skip() } else p.skip() }
                "spPr" -> p.children { a ->
                    when (a) {
                        "xfrm" -> xf = readXfrm(p)
                        "solidFill" -> fill = color(p, c.theme)
                        "ln" -> p.children { b -> if (b == "solidFill") line = color(p, c.theme) else p.skip() }
                        "prstGeom" -> { ellipse = p.attr("prst") == "ellipse"; p.skip() }
                        else -> p.skip()
                    }
                }
                "txBody" -> { val r = txBody(p, c, ph); paras = r.first; anchor = r.second }
                else -> p.skip()
            }
        }
        val pos: Xf? = xf?.let { g.map(it[0], it[1], it[2], it[3]) } ?: ph?.let { h ->
            (c.layout[phKey(h.type, h.idx)] ?: h.idx?.let { c.layout["#$it"] } ?: c.layout[h.type] ?: c.master[phKey(h.type, h.idx)] ?: c.master[h.type])
        }
        if (pos == null) return
        if (paras.isEmpty() && fill == null && line == null) return
        out += Shape(pos.x, pos.y, pos.w, pos.h, fill, line, paras, anchor, null, ph?.type == "title", ellipse, ((xf?.get(8) ?: 0) / 60000f))
    }

    private fun txBody(p: XmlPullParser, c: Ctx, ph: Ph?): Pair<List<TPara>, Int> {
        val paras = ArrayList<TPara>()
        var anchor = if (ph?.type == "title") 1 else 0
        p.children { n ->
            when (n) {
                "bodyPr" -> { anchor = when (p.attr("anchor")) { "ctr" -> 1; "b" -> 2; "t" -> 0; else -> anchor }; p.skip() }
                "p" -> {
                    var align = if (ph?.type == "title" && ph.idx == null) 0 else 0
                    var level = 0; var bullet = ph?.type == "body"
                    val runs = ArrayList<TRun>()
                    var endSize: Float? = null
                    p.children { a ->
                        when (a) {
                            "pPr" -> {
                                align = when (p.attr("algn")) { "ctr" -> 1; "r" -> 2; "just", "dist" -> 3; else -> 0 }
                                level = p.attr("lvl")?.toIntOrNull() ?: 0
                                p.children { b -> if (b == "buNone") bullet = false else if (b == "buChar" || b == "buAutoNum") bullet = true; p.skip() }
                            }
                            "r", "fld" -> {
                                var size: Float? = null; var b = false; var i = false; var u = false; var col: Int? = null
                                val sb = StringBuilder()
                                p.children { k ->
                                    when (k) {
                                        "rPr" -> {
                                            size = p.attr("sz")?.toFloatOrNull()?.div(100f)
                                            b = p.attr("b") == "1"; i = p.attr("i") == "1"; u = (p.attr("u") ?: "none") != "none"
                                            p.children { m -> if (m == "solidFill") col = color(p, c.theme) else p.skip() }
                                        }
                                        "t" -> sb.append(p.nextText())
                                        else -> p.skip()
                                    }
                                }
                                runs += TRun(sb.toString(), size, b, i, u, col)
                            }
                            "br" -> { runs += TRun("\n", null, false, false, false, null); p.skip() }
                            "endParaRPr" -> { endSize = p.attr("sz")?.toFloatOrNull()?.div(100f); p.skip() }
                            else -> p.skip()
                        }
                    }
                    if (runs.isEmpty()) runs += TRun("", endSize, false, false, false, null)
                    paras += TPara(runs, align, bullet && runs.any { it.text.isNotBlank() }, level)
                }
                else -> p.skip()
            }
        }
        return paras to anchor
    }

    private fun pic(p: XmlPullParser, c: Ctx, out: MutableList<Shape>, g: Grp) {
        var xf: LongArray? = null; var rid: String? = null
        p.children { n ->
            when (n) {
                "blipFill" -> p.children { a -> if (a == "blip") { rid = p.attr("embed"); p.skip() } else p.skip() }
                "spPr" -> p.children { a -> if (a == "xfrm") xf = readXfrm(p) else p.skip() }
                else -> p.skip()
            }
        }
        val r = xf ?: return
        val path = rid?.let { c.rels[it] } ?: return
        val pos = g.map(r[0], r[1], r[2], r[3])
        val zip = c.zip
        out += Shape(pos.x, pos.y, pos.w, pos.h, image = { try { ZipFile(zip).use { Px.zipBytes(it, path) } } catch (_: Throwable) { null } })
    }

    /** Tables (a:tbl inside graphicFrame) become a grid of text shapes. */
    private fun frame(p: XmlPullParser, c: Ctx, out: MutableList<Shape>, g: Grp) {
        var xf: LongArray? = null
        val colW = ArrayList<Long>(); val rows = ArrayList<Pair<Long, List<List<TPara>>>>()
        val d = p.depth
        while (true) {
            val t = p.next()
            if (t == XmlPullParser.END_DOCUMENT || (t == XmlPullParser.END_TAG && p.depth == d)) break
            if (t != XmlPullParser.START_TAG) continue
            when (p.local) {
                "xfrm" -> xf = readXfrm(p)
                "gridCol" -> colW += p.attr("w")?.toLongOrNull() ?: 0
                "tr" -> {
                    val h = p.attr("h")?.toLongOrNull() ?: 0
                    val cells = ArrayList<List<TPara>>()
                    p.children { k -> if (k == "tc") { var paras: List<TPara> = emptyList(); p.children { m -> if (m == "txBody") paras = txBody(p, c, null).first else p.skip() }; cells += paras } else p.skip() }
                    rows += h to cells
                }
            }
        }
        val r = xf ?: return
        if (rows.isEmpty()) return
        var yy = 0L
        val totalH = rows.sumOf { it.first }.coerceAtLeast(1)
        val scaleH = if (totalH < r[3]) r[3].toDouble() / totalH else 1.0
        for ((h, cells) in rows) {
            var xx = 0L
            val hh = (h * scaleH).toLong()
            cells.forEachIndexed { i, paras ->
                val w = colW.getOrElse(i) { r[2] / cells.size.coerceAtLeast(1) }
                val pos = g.map(r[0] + xx, r[1] + yy, w, hh)
                out += Shape(pos.x, pos.y, pos.w, pos.h, fill = null, line = 0xFF9AA0A6.toInt(), paras = paras, anchor = 1)
                xx += w
            }
            yy += hh
        }
    }
}
