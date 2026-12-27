package app.transportes.lisboa.data

import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** Uma linha usada num trajeto; serve para reconhecer o mesmo trajeto a outra hora. */
@Serializable
data class Ride(val mode: TransitMode, val line: String, val color: String? = null) {
    fun sameLine(other: Ride) = mode == other.mode && line == other.line
}

val Itinerary.rides: List<Ride>
    get() = legs.mapNotNull { leg -> leg.mode?.let { Ride(it, leg.line, leg.color) } }

fun Itinerary.uses(rides: List<Ride>): Boolean {
    val own = this.rides
    return own.size == rides.size && own.zip(rides).all { (a, b) -> a.sameLine(b) }
}

/**
 * Uma carreira, num sentido, vista de uma paragem. Guarda-se o nome e não o identificador do
 * percurso, porque os operadores mudam esses identificadores quando publicam horários novos.
 */
@Serializable
data class LineRef(
    val feed: String,
    val line: String,
    val mode: TransitMode,
    val headsign: String,
    val direction: String? = null,
    val color: String? = null,
    val stop: Stop,
) {
    fun matches(departure: Departure): Boolean =
        feed == departure.feed && mode == departure.mode && line == departure.line &&
            // Uma viagem mais curta tem outro destino mas o mesmo sentido. Nos comboios não chega:
            // linhas com o mesmo nome e sentido podem ir para sítios diferentes.
            (headsign == departure.headsign ||
                (mode != TransitMode.RAIL && direction != null && direction == departure.direction))
}

@Serializable
sealed interface SavedTarget {
    /** Igual para duas coisas que a pessoa vê como a mesma. */
    val key: String

    /** Sem [rides], é só a ligação entre os dois sítios; com elas, um trajeto em concreto. */
    @Serializable
    @SerialName("trip")
    data class Trip(val from: Place, val to: Place, val rides: List<Ride> = emptyList()) : SavedTarget {
        override val key: String
            get() = "trip|${from.key}|${to.key}|" + rides.joinToString(",") { "${it.mode}:${it.line}" }
    }

    @Serializable
    @SerialName("line")
    data class Line(val ref: LineRef) : SavedTarget {
        override val key: String
            get() = "line|${ref.feed}|${ref.mode}|${ref.line}|${ref.headsign}|${ref.stop.id}"
    }

    @Serializable
    @SerialName("stop")
    data class StopPoint(val stop: Stop) : SavedTarget {
        override val key: String get() = "stop|${stop.id}"
    }
}

private val Place.key: String
    get() = if (isMe) "me" else stopId ?: "${position.lat},${position.lon}"

@Serializable
data class SavedItem(
    val name: String,
    val tags: List<String>,
    val target: SavedTarget,
    val id: String = UUID.randomUUID().toString(),
)

/** Junta uma tag sem repetir outra que só mude nas maiúsculas. */
fun List<String>.plusTag(text: String): List<String> {
    val tag = text.trim().replace(Regex("\\s+"), " ").removePrefix("#")
    return if (tag.isEmpty() || any { it.equals(tag, ignoreCase = true) }) this else this + tag
}

fun List<SavedItem>.allTags(): List<String> =
    flatMap { it.tags }.distinctBy { it.lowercase() }.sortedBy { it.lowercase() }

/** Só o que tem todas as [tags] escolhidas. */
fun List<SavedItem>.withTags(tags: Set<String>): List<SavedItem> =
    filter { item -> tags.all { tag -> item.tags.any { it.equals(tag, ignoreCase = true) } } }

@Serializable
private data class SavedFile(val version: Int = 1, val items: List<SavedItem> = emptyList())

/** O que a pessoa guardou, num ficheiro JSON no telemóvel. O mais recente fica primeiro. */
class SavedStore(private val file: File) {
    private val json = Json { ignoreUnknownKeys = true }
    private val mutex = Mutex()
    private var loaded = false

    private val _items = MutableStateFlow<List<SavedItem>>(emptyList())
    val items: StateFlow<List<SavedItem>> = _items.asStateFlow()

    suspend fun load() = mutex.withLock { loadOnce() }

    /** Guarda [item] ou substitui o que tiver o mesmo id. */
    suspend fun save(item: SavedItem) = change { items ->
        if (items.any { it.id == item.id }) items.map { if (it.id == item.id) item else it } else listOf(item) + items
    }

    suspend fun delete(id: String) = change { items -> items.filterNot { it.id == id } }

    private suspend fun change(edit: (List<SavedItem>) -> List<SavedItem>) = mutex.withLock {
        loadOnce()
        val items = edit(_items.value)
        withContext(Dispatchers.IO) {
            // Escreve ao lado e troca no fim: se a app morrer a meio, fica o ficheiro anterior.
            val temporary = File(file.path + ".tmp")
            temporary.writeText(json.encodeToString(SavedFile(items = items)))
            if (!temporary.renameTo(file)) throw IOException("Não foi possível substituir $file")
        }
        _items.value = items
    }

    private suspend fun loadOnce() {
        if (loaded) return
        _items.value = withContext(Dispatchers.IO) {
            if (!file.exists()) return@withContext emptyList()
            try {
                json.decodeFromString<SavedFile>(file.readText()).items
            } catch (_: SerializationException) {
                // Ilegível: põe-se de lado em vez de o apagar com a próxima gravação.
                file.renameTo(File(file.path + ".ilegivel"))
                emptyList()
            }
        }
        loaded = true
    }
}
