package dev.lotwise.core.data

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query
import androidx.room3.Upsert
import dev.lotwise.core.model.StockCode
import kotlinx.coroutines.flow.Flow

/** The watchlist and the last prices. */
@Dao
internal interface MarketDao {
    /** Changes nothing when the stock is there already. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addToWatchlist(row: WatchlistRow)

    @Query("DELETE FROM watchlist WHERE code = :code")
    suspend fun removeFromWatchlist(code: StockCode)

    /** The stocks in the order in which they were added. */
    @Query("SELECT code FROM watchlist ORDER BY addedAt, code")
    fun observeWatchlist(): Flow<List<StockCode>>

    /** Replaces the older prices of the same stocks and keeps those of the others. */
    @Upsert
    suspend fun saveLastPrices(rows: List<LastPriceRow>)

    @Query("SELECT * FROM last_prices")
    suspend fun lastPrices(): List<LastPriceRow>

    /** The highest session of all orders and last prices (SPEC.md §5.4), or null without any. */
    @Query(
        """
        SELECT MAX(sessionId)
        FROM (SELECT sessionId FROM orders UNION ALL SELECT sessionId FROM last_prices)
        """,
    )
    suspend fun highestSessionId(): Long?
}
