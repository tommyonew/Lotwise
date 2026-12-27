package dev.lotwise.core.data

import androidx.test.core.app.ApplicationProvider
import dev.lotwise.core.model.ClientOrderId
import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.OrderState
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.Side
import dev.lotwise.core.model.StockCode
import kotlin.coroutines.CoroutineContext
import kotlin.time.Instant
import kotlinx.coroutines.Dispatchers

internal val CODE = StockCode("AAAAA")
internal val OTHER_CODE = StockCode("BBBBB")
internal val NOON = Instant.parse("2026-12-27T12:00:00Z")

/** The database of the app on real threads or in [queryContext], in memory or in the file [name]. */
internal fun openDatabase(
    name: String? = null,
    queryContext: CoroutineContext = Dispatchers.IO,
): LotwiseDatabase =
    lotwiseDatabase(ApplicationProvider.getApplicationContext(), name, queryContext)

internal fun orderRow(
    id: String,
    state: OrderState,
    lots: Int,
    side: Side = Side.Buy,
    limit: Int = 1_000,
    code: StockCode = CODE,
    reason: RejectReason? = null,
) = OrderRow(
    clientOrderId = ClientOrderId(id),
    code = code,
    side = side,
    limitPrice = Price(limit),
    lots = Lots(lots),
    state = state,
    reason = reason,
    createdAt = NOON,
    sessionId = 1,
)

internal fun fillRow(id: String, fillNo: Int, lots: Int, price: Int, at: Instant = NOON) =
    FillRow(ClientOrderId(id), fillNo, Price(price), Lots(lots), at)
