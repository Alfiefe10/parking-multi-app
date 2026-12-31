package com.alfiefe.parking.detect

import android.app.Service
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import com.alfiefe.parking.App
import com.alfiefe.parking.app
import com.alfiefe.parking.model.Origin
import com.alfiefe.parking.model.Parking
import com.alfiefe.parking.rules.Capture
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Mide dónde se ha quedado el coche. Dura menos de un minuto. */
class CaptureService : Service() {
    private val jobs = mutableSetOf<Job>()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val id = intent?.getStringExtra(PARKING_ID)
        val started = runCatching {
            startForeground(NOTIFICATION_ID, app.notices.measuring(), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        }
        started.exceptionOrNull()?.let { app.log.add("El sistema no deja medir en primer plano: $it") }
        if (id == null) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        val job = app.scope.launch { app.finishParking(id) }
        jobs += job
        job.invokeOnCompletion {
            mainExecutor.execute {
                jobs -= job
                if (jobs.isEmpty()) stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    companion object {
        private const val PARKING_ID = "parking"
        private const val NOTIFICATION_ID = 1

        suspend fun start(app: App, parking: Parking) {
            if (!app.locator.allowedAlways) {
                app.log.add("Sin permiso de ubicación siempre: solo cuento con la última posición")
                app.finishParking(parking.id, measure = false)
                return
            }
            try {
                app.startForegroundService(Intent(app, CaptureService::class.java).putExtra(PARKING_ID, parking.id))
            } catch (error: IllegalStateException) {
                // El sistema permite este arranque tras un aviso de Bluetooth, pero no
                // tras el del cable ni en todos los fabricantes.
                app.log.add("Servicio no permitido, mido con un trabajo: $error")
                CaptureWorker.enqueue(app, parking.id)
            }
        }
    }
}

/** Mide, decide y avisa. */
suspend fun App.finishParking(id: String, measure: Boolean = true) {
    val parking = parkings.parking(id) ?: return
    val known = locator.lastKnown()
    val capture = if (measure) {
        locator.measure(parking.at, known) { provider, place ->
            log.add("  $provider ${place.lat},${place.lon} ±${place.accuracyM?.toInt()} m a los ${(place.at - parking.at) / 1000} s")
        }
    } else {
        Capture(parking.at, known)
    }
    val bluetoothOn = parking.origin != Origin.BLUETOOTH || bluetoothIsOn()
    val saved = parkings.captured(id, Capture(parking.at, capture.fixes, bluetoothOn), System.currentTimeMillis())
    if (saved == null) {
        log.add("Nada que guardar: el coche ha vuelto a conectar o no se ha movido")
        return
    }
    val seconds = (System.currentTimeMillis() - parking.at) / 1000
    log.add("${saved.car.name}: ${saved.parking.status} ${saved.parking.doubt ?: ""} ${saved.parking.place}, a los $seconds s con ${capture.fixes.size} posiciones")
    notices.saved(saved)
    findStreet(saved.parking)
    parkings.parking(id)?.let { notices.saved(saved.copy(parking = it), update = true) }
}

suspend fun App.findStreet(parking: Parking) {
    val place = parking.place ?: return
    if (!settings.streetNames) return
    val street = locator.address(place)
    log.add("Calle: ${street ?: "sin respuesta"}")
    street?.let { parkings.setAddress(parking.id, it) }
}

private fun Context.bluetoothIsOn() = getSystemService(BluetoothManager::class.java)?.adapter?.isEnabled == true
