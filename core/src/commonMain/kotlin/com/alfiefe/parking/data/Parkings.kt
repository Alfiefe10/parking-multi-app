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
import com.alfiefe.parking.rules.Capture
import com.alfiefe.parking.rules.Outcome
import com.alfiefe.parking.rules.ParkingRules
import com.alfiefe.parking.rules.containing
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/** Un coche, su último aparcamiento y si ahora mismo vas en él. */
data class CarNow(val car: Car, val parking: Parking?, val site: Site?, val driving: Boolean)

/** Lo que hay que contarle al usuario cuando acaba una medición. */
data class Saved(val car: Car, val parking: Parking, val site: Site?)

/** Qué pasa al reconectar: el coche y, si aquello era un corte, el aparcamiento anulado. */
data class Reconnected(val car: Car, val cancelled: Parking?)

/**
 * La única puerta para guardar. Bluetooth, cable, atajo, widget y botón llaman
 * aquí, y aquí se decide.
 */
class Parkings(private val dao: ParkingDao) {

    // Dos avisos del mismo viaje pueden llegar a la vez.
    private val mutex = Mutex()

    val cars: Flow<List<CarNow>> = combine(
        dao.watchCars(), dao.watchLatest(), dao.watchSites(), dao.watchConnections(),
    ) { cars, latest, sites, connections ->
        val places = sites.map { it.toModel() }
        cars.map { row ->
            val parking = latest.firstOrNull { it.carId == row.id }?.toModel()
            CarNow(
                car = row.toModel(),
                parking = parking,
                site = parking?.place?.let(places::containing),
                driving = connections.any { it.carId == row.id && it.until == null },
            )
        }
    }

    val sites: Flow<List<Site>> = dao.watchSites().map { rows -> rows.map { it.toModel() } }

    /** Avisa al empezar y cada vez que cambia algo que va en la copia. */
    val changes: Flow<Unit> = combine(dao.watchCars(), dao.watchLatest(), dao.watchSites()) { _, _, _ -> }

    fun history(carId: String): Flow<List<Parking>> =
        dao.watchHistory(carId).map { rows -> rows.map { it.toModel() } }

    suspend fun allCars(): List<Car> = dao.cars().map { it.toModel() }

    suspend fun parking(id: String): Parking? = dao.parking(id)?.toModel()

    suspend fun carFor(kind: LinkKind, key: String): Car? = allCars().firstOrNull { it.hasLink(kind, key) }

    // --- Lo que avisan el coche y el móvil ---

    suspend fun connected(kind: LinkKind, key: String, now: Long): Reconnected? = mutex.withLock {
        val car = carFor(kind, key) ?: return null
        val linkKey = key.uppercase()
        val before = dao.connections(car.id).firstOrNull { it.kind == kind && it.linkKey == linkKey }
        val cancelled = dao.lastBefore(car.id, now + 1)?.toModel()
            ?.let { ParkingRules.cancelOnReconnect(it, now) }
        if (cancelled != null) {
            dao.saveParkings(listOf(cancelled.toRow()))
            reopenPrevious(cancelled, now)
        }
        val since = if (cancelled != null && before != null) before.since else now
        dao.saveConnection(ConnectionRow(car.id, kind, linkKey, since, null))
        Reconnected(car, cancelled)
    }

    /**
     * Apunta ya el aparcamiento con lo mejor que se sepa: si el sistema mata la
     * app un segundo después, no se ha perdido. Devuelve null si no hay nada que
     * medir: el enlace no es de ningún coche o es otro aviso del mismo viaje.
     */
    suspend fun disconnected(
        kind: LinkKind,
        key: String,
        now: Long,
        known: List<Place> = emptyList(),
    ): Parking? = mutex.withLock {
        val car = carFor(kind, key) ?: return null
        val linkKey = key.uppercase()
        val connections = dao.connections(car.id)
        val link = connections.firstOrNull { it.kind == kind && it.linkKey == linkKey }
        dao.saveConnection(ConnectionRow(car.id, kind, linkKey, link?.since ?: now, now))

        // Desenchufar el cable con el Bluetooth aún conectado no es bajarse.
        if (connections.any { it.until == null && it != link }) return null

        val last = dao.lastBefore(car.id, now + 1)?.toModel()
        val sameTrip = last != null && last.origin != Origin.MANUAL &&
            now - last.at <= ParkingRules.GLITCH_MS &&
            connections.none { it.since > last.at }
        if (sameTrip) return null

        val parking = Parking(
            id = newId(),
            carId = car.id,
            at = now,
            origin = when (kind) {
                LinkKind.BLUETOOTH -> Origin.BLUETOOTH
                LinkKind.CABLE -> Origin.CABLE
                LinkKind.SHORTCUT -> Origin.SHORTCUT
            },
            status = ParkingStatus.PROVISIONAL,
            place = Capture(now, known).best,
        )
        dao.saveParkings(listOf(parking.toRow()))
        parking
    }

