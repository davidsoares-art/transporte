package app.transportes.lisboa

import app.transportes.lisboa.data.LatLon
import app.transportes.lisboa.data.Operator
import app.transportes.lisboa.data.SavedContents
import app.transportes.lisboa.data.SavedItem
import app.transportes.lisboa.data.SavedStore
import app.transportes.lisboa.data.SavedTarget
import app.transportes.lisboa.data.Stop
import app.transportes.lisboa.data.TransitMode
import app.transportes.lisboa.data.findStops
import app.transportes.lisboa.data.merge
import app.transportes.lisboa.data.parseDepartures
import app.transportes.lisboa.data.parseLines
import app.transportes.lisboa.data.parseSaved
import app.transportes.lisboa.data.search
import app.transportes.lisboa.data.serviceDay
import app.transportes.lisboa.data.startOfService
import app.transportes.lisboa.data.stopsOf
import app.transportes.lisboa.data.timetableOf
import app.transportes.lisboa.data.toJson
import app.transportes.lisboa.data.towards
import java.io.File
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.SerializationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LinesAndSyncTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val lines = parseLines(File("src/main/assets/linhas.json").readText())

    @Test
    fun `procurar linhas pelo nome, pelas pontas e sem acentos`() {
        assertEquals("758", lines.search("758").first().id.name)
        assertEquals(TransitMode.SUBWAY, lines.search("azul").first().id.mode)
        assertTrue(lines.search("sintra rossio").any { it.id.feed.startsWith("pt-Comboios") })
        assertTrue(lines.search("MARQUES").isNotEmpty())
        assertTrue(lines.search("").none { it.id.mode == TransitMode.BUS })
        assertTrue(lines.search("zzzz").isEmpty())
        assertEquals("sem linhas repetidas", lines.size, lines.map { it.id.key }.toSet().size)
    }

    @Test
    fun `carreiras e paragens da Carris`() {
        val carris = lines.search("", Operator.CARRIS)
        assertTrue(carris.size > 90 && carris.all { it.id.feed == "pt-Carris" })
        assertEquals(listOf("758"), lines.search("758", Operator.CARRIS).map { it.id.name })
        val stops = stopsOf(lines)
        val marques = LatLon(38.7259, -9.1492)
        val stop = stops.findStops("1203", Operator.CARRIS, marques).first()
        assertEquals("pt-Carris_1203", stop.stop.id)
        assertTrue("746" in stop.lines)
        val near = stops.findStops("", Operator.CARRIS, marques)
        assertEquals("pt-Carris_1203", near.first().stop.id)
        assertTrue(near.all { Operator.CARRIS in it.operators })
        assertTrue(stops.findStops("marques pombal", null, marques).size > 3)
        assertEquals(stops.size, stops.map { it.stop.id }.toSet().size)
    }

    @Test
    fun `sentido certo numa estacao com partidas para os dois lados`() {
        val azul = lines.search("azul").first()
        val path = azul.paths.first { it.destination == "Reboleira" }
        val stop = path.stops.first { it.name.startsWith("Marqu") }
        val sample = parseDepartures(javaClass.classLoader!!.getResource("stoptimes.json")!!.readText())[1]
        fun to(headsign: String, direction: String) =
            sample.copy(mode = TransitMode.SUBWAY, line = "Azul", headsign = headsign, direction = direction)
        val departures = listOf(to("Santa Apolónia", "0"), to("Pontinha", "1"), to("Reboleira", "1"))
        assertEquals("Reboleira", departures.towards(path, stop)?.headsign)
        assertNull(departures.take(1).towards(path, stop))
        // No autocarro o destino pode não ser o nome de uma paragem.
        val bus = listOf(sample.copy(headsign = "Centro"))
        assertEquals("Centro", bus.towards(path, stop)?.headsign)
    }

    @Test
    fun `partidas depois da meia-noite contam no dia anterior`() {
        val day = LocalDate.of(2026, 12, 28)
        val sample = parseDepartures(javaClass.classLoader!!.getResource("stoptimes.json")!!.readText())[1]
        val times = listOf("2026-12-28T06:00:00Z", "2026-12-29T00:30:00Z", "2026-12-29T06:00:00Z").map(Instant::parse)
        val departures = times.map { sample.copy(scheduledTime = it) }
        val ref = sample.lineAt(stop("A"))
        val timetable = timetableOf(ref, departures + sample.copy(line = "X"), day)
        assertEquals(times.take(2).map { it.epochSecond }, timetable.on(day).map { it.time })
        assertEquals(times.takeLast(2), timetable.upcoming(ref, times[1]).map { it.time })
        assertEquals(day, serviceDay(startOfService(day)))
        assertEquals(day.minusDays(1), serviceDay(startOfService(day).minusSeconds(1)))
    }

    private fun stop(id: String) = Stop("pt-Carris_$id", id, LatLon(38.7, -9.1), null, setOf(TransitMode.BUS))
    private fun item(id: String, updated: Long, vararg tags: String, place: String = id) =
        SavedItem(id, tags.toList(), SavedTarget.StopPoint(stop(place)), id, updated, updated)

    @Test
    fun `dois telemoveis ficam iguais`() {
        val a = SavedContents(listOf(item("casa", 5, "x"), item("velho", 1)), mapOf("apagado" to 9))
        val b = SavedContents(listOf(item("casa", 7, "y"), item("apagado", 3), item("novo", 8)), mapOf("velho" to 2))
        val merged = merge(a, b)
        assertEquals(merged, merge(b, a))
        assertEquals(merged, merge(merged, b))
        assertEquals(listOf("novo", "casa"), merged.items.map { it.id })
        assertEquals(listOf("y"), merged.items[1].tags)
        // Mudar depois de apagado noutro lado traz de volta.
        assertEquals(1, merge(SavedContents(listOf(item("v", 3))), SavedContents(deleted = mapOf("v" to 2))).items.size)
    }

    @Test
    fun `a mesma paragem guardada nos dois telemoveis junta as tags`() {
        val a = SavedContents(listOf(item("a", 1, "casa", place = "P")))
        val b = SavedContents(listOf(item("b", 2, "trabalho", place = "P")))
        val merged = merge(a, b)
        assertEquals(merged, merge(b, a))
        assertEquals(merged, merge(merged, a))
        assertEquals(listOf("trabalho", "casa"), merged.items.single().tags)
    }

    @Test
    fun `ficheiros alheios sao recusados e tipos novos conservados`() {
        assertThrows(SerializationException::class.java) { parseSaved("""{"fotos":[]}""") }
        assertThrows(SerializationException::class.java) { parseSaved("""{"app":"outra","items":[]}""") }
        assertThrows(SerializationException::class.java) { parseSaved("[1]") }
        val future = """{"items":[{"name":"X","tags":[],"id":"1","target":{"type":"bicicleta","a":1}}]}"""
        val contents = parseSaved(future)
        assertTrue(contents.items.isEmpty())
        assertTrue("bicicleta" in merge(contents, SavedContents(listOf(item("a", 1)))).toJson())
    }

    @Test
    fun `apagar num telemovel apaga no outro`() = runBlocking {
        var time = 100L
        val one = SavedStore(File(folder.root, "1")) { time++ }
        val two = SavedStore(File(folder.root, "2")) { time++ }
        one.save(SavedItem("Casa", listOf("x"), SavedTarget.StopPoint(stop("A"))))
        two.mergeWith(parseSaved(one.mergeWith(SavedContents()).toJson()))
        assertEquals(one.items.value, two.items.value)
        two.delete(two.items.value.single().id)
        one.mergeWith(parseSaved(two.mergeWith(SavedContents()).toJson()))
        assertTrue(one.items.value.isEmpty())
    }
}
