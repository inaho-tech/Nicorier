package jp.nico.client

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.LineBreak

private val headingBreaks = LineBreak.Heading.copy(
    strictness = LineBreak.Strictness.Strict, wordBreak = LineBreak.WordBreak.Phrase,
)
private val bodyBreaks = LineBreak.Paragraph.copy(
    strictness = LineBreak.Strictness.Strict, wordBreak = LineBreak.WordBreak.Phrase,
)
private val NicoTypography = Typography().run {
    copy(
        headlineLarge = headlineLarge.copy(lineBreak = headingBreaks),
        headlineMedium = headlineMedium.copy(lineBreak = headingBreaks),
        headlineSmall = headlineSmall.copy(lineBreak = headingBreaks),
        titleLarge = titleLarge.copy(lineBreak = headingBreaks),
        titleMedium = titleMedium.copy(lineBreak = headingBreaks),
        titleSmall = titleSmall.copy(lineBreak = headingBreaks),
        bodyLarge = bodyLarge.copy(lineBreak = bodyBreaks),
        bodyMedium = bodyMedium.copy(lineBreak = bodyBreaks),
        bodySmall = bodySmall.copy(lineBreak = bodyBreaks),
    )
}

private val Day = lightColorScheme(
    primary = Color(0xFF6435AD), onPrimary = Color.White,
    primaryContainer = Color(0xFFEBDDFF), onPrimaryContainer = Color(0xFF35146A),
    secondary = Color(0xFF62567B), onSecondary = Color.White,
    secondaryContainer = Color(0xFFEEE7F9), onSecondaryContainer = Color(0xFF382C4E),
    tertiary = Color(0xFF514C89), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFE7E3FF), onTertiaryContainer = Color(0xFF30275F),
    background = Color(0xFFFAF9FC), onBackground = Color(0xFF1B1920),
    surface = Color(0xFFFAF9FC), onSurface = Color(0xFF1B1920),
    surfaceDim = Color(0xFFDEDCE4), surfaceBright = Color(0xFFFAF9FC),
    surfaceVariant = Color(0xFFEAE6EF), onSurfaceVariant = Color(0xFF534D5B),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF4F2F7),
    surfaceContainer = Color(0xFFEFEDF3), surfaceContainerHigh = Color(0xFFEAE8EF),
    surfaceContainerHighest = Color(0xFFE4E1EB),
    outline = Color(0xFF756F7F), outlineVariant = Color(0xFFCDC8D5),
    inverseSurface = Color(0xFF292630), inverseOnSurface = Color(0xFFF6F3FA),
    inversePrimary = Color(0xFFD1B9FF),
    surfaceTint = Color(0xFF6435AD),
)

private val Night = darkColorScheme(
    primary = Color(0xFFD1B9FF), onPrimary = Color(0xFF2F0D5D),
    primaryContainer = Color(0xFF4B2A80), onPrimaryContainer = Color(0xFFF2E7FF),
    secondary = Color(0xFFD3C5EE), onSecondary = Color(0xFF342949),
    secondaryContainer = Color(0xFF30253F), onSecondaryContainer = Color(0xFFEDE3FB),
    tertiary = Color(0xFFC6BEFF), onTertiary = Color(0xFF2F265F),
    tertiaryContainer = Color(0xFF393264), onTertiaryContainer = Color(0xFFE9E4FF),
    background = Color.Black, onBackground = Color(0xFFF5F2F8),
    surface = Color.Black, onSurface = Color(0xFFF5F2F8),
    surfaceDim = Color.Black, surfaceBright = Color(0xFF2C2932),
    surfaceVariant = Color(0xFF2C2932), onSurfaceVariant = Color(0xFFCDC6D4),
    surfaceContainerLowest = Color.Black, surfaceContainerLow = Color(0xFF101014),
    surfaceContainer = Color(0xFF17161B), surfaceContainerHigh = Color(0xFF201E25),
    surfaceContainerHighest = Color(0xFF2A272F),
    outline = Color(0xFF9B94A4), outlineVariant = Color(0xFF433D4A),
    inverseSurface = Color(0xFFF1EDF6), inverseOnSurface = Color(0xFF292630),
    inversePrimary = Color(0xFF6435AD),
    surfaceTint = Color(0xFFD1B9FF),
)

internal enum class NicoThemeMode(val label: String) {
    System("端末に合わせる"), Light("ライト"), Dark("ダーク");

    @Composable
    fun isDark(): Boolean = when (this) {
        System -> isSystemInDarkTheme()
        Light -> false
        Dark -> true
    }
}

@Composable
fun NicoTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (dark) Night else Day, typography = NicoTypography, content = content)
}

@Composable
internal fun NicoPlaybackTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Night, typography = NicoTypography, content = content)
}

