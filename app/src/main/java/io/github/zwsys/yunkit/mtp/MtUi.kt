package io.github.zwsys.yunkit.mtp

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.util.TypedValue
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.CompoundButton
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ProgressBar
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import bin.mt.plugin.api.PluginContext
import bin.mt.plugin.api.ui.PluginUI
import bin.mt.plugin.api.ui.PluginView
import bin.mt.plugin.api.ui.builder.PluginBaseViewBuilder
import io.github.zwsys.yunkit.MainActivity
import io.github.zwsys.yunkit.YunKitApp
import java.lang.reflect.Method

/**
 * PluginUI（MT 插件 API v3 的界面系统）在云匣里的实现。
 * 所有 builder / view / dialog / menu 接口都用动态代理实现：按方法名处理，认不出的方法交给对应的 Android 控件同名方法，再不行返回默认值。
 */
class MtUi(val ctx: PluginContext) {
    private var defaultStyle: PluginUI.Style? = null
    private var strictId = true

    val activity: Activity get() = MainActivity.activity() ?: throw IllegalStateException("界面不在前台")
    val dark: Boolean get() = (YunKitApp.app.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    val themed: Context get() = ContextThemeWrapper(activity, if (dark) android.R.style.Theme_DeviceDefault_Dialog else android.R.style.Theme_DeviceDefault_Light_Dialog)
    fun dp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, YunKitApp.app.resources.displayMetrics).toInt()
    fun sp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, YunKitApp.app.resources.displayMetrics).toInt()

    val primary get() = 0xFF3482FF.toInt()
    val textColor get() = if (dark) 0xFFE6E6E6.toInt() else 0xFF1F1F1F.toInt()
    val textColor2 get() = if (dark) 0xFF9A9A9A.toInt() else 0xFF777777.toInt()

    val pluginUI: PluginUI = MtReflect.proxy(PluginUI::class.java) { proxy, m, a ->
        val o = MtReflect.objectMethod(proxy, m, a) { "PluginUI(${ctx.pluginId})" }
        if (o !== MtReflect.NO) return@proxy o
        when (m.name) {
            "getContext" -> ctx
            "showToast" -> MtMain.toast(MtMain.fmt(a[0] as CharSequence?, a.drop(1).toTypedArray().flat()), false)
            "showToastL" -> MtMain.toast(MtMain.fmt(a[0] as CharSequence?, a.drop(1).toTypedArray().flat()), true)
            "cancelToast" -> MtMain.cancelToast()
            "disableStrictIdMode" -> { strictId = false; proxy }
            "setStrictIdModeEnabled" -> { strictId = a[0] as Boolean; proxy }
            "isStrictIdModeEnabled" -> strictId
            "defaultStyle" -> { defaultStyle = a[0] as PluginUI.Style; proxy }
            "getStyle" -> defaultStyle ?: PluginUI.Style().also { defaultStyle = it }
            "buildHorizontalLayout" -> newBuilder(m.returnType, Kind.ROOT_H, null, null)
            "buildVerticalLayout" -> newBuilder(m.returnType, Kind.ROOT_V, null, null)
            "buildFrameLayout" -> newBuilder(m.returnType, Kind.ROOT_F, null, null)
            "buildDialog" -> MtDialogs.builder(this)
            "createPopupMenu" -> MtDialogs.popup(this, viewOf(a[0]))
            "showMessage" -> MtMain.run { AlertDialog.Builder(themed).setTitle(a[0] as CharSequence?).setMessage(a[1] as CharSequence?).setPositiveButton("确定", null).show() }
            "showErrorMessage" -> MtMain.run { AlertDialog.Builder(themed).setTitle("出错了").setMessage(android.util.Log.getStackTraceString(a[0] as Throwable?)).setPositiveButton("确定", null).show() }
            "showPreference" -> MtMain.run { MtPrefs.open((ctx as? MtContextV3)?.plugin ?: return@run, (a[0] as Class<*>?)?.name) }
            "isDarkTheme" -> dark
            "colorPrimary", "colorAccent" -> primary
            "colorDivider" -> if (dark) 0x33FFFFFF else 0x1F000000
            "colorError" -> 0xFFE5484D.toInt()
            "colorWarning" -> 0xFFF5A623.toInt()
            "colorText" -> textColor
            "colorTextSecondary" -> textColor2
            "colorTextStateList" -> ColorStateList.valueOf(textColor)
            "colorTextSecondaryStateList" -> ColorStateList.valueOf(textColor2)
            "dialogPaddingHorizontal" -> dp(24f)
            "dialogPaddingVertical" -> dp(16f)
            "selectableItemBackground", "selectableItemBackgroundBorderless" -> {
                val tv = TypedValue(); themed.theme.resolveAttribute(if (m.name.endsWith("Borderless")) android.R.attr.selectableItemBackgroundBorderless else android.R.attr.selectableItemBackground, tv, true)
                themed.getDrawable(tv.resourceId)
            }
            "dp2px" -> dp((a[0] as Number).toFloat())
            "sp2px" -> sp((a[0] as Number).toFloat())
            else -> MtReflect.default(m, proxy)
        }
    }

    private fun Array<out Any?>.flat(): Array<out Any?> = if (size == 1 && this[0] is Array<*>) this[0] as Array<out Any?> else this

    // ============================================================ builders

    enum class Kind { ROOT_H, ROOT_V, ROOT_F, VIEW, TEXT, BUTTON, CHECK, SWITCH, RADIO, RADIO_GROUP, SPINNER, PROGRESS, EDIT, EDIT_BOX, IMAGE, LINEAR_H, LINEAR_V, FRAME }

    inner class B(val kind: Kind, var id: String?, val parentStyle: PluginUI.Style?) {
        val calls = ArrayList<Pair<String, Array<out Any?>>>()
        val children = ArrayList<B>()
        var tag: Any? = null
        var childrenStyle: PluginUI.Style? = null
        lateinit var proxy: Any
        var radioVertical = true
    }

    private fun kindOf(name: String): Kind? = when (name.removePrefix("add")) {
        "View" -> Kind.VIEW; "TextView" -> Kind.TEXT; "Button" -> Kind.BUTTON; "CheckBox" -> Kind.CHECK; "SwitchButton" -> Kind.SWITCH
        "RadioButton" -> Kind.RADIO; "RadioGroup" -> Kind.RADIO_GROUP; "Spinner" -> Kind.SPINNER; "ProgressBar" -> Kind.PROGRESS
        "EditText" -> Kind.EDIT; "EditBox" -> Kind.EDIT_BOX; "ImageView" -> Kind.IMAGE; "HorizontalLayout" -> Kind.LINEAR_H
        "VerticalLayout" -> Kind.LINEAR_V; "FrameLayout" -> Kind.FRAME; else -> null
    }

    private fun newBuilder(ifc: Class<*>, kind: Kind, id: String?, parent: B?): Any {
        val b = B(kind, id, parent?.childrenStyle ?: parent?.parentStyle ?: defaultStyle)
        b.proxy = java.lang.reflect.Proxy.newProxyInstance(ifc.classLoader, arrayOf(ifc)) { p, m, a -> builderCall(b, p, m, a ?: emptyArray()) }
        parent?.children?.add(b)
        (b.parentStyle)?.let { st -> try { st.dispatch(pluginUI, b.proxy as PluginBaseViewBuilder<*>) } catch (_: Throwable) {} }
        return b.proxy
    }

    private fun builderCall(b: B, p: Any, m: Method, a: Array<out Any?>): Any? {
        val o = MtReflect.objectMethod(p, m, a) { "Builder(${b.kind})" }
        if (o !== MtReflect.NO) return o
        return when (m.name) {
            "getPluginUI" -> pluginUI
            "id" -> { b.id = a[0] as String?; p }
            "getId" -> b.id
            "requireId" -> b.id ?: throw IllegalStateException("没有设置 id")
            "tag" -> { b.tag = a[0]; p }
            "getTag" -> b.tag
            "isHorizontal", "isHorizontalLayout" -> b.kind == Kind.ROOT_H || b.kind == Kind.LINEAR_H || (b.kind == Kind.RADIO_GROUP && !b.radioVertical)
            "isVertical", "isVerticalLayout" -> b.kind == Kind.ROOT_V || b.kind == Kind.LINEAR_V || (b.kind == Kind.RADIO_GROUP && b.radioVertical)
            "isFrameLayout" -> b.kind == Kind.ROOT_F
            "isBoxStyle" -> b.kind == Kind.EDIT_BOX
            "isLineStyle" -> b.kind == Kind.EDIT
            "getChildrenStyle" -> b.childrenStyle
            "childrenStyle" -> { b.childrenStyle = a[0] as PluginUI.Style?; p }
            "children" -> { MtReflect.call(a[0]!!, "accept", childBuilder(b)); p }
            "build" -> realizeRoot(b)
            else -> { b.calls += m.name to a; if (m.returnType.isInstance(p)) p else MtReflect.default(m, p) }
        }
    }

    private fun childBuilder(parent: B): Any {
        val ifc = Class.forName("bin.mt.plugin.api.ui.builder.PluginUIBuilder")
        return java.lang.reflect.Proxy.newProxyInstance(ifc.classLoader, arrayOf(ifc)) { p, m, a0 ->
            val a = a0 ?: emptyArray()
            val o = MtReflect.objectMethod(p, m, a) { "PluginUIBuilder" }
            if (o !== MtReflect.NO) return@newProxyInstance o
            if (m.name == "getPluginUI") return@newProxyInstance pluginUI
            val k = kindOf(m.name) ?: return@newProxyInstance MtReflect.default(m, p)
            val id = a.firstOrNull { it is String } as String?
            val child = newBuilder(m.returnType, k, id, parent)
            if (k == Kind.RADIO_GROUP) parent.children.last().radioVertical = a.lastOrNull() as? Boolean ?: true
            child
        }
    }

    // ============================================================ realize

    inner class Tree { val byId = HashMap<String, View>(); val proxies = HashMap<View, Any>(); val builders = HashMap<View, B>(); var root: View? = null }

    private fun realizeRoot(b: B): Any {
        val t = Tree()
        val v = realize(b, t, null)
        t.root = v
        return viewProxy(v, t)
    }

    private fun realize(b: B, t: Tree, parent: ViewGroup?): View {
        val c = themed
        val v: View = when (b.kind) {
            Kind.ROOT_H, Kind.LINEAR_H -> LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL }
            Kind.ROOT_V, Kind.LINEAR_V -> LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
            Kind.ROOT_F, Kind.FRAME -> FrameLayout(c)
            Kind.VIEW -> View(c)
            Kind.TEXT -> TextView(c).apply { setTextColor(textColor); textSize = 14f }
            Kind.BUTTON -> Button(c).apply { isAllCaps = false }
            Kind.CHECK -> CheckBox(c)
            Kind.SWITCH -> Switch(c)
            Kind.RADIO -> RadioButton(c).apply { id = View.generateViewId() }
            Kind.RADIO_GROUP -> RadioGroup(c).apply { orientation = if (b.radioVertical) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL }
            Kind.SPINNER -> Spinner(c)
            Kind.PROGRESS -> ProgressBar(c, null, if (b.calls.any { it.first == "style" && it.second[0].toString().contains("HORIZONTAL", true) }) android.R.attr.progressBarStyleHorizontal else android.R.attr.progressBarStyle)
            Kind.EDIT, Kind.EDIT_BOX -> EditText(c).apply {
                setTextColor(textColor); textSize = 15f
                if (b.kind == Kind.EDIT_BOX) { background = GradientDrawable().apply { cornerRadius = dp(8f).toFloat(); setStroke(dp(1f), textColor2) }; setPadding(dp(10f), dp(8f), dp(10f), dp(8f)) }
            }
            Kind.IMAGE -> ImageView(c)
        }
        b.id?.let { t.byId[it] = v }
        t.builders[v] = b
        v.tag = b.tag
        val lp = if (parent is LinearLayout) LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            else FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        if (b.kind == Kind.EDIT || b.kind == Kind.EDIT_BOX || b.kind == Kind.ROOT_V || b.kind == Kind.ROOT_H || b.kind == Kind.ROOT_F) lp.width = ViewGroup.LayoutParams.MATCH_PARENT
        v.layoutParams = lp
        for ((name, a) in b.calls) try { apply(v, b, t, name, a) } catch (e: Throwable) { (ctx as? MtContextV3)?.log("界面属性 $name 失败", e) }
        if (v is ViewGroup) for (child in b.children) {
            val cv = realize(child, t, v)
            v.addView(cv)
        }
        // radio group post-children selection
        if (v is RadioGroup) b.calls.forEach { (n, a) -> if (n == "check" || n == "checkedId" || n == "checkedPosition") try { radioCheck(v, t, n, a) } catch (_: Throwable) {} }
        return v
    }

    private fun json(data: Any?, key: String?, def: Any?, getter: String): Any? {
        if (data == null || key == null) return def
        return try { MtReflect.call(data, getter, key, def) } catch (_: Throwable) { def }
    }

    private fun radioCheck(g: RadioGroup, t: Tree, n: String, a: Array<out Any?>) {
        val b = t.builders[g]!!
        val pos: Int? = when {
            n == "check" && a[0] is String -> null.also { (t.byId[a[0] as String] as? RadioButton)?.let { g.check(it.id) } }
            n == "check" -> a[0] as Int
            n == "checkedPosition" -> json(a[0], b.id, if (a.size > 1) a[1] else -1, "getInt") as? Int
            else -> null.also { val id = json(a[0], b.id, if (a.size > 1) a[1] else null, "getString") as String?; (id?.let { t.byId[it] } as? RadioButton)?.let { g.check(it.id) } }
        }
        if (pos != null && pos >= 0) (0 until g.childCount).map { g.getChildAt(it) }.filterIsInstance<RadioButton>().getOrNull(pos)?.let { g.check(it.id) }
    }

    private fun apply(v: View, b: B, t: Tree, n: String, a: Array<out Any?>) {
        val lp = v.layoutParams as ViewGroup.MarginLayoutParams
        fun px(x: Any?) = (x as Number).toInt()
        fun dpx(x: Any?) = dp((x as Number).toFloat())
        when (n) {
            "layoutWeight" -> (lp as? LinearLayout.LayoutParams)?.weight = (a[0] as Number).toFloat()
            "layoutGravity" -> { (lp as? LinearLayout.LayoutParams)?.gravity = px(a[0]); (lp as? FrameLayout.LayoutParams)?.gravity = px(a[0]) }
            "size" -> { lp.width = px(a[0]); lp.height = px(a[1]) }
            "width" -> lp.width = px(a[0]); "height" -> lp.height = px(a[0])
            "sizeDp" -> { lp.width = dpx(a[0]); lp.height = dpx(a[1]) }
            "widthDp" -> lp.width = dpx(a[0]); "heightDp" -> lp.height = dpx(a[0])
            "widthWrapContent" -> lp.width = ViewGroup.LayoutParams.WRAP_CONTENT
            "widthMatchParent" -> lp.width = ViewGroup.LayoutParams.MATCH_PARENT
            "heightWrapContent" -> lp.height = ViewGroup.LayoutParams.WRAP_CONTENT
            "heightMatchParent" -> lp.height = ViewGroup.LayoutParams.MATCH_PARENT
            "padding", "paddingDp" -> { val f: (Any?) -> Int = if (n.endsWith("Dp")) ::dpx else ::px; if (a.size == 4) v.setPadding(f(a[0]), f(a[1]), f(a[2]), f(a[3])) else f(a[0]).let { v.setPadding(it, it, it, it) } }
            "paddingLeft", "paddingLeftDp" -> v.setPadding(if (n.endsWith("Dp")) dpx(a[0]) else px(a[0]), v.paddingTop, v.paddingRight, v.paddingBottom)
            "paddingTop", "paddingTopDp" -> v.setPadding(v.paddingLeft, if (n.endsWith("Dp")) dpx(a[0]) else px(a[0]), v.paddingRight, v.paddingBottom)
            "paddingRight", "paddingRightDp" -> v.setPadding(v.paddingLeft, v.paddingTop, if (n.endsWith("Dp")) dpx(a[0]) else px(a[0]), v.paddingBottom)
            "paddingBottom", "paddingBottomDp" -> v.setPadding(v.paddingLeft, v.paddingTop, v.paddingRight, if (n.endsWith("Dp")) dpx(a[0]) else px(a[0]))
            "paddingHorizontal", "paddingHorizontalDp" -> (if (n.endsWith("Dp")) dpx(a[0]) else px(a[0])).let { v.setPadding(it, v.paddingTop, it, v.paddingBottom) }
            "paddingVertical", "paddingVerticalDp" -> (if (n.endsWith("Dp")) dpx(a[0]) else px(a[0])).let { v.setPadding(v.paddingLeft, it, v.paddingRight, it) }
            "margin", "marginDp" -> { val f: (Any?) -> Int = if (n.endsWith("Dp")) ::dpx else ::px; if (a.size == 4) lp.setMargins(f(a[0]), f(a[1]), f(a[2]), f(a[3])) else f(a[0]).let { lp.setMargins(it, it, it, it) } }
            "marginLeft", "marginLeftDp" -> lp.leftMargin = if (n.endsWith("Dp")) dpx(a[0]) else px(a[0])
            "marginTop", "marginTopDp" -> lp.topMargin = if (n.endsWith("Dp")) dpx(a[0]) else px(a[0])
            "marginRight", "marginRightDp" -> lp.rightMargin = if (n.endsWith("Dp")) dpx(a[0]) else px(a[0])
            "marginBottom", "marginBottomDp" -> lp.bottomMargin = if (n.endsWith("Dp")) dpx(a[0]) else px(a[0])
            "marginHorizontal", "marginHorizontalDp" -> (if (n.endsWith("Dp")) dpx(a[0]) else px(a[0])).let { lp.leftMargin = it; lp.rightMargin = it }
            "marginVertical", "marginVerticalDp" -> (if (n.endsWith("Dp")) dpx(a[0]) else px(a[0])).let { lp.topMargin = it; lp.bottomMargin = it }
            "onClick" -> { val l = a[0]; v.setOnClickListener(if (l == null) null else View.OnClickListener { MtReflect.call(l, "onClick", viewProxy(it, t)) }) }
            "onLongClick" -> { val l = a[0]; v.setOnLongClickListener(if (l == null) null else View.OnLongClickListener { MtReflect.call(l, "onLongClick", viewProxy(it, t)) as? Boolean ?: true }) }
            "enable" -> v.isEnabled = a[0] as Boolean
            "background" -> v.background = a[0] as Drawable?
            "backgroundColor" -> v.setBackgroundColor(px(a[0]))
            "alpha" -> v.alpha = (a[0] as Number).toFloat()
            "requestFocus" -> v.post { v.requestFocus() }
            "visible" -> v.visibility = View.VISIBLE; "invisible" -> v.visibility = View.INVISIBLE; "gone" -> v.visibility = View.GONE
            "gravity" -> (v as? LinearLayout)?.gravity = px(a[0])
            // text
            "text" -> when (v) {
                is EditText -> if (a.isNotEmpty() && (a[0] == null || a[0]!!.javaClass.name == "bin.mt.json.JSONObject")) v.setText(json(a[0], b.id, if (a.size > 1) a[1] else "", "getString") as String? ?: "") else v.setText(a[0] as CharSequence?)
                is TextView -> v.text = a[0] as CharSequence?
            }
            "hint" -> (v as? TextView)?.hint = a[0] as CharSequence?
            "textSize" -> (v as? TextView)?.textSize = (a[0] as Number).toFloat()
            "textColor" -> (v as? TextView)?.let { tv -> when { a.size == 2 -> tv.setTextColor(ColorStateList(arrayOf(intArrayOf(android.R.attr.state_enabled), intArrayOf()), intArrayOf(px(a[0]), px(a[1])))); a[0] is ColorStateList -> tv.setTextColor(a[0] as ColorStateList); else -> tv.setTextColor(px(a[0])) } }
            "setHintTextColor" -> (v as? TextView)?.setHintTextColor(px(a[0]))
            "textGravity" -> (v as? TextView)?.gravity = px(a[0])
            "textStyle" -> (v as? TextView)?.setTypeface((v as TextView).typeface, (if (a[0] == true) Typeface.BOLD else 0) or (if (a[1] == true) Typeface.ITALIC else 0))
            "bold" -> (v as? TextView)?.setTypeface((v as TextView).typeface, Typeface.BOLD)
            "italic" -> (v as? TextView)?.setTypeface((v as TextView).typeface, Typeface.ITALIC)
            "typeface" -> (v as? TextView)?.let { if (a.size == 2) it.setTypeface(a[0] as Typeface?, px(a[1])) else it.typeface = a[0] as Typeface? }
            "lineSpacing" -> (v as? TextView)?.setLineSpacing((a[0] as Number).toFloat(), (a[1] as Number).toFloat())
            "singleLine" -> (v as? TextView)?.isSingleLine = a.isEmpty() || a[0] == true
            "lines" -> (v as? TextView)?.setLines(px(a[0]))
            "maxLines" -> (v as? TextView)?.maxLines = px(a[0])
            "minLines" -> (v as? TextView)?.minLines = px(a[0])
            "ellipsize" -> (v as? TextView)?.ellipsize = a[0] as TextUtils.TruncateAt?
            "allCaps" -> (v as? TextView)?.isAllCaps = a[0] as Boolean
            "maxLength" -> (v as? TextView)?.filters = arrayOf(InputFilter.LengthFilter(px(a[0])))
            "inputType" -> (v as? TextView)?.inputType = px(a[0])
            "inputTypeMultiline" -> (v as? TextView)?.let { it.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE; it.isSingleLine = false }
            "inputTypeNumber" -> (v as? TextView)?.inputType = InputType.TYPE_CLASS_NUMBER
            "select" -> (v as? EditText)?.let { e -> val len = e.length(); if (a.size == 2) e.setSelection(px(a[0]).coerceIn(0, len), px(a[1]).coerceIn(0, len)) else e.setSelection(px(a[0]).coerceIn(0, len)) }
            "selectAll" -> (v as? EditText)?.selectAll()
            "selectEnd" -> (v as? EditText)?.let { it.setSelection(it.length()) }
            "readOnly" -> (v as? EditText)?.let { val ro = a.isEmpty() || a[0] == true; it.isFocusable = !ro; it.isFocusableInTouchMode = !ro; it.isCursorVisible = !ro }
            "requestFocusAndShowIME" -> v.post { v.requestFocus(); (YunKitApp.app.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(v, 0) }
            "addTextChangedListener" -> (v as? EditText)?.let { e -> val w = a[0]!!; e.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, af: Int) { MtReflect.call(w, "beforeTextChanged", viewProxy(e, t), s, st, c, af) }
                override fun onTextChanged(s: CharSequence?, st: Int, be: Int, c: Int) { MtReflect.call(w, "onTextChanged", viewProxy(e, t), s, st, be, c) }
                override fun afterTextChanged(s: Editable?) { MtReflect.call(w, "afterTextChanged", viewProxy(e, t), s) }
            }) }
            // compound
            "checked" -> (v as? CompoundButton)?.isChecked = if (a.isNotEmpty() && a[0] is Boolean) a[0] as Boolean else json(a[0], b.id, if (a.size > 1) a[1] else false, "getBoolean") as? Boolean ?: false
            "check" -> (v as? CompoundButton)?.isChecked = true
            "uncheck" -> (v as? CompoundButton)?.isChecked = false
            "onCheckedChange" -> (v as? CompoundButton)?.let { cb -> val l = a[0]; cb.setOnCheckedChangeListener(if (l == null) null else CompoundButton.OnCheckedChangeListener { bv, c -> MtReflect.call(l, "onCheckedChanged", viewProxy(bv, t), c) }) }
            "onCheckedChanged", "postOnCheckedChanged" -> (v as? RadioGroup)?.let { g -> val l = a[0]!!; val post = n.startsWith("post")
                g.setOnCheckedChangeListener { _, id -> val rb = g.findViewById<RadioButton>(id); val pos = (0 until g.childCount).map { g.getChildAt(it) }.filterIsInstance<RadioButton>().indexOf(rb)
                    val fire = { MtReflect.call(l, "onCheckedChanged", viewProxy(g, t), rb?.let { viewProxy(it, t) }, pos) }; if (post) g.post { fire() } else fire() } }
            // spinner
            "items" -> (v as? Spinner)?.let { sp -> sp.tag = a[0]; sp.adapter = ArrayAdapter(themed, android.R.layout.simple_spinner_dropdown_item, (a[0] as List<*>).map { x -> x.toString() }) }
            "selection" -> (v as? Spinner)?.let { sp -> val pos = if (a.isNotEmpty() && a[0] is Int) a[0] as Int else json(a[0], b.id, if (a.size > 1) a[1] else 0, "getInt") as? Int ?: 0; sp.post { if (pos in 0 until (sp.adapter?.count ?: 0)) sp.setSelection(pos) } }
            "onItemSelected", "postOnItemSelected" -> (v as? Spinner)?.let { sp -> val l = a[0]!!; var first = n.startsWith("post")
                sp.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                    override fun onItemSelected(p: AdapterView<*>?, vw: View?, pos: Int, id: Long) { if (first) { first = false; return }; MtReflect.call(l, "onItemSelected", viewProxy(sp, t), pos) }
                    override fun onNothingSelected(p: AdapterView<*>?) {}
                } }
            // progress
            "progress" -> (v as? ProgressBar)?.progress = px(a[0])
            "secondaryProgress" -> (v as? ProgressBar)?.secondaryProgress = px(a[0])
            "maxProgress" -> (v as? ProgressBar)?.max = px(a[0])
            "indeterminate" -> (v as? ProgressBar)?.isIndeterminate = a[0] as Boolean
            // image
            "image" -> (v as? ImageView)?.let { if (a[0] is Bitmap) it.setImageBitmap(a[0] as Bitmap) else it.setImageDrawable(a[0] as Drawable?) }
            "imageTintList" -> (v as? ImageView)?.imageTintList = a[0] as ColorStateList?
            "scaleType" -> (v as? ImageView)?.scaleType = a[0] as ImageView.ScaleType
            "imageAlpha" -> (v as? ImageView)?.imageAlpha = px(a[0])
            "colorFilter" -> (v as? ImageView)?.let { if (a[0] is Int) it.setColorFilter(px(a[0])) else it.colorFilter = a[0] as android.graphics.ColorFilter? }
            else -> { /* style-only or unsupported: ignore */ }
        }
    }

    fun viewOf(p: Any?): View = (p as? java.lang.reflect.Proxy)?.let { java.lang.reflect.Proxy.getInvocationHandler(it) as? ViewHandler }?.view ?: throw IllegalArgumentException("不是云匣创建的视图")

    inner class ViewHandler(val view: View, val tree: Tree) : java.lang.reflect.InvocationHandler {
        override fun invoke(p: Any, m: Method, a0: Array<out Any?>?): Any? {
            val a = a0 ?: emptyArray()
            val o = MtReflect.objectMethod(p, m, a) { "PluginView(${view.javaClass.simpleName})" }
            if (o !== MtReflect.NO) return o
            val v = view
            val b = tree.builders[v]
            fun find(id: String) = tree.byId[id]?.let { viewProxy(it, tree) }
            return when (m.name) {
                "getPluginUI" -> pluginUI
                "getId" -> b?.id
                "requireId" -> b?.id ?: throw IllegalStateException("没有 id")
                "getParentView", "requireParentView" -> (v.parent as? View)?.takeIf { tree.builders.containsKey(it) }?.let { viewProxy(it, tree) }
                "getRootView" -> tree.root?.let { viewProxy(it, tree) }
                "findViewById", "requireViewById" -> find(a[0] as String) ?: if (m.name.startsWith("require")) throw IllegalArgumentException("找不到 id：${a[0]}") else null
                "getTag" -> v.tag; "setTag" -> { v.tag = a[0]; null }
                "getChildCount" -> (v as? ViewGroup)?.childCount ?: 0
                "getChildAt" -> (v as? ViewGroup)?.getChildAt(a[0] as Int)?.let { viewProxy(it, tree) }
                "getText" -> (v as? TextView)?.let { if (it is EditText) it.text else it.text }
                "setText" -> { (v as? TextView)?.text = a[0] as CharSequence?; null }
                "setOnClickListener" -> { apply(v, b ?: B(Kind.VIEW, null, null), tree, "onClick", a); null }
                "setOnLongClickListener" -> { apply(v, b ?: B(Kind.VIEW, null, null), tree, "onLongClick", a); null }
                "setOnCheckedChangeListener" -> { apply(v, b ?: B(Kind.VIEW, null, null), tree, if (v is RadioGroup) "onCheckedChanged" else "onCheckedChange", a); null }
                "setOnItemSelectedListener" -> { apply(v, b ?: B(Kind.VIEW, null, null), tree, "onItemSelected", a); null }
                "getVisibility" -> v.visibility
                "isVisible" -> v.visibility == View.VISIBLE
                "setVisibility" -> { v.visibility = a[0] as Int; null }
                "setVisible" -> { v.visibility = if (a[0] == true) View.VISIBLE else View.GONE; null }
                "setGone" -> { v.visibility = View.GONE; null }
                "getLayoutWeight" -> (v.layoutParams as? LinearLayout.LayoutParams)?.weight ?: 0f
                "getViewWidth", "getWidth" -> if (m.name == "getWidth") v.layoutParams.width else v.width
                "getViewHeight", "getHeight" -> if (m.name == "getHeight") v.layoutParams.height else v.height
                "getMarginLeft" -> (v.layoutParams as ViewGroup.MarginLayoutParams).leftMargin
                "getMarginTop" -> (v.layoutParams as ViewGroup.MarginLayoutParams).topMargin
                "getMarginRight" -> (v.layoutParams as ViewGroup.MarginLayoutParams).rightMargin
                "getMarginBottom" -> (v.layoutParams as ViewGroup.MarginLayoutParams).bottomMargin
                // spinner
                "setItems" -> if (v is Spinner) { apply(v, b!!, tree, "items", a); null } else delegate(v, m, a, p)
                "getSelection" -> if (v is Spinner) v.selectedItemPosition else delegate(v, m, a, p)
                "getSelectedItem" -> (v as? Spinner)?.let { (it.tag as? List<*>)?.getOrNull(it.selectedItemPosition) }
                "getItem" -> (v as? Spinner)?.let { (it.tag as? List<*>)?.getOrNull(a[0] as Int) }
                "getCount" -> (v as? Spinner)?.adapter?.count ?: 0
                "setSelection" -> when {
                    v is Spinner -> { v.setSelection(a[0] as Int); null }
                    v is EditText && a.size == 2 -> { v.setSelection((a[0] as Int).coerceIn(0, v.length()), (a[1] as Int).coerceIn(0, v.length())); null }
                    v is EditText -> { v.setSelection((a[0] as Int).coerceIn(0, v.length())); null }
                    else -> null
                }
                // radio group
                "check" -> (v as? RadioGroup)?.let { radioCheck(it, tree, "check", a); null }
                "getCheckedRadioButtonId" -> (v as? RadioGroup)?.let { g -> g.findViewById<View>(g.checkedRadioButtonId)?.let { tree.builders[it]?.id } }
                "getCheckedRadioButtonPosition" -> (v as? RadioGroup)?.let { g -> (0 until g.childCount).map { g.getChildAt(it) }.filterIsInstance<RadioButton>().indexOfFirst { it.id == g.checkedRadioButtonId } } ?: -1
                "getCheckedRadioButton" -> (v as? RadioGroup)?.let { g -> g.findViewById<View>(g.checkedRadioButtonId)?.let { viewProxy(it, tree) } }
                // progress
                "getMaxProgress" -> (v as? ProgressBar)?.max ?: 0
                "setMaxProgress" -> { (v as? ProgressBar)?.max = a[0] as Int; null }
                // edit text
                "selectEnd" -> { (v as? EditText)?.let { it.setSelection(it.length()) }; null }
                "isReadOnly" -> (v as? EditText)?.let { !it.isFocusable } ?: true
                "setReadOnly" -> { apply(v, b!!, tree, "readOnly", a); null }
                "setInputMultiline" -> { apply(v, b!!, tree, "inputTypeMultiline", a); null }
                "setInputNumber" -> { apply(v, b!!, tree, "inputTypeNumber", a); null }
                "isBoxStyle" -> b?.kind == Kind.EDIT_BOX
                "isLineStyle" -> b?.kind == Kind.EDIT
                "requestFocusAndShowIME" -> { apply(v, b!!, tree, "requestFocusAndShowIME", a); true }
                "addTextChangedListener" -> { apply(v, b!!, tree, "addTextChangedListener", a); null }
                "setTextSize" -> { (v as? TextView)?.textSize = (a[0] as Number).toFloat(); null }
                "getTextSize" -> (v as? TextView)?.let { it.textSize / YunKitApp.app.resources.displayMetrics.scaledDensity } ?: 0f
                "setTextColor" -> { if (a.size == 2) apply(v, b!!, tree, "textColor", a) else if (a[0] is ColorStateList) (v as TextView).setTextColor(a[0] as ColorStateList) else (v as? TextView)?.setTextColor((a[0] as Int?) ?: textColor); null }
                "getTextColor" -> (v as? TextView)?.currentTextColor ?: 0
                "setImage" -> { apply(v, b!!, tree, "image", a); null }
                "getImageDrawable" -> (v as? ImageView)?.drawable
                "setPaddingHorizontal", "setPaddingVertical", "setMargin", "setMarginLeft", "setMarginTop", "setMarginRight", "setMarginBottom", "setMarginHorizontal", "setMarginVertical",
                "setPaddingDp", "setPaddingLeftDp", "setPaddingTopDp", "setPaddingRightDp", "setPaddingBottomDp", "setPaddingHorizontalDp", "setPaddingVerticalDp",
                "setMarginDp", "setMarginLeftDp", "setMarginTopDp", "setMarginRightDp", "setMarginBottomDp", "setMarginHorizontalDp", "setMarginVerticalDp",
                "setSize", "setSizeDp", "setWidthDp", "setHeightDp", "setLayoutWeight", "setLayoutGravity" -> {
                    val name = m.name.removePrefix("set").replaceFirstChar { it.lowercase() }
                    apply(v, b ?: B(Kind.VIEW, null, null), tree, name, a); v.requestLayout(); null
                }
                "setWidth", "setHeight" -> { apply(v, b ?: B(Kind.VIEW, null, null), tree, m.name.removePrefix("set").lowercase(), a); v.requestLayout(); null }
                else -> delegate(v, m, a, p)
            }
        }
    }

    /** Anything else goes to the Android view's method of the same name. */
    private fun delegate(v: View, m: Method, a: Array<out Any?>, p: Any): Any? {
        val target = MtReflect.find(v.javaClass, m.name, a)
        if (target != null) return try {
            val r = target.invoke(v, *a)
            if (r is View) (java.lang.reflect.Proxy.getInvocationHandler(p) as ViewHandler).tree.let { viewProxy(r, it) } else if (m.returnType.isInstance(r) || r == null) r else MtReflect.default(m, p)
        } catch (e: java.lang.reflect.InvocationTargetException) { throw e.targetException }
        return MtReflect.default(m, p)
    }

    fun viewProxy(v: View, t: Tree): Any = t.proxies.getOrPut(v) {
        val n = when (v) {
            is RadioGroup -> "PluginRadioGroup"; is EditText -> "PluginEditText"; is RadioButton -> "PluginRadioButton"; is Switch -> "PluginSwitchButton"
            is CheckBox -> "PluginCheckBox"; is Button -> "PluginButton"; is TextView -> "PluginTextView"; is Spinner -> "PluginSpinner"
            is ProgressBar -> "PluginProgressBar"; is ImageView -> "PluginImageView"; is LinearLayout -> "PluginLinearLayout"; is FrameLayout -> "PluginFrameLayout"
            else -> "PluginView"
        }
        val ifc = Class.forName("bin.mt.plugin.api.ui.$n")
        java.lang.reflect.Proxy.newProxyInstance(ifc.classLoader, arrayOf(ifc), ViewHandler(v, t))
    }

    /** Wraps a standalone view (e.g. a dialog button) that was not built from a builder. */
    fun wrap(v: View): Any = viewProxy(v, Tree().also { it.root = v })

    /** A scrollable container for showing a plugin view in a dialog. */
    fun hostView(p: Any?): View? {
        val v = p?.let { viewOf(it) } ?: return null
        (v.parent as? ViewGroup)?.removeView(v)
        return ScrollView(themed).apply { addView(v); setPadding(dp(20f), dp(8f), dp(20f), 0) }
    }
}
