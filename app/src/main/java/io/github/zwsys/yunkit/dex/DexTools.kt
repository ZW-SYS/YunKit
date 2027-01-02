package io.github.zwsys.yunkit.dex

import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcodes
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.DexFile
import com.android.tools.smali.dexlib2.iface.Field
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.immutable.ImmutableField
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableFieldReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference
import com.android.tools.smali.dexlib2.rewriter.DexRewriter
import com.android.tools.smali.dexlib2.rewriter.Rewriter
import com.android.tools.smali.dexlib2.rewriter.RewriterModule
import com.android.tools.smali.dexlib2.rewriter.Rewriters
import com.android.tools.smali.dexlib2.writer.io.MemoryDataStore
import com.android.tools.smali.dexlib2.writer.pool.DexPool
import io.github.zwsys.yunkit.fs.ZipAdd
import io.github.zwsys.yunkit.fs.ZipIndex
import io.github.zwsys.yunkit.fs.ZipWriter
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.zip.Adler32

/**
 * 1.5.0 Dex 工具（对应 MT VIP 的 Dex 修复 / Dex 混淆对抗 / Dex 重新划分 / 代码流程图），全部离线、Android 无关，可以在主机上测试。
 */
object DexTools {
    class Report(val lines: List<String>)

    // ---------------------------------------------------------------- 读写 APK / dex 的通用部分

    private fun loadAll(input: File): Pair<List<Pair<String, ByteArray>>, Boolean> {
        val magic = input.inputStream().use { val b = ByteArray(3); it.read(b); String(b) }
        return if (magic == "dex") listOf(input.name to input.readBytes()) to false
        else { val idx = ZipIndex.read(input); DexProject.dexEntries(input).map { it to idx.readBytes(it) } to true }
    }

    private fun writeOut(input: File, out: File, isApk: Boolean, dexes: List<Pair<String, ByteArray>>, work: File) {
        if (!isApk) { out.writeBytes(dexes.single().second); return }
        work.mkdirs()
        val adds = dexes.map { (n, b) -> val f = File(work, n); f.writeBytes(b); ZipAdd(n, f, store = false) }
        val old = DexProject.dexEntries(input).toSet()
        ZipWriter.rewrite(input, out, remove = { it in old || DexProject.isSigFile(it) }, adds = adds)
        adds.forEach { it.src?.delete() }
    }

    private fun write(classes: Collection<ClassDef>, opcodes: Opcodes): ByteArray {
        val pool = DexPool(opcodes); classes.forEach { pool.internClass(it) }
        val mem = MemoryDataStore(); pool.writeTo(mem); return mem.data
    }

    // ---------------------------------------------------------------- Dex 修复

    /** Fixes header checksum / signature / file size, then rewrites every dex through dexlib2 (drops junk and unreferenced data). */
    fun repair(input: File, out: File, work: File, log: (String) -> Unit): Report {
        val lines = ArrayList<String>()
        val (dexes, apk) = loadAll(input)
        val fixed = dexes.map { (name, raw) ->
            log(name)
            val b = raw.copyOf()
            if (b.size < 0x70 || String(b, 0, 3) != "dex") { lines += "$name：不是 dex，跳过"; return@map name to raw }
            var notes = ArrayList<String>()
            val declared = (b[32].toInt() and 0xFF) or ((b[33].toInt() and 0xFF) shl 8) or ((b[34].toInt() and 0xFF) shl 16) or ((b[35].toInt() and 0xFF) shl 24)
            if (declared != b.size) { notes += "文件大小字段 $declared → ${b.size}"; put32(b, 32, b.size) }
            val sha = MessageDigest.getInstance("SHA-1").apply { update(b, 32, b.size - 32) }.digest()
            if (!sha.contentEquals(b.copyOfRange(12, 32))) { notes += "SHA-1 签名已修正"; System.arraycopy(sha, 0, b, 12, 20) }
            val ad = Adler32().apply { update(b, 12, b.size - 12) }.value
            val old = (b[8].toLong() and 0xFF) or ((b[9].toLong() and 0xFF) shl 8) or ((b[10].toLong() and 0xFF) shl 16) or ((b[11].toLong() and 0xFF) shl 24)
            if (ad != old) { notes += "Adler32 校验和已修正"; put32(b, 8, ad.toInt()) }
            val rebuilt = try {
                val d = Smali.load(b)
                val cls = d.classes.toList()
                write(cls, d.opcodes).also { notes += "重写 ${cls.size} 个类（${raw.size / 1024} KB → ${it.size / 1024} KB）" }
            } catch (e: Throwable) { notes += "dexlib2 读不了，只修了头部：${e.message}"; b }
            lines += "$name：" + notes.joinToString("；").ifEmpty { "没有发现问题" }
            name to rebuilt
        }
        writeOut(input, out, apk, fixed, work)
        return Report(lines)
    }

