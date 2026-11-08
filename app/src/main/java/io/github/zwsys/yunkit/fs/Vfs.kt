package io.github.zwsys.yunkit.fs

import java.io.File
import java.io.IOException

/** One row in a pane: either a real file or an entry inside an archive. */
data class Node(
    val name: String,
    val isDir: Boolean,
    val size: Long,
    val mtime: Long,
    /** Local file (for local nodes) — null for archive entries. */
    val file: File?,
    /** Full entry path inside the archive, "a/b/" for dirs — null for local nodes. */
    val entry: String?,
    val childCount: Int = -1,
) {
    val kind get() = FileTypes.kind(name, isDir)
}

/** Where a pane currently is. */
sealed class Loc {
    abstract val title: String
    abstract val display: String

    data class Local(val dir: File) : Loc() {
        override val title get() = if (dir.path == "/") "/" else dir.name
        override val display get() = dir.path
    }

    /** Inside [archive], under [prefix] ("" for root, otherwise "a/b/"). */
    data class InZip(val archive: File, val prefix: String, val back: Loc) : Loc() {
        override val title get() = if (prefix.isEmpty()) archive.name else prefix.trimEnd('/').substringAfterLast('/')
        override val display get() = archive.path + "!/" + prefix
    }

    fun parent(): Loc? = when (this) {
        is Local -> dir.parentFile?.let { Local(it) }
        is InZip -> if (prefix.isEmpty()) back else {
            val p = prefix.trimEnd('/')
            InZip(archive, if (p.contains('/')) p.substringBeforeLast('/') + "/" else "", back)
        }
    }
}

object Vfs {
    fun list(loc: Loc, showHidden: Boolean): List<Node> = when (loc) {
        is Loc.Local -> {
            val arr = PathFallback.list(loc.dir) ?: throw IOException("无法读取此文件夹（可能需要授予「所有文件访问权限」）")
            arr.filter { showHidden || !it.name.startsWith(".") }.map {
                val d = it.isDirectory
                Node(it.name, d, if (d) 0 else it.length(), it.lastModified(), it, null, if (d) (it.list()?.size ?: -1) else -1)
            }
        }
        is Loc.InZip -> listZip(ZipIndex.read(loc.archive), loc.prefix)
    }

    /** Synthesises directory rows from flat entry names (many zips have no explicit dir entries). */
    fun listZip(idx: ZipIndex, prefix: String): List<Node> {
        val dirs = LinkedHashMap<String, Int>()
        val files = ArrayList<Node>()
        for (e in idx.entries) {
            if (!e.name.startsWith(prefix) || e.name == prefix) continue
            val rest = e.name.substring(prefix.length)
            val slash = rest.indexOf('/')
            if (slash >= 0) {
                val d = rest.substring(0, slash)
                if (d.isNotEmpty()) dirs[d] = (dirs[d] ?: 0) + if (slash == rest.length - 1) 0 else 1
            } else files += Node(rest, false, e.usize, e.mtime, null, e.name)
        }
        return dirs.map { (d, n) -> Node(d, true, 0, 0, null, "$prefix$d/", n) } + files
    }

