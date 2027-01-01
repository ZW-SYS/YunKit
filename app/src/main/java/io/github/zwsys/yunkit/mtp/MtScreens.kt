package io.github.zwsys.yunkit.mtp

import android.app.AlertDialog
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.ui.draw.clip
import kotlinx.coroutines.launch
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import io.github.zwsys.yunkit.ui.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.zwsys.yunkit.screens.PickFileScreen
import io.github.zwsys.yunkit.screens.TextEditorScreen
import io.github.zwsys.yunkit.ui.C
import io.github.zwsys.yunkit.ui.Centered
import io.github.zwsys.yunkit.ui.IconBtn
import io.github.zwsys.yunkit.ui.Ic
import io.github.zwsys.yunkit.ui.Line
import io.github.zwsys.yunkit.ui.Nav
import io.github.zwsys.yunkit.ui.Page
import io.github.zwsys.yunkit.ui.Screen
import io.github.zwsys.yunkit.ui.Ui
import io.github.zwsys.yunkit.ui.io
import java.io.File

// ================================================================================================
// 插件管理
// ================================================================================================

class MtPluginsScreen(private val startTab: Int = 0) : Screen() {
    private var list by mutableStateOf(MtPlugins.list())
    private var ver by mutableIntStateOf(0)
    private var tab by mutableIntStateOf(startTab)
    private var query by mutableStateOf("")
    private var cat by mutableStateOf("全部")

    companion object {
        /** Install flow used by the file manager when a .mtp is tapped. */
        fun installFile(f: File, after: () -> Unit = {}) {
            Ui.task("正在读取插件…") {
                val p = io { MtPlugins.inspect(f) }
                val old = MtPlugins.list().firstOrNull { it.id == p.id }
                val what = buildString {
                    appendLine(p.description.ifEmpty { "（没有说明）" }); appendLine()
                    appendLine("ID：${p.id}")
                    appendLine("版本：${p.versionName}（${p.versionCode}）" + (old?.let { "，已安装 ${it.versionName}" } ?: ""))
                    append("插件系统：v${p.sdk}" + if (p.sdk <= 2) "（需要在手机上编译 Java 源码，第一次可能要十几秒）" else "")
                    appendLine(); appendLine(); append("插件的代码会在云匣里运行，能联网、读写云匣能访问的文件。只安装你信任的插件。")
                }
                Ui.confirm((if (old != null) "更新插件：" else "安装插件：") + p.name, what, if (old != null) "更新" else "安装") {
                    Ui.task("正在安装 ${p.name}…") {
                        val r = io { MtPlugins.install(f) { Ui.progress(it) } }
                        after()
                        Ui.message("已安装", "${r.name} ${r.versionName}\n\n" + exportsText(r), "查看插件") { Nav.push(MtPluginsScreen()) }
                    }
                }
            }
        }

        fun exportsText(p: MtPlugins.Plugin): String {
            val e = try { MtPlugins.exportsOf(p) } catch (t: Throwable) { return "加载失败：${Ui.errText(t)}" }
            if (e.isEmpty()) return "没有可用的功能（可能是不支持的接口，详情看插件日志）。"
            return e.groupBy { it.kind }.entries.joinToString("\n") { (k, l) -> "$k：" + l.joinToString("、") { it.label } } +
                "\n\n翻译引擎：APK「翻译模式」里使用。\n快捷功能：文本编辑器底部的 ⚡ 按钮。\n工具菜单：文本编辑器顶栏的拼图按钮，或文件长按 → 更多 → 插件…\n浮动菜单：在编辑器里选中文字后出现。"
        }

        fun kindsOf(p: MtPlugins.Plugin): List<String> = try { MtPlugins.exportsOf(p).map { it.kind }.distinct() } catch (_: Throwable) { emptyList() }
    }

