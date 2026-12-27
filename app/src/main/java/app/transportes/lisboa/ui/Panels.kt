package app.transportes.lisboa.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.DirectionsWalk
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Place
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.transportes.lisboa.R
import app.transportes.lisboa.data.Departure
import app.transportes.lisboa.data.Itinerary
import app.transportes.lisboa.data.Leg
import app.transportes.lisboa.data.Place
import app.transportes.lisboa.data.PlanPage
import app.transportes.lisboa.data.Ride
import app.transportes.lisboa.data.SearchOptions
import app.transportes.lisboa.data.TransitMode
import app.transportes.lisboa.data.uses
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.delay

/** Botão de guardar no cabeçalho de um painel; cheio quando já está guardado. */
data class SaveButton(val saved: Boolean, val onClick: () -> Unit)

private val RealTimeColor = Color(0xFF2E7D32)

@Composable
private fun PanelHeader(
    title: String,
    subtitle: String? = null,
    icon: ImageVector? = null,
    tint: Color = MaterialTheme.colorScheme.primary,
    save: SaveButton? = null,
    onBack: (() -> Unit)? = null,
    onClose: (() -> Unit)? = null,
) {
    Row(
        Modifier.fillMaxWidth().padding(start = if (onBack == null) 20.dp else 4.dp, end = 4.dp, top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back))
            }
        }
        if (icon != null) Icon(icon, null, Modifier.padding(end = 12.dp), tint)
        Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (save != null) {
            IconButton(onClick = save.onClick) {
                Icon(
                    if (save.saved) Icons.Filled.Bookmark else Icons.Filled.BookmarkBorder,
                    stringResource(if (save.saved) R.string.edit_saved else R.string.save),
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
        }
        if (onClose != null) {
            IconButton(onClick = onClose) { Icon(Icons.Filled.Close, stringResource(R.string.close)) }
        }
    }
}

@Composable
private fun FromToButtons(onFrom: () -> Unit, onTo: () -> Unit) {
    Row(
        Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Button(onClick = onTo) { Text(stringResource(R.string.go_here)) }
        OutlinedButton(onClick = onFrom) { Text(stringResource(R.string.from_here)) }
    }
}

@Composable
fun PointPanel(place: Place, onFrom: () -> Unit, onTo: () -> Unit, onClose: () -> Unit) {
    Column(Modifier.padding(bottom = 12.dp)) {
        PanelHeader(place.name, icon = Icons.Filled.Place, onClose = onClose)
        FromToButtons(onFrom, onTo)
    }
}

@Composable
fun StopPanel(
    panel: Panel.StopInfo,
    save: SaveButton,
    onDeparture: (Departure) -> Unit,
    onRetry: () -> Unit,
    onFrom: () -> Unit,
    onTo: () -> Unit,
    onClose: () -> Unit,
) {
    val stop = panel.stop
    val now by rememberNow()
    Column {
        PanelHeader(
            stop.name,
            subtitle = stop.code?.let { stringResource(R.string.stop_code, it) } ?: stringResource(stop.mainMode.label),
            icon = stop.mainMode.icon,
            tint = stop.mainMode.color,
            save = save,
            onClose = onClose,
        )
        FromToButtons(onFrom, onTo)
        Text(
            stringResource(R.string.next_departures),
            Modifier.padding(start = 20.dp, top = 8.dp, bottom = 4.dp),
            style = MaterialTheme.typography.labelLarge,
        )
        when (val departures = panel.departures) {
            Load.Loading -> LoadingBox()
            is Load.Failed -> FailedBox(departures.message, onRetry)
            is Load.Ready -> {
                val upcoming = departures.value.filter { it.time > now.minusSeconds(30) }
                if (upcoming.isEmpty()) Hint(stringResource(R.string.no_departures))
                LazyColumn { items(upcoming) { DepartureRow(it, now) { onDeparture(it) } } }
            }
        }
    }
}

@Composable
private fun rememberNow() = produceState(Instant.now()) {
    while (true) {
        delay(15_000)
        value = Instant.now()
    }
}

