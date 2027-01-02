package io.github.zwsys.yunkit

import io.github.zwsys.yunkit.apk.ApkEdit
import io.github.zwsys.yunkit.apk.ApkMore
import io.github.zwsys.yunkit.apps.Trackers
import io.github.zwsys.yunkit.dex.DexProject
import io.github.zwsys.yunkit.dex.DexTools
import io.github.zwsys.yunkit.dex.Smali
import io.github.zwsys.yunkit.fs.Crypto
import io.github.zwsys.yunkit.fs.ZipIndex
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File

/** 1.5.0 engines: file encryption, Dex tools, AXml / ARSC helpers, key generation, tracker scan. */
class V15Test {
    companion object {
        @BeforeClass @JvmStatic fun parser() { ApkEdit.XmlParsers.factory = { org.kxml2.io.KXmlParser() } }
    }
    private val dir = File(System.getProperty("yk.testdir") ?: "/tmp/yktest")
    private val apk = File(dir, "in.apk")
    private fun need() = assumeTrue("test inputs missing in $dir", apk.exists())
    private fun out(name: String) = File(dir, "out15").apply { mkdirs() }.let { File(it, name) }.also { it.deleteRecursively() }

    @Test fun cryptoRoundTrip() {
        for (size in listOf(0, 5, (1 shl 20), (1 shl 20) + 1, 3 * (1 shl 20) + 77)) {
            val data = ByteArray(size) { (it * 31 + 7).toByte() }
            val enc = ByteArrayOutputStream(); Crypto.encrypt(ByteArrayInputStream(data), enc, "密码123".toCharArray())
            val dec = ByteArrayOutputStream(); Crypto.decrypt(java.io.BufferedInputStream(ByteArrayInputStream(enc.toByteArray())), dec, "密码123".toCharArray())
            assertArrayEquals("size $size", data, dec.toByteArray())
            try { Crypto.decrypt(java.io.BufferedInputStream(ByteArrayInputStream(enc.toByteArray())), ByteArrayOutputStream(), "wrong".toCharArray()); fail("wrong password accepted") } catch (_: Crypto.WrongPassword) {}
            if (size > (1 shl 20)) {
                // drop the last chunk: must be detected as truncated
                val b = enc.toByteArray(); val cut = b.copyOf(b.size - (size % (1 shl 20)).let { if (it == 0) (1 shl 20) else it } - 16 - 4)
                try { Crypto.decrypt(java.io.BufferedInputStream(ByteArrayInputStream(cut)), ByteArrayOutputStream(), "密码123".toCharArray()); fail("truncation not detected") } catch (_: java.io.IOException) {}
            }
        }
        println("crypto OK")
    }

    @Test fun dexRepairAndRepartition() {
        need()
        val before = DexProject.open(apk).allTypes().size
        val r = out("repaired.apk"); val rep = DexTools.repair(apk, r, out("w1")) {}
        println("repair: " + rep.lines.joinToString(" | "))
        assertEquals(before, DexProject.open(r).allTypes().size)
        val s = out("split4.apk"); DexTools.repartition(apk, s, out("w2"), 4) {}
        val p = DexProject.open(s)
        println("split4: ${p.units.map { it.name }}")
        assertEquals(4, p.units.size); assertEquals(before, p.allTypes().size)
        val m = out("merged.apk"); DexTools.repartition(s, m, out("w3"), 0) {}
        val pm = DexProject.open(m)
        println("merged: ${pm.units.map { it.name }}")
        assertEquals(before, pm.allTypes().size)
        assertTrue(pm.units.size <= p.units.size)
    }

    @Test fun deobfuscate() {
        need()
        assertTrue(DexTools.isWeird("oO0oO0")); assertTrue(DexTools.isWeird("a\u200Bb")); assertTrue(!DexTools.isWeird("1"))
        assertTrue(!DexTools.isWeird("MainActivity")); assertTrue(!DexTools.isWeird("<init>")); assertTrue(!DexTools.isWeird("a"))
        // build a dex with weird names by renaming via smali text
        val p = DexProject.open(apk)
        val t = p.allTypes().first { it.startsWith("L") && !it.contains("$") && p.unitOf(it)!!.smali(it).contains(".field") }
        val sm = p.unitOf(t)!!.smali(t)
        val weirdType = t.substringBeforeLast('/') + "/OO0O0O;"
        val u = p.unitOf(t)!!
        u.update(t, sm.replace(t, weirdType))
        val tmp = out("weird.apk"); apk.copyTo(tmp, true)
        DexProject(tmp, p.units, true).save(out("w4"), backup = false)
        val o = out("deobf.apk")
        val rep = DexTools.deobfuscate(tmp, o, out("w5")) {}
        println("deobf: " + rep.lines.joinToString(" | "))
        val after = DexProject.open(o).allTypes()
        assertTrue(after.none { it == weirdType })
        assertEquals(DexProject.open(tmp).allTypes().size, after.size)
    }

    @Test fun flowChart() {
        need()
        val p = DexProject.open(apk)
        val t = p.allTypes().first { p.unitOf(it)!!.smali(it).contains("if-") }
        val sm = p.unitOf(t)!!.smali(t)
        val m = DexTools.methods(sm).first { it.second.contains("if-") }
        val blocks = DexTools.flow(m.second)
        println("flow ${m.first}: ${blocks.size} blocks, edges ${blocks.sumOf { it.next.size }}")
        assertTrue(blocks.size >= 2)
        assertTrue(blocks.any { b -> b.next.any { it.second == "条件成立" } })
    }

    @Test fun xmlAndArsc() {
        need()
        val xs = ApkMore.xmlEntries(apk)
        println("xml entries: ${xs.size}")
        assertTrue("AndroidManifest.xml" in xs)
        val hits = ApkMore.searchXml(apk, "android", 0, false, {})
        assertTrue(hits.isNotEmpty())
        val res = ApkMore.resAll(apk)
        println("res rows: ${res.size}")
        assertTrue(res.isNotEmpty())
        val d = ApkMore.arscDiff(apk, apk)
        assertEquals(0, d.added.size + d.removed.size + d.changed.size)
        // edit a res xml round trip
        val x = xs.firstOrNull { it.startsWith("res/") }
        if (x != null) {
            val text = ApkEdit.xmlEntry(apk, x)
            val o = out("xml.apk")
            ApkMore.saveXml(apk, o, x, text)
            assertTrue(ZipIndex.read(o).entries.any { it.name == x })
            println("xml saved: $x")
        }
    }

    @Test fun keygen() {
        val f = out("k.p12")
        ApkMore.generateKeystore(f, "key0", "secret1".toCharArray(), "CN=Test, O=YunKit", 30, 2048)
        val ks = java.security.KeyStore.getInstance("PKCS12"); f.inputStream().use { ks.load(it, "secret1".toCharArray()) }
        assertTrue(ks.isKeyEntry("key0"))
        println("keygen OK: " + (ks.getCertificate("key0") as java.security.cert.X509Certificate).subjectX500Principal)
    }

    @Test fun trackers() {
        need()
        val r = Trackers.scan(listOf(apk))
        println("trackers: ${r.trackers.map { it.sig.name }} frameworks=${r.frameworks} classes=${r.classCount}")
        assertTrue(r.classCount > 0)
        assertTrue("Kotlin" in r.frameworks || "Jetpack Compose" in r.frameworks)
    }
}
