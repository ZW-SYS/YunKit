package io.github.zwsys.yunkit.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.zwsys.yunkit.fs.FileOps
import io.github.zwsys.yunkit.fs.FileTypes
import io.github.zwsys.yunkit.fs.Prefs
import io.github.zwsys.yunkit.net.Conn
import io.github.zwsys.yunkit.net.FtpServerHost
import io.github.zwsys.yunkit.net.NetUtil
import io.github.zwsys.yunkit.net.RFile
import io.github.zwsys.yunkit.net.RemoteFs
import io.github.zwsys.yunkit.net.ShareServer
import io.github.zwsys.yunkit.ui.ArrowRow
import io.github.zwsys.yunkit.ui.C
import io.github.zwsys.yunkit.ui.CardGroup
import io.github.zwsys.yunkit.ui.Centered
import io.github.zwsys.yunkit.ui.CheckRow
import io.github.zwsys.yunkit.ui.Chip
import io.github.zwsys.yunkit.ui.Field
import io.github.zwsys.yunkit.ui.FileIcon
import io.github.zwsys.yunkit.ui.IconBtn
import io.github.zwsys.yunkit.ui.Ic
import io.github.zwsys.yunkit.ui.KV
import io.github.zwsys.yunkit.ui.Line
import io.github.zwsys.yunkit.ui.Loading
import io.github.zwsys.yunkit.ui.Nav
import io.github.zwsys.yunkit.ui.Page
import io.github.zwsys.yunkit.ui.PrimaryButton
import io.github.zwsys.yunkit.ui.Screen
import io.github.zwsys.yunkit.ui.Ui
import io.github.zwsys.yunkit.ui.io
import java.io.File
import kotlinx.coroutines.launch

// ================================================================================================
// 远程连接：SFTP / FTP(S) / WebDAV 的连接列表
// ================================================================================================

class RemoteListScreen(private val fm: FileManagerScreen?) : Screen() {
    private var conns by mutableStateOf(Conn.all)

    @Composable
    override fun Content() {
        Page("远程连接", "SFTP · FTP · WebDAV", large = true, actions = {
            IconBtn(Ic.Plus, "新建连接", { Nav.push(ConnEditScreen(null) { conns = Conn.all }) })
        }) { mod ->
            Column(Modifier.fillMaxSize().then(mod).verticalScroll(rememberScrollState())) {
                CardGroup("已保存的连接") {
                    if (conns.isEmpty()) Text("还没有连接。点右上角 + 添加 SFTP、FTP 或 WebDAV 服务器。", fontSize = 13.sp, color = C.Text3, modifier = Modifier.padding(16.dp))
                    conns.forEach { c ->
                        ArrowRow(c.title, "${Conn.TYPES.first { it.first == c.type }.second} · ${c.host}:${c.port}${c.path}", Ic.Folder) {
                            Ui.choose(c.title, listOf("连接", "编辑", "删除")) { i ->
                                when (i) {
                                    0 -> connect(c)
                                    1 -> Nav.push(ConnEditScreen(c) { conns = Conn.all })
                                    2 -> Ui.confirm("删除连接？", c.title, "删除", danger = true) { Conn.all = Conn.all.filter { it.id != c.id }; conns = Conn.all }
                                }
                            }
                        }
                    }
                }
                CardGroup("本机作为服务器") {
                    ArrowRow("浏览器访问", "同一 Wi-Fi 下用电脑浏览器管理手机文件", Ic.Html) { Nav.push(ShareScreen()) }
                    ArrowRow("FTP 服务", "让电脑 / 其他设备用 FTP 访问手机", Ic.Swap) { Nav.push(FtpServerScreen()) }
                }
            }
        }
    }

    private fun connect(c: Conn) = Ui.task("正在连接 ${c.host}…") {
        val fs = io { RemoteFs.open(c) }
        Nav.push(RemoteBrowserScreen(c, fs, fm))
    }
}

