package com.ryko.app.data.manga.extension

import com.ryko.app.data.manga.MangaDao

/**
 * Narrow lifecycle contract for the pinned Yōkai extension loader.
 *
 * Implementations must load only the already-authorized private archive and must preserve
 * Yōkai's package metadata, signer, API-version, and SAFE checks before class loading.
 * Extension code runs in-process; this interface does not provide a sandbox.
 */
interface YokaiRuntimeEngine {
    suspend fun load(candidate: YokaiRuntimeLoadCandidate): YokaiRuntimeLoadReport

    /** Unloads the package from the runtime and removes its source instances. */
    suspend fun unload(packageName: String): Boolean
}

data class YokaiRuntimeLoadReport(
    val packageName: String,
    val loadedSourceIds: Set<Long>,
)

/**
 * Connects the database-backed pre-load gate to a concrete Yōkai runtime engine.
 *
 * A source is marked installed only after the engine reports that its source instance
 * was successfully created. Metadata verification by itself never sets this flag.
 */
class YokaiRuntimeCoordinator(
    private val dao: MangaDao,
    private val loadGate: YokaiRuntimeLoadGate,
    private val engine: YokaiRuntimeEngine,
) {
    suspend fun load(sourceId: String): YokaiRuntimeLoadReport {
        val source = dao.getSource(sourceId)
            ?: throw IllegalStateException("This source is no longer available.")
        val repositoryId = source.repositoryId
            ?: throw SecurityException("This source is not linked to a trusted repository.")

        // Re-run the full policy immediately before handing the archive to the loader.
        val candidate = loadGate.authorize(sourceId)
        val expectedIds = dao.getSourcesForRepository(repositoryId)
            .asSequence()
            .filter { it.packageName == candidate.packageName && !it.isNsfw }
            .mapNotNull { it.sourceKey.toLongOrNull() }
            .filter { it > 0L }
            .toSet()

        try {
            val report = engine.load(candidate)
            require(report.packageName == candidate.packageName) {
                "The runtime reported a different extension package."
            }
            require(report.loadedSourceIds.isNotEmpty()) {
                "The extension loaded no usable source instances."
            }
            require(report.loadedSourceIds.all { it in expectedIds }) {
                "The runtime reported source IDs that are not in the trusted SAFE catalogue."
            }

            // Clear stale flags first, then mark only source instances confirmed by runtime.
            dao.setPackageInstalled(candidate.packageName, false)
            dao.getSourcesForRepository(repositoryId)
                .filter { it.packageName == candidate.packageName }
                .forEach { row ->
                    val id = row.sourceKey.toLongOrNull()
                    dao.setSourceInstalled(row.id, id != null && id in report.loadedSourceIds)
                }
            return report
        } catch (error: Exception) {
            // A partial or mismatched load must not leave the database claiming it is usable.
            runCatching { engine.unload(candidate.packageName) }
            dao.setPackageInstalled(candidate.packageName, false)
            throw error
        }
    }

    suspend fun unload(packageName: String): Boolean {
        require(packageName.matches(PACKAGE_NAME)) { "Extension package name is invalid." }
        val unloaded = engine.unload(packageName)
        if (unloaded) dao.setPackageInstalled(packageName, false)
        return unloaded
    }

    private companion object {
        val PACKAGE_NAME = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+$")
    }
}
