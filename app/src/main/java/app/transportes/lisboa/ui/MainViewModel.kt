package app.transportes.lisboa.ui

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.transportes.lisboa.R
import app.transportes.lisboa.TransportesApp
import app.transportes.lisboa.data.Bounds
import app.transportes.lisboa.data.Cell
import app.transportes.lisboa.data.Departure
import app.transportes.lisboa.data.Itinerary
import app.transportes.lisboa.data.LISBON
import app.transportes.lisboa.data.LatLon
import app.transportes.lisboa.data.LineRef
import app.transportes.lisboa.data.LocationProvider
import app.transportes.lisboa.data.Place
import app.transportes.lisboa.data.PlanPage
import app.transportes.lisboa.data.Ride
import app.transportes.lisboa.data.SavedItem
import app.transportes.lisboa.data.SavedStore
import app.transportes.lisboa.data.SavedTarget
import app.transportes.lisboa.data.SearchOptions
import app.transportes.lisboa.data.SearchOptionsStore
import app.transportes.lisboa.data.Stop
import app.transportes.lisboa.data.TransitousApi
import app.transportes.lisboa.data.TripSearch
import app.transportes.lisboa.data.TripTime
import app.transportes.lisboa.data.itineraryOrder
import app.transportes.lisboa.data.uses
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface Load<out T> {
    data object Loading : Load<Nothing>
    data class Ready<T>(val value: T) : Load<T>
    data class Failed(@param:StringRes val message: Int) : Load<Nothing>
}

enum class Field { FROM, TO }

sealed interface Panel {
    data object None : Panel
    data class StopInfo(val stop: Stop, val departures: Load<List<Departure>>) : Panel
    data class Point(val place: Place) : Panel
    data class Results(val page: Load<PlanPage>) : Panel
    data class Detail(val itinerary: Itinerary, val results: Results) : Panel

    /** Uma carreira numa paragem. [trip] é a próxima viagem, para mostrar o percurso. */
    data class Line(
        val ref: LineRef,
        val departures: Load<List<Departure>>,
        val trip: Itinerary?,
        val back: Panel,
    ) : Panel
}

/** Janela de guardar aberta; com [existing], está a editar algo já guardado. */
data class SaveDraft(val target: SavedTarget, val existing: SavedItem?)

/** Pedido para centrar o mapa. Cada instância é um pedido novo, mesmo que o sítio seja o mesmo. */
class Focus(val position: LatLon, val abovePanel: Boolean)

data class UiState(
    val from: Place? = null,
    val to: Place? = null,
    val time: TripTime = TripTime.Now,
    val options: SearchOptions = SearchOptions(),
    val editing: Field? = null,
    val query: String = "",
    val suggestions: Load<List<Place>>? = null,
    val panel: Panel = Panel.None,
    /** As linhas do trajeto guardado que está aberto, para o destacar nos resultados. */
    val savedRides: List<Ride> = emptyList(),
    val showSaved: Boolean = false,
    val draft: SaveDraft? = null,
    val focus: Focus? = null,
    val me: LatLon? = null,
    val locating: Boolean = false,
    @param:StringRes val message: Int? = null,
)

data class Camera(val center: LatLon, val zoom: Double)

