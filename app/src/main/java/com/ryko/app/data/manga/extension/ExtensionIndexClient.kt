package com.ryko.app.data.manga.extension

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import org.json.JSONException
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Read-only extension repository index client.
 *
 * This stage deliberately discovers metadata only. It does not download APKs,
 * install packages, load extension classes, or trust repository signing keys.
 * Those operations require a separate, explicit trust and compatibility layer.
 */
class ExtensionIndexClient(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        .build(),
) {
    suspend fun fetch(repoBaseUrl: String): List<AvailableExtension> = withContext(Dispatchers.IO) {
        val baseUrl = validateRepositoryUrl(repoBaseUrl)
        val indexUrl = baseUrl.newBuilder().addPathSegment("index.min.json").build()
        val request = Request.Builder()
            .url(indexUrl)
            .header("Accept", "application/json")
            .get()
            .build()

        val payload = httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw ExtensionIndexException("Repository returned HTTP ${response.code}")
            }
            val body = response.body ?: throw ExtensionIndexException("Repository returned an empty response")
            if (body.contentLength() > MAX_INDEX_BYTES) {
                throw ExtensionIndexException("Repository index is too large")
            }
            body.byteStream().use { input ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(8 * 1024)
                var total = 0
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    if (total > MAX_INDEX_BYTES) {
                        throw ExtensionIndexException("Repository index is too large")
                    }
                    output.write(buffer, 0, count)
                }
                output.toString(Charsets.UTF_8.name())
            }
        }
        parseIndex(payload, baseUrl)
    }

    private fun validateRepositoryUrl(raw: String): HttpUrl {
        val parsed = raw.trim().trimEnd('/').toHttpUrlOrNull()
            ?: throw ExtensionIndexException("Repository URL is invalid")
        if (parsed.scheme != "https" || parsed.username.isNotEmpty() || parsed.password.isNotEmpty() ||
            parsed.query != null || parsed.fragment != null
        ) {
            throw ExtensionIndexException("Extension repositories must use a clean HTTPS URL")
        }
        return parsed
    }

    private fun parseIndex(json: String, baseUrl: HttpUrl): List<AvailableExtension> {
        val array = try {
            JSONArray(json)
        } catch (error: JSONException) {
            throw ExtensionIndexException("Repository index is not valid JSON", error)
        }
        if (array.length() > MAX_EXTENSIONS) {
            throw ExtensionIndexException("Repository contains too many extension entries")
        }

        val result = LinkedHashMap<String, AvailableExtension>()
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: continue
            try {
                val name = item.requiredString("name")
                val packageName = item.requiredString("pkg")
                if (!PACKAGE_NAME.matches(packageName)) continue

                val versionName = item.requiredString("version")
                val versionCode = item.optLong("code", -1L)
                val libraryVersion = versionName.substringBeforeLast('.', "").toDoubleOrNull()
                    ?: continue
                if (versionCode <= 0 || libraryVersion !in MIN_LIBRARY_VERSION..MAX_LIBRARY_VERSION) continue

                // Adult/explicit repositories are intentionally excluded from this client.
                if (item.optInt("nsfw", 0) == 1) continue

                val apkName = item.requiredString("apk")
                if (apkName.isBlank() || apkName.contains('/') || apkName.contains('\\') ||
                    apkName == "." || apkName == ".." || apkName.contains("..")
                ) continue
                val apkUrl = baseUrl.newBuilder()
                    .addPathSegment("apk")
                    .addPathSegment(apkName)
                    .build()

                val language = item.optString("lang", "").ifBlank { "all" }
                val sources = parseSources(item.optJSONArray("sources"))
                result[packageName] = AvailableExtension(
                    name = name,
                    packageName = packageName,
                    versionName = versionName,
                    versionCode = versionCode,
                    libraryVersion = libraryVersion,
                    language = language,
                    apkName = apkName,
                    apkUrl = apkUrl.toString(),
                    sources = sources,
                )
            } catch (_: IllegalArgumentException) {
                // Ignore malformed entries without discarding valid entries in the index.
            } catch (_: JSONException) {
                // Ignore malformed entries without discarding valid entries in the index.
            }
        }
        return result.values.toList()
    }

    private fun parseSources(array: JSONArray?): List<AvailableSource> {
        if (array == null) return emptyList()
        if (array.length() > MAX_SOURCES_PER_EXTENSION) return emptyList()
        return buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val sourceName = item.optString("name").trim()
                val language = item.optString("lang").trim()
                val id = item.optLong("id", -1L)
                val homeUrl = item.optString("baseUrl").toHttpUrlOrNull()
                if (sourceName.isBlank() || language.isBlank() || id <= 0 ||
                    homeUrl == null || homeUrl.scheme != "https"
                ) continue
                add(AvailableSource(sourceName, id, language, homeUrl.toString()))
            }
        }
    }

    private fun org.json.JSONObject.requiredString(key: String): String {
        val value = optString(key).trim()
        if (value.isEmpty() || value == "null") {
            throw IllegalArgumentException("Missing $key")
        }
        return value
    }

    data class AvailableExtension(
        val name: String,
        val packageName: String,
        val versionName: String,
        val versionCode: Long,
        val libraryVersion: Double,
        val language: String,
        val apkName: String,
        val apkUrl: String,
        val sources: List<AvailableSource>,
    )

    data class AvailableSource(
        val name: String,
        val id: Long,
        val language: String,
        val baseUrl: String,
    )

    class ExtensionIndexException(
        message: String,
        cause: Throwable? = null,
    ) : IOException(message, cause)

    private companion object {
        const val MAX_INDEX_BYTES = 8 * 1024 * 1024
        const val MAX_EXTENSIONS = 2_000
        const val MAX_SOURCES_PER_EXTENSION = 100
        const val MIN_LIBRARY_VERSION = 1.3
        const val MAX_LIBRARY_VERSION = 1.6
        val PACKAGE_NAME = Regex("[A-Za-z_][A-Za-z0-9_]*(\\.[A-Za-z_][A-Za-z0-9_]*)+")
    }
}
