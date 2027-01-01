package io.github.zwsys.yunkit.mtp

import android.content.Context
import android.content.SharedPreferences
import dalvik.system.DexClassLoader
import io.github.zwsys.yunkit.YunKitApp
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.PrintWriter
import java.io.StringWriter
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.util.Locale
import java.util.zip.ZipFile

/**
 * MT 管理器插件（.mtp）宿主。
 *
 * - v3（pluginSdkVersion 3）：包里是编译好的 classes.dex，接口用 MT 官方开源的 API（Apache-2.0，打包在 libs/mt-plugin-api-3.0.0.jar）。
 * - v2（pluginSdkVersion 2）：包里是 Java 源码，安装时在手机上用 ECJ 编译、dx 转 dex；接口是 mtp-v2-api/ 里按 MT 公开文档写的兼容定义，
 *   运行时放在一个单独的类加载器里，避免和 v3 同名的类冲突。
 *
 * 支持的接口：翻译引擎（TranslationEngine / BatchTranslationEngine）、文本编辑器快捷功能 / 工具菜单 / 浮动菜单、设置界面。
 */
object MtPlugins {
    class Plugin(
        val id: String, val name: String, val description: String, val versionName: String, val versionCode: Int,
        val sdk: Int, val dir: File, val interfaces: List<String>, val mainPreference: String?,
    ) {
        val enabled get() = !File(dir, ".disabled").exists()
        val log get() = File(dir, "plugin.log")
        val icon: File? get() = listOf("icon.png", "icon.jpg", "icon.webp").map { File(dir, it) }.firstOrNull { it.exists() }
    }

    /** One usable thing a plugin exports. [kind] is one of the KIND_ constants. */
    class Export(val plugin: Plugin, val className: String, val kind: String, val obj: Any) {
        val label: String get() = try { (MtReflect.call(obj, "name") as? CharSequence)?.let { MtPlugins.res(plugin, it) }?.ifBlank { null } ?: className.substringAfterLast('.') } catch (_: Throwable) { className.substringAfterLast('.') }
    }

    private val strCache = HashMap<String, Pair<MtLocal, MtLocal>>()

    /** MT's rule: a text that is exactly {key} or {pack:key} is looked up in the plugin's language packs (then in every pack it ships). */
    fun res(p: Plugin, v: CharSequence?): String {
        val t = v?.toString() ?: return ""
        if (!(t.length > 2 && t.startsWith("{") && t.endsWith("}"))) return t
        val key = t.substring(1, t.length - 1)
        val (main, any) = strCache.getOrPut(p.dir.path) {
            val all = (listOf(File(p.dir, "assets"), p.dir) + (File(p.dir, "assets").listFiles()?.filter { it.isDirectory } ?: emptyList()))
                .flatMap { d -> d.listFiles()?.filter { it.name.endsWith(".mtl", true) }?.map { it.name.dropLast(4).substringBefore('-') } ?: emptyList() }.distinct()
            MtLocal.load(p.dir, listOf("strings", "String")) to MtLocal.load(p.dir, all.ifEmpty { listOf("strings") })
        }
        if (key.contains(':')) {
            val pack = key.substringBefore(':'); val k = key.substringAfter(':')
            if (pack == "lang") return MtLocal.LANGUAGE_NAMES[k] ?: k
            return MtLocal.load(p.dir, listOf(pack)).get(k) ?: t
        }
        return main.get(key) ?: any.get(key) ?: BUILTIN[key] ?: t
    }

    /** MT's built-in strings plugins may use without defining them. */
    val BUILTIN = mapOf("ok" to "确定", "cancel" to "取消", "close" to "关闭", "tip" to "提示", "notice" to "提示", "information" to "提示", "warning" to "警告",
        "error" to "错误", "loading" to "正在加载…", "preparing" to "正在准备…", "reloading" to "正在重新加载…", "processing" to "正在处理…", "canceling" to "正在取消…",
        "press_again_to_cancel" to "再按一次取消操作", "out_of_memory_error" to "运行内存不足", "dual_progress_dialog_total" to "总进度")

