package dev.lotwise.core.ui

import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.Rupiah
import java.time.ZoneId
import java.util.Locale
import kotlin.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Test

/** Numbers and times as the user sees them, with Indonesian grouping (SPEC.md D-15). */
class FormatsTest {
    @Test
    fun `an amount has a dot between thousands`() {
        assertEquals("Rp0", Rupiah(0).format())
        assertEquals("Rp999", Rupiah(999).format())
        assertEquals("Rp1.000", Rupiah(1_000).format())
        assertEquals("Rp1.001.500", Rupiah(1_001_500).format())
    }

    @Test
    fun `a negative amount has a real minus sign in front`() {
        assertEquals("\u2212Rp1.250", Rupiah(-1_250).format())
        // Three digits, where a minus that counts as a digit would get a dot behind it.
        assertEquals("\u2212Rp100", Rupiah(-100).format())
    }

    @Test
    fun `a profit has a plus, a loss has a minus and zero has no sign`() {
        assertEquals("+Rp11.242", Rupiah(11_242).formatSigned())
        assertEquals("\u2212Rp1.250", Rupiah(-1_250).formatSigned())
        assertEquals("Rp0", Rupiah(0).formatSigned())
    }

    @Test
    fun `the largest amounts keep every digit`() {
        assertEquals("Rp9.999.999.999.999", Rupiah(9_999_999_999_999).format())
        assertEquals("Rp9.223.372.036.854.775.807", Rupiah(Long.MAX_VALUE).format())
        // Its positive counterpart does not fit a Long.
        assertEquals("\u2212Rp9.223.372.036.854.775.808", Rupiah(Long.MIN_VALUE).format())
    }

    @Test
    fun `a price has a currency on its own and none in a list`() {
        assertEquals("Rp1.005", Price(1_005).format())
        assertEquals("1.005", Price(1_005).formatPlain())
        assertEquals("50", Price(50).formatPlain())
    }

    @Test
    fun `lots have a dot between thousands`() {
        assertEquals("0", Lots(0).format())
        assertEquals("1.174", Lots(1_174).format())
        assertEquals("50.000", Lots(50_000).format())
    }

    @Test
    fun `a time is the time of day in the given zone`() {
        val time = Instant.parse("2026-12-27T07:03:09.875Z")

        // Jakarta is 7 hours ahead of UTC, and New York is 5 hours behind it in winter.
        assertEquals("14:03:09", time.formatTime(ZoneId.of("Asia/Jakarta")))
        assertEquals("07:03:09", time.formatTime(ZoneId.of("UTC")))
        assertEquals("02:03:09", time.formatTime(ZoneId.of("America/New_York")))
    }

    @Test
    fun `the hour after midnight is 00`() {
        val time = Instant.parse("2026-12-26T17:00:05Z")

        assertEquals("00:00:05", time.formatTime(ZoneId.of("Asia/Jakarta")))
    }

    @Test
    fun `the language of the phone changes nothing`() {
        // Java writes numbers of the first two with digits of their own, and of the third with
        // commas and dots swapped against the last one.
        val languages = listOf("ar-EG-u-nu-arab", "fa-IR", "en-US", "in-ID")

        languages.forEach { language ->
            withPhoneLanguage(language) {
                assertEquals(language, "Rp1.001.500", Rupiah(1_001_500).format())
                assertEquals(language, "+Rp11.242", Rupiah(11_242).formatSigned())
                assertEquals(language, "Rp1.005", Price(1_005).format())
                assertEquals(language, "1.005", Price(1_005).formatPlain())
                assertEquals(language, "1.174", Lots(1_174).format())
                assertEquals(
                    language,
                    "+1,25%",
                    PriceChange(last = Price(810), reference = Price(800)).format(),
                )
                assertEquals(
                    language,
                    "14:03:09",
                    Instant.parse("2026-12-27T07:03:09Z").formatTime(ZoneId.of("Asia/Jakarta")),
                )
            }
        }
    }

    private fun withPhoneLanguage(tag: String, check: () -> Unit) {
        val before = Locale.getDefault()
        Locale.setDefault(Locale.forLanguageTag(tag))
        try {
            check()
        } finally {
            Locale.setDefault(before)
        }
    }
}
