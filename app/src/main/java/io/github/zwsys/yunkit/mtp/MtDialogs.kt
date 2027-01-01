package io.github.zwsys.yunkit.mtp

import android.app.AlertDialog
import android.content.DialogInterface
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.PopupMenu
import bin.mt.plugin.api.drawable.MaterialIcons
import bin.mt.plugin.api.drawable.VectorDrawableLoader
import bin.mt.plugin.api.regex.Regex as MtRegex
import bin.mt.plugin.api.util.ServiceLoader
import io.github.zwsys.yunkit.YunKitApp
import java.lang.reflect.Method

object MtDialogs {
    fun builder(ui: MtUi): Any {
        val ifc = Class.forName("bin.mt.plugin.api.ui.dialog.PluginDialog\$Builder")
        var title: CharSequence? = null; var message: CharSequence? = null; var view: Any? = null; var cancelable = true
        val buttons = arrayOfNulls<Pair<CharSequence?, Any?>>(3)   // positive, negative, neutral
        var items: Triple<String, Array<*>, Any?>? = null; var checked: Any? = null; var listener: Any? = null
        val listeners = HashMap<String, Any?>()
        lateinit var self: Any
        fun create(): Any {
            val d = Dlg(ui)
            MtMain.run {
                val b = AlertDialog.Builder(ui.themed).setTitle(title).setCancelable(cancelable)
                if (message != null) b.setMessage(message)
                ui.hostView(view)?.let { b.setView(it) }
                items?.let { (kind, arr, l) ->
                    val cs = arr.map { it as CharSequence? }.toTypedArray()
                    when (kind) {
                        "items" -> b.setItems(cs) { _, w -> l?.let { MtReflect.call(it, "onClick", d.proxy, w) } }
                        "single" -> b.setSingleChoiceItems(cs, checked as Int) { _, w -> l?.let { MtReflect.call(it, "onClick", d.proxy, w) } }
                        "multi" -> b.setMultiChoiceItems(cs, checked as BooleanArray?) { _, w, c -> l?.let { MtReflect.call(it, "onClick", d.proxy, w, c) } }
                    }
                }
                d.dialog = b.create()
                buttons.forEachIndexed { i, pair -> pair?.let { d.setButton(i, it.first, it.second) } }
                listeners.forEach { (k, l) -> d.setListener(k, l) }
            }
            return d.proxy
        }
        self = MtReflect.proxy(ifc) { p, m, a ->
            val o = MtReflect.objectMethod(p, m, a) { "PluginDialog.Builder" }
            if (o !== MtReflect.NO) return@proxy o
            when (m.name) {
                "setTitle" -> { title = a[0] as CharSequence?; p }
                "setMessage" -> { message = a[0] as CharSequence?; p }
                "setView" -> { view = a[0]; p }
                "setCancelable" -> { cancelable = a[0] as Boolean; p }
                "setPositiveButton" -> { buttons[0] = a[0] as CharSequence? to a[1]; p }
                "setNegativeButton" -> { buttons[1] = a[0] as CharSequence? to a[1]; p }
                "setNeutralButton" -> { buttons[2] = a[0] as CharSequence? to a[1]; p }
                "setItems" -> { items = Triple("items", a[0] as Array<*>, a[1]); p }
                "setSingleChoiceItems" -> { items = Triple("single", a[0] as Array<*>, a[2]); checked = a[1]; p }
                "setMultiChoiceItems" -> { items = Triple("multi", a[0] as Array<*>, a[2]); checked = a[1]; p }
                "setOnShowListener", "setOnDismissListener", "setOnCancelListener", "setOnKeyListener" -> { listeners[m.name] = a[0]; p }
                "create" -> create()
                "show" -> (create()).also { d -> MtMain.run { MtReflect.call(d, "show") } }
                else -> MtReflect.default(m, p)
            }
        }
        return self
    }

    /** A live dialog; [proxy] is what the plugin holds. Buttons keep the dialog open only when the plugin's listener asks for it (MT closes on click). */
    class Dlg(val ui: MtUi) {
        var dialog: AlertDialog? = null
        private val btn = arrayOfNulls<Pair<CharSequence?, Any?>>(3)
        val proxy: Any = MtReflect.proxy(Class.forName("bin.mt.plugin.api.ui.dialog.PluginDialog")) { p, m, a -> call(p, m, a) }
        private val which = intArrayOf(DialogInterface.BUTTON_POSITIVE, DialogInterface.BUTTON_NEGATIVE, DialogInterface.BUTTON_NEUTRAL)

        fun setButton(i: Int, text: CharSequence?, l: Any?) {
            btn[i] = text to l
            dialog?.setButton(which[i], text) { _, w -> l?.let { MtReflect.call(it, "onClick", proxy, w) } }
        }