    @Composable
    override fun Content() {
        @Suppress("UNUSED_EXPRESSION") ver
        androidx.compose.runtime.LaunchedEffect(Unit) { if (MtStore.items.value == null) MtStore.refresh() }
        Page("插件与商店", "兼容 MT 管理器插件 v2 / v3", actions = {
            IconBtn(Ic.Refresh, "刷新商店", { MtStore.refresh(force = true) })
            IconBtn(Ic.Plus, "导入 .mtp", {
                Nav.push(PickFileScreen("选择 MT 插件（.mtp）", accept = { it.name.endsWith(".mtp", true) }) { f -> installFile(f) { list = MtPlugins.list() } })
            })
        }) { mod ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
                val upd = MtStore.updatesFor(list).size
                TabChip(if (upd > 0) "已安装 · ↑$upd" else "已安装（${list.size}）", tab == 0) { tab = 0 }
                TabChip("商店", tab == 1) { tab = 1 }
                TabChip("仓库", tab == 2) { tab = 2 }
            }
            when (tab) {
                0 -> Installed(mod)
                1 -> Store(mod)
                else -> Repos(mod)
            }
        }
    }

    @Composable
    private fun TabChip(t: String, on: Boolean, onClick: () -> Unit) {
        Text(t, fontSize = 14.sp, color = if (on) androidx.compose.ui.graphics.Color.White else C.Text2, fontWeight = if (on) FontWeight.Medium else FontWeight.Normal,
            modifier = Modifier.padding(end = 8.dp).background(if (on) C.Blue else C.Fill, androidx.compose.foundation.shape.RoundedCornerShape(16.dp))
                .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 7.dp))
    }

    @Composable
    private fun PluginIcon(p: MtPlugins.Plugin?, name: String) {
        val bmp = androidx.compose.runtime.remember(p?.dir?.path) { p?.icon?.let { try { BitmapFactory.decodeFile(it.path)?.asImageBitmap() } catch (_: Throwable) { null } } }
        if (bmp != null) Image(bmp, null, Modifier.size(46.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp)))
        else Box(Modifier.size(46.dp).background(MtStore.colorFor(name), androidx.compose.foundation.shape.RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
            Text(name.trim().take(1).uppercase(), fontSize = 20.sp, fontWeight = FontWeight.Bold, color = androidx.compose.ui.graphics.Color.White)
        }
    }

    @Composable
    private fun Tag(t: String) = Text(t, fontSize = 11.sp, color = C.Blue, modifier = Modifier.padding(end = 6.dp, top = 4.dp)
        .background(C.BlueSoft, androidx.compose.foundation.shape.RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 2.dp))

    @Composable
    private fun Installed(mod: Modifier) {
        LazyColumn(Modifier.fillMaxSize().then(mod), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 4.dp),
            verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp)) {
            if (list.isEmpty()) item {
                Centered("还没有安装插件", "去「商店」一键下载，或点右上角 + 导入 .mtp 文件。\n支持翻译引擎、文本编辑器快捷功能 / 工具菜单 / 浮动菜单、插件设置。") {
                    Spacer(Modifier.height(12.dp)); io.github.zwsys.yunkit.ui.PrimaryButton("打开商店") { tab = 1 }
                }
            }
            items(list.size) { i ->
                val p = list[i]
                val upd = MtStore.updatesFor(list)[p.id]
                Column(Modifier.fillMaxWidth().background(C.Card, androidx.compose.foundation.shape.RoundedCornerShape(16.dp)).clickable { menu(p) }.padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PluginIcon(p, p.name)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(p.name + "  " + p.versionName, fontSize = 15.sp, color = if (p.enabled) C.Text else C.Text3, fontWeight = FontWeight.Medium, maxLines = 1)
                            if (p.description.isNotEmpty()) Text(p.description, fontSize = 12.sp, color = C.Text2, maxLines = 2, lineHeight = 16.sp)
                        }
                        if (p.mainPreference != null) IconBtn(Ic.Settings, "设置", { MtPrefs.open(p, null) })
                        top.yukonga.miuix.kmp.basic.Switch(p.enabled, { on -> MtPlugins.setEnabled(p, on); list = MtPlugins.list() })
                    }
                    Row(Modifier.padding(start = 58.dp)) {
                        Tag("v${p.sdk}")
                        kindsOf(p).forEach { Tag(it) }
                        if (!p.enabled) Tag("已停用")
                    }
                    if (upd != null) io.github.zwsys.yunkit.ui.PrimaryButton("更新到 ${upd.versionName}", Modifier.fillMaxWidth().padding(top = 10.dp)) { MtStore.install(upd) { list = MtPlugins.list() } }
                }
            }
        }
    }

    @Composable
    private fun Store(mod: Modifier) {
        val all = MtStore.items.value
        val cats = listOf("全部") + (all?.map { it.category }?.distinct()?.sorted() ?: emptyList())
        Column(Modifier.padding(horizontal = 12.dp)) {
            Box(Modifier.fillMaxWidth().background(C.Fill, androidx.compose.foundation.shape.RoundedCornerShape(10.dp))) { io.github.zwsys.yunkit.screens.SmallField(query, { query = it }, "搜索插件…") }
            Row(Modifier.padding(vertical = 8.dp).horizontalScroll(androidx.compose.foundation.rememberScrollState())) { cats.forEach { c -> io.github.zwsys.yunkit.ui.Chip(c, cat == c) { cat = c } } }
        }
        when {
            all == null -> io.github.zwsys.yunkit.ui.Loading(MtStore.status.value.ifEmpty { "正在读取插件仓库…" })
            all.isEmpty() -> Centered("商店暂时是空的", MtStore.status.value.ifEmpty { "检查网络后点右上角刷新" })
            else -> {
                val q = query.trim()
                val shown = all.filter { (cat == "全部" || it.category == cat) && (q.isEmpty() || it.name.contains(q, true) || it.description.contains(q, true) || it.author.contains(q, true)) }
                LazyColumn(Modifier.fillMaxSize().then(mod), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp)) {
                    items(shown.size) { i ->
                        val it = shown[i]
                        val inst = list.firstOrNull { p -> p.id == it.id }
                        Column(Modifier.fillMaxWidth().background(C.Card, androidx.compose.foundation.shape.RoundedCornerShape(16.dp)).padding(14.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                PluginIcon(inst, it.name)
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(it.name + if (it.versionName.isNotEmpty()) "  ${it.versionName}" else "", fontSize = 15.sp, color = C.Text, fontWeight = FontWeight.Medium, maxLines = 1)
                                    Text("${it.category} · ${it.author}", fontSize = 11.sp, color = C.Blue)
                                    if (it.description.isNotEmpty()) Text(it.description, fontSize = 12.sp, color = C.Text2, maxLines = 3, lineHeight = 16.sp)
                                }
                            }
                            Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text((if (it.size > 0) io.github.zwsys.yunkit.fs.FileOps.size(it.size) + " · " else "") + (if (it.sdk > 0) "插件 v${it.sdk} · " else "") + "来自 ${it.repo}",
                                    fontSize = 11.sp, color = C.Text3, modifier = Modifier.weight(1f).clickable { io.github.zwsys.yunkit.MainActivity.openUrl(it.home) }, maxLines = 1)
                                val label = when {
                                    inst == null -> "安装"
                                    it.versionCode > inst.versionCode -> "更新"
                                    else -> "重新安装"
                                }
                                if (inst == null || it.versionCode > inst.versionCode) io.github.zwsys.yunkit.ui.PrimaryButton(label) { MtStore.install(it) { list = MtPlugins.list() } }
                                else io.github.zwsys.yunkit.ui.SecondaryButton("已安装 ✓") { MtStore.install(it) { list = MtPlugins.list() } }
                            }
                        }
                    }
                    item {
                        Text("商店里的插件都由各自作者在 GitHub 公开发布，云匣只帮你从作者的发布页下载，不转存、不修改。插件会在云匣里运行，请只装你信任的。",
                            fontSize = 11.sp, color = C.Text3, modifier = Modifier.padding(vertical = 12.dp))
                    }
                }
            }
        }
    }

    @Composable
    private fun Repos(mod: Modifier) {
        LazyColumn(Modifier.fillMaxSize().then(mod), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 4.dp),
            verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp)) {
            item {
                io.github.zwsys.yunkit.ui.PrimaryButton("添加 GitHub 仓库", Modifier.fillMaxWidth()) {
                    Ui.input("添加 GitHub 仓库", "", "作者/仓库名，或仓库链接（里面的 Release 或文件里有 .mtp）") { raw ->
                        val r = MtStore.normalizeRepo(raw) ?: run { Ui.toast("格式不对，例如 guobao2333/MT-Plugin"); return@input }
                        MtStore.repos = (MtStore.repos + r).distinct(); ver++; MtStore.refresh(force = true); Ui.toast("已添加 $r，正在刷新商店")
                    }
                }
            }
            item { RepoCard("云匣插件仓库", MtStore.INDEX_REPO, "收录作者公开发布的 MT 插件（${MtStore.items.value?.count { it.fromIndex } ?: 0} 个）", removable = false) }
            items(MtStore.repos.size) { i ->
                val r = MtStore.repos[i]
                RepoCard(r.substringAfter('/'), r, "${MtStore.items.value?.count { it.repo == r && !it.fromIndex } ?: 0} 个插件", removable = true)
            }
            item {
                Text("想把自己的插件放进云匣仓库？在 github.com/ZW-SYS/YunKit 提 Issue 或改 plugins/sources.json。", fontSize = 11.sp, color = C.Text3, modifier = Modifier.padding(vertical = 10.dp))
            }
        }
    }

    @Composable
    private fun RepoCard(title: String, repo: String, sub: String, removable: Boolean) {
        Row(Modifier.fillMaxWidth().background(C.Card, androidx.compose.foundation.shape.RoundedCornerShape(16.dp)).clickable { io.github.zwsys.yunkit.MainActivity.openUrl("https://github.com/$repo") }.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, fontSize = 15.sp, color = C.Text, fontWeight = FontWeight.Medium)
                Text("github.com/$repo", fontSize = 12.sp, color = C.Blue)
                Text(sub, fontSize = 11.sp, color = C.Text3)
            }
            if (removable) IconBtn(Ic.Delete, "移除", { Ui.confirm("移除仓库 $repo？", "已安装的插件不受影响。", "移除", danger = true) { MtStore.repos = MtStore.repos - repo; ver++; MtStore.refresh(force = true) } }, tint = C.Red)
        }
    }

    private fun menu(p: MtPlugins.Plugin) {
        val opts = listOfNotNull(if (p.mainPreference != null) "设置" else null, "功能与用法", if (p.enabled) "停用" else "启用", "查看日志", "卸载")
        Ui.choose(p.name, opts) { i ->
            when (opts[i]) {
                "设置" -> MtPrefs.open(p, null)
                "功能与用法" -> Ui.message(p.name, exportsText(p))
                "停用", "启用" -> { MtPlugins.setEnabled(p, !p.enabled); list = MtPlugins.list() }
                "查看日志" -> { if (!p.log.exists()) p.log.writeText(""); Nav.push(TextEditorScreen.forFile(p.log, p.name + " 日志", p.log.path, readOnly = true)) }
                "卸载" -> Ui.confirm("卸载 ${p.name}？", "插件的设置也会一起删除。", "卸载", danger = true) { MtPlugins.uninstall(p); list = MtPlugins.list() }
            }
        }
    }
}

