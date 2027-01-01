package io.github.zwsys.yunkit.dex

import com.android.tools.smali.baksmali.Adaptors.ClassDefinition
import com.android.tools.smali.baksmali.BaksmaliOptions
import com.android.tools.smali.baksmali.formatter.BaksmaliWriter
import com.android.tools.smali.dexlib2.Opcodes
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile
import com.android.tools.smali.dexlib2.dexbacked.raw.HeaderItem
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.writer.builder.DexBuilder
import com.android.tools.smali.dexlib2.writer.io.FileDataStore
import com.android.tools.smali.dexlib2.writer.io.MemoryDataStore
import com.android.tools.smali.dexlib2.writer.pool.DexPool
import com.android.tools.smali.smali.smaliFlexLexer
import com.android.tools.smali.smali.smaliParser
import com.android.tools.smali.smali.smaliTreeWalker
import io.github.zwsys.yunkit.fs.ZipIndex
import io.github.zwsys.yunkit.fs.ZipWriter
import io.github.zwsys.yunkit.fs.ZipAdd
import org.antlr.runtime.CommonTokenStream
import org.antlr.runtime.tree.CommonTree
import org.antlr.runtime.tree.CommonTreeNodeStream
import java.io.File
import java.io.IOException
import java.io.StringReader
import java.io.StringWriter

/** Smali assembly failed; [errors] are human-readable lines (with line:col where the parser gives one). */
class SmaliException(val errors: List<String>) : Exception(errors.joinToString("\n").ifEmpty { "Smali 编译失败" })

/**
 * Thin, Android-free wrapper over baksmali / smali / dexlib2.
 * - disassemble(): one ClassDef → smali text (baksmali)
 * - assemble():   smali text → ClassDef (smali), via a one-class in-memory dex so the result is a plain DexBacked class
 * - writeDex():   classes → dex bytes (dexlib2 DexPool)
 */
object Smali {
    fun opcodesFor(bytes: ByteArray): Opcodes {
        val v = HeaderItem.getVersion(bytes, 0)
        if (!HeaderItem.isSupportedDexVersion(v)) throw IOException("不支持的 dex 版本：$v")
        return Opcodes.forDexVersion(v)
    }

    fun load(bytes: ByteArray): DexBackedDexFile = DexBackedDexFile(opcodesFor(bytes), bytes)

    fun disassemble(cls: ClassDef, api: Int): String {
        val o = BaksmaliOptions().apply {
            apiLevel = api
            debugInfo = true
            parameterRegisters = true
            localsDirective = false
            sequentialLabels = true
            accessorComments = false
            implicitReferences = false
            codeOffsets = false
        }
        val sw = StringWriter()
        val w = BaksmaliWriter(sw, null)
        ClassDefinition(o, cls).writeTo(w)
        w.flush()
        return sw.toString()
    }

    fun assemble(text: String, api: Int): ClassDef {
        val errors = ArrayList<String>()
        val lexer = smaliFlexLexer(StringReader(text), api)
        lexer.setSuppressErrors(true)
        val tokens = CommonTokenStream(lexer)
        val parser = object : smaliParser(tokens) {
            override fun emitErrorMessage(msg: String) { errors += msg }
        }
        parser.setVerboseErrors(false)
        parser.setAllowOdex(false)
        parser.setApiLevel(api)
        val result = parser.smali_file()
        if (lexer.numberOfSyntaxErrors > 0 && errors.isEmpty()) errors += "词法错误 ${lexer.numberOfSyntaxErrors} 处（检查字符串引号 / 非法字符）"
        if (parser.numberOfSyntaxErrors > 0 || lexer.numberOfSyntaxErrors > 0) throw SmaliException(errors)
        val tree = result.tree as CommonTree
        val nodes = CommonTreeNodeStream(tree)
        nodes.setTokenStream(tokens)
        val walker = object : smaliTreeWalker(nodes) {
            override fun emitErrorMessage(msg: String) { errors += msg }
        }
        walker.setApiLevel(api)
        walker.setVerboseErrors(false)
        val builder = DexBuilder(Opcodes.forApi(api))
        walker.setDexBuilder(builder)
        try { walker.smali_file() } catch (e: Exception) { errors += (e.message ?: e.javaClass.simpleName) }
        if (walker.numberOfSyntaxErrors > 0 || errors.isNotEmpty()) throw SmaliException(errors)
        val mem = MemoryDataStore()
        builder.writeTo(mem)
        val dex = DexBackedDexFile(Opcodes.forApi(api), mem.data)
        return dex.classes.single()
    }

    fun writeDex(classes: Collection<ClassDef>, opcodes: Opcodes, out: File) {
        val pool = DexPool(opcodes)
        for (c in classes) pool.internClass(c)
        out.parentFile?.mkdirs()
        pool.writeTo(FileDataStore(out))
    }

    fun dexBytes(classes: Collection<ClassDef>, opcodes: Opcodes): ByteArray {
        val pool = DexPool(opcodes)
        for (c in classes) pool.internClass(c)
        val mem = MemoryDataStore()
        pool.writeTo(mem)
        return mem.data
    }
}

/** A dex being edited: original classes plus edited smali (assembled on edit, so it is always valid). */
class DexUnit(val name: String, bytes: ByteArray) {
    val dex: DexBackedDexFile = Smali.load(bytes)
    val api: Int = dex.opcodes.api.coerceAtLeast(15)
    val original: Map<String, ClassDef> = dex.classes.associateBy { it.type }
    val edited = LinkedHashMap<String, Pair<String, ClassDef>>()
    val removed = HashSet<String>()

