package com.alfiefe.parking.ui

import android.Manifest.permission.BLUETOOTH_CONNECT
import android.Manifest.permission.POST_NOTIFICATIONS
import android.annotation.SuppressLint
import android.app.Application
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothManager
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.alfiefe.parking.BuildConfig
import com.alfiefe.parking.R
import com.alfiefe.parking.app
import com.alfiefe.parking.data.CarNow
import com.alfiefe.parking.data.Restored
import com.alfiefe.parking.detect.findStreet
import com.alfiefe.parking.model.Car
import com.alfiefe.parking.model.CarLink
import com.alfiefe.parking.model.LinkKind
import com.alfiefe.parking.model.Parking
import com.alfiefe.parking.model.Place
import com.alfiefe.parking.model.Site
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okio.Path.Companion.toOkioPath
import java.io.File
import java.io.IOException

sealed interface Screen {
    data class OneCar(val carId: String) : Screen
    data object AddCar : Screen
    data object Settings : Screen
}

/** Qué falta para que la app guarde sola. */
enum class Problem { BLUETOOTH, LOCATION, ALWAYS, LOCATION_OFF, NOTIFICATIONS, BATTERY }

/** Un mensaje breve al pie, con un botón para deshacer si procede. */
class Message(val text: String, val undo: (suspend () -> Unit)? = null)

class PairedDevice(val address: String, val name: String, val isCar: Boolean)

class AppModel(application: Application) : AndroidViewModel(application) {
    private val app = application.app
    private val parkings = app.parkings

    private val _stack = MutableStateFlow<List<Screen>>(emptyList())
    val stack = _stack.asStateFlow()

    val cars: StateFlow<List<CarNow>?> = parkings.cars.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val sites: StateFlow<List<Site>> = parkings.sites.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _problem = MutableStateFlow<Problem?>(null)
    val problem = _problem.asStateFlow()

    /** Todo lo que falta, tenga ya coche o no. Null hasta que se mira. */
    private val _missing = MutableStateFlow<List<Problem>?>(null)
    val missing = _missing.asStateFlow()

    /** La pantalla que pide los permisos de una vez. */
    private val _setup = MutableStateFlow(false)
    val setup = _setup.asStateFlow()

    private val _message = MutableStateFlow<Message?>(null)
    val message = _message.asStateFlow()

    /** Dónde estás, para la distancia. Solo con la app abierta. */
    private val _here = MutableStateFlow<Place?>(null)
    val here = _here.asStateFlow()

    /** El coche que se está apuntando a mano. */
    private val _parking = MutableStateFlow<String?>(null)
    val parkingCar = _parking.asStateFlow()

    private val _streetNames = MutableStateFlow(app.settings.streetNames)
    val streetNames = _streetNames.asStateFlow()

    fun open(screen: Screen) = _stack.update { it - screen + screen }
    fun back() = _stack.update { it.dropLast(1) }
    fun messageShown() {
        _message.value = null
    }

    fun history(carId: String): Flow<List<Parking>> = parkings.history(carId)

    fun refreshStatus() {
        _here.value = app.locator.lastKnown().maxByOrNull { it.at }
        viewModelScope.launch {
            app.ready()
            val automatic = parkings.allCars().any { it.links.isNotEmpty() }
            val bluetooth = parkings.allCars().any { car -> car.links.any { it.kind == LinkKind.BLUETOOTH } }
            val missing = missing()
            _missing.value = missing
            _problem.value = missing.firstOrNull { automatic && (bluetooth || it != Problem.BLUETOOTH) }
            if (missing.isNotEmpty() && !app.settings.setupSeen) _setup.value = true
        }
    }

    private fun missing(): List<Problem> = buildList {
        if (!granted(BLUETOOTH_CONNECT)) add(Problem.BLUETOOTH)
        if (!app.locator.allowed) add(Problem.LOCATION)
        if (!app.locator.allowedAlways) add(Problem.ALWAYS)
        if (!app.locator.isOn) add(Problem.LOCATION_OFF)
        if (Build.VERSION.SDK_INT >= 33 && !granted(POST_NOTIFICATIONS)) add(Problem.NOTIFICATIONS)
        if (app.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(app.packageName) == false) add(Problem.BATTERY)
    }

    fun openSetup() {
        _setup.value = true
    }

    fun closeSetup() {
        app.settings.setupSeen = true
        _setup.value = false
    }

    fun granted(permission: String) = app.checkSelfPermission(permission) == PERMISSION_GRANTED

    val bluetoothIsOn get() = app.getSystemService(BluetoothManager::class.java)?.adapter?.isEnabled == true

    /** Los Bluetooth ya enlazados, primero los que parecen un coche. */
    @SuppressLint("MissingPermission")
    fun pairedDevices(): List<PairedDevice> {
        if (!granted(BLUETOOTH_CONNECT)) return emptyList()
        val adapter = app.getSystemService(BluetoothManager::class.java)?.adapter ?: return emptyList()
        return adapter.bondedDevices.orEmpty().map { device ->
            val type = device.bluetoothClass?.deviceClass
            PairedDevice(
                address = device.address,
                name = device.alias ?: device.name ?: device.address,
                isCar = type == BluetoothClass.Device.AUDIO_VIDEO_CAR_AUDIO ||
                    type == BluetoothClass.Device.AUDIO_VIDEO_HANDSFREE,
            )
        }.sortedWith(compareByDescending<PairedDevice> { it.isCar }.thenBy { it.name.lowercase() })
    }

