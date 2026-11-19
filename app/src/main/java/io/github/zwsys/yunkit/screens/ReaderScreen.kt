package io.github.zwsys.yunkit.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.zwsys.yunkit.MainActivity
import io.github.zwsys.yunkit.docs.Book
import io.github.zwsys.yunkit.fs.FileOps
import io.github.zwsys.yunkit.fs.Prefs
import io.github.zwsys.yunkit.ui.Centered
import io.github.zwsys.yunkit.ui.Ic
import io.github.zwsys.yunkit.ui.IconBtn
import io.github.zwsys.yunkit.ui.Loading
import io.github.zwsys.yunkit.ui.Motion
import io.github.zwsys.yunkit.ui.Nav
import io.github.zwsys.yunkit.ui.Screen
import io.github.zwsys.yunkit.ui.Ui
import io.github.zwsys.yunkit.ui.io
import io.github.zwsys.yunkit.ui.pinchZoom
import io.github.zwsys.yunkit.ui.pressScale
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Novel reader for TXT (chapter detection, encoding detection) and EPUB.
 * Tap the middle to show the menu, the left / right thirds to page; pinch to resize the text.
 * Position, font size, spacing and theme are remembered.
 */
class ReaderScreen(private val f: File, private val name: String, private val load: suspend () -> Book, private val onEdit: (() -> Unit)? = null) : Screen() {
    private class Theme(val name: String, val bg: Color, val fg: Color, val sub: Color, val panel: Color)
    private val themes = listOf(
        Theme("纸白", Color(0xFFF7F5F0), Color(0xFF262626), Color(0xFF8C8C8C), Color(0xFFFFFFFF)),
        Theme("羊皮", Color(0xFFF2E6CE), Color(0xFF3B2F22), Color(0xFF9A8565), Color(0xFFFBF3E2)),
        Theme("护眼", Color(0xFFCCE8CF), Color(0xFF1F3323), Color(0xFF5E7C63), Color(0xFFE3F3E5)),
        Theme("灰蓝", Color(0xFFDCE4EC), Color(0xFF1E2833), Color(0xFF6B7B8C), Color(0xFFEEF2F6)),
        Theme("夜间", Color(0xFF121212), Color(0xFF9A9A9A), Color(0xFF5C5C5C), Color(0xFF1F1F1F)),
    )

    private val key = "rd:" + f.path.hashCode()
    private var book by mutableStateOf<Book?>(null)
    private var err by mutableStateOf<String?>(null)
    /** Flattened rows: high 32 bits chapter, low 32 bits paragraph (-1 = chapter title). */
    private var rows: LongArray = LongArray(0)
    private var chapterRow: IntArray = IntArray(0)
    private var menu by mutableStateOf(false)
    private var panel by mutableStateOf(0) // 0 none, 1 toc, 2 style
    private var fontSize by mutableFloatStateOf(Prefs.getFloat("rdFont", 19f))
    private var spacing by mutableFloatStateOf(Prefs.getFloat("rdSpacing", 1.8f))
    private var themeIdx by mutableIntStateOf(Prefs.getInt("rdTheme", 0))
    private var serif by mutableStateOf(Prefs.getInt("rdSerif", 0) == 1)
    private val list = LazyListState(Prefs.getInt("$key:i", 0), Prefs.getInt("$key:o", 0))

    override fun onBack(): Boolean {
        if (panel != 0) { panel = 0; return true }
        if (menu) { menu = false; return true }
        return false
    }

    override fun onClose() { savePos() }

    private fun savePos() { Prefs.putInt("$key:i", list.firstVisibleItemIndex); Prefs.putInt("$key:o", list.firstVisibleItemScrollOffset) }

    private fun chapterAt(row: Int): Int = if (rows.isEmpty()) 0 else (rows[row.coerceIn(0, rows.lastIndex)] ushr 32).toInt()

