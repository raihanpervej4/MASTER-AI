package com.jarvis.assistant.updater

import android.content.Context
import android.os.StatFs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

class JarvisApkDownloader(
    private val context: Context,
    private val verifier: JarvisApkVerifier
) {
    sealed class Result {
        data class Success(val apkFile: File) : Result()
        data class Failure(val reason: String, val cancelled: Boolean = false) : Result()
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val activeCall = AtomicReference<Call?>(null)
    private val cancelled = AtomicBoolean(false)

    fun cancel() {
        cancelled.set(true)
        activeCall.getAndSet(null)?.cancel()
    }

    suspend fun downloadAndVerify(
        metadata: JarvisUpdateMetadata,
        installedVersionCode: Long,
        onProgress: (downloadedBytes: Long, totalBytes: Long, percent: Int) -> Unit
    ): Result = withContext(Dispatchers.IO) {
        cancelled.set(false)
        if (!JarvisUpdateMetadata.isTrustedGitHubUrl(metadata.apkUrl)) {
            return@withContext Result.Failure("Untrusted download URL.")
        }

        val dir = File(context.filesDir, "jarvis_updates").apply { mkdirs() }
        val safeKey = if (metadata.versionCode > 0) metadata.versionCode.toString() else metadata.tagName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val finalApk = File(dir, "jarvis-update-$safeKey.apk")
        val partApk = File(dir, "jarvis-update-$safeKey.apk.part")

        if (finalApk.exists()) {
            val cached = verifier.verify(finalApk, metadata, installedVersionCode)
            if (cached.isValid) {
                onProgress(finalApk.length(), finalApk.length(), 100)
                return@withContext Result.Success(finalApk)
            } else {
                finalApk.delete()
            }
        }

        val requiredBytes = (metadata.apkSizeBytes.takeIf { it > 0 } ?: (40L * 1024L * 1024L)) + 15L * 1024L * 1024L
        if (availableBytes(dir) < requiredBytes) {
            return@withContext Result.Failure("Insufficient storage space to download update.")
        }

        try {
            val req = Request.Builder().url(metadata.apkUrl).header("User-Agent", "JARVIS-Android-Updater").build()
            val call = client.newCall(req)
            activeCall.set(call)

            call.execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext Result.Failure("Download failed (HTTP ${resp.code}).")
                }
                if (!JarvisUpdateMetadata.isTrustedGitHubUrl(resp.request.url.toString())) {
                    return@withContext Result.Failure("Blocked redirect to untrusted domain.")
                }
                val body = resp.body ?: return@withContext Result.Failure("Empty APK download response.")
                val total = if (body.contentLength() > 0) body.contentLength() else metadata.apkSizeBytes

                if (partApk.exists()) partApk.delete()
                val buf = ByteArray(16 * 1024)
                var downloaded = 0L
                var lastPct = -1

                body.byteStream().use { input ->
                    FileOutputStream(partApk).use { out ->
                        var read: Int
                        while (input.read(buf).also { read = it } != -1) {
                            if (cancelled.get()) {
                                partApk.delete()
                                return@withContext Result.Failure("Download cancelled.", cancelled = true)
                            }
                            out.write(buf, 0, read)
                            downloaded += read
                            val pct = if (total > 0) ((downloaded * 100L) / total).toInt().coerceIn(0, 99) else 0
                            if (pct != lastPct) {
                                lastPct = pct
                                onProgress(downloaded, total, pct)
                            }
                        }
                        out.flush()
                    }
                }

                if (!partApk.renameTo(finalApk)) {
                    partApk.copyTo(finalApk, overwrite = true)
                    partApk.delete()
                }
            }

            val verification = verifier.verify(finalApk, metadata, installedVersionCode)
            if (!verification.isValid) {
                finalApk.delete()
                return@withContext Result.Failure(verification.reason)
            }

            onProgress(finalApk.length(), finalApk.length(), 100)
            Result.Success(finalApk)
        } catch (e: Exception) {
            partApk.delete()
            val isCancel = cancelled.get()
            Result.Failure(if (isCancel) "Download cancelled." else "Download error: ${e.message}", cancelled = isCancel)
        } finally {
            activeCall.set(null)
        }
    }

    private fun availableBytes(dir: File): Long {
        return try {
            val stat = StatFs(dir.absolutePath)
            stat.availableBlocksLong * stat.blockSizeLong
        } catch (_: Exception) {
            Long.MAX_VALUE
        }
    }
}