    const val KIND_TRANSLATE = "翻译引擎"
    const val KIND_FUNCTION = "快捷功能"
    const val KIND_TOOL_MENU = "工具菜单"
    const val KIND_FLOATING_MENU = "浮动菜单"

    val root: File get() = File(YunKitApp.app.filesDir, "mtp").apply { mkdirs() }

    private val loaders = HashMap<String, ClassLoader>()
    private val exports = HashMap<String, List<Export>>()

    // ---------------------------------------------------------------- manifest

    /** MT manifests are JSON5-ish: // comments, unquoted keys, trailing commas. */
    fun parseLenient(text: String): JSONObject {
        val sb = StringBuilder(text.length)
        var i = 0; var inStr = false; var q = '"'
        while (i < text.length) {
            val c = text[i]
            if (inStr) {
                sb.append(c)
                if (c == '\\' && i + 1 < text.length) { sb.append(text[i + 1]); i += 2; continue }
                if (c == q) inStr = false
                i++; continue
            }
            when {
                c == '"' -> { inStr = true; q = c; sb.append(c); i++ }
                c == '/' && i + 1 < text.length && text[i + 1] == '/' -> { while (i < text.length && text[i] != '\n') i++ }
                c == '/' && i + 1 < text.length && text[i + 1] == '*' -> { val e = text.indexOf("*/", i + 2); i = if (e < 0) text.length else e + 2 }
                else -> { sb.append(c); i++ }
            }
        }
        var s = sb.toString()
        s = Regex("""([{,]\s*)([A-Za-z_$][A-Za-z0-9_$]*)\s*:""").replace(s) { "${it.groupValues[1]}\"${it.groupValues[2]}\":" }
        s = Regex(""",(\s*[}\]])""").replace(s) { it.groupValues[1] }
        return JSONObject(s)
    }

    private fun readPlugin(dir: File): Plugin {
        val mf = File(dir, "manifest.json")
        if (!mf.exists()) throw IOException("不是 MT 插件：缺少 manifest.json")
        val j = parseLenient(mf.readText())
        val id = j.optString("pluginID").ifEmpty { throw IOException("manifest.json 里没有 pluginID") }
        val ls = MtLocal.load(dir, listOf("strings", "String"))
        val anyPacks = MtLocal.load(dir, (listOf(File(dir, "assets"), dir).flatMap { d -> d.listFiles()?.filter { it.name.endsWith(".mtl", true) }?.map { it.name.dropLast(4).substringBefore('-') } ?: emptyList() }).distinct().ifEmpty { listOf("strings") })
        fun res(v: String) = if (v.length > 2 && v.startsWith("{") && v.endsWith("}")) { val k = v.substring(1, v.length - 1); ls.get(k) ?: anyPacks.get(k) ?: BUILTIN[k] ?: v } else v
        val ifs = j.optJSONArray("interfaces") ?: JSONArray()
        return Plugin(id, res(j.optString("name", id)), res(j.optString("description", "")), j.optString("versionName", ""), j.optInt("versionCode", 0),
            j.optInt("pluginSdkVersion", 2), dir, (0 until ifs.length()).map { ifs.getString(it) }, j.optString("mainPreference").ifEmpty { null })
    }

    fun list(): List<Plugin> = (root.listFiles() ?: emptyArray()).filter { it.isDirectory && File(it, "manifest.json").exists() }
        .mapNotNull { try { readPlugin(it) } catch (_: Exception) { null } }.sortedBy { it.name }

    // ---------------------------------------------------------------- install

    /** Peeks at a .mtp without installing. */
    fun inspect(mtp: File): Plugin {
        val tmp = File(YunKitApp.app.cacheDir, "mtp-peek/" + System.nanoTime()).apply { mkdirs() }
        try {
            ZipFile(mtp).use { z ->
                for (e in z.entries().toList().filter { !it.isDirectory && (it.name == "manifest.json" || it.name.endsWith(".mtl", true) || it.name in setOf("icon.png", "icon.jpg", "icon.webp")) }) {
                    val name = e.name
                    if (name.contains("..")) continue
                    File(tmp, name).apply { parentFile?.mkdirs() }.outputStream().use { o -> z.getInputStream(e).use { it.copyTo(o) } }
                }
            }
            return readPlugin(tmp)
        } finally { tmp.deleteRecursively() }
    }

