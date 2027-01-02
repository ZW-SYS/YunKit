package io.github.zwsys.yunkit.screens

import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.zwsys.yunkit.MainActivity
import io.github.zwsys.yunkit.YunKitApp
import io.github.zwsys.yunkit.apps.Backup
import io.github.zwsys.yunkit.apps.Debloat
import io.github.zwsys.yunkit.apps.Installer
import io.github.zwsys.yunkit.apps.Trackers
import io.github.zwsys.yunkit.fs.FileOps
import io.github.zwsys.yunkit.fs.Prefs
import io.github.zwsys.yunkit.priv.Elevated
import io.github.zwsys.yunkit.ui.ArrowRow
import io.github.zwsys.yunkit.ui.C
import io.github.zwsys.yunkit.ui.CardGroup
import io.github.zwsys.yunkit.ui.Centered
import io.github.zwsys.yunkit.ui.Chip
import io.github.zwsys.yunkit.ui.Ic
import io.github.zwsys.yunkit.ui.IconBtn
import io.github.zwsys.yunkit.ui.KV
import io.github.zwsys.yunkit.ui.Line
import io.github.zwsys.yunkit.ui.ListRow
import io.github.zwsys.yunkit.ui.Loading
import io.github.zwsys.yunkit.ui.MxDialog
import io.github.zwsys.yunkit.ui.DialogButtons
import io.github.zwsys.yunkit.ui.Nav
import io.github.zwsys.yunkit.ui.Page
import io.github.zwsys.yunkit.ui.PrimaryButton
import io.github.zwsys.yunkit.ui.Screen
import io.github.zwsys.yunkit.ui.Text
import io.github.zwsys.yunkit.ui.Ui
import io.github.zwsys.yunkit.ui.io
import java.io.File

private val pm get() = YunKitApp.app.packageManager

private fun needElevated(what: String, then: () -> Unit) {
    if (Elevated.ready) then() else Ui.confirm("需要 Shizuku / Root", "$what 需要先授权 Shizuku 或 Root。", "去授权") { Nav.push(PrivScreen(null)) }
}

private fun runShell(title: String, cmd: String, after: () -> Unit = {}) = Ui.task("正在执行…") {
    val r = io { Elevated.exec(cmd) }
    if (r.code != 0) Ui.message("$title 失败", (r.text + "\n" + r.err).trim().ifEmpty { "返回码 ${r.code}" }) else Ui.toast("$title：完成")
    after()
}

private fun labelOf(pkg: String) = try { pm.getApplicationInfo(pkg, 0).loadLabel(pm).toString() } catch (_: Exception) { pkg }

// ================================================================================================
// 跟踪器与库扫描
// ================================================================================================

class TrackerScreen(private val title: String, private val apks: List<File>) : Screen() {
    private var rep by mutableStateOf<Trackers.Report?>(null)
    private var err by mutableStateOf<String?>(null)
    private var prog by mutableStateOf("")

    @Composable
    override fun Content() {
        LaunchedEffect(Unit) { try { rep = io { io.github.zwsys.yunkit.ui.bigStack { Trackers.scan(apks) { prog = it } } } } catch (e: Throwable) { err = Ui.errText(e) } }
        val r = rep
        Page("跟踪器与库", title) { _ ->
            when {
                err != null -> Centered("扫描失败", err)
                r == null -> Loading("正在读取类名… $prog")
                else -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    Text(if (r.trackers.isEmpty()) "没有发现已知的跟踪器 / 广告 SDK（共 ${r.classCount} 个类）" else "发现 ${r.trackers.size} 个已知 SDK（共 ${r.classCount} 个类）。只说明代码里带着，不代表一定在收集数据。",
                        fontSize = 13.sp, color = C.Text3, modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp))
                    r.trackers.groupBy { it.sig.cat }.forEach { (cat, hits) ->
                        CardGroup(cat.label + "（${hits.size}）") {
                            hits.forEach { h -> ListRow(h.sig.name, "${h.classes} 个类 · ${h.sample}", icon = if (cat == Trackers.Cat.Ads) Ic.Eye else Ic.Dot, iconTint = if (cat == Trackers.Cat.Ads || cat == Trackers.Cat.Analytics) C.Red else C.Blue) {} }
                        }
                    }
                    CardGroup("开发框架") { KV("框架", r.frameworks.joinToString("、").ifEmpty { "原生 Java / Kotlin" }); KV("CPU 架构", r.abis.joinToString(" ").ifEmpty { "不含原生库（任何架构）" }) }
                    CardGroup("加固 / 壳") { KV("检测结果", r.packers.joinToString("、").ifEmpty { "未发现常见加固" }) }
                    if (r.nativeLibs.isNotEmpty()) CardGroup("原生库（${r.nativeLibs.size}）") { Text(r.nativeLibs.joinToString("\n"), fontSize = 12.sp, color = C.Text2, fontFamily = FontFamily.Monospace, modifier = Modifier.padding(16.dp), raw = true) }
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
    }

    companion object {
        fun forPackage(pkg: String) {
            val ai = try { pm.getApplicationInfo(pkg, 0) } catch (e: Exception) { Ui.error(e); return }
            Nav.push(TrackerScreen(labelOf(pkg), listOf(File(ai.sourceDir)) + ai.splitSourceDirs.orEmpty().map { File(it) }))
        }
    }
}

// ================================================================================================
// 应用详情：组件（启用 / 禁用 / 启动 / 快捷方式）、权限（授予 / 撤销）、AppOps、冻结、暂停
// ================================================================================================

class AppDetailScreen(private val pkg: String) : Screen() {
    private class Comp(val cls: String, val kind: String, val exported: Boolean, var enabled: Boolean)
    private var tab by mutableStateOf(0)
    private var comps by mutableStateOf<List<Comp>?>(null)
    private var perms by mutableStateOf<List<Pair<String, Boolean>>?>(null)
    private var ops by mutableStateOf<List<Pair<String, String>>?>(null)
    private var info by mutableStateOf<PackageInfo?>(null)
    private var q by mutableStateOf("")
    private var gen by mutableStateOf(0)

