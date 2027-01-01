package io.github.zwsys.yunkit.fs

import org.apache.commons.compress.archivers.ArchiveInputStream
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream

/**
 * 7z / tar / tar.gz / tar.bz2 / tar.xz / .gz / .bz2 / .xz extraction (Apache Commons Compress + XZ for Java,
 * pure Java). ZIP/APK/JAR stay with YunKit's own reader (browsable as folders). Zip-slip is blocked.
 */
object Archives {
    fun kindOf(name: String): String? {
        val n = name.lowercase()
        return when {
            n.endsWith(".7z") -> "7z"
            n.endsWith(".tar") -> "tar"
            n.endsWith(".tar.gz") || n.endsWith(".tgz") -> "tgz"
            n.endsWith(".tar.bz2") || n.endsWith(".tbz2") || n.endsWith(".tbz") -> "tbz"
            n.endsWith(".tar.xz") || n.endsWith(".txz") -> "txz"
            n.endsWith(".gz") -> "gz"
            n.endsWith(".bz2") -> "bz2"
            n.endsWith(".xz") -> "xz"
            else -> null
        }
    }

    fun supported(name: String) = kindOf(name) != null

    /** Folder name for 「解压到 xxx/」. */
    fun baseName(name: String): String {
        val n = name.lowercase()
        val cut = listOf(".tar.gz", ".tar.bz2", ".tar.xz", ".tgz", ".tbz2", ".tbz", ".txz", ".tar", ".7z", ".gz", ".bz2", ".xz").firstOrNull { n.endsWith(it) } ?: return name
        return name.dropLast(cut.length).ifEmpty { name }
    }

    private fun safe(dest: File, entry: String): File {
        val out = File(dest, entry)
        val root = dest.canonicalPath + File.separator
        if (!(out.canonicalPath + File.separator).startsWith(root) && out.canonicalPath != dest.canonicalPath) throw IOException("拦截了越界路径（zip-slip）：$entry")
        return out
    }

    /** Extracts [f] into [dest]; returns the number of files written. */
    fun extract(f: File, dest: File, password: CharArray? = null, onFile: (String) -> Unit): Int {
        dest.mkdirs()
        val k = kindOf(f.name) ?: throw IOException("不支持的压缩格式")
        var n = 0
        when (k) {
            "7z" -> {
                val b = SevenZFile.builder().setFile(f)
                if (password != null) b.setPassword(password)
                b.get().use { z ->
                    while (true) {
                        val e = z.nextEntry ?: break
                        val out = safe(dest, e.name)
                        if (e.isDirectory) { out.mkdirs(); continue }
                        out.parentFile?.mkdirs(); onFile(e.name)
                        out.outputStream().use { o -> val buf = ByteArray(1 shl 16); while (true) { val r = z.read(buf); if (r < 0) break; o.write(buf, 0, r) } }
                        if (e.hasLastModifiedDate) out.setLastModified(e.lastModifiedDate.time)
                        n++
                    }
                }
            }
            "tar", "tgz", "tbz", "txz" -> {
                val raw: InputStream = BufferedInputStream(f.inputStream(), 1 shl 16)
                val s = when (k) { "tgz" -> GzipCompressorInputStream(raw, true); "tbz" -> BZip2CompressorInputStream(raw, true); "txz" -> XZCompressorInputStream(raw, true); else -> raw }
                TarArchiveInputStream(s).use { t -> n = untar(t, dest, onFile) }
            }
            else -> {
                val raw = BufferedInputStream(f.inputStream(), 1 shl 16)
                val s = when (k) { "gz" -> GzipCompressorInputStream(raw, true); "bz2" -> BZip2CompressorInputStream(raw, true); else -> XZCompressorInputStream(raw, true) }
                val out = FileOps.unique(dest, baseName(f.name))
                onFile(out.name)
                s.use { i -> out.outputStream().use { o -> i.copyTo(o, 1 shl 16) } }
                n = 1
            }
        }
        return n
    }

    private fun untar(t: ArchiveInputStream<*>, dest: File, onFile: (String) -> Unit): Int {
        var n = 0
        while (true) {
            val e = t.nextEntry ?: break
            if (!t.canReadEntryData(e)) continue
            val out = safe(dest, e.name)
            if (e.isDirectory) { out.mkdirs(); continue }
            if (e is org.apache.commons.compress.archivers.tar.TarArchiveEntry && (e.isSymbolicLink || e.isLink)) {
                try { android.system.Os.symlink(e.linkName, out.path) } catch (_: Throwable) {}
                continue
            }
            out.parentFile?.mkdirs(); onFile(e.name)
            out.outputStream().use { o -> t.copyTo(o, 1 shl 16) }
            e.lastModifiedDate?.let { out.setLastModified(it.time) }
            n++
        }
        return n
    }

    /** Lists entries (name, size) for a quick look before extracting. */
    /** True when a 7z needs a password even to read its file list (encrypted headers) or its data. */
    fun needsPassword(t: Throwable): Boolean = generateSequence(t) { it.cause }.any {
        it is org.apache.commons.compress.PasswordRequiredException || (it.message ?: "").contains("password", true) || it is javax.crypto.BadPaddingException
    }

    fun list(f: File, limit: Int = 2000, password: CharArray? = null): List<Pair<String, Long>> {
        val k = kindOf(f.name) ?: return emptyList()
        val out = ArrayList<Pair<String, Long>>()
        when (k) {
            "7z" -> SevenZFile.builder().setFile(f).apply { if (password != null) setPassword(password) }.get().use { z -> for (e in z.entries) { if (out.size >= limit) break; if (!e.isDirectory) out += e.name to e.size } }
            "tar", "tgz", "tbz", "txz" -> {
                val raw: InputStream = BufferedInputStream(f.inputStream(), 1 shl 16)
                val s = when (k) { "tgz" -> GzipCompressorInputStream(raw, true); "tbz" -> BZip2CompressorInputStream(raw, true); "txz" -> XZCompressorInputStream(raw, true); else -> raw }
                TarArchiveInputStream(s).use { t -> while (out.size < limit) { val e = t.nextEntry ?: break; if (!e.isDirectory) out += e.name to e.size } }
            }
            else -> out += baseName(f.name) to -1L
        }
        return out
    }

    /** Creates a .tar.gz of [files] (folders recursively). */
    fun tarGz(files: List<File>, out: File, onFile: (String) -> Unit) {
        org.apache.commons.compress.archivers.tar.TarArchiveOutputStream(
            org.apache.commons.compress.compressors.gzip.GzipCompressorOutputStream(java.io.BufferedOutputStream(out.outputStream(), 1 shl 16))
        ).use { t ->
            t.setLongFileMode(org.apache.commons.compress.archivers.tar.TarArchiveOutputStream.LONGFILE_POSIX)
            t.setBigNumberMode(org.apache.commons.compress.archivers.tar.TarArchiveOutputStream.BIGNUMBER_POSIX)
            fun add(f: File, name: String) {
                if (f.isDirectory) {
                    t.putArchiveEntry(org.apache.commons.compress.archivers.tar.TarArchiveEntry(f, "$name/")); t.closeArchiveEntry()
                    f.listFiles()?.forEach { add(it, "$name/${it.name}") }
                } else {
                    onFile(name)
                    t.putArchiveEntry(org.apache.commons.compress.archivers.tar.TarArchiveEntry(f, name))
                    f.inputStream().use { it.copyTo(t, 1 shl 16) }
                    t.closeArchiveEntry()
                }
            }
            files.forEach { add(it, it.name) }
        }
    }
}
