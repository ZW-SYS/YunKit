package io.github.zwsys.yunkit.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.zwsys.yunkit.MainActivity
import io.github.zwsys.yunkit.docs.Block
import io.github.zwsys.yunkit.docs.DocModel
import io.github.zwsys.yunkit.docs.Pptx
import io.github.zwsys.yunkit.docs.Run
import io.github.zwsys.yunkit.docs.Sheets
import io.github.zwsys.yunkit.fs.FileOps
import io.github.zwsys.yunkit.ui.C
import io.github.zwsys.yunkit.ui.Centered
import io.github.zwsys.yunkit.ui.CompactBar
import io.github.zwsys.yunkit.ui.Ic
import io.github.zwsys.yunkit.ui.IconBtn
import io.github.zwsys.yunkit.ui.Loading
import io.github.zwsys.yunkit.ui.Motion
import io.github.zwsys.yunkit.ui.Nav
import io.github.zwsys.yunkit.ui.Screen
import io.github.zwsys.yunkit.ui.Ui
import io.github.zwsys.yunkit.ui.ZoomBadge
import io.github.zwsys.yunkit.ui.appearIn
import io.github.zwsys.yunkit.ui.io
import io.github.zwsys.yunkit.ui.pinchZoom
import io.github.zwsys.yunkit.ui.pressScale
import kotlinx.coroutines.launch
import java.io.File

private val PaperDesk @Composable get() = if (C.Bg.luminance() < 0.3f) Color(0xFF1B1C1E) else Color(0xFFE9EBEE)
private val Ink = Color(0xFF1F2328)

/** Shared "open elsewhere / as text" overflow for document viewers. */
private fun docMore(f: File, name: String, extra: List<Pair<String, () -> Unit>> = emptyList()) {
    val opts = extra.map { it.first } + listOf("用其他应用打开", "作为文本打开", "在文件管理中定位")
    Ui.choose(name, opts) { i ->
        when {
            i < extra.size -> extra[i].second()
            opts[i] == "用其他应用打开" -> MainActivity.openExternal(f)
            opts[i] == "作为文本打开" -> Nav.push(TextEditorScreen.forFile(f, name, f.parent, readOnly = true))
            else -> FileManagerScreen.locate(f)
        }
    }
}

/** Bitmap from bytes, downsampled to at most [max] px on the long side; null for formats Android can't decode (EMF/WMF/TIFF). */
fun decodeSampled(b: ByteArray, max: Int = 1600): Bitmap? {
    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(b, 0, b.size, o)
    if (o.outWidth <= 0) return null
    var s = 1
    while (o.outWidth / s > max || o.outHeight / s > max) s *= 2
    return BitmapFactory.decodeByteArray(b, 0, b.size, BitmapFactory.Options().apply { inSampleSize = s })
}

