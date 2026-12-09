package com.ryko.app.data.manga

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Local catalogue record. The source + URL pair is the stable identity used by
 * Yokai's source model; AniList IDs are deliberately stored separately.
 */
@Entity(
    tableName = "mangas",
    indices = [
        Index(value = ["source", "url"], unique = true),
        Index(value = ["favorite"]),
        Index(value = ["title"]),
    ],
)
data class MangaEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "_id")
    val id: Long = 0,
    @ColumnInfo(name = "source")
    val sourceId: Long,
    val url: String,
    val artist: String? = null,
    val author: String? = null,
    val description: String? = null,
    val genre: String? = null,
    val title: String,
    val status: Int = 0,
    @ColumnInfo(name = "thumbnail_url")
    val thumbnailUrl: String? = null,
    val favorite: Boolean = false,
    @ColumnInfo(name = "last_update")
    val lastUpdate: Long? = null,
    val initialized: Boolean = false,
    @ColumnInfo(name = "viewer")
    val viewerFlags: Int = 0,
    @ColumnInfo(name = "hide_title")
    val hideTitle: Boolean = false,
    @ColumnInfo(name = "chapter_flags")
    val chapterFlags: Int = 0,
    @ColumnInfo(name = "date_added")
    val dateAdded: Long? = null,
    @ColumnInfo(name = "update_strategy")
    val updateStrategy: Int = 0,
    @ColumnInfo(name = "cover_last_modified")
    val coverLastModified: Long = 0,
    val memo: String = "{}",
)

@Entity(
    tableName = "chapters",
    foreignKeys = [
        ForeignKey(
            entity = MangaEntity::class,
            parentColumns = ["_id"],
            childColumns = ["manga_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["manga_id"]),
        Index(value = ["manga_id", "url"], unique = true),
        Index(value = ["manga_id", "read"]),
    ],
)
data class ChapterEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "_id")
    val id: Long = 0,
    @ColumnInfo(name = "manga_id")
    val mangaId: Long,
    val url: String,
    val name: String,
    val scanlator: String? = null,
    val read: Boolean = false,
    val bookmark: Boolean = false,
    @ColumnInfo(name = "last_page_read")
    val lastPageRead: Int = 0,
    @ColumnInfo(name = "pages_left")
    val pagesLeft: Int = 0,
    @ColumnInfo(name = "chapter_number")
    val chapterNumber: Float = -1f,
    @ColumnInfo(name = "source_order")
    val sourceOrder: Int = 0,
    @ColumnInfo(name = "date_fetch")
    val dateFetch: Long = 0,
    @ColumnInfo(name = "date_upload")
    val dateUpload: Long = 0,
    val memo: String = "{}",
)

@Entity(
    tableName = "history",
    foreignKeys = [
        ForeignKey(
            entity = ChapterEntity::class,
            parentColumns = ["_id"],
            childColumns = ["history_chapter_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["history_chapter_id"], unique = true)],
)
data class MangaHistoryEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "history_id")
    val id: Long = 0,
    @ColumnInfo(name = "history_chapter_id")
    val chapterId: Long,
    @ColumnInfo(name = "history_last_read")
    val lastRead: Long? = null,
    @ColumnInfo(name = "history_time_read")
    val timeRead: Long? = 0,
)

@Entity(tableName = "categories")
data class MangaCategoryEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "_id")
    val id: Long = 0,
    val name: String,
    val sort: Int = 0,
    val flags: Int = 0,
    @ColumnInfo(name = "manga_order")
    val mangaOrder: String = "",
)

@Entity(
    tableName = "mangas_categories",
    primaryKeys = ["manga_id", "category_id"],
    foreignKeys = [
        ForeignKey(
            entity = MangaEntity::class,
            parentColumns = ["_id"],
            childColumns = ["manga_id"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = MangaCategoryEntity::class,
            parentColumns = ["_id"],
            childColumns = ["category_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["category_id"])],
)
data class MangaCategoryCrossRef(
    @ColumnInfo(name = "manga_id")
    val mangaId: Long,
    @ColumnInfo(name = "category_id")
    val categoryId: Long,
)

@Entity(
    tableName = "extension_repos",
    indices = [Index(value = ["signing_key_fingerprint"], unique = true)],
)
data class ExtensionRepoEntity(
    @PrimaryKey
    @ColumnInfo(name = "base_url")
    val baseUrl: String,
    val name: String,
    @ColumnInfo(name = "short_name")
    val shortName: String? = null,
    val website: String,
    @ColumnInfo(name = "signing_key_fingerprint")
    val signingKeyFingerprint: String,
)

@Entity(
    tableName = "anilist_manga_tracking",
    foreignKeys = [
        ForeignKey(
            entity = MangaEntity::class,
            parentColumns = ["_id"],
            childColumns = ["manga_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["aniListMediaId"]),
        Index(value = ["manga_id"], unique = true),
    ],
)
data class AniListMangaTrackingEntity(
    @PrimaryKey
    @ColumnInfo(name = "manga_id")
    val mangaId: Long,
    val aniListMediaId: Int,
    val trackingEnabled: Boolean = true,
    val lastSyncedProgress: Int? = null,
    val lastSyncedAt: Long? = null,
    val lastSyncError: String? = null,
)
