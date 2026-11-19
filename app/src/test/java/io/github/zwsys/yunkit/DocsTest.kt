package io.github.zwsys.yunkit

import io.github.zwsys.yunkit.docs.Block
import io.github.zwsys.yunkit.docs.Books
import io.github.zwsys.yunkit.docs.DocModel
import io.github.zwsys.yunkit.docs.Docx
import io.github.zwsys.yunkit.docs.Legacy
import io.github.zwsys.yunkit.docs.Pptx
import io.github.zwsys.yunkit.docs.Sheets
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DocsTest {
    private val dir = File(System.getProperty("docs.dir", "/tmp/ds"))

    private fun dump(m: DocModel): String = buildString {
        fun b(x: Block, ind: String) {
            when (x) {
                is Block.Para -> appendLine("${ind}P h=${x.heading} a=${x.align} bl=${x.bullet} [" + x.runs.joinToString("|") { (if (it.bold) "*" else "") + it.text } + "]")
                is Block.Table -> { appendLine("${ind}TABLE ${x.rows.size}x${x.rows.firstOrNull()?.size}"); x.rows.forEach { r -> r.forEach { c -> c.forEach { b(it, "$ind    ") } ; appendLine("$ind  --") } } }
                is Block.Image -> appendLine("${ind}IMG ${x.load()?.size} ${x.widthPt}x${x.heightPt}")
                Block.PageBreak -> appendLine("${ind}PAGEBREAK")
            }
        }
        m.blocks.forEach { b(it, "") }
    }

    @Test fun docs() {
        if (!dir.isDirectory) return
        val out = StringBuilder()
        File(dir, "a.docx").takeIf { it.exists() }?.let { out.appendLine("== docx"); out.append(dump(Docx.read(it))) }
        File(dir, "a.odt").takeIf { it.exists() }?.let { out.appendLine("== odt"); out.append(dump(Legacy.odt(it))) }
        File(dir, "a.rtf").takeIf { it.exists() }?.let { out.appendLine("== rtf"); out.append(dump(Legacy.rtf(it))) }
        dir.listFiles { f -> f.extension == "doc" }!!.forEach { out.appendLine("== ${it.name}"); out.append(dump(Legacy.doc(it)).take(3000)) }
        dir.listFiles { f -> f.extension == "ppt" }!!.forEach { out.appendLine("== ${it.name}"); Legacy.ppt(it).forEachIndexed { i, s -> out.appendLine("slide $i: $s") } }
        File(dir, "a.pptx").takeIf { it.exists() }?.let { val d = Pptx.read(it); out.appendLine("== pptx ${d.cx}x${d.cy}"); d.slides.forEach { s -> out.appendLine("slide bg=${s.bg}"); s.shapes.forEach { sh -> out.appendLine("  ${sh.x},${sh.y} ${sh.w}x${sh.h} title=${sh.isTitle} img=${sh.image?.invoke()?.size} " + sh.paras.joinToString(" / ") { p -> p.runs.joinToString("") { r -> r.text } }) } } }
        File(dir, "a.xlsx").takeIf { it.exists() }?.let { Sheets.xlsx(it).forEach { s -> out.appendLine("== sheet ${s.name}: ${s.rows}") } }
        File(dir, "a.epub").takeIf { it.exists() }?.let { val b = Books.epub(it); out.appendLine("== epub ${b.title}"); b.chapters.forEach { c -> out.appendLine("  ${c.title}: ${c.paragraphs}") } }
        val novel = "简介\n这是一本书\n第一章 开始\n　　他醒了。\n\n　　天亮了。\n第二章 继续\n内容二\n番外 一\n番外内容"
        Books.txt(novel, "小说").chapters.forEach { out.appendLine("txt ${it.title}: ${it.paragraphs}") }
        File("/tmp/docs-test.txt").writeText(out.toString())
        assertTrue(out.isNotEmpty())
    }
}