    fun current(type: String): ClassDef? = if (type in removed) null else edited[type]?.second ?: original[type]
    fun types(): List<String> = (original.keys + edited.keys).filter { it !in removed }.distinct()
    fun smali(type: String): String = edited[type]?.first ?: Smali.disassemble(current(type) ?: throw IOException("类不存在：$type"), api)

    /** Assemble [text]; on success the class is replaced (or added if the type changed / is new). */
    fun update(type: String, text: String): String {
        val cls = Smali.assemble(text, api)
        if (cls.type != type) removed += type
        removed -= cls.type
        edited[cls.type] = text to cls
        return cls.type
    }

    val dirty get() = edited.isNotEmpty() || removed.isNotEmpty()

    fun build(out: File) = Smali.writeDex(types().mapNotNull { current(it) }, dex.opcodes, out)
}

/** Where the dex came from: a .dex file, or one or more classesN.dex inside an APK/JAR. */
class DexProject(val source: File, val units: List<DexUnit>, val inArchive: Boolean) {
    /** type → unit that holds it. */
    fun unitOf(type: String): DexUnit? = units.firstOrNull { it.current(type) != null }
    fun allTypes(): List<String> = units.flatMap { it.types() }.distinct().sorted()
    val dirty get() = units.any { it.dirty }

    /** Write changes back. For an archive the edited dex entries are replaced (the APK then needs re-signing). */
    fun save(work: File, backup: Boolean = true, onStep: (String) -> Unit = {}) {
        work.mkdirs()
        if (!inArchive) {
            val u = units.single()
            val tmp = File(work, "out.dex")
            onStep("编译 ${u.name}")
            u.build(tmp)
            val bak = File(source.parentFile, source.name + ".bak")
            if (backup && !bak.exists()) source.copyTo(bak)
            tmp.copyTo(source, overwrite = true)
            tmp.delete()
        } else {
            val adds = ArrayList<ZipAdd>()
            for (u in units.filter { it.dirty }) {
                onStep("编译 ${u.name}")
                val f = File(work, u.name.replace('/', '_'))
                u.build(f)
                adds += ZipAdd(u.name, f, store = false)
            }
            if (adds.isEmpty()) return
            onStep("写回 ${source.name}")
            val tmp = File(source.parentFile, ".${source.name}.yk-dex")
            // Old v1 signature files no longer match after editing; drop them so the APK is clearly "unsigned".
            ZipWriter.rewrite(source, tmp, remove = { isSigFile(it) }, adds = adds)
            val bak = File(source.parentFile, source.name + ".bak")
            if (backup && !bak.exists()) source.copyTo(bak)
            tmp.copyTo(source, overwrite = true); tmp.delete()
            adds.forEach { it.src?.delete() }
        }
        // after saving, edits become the new baseline only in memory; reopen to continue cleanly
    }

    companion object {
        fun isSigFile(n: String): Boolean {
            if (!n.startsWith("META-INF/") || n.count { it == '/' } != 1) return false
            val u = n.uppercase()
            return u == "META-INF/MANIFEST.MF" || u.endsWith(".SF") || u.endsWith(".RSA") || u.endsWith(".DSA") || u.endsWith(".EC")
        }

        fun dexEntries(archive: File): List<String> = ZipIndex.read(archive).entries.map { it.name }
            .filter { Regex("classes\\d*\\.dex").matches(it) }
            .sortedBy { it.removePrefix("classes").removeSuffix(".dex").toIntOrNull() ?: 1 }

        fun open(file: File, entries: List<String>? = null): DexProject {
            val magic = file.inputStream().use { val b = ByteArray(4); it.read(b); b }
            return if (magic[0] == 'd'.code.toByte() && magic[1] == 'e'.code.toByte() && magic[2] == 'x'.code.toByte()) {
                DexProject(file, listOf(DexUnit(file.name, file.readBytes())), false)
            } else {
                val idx = ZipIndex.read(file)
                val names = entries ?: dexEntries(file)
                if (names.isEmpty()) throw IOException("此文件中没有 classes.dex")
                DexProject(file, names.map { DexUnit(it, idx.readBytes(it)) }, true)
            }
        }
    }
}

/** Search hit inside smali text. */
data class Hit(val type: String, val line: Int, val text: String)

object DexSearch {
    fun search(p: DexProject, q: String, regex: Boolean, ignoreCase: Boolean, limit: Int = 500, cancelled: () -> Boolean, progress: (Int, Int) -> Unit): List<Hit> {
        val re = if (regex) Regex(q, if (ignoreCase) setOf(RegexOption.IGNORE_CASE) else emptySet()) else null
        val out = ArrayList<Hit>()
        val types = p.allTypes()
        for ((i, t) in types.withIndex()) {
            if (cancelled() || out.size >= limit) break
            if (i % 50 == 0) progress(i, types.size)
            val u = p.unitOf(t) ?: continue
            val text = try { u.smali(t) } catch (_: Throwable) { continue }
            if (re == null && !text.contains(q, ignoreCase)) continue
            text.lineSequence().forEachIndexed { ln, line ->
                val m = if (re != null) re.containsMatchIn(line) else line.contains(q, ignoreCase)
                if (m && out.size < limit) out += Hit(t, ln + 1, line.trim().take(160))
            }
        }
        return out
    }
}