    fun sort(list: List<Node>, mode: Int): List<Node> {
        val c: Comparator<Node> = when (mode) {
            1 -> compareByDescending<Node> { it.mtime }
            2 -> compareByDescending<Node> { it.size }
            3 -> compareBy<Node> { FileTypes.ext(it.name) }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
            else -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }
        }
        return list.sortedWith(compareByDescending<Node> { it.isDir }.then(c))
    }

    /** Entry names (recursive) a node in an archive stands for. */
    fun zipNames(idx: ZipIndex, n: Node): List<String> =
        if (n.isDir) idx.entries.map { it.name }.filter { it.startsWith(n.entry!!) } else listOf(n.entry!!)

    /** Extract nodes of [loc] into local [dst] keeping the sub-structure relative to the current prefix. */
    fun extract(loc: Loc.InZip, nodes: List<Node>, dst: File, onFile: (String) -> Unit) {
        val idx = ZipIndex.read(loc.archive)
        for (n in nodes) for (name in zipNames(idx, n)) {
            val rel = name.removePrefix(loc.prefix)
            val out = File(dst, rel)
            // Zip-slip guard
            if (!out.canonicalPath.startsWith(dst.canonicalPath + File.separator) && out.canonicalPath != dst.canonicalPath)
                throw IOException("拒绝解压到目标目录之外：$name")
            if (name.endsWith("/")) { out.mkdirs(); continue }
            if (Thread.currentThread().isInterrupted) throw InterruptedException()
            onFile(rel)
            idx.extract(idx.byName[name]!!, out)
        }
    }

    /** Add local files/folders into the archive under [loc].prefix. Same-named entries are replaced. */
    fun addToZip(loc: Loc.InZip, files: List<File>, onFile: (String) -> Unit) {
        val adds = ArrayList<ZipAdd>()
        fun walk(f: File, rel: String) {
            if (f.isDirectory) {
                adds += ZipAdd("$rel/", null)
                f.listFiles()?.forEach { walk(it, "$rel/${it.name}") }
            } else adds += ZipAdd(rel, f)
        }
        files.forEach { walk(it, loc.prefix + it.name) }
        ZipWriter.rewrite(loc.archive, loc.archive.tmpTarget(), adds = adds, onEntry = onFile)
        loc.archive.tmpTarget().commitTo(loc.archive)
    }

    fun deleteInZip(loc: Loc.InZip, nodes: List<Node>) {
        val idx = ZipIndex.read(loc.archive)
        val names = nodes.flatMap { zipNames(idx, it) }.toSet()
        ZipWriter.rewrite(loc.archive, loc.archive.tmpTarget(), remove = { it in names })
        loc.archive.tmpTarget().commitTo(loc.archive)
    }

    fun renameInZip(loc: Loc.InZip, n: Node, newName: String) {
        val nn = FileOps.validName(newName)
        val from = n.entry!!
        val to = loc.prefix + nn + if (n.isDir) "/" else ""
        val idx = ZipIndex.read(loc.archive)
        if (idx.entries.any { it.name == to || it.name.startsWith(to.trimEnd('/') + "/") }) throw IOException("已存在同名条目")
        ZipWriter.rewrite(loc.archive, loc.archive.tmpTarget(), rename = {
            if (n.isDir && it.startsWith(from)) to + it.removePrefix(from) else if (it == from) to else it
        })
        loc.archive.tmpTarget().commitTo(loc.archive)
    }

    fun mkdirInZip(loc: Loc.InZip, name: String) {
        ZipWriter.rewrite(loc.archive, loc.archive.tmpTarget(), adds = listOf(ZipAdd(loc.prefix + FileOps.validName(name) + "/", null)))
        loc.archive.tmpTarget().commitTo(loc.archive)
    }

    fun newFileInZip(loc: Loc.InZip, name: String) {
        ZipWriter.rewrite(loc.archive, loc.archive.tmpTarget(), adds = listOf(ZipAdd(loc.prefix + FileOps.validName(name), null)))
        loc.archive.tmpTarget().commitTo(loc.archive)
    }

    /** Extract a single entry to a cache file so viewers/editors can work on a real file. */
    fun materialize(loc: Loc.InZip, n: Node): File {
        val idx = ZipIndex.read(loc.archive)
        val dir = File(FileOps.cacheDir("zipview"), (loc.archive.path + "!" + n.entry).hashCode().toUInt().toString(16))
        val out = File(dir, n.name)
        idx.extract(idx.byName[n.entry!!]!!, out)
        return out
    }

    /** Put an edited cache file back into the archive at [entry]. */
    fun putBack(archive: File, entry: String, file: File) {
        val keepStored = ZipIndex.read(archive).byName[entry]?.method == 0
        ZipWriter.rewrite(archive, archive.tmpTarget(), adds = listOf(ZipAdd(entry, file, store = keepStored)))
        archive.tmpTarget().commitTo(archive)
    }

    private fun File.tmpTarget() = File(parentFile, ".$name.yk-new")
    private fun File.commitTo(dst: File) {
        val bak = File(dst.parentFile, ".${dst.name}.yk-bak")
        if (!dst.renameTo(bak)) { copyTo(dst, true); delete(); return }
        if (!renameTo(dst)) { bak.renameTo(dst); throw IOException("写回压缩包失败") }
        bak.delete()
    }
}
