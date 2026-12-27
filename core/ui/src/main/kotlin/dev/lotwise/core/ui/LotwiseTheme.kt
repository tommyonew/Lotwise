package dev.lotwise.core.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextDirection

/** Material 3 with the app's own colours, which never follow the wallpaper (SPEC.md D-13). */
@Composable
fun LotwiseTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalPrices provides if (darkTheme) DarkPrices else LightPrices) {
        MaterialTheme(
            colorScheme = if (darkTheme) DarkColors else LightColors,
            typography = AppTypography,
            content = content,
        )
    }
}

/** What the theme has in addition to [MaterialTheme]. */
object LotwiseTheme {
    val prices: PriceColors
        @Composable
        @ReadOnlyComposable
        get() = LocalPrices.current

    val spacing = Spacing
}

private val LocalPrices = staticCompositionLocalOf<PriceColors> {
    error("There is no LotwiseTheme around this composable")
}

/** Material's sizes and weights. */
private val AppTypography = Typography().run {
    Typography(
        displayLarge = displayLarge.forNumbers(),
        displayMedium = displayMedium.forNumbers(),
        displaySmall = displaySmall.forNumbers(),
        headlineLarge = headlineLarge.forNumbers(),
        headlineMedium = headlineMedium.forNumbers(),
        headlineSmall = headlineSmall.forNumbers(),
        titleLarge = titleLarge.forNumbers(),
        titleMedium = titleMedium.forNumbers(),
        titleSmall = titleSmall.forNumbers(),
        bodyLarge = bodyLarge.forNumbers(),
        bodyMedium = bodyMedium.forNumbers(),
        bodySmall = bodySmall.forNumbers(),
        labelLarge = labelLarge.forNumbers(),
        labelMedium = labelMedium.forNumbers(),
        labelSmall = labelSmall.forNumbers(),
    )
}

private fun TextStyle.forNumbers() = copy(
    // Digits of equal width, so that a price does not jump when it changes.
    fontFeatureSettings = "tnum",
    // The app is in English on every phone. A text without a letter, such as "+1,25%", would
    // otherwise be mirrored on a phone whose language reads from right to left.
    textDirection = TextDirection.Ltr,
)
