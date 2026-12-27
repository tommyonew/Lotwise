package dev.lotwise.feature.market

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.lotwise.core.model.StockCode
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The star beside each row. */
@RunWith(AndroidJUnit4::class)
class MarketStarTest {
    @get:Rule
    val compose = createComposeRule()

    private val market = marketOf("AGRIX", "BANKA").apply {
        setPrice("AGRIX", 995)
        setPrice("BANKA", 1_005)
    }
    private val opened = mutableListOf<StockCode>()

    @Before
    fun show() = compose.showMarket(market) { opened += it }

    @Test
    fun `a tap on a star adds its stock, the next one removes it, and none opens it`() {
        compose.star("AGRIX").assertIsOff()
        compose.star("BANKA").assertIsOff().performClick()

        compose.star("AGRIX").assertIsOff()
        compose.star("BANKA").assertIsOn()
        assertEquals(setOf(StockCode("BANKA")), market.watchlist.value)

        compose.star("BANKA").performClick()
        compose.star("BANKA").assertIsOff()
        assertEquals(emptySet<StockCode>(), market.watchlist.value)
        assertEquals(emptyList<StockCode>(), opened)
    }

    // Both ask for what the empty star offers. The second one does not undo the first one.
    @Test
    fun `two taps on an empty star before the next frame add the stock`() {
        val tap = checkNotNull(
            compose.star("BANKA").fetchSemanticsNode().config[SemanticsActions.OnClick].action,
        )
        compose.runOnUiThread {
            tap()
            tap()
        }

        compose.star("BANKA").assertIsOn()
        assertEquals(setOf(StockCode("BANKA")), market.watchlist.value)
    }

    @Test
    fun `in the watchlist, a stock without its star leaves at once`() {
        market.setStars("AGRIX", "BANKA")
        compose.onNodeWithText("Watchlist").performClick()
        compose.assertRows("AGRIX", "BANKA")

        compose.star("AGRIX").performClick()
        compose.assertRows("BANKA")

        compose.star("BANKA").performClick()
        compose.onNodeWithText("Your watchlist is empty").assertIsDisplayed()
    }
}
