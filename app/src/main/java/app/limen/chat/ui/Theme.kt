package app.limen.chat.ui

import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import android.os.Build
import app.limen.chat.MainActivity
import app.limen.chat.settings.Settings
import app.limen.chat.settings.Theme

private val light = lightColorScheme(
    primary = Color(0xFF176B54), onPrimary = Color.White,
    primaryContainer = Color(0xFFBBEAD7), onPrimaryContainer = Color(0xFF102E23),
    secondary = Color(0xFF49655B), surface = Color(0xFFF9FAF6), background = Color(0xFFF9FAF6),
    onSurface = Color(0xFF182521), onSurfaceVariant = Color(0xFF43564D),
    surfaceVariant = Color(0xFFE0EAE2), surfaceContainer = Color(0xFFEDF1EC),
    surfaceContainerLow = Color(0xFFF2F5F0), surfaceContainerHigh = Color(0xFFE6EFE8),
    outline = Color(0xFF62766B), outlineVariant = Color(0xFFCCD9CF),
)

private val dark = darkColorScheme(
    primary = Color(0xFF91DABC), onPrimary = Color(0xFF06382A),
    primaryContainer = Color(0xFF204B3B), onPrimaryContainer = Color(0xFFBEF1D9),
    surface = Color(0xFF131C18), background = Color(0xFF131C18),
    onSurface = Color(0xFFE6EEE8), onSurfaceVariant = Color(0xFFC1D1C6),
    surfaceVariant = Color(0xFF2C3D35), surfaceContainer = Color(0xFF202C26),
    surfaceContainerLow = Color(0xFF1A2520), surfaceContainerHigh = Color(0xFF26362D),
    outline = Color(0xFF8A9B90), outlineVariant = Color(0xFF405248),
)

@Composable
fun LimenTheme(settings: Settings, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val isDark = settings.theme == Theme.AMOLED || settings.theme == Theme.DARK ||
        (settings.theme == Theme.SYSTEM && isSystemInDarkTheme())
    val base = when {
        settings.dynamicColors && Build.VERSION.SDK_INT >= 31 && isDark -> dynamicDarkColorScheme(context)
        settings.dynamicColors && Build.VERSION.SDK_INT >= 31 -> dynamicLightColorScheme(context)
        isDark -> dark
        else -> light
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
    val typography = Typography()
    MaterialTheme(
        colorScheme = colors,
        typography = typography.copy(
            displaySmall = typography.displaySmall.copy(fontFamily = FontFamily.Serif),
            headlineMedium = typography.headlineMedium.copy(fontFamily = FontFamily.Serif),
            titleLarge = typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
        ),
        content = content,
    )
}

