package dev.lotwise.feature.trade

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.lotwise.core.data.Latest
import dev.lotwise.core.data.MarketRepository
import dev.lotwise.core.data.OrderAnswer
import dev.lotwise.core.data.OrderRepository
import dev.lotwise.core.data.OrderTerms
import dev.lotwise.core.data.OrdersAndAccount
import dev.lotwise.core.data.StockQuote
import dev.lotwise.core.model.Account
import dev.lotwise.core.model.ClientOrderId
import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.Order
import dev.lotwise.core.model.OrderDraft
import dev.lotwise.core.model.OrderState
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.StockCode
import kotlinx.collections.immutable.ImmutableMap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * The ticket that changes the price or the lots of the open order with this id, which is not a
 * [ClientOrderId], because Hilt cannot pass on a value class.
 */
@HiltViewModel(assistedFactory = AmendViewModel.Factory::class)
class AmendViewModel @AssistedInject constructor(
    @Assisted id: String,
    private val savedState: SavedStateHandle,
    private val market: MarketRepository,
    private val orders: OrderRepository,
) : TicketEditor() {
    private val id = ClientOrderId(id)

    private val ticket = MutableStateFlow(
        Change(
            price = savedState[PRICE],
            lots = savedState[LOTS],
            sent = savedState.get<Int>(SENT_PRICE)?.let { price ->
                savedState.get<Int>(SENT_LOTS)?.let { lots -> Sent(price, lots) }
            },
        ),
    )

    private val known: StateFlow<KnownOrder> = combine(
        market.quotes,
        // Without a quote, a lost connection is shown before the order is there.
        orders.ordersAndAccount.map(::findOwn).onEach { finishIfArrived(it.order) }
            .onStart<OrderAndAccount?> { emit(null) },
        ::KnownOrder,
    ).stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(),
        KnownOrder(Latest(null, null), null),
    )

    override val uiState: StateFlow<TicketUiState> =
        combine(known.onEach(::forgetFoundProblems), ticket, ::toUiState).stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            TicketUiState(TicketContent.Loading, isFinished = false),
        )

    /** From the tap on, this does not change any more. */
    private val knownNow get() = ticket.value.knownAtTap ?: known.value

    override val priceDigits get() = ticket.value.priceOf(knownNow.own?.order)

    override val lotsDigits get() = ticket.value.lotsOf(knownNow.own?.order)

    override val numbersNow get() = numbers(knownNow, ticket.value)

    override fun setPrice(digits: String) = edit { it.copy(price = digits) }

    override fun setLots(digits: String) = edit { it.copy(lots = digits) }

    override fun place() {
        val now = ticket.value
        val draft = numbersNow?.draft ?: return
        val before = now.progress as? Progress.Editing ?: return
        val sent = Sent(draft.price, draft.lots.value)
        // It is saved before it is sent, because the app can be killed before the answer comes.
        update(now.copy(sent = sent, progress = Progress.Sending, knownAtTap = known.value))
        viewModelScope.launch {
            // Only a stub: this is what the user wants, and not what the ticket has shown.
            val shown = OrderTerms(Price(draft.price), draft.lots)
            when (val answer = orders.amend(id, shown, draft.price, draft.lots)) {
                OrderAnswer.Accepted -> finish()

                is OrderAnswer.Problems -> resume(Progress.Editing(answer.problems))

                is OrderAnswer.Refused -> resume(TicketMessage.ChangeRefused(answer.reason))

                OrderAnswer.FilledMeanwhile -> resume(TicketMessage.FilledMeanwhile)

                is OrderAnswer.ChangedMeanwhile -> TODO()

                // This try was not sent, but the one before it may still have changed the order.
                OrderAnswer.NoConnection -> resume(
                    before.message.takeIf { it == TicketMessage.MayHaveChanged }
                        ?: TicketMessage.ChangeNotSent,
                )

                OrderAnswer.NotOpen -> resume(TicketMessage.NotOpen)

                OrderAnswer.Unknown -> resume(TicketMessage.MayHaveChanged)
            }
        }
    }

    /** After another number, the user is no longer waiting for those that were sent. */
    private fun edit(change: (Change) -> Change) {
        val now = ticket.value
        if (now.progress !is Progress.Editing) return
        update(change(now).copy(sent = null, progress = Progress.Editing()))
    }

    private fun resume(message: TicketMessage) = resume(Progress.Editing(message = message))

    private fun resume(progress: Progress.Editing) {
        // The numbers can be there before this answer: it can be a lost one, or an earlier try with a
        // lost answer has arrived.
        if (known.value.own?.order?.isDone(ticket.value.sent) == true) return finish()
        update(ticket.value.copy(progress = progress, knownAtTap = null))
        forgetFoundProblems(known.value)
    }

    /** Finishes when a try without an answer has changed the [order]. */
    private fun finishIfArrived(order: Order) {
        // While a change is on its way, its answer says more.
        val now = ticket.value
        if (now.progress is Progress.Editing && order.isDone(now.sent)) finish()
    }

    /** The ticket goes on showing what it did before, so that it does not change while it closes. */
    private fun finish() =
        update(ticket.value.copy(progress = Progress.Finished, knownAtTap = knownNow))

    private fun forgetFoundProblems(known: KnownOrder) {
        val now = ticket.value
        update(now.copy(progress = now.progress.withoutFound(numbers(known, now))))
    }

    private fun update(ticket: Change) {
        savedState[PRICE] = ticket.price
        savedState[LOTS] = ticket.lots
        savedState[SENT_PRICE] = ticket.sent?.price
        savedState[SENT_LOTS] = ticket.sent?.lots
        this.ticket.value = ticket
    }

    private fun findOwn(now: OrdersAndAccount): OrderAndAccount {
        val own = now.orders.find { it.order.clientOrderId == id }
        return OrderAndAccount(requireNotNull(own) { "There is no order $id" }.order, now.account)
    }

    private fun toUiState(latest: KnownOrder, ticket: Change): TicketUiState {
        val isLinkUp = latest.market.downSince == null
        val shown = ticket.knownAtTap ?: latest
        val order = shown.own?.order
        val numbers = numbers(shown, ticket)
        return TicketUiState(
            content = when {
                order != null && order.state.isFinal ->
                    TicketContent.Ended(nameOf(order.code), order)

                numbers != null -> numbers.toForm(
                    name = nameOf(numbers.draft.code),
                    price = ticket.priceOf(order),
                    lots = ticket.lotsOf(order),
                    progress = ticket.progress,
                    isLinkUp = isLinkUp,
                )

                latest.market.value == null && !isLinkUp -> TicketContent.NoConnection

                else -> TicketContent.Loading
            },
            isFinished = ticket.progress == Progress.Finished,
        )
    }

    private fun nameOf(code: StockCode) = market.stocks.first { it.code == code }.name

    /** Null until everything is known that the ticket needs, and when the order has ended. */
    private fun numbers(known: KnownOrder, ticket: Change): TicketNumbers? {
        val (order, account) = known.own ?: return null
        val quote = known.market.value?.get(order.code)
        if (quote == null || !order.state.isAtExchange) return null
        val price = ticket.priceOf(order)
        val draft = OrderDraft.Amend(order, price.toNumber(), Lots(ticket.lotsOf(order).toNumber()))
        val answered = ticket.progress.answered
        return TicketNumbers(draft, hasPrice = price.isNotEmpty(), quote, account, answered)
    }

    @AssistedFactory
    interface Factory {
        fun create(id: String): AmendViewModel
    }

    private companion object {
        const val PRICE = "price"
        const val LOTS = "lots"
        const val SENT_PRICE = "sentPrice"
        const val SENT_LOTS = "sentLots"
    }
}