    private fun load() = Ui.scope.launch2 {
        val flags = PackageManager.GET_ACTIVITIES or PackageManager.GET_SERVICES or PackageManager.GET_RECEIVERS or PackageManager.GET_PROVIDERS or PackageManager.GET_PERMISSIONS or
            PackageManager.MATCH_DISABLED_COMPONENTS
        @Suppress("DEPRECATION") val pi = io { pm.getPackageInfo(pkg, flags) }
        info = pi
        comps = io {
            fun st(cls: String, def: Boolean) = when (pm.getComponentEnabledSetting(ComponentName(pkg, cls))) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true; PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> def; else -> false }
            (pi.activities.orEmpty().map { Comp(it.name, "Activity", it.exported, st(it.name, it.enabled)) } +
                pi.services.orEmpty().map { Comp(it.name, "Service", it.exported, st(it.name, it.enabled)) } +
                pi.receivers.orEmpty().map { Comp(it.name, "Receiver", it.exported, st(it.name, it.enabled)) } +
                pi.providers.orEmpty().map { Comp(it.name, "Provider", it.exported, st(it.name, it.enabled)) })
        }
        perms = pi.requestedPermissions.orEmpty().mapIndexed { i, p -> p to ((pi.requestedPermissionsFlags?.getOrNull(i) ?: 0) and PackageInfo.REQUESTED_PERMISSION_GRANTED != 0) }
        if (Elevated.ready) ops = io {
            Elevated.exec("appops get ${Elevated.q(pkg)}").text.lines().mapNotNull { l -> val t = l.trim(); if (!t.contains(':')) null else t.substringBefore(':').trim() to t.substringAfter(':').trim().substringBefore(';') }
        }
        gen++
    }

