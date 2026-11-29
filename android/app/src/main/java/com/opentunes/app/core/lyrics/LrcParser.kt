package com.opentunes.app.core.lyrics

import java.io.File

data class LrcLine(
    val timeMs: Long,
    val text: String
)

data class ParsedLyrics(
    val lines: List<LrcLine>,
    val isSynced: Boolean,
    val plainFallback: List<String>
)

object LrcParser {
    private val timestampRegex = Regex("\\[(\\d{1,3}):(\\d{2})(?:[.:](\\d{1,3}))?\\]")
    private val offsetRegex = Regex("^\\[offset:([+-]?\\d+)\\]$", RegexOption.IGNORE_CASE)
    private val metadataTagRegex = Regex("^\\[[a-z]{1,12}:.*\\]$", RegexOption.IGNORE_CASE)

    fun parse(rawContent: String?): ParsedLyrics {
        if (rawContent.isNullOrBlank()) {
            return ParsedLyrics(lines = emptyList(), isSynced = false, plainFallback = emptyList())
        }

        val cleaned = rawContent.removePrefix("\uFEFF")
        val rawLines = cleaned.lineSequence().map { it.trim() }.toList()

        var offsetMs = 0L
        for (line in rawLines) {
            val offsetMatch = offsetRegex.matchEntire(line)
            if (offsetMatch != null) {
                offsetMs = offsetMatch.groupValues[1].toLongOrNull() ?: 0L
            }
        }

        val parsedSynced = mutableListOf<LrcLine>()
        val fallbackLines = mutableListOf<String>()

        for (line in rawLines) {
            if (line.isBlank()) continue
            val matches = timestampRegex.findAll(line).toList()
            if (matches.isNotEmpty()) {
                val text = timestampRegex.replace(line, "").trim()
                if (text.isNotEmpty()) {
                    for (m in matches) {
                        val min = m.groupValues[1].toLongOrNull() ?: 0L
                        val sec = m.groupValues[2].toLongOrNull() ?: 0L
                        val fracRaw = m.groupValues[3]
                        val ms = if (fracRaw.isNotEmpty()) {
                            fracRaw.padEnd(3, '0').take(3).toLongOrNull() ?: 0L
                        } else {
                            0L
                        }
                        val rawTimeMs = (min * 60_000L) + (sec * 1_000L) + ms
                        val adjustedTimeMs = (rawTimeMs - offsetMs).coerceAtLeast(0L)
                        parsedSynced.add(LrcLine(timeMs = adjustedTimeMs, text = text))
                    }
                }
            } else if (!metadataTagRegex.matches(line)) {
                fallbackLines.add(line)
            }
        }

        if (parsedSynced.isNotEmpty()) {
            val sorted = parsedSynced.sortedBy { it.timeMs }
            return ParsedLyrics(lines = sorted, isSynced = true, plainFallback = emptyList())
        }

        return ParsedLyrics(lines = emptyList(), isSynced = false, plainFallback = fallbackLines)
    }

    fun findActiveLineIndex(lines: List<LrcLine>, positionMs: Long): Int {
        if (lines.isEmpty() || positionMs < lines.first().timeMs) return -1
        var low = 0
        var high = lines.lastIndex
        var result = 0
        while (low <= high) {
            val mid = (low + high) ushr 1
            if (lines[mid].timeMs <= positionMs) {
                result = mid
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        return result
    }

    fun resolveLocalLrcFile(
        audioFile: File,
        titleHint: String? = null,
        artistHint: String? = null
    ): File? {
        val parent = audioFile.parentFile ?: return null
        if (!parent.exists() || !parent.isDirectory) return null

        val exact = File(parent, "${audioFile.nameWithoutExtension}.lrc")
        if (exact.isFile && exact.length() > 0L) return exact

        val lrcCandidates = parent.listFiles { file ->
            file.isFile && file.extension.equals("lrc", ignoreCase = true) && file.length() > 0L
        } ?: return null
        if (lrcCandidates.isEmpty()) return null

        val audioStem = audioFile.nameWithoutExtension
        lrcCandidates.firstOrNull { it.nameWithoutExtension.equals(audioStem, ignoreCase = true) }
            ?.let { return it }

        val strippedAudioStem = audioStem.replace(Regex("^\\d+\\s*-\\s*"), "")
        val normalizedAudio = normalizeKey(strippedAudioStem)
        val normalizedAudioWithSeq = normalizeKey(audioStem)

        val candidateTargets = buildList {
            if (normalizedAudioWithSeq.isNotEmpty()) add(normalizedAudioWithSeq)
            if (normalizedAudio.isNotEmpty()) add(normalizedAudio)
            if (!titleHint.isNullOrBlank()) {
                val t = normalizeKey(titleHint)
                val a = normalizeKey(artistHint.orEmpty())
                if (t.isNotEmpty() && a.isNotEmpty()) add("$t$a")
                if (t.isNotEmpty()) add(t)
            }
        }

        for (target in candidateTargets) {
            lrcCandidates.firstOrNull { lrc ->
                val normLrc = normalizeKey(lrc.nameWithoutExtension.replace(Regex("^\\d+\\s*-\\s*"), ""))
                normLrc == target || normLrc.contains(target)
            }?.let { return it }
        }

        return null
    }

    private fun normalizeKey(raw: String): String {
        return raw.lowercase().replace(Regex("[^a-z0-9]"), "")
    }
}