    // --- Coches ---

    fun addCar(name: String, link: CarLink?) = launch {
        val car = parkings.addCar(name, listOfNotNull(link), now())
        _stack.value = listOf(Screen.OneCar(car.id))
        refreshStatus()
    }

    fun rename(car: Car, name: String) = launch { if (name.isNotBlank()) parkings.saveCar(car.copy(name = name.trim()), now()) }

    fun archive(car: Car, archived: Boolean) = launch {
        parkings.saveCar(car.copy(archived = archived), now())
        if (archived) _stack.value = emptyList()
    }

    suspend fun historySize(carId: String) = parkings.historySize(carId)

    fun delete(car: Car) = launch {
        _stack.value = emptyList()
        parkings.deleteCar(car.id)
    }

    // --- Aparcamientos ---

    fun parkHere(carId: String) {
        if (_parking.value != null) return
        _parking.value = carId
        launch {
            try {
                val start = now()
                val capture = app.locator.measure(start)
                val saved = parkings.parkHere(carId, capture.best, start) ?: return@launch
                app.log.add("${saved.car.name}, a mano: ${saved.parking.place} de ${capture.fixes.size} posiciones")
                saved.parking.place?.let { _here.value = it }
                app.findStreet(saved.parking)
            } finally {
                _parking.value = null
            }
        }
    }

    fun confirm(parking: Parking) = launch {
        parkings.confirm(parking.id, now())
        app.log.add("Confirmado por el usuario: ${parking.place}")
        app.notices.cancel(parking.id)
    }

    fun reject(parking: Parking) = launch {
        parkings.reject(parking.id, now())
        app.log.add("Rechazado por el usuario: ${parking.place}")
        app.notices.cancel(parking.id)
        _message.value = Message(app.getString(R.string.removed)) { parkings.restore(parking, now()) }
    }

    fun saveDetails(parking: Parking, level: String, note: String) = launch {
        parkings.setLevel(parking.id, level, now())
        parkings.setNote(parking.id, note, now())
    }

    fun saveSite(name: String, place: Place) = launch { if (name.isNotBlank()) parkings.saveSite(name, place, now()) }

    fun deleteSite(site: Site) = launch {
        parkings.deleteSite(site.id)
        _message.value = Message(app.getString(R.string.removed)) { parkings.updateSite(site, now()) }
    }

    // --- Ajustes ---

    val autoBackup = app.autoBackup.state

    fun setBackupFolder(tree: Uri?) = launch { app.autoBackup.setFolder(tree) }

    fun setStreetNames(on: Boolean) {
        app.settings.streetNames = on
        _streetNames.value = on
    }

    fun writeBackup(target: Uri) = launch {
        val done = withContext(Dispatchers.IO) {
            val file = File(app.cacheDir, "copia.zip")
            runCatching {
                app.backup.write(file.toOkioPath(), BuildConfig.VERSION_NAME, now())
                app.contentResolver.openOutputStream(target)!!.use { out -> file.inputStream().use { it.copyTo(out) } }
            }.also { file.delete() }.isSuccess
        }
        _message.value = Message(app.getString(if (done) R.string.backup_done else R.string.backup_failed))
    }

    fun restoreBackup(source: Uri) = launch {
        val result = withContext(Dispatchers.IO) {
            val file = File(app.cacheDir, "restaurar.zip")
            try {
                app.contentResolver.openInputStream(source)?.use { input -> file.outputStream().use { input.copyTo(it) } }
                app.backup.restore(file.toOkioPath())
            } catch (error: Exception) {
                // Sin espacio, o quien lo comparte no ha dado permiso para leerlo.
                if (error !is IOException && error !is SecurityException) throw error
                app.log.add("No se puede abrir la copia: $error")
                null
            } finally {
                file.delete()
            }
        }
        app.log.add("Copia importada: $result")
        // Lo restaurado se ve en la lista de coches.
        if (result is Restored.Done) _stack.value = emptyList()
        _message.value = Message(
            when (result) {
                null -> app.getString(R.string.cannot_open)
                Restored.NotABackup -> app.getString(R.string.not_a_backup)
                Restored.FromNewerApp -> app.getString(R.string.newer_backup)
                is Restored.Done -> buildString {
                    append(app.getString(R.string.restored, result.cars, result.parkings))
                    if (result.unlinked.isNotEmpty()) {
                        append("\n").append(app.getString(R.string.restored_unlinked, result.unlinked.joinToString()))
                    }
                }
            },
        )
        refreshStatus()
    }

    suspend fun log(): String = withContext(Dispatchers.IO) { app.log.read() }

    fun launch(block: suspend () -> Unit) {
        viewModelScope.launch { block() }
    }

    private fun now() = System.currentTimeMillis()
}
