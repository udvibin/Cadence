package com.cadence.app

import com.cadence.app.ui.components.HapticWheelMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HapticWheelMathTest {

    @Test
    fun minutesWheelWraps59To0And0To59() {
        val size = 60
        assertEquals(0, HapticWheelMath.actualIndexFromVirtual(60, size))
        assertEquals(59, HapticWheelMath.actualIndexFromVirtual(-1, size))
        assertEquals(0, HapticWheelMath.actualIndexFromVirtual(120, size))
        assertEquals(59, HapticWheelMath.actualIndexFromVirtual(59, size))
    }

    @Test
    fun hoursWheelWraps12To0And0To12() {
        val size = 13 // 0..12 inclusive
        assertEquals(0, HapticWheelMath.actualIndexFromVirtual(13, size))
        assertEquals(12, HapticWheelMath.actualIndexFromVirtual(-1, size))
    }

    @Test
    fun initialTopVirtualIndexPlacesInitialActualValueInCenterSlot() {
        for (size in listOf(11, 13, 60, 121)) {
            for (initial in listOf(0, 1, size / 2, size - 1)) {
                val top = HapticWheelMath.initialTopVirtualIndex(size, initial)
                val centerVirtual = top + 1
                assertEquals(initial, HapticWheelMath.actualIndexFromVirtual(centerVirtual, size))
                assertTrue(top > size * 10)
            }
        }
    }

    @Test
    fun shortestDeltaPicksShortestCircularPath() {
        assertEquals(3, HapticWheelMath.shortestDelta(58, 1, 60))
        assertEquals(-3, HapticWheelMath.shortestDelta(1, 58, 60))
        assertEquals(0, HapticWheelMath.shortestDelta(15, 15, 60))
        assertEquals(-1, HapticWheelMath.shortestDelta(0, 12, 13))
        assertEquals(1, HapticWheelMath.shortestDelta(12, 0, 13))
    }
}
