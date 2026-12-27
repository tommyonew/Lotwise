package dev.lotwise.core.exchange

import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.Price
import java.util.Collections

/** All lots that wait at one [price] on one side of an [OrderBook]. There is at least 1. */
data class BookLevel(val price: Price, val lots: Lots) {
    init {
        require(lots > Lots(0)) { "The level at $price has no lots" }
    }
}

/** [lots] of a stock, at least 1, that changed hands at [price]. */
data class Trade(val price: Price, val lots: Lots) {
    init {
        require(lots > Lots(0)) { "A trade at $price has no lots" }
    }
}

/**
 * The orders that wait for a trade (SPEC.md §5.2): [bids] to buy and [offers] to sell, each from the
 * best price on.
 *
 * The constructor throws when two neighbouring levels of a side are not exactly one price step
 * apart, or when the best bid is not below the best offer. The distance between these two can be
 * more than one step, and a side can have any number of levels, also none.
 *
 * A book does not know the daily limits, so whoever creates one keeps its levels inside.
 */
class OrderBook(bids: List<BookLevel>, offers: List<BookLevel>) {
    // Copies, because the caller may still change its own lists.
    val bids: List<BookLevel> = Collections.unmodifiableList(bids.toList())

    val offers: List<BookLevel> = Collections.unmodifiableList(offers.toList())

    /** The highest price that somebody pays, or null when nobody wants to buy. */
    val bestBid: BookLevel? get() = bids.firstOrNull()

    /** The lowest price that somebody asks for, or null when nobody wants to sell. */
    val bestOffer: BookLevel? get() = offers.firstOrNull()

    init {
        // The comparison is not enough without the step, and the step not without the comparison:
        // the price below 50 is 50 again.
        val areBidsInOrder = this.bids.zipWithNext().all { (level, next) ->
            next.price < level.price && next.price == level.price.stepDown()
        }
        require(areBidsInOrder) { "The bids do not go down step by step: $bids" }

        val areOffersInOrder = this.offers.zipWithNext().all { (level, next) ->
            next.price > level.price && next.price == level.price.stepUp()
        }
        require(areOffersInOrder) { "The offers do not go up step by step: $offers" }

        val bid = bestBid
        val offer = bestOffer
        require(bid == null || offer == null || bid.price < offer.price) {
            "The best bid $bid is not below the best offer $offer"
        }
    }

    /**
     * This book without the lots of [trade]. A level without lots is gone, and the next one is then
     * the best.
     *
     * Throws when the trade is not at the best bid or the best offer, or has more lots than there.
     */
    internal fun after(trade: Trade): OrderBook = when (trade.price) {
        bestBid?.price -> OrderBook(bids.without(trade.lots), offers)
        bestOffer?.price -> OrderBook(bids, offers.without(trade.lots))
        else -> throw IllegalArgumentException("$trade is not at the best bid or offer of $this")
    }

    private fun List<BookLevel>.without(lots: Lots): List<BookLevel> {
        val best = first()
        val others = drop(1)
        return if (lots ==
            best.lots
        ) {
            others
        } else {
            listOf(best.copy(lots = best.lots - lots)) + others
        }
    }

    // Not a data class: its copy() and its constructor would share the lists with the caller.
    override fun equals(other: Any?): Boolean =
        other is OrderBook && bids == other.bids && offers == other.offers

    override fun hashCode(): Int = 31 * bids.hashCode() + offers.hashCode()

    override fun toString(): String = "OrderBook(bids=$bids, offers=$offers)"
}
