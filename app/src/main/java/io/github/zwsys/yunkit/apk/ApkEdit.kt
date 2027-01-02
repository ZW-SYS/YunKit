package io.github.zwsys.yunkit.apk

import com.reandroid.apk.ApkModule
import com.reandroid.apkeditor.compile.BuildOptions
import com.reandroid.apkeditor.compile.Builder
import com.reandroid.apkeditor.decompile.DecompileOptions
import com.reandroid.apkeditor.decompile.Decompiler
import com.reandroid.apkeditor.merge.Merger
import com.reandroid.apkeditor.merge.MergerOptions
import com.reandroid.arsc.chunk.xml.AndroidManifestBlock
import com.reandroid.arsc.chunk.xml.ResXmlElement
import com.reandroid.arsc.model.ResourceEntry
import com.reandroid.arsc.value.Entry
import com.reandroid.arsc.value.ResConfig
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.IOException
import java.io.StringReader

/**
 * APK editing on top of REAndroid ARSCLib / APKEditor (Apache-2.0), the same engine OpenManager uses.
 * Android-free so it runs in host unit tests; the XML parser is injected ([XmlParsers.factory]).
 *
 * Every writer here produces a NEW, UNSIGNED apk next to the input (signature files are removed); sign it
 * afterwards (ApkSign) — the screens offer that in one step.
 */
object ApkEdit {
    // android:* attribute resource ids
    private const val ATTR_NAME = 0x01010003
    private const val ATTR_PERMISSION = 0x01010006
    private const val ATTR_READ_PERMISSION = 0x01010007
    private const val ATTR_WRITE_PERMISSION = 0x01010008
    private const val ATTR_EXPORTED = 0x01010010
    private const val ATTR_ENABLED = 0x0101000e
    private const val ATTR_TASK_AFFINITY = 0x01010012
    private const val ATTR_AUTHORITIES = 0x01010018
    private const val ATTR_TARGET_ACTIVITY = 0x01010202

    /** Where XML text comes from on this platform (android.util.Xml on device, kxml2 in tests). */
    object XmlParsers { @Volatile var factory: () -> XmlPullParser = { throw IllegalStateException("no XML parser") } }

    // ---- loading ------------------------------------------------------------------------------

    fun <T> open(f: File, block: (ApkModule) -> T): T {
        val m = ApkModule.loadApkFile(f)
        try { return block(m) } finally { try { m.close() } catch (_: Exception) {} }
    }

    internal fun write(m: ApkModule, out: File) {
        // Old signatures never match after an edit: drop them so the output is clearly unsigned.
        m.zipEntryMap.removeIf { isSigFile(it.alias) }
        m.apkSignatureBlock = null
        out.parentFile?.mkdirs()
        val tmp = File(out.parentFile, ".${out.name}.yk-tmp")
        m.writeApk(tmp)
        if (out.exists()) out.delete()
        if (!tmp.renameTo(out)) { tmp.copyTo(out, overwrite = true); tmp.delete() }
    }

    fun isSigFile(n: String): Boolean {
        if (!n.startsWith("META-INF/") || n.count { it == '/' } != 1) return false
        val u = n.uppercase()
        return u == "META-INF/MANIFEST.MF" || u.endsWith(".SF") || u.endsWith(".RSA") || u.endsWith(".DSA") || u.endsWith(".EC")
    }

    // ---- quick edit ---------------------------------------------------------------------------

    data class Basic(
        val label: String, val labelIsResource: Boolean, val packageName: String,
        val versionCode: Int, val versionName: String, val minSdk: Int, val targetSdk: Int,
        val debuggable: Boolean, val extractNativeLibs: Boolean?, val mainActivity: String?,
        val split: String?, val dexCount: Int,
    )

    fun basic(f: File): Basic = open(f) { m -> basic(m) }

    private fun labelOf(m: ApkModule, mf: AndroidManifestBlock): Pair<String, Boolean> {
        mf.applicationLabelString?.let { return it to false }
        val ref = mf.applicationLabelReference ?: return "" to false
        val r = labelRes(m, ref) ?: return "@0x%08x".format(ref) to true
        return (r.get()?.valueAsString ?: r.any()?.valueAsString ?: r.name ?: "") to true
    }

