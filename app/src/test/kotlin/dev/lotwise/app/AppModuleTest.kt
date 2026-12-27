package dev.lotwise.app

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dagger.hilt.EntryPoint
import dagger.hilt.EntryPoints
import dagger.hilt.InstallIn
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import dagger.hilt.components.SingletonComponent
import dev.lotwise.core.data.ExchangeSeed
import dev.lotwise.core.data.MarketRepository
import dev.lotwise.core.data.OrderRepository
import dev.lotwise.core.exchange.FaultControl
import dev.lotwise.core.model.Rupiah
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The wiring of the real app. Nothing is replaced, so it runs on the real clock and real threads. */
@HiltAndroidTest
@Config(application = HiltTestApplication::class)
@RunWith(AndroidJUnit4::class)
class AppModuleTest {
    @get:Rule
    val hilt = HiltAndroidRule(this)

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    internal interface Graph {
        fun clock(): Clock

        @ExchangeSeed
        fun seed(): Long
        fun faults(): FaultControl
        fun market(): MarketRepository
        fun orders(): OrderRepository
    }

    private val app by lazy {
        EntryPoints.get(ApplicationProvider.getApplicationContext(), Graph::class.java)
    }

    /** Without this, the exchange would run on during the tests after this one. */
    @After
    fun endTheExchangeAndTheDatabase() = runTest {
        val started = EntryPoints.get(
            ApplicationProvider.getApplicationContext(),
            DataInternals::class.java,
        )
        started.scope().coroutineContext.job.cancelAndJoin()
        started.closeDatabase()
    }

    @Test
    fun `there is one market repository, and it has a live quote of every stock`() = runTest {
        assertSame(app.market(), app.market())
        val quotes = app.market().quotes.first { it.value != null }
        assertEquals(app.market().stocks.map { it.code }.toSet(), quotes.value?.keys)
        assertEquals(null, quotes.downSince)
    }

    @Test
    fun `there is one order repository, and a new user has 100 million rupiah`() = runTest {
        assertSame(app.orders(), app.orders())
        val start = app.orders().ordersAndAccount.first()
        assertEquals(emptyList<Any>(), start.orders)
        assertEquals(Rupiah(100_000_000), start.account.cash)
    }

    @Test
    fun `there is one clock, and it is the real one`() {
        assertSame(Clock.System, app.clock())
        assertSame(app.clock(), app.clock())
    }

    @Test
    fun `the market repository notices when the one fault control of the app drops the link`() =
        runTest {
            assertSame(app.faults(), app.faults())
            app.market().quotes.first { it.value != null && it.downSince == null }

            app.faults().dropLink(1.hours)
            app.market().quotes.first { it.downSince != null }
        }

    @Test
    fun `the seed stays the same in one process, and the next process gets another one`() {
        assertEquals(app.seed(), app.seed())
        // Hilt asks the module once in every process.
        assertNotEquals(app.seed(), AppModule.seed())
    }
}