    @OptIn(kotlinx.coroutines.FlowPreview::class)
    @Composable
    override fun Content() {
        LaunchedEffect(Unit) {
            if (book != null || err != null) return@LaunchedEffect
            try {
                val b = io { load() }
                io {
                    val r = ArrayList<Long>(); val cr = IntArray(b.chapters.size)
                    b.chapters.forEachIndexed { ci, c ->
                        cr[ci] = r.size
                        r += (ci.toLong() shl 32) or 0xFFFFFFFFL
                        c.paragraphs.indices.forEach { pi -> r += (ci.toLong() shl 32) or pi.toLong() }
                    }
                    rows = r.toLongArray(); chapterRow = cr
                }
                book = b
            } catch (e: Throwable) { err = Ui.errText(e) }
        }
        val t = themes[themeIdx.coerceIn(0, themes.lastIndex)]
        val bg by animateColorAsState(t.bg, tween(350), label = "rbg")
        val fg by animateColorAsState(t.fg, tween(350), label = "rfg")
        Box(Modifier.fillMaxSize().background(bg)) {
            val b = book
            when {
                err != null -> Centered("无法打开", err)
                b == null -> Loading("正在排版…")
                else -> Body(b, t, fg)
            }
            Menus(b, t)
        }
        LaunchedEffect(Unit) {
            snapshotFlow { list.firstVisibleItemIndex to list.firstVisibleItemScrollOffset }.debounce(600).collectLatest { savePos() }
        }
    }

