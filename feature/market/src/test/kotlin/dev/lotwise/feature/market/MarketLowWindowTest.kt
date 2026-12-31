package dev.lotwise.feature.market

import android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
import android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.Surface
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.swipeWithVelocity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.lotwise.core.ui.LotwiseTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Where less than two rows fit below the tabs, the search and the sort, these scroll away with the
 * list (SPEC.md §7). It is as low as a phone on its side below the banner, with a bar of 80 dp. One dp
 * is one pixel.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w592dp-h307dp-mdpi", fontScale = 2f)
class MarketLowWindowTest {
    @get:Rule(order = 0)
    val compositions = CompositionCounter()

    @get:Rule(order = 1)
    val compose = createComposeRule()

    private val market = marketFromAToZ()

    private lateinit var inputMode: InputModeManager

    @Before
    fun show() {
        val viewModel = MarketViewModel(SavedStateHandle(), market)
        compose.setContent {
            inputMode = LocalInputModeManager.current
            LotwiseTheme {
                Surface { MarketScreen({}, contentPadding = BAR, viewModel = viewModel) }
            }
        }
    }

    @Test
    fun `a new quote composes only its own row, and nothing more than once`() {
        dragUp("Change", 200)
        compose.waitForIdle()
        compositions.reset()

        market.setPrice("STOKC", 1_300)

        compose.onNodeWithText("1.300").assertIsDisplayed()
        assertEquals(1, compositions.runs["MarketRowItem"])
        assertEquals(emptyMap<String, Int>(), compositions.runs.filterValues { it > 1 })
    }

    @Test
    fun `a scroll composes only the rows that come in`() {
        val before = compose.rows()
        compositions.reset()

        dragUp("Change", 200)

        val new = compose.rows().keys - before.keys
        assertNotEquals(before["STOKB"], compose.rows()["STOKB"])
        // One more can be ready below them.
        assertTrue("$new", compositions.runs.getValue("MarketRowItem") <= new.size + 1)
        // The place of the controls changes with every step, and nothing is composed for that.
        assertEquals(null, compositions.runs["LoadedMarket"])
        assertEquals(null, compositions.runs["MarketControls"])
    }

    @Test
    fun `another sort starts at the first row, and does not take the sort from under the finger`() {
        dragUp("Change", 100)
        val sort = compose.onNodeWithText("Code").assertIsDisplayed().getBoundsInRoot()
        val firstRow = compose.rows().getValue("STOKA")
        compose.onNodeWithText("All").assertIsNotDisplayed()

        compose.onNodeWithText("Code").performClick()

        assertEquals("STOKZ" to firstRow, compose.rows().entries.first().toPair())
        assertEquals(sort, compose.onNodeWithText("Code").getBoundsInRoot())
    }

    @Test
    fun `a row that leaves the watchlist does not bring the controls back over the other one`() {
        market.setStars("STOKA", "STOKB")
        compose.onNodeWithText("Watchlist").performClick()
        dragUp("Change", 160)

        compose.star("STOKA").performClick()

        compose.assertRows("STOKB")
        val row = compose.onNodeWithText("STOKB").getUnclippedBoundsInRoot()
        assertTrue("$row is behind the bar", row.bottom <= 227.dp)
    }

    @Test
    fun `a key that goes back to the sort brings it back`() {
        dragUp("Change", 300)
        compose.onNodeWithText("Value").assertIsNotDisplayed()

        compose.runOnUiThread { inputMode.requestInputMode(InputMode.Keyboard) }
        compose.onNodeWithText("STOKB").requestFocus().assertIsFocused().performKeyInput {
            keyDown(Key.ShiftLeft)
            // The star and the row of STOKA are in between.
            repeat(3) { pressKey(Key.Tab) }
            keyUp(Key.ShiftLeft)
        }

        compose.onNodeWithText("Value").assertIsFocused().assertIsDisplayed()
    }

    @Test
    fun `a scroll with TalkBack goes on by what is visible`() {
        val list = compose.onNode(hasScrollToIndexAction()).fetchSemanticsNode()
        val talkBack = (list.root as ViewRootForTest).view.accessibilityNodeProvider
        val before = compose.rows().getValue("STOKA")

        assertTrue(talkBack.performAction(list.id, ACTION_SCROLL_FORWARD, null))
        // Of the 307 dp, the bar covers 80.
        assertEquals(before - 227, compose.rows().getValue("STOKA"))
        compose.onNodeWithText("Value").assertIsNotDisplayed()

        assertTrue(talkBack.performAction(list.id, ACTION_SCROLL_BACKWARD, null))
        assertEquals(before, compose.rows().getValue("STOKA"))
        compose.onNodeWithText("Value").assertIsDisplayed()
    }

    private fun dragUp(text: String, distance: Int) =
        compose.onNodeWithText(text).performTouchInput {
            swipeWithVelocity(center, center - Offset(0f, distance.toFloat()), endVelocity = 0f)
        }

    private companion object {
        val BAR = PaddingValues(bottom = 80.dp)
    }
}
