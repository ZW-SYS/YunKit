package io.github.zwsys.yunkit

import io.github.zwsys.yunkit.apk.ApkSign
import io.github.zwsys.yunkit.apk.Axml
import io.github.zwsys.yunkit.apk.Keys
import io.github.zwsys.yunkit.dex.Decompiler
import io.github.zwsys.yunkit.dex.DexProject
import io.github.zwsys.yunkit.dex.DexSearch
import io.github.zwsys.yunkit.dex.Smali
import io.github.zwsys.yunkit.dex.SmaliException
import io.github.zwsys.yunkit.fs.Loc
import io.github.zwsys.yunkit.fs.Vfs
import io.github.zwsys.yunkit.fs.ZipAdd
import io.github.zwsys.yunkit.fs.ZipIndex
import io.github.zwsys.yunkit.fs.ZipWriter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.zip.ZipFile

/**
 * Host-side checks of the on-device engines (no Android framework involved).
 * Inputs are prepared by scripts/test-engines.sh in /tmp/yktest; tests are skipped if absent.
 */
class EngineTest {
    private val dir = File(System.getProperty("yk.testdir") ?: "/tmp/yktest")
    private val apk = File(dir, "in.apk")

    private fun need() = assumeTrue("test inputs missing in $dir", apk.exists())
    private fun out(name: String) = File(dir, "out").apply { mkdirs() }.let { File(it, name) }.also { it.delete() }

    private fun sameContent(a: File, b: File) {
        ZipFile(a).use { za -> ZipFile(b).use { zb ->
            val na = za.entries().toList().map { it.name }.filter { !DexProject.isSigFile(it) }.sorted()
            val nb = zb.entries().toList().map { it.name }.filter { !DexProject.isSigFile(it) }.sorted()
            assertEquals(na, nb)
            for (n in na) assertEquals(n, za.getEntry(n).crc, zb.getEntry(n).crc)
        } }
    }

    @Test fun zipRewriteAndAlign() {
        need()
        // Misalign deliberately: add a STORED entry that shifts everything after it, then align.
        val shifted = out("shifted.apk")
        val pad = File(dir, "pad.bin").apply { writeBytes(ByteArray(3) { 7 }) }
        ZipWriter.rewrite(apk, shifted, adds = listOf(ZipAdd("aaa/pad.bin", pad, store = true)), align = 0)
        val aligned = out("aligned.apk")
        ZipWriter.align(shifted, aligned)
        assertTrue(ZipWriter.checkAlign(aligned).isEmpty())
        ZipFile(aligned).use { z -> assertEquals(3, z.getInputStream(z.getEntry("aaa/pad.bin")).readBytes().size) }
        val stripped = out("stripped.apk")
        ZipWriter.rewrite(aligned, stripped, remove = { it == "aaa/pad.bin" })
        sameContent(apk, stripped)
    }

    @Test fun vfsAddRenameDelete() {
        need()
        val z = out("vfs.zip")
        apk.copyTo(z, true)
        val loc = Loc.InZip(z, "", Loc.Local(dir))
        val d = File(dir, "folder").apply { mkdirs(); File(this, "a.txt").writeText("hello 云匣") }
        Vfs.addToZip(loc, listOf(d)) {}
        assertEquals("hello 云匣", String(ZipIndex.read(z).readBytes("folder/a.txt")))
        val node = Vfs.listZip(ZipIndex.read(z), "").first { it.name == "folder" }
        Vfs.renameInZip(loc, node, "renamed")
        assertTrue(ZipIndex.read(z).byName.containsKey("renamed/a.txt"))
        Vfs.deleteInZip(loc, Vfs.listZip(ZipIndex.read(z), "").filter { it.name == "renamed" })
        assertTrue(ZipIndex.read(z).entries.none { it.name.startsWith("renamed") })
        val x = File(dir, "extract").apply { deleteRecursively() }
        Vfs.extract(loc, Vfs.listZip(ZipIndex.read(z), "").filter { it.name == "AndroidManifest.xml" }, x) {}
        assertTrue(File(x, "AndroidManifest.xml").length() > 0)
    }

