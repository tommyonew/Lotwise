package dev.lotwise.feature.portfolio

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.lotwise.core.data.FakeMarketRepository
import dev.lotwise.core.data.FakeOrderRepository
import dev.lotwise.core.ui.captureScreen
import kotlin.time.Instant
import org.junit.Test
import org.junit.runner.RunWith

/** From the debug variant, so the "Connection" menu is in the pictures. */
@RunWith(AndroidJUnit4::class)
class PortfolioScreenshotTest {
    private val orders = FakeOrderRepository()

    @Test
    fun `a profit, a loss and a position that has not changed`() {
        orders.setTradedAccount()
        capture("portfolio")
    }

    @Test
    fun `old prices without a connection`() {
        orders.setTradedAccount()
        capture("old-prices") { downSince.value = Instant.fromEpochSeconds(0) }
    }

    @Test
    fun `the first start`() {
        orders.setOrders(emptyList())
        capture("first-start")
    }

    private fun capture(name: String, change: FakeMarketRepository.() -> Unit = {}) {
        val market = market().apply { setPrices() }.apply(change)
        val viewModel = PortfolioViewModel(orders, market)
        captureScreen(name) { PortfolioScreen({}, {}, {}, viewModel = viewModel) }
    }
}
