package app.transportes.lisboa

import app.transportes.lisboa.data.LatLon
import app.transportes.lisboa.data.LineRef
import app.transportes.lisboa.data.Place
import app.transportes.lisboa.data.SavedItem
import app.transportes.lisboa.data.SavedStore
import app.transportes.lisboa.data.SavedTarget
import app.transportes.lisboa.data.Stop
import app.transportes.lisboa.data.TransitMode
import app.transportes.lisboa.data.allTags
import app.transportes.lisboa.data.parseDepartures
import app.transportes.lisboa.data.parsePlan
import app.transportes.lisboa.data.plusTag
import app.transportes.lisboa.data.rides
import app.transportes.lisboa.data.uses
import app.transportes.lisboa.data.withTags
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SavedTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun resource(name: String) = javaClass.classLoader!!.getResource(name)!!.readText()
    private fun plan() = parsePlan(resource("plan.json"), "Casa", "Trabalho")

    private val stop = Stop("pt-Carris_1203", "Marquês Pombal", LatLon(38.7, -9.1), "1203", setOf(TransitMode.BUS))
    private val home = Place("Casa", LatLon(38.67, -9.16))
    private val work = Place("Oriente", LatLon(38.76, -9.09), stopId = "pt-Metro-Lisboa_OR", mode = TransitMode.SUBWAY)
    private val line = LineRef("pt-Carris", "746", TransitMode.BUS, "Damaia", "0", "FF0000", stop)

    private fun item(name: String, vararg tags: String) = SavedItem(name, tags.toList(), SavedTarget.StopPoint(stop))

    @Test
    fun `o que se guarda volta igual depois de reabrir`() = runBlocking {
        val file = File(folder.root, "guardados.json")
        val trip = SavedItem("Ir trabalhar", listOf("trabalho"), SavedTarget.Trip(home, work, plan().itineraries[1].rides))
        val bus = SavedItem("746", listOf("trabalho", "chuva"), SavedTarget.Line(line))
        SavedStore(file).apply { save(trip); save(bus); save(item("Paragem")) }

        val reopened = SavedStore(file).apply { load() }
        assertEquals(listOf("Paragem", "746", "Ir trabalhar"), reopened.items.value.map { it.name })
        assertEquals(trip, reopened.items.value[2].copy(created = 0, updated = 0))
        assertEquals(bus, reopened.items.value[1].copy(created = 0, updated = 0))

        reopened.save(bus.copy(name = "Autocarro"))
        reopened.delete(trip.id)
        assertEquals(listOf("Paragem", "Autocarro"), SavedStore(file).apply { load() }.items.value.map { it.name })
    }

    @Test
    fun `guardar antes de carregar nao perde o que la estava`() = runBlocking {
        val file = File(folder.root, "guardados.json")
        SavedStore(file).save(item("Antigo"))
        val store = SavedStore(file).apply { save(item("Novo")) }
        assertEquals(listOf("Novo", "Antigo"), store.items.value.map { it.name })
    }

    @Test
    fun `ficheiro ilegivel fica de lado`() = runBlocking {
        val file = File(folder.root, "guardados.json").apply { writeText("{estragado") }
        SavedStore(file).save(item("Novo"))
        assertEquals("{estragado", File(folder.root, "guardados.json.ilegivel").readText())
        assertTrue("Novo" in file.readText())
    }

    @Test
    fun `tags sem repeticoes e filtro por varias`() {
        assertEquals(listOf("Trabalho"), listOf("Trabalho").plusTag(" #trabalho ").plusTag("  "))
        val items = listOf(item("A", "trabalho", "chuva"), item("B", "Trabalho"), item("C"))
        assertEquals(listOf("chuva", "trabalho"), items.allTags())
        assertEquals(listOf("A", "B", "C"), items.withTags(emptySet()).map { it.name })
        assertEquals(listOf("A", "B"), items.withTags(setOf("trabalho")).map { it.name })
        assertEquals(listOf("A"), items.withTags(setOf("trabalho", "chuva")).map { it.name })
    }

    @Test
    fun `reconhece o mesmo trajeto e a mesma carreira`() {
        val (first, second) = plan().itineraries
        assertTrue(second.uses(second.rides))
        assertFalse(first.uses(second.rides))
        assertNotNull(second.legs.first { it.mode != null }.lineRef())

        val departures = parseDepartures(resource("stoptimes.json"))
        val ref = departures[1].lineAt(stop)
        assertEquals("pt-Carris", ref.feed)
        // O outro 708 do exemplo vai no sentido contrário.
        assertEquals(listOf("Sacavém (Urb. Real Forte)"), departures.filter(ref::matches).map { it.headsign })
        // Viagem mais curta no mesmo sentido: conta no autocarro, não no comboio.
        val short = departures[1].copy(headsign = "Outro sítio")
        assertTrue(ref.matches(short))
        assertFalse(ref.copy(mode = TransitMode.RAIL).matches(short.copy(mode = TransitMode.RAIL)))
        assertFalse(ref.matches(short.copy(direction = "9")))
    }
}
