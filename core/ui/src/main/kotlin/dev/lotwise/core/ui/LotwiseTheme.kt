package dev.lotwise.core.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable

/** Placeholder with Material's default colours. The app's own colours arrive with slice S19. */
@Composable
fun LotwiseTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (darkTheme) darkColorScheme() else lightColorScheme(),
        content = content,
    )
}

/** What the app needs in addition to [MaterialTheme]. */
object LotwiseTheme {
    val prices: PriceColors
        @Composable
        @ReadOnlyComposable
        get() = TODO()

    val spacing = Spacing
}
