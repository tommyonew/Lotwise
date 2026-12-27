package dev.lotwise.feature.market

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.Surface
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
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
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/** A market with these stocks, and without a quote. */
fun marketOf(vararg codes: String) =
    FakeMarketRepository(codes.map { stockInfo(it) }.toImmutableList())

fun FakeMarketRepository.setPrice(code: String, price: Int, reference: Int = 1_000) =
    setQuote(StockCode(code), stockQuote(price, reference))

/** Live, but empty. A fake without a quote is still loading instead. */
fun marketWithoutStocks(): MarketRepository =
    object : MarketRepository by FakeMarketRepository(persistentListOf()) {
        override val quotes: Flow<Latest<ImmutableMap<StockCode, StockQuote>>> =
            flowOf(Latest(persistentMapOf(), downSince = null))
    }

fun ComposeContentTestRule.showMarket(
    repository: MarketRepository,
    contentPadding: PaddingValues = PaddingValues(),
    onStockClick: (StockCode) -> Unit = {},
) {
    val viewModel = MarketViewModel(repository)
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

/** How a text is laid out, with its lines. */
fun SemanticsNodeInteraction.textLayout(): TextLayoutResult {
    val layouts = mutableListOf<TextLayoutResult>()
    performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
    return layouts.single()
}
