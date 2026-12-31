package dev.lotwise.core.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The checks that every screen has to pass find each fault, and name the element that has it. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w360dp-h800dp-xhdpi")
class ScreenChecksTest {
    @get:Rule
    val compose = createComposeRule()

    private var content by mutableStateOf<@Composable () -> Unit>({})

    @Before
    fun show() = compose.setContent {
        LotwiseTheme { Box(Modifier.fillMaxSize()) { content() } }
    }

    @Test
    fun `a button in a field and two controls side by side are fine, and none is forgotten`() {
        content = {
            Row {
                OutlinedTextField(
                    state = rememberTextFieldState(),
                    modifier = Modifier.width(200.dp),
                    label = { Text("Search") },
                    trailingIcon = { IconButton({}) { BackIcon("Clear") } },
                )
                Control("Buy", 48.dp)
                Control("Sell", 48.dp)
            }
        }
        compose.assertControls("Search", "Clear", "Buy", "Sell")
        assertFindsControl("Sell", "Search", "Clear", "Buy")
    }

    @Test
    fun `a control that is too small is found`() {
        // Compose adds 4 dp on each side, but in the corner two of them are outside of the window.
        content = { Control("Buy", 40.dp) }
        assertFindsControl("\"Buy\" has only 44.0.dp x 44.0.dp", "Buy")
    }

    @Test
    fun `a control without a label for TalkBack is found`() {
        listOf<@Composable () -> Unit>(
            { BackIcon(null) },
            { Text(" ") },
            { Text("Buy", Modifier.semantics { hideFromAccessibility() }) },
        ).forEach { label ->
            content = { Button({}) { label() } }
            assertFindsControl("No label", "")
        }
    }

    @Test
    fun `two controls that take the touches of each other are found`() {
        content = {
            Row(Modifier.padding(16.dp)) {
                Control("Buy", 40.dp)
                Control("Sell", 40.dp)
            }
        }
        assertFindsControl("\"Sell\" is on \"Buy\"", "Buy", "Sell")
        // All of the lower one is covered, or too much of it.
        for ((lower, upper) in listOf(48.dp to 96.dp, 64.dp to 48.dp)) {
            content = {
                Box {
                    Control("Buy", lower)
                    Control("Sell", upper)
                }
            }
            assertFindsControl("\"Sell\" is on \"Buy\"", "Buy", "Sell")
        }
    }

    @Test
    fun `a text that is cut off, broken or covered is found`() {
        content = { Text("Buy and sell") }
        compose.assertAllIsWhole("Buy and sell")
        assertFindsText("Another text", "Another text")

        content = { Text("Buy and sell", Modifier.width(40.dp), maxLines = 1) }
        assertFindsText("End of \"Buy and sell\"")
        content = { Text("Buy and sell", Modifier.height(8.dp)) }
        assertFindsText("\"Buy and sell\" is too high")
        content = { Text("Portfolio", Modifier.width(40.dp)) }
        assertFindsText("Line 0 of \"Portfolio\"")
        content = { Text("Buy and sell", Modifier.offset(x = (-8).dp)) }
        assertFindsText("On screen: \"Buy and sell\"")
        content = {
            Text("Buy")
            Text("Sell")
        }
        assertFindsText("is on")
    }

    @Composable
    private fun Control(label: String, size: Dp) =
        Box(Modifier.size(size).clickable {}.semantics { contentDescription = label })

    @Composable
    private fun BackIcon(label: String?) = Icon(painterResource(R.drawable.ic_arrow_back), label)

    private fun assertFindsControl(fault: String, vararg labels: String) =
        assertFinds(fault) { compose.assertControls(*labels) }

    private fun assertFindsText(fault: String, vararg expected: String) =
        assertFinds(fault) { compose.assertAllIsWhole(*expected) }

    private fun assertFinds(fault: String, check: () -> Unit) {
        val message = assertThrows(AssertionError::class.java) { check() }.message!!
        assertTrue(message, fault in message)
    }
}