    /** Fin de la medición. Devuelve null si no hay nada que contar. */
    suspend fun captured(id: String, capture: Capture, now: Long): Saved? = mutex.withLock {
        val provisional = parking(id) ?: return null
        val car = car(provisional.carId) ?: return null
        val previous = dao.lastBefore(car.id, provisional.at)?.toModel()
        val since = dao.connections(car.id).filter { it.since < provisional.at }.minOfOrNull { it.since }
        when (val outcome = ParkingRules.finish(provisional, capture, previous, since, now)) {
            Outcome.Ignore -> null

            is Outcome.SameSpot -> {
                dao.saveParkings(listOf(outcome.provisional.toRow(), outcome.previous.toRow()))
                null
            }

            is Outcome.Save -> {
                saveAsCurrent(outcome.parking, since ?: provisional.at)
                Saved(car, outcome.parking, siteOf(outcome.parking))
            }
        }
    }

    /** Aparcamientos a medias porque el sistema cerró la app. Se llama al arrancar. */
    suspend fun finishPending(now: Long): List<Saved> = mutex.withLock {
        dao.unfinished(now - PENDING_MS).map { it.toModel() }.mapNotNull { parking ->
            val done = parking.copy(
                status = ParkingStatus.DOUBTFUL,
                doubt = if (parking.place == null) Doubt.NO_SIGNAL else Doubt.WEAK_SIGNAL,
                updatedAt = now,
            )
            saveAsCurrent(done, parking.at)
            car(parking.carId)?.let { Saved(it, done, siteOf(done)) }
        }
    }

    // --- Lo que hace el usuario ---

    suspend fun parkHere(carId: String, place: Place?, now: Long): Saved? = mutex.withLock {
        val car = car(carId) ?: return null
        val parking = Parking(
            id = newId(),
            carId = carId,
            at = now,
            origin = Origin.MANUAL,
            status = if (place == null) ParkingStatus.DOUBTFUL else ParkingStatus.CONFIRMED,
            doubt = if (place == null) Doubt.NO_SIGNAL else null,
            place = place,
        )
        saveAsCurrent(parking, now)
        Saved(car, parking, siteOf(parking))
    }

    suspend fun moveTo(id: String, lat: Double, lon: Double, now: Long) = change(id, now) {
        it.copy(
            place = Place(lat, lon, accuracyM = 0.0, at = now),
            status = ParkingStatus.CORRECTED,
            doubt = null,
            address = null,
        )
    }

    /** «Sí, está aquí». */
    suspend fun confirm(id: String, now: Long) = change(id, now) {
        it.copy(status = ParkingStatus.CORRECTED, doubt = null)
    }

    /** «No he aparcado». Vuelve a valer el sitio anterior. */
    suspend fun reject(id: String, now: Long): Parking? = mutex.withLock {
        val rejected = parking(id)?.copy(status = ParkingStatus.CANCELLED, updatedAt = now) ?: return null
        dao.saveParkings(listOf(rejected.toRow()))
        reopenPrevious(rejected, now)
        rejected
    }

    /** Deshacer [reject]. */
    suspend fun restore(original: Parking, now: Long): Unit = mutex.withLock {
        val restored = original.copy(updatedAt = now)
        if (restored.leftAt == null) saveAsCurrent(restored, restored.at) else dao.saveParkings(listOf(restored.toRow()))
    }

    suspend fun setLevel(id: String, level: String?, now: Long) = change(id, now) { it.copy(level = level.orNullIfBlank()) }

    suspend fun setNote(id: String, note: String?, now: Long) = change(id, now) { it.copy(note = note.orNullIfBlank()) }

    suspend fun setPhoto(id: String, photo: String?, now: Long) = change(id, now) { it.copy(photo = photo) }