class ConnEditScreen(private val old: Conn?, private val saved: () -> Unit) : Screen() {
    private var type by mutableStateOf(old?.type ?: "sftp")
    private var name by mutableStateOf(old?.name ?: "")
    private var host by mutableStateOf(old?.host ?: "")
    private var port by mutableStateOf(old?.port?.toString() ?: "22")
    private var user by mutableStateOf(old?.user ?: "")
    private var pass by mutableStateOf(old?.pass ?: "")
    private var path by mutableStateOf(old?.path ?: "/")
    private var tls by mutableStateOf(old?.tls ?: false)

    @Composable
    override fun Content() {
        Page(if (old == null) "新建连接" else "编辑连接") { _ ->
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                CardGroup("协议") {
                    Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                        Conn.TYPES.forEach { (t, n) -> Chip(n, type == t) { type = t; port = Conn.defPort(t, tls).toString() } }
                    }
                    if (type != "sftp") CheckRow(if (type == "ftp") "FTPS（显式 TLS）" else "HTTPS", tls) { tls = it; if (type == "webdav") port = Conn.defPort(type, it).toString() }
                }
                CardGroup("服务器") {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                        Field(name, { name = it }, "名称（可选）")
                        Spacer(Modifier.height(8.dp))
                        Row { Field(host, { host = it.trim() }, "主机 / IP", Modifier.weight(2f)); Spacer(Modifier.width(8.dp)); Field(port, { port = it.filter(Char::isDigit) }, "端口", Modifier.weight(1f)) }
                        Spacer(Modifier.height(8.dp))
                        Field(user, { user = it }, if (type == "ftp") "用户名（空 = 匿名）" else "用户名")
                        Spacer(Modifier.height(8.dp))
                        Field(pass, { pass = it }, "密码")
                        Spacer(Modifier.height(8.dp))
                        Field(path, { path = it.trim() }, if (type == "smb") "路径：/共享名/子目录" else "起始路径")
                        Text("密码只保存在云匣的私有目录里（不备份、不上传）。SFTP 首次连接会信任服务器的主机密钥。", fontSize = 11.sp, color = C.Text3, modifier = Modifier.padding(top = 6.dp))
                    }
                }
            }
            PrimaryButton("保存", Modifier.fillMaxWidth().padding(12.dp), enabled = host.isNotBlank()) {
                val c = Conn(old?.id ?: System.currentTimeMillis().toString(), type, name.trim(), host, port.toIntOrNull() ?: Conn.defPort(type, tls), user, pass,
                    path.ifBlank { "/" }.let { if (it.startsWith("/")) it else "/$it" }, tls)
                Conn.all = Conn.all.filter { it.id != c.id } + c
                saved(); Nav.pop()
            }
        }
    }
}

class RemoteBrowserScreen(private val c: Conn, private val fs: RemoteFs, private val fm: FileManagerScreen?) : Screen() {
    private var path by mutableStateOf(c.path)
    private var items by mutableStateOf<List<RFile>?>(null)
    private var err by mutableStateOf<String?>(null)
    private val stack = ArrayList<String>()

    override fun onClose() { Thread { try { fs.close() } catch (_: Exception) {} }.start() }
    override fun onBack(): Boolean { if (stack.isNotEmpty()) { path = stack.removeAt(stack.lastIndex); return true }; return false }

    private suspend fun load() {
        items = null; err = null
        try { items = io { synchronized(fs) { fs.list(path) } }.sortedWith(compareBy<RFile>({ !it.isDir }, { it.name.lowercase() })) } catch (e: Throwable) { err = Ui.errText(e) }
    }

    /** The local folder of the other / current pane, else YunKit/Download. */
    private fun localTarget(): File = (fm?.cur?.loc as? io.github.zwsys.yunkit.fs.Loc.Local)?.dir?.takeIf { it.canWrite() }
        ?: File(storageRoot, "YunKit/Download").apply { mkdirs() }

