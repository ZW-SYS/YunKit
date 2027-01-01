package io.github.zwsys.yunkit.screens

import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.zwsys.yunkit.fs.FileOps
import io.github.zwsys.yunkit.ui.C
import io.github.zwsys.yunkit.ui.CardGroup
import io.github.zwsys.yunkit.ui.Centered
import io.github.zwsys.yunkit.ui.CheckRow
import io.github.zwsys.yunkit.ui.Chip
import io.github.zwsys.yunkit.ui.Field
import io.github.zwsys.yunkit.ui.IconBtn
import io.github.zwsys.yunkit.ui.Ic
import io.github.zwsys.yunkit.ui.Line
import io.github.zwsys.yunkit.ui.Loading
import io.github.zwsys.yunkit.ui.Nav
import io.github.zwsys.yunkit.ui.Page
import io.github.zwsys.yunkit.ui.PrimaryButton
import io.github.zwsys.yunkit.ui.Screen
import io.github.zwsys.yunkit.ui.Ui
import io.github.zwsys.yunkit.ui.io
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest
import kotlinx.coroutines.launch

// ================================================================================================
// 十六进制编辑器：覆盖模式，按行（16 字节）编辑，跳转、搜索（hex / 文本）、数据检查器
// ================================================================================================

class HexScreen(private val f: File, private val name: String = f.name, private val putBack: (suspend (File) -> Unit)? = null) : Screen() {
    private val size = f.length()
    private val rows = ((size + 15) / 16).toInt()
    private val edits = mutableStateMapOf<Long, Byte>()
    private var sel by mutableLongStateOf(-1L)
    private val cache = HashMap<Int, ByteArray>()
    private val list = androidx.compose.foundation.lazy.LazyListState()
    private var raf: RandomAccessFile? = null

    private fun block(i: Int): ByteArray = cache.getOrPut(i / 256) {
        val r = raf ?: RandomAccessFile(f, "r").also { raf = it }
        val start = (i / 256).toLong() * 256 * 16
        val len = minOf(256L * 16, size - start).toInt().coerceAtLeast(0)
        ByteArray(len).also { r.seek(start); r.readFully(it) }
    }.also { if (cache.size > 64) cache.keys.firstOrNull { k -> k != i / 256 }?.let { k -> cache.remove(k) } }

    private fun byteAt(off: Long): Int = edits[off]?.toInt()?.and(0xff) ?: run {
        val b = block((off / 16).toInt()); val idx = (off - (off / 16 / 256) * 256 * 16).toInt()
        if (idx in b.indices) b[idx].toInt() and 0xff else 0
    }

    override fun onClose() { try { raf?.close() } catch (_: Exception) {} }

    override fun onBack(): Boolean {
        if (edits.isEmpty()) return false
        Ui.confirm("放弃 ${edits.size} 处修改？", "还没有保存。", "放弃", danger = true) { edits.clear(); Nav.pop() }
        return true
    }

