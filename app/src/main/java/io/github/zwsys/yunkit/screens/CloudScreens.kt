package io.github.zwsys.yunkit.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.zwsys.yunkit.MainActivity
import io.github.zwsys.yunkit.fs.FileOps
import io.github.zwsys.yunkit.net.Conn
import io.github.zwsys.yunkit.net.Rclone
import io.github.zwsys.yunkit.net.RemoteFs
import io.github.zwsys.yunkit.net.SyncTasks
import io.github.zwsys.yunkit.ui.ArrowRow
import io.github.zwsys.yunkit.ui.C
import io.github.zwsys.yunkit.ui.CardGroup
import io.github.zwsys.yunkit.ui.Centered
import io.github.zwsys.yunkit.ui.CheckRow
import io.github.zwsys.yunkit.ui.DialogButtons
import io.github.zwsys.yunkit.ui.Field
import io.github.zwsys.yunkit.ui.Ic
import io.github.zwsys.yunkit.ui.IconBtn
import io.github.zwsys.yunkit.ui.ListRow
import io.github.zwsys.yunkit.ui.Loading
import io.github.zwsys.yunkit.ui.MxDialog
import io.github.zwsys.yunkit.ui.Nav
import io.github.zwsys.yunkit.ui.Page
import io.github.zwsys.yunkit.ui.PrimaryButton
import io.github.zwsys.yunkit.ui.Screen
import io.github.zwsys.yunkit.ui.Text
import io.github.zwsys.yunkit.ui.Ui
import io.github.zwsys.yunkit.ui.io

// ================================================================================================
// 网盘（rclone）
// ================================================================================================

class CloudScreen(private val fm: FileManagerScreen?) : Screen() {
    private var remotes by mutableStateOf<List<Rclone.Remote>?>(null)
    private var err by mutableStateOf<String?>(null)

    private fun load() = Ui.scope.launch2 { try { remotes = io { Rclone.remotes() }; err = null } catch (e: Throwable) { err = Ui.errText(e); remotes = emptyList() } }

    override fun onResume() { load() }

    @Composable
    override fun Content() {
        LaunchedEffect(Unit) { load() }
        val l = remotes
        Page("网盘", "rclone · OneDrive / Google Drive / Dropbox / S3 / WebDAV…", actions = {
            IconBtn(Ic.Plus, "添加网盘", { add() })
            IconBtn(Ic.Refresh, "定时同步", { Nav.push(SyncListScreen()) })
        }) { mod ->
            when {
                !Rclone.available -> Centered("这台手机用不了内置 rclone", "只支持 ARM 64 位 / 32 位 CPU")
                l == null -> Loading()
                else -> Column(Modifier.fillMaxSize().then(mod).verticalScroll(rememberScrollState())) {
                    if (err != null) Text(err!!, color = C.Red, fontSize = 12.sp, modifier = Modifier.padding(16.dp))
                    if (l.isEmpty()) Text("还没有网盘。点右上角 + 添加：选类型，按提示填；需要网页登录的会自动打开浏览器，登录完回到云匣就好。",
                        fontSize = 13.sp, color = C.Text3, modifier = Modifier.padding(18.dp))
                    else CardGroup("我的网盘") {
                        l.forEach { r ->
                            ArrowRow(r.name, Rclone.TYPES.firstOrNull { it.first == r.type }?.second ?: r.type, Ic.Globe) { open(r) }
                        }
                    }
                    CardGroup {
                        ArrowRow("添加网盘", "70 多种存储", Ic.Plus) { add() }
                        ArrowRow("定时同步", "本地文件夹自动同步到网盘 / NAS", Ic.Refresh) { Nav.push(SyncListScreen()) }
                    }
                    var rv by remember { mutableStateOf("") }
                    LaunchedEffect(Unit) { rv = io { Rclone.version().substringAfter("rclone ").substringBefore('\n') } }
                    Text("由 rclone $rv 提供（MIT 许可，rclone.org）。账号令牌只保存在云匣私有目录。",
                        fontSize = 11.sp, color = C.Text3, modifier = Modifier.padding(18.dp))
                }
            }
        }
    }

