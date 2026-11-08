package io.github.zwsys.yunkit.screens

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.zwsys.yunkit.fs.Loc
import io.github.zwsys.yunkit.priv.Elevated
import io.github.zwsys.yunkit.ui.ArrowRow
import io.github.zwsys.yunkit.ui.C
import io.github.zwsys.yunkit.ui.CardGroup
import io.github.zwsys.yunkit.ui.Ic
import io.github.zwsys.yunkit.ui.KV
import io.github.zwsys.yunkit.ui.Nav
import io.github.zwsys.yunkit.ui.Page
import io.github.zwsys.yunkit.ui.Screen
import io.github.zwsys.yunkit.ui.Ui
import io.github.zwsys.yunkit.ui.io
import kotlinx.coroutines.launch
import java.io.File

/** The explicit, user-initiated authorisation flow for Shizuku / root. Nothing is requested automatically. */
object ElevateUi {
    fun authorize(then: () -> Unit) {
        if (Elevated.ready) { then(); return }
        Elevated.restore()
        if (Elevated.ready) { then(); return }
        val opts = listOf("使用 Shizuku", "使用 Root（su）", "查看状态 / 说明")
        Ui.choose("提权访问（仅用于查看本机受限目录）", opts) { i ->
            when (i) {
                0 -> shizuku(then)
                1 -> root(then)
                else -> Nav.push(PrivScreen())
            }
        }
    }

    fun shizuku(then: () -> Unit = {}) {
        when {
            !Elevated.shizukuRunning() && !Elevated.shizukuInstalled() -> Ui.message("未检测到 Shizuku", "请先安装 Shizuku 并按其说明启动服务（无线调试或 root），然后回到这里授权。")
            !Elevated.shizukuRunning() -> Ui.message("Shizuku 未运行", "请打开 Shizuku 应用启动服务后再试。")
            else -> Elevated.requestShizuku { ok ->
                Ui.scope.launch {
                    if (ok) { Ui.toast("Shizuku 已授权"); then() } else Ui.message("未授权", "Shizuku 拒绝了授权，或 Shizuku 版本过旧（需要 v11 及以上）。")
                }
            }
        }
    }

    fun root(then: () -> Unit = {}) {
        if (!Elevated.rootLikely()) {
            Ui.confirm("未检测到 su", "没有在常见位置找到 su。仍要尝试请求 Root 吗？", "尝试") { doRoot(then) }
        } else doRoot(then)
    }

    private fun doRoot(then: () -> Unit) = Ui.task("正在请求 Root（请在 Root 管理器中允许）…") {
        val ok = io { Elevated.requestRoot() }
        if (ok) { Ui.toast("Root 已授权"); then() } else Ui.message("Root 未授权", "su 不可用或被拒绝。")
    }
}

/** 工具 → Shizuku / Root 授权: status, authorise, and quick entries into restricted folders. */
class PrivScreen(private val fm: FileManagerScreen? = null) : Screen() {
    private var tick by mutableIntStateOf(0)

    override fun onResume() { tick++ }

    @Composable
    override fun Content() {
        @Suppress("UNUSED_VARIABLE") val t = tick
        val status = Elevated.statusText()
        Page("Shizuku / Root 授权", large = true) { mod ->
            Column(Modifier.fillMaxSize().then(mod).verticalScroll(rememberScrollState())) {
                CardGroup("状态") {
                    status.lines().forEach { l -> KV(l.substringBefore('：'), l.substringAfter('：')) }
                }
                CardGroup("授权") {
                    ArrowRow("使用 Shizuku", "通过 Shizuku 以 shell / root 身份列目录、读取与复制", Ic.Key) { ElevateUi.shizuku { tick++ } }
                    ArrowRow("使用 Root（su）", "点此才会执行 su，由 Root 管理器弹窗确认", Ic.Key) { ElevateUi.root { tick++ } }
                    ArrowRow("撤销本应用的提权使用", "不再走提权通道（Shizuku 内的授权请在 Shizuku 中管理）", Ic.Close, enabled = Elevated.ready) { Elevated.revoke(); tick++ }
                }
                CardGroup("打开受限目录（提权只读视图）") {
                    listOf("/data", "/data/data", "/data/app", "/data/local/tmp", "/system", "/vendor").forEach { path ->
                        ArrowRow(path, null, Ic.Folder, enabled = fm != null) {
                            ElevateUi.authorize {
                                val f = fm ?: return@authorize
                                while (Nav.stack.size > 1 && Nav.top !== f) Nav.pop()
                                val p = f.cur
                                p.go(Loc.Local(File(path)))
                                p.forceElevated = true; p.refresh()
                            }
                        }
                    }
                }
                CardGroup("说明") {
                    Text("提权只用于查看你自己设备上的目录：受限目录以只读视图列出，可打开只读副本、复制到另一窗格。" +
                        "写入 / 删除 / 重命名受限文件仍在开发中。云匣不会自动请求 Root，也不联网。",
                        fontSize = 13.sp, color = C.Text2, modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
                }
                Spacer(Modifier.height(40.dp))
            }
        }
    }
}