/**
 * What the user has changed, and what became of it. The [price] and the [lots] are the digits in the
 * fields. They are null as long as the user has not changed them, and then they follow the order.
 *
 * What was [sent] last is there until the user wants something else. No answer ends that, because
 * it can be about a later try than the one that has arrived. From the tap on, the ticket goes on
 * showing what was [knownAtTap].
 */
private data class Change(
    val price: String?,
    val lots: String?,
    val sent: Sent?,
    val progress: Progress = Progress.Editing(),
    val knownAtTap: KnownOrder? = null,
) {
    fun priceOf(order: Order?) = price ?: order?.run { "${limitPrice.value}" }.orEmpty()

    fun lotsOf(order: Order?) = lots ?: order?.run { "${lots.value}" }.orEmpty()
}

private data class Sent(val price: Int, val lots: Int)

/**
 * Whether the order got what was [sent]. When it was cancelled or has expired after that, the user
 * has to know that it is no longer open.
 */
private fun Order.isDone(sent: Sent?) =
    sent != null && limitPrice.value == sent.price && lots.value == sent.lots &&
        (state.isAtExchange || state == OrderState.Filled)

/** What the ticket knows of the market and of its own order, which can come later. */
private class KnownOrder(
    val market: Latest<ImmutableMap<StockCode, StockQuote>>,
    val own: OrderAndAccount?,
)

/** The [account] has the hold of this [order], because both are from the same moment. */
private data class OrderAndAccount(val order: Order, val account: Account)
