package com.alfiefe.parking

import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.alfiefe.parking.data.ParkingDatabase
import com.alfiefe.parking.data.Parkings
import com.alfiefe.parking.model.Car
import com.alfiefe.parking.model.CarLink
import com.alfiefe.parking.model.Doubt
import com.alfiefe.parking.model.LinkKind
import com.alfiefe.parking.model.Parking
import com.alfiefe.parking.model.ParkingStatus
import com.alfiefe.parking.model.Place
import com.alfiefe.parking.rules.Capture
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val MAC = "00:11:22:33:44:55"
private const val SECOND = 1000L
private const val MINUTE = 60 * SECOND

class ParkingsTest {
    private lateinit var db: ParkingDatabase
    private lateinit var parkings: Parkings
    private lateinit var car: Car

    @BeforeTest
    fun setUp() = runBlocking {
        db = Room.inMemoryDatabaseBuilder<ParkingDatabase>().setDriver(BundledSQLiteDriver()).build()
        parkings = Parkings(db.dao())
        car = parkings.addCar("León", listOf(CarLink(LinkKind.BLUETOOTH, MAC)), now = 1)
    }

    @AfterTest
    fun tearDown() = db.close()

    @Test
    fun `un corte breve no se queda con el sitio y el aparcamiento bueno si se guarda`() = runBlocking {
        drive(from = 0)
        val glitch = assertNotNull(park(at = 20 * MINUTE, lat = 40.0))
        assertEquals(glitch.id, reconnect(at = 20 * MINUTE + 20 * SECOND)?.id)

        // Aparca de verdad 30 s después, a unos 55 m del corte.
        val real = assertNotNull(park(at = 20 * MINUTE + 50 * SECOND, lat = 40.0005))

        assertEquals(ParkingStatus.CONFIRMED, real.status)
        assertEquals(listOf(real.id), history().map { it.id })
        assertEquals(40.0005, history().single().place?.lat)
    }

    @Test
    fun `si reconecta durante la medicion no se guarda nada`() = runBlocking {
        drive(from = 0)
        val pending = assertNotNull(parkings.disconnected(LinkKind.BLUETOOTH, MAC, 20 * MINUTE))
        reconnect(at = 20 * MINUTE + 10 * SECOND)

        assertNull(parkings.captured(pending.id, fixesAt(20 * MINUTE, 40.0), 20 * MINUTE + 15 * SECOND))
        assertEquals(emptyList(), history())
    }

    @Test
    fun `el sitio se apunta antes de terminar de medir`() = runBlocking {
        drive(from = 0)
        parkings.disconnected(LinkKind.BLUETOOTH, MAC, 20 * MINUTE, listOf(Place(40.0, 0.0, 8.0, 20 * MINUTE - SECOND)))

        assertEquals(40.0, history().single().place?.lat)
        assertEquals(ParkingStatus.PROVISIONAL, history().single().status)
    }

    @Test
    fun `una medicion a medias acaba como dudosa`() = runBlocking {
        drive(from = 0)
        parkings.disconnected(LinkKind.BLUETOOTH, MAC, 20 * MINUTE)
        val saved = parkings.finishPending(40 * MINUTE).single()

        assertEquals(Doubt.NO_SIGNAL, saved.parking.doubt)
        assertEquals(emptyList(), parkings.finishPending(41 * MINUTE))
    }

    @Test
    fun `volver al coche a por algo conserva la nota y el sitio`() = runBlocking {
        drive(from = 0)
        val first = assertNotNull(park(at = 20 * MINUTE, lat = 40.0))
        parkings.setNote(first.id, "columna B", 21 * MINUTE)

        assertNull(reconnect(at = 60 * MINUTE))
        assertNull(park(at = 61 * MINUTE, lat = 40.0002))

        val only = history().single()
        assertEquals("columna B", only.note)
        assertEquals(first.id, only.id)
        assertNull(only.leftAt)
    }

    @Test
    fun `una nota puesta enseguida impide que se anule`() = runBlocking {
        drive(from = 0)
        val parked = assertNotNull(park(at = 20 * MINUTE, lat = 40.0))
        parkings.setNote(parked.id, "planta 2", 20 * MINUTE + 50 * SECOND)

        assertNull(reconnect(at = 21 * MINUTE))
        assertEquals(parked.id, history().single().id)
    }

    @Test
    fun `apagar el bluetooth deja el sitio en duda y reconectar lo anula`() = runBlocking {
        drive(from = 0)
        val parked = assertNotNull(park(at = 20 * MINUTE, lat = 40.0, bluetoothOn = false))
        assertEquals(Doubt.BLUETOOTH_OFF, parked.doubt)

        assertNotNull(reconnect(at = 30 * MINUTE))
        assertEquals(emptyList(), history())
    }

    @Test
    fun `un coche aparcado en duda no se anula al volver horas despues`() = runBlocking {
        drive(from = 0)
        park(at = 20 * MINUTE, lat = 40.0, bluetoothOn = false)

        assertNull(reconnect(at = 300 * MINUTE))
        assertEquals(1, history().size)
    }

