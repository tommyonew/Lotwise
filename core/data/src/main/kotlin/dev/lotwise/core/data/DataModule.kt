package dev.lotwise.core.data

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dev.lotwise.core.exchange.ExchangeClient
import dev.lotwise.core.exchange.FaultControl
import javax.inject.Qualifier
import javax.inject.Singleton
import kotlin.time.Clock
import kotlinx.coroutines.CoroutineScope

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
    fun scope(): CoroutineScope = TODO()

    @Provides
    @Singleton
    fun database(@ApplicationContext context: Context): LotwiseDatabase = TODO()

    @Provides
    @Singleton
    fun exchange(
        database: LotwiseDatabase,
        @ProcessScope scope: CoroutineScope,
        @ExchangeSeed seed: Long,
        clock: Clock,
        faults: FaultControl,
    ): ExchangeClient = TODO()

    @Provides
    @Singleton
    fun connection(
        exchange: ExchangeClient,
        @ProcessScope scope: CoroutineScope,
        clock: Clock,
        @ExchangeSeed seed: Long,
    ): ExchangeConnection = TODO()

    @Provides
    @Singleton
    fun marketRepository(
        connection: ExchangeConnection,
        exchange: ExchangeClient,
        database: LotwiseDatabase,
        clock: Clock,
        @ProcessScope scope: CoroutineScope,
    ): MarketRepository = TODO()
}