    @Composable
    private fun Body(b: Book, t: Theme, fg: Color) {
        val scope = rememberCoroutineScope()
        val cur by remember { derivedStateOf { chapterAt(list.firstVisibleItemIndex) } }
        val progress by remember { derivedStateOf { if (rows.size <= 1) 1f else list.firstVisibleItemIndex.toFloat() / (rows.size - 1) } }
        val family = if (serif) FontFamily.Serif else FontFamily.Default
        Column(Modifier.fillMaxSize()) {
            // slim header: chapter title
            Text(b.chapters.getOrNull(cur)?.title ?: "", fontSize = 12.sp, color = t.sub, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 8.dp))
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val h = constraints.maxHeight.toFloat()
                LazyColumn(state = list, modifier = Modifier.fillMaxSize()
                    .pinchZoom(onEnd = { Prefs.putFloat("rdFont", fontSize) }) { z -> fontSize = (fontSize * z).coerceIn(12f, 36f) }
                    .pointerInput(Unit) {
                        detectTapGestures { o ->
                            val w = size.width
                            when {
                                menu || panel != 0 -> { menu = false; panel = 0 }
                                o.x < w / 3f -> scope.launch { list.page(-(h * 0.9f)) }
                                o.x > w * 2f / 3f -> scope.launch { list.page(h * 0.9f) }
                                else -> menu = true
                            }
                        }
                    },
                    contentPadding = PaddingValues(start = 22.dp, end = 22.dp, bottom = 40.dp)) {
                    items(rows.size, key = { rows[it] }) { i ->
                        val r = rows[i]
                        val ci = (r ushr 32).toInt(); val pi = (r and 0xFFFFFFFFL).toInt()
                        val ch = b.chapters[ci]
                        if (pi == -1 || r and 0xFFFFFFFFL == 0xFFFFFFFFL) {
                            Text(ch.title, fontSize = (fontSize * 1.3f).sp, fontWeight = FontWeight.Bold, color = fg, fontFamily = family,
                                lineHeight = (fontSize * 1.3f * 1.5f).sp, modifier = Modifier.fillMaxWidth().padding(top = if (i == 0) 12.dp else 36.dp, bottom = 18.dp))
                        } else {
                            Text(ch.paragraphs[pi], fontSize = fontSize.sp, color = fg, fontFamily = family, lineHeight = (fontSize * spacing).sp,
                                textAlign = TextAlign.Justify, style = androidx.compose.ui.text.TextStyle(textIndent = TextIndent(firstLine = (fontSize * 2).sp)),
                                modifier = Modifier.fillMaxWidth().padding(bottom = (fontSize * (spacing - 1f) * 0.9f).dp))
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 6.dp)) {
                val now = remember { mutableStateOf(clock()) }
                LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(30_000); now.value = clock() } }
                Text(now.value, fontSize = 11.sp, color = t.sub, modifier = Modifier.weight(1f))
                Text("%.1f%%".format(progress * 100), fontSize = 11.sp, color = t.sub)
            }
        }
    }

    private fun clock() = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())

    private suspend fun LazyListState.page(px: Float) { animateScrollBy(px, androidx.compose.animation.core.spring(stiffness = 300f, dampingRatio = 1f)) }

    @Composable
    private fun Menus(b: Book?, t: Theme) {
        val scope = rememberCoroutineScope()
        val panelBg = t.panel
        val fg = t.fg
        // top bar
        AnimatedVisibility(menu, enter = slideInVertically(Motion.soft()) { -it } + fadeIn(), exit = slideOutVertically { -it } + fadeOut()) {
            Row(Modifier.fillMaxWidth().background(panelBg).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconBtn(Ic.Back, "返回", { Nav.pop() }, tint = fg)
                Column(Modifier.weight(1f)) {
                    Text(b?.title ?: name, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${b?.chapters?.size ?: 0} 章 · ${FileOps.size(f.length())}", fontSize = 11.sp, color = t.sub)
                }
                if (onEdit != null) IconBtn(Ic.Edit, "编辑文本", { menu = false; onEdit.invoke() }, tint = fg)
                IconBtn(Ic.More, "更多", {
                    Ui.choose(name, listOf("用其他应用打开", "在文件管理中定位")) { i -> if (i == 0) MainActivity.openExternal(f) else FileManagerScreen.locate(f) }
                }, tint = fg)
            }
        }
        Box(Modifier.fillMaxSize()) {
            AnimatedVisibility(menu || panel != 0, modifier = Modifier.align(Alignment.BottomCenter),
                enter = slideInVertically(Motion.soft()) { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut()) {
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)).background(panelBg).navigationBarsPadding()
                    .clickable(remember { MutableInteractionSource() }, null) {}) {
                    androidx.compose.animation.AnimatedContent(panel, label = "panel") { p ->
                        when (p) {
                            1 -> if (b != null) Toc(b, t)
                            2 -> StylePanel(t)
                            else -> Spacer(Modifier.height(0.dp))
                        }
                    }
                    if (b != null) MainBar(b, t, scope)
                }
            }
        }
    }

    @Composable
    private fun MainBar(b: Book, t: Theme, scope: kotlinx.coroutines.CoroutineScope) {
        val cur = chapterAt(list.firstVisibleItemIndex)
        Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("上一章", fontSize = 14.sp, color = if (cur > 0) t.fg else t.sub, modifier = Modifier.pressScale().clickable(enabled = cur > 0) { scope.launch { list.scrollToItem(chapterRow[cur - 1]) } }.padding(8.dp))
                var drag by remember { mutableStateOf<Float?>(null) }
                val prog = drag ?: (if (rows.size <= 1) 0f else list.firstVisibleItemIndex.toFloat() / (rows.size - 1))
                androidx.compose.material3.Slider(value = prog, onValueChange = { drag = it }, modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                    colors = androidx.compose.material3.SliderDefaults.colors(thumbColor = Color(0xFF3482FF), activeTrackColor = Color(0xFF3482FF), inactiveTrackColor = t.sub.copy(alpha = 0.3f)),
                    onValueChangeFinished = { drag?.let { v -> scope.launch { list.scrollToItem((v * (rows.size - 1)).toInt().coerceIn(0, rows.lastIndex)) } }; drag = null })
                Text("下一章", fontSize = 14.sp, color = if (cur < b.chapters.lastIndex) t.fg else t.sub, modifier = Modifier.pressScale().clickable(enabled = cur < b.chapters.lastIndex) { scope.launch { list.scrollToItem(chapterRow[cur + 1]) } }.padding(8.dp))
            }
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                MenuBtn(Ic.List, "目录", t, panel == 1) { panel = if (panel == 1) 0 else 1 }
                MenuBtn(Ic.Text, "字体", t, panel == 2) { panel = if (panel == 2) 0 else 2 }
                MenuBtn(Ic.Sun, if (themeIdx == 4) "日间" else "夜间", t, false) {
                    themeIdx = if (themeIdx == 4) Prefs.getInt("rdDayTheme", 0) else { Prefs.putInt("rdDayTheme", themeIdx); 4 }
                    Prefs.putInt("rdTheme", themeIdx)
                }
            }
        }
    }

    @Composable
    private fun MenuBtn(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, t: Theme, on: Boolean, onClick: () -> Unit) {
        Column(Modifier.pressScale().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            top.yukonga.miuix.kmp.basic.Icon(icon, label, tint = if (on) Color(0xFF3482FF) else t.fg, modifier = Modifier.size(22.dp))
            Text(label, fontSize = 11.sp, color = if (on) Color(0xFF3482FF) else t.sub)
        }
    }

    @Composable
    private fun Toc(b: Book, t: Theme) {
        val cur = chapterAt(list.firstVisibleItemIndex)
        val ls = rememberLazyListState((cur - 4).coerceAtLeast(0))
        val scope = rememberCoroutineScope()
        Column {
            Text("目录 · 共 ${b.chapters.size} 章", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = t.fg, modifier = Modifier.padding(start = 20.dp, top = 16.dp, bottom = 6.dp))
            LazyColumn(state = ls, modifier = Modifier.fillMaxWidth().height(380.dp)) {
                itemsIndexed(b.chapters) { i, c ->
                    val on = i == cur
                    Row(Modifier.fillMaxWidth().clickable { scope.launch { list.scrollToItem(chapterRow[i]) }; panel = 0; menu = false }
                        .background(if (on) Color(0xFF3482FF).copy(alpha = 0.12f) else Color.Transparent).padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(c.title, fontSize = 14.sp, color = if (on) Color(0xFF3482FF) else t.fg, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Text("${c.paragraphs.sumOf { it.length }} 字", fontSize = 11.sp, color = t.sub)
                    }
                }
            }
        }
    }

    @Composable
    private fun StylePanel(t: Theme) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("字号", fontSize = 14.sp, color = t.sub, modifier = Modifier.width(52.dp))
                StepBtn("A-", t) { fontSize = (fontSize - 1).coerceAtLeast(12f); Prefs.putFloat("rdFont", fontSize) }
                Text("${fontSize.toInt()}", fontSize = 15.sp, color = t.fg, textAlign = TextAlign.Center, modifier = Modifier.width(48.dp))
                StepBtn("A+", t) { fontSize = (fontSize + 1).coerceAtMost(36f); Prefs.putFloat("rdFont", fontSize) }
                Spacer(Modifier.weight(1f))
                StepBtn(if (serif) "宋体" else "黑体", t) { serif = !serif; Prefs.putInt("rdSerif", if (serif) 1 else 0) }
            }
            Row(Modifier.padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("行距", fontSize = 14.sp, color = t.sub, modifier = Modifier.width(52.dp))
                listOf(1.5f to "紧凑", 1.8f to "适中", 2.2f to "宽松").forEach { (v, l) ->
                    val on = kotlin.math.abs(spacing - v) < 0.05f
                    Text(l, fontSize = 13.sp, color = if (on) Color(0xFF3482FF) else t.fg,
                        modifier = Modifier.padding(end = 10.dp).pressScale().clip(RoundedCornerShape(50)).border(1.dp, if (on) Color(0xFF3482FF) else t.sub.copy(alpha = 0.4f), RoundedCornerShape(50))
                            .clickable { spacing = v; Prefs.putFloat("rdSpacing", v) }.padding(horizontal = 14.dp, vertical = 6.dp))
                }
            }
            Row(Modifier.padding(top = 16.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("背景", fontSize = 14.sp, color = t.sub, modifier = Modifier.width(52.dp))
                themes.forEachIndexed { i, th ->
                    val on = i == themeIdx
                    val ring by animateColorAsState(if (on) Color(0xFF3482FF) else Color.Transparent, label = "ring")
                    Box(Modifier.padding(end = 12.dp).size(34.dp).pressScale(0.9f).border(2.dp, ring, CircleShape).padding(3.dp).clip(CircleShape).background(th.bg)
                        .border(0.5.dp, Color(0x33000000), CircleShape).clickable { themeIdx = i; Prefs.putInt("rdTheme", i) }, contentAlignment = Alignment.Center) {
                        Text("文", fontSize = 12.sp, color = th.fg)
                    }
                }
            }
        }
    }

    @Composable
    private fun StepBtn(text: String, t: Theme, onClick: () -> Unit) {
        Text(text, fontSize = 14.sp, color = t.fg, modifier = Modifier.pressScale().clip(RoundedCornerShape(50)).border(1.dp, t.sub.copy(alpha = 0.4f), RoundedCornerShape(50))
            .clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 6.dp))
    }
}
