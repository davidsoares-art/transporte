package app.transportes.lisboa.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.DirectionsBus
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.transportes.lisboa.R
import app.transportes.lisboa.data.LocationProvider
import app.transportes.lisboa.data.Place
import app.transportes.lisboa.data.Ride
import app.transportes.lisboa.data.SavedItem
import app.transportes.lisboa.data.SavedTarget
import app.transportes.lisboa.data.TransitMode
import app.transportes.lisboa.data.allTags
import app.transportes.lisboa.data.rides
import app.transportes.lisboa.map.Covered
import app.transportes.lisboa.map.Pin
import app.transportes.lisboa.map.TransitMap
import kotlin.math.roundToInt

private const val SOURCES_URL = "https://transitous.org/sources/"

@Composable
fun MainScreen(viewModel: MainViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val stations by viewModel.stations.collectAsStateWithLifecycle()
    val stops by viewModel.stops.collectAsStateWithLifecycle()

    val saved by viewModel.saved.collectAsStateWithLifecycle()
    val catalog by viewModel.catalogState.collectAsStateWithLifecycle()
    val sync by viewModel.syncState.collectAsStateWithLifecycle()

    var pendingField by rememberSaveable { mutableStateOf<Field?>(null) }
    var pendingSaved by rememberSaveable { mutableStateOf<String?>(null) }
    val permission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { granted ->
        val waiting = saved.find { it.id == pendingSaved }
        pendingSaved = null
        when {
            granted.values.none { it } -> viewModel.onLocationDenied()
            waiting != null -> viewModel.openSaved(waiting)
            else -> viewModel.useMyLocation(pendingField)
        }
    }
    val locate: (Field?) -> Unit = { field ->
        if (viewModel.hasLocationPermission()) {
            viewModel.useMyLocation(field)
        } else {
            pendingField = field
            permission.launch(LocationProvider.PERMISSIONS)
        }
    }

    val openSaved: (SavedItem) -> Unit = { item ->
        val trip = item.target as? SavedTarget.Trip
        if (trip != null && (trip.from.isMe || trip.to.isMe) && !viewModel.hasLocationPermission()) {
            pendingSaved = item.id
            permission.launch(LocationProvider.PERMISSIONS)
        } else {
            viewModel.openSaved(item)
        }
    }

    val snackbar = remember { SnackbarHostState() }
    val message = state.message?.let { stringResource(it) }
    LaunchedEffect(message) {
        if (message != null) {
            snackbar.showSnackbar(message)
            viewModel.messageShown()
        }
    }

    BackHandler(enabled = state.panel != Panel.None) { viewModel.closePanel() }

    var showTime by rememberSaveable { mutableStateOf(false) }
    var showSync by rememberSaveable { mutableStateOf(false) }
    var showOptions by rememberSaveable { mutableStateOf(false) }
    var showAbout by rememberSaveable { mutableStateOf(false) }
    var mapFailed by remember { mutableStateOf(false) }
    var mapReload by remember { mutableIntStateOf(0) }
    var topHeight by remember { mutableIntStateOf(0) }
    var panelHeight by remember { mutableIntStateOf(0) }
    var barHeight by remember { mutableIntStateOf(0) }
    val pointName = stringResource(R.string.point_on_map)

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val maxPanel = maxHeight * 0.55f

        TransitMap(
            initialCamera = viewModel.camera,
            stations = stations,
            stops = stops,
            pins = remember(state.from, state.to, state.me, state.panel) { state.pins() },
            itinerary = state.shownItinerary(),
            focus = state.focus,
            covered = Covered(topHeight, if (state.panel == Panel.None) barHeight else panelHeight),
            reloadKey = mapReload,
            onCameraIdle = viewModel::onCameraIdle,
            onStopTap = viewModel::onStopTapped,
            onLongPress = { viewModel.onMapLongPress(Place(pointName, it)) },
            onLoadFailed = { mapFailed = true },
            onLoaded = { mapFailed = false },
            modifier = Modifier.fillMaxSize(),
        )

        Column(
            Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(12.dp)
                .widthIn(max = 600.dp)
                .onGloballyPositioned { topHeight = it.boundsInRoot().bottom.roundToInt() },
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TripCard(
                state = state,
                onEdit = viewModel::edit,
                onSwap = viewModel::swap,
                onTime = { showTime = true },
                onOptions = { showOptions = true },
            )
            if (state.panel == Panel.None && state.busStopsHidden && !mapFailed) {
                Surface(onClick = viewModel::zoomToStops, shape = RoundedCornerShape(20.dp), shadowElevation = 4.dp) {
                    Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.DirectionsBus, null, Modifier.size(18.dp), TransitMode.BUS.color)
                        Text(
                            stringResource(R.string.show_bus_stops),
                            Modifier.padding(start = 8.dp),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
            }
            if (mapFailed) {
                Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.errorContainer) {
                    Row(Modifier.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.error_map), Modifier.weight(1f))
                        TextButton(onClick = { mapFailed = false; mapReload++ }) {
                            Text(stringResource(R.string.retry))
                        }
                    }
                }
            }
        }

        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            SnackbarHost(snackbar)
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 12.dp, bottom = 36.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom,
            ) {
                Surface(
                    onClick = { showAbout = true },
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f),
                ) {
                    Row(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Info, null, Modifier.size(16.dp))
                        Text(
                            stringResource(R.string.sources_link),
                            Modifier.padding(start = 6.dp),
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
                FloatingActionButton(onClick = { locate(null) }) {
                    if (state.locating) {
                        CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Filled.MyLocation, stringResource(R.string.my_location))
                    }
                }
            }
            if (state.panel == Panel.None) {
                NavigationBar(Modifier.onSizeChanged { barHeight = it.height }) {
                    BarItem(Icons.Filled.Timeline, R.string.lines_short, viewModel::showLines)
                    BarItem(Icons.Filled.DirectionsBus, R.string.stops, { viewModel.showStops(true) })
                    BarItem(Icons.Filled.Bookmarks, R.string.saved, { viewModel.showSaved(true) })
                }
            }
            AnimatedVisibility(
                visible = state.panel != Panel.None,
                enter = slideInVertically { it },
                exit = slideOutVertically { it },
            ) {
                Surface(
                    Modifier
                        .widthIn(max = 600.dp)
                        .fillMaxWidth()
                        .heightIn(max = maxPanel)
                        .onSizeChanged { panelHeight = it.height },
                    shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
                    shadowElevation = 8.dp,
                ) {
                    PanelContent(state, saved, viewModel)
                }
            }
        }

        state.editing?.let { field ->
            SearchScreen(
                field = field,
                state = state,
                onQuery = viewModel::onQueryChange,
                onRetry = { viewModel.search() },
                onChoose = { viewModel.choose(field, it) },
                onMyLocation = { locate(field) },
                onBack = viewModel::stopEditing,
            )
        }

        if (state.showStops) {
            StopsScreen(
                catalog = catalog,
                me = state.me,
                mapCenter = viewModel.camera.center,
                onOpen = viewModel::openStop,
                onLocate = { locate(null) },
                onRetry = viewModel::loadLines,
                onBack = { viewModel.showStops(false) },
            )
        }
        if (state.showLines) {
            LinesScreen(
                catalog = catalog,
                onOpen = viewModel::openLineInfo,
                onRetry = viewModel::loadLines,
                onBack = viewModel::hideLines,
            )
        }
        state.line?.let { view ->
            val target = SavedTarget.Route(view.line.id)
            LineScreen(
                view = view,
                save = SaveButton(saved.any { it.target.key == target.key }) { viewModel.startSaving(target) },
                onPath = viewModel::choosePath,
                onStop = viewModel::chooseLineStop,
                onBack = viewModel::closeLineInfo,
            )
        }
        state.timetable?.let { view ->
            TimetableScreen(view, onRetry = { viewModel.openTimetable(view.ref) }, onBack = viewModel::closeTimetable)
        }
        if (state.showSaved) {
            SavedScreen(
                items = saved,
                sync = sync,
                onSync = { showSync = true },
                onOpen = openSaved,
                onEdit = { viewModel.startSaving(it.target) },
                onBack = { viewModel.showSaved(false) },
            )
        }
    }

    state.draft?.let { draft ->
        SaveDialog(
            draft = draft,
            knownTags = saved.allTags(),
            onSave = viewModel::save,
            onDelete = viewModel::delete,
            onDismiss = viewModel::stopSaving,
        )
    }
    if (showSync) {
        SyncDialog(
            state = sync,
            onLink = viewModel::linkSync,
            onSync = viewModel::syncNow,
            onUnlink = viewModel::unlinkSync,
            onDismiss = { showSync = false },
        )
    }
    if (showTime) {
        TimeDialog(
            initial = state.time,
            onConfirm = { showTime = false; viewModel.setTime(it) },
            onDismiss = { showTime = false },
        )
    }
    if (showOptions) {
        OptionsDialog(
            initial = state.options,
            onConfirm = { showOptions = false; viewModel.setOptions(it) },
            onDismiss = { showOptions = false },
        )
    }
    if (showAbout) AboutDialog { showAbout = false }
}

