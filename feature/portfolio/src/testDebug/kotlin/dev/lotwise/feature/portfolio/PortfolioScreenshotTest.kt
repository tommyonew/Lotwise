package dev.lotwise.feature.portfolio

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.lotwise.core.data.FakeOrderRepository
import dev.lotwise.core.ui.captureScreen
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
    fun `the first start`() {
        orders.setOrders(emptyList())
        capture("first-start")
    }

    private fun capture(name: String) {
        val viewModel = PortfolioViewModel(orders, market().apply { setPrices() })
        captureScreen(name) { PortfolioScreen({}, {}, {}, viewModel = viewModel) }
    }
}
