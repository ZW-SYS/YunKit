package io.github.zwsys.yunkit.apk

import com.android.apksig.ApkSigner
import com.android.apksig.ApkVerifier
import io.github.zwsys.yunkit.fs.ZipIndex
import java.io.File
import java.io.IOException
import java.security.cert.X509Certificate

object ApkSign {
    class Options(val v1: Boolean = true, val v2: Boolean = true, val v3: Boolean = true, val v4: Boolean = false)

    /**
     * Signs [input] into [output] with apksig. apksig re-aligns STORED entries (4 bytes, .so to 4096)
     * while writing, so the result is already zipaligned. Existing signatures are replaced.
     */
    fun sign(input: File, output: File, key: SignKey, o: Options = Options()) {
        if (input.canonicalPath == output.canonicalPath) throw IOException("输出文件不能与输入相同")
        output.parentFile?.mkdirs()
        val cfg = ApkSigner.SignerConfig.Builder(v1Name(key.name), key.key, key.certs).build()
        ApkSigner.Builder(listOf(cfg))
            .setInputApk(input)
            .setOutputApk(output)
            .setV1SigningEnabled(o.v1)
            .setV2SigningEnabled(o.v2)
            .setV3SigningEnabled(o.v3)
            .setV4SigningEnabled(o.v4)
            .apply { if (o.v4) setV4SignatureOutputFile(File(output.path + ".idsig")) }
            .setDebuggableApkPermitted(true)
            .setOtherSignersSignaturesPreserved(false)
            .setCreatedBy("YunKit")
            .build()
            .sign()
    }

    /** JAR signer names must be [A-Z0-9_-]{1,8}. */
    private fun v1Name(alias: String): String {
        val s = alias.uppercase().map { if (it in 'A'..'Z' || it in '0'..'9' || it == '_' || it == '-') it else '_' }.joinToString("").take(8)
        return if (s.isEmpty() || s.all { it == '_' }) "CERT" else s
    }

    class Verify(val ok: Boolean, val schemes: List<String>, val certs: List<X509Certificate>, val errors: List<String>, val warnings: List<String>)

    fun verify(apk: File): Verify {
        val r = ApkVerifier.Builder(apk).build().verify()
        val schemes = buildList {
            if (r.isVerifiedUsingV1Scheme) add("V1"); if (r.isVerifiedUsingV2Scheme) add("V2")
            if (r.isVerifiedUsingV3Scheme) add("V3"); if (r.isVerifiedUsingV31Scheme) add("V3.1")
        }
        return Verify(r.isVerified, schemes, r.signerCertificates, r.allErrors.map { it.toString() }, r.warnings.map { it.toString() })
    }

    /** Certificates from the v1 block even when the full verification fails (e.g. modified APK). */
    fun v1Certs(apk: File): List<X509Certificate> = try {
        val idx = ZipIndex.read(apk)
        val e = idx.entries.firstOrNull { val u = it.name.uppercase(); u.startsWith("META-INF/") && (u.endsWith(".RSA") || u.endsWith(".DSA") || u.endsWith(".EC")) }
        if (e == null) emptyList() else Pkcs7.certs(idx.readBytes(e.name))
    } catch (_: Exception) { emptyList() }
}

/** Pulls X.509 certs out of a PKCS#7 SignedData blob (v1 signature file). */
object Pkcs7 {
    fun certs(b: ByteArray): List<X509Certificate> {
        val cf = java.security.cert.CertificateFactory.getInstance("X.509")
        return try { cf.generateCertificates(b.inputStream()).map { it as X509Certificate } } catch (_: Exception) { emptyList() }
    }
}