/**
 * 插件商店: the 云匣 plugin index (plugins/index.json in ZW-SYS/YunKit — authors' own GitHub downloads)
 * plus any GitHub repositories the user adds (their Releases' .mtp assets, else .mtp files in the repo).
 */
object MtStore {
    const val INDEX_REPO = "ZW-SYS/YunKit"
    class Item(val id: String?, val name: String, val description: String, val versionName: String, val versionCode: Int, val sdk: Int,
               val size: Long, val author: String, val repo: String, val url: String, val home: String, val fromIndex: Boolean) {
        val category: String get() {
            val t = "$name $description"
            return when {
                Regex("翻译|Translat|DeepL", RegexOption.IGNORE_CASE).containsMatchIn(t) -> "翻译"
                Regex("AI|DeepSeek|GPT|Claude|Gemini|智能", RegexOption.IGNORE_CASE).containsMatchIn(t) -> "AI"
                Regex("编辑|Editor|转换|编码|字符|格式", RegexOption.IGNORE_CASE).containsMatchIn(t) -> "编辑器"
                else -> "工具"
            }
        }
    }

    val items = mutableStateOf<List<Item>?>(null)
    val status = mutableStateOf("")
    private var last = 0L

    var repos: List<String>
        get() = io.github.zwsys.yunkit.fs.Prefs.getString("mtp_repos")?.split('\n')?.filter { it.isNotBlank() } ?: emptyList()
        set(v) = io.github.zwsys.yunkit.fs.Prefs.putString("mtp_repos", v.joinToString("\n"))

    fun normalizeRepo(raw: String): String? {
        val t = raw.trim().removeSuffix("/").removeSuffix(".git")
        val m = Regex("(?:github\\.com/)?([A-Za-z0-9_.-]+)/([A-Za-z0-9_.-]+)").find(t) ?: return null
        return m.groupValues[1] + "/" + m.groupValues[2]
    }

    private val palette = listOf(0xFF3482FF, 0xFF12B886, 0xFFF08C00, 0xFF7048E8, 0xFFE64980, 0xFF0CA678, 0xFF1C7ED6, 0xFFD9480F)
    fun colorFor(name: String) = androidx.compose.ui.graphics.Color(palette[(name.hashCode() and 0x7fffffff) % palette.size])

    /** installed id → newer store item */
    fun updatesFor(installed: List<MtPlugins.Plugin>): Map<String, Item> {
        val l = items.value ?: return emptyMap()
        return installed.mapNotNull { p -> l.filter { it.id == p.id && it.versionCode > p.versionCode }.maxByOrNull { it.versionCode }?.let { p.id to it } }.toMap()
    }