    private fun put32(b: ByteArray, o: Int, v: Int) { b[o] = v.toByte(); b[o + 1] = (v shr 8).toByte(); b[o + 2] = (v shr 16).toByte(); b[o + 3] = (v shr 24).toByte() }

    // ---------------------------------------------------------------- Dex 重新划分

    /** [target] = 0: merge into as few dex files as possible; n > 0: spread the classes over n files. */
    fun repartition(input: File, out: File, work: File, target: Int, log: (String) -> Unit): Report {
        val (dexes, apk) = loadAll(input)
        if (!apk) throw IOException("请选择 APK（单个 dex 文件不用重新划分）")
        val loaded = dexes.map { Smali.load(it.second) }
        val opcodes = loaded.maxBy { it.opcodes.api }.opcodes
        val classes = loaded.flatMap { it.classes }.distinctBy { it.type }
        log("共 ${classes.size} 个类")
        val outputs = ArrayList<ByteArray>()
        if (target <= 0) {
            var pool = DexPool(opcodes); var n = 0
            for (c in classes) {
                pool.mark(); pool.internClass(c)
                if (pool.hasOverflowed()) {
                    pool.reset()
                    outputs += MemoryDataStore().also { pool.writeTo(it) }.data
                    val dexNo = if (outputs.size == 1) "" else outputs.size.toString()
                    log("classes" + dexNo + ".dex：$n 个类")
                    pool = DexPool(opcodes); pool.internClass(c); n = 0
                }
                n++
            }
            outputs += MemoryDataStore().also { pool.writeTo(it) }.data
        } else {
            val per = (classes.size + target - 1) / target
            // keep the app's main entry classes in classes.dex by leaving the original order (first dex first)
            for (chunk in classes.chunked(per.coerceAtLeast(1))) {
                val pool = DexPool(opcodes); chunk.forEach { pool.internClass(it) }
                if (pool.hasOverflowed()) throw IOException("分成 $target 个时单个 dex 超过 65535 个方法 / 字段引用，请分多一点")
                outputs += MemoryDataStore().also { pool.writeTo(it) }.data
            }
        }
        val named = outputs.mapIndexed { i, b -> (if (i == 0) "classes.dex" else "classes${i + 1}.dex") to b }
        writeOut(input, out, true, named, work)
        return Report(listOf("原来 ${dexes.size} 个 dex → 现在 ${named.size} 个", "（输出未签名，安装前需要签名）") + named.map { "${it.first}：${it.second.size / 1024} KB" })
    }

    // ---------------------------------------------------------------- Dex 混淆对抗（重命名干扰符号）

    /** Names that are hard to read: confusable letters only (Oo0Il1), non-ASCII / invisible chars, or very long. */
    fun isWeird(n: String): Boolean {
        if (n.isEmpty() || n == "<init>" || n == "<clinit>") return false
        if (n.length > 40) return true
        if (n.any { it.code > 0x7e || it.code < 0x21 || Character.isWhitespace(it) || Character.getType(it) == Character.FORMAT.toInt() }) return true
        if (n.length >= 3 && n.all { it in "Oo0Il1i" }) return true
        if (n.all { it.isDigit() }) return false          // anonymous / lambda classes ($1) are normal
        if (n.first().isDigit()) return true
        return false
    }

    private val JAVA_KEYWORDS = setOf("abstract", "assert", "boolean", "break", "byte", "case", "catch", "char", "class", "const", "continue", "default", "do", "double", "else", "enum",
        "extends", "final", "finally", "float", "for", "goto", "if", "implements", "import", "instanceof", "int", "interface", "long", "native", "new", "package", "private", "protected",
        "public", "return", "short", "static", "strictfp", "super", "switch", "synchronized", "this", "throw", "throws", "transient", "try", "void", "volatile", "while", "do", "null", "true", "false")

    private fun letters(i: Int): String { var n = i; val sb = StringBuilder(); do { sb.insert(0, ('a' + n % 26)); n = n / 26 - 1 } while (n >= 0); return sb.toString() }

