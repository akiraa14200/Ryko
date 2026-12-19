package eu.kanade.presentation.more.stats.data

data class Reading(
    val totalReadDuration: Long,
    val trackedDuration: Long,
    val sessionCount: Int,
    val activeDays: Int,
    val chaptersRead: Int,
    val dailyActivity: List<DailyActivity>,
    val topTitles: List<TopTitle>,
)

data class DailyActivity(
    val dayLabel: String,
    val durationMs: Long,
)

data class TopTitle(
    val title: String,
    val durationMs: Long,
    val sessionCount: Int,
)
