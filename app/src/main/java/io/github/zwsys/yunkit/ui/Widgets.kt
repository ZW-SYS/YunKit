package io.github.zwsys.yunkit.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Checkbox
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.window.WindowDialog
import top.yukonga.miuix.kmp.basic.Icon as MIcon
import top.yukonga.miuix.kmp.basic.IconButton as MIconButton
import top.yukonga.miuix.kmp.basic.Text as MText

private val NoInsets = WindowInsets(0, 0, 0, 0)

@Composable
private fun NavIcon(onBack: (() -> Unit)?) {
    if (onBack != null) IconBtn(Ic.Back, "返回", onBack, modifier = Modifier.padding(start = 8.dp))
}

/** Compact Miuix top bar (editors, file manager, anything where vertical space is tight). */
@Composable
fun TopBar(
    title: String,
    subtitle: String? = null,
    onBack: (() -> Unit)? = { Nav.pop() },
    large: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {},
) {
    if (large) {
        TopAppBar(title = title, subtitle = subtitle ?: "", navigationIcon = { NavIcon(onBack) },
            actions = { actions(); Spacer(Modifier.width(8.dp)) }, defaultWindowInsetsPadding = false)
    } else {
        SmallTopAppBar(title = title, subtitle = subtitle ?: "", navigationIcon = { NavIcon(onBack) },
            actions = { actions(); Spacer(Modifier.width(8.dp)) }, defaultWindowInsetsPadding = false)
    }
}

/**
 * A Miuix Scaffold page. [large] gives the HyperOS large collapsing title; the content receives a
 * modifier carrying the nested-scroll connection, which the page's scrolling container must apply.
 */
@Composable
fun Page(
    title: String,
    subtitle: String? = null,
    large: Boolean = false,
    onBack: (() -> Unit)? = { Nav.pop() },
    actions: @Composable RowScope.() -> Unit = {},
    bottomBar: @Composable () -> Unit = {},
    content: @Composable ColumnScope.(scrollMod: Modifier) -> Unit,
) {
    val sb = MiuixScrollBehavior()
    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            if (large) TopAppBar(title = title, subtitle = subtitle ?: "", navigationIcon = { NavIcon(onBack) },
                actions = { actions(); Spacer(Modifier.width(8.dp)) }, scrollBehavior = sb, defaultWindowInsetsPadding = false)
            else SmallTopAppBar(title = title, subtitle = subtitle ?: "", navigationIcon = { NavIcon(onBack) },
                actions = { actions(); Spacer(Modifier.width(8.dp)) }, defaultWindowInsetsPadding = false)
        },
        bottomBar = bottomBar,
        contentWindowInsets = NoInsets,
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad)) {
            content(if (large) Modifier.nestedScroll(sb.nestedScrollConnection) else Modifier)
        }
    }
}

@Composable
fun IconBtn(icon: ImageVector, desc: String, onClick: () -> Unit, tint: Color = C.Text, enabled: Boolean = true, modifier: Modifier = Modifier) {
    MIconButton(onClick = onClick, enabled = enabled, modifier = modifier) {
        MIcon(icon, desc, tint = if (enabled) tint else C.Text3, modifier = Modifier.size(22.dp))
    }
}

@Composable
fun Line() = HorizontalDivider(color = C.Line, thickness = 0.6.dp)

@Composable
fun ListRow(
    title: String,
    sub: String? = null,
    icon: ImageVector? = null,
    iconTint: Color = C.Blue,
    selected: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    trailing: @Composable RowScope.() -> Unit = {},
    leading: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth()
            .background(if (selected) C.BlueSoft else Color.Transparent)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            leading()
            Spacer(Modifier.width(14.dp))
        } else if (icon != null) {
            MIcon(icon, null, tint = iconTint, modifier = Modifier.size(26.dp))
            Spacer(Modifier.width(14.dp))
        }
        Column(Modifier.weight(1f)) {
            MText(title, fontSize = 16.sp, color = C.Text, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
            if (sub != null) MText(sub, fontSize = 12.sp, color = C.Text3, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        trailing()
    }
}

/** HyperOS-style section title (Miuix SmallTitle). */
@Composable
fun Section(title: String) = SmallTitle(title, modifier = Modifier.padding(top = 6.dp))

/** A Miuix Card holding a group of rows, with the standard page margins. */
@Composable
fun CardGroup(title: String? = null, content: @Composable ColumnScope.() -> Unit) {
    if (title != null) Section(title)
    Card(Modifier.padding(horizontal = 12.dp).padding(bottom = 6.dp).fillMaxWidth(), insideMargin = PaddingValues(vertical = 4.dp), content = content)
}

/** A Miuix ArrowPreference row (the 0.9 name for SuperArrow). */
@Composable
fun ArrowRow(title: String, sub: String? = null, icon: ImageVector? = null, iconTint: Color = C.Blue, enabled: Boolean = true,
             trailingText: String? = null, onClick: () -> Unit) {
    ArrowPreference(
        title = title, summary = sub, enabled = enabled,
        startAction = icon?.let { { MIcon(it, null, tint = if (enabled) iconTint else C.Text3, modifier = Modifier.padding(end = 14.dp).size(24.dp)) } },
        endActions = { if (trailingText != null) MText(trailingText, fontSize = 13.sp, color = C.Text3) },
        onClick = onClick,
    )
}

@Composable
fun KV(k: String, v: String, mono: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 7.dp)) {
        MText(k, fontSize = 14.sp, color = C.Text2, modifier = Modifier.width(96.dp))
        androidx.compose.foundation.text.selection.SelectionContainer(Modifier.weight(1f)) {
            MText(v, color = C.Text, fontFamily = if (mono) FontFamily.Monospace else FontFamily.Default, fontSize = if (mono) 12.sp else 14.sp)
        }
    }
}

