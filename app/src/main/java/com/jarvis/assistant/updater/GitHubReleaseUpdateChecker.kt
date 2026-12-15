package com.jarvis.assistant.updater

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import com.jarvis.assistant.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class GitHubReleaseUpdateChecker(private val context: Context) {

    sealed class CheckResult {
        data class UpdateAvailable(
            val metadata: JarvisUpdateMetadata,
            val currentVersionName: String,
            val currentVersionCode: Long
        ) : CheckResult()

        data class UpToDate(val currentVersionName: String, val currentVersionCode: Long) : CheckResult()
        data class Error(val message: String) : CheckResult()
    }

    companion object {
        private const val TAG = "JarvisUpdateChecker"
        private const val PREF_NAME = "jarvis_updater_prefs"
        private const val KEY_LAST_CHECK_AT = "last_check_at"
        private const val KEY_DISMISSED_TAG = "dismissed_tag"
        private const val KEY_DISMISSED_CODE = "dismissed_version_code"
        private const val AUTO_CHECK_INTERVAL_MS = 6L * 60L * 60L * 1000L
    }

    private val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    fun shouldAutoCheck(): Boolean {
        val last = prefs.getLong(KEY_LAST_CHECK_AT, 0L)
        return (System.currentTimeMillis() - last) >= AUTO_CHECK_INTERVAL_MS
    }

    fun dismissVersion(metadata: JarvisUpdateMetadata) {
        prefs.edit()
            .putString(KEY_DISMISSED_TAG, metadata.tagName)
            .putLong(KEY_DISMISSED_CODE, metadata.versionCode)
            .apply()
    }

    fun isDismissed(metadata: JarvisUpdateMetadata): Boolean {
        val dismissedCode = prefs.getLong(KEY_DISMISSED_CODE, -1L)
        val dismissedTag = prefs.getString(KEY_DISMISSED_TAG, null)
        return (metadata.versionCode > 0 && dismissedCode == metadata.versionCode) ||
            (!dismissedTag.isNullOrBlank() && dismissedTag == metadata.tagName)
    }

    fun getInstalledVersion(): Pair<String, Long> {
        return try {
            val pm = context.packageManager
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(context.packageName, 0)
            }
            val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode
            else @Suppress("DEPRECATION") info.versionCode.toLong()
            (info.versionName ?: BuildConfig.VERSION_NAME) to code
        } catch (_: Exception) {
            BuildConfig.VERSION_NAME to BuildConfig.VERSION_CODE.toLong()
        }
    }

    suspend fun checkForUpdates(force: Boolean): CheckResult = withContext(Dispatchers.IO) {
        val (curName, curCode) = getInstalledVersion()
        if (!force && !shouldAutoCheck()) {
            return@withContext CheckResult.UpToDate(curName, curCode)
        }

        try {
            val request = Request.Builder()
                .url(JarvisUpdateMetadata.RELEASES_LATEST_API)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "JARVIS-Android-Updater/$curName")
                .build()

            httpClient.newCall(request).execute().use { response ->
                if (response.code == 404) {
                    prefs.edit().putLong(KEY_LAST_CHECK_AT, System.currentTimeMillis()).apply()
                    return@withContext CheckResult.UpToDate(curName, curCode)
                }
                if (response.code == 403 || response.code == 429) {
                    return@withContext CheckResult.Error("GitHub API rate limit reached. Please try again shortly.")
                }
                if (!response.isSuccessful) {
                    return@withContext CheckResult.Error("GitHub API returned HTTP ${response.code}.")
                }

                val json = JSONObject(response.body?.string().orEmpty())
                if (json.optBoolean("draft", false)) {
                    return@withContext CheckResult.UpToDate(curName, curCode)
                }

                val tagName = json.optString("tag_name").trim()
                val title = json.optString("name").trim().ifBlank { "JARVIS $tagName" }
                val body = json.optString("body").trim()
                val htmlUrl = json.optString("html_url").trim()
                val assets = json.optJSONArray("assets") ?: JSONArray()

                var manifestUrl = ""
                var apkUrl = ""
                var apkSize = 0L

                for (i in 0 until assets.length()) {
                    val asset = assets.optJSONObject(i) ?: continue
                    val name = asset.optString("name").trim()
                    val dlUrl = asset.optString("browser_download_url").trim()
                    if (!JarvisUpdateMetadata.isTrustedGitHubUrl(dlUrl)) continue
                    if (name.endsWith(".json", ignoreCase = true) && manifestUrl.isBlank()) {
                        manifestUrl = dlUrl
                    } else if (name.endsWith(".apk", ignoreCase = true)) {
                        // Prefer signed release APK over debug APK if multiple exist
                        if (apkUrl.isBlank() || name.contains("release", ignoreCase = true)) {
                            apkUrl = dlUrl
                            apkSize = asset.optLong("size", 0L)
                        }
                    }
                }

                if (apkUrl.isBlank()) {
                    return@withContext CheckResult.Error("Latest GitHub Release does not contain an APK asset.")
                }

                val parsedManifest = if (manifestUrl.isNotBlank()) {
                    fetchManifest(manifestUrl, tagName, title, body, apkUrl, apkSize, htmlUrl)
                } else null

                val metadata = parsedManifest ?: buildFallbackMetadata(tagName, title, body, apkUrl, apkSize, htmlUrl)
                prefs.edit().putLong(KEY_LAST_CHECK_AT, System.currentTimeMillis()).apply()

                val isNewer = if (metadata.versionCode > 0L) {
                    metadata.versionCode > curCode
                } else {
                    JarvisUpdateMetadata.compareSemver(metadata.versionName, curName) > 0
                }

                if (isNewer) {
                    CheckResult.UpdateAvailable(metadata, curName, curCode)
                } else {
                    CheckResult.UpToDate(curName, curCode)
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Update check error: ${e.message}")
            CheckResult.Error(e.message ?: "Unable to connect to GitHub Releases.")
        }
    }

    private fun fetchManifest(
        manifestUrl: String,
        tagName: String,
        fallbackTitle: String,
        fallbackBody: String,
        fallbackApkUrl: String,
        fallbackSize: Long,
        htmlUrl: String
    ): JarvisUpdateMetadata? {
        if (!JarvisUpdateMetadata.isTrustedGitHubUrl(manifestUrl)) return null
        return try {
            val req = Request.Builder().url(manifestUrl).header("User-Agent", "JARVIS-Android-Updater").build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val obj = JSONObject(resp.body?.string().orEmpty())
                val vName = obj.optString("versionName").trim().ifBlank { tagName.trimStart('v', 'V') }
                val vCode = obj.optLong("versionCode", 0L)
                val apkUrl = obj.optString("apkUrl").trim().ifBlank { fallbackApkUrl }
                val sha = obj.optString("sha256").replace(":", "").trim().uppercase()
                val title = obj.optString("releaseTitle").trim().ifBlank { fallbackTitle }
                val mandatory = obj.optBoolean("mandatory", false)
                val size = obj.optLong("apkSizeBytes", fallbackSize).coerceAtLeast(fallbackSize)
                val notesArr = obj.optJSONArray("releaseNotes") ?: JSONArray()
                val notes = (0 until notesArr.length())
                    .mapNotNull { notesArr.optString(it).trim().takeIf { s -> s.isNotEmpty() } }
                    .ifEmpty { parseBodyLines(fallbackBody) }

                if (!JarvisUpdateMetadata.isTrustedGitHubUrl(apkUrl)) return null

                JarvisUpdateMetadata(
                    tagName = tagName,
                    versionName = vName,
                    versionCode = vCode,
                    releaseTitle = title,
                    releaseNotes = notes,
                    apkUrl = apkUrl,
                    sha256 = sha,
                    apkSizeBytes = size,
                    htmlReleaseUrl = htmlUrl,
                    mandatory = mandatory
                )
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun buildFallbackMetadata(
        tagName: String,
        title: String,
        body: String,
        apkUrl: String,
        apkSize: Long,
        htmlUrl: String
    ): JarvisUpdateMetadata {
        val codeFromBody = Regex("""versionCode\s*[:=]\s*(\d+)""", RegexOption.IGNORE_CASE).find(body)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
        val versionName = Regex("""(\d+\.\d+\.\d+)""").find(tagName)?.groupValues?.get(1)
            ?: tagName.trimStart('v', 'V')
        return JarvisUpdateMetadata(
            tagName = tagName,
            versionName = versionName,
            versionCode = codeFromBody,
            releaseTitle = title,
            releaseNotes = parseBodyLines(body),
            apkUrl = apkUrl,
            sha256 = "",
            apkSizeBytes = apkSize,
            htmlReleaseUrl = htmlUrl,
            mandatory = false
        )
    }

    private fun parseBodyLines(body: String): List<String> {
        return body.lines()
            .map { it.trim().trimStart('-', '*', '•').trim() }
            .filter { it.isNotBlank() }
            .take(10)
    }
}
