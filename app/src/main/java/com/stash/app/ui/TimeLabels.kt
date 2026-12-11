package com.stash.app.ui

import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.stash.app.StashViewModel
import com.stash.app.data.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

/** Timer state lives only in the visible label, and stops when the activity is not visible. */
@Composable private fun labelTime(deadline: Long?): Long {
    val owner = LocalLifecycleOwner.current
    val time by produceState(System.currentTimeMillis(), deadline, owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while(isActive) {
                value = System.currentTimeMillis()
                val delta = deadline?.minus(value) ?: break
                if(delta <= 0) break
                delay(if(delta < 60_000) delta else (delta % 60_000).takeIf { it > 0 } ?: 60_000)
            }
        }
    }
    return time
}

@Composable fun ExpiryLabel(item: StashItem, modifier: Modifier = Modifier, prominent: Boolean = false) {
    val time = labelTime(item.expiresAt)
    Text(TimePolicy.remaining(item.expiresAt, time), modifier, color = expiryColor(TimePolicy.state(item.expiresAt, time)),
        style = if(prominent) MaterialTheme.typography.titleMedium else MaterialTheme.typography.labelSmall,
        fontWeight = if(prominent) FontWeight.SemiBold else null)
}

@Composable fun TrashRetentionLabel(item: StashItem, vm: StashViewModel, modifier: Modifier = Modifier) {
    val state by vm.maintenance.collectAsStateWithLifecycle()
    val deadline = MaintenancePolicy.deadline(item, state)
    val now = labelTime(deadline)
    val text = when {
        !state.confirmed -> "自动清理待确认"
        !state.enabled -> "自动清理已关闭"
        deadline == null -> "删除时间缺失 · 请手动处理"
        deadline <= now -> "即将永久删除"
        else -> "剩余${(deadline - now + DAY - 1) / DAY}天"
    }
    Text(text, modifier, style = MaterialTheme.typography.labelSmall,
        color = if(state.confirmed && state.enabled && deadline != null && deadline - now <= 7 * DAY) SoonColor else MaterialTheme.colorScheme.onSurfaceVariant)
}
