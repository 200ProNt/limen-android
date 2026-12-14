package app.limen.chat.ui

import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.lerp
import app.limen.chat.settings.AppFont
import app.limen.chat.settings.Palette
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import android.os.Build
import app.limen.chat.MainActivity
import app.limen.chat.settings.Settings
import app.limen.chat.settings.Theme

private val light = lightColorScheme(
    primary = Color(0xFF505F9C), onPrimary = Color.White,
    primaryContainer = Color(0xFFE0E5FF), onPrimaryContainer = Color(0xFF24315D),
    secondaryContainer = Color(0xFFE6EAF8), onSecondaryContainer = Color(0xFF242B47),
    secondary = Color(0xFF525D78), surface = Color(0xFFF9FAFE), background = Color(0xFFF9FAFE),
    onSurface = Color(0xFF202330), onSurfaceVariant = Color(0xFF596075),
    surfaceVariant = Color(0xFFE7EAF3), surfaceContainer = Color(0xFFEEF0F8),
    surfaceContainerLow = Color(0xFFF3F5FB), surfaceContainerHigh = Color(0xFFE5E9F4),
    outline = Color(0xFF747B90), outlineVariant = Color(0xFFD7DBE9),
)

private val dark = darkColorScheme(
    primary = Color(0xFFAEBEF5), onPrimary = Color(0xFF162448),
    primaryContainer = Color(0xFF343F65), onPrimaryContainer = Color(0xFFE0E7FF),
    secondaryContainer = Color(0xFF2C3349), onSecondaryContainer = Color(0xFFE7ECFF),
    surface = Color(0xFF131419), background = Color(0xFF131419),
    onSurface = Color(0xFFF1F2F9), onSurfaceVariant = Color(0xFFB2B7C7),
    surfaceVariant = Color(0xFF333640), surfaceContainer = Color(0xFF21232C),
    surfaceContainerLow = Color(0xFF191B22), surfaceContainerHigh = Color(0xFF2C2F3A),
    outline = Color(0xFF9096A8), outlineVariant = Color(0xFF373A47),
)

internal val AppFont.family get() = when (this) {
    AppFont.SYSTEM -> FontFamily.Default
    AppFont.SERIF -> FontFamily.Serif
    AppFont.MONO -> FontFamily.Monospace
}

internal fun Palette.accent(night: Boolean): Color = when (this) {
    Palette.IRIS -> if (night) dark.primary else light.primary
    Palette.PINE -> if (night) Color(0xFF91D4B5) else Color(0xFF21654E)
    Palette.ROSE -> if (night) Color(0xFFF0ABC3) else Color(0xFF933C61)
    Palette.SAND -> if (night) Color(0xFFE7C899) else Color(0xFF805823)
    Palette.SEA -> if (night) Color(0xFF8FCEE6) else Color(0xFF236480)
}

private fun Palette.scheme(night: Boolean): ColorScheme {
    val base = if (night) dark else light
    if (this == Palette.IRIS) return base
    val accent = accent(night)
    val paper = if (night) Color(0xFF101012) else Color(0xFFFFFEFD)
    fun tint(fraction: Float) = lerp(paper, accent, fraction)
    val ink = if (night) Color(0xFFF6F5F5) else Color(0xFF202123)
    return base.copy(
        primary = accent, onPrimary = paper, secondary = accent, onSecondary = paper,
        primaryContainer = tint(if (night) .29f else .15f), onPrimaryContainer = ink,
        secondaryContainer = tint(if (night) .21f else .11f), onSecondaryContainer = ink,
        background = tint(.033f), surface = tint(.033f), onSurface = ink, onBackground = ink,
        surfaceContainerLow = tint(.065f), surfaceContainer = tint(.095f),
        surfaceContainerHigh = tint(.14f), surfaceContainerHighest = tint(.18f), surfaceVariant = tint(.14f),
        onSurfaceVariant = lerp(ink, accent, .35f), outlineVariant = tint(.23f), outline = tint(.72f),
        surfaceTint = accent, inversePrimary = this.accent(!night),
    )
}

@Composable
fun LimenTheme(settings: Settings, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val isDark = settings.theme == Theme.AMOLED || settings.theme == Theme.DARK ||
        (settings.theme == Theme.SYSTEM && isSystemInDarkTheme())
    val base = when {
        settings.dynamicColors && Build.VERSION.SDK_INT >= 31 && isDark -> dynamicDarkColorScheme(context)
        settings.dynamicColors && Build.VERSION.SDK_INT >= 31 -> dynamicLightColorScheme(context)
        else -> settings.palette.scheme(isDark)
    }
    val colors = if (settings.theme == Theme.AMOLED) {
        base.copy(
            background = Color.Black, surface = Color.Black, surfaceContainerLow = Color(0xFF121212),
            surfaceContainer = Color(0xFF171717), surfaceContainerHigh = Color(0xFF222222),
        )
    } else base
    SideEffect {
        val style = if (isDark) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        else SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
        (context as? MainActivity)?.enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
    }
    val typography = remember(settings.font) {
        val t = Typography()
        val family = settings.font.family
        val display = if (settings.font == AppFont.SYSTEM) FontFamily.Serif else family
        t.copy(
            displayLarge = t.displayLarge.copy(fontFamily = family),
            displayMedium = t.displayMedium.copy(fontFamily = family),
            displaySmall = t.displaySmall.copy(fontFamily = display),
            headlineLarge = t.headlineLarge.copy(fontFamily = family),
            headlineMedium = t.headlineMedium.copy(fontFamily = display),
            headlineSmall = t.headlineSmall.copy(fontFamily = family),
            titleLarge = t.titleLarge.copy(fontFamily = family, fontWeight = FontWeight.SemiBold),
            titleMedium = t.titleMedium.copy(fontFamily = family),
            titleSmall = t.titleSmall.copy(fontFamily = family),
            bodyLarge = t.bodyLarge.copy(fontFamily = family),
            bodyMedium = t.bodyMedium.copy(fontFamily = family),
            bodySmall = t.bodySmall.copy(fontFamily = family),
            labelLarge = t.labelLarge.copy(fontFamily = family),
            labelMedium = t.labelMedium.copy(fontFamily = family),
            labelSmall = t.labelSmall.copy(fontFamily = family),
        )
    }
    MaterialTheme(colorScheme = colors, typography = typography, content = content)
}
