package io.github.zwsys.yunkit.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.zwsys.yunkit.priv.Elevated
import io.github.zwsys.yunkit.ui.C
import io.github.zwsys.yunkit.ui.Centered
import io.github.zwsys.yunkit.ui.Chip
import io.github.zwsys.yunkit.ui.IconBtn
import io.github.zwsys.yunkit.ui.Ic
import io.github.zwsys.yunkit.ui.Line
import io.github.zwsys.yunkit.ui.Loading
import io.github.zwsys.yunkit.ui.Nav
import io.github.zwsys.yunkit.ui.Page
import io.github.zwsys.yunkit.ui.Screen
import io.github.zwsys.yunkit.ui.Ui
import io.github.zwsys.yunkit.ui.io
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

// ================================================================================================
// 终端：交互式 sh（普通 / Shizuku / Root），命令历史，Ctrl-C，快捷键行
// ================================================================================================

class TerminalScreen(private val startDir: File? = null, private val elevated: Boolean = false) : Screen() {
    private val lines = mutableStateListOf<String>()
    private var input by mutableStateOf("")
    private var proc: Process? = null
    private val history = ArrayList<String>()
    private var hIndex = -1
    private var label by mutableStateOf("sh")

    private fun append(s: String) {
        Ui.scope.launch {
            s.split('\n').forEach { lines += it.replace("\u001b[", "").take(4000) }
            while (lines.size > 3000) lines.removeAt(0)
        }
    }

    private fun startShell() {
        try {
            val p = if (elevated && Elevated.ready) Elevated.interactive() else ProcessBuilder("sh").redirectErrorStream(true).apply { startDir?.takeIf { it.isDirectory }?.let { directory(it) } }.start()
            label = if (elevated && Elevated.ready) "${Elevated.mode.label} sh" else "sh（应用权限）"
            proc = p
            Thread { try { p.inputStream.bufferedReader().forEachLine { append(it) } } catch (_: Throwable) {}; append("[进程已结束]") }.apply { isDaemon = true; start() }
            Thread { try { p.errorStream.bufferedReader().forEachLine { append(it) } } catch (_: Throwable) {} }.apply { isDaemon = true; start() }
            if (elevated && startDir != null) send("cd ${Elevated.q(startDir.path)}", echo = false)
            append("云匣终端 · $label · 输入命令后回车。exit 结束。")
        } catch (e: Throwable) { append("无法启动：" + Ui.errText(e)) }
    }

    private fun send(cmd: String, echo: Boolean = true) {
        val p = proc ?: run { startShell(); proc } ?: return
        if (echo) append("$ $cmd")
        Thread { try { p.outputStream.write((cmd + "\n").toByteArray()); p.outputStream.flush() } catch (e: Throwable) { append("写入失败：${e.message}") } }.start()
    }

    private fun interrupt() {
        try { proc?.destroy() } catch (_: Throwable) {}
        proc = null; append("^C（已重启 shell）"); startShell()
    }

    override fun onClose() { try { proc?.destroy() } catch (_: Throwable) {} }

    @Composable
    override fun Content() {
        LaunchedEffect(Unit) { if (proc == null) io { startShell() } }
        val ls = rememberLazyListState()
        LaunchedEffect(lines.size) { if (lines.isNotEmpty()) ls.scrollToItem(lines.lastIndex) }
        Page("终端", label, actions = {
            IconBtn(Ic.Close, "Ctrl-C", { interrupt() })
            IconBtn(Ic.Delete, "清屏", { lines.clear() })
        }) { _ ->
            Box(Modifier.weight(1f).fillMaxWidth().background(Color(0xFF111418))) {
                LazyColumn(Modifier.fillMaxSize().padding(horizontal = 8.dp), state = ls) {
                    items(lines.size) { i ->
                        val l = lines[i]
                        Text(l, fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = if (l.startsWith("$ ")) Color(0xFF7FD1FF) else Color(0xFFE6E6E6))
                    }
                }
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).background(C.Fill).padding(4.dp)) {
                listOf("↑" to { hist(-1) }, "↓" to { hist(1) }, "Tab" to { input += "\t" }, "|" to { input += "|" }, "/" to { input += "/" }, "~" to { input += "~" }, "-" to { input += "-" },
                    "ls -la" to { send("ls -la") }, "pwd" to { send("pwd") }, "clear" to { lines.clear() }).forEach { (t, a) -> Chip(t, false) { a() } }
            }
            Row(Modifier.fillMaxWidth().background(C.Card).imePadding().padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("$", fontSize = 14.sp, color = C.Blue, fontFamily = FontFamily.Monospace)
                Spacer(Modifier.width(6.dp))
                BasicTextField(input, { input = it }, singleLine = true, modifier = Modifier.weight(1f),
                    textStyle = TextStyle(fontSize = 14.sp, fontFamily = FontFamily.Monospace, color = C.Text), cursorBrush = SolidColor(C.Blue),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send, autoCorrectEnabled = false), keyboardActions = KeyboardActions(onSend = { submit() }))
                Text("执行", fontSize = 14.sp, color = C.Blue, modifier = Modifier.clickable { submit() }.padding(6.dp))
            }
        }
    }

    private fun submit() {
        val c = input.trim(); input = ""
        if (c.isEmpty()) return
        if (c == "clear") { lines.clear(); return }
        history += c; hIndex = history.size
        send(c)
    }

    private fun hist(d: Int) {
        if (history.isEmpty()) return
        hIndex = (hIndex + d).coerceIn(0, history.size)
        input = history.getOrNull(hIndex) ?: ""
    }
}


