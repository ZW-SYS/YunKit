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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.zwsys.yunkit.MainActivity
import io.github.zwsys.yunkit.YunKitApp
import io.github.zwsys.yunkit.fs.Crypto
import io.github.zwsys.yunkit.fs.FileOps
import io.github.zwsys.yunkit.fs.FileTypes
import io.github.zwsys.yunkit.fs.Prefs
import io.github.zwsys.yunkit.fs.Vault
import io.github.zwsys.yunkit.ui.C
import io.github.zwsys.yunkit.ui.CardGroup
import io.github.zwsys.yunkit.ui.ArrowRow
import io.github.zwsys.yunkit.ui.Centered
import io.github.zwsys.yunkit.ui.DialogButtons
import io.github.zwsys.yunkit.ui.Field
import io.github.zwsys.yunkit.ui.Ic
import io.github.zwsys.yunkit.ui.IconBtn
import io.github.zwsys.yunkit.ui.Line
import io.github.zwsys.yunkit.ui.ListRow
import io.github.zwsys.yunkit.ui.MxDialog
import io.github.zwsys.yunkit.ui.Nav
import io.github.zwsys.yunkit.ui.Page
import io.github.zwsys.yunkit.ui.PrimaryButton
import io.github.zwsys.yunkit.ui.Screen
import io.github.zwsys.yunkit.ui.Text
import io.github.zwsys.yunkit.ui.Ui
import io.github.zwsys.yunkit.ui.io
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom

// ================================================================================================
// 应用锁（1.5.0，来自 Fossify）：数字密码 + 指纹 / 面容 / 锁屏密码；可以只锁「显示隐藏文件」
// ================================================================================================

object AppLock {
    var locked by mutableStateOf(false)
    private var leftAt = 0L

    val enabled get() = Prefs.getString("lock.pin") != null
    var lockApp: Boolean
        get() = Prefs.getBool("lock.app", true)
        set(v) = Prefs.putBool("lock.app", v)
    var lockHidden: Boolean
        get() = Prefs.getBool("lock.hidden", true)
        set(v) = Prefs.putBool("lock.hidden", v)
    var useBio: Boolean
        get() = Prefs.getBool("lock.bio", true)
        set(v) = Prefs.putBool("lock.bio", v)
    /** Seconds in the background before asking again. */
    var grace: Int
        get() = Prefs.getInt("lock.grace", 30)
        set(v) = Prefs.putInt("lock.grace", v)

    private fun hash(pin: String, salt: String) = MessageDigest.getInstance("SHA-256").digest((salt + ":" + pin).toByteArray())
        .let { var h = it; repeat(20000) { h = MessageDigest.getInstance("SHA-256").digest(h) }; h }.joinToString("") { "%02x".format(it) }

    fun setPin(pin: String) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        Prefs.putString("lock.salt", salt); Prefs.putString("lock.pin", hash(pin, salt))
    }
    fun clear() { Prefs.putString("lock.pin", null); Prefs.putString("lock.salt", null); locked = false }
    fun check(pin: String) = enabled && hash(pin, Prefs.getString("lock.salt") ?: "") == Prefs.getString("lock.pin")

    /** Called from MainActivity. */
    fun onStart(cold: Boolean) {
        if (!enabled || !lockApp) return
        if (cold || (leftAt > 0 && System.currentTimeMillis() - leftAt > grace * 1000L)) locked = true
    }
    fun onStop() { leftAt = System.currentTimeMillis() }

    /** Runs [then] after the user proves it is them (no lock set → runs right away). */
    fun verify(reason: String, then: () -> Unit) {
        if (!enabled) { then(); return }
        Ui.dialog.value = { PinDialog(reason, then) }
        if (useBio) biometric(reason) { Ui.dismiss(); then() }
    }

    fun biometric(reason: String, ok: () -> Unit) {
        if (android.os.Build.VERSION.SDK_INT < 28) return
        val a = MainActivity.activity() ?: return
        try {
            val b = android.hardware.biometrics.BiometricPrompt.Builder(a).setTitle("云匣").setSubtitle(io.github.zwsys.yunkit.ui.L.tr(reason))
            if (android.os.Build.VERSION.SDK_INT >= 30) b.setAllowedAuthenticators(android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_WEAK or android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL)
            else b.setNegativeButton(io.github.zwsys.yunkit.ui.L.tr("用数字密码"), a.mainExecutor) { _, _ -> }
            b.build().authenticate(android.os.CancellationSignal(), a.mainExecutor, object : android.hardware.biometrics.BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: android.hardware.biometrics.BiometricPrompt.AuthenticationResult?) { ok() }
            })
        } catch (_: Throwable) {}
    }
}

