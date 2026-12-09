package com.ryko.app.data.manga.extension

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Reads Yokai repo.json metadata over HTTPS; it does not install or run APKs. */
class ExtensionRepoClient(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .callTimeout(20, TimeUnit.SECONDS)
        .build(),
) {
    suspend fun fetchDetails(rawBaseUrl: String): RepoDetails = withContext(Dispatchers.IO) {
        val base = rawBaseUrl.trim().trimEnd('/').toHttpUrlOrNull()
            ?: throw RepoException("Repository URL is invalid")
        if (base.scheme != "https" || base.username.isNotEmpty() || base.password.isNotEmpty() ||
            base.query != null || base.fragment != null
        ) throw RepoException("Repositories must use a clean HTTPS URL")

        val metadataUrl = base.newBuilder().addPathSegment("repo.json").build()
        val request = Request.Builder().url(metadataUrl).header("Accept", "application/json").build()
        val payload = client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw RepoException("Repository returned HTTP ${response.code}")
            val body = response.body ?: throw RepoException("Repository returned an empty response")
            if (body.contentLength() > 64 * 1024) throw RepoException("Repository metadata is too large")
            body.string().also { if (it.length > 64 * 1024) throw RepoException("Repository metadata is too large") }
        }
        val root = try { JSONObject(payload) } catch (error: Exception) {
            throw RepoException("Repository metadata is not valid JSON", error)
        }
        val meta = root.optJSONObject("meta") ?: throw RepoException("Repository metadata is missing its meta object")
        val name = meta.optString("name").trim()
        val website = meta.optString("website").trim()
        val fingerprint = meta.optString("signingKeyFingerprint").trim()
        if (name.isBlank() || website.isBlank() || fingerprint.isBlank()) {
            throw RepoException("Repository metadata is missing its name, website, or signing-key fingerprint")
        }
        RepoDetails(base.toString().trimEnd('/'), name,
            meta.optString("shortName").takeIf { it.isNotBlank() && it != "null" },
            website, fingerprint)
    }

    data class RepoDetails(
        val baseUrl: String,
        val name: String,
        val shortName: String?,
        val website: String,
        val signingKeyFingerprint: String,
    )

    class RepoException(message: String, cause: Throwable? = null) : IOException(message, cause)
}
