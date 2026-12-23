package tachiyomi.domain.history.repository

import kotlinx.coroutines.flow.Flow
import tachiyomi.domain.history.model.History
import tachiyomi.domain.history.model.HistoryUpdate
import tachiyomi.domain.history.model.HistoryWithRelations
import tachiyomi.domain.history.model.ReadingSession
import tachiyomi.domain.history.model.TitleEngagement

interface HistoryRepository {

    fun getHistory(query: String): Flow<List<HistoryWithRelations>>

    suspend fun getLastHistory(): HistoryWithRelations?

    suspend fun getTotalReadDuration(): Long

    suspend fun getReadingSessions(): List<ReadingSession>

    suspend fun getTitleEngagement(): List<TitleEngagement>

    suspend fun insertReadingSession(
        mangaId: Long,
        chapterId: Long,
        startedAt: Long,
        endedAt: Long,
        durationMs: Long,
        visitId: Long,
    )

    suspend fun startReadingSession(mangaId: Long, chapterId: Long, startedAt: Long, visitId: Long)

    suspend fun checkpointReadingSession(
        mangaId: Long,
        chapterId: Long,
        startedAt: Long,
        endedAt: Long,
        durationMs: Long,
        visitId: Long,
    )

    suspend fun finishReadingSession(
        mangaId: Long,
        chapterId: Long,
        startedAt: Long,
        endedAt: Long,
        durationMs: Long,
        visitId: Long,
    )

    suspend fun finalizeInterruptedReadingSessions()

    suspend fun getHistoryByMangaId(mangaId: Long): List<History>

    suspend fun getHistoryByMangaIds(mangaIds: List<Long>): Map<Long, List<History>>

    suspend fun resetHistory(historyId: Long)

    suspend fun resetHistoryByMangaId(mangaId: Long)

    suspend fun deleteAllHistory(): Boolean

    suspend fun deleteResetHistory()

    suspend fun upsertHistory(historyUpdate: HistoryUpdate)
}
