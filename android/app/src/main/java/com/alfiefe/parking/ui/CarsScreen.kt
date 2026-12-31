package com.alfiefe.parking.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.alfiefe.parking.R
import com.alfiefe.parking.data.CarNow
import com.alfiefe.parking.model.Place
import com.alfiefe.parking.rules.distanceTo

@Composable
fun CarsScreen(model: AppModel, cars: List<CarNow>) {
    val problem by model.problem.collectAsStateWithLifecycle()
    var showArchived by rememberSaveable { mutableStateOf(false) }
    val (archived, visible) = cars.partition { it.car.archived }

    Page(
        model = model,
        title = stringResource(R.string.cars_title),
        canGoBack = false,
        actions = {
            IconButton(onClick = { model.open(Screen.Settings) }) {
                Icon(painterResource(R.drawable.ic_settings), stringResource(R.string.settings))
            }
        },
    ) {
        problem?.let { ProblemCard(model, it) }
        if (cars.isEmpty()) Welcome(model)

        // Arriba, el último aparcado: casi siempre es el que se busca.
        visible.sortedByDescending { it.parking?.at ?: 0 }.forEach { CarCard(model, it) }
        if (cars.isNotEmpty()) {
            TextButton(onClick = { model.open(Screen.AddCar) }) { Text("+ " + stringResource(R.string.add_car)) }
        }
        if (archived.isNotEmpty()) {
            TextButton(onClick = { showArchived = !showArchived }) {
                Text(
                    if (showArchived) stringResource(R.string.hide_archived)
                    else stringResource(R.string.show_archived, archived.size),
                )
            }
            if (showArchived) archived.forEach { CarCard(model, it) }
        }
    }
}

@Composable
private fun Welcome(model: AppModel) {
    val restore = rememberLauncherForActivityResult(OpenDocument()) { it?.let(model::restoreBackup) }
    Column(Modifier.padding(vertical = 32.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(stringResource(R.string.welcome_title), style = MaterialTheme.typography.headlineMedium)
        Text(stringResource(R.string.welcome_text), style = MaterialTheme.typography.bodyLarge)
        Button(onClick = { model.open(Screen.AddCar) }, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.add_my_car))
        }
        TextButton(onClick = { restore.launch(ZIP_TYPES) }, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.restore_backup))
        }
    }
}

@Composable
private fun CarCard(model: AppModel, now: CarNow) {
    val context = LocalContext.current
    val here by model.here.collectAsStateWithLifecycle()
    Card(onClick = { model.open(Screen.OneCar(now.car.id)) }, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(now.car.name, style = MaterialTheme.typography.titleLarge)
            Whereabouts(now, here)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                ParkButton(model, now.car.id, Modifier.weight(1f))
                now.parking?.place?.let { place ->
                    Button(onClick = { context.goTo(place, now.car.name) }, modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.go))
                    }
                }
            }
        }
    }
}

/** Dónde está, desde cuándo, a qué distancia y si hay dudas. */
@Composable
fun Whereabouts(now: CarNow, here: Place?) {
    val context = LocalContext.current
    val parking = now.parking
    if (now.driving) {
        Text(stringResource(R.string.driving), style = MaterialTheme.typography.bodyLarge)
        return
    }
    if (parking == null) {
        Text(stringResource(R.string.never_parked), style = MaterialTheme.typography.bodyLarge)
        return
    }
    val level = parking.level?.let { stringResource(R.string.level_value, it) }
    Text(
        listOfNotNull(context.where(parking, now.site), level).joinToString(" · "),
        style = MaterialTheme.typography.bodyLarge,
    )
    val distance = parking.place?.let { place -> here?.distanceTo(place) }
        ?.let { stringResource(R.string.distance, context.distanceText(it)) }
    Text(
        listOfNotNull(context.whenParked(parking.at, System.currentTimeMillis()), distance).joinToString(" · "),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    parking.note?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
    parking.doubt?.let { Text(it.text(context), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
}

@Composable
fun ParkButton(model: AppModel, carId: String, modifier: Modifier = Modifier) {
    val busy by model.parkingCar.collectAsStateWithLifecycle()
    val launch = rememberLocationRequest { model.parkHere(carId) }
    OutlinedButton(onClick = launch, enabled = busy == null, modifier = modifier) {
        Text(stringResource(if (busy == carId) R.string.measuring else R.string.park_here))
    }
}

val ZIP_TYPES = arrayOf("application/zip", "application/octet-stream")
