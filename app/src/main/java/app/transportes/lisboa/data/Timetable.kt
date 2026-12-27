package app.transportes.lisboa.data

import java.io.File
import java.io.IOException
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

private val ZONE = ZoneId.of("Europe/Lisbon")

/** Uma partida depois da meia-noite ainda é do dia anterior, como nos horários afixados. */
private const val DAY_START_HOUR = 3L

fun serviceDay(time: Instant): LocalDate = time.atZone(ZONE).minusHours(DAY_START_HOUR).toLocalDate()

fun startOfService(day: LocalDate): Instant = day.atStartOfDay(ZONE).plusHours(DAY_START_HOUR).toInstant()

@Serializable
data class TimetableEntry(val time: Long, val headsign: String)

/** O horário previsto de uma carreira numa paragem, durante [DAYS] dias a partir de [firstDay]. */
@Serializable
data class Timetable(val fetched: Long, val firstDay: String, val entries: List<TimetableEntry>) {
    val days: List<LocalDate> get() = LocalDate.parse(firstDay).let { first -> List(DAYS) { first.plusDays(it.toLong()) } }

    fun on(day: LocalDate): List<TimetableEntry> =
        entries.filter { serviceDay(Instant.ofEpochSecond(it.time)) == day }

    fun olderThan(age: Duration, now: Instant = Instant.now()): Boolean =
        Instant.ofEpochSecond(fetched).plus(age) < now

    /** As próximas partidas segundo o horário, para quando não há internet. */
    fun upcoming(ref: LineRef, now: Instant = Instant.now()): List<Departure> =
        entries.filter { it.time >= now.epochSecond }.map {
            val time = Instant.ofEpochSecond(it.time)
            Departure(
                line = ref.line, headsign = it.headsign, time = time, scheduledTime = time, realTime = false,
                cancelled = false, mode = ref.mode, color = ref.color, textColor = null, track = null,
                tripId = null, feed = ref.feed, direction = ref.direction,
            )
        }

    companion object {
        const val DAYS = 7
    }
}

fun timetableOf(ref: LineRef, departures: List<Departure>, firstDay: LocalDate, now: Instant = Instant.now()) = Timetable(
    fetched = now.epochSecond,
    firstDay = firstDay.toString(),
    entries = departures.filter(ref::matches).map { TimetableEntry(it.scheduledTime.epochSecond, it.headsign) }
        .distinct().sortedBy { it.time },
)

/** Horários das carreiras guardadas, um ficheiro por carreira, para consultar sem internet. */
class TimetableStore(private val folder: File) {
    private val json = Json { ignoreUnknownKeys = true }

    private fun file(key: String) = File(folder, UUID.nameUUIDFromBytes(key.toByteArray()).toString() + ".json")

    suspend fun get(key: String): Timetable? = withContext(Dispatchers.IO) {
        try {
            json.decodeFromString<Timetable>(file(key).readText())
        } catch (_: IOException) {
            null
        } catch (_: SerializationException) {
            null
        }
    }

    suspend fun put(key: String, timetable: Timetable) = withContext(Dispatchers.IO) {
        folder.mkdirs()
        val temporary = File.createTempFile("horario", ".tmp", folder)
        temporary.writeText(json.encodeToString(timetable))
        if (!temporary.renameTo(file(key))) throw IOException("Não foi possível guardar o horário")
    }

    /** Apaga os horários do que já não está guardado. */
    suspend fun keepOnly(keys: Collection<String>) = withContext(Dispatchers.IO) {
        val wanted = keys.map { file(it).name }.toSet()
        folder.listFiles().orEmpty().filter { it.name !in wanted }.forEach { it.delete() }
    }
}
