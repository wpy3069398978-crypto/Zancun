package com.stash.app.data

import com.stash.app.i18n.tr
import com.stash.app.R

const val HALF_HOUR = 1_800_000L
const val HOUR = 3_600_000L
const val DAY = 24 * HOUR
val EXPIRY_DURATIONS = listOf(HALF_HOUR, HOUR, 6 * HOUR, DAY, 3 * DAY, 7 * DAY, 30 * DAY, -1L)
val EXPIRY_OPTIONS get() = EXPIRY_DURATIONS.zip(listOf(R.string.text_30_minutes_c9e724, R.string.text_1_hour_3a9a57, R.string.text_6_hours_57937c, R.string.text_1_day_5afaef, R.string.text_3_days_b30a92, R.string.text_7_days_ecfe0a, R.string.text_30_days_ff788b, R.string.keep_forever_04f3ec).map { tr(it) })

enum class ExpiryState { NORMAL, SOON, EXPIRED, FOREVER }

object TimePolicy {
    fun state(expiresAt: Long?, now: Long): ExpiryState = when {
        expiresAt == null -> ExpiryState.FOREVER
        expiresAt <= now -> ExpiryState.EXPIRED
        expiresAt - now <= DAY -> ExpiryState.SOON
        else -> ExpiryState.NORMAL
    }
    fun extend(expiresAt: Long?, duration: Long, now: Long): Long =
        Math.addExact(maxOf(expiresAt ?: now, now), duration)

    fun group(item: StashItem, now: Long): Int = when {
        item.isPinned -> 0
        state(item.expiresAt, now) == ExpiryState.EXPIRED -> 1
        state(item.expiresAt, now) == ExpiryState.SOON -> 2
        else -> 3
    }
    enum class RemainingUnit { FOREVER, EXPIRED, MOMENT, MINUTE, HOUR, DAY }
    data class Remaining(val unit: RemainingUnit, val count: Long = 0)
    fun remainingValue(expiresAt: Long?, now: Long): Remaining {
        if(expiresAt == null) return Remaining(RemainingUnit.FOREVER)
        val delta = expiresAt - now
        return when {
            delta <= 0 -> Remaining(RemainingUnit.EXPIRED)
            delta < 60_000 -> Remaining(RemainingUnit.MOMENT)
            delta < HOUR -> Remaining(RemainingUnit.MINUTE, (delta + 59_999) / 60_000)
            delta < DAY -> Remaining(RemainingUnit.HOUR, (delta + HOUR - 1) / HOUR)
            else -> Remaining(RemainingUnit.DAY, (delta + DAY - 1) / DAY)
        }
    }
    fun remaining(expiresAt: Long?, now: Long): String {
        val value = remainingValue(expiresAt, now)
        val res = com.stash.app.i18n.Strings.context().resources
        return when(value.unit) {
            RemainingUnit.FOREVER -> tr(R.string.keep_forever_04f3ec)
            RemainingUnit.EXPIRED -> tr(R.string.expired_75e6c9)
            RemainingUnit.MOMENT -> tr(R.string.due_soon_less_than_a_minute_d09ea5)
            else -> res.getQuantityString(when(value.unit) { RemainingUnit.MINUTE -> R.plurals.minutes_left; RemainingUnit.HOUR -> R.plurals.hours_left; else -> R.plurals.days_left }, value.count.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), value.count)
        }
    }
}
