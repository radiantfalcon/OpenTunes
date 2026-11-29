package com.opentunes.app.core.lyrics

import java.io.File
import kotlin.math.max

data class LyricWord(
    val text: String,
    val startMs: Long,
    val endMs: Long
)

data class LrcLine(
    val timeMs: Long,
    val text: String,
    val endMs: Long = timeMs + 3_500L,
    val words: List<LyricWord> = emptyList()
)

data class ParsedLyrics(
    val lines: List<LrcLine>,
    val isSynced: Boolean,
    val plainFallback: List<String>
)

object LrcParser {
    private val lineTimestampRegex = Regex("\\[(\\d{1,3}):(\\d{2})(?:[.:](\\d{1,3}))?\\]")
    private val inlineWordTagRegex = Regex("<(\\d{1,3}):(\\d{2})(?:[.:](\\d{1,3}))?>")
    private val offsetRegex = Regex("^\\[offset:([+-]?\\d+)\\]$", RegexOption.IGNORE_CASE)
    private val metadataTagRegex = Regex("^\\[[a-z]{1,12}:.*\\]$", RegexOption.IGNORE_CASE)
    private val whitespaceRegex = Regex("\\s+")
    private val leadingTrackNumberRegex = Regex("^\\d+\\s*-\\s*")
    private val nonAlnumRegex = Regex("[^a-z0-9]")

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

        val rawParsed = mutableListOf<LrcLine>()
        val fallbackLines = mutableListOf<String>()

        for (line in rawLines) {
            if (line.isBlank()) continue
            val matches = lineTimestampRegex.findAll(line).toList()
            if (matches.isNotEmpty()) {
                val body = lineTimestampRegex.replace(line, "").trim()
                val explicitWords = parseInlineWordTags(body, offsetMs)
                val cleanText = inlineWordTagRegex.replace(body, "").trim()

                if (cleanText.isNotEmpty()) {
                    for (m in matches) {
                        val adjustedTimeMs = parseTagMs(m, offsetMs)
                        val lineWords = if (explicitWords.isNotEmpty() && matches.size == 1) {
                            explicitWords
                        } else if (explicitWords.isNotEmpty()) {
                            // Adjust repeated chorus tags relative to each line timestamp
                            val delta = adjustedTimeMs - explicitWords.first().startMs
                            explicitWords.map { w ->
                                w.copy(
                                    startMs = (w.startMs + delta).coerceAtLeast(0L),
                                    endMs = (w.endMs + delta).coerceAtLeast(0L)
                                )
                            }
                        } else {
                            emptyList()
                        }
                        rawParsed.add(
                            LrcLine(
                                timeMs = adjustedTimeMs,
                                text = cleanText,
                                endMs = lineWords.lastOrNull()?.endMs ?: (adjustedTimeMs + 3_500L),
                                words = lineWords
                            )
                        )
                    }
                }
            } else if (!metadataTagRegex.matches(line)) {
                fallbackLines.add(line)
            }
        }

        if (rawParsed.isNotEmpty()) {
            val sorted = rawParsed.sortedBy { it.timeMs }
            val enriched = enrichLinesWithWordTimings(sorted)
            return ParsedLyrics(lines = enriched, isSynced = true, plainFallback = emptyList())
        }

