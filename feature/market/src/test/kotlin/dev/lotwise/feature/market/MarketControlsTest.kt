package dev.lotwise.feature.market

import android.app.Application
import android.os.Looper
import android.view.inputmethod.InputMethodManager
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.NativeKeyEvent
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher.Companion.expectValue
import androidx.compose.ui.test.SemanticsMatcher.Companion.keyNotDefined
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasImeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performKeyPress
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.lotwise.core.data.FakeMarketRepository
import dev.lotwise.core.data.stockInfo
import dev.lotwise.core.ui.LotwiseTheme
import dev.lotwise.core.ui.assertControls
import kotlinx.collections.immutable.persistentListOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The tabs, the search and the sort above the list. */
@RunWith(AndroidJUnit4::class)
class MarketControlsTest {
    @get:Rule
    val compose = createComposeRule()

    private val market = FakeMarketRepository(
        persistentListOf(
            stockInfo("AGRIX", "Golden Farms"),
            stockInfo("BANKA", "Union Savings"),
            stockInfo("CACAO", "Sweet Traders"),
        ),
    ).apply {
        setPrice("AGRIX", 995, value = 2)
        setPrice("BANKA", 1_005, value = 1)
        setPrice("CACAO", 1_000, value = 3)
    }

    // Tabs

    @Test
    fun `the tabs say which one is chosen, and the watchlist has the stocks with a star`() {
        market.setStars("BANKA")
        compose.showMarket(market)
        compose.onNodeWithText("All").assertIsSelected()
            .assert(expectValue(SemanticsProperties.Role, Role.Tab))
        compose.onNodeWithText("Watchlist").assertIsNotSelected().performClick()

        compose.assertRows("BANKA")
        compose.onNodeWithText("Watchlist").assertIsSelected()
        compose.onNodeWithText("All").assertIsNotSelected().performClick()
        compose.assertRows("AGRIX", "BANKA", "CACAO")
    }

    @Test
    fun `an empty watchlist explains how to add a stock, also during a search`() {
        compose.showMarket(market)
        compose.onNodeWithText("Watchlist").performClick()
        compose.onNodeWithText("Your watchlist is empty").assertIsDisplayed()
            .assert(hasText("To add a stock, tap the star beside it in the tab All."))

        compose.searchField().performTextInput("xyz")
        compose.onNodeWithText("Your watchlist is empty").assertIsDisplayed()
        compose.onNodeWithText("Nothing found").assertDoesNotExist()

        compose.onNodeWithText("All").performClick()
        compose.onNodeWithText("Your watchlist is empty").assertDoesNotExist()
        compose.onNodeWithText("Nothing found").assertIsDisplayed()
    }

    // Search

    @Test
    fun `every letter filters the list, and a button clears the search`() {
        compose.showMarket(market)
        compose.onNodeWithContentDescription("Clear the search").assertDoesNotExist()

        compose.searchField().performTextInput("o")
        compose.assertRows("AGRIX", "BANKA", "CACAO")
        compose.searchField().performTextInput("n")
        compose.assertRows("BANKA")

        compose.onNodeWithContentDescription("Clear the search").performClick()
        compose.assertSearchText("")
        compose.assertRows("AGRIX", "BANKA", "CACAO")
        compose.onNodeWithContentDescription("Clear the search").assertDoesNotExist()
    }

    @Test
    fun `a search without a match says what was searched for and offers to clear it`() {
        market.setStars("BANKA")
        compose.showMarket(market)
        compose.searchField().performTextInput(" gold! ")
        compose.onNodeWithText("Nothing found").assertIsDisplayed()
            .assert(hasText("No stock has “gold!” in its code or its name."))

        compose.searchField().performTextReplacement("gold")
        compose.onNodeWithText("Watchlist").performClick()
        compose.onNodeWithText("Nothing found").assertIsDisplayed()
            .assert(hasText("No stock in your watchlist has “gold” in its code or its name."))

        compose.onNodeWithText("Clear the search").performClick()
        compose.assertSearchText("")
        compose.assertRows("BANKA")
    }