    fun refresh(force: Boolean = false) {
        if (!force && items.value != null && System.currentTimeMillis() - last < 10 * 60_000) return
        status.value = "正在读取插件仓库…"
        if (force) items.value = null
        Ui.scope.launch {
            try {
                val out = io {
                    val r = ArrayList<Item>()
                    try {
                        val j = org.json.JSONObject(io.github.zwsys.yunkit.net.Http.getGh(
                            "https://raw.githubusercontent.com/$INDEX_REPO/main/plugins/index.json"))
                        val a = j.getJSONArray("plugins")
                        for (i in 0 until a.length()) {
                            val o = a.getJSONObject(i)
                            r += Item(o.optString("id").ifEmpty { null }, o.optString("name"), unesc(o.optString("description")), o.optString("versionName"), o.optInt("versionCode"),
                                o.optInt("sdk"), o.optLong("size"), o.optString("author"), o.optString("repo"), o.optString("url"), o.optString("home"), true)
                        }
                    } catch (t: Throwable) { status.value = "云匣插件仓库读取失败：${Ui.errText(t)}" }
                    for (repo in repos) try { r += scanRepo(repo) } catch (t: Throwable) { status.value = "$repo 读取失败：${Ui.errText(t)}" }
                    r.distinctBy { it.url }
                }
                items.value = out; last = System.currentTimeMillis()
                if (out.isNotEmpty()) status.value = ""
            } catch (t: Throwable) { items.value = emptyList(); status.value = Ui.errText(t) }
        }
    }

    /** A user-added repo: newest .mtp per name from its Releases, else the .mtp files in the default branch. */
    private fun scanRepo(repo: String): List<Item> {
        val H = io.github.zwsys.yunkit.net.Http
        val out = ArrayList<Item>()
        val rels = org.json.JSONArray(H.get("https://api.github.com/repos/$repo/releases?per_page=30", mapOf("Accept" to "application/vnd.github+json")))
        val seen = HashSet<String>()
        for (i in 0 until rels.length()) {
            val rel = rels.getJSONObject(i); val assets = rel.optJSONArray("assets") ?: continue
            for (k in 0 until assets.length()) {
                val a = assets.getJSONObject(k); val n = a.optString("name")
                if (!n.endsWith(".mtp", true)) continue
                val key = n.substringBeforeLast('.').replace(Regex("[_-]?v?\\d.*$"), "").ifEmpty { n }
                if (!seen.add(key)) continue
                out += Item(null, key, rel.optString("name").takeIf { it != key } ?: "", rel.optString("tag_name"), 0, 0, a.optLong("size"),
                    repo.substringBefore('/'), repo, a.optString("browser_download_url"), "https://github.com/$repo", false)
            }
        }
        if (out.isEmpty()) {
            val info = org.json.JSONObject(H.get("https://api.github.com/repos/$repo"))
            val br = info.optString("default_branch", "main")
            val tree = org.json.JSONObject(H.get("https://api.github.com/repos/$repo/git/trees/$br?recursive=1")).optJSONArray("tree") ?: org.json.JSONArray()
            for (i in 0 until tree.length()) {
                val t = tree.getJSONObject(i); val path = t.optString("path")
                if (!path.endsWith(".mtp", true)) continue
                out += Item(null, path.substringAfterLast('/').removeSuffix(".mtp"), info.optString("description"), "", 0, 0, t.optLong("size"),
                    repo.substringBefore('/'), repo, "https://raw.githubusercontent.com/$repo/$br/" + path.split('/').joinToString("/") { java.net.URLEncoder.encode(it, "UTF-8").replace("+", "%20") },
                    "https://github.com/$repo", false)
            }
        }
        return out
    }

    /** Plugin descriptions straight from .mtl files may still carry \\n / \\t escapes. */
    fun unesc(s: String) = s.replace("\\r", "").replace("\\n", "\n").replace("\\t", "  ").replace(Regex("\n{3,}"), "\n\n").trim()

    fun install(it: Item, after: () -> Unit) = Ui.task("正在下载 ${it.name}…") {
        val f = File(io.github.zwsys.yunkit.fs.FileOps.cacheDir("mtp-dl"), (it.id ?: it.name).replace(Regex("[^A-Za-z0-9_.\\u4e00-\\u9fa5-]"), "_") + ".mtp")
        io { io.github.zwsys.yunkit.net.Http.downloadGh(it.url, f, { r -> Ui.progress("正在下载 ${it.name}（$r）…") }) { d, t -> Ui.progress(if (t > 0) "${io.github.zwsys.yunkit.fs.FileOps.size(d)} / ${io.github.zwsys.yunkit.fs.FileOps.size(t)}" else io.github.zwsys.yunkit.fs.FileOps.size(d)) } }
        MtPluginsScreen.installFile(f, after)
    }
}

// ================================================================================================
// 插件设置界面（v2 / v3 的 PluginPreference）
// ================================================================================================

object MtPrefs {
    class Item(val type: String, var title: CharSequence, val key: String?) {
        var summary: CharSequence? = null; var summaryOn: CharSequence? = null; var summaryOff: CharSequence? = null
        var def: Any? = null; var url: String? = null; var valueAsSummary = false; var inputType = 0; var validator: Any? = null
        var visible = true; var enabled = true; var onClick: Any? = null; var intercept: Any? = null; var hint: CharSequence? = null
        val options = ArrayList<Triple<CharSequence, String?, CharSequence?>>()
        lateinit var proxy: Any
    }

    fun open(p: MtPlugins.Plugin, className: String?) {
        val cn = className ?: p.mainPreference ?: run { Ui.toast("这个插件没有设置界面"); return }
        try { Nav.push(PrefScreen(p, cn)) } catch (t: Throwable) { Ui.error(t) }
    }

    class PrefScreen(val p: MtPlugins.Plugin, val cn: String) : Screen() {
        private var title by mutableStateOf(p.name)
        private var subtitle by mutableStateOf<String?>(null)
        private var items by mutableStateOf<List<Item>>(emptyList())
        private var err by mutableStateOf<String?>(null)
        private var tick by mutableIntStateOf(0)
        private val prefs = MtPlugins.prefs(p)
        private val ctx = MtPlugins.context(p)
        private val ui by lazy { MtUi((ctx as? bin.mt.plugin.api.PluginContext) ?: MtContextV3(p)) }
        private var changeListener: Any? = null
        private var local: Any? = null

