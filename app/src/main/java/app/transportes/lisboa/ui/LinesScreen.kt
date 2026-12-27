package app.transportes.lisboa.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.transportes.lisboa.R
import app.transportes.lisboa.data.Catalog
import app.transportes.lisboa.data.LineInfo
import app.transportes.lisboa.data.Operator
import app.transportes.lisboa.data.PathStop
import app.transportes.lisboa.data.Timetable
import app.transportes.lisboa.data.TimetableEntry
import app.transportes.lisboa.data.operatorName
import app.transportes.lisboa.data.search
import app.transportes.lisboa.data.serviceDay
import java.time.Instant

@Composable
internal fun FullScreen(onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    BackHandler(onBack = onBack)
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.statusBarsPadding().navigationBarsPadding().imePadding(), content = content)
    }
}

@Composable
private fun BackButton(onBack: () -> Unit) {
    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }
}

/** Procurar uma linha pelo nome, em vez de por uma paragem. */
@Composable
fun LinesScreen(catalog: Load<Catalog>, onOpen: (LineInfo) -> Unit, onRetry: () -> Unit, onBack: () -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var operator by rememberSaveable { mutableStateOf<Operator?>(null) }
    val focus = LocalFocusManager.current
    FullScreen(onBack) {
        SearchField(query, { query = it }, R.string.lines, R.string.lines_hint, onBack)
        OperatorChips(operator) { operator = it }
        HorizontalDivider()
        when (catalog) {
            Load.Loading -> LoadingBox()
            is Load.Failed -> FailedBox(catalog.message, onRetry)
            is Load.Ready -> {
                val found = remember(catalog, query, operator) { catalog.value.lines.search(query, operator) }
                if (found.isEmpty()) Hint(stringResource(R.string.no_lines))
                LazyColumn { items(found) { LineRow(it) { focus.clearFocus(); onOpen(it) } } }
            }
        }
    }
}

@Composable
internal fun SearchField(query: String, onQuery: (String) -> Unit, label: Int, hint: Int, onBack: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        BackButton(onBack)
        TextField(
            value = query,
            onValueChange = onQuery,
            modifier = Modifier.weight(1f),
            label = { Text(stringResource(label)) },
            placeholder = { Text(stringResource(hint)) },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { onQuery("") }) { Icon(Icons.Filled.Close, stringResource(R.string.clear)) }
                }
            },
            singleLine = true,
            colors = TextFieldDefaults.colors(
                focusedContainerColor = Color.Transparent,
                unfocusedContainerColor = Color.Transparent,
            ),
        )
    }
}

/** Um operador de cada vez; tocar no escolhido volta a mostrar todos. */
@Composable
internal fun OperatorChips(chosen: Operator?, onChoose: (Operator?) -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Operator.entries.forEach { operator ->
            FilterChip(
                selected = operator == chosen,
                onClick = { onChoose(if (operator == chosen) null else operator) },
                label = { Text(operator.label) },
            )
        }
    }
}

@Composable
fun LineRow(line: LineInfo, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.widthIn(min = 72.dp, max = 130.dp)) { LineBadge(line.id.name, line.id.mode, line.id.color) }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(
                line.id.long.ifEmpty { line.paths.joinToString(" – ") { it.destination } },
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Muted(operatorName(line.id.feed))
        }
    }
}

