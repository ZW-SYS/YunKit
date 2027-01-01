package io.github.zwsys.yunkit

import io.github.zwsys.yunkit.apk.ApkEdit
import io.github.zwsys.yunkit.apk.ApkSign
import io.github.zwsys.yunkit.apk.Keys
import io.github.zwsys.yunkit.dex.DexProject
import io.github.zwsys.yunkit.dex.ToastInject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** 1.1.0 APK function menu engines (ARSCLib / APKEditor + smali toast injection), on a real APK. */
class ApkEditTest {
    companion object {
        @BeforeClass @JvmStatic fun parser() { ApkEdit.XmlParsers.factory = { org.kxml2.io.KXmlParser() } }
    }
    private val dir = File(System.getProperty("yk.testdir") ?: "/tmp/yktest")
    private val apk = File(dir, "in.apk")
    private fun need() = assumeTrue("test inputs missing in $dir", apk.exists())
    private fun out(name: String) = File(dir, "out").apply { mkdirs() }.let { File(it, name) }.also { it.deleteRecursively() }

    @Test fun quickEditAndClone() {
        need()
        val b = ApkEdit.basic(apk)
        println("basic: $b")
        assertTrue(b.packageName.isNotEmpty())
        val e = out("edited.apk")
        ApkEdit.quickEdit(apk, e, ApkEdit.Edit(label = "云匣测试", versionName = "9.9.9", versionCode = 999, debuggable = true))
        val b2 = ApkEdit.basic(e)
        assertEquals("9.9.9", b2.versionName); assertEquals(999, b2.versionCode); assertTrue(b2.debuggable)
        assertEquals("云匣测试", b2.label)
        assertEquals(b.packageName, b2.packageName)
        val c = out("clone.apk")
        ApkEdit.clone(apk, c, b.packageName + ".clone", "分身")
        val b3 = ApkEdit.basic(c)
        assertEquals(b.packageName + ".clone", b3.packageName)
        assertEquals("分身", b3.label)
        // the launcher activity keeps its real (old-package) class name
        assertEquals(b.mainActivity, b3.mainActivity)
        // sign the clone so the SDK tools can check it (test-engines.sh runs aapt2 / apksigner on it)
        ApkSign.sign(c, out("clone-signed.apk"), Keys.defaultKey(File(dir, "keys")), ApkSign.Options(true, true, true))
        assertTrue(ApkSign.verify(File(dir, "out/clone-signed.apk")).ok)
    }

    @Test fun componentsAndManifest() {
        need()
        val cs = ApkEdit.components(apk)
        println("components: ${cs.size}; " + cs.take(3))
        assertTrue(cs.any { "android.intent.action.MAIN" in it.actions })
        val xml = ApkEdit.manifestXml(apk)
        assertTrue(xml.contains("<manifest")); assertTrue(xml.contains("@mipmap/") || xml.contains("@drawable/") || xml.contains("@string/"))
        val edited = xml.replace("<application", "<uses-permission android:name=\"android.permission.VIBRATE\" />\n  <application")
        val o = out("manifest.apk")
        ApkEdit.saveManifest(apk, o, edited)
        assertTrue("android.permission.VIBRATE" in ApkEdit.permissions(o))
        // broken XML must throw and not write
        val bad = out("bad.apk")
        try { ApkEdit.saveManifest(apk, bad, "<manifest><oops"); throw AssertionError("should fail") } catch (e: java.io.IOException) { println("bad xml -> ${e.message}") }
        assertFalse(bad.exists())
    }

    @Test fun translationMode() {
        need()
        val list = ApkEdit.strings(apk, "ja")
        println("strings: ${list.size}, locales: ${ApkEdit.stringLocales(apk).take(8)}")
        assertTrue(list.isNotEmpty())
        val target = list.first()
        val o = out("translated.apk")
        ApkEdit.saveStrings(apk, o, "ja", mapOf(target.id to "テスト翻訳"))
        val again = ApkEdit.strings(o, "ja").first { it.id == target.id }
        assertEquals("テスト翻訳", again.translated)
        assertEquals(target.base, again.base)
        assertTrue("ja" in ApkEdit.stringLocales(o))
    }

    @Test fun antiSplitAndApktool() {
        need()
        val apks = out("bundle.apks")
        ZipOutputStream(apks.outputStream()).use { z -> z.putNextEntry(ZipEntry("base.apk")); apk.inputStream().use { it.copyTo(z) }; z.closeEntry() }
        val merged = out("merged.apk")
        val log = ArrayList<String>()
        ApkEdit.antiSplit(apks, merged) { log += it }
        assertTrue(merged.length() > 0); assertTrue(log.any { it.contains("Saved") || it.contains("Merging") })
        assertEquals(ApkEdit.basic(apk).packageName, ApkEdit.basic(merged).packageName)

        val src = out("src")
        ApkEdit.decompile(apk, src) {}
        assertTrue(ApkEdit.isDecompiledDir(src))
        // edit one smali file so the build really reassembles dex
        val sm = src.walkTopDown().first { it.isFile && it.name.endsWith(".smali") }
        sm.writeText(sm.readText().replaceFirst(".source", "# edited by test\n.source"))
        val rebuilt = out("rebuilt.apk")
        ApkEdit.build(src, rebuilt) {}
        assertEquals(ApkEdit.basic(apk).packageName, ApkEdit.basic(rebuilt).packageName)
        assertEquals(ApkEdit.basic(apk).dexCount, ApkEdit.basic(rebuilt).dexCount)
    }

    @Test fun toastInjection() {
        need()
        val act = ApkEdit.basic(apk).mainActivity
        assertNotNull(act)
        val o = out("toast.apk")
        ToastInject.apply(apk, o, act!!, "你好 \"YunKit\"\n第二行", long = true, remove = false) {}
        val p = DexProject.open(o)
        val type = ToastInject.classType(act)
        val smali = p.unitOf(type)!!.smali(type)
        assertTrue(smali.contains("${ToastInject.HOOK}->show"))
        val hook = p.unitOf(ToastInject.HOOK)!!.smali(ToastInject.HOOK)
        assertTrue(hook.contains("Landroid/widget/Toast;->makeText"))
        println(hook.lines().first { it.contains("const-string") })
        // injecting twice keeps a single call
        val o2 = out("toast2.apk")
        ToastInject.apply(o, o2, act, "again", long = false, remove = false) {}
        val s2 = DexProject.open(o2).let { it.unitOf(type)!!.smali(type) }
        assertEquals(1, Regex(Regex.escape("${ToastInject.HOOK}->show")).findAll(s2).count())
        // and it can be removed again
        val o3 = out("notoast.apk")
        ToastInject.apply(o2, o3, act, "", long = false, remove = true) {}
        val p3 = DexProject.open(o3)
        assertFalse(p3.unitOf(type)!!.smali(type).contains(ToastInject.HOOK))
        assertTrue(p3.unitOf(ToastInject.HOOK) == null)
        // no-onCreate path
        val synthetic = ".class public Lx/A;\n.super Landroid/app/Activity;\n"
        assertTrue(ToastInject.patchActivity(synthetic).contains("invoke-super {p0, p1}, Landroid/app/Activity;->onCreate"))
    }
}
