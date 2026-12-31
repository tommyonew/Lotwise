package dev.lotwise.feature.portfolio

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.lotwise.core.data.FakeOrderRepository
import kotlin.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PortfolioRecompositionTest {
    @get:Rule(order = 0)
    val compositions = CompositionCounter()

    @get:Rule(order = 1)
    val compose = createComposeRule()

    @Test
    fun `a new price composes only its row and the two figures that depend on it`() {
        val orders = FakeOrderRepository().apply { setTradedAccount() }
        val market = market().apply { setPrices() }
        compose.showPortfolio(orders, market)
        compose.onNodeWithText("DAGAT", useUnmergedTree = true).assertIsDisplayed()
        // The counter sees all of them. Otherwise "no other one" below would mean nothing.
        assertEquals(
            listOf(3, 1, 2, 2),
            listOf("PositionItem", "TotalValue", "ProfitFigure", "CashFigure")
                .map { compositions.runs[it] },
        )
        compositions.reset()

        market.setPrice(BANKA, 1_055)

        compose.onNodeWithText("Rp738.500", useUnmergedTree = true).assertIsDisplayed()
        assertEquals(
            listOf(1, 1, 1, null),
            listOf("PositionItem", "TotalValue", "ProfitFigure", "CashFigure")
                .map { compositions.runs[it] },
        )
    }

    @Test
    fun `a drop composes each row and both figures of prices once, and so does a reconnect`() {
        val orders = FakeOrderRepository().apply { setTradedAccount() }
        val market = market().apply { setPrices() }
        compose.showPortfolio(orders, market)
        compose.onNodeWithText("DAGAT", useUnmergedTree = true).assertIsDisplayed()

        for (downSince in listOf(Instant.fromEpochSeconds(0), null)) {
            compositions.reset()
            market.downSince.value = downSince

            compose.waitForIdle()
            assertEquals(
                listOf(3, 1, 1, null),
                listOf("PositionItem", "TotalValue", "ProfitFigure", "CashFigure")
                    .map { compositions.runs[it] },
            )
        }
    }
}
