package io.github.zwsys.yunkit.screens

import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import top.yukonga.miuix.kmp.basic.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.zwsys.yunkit.YunKitApp
import io.github.zwsys.yunkit.apk.ApkSign
import io.github.zwsys.yunkit.apk.Axml
import io.github.zwsys.yunkit.apk.Keys
import io.github.zwsys.yunkit.apk.SignKey
import io.github.zwsys.yunkit.fs.FileOps
import io.github.zwsys.yunkit.fs.FileTypes
import io.github.zwsys.yunkit.fs.ZipIndex
import io.github.zwsys.yunkit.fs.ZipWriter
import io.github.zwsys.yunkit.ui.C
import io.github.zwsys.yunkit.ui.Centered
import io.github.zwsys.yunkit.ui.CheckRow
import io.github.zwsys.yunkit.ui.Field
import io.github.zwsys.yunkit.ui.Ic
import io.github.zwsys.yunkit.ui.KV
import io.github.zwsys.yunkit.ui.Lang
import io.github.zwsys.yunkit.ui.Line
import io.github.zwsys.yunkit.ui.ListRow
import io.github.zwsys.yunkit.ui.Loading
import io.github.zwsys.yunkit.ui.Nav
import io.github.zwsys.yunkit.ui.PrimaryButton
import io.github.zwsys.yunkit.ui.Screen
import io.github.zwsys.yunkit.ui.SecondaryButton
import io.github.zwsys.yunkit.ui.Section
import io.github.zwsys.yunkit.ui.TopBar
import io.github.zwsys.yunkit.ui.Page
import io.github.zwsys.yunkit.ui.CardGroup
import io.github.zwsys.yunkit.ui.ArrowRow
import io.github.zwsys.yunkit.ui.Ui
import io.github.zwsys.yunkit.ui.io
import java.io.File

object ApkTools {
    fun keyDir() = File(YunKitApp.app.filesDir, "keys")

    fun zipalign(f: File) {
        Ui.task("正在检查对齐…") {
            val bad = io { ZipWriter.checkAlign(f) }
            if (bad.isEmpty()) { Ui.message("已对齐", "${f.name} 中所有未压缩条目都已 4 字节对齐（.so 按 4096 对齐），无需处理。"); return@task }
            val signed = io { ZipIndex.read(f).entries.any { io.github.zwsys.yunkit.dex.DexProject.isSigFile(it.name) } }
            val out = FileOps.unique(f.parentFile!!, f.name.substringBeforeLast('.') + "_aligned." + FileTypes.ext(f.name).ifEmpty { "apk" })
            Ui.confirm("Zipalign", "有 ${bad.size} 个条目未对齐。\n输出：${out.name}" +
                if (signed) "\n\n注意：对齐会使 V2/V3 签名失效，对齐后请重新签名（推荐直接用「签名」，它会自动对齐）。" else "", "对齐") {
                Ui.task("正在对齐…") {
                    io { ZipWriter.align(f, out) }
                    val left = io { ZipWriter.checkAlign(out) }
                    Ui.message("对齐完成", "输出：${out.path}\n校验：" + if (left.isEmpty()) "全部对齐 ✓" else "仍有 ${left.size} 项未对齐")
                }
            }
        }
    }

    fun verify(f: File) {
        Ui.task("正在校验签名…") {
            val r = io { ApkSign.verify(f) }
            Ui.message(if (r.ok) "签名有效" else "签名无效", buildString {
                if (r.ok) appendLine("方案：${r.schemes.joinToString(" + ")}")
                r.certs.forEachIndexed { i, c -> appendLine("— 证书 ${i + 1} —"); appendLine(Keys.describe(c)) }
                if (r.errors.isNotEmpty()) { appendLine("错误："); r.errors.take(10).forEach { appendLine("· $it") } }
                if (r.warnings.isNotEmpty()) { appendLine("警告："); r.warnings.take(10).forEach { appendLine("· $it") } }
            }.trim())
        }
    }
}

class ApkInfoScreen(private val f: File) : Screen() {
    private class Info(
        val pi: PackageInfo?, val label: String?, val icon: Bitmap?, val minSdk: Int, val targetSdk: Int,
        val verify: ApkSign.Verify?, val verifyErr: String?, val dexCount: Int, val abis: List<String>,
    )
    private var info by mutableStateOf<Info?>(null)
    private var err by mutableStateOf<String?>(null)

