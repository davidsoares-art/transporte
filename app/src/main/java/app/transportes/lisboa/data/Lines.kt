package app.transportes.lisboa.data

import java.text.Normalizer
import kotlin.math.cos
import kotlin.math.hypot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonPrimitive

/** Uma linha ou carreira inteira, sem escolher sentido nem paragem. */
@Serializable
data class LineId(
    val feed: String,
    val mode: TransitMode,
    val name: String,
    /** As pontas ou o nome comprido; na CP é o que distingue as linhas, porque o nome é só "U" ou "R". */
    val long: String = "",
    val color: String? = null,
) {
    val key: String get() = "$feed|$mode|$name" + if (feed == CP_FEED) "|$long" else ""
}

private const val CP_FEED = "pt-Comboios-de-Portugal(CP)"
private const val CP_URBAN = "U"

private val MODE_ORDER =
    listOf(TransitMode.SUBWAY, TransitMode.TRAM, TransitMode.FERRY, TransitMode.RAIL, TransitMode.BUS)

/** Um dos percursos de uma linha, normalmente um por sentido. */
data class LinePath(val stops: List<PathStop>) {
    val destination: String get() = stops.last().name
}

data class PathStop(val id: String, val name: String, val position: LatLon)

data class LineInfo(val id: LineId, val paths: List<LinePath>) {
    internal val searchName = id.name.plain()
    internal val searchText =
        (listOf(id.name, id.long, operatorName(id.feed)) + paths.map { it.destination }).joinToString(" ").plain()
}

fun operatorName(feed: String): String = Operator.entries.find { feed in it.feeds }?.label ?: feed

/** Sem acentos nem maiúsculas, para a pesquisa. */
private fun String.plain(): String = lowercase().let { text ->
    // Corre para milhares de paragens de cada vez; a maioria dos nomes não tem acentos.
    if (text.all { it.code < 128 }) text else Normalizer.normalize(text, Normalizer.Form.NFD).replace(ACCENTS, "")
}

private val ACCENTS = Regex("\\p{Mn}+")

/** Primeiro o nome certo, depois os que começam assim, depois os que têm todas as palavras. */
fun List<LineInfo>.search(text: String, operator: Operator? = null): List<LineInfo> {
    val query = text.trim().plain()
    if (operator != null) return filter { it.id.feed in operator.feeds }.let { if (query.isEmpty()) it else it.search(text) }
    if (query.isEmpty()) {
        // Só as mais usadas: metro, elétrico rápido, barco, Fertagus e os urbanos da CP.
        return filter { it.id.mode != TransitMode.BUS && (it.id.feed != CP_FEED || it.id.name == CP_URBAN) }
            .sortedBy { MODE_ORDER.indexOf(it.id.mode) }
    }
    val words = query.split(Regex("\\s+"))
    fun rank(line: LineInfo): Int? = when {
        line.searchName == query -> 0
        line.searchName.startsWith(query) -> 1
        // Um número curto apanharia centenas de carreiras; por palavras só a partir de 3 letras.
        query.length >= 3 && words.all { it in line.searchText } -> 2
        else -> null
    }
    return mapNotNull { line -> rank(line)?.let { it to line } }.sortedBy { it.first }.map { it.second }
}

/**
 * Entre as partidas de uma linha numa paragem, escolhe as que seguem [path] e devolve a carreira
 * nesse sentido. Nas estações há partidas para os dois lados: contam as que vão para uma das
 * paragens seguintes. Nos autocarros cada lado da rua é uma paragem, e o destino escrito no
 * autocarro nem sempre é o nome de uma paragem.
 */
fun List<Departure>.towards(path: LinePath, stop: PathStop): LineRef? {
    val next = path.stops.dropWhile { it.id != stop.id }.drop(1).map { it.name.plain() }.toSet()
    val ahead = filter { it.headsign.plain() in next }
    val candidates = ahead.ifEmpty { if (firstOrNull()?.mode == TransitMode.BUS) this else emptyList() }
    val chosen = candidates.find { it.headsign.plain() == path.destination.plain() }
        ?: candidates.groupBy { it.headsign }.maxByOrNull { it.value.size }?.value?.first()
        ?: return null
    return chosen.lineAt(Stop(stop.id, stop.name, stop.position, null, setOf(chosen.mode)))
}