/** Os sentidos e as paragens de uma linha; tocar numa paragem mostra as partidas de lá. */
@Composable
fun LineScreen(
    view: LineView,
    save: SaveButton,
    onPath: (Int) -> Unit,
    onStop: (PathStop) -> Unit,
    onBack: () -> Unit,
) {
    val line = view.line
    val path = line.paths[view.path]
    FullScreen(onBack) {
        Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            BackButton(onBack)
            LineBadge(line.id.name, line.id.mode, line.id.color)
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                if (line.id.long.isNotEmpty()) {
                    Text(line.id.long, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Muted(operatorName(line.id.feed))
            }
            IconButton(onClick = save.onClick) {
                Icon(
                    if (save.saved) Icons.Filled.Bookmark else Icons.Filled.BookmarkBorder,
                    stringResource(if (save.saved) R.string.edit_saved else R.string.save),
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
        }
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            line.paths.forEachIndexed { i, option ->
                FilterChip(
                    selected = i == view.path,
                    onClick = { onPath(i) },
                    label = { Text(stringResource(R.string.towards, option.destination)) },
                )
            }
        }
        HorizontalDivider()
        if (view.error != null) {
            Text(
                stringResource(view.error),
                Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                color = MaterialTheme.colorScheme.error,
            )
        } else {
            Muted(stringResource(R.string.pick_stop), Modifier.padding(horizontal = 20.dp, vertical = 12.dp))
        }
        LazyColumn {
            itemsIndexed(path.stops) { i, stop ->
                val last = i == path.stops.lastIndex
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable(enabled = !last && view.loading == null) { onStop(stop) }
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stop.name, Modifier.weight(1f), fontWeight = FontWeight.Medium.takeIf { i == 0 || last })
                    when {
                        view.loading == stop.id -> CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        !last -> Icon(
                            Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            null,
                            Modifier.size(20.dp),
                            MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

/** O horário completo de uma carreira numa paragem, por dia e por hora, como nos papéis das paragens. */
@Composable
fun TimetableScreen(view: TimetableView, onRetry: () -> Unit, onBack: () -> Unit) {
    val ref = view.ref
    FullScreen(onBack) {
        Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            BackButton(onBack)
            Column(Modifier.weight(1f).padding(end = 16.dp)) {
                Text(
                    stringResource(R.string.line_towards, ref.line, ref.headsign),
                    style = MaterialTheme.typography.titleMedium,
                )
                Muted(stringResource(R.string.departures_from, ref.stop.name))
            }
        }
        when (val timetable = view.timetable) {
            Load.Loading -> LoadingBox()
            is Load.Failed -> FailedBox(timetable.message, onRetry)
            is Load.Ready -> TimetableDays(timetable.value, ref.headsign)
        }
    }
}

@Composable
private fun TimetableDays(timetable: Timetable, headsign: String) {
    val today = serviceDay(Instant.now())
    // Um horário guardado há dias já não começa hoje.
    val days = timetable.days.filter { it >= today }
    var chosen by rememberSaveable { mutableStateOf(today.toString()) }
    val day = days.find { it.toString() == chosen } ?: days.firstOrNull()
    if (day == null) {
        Hint(stringResource(R.string.timetable_expired))
        return
    }
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        days.forEach { option ->
            FilterChip(
                selected = option == day,
                onClick = { chosen = option.toString() },
                label = { Text(dayLabel(option)) },
            )
        }
    }
    HorizontalDivider()
    val entries = remember(timetable, day) { timetable.on(day) }
    // As viagens que acabam noutro sítio levam uma letra, explicada em baixo.
    val others = remember(entries) { entries.map { it.headsign }.filter { it != headsign }.distinct() }
    LazyColumn {
        if (entries.isEmpty()) item { Hint(stringResource(R.string.no_departures_day)) }
        items(entries.groupBy { it.hour() }.toList()) { (hour, departures) -> HourRow(hour, departures, others) }
        itemsIndexed(others) { i, other ->
            Muted("${letter(i)}: " + stringResource(R.string.until, other), Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
        }
        item {
            val fetched = Instant.ofEpochSecond(timetable.fetched)
            Muted(
                stringResource(R.string.timetable_note, "${fetched.atZone(LISBON_ZONE).toLocalDate().short()}, ${fetched.clock()}"),
                Modifier.padding(20.dp),
            )
        }
    }
}

private fun TimetableEntry.hour() = Instant.ofEpochSecond(time).clock().substringBefore(':')

private fun letter(i: Int) = ('a' + i % 26).toString().repeat(i / 26 + 1)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HourRow(hour: String, departures: List<TimetableEntry>, others: List<String>) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
        Text(hour, Modifier.width(48.dp), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            departures.forEach { departure ->
                val other = others.indexOf(departure.headsign)
                Text(Instant.ofEpochSecond(departure.time).clock().substringAfter(':') + if (other < 0) "" else letter(other))
            }
        }
    }
    HorizontalDivider()
}