    @Composable
    override fun Content() {
        LaunchedEffect(Unit) {
            if (info != null) return@LaunchedEffect
            try { info = io { load() } } catch (e: Throwable) { err = Ui.errText(e) }
        }
        Page("APK 信息", f.name, large = true) { mod ->
            val i = info
            when {
                err != null -> Centered("无法读取", err)
                i == null -> Loading("正在解析 APK…")
                else -> Body(i, mod)
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun load(): Info {
        val pm = YunKitApp.app.packageManager
        val flags = PackageManager.GET_PERMISSIONS
        val pi = pm.getPackageArchiveInfo(f.path, flags)
        var label: String? = null; var icon: Bitmap? = null
        pi?.applicationInfo?.let { ai ->
            ai.sourceDir = f.path; ai.publicSourceDir = f.path
            label = try { ai.loadLabel(pm).toString() } catch (_: Exception) { null }
            icon = try {
                val d = ai.loadIcon(pm)
                Bitmap.createBitmap(144, 144, Bitmap.Config.ARGB_8888).also { b -> d.setBounds(0, 0, 144, 144); d.draw(Canvas(b)) }
            } catch (_: Exception) { null }
        }
        val idx = ZipIndex.read(f)
        val v = try { ApkSign.verify(f) } catch (e: Exception) { null }
        val vErr = if (v == null) "无法校验签名" else null
        return Info(pi, label, icon,
            if (Build.VERSION.SDK_INT >= 24) pi?.applicationInfo?.minSdkVersion ?: 0 else 0,
            pi?.applicationInfo?.targetSdkVersion ?: 0, v, vErr,
            idx.entries.count { Regex("classes\\d*\\.dex").matches(it.name) },
            idx.entries.map { it.name }.filter { it.startsWith("lib/") && it.count { c -> c == '/' } >= 2 }.map { it.split('/')[1] }.distinct())
    }

    @Composable
    private fun Body(i: Info, mod: Modifier) {
        Column(Modifier.fillMaxSize().then(mod).verticalScroll(rememberScrollState())) {
            Row(Modifier.fillMaxWidth().padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                i.icon?.let { Image(it.asImageBitmap(), null, Modifier.size(56.dp)); Spacer(Modifier.width(14.dp)) }
                Column {
                    Text(i.label ?: f.name, style = MaterialTheme.typography.headlineSmall)
                    Text(i.pi?.packageName ?: "（系统无法解析此 APK 的清单）", style = MaterialTheme.typography.bodySmall)
                }
            }
            val pi = i.pi
            CardGroup("基本信息") {
            if (pi != null) {
                KV("包名", pi.packageName, mono = true)
                KV("版本名", pi.versionName ?: "—")
                @Suppress("DEPRECATION")
                KV("版本号", (if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode else pi.versionCode.toLong()).toString())
                if (i.minSdk > 0) KV("最低 SDK", "${i.minSdk}")
                KV("目标 SDK", "${i.targetSdk}")
            }
            KV("文件大小", FileOps.size(f.length()))
            KV("Dex 数量", "${i.dexCount}")
            KV("原生库", i.abis.joinToString(", ").ifEmpty { "无" })
            KV("路径", f.path)
            }
            CardGroup("签名") {
            val v = i.verify
            if (v == null) KV("状态", i.verifyErr ?: "未知") else {
                KV("状态", if (v.ok) "有效（${v.schemes.joinToString(" + ")}）" else if (v.certs.isEmpty() && ApkSign.v1Certs(f).isEmpty()) "未签名" else "无效 / 已被修改")
                val certs = v.certs.ifEmpty { ApkSign.v1Certs(f) }
                certs.forEach { c -> Text(Keys.describe(c), fontSize = 12.sp, color = C.Text2, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)) }
                if (!v.ok && v.errors.isNotEmpty()) Text(v.errors.take(3).joinToString("\n"), fontSize = 12.sp, color = C.Red, modifier = Modifier.padding(horizontal = 20.dp))
            }
            }
            val perms = pi?.requestedPermissions?.toList().orEmpty()
            CardGroup("权限（${perms.size}）") {
                if (perms.isEmpty()) KV("", "无")
                perms.forEach { Text(it, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 3.dp)) }
            }
            CardGroup("操作") {
                ArrowRow("APK 功能…", "快速编辑、克隆、组件、翻译、反编译、注入 Toast", Ic.Apps) { ApkActions.menu(f) }
                ArrowRow("AndroidManifest.xml", "解析资源名，可编辑后写入新 APK", Ic.FileCode) { ApkActions.manifest(f) }
                ArrowRow("查看组件", "Activity / 服务 / 广播 / 提供器", Ic.List) { Nav.push(ComponentsScreen(f)) }
                ArrowRow("Dex 编辑", "${i.dexCount} 个 dex", Ic.Dex) { DexClassesScreen.openApk(f) }
                ArrowRow("签名", "V1 / V2 / V3", Ic.Key) { Nav.push(SignScreen(f)) }
                ArrowRow("Zipalign 对齐", null, Ic.Align) { ApkTools.zipalign(f) }
                ArrowRow("安装", null, Ic.Android) { io.github.zwsys.yunkit.MainActivity.install(f) }
                ArrowRow("在文件管理中定位", f.parent, Ic.Folder) { FileManagerScreen.locate(f) }
            }
            Spacer(Modifier.height(40.dp))
        }
    }
}

class SignScreen(private val apk: File) : Screen() {
    private val sp = YunKitApp.app.getSharedPreferences("sign", 0)
    private var useDefault by mutableStateOf(sp.getBoolean("default", true))
    private var ksPath by mutableStateOf(sp.getString("ks", "") ?: "")
    private var alias by mutableStateOf(sp.getString("alias", "") ?: "")
    private var storePass by mutableStateOf("")
    private var keyPass by mutableStateOf("")
    private var v1 by mutableStateOf(true)
    private var v2 by mutableStateOf(true)
    private var v3 by mutableStateOf(true)
    private var outName by mutableStateOf(apk.name.substringBeforeLast('.') + "_signed.apk")