    @Composable
    override fun Content() {
        LaunchedEffect(path) { load() }
        Page(c.title, path, onBack = { if (!onBack()) Nav.pop() }, actions = {
            IconBtn(Ic.Up, "上传", { upload() })
            IconBtn(Ic.Plus, "新建文件夹", { mkdir() })
            IconBtn(Ic.Refresh, "刷新", { Ui.scope.launch { load() } })
        }) { _ ->
            val l = items
            when {
                err != null -> Centered("出错了", err)
                l == null -> Loading()
                l.isEmpty() -> Centered("空文件夹")
                else -> LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                    items(l, key = { it.path }) { f ->
                        Row(Modifier.fillMaxWidth().combinedClickable(onLongClick = { menu(f) }) { if (f.isDir) { stack += path; path = f.path } else open(f) }
                            .padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            FileIcon(if (f.isDir) io.github.zwsys.yunkit.fs.Kind.Dir else FileTypes.kind(f.name), null, 30.dp)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(f.name, fontSize = 15.sp, color = C.Text, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                                Text((if (f.isDir) "文件夹" else FileOps.size(f.size)) + (if (f.mtime > 0) " · " + FileOps.date(f.mtime) else ""), fontSize = 11.sp, color = C.Text3)
                            }
                        }
                    }
                }
            }
        }
    }


    private fun open(f: RFile) = Ui.task("正在下载 ${f.name}…") {
        val local = File(FileOps.cacheDir("remote"), f.name).also { it.delete() }
        io { synchronized(fs) { fs.download(f, local) { Ui.progress(FileOps.size(it)) } } }
        // edits made in YunKit's viewers/editors are uploaded back
        Opener.open(local, f.name, putBack = { changed -> synchronized(fs) { fs.upload(changed, f.path) } })
    }

    private fun menu(f: RFile) {
        val opts = listOfNotNull(if (!f.isDir) "下载到 ${localTarget().name}" else null, "重命名", "删除")
        Ui.choose(f.name, opts) { i ->
            when (opts[i]) {
                "重命名" -> Ui.input("重命名", f.name) { n -> act("正在重命名…") { fs.rename(f.path, RemoteFs.join(RemoteFs.parent(f.path), n)) } }
                "删除" -> Ui.confirm("删除 ${f.name}？", if (f.isDir) "会删除整个文件夹。" else "", "删除", danger = true) { act("正在删除…") { fs.delete(f) } }
                else -> Ui.task("正在下载…") {
                    val dst = FileOps.unique(localTarget(), f.name)
                    io { synchronized(fs) { fs.download(f, dst) { Ui.progress(FileOps.size(it)) } } }
                    Ui.message("下载完成", dst.path, "定位") { FileManagerScreen.locate(dst) }
                }
            }
        }
    }

    private fun act(msg: String, block: () -> Unit) = Ui.task(msg) { io { synchronized(fs) { block() } }; load() }

    private fun mkdir() = Ui.input("新建文件夹", "新建文件夹") { n -> if (n.isNotBlank()) act("正在创建…") { fs.mkdir(RemoteFs.join(path, n.trim())) } }

    private fun upload() {
        Nav.push(PickFileScreen("选择要上传的文件", start = localTarget(), accept = { true }) { f ->
            Ui.task("正在上传 ${f.name}…") { io { synchronized(fs) { fs.upload(f, RemoteFs.join(path, f.name)) } }; load() }
        })
    }
}

// ================================================================================================
// 浏览器访问 / FTP 服务
// ================================================================================================

object Servers {
    var share: ShareServer? = null
    var ftp: FtpServerHost? = null
}

class ShareScreen : Screen() {
    private var root by mutableStateOf(File(Prefs.getString("share.root") ?: storageRoot.path))
    private var port by mutableStateOf(Prefs.getInt("share.port", 8080).toString())
    private var write by mutableStateOf(true)
    private var running by mutableStateOf(Servers.share?.running == true)
    private val log = mutableStateListOf<String>()

