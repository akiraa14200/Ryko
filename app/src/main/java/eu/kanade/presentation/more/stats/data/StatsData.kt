package eu.kanade.presentation.more.stats.data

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
    val detailedSessions: List<DetailedSession>,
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
    val sourceName: String,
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

data class DetailedSession(
    val id: Long,
    val mangaId: Long,
    val mangaTitle: String,
    val chapterId: Long,
    val chapterCount: Int,
    val startedAtMillis: Long,
    val endedAtMillis: Long,
    val durationMs: Long,
)
