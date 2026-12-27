package dev.lotwise.core.data

import android.content.Context
import androidx.room3.ColumnTypeConverter
import androidx.room3.ColumnTypeConverters
import androidx.room3.Database
import androidx.room3.Room
import androidx.room3.RoomDatabase
import androidx.sqlite.driver.AndroidSQLiteDriver
import kotlin.coroutines.CoroutineContext
import kotlin.time.Instant

/** What the app keeps on the phone (SPEC.md §6). */
@Database(
    entities = [OrderRow::class, FillRow::class, WatchlistRow::class, LastPriceRow::class],
    version = 1,
)
@ColumnTypeConverters(InstantConverter::class)
internal abstract class LotwiseDatabase : RoomDatabase() {
    abstract val orders: OrderDao
    abstract val market: MarketDao
}

/** Stores a time as whole milliseconds since 1970. What is less than a millisecond is lost. */
internal object InstantConverter {
    @ColumnTypeConverter
    fun toMilliseconds(instant: Instant): Long = instant.toEpochMilliseconds()

    @ColumnTypeConverter
    fun toInstant(milliseconds: Long): Instant = Instant.fromEpochMilliseconds(milliseconds)
}

/**
 * Opens the database in the file [name], or a new one in memory when [name] is null. All queries run
 * in [queryContext].
 *
 * It throws when the file has a version for which there is no migration. It never deletes the orders
 * of the user instead.
 */
internal fun lotwiseDatabase(
    context: Context,
    name: String?,
    queryContext: CoroutineContext,
): LotwiseDatabase {
    val builder = if (name == null) {
        Room.inMemoryDatabaseBuilder<LotwiseDatabase>(context)
    } else {
        Room.databaseBuilder<LotwiseDatabase>(context, name)
    }
    return builder
        .setDriver(AndroidSQLiteDriver())
        .setQueryCoroutineContext(queryContext)
        .build()
}
