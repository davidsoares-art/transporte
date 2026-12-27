package app.transportes.lisboa.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.transportes.lisboa.R
import app.transportes.lisboa.data.TripTime
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneOffset

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimeDialog(initial: TripTime, onConfirm: (TripTime) -> Unit, onDismiss: () -> Unit) {
    val start = remember { (initial.instant ?: Instant.now()).atZone(LISBON_ZONE) }
    var arriveBy by remember { mutableStateOf(initial.arriveBy) }
    var date by remember { mutableStateOf(start.toLocalDate()) }
    var pickingDate by remember { mutableStateOf(false) }
    val clock = rememberTimePickerState(start.hour, start.minute, is24Hour = true)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.when_title)) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(!arriveBy, { arriveBy = false }, { Text(stringResource(R.string.depart_at)) })
                    FilterChip(arriveBy, { arriveBy = true }, { Text(stringResource(R.string.arrive_by)) })
                }
                TimeInput(clock)
                OutlinedButton(onClick = { pickingDate = true }) { Text(dayLabel(date)) }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val instant = date.atTime(LocalTime.of(clock.hour, clock.minute)).atZone(LISBON_ZONE).toInstant()
                    onConfirm(TripTime(instant, arriveBy))
                },
            ) { Text(stringResource(R.string.ok)) }
        },
        dismissButton = {
            TextButton(onClick = { onConfirm(TripTime.Now) }) { Text(stringResource(R.string.leave_now)) }
        },
    )

    if (pickingDate) {
        // O calendário do Material trabalha com a meia-noite em UTC.
        val picker = rememberDatePickerState(date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
        DatePickerDialog(
            onDismissRequest = { pickingDate = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        picker.selectedDateMillis?.let {
                            date = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()
                        }
                        pickingDate = false
                    },
                ) { Text(stringResource(R.string.ok)) }
            },
            dismissButton = {
                TextButton(onClick = { pickingDate = false }) { Text(stringResource(R.string.cancel)) }
            },
        ) { DatePicker(picker) }
    }
}
