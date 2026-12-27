package dev.lotwise.feature.market

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.Surface
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.roundToIntRect
import androidx.lifecycle.SavedStateHandle
import dev.lotwise.core.data.FakeMarketRepository
import dev.lotwise.core.data.Latest
import dev.lotwise.core.data.MarketRepository
import dev.lotwise.core.data.StockQuote
import dev.lotwise.core.data.stockInfo
import dev.lotwise.core.data.stockQuote
import dev.lotwise.core.model.StockCode
import dev.lotwise.core.ui.LotwiseTheme
import kotlinx.collections.immutable.ImmutableMap
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.collections.immutable.toImmutableSet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.rules.TestWatcher
import org.junit.runner.Description

/** A market with these stocks, and without a quote. */
fun marketOf(vararg codes: String) =
    FakeMarketRepository(codes.map { stockInfo(it) }.toImmutableList())

fun FakeMarketRepository.setPrice(
    code: String,
    price: Int,
    reference: Int = 1_000,
    value: Long = 0,
) = setQuote(StockCode(code), stockQuote(price, reference, value))

/** Puts a star on these stocks alone. */
fun FakeMarketRepository.setStars(vararg codes: String) {
    watchlist.value = codes.map { StockCode(it) }.toImmutableSet()
}

/** Live, but empty. A fake without a quote is still loading instead. */
fun marketWithoutStocks(): MarketRepository =
    object : MarketRepository by FakeMarketRepository(persistentListOf()) {
        override val quotes: Flow<Latest<ImmutableMap<StockCode, StockQuote>>> =
            flowOf(Latest(persistentMapOf(), downSince = null))
    }

/** What a new process gets: another handle, with the values that the old one had saved. */
fun SavedStateHandle.restored() = SavedStateHandle(keys().associateWith { get<Any?>(it) })

@OptIn(ExperimentalCoroutinesApi::class)
class MainDispatcherRule : TestWatcher() {
    override fun starting(description: Description) = Dispatchers.setMain(StandardTestDispatcher())

    override fun finished(description: Description) = Dispatchers.resetMain()
}

/** A market on the screen. What it shows is always read after everything before has been done. */
@OptIn(ExperimentalCoroutinesApi::class)
internal class ShownMarket(val viewModel: MarketViewModel, private val test: TestScope) {
    val state: MarketUiState
        get() {
            test.runCurrent()
            return viewModel.uiState.value
        }

    val list: MarketUiState.Loaded get() = state as MarketUiState.Loaded

    /** From the first to the last one. */
    val codes: List<String> get() = list.rows.map { it.code.value }
}

/** Runs the [block] while the market is on the screen. */
internal fun marketTest(viewModel: MarketViewModel, block: suspend ShownMarket.() -> Unit) =
    runTest {
        backgroundScope.launch { viewModel.uiState.collect {} }
        ShownMarket(viewModel, this).block()
    }

/** Many stocks from STOKA to STOKZ, which is also their order by change with the highest first. */
fun marketFromAToZ(): FakeMarketRepository {
    val codes = ('A'..'Z').map { "STOK$it" }
    return marketOf(*codes.toTypedArray()).apply {
        codes.forEachIndexed { index, code -> setPrice(code, 1_200 - 5 * index) }
    }
}

fun ComposeContentTestRule.showMarket(
    repository: MarketRepository,
    contentPadding: PaddingValues = PaddingValues(),
    onStockClick: (StockCode) -> Unit = {},
) {
    val viewModel = MarketViewModel(SavedStateHandle(), repository)
    setContent {
        LotwiseTheme {
            Surface {
                MarketScreen(
                    onStockClick = onStockClick,
                    contentPadding = contentPadding,
                    viewModel = viewModel,
                )
            }
        }
    }
}

fun SemanticsNodeInteractionsProvider.searchField(): SemanticsNodeInteraction =
    onNode(hasText("Search") and hasSetTextAction())

/** What the eye sees in the search field. */
fun SemanticsNodeInteractionsProvider.assertSearchText(text: String) = assertEquals(
    text,
    searchField().fetchSemanticsNode().config[SemanticsProperties.EditableText].text,
)

/** The codes of the rows that are there, from the top to the bottom, each with its place. */
fun SemanticsNodeInteractionsProvider.rows(): Map<String, Float> =
    onAllNodes(hasClickAction() and hasContentDescription(" rupiah, ", substring = true))
        .fetchSemanticsNodes()
        .sortedBy { it.positionInRoot.y }
        .associate { it.config[SemanticsProperties.Text].first().text to it.positionInRoot.y }

fun SemanticsNodeInteractionsProvider.assertRows(vararg codes: String) =
    assertEquals(codes.toList(), rows().keys.toList())

/** The star beside the stock with this [code]. */
fun SemanticsNodeInteractionsProvider.star(code: String): SemanticsNodeInteraction =
    onNodeWithContentDescription("$code in the watchlist")

/** How a text is laid out, with its lines. */
fun SemanticsNodeInteraction.textLayout(): TextLayoutResult {
    val layouts = mutableListOf<TextLayoutResult>()
    performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
    return layouts.single()
}

/** The text is complete, it fits into its element, and all of that is on the screen. */
fun SemanticsNodeInteraction.assertIsWhole(): SemanticsNodeInteraction {
    val layout = textLayout()
    val text = layout.layoutInput.text
    val lastLine = layout.lineCount - 1
    assertEquals("End of \"$text\"", text.length, layout.getLineEnd(lastLine, visibleEnd = true))
    // Not hasVisualOverflow: for a short text with free space beside it, that is true as well.
    val width = (0..lastLine).maxOf { layout.getLineRight(it) - layout.getLineLeft(it) }
    val height = layout.getLineBottom(lastLine)
    // One pixel more, because the size of an element is rounded to whole pixels.
    assertTrue("\"$text\" is too wide", width <= layout.size.width + 1)
    assertTrue("\"$text\" is too high", height <= layout.size.height + 1)
    val node = fetchSemanticsNode()
    assertEquals("On screen: \"$text\"", node.size, node.boundsInRoot.roundToIntRect().size)
    return this
}
