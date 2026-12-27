package app.transportes.lisboa.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.transportes.lisboa.R
import app.transportes.lisboa.data.Catalog
import app.transportes.lisboa.data.LatLon
import app.transportes.lisboa.data.Operator
import app.transportes.lisboa.data.Stop
import app.transportes.lisboa.data.StopEntry
import app.transportes.lisboa.data.distanceTo
import app.transportes.lisboa.data.findStops

/** Procurar uma paragem pelo nome ou número, ou escolher uma das mais próximas. */
@Composable
fun StopsScreen(
    catalog: Load<Catalog>,
    me: LatLon?,
    mapCenter: LatLon,
    onOpen: (Stop) -> Unit,
    onLocate: () -> Unit,
    onRetry: () -> Unit,
    onBack: () -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var operator by rememberSaveable { mutableStateOf<Operator?>(null) }
    val focus = LocalFocusManager.current
    val near = me ?: mapCenter
    FullScreen(onBack) {
        SearchField(query, { query = it }, R.string.stops, R.string.stops_hint, onBack)
        OperatorChips(operator) { operator = it }
        HorizontalDivider()
        when (catalog) {
            Load.Loading -> LoadingBox()
            is Load.Failed -> FailedBox(catalog.message, onRetry)
            is Load.Ready -> {
                val found = remember(catalog, query, operator, near) { catalog.value.stops.findStops(query, operator, near) }
                LazyColumn {
                    if (query.isBlank()) {
                        item {
                            Row(Modifier.padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    stringResource(if (me == null) R.string.stops_near_map else R.string.stops_near_me),
                                    Modifier.weight(1f).padding(vertical = 12.dp),
                                    style = MaterialTheme.typography.labelLarge,
                                )
                                if (me == null) {
                                    TextButton(onClick = onLocate) {
                                        Icon(Icons.Filled.MyLocation, null, Modifier.padding(end = 8.dp))
                                        Text(stringResource(R.string.near_me))
                                    }
                                }
                            }
                        }
                    }
                    if (found.isEmpty()) item { Hint(stringResource(R.string.no_stops)) }
                    items(found, key = { it.stop.id }) { entry ->
                        StopRow(entry, near) { focus.clearFocus(); onOpen(entry.stop) }
                    }
                }
            }
        }
    }
}

@Composable
private fun StopRow(entry: StopEntry, near: LatLon, onClick: () -> Unit) {
    val stop = entry.stop
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(stop.mainMode.icon, stringResource(stop.mainMode.label), tint = stop.mainMode.color)
        Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
            Text(stop.name, fontWeight = FontWeight.Medium)
            Muted((entry.operators.map { it.label } + listOfNotNull(stop.code)).joinToString(" · "))
            Text(
                entry.lines.joinToString("  "),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Muted(formatDistance(near.distanceTo(stop.position)))
    }
}

private fun formatDistance(metres: Double): String =
    if (metres < 950) "${(metres / 10).toInt() * 10} m" else "${(metres / 1000).toInt()},${(metres / 100).toInt() % 10} km"
