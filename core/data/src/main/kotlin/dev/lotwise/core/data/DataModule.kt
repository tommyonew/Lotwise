package dev.lotwise.core.data

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dev.lotwise.core.exchange.ExchangeClient
import dev.lotwise.core.exchange.FaultControl
import dev.lotwise.core.exchange.STOCKS
import javax.inject.Qualifier
import javax.inject.Singleton
import kotlin.random.Random
import kotlin.time.Clock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** Marks the `Long` from which the simulated exchange gets all of its random numbers. */
@Qualifier
annotation class ExchangeSeed

/** Marks the scope that lives as long as the process. */
@Qualifier
internal annotation class ProcessScope

/**
 * The one database, the one exchange and the one connection to it.
 *
 * `:app` provides what this module needs from outside: the [Clock], the [ExchangeSeed] (SPEC.md
 * D-09) and the [FaultControl] with that clock (§5.5).
 */
@Module
@InstallIn(SingletonComponent::class)
internal object DataModule {
    @Provides
    @Singleton
    @ProcessScope
    fun scope(): CoroutineScope =
        // One coroutine at a time, as the repository needs it. A failure in one of them does not end
        // the others, but it ends the app like any other uncaught exception.
        CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1))

    @Provides
    @Singleton
    fun database(@ApplicationContext context: Context): LotwiseDatabase =
        lotwiseDatabase(context, "lotwise.db", Dispatchers.IO)

    @Provides
    @Singleton
    fun exchange(
        database: LotwiseDatabase,
        @ProcessScope scope: CoroutineScope,
        @ExchangeSeed seed: Long,
        clock: Clock,
        faults: FaultControl,
    ): ExchangeClient = StoredExchangeClient(database.market, scope, seed, clock, faults)

    @Provides
    @Singleton
    fun connection(
        exchange: ExchangeClient,
        @ProcessScope scope: CoroutineScope,
        clock: Clock,
        @ExchangeSeed seed: Long,
    ): ExchangeConnection =
        ExchangeConnection(exchange, scope, clock, Random(seed), STOCKS.map { it.code }.toSet())

    @Provides
    @Singleton
    fun marketRepository(
        connection: ExchangeConnection,
        exchange: ExchangeClient,
        database: LotwiseDatabase,
        clock: Clock,
        @ProcessScope scope: CoroutineScope,
    ): MarketRepository =
        DefaultMarketRepository(connection, exchange, database.market, clock, scope)

    @Provides
    @Singleton
    fun orderRepository(
        connection: ExchangeConnection,
        exchange: ExchangeClient,
        database: LotwiseDatabase,
        clock: Clock,
        @ProcessScope scope: CoroutineScope,
    ): OrderRepository = DefaultOrderRepository(
        connection,
        exchange,
        database,
        clock,
        scope,
        computation = Dispatchers.Default,
    )
}
