package com.ryko.app.data.manga.extension

import com.ryko.app.data.manga.MangaDao
import java.io.File

/**
 * Produces a fully checked candidate for the pinned Yōkai loader.
 *
 * This is a pre-load authorization gate only. Returning a candidate does not mean its
 * classes were loaded, and callers must not set MangaSourceEntity.isInstalled until
 * the actual Yōkai runtime reports a successful load.
 */
data class YokaiRuntimeLoadCandidate(
    val packageName: String,
    val archive: File,
    val expected: ExpectedExtensionApk,
    val inspected: InspectedExtensionApk,
)

class YokaiRuntimeLoadGate(
    private val dao: MangaDao,
    private val privateStore: YokaiPrivateExtensionStore,
    private val inspector: ExtensionApkInspector,
) {
    suspend fun authorize(sourceId: String): YokaiRuntimeLoadCandidate {
        val source = dao.getSource(sourceId)
            ?: throw IllegalStateException("This source is no longer available.")
        require(source.isEnabled) { "This source is disabled." }
        require(!source.isNsfw) { "This source is blocked by the SAFE-content policy." }

        val key = ExtensionSourceKey.parse(source.id)
            ?: throw SecurityException("The source identifier is invalid.")
        require(
            YokaiSourceApiCompatibility.matchesSourceIdentity(
                sourceId = source.id,
                packageName = source.packageName,
                sourceKey = source.sourceKey,
            )
        ) { "The source identifier does not match its stored extension identity." }

        val repositoryId = source.repositoryId
            ?: throw SecurityException("This extension is not linked to a trusted repository.")
        val repository = dao.getExtensionRepository(repositoryId)
            ?: throw SecurityException("The extension repository is unavailable.")
        require(repository.enabled && repository.isTrusted &&
            repository.pendingSigningKeyFingerprint == null
        ) { "The extension repository is disabled, untrusted, or awaiting key review." }

        val fingerprint = repository.signingKeyFingerprint
            ?.filterNot { it == ':' || it == ' ' }
            ?.lowercase()
            ?.takeIf { it.matches(Regex("^[0-9a-f]{64}$")) }
            ?: throw SecurityException("The repository signing fingerprint is invalid.")

        val entry = dao.getExtensionCatalogEntry(repositoryId, key.packageName)
            ?: throw SecurityException("The extension is no longer in the trusted catalogue.")
        require(entry.explicitlySafe) {
            "Only extensions explicitly marked SAFE can be loaded."
        }
        require(YokaiSourceApiCompatibility.supports(entry.extensionLib)) {
            "This extension uses an unsupported Yōkai API version."
        }

        val archive = privateStore.find(key.packageName)
            ?: throw IllegalStateException("The verified private extension archive is missing.")
        val inspected = inspector.inspect(archive)
            ?: throw SecurityException("The extension archive could not be inspected.")

        val expected = ExpectedExtensionApk(
            packageName = entry.packageName,
            versionCode = entry.versionCode,
            extensionLib = entry.extensionLib,
            repositorySigningFingerprint = fingerprint,
            explicitlySafe = entry.explicitlySafe,
        )
        when (val result = ExtensionApkVerifier.verify(inspected, expected)) {
            is ExtensionApkVerification.Accepted -> Unit
            is ExtensionApkVerification.Rejected -> throw SecurityException(result.reason)
        }
        require(inspected.versionName == entry.versionName) {
            "The extension version name does not match the trusted catalogue."
        }

        return YokaiRuntimeLoadCandidate(
            packageName = key.packageName,
            archive = archive,
            expected = expected,
            inspected = inspected,
        )
    }

    private fun String.isSupportedYokaiApi(): Boolean {
        val match = Regex("""^([0-9]+)\.([0-9]+)(?:\.[0-9]+)?$""").matchEntire(trim()
        ) ?: return false
        val major = match.groupValues[1].toIntOrNull() ?: return false
        val minor = match.groupValues[2].toIntOrNull() ?: return false
        return major == 1 && minor in 3..6
    }
}
