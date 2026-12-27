package app.transportes.lisboa.data

/** Descodifica o formato "encoded polyline"; o MOTIS usa 6 ou 7 casas decimais. */
fun decodePolyline(encoded: String, precision: Int): List<LatLon> {
    var factor = 1.0
    repeat(precision) { factor *= 10 }
    val result = ArrayList<LatLon>()
    var index = 0
    var lat = 0L
    var lon = 0L

    fun next(): Long {
        var value = 0L
        var shift = 0
        while (index < encoded.length) {
            val chunk = encoded[index++].code - 63
            value = value or ((chunk and 0x1f).toLong() shl shift)
            shift += 5
            if (chunk < 0x20) break
        }
        return if (value and 1L != 0L) (value shr 1).inv() else value shr 1
    }

    while (index < encoded.length) {
        lat += next()
        lon += next()
        result += LatLon(lat / factor, lon / factor)
    }
    return result
}
