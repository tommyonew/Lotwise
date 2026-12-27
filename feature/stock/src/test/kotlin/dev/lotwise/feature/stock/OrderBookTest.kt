package dev.lotwise.feature.stock

import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsMatcher.Companion.keyIsDefined
import androidx.compose.ui.test.SemanticsMatcher.Companion.keyNotDefined
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.lotwise.core.model.Price
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w360dp-h1100dp-notnight-xhdpi")
class OrderBookTest {
    @get:Rule
    val compose = createComposeRule()

    private val market = market()

    @Test
    fun `it shows the best five levels of each side, from the best price on`() {
        market.setStock(
            code = BANKA,
            bids = levels(1_000 to 1, 995 to 1_174, 990 to 3, 985 to 4, 980 to 5, 975 to 6),
            offers = levels(
                1_005 to 7,
                1_010 to 8,
                1_015 to 9,
                1_020 to 10,
                1_025 to 11,
                1_030 to 12,
            ),
        )
        compose.showStock(market)

        assertEquals(
            listOf(
                "Bid, 1,000 rupiah, 1 lot",
                "Bid, 995 rupiah, 1,174 lots",
                "Bid, 990 rupiah, 3 lots",
                "Bid, 985 rupiah, 4 lots",
                "Bid, 980 rupiah, 5 lots",
            ),
            levelsFromTheTop("Bid, "),
        )
        assertEquals(
            listOf(
                "Offer, 1,005 rupiah, 7 lots",
                "Offer, 1,010 rupiah, 8 lots",
                "Offer, 1,015 rupiah, 9 lots",
                "Offer, 1,020 rupiah, 10 lots",
                "Offer, 1,025 rupiah, 11 lots",
            ),
            levelsFromTheTop("Offer, "),
        )
        level("Bid, 995 rupiah, 1,174 lots").assertTextEquals("995", "1.174")
        compose.onNodeWithText("Bids").assertIsDisplayed()
        compose.onNodeWithText("Offers").assertIsDisplayed()
    }

    @Test
    fun `the bars of both sides are sized against the largest level of the book`() {
        market.setStock(
            code = BANKA,
            bids = levels(1_000 to 400, 995 to 200, 990 to 1),
            offers = levels(1_005 to 100, 1_010 to 800),
        )
        var background = Color.Unspecified
        compose.showStock(market, readTheme = { background = MaterialTheme.colorScheme.surface })

        val width = lineAcross("Offer, 1,010 rupiah, 800 lots").size
        fun assertBar(length: Int, level: String) =
            assertEquals(level, length, lineAcross(level).count { it != background.toArgb() })
        assertBar(width, "Offer, 1,010 rupiah, 800 lots")
        assertBar(width / 8, "Offer, 1,005 rupiah, 100 lots")
        assertBar(width / 2, "Bid, 1,000 rupiah, 400 lots")
        assertBar(width / 4, "Bid, 995 rupiah, 200 lots")
        // The width is less than 800 pixels, so the share of 1 lot would be less than one.
        assertBar(1, "Bid, 990 rupiah, 1 lot")
    }

    @Test
    fun `a tap on a level calls back with its price`() {
        market.setStock(
            code = BANKA,
            bids = levels(1_000 to 120, 995 to 340),
            offers = levels(1_005 to 80, 1_010 to 260),
        )
        val tapped = mutableListOf<Price>()
        compose.showStock(market, onPriceClick = { tapped += it })

        level("Bid, 995 rupiah, 340 lots").assertHeightIsAtLeast(48.dp).performClick()
        level("Offer, 1,010 rupiah, 260 lots").assertHeightIsAtLeast(48.dp).performClick()

        assertEquals(listOf(Price(995), Price(1_010)), tapped)
    }