    @Test
    fun `the search key of the keyboard only closes the keyboard`() {
        var timesClosed = 0
        val keyboard = object : SoftwareKeyboardController {
            override fun show() = Unit

            override fun hide() {
                timesClosed++
            }
        }
        val viewModel = MarketViewModel(SavedStateHandle(), market)
        compose.setContent {
            CompositionLocalProvider(LocalSoftwareKeyboardController provides keyboard) {
                Screen(viewModel)
            }
        }
        compose.searchField().performTextInput("sweet")

        compose.searchField().assert(hasImeAction(ImeAction.Search)).performImeAction()

        assertEquals(1, timesClosed)
        compose.searchField().assertIsFocused()
        compose.assertSearchText("sweet")
        compose.assertRows("CACAO")
    }

    @Test
    fun `a stock that opens ends the typing in the search, and nothing else`() {
        val inputMethods = shadowOf(
            ApplicationProvider.getApplicationContext<Application>()
                .getSystemService(InputMethodManager::class.java),
        )
        lateinit var inputMode: InputModeManager
        val viewModel = MarketViewModel(SavedStateHandle(), market)
        compose.setContent {
            inputMode = LocalInputModeManager.current
            Screen(viewModel)
        }
        compose.searchField().performClick()
        compose.searchField().performTextInput("o")
        compose.waitForIdle()
        assertTrue("The keyboard is not open", inputMethods.isSoftInputVisible)

        compose.onNodeWithText("BANKA").performClick()
        compose.searchField().assertIsNotFocused()
        assertFalse("The keyboard is still open", inputMethods.isSoftInputVisible)
        compose.assertSearchText("o")
        compose.assertRows("AGRIX", "BANKA", "CACAO")

        // Who opens a stock with the keys of a computer goes on from there to the next one.
        compose.runOnUiThread { inputMode.requestInputMode(InputMode.Keyboard) }
        val row = compose.onNodeWithText("CACAO").requestFocus().assertIsFocused()
        row.performKeyInput { pressKey(Key.Enter) }
        row.assertIsFocused()
    }

