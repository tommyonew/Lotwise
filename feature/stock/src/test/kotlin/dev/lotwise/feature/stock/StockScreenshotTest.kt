package dev.lotwise.feature.stock

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.lotwise.core.data.FakeMarketRepository
import dev.lotwise.core.data.StockQuote
import dev.lotwise.core.data.stockInfo
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.Rupiah
import dev.lotwise.core.model.StockCode
import dev.lotwise.core.ui.captureScreen
import kotlin.time.Instant
import kotlinx.collections.immutable.persistentListOf
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StockScreenshotTest {
    @Test
    fun `a falling stock with a full book`() {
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
        )
        capture("stock", "KELVU", market)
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

    private fun capture(name: String, code: String, market: FakeMarketRepository) {
        val viewModel = StockViewModel(code, market)
        captureScreen(name) {
            StockScreen(
                code = StockCode(code),
                onPriceClick = {},
                onBuy = {},
                onSell = {},
                viewModel = viewModel,
            )
        }
    }
}
