package com.opentunes.app.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShuffleHistoryTest {

    @Test
    fun `shuffle next advances through shuffled order and previous walks exact back history`() {
        var session = ShuffleSession.create(
            queueSize = 5,
            startIndex = 2,
            shuffledOrder = listOf(2, 4, 0, 3, 1)
        )

        // Advance: 2 -> 4 -> 0
        val step1 = session.stepNext(repeatAll = false)
        assertEquals(4, step1.nextIndex)
        session = step1.updatedSession

        val step2 = session.stepNext(repeatAll = false)
        assertEquals(0, step2.nextIndex)
        session = step2.updatedSession

        // Swipe right (Previous) must trace exact history: 0 -> 4 -> 2
        val back1 = session.stepPrevious(repeatAll = false)
        assertEquals(4, back1.targetIndex)
        session = back1.updatedSession

        val back2 = session.stepPrevious(repeatAll = false)
        assertEquals(2, back2.targetIndex)
        session = back2.updatedSession

        // At beginning of history, previous returns null (or start index)
        val atStart = session.stepPrevious(repeatAll = false)
        assertNull(atStart.targetIndex)

        // Swiping forward again resumes along shuffled order: 2 -> 4 -> 0 -> 3
        val fwd1 = session.stepNext(repeatAll = false)
        assertEquals(4, fwd1.nextIndex)
    }

    @Test
    fun `playNext insertion while shuffled plays immediately on next and updates indices`() {
        var session = ShuffleSession.create(
            queueSize = 4,
            startIndex = 1,
            shuffledOrder = listOf(1, 3, 0, 2)
        )
        // Queue inserts a track at index 2 (after current=1). Existing indices >= 2 shift +1.
        session = session.onInsertPlayNext(insertedQueueIndex = 2, newQueueSize = 5)
        val next = session.stepNext(repeatAll = false)
        assertEquals(2, next.nextIndex)
        session = next.updatedSession

        // Back goes back to 1
        val prev = session.stepPrevious(repeatAll = false)
        assertEquals(1, prev.targetIndex)
    }

    @Test
    fun `stepNext at end wraps cleanly when repeatAll is true`() {
        var session = ShuffleSession.create(
            queueSize = 2,
            startIndex = 0,
            shuffledOrder = listOf(0, 1)
        )
        val s1 = session.stepNext(repeatAll = true)
        assertEquals(1, s1.nextIndex)
        session = s1.updatedSession

        val s2 = session.stepNext(repeatAll = true)
        assertTrue(s2.nextIndex in 0..1)
    }

    @Test
    fun `peekNextIndex predicts forward history then shuffled order and repeatAll without mutating`() {
        var session = ShuffleSession.create(
            queueSize = 3,
            startIndex = 1,
            shuffledOrder = listOf(1, 2, 0)
        )
        assertEquals(2, session.peekNextIndex(repeatAll = false))

        session = session.stepNext(repeatAll = false).updatedSession // -> 2
        assertEquals(0, session.peekNextIndex(repeatAll = false))

        session = session.stepPrevious(repeatAll = false).updatedSession // back -> 1
        assertEquals(2, session.peekNextIndex(repeatAll = false))

        session = session.stepNext(repeatAll = false).updatedSession // forward -> 2
        session = session.stepNext(repeatAll = false).updatedSession // -> 0 (last)
        assertNull(session.peekNextIndex(repeatAll = false))
        assertEquals(1, session.peekNextIndex(repeatAll = true))
    }
}