    /**
     * On a busy main thread, a frame can still draw the state after the first letter when the second
     * one is typed already. Here, a stopped lifecycle holds the next state back.
     */
    @Test
    fun `a letter that is typed before the last one is drawn stays`() {
        val owner = object : LifecycleOwner {
            override val lifecycle = LifecycleRegistry(this)
        }
        owner.lifecycle.currentState = Lifecycle.State.RESUMED
        val viewModel = MarketViewModel(SavedStateHandle(), market)
        compose.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides owner) { Screen(viewModel) }
        }
        val type = checkNotNull(
            compose.searchField().fetchSemanticsNode()
                .config[SemanticsActions.InsertTextAtCursor].action,
        )
        compose.mainClock.autoAdvance = false

        type(AnnotatedString("u"))
        // From the field to the view model and back, but not into a frame yet.
        repeat(3) {
            shadowOf(Looper.getMainLooper()).idle()
            compose.mainClock.scheduler.runCurrent()
        }
        owner.lifecycle.currentState = Lifecycle.State.CREATED
        type(AnnotatedString("n"))
        compose.mainClock.advanceTimeByFrame()
        type(AnnotatedString("i"))
        owner.lifecycle.currentState = Lifecycle.State.RESUMED
        compose.mainClock.autoAdvance = true

        compose.assertRows("BANKA")
        compose.assertSearchText("uni")
    }

    @Test
    fun `an undo with a keyboard changes the list too`() {
        compose.showMarket(market)
        val field = compose.searchField()
        field.performClick()
        field.performTextReplacement("sweet")
        field.performTextReplacement("golden")
        compose.assertRows("AGRIX")

        field.performKeyPress(KeyEvent(CtrlZ()))

        compose.assertSearchText("sweet")
        compose.assertRows("CACAO")
    }

    // Sort

    @Test
    fun `the sort says what it is, whether it is chosen, and its direction`() {
        compose.showMarket(market)
        assertSort("Code", "Sort by code", "Selected, from A to Z")
        assertNoSort("Change", "Sort by change")
        assertNoSort("Value", "Sort by traded value")

        compose.onNodeWithText("Change").performClick()
        assertSort("Change", "Sort by change", "Selected, highest first")
        assertNoSort("Code", "Sort by code")
        compose.assertRows("BANKA", "CACAO", "AGRIX")

        compose.onNodeWithText("Change").performClick()
        assertSort("Change", "Sort by change", "Selected, lowest first")
        compose.assertRows("AGRIX", "CACAO", "BANKA")

        compose.onNodeWithText("Value").performClick()
        assertSort("Value", "Sort by traded value", "Selected, highest first")
        compose.assertRows("CACAO", "AGRIX", "BANKA")

        compose.onNodeWithText("Code").performClick()
        compose.onNodeWithText("Code").performClick()
        assertSort("Code", "Sort by code", "Selected, from Z to A")
        compose.assertRows("CACAO", "BANKA", "AGRIX")
    }

    // Everything together

    @Test
    fun `the search text, the tab and the sort survive a recreated screen`() {
        market.setStars("AGRIX", "BANKA")
        var savedState = SavedStateHandle()
        var viewModel = MarketViewModel(savedState, market)
        val screen = StateRestorationTester(compose)
        screen.setContent { Screen(viewModel) }
        compose.onNodeWithText("Watchlist").performClick()
        compose.searchField().performTextInput("a")
        compose.onNodeWithText("Value").performClick()
        compose.onNodeWithText("Value").performClick()

        fun assertSameChoices() {
            compose.assertSearchText("a")
            compose.onNodeWithText("Watchlist").assertIsSelected()
            assertSort("Value", "Sort by traded value", "Selected, lowest first")
            compose.assertRows("BANKA", "AGRIX")
        }
        assertSameChoices()

        // As after a rotation, which keeps the view model.
        screen.emulateSavedInstanceStateRestore()
        assertSameChoices()

        // As after the system has killed the process.
        savedState = savedState.restored()
        viewModel = MarketViewModel(savedState, market)
        screen.emulateSavedInstanceStateRestore()
        assertSameChoices()
    }

    @Test
    @Config(qualifiers = "w360dp-h800dp")
    fun `everything that can be used has a label and at least 48 dp to touch`() = assertUsable()

    @Test
    @Config(qualifiers = "w320dp-h1200dp", fontScale = 2f)
    fun `at 200 percent text on a small phone, a finger still hits everything`() = assertUsable()

    private fun assertUsable() {
        compose.showMarket(market)
        compose.searchField().performTextInput("a")
        val aboveTheList = arrayOf(
            *arrayOf("All", "Watchlist", "Search", "Clear the search"),
            *arrayOf("Sort by code", "Sort by change", "Sort by traded value"),
        )
        compose.assertControls(
            *aboveTheList,
            "AGRIX, Golden Farms, 995 rupiah, down 0.50 percent",
            "AGRIX in the watchlist",
            "BANKA, Union Savings, 1,005 rupiah, up 0.50 percent",
            "BANKA in the watchlist",
            "CACAO, Sweet Traders, 1,000 rupiah, unchanged",
            "CACAO in the watchlist",
        )
        // A smaller star would take these touches from the row beside it.
        compose.star("BANKA").assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)

        compose.searchField().performTextReplacement("xyz")
        compose.assertControls(*aboveTheList, "Clear the search")
    }

    @Composable
    private fun Screen(viewModel: MarketViewModel) = LotwiseTheme {
        Surface { MarketScreen(onStockClick = {}, viewModel = viewModel) }
    }

    private fun assertSort(label: String, spoken: String, state: String) {
        compose.onNodeWithText(label).assertIsSelected()
            .assertContentDescriptionEquals(spoken)
            .assert(expectValue(SemanticsProperties.StateDescription, state))
            .assertIsButton("turn the order around")
    }

    private fun assertNoSort(label: String, spoken: String) {
        compose.onNodeWithText(label).assertIsNotSelected()
            .assertContentDescriptionEquals(spoken)
            // TalkBack says "not selected" by itself.
            .assert(keyNotDefined(SemanticsProperties.StateDescription))
            .assertIsButton(action = null)
    }

    /**
     * Not a radio button: a chosen one cannot be tapped with TalkBack, so its user could not turn the
     * order around.
     */
    private fun SemanticsNodeInteraction.assertIsButton(action: String?) {
        assert(expectValue(SemanticsProperties.Role, Role.Button))
        assertEquals(action, fetchSemanticsNode().config[SemanticsActions.OnClick].label)
    }
}

/**
 * Ctrl and Z, as a phone sends it: without a character. Robolectric has one for every key, so
 * `performKeyInput` would only type a letter.
 */
private class CtrlZ : NativeKeyEvent(0, 0, ACTION_DOWN, KEYCODE_Z, 0, META_CTRL_ON) {
    override fun getUnicodeChar() = 0
}
