package dev.lotwise.feature.stock

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import java.time.ZoneId
import kotlinx.collections.immutable.ImmutableList

@Composable
internal fun CandleChart(
    candles: ImmutableList<Candle>,
    zone: ZoneId,
    modifier: Modifier = Modifier,
    finger: MutableState<Float?> = remember { mutableStateOf(null) },
): Unit = TODO()
