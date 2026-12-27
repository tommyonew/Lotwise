package dev.lotwise.core.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.tooling.preview.PreviewLightDark
import dev.lotwise.core.model.Price

private const val FADE_MILLIS = 600

/**
 * Colours the background of the [content] for a moment when the [price] goes up or down.
 *
 * The first price does not flash, and nothing does while the user has animations removed. A place
 * that can show another stock needs a `key` with the code around it. Otherwise the step from one
 * stock to the other looks like a change of the price.
 */
@Composable
fun PriceFlash(price: Price, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    var shown by remember { mutableStateOf(price) }
    var rising by remember { mutableStateOf(false) }
    val strength = remember { Animatable(0f) }

    LaunchedEffect(price) {
        if (price == shown) return@LaunchedEffect
        rising = price > shown
        shown = price
        // Android sets the scale to 0 for "remove animations". An animation would then end at once,
        // but could still show its first frame.
        val animated = coroutineContext[MotionDurationScale]?.scaleFactor != 0f
        strength.snapTo(if (animated) 1f else 0f)
        strength.animateTo(0f, tween(FADE_MILLIS))
    }

    val colors = LotwiseTheme.prices
    Box(
        // Only the drawing reads the strength, so a frame of the flash does not recompose anything.
        modifier.drawBehind {
            drawRect(if (rising) colors.flashUp else colors.flashDown, alpha = strength.value)
        },
    ) { content() }
}

@PreviewLightDark
@Composable
private fun PriceFlashPreview() = LotwiseTheme {
    Surface { PriceFlash(Price(1_005)) { Text(Price(1_005).formatPlain()) } }
}