    @Composable
    override fun Content() {
        LaunchedEffect(Unit) { load() }
        val pi = info
        val enabled = pi?.applicationInfo?.enabled ?: true
        Page(labelOf(pkg), pkg, actions = {
            IconBtn(Ic.More, "更多", { actions(enabled) })
        }) { mod ->
            Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp).horizontalScroll(rememberScrollState())) {
                listOf("组件", "权限", "AppOps", "操作").forEachIndexed { i, t -> Chip(t, tab == i) { tab = i } }
            }
            if (tab < 3) Box(Modifier.padding(horizontal = 12.dp).fillMaxWidth().background(C.Fill, RoundedCornerShape(10.dp))) { SmallField(q, { q = it }, "过滤") }
            Line()
            @Suppress("UNUSED_VARIABLE") val g = gen
            when (tab) {
                0 -> { val l = comps; if (l == null) Loading() else LazyColumn(Modifier.fillMaxSize().then(mod)) {
                    items(l.filter { q.isEmpty() || it.cls.contains(q, true) }, key = { it.kind + it.cls }) { c ->
                        ListRow(c.cls.substringAfterLast('.'), "${c.kind}${if (c.exported) " · 导出" else ""}${if (!c.enabled) " · 已禁用" else ""} · ${c.cls}",
                            icon = if (c.enabled) Ic.Check else Ic.Close, iconTint = if (c.enabled) C.Blue else C.Red) { compMenu(c) }
                    }
                } }
                1 -> { val l = perms; if (l == null) Loading() else LazyColumn(Modifier.fillMaxSize().then(mod)) {
                    items(l.filter { q.isEmpty() || it.first.contains(q, true) }, key = { it.first }) { (p, granted) ->
                        ListRow(p.substringAfterLast('.'), (if (granted) "已授予 · " else "未授予 · ") + p, icon = if (granted) Ic.Check else Ic.Close, iconTint = if (granted) C.Blue else C.Text3) {
                            needElevated("授予 / 撤销权限") { Ui.choose(p.substringAfterLast('.'), listOf("授予", "撤销")) { i -> runShell(if (i == 0) "授予" else "撤销", "pm ${if (i == 0) "grant" else "revoke"} ${Elevated.q(pkg)} ${Elevated.q(p)}") { load() } } }
                        }
                    }
                } }
                2 -> if (!Elevated.ready) Centered("AppOps 需要 Shizuku / Root", "授权后可以查看和修改（比如禁止读剪贴板、后台运行）") { Spacer(Modifier.height(10.dp)); PrimaryButton("去授权") { Nav.push(PrivScreen(null)) } }
                    else { val l = ops; if (l == null) Loading() else LazyColumn(Modifier.fillMaxSize().then(mod)) {
                        items(l.filter { q.isEmpty() || it.first.contains(q, true) }, key = { it.first }) { (op, mode) ->
                            ListRow(op, mode, icon = Ic.Dot, iconTint = if (mode.startsWith("allow")) C.Blue else C.Red) {
                                val modes = listOf("allow", "ignore", "deny", "foreground", "default")
                                Ui.choose(op, modes.map { it + when (it) { "allow" -> "（允许）"; "ignore" -> "（假装允许，实际不给）"; "deny" -> "（拒绝）"; "foreground" -> "（仅前台）"; else -> "（系统默认）" } }) { i ->
                                    runShell("设置 $op", "appops set ${Elevated.q(pkg)} $op ${modes[i]}") { load() }
                                }
                            }
                        }
                    } }
                else -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    CardGroup {
                        ArrowRow(if (enabled) "冻结（停用）" else "解冻（启用）", "停用后图标消失、不能运行，数据保留", Ic.Lock) {
                            needElevated("冻结应用") { runShell(if (enabled) "冻结" else "解冻", if (enabled) "pm disable-user --user 0 ${Elevated.q(pkg)}" else "pm enable ${Elevated.q(pkg)}") { load() } }
                        }
                        ArrowRow("暂停使用 / 恢复", "图标变灰、打不开，通知也停（Android 7+）", Ic.Dot) {
                            needElevated("暂停应用") { Ui.choose("暂停", listOf("暂停", "恢复")) { i -> runShell(if (i == 0) "暂停" else "恢复", "pm ${if (i == 0) "suspend" else "unsuspend"} --user 0 ${Elevated.q(pkg)}") } }
                        }
                        ArrowRow("强制停止", null, Ic.Close) { needElevated("强制停止") { runShell("强制停止", "am force-stop ${Elevated.q(pkg)}") } }
                        ArrowRow("清除缓存", null, Ic.Delete) { needElevated("清除缓存") { runShell("清除缓存", "rm -rf /data/data/$pkg/cache/* /data/data/$pkg/code_cache/* ${android.os.Environment.getExternalStorageDirectory().path}/Android/data/$pkg/cache/* 2>/dev/null; true") } }
                    }
                    CardGroup {
                        ArrowRow("备份", "选择备份方式，每种都写清楚备份了什么", Ic.Save) { BackupScreen.start(pkg) }
                        ArrowRow("跟踪器与库扫描", "广告、统计、推送 SDK、开发框架、加固", Ic.Eye) { TrackerScreen.forPackage(pkg) }
                        ArrowRow("SharedPreferences 编辑", "改应用的设置文件（需要 Root）", Ic.Edit) { needElevated("编辑 SharedPreferences") { Nav.push(PrefsListScreen(pkg)) } }
                        ArrowRow("查看日志（Logcat）", "只看这个应用的日志", Ic.Terminal) { Nav.push(LogcatScreen(pkg)) }
                    }
                    if (pi != null) CardGroup("信息") {
                        KV("版本", "${pi.versionName}（${androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(pi)}）")
                        KV("目标 SDK", "${pi.applicationInfo?.targetSdkVersion}")
                        KV("安装于", FileOps.date(pi.firstInstallTime)); KV("更新于", FileOps.date(pi.lastUpdateTime))
                        KV("UID", "${pi.applicationInfo?.uid}"); KV("数据目录", pi.applicationInfo?.dataDir ?: "", mono = true)
                        KV("安装来源", try { if (android.os.Build.VERSION.SDK_INT >= 30) pm.getInstallSourceInfo(pkg).installingPackageName ?: "未知" else @Suppress("DEPRECATION") pm.getInstallerPackageName(pkg) ?: "未知" } catch (_: Exception) { "未知" })
                    }
                }
            }
        }
    }

    private fun actions(enabled: Boolean) = Ui.choose(labelOf(pkg), listOf("打开应用", "系统应用详情页", if (enabled) "冻结" else "解冻", "备份", "跟踪器扫描")) { i ->
        when (i) {
            0 -> pm.getLaunchIntentForPackage(pkg)?.let { YunKitApp.app.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } ?: Ui.toast("没有启动入口")
            1 -> YunKitApp.app.startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:$pkg")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            2 -> needElevated("冻结应用") { runShell(if (enabled) "冻结" else "解冻", if (enabled) "pm disable-user --user 0 ${Elevated.q(pkg)}" else "pm enable ${Elevated.q(pkg)}") { load() } }
            3 -> BackupScreen.start(pkg)
            else -> TrackerScreen.forPackage(pkg)
        }
    }

    private fun compMenu(c: Comp) {
        val opts = buildList {
            add(if (c.enabled) "禁用这个组件" else "启用这个组件")
            if (c.kind == "Activity") { add("启动（Activity 启动器）"); add("带参数启动…"); add("添加到桌面") }
            add("复制类名")
        }
        Ui.choose(c.cls.substringAfterLast('.'), opts) { i ->
            when (opts[i]) {
                "禁用这个组件", "启用这个组件" -> needElevated("启用 / 禁用组件") {
                    runShell(opts[i], "pm ${if (c.enabled) "disable" else "enable"} ${Elevated.q("$pkg/${c.cls}")}") { load() }
                }
                "启动（Activity 启动器）" -> ActivityLauncher.launch(pkg, c.cls, null, emptyMap(), c.exported)
                "带参数启动…" -> ActivityLauncher.dialog(pkg, c.cls, c.exported)
                "添加到桌面" -> ActivityLauncher.pin(pkg, c.cls)
                else -> { YunKitApp.app.getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(android.content.ClipData.newPlainText("class", c.cls)); Ui.toast("已复制") }
            }
        }
    }
}