@Composable
private fun LazyImage(load: () -> ByteArray?, modifier: Modifier, contentScale: ContentScale = ContentScale.Fit, placeholder: Boolean = true) {
    var bmp by remember { mutableStateOf<Bitmap?>(null) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { val b = io { try { load()?.let { decodeSampled(it) } } catch (_: Throwable) { null } }; if (b == null) failed = true else bmp = b }
    val a by animateFloatAsState(if (bmp != null) 1f else 0f, label = "img")
    val b = bmp
    if (b != null) Image(b.asImageBitmap(), null, contentScale = contentScale, modifier = modifier.graphicsLayer { alpha = a })
    else if (placeholder) Box(modifier.background(Color(0x14000000)), contentAlignment = Alignment.Center) {
        Text(if (failed) "图片（格式不支持预览）" else "", fontSize = 11.sp, color = Color(0xFF8A8F98))
    }
}

// ================================================================================================
// Word / ODT / RTF / DOC
// ================================================================================================

class DocScreen(private val f: File, private val name: String, private val load: suspend () -> DocModel) : Screen() {
    private var doc by mutableStateOf<DocModel?>(null)
    private var err by mutableStateOf<String?>(null)
    private var zoom by mutableFloatStateOf(1f)
    private val list = androidx.compose.foundation.lazy.LazyListState()

    @Composable
    override fun Content() {
        LaunchedEffect(Unit) { if (doc == null && err == null) try { doc = io { load() } } catch (e: Throwable) { err = Ui.errText(e) } }
        val d = doc
        Column(Modifier.fillMaxSize().background(PaperDesk)) {
            CompactBar(name, d?.let { "${it.info} · ${it.textLength} 字 · ${FileOps.size(f.length())}" } ?: FileOps.size(f.length())) {
                IconBtn(Ic.ZoomIn, "缩放", { zoom = if (zoom < 1.4f) 1.5f else if (zoom < 1.9f) 2f else 1f })
                IconBtn(Ic.More, "更多", { docMore(f, name, listOf("复制全部文字" to { d?.let { m -> copyToClipboard(plain(m)); Ui.toast("已复制") } })) })
            }
            Box(Modifier.fillMaxSize()) {
                when {
                    err != null -> Centered("无法打开文档", err)
                    d == null -> Loading("正在解析文档…")
                    else -> Pages(d)
                }
                ZoomBadge(zoom, Modifier.align(Alignment.Center))
            }
        }
    }

    private fun plain(m: DocModel): String = buildString {
        fun b(x: Block) { when (x) { is Block.Para -> appendLine(x.plain); is Block.Table -> x.rows.forEach { r -> appendLine(r.joinToString("\t") { c -> c.filterIsInstance<Block.Para>().joinToString(" ") { it.plain } }) }; else -> {} } }
        m.blocks.forEach { b(it) }
    }

    @Composable
    private fun Pages(d: DocModel) {
        // Paper: white sheets with soft shadows; page breaks open a gap between sheets.
        val groups = remember(d) {
            val out = ArrayList<MutableList<Block>>(); var cur = ArrayList<Block>()
            for (b in d.blocks) { if (b === Block.PageBreak) { if (cur.isNotEmpty()) out += cur; cur = ArrayList() } else cur += b }
            if (cur.isNotEmpty() || out.isEmpty()) out += cur
            out
        }
        LazyColumn(state = list, modifier = Modifier.fillMaxSize().pinchZoom { z -> zoom = (zoom * z).coerceIn(0.6f, 3f) },
            contentPadding = PaddingValues(vertical = 14.dp)) {
            if (d.note != null) item { Text(d.note, fontSize = 12.sp, color = C.Text3, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) }
            groups.forEachIndexed { gi, g ->
                item(key = "top$gi") { Box(Modifier.padding(horizontal = 12.dp).fillMaxWidth().height(26.dp).background(Color.White, RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp))) }
                itemsIndexed(g) { _, b ->
                    Box(Modifier.padding(horizontal = 12.dp).fillMaxWidth().background(Color.White).padding(horizontal = 22.dp, vertical = 2.dp)) { BlockView(b, zoom) }
                }
                item(key = "bot$gi") {
                    Column {
                        Box(Modifier.padding(horizontal = 12.dp).fillMaxWidth().height(30.dp).background(Color.White, RoundedCornerShape(bottomStart = 6.dp, bottomEnd = 6.dp)))
                        if (groups.size > 1) Text("${gi + 1} / ${groups.size}", fontSize = 10.sp, color = C.Text3, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp))
                        else Spacer(Modifier.height(12.dp))
                    }
                }
            }
        }
    }
}

private fun runsText(runs: List<Run>, base: Float, zoom: Float, headingBold: Boolean): AnnotatedString = buildAnnotatedString {
    for (r in runs) {
        withStyle(SpanStyle(
            fontWeight = if (r.bold || headingBold) FontWeight.Bold else null,
            fontStyle = if (r.italic) FontStyle.Italic else null,
            textDecoration = when { r.underline && r.strike -> TextDecoration.combine(listOf(TextDecoration.Underline, TextDecoration.LineThrough)); r.underline -> TextDecoration.Underline; r.strike -> TextDecoration.LineThrough; else -> null },
            color = r.color?.let { c -> Color(c).let { if (it.luminance() > 0.92f) Ink else it } } ?: Color.Unspecified,
            fontSize = r.size?.let { (it * 1.08f * zoom).coerceIn(6f, 120f).sp } ?: (base * zoom).sp,
            background = r.highlight?.let { Color(it).copy(alpha = 0.55f) } ?: Color.Unspecified,
            baselineShift = when { r.sup -> BaselineShift.Superscript; r.sub -> BaselineShift.Subscript; else -> null },
        )) { append(r.text) }
    }
}

