package dev.lotwise.feature.stock

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.lotwise.core.ui.LotwiseTheme
import dev.lotwise.core.ui.PriceDirection
import dev.lotwise.core.ui.format
import dev.lotwise.core.ui.formatPlain
import dev.lotwise.core.ui.formatTime
import dev.lotwise.core.ui.spoken
import java.time.ZoneId
import kotlinx.collections.immutable.ImmutableList

private val DrawingHeight = 160.dp

private val LineWidth = 1.dp

/** In multiples of the text size, so that a time or a number of six digits fits. */
private const val VALUE_WIDTH = 4

/**
 * The [candles] with their times in the [zone]. Above them are the values of one candle: of the one
 * under the finger during a horizontal drag, and otherwise of the newest one.
 *
 * It has the same height without a candle, so that what is below it does not move when they come.
 *
 * The [finger] is its place in the width of the drawing, from 0 at the left edge to 1 at the right
 * one, or null without a drag. It is a place and not a candle, because new candles move the others
 * on below a finger that rests.
 */
@Composable
internal fun CandleChart(
    candles: ImmutableList<Candle>,
    zone: ZoneId,
    modifier: Modifier = Modifier,
    finger: MutableState<Float?> = remember { mutableStateOf(null) },
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(LotwiseTheme.spacing.small)) {
        ChartValues(candles, finger, zone)
        ChartDrawing(candles, finger, zone)
    }
}

/** The time, the four prices and the lots of one candle, in as many columns as there is room for. */
@Composable
private fun ChartValues(candles: ImmutableList<Candle>, finger: State<Float?>, zone: ZoneId) {
    // Most movements of the finger do not lead to another candle.
    val candle by remember(candles, finger) {
        derivedStateOf {
            val chosen = finger.value?.let { candleAt(it, candles.size) }
            if (chosen == null) candles.lastOrNull() else candles[chosen]
        }
    }
    val values = candle?.let {
        listOf(
            stringResource(R.string.stock_time) to it.start.formatTime(zone),
            stringResource(R.string.stock_open) to it.open.formatPlain(),
            stringResource(R.string.stock_high) to it.high.formatPlain(),
            stringResource(R.string.stock_low) to it.low.formatPlain(),
            stringResource(R.string.stock_close) to it.close.formatPlain(),
            stringResource(R.string.stock_lots) to it.lots.format(),
        )
    } ?: List(6) { "" to "" } // Empty texts are as high as others.
    val spoken = candle?.let {
        stringResource(
            R.string.stock_spoken_candle,
            it.start.formatTime(zone),
            it.open.spoken(),
            it.high.spoken(),
            it.low.spoken(),
            it.close.spoken(),
            it.lots.spoken(),
        )
    }
    val spacing = LotwiseTheme.spacing.extraSmall
    val textSize = MaterialTheme.typography.bodySmall.fontSize
    val columnWidth = with(LocalDensity.current) { textSize.toDp() } * VALUE_WIDTH + spacing
    BoxWithConstraints(Modifier.spokenAs(spoken)) {
        // The numbers do not count, so that a longer one does not change the height.
        val columns = listOf(6, 3).firstOrNull { maxWidth >= columnWidth * it } ?: 2
        Column(verticalArrangement = Arrangement.spacedBy(spacing)) {
            values.chunked(columns).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(spacing)) {
                    row.forEachIndexed { index, (label, value) ->
                        // The digits of a number line up at their end, away from the time.
                        val side = if (index == 0) Alignment.Start else Alignment.End
                        Column(Modifier.weight(1f), horizontalAlignment = side) {
                            ChartText(label)
                            ChartText(value, color = MaterialTheme.colorScheme.onSurface)
                        }
                    }
                }
            }
        }
    }
}

/** The drawing, between its highest and its lowest price and above its first and last time. */
@Composable
private fun ChartDrawing(
    candles: ImmutableList<Candle>,
    finger: MutableState<Float?>,
    zone: ZoneId,
) {
    val highest = candles.maxOfOrNull { it.high }
    val lowest = candles.minOfOrNull { it.low }
    val spoken = if (highest == null || lowest == null) {
        null
    } else {
        val now = candles.last().close
        stringResource(R.string.stock_spoken_chart, lowest.spoken(), highest.spoken(), now.spoken())
    }
    // The time runs from left to right in every language, and so do the texts below it.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Column(Modifier.spokenAs(spoken)) {
            ChartText(
                text = highest?.let { stringResource(R.string.stock_highest, it.formatPlain()) },
                modifier = Modifier.align(Alignment.End),
            )
            Box(Modifier.fillMaxWidth().height(DrawingHeight), Alignment.Center) {
                if (candles.isEmpty()) {
                    Text(
                        text = stringResource(R.string.stock_chart_loading),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                } else {
                    Candles(candles, finger)
                }
            }
            ChartText(
                text = lowest?.let { stringResource(R.string.stock_lowest, it.formatPlain()) },
                modifier = Modifier.align(Alignment.End),
            )
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                ChartText(candles.firstOrNull()?.start?.formatTime(zone))
                ChartText(candles.lastOrNull()?.start?.formatTime(zone))
            }
        }
    }
}

@Composable
private fun Candles(candles: ImmutableList<Candle>, finger: MutableState<Float?>) {
    val prices = LotwiseTheme.prices
    val markerColor = MaterialTheme.colorScheme.outline
    Spacer(
        Modifier
            .fillMaxSize()
            // A vertical drag is not for the chart, so it scrolls the list.
            .pointerInput(finger) {
                detectHorizontalDragGestures(
                    onDragEnd = { finger.value = null },
                    onDragCancel = { finger.value = null },
                ) { change, _ -> finger.value = change.position.x / size.width }
            }
            .drawWithCache {
                val line = LineWidth.toPx()
                // Not again for every frame: only for other candles or another size.
                val shapes = candleShapes(candles, size, line)
                onDrawBehind {
                    finger.value?.let { candleAt(it, shapes.size) }?.let { chosen ->
                        val x = shapes[chosen].body.center.x
                        drawLine(markerColor, Offset(x, 0f), Offset(x, size.height), line)
                    }
                    shapes.forEach { drawCandle(it, prices.of(it.direction), line) }
                }
            },
    )
}

/** Only the body of a rising candle is hollow, so that it also differs without its colour. */
private fun DrawScope.drawCandle(shape: CandleShape, color: Color, line: Float) {
    val body = shape.body
    val x = body.center.x
    drawLine(color, Offset(x, shape.wickTop), Offset(x, body.top), line)
    drawLine(color, Offset(x, body.bottom), Offset(x, shape.wickBottom), line)
    if (shape.direction == PriceDirection.Up) {
        // A line is drawn half to each side of its path.
        val path = body.deflate(line / 2)
        drawRect(color, path.topLeft, path.size, style = Stroke(line))
    } else {
        drawRect(color, body.topLeft, body.size, style = Fill)
    }
}

/** A null keeps the space of one line. */
@Composable
private fun ChartText(
    text: String?,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) = Text(
    text = text.orEmpty(),
    modifier = modifier.semantics { hideFromAccessibility() },
    color = color,
    style = MaterialTheme.typography.bodySmall,
)

/** One element for TalkBack, which says the [sentence] instead of the texts. */
private fun Modifier.spokenAs(sentence: String?) =
    if (sentence == null) this else semantics(true) { contentDescription = sentence }
