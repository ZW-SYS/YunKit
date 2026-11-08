package io.github.zwsys.yunkit.apk

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.PKCS8EncodedKeySpec
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

class SignKey(val name: String, val key: PrivateKey, val certs: List<X509Certificate>)

/** Keys used for APK signing: the app's own default key, and user keystores (JKS / PKCS12 / BKS). */
object Keys {
    /**
     * The built-in key. Generated once per install (RSA-2048, self-signed, 30 years) and kept in the
     * app's private files dir. It is a convenience "test" key — anyone who wants a stable identity
     * should import their own keystore.
     */
    fun defaultKey(dir: File): SignKey {
        dir.mkdirs()
        val pk = File(dir, "default.pk8"); val crt = File(dir, "default.x509.der")
        if (!pk.exists() || !crt.exists()) {
            val kpg = KeyPairGenerator.getInstance("RSA"); kpg.initialize(2048, SecureRandom())
            val kp = kpg.generateKeyPair()
            val der = SelfSigned.create(kp.private, kp.public.encoded, "CN=YunKit Default Key, O=YunKit", 30)
            crt.writeBytes(der); pk.writeBytes(kp.private.encoded)
        }
        val key = KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(pk.readBytes()))
        val cert = CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(crt.readBytes())) as X509Certificate
        return SignKey("YunKit 默认密钥", key, listOf(cert))
    }

    /** Aliases that hold a private key. */
    fun aliases(file: File, storePass: String): List<String> = when (val ks = load(file, storePass)) {
        is Loaded.Std -> ks.ks.aliases().toList().filter { ks.ks.isKeyEntry(it) }
        is Loaded.Jks -> ks.entries.filter { it.encKey != null }.map { it.alias }
    }

    fun load(file: File, storePass: String, alias: String, keyPass: String): SignKey = when (val ks = load(file, storePass)) {
        is Loaded.Std -> {
            val a = alias.ifEmpty { ks.ks.aliases().toList().firstOrNull { ks.ks.isKeyEntry(it) } ?: throw IOException("密钥库中没有私钥") }
            val k = ks.ks.getKey(a, keyPass.ifEmpty { storePass }.toCharArray()) as? PrivateKey ?: throw IOException("别名「$a」不是私钥条目")
            val chain = ks.ks.getCertificateChain(a)?.map { it as X509Certificate } ?: throw IOException("别名「$a」没有证书")
            SignKey(a, k, chain)
        }
        is Loaded.Jks -> {
            val e = (if (alias.isEmpty()) ks.entries.firstOrNull { it.encKey != null } else ks.entries.firstOrNull { it.alias.equals(alias, true) })
                ?: throw IOException("找不到别名：$alias")
            val enc = e.encKey ?: throw IOException("别名「${e.alias}」不是私钥条目")
            val pkcs8 = Jks.decryptKey(enc, keyPass.ifEmpty { storePass })
            val cf = CertificateFactory.getInstance("X.509")
            val certs = e.certs.map { cf.generateCertificate(ByteArrayInputStream(it)) as X509Certificate }
            val algo = certs.firstOrNull()?.publicKey?.algorithm ?: "RSA"
            SignKey(e.alias, KeyFactory.getInstance(algo).generatePrivate(PKCS8EncodedKeySpec(pkcs8)), certs)
        }
    }

    private sealed class Loaded {
        class Std(val ks: KeyStore) : Loaded()
        class Jks(val entries: List<io.github.zwsys.yunkit.apk.Jks.Entry>) : Loaded()
    }

    private fun load(file: File, storePass: String): Loaded {
        val head = file.inputStream().use { val b = ByteArray(4); it.read(b); b }
        val magic = ((head[0].toLong() and 0xFF) shl 24) or ((head[1].toLong() and 0xFF) shl 16) or ((head[2].toLong() and 0xFF) shl 8) or (head[3].toLong() and 0xFF)
        if (magic == 0xFEEDFEEDL) return Loaded.Jks(Jks.read(file.readBytes(), storePass))
        if (magic == 0xCECECECEL) throw IOException("暂不支持 JCEKS 格式，请先用 keytool 转换为 PKCS12")
        for (type in listOf("PKCS12", "BKS")) {
            try {
                val ks = KeyStore.getInstance(type)
                file.inputStream().use { ks.load(it, storePass.toCharArray()) }
                return Loaded.Std(ks)
            } catch (e: Exception) {
                val m = (e.message ?: "") + (e.cause?.message ?: "")
                if (m.contains("password", true) || m.contains("mac", true) || e is java.security.UnrecoverableKeyException) throw IOException("密钥库密码错误")
            }
        }
        throw IOException("无法识别的密钥库格式（支持 JKS / PKCS12 / BKS）")
    }

    fun describe(c: X509Certificate): String = buildString {
        appendLine("主体：${c.subjectX500Principal.name}")
        appendLine("颁发者：${c.issuerX500Principal.name}")
        appendLine("序列号：${c.serialNumber.toString(16)}")
        val f = SimpleDateFormat("yyyy-MM-dd", Locale.CHINA)
        appendLine("有效期：${f.format(c.notBefore)} 至 ${f.format(c.notAfter)}")
        appendLine("签名算法：${c.sigAlgName}")
        appendLine("公钥：${c.publicKey.algorithm}${keyBits(c)}")
        appendLine("MD5：${digest("MD5", c.encoded)}")
        appendLine("SHA-1：${digest("SHA-1", c.encoded)}")
        appendLine("SHA-256：${digest("SHA-256", c.encoded)}")
        append("公钥 SHA-256：${digest("SHA-256", c.publicKey.encoded)}")
    }

    private fun keyBits(c: X509Certificate): String = when (val k = c.publicKey) {
        is java.security.interfaces.RSAPublicKey -> " ${k.modulus.bitLength()} 位"
        is java.security.interfaces.ECPublicKey -> " ${k.params.curve.field.fieldSize} 位"
        else -> ""
    }

    fun digest(algo: String, b: ByteArray) = MessageDigest.getInstance(algo).digest(b).joinToString(":") { "%02X".format(it) }
}