    private fun open(r: Rclone.Remote) = Ui.choose(r.name, listOf("浏览", "删除这个网盘")) { i ->
        if (i == 0) Ui.task("正在连接 ${r.name}…") {
            val c = io { Rclone.serve(r.name) }
            val fs = io { RemoteFs.open(c) }
            Nav.push(RemoteBrowserScreen(c, fs, fm))
        } else Ui.confirm("删除网盘「${r.name}」？", "只删除云匣里的配置，网盘上的文件不受影响。", "删除", danger = true) {
            Ui.task("正在删除…") { io { Rclone.delete(r.name) }; load() }
        }
    }

    private fun add() {
        val types = Rclone.TYPES
        Ui.choose("选择类型", types.map { it.second + if (it.third.isNotEmpty()) " · " + it.third else "" } + "其他类型（手动输入 rclone 类型名）") { i ->
            val pickName = { type: String, label: String ->
                Ui.input("给它起个名字", label.replace(Regex("[^A-Za-z0-9\u4e00-\u9fa5_-]"), "").ifEmpty { type }, "只能用字母、数字、中文、- 和 _") { n ->
                    val name = n.trim().replace(Regex("[^A-Za-z0-9\u4e00-\u9fa5_-]"), "_")
                    if (name.isEmpty()) return@input
                    Ui.task("正在开始…") {
                        val q = io { Rclone.createStart(name, type) }
                        if (q == null) { Ui.toast("已添加"); load() } else ask(name, q)
                    }
                }
            }
            if (i < types.size) pickName(types[i].first, types[i].second)
            else Ui.input("rclone 类型名", "", "如 koofr、sharefile、zoho…（见 rclone.org/overview）") { t -> if (t.isNotBlank()) pickName(t.trim(), t.trim()) }
        }
    }

    /** One question of rclone's config conversation. */
    private fun ask(name: String, q: Rclone.Question) {
        val zhHelp = translateHelp(q)
        Ui.dialog.value = {
            var v by remember { mutableStateOf(q.default) }
            MxDialog(q.name, null) {
                Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState())) {
                    if (q.error.isNotEmpty()) Text(q.error, color = C.Red, fontSize = 12.sp, raw = true)
                    if (zhHelp != null) Text(zhHelp, fontSize = 13.sp, color = C.Text2)
                    Text(q.help.take(600), fontSize = 12.sp, color = C.Text3, raw = true, modifier = Modifier.padding(top = 4.dp, bottom = 8.dp))
                    if (q.examples.isNotEmpty()) q.examples.take(30).forEach { (value, help) ->
                        Column(Modifier.fillMaxWidth().clickable { v = value }.background(if (v == value) C.BlueSoft else androidx.compose.ui.graphics.Color.Transparent, RoundedCornerShape(10.dp)).padding(8.dp)) {
                            Text(value.ifEmpty { "（空）" }, fontSize = 14.sp, color = C.Text, raw = true)
                            if (help.isNotBlank()) Text(help.lines().first().take(120), fontSize = 11.sp, color = C.Text3, raw = true)
                        }
                    }
                    if (!(q.exclusive && q.examples.isNotEmpty())) { Spacer(Modifier.height(6.dp)); Field(v, { v = it }, if (q.required) "必填" else "可以留空", password = q.password) }
                }
                DialogButtons("下一步", cancel = "放弃") {
                    if (q.required && v.isBlank()) { Ui.toast("这一项必填"); return@DialogButtons }
                    Ui.dismiss()
                    val oauth = q.name == "config_is_local" && v == "true"
                    Ui.task(if (oauth) "请在浏览器里登录，完成后回到云匣…" else "…") {
                        val next = io { Rclone.answer(name, q, v) { url -> MainActivity.openUrl(url) } }
                        if (next == null) { Ui.toast("网盘「$name」已添加"); load() } else ask(name, next)
                    }
                }
            }
        }
    }

    /** Chinese hints for the questions people meet most often. */
    private fun translateHelp(q: Rclone.Question): String? = when (q.name) {
        "client_id", "client_secret" -> "一般留空（用 rclone 自带的）"
        "config_is_local" -> "选 true：云匣会打开浏览器让你登录"
        "config_fs_advanced" -> "要不要改高级设置？一般选 false"
        "config_type" -> "选账号类型（个人版一般选第一个）"
        "config_driveid" -> "选要用的那个盘"
        "url" -> "服务器地址，例如坚果云 https://dav.jianguoyun.com/dav/"
        "vendor" -> "服务类型：坚果云选 other，Nextcloud 选 nextcloud"
        "user" -> "用户名 / 账号"
        "pass", "password" -> "密码（坚果云要用「应用密码」）"
        "provider" -> "服务商：阿里云 OSS 选 Alibaba，腾讯云 COS 选 TencentCOS，七牛选 Qiniu"
        "access_key_id" -> "AccessKey ID"
        "secret_access_key" -> "AccessKey Secret"
        "region" -> "地域，不清楚就留空或选默认"
        "endpoint" -> "接入地址（Endpoint），服务商控制台里能看到"
        "host" -> "服务器地址（IP 或域名）"
        "port" -> "端口，留空用默认"
        "scope" -> "权限范围：一般选第一个（完全访问）"
        "root_folder_id", "service_account_file" -> "一般留空"
        "bearer_token" -> "一般留空"
        else -> null
    }
}

