package com.alfiefe.parking.ui

import android.Manifest.permission.BLUETOOTH_CONNECT
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.alfiefe.parking.R
import com.alfiefe.parking.model.CarLink
import com.alfiefe.parking.model.LinkKind

/** Tocar una fila ya añade el coche, con el nombre de su Bluetooth. */
@Composable
fun AddCarScreen(model: AppModel) {
    val cars by model.cars.collectAsStateWithLifecycle()
    var devices by remember { mutableStateOf(emptyList<PairedDevice>()) }
    var allowed by remember { mutableStateOf(model.granted(BLUETOOTH_CONNECT)) }
    var showOthers by remember { mutableStateOf(false) }
    // Se puede volver de los ajustes con el Bluetooth encendido o un coche recién enlazado.
    LifecycleResumeEffect(allowed) {
        devices = model.pairedDevices()
        onPauseOrDispose { }
    }
    val ask = rememberLauncherForActivityResult(RequestPermission()) { allowed = it }

    val taken = cars.orEmpty().flatMap { it.car.links }.map { it.key.uppercase() }
    val (likely, others) = devices.filter { it.address.uppercase() !in taken }.partition { it.isCar }

    Page(model, stringResource(R.string.which_car)) {
        when {
            !allowed -> {
                Text(stringResource(R.string.bluetooth_needed))
                Button(onClick = { ask.launch(BLUETOOTH_CONNECT) }) { Text(stringResource(R.string.allow)) }
            }

            !model.bluetoothIsOn -> Text(stringResource(R.string.bluetooth_off))
            else -> {
                Text(stringResource(R.string.which_car_text))
                likely.forEach { DeviceRow(model, it) }
                if (others.isNotEmpty()) {
                    if (showOthers || likely.isEmpty()) {
                        others.forEach { DeviceRow(model, it) }
                    } else {
                        TextButton(onClick = { showOthers = true }) { Text(stringResource(R.string.other_devices)) }
                    }
                }
            }
        }
        val name = stringResource(R.string.my_car)
        TextButton(onClick = { model.addCar(name, CarLink(LinkKind.CABLE, "usb")) }) { Text(stringResource(R.string.with_cable)) }
        TextButton(onClick = { model.addCar(name, null) }) { Text(stringResource(R.string.without_bluetooth)) }
    }
}

@Composable
private fun DeviceRow(model: AppModel, device: PairedDevice) {
    Card(Modifier.fillMaxWidth()) {
        ListItem(
            headlineContent = { Text(device.name) },
            modifier = Modifier.clickable {
                model.addCar(device.name, CarLink(LinkKind.BLUETOOTH, device.address, device.name))
            },
        )
    }
}