    @Test fun manifestDecode() {
        need()
        val xml = Axml.decode(ZipIndex.read(apk).readBytes("AndroidManifest.xml"))
        assertTrue(xml, xml.contains("package=\"io.github.zwsys.yunhub\""))
        assertTrue(xml.contains("android.intent.action.MAIN"))
        File(dir, "out/Manifest.xml").writeText(xml)
    }

    @Test fun smaliRoundTripAndSave() {
        need()
        val work = out("dex.apk"); apk.copyTo(work, true)
        val p = DexProject.open(work)
        val types = p.allTypes()
        assertTrue(types.size > 100)
        val t = types.first { it.startsWith("Lio/github/zwsys/yunhub/MainActivity") }
        val u = p.unitOf(t)!!
        val text = u.smali(t)
        assertTrue(text, text.contains(".class"))
        // Edit: add a static field (smali allows .field anywhere at class level).
        val edited = text + "\n.field public static yunkitMarker:Ljava/lang/String;\n"
        u.update(t, edited)
        assertTrue(p.dirty)
        // A syntax error must be reported, not crash.
        try { u.update(t, text.replace(".method", ".methxd")); throw AssertionError("expected failure") } catch (e: SmaliException) { assertTrue(e.errors.isNotEmpty()) }
        // the failed update must not have replaced the good edit
        assertTrue(u.smali(t).contains("yunkitMarker"))
        p.save(File(dir, "out/dexwork"))
        val again = DexProject.open(work)
        val t2 = again.unitOf(t)!!.smali(t)
        assertTrue(t2.contains("yunkitMarker"))
        assertEquals(types.size, again.allTypes().size)
        // whole-dex search
        val hits = DexSearch.search(again, "yunkitMarker", false, true, 10, { false }) { _, _ -> }
        assertTrue(hits.isNotEmpty())
        // Smali of every class re-assembles (sample)
        types.shuffled(java.util.Random(1)).take(200).forEach { ty ->
            val s = again.unitOf(ty)!!.smali(ty)
            assertEquals(ty, Smali.assemble(s, again.unitOf(ty)!!.api).type)
        }
    }

    @Test fun jadxDecompile() {
        need()
        val p = DexProject.open(apk)
        val t = p.allTypes().first { it.startsWith("Lio/github/zwsys/yunhub/MainActivity") }
        val java = Decompiler.decompile(p, t, File(dir, "out/jadx"))
        File(dir, "out/MainActivity.java").writeText(java)
        assertTrue(java, java.contains("class MainActivity"))
    }

    @Test fun signWithAllKeys() {
        need()
        val defaultKey = Keys.defaultKey(File(dir, "out/keys"))
        val jks = Keys.load(File(dir, "t.jks"), "storepw1", "mykey", "keypw12")
        val p12 = Keys.load(File(dir, "t.p12"), "p12pw12", "", "")
        assertEquals(listOf("mykey"), Keys.aliases(File(dir, "t.jks"), "storepw1"))
        try { Keys.load(File(dir, "t.jks"), "wrong", "mykey", "keypw12"); throw AssertionError() } catch (e: java.io.IOException) { assertTrue(e.message!!.contains("密码")) }
        for ((name, k) in listOf("default" to defaultKey, "jks" to jks, "p12" to p12)) {
            val o = out("signed-$name.apk")
            ApkSign.sign(apk, o, k)
            val v = ApkSign.verify(o)
            assertTrue("$name: ${v.errors}", v.ok)
            println("$name schemes: ${v.schemes}")
            assertTrue(v.schemes.toString(), v.schemes.containsAll(listOf("V2", "V3")))
            assertTrue(ZipWriter.checkAlign(o).isEmpty())
        }
        println(Keys.describe(defaultKey.certs[0]))
    }
}
