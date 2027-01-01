package io.github.zwsys.yunkit.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/**
 * Two-finger pinch only: single-finger touches pass straight through (scrolling, text selection),
 * while a second finger turns the gesture into a zoom that the children never see.
 */
fun Modifier.pinchZoom(key: Any? = Unit, onEnd: () -> Unit = {}, onZoom: (Float) -> Unit): Modifier = pointerInput(key) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        var zoomed = false
        while (true) {
            val e = awaitPointerEvent(PointerEventPass.Initial)
            val down = e.changes.count { it.pressed }
            if (down == 0) break
            if (down >= 2) {
                val z = e.calculateZoom()
                if (z != 1f && !z.isNaN()) { onZoom(z); zoomed = true }
                e.changes.forEach { it.consume() }
            }
        }
        if (zoomed) onEnd()
    }
}

/** A floating "125%" pill that appears while [value] changes and fades out shortly after. */
@Composable
fun ZoomBadge(value: Float, modifier: Modifier = Modifier) {
    var show by remember { mutableStateOf(false) }
    var first by remember { mutableStateOf(true) }
    LaunchedEffect(value) { if (first) { first = false; return@LaunchedEffect }; show = true; delay(900); show = false }
    AnimatedVisibility(show, modifier = modifier, enter = fadeIn() + scaleIn(Motion.bouncy(), initialScale = 0.8f), exit = fadeOut() + scaleOut(targetScale = 0.9f)) {
        Text("${(value * 100).toInt()}%", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium,
            modifier = Modifier.background(Color.Black.copy(alpha = 0.62f), RoundedCornerShape(50)).padding(horizontal = 14.dp, vertical = 6.dp))
    }
}

/**
 * Compact header for editors and viewers: back, a single-line title with a single-line subtitle that
 * ellipsize instead of wrapping, then the actions. Never lets the actions squeeze the title into "..".
 */
@Composable
fun CompactBar(title: String, subtitle: String?, onBack: () -> Unit = { Nav.pop() }, bg: Color = C.Card, fg: Color = C.Text, actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().background(bg).height(54.dp).padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconBtn(Ic.Back, "返回", onBack, tint = fg, modifier = Modifier.padding(start = 4.dp))
        Column(Modifier.weight(1f).padding(start = 2.dp, end = 4.dp)) {
            Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = fg, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
            if (!subtitle.isNullOrEmpty()) Text(subtitle, fontSize = 11.sp, color = fg.copy(alpha = 0.6f), maxLines = 1, overflow = TextOverflow.StartEllipsis)
        }
        actions()
    }
}

/** Three taps within 1.2 s → [onTriple] (the 云匣 logo easter egg). */
class TripleTap(private val onTriple: () -> Unit) {
    private var times = LongArray(3)
    private var i = 0
    fun tap() {
        val now = System.currentTimeMillis()
        times[i % 3] = now; i++
        if (i >= 3 && now - times[i % 3] < 1200) { i = 0; times = LongArray(3); onTriple() }
    }
}
