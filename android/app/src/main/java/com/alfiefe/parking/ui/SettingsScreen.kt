package com.alfiefe.parking.ui

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.alfiefe.parking.BuildConfig
import com.alfiefe.parking.R
import com.alfiefe.parking.backup.BackupFolder
import java.io.File
import java.time.LocalDate

@Composable
fun SettingsScreen(model: AppModel) {
    val context = LocalContext.current
    val problem by model.problem.collectAsStateWithLifecycle()
    val sites by model.sites.collectAsStateWithLifecycle()
    val streetNames by model.streetNames.collectAsStateWithLifecycle()
    val write = rememberLauncherForActivityResult(CreateDocument("application/zip")) { it?.let(model::writeBackup) }
    val read = rememberLauncherForActivityResult(OpenDocument()) { it?.let(model::restoreBackup) }

    Page(model, stringResource(R.string.settings)) {
        Section(R.string.auto_title)
        problem?.let { ProblemCard(model, it) } ?: Text(stringResource(R.string.auto_ok))
        TextButton(onClick = model::openSetup) { Text(stringResource(R.string.see_permissions)) }

        Section(R.string.my_sites)
        Explanation(R.string.my_sites_text)
        sites.forEach { site ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(site.name, Modifier.weight(1f))
                TextButton(onClick = { model.deleteSite(site) }) { Text(stringResource(R.string.delete)) }
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 16.dp)) {
                Section(R.string.street_names)
                Explanation(R.string.street_names_text)
            }
            Switch(checked = streetNames, onCheckedChange = model::setStreetNames)
        }

        Section(R.string.backup)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(onClick = { write.launch("ParkingMulti-${LocalDate.now()}.zip") }, modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.make_backup))
            }
            OutlinedButton(onClick = { read.launch(ZIP_TYPES) }, modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.restore_backup))
            }
        }

        AutoBackupSection(model)

        Section(R.string.advanced)
        Explanation(R.string.log_text)
        OutlinedButton(onClick = {
            model.launch {
                val file = File(context.cacheDir, "registro/registro.txt").apply { parentFile?.mkdirs() }
                file.writeText(model.log())
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_STREAM, uri)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                context.startActivity(Intent.createChooser(send, null))
            }
        }) { Text(stringResource(R.string.send_log)) }
        Text(BuildConfig.VERSION_NAME, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun AutoBackupSection(model: AppModel) {
    val context = LocalContext.current
    val state by model.autoBackup.collectAsStateWithLifecycle()
    val choose = rememberLauncherForActivityResult(OpenDocumentTree()) { it?.let(model::setBackupFolder) }

    Section(R.string.auto_backup)
    Text(
        stringResource(R.string.auto_backup_text, BackupFolder.KEEP),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    val backup = state
    if (backup == null) {
        OutlinedButton(onClick = { choose.launch(null) }) { Text(stringResource(R.string.choose_folder)) }
        return
    }
    Text(stringResource(R.string.auto_backup_folder, backup.folder))
    if (backup.failed) Text(stringResource(R.string.auto_backup_failed), color = MaterialTheme.colorScheme.error)
    backup.savedAt?.let {
        Text(stringResource(R.string.auto_backup_last, context.whenParked(it, System.currentTimeMillis())))
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { choose.launch(null) }) { Text(stringResource(R.string.change_folder)) }
        TextButton(onClick = { model.setBackupFolder(null) }) { Text(stringResource(R.string.turn_off)) }
    }
}

@Composable
private fun Section(title: Int) =
    Text(stringResource(title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp))

@Composable
private fun Explanation(text: Int) = Text(
    stringResource(text),
    style = MaterialTheme.typography.bodyMedium,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
)
