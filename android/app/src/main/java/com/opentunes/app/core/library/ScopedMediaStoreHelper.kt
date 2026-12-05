package com.opentunes.app.core.library

import android.content.ContentUris
import android.content.Context
import android.content.IntentSender
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

data class ScopedDeleteBatchResult(
    val deletedCount: Int,
    val deletedPaths: Set<String>,
    val pendingIntentSender: IntentSender?,
    val pendingPaths: Set<String>
)

object ScopedMediaStoreHelper {

    suspend fun deleteAudioFilesOrRequestPermission(
        context: Context?,
        files: List<File>
    ): ScopedDeleteBatchResult = withContext(Dispatchers.IO) {
        if (files.isEmpty()) {
            return@withContext ScopedDeleteBatchResult(0, emptySet(), null, emptySet())
        }

        val deletedPaths = linkedSetOf<String>()
        var deletedCount = 0
        val remaining = mutableListOf<File>()

        for (file in files) {
            if (!file.exists()) {
                deletedPaths.add(file.absolutePath)
                continue
            }
            if (runCatching { file.delete() }.getOrDefault(false) || !file.exists()) {
                deletedCount++
                deletedPaths.add(file.absolutePath)
            } else {
                remaining.add(file)
            }
        }

        if (remaining.isEmpty() || context == null) {
            return@withContext ScopedDeleteBatchResult(
                deletedCount = deletedCount,
                deletedPaths = deletedPaths,
                pendingIntentSender = null,
                pendingPaths = remaining.map { it.absolutePath }.toSet()
            )
        }

        var pathToUri = queryAudioUrisForFiles(context, remaining)
        val unindexed = remaining.filter { file -> resolveUriForFile(file, pathToUri) == null }
        if (unindexed.isNotEmpty()) {
            scanFilesAndAwait(context, unindexed)
            pathToUri = queryAudioUrisForFiles(context, remaining)
        }

        val pendingUris = mutableListOf<Uri>()
        val pendingPaths = linkedSetOf<String>()

        for (file in remaining) {
            val uri = resolveUriForFile(file, pathToUri)
            if (uri == null) {
                pendingPaths.add(file.absolutePath)
                continue
            }
            val directMediaDeleted = try {
                context.contentResolver.delete(uri, null, null) > 0 && !file.exists()
            } catch (_: SecurityException) {
                false
            } catch (_: Exception) {
                false
            }
            if (directMediaDeleted || !file.exists()) {
                deletedCount++
                deletedPaths.add(file.absolutePath)
            } else {
                pendingUris.add(uri)
                pendingPaths.add(file.absolutePath)
            }
        }

        val pendingIntentSender = if (
            pendingUris.isNotEmpty() &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
        ) {
            runCatching {
                MediaStore.createDeleteRequest(context.contentResolver, pendingUris).intentSender
            }.getOrNull()
        } else {
            null
        }

        ScopedDeleteBatchResult(
            deletedCount = deletedCount,
            deletedPaths = deletedPaths,
            pendingIntentSender = pendingIntentSender,
            pendingPaths = if (pendingIntentSender != null) pendingPaths else emptySet()
        )
    }

    fun tryDeleteSidecarFile(context: Context?, file: File): Boolean {
        if (!file.exists()) return false
        if (runCatching { file.delete() }.getOrDefault(false) || !file.exists()) {
            return true
        }
        if (context == null) return false
        val candidates = (
            LibraryScanLogic.candidateMediaStorePaths(file.absolutePath) +
                runCatching { LibraryScanLogic.candidateMediaStorePaths(file.canonicalPath) }.getOrDefault(emptyList())
            ).distinct()
        if (candidates.isEmpty()) return false
        val placeholders = candidates.joinToString(",") { "?" }
        val selection = "${MediaStore.Files.FileColumns.DATA} IN ($placeholders)"
        return runCatching {
            context.contentResolver.delete(
                MediaStore.Files.getContentUri("external"),
                selection,
                candidates.toTypedArray()
            ) > 0 && !file.exists()
        }.getOrDefault(false)
    }

    private fun resolveUriForFile(file: File, pathToUri: Map<String, Uri>): Uri? {
        val candidates = (
            LibraryScanLogic.candidateMediaStorePaths(file.absolutePath) +
                runCatching { LibraryScanLogic.candidateMediaStorePaths(file.canonicalPath) }.getOrDefault(emptyList())
            ).distinct()
        for (candidate in candidates) {
            pathToUri[LibraryScanLogic.normalizeAndroidStoragePath(candidate).lowercase()]?.let { return it }
        }
        return null
    }

    private fun queryAudioUrisForFiles(context: Context, files: List<File>): Map<String, Uri> {
        val allCandidates = files.flatMap { file ->
            LibraryScanLogic.candidateMediaStorePaths(file.absolutePath) +
                runCatching { LibraryScanLogic.candidateMediaStorePaths(file.canonicalPath) }.getOrDefault(emptyList())
        }.distinct()
        if (allCandidates.isEmpty()) return emptyMap()

        val result = HashMap<String, Uri>(allCandidates.size)
        val projection = arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.DATA)

        // Chunk IN (...) clauses cleanly to stay well below SQLite's bind parameter limit.
        allCandidates.chunked(200).forEach { chunk ->
            val placeholders = chunk.joinToString(",") { "?" }
            val selection = "${MediaStore.Audio.Media.DATA} IN ($placeholders)"
            runCatching {
                context.contentResolver.query(
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    projection,
                    selection,
                    chunk.toTypedArray(),
                    null
                )?.use { cursor ->
                    val idCol = cursor.getColumnIndex(MediaStore.Audio.Media._ID)
                    val dataCol = cursor.getColumnIndex(MediaStore.Audio.Media.DATA)
                    if (idCol < 0 || dataCol < 0) return@use
                    while (cursor.moveToNext()) {
                        val id = cursor.getLong(idCol)
                        val data = cursor.getString(dataCol) ?: continue
                        val uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
                        result[LibraryScanLogic.normalizeAndroidStoragePath(data).lowercase()] = uri
                    }
                }
            }
        }
        return result
    }

    private suspend fun scanFilesAndAwait(context: Context, files: List<File>) {
        val paths = files.map { it.absolutePath }.distinct().toTypedArray()
        if (paths.isEmpty()) return
        val remaining = AtomicInteger(paths.size)
        val deferred = CompletableDeferred<Unit>()
        MediaScannerConnection.scanFile(context, paths, null) { _, _ ->
            if (remaining.decrementAndGet() <= 0 && !deferred.isCompleted) {
                deferred.complete(Unit)
            }
        }
        withTimeoutOrNull(3_000L) {
            deferred.await()
        }
    }
}
