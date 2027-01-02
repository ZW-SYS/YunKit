package io.github.zwsys.yunkit

import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.zwsys.yunkit.ui.C
import io.github.zwsys.yunkit.ui.PrimaryButton
import io.github.zwsys.yunkit.ui.SecondaryButton
import io.github.zwsys.yunkit.ui.Text
import io.github.zwsys.yunkit.ui.YunKitTheme

/**
 * Intent 拦截器（1.5.0，来自 App Manager）。打开后，别的应用发出的「打开 / 分享 / 浏览」请求可以选「Intent 拦截」，
 * 这里把 action、data、类型、分类、flags、extras 全部列出来，可以复制，也可以原样转发给别的应用。
 * 默认是关的（不在分享菜单里出现），在 工具 → Intent 拦截器 里打开。
 */
class InterceptActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val i = intent
        val text = describe(i)
        setContent {
            YunKitTheme {
                Column(Modifier.fillMaxSize().background(C.Bg).systemBarsPadding().padding(16.dp)) {
                    Text("Intent 拦截", fontSize = 20.sp, color = C.Text)
                    Text("来源：" + (referrer?.host ?: callingPackage ?: "未知"), fontSize = 12.sp, color = C.Text3)
                    Spacer(Modifier.height(10.dp))
                    Column(Modifier.weight(1f).fillMaxWidth().background(C.Card).padding(12.dp).verticalScroll(rememberScrollState())) {
                        androidx.compose.foundation.text.selection.SelectionContainer {
                            Text(text, fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = C.Text, raw = true)
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row {
                        SecondaryButton("复制", Modifier.weight(1f)) {
                            getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(android.content.ClipData.newPlainText("intent", text))
                            android.widget.Toast.makeText(this@InterceptActivity, io.github.zwsys.yunkit.ui.L.tr("已复制"), android.widget.Toast.LENGTH_SHORT).show()
                        }
                        Spacer(Modifier.width(8.dp))
                        PrimaryButton("转发给…", Modifier.weight(1f)) { forward(i) }
                        Spacer(Modifier.width(8.dp))
                        SecondaryButton("关闭", Modifier.weight(1f)) { finish() }
                    }
                }
            }
        }
    }

    private fun forward(src: Intent) {
        val out = Intent(src).setComponent(null).setPackage(null)
        out.flags = src.flags and (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        val chooser = Intent.createChooser(out, io.github.zwsys.yunkit.ui.L.tr("转发给"))
        if (android.os.Build.VERSION.SDK_INT >= 24) chooser.putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(ComponentName(this, InterceptActivity::class.java)))
        try { startActivity(chooser); finish() } catch (e: Exception) { android.widget.Toast.makeText(this, e.message, android.widget.Toast.LENGTH_SHORT).show() }
    }

    companion object {
        fun describe(i: Intent): String = buildString {
            appendLine("action: ${i.action}")
            appendLine("data: ${i.dataString}")
            appendLine("type: ${i.type}")
            appendLine("categories: ${i.categories?.joinToString()}")
            appendLine("flags: 0x" + Integer.toHexString(i.flags))
            appendLine("component: ${i.component?.flattenToShortString()}")
            i.clipData?.let { c -> for (k in 0 until c.itemCount) appendLine("clip[$k]: ${c.getItemAt(k).uri ?: c.getItemAt(k).text}") }
            val ex = try { i.extras } catch (_: Exception) { null }
            if (ex != null && !ex.isEmpty) {
                appendLine("extras:")
                for (k in ex.keySet()) {
                    @Suppress("DEPRECATION") val v = try { ex.get(k) } catch (_: Exception) { "?" }
                    val shown = when (v) { is Array<*> -> v.joinToString(prefix = "[", postfix = "]"); is IntArray -> v.joinToString(); is java.util.ArrayList<*> -> v.joinToString(prefix = "[", postfix = "]"); else -> v.toString() }
                    appendLine("  $k (${v?.javaClass?.simpleName}) = $shown")
                }
            }
            appendLine()
            appendLine("intent uri: " + i.toUri(Intent.URI_INTENT_SCHEME))
        }

        private val cn get() = ComponentName(YunKitApp.app, "io.github.zwsys.yunkit.InterceptAlias")
        var enabled: Boolean
            get() = YunKitApp.app.packageManager.getComponentEnabledSetting(cn) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            set(v) = YunKitApp.app.packageManager.setComponentEnabledSetting(cn,
                if (v) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
    }
}
