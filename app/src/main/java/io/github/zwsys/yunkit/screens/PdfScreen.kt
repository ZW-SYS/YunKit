package io.github.zwsys.yunkit.screens

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.LruCache
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.zwsys.yunkit.MainActivity
import io.github.zwsys.yunkit.fs.FileOps
import io.github.zwsys.yunkit.ui.C
import io.github.zwsys.yunkit.ui.Centered
import io.github.zwsys.yunkit.ui.CompactBar
import io.github.zwsys.yunkit.ui.Ic
import io.github.zwsys.yunkit.ui.IconBtn
import io.github.zwsys.yunkit.ui.Loading
import io.github.zwsys.yunkit.ui.Screen
import io.github.zwsys.yunkit.ui.Ui
import io.github.zwsys.yunkit.ui.ZoomBadge
import io.github.zwsys.yunkit.ui.io
import io.github.zwsys.yunkit.ui.pinchZoom
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.Executors

/** Built-in PDF reader (android.graphics.pdf.PdfRenderer): continuous pages, pinch / double-tap zoom, page jump. */
class PdfScreen(private val f: File, private val name: String = f.name) : Screen() {
    private var pfd: ParcelFileDescriptor? = null
    private var renderer: PdfRenderer? = null
    private var sizes by mutableStateOf<List<Pair<Int, Int>>>(emptyList())
    private var err by mutableStateOf<String?>(null)
    private var zoom by mutableFloatStateOf(1f)
    private val list = LazyListState()
    private val exec = Executors.newSingleThreadExecutor()
    private val renderCtx = exec.asCoroutineDispatcher()
    private val cache = object : LruCache<String, Bitmap>(96 * 1024 * 1024) { override fun sizeOf(key: String, value: Bitmap) = value.byteCount }
    @Volatile private var closed = false

    override fun onClose() {
        closed = true
        exec.execute { try { renderer?.close() } catch (_: Throwable) {}; try { pfd?.close() } catch (_: Throwable) {} }
        exec.shutdown()
    }

    private suspend fun open() = withContext(renderCtx) {
        val d = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
        val r = try { PdfRenderer(d) } catch (e: SecurityException) { d.close(); throw java.io.IOException("这个 PDF 设有密码，内置阅读器暂不支持加密 PDF") }
        pfd = d; renderer = r
        (0 until r.pageCount).map { i -> r.openPage(i).use { it.width to it.height } }
    }

    private suspend fun render(i: Int, wPx: Int): Bitmap? = withContext(renderCtx) {
        if (closed) return@withContext null
        val key = "$i@$wPx"
        cache.get(key)?.let { return@withContext it }
        val r = renderer ?: return@withContext null
        r.openPage(i).use { p ->
            val w = wPx.coerceIn(200, 2000)
            val h = (w.toLong() * p.height / p.width.coerceAtLeast(1)).toInt().coerceIn(1, 5000)
            val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            b.eraseColor(android.graphics.Color.WHITE)
            p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            cache.put(key, b); b
        }
    }

    private fun jump() = Ui.input("跳到页码", "", "1 – ${sizes.size}") { s ->
        val n = s.trim().toIntOrNull() ?: return@input
        Ui.scope.launch { list.animateScrollToItem((n - 1).coerceIn(0, (sizes.size - 1).coerceAtLeast(0))) }
    }

    @Composable
    override fun Content() {
        LaunchedEffect(Unit) {
            if (sizes.isNotEmpty() || err != null) return@LaunchedEffect
            try { sizes = open(); if (sizes.isEmpty()) err = "PDF 没有页面" } catch (e: Throwable) { err = Ui.errText(e) }
        }
        val page by remember { derivedStateOf { list.firstVisibleItemIndex + 1 } }
        Column(Modifier.fillMaxSize().background(C.Bg)) {
            CompactBar(name, if (sizes.isEmpty()) FileOps.size(f.length()) else "共 ${sizes.size} 页 · ${FileOps.size(f.length())}") {
                IconBtn(Ic.List, "跳页", { if (sizes.isNotEmpty()) jump() })
                IconBtn(Ic.Open, "用其他应用打开", { MainActivity.openExternal(f) })
            }
            Box(Modifier.fillMaxSize().background(Color(0xFF8A8F98).copy(alpha = 0.18f))) {
                when {
                    err != null -> Centered("无法打开 PDF", err)
                    sizes.isEmpty() -> Loading("正在打开…")
                    else -> Pages()
                }
                PagePill(page)
                ZoomBadge(zoom, Modifier.align(Alignment.Center))
            }
        }
    }

    @Composable
    private fun androidx.compose.foundation.layout.BoxScope.PagePill(page: Int) {
        // page pill: shows while scrolling, tap to jump
        val scrolling = list.isScrollInProgress
        var showPill by remember { mutableStateOf(true) }
        LaunchedEffect(scrolling, page) { if (scrolling) showPill = true else { delay(1400); showPill = false } }
        AnimatedVisibility(sizes.isNotEmpty() && showPill, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 22.dp),
            enter = fadeIn() + slideInVertically { it }, exit = fadeOut() + slideOutVertically { it }) {
            Text("$page / ${sizes.size}", color = Color.White, fontSize = 13.sp,
                modifier = Modifier.background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(50)).clickable { jump() }.padding(horizontal = 16.dp, vertical = 7.dp))
        }
    }

    @Composable
    private fun Pages() {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val vw = maxWidth
            val hs = rememberScrollState()
            val pageW = vw * zoom
            val density = LocalDensity.current
            // Render width snaps to 25 % steps so pinching doesn't re-render on every frame.
            val step = ((zoom * 4).toInt().coerceAtLeast(4)) / 4f
            val renderPx = with(density) { (vw * step).roundToPx() }
            Box(Modifier.fillMaxSize().pinchZoom { z -> zoom = (zoom * z).coerceIn(1f, 4f) }.horizontalScroll(hs, enabled = zoom > 1.01f)) {
                LazyColumn(state = list, modifier = Modifier.width(pageW).fillMaxHeight(),
                    contentPadding = PaddingValues(vertical = 12.dp, horizontal = if (zoom > 1.01f) 0.dp else 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(sizes.size) { i -> PageItem(i, renderPx) }
                }
            }
        }
    }

    @Composable
    private fun PageItem(i: Int, renderPx: Int) {
        val (w, h) = sizes[i]
        var bmp by remember(i) { mutableStateOf<Bitmap?>(cache.get("$i@$renderPx")) }
        LaunchedEffect(i, renderPx) {
            if (bmp?.width != renderPx.coerceIn(200, 2000)) { delay(60); bmp = try { render(i, renderPx) } catch (_: Throwable) { bmp } }
        }
        val a by animateFloatAsState(if (bmp != null) 1f else 0f, label = "pg")
        Box(Modifier.fillMaxWidth().aspectRatio(w.toFloat() / h.coerceAtLeast(1)).shadow(3.dp, RoundedCornerShape(3.dp)).background(Color.White, RoundedCornerShape(3.dp))
            .pointerInput(Unit) { detectTapGestures(onDoubleTap = { zoom = if (zoom > 1.2f) 1f else 2f }) }) {
            val b = bmp
            if (b != null) Image(b.asImageBitmap(), "第 ${i + 1} 页", contentScale = ContentScale.FillWidth,
                modifier = Modifier.fillMaxSize().alpha(a))
            else Text("${i + 1}", color = Color(0xFFBBBBBB), fontSize = 22.sp, modifier = Modifier.align(Alignment.Center))
        }
    }
}

