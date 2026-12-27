package app.transportes.lisboa.data

import app.transportes.lisboa.BuildConfig
import java.io.IOException
import java.time.Instant
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** O servidor respondeu, mas com um erro ou num formato inesperado. */
class ServerException(message: String, cause: Throwable? = null) : Exception(message, cause)

data class TripTime(val instant: Instant?, val arriveBy: Boolean) {
    companion object {
        val Now = TripTime(null, false)
    }
}

/** Cliente do Transitous. Regras de uso: https://transitous.org/api/ */
class TransitousApi(
    private val baseUrl: HttpUrl = "https://api.transitous.org/api/".toHttpUrl(),
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build(),
) {
    private val userAgent = buildString {
        append("TransportesLisboa/").append(BuildConfig.VERSION_NAME)
        if (BuildConfig.TRANSITOUS_CONTACT.isNotBlank()) {
            append(" (").append(BuildConfig.TRANSITOUS_CONTACT).append(")")
        }
    }

    suspend fun search(text: String, near: LatLon): List<Place> = get(
        "v1/geocode", ::parsePlaces,
        "text" to text,
        "language" to "pt",
        "place" to near.query(),
        "placeBias" to "2",
        "min" to LatLon(REGION.south, REGION.west).query(),
        "max" to LatLon(REGION.north, REGION.east).query(),
    )

    /** Estações de metro, comboio, elétrico rápido e barco de toda a região, já agrupadas. */
    suspend fun stations(): List<Stop> = get(
        "v6/map/stops", ::parseStops,
        "min" to LatLon(REGION.south, REGION.west).query(),
        "max" to LatLon(REGION.north, REGION.east).query(),
        "modes" to STATION_MODES,
        "grouped" to "true",
    )

    suspend fun stops(cell: Cell): List<Stop> = get(
        "v6/map/stops", ::parseStops,
        "min" to LatLon(cell.bounds.south, cell.bounds.west).query(),
        "max" to LatLon(cell.bounds.north, cell.bounds.east).query(),
    )

    /** As próximas partidas de uma carreira. O serviço não filtra por carreira, por isso pedem-se mais. */
    suspend fun departures(line: LineRef): List<Departure> =
        departures(line.stop, count = 150).filter(line::matches)

    /** Tudo o que está previsto numa paragem durante uma semana, para um só modo. */
    suspend fun schedule(stop: Stop, mode: TransitMode, from: Instant): List<Departure> {
        val params = mutableListOf(
            "stopId" to stop.id,
            "n" to "1",
            "window" to (Timetable.DAYS * 86_400).toString(),
            "time" to from.toString(),
            "realtimeMode" to "OFF",
            "withAlerts" to "false",
        )
        if (mode == TransitMode.BUS) {
            params += listOf("radius" to "5", "exactRadius" to "true", "mode" to "BUS")
        } else {
            params += "mode" to STATION_MODES
        }
        return get("v6/stoptimes", ::parseDepartures, *params.toTypedArray()).filter { it.mode == mode }
    }

    /** O percurso completo de uma viagem, do primeiro ao último ponto. */
    suspend fun trip(tripId: String): Itinerary = get("v6/trip", ::parseTrip, "tripId" to tripId)

    suspend fun departures(stop: Stop, count: Int = 30): List<Departure> {
        val params = mutableListOf("stopId" to stop.id, "n" to count.toString(), "withAlerts" to "false")
        if (stop.mainMode == TransitMode.BUS) {
            // Sem isto, vêm também as partidas da paragem do outro lado da rua.
            params += listOf("radius" to "5", "exactRadius" to "true", "mode" to "BUS")
        } else {
            params += "mode" to STATION_MODES
        }
        return get("v6/stoptimes", ::parseDepartures, *params.toTypedArray())
    }

    suspend fun plan(request: PlanRequest): PlanPage {
        val (from, to, time, options) = request
        val modes = if (options.operators.isEmpty()) {
            "BUS,$STATION_MODES"
        } else {
            options.operators.flatMap { it.modes }.distinct().joinToString(",")
        }
        val params = mutableListOf(
            "fromPlace" to (from.stopId ?: from.position.query()),
            "toPlace" to (to.stopId ?: to.position.query()),
            "transitModes" to modes,
            "arriveBy" to time.arriveBy.toString(),
            "detailedTransfers" to "true",
        )
        // Parte da resposta vai ser posta de lado ou para o fim, por isso pede-se mais.
        if (options.sharesModes || options.lessWalking) params += "numItineraries" to "12"
        if (options.sharesModes) params += "numLegAlternatives" to "5"
        request.walkLimitSeconds?.let {
            params += "maxPreTransitTime" to it.toString()
            params += "maxPostTransitTime" to it.toString()
        }
        time.instant?.let { params += "time" to it.toString() }
        request.cursor?.let { params += "pageCursor" to it }
        return get("v6/plan", { parsePlan(it, from.name, to.name, time, options) }, *params.toTypedArray())
            .copy(walkLimitSeconds = request.walkLimitSeconds)
    }

    private suspend fun <T> get(path: String, parse: (String) -> T, vararg query: Pair<String, String>): T {
        val url = baseUrl.newBuilder().addPathSegments(path)
            .apply { query.forEach { (k, v) -> addQueryParameter(k, v) } }
            .build()
        val request = Request.Builder().url(url).header("User-Agent", userAgent).build()
        val response = client.newCall(request).await()
        return withContext(Dispatchers.IO) {
            response.use {
                if (!it.isSuccessful) throw ServerException("HTTP ${it.code}")
                val body = it.body.string()
                try {
                    parse(body)
                } catch (e: SerializationException) {
                    throw ServerException("Resposta inesperada", e)
                }
            }
        }
    }

    private companion object {
        const val STATION_MODES = "SUBWAY,TRAM,FERRY,RAIL,SUBURBAN,REGIONAL_RAIL"
    }
}

