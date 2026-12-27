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
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject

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
    @SerialName("route")
    data class Route(val line: LineId) : SavedTarget {
        override val key: String get() = "route|${line.key}"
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
    /** Em milissegundos; zero no que foi guardado antes de haver sincronização. */
    val created: Long = 0,
    val updated: Long = 0,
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

/** Tudo o que se guarda e se sincroniza. */
data class SavedContents(
    val items: List<SavedItem> = emptyList(),
    /** Id e hora do que foi apagado, para não voltar a aparecer vindo de outro telemóvel. */
    val deleted: Map<String, Long> = emptyMap(),
    /** Tipos que esta versão não conhece, de uma versão mais nova: guardam-se sem lhes mexer. */
    val unknown: List<JsonElement> = emptyList(),
)

@Serializable
private data class SavedFile(
    val app: String = APP,
    val version: Int = 1,
    val items: List<JsonElement> = emptyList(),
    val deleted: Map<String, Long> = emptyMap(),
) {
    companion object {
        const val APP = "app.transportes.lisboa"
    }
}

private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

/** Falha com [SerializationException] se o texto não for um ficheiro de guardados. */
internal fun parseSaved(text: String): SavedContents {
    val file = json.decodeFromString<SavedFile>(text)
    if (file.app != SavedFile.APP || "items" !in json.parseToJsonElement(text).jsonObject) {
        throw SerializationException("Não é um ficheiro de guardados")
    }
    val unknown = mutableListOf<JsonElement>()
    val items = file.items.mapNotNull { element ->
        try {
            json.decodeFromJsonElement<SavedItem>(element)
        } catch (_: IllegalArgumentException) {
            unknown += element
            null
        }
    }
    return SavedContents(items, file.deleted, unknown)
}

internal fun SavedContents.toJson(): String =
    json.encodeToString(SavedFile(items = items.map { json.encodeToJsonElement(it) } + unknown, deleted = deleted))

/**
 * Junta o que há em dois telemóveis. De cada coisa fica a versão mais recente, e apagar conta como
 * uma alteração. Se a mesma coisa foi guardada nos dois, fica uma só, com as tags de ambas.
 */
internal fun merge(a: SavedContents, b: SavedContents): SavedContents {
    val deleted = (a.deleted.keys + b.deleted.keys)
        .associateWith { maxOf(a.deleted[it] ?: 0, b.deleted[it] ?: 0) }.toMutableMap()
    val newest = compareBy<SavedItem>({ it.updated }, { it.id }, { it.toString() })
    val items = (a.items + b.items).groupBy { it.id }.values.map { it.maxWith(newest) }
        .filter { (deleted[it.id] ?: -1) < it.updated }
        .groupBy { it.target.key }.values.map { same ->
            val kept = same.maxWith(newest)
            (same - kept).forEach { deleted[it.id] = it.updated }
            val others = (same - kept).sortedWith(newest).flatMap { it.tags }
            kept.copy(tags = others.fold(kept.tags) { tags, tag -> tags.plusTag(tag) })
        }
    items.forEach { deleted.remove(it.id) }
    return SavedContents(items.sortedByDescending { it.created }, deleted, (a.unknown + b.unknown).distinct())
}

/** O que a pessoa guardou, num ficheiro JSON no telemóvel. O mais recente fica primeiro. */
class SavedStore(private val file: File, private val now: () -> Long = System::currentTimeMillis) {
    private val mutex = Mutex()
    private var contents: SavedContents? = null

    private val _items = MutableStateFlow<List<SavedItem>>(emptyList())
    val items: StateFlow<List<SavedItem>> = _items.asStateFlow()

    suspend fun load() {
        mutex.withLock { read() }
    }

    /** Guarda [item] ou substitui o que tiver o mesmo id. */
    suspend fun save(item: SavedItem) = change { old ->
        val time = now()
        val exists = old.items.any { it.id == item.id }
        val changed = item.copy(updated = time, created = if (exists) item.created else time)
        old.copy(
            items = if (exists) old.items.map { if (it.id == item.id) changed else it } else listOf(changed) + old.items,
        )
    }

    suspend fun delete(id: String) = change { old ->
        old.copy(items = old.items.filterNot { it.id == id }, deleted = old.deleted + (id to now()))
    }

    /** Junta [remote] ao que está no telemóvel e devolve o resultado, para escrever de volta. */
    suspend fun mergeWith(remote: SavedContents): SavedContents = change { merge(it, remote) }

    private suspend fun change(edit: (SavedContents) -> SavedContents): SavedContents = mutex.withLock {
        val old = read()
        val new = edit(old)
        if (new != old) {
            withContext(Dispatchers.IO) {
                // Escreve ao lado e troca no fim: se a app morrer a meio, fica o ficheiro anterior.
                val temporary = File(file.path + ".tmp")
                temporary.writeText(new.toJson())
                if (!temporary.renameTo(file)) throw IOException("Não foi possível substituir $file")
            }
            contents = new
            _items.value = new.items
        }
        new
    }

    private suspend fun read(): SavedContents = contents ?: withContext(Dispatchers.IO) {
        if (!file.exists()) return@withContext SavedContents()
        try {
            parseSaved(file.readText())
        } catch (_: SerializationException) {
            // Ilegível: põe-se de lado em vez de o apagar com a próxima gravação.
            file.renameTo(File(file.path + ".ilegivel"))
            SavedContents()
        }
    }.also {
        contents = it
        _items.value = it.items
    }
}