    @Test
    fun `el corte en marcha queda en duda`() = runBlocking {
        drive(from = 0)
        val at = 20 * MINUTE
        val pending = assertNotNull(parkings.disconnected(LinkKind.BLUETOOTH, MAC, at))
        val fixes = (1..4).map { Place(40.0 + it * 0.001, 0.0, 5.0, at + it * 5 * SECOND, speedMps = 20.0) }
        val saved = assertNotNull(parkings.captured(pending.id, Capture(at, fixes), at + 30 * SECOND))

        assertEquals(Doubt.MOVING, saved.parking.doubt)
    }

    @Test
    fun `dos avisos del mismo viaje son un solo aparcamiento`() = runBlocking {
        parkings.saveCar(car.copy(links = car.links + CarLink(LinkKind.CABLE, "usb")), 2)
        drive(from = 0)
        parkings.connected(LinkKind.CABLE, "usb", MINUTE)

        assertNull(parkings.disconnected(LinkKind.CABLE, "usb", 20 * MINUTE), "el Bluetooth sigue conectado")
        assertNotNull(park(at = 20 * MINUTE + SECOND, lat = 40.0))
        assertNull(parkings.disconnected(LinkKind.BLUETOOTH, MAC, 20 * MINUTE + 3 * SECOND))
        assertEquals(1, history().size)
    }

    @Test
    fun `al aparcar en otro sitio el anterior queda cerrado con la hora de salida`() = runBlocking {
        drive(from = 0)
        park(at = 20 * MINUTE, lat = 40.0)
        reconnect(at = 100 * MINUTE)
        park(at = 120 * MINUTE, lat = 40.1)

        val (current, previous) = history()
        assertTrue(current.isCurrent)
        assertEquals(100 * MINUTE, previous.leftAt)
    }

    @Test
    fun `decir que no has aparcado devuelve el sitio anterior`() = runBlocking {
        drive(from = 0)
        val home = assertNotNull(park(at = 20 * MINUTE, lat = 40.0))
        reconnect(at = 100 * MINUTE)
        val wrong = assertNotNull(park(at = 120 * MINUTE, lat = 40.1))
        parkings.reject(wrong.id, 121 * MINUTE)
        assertEquals(home.id, history().single { it.isCurrent }.id)

        parkings.restore(wrong, 122 * MINUTE)
        assertEquals(wrong.id, history().single { it.isCurrent }.id)
    }

    @Test
    fun `un punto corregido a mano no lo cambia nada automatico`() = runBlocking {
        drive(from = 0)
        val parked = assertNotNull(park(at = 20 * MINUTE, lat = 40.0))
        parkings.moveTo(parked.id, 40.001, 0.0, 20 * MINUTE + 50 * SECOND)

        assertNull(reconnect(at = 21 * MINUTE))
        assertEquals(40.001, history().single().place?.lat)
    }

    @Test
    fun `en casa se guarda con su nombre`() = runBlocking {
        parkings.saveSite("Casa", Place(40.0, 0.0), 1)
        drive(from = 0)
        park(at = 20 * MINUTE, lat = 40.0003)

        assertEquals("Casa", parkings.cars.first().single().site?.name)
    }

    @Test
    fun `mientras esta conectado sale como conduciendo`() = runBlocking {
        drive(from = 0)
        assertTrue(parkings.cars.first().single().driving)
        park(at = 20 * MINUTE, lat = 40.0)
        assertTrue(!parkings.cars.first().single().driving)
    }

    @Test
    fun `un bluetooth es de un solo coche`() = runBlocking {
        val other = parkings.addCar("Ibiza", listOf(CarLink(LinkKind.BLUETOOTH, MAC.lowercase())), 5)

        assertEquals(other.id, parkings.carFor(LinkKind.BLUETOOTH, MAC)?.id)
        assertEquals(emptyList(), parkings.allCars().first { it.id == car.id }.links)
    }

    @Test
    fun `unir coches junta historial y enlaces`() = runBlocking {
        drive(from = 0)
        park(at = 20 * MINUTE, lat = 40.0)
        val other = parkings.addCar("León nuevo", emptyList(), 5)
        parkings.mergeCars(car.id, other.id, 30 * MINUTE)

        assertEquals(1, parkings.history(other.id).first().size)
        assertEquals(other.id, parkings.carFor(LinkKind.BLUETOOTH, MAC)?.id)
        assertEquals(1, parkings.allCars().size)
    }

    private suspend fun drive(from: Long) = parkings.connected(LinkKind.BLUETOOTH, MAC, from)

    private suspend fun reconnect(at: Long) = parkings.connected(LinkKind.BLUETOOTH, MAC, at)?.cancelled

    private suspend fun park(at: Long, lat: Double, bluetoothOn: Boolean = true): Parking? {
        val pending = parkings.disconnected(LinkKind.BLUETOOTH, MAC, at) ?: return null
        return parkings.captured(pending.id, fixesAt(at, lat, bluetoothOn), at + 5 * SECOND)?.parking
    }

    private fun fixesAt(at: Long, lat: Double, bluetoothOn: Boolean = true) =
        Capture(at, listOf(Place(lat, 0.0, accuracyM = 6.0, at = at + 2 * SECOND)), bluetoothOn)

    private suspend fun history() = parkings.history(car.id).first()
}