// ================================================================================================
// 定时同步
// ================================================================================================

class SyncListScreen : Screen() {
    private var gen by mutableStateOf(0)
    override fun onResume() { gen++ }
    @Composable
    override fun Content() {
        @Suppress("UNUSED_VARIABLE") val g = gen
        val l = SyncTasks.all
        Page("定时同步", actions = { IconBtn(Ic.Plus, "新建", { Nav.push(SyncEditScreen(null)) }) }) { mod ->
            if (l.isEmpty()) Centered("还没有同步任务", "比如每天晚上把相册备份到网盘或 NAS") { Spacer(Modifier.height(12.dp)); PrimaryButton("新建同步任务") { Nav.push(SyncEditScreen(null)) } }
            else LazyColumn(Modifier.fillMaxSize().then(mod)) {
                items(l, key = { it.id }) { t ->
                    ListRow(t.name.ifEmpty { t.src.substringAfterLast('/') }, "${t.src} → ${t.targetLabel} · 每 ${t.hours} 小时" +
                        (if (t.lastRun > 0) " · 上次 ${FileOps.date(t.lastRun)} ${if (t.lastOk) "✓" else "✗ " + t.lastMsg}" else "") + if (!t.enabled) " · 已暂停" else "",
                        icon = Ic.Refresh, iconTint = if (t.lastOk) C.Blue else C.Red) {
                        Ui.choose(t.name.ifEmpty { t.src }, listOf("立即同步一次", "编辑", if (t.enabled) "暂停" else "恢复", "删除")) { i ->
                            when (i) {
                                0 -> { SyncTasks.runNow(t); Ui.toast("已开始，在后台进行") }
                                1 -> Nav.push(SyncEditScreen(t))
                                2 -> { SyncTasks.save(t.copy(enabled = !t.enabled)); gen++ }
                                else -> Ui.confirm("删除同步任务？", "不会删除任何文件。", "删除", danger = true) { SyncTasks.remove(t); gen++ }
                            }
                        }
                    }
                }
            }
        }
    }
}

