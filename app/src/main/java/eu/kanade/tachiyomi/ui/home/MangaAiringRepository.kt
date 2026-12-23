package eu.kanade.tachiyomi.ui.home

import android.content.Context
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import mihon.app.di.appGraph
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class MangaAiringEntry(
    val anilistId: Int,
    val title: String,
    val cover: String,
    val chapter: String?,
    val volume: String?,
    val language: String,
    val timestamp: Long?,
    val timestampSource: String?,
    val uploadedAt: Long?,
    val scanlationGroup: String?,
)

internal class MangaAiringRepository(private val context: Context) {
    private val api = MangaDexReleaseApi(context)

    suspend fun load(popularManga: List<MediaCard>): List<MangaAiringEntry> = withContext(Dispatchers.IO) {
        val database = context.appGraph.database.mangadex_releaseQueries
        val now = System.currentTimeMillis() / 1000L
        val refreshInterval = 20L * 60L
        val entries = mutableListOf<MangaAiringEntry>()

        // Keep network work bounded on Home: the first five popular titles are matched per refresh.
        popularManga.take(5).forEach { media ->
            var mapping = database.getMangaDexMapping(media.id.toLong()).executeAsOneOrNull()
            if (mapping == null) {
                val match = runCatching { api.findExactTitleMatch(media.title) }.getOrNull()
                if (match != null) {
                    database.upsertMangaDexMapping(
                        anilistId = media.id.toLong(),
                        mangadexId = match.id,
                        matchedTitle = match.displayTitle,
                        verifiedAt = now,
                        lastRefreshAt = null,
                        refreshAfter = now,
                    )
                    mapping = database.getMangaDexMapping(media.id.toLong()).executeAsOneOrNull()
                }
            }

            val current = mapping ?: return@forEach
            val refreshAfter = current.refresh_after
            if (refreshAfter == null || refreshAfter <= now) {
                val chapters = runCatching { api.getRecentChapters(current.mangadex_id, 30) }.getOrNull()
                if (chapters != null) {
                    chapters.forEach { chapter ->
                        database.upsertMangaDexRelease(
                            chapterId = chapter.id,
                            anilistId = media.id.toLong(),
                            chapterLabel = chapter.chapter,
                            volumeLabel = chapter.volume,
                            chapterTitle = chapter.title,
                            language = chapter.language,
                            releaseAt = chapter.releaseAtEpochSeconds,
                            timestampSource = chapter.timestampSource?.name,
                            uploadedAt = chapter.uploadedAtEpochSeconds,
                            scanlationGroup = chapter.scanlationGroup,
                        )
                    }
                    database.updateMangaDexRefreshTime(
                        lastRefreshAt = now,
                        refreshAfter = now + refreshInterval,
                        anilistId = media.id.toLong(),
                    )
                }
            }

            database.getCachedMangaDexReleases(media.id.toLong(), 30L).executeAsList().forEach { chapter ->
                entries += MangaAiringEntry(
                    anilistId = media.id,
                    title = media.title,
                    cover = media.cover,
                    chapter = chapter.chapter_label,
                    volume = chapter.volume_label,
                    language = chapter.language,
                    timestamp = chapter.release_at,
                    timestampSource = chapter.timestamp_source,
                    uploadedAt = chapter.uploaded_at,
                    scanlationGroup = chapter.scanlation_group,
                )
            }
        }

        val today = LocalDate.now(ZoneId.systemDefault())
        entries
            .distinctBy { it.anilistId to it.language + (it.chapter ?: it.timestamp.toString()) }
            .sortedByDescending { it.timestamp ?: it.uploadedAt ?: 0L }
            .let { sorted ->
                val todays = sorted.filter { entry ->
                    val timestamp = entry.timestamp ?: entry.uploadedAt ?: return@filter false
                    Instant.ofEpochSecond(timestamp).atZone(ZoneId.systemDefault()).toLocalDate() == today
                }
                if (todays.isNotEmpty()) todays else sorted.take(20)
            }
    }
}
