package dev.lotwise.feature.portfolio

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.lotwise.core.data.FakeOrderRepository
import dev.lotwise.core.model.Side
import dev.lotwise.core.ui.LotwiseTheme
import dev.lotwise.core.ui.PriceColors
import dev.lotwise.core.ui.statesForTalkBack
import kotlin.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The portfolio while the link is down (SPEC.md §7, Lost connection). The amounts come from the
 * calculations at [setTradedAccount] and in [PortfolioViewModelTest].
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w360dp-h800dp-xhdpi")
class PortfolioOldPricesTest {
    @get:Rule
    val compose = createComposeRule()

    private val orders = FakeOrderRepository()
    private val market = market()
    private lateinit var colors: ColorScheme
    private lateinit var prices: PriceColors

    @Test
    fun `what comes from a price is grey until the reconnect, and the rest stays`() {
        orders.setTradedAccount()
        market.setPrices()
        show()
        val live = mapOf(
            "Rp100.057.483" to colors.onSurface,
            "+Rp27.160" to prices.up,
            "Rp735.000" to colors.onSurface,
            "+Rp35.352" to prices.up,
            "Rp120.000" to colors.onSurface,
            "−Rp8.192" to prices.down,
            "▼" to prices.down,
            "Rp667.500" to colors.onSurface,
        )
        val always = mapOf(
            "Rp97.633.633" to colors.onSurface,
            "Rp901.350" to colors.onSurface,
            "+Rp30.323" to prices.up,
            "BANKA" to colors.onSurface,
            // Lots and price are one text, which has this grey all the time.
            "7 lots at 1.050" to prices.stale,
        )
        assertColors(live + always)

        dropLink()
        assertColors(live.mapValues { prices.stale } + always)

        reconnect()
        assertColors(live + always)
    }

    @Test
    fun `TalkBack says once for each figure and each position that it is not live`() {
        orders.setTradedAccount()
        market.setPrices()
        show()
        assertNotLive()

        dropLink()
        assertNotLive("Total value", "Unrealised profit", "BANKA", "CACAO", "DAGAT")

        reconnect()
        assertNotLive()
    }

    @Test
    fun `a total value that is only cash is not old`() {
        orders.setOrders(emptyList())
        market.setPrices()
        show()

        dropLink()

        assertColors(mapOf("Rp100.000.000" to colors.onSurface))
        assertNotLive()
    }

    // The exchange sends all prices at once, so this is only for a moment without a price.
    @Test
    fun `what is not known yet is not old`() {
        orders.set(
            TestOrder(BANKA, Side.Buy, price = 1_000, lots = 1, 1_000 to 1),
            TestOrder(CACAO, Side.Buy, price = 64, lots = 20, 64 to 20),
        )
        market.setPrice(CACAO, 60)
        show()

        dropLink()

        assertNotLive("CACAO")
    }

    private fun show() = compose.showPortfolio(orders, market) {
        colors = MaterialTheme.colorScheme
        prices = LotwiseTheme.prices
    }

    private fun dropLink() {
        market.downSince.value = Instant.fromEpochSeconds(0)
    }

    private fun reconnect() {
        market.downSince.value = null
    }

    private fun assertColors(expected: Map<String, Color>) = assertEquals(
        expected,
        expected.mapValues { (text, _) ->
            // The total value and the available cash can be the same amount.
            compose.onAllNodesWithText(text, useUnmergedTree = true)[0]
                .textLayout().layoutInput.style.color
        },
    )

    /** Only the elements that begin with these [names] say it, and each of them once. */
    private fun assertNotLive(vararg names: String) {
        val isElement = hasContentDescription(", ", substring = true)
        val elements = compose.onAllNodes(isElement, useUnmergedTree = true)
        val states = elements.fetchSemanticsNodes().indices.associate {
            val element = elements[it]
            val sentence = element.fetchSemanticsNode()
                .config[SemanticsProperties.ContentDescription].single()
            sentence.substringBefore(", ") to element.statesForTalkBack()
        }
        assertEquals(
            states.keys.associateWith { if (it in names) listOf("Not live") else emptyList() },
            states,
        )
        assertEquals(emptySet<String>(), names.toSet() - states.keys)
    }
}
