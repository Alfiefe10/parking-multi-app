package com.alfiefe.parking.rules

import com.alfiefe.parking.model.Place
import kotlin.math.abs
import kotlin.math.max

private const val WALKING_MPS = 1.4
private const val DRIVING_MPS = 5.0
private const val MOVED_M = 150.0

/** Cuánto se puede haber alejado esta posición del coche, en metros. */
fun Place.errorAt(leftCarAt: Long): Double {
    val seconds = abs(at - leftCarAt) / 1000.0
    // Antes de bajarte la distancia la marca el coche; después, tus pasos.
    val speed = if (at < leftCarAt) max(speedMps ?: 0.0, WALKING_MPS) else WALKING_MPS
    return (accuracyM ?: UNKNOWN_ACCURACY_M) + speed * seconds
}

private const val UNKNOWN_ACCURACY_M = 100.0

/**
 * Lo medido desde que el móvil se separó del coche. La mejor posición no es la
 * más precisa: a los 40 s puedes estar a 50 m del coche.
 */
class Capture(val leftCarAt: Long, val fixes: List<Place>, val bluetoothOn: Boolean = true) {

    val best: Place? get() = fixes.minByOrNull { it.errorAt(leftCarAt) }

    /** Ya no compensa seguir esperando otra posición. */
    val isGoodEnough: Boolean get() = best?.let { it.errorAt(leftCarAt) <= GOOD_ENOUGH_M } ?: false

    /** El móvil sigue en marcha: se cortó el Bluetooth, no has aparcado. */
    val isMoving: Boolean
        get() {
            val after = fixes.filter { it.at >= leftCarAt }.sortedBy { it.at }
            val twoFast = after.zipWithNext().any { (a, b) ->
                (a.speedMps ?: 0.0) >= DRIVING_MPS && (b.speedMps ?: 0.0) >= DRIVING_MPS
            }
            val first = after.firstOrNull() ?: return false
            val wentFar = after.any {
                first.distanceTo(it) - (first.accuracyM ?: 0.0) - (it.accuracyM ?: 0.0) > MOVED_M
            }
            return twoFast || wentFar
        }

    companion object {
        const val GOOD_ENOUGH_M = 15.0
        const val MAX_MS = 45_000L
    }
}
