package dev.lotwise.feature.market

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlin.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** SPEC.md §9: changing one quote recomposes only that quote's row. */
@RunWith(AndroidJUnit4::class)
class MarketRecompositionTest {
    @get:Rule(order = 0)
    val compositions = CompositionCounter()

    @get:Rule(order = 1)
    val compose = createComposeRule()

    private val market = marketOf("AGRIX", "BANKA", "CACAO")

    @Before
    fun showThreeRows() {
        listOf("AGRIX", "BANKA", "CACAO").forEach { market.setPrice(it, 1_000) }
        compose.showMarket(market)
        compose.onNodeWithText("CACAO").assertIsDisplayed()
        // The counter sees the rows. Otherwise "no other row" below would mean nothing.
        assertEquals(3, compositions.runs["MarketRowItem"])
        compositions.reset()
    }

    @Test
    fun `a new quote recomposes only its own row`() {
        market.setPrice("BANKA", 1_005)

        compose.onNodeWithText("1.005").assertIsDisplayed()
        assertEquals(1, compositions.runs["MarketRowItem"])
    }

    @Test
    fun `a new quote runs no composable of the screen more than once`() {
        market.setPrice("BANKA", 1_005)

        compose.onNodeWithText("1.005").assertIsDisplayed()
        assertEquals(emptyMap<String, Int>(), compositions.runs.filterValues { it > 1 })
    }

    @Test
    fun `a lost connection recomposes nothing while there are prices`() {
        market.downSince.value = Instant.fromEpochSeconds(0)

        compose.waitForIdle()
        assertEquals(emptyMap<String, Int>(), compositions.runs)
    }
}
