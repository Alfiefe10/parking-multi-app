package com.alfiefe.parking.ui

import android.Manifest.permission.ACCESS_BACKGROUND_LOCATION
import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.Manifest.permission.BLUETOOTH_CONNECT
import android.Manifest.permission.POST_NOTIFICATIONS
import android.annotation.SuppressLint
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.alfiefe.parking.R

/** Lo primero que falta para guardar solo, con el botón que lo arregla. No sale si todo va bien. */
@Composable
fun ProblemCard(model: AppModel, problem: Problem) {
    val always = LocalContext.current.packageManager.backgroundPermissionOptionLabel.toString()
    val fix = rememberFix(model)
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                when (problem) {
                    Problem.BLUETOOTH -> stringResource(R.string.auto_no_bluetooth)
                    Problem.LOCATION -> stringResource(R.string.auto_no_location)
                    Problem.ALWAYS -> stringResource(R.string.auto_not_always, always)
                    Problem.LOCATION_OFF -> stringResource(R.string.auto_location_off)
                    Problem.NOTIFICATIONS -> stringResource(R.string.auto_no_notifications)
                    Problem.BATTERY -> stringResource(R.string.auto_battery)
                },
                modifier = Modifier.weight(1f).padding(vertical = 12.dp),
            )
            TextButton(onClick = { fix(problem) }) { Text(stringResource(R.string.fix)) }
        }
    }
}

/** Pide lo que falta, o abre el ajuste del móvil donde se cambia. */
@Composable
fun rememberFix(model: AppModel): (Problem) -> Unit {
    val context = LocalContext.current
    val activity = LocalActivity.current
    var explainAlways by remember { mutableStateOf(false) }

    val ask = rememberLauncherForActivityResult(RequestMultiplePermissions()) { results ->
        model.refreshStatus()
        // Denegado dos veces, el sistema ya no pregunta: solo quedan los ajustes.
        val blocked = results.any { (permission, granted) ->
            !granted && activity?.shouldShowRequestPermissionRationale(permission) == false
        }
        if (blocked) activity?.openAppSettings()
    }

    if (explainAlways) {
        val always = context.packageManager.backgroundPermissionOptionLabel.toString()
        AlertDialog(
            onDismissRequest = { explainAlways = false },
            title = { Text(stringResource(R.string.always_title)) },
            text = { Text(stringResource(R.string.always_text, always)) },
            confirmButton = {
                TextButton(onClick = {
                    explainAlways = false
                    ask.launch(arrayOf(ACCESS_BACKGROUND_LOCATION))
                }) { Text(stringResource(R.string.open_permission)) }
            },
            dismissButton = { TextButton(onClick = { explainAlways = false }) { Text(stringResource(R.string.by_hand)) } },
        )
    }

    return { problem ->
        when (problem) {
            Problem.BLUETOOTH -> ask.launch(arrayOf(BLUETOOTH_CONNECT))
            Problem.LOCATION -> ask.launch(arrayOf(ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION))
            Problem.ALWAYS -> explainAlways = true
            Problem.LOCATION_OFF -> context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
            Problem.NOTIFICATIONS -> ask.launch(arrayOf(POST_NOTIFICATIONS))
            Problem.BATTERY -> context.askBattery()
        }
    }
}

@SuppressLint("BatteryLife") // Tiene que atender al coche con la app cerrada desde hace días.
private fun Context.askBattery() {
    try {
        startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.fromParts("package", packageName, null)))
    } catch (_: ActivityNotFoundException) {
        startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
    }
}

private fun Activity.openAppSettings() =
    startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
