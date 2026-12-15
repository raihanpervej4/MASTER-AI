package com.jarvis.assistant.updater

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File

class JarvisApkInstaller(private val context: Context) {

    sealed class Outcome {
        object Launched : Outcome()
        object NeedsUnknownSourcesPermission : Outcome()
        data class Failed(val reason: String) : Outcome()
    }

    fun canInstallPackages(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    fun buildInstallPermissionIntent(): Intent {
        return Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}")
        ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
    }

    fun launchSystemInstaller(apkFile: File): Outcome {
        if (!apkFile.exists()) return Outcome.Failed("Verified APK file not found.")
        if (!canInstallPackages()) return Outcome.NeedsUnknownSourcesPermission
        return try {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                putExtra(Intent.EXTRA_NOT_UNKNOWN_SOURCE, true)
                putExtra(Intent.EXTRA_RETURN_RESULT, true)
            }
            context.startActivity(intent)
            Outcome.Launched
        } catch (e: Exception) {
            Outcome.Failed("Could not open Android Package Installer: ${e.message}")
        }
    }
}
