package dev.lotwise.feature.market

import androidx.compose.material3.Surface
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.lifecycle.SavedStateHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.lotwise.core.data.FakeMarketRepository
import dev.lotwise.core.model.StockCode
import dev.lotwise.core.ui.LotwiseTheme
import dev.lotwise.core.ui.PriceColors
import kotlin.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Which rows flash, frame by frame. How a flash looks is tested in `:core:ui`. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w360dp-h400dp-notnight")
class MarketFlashTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var prices: PriceColors

    @Test
    fun `only the row with the new price flashes`() {
        val market = marketOf("AGRIX", "BANKA", "CACAO")
        show(market, "AGRIX", "BANKA", "CACAO")

        market.setPrice("BANKA", 1_005)

        assertEquals(setOf("BANKA"), rowsThatFlash("AGRIX", "BANKA", "CACAO"))
    }

    @Test
    fun `the row of the open stock flashes on its mark`() {
        val market = marketOf("AGRIX", "BANKA", "CACAO")
        show(market, "AGRIX", "BANKA", "CACAO", openStock = StockCode("BANKA"))
        compose.onNodeWithText("BANKA").assertIsSelected()

        market.setPrice("BANKA", 995)

        assertEquals(setOf("BANKA"), rowsThatFlash("AGRIX", "BANKA", "CACAO"))
    }

    @Test
    fun `after a lost connection, only the row with a new price flashes`() {
        val market = marketOf("AGRIX", "BANKA", "CACAO")
        show(market, "AGRIX", "BANKA", "CACAO", openStock = StockCode("AGRIX"))

        market.downSince.value = Instant.fromEpochSeconds(0)
        assertEquals(emptySet<String>(), rowsThatFlash("AGRIX", "BANKA", "CACAO"))

        market.setPrice("BANKA", 1_005)
        market.downSince.value = null
        assertEquals(setOf("BANKA"), rowsThatFlash("AGRIX", "BANKA", "CACAO"))
    }

    @Test
    fun `a row that moves down for a new stock does not flash`() {
        val market = marketOf("AGRIX", "BANKA", "CACAO")
        show(market, "BANKA", "CACAO")

        market.setPrice("AGRIX", 64)

        assertEquals(emptySet<String>(), rowsThatFlash("AGRIX", "BANKA", "CACAO"))
    }

    @Test
    fun `when a new price changes the order, only its own row flashes`() {
        val market = marketOf("AGRIX", "BANKA", "CACAO")
        show(market, "AGRIX", "BANKA", "CACAO", sort = "Change")

        market.setPrice("CACAO", 1_005)

        assertEquals(setOf("CACAO"), rowsThatFlash("AGRIX", "BANKA", "CACAO"))
        val tops = listOf("CACAO", "AGRIX", "BANKA").map {
            compose.onNodeWithText(it).getBoundsInRoot().top
        }
        assertEquals(tops.sorted(), tops)
    }

    @Test
    fun `a row whose price has changed out of sight does not flash when it comes back`() {
        val codes = ('A'..'Z').map { "STOK$it" }
        val market = marketOf(*codes.toTypedArray())
        show(market, *codes.toTypedArray())
        val list = compose.onNode(hasScrollToIndexAction())

        list.performScrollToIndex(codes.lastIndex)
        advance()
        compose.onNodeWithText("STOKA").assertDoesNotExist()
        market.setPrice("STOKA", 1_005)
        advance()
        list.performScrollToIndex(0)

        assertEquals(emptySet<String>(), rowsThatFlash("STOKA", "STOKB"))
        compose.onNodeWithText("1.005").assertExists()
    }

    /** Shows the [codes] at 1.000 with the clock under the control of the test. */
    private fun show(
        market: FakeMarketRepository,
        vararg codes: String,
        sort: String = "Code",
        openStock: StockCode? = null,
    ) {
        codes.forEach { market.setPrice(it, 1_000) }
        val viewModel = MarketViewModel(SavedStateHandle(), market)
        compose.setContent {
            LotwiseTheme {
                prices = LotwiseTheme.prices
                Surface {
                    MarketScreen(onStockClick = {}, openStock = openStock, viewModel = viewModel)
                }
            }
        }
        compose.onNodeWithText(codes.first()).assertIsDisplayed()
        if (sort != "Code") compose.onNodeWithText(sort).performClick()
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
    }

    private fun advance() = repeat(10) { compose.mainClock.advanceTimeByFrame() }

    /** A flash is at its strongest in its first frame, so a few frames are enough to see it. */
    private fun rowsThatFlash(vararg codes: String): Set<String> = buildSet {
        repeat(10) {
            compose.mainClock.advanceTimeByFrame()
            codes.filterTo(this) { isFlashing(it) }
        }
    }

    private fun isFlashing(code: String): Boolean {
        val row = compose.onAllNodesWithText(code)
        if (row.fetchSemanticsNodes().isEmpty()) return false
        val image = row.onFirst().captureToImage()
        val pixels = IntArray(image.width * image.height).also(image::readPixels)
        return pixels.any { it == prices.flashUp.toArgb() || it == prices.flashDown.toArgb() }
    }
}
