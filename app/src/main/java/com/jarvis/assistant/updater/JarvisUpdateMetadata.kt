package com.jarvis.assistant.updater

import java.net.URI

data class JarvisUpdateMetadata(
    val tagName: String,
    val versionName: String,
    val versionCode: Long,
    val releaseTitle: String,
    val releaseNotes: List<String>,
    val apkUrl: String,
    val sha256: String,
    val apkSizeBytes: Long,
    val htmlReleaseUrl: String,
    val mandatory: Boolean = false
) {
    companion object {
        const val GITHUB_OWNER = "raihanpervej4"
        const val GITHUB_REPO = "MASTER-AI"
        const val RELEASES_LATEST_API = "https://api.github.com/repos/$GITHUB_OWNER/$GITHUB_REPO/releases/latest"
        const val OFFICIAL_REPO_URL = "https://github.com/$GITHUB_OWNER/$GITHUB_REPO"

        fun isTrustedGitHubUrl(rawUrl: String): Boolean {
            val trimmed = rawUrl.trim()
            if (!trimmed.startsWith("https://", ignoreCase = true)) return false
            return try {
                val uri = URI(trimmed)
                val host = uri.host?.lowercase().orEmpty()
                val path = uri.path.orEmpty()
                when (host) {
                    "github.com" -> path.startsWith("/$GITHUB_OWNER/$GITHUB_REPO/", ignoreCase = true)
                    "api.github.com" -> path.startsWith("/repos/$GITHUB_OWNER/$GITHUB_REPO/", ignoreCase = true)
                    "objects.githubusercontent.com",
                    "release-assets.githubusercontent.com",
                    "github-releases.githubusercontent.com" -> true
                    else -> false
                }
            } catch (_: Exception) {
                false
            }
        }

        fun compareSemver(a: String, b: String): Int {
            val pa = a.trimStart('v', 'V').split('.').map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
            val pb = b.trimStart('v', 'V').split('.').map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
            val maxLen = maxOf(pa.size, pb.size)
            for (i in 0 until maxLen) {
                val va = pa.getOrElse(i) { 0 }
                val vb = pb.getOrElse(i) { 0 }
                if (va != vb) return va.compareTo(vb)
            }
            return 0
        }
    }
}