// ================================================================================================
// Activity 启动器（来自 App Manager）：启动任意 Activity，可带 action / data / extras，或固定到桌面
// ================================================================================================

object ActivityLauncher {
    fun launch(pkg: String, cls: String, action: String?, extras: Map<String, String>, exported: Boolean, data: String? = null) {
        val i = Intent().setClassName(pkg, cls).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (!action.isNullOrBlank()) i.action = action.trim()
        if (!data.isNullOrBlank()) i.data = android.net.Uri.parse(data.trim())
        extras.forEach { (k, v) -> when { v == "true" || v == "false" -> i.putExtra(k, v.toBoolean()); v.toLongOrNull() != null && v.length < 10 -> i.putExtra(k, v.toInt()); else -> i.putExtra(k, v) } }
        try { (MainActivity.activity() ?: YunKitApp.app).startActivity(i) }
        catch (e: SecurityException) {
            if (Elevated.ready) {
                val cmd = buildString {
                    append("am start -n ${Elevated.q("$pkg/$cls")}")
                    if (!action.isNullOrBlank()) append(" -a ${Elevated.q(action.trim())}")
                    if (!data.isNullOrBlank()) append(" -d ${Elevated.q(data.trim())}")
                    extras.forEach { (k, v) -> append(" --es ${Elevated.q(k)} ${Elevated.q(v)}") }
                }
                runShell("启动", cmd)
            } else Ui.message("不能直接启动", (if (!exported) "这个 Activity 没有导出，普通应用启动不了。授权 Shizuku / Root 后云匣会用 am start 启动。\n\n" else "") + (e.message ?: ""))
        } catch (e: Exception) { Ui.error(e) }
    }

    fun dialog(pkg: String, cls: String, exported: Boolean) {
        Ui.dialog.value = {
            var action by remember { mutableStateOf("") }
            var data by remember { mutableStateOf("") }
            var extras by remember { mutableStateOf("") }
            MxDialog("带参数启动", cls) {
                io.github.zwsys.yunkit.ui.Field(action, { action = it }, "Action（可空，如 android.intent.action.VIEW）")
                Spacer(Modifier.height(6.dp))
                io.github.zwsys.yunkit.ui.Field(data, { data = it }, "Data URI（可空）")
                Spacer(Modifier.height(6.dp))
                io.github.zwsys.yunkit.ui.Field(extras, { extras = it }, "Extras：每行 键=值", singleLine = false)
                DialogButtons("启动") {
                    Ui.dismiss()
                    launch(pkg, cls, action, extras.lines().filter { it.contains('=') }.associate { it.substringBefore('=').trim() to it.substringAfter('=').trim() }, exported, data)
                }
            }
        }
    }