@Composable
private fun PinPad(title: String, sub: String?, onDone: (String) -> Boolean, extra: (@Composable () -> Unit)? = null) {
    var pin by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
        Text(title, fontSize = 18.sp, fontWeight = FontWeight.Medium, color = C.Text)
        if (sub != null) Text(sub, fontSize = 13.sp, color = if (wrong) C.Red else C.Text3, modifier = Modifier.padding(top = 4.dp))
        Row(Modifier.padding(vertical = 18.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            repeat(maxOf(4, pin.length)) { i -> Box(Modifier.size(12.dp).background(if (i < pin.length) C.Blue else C.Fill, CircleShape)) }
        }
        val keys = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "⌫", "0", "✓")
        keys.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(18.dp), modifier = Modifier.padding(vertical = 6.dp)) {
                row.forEach { k ->
                    Box(Modifier.size(64.dp).background(C.Fill, CircleShape).clickable {
                        wrong = false
                        when (k) {
                            "⌫" -> pin = pin.dropLast(1)
                            "✓" -> if (pin.length >= 4) { if (!onDone(pin)) { wrong = true; pin = "" } }
                            else -> if (pin.length < 12) pin += k
                        }
                    }, contentAlignment = Alignment.Center) { Text(k, fontSize = 22.sp, color = if (k == "✓") C.Blue else C.Text) }
                }
            }
        }
        if (wrong) Text("密码不对", color = C.Red, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
        extra?.invoke()
    }
}

@Composable
private fun PinDialog(reason: String, then: () -> Unit) {
    MxDialog("验证身份", reason) {
        PinPad("输入云匣密码", null, onDone = { p -> if (AppLock.check(p)) { Ui.dismiss(); then(); true } else false })
        DialogButtons(null)
    }
}

/** Full-screen lock shown over everything while [AppLock.locked]. */
@Composable
fun LockOverlay() {
    if (!AppLock.locked) return
    LaunchedEffect(Unit) { if (AppLock.useBio) AppLock.biometric("解锁云匣") { AppLock.locked = false } }
    Box(Modifier.fillMaxSize().background(C.Bg).clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null) {}, contentAlignment = Alignment.Center) {
        PinPad("云匣已锁定", "输入数字密码", onDone = { p -> if (AppLock.check(p)) { AppLock.locked = false; true } else false }) {
            if (AppLock.useBio && android.os.Build.VERSION.SDK_INT >= 28) Text("用指纹 / 面容解锁", color = C.Blue, fontSize = 14.sp,
                modifier = Modifier.padding(top = 18.dp).clickable { AppLock.biometric("解锁云匣") { AppLock.locked = false } }.padding(8.dp))
        }
    }
}

class AppLockScreen : Screen() {
    private var on by mutableStateOf(AppLock.enabled)
    private var app by mutableStateOf(AppLock.lockApp)
    private var hid by mutableStateOf(AppLock.lockHidden)
    private var bio by mutableStateOf(AppLock.useBio)