        fun setListener(k: String, l: Any?) {
            val d = dialog ?: return
            when (k) {
                "setOnShowListener" -> d.setOnShowListener { l?.let { MtReflect.call(it, "onShow", proxy) } }
                "setOnDismissListener" -> d.setOnDismissListener { l?.let { MtReflect.call(it, "onDismiss", proxy) } }
                "setOnCancelListener" -> d.setOnCancelListener { l?.let { MtReflect.call(it, "onCancel", proxy) } }
                "setOnKeyListener" -> d.setOnKeyListener { _, code, ev -> l?.let { MtReflect.call(it, "onKey", proxy, code, ev) as? Boolean } ?: false }
            }
        }

        private fun call(p: Any, m: Method, a: Array<out Any?>): Any? {
            val o = MtReflect.objectMethod(p, m, a) { "PluginDialog" }
            if (o !== MtReflect.NO) return o
            val d = dialog
            return when (m.name) {
                "getPluginUI" -> ui.pluginUI
                "show" -> { MtMain.run { d?.show() }; null }
                "dismiss" -> { MtMain.run { d?.dismiss() }; null }
                "cancel" -> { MtMain.run { d?.cancel() }; null }
                "isShowing" -> d?.isShowing ?: false
                "getPositiveButton" -> d?.getButton(DialogInterface.BUTTON_POSITIVE)?.let { ui.wrap(it) }
                "getNegativeButton" -> d?.getButton(DialogInterface.BUTTON_NEGATIVE)?.let { ui.wrap(it) }
                "getNeutralButton" -> d?.getButton(DialogInterface.BUTTON_NEUTRAL)?.let { ui.wrap(it) }
                "setPositiveButton" -> { MtMain.run { setButton(0, a[0] as CharSequence?, a[1]) }; null }
                "setNegativeButton" -> { MtMain.run { setButton(1, a[0] as CharSequence?, a[1]) }; null }
                "setNeutralButton" -> { MtMain.run { setButton(2, a[0] as CharSequence?, a[1]) }; null }
                "setView" -> { MtMain.run { d?.setView(ui.hostView(a[0])) }; null }
                "setTitle" -> { MtMain.run { d?.setTitle(a[0] as CharSequence?) }; null }
                "setMessage" -> { MtMain.run { d?.setMessage(a[0] as CharSequence?) }; null }
                "setCancelable" -> { MtMain.run { d?.setCancelable(a[0] as Boolean) }; null }
                "setOnShowListener", "setOnDismissListener", "setOnCancelListener", "setOnKeyListener" -> { MtMain.run { setListener(m.name, a[0]) }; null }
                else -> MtReflect.default(m, p)
            }
        }
    }

    // ------------------------------------------------------------------ popup menu

