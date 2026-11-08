package io.github.zwsys.yunkit.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

@Composable
fun TopBar(
    title: String,
    subtitle: String? = null,
    onBack: (() -> Unit)? = { Nav.pop() },
    large: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Column(Modifier.fillMaxWidth().background(Color.White)) {
        Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (onBack != null) IconBtn(Ic.Back, "返回", onBack) else Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f).padding(start = 4.dp)) {
                if (!large) {
                    Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                }
            }
            actions()
        }
        if (large) {
            Text(title, style = MaterialTheme.typography.headlineLarge, modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 4.dp))
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp))
        }
    }
}

@Composable
fun IconBtn(icon: ImageVector, desc: String, onClick: () -> Unit, tint: Color = C.Text, enabled: Boolean = true) {
    IconButton(onClick = onClick, enabled = enabled) {
        Icon(icon, desc, tint = if (enabled) tint else C.Text3, modifier = Modifier.size(22.dp))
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
            .background(if (selected) C.BlueSoft else Color.White)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            leading()
            Spacer(Modifier.width(14.dp))
        } else if (icon != null) {
            Icon(icon, null, tint = iconTint, modifier = Modifier.size(26.dp))
            Spacer(Modifier.width(14.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
            if (sub != null) Text(sub, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        trailing()
    }
}

@Composable
fun Section(title: String) {
    Text(title, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium, color = C.Blue),
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 6.dp))
}

@Composable
fun KV(k: String, v: String, mono: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)) {
        Text(k, style = MaterialTheme.typography.bodyMedium.copy(color = C.Text2), modifier = Modifier.width(96.dp))
        androidx.compose.foundation.text.selection.SelectionContainer(Modifier.weight(1f)) {
            Text(v, style = MaterialTheme.typography.bodyMedium.copy(fontFamily = if (mono) FontFamily.Monospace else FontFamily.Default, fontSize = if (mono) 12.sp else 14.sp))
        }
    }
}

@Composable
fun PrimaryButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    Button(onClick, modifier = modifier.heightIn(min = 46.dp), enabled = enabled, shape = RoundedCornerShape(10.dp),
        colors = ButtonDefaults.buttonColors(containerColor = C.Blue)) { Text(text) }
}

@Composable
fun SecondaryButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    OutlinedButton(onClick, modifier = modifier.heightIn(min = 46.dp), enabled = enabled, shape = RoundedCornerShape(10.dp)) { Text(text, color = C.Blue) }
}

@Composable
fun CheckRow(text: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked, onChange)
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
fun Field(value: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier, password: Boolean = false, singleLine: Boolean = true) {
    OutlinedTextField(value, onChange, label = { Text(label) }, singleLine = singleLine, modifier = modifier.fillMaxWidth(),
        visualTransformation = if (password) androidx.compose.ui.text.input.PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        keyboardOptions = if (password) KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Password) else KeyboardOptions.Default)
}

@Composable
fun Centered(text: String, sub: String? = null, content: @Composable ColumnScope.() -> Unit = {}) {
    Column(Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text(text, style = MaterialTheme.typography.titleMedium.copy(color = C.Text2))
        if (sub != null) Text(sub, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
        content()
    }
}

@Composable
fun Loading(text: String = "加载中…") {
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        CircularProgressIndicator(color = C.Blue, strokeWidth = 2.5.dp, modifier = Modifier.size(32.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 12.dp))
    }
}

/** A placeholder for features that are deliberately not in this release. */
@Composable
fun ComingSoon(name: String) = Centered("$name：功能开发中", "将在后续版本提供")

@Composable
fun BusyOverlay(msg: String, progress: String?) {
    Dialog(onDismissRequest = {}, properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false)) {
        Column(Modifier.background(Color.White, RoundedCornerShape(14.dp)).padding(24.dp).width(260.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(color = C.Blue, strokeWidth = 2.5.dp, modifier = Modifier.size(30.dp))
            Text(msg, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 14.dp))
            if (progress != null) Text(progress, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.MiddleEllipsis, modifier = Modifier.padding(top = 4.dp))
            TextButton(onClick = { Ui.busyJob?.cancel() }) { Text("取消", color = C.Text2) }
        }
    }
}

@Composable
fun MessageDialog(title: String, text: String) {
    AlertDialog(onDismissRequest = Ui::dismiss, containerColor = Color.White,
        title = { Text(title) },
        text = { androidx.compose.foundation.text.selection.SelectionContainer { Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) } },
        confirmButton = { TextButton(Ui::dismiss) { Text("好", color = C.Blue) } })
}


@Composable
fun ConfirmDialog(title: String, text: String, ok: String, danger: Boolean, onOk: () -> Unit) {
    AlertDialog(onDismissRequest = Ui::dismiss, containerColor = Color.White,
        title = { Text(title) }, text = { Text(text, style = MaterialTheme.typography.bodyMedium) },
        confirmButton = { TextButton({ Ui.dismiss(); onOk() }) { Text(ok, color = if (danger) C.Red else C.Blue) } },
        dismissButton = { TextButton(Ui::dismiss) { Text("取消", color = C.Text2) } })
}

@Composable
fun InputDialog(title: String, initial: String, hint: String, ok: String, onOk: (String) -> Unit) {
    var v by remember { mutableStateOf(TextFieldValue(initial, TextRange(0, initial.substringBeforeLast('.', initial).length))) }
    val fr = remember { FocusRequester() }
    AlertDialog(onDismissRequest = Ui::dismiss, containerColor = Color.White,
        title = { Text(title) },
        text = {
            OutlinedTextField(v, { v = it }, singleLine = true, placeholder = { if (hint.isNotEmpty()) Text(hint) },
                modifier = Modifier.fillMaxWidth().focusRequester(fr))
            LaunchedEffect(Unit) { fr.requestFocus() }
        },
        confirmButton = { TextButton({ Ui.dismiss(); onOk(v.text) }) { Text(ok, color = C.Blue) } },
        dismissButton = { TextButton(Ui::dismiss) { Text("取消", color = C.Text2) } })
}

@Composable
fun ChoiceDialog(title: String, options: List<String>, onPick: (Int) -> Unit) {
    AlertDialog(onDismissRequest = Ui::dismiss, containerColor = Color.White,
        title = { Text(title) },
        text = {
            LazyColumn(Modifier.heightIn(max = 440.dp)) {
                itemsIndexed(options) { i, o ->
                    Text(o, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.fillMaxWidth()
                        .clickable { Ui.dismiss(); onPick(i) }.padding(vertical = 13.dp, horizontal = 4.dp))
                }
            }
        },
        confirmButton = { TextButton(Ui::dismiss) { Text("取消", color = C.Text2) } })
}

@Composable
fun BottomAction(icon: ImageVector, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    Column(Modifier.clickable(enabled = enabled, onClick = onClick).padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, label, tint = if (enabled) C.Text else C.Text3, modifier = Modifier.size(22.dp))
        Text(label, fontSize = 11.sp, color = if (enabled) C.Text2 else C.Text3)
    }
}

@Composable
fun Chip(text: String, on: Boolean, onClick: () -> Unit) {
    Box(Modifier.padding(end = 8.dp).background(if (on) C.BlueSoft else C.Fill, RoundedCornerShape(16.dp))
        .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 6.dp)) {
        Text(text, fontSize = 13.sp, color = if (on) C.Blue else C.Text2)
    }
}
