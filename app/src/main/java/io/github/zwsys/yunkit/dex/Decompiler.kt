package io.github.zwsys.yunkit.dex

import jadx.api.JadxArgs
import jadx.api.JadxDecompiler
import jadx.api.plugins.JadxPlugin
import jadx.api.plugins.loader.JadxPluginLoader
import jadx.plugins.input.dex.DexInputPlugin
import java.io.File

/**
 * Read-only Smali→Java view through jadx-core.
 *
 * To stay light on a phone we never hand jadx the whole APK: the class (with its inner/anonymous
 * classes) is packed into a tiny in-memory dex and only that is decompiled. References to other
 * classes still resolve by name, they just are not analysed — fine for reading one class.
 */
object Decompiler {
    @Suppress("UNUSED_PARAMETER")
    fun decompile(p: DexProject, type: String, work: File): String {
        val u = p.unitOf(type) ?: return "// 类不存在：$type"
        val outer = type.removeSuffix(";")
        val related = u.types().filter { it == type || it.startsWith("$outer$") }
        val bytes = Smali.dexBytes(related.mapNotNull { u.current(it) }, u.dex.opcodes)
        // Feed the bytes straight to jadx's dex loader: no temp file, no jadx-zip code path
        // (jadx-zip uses Inflater/InputStream APIs that only exist on newer Android versions).
        val plugin = DexInputPlugin()
        val args = JadxArgs().apply {
            setSkipResources(true)
            setThreadsCount(1)
            setShowInconsistentCode(true)
            setDebugInfo(true)
            setPluginLoader(object : JadxPluginLoader {
                override fun load(): List<JadxPlugin> = listOf(plugin)
                override fun close() {}
            })
        }
        JadxDecompiler(args).use { jadx ->
            jadx.addCustomCodeLoader(plugin.loadDex(bytes, outer.substringAfterLast('/') + ".dex"))
            jadx.load()
            val name = outer.removePrefix("L").replace('/', '.')
            val cls = jadx.searchJavaClassByOrigFullName(name)
                ?: jadx.classes.firstOrNull()
                ?: return "// jadx 未能加载此类"
            return cls.code.lineSequence().filterNot { it.startsWith("/* JADX INFO: loaded from:") }.joinToString("\n")
        }
    }
}
