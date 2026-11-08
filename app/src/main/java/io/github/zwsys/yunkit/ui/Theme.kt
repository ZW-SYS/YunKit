package io.github.zwsys.yunkit.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object C {
    val Blue = Color(0xFF1677FF)
    val BlueSoft = Color(0xFFE8F1FF)
    val Text = Color(0xFF1F2329)
    val Text2 = Color(0xFF646A73)
    val Text3 = Color(0xFF8F959E)
    val Line = Color(0xFFE5E6EB)
    val Fill = Color(0xFFF5F6F7)
    val Green = Color(0xFF1A7F37)
    val GreenSoft = Color(0xFFE6F6EA)
    val Red = Color(0xFFD1242F)
    val RedSoft = Color(0xFFFFEBE9)
    val Purple = Color(0xFF8250DF)
    val Orange = Color(0xFFBF8700)
}

private val scheme = lightColorScheme(
    primary = C.Blue, onPrimary = Color.White,
    primaryContainer = C.BlueSoft, onPrimaryContainer = C.Blue,
    secondary = C.Blue, onSecondary = Color.White,
    secondaryContainer = C.BlueSoft, onSecondaryContainer = C.Blue,
    tertiary = C.Blue,
    background = Color.White, onBackground = C.Text,
    surface = Color.White, onSurface = C.Text,
    surfaceVariant = C.Fill, onSurfaceVariant = C.Text2,
    surfaceContainer = Color.White, surfaceContainerLow = Color.White, surfaceContainerHigh = Color.White,
    surfaceContainerHighest = C.Fill, surfaceContainerLowest = Color.White,
    surfaceTint = Color.White,
    outline = C.Line, outlineVariant = C.Line,
    error = C.Red, onError = Color.White,
)

private val typo = Typography(
    headlineLarge = TextStyle(fontSize = 32.sp, fontWeight = FontWeight.Bold, color = C.Text, lineHeight = 40.sp),
    headlineSmall = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = C.Text),
    titleLarge = TextStyle(fontSize = 19.sp, fontWeight = FontWeight.SemiBold, color = C.Text),
    titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Medium, color = C.Text),
    bodyLarge = TextStyle(fontSize = 16.sp, color = C.Text, lineHeight = 23.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, color = C.Text, lineHeight = 20.sp),
    bodySmall = TextStyle(fontSize = 12.sp, color = C.Text2, lineHeight = 16.sp),
    labelLarge = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Medium),
)

@Composable
fun YunKitTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = scheme, typography = typo, content = content)
}

/** Syntax colours: muted, readable on white, blue stays the only "accent". */
object SyntaxColors {
    val Keyword = Color(0xFF1A56C4)
    val String = Color(0xFF1A7F37)
    val Comment = Color(0xFF8F959E)
    val Number = Color(0xFFB35900)
    val Type = Color(0xFF8250DF)
    val Directive = Color(0xFFC4314B)
    val Register = Color(0xFF0E7490)
    val Tag = Color(0xFF1A56C4)
    val Attr = Color(0xFF8250DF)
}