@Composable
fun PrimaryButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    TextButton(text, onClick, modifier = modifier, enabled = enabled, colors = ButtonDefaults.textButtonColorsPrimary())
}

@Composable
fun SecondaryButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    TextButton(text, onClick, modifier = modifier, enabled = enabled)
}

@Composable
fun CheckRow(text: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(if (checked) ToggleableState.On else ToggleableState.Off, { onChange(!checked) })
        Spacer(Modifier.width(8.dp))
        MText(text, fontSize = 14.sp, color = C.Text)
    }
}

@Composable
fun Field(value: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier, password: Boolean = false, singleLine: Boolean = true) {
    TextField(value, onChange, label = label, singleLine = singleLine, modifier = modifier.fillMaxWidth(),
        visualTransformation = if (password) androidx.compose.ui.text.input.PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        keyboardOptions = if (password) KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Password) else KeyboardOptions.Default)
}

@Composable
fun Centered(text: String, sub: String? = null, content: @Composable ColumnScope.() -> Unit = {}) {
    Column(Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        MText(text, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = C.Text2)
        if (sub != null) MText(sub, fontSize = 12.sp, color = C.Text3, modifier = Modifier.padding(top = 6.dp))
        content()
    }
}

@Composable
fun Loading(text: String = "加载中…") {
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        InfiniteProgressIndicator(color = C.Blue, size = 30.dp)
        MText(text, fontSize = 12.sp, color = C.Text3, modifier = Modifier.padding(top = 12.dp))
    }
}

/** A placeholder for features that are deliberately not in this release. */
@Composable
fun ComingSoon(name: String) = Centered("$name：功能开发中", "将在后续版本提供")

@Composable
fun BusyOverlay(msg: String, progress: String?) {
    Dialog(onDismissRequest = {}, properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false)) {
        Column(Modifier.background(C.Card, RoundedCornerShape(20.dp)).padding(24.dp).width(260.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            InfiniteProgressIndicator(color = C.Blue, size = 30.dp)
            MText(msg, fontSize = 15.sp, color = C.Text, modifier = Modifier.padding(top = 14.dp))
            val bars = Ui.busyBars.value
            if (bars != null) {
                MText(bars.file, fontSize = 12.sp, color = C.Text2, maxLines = 1, overflow = TextOverflow.MiddleEllipsis, modifier = Modifier.padding(top = 10.dp).fillMaxWidth())
                androidx.compose.material3.LinearProgressIndicator(progress = { bars.fileFrac }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp), color = C.Blue, trackColor = C.Fill)
                MText(bars.totalText, fontSize = 12.sp, color = C.Text3, modifier = Modifier.padding(top = 10.dp).fillMaxWidth())
                androidx.compose.material3.LinearProgressIndicator(progress = { bars.totalFrac }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp), color = C.Blue, trackColor = C.Fill)
            } else if (progress != null) MText(progress, fontSize = 12.sp, color = C.Text3, maxLines = 2, overflow = TextOverflow.MiddleEllipsis, modifier = Modifier.padding(top = 4.dp))
            Spacer(Modifier.height(12.dp))
            TextButton("取消", { Ui.busyJob?.cancel() }, modifier = Modifier.fillMaxWidth())
        }
    }
}

// ---- dialogs (Miuix WindowDialog = the 0.9 SuperDialog) ------------------------------------------

