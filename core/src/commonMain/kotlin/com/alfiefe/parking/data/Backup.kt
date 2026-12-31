package com.alfiefe.parking.data

import com.alfiefe.parking.model.Car
import com.alfiefe.parking.model.LinkKind
import com.alfiefe.parking.model.Parking
import com.alfiefe.parking.model.Site
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okio.ByteString.Companion.encodeUtf8
import okio.FileSystem
import okio.Path
import okio.Path.Companion.toPath
import okio.buffer
import okio.openZip
import okio.use

@Serializable
internal data class BackupMeta(
    /** Se llama así desde la primera versión de la app. */
    val formato: Int = Backup.FORMAT,
    val app: String = "",
    val creado: Long = 0,
)

@Serializable
internal data class BackupData(
    val cars: List<Car> = emptyList(),
    val parkings: List<Parking> = emptyList(),
    val sites: List<Site> = emptyList(),
)

sealed interface Restored {
    /** @param unlinked coches que vuelven sin su Bluetooth porque ahora es de otro */
    data class Done(val cars: Int, val parkings: Int, val photos: Int, val unlinked: List<String>) : Restored
    data object NotABackup : Restored
    data object FromNewerApp : Restored
}

/**
 * La copia es un zip con `meta.json`, `data.json` y `photos/`. No lleva la base
 * de datos: así Android y iPhone pueden leer las mismas copias aunque cambie.
 *
 * Restaurar mezcla: añade lo que falta y, de lo repetido, conserva lo más
 * reciente. Hacerlo dos veces no cambia nada.
 */
class Backup(
    private val dao: ParkingDao,
    private val files: FileSystem,
    private val photos: Path,
) {
    private val pretty = Json { prettyPrint = true }

    /** Escribe en un fichero aparte y lo renombra al final: nunca deja una copia a medias. */
    suspend fun write(target: Path, appVersion: String, now: Long) {
        val data = current()
        target.parent?.let(files::createDirectories)
        val partial = (target.toString() + ".part").toPath()
        try {
            files.sink(partial).buffer().use { sink ->
                val zip = ZipWriter(sink)
                val meta = BackupMeta(app = appVersion, creado = now)
                zip.add(META, pretty.encodeToString(BackupMeta.serializer(), meta).encodeToByteArray())
                zip.add(DATA, pretty.encodeToString(BackupData.serializer(), data).encodeToByteArray())
                for (name in data.parkings.mapNotNull { it.photo }.distinct()) {
                    val photo = photos / name
                    if (files.exists(photo)) zip.add(PHOTOS + name, files.read(photo) { readByteArray() })
                }
                zip.finish()
            }
            files.atomicMove(partial, target)
        } finally {
            files.delete(partial, mustExist = false)
        }
    }

    /** Cambia solo si cambian los datos: sirve para no repetir una copia igual. */
    suspend fun fingerprint(): String =
        json.encodeToString(BackupData.serializer(), current()).encodeUtf8().sha256().hex()

    private suspend fun current() = BackupData(
        cars = dao.cars().map { it.toModel() },
        parkings = dao.parkings().map { it.toModel() },
        sites = dao.sites().map { it.toModel() },
    )

    suspend fun restore(source: Path): Restored {
        val zip = runCatching { files.openZip(source) }.getOrNull() ?: return Restored.NotABackup
        val root = "/".toPath()
        val meta = runCatching {
            json.decodeFromString(BackupMeta.serializer(), zip.read(root / META) { readUtf8() })
        }.getOrNull()
        if (meta != null && meta.formato > FORMAT) return Restored.FromNewerApp

        val data = when {
            zip.exists(root / DATA) -> runCatching {
                json.decodeFromString(BackupData.serializer(), zip.read(root / DATA) { readUtf8() })
            }.getOrNull()

            zip.exists(root / "data" / LEGACY_CARS) -> readLegacy(zip, root / "data", zones = null)
            else -> null
        } ?: return Restored.NotABackup

        return merge(data, copyPhotos(zip, root / "photos"))
    }

    /**
     * Trae los datos de la app hasta la 0.17, que está instalada debajo de esta.
     * No borra los ficheros viejos.
     *
     * @param zones las zonas sin guardado, que estaban en los ajustes
     */
    suspend fun importLegacy(folder: Path, zones: String?): Restored {
        if (!files.exists(folder / LEGACY_CARS)) return Restored.NotABackup
        val data = readLegacy(files, folder, zones) ?: return Restored.NotABackup
        return merge(data, photosCopied = 0)
    }

    private fun readLegacy(from: FileSystem, folder: Path, zones: String?): BackupData? = runCatching {
        val cars = Legacy.cars(from.read(folder / LEGACY_CARS) { readUtf8() })
        val histories = from.listOrNull(folder / "history").orEmpty().filter { it.name.endsWith(LEGACY_HISTORY) }
        // Un historial cuyo coche se quitó de la lista sigue siendo suyo: vuelve archivado.
        val orphans = histories.map { it.name.removeSuffix(LEGACY_HISTORY) }
            .filter { id -> cars.none { it.id == id } }
            .map { Car(id = it, name = it, archived = true) }
        BackupData(
            cars = cars + orphans,
            parkings = histories.flatMap { file ->
                Legacy.history(file.name.removeSuffix(LEGACY_HISTORY), from.read(file) { readUtf8() })
            },
            sites = zones?.let { runCatching { Legacy.sites(it) }.getOrNull() }.orEmpty(),
        )
    }.getOrNull()

    private suspend fun merge(incoming: BackupData, photosCopied: Int): Restored {
        val cars = dao.cars().associate { it.id to it.toModel() }
        val parkings = dao.parkings().associateBy { it.id }
        val sites = dao.sites().associateBy { it.id }

        val unlinked = mutableListOf<String>()
        val newCars = incoming.cars.filter { car -> cars[car.id].let { it == null || it.updatedAt < car.updatedAt } }
            .map { car ->
                val free = car.links.filterNot { link ->
                    link.kind != LinkKind.CABLE && cars.values.any { it.id != car.id && it.hasLink(link.kind, link.key) }
                }
                if (free.size < car.links.size) unlinked += car.name
                car.copy(links = free)
            }
        val newParkings = incoming.parkings.filter { parking ->
            parkings[parking.id].let { it == null || it.updatedAt < parking.updatedAt }
        }
        val newSites = incoming.sites.filter { site -> sites[site.id].let { it == null || it.updatedAt < site.updatedAt } }

        dao.restore(newCars.map { it.toRow() }, newParkings.map { it.toRow() }, newSites.map { it.toRow() })
        return Restored.Done(newCars.size, newParkings.size, photosCopied, unlinked)
    }

    /** No pisa ninguna foto que ya esté. */
    private fun copyPhotos(zip: FileSystem, folder: Path): Int {
        files.createDirectories(photos)
        return zip.listOrNull(folder).orEmpty().count { photo ->
            val target = photos / photo.name
            if (files.exists(target)) return@count false
            files.write(target) { zip.source(photo).use { writeAll(it) } }
            true
        }
    }

    companion object {
        /** Súbelo solo si una app anterior no puede leer el formato nuevo. */
        const val FORMAT = 2

        private const val META = "meta.json"
        private const val DATA = "data.json"
        private const val PHOTOS = "photos/"
        private const val LEGACY_CARS = "vehicles.json"
        private const val LEGACY_HISTORY = ".jsonl"
    }
}