    /**
     * Renames weird class names (each package / class segment), all weird field names, and weird names of private, static
     * and constructor-like methods (virtual methods are left alone: renaming them safely needs the whole class hierarchy incl. the framework).
     */
    fun deobfuscate(input: File, out: File, work: File, log: (String) -> Unit): Report {
        val (dexes, apk) = loadAll(input)
        val files = dexes.map { it.first to Smali.load(it.second) }
        val all = files.flatMap { it.second.classes }
        val classByType = all.associateBy { it.type }

        // 1) class / package segments
        val segMap = HashMap<String, String>(); var segN = 0
        val typeMap = HashMap<String, String>()
        for (c in all) {
            val inner = c.type.substring(1, c.type.length - 1)
            val parts = inner.split('/')
            val newParts = parts.mapIndexed { i, p ->
                if (i < parts.size - 1) { if (isWeird(p)) segMap.getOrPut("pkg:" + parts.take(i + 1).joinToString("/")) { "p" + letters(segN++) } else p }
                else p.split('$').joinToString("$") { s -> if (isWeird(s)) segMap.getOrPut("cls:" + inner.substringBeforeLast('$', "") + "|" + s + "|" + c.type) { "C" + letters(segN++) } else s }
            }
            val nt = "L" + newParts.joinToString("/") + ";"
            if (nt != c.type) typeMap[c.type] = nt
        }
        // 2) fields (per defining class) and safe methods
        val fieldMap = HashMap<String, String>(); val methodMap = HashMap<String, String>()
        var fN = 0; var mN = 0
        for (c in all) {
            for (f in c.fields) if (isWeird(f.name)) fieldMap[c.type + "->" + f.name + ":" + f.type] = "f" + letters(fN++)
            for (m in c.methods) if (isWeird(m.name) && (AccessFlags.PRIVATE.isSet(m.accessFlags) || AccessFlags.STATIC.isSet(m.accessFlags)))
                methodMap[c.type + "->" + m.name + "(" + m.parameterTypes.joinToString("") + ")" + m.returnType] = "m" + letters(mN++)
        }
        log("重命名：类 ${typeMap.size} · 字段 ${fieldMap.size} · 方法 ${methodMap.size}")
        if (typeMap.isEmpty() && fieldMap.isEmpty() && methodMap.isEmpty()) return Report(listOf("没有发现干扰符号（oO0、不可见字符、超长名、关键字），不需要处理。"))

        // field references may name a subclass as defining class: resolve up the hierarchy inside the app
        fun resolveField(def: String, name: String, type: String): String? {
            var t: String? = def; var guard = 0
            while (t != null && guard++ < 50) { fieldMap["$t->$name:$type"]?.let { return it }; t = classByType[t]?.superclass }
            return null
        }
        fun resolveMethod(def: String, name: String, sig: String): String? {
            var t: String? = def; var guard = 0
            while (t != null && guard++ < 50) { methodMap["$t->$name$sig"]?.let { return it }; t = classByType[t]?.superclass }
            return null
        }

        val module = object : RewriterModule() {
            override fun getTypeRewriter(r: Rewriters): Rewriter<String> = Rewriter { t ->
                var dims = 0; while (dims < t.length && t[dims] == '[') dims++
                val base = t.substring(dims)
                typeMap[base]?.let { "[".repeat(dims) + it } ?: t
            }
            override fun getFieldReferenceRewriter(r: Rewriters): Rewriter<FieldReference> = Rewriter { f ->
                val n = resolveField(f.definingClass, f.name, f.type) ?: f.name
                ImmutableFieldReference(r.typeRewriter.rewrite(f.definingClass), n, r.typeRewriter.rewrite(f.type))
            }
            override fun getMethodReferenceRewriter(r: Rewriters): Rewriter<MethodReference> = Rewriter { m ->
                val n = resolveMethod(m.definingClass, m.name, "(" + m.parameterTypes.joinToString("") + ")" + m.returnType) ?: m.name
                ImmutableMethodReference(r.typeRewriter.rewrite(m.definingClass), n, m.parameterTypes.map { r.typeRewriter.rewrite(it.toString()) }, r.typeRewriter.rewrite(m.returnType))
            }
            override fun getFieldRewriter(r: Rewriters): Rewriter<Field> {
                val base = super.getFieldRewriter(r)
                return Rewriter { f ->
                    val key = f.definingClass + "->" + f.name + ":" + f.type
                    val rf = base.rewrite(f)
                    val n = fieldMap[key] ?: return@Rewriter rf
                    ImmutableField(rf.definingClass, n, rf.type, rf.accessFlags, rf.initialValue, rf.annotations, rf.hiddenApiRestrictions)
                }
            }
            override fun getMethodRewriter(r: Rewriters): Rewriter<Method> {
                val base = super.getMethodRewriter(r)
                return Rewriter { m ->
                    val key = m.definingClass + "->" + m.name + "(" + m.parameterTypes.joinToString("") + ")" + m.returnType
                    val rm = base.rewrite(m)
                    val n = methodMap[key] ?: return@Rewriter rm
                    ImmutableMethod(rm.definingClass, n, rm.parameters, rm.returnType, rm.accessFlags, rm.annotations, rm.hiddenApiRestrictions, rm.implementation)
                }
            }
        }
        val rw = DexRewriter(module)
        val outDexes = files.map { (name, d) ->
            log(name)
            val nd: DexFile = rw.dexFileRewriter.rewrite(d)
            name to write(nd.classes, d.opcodes)
        }
        writeOut(input, out, apk, outDexes, work)
        val sample = typeMap.entries.take(8).map { "${it.key} → ${it.value}" }
        return Report(listOf("类 ${typeMap.size} 个、字段 ${fieldMap.size} 个、私有 / 静态方法 ${methodMap.size} 个已改成易读的名字。",
            "（虚方法没改名：改了会和父类 / 系统接口对不上。输出未签名。）") + sample)
    }