    fun pin(pkg: String, cls: String) {
        val ctx = YunKitApp.app
        val icon = try {
            val d = pm.getActivityIcon(ComponentName(pkg, cls))
            val b = android.graphics.Bitmap.createBitmap(192, 192, android.graphics.Bitmap.Config.ARGB_8888)
            d.setBounds(0, 0, 192, 192); d.draw(android.graphics.Canvas(b))
            androidx.core.graphics.drawable.IconCompat.createWithBitmap(b)
        } catch (_: Exception) { androidx.core.graphics.drawable.IconCompat.createWithResource(ctx, io.github.zwsys.yunkit.R.mipmap.ic_launcher) }
        val info = androidx.core.content.pm.ShortcutInfoCompat.Builder(ctx, "act:$pkg/$cls")
            .setShortLabel(cls.substringAfterLast('.').take(24)).setIcon(icon)
            .setIntent(Intent(Intent.ACTION_MAIN).setClassName(pkg, cls)).build()
        if (androidx.core.content.pm.ShortcutManagerCompat.requestPinShortcut(ctx, info, null)) Ui.toast("已请求添加到桌面") else Ui.toast("这个桌面不支持添加快捷方式")
    }
}

// ================================================================================================
// 应用备份
// ================================================================================================

class BackupScreen : Screen() {
    private var tab by mutableStateOf(0)
    private var saved by mutableStateOf<List<Backup.Saved>?>(null)

    @Composable
    override fun Content() {
        LaunchedEffect(tab) { if (tab == 1) saved = io { Backup.list() } }
        Page("应用备份", Backup.root.path) { mod ->
            Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) { Chip("备份说明", tab == 0) { tab = 0 }; Chip("已有备份", tab == 1) { tab = 1 } }
            Line()
            if (tab == 0) Column(Modifier.fillMaxSize().then(mod).verticalScroll(rememberScrollState())) {
                Text("先说清楚：不同权限能备份的东西不一样。", fontSize = 15.sp, color = C.Text, modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp))
                Backup.Level.entries.forEach { l ->
                    val can = l in Backup.available()
                    CardGroup(l.label + if (can) "" else "（当前不可用）") {
                        Text(l.what, fontSize = 13.sp, color = if (can) C.Text2 else C.Text3, modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
                    }
                }
                Text("现在的权限：${Elevated.mode.label}。无 Root 备份的 APK 也能拿到别的手机上装；Root 备份的数据恢复到别的手机，有的应用（银行、部分聊天软件）会要求重新登录。",
                    fontSize = 12.sp, color = C.Text3, modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp))
                CardGroup {
                    ArrowRow("选一个应用备份", "从已安装应用里选", Ic.Apps) { Nav.push(InstalledAppsScreen()) ; Ui.toast("点应用 →「备份」") }
                    if (!Elevated.ready) ArrowRow("授权 Shizuku / Root", "解锁外部数据 / 完整备份", Ic.Key) { Nav.push(PrivScreen(null)) }
                }
            } else {
                val l = saved
                when {
                    l == null -> Loading()
                    l.isEmpty() -> Centered("还没有备份")
                    else -> LazyColumn(Modifier.fillMaxSize().then(mod)) {
                        items(l, key = { it.dir.path }) { s ->
                            ListRow(s.label + " " + s.version, "${FileOps.date(s.time)} · ${s.level.label} · ${FileOps.size(s.size)}", icon = Ic.Save) { restoreMenu(s) }
                        }
                    }
                }
            }
        }
    }

    private fun restoreMenu(s: Backup.Saved) {
        val inst = Backup.installed(s.pkg)
        Ui.choose("${s.label} ${s.version}", listOf("恢复…", "查看文件", "删除这个备份")) { i ->
            when (i) {
                0 -> Ui.dialog.value = {
                    MxDialog("恢复 ${s.label}", s.level.what) {
                        Text(if (inst) "已安装。可以先重新安装这个版本（版本比手机上低会失败），再恢复数据。" else "第 1 步：安装。等系统提示安装成功后，再回来点第 2 步。", fontSize = 13.sp, color = C.Text2)
                        Spacer(Modifier.height(10.dp))
                        PrimaryButton("1. 安装 APK（${s.apks.size} 个）", Modifier.fillMaxWidth()) { Ui.dismiss(); Installer.start(File(s.dir, "apks")) }
                        if (s.level != Backup.Level.Apk || (s.meta.optJSONArray("permissions")?.length() ?: 0) > 0) {
                            Spacer(Modifier.height(6.dp))
                            PrimaryButton("2. 恢复数据和权限", Modifier.fillMaxWidth(), enabled = true) {
                                Ui.dismiss()
                                if (!Backup.installed(s.pkg)) { Ui.toast("请先完成第 1 步安装"); return@PrimaryButton }
                                needElevated("恢复数据") { Ui.task("正在恢复…") { val log = io { Backup.restoreData(s) { Ui.progress(it) } }; Ui.message("恢复完成", log) } }
                            }
                        }
                        DialogButtons(null, cancel = "关闭")
                    }
                }
                1 -> FileManagerScreen.locate(s.dir)
                else -> Ui.confirm("删除备份？", s.dir.path, "删除", danger = true) { Ui.task("正在删除…") { io { s.dir.deleteRecursively() }; saved = io { Backup.list() } } }
            }
        }
    }

    companion object {
        fun start(pkg: String) {
            val levels = Backup.available()
            Ui.dialog.value = {
                var pick by remember { mutableStateOf(levels.last()) }
                MxDialog("备份 ${labelOf(pkg)}") {
                    Backup.Level.entries.forEach { l ->
                        val can = l in levels
                        Column(Modifier.fillMaxWidth().clickable(enabled = can) { pick = l }.background(if (pick == l) C.BlueSoft else Color.Transparent, RoundedCornerShape(12.dp)).padding(10.dp)) {
                            Text((if (pick == l) "● " else "○ ") + l.label, fontSize = 15.sp, color = if (can) C.Text else C.Text3)
                            Text(l.what + if (!can) "（需要${if (l == Backup.Level.Full) " Root" else " Shizuku 或 Root"}）" else "", fontSize = 12.sp, color = C.Text3)
                        }
                        Spacer(Modifier.height(4.dp))
                    }
                    DialogButtons("开始备份") {
                        Ui.dismiss()
                        Ui.task("正在备份…") {
                            val d = io { Backup.backup(pkg, pick) { Ui.progress(it) } }
                            Ui.message("备份完成", "${d.path}\n\n包含：${pick.what}", "定位") { FileManagerScreen.locate(d) }
                        }
                    }
                }
            }
        }
    }
}

