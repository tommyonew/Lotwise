package dev.lotwise.feature.portfolio

import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.lotwise.core.data.FakeOrderRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The menu that only the debug variant has. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w360dp-h800dp-xhdpi")
class ConnectionMenuTest {
    @get:Rule
    val compose = createComposeRule()

    private val orders = FakeOrderRepository()
    private val market = market()

    @Test
    fun `each entry calls back once and closes the menu`() {
        val calls = mutableListOf<String>()
        compose.showPortfolio(
            orders = orders,
            market = market,
            onDropLink = { calls += "drop for $it" },
            onLoseNextReply = { calls += "lose the reply" },
        )

        val entries = mapOf(
            "Drop for 10 seconds" to "drop for 10s",
            "Drop for 1 minute" to "drop for 1m",
            "Lose the next reply" to "lose the reply",
        )
        entries.forEach { (entry, call) ->
            compose.onNodeWithText("Connection").performClick()
            compose.onNodeWithText(entry).assertHeightIsAtLeast(48.dp).performClick()

            assertEquals(listOf(call), calls)
            compose.onNodeWithText(entry).assertDoesNotExist()
            calls.clear()
        }
    }

    @Test
    fun `the button is at the top right, whether it is loading or not`() {
        compose.showPortfolio(orders, market)
        compose.onNodeWithText("Loading").assertIsDisplayed()
        assertButtonIsAtTheTopRight()

        orders.setTradedAccount()
        market.setPrices()

        compose.onNodeWithText("Total value").assertIsDisplayed()
        assertButtonIsAtTheTopRight()
    }

    private fun assertButtonIsAtTheTopRight() {
        val button = compose.onNodeWithText("Connection").assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp).getBoundsInRoot()
        assertTrue("$button", button.top < 8.dp && button.right in 344.dp..360.dp)
    }
}