    @Composable
    override fun Content() {
        Page(name, "${FileOps.size(size)} · 已改 ${edits.size} 字节", onBack = { if (!onBack()) Nav.pop() }, actions = {
            IconBtn(Ic.Search, "搜索", { search() })
            IconBtn(Ic.Up, "跳转", { jump() })
            IconBtn(Ic.Save, "保存", { save() }, tint = if (edits.isEmpty()) C.Text3 else C.Blue)
        }) { _ ->
            if (size == 0L) { Centered("空文件"); return@Page }
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list) {
                items(rows) { r ->
                    val off = r.toLong() * 16
                    val n = minOf(16L, size - off).toInt()
                    val bytes = IntArray(n) { byteAt(off + it) }
                    Row(Modifier.fillMaxWidth().clickable { editRow(off, n) }.padding(horizontal = 8.dp, vertical = 2.dp)) {
                        Text("%08X".format(off), fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = C.Text3)
                        Spacer(Modifier.width(6.dp))
                        Text(buildString { for (i in 0 until 16) { if (i < n) append("%02X".format(bytes[i])) else append("  "); append(if (i == 7) "  " else " ") } },
                            fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = if ((0 until n).any { (off + it) in edits }) C.Blue else C.Text)
                        Text(buildString { for (i in 0 until n) { val c = bytes[i]; append(if (c in 0x20..0x7e) c.toChar() else '.') } },
                            fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = C.Text2)
                    }
                }
            }
            if (sel >= 0) Inspector()
        }
    }

    @Composable
    private fun Inspector() {
        val o = sel
        fun le(n: Int): Long { var v = 0L; for (i in n - 1 downTo 0) v = (v shl 8) or (if (o + i < size) byteAt(o + i).toLong() else 0L); return v }
        Column(Modifier.fillMaxWidth().background(C.Fill).padding(horizontal = 12.dp, vertical = 6.dp)) {
            Text("偏移 0x%X（%d）".format(o, o), fontSize = 12.sp, color = C.Text2)
            Text("int8 ${le(1).toByte()} · uint8 ${le(1)} · int16 ${le(2).toShort()} · int32 ${le(4).toInt()}", fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = C.Text)
            Text("int64 ${le(8)} · float ${java.lang.Float.intBitsToFloat(le(4).toInt())} · 二进制 ${le(1).toString(2).padStart(8, '0')}（小端）", fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = C.Text)
        }
    }

    private fun editRow(off: Long, n: Int) {
        sel = off
        val cur = (0 until n).joinToString(" ") { "%02X".format(byteAt(off + it)) }
        Ui.input("编辑 0x%08X（%d 字节，覆盖模式）".format(off, n), cur, "十六进制，空格分隔") { v ->
            val parts = v.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
            if (parts.size > n || parts.any { !Regex("[0-9a-fA-F]{1,2}").matches(it) }) { Ui.toast("格式不对：最多 $n 个两位十六进制数"); return@input }
            parts.forEachIndexed { i, h ->
                val b = h.toInt(16).toByte()
                val orig = block(((off + i) / 16).toInt()).let { bl -> val idx = (off + i - ((off + i) / 16 / 256) * 256 * 16).toInt(); bl[idx] }
                if (b == orig) edits.remove(off + i) else edits[off + i] = b
            }
        }
    }

    private fun jump() = Ui.input("跳转到偏移", "0x0", "十六进制（0x 开头）或十进制") { v ->
        val t = v.trim()
        val off = (if (t.startsWith("0x", true)) t.drop(2).toLongOrNull(16) else t.toLongOrNull()) ?: run { Ui.toast("无效偏移"); return@input }
        if (off !in 0 until size) { Ui.toast("超出文件范围"); return@input }
        sel = off; Ui.scope.launch { try { list.scrollToItem((off / 16).toInt()) } catch (_: Throwable) {} }
    }

    private fun search() = Ui.input("搜索", "", "十六进制如 7F 45 4C 46，或直接输入文本") { q ->
        val hex = q.trim().split(Regex("\\s+")).takeIf { p -> p.isNotEmpty() && p.all { Regex("[0-9a-fA-F]{2}").matches(it) } }
        val pat = hex?.map { it.toInt(16).toByte() }?.toByteArray() ?: q.toByteArray(Charsets.UTF_8)
        if (pat.isEmpty()) return@input
        Ui.task("正在搜索…") {
            val from = (sel + 1).coerceAtLeast(0)
            val hit = io { find(pat, from) ?: if (from > 0) find(pat, 0) else null }
            if (hit == null) Ui.toast("没有找到") else { sel = hit; list.scrollToItem((hit / 16).toInt()) }
        }
    }

    private fun find(pat: ByteArray, from: Long): Long? {
        RandomAccessFile(f, "r").use { r ->
            val buf = ByteArray(1 shl 20); var base = from
            while (base < size) {
                r.seek(base); val n = r.read(buf); if (n <= 0) break
                outer@ for (i in 0..n - pat.size) { for (j in pat.indices) if (buf[i + j] != pat[j]) continue@outer; return base + i }
                if (n < pat.size) break
                base += n - pat.size + 1
            }
        }
        return null
    }

    private fun save() {
        if (edits.isEmpty()) { Ui.toast("没有修改"); return }
        Ui.confirm("保存 ${edits.size} 处修改", "直接覆盖写入 ${f.name}（同目录会留一份 .bak 备份）。", "保存") {
            Ui.task("正在保存…") {
                io {
                    val bak = File(f.parentFile, f.name + ".bak")
                    if (!bak.exists() && f.parentFile?.canWrite() == true) f.copyTo(bak)
                    raf?.close(); raf = null
                    RandomAccessFile(f, "rw").use { w -> for ((o, b) in edits) { w.seek(o); w.write(b.toInt()) } }
                    putBack?.invoke(f)
                }
                cache.clear(); edits.clear(); Ui.toast("已保存")
            }
        }
    }
}


// ================================================================================================
// SQLite 数据库：表 / 视图列表，分页浏览，点格子改值，删行，执行任意 SQL
// ================================================================================================

object Sqlite {
    fun isSqlite(f: File): Boolean = try { f.inputStream().use { val b = ByteArray(16); it.read(b) == 16 && String(b, Charsets.ISO_8859_1).startsWith("SQLite format 3") } } catch (_: Exception) { false }
    val EXTS = setOf("db", "sqlite", "sqlite3", "db3")
}

class SqliteScreen(private val f: File, private val name: String = f.name, private val putBack: (suspend (File) -> Unit)? = null) : Screen() {
    private var db: SQLiteDatabase? = null
    private var tables by mutableStateOf<List<Pair<String, String>>?>(null)
    private var err by mutableStateOf<String?>(null)
    private var readOnly = false

    private fun open(): SQLiteDatabase = db ?: try {
        SQLiteDatabase.openDatabase(f.path, null, SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.NO_LOCALIZED_COLLATORS)
    } catch (e: Exception) {
        readOnly = true
        SQLiteDatabase.openDatabase(f.path, null, SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS)
    }.also { db = it }

    override fun onClose() { try { db?.close() } catch (_: Exception) {}; db = null }

    @Composable
    override fun Content() {
        LaunchedEffect(Unit) { if (tables == null) load() }
        Page(name, "SQLite" + if (readOnly) " · 只读" else "", large = true, actions = {
            IconBtn(Ic.Code, "执行 SQL", { sql() })
        }) { mod ->
            val t = tables
            when {
                err != null -> Centered("无法打开数据库", err)
                t == null -> Loading()
                t.isEmpty() -> Centered("没有表")
                else -> LazyColumn(Modifier.fillMaxSize().then(mod)) {
                    items(t) { (n, type) ->
                        Column(Modifier.fillMaxWidth().clickable { Nav.push(TableScreen(n)) }.padding(horizontal = 18.dp, vertical = 12.dp)) {
                            Text(n, fontSize = 15.sp, color = C.Text)
                            Text(type, fontSize = 11.sp, color = C.Text3)
                        }
                    }
                }
            }
        }
    }

