package io.github.zwsys.yunkit.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.darkColorScheme as miuixDark
import top.yukonga.miuix.kmp.theme.lightColorScheme as miuixLight

/**
 * App colours. Since 1.0.2 every value is read from the Miuix colour scheme (HyperOS look), so the
 * whole app follows the system light / dark mode. Names are kept from 1.0.1 so screens stay readable.
 */
object C {
    /** Accent (Miuix primary). */
    val Blue: Color @Composable @ReadOnlyComposable get() = MiuixTheme.colorScheme.primary
    /** Soft accent fill (selection, active pane path). Works on light and dark backgrounds. */
    val BlueSoft: Color @Composable @ReadOnlyComposable get() = MiuixTheme.colorScheme.primary.copy(alpha = 0.14f)
    val Text: Color @Composable @ReadOnlyComposable get() = MiuixTheme.colorScheme.onSurface
    val Text2: Color @Composable @ReadOnlyComposable get() = MiuixTheme.colorScheme.onSurfaceSecondary
    val Text3: Color @Composable @ReadOnlyComposable get() = MiuixTheme.colorScheme.onSurfaceVariantSummary
    val Line: Color @Composable @ReadOnlyComposable get() = MiuixTheme.colorScheme.dividerLine
    /** Input / chip / gutter fill. */
    val Fill: Color @Composable @ReadOnlyComposable get() = MiuixTheme.colorScheme.secondaryContainer
    /** Page background (Miuix surface: light grey / black). */
    val Bg: Color @Composable @ReadOnlyComposable get() = MiuixTheme.colorScheme.surface
    /** Card / list background (Miuix surfaceContainer: white / dark grey). */
    val Card: Color @Composable @ReadOnlyComposable get() = MiuixTheme.colorScheme.surfaceContainer
    val Red: Color @Composable @ReadOnlyComposable get() = MiuixTheme.colorScheme.error
    val RedSoft: Color @Composable @ReadOnlyComposable get() = MiuixTheme.colorScheme.error.copy(alpha = 0.14f)
    val Green: Color @Composable @ReadOnlyComposable get() = if (SyntaxColors.dark) Color(0xFF4AC26B) else Color(0xFF1A7F37)
    val GreenSoft: Color @Composable @ReadOnlyComposable get() = Green.copy(alpha = 0.14f)
    val Purple: Color @Composable @ReadOnlyComposable get() = if (SyntaxColors.dark) Color(0xFFB392F0) else Color(0xFF8250DF)
    val Orange: Color @Composable @ReadOnlyComposable get() = if (SyntaxColors.dark) Color(0xFFE3B341) else Color(0xFFBF8700)
}

private val typo = Typography(
    headlineLarge = TextStyle(fontSize = 32.sp, fontWeight = FontWeight.Bold, lineHeight = 40.sp),
    headlineSmall = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.SemiBold),
    titleLarge = TextStyle(fontSize = 19.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Medium),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 23.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp),
    labelLarge = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Medium),
)

/**
 * Miuix theme following the system dark mode. A Material3 theme is nested inside with colours mapped
 * from the Miuix scheme, so the few remaining Material3 pieces (plain Text, selection handles) match.
 */
/**
 * Appearance chosen in the drawer header (sun / moon) and in 设置: light, dark or follow the system,
 * plus an accent colour. Saved in Prefs; changes apply at once.
 */
object Look {
    /** 0 = follow system, 1 = light, 2 = dark. */
    var mode by androidx.compose.runtime.mutableIntStateOf(io.github.zwsys.yunkit.fs.Prefs.themeMode)
        private set
    var accent by androidx.compose.runtime.mutableIntStateOf(io.github.zwsys.yunkit.fs.Prefs.accent)
        private set
    fun chooseMode(m: Int) { mode = m; io.github.zwsys.yunkit.fs.Prefs.themeMode = m }
    fun chooseAccent(i: Int) { accent = i.coerceIn(0, accents.lastIndex); io.github.zwsys.yunkit.fs.Prefs.accent = accent }
    /** name, light colour, dark colour */
    val accents = listOf(
        Triple("云匣蓝", Color(0xFF3482FF), Color(0xFF3482FF)),
        Triple("天青", Color(0xFF0A9BB5), Color(0xFF2CC2DB)),
        Triple("竹绿", Color(0xFF1E9E5A), Color(0xFF35C57A)),
        Triple("琥珀", Color(0xFFD9822B), Color(0xFFF0A04B)),
        Triple("中国红", Color(0xFFD7263D), Color(0xFFF04E61)),
        Triple("樱粉", Color(0xFFD8578C), Color(0xFFF07AAA)),
        Triple("紫罗兰", Color(0xFF7B5CE5), Color(0xFF9C84F2)),
        Triple("墨灰", Color(0xFF4B5563), Color(0xFF9CA3AF)),
    )
}

