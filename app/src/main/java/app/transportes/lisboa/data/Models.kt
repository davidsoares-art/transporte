package app.transportes.lisboa.data

import java.time.Instant
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

/** Tipos de transporte mostrados na app. O Transitous distingue mais; ver [transitModeOf]. */
enum class TransitMode { BUS, TRAM, SUBWAY, RAIL, FERRY }

fun transitModeOf(apiMode: String): TransitMode? = when (apiMode) {
    "BUS" -> TransitMode.BUS
    "TRAM", "FUNICULAR", "CABLE_CAR" -> TransitMode.TRAM
    "SUBWAY", "METRO" -> TransitMode.SUBWAY
    "FERRY" -> TransitMode.FERRY
    "RAIL", "SUBURBAN", "REGIONAL_RAIL", "REGIONAL_FAST_RAIL", "LONG_DISTANCE",
    "HIGHSPEED_RAIL", "NIGHT_RAIL",
    -> TransitMode.RAIL
    else -> null
}

@Serializable
data class LatLon(val lat: Double, val lon: Double)

/**
 * Origem ou destino. Com [stopId], a rota começa ou acaba na própria paragem. Com [isMe], é o
 * sítio onde a pessoa está, e a posição tem de ser pedida outra vez quando se reabre.
 */
@Serializable
data class Place(
    val name: String,
    val position: LatLon,
    val detail: String? = null,
    val stopId: String? = null,
    val mode: TransitMode? = null,
    val isMe: Boolean = false,
)

@Serializable
data class Stop(
    val id: String,
    val name: String,
    val position: LatLon,
    val code: String? = null,
    val modes: Set<TransitMode>,
) {
    /** O modo que dá a cor e o ícone: uma estação com autocarros à porta continua a ser estação. */
    @Transient
    val mainMode: TransitMode =
        listOf(TransitMode.SUBWAY, TransitMode.RAIL, TransitMode.FERRY, TransitMode.TRAM)
            .firstOrNull { it in modes } ?: TransitMode.BUS

    fun toPlace() = Place(name, position, code, id, mainMode)
}

data class Departure(
    val line: String,
    val headsign: String,
    val time: Instant,
    val scheduledTime: Instant,
    val realTime: Boolean,
    val cancelled: Boolean,
    val mode: TransitMode,
    val color: String?,
    val textColor: String?,
    val track: String?,
    val tripId: String?,
    val feed: String,
    val direction: String?,
) {
    fun lineAt(stop: Stop) = LineRef(feed, line, mode, headsign, direction, color, stop)
}

data class Itinerary(
    val start: Instant,
    val end: Instant,
    val transfers: Int,
    val legs: List<Leg>,
) {
    val durationMinutes: Long get() = minutesBetween(start, end)
    val walkMinutes: Long get() = legs.filter { it.mode == null }.sumOf { it.durationMinutes }
}

data class Leg(
    /** Nulo quando é a pé. */
    val mode: TransitMode?,
    val from: LegStop,
    val to: LegStop,
    val start: Instant,
    val end: Instant,
    val line: String,
    val headsign: String?,
    val operator: String?,
    val color: String?,
    val textColor: String?,
    val realTime: Boolean,
    val cancelled: Boolean,
    val intermediateStops: List<LegStop>,
    val path: List<LatLon>,
    val tripId: String?,
    val feed: String?,
    val direction: String?,
) {
    /** A carreira deste troço, vista da paragem onde se entra. */
    fun lineRef(): LineRef? {
        if (mode == null || feed == null || from.id == null) return null
        val stop = Stop(from.id, from.name, from.position, from.code, setOf(mode))
        return LineRef(feed, line, mode, headsign ?: return null, direction, color, stop)
    }

    val durationMinutes: Long get() = minutesBetween(start, end)
}

data class LegStop(
    val name: String,
    val position: LatLon,
    val track: String?,
    val id: String? = null,
    val code: String? = null,
    val departure: Instant? = null,
)

data class PlanPage(
    val itineraries: List<Itinerary>,
    val direct: List<Itinerary>,
    val previousCursor: String?,
    val nextCursor: String?,
    /** O limite a pé com que esta página foi pedida; ver [PlanRequest]. */
    val walkLimitSeconds: Int? = null,
)

private fun minutesBetween(a: Instant, b: Instant): Long = (b.epochSecond - a.epochSecond + 30) / 60

// Respostas do Transitous (API MOTIS). Só os campos usados.

@Serializable
data class ApiStop(
    val name: String,
    val stopId: String? = null,
    val parentId: String? = null,
    val lat: Double,
    val lon: Double,
    val stopCode: String? = null,
    val modes: List<String> = emptyList(),
    val arrival: String? = null,
    val departure: String? = null,
    val scheduledDeparture: String? = null,
    val track: String? = null,
)

@Serializable
data class ApiArea(val name: String, val unique: Boolean = false, val default: Boolean = false)

@Serializable
data class ApiMatch(
    val type: String,
    val name: String,
    val id: String = "",
    val lat: Double,
    val lon: Double,
    val street: String? = null,
    val houseNumber: String? = null,
    val areas: List<ApiArea> = emptyList(),
    val modes: List<String> = emptyList(),
)

@Serializable
data class ApiStopTimes(val stopTimes: List<ApiStopTime> = emptyList())

@Serializable
data class ApiStopTime(
    val place: ApiStop,
    val mode: String,
    val realTime: Boolean = false,
    val headsign: String = "",
    val tripTo: ApiStop? = null,
    val tripId: String? = null,
    val routeId: String? = null,
    val directionId: String? = null,
    val routeColor: String? = null,
    val routeTextColor: String? = null,
    val displayName: String? = null,
    val routeShortName: String? = null,
    val routeLongName: String? = null,
    val cancelled: Boolean = false,
    val tripCancelled: Boolean = false,
)

@Serializable
data class ApiPlan(
    val direct: List<ApiItinerary> = emptyList(),
    val itineraries: List<ApiItinerary> = emptyList(),
    val previousPageCursor: String? = null,
    val nextPageCursor: String? = null,
)

@Serializable
data class ApiItinerary(
    val startTime: String,
    val endTime: String,
    val transfers: Int = 0,
    val legs: List<ApiLeg>,
)

@Serializable
data class ApiLeg(
    val mode: String,
    val from: ApiStop,
    val to: ApiStop,
    val startTime: String,
    val endTime: String,
    val headsign: String? = null,
    val tripTo: ApiStop? = null,
    val tripId: String? = null,
    val routeId: String? = null,
    val directionId: String? = null,
    val routeColor: String? = null,
    val routeTextColor: String? = null,
    val agencyName: String? = null,
    val displayName: String? = null,
    val routeShortName: String? = null,
    val routeLongName: String? = null,
    val realTime: Boolean = false,
    val cancelled: Boolean = false,
    val intermediateStops: List<ApiStop>? = null,
    val legGeometry: ApiGeometry? = null,
    /** Outras formas de fazer este troço: a pé até à paragem, viagem e a pé desde a paragem. */
    val alternatives: List<List<ApiLeg>>? = null,
)

@Serializable
data class ApiGeometry(val points: String, val precision: Int = 6)