    private suspend fun load() {
        try {
            tables = io {
                val d = open()
                d.rawQuery("SELECT name, type FROM sqlite_master WHERE type IN ('table','view') ORDER BY type, name", null).use { c ->
                    buildList {
                        while (c.moveToNext()) {
                            val n = c.getString(0)
                            val cnt = try { d.rawQuery("SELECT count(*) FROM \"${n.replace("\"", "\"\"")}\"", null).use { x -> x.moveToFirst(); x.getLong(0) } } catch (_: Exception) { -1L }
                            add(n to (if (c.getString(1) == "view") "视图" else "表") + (if (cnt >= 0) " · $cnt 行" else ""))
                        }
                    }
                }
            }
        } catch (e: Throwable) { err = Ui.errText(e) }
    }

    private fun sql() = Ui.input("执行 SQL", "SELECT * FROM sqlite_master", "SELECT 显示结果；其他语句直接执行") { q ->
        if (q.isBlank()) return@input
        Ui.task("正在执行…") {
            val isQuery = q.trimStart().let { it.startsWith("select", true) || it.startsWith("pragma", true) || it.startsWith("with", true) || it.startsWith("explain", true) }
            if (isQuery) {
                val res = io { open().rawQuery(q, null).use { grid(it, 500) } }
                Nav.push(ResultScreen(q, res.first, res.second))
            } else {
                if (readOnly) throw java.io.IOException("数据库以只读方式打开（没有写权限）")
                io { open().execSQL(q); putBack?.invoke(f) }
                Ui.toast("已执行"); tables = null; load()
            }
        }
    }

    private fun grid(c: Cursor, limit: Int): Pair<List<String>, List<List<String?>>> {
        val cols = c.columnNames.toList()
        val rows = ArrayList<List<String?>>()
        while (c.moveToNext() && rows.size < limit) rows += cols.indices.map { i -> cell(c, i) }
        return cols to rows
    }

    private fun cell(c: Cursor, i: Int): String? = when (c.getType(i)) {
        Cursor.FIELD_TYPE_NULL -> null
        Cursor.FIELD_TYPE_BLOB -> c.getBlob(i).let { b -> "BLOB(${b.size}) " + b.take(16).joinToString("") { "%02x".format(it) } }
        else -> c.getString(i)
    }

    @Composable
    private fun Grid(cols: List<String>, rows: List<List<String?>>, onCell: ((Int, Int) -> Unit)?, onRowLong: ((Int) -> Unit)?, mod: Modifier) {
        val hs = rememberScrollState()
        val w = 140.dp
        Column(Modifier.fillMaxSize().then(mod)) {
            Row(Modifier.horizontalScroll(hs).background(C.Fill)) {
                cols.forEach { Text(it, fontSize = 12.sp, color = C.Blue, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(w).padding(6.dp)) }
            }
            LazyColumn(Modifier.fillMaxSize()) {
                itemsIndexed(rows) { r, row ->
                    Row(Modifier.horizontalScroll(hs).background(if (r % 2 == 1) C.Fill.copy(alpha = 0.4f) else Color.Transparent)) {
                        row.forEachIndexed { ci, v ->
                            Text(v ?: "NULL", fontSize = 12.sp, color = if (v == null) C.Text3 else C.Text, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.width(w).clickable(enabled = onCell != null) { onCell?.invoke(r, ci) }.padding(6.dp))
                        }
                        if (onRowLong != null) Text("删除", fontSize = 12.sp, color = C.Red, modifier = Modifier.clickable { onRowLong(r) }.padding(6.dp))
                    }
                }
            }
        }
    }

    inner class ResultScreen(private val q: String, private val cols: List<String>, private val rows: List<List<String?>>) : Screen() {
        @Composable override fun Content() {
            Page("查询结果", "${rows.size} 行" + if (rows.size >= 500) "（最多显示 500）" else "") { mod ->
                Text(q, fontSize = 11.sp, color = C.Text3, fontFamily = FontFamily.Monospace, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
                if (rows.isEmpty()) Centered("没有结果") else Grid(cols, rows, null, null, mod)
            }
        }
    }

    inner class TableScreen(private val table: String) : Screen() {
        private var cols by mutableStateOf<List<String>>(emptyList())
        private var rows by mutableStateOf<List<List<String?>>?>(null)
        private var rowids: List<Long> = emptyList()
        private var page by mutableIntStateOf(0)
        private var hasRowid = true
        private val qt get() = "\"" + table.replace("\"", "\"\"") + "\""

        private suspend fun reload() {
            try {
                val (c, r, ids) = io {
                    val d = open()
                    val cur = try { d.rawQuery("SELECT rowid AS __yk_rowid, * FROM $qt LIMIT 200 OFFSET ${page * 200}", null) }
                        catch (_: Exception) { hasRowid = false; d.rawQuery("SELECT * FROM $qt LIMIT 200 OFFSET ${page * 200}", null) }
                    cur.use { k ->
                        val names = k.columnNames.toList()
                        val skip = if (hasRowid) 1 else 0
                        val data = ArrayList<List<String?>>(); val ids = ArrayList<Long>()
                        while (k.moveToNext()) { if (hasRowid) ids += k.getLong(0); data += (skip until names.size).map { cell(k, it) } }
                        Triple(names.drop(skip), data, ids)
                    }
                }
                cols = c; rows = r; rowids = ids
            } catch (e: Throwable) { Ui.error(e) }
        }

        @Composable override fun Content() {
            LaunchedEffect(page) { reload() }
            Page(table, "第 ${page + 1} 页 · 每页 200 行" + if (!hasRowid) " · 无 rowid，只读" else "", actions = {
                IconBtn(Ic.Back, "上一页", { if (page > 0) page-- }, enabled = page > 0)
                IconBtn(Ic.Chevron, "下一页", { if ((rows?.size ?: 0) == 200) page++ }, enabled = (rows?.size ?: 0) == 200)
            }) { mod ->
                val r = rows
                when {
                    r == null -> Loading()
                    r.isEmpty() -> Centered("没有数据")
                    else -> Grid(cols, r, if (hasRowid && !readOnly) { ri, ci -> edit(ri, ci) } else null, if (hasRowid && !readOnly) { ri -> delete(ri) } else null, mod)
                }
            }
        }

        private fun edit(ri: Int, ci: Int) {
            val cur = rows?.getOrNull(ri)?.getOrNull(ci)
            if (cur?.startsWith("BLOB(") == true) { Ui.toast("BLOB 不能在这里编辑"); return }
            Ui.input("${cols[ci]}（rowid ${rowids[ri]}）", cur ?: "", "输入 NULL（大写）表示空值") { v ->
                Ui.task("正在更新…") {
                    io {
                        val col = "\"" + cols[ci].replace("\"", "\"\"") + "\""
                        if (v == "NULL") open().execSQL("UPDATE $qt SET $col = NULL WHERE rowid = ?", arrayOf<Any>(rowids[ri]))
                        else open().execSQL("UPDATE $qt SET $col = ? WHERE rowid = ?", arrayOf<Any>(v, rowids[ri]))
                        putBack?.invoke(f)
                    }
                    reload()
                }
            }
        }

        private fun delete(ri: Int) = Ui.confirm("删除这一行？", "rowid ${rowids[ri]}", "删除", danger = true) {
            Ui.task("正在删除…") { io { open().execSQL("DELETE FROM $qt WHERE rowid = ?", arrayOf<Any>(rowids[ri])); putBack?.invoke(f) }; reload() }
        }
    }
}