    fun popup(ui: MtUi, anchor: View): Any {
        class Item(val id: String, var title: CharSequence, val group: String?) { var checkable = false; var checked = false; var visible = true; var enabled = true; var icon: Drawable? = null; var sub: MutableList<Item>? = null; lateinit var proxy: Any }
        val items = ArrayList<Item>()
        var clickListener: Any? = null; var dismissListener: Any? = null; var gravity = 0
        lateinit var popupProxy: Any
        var menuFactory: ((MutableList<Item>, String) -> Any)? = null
        fun itemProxy(it: Item): Any = MtReflect.proxy(Class.forName("bin.mt.plugin.api.ui.menu.PluginMenuItem")) { p, m, a ->
            val o = MtReflect.objectMethod(p, m, a) { "PluginMenuItem(${it.id})" }
            if (o !== MtReflect.NO) return@proxy o
            when (m.name) {
                "getItemId" -> it.id; "getGroupId" -> it.group; "getTitle" -> it.title; "getIcon" -> it.icon
                "setTitle" -> { it.title = a[0] as CharSequence; p }; "setIcon" -> { it.icon = a[0] as Drawable?; p }
                "setCheckable" -> { it.checkable = a[0] as Boolean; p }; "isCheckable" -> it.checkable
                "setChecked" -> { it.checked = a[0] as Boolean; p }; "isChecked" -> it.checked
                "setVisible" -> { it.visible = a[0] as Boolean; p }; "isVisible" -> it.visible
                "setEnabled" -> { it.enabled = a[0] as Boolean; p }; "isEnabled" -> it.enabled
                "hasSubMenu" -> it.sub != null
                "getSubMenu" -> it.sub?.let { s -> menuFactory!!(s, "bin.mt.plugin.api.ui.menu.PluginSubMenu") }
                else -> MtReflect.default(m, p)
            }
        }
        fun menuProxyImpl(list: MutableList<Item>, ifcName: String): Any = MtReflect.proxy(Class.forName(ifcName)) { p, m, a ->
            val o = MtReflect.objectMethod(p, m, a) { "PluginMenu" }
            if (o !== MtReflect.NO) return@proxy o
            fun add(sub: Boolean): Any {
                val id = a[0].toString(); val title = if (a.size >= 2) a[1] as CharSequence else a[0] as CharSequence; val g = if (a.size >= 3) a[2] as String? else null
                val it = Item(id, title, g); if (sub) it.sub = ArrayList(); it.proxy = itemProxy(it); list += it
                return if (sub) menuFactory!!(it.sub!!, "bin.mt.plugin.api.ui.menu.PluginSubMenu") else it.proxy
            }
            when (m.name) {
                "add" -> add(false)
                "addSubMenu" -> add(true)
                "findItem" -> list.firstOrNull { it.id == a[0] }?.proxy
                "getItem" -> list.getOrNull(a[0] as Int)?.proxy
                "size" -> list.size
                "clear" -> { list.clear(); null }
                "setGroupVisible" -> { list.filter { it.group == a[0] }.forEach { it.visible = a[1] as Boolean }; null }
                "setGroupEnabled" -> { list.filter { it.group == a[0] }.forEach { it.enabled = a[1] as Boolean }; null }
                "setGroupCheckable" -> { list.filter { it.group == a[0] }.forEach { it.checkable = a[1] as Boolean }; null }
                else -> MtReflect.default(m, p)
            }
        }
        fun build(pm: android.view.Menu, list: List<Item>) {
            for (it in list) if (it.visible) {
                if (it.sub != null) { val s = pm.addSubMenu(it.title); build(s, it.sub!!) }
                else pm.add(0, items.indexOf(it).takeIf { i -> i >= 0 } ?: it.hashCode(), 0, it.title).apply { isCheckable = it.checkable; isChecked = it.checked; isEnabled = it.enabled; icon = it.icon; setOnMenuItemClickListener { _ -> clickListener?.let { l -> MtReflect.call(l, "onMenuItemClick", it.proxy) as? Boolean } ?: false } }
            }
        }
        menuFactory = ::menuProxyImpl
        val menu = menuProxyImpl(items, "bin.mt.plugin.api.ui.menu.PluginMenu")
        popupProxy = MtReflect.proxy(Class.forName("bin.mt.plugin.api.ui.menu.PluginPopupMenu")) { p, m, a ->
            val o = MtReflect.objectMethod(p, m, a) { "PluginPopupMenu" }
            if (o !== MtReflect.NO) return@proxy o
            when (m.name) {
                "getMenu" -> menu
                "setGravity" -> { gravity = a[0] as Int; null }; "getGravity" -> gravity
                "setOnMenuItemClickListener" -> { clickListener = a[0]; null }
                "setOnDismissListener" -> { dismissListener = a[0]; null }
                "show" -> { MtMain.run { val pm = PopupMenu(ui.themed, anchor, gravity); build(pm.menu, items); pm.setOnDismissListener { dismissListener?.let { l -> MtReflect.call(l, "onDismiss", p) } }; pm.show() }; null }
                "dismiss" -> null
                else -> MtReflect.default(m, p)
            }
        }
        return popupProxy
    }

    // ------------------------------------------------------------------ host services (Regex, icons)

    @Volatile private var servicesReady = false
    fun registerServices() {
        if (servicesReady) return
        synchronized(this) {
            if (servicesReady) return
            try {
                ServiceLoader.register(Class.forName("bin.mt.plugin.api.regex.Regex\$Impl") as Class<Any>, MtRegexImpl.impl())
                ServiceLoader.register(Class.forName("bin.mt.plugin.api.drawable.MaterialIcons\$Impl") as Class<Any>, MtReflect.proxy(Class.forName("bin.mt.plugin.api.drawable.MaterialIcons\$Impl")) { p, m, a ->
                    if (m.name == "get" || m.name == "getOutlined") placeholderIcon() else MtReflect.objectMethod(p, m, a) { "MaterialIcons" }.takeIf { it !== MtReflect.NO }
                })
                ServiceLoader.register(Class.forName("bin.mt.plugin.api.drawable.VectorDrawableLoader\$Impl") as Class<Any>, MtReflect.proxy(Class.forName("bin.mt.plugin.api.drawable.VectorDrawableLoader\$Impl")) { p, m, a ->
                    if (m.name.startsWith("from")) placeholderIcon() else MtReflect.objectMethod(p, m, a) { "VectorDrawableLoader" }.takeIf { it !== MtReflect.NO }
                })
            } catch (_: IllegalArgumentException) { /* already registered */ }
            servicesReady = true
        }
    }

    /** MT ships the Material icon font; YunKit shows a neutral dot instead. */
    fun placeholderIcon(): Drawable = GradientDrawable().apply {
        shape = GradientDrawable.OVAL; setColor(Color.GRAY)
        val s = (YunKitApp.app.resources.displayMetrics.density * 8).toInt(); setSize(s, s)
    }

