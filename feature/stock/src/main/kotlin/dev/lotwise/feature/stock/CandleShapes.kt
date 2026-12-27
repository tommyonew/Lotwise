package dev.lotwise.feature.stock

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import dev.lotwise.core.ui.PriceChange
import dev.lotwise.core.ui.PriceDirection

/** The rest of the width is the gap between two candles. */
private const val BODY_WIDTH = 0.75f

/**
 * A candle in pixels from the top left corner of the drawing. The [body] is from open to close, and
 * the wick from the highest to the lowest price, in the middle of the body.
 */
internal data class CandleShape(
    val direction: PriceDirection,
    val body: Rect,
    val wickTop: Float,
    val wickBottom: Float,
)

/**
 * The shapes of the [candles] in a drawing of this [size], from left to right.
 *
 * The highest price of all candles is at the top edge and the lowest one at the bottom edge. When
 * all prices are the same, they are in the middle. A body is at least as high as a [line] is thick.
 */
internal fun candleShapes(candles: List<Candle>, size: Size, line: Float): List<CandleShape> {
    if (candles.isEmpty()) return emptyList()
    val highest = candles.maxOf { it.high.value }
    val range = highest - candles.minOf { it.low.value }
    fun y(price: Int) = if (range == 0) size.height / 2 else (highest - price) * size.height / range

    val width = size.width / candles.size
    return candles.mapIndexed { index, candle ->
        val top = y(maxOf(candle.open.value, candle.close.value))
        val bottom = y(minOf(candle.open.value, candle.close.value))
        val height = maxOf(bottom - top, line)
        // At an edge, a body that is only a line would otherwise be half outside of the drawing.
        val bodyTop = ((top + bottom - height) / 2)
            .coerceAtMost(size.height - height)
            .coerceAtLeast(0f)
        val left = (index + (1 - BODY_WIDTH) / 2) * width
        CandleShape(
            direction = PriceChange(last = candle.close, reference = candle.open).direction,
            body = Rect(left, bodyTop, left + width * BODY_WIDTH, bodyTop + height),
            wickTop = y(candle.high.value),
            wickBottom = y(candle.low.value),
        )
    }
}

/**
 * Which of [count] candles is at the [position], where 0 is the left edge of the drawing and 1 the
 * right one. Beside the drawing, it is the first or the last candle. Null when there is no candle.
 */
internal fun candleAt(position: Float, count: Int): Int? =
    if (count == 0) null else (position * count).toInt().coerceIn(0, count - 1)