    @Composable
    override fun Content() {
        Page("应用锁", large = true) { mod ->
            Column(Modifier.fillMaxSize().then(mod).verticalScroll(rememberScrollState())) {
                Text("设一个 4–12 位数字密码，打开云匣、显示隐藏文件或进入保险库前要先验证。可以用指纹 / 面容 / 锁屏密码代替数字密码。忘了数字密码只能清除云匣数据（文件不受影响）。",
                    fontSize = 13.sp, color = C.Text3, modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp))
                CardGroup {
                    if (!on) ArrowRow("设置数字密码", "开启应用锁", Ic.Lock) { setPin() }
                    else {
                        ArrowRow("修改数字密码", null, Ic.Lock) { AppLock.verify("修改密码前先验证") { setPin() } }
                        ArrowRow("关闭应用锁", null, Ic.Close) { AppLock.verify("关闭应用锁") { AppLock.clear(); on = false; Ui.toast("已关闭应用锁") } }
                    }
                }
                if (on) CardGroup("锁什么") {
                    Sw("打开云匣时要验证", "离开超过 ${AppLock.grace} 秒再回来也要", app) { app = it; AppLock.lockApp = it }
                    Sw("显示隐藏文件时要验证", "以 . 开头的文件和文件夹", hid) { hid = it; AppLock.lockHidden = it }
                    Sw("允许指纹 / 面容 / 锁屏密码", "Android 9 以上", bio) { bio = it; AppLock.useBio = it }
                    ArrowRow("离开多久后重新锁定", "${AppLock.grace} 秒") {
                        val opts = listOf(0, 30, 60, 300, 1800)
                        Ui.choose("离开多久后重新锁定", opts.map { if (it == 0) "立即" else if (it < 60) "$it 秒" else "${it / 60} 分钟" }) { i -> AppLock.grace = opts[i]; Nav.replace(AppLockScreen()) }
                    }
                }
            }
        }
    }

    @Composable private fun Sw(t: String, s: String, v: Boolean, set: (Boolean) -> Unit) {
        Row(Modifier.fillMaxWidth().clickable { set(!v) }.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text(t, fontSize = 16.sp, color = C.Text); Text(s, fontSize = 12.sp, color = C.Text3) }
            top.yukonga.miuix.kmp.basic.Switch(v, set)
        }
    }

    private fun setPin() {
        var first: String? = null
        Ui.dialog.value = {
            MxDialog("设置数字密码") {
                var stage by remember { mutableStateOf(0) }
                androidx.compose.runtime.key(stage) {
                    PinPad(if (stage == 0) "输入新密码（4–12 位）" else "再输一次", null, onDone = { p ->
                        if (stage == 0) { first = p; stage = 1; true }
                        else if (p == first) { AppLock.setPin(p); on = true; Ui.dismiss(); Ui.toast("应用锁已开启"); true }
                        else { stage = 0; false }
                    })
                }
                DialogButtons(null)
            }
        }
    }
}

// ================================================================================================
// 文件加密 / 解密（1.5.0，来自 Amaze）：.yenc
// ================================================================================================

object FileCrypt {
    fun askPassword(title: String, confirm: Boolean, then: (CharArray) -> Unit) {
        Ui.dialog.value = {
            var a by remember { mutableStateOf("") }
            var b by remember { mutableStateOf("") }
            MxDialog(title, if (confirm) "AES-256-GCM 加密。密码忘了谁都打不开，请记牢。" else null) {
                Field(a, { a = it }, "密码", password = true)
                if (confirm) { Spacer(Modifier.height(8.dp)); Field(b, { b = it }, "再输一次", password = true) }
                DialogButtons("确定") {
                    when {
                        a.length < 4 -> Ui.toast("密码至少 4 位")
                        confirm && a != b -> Ui.toast("两次输入不一样")
                        else -> { Ui.dismiss(); then(a.toCharArray()) }
                    }
                }
            }
        }
    }

    fun encrypt(files: List<File>, done: () -> Unit) = askPassword("加密 ${files.size} 个文件", true) { pass ->
        Ui.dialog.value = {
            var del by remember { mutableStateOf(true) }
            MxDialog("加密后") {
                io.github.zwsys.yunkit.ui.CheckRow("删除原文件（移入回收站）", del) { del = it }
                DialogButtons("开始加密") {
                    Ui.dismiss()
                    Ui.task("正在加密…") {
                        io {
                            for (f in files.filter { it.isFile }) {
                                val out = FileOps.unique(f.parentFile!!, f.name + "." + Crypto.EXT)
                                Crypto.encryptFile(f, out, pass) { Ui.progress("${f.name} · ${FileOps.size(it)}") }
                                if (del) Deleter.remove(f)
                            }
                        }
                        java.util.Arrays.fill(pass, ' ')
                        done(); Ui.toast("已加密")
                    }
                }
            }
        }
    }

    fun decrypt(files: List<File>, done: () -> Unit) = askPassword("解密 ${files.size} 个文件", false) { pass ->
        Ui.task("正在解密…") {
            io {
                for (f in files) {
                    val name = f.name.removeSuffix("." + Crypto.EXT).ifEmpty { f.name + ".dec" }
                    val out = FileOps.unique(f.parentFile!!, name)
                    Crypto.decryptFile(f, out, pass) { Ui.progress("${f.name} · ${FileOps.size(it)}") }
                }
            }
            done(); Ui.toast("已解密")
        }
    }