/** Uma carreira numa paragem: as próximas partidas e, por baixo, o percurso. */
@Composable
fun LinePanel(
    panel: Panel.Line,
    save: SaveButton,
    onTimetable: () -> Unit,
    onRetry: () -> Unit,
    onBack: (() -> Unit)?,
    onClose: (() -> Unit)?,
) {
    val ref = panel.ref
    val now by rememberNow()
    Column {
        PanelHeader(
            stringResource(R.string.line_towards, ref.line, ref.headsign),
            subtitle = stringResource(R.string.departures_from, ref.stop.name),
            icon = ref.mode.icon,
            tint = ref.mode.color,
            save = save,
            onBack = onBack,
            onClose = onClose,
        )
        LazyColumn {
            item {
                OutlinedButton(onClick = onTimetable, Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) {
                    Text(stringResource(R.string.full_timetable))
                }
            }
            panel.offline?.let {
                item {
                    Muted(
                        stringResource(R.string.offline_timetable, it.atZone(LISBON_ZONE).toLocalDate().short()),
                        Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                    )
                }
            }
            when (val departures = panel.departures) {
                Load.Loading -> item { LoadingBox() }
                is Load.Failed -> item { FailedBox(departures.message, onRetry) }
                is Load.Ready -> {
                    val upcoming = departures.value.filter { it.time > now.minusSeconds(30) }.take(6)
                    if (upcoming.isEmpty()) item { Hint(stringResource(R.string.no_line_departures)) }
                    items(upcoming) { DepartureRow(it, now) }
                }
            }
            val leg = panel.trip?.legs?.firstOrNull() ?: return@LazyColumn
            item {
                Text(
                    stringResource(R.string.line_stops),
                    Modifier.padding(start = 20.dp, top = 12.dp, bottom = 4.dp),
                    style = MaterialTheme.typography.labelLarge,
                )
            }
            items(listOf(leg.from) + leg.intermediateStops + leg.to) { stop ->
                val here = stop.id == ref.stop.id
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)) {
                    Text(stop.departure?.clock().orEmpty(), Modifier.width(56.dp), fontWeight = FontWeight.Bold.takeIf { here })
                    Text(stop.name, fontWeight = FontWeight.Bold.takeIf { here })
                }
            }
        }
    }
}

