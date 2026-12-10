package com.ryko.app.data.manga.extension

import com.ryko.app.data.manga.MangaExtensionCatalogEntryEntity
import com.ryko.app.data.manga.MangaExtensionRepositoryEntity
import com.ryko.app.data.manga.MangaSourceEntity

/**
 * Final database-backed eligibility gate before a Yōkai source runtime call.
 * APK metadata verification alone never makes a source usable.
 */
internal object ExtensionSourceEligibility {
    fun requireUsable(
        source: MangaSourceEntity,
        repository: MangaExtensionRepositoryEntity?,
        catalogueEntry: MangaExtensionCatalogEntryEntity?
    ): ExtensionSourceKey {
        require(source.isInstalled) {
            "Install and verify this extension before using its sources."
        }
        require(source.isEnabled && !source.isNsfw) {
            "This source is disabled or is not allowed in this safe-content build."
        }

        val key = ExtensionSourceKey.parse(source.id)
            ?: throw IllegalStateException("The source identifier is invalid.")
        require(
            YokaiSourceApiCompatibility.matchesSourceIdentity(
                sourceId = source.id,
                packageName = source.packageName,
                sourceKey = source.sourceKey,
            )
        ) {
            "The source identifier does not match its stored extension identity."
        }

        require(repository != null && source.repositoryId == repository.id) {
            "This source is not linked to an available trusted repository."
        }
        require(
            repository.enabled &&
                repository.isTrusted &&
                repository.pendingSigningKeyFingerprint == null &&
                repository.signingKeyFingerprint.isValidSha256Fingerprint()
        ) {
            "Enable and trust this source repository's current signing key before using it."
        }

        require(
            catalogueEntry != null &&
                catalogueEntry.repositoryId == repository.id &&
                catalogueEntry.packageName == key.packageName
        ) {
            "This extension is no longer present in the trusted repository catalogue."
        }
        require(catalogueEntry.explicitlySafe) {
            "This extension is not explicitly marked SAFE in the trusted repository catalogue."
        }
        require(YokaiSourceApiCompatibility.supports(catalogueEntry.extensionLib)) {
            "This extension uses an unsupported Yōkai source API version."
        }
        return key
    }

    private fun String?.isValidSha256Fingerprint(): Boolean {
        val normalized = this
            ?.filterNot { it == ':' || it == ' ' }
            ?.lowercase()
            ?: return false
        return normalized.matches(Regex("^[0-9a-f]{64}$"))
    }

    private fun String.isSupportedYokaiApi(): Boolean {
        val match = Regex("""^(\d+)\.(\d+)(?:\.\d+)?$""").matchEntire(trim()) ?: return false
        val major = match.groupValues[1].toIntOrNull() ?: return false
        val minor = match.groupValues[2].toIntOrNull() ?: return false
        return major == 1 && minor in 3..6
    }
}
