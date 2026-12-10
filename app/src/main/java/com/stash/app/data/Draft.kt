package com.stash.app.data

import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.util.UUID

data class DraftImage(val path: String, val mime: String, val size: Long)
data class EditorDraft(
    val id: String = UUID.randomUUID().toString(),
    val editingItemId: String? = null,
    val originalUpdatedAt: Long? = null,
    val title: String = "",
    val content: String = "",
    val type: String = ItemType.TEXT,
    val duration: Long = 7 * DAY,
    val customExpiresAt: Long? = null,
    val reminder: Boolean = false,
    val images: List<DraftImage> = emptyList(),
    val updatedAt: Long = System.currentTimeMillis(),
    val partialFailure: Boolean = false,
    val expiresUnchanged: Boolean = false
) {
    val hasContent get() = title.isNotBlank() || content.isNotBlank() || images.isNotEmpty()
    fun toJson() = JSONObject().apply {
        put("id", id); put("editingItemId", editingItemId); put("originalUpdatedAt", originalUpdatedAt)
        put("title", title); put("content", content); put("type", type); put("duration", duration)
        put("customExpiresAt", customExpiresAt); put("reminder", reminder); put("updatedAt", updatedAt)
        put("partialFailure", partialFailure); put("expiresUnchanged", expiresUnchanged)
        put("images", JSONArray().apply { images.forEach { image -> put(JSONObject().apply {
            put("path", image.path); put("mime", image.mime); put("size", image.size)
        }) } })
    }
    companion object {
        fun fromJson(o: JSONObject): EditorDraft = EditorDraft(
            id = o.getString("id"), editingItemId = o.nullString("editingItemId"),
            originalUpdatedAt = o.nullLong("originalUpdatedAt"), title = o.getString("title"),
            content = o.getString("content"), type = o.getString("type"), duration = o.getLong("duration"),
            customExpiresAt = o.nullLong("customExpiresAt"), reminder = o.getBoolean("reminder"),
            updatedAt = o.getLong("updatedAt"), partialFailure = o.optBoolean("partialFailure"),
            expiresUnchanged = o.optBoolean("expiresUnchanged"),
            images = o.getJSONArray("images").objects().map { DraftImage(it.getString("path"), it.getString("mime"), it.getLong("size")) }
        )
    }
}

fun JSONObject.nullString(key: String): String? = if (!has(key) || isNull(key)) null else getString(key)
fun JSONObject.nullLong(key: String): Long? = if (!has(key) || isNull(key)) null else getLong(key)
fun JSONArray.objects(): List<JSONObject> = (0 until length()).map { getJSONObject(it) }

object LinkParser {
    // Keep punctuation outside the URL; accept only web links with a valid host.
    private val pattern = Regex("https?://[^\\s<>\"，。；！、（）【】]+", RegexOption.IGNORE_CASE)
    fun links(content: String): List<String> = pattern.findAll(content).map { it.value.trimEnd('.', ',', ';', '!', '?', ')', ']', '}', '：') }
        .filter { isSafe(it) }.distinct().toList()
    fun isSafe(value: String): Boolean = runCatching {
        val uri = URI(value)
        (uri.scheme.equals("https", true) || uri.scheme.equals("http", true)) &&
            !uri.host.isNullOrBlank() && uri.userInfo == null && uri.port in -1..65535
    }.getOrDefault(false)
    fun infer(content: String) = if (links(content).size == 1) ItemType.LINK else ItemType.TEXT
}