// ================================================================================================
// 批量重命名：查找替换（可正则）、前缀 / 后缀、序号、扩展名大小写，先预览再执行
// ================================================================================================

class BatchRenameScreen(private val dir: File, private val files: List<File>, private val done: () -> Unit) : Screen() {
    private var find by mutableStateOf("")
    private var replace by mutableStateOf("")
    private var regex by mutableStateOf(false)
    private var prefix by mutableStateOf("")
    private var suffix by mutableStateOf("")
    private var numbering by mutableStateOf(false)
    private var template by mutableStateOf("{name}_{n}")
    private var start by mutableStateOf("1")
    private var digits by mutableStateOf("2")
    private var extCase by mutableIntStateOf(0)

    private fun newName(f: File, i: Int): String {
        val ext = if (f.isFile && f.name.contains('.') && !f.name.startsWith('.')) f.name.substringAfterLast('.') else ""
        var base = if (ext.isEmpty()) f.name else f.name.substringBeforeLast('.')
        if (find.isNotEmpty()) base = try { if (regex) base.replace(Regex(find), replace) else base.replace(find, replace) } catch (_: Exception) { base }
        if (numbering) {
            val n = ((start.toIntOrNull() ?: 1) + i).toString().padStart(digits.toIntOrNull()?.coerceIn(1, 8) ?: 1, '0')
            base = template.replace("{name}", base).replace("{n}", n)
        }
        base = prefix + base + suffix
        val e = when (extCase) { 1 -> ext.lowercase(); 2 -> ext.uppercase(); else -> ext }
        return if (e.isEmpty()) base else "$base.$e"
    }

    @Composable
    override fun Content() {
        val preview = files.mapIndexed { i, f -> f to FileOps.validName(newName(f, i)) }
        val names = preview.map { it.second.lowercase() }
        val dup = names.groupingBy { it }.eachCount().filter { it.value > 1 }.keys
        val taken = dir.list()?.map { it.lowercase() }?.toSet().orEmpty() - files.map { it.name.lowercase() }.toSet()
        val bad = preview.count { (_, n) -> n.lowercase() in dup || n.lowercase() in taken || n.isBlank() }
        Page("批量重命名", "${files.size} 项" + if (bad > 0) " · $bad 项冲突" else "") { _ ->
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                CardGroup("规则") {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                        Row { Field(find, { find = it }, "查找", Modifier.weight(1f)); Spacer(Modifier.width(8.dp)); Field(replace, { replace = it }, "替换为", Modifier.weight(1f)) }
                        Row(Modifier.padding(vertical = 6.dp)) { Chip("正则（\$1 引用分组）", regex) { regex = !regex } }
                        Row { Field(prefix, { prefix = it }, "前缀", Modifier.weight(1f)); Spacer(Modifier.width(8.dp)); Field(suffix, { suffix = it }, "后缀（扩展名前）", Modifier.weight(1f)) }
                    }
                    CheckRow("编号", numbering) { numbering = it }
                    if (numbering) Column(Modifier.padding(horizontal = 16.dp)) {
                        Field(template, { template = it }, "模板：{name} 原名，{n} 序号")
                        Row { Field(start, { start = it.filter(Char::isDigit) }, "起始", Modifier.weight(1f)); Spacer(Modifier.width(8.dp)); Field(digits, { digits = it.filter(Char::isDigit) }, "位数", Modifier.weight(1f)) }
                    }
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                        listOf("扩展名不变", "小写", "大写").forEachIndexed { i, t -> Chip(t, extCase == i) { extCase = i } }
                    }
                }
                CardGroup("预览") {
                    preview.take(300).forEach { (f, n) ->
                        val conflict = n.lowercase() in dup || n.lowercase() in taken
                        Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                            Text(f.name, fontSize = 12.sp, color = C.Text3, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                            Text("→ $n", fontSize = 13.sp, color = if (conflict) C.Red else if (n != f.name) C.Blue else C.Text2, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                        }
                    }
                }
            }
            PrimaryButton(if (bad > 0) "有冲突，无法执行" else "重命名 ${preview.count { it.first.name != it.second }} 项", Modifier.fillMaxWidth().padding(12.dp), enabled = bad == 0) { apply(preview) }
        }
    }

    private fun apply(preview: List<Pair<File, String>>) {
        val todo = preview.filter { it.first.name != it.second }
        if (todo.isEmpty()) { Ui.toast("没有变化"); return }
        Ui.task("正在重命名…") {
            val failed = io {
                // two passes through temporary names so a→b, b→a style swaps work
                val tmp = todo.map { (f, n) -> val t = File(dir, ".yk-ren-" + System.nanoTime() + "-" + n.hashCode()); if (f.renameTo(t)) Triple(t, n, f.name) else Triple(f, n, f.name) }
                tmp.mapNotNull { (t, n, orig) -> if (t.name == orig) orig else if (t.renameTo(File(dir, n))) null else { t.renameTo(File(dir, orig)); orig } }
            }
            done(); Nav.pop()
            if (failed.isEmpty()) Ui.toast("已重命名 ${todo.size} 项") else Ui.message("部分失败", failed.joinToString("\n"))
        }
    }
}

