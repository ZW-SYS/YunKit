package io.github.zwsys.yunkit.fs

import android.content.Context
import io.github.zwsys.yunkit.YunKitApp
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class Kind { Dir, Text, Code, Html, Image, Video, Audio, Pdf, Font, Lib, Apk, Dex, Archive, Keystore, Doc, Slides, Sheet, Ebook, Other }

object FileTypes {
    private val text = setOf("txt", "log", "md", "csv", "ini", "cfg", "conf", "properties", "prop", "gradle", "pro", "rc", "list", "srt", "lrc", "ass", "nfo")
    private val code = setOf("smali", "java", "kt", "kts", "xml", "json", "js", "ts", "css", "c", "cpp", "cc", "h", "hpp", "py", "sh", "bat", "yml", "yaml", "toml", "lua", "go", "rs", "php", "sql", "mf", "sf", "rsa", "dart", "swift", "rb", "pl", "cs", "jsx", "tsx", "vue", "svg")
    private val html = setOf("html", "htm", "xhtml", "mht", "mhtml")
    private val image = setOf("png", "jpg", "jpeg", "webp", "gif", "bmp", "ico", "heic", "heif", "avif")
    private val video = setOf("mp4", "mkv", "avi", "mov", "webm", "flv", "3gp", "wmv", "m4v", "rmvb", "mpg", "mpeg")
    private val audio = setOf("mp3", "aac", "flac", "wav", "ogg", "m4a", "opus", "amr", "wma", "ape", "mid", "midi")
    private val font = setOf("ttf", "otf", "ttc", "woff", "woff2")
    private val lib = setOf("so", "dll", "dylib", "a", "o", "elf", "oat", "vdex", "art")
    private val archive = setOf("zip", "jar", "aar", "apks", "xapk", "apkm", "aab", "7z", "rar", "tar", "gz", "tgz", "bz2", "xz", "zst", "obb")
    private val keystore = setOf("jks", "keystore", "bks", "p12", "pfx", "pk8", "pem", "x509", "cer", "crt", "der")

    /** Only these archive extensions can actually be browsed by the built-in ZIP reader. */
    private val zipReadable = setOf("zip", "jar", "aar", "apks", "xapk", "apkm", "aab", "obb")

    fun ext(name: String) = name.substringAfterLast('.', "").lowercase()

    fun kind(name: String, isDir: Boolean = false): Kind = when {
        isDir -> Kind.Dir
        else -> when (val e = ext(name)) {
            "apk" -> Kind.Apk
            "dex", "odex" -> Kind.Dex
            "pdf" -> Kind.Pdf
            "doc", "docx", "docm", "dot", "dotx", "wps", "rtf", "odt" -> Kind.Doc
            "ppt", "pptx", "pptm", "pps", "ppsx", "dps", "odp" -> Kind.Slides
            "xls", "xlsx", "xlsm", "et", "ods" -> Kind.Sheet
            "epub", "umd", "mobi", "azw", "azw3", "fb2" -> Kind.Ebook
            in archive -> Kind.Archive
            in image -> Kind.Image
            in video -> Kind.Video
            in audio -> Kind.Audio
            in html -> Kind.Html
            in code -> Kind.Code
            in text -> Kind.Text
            in font -> Kind.Font
            in lib -> Kind.Lib
            in keystore -> Kind.Keystore
            else -> if (e.isEmpty() && name.startsWith(".")) Kind.Text else Kind.Other
        }
    }

    fun isZipLike(name: String) = kind(name) == Kind.Apk || ext(name) in zipReadable

    /** Archive the built-in ZIP reader can browse (7z / rar / tar.gz are recognised for the icon only). */
    fun isBrowsableArchive(name: String) = ext(name) in zipReadable

    /** Plain-text-ish kinds the text editor / content search handle directly. */
    fun isTextual(k: Kind) = k == Kind.Text || k == Kind.Code || k == Kind.Html
}

/** Byte progress of a copy: the current file and the whole job (OpenManager 3.8.43 shows both bars). */
class CopyMeter(val totalBytes: Long, val totalFiles: Int, private val report: (CopyMeter) -> Unit) {
    var fileName = ""; var fileSize = 0L; var fileDone = 0L; var done = 0L; var files = 0
    private var last = 0L
    fun startFile(n: String, size: Long) { fileName = n; fileSize = size; fileDone = 0; files++; push(true) }
    fun add(n: Long) { fileDone += n; done += n; push(false) }
    private fun push(force: Boolean) { val t = System.currentTimeMillis(); if (force || t - last > 120) { last = t; report(this) } }
    val fileFrac get() = if (fileSize <= 0) 1f else (fileDone.toFloat() / fileSize).coerceIn(0f, 1f)
    val totalFrac get() = if (totalBytes <= 0) 0f else (done.toFloat() / totalBytes).coerceIn(0f, 1f)
}

