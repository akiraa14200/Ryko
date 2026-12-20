package tachiyomi.domain.history.model

import kotlin.time.Instant

data class TitleEngagement(
    val mangaId: Long,
    val title: String,
    val durationMs: Long,
    val historyChapters: Int,
    val lastReadAt: Instant?,
)
