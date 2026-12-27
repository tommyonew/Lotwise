package dev.lotwise.core.exchange

import dev.lotwise.core.model.ClientOrderId
import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.StockCode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/**
 * The exchange as the app sees it: a remote server behind a link that can break (SPEC.md §5.1).
 *
 * Every function throws [LinkDown] while the [link] is down, and also when it breaks before the
 * answer is there. Then nobody knows whether the exchange has received the request. After the next
 * [connect], [orderState] tells.
 */
interface ExchangeClient {
    val link: StateFlow<LinkState>

    /**
     * Brings the link up. It never comes up by itself. On a connected link this changes nothing.
     */
    suspend fun connect()

    /**
     * A [MarketEvent.Snapshot] of the stocks with these [codes], and then everything that changes
     * from there on, until the flow ends with [LinkDown]. The changes of the user's orders and the
     * session starts are always there, also without any code.
     *
     * Throws [IllegalArgumentException] for a code that the exchange does not have.
     */
    fun events(codes: Set<StockCode>): Flow<MarketEvent>

    /**
     * The candles of the session before and of the running one, up to the unfinished candle.
     *
     * Throws [IllegalArgumentException] for a code that the exchange does not have.
     */
    suspend fun candles(code: StockCode): List<Candle>

    /** Sends a new order. For an id that the exchange knows, it only repeats its first answer. */
    suspend fun submit(order: OrderRequest): SubmitResult

    /** Gives an open order this [price] and these total [lots]. */
    suspend fun amend(id: ClientOrderId, price: Price, lots: Lots): SubmitResult

    suspend fun cancel(id: ClientOrderId): SubmitResult

    /** The order as it is now, or null when the exchange never received it. */
    suspend fun orderState(id: ClientOrderId): RemoteOrder?
}

enum class LinkState { Connected, Down }

/** The link to the exchange is down, or it broke before the answer was there. */
class LinkDown : Exception("The link to the exchange is down")