    private fun labelRes(m: ApkModule, ref: Int): ResourceEntry? =
        if (!m.hasTableBlock()) null else try { m.tableBlock.getResource(ref) } catch (_: Exception) { null }

    private fun basic(m: ApkModule): Basic {
        val mf = m.androidManifest ?: throw IOException("APK 中没有 AndroidManifest.xml")
        val (label, isRes) = labelOf(m, mf)
        return Basic(label, isRes, mf.packageName ?: "", mf.versionCode ?: 0, mf.versionName ?: "",
            mf.minSdkVersion ?: 1, mf.targetSdkVersion ?: 0, mf.isDebuggable, mf.isExtractNativeLibs,
            try { mf.mainActivityClassName } catch (_: Exception) { null }, mf.split,
            m.listDexFiles().size)
    }

    data class Edit(
        val label: String? = null, val packageName: String? = null, val versionCode: Int? = null,
        val versionName: String? = null, val minSdk: Int? = null, val targetSdk: Int? = null,
        val debuggable: Boolean? = null, val extractNativeLibs: Boolean? = null,
    )

    /** Applies [e] and writes [out]. A changed package name is a full rename (see [renamePackage]). */
    fun quickEdit(input: File, out: File, e: Edit) = open(input) { m ->
        val mf = m.androidManifest ?: throw IOException("APK 中没有 AndroidManifest.xml")
        if (m.hasTableBlock()) m.tableBlock // load now so label edits see resources
        e.label?.let { setLabel(m, mf, it) }
        e.packageName?.trim()?.takeIf { it.isNotEmpty() && it != mf.packageName }?.let {
            checkPackageName(it); renamePackage(mf, it)
        }
        e.versionCode?.let { mf.versionCode = it }
        e.versionName?.let { mf.versionName = it }
        e.minSdk?.let { mf.minSdkVersion = it }
        e.targetSdk?.let { mf.targetSdkVersion = it }
        e.debuggable?.let { mf.isDebuggable = it }
        e.extractNativeLibs?.let { m.setExtractNativeLibs(it) }
        mf.refresh()
        write(m, out)
    }

    private fun setLabel(m: ApkModule, mf: AndroidManifestBlock, label: String) {
        val ref = mf.applicationLabelReference
        val r = if (ref != null) labelRes(m, ref) else null
        if (r != null) {
            // Change every translation so the new name shows in every language.
            val entries = r.iterator().asSequence().toList()
            if (entries.isEmpty()) r.getOrCreate(ResConfig.getDefault()).setValueAsString(label)
            entries.forEach { it.setValueAsString(label) }
        } else mf.setApplicationLabel(label)
    }

