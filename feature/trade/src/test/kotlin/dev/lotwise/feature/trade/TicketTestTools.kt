package dev.lotwise.feature.trade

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

/** An order for BANKA with its [fills], each as a price and its lots. */
class TestOrder(
    side: Side,
    price: Int,
    lots: Int,
    private val fills: List<Pair<Int, Int>> = emptyList(),
    state: OrderState? = null,
    id: String = "$side $lots at $price",
    reason: RejectReason? = null,
) {
    private val orderId = ClientOrderId(id)

    val placed: PlacedOrder

    init {
        val filled = fills.sumOf { it.second }
        val order = Order(
            clientOrderId = orderId,
            code = BANKA,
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
