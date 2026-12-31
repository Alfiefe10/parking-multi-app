package com.alfiefe.parking

import com.alfiefe.parking.model.Place
import com.alfiefe.parking.rules.Capture
import com.alfiefe.parking.rules.bearingTo
import com.alfiefe.parking.rules.distanceTo
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CaptureTest {
    private val left = 100_000L

    @Test
    fun aNearFixBeatsAPreciseLateOne() {
        val soon = Place(40.0, 0.0, accuracyM = 12.0, at = left + 2_000)
        val late = Place(40.001, 0.0, accuracyM = 4.0, at = left + 40_000)
        val capture = Capture(left, listOf(late, soon))
        assertEquals(soon, capture.best)
        assertTrue(capture.isGoodEnough)
    }

    @Test
    fun aFixTakenAtSpeedBeforeStoppingLosesValue() {
        val driving = Place(40.0, 0.0, accuracyM = 5.0, at = left - 20_000, speedMps = 14.0)
        val stopped = Place(40.002, 0.0, accuracyM = 30.0, at = left + 5_000)
        assertEquals(stopped, Capture(left, listOf(driving, stopped)).best)
    }

    @Test
    fun walkingAwayIsNotDriving() {
        val walk = (0..8).map { Place(40.0 + it * 0.00006, 0.0, 5.0, left + it * 5_000L, speedMps = 1.4) }
        assertFalse(Capture(left, walk).isMoving)
    }

    @Test
    fun noFixes() {
        assertNull(Capture(left, emptyList()).best)
        assertFalse(Capture(left, emptyList()).isGoodEnough)
        assertFalse(Capture(left, emptyList()).isMoving)
    }

    @Test
    fun distanceAndBearing() {
        val a = Place(40.0, 0.0)
        assertEquals(111.2, a.distanceTo(Place(40.001, 0.0)), 0.5)
        assertEquals(0.0, a.bearingTo(Place(41.0, 0.0)), 0.01)
        assertEquals(90.0, a.bearingTo(Place(40.0, 0.001)), 0.01)
    }
}
