package com.opentunes.app.service

import kotlin.random.Random

data class ShuffleStepNextResult(
    val nextIndex: Int?,
    val updatedSession: ShuffleSession
)

data class ShuffleStepPrevResult(
    val targetIndex: Int?,
    val updatedSession: ShuffleSession
)

data class ShuffleSession(
    val queueSize: Int,
    val shuffledOrder: List<Int>,
    val orderCursor: Int,
    val history: List<Int>,
    val historyCursor: Int
) {
    val currentQueueIndex: Int?
        get() = history.getOrNull(historyCursor)

    fun hasPrevious(): Boolean = historyCursor > 0

    fun peekNextIndex(repeatAll: Boolean): Int? {
        if (queueSize <= 0 || shuffledOrder.isEmpty()) return null
        if (historyCursor < history.lastIndex) {
            return history[historyCursor + 1]
        }
        val nextOrderCursor = orderCursor + 1
        if (nextOrderCursor < shuffledOrder.size) {
            return shuffledOrder[nextOrderCursor]
        }
        return if (repeatAll) shuffledOrder.firstOrNull() else null
    }

    fun stepNext(repeatAll: Boolean, random: Random = Random.Default): ShuffleStepNextResult {
        if (queueSize <= 0 || shuffledOrder.isEmpty()) {
            return ShuffleStepNextResult(null, this)
        }

        // Fast-forward along already recorded forward history when user previously swiped back
        if (historyCursor < history.lastIndex) {
            val nextHistoryCursor = historyCursor + 1
            val target = history[nextHistoryCursor]
            val syncedOrderCursor = shuffledOrder.indexOf(target).takeIf { it >= 0 } ?: orderCursor
            return ShuffleStepNextResult(
                nextIndex = target,
                updatedSession = copy(
                    historyCursor = nextHistoryCursor,
                    orderCursor = syncedOrderCursor
                )
            )
        }

        val nextOrderCursor = orderCursor + 1
        if (nextOrderCursor < shuffledOrder.size) {
            val target = shuffledOrder[nextOrderCursor]
            val newHistory = history + target
            return ShuffleStepNextResult(
                nextIndex = target,
                updatedSession = copy(
                    orderCursor = nextOrderCursor,
                    history = newHistory,
                    historyCursor = newHistory.lastIndex
                )
            )
        }

        if (!repeatAll) {
            return ShuffleStepNextResult(null, this)
        }

        val freshOrder = buildCycleAvoidingImmediateRepeat(queueSize, currentQueueIndex, random)
        val target = freshOrder.first()
        val newHistory = history + target
        return ShuffleStepNextResult(
            nextIndex = target,
            updatedSession = copy(
                shuffledOrder = freshOrder,
                orderCursor = 0,
                history = newHistory,
                historyCursor = newHistory.lastIndex
            )
        )
    }

    fun stepPrevious(repeatAll: Boolean): ShuffleStepPrevResult {
        if (historyCursor > 0) {
            val nextHistoryCursor = historyCursor - 1
            val target = history[nextHistoryCursor]
            val syncedOrderCursor = shuffledOrder.indexOf(target).takeIf { it >= 0 } ?: 0
            return ShuffleStepPrevResult(
                targetIndex = target,
                updatedSession = copy(
                    historyCursor = nextHistoryCursor,
                    orderCursor = syncedOrderCursor
                )
            )
        }

        if (repeatAll && shuffledOrder.size > 1) {
            val target = shuffledOrder.last()
            val newHistory = listOf(target) + history
            return ShuffleStepPrevResult(
                targetIndex = target,
                updatedSession = copy(
                    orderCursor = shuffledOrder.lastIndex,
                    history = newHistory,
                    historyCursor = 0
                )
            )
        }

        return ShuffleStepPrevResult(null, this)
    }

    fun onInsertPlayNext(insertedQueueIndex: Int, newQueueSize: Int): ShuffleSession {
        val shiftedOrder = shuffledOrder.map { if (it >= insertedQueueIndex) it + 1 else it }.toMutableList()
        val insertPos = (orderCursor + 1).coerceIn(0, shiftedOrder.size)
        shiftedOrder.add(insertPos, insertedQueueIndex)

        val trimmedHistory = history.take((historyCursor + 1).coerceAtLeast(0))
            .map { if (it >= insertedQueueIndex) it + 1 else it }

        return copy(
            queueSize = newQueueSize,
            shuffledOrder = shiftedOrder,
            history = trimmedHistory,
            historyCursor = trimmedHistory.lastIndex.coerceAtLeast(0)
        )
    }

    fun onAddToQueueEnd(insertedQueueIndex: Int, newQueueSize: Int): ShuffleSession {
        val shiftedOrder = shuffledOrder.map { if (it >= insertedQueueIndex) it + 1 else it } + insertedQueueIndex
        val shiftedHistory = history.map { if (it >= insertedQueueIndex) it + 1 else it }
        return copy(
            queueSize = newQueueSize,
            shuffledOrder = shiftedOrder,
            history = shiftedHistory
        )
    }

    fun onSelectQueueIndexManually(queueIndex: Int): ShuffleSession {
        if (queueIndex !in 0 until queueSize) return this
        if (currentQueueIndex == queueIndex) return this
        val activeHistory = history.take((historyCursor + 1).coerceAtLeast(0)) + queueIndex
        val mutableOrder = shuffledOrder.toMutableList()
        val existingIdx = mutableOrder.indexOf(queueIndex)
        val newOrderCursor = if (existingIdx >= 0) {
            existingIdx
        } else {
            val pos = (orderCursor + 1).coerceIn(0, mutableOrder.size)
            mutableOrder.add(pos, queueIndex)
            pos
        }
        return copy(
            shuffledOrder = mutableOrder,
            orderCursor = newOrderCursor,
            history = activeHistory,
            historyCursor = activeHistory.lastIndex
        )
    }

    fun onMoveQueueItem(fromIndex: Int, toIndex: Int): ShuffleSession {
        if (fromIndex !in 0 until queueSize || toIndex !in 0 until queueSize || fromIndex == toIndex) {
            return this
        }
        fun remap(idx: Int): Int = when {
            idx == fromIndex -> toIndex
            fromIndex < idx && toIndex >= idx -> idx - 1
            fromIndex > idx && toIndex <= idx -> idx + 1
            else -> idx
        }
        return copy(
            shuffledOrder = shuffledOrder.map(::remap),
            history = history.map(::remap)
        )
    }

    fun onRemoveQueueIndices(removedIndices: List<Int>, newQueueSize: Int): ShuffleSession {
        if (newQueueSize <= 0) {
            return create(queueSize = 0, startIndex = 0)
        }
        val removedSet = removedIndices.toSet()
        fun remapOrNull(oldIdx: Int): Int? {
            if (oldIdx in removedSet) return null
            val removedBefore = removedIndices.count { it < oldIdx }
            return oldIdx - removedBefore
        }

        val newOrder = shuffledOrder.mapNotNull(::remapOrNull).ifEmpty { (0 until newQueueSize).toList() }
        val newHistory = history.mapNotNull(::remapOrNull).ifEmpty { listOf(newOrder.first()) }
        val newHistoryCursor = historyCursor.coerceIn(0, newHistory.lastIndex)
        val activeTrack = newHistory[newHistoryCursor]
        val newOrderCursor = newOrder.indexOf(activeTrack).coerceAtLeast(0)

        return ShuffleSession(
            queueSize = newQueueSize,
            shuffledOrder = newOrder,
            orderCursor = newOrderCursor,
            history = newHistory,
            historyCursor = newHistoryCursor
        )
    }

    companion object {
        fun create(
            queueSize: Int,
            startIndex: Int,
            shuffledOrder: List<Int>? = null,
            random: Random = Random.Default
        ): ShuffleSession {
            if (queueSize <= 0) {
                return ShuffleSession(0, emptyList(), 0, emptyList(), -1)
            }
            val safeStart = startIndex.coerceIn(0, queueSize - 1)
            val order = if (shuffledOrder != null && shuffledOrder.size == queueSize) {
                shuffledOrder
            } else {
                val others = (0 until queueSize).filter { it != safeStart }.shuffled(random)
                listOf(safeStart) + others
            }
            val cursor = order.indexOf(safeStart).coerceAtLeast(0)
            return ShuffleSession(
                queueSize = queueSize,
                shuffledOrder = order,
                orderCursor = cursor,
                history = listOf(safeStart),
                historyCursor = 0
            )
        }

        private fun buildCycleAvoidingImmediateRepeat(
            queueSize: Int,
            lastPlayedIndex: Int?,
            random: Random
        ): List<Int> {
            val base = (0 until queueSize).shuffled(random)
            if (queueSize > 1 && lastPlayedIndex != null && base.first() == lastPlayedIndex) {
                val rotated = base.toMutableList()
                val first = rotated.removeAt(0)
                rotated.add(first)
                return rotated
            }
            return base
        }
    }
}