// ================================================================================================
// Logcat（来自 App Manager）：实时日志，按级别 / 关键字过滤，暂停，导出
// ================================================================================================

class LogcatScreen(private val pkg: String? = null) : Screen() {
    private val lines = mutableStateListOf<String>()
    private var proc: Process? = null
    private var paused by mutableStateOf(false)
    private var level by mutableStateOf(0)
    private var q by mutableStateOf(pkg ?: "")
    private val levels = listOf("全部", "D+", "I+", "W+", "E+")

    private fun start() {
        stop()
        Thread {
            try {
                val pid = if (pkg != null && Elevated.ready) Elevated.exec("pidof ${Elevated.q(pkg)}").text.trim().split(' ').firstOrNull() else null
                val cmd = "logcat -v threadtime -T 500" + (if (!pid.isNullOrBlank()) " --pid=$pid" else "")
                val p = if (Elevated.ready) Elevated.interactive().also { it.outputStream.write("exec $cmd\n".toByteArray()); it.outputStream.flush() } else Runtime.getRuntime().exec(cmd)
                proc = p
                p.inputStream.bufferedReader().forEachLine { l ->
                    if (paused) return@forEachLine
                    Ui.scope.launch2 { lines += l; if (lines.size > 5000) lines.removeRange(0, 1000) }
                }
            } catch (_: Throwable) {}
        }.start()
    }
    private fun stop() { try { proc?.destroy() } catch (_: Throwable) {}; proc = null }
    override fun onClose() = stop()

    private fun lvl(l: String): Int = l.getOrNull(31)?.let { "VDIWEF".indexOf(it) } ?: Regex("\\s([VDIWEF])\\s").find(l)?.groupValues?.get(1)?.let { "VDIWEF".indexOf(it) } ?: 0

    @Composable
    override fun Content() {
        LaunchedEffect(Unit) { start() }
        val shown = lines.filter { (level == 0 || lvl(it) >= level) && (q.isEmpty() || it.contains(q, true)) }
        val st = rememberLazyListState()
        LaunchedEffect(shown.size) { if (!paused && shown.isNotEmpty()) st.scrollToItem(shown.lastIndex) }
        Page("Logcat", if (Elevated.ready) "全部应用（${Elevated.mode.label}）" else "只看得到云匣自己的日志，授权 Shizuku / Root 看全部", actions = {
            IconBtn(if (paused) Ic.Play else Ic.Close, if (paused) "继续" else "暂停", { paused = !paused })
            IconBtn(Ic.Delete, "清空", { lines.clear() })
            IconBtn(Ic.Save, "导出", { export(shown) })
        }) { _ ->
            Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f).background(C.Fill, RoundedCornerShape(10.dp))) { SmallField(q, { q = it }, "关键字 / 标签 / 包名") }
            }
            Row(Modifier.padding(horizontal = 12.dp).horizontalScroll(rememberScrollState())) { levels.forEachIndexed { i, t -> Chip(t, level == i) { level = i } } }
            Line()
            LazyColumn(Modifier.fillMaxSize(), state = st) {
                items(shown.size) { i ->
                    val l = shown[i]; val v = lvl(l)
                    Text(l, fontSize = 10.5.sp, lineHeight = 13.sp, fontFamily = FontFamily.Monospace, raw = true,
                        color = when (v) { 5, 4 -> C.Red; 3 -> Color(0xFFE8590C); 2 -> C.Text; else -> C.Text3 }, modifier = Modifier.padding(horizontal = 8.dp, vertical = 1.dp))
                }
            }
        }
    }

    private fun export(l: List<String>) = Ui.task("正在导出…") {
        val f = io { File(storageRoot, "YunKit/logs").apply { mkdirs() }.let { d -> FileOps.unique(d, "logcat_" + java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US).format(java.util.Date()) + ".txt").apply { writeText(l.joinToString("\n")) } } }
        Ui.message("已导出", f.path, "定位") { FileManagerScreen.locate(f) }
    }
}