        init { MtDialogs.registerServices(); build() }

        private fun str(v: Any?): CharSequence? {
            val s = v as? CharSequence ?: return null
            val t = s.toString()
            if (t.length > 2 && t.startsWith("{") && t.endsWith("}")) {
                if (local != null) try { (MtReflect.call(local!!, "get", t.substring(1, t.length - 1)) as? String)?.let { if (it != t && it.isNotEmpty()) return it } } catch (_: Throwable) {}
                if (s is String) return MtPlugins.res(p, t)   // MT: only String is localised, other CharSequences stay verbatim
            }
            return s
        }

        private fun build() {
            try {
                val cl = MtPlugins.loader(p)
                val c = cl.loadClass(cn)
                val obj = c.getDeclaredConstructor().apply { isAccessible = true }.newInstance()
                val builderIfc = cl.loadClass(if (p.sdk <= 2) "bin.mt.plugin.api.preference.PluginPreference\$Builder" else "bin.mt.plugin.api.preference.PluginPreference\$Builder")
                val out = ArrayList<Item>()
                fun itemProxy(it: Item, ifcName: String): Any {
                    val ifc = cl.loadClass("bin.mt.plugin.api.preference.PluginPreference\$$ifcName")
                    return java.lang.reflect.Proxy.newProxyInstance(cl, arrayOf(ifc)) { px, m, a0 ->
                        val a = a0 ?: emptyArray()
                        val o = MtReflect.objectMethod(px, m, a) { "Pref($ifcName)" }
                        if (o !== MtReflect.NO) return@newProxyInstance o
                        when (m.name) {
                            "summary" -> it.summary = str(a[0]); "summaryOn" -> it.summaryOn = str(a[0]); "summaryOff" -> it.summaryOff = str(a[0])
                            "defaultValue" -> it.def = a[0]; "url" -> it.url = a[0] as String?; "valueAsSummary" -> it.valueAsSummary = true
                            "inputType" -> it.inputType = a[0] as Int; "validator" -> it.validator = a[0]; "hint" -> it.hint = str(a[0])
                            "visible" -> it.visible = a[0] as Boolean; "enable" -> it.enabled = a[0] as Boolean
                            "onClick" -> it.onClick = a[0]; "interceptClick" -> it.intercept = a[0]
                            "addItem" -> { it.options += Triple(str(a[0]) ?: "", a[1] as String?, null)
                                return@newProxyInstance itemProxy(it, "List\$Item").also { ip -> /* Item.summary targets last option */ } }
                        }
                        if (ifcName == "List\$Item" && m.name == "summary") { val last = it.options.removeLastOrNull(); if (last != null) it.options += Triple(last.first, last.second, str(a[0])) }
                        if (m.returnType.isInstance(px)) px else MtReflect.default(m, px)
                    }
                }
                lateinit var bp: Any
                bp = java.lang.reflect.Proxy.newProxyInstance(cl, arrayOf(builderIfc)) { px, m, a0 ->
                    val a = a0 ?: emptyArray()
                    val o = MtReflect.objectMethod(px, m, a) { "PluginPreference.Builder" }
                    if (o !== MtReflect.NO) return@newProxyInstance o
                    fun add(type: String, ifc: String?): Any? {
                        val it = Item(type, str(a[0]) ?: "", a.getOrNull(1) as String?)
                        out += it
                        if (ifc == null) return null
                        it.proxy = itemProxy(it, ifc); return it.proxy
                    }
                    when (m.name) {
                        "title" -> { title = str(a[0]).toString(); px }
                        "subtitle" -> { subtitle = str(a[0]).toString(); px }
                        "setLocalString" -> { local = a[0]; null }
                        "addHeader" -> add("header", if (m.returnType == Void.TYPE) null else "Header")
                        "addText" -> add("text", "Text")
                        "addInput" -> add("input", "Input")
                        "addSwitch" -> add("switch", "Switch")
                        "addList" -> add("list", "List")
                        "onPreferenceChange" -> { changeListener = a[0]; px }
                        "onCreated" -> px
                        else -> if (m.returnType.isInstance(px)) px else MtReflect.default(m, px)
                    }
                }
                MtReflect.call(obj, "onBuild", ctx, bp)
                items = out
            } catch (t: Throwable) { MtPlugins.log(p, "设置界面 $cn 失败", t); err = Ui.errText(t) }
        }

        private fun itemObj(it: Item): Any {
            val cl = MtPlugins.loader(p)
            val ifc = try { cl.loadClass("bin.mt.plugin.api.preference.PluginPreference\$PreferenceItem") } catch (_: Throwable) { return it }
            return java.lang.reflect.Proxy.newProxyInstance(cl, arrayOf(ifc)) { px, m, a0 ->
                val a = a0 ?: emptyArray()
                when (m.name) {
                    "getKey" -> it.key; "getTitle" -> it.title; "getSummary" -> it.summary
                    "isEnabled" -> it.enabled; "setEnabled" -> { it.enabled = a[0] as Boolean; tick++; null }
                    "isVisible" -> it.visible; "setVisible" -> { it.visible = a[0] as Boolean; tick++; null }
                    "setTitle" -> { it.title = str(a[0]) ?: ""; tick++; null }
                    "setSummary" -> { it.summary = a[0] as CharSequence?; tick++; null }
                    else -> MtReflect.objectMethod(px, m, a) { "PreferenceItem" }.takeIf { r -> r !== MtReflect.NO } ?: MtReflect.default(m, px)
                }
            }
        }

        private fun changed(it: Item, v: Any?) { tick++; changeListener?.let { l -> try { MtReflect.call(l, "onChange", ui.pluginUI, itemObj(it), v) } catch (t: Throwable) { MtPlugins.log(p, "onChange", t) } } }