@Composable
fun MxDialog(title: String, summary: String? = null, content: @Composable ColumnScope.() -> Unit) {
    // Rendered inside DialogHost (Motion.kt), which supplies the scrim and the enter / exit animation.
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp)
            .shadow(24.dp, RoundedCornerShape(30.dp), clip = false)
            .background(C.Card, RoundedCornerShape(30.dp))
            .clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null) {}
            .padding(horizontal = 24.dp, vertical = 22.dp),
    ) {
        MText(title, fontSize = 19.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, color = C.Text,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.fillMaxWidth())
        if (summary != null) MText(summary, fontSize = 14.sp, color = C.Text2, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
        Spacer(Modifier.height(14.dp))
        content()
    }
}

/** HyperOS dialog button row: neutral cancel + primary confirm, equal width. */
@Composable
fun DialogButtons(ok: String?, danger: Boolean = false, cancel: String? = "取消", onCancel: () -> Unit = Ui::dismiss, onOk: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (cancel != null) TextButton(cancel, onCancel, modifier = Modifier.weight(1f))
        if (ok != null) TextButton(ok, onOk, modifier = Modifier.weight(1f),
            colors = if (danger) ButtonDefaults.textButtonColorsPrimary(color = C.Red) else ButtonDefaults.textButtonColorsPrimary())
    }
}

@Composable
fun MessageDialog(title: String, text: String, extra: List<Pair<String, () -> Unit>> = emptyList()) {
    MxDialog(title) {
        androidx.compose.foundation.text.selection.SelectionContainer {
            MText(text, fontSize = 15.sp, color = C.Text2, modifier = Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()))
        }
        if (extra.isEmpty()) DialogButtons("好", cancel = null) { Ui.dismiss() }
        else {
            // More than one action: the extra ones sit full-width above the usual 好 / primary pair.
            extra.drop(1).reversed().forEach { (label, act) ->
                TextButton(label, { Ui.dismiss(); act() }, modifier = Modifier.fillMaxWidth().padding(top = 10.dp))
            }
            val e = extra.first()
            DialogButtons(e.first, cancel = "好") { Ui.dismiss(); e.second() }
        }
    }
}

@Composable
fun ConfirmDialog(title: String, text: String, ok: String, danger: Boolean, onOk: () -> Unit) {
    MxDialog(title) {
        MText(text, fontSize = 15.sp, color = C.Text2, modifier = Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()))
        DialogButtons(ok, danger) { Ui.dismiss(); onOk() }
    }
}

@Composable
fun InputDialog(title: String, initial: String, hint: String, ok: String, onOk: (String) -> Unit) {
    var v by remember { mutableStateOf(TextFieldValue(initial, TextRange(0, initial.substringBeforeLast('.', initial).length))) }
    val fr = remember { FocusRequester() }
    MxDialog(title) {
        TextField(v, { v = it }, singleLine = true, label = hint, useLabelAsPlaceholder = hint.isNotEmpty(),
            modifier = Modifier.fillMaxWidth().focusRequester(fr))
        LaunchedEffect(Unit) { try { fr.requestFocus() } catch (_: Exception) {} }
        DialogButtons(ok) { Ui.dismiss(); onOk(v.text) }
    }
}

@Composable
fun ChoiceDialog(title: String, options: List<String>, onPick: (Int) -> Unit) {
    MxDialog(title) {
        LazyColumn(Modifier.heightIn(max = 440.dp)) {
            itemsIndexed(options) { i, o ->
                MText(o, fontSize = 16.sp, color = C.Text, modifier = Modifier.fillMaxWidth().pressScale()
                    .clip(RoundedCornerShape(14.dp)).clickable { Ui.dismiss(); onPick(i) }.padding(vertical = 13.dp, horizontal = 12.dp)
                    .appearIn(i))
            }
        }
        DialogButtons(null)
    }
}

@Composable
fun BottomAction(icon: ImageVector, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    Column(Modifier.clickable(enabled = enabled, onClick = onClick).padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        MIcon(icon, label, tint = if (enabled) C.Text else C.Text3, modifier = Modifier.size(22.dp))
        MText(label, fontSize = 11.sp, color = if (enabled) C.Text2 else C.Text3)
    }
}

/** Miuix-styled bottom action bar: card-coloured, hairline on top. */
@Composable
fun BottomBar(content: @Composable RowScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().background(C.Card)) {
        Line()
        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.SpaceEvenly, content = content)
    }
}

@Composable
fun Chip(text: String, on: Boolean, onClick: () -> Unit) {
    Box(Modifier.padding(end = 8.dp).background(if (on) C.BlueSoft else C.Fill, RoundedCornerShape(16.dp))
        .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 6.dp)) {
        MText(text, fontSize = 13.sp, color = if (on) C.Blue else C.Text2)
    }
}

/** Small "开发中" tag used on disabled tool rows. */
@Composable
fun DevTag() = MText("开发中", fontSize = 11.sp, color = C.Text3,
    modifier = Modifier.background(C.Fill, RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 2.dp))
