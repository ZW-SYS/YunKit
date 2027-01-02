package io.github.zwsys.yunkit.fs

import org.json.JSONObject
import java.io.File
import java.io.IOException

/**
 * 回收站（1.5.0）。删除的文件先移进所在存储卷根目录的 `.YunKitTrash/`（同一分区里只是改名，瞬间完成、不占额外空间），
 * 每一项一个子目录：`<id>/` 里放原文件，旁边 `<id>.json` 记下原路径和删除时间。超过保留天数的自动清掉。
 */
object Trash {
    class Item(val id: String, val root: File, val name: String, val origin: String, val time: Long, val isDir: Boolean, val size: Long) {
        val payload get() = File(File(root, id), name)
    }

    var enabled: Boolean
        get() = Prefs.getBool("trash.on", true)
        set(v) = Prefs.putBool("trash.on", v)
    var keepDays: Int
        get() = Prefs.getInt("trash.days", 30)
        set(v) = Prefs.putInt("trash.days", v)

    /** The volume root holding [f] (internal storage, an SD card, a USB drive). */
    fun volumeOf(f: File): File? {
        val p = f.absolutePath
        val internal = android.os.Environment.getExternalStorageDirectory().absolutePath
        if (p == internal || p.startsWith("$internal/")) return File(internal)
        val m = Regex("^(/storage/[^/]+)/").find("$p/") ?: return null
        val v = m.groupValues[1]
        return if (v == "/storage/emulated" || v == "/storage/self") null else File(v)
    }

    private fun dirFor(vol: File) = File(vol, ".YunKitTrash").apply { if (!exists()) { mkdirs(); try { File(this, ".nomedia").createNewFile() } catch (_: Exception) {} } }

    fun canTrash(f: File): Boolean = enabled && volumeOf(f) != null && !f.absolutePath.contains("/.YunKitTrash/")

    /** Moves [f] into the trash of its volume. Falls back to throwing when it cannot be moved (caller then deletes for real). */
    fun put(f: File) {
        val vol = volumeOf(f) ?: throw IOException("这个位置没有回收站")
        val dir = dirFor(vol)
        val id = System.currentTimeMillis().toString() + "-" + (System.nanoTime() % 100000)
        val holder = File(dir, id).apply { mkdirs() }
        val size = FileOps.dirSize(f)
        val isDir = f.isDirectory
        val target = File(holder, f.name)
        if (!f.renameTo(target)) {
            // another filesystem (rare on one volume): copy then delete
            try { if (isDir) f.copyRecursively(target, true) else f.copyTo(target, true); FileOps.delete(f) }
            catch (e: Exception) { holder.deleteRecursively(); throw IOException("无法移入回收站：${e.message}") }
        }
        File(dir, "$id.json").writeText(JSONObject().put("name", f.name).put("origin", f.absolutePath).put("time", System.currentTimeMillis())
            .put("dir", isDir).put("size", size).toString())
    }

    fun volumes(): List<File> {
        val l = mutableListOf(android.os.Environment.getExternalStorageDirectory())
        try { File("/storage").listFiles()?.filter { it.isDirectory && it.name != "emulated" && it.name != "self" && it.canRead() }?.let { l += it } } catch (_: Exception) {}
        return l
    }

    fun list(): List<Item> = volumes().flatMap { vol ->
        val d = File(vol, ".YunKitTrash")
        (d.listFiles { f -> f.name.endsWith(".json") } ?: emptyArray()).mapNotNull { j ->
            try {
                val o = JSONObject(j.readText())
                val id = j.name.removeSuffix(".json")
                if (!File(d, id).exists()) { j.delete(); null }
                else Item(id, d, o.getString("name"), o.getString("origin"), o.getLong("time"), o.optBoolean("dir"), o.optLong("size"))
            } catch (_: Exception) { null }
        }
    }.sortedByDescending { it.time }

    fun restore(it: Item): File {
        var dst = File(it.origin)
        dst.parentFile?.mkdirs()
        if (dst.exists()) dst = FileOps.unique(dst.parentFile!!, dst.name)
        val src = it.payload
        if (!src.renameTo(dst)) { if (src.isDirectory) src.copyRecursively(dst, true) else src.copyTo(dst, true) }
        drop(it)
        return dst
    }

    fun drop(it: Item) {
        File(it.root, it.id).deleteRecursively()
        File(it.root, it.id + ".json").delete()
    }

    fun empty() = list().forEach { drop(it) }

    /** Removes items older than [keepDays]. Cheap; called when the app starts. */
    fun purgeOld() {
        if (keepDays <= 0) return
        val cut = System.currentTimeMillis() - keepDays * 86_400_000L
        try { list().filter { it.time < cut }.forEach { drop(it) } } catch (_: Throwable) {}
    }

    fun totalSize(items: List<Item> = list()) = items.sumOf { it.size }
}
