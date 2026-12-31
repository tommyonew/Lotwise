package dev.lotwise.core.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LotwiseThemeTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `every text is readable on its background in both themes`() {
        val themes = readThemes()

        themes.forEach { (name, theme) ->
            theme.textsOnBackgrounds().forEach { (pair, colors) ->
                val (text, background) = colors
                val contrast = contrast(text, background)
                assertTrue("$name: $pair has a contrast of $contrast", contrast >= 4.5f)
            }
        }
    }

    // The row of the open stock and the bars of the order book have the colours of containers.
    @Test
    fun `an old price is readable on a marked row, on a bar of the book and on a fading flash`() {
        readThemes().forEach { (name, theme) ->
            val row = theme.colors.primaryContainer
            val backgrounds = mutableListOf(row, theme.colors.tertiaryContainer)
            for (background in listOf(theme.colors.surface, row)) {
                for (flash in listOf(theme.prices.flashUp, theme.prices.flashDown)) {
                    (0..20).mapTo(backgrounds) {
                        flash.copy(alpha = it / 20f).compositeOver(background)
                    }
                }
            }
            backgrounds.forEach {
                val contrast = contrast(theme.prices.stale, it)
                assertTrue("$name: $it has a contrast of $contrast", contrast >= 4.5f)
            }
        }
    }

    @Test
    fun `the light theme is light and the dark theme is dark`() {
        val themes = readThemes()

        assertTrue(themes.getValue("light").colors.surface.luminance() > 0.8f)
        assertTrue(themes.getValue("dark").colors.surface.luminance() < 0.05f)
    }

    @Test
    fun `digits have equal width in every text style`() {
        val styles = readThemes().getValue("light").typography.styles()

        // The font of the test already has such digits, so measuring a text would prove nothing.
        // The fonts of some phones only have them when asked.
        styles.forEach { (name, style) -> assertEquals(name, "tnum", style.fontFeatureSettings) }
    }

    private class Theme(
        val colors: ColorScheme,
        val prices: PriceColors,
        val typography: Typography,
    )

    private fun readThemes(): Map<String, Theme> {
        val themes = mutableMapOf<String, Theme>()

        @Composable
        fun read(name: String) {
            themes[name] =
                Theme(MaterialTheme.colorScheme, LotwiseTheme.prices, MaterialTheme.typography)
        }
        compose.setContent {
            LotwiseTheme(darkTheme = false) { read("light") }
            LotwiseTheme(darkTheme = true) { read("dark") }
        }
        compose.waitForIdle()
        return themes
    }

    /** Each text colour with each background that it can lie on. */
    private fun Theme.textsOnBackgrounds(): Map<String, Pair<Color, Color>> {
        // A card, a sheet, a dialog, a bar and a menu each take one of these.
        val surfaces = mapOf(
            "background" to colors.background,
            "surface" to colors.surface,
            "surfaceVariant" to colors.surfaceVariant,
            "surfaceDim" to colors.surfaceDim,
            "surfaceBright" to colors.surfaceBright,
            "surfaceContainerLowest" to colors.surfaceContainerLowest,
            "surfaceContainerLow" to colors.surfaceContainerLow,
            "surfaceContainer" to colors.surfaceContainer,
            "surfaceContainerHigh" to colors.surfaceContainerHigh,
            "surfaceContainerHighest" to colors.surfaceContainerHighest,
        )
        val flashes = mapOf("flashUp" to prices.flashUp, "flashDown" to prices.flashDown)
        val texts = mapOf(
            "onBackground" to colors.onBackground,
            "onSurface" to colors.onSurface,
            "onSurfaceVariant" to colors.onSurfaceVariant,
            "primary" to colors.primary,
            "secondary" to colors.secondary,
            "tertiary" to colors.tertiary,
            "error" to colors.error,
            "up" to prices.up,
            "down" to prices.down,
            "unchanged" to prices.unchanged,
            "stale" to prices.stale,
        )
        val onSurfaces = texts.flatMap { (text, color) ->
            (surfaces + flashes).map { (name, background) ->
                "$text on $name" to (color to background)
            }
        }
        return onSurfaces.toMap() + mapOf(
            "onPrimary" to (colors.onPrimary to colors.primary),
            "onPrimaryContainer" to (colors.onPrimaryContainer to colors.primaryContainer),
            "onSecondary" to (colors.onSecondary to colors.secondary),
            "onSecondaryContainer" to (colors.onSecondaryContainer to colors.secondaryContainer),
            "onTertiary" to (colors.onTertiary to colors.tertiary),
            "onTertiaryContainer" to (colors.onTertiaryContainer to colors.tertiaryContainer),
            "onError" to (colors.onError to colors.error),
            "onErrorContainer" to (colors.onErrorContainer to colors.errorContainer),
            "inverseOnSurface" to (colors.inverseOnSurface to colors.inverseSurface),
            "inversePrimary" to (colors.inversePrimary to colors.inverseSurface),
            // The two bars of the order book.
            "onSurface on bids" to (colors.onSurface to colors.primaryContainer),
            "onSurface on offers" to (colors.onSurface to colors.tertiaryContainer),
        )
    }

    private fun Typography.styles() = mapOf(
        "displayLarge" to displayLarge,
        "displayMedium" to displayMedium,
        "displaySmall" to displaySmall,
        "headlineLarge" to headlineLarge,
        "headlineMedium" to headlineMedium,
        "headlineSmall" to headlineSmall,
        "titleLarge" to titleLarge,
        "titleMedium" to titleMedium,
        "titleSmall" to titleSmall,
        "bodyLarge" to bodyLarge,
        "bodyMedium" to bodyMedium,
        "bodySmall" to bodySmall,
        "labelLarge" to labelLarge,
        "labelMedium" to labelMedium,
        "labelSmall" to labelSmall,
    )
}
