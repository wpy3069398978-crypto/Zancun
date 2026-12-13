@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package com.stash.app.ui

import com.stash.app.i18n.tr
import com.stash.app.R

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.time.*

@Composable fun GlassCalendar(onDismiss: () -> Unit, onSelect: (Long) -> Unit) {
    val initial = remember { ZonedDateTime.now().plusHours(1) }
    var date by remember { mutableStateOf(initial.toLocalDate()) }
    var month by remember { mutableStateOf(YearMonth.from(initial)) }
    var hour by remember { mutableStateOf(initial.hour.toString().padStart(2, '0')) }
    var minute by remember { mutableStateOf(initial.minute.toString().padStart(2, '0')) }
    var error by remember { mutableStateOf<String?>(null) }
    GlassAlertDialog(onDismissRequest = onDismiss, title = { Text(tr(R.string.custom_date_and_time_490c2f)) }, bottomSheet = true, text = {
        Column(Modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                GlassIconButton(onClick = { month = month.minusMonths(1) }) { Icon(Icons.Outlined.ChevronLeft, tr(R.string.previous_month_69bb16)) }
                Text(month.format(java.time.format.DateTimeFormatter.ofPattern("LLLL yyyy", com.stash.app.i18n.Strings.locale())), Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                GlassIconButton(onClick = { month = month.plusMonths(1) }) { Icon(Icons.Outlined.ChevronRight, tr(R.string.next_month_8c9b38)) }
            }
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val gap = 2.dp
                val locale = com.stash.app.i18n.Strings.locale()
                val minimum = DesignTokens.touchTarget
                val columns = ((maxWidth + gap) / (minimum + gap)).toInt().coerceIn(1, 7)
                val start = if (columns == 7) month.atDay(1).dayOfWeek.value - 1 else 0
                val cellWidth = (maxWidth - gap * (columns - 1)) / columns
                Column {
                    if (columns == 7) Row(Modifier.fillMaxWidth()) {
                        DayOfWeek.entries.forEach { day ->
                            Text(day.getDisplayName(java.time.format.TextStyle.NARROW, locale), Modifier.weight(1f),
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    FlowRow(maxItemsInEachRow = columns, horizontalArrangement = Arrangement.spacedBy(gap)) {
                        repeat(start) { Spacer(Modifier.width(cellWidth).height(minimum)) }
                        for (day in 1..month.lengthOfMonth()) {
                            val cell = month.atDay(day)
                            val fullDate = cell.format(java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.FULL).withLocale(locale))
                            GlassPanel(Modifier.width(cellWidth).heightIn(min = minimum).semantics { contentDescription = fullDate },
                                shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
                                flat = cell != date, color = if (cell == date) GlassMint.copy(alpha = .24f) else androidx.compose.ui.graphics.Color.Unspecified,
                                onClick = { date = cell }, enabled = !cell.isBefore(LocalDate.now())) {
                                Column(Modifier.padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(day.toString(), style = MaterialTheme.typography.labelLarge)
                                    if (columns < 7) Text(cell.dayOfWeek.getDisplayName(java.time.format.TextStyle.NARROW, locale),
                                        style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                }
            }
            Text(date.format(java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.MEDIUM).withLocale(com.stash.app.i18n.Strings.locale())), style = MaterialTheme.typography.labelSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                GlassTextField(hour, { hour = it.filter(Char::isDigit).take(2) }, Modifier.weight(1f), label = { Text(tr(R.string.hour_00_23_d8ef83)) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                Text(":")
                GlassTextField(minute, { minute = it.filter(Char::isDigit).take(2) }, Modifier.weight(1f), label = { Text(tr(R.string.minute_00_59_5a64f1)) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            }
            error?.let { Text(it, color = ExpiredColor, style = MaterialTheme.typography.labelSmall) }
        }
    }, confirmButton = { GlassButton(onClick = {
        val h = hour.toIntOrNull(); val m = minute.toIntOrNull()
        if(h == null || m == null || h !in 0..23 || m !in 0..59) error = tr(R.string.enter_a_valid_hour_and_minute_740564)
        else {
            val selected = date.atTime(h,m).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            if(selected <= System.currentTimeMillis()) error = tr(R.string.choose_an_expiry_time_in_the_future_e51181) else onSelect(selected)
        }
    }) { Text(tr(R.string.use_this_time_4eb056)) } }, dismissButton = { GlassTextButton(onClick = onDismiss) { Text(tr(R.string.cancel_4d0b46)) } })
}
