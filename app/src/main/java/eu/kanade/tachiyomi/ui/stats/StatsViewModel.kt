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
            val sessions = historyRepository.getReadingSessions()
            val titleHistory = historyRepository.getTitleEngagement()
            val zone = ZoneId.systemDefault()
            val today = LocalDate.now(zone)
            val firstDay = today.minusDays(6)
            val dayFormatter = DateTimeFormatter.ofPattern("EEE", Locale.getDefault())

            val datedSessions = sessions.map { session ->
                val start = Instant.ofEpochMilli(session.startedAt.toEpochMilliseconds()).atZone(zone)
                session to start
            }

            val dailyTotals = datedSessions
                .filter { (_, date) ->
                    val day = date.toLocalDate()
                    !day.isBefore(firstDay) && !day.isAfter(today)
                }
                .groupBy { it.second.toLocalDate() }
                .mapValues { (_, entries) -> entries.sumOf { it.first.durationMs } }

            val allDailyTotals = datedSessions.groupBy { it.second.toLocalDate() }
                .mapValues { (_, entries) -> entries.sumOf { it.first.durationMs } }
            val firstTrackedDate = datedSessions.minOfOrNull { it.second.toLocalDate() } ?: today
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
            val weekdayTotals = datedSessions.groupBy { it.second.dayOfWeek.value }
                .mapValues { (_, entries) -> entries.sumOf { it.first.durationMs } }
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
                activeDays = datedSessions.map { it.second.toLocalDate() }.distinct().size,
                chaptersRead = titleHistory.sumOf { it.historyChapters },
                dailyActivity = dailyActivity,
                weekdayActivity = weekdayActivity,
                hourlyActivity = hourlyActivity,
                allTitles = allTitles,
                activityDays = activityDays,
                sessionActivity = datedSessions.map { (session, start) ->
                    SessionActivity(start.toInstant().toEpochMilli(), session.durationMs)
                },
            )

            state.update { StatsScreenState.Success(reading = readingStats) }
        }
    }
}