private fun LatLon.query() = "$lat,$lon"

private suspend fun Call.await(): Response = suspendCancellableCoroutine { continuation ->
    continuation.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) = continuation.resumeWithException(e)
        override fun onResponse(call: Call, response: Response) =
            continuation.resume(response) { _, value, _ -> value.close() }
    })
}

private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

internal fun parsePlaces(body: String): List<Place> =
    json.decodeFromString<List<ApiMatch>>(body)
        .filter { LatLon(it.lat, it.lon) in REGION }
        .filter { it.type != "STOP" || isIncludedStop(it.id, it.modes) }
        .map { match ->
            val area = match.areas.firstOrNull { it.default } ?: match.areas.lastOrNull { it.unique }
            val street = listOfNotNull(match.street, match.houseNumber).joinToString(" ")
            val isStop = match.type == "STOP"
            Place(
                name = match.name,
                position = LatLon(match.lat, match.lon),
                detail = listOf(street, area?.name.orEmpty())
                    .filter { it.isNotBlank() && it != match.name }
                    .joinToString(", ").ifEmpty { null },
                stopId = match.id.takeIf { isStop },
                mode = if (isStop) mainModeOf(match.modes) else null,
            )
        }

internal fun parseStops(body: String): List<Stop> =
    json.decodeFromString<List<ApiStop>>(body)
        .filter { it.stopId != null && isIncludedStop(it.stopId, it.modes) }
        // Os cais de uma estação partilham o "parentId": mostra-se só um ponto.
        .distinctBy { it.parentId ?: it.stopId }
        .map {
            Stop(
                id = it.parentId ?: it.stopId!!,
                name = it.name,
                position = LatLon(it.lat, it.lon),
                code = it.stopCode?.ifBlank { null },
                modes = it.modes.mapNotNull(::transitModeOf).toSet(),
            )
        }

internal fun parseDepartures(body: String): List<Departure> =
    json.decodeFromString<ApiStopTimes>(body).stopTimes.mapNotNull { item ->
        val mode = transitModeOf(item.mode) ?: return@mapNotNull null
        val scheduled = (item.place.scheduledDeparture ?: item.place.departure)?.let(::parseInstant)
            ?: return@mapNotNull null
        if (!isIncludedFeed(item.place.stopId)) return@mapNotNull null
        Departure(
            line = lineName(mode, item.displayName, item.routeShortName, item.routeLongName),
            headsign = item.headsign.ifBlank { item.tripTo?.name.orEmpty() },
            time = item.place.departure?.let(::parseInstant) ?: scheduled,
            scheduledTime = scheduled,
            realTime = item.realTime,
            cancelled = item.cancelled || item.tripCancelled,
            mode = mode,
            color = item.routeColor,
            textColor = item.routeTextColor,
            track = item.place.track,
            tripId = item.tripId,
            feed = feedOf(item.routeId ?: item.place.stopId!!),
            direction = item.directionId?.ifBlank { null },
        )
    }

internal fun parsePlan(
    body: String,
    fromName: String,
    toName: String,
    time: TripTime = TripTime.Now,
    options: SearchOptions = SearchOptions(),
    now: Instant = Instant.now(),
): PlanPage {
    val plan = json.decodeFromString<ApiPlan>(body)
    val order = itineraryOrder(time, options)
    return PlanPage(
        itineraries = plan.itineraries.mapNotNull { original ->
            original.withOnly(options)
                .filter { it === original || it.fits(original, time, now) }
                .map { it.toItinerary(fromName, toName) }
                .minWithOrNull(order)
        }.distinct(),
        direct = plan.direct.filter { it.legs.all { leg -> leg.mode == "WALK" } }.map { it.toItinerary(fromName, toName) },
        previousCursor = plan.previousPageCursor?.ifBlank { null },
        nextCursor = plan.nextPageCursor?.ifBlank { null },
    )
}