// ================================================================================================
// 运行中的进程（Shizuku / Root）：内存占用排序，结束进程 / 强制停止应用
// ================================================================================================

class ProcessesScreen : Screen() {
    private class P(val pid: Int, val user: String, val rssKb: Long, val name: String)
    private var list by mutableStateOf<List<P>?>(null)
    private var err by mutableStateOf<String?>(null)
    private var q by mutableStateOf("")
    private var onlyApps by mutableStateOf(true)

    private suspend fun load() {
        try {
            list = io {
                val r = Elevated.exec("ps -A -o PID,USER,RSS,NAME 2>/dev/null || ps", timeoutSec = 20)
                r.text.lines().drop(1).mapNotNull { l ->
                    val t = l.trim().split(Regex("\\s+"))
                    if (t.size < 4) null else P(t[0].toIntOrNull() ?: return@mapNotNull null, t[1], t[2].toLongOrNull() ?: 0, t.drop(3).joinToString(" "))
                }.sortedByDescending { it.rssKb }
            }
        } catch (e: Throwable) { err = Ui.errText(e) }
    }

    @Composable
    override fun Content() {
        LaunchedEffect(Unit) { if (!Elevated.ready) err = "需要先在「工具 → Shizuku / Root 授权」里授权。" else while (true) { load(); delay(5000) } }
        val l = list?.filter { (!onlyApps || it.name.contains('.')) && (q.isEmpty() || it.name.contains(q, true)) }
        Page("运行中的进程", l?.let { "${it.size} 个 · 共 ${io.github.zwsys.yunkit.fs.FileOps.size(it.sumOf { p -> p.rssKb } * 1024)} · 每 5 秒刷新" }, large = true) { mod ->
            Column(Modifier.padding(horizontal = 16.dp)) {
                Box(Modifier.fillMaxWidth().background(C.Fill, RoundedCornerShape(10.dp))) { SmallField(q, { q = it }, "按进程名过滤") }
                Row(Modifier.padding(vertical = 8.dp)) { Chip("只看应用进程", onlyApps) { onlyApps = !onlyApps } }
            }
            Line()
            when {
                err != null -> Centered("无法读取", err)
                l == null -> Loading()
                else -> LazyColumn(Modifier.fillMaxSize().then(mod)) {
                    items(l, key = { it.pid }) { p ->
                        Row(Modifier.fillMaxWidth().clickable { menu(p) }.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(p.name, fontSize = 14.sp, color = C.Text, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                                Text("PID ${p.pid} · ${p.user}", fontSize = 11.sp, color = C.Text3)
                            }
                            Text(io.github.zwsys.yunkit.fs.FileOps.size(p.rssKb * 1024), fontSize = 13.sp, color = if (p.rssKb > 300_000) C.Red else C.Text2)
                        }
                    }
                }
            }
        }
    }

    private fun menu(p: P) {
        val pkg = p.name.substringBefore(':').takeIf { it.contains('.') }
        val opts = listOfNotNull("结束进程（kill ${p.pid}）", pkg?.let { "强制停止应用 $it" })
        Ui.choose(p.name, opts) { i ->
            Ui.task("正在执行…") {
                val r = io { Elevated.exec(if (i == 0) "kill ${p.pid}" else "am force-stop ${Elevated.q(pkg!!)}") }
                Ui.toast(if (r.code == 0) "已执行" else "失败：${r.err.take(80)}")
                load()
            }
        }
    }
}

/** App actions that need Shizuku / Root (shown in 已安装应用). */
object AppAdmin {
    fun menu(label: String, pkg: String, enabled: Boolean, after: () -> Unit) {
        if (!Elevated.ready) { Ui.confirm("需要 Shizuku / Root", "强制停止、停用、卸载预装应用等操作需要先授权。", "去授权") { Nav.push(PrivScreen(null)) }; return }
        val opts = listOf("强制停止", if (enabled) "停用（可恢复）" else "启用", "清除数据", "为当前用户卸载（保留可恢复）", "恢复为当前用户卸载的应用")
        Ui.choose("$label · 管理", opts) { i ->
            val q = Elevated.q(pkg)
            val (cmd, danger) = when (i) {
                0 -> "am force-stop $q" to false
                1 -> (if (enabled) "pm disable-user --user 0 $q" else "pm enable $q") to enabled
                2 -> "pm clear $q" to true
                3 -> "pm uninstall -k --user 0 $q" to true
                else -> "cmd package install-existing $q" to false
            }
            val run = {
                Ui.task("正在执行…") {
                    val r = io { Elevated.exec(cmd) }
                    Ui.message(if (r.code == 0) "完成" else "失败", (r.text + "\n" + r.err).trim().ifEmpty { if (r.code == 0) "已执行：$cmd" else "返回码 ${r.code}" })
                    after()
                }
            }
            if (danger) Ui.confirm(opts[i] + "？", "$label（$pkg）\n\n执行：$cmd" + if (i == 3) "\n\n系统应用卸载后可用「恢复」找回；卸错关键组件可能导致系统异常。" else "", "执行", danger = true) { run() } else run()
        }
    }
}
