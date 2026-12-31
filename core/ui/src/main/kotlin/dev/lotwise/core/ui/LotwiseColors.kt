package dev.lotwise.core.ui

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

// Ink on paper, for a paper-trading app: ink blue on warm greys, with ochre as the third colour.
// None of them is green or red, because those two mean up and down.

internal val LightColors = lightColorScheme(
    primary = Color(0xFF3B4779),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFDEE1FA),
    onPrimaryContainer = Color(0xFF1B2450),
    inversePrimary = Color(0xFFBBC3F5),
    secondary = Color(0xFF5E5B4E),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE8E3D1),
    onSecondaryContainer = Color(0xFF1F1C10),
    tertiary = Color(0xFF7A5900),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFFE3A3),
    onTertiaryContainer = Color(0xFF2A1D00),
    error = Color(0xFF9C2B20),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFBDCD6),
    onErrorContainer = Color(0xFF410804),
    background = Color(0xFFFBF9F3),
    onBackground = Color(0xFF1D1C18),
    surface = Color(0xFFFBF9F3),
    onSurface = Color(0xFF1D1C18),
    surfaceVariant = Color(0xFFE6E2D6),
    onSurfaceVariant = Color(0xFF4A473D),
    inverseSurface = Color(0xFF32302B),
    inverseOnSurface = Color(0xFFF4F1E8),
    outline = Color(0xFF7B776B),
    outlineVariant = Color(0xFFCCC7B9),
    surfaceBright = Color(0xFFFBF9F3),
    surfaceDim = Color(0xFFDCD9D0),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF6F3EB),
    surfaceContainer = Color(0xFFF0EDE4),
    surfaceContainerHigh = Color(0xFFEAE7DE),
    surfaceContainerHighest = Color(0xFFE4E1D8),
)

internal val DarkColors = darkColorScheme(
    primary = Color(0xFFBBC3F5),
    onPrimary = Color(0xFF232E5E),
    primaryContainer = Color(0xFF3B4779),
    onPrimaryContainer = Color(0xFFDEE1FA),
    inversePrimary = Color(0xFF3B4779),
    secondary = Color(0xFFCBC7B5),
    onSecondary = Color(0xFF333024),
    secondaryContainer = Color(0xFF4A4739),
    onSecondaryContainer = Color(0xFFE8E3D1),
    tertiary = Color(0xFFF0C04C),
    onTertiary = Color(0xFF402D00),
    tertiaryContainer = Color(0xFF5C4300),
    onTertiaryContainer = Color(0xFFFFE3A3),
    error = Color(0xFFFFB4A9),
    onError = Color(0xFF5F150D),
    errorContainer = Color(0xFF7E2219),
    onErrorContainer = Color(0xFFFBDCD6),
    background = Color(0xFF14130F),
    onBackground = Color(0xFFE6E2D9),
    surface = Color(0xFF14130F),
    onSurface = Color(0xFFE6E2D9),
    surfaceVariant = Color(0xFF4A473D),
    onSurfaceVariant = Color(0xFFCCC7B9),
    inverseSurface = Color(0xFFE6E2D9),
    inverseOnSurface = Color(0xFF32302B),
    outline = Color(0xFF969182),
    outlineVariant = Color(0xFF4A473D),
    surfaceBright = Color(0xFF3B3933),
    surfaceDim = Color(0xFF14130F),
    surfaceContainerLowest = Color(0xFF0F0E0A),
    surfaceContainerLow = Color(0xFF1D1C18),
    surfaceContainer = Color(0xFF21201B),
    surfaceContainerHigh = Color(0xFF2C2A25),
    surfaceContainerHighest = Color(0xFF37352F),
)

internal val LightPrices = PriceColors(
    up = Color(0xFF1B6B3A),
    down = Color(0xFFA8243A),
    unchanged = LightColors.onSurfaceVariant,
    stale = LightColors.onSurfaceVariant,
    flashUp = Color(0xFFCFEBD5),
    flashDown = Color(0xFFF9D9D8),
)

internal val DarkPrices = PriceColors(
    up = Color(0xFF7FD69A),
    down = Color(0xFFFFA8A8),
    unchanged = DarkColors.onSurfaceVariant,
    stale = DarkColors.onSurfaceVariant,
    flashUp = Color(0xFF1F4A2E),
    flashDown = Color(0xFF5E2229),
)
