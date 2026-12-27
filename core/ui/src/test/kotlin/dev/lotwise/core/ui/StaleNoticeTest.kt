package dev.lotwise.core.ui

import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StaleNoticeTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `it says how old the prices are and is announced politely`() {
        compose.setContent { LotwiseTheme { StaleNotice(since = "14:03:09") } }

        compose.onNodeWithText("No connection. Prices are from 14:03:09.")
            .assertIsDisplayed()
            .assert(isAnnouncedPolitely)
    }
}
