package io.github.zwsys.yunkit.fs

import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * 文件加密（1.5.0）：AES-256-GCM，密钥由密码经 PBKDF2-HMAC-SHA256（20 万次）派生。
 *
 * 格式 `.yenc`：魔数 "YKENC1" · 1 字节版本 · 16 字节盐 · 4 字节迭代次数 · 8 字节随机前缀 ·
 * 然后一块一块：4 字节密文长度 + 密文（每块明文 ≤ 1 MiB，各自带 16 字节认证标签）。
 * 每块的 IV = 随机前缀 + 块序号；最后一块的附加数据里标了「结束」，所以截断、换块、改一个字节都会被发现。
 * 分块是为了加密几个 GB 的视频也不用把整个文件放进内存（Android 的 GCM 解密会缓存整段密文）。
 */
object Crypto {
    private val MAGIC = "YKENC1".toByteArray()
    private const val CHUNK = 1 shl 20
    private const val ITER = 200_000
    val EXT = "yenc"

    class WrongPassword : IOException("密码不对，或者文件已损坏")

    fun isEncrypted(f: File): Boolean = try {
        f.inputStream().use { val b = ByteArray(6); it.read(b) == 6 && b.contentEquals(MAGIC) }
    } catch (_: Exception) { false }

    fun deriveKey(pass: CharArray, salt: ByteArray, iter: Int = ITER): ByteArray =
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(pass, salt, iter, 256)).encoded

    private fun iv(prefix: ByteArray, n: Int) = ByteArray(12).also { System.arraycopy(prefix, 0, it, 0, 8); it[8] = (n ushr 24).toByte(); it[9] = (n ushr 16).toByte(); it[10] = (n ushr 8).toByte(); it[11] = n.toByte() }
    private fun aad(n: Int, last: Boolean) = byteArrayOf((n ushr 24).toByte(), (n ushr 16).toByte(), (n ushr 8).toByte(), n.toByte(), if (last) 1 else 0)

    /** Encrypts [input] into [out] with a key derived from [pass]. */
    fun encrypt(input: InputStream, out: OutputStream, pass: CharArray, onBytes: (Long) -> Unit = {}) {
        val rnd = SecureRandom()
        val salt = ByteArray(16).also(rnd::nextBytes)
        val prefix = ByteArray(8).also(rnd::nextBytes)
        val key = SecretKeySpec(deriveKey(pass, salt), "AES")
        out.write(MAGIC); out.write(1); out.write(salt)
        out.write(byteArrayOf((ITER ushr 24).toByte(), (ITER ushr 16).toByte(), (ITER ushr 8).toByte(), ITER.toByte()))
        out.write(prefix)
        encryptBody(input, out, key, prefix, onBytes)
    }

    fun encryptBody(input: InputStream, out: OutputStream, key: SecretKeySpec, prefix: ByteArray, onBytes: (Long) -> Unit = {}) {
        var cur = readFull(input, CHUNK)
        var n = 0; var done = 0L
        while (true) {
            val next = if (cur.size == CHUNK) readFull(input, CHUNK) else ByteArray(0)
            val last = next.isEmpty()
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv(prefix, n)))
            c.updateAAD(aad(n, last))
            val ct = c.doFinal(cur)
            out.write(byteArrayOf((ct.size ushr 24).toByte(), (ct.size ushr 16).toByte(), (ct.size ushr 8).toByte(), ct.size.toByte()))
            out.write(ct)
            done += cur.size; onBytes(done)
            if (Thread.currentThread().isInterrupted) throw InterruptedException()
            if (last) break
            cur = next; n++
        }
        out.flush()
    }

    fun decrypt(input: InputStream, out: OutputStream, pass: CharArray, onBytes: (Long) -> Unit = {}) {
        val d = DataInputStream(input)
        val m = ByteArray(6); d.readFully(m)
        if (!m.contentEquals(MAGIC)) throw IOException("不是云匣加密的文件（.yenc）")
        val ver = d.read(); if (ver != 1) throw IOException("不支持的加密版本 $ver")
        val salt = ByteArray(16); d.readFully(salt)
        val iter = d.readInt()
        val prefix = ByteArray(8); d.readFully(prefix)
        decryptBody(d, out, SecretKeySpec(deriveKey(pass, salt, iter), "AES"), prefix, onBytes)
    }

    fun decryptBody(d: DataInputStream, out: OutputStream, key: SecretKeySpec, prefix: ByteArray, onBytes: (Long) -> Unit = {}) {
        var n = 0; var done = 0L
        while (true) {
            val len = try { d.readInt() } catch (_: java.io.EOFException) { throw IOException("文件被截断了") }
            if (len < 16 || len > CHUNK + 16) throw IOException("文件已损坏")
            val ct = ByteArray(len); d.readFully(ct)
            // A chunk is the last one exactly when nothing follows; try that first, then "more follows".
            val atEnd = d.available() == 0 && peekEof(d)
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv(prefix, n)))
            c.updateAAD(aad(n, atEnd))
            val pt = try { c.doFinal(ct) } catch (_: javax.crypto.AEADBadTagException) { throw if (n == 0) WrongPassword() else IOException("文件已损坏或被截断") }
            out.write(pt); done += pt.size; onBytes(done)
            if (Thread.currentThread().isInterrupted) throw InterruptedException()
            if (atEnd) break
            n++
        }
        out.flush()
    }

    private fun peekEof(d: DataInputStream): Boolean {
        if (!d.markSupported()) return d.available() == 0
        d.mark(1); val b = d.read(); d.reset(); return b < 0
    }

    private fun readFull(i: InputStream, n: Int): ByteArray {
        val b = ByteArray(n); var off = 0
        while (off < n) { val r = i.read(b, off, n - off); if (r < 0) break; off += r }
        return if (off == n) b else b.copyOf(off)
    }

    fun encryptFile(src: File, dst: File, pass: CharArray, onBytes: (Long) -> Unit = {}) {
        src.inputStream().buffered(1 shl 16).use { i -> dst.outputStream().buffered(1 shl 16).use { o -> encrypt(i, o, pass, onBytes) } }
    }

    fun decryptFile(src: File, dst: File, pass: CharArray, onBytes: (Long) -> Unit = {}) {
        try {
            java.io.BufferedInputStream(src.inputStream(), 1 shl 16).use { i -> dst.outputStream().buffered(1 shl 16).use { o -> decrypt(i, o, pass, onBytes) } }
        } catch (e: Exception) { dst.delete(); throw e }
    }
}
