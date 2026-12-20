package eu.kanade.tachiyomi.ui.stats

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.binding
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import eu.kanade.presentation.more.stats.StatsScreenState
import eu.kanade.presentation.more.stats.data.ActivityDay
import eu.kanade.presentation.more.stats.data.SessionActivity
import eu.kanade.presentation.more.stats.data.DailyActivity
import eu.kanade.presentation.more.stats.data.HourlyActivity
import eu.kanade.presentation.more.stats.data.Reading
import eu.kanade.presentation.more.stats.data.TopTitle
import eu.kanade.presentation.more.stats.data.WeekdayActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import tachiyomi.domain.history.interactor.GetTotalReadDuration
import tachiyomi.domain.history.repository.HistoryRepository
import tachiyomi.domain.manga.interactor.GetManga
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class, binding = binding<ViewModel>())
class StatsViewModel(
    private val getTotalReadDuration: GetTotalReadDuration,
    private val historyRepository: HistoryRepository,
    private val getManga: GetManga,
) : ViewModel() {

    val state: StateFlow<StatsScreenState>
        field = MutableStateFlow<StatsScreenState>(StatsScreenState.Loading)

    init {
        viewModelScope.launch(Dispatchers.IO) {
            val sessions = historyRepository.getReadingSessions().filter { it.durationMs > 0L }
            val titleHistory = historyRepository.getTitleEngagement()
            val zone = ZoneId.systemDefault()
            val today = LocalDate.now(zone)
            val firstDay = today.minusDays(6)
            val dayFormatter = DateTimeFormatter.ofPattern("EEE", Locale.getDefault())

            val datedSessions = sessions.map { session ->
                val start = Instant.ofEpochMilli(session.startedAt.toEpochMilliseconds()).atZone(zone)
                val end = Instant.ofEpochMilli(session.endedAt.toEpochMilliseconds()).atZone(zone)
                Triple(session, start, end)
            }

            // Attribute a session across every local date it overlaps. The stored duration
            // remains monotonic-clock duration; wall-clock overlap is used only to distribute
            // that duration across dates for calendar and weekday reporting.
            val dailyEntries = datedSessions.flatMap { (session, start, end) ->
                distributeSessionAcrossDates(
                    start = start.toInstant(),
                    end = end.toInstant(),
                    durationMs = session.durationMs,
                    zone = zone,
                ).entries.map { it.key to it.value }
            }
            val allDailyTotals = dailyEntries
                .filter { (date, duration) -> !date.isAfter(today) && duration > 0L }
                .groupBy({ it.first }, { it.second })
                .mapValues { (_, durations) -> durations.sum() }

            val dailyTotals = allDailyTotals.filter { (date, _) ->
                !date.isBefore(firstDay) && !date.isAfter(today)
            }
            val firstTrackedDate = allDailyTotals.keys.minOrNull() ?: today
            val calendarStart = firstTrackedDate.withDayOfYear(1)
            val activityDays = (0L..java.time.temporal.ChronoUnit.DAYS.between(calendarStart, today)).map { offset ->
                val date = calendarStart.plusDays(offset)
                ActivityDay(date.toEpochDay(), date.format(dayFormatter), allDailyTotals[date] ?: 0L)
            }

            val dailyActivity = (0L..6L).map { offset ->
                val date = firstDay.plusDays(offset)
                DailyActivity(date.format(dayFormatter), dailyTotals[date] ?: 0L)
            }

            val weekdayNames = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
            val weekdayTotals = allDailyTotals.entries
                .groupBy { it.key.dayOfWeek.value }
                .mapValues { (_, entries) -> entries.sumOf { it.value } }
            val weekdayActivity = (1..7).map { day ->
                WeekdayActivity(weekdayNames[day - 1], weekdayTotals[day] ?: 0L)
            }

            val hourlyCounts = datedSessions.groupBy { it.second.hour }
                .mapValues { (_, entries) -> entries.size }
            val hourlyActivity = (0..23).map { hour ->
                HourlyActivity(hour, hourlyCounts[hour] ?: 0)
            }

            val allTitles = titleHistory.map { title ->
                TopTitle(
                    mangaId = title.mangaId,
                    title = title.title,
                    durationMs = title.durationMs,
                    historyChapters = title.historyChapters,
                    lastReadAtMillis = title.lastReadAt?.toEpochMilliseconds(),
                    manga = getManga.await(title.mangaId),
                )
            }

            val readingStats = Reading(
                totalReadDuration = getTotalReadDuration.await(),
                trackedDuration = sessions.sumOf { it.durationMs },
                sessionCount = sessions.size,
                activeDays = allDailyTotals.size,
                chaptersRead = titleHistory.sumOf { it.historyChapters },
                dailyActivity = dailyActivity,
                weekdayActivity = weekdayActivity,
                hourlyActivity = hourlyActivity,
                allTitles = allTitles,
                activityDays = activityDays,
                sessionActivity = datedSessions.map { (session, start, _) ->
                    SessionActivity(start.toInstant().toEpochMilli(), session.durationMs)
                },
            )

            state.update { StatsScreenState.Success(reading = readingStats) }
        }
    }
}

/**
 * Splits a monotonic measured session duration across local calendar dates using
 * the corresponding wall-clock interval. If wall time is invalid or reversed
 * (for example, the device clock was adjusted), the duration is conservatively
 * assigned to the recorded start date rather than inventing a multi-day span.
 */
private fun distributeSessionAcrossDates(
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
