package dev.lotwise.feature.market

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher.Companion.keyIsDefined
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.SavedStateHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.lotwise.core.model.StockCode
import dev.lotwise.core.ui.LotwiseTheme
import dev.lotwise.core.ui.PriceColors
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The mark on the row of the stock that is open beside the list (SPEC.md §7). */
@RunWith(AndroidJUnit4::class)
class MarketOpenStockTest {
    @get:Rule(order = 0)
    val compositions = CompositionCounter()

    @get:Rule(order = 1)
    val compose = createComposeRule()

    private val market = marketOf("AGRIX", "BANKA", "CACAO")
    private var openStock by mutableStateOf<StockCode?>(null)
    private var direction by mutableStateOf(LayoutDirection.Ltr)
    private lateinit var colors: ColorScheme
    private lateinit var prices: PriceColors

    private val isRow = hasClickAction() and hasContentDescription(" rupiah, ", substring = true)

    @Before
    fun show() {
        listOf("AGRIX", "BANKA", "CACAO").forEach { market.setPrice(it, 1_005) }
        val viewModel = MarketViewModel(SavedStateHandle(), market)
        compose.setContent {
            LotwiseTheme {
                colors = MaterialTheme.colorScheme
                prices = LotwiseTheme.prices
                CompositionLocalProvider(LocalLayoutDirection provides direction) {
                    Surface { MarketScreen({}, openStock = openStock, viewModel = viewModel) }
                }
            }
        }
        compose.assertRows("AGRIX", "BANKA", "CACAO")
    }

    @Test
    fun `TalkBack says which stock is open, and nothing new about the others`() {
        openStock = StockCode("BANKA")
        assertSelected("BANKA")
        // The description of the row alone, without those of the texts in it.
        compose.onNode(isRow and isSelected(), useUnmergedTree = true)
            .assertContentDescriptionEquals("BANKA, BANKA Company, 1,005 rupiah, up 0.50 percent")

        openStock = StockCode("CACAO")
        assertSelected("CACAO")

        openStock = null
        assertSelected()
    }

    @Test
    fun `another stock recomposes only the two rows, and a new quote still only its own`() {
        openStock = StockCode("AGRIX")
        assertSelected("AGRIX")
        compositions.reset()

        openStock = StockCode("BANKA")
        assertSelected("BANKA")
        assertEquals(2, compositions.runs["MarketRowItem"])

        for (code in listOf("BANKA", "CACAO")) {
            compositions.reset()
            market.setPrice(code, 1_010)
            compose.waitForIdle()
            assertEquals(code, 1, compositions.runs["MarketRowItem"])
        }
    }

    @Test
    @Config(qualifiers = "notnight")
    fun `in the light theme, the mark can be seen, and everything on it too`() = assertMark()

    @Test
    @Config(qualifiers = "night")
    fun `in the dark theme, the mark can be seen, and everything on it too`() = assertMark()

    @Test
    fun `where the language reads from right to left, the bar is on the right`() {
        direction = LayoutDirection.Rtl
        openStock = StockCode("BANKA")
        val row = compose.onNodeWithText("BANKA").captureToImage().toPixelMap()
        assertEquals(colors.primary, row[row.width - 1, row.height / 2])
        assertNotEquals(colors.primary, row[0, row.height / 2])
    }

    private fun assertMark() {
        openStock = StockCode("BANKA")
        val row = compose.onNodeWithText("BANKA").captureToImage().toPixelMap()
        // Above the price, and beside the star.
        val background = row[row.width - 1, 0]
        assertNotEquals(colors.surface, background)
        assertEquals(background, compose.star("BANKA").captureToImage().toPixelMap()[0, 0])

        val texts = mapOf(
            "code and price" to colors.onSurface,
            "name" to colors.onSurfaceVariant,
            "up" to prices.up,
            "down" to prices.down,
            "unchanged" to prices.unchanged,
        )
        texts.forEach { (name, color) ->
            val contrast = contrast(color, background)
            assertTrue("$name has a contrast of $contrast", contrast >= 4.5f)
        }
        // The part of the mark that does not depend on the colour. The accessibility guidelines ask
        // for 3 : 1 when something is not a text.
        val bar = row[0, row.height / 2]
        assertTrue("The bar has ${contrast(bar, background)}", contrast(bar, background) >= 3f)

        mapOf("up" to prices.flashUp, "down" to prices.flashDown).forEach { (name, flash) ->
            val difference = difference(flash, background)
            assertTrue("The flash $name differs by $difference", difference >= 0.04f)
        }
    }

    /** Only these rows are selected. TalkBack would say "not selected" where it is only false. */
    private fun assertSelected(vararg codes: String) {
        val rows = compose.onAllNodes(isRow and keyIsDefined(SemanticsProperties.Selected))
        assertEquals(
            codes.toList(),
            rows.fetchSemanticsNodes().map { it.config[SemanticsProperties.Text].first().text },
        )
        codes.forEach { compose.onNodeWithText(it).assertIsSelected() }
    }

    /** The contrast ratio of the accessibility guidelines (WCAG 2), from 1 to 21. */
    private fun contrast(one: Color, other: Color): Float {
        val lighter = maxOf(one.luminance(), other.luminance())
        val darker = minOf(one.luminance(), other.luminance())
        return (lighter + 0.05f) / (darker + 0.05f)
    }

    /**
     * How different two backgrounds look, also when both are equally bright: the distance in Oklab.
     * The eye sees one from about 0.02 on, side by side and without a hurry.
     */
    private fun difference(one: Color, other: Color): Float {
        val (a, b) = listOf(one, other).map { it.convert(ColorSpaces.Oklab) }
        val steps = listOf(a.red - b.red, a.green - b.green, a.blue - b.blue)
        return sqrt(steps.map { it * it }.sum())
    }
}
