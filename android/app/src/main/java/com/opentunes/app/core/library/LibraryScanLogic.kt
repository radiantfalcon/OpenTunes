package com.opentunes.app.core.library

import java.io.File
import java.util.Locale

object LibraryScanLogic {

    val AUDIO_EXTENSIONS = setOf("mp3", "flac", "opus", "wav", "m4a", "ogg")

    private val MULTI_SLASH_REGEX = Regex("/{2,}")

    /**
     * Normalizes Android external storage aliases (e.g. `/sdcard/...` -> `/storage/emulated/0/...`)
     * and strips trailing slashes so walked paths and MediaStore `_data` paths match uniformly.
     */
    fun normalizeAndroidStoragePath(rawPath: String): String {
        val trimmed = rawPath.trim().replace('\\', '/').replace(MULTI_SLASH_REGEX, "/")
        if (trimmed.isEmpty()) return ""
        val withoutTrailing = if (trimmed.length > 1) trimmed.trimEnd('/') else trimmed
        return when {
            withoutTrailing == "/sdcard" -> "/storage/emulated/0"
            withoutTrailing.startsWith("/sdcard/") ->
                "/storage/emulated/0/" + withoutTrailing.removePrefix("/sdcard/")
            else -> withoutTrailing
        }
    }

    /**
     * Combines filesystem-walked audio paths with MediaStore-discovered paths inside [baseOutputDir],
     * filtering to supported audio extensions and deduplicating symlink aliases.
     */
    fun mergeDiscoveredAudioPaths(
        baseOutputDir: String,
        walkedPaths: Collection<String>,
        mediaStorePaths: Collection<String>
    ): List<String> {
        val normalizedBase = normalizeAndroidStoragePath(baseOutputDir)
        if (normalizedBase.isEmpty()) return emptyList()
        val basePrefix = "$normalizedBase/"
        val deduped = LinkedHashMap<String, String>()

        fun consider(raw: String) {
            val normalized = normalizeAndroidStoragePath(raw)
            if (normalized.isEmpty()) return
            if (!normalized.startsWith(basePrefix, ignoreCase = true)) return
            val ext = normalized.substringAfterLast('.', "").lowercase(Locale.US)
            if (ext !in AUDIO_EXTENSIONS) return
            deduped.putIfAbsent(normalized.lowercase(Locale.US), normalized)
        }

        // Prefer MediaStore canonical paths or normalized walked paths uniformly via normalized string
        mediaStorePaths.forEach(::consider)
        walkedPaths.forEach(::consider)
        return deduped.values.toList()
    }

    /**
     * Resolves the playlist folder name for [trackPath] relative to [baseOutputDir],
     * returning `null` if the file sits directly in [baseOutputDir] or outside it.
     */
    fun resolvePlaylistFolderName(trackPath: String, baseOutputDir: String): String? {
        val normalizedBase = normalizeAndroidStoragePath(baseOutputDir)
        val normalizedTrack = normalizeAndroidStoragePath(trackPath)
        if (normalizedBase.isEmpty() || normalizedTrack.isEmpty()) return null
        val basePrefix = "$normalizedBase/"
        if (!normalizedTrack.startsWith(basePrefix, ignoreCase = true)) return null
        val relative = normalizedTrack.substring(basePrefix.length)
        val slashIndex = relative.indexOf('/')
        if (slashIndex <= 0) return null
        return relative.substring(0, slashIndex).trim().takeIf { it.isNotEmpty() }
    }

    /**
     * Produces deduplicated candidate `_data` paths for MediaStore lookups covering
     * both `/storage/emulated/0/...` and `/sdcard/...` aliases.
     */
    fun candidateMediaStorePaths(rawPath: String): List<String> {
        val trimmed = rawPath.trim()
        if (trimmed.isEmpty()) return emptyList()
        val normalized = normalizeAndroidStoragePath(trimmed)
        val sdcardAlias = if (normalized.startsWith("/storage/emulated/0/")) {
            "/sdcard/" + normalized.removePrefix("/storage/emulated/0/")
        } else if (normalized == "/storage/emulated/0") {
            "/sdcard"
        } else {
            null
        }
        return listOfNotNull(normalized, sdcardAlias, trimmed)
            .filter { it.isNotEmpty() }
            .distinct()
    }

    fun isAudioFile(file: File): Boolean {
        return file.isFile && file.extension.lowercase(Locale.US) in AUDIO_EXTENSIONS
    }
}
