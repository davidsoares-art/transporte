package app.transportes.lisboa.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DirectionsBoat
import androidx.compose.material.icons.filled.DirectionsBus
import androidx.compose.material.icons.filled.DirectionsSubway
import androidx.compose.material.icons.filled.Train
import androidx.compose.material.icons.filled.Tram
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import app.transportes.lisboa.R
import app.transportes.lisboa.data.TransitMode

private val Light = lightColorScheme(
    primary = Color(0xFF0B5D8A),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFCDE6F7),
    onPrimaryContainer = Color(0xFF00324E),
    secondaryContainer = Color(0xFFDCE8F0),
    onSecondaryContainer = Color(0xFF1B2F3B),
    surface = Color(0xFFFCFDFE),
    background = Color(0xFFFCFDFE),
)

private val Dark = darkColorScheme(
    primary = Color(0xFF8CCBF2),
    onPrimary = Color(0xFF00344F),
    primaryContainer = Color(0xFF0B4A6E),
    onPrimaryContainer = Color(0xFFCDE6F7),
)

@Composable
fun TransportesTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, content = content)
}

/** Cor do modo no mapa e nas listas, em "#rrggbb" para servir também ao MapLibre. */
val TransitMode.hex: String
    get() = when (this) {
        TransitMode.BUS -> "#B25E00"
        TransitMode.TRAM -> "#6A3FA0"
        TransitMode.SUBWAY -> "#C2185B"
        TransitMode.RAIL -> "#2E7D32"
        TransitMode.FERRY -> "#00798C"
    }

val TransitMode.color: Color get() = Color(android.graphics.Color.parseColor(hex))

val TransitMode.icon: ImageVector
    get() = when (this) {
        TransitMode.BUS -> Icons.Filled.DirectionsBus
        TransitMode.TRAM -> Icons.Filled.Tram
        TransitMode.SUBWAY -> Icons.Filled.DirectionsSubway
        TransitMode.RAIL -> Icons.Filled.Train
        TransitMode.FERRY -> Icons.Filled.DirectionsBoat
    }

val TransitMode.label: Int
    get() = when (this) {
        TransitMode.BUS -> R.string.mode_bus
        TransitMode.TRAM -> R.string.mode_tram
        TransitMode.SUBWAY -> R.string.mode_subway
        TransitMode.RAIL -> R.string.mode_rail
        TransitMode.FERRY -> R.string.mode_ferry
    }

/** Cor GTFS ("c61d23") validada, ou a do modo se faltar ou for quase branca e não se vir no mapa. */
fun lineHex(gtfs: String?, mode: TransitMode): String {
    val value = gtfs?.removePrefix("#")?.takeIf { it.matches(Regex("[0-9a-fA-F]{6}")) } ?: return mode.hex
    val (r, g, b) = value.chunked(2).map { it.toInt(16) }
    return if (minOf(r, g, b) > 225) mode.hex else "#$value"
}

/** Preto ou branco, o que contrastar melhor. As cores de texto dos GTFS nem sempre são legíveis. */
fun textOn(hex: String): Color {
    val c = Color(android.graphics.Color.parseColor(hex))
    fun lin(v: Float) = if (v <= 0.04045f) v / 12.92 else Math.pow((v + 0.055) / 1.055, 2.4)
    val luminance = 0.2126 * lin(c.red) + 0.7152 * lin(c.green) + 0.0722 * lin(c.blue)
    return if (luminance > 0.179) Color.Black else Color.White
}
