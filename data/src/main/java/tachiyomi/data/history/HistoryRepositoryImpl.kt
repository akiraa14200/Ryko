package tachiyomi.data.history

import app.cash.sqldelight.async.coroutines.awaitAsList
import app.cash.sqldelight.async.coroutines.awaitAsOne
import app.cash.sqldelight.async.coroutines.awaitAsOneOrNull
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.flow.Flow
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import tachiyomi.data.Database
import tachiyomi.data.subscribeToList
import tachiyomi.domain.history.model.History
import tachiyomi.domain.history.model.HistoryUpdate
import tachiyomi.domain.history.model.HistoryWithRelations
import tachiyomi.domain.history.model.ReadingSession
import tachiyomi.domain.history.model.TitleEngagement
import tachiyomi.domain.history.repository.HistoryRepository

@Inject
@SingleIn(AppScope::class)
@ContributesBinding(AppScope::class)
class HistoryRepositoryImpl(
    private val database: Database,
) : HistoryRepository {

    override fun getHistory(query: String): Flow<List<HistoryWithRelations>> {
        return database.historyViewQueries
            .history(query, HistoryMapper::mapHistoryWithRelations)
            .subscribeToList()
    }

    override suspend fun getLastHistory(): HistoryWithRelations? {
        return database.historyViewQueries
            .getLatestHistory(HistoryMapper::mapHistoryWithRelations)
            .awaitAsOneOrNull()
    }

    override suspend fun getTotalReadDuration(): Long {
        return database.historyQueries
            .getReadDuration()
            .awaitAsOne()
    }

    override suspend fun getReadingSessions(): List<ReadingSession> {
        return database.reading_sessionQueries.getReadingSessions { id, mangaId, chapterId, startedAt, endedAt, durationMs, _, visitId ->
            ReadingSession(
                id = id,
                mangaId = mangaId,
                chapterId = chapterId,
                startedAt = kotlin.time.Instant.fromEpochMilliseconds(startedAt),
                endedAt = kotlin.time.Instant.fromEpochMilliseconds(endedAt),
                durationMs = durationMs,
                visitId = visitId,
            )
        }.awaitAsList()
    }

    override suspend fun getTitleEngagement(): List<TitleEngagement> {
        return database.historyQueries.getTitleEngagement { mangaId, title, durationMs, historyChapters, lastReadAt ->
            TitleEngagement(
                mangaId = mangaId,
                title = title,
                durationMs = durationMs,
                historyChapters = historyChapters.toInt(),
                lastReadAt = lastReadAt,
            )
        }.awaitAsList()
    }

    override suspend fun insertReadingSession(
        mangaId: Long,
        chapterId: Long,
        startedAt: Long,
        endedAt: Long,
        durationMs: Long,
        visitId: Long,
    ) {
        if (durationMs <= 0L) return
        database.reading_sessionQueries.insertReadingSession(
            mangaId = mangaId,
            chapterId = chapterId,
            startedAt = startedAt,
            endedAt = endedAt,
            durationMs = durationMs,
            visitId = visitId,
        )
    }

    override suspend fun startReadingSession(mangaId: Long, chapterId: Long, startedAt: Long, visitId: Long) {
        database.reading_sessionQueries.startReadingSession(
            mangaId = mangaId,
            chapterId = chapterId,
            startedAt = startedAt,
            visitId = visitId,
        )
    }

    override suspend fun checkpointReadingSession(
        mangaId: Long,
        chapterId: Long,
        startedAt: Long,
        endedAt: Long,
        durationMs: Long,
        visitId: Long,
    ) {
        database.reading_sessionQueries.checkpointReadingSession(
            mangaId = mangaId,
            chapterId = chapterId,
            startedAt = startedAt,
            endedAt = endedAt,
            durationMs = durationMs,
            visitId = visitId,
        )
    }

    override suspend fun finishReadingSession(
        mangaId: Long,
        chapterId: Long,
        startedAt: Long,
        endedAt: Long,
        durationMs: Long,
        visitId: Long,
    ) {
        database.reading_sessionQueries.finishReadingSession(
            mangaId = mangaId,
            chapterId = chapterId,
            startedAt = startedAt,
            endedAt = endedAt,
            durationMs = durationMs,
            visitId = visitId,
        )
    }

    override suspend fun finalizeInterruptedReadingSessions() {
        database.reading_sessionQueries.finalizeInterruptedReadingSessions()
    }

    override suspend fun getHistoryByMangaId(mangaId: Long): List<History> {
        return database.historyQueries
            .getHistoryByMangaId(mangaId, HistoryMapper::mapHistory)
            .awaitAsList()
    }

    override suspend fun getHistoryByMangaIds(mangaIds: List<Long>): Map<Long, List<History>> {
        return database.historyQueries
            .getHistoryByMangaIds(mangaIds) { mangaId, id, chapterId, readAt, readDuration ->
                mangaId to HistoryMapper.mapHistory(id, chapterId, readAt, readDuration)
            }
            .awaitAsList()
            .groupBy({ it.first }, { it.second })
    }

    override suspend fun resetHistory(historyId: Long) {
        try {
            database.historyQueries.resetHistoryById(historyId)
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, throwable = e)
        }
    }

    override suspend fun resetHistoryByMangaId(mangaId: Long) {
        try {
            database.historyQueries.resetHistoryByMangaId(mangaId)
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, throwable = e)
        }
    }

    override suspend fun deleteAllHistory(): Boolean {
        return try {
            database.historyQueries.removeAllHistory()
            true
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, throwable = e)
            false
        }
    }

    override suspend fun deleteResetHistory() {
        database.historyQueries.removeResettedHistory()
    }

    override suspend fun upsertHistory(historyUpdate: HistoryUpdate) {
        try {
            database.historyQueries.upsert(
                chapterId = historyUpdate.chapterId,
                readAt = historyUpdate.readAt,
                readDuration = historyUpdate.sessionReadDuration,
            )
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, throwable = e)
        }
    }
}
