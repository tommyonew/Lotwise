package dev.lotwise.core.data

import androidx.room3.Entity
import androidx.room3.ForeignKey
import androidx.room3.PrimaryKey
import dev.lotwise.core.model.ClientOrderId
import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.OrderState
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.Side
import dev.lotwise.core.model.StockCode
import kotlin.time.Instant

// The tables of SPEC.md §6. No column holds an amount that can be computed: cash, positions, profit
// and what is filled of an order all come from the fills (D-08).

/** An order as it is now, without its fills. Only a rejected order has a [reason]. */
@Entity(tableName = "orders")
internal data class OrderRow(
    @PrimaryKey val clientOrderId: ClientOrderId,
    val code: StockCode,
    val side: Side,
    val limitPrice: Price,
    val lots: Lots,
    val state: OrderState,
    val reason: RejectReason?,
    val createdAt: Instant,
    val sessionId: Long,
) {
    init {
        require((reason != null) == (state == OrderState.Rejected)) {
            "An order that is $state cannot have the reason $reason"
        }
    }
}

/** A trade for an order. [fillNo] counts the fills of that order from 1 on. */
@Entity(
    tableName = "fills",
    primaryKeys = ["clientOrderId", "fillNo"],
    foreignKeys = [
        ForeignKey(
            entity = OrderRow::class,
            parentColumns = ["clientOrderId"],
            childColumns = ["clientOrderId"],
        ),
    ],
)
internal data class FillRow(
    val clientOrderId: ClientOrderId,
    val fillNo: Int,
    val price: Price,
    val lots: Lots,
    val at: Instant,
)

/** A stock that the user has marked with a star. */
@Entity(tableName = "watchlist")
internal data class WatchlistRow(@PrimaryKey val code: StockCode, val addedAt: Instant)

/** The last price of a stock in the session [sessionId], from which the next exchange starts. */
@Entity(tableName = "last_prices")
internal data class LastPriceRow(
    @PrimaryKey val code: StockCode,
    val price: Price,
    val sessionId: Long,
)
