package io.github.zwsys.yunkit.apk

import com.reandroid.archive.ByteInputSource
import com.reandroid.arsc.chunk.xml.ResXmlDocument
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.IOException
import java.io.StringReader
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.SecureRandom
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate

/** 1.5.0：MT VIP 对应功能的引擎部分（AXml 全量编辑 / 搜索、Arsc 查询 / 对比、生成签名密钥）。 */
object ApkMore {
    /** Every binary XML in the APK (AndroidManifest.xml + res/…xml). */
    fun xmlEntries(f: File): List<String> = io.github.zwsys.yunkit.fs.ZipIndex.read(f).entries.map { it.name }
        .filter { it == "AndroidManifest.xml" || (it.startsWith("res/") && it.endsWith(".xml")) }.sorted()

    /** Re-encodes edited text of [path] back into a new APK. */
    fun saveXml(input: File, out: File, path: String, xml: String) = ApkEdit.open(input) { m ->
        if (path == "AndroidManifest.xml") { ApkEdit.saveManifest(input, out, xml); return@open }
        if (m.hasTableBlock()) m.tableBlock
        val doc = ResXmlDocument()
        doc.setApkFile(m)
        val p = ApkEdit.XmlParsers.factory()
        p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
        p.setInput(StringReader(xml))
        try { doc.parse(p) } catch (e: Exception) { throw IOException("XML 无法编码：" + (e.message ?: e.javaClass.simpleName), e) }
        doc.refreshFull()
        m.add(ByteInputSource(doc.bytes, path))
        ApkEdit.write(m, out)
    }

    class XmlHit(val path: String, val line: Int, val text: String)

    /**
     * 搜索所有 xml：[mode] 0 = 反编译后的代码文本，1 = 资源 ID（@0x7f… 或 7f…），2 = 颜色（#rrggbb），3 = 整数。
     */
    fun searchXml(f: File, q: String, mode: Int, regex: Boolean, progress: (String) -> Unit, limit: Int = 1000): List<XmlHit> = ApkEdit.open(f) { m ->
        if (m.hasTableBlock()) try { m.tableBlock } catch (_: Exception) {}
        val re = when {
            regex -> Regex(q, RegexOption.IGNORE_CASE)
            mode == 1 -> Regex(Regex.escape(q.removePrefix("@").removePrefix("0x").lowercase()), RegexOption.IGNORE_CASE)
            mode == 2 -> Regex(Regex.escape(q.removePrefix("#")), RegexOption.IGNORE_CASE)
            mode == 3 -> Regex("(?<![0-9])" + Regex.escape(q) + "(?![0-9])")
            else -> Regex(Regex.escape(q), RegexOption.IGNORE_CASE)
        }
        val out = ArrayList<XmlHit>()
        for (path in xmlEntries(f)) {
            progress(path)
            val text = try { m.loadResXmlDocument(path).also { it.setApkFile(m) }.serializeToXml() } catch (_: Exception) { continue }
            text.lineSequence().forEachIndexed { i, l -> if (out.size < limit && re.containsMatchIn(l)) out += XmlHit(path, i + 1, l.trim().take(200)) }
            if (out.size >= limit) break
        }
        out
    }

    class ResAll(val key: String, val id: Int, val type: String, val name: String, val config: String, val value: String)

    /** Every resource value (type/name/config → value) for query and compare. */
    fun resAll(f: File): List<ResAll> = ApkEdit.open(f) { m ->
        if (!m.hasTableBlock()) return@open emptyList()
        buildList {
            for (pkg in m.tableBlock) for (st in pkg.listSpecTypePairs()) {
                for (r in st.resources.asSequence()) {
                    val name = r.name ?: "0x%08x".format(r.resourceId)
                    for (e in r) {
                        if (e == null || e.isNull) continue
                        val q = (e.resConfig?.qualifiers ?: "").ifEmpty { "(默认)" }
                        val v = if (e.isComplex) "（复合值）" else (e.valueAsString ?: e.resValue?.let { "0x%08x".format(it.data) } ?: "")
                        add(ResAll("${st.typeName}/$name [$q]", r.resourceId, st.typeName, name, q, v))
                    }
                }
            }
        }
    }

    class ArscDiff(val added: List<ResAll>, val removed: List<ResAll>, val changed: List<Pair<ResAll, ResAll>>, val same: Int)

    fun arscDiff(a: File, b: File): ArscDiff {
        val x = resAll(a).associateBy { it.key }; val y = resAll(b).associateBy { it.key }
        val added = y.keys.filter { it !in x }.map { y.getValue(it) }
        val removed = x.keys.filter { it !in y }.map { x.getValue(it) }
        val changed = x.keys.filter { it in y && x.getValue(it).value != y.getValue(it).value }.map { x.getValue(it) to y.getValue(it) }
        return ArscDiff(added.sortedBy { it.key }, removed.sortedBy { it.key }, changed.sortedBy { it.first.key }, x.size - removed.size - changed.size)
    }

    /** 生成新的签名密钥：RSA（2048 / 4096）自签名证书，保存成 PKCS12（.p12，Android 和 apksigner 都认）。 */
    fun generateKeystore(out: File, alias: String, storePass: CharArray, dn: String, years: Int, bits: Int) {
        val kpg = KeyPairGenerator.getInstance("RSA"); kpg.initialize(bits, SecureRandom())
        val kp = kpg.generateKeyPair()
        val der = SelfSigned.create(kp.private, kp.public.encoded, dn, years)
        val cert = CertificateFactory.getInstance("X.509").generateCertificate(der.inputStream()) as X509Certificate
        val ks = KeyStore.getInstance("PKCS12"); ks.load(null, null)
        ks.setKeyEntry(alias, kp.private, storePass, arrayOf(cert))
        out.parentFile?.mkdirs()
        out.outputStream().use { ks.store(it, storePass) }
        @Suppress("UNUSED_VARIABLE") val unused = BigInteger.ONE
    }
}
