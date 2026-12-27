package dev.lotwise.core.data

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dagger.hilt.EntryPoint
import dagger.hilt.EntryPoints
import dagger.hilt.InstallIn
import dagger.hilt.android.testing.BindValue
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import dagger.hilt.components.SingletonComponent
import dev.lotwise.core.exchange.ExchangeClient
import dev.lotwise.core.exchange.FaultControl
import dev.lotwise.core.exchange.STOCKS
import dev.lotwise.core.model.DailyLimits
import dev.lotwise.core.model.OrderState
import dev.lotwise.core.model.StockCode
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The real wiring on real threads, with what `:app` provides from the test. */
@HiltAndroidTest
@Config(application = HiltTestApplication::class)
@RunWith(AndroidJUnit4::class)
class DataModuleTest {
    @get:Rule
    val hilt = HiltAndroidRule(this)

    @BindValue
    @JvmField
    val clock: Clock = object : Clock {
        override fun now(): Instant = NOON
    }

    @BindValue
    @JvmField
    @ExchangeSeed
    val seed: Long = 1

    @BindValue
    @JvmField
    val faults: FaultControl = FaultControl(clock)

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    internal interface Singletons {
        @ProcessScope
        fun scope(): CoroutineScope
        fun database(): LotwiseDatabase
        fun exchange(): ExchangeClient
        fun connection(): ExchangeConnection
        fun repository(): MarketRepository
        fun orders(): OrderRepository
    }

    @Test
    fun `there is one of each, and the repository has the stocks of the simulated exchange`() =
        runTest {
            val app = EntryPoints.get(
                ApplicationProvider.getApplicationContext(),
                Singletons::class.java,
            )
            assertSame(app.database(), app.database())
            assertSame(app.exchange(), app.exchange())
            assertSame(app.connection(), app.connection())
            assertSame(app.repository(), app.repository())
            val repository = app.repository()
            val first = StockInfo(StockCode("GWMBL"), "Gwimbola Farms", StockSector.Agriculture)
            assertEquals(first, repository.stocks.first())
            assertEquals(STOCKS.map { it.sector.name }, repository.stocks.map { it.sector.name })

            val live = repository.quotes.first { it.value != null }
            assertEquals(repository.stocks.map { it.code }.toSet(), live.value?.keys)
            assertEquals(null, live.downSince)

            // Every collector starts anew, and none of them may see the old prices as live. On two
            // threads, that goes wrong about once in 1,000 times.
            faults.dropLink(1.hours)
            repository.quotes.first { it.downSince != null }
            repeat(5_000) {
                assertEquals(NOON, repository.quotes.first { it.value != null }.downSince)
            }

            app.scope().cancel()
            app.database().close()
        }

    @Test
    fun `there is one order repository, and it takes an order and hears of its end`() = runTest {
        val app = EntryPoints.get(
            ApplicationProvider.getApplicationContext(),
            Singletons::class.java,
        )
        assertSame(app.orders(), app.orders())
        val orders = app.orders()
        val events = launch { orders.applyOrderEvents() }
        val quotes = app.repository().quotes.first { it.value != null }.value.orEmpty()

        // At the lower limit, so it does not fill before the cancel.
        val (code, quote) = quotes.entries.first()
        val limit = DailyLimits(quote.reference).lower.value
        val id = orderId("a")
        assertEquals(OrderAnswer.Accepted, orders.place(id, buy(limit, lots = 1, code)))
        assertEquals(OrderAnswer.Accepted, orders.cancel(id))
        val ended = orders.ordersAndAccount.first { it.orders.single().order.state.isFinal }
        assertEquals(OrderState.Cancelled, ended.orders.single().order.state)

        events.cancel()
        app.scope().cancel()
        app.database().close()
    }
}
