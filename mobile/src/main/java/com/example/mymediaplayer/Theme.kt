package com.example.mymediaplayer

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Android Auto-like palette: near-black background, neutral grey cards, one light blue accent.
// AppBackground is repeated as app_background in colors.xml for the window behind Compose.
private val AppBackground = Color(0xFF0E0F11)
private val Grey4 = Color(0xFF08090A)
private val Grey10 = Color(0xFF17181B)
private val Grey12 = Color(0xFF1D1E21)
private val Grey17 = Color(0xFF282A2E)
private val Grey22 = Color(0xFF33363B)
private val Grey24 = Color(0xFF3A3D42)
private val OutlineGrey = Color(0xFF8E9196)
private val TextPrimary = Color(0xFFE8EAED)
private val TextSecondary = Color(0xFFBDC1C6)

private val Blue80 = Color(0xFFA8C7FA)
private val Blue20 = Color(0xFF062E6F)
private val Blue30 = Color(0xFF1B3A6B)
private val Blue90 = Color(0xFFD6E4FF)
private val BlueGrey80 = Color(0xFFBBC7DB)
private val BlueGrey20 = Color(0xFF253140)
private val BlueGrey30 = Color(0xFF2B3648)
private val BlueGrey90 = Color(0xFFD9E3F5)
private val Green80 = Color(0xFF81C995)
private val Green20 = Color(0xFF0A3818)
private val Green30 = Color(0xFF1C4A2A)
private val Green90 = Color(0xFFC4EED0)
private val Red80 = Color(0xFFF2B8B5)
private val Red20 = Color(0xFF601410)
private val Red30 = Color(0xFF8C1D18)
private val Red90 = Color(0xFFF9DEDC)

// Every role is set, because an unset one falls back to Material's purple baseline.
private val AppColorScheme: ColorScheme = darkColorScheme(
    primary = Blue80,
    onPrimary = Blue20,
    primaryContainer = Blue30,
    onPrimaryContainer = Blue90,
    inversePrimary = Color(0xFF0B57D0),
    secondary = BlueGrey80,
    onSecondary = BlueGrey20,
    secondaryContainer = BlueGrey30,
    onSecondaryContainer = BlueGrey90,
    tertiary = Green80,
    onTertiary = Green20,
    tertiaryContainer = Green30,
    onTertiaryContainer = Green90,
    error = Red80,
    onError = Red20,
    errorContainer = Red30,
    onErrorContainer = Red90,
    background = AppBackground,
    onBackground = TextPrimary,
    surface = AppBackground,
    onSurface = TextPrimary,
    surfaceVariant = Grey22,
    onSurfaceVariant = TextSecondary,
    surfaceTint = Blue80,
    inverseSurface = TextPrimary,
    inverseOnSurface = Grey17,
    outline = OutlineGrey,
    outlineVariant = Grey24,
    scrim = Color.Black,
    surfaceBright = Grey24,
    surfaceDim = AppBackground,
    surfaceContainerLowest = Grey4,
    surfaceContainerLow = Grey10,
    surfaceContainer = Grey12,
    surfaceContainerHigh = Grey17,
    surfaceContainerHighest = Grey22,
)

private fun sans(size: Int, lineHeight: Int, weight: FontWeight, tracking: Double = 0.0) = TextStyle(
    fontFamily = FontFamily.SansSerif,
    fontWeight = weight,
    fontSize = size.sp,
    lineHeight = lineHeight.sp,
    letterSpacing = tracking.sp
)

// The device's own sans (Roboto on stock Android): medium-weight titles over regular grey details.
private val AppTypography = Typography(
    displayLarge = sans(57, 64, FontWeight.Normal),
    displayMedium = sans(45, 52, FontWeight.Normal),
    displaySmall = sans(36, 44, FontWeight.Normal),
    headlineLarge = sans(32, 40, FontWeight.Medium),
    headlineMedium = sans(28, 36, FontWeight.Medium),
    headlineSmall = sans(22, 28, FontWeight.Medium),
    titleLarge = sans(22, 28, FontWeight.Medium),
    titleMedium = sans(18, 24, FontWeight.Medium),
    titleSmall = sans(16, 22, FontWeight.Medium),
    bodyLarge = sans(16, 22, FontWeight.Medium),
    bodyMedium = sans(15, 21, FontWeight.Normal),
    bodySmall = sans(14, 20, FontWeight.Normal),
    labelLarge = sans(14, 20, FontWeight.Medium, 0.1),
    labelMedium = sans(13, 18, FontWeight.Medium, 0.1),
    labelSmall = sans(12, 16, FontWeight.Medium, 0.1),
)

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

/**
 * The phone app's look, modelled on Android Auto (#553). Always dark, as the car's media screens
 * are, so it follows neither the system light mode nor the wallpaper's dynamic colours.
 */
@Composable
fun MyMediaPlayerTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = AppColorScheme,
        typography = AppTypography,
        shapes = AppShapes,
        content = content
    )
}
