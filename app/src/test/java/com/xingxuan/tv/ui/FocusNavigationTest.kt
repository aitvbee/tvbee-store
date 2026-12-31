package com.xingxuan.tv.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import kotlinx.coroutines.CoroutineScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.coroutines.EmptyCoroutineContext

class FocusNavigationTest {
    @Test
    fun verticalMovesStayInTheAdjacentRow() {
        for (count in 1..95) {
            for (index in 0 until count) {
                for (step in listOf(-1, 1)) {
                    val next = adjacentGridIndex(index, step, 4, count)
                    val row = index / 4 + step
                    if (row !in 0..(count - 1) / 4) {
                        assertNull(next)
                    } else {
                        requireNotNull(next)
                        assertEquals(row, next / 4)
                        assertTrue(next % 4 == index % 4 || next == count - 1)
                    }
                }
            }
        }
    }

    @Test
    fun burstsAreCoalescedAndReversalsAreImmediate() {
        val controller = EdgeBounceController(CoroutineScope(EmptyCoroutineContext))
        assertTrue(controller.acceptDirection(Key.DirectionDown, 1000, false))
        assertTrue(!controller.acceptDirection(Key.DirectionDown, 1010, false))
        assertTrue(!controller.acceptDirection(Key.DirectionDown, 1060, true))
        assertTrue(controller.acceptDirection(Key.DirectionDown, 1090, true))
        assertTrue(controller.acceptDirection(Key.DirectionUp, 1091, false))
    }

    @Test
    fun flightFollowsScrollAndBounceWithoutASecondSpring() {
        val start = FrameBounds(Rect(10f, 15f, 300f, 95f), 40f)
        val end = FrameBounds(Rect(60f, 350f, 500f, 620f), 18f)
        val offset = Offset(7f, -130f)
        val live = end.copy(rect = end.rect.translate(offset))
        assertEquals(start, end.inFlight(start, end, 0f))
        assertEquals(live, live.inFlight(start, end, 1f))
        val mid = end.inFlight(start, end, 0.5f)
        assertEquals(FrameBounds(Rect(35f, 182.5f, 400f, 357.5f), 29f), mid)
        assertEquals(mid.copy(rect = mid.rect.translate(offset)), live.inFlight(start, end, 0.5f))
        // A new press in mid-flight starts where the last frame was drawn.
        assertEquals(mid, start.inFlight(mid, start, 0f))
    }
}
