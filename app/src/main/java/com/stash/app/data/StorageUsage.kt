package com.stash.app.data

import com.stash.app.i18n.tr
import com.stash.app.R

import android.content.Context
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class StorageCategory(private val labelRes: Int) {
    ACTIVE(R.string.stash_attachments_a608de), ARCHIVED(R.string.archive_attachments_f2d9fb), DRAFTS(R.string.drafts_and_other_files_0f8768), TRASH(R.string.trash_attachments_429598), CACHE(R.string.cache_6cdba4), DATABASE(R.string.database_and_other_storage_a8b9de);
    val label: String get() = tr(labelRes)
}
data class StorageUsage(val bytes: Map<StorageCategory, Long>, val errors: Int = 0, val measuredAt: Long = System.currentTimeMillis()) {
    val total: Long get() = bytes.values.sum()
}

/** Counts physical files once. Shared SQLite pages are not fictitiously apportioned by item. */
object StorageScanner {
    fun scan(roots: List<File>, owners: Map<String, StorageCategory>, classify: (File) -> StorageCategory): StorageUsage {
        val totals = StorageCategory.entries.associateWith { 0L }.toMutableMap()
        val seen = HashSet<String>(); var errors = 0
        roots.distinctBy { it.absolutePath }.forEach { root ->
            if(!root.exists()) return@forEach
            val canonicalRoot = try { root.canonicalFile } catch(_: Exception) { errors++; return@forEach }
            fun visit(file: File) {
                try {
                    val real = file.canonicalFile
                    if(real != canonicalRoot && !real.path.startsWith(canonicalRoot.path + File.separator)) return
                    if(!seen.add(real.path)) return
                    if(real.isDirectory) {
                        val children = real.listFiles()
                        if(children == null) errors++ else children.forEach(::visit)
                    } else if(real.isFile && real.canRead()) {
                        val category = owners[real.path] ?: classify(real)
                        totals[category] = Math.addExact(totals.getValue(category), real.length())
                    } else errors++
                } catch(_: Exception) { errors++ }
            }
            visit(root)
        }
        return StorageUsage(totals, errors)
    }
    suspend fun measure(context: Context, rows: List<ItemWithAttachments>, drafts: List<EditorDraft>, files: FileStore): StorageUsage = withContext(Dispatchers.IO) {
        val owners = mutableMapOf<String, StorageCategory>()
        fun own(path: String, category: StorageCategory) { owners.putIfAbsent(files.file(path).canonicalPath, category) }
        rows.filter { it.item.status == Storage.ACTIVE }.forEach { it.attachments.forEach { a -> own(a.localPath, StorageCategory.ACTIVE) } }
        rows.filter { it.item.status == Storage.ARCHIVED }.forEach { it.attachments.forEach { a -> own(a.localPath, StorageCategory.ARCHIVED) } }
        drafts.forEach { it.images.forEach { a -> own(a.path, StorageCategory.DRAFTS) } }
        rows.filter { it.item.status == Storage.TRASHED }.forEach { it.attachments.forEach { a -> own(a.localPath, StorageCategory.TRASH) } }
        val protected = context.createDeviceProtectedStorageContext()
        val cacheRoots = (listOf(context.cacheDir, context.codeCacheDir, protected.cacheDir, protected.codeCacheDir) + context.externalCacheDirs.filterNotNull()).map { it.canonicalPath }
        val fileRoots = (listOf(context.filesDir, context.noBackupFilesDir, protected.filesDir, protected.noBackupFilesDir) + context.getExternalFilesDirs(null).filterNotNull()).map { it.canonicalPath }
        val roots = listOf(context.dataDir, protected.dataDir) + context.getExternalFilesDirs(null).filterNotNull() + context.externalCacheDirs.filterNotNull()
        fun inside(file: File, paths: List<String>) = paths.any { file.path == it || file.path.startsWith(it + File.separator) }
        scan(roots, owners) { file -> when {
            inside(file, cacheRoots) -> StorageCategory.CACHE
            inside(file, fileRoots) && !file.path.contains("/datastore/") -> StorageCategory.DRAFTS
            else -> StorageCategory.DATABASE
        } }
    }
}
