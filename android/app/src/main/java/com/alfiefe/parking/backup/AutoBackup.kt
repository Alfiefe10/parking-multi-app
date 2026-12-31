package com.alfiefe.parking.backup

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.alfiefe.parking.App
import com.alfiefe.parking.BuildConfig
import com.alfiefe.parking.app
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okio.Path.Companion.toOkioPath
import java.io.File
import java.time.LocalDate
import java.util.concurrent.TimeUnit

/** Copia sola a la carpeta elegida cada vez que cambian los datos. */
class AutoBackup(private val app: App) {

    /** @param savedAt null si aún no se ha hecho ninguna */
    data class State(val folder: String, val savedAt: Long?, val failed: Boolean)

    private val running = Mutex()
    private val _state = MutableStateFlow(read())
    val state = _state.asStateFlow()

    private fun read(): State? = app.settings.backupFolder?.let {
        State(BackupFolder(app.contentResolver, it).name, app.settings.backupAt, app.settings.backupFailed)
    }

    /** Cada cambio la aplaza un poco: planta, nota y calle llegan seguidas y basta una copia. */
    suspend fun watch() = app.parkings.changes.collect { if (app.settings.backupFolder != null) schedule() }

    suspend fun setFolder(tree: Uri?) {
        val old = app.settings.backupFolder
        if (tree != null) app.contentResolver.takePersistableUriPermission(tree, READ_AND_WRITE)
        app.settings.setBackupFolder(tree)
        if (old != null && old != tree) {
            runCatching { app.contentResolver.releasePersistableUriPermission(old, READ_AND_WRITE) }
        }
        _state.value = read()
        if (tree != null) run()
    }

    suspend fun run() = running.withLock { withContext(Dispatchers.IO) { copy() } }

    private suspend fun copy() {
        val tree = app.settings.backupFolder ?: return
        val file = File(app.cacheDir, "copia-automatica.zip")
        try {
            // Sin coches no hay nada que salvar, y taparía la copia buena del día.
            if (app.parkings.allCars().isEmpty()) return
            val mark = app.backup.fingerprint()
            if (mark == app.settings.backupMark && !app.settings.backupFailed) return
            val now = System.currentTimeMillis()
            app.backup.write(file.toOkioPath(), BuildConfig.VERSION_NAME, now)
            BackupFolder(app.contentResolver, tree).save(file, LocalDate.now().toString())
            app.settings.backupDone(mark, now)
            app.log.add("Copia automática guardada")
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            // La carpeta ya no está, se ha retirado el permiso, no queda espacio…
            app.settings.backupFailed = true
            app.log.add("Fallo en la copia automática: $error")
        } finally {
            file.delete()
        }
        _state.value = read()
    }

    private fun schedule() {
        val request = OneTimeWorkRequestBuilder<BackupWorker>().setInitialDelay(1, TimeUnit.MINUTES).build()
        WorkManager.getInstance(app).enqueueUniqueWork("copia", ExistingWorkPolicy.REPLACE, request)
    }

    private companion object {
        const val READ_AND_WRITE = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
    }
}

class BackupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        applicationContext.app.autoBackup.run()
        return Result.success()
    }
}
