package dev.lotwise.feature.portfolio

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.roundToIntRect
import dev.lotwise.core.data.FakeMarketRepository
import dev.lotwise.core.data.FakeOrderRepository
import dev.lotwise.core.data.PlacedOrder
import dev.lotwise.core.data.stockInfo
import dev.lotwise.core.data.stockQuote
import dev.lotwise.core.model.ClientOrderId
import dev.lotwise.core.model.Fill
import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.Order
import dev.lotwise.core.model.OrderEvent
import dev.lotwise.core.model.OrderState
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.Rupiah
import dev.lotwise.core.model.Side
import dev.lotwise.core.model.StockCode
import dev.lotwise.core.ui.LotwiseTheme
import kotlin.time.Duration
import kotlin.time.Instant
import kotlinx.collections.immutable.persistentListOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

val BANKA = StockCode("BANKA")
val CACAO = StockCode("CACAO")
val DAGAT = StockCode("DAGAT")

/** The stocks BANKA, CACAO and DAGAT, still without a price. */
fun market() = FakeMarketRepository(
    persistentListOf(
        stockInfo("BANKA", "Banka Company"),
        stockInfo("CACAO", "Cacao Traders"),
        stockInfo("DAGAT", "Dagat Shipping"),
    ),
)

fun FakeMarketRepository.setPrice(code: StockCode, price: Int) = setQuote(code, stockQuote(price))

/** The last prices for [setTradedAccount]: a profit, a loss, and exactly what DAGAT has cost. */
fun FakeMarketRepository.setPrices() {
    setPrice(BANKA, 1_050)
    setPrice(CACAO, 60)
    setPrice(DAGAT, 1_335)
}

/** An order with its [fills], each as a price and its lots. The lots that remain are open. */
class TestOrder(code: StockCode, side: Side, price: Int, lots: Int, vararg fills: Pair<Int, Int>) {
    private val id = ClientOrderId("$side $lots $code at $price")

    val fills = fills.map { (price, lots) -> Fill(id, Price(price), Lots(lots)) }

    val placed = PlacedOrder(
        order = this.fills.fold(
            Order(
                clientOrderId = id,
                code = code,
                side = side,
                limitPrice = Price(price),
                lots = Lots(lots),
                filledLots = Lots(0),
                filledValue = Rupiah(0),
                state = OrderState.Open,
            ),
        ) { order, fill -> order.after(OrderEvent.Fill(fill.price, fill.lots)) },
        createdAt = Instant.fromEpochSeconds(0),
        rejectReason = null,
    )
}

/** Sets the [orders], from the oldest to the newest. Their fills happened in the same order. */
fun FakeOrderRepository.set(vararg orders: TestOrder) =
    setOrders(orders.map { it.placed }.asReversed(), orders.flatMap { it.fills })

/**
 * An account that has bought and sold in parts, and holds cash and lots for open orders. By hand,
 * from SPEC.md §4.3 and §4.4:
 *
 * 1. DAGAT, 5 lots: value 2 × 133,000 + 3 × 133,500 = 666,500, fee 1,000. Basis 667,500.
 * 2. BANKA, 10 lots: value 4 × 99,500 + 6 × 100,000 = 998,000, fee 1,497. Basis 999,497.
 * 3. BANKA, 3 of 5 lots sold. The first brings 110,000 − 275 = 109,725 and removes 99,950 of the
 *    basis, so the profit is 9,775. With the other two, the value is 331,000 and the fee 828. They
 *    bring 330,172 − 109,725 = 220,447 and remove 2/9 of 899,547 = 199,899: profit 20,548. That
 *    leaves 7 lots with a basis of 699,648. 2 of them are held.
 * 4. CACAO, 20 lots: value 128,000, fee 192. Basis 128,192.
 * 5. BANKA, 10 lots, still open. It holds 900,000 + 1,350 = 901,350.
 *
 * Cash: 100,000,000 − 667,500 − 999,497 + 330,172 − 128,192 = 98,534,983, and 97,633,633 of it is
 * available. Realised profit: 9,775 + 20,548 = 30,323.
 */
fun FakeOrderRepository.setTradedAccount() = set(
    TestOrder(DAGAT, Side.Buy, price = 1_335, lots = 5, 1_330 to 2, 1_335 to 3),
    TestOrder(BANKA, Side.Buy, price = 1_000, lots = 10, 995 to 4, 1_000 to 6),
    TestOrder(BANKA, Side.Sell, price = 1_100, lots = 5, 1_100 to 1, 1_105 to 2),
    TestOrder(CACAO, Side.Buy, price = 64, lots = 20, 64 to 20),
    TestOrder(BANKA, Side.Buy, price = 900, lots = 10),
)

fun ComposeContentTestRule.showPortfolio(
    orders: FakeOrderRepository,
    market: FakeMarketRepository,
    contentPadding: PaddingValues = PaddingValues(),
    onStockClick: (StockCode) -> Unit = {},
    onDropLink: (Duration) -> Unit = {},
    onLoseNextReply: () -> Unit = {},
    readTheme: @Composable () -> Unit = {},
) {
    val viewModel = PortfolioViewModel(orders, market)
    setContent {
        LotwiseTheme {
            readTheme()
            Surface {
                PortfolioScreen(
                    onStockClick = onStockClick,
                    onDropLink = onDropLink,
                    onLoseNextReply = onLoseNextReply,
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

/**
 * The text is complete and without a broken word, it fits into its element, and all of that is on
 * the screen.
 */
fun SemanticsNodeInteraction.assertIsWhole(): SemanticsNodeInteraction {
    val layout = textLayout()
    val text = layout.layoutInput.text
    val lastLine = layout.lineCount - 1
    assertEquals("End of \"$text\"", text.length, layout.getLineEnd(lastLine, visibleEnd = true))
    repeat(lastLine) {
        assertEquals("Line $it of \"$text\" ends", ' ', text[layout.getLineEnd(it) - 1])
    }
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