/**
 * As versões deste trajeto só com operadores escolhidos. Um troço de outro operador é trocado pelas
 * alternativas que o serviço dá para ele; sem isto, um autocarro mais rápido da Carris esconderia o
 * trajeto de metro que a pessoa quer ver.
 */
private fun ApiItinerary.withOnly(options: SearchOptions): List<ApiItinerary> {
    fun ApiLeg.allowed() = mode == "WALK" || options.allows(routeId?.let(::feedOf))
    if (legs.all { it.allowed() }) return listOf(this)
    var versions = listOf(emptyList<ApiLeg>())
    var index = 0
    while (index < legs.size) {
        val leg = legs[index++]
        if (leg.allowed()) {
            versions = versions.map { it + leg }
            continue
        }
        val replacements = leg.alternatives.orEmpty().filter { legs -> legs.all { it.allowed() && !it.cancelled } }
        // A alternativa já traz os seus troços a pé, no lugar dos que estavam antes e depois.
        versions = versions.flatMap { done ->
            val kept = if (done.lastOrNull()?.mode == "WALK") done.dropLast(1) else done
            replacements.map { kept + it }
        }
        if (legs.getOrNull(index)?.mode == "WALK") index++
    }
    return versions.map { copy(startTime = it.first().startTime, endTime = it.last().endTime, legs = it) }
}

/** Cada alternativa conta com os vizinhos originais: trocando várias, as horas podem deixar de encaixar. */
private fun ApiItinerary.fits(original: ApiItinerary, time: TripTime, now: Instant): Boolean {
    val inOrder = legs.zipWithNext().all { (a, b) -> parseInstant(a.endTime) <= parseInstant(b.startTime) }
    return inOrder && if (time.arriveBy) {
        parseInstant(endTime) <= maxOf(time.instant ?: now, parseInstant(original.endTime))
    } else {
        parseInstant(startTime) >= minOf(time.instant ?: now, parseInstant(original.startTime))
    }
}

internal fun parseTrip(body: String): Itinerary = json.decodeFromString<ApiItinerary>(body).toItinerary("", "")

private fun ApiItinerary.toItinerary(fromName: String, toName: String) = Itinerary(
    start = parseInstant(startTime),
    end = parseInstant(endTime),
    transfers = transfers,
    legs = legs.map { leg ->
        fun ApiStop.toLegStop() = LegStop(
            name = when (name) {
                "START" -> fromName
                "END" -> toName
                else -> name
            },
            position = LatLon(lat, lon),
            track = track?.ifBlank { null },
            id = parentId ?: stopId,
            code = stopCode?.ifBlank { null },
            departure = (departure ?: arrival)?.let(::parseInstant),
        )
        Leg(
            mode = transitModeOf(leg.mode),
            from = leg.from.toLegStop(),
            to = leg.to.toLegStop(),
            start = parseInstant(leg.startTime),
            end = parseInstant(leg.endTime),
            line = lineName(transitModeOf(leg.mode), leg.displayName, leg.routeShortName, leg.routeLongName),
            headsign = leg.headsign?.ifBlank { null } ?: leg.tripTo?.name,
            operator = leg.agencyName,
            color = leg.routeColor,
            textColor = leg.routeTextColor,
            realTime = leg.realTime,
            cancelled = leg.cancelled,
            intermediateStops = leg.intermediateStops.orEmpty().map { it.toLegStop() },
            path = leg.legGeometry?.let { decodePolyline(it.points, it.precision) }.orEmpty()
                .ifEmpty { listOf(LatLon(leg.from.lat, leg.from.lon), LatLon(leg.to.lat, leg.to.lon)) },
            tripId = leg.tripId,
            feed = leg.routeId?.let(::feedOf),
            direction = leg.directionId?.ifBlank { null },
        )
    // Mudar de cais no mesmo sítio dá um troço a pé de 0 minutos, sem interesse para quem viaja.
    }.filterNot { it.mode == null && it.durationMinutes == 0L && legs.size > 1 },
)

// Nas estações agrupadas o identificador pode ser o de um operador excluído (p. ex. Oriente vem
// com o da BlaBlaCar), por isso conta também se lá passa comboio, metro, elétrico ou barco.
private fun isIncludedStop(id: String?, modes: List<String>): Boolean =
    isIncludedFeed(id) || modes.any { m -> transitModeOf(m).let { it != null && it != TransitMode.BUS } }

private fun mainModeOf(modes: List<String>): TransitMode =
    Stop("", "", LatLon(0.0, 0.0), null, modes.mapNotNull(::transitModeOf).toSet()).mainMode

private fun lineName(mode: TransitMode?, displayName: String?, shortName: String?, longName: String?): String {
    // O metro abrevia as linhas ("Vd"); toda a gente as conhece pela cor ("Verde").
    val name = if (mode == TransitMode.SUBWAY) longName?.ifBlank { null } else null
    return name ?: displayName?.ifBlank { null } ?: shortName.orEmpty()
}

private fun parseInstant(text: String): Instant = java.time.OffsetDateTime.parse(text).toInstant()
