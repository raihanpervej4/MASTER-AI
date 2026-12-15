package com.jarvis.assistant

import com.jarvis.assistant.updater.JarvisUpdateMetadata
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class JarvisUpdateSystemTest {

    @Test
    fun enforcesTrustedMasterAiGitHubUrls() {
        assertTrue(
            JarvisUpdateMetadata.isTrustedGitHubUrl(
                "https://github.com/raihanpervej4/MASTER-AI/releases/download/v2.18.1/Jarvis-v2.18.1-release.apk"
            )
        )
        assertTrue(
            JarvisUpdateMetadata.isTrustedGitHubUrl(
                "https://api.github.com/repos/raihanpervej4/MASTER-AI/releases/latest"
            )
        )
        assertFalse(
            JarvisUpdateMetadata.isTrustedGitHubUrl(
                "https://github.com/someoneelse/MASTER-AI/releases/download/v1/evil.apk"
            )
        )
        assertFalse(
            JarvisUpdateMetadata.isTrustedGitHubUrl(
                "http://github.com/raihanpervej4/MASTER-AI/releases/download/v1/app.apk"
            )
        )
    }

    @Test
    fun comparesSemanticVersionsAccurately() {
        assertTrue(JarvisUpdateMetadata.compareSemver("2.18.1", "2.18.0") > 0)
        assertTrue(JarvisUpdateMetadata.compareSemver("v2.19.0", "2.18.9") > 0)
        assertEquals(0, JarvisUpdateMetadata.compareSemver("v2.18.0", "2.18.0"))
        assertTrue(JarvisUpdateMetadata.compareSemver("2.17.9", "2.18.0") < 0)
    }
}