// ================================================================================================
// 文件比较：文本逐行差异（Myers）；二进制比较大小、哈希和第一个不同的字节
// ================================================================================================

class CompareScreen(private val a: File, private val b: File) : Screen() {
    private class DLine(val kind: Int, val text: String, val la: Int, val lb: Int) // 0 same, 1 del, 2 add
    private var lines by mutableStateOf<List<DLine>?>(null)
    private var summary by mutableStateOf("")
    private var onlyDiff by mutableStateOf(true)

    @Composable
    override fun Content() {
        LaunchedEffect(Unit) { if (lines == null) try { compute() } catch (e: Throwable) { summary = Ui.errText(e); lines = emptyList() } }
        Page("文件比较", "${a.name} ↔ ${b.name}") { mod ->
            Text(summary, fontSize = 12.sp, color = C.Text2, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
            Row(Modifier.padding(horizontal = 12.dp)) { Chip("只看不同（含上下文）", onlyDiff) { onlyDiff = !onlyDiff } }
            Line()
            val l = lines
            when {
                l == null -> Loading("正在比较…")
                l.isEmpty() -> Centered(if (summary.contains("相同")) "两个文件相同" else "没有可显示的差异")
                else -> {
                    val show = if (!onlyDiff) l else {
                        val keep = BooleanArray(l.size)
                        l.forEachIndexed { i, d -> if (d.kind != 0) for (k in (i - 2).coerceAtLeast(0)..(i + 2).coerceAtMost(l.lastIndex)) keep[k] = true }
                        l.filterIndexed { i, _ -> keep[i] }
                    }
                    LazyColumn(Modifier.fillMaxSize().then(mod)) {
                        items(show) { d ->
                            Row(Modifier.fillMaxWidth().background(when (d.kind) { 1 -> C.Red.copy(alpha = 0.12f); 2 -> Color(0x2234C759); else -> Color.Transparent }).padding(horizontal = 6.dp, vertical = 1.dp)) {
                                Text(if (d.la > 0) "${d.la}" else "", fontSize = 10.sp, color = C.Text3, fontFamily = FontFamily.Monospace, modifier = Modifier.width(38.dp))
                                Text(if (d.lb > 0) "${d.lb}" else "", fontSize = 10.sp, color = C.Text3, fontFamily = FontFamily.Monospace, modifier = Modifier.width(38.dp))
                                Text(when (d.kind) { 1 -> "- "; 2 -> "+ "; else -> "  " } + d.text, fontSize = 12.sp, fontFamily = FontFamily.Monospace,
                                    color = when (d.kind) { 1 -> C.Red; 2 -> Color(0xFF1E9E4A); else -> C.Text })
                            }
                        }
                    }
                }
            }
        }
    }

    private suspend fun compute() {
        val text = io { isText(a) && isText(b) && a.length() < 8L * 1024 * 1024 && b.length() < 8L * 1024 * 1024 }
        if (!text) {
            val r = io {
                val ha = hash(a); val hb = hash(b)
                val first = if (ha == hb) -1L else firstDiff()
                "大小：${FileOps.size(a.length())}（${a.length()}）vs ${FileOps.size(b.length())}（${b.length()}）\nSHA-256：" +
                    (if (ha == hb) "相同 —— 两个文件完全一样" else "不同；第一个不同的字节在偏移 0x%X".format(first))
            }
            summary = r; lines = emptyList(); return
        }
        val (res, s) = io {
            val la = TextIO.load(a).text.lines(); val lb = TextIO.load(b).text.lines()
            val d = diff(la, lb)
            d to "A：${la.size} 行  B：${lb.size} 行  删除 ${d.count { it.kind == 1 }} 行  新增 ${d.count { it.kind == 2 }} 行" + if (d.none { it.kind != 0 }) "  —— 内容相同" else ""
        }
        summary = s; lines = if (res.none { it.kind != 0 }) emptyList() else res
    }

    private fun isText(f: File): Boolean = try { f.inputStream().use { val b = ByteArray(8192); val n = it.read(b); (0 until maxOf(n, 0)).none { i -> b[i] == 0.toByte() } } } catch (_: Exception) { false }
    private fun hash(f: File) = FileOps.hash(f, "SHA-256")
    private fun firstDiff(): Long {
        a.inputStream().buffered().use { x -> b.inputStream().buffered().use { y ->
            var i = 0L
            while (true) { val p = x.read(); val q = y.read(); if (p != q) return i; if (p < 0) return -1; i++ }
        } }
    }

    /** Myers O(ND) diff on lines; falls back to a plain listing for enormous edit distances. */
    private fun diff(a: List<String>, b: List<String>): List<DLine> {
        val n = a.size; val m = b.size; val max = n + m
        if (max == 0) return emptyList()
        val limit = minOf(max, 20000)
        val v = IntArray(2 * limit + 2); val trace = ArrayList<IntArray>()
        var found = false
        loop@ for (d in 0..limit) {
            trace += v.copyOf()
            var k = -d
            while (k <= d) {
                var x = if (k == -d || (k != d && v[k - 1 + limit] < v[k + 1 + limit])) v[k + 1 + limit] else v[k - 1 + limit] + 1
                var y = x - k
                while (x < n && y < m && a[x] == b[y]) { x++; y++ }
                v[k + limit] = x
                if (x >= n && y >= m) { found = true; break@loop }
                k += 2
            }
        }
        if (!found) return a.mapIndexed { i, s -> DLine(1, s, i + 1, 0) } + b.mapIndexed { i, s -> DLine(2, s, 0, i + 1) }
        val out = ArrayList<DLine>(); var x = n; var y = m
        for (d in trace.indices.reversed()) {
            val vv = trace[d]; val k = x - y
            val prevK = if (k == -d || (k != d && vv[k - 1 + limit] < vv[k + 1 + limit])) k + 1 else k - 1
            val px = vv[prevK + limit]; val py = px - prevK
            while (x > px && y > py) { out += DLine(0, a[x - 1], x, y); x--; y-- }
            if (d > 0) { if (x == px) { out += DLine(2, b[y - 1], 0, y); y-- } else { out += DLine(1, a[x - 1], x, 0); x-- } }
        }
        return out.reversed()
    }
}

// ================================================================================================
// 权限（chmod）、符号链接、分割 / 合并、重复文件
// ================================================================================================

object FileExtras {
    fun chmod(f: File, refresh: () -> Unit) {
        val mode = try { android.system.Os.stat(f.path).st_mode and 0x1ff } catch (e: Exception) { Ui.error(e); return }
        Ui.dialog.value = { ChmodDialog(f, mode, refresh) }
    }

