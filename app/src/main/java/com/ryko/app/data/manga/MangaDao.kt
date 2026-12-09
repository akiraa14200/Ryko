package com.ryko.app.data.manga

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface MangaDao {
    @Upsert
    suspend fun upsertMangaRow(manga: MangaEntity)

    /**
     * Source identity is (source, URL), not the generated local row ID.
     * Reuse the existing ID so refreshing a catalogue record cannot duplicate it.
     */
    @Transaction
    suspend fun saveManga(manga: MangaEntity) {
        val existing = getManga(manga.sourceId, manga.url)
        upsertMangaRow(manga.copy(id = existing?.id ?: manga.id))
    }

    @Transaction
    suspend fun saveMangas(manga: List<MangaEntity>) {
        manga.forEach { saveManga(it) }
    }

    @Query("SELECT * FROM mangas WHERE _id = :mangaId LIMIT 1")
    suspend fun getManga(mangaId: Long): MangaEntity?

    @Query("SELECT * FROM mangas WHERE source = :sourceId AND url = :url LIMIT 1")
    suspend fun getManga(sourceId: Long, url: String): MangaEntity?

    @Query("SELECT * FROM mangas WHERE favorite = 1 ORDER BY title COLLATE NOCASE")
    fun observeLibrary(): Flow<List<MangaEntity>>

    @Query("SELECT * FROM mangas ORDER BY title COLLATE NOCASE")
    fun observeAllManga(): Flow<List<MangaEntity>>

    @Query("DELETE FROM mangas WHERE _id = :mangaId")
    suspend fun deleteManga(mangaId: Long)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertChapter(chapter: ChapterEntity): Long

    @Query("SELECT * FROM chapters WHERE manga_id = :mangaId AND url = :url LIMIT 1")
    suspend fun getChapter(mangaId: Long, url: String): ChapterEntity?

    @Query("""
        UPDATE chapters SET
            name = :name,
            scanlator = :scanlator,
            chapter_number = :chapterNumber,
            source_order = :sourceOrder,
            date_upload = :dateUpload,
            memo = :memo
        WHERE _id = :chapterId
    """)
    suspend fun updateChapterMetadata(
        chapterId: Long,
        name: String,
        scanlator: String?,
        chapterNumber: Float,
        sourceOrder: Int,
        dateUpload: Long,
        memo: String,
    )

    /**
     * Refresh source metadata while retaining the existing read, bookmark and
     * page-progress columns for chapters that have already been read.
     */
    @Transaction
    suspend fun refreshChapters(chapters: List<ChapterEntity>) {
        chapters.forEach { incoming ->
            val existing = getChapter(incoming.mangaId, incoming.url)
            if (existing == null) {
                insertChapter(incoming)
            } else {
                updateChapterMetadata(
                    chapterId = existing.id,
                    name = incoming.name,
                    scanlator = incoming.scanlator,
                    chapterNumber = incoming.chapterNumber,
                    sourceOrder = incoming.sourceOrder,
                    dateUpload = incoming.dateUpload,
                    memo = incoming.memo,
                )
            }
        }
    }

    @Query("SELECT * FROM chapters WHERE _id = :chapterId LIMIT 1")
    suspend fun getChapter(chapterId: Long): ChapterEntity?

    @Query("SELECT * FROM chapters WHERE manga_id = :mangaId ORDER BY source_order DESC")
    fun observeChapters(mangaId: Long): Flow<List<ChapterEntity>>

    @Query("UPDATE chapters SET read = :read, last_page_read = :lastPageRead, pages_left = :pagesLeft WHERE _id = :chapterId")
    suspend fun updateChapterProgress(
        chapterId: Long,
        read: Boolean,
        lastPageRead: Int,
        pagesLeft: Int,
    )

    @Query("UPDATE chapters SET bookmark = :bookmarked WHERE _id = :chapterId")
    suspend fun setChapterBookmarked(chapterId: Long, bookmarked: Boolean)

    @Query("DELETE FROM chapters WHERE manga_id = :mangaId")
    suspend fun deleteChaptersForManga(mangaId: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveHistory(history: MangaHistoryEntity)

    @Query("SELECT * FROM history WHERE history_chapter_id = :chapterId LIMIT 1")
    suspend fun getHistory(chapterId: Long): MangaHistoryEntity?

    @Query("SELECT history.* FROM history INNER JOIN chapters ON chapters._id = history.history_chapter_id WHERE chapters.manga_id = :mangaId ORDER BY history_last_read DESC")
    fun observeHistory(mangaId: Long): Flow<List<MangaHistoryEntity>>

    @Query("DELETE FROM history")
    suspend fun clearHistory()

    @Upsert
    suspend fun upsertCategory(category: MangaCategoryEntity)

    @Query("SELECT * FROM categories ORDER BY sort ASC")
    fun observeCategories(): Flow<List<MangaCategoryEntity>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addMangaToCategory(crossRef: MangaCategoryCrossRef)

    @Query("DELETE FROM mangas_categories WHERE manga_id = :mangaId")
    suspend fun clearMangaCategories(mangaId: Long)

    @Query("SELECT categories.* FROM categories INNER JOIN mangas_categories ON categories._id = mangas_categories.category_id WHERE mangas_categories.manga_id = :mangaId ORDER BY categories.sort ASC")
    fun observeCategoriesForManga(mangaId: Long): Flow<List<MangaCategoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveExtensionRepo(repo: ExtensionRepoEntity)

    @Query("SELECT * FROM extension_repos ORDER BY name COLLATE NOCASE")
    fun observeExtensionRepos(): Flow<List<ExtensionRepoEntity>>

    @Query("DELETE FROM extension_repos WHERE base_url = :baseUrl")
    suspend fun deleteExtensionRepo(baseUrl: String)

    @Upsert
    suspend fun upsertAniListTracking(tracking: AniListMangaTrackingEntity)

    @Query("SELECT * FROM anilist_manga_tracking WHERE manga_id = :mangaId LIMIT 1")
    suspend fun getAniListTracking(mangaId: Long): AniListMangaTrackingEntity?

    @Query("SELECT * FROM anilist_manga_tracking WHERE aniListMediaId = :mediaId")
    suspend fun getAniListTrackingForMedia(mediaId: Int): List<AniListMangaTrackingEntity>

    @Query("DELETE FROM anilist_manga_tracking WHERE manga_id = :mangaId")
    suspend fun removeAniListTracking(mangaId: Long)
}
