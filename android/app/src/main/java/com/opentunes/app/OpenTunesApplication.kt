package com.opentunes.app

import android.app.Application
import android.graphics.Bitmap
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.opentunes.app.core.config.AppConfig
import com.opentunes.app.core.download.DownloadManager
import com.opentunes.app.core.library.LibraryRepository
import com.opentunes.app.core.library.PlaylistOrderStore
import com.opentunes.app.core.library.RecentlyPlayedManager
import com.opentunes.app.core.library.UserPlaylistStore
import com.opentunes.app.core.youtube.InnerTubeStreamResolver
import com.opentunes.app.core.youtube.YouTubeMusicExtractor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File

class OpenTunesApplication : Application(), ImageLoaderFactory {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        createNotificationChannels()
        AppConfig.init(this)
        DownloadManager.init(this)
        YouTubeMusicExtractor.init()
        LibraryRepository.init(this)
        UserPlaylistStore.init(this)
        RecentlyPlayedManager.init(this)
        PlaylistOrderStore.init(this)
        appScope.launch {
            ensureExternalAppDataDirs()
            InnerTubeStreamResolver.warmUpOnStartup()
        }
    }

    /**
     * Initializes the app-specific external files and cache directories so
     * Android file managers display the package directory cleanly on-device.
     */
    private fun ensureExternalAppDataDirs() {
        runCatching {
            getExternalFilesDir(null)?.takeIf { !it.exists() }?.mkdirs()
            externalCacheDir?.takeIf { !it.exists() }?.mkdirs()
        }
    }

    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.22)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(File(cacheDir, "coil_image_cache"))
                    .maxSizeBytes(96L * 1024L * 1024L)
                    .build()
            }
            .bitmapConfig(Bitmap.Config.RGB_565)
            .crossfade(140)
            .respectCacheHeaders(false)
            .build()
    }

    private fun createNotificationChannels() {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            val nm = getSystemService(android.app.NotificationManager::class.java)
            val downloadChannel = android.app.NotificationChannel(
                "opentunes_downloads",
                "Downloads",
                android.app.NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Shows download progress for audio tracks"
                setShowBadge(false)
            }
            val mediaChannel = android.app.NotificationChannel(
                "opentunes_media_playback",
                "Media Playback",
                android.app.NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Background audio playback and lock screen controls"
                setShowBadge(false)
            }
            nm?.createNotificationChannel(downloadChannel)
            nm?.createNotificationChannel(mediaChannel)
        }
    }
}
