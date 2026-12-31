package com.alfiefe.parking.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.alfiefe.parking.R

/** Todos los permisos de una vez: se pulsa un botón y van saliendo uno detrás de otro. */
@Composable
fun SetupScreen(model: AppModel, missing: List<Problem>) {
    val always = LocalContext.current.packageManager.backgroundPermissionOptionLabel.toString()
    val fix = rememberFix(model)
    var asked by rememberSaveable { mutableStateOf<Problem?>(null) }
    // Al conceder uno se pide el siguiente. Si lo rechaza no se insiste: decide cuándo seguir.
    LaunchedEffect(missing) {
        if (asked != null && asked !in missing) {
            asked = missing.firstOrNull()
            asked?.let(fix)
        }
    }
    BackHandler { model.closeSetup() }

    Page(model, stringResource(R.string.setup_title), canGoBack = false) {
        Text(stringResource(R.string.setup_text))
        Step(R.string.setup_bluetooth, stringResource(R.string.setup_bluetooth_text), Problem.BLUETOOTH !in missing)
        Step(R.string.setup_location, stringResource(R.string.setup_location_text), Problem.LOCATION !in missing)
        Step(R.string.setup_always, stringResource(R.string.setup_always_text, always), Problem.ALWAYS !in missing)
        Step(R.string.setup_notifications, stringResource(R.string.setup_notifications_text), Problem.NOTIFICATIONS !in missing)
        Step(R.string.setup_battery, stringResource(R.string.setup_battery_text), Problem.BATTERY !in missing)
        if (Problem.LOCATION_OFF in missing) Text(stringResource(R.string.auto_location_off), color = MaterialTheme.colorScheme.error)

        if (missing.isEmpty()) {
            Button(onClick = model::closeSetup, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.setup_done)) }
        } else {
            Button(onClick = { asked = missing.first(); fix(missing.first()) }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.setup_allow))
            }
            TextButton(onClick = model::closeSetup, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.setup_later)) }
        }
    }
}

@Composable
private fun Step(title: Int, why: String, done: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
            Text(why, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(
            stringResource(if (done) R.string.setup_ready else R.string.setup_missing),
            color = if (done) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
        )
    }
}
