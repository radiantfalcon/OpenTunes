package com.opentunes.app.service

import com.opentunes.app.core.models.TrackMetadata

data class QueueState(
    val tracks: List<TrackMetadata> = emptyList(),
    val currentIndex: Int = -1
)

data class QueueMutationResult(
    val newState: QueueState,
    val insertedAtIndex: Int,
    val shouldStartPlaying: Boolean
)

data class QueueRemovalResult(
    val newState: QueueState,
    val removedIndices: List<Int>,
    val currentTrackChanged: Boolean
)

object PlaybackQueueReducer {

    fun playNext(state: QueueState, track: TrackMetadata): QueueMutationResult {
        if (state.tracks.isEmpty() || state.currentIndex !in state.tracks.indices) {
            return QueueMutationResult(
                newState = QueueState(tracks = listOf(track), currentIndex = 0),
                insertedAtIndex = 0,
                shouldStartPlaying = true
            )
        }
        val insertIndex = (state.currentIndex + 1).coerceIn(0, state.tracks.size)
        val mutable = state.tracks.toMutableList()
        mutable.add(insertIndex, track)
        return QueueMutationResult(
            newState = state.copy(tracks = mutable),
            insertedAtIndex = insertIndex,
            shouldStartPlaying = false
        )
    }

    fun addToQueue(state: QueueState, track: TrackMetadata): QueueMutationResult {
        if (state.tracks.isEmpty() || state.currentIndex !in state.tracks.indices) {
            return QueueMutationResult(
                newState = QueueState(tracks = listOf(track), currentIndex = 0),
                insertedAtIndex = 0,
                shouldStartPlaying = true
            )
        }
        val insertIndex = state.tracks.size
        val mutable = state.tracks.toMutableList()
        mutable.add(track)
        return QueueMutationResult(
            newState = state.copy(tracks = mutable),
            insertedAtIndex = insertIndex,
            shouldStartPlaying = false
        )
    }

    fun moveItem(state: QueueState, fromIndex: Int, toIndex: Int): QueueState {
        if (fromIndex !in state.tracks.indices || toIndex !in state.tracks.indices || fromIndex == toIndex) {
            return state
        }
        val mutable = state.tracks.toMutableList()
        val moved = mutable.removeAt(fromIndex)
        mutable.add(toIndex, moved)

        val newCurrentIndex = when {
            state.currentIndex !in state.tracks.indices -> state.currentIndex
            state.currentIndex == fromIndex -> toIndex
            fromIndex < state.currentIndex && toIndex >= state.currentIndex -> state.currentIndex - 1
            fromIndex > state.currentIndex && toIndex <= state.currentIndex -> state.currentIndex + 1
            else -> state.currentIndex
        }
        return QueueState(tracks = mutable, currentIndex = newCurrentIndex)
    }

    fun removeTrack(state: QueueState, matchPredicate: (TrackMetadata) -> Boolean): QueueRemovalResult {
        if (state.tracks.isEmpty()) {
            return QueueRemovalResult(state, emptyList(), currentTrackChanged = false)
        }
        val removedIndices = mutableListOf<Int>()
        val remaining = mutableListOf<TrackMetadata>()
        var removedBeforeCurrent = 0
        var currentRemoved = false

        state.tracks.forEachIndexed { index, track ->
            if (matchPredicate(track)) {
                removedIndices.add(index)
                if (index == state.currentIndex) {
                    currentRemoved = true
                } else if (index < state.currentIndex) {
                    removedBeforeCurrent++
                }
            } else {
                remaining.add(track)
            }
        }

        if (removedIndices.isEmpty()) {
            return QueueRemovalResult(state, emptyList(), currentTrackChanged = false)
        }

        val nextIndex = when {
            remaining.isEmpty() -> -1
            state.currentIndex !in state.tracks.indices -> -1
            currentRemoved -> (state.currentIndex - removedBeforeCurrent).coerceIn(0, remaining.lastIndex)
            else -> (state.currentIndex - removedBeforeCurrent).coerceIn(0, remaining.lastIndex)
        }

        return QueueRemovalResult(
            newState = QueueState(tracks = remaining, currentIndex = nextIndex),
            removedIndices = removedIndices,
            currentTrackChanged = currentRemoved
        )
    }
}