@Composable
private fun BlockView(b: Block, zoom: Float, compact: Boolean = false) {
    when (b) {
        is Block.Para -> {
            val base = when (b.heading) { -1 -> 24f; 1 -> 21f; 2 -> 18.5f; 3 -> 16.5f; 0 -> if (compact) 13f else 15f; else -> 15.5f }
            val txt = runsText(b.runs, base, zoom, b.heading != 0)
            val align = when (b.align) { 1 -> TextAlign.Center; 2 -> TextAlign.End; 3 -> TextAlign.Justify; else -> TextAlign.Start }
            Row(Modifier.fillMaxWidth().padding(start = (b.indent * 0.55f * zoom).coerceAtMost(120f).dp,
                top = if (b.heading != 0) (10 * zoom).dp else if (compact) 0.dp else (3 * zoom).dp, bottom = if (b.heading != 0) (4 * zoom).dp else (3 * zoom).dp)) {
                if (b.bullet != null) Text(b.bullet + " ", fontSize = (base * zoom).sp, color = Ink)
                SelectionContainer {
                    Text(if (txt.isEmpty()) AnnotatedString(" ") else txt, color = Ink, textAlign = align, lineHeight = (base * zoom * 1.65f).sp,
                        style = androidx.compose.ui.text.TextStyle(textIndent = if (b.firstLine != 0f && b.bullet == null) TextIndent(firstLine = (b.firstLine.coerceAtLeast(0f) * zoom).sp) else null))
                }
            }
        }
        is Block.Table -> {
            Box(Modifier.fillMaxWidth().padding(vertical = (6 * zoom).dp).horizontalScroll(rememberScrollState())) {
                Column(Modifier.border(0.8.dp, Color(0xFFB8BCC2))) {
                    b.rows.forEachIndexed { ri, row ->
                        Row(Modifier.height(IntrinsicSize.Min).background(if (ri == 0) Color(0xFFF3F4F6) else Color.White)) {
                            row.forEach { cell ->
                                Column(Modifier.widthIn(min = (64 * zoom).dp, max = (240 * zoom).dp).fillMaxHeight().border(0.4.dp, Color(0xFFD0D4D9)).padding((6 * zoom).dp)) {
                                    cell.forEach { BlockView(it, zoom, compact = true) }
                                }
                            }
                        }
                    }
                }
            }
        }
        is Block.Image -> {
            val wdp = if (b.widthPt > 0) (b.widthPt * 1.25f * zoom).dp else 320.dp
            Box(Modifier.fillMaxWidth().padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
                LazyImage(b.load, Modifier.widthIn(max = wdp).fillMaxWidth().let { if (b.widthPt > 0 && b.heightPt > 0) it.aspectRatio(b.widthPt / b.heightPt) else it.height(180.dp) }.clip(RoundedCornerShape(4.dp)))
            }
        }
        Block.PageBreak -> {}
    }
}

// ================================================================================================
// PowerPoint
// ================================================================================================

class SlidesScreen(private val f: File, private val name: String, private val load: suspend () -> Pptx.Deck, private val note: String? = null) : Screen() {
    private var deck by mutableStateOf<Pptx.Deck?>(null)
    private var err by mutableStateOf<String?>(null)
    private var present by mutableStateOf<Int?>(null)
    private var lastPresent = 0

    override fun onBack(): Boolean { if (present != null) { present = null; return true }; return false }