    // ---------------------------------------------------------------- 代码流程图（从 smali 文本切基本块）

    class Block(val id: Int, val lines: List<String>, val next: List<Pair<Int, String>>)

    /** Splits one method's smali body into basic blocks with their jump targets. */
    fun flow(methodSmali: String): List<Block> {
        val body = methodSmali.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith(".line") && !it.startsWith(".param") && !it.startsWith(".end param") &&
            !it.startsWith(".prologue") && !it.startsWith(".local") && !it.startsWith(".end local") && !it.startsWith(".restart") && !it.startsWith("#") && !it.startsWith(".registers") && !it.startsWith(".locals") && !it.startsWith(".annotation") }
            .dropWhile { it.startsWith(".method") }.takeWhile { !it.startsWith(".end method") }
        // switch payloads: label → targets
        val payloads = HashMap<String, List<String>>()
        // find payload label names
        val lines = ArrayList<String>(); var i = 0
        while (i < body.size) {
            val l = body[i]
            if (l.startsWith(".packed-switch") || l.startsWith(".sparse-switch")) {
                val label = lines.lastOrNull { it.startsWith(":") }
                val targets = ArrayList<String>()
                i++
                while (i < body.size && !body[i].startsWith(".end")) { targets += if (body[i].contains("->")) body[i].substringAfter("->").trim() else body[i]; i++ }
                if (label != null) { payloads[label] = targets; lines.removeAt(lines.lastIndexOf(label)) }
                i++; continue
            }
            if (l.startsWith(".array-data")) { while (i < body.size && !body[i].startsWith(".end array-data")) i++; i++; continue }
            lines += l; i++
        }
        // leaders
        val starts = sortedSetOf(0)
        lines.forEachIndexed { k, l ->
            if (l.startsWith(":") && !l.startsWith(":try_end")) starts += k
            val op = l.substringBefore(' ')
            if (op.startsWith("if-") || op.startsWith("goto") || op.startsWith("return") || op == "throw" || op.endsWith("-switch")) if (k + 1 < lines.size) starts += k + 1
        }
        val startList = starts.filter { it < lines.size }
        val labelBlock = HashMap<String, Int>()
        startList.forEachIndexed { b, s -> var k = s; while (k < lines.size && lines[k].startsWith(":")) { labelBlock[lines[k]] = b; k++ } }
        return startList.mapIndexed { b, s ->
            val e = startList.getOrNull(b + 1) ?: lines.size
            val blk = lines.subList(s, e)
            val last = blk.lastOrNull { !it.startsWith(":") && !it.startsWith(".catch") } ?: ""
            val op = last.substringBefore(' ')
            val next = ArrayList<Pair<Int, String>>()
            val target = Regex("(:[\\w$]+)\\s*$").find(last)?.groupValues?.get(1)
            when {
                op.startsWith("if-") -> { target?.let { labelBlock[it] }?.let { next += it to "条件成立" }; if (b + 1 < startList.size) next += (b + 1) to "否则" }
                op.startsWith("goto") -> target?.let { labelBlock[it] }?.let { next += it to "跳转" }
                op.endsWith("-switch") -> { payloads[target].orEmpty().forEachIndexed { k, t -> labelBlock[t]?.let { next += it to "case ${k}" } }; if (b + 1 < startList.size) next += (b + 1) to "default" }
                op.startsWith("return") || op == "throw" -> {}
                else -> if (b + 1 < startList.size) next += (b + 1) to ""
            }
            blk.filter { it.startsWith(".catch") }.forEach { c -> Regex("(:[\\w$]+)\\s*$").find(c)?.groupValues?.get(1)?.let { labelBlock[it] }?.let { next += it to "异常" } }
            Block(b, blk.filter { !it.startsWith(".catch") }, next.distinct())
        }
    }

    /** Method headers in a class's smali text with their full bodies. */
    fun methods(classSmali: String): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>()
        val ls = classSmali.lines(); var i = 0
        while (i < ls.size) {
            if (ls[i].trimStart().startsWith(".method")) {
                val head = ls[i].trim().removePrefix(".method").trim()
                val sb = StringBuilder()
                while (i < ls.size) { sb.appendLine(ls[i]); if (ls[i].trimStart().startsWith(".end method")) break; i++ }
                out += head to sb.toString()
            }
            i++
        }
        return out
    }
}
