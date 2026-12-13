package com.stash.app.ui

import com.stash.app.i18n.tr
import com.stash.app.R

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
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date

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
    val locale = com.stash.app.i18n.Strings.locale()
    val remaining = TimePolicy.remaining(item.expiresAt, time)
    val label = item.expiresAt?.let { deadline ->
        val year = Calendar.getInstance().apply { timeInMillis = time }.get(Calendar.YEAR)
        val date = remember(deadline, year, locale) {
            val expiryYear = Calendar.getInstance().apply { timeInMillis = deadline }.get(Calendar.YEAR)
            val pattern = android.text.format.DateFormat.getBestDateTimePattern(locale, if (year == expiryYear) "MMMd" else "yMMMd")
            SimpleDateFormat(pattern, locale).format(Date(deadline))
        }
        tr(R.string.expiry_absolute_relative, date, remaining)
    } ?: remaining
    val state = TimePolicy.state(item.expiresAt, time)
    Text(label, modifier, color = expiryColor(state),
        style = if(prominent) MaterialTheme.typography.titleMedium else MaterialTheme.typography.labelSmall,
        fontWeight = if(prominent || state == ExpiryState.SOON) FontWeight.SemiBold else null)
}

@Composable fun TrashRetentionLabel(item: StashItem, vm: StashViewModel, modifier: Modifier = Modifier) {
    val state by vm.maintenance.collectAsStateWithLifecycle()
    val deadline = MaintenancePolicy.deadline(item, state)
    val now = labelTime(deadline)
    val text = when {
        !state.confirmed -> tr(R.string.cleanup_approval_needed_b420ca)
        !state.enabled -> tr(R.string.automatic_cleanup_is_off_222551)
        deadline == null -> tr(R.string.removal_time_is_missing_manage_manually_b10dbc)
        deadline <= now -> tr(R.string.permanent_deletion_is_due_9c7791)
        else -> com.stash.app.i18n.Strings.context().resources.getQuantityString(R.plurals.days_left, ((deadline - now + DAY - 1) / DAY).coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), (deadline - now + DAY - 1) / DAY)
    }
    Text(text, modifier, style = MaterialTheme.typography.labelSmall,
        color = if(state.confirmed && state.enabled && deadline != null && deadline - now <= 7 * DAY) SoonColor else MaterialTheme.colorScheme.onSurfaceVariant)
}
