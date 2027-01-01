package io.github.zwsys.yunkit.ui

import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import io.github.zwsys.yunkit.YunKitApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** One page in the back stack. State that must survive going deeper lives as fields on the instance. */
abstract class Screen {
    @Composable abstract fun Content()
    /** Return true if the screen consumed the back press (e.g. leaves selection mode). */
    open fun onBack(): Boolean = false
    open fun onResume() {}
    open fun onClose() {}
}

object Nav {
    val stack = mutableStateListOf<Screen>()
    /** Direction of the last navigation, read by the page transition (push = true, pop = false). */
    var forward = true
    fun push(s: Screen) { forward = true; stack.add(s) }
    fun pop() { if (stack.size > 1) { forward = false; stack.removeAt(stack.lastIndex).onClose(); stack.lastOrNull()?.onResume() } }
    fun replace(s: Screen) { forward = true; if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex).onClose(); stack.add(s) }
    val top: Screen? get() = stack.lastOrNull()
}

/** App-wide UI helpers: one dialog slot, one busy overlay, toasts, background tasks. */
object Ui {
    // Carries Compose's frame clock so animations started from here (animateTo, animateScrollToItem) work;
    // without it they throw "MonotonicFrameClock is not available" — the 1.3.0 ⇄ crash.
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate +
        androidx.compose.ui.platform.AndroidUiDispatcher.Main[androidx.compose.runtime.MonotonicFrameClock]!!)
    val dialog = mutableStateOf<(@Composable () -> Unit)?>(null)
    val busy = mutableStateOf<String?>(null)
    val busyProgress = mutableStateOf<String?>(null)
    /** Two bars for copies: (current file name, file fraction, total fraction, total text). */
    val busyBars = mutableStateOf<BusyBars?>(null)
    data class BusyBars(val file: String, val fileFrac: Float, val totalFrac: Float, val totalText: String)
    fun bars(b: BusyBars?) { scope.launch { busyBars.value = b } }
    var busyJob: Job? = null

    fun toast(msg: String) = Toast.makeText(YunKitApp.app, L.tr(msg), Toast.LENGTH_SHORT).show()
    fun dismiss() { dialog.value = null }

    fun message(title: String, text: String) { dialog.value = { MessageDialog(title, text) } }
    /** Message with one extra action button (e.g. 「定位」). */
    fun message(title: String, text: String, action: String, onAction: () -> Unit) {
        dialog.value = { MessageDialog(title, text, listOf(action to onAction)) }
    }
    fun error(t: Throwable) = message("出错了", errText(t))
    fun confirm(title: String, text: String, ok: String = "确定", danger: Boolean = false, onOk: () -> Unit) {
        dialog.value = { ConfirmDialog(title, text, ok, danger, onOk) }
    }
    fun input(title: String, initial: String = "", hint: String = "", ok: String = "确定", onOk: (String) -> Unit) {
        dialog.value = { InputDialog(title, initial, hint, ok, onOk) }
    }
    fun choose(title: String, options: List<String>, onPick: (Int) -> Unit) {
        dialog.value = { ChoiceDialog(title, options, onPick) }
    }

    /** Runs [block] off the main thread behind a blocking progress overlay; errors become a dialog. */
    fun task(msg: String, block: suspend () -> Unit) {
        busyJob = scope.launch {
            busy.value = msg; busyProgress.value = null
            try { block() } catch (t: Throwable) {
                if (t !is kotlinx.coroutines.CancellationException) error(t)
            } finally { busy.value = null; busyProgress.value = null; busyBars.value = null }
        }
    }

    fun progress(text: String) { scope.launch { busyProgress.value = text } }

    fun errText(t: Throwable): String {
        val root = generateSequence(t) { it.cause }.last()
        return when (root) {
            is OutOfMemoryError -> "内存不足，文件可能太大。"
            is StackOverflowError -> "处理过程栈溢出（代码结构过深）。"
            is java.io.FileNotFoundException -> "文件不存在或无权访问：${root.message}"
            is SecurityException -> "没有权限：${root.message}"
            else -> (t.message ?: root.message ?: root.javaClass.simpleName)
        }
    }
}

suspend fun <T> io(block: suspend () -> T): T = withContext(Dispatchers.IO) { block() }

/**
 * Runs [block] on a dedicated thread with a large stack: ANTLR (smali) and jadx recurse deeply and
 * overflow the default 1 MB Android thread stack on big methods.
 */
suspend fun <T> bigStack(block: () -> T): T = suspendCancellableCoroutine { cont ->
    val t = Thread(null, {
        try { cont.resume(block()) } catch (e: Throwable) { cont.resumeWithException(e) }
    }, "yunkit-big", 256L * 1024 * 1024)
    t.start()
}
