package app.transportes.lisboa

import app.transportes.lisboa.data.Bounds
import app.transportes.lisboa.data.Cell
import app.transportes.lisboa.data.LISBON
import app.transportes.lisboa.data.LatLon
import app.transportes.lisboa.data.REGION
import app.transportes.lisboa.data.TransitMode
import app.transportes.lisboa.data.decodePolyline
import app.transportes.lisboa.data.isIncludedFeed
import app.transportes.lisboa.data.parseDepartures
import app.transportes.lisboa.data.parsePlaces
import app.transportes.lisboa.data.parsePlan
import app.transportes.lisboa.data.parseStops
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TransitousParsingTest {
    private fun resource(name: String) = javaClass.classLoader!!.getResource(name)!!.readText()

    @Test
    fun `polyline com exemplo de referencia`() {
        // Exemplo da documentação do formato, com 5 casas decimais.
        val points = decodePolyline("_p~iF~ps|U_ulLnnqC_mqNvxq`@", 5)
        assertEquals(listOf(LatLon(38.5, -120.2), LatLon(40.7, -120.95), LatLon(43.252, -126.453)), points)
        assertTrue(decodePolyline("", 6).isEmpty())
    }

    @Test
    fun `plano real de Almada ao Oriente`() {
        val page = parsePlan(resource("plan.json"), "Casa", "Trabalho")
        assertEquals(2, page.itineraries.size)
        assertEquals("LATER|2", page.nextCursor)

        val viaFerry = page.itineraries[1]
        assertEquals(
            listOf(TransitMode.TRAM, TransitMode.FERRY, TransitMode.SUBWAY, TransitMode.SUBWAY),
            viaFerry.legs.mapNotNull { it.mode },
        )
        assertEquals(listOf("Verde", "Vermelha"), viaFerry.legs.filter { it.mode == TransitMode.SUBWAY }.map { it.line })
        assertEquals("Casa", viaFerry.legs.first().from.name)
        assertEquals("Trabalho", viaFerry.legs.last().to.name)
        assertTrue(viaFerry.legs.all { it.path.size >= 2 })
        assertTrue(viaFerry.legs.flatMap { it.path }.all { it in REGION })
        assertFalse(viaFerry.legs.any { it.mode == null && it.durationMinutes == 0L })
    }

    @Test
    fun `trajetos com operadores fora da lista sao retirados`() {
        val body = resource("plan.json").replace("pt-Transtejo-Soflusa_", "pt-Barreiro_")
        assertEquals(1, parsePlan(body, "A", "B").itineraries.size)
        assertTrue(isIncludedFeed("pt-Carris_123"))
        assertFalse(isIncludedFeed("pt-CarrisX_123"))
        assertFalse(isIncludedFeed(null))
    }

    @Test
    fun `partidas reais`() {
        val departures = parseDepartures(resource("stoptimes.json"))
        assertEquals(listOf("2727", "708", "708"), departures.map { it.line })
        assertTrue(departures[0].realTime)
        assertFalse(departures[0].cancelled)
        assertEquals("Estação do Oriente", departures[0].headsign)
    }

    @Test
    fun `cais da mesma estacao juntam-se e a BlaBlaCar sozinha sai`() {
        val stops = parseStops(
            """[
            {"name":"Baixa / Chiado","stopId":"pt-Metro-Lisboa_BC1","parentId":"pt-Metro-Lisboa_BC","lat":38.71,"lon":-9.13,"modes":["SUBWAY"]},
            {"name":"Baixa / Chiado","stopId":"pt-Metro-Lisboa_BC2","parentId":"pt-Metro-Lisboa_BC","lat":38.71,"lon":-9.13,"modes":["SUBWAY"]},
            {"name":"Lisboa Oriente","stopId":"eu-blablacar-bus_ALE","lat":38.76,"lon":-9.10,"modes":["COACH","SUBURBAN"]},
            {"name":"Expresso","stopId":"eu-blablacar-bus_X","lat":38.76,"lon":-9.10,"modes":["COACH"]},
            {"name":"Barreiro","stopId":"pt-Barreiro_1","lat":38.66,"lon":-9.07,"modes":["BUS"]}
            ]""",
        )
        assertEquals(listOf("pt-Metro-Lisboa_BC", "eu-blablacar-bus_ALE"), stops.map { it.id })
        assertEquals(TransitMode.RAIL, stops[1].mainMode)
    }

    @Test
    fun `pesquisa mostra a zona e ignora sitios fora da regiao`() {
        val places = parsePlaces(
            """[
            {"type":"ADDRESS","name":"Praça do Comércio","id":"","lat":38.708,"lon":-9.137,"areas":[{"name":"Lisboa","unique":false,"default":false},{"name":"Santa Maria Maior","unique":true,"default":true}]},
            {"type":"PLACE","name":"Praça do Comércio","id":"way/1","lat":41.55,"lon":-8.42,"areas":[]},
            {"type":"STOP","name":"Oriente","id":"pt-Metro-Lisboa_OR","lat":38.76,"lon":-9.09,"areas":[],"modes":["SUBWAY"]}
            ]""",
        )
        assertEquals(listOf("Praça do Comércio", "Oriente"), places.map { it.name })
        assertEquals("Santa Maria Maior", places[0].detail)
        assertNull(places[0].stopId)
        assertEquals("pt-Metro-Lisboa_OR", places[1].stopId)
    }

    @Test
    fun `quadrados cobrem a zona visivel e nada fora da regiao`() {
        val visible = Bounds(LISBON.lat - 0.01, LISBON.lon - 0.01, LISBON.lat + 0.01, LISBON.lon + 0.01)
        val cells = Cell.covering(visible)
        assertTrue(cells.size in 1..4)
        assertTrue(cells.any { LISBON in it.bounds })
        assertTrue(cells.minOf { it.bounds.south } <= visible.south && cells.maxOf { it.bounds.north } >= visible.north)
        assertTrue(cells.minOf { it.bounds.west } <= visible.west && cells.maxOf { it.bounds.east } >= visible.east)
        assertTrue(Cell.covering(Bounds(41.0, -8.7, 41.2, -8.5)).isEmpty())
    }
}
