package io.github.zwsys.yunkit

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.core.content.FileProvider
import io.github.zwsys.yunkit.screens.FileManagerScreen
import io.github.zwsys.yunkit.ui.BusyOverlay
import io.github.zwsys.yunkit.ui.Nav
import io.github.zwsys.yunkit.ui.Ui
import io.github.zwsys.yunkit.ui.YunKitTheme
import java.io.File
import java.lang.ref.WeakReference
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        current = WeakReference(this)
        enableEdgeToEdge()
        if (Nav.stack.isEmpty()) Nav.push(FileManagerScreen())
        setContent { YunKitTheme { Root() } }
        if (savedInstanceState == null) handleIntent(intent)
        io.github.zwsys.yunkit.net.Updater.autoCheck()
        io.github.zwsys.yunkit.screens.AppLock.onStart(cold = savedInstanceState == null)
        Thread { io.github.zwsys.yunkit.fs.Trash.purgeOld() }.start()
    }

    private var started = false
    override fun onStart() {
        super.onStart()
        if (started) io.github.zwsys.yunkit.screens.AppLock.onStart(cold = false)
        started = true
    }

    override fun onStop() {
        super.onStop()
        io.github.zwsys.yunkit.screens.AppLock.onStop()
        if (!isChangingConfigurations) io.github.zwsys.yunkit.screens.VideoScreen.current?.onAppStop()
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        io.github.zwsys.yunkit.screens.VideoScreen.current?.onAppUserLeave()
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: android.content.res.Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPip = isInPictureInPictureMode
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    /** VIEW from another app → open in 云匣; SEND / SEND_MULTIPLE → 保存到云匣. */
    private fun handleIntent(i: Intent?) {
        i ?: return
        i.getStringExtra(io.github.zwsys.yunkit.screens.Shortcuts.EXTRA)?.let { io.github.zwsys.yunkit.screens.Shortcuts.handle(it); return }
        if (i.getStringExtra("open") == "downloads") { Nav.push(io.github.zwsys.yunkit.screens.DownloadsScreen()); return }
        when (i.action) {
            Intent.ACTION_VIEW -> i.data?.let { io.github.zwsys.yunkit.screens.Incoming.view(it) }
            Intent.ACTION_SEND -> {
                @Suppress("DEPRECATION")
                val u = if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java) else i.getParcelableExtra(Intent.EXTRA_STREAM) as? Uri
                val text = i.getStringExtra(Intent.EXTRA_TEXT)
                io.github.zwsys.yunkit.screens.Incoming.save(listOfNotNull(u), if (u == null) text else null, i.getStringExtra(Intent.EXTRA_SUBJECT))
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                @Suppress("DEPRECATION")
                val l = if (Build.VERSION.SDK_INT >= 33) i.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java) else i.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)
                io.github.zwsys.yunkit.screens.Incoming.save(l.orEmpty(), null, null)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        current = WeakReference(this)
        Nav.top?.onResume()
    }

    @Composable
    private fun Root() {
        Box(Modifier.fillMaxSize().background(io.github.zwsys.yunkit.ui.C.Bg).systemBarsPadding()) {
            io.github.zwsys.yunkit.ui.NavHost()
            BackHandler(enabled = true) {
                if (Ui.dialog.value != null) { Ui.dismiss(); return@BackHandler }
                val t = Nav.top
                if (t != null && t.onBack()) return@BackHandler
                if (Nav.stack.size > 1) Nav.pop() else finish()
            }
            io.github.zwsys.yunkit.ui.DialogHost()
            Ui.busy.value?.let { BusyOverlay(it, Ui.busyProgress.value) }
            io.github.zwsys.yunkit.screens.LockOverlay()
        }
    }

    companion object {
        private var current: WeakReference<MainActivity>? = null
        /** True while the activity shows as a picture-in-picture window (video). */
        var inPip by androidx.compose.runtime.mutableStateOf(false)
        private fun act(): MainActivity? = current?.get()
        /** The live activity, for screens that need window control (video fullscreen, orientation). */
        fun activity(): MainActivity? = act()

        fun requestStorage() {
            val a = act() ?: return
            if (Build.VERSION.SDK_INT >= 30) {
                try {
                    a.startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${a.packageName}")))
                } catch (_: ActivityNotFoundException) {
                    a.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                }
            } else {
                a.requestPermissions(arrayOf(android.Manifest.permission.READ_EXTERNAL_STORAGE, android.Manifest.permission.WRITE_EXTERNAL_STORAGE), 1)
            }
        }

        private fun uri(f: File): Uri = FileProvider.getUriForFile(YunKitApp.app, "${YunKitApp.app.packageName}.files", f)

        fun install(f: File) {
            val a = act() ?: return
            if (Build.VERSION.SDK_INT >= 26 && !a.packageManager.canRequestPackageInstalls()) {
                Ui.confirm("需要安装权限", "请允许云匣安装应用，然后再试一次。", "去设置") {
                    a.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${a.packageName}")))
                }
                return
            }
            try {
                a.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri(f), "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
            } catch (e: Exception) { Ui.error(e) }
        }

        fun share(fs: List<File>) {
            val a = act() ?: return
            val files = fs.filter { it.isFile }
            if (files.isEmpty()) { Ui.toast("只能分享文件（文件夹请先压缩）"); return }
            try {
                val i = if (files.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uri(files[0]))
                    .setType(android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(files[0].extension.lowercase()) ?: "*/*")
                else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(files.map { uri(it) })).setType("*/*")
                a.startActivity(Intent.createChooser(i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "分享"))
            } catch (e: Exception) { Ui.error(e) }
        }

        fun openUrl(url: String) {
            val a = act() ?: return
            try { a.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } catch (e: Exception) { Ui.toast("没有可打开链接的应用") }
        }

        fun dial(num: String) {
            val a = act() ?: return
            try { a.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$num"))) } catch (e: Exception) { Ui.toast("无法拨号") }
        }

        fun openExternal(f: File) {
            val a = act() ?: return
            val mime = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(f.extension.lowercase()) ?: "*/*"
            try {
                a.startActivity(Intent.createChooser(Intent(Intent.ACTION_VIEW).setDataAndType(uri(f), mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "打开方式"))
            } catch (e: Exception) { Ui.error(e) }
        }
    }
}
