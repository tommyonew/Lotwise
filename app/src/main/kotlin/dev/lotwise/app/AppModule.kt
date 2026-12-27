package dev.lotwise.app

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dev.lotwise.core.data.ExchangeSeed
import dev.lotwise.core.exchange.FaultControl
import kotlin.time.Clock

@Module
@InstallIn(SingletonComponent::class)
internal object AppModule {
    @Provides
    fun clock(): Clock = TODO()

    @Provides
    @ExchangeSeed
    fun seed(): Long = TODO()

    @Provides
    fun faults(clock: Clock): FaultControl = TODO()
}