    fun checkPackageName(p: String) {
        if (!Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+").matches(p)) throw IOException("包名格式不对：$p（至少两段，如 com.example.app）")
    }

    /**
     * Renames the package so the result installs beside the original: relative class names become
     * absolute first, then the package, authorities, own permissions and task affinities that start
     * with the old package are moved to the new one.
     */
    fun renamePackage(mf: AndroidManifestBlock, newPkg: String) {
        val old = mf.packageName ?: ""
        mf.ensureFullClassNames()
        mf.packageName = newPkg
        fun swap(v: String): String = if (old.isNotEmpty() && (v == old || v.startsWith("$old.") || v.startsWith("$old:"))) newPkg + v.substring(old.length) else v
        val app = mf.applicationElement
        // <provider android:authorities="a;b">
        app?.listElements("provider")?.forEach { p ->
            p.searchAttributeByResourceId(ATTR_AUTHORITIES)?.let { a ->
                val v = a.valueAsString ?: return@let
                a.setValueAsString(v.split(';').joinToString(";") { au -> if (au.startsWith(old)) swap(au) else "$newPkg.$au" })
            }
        }
        // <permission android:name="old.X"> declared by the app, and the matching uses / component refs
        val root = mf.manifestElement
        val ownPerms = HashSet<String>()
        root?.listElements("permission")?.forEach { el ->
            el.searchAttributeByResourceId(ATTR_NAME)?.let { a -> val v = a.valueAsString ?: return@let; if (v.startsWith("$old.")) { ownPerms += v; a.setValueAsString(swap(v)) } }
        }
        listOf("uses-permission", "permission-tree").forEach { tag ->
            root?.listElements(tag)?.forEach { el ->
                el.searchAttributeByResourceId(ATTR_NAME)?.let { a -> val v = a.valueAsString ?: return@let; if (v in ownPerms || (tag == "permission-tree" && v.startsWith(old))) a.setValueAsString(swap(v)) }
            }
        }
        root?.recursiveElements()?.forEach { el ->
            for (id in intArrayOf(ATTR_PERMISSION, ATTR_READ_PERMISSION, ATTR_WRITE_PERMISSION)) {
                el.searchAttributeByResourceId(id)?.let { a -> val v = a.valueAsString ?: return@let; if (v in ownPerms) a.setValueAsString(swap(v)) }
            }
            el.searchAttributeByResourceId(ATTR_TASK_AFFINITY)?.let { a -> val v = a.valueAsString ?: return@let; if (v.startsWith(old)) a.setValueAsString(swap(v)) }
        }
    }

    /** 克隆：new package (+ optional new name) so it installs next to the original. */
    fun clone(input: File, out: File, newPkg: String, newLabel: String?) =
        quickEdit(input, out, Edit(packageName = newPkg, label = newLabel?.takeIf { it.isNotBlank() }))

    fun suggestClonePackage(pkg: String): String = pkg.replace(Regex("\\.clone\\d*$"), "") + ".clone"

    // ---- components ---------------------------------------------------------------------------

    data class Component(val kind: String, val name: String, val exported: Boolean?, val enabled: Boolean, val actions: List<String>, val extra: String?)

    fun components(f: File): List<Component> = open(f) { m ->
        val mf = m.androidManifest ?: throw IOException("APK 中没有 AndroidManifest.xml")
        val app = mf.applicationElement ?: return@open emptyList()
        val out = ArrayList<Component>()
        for (tag in listOf("activity", "activity-alias", "service", "receiver", "provider")) {
            for (el in app.listElements(tag)) {
                val raw = AndroidManifestBlock.getAndroidNameValue(el) ?: continue
                val name = try { mf.fullClassName(raw) } catch (_: Exception) { raw }
                val exp = el.searchAttributeByResourceId(ATTR_EXPORTED)?.valueAsBoolean
                val en = el.searchAttributeByResourceId(ATTR_ENABLED)?.valueAsBoolean ?: true
                val actions = el.listElements("intent-filter").flatMap { f2 -> f2.listElements("action").mapNotNull { AndroidManifestBlock.getAndroidNameValue(it) } }.distinct()
                val extra = when (tag) {
                    "provider" -> el.searchAttributeByResourceId(ATTR_AUTHORITIES)?.valueAsString?.let { "authorities: $it" }
                    "activity-alias" -> el.searchAttributeByResourceId(ATTR_TARGET_ACTIVITY)?.valueAsString?.let { "→ $it" }
                    else -> el.searchAttributeByResourceId(ATTR_PERMISSION)?.valueAsString?.let { "permission: $it" }
                }
                out += Component(tag, name, exp, en, actions, extra)
            }
        }
        out
    }

    fun permissions(f: File): List<String> = open(f) { m -> m.androidManifest?.usesPermissions?.toList().orEmpty() }

    // ---- manifest text ------------------------------------------------------------------------

    /** AndroidManifest.xml as text, with resource references resolved to names (@string/app_name). */
    fun manifestXml(f: File): String = open(f) { m ->
        if (m.hasTableBlock()) try { m.tableBlock } catch (_: Exception) {}
        m.androidManifest?.serializeToXml() ?: throw IOException("APK 中没有 AndroidManifest.xml")
    }

    /** Any binary XML inside the APK (res/…xml) as text with resource names. */
    fun xmlEntry(f: File, path: String): String = open(f) { m ->
        if (m.hasTableBlock()) try { m.tableBlock } catch (_: Exception) {}
        m.loadResXmlDocument(path).also { it.setApkFile(m) }.serializeToXml()
    }

    /** Re-encodes edited manifest text into the APK; XML or reference errors are thrown before writing. */
    fun saveManifest(input: File, out: File, xml: String) = open(input) { m ->
        if (m.hasTableBlock()) m.tableBlock
        val nb = AndroidManifestBlock()
        nb.setApkFile(m)
        val p = XmlParsers.factory()
        p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
        p.setInput(StringReader(xml))
        try { nb.parse(p) } catch (e: Exception) { throw IOException("XML 无法编码：" + (e.message ?: e.javaClass.simpleName), e) }
        nb.refresh()
        if (nb.packageName.isNullOrEmpty()) throw IOException("清单里缺少 package 属性")
        m.setManifest(nb)
        write(m, out)
    }

    // ---- strings / translation mode -------------------------------------------------------------

    data class Str(val id: Int, val name: String, val base: String, val translated: String?)

    /** Locales (qualifiers) that already have string values, e.g. ["zh-rCN", "en", "ja"]. */
    fun stringLocales(f: File): List<String> = open(f) { m ->
        if (!m.hasTableBlock()) return@open emptyList()
        val set = sortedSetOf<String>()
        for (pkg in m.tableBlock) {
            val sp = pkg.getSpecTypePair("string") ?: continue
            for (tb in sp.typeBlocks) { val q = tb.resConfig; val l = q.locale; if (!l.isNullOrEmpty()) set += q.qualifiers.trimStart('-') }
        }
        set.toList()
    }

    /** Every plain string resource: default value + value for [locale] (null if missing). */
    fun strings(f: File, locale: String): List<Str> = open(f) { m ->
        if (!m.hasTableBlock()) throw IOException("此 APK 没有 resources.arsc")
        val cfg = ResConfig.parse(locale)
        val out = ArrayList<Str>()
        for (pkg in m.tableBlock) {
            val sp = pkg.getSpecTypePair("string") ?: continue
            for (r in sp.resources.asSequence()) {
                val base = r.get() ?: r.any() ?: continue
                if (base.isComplex) continue
                val b = base.valueAsString ?: continue
                val t = r.get(cfg)?.takeIf { !it.isNull }?.valueAsString
                out += Str(r.resourceId, r.name ?: "0x%08x".format(r.resourceId), b, t)
            }
        }
        out
    }

    /** Writes translations ([edits] id → text; empty text removes nothing, it is just skipped). */
    fun saveStrings(input: File, out: File, locale: String, edits: Map<Int, String>) = open(input) { m ->
        val t = m.tableBlock
        val cfg = ResConfig.parse(locale)
        var n = 0
        for ((id, text) in edits) {
            if (text.isEmpty()) continue
            val r = t.getResource(id) ?: continue
            val e: Entry = r.getOrCreate(cfg)
            e.setValueAsString(text); n++
        }
        if (n == 0) throw IOException("没有要保存的修改")
        t.refreshFull()
        write(m, out)
    }

    // ---- AntiSplit / Apktool-style decompile & build -----------------------------------------

    /** Merges split APKs ([input]: .apks / .xapk / .apkm / a folder of apks) into one apk. */
    fun antiSplit(input: File, out: File, log: (String) -> Unit) = quiet(log) {
        val o = MergerOptions()
        o.inputFile = input; o.outputFile = out; o.force = true; o.cleanMeta = true
        o.validate()
        object : Merger(o) {
            override fun logMessage(msg: String?) { msg?.let(log) }
            override fun logWarn(msg: String?) { msg?.let { log("⚠ $it") } }
            override fun logError(msg: String?, tr: Throwable?) { log("✗ " + (msg ?: tr?.message ?: "")) }
        }.run()
        if (!out.isFile) throw IOException("合并失败：没有生成输出文件")
    }

    /** Decodes resources to XML + dex to smali in [dir] (like `apktool d`). */
    fun decompile(input: File, dir: File, log: (String) -> Unit) = quiet(log) {
        val o = DecompileOptions()
        o.inputFile = input; o.outputFile = dir; o.type = "xml"; o.force = true
        o.validate()
        object : Decompiler(o) {
            override fun logMessage(msg: String?) { msg?.let(log) }
            override fun logWarn(msg: String?) { msg?.let { log("⚠ $it") } }
            override fun logError(msg: String?, tr: Throwable?) { log("✗ " + (msg ?: tr?.message ?: "")) }
        }.run()
    }

    /** Builds a decompiled [dir] back into an unsigned apk (like `apktool b`). */
    fun build(dir: File, out: File, log: (String) -> Unit) = quiet(log) {
        val o = BuildOptions()
        o.inputFile = dir; o.outputFile = out; o.force = true
        o.validate()
        object : Builder(o) {
            override fun logMessage(msg: String?) { msg?.let(log) }
            override fun logWarn(msg: String?) { msg?.let { log("⚠ $it") } }
            override fun logError(msg: String?, tr: Throwable?) { log("✗ " + (msg ?: tr?.message ?: "")) }
        }.run()
        if (!out.isFile) throw IOException("回编译失败：没有生成输出文件")
    }

    /** RES 混淆 / 资源保护：run APKEditor's Protector (renames resource dirs/files, confuses the table & manifest). */
    fun protect(input: File, out: File, keepManifest: Boolean, confuseZip: Boolean, log: (String) -> Unit) = quiet(log) {
        val o = com.reandroid.apkeditor.protect.ProtectorOptions()
        o.inputFile = input; o.outputFile = out; o.force = true
        o.skipManifest = keepManifest; o.confuse_zip = confuseZip
        val p = com.reandroid.apkeditor.protect.Protector(o)
        p.apkModule = ApkModule.loadApkFile(input)
        log("开始混淆资源…")
        p.runCommand()
        log("完成")
    }

    /** 资源表浏览 / 编辑（ARSC 全量）：every type with its entry count. */
    class ResType(val pkg: String, val type: String, val count: Int)
    class ResRow(val resId: Int, val name: String, val config: String, val value: String, val complex: Boolean)

    fun resTypes(f: File): List<ResType> = open(f) { m ->
        if (!m.hasTableBlock()) return@open emptyList()
        buildList {
            for (pkg in m.tableBlock) for (st in pkg.listSpecTypePairs())
                add(ResType(pkg.name, st.typeName, st.highestEntryCount))
        }
    }

    /** All entries of one type, each config as its own row (so translations / densities are visible). */
    fun resEntries(f: File, pkgName: String, type: String): List<ResRow> = open(f) { m ->
        if (!m.hasTableBlock()) return@open emptyList()
        buildList {
            for (pkg in m.tableBlock) {
                if (pkg.name != pkgName) continue
                val sp = pkg.getSpecTypePair(type) ?: continue
                for (r in sp.resources.asSequence()) {
                    val name = r.name ?: "0x%08x".format(r.resourceId)
                    var any = false
                    for (e in r) {
                        if (e == null || e.isNull) continue
                        any = true
                        val q = (e.resConfig?.qualifiers ?: "").ifEmpty { "(默认)" }
                        add(ResRow(r.resourceId, name, q, if (e.isComplex) "（复合值，如样式 / 数组）" else (e.valueAsString ?: e.resValue?.let { "0x%08x".format(it.data) } ?: ""), e.isComplex))
                    }
                    if (!any) add(ResRow(r.resourceId, name, "(默认)", "", false))
                }
            }
        }.sortedBy { it.resId }
    }

    fun setResValue(input: File, out: File, resId: Int, config: String, value: String) = open(input) { m ->
        val t = m.tableBlock ?: throw IOException("没有 resources.arsc")
        val r = t.getResource(resId) ?: throw IOException("找不到这个资源")
        var done = false
        for (e in r) {
            if (e == null) continue
            val q = (e.resConfig?.qualifiers ?: "").ifEmpty { "(默认)" }
            if (q == config && !e.isComplex) { e.setValueAsString(value); done = true }
        }
        if (!done) throw IOException("没找到这个配置，或它是不能直接改的复合值")
        t.refreshFull()
        write(m, out)
    }

    fun isDecompiledDir(d: File): Boolean = d.isDirectory && File(d, "AndroidManifest.xml").isFile &&
        (File(d, "resources").isDirectory || File(d, "smali").isDirectory || File(d, "root").isDirectory)

    /** One APKEditor job at a time (it keeps some static caches); [log] gets its progress lines. */
    @Synchronized
    private fun <T> quiet(@Suppress("UNUSED_PARAMETER") log: (String) -> Unit, block: () -> T): T = block()
}
