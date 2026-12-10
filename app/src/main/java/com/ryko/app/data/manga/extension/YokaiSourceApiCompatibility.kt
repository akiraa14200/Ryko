package com.ryko.app.data.manga.extension

/**
 * Compatibility rules for extensions targeting the pinned Yōkai source API.
 *
 * Keep this contract centralized: the load gate and every source operation must agree
 * on the exact API range and on the package-qualified source identity.
 */
internal object YokaiSourceApiCompatibility {
    const val PINNED_UPSTREAM_REVISION = "46640b0967116ab5359e0f5d5803163e76fbed48"
    const val SUPPORTED_API_MAJOR = 1
    const val MIN_SUPPORTED_API_MINOR = 3
    const val MAX_SUPPORTED_API_MINOR = 6

    private val apiVersionPattern = Regex("""^(\\d+)\\.(\\d+)(?:\\.\\d+)?$""")

    fun supports(extensionLib: String?): Boolean {
        val value = extensionLib?.trim().orEmpty()
        val match = apiVersionPattern.matchEntire(value) ?: return false
        val major = match.groupValues[1].toIntOrNull() ?: return false
        val minor = match.groupValues[2].toIntOrNull() ?: return false
        return major == SUPPORTED_API_MAJOR &&
            minor in MIN_SUPPORTED_API_MINOR..MAX_SUPPORTED_API_MINOR
    }

    fun matchesSourceIdentity(
        sourceId: String,
        packageName: String,
        sourceKey: String,
    ): Boolean {
        val parsed = ExtensionSourceKey.parse(sourceId) ?: return false
        return parsed.packageName == packageName &&
            parsed.sourceId.toString() == sourceKey
    }
}
