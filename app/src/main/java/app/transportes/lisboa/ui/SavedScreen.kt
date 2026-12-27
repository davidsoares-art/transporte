package app.transportes.lisboa.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Route
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.transportes.lisboa.R
import app.transportes.lisboa.data.SavedItem
import app.transportes.lisboa.data.SavedTarget
import app.transportes.lisboa.data.SyncState
import app.transportes.lisboa.data.allTags
import app.transportes.lisboa.data.operatorName
import app.transportes.lisboa.data.plusTag
import app.transportes.lisboa.data.withTags

@Composable
fun SavedScreen(
    items: List<SavedItem>,
    sync: SyncState,
    onSync: () -> Unit,
    onOpen: (SavedItem) -> Unit,
    onEdit: (SavedItem) -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    var chosen by rememberSaveable { mutableStateOf(emptyList<String>()) }
    val tags = items.allTags()
    // Uma tag deixa de existir quando se apaga a última coisa que a tinha.
    val active = chosen.filter { it in tags }.toSet()

    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.statusBarsPadding().navigationBarsPadding()) {
            Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back))
                }
                Text(stringResource(R.string.saved), style = MaterialTheme.typography.titleLarge)
            }
            SyncRow(sync, onSync)
            if (tags.isNotEmpty()) {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    tags.forEach { tag ->
                        val selected = tag in active
                        FilterChip(
                            selected = selected,
                            // Escolher outra só faz sentido se ainda sobrar alguma coisa na lista.
                            enabled = selected || items.withTags(active + tag).isNotEmpty(),
                            onClick = { chosen = (if (selected) active - tag else active + tag).toList() },
                            label = { Text(tag) },
                        )
                    }
                }
            }
            HorizontalDivider()
            if (items.isEmpty()) Hint(stringResource(R.string.saved_empty))
            LazyColumn {
                items(items.withTags(active), key = { it.id }) { item ->
                    SavedRow(item, { onOpen(item) }, { onEdit(item) })
                    HorizontalDivider()
                }
            }
        }
    }
}

@Composable
private fun SyncRow(sync: SyncState, onClick: () -> Unit) {
    val failed = sync.error != null
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            when {
                failed -> Icons.Filled.CloudOff
                sync.file != null -> Icons.Filled.CloudDone
                else -> Icons.Filled.CloudQueue
            },
            null,
            tint = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
        )
        Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
            Text(stringResource(R.string.sync_drive))
            Muted(
                stringResource(
                    when {
                        failed -> R.string.sync_row_error
                        sync.file != null -> R.string.sync_row_on
                        else -> R.string.sync_row_off
                    },
                ),
            )
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SavedRow(item: SavedItem, onOpen: () -> Unit, onEdit: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(start = 20.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val target = item.target
        when (target) {
            is SavedTarget.Trip -> Icon(Icons.Filled.Route, null, tint = MaterialTheme.colorScheme.primary)
            is SavedTarget.Line -> Icon(target.ref.mode.icon, null, tint = target.ref.mode.color)
            is SavedTarget.Route -> Icon(target.line.mode.icon, null, tint = target.line.mode.color)
            is SavedTarget.StopPoint -> Icon(target.stop.mainMode.icon, null, tint = target.stop.mainMode.color)
        }
        Column(Modifier.weight(1f).padding(start = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(item.name, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            target.description(item.name)?.let { Muted(it) }
            if (target is SavedTarget.Trip && target.rides.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) { target.rides.forEach { LineBadge(it.line, it.mode, it.color) } }
            }
            if (target is SavedTarget.Route) LineBadge(target.line.name, target.line.mode, target.line.color)
            if (item.tags.isNotEmpty()) {
                Text(
                    item.tags.joinToString("  ") { "#$it" },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
        IconButton(onClick = onEdit) { Icon(Icons.Filled.Edit, stringResource(R.string.edit)) }
    }
}

/** O que o nome escolhido não diz; nulo quando não falta nada. */
@Composable
private fun SavedTarget.description(name: String): String? = when (this) {
    is SavedTarget.Trip -> defaultName().takeIf { it != name }
    is SavedTarget.Line -> {
        val stop = stringResource(R.string.departures_from, ref.stop.name)
        if (name == defaultName()) stop else "${defaultName()} · $stop"
    }
    is SavedTarget.Route -> operatorName(line.feed)
    is SavedTarget.StopPoint ->
        stop.code?.let { stringResource(R.string.stop_code, it) } ?: stringResource(stop.mainMode.label)
}

@Composable
private fun SavedTarget.defaultName(): String = when (this) {
    is SavedTarget.Trip -> stringResource(R.string.trip_between, from.name, to.name)
    is SavedTarget.Line -> stringResource(R.string.line_towards, ref.line, ref.headsign)
    is SavedTarget.Route -> if (line.long.isEmpty()) stringResource(R.string.line_name, line.name) else "${line.name}: ${line.long}"
    is SavedTarget.StopPoint -> stop.name
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SaveDialog(
    draft: SaveDraft,
    knownTags: List<String>,
    onSave: (name: String, tags: List<String>) -> Unit,
    onDelete: (SavedItem) -> Unit,
    onDismiss: () -> Unit,
) {
    val suggested = draft.target.defaultName()
    var name by rememberSaveable(draft.target.key) { mutableStateOf(draft.existing?.name ?: suggested) }
    var tags by rememberSaveable(draft.target.key) { mutableStateOf(draft.existing?.tags.orEmpty()) }
    var newTags by rememberSaveable(draft.target.key) { mutableStateOf(emptyList<String>()) }
    var text by rememberSaveable(draft.target.key) { mutableStateOf("") }

    // Se já existir com outras maiúsculas, usa-se a que existe.
    fun String.known() = trim().removePrefix("#").let { t -> (knownTags + newTags).find { it.equals(t, true) } ?: t }
    fun addTag() {
        val before = tags
        tags = tags.plusTag(text.known())
        newTags = (newTags + (tags - before.toSet())).distinct()
        text = ""
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                stringResource(
                    if (draft.existing != null) {
                        R.string.edit_saved
                    } else {
                        when (draft.target) {
                            is SavedTarget.Trip -> R.string.save_trip
                            is SavedTarget.Line -> R.string.save_line
                            is SavedTarget.Route -> R.string.save_route
                            is SavedTarget.StopPoint -> R.string.save_stop
                        }
                    },
                ),
            )
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.name)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                )
                val shown = (knownTags + newTags + tags).distinctBy { it.lowercase() }
                if (shown.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        shown.forEach { tag ->
                            val selected = tags.any { it.equals(tag, ignoreCase = true) }
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    tags = if (selected) tags.filterNot { it.equals(tag, true) } else tags.plusTag(tag)
                                },
                                label = { Text(tag) },
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text(stringResource(R.string.new_tag)) },
                    placeholder = { Text(stringResource(R.string.new_tag_example)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { addTag() }),
                    trailingIcon = {
                        IconButton(onClick = ::addTag, enabled = text.isNotBlank()) {
                            Icon(Icons.Filled.Add, stringResource(R.string.add_tag))
                        }
                    },
                )
            }
        },
        confirmButton = {
            // O que ficou escrito sem carregar em "+" também conta.
            TextButton(onClick = { onSave(name.trim().ifEmpty { suggested }, tags.plusTag(text.known())) }) {
                Text(stringResource(R.string.save))
            }
        },
        dismissButton = {
            draft.existing?.let { item ->
                TextButton(onClick = { onDelete(item) }) {
                    Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error)
                }
            }
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}
