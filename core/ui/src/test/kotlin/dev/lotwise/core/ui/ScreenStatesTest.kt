package dev.lotwise.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTouchHeightIsEqualTo
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
class ScreenStatesTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `loading is one element with a text and a progress`() {
        show { LoadingState() }

        compose.onNode(hasText("Loading")).assertIsDisplayed()
            .assert(hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate))
    }

    @Test
    fun `an empty screen says what to do and offers a button`() {
        var clicks = 0
        show { EmptyState("No orders yet", "Buy a stock first.", actionLabel = "Go") { clicks++ } }

        compose.onNodeWithText("No orders yet").assertIsDisplayed()
        compose.onNodeWithText("Buy a stock first.").assertIsDisplayed()
        compose.onNodeWithText("Go").performClick()
        assertEquals(1, clicks)
    }

    @Test
    fun `an error offers a button and is announced`() {
        var clicks = 0
        show { ErrorState("No connection", "Please wait.", actionLabel = "Retry") { clicks++ } }

        compose.onNodeWithText("No connection").assertIsDisplayed().assert(isAnnouncedPolitely)
        compose.onNodeWithText("Please wait.").assertIsDisplayed()
        compose.onNodeWithText("Retry").performClick()
        assertEquals(1, clicks)
    }

    @Test
    fun `without a label there is no button`() {
        show {
            EmptyState("No orders yet", "Buy a stock first.")
            ErrorState("No connection", "Please wait.")
        }

        compose.onAllNodes(hasClickAction()).assertCountEquals(0)
    }

    @Test
    fun `TalkBack reads the title and the message together, and then the button`() {
        show { EmptyState("No orders yet", "Buy a stock first.", actionLabel = "Go") }

        val stops = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text))
            .fetchSemanticsNodes()
            .map { stop -> stop.config.getOrNull(SemanticsProperties.Text)?.map { it.text } }
        assertEquals(listOf(listOf("No orders yet", "Buy a stock first."), listOf("Go")), stops)
    }

    @Test
    fun `the button is at least 48 dp high`() {
        show { EmptyState("No orders yet", "Buy a stock first.", actionLabel = "Go") }

        compose.onNodeWithText("Go").assertTouchHeightIsEqualTo(48.dp)
        compose.assertControls("Go")
    }

    @Test
    @Config(qualifiers = "w320dp-h320dp", fontScale = 2f)
    fun `at 200 percent text on a small screen, the user can scroll to everything`() {
        show {
            ErrorState(
                title = "There is no connection to the exchange",
                message = "The app tries again by itself. The prices come back after that.",
                actionLabel = "Try again now",
            )
        }

        listOf(
            "The app tries again by itself. The prices come back after that.",
            "There is no connection to the exchange",
            "Try again now",
        ).forEach {
            val text = compose.onNodeWithText(it, useUnmergedTree = true)
            text.performScrollTo().assertIsDisplayed()
            text.assertIsWhole()
        }
    }

    private fun show(content: @Composable () -> Unit) =
        compose.setContent { LotwiseTheme(content = content) }
}
