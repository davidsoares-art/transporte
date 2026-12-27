package app.transportes.lisboa.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.transportes.lisboa.R
import app.transportes.lisboa.data.SavedSync
import app.transportes.lisboa.data.SyncError
import app.transportes.lisboa.data.SyncState

@Composable
fun SyncDialog(
    state: SyncState,
    onLink: (Uri) -> Unit,
    onSync: () -> Unit,
    onUnlink: () -> Unit,
    onDismiss: () -> Unit,
) {
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri?.let(onLink)
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(onLink) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.sync)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                state.error?.let { Text(stringResource(it.message), color = MaterialTheme.colorScheme.error) }
                if (state.file == null) {
                    Text(stringResource(R.string.sync_explain))
                    Button(onClick = { create.launch(SavedSync.FILE_NAME) }) { Text(stringResource(R.string.sync_create)) }
                    // Sem filtrar por tipo: algumas nuvens não reconhecem JSON e esconderiam o ficheiro.
                    OutlinedButton(onClick = { open.launch(arrayOf("*/*")) }) { Text(stringResource(R.string.sync_open)) }
                } else {
                    Text(stringResource(R.string.sync_linked, state.file.ifEmpty { SavedSync.FILE_NAME }))
                    val last = state.last
                    Text(
                        when {
                            state.running -> stringResource(R.string.sync_running)
                            last == null -> stringResource(R.string.sync_never)
                            else -> stringResource(
                                R.string.sync_last,
                                "${dayLabel(last.atZone(LISBON_ZONE).toLocalDate())}, ${last.clock()}",
                            )
                        },
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Button(onClick = onSync, enabled = !state.running) { Text(stringResource(R.string.sync_now)) }
                    TextButton(onClick = onUnlink) { Text(stringResource(R.string.sync_unlink)) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) } },
    )
}

private val SyncError.message: Int
    get() = when (this) {
        SyncError.UNREADABLE -> R.string.sync_unreadable
        SyncError.NO_ACCESS -> R.string.sync_no_access
        SyncError.FAILED -> R.string.sync_failed
    }
