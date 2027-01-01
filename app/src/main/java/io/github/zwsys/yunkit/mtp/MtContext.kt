package io.github.zwsys.yunkit.mtp

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import bin.mt.plugin.api.LocalString
import bin.mt.plugin.api.PluginContext
import bin.mt.plugin.api.preference.PluginPreference
import io.github.zwsys.yunkit.YunKitApp
import io.github.zwsys.yunkit.screens.TextEditorScreen
import io.github.zwsys.yunkit.ui.Nav
import java.io.File
import java.io.InputStream

internal object MtMain {
    private val h = Handler(Looper.getMainLooper())
    fun run(r: () -> Unit) { if (Looper.myLooper() == Looper.getMainLooper()) r() else h.post(r) }
    private var toast: Toast? = null
    fun toast(msg: CharSequence?, long: Boolean) = run {
        toast?.cancel()
        toast = Toast.makeText(YunKitApp.app, msg ?: "", if (long) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).also { it.show() }
    }
    fun cancelToast() = run { toast?.cancel() }
    fun browser(url: String) = run {
        try { YunKitApp.app.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) { toast("没有可以打开链接的应用", false) }
    }
    private val cm get() = YunKitApp.app.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    fun clip(): CharSequence = try { cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(YunKitApp.app) ?: "" } catch (_: Exception) { "" }
    fun setClip(t: CharSequence?): Boolean = try { cm.setPrimaryClip(ClipData.newPlainText("MT Plugin", t)); true } catch (_: Exception) { false }
    fun fmt(s: CharSequence?, args: Array<out Any?>): String = if (args.isEmpty()) s.toString() else try { String.format(s.toString(), *args) } catch (_: Exception) { s.toString() }
}

/** LocalString for both API versions (v2 gets it through a proxy). */
class MtLocalString(private val l: MtLocal) : LocalString {
    override fun getName() = l.name
    override fun get(key: String): String = l.get(key) ?: key
    override fun get(key: String, vararg formatArgs: Any?): String = MtMain.fmt(get(key), formatArgs)
    override fun get(key: String, languageCode: String): String = l.get(key, languageCode) ?: key
    override fun getOrDefault(key: String, def: String?): String? = l.get(key) ?: def
    override fun getOrDefault(key: String, def: String?, languageCode: String): String? = l.get(key, languageCode) ?: def
    override fun keySet(): MutableSet<String> = l.keySet().toMutableSet()
}

/** PluginContext (MT plugin API v3). */
class MtContextV3(val plugin: MtPlugins.Plugin) : PluginContext {
    private val strings by lazy { MtLocal.load(plugin.dir, listOf("strings", "String")) }
    private fun res(key: String) = key.removeSurrounding("{", "}")