// ================================================================================================
// SharedPreferences 编辑（来自 App Manager，需要 Root）
// ================================================================================================

class PrefsListScreen(private val pkg: String) : Screen() {
    private var files by mutableStateOf<List<String>?>(null)
    private var err by mutableStateOf<String?>(null)
    @Composable
    override fun Content() {
        LaunchedEffect(Unit) {
            try {
                val r = io { Elevated.exec("ls /data/data/${pkg}/shared_prefs/ 2>&1") }
                if (r.code != 0 || r.text.contains("Permission denied") || r.text.contains("No such")) err = if (Elevated.mode == Elevated.Mode.Shizuku) "Shizuku（adb 权限）读不了 /data/data，这个功能需要 Root。" else r.text.trim()
                else files = r.text.lines().map { it.trim() }.filter { it.endsWith(".xml") }
            } catch (e: Throwable) { err = Ui.errText(e) }
        }
        Page("SharedPreferences", labelOf(pkg)) { mod ->
            val l = files
            when {
                err != null -> Centered("打不开", err)
                l == null -> Loading()
                l.isEmpty() -> Centered("这个应用没有 SharedPreferences 文件")
                else -> LazyColumn(Modifier.fillMaxSize().then(mod)) { items(l, key = { it }) { f -> ListRow(f, null, icon = Ic.FileCode) { Nav.push(PrefsEditScreen(pkg, f)) } } }
            }
        }
    }
}

class PrefsEditScreen(private val pkg: String, private val name: String) : Screen() {
    private class Entry(val type: String, val key: String, var value: String)
    private var entries by mutableStateOf<List<Entry>?>(null)
    private var dirty by mutableStateOf(false)
    private val path get() = "/data/data/$pkg/shared_prefs/$name"

    @Composable
    override fun Content() {
        LaunchedEffect(Unit) {
            try {
                val f = io { Elevated.readToCache(path) }
                entries = io { parse(f.readText()) }
            } catch (e: Throwable) { Ui.error(e) }
        }
        Page(name, pkg, actions = {
            IconBtn(Ic.Plus, "添加", { add() })
            IconBtn(Ic.Save, "保存", { save() }, tint = if (dirty) C.Blue else C.Text3)
        }) { mod ->
            val l = entries
            if (l == null) Loading() else LazyColumn(Modifier.fillMaxSize().then(mod)) {
                items(l, key = { it.key }) { e ->
                    ListRow(e.key, "${e.type} = ${e.value.take(200)}", icon = Ic.Dot) {
                        Ui.choose(e.key, listOf("修改值", "删除")) { i ->
                            if (i == 0) Ui.input("${e.key}（${e.type}）", e.value) { v -> e.value = v; dirty = true; entries = l.toList() }
                            else { entries = l.filter { it !== e }; dirty = true }
                        }
                    }
                }
            }
        }
    }

    override fun onBack(): Boolean { if (dirty) { Ui.confirm("还没保存", "放弃修改？", "放弃", danger = true) { dirty = false; Nav.pop() }; return true }; return false }

    private fun add() = Ui.choose("类型", listOf("string", "int", "long", "float", "boolean")) { t ->
        val type = listOf("string", "int", "long", "float", "boolean")[t]
        Ui.input("键名", "") { k -> if (k.isNotBlank()) Ui.input("值", "") { v -> entries = entries.orEmpty() + Entry(type, k.trim(), v); dirty = true } }
    }

