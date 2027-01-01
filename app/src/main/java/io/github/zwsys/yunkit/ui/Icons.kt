package io.github.zwsys.yunkit.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/** Monochrome line icons (24×24, 1.7 stroke), drawn for YunKit. Tint like any other icon. */
object Ic {
    private fun icon(name: String, block: PathBuilder.() -> Unit): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            path(
                fill = null, stroke = SolidColor(Color.Black), strokeLineWidth = 1.7f,
                strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round, pathBuilder = block,
            )
        }.build()

    private fun PathBuilder.circle(cx: Float, cy: Float, r: Float) {
        moveTo(cx - r, cy)
        arcTo(r, r, 0f, isMoreThanHalf = true, isPositiveArc = true, x1 = cx + r, y1 = cy)
        arcTo(r, r, 0f, isMoreThanHalf = true, isPositiveArc = true, x1 = cx - r, y1 = cy)
        close()
    }

    private fun PathBuilder.rect(l: Float, t: Float, r: Float, b: Float) {
        moveTo(l, t); lineTo(r, t); lineTo(r, b); lineTo(l, b); close()
    }

    val Folder = icon("folder") {
        moveTo(3f, 6.5f); lineTo(3f, 18.5f); lineTo(21f, 18.5f); lineTo(21f, 8.5f); lineTo(11.5f, 8.5f)
        lineTo(9.5f, 5.5f); lineTo(4f, 5.5f); close()
    }
    val File = icon("file") {
        moveTo(6f, 3f); lineTo(14f, 3f); lineTo(19f, 8f); lineTo(19f, 21f); lineTo(6f, 21f); close()
        moveTo(14f, 3f); lineTo(14f, 8f); lineTo(19f, 8f)
    }
    val FileText = icon("filetext") {
        moveTo(6f, 3f); lineTo(14f, 3f); lineTo(19f, 8f); lineTo(19f, 21f); lineTo(6f, 21f); close()
        moveTo(14f, 3f); lineTo(14f, 8f); lineTo(19f, 8f)
        moveTo(9f, 12.5f); lineTo(16f, 12.5f); moveTo(9f, 16f); lineTo(14f, 16f)
    }
    val FileCode = icon("filecode") {
        moveTo(6f, 3f); lineTo(14f, 3f); lineTo(19f, 8f); lineTo(19f, 21f); lineTo(6f, 21f); close()
        moveTo(14f, 3f); lineTo(14f, 8f); lineTo(19f, 8f)
        moveTo(10.5f, 12f); lineTo(8.5f, 14.5f); lineTo(10.5f, 17f)
        moveTo(14.5f, 12f); lineTo(16.5f, 14.5f); lineTo(14.5f, 17f)
    }
    val Image = icon("image") {
        rect(3.5f, 5f, 20.5f, 19f)
        moveTo(3.5f, 16f); lineTo(9f, 11f); lineTo(14f, 16f); moveTo(13f, 14f); lineTo(16f, 11.5f); lineTo(20.5f, 15.5f)
        circle(15.5f, 8.5f, 1.3f)
    }
    val Archive = icon("archive") {
        rect(4f, 3f, 20f, 21f)
        moveTo(11f, 3f); lineTo(11f, 5f); moveTo(13f, 5f); lineTo(13f, 7f); moveTo(11f, 7f); lineTo(11f, 9f)
        moveTo(13f, 9f); lineTo(13f, 11f); rect(10.5f, 13f, 13.5f, 16.5f)
    }
    val Android = icon("apk") {
        moveTo(5f, 18f); lineTo(5f, 15f); arcTo(7f, 7f, 0f, false, true, 19f, 15f); lineTo(19f, 18f); close()
        moveTo(7.5f, 8.8f); lineTo(5.8f, 6f); moveTo(16.5f, 8.8f); lineTo(18.2f, 6f)
        circle(9.5f, 13.5f, 0.6f); circle(14.5f, 13.5f, 0.6f)
    }
    val Dex = icon("dex") {
        rect(4f, 4f, 20f, 20f)
        moveTo(8f, 9f); lineTo(10.5f, 12f); lineTo(8f, 15f); moveTo(12.5f, 15f); lineTo(16f, 15f)
    }
    val Key = icon("key") {
        circle(8f, 15f, 4f)
        moveTo(10.8f, 12.2f); lineTo(19f, 4f); moveTo(16f, 7f); lineTo(18.5f, 9.5f); moveTo(14f, 9f); lineTo(16f, 11f)
    }
    val Align = icon("align") {
        moveTo(4f, 5f); lineTo(20f, 5f); moveTo(4f, 10f); lineTo(16f, 10f); moveTo(4f, 15f); lineTo(20f, 15f)
        moveTo(4f, 20f); lineTo(12f, 20f)
    }
    val Back = icon("back") { moveTo(15f, 5f); lineTo(8f, 12f); lineTo(15f, 19f) }
    val Up = icon("up") { moveTo(12f, 19f); lineTo(12f, 5f); moveTo(6f, 11f); lineTo(12f, 5f); lineTo(18f, 11f) }
    val Menu = icon("menu") { moveTo(4f, 7f); lineTo(20f, 7f); moveTo(4f, 12f); lineTo(20f, 12f); moveTo(4f, 17f); lineTo(20f, 17f) }
    val Phone = icon("phone") { moveTo(8f, 3f); lineTo(16f, 3f); quadTo(18f, 3f, 18f, 5f); lineTo(18f, 19f); quadTo(18f, 21f, 16f, 21f); lineTo(8f, 21f); quadTo(6f, 21f, 6f, 19f); lineTo(6f, 5f); quadTo(6f, 3f, 8f, 3f); moveTo(11f, 18f); lineTo(13f, 18f) }
    val Chevron = icon("chev") { moveTo(9f, 5f); lineTo(16f, 12f); lineTo(9f, 19f) }
    val More = icon("more") { circle(12f, 5.5f, 0.9f); circle(12f, 12f, 0.9f); circle(12f, 18.5f, 0.9f) }
    val Search = icon("search") { circle(10.5f, 10.5f, 6.5f); moveTo(15.5f, 15.5f); lineTo(20.5f, 20.5f) }
    val Filter = icon("filter") { moveTo(4f, 5f); lineTo(20f, 5f); lineTo(14f, 12.5f); lineTo(14f, 19f); lineTo(10f, 17f); lineTo(10f, 12.5f); close() }
    val Bookmark = icon("bookmark") { moveTo(6.5f, 3.5f); lineTo(17.5f, 3.5f); lineTo(17.5f, 20.5f); lineTo(12f, 16f); lineTo(6.5f, 20.5f); close() }
    val Copy = icon("copy") { rect(8.5f, 8.5f, 20f, 20f); moveTo(15.5f, 8.5f); lineTo(15.5f, 4f); lineTo(4f, 4f); lineTo(4f, 15.5f); lineTo(8.5f, 15.5f) }
    val Move = icon("move") { moveTo(4f, 12f); lineTo(19f, 12f); moveTo(14f, 7f); lineTo(19f, 12f); lineTo(14f, 17f) }
    val Delete = icon("delete") {
        moveTo(4f, 6.5f); lineTo(20f, 6.5f); moveTo(9f, 6.5f); lineTo(9f, 4f); lineTo(15f, 4f); lineTo(15f, 6.5f)
        moveTo(6f, 6.5f); lineTo(7f, 20.5f); lineTo(17f, 20.5f); lineTo(18f, 6.5f); moveTo(10f, 10.5f); lineTo(10f, 16.5f)
        moveTo(14f, 10.5f); lineTo(14f, 16.5f)
    }
    val Edit = icon("edit") { moveTo(4f, 20f); lineTo(4.5f, 16f); lineTo(16f, 4.5f); lineTo(19.5f, 8f); lineTo(8f, 19.5f); close(); moveTo(13.5f, 7f); lineTo(17f, 10.5f) }
    val Plus = icon("plus") { moveTo(12f, 5f); lineTo(12f, 19f); moveTo(5f, 12f); lineTo(19f, 12f) }
    val Check = icon("check") { moveTo(5f, 12.5f); lineTo(10f, 17.5f); lineTo(19f, 7f) }
    val Close = icon("close") { moveTo(6f, 6f); lineTo(18f, 18f); moveTo(18f, 6f); lineTo(6f, 18f) }
    val Home = icon("home") { moveTo(4f, 11f); lineTo(12f, 4f); lineTo(20f, 11f); moveTo(6f, 9.5f); lineTo(6f, 20f); lineTo(18f, 20f); lineTo(18f, 9.5f) }
    val Save = icon("save") { moveTo(5f, 4f); lineTo(16f, 4f); lineTo(20f, 8f); lineTo(20f, 20f); lineTo(5f, 20f); close(); rect(8f, 13f, 16f, 20f); moveTo(8f, 4f); lineTo(8f, 8f); lineTo(14f, 8f) }
    val Info = icon("info") { circle(12f, 12f, 8.5f); moveTo(12f, 11f); lineTo(12f, 16.5f); moveTo(12f, 7.6f); lineTo(12f, 7.8f) }
    val Settings = icon("settings") { circle(12f, 12f, 3f); circle(12f, 12f, 8f); moveTo(12f, 2.5f); lineTo(12f, 4f); moveTo(12f, 20f); lineTo(12f, 21.5f); moveTo(2.5f, 12f); lineTo(4f, 12f); moveTo(20f, 12f); lineTo(21.5f, 12f) }
    val SelectAll = icon("selall") { rect(4f, 4f, 20f, 20f); moveTo(8f, 12f); lineTo(11f, 15f); lineTo(16f, 9f) }
    val Invert = icon("invert") { rect(4f, 4f, 20f, 20f); moveTo(4f, 20f); lineTo(20f, 4f) }
    val Swap = icon("swap") { moveTo(4f, 8f); lineTo(19f, 8f); moveTo(15f, 4f); lineTo(19f, 8f); lineTo(15f, 12f); moveTo(20f, 16f); lineTo(5f, 16f); moveTo(9f, 12f); lineTo(5f, 16f); lineTo(9f, 20f) }
    val Extract = icon("extract") { moveTo(12f, 4f); lineTo(12f, 15f); moveTo(7.5f, 10.5f); lineTo(12f, 15f); lineTo(16.5f, 10.5f); moveTo(4f, 15f); lineTo(4f, 20f); lineTo(20f, 20f); lineTo(20f, 15f) }
    val Java = icon("java") { moveTo(9f, 18f); arcTo(5f, 2f, 0f, false, false, 15f, 18f); moveTo(7f, 21f); lineTo(17f, 21f); moveTo(11f, 3f); arcTo(3f, 3f, 0f, false, false, 11f, 9f); arcTo(3f, 3f, 0f, false, true, 11f, 15f); moveTo(14.5f, 6f); arcTo(2.5f, 2.5f, 0f, false, false, 14.5f, 11f) }
    val Wrap = icon("wrap") { moveTo(4f, 6f); lineTo(20f, 6f); moveTo(4f, 12f); lineTo(17f, 12f); arcTo(3f, 3f, 0f, false, true, 17f, 18f); lineTo(12f, 18f); moveTo(14f, 16f); lineTo(12f, 18f); lineTo(14f, 20f); moveTo(4f, 18f); lineTo(8f, 18f) }
    val Undo = icon("undo") { moveTo(8f, 5f); lineTo(4f, 9f); lineTo(8f, 13f); moveTo(4f, 9f); lineTo(14f, 9f); arcTo(5.5f, 5.5f, 0f, false, true, 14f, 20f); lineTo(9f, 20f) }
    val Redo = icon("redo") { moveTo(16f, 5f); lineTo(20f, 9f); lineTo(16f, 13f); moveTo(20f, 9f); lineTo(10f, 9f); arcTo(5.5f, 5.5f, 0f, false, false, 10f, 20f); lineTo(15f, 20f) }
    val Pane = icon("pane") { rect(3.5f, 5f, 20.5f, 19f); moveTo(12f, 5f); lineTo(12f, 19f) }
    val Video = icon("video") {
        rect(3.5f, 5.5f, 20.5f, 18.5f)
        moveTo(10f, 9f); lineTo(15f, 12f); lineTo(10f, 15f); close()
    }
    val Audio = icon("audio") {
        moveTo(9f, 17.5f); lineTo(9f, 5.5f); lineTo(19f, 3.5f); lineTo(19f, 15.5f); moveTo(9f, 9f); lineTo(19f, 7f)
        circle(7f, 17.5f, 2f); circle(17f, 15.5f, 2f)
    }
    val Pdf = icon("pdf") {
        moveTo(6f, 3f); lineTo(14f, 3f); lineTo(19f, 8f); lineTo(19f, 21f); lineTo(6f, 21f); close()
        moveTo(14f, 3f); lineTo(14f, 8f); lineTo(19f, 8f)
        moveTo(9f, 17.5f); lineTo(9f, 11.5f); lineTo(11f, 11.5f); arcTo(1.5f, 1.5f, 0f, false, true, 11f, 14.5f); lineTo(9f, 14.5f)
        moveTo(14f, 11.5f); lineTo(14f, 17.5f); moveTo(14f, 11.5f); lineTo(16.5f, 11.5f); moveTo(14f, 14.5f); lineTo(16f, 14.5f)
    }
    val Html = icon("html") {
        circle(12f, 12f, 8.5f)
        moveTo(3.5f, 12f); lineTo(20.5f, 12f)
        moveTo(12f, 3.5f); arcTo(4f, 8.5f, 0f, false, true, 12f, 20.5f); arcTo(4f, 8.5f, 0f, false, true, 12f, 3.5f)
    }
    val Font = icon("font") {
        moveTo(5f, 20f); lineTo(12f, 4f); lineTo(19f, 20f); moveTo(8f, 14f); lineTo(16f, 14f)
    }
    val Lib = icon("lib") {
        rect(7f, 7f, 17f, 17f)
        moveTo(10f, 7f); lineTo(10f, 4f); moveTo(14f, 7f); lineTo(14f, 4f)
        moveTo(10f, 17f); lineTo(10f, 20f); moveTo(14f, 17f); lineTo(14f, 20f)
        moveTo(7f, 10f); lineTo(4f, 10f); moveTo(7f, 14f); lineTo(4f, 14f)
        moveTo(17f, 10f); lineTo(20f, 10f); moveTo(17f, 14f); lineTo(20f, 14f)
    }
    val Apps = icon("apps") {
        rect(4f, 4f, 10.5f, 10.5f); rect(13.5f, 4f, 20f, 10.5f); rect(4f, 13.5f, 10.5f, 20f); rect(13.5f, 13.5f, 20f, 20f)
    }
    private fun PathBuilder.page() {
        moveTo(6f, 3f); lineTo(14f, 3f); lineTo(19f, 8f); lineTo(19f, 21f); lineTo(6f, 21f); close()
        moveTo(14f, 3f); lineTo(14f, 8f); lineTo(19f, 8f)
    }
    val Doc = icon("doc") { page(); moveTo(8.5f, 11.5f); lineTo(10f, 17.5f); lineTo(12.5f, 13f); lineTo(15f, 17.5f); lineTo(16.5f, 11.5f) }
    val Slides = icon("slides") { page(); rect(8.5f, 11f, 16.5f, 17f); moveTo(10.5f, 13.5f); lineTo(14.5f, 13.5f) }
    val Sheet = icon("sheet") { page(); rect(8.5f, 11f, 16.5f, 18f); moveTo(8.5f, 14.5f); lineTo(16.5f, 14.5f); moveTo(12.5f, 11f); lineTo(12.5f, 18f) }
    val Book = icon("book") {
        moveTo(12f, 6.5f); arcTo(9f, 9f, 0f, false, false, 3.5f, 5f); lineTo(3.5f, 18.5f); arcTo(9f, 9f, 0f, false, true, 12f, 20f)
        arcTo(9f, 9f, 0f, false, true, 20.5f, 18.5f); lineTo(20.5f, 5f); arcTo(9f, 9f, 0f, false, false, 12f, 6.5f); close(); moveTo(12f, 6.5f); lineTo(12f, 20f)
    }
    val List = icon("list") { moveTo(9f, 6f); lineTo(20f, 6f); moveTo(9f, 12f); lineTo(20f, 12f); moveTo(9f, 18f); lineTo(20f, 18f); circle(5f, 6f, 0.6f); circle(5f, 12f, 0.6f); circle(5f, 18f, 0.6f) }
    val Code = icon("code") { moveTo(8f, 7f); lineTo(3.5f, 12f); lineTo(8f, 17f); moveTo(16f, 7f); lineTo(20.5f, 12f); lineTo(16f, 17f); moveTo(13.5f, 5f); lineTo(10.5f, 19f) }
    val Play = icon("play") { moveTo(7f, 4.5f); lineTo(19f, 12f); lineTo(7f, 19.5f); close() }
    val Text = icon("textsize") { moveTo(3f, 19f); lineTo(8f, 6f); lineTo(13f, 19f); moveTo(5f, 14.5f); lineTo(11f, 14.5f); moveTo(14f, 19f); lineTo(17.5f, 10f); lineTo(21f, 19f); moveTo(15.3f, 16f); lineTo(19.7f, 16f) }
    val Sun = icon("sun") { circle(12f, 12f, 4f); moveTo(12f, 2.5f); lineTo(12f, 4.5f); moveTo(12f, 19.5f); lineTo(12f, 21.5f); moveTo(2.5f, 12f); lineTo(4.5f, 12f); moveTo(19.5f, 12f); lineTo(21.5f, 12f) }
    val Open = icon("open") { moveTo(14f, 4f); lineTo(20f, 4f); lineTo(20f, 10f); moveTo(20f, 4f); lineTo(11f, 13f); moveTo(18f, 14f); lineTo(18f, 20f); lineTo(4f, 20f); lineTo(4f, 6f); lineTo(10f, 6f) }
    val ZoomIn = icon("zoomin") { circle(10.5f, 10.5f, 6.5f); moveTo(15.5f, 15.5f); lineTo(20.5f, 20.5f); moveTo(8f, 10.5f); lineTo(13f, 10.5f); moveTo(10.5f, 8f); lineTo(10.5f, 13f) }
    val Refresh = icon("refresh") { moveTo(19.5f, 12f); arcTo(7.5f, 7.5f, 0f, true, true, 17.3f, 6.7f); moveTo(19f, 3.5f); lineTo(19f, 8f); lineTo(14.5f, 8f) }
    val Grid = icon("grid") { rect(4f, 4f, 20f, 20f); moveTo(4f, 9.5f); lineTo(20f, 9.5f); moveTo(4f, 15f); lineTo(20f, 15f); moveTo(10f, 4f); lineTo(10f, 20f) }
    val Prev = icon("prev") { moveTo(15f, 5f); lineTo(8f, 12f); lineTo(15f, 19f) }
    val Moon = icon("moon") { moveTo(20f, 14.5f); arcTo(8.5f, 8.5f, 0f, true, true, 9.5f, 4f); arcTo(6.8f, 6.8f, 0f, false, false, 20f, 14.5f); close() }
    val Auto = icon("auto") { circle(12f, 12f, 8.5f); moveTo(12f, 3.5f); lineTo(12f, 20.5f); moveTo(12f, 3.5f); arcTo(8.5f, 8.5f, 0f, false, true, 12f, 20.5f) }
    val Palette = icon("palette") { moveTo(12f, 3.5f); arcTo(8.5f, 8.5f, 0f, true, false, 12f, 20.5f); curveTo(13.5f, 20.5f, 13.8f, 19f, 13f, 18f); curveTo(12.2f, 17f, 12.8f, 15.5f, 14.2f, 15.5f); lineTo(16f, 15.5f); curveTo(18.5f, 15.5f, 20.5f, 13.8f, 20.5f, 11.5f); curveTo(20.5f, 7f, 16.7f, 3.5f, 12f, 3.5f); close(); circle(8f, 11f, 1f); circle(11f, 7.5f, 1f); circle(15.5f, 8f, 1f) }
    val Download = icon("download") { moveTo(12f, 4f); lineTo(12f, 15f); moveTo(7.5f, 10.5f); lineTo(12f, 15f); lineTo(16.5f, 10.5f); moveTo(4.5f, 19.5f); lineTo(19.5f, 19.5f) }
    val Upload = icon("upload") { moveTo(12f, 15f); lineTo(12f, 4f); moveTo(7.5f, 8.5f); lineTo(12f, 4f); lineTo(16.5f, 8.5f); moveTo(4.5f, 19.5f); lineTo(19.5f, 19.5f) }
    val Terminal = icon("terminal") { rect(3.5f, 5f, 20.5f, 19f); moveTo(7f, 9.5f); lineTo(10f, 12f); lineTo(7f, 14.5f); moveTo(12f, 15f); lineTo(16.5f, 15f) }
    val Globe = icon("globe") { circle(12f, 12f, 8.5f); moveTo(3.5f, 12f); lineTo(20.5f, 12f); moveTo(12f, 3.5f); curveTo(8.5f, 8f, 8.5f, 16f, 12f, 20.5f); moveTo(12f, 3.5f); curveTo(15.5f, 8f, 15.5f, 16f, 12f, 20.5f) }
    val Puzzle = icon("puzzle") { moveTo(5f, 8f); lineTo(9f, 8f); arcTo(2f, 2f, 0f, true, true, 13f, 8f); lineTo(17f, 8f); lineTo(17f, 12f); arcTo(2f, 2f, 0f, true, true, 17f, 16f); lineTo(17f, 20f); lineTo(5f, 20f); close() }
    val Eye = icon("eye") { moveTo(2.5f, 12f); curveTo(5f, 7f, 8.5f, 5.5f, 12f, 5.5f); curveTo(15.5f, 5.5f, 19f, 7f, 21.5f, 12f); curveTo(19f, 17f, 15.5f, 18.5f, 12f, 18.5f); curveTo(8.5f, 18.5f, 5f, 17f, 2.5f, 12f); close(); circle(12f, 12f, 3f) }
    val Share = icon("share") { circle(6f, 12f, 2.3f); circle(18f, 6f, 2.3f); circle(18f, 18f, 2.3f); moveTo(8f, 11f); lineTo(16f, 7f); moveTo(8f, 13f); lineTo(16f, 17f) }
    val Cpu = icon("cpu") { rect(7f, 7f, 17f, 17f); rect(10f, 10f, 14f, 14f); moveTo(10f, 3.5f); lineTo(10f, 7f); moveTo(14f, 3.5f); lineTo(14f, 7f); moveTo(10f, 17f); lineTo(10f, 20.5f); moveTo(14f, 17f); lineTo(14f, 20.5f); moveTo(3.5f, 10f); lineTo(7f, 10f); moveTo(3.5f, 14f); lineTo(7f, 14f); moveTo(17f, 10f); lineTo(20.5f, 10f); moveTo(17f, 14f); lineTo(20.5f, 14f) }
    val Link = icon("link") { moveTo(10f, 14f); lineTo(14f, 10f); moveTo(11f, 7f); lineTo(13f, 5f); arcTo(3.5f, 3.5f, 0f, false, true, 19f, 11f); lineTo(17f, 13f); moveTo(13f, 17f); lineTo(11f, 19f); arcTo(3.5f, 3.5f, 0f, false, true, 5f, 13f); lineTo(7f, 11f) }
    val Tool = icon("tool") { moveTo(14.5f, 5f); arcTo(4f, 4f, 0f, false, false, 19f, 9.5f); lineTo(17f, 9.5f); lineTo(14.5f, 7f); close(); moveTo(15f, 9f); lineTo(5f, 19f); moveTo(14.5f, 5f); arcTo(4f, 4f, 0f, false, false, 15f, 9f) }
    val Heart = icon("heart") { moveTo(12f, 20f); curveTo(5f, 15f, 3f, 11.5f, 3f, 8.5f); arcTo(4.5f, 4.5f, 0f, false, true, 12f, 6.5f); arcTo(4.5f, 4.5f, 0f, false, true, 21f, 8.5f); curveTo(21f, 11.5f, 19f, 15f, 12f, 20f); close() }
    val Sort = icon("sort") { moveTo(7f, 4f); lineTo(7f, 20f); moveTo(4f, 17f); lineTo(7f, 20f); lineTo(10f, 17f); moveTo(13f, 6f); lineTo(20f, 6f); moveTo(13f, 11f); lineTo(18f, 11f); moveTo(13f, 16f); lineTo(16f, 16f) }
    val Pie = icon("pie") { moveTo(12f, 3.5f); arcTo(8.5f, 8.5f, 0f, true, false, 20.5f, 12f); lineTo(12f, 12f); close(); moveTo(14.5f, 3.8f); lineTo(14.5f, 9.5f); lineTo(20.2f, 9.5f); arcTo(8.5f, 8.5f, 0f, false, false, 14.5f, 3.8f) }
    val Wifi = icon("wifi") { moveTo(3f, 9f); curveTo(8f, 4.5f, 16f, 4.5f, 21f, 9f); moveTo(6f, 12.5f); curveTo(9.5f, 9.5f, 14.5f, 9.5f, 18f, 12.5f); moveTo(9f, 16f); curveTo(10.8f, 14.6f, 13.2f, 14.6f, 15f, 16f); circle(12f, 19f, 0.8f) }
    val Exit = icon("exit") { moveTo(14f, 4f); lineTo(5f, 4f); lineTo(5f, 20f); lineTo(14f, 20f); moveTo(10f, 12f); lineTo(20f, 12f); moveTo(16.5f, 8.5f); lineTo(20f, 12f); lineTo(16.5f, 15.5f) }
    val Star = icon("star") { moveTo(12f, 3.5f); lineTo(14.6f, 9f); lineTo(20.5f, 9.6f); lineTo(16f, 13.5f); lineTo(17.3f, 19.5f); lineTo(12f, 16.4f); lineTo(6.7f, 19.5f); lineTo(8f, 13.5f); lineTo(3.5f, 9.6f); lineTo(9.4f, 9f); close() }
    val Update = icon("update") { moveTo(4.5f, 12f); arcTo(7.5f, 7.5f, 0f, false, true, 18f, 7.5f); moveTo(18.5f, 3.5f); lineTo(18.5f, 8f); lineTo(14f, 8f); moveTo(19.5f, 12f); arcTo(7.5f, 7.5f, 0f, false, true, 6f, 16.5f); moveTo(5.5f, 20.5f); lineTo(5.5f, 16f); lineTo(10f, 16f) }
    val Lock = icon("lock") { rect(5f, 10.5f, 19f, 20f); moveTo(8f, 10.5f); lineTo(8f, 7.5f); arcTo(4f, 4f, 0f, false, true, 16f, 7.5f); lineTo(16f, 10.5f) }
    val Receive = icon("receive") { rect(4f, 14f, 20f, 20f); moveTo(12f, 3.5f); lineTo(12f, 12f); moveTo(8.5f, 8.5f); lineTo(12f, 12f); lineTo(15.5f, 8.5f) }
    val Dot = icon("dot") { circle(12f, 12f, 1.5f) }
}