    @Composable
    private fun ChmodDialog(f: File, initial: Int, refresh: () -> Unit) {
        var m by androidx.compose.runtime.remember { mutableIntStateOf(initial) }
        io.github.zwsys.yunkit.ui.MxDialog("权限", f.name) {
            val who = listOf("所有者", "用户组", "其他")
            val what = listOf("读", "写", "执行")
            who.forEachIndexed { wi, w ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(w, fontSize = 14.sp, color = C.Text2, modifier = Modifier.width(64.dp))
                    what.forEachIndexed { pi, p ->
                        val bit = 1 shl (8 - (wi * 3 + pi))
                        Chip(p, m and bit != 0) { m = m xor bit }
                    }
                }
                Spacer(Modifier.height(6.dp))
            }
            Text("八进制：%03o".format(m), fontSize = 14.sp, color = C.Text, fontFamily = FontFamily.Monospace)
            Text("内部存储（/sdcard）由系统管理，通常不允许改权限；在应用私有目录或 Root 环境下有效。", fontSize = 11.sp, color = C.Text3, modifier = Modifier.padding(top = 6.dp))
            io.github.zwsys.yunkit.ui.DialogButtons("应用") {
                Ui.dismiss()
                try { android.system.Os.chmod(f.path, m); refresh(); Ui.toast("已设为 %03o".format(m)) } catch (e: Exception) { Ui.message("修改失败", "${e.message}\n\n这个位置的文件系统不支持修改权限。") }
            }
        }
    }

    fun symlink(target: File, dir: File, refresh: () -> Unit) = Ui.input("在另一窗格创建符号链接", target.name, "链接名称") { n ->
        try { android.system.Os.symlink(target.path, File(dir, FileOps.validName(n)).path); refresh(); Ui.toast("已创建") }
        catch (e: Exception) { Ui.message("创建失败", "${e.message}\n\n内部存储（/sdcard）不支持符号链接，可在应用私有目录或 Root 环境下使用。") }
    }

    fun split(f: File, refresh: () -> Unit) = Ui.input("分割文件", "100", "每份大小（MB）") { v ->
        val mb = v.toLongOrNull()?.takeIf { it > 0 } ?: run { Ui.toast("请输入正整数"); return@input }
        val part = mb * 1024 * 1024
        if (f.length() <= part) { Ui.toast("文件不大于每份大小，无需分割"); return@input }
        Ui.task("正在分割…") {
            val n = io {
                var idx = 0
                f.inputStream().buffered(1 shl 16).use { inp ->
                    val buf = ByteArray(1 shl 16)
                    while (true) {
                        idx++
                        val out = File(f.parentFile, f.name + ".%03d".format(idx))
                        var written = 0L
                        out.outputStream().use { o ->
                            while (written < part) { val r = inp.read(buf, 0, minOf(buf.size.toLong(), part - written).toInt()); if (r < 0) break; o.write(buf, 0, r); written += r }
                        }
                        Ui.progress(out.name)
                        if (written < part) { if (written == 0L) { out.delete(); idx-- }; break }
                    }
                }
                idx
            }
            refresh(); Ui.message("分割完成", "共 $n 份：${f.name}.001 … .%03d\n对 .001 用「合并分卷」即可还原。".format(n))
        }
    }

    fun isFirstPart(name: String) = Regex(".+\\.0*1$").matches(name) && Regex("\\.(\\d+)$").find(name)!!.groupValues[1].length >= 3

