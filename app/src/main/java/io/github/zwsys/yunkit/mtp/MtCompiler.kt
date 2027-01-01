package io.github.zwsys.yunkit.mtp

import io.github.zwsys.yunkit.YunKitApp
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.PrintStream
import java.io.PrintWriter
import java.io.StringWriter

/**
 * v2 插件：把包里的 Java 源码在手机上编译成 dex。
 * ECJ（Eclipse Java 编译器）→ .class，dx → classes.dex。编译用的类路径在 assets/mtp/：
 * boot.jar（Java / Android 公开 API 桩）、v2api.jar、annotations.jar、okhttp.jar、okio.jar，再加插件自己 libs/ 里的 jar。
 */
object MtCompiler {
    private val dir get() = File(YunKitApp.app.filesDir, "mtp-sdk").apply { mkdirs() }

    /** Copies an asset to a private file once per app version. */
    fun asset(name: String): File {
        val v = YunKitApp.app.packageManager.getPackageInfo(YunKitApp.app.packageName, 0).let { it.longVersionCode }
        val f = File(dir, "$v-$name")
        if (!f.exists()) {
            dir.listFiles()?.filter { it.name.endsWith("-$name") }?.forEach { it.delete() }
            val tmp = File(dir, "$name.tmp")
            YunKitApp.app.assets.open("mtp/$name").use { i -> tmp.outputStream().use { i.copyTo(it) } }
            tmp.renameTo(f)
        }
        if (name.endsWith(".dex")) f.setReadOnly()
        return f
    }

    fun compileV2(stage: File, step: (String) -> Unit) {
        val src = File(stage, "src")
        val sources = src.walkTopDown().filter { it.isFile && it.name.endsWith(".java") }.toList()
        if (sources.isEmpty()) throw IOException("v2 插件里没有 src/*.java 源码")
        val libs = File(stage, "libs").listFiles()?.filter { it.name.endsWith(".jar") }.orEmpty()
        val classes = File(stage, ".classes").apply { deleteRecursively(); mkdirs() }

        step("编译 ${sources.size} 个 Java 文件")
        val cp = (listOf("v2api.jar", "annotations.jar", "okhttp.jar", "okio.jar").map { asset(it) } + libs).joinToString(File.pathSeparator) { it.path }
        val args = arrayListOf("-1.8", "-nowarn", "-encoding", "UTF-8", "-proceedOnError:false", "-preserveAllLocals",
            "-bootclasspath", asset("boot.jar").path, "-classpath", cp, "-d", classes.path)
        args += sources.map { it.path }
        val out = StringWriter(); val err = StringWriter()
        val ok = org.eclipse.jdt.internal.compiler.batch.Main(PrintWriter(out), PrintWriter(err), false, null, null).compile(args.toTypedArray())
        if (!ok) throw IOException("编译失败：\n" + (err.toString() + out.toString()).lines().filter { it.isNotBlank() }.take(40).joinToString("\n"))

        step("转换为 dex")
        val dexOut = File(stage, "classes.dex")
        val bo = ByteArrayOutputStream()
        val ctx = com.android.dx.command.dexer.DxContext(PrintStream(bo), PrintStream(bo))
        val a = com.android.dx.command.dexer.Main.Arguments(ctx)
        a.parseFlags((listOf("--output=" + dexOut.path, "--min-sdk-version=26", classes.path) + libs.map { it.path }).toTypedArray())
        val rc = com.android.dx.command.dexer.Main(ctx).runDx(a)
        classes.deleteRecursively()
        if (rc != 0 || !dexOut.exists()) throw IOException("dex 转换失败：\n" + bo.toString().take(3000))
    }
}