    /** Opens an encrypted file for viewing: decrypt to the cache, then open by type. */
    fun openEncrypted(f: File) = askPassword("打开加密文件", false) { pass ->
        Ui.task("正在解密…") {
            val out = io {
                val d = File(FileOps.cacheDir("decrypted"), System.nanoTime().toString()).apply { mkdirs() }
                File(d, f.name.removeSuffix("." + Crypto.EXT)).also { Crypto.decryptFile(f, it, pass) }
            }
            Opener.open(out)
        }
    }
}

/** Deletion that honours the recycle bin setting. */
object Deleter {
    fun remove(f: File) {
        if (io.github.zwsys.yunkit.fs.Trash.canTrash(f)) {
            try { io.github.zwsys.yunkit.fs.Trash.put(f); return } catch (_: Exception) {}
        }
        FileOps.delete(f)
    }
}

// ================================================================================================
// 保险库（1.5.0）
// ================================================================================================

class VaultScreen(private val fm: FileManagerScreen?) : Screen() {
    companion object {
        /** 文件列表多选 →「移入保险库」. */
        fun importFrom(fs: List<File>, fm: FileManagerScreen?, done: () -> Unit) {
            when {
                !Vault.exists -> { Nav.push(VaultScreen(fm)); Ui.toast("先创建保险库，再回来移入") }
                !Vault.unlocked -> FileCrypt.askPassword("解锁保险库", false) { p -> Ui.task("正在解锁…") { io { Vault.unlock(p) }; VaultScreen(fm).importAll(fs); done() } }
                else -> { VaultScreen(fm).importAll(fs); done() }
            }
        }
    }
    private var folder by mutableStateOf("/")
    private val back = ArrayList<String>()

    override fun onBack(): Boolean { if (back.isNotEmpty()) { folder = back.removeAt(back.lastIndex); return true }; return false }

    @Composable
    override fun Content() {
        @Suppress("UNUSED_VARIABLE") val g = Vault.gen
        if (!Vault.exists) return Setup()
        if (!Vault.unlocked) return Locked()
        val list = Vault.list(folder)
        Page(if (folder == "/") "保险库" else folder.substringAfterLast('/'), "${list.size} 项 · 已解锁", actions = {
            IconBtn(Ic.Plus, "加入文件", { addFiles() })
            IconBtn(Ic.Folder, "新建文件夹", { Ui.input("新建文件夹", "新建文件夹") { n -> if (n.isNotBlank()) Ui.task("正在创建…") { io { Vault.mkdir(folder, n.trim()) } } } })
            IconBtn(Ic.Lock, "锁上", { Vault.lock(); Ui.toast("保险库已锁上") })
            IconBtn(Ic.More, "更多", { more() })
        }) { mod ->
            if (list.isEmpty()) Centered("保险库是空的", "点右上角 + 把文件加密放进来。别的应用的文件选择器里也能看到「云匣保险库」。")
            else LazyColumn(Modifier.fillMaxSize().then(mod)) {
                items(list, key = { it.id }) { e ->
                    ListRow(e.name, if (e.isDir) "文件夹" else FileOps.size(e.size) + " · " + FileOps.date(e.time),
                        leading = { io.github.zwsys.yunkit.ui.FileIcon(FileTypes.kind(e.name, e.isDir), null, 30.dp) },
                        onLongClick = { menu(e) }) { open(e) }
                }
            }
        }
    }

    @Composable private fun Setup() {
        Page("保险库", large = true) { mod ->
            Column(Modifier.fillMaxSize().then(mod).verticalScroll(rememberScrollState()).padding(18.dp)) {
                Text("保险库是一个加了密的私密空间：放进来的文件和文件名都用 AES-256 加密，存在内部存储的 .YunKitVault 文件夹里。", fontSize = 14.sp, color = C.Text2)
                Spacer(Modifier.height(8.dp))
                Text("• 卸载云匣不会丢，换手机把整个文件夹拷过去就行\n• 解锁后，别的应用的文件选择器里能看到「云匣保险库」\n• 密码忘了就真的打不开了，云匣没有后门", fontSize = 13.sp, color = C.Text3)
                Spacer(Modifier.height(18.dp))
                PrimaryButton("创建保险库", Modifier.fillMaxWidth()) {
                    FileCrypt.askPassword("设置保险库密码", true) { p -> Ui.task("正在创建…") { io { Vault.create(p) }; Ui.toast("保险库已创建") } }
                }
            }
        }
    }