    fun merge(first: File, refresh: () -> Unit) {
        val m = Regex("^(.*)\\.(\\d+)$").find(first.name) ?: return
        val base = m.groupValues[1]; val w = m.groupValues[2].length
        val parts = generateSequence(1) { it + 1 }.map { File(first.parentFile, "$base.${it.toString().padStart(w, '0')}") }.takeWhile { it.isFile }.toList()
        val out = FileOps.unique(first.parentFile!!, base)
        Ui.confirm("合并分卷", "${parts.size} 份 → ${out.name}", "合并") {
            Ui.task("正在合并…") {
                io { out.outputStream().use { o -> parts.forEach { p -> Ui.progress(p.name); p.inputStream().use { it.copyTo(o, 1 shl 16) } } } }
                refresh(); Ui.message("合并完成", out.path, "定位") { FileManagerScreen.locate(out) }
            }
        }
    }
}

class DuplicatesScreen(private val root: File) : Screen() {
    private var groups by mutableStateOf<List<List<File>>?>(null)
    private var status by mutableStateOf("正在扫描…")
    private val chosen = mutableStateMapOf<String, Boolean>()
    /** 0 = identical content, 1 = similar photos & videos (OpenManager 3.8.42). */
    private var mode by mutableStateOf(0)
    private val dims = HashMap<String, String>()
    private var job: kotlinx.coroutines.Job? = null

    override fun onClose() { job?.cancel() }

    private fun rescan() { job?.cancel(); groups = null; chosen.clear(); job = Ui.scope.launch { scan() } }