object FileOps {
    /** Set while a copy/move runs so copyInto reports bytes. */
    @Volatile var meter: CopyMeter? = null

    /** Files and bytes under [fs] (no symlink following). */
    fun count(fs: List<File>): Pair<Int, Long> {
        var n = 0; var b = 0L
        fun walk(f: File) { if (java.nio.file.Files.isSymbolicLink(f.toPath())) { n++; return }; if (f.isDirectory) f.listFiles()?.forEach { walk(it) } else { n++; b += f.length() } }
        fs.forEach { walk(it) }
        return n to b
    }

    fun size(b: Long): String = when {
        b < 1024 -> "$b B"
        b < 1024 * 1024 -> String.format(Locale.US, "%.1f KB", b / 1024.0)
        b < 1024L * 1024 * 1024 -> String.format(Locale.US, "%.1f MB", b / 1048576.0)
        else -> String.format(Locale.US, "%.2f GB", b / 1073741824.0)
    }

    private val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA)
    fun date(ms: Long): String = if (ms <= 0) "" else fmt.format(Date(ms))

    fun validName(n: String): String {
        val t = n.trim()
        if (t.isEmpty() || t == "." || t == ".." || t.contains('/') || t.contains('\u0000')) throw IOException("名称无效")
        return t
    }

    /** "a.txt" → "a (1).txt" until it does not exist. */
    fun unique(dir: File, name: String): File {
        var f = File(dir, name)
        if (!f.exists()) return f
        val base = name.substringBeforeLast('.', name)
        val ext = if (name.contains('.') && !name.startsWith('.')) "." + name.substringAfterLast('.') else ""
        var i = 1
        while (f.exists()) { f = File(dir, "$base ($i)$ext"); i++ }
        return f
    }

    fun copy(src: File, dstDir: File, onFile: (String) -> Unit = {}): File {
        if (src.isDirectory && (dstDir.canonicalPath == src.canonicalPath || dstDir.canonicalPath.startsWith(src.canonicalPath + "/")))
            throw IOException("不能把文件夹复制到它自身里面")
        val target = unique(dstDir, src.name)
        copyInto(src, target, onFile)
        return target
    }

    private fun isLink(f: File) = try { java.nio.file.Files.isSymbolicLink(f.toPath()) } catch (_: Throwable) { false }

    private fun copyInto(src: File, target: File, onFile: (String) -> Unit) {
        if (Thread.currentThread().isInterrupted) throw InterruptedException()
        // Symlinks are recreated as links (a link to a parent folder used to recurse forever).
        if (isLink(src)) {
            onFile(src.name)
            try { android.system.Os.symlink(android.system.Os.readlink(src.path), target.path); return } catch (_: Throwable) {}
            if (src.isDirectory) return // cannot recreate the link here (FUSE/sdcard): skip rather than loop
        }
        if (src.isDirectory) {
            if (!target.mkdirs() && !target.isDirectory) throw IOException("无法创建 ${target.path}")
            src.listFiles()?.forEach { copyInto(it, File(target, it.name), onFile) }
        } else {
            onFile(src.name)
            val m = meter
            if (m == null) src.inputStream().use { i -> target.outputStream().use { o -> i.copyTo(o, 1 shl 16) } }
            else {
                m.startFile(src.name, src.length())
                src.inputStream().use { i -> target.outputStream().use { o ->
                    val buf = ByteArray(1 shl 16)
                    while (true) { if (Thread.currentThread().isInterrupted) throw InterruptedException(); val n = i.read(buf); if (n < 0) break; o.write(buf, 0, n); m.add(n.toLong()) }
                } }
            }
            target.setLastModified(src.lastModified())
        }
    }

    fun move(src: File, dstDir: File, onFile: (String) -> Unit = {}): File {
        if (src.parentFile?.canonicalPath == dstDir.canonicalPath) return src
        if (src.isDirectory && (dstDir.canonicalPath == src.canonicalPath || dstDir.canonicalPath.startsWith(src.canonicalPath + "/"))) throw IOException("不能把文件夹移动到它自身里面")
        val target = unique(dstDir, src.name)
        onFile(src.name)
        if (src.renameTo(target)) return target
        copyInto(src, target, onFile)
        delete(src)
        return target
    }

    fun delete(f: File) {
        if (f.isDirectory && !java.nio.file.Files.isSymbolicLink(f.toPath())) f.listFiles()?.forEach { delete(it) }
        if (!f.delete() && f.exists()) throw IOException("无法删除 ${f.path}")
    }

    fun rename(f: File, newName: String): File {
        val t = File(f.parentFile, validName(newName))
        if (t.name == f.name) return f
        // /sdcard is case-insensitive: "a.txt" → "A.txt" must not be refused as "already exists".
        if (t.name.equals(f.name, ignoreCase = true)) {
            val tmp = File(f.parentFile, ".yk-rename-" + System.nanoTime())
            if (!f.renameTo(tmp)) throw IOException("重命名失败")
            if (!tmp.renameTo(t)) { tmp.renameTo(f); throw IOException("重命名失败") }
            return t
        }
        if (t.exists()) throw IOException("已存在同名文件：${t.name}")
        if (!f.renameTo(t)) throw IOException("重命名失败")
        return t
    }

    fun dirSize(f: File): Long = if (f.isDirectory && !isLink(f)) f.listFiles()?.sumOf { dirSize(it) } ?: 0 else if (isLink(f)) 0 else f.length()

    fun hash(f: File, algo: String): String {
        val md = MessageDigest.getInstance(algo)
        f.inputStream().use { i -> val b = ByteArray(1 shl 16); while (true) { val r = i.read(b); if (r < 0) break; md.update(b, 0, r) } }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    fun cacheDir(sub: String): File = File(YunKitApp.app.cacheDir, sub).apply { mkdirs() }
}

