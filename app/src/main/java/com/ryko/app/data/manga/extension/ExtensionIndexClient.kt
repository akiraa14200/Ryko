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
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.TimeUnit

/**
 * Read-only Yokai/Mihon repository index client.
 * Supports Keiyoushi's protobuf index.pb and the legacy JSON index.
 * It discovers safe metadata only: no APK is downloaded, installed, or executed.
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
        val protobufUrl = baseUrl.newBuilder().addPathSegment("index.pb").build()
        try {
            parseProtobufIndex(readPayload(protobufUrl), baseUrl)
        } catch (protobufError: Exception) {
            val jsonUrl = baseUrl.newBuilder().addPathSegment("index.min.json").build()
            try {
                parseJsonIndex(readPayload(jsonUrl).toString(Charsets.UTF_8), baseUrl)
            } catch (jsonError: Exception) {
                throw ExtensionIndexException(
                    "Could not read a compatible index.pb or index.min.json from this repository",
                    jsonError,
                )
            }
        }
    }

    private fun readPayload(url: HttpUrl): ByteArray {
        val request = Request.Builder().url(url).header("Accept", "application/octet-stream, application/json").get().build()
        return httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw ExtensionIndexException("Repository returned HTTP ${response.code}")
            val body = response.body ?: throw ExtensionIndexException("Repository returned an empty response")
            if (body.contentLength() > MAX_INDEX_BYTES) throw ExtensionIndexException("Repository index is too large")
            body.byteStream().use { input ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(8 * 1024)
                var total = 0
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    if (total > MAX_INDEX_BYTES) throw ExtensionIndexException("Repository index is too large")
                    output.write(buffer, 0, count)
                }
                output.toByteArray()
            }
        }
    }

    private fun validateRepositoryUrl(raw: String): HttpUrl {
        val parsed = raw.trim().toHttpUrlOrNull()
            ?: throw ExtensionIndexException("Repository URL is invalid")
        if (parsed.scheme != "https" || parsed.username.isNotEmpty() || parsed.password.isNotEmpty() ||
            parsed.query != null || parsed.fragment != null
        ) throw ExtensionIndexException("Extension repositories must use a clean HTTPS URL")
        val last = parsed.pathSegments.lastOrNull().orEmpty()
        return if (last.equals("index.pb", true) || last.equals("index.min.json", true) || last.equals("index.json", true)) {
            parsed.newBuilder().removePathSegment(parsed.pathSize - 1).build()
        } else parsed
    }

    private fun parseJsonIndex(json: String, baseUrl: HttpUrl): List<AvailableExtension> {
        val array = try { JSONArray(json) } catch (error: JSONException) {
            throw ExtensionIndexException("Repository index is not valid JSON", error)
        }
        if (array.length() > MAX_EXTENSIONS) throw ExtensionIndexException("Repository contains too many extension entries")
        val result = LinkedHashMap<String, AvailableExtension>()
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: continue
            try {
                val name = item.requiredString("name")
                val packageName = item.requiredString("pkg")
                if (!PACKAGE_NAME.matches(packageName)) continue
                val versionName = item.requiredString("version")
                val versionCode = item.optLong("code", -1L)
                val libVersion = parseLibraryVersion(versionName, "")
                if (versionCode <= 0 || libVersion !in MIN_LIBRARY_VERSION..MAX_LIBRARY_VERSION) continue
                if (item.optInt("nsfw", 0) == 1) continue
                val apkName = item.requiredString("apk")
                if (apkName.isBlank() || apkName.contains('/') || apkName.contains('\\') || apkName.contains("..")) continue
                val sources = parseJsonSources(item.optJSONArray("sources"))
                val apkUrl = baseUrl.newBuilder().addPathSegment("apk").addPathSegment(apkName).build().toString()
                result[packageName] = AvailableExtension(name, packageName, versionName, versionCode, libVersion,
                    sources.map { it.language }.distinct().singleOrNull() ?: "all", apkName, apkUrl, sources)
            } catch (_: IllegalArgumentException) { } catch (_: JSONException) { }
        }
        return result.values.toList()
    }

    private fun parseProtobufIndex(bytes: ByteArray, baseUrl: HttpUrl): List<AvailableExtension> {
        val top = ProtoReader(bytes)
        var extensionList: ByteArray? = null
        while (top.hasNext()) {
            val tag = top.readTag()
            when (tag.first) {
                101 -> if (tag.second == 2) extensionList = top.readBytes() else top.skip(tag.second)
                else -> top.skip(tag.second)
            }
        }
        val listBytes = extensionList ?: throw ExtensionIndexException("Protobuf index has no embedded extension list")
        val listReader = ProtoReader(listBytes)
        val result = LinkedHashMap<String, AvailableExtension>()
        while (listReader.hasNext()) {
            val tag = listReader.readTag()
            if (tag.first != 1 || tag.second != 2) {
                listReader.skip(tag.second)
                continue
            }
            val ext = parseProtobufExtension(listReader.readBytes(), baseUrl) ?: continue
            result[ext.packageName] = ext
            if (result.size > MAX_EXTENSIONS) throw ExtensionIndexException("Repository contains too many extension entries")
        }
        return result.values.toList()
    }

    private fun parseProtobufExtension(bytes: ByteArray, baseUrl: HttpUrl): AvailableExtension? {
        val reader = ProtoReader(bytes)
        var name = ""
        var pkg = ""
        var extensionLib = ""
        var versionName = ""
        var versionCode = 0L
        var contentWarning = 0L
        var apkUrl = ""
        val sources = mutableListOf<AvailableSource>()
        while (reader.hasNext()) {
            val (field, wire) = reader.readTag()
            when (field) {
                1 -> if (wire == 2) name = reader.readString() else reader.skip(wire)
                2 -> if (wire == 2) pkg = reader.readString() else reader.skip(wire)
                3 -> if (wire == 2) apkUrl = parseResources(reader.readBytes()) else reader.skip(wire)
                4 -> if (wire == 2) extensionLib = reader.readString() else reader.skip(wire)
                5 -> if (wire == 0) versionCode = reader.readVarint() else reader.skip(wire)
                6 -> if (wire == 2) versionName = reader.readString() else reader.skip(wire)
                7 -> if (wire == 0) contentWarning = reader.readVarint() else reader.skip(wire)
                8 -> if (wire == 2) {
                    if (sources.size < MAX_SOURCES_PER_EXTENSION) parseProtobufSource(reader.readBytes())?.let(sources::add)
                    else reader.readBytes()
                } else reader.skip(wire)
                else -> reader.skip(wire)
            }
        }
        if (contentWarning >= 2L) return null
        if (!PACKAGE_NAME.matches(pkg) || name.isBlank() || versionName.isBlank() || versionCode <= 0) return null
        val libraryVersion = parseLibraryVersion(versionName, extensionLib)
        if (libraryVersion !in MIN_LIBRARY_VERSION..MAX_LIBRARY_VERSION) return null
        val parsedApk = apkUrl.toHttpUrlOrNull() ?: return null
        if (parsedApk.scheme != "https" || parsedApk.host.isBlank()) return null
        val apkName = parsedApk.pathSegments.lastOrNull().orEmpty()
        if (apkName.isBlank() || apkName.contains("..")) return null
        return AvailableExtension(name, pkg, versionName, versionCode, libraryVersion,
            sources.map { it.language }.distinct().singleOrNull() ?: "all", apkName, parsedApk.toString(), sources)
    }

    private fun parseResources(bytes: ByteArray): String {
        val reader = ProtoReader(bytes)
        var apk = ""
        while (reader.hasNext()) {
            val (field, wire) = reader.readTag()
            if (field == 1 && wire == 2) apk = reader.readString() else reader.skip(wire)
        }
        return apk
    }

    private fun parseProtobufSource(bytes: ByteArray): AvailableSource? {
        val reader = ProtoReader(bytes)
        var id = 0L
        var name = ""
        var language = ""
        var homeUrl = ""
        while (reader.hasNext()) {
            val (field, wire) = reader.readTag()
            when (field) {
                1 -> if (wire == 0) id = reader.readVarint() else reader.skip(wire)
                2 -> if (wire == 2) name = reader.readString() else reader.skip(wire)
                3 -> if (wire == 2) language = reader.readString() else reader.skip(wire)
                4 -> if (wire == 2) homeUrl = reader.readString() else reader.skip(wire)
                else -> reader.skip(wire)
            }
        }
        val url = homeUrl.toHttpUrlOrNull() ?: return null
        if (id <= 0 || name.isBlank() || language.isBlank() || url.scheme != "https") return null
        return AvailableSource(name, id, language, url.toString())
    }

    private fun parseJsonSources(array: JSONArray?): List<AvailableSource> {
        if (array == null || array.length() > MAX_SOURCES_PER_EXTENSION) return emptyList()
        return buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val sourceName = item.optString("name").trim()
                val language = item.optString("lang").trim()
                val id = item.optLong("id", -1L)
                val homeUrl = item.optString("baseUrl").toHttpUrlOrNull()
                if (sourceName.isNotBlank() && language.isNotBlank() && id > 0 && homeUrl?.scheme == "https") {
                    add(AvailableSource(sourceName, id, language, homeUrl.toString()))
                }
            }
        }
    }

    private fun parseLibraryVersion(versionName: String, extensionLib: String): Double {
        val candidate = extensionLib.ifBlank { versionName.substringBeforeLast('.', "") }
        return candidate.toDoubleOrNull() ?: candidate.split('.').take(2).joinToString(".").toDoubleOrNull() ?: -1.0
    }

    private fun org.json.JSONObject.requiredString(key: String): String {
        val value = optString(key).trim()
        if (value.isEmpty() || value == "null") throw IllegalArgumentException("Missing $key")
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

    data class AvailableSource(val name: String, val id: Long, val language: String, val baseUrl: String)

    class ExtensionIndexException(message: String, cause: Throwable? = null) : IOException(message, cause)

    private class ProtoReader(private val data: ByteArray) {
        private var position = 0
        fun hasNext() = position < data.size
        fun readTag(): Pair<Int, Int> {
            val tag = readVarint()
            if (tag == 0L) throw ExtensionIndexException("Malformed protobuf index tag")
            return (tag ushr 3).toInt() to (tag and 7L).toInt()
        }
        fun readVarint(): Long {
            var result = 0L
            var shift = 0
            while (shift < 64) {
                if (position >= data.size) throw ExtensionIndexException("Truncated protobuf index")
                val b = data[position++].toInt() and 0xff
                result = result or ((b and 0x7f).toLong() shl shift)
                if (b and 0x80 == 0) return result
                shift += 7
            }
            throw ExtensionIndexException("Invalid protobuf varint")
        }
        fun readBytes(): ByteArray {
            val length = readVarint()
            if (length < 0 || length > data.size - position) throw ExtensionIndexException("Invalid protobuf field length")
            val start = position
            position += length.toInt()
            return data.copyOfRange(start, position)
        }
        fun readString() = readBytes().toString(Charsets.UTF_8)
        fun skip(wireType: Int) {
            when (wireType) {
                0 -> readVarint()
                1 -> advance(8)
                2 -> {
                    val length = readVarint()
                    if (length < 0) throw ExtensionIndexException("Invalid protobuf field length")
                    advance(length.toInt())
                }
                5 -> advance(4)
                else -> throw ExtensionIndexException("Unsupported protobuf wire type")
            }
        }
        private fun advance(count: Int) {
            if (count < 0 || count > data.size - position) throw ExtensionIndexException("Truncated protobuf index")
            position += count
        }
    }

    private companion object {
        const val MAX_INDEX_BYTES = 8 * 1024 * 1024
        const val MAX_EXTENSIONS = 2_000
        const val MAX_SOURCES_PER_EXTENSION = 100
        const val MIN_LIBRARY_VERSION = 1.3
        const val MAX_LIBRARY_VERSION = 1.6
        val PACKAGE_NAME = Regex("[A-Za-z_][A-Za-z0-9_]*(\\.[A-Za-z_][A-Za-z0-9_]*)+")
    }
}
