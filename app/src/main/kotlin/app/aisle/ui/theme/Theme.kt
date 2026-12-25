package app.aisle.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.aisle.R

/** Condensed face used for prices, totals and screen titles, as on a shelf tag. */
val TagFont = FontFamily(
    Font(R.font.barlow_condensed_semibold, FontWeight.SemiBold),
    Font(R.font.barlow_condensed_bold, FontWeight.Bold),
)

private val Light = lightColorScheme(
    primary = Color(0xFF12472F),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD5E8DB),
    onPrimaryContainer = Color(0xFF0A2E1D),
    secondary = Color(0xFF3F5147),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE0E8E2),
    onSecondaryContainer = Color(0xFF1B2A22),
    background = Color(0xFFF3F6F4),
    onBackground = Color(0xFF14201A),
    surface = Color(0xFFF3F6F4),
    onSurface = Color(0xFF14201A),
    surfaceVariant = Color(0xFFE3EAE5),
    onSurfaceVariant = Color(0xFF47564D),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainer = Color(0xFFEAF0EC),
    surfaceContainerHigh = Color(0xFFE3EAE5),
    surfaceContainerHighest = Color(0xFFDCE4DE),
    outline = Color(0xFF6B7A71),
    outlineVariant = Color(0xFFCBD5CE),
    error = Color(0xFFB3231F),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFBDEDC),
    onErrorContainer = Color(0xFF5E0F0C),
    inverseSurface = Color(0xFF24302A),
    inverseOnSurface = Color(0xFFE4ECE7),
    inversePrimary = Color(0xFF9AD3B1),
)

private val Dark = darkColorScheme(
    primary = Color(0xFF9AD3B1),
    onPrimary = Color(0xFF06301D),
    primaryContainer = Color(0xFF1C5237),
    onPrimaryContainer = Color(0xFFD5E8DB),
    secondary = Color(0xFFB9C9BF),
    onSecondary = Color(0xFF22322A),
    secondaryContainer = Color(0xFF2D3D34),
    onSecondaryContainer = Color(0xFFDCE7E0),
    background = Color(0xFF0E1612),
    onBackground = Color(0xFFE4ECE7),
    surface = Color(0xFF0E1612),
    onSurface = Color(0xFFE4ECE7),
    surfaceVariant = Color(0xFF26322B),
    onSurfaceVariant = Color(0xFFB4C2BA),
    surfaceContainerLowest = Color(0xFF0A110D),
    surfaceContainerLow = Color(0xFF17211B),
    surfaceContainer = Color(0xFF1B2620),
    surfaceContainerHigh = Color(0xFF24302A),
    surfaceContainerHighest = Color(0xFF2E3B34),
    outline = Color(0xFF8A998F),
    outlineVariant = Color(0xFF39473F),
    error = Color(0xFFFFB3AD),
    onError = Color(0xFF5E0F0C),
    errorContainer = Color(0xFF7D1D19),
    onErrorContainer = Color(0xFFFBDEDC),
    inverseSurface = Color(0xFFE4ECE7),
    inverseOnSurface = Color(0xFF14201A),
    inversePrimary = Color(0xFF12472F),
)

@Immutable
data class Tone(val container: Color, val content: Color)

/**
 * Colours Material has no role for. Diet results have no green on purpose: green reads as "safe", which this app
 * never claims.
 */
@Immutable
data class AisleColors(
    /** Shelf-tag yellow. Only for the best value on a shelf. */
    val bestValue: Tone,
    val conflict: Tone,
    val mayContain: Tone,
    val unknown: Tone,
    val nothingFound: Tone,
)

private val LightExtras = AisleColors(
    bestValue = Tone(Color(0xFFFFD43B), Color(0xFF231B00)),
    conflict = Tone(Color(0xFFB3231F), Color(0xFFFFFFFF)),
    mayContain = Tone(Color(0xFFFFDFA8), Color(0xFF4A2C00)),
    unknown = Tone(Color(0xFFDDE2EA), Color(0xFF28313D)),
    nothingFound = Tone(Color(0xFFD6E4F5), Color(0xFF12304F)),
)

private val DarkExtras = AisleColors(
    bestValue = Tone(Color(0xFFFFD43B), Color(0xFF231B00)),
    conflict = Tone(Color(0xFFC9322D), Color(0xFFFFFFFF)),
    mayContain = Tone(Color(0xFF5F3D05), Color(0xFFFFDFA8)),
    unknown = Tone(Color(0xFF333C48), Color(0xFFDDE2EA)),
    nothingFound = Tone(Color(0xFF1D3B5C), Color(0xFFD6E4F5)),
)

private val LocalAisleColors = staticCompositionLocalOf { LightExtras }

private val base = Typography()
private val AisleTypography = Typography(
    displaySmall = TextStyle(fontFamily = TagFont, fontWeight = FontWeight.Bold, fontSize = 44.sp, lineHeight = 46.sp),
    headlineMedium = TextStyle(fontFamily = TagFont, fontWeight = FontWeight.Bold, fontSize = 32.sp, lineHeight = 36.sp),
    headlineSmall = TextStyle(fontFamily = TagFont, fontWeight = FontWeight.SemiBold, fontSize = 26.sp, lineHeight = 30.sp),
    titleLarge = TextStyle(fontFamily = TagFont, fontWeight = FontWeight.SemiBold, fontSize = 24.sp, lineHeight = 28.sp),
    titleMedium = base.titleMedium.copy(fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = base.bodyLarge.copy(fontSize = 18.sp, lineHeight = 25.sp),
    bodyMedium = base.bodyMedium.copy(fontSize = 16.sp, lineHeight = 22.sp),
    bodySmall = base.bodySmall.copy(fontSize = 14.sp, lineHeight = 19.sp),
    labelLarge = base.labelLarge.copy(fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
    labelMedium = base.labelMedium.copy(fontSize = 14.sp, lineHeight = 18.sp),
)

object AisleTheme {
    val colors: AisleColors
        @Composable @ReadOnlyComposable get() = LocalAisleColors.current
}

@Composable
fun AisleTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalAisleColors provides if (dark) DarkExtras else LightExtras) {
        MaterialTheme(
            colorScheme = if (dark) Dark else Light,
            typography = AisleTypography,
            shapes = Shapes(
                extraSmall = RoundedCornerShape(4.dp),
                small = RoundedCornerShape(6.dp),
                medium = RoundedCornerShape(10.dp),
                large = RoundedCornerShape(16.dp),
                extraLarge = RoundedCornerShape(24.dp),
            ),
            content = content,
        )
    }
}