@Composable
private fun DepartureRow(departure: Departure, now: Instant, onClick: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().then(if (onClick == null) Modifier else Modifier.clickable(onClick = onClick)).padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(72.dp)) { LineBadge(departure.line, departure.mode, departure.color) }
        Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
            Text(departure.headsign, maxLines = 2, overflow = TextOverflow.Ellipsis)
            departure.track?.let {
                Text(
                    stringResource(R.string.platform, it),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Column(horizontalAlignment = Alignment.End) {
            if (departure.cancelled) {
                Text(stringResource(R.string.cancelled), color = MaterialTheme.colorScheme.error)
                Text(
                    departure.scheduledTime.clock(),
                    style = MaterialTheme.typography.bodySmall,
                    textDecoration = TextDecoration.LineThrough,
                )
            } else {
                Text(untilText(departure.time, now), fontWeight = FontWeight.Medium)
                if (departure.realTime) {
                    Text(
                        stringResource(R.string.realtime),
                        style = MaterialTheme.typography.bodySmall,
                        color = RealTimeColor,
                    )
                }
            }
        }
        if (onClick != null) {
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                null,
                Modifier.padding(start = 4.dp).size(20.dp),
                MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun untilText(time: Instant, now: Instant): String {
    val minutes = (time.epochSecond - now.epochSecond).coerceAtLeast(0) / 60
    return when {
        minutes == 0L -> stringResource(R.string.now)
        minutes < 60 -> stringResource(R.string.in_minutes, minutes.toInt())
        else -> {
            val day = time.atZone(LISBON_ZONE).toLocalDate()
            if (day == LocalDate.now(LISBON_ZONE)) time.clock() else "${dayLabel(day)}, ${time.clock()}"
        }
    }
}

@Composable
fun ResultsPanel(
    page: Load<PlanPage>,
    savedRides: List<Ride>,
    options: SearchOptions,
    save: SaveButton?,
    onOpen: (Itinerary) -> Unit,
    onMore: (later: Boolean) -> Unit,
    onRetry: () -> Unit,
    onAllOperators: () -> Unit,
    onClose: () -> Unit,
) {
    val filtered = options.operators.isNotEmpty()
    Column {
        PanelHeader(stringResource(R.string.routes), save = save, onClose = onClose)
        when (page) {
            Load.Loading -> LoadingBox()
            is Load.Failed -> FailedBox(page.message, onRetry)
            is Load.Ready -> {
                val plan = page.value
                LazyColumn {
                    if (plan.itineraries.isEmpty() && filtered) {
                        item {
                            Hint(stringResource(R.string.no_routes_operators))
                            TextButton(onClick = onAllOperators, Modifier.padding(horizontal = 8.dp)) {
                                Text(stringResource(R.string.search_all_operators))
                            }
                        }
                    } else if (plan.itineraries.isEmpty() && plan.direct.isEmpty()) {
                        item { Hint(stringResource(R.string.no_routes)) }
                    }
                    if (savedRides.isNotEmpty() && plan.itineraries.isNotEmpty() && plan.itineraries.none { it.uses(savedRides) }) {
                        item { Hint(stringResource(if (filtered) R.string.saved_trip_missing_operators else R.string.saved_trip_missing)) }
                    }
                    if (!options.lessWalking) items(plan.direct) { ItineraryRow(it, false, onOpen) }
                    items(plan.itineraries) { ItineraryRow(it, savedRides.isNotEmpty() && it.uses(savedRides), onOpen) }
                    // Quem quer andar menos não quer ver primeiro o caminho todo a pé.
                    if (options.lessWalking) items(plan.direct) { ItineraryRow(it, false, onOpen) }
                    item {
                        Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                            TextButton(onClick = { onMore(false) }, enabled = plan.previousCursor != null) {
                                Text(stringResource(R.string.earlier))
                            }
                            TextButton(onClick = { onMore(true) }, enabled = plan.nextCursor != null) {
                                Text(stringResource(R.string.later))
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ItineraryRow(itinerary: Itinerary, isSaved: Boolean, onOpen: (Itinerary) -> Unit) {
    val rides = itinerary.legs.filter { it.mode != null }
    Column(Modifier.fillMaxWidth().clickable { onOpen(itinerary) }.padding(horizontal = 20.dp, vertical = 12.dp)) {
        if (isSaved) {
            Text(
                stringResource(R.string.saved_trip_here),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "${itinerary.start.clock()} – ${itinerary.end.clock()}",
                Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(formatMinutes(itinerary.durationMinutes), style = MaterialTheme.typography.titleMedium)
        }
        if (rides.isNotEmpty()) {
            FlowRow(
                Modifier.padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                rides.forEach { LineBadge(it.line, it.mode!!, it.color) }
            }
        }
        Text(
            itinerarySummary(itinerary, rides),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (rides.any { it.cancelled }) {
            Text(
                stringResource(R.string.cancelled),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
    HorizontalDivider()
}

@Composable
private fun itinerarySummary(itinerary: Itinerary, rides: List<Leg>): String {
    if (rides.isEmpty()) return stringResource(R.string.direct_walk)
    val transfers = rides.size - 1
    return listOf(
        if (transfers == 0) {
            stringResource(R.string.no_transfers)
        } else {
            pluralStringResource(R.plurals.transfers, transfers, transfers)
        },
        stringResource(R.string.walk_minutes, formatMinutes(itinerary.walkMinutes)),
        rides.mapNotNull { it.operator }.distinct().joinToString(", "),
    ).filter { it.isNotEmpty() }.joinToString(" · ")
}

@Composable
fun DetailPanel(itinerary: Itinerary, save: SaveButton?, onLine: (Leg) -> Unit, onBack: () -> Unit) {
    Column {
        PanelHeader(
            "${itinerary.start.clock()} – ${itinerary.end.clock()}",
            subtitle = "${dayLabel(itinerary.start.atZone(LISBON_ZONE).toLocalDate())} · " +
                formatMinutes(itinerary.durationMinutes),
            save = save,
            onBack = onBack,
        )
        LazyColumn(Modifier.padding(horizontal = 20.dp)) {
            items(itinerary.legs) { LegRow(it, onLine) }
            item {
                val last = itinerary.legs.last()
                Row(Modifier.padding(top = 4.dp, bottom = 20.dp)) {
                    Text(last.end.clock(), Modifier.width(56.dp), fontWeight = FontWeight.Medium)
                    Icon(Icons.Filled.Place, null, Modifier.size(20.dp), Color(0xFFC62828))
                    Text(last.to.name, Modifier.padding(start = 12.dp), fontWeight = FontWeight.Medium)
                }
            }
        }
    }
}

@Composable
private fun LegRow(leg: Leg, onLine: (Leg) -> Unit) {
    val mode = leg.mode
    var expanded by rememberSaveable(leg.line, leg.start.epochSecond) { mutableStateOf(false) }
    val barColor = if (mode == null) {
        MaterialTheme.colorScheme.outlineVariant
    } else {
        Color(android.graphics.Color.parseColor(lineHex(leg.color, mode)))
    }
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        Text(leg.start.clock(), Modifier.width(56.dp), fontWeight = FontWeight.Medium)
        Box(Modifier.width(20.dp).fillMaxHeight(), contentAlignment = Alignment.TopCenter) {
            Box(Modifier.width(5.dp).fillMaxHeight().background(barColor, RoundedCornerShape(3.dp)))
        }
        Column(Modifier.weight(1f).padding(start = 12.dp, bottom = 18.dp)) {
            if (mode == null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.AutoMirrored.Filled.DirectionsWalk, null, Modifier.size(18.dp))
                    Text(stringResource(R.string.walk_to, leg.to.name), Modifier.padding(start = 6.dp))
                }
                Muted(formatMinutes(leg.durationMinutes))
            } else {
                Text(leg.from.name, fontWeight = FontWeight.Medium)
                leg.from.track?.let { Muted(stringResource(R.string.platform, it)) }
                Row(
                    Modifier
                        .then(if (leg.lineRef() == null) Modifier else Modifier.clickable { onLine(leg) })
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LineBadge(leg.line, mode, leg.color)
                    leg.headsign?.let {
                        Text(
                            stringResource(R.string.towards, it),
                            Modifier.weight(1f, fill = false).padding(start = 8.dp),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    if (leg.lineRef() != null) {
                        Icon(
                            Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            null,
                            Modifier.size(20.dp),
                            MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                leg.operator?.let { Muted(it) }
                if (leg.cancelled) {
                    Text(stringResource(R.string.cancelled), color = MaterialTheme.colorScheme.error)
                } else if (leg.realTime) {
                    Text(
                        stringResource(R.string.realtime),
                        style = MaterialTheme.typography.bodySmall,
                        color = RealTimeColor,
                    )
                }
                val rideStops = leg.intermediateStops.size + 1
                val summary = pluralStringResource(R.plurals.ride_stops, rideStops, rideStops) +
                    " · " + formatMinutes(leg.durationMinutes)
                if (leg.intermediateStops.isEmpty()) {
                    Muted(summary)
                } else {
                    Text(
                        summary + if (expanded) "  ▴" else "  ▾",
                        Modifier.clickable { expanded = !expanded }.padding(vertical = 8.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    if (expanded) leg.intermediateStops.forEach { Muted(it.name) }
                }
                Text("${leg.end.clock()}  " + stringResource(R.string.get_off_at, leg.to.name))
            }
        }
    }
}

@Composable
fun Muted(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
fun LineBadge(line: String, mode: TransitMode, color: String?) {
    val hex = lineHex(color, mode)
    val content = textOn(hex)
    Row(
        Modifier
            .background(Color(android.graphics.Color.parseColor(hex)), RoundedCornerShape(6.dp))
            .padding(horizontal = 6.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(mode.icon, stringResource(mode.label), Modifier.size(16.dp), content)
        if (line.isNotEmpty()) {
            Text(
                line,
                Modifier.padding(start = 4.dp),
                color = content,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }
}