    override fun getPluginId() = plugin.id
    override fun getPluginName() = plugin.name
    override fun getPluginSdkVersion() = plugin.sdk
    override fun getPluginVersionCode() = plugin.versionCode
    override fun getPluginVersionName() = plugin.versionName
    override fun getHostPackageName(): String = YunKitApp.app.packageName
    override fun getHostVersionName(): String = YunKitApp.app.packageManager.getPackageInfo(YunKitApp.app.packageName, 0).versionName ?: ""
    override fun getHostVersionCode(): Int = YunKitApp.app.packageManager.getPackageInfo(YunKitApp.app.packageName, 0).longVersionCode.toInt()
    override fun getPreferences(): SharedPreferences = MtPlugins.prefs(plugin)
    override fun getLanguage(): String = MtLocal.lang()
    override fun getCountry(): String = java.util.Locale.getDefault().country
    override fun getLanguageCountry(): String = MtLocal.langCountry()
    override fun getAssetsAsStream(name: String): InputStream? = MtPlugins.assets(plugin, name)
    override fun getStringNullable(key: String): String? = strings.get(res(key))
    override fun getString(key: String): String = strings.get(res(key)) ?: key
    override fun getString(key: String, vararg formatArgs: Any?): String = MtMain.fmt(getString(key), formatArgs)
    override fun getStringList(vararg keys: String): MutableList<String> = keys.map { getString(it) }.toMutableList()
    override fun getStringArray(vararg keys: String): Array<String> = keys.map { getString(it) }.toTypedArray()
    @Deprecated("v3") override fun getLocalString(): LocalString = MtLocalString(strings)
    @Deprecated("v3") override fun getAssetLocalString(name: String): LocalString = MtLocalString(MtLocal.load(plugin.dir, listOf(name)))
    @Deprecated("v3") override fun getFileLocalString(dir: File, name: String): LocalString = MtLocalString(MtLocal.load(dir, listOf(name), dir))
    @Deprecated("v3") override fun getLanguageNameLocalString(): LocalString = MtLocalString(MtLocal.languageNames)
    override fun getFilesDir(): File = File(plugin.dir, "files").apply { mkdirs() }
    override fun openPreference(clazz: Class<out PluginPreference>?) = MtMain.run { MtPrefs.open(plugin, clazz?.name) }
    override fun openBrowser(url: String) = MtMain.browser(url)
    override fun openBuiltinBrowser(url: String, showTitleBar: Boolean) = MtMain.browser(url)
    override fun hasClipboardText(): Boolean = MtMain.clip().isNotEmpty()
    override fun getClipboardText(): CharSequence = MtMain.clip()
    override fun setClipboardText(text: CharSequence?): Boolean = MtMain.setClip(text)
    override fun setClipboardText(text: CharSequence?, successMessage: String?): Boolean = MtMain.setClip(text).also { if (it && successMessage != null) MtMain.toast(successMessage, false) }
    override fun showToast(msg: CharSequence?) = MtMain.toast(msg, false)
    override fun showToast(msg: CharSequence?, vararg formatArgs: Any?) = MtMain.toast(MtMain.fmt(msg, formatArgs), false)
    override fun showToastL(msg: CharSequence?) = MtMain.toast(msg, true)
    override fun showToastL(msg: CharSequence?, vararg formatArgs: Any?) = MtMain.toast(MtMain.fmt(msg, formatArgs), true)
    override fun cancelToast() = MtMain.cancelToast()
    override fun log(msg: String?) = MtPlugins.log(plugin, msg ?: "")
    override fun log(msg: String?, e: Throwable?) = MtPlugins.log(plugin, msg ?: "", e)
    override fun log(e: Throwable?) = MtPlugins.log(plugin, e?.toString() ?: "", e)
    override fun openLogViewer() = MtMain.run {
        if (!plugin.log.exists()) plugin.log.writeText("")
        Nav.push(TextEditorScreen.forFile(plugin.log, plugin.name + " 日志", plugin.log.path, readOnly = true))
    }
}

/** MTPluginContext (API v2) as a proxy over the v3 implementation; the v2 interface lives in the plugin's own class loader. */
object MtContextV2 {
    fun create(p: MtPlugins.Plugin): Any {
        val cl = MtPlugins.loader(p)
        val ifc = cl.loadClass("bin.mt.plugin.api.MTPluginContext")
        val lsIfc = cl.loadClass("bin.mt.plugin.api.LocalString")
        val v3 = MtContextV3(p)
        fun wrapLs(l: LocalString): Any = java.lang.reflect.Proxy.newProxyInstance(cl, arrayOf(lsIfc)) { proxy, m, a ->
            val args = a ?: emptyArray()
            val o = MtReflect.objectMethod(proxy, m, args) { "LocalString(${l.name})" }
            if (o !== MtReflect.NO) return@newProxyInstance o
            when (m.name) {
                "getName" -> l.name
                "keySet" -> l.keySet()
                "get" -> if (args.size == 2) l.get(args[0] as String, args[1] as String) else l.get(args[0] as String)
                "getOrDefault" -> if (args.size == 3) l.getOrDefault(args[0] as String, args[1] as String?, args[2] as String) else l.getOrDefault(args[0] as String, args[1] as String?)
                else -> MtReflect.default(m, proxy)
            }
        }
        return java.lang.reflect.Proxy.newProxyInstance(cl, arrayOf(ifc)) { proxy, m, a ->
            val args = a ?: emptyArray()
            val o = MtReflect.objectMethod(proxy, m, args) { "MTPluginContext(${p.id})" }
            if (o !== MtReflect.NO) return@newProxyInstance o
            @Suppress("DEPRECATION")
            when (m.name) {
                "getLocalString" -> wrapLs(v3.localString)
                "getAssetLocalString" -> wrapLs(v3.getAssetLocalString(args[0] as String))
                "getFileLocalString" -> wrapLs(v3.getFileLocalString(args[0] as File, args[1] as String))
                "getLanguageNameLocalString" -> wrapLs(v3.languageNameLocalString)
                "showToast" -> v3.showToast(args[0] as CharSequence?)
                "showToastL" -> v3.showToastL(args[0] as CharSequence?)
                else -> MtReflect.find(MtContextV3::class.java, m.name, args)?.invoke(v3, *args) ?: MtReflect.default(m, proxy)
            }
        }
    }
}
