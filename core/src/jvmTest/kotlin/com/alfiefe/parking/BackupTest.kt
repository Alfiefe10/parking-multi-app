package com.alfiefe.parking

import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.alfiefe.parking.data.Backup
import com.alfiefe.parking.data.ParkingDatabase
import com.alfiefe.parking.data.Parkings
import com.alfiefe.parking.data.Restored
import com.alfiefe.parking.model.CarLink
import com.alfiefe.parking.model.Doubt
import com.alfiefe.parking.model.LinkKind
import com.alfiefe.parking.model.Meter
import com.alfiefe.parking.model.Place
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okio.FileSystem
import okio.Path
import okio.Path.Companion.toOkioPath
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class BackupTest {
    private val temp = Files.createTempDirectory("copia").toFile()
    private val opened = mutableListOf<Phone>()

    private inner class Phone(name: String) {
        val db = Room.inMemoryDatabaseBuilder<ParkingDatabase>().setDriver(BundledSQLiteDriver()).build()
        val parkings = Parkings(db.dao())
        val photos = temp.resolve(name).apply { mkdirs() }
        val backup = Backup(db.dao(), FileSystem.SYSTEM, photos.toOkioPath())

        init {
            opened += this
        }

        suspend fun history(carId: String) = parkings.history(carId).first()
    }

    @AfterTest
    fun tearDown() {
        opened.forEach { it.db.close() }
        temp.deleteRecursively()
    }

    @Test
    fun `la huella solo cambia con los datos`() = runBlocking {
        val phone = Phone("uno")
        val car = phone.parkings.addCar("León", listOf(CarLink(LinkKind.BLUETOOTH, "AA")), 1)
        val before = phone.backup.fingerprint()
        // Conectarse al coche no es un cambio: no va en la copia.
        phone.parkings.connected(LinkKind.BLUETOOTH, "AA", 5)
        assertEquals(before, phone.backup.fingerprint())
        phone.parkings.parkHere(car.id, Place(40.0, -3.0, 5.0, 10), 10)
        assertNotEquals(before, phone.backup.fingerprint())
    }

    @Test
    fun `lo que se copia en un movil se restaura en otro`() = runBlocking {
        val old = Phone("viejo")
        val car = old.parkings.addCar("León", listOf(CarLink(LinkKind.BLUETOOTH, "AA")), 1)
        val saved = old.parkings.parkHere(car.id, Place(40.0, -3.0, 5.0, 10), 10)!!.parking
        old.photos.resolve("foto ñ.jpg").writeBytes(byteArrayOf(1, 2, 3, -1))
        old.parkings.setPhoto(saved.id, "foto ñ.jpg", 11)
        old.parkings.setMeter(saved.id, 500, 12)
        old.parkings.saveSite("Casa", Place(40.0, -3.0), 13)
        val zip = temp.resolve("copia.zip")
        old.backup.write(zip.toOkioPath(), "1.0", 20)

        // Que lo entienda cualquier programa, no solo el nuestro.
        ZipFile(zip).use { file ->
            assertEquals(listOf("meta.json", "data.json", "photos/foto ñ.jpg"), file.entries().toList().map { it.name })
            assertContentEquals(byteArrayOf(1, 2, 3, -1), file.getInputStream(file.getEntry("photos/foto ñ.jpg")).readBytes())
        }

        val new = Phone("nuevo")
        assertEquals(Restored.Done(1, 1, 1, emptyList()), new.backup.restore(zip.toOkioPath()))
        assertEquals(old.history(car.id), new.history(car.id))
        assertEquals("Casa", new.parkings.sites.first().single().name)
        assertEquals(Restored.Done(0, 0, 0, emptyList()), new.backup.restore(zip.toOkioPath()))
    }

    @Test
    fun `restaurar no pisa lo mas nuevo ni roba un bluetooth`() = runBlocking {
        val old = Phone("viejo")
        val car = old.parkings.addCar("León", listOf(CarLink(LinkKind.BLUETOOTH, "AA")), 1)
        val zip = temp.resolve("copia.zip").toOkioPath()
        old.backup.write(zip, "1.0", 20)

        old.parkings.saveCar(car.copy(name = "León azul"), 30)
        old.backup.restore(zip)
        assertEquals("León azul", old.parkings.allCars().single().name)

        val other = Phone("otro")
        val mine = other.parkings.addCar("Ibiza", listOf(CarLink(LinkKind.BLUETOOTH, "aa")), 5)
        assertEquals(Restored.Done(1, 0, 0, listOf("León")), other.backup.restore(zip))
        assertEquals(mine.id, other.parkings.carFor(LinkKind.BLUETOOTH, "AA")?.id)
    }

    @Test
    fun `lee la copia de la app anterior`() = runBlocking {
        val zip = temp.resolve("vieja.zip")
        ZipOutputStream(zip.outputStream()).use { out ->
            fun add(name: String, text: String) {
                out.putNextEntry(ZipEntry(name))
                out.write(text.toByteArray())
                out.closeEntry()
            }
            add("meta.json", """{"formato":1,"app":"0.17.0","creado":5}""")
            add("data/vehicles.json", VEHICLES)
            add("data/history/leon.jsonl", HISTORY)
            add("photos/leon-2000.jpg", "foto")
        }
        val phone = Phone("nuevo")
        assertEquals(Restored.Done(2, 2, 1, emptyList()), phone.backup.restore(zip.toOkioPath()))
        checkLegacy(phone)
    }

    @Test
    fun `lee los ficheros de la app anterior sin tocarlos`() = runBlocking {
        val folder = temp.resolve("data").apply { resolve("history").mkdirs() }
        folder.resolve("vehicles.json").writeText(VEHICLES)
        folder.resolve("history/leon.jsonl").writeText(HISTORY)
        folder.resolve("history/vendido.jsonl").writeText("""{"vehicleId":"vendido","t":7,"lat":1.0,"lon":2.0}""")
        val zones = """[{"id":"z","name":"Casa","lat":40.0,"lon":-3.0,"radiusM":200}]"""

        val phone = Phone("nuevo")
        phone.backup.importLegacy(folder.toOkioPath(), zones)
        checkLegacy(phone)
        assertEquals(200, phone.parkings.sites.first().single().radiusM)
        assertTrue(phone.parkings.allCars().first { it.id == "vendido" }.archived)
        assertEquals(VEHICLES, folder.resolve("vehicles.json").readText())
    }

    @Test
    fun `avisa si el archivo no es una copia o es de una app mas nueva`() = runBlocking {
        val phone = Phone("nuevo")
        val text = temp.resolve("x.zip").apply { writeText("hola") }
        assertEquals(Restored.NotABackup, phone.backup.restore(text.toOkioPath()))

        val newer = temp.resolve("y.zip")
        ZipOutputStream(newer.outputStream()).use {
            it.putNextEntry(ZipEntry("meta.json"))
            it.write("""{"formato":99}""".toByteArray())
        }
        assertEquals(Restored.FromNewerApp, phone.backup.restore(newer.toOkioPath()))
    }

    private suspend fun checkLegacy(phone: Phone) {
        val leon = phone.parkings.allCars().first { it.id == "leon" }
        assertEquals(listOf(LinkKind.BLUETOOTH, LinkKind.CABLE), leon.links.map { it.kind })
        val (last, first) = phone.history("leon")
        assertEquals("plaza 3", last.note)
        assertEquals("leon-2000.jpg", last.photo)
        assertEquals(Meter(2100, 9000), last.meter)
        assertEquals(Doubt.WEAK_SIGNAL, last.doubt)
        assertEquals(2000, first.leftAt)
        assertEquals("AA:BB", phone.parkings.allCars().first { it.id == "ibiza" }.links.single().key)
    }

    private companion object {
        const val VEHICLES = """{"schema":3,"vehicles":[
            {"id":"leon","name":"León","createdAt":1,"devices":[{"type":"bt","key":"CC:DD"},{"type":"cable","key":"usb"}]},
            {"id":"ibiza","name":"Ibiza","btMac":"AA:BB","createdAt":2}]}"""

        val HISTORY = listOf(
            """{"vehicleId":"leon","t":1000,"lat":40.0,"lon":-3.0,"accuracy":5.5}""",
            """{"vehicleId":"leon","t":2000,"lat":41.0,"lon":-3.0,"fixAgeS":400}""",
            """{"vehicleId":"leon","t":2000,"lat":41.0,"lon":-3.0,"fixAgeS":400,"note":"plaza 3","photoUri":"content://com.alfiefe.parking.fileprovider/fotos/leon-2000.jpg","extras":{"meterUntil":"9000","meterFrom":"2100"}}""",
            """{"vehicleId":"leon","t":30""",
        ).joinToString("\n")
    }
}
