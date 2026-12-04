package app.lifecache.ui.reconstruction

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.lifecache.R
import app.lifecache.domain.query.DayPart
import app.lifecache.domain.query.QuerySpan
import app.lifecache.ui.theme.Spacing
import java.time.Instant
import java.time.ZoneOffset

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditSpanDialog(current: QuerySpan, onDismiss: () -> Unit, onApply: (QuerySpan) -> Unit) {
    // The date picker works in UTC midnights.
    val picker = rememberDatePickerState(initialSelectedDateMillis = current.from.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
    var part by remember { mutableStateOf(current.part) }
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                val date = picker.selectedDateMillis?.let { Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() } ?: current.from
                onApply(QuerySpan(date, date, part))
            }) { Text(stringResource(R.string.action_apply)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    ) {
        DatePicker(state = picker, title = { Text(stringResource(R.string.edit_range_title), Modifier.padding(Spacing.l)) })
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = Spacing.l),
            horizontalArrangement = Arrangement.spacedBy(Spacing.s),
        ) {
            FilterChip(selected = part == null, onClick = { part = null }, label = { Text(stringResource(R.string.part_whole_day)) })
            DayPart.entries.forEach { p ->
                FilterChip(selected = part == p, onClick = { part = p }, label = { Text(partLabel(p)) })
            }
        }
    }
}