    fun install(mtp: File, step: (String) -> Unit): Plugin {
        val stage = File(root, ".stage-" + System.nanoTime())
        try {
            step("解压")
            ZipFile(mtp).use { z ->
                for (e in z.entries()) {
                    val out = File(stage, e.name)
                    if (!out.canonicalPath.startsWith(stage.canonicalPath)) continue
                    if (e.isDirectory) { out.mkdirs(); continue }
                    out.parentFile?.mkdirs()
                    out.outputStream().use { o -> z.getInputStream(e).use { it.copyTo(o) } }
                }
            }
            val p = readPlugin(stage)
            if (p.sdk > 3) throw IOException("插件要求 MT 插件系统 v${p.sdk}，云匣目前支持 v2 和 v3。")
            if (p.sdk <= 2) MtCompiler.compileV2(stage, step)
            else if ((stage.listFiles() ?: emptyArray()).none { it.name.matches(Regex("classes\\d*\\.dex")) }) throw IOException("v3 插件里没有 classes.dex")
            val dst = File(root, p.id)
            unload(p.id)
            val old = list().firstOrNull { it.id == p.id }
            if (old != null && old.versionCode > p.versionCode) throw IOException("已安装更高版本（${old.versionName}），不能降级安装。")
            // keep the plugin's settings across updates
            File(dst, "prefs.xml").takeIf { it.exists() }?.copyTo(File(stage, "prefs.xml"), true)
            dst.deleteRecursively()
            if (!stage.renameTo(dst)) { stage.copyRecursively(dst, true); stage.deleteRecursively() }
            return readPlugin(dst)
        } finally { stage.deleteRecursively() }
    }

    fun uninstall(p: Plugin) {
        unload(p.id)
        YunKitApp.app.deleteSharedPreferences(prefsName(p.id))
        p.dir.deleteRecursively()
    }

    fun setEnabled(p: Plugin, on: Boolean) { val f = File(p.dir, ".disabled"); if (on) f.delete() else f.writeText("") }

    private fun unload(id: String) { loaders.remove(id); exports.remove(id); strCache.clear() }

    // ---------------------------------------------------------------- loading

    fun prefsName(id: String) = "mtp_" + id.replace(Regex("[^A-Za-z0-9_.]"), "_")
    fun prefs(p: Plugin): SharedPreferences = YunKitApp.app.getSharedPreferences(prefsName(p.id), Context.MODE_PRIVATE)

    /** Hides MT API v3 from v2 plugins so the v2 classes of the same name are used. */
    private val v2Parent: ClassLoader by lazy {
        val app = MtPlugins::class.java.classLoader!!
        val filter = object : ClassLoader(app) {
            override fun loadClass(name: String, resolve: Boolean): Class<*> {
                if (name.startsWith("bin.mt.plugin.api.") || name.startsWith("android.support.annotation.")) throw ClassNotFoundException(name)
                return super.loadClass(name, resolve)
            }
        }
        val dex = MtCompiler.asset("v2api.dex")
        DexClassLoader(dex.path, File(YunKitApp.app.codeCacheDir, "mtp-v2").apply { mkdirs() }.path, null, filter)
    }

    fun loader(p: Plugin): ClassLoader = loaders.getOrPut(p.id) {
        val dexes = (p.dir.listFiles() ?: emptyArray()).filter { it.name.matches(Regex("classes\\d*\\.dex")) }.sortedBy { it.name }
        if (dexes.isEmpty()) throw IOException("插件 ${p.name} 没有可运行的代码")
        // Android 14+ refuses writable dex files
        dexes.forEach { it.setReadOnly() }
        val opt = File(YunKitApp.app.codeCacheDir, "mtp/" + p.id).apply { mkdirs() }
        val libDir = File(p.dir, "lib").takeIf { it.isDirectory }?.path
        DexClassLoader(dexes.joinToString(File.pathSeparator) { it.path }, opt.path, libDir, if (p.sdk <= 2) v2Parent else MtPlugins::class.java.classLoader)
    }

