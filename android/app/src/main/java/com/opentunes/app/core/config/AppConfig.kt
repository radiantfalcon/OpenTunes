package com.opentunes.app.core.config

import android.content.Context
import android.content.SharedPreferences
import android.os.Environment
import com.opentunes.app.core.models.DownloadOptions
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

object AppConfig {
    private const val PREFS_NAME = "opentunes_preferences"
    private const val DEFAULT_MUSIC_DIR = "/storage/emulated/0/Music/OpenTunes"

    private const val KEY_FORMAT = "format"
    private const val KEY_BITRATE = "bitrate"
    private const val KEY_OUTPUT_DIR = "output_dir"
    private const val KEY_SEQUENTIAL_NAMING = "sequential_naming"
    private const val KEY_FETCH_LYRICS = "fetch_lyrics"
    private const val KEY_SAVE_LRC = "save_lrc"
    private const val KEY_EMBED_COVER = "embed_cover"
    private const val KEY_OVERWRITE = "overwrite"
    private const val KEY_CONCURRENT_DOWNLOADS = "concurrent_downloads"
    private const val KEY_DYNAMIC_COLORS = "dynamic_colors"
    private const val KEY_AMOLED_BLACK = "amoled_black"

    private lateinit var prefs: SharedPreferences

    private val _options = MutableStateFlow(DownloadOptions())
    val options = _options.asStateFlow()

    fun init(context: Context) {
        initWithPreferences(
            sharedPreferences = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE),
            defaultDir = getDefaultMusicDir()
        )
    }

    internal fun initWithPreferences(
        sharedPreferences: SharedPreferences,
        defaultDir: String = DEFAULT_MUSIC_DIR
    ) {
        prefs = sharedPreferences
        _options.value = loadOptionsWithMigration(sharedPreferences, defaultDir)
    }

    private fun getDefaultMusicDir(): String {
        val musicDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC)
        return File(musicDir, "OpenTunes").absolutePath
    }

    /**
     * Loads persisted options and migrates legacy appearance toggles so
     * Material You dynamic colors and AMOLED pure black stay permanently enabled.
     */
    fun loadOptionsWithMigration(
        prefs: SharedPreferences,
        defaultDir: String = DEFAULT_MUSIC_DIR
    ): DownloadOptions {
        val loaded = DownloadOptions(
            format = prefs.getString(KEY_FORMAT, "mp3") ?: "mp3",
            bitrate = prefs.getString(KEY_BITRATE, "320k") ?: "320k",
            outputDir = prefs.getString(KEY_OUTPUT_DIR, defaultDir) ?: defaultDir,
            sequentialNaming = prefs.getBoolean(KEY_SEQUENTIAL_NAMING, true),
            fetchLyrics = prefs.getBoolean(KEY_FETCH_LYRICS, true),
            saveLrc = prefs.getBoolean(KEY_SAVE_LRC, true),
            embedCover = prefs.getBoolean(KEY_EMBED_COVER, true),
            overwrite = prefs.getBoolean(KEY_OVERWRITE, false),
            concurrentDownloads = prefs.getInt(KEY_CONCURRENT_DOWNLOADS, 3),
            dynamicColors = true,
            amoledBlack = true
        )

        val needsMigration = !prefs.contains(KEY_DYNAMIC_COLORS) ||
            !prefs.getBoolean(KEY_DYNAMIC_COLORS, false) ||
            !prefs.contains(KEY_AMOLED_BLACK) ||
            !prefs.getBoolean(KEY_AMOLED_BLACK, false)

        if (needsMigration) {
            prefs.edit()
                .putBoolean(KEY_DYNAMIC_COLORS, true)
                .putBoolean(KEY_AMOLED_BLACK, true)
                .apply()
        }

        return loaded
    }

    @Synchronized
    fun update(modify: (DownloadOptions) -> Unit) {
        val current = _options.value.copy()
        modify(current)
        val enforced = current.copy(dynamicColors = true, amoledBlack = true)
        _options.value = enforced
        if (::prefs.isInitialized) {
            save(enforced)
        }
    }

    private fun save(opts: DownloadOptions) {
        prefs.edit()
            .putString(KEY_FORMAT, opts.format)
            .putString(KEY_BITRATE, opts.bitrate)
            .putString(KEY_OUTPUT_DIR, opts.outputDir)
            .putBoolean(KEY_SEQUENTIAL_NAMING, opts.sequentialNaming)
            .putBoolean(KEY_FETCH_LYRICS, opts.fetchLyrics)
            .putBoolean(KEY_SAVE_LRC, opts.saveLrc)
            .putBoolean(KEY_EMBED_COVER, opts.embedCover)
            .putBoolean(KEY_OVERWRITE, opts.overwrite)
            .putInt(KEY_CONCURRENT_DOWNLOADS, opts.concurrentDownloads)
            .putBoolean(KEY_DYNAMIC_COLORS, true)
            .putBoolean(KEY_AMOLED_BLACK, true)
            .apply()
    }
}
