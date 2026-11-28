package com.opentunes.app.core.library

import com.opentunes.app.core.models.TrackMetadata
import java.io.File

object PlaylistOrderLogic {

    fun trackIdentityKey(track: TrackMetadata): String {
        return track.sourceUrl?.takeIf { it.isNotBlank() }
            ?: track.sourceId?.takeIf { it.isNotBlank() }
            ?: track.title
    }

    fun isPathInsideDirectory(baseDir: File, targetFile: File): Boolean {
        val baseCanonical = baseDir.canonicalFile
        val targetCanonical = targetFile.canonicalFile
        if (targetCanonical == baseCanonical) return false
        val basePrefix = baseCanonical.path.let { if (it.endsWith(File.separator)) it else "$it${File.separator}" }
        return targetCanonical.path.startsWith(basePrefix)
    }

    fun applyOrderAndExclusions(
        tracks: List<TrackMetadata>,
        savedOrderKeys: List<String>,
        excludedKeys: Set<String>
    ): List<TrackMetadata> {
        val excludedNames = excludedKeys.mapNotNull { key ->
            File(key).name.takeIf { it.isNotBlank() }
        }.toSet()

        val visible = tracks.filterNot { track ->
            val key = trackIdentityKey(track)
            val fileName = track.sourceUrl?.let { File(it).name }
            key in excludedKeys ||
                (fileName != null && (fileName in excludedKeys || fileName in excludedNames))
        }
        if (savedOrderKeys.isEmpty()) return visible

        val rankByKey = HashMap<String, Int>(savedOrderKeys.size * 2)
        savedOrderKeys.forEachIndexed { index, key ->
            rankByKey.putIfAbsent(key, index)
            val name = File(key).name
            if (name.isNotBlank()) {
                rankByKey.putIfAbsent(name, index)
            }
        }

        return visible.withIndex().sortedWith(
            compareBy<IndexedValue<TrackMetadata>> { indexed ->
                val key = trackIdentityKey(indexed.value)
                val fileName = indexed.value.sourceUrl?.let { File(it).name }
                rankByKey[key] ?: fileName?.let { rankByKey[it] } ?: Int.MAX_VALUE
            }.thenBy { it.index }
        ).map { it.value }
    }

    fun moveTrack(tracks: List<TrackMetadata>, fromIndex: Int, toIndex: Int): List<TrackMetadata> {
        if (fromIndex !in tracks.indices || toIndex !in tracks.indices || fromIndex == toIndex) {
            return tracks
        }
        val mutable = tracks.toMutableList()
        val item = mutable.removeAt(fromIndex)
        mutable.add(toIndex, item)
        return mutable
    }
}
