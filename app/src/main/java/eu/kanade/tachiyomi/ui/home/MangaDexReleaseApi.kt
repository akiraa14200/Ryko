package eu.kanade.tachiyomi.ui.home

import android.content.Context
import java.text.Normalizer
import java.time.Instant
import java.time.OffsetDateTime
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mihon.app.di.appGraph
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request

/**
 * Read-only MangaDex adapter for the Manga Airing Today discovery feature.
 *
 * No translated-language filter is applied: every language returned by MangaDex is retained.
 * Content is restricted to the safe rating at the API boundary.
 */
internal class MangaDexReleaseApi(private val context: Context) {

    private val json = Json { ignoreUnknownKeys = true }

    suspend fun findExactTitleMatch(title: String): MangaDexTitleMatch? = withContext(Dispatchers.IO) {
        val normalizedQuery = normalizeTitle(title)
        if (normalizedQuery.isBlank()) return@withContext null

        val url = "$BASE_URL/manga".toHttpUrl().newBuilder()
            .addQueryParameter("title", title)
            .addQueryParameter("limit", "10")
            .addQueryParameter("contentRating[]", SAFE_RATING)
            .addQueryParameter("order[relevance]", "desc")
            .build()

        val root = getJson(url.toString()).jsonObject
        root["data"].asArray().mapNotNull { item ->
            val obj = item.jsonObjectOrNull() ?: return@mapNotNull null
            val attributes = obj["attributes"].jsonObjectOrNull() ?: return@mapNotNull null
            val titles = buildList {
                attributes["title"].jsonObjectOrNull()?.values?.forEach { add(it.stringOrNull().orEmpty()) }
                attributes["altTitles"].asArray().forEach { alias ->
                    alias.jsonObjectOrNull()?.values?.forEach { add(it.stringOrNull().orEmpty()) }
                }
            }.filter(String::isNotBlank)

            if (titles.none { normalizeTitle(it) == normalizedQuery }) return@mapNotNull null
            MangaDexTitleMatch(
                id = obj["id"].stringOrNull() ?: return@mapNotNull null,
                displayTitle = titles.firstOrNull { it.equals(title, ignoreCase = true) }
                    ?: titles.first(),
            )
        }.firstOrNull()
    }

    suspend fun getRecentChapters(mangaId: String, limit: Int = 30): List<MangaDexChapter> =
        withContext(Dispatchers.IO) {
            require(limit in 1..100) { "Chapter page size must be between 1 and 100." }

            val url = "$BASE_URL/manga/$mangaId/feed".toHttpUrl().newBuilder()
                .addQueryParameter("limit", limit.toString())
                .addQueryParameter("contentRating[]", SAFE_RATING)
                .addQueryParameter("order[readableAt]", "desc")
                .addQueryParameter("includes[]", "scanlation_group")
                .build()

            getJson(url.toString()).jsonObject["data"].asArray().mapNotNull { item ->
                val obj = item.jsonObjectOrNull() ?: return@mapNotNull null
                val attributes = obj["attributes"].jsonObjectOrNull() ?: return@mapNotNull null
                val readableAt = attributes["readableAt"].stringOrNull()?.toEpochSeconds()
                val publishAt = attributes["publishAt"].stringOrNull()?.toEpochSeconds()
                val createdAt = attributes["createdAt"].stringOrNull()?.toEpochSeconds()
                val releaseTimestamp = readableAt ?: publishAt ?: createdAt
                val timestampSource = when {
                    readableAt != null -> MangaDexTimestampSource.READABLE
                    publishAt != null -> MangaDexTimestampSource.PUBLISHED
                    createdAt != null -> MangaDexTimestampSource.UPLOADED
                    else -> null
                }

                MangaDexChapter(
                    id = obj["id"].stringOrNull() ?: return@mapNotNull null,
                    chapter = attributes["chapter"].stringOrNull(),
                    volume = attributes["volume"].stringOrNull(),
                    title = attributes["title"].stringOrNull(),
                    language = attributes["translatedLanguage"].stringOrNull().orEmpty(),
                    releaseAtEpochSeconds = releaseTimestamp,
                    timestampSource = timestampSource,
                    uploadedAtEpochSeconds = createdAt,
                    scanlationGroup = obj["relationships"].asArray().firstNotNullOfOrNull { relation ->
                        val relationObject = relation.jsonObjectOrNull() ?: return@firstNotNullOfOrNull null
                        if (relationObject["type"].stringOrNull() != "scanlation_group") return@firstNotNullOfOrNull null
                        relationObject["attributes"].jsonObjectOrNull()?.get("name").stringOrNull()
                    },
                )
            }
        }

    private suspend fun getJson(url: String): JsonElement {
        val client = context.appGraph.networkHelper.client
        var lastError: Exception? = null

        repeat(MAX_ATTEMPTS) { attempt ->
            val request = Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .header("User-Agent", USER_AGENT)
                .get()
                .build()

            val response = client.newCall(request).execute()
            val body = response.use { result ->
                val text = result.body?.string().orEmpty()
                if (result.isSuccessful) return json.parseToJsonElement(text)

                if (result.code == 429 && attempt < MAX_ATTEMPTS - 1) {
                    val retryAfter = result.header("Retry-After")?.toLongOrNull() ?: (attempt + 1L) * 2L
                    lastError = IllegalStateException("MangaDex rate limit reached.")
                    delay(retryAfter.coerceIn(1L, 30L) * 1_000L)
                    null
                } else {
                    throw IllegalStateException("MangaDex request failed (${result.code}).")
                }
            }
            if (body != null) return body
        }

        throw lastError ?: IllegalStateException("MangaDex request failed.")
    }

    private fun normalizeTitle(value: String): String =
        Normalizer.normalize(value, Normalizer.Form.NFKC)
            .lowercase(Locale.ROOT)
            .filter(Char::isLetterOrDigit)

    private fun String.toEpochSeconds(): Long? =
        runCatching { OffsetDateTime.parse(this).toInstant().epochSecond }
            .recoverCatching { Instant.parse(this).epochSecond }
            .getOrNull()

    private fun JsonElement?.jsonObjectOrNull(): JsonObject? =
        runCatching { this?.jsonObject }.getOrNull()

    private fun JsonElement?.asArray(): JsonArray =
        this?.let { element -> runCatching { element.jsonArray }.getOrNull() } ?: JsonArray(emptyList())

    private fun JsonElement?.stringOrNull(): String? =
        runCatching { this?.jsonPrimitive?.contentOrNull }.getOrNull()

    companion object {
        private const val BASE_URL = "https://api.mangadex.org"
        private const val SAFE_RATING = "safe"
        private const val USER_AGENT = "Ryko/0.21.3 (Android)"
        private const val MAX_ATTEMPTS = 3
    }
}

internal data class MangaDexTitleMatch(
    val id: String,
    val displayTitle: String,
)

internal data class MangaDexChapter(
    val id: String,
    val chapter: String?,
    val volume: String?,
    val title: String?,
    val language: String,
    /** Best available reader-facing timestamp; its provenance is always retained below. */
    val releaseAtEpochSeconds: Long?,
    val timestampSource: MangaDexTimestampSource?,
    /** Upload time is separate and must never be presented as an official publication time. */
    val uploadedAtEpochSeconds: Long?,
    val scanlationGroup: String?,
)

internal enum class MangaDexTimestampSource {
    READABLE,
    PUBLISHED,
    UPLOADED,
}
