package com.ryko.app.data.manga.extension

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.pm.PackageInfoCompat
import com.ryko.app.data.manga.MangaDao
import java.io.File
import java.security.MessageDigest

data class InstalledMangaExtension(
    val packageName: String,
    val name: String,
    val versionName: String,
    val versionCode: Long,
    val extensionLib: String,
    val lastUpdatedAt: Long,
    val sourceCount: Int,
    val updateAvailable: Boolean,
    val repositoryName: String,
    val verifiedSafe: Boolean,
    val status: String
)

/**
 * Reconciles Android-installed packages and Yōkai private .ext archives with Ryko's
 * explicitly SAFE, trusted repository catalogue. It reads APK metadata only; it never
 * loads classes or executes extension code.
 */
class InstalledExtensionRegistry(
    context: Context,
    private val dao: MangaDao
) {
    private val appContext = context.applicationContext
    private val packageManager = appContext.packageManager

    suspend fun scanAndSync(): List<InstalledMangaExtension> {
        val repositories = dao.getAllExtensionRepositories()
            .filter { it.enabled && it.isTrusted && it.pendingSigningKeyFingerprint == null }
            .associateBy { it.id }
        val catalogue = dao.getAllExtensionCatalogEntries()
            .filter { it.explicitlySafe && it.repositoryId in repositories }
            .groupBy { it.packageName }

        // Private Yōkai archives are not Android-installed packages. Include both
        // inventories and choose a candidate only when its signer matches a trusted
        // SAFE catalogue entry; an untrusted shared package must not mask a verified
        // private archive with the same package name (or vice versa).
        val candidates = (
            queryInstalledPackages() + queryPrivateExtensionArchives()
        ).mapNotNull(::readExtensionPackage).groupBy { it.packageName }

        val discovered = candidates.map { (packageName, packageCandidates) ->
            val matched = packageCandidates
                .sortedByDescending { it.versionCode }
                .firstNotNullOfOrNull { installed ->
                    if (installed.isNsfw || !installed.hasSourceClass || installed.extensionLib == null) {
                        return@firstNotNullOfOrNull null
                    }
                    val entry = catalogue[packageName]?.firstOrNull { candidate ->
                        val repository = repositories[candidate.repositoryId] ?: return@firstOrNull false
                        val expected = normalizeFingerprint(repository.signingKeyFingerprint)
                        expected != null &&
                            installed.signingFingerprints.contains(expected) &&
                            candidate.extensionLib == installed.extensionLib
                    }
                    entry?.let { installed to it }
                }

            val installed = matched?.first
                ?: packageCandidates.maxByOrNull { it.versionCode }!!
            val trustedEntry = matched?.second
            val verified = trustedEntry != null
            val sourceCount = if (verified) {
                dao.getSourcesForRepository(trustedEntry!!.repositoryId)
                    .count { it.packageName == packageName && !it.isNsfw }
            } else 0
            val status = when {
                installed.isNsfw -> "Blocked by SAFE-content policy"
                installed.extensionLib == null || !isSupportedLibrary(installed.extensionLib) ->
                    "Unsupported extension API"
                !installed.hasSourceClass -> "Missing source metadata"
                trustedEntry == null -> "Not matched to a trusted SAFE repository"
                else -> "Verified SAFE archive; runtime not loaded"
            }
            InstalledMangaExtension(
                packageName = packageName,
                name = installed.name,
                versionName = installed.versionName,
                versionCode = installed.versionCode,
                extensionLib = installed.extensionLib ?: "Unknown",
                lastUpdatedAt = installed.lastUpdatedAt,
                sourceCount = sourceCount,
                updateAvailable = trustedEntry != null && installed.versionCode < trustedEntry.versionCode,
                repositoryName = trustedEntry?.let { repositories[it.repositoryId]?.name }.orEmpty(),
                verifiedSafe = verified,
                status = status
            )
        }.sortedWith(compareBy<InstalledMangaExtension> { !it.verifiedSafe }.thenBy { it.name.lowercase() })

        // Metadata/signature verification is not proof that Yōkai successfully loaded
        // the source classes. Keep source operations disabled until the real runtime
        // reports a successful load and its trust checks have completed.
        dao.clearInstalledSourceFlags()
        return discovered
    }

    private fun packageInfoFlags(): Int =
        PackageManager.GET_META_DATA or PackageManager.GET_CONFIGURATIONS or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                PackageManager.GET_SIGNING_CERTIFICATES
            } else {
                @Suppress("DEPRECATION")
                PackageManager.GET_SIGNATURES
            }

    @Suppress("DEPRECATION")
    private fun queryInstalledPackages(): List<PackageInfo> {
        val flags = packageInfoFlags()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packageManager.getInstalledPackages(PackageManager.PackageInfoFlags.of(flags.toLong()))
        } else {
            packageManager.getInstalledPackages(flags)
        }
    }

    @Suppress("DEPRECATION")
    private fun queryPrivateExtensionArchives(): List<PackageInfo> {
        val directory = File(appContext.filesDir, PRIVATE_EXTENSION_DIRECTORY)
        val archives = directory.listFiles()
            ?.filter { it.isFile && it.extension == PRIVATE_EXTENSION_SUFFIX }
            .orEmpty()
        val flags = packageInfoFlags()
        return archives.mapNotNull { archive ->
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.getPackageArchiveInfo(
                    archive.absolutePath,
                    PackageManager.PackageInfoFlags.of(flags.toLong())
                )
            } else {
                packageManager.getPackageArchiveInfo(archive.absolutePath, flags)
            } ?: return@mapNotNull null

            // Match the path handling used by Yōkai's pinned ExtensionLoader.
            info.applicationInfo?.let { applicationInfo ->
                applicationInfo.sourceDir = archive.absolutePath
                applicationInfo.publicSourceDir = archive.absolutePath
            } ?: return@mapNotNull null
            info
        }
    }

    private fun readExtensionPackage(info: PackageInfo): PackageIdentity? {
        if (info.reqFeatures.orEmpty().none { it.name == EXTENSION_FEATURE }) return null
        val appInfo = info.applicationInfo ?: return null
        val metadata = appInfo.metaData
        val versionName = info.versionName?.takeIf { it.isNotBlank() } ?: return null
        val libVersion = metadata?.get(METADATA_EXTENSION_LIB)?.toString()?.toDoubleOrNull()
            ?: versionName.substringBeforeLast('.').toDoubleOrNull()
        val sourceClassPresent = !metadata?.getString(METADATA_SOURCE_CLASS).isNullOrBlank()
        val warning = metadata?.get(METADATA_CONTENT_WARNING)?.toString()?.toIntOrNull() ?: 0
        val legacyNsfw = metadata?.get(METADATA_NSFW)?.toString()?.toIntOrNull() == 1
        val fingerprints = signingFingerprints(info)
        val label = runCatching { packageManager.getApplicationLabel(appInfo).toString() }
            .getOrDefault(info.packageName)
            .substringAfter(": ")
            .ifBlank { info.packageName }
        return PackageIdentity(
            packageName = info.packageName,
            name = metadata?.getString(METADATA_NAME)?.takeIf { it.isNotBlank() } ?: label,
            versionName = versionName,
            versionCode = PackageInfoCompat.getLongVersionCode(info),
            extensionLib = libVersion?.toString(),
            hasSourceClass = sourceClassPresent,
            isNsfw = warning > 0 || legacyNsfw,
            signingFingerprints = fingerprints,
            lastUpdatedAt = info.lastUpdateTime
        )
    }

    @Suppress("DEPRECATION")
    private fun signingFingerprints(info: PackageInfo): Set<String> {
        val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signing = info.signingInfo ?: return emptySet()
            if (signing.hasMultipleSigners()) signing.apkContentsSigners else signing.signingCertificateHistory
        } else {
            info.signatures
        }
        return signatures.orEmpty().map { signature ->
            MessageDigest.getInstance("SHA-256").digest(signature.toByteArray())
                .joinToString("") { "%02x".format(it) }
        }.toSet()
    }

    private fun normalizeFingerprint(value: String?): String? = value
        ?.filterNot { it == ':' || it == ' ' }
        ?.lowercase()
        ?.takeIf { it.matches(Regex("^[0-9a-f]{64}$")) }

    private fun isSupportedLibrary(value: String): Boolean {
        val parts = value.split('.')
        val major = parts.firstOrNull()?.toIntOrNull() ?: return false
        val minor = parts.getOrNull(1)?.toIntOrNull() ?: return false
        return major == 1 && minor in 3..6
    }

    private data class PackageIdentity(
        val packageName: String,
        val name: String,
        val versionName: String,
        val versionCode: Long,
        val extensionLib: String?,
        val hasSourceClass: Boolean,
        val isNsfw: Boolean,
        val signingFingerprints: Set<String>,
        val lastUpdatedAt: Long
    )

    companion object {
        private const val PRIVATE_EXTENSION_DIRECTORY = "exts"
        private const val PRIVATE_EXTENSION_SUFFIX = "ext"
        private const val EXTENSION_FEATURE = "tachiyomi.extension"
        private const val METADATA_SOURCE_CLASS = "tachiyomi.extension.class"
        private const val METADATA_NAME = "tachiyomix.name"
        private const val METADATA_EXTENSION_LIB = "tachiyomix.extensionLib"
        private const val METADATA_CONTENT_WARNING = "tachiyomix.contentWarning"
        private const val METADATA_NSFW = "tachiyomi.extension.nsfw"
    }
}