    @Suppress("unused") private val keep = listOf(MaterialIcons::class.java, VectorDrawableLoader::class.java, MtRegex::class.java)
}

/** bin.mt.plugin.api.regex on top of java.util.regex. */
object MtRegexImpl {
    private val patIfc get() = Class.forName("bin.mt.plugin.api.regex.Pattern")
    private val matIfc get() = Class.forName("bin.mt.plugin.api.regex.Matcher")
    private val snapIfc get() = Class.forName("bin.mt.plugin.api.regex.MatcherSnapshot")

    fun impl(): Any = MtReflect.proxy(Class.forName("bin.mt.plugin.api.regex.Regex\$Impl")) { p, m, a ->
        val o = MtReflect.objectMethod(p, m, a) { "Regex.Impl" }
        if (o !== MtReflect.NO) return@proxy o
        when (m.name) {
            "compileImpl" -> pattern(java.util.regex.Pattern.compile(a[0] as String, if (a.size > 1) a[1] as Int else 0))
            "checkReplacementTemplateImpl" -> { val jp = unwrap(a[0]); jp.matcher("").let { mm -> try { mm.replaceAll(a[1] as String) } catch (e: IndexOutOfBoundsException) { throw IllegalArgumentException(e.message) } }; null }
            else -> null
        }
    }

    private val pats = java.util.WeakHashMap<Any, java.util.regex.Pattern>()
    fun unwrap(p: Any?): java.util.regex.Pattern = pats[p] ?: java.util.regex.Pattern.compile(MtReflect.call(p!!, "pattern") as String)

    fun pattern(jp: java.util.regex.Pattern): Any = MtReflect.proxy(patIfc) { p, m, a ->
        val o = MtReflect.objectMethod(p, m, a) { jp.pattern() }
        if (o !== MtReflect.NO) return@proxy o
        when (m.name) { "pattern" -> jp.pattern(); "flags" -> jp.flags(); "matcher" -> matcher(p, jp.matcher(a[0] as CharSequence), a[0] as CharSequence); else -> MtReflect.default(m, p) }
    }.also { pats[it] = jp }

    fun matcher(pat: Any, jm: java.util.regex.Matcher, text0: CharSequence): Any {
        var text = text0
        return MtReflect.proxy(matIfc) { p, m, a ->
            val o = MtReflect.objectMethod(p, m, a) { jm.toString() }
            if (o !== MtReflect.NO) return@proxy o
            when (m.name) {
                "pattern" -> pat
                "getText" -> text
                "reset" -> { if (a.isNotEmpty()) { text = a[0] as CharSequence; jm.reset(text) } else jm.reset(); p }
                "setTimeoutMillis" -> p; "getTimeoutMillis" -> 0
                "expandReplacement" -> expand(jm, a[0] as String)
                "expandReplacementInto" -> { (a[0] as StringBuilder).append(expand(jm, a[1] as String)); null }
                "appendReplacement" -> { val sb = StringBuffer(); jm.appendReplacement(sb, a[1] as String); (a[0] as StringBuilder).append(sb); p }
                "appendTail" -> { val sb = StringBuffer(); jm.appendTail(sb); (a[0] as StringBuilder).append(sb) }
                "toSnapshot" -> snapshot(jm)
                else -> {
                    val r = MtReflect.find(jm.javaClass, m.name, a)?.invoke(jm, *a)
                    if (r is java.util.regex.Matcher) p else r ?: MtReflect.default(m, p)
                }
            }
        }
    }

    private fun expand(jm: java.util.regex.Matcher, template: String): String {
        val sb = StringBuilder(); var i = 0
        while (i < template.length) {
            val c = template[i]
            if (c == '\\' && i + 1 < template.length) { sb.append(template[i + 1]); i += 2; continue }
            if (c == '$' && i + 1 < template.length && template[i + 1].isDigit()) { var j = i + 1; while (j < template.length && template[j].isDigit()) j++; sb.append(jm.group(template.substring(i + 1, j).toInt()) ?: ""); i = j; continue }
            if (c == '$' && i + 1 < template.length && template[i + 1] == '{') { val e = template.indexOf('}', i); sb.append(jm.group(template.substring(i + 2, e)) ?: ""); i = e + 1; continue }
            sb.append(c); i++
        }
        return sb.toString()
    }

    private fun snapshot(jm: java.util.regex.Matcher): Any {
        val r = jm.toMatchResult()
        return MtReflect.proxy(snapIfc) { p, m, a ->
            val o = MtReflect.objectMethod(p, m, a) { "MatcherSnapshot" }
            if (o !== MtReflect.NO) return@proxy o
            MtReflect.find(r.javaClass, m.name, a)?.invoke(r, *a) ?: if (m.name == "expandReplacement") a[0] else MtReflect.default(m, p)
        }
    }
}