@Composable
fun YunKitTheme(content: @Composable () -> Unit) {
    val sys = isSystemInDarkTheme()
    val dark = when (Look.mode) { 1 -> false; 2 -> true; else -> sys }
    SyntaxColors.dark = dark
    val acc = Look.accent
    val mx = remember(dark, acc) {
        val a = Look.accents[acc.coerceIn(0, Look.accents.lastIndex)]
        val c = if (dark) a.third else a.second
        if (acc == 0) { if (dark) miuixDark() else miuixLight() }
        else if (dark) miuixDark(primary = c, primaryVariant = c, primaryContainer = c.copy(alpha = 0.85f), disabledPrimary = c.copy(alpha = 0.4f), disabledPrimaryButton = c.copy(alpha = 0.4f), disabledPrimarySlider = c.copy(alpha = 0.4f))
        else miuixLight(primary = c, primaryVariant = c, primaryContainer = c.copy(alpha = 0.85f), disabledPrimary = c.copy(alpha = 0.35f), disabledPrimaryButton = c.copy(alpha = 0.35f), disabledPrimarySlider = c.copy(alpha = 0.35f))
    }
    androidx.compose.runtime.LaunchedEffect(dark) {
        io.github.zwsys.yunkit.MainActivity.activity()?.let { a ->
            val c = androidx.core.view.WindowCompat.getInsetsController(a.window, a.window.decorView)
            c.isAppearanceLightStatusBars = !dark; c.isAppearanceLightNavigationBars = !dark
        }
    }
    MiuixTheme(colors = mx) {
        val m = remember(dark) {
            val base = if (dark) androidx.compose.material3.darkColorScheme() else androidx.compose.material3.lightColorScheme()
            base.copy(
                primary = mx.primary, onPrimary = mx.onPrimary,
                primaryContainer = mx.primary.copy(alpha = 0.14f), onPrimaryContainer = mx.primary,
                secondary = mx.primary, onSecondary = mx.onPrimary,
                secondaryContainer = mx.secondaryContainer, onSecondaryContainer = mx.onSurface,
                tertiary = mx.primary,
                background = mx.surface, onBackground = mx.onSurface,
                surface = mx.surfaceContainer, onSurface = mx.onSurface,
                surfaceVariant = mx.secondaryContainer, onSurfaceVariant = mx.onSurfaceSecondary,
                surfaceContainer = mx.surfaceContainer, surfaceContainerLow = mx.surfaceContainer, surfaceContainerHigh = mx.surfaceContainer,
                surfaceContainerHighest = mx.secondaryContainer, surfaceContainerLowest = mx.surfaceContainer,
                surfaceTint = mx.surfaceContainer,
                outline = mx.dividerLine, outlineVariant = mx.dividerLine,
                error = mx.error, onError = mx.onError,
            )
        }
        MaterialTheme(colorScheme = m, typography = typo) {
            CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides mx.onSurface) { content() }
        }
    }
}

/** Syntax colours: muted, readable on the light page and (since 1.0.2) on the dark page too. */
object SyntaxColors {
    private val darkState = androidx.compose.runtime.mutableStateOf(false)
    var dark: Boolean
        get() = darkState.value
        set(v) { if (darkState.value != v) darkState.value = v }
    val Keyword get() = if (dark) Color(0xFF6CB6FF) else Color(0xFF1A56C4)
    val String get() = if (dark) Color(0xFF7EE787) else Color(0xFF1A7F37)
    val Comment get() = if (dark) Color(0xFF8B949E) else Color(0xFF8F959E)
    val Number get() = if (dark) Color(0xFFFFA657) else Color(0xFFB35900)
    val Type get() = if (dark) Color(0xFFD2A8FF) else Color(0xFF8250DF)
    val Directive get() = if (dark) Color(0xFFFF7B72) else Color(0xFFC4314B)
    val Register get() = if (dark) Color(0xFF56D4DD) else Color(0xFF0E7490)
    val Tag get() = if (dark) Color(0xFF6CB6FF) else Color(0xFF1A56C4)
    val Attr get() = if (dark) Color(0xFFD2A8FF) else Color(0xFF8250DF)
}
