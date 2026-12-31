package com.alfiefe.parking.rules

import com.alfiefe.parking.model.Doubt
import com.alfiefe.parking.model.Origin
import com.alfiefe.parking.model.Parking
import com.alfiefe.parking.model.ParkingStatus

/** Qué hacer con el aparcamiento provisional cuando termina la medición. */
sealed interface Outcome {
    data class Save(val parking: Parking) : Outcome

    /** El coche no se ha movido: vale el aparcamiento de antes, con su nota y su foto. */
    data class SameSpot(val previous: Parking, val provisional: Parking) : Outcome

    /** Ya no está pendiente: el coche volvió a conectar o lo ha tocado el usuario. */
    data object Ignore : Outcome
}

object ParkingRules {
    /** Un corte más corto que esto no es un aparcamiento. */
    const val GLITCH_MS = 2 * 60_000L

    /** Menos tiempo conectado que esto no es un viaje. */
    const val REAL_TRIP_MS = 3 * 60_000L

    /** Tras un aviso sospechoso, si el coche reconecta en este plazo es que seguías en él. */
    const val SUSPECT_MS = 30 * 60_000L

    private const val SAME_SPOT_M = 100.0
    private const val WEAK_ACCURACY_M = 50.0
    private const val STALE_MS = 3 * 60_000L

    /**
     * El coche ha vuelto a conectar. Devuelve el aparcamiento anulado si aquello
     * fue un corte, o null si era de verdad.
     */
    fun cancelOnReconnect(last: Parking, now: Long): Parking? {
        if (last.origin == Origin.MANUAL || last.status == ParkingStatus.CORRECTED) return null
        if (last.hasDetails || !last.isCurrent) return null
        val suspect = last.doubt == Doubt.BLUETOOTH_OFF || last.doubt == Doubt.MOVING
        val limit = if (suspect) SUSPECT_MS else GLITCH_MS
        return if (now - last.at in 0..limit) {
            last.copy(status = ParkingStatus.CANCELLED, updatedAt = now)
        } else {
            null
        }
    }

    /**
     * @param previous el último aparcamiento anterior a este, sin contar los anulados
     * @param connectedAt cuándo empezó el viaje; null si no se vio la conexión. Un corte
     *   breve no lo reinicia: si lo hiciera, aparcar justo después parecería no haberse movido
     */
    fun finish(
        provisional: Parking,
        capture: Capture,
        previous: Parking?,
        connectedAt: Long?,
        now: Long,
    ): Outcome {
        if (provisional.status != ParkingStatus.PROVISIONAL) return Outcome.Ignore

        val best = capture.best
        val shortTrip = connectedAt != null && provisional.at - connectedAt < REAL_TRIP_MS
        val before = previous?.place
        if (shortTrip && previous != null && !capture.isMoving) {
            // Sin posición también vale: en un minuto de garaje no has ido a ningún lado.
            val stayed = best == null || (before != null && before.distanceTo(best) <= SAME_SPOT_M)
            if (stayed) {
                return Outcome.SameSpot(previous, provisional.copy(status = ParkingStatus.CANCELLED, updatedAt = now))
            }
        }

        val doubt = when {
            !capture.bluetoothOn -> Doubt.BLUETOOTH_OFF
            capture.isMoving -> Doubt.MOVING
            best == null -> Doubt.NO_SIGNAL
            provisional.at - best.at > STALE_MS -> Doubt.NO_SIGNAL
            (best.accuracyM ?: Double.MAX_VALUE) > WEAK_ACCURACY_M -> Doubt.WEAK_SIGNAL
            shortTrip -> Doubt.SHORT_TRIP
            else -> null
        }
        return Outcome.Save(
            provisional.copy(
                place = best,
                doubt = doubt,
                status = if (doubt == null) ParkingStatus.CONFIRMED else ParkingStatus.DOUBTFUL,
                updatedAt = now,
            ),
        )
    }
}
