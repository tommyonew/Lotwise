package dev.lotwise.core.data

import android.content.Context
import androidx.room3.RoomDatabase
import kotlin.coroutines.CoroutineContext

internal abstract class LotwiseDatabase : RoomDatabase() {
    val orders: OrderDao get() = TODO()
    val market: MarketDao get() = TODO()
}

internal fun lotwiseDatabase(
    context: Context,
    name: String?,
    queryContext: CoroutineContext,
): LotwiseDatabase = TODO()
