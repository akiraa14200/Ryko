package tachiyomi.domain.history.model

import kotlin.time.Instant

data class ReadingSession(
    val id: Long,
    val mangaId: Long,
    val chapterId: Long,
    val startedAt: Instant,
    val endedAt: Instant,
    val durationMs: Long,
    val pageCount: Int,
)
