package dev.lotwise.core.ui

import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.Rupiah
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.math.abs
import kotlin.time.Instant
import kotlin.time.toJavaInstant

// Numbers and times on the screen, the same in every language of the phone (SPEC.md D-15). What
// TalkBack says instead is in Spoken.kt.

/** The real minus sign. It is as wide as a plus, and a hyphen is not. */
private const val MINUS = "\u2212"

/** `Rp1.001.500`, or `−Rp1.250` for a negative amount. */
fun Rupiah.format(): String = (if (value < 0) MINUS else "") + "Rp" + value.grouped(".")

/** For a profit or a loss: [format] with a plus in front of a positive amount. */
fun Rupiah.formatSigned(): String = if (value > 0) "+${format()}" else format()

/** `Rp1.005`, for a price that stands on its own. */
fun Price.format(): String = "Rp${formatPlain()}"

/** `1.005`, for lists and the order book. */
fun Price.formatPlain(): String = value.toLong().grouped(".")

/** `1.174` */
fun Lots.format(): String = value.toLong().grouped(".")

/** `+1,25%`, `−0,50%`, or `0,00%` for no change. */
fun PriceChange.format(): String {
    val sign = when (direction) {
        PriceDirection.Up -> "+"
        PriceDirection.Down -> MINUS
        PriceDirection.Unchanged -> ""
    }
    return "$sign${percentage(thousands = ".", decimals = ",")}%"
}

/** `14:03:09`, the time of day in the [zone]. */
fun Instant.formatTime(zone: ZoneId): String {
    val time = LocalDateTime.ofInstant(toJavaInstant(), zone)
    return listOf(time.hour, time.minute, time.second)
        .joinToString(":") { it.toString().padStart(2, '0') }
}

// Numbers are put together by hand, because the functions of the library use the phone's language.

/** The digits without a sign. */
internal fun Long.grouped(thousands: String): String =
    toString().removePrefix("-").reversed().chunked(3).joinToString(thousands).reversed()

/** The change with two decimals, without a sign. */
internal fun PriceChange.percentage(thousands: String, decimals: String): String {
    val size = abs(basisPoints.toLong())
    return (size / 100).grouped(thousands) + decimals + (size % 100).toString().padStart(2, '0')
}