    @Test
    fun `a level that moves away under the finger does not call back with another price`() {
        market.setStock(BANKA, offers = levels(1_005 to 80, 1_010 to 260))
        val tapped = mutableListOf<Price>()
        compose.showStock(market, onPriceClick = { tapped += it })

        level("Offer, 1,005 rupiah, 80 lots").performTouchInput { down(center) }
        market.setStock(BANKA, offers = levels(1_010 to 260, 1_015 to 90))
        // It is now at the place of the finger.
        level("Offer, 1,010 rupiah, 260 lots").performTouchInput { up() }
        compose.waitForIdle()

        assertEquals(emptyList<Price>(), tapped)
    }

    @Test
    fun `TalkBack reads a level as one sentence and says what a tap does`() {
        market.setStock(BANKA, bids = levels(1_005 to 120))
        compose.showStock(market)

        // The description of the level alone, without those of the texts in it.
        val isLevel = hasClickAction() and keyIsDefined(SemanticsProperties.ContentDescription)
        compose.onNode(isLevel, useUnmergedTree = true)
            .assertContentDescriptionEquals("Bid, 1,005 rupiah, 120 lots")
            .assert(
                SemanticsMatcher("a tap opens the ticket") {
                    it.config.getOrNull(SemanticsActions.OnClick)?.label ==
                        "open the ticket with this price"
                },
            )
        // TalkBack reads the texts of a level after its description, except for the hidden ones.
        val isReadAgain = hasAnyAncestor(isLevel) and
            keyIsDefined(SemanticsProperties.Text) and
            keyNotDefined(SemanticsProperties.HideFromAccessibility)
        compose.onAllNodes(isReadAgain, useUnmergedTree = true).assertCountEquals(0)
    }

    @Test
    fun `a side without a level says so`() {
        market.setStock(BANKA, bids = levels(1_250 to 120))
        compose.showStock(market)

        compose.onNodeWithText("No offers").assertIsDisplayed()
        compose.onNodeWithText("No bids").assertDoesNotExist()

        market.setStock(BANKA, offers = levels(850 to 120))

        compose.onNodeWithText("No bids").assertIsDisplayed()
        compose.onNodeWithText("No offers").assertDoesNotExist()

        market.setStock(BANKA)

        compose.onNodeWithText("No bids").assertIsDisplayed()
        compose.onNodeWithText("No offers").assertIsDisplayed()
    }

    @Test
    fun `on a phone the best bid and the best offer are side by side`() {
        market.setStock(BANKA, bids = levels(1_000 to 120), offers = levels(1_005 to 80))
        compose.showStock(market)

        val bid = level("Bid, 1,000 rupiah, 120 lots").getBoundsInRoot()
        val offer = level("Offer, 1,005 rupiah, 80 lots").getBoundsInRoot()
        assertEquals(bid.top, offer.top)
        assertTrue("$bid $offer", bid.right < offer.left)
    }

    // On a tablet the screen can get only a part of the window.
    @Test
    @Config(qualifiers = "w1280dp-h1600dp")
    fun `where the screen is too narrow for both sides, the offers are below the bids`() {
        market.setStock(BANKA, bids = levels(1_000 to 120), offers = levels(1_005 to 80))
        compose.showStock(market, Modifier.width(240.dp))

        val bid = level("Bid, 1,000 rupiah, 120 lots").getBoundsInRoot()
        val offer = level("Offer, 1,005 rupiah, 80 lots").getBoundsInRoot()
        assertEquals(bid.left, offer.left)
        assertTrue("$bid $offer", bid.bottom < offer.top)
    }

    private fun level(description: String) = compose.onNodeWithContentDescription(description)

    /** What TalkBack says for the levels of one side, in the order in which they are shown. */
    private fun levelsFromTheTop(side: String): List<String> =
        compose.onAllNodes(hasContentDescription(side, substring = true)).fetchSemanticsNodes()
            .sortedBy { it.boundsInRoot.top }
            .map { it.config[SemanticsProperties.ContentDescription].single() }

    /** The pixels of a level from its left to its right end, on a line above its texts. */
    private fun lineAcross(level: String): IntArray {
        val image = level(level).captureToImage()
        return IntArray(image.width).also {
            image.readPixels(it, startY = image.height / 5, height = 1)
        }
    }
}