@Serializable
private data class LinesFile(val stops: List<JsonArray>, val lines: List<FileLine>)

@Serializable
private data class FileLine(
    val feed: String,
    val mode: TransitMode,
    val name: String,
    val long: String = "",
    val color: String? = null,
    val paths: List<List<Int>>,
)

internal fun parseLines(text: String): List<LineInfo> {
    val file = Json { ignoreUnknownKeys = true }.decodeFromString<LinesFile>(text)
    val stops = file.stops.map { row ->
        fun text(i: Int) = row[i].jsonPrimitive.content
        // Com a estação em vez do cais, como no resto da app.
        PathStop(text(row.size.let { if (it > 4) 4 else 0 }), text(1), LatLon(row[2].jsonPrimitive.double, row[3].jsonPrimitive.double))
    }
    return file.lines.map { line ->
        LineInfo(
            LineId(line.feed, line.mode, line.name, line.long, line.color),
            line.paths.map { path -> LinePath(path.map(stops::get)) },
        )
    }
}

/** Uma paragem com o que lá passa, para a encontrar sem andar à procura no mapa. */
data class StopEntry(val stop: Stop, val operators: List<Operator>, val lines: List<String>) {
    internal val searchName = stop.name.plain()
}

internal fun stopsOf(lines: List<LineInfo>): List<StopEntry> {
    val places = LinkedHashMap<String, PathStop>()
    val served = HashMap<String, LinkedHashSet<LineId>>()
    for (line in lines) for (path in line.paths) for (stop in path.stops) {
        places.putIfAbsent(stop.id, stop)
        served.getOrPut(stop.id) { LinkedHashSet() } += line.id
    }
    return places.values.map { place ->
        val here = served.getValue(place.id)
        val operators = Operator.entries.filter { operator -> here.any { it.feed in operator.feeds } }
        StopEntry(
            // Nestes dois operadores, o fim do identificador é o número escrito na paragem.
            Stop(
                place.id, place.name, place.position,
                place.id.substringAfter('_').takeIf { Operator.CARRIS in operators || Operator.CARRIS_METROPOLITANA in operators },
                here.map { it.mode }.toSet(),
            ),
            operators,
            here.map { it.name }.distinct(),
        )
    }
}

private const val MAX_STOPS = 60

/** Pelo nome ou número; sem texto, as mais próximas de [near]. */
fun List<StopEntry>.findStops(text: String, operator: Operator?, near: LatLon): List<StopEntry> {
    val query = text.trim().plain()
    val words = query.split(Regex("\\s+"))
    return filter { entry ->
        (operator == null || operator in entry.operators) &&
            (query.isEmpty() || entry.stop.code == query || words.all { it in entry.searchName })
    }.map { it to near.distanceTo(it.stop.position) }
        .sortedWith(compareBy({ query.isNotEmpty() && it.first.stop.code != query }, { it.second }))
        .take(MAX_STOPS).map { it.first }
}

/** Em metros; para estas distâncias, basta tratar a Terra como plana. */
fun LatLon.distanceTo(other: LatLon): Double {
    val y = (other.lat - lat) * 111_320
    val x = (other.lon - lon) * 111_320 * cos(Math.toRadians(lat))
    return hypot(x, y)
}

data class Catalog(val lines: List<LineInfo>, val stops: List<StopEntry>)

/** As linhas da região, geradas por ferramentas/gerar_linhas.py e incluídas na app. */
class LineCatalog(private val read: () -> String) {
    private val mutex = Mutex()
    private var catalog: Catalog? = null

    suspend fun all(): Catalog = mutex.withLock {
        catalog ?: withContext(Dispatchers.IO) {
            val lines = parseLines(read())
            Catalog(lines, stopsOf(lines))
        }.also { catalog = it }
    }
}