    fun context(p: Plugin): Any = if (p.sdk <= 2) MtContextV2.create(p) else MtContextV3(p)

    /** Instantiates and initialises everything [p] exports. Failing classes are logged to the plugin log and skipped. */
    fun exportsOf(p: Plugin): List<Export> = exports.getOrPut(p.id) {
        val cl = loader(p)
        val ctx = context(p)
        val out = ArrayList<Export>()
        fun api(n: String): Class<*>? = try { cl.loadClass(n) } catch (_: Throwable) { null }
        val tr = api("bin.mt.plugin.api.translation.TranslationEngine")
        val fn = api("bin.mt.plugin.api.editor.TextEditorFunction")
        val tool = api("bin.mt.plugin.api.editor.TextEditorToolMenu")
        val floating = api("bin.mt.plugin.api.editor.TextEditorFloatingMenu")
        val batch = api("bin.mt.plugin.api.translation.BatchTranslationEngine")
        for (cn in p.interfaces) {
            try {
                val c = cl.loadClass(cn)
                val kind = when {
                    tr != null && tr.isAssignableFrom(c) -> KIND_TRANSLATE
                    batch != null && batch.isAssignableFrom(c) -> KIND_TRANSLATE
                    fn != null && fn.isAssignableFrom(c) -> KIND_FUNCTION
                    tool != null && tool.isAssignableFrom(c) -> KIND_TOOL_MENU
                    floating != null && floating.isAssignableFrom(c) -> KIND_FLOATING_MENU
                    else -> { log(p, "不支持的接口类型：$cn"); continue }
                }
                val o = c.getDeclaredConstructor().apply { isAccessible = true }.newInstance()
                MtReflect.call(o, "init", ctx)
                out += Export(p, cn, kind, o)
            } catch (t: Throwable) { log(p, "加载 $cn 失败", t) }
        }
        out
    }

    fun all(kind: String): List<Export> = list().filter { it.enabled }.flatMap { p -> try { exportsOf(p) } catch (t: Throwable) { log(p, "加载失败", t); emptyList() } }
        .filter { it.kind == kind }.filter { e -> try { MtReflect.call(e.obj, "isEnabled") as? Boolean ?: true } catch (_: Throwable) { true } }

    fun log(p: Plugin, msg: String, t: Throwable? = null) {
        try {
            val sw = StringWriter()
            sw.append(java.text.SimpleDateFormat("MM-dd HH:mm:ss", Locale.ROOT).format(java.util.Date())).append("  ").append(msg).append('\n')
            if (t != null) t.printStackTrace(PrintWriter(sw))
            p.log.appendText(sw.toString())
            if (p.log.length() > 512 * 1024) p.log.writeText(p.log.readText().takeLast(256 * 1024))
        } catch (_: Exception) {}
    }

    fun assets(p: Plugin, name: String): InputStream? {
        val f = File(p.dir, "assets/$name").takeIf { it.isFile } ?: File(p.dir, name).takeIf { it.isFile && !name.contains("..") }
        return f?.inputStream()
    }
}

/** Reflection helpers shared by the v2 bridge and the proxies. */
object MtReflect {
    fun find(target: Class<*>, name: String, args: Array<out Any?>): Method? {
        var best: Method? = null
        for (m in target.methods + target.declaredMethods) {
            if (m.name != name || m.parameterTypes.size != args.size) continue
            val ok = m.parameterTypes.withIndex().all { (i, t) -> val a = args[i]; a == null && !t.isPrimitive || a != null && box(t).isInstance(a) }
            if (ok) { best = m; break }
        }
        return best?.apply { isAccessible = true }
    }