class SyncEditScreen(private val old: SyncTasks.Task?) : Screen() {
    private var name by mutableStateOf(old?.name ?: "")
    private var src by mutableStateOf(old?.src ?: "")
    private var target by mutableStateOf(old?.target ?: "")
    private var mode by mutableStateOf(old?.mode ?: "copy")
    private var hours by mutableStateOf(old?.hours ?: 24)
    private var wifi by mutableStateOf(old?.wifiOnly ?: true)
    private var charging by mutableStateOf(old?.chargingOnly ?: false)

    @Composable
    override fun Content() {
        Page(if (old == null) "新建同步任务" else "编辑同步任务") { _ ->
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                Column(Modifier.padding(12.dp)) { Field(name, { name = it }, "名字（可不填）") }
                CardGroup {
                    ArrowRow("本地文件夹", src.ifEmpty { "点按选择" }, Ic.Folder) { Nav.push(PickFileScreen("选择本地文件夹", accept = { false }, pickDir = true) { src = it.path }) }
                    ArrowRow("同步到", if (target.isEmpty()) "点按选择" else SyncTasks.Task("", "", "", target, "", 1, true, false).targetLabel, Ic.Upload) { pickTarget() }
                    ArrowRow("方式", SyncTasks.MODES.first { it.first == mode }.second, Ic.Swap) { Ui.choose("方式", SyncTasks.MODES.map { it.second }) { mode = SyncTasks.MODES[it].first } }
                    ArrowRow("多久一次", "每 $hours 小时") { val o = listOf(1, 3, 6, 12, 24, 72, 168); Ui.choose("多久一次", o.map { if (it < 24) "每 $it 小时" else "每 ${it / 24} 天" }) { hours = o[it] } }
                }
                CardGroup("条件") {
                    CheckRow("只在连 Wi-Fi（不计流量）时同步", wifi) { wifi = it }
                    CheckRow("只在充电时同步", charging) { charging = it }
                }
                Text("系统会在满足条件时自动跑，时间不一定很准（省电机制）。镜像和双向同步可能删除文件，第一次建议先用「只上传新增和改过的」。",
                    fontSize = 12.sp, color = C.Text3, modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp))
                Column(Modifier.padding(12.dp)) {
                    PrimaryButton("保存", Modifier.fillMaxWidth(), enabled = src.isNotEmpty() && target.isNotEmpty()) {
                        SyncTasks.save(SyncTasks.Task(old?.id ?: System.currentTimeMillis().toString(), name.trim(), src, target, mode, hours, wifi, charging,
                            lastRun = old?.lastRun ?: 0, lastOk = old?.lastOk ?: true, lastMsg = old?.lastMsg ?: "", resynced = old?.resynced == true && old.target == target && old.src == src))
                        Nav.pop(); Ui.toast("已保存")
                    }
                }
            }
        }
    }

    private fun pickTarget() {
        val remotes = try { Rclone.remotes() } catch (_: Throwable) { emptyList() }
        val conns = Conn.all
        val opts = remotes.map { "网盘：${it.name}" } + conns.map { "连接：${it.title}（${it.type.uppercase()}）" } + "本地另一个文件夹（如 SD 卡、U 盘）"
        if (opts.size == 1) Ui.toast("还没有网盘或远程连接，可以先去「网盘」或「远程连接」添加")
        Ui.choose("同步到", opts) { i ->
            when {
                i < remotes.size -> Ui.input("网盘里的文件夹", "YunKit/" + src.substringAfterLast('/'), "会自动创建") { p -> target = "remote:${remotes[i].name}:${p.trim().trimStart('/')}" }
                i < remotes.size + conns.size -> { val c = conns[i - remotes.size]; Ui.input("服务器上的文件夹", c.path.trimEnd('/') + "/" + src.substringAfterLast('/'), "") { p -> target = "conn:${c.id}:${p.trim()}" } }
                else -> Nav.push(PickFileScreen("选择目标文件夹", accept = { false }, pickDir = true) { target = "local:" + it.path })
            }
        }
    }
}
