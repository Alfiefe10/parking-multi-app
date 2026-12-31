package com.alfiefe.parking.ui

import android.Manifest.permission.ACCESS_BACKGROUND_LOCATION
import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.Manifest.permission.BLUETOOTH_CONNECT
import android.Manifest.permission.POST_NOTIFICATIONS
import android.app.Activity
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
    val context = LocalContext.current
    val activity = LocalActivity.current
    var explainAlways by remember { mutableStateOf(false) }
    val always = context.packageManager.backgroundPermissionOptionLabel.toString()

    val ask = rememberLauncherForActivityResult(RequestMultiplePermissions()) { results ->
        model.refreshStatus()
        // Denegado dos veces, el sistema ya no pregunta: solo quedan los ajustes.
        val blocked = results.any { (permission, granted) ->
            !granted && activity?.shouldShowRequestPermissionRationale(permission) == false
        }
        if (blocked) activity?.openAppSettings()
    }

    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                when (problem) {
                    Problem.LOCATION -> stringResource(R.string.auto_no_location)
                    Problem.ALWAYS -> stringResource(R.string.auto_not_always, always)
                    Problem.BLUETOOTH -> stringResource(R.string.auto_no_bluetooth)
                    Problem.LOCATION_OFF -> stringResource(R.string.auto_location_off)
                    Problem.NOTIFICATIONS -> stringResource(R.string.auto_no_notifications)
                },
                modifier = Modifier.weight(1f).padding(vertical = 12.dp),
            )
            TextButton(onClick = {
                when (problem) {
                    Problem.LOCATION -> ask.launch(arrayOf(ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION))
                    Problem.ALWAYS -> explainAlways = true
                    Problem.BLUETOOTH -> ask.launch(arrayOf(BLUETOOTH_CONNECT))
                    Problem.LOCATION_OFF -> context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                    Problem.NOTIFICATIONS -> ask.launch(arrayOf(POST_NOTIFICATIONS))
                }
            }) { Text(stringResource(R.string.fix)) }
        }
    }

    if (explainAlways) {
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
}

private fun Activity.openAppSettings() =
    startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
