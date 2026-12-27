package dev.lotwise.feature.stock

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import dev.lotwise.core.ui.PriceDirection

internal data class CandleShape(
    val direction: PriceDirection,
    val body: Rect,
    val wickTop: Float,
    val wickBottom: Float,
)

internal fun candleShapes(candles: List<Candle>, size: Size, line: Float): List<CandleShape> =
    TODO()

internal fun candleAt(position: Float, count: Int): Int? = TODO()
