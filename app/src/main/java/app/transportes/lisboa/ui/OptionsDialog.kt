package app.transportes.lisboa.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.transportes.lisboa.R
import app.transportes.lisboa.data.Operator
import app.transportes.lisboa.data.SearchOptions

/** O resumo que fica no cartão da pesquisa, para se ver que há um filtro ligado. */
@Composable
fun optionsLabel(options: SearchOptions): String {
    val count = options.operators.size
    return listOfNotNull(
        when (count) {
            0 -> null
            1 -> options.operators.first().label
            else -> pluralStringResource(R.plurals.operator_count, count, count)
        },
        stringResource(R.string.less_walking_short).takeIf { options.lessWalking },
    ).joinToString(", ").replaceFirstChar { it.uppercase() }.ifEmpty { stringResource(R.string.options) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OptionsDialog(initial: SearchOptions, onConfirm: (SearchOptions) -> Unit, onDismiss: () -> Unit) {
    var options by remember { mutableStateOf(initial) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.options_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.operators), style = MaterialTheme.typography.titleSmall)
                Muted(stringResource(R.string.operators_help))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        options.operators.isEmpty(),
                        { options = options.copy(operators = emptySet()) },
                        { Text(stringResource(R.string.all_operators)) },
                    )
                    Operator.entries.forEach { operator ->
                        val chosen = operator in options.operators
                        FilterChip(
                            chosen,
                            {
                                val operators = if (chosen) options.operators - operator else options.operators + operator
                                // Escolher todos é o mesmo que não filtrar.
                                options = options.copy(operators = operators.takeIf { it.size < Operator.entries.size }.orEmpty())
                            },
                            { Text(operator.label) },
                        )
                    }
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .toggleable(options.lessWalking, role = Role.Switch) { options = options.copy(lessWalking = it) }
                        .padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(stringResource(R.string.less_walking), style = MaterialTheme.typography.titleSmall)
                        Muted(stringResource(R.string.less_walking_help))
                    }
                    Switch(options.lessWalking, onCheckedChange = null)
                }
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(options) }) { Text(stringResource(R.string.ok)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
