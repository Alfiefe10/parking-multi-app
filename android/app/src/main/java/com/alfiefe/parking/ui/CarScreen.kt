package com.alfiefe.parking.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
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
import com.alfiefe.parking.model.Car
import com.alfiefe.parking.model.Parking
import com.alfiefe.parking.rules.containing

private enum class Dialog { RENAME, SITE, DELETE, DETAILS }

@Composable
fun CarScreen(model: AppModel, now: CarNow, isHome: Boolean) {
    val context = LocalContext.current
    val car = now.car
    val parking = now.parking
    val problem by model.problem.collectAsStateWithLifecycle()
    val here by model.here.collectAsStateWithLifecycle()
    val sites by model.sites.collectAsStateWithLifecycle()
    val history by remember(car.id) { model.history(car.id) }.collectAsStateWithLifecycle(emptyList())
    var dialog by rememberSaveable { mutableStateOf<Dialog?>(null) }

    Page(
        model = model,
        title = car.name,
        canGoBack = !isHome,
        actions = {
            parking?.place?.let { place ->
                TextButton(onClick = { context.send(place, car.name) }) { Text(stringResource(R.string.send)) }
            }
            if (isHome) {
                IconButton(onClick = { model.open(Screen.Settings) }) {
                    Icon(painterResource(R.drawable.ic_settings), stringResource(R.string.settings))
                }
            }
            CarMenu(model, now, isHome, onDialog = { dialog = it })
        },
    ) {
        problem?.let { ProblemCard(model, it) }
        Whereabouts(now, here)

        if (parking != null && !now.driving) {
            if (parking.doubt != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (parking.place != null) {
                        OutlinedButton(onClick = { model.confirm(parking) }) { Text(stringResource(R.string.yes_here)) }
                    }
                    OutlinedButton(onClick = { model.reject(parking) }) { Text(stringResource(R.string.not_parked)) }
                }
            }
            parking.place?.let { place ->
                Button(onClick = { context.goTo(place, car.name) }, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.go_to_car))
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ParkButton(model, car.id, Modifier.weight(1f))
            if (parking != null) {
                OutlinedButton(onClick = { dialog = Dialog.DETAILS }, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.details))
                }
            }
        }

        val before = history.filter { it.id != parking?.id }
        if (before.isNotEmpty()) {
            Text(stringResource(R.string.history), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp))
            Card(Modifier.fillMaxWidth()) {
                before.take(MAX_ROWS).forEachIndexed { index, old ->
                    if (index > 0) HorizontalDivider()
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                        Text(context.where(old, old.place?.let(sites::containing)))
                        Text(
                            context.whenParked(old.at, System.currentTimeMillis()),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }

    when (dialog) {
        Dialog.RENAME -> NameDialog(stringResource(R.string.edit_name), car.name, { dialog = null }) { model.rename(car, it) }
        Dialog.SITE -> parking?.place?.let { place ->
            NameDialog(stringResource(R.string.site_name), "", { dialog = null }) { model.saveSite(it, place) }
        }

        Dialog.DELETE -> DeleteDialog(model, car) { dialog = null }
        Dialog.DETAILS -> parking?.let { DetailsSheet(model, it) { dialog = null } }
        null -> Unit
    }
}

@Composable
private fun CarMenu(model: AppModel, now: CarNow, isHome: Boolean, onDialog: (Dialog) -> Unit) {
    var open by remember { mutableStateOf(false) }
    IconButton(onClick = { open = true }) {
        Icon(painterResource(R.drawable.ic_more), stringResource(R.string.more_options))
    }
    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
        @Composable
        fun item(text: Int, action: () -> Unit) =
            DropdownMenuItem(text = { Text(stringResource(text)) }, onClick = { open = false; action() })

        if (isHome) item(R.string.add_car) { model.open(Screen.AddCar) }
        if (now.parking?.place != null && now.site == null) item(R.string.save_as_site) { onDialog(Dialog.SITE) }
        item(R.string.edit_name) { onDialog(Dialog.RENAME) }
        item(if (now.car.archived) R.string.unarchive else R.string.archive) { model.archive(now.car, !now.car.archived) }
        item(R.string.delete) { onDialog(Dialog.DELETE) }
    }
}

@Composable
private fun DeleteDialog(model: AppModel, car: Car, onDismiss: () -> Unit) {
    val count by produceState<Int?>(null) { value = model.historySize(car.id) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.delete_title, car.name)) },
        text = { count?.let { Text(stringResource(R.string.delete_text, it)) } },
        confirmButton = {
            TextButton(enabled = count != null, onClick = { onDismiss(); model.delete(car) }) {
                Text(stringResource(R.string.delete))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DetailsSheet(model: AppModel, parking: Parking, onDismiss: () -> Unit) {
    var level by rememberSaveable { mutableStateOf(parking.level.orEmpty()) }
    var note by rememberSaveable { mutableStateOf(parking.note.orEmpty()) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.how_to_find), style = MaterialTheme.typography.titleLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("−3", "−2", "−1", "0", "1").forEach { floor ->
                    FilterChip(selected = level == floor, onClick = { level = if (level == floor) "" else floor }, label = { Text(floor) })
                }
            }
            OutlinedTextField(level, { level = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.level)) })
            OutlinedTextField(note, { note = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.note)) })
            Button(onClick = { model.saveDetails(parking, level, note); onDismiss() }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.save))
            }
        }
    }
}

private const val MAX_ROWS = 100
