package dev.lotwise.feature.portfolio

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.lotwise.core.data.FakeOrderRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** SPEC.md §5.5: release builds do not contain the debug "Connection" menu. */
@RunWith(AndroidJUnit4::class)
class NoConnectionMenuTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `a release build has neither the button nor its texts`() {
        val orders = FakeOrderRepository()
        val market = market()
        compose.showPortfolio(orders, market)
        compose.onNodeWithText("Loading").assertIsDisplayed()
        compose.onNodeWithText("Connection").assertDoesNotExist()

        orders.setTradedAccount()
        market.setPrices()

        compose.onNodeWithText("Total value").assertIsDisplayed()
        compose.onNodeWithText("Connection").assertDoesNotExist()

        val context = ApplicationProvider.getApplicationContext<Context>()
        val texts = R.string::class.java.fields.map { context.getString(it.getInt(null)) }
        // All texts of the module are in this list. Otherwise the next line would mean nothing.
        assertTrue("$texts", "Total value" in texts)
        val menu =
            setOf("Connection", "Drop for 10 seconds", "Drop for 1 minute", "Lose the next reply")
        assertEquals(emptySet<String>(), menu.intersect(texts.toSet()))
    }
}