        private fun intercepted(it: Item): Boolean = it.intercept?.let { l -> try { MtReflect.call(l, "onClick", ui.pluginUI, itemObj(it)) as? Boolean } catch (t: Throwable) { MtPlugins.log(p, "interceptClick", t); false } } ?: false

        private fun click(it: Item) {
            if (!it.enabled || intercepted(it)) return
            when (it.type) {
                "text" -> when {
                    it.onClick != null -> try { MtReflect.call(it.onClick!!, "onClick", ui.pluginUI, itemObj(it)) } catch (t: Throwable) { Ui.error(t) }
                    it.url != null -> MtMain.browser(it.url!!)
                }
                "switch" -> { val v = !prefs.getBoolean(it.key, it.def as? Boolean ?: false); prefs.edit().putBoolean(it.key, v).apply(); changed(it, v) }
                "input" -> {
                    val cur = prefs.getString(it.key, it.def?.toString() ?: "") ?: ""
                    Ui.input(it.title.toString(), cur, it.hint?.toString() ?: it.summary?.toString() ?: "") { v ->
                        val err = it.validator?.let { va -> try { MtReflect.call(va, "validate", v) as String? } catch (_: Throwable) { null } }
                        if (err != null) { Ui.toast(err); return@input }
                        prefs.edit().putString(it.key, v).apply(); changed(it, v)
                    }
                }
                "list" -> {
                    if (it.options.isEmpty()) return
                    Ui.choose(it.title.toString(), it.options.map { o -> o.first.toString() + (o.third?.let { s -> "\n$s" } ?: "") }) { k ->
                        prefs.edit().putString(it.key, it.options[k].second).apply(); changed(it, it.options[k].second)
                    }
                }
            }
        }

        private fun summaryOf(it: Item): String? = when (it.type) {
            "switch" -> { val on = prefs.getBoolean(it.key, it.def as? Boolean ?: false); ((if (on) it.summaryOn else it.summaryOff) ?: it.summary)?.toString() }
            "input" -> if (it.valueAsSummary) prefs.getString(it.key, it.def?.toString() ?: "")?.ifEmpty { it.summary?.toString() } else it.summary?.toString()
            "list" -> { val v = prefs.getString(it.key, it.def?.toString()); it.options.firstOrNull { o -> o.second == v }?.first?.toString() ?: it.summary?.toString() }
            else -> it.summary?.toString()
        }

        @Composable
        override fun Content() {
            @Suppress("UNUSED_EXPRESSION") tick
            Page(title, subtitle ?: p.name, large = true) { mod ->
                if (err != null) { Centered("设置界面打不开", err); return@Page }
                LazyColumn(Modifier.fillMaxSize().then(mod)) {
                    val vis = items.filter { it.visible }
                    items(vis.size) { i ->
                        val it = vis[i]
                        if (it.type == "header") Text(it.title.toString(), fontSize = 13.sp, color = C.Blue, modifier = Modifier.padding(start = 18.dp, top = 18.dp, bottom = 6.dp))
                        else Row(Modifier.fillMaxWidth().clickable(enabled = it.enabled) { click(it) }.padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(it.title.toString(), fontSize = 16.sp, color = if (it.enabled) C.Text else C.Text3)
                                summaryOf(it)?.takeIf { s -> s.isNotEmpty() }?.let { s -> Text(s, fontSize = 13.sp, color = C.Text3) }
                            }
                            if (it.type == "switch") top.yukonga.miuix.kmp.basic.Switch(checked = prefs.getBoolean(it.key, it.def as? Boolean ?: false), onCheckedChange = { _ -> click(it) }, enabled = it.enabled)
                        }
                    }
                }
            }
        }
    }
}

// ================================================================================================
// 翻译模式里调用插件的翻译引擎
// ================================================================================================

object MtTranslate {
    /** Lets the user pick an engine and languages, then translates [texts] (id → source text). [done] gets id → translation. */
    fun run(texts: Map<Int, String>, done: (Map<Int, String>) -> Unit) {
        if (texts.isEmpty()) { Ui.toast("没有需要翻译的字符串"); return }
        MtDialogs.registerServices()
        val engines = MtPlugins.all(MtPlugins.KIND_TRANSLATE)
        if (engines.isEmpty()) {
            val installed = MtPlugins.list()
            if (installed.isEmpty()) Ui.confirm("还没有安装插件", "插件翻译需要带「翻译引擎」的 MT 插件，比如 DeepLX 翻译。可以在商店里直接下载。", "去商店") { Nav.push(MtPluginsScreen(startTab = 1)) }
            else Ui.confirm("已装的插件里没有翻译引擎", "你装了 ${installed.size} 个插件（" + installed.take(3).joinToString("、") { it.name } + (if (installed.size > 3) "…" else "") +
                "），但它们都不提供翻译引擎（可能是编辑器插件或已停用）。要用插件翻译，请再装一个翻译插件，比如商店里的 DeepLX 翻译。", "去商店") { Nav.push(MtPluginsScreen(startTab = 1)) }
            return
        }
        Ui.choose("选择翻译引擎（${texts.size} 条）", engines.map { it.label + " · " + it.plugin.name }) { i ->
            val e = engines[i]; val o = e.obj
            fun name(code: String) = try { MtReflect.call(o, "getLanguageDisplayName", code)?.toString()?.takeIf { it.isNotEmpty() && it != code } } catch (_: Throwable) { null } ?: MtLocal.LANGUAGE_NAMES[code] ?: code
            val src = try { @Suppress("UNCHECKED_CAST") (MtReflect.call(o, "loadSourceLanguages") as List<String>) } catch (t: Throwable) { Ui.error(t); return@choose }
            Ui.choose("源语言", src.map { "${name(it)}  ($it)" }) { si ->
                val from = src[si]
                val dst = try { @Suppress("UNCHECKED_CAST") (MtReflect.call(o, "loadTargetLanguages", from) as List<String>) } catch (t: Throwable) { Ui.error(t); return@choose }
                Ui.choose("目标语言", dst.map { "${name(it)}  ($it)" }) { ti -> translate(e, texts, from, dst[ti], done) }
            }
        }
    }