    fun call(target: Any, name: String, vararg args: Any?): Any? {
        val m = find(target.javaClass, name, args) ?: throw NoSuchMethodException(target.javaClass.name + "." + name)
        return try { m.invoke(target, *args) } catch (e: java.lang.reflect.InvocationTargetException) { throw e.targetException ?: e }
    }

    fun box(t: Class<*>): Class<*> = when (t) {
        java.lang.Integer.TYPE -> java.lang.Integer::class.java; java.lang.Long.TYPE -> java.lang.Long::class.java
        java.lang.Boolean.TYPE -> java.lang.Boolean::class.java; java.lang.Float.TYPE -> java.lang.Float::class.java
        java.lang.Double.TYPE -> java.lang.Double::class.java; java.lang.Character.TYPE -> java.lang.Character::class.java
        java.lang.Short.TYPE -> java.lang.Short::class.java; java.lang.Byte.TYPE -> java.lang.Byte::class.java
        else -> t
    }

    /** What a proxy returns for a method it does not handle. */
    fun default(m: Method, self: Any?): Any? {
        val t = m.returnType
        return when {
            t == Void.TYPE -> null
            t == java.lang.Boolean.TYPE -> false
            t == java.lang.Integer.TYPE -> 0; t == java.lang.Long.TYPE -> 0L; t == java.lang.Float.TYPE -> 0f; t == java.lang.Double.TYPE -> 0.0
            t == java.lang.Short.TYPE -> 0.toShort(); t == java.lang.Byte.TYPE -> 0.toByte(); t == java.lang.Character.TYPE -> 0.toChar()
            self != null && t.isInstance(self) -> self
            t == String::class.java -> ""
            else -> null
        }
    }

    /** Handles Object methods for a proxy. Returns [NO] when it is not one of them. */
    val NO = Any()
    fun objectMethod(proxy: Any, m: Method, args: Array<out Any?>?, desc: () -> String): Any? = when (m.name) {
        "equals" -> if (args?.size == 1) proxy === args[0] else NO
        "hashCode" -> if (args.isNullOrEmpty()) System.identityHashCode(proxy) else NO
        "toString" -> if (args.isNullOrEmpty()) desc() else NO
        else -> NO
    }

    fun <T> proxy(ifc: Class<T>, handler: (Any, Method, Array<out Any?>) -> Any?): T {
        @Suppress("UNCHECKED_CAST")
        return Proxy.newProxyInstance(ifc.classLoader, arrayOf(ifc)) { p, m, a -> handler(p, m, a ?: emptyArray()) } as T
    }
}

