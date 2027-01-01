package io.github.zwsys.yunkit.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.zwsys.yunkit.fs.FileOps
import io.github.zwsys.yunkit.net.LocalSend
import io.github.zwsys.yunkit.net.NetUtil
import io.github.zwsys.yunkit.ui.C
import io.github.zwsys.yunkit.ui.Ic
import io.github.zwsys.yunkit.ui.IconBtn
import io.github.zwsys.yunkit.ui.Nav
import io.github.zwsys.yunkit.ui.Screen
import io.github.zwsys.yunkit.ui.SecondaryButton
import io.github.zwsys.yunkit.ui.TopBar
import io.github.zwsys.yunkit.ui.Ui
import io.github.zwsys.yunkit.ui.io
import java.io.File

/**
 * LocalSend 互传 (OpenManager 3.8.43): send files, folders and text to any device running LocalSend
 * (Android, iPhone, Windows, macOS, Linux) on the same network, and — when switched on — receive from them.
 */
class LocalSendScreen(private val toSend: List<File> = emptyList()) : Screen() {
    private var scanning by mutableStateOf(false)

    @Composable
    override fun Content() {
        DisposableEffect(Unit) { LocalSend.startDiscovery(); onDispose { LocalSend.stopDiscovery() } }
        Column(Modifier.fillMaxSize().background(C.Bg)) {
            TopBar("LocalSend 互传", if (toSend.isNotEmpty()) "要发送：${toSend.size} 项 · 点一台设备" else "同一局域网内收发文件和文字") {
                IconBtn(Ic.Refresh, "重新发现", { LocalSend.announce(); Ui.toast("已广播，稍等几秒") })
            }
            LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item { MeCard() }
                item {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                        Text("附近的设备（${LocalSend.devices.size}）", fontSize = 13.sp, color = C.Blue, modifier = Modifier.weight(1f))
                        Text(if (scanning) "扫描中…" else "扫描局域网", fontSize = 13.sp, color = if (scanning) C.Text3 else C.Blue,
                            modifier = Modifier.clickable(enabled = !scanning) { scanning = true; LocalSend.scanSubnet { scanning = false } }.padding(6.dp))
                    }
                }
                if (LocalSend.devices.isEmpty()) item {
                    Text("还没发现设备。请在另一台设备上打开 LocalSend（localsend.org 免费下载），两台连同一个 Wi-Fi；找不到就点「扫描局域网」。",
                        fontSize = 13.sp, color = C.Text3, modifier = Modifier.padding(vertical = 8.dp))
                }
                items(LocalSend.devices, key = { it.fingerprint }) { d -> DeviceRow(d) }
                if (LocalSend.received.isNotEmpty()) {
                    item { Text("收到的（${LocalSend.received.size}）", fontSize = 13.sp, color = C.Blue, modifier = Modifier.padding(top = 8.dp)) }
                    items(LocalSend.received) { r ->
                        Row(Modifier.fillMaxWidth().background(C.Card, RoundedCornerShape(12.dp)).clickable {
                            if (r.path != null) FileManagerScreen.locate(File(r.path)) else r.text?.let { Ui.message("来自 ${r.from}", it) }
                        }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(if (r.path != null) Ic.File else Ic.Text, null, tint = C.Text2, modifier = Modifier.size(22.dp))
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(r.text?.take(60) ?: r.name, fontSize = 14.sp, color = C.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("来自 ${r.from} · ${FileOps.date(r.time)}", fontSize = 11.sp, color = C.Text3)
                            }
                        }
                    }
                }
                item {
                    Text("不是 LocalSend 官方出品，按公开协议兼容实现。文件在局域网内直接传输，不经过互联网和服务器。接收默认关闭，每次都会先问你。",
                        fontSize = 11.sp, color = C.Text3, modifier = Modifier.padding(top = 12.dp))
                }
            }
        }
    }

    @Composable
    private fun MeCard() {
        val on = LocalSend.receiving.value
        Column(Modifier.fillMaxWidth().background(C.Card, RoundedCornerShape(16.dp)).padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(40.dp).background(Color(0xFF0CA678), RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                    Icon(Ic.Phone, null, tint = Color.White, modifier = Modifier.size(22.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f).clickable { Ui.input("本机名称", LocalSend.alias, "其他设备上显示的名字") { LocalSend.alias = it; LocalSend.announce() } }) {
                    Text(LocalSend.alias, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = C.Text)
                    Text(NetUtil.lanIps().firstOrNull()?.let { "$it · 点按改名" } ?: "未连接局域网", fontSize = 12.sp, color = C.Text3)
                }
                top.yukonga.miuix.kmp.basic.Switch(on, { LocalSend.setReceiving(it) })
            }
            Text(if (on) "接收已开启：对方发来时会先问你，文件存到 Download/LocalSend" else "接收已关闭（打开右边的开关才能被别人发送）",
                fontSize = 12.sp, color = C.Text2, modifier = Modifier.padding(top = 10.dp))
            if (LocalSend.status.value.isNotEmpty()) Text(LocalSend.status.value, fontSize = 12.sp, color = C.Text3, modifier = Modifier.padding(top = 4.dp))
            Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SecondaryButton(if (LocalSend.pin.isEmpty()) "设置 PIN" else "PIN：${LocalSend.pin}") {
                    Ui.input("接收 PIN", LocalSend.pin, "留空 = 不需要 PIN") { LocalSend.pin = it.filter(Char::isLetterOrDigit).take(12) }
                }
                SecondaryButton("打开接收文件夹") { FileManagerScreen.locate(LocalSend.saveDir) }
            }
        }
    }

    @Composable
    private fun DeviceRow(d: LocalSend.Device) {
        Row(Modifier.fillMaxWidth().background(C.Card, RoundedCornerShape(14.dp)).clickable { pick(d) }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            val icon = when (d.type) { "desktop", "laptop" -> Ic.Pane; "web" -> Ic.Globe; "server", "headless" -> Ic.Cpu; else -> Ic.Phone }
            Icon(icon, null, tint = C.Blue, modifier = Modifier.size(26.dp))
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(d.alias, fontSize = 15.sp, color = C.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(listOfNotNull(d.model, d.ip, if (d.https) "加密" else "HTTP").joinToString(" · "), fontSize = 11.sp, color = C.Text3)
            }
            Icon(Ic.Upload, null, tint = C.Text3, modifier = Modifier.size(20.dp))
        }
    }

    private fun pick(d: LocalSend.Device) {
        if (toSend.isNotEmpty()) { send(d, LocalSend.itemsFor(toSend)); return }
        Ui.choose("发送到「${d.alias}」", listOf("选择文件…", "发送文字…")) { i ->
            if (i == 0) Nav.push(PickFileScreen("选择要发送的文件", storageRoot, { true }) { f -> send(d, LocalSend.itemsFor(listOf(f))) })
            else Ui.input("发送文字", "", "要发送的文字或链接") { t -> if (t.isNotBlank()) send(d, listOf(LocalSend.textItem(t))) }
        }
    }

    private fun send(d: LocalSend.Device, items: List<LocalSend.Item>, pin: String? = null) {
        if (items.isEmpty()) { Ui.toast("没有可发送的文件"); return }
        Ui.task("正在发送到「${d.alias}」…") {
            try {
                Ui.progress("等待对方接受…")
                io {
                    LocalSend.send(d, items, pin) { name, fd, fs, td, ts ->
                        Ui.bars(Ui.BusyBars("$name  ${FileOps.size(fd)} / ${FileOps.size(fs)}", if (fs > 0) fd.toFloat() / fs else 1f,
                            if (ts > 0) td.toFloat() / ts else 1f, "共 ${FileOps.size(td)} / ${FileOps.size(ts)}"))
                    }
                }
                Ui.toast("已发送 ${items.size} 项到「${d.alias}」")
            } catch (e: LocalSend.NeedPin) {
                Ui.input("「${d.alias}」需要 PIN", "", "对方屏幕上设置的 PIN") { p -> send(d, items, p) }
            } catch (e: LocalSend.Rejected) { Ui.message("没有发送", e.message ?: "对方拒绝了") }
        }
    }
}