    @Composable
    override fun Content() {
        LaunchedEffect(Unit) { if (deck == null && err == null) try { deck = io { load() } } catch (e: Throwable) { err = Ui.errText(e) } }
        val d = deck
        Box(Modifier.fillMaxSize().background(PaperDesk)) {
            Column(Modifier.fillMaxSize()) {
                CompactBar(name, d?.let { "${it.slides.size} 张幻灯片 · ${FileOps.size(f.length())}" } ?: FileOps.size(f.length())) {
                    IconBtn(Ic.Play, "放映", { if (d != null && d.slides.isNotEmpty()) present = 0 })
                    IconBtn(Ic.More, "更多", { docMore(f, name) })
                }
                when {
                    err != null -> Centered("无法打开演示文稿", err)
                    d == null -> Loading("正在解析幻灯片…")
                    d.slides.isEmpty() -> Centered("没有幻灯片")
                    else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        if (note != null) item { Text(note, fontSize = 12.sp, color = C.Text3) }
                        itemsIndexed(d.slides) { i, s ->
                            Column(Modifier.appearIn(i)) {
                                Text("${i + 1}", fontSize = 12.sp, color = C.Text3, modifier = Modifier.padding(start = 2.dp, bottom = 4.dp))
                                Box(Modifier.fillMaxWidth().pressScale(0.98f).shadow(4.dp, RoundedCornerShape(8.dp)).clip(RoundedCornerShape(8.dp)).clickable { present = i }) {
                                    SlideView(d, s)
                                }
                                if (s.notes != null) Text("备注：" + s.notes, fontSize = 12.sp, color = C.Text2, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                            }
                        }
                    }
                }
            }
            val p = present
            if (p != null) lastPresent = p
            AnimatedVisibility(p != null, enter = fadeIn() + scaleIn(Motion.soft(), initialScale = 0.85f), exit = fadeOut() + scaleOut(targetScale = 0.9f)) {
                if (d != null) Presenter(d, lastPresent)
            }
        }
    }

    @OptIn(ExperimentalFoundationApi::class)
    @Composable
    private fun Presenter(d: Pptx.Deck, start: Int) {
        val ps = rememberPagerState(initialPage = start) { d.slides.size }
        var chrome by remember { mutableStateOf(true) }
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            HorizontalPager(ps, Modifier.fillMaxSize()) { i ->
                Box(Modifier.fillMaxSize().clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) { chrome = !chrome }, contentAlignment = Alignment.Center) {
                    val pageOffset = (ps.currentPage - i) + ps.currentPageOffsetFraction
                    Box(Modifier.fillMaxWidth().graphicsLayer {
                        val s = 1f - 0.08f * kotlin.math.abs(pageOffset).coerceIn(0f, 1f); scaleX = s; scaleY = s
                        alpha = 1f - 0.4f * kotlin.math.abs(pageOffset).coerceIn(0f, 1f)
                    }) { SlideView(d, d.slides[i]) }
                }
            }
            AnimatedVisibility(chrome, modifier = Modifier.align(Alignment.TopStart), enter = fadeIn(), exit = fadeOut()) {
                Row(Modifier.fillMaxWidth().background(Color.Black.copy(alpha = 0.45f)).padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconBtn(Ic.Close, "退出放映", { present = null }, tint = Color.White)
                    Text("${ps.currentPage + 1} / ${d.slides.size}", color = Color.White, fontSize = 14.sp, modifier = Modifier.weight(1f))
                }
            }
            val notes = d.slides.getOrNull(ps.currentPage)?.notes
            AnimatedVisibility(chrome && notes != null, modifier = Modifier.align(Alignment.BottomCenter), enter = fadeIn(), exit = fadeOut()) {
                Text(notes ?: "", color = Color.White, fontSize = 13.sp, maxLines = 6, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth().background(Color.Black.copy(alpha = 0.55f)).padding(14.dp))
            }
        }
    }
}

