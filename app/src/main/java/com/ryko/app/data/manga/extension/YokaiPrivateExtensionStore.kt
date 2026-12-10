package com.ryko.app.data.manga.extension

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.AtomicMoveNotSupportedException

/**
 * Stores an already catalogue-verified Yōkai extension in the private archive layout
 * expected by the pinned upstream loader: filesDir/exts/<package>.ext.
 *
 * This class does not load classes or execute extension code. Loading remains disabled
 * until the pinned Yōkai trust and runtime lifecycle are integrated.
 */
class YokaiPrivateExtensionStore(
    private val filesDirectory: File,
    private val inspector: ExtensionApkInspector
) {
    fun installVerifiedArchive(
        stagedApk: File,
        expected: ExpectedExtensionApk
    ): File {
        require(expected.packageName.matches(PACKAGE_NAME)) {
            "Extension package name is invalid."
        }
        require(stagedApk.isFile && stagedApk.length() in 1..MAX_APK_BYTES) {
            "Verified staged extension APK is missing, empty, or too large."
        }

        val stagedIdentity = inspector.inspect(stagedApk)
            ?: throw IOException("Staged file is not a readable extension APK.")
        when (val result = ExtensionApkVerifier.verify(stagedIdentity, expected)) {
            is ExtensionApkVerification.Accepted -> Unit
            is ExtensionApkVerification.Rejected -> throw SecurityException(result.reason)
        }

        val extensionDirectory = File(filesDirectory, EXTENSION_DIRECTORY)
        if (!extensionDirectory.exists() && !extensionDirectory.mkdirs()) {
            throw IOException("Could not create the private Yōkai extension directory.")
        }
        if (!extensionDirectory.isDirectory) {
            throw IOException("The private Yōkai extension path is not a directory.")
        }

        val target = File(extensionDirectory, "${expected.packageName}.ext")
        if (target.exists()) {
            val current = inspector.inspect(target)
                ?: throw SecurityException("The previously stored extension archive is unreadable.")
            require(current.packageName == expected.packageName) {
                "Stored extension package identity does not match its filename."
            }
            require(stagedIdentity.versionCode >= current.versionCode) {
                "Downgrading an installed extension is not allowed."
            }
            require(stagedIdentity.signatureFingerprints.containsAll(current.signatureFingerprints)) {
                "Updated extension signer does not preserve the previously trusted signer."
            }
        }

        val temporary = File(extensionDirectory, "${expected.packageName}.ext.part")
        if (temporary.exists() && !temporary.delete()) {
            throw IOException("Could not clear the previous temporary extension archive.")
        }

        try {
            stagedApk.copyTo(temporary, overwrite = false)
            if (temporary.length() != stagedApk.length()) {
                throw IOException("Private extension archive copy was incomplete.")
            }

            val copiedIdentity = inspector.inspect(temporary)
                ?: throw IOException("Copied private extension archive is unreadable.")
            when (val result = ExtensionApkVerifier.verify(copiedIdentity, expected)) {
                is ExtensionApkVerification.Accepted -> Unit
                is ExtensionApkVerification.Rejected -> throw SecurityException(result.reason)
            }
            require(copiedIdentity.packageName == stagedIdentity.packageName &&
                copiedIdentity.versionCode == stagedIdentity.versionCode &&
                copiedIdentity.signatureFingerprints == stagedIdentity.signatureFingerprints
            ) {
                "Private archive identity changed while it was being copied."
            }

            try {
                Files.move(
                    temporary.toPath(),
                    target.toPath(),
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING
                )
            } catch (_: AtomicMoveNotSupportedException) {
                // Do not fall back to a non-atomic replacement of an installed archive.
                throw IOException("Atomic private extension archive replacement is not supported.")
            }
            return target
        } catch (error: Exception) {
            temporary.delete()
            throw error
        }
    }

    fun uninstall(packageName: String): Boolean {
        require(packageName.matches(PACKAGE_NAME)) { "Extension package name is invalid." }
        val archive = File(File(filesDirectory, EXTENSION_DIRECTORY), "$packageName.ext")
        return !archive.exists() || archive.delete()
    }

    fun find(packageName: String): File? {
        require(packageName.matches(PACKAGE_NAME)) { "Extension package name is invalid." }
        return File(File(filesDirectory, EXTENSION_DIRECTORY), "$packageName.ext")
            .takeIf { it.isFile }
    }

    companion object {
        private const val EXTENSION_DIRECTORY = "exts"
        private const val MAX_APK_BYTES = 100L * 1024L * 1024L
        private val PACKAGE_NAME =
            Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+$")
    }
}