class MainViewModel(
    private val api: TransitousApi,
    private val location: LocationProvider,
    private val store: SavedStore,
    private val optionsStore: SearchOptionsStore,
    private val myLocationName: String,
) : ViewModel() {
    private val trips = TripSearch(api::plan)

    private val _state = MutableStateFlow(UiState(options = optionsStore.load()))
    val state: StateFlow<UiState> = _state.asStateFlow()

    private val _stations = MutableStateFlow<List<Stop>>(emptyList())
    val stations: StateFlow<List<Stop>> = _stations.asStateFlow()

    private val _stops = MutableStateFlow<List<Stop>>(emptyList())
    val stops: StateFlow<List<Stop>> = _stops.asStateFlow()

    val saved: StateFlow<List<SavedItem>> = store.items

    init {
        viewModelScope.launch { attempt { store.load() } }
    }

    /** Guardada aqui para o mapa voltar ao mesmo sítio depois de rodar o ecrã. */
    var camera = Camera(LISBON, 11.5)
        private set

    private val loadedCells = mutableMapOf<Cell, List<Stop>>()
    private var stationsJob: Job? = null
    private var stopsJob: Job? = null
    private var searchJob: Job? = null
    private var departuresJob: Job? = null
    private var planJob: Job? = null
    private var locationJob: Job? = null

    fun hasLocationPermission() = location.hasPermission()

    // Mapa

    fun onCameraIdle(camera: Camera, visible: Bounds) {
        this.camera = camera
        if (_stations.value.isEmpty() && stationsJob?.isActive != true) {
            stationsJob = viewModelScope.launch {
                // Uma falha aqui não incomoda ninguém: tenta-se de novo quando o mapa voltar a mexer.
                attempt { api.stations() }.onReady { _stations.value = it }
            }
        }
        stopsJob?.cancel()
        if (camera.zoom < STOPS_MIN_ZOOM) return
        val missing = Cell.covering(visible).filterNot { it in loadedCells }.take(MAX_CELLS)
        if (missing.isEmpty()) return
        stopsJob = viewModelScope.launch {
            delay(300)
            for (cell in missing) {
                attempt { api.stops(cell) }.onReady { found ->
                    loadedCells[cell] = found
                    _stops.value = loadedCells.values.flatten().distinctBy { it.id }
                }
            }
        }
    }

    fun onStopTapped(stop: Stop) {
        _state.update { it.copy(panel = Panel.StopInfo(stop, Load.Loading)) }
        refreshDepartures()
    }

    fun refreshDepartures() {
        val stop = (_state.value.panel as? Panel.StopInfo)?.stop ?: return
        departuresJob?.cancel()
        planJob?.cancel()
        _state.update { it.copy(panel = Panel.StopInfo(stop, Load.Loading)) }
        departuresJob = viewModelScope.launch {
            val result = attempt { api.departures(stop) }
            _state.update {
                if ((it.panel as? Panel.StopInfo)?.stop == stop) it.copy(panel = Panel.StopInfo(stop, result)) else it
            }
        }
    }

    fun openLine(ref: LineRef, tripId: String? = null) {
        val back = when (val panel = _state.value.panel) {
            is Panel.StopInfo, is Panel.Detail -> panel
            else -> Panel.None
        }
        planJob?.cancel()
        loadLine(Panel.Line(ref, Load.Loading, null, back), tripId)
    }

    fun refreshLine() {
        val panel = _state.value.panel as? Panel.Line ?: return
        loadLine(panel.copy(departures = Load.Loading), null)
    }

    private fun loadLine(panel: Panel.Line, tripId: String?) {
        fun change(edit: (Panel.Line) -> Panel.Line) = _state.update {
            val current = it.panel as? Panel.Line
            if (current?.ref == panel.ref) it.copy(panel = edit(current)) else it
        }
        departuresJob?.cancel()
        _state.update { it.copy(panel = panel) }
        departuresJob = viewModelScope.launch {
            val departures = attempt { api.departures(panel.ref) }
            change { it.copy(departures = departures) }
            val next = (departures as? Load.Ready)?.value?.firstOrNull { !it.cancelled }?.tripId
            // Sem percurso, as partidas continuam a servir; não vale a pena mostrar um erro.
            (tripId ?: next)?.let { id -> attempt { api.trip(id) }.onReady { trip -> change { it.copy(trip = trip) } } }
        }
    }

    fun onMapLongPress(place: Place) {
        planJob?.cancel()
        _state.update { it.copy(panel = Panel.Point(place)) }
    }

    // Origem e destino

    fun edit(field: Field) {
        searchJob?.cancel()
        _state.update { it.copy(editing = field, query = "", suggestions = null) }
    }

    fun stopEditing() {
        searchJob?.cancel()
        _state.update { it.copy(editing = null) }
    }

    fun onQueryChange(query: String) {
        searchJob?.cancel()
        _state.update { it.copy(query = query) }
        search(debounce = true)
    }

    fun search(debounce: Boolean = false) {
        val text = _state.value.query.trim()
        if (text.length < 3) {
            _state.update { it.copy(suggestions = null) }
            return
        }
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            if (debounce) delay(350)
            _state.update { if (it.suggestions is Load.Ready) it else it.copy(suggestions = Load.Loading) }
            val near = _state.value.me ?: camera.center
            val result = attempt { api.search(text, near) }
            _state.update { it.copy(suggestions = result) }
        }
    }

    fun choose(field: Field, place: Place) {
        _state.update {
            when (field) {
                Field.FROM -> it.copy(from = place, editing = null, savedRides = emptyList())
                Field.TO -> it.copy(to = place, editing = null, savedRides = emptyList())
            }
        }
        val s = _state.value
        when {
            s.from != null && s.to != null -> plan()
            field == Field.TO && location.hasPermission() -> useMyLocation(Field.FROM)
            else -> {
                planJob?.cancel()
                _state.update { it.copy(panel = Panel.None) }
                edit(if (field == Field.TO) Field.FROM else Field.TO)
            }
        }
    }

    fun swap() {
        _state.update { it.copy(from = it.to, to = it.from, savedRides = emptyList()) }
        if (_state.value.panel is Panel.Results || _state.value.panel is Panel.Detail) plan()
    }

    fun setTime(time: TripTime) {
        _state.update { it.copy(time = time) }
        plan()
    }

    fun setOptions(options: SearchOptions) {
        if (options == _state.value.options) return
        optionsStore.save(options)
        _state.update { it.copy(options = options) }
        plan()
    }

    /** Com [field], usa a posição como origem ou destino; sem ele, só a mostra no mapa. */
    fun useMyLocation(field: Field?) {
        locationJob?.cancel()
        _state.update { it.copy(editing = null, locating = true) }
        locationJob = viewModelScope.launch {
            val position = location.current()
            _state.update {
                it.copy(
                    me = position ?: it.me,
                    focus = position?.let { p -> Focus(p, abovePanel = false) } ?: it.focus,
                    locating = false,
                    message = if (position == null) R.string.error_location else null,
                )
            }
            if (position != null && field != null) choose(field, Place(myLocationName, position, isMe = true))
        }
    }

    fun onLocationDenied() = _state.update { it.copy(message = R.string.error_location_permission) }

    fun messageShown() = _state.update { it.copy(message = null) }

    // Trajetos

    fun plan() {
        val s = _state.value
        val from = s.from ?: return
        val to = s.to ?: return
        departuresJob?.cancel()
        planJob?.cancel()
        _state.update { it.copy(panel = Panel.Results(Load.Loading)) }
        planJob = viewModelScope.launch {
            val result = attempt { trips.first(from, to, s.time, s.options).sorted(s) }
            _state.update { it.copy(panel = Panel.Results(result)) }
        }
    }

    fun more(later: Boolean) {
        val s = _state.value
        val from = s.from ?: return
        val to = s.to ?: return
        val current = ((s.panel as? Panel.Results)?.page as? Load.Ready)?.value ?: return
        planJob?.cancel()
        _state.update { it.copy(panel = Panel.Results(Load.Loading)) }
        planJob = viewModelScope.launch {
            val result = when (val page = attempt { trips.more(from, to, s.time, s.options, current, later) }) {
                is Load.Ready -> Load.Ready(
                    if (later) {
                        page.value.copy(
                            itineraries = (current.itineraries + page.value.itineraries).distinct(),
                            direct = current.direct,
                            previousCursor = current.previousCursor,
                        )
                    } else {
                        page.value.copy(
                            itineraries = (page.value.itineraries + current.itineraries).distinct(),
                            direct = current.direct,
                            nextCursor = current.nextCursor,
                        )
                    }.sorted(s),
                )
                else -> {
                    // Mantém a lista que já lá estava e avisa.
                    _state.update { it.copy(message = (page as? Load.Failed)?.message) }
                    Load.Ready(current)
                }
            }
            _state.update { it.copy(panel = Panel.Results(result)) }
        }
    }

    fun open(itinerary: Itinerary) = _state.update {
        val results = it.panel as? Panel.Results ?: return@update it
        it.copy(panel = Panel.Detail(itinerary, results))
    }

    /** Fecha o painel atual; a partir do detalhe volta à lista. */
    fun closePanel() {
        val panel = _state.value.panel
        if (panel is Panel.Detail) {
            _state.update { it.copy(panel = panel.results) }
            return
        }
        if (panel is Panel.Line && panel.back != Panel.None) {
            departuresJob?.cancel()
            _state.update { it.copy(panel = panel.back) }
            return
        }
        planJob?.cancel()
        departuresJob?.cancel()
        _state.update {
            if (panel is Panel.Results) {
                it.copy(panel = Panel.None, from = null, to = null, time = TripTime.Now, savedRides = emptyList())
            } else {
                it.copy(panel = Panel.None)
            }
        }
    }

    // Guardados

    fun showSaved(show: Boolean) = _state.update { it.copy(showSaved = show) }

    fun startSaving(target: SavedTarget) = _state.update {
        it.copy(draft = SaveDraft(target, saved.value.find { item -> item.target.key == target.key }))
    }

    fun stopSaving() = _state.update { it.copy(draft = null) }

    fun save(name: String, tags: List<String>) {
        val draft = _state.value.draft ?: return
        val item = draft.existing?.copy(name = name, tags = tags) ?: SavedItem(name, tags, draft.target)
        stopSaving()
        store { save(item) }
    }

    fun delete(item: SavedItem) {
        stopSaving()
        store { delete(item.id) }
    }

    private fun store(change: suspend SavedStore.() -> Unit) {
        viewModelScope.launch {
            if (attempt { store.change() } is Load.Failed) _state.update { it.copy(message = R.string.error_save) }
        }
    }

    fun openSaved(item: SavedItem) {
        when (val target = item.target) {
            is SavedTarget.Trip -> openTrip(target)
            is SavedTarget.Line -> {
                _state.update { it.copy(showSaved = false, panel = Panel.None) }
                openLine(target.ref)
            }
            is SavedTarget.StopPoint -> {
                _state.update { it.copy(showSaved = false, focus = Focus(target.stop.position, abovePanel = true)) }
                onStopTapped(target.stop)
            }
        }
    }

    private fun openTrip(trip: SavedTarget.Trip) {
        planJob?.cancel()
        departuresJob?.cancel()
        locationJob?.cancel()
        _state.update {
            it.copy(
                showSaved = false,
                from = trip.from,
                to = trip.to,
                time = TripTime.Now,
                savedRides = trip.rides,
                panel = Panel.Results(Load.Loading),
                locating = false,
            )
        }
        if (!trip.from.isMe && !trip.to.isMe) return plan()
        _state.update { it.copy(locating = true) }
        // No lugar do planJob, para fechar o painel também cancelar isto.
        planJob = viewModelScope.launch {
            val position = try {
                location.current()
            } finally {
                _state.update { it.copy(locating = false) }
            }
            fun Place.updated() = if (isMe) position?.let { copy(position = it) } else this
            _state.update {
                it.copy(
                    me = position ?: it.me,
                    from = trip.from.updated(),
                    to = trip.to.updated(),
                    panel = if (position == null) Panel.None else it.panel,
                    message = if (position == null) R.string.error_location else null,
                )
            }
            if (position != null) plan()
        }
    }

    /** Primeiro o trajeto guardado, se houver; depois pela ordem que a pessoa escolheu. */
    private fun PlanPage.sorted(s: UiState) = copy(
        itineraries = itineraries.sortedWith(
            compareByDescending<Itinerary> { s.savedRides.isNotEmpty() && it.uses(s.savedRides) }
                .then(itineraryOrder(s.time, s.options)),
        ),
    )

    private suspend fun <T> attempt(block: suspend () -> T): Load<T> = try {
        Load.Ready(block())
    } catch (e: CancellationException) {
        throw e
    } catch (_: IOException) {
        Load.Failed(R.string.error_network)
    } catch (_: Exception) {
        Load.Failed(R.string.error_server)
    }

    private inline fun <T> Load<T>.onReady(action: (T) -> Unit) {
        if (this is Load.Ready) action(value)
    }

    companion object {
        /** Abaixo disto só se mostram estações; as paragens de autocarro seriam uma mancha. */
        const val STOPS_MIN_ZOOM = 13.5
        private const val MAX_CELLS = 9

        val Factory = viewModelFactory {
            initializer {
                val app = this[APPLICATION_KEY] as TransportesApp
                MainViewModel(app.api, app.location, app.saved, app.searchOptions, app.getString(R.string.my_location))
            }
        }
    }
}