/** Plain SharedPreferences: bookmarks, last paths, view options. Nothing sensitive here. */
object Prefs {
    private val sp by lazy { YunKitApp.app.getSharedPreferences("yunkit", Context.MODE_PRIVATE) }

    var bookmarks: List<String>
        get() = sp.getString("bookmarks", "")!!.split('\n').filter { it.isNotBlank() }
        set(v) { sp.edit().putString("bookmarks", v.distinct().joinToString("\n")).apply() }

    /** Extra folders the user added to the drawer's 本地 section (添加存储). */
    var extraStorages: List<String>
        get() = sp.getString("extraStorages", "")!!.split('\n').filter { it.isNotBlank() }
        set(v) { sp.edit().putString("extraStorages", v.distinct().joinToString("\n")).apply() }
    fun toggleBookmark(path: String): Boolean {
        val b = bookmarks
        return if (path in b) { bookmarks = b - path; false } else { bookmarks = b + path; true }
    }

    var showHidden: Boolean
        get() = sp.getBoolean("hidden", false)
        set(v) { sp.edit().putBoolean("hidden", v).apply() }

    var sort: Int
        get() = sp.getInt("sort", 0)
        set(v) { sp.edit().putInt("sort", v).apply() }

    var wrap: Boolean
        get() = sp.getBoolean("wrap", false)
        set(v) { sp.edit().putBoolean("wrap", v).apply() }

    /** Layout: true = both panes side by side (default, as before), false = single pane with the other peeking. */
    var themeMode: Int
        get() = sp.getInt("themeMode", 0)
        set(v) { sp.edit().putInt("themeMode", v).apply() }
    var accent: Int
        get() = sp.getInt("accent", 0)
        set(v) { sp.edit().putInt("accent", v).apply() }
    /** Drawer tools the user hid with a long press (OpenManager 3.8.42). */
    var hiddenTools: Set<String>
        get() = sp.getStringSet("hiddenTools", emptySet())!!
        set(v) { sp.edit().putStringSet("hiddenTools", v).apply() }
    /** Collapsed drawer sections. */
    var collapsed: Set<String>
        get() = sp.getStringSet("collapsed", emptySet())!!
        set(v) { sp.edit().putStringSet("collapsed", v).apply() }
    var lastUpdateCheck: Long
        get() = sp.getLong("lastUpdateCheck", 0)
        set(v) { sp.edit().putLong("lastUpdateCheck", v).apply() }
    var autoUpdateCheck: Boolean
        get() = sp.getBoolean("autoUpdateCheck", true)
        set(v) { sp.edit().putBoolean("autoUpdateCheck", v).apply() }
    var skipVersion: String
        get() = sp.getString("skipVersion", "")!!
        set(v) { sp.edit().putString("skipVersion", v).apply() }
    /** Per-folder sort overrides: "path\tsort\tscope" lines; scope 1 = this folder, 2 = with subfolders. */
    var folderSorts: List<String>
        get() = sp.getString("folderSorts", "")!!.split('\n').filter { it.isNotBlank() }
        set(v) { sp.edit().putString("folderSorts", v.joinToString("\n")).apply() }
    /** Image / video thumbnails in file lists (default on). */
    var thumbs: Boolean
        get() = sp.getBoolean("thumbs", true)
        set(v) { sp.edit().putBoolean("thumbs", v).apply() }
    var split: Boolean
        get() = sp.getBoolean("split2", true)
        set(v) { sp.edit().putBoolean("split2", v).apply() }