    @Composable
    override fun Content() {
        Column(Modifier.fillMaxSize().background(C.Bg)) {
            TopBar("APK 签名", apk.name)
            Line()
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 40.dp)) {
                Section("密钥")
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(useDefault, { useDefault = true }); Text("云匣默认密钥（测试用）", fontSize = 15.sp)
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(!useDefault, { useDefault = false }); Text("我的密钥库（JKS / PKCS12 / BKS）", fontSize = 15.sp)
                }
                if (useDefault) {
                    Text("默认密钥在首次使用时于本机生成（RSA 2048，自签名，30 年），只保存在本应用私有目录。卸载云匣后会丢失，正式发布请用自己的密钥库。",
                        fontSize = 12.sp, color = C.Text2, modifier = Modifier.padding(horizontal = 20.dp))
                    SecondaryButton("查看默认证书", Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                        Ui.task("正在读取…") { val k = io { Keys.defaultKey(ApkTools.keyDir()) }; Ui.message("默认证书", Keys.describe(k.certs[0])) }
                    }
                } else Column(Modifier.padding(horizontal = 20.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(ksPath.ifEmpty { "未选择密钥库文件" }, fontSize = 13.sp, color = if (ksPath.isEmpty()) C.Text3 else C.Text, modifier = Modifier.weight(1f))
                        SecondaryButton("选择") {
                            Nav.push(PickFileScreen("选择密钥库", start = File(ksPath).parentFile?.takeIf { it.isDirectory } ?: storageRoot,
                                accept = { FileTypes.ext(it.name) in setOf("jks", "keystore", "bks", "p12", "pfx") || !it.name.contains('.') }) { ksPath = it.path })
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Field(storePass, { storePass = it }, "密钥库密码", password = true)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Field(alias, { alias = it }, "别名（留空用第一个）", Modifier.weight(1f))
                        Spacer(Modifier.width(8.dp))
                        SecondaryButton("读取") { readAliases() }
                    }
                    Field(keyPass, { keyPass = it }, "密钥密码（留空与密钥库相同）", password = true)
                    Text("密码只在本次签名时使用，不会被保存。", fontSize = 12.sp, color = C.Text3, modifier = Modifier.padding(top = 4.dp))
                }
                Section("签名方案")
                CheckRow("V1（JAR 签名，Android 7.0 以下需要）", v1) { v1 = it }
                CheckRow("V2（APK 签名方案 v2）", v2) { v2 = it }
                CheckRow("V3（支持密钥轮替，Android 9+）", v3) { v3 = it }
                Section("输出")
                Column(Modifier.padding(horizontal = 20.dp)) {
                    Field(outName, { outName = it }, "输出文件名（与原 APK 同目录）")
                    Text("签名时会同时完成 zipalign（4 字节对齐，.so 4096 对齐）。", fontSize = 12.sp, color = C.Text3, modifier = Modifier.padding(top = 4.dp))
                    Spacer(Modifier.height(16.dp))
                    PrimaryButton("开始签名", Modifier.fillMaxWidth(), enabled = v1 || v2 || v3) { sign() }
                }
            }
        }
    }

    private fun readAliases() {
        if (ksPath.isEmpty()) { Ui.toast("请先选择密钥库"); return }
        Ui.task("正在读取别名…") {
            val list = io { Keys.aliases(File(ksPath), storePass) }
            if (list.isEmpty()) Ui.message("没有私钥", "此密钥库中没有可用于签名的私钥条目。")
            else Ui.choose("选择别名", list) { alias = list[it] }
        }
    }

    private fun sign() {
        val out = File(apk.parentFile, outName.trim())
        if (out.canonicalPath == apk.canonicalPath) { Ui.toast("输出文件不能覆盖原 APK"); return }
        sp.edit().putBoolean("default", useDefault).putString("ks", ksPath).putString("alias", alias).apply()
        val go = {
            Ui.task("正在签名…") {
                val key: SignKey = io {
                    if (useDefault) Keys.defaultKey(ApkTools.keyDir())
                    else { if (ksPath.isEmpty()) throw java.io.IOException("请选择密钥库文件"); Keys.load(File(ksPath), storePass, alias.trim(), keyPass) }
                }
                Ui.progress("使用密钥：${key.name}")
                io { ApkSign.sign(apk, out, key, ApkSign.Options(v1, v2, v3)) }
                val r = io { ApkSign.verify(out) }
                Ui.message(if (r.ok) "签名完成" else "签名后校验未通过",
                    "输出：${out.path}\n大小：${FileOps.size(out.length())}\n校验：" + (if (r.ok) "通过（${r.schemes.joinToString(" + ")}）" else r.errors.take(5).joinToString("\n")) +
                        "\n证书 SHA-256：\n" + Keys.digest("SHA-256", key.certs[0].encoded))
            }
        }
        if (out.exists()) Ui.confirm("覆盖文件？", "${out.name} 已存在。", "覆盖") { go() } else go()
    }
}
