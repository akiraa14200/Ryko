package eu.kanade.presentation.more.stats.data

import tachiyomi.domain.manga.model.Manga

import tachiyomi.domain.manga.model.Manga

data class Reading(
    val totalReadDuration: Long,
    val trackedDuration: Long,
    val sessionCount: Int,
    val activeDays: Int,
    val chaptersRead: Int,
    val dailyActivity: List<DailyActivity>,
    val weekdayActivity: List<WeekdayActivity>,
    val hourlyActivity: List<HourlyActivity>,
    val allTitles: List<TopTitle>,
    val activityDays: List<ActivityDay>,
    val sessionActivity: List<SessionActivity>,
)

data class DailyActivity(
    val dayLabel: String,
    val durationMs: Long,
)

data class WeekdayActivity(
    val dayLabel: String,
    val durationMs: Long,
)

data class HourlyActivity(
    val hour: Int,
    val sessionCount: Int,
)

data class TopTitle(
    val mangaId: Long,
    val title: String,
    val durationMs: Long,
    val historyChapters: Int,
    val lastReadAtMillis: Long?,
    val manga: Manga?,
)

data class ActivityDay(
    val epochDay: Long,
    val dayLabel: String,
    val durationMs: Long,
)

data class SessionActivity(
    val startedAtMillis: Long,
    val durationMs: Long,
)
