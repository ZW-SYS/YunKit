package io.github.zwsys.yunkit.dex

import java.io.File
import java.io.IOException

/**
 * 注入 Toast：the launcher Activity shows a short message when it starts (handy to mark a modded /
 * test build). Adds one tiny class and one call in onCreate via smali — nothing else is touched.
 */
object ToastInject {
    const val HOOK = "Lyunkit/ToastHook;"
    private const val CALL = "invoke-static/range {p0 .. p0}, $HOOK->show(Landroid/content/Context;)V"

    fun classType(className: String) = "L" + className.replace('.', '/') + ";"

    /** Smali string literal with everything outside printable ASCII escaped. */
    fun smaliString(s: String): String = buildString {
        append('"')
        for (c in s) when {
            c == '\\' -> append("\\\\")
            c == '"' -> append("\\\"")
            c == '\n' -> append("\\n")
            c.code in 0x20..0x7e -> append(c)
            else -> append("\\u%04x".format(c.code))
        }
        append('"')
    }

    private fun hookClass(msg: String, long: Boolean) = """
.class public final $HOOK
.super Ljava/lang/Object;

.method public static show(Landroid/content/Context;)V
    .registers 3
    const-string v0, ${smaliString(msg)}
    const/4 v1, ${if (long) "0x1" else "0x0"}
    invoke-static {p0, v0, v1}, Landroid/widget/Toast;->makeText(Landroid/content/Context;Ljava/lang/CharSequence;I)Landroid/widget/Toast;
    move-result-object v0
    invoke-virtual {v0}, Landroid/widget/Toast;->show()V
    return-void
.end method
""".trimStart()

    /** Inserts the call into onCreate(Bundle) of [smali]; adds an onCreate if the class has none. */
    fun patchActivity(smali: String): String {
        if (smali.contains("$HOOK->show")) return smali
        val lines = smali.lines().toMutableList()
        val start = lines.indexOfFirst { it.trimStart().startsWith(".method") && it.contains(" onCreate(Landroid/os/Bundle;)V") && !it.contains(" static ") && !it.contains(" abstract ") }
        if (start >= 0) {
            val end = (start until lines.size).first { lines[it].trim() == ".end method" }
            val sup = (start until end).firstOrNull { lines[it].trim().startsWith("invoke-super") && lines[it].contains("->onCreate(Landroid/os/Bundle;)V") }
            val at = if (sup != null) sup + 1 else (start until end).firstOrNull { lines[it].trim().startsWith(".registers") || lines[it].trim().startsWith(".locals") }?.plus(1) ?: (start + 1)
            lines.add(at, "")
            lines.add(at + 1, "    $CALL")
            return lines.joinToString("\n")
        }
        val superType = lines.firstOrNull { it.startsWith(".super ") }?.removePrefix(".super ")?.trim() ?: throw IOException("无法确定父类")
        val method = """

.method protected onCreate(Landroid/os/Bundle;)V
    .registers 2
    invoke-super {p0, p1}, $superType->onCreate(Landroid/os/Bundle;)V
    $CALL
    return-void
.end method
"""
        return smali.trimEnd() + method
    }

    fun unpatchActivity(smali: String): String = smali.lines().filterNot { it.trim() == CALL }.joinToString("\n")

    /** Copies [input] to [out] and injects (or, with [remove], strips) the toast in [activity]. */
    fun apply(input: File, out: File, activity: String, msg: String, long: Boolean, remove: Boolean, onStep: (String) -> Unit) {
        if (out.canonicalPath != input.canonicalPath) input.copyTo(out, overwrite = true)
        val p = DexProject.open(out)
        val type = classType(activity)
        val u = p.unitOf(type) ?: throw IOException("dex 里找不到启动 Activity：$activity\n（可能是加固 / 动态加载的应用）")
        onStep("反汇编 $activity")
        val src = u.smali(type)
        if (remove) {
            if (!src.contains("$HOOK->show")) throw IOException("此 APK 没有云匣注入的 Toast")
            u.update(type, unpatchActivity(src))
            p.unitOf(HOOK)?.removed?.add(HOOK)
        } else {
            u.update(type, patchActivity(src))
            val hu = p.unitOf(HOOK) ?: u
            hu.update(HOOK, hookClass(msg, long))
        }
        p.save(File(out.parentFile, ".yk-inject-work"), backup = false, onStep = onStep)
        File(out.parentFile, ".yk-inject-work").deleteRecursively()
    }
}
