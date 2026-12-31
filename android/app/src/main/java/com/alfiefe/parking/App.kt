package com.alfiefe.parking

import android.app.Application
import android.content.Context
import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.alfiefe.parking.data.Backup
import com.alfiefe.parking.data.EventLog
import com.alfiefe.parking.data.ParkingDatabase
import com.alfiefe.parking.data.Parkings
import com.alfiefe.parking.detect.Locator
import com.alfiefe.parking.notify.Notices
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

class App : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val database by lazy {
        Room.databaseBuilder<ParkingDatabase>(this, getDatabasePath("parking.db").absolutePath)
            .setDriver(BundledSQLiteDriver())
            .setQueryCoroutineContext(Dispatchers.IO)
            .build()
    }

    val photosDir get() = File(filesDir, "photos")
    val parkings by lazy { Parkings(database.dao()) }
    val backup by lazy { Backup(database.dao(), FileSystem.SYSTEM, photosDir.toOkioPath()) }
    val settings by lazy { Settings(this) }
    val locator by lazy { Locator(this) }
    val notices by lazy { Notices(this) }
    val log by lazy {
        val format = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS")
        EventLog(FileSystem.SYSTEM, File(filesDir, "registro.txt").toOkioPath()) { LocalDateTime.now().format(format) }
    }

    private val importing = Mutex()

    override fun onCreate() {
        super.onCreate()
        notices.createChannels()
        scope.launch {
            ready()
            parkings.finishPending(System.currentTimeMillis()).forEach {
                log.add("Medición sin terminar de ${it.car.name}: queda en duda")
                notices.saved(it)
            }
        }
    }

    /**
     * Trae una vez los datos de la app anterior a la 1.0. Se espera a que acabe
     * antes de atender al coche: el aviso puede llegar en el primer arranque.
     */
    suspend fun ready() = importing.withLock {
        if (settings.legacyImported) return@withLock
        val result = backup.importLegacy(File(filesDir, "data").toOkioPath(), settings.legacyZones)
        log.add("Datos de la app anterior: $result")
        settings.legacyImported = true
    }
}

val Context.app get() = applicationContext as App