@Composable
private fun RowScope.BarItem(icon: ImageVector, label: Int, onClick: () -> Unit) {
    NavigationBarItem(
        selected = false,
        onClick = onClick,
        icon = { Icon(icon, null) },
        label = { Text(stringResource(label)) },
    )
}

private fun UiState.shownItinerary() = when (val p = panel) {
    is Panel.Detail -> p.itinerary
    is Panel.Line -> p.trip
    is Panel.Results -> (p.page as? Load.Ready)?.value?.let { it.itineraries.firstOrNull() ?: it.direct.firstOrNull() }
    else -> null
}

private fun UiState.pins(): List<Pin> = listOfNotNull(
    me?.let { Pin(it, "#1A73E8") },
    from?.let { Pin(it.position, "#2E7D32") },
    to?.let { Pin(it.position, "#C62828") },
    (panel as? Panel.Point)?.let { Pin(it.place.position, "#37474F") },
    (panel as? Panel.StopInfo)?.let { Pin(it.stop.position, it.stop.mainMode.hex) },
    (panel as? Panel.Line)?.let { Pin(it.ref.stop.position, it.ref.mode.hex) },
)

@Composable
private fun TripCard(
    state: UiState,
    onEdit: (Field) -> Unit,
    onSwap: () -> Unit,
    onTime: () -> Unit,
    onOptions: () -> Unit,
) {
    Surface(shape = RoundedCornerShape(16.dp), shadowElevation = 6.dp) {
        if (state.from == null && state.to == null) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { onEdit(Field.TO) }
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Search, null)
                Text(
                    stringResource(R.string.choose_destination),
                    Modifier.padding(start = 12.dp),
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
            return@Surface
        }
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    PlaceRow(R.string.from, state.from, R.string.choose_origin) { onEdit(Field.FROM) }
                    HorizontalDivider(Modifier.padding(start = 16.dp))
                    PlaceRow(R.string.to, state.to, R.string.choose_destination) { onEdit(Field.TO) }
                }
                IconButton(onClick = onSwap) {
                    Icon(Icons.Filled.SwapVert, stringResource(R.string.swap))
                }
            }
            if (state.from != null && state.to != null) {
                HorizontalDivider()
                Row(Modifier.fillMaxWidth()) {
                    CardAction(Icons.Filled.Schedule, tripTimeLabel(state.time), Modifier.weight(1f), onTime)
                    CardAction(Icons.Filled.Tune, optionsLabel(state.options), Modifier.weight(1f), onOptions)
                }
            }
        }
    }
}

