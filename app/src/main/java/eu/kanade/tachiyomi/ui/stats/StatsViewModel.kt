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
import eu.kanade.presentation.more.stats.data.DetailedSession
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
import tachiyomi.domain.history.repository.HistoryRepository
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.source.service.SourceManager
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class, binding = binding<ViewModel>())
class StatsViewModel(
    private val historyRepository: HistoryRepository,
    private val getManga: GetManga,
    private val sourceManager: SourceManager,
) : ViewModel() {

    val state: StateFlow<StatsScreenState>
        field = MutableStateFlow<StatsScreenState>(StatsScreenState.Loading)

    init {
        refresh()
    }

    fun refresh() {
        state.update { StatsScreenState.Loading }
        viewModelScope.launch(Dispatchers.IO) {
            val allSessions = historyRepository.getReadingSessions().filter { it.durationMs > 0L }
            val sessions = allSessions.groupBy { it.visitId }
                .filterValues { visitSegments -> visitSegments.sumOf { it.durationMs } >= 60_000L }
                .values.flatten()
            val validVisitCount = sessions.map { it.visitId }.distinct().size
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

            val hourlyCounts = sessions.groupBy { it.visitId }
                .values.groupBy { segments -> segments.minBy { it.startedAt }.startedAt.let { Instant.ofEpochMilli(it.toEpochMilliseconds()).atZone(zone).hour } }
                .mapValues { (_, visits) -> visits.size }
            val hourlyActivity = (0..23).map { hour ->
                HourlyActivity(hour, hourlyCounts[hour] ?: 0)
            }

            val allTitles = titleHistory.map { title ->
                TopTitle(
                    mangaId = title.mangaId,
                    title = title.title,
                    durationMs = sessions.filter { it.mangaId == title.mangaId }.sumOf { it.durationMs },
                    historyChapters = sessions.asSequence()
                        .filter { it.mangaId == title.mangaId }
                        .map { it.chapterId }
                        .distinct()
                        .count(),
                    lastReadAtMillis = title.lastReadAt?.toEpochMilliseconds(),
                    manga = getManga.await(title.mangaId),
                    sourceName = getManga.await(title.mangaId)?.source?.let {
                        sourceManager.getOrStub(it).name
                    }?.ifBlank { "Unknown source" } ?: "Unknown source",
                )
            }

            val readingStats = Reading(
                totalReadDuration = sessions.sumOf { it.durationMs },
                trackedDuration = sessions.sumOf { it.durationMs },
                sessionCount = validVisitCount,
                activeDays = allDailyTotals.size,
                chaptersRead = sessions.map { it.chapterId }.distinct().size,
                dailyActivity = dailyActivity,
                weekdayActivity = weekdayActivity,
                hourlyActivity = hourlyActivity,
                allTitles = allTitles,
                activityDays = activityDays,
                sessionActivity = sessions.groupBy { it.visitId }.values.map { segments ->
                    val firstSegment = segments.minBy { it.startedAt }
                    SessionActivity(
                        firstSegment.startedAt.toEpochMilliseconds(),
                        segments.sumOf { it.durationMs },
                    )
                },
                detailedSessions = sessions.groupBy { it.visitId }.values.map { segments ->
                    val firstSegment = segments.minBy { it.startedAt }
                    val lastSegment = segments.maxBy { it.endedAt }
                    DetailedSession(
                        id = firstSegment.id,
                        mangaId = firstSegment.mangaId,
                        mangaTitle = getManga.await(firstSegment.mangaId)?.title ?: "Unknown title",
                        chapterId = lastSegment.chapterId,
                        chapterCount = segments.map { it.chapterId }.distinct().size,
                        startedAtMillis = firstSegment.startedAt.toEpochMilliseconds(),
                        endedAtMillis = lastSegment.endedAt.toEpochMilliseconds(),
                        durationMs = segments.sumOf { it.durationMs },
                    )
                }.sortedByDescending { it.startedAtMillis },
            )

            state.update { StatsScreenState.Success(reading = readingStats) }
        }
    }
}
