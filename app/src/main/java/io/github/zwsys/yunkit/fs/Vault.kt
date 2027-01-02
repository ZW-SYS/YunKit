package io.github.zwsys.yunkit.fs

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * 保险库（1.5.0，思路来自 Anemo）：一个加了密的私密空间。
 *
 * 放在内部存储的 `.YunKitVault/`（卸载云匣也不会丢，换手机可以整个文件夹拷走）：
 * - `vault.json`：盐、迭代次数、一段用来验证密码的密文；
 * - `index.yv`：加密的文件目录（每项：id、所在文件夹、名字、大小、时间）；
 * - `<id>.yv`：每个文件一份，8 字节随机前缀 + 与 .yenc 相同的分块 AES-256-GCM。
 * 文件名也加密，别人打开文件夹只能看到一串随机名字。密码忘了就真的打不开，云匣也没有后门。
 */
object Vault {
    class Entry(val id: String, val folder: String, val name: String, val size: Long, val time: Long, val isDir: Boolean) {
        fun json() = JSONObject().put("id", id).put("folder", folder).put("name", name).put("size", size).put("time", time).put("dir", isDir)
        val path get() = if (folder == "/") "/$name" else "$folder/$name"
    }

    val dir: File get() = File(android.os.Environment.getExternalStorageDirectory(), ".YunKitVault")
    private val meta get() = File(dir, "vault.json")
    private val indexFile get() = File(dir, "index.yv")

    @Volatile private var key: SecretKeySpec? = null
    val unlocked get() = key != null
    val exists get() = meta.isFile
    private var entries = mutableListOf<Entry>()
    private val rnd = SecureRandom()
    /** Bumped on every change so screens and the documents provider can refresh. */
    var gen by androidx.compose.runtime.mutableIntStateOf(0)

