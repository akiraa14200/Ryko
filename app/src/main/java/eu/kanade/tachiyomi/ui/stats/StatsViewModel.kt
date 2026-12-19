package eu.kanade.tachiyomi.ui.stats

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.binding
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import eu.kanade.presentation.more.stats.StatsScreenState
import eu.kanade.presentation.more.stats.data.DailyActivity
import eu.kanade.presentation.more.stats.data.StatsData
import eu.kanade.presentation.more.stats.data.TopTitle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import tachiyomi.domain.history.interactor.GetTotalReadDuration
import tachiyomi.domain.history.repository.HistoryRepository
import tachiyomi.domain.library.model.LibraryManga
import tachiyomi.domain.manga.interactor.GetLibraryManga
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class, binding = binding<ViewModel>())
class StatsViewModel(
    private val getLibraryManga: GetLibraryManga,
    private val getTotalReadDuration: GetTotalReadDuration,
    private val historyRepository: HistoryRepository,
) : ViewModel() {

    val state: StateFlow<StatsScreenState>
        field = MutableStateFlow<StatsScreenState>(StatsScreenState.Loading)

    init {
        viewModelScope.launch(Dispatchers.IO) {
            val sessions = historyRepository.getReadingSessions()
            val libraryById = getLibraryManga.await()
                .distinctBy { it.id }
                .associateBy { it.id }

            val zone = ZoneId.systemDefault()
            val today = LocalDate.now(zone)
            val firstDay = today.minusDays(6)
            val formatter = DateTimeFormatter.ofPattern("EEE", Locale.getDefault())

            val sessionsWithDates = sessions.map { session ->
                session to Instant.ofEpochMilli(session.startedAt.toEpochMilliseconds())
                    .atZone(zone)
                    .toLocalDate()
            }

            val dailyTotals = sessionsWithDates
                .filter { (_, date) -> !date.isBefore(firstDay) && !date.isAfter(today) }
                .groupBy { (_, date) -> date }
                .mapValues { (_, entries) -> entries.sumOf { it.first.durationMs } }

            val dailyActivity = (0L..6L).map { offset ->
                val date = firstDay.plusDays(offset)
                DailyActivity(
                    dayLabel = date.format(formatter),
                    durationMs = dailyTotals[date] ?: 0L,
                )
            }

            val topTitles = sessions
                .groupBy { it.mangaId }
                .map { (mangaId, titleSessions) ->
                    val title = libraryById[mangaId]?.manga?.title ?: "Unknown title"
                    TopTitle(
                        title = title,
                        durationMs = titleSessions.sumOf { it.durationMs },
                        sessionCount = titleSessions.size,
                    )
                }
                .filterNot { it.title == "Unknown title" }
                .sortedByDescending { it.durationMs }
                .take(5)

            val readingStats = StatsData.Reading(
                totalReadDuration = getTotalReadDuration.await(),
                trackedDuration = sessions.sumOf { it.durationMs },
                sessionCount = sessions.size,
                activeDays = sessionsWithDates.map { it.second }.distinct().size,
                chaptersRead = sessions.map { it.first.chapterId }.distinct().size,
                dailyActivity = dailyActivity,
                topTitles = topTitles,
            )

            state.update { StatsScreenState.Success(reading = readingStats) }
        }
    }
}
