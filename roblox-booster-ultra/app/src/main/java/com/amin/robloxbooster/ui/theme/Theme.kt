package com.amin.robloxbooster.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.amin.robloxbooster.R

data class Accent(
    val id: String,
    val nameRes: Int,
    val color: Color,
    val glow: Color
)

object Accents {
    val all = listOf(
        Accent("red", R.string.set_accent_red, Color(0xFFFF2E4D), Color(0x59FF2E4D)),
        Accent("crimson", R.string.set_accent_crimson, Color(0xFFE11D48), Color(0x59E11D48)),
        Accent("orange", R.string.set_accent_orange, Color(0xFFF97316), Color(0x59F97316)),
        Accent("green", R.string.set_accent_green, Color(0xFF22C55E), Color(0x5922C55E)),
        Accent("blue", R.string.set_accent_blue, Color(0xFF3B82F6), Color(0x593B82F6)),
        Accent("violet", R.string.set_accent_violet, Color(0xFFA855F7), Color(0x59A855F7))
    )

    fun byId(id: String): Accent = all.find { it.id == id } ?: all.first()
}

private val DarkScheme = darkColorScheme(
    primary = Color(0xFFFF2E4D),
    onPrimary = Color.White,
    primaryContainer = Color(0xFF3A1018),
    onPrimaryContainer = Color(0xFFFFD9DD),
    secondary = Color(0xFFFF6B7E),
    onSecondary = Color.Black,
    background = Color(0xFF0A0A0C),
    onBackground = Color(0xFFE6E1E5),
    surface = Color(0xFF141418),
    onSurface = Color(0xFFE6E1E5),
    surfaceVariant = Color(0xFF1D1D22),
    onSurfaceVariant = Color(0xFFCAC4D0),
    outline = Color(0xFF3A3A40),
    error = Color(0xFFFFB4AB),
    onError = Color.Black
)

private val LightScheme = lightColorScheme(
    primary = Color(0xFFD01A3B),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFD9DD),
    onPrimaryContainer = Color(0xFF40010C),
    secondary = Color(0xFFC5003B),
    onSecondary = Color.White,
    background = Color(0xFFF7F7FA),
    onBackground = Color(0xFF1B1B1F),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF1B1B1F),
    surfaceVariant = Color(0xFFECECF2),
    onSurfaceVariant = Color(0xFF45464C),
    outline = Color(0xFF75767C),
    error = Color(0xFFBA1A1A),
    onError = Color.White
)

private val BoosterTypography = Typography(
    headlineSmall = TextStyle(fontWeight = FontWeight.Bold, fontSize = 24.sp),
    titleLarge = TextStyle(fontWeight = FontWeight.Bold, fontSize = 20.sp),
    titleMedium = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 16.sp),
    titleSmall = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 14.sp),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp),
    labelLarge = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 14.sp),
    labelMedium = TextStyle(fontWeight = FontWeight.Medium, fontSize = 12.sp),
    labelSmall = TextStyle(fontSize = 11.sp)
)

/**
 * Premium black/red gaming theme with user-selectable neon accent.
 * Dark follows system unless the user forces a mode in Settings.
 */
@Composable
fun BoosterTheme(
    accentId: String,
    darkTheme: Boolean = isSystemInDarkTheme(),
    forceDark: Boolean = true,
    content: @Composable () -> Unit
) {
    val accent = Accents.byId(accentId)
    val base = if (darkTheme || forceDark) DarkScheme else LightScheme
    val colors = base.copy(
        primary = accent.color,
        secondary = accent.color.copy(alpha = 0.85f),
        primaryContainer = accent.color.copy(alpha = 0.18f),
        onPrimaryContainer = if (darkTheme || forceDark) Color.White else Color(0xFF2B0009)
    )
    MaterialTheme(
        colorScheme = colors,
        typography = BoosterTypography,
        content = content
    )
}
