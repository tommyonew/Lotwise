package dev.lotwise.feature.market

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.lotwise.core.data.FakeMarketRepository
import dev.lotwise.core.data.MarketRepository
import dev.lotwise.core.data.stockInfo
import dev.lotwise.core.ui.captureScreen
import kotlin.time.Instant
import kotlinx.collections.immutable.toImmutableList
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MarketScreenshotTest {
    private class Sample(val code: String, val name: String, val price: Int, val reference: Int)

    /** Rising, falling and unchanged prices of every length, and names from short to too long. */
    private val samples = listOf(
        Sample("ADVRO", "Advoro Shipping", price = 1_420, reference = 1_400),
        Sample("BELQA", "Belqara Water", price = 318, reference = 318),
        Sample(
            "CRUNV",
            "Crunvale Agricultural Machinery and Tools",
            price = 2_640,
            reference = 2_710,
        ),
        Sample("DOMZI", "Domzi", price = 92, reference = 89),
        Sample("FYLTA", "Fyltara Textiles", price = 23_950, reference = 24_600),
        Sample("GOLVK", "Golvika Coal", price = 735, reference = 715),
        Sample("HURNO", "Hurnova Cold Storage", price = 5_450, reference = 5_425),
        Sample("JASQE", "Jasqeno Hotels", price = 176, reference = 198),
        Sample("KELVU", "Kelvundo Savings Bank", price = 8_300, reference = 8_150),
        Sample("LORMI", "Lormiva Games", price = 486, reference = 486),
        Sample("NIZRA", "Nizrana Packaging", price = 1_075, reference = 1_090),
        Sample("OVELT", "Oveltra Renewable Energy", price = 3_560, reference = 3_480),
        Sample("PRUSK", "Pruskelo Steel", price = 11_250, reference = 11_400),
        Sample("QAVLO", "Qavlora Pharmacies", price = 224, reference = 218),
        Sample("RUMBI", "Rumbiko Fruits", price = 540, reference = 545),
    )

    @Test
    fun `the list`() {
        val market = FakeMarketRepository(
            samples.map { stockInfo(it.code, it.name) }.toImmutableList(),
        )
        samples.forEach { market.setPrice(it.code, it.price, it.reference) }
        capture("list", market)
    }

    @Test
    fun `no connection`() {
        val market = marketOf("BANKA")
        market.downSince.value = Instant.fromEpochSeconds(0)
        capture("no-connection", market)
    }

    @Test
    fun `no stocks`() = capture("no-stocks", marketWithoutStocks())

    private fun capture(name: String, market: MarketRepository) {
        val viewModel = MarketViewModel(market)
        captureScreen(name) { MarketScreen(onStockClick = {}, viewModel = viewModel) }
    }
}
