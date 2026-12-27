package dev.lotwise.core.data

import android.content.Context
import android.database.DatabaseUtils
import android.database.sqlite.SQLiteDatabase
import androidx.room3.useReaderConnection
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.lotwise.core.model.OrderState
import kotlin.time.Instant
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The tables of SPEC.md §6, what is stored in them, and how the database opens. */
@RunWith(AndroidJUnit4::class)
class LotwiseDatabaseTest {
    @Test
    fun `the tables have these columns and keys, and no balance or profit`() = runTest {
        val database = openDatabase()
        // The last two numbers: whether it cannot be null, and its place in the key.
        val expected = """
            fills clientOrderId TEXT 1 1
            fills fillNo INTEGER 1 2
            fills price INTEGER 1 0
            fills lots INTEGER 1 0
            fills at INTEGER 1 0
            last_prices code TEXT 1 1
            last_prices price INTEGER 1 0
            last_prices sessionId INTEGER 1 0
            orders clientOrderId TEXT 1 1
            orders code TEXT 1 0
            orders side TEXT 1 0
            orders limitPrice INTEGER 1 0
            orders lots INTEGER 1 0
            orders state TEXT 1 0
            orders reason TEXT 0 0
            orders createdAt INTEGER 1 0
            orders sessionId INTEGER 1 0
            watchlist code TEXT 1 1
            watchlist addedAt INTEGER 1 0
        """.trimIndent()

        // The two other tables belong to Android and to Room.
        val columns = database.query(
            """
            SELECT t.name, c.name, c.type, c."notnull", c.pk
            FROM sqlite_master t JOIN pragma_table_info(t.name) c
            WHERE t.type = 'table' AND t.name NOT IN ('android_metadata', 'room_master_table')
            ORDER BY t.name, c.cid
            """,
        )
        assertEquals(expected, columns.joinToString("\n"))
        database.close()
    }

    @Test
    fun `a closed database keeps enums by name and times in milliseconds`() = runTest {
        val order = orderRow(
            id = "id",
            state = OrderState.Rejected,
            lots = 4,
            reason = RejectReason.NeverReceived,
        ).copy(createdAt = Instant.parse("2026-12-27T03:04:05.678Z"))
        openDatabase("test.db").run {
            orders.insert(order)
            close()
        }

        openDatabase("test.db").run {
            assertEquals(
                listOf("id AAAAA Buy 1000 4 Rejected NeverReceived 1798340645678 1"),
                query("SELECT * FROM orders"),
            )
            assertEquals(listOf(order), orders.read().orders)
            close()
        }
    }

    @Test
    fun `a file of an unknown version is an error, and the orders in it stay`() = runTest {
        openDatabase("test.db").run {
            orders.insert(orderRow("id", OrderState.Open, lots = 1))
            close()
        }
        val path = ApplicationProvider.getApplicationContext<Context>().getDatabasePath("test.db")
        SQLiteDatabase.openOrCreateDatabase(path, null).use { file ->
            file.version = 2
            val database = openDatabase("test.db")
            assertThrows(IllegalStateException::class.java) {
                runBlocking { database.orders.read() }
            }
            database.close()

            assertEquals(1L, DatabaseUtils.queryNumEntries(file, "orders"))
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `queries run in the given context, here in virtual time`() = runTest {
        val database = openDatabase(queryContext = StandardTestDispatcher(testScheduler))
        val reading = launch { database.orders.read() }

        // It waits for no other thread.
        runCurrent()
        assertTrue(reading.isCompleted)
        database.close()
    }

    @Test
    fun `a rejected order has a reason, and no other order has one`() {
        assertThrows(IllegalArgumentException::class.java) {
            orderRow("id", OrderState.Rejected, lots = 1, reason = null)
        }
        assertThrows(IllegalArgumentException::class.java) {
            orderRow("id", OrderState.Open, lots = 1, reason = RejectReason.OutsideLimits)
        }
    }

    /** The rows that [sql] finds, each with a space between its values. */
    private suspend fun LotwiseDatabase.query(sql: String): List<String> =
        useReaderConnection { connection ->
            connection.usePrepared(sql) { row ->
                buildList {
                    while (row.step()) {
                        add((0 until row.getColumnCount()).joinToString(" ") { row.getText(it) })
                    }
                }
            }
        }
}
