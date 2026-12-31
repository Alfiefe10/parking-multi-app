package com.alfiefe.parking

import android.app.Application
import android.content.Context
import com.alfiefe.parking.backup.AutoBackup
import com.alfiefe.parking.data.EventLog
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

    val photosDir get() = File(filesDir, "photos")
    private val storage by lazy { Storage(this, photosDir) }
    val parkings get() = storage.parkings
    val backup get() = storage.backup
    val settings by lazy { Settings(this) }
    val locator by lazy { Locator(this) }
    val notices by lazy { Notices(this) }
    val autoBackup by lazy { AutoBackup(this) }
    val log by lazy {
        val format = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS")
        // En la carpeta externa de la app: ninguna otra la ve, pero se puede leer con adb.
        val folder = getExternalFilesDir(null) ?: filesDir
        EventLog(FileSystem.SYSTEM, File(folder, "registro.txt").toOkioPath()) { LocalDateTime.now().format(format) }
    }

    private val importing = Mutex()

    override fun onCreate() {
        super.onCreate()
        notices.createChannels()
        scope.launch {
            log.add("Arranca ${BuildConfig.VERSION_NAME}")
            ready()
            parkings.finishPending(System.currentTimeMillis()).forEach {
                log.add("Medición sin terminar de ${it.car.name}: queda en duda")
                notices.saved(it)
            }
            autoBackup.watch()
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