    @Composable
    override fun Content() {
        Page("浏览器访问", if (running) "运行中" else "未启动", large = true) { mod ->
            Column(Modifier.fillMaxSize().then(mod).verticalScroll(rememberScrollState())) {
                val s = Servers.share
                if (running && s != null) CardGroup("在电脑浏览器打开") {
                    NetUtil.lanIps().ifEmpty { listOf("（未连接 Wi-Fi）") }.forEach { ip ->
                        Text("http://$ip:${s.port}", fontSize = 20.sp, color = C.Blue, fontFamily = FontFamily.Monospace, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
                    }
                    KV("访问码", s.code)
                    Text("电脑和手机需在同一个 Wi-Fi（或手机开热点）。离开这个页面不会停止，回到这里点「停止」。", fontSize = 12.sp, color = C.Text3, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
                }
                CardGroup("设置") {
                    ArrowRow("共享的文件夹", root.path, Ic.Folder) {
                        if (!running) Nav.push(PickFileScreen("选择共享文件夹", accept = { false }, pickDir = true) { root = it; Prefs.putString("share.root", it.path) })
                    }
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) { Field(port, { port = it.filter(Char::isDigit) }, "端口（1024–65535）") }
                    CheckRow("允许上传和新建文件夹", write) { if (!running) write = it }
                }
                PrimaryButton(if (running) "停止" else "启动", Modifier.fillMaxWidth().padding(16.dp)) { toggle() }
                if (log.isNotEmpty()) CardGroup("访问记录") {
                    log.takeLast(40).reversed().forEach { Text(it, fontSize = 11.sp, color = C.Text2, fontFamily = FontFamily.Monospace, modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)) }
                }
            }
        }
    }

    private fun toggle() {
        if (running) { Servers.share?.stop(); Servers.share = null; running = false; return }
        val p = port.toIntOrNull()?.takeIf { it in 1024..65535 } ?: run { Ui.toast("端口不对"); return }
        Prefs.putInt("share.port", p)
        val code = (100000..999999).random().toString()
        Ui.task("正在启动…") {
            val s = ShareServer(root, p, code, write) { m -> Ui.scope.launch { log += m; if (log.size > 200) log.removeAt(0) } }
            io { s.start() }
            Servers.share = s; running = true
        }
    }

}

class FtpServerScreen : Screen() {
    private var root by mutableStateOf(File(Prefs.getString("ftp.root") ?: storageRoot.path))
    private var port by mutableStateOf(Prefs.getInt("ftp.port", 2121).toString())
    private var user by mutableStateOf(Prefs.getString("ftp.user") ?: "yunkit")
    private var pass by mutableStateOf(Prefs.getString("ftp.pass") ?: (100000..999999).random().toString())
    private var anon by mutableStateOf(false)
    private var running by mutableStateOf(Servers.ftp != null)

    @Composable
    override fun Content() {
        Page("FTP 服务", if (running) "运行中" else "未启动", large = true) { mod ->
            Column(Modifier.fillMaxSize().then(mod).verticalScroll(rememberScrollState())) {
                val s = Servers.ftp
                if (running && s != null) CardGroup("连接地址") {
                    NetUtil.lanIps().ifEmpty { listOf("（未连接 Wi-Fi）") }.forEach { ip ->
                        Text("ftp://$ip:${s.port}", fontSize = 20.sp, color = C.Blue, fontFamily = FontFamily.Monospace, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
                    }
                    KV("用户名", user); KV("密码", pass)
                    if (anon) KV("匿名", "允许（只读）")
                }
                CardGroup("设置") {
                    ArrowRow("根目录", root.path, Ic.Folder) { if (!running) Nav.push(PickFileScreen("选择根目录", accept = { false }, pickDir = true) { root = it; Prefs.putString("ftp.root", it.path) }) }
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                        Field(port, { port = it.filter(Char::isDigit) }, "端口")
                        Spacer(Modifier.height(8.dp))
                        Row { Field(user, { user = it.trim() }, "用户名", Modifier.weight(1f)); Spacer(Modifier.width(8.dp)); Field(pass, { pass = it }, "密码", Modifier.weight(1f)) }
                    }
                    CheckRow("允许匿名登录（只读）", anon) { if (!running) anon = it }
                }
                PrimaryButton(if (running) "停止" else "启动", Modifier.fillMaxWidth().padding(16.dp)) { toggle() }
            }
        }
    }

    private fun toggle() {
        if (running) { Servers.ftp?.stop(); Servers.ftp = null; running = false; return }
        val p = port.toIntOrNull()?.takeIf { it in 1024..65535 } ?: run { Ui.toast("端口不对（1024–65535）"); return }
        Prefs.putInt("ftp.port", p); Prefs.putString("ftp.user", user); Prefs.putString("ftp.pass", pass)
        Ui.task("正在启动…") {
            val h = FtpServerHost(root, p, user, pass, anon)
            io { h.start() }
            Servers.ftp = h; running = true
        }
    }
}
