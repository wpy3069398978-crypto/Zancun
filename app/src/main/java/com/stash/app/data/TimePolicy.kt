package com.stash.app.data

const val HALF_HOUR = 1_800_000L
const val HOUR = 3_600_000L
const val DAY = 24 * HOUR
val EXPIRY_OPTIONS = listOf(HALF_HOUR to "30分钟", HOUR to "1小时", 6*HOUR to "6小时", DAY to "1天", 3*DAY to "3天", 7*DAY to "7天", 30*DAY to "30天", -1L to "永久保留")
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
    fun remaining(expiresAt: Long?, now: Long): String {
        if (expiresAt == null) return "永久保留"
        val delta = expiresAt - now
        return when {
            delta <= 0 -> "已到期"
            delta < 60_000 -> "即将到期 · 不足1分钟"
            delta < HOUR -> "剩余${(delta + 59_999) / 60_000}分钟"
            delta < DAY -> "剩余${(delta + HOUR - 1) / HOUR}小时"
            else -> "剩余${(delta + DAY - 1) / DAY}天"
        }
    }
}
