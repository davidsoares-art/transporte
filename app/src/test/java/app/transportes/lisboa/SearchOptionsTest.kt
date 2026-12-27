package app.transportes.lisboa

import app.transportes.lisboa.data.Itinerary
import app.transportes.lisboa.data.LatLon
import app.transportes.lisboa.data.Leg
import app.transportes.lisboa.data.LegStop
import app.transportes.lisboa.data.Operator
import app.transportes.lisboa.data.Place
import app.transportes.lisboa.data.PlanPage
import app.transportes.lisboa.data.PlanRequest
import app.transportes.lisboa.data.SearchOptions
import app.transportes.lisboa.data.TripSearch
import app.transportes.lisboa.data.TripTime
import app.transportes.lisboa.data.itineraryOrder
import app.transportes.lisboa.data.parsePlan
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchOptionsTest {
    private val body = javaClass.classLoader!!.getResource("plan-alternatives.json")!!.readText()
    private val nine = TripTime(Instant.parse("2026-12-28T09:00:00Z"), false)
    private val place = Place("X", LatLon(38.7, -9.1))

    private fun parse(options: SearchOptions, time: TripTime = nine) = parsePlan(body, "Casa", "Fim", time, options)

    /** A pé durante [minutes], mais [wait] minutos parado até chegar. */
    private fun walk(minutes: Long, start: Long = 0, wait: Long = 0): Itinerary {
        val a = nine.instant!!.plusSeconds(start * 60)
        val stop = LegStop("X", LatLon(38.7, -9.1), null)
        val end = a.plusSeconds(minutes * 60)
        return Itinerary(
            a, end.plusSeconds(wait * 60), 0,
            listOf(Leg(null, stop, stop, a, end, "", null, null, null, null, false, false, emptyList(), emptyList(), null, null, null)),
        )
    }

    @Test
    fun `sem escolha entram todos os operadores da app e mais nenhum`() {
        val all = SearchOptions()
        assertTrue(Operator.entries.all { op -> op.feeds.all(all::allows) })
        assertFalse(all.allows("pt-Barreiro"))
        assertFalse(all.allows(null))
        assertFalse(all.sharesModes)
    }

    @Test
    fun `Carris e Carris Metropolitana distinguem-se`() {
        val options = SearchOptions(setOf(Operator.CARRIS_METROPOLITANA))
        assertTrue(options.allows("pt-Carris-Metropolitana"))
        assertFalse(options.allows("pt-Carris"))
        assertTrue(options.sharesModes)
        assertFalse(SearchOptions(setOf(Operator.METRO, Operator.TRANSTEJO)).sharesModes)
    }

    @Test
    fun `sem filtro o trajeto fica como veio`() {
        val trip = parse(SearchOptions()).itineraries.single()
        assertEquals(listOf("3012", "Fertagus", "746"), trip.legs.filter { it.mode != null }.map { it.line })
    }

    @Test
    fun `sem a Carris o ultimo autocarro passa a metro`() {
        val trip = parse(SearchOptions(setOf(Operator.CARRIS_METROPOLITANA, Operator.FERTAGUS, Operator.METRO)))
            .itineraries.single()
        val rides = trip.legs.filter { it.mode != null }
        assertEquals(listOf("3012", "Fertagus", "Azul"), rides.map { it.line })
        // A alternativa que chega mais cedo, com os seus próprios troços a pé.
        assertEquals(Instant.parse("2026-12-28T09:51:00Z"), trip.end)
        assertEquals("Fim", trip.legs.last().to.name)
        assertEquals(listOf(true, false, true, false, true, false, true), trip.legs.map { it.mode == null })
        assertTrue(trip.legs.zipWithNext().all { (a, b) -> a.end <= b.start })
    }

    @Test
    fun `sem alternativa possivel o trajeto sai`() {
        assertTrue(parse(SearchOptions(setOf(Operator.CARRIS_METROPOLITANA, Operator.FERTAGUS))).itineraries.isEmpty())
        // Todas as alternativas ao primeiro autocarro são da Carris Metropolitana.
        assertTrue(parse(SearchOptions(setOf(Operator.CARRIS, Operator.FERTAGUS))).itineraries.isEmpty())
    }

    @Test
    fun `com hora de chegada a alternativa nao pode chegar depois`() {
        val options = SearchOptions(setOf(Operator.CARRIS_METROPOLITANA, Operator.FERTAGUS, Operator.METRO))
        fun arriveBy(time: String) = parse(options, TripTime(Instant.parse(time), true)).itineraries.size
        assertEquals(0, arriveBy("2026-12-28T09:50:00Z"))
        assertEquals(1, arriveBy("2026-12-28T09:51:00Z"))
    }

    @Test
    fun `andar menos ordena pelos minutos a pe`() {
        val list = listOf(walk(12), walk(5, start = 30), walk(5, start = 10))
        val sorted = list.sortedWith(itineraryOrder(nine, SearchOptions(lessWalking = true)))
        assertEquals(listOf(list[2], list[1], list[0]), sorted)
        assertEquals(listOf(list[0], list[2], list[1]), list.sortedWith(itineraryOrder(nine, SearchOptions())))
    }

    @Test
    fun `andar menos nao troca um minuto a pe por horas de viagem`() {
        val order = itineraryOrder(nine, SearchOptions(lessWalking = true))
        val usual = walk(10, wait = 41)
        assertTrue(order.compare(usual, walk(9, wait = 310)) < 0)
        assertTrue(order.compare(usual, walk(9, start = 90, wait = 35)) < 0)
        assertTrue(order.compare(usual, walk(6, start = 20, wait = 55)) > 0)
    }

    @Test
    fun `andar menos tenta primeiro paragens perto e depois a pesquisa normal`() = runBlocking {
        val limits = mutableListOf<Int?>()
        val search = TripSearch {
            limits += it.walkLimitSeconds
            PlanPage(if (it.walkLimitSeconds == null) listOf(walk(9)) else emptyList(), emptyList(), "P", "N")
        }
        assertEquals(1, search.first(place, place, nine, SearchOptions(lessWalking = true)).itineraries.size)
        assertEquals(listOf(300, null), limits)
    }

    @Test
    fun `procura nas paginas seguintes sem perder o cursor do outro lado`() = runBlocking {
        val requests = mutableListOf<PlanRequest>()
        val search = TripSearch {
            requests += it
            val n = requests.size
            PlanPage(if (n == 3) listOf(walk(9)) else emptyList(), emptyList(), "P$n", "N$n")
        }
        val page = search.first(place, place, nine, SearchOptions(setOf(Operator.CARRIS_METROPOLITANA)))
        assertEquals(listOf(null, "N1", "N2"), requests.map { it.cursor })
        assertEquals("P1" to "N3", page.previousCursor to page.nextCursor)

        requests.clear()
        search.first(place, place, nine, SearchOptions(setOf(Operator.METRO)))
        assertEquals(1, requests.size)
    }
}
