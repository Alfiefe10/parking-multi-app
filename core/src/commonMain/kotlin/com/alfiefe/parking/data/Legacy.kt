package com.alfiefe.parking.data

import com.alfiefe.parking.model.Car
import com.alfiefe.parking.model.CarLink
import com.alfiefe.parking.model.Doubt
import com.alfiefe.parking.model.LinkKind
import com.alfiefe.parking.model.Meter
import com.alfiefe.parking.model.Origin
import com.alfiefe.parking.model.Parking
import com.alfiefe.parking.model.ParkingStatus
import com.alfiefe.parking.model.Place
import com.alfiefe.parking.model.Site
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

/**
 * Lee los datos de la app hasta la 0.17: `vehicles.json` y un `history/<id>.jsonl`
 * por coche, en su carpeta o dentro del zip de su copia.
 */
internal object Legacy {

    @Serializable
    private class Vehicles(val vehicles: List<Vehicle> = emptyList())

    @Serializable
    private class Vehicle(
        val id: String,
        val name: String,
        val btMac: String? = null,
        val btName: String? = null,
        val createdAt: Long = 0,
        val devices: List<Device> = emptyList(),
        val archived: Boolean = false,
    )

    @Serializable
    private class Device(val type: String, val key: String, val name: String? = null)

    @Serializable
    private class Event(
        val t: Long,
        val lat: Double,
        val lon: Double,
        val accuracy: Double? = null,
        val fixAgeS: Long? = null,
        val source: String = "BLUETOOTH",
        val note: String? = null,
        val photoUri: String? = null,
        val address: String? = null,
        val extras: Map<String, String> = emptyMap(),
    )

    @Serializable
    private class Zone(val id: String, val name: String, val lat: Double, val lon: Double, val radiusM: Int = 150)

    fun cars(text: String): List<Car> = json.decodeFromString(Vehicles.serializer(), text).vehicles.map { old ->
        val devices = old.devices.ifEmpty { listOfNotNull(old.btMac?.let { Device("bt", it, old.btName) }) }
        Car(
            id = old.id,
            name = old.name,
            links = devices.mapNotNull { device ->
                when (device.type) {
                    "bt" -> CarLink(LinkKind.BLUETOOTH, device.key, device.name)
                    "cable" -> CarLink(LinkKind.CABLE, device.key, device.name)
                    else -> null
                }
            },
            archived = old.archived,
            createdAt = old.createdAt,
        )
    }

    fun sites(text: String): List<Site> = json.decodeFromString(ListSerializer(Zone.serializer()), text)
        .map { Site(it.id, it.name, it.lat, it.lon, it.radiusM) }

    /**
     * Una línea por cambio: de las que comparten hora, vale la última. Una línea
     * rota (un apagón a media escritura) se salta. El identificador sale del coche
     * y la hora, así que importar dos veces no duplica nada.
     */
    fun history(carId: String, text: String): List<Parking> {
        val events = LinkedHashMap<Long, Event>()
        text.lineSequence().filter { it.isNotBlank() }.forEach { line ->
            runCatching { json.decodeFromString(Event.serializer(), line) }.getOrNull()?.let { events[it.t] = it }
        }
        val ordered = events.values.sortedBy { it.t }
        return ordered.mapIndexed { index, event -> event.toParking(carId, leftAt = ordered.getOrNull(index + 1)?.t) }
    }

    private fun Event.toParking(carId: String, leftAt: Long?): Parking {
        val late = extras["lateS"]?.toLongOrNull()
        val stale = (fixAgeS ?: 0) > 180
        val meterUntil = extras["meterUntil"]?.toLongOrNull()
        return Parking(
            id = "$carId-$t",
            carId = carId,
            at = t,
            origin = when (source) {
                "BLUETOOTH" -> Origin.BLUETOOTH
                "CABLE" -> Origin.CABLE
                "MANUAL" -> Origin.MANUAL
                else -> Origin.IMPORTED
            },
            status = if (late != null || stale) ParkingStatus.DOUBTFUL else ParkingStatus.CONFIRMED,
            doubt = if (late != null || stale) Doubt.WEAK_SIGNAL else null,
            place = Place(lat, lon, accuracy, at = t + (late ?: -(fixAgeS ?: 0)) * 1000),
            address = address,
            note = note,
            photo = photoUri?.substringAfterLast('/'),
            meter = meterUntil?.let { Meter(extras["meterFrom"]?.toLongOrNull() ?: t, it) },
            leftAt = leftAt,
        )
    }
}
