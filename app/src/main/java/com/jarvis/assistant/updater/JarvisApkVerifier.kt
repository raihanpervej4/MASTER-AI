package com.jarvis.assistant.updater

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

class JarvisApkVerifier(private val context: Context) {

    data class VerificationOutcome(
        val isValid: Boolean,
        val reason: String
    )

    fun verify(
        apkFile: File,
        metadata: JarvisUpdateMetadata,
        installedVersionCode: Long
    ): VerificationOutcome {
        if (!apkFile.exists() || !apkFile.isFile || apkFile.length() < 1024L) {
            return VerificationOutcome(false, "Downloaded APK file is missing or incomplete.")
        }

        if (!JarvisUpdateMetadata.isTrustedGitHubUrl(metadata.apkUrl)) {
            return VerificationOutcome(false, "Untrusted APK download source.")
        }

        // Verify SHA-256 checksum if provided in release manifest
        if (metadata.sha256.matches(Regex("[A-F0-9]{64}"))) {
            val actual = computeSha256(apkFile)
                ?: return VerificationOutcome(false, "Unable to compute APK checksum.")
            if (!actual.equals(metadata.sha256, ignoreCase = true)) {
                return VerificationOutcome(false, "APK SHA-256 checksum mismatch.")
            }
        }

        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            @Suppress("DEPRECATION")
            PackageManager.GET_SIGNATURES
        }

        val archiveInfo: PackageInfo = try {
            val pm = context.packageManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageArchiveInfo(apkFile.absolutePath, PackageManager.PackageInfoFlags.of(flags.toLong()))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageArchiveInfo(apkFile.absolutePath, flags)
            }
        } catch (_: Exception) {
            null
        } ?: return VerificationOutcome(false, "Downloaded file is not a valid Android APK.")

        if (archiveInfo.packageName != context.packageName) {
            return VerificationOutcome(false, "Package ID mismatch (${archiveInfo.packageName} != ${context.packageName}).")
        }

        val archiveVersionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            archiveInfo.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            archiveInfo.versionCode.toLong()
        }
        if (archiveVersionCode <= installedVersionCode) {
            return VerificationOutcome(false, "Update version ($archiveVersionCode) is not newer than installed ($installedVersionCode).")
        }

        val installedSigners = getInstalledSignersSha256()
        val archiveSigners = extractSignersSha256(archiveInfo)
        if (installedSigners.isEmpty() || archiveSigners.isEmpty()) {
            return VerificationOutcome(false, "Could not verify APK signing certificate.")
        }
        if (installedSigners.none { it in archiveSigners }) {
            return VerificationOutcome(false, "Signing certificate mismatch. Cannot update existing JARVIS safely.")
        }

        return VerificationOutcome(true, "APK verified (package, version, and signing certificate matched).")
    }

    fun computeSha256(file: File): String? {
        return try {
            val md = MessageDigest.getInstance("SHA-256")
            val buf = ByteArray(16 * 1024)
            FileInputStream(file).use { input ->
                var read: Int
                while (input.read(buf).also { read = it } != -1) {
                    md.update(buf, 0, read)
                }
            }
            md.digest().joinToString("") { "%02X".format(it) }
        } catch (_: Exception) {
            null
        }
    }

    private fun getInstalledSignersSha256(): Set<String> {
        return try {
            val pm = context.packageManager
            val sigs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
                }
                info.signingInfo?.apkContentsSigners.orEmpty()
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES).signatures.orEmpty()
            }
            sigs.map { sha256Hex(it.toByteArray()) }.toSet()
        } catch (_: Exception) {
            emptySet()
        }
    }

    private fun extractSignersSha256(info: PackageInfo): Set<String> {
        return try {
            val sigs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                info.signingInfo?.apkContentsSigners.orEmpty()
            } else {
                @Suppress("DEPRECATION")
                info.signatures.orEmpty()
            }
            sigs.map { sha256Hex(it.toByteArray()) }.toSet()
        } catch (_: Exception) {
            emptySet()
        }
    }

    private fun sha256Hex(bytes: ByteArray): String {
        return MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02X".format(it) }
    }
}
