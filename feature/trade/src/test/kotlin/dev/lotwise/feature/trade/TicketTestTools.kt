package dev.lotwise.feature.trade

import androidx.compose.material3.Surface
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties.EditableText
import androidx.compose.ui.test.SemanticsMatcher.Companion.keyIsDefined
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.roundToIntRect
import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import dev.lotwise.core.data.FakeMarketRepository
import dev.lotwise.core.data.FakeOrderRepository
import dev.lotwise.core.data.PlacedOrder
import dev.lotwise.core.data.RejectReason
import dev.lotwise.core.data.stockInfo
import dev.lotwise.core.data.stockQuote
import dev.lotwise.core.model.ClientOrderId
import dev.lotwise.core.model.Fill
import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.Order
import dev.lotwise.core.model.OrderState
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.Rupiah
import dev.lotwise.core.model.Side
import dev.lotwise.core.model.StockCode
import dev.lotwise.core.model.times
import dev.lotwise.core.ui.LotwiseTheme
import kotlin.time.Instant
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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

val BANKA = StockCode("BANKA")
val CACAO = StockCode("CACAO")

/** The stocks BANKA and CACAO, still without a price. */
fun market() = FakeMarketRepository(
    persistentListOf(stockInfo("BANKA", "Banka Company"), stockInfo("CACAO", "Cacao Traders")),
)

/** Sets the last price of BANKA. With the [reference] 1,000, the daily limits are 850 and 1,250. */
fun FakeMarketRepository.setPrice(price: Int, reference: Int = 1_000) =
    setQuote(BANKA, stockQuote(price, reference))

/** An order with its [fills], each as a price and its lots. */
class TestOrder(
    side: Side,
    price: Int,
    lots: Int,
    private val fills: List<Pair<Int, Int>> = emptyList(),
    state: OrderState? = null,
    id: String = "$side $lots at $price",
    reason: RejectReason? = null,
    code: StockCode = BANKA,
) {
    private val orderId = ClientOrderId(id)

    val placed: PlacedOrder

    init {
        val filled = fills.sumOf { it.second }
        val order = Order(
            clientOrderId = orderId,
            code = code,
            side = side,
            limitPrice = Price(price),
            lots = Lots(lots),
            filledLots = Lots(filled),
            filledValue = fills.fold(Rupiah(0)) { sum, fill ->
                sum + Price(fill.first) * Lots(fill.second)
            },
            state = state ?: when (filled) {
                0 -> OrderState.Open
                lots -> OrderState.Filled
                else -> OrderState.Partial
            },
        )
        placed = PlacedOrder(order, Instant.fromEpochSeconds(0), reason)
    }

    fun toFills() = fills.map { (price, lots) -> Fill(orderId, Price(price), Lots(lots)) }
}

/** Sets the [orders], from the oldest to the newest. Their fills happened in the same order. */
fun FakeOrderRepository.set(vararg orders: TestOrder) =
    setOrders(orders.map { it.placed }.asReversed(), orders.flatMap { it.toFills() })

/** What a new process gets: another handle, with the values that the old one had saved. */
fun SavedStateHandle.restored() = SavedStateHandle(keys().associateWith { get<Any?>(it) })

@OptIn(ExperimentalCoroutinesApi::class)
class MainDispatcherRule : TestWatcher() {
    override fun starting(description: Description) = Dispatchers.setMain(StandardTestDispatcher())

    override fun finished(description: Description) = Dispatchers.resetMain()
}

/** A ticket on the screen. What it shows is always read after everything before has been done. */
@OptIn(ExperimentalCoroutinesApi::class)
internal class ShownTicket(val viewModel: TicketViewModel, private val test: TestScope) {
    val state: TicketUiState
        get() {
            test.runCurrent()
            return viewModel.uiState.value
        }

    val form: TicketContent.Form get() = state.content as TicketContent.Form

    /** One tap on the button, and all that follows from it. */
    fun place() {
        viewModel.place()
        test.runCurrent()
    }
}

/** Runs the [block] while the ticket is on the screen, after it has shown what is known so far. */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun ticketTest(viewModel: TicketViewModel, block: suspend ShownTicket.() -> Unit) =
    runTest {
        viewModel.uiState.test {
            runCurrent()
            ShownTicket(viewModel, this@runTest).block()
            cancelAndIgnoreRemainingEvents()
        }
    }

/** Shows a ticket for BANKA that is not opened by Hilt. */
fun ComposeContentTestRule.showTicket(viewModel: TicketViewModel, onPlaced: () -> Unit = {}) =
    setContent {
        LotwiseTheme {
            Surface { OrderTicket(BANKA, Side.Buy, null, onPlaced, viewModel = viewModel) }
        }
    }

/** The field with this [label], also while nobody can type into it. */
fun SemanticsNodeInteractionsProvider.field(label: String): SemanticsNodeInteraction =
    onNode(hasText(label) and keyIsDefined(EditableText))

/** What the eye sees in a field. For TalkBack, its number has no dots. */
fun SemanticsNodeInteraction.assertShows(number: String): SemanticsNodeInteraction {
    assertEquals(number, textLayout().layoutInput.text.text)
    return this
}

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
