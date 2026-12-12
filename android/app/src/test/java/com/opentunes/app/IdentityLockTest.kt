package com.opentunes.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class IdentityLockTest {

    @Test
    fun `android build configuration locks applicationId com_opentunes_app and non-debug release signing`() {
        val appDir = listOf(File("."), File("app")).firstOrNull { File(it, "build.gradle").isFile }
            ?: error("Could not locate android/app/build.gradle from test working directory ${File(".").absolutePath}")

        val gradleText = File(appDir, "build.gradle").readText()
        assertTrue(gradleText.contains("applicationId \"com.opentunes.app\""))
        assertTrue(gradleText.contains("namespace 'com.opentunes.app'"))
        assertTrue(gradleText.contains("ANDROID_KEYSTORE_PATH"))
        assertFalse(
            "Release build must never fall back silently to signingConfigs.debug",
            gradleText.contains(": signingConfigs.debug"),
        )

        val manifestText = File(appDir, "src/main/AndroidManifest.xml").readText()
        assertFalse(manifestText.contains("com.opentunes.v2"))
        assertEquals("com.opentunes.app", OpenTunesApplication::class.java.`package`?.name)
    }
}
