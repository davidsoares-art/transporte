package app.transportes.lisboa.data

import kotlin.math.PI
import kotlin.math.asinh
import kotlin.math.atan
import kotlin.math.floor
import kotlin.math.sinh
import kotlin.math.tan

data class Bounds(val south: Double, val west: Double, val north: Double, val east: Double) {
    operator fun contains(p: LatLon) = p.lat in south..north && p.lon in west..east

    fun intersect(other: Bounds): Bounds? {
        val r = Bounds(
            maxOf(south, other.south), maxOf(west, other.west),
            minOf(north, other.north), minOf(east, other.east),
        )
        return r.takeIf { it.south < it.north && it.west < it.east }
    }
}

/** Área Metropolitana de Lisboa: ambas as margens do Tejo, de Mafra a Setúbal. */
val REGION = Bounds(south = 38.35, west = -9.55, north = 39.10, east = -8.60)

val LISBON = LatLon(38.7000, -9.1450)

/**
 * Operadores incluídos na app. [feeds] é o prefixo que o Transitous põe em cada identificador
 * ("Fergatus" está mesmo assim na lista deles) e [modes] os modos em que lá aparecem.
 */
enum class Operator(val label: String, val feeds: Set<String>, val modes: Set<String>) {
    CARRIS("Carris", setOf("pt-Carris"), setOf("BUS", "TRAM")),
    CARRIS_METROPOLITANA("Carris Metropolitana", setOf("pt-Carris-Metropolitana"), setOf("BUS")),
    METRO("Metro de Lisboa", setOf("pt-Metro-Lisboa"), setOf("SUBWAY")),
    // Não usar "RAIL": no Transitous inclui também o metro.
    CP(
        "CP", setOf("pt-Comboios-de-Portugal(CP)"),
        setOf("SUBURBAN", "REGIONAL_RAIL", "LONG_DISTANCE", "HIGHSPEED_RAIL", "NIGHT_RAIL"),
    ),
    FERTAGUS("Fertagus", setOf("pt-Fergatus", "pt-Fertagus"), setOf("REGIONAL_RAIL")),
    MTS("Metro Transportes do Sul", setOf("pt-Metro-Transportes-do-Sul"), setOf("TRAM")),
    TRANSTEJO("Transtejo Soflusa", setOf("pt-Transtejo-Soflusa"), setOf("FERRY")),
}

fun feedOf(id: String): String = id.substringBefore('_')

fun isIncludedFeed(id: String?): Boolean = id != null && Operator.entries.any { feedOf(id) in it.feeds }

/** Quadrado do mapa pedido de uma só vez, para reutilizar respostas em vez de repetir pedidos. */
data class Cell(val x: Int, val y: Int) {
    val bounds: Bounds
        get() = Bounds(south = latOf(y + 1), west = lonOf(x), north = latOf(y), east = lonOf(x + 1))

    companion object {
        private const val ZOOM = 13
        private const val SIZE = 1 shl ZOOM

        private fun lonOf(x: Int) = x.toDouble() / SIZE * 360 - 180
        private fun latOf(y: Int) = atan(sinh(PI * (1 - 2.0 * y / SIZE))) * 180 / PI
        private fun xOf(lon: Double) = floor((lon + 180) / 360 * SIZE).toInt()
        private fun yOf(lat: Double) = floor((1 - asinh(tan(lat * PI / 180)) / PI) / 2 * SIZE).toInt()

        fun covering(bounds: Bounds): List<Cell> {
            val b = bounds.intersect(REGION) ?: return emptyList()
            return (yOf(b.north)..yOf(b.south)).flatMap { y ->
                (xOf(b.west)..xOf(b.east)).map { x -> Cell(x, y) }
            }
        }
    }
}