    var monoIcons: Boolean
        get() = sp.getBoolean("monoIcons", false)
        set(v) { sp.edit().putBoolean("monoIcons", v).apply() }

    /** Sort for [dir]: its own setting, else the nearest parent set "with subfolders", else the global one. */
    fun sortFor(dir: String?): Int {
        if (dir == null) return sort
        val rows = folderSorts.mapNotNull { r -> r.split('\t').takeIf { it.size == 3 }?.let { Triple(it[0], it[1].toIntOrNull() ?: 0, it[2].toIntOrNull() ?: 1) } }
        rows.firstOrNull { it.first == dir }?.let { return it.second }
        rows.filter { it.third == 2 && (dir.startsWith(it.first.trimEnd('/') + "/")) }.maxByOrNull { it.first.length }?.let { return it.second }
        if (smartSort) {
            // 1.4.0 default (user's wish): the storage root itself by name, everything inside its folders by time (newest first)
            val root = android.os.Environment.getExternalStorageDirectory().path.trimEnd('/')
            return if (dir.trimEnd('/').startsWith("$root/")) 1 else 0
        }
        return sort
    }
    /** 智能排序: storage root by name, sub-folders by modified time. On by default; choosing 「所有文件夹」 turns it off. */
    var smartSort: Boolean
        get() = sp.getBoolean("smartSort", true)
        set(v) { sp.edit().putBoolean("smartSort", v).apply() }
    /** scope 0 = all folders (global), 1 = this folder, 2 = this folder and its subfolders. */
    fun setSort(dir: String?, s: Int, scope: Int) {
        val rest = folderSorts.filterNot { it.substringBefore('\t') == dir }
        if (scope == 0 || dir == null) {
            sort = s
            smartSort = false
            // "all" overrides folder settings, like OpenManager
            folderSorts = emptyList()
        } else folderSorts = rest + "$dir\t$s\t$scope"
    }
    var home: String?
        get() = sp.getString("home", null)
        set(v) { sp.edit().putString("home", v).apply() }

    fun getBool(k: String, def: Boolean) = sp.getBoolean(k, def)
    fun putBool(k: String, v: Boolean) = sp.edit().putBoolean(k, v).apply()
    fun getInt(k: String, def: Int) = sp.getInt(k, def)
    fun putInt(k: String, v: Int) = sp.edit().putInt(k, v).apply()
    fun getFloat(k: String, def: Float) = sp.getFloat(k, def)
    fun putFloat(k: String, v: Float) = sp.edit().putFloat(k, v).apply()
    fun getString(k: String): String? = sp.getString(k, null)
    fun putString(k: String, v: String?) = sp.edit().putString(k, v).apply()

    var editorFont: Float
        get() = sp.getFloat("editorFont", 13f)
        set(v) { sp.edit().putFloat("editorFont", v).apply() }

    fun lastPath(pane: Int): String? = sp.getString("path$pane", null)
    fun setLastPath(pane: Int, p: String) = sp.edit().putString("path$pane", p).apply()
}

/**
 * Directories like /storage/emulated are not listable by apps, yet they sit on the way to internal
 * storage. When listing fails for an ancestor of a known root, show the next path segment instead.
 */
object PathFallback {
    private fun roots(): List<File> = listOfNotNull(android.os.Environment.getExternalStorageDirectory())

    fun list(dir: File): Array<File>? {
        dir.listFiles()?.let { return it }
        val base = dir.path.trimEnd('/').ifEmpty { "" } + "/"
        val kids = roots().mapNotNull { r ->
            val rp = r.path.trimEnd('/') + "/"
            if (rp.length > base.length && rp.startsWith(base)) File(base + rp.substring(base.length).substringBefore('/')) else null
        }.distinctBy { it.path }
        return if (kids.isEmpty()) null else kids.toTypedArray()
    }

    /** "~" = internal storage; relative paths resolve against [cwd]. */
    fun resolve(raw: String, cwd: File): File? {
        var p = raw.trim().ifEmpty { return null }
        val home = android.os.Environment.getExternalStorageDirectory().path
        if (p == "~" || p.startsWith("~/")) p = home + p.removePrefix("~")
        if (!p.startsWith("/")) p = cwd.path.trimEnd('/') + "/" + p
        return File(p)
    }
}
