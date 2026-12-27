package dev.lotwise.core.exchange

import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.Price
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

/** The rules of SPEC.md §5.2 that every order book keeps, also one that a test writes by hand. */
class OrderBookTest {
    @Test
    fun `the first level of each side is the best one, and a side can be empty`() {
        val book = book(bids = listOf(500 to 7, 498 to 3), offers = listOf(510 to 2, 515 to 9))
        assertEquals(level(500, 7), book.bestBid)
        assertEquals(level(510, 2), book.bestOffer)

        assertNull(book(offers = listOf(500 to 1)).bestBid)
        assertNull(book(bids = listOf(500 to 1)).bestOffer)
    }

    @Test
    fun `neighbouring levels are one price step apart, also across a band edge`() {
        // From the table in SPEC.md §4.1.
        book(bids = listOf(500, 498, 496).map { it to 1 })
        book(offers = listOf(498, 500, 505).map { it to 1 })

        val wrongSides = mapOf(
            "upwards" to listOf(498, 500),
            "a gap" to listOf(496, 492),
            "a gap across a band edge" to listOf(505, 498),
            "a step of the wrong band" to listOf(2_000, 1_990),
            "twice the same price" to listOf(500, 500),
            // Below 50 there is no price, so stepDown() stays there.
            "twice the lowest price" to listOf(50, 50),
        )
        for ((name, prices) in wrongSides) {
            val levels = prices.map { it to 1 }
            assertRefused("bids: $name") { book(bids = levels) }
            // A side that is wrong for the bids is wrong for the offers when it is turned around.
            assertRefused("offers: $name") { book(offers = levels.reversed()) }
        }
    }

    @Test
    fun `the best bid is below the best offer`() {
        for (offer in listOf(500, 498)) {
            assertRefused("$offer") { book(listOf(500 to 1), listOf(offer to 1)) }
        }
    }

    @Test
    fun `a level and a trade have at least 1 lot`() {
        assertRefused("level") { level(500, 0) }
        assertRefused("trade") { trade(500, 0) }
    }

    @Test
    fun `a trade takes its lots from the best bid or the best offer`() {
        val bids = listOf(500 to 7, 498 to 3)
        val offers = listOf(505 to 2, 510 to 9)
        val book = book(bids, offers)

        assertEquals(book(listOf(500 to 2, 498 to 3), offers), book.after(trade(500, 5)))
        assertEquals(book(bids, listOf(505 to 1, 510 to 9)), book.after(trade(505, 1)))
        // An empty level is gone, and the next one is the best.
        assertEquals(book(listOf(498 to 3), offers), book.after(trade(500, 7)))
        assertEquals(book(bids), book.after(trade(505, 2)).after(trade(510, 9)))
    }

    @Test
    fun `a trade at another price or of more lots than its level is refused`() {
        val book = book(bids = listOf(500 to 7, 498 to 3), offers = listOf(505 to 2, 510 to 9))

        for (trade in listOf(trade(498, 1), trade(510, 1), trade(500, 8), trade(505, 3))) {
            assertRefused("$trade") { book.after(trade) }
        }
        assertRefused("no levels") { book().after(trade(500, 1)) }
    }

    @Test
    fun `nobody can change a book`() {
        val bids = mutableListOf(level(500, 7))
        val book = OrderBook(bids, emptyList())

        bids += level(498, 3)
        assertEquals(book(bids = listOf(500 to 7)), book)
        assertThrows(UnsupportedOperationException::class.java) {
            (book.bids as MutableList<BookLevel>) += level(498, 3)
        }
    }

    @Test
    fun `books are equal when all their levels are`() {
        val book = book(listOf(500 to 7), listOf(505 to 2))

        assertEquals(book(listOf(500 to 7), listOf(505 to 2)), book)
        assertEquals(book(listOf(500 to 7), listOf(505 to 2)).hashCode(), book.hashCode())
        assertNotEquals(book(listOf(500 to 8), listOf(505 to 2)), book)
        assertNotEquals(book(listOf(500 to 7), listOf(505 to 3)), book)
    }

    private fun assertRefused(name: String, create: () -> Any) {
        assertThrows(name, IllegalArgumentException::class.java) { create() }
    }

    private fun level(price: Int, lots: Int) = BookLevel(Price(price), Lots(lots))

    private fun trade(price: Int, lots: Int) = Trade(Price(price), Lots(lots))

    private fun book(
        bids: List<Pair<Int, Int>> = emptyList(),
        offers: List<Pair<Int, Int>> = emptyList(),
    ) = OrderBook(
        bids.map { (price, lots) -> level(price, lots) },
        offers.map { (price, lots) -> level(price, lots) },
    )
}
