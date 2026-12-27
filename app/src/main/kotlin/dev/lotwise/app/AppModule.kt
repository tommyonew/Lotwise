package dev.lotwise.app

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dev.lotwise.core.data.ExchangeSeed
import dev.lotwise.core.exchange.FaultControl
import javax.inject.Singleton
import kotlin.random.Random
import kotlin.time.Clock

/**
 * What `:core:data` needs from outside. Nothing else in the app creates the real clock or picks the
 * real seed (SPEC.md D-09).
 */
@Module
@InstallIn(SingletonComponent::class)
internal object AppModule {
    @Provides
    fun clock(): Clock = Clock.System

    // One for the whole process, because more than the exchange uses it.
    @Provides
    @Singleton
    @ExchangeSeed
    fun seed(): Long = Random.nextLong()

    // One for the whole process: a second one would not break the link of the exchange.
    @Provides
    @Singleton
    fun faults(clock: Clock): FaultControl = FaultControl(clock)
}
