package eu.kanade.tachiyomi.ui.stats

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Splits a monotonic measured session duration across local calendar dates using
 * the corresponding wall-clock interval. If wall time is invalid or reversed
 * (for example, the device clock was adjusted), the duration is conservatively
 * assigned to the recorded start date rather than inventing a multi-day span.
 */
internal fun distributeSessionAcrossDates(
    start: Instant,
    end: Instant,
    durationMs: Long,
    zone: ZoneId,
): Map<LocalDate, Long> {
    if (durationMs <= 0L) return emptyMap()

    val startDate = start.atZone(zone).toLocalDate()
    val wallDurationMs = end.toEpochMilli() - start.toEpochMilli()
    if (wallDurationMs <= 0L) return mapOf(startDate to durationMs)

    val allocations = linkedMapOf<LocalDate, Long>()
    var cursor = start
    var allocated = 0L

    while (cursor < end) {
        val date = cursor.atZone(zone).toLocalDate()
        val nextMidnight = date.plusDays(1).atStartOfDay(zone).toInstant()
        val segmentEnd = if (nextMidnight < end) nextMidnight else end
        val segmentMs = (segmentEnd.toEpochMilli() - cursor.toEpochMilli()).coerceAtLeast(0L)
        val share = if (segmentEnd == end) {
            durationMs - allocated
        } else {
            (durationMs.toDouble() * segmentMs.toDouble() / wallDurationMs.toDouble()).toLong()
                .coerceAtLeast(0L)
        }
        allocations[date] = (allocations[date] ?: 0L) + share
        allocated += share
        if (segmentEnd <= cursor) break
        cursor = segmentEnd
    }

    return allocations
}