    suspend fun setMeter(id: String, until: Long?, now: Long) = change(id, now) {
        it.copy(meter = until?.let { end -> Meter(from = it.meter?.from ?: now, until = end) })
    }

    /** No cuenta como cambio del usuario: la calle se busca después de guardar. */
    suspend fun setAddress(id: String, address: String): Unit = mutex.withLock {
        parking(id)?.let { dao.saveParkings(listOf(it.copy(address = address).toRow())) } ?: Unit
    }

    // --- Coches y sitios ---

    /** Un Bluetooth solo puede ser de un coche: al añadirlo aquí, se quita de los demás. */
    suspend fun saveCar(car: Car, now: Long): Car = mutex.withLock {
        val saved = car.copy(updatedAt = now, createdAt = if (car.createdAt == 0L) now else car.createdAt)
        val others = allCars().filter { it.id != car.id }.mapNotNull { other ->
            val kept = other.links.filterNot { it.kind != LinkKind.CABLE && car.hasLink(it.kind, it.key) }
            if (kept.size == other.links.size) null else other.copy(links = kept, updatedAt = now)
        }
        dao.saveCars((others + saved).map { it.toRow() })
        saved
    }

    suspend fun addCar(name: String, links: List<CarLink>, now: Long): Car =
        saveCar(Car(id = newId(), name = name.trim(), links = links), now)

    suspend fun historySize(carId: String): Int = dao.count(carId)

    /** Borra el coche y todo su historial. Quitarlo de la vista sin borrar es archivarlo. */
    suspend fun deleteCar(carId: String): Unit = mutex.withLock { dao.deleteEverythingOf(carId) }

    /** Pasa a [intoId] el historial y los enlaces de [fromId], que desaparece. */
    suspend fun mergeCars(fromId: String, intoId: String, now: Long): Unit = mutex.withLock {
        val from = car(fromId)
        val into = car(intoId)
        if (from == null || into == null || fromId == intoId) return
        val moved = dao.parkings().filter { it.carId == fromId }.map { it.copy(carId = intoId, updatedAt = now) }
        val merged = into.copy(links = (into.links + from.links).distinctBy { it.kind to it.key.uppercase() }, updatedAt = now)
        dao.merge(moved, merged.toRow(), fromId)
    }

    suspend fun saveSite(name: String, place: Place, now: Long): Site {
        val site = Site(newId(), name.trim(), place.lat, place.lon, updatedAt = now)
        dao.saveSites(listOf(site.toRow()))
        return site
    }

    suspend fun updateSite(site: Site, now: Long) = dao.saveSites(listOf(site.copy(updatedAt = now).toRow()))

    suspend fun deleteSite(id: String) = dao.deleteSite(id)

    // --- Por dentro ---

    private suspend fun car(id: String): Car? = allCars().firstOrNull { it.id == id }

    private suspend fun siteOf(parking: Parking): Site? =
        parking.place?.let { place -> dao.sites().map { it.toModel() }.containing(place) }

    private suspend fun change(id: String, now: Long, transform: (Parking) -> Parking): Parking? = mutex.withLock {
        val changed = parking(id)?.let(transform)?.copy(updatedAt = now) ?: return null
        dao.saveParkings(listOf(changed.toRow()))
        changed
    }

    private suspend fun saveAsCurrent(parking: Parking, previousLeftAt: Long) {
        val previous = dao.lastBefore(parking.carId, parking.at)?.toModel()
            ?.takeIf { it.leftAt == null }
            ?.let { it.copy(leftAt = previousLeftAt.coerceAtLeast(it.at), updatedAt = parking.updatedAt) }
        dao.saveParkings(listOfNotNull(previous, parking).map { it.toRow() })
    }

    private suspend fun reopenPrevious(cancelled: Parking, now: Long) {
        val previous = dao.lastBefore(cancelled.carId, cancelled.at)?.toModel() ?: return
        dao.saveParkings(listOf(previous.copy(leftAt = null, updatedAt = now).toRow()))
    }

    private fun String?.orNullIfBlank() = this?.trim()?.ifEmpty { null }

    companion object {
        private const val PENDING_MS = 5 * 60_000L

        @OptIn(ExperimentalUuidApi::class)
        internal fun newId() = Uuid.random().toString()
    }
}
