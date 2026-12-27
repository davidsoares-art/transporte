package app.transportes.lisboa.data

import java.text.Normalizer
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

fun operatorName(feed: String): String = when (feed) {
    "pt-Carris" -> "Carris"
    "pt-Carris-Metropolitana" -> "Carris Metropolitana"
    "pt-Metro-Lisboa" -> "Metropolitano de Lisboa"
    CP_FEED -> "CP"
    "pt-Fergatus", "pt-Fertagus" -> "Fertagus"
    "pt-Metro-Transportes-do-Sul" -> "Metro Transportes do Sul"
    "pt-Transtejo-Soflusa" -> "Transtejo Soflusa"
    else -> feed
}

/** Sem acentos nem maiúsculas, para a pesquisa. */
private fun String.plain(): String =
    Normalizer.normalize(lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")

/** Primeiro o nome certo, depois os que começam assim, depois os que têm todas as palavras. */
fun List<LineInfo>.search(text: String): List<LineInfo> {
    val query = text.trim().plain()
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

/** As linhas da região, geradas por ferramentas/gerar_linhas.py e incluídas na app. */
class LineCatalog(private val read: () -> String) {
    private val mutex = Mutex()
    private var lines: List<LineInfo>? = null

    suspend fun all(): List<LineInfo> = mutex.withLock {
        lines ?: withContext(Dispatchers.IO) { parseLines(read()) }.also { lines = it }
    }
}
