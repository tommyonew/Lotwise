package dev.lotwise.core.data

import dev.lotwise.core.model.StockCode
import kotlinx.coroutines.flow.Flow

internal class MarketDao {
    suspend fun addToWatchlist(row: WatchlistRow): Unit = TODO()

    suspend fun removeFromWatchlist(code: StockCode): Unit = TODO()

    fun observeWatchlist(): Flow<List<StockCode>> = TODO()

    suspend fun saveLastPrices(rows: List<LastPriceRow>): Unit = TODO()

    suspend fun lastPrices(): List<LastPriceRow> = TODO()

    suspend fun highestSessionId(): Long? = TODO()
}
