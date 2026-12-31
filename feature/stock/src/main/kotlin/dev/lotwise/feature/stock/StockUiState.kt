package dev.lotwise.feature.stock

import androidx.compose.runtime.Immutable
import dev.lotwise.core.model.DailyLimits
import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.StockCode
import dev.lotwise.core.ui.PriceChange
import kotlin.time.Instant
import kotlinx.collections.immutable.ImmutableList

// The screen has its own types, because Compose does not know that those of :core:data never change.
// It would recompose the book for every new price.

/** What the stock screen shows. */
internal sealed interface StockUiState {
    data object Loading : StockUiState

    /** The link is down, and there has not been a price yet. */
    data object NoConnection : StockUiState

    /**
     * The [candles] are from the oldest to the newest, and there are none while they are loading.
     * The [trades] are in the order in which the screen shows them. With [isStale], the link is down,
     * and the [header] and the [book] are the last ones from before.
     */
    data class Loaded(
        val header: StockHeader,
        val candles: ImmutableList<Candle>,
        val book: OrderBook,
        val trades: ImmutableList<Trade>,
        val isStale: Boolean = false,
    ) : StockUiState
}

/** The last price and the previous close are in [change]. */
internal data class StockHeader(
    val code: StockCode,
    val name: String,
    val change: PriceChange,
    val open: Price,
    val high: Price,
    val low: Price,
) {
    val limits = DailyLimits(change.reference)
}

/** What the trades of 10 seconds have done with the price, from [start] on. */
@Immutable // Compose does not know that an Instant never changes.
internal data class Candle(
    val start: Instant,
    val open: Price,
    val high: Price,
    val low: Price,
    val close: Price,
    val lots: Lots,
)

/** The levels that the screen shows, each side from the best price on. Both sides can be empty. */
internal data class OrderBook(
    val bids: ImmutableList<BookLevel>,
    val offers: ImmutableList<BookLevel>,
) {
    /** The most lots of a level on either side. */
    val largest: Lots = (bids + offers).maxOfOrNull { it.lots } ?: Lots(0)
}

internal data class BookLevel(val price: Price, val lots: Lots)

/** A trade of the market. Two of them can have the same time, but never the same [number]. */
@Immutable // Compose does not know that an Instant never changes.
internal data class Trade(val number: Long, val price: Price, val lots: Lots, val at: Instant)
