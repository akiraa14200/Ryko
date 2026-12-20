package eu.kanade.tachiyomi.ui.stats

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.ZoneId
import java.time.LocalDate

class ReadingActivityCalculatorTest {

    private val zone = ZoneId.of("Asia/Kolkata")

    @Test
    fun `single date session stays on its local date`() {
        val start = Instant.parse("2026-12-20T10:00:00Z")
        val end = Instant.parse("2026-12-20T11:00:00Z")

        val result = distributeSessionAcrossDates(start, end, 3_600_000L, zone)

        assertEquals(mapOf(LocalDate.of(2026, 12, 20) to 3_600_000L), result)
    }

    @Test
    fun `session crossing midnight is split and total is conserved`() {
        val start = Instant.parse("2026-12-20T17:30:00Z")
        val end = Instant.parse("2026-12-20T19:30:00Z")

        val result = distributeSessionAcrossDates(start, end, 7_200_000L, zone)

        assertEquals(3_600_000L, result[LocalDate.of(2026, 12, 20)])
        assertEquals(3_600_000L, result[LocalDate.of(2026, 12, 21)])
        assertEquals(7_200_000L, result.values.sum())
    }

    @Test
    fun `reversed wall clock interval is assigned to start date`() {
        val start = Instant.parse("2026-12-20T12:00:00Z")
        val end = Instant.parse("2026-12-20T11:00:00Z")

        val result = distributeSessionAcrossDates(start, end, 1_800_000L, zone)

        assertEquals(mapOf(LocalDate.of(2026, 12, 20) to 1_800_000L), result)
    }

    @Test
    fun `zero duration produces no activity`() {
        val result = distributeSessionAcrossDates(
            Instant.parse("2026-12-20T10:00:00Z"),
            Instant.parse("2026-12-20T11:00:00Z"),
            0L,
            zone,
        )

        assertEquals(emptyMap<LocalDate, Long>(), result)
    }
}
