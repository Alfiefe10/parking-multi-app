package com.alfiefe.parking

import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.alfiefe.parking.data.Backup
import com.alfiefe.parking.data.CarNow
import com.alfiefe.parking.data.EventLog
import com.alfiefe.parking.data.ParkingDatabase
import com.alfiefe.parking.data.Parkings
import com.alfiefe.parking.model.Parking
import com.alfiefe.parking.model.Site
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import okio.FileSystem
import okio.Path.Companion.toPath
import okio.SYSTEM
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSFileManager
import platform.Foundation.NSUserDomainMask

/** Lo que usa la app de iPhone. Uno por proceso: también lo crean los atajos, sin pantalla. */
class Phone {
    @OptIn(ExperimentalForeignApi::class)
    private val folder: String = requireNotNull(
        NSFileManager.defaultManager.URLForDirectory(
            NSApplicationSupportDirectory, NSUserDomainMask, null, create = true, error = null,
        )?.path,
    )

    private val database = Room.databaseBuilder<ParkingDatabase>("$folder/parking.db")
        .setDriver(BundledSQLiteDriver())
        .setQueryCoroutineContext(Dispatchers.IO)
        .build()

    val photosFolder: String = "$folder/photos"
    val parkings = Parkings(database.dao())
    val backup = Backup(database.dao(), FileSystem.SYSTEM, photosFolder.toPath())
    val log = EventLog(FileSystem.SYSTEM, "$folder/registro.txt".toPath()) { stamp() }

    fun watchCars(onChange: (List<CarNow>) -> Unit) = Watcher(parkings.cars, onChange)
    fun watchSites(onChange: (List<Site>) -> Unit) = Watcher(parkings.sites, onChange)
    fun watchHistory(carId: String, onChange: (List<Parking>) -> Unit) = Watcher(parkings.history(carId), onChange)

    private fun stamp() = NSDateFormatter().apply { dateFormat = "yyyy-MM-dd HH:mm:ss.SSS" }.stringFromDate(NSDate())
}

/** Avisa a Swift, en el hilo principal, de cada cambio hasta que se llama a [stop]. */
class Watcher<T : Any> internal constructor(flow: Flow<T>, onChange: (T) -> Unit) {
    private val scope: CoroutineScope = MainScope()

    init {
        scope.launch { flow.collect { onChange(it) } }
    }

    fun stop() = scope.cancel()
}