/** .mtl language files: "key: value" per line, # comments. Looked up by language-country, then language, then default. */
class MtLocal(val name: String, private val maps: Map<String, Map<String, String>>) {
    companion object {
        fun parse(text0: String): Map<String, String> {
            val m = LinkedHashMap<String, String>()
            var lastKey: String? = null
            var cont = false   // previous line ended with a continuation backslash
            val text = text0.removePrefix("\uFEFF")
            for (raw in text.lineSequence()) {
                val line = raw.trimEnd('\r', ' ', '\t')
                if (cont && lastKey != null) {
                    val piece = line.trim()
                    cont = piece.endsWith("\\") && !piece.endsWith("\\\\")
                    m[lastKey] = m[lastKey] + unescape(if (cont) piece.dropLast(1) else piece)
                    continue
                }
                if (line.isBlank() || line.trimStart().startsWith("#")) { lastKey = null; continue }
                val i = line.indexOf(':')
                if (i <= 0 || line[0].isWhitespace()) { if (lastKey != null) m[lastKey] = m[lastKey] + "\n" + line.trim(); continue }
                val k = line.substring(0, i).trim(); var v = line.substring(i + 1).trim()
                cont = v.endsWith("\\") && !v.endsWith("\\\\")
                if (cont) v = v.dropLast(1)
                m[k] = unescape(v); lastKey = k
            }
            return m
        }

        private fun unescape(v: String): String {
            if (!v.contains('\\')) return v
            val sb = StringBuilder(v.length); var i = 0
            while (i < v.length) {
                val c = v[i]
                if (c == '\\' && i + 1 < v.length) {
                    when (v[i + 1]) { 'n' -> sb.append('\n'); 't' -> sb.append('\t'); 'r' -> sb.append('\r'); '\\' -> sb.append('\\'); else -> { sb.append(c); sb.append(v[i + 1]) } }
                    i += 2
                } else { sb.append(c); i++ }
            }
            return sb.toString()
        }

        fun load(dir: File, names: List<String>, langDir: File? = null): MtLocal {
            val maps = LinkedHashMap<String, MutableMap<String, String>>()
            // assets/, assets/<sub>/ and the plugin root; names match case-insensitively (strings / String / Strings)
            val dirs = listOfNotNull(langDir, File(dir, "assets"), dir) + (File(dir, "assets").listFiles()?.filter { it.isDirectory } ?: emptyList())
            for (d in dirs) for (f in d.listFiles() ?: emptyArray()) {
                if (!f.name.endsWith(".mtl", true)) continue
                val base = f.name.dropLast(4)
                val n = names.firstOrNull { base.equals(it, true) || base.startsWith("$it-", true) } ?: continue
                val lang = base.substring(n.length).removePrefix("-")
                try { maps.getOrPut(lang) { LinkedHashMap() }.putAll(parse(f.readText())) } catch (_: Exception) {}
            }
            return MtLocal(names.first(), maps)
        }

        fun lang(): String = Locale.getDefault().language
        fun langCountry(): String = Locale.getDefault().let { if (it.country.isEmpty()) it.language else it.language + "-" + it.country }

        /** Built-in names for language codes (what MT's getLanguageNameLocalString provides). */
        val LANGUAGE_NAMES: Map<String, String> = mapOf(
            "auto" to "自动检测", "zh" to "中文", "zh-CN" to "简体中文", "zh-TW" to "繁体中文", "zh-HK" to "繁体中文（香港）", "en" to "英语", "ja" to "日语",
            "ko" to "韩语", "ru" to "俄语", "fr" to "法语", "de" to "德语", "es" to "西班牙语", "pt" to "葡萄牙语", "pt-BR" to "葡萄牙语（巴西）", "it" to "意大利语",
            "ar" to "阿拉伯语", "vi" to "越南语", "th" to "泰语", "id" to "印尼语", "ms" to "马来语", "tr" to "土耳其语", "uk" to "乌克兰语", "pl" to "波兰语",
            "nl" to "荷兰语", "sv" to "瑞典语", "fi" to "芬兰语", "da" to "丹麦语", "no" to "挪威语", "cs" to "捷克语", "el" to "希腊语", "he" to "希伯来语",
            "hi" to "印地语", "bn" to "孟加拉语", "fa" to "波斯语", "hu" to "匈牙利语", "ro" to "罗马尼亚语", "bg" to "保加利亚语", "sk" to "斯洛伐克语",
            "lo" to "老挝语", "km" to "高棉语", "my" to "缅甸语", "mn" to "蒙古语", "bo" to "藏语", "ug" to "维吾尔语", "yue" to "粤语", "lzh" to "文言文",
            "zh-Hans" to "简体中文", "zh-Hant" to "繁体中文", "zh-CHS" to "简体中文", "zh-CHT" to "繁体中文", "jp" to "日语", "kor" to "韩语", "cht" to "繁体中文", "wyw" to "文言文",
        )
        val languageNames = MtLocal("language", mapOf("" to LANGUAGE_NAMES))
    }

    fun keySet(): Set<String> = maps.values.flatMap { it.keys }.toSet()
    fun get(key: String, languageCode: String? = null): String? {
        val order = if (languageCode != null) listOf(languageCode, languageCode.substringBefore('-'), "")
            else listOf(langCountry(), lang(), "zh-CN".takeIf { lang() == "zh" }, "")
        for (l in order) { if (l == null) continue; maps[l]?.get(key)?.let { return it } }
        return maps.values.firstNotNullOfOrNull { it[key] }
    }
}
