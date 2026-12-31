package dev.lotwise.feature.market

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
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
    fun `a new quote recomposes only its own row, whatever the sort is`() {
        market.setPrice("AGRIX", 1_100, value = 30)
        market.setPrice("BANKA", 1_050, value = 20)
        listOf("Change", "Value", "Code").forEachIndexed { index, sort ->
            compose.onNodeWithText(sort).performClick()
            compose.waitForIdle()
            compositions.reset()

            market.setPrice("BANKA", 1_055 + 5 * index, value = 21L + index)

            compose.onNodeWithText("1.0${55 + 5 * index}").assertIsDisplayed()
            assertEquals(sort, 1, compositions.runs["MarketRowItem"])
            assertEquals(emptyMap<String, Int>(), compositions.runs.filterValues { it > 1 })
        }
    }

    @Test
    fun `a star recomposes only its own row`() {
        compose.star("BANKA").performClick()

        compose.star("BANKA").assertIsOn()
        assertEquals(1, compositions.runs["MarketRowItem"])
    }

    @Test
    fun `a new quote runs no composable of the screen more than once`() {
        market.setPrice("BANKA", 1_005)

        compose.onNodeWithText("1.005").assertIsDisplayed()
        assertEquals(emptyMap<String, Int>(), compositions.runs.filterValues { it > 1 })
    }

    @Test
    fun `a lost connection recomposes each row once, and so does the reconnect`() {
        for (downSince in listOf(Instant.fromEpochSeconds(0), null)) {
            market.downSince.value = downSince

            compose.waitForIdle()
            assertEquals(3, compositions.runs["MarketRowItem"])
            // What is above the list has no price.
            assertEquals(null, compositions.runs["MarketControls"])
            compositions.reset()
        }
    }

    @Test
    fun `a new quote recomposes only its own row, also after a reconnect`() {
        market.downSince.value = Instant.fromEpochSeconds(0)
        compose.waitForIdle()
        market.downSince.value = null
        compose.waitForIdle()
        compositions.reset()

        market.setPrice("BANKA", 1_005)

        compose.onNodeWithText("1.005").assertIsDisplayed()
        assertEquals(1, compositions.runs["MarketRowItem"])
    }
}
