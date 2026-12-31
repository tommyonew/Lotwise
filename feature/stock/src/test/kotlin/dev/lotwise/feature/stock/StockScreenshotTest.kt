package dev.lotwise.feature.stock

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.lotwise.core.data.FakeMarketRepository
import dev.lotwise.core.data.StockCandle
import dev.lotwise.core.data.StockQuote
import dev.lotwise.core.data.StockTrade
import dev.lotwise.core.data.stockInfo
import dev.lotwise.core.data.stockQuote
import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.Rupiah
import dev.lotwise.core.model.StockCode
import dev.lotwise.core.ui.captureScreen
import java.time.ZoneId
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlinx.collections.immutable.persistentListOf
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StockScreenshotTest {
    @get:Rule
    val timeZone = PhoneTimeZone()

    @Test
    fun `a falling stock with a full book`() = capture("stock", "KELVU", fallingStock())

    @Test
    fun `old prices without a connection`() {
        val market = fallingStock()
        market.downSince.value = Instant.fromEpochSeconds(0)
        capture("old-prices", "KELVU", market)
    }

    /** The finger is on a candle in the middle, and the values above the drawing belong to it. */
    @Test
    fun `the chart during a drag`() {
        val viewModel = StockViewModel("KELVU", fallingStock())
        captureScreen("chart-drag") {
            val state by viewModel.uiState.collectAsStateWithLifecycle()
            // The box is as large as the screen, and leaves its own size to the chart.
            Box {
                CandleChart(
                    candles = (state as? StockUiState.Loaded)?.candles ?: persistentListOf(),
                    zone = ZoneId.of("Asia/Jakarta"),
                    modifier = Modifier.widthIn(max = 640.dp).padding(16.dp),
                    finger = remember { mutableStateOf(0.4f) },
                )
            }
        }
    }

    @Test
    fun `the latest trades`() = capture("trades", "KELVU", fallingStock(), firstItem = 3)

    /** At the start of a session, all prices are the previous close. */
    @Test
    fun `no trades yet`() {
        val market = marketOf("KELVU", "Kelvundo Savings Bank")
        market.setStock(
            code = StockCode("KELVU"),
            quote = stockQuote(10_250),
            bids = levels(10_225 to 96, 10_200 to 730, 10_175 to 184, 10_150 to 40, 10_125 to 5),
            offers = levels(10_250 to 8, 10_275 to 415, 10_300 to 85, 10_325 to 60, 10_350 to 31),
        )
        capture("no-trades", "KELVU", market, firstItem = 3)
    }

    private fun fallingStock(): FakeMarketRepository {
        val quote = StockQuote(
            price = Price(9_975),
            reference = Price(10_250),
            open = Price(10_225),
            high = Price(10_300),
            low = Price(9_925),
            value = Rupiah(0),
        )
        val market = marketOf("KELVU", "Kelvundo Savings Bank")
        market.setStock(
            code = StockCode("KELVU"),
            quote = quote,
            bids = levels(9_950 to 184, 9_925 to 1_240, 9_900 to 2_075, 9_875 to 96, 9_850 to 730),
            offers = levels(
                9_975 to 415,
                10_000 to 3_120,
                10_025 to 1_560,
                10_050 to 8,
                10_075 to 1_985,
            ),
            trades = someTrades(9_975, 9_975, 9_950, 9_975, 10_000),
        )
        market.setCandles(StockCode("KELVU"), fallingCandles())
        return market
    }

    /** Each candle opens where the one before has closed. The prices are from 9,925 to 10,300. */
    private fun fallingCandles(): List<StockCandle> {
        val closes = listOf(
            13, 12, 12, 13, 14, 14, 13, 14, 13, 12, 12, 11, 12, 13, 12, 11, 10, 10, 11, 10,
            9, 8, 9, 9, 10, 11, 11, 10, 9, 10, 9, 8, 7, 7, 6, 7, 8, 7, 6, 6,
            5, 4, 5, 5, 6, 5, 4, 3, 4, 3, 3, 2, 1, 1, 2, 3, 2, 3, 3, 2,
        ).map { 9_925 + it * 25 }
        return closes.mapIndexed { index, close ->
            val open = closes[(index - 1).coerceAtLeast(0)]
            candle(
                number = index,
                open = open,
                high = maxOf(open, close) + if (index % 3 == 1) 25 else 0,
                low = minOf(open, close) - if (index % 4 == 1) 25 else 0,
                close = close,
                lots = 1 + index * index * 37 % 1_300,
            )
        }
    }

    /** Nobody sells any more, and the bids are at the highest prices that are allowed. */
    @Test
    fun `a stock at its upper limit`() {
        val quote = StockQuote(
            price = Price(266),
            reference = Price(198),
            open = Price(204),
            high = Price(266),
            low = Price(199),
            value = Rupiah(0),
        )
        val market = marketOf("JASQE", "Jasqeno Hotels")
        market.setStock(
            code = StockCode("JASQE"),
            quote = quote,
            bids = levels(266 to 12_845, 264 to 6_310, 262 to 9_072, 260 to 2_450, 258 to 4_118),
            trades = someTrades(266, 264, 266, 266, 264),
        )
        capture("upper-limit", "JASQE", market)
    }

    @Test
    fun `no connection`() {
        val market = marketOf("KELVU", "Kelvundo Savings Bank")
        market.downSince.value = Instant.fromEpochSeconds(0)
        capture("no-connection", "KELVU", market)
    }

    private fun marketOf(code: String, name: String) =
        FakeMarketRepository(persistentListOf(stockInfo(code, name)))

    /** The last 100 trades, at the [prices] by turns, with lots and gaps of different sizes. */
    private fun someTrades(vararg prices: Int): List<StockTrade> = List(100) { index ->
        StockTrade(
            number = 100L - index,
            price = Price(prices[index % prices.size]),
            lots = Lots(1 + index * index * 37 % 1_300),
            at = TRADING_TIME - (index * 3 + index % 4).seconds,
        )
    }

    /** The [firstItem] is the part of the screen that is at the top. */
    private fun capture(
        name: String,
        code: String,
        market: FakeMarketRepository,
        firstItem: Int = 0,
    ) {
        val viewModel = StockViewModel(code, market)
        captureScreen(name) {
            val state by viewModel.uiState.collectAsStateWithLifecycle()
            StockContent(state, {}, {}, {}, listState = rememberLazyListState(firstItem))
        }
    }
}
