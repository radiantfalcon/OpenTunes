package com.opentunes.app.core.config

import android.content.SharedPreferences
import com.opentunes.app.core.models.DownloadOptions
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppConfigAppearanceMigrationTest {

    @After
    fun resetAppConfig() {
        AppConfig.initWithPreferences(InMemorySharedPreferences())
    }

    @Test
    fun `fresh empty prefs defaults dynamicColors and amoledBlack to true and persists them`() {
        val prefs = InMemorySharedPreferences()

        val options = AppConfig.loadOptionsWithMigration(prefs)

        assertTrue(options.dynamicColors)
        assertTrue(options.amoledBlack)
        assertTrue(prefs.contains("dynamic_colors"))
        assertTrue(prefs.contains("amoled_black"))
        assertTrue(prefs.getBoolean("dynamic_colors", false))
        assertTrue(prefs.getBoolean("amoled_black", false))
    }

    @Test
    fun `legacy prefs with false appearance flags migrate to true and persist back`() {
        val prefs = InMemorySharedPreferences(
            mutableMapOf(
                "dynamic_colors" to false,
                "amoled_black" to false
            )
        )

        val options = AppConfig.loadOptionsWithMigration(prefs)

        assertTrue(options.dynamicColors)
        assertTrue(options.amoledBlack)
        assertTrue(prefs.getBoolean("dynamic_colors", false))
        assertTrue(prefs.getBoolean("amoled_black", false))
    }

    @Test
    fun `partial legacy false flag migrates both appearance flags to true`() {
        val prefs = InMemorySharedPreferences(
            mutableMapOf(
                "dynamic_colors" to true,
                "amoled_black" to false
            )
        )

        val options = AppConfig.loadOptionsWithMigration(prefs)

        assertTrue(options.dynamicColors)
        assertTrue(options.amoledBlack)
        assertTrue(prefs.getBoolean("dynamic_colors", false))
        assertTrue(prefs.getBoolean("amoled_black", false))
    }

    @Test
    fun `symmetric legacy false dynamic colors migrates both appearance flags to true`() {
        val prefs = InMemorySharedPreferences(
            mutableMapOf(
                "dynamic_colors" to false,
                "amoled_black" to true
            )
        )

        val options = AppConfig.loadOptionsWithMigration(prefs)

        assertTrue(options.dynamicColors)
        assertTrue(options.amoledBlack)
        assertTrue(prefs.getBoolean("dynamic_colors", false))
        assertTrue(prefs.getBoolean("amoled_black", false))
    }

    @Test
    fun `migration preserves unrelated existing user settings`() {
        val prefs = InMemorySharedPreferences(
            mutableMapOf(
                "format" to "flac",
                "bitrate" to "192k",
                "output_dir" to "/custom/Music/OpenTunes",
                "sequential_naming" to false,
                "fetch_lyrics" to false,
                "save_lrc" to false,
                "embed_cover" to false,
                "overwrite" to true,
                "concurrent_downloads" to 5,
                "dynamic_colors" to false,
                "amoled_black" to false
            )
        )

        val options = AppConfig.loadOptionsWithMigration(prefs)

        assertEquals("flac", options.format)
        assertEquals("192k", options.bitrate)
        assertEquals("/custom/Music/OpenTunes", options.outputDir)
        assertEquals(false, options.sequentialNaming)
        assertEquals(false, options.fetchLyrics)
        assertEquals(false, options.saveLrc)
        assertEquals(false, options.embedCover)
        assertEquals(true, options.overwrite)
        assertEquals(5, options.concurrentDownloads)
        assertTrue(options.dynamicColors)
        assertTrue(options.amoledBlack)
    }

    @Test
    fun `update preserves built-in appearance defaults while updating other options`() {
        val prefs = InMemorySharedPreferences(
            mutableMapOf(
                "dynamic_colors" to false,
                "amoled_black" to false
            )
        )

        AppConfig.initWithPreferences(prefs)
        AppConfig.update {
            it.format = "opus"
            it.concurrentDownloads = 4
            it.overwrite = true
        }

        val current = AppConfig.options.value
        assertEquals("opus", current.format)
        assertEquals(4, current.concurrentDownloads)
        assertTrue(current.overwrite)
        assertTrue(current.dynamicColors)
        assertTrue(current.amoledBlack)
        assertTrue(prefs.getBoolean("dynamic_colors", false))
        assertTrue(prefs.getBoolean("amoled_black", false))
        assertEquals("opus", prefs.getString("format", null))
        assertEquals(4, prefs.getInt("concurrent_downloads", -1))
    }

    @Test
    fun `DownloadOptions defaults keep dynamicColors and amoledBlack enabled`() {
        val defaults = DownloadOptions()
        assertTrue(defaults.dynamicColors)
        assertTrue(defaults.amoledBlack)
    }

    private class InMemorySharedPreferences(
        private val data: MutableMap<String, Any?> = mutableMapOf()
    ) : SharedPreferences {

        override fun getAll(): MutableMap<String, *> = data.toMutableMap()

        override fun getString(key: String?, defValue: String?): String? =
            (data[key] as? String) ?: defValue

        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
            (data[key] as? Set<String>)?.toMutableSet() ?: defValues

        override fun getInt(key: String?, defValue: Int): Int =
            (data[key] as? Int) ?: defValue

        override fun getLong(key: String?, defValue: Long): Long =
            (data[key] as? Long) ?: defValue

        override fun getFloat(key: String?, defValue: Float): Float =
            (data[key] as? Float) ?: defValue

        override fun getBoolean(key: String?, defValue: Boolean): Boolean =
            (data[key] as? Boolean) ?: defValue

        override fun contains(key: String?): Boolean = key != null && data.containsKey(key)

        override fun edit(): SharedPreferences.Editor = InMemoryEditor()

        override fun registerOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?
        ) = Unit

        override fun unregisterOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?
        ) = Unit

        private inner class InMemoryEditor : SharedPreferences.Editor {
            private val pending = mutableMapOf<String, Any?>()
            private var clearRequested = false

            override fun putString(key: String?, value: String?): SharedPreferences.Editor = apply {
                if (key != null) pending[key] = value
            }

            override fun putStringSet(key: String?, values: MutableSet<String>?): SharedPreferences.Editor = apply {
                if (key != null) pending[key] = values?.toSet()
            }

            override fun putInt(key: String?, value: Int): SharedPreferences.Editor = apply {
                if (key != null) pending[key] = value
            }

            override fun putLong(key: String?, value: Long): SharedPreferences.Editor = apply {
                if (key != null) pending[key] = value
            }

            override fun putFloat(key: String?, value: Float): SharedPreferences.Editor = apply {
                if (key != null) pending[key] = value
            }

            override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor = apply {
                if (key != null) pending[key] = value
            }

            override fun remove(key: String?): SharedPreferences.Editor = apply {
                if (key != null) pending[key] = null
            }

            override fun clear(): SharedPreferences.Editor = apply {
                clearRequested = true
            }

            override fun commit(): Boolean {
                flush()
                return true
            }

            override fun apply() {
                flush()
            }

            private fun flush() {
                if (clearRequested) {
                    data.clear()
                }
                pending.forEach { (k, v) ->
                    if (v == null) data.remove(k) else data[k] = v
                }
            }
        }
    }
}
