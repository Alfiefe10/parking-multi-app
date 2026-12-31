package com.alfiefe.parking.model

import kotlinx.serialization.Serializable

/** Las horas son milisegundos desde 1970 en UTC. */
@Serializable
data class Car(
    val id: String,
    val name: String,
    val links: List<CarLink> = emptyList(),
    val archived: Boolean = false,
    val createdAt: Long = 0,
    val updatedAt: Long = createdAt,
) {
    fun hasLink(kind: LinkKind, key: String) =
        links.any { it.kind == kind && it.key.equals(key, ignoreCase = true) }
}

/** Lo que avisa de que te has bajado: un Bluetooth (por su dirección) o el cable. */
@Serializable
data class CarLink(val kind: LinkKind, val key: String, val name: String? = null)

@Serializable
enum class LinkKind { BLUETOOTH, CABLE, SHORTCUT }

/** Una posición y el momento en que se tomó. */
@Serializable
data class Place(
    val lat: Double,
    val lon: Double,
    val accuracyM: Double? = null,
    val at: Long = 0,
    val speedMps: Double? = null,
)

@Serializable
enum class ParkingStatus {
    /** Recién desconectado: falta terminar de medir la posición. */
    PROVISIONAL,
    CONFIRMED,

    /** Guardado, pero puede no ser el sitio. */
    DOUBTFUL,

    /** El usuario ha confirmado o movido el punto: nada automático lo cambia. */
    CORRECTED,

    /** No era un aparcamiento. Se conserva para poder recuperarlo. */
    CANCELLED,
}

@Serializable
enum class Doubt { NO_SIGNAL, WEAK_SIGNAL, BLUETOOTH_OFF, MOVING, SHORT_TRIP }

@Serializable
enum class Origin { BLUETOOTH, CABLE, SHORTCUT, MANUAL, IMPORTED }

@Serializable
data class Parking(
    val id: String,
    val carId: String,
    /** Cuándo se dejó el coche. La hora de la posición va en [place]. */
    val at: Long,
    val origin: Origin,
    val status: ParkingStatus,
    val doubt: Doubt? = null,
    val place: Place? = null,
    val address: String? = null,
    val level: String? = null,
    val note: String? = null,
    /** Nombre del fichero dentro de la carpeta de fotos. */
    val photo: String? = null,
    val meter: Meter? = null,
    /** Cuándo se volvió a mover el coche. */
    val leftAt: Long? = null,
    val updatedAt: Long = at,
) {
    val isCurrent get() = status != ParkingStatus.CANCELLED && leftAt == null

    val hasDetails get() = level != null || note != null || photo != null || meter != null

    /** Repostar o un recado: se pliega en el historial. */
    val isShortStop get() = leftAt != null && leftAt - at < SHORT_STOP_MS

    companion object {
        const val SHORT_STOP_MS = 15 * 60_000L
    }
}

@Serializable
data class Meter(val from: Long, val until: Long)

/** Casa, trabajo…: se guarda igual, pero sin avisar y con su nombre. */
@Serializable
data class Site(
    val id: String,
    val name: String,
    val lat: Double,
    val lon: Double,
    val radiusM: Int = 150,
    val updatedAt: Long = 0,
)