        return ParsedLyrics(lines = emptyList(), isSynced = false, plainFallback = fallbackLines)
    }

    private fun parseTagMs(match: MatchResult, offsetMs: Long): Long {
        val min = match.groupValues[1].toLongOrNull() ?: 0L
        val sec = match.groupValues[2].toLongOrNull() ?: 0L
        val fracRaw = match.groupValues[3]
        val ms = if (fracRaw.isNotEmpty()) {
            fracRaw.padEnd(3, '0').take(3).toLongOrNull() ?: 0L
        } else {
            0L
        }
        val rawTimeMs = (min * 60_000L) + (sec * 1_000L) + ms
        return (rawTimeMs - offsetMs).coerceAtLeast(0L)
    }

    private fun parseInlineWordTags(body: String, offsetMs: Long): List<LyricWord> {
        val matches = inlineWordTagRegex.findAll(body).toList()
        if (matches.isEmpty()) return emptyList()

        val tokens = mutableListOf<Pair<Long, String>>()
        for (i in matches.indices) {
            val match = matches[i]
            val startMs = parseTagMs(match, offsetMs)
            val contentStart = match.range.last + 1
            val contentEnd = if (i + 1 < matches.size) matches[i + 1].range.first else body.length
            val segment = body.substring(contentStart, contentEnd)
            if (segment.isNotBlank()) {
                tokens.add(startMs to segment)
            } else if (i == matches.lastIndex) {
                // Optional trailing end tag `<mm:ss.xx>` provides closing endMs for the last word
                tokens.add(startMs to "")
            }
        }

        if (tokens.isEmpty()) return emptyList()
        val result = mutableListOf<LyricWord>()
        for (i in tokens.indices) {
            val (startMs, segment) = tokens[i]
            if (segment.isEmpty()) continue
            val nextStart = tokens.getOrNull(i + 1)?.first
            val endMs = if (nextStart != null && nextStart > startMs) {
                nextStart
            } else {
                startMs + (segment.trim().length * 95L).coerceIn(240L, 900L)
            }
            val normalizedText = if (i < tokens.lastIndex && tokens[i + 1].second.isNotEmpty() && !segment.endsWith(" ")) {
                "$segment "
            } else if (segment.trimEnd() == segment) {
                segment
            } else {
                segment.trimEnd() + " "
            }
            result.add(LyricWord(text = normalizedText, startMs = startMs, endMs = endMs))
        }
        // Trim trailing whitespace on very last visible word
        if (result.isNotEmpty()) {
            val last = result.last()
            result[result.lastIndex] = last.copy(text = last.text.trimEnd())
        }
        return result
    }

    private fun enrichLinesWithWordTimings(sortedLines: List<LrcLine>): List<LrcLine> {
        return sortedLines.mapIndexed { idx, line ->
            val nextStart = sortedLines.getOrNull(idx + 1)?.timeMs
            if (line.words.isNotEmpty()) {
                val endMs = line.words.last().endMs.coerceAtLeast(line.timeMs + 400L)
                line.copy(endMs = endMs)
            } else {
                val words = generateWeightedWordTimings(
                    text = line.text,
                    startMs = line.timeMs,
                    nextLineStartMs = nextStart
                )
                val endMs = words.lastOrNull()?.endMs ?: (line.timeMs + 3_200L)
                line.copy(endMs = endMs, words = words)
            }
        }
    }

    /**
     * Distributes line duration smoothly across space-delimited words weighted by character length,
     * vowel density, and trailing punctuation pauses when only line-level LRC timestamps exist.
     */
    fun generateWeightedWordTimings(
        text: String,
        startMs: Long,
        nextLineStartMs: Long?
    ): List<LyricWord> {
        val rawTokens = text.trim().split(whitespaceRegex).filter { it.isNotEmpty() }
        if (rawTokens.isEmpty()) return emptyList()

        val defaultSpanMs = (rawTokens.size * 440L + 750L).coerceIn(1_400L, 5_600L)
        val vocalSpanMs = if (nextLineStartMs != null && nextLineStartMs > startMs) {
            val rawGap = nextLineStartMs - startMs
            val capForInstrumentals = max(2_200L, rawTokens.size * 520L + 1_600L).coerceAtMost(7_200L)
            val usableGap = if (rawGap > 420L) rawGap - 70L else rawGap
            usableGap.coerceIn(320L, capForInstrumentals)
        } else {
            defaultSpanMs
        }

        val weights = DoubleArray(rawTokens.size) { idx ->
            val token = rawTokens[idx]
            val coreLen = token.count { it.isLetterOrDigit() }.coerceAtLeast(1)
            val vowels = token.count { it.lowercaseChar() in "aeiouy" }
            val punctBonus = when {
                token.endsWith(".") || token.endsWith("!") || token.endsWith("?") -> 0.55
                token.endsWith(",") || token.endsWith(";") || token.endsWith(":") -> 0.35
                else -> 0.0
            }
            0.65 + (coreLen * 0.45) + (vowels * 0.25) + punctBonus
        }

        val totalWeight = weights.sum().coerceAtLeast(1.0)
        val result = ArrayList<LyricWord>(rawTokens.size)
        var cursorDouble = startMs.toDouble()
        val endMsTotal = startMs + vocalSpanMs

        for (i in rawTokens.indices) {
            val wordStart = if (i == 0) startMs else result[i - 1].endMs
            val shareMs = (weights[i] / totalWeight) * vocalSpanMs.toDouble()
            cursorDouble += shareMs
            val wordEnd = if (i == rawTokens.lastIndex) {
                endMsTotal.coerceAtLeast(wordStart + 40L)
            } else {
                cursorDouble.toLong().coerceIn(wordStart + 40L, endMsTotal)
            }
            val displayWord = if (i < rawTokens.lastIndex) "${rawTokens[i]} " else rawTokens[i]
            result.add(LyricWord(text = displayWord, startMs = wordStart, endMs = wordEnd))
        }
        return result
    }

    fun computeWordFillProgress(word: LyricWord, positionMs: Long): Float {
        if (positionMs <= word.startMs) return 0f
        if (positionMs >= word.endMs || word.endMs <= word.startMs) return 1f
        return ((positionMs - word.startMs).toFloat() / (word.endMs - word.startMs).toFloat()).coerceIn(0f, 1f)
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

        val strippedAudioStem = audioStem.replace(leadingTrackNumberRegex, "")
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
                val normLrc = normalizeKey(lrc.nameWithoutExtension.replace(leadingTrackNumberRegex, ""))
                normLrc == target || normLrc.contains(target)
            }?.let { return it }
        }

        return null
    }

    private fun normalizeKey(raw: String): String {
        return raw.lowercase().replace(nonAlnumRegex, "")
    }
}
