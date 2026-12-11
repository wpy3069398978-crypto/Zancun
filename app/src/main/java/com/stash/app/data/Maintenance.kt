package com.stash.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.Dispatchers
import org.json.JSONObject

private val Context.maintenancePreferences by preferencesDataStore("stash_maintenance")

data class TrashProtection(val deletedAt: Long, val until: Long)
data class MaintenanceState(
    val confirmed: Boolean = false,
    val enabled: Boolean = true,
    val graceBefore: Long = Long.MIN_VALUE,
    val graceUntil: Long = 0,
    val protections: Map<String, TrashProtection> = emptyMap(),
    val nextStorageAlert: Long = 0
)

object MaintenancePolicy {
    const val RETENTION = 365 * DAY
    const val GRACE = 30 * DAY
    const val STORAGE_LIMIT = 1_000_000_000L
    const val ALERT_COOLDOWN = 7 * DAY
    fun deadline(item: StashItem, state: MaintenanceState): Long? {
        if(item.status != Storage.TRASHED || item.deletedAt == null) return null
        val deleted = item.deletedAt
        // Malformed imported timestamps must never overflow into an immediate deletion.
        val normal = if(deleted > Long.MAX_VALUE - RETENTION) Long.MAX_VALUE else deleted + RETENTION
        val imported = state.protections[item.id]?.takeIf { it.deletedAt == deleted }?.until ?: 0
        return maxOf(normal, if(deleted <= state.graceBefore) state.graceUntil else 0, imported)
    }
    fun eligible(item: StashItem, state: MaintenanceState, now: Long): Boolean =
        state.confirmed && state.enabled && deadline(item, state)?.let { it <= now } == true
    fun storageAlert(bytes: Long, nextAlert: Long, now: Long) = bytes > STORAGE_LIMIT && now >= nextAlert
}

/** Device-local safety state, deliberately excluded from the portable ZIP preferences. */
class MaintenanceStore(context: Context, private val store: DataStore<Preferences> = context.maintenancePreferences) {
    private val confirmed = booleanPreferencesKey("trash_rule_confirmed")
    private val enabled = booleanPreferencesKey("trash_enabled")
    private val before = longPreferencesKey("trash_grace_before")
    private val until = longPreferencesKey("trash_grace_until")
    private val protections = stringPreferencesKey("imported_trash_protections")
    private val nextAlert = longPreferencesKey("next_storage_alert")
    val flow = store.data.map { p ->
        val json = JSONObject(p[protections] ?: "{}")
        val map = json.keys().asSequence().associateWith { id -> json.getJSONObject(id).let { TrashProtection(it.getLong("deletedAt"), it.getLong("until")) } }
        MaintenanceState(p[confirmed] ?: false, p[enabled] ?: true, p[before] ?: Long.MIN_VALUE, p[until] ?: 0, map, p[nextAlert] ?: 0)
    }.flowOn(Dispatchers.IO)
    suspend fun snapshot() = flow.first()
    suspend fun setCleanup(value: Boolean, now: Long) { store.edit { p ->
        if(value && (p[confirmed] != true || p[enabled] != true)) {
            p[before] = now; p[until] = Math.addExact(now, MaintenancePolicy.GRACE)
        }
        p[confirmed] = true; p[enabled] = value
    } }
    suspend fun protectImported(items: List<StashItem>, now: Long) {
        val trash = items.filter { it.status == Storage.TRASHED && it.deletedAt != null }
        if(trash.isEmpty()) return
        store.edit { p ->
            val json = JSONObject(p[protections] ?: "{}")
            trash.forEach { item -> json.put(item.id, JSONObject().put("deletedAt", item.deletedAt).put("until", Math.addExact(now, MaintenancePolicy.GRACE))) }
            p[protections] = json.toString()
        }
    }
    suspend fun pruneProtections(items: List<StashItem>) { store.edit { p ->
        val json = JSONObject(p[protections] ?: "{}")
        val live = items.filter { it.status == Storage.TRASHED }.associateBy { it.id }
        json.keys().asSequence().toList().forEach { id -> if(live[id]?.deletedAt != json.getJSONObject(id).getLong("deletedAt")) json.remove(id) }
        p[protections] = json.toString()
    } }
    suspend fun observeStorage(bytes: Long) { if(bytes <= MaintenancePolicy.STORAGE_LIMIT) store.edit { it[nextAlert] = 0 } }
    suspend fun dismissStorage(now: Long) { store.edit { it[nextAlert] = Math.addExact(now, MaintenancePolicy.ALERT_COOLDOWN) } }
}