    @Composable private fun Locked() {
        Page("保险库") { _ ->
            Centered("保险库已锁定", "输入保险库密码解锁") {
                Spacer(Modifier.height(14.dp))
                PrimaryButton("解锁") { unlock() }
            }
        }
        LaunchedEffect(Unit) { unlock() }
    }

    private fun unlock() = FileCrypt.askPassword("解锁保险库", false) { p ->
        Ui.task("正在解锁…") { io { Vault.unlock(p) } }
    }

    private fun addFiles() = Ui.choose("加入保险库", listOf("选择一个文件", "选择整个文件夹", "提示：在文件列表里多选 → 更多 →「移入保险库」可一次加很多")) { i ->
        when (i) {
            0 -> Nav.push(PickFileScreen("选择要放进保险库的文件", accept = { true }) { picked -> importAll(listOf(picked)) })
            1 -> Nav.push(PickFileScreen("选择要放进保险库的文件夹", accept = { false }, pickDir = true) { picked -> importAll(listOf(picked)) })
        }
    }

    fun importAll(fs: List<File>) {
        Ui.dialog.value = {
            var del by remember { mutableStateOf(true) }
            MxDialog("加入保险库", "${fs.size} 项") {
                io.github.zwsys.yunkit.ui.CheckRow("加密后删除原文件（彻底删除，不进回收站）", del) { del = it }
                DialogButtons("加密放入") {
                    Ui.dismiss()
                    Ui.task("正在加密…") {
                        io { fs.forEach { f -> Vault.import(f, folder) { n, b -> Ui.progress("$n · ${FileOps.size(b)}") }; if (del) FileOps.delete(f) } }
                        fm?.panes?.forEach { it.refresh() }
                        Ui.toast("已放入保险库")
                    }
                }
            }
        }
    }

    private fun open(e: Vault.Entry) {
        if (e.isDir) { back += folder; folder = e.path; return }
        Ui.task("正在解密…") { val f = io { Vault.openCopy(e) }; Opener.open(f) }
    }

    private fun menu(e: Vault.Entry) {
        Ui.choose(e.name, listOf("打开", "导出到…（解密保存）", "重命名", "删除")) { i ->
            when (i) {
                0 -> open(e)
                1 -> Nav.push(PickFileScreen("导出到", accept = { false }, pickDir = true) { dir ->
                    Ui.task("正在导出…") { val out = io { Vault.exportTo(e, dir) { n, b -> Ui.progress("$n · ${FileOps.size(b)}") } }; Ui.message("已导出", out.path, "定位") { FileManagerScreen.locate(out) } }
                })
                2 -> Ui.input("重命名", e.name) { n -> if (n.isNotBlank()) Ui.task("…") { io { Vault.rename(e, n.trim()) } } }
                3 -> Ui.confirm("从保险库删除？", e.name + "\n\n删除后无法恢复。", "删除", danger = true) { Ui.task("正在删除…") { io { Vault.delete(e) } } }
            }
        }
    }

    private fun more() {
        Ui.choose("保险库", listOf("全部导出到…", "修改密码", "锁上")) { i ->
            when (i) {
                0 -> Nav.push(PickFileScreen("导出到", accept = { false }, pickDir = true) { dir ->
                    Ui.task("正在导出…") { io { val d = FileOps.unique(dir, "保险库导出").apply { mkdirs() }; Vault.list("/").forEach { Vault.exportTo(it, d) { n, b -> Ui.progress("$n · ${FileOps.size(b)}") } } }; Ui.toast("已导出") }
                })
                1 -> FileCrypt.askPassword("原密码", false) { old -> FileCrypt.askPassword("新密码", true) { new -> Ui.task("正在重新加密所有文件…") { io { Vault.changePassword(old, new) }; Ui.toast("密码已修改") } } }
                2 -> { Vault.lock(); Ui.toast("保险库已锁上") }
            }
        }
    }
}
