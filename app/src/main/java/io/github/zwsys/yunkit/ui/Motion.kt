package io.github.zwsys.yunkit.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntOffset
import androidx.compose.animation.core.VisibilityThreshold
import kotlinx.coroutines.delay
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown

/** Shared springs: soft, slightly bouncy (HyperOS feel), never sluggish. */
object Motion {
    fun <T> soft() = spring<T>(dampingRatio = 0.86f, stiffness = 420f)
    fun <T> bouncy() = spring<T>(dampingRatio = 0.72f, stiffness = 520f)
}

/**
 * Page transitions for the whole back stack, HyperOS-style: the new page slides in over the full width
 * while the old one drifts a quarter to the left and dims; back does the exact reverse, and the page
 * being closed stays ON TOP while it slides away (1.0.5 drew it underneath, so "back" looked like a cut).
 * Critically damped springs (no overshoot) that settle on the pixel, so nothing wobbles or drags a tail.
 */
@Composable
fun NavHost() {
    val top = Nav.stack.lastOrNull() ?: return
    AnimatedContent(
        targetState = top,
        transitionSpec = {
            val fwd = Nav.forward
            val slide = spring(dampingRatio = 1f, stiffness = 520f, visibilityThreshold = IntOffset.VisibilityThreshold)
            val fade = spring<Float>(dampingRatio = 1f, stiffness = 520f)
            val enter = if (fwd) slideInHorizontally(slide) { w -> w }
                        else slideInHorizontally(slide) { w -> -w / 4 } + fadeIn(fade, initialAlpha = 0.6f)
            val exit = if (fwd) slideOutHorizontally(slide) { w -> -w / 4 } + fadeOut(fade, targetAlpha = 0.6f)
                       else slideOutHorizontally(slide) { w -> w }
            ContentTransform(enter, exit, targetContentZIndex = if (fwd) 1f else -1f, sizeTransform = null)
        },
        label = "nav",
    ) { s -> key(s) { s.Content() } }
}

/**
 * The single app-wide dialog slot, animated: the scrim fades, the card rises from the bottom with a
 * soft spring and scales up a touch; switching from one dialog straight into another cross-fades.
 */
@Composable
fun DialogHost() {
    val d = Ui.dialog.value
    var last by remember { mutableStateOf<(@Composable () -> Unit)?>(null) }
    if (d != null) last = d
    val visible = d != null
    Box(Modifier.fillMaxSize()) {
        AnimatedVisibility(visible, enter = fadeIn(tween(220)), exit = fadeOut(tween(200))) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.38f))
                .clickable(remember { MutableInteractionSource() }, indication = null) { Ui.dismiss() })
        }
        AnimatedVisibility(
            visible, modifier = Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically(spring(dampingRatio = 0.8f, stiffness = 360f)) { it / 2 } +
                scaleIn(spring(0.8f, 360f), initialScale = 0.9f, transformOrigin = TransformOrigin(0.5f, 1f)) + fadeIn(tween(160)),
            exit = slideOutVertically(tween(200)) { it / 3 } + scaleOut(tween(200), targetScale = 0.94f, transformOrigin = TransformOrigin(0.5f, 1f)) + fadeOut(tween(180)),
        ) {
            Box(Modifier.navigationBarsPadding().imePadding()) {
                AnimatedContent(last, transitionSpec = {
                    (fadeIn(tween(180)) + scaleIn(Motion.soft(), initialScale = 0.94f)) togetherWith fadeOut(tween(120))
                }, label = "dlg") { c -> c?.invoke() }
            }
        }
    }
}

/** Press feedback: the element sinks slightly while touched and springs back; cancelled once it scrolls. */
fun Modifier.pressScale(min: Float = 0.965f): Modifier = composed {
    var pressed by remember { mutableStateOf(false) }
    val s by animateFloatAsState(if (pressed) min else 1f, Motion.bouncy(), label = "press")
    this.pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            pressed = true
            while (true) {
                val e = awaitPointerEvent(PointerEventPass.Initial)
                val c = e.changes.firstOrNull { it.id == down.id }
                if (c == null || !c.pressed || e.changes.size > 1) break
                if ((c.position - down.position).getDistance() > viewConfiguration.touchSlop) { pressed = false }
            }
            pressed = false
        }
    }.graphicsLayer { scaleX = s; scaleY = s }
}

/** Staggered fade + rise for list items appearing for the first time (index = order). */
fun Modifier.appearIn(index: Int, step: Long = 22L, maxDelay: Long = 220L): Modifier = composed {
    val a = remember { Animatable(0f) }
    LaunchedEffect(Unit) { delay((index * step).coerceAtMost(maxDelay)); a.animateTo(1f, spring(dampingRatio = 0.85f, stiffness = 300f)) }
    graphicsLayer { alpha = a.value.coerceIn(0f, 1f); translationY = (1f - a.value) * 18f * density }
}

/** Interaction source + scale for clickables that already take an interaction source. */
@Composable
fun pressedScale(src: MutableInteractionSource, min: Float = 0.97f): Float {
    val p by src.collectIsPressedAsState()
    val s by animateFloatAsState(if (p) min else 1f, Motion.bouncy(), label = "ps")
    return s
}
