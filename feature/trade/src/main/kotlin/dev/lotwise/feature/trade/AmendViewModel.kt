package dev.lotwise.feature.trade

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.lotwise.core.data.Latest
import dev.lotwise.core.data.MarketRepository
import dev.lotwise.core.data.OrderAnswer
import dev.lotwise.core.data.OrderRepository
import dev.lotwise.core.data.OrdersAndAccount
import dev.lotwise.core.data.StockQuote
import dev.lotwise.core.model.Account
import dev.lotwise.core.model.ClientOrderId
import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.Order
import dev.lotwise.core.model.OrderDraft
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
 *
 * Everything here runs on the main thread, so a tap sees what the one before it has done.
 */
@HiltViewModel(assistedFactory = AmendViewModel.Factory::class)
class AmendViewModel @AssistedInject constructor(
    @Assisted id: String,
    private val savedState: SavedStateHandle,
    private val market: MarketRepository,
    private val orders: OrderRepository,
) : ViewModel() {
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

    internal val uiState: StateFlow<TicketUiState> =
        combine(known.onEach(::forgetFoundProblems), ticket, ::toUiState).stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            TicketUiState(TicketContent.Loading, isFinished = false),
        )

    private var isReported = false

    /** The digits of the price in the ticket now, which can be newer than the last state. */
    internal val priceDigits: String get() = ticket.value.run { priceOf(knownNow.own?.order) }

    internal val lotsDigits: String get() = ticket.value.run { lotsOf(knownNow.own?.order) }

    // All that changes a number returns what the ticket has then, and the field shows that at once.
    // If it waited for the next state, it could show another number than the one that a tap sends.

    internal fun typePrice(text: String) = editPrice(digitsOf(text))

    internal fun typeLots(text: String) = editLots(digitsOf(text))

    internal fun stepPrice(step: Step) = editPrice(numbersNow?.priceAfter(step)?.run { "$value" })

    internal fun stepLots(step: Step) = editLots(numbersNow?.lotsAfter(step)?.run { "$value" })

    /** Sets the lots to this [percent] of the most that are possible. */
    internal fun usePercent(percent: Int) = editLots(numbersNow?.lotsFor(percent)?.run { "$value" })

    /** Sends the numbers in the ticket, unless some are on their way or the order has ended. */
    internal fun place() {
        val now = ticket.value
        val draft = numbersNow?.draft ?: return
        if (now.progress !is Progress.Editing) return
        val sent = Sent(draft.price, draft.lots.value)
        // It is saved before it is sent, because the app can be killed before the answer comes.
        update(now.copy(sent = sent, progress = Progress.Sending, knownAtTap = known.value))
        viewModelScope.launch {
            when (val answer = orders.amend(id, draft.price, draft.lots)) {
                OrderAnswer.Accepted -> finish()

                is OrderAnswer.Problems -> resume(Progress.Editing(answer.problems), sent = null)

                is OrderAnswer.Refused ->
                    resume(TicketMessage.ChangeRefused(answer.reason), sent = null)

                OrderAnswer.FilledMeanwhile -> resume(TicketMessage.FilledMeanwhile, sent = null)

                // This try was not sent, but an earlier one without an answer can still arrive.
                OrderAnswer.NoConnection -> resume(TicketMessage.ChangeNotSent, sent)

                OrderAnswer.NotOpen -> resume(TicketMessage.NotOpen, sent)

                OrderAnswer.Unknown -> resume(TicketMessage.MayHaveChanged, sent)
            }
        }
    }

    /** Calls [onDone] the first time only, as in the ticket for a new order. */
    internal fun reportOnce(onDone: () -> Unit) {
        if (isReported) return
        isReported = true
        onDone()
    }

    private val knownNow get() = ticket.value.knownAtTap ?: known.value

    private val numbersNow get() = numbers(knownNow, ticket.value)

    private fun editPrice(digits: String?): String {
        if (digits != null && digits != priceDigits) edit { it.copy(price = digits) }
        return priceDigits
    }

    private fun editLots(digits: String?): String {
        if (digits != null && digits != lotsDigits) edit { it.copy(lots = digits) }
        return lotsDigits
    }

    /**
     * What the user does is lost while a change is on its way. Another number ends all messages, and
     * the user is then no longer waiting for the numbers that were sent.
     */
    private fun edit(change: (Change) -> Change) {
        val now = ticket.value
        if (now.progress !is Progress.Editing) return
        update(change(now).copy(sent = null, progress = Progress.Editing()))
    }

    private fun resume(message: TicketMessage, sent: Sent?) =
        resume(Progress.Editing(message = message), sent)

    private fun resume(progress: Progress.Editing, sent: Sent?) {
        // The new numbers can be there before the answer that says that it got lost.
        if (known.value.own?.order?.has(sent) == true) return finish()
        update(ticket.value.copy(sent = sent, progress = progress, knownAtTap = null))
        forgetFoundProblems(known.value)
    }

    /** The order has the numbers that were sent, so that try has arrived without an answer. */
    private fun finishIfArrived(order: Order) {
        // While a change is on its way, its answer says more.
        val now = ticket.value
        if (now.progress is Progress.Editing && order.has(now.sent)) finish()
    }

    /** The ticket goes on showing what it did before, so that it does not change while it closes. */
    private fun finish() =
        update(ticket.value.copy(progress = Progress.Finished, knownAtTap = knownNow))

    /** As in the ticket for a new order, an answered problem that is found here is not needed. */
    private fun forgetFoundProblems(known: KnownOrder) {
        val progress = ticket.value.progress as? Progress.Editing ?: return
        val left = numbers(known, ticket.value)?.onlyAnswered ?: return
        if (left != progress.problems) {
            update(ticket.value.copy(progress = progress.copy(problems = left)))
        }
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
        val answered = (ticket.progress as? Progress.Editing)?.problems.orEmpty()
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
 * What was [sent] last is there until it cannot arrive any more, or the user wants something else.
 * From the tap on, the ticket goes on showing what was [knownAtTap].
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

private fun Order.has(sent: Sent?) =
    sent != null && limitPrice.value == sent.price && lots.value == sent.lots

/** What the ticket knows of the market and of its own order, which can come later. */
private class KnownOrder(
    val market: Latest<ImmutableMap<StockCode, StockQuote>>,
    val own: OrderAndAccount?,
)

/** The [account] has the hold of this [order], because both are from the same moment. */
private data class OrderAndAccount(val order: Order, val account: Account)