/** Minimal reader for Sun's legacy JKS format (Android has no JKS provider). */
object Jks {
    class Entry(val alias: String, val encKey: ByteArray?, val certs: List<ByteArray>)

    fun read(b: ByteArray, storePass: String): List<Entry> {
        val inp = DataInputStream(ByteArrayInputStream(b))
        if (inp.readInt() != 0xFEEDFEED.toInt()) throw IOException("不是 JKS 文件")
        val ver = inp.readInt()
        if (ver != 1 && ver != 2) throw IOException("不支持的 JKS 版本 $ver")
        val n = inp.readInt()
        val list = ArrayList<Entry>()
        repeat(n) {
            when (inp.readInt()) {
                1 -> {
                    val alias = inp.readUTF(); inp.readLong()
                    val key = ByteArray(inp.readInt()).also { inp.readFully(it) }
                    val cn = inp.readInt()
                    val certs = (0 until cn).map { if (ver == 2) inp.readUTF(); ByteArray(inp.readInt()).also { a -> inp.readFully(a) } }
                    list += Entry(alias, key, certs)
                }
                2 -> {
                    val alias = inp.readUTF(); inp.readLong()
                    if (ver == 2) inp.readUTF()
                    val c = ByteArray(inp.readInt()).also { inp.readFully(it) }
                    list += Entry(alias, null, listOf(c))
                }
                else -> throw IOException("JKS 条目类型无法识别")
            }
        }
        // Integrity check: SHA1(password(UTF-16BE) + "Mighty Aphrodite" + data)
        val dataLen = b.size - 20
        val md = MessageDigest.getInstance("SHA-1")
        md.update(pw(storePass)); md.update("Mighty Aphrodite".toByteArray(Charsets.UTF_8)); md.update(b, 0, dataLen)
        if (!md.digest().contentEquals(b.copyOfRange(dataLen, b.size))) throw IOException("密钥库密码错误")
        return list
    }

    private fun pw(p: String): ByteArray { val o = ByteArray(p.length * 2); p.forEachIndexed { i, c -> o[i * 2] = (c.code shr 8).toByte(); o[i * 2 + 1] = c.code.toByte() }; return o }

    /** Decrypts Sun's proprietary key protection (OID 1.3.6.1.4.1.42.2.17.1.1) → PKCS#8 DER. */
    fun decryptKey(epki: ByteArray, keyPass: String): ByteArray {
        val r = Der(epki)
        r.enter(0x30); r.skip() /* AlgorithmIdentifier */
        val prot = r.read(0x04)
        if (prot.size < 40) throw IOException("JKS 私钥数据损坏")
        val salt = prot.copyOfRange(0, 20)
        val enc = prot.copyOfRange(20, prot.size - 20)
        val check = prot.copyOfRange(prot.size - 20, prot.size)
        val p = pw(keyPass)
        val out = ByteArray(enc.size)
        var digest = salt
        var i = 0
        val md = MessageDigest.getInstance("SHA-1")
        while (i < enc.size) {
            md.update(p); md.update(digest); digest = md.digest()
            for (j in digest.indices) { if (i >= enc.size) break; out[i] = (enc[i].toInt() xor digest[j].toInt()).toByte(); i++ }
        }
        md.update(p); md.update(out)
        if (!md.digest().contentEquals(check)) throw IOException("密钥密码错误")
        return out
    }
}

