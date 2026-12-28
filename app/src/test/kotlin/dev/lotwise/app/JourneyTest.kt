package dev.lotwise.app

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.waitUntilExactlyOneExists
import androidx.compose.ui.test.waitUntilNodeCount
import androidx.test.ext.junit.runners.AndroidJUnit4
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The real app with nothing replaced, so it runs on the real clock and the prices move. */
@OptIn(ExperimentalTestApi::class)
@HiltAndroidTest
@Config(application = HiltTestApplication::class)
@RunWith(AndroidJUnit4::class)
class JourneyTest {
    @get:Rule
    val hilt = HiltAndroidRule(this)

    @After
    fun end() = endTheApp()

    @Test
    fun `from the market to a stock, to a ticket, to the new order and back`() = appTest(PHONE) {
        val market = hasScrollToIndexAction()
        await(market).performScrollToNode(isRow(QUIET_STOCK))
        openStock(QUIET_STOCK)

        // The fifth best price is so far away that the order stays open.
        val bids = hasContentDescription("Bid, ", substring = true)
        waitUntilNodeCount(bids, count = 5, LONG)
        val price = tapLowestBid(bids)
        await(field("Price")).assertInput(price)
        onNode(field("Lots")).performTextReplacement("7")
        await(hasText("Buy 7 lots")).performScrollTo().performClick()

        val order = "Buy 7 lots of $QUIET_STOCK at $price rupiah"
        await(hasContentDescription(order, substring = true)).assertIsDisplayed()
        tab("Orders").assertIsSelected()
        onNode(isDialog()).assertDoesNotExist()

        back()
        tab("Market").assertIsSelected()
        onNodeWithContentDescription("Back").assertIsDisplayed()
        tab("Market").performClick()
        await(market).assertIsDisplayed()
        onNodeWithContentDescription("Back").assertDoesNotExist()
    }

    /** What comes from the exchange or from the database takes a moment. */
    private fun AppTest.await(matcher: SemanticsMatcher): SemanticsNodeInteraction {
        waitUntilExactlyOneExists(matcher, LONG)
        return onNode(matcher)
    }

    /** Reads the price and taps it at once, before the book can move. */
    private fun AppTest.tapLowestBid(bids: SemanticsMatcher): String {
        waitForIdle()
        return runOnUiThread {
            val lowest = onAllNodes(bids).fetchSemanticsNodes().last()
            lowest.config[SemanticsActions.OnClick].action!!()
            lowest.config[SemanticsProperties.ContentDescription].single()
                .substringAfter("Bid, ").substringBefore(" rupiah")
        }
    }

    private companion object {
        /** It has few trades, and a price under 1,000 rupiah. */
        const val QUIET_STOCK = "MZNKO"

        /** In milliseconds. The first quote needs up to 5 seconds, and more when others build. */
        const val LONG = 60_000L
    }
}