    @Composable
    override fun Content() {
        LaunchedEffect(Unit) { if (groups == null && job == null) rescan() }
        val g = groups
        Page("重复文件", root.path, actions = { IconBtn(Ic.Delete, "删除选中", { delete() }, tint = if (chosen.any { it.value }) C.Red else C.Text3) }) { mod ->
            Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                Chip("内容完全相同", mode == 0) { if (mode != 0) { mode = 0; rescan() } }
                Chip("相似的照片和视频", mode == 1) { if (mode != 1) { mode = 1; rescan() } }
            }
            Text(status, fontSize = 12.sp, color = C.Text2, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
            if (mode == 1) Text("相似模式不会自动勾选，请看缩略图自己决定删哪个。点缩略图可全屏比较。", fontSize = 11.sp, color = C.Text3, modifier = Modifier.padding(horizontal = 12.dp))
            Line()
            when {
                g == null -> Loading(status)
                g.isEmpty() -> Centered(if (mode == 0) "没有重复文件" else "没有相似的照片或视频")
                else -> LazyColumn(Modifier.fillMaxSize().then(mod)) {
                    itemsIndexed(g) { gi, grp ->
                        Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                            Text("第 ${gi + 1} 组 · ${grp.size} 个" + if (mode == 0) " · 每个 ${FileOps.size(grp[0].length())}" else "", fontSize = 12.sp, color = C.Blue, modifier = Modifier.padding(horizontal = 12.dp))
                            grp.forEach { f ->
                                val on = chosen[f.path] == true
                                val k = io.github.zwsys.yunkit.fs.FileTypes.kind(f.name)
                                Row(Modifier.fillMaxWidth().clickable { chosen[f.path] = !on }.padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                    top.yukonga.miuix.kmp.basic.Checkbox(if (on) androidx.compose.ui.state.ToggleableState.On else androidx.compose.ui.state.ToggleableState.Off, { chosen[f.path] = !on })
                                    Spacer(Modifier.width(8.dp))
                                    Box(Modifier.clickable { compare(grp, f) }) { io.github.zwsys.yunkit.ui.FileIcon(k, f, 46.dp) }
                                    Spacer(Modifier.width(10.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(f.path.removePrefix(root.path + "/"), fontSize = 12.sp, color = C.Text, maxLines = 2, overflow = TextOverflow.MiddleEllipsis)
                                        Text(FileOps.size(f.length()) + (dims[f.path]?.let { " · $it" } ?: "") + " · " + FileOps.date(f.lastModified()), fontSize = 11.sp, color = C.Text3)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    /** Full-screen view of one copy; swipe between the copies of the group with the viewer's ‹ ›. */
    private fun compare(grp: List<File>, f: File) {
        val k = io.github.zwsys.yunkit.fs.FileTypes.kind(f.name)
        if (k == io.github.zwsys.yunkit.fs.Kind.Video) Nav.push(VideoScreen(f)) else if (k == io.github.zwsys.yunkit.fs.Kind.Image) Nav.push(ImageScreen(f)) else Opener.open(f)
    }

    private suspend fun scan() {
        try {
            val res = io { if (mode == 0) scanSame() else scanSimilar() }
            if (mode == 0) res.forEach { grp -> grp.drop(1).forEach { chosen[it.path] = true } }
            groups = res
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Throwable) { status = Ui.errText(e); groups = emptyList() }
    }

    private fun scanSame(): List<List<File>> {
        val bySize = HashMap<Long, MutableList<File>>()
        var n = 0
        root.walkTopDown().onEnter { !java.nio.file.Files.isSymbolicLink(it.toPath()) && it.canRead() }.filter { it.isFile && it.length() > 0 }.forEach { f ->
            bySize.getOrPut(f.length()) { ArrayList() }.add(f); if (++n % 500 == 0) status = "已扫描 $n 个文件…"
        }
        val cands = bySize.values.filter { it.size > 1 }
        val out = ArrayList<List<File>>()
        cands.forEachIndexed { i, list ->
            status = "比较内容 ${i + 1} / ${cands.size}…"
            list.groupBy { quickHash(it) }.values.filter { it.size > 1 }.forEach { q -> q.groupBy { FileOps.hash(it, "SHA-256") }.values.filter { it.size > 1 }.forEach { out += it } }
        }
        status = "扫描 $n 个文件，${out.size} 组重复，可释放 ${FileOps.size(out.sumOf { it[0].length() * (it.size - 1) })}"
        return out.sortedByDescending { it[0].length() * (it.size - 1) }
    }

    /** Perceptual difference hash (9×8 grey) of a picture or of a video frame; near hashes = same picture at another size / quality / format. */
    private fun dhash(f: File, video: Boolean): Long? {
        val bmp: android.graphics.Bitmap = try {
            if (video) {
                val r = android.media.MediaMetadataRetriever()
                try {
                    r.setDataSource(f.path)
                    val w = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH); val h = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                    val d = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                    if (w != null && h != null) dims[f.path] = "${w}×${h}" + if (d > 0) " · ${d / 60000}:${"%02d".format(d / 1000 % 60)}" else ""
                    (if (android.os.Build.VERSION.SDK_INT >= 27) r.getScaledFrameAtTime((d * 1000 / 3).coerceAtLeast(0), android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 64, 64) else r.getFrameAtTime((d * 1000 / 3).coerceAtLeast(0))) ?: return null
                } finally { try { r.release() } catch (_: Throwable) {} }
            } else {
                val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                android.graphics.BitmapFactory.decodeFile(f.path, o)
                if (o.outWidth <= 0) return null
                dims[f.path] = "${o.outWidth}×${o.outHeight}"
                var sm = 1; while (o.outWidth / (sm * 2) >= 32 && o.outHeight / (sm * 2) >= 32) sm *= 2
                android.graphics.BitmapFactory.decodeFile(f.path, android.graphics.BitmapFactory.Options().apply { inSampleSize = sm }) ?: return null
            }
        } catch (_: Throwable) { return null }
        val small = android.graphics.Bitmap.createScaledBitmap(bmp, 9, 8, true)
        var h = 0L; var bit = 0
        for (y in 0 until 8) for (x in 0 until 8) {
            fun grey(c: Int) = (android.graphics.Color.red(c) * 299 + android.graphics.Color.green(c) * 587 + android.graphics.Color.blue(c) * 114) / 1000
            if (grey(small.getPixel(x, y)) > grey(small.getPixel(x + 1, y))) h = h or (1L shl bit)
            bit++
        }
        return h
    }

    private fun scanSimilar(): List<List<File>> {
        val media = ArrayList<File>()
        root.walkTopDown().onEnter { !java.nio.file.Files.isSymbolicLink(it.toPath()) && it.canRead() && !it.name.startsWith(".thumbnails") }.filter { it.isFile && it.length() > 0 }.forEach { f ->
            val k = io.github.zwsys.yunkit.fs.FileTypes.kind(f.name)
            if (k == io.github.zwsys.yunkit.fs.Kind.Image || k == io.github.zwsys.yunkit.fs.Kind.Video) media += f
            if (media.size % 200 == 0) status = "找到 ${media.size} 个照片 / 视频…"
        }
        val cap = media.take(4000)
        val hashes = ArrayList<Pair<File, Long>>()
        cap.forEachIndexed { i, f ->
            if (Thread.currentThread().isInterrupted) return emptyList()
            if (i % 20 == 0) status = "分析 ${i + 1} / ${cap.size}…"
            val v = io.github.zwsys.yunkit.fs.FileTypes.kind(f.name) == io.github.zwsys.yunkit.fs.Kind.Video
            dhash(f, v)?.let { hashes += f to it }
        }
        // union-find over near hashes (Hamming ≤ 6), photos and videos kept apart
        val parent = IntArray(hashes.size) { it }
        fun find(x: Int): Int { var a = x; while (parent[a] != a) { parent[a] = parent[parent[a]]; a = parent[a] }; return a }
        for (i in hashes.indices) for (j in i + 1 until hashes.size) {
            val vi = io.github.zwsys.yunkit.fs.FileTypes.kind(hashes[i].first.name) == io.github.zwsys.yunkit.fs.Kind.Video
            val vj = io.github.zwsys.yunkit.fs.FileTypes.kind(hashes[j].first.name) == io.github.zwsys.yunkit.fs.Kind.Video
            if (vi != vj) continue
            if (java.lang.Long.bitCount(hashes[i].second xor hashes[j].second) <= 6) parent[find(i)] = find(j)
        }
        val out = hashes.indices.groupBy { find(it) }.values.filter { it.size > 1 }.map { g -> g.map { hashes[it].first }.sortedByDescending { it.length() } }
        status = "分析 ${hashes.size} 个照片 / 视频，找到 ${out.size} 组相似"
        return out.sortedByDescending { it.size }
    }

    private fun quickHash(f: File): String = try {
        RandomAccessFile(f, "r").use { r ->
            val md = MessageDigest.getInstance("MD5"); val b = ByteArray(65536)
            val n = r.read(b); if (n > 0) md.update(b, 0, n)
            if (f.length() > 131072) { r.seek(f.length() - 65536); val m = r.read(b); if (m > 0) md.update(b, 0, m) }
            md.digest().joinToString("") { "%02x".format(it) }
        }
    } catch (_: Exception) { f.path }

    private fun delete() {
        val sel = chosen.filter { it.value }.keys.map { File(it) }
        if (sel.isEmpty()) { Ui.toast("没有选中"); return }
        val g = groups ?: return
        if (g.any { grp -> grp.all { it.path in chosen.filter { c -> c.value }.keys } }) { Ui.message("不能全删", "有一组的所有副本都被选中了，至少留一个。"); return }
        Ui.confirm("删除 ${sel.size} 个重复文件？", "可释放 ${FileOps.size(sel.sumOf { it.length() })}。删除后无法恢复。", "删除", danger = true) {
            Ui.task("正在删除…") {
                io { sel.forEach { it.delete() } }
                chosen.clear(); groups = g.map { grp -> grp.filter { it.exists() } }.filter { it.size > 1 }
                Ui.toast("已删除 ${sel.size} 个")
            }
        }
    }
}
