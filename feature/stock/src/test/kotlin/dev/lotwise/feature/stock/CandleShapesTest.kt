package dev.lotwise.feature.stock

import androidx.compose.ui.geometry.Size
import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.Price
import dev.lotwise.core.ui.PriceDirection.Down
import dev.lotwise.core.ui.PriceDirection.Unchanged
import dev.lotwise.core.ui.PriceDirection.Up
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The drawing is 300 pixels wide and 200 high, and its lines are 2 pixels thick. */
class CandleShapesTest {
    @Test
    fun `the highest price is at the top, the lowest at the bottom, the others in proportion`() {
        // From 1,000 to 1,100, so one rupiah is two pixels.
        val shapes = shapes(
            candle(open = 1_020, high = 1_100, low = 1_010, close = 1_060),
            candle(open = 1_060, high = 1_070, low = 1_000, close = 1_030),
            candle(open = 1_030, high = 1_040, low = 1_030, close = 1_030),
        )

        assertEquals(listOf(Up, Down, Unchanged), shapes.map { it.direction })
        assertEquals(listOf(0f to 180f, 60f to 200f, 120f to 140f), shapes.map { it.wick })
        // The last body has no height of its own, so it gets that of a line.
        assertEquals(listOf(80f to 160f, 80f to 140f, 139f to 141f), shapes.map { it.height })
    }

    @Test
    fun `the candles share the width equally, from the oldest to the newest`() {
        val shapes = shapes(candle(), candle(), candle())

        assertEquals(listOf(50f, 150f, 250f), shapes.map { it.body.center.x })
        assertEquals(1, shapes.map { it.body.width }.distinct().size)
        // They do not touch each other.
        assertTrue("${shapes[0].body}", shapes[0].body.width in 60f..90f)
    }

    @Test
    fun `a flat session is a line in the middle`() {
        val flat = candle(open = 1_000, high = 1_000, low = 1_000, close = 1_000)

        shapes(flat, flat).forEach {
            assertEquals(Unchanged, it.direction)
            assertEquals(99f to 101f, it.height)
            assertEquals(100f to 100f, it.wick)
        }
    }

    @Test
    fun `a body without a height stays inside the drawing at the highest and the lowest price`() {
        val shapes = shapes(
            candle(open = 1_100, high = 1_100, low = 1_100, close = 1_100),
            candle(open = 1_000, high = 1_000, low = 1_000, close = 1_000),
        )

        assertEquals(listOf(0f to 2f, 198f to 200f), shapes.map { it.height })
    }

    @Test
    fun `without a candle there is nothing to draw and nothing to touch`() {
        assertEquals(emptyList<CandleShape>(), shapes())
        assertEquals(null, candleAt(0.5f, count = 0))
    }

    @Test
    fun `a position belongs to the candle that is drawn there`() {
        val shapes = shapes(candle(), candle(), candle())

        shapes.forEachIndexed { index, shape ->
            listOf(shape.body.left, shape.body.center.x, shape.body.right).forEach { x ->
                assertEquals("$x", index, candleAt(x / 300, count = 3))
            }
        }
        // The gap between two candles belongs half to each.
        assertEquals(listOf(0, 1), listOf(99f, 101f).map { candleAt(it / 300, count = 3) })
    }

    @Test
    fun `beside the drawing is the first or the last candle`() {
        assertEquals(listOf(0, 0), listOf(-5f, 0f).map { candleAt(it, count = 60) })
        assertEquals(listOf(59, 59), listOf(1f, 5f).map { candleAt(it, count = 60) })
    }

    private fun shapes(vararg candles: Candle) =
        candleShapes(candles.toList(), Size(width = 300f, height = 200f), line = 2f)

    private fun candle(open: Int = 1_000, high: Int = 1_010, low: Int = 990, close: Int = 1_005) =
        Candle(TRADING_TIME, Price(open), Price(high), Price(low), Price(close), Lots(1))

    private val CandleShape.wick get() = wickTop to wickBottom

    private val CandleShape.height get() = body.top to body.bottom
}
