package app.transportes.lisboa.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.transportes.lisboa.R
import app.transportes.lisboa.data.TripTime
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Os horários são sempre os de Lisboa, mesmo com o telemóvel noutro fuso. */
val LISBON_ZONE: ZoneId = ZoneId.of("Europe/Lisbon")

private val PT = Locale.forLanguageTag("pt-PT")
private val CLOCK = DateTimeFormatter.ofPattern("HH:mm", PT)
private val DAY = DateTimeFormatter.ofPattern("EEE, d MMM", PT)

fun Instant.clock(): String = CLOCK.format(atZone(LISBON_ZONE))

fun LocalDate.short(): String = DAY.format(this)

fun formatMinutes(minutes: Long): String =
    if (minutes < 60) "$minutes min" else "${minutes / 60} h ${(minutes % 60).toString().padStart(2, '0')}"

@Composable
fun dayLabel(date: LocalDate): String {
    val today = LocalDate.now(LISBON_ZONE)
    return when (date) {
        today -> stringResource(R.string.today)
        today.plusDays(1) -> stringResource(R.string.tomorrow)
        else -> date.short()
    }
}

@Composable
fun tripTimeLabel(time: TripTime): String {
    val instant = time.instant ?: return stringResource(R.string.leave_now)
    val text = "${dayLabel(instant.atZone(LISBON_ZONE).toLocalDate())}, ${instant.clock()}"
    return stringResource(if (time.arriveBy) R.string.time_arrival else R.string.time_departure, text)
}