    fun create(pass: CharArray) {
        dir.mkdirs(); try { File(dir, ".nomedia").createNewFile() } catch (_: Exception) {}
        val salt = ByteArray(16).also(rnd::nextBytes)
        val k = SecretKeySpec(Crypto.deriveKey(pass, salt), "AES")
        val iv = ByteArray(12).also(rnd::nextBytes)
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, k, GCMParameterSpec(128, iv)) }
        val check = c.doFinal("YunKit vault".toByteArray())
        meta.writeText(JSONObject().put("v", 1).put("salt", b64(salt)).put("iter", 200_000).put("iv", b64(iv)).put("check", b64(check)).toString())
        key = k; entries = mutableListOf(); saveIndex(); gen++
    }

    fun unlock(pass: CharArray) {
        val o = JSONObject(meta.readText())
        val k = SecretKeySpec(Crypto.deriveKey(pass, unb64(o.getString("salt")), o.optInt("iter", 200_000)), "AES")
        try {
            Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, k, GCMParameterSpec(128, unb64(o.getString("iv")))) }.doFinal(unb64(o.getString("check")))
        } catch (_: Exception) { throw Crypto.WrongPassword() }
        key = k; loadIndex(); gen++
    }

    fun lock() { key = null; entries = mutableListOf(); FileOps.cacheDir("vault-open").deleteRecursively(); gen++ }

    private fun k() = key ?: throw IOException("保险库已锁定")

    private fun loadIndex() {
        entries = if (!indexFile.exists()) mutableListOf() else {
            val bytes = java.io.ByteArrayOutputStream()
            readBlob(indexFile, bytes)
            val a = JSONArray(bytes.toString("UTF-8"))
            (0 until a.length()).map { a.getJSONObject(it) }.map { Entry(it.getString("id"), it.getString("folder"), it.getString("name"), it.optLong("size"), it.optLong("time"), it.optBoolean("dir")) }.toMutableList()
        }
    }

    @Synchronized private fun saveIndex() {
        val data = JSONArray().apply { entries.forEach { put(it.json()) } }.toString().toByteArray()
        val tmp = File(dir, "index.yv.tmp")
        writeBlob(data.inputStream(), tmp)
        if (!tmp.renameTo(indexFile)) { indexFile.delete(); tmp.renameTo(indexFile) }
    }

    private fun writeBlob(input: java.io.InputStream, out: File, onBytes: (Long) -> Unit = {}) {
        val prefix = ByteArray(8).also(rnd::nextBytes)
        out.outputStream().buffered(1 shl 16).use { o -> o.write(prefix); Crypto.encryptBody(input, o, k(), prefix, onBytes) }
    }

    private fun readBlob(f: File, out: java.io.OutputStream, onBytes: (Long) -> Unit = {}) {
        DataInputStream(java.io.BufferedInputStream(f.inputStream(), 1 shl 16)).use { d ->
            val prefix = ByteArray(8); d.readFully(prefix)
            Crypto.decryptBody(d, out, k(), prefix, onBytes)
        }
    }

    fun list(folder: String): List<Entry> = synchronized(this) { entries.filter { it.folder == folder } }
        .sortedWith(compareBy<Entry> { !it.isDir }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name })
    fun find(id: String) = synchronized(this) { entries.firstOrNull { it.id == id } }
    fun all(): List<Entry> = synchronized(this) { entries.toList() }

    private fun newId() = ByteArray(12).also(rnd::nextBytes).joinToString("") { "%02x".format(it) }
    private fun uniqueName(folder: String, name: String): String {
        val names = list(folder).map { it.name.lowercase() }.toSet()
        if (name.lowercase() !in names) return name
        val base = name.substringBeforeLast('.'); val ext = name.substringAfterLast('.', "").let { if (it.isEmpty() || it == name) "" else ".$it" }
        var i = 2; while ("$base ($i)$ext".lowercase() in names) i++
        return "$base ($i)$ext"
    }

    fun mkdir(folder: String, name: String): Entry {
        val e = Entry(newId(), folder, uniqueName(folder, FileOps.validName(name)), 0, System.currentTimeMillis(), true)
        synchronized(this) { entries += e }; saveIndex(); gen++; return e
    }

    /** Encrypts [src] (a file or a folder, recursively) into [folder]. */
    fun import(src: File, folder: String, onBytes: (String, Long) -> Unit = { _, _ -> }) {
        if (src.isDirectory) {
            val d = mkdir(folder, src.name)
            src.listFiles()?.sortedBy { it.name }?.forEach { import(it, d.path, onBytes) }
            return
        }
        src.inputStream().use { i -> add(folder, src.name, i, src.lastModified()) { onBytes(src.name, it) } }
    }

    fun add(folder: String, name: String, input: java.io.InputStream, mtime: Long = System.currentTimeMillis(), onBytes: (Long) -> Unit = {}): Entry {
        val id = newId()
        var size = 0L
        writeBlob(input, File(dir, "$id.yv")) { size = it; onBytes(it) }
        val e = Entry(id, folder, uniqueName(folder, name), size, mtime, false)
        synchronized(this) { entries += e }; saveIndex(); gen++
        return e
    }

    /** Replaces the content of an existing file (documents provider writes). */
    fun replace(id: String, input: java.io.InputStream) {
        val old = find(id) ?: throw IOException("文件不存在")
        var size = 0L
        val tmp = File(dir, "$id.yv.tmp")
        writeBlob(input, tmp) { size = it }
        val f = File(dir, "$id.yv"); f.delete(); tmp.renameTo(f)
        synchronized(this) { entries.remove(old); entries += Entry(id, old.folder, old.name, size, System.currentTimeMillis(), false) }
        saveIndex(); gen++
    }

    fun export(e: Entry, out: java.io.OutputStream, onBytes: (Long) -> Unit = {}) = readBlob(File(dir, e.id + ".yv"), out, onBytes)

    /** Decrypts [e] (recursively for folders) into [dstDir] on normal storage. */
    fun exportTo(e: Entry, dstDir: File, onBytes: (String, Long) -> Unit = { _, _ -> }): File {
        if (e.isDir) {
            val d = FileOps.unique(dstDir, e.name).apply { mkdirs() }
            list(e.path).forEach { exportTo(it, d, onBytes) }
            return d
        }
        val t = FileOps.unique(dstDir, e.name)
        try { t.outputStream().buffered(1 shl 16).use { o -> export(e, o) { onBytes(e.name, it) } } } catch (x: Exception) { t.delete(); throw x }
        t.setLastModified(e.time)
        return t
    }

    /** A decrypted temporary copy for viewing (wiped on lock). */
    fun openCopy(e: Entry): File {
        val d = File(FileOps.cacheDir("vault-open"), e.id).apply { mkdirs() }
        val t = File(d, e.name)
        if (!t.exists() || t.length() != e.size) t.outputStream().buffered(1 shl 16).use { export(e, it) }
        return t
    }

    fun delete(e: Entry) {
        if (e.isDir) list(e.path).forEach { delete(it) }
        File(dir, e.id + ".yv").delete()
        synchronized(this) { entries.removeAll { it.id == e.id } }
        saveIndex(); gen++
    }

    fun rename(e: Entry, newName: String) {
        val n = uniqueName(e.folder, FileOps.validName(newName))
        synchronized(this) {
            val i = entries.indexOfFirst { it.id == e.id }; if (i < 0) return
            entries[i] = Entry(e.id, e.folder, n, e.size, e.time, e.isDir)
            if (e.isDir) {
                val oldP = e.path; val newP = if (e.folder == "/") "/$n" else "${e.folder}/$n"
                entries.replaceAll { x -> if (x.folder == oldP || x.folder.startsWith("$oldP/")) Entry(x.id, newP + x.folder.removePrefix(oldP), x.name, x.size, x.time, x.isDir) else x }
            }
        }
        saveIndex(); gen++
    }

    fun changePassword(old: CharArray, new: CharArray) {
        unlock(old)
        // The file key is the password-derived key, so re-encrypt everything with the new one.
        val oldKey = k()
        val items = all().filter { !it.isDir }
        val salt = ByteArray(16).also(rnd::nextBytes)
        val nk = SecretKeySpec(Crypto.deriveKey(new, salt), "AES")
        for (e in items) {
            val f = File(dir, e.id + ".yv"); val tmp = File(dir, e.id + ".yv.new")
            val pipeIn = java.io.PipedInputStream(1 shl 16); val pipeOut = java.io.PipedOutputStream(pipeIn)
            var err: Throwable? = null
            val t = Thread { try { pipeOut.use { o -> DataInputStream(java.io.BufferedInputStream(f.inputStream())).use { d -> val p = ByteArray(8); d.readFully(p); Crypto.decryptBody(d, o, oldKey, p) } } } catch (x: Throwable) { err = x } }
            t.start()
            val prefix = ByteArray(8).also(rnd::nextBytes)
            tmp.outputStream().buffered().use { o -> o.write(prefix); Crypto.encryptBody(pipeIn, o, nk, prefix) }
            t.join(); err?.let { tmp.delete(); throw it }
            f.delete(); tmp.renameTo(f)
        }
        val iv = ByteArray(12).also(rnd::nextBytes)
        val check = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, nk, GCMParameterSpec(128, iv)) }.doFinal("YunKit vault".toByteArray())
        key = nk; saveIndex()
        meta.writeText(JSONObject().put("v", 1).put("salt", b64(salt)).put("iter", 200_000).put("iv", b64(iv)).put("check", b64(check)).toString())
        gen++
    }

    private fun b64(b: ByteArray) = android.util.Base64.encodeToString(b, android.util.Base64.NO_WRAP)
    private fun unb64(s: String) = android.util.Base64.decode(s, android.util.Base64.NO_WRAP)
}