@Composable
fun SlideView(d: Pptx.Deck, s: Pptx.Slide) {
    BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(d.cx.toFloat() / d.cy.coerceAtLeast(1)).background(s.bg?.let { Color(it) } ?: Color.White).clip(RectangleShape)) {
        val density = LocalDensity.current
        val pxPerEmu = with(density) { maxWidth.toPx() } / d.cx.toFloat()
        val darkBg = (s.bg?.let { Color(it).luminance() } ?: 1f) < 0.4f
        for (sh in s.shapes) {
            val x = (sh.x * pxPerEmu).toInt(); val y = (sh.y * pxPerEmu).toInt()
            val w = with(density) { (sh.w * pxPerEmu).toDp() }; val h = with(density) { (sh.h * pxPerEmu).toDp() }
            val shape = if (sh.ellipse) CircleShape else RectangleShape
            Box(Modifier.offset { IntOffset(x, y) }.size(w, h).graphicsLayer { rotationZ = sh.rot }
                .let { m -> sh.fill?.let { m.background(Color(it), shape) } ?: m }
                .let { m -> sh.line?.let { m.border(0.6.dp, Color(it), shape) } ?: m }) {
                val img = sh.image
                if (img != null) LazyImage(img, Modifier.fillMaxSize(), ContentScale.FillBounds, placeholder = false)
                if (sh.paras.isNotEmpty()) {
                    val fillDark = sh.fill?.let { Color(it).luminance() < 0.4f } ?: darkBg
                    val defColor = if (fillDark) Color.White else Ink
                    Column(Modifier.fillMaxSize().padding(horizontal = with(density) { (91440 * pxPerEmu).toDp() }, vertical = with(density) { (45720 * pxPerEmu).toDp() }),
                        verticalArrangement = when (sh.anchor) { 1 -> Arrangement.Center; 2 -> Arrangement.Bottom; else -> Arrangement.Top }) {
                        for (p in sh.paras) {
                            val defPt = when { sh.isTitle -> 40f; else -> (28f - p.level * 4f).coerceAtLeast(14f) }
                            val annotated = buildAnnotatedString {
                                if (p.bullet) append("•  ".padStart(3 + p.level * 2, ' '))
                                for (r in p.runs) {
                                    val pt = r.size ?: defPt
                                    withStyle(SpanStyle(fontSize = with(density) { (pt * 12700 * pxPerEmu).toSp() },
                                        fontWeight = if (r.bold || sh.isTitle) FontWeight.Bold else null, fontStyle = if (r.italic) FontStyle.Italic else null,
                                        textDecoration = if (r.underline) TextDecoration.Underline else null, color = r.color?.let { Color(it) } ?: defColor)) { append(r.text) }
                                }
                            }
                            val firstPt = p.runs.firstOrNull()?.size ?: defPt
                            Text(annotated, color = defColor, lineHeight = with(density) { (firstPt * 12700 * pxPerEmu * 1.2f).toSp() }, softWrap = true,
                                textAlign = when (p.align) { 1 -> TextAlign.Center; 2 -> TextAlign.End; 3 -> TextAlign.Justify; else -> TextAlign.Start }, modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            }
        }
    }
}

/** Old .ppt: we only have text per slide, laid out as title + bullets on a 4:3 white slide. */
fun legacyDeck(slides: List<List<String>>): Pptx.Deck {
    val cx = 9144000L; val cy = 6858000L
    return Pptx.Deck(cx, cy, slides.map { texts ->
        val shapes = ArrayList<Pptx.Shape>()
        val title = texts.firstOrNull()
        if (title != null) shapes += Pptx.Shape(457200, 274638, 8229600, 1143000, paras = listOf(Pptx.TPara(listOf(Pptx.TRun(title, 36f, true, false, false, null)), 0, false, 0)), anchor = 1, isTitle = true)
        val body = texts.drop(1).flatMap { it.split('\n') }.filter { it.isNotBlank() }
        if (body.isNotEmpty()) shapes += Pptx.Shape(457200, 1600200, 8229600, 4525963,
            paras = body.map { Pptx.TPara(listOf(Pptx.TRun(it, if (body.size > 8) 16f else 22f, false, false, false, null)), 0, true, 0) })
        Pptx.Slide(shapes, null, null)
    })
}

// ================================================================================================
// Spreadsheets
// ================================================================================================

class SheetScreen(private val f: File, private val name: String, private val load: suspend () -> List<Sheets.Sheet>) : Screen() {
    private var sheets by mutableStateOf<List<Sheets.Sheet>?>(null)
    private var err by mutableStateOf<String?>(null)
    private var cur by mutableIntStateOf(0)
    private var zoom by mutableFloatStateOf(1f)

    @Composable
    override fun Content() {
        LaunchedEffect(Unit) { if (sheets == null && err == null) try { sheets = io { load() } } catch (e: Throwable) { err = Ui.errText(e) } }
        val all = sheets
        Column(Modifier.fillMaxSize().background(C.Card)) {
            val s = all?.getOrNull(cur)
            CompactBar(name, s?.let { "${it.name} · ${it.rows.size} 行" + if (it.truncated) "（只显示前 ${Sheets.MAX_ROWS} 行 / ${Sheets.MAX_COLS} 列）" else "" } ?: FileOps.size(f.length())) {
                IconBtn(Ic.More, "更多", { docMore(f, name) })
            }
            when {
                err != null -> Centered("无法打开表格", err)
                all == null -> Loading("正在读取表格…")
                else -> {
                    if (all.size > 1) LazyRow(Modifier.fillMaxWidth().background(C.Bg), contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)) {
                        itemsIndexed(all) { i, sh ->
                            val on = i == cur
                            val bg by androidx.compose.animation.animateColorAsState(if (on) C.Blue else C.Fill, label = "tab")
                            Text(sh.name, fontSize = 13.sp, color = if (on) Color.White else C.Text2,
                                modifier = Modifier.padding(end = 8.dp).pressScale().clip(RoundedCornerShape(50)).background(bg).clickable { cur = i }.padding(horizontal = 14.dp, vertical = 6.dp))
                        }
                    }
                    androidx.compose.animation.AnimatedContent(cur, label = "sheet") { idx -> Grid(all[idx]) }
                }
            }
        }
    }

    @Composable
    private fun Grid(s: Sheets.Sheet) {
        if (s.rows.isEmpty()) { Centered("空工作表"); return }
        val cols = remember(s) { s.rows.maxOf { it.size }.coerceAtLeast(1) }
        val widths = remember(s) {
            IntArray(cols) { c -> s.rows.asSequence().take(300).map { r -> r.getOrNull(c)?.let { t -> t.sumOf { ch -> if (ch.code > 0x2E80) 2 else 1 } } ?: 0 }.maxOrNull() ?: 0 }
                .map { (it * 7 + 18).coerceIn(56, 240) }
        }
        val hs = rememberScrollState()
        val rowNumW = (s.rows.size.toString().length * 8 + 16).dp
        Box(Modifier.fillMaxSize().pinchZoom { z -> zoom = (zoom * z).coerceIn(0.5f, 2.5f) }) {
            LazyColumn(Modifier.fillMaxSize()) {
                stickyHeaderCompat {
                    Row(Modifier.background(C.Fill)) {
                        Box(Modifier.width(rowNumW * zoom).height((26 * zoom).dp))
                        Row(Modifier.horizontalScroll(hs)) {
                            for (c in 0 until cols) Text(Sheets.colName(c), fontSize = (11 * zoom).sp, color = C.Text3, textAlign = TextAlign.Center,
                                modifier = Modifier.width((widths[c] * zoom).dp).border(0.3.dp, C.Line).padding(vertical = (4 * zoom).dp))
                        }
                    }
                }
                itemsIndexed(s.rows) { ri, r ->
                    Row(Modifier.background(if (ri % 2 == 1) C.Fill.copy(alpha = 0.35f) else Color.Transparent)) {
                        Text("${ri + 1}", fontSize = (11 * zoom).sp, color = C.Text3, textAlign = TextAlign.Center,
                            modifier = Modifier.width(rowNumW * zoom).background(C.Fill).border(0.3.dp, C.Line).padding(vertical = (5 * zoom).dp))
                        Row(Modifier.horizontalScroll(hs)) {
                            for (c in 0 until cols) {
                                val t = r.getOrNull(c) ?: ""
                                val num = t.toDoubleOrNull() != null
                                Text(t, fontSize = (13 * zoom).sp, color = C.Text, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = if (num) TextAlign.End else TextAlign.Start,
                                    modifier = Modifier.width((widths[c] * zoom).dp).border(0.3.dp, C.Line)
                                        .clickable(enabled = t.isNotEmpty()) { Ui.message("${Sheets.colName(c)}${ri + 1}", t, "复制") { copyToClipboard(t); Ui.toast("已复制") } }
                                        .padding(horizontal = (6 * zoom).dp, vertical = (5 * zoom).dp))
                            }
                        }
                    }
                }
            }
            ZoomBadge(zoom, Modifier.align(Alignment.Center))
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
private fun androidx.compose.foundation.lazy.LazyListScope.stickyHeaderCompat(content: @Composable () -> Unit) = stickyHeader { content() }
