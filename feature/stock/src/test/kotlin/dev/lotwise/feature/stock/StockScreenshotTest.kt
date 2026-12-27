package dev.lotwise.feature.stock

import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.lotwise.core.data.FakeMarketRepository
import dev.lotwise.core.data.StockQuote
import dev.lotwise.core.data.StockTrade
import dev.lotwise.core.data.stockInfo
import dev.lotwise.core.data.stockQuote
import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.Rupiah
import dev.lotwise.core.model.StockCode
import dev.lotwise.core.ui.captureScreen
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
    fun `the latest trades`() = capture("trades", "KELVU", fallingStock(), firstItem = 2)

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
        capture("no-trades", "KELVU", market, firstItem = 2)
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
        return market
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