/** Tiny DER reader, enough for EncryptedPrivateKeyInfo. */
private class Der(val b: ByteArray) {
    var p = 0
    private fun len(): Int {
        val f = b[p++].toInt() and 0xFF
        if (f < 0x80) return f
        var l = 0; repeat(f and 0x7F) { l = (l shl 8) or (b[p++].toInt() and 0xFF) }; return l
    }
    fun enter(tag: Int) { if ((b[p++].toInt() and 0xFF) != tag) throw IOException("DER 结构错误"); len() }
    fun skip() { p++; val l = len(); p += l }
    fun read(tag: Int): ByteArray { if ((b[p++].toInt() and 0xFF) != tag) throw IOException("DER 结构错误"); val l = len(); return b.copyOfRange(p, p + l).also { p += l } }
}

/** Builds a self-signed X.509 v3 certificate by hand (Android ships no public cert builder). */
object SelfSigned {
    fun create(key: PrivateKey, spki: ByteArray, dn: String, years: Int): ByteArray {
        val name = name(dn)
        val now = System.currentTimeMillis() - 60_000
        val notAfter = now + years * 365L * 24 * 3600 * 1000
        val sigAlg = seq(oid("1.2.840.113549.1.1.11"), byteArrayOf(0x05, 0x00))
        val tbs = seq(
            tlv(0xA0, int(BigInteger.valueOf(2))),
            int(BigInteger(64, SecureRandom()).abs().add(BigInteger.ONE)),
            sigAlg, name, seq(time(now), time(notAfter)), name, spki,
        )
        val s = Signature.getInstance("SHA256withRSA"); s.initSign(key); s.update(tbs)
        return seq(tbs, sigAlg, tlv(0x03, byteArrayOf(0) + s.sign()))
    }

    private fun name(dn: String): ByteArray {
        val rdns = dn.split(',').map { it.trim() }.filter { it.contains('=') }.map {
            val (k, v) = it.split('=', limit = 2)
            val o = when (k.trim().uppercase()) { "CN" -> "2.5.4.3"; "O" -> "2.5.4.10"; "OU" -> "2.5.4.11"; "C" -> "2.5.4.6"; "L" -> "2.5.4.7"; "ST" -> "2.5.4.8"; else -> "2.5.4.3" }
            tlv(0x31, seq(oid(o), tlv(0x0C, v.trim().toByteArray(Charsets.UTF_8))))
        }
        return seq(*rdns.toTypedArray())
    }

    private fun time(ms: Long): ByteArray {
        val utc = TimeZone.getTimeZone("UTC")
        val y = java.util.Calendar.getInstance(utc).apply { timeInMillis = ms }.get(java.util.Calendar.YEAR)
        return if (y < 2050) tlv(0x17, SimpleDateFormat("yyMMddHHmmss'Z'", Locale.US).apply { timeZone = utc }.format(Date(ms)).toByteArray())
        else tlv(0x18, SimpleDateFormat("yyyyMMddHHmmss'Z'", Locale.US).apply { timeZone = utc }.format(Date(ms)).toByteArray())
    }

    private fun int(v: BigInteger) = tlv(0x02, v.toByteArray())
    private fun seq(vararg parts: ByteArray) = tlv(0x30, parts.fold(ByteArray(0)) { a, b -> a + b })
    private fun oid(s: String): ByteArray {
        val p = s.split('.').map { it.toLong() }
        val o = ByteArrayOutputStream(); o.write((p[0] * 40 + p[1]).toInt())
        for (v in p.drop(2)) {
            val stack = ArrayList<Int>(); var x = v
            stack += (x and 0x7F).toInt(); x = x shr 7
            while (x > 0) { stack += ((x and 0x7F) or 0x80).toInt(); x = x shr 7 }
            stack.reversed().forEach { o.write(it) }
        }
        return tlv(0x06, o.toByteArray())
    }
    private fun tlv(tag: Int, v: ByteArray): ByteArray {
        val o = ByteArrayOutputStream(); o.write(tag)
        val l = v.size
        when {
            l < 0x80 -> o.write(l)
            l < 0x100 -> { o.write(0x81); o.write(l) }
            l < 0x10000 -> { o.write(0x82); o.write(l shr 8); o.write(l and 0xFF) }
            else -> { o.write(0x83); o.write(l shr 16); o.write((l shr 8) and 0xFF); o.write(l and 0xFF) }
        }
        o.write(v); return o.toByteArray()
    }
}
