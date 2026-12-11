package com.stash.app.ui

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
    GlassAlertDialog(onDismissRequest = onDismiss, title = { Text("自定义日期与时间") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                GlassIconButton(onClick = { month = month.minusMonths(1) }) { Icon(Icons.Outlined.ChevronLeft, "上个月") }
                Text("${month.year}年${month.monthValue}月", Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                GlassIconButton(onClick = { month = month.plusMonths(1) }) { Icon(Icons.Outlined.ChevronRight, "下个月") }
            }
            Row(Modifier.fillMaxWidth()) { listOf("一", "二", "三", "四", "五", "六", "日").forEach { Text(it, Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center, style = MaterialTheme.typography.labelSmall) } }
            val start = month.atDay(1).dayOfWeek.value - 1
            val count = month.lengthOfMonth()
            repeat((start + count + 6) / 7) { row -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                repeat(7) { column ->
                    val day = row * 7 + column - start + 1
                    if(day !in 1..count) Spacer(Modifier.weight(1f).height(40.dp))
                    else {
                        val cell = month.atDay(day)
                        GlassPanel(Modifier.weight(1f).heightIn(min = 40.dp), shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
                            flat = cell != date, color = if(cell == date) GlassMint.copy(alpha = .24f) else androidx.compose.ui.graphics.Color.Unspecified,
                            onClick = { date = cell }, enabled = !cell.isBefore(LocalDate.now())) {
                            Box(Modifier.fillMaxWidth().heightIn(min = 40.dp), contentAlignment = Alignment.Center) { Text(day.toString(), style = MaterialTheme.typography.labelLarge) }
                        }
                    }
                }
            } }
            Text("${date.year}年${date.monthValue}月${date.dayOfMonth}日", style = MaterialTheme.typography.labelSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                GlassTextField(hour, { hour = it.filter(Char::isDigit).take(2) }, Modifier.weight(1f), label = { Text("小时 00–23") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                Text(":")
                GlassTextField(minute, { minute = it.filter(Char::isDigit).take(2) }, Modifier.weight(1f), label = { Text("分钟 00–59") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            }
            error?.let { Text(it, color = ExpiredColor, style = MaterialTheme.typography.labelSmall) }
        }
    }, confirmButton = { GlassButton(onClick = {
        val h = hour.toIntOrNull(); val m = minute.toIntOrNull()
        if(h == null || m == null || h !in 0..23 || m !in 0..59) error = "请填写有效的小时和分钟"
        else {
            val selected = date.atTime(h,m).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            if(selected <= System.currentTimeMillis()) error = "请选择未来的到期时间" else onSelect(selected)
        }
    }) { Text("使用此时间") } }, dismissButton = { GlassTextButton(onClick = onDismiss) { Text("取消") } })
}