@Composable
private fun CardAction(icon: ImageVector, text: String, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier.clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(18.dp), MaterialTheme.colorScheme.primary)
        Text(
            text,
            Modifier.padding(start = 10.dp),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

@Composable
private fun PlaceRow(label: Int, place: Place?, placeholder: Int, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(label),
            Modifier.width(44.dp),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            place?.name ?: stringResource(placeholder),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodyLarge,
            color = if (place == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun PanelContent(state: UiState, saved: List<SavedItem>, viewModel: MainViewModel) {
    fun saveButton(target: SavedTarget) =
        SaveButton(saved.any { it.target.key == target.key }) { viewModel.startSaving(target) }

    fun saveTrip(rides: List<Ride>) = state.from?.let { from ->
        state.to?.let { to -> saveButton(SavedTarget.Trip(from, to, rides)) }
    }

    Box(Modifier.navigationBarsPadding()) {
        when (val panel = state.panel) {
            Panel.None -> Unit
            is Panel.StopInfo -> StopPanel(
                panel,
                save = saveButton(SavedTarget.StopPoint(panel.stop)),
                onDeparture = { viewModel.openLine(it.lineAt(panel.stop), it.tripId) },
                onRetry = viewModel::refreshDepartures,
                onFrom = { viewModel.choose(Field.FROM, panel.stop.toPlace()) },
                onTo = { viewModel.choose(Field.TO, panel.stop.toPlace()) },
                onClose = viewModel::closePanel,
            )
            is Panel.Point -> PointPanel(
                panel.place,
                onFrom = { viewModel.choose(Field.FROM, panel.place) },
                onTo = { viewModel.choose(Field.TO, panel.place) },
                onClose = viewModel::closePanel,
            )
            is Panel.Results -> ResultsPanel(
                panel.page,
                savedRides = state.savedRides,
                options = state.options,
                save = saveTrip(state.savedRides),
                onOpen = { viewModel.open(it) },
                onMore = viewModel::more,
                onRetry = viewModel::plan,
                onAllOperators = { viewModel.setOptions(state.options.copy(operators = emptySet())) },
                onClose = viewModel::closePanel,
            )
            is Panel.Detail -> DetailPanel(
                panel.itinerary,
                save = saveTrip(panel.itinerary.rides),
                onLine = { leg -> leg.lineRef()?.let { viewModel.openLine(it, leg.tripId) } },
                onBack = viewModel::closePanel,
            )
            is Panel.Line -> LinePanel(
                panel,
                save = saveButton(SavedTarget.Line(panel.ref)),
                onTimetable = { viewModel.openTimetable(panel.ref) },
                onRetry = viewModel::refreshLine,
                onBack = if (panel.back == Panel.None) null else viewModel::closePanel,
                onClose = if (panel.back == Panel.None) viewModel::closePanel else null,
            )
        }
    }
}

@Composable
private fun AboutDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.about)) },
        text = { Text(stringResource(R.string.about_text)) },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) } },
        dismissButton = {
            TextButton(
                onClick = {
                    try {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(SOURCES_URL)))
                    } catch (_: ActivityNotFoundException) {
                        // Sem browser não há nada a abrir; a janela já diz as fontes.
                    }
                },
            ) { Text(stringResource(R.string.open_sources)) }
        },
    )
}