    private fun translate(e: MtPlugins.Export, texts: Map<Int, String>, from: String, to: String, done: (Map<Int, String>) -> Unit) {
        val o = e.obj
        val out = LinkedHashMap<Int, String>()
        Ui.task("正在用 ${e.label} 翻译…") {
            var failed: Throwable? = null
            try { MtReflect.call(o, "beforeStart") } catch (_: Throwable) {}
            io {
                try { MtReflect.call(o, "onStart") } catch (_: Throwable) {}
                val entries = texts.entries.toList()
                val batch = try { Class.forName("bin.mt.plugin.api.translation.BatchTranslationEngine", false, o.javaClass.classLoader).isInstance(o) } catch (_: Throwable) { false }
                var n = 0
                if (batch) {
                    val strategy = MtReflect.call(o, "createBatchingStrategy")
                    var i = 0
                    while (i < entries.size && failed == null) {
                        MtReflect.call(strategy!!, "reset")
                        val group = ArrayList<Map.Entry<Int, String>>()
                        while (i < entries.size) {
                            val ok = MtReflect.call(strategy, "tryAdd", entries[i].value) as Boolean
                            if (ok || group.isEmpty()) { group += entries[i]; i++ } else break
                        }
                        try {
                            @Suppress("UNCHECKED_CAST") val r = MtReflect.call(o, "batchTranslate", group.map { it.value }.toTypedArray(), from, to) as Array<String?>
                            group.forEachIndexed { k, en -> r.getOrNull(k)?.let { out[en.key] = it } }
                        } catch (t: Throwable) { if (!(try { MtReflect.call(o, "onError", t as? Exception ?: Exception(t)) as Boolean } catch (_: Throwable) { false })) failed = t }
                        n += group.size; Ui.progress("$n / ${entries.size}")
                    }
                } else for (en in entries) {
                    if (failed != null) break
                    try { out[en.key] = MtReflect.call(o, "translate", en.value, from, to) as String }
                    catch (t: Throwable) { if (!(try { MtReflect.call(o, "onError", t as? Exception ?: Exception(t)) as Boolean } catch (_: Throwable) { false })) failed = t }
                    n++; if (n % 3 == 0 || n == entries.size) Ui.progress("$n / ${entries.size}")
                }
                try { MtReflect.call(o, "onFinish") } catch (_: Throwable) {}
            }
            try { MtReflect.call(o, "afterFinish") } catch (_: Throwable) {}
            done(out)
            if (failed != null) Ui.message("翻译中断", "已翻译 ${out.size} / ${texts.size} 条，其余没有改动。\n\n" + Ui.errText(failed!!))
            else Ui.toast("已翻译 ${out.size} 条，检查无误后点保存写入 APK")
        }
    }
}

// ================================================================================================
// 文本编辑器：插件的快捷功能 / 工具菜单 / 浮动菜单
// ================================================================================================

/** What the editor exposes to plugins. */
interface MtEditorAccess {
    val text: String
    val selStart: Int
    val selEnd: Int
    fun set(text: String, selStart: Int, selEnd: Int)
    fun select(start: Int, end: Int)
    val fileName: String
    val filePath: String?
    val changed: Boolean
    val readOnly: Boolean
    val syntax: String
}

object MtEditor {
    /** Installed editor plugins (cached per editor session by the caller). */
    fun editorExports(): List<MtPlugins.Export> = try {
        MtPlugins.all(MtPlugins.KIND_FUNCTION) + MtPlugins.all(MtPlugins.KIND_TOOL_MENU) + MtPlugins.all(MtPlugins.KIND_FLOATING_MENU)
    } catch (_: Throwable) { emptyList() }

    fun visible(e: MtPlugins.Export, ed: MtEditorAccess): Boolean =
        e.kind == MtPlugins.KIND_FUNCTION || try { MtReflect.call(e.obj, "checkVisible", editorProxy(ed)) as? Boolean ?: true } catch (_: Throwable) { true }

    /** Everything the editor toolbar's 插件 button offers (MT: 工具菜单 + 快捷功能). */
    fun menu(ed: MtEditorAccess, only: Set<String>? = null) {
        MtDialogs.registerServices()
        val all = editorExports().filter { only == null || it.kind in only }
        if (all.isEmpty()) { Ui.confirm("没有编辑器插件", "安装带「文本编辑器快捷功能 / 工具菜单 / 浮动菜单」的 MT v3 插件后会出现在这里。可以在「插件与商店 → 商店」里直接下载。", "去商店") { Nav.push(MtPluginsScreen(startTab = 1)) }; return }
        val usable = all.filter { visible(it, ed) }
        if (usable.isEmpty()) { Ui.toast("当前没有可用的插件功能（有的需要先选中文本）"); return }
        Ui.choose("插件", usable.map { "${it.label}  ·  ${it.kind}" }) { i -> run(usable[i], ed) }
    }

    /** Runs one plugin entry on the editor, the way MT does for each kind. */
    fun run(e: MtPlugins.Export, ed: MtEditorAccess) {
        MtDialogs.registerServices()
        val proxy = editorProxy(ed)
        val ui = MtUi(MtPlugins.context(e.plugin) as bin.mt.plugin.api.PluginContext)
        try {
            if (e.kind != MtPlugins.KIND_FUNCTION) { MtReflect.call(e.obj, "onMenuClick", ui.pluginUI, proxy); return }
            val view = MtReflect.call(e.obj, "buildOptionsView", ui.pluginUI, null)
            if (view == null) { MtReflect.call(e.obj, "doFunction", ui.pluginUI, proxy, null); return }
            AlertDialog.Builder(ui.themed).setTitle(e.label).setView(ui.hostView(view)).setNegativeButton("取消", null)
                .setPositiveButton("执行") { _, _ ->
                    try {
                        val data = MtReflect.call(e.obj, "getOptionsData", ui.pluginUI, view)
                        val failed = try { data != null && data === Class.forName("bin.mt.plugin.api.editor.TextEditorFunction").getField("VALIDATION_FAILED").get(null) } catch (_: Throwable) { false }
                        if (!failed) MtReflect.call(e.obj, "doFunction", ui.pluginUI, proxy, data)
                    } catch (t: Throwable) { MtPlugins.log(e.plugin, "doFunction", t); Ui.error(t) }
                }.show()
        } catch (t: Throwable) { MtPlugins.log(e.plugin, e.kind, t); Ui.error(t) }
    }

