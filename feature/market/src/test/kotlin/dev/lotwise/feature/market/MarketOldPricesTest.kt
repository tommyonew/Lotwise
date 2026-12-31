package dev.lotwise.feature.market

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.lifecycle.SavedStateHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.lotwise.core.model.StockCode
import dev.lotwise.core.ui.LotwiseTheme
import dev.lotwise.core.ui.PriceColors
import dev.lotwise.core.ui.statesForTalkBack
import dev.lotwise.core.ui.textLayout
import kotlin.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The rows while the link is down (SPEC.md §7, Lost connection). BANKA is the open stock. */
@RunWith(AndroidJUnit4::class)
class MarketOldPricesTest {
    @get:Rule
    val compose = createComposeRule()

    private val market = marketOf("AGRIX", "BANKA", "CACAO")
    private lateinit var colors: ColorScheme
    private lateinit var prices: PriceColors

    @Before
    fun show() {
        market.setPrice("AGRIX", 1_005)
        market.setPrice("BANKA", 995)
        market.setPrice("CACAO", 1_000)
        val viewModel = MarketViewModel(SavedStateHandle(), market)
        compose.setContent {
            LotwiseTheme {
                colors = MaterialTheme.colorScheme
                prices = LotwiseTheme.prices
                Surface {
                    MarketScreen({}, openStock = StockCode("BANKA"), viewModel = viewModel)
                }
            }
        }
    }

    @Test
    fun `prices and changes are grey until the reconnect, and the arrows stay`() {
        val live = mapOf(
            "1.005" to colors.onSurface,
            "▲ +0,50%" to prices.up,
            "995" to colors.onSurface,
            "▼ \u22120,50%" to prices.down,
            "1.000" to colors.onSurface,
            "0,00%" to prices.unchanged,
        )
        // They do not come from a price.
        val always = mapOf("BANKA" to colors.onSurface)
        assertColors(live + always)

        dropLink()
        assertColors(live.mapValues { prices.stale } + always)

        reconnect()
        assertColors(live + always)
    }

    // What Android passes on, because Compose drops its own "Selected" beside another state.
    @Test
    fun `TalkBack says once that a row is not live, and still which stock is open`() {
        assertStates(agrix = emptyList(), banka = listOf("Selected"))

        dropLink()
        assertStates(agrix = listOf("Not live"), banka = listOf("Selected, not live"))
        compose.onNodeWithText("BANKA").assertIsSelected()
        row("BANKA").assertContentDescriptionEquals(
            "BANKA, BANKA Company, 995 rupiah, down 0.50 percent",
        )

        reconnect()
        assertStates(agrix = emptyList(), banka = listOf("Selected"))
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
            compose.onNodeWithText(text, useUnmergedTree = true)
                .textLayout().layoutInput.style.color
        },
    )

    private fun assertStates(agrix: List<String>, banka: List<String>) {
        assertEquals(agrix, row("AGRIX").statesForTalkBack())
        assertEquals(banka, row("BANKA").statesForTalkBack())
    }

    /** With everything that is in it. */
    private fun row(code: String) = compose.onNode(
        hasClickAction() and hasContentDescription("$code, ", substring = true),
        useUnmergedTree = true,
    )
}