    private fun parse(xml: String): List<Entry> {
        val out = ArrayList<Entry>()
        val p = android.util.Xml.newPullParser(); p.setInput(java.io.StringReader(xml))
        var ev = p.eventType
        var cur: Entry? = null; val sb = StringBuilder()
        while (ev != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
            when (ev) {
                org.xmlpull.v1.XmlPullParser.START_TAG -> when (p.name) {
                    "map" -> {}
                    "set" -> { cur = Entry("set", p.getAttributeValue(null, "name"), ""); sb.clear() }
                    "string" -> if (cur?.type == "set") {} else { cur = Entry("string", p.getAttributeValue(null, "name"), ""); sb.clear() }
                    else -> out += Entry(p.name, p.getAttributeValue(null, "name") ?: "", p.getAttributeValue(null, "value") ?: "")
                }
                org.xmlpull.v1.XmlPullParser.TEXT -> sb.append(p.text)
                org.xmlpull.v1.XmlPullParser.END_TAG -> when (p.name) {
                    "string" -> if (cur?.type == "string") { cur.value = sb.toString(); out += cur; cur = null } else if (cur?.type == "set") { cur.value += (if (cur.value.isEmpty()) "" else "\n") + sb.toString(); sb.clear() }
                    "set" -> { cur?.let { out += it }; cur = null }
                }
            }
            ev = p.next()
        }
        return out
    }

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    private fun save() {
        val l = entries ?: return
        val xml = buildString {
            appendLine("<?xml version='1.0' encoding='utf-8' standalone='yes' ?>"); appendLine("<map>")
            l.forEach { e ->
                when (e.type) {
                    "string" -> appendLine("    <string name=\"${esc(e.key)}\">${esc(e.value)}</string>")
                    "set" -> { appendLine("    <set name=\"${esc(e.key)}\">"); e.value.lines().filter { it.isNotEmpty() }.forEach { appendLine("        <string>${esc(it)}</string>") }; appendLine("    </set>") }
                    else -> appendLine("    <${e.type} name=\"${esc(e.key)}\" value=\"${esc(e.value)}\" />")
                }
            }
            appendLine("</map>")
        }
        Ui.task("正在保存…") {
            io {
                Elevated.exec("am force-stop ${Elevated.q(pkg)}")
                val f = File(FileOps.cacheDir("prefs"), name).apply { writeText(xml) }
                Elevated.writeBack(f, path)
            }
            dirty = false; Ui.toast("已保存（应用已强制停止，下次打开生效）")
        }
    }
}

// ================================================================================================
// 预装应用卸载（Debloater）
// ================================================================================================

class DebloatScreen : Screen() {
    private var installed by mutableStateOf<Set<String>?>(null)
    private var removed by mutableStateOf<Set<String>>(emptySet())
    private var maxLevel by mutableStateOf(1)

    private fun load() = Ui.scope.launch2 {
        @Suppress("DEPRECATION") val all = io { pm.getInstalledPackages(PackageManager.MATCH_UNINSTALLED_PACKAGES).associate { it.packageName to ((it.applicationInfo?.flags ?: 0) and android.content.pm.ApplicationInfo.FLAG_INSTALLED != 0) } }
        installed = all.filterValues { it }.keys
        removed = all.filterValues { !it }.keys
    }

    @Composable
    override fun Content() {
        LaunchedEffect(Unit) { load() }
        val inst = installed
        Page("预装应用卸载", "只对当前用户卸载，随时能恢复") { mod ->
            Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp).horizontalScroll(rememberScrollState())) {
                Chip("只看推荐", maxLevel == 0) { maxLevel = 0 }; Chip("推荐 + 谨慎", maxLevel == 1) { maxLevel = 1 }; Chip("含专家", maxLevel == 2) { maxLevel = 2 }; Chip("全部", maxLevel == 3) { maxLevel = 3 }
            }
            Text("用的是 pm uninstall -k --user 0：系统分区里还在，恢复出厂设置也会回来。需要 Shizuku 或 Root。", fontSize = 12.sp, color = C.Text3, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
            Line()
            if (inst == null) Loading() else {
                val list = Debloat.LIST.filter { (it.pkg in inst || it.pkg in removed) && it.level <= maxLevel }
                if (list.isEmpty()) Centered("这台手机上没有清单里的预装应用")
                else LazyColumn(Modifier.fillMaxSize().then(mod)) {
                    items(list, key = { it.pkg }) { d ->
                        val gone = d.pkg in removed
                        ListRow(d.name + (if (gone) "（已卸载）" else ""), "${Debloat.LEVELS[d.level]} · ${d.brand} · ${d.note.ifEmpty { d.pkg }}", icon = Ic.Dot,
                            iconTint = listOf(C.Blue, Color(0xFFE8590C), C.Red, C.Red)[d.level]) {
                            needElevated("卸载预装应用") {
                                if (gone) runShell("恢复 ${d.name}", "cmd package install-existing ${Elevated.q(d.pkg)}") { load() }
                                else if (d.level == 3) Ui.message("不要卸载", "${d.name}：${d.note}\n\n云匣不提供一键卸载这一项。")
                                else Ui.confirm("卸载 ${d.name}？", "${d.pkg}\n${d.note}\n\n等级：${Debloat.LEVELS[d.level]}。可以在这里点它恢复。", "卸载", danger = d.level >= 1) {
                                    runShell("卸载 ${d.name}", "pm uninstall -k --user 0 ${Elevated.q(d.pkg)}") { load() }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