    fun editorProxy(ed: MtEditorAccess): Any {
        var batch = false
        fun lineStart(t: String, pos: Int) = t.lastIndexOf('\n', (pos - 1).coerceAtLeast(-1)).let { if (pos == 0) 0 else it + 1 }
        fun lc(t: String, pos: Int): IntArray { val p = pos.coerceIn(0, t.length); var line = 0; for (i in 0 until p) if (t[i] == '\n') line++; return intArrayOf(line, p - lineStart(t, p)) }
        fun buffered(): Any {
            val t = ed.text
            return MtReflect.proxy(Class.forName("bin.mt.plugin.api.editor.BufferedText")) { p, m, a ->
                val o = MtReflect.objectMethod(p, m, a) { t }
                if (o !== MtReflect.NO) return@proxy o
                when (m.name) {
                    "length" -> t.length; "charAt" -> t[a[0] as Int]; "subSequence" -> t.subSequence(a[0] as Int, a[1] as Int); "toString" -> t
                    "getChars" -> { t.toCharArray(a[2] as CharArray, a[3] as Int, a[0] as Int, a[1] as Int); null }
                    "reset" -> null
                    "indexOf", "lastIndexOf" -> {
                        val fwd = m.name == "indexOf"
                        val needle = a[0].toString()
                        when (a.size) {
                            1 -> if (fwd) t.indexOf(needle) else t.lastIndexOf(needle)
                            2 -> if (fwd) t.indexOf(needle, a[1] as Int) else t.lastIndexOf(needle, a[1] as Int)
                            else -> { val s = a[1] as Int; val e = (a[2] as Int).coerceAtMost(t.length); val sub = t.substring(s.coerceAtLeast(0), e); (if (fwd) sub.indexOf(needle) else sub.lastIndexOf(needle)).let { if (it < 0) -1 else it + s } }
                        }
                    }
                    "count" -> t.substring(a[0] as Int, a[1] as Int).count { it == a[2] as Char }
                    "findLineStart" -> lineStart(t, a[0] as Int)
                    "findLineEnd" -> t.indexOf('\n', a[0] as Int).let { if (it < 0) t.length else it }
                    "matcher" -> { val pat = if (a[0] is String) MtRegexImpl.pattern(java.util.regex.Pattern.compile(a[0] as String)) else a[0]!!; MtReflect.call(pat, "matcher", t) }
                    else -> MtReflect.find(String::class.java, m.name, a)?.invoke(t, *a) ?: MtReflect.default(m, p)
                }
            }
        }
        return MtReflect.proxy(Class.forName("bin.mt.plugin.api.editor.TextEditor")) { p, m, a ->
            val o = MtReflect.objectMethod(p, m, a) { "TextEditor(${ed.fileName})" }
            if (o !== MtReflect.NO) return@proxy o
            val t = ed.text
            fun clamp(x: Any?) = (x as Int).coerceIn(0, ed.text.length)
            fun replace(s: Int, e: Int, cs: CharSequence) { val tx = ed.text; val ns = tx.substring(0, s) + cs + tx.substring(e); ed.set(ns, s + cs.length, s + cs.length) }
            when (m.name) {
                "getContext" -> null
                "getSelectionStart", "getRawSelectionStart" -> ed.selStart
                "getSelectionEnd", "getRawSelectionEnd" -> ed.selEnd
                "hasTextSelected" -> ed.selStart != ed.selEnd
                "setSelection" -> { if (a.size == 2) ed.select(clamp(a[0]), clamp(a[1])) else clamp(a[0]).let { ed.select(it, it) }; null }
                "getPositionFromLineColumn" -> { var pos = 0; var line = 0; while (line < a[0] as Int) { val n = t.indexOf('\n', pos); if (n < 0) break; pos = n + 1; line++ }; (pos + a[1] as Int).coerceAtMost(t.length) }
                "getLineColumnFromPosition" -> if (a.size == 2) { lc(t, a[0] as Int).copyInto(a[1] as IntArray); true } else lc(t, a[0] as Int)
                "getBufferedText" -> buffered()
                "length" -> t.length
                "replaceText" -> { val cs = a[2] as CharSequence; replace(clamp(a[0]), clamp(a[1]), if (a.size == 5) cs.subSequence(a[3] as Int, a[4] as Int) else cs); null }
                "insertText" -> { replace(clamp(a[0]), clamp(a[0]), a[1] as CharSequence); null }
                "deleteText" -> { replace(clamp(a[0]), clamp(a[1]), ""); null }
                "subText" -> t.substring(clamp(a[0]), clamp(a[1]))
                "getSelectedText" -> t.substring(minOf(ed.selStart, ed.selEnd).coerceIn(0, t.length), maxOf(ed.selStart, ed.selEnd).coerceIn(0, t.length))
                "startLargeBatchEditingMode" -> { batch = true; null }
                "finishLargeBatchEditingMode" -> { batch = false; null }
                "getFileName" -> ed.fileName
                "getFilePath" -> ed.filePath
                "isChanged" -> ed.changed
                "isPaginationMode" -> false
                "getPageCount" -> 1
                "getCurrentPageIndex" -> 0
                "isReadOnly" -> ed.readOnly
                "getTabSize" -> 4
                "isIndentWithTabs" -> false
                "getBracketPositions" -> null
                "getAnotherBracketPosition" -> -1
                "getHighlightColorAt" -> 0
                "getSyntaxName" -> ed.syntax
                "getTypeface" -> android.graphics.Typeface.MONOSPACE
                "isFocused", "requestFocus", "requestFocusAndShowIME" -> true
                "isEditTextView" -> false
                else -> MtReflect.default(m, p)
            }
        }
    }
}
