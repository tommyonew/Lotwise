package dev.lotwise.core.data

import dev.lotwise.core.model.ClientOrderId
import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.OrderState
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.Side
import dev.lotwise.core.model.StockCode
import kotlin.time.Instant

internal data class OrderRow(
    val clientOrderId: ClientOrderId,
    val code: StockCode,
    val side: Side,
    val limitPrice: Price,
    val lots: Lots,
    val state: OrderState,
    val reason: RejectReason?,
    val createdAt: Instant,
    val sessionId: Long,
)

internal data class FillRow(
    val clientOrderId: ClientOrderId,
    val fillNo: Int,
    val price: Price,
    val lots: Lots,
    val at: Instant,
)

internal data class WatchlistRow(val code: StockCode, val addedAt: Instant)

internal data class LastPriceRow(val code: StockCode, val price: Price, val sessionId: Long)
