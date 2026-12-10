package com.ryko.app.data.manga.extension

import com.ryko.app.data.manga.MangaExtensionCatalogEntryEntity
import com.ryko.app.data.manga.MangaExtensionRepositoryEntity
import com.ryko.app.data.manga.MangaSourceEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExtensionSourceEligibilityTest {
    private val fingerprint = "a".repeat(64)

    private val source = MangaSourceEntity(
        id = "org.example.safe:42",
        packageName = "org.example.safe",
        repositoryId = "trusted-repo",
        sourceKey = "42",
        name = "Example",
        language = "en",
        versionName = "1.6.0",
        isInstalled = true,
        isEnabled = true,
        isNsfw = false
    )

    private val repository = MangaExtensionRepositoryEntity(
        id = "trusted-repo",
        name = "Trusted",
        url = "https://example.org/repo",
        signingKeyFingerprint = fingerprint,
        enabled = true,
        isTrusted = true
    )

    private val catalogue = MangaExtensionCatalogEntryEntity(
        repositoryId = "trusted-repo",
        packageName = "org.example.safe",
        name = "Example",
        extensionLib = "1.6",
        versionName = "1.6.0",
        versionCode = 10L,
        apkUrl = "https://example.org/example.apk",
        explicitlySafe = true
    )

    @Test
    fun acceptsOnlyMatchingInstalledSafeSource() {
        assertEquals(
            ExtensionSourceKey("org.example.safe", 42L),
            ExtensionSourceEligibility.requireUsable(source, repository, catalogue)
        )
    }

    @Test
    fun rejectsSourceNotLoadedByRuntime() {
        val result = runCatching {
            ExtensionSourceEligibility.requireUsable(source.copy(isInstalled = false), repository, catalogue)
        }
        assertTrue(result.isFailure)
    }

    @Test
    fun rejectsPendingRepositoryKeyRotation() {
        val result = runCatching {
            ExtensionSourceEligibility.requireUsable(
                source,
                repository.copy(pendingSigningKeyFingerprint = "b".repeat(64), isTrusted = false),
                catalogue
            )
        }
        assertTrue(result.isFailure)
    }

    @Test
    fun rejectsRemovedOrNonSafeCatalogueEntry() {
        assertTrue(runCatching {
            ExtensionSourceEligibility.requireUsable(source, repository, null)
        }.isFailure)
        assertTrue(runCatching {
            ExtensionSourceEligibility.requireUsable(source, repository, catalogue.copy(explicitlySafe = false))
        }.isFailure)
    }

    @Test
    fun rejectsUnsupportedYokaiApiVersion() {
        assertTrue(runCatching {
            ExtensionSourceEligibility.requireUsable(
                source,
                repository,
                catalogue.copy(extensionLib = "1.2")
            )
        }.isFailure)
    }

    @Test
    fun rejectsSourceIdentityMismatch() {
        assertTrue(runCatching {
            ExtensionSourceEligibility.requireUsable(
                source.copy(sourceKey = "43"),
                repository,
                catalogue
            )
        }.isFailure)
    }
}
