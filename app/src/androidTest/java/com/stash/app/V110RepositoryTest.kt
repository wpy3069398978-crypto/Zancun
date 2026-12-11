package com.stash.app

import android.content.ContextWrapper
import android.graphics.Bitmap
import androidx.core.content.FileProvider
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.stash.app.data.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class V110RepositoryTest {
    private val target = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var root: File
    private lateinit var repo: StashRepository
    private lateinit var scope: CoroutineScope
    private val outputs = mutableListOf<File>()
    private val now = 1_800_000_000_000L
    @Before fun setup() {
        root = File(target.cacheDir, "v110-${UUID.randomUUID()}").apply { mkdirs() }
        val context = object : ContextWrapper(target) {
            override fun getDataDir() = root
            override fun getFilesDir() = File(root, "files").apply { mkdirs() }
            override fun getCacheDir() = File(root, "cache").apply { mkdirs() }
            override fun getCodeCacheDir() = File(root, "code_cache").apply { mkdirs() }
            override fun getNoBackupFilesDir() = File(root, "no_backup").apply { mkdirs() }
            override fun createDeviceProtectedStorageContext() = this
            override fun getExternalFilesDirs(type: String?) = emptyArray<File>()
            override fun getExternalCacheDirs() = emptyArray<File>()
        }
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val state = MaintenanceStore(context, PreferenceDataStoreFactory.create(scope = scope) { File(root, "safety.preferences_pb") })
        val prefs = PreferencesStore(context, PreferenceDataStoreFactory.create(scope = scope) { File(root, "user.preferences_pb") })
        repo = StashRepository(context, Room.inMemoryDatabaseBuilder(target, StashDatabase::class.java).build(), prefs, state)
    }
    @After fun cleanup() { repo.database.close(); scope.cancel(); root.deleteRecursively(); outputs.forEach { it.delete() } }
    private suspend fun oldTrash(id: String = UUID.randomUUID().toString(), deleted: Long = now - MaintenancePolicy.RETENTION): StashItem {
        val item = StashItem(id, "历史内容", "保留数据", ItemType.TEXT, now - 500 * DAY, now - 500 * DAY, status = Storage.TRASHED, previousStatus = Storage.ACTIVE, deletedAt = deleted)
        repo.dao.put(item); return item
    }
    @Test fun upgradeConfirmationAndThirtyDayGraceAreDurable() = runBlocking {
        val item = oldTrash()
        assertEquals(0, repo.autoCleanTrash(now))
        repo.setAutoCleanup(true, now)
        assertEquals(0, repo.autoCleanTrash(now))
        assertEquals(0, repo.autoCleanTrash(now + 30 * DAY - 1))
        assertEquals(item.deletedAt, repo.dao.find(item.id)!!.item.deletedAt)
        assertEquals(1, repo.autoCleanTrash(now + 30 * DAY))
    }
    @Test fun boundaryRestoreAndRetrashDoNotDeleteLiveItems() = runBlocking {
        repo.setAutoCleanup(true, now - 40 * DAY)
        val due = oldTrash()
        val recent = oldTrash(deleted = now - MaintenancePolicy.RETENTION + 1)
        val restored = oldTrash()
        repo.change(listOf(restored.id), "restore")
        assertEquals(1, repo.autoCleanTrash(now))
        assertNull(repo.dao.find(due.id)); assertNotNull(repo.dao.find(recent.id)); assertNotNull(repo.dao.find(restored.id))
        repo.change(listOf(restored.id), "trash")
        val deleted = repo.dao.find(restored.id)!!.item.deletedAt!!
        repo.autoCleanTrash(deleted + MaintenancePolicy.RETENTION - 1)
        assertNotNull(repo.dao.find(restored.id))
    }
    @Test fun disabledAndReenabledCleanupProtectBacklog() = runBlocking {
        oldTrash(); repo.setAutoCleanup(false, now)
        assertEquals(0, repo.autoCleanTrash(now + DAY))
        repo.setAutoCleanup(true, now + DAY)
        assertEquals(0, repo.autoCleanTrash(now + 31 * DAY - 1))
        assertEquals(1, repo.autoCleanTrash(now + 31 * DAY))
    }
    @Test fun sharedAttachmentsAndDraftsSurviveAutomaticDeletionAndCacheCleanup() = runBlocking {
        repo.setAutoCleanup(true, now - 40 * DAY)
        repo.files.root.mkdirs()
        val path = "images/${UUID.randomUUID()}.png"
        val image = repo.files.file(path)
        image.outputStream().use { Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it) }
        val trash = oldTrash()
        repo.dao.putAttachments(listOf(Attachment("a", trash.id, path, "image/png", image.length(), 0, now)))
        val draft = EditorDraft(type = ItemType.IMAGE, images = listOf(DraftImage(path, "image/png", image.length())))
        repo.persistDraft(draft)
        val active = repo.save(draft.copy(id = UUID.randomUUID().toString()))
        val archive = repo.save(draft.copy(id = UUID.randomUUID().toString()))
        repo.change(listOf(archive), "archive")
        assertEquals(1, repo.autoCleanTrash(now)); assertTrue(image.exists())
        val cache = File(repo.context.cacheDir, "unused").apply { writeBytes(ByteArray(123)) }
        assertEquals(123L, repo.cleanCache()); assertFalse(cache.exists()); assertTrue(image.exists())
        repo.change(listOf(active, archive), "trash"); repo.permanentlyDelete(listOf(active, archive)); assertTrue(image.exists())
        repo.discardDraft(draft.id); assertFalse(image.exists())
    }
    @Test fun importingOldTrashProtectsItWithoutRestoringDeviceSafetyState() = runBlocking {
        repo.setAutoCleanup(true, now - 40 * DAY)
        val item = oldTrash(deleted = System.currentTimeMillis() - 500 * DAY)
        val file = File(target.filesDir, "images/test-v110-${UUID.randomUUID()}.zip").apply { parentFile!!.mkdirs() }
        outputs.add(file)
        val uri = FileProvider.getUriForFile(target, "${target.packageName}.files", file)
        BackupManager(repo).export(uri); repo.permanentlyDelete(listOf(item.id))
        val result = BackupManager(repo).import(uri, false)
        assertEquals(1, result.added)
        val state = repo.maintenance.snapshot()
        assertTrue(state.enabled); assertTrue(state.confirmed)
        assertTrue(state.protections.containsKey(item.id))
        assertEquals(0, repo.autoCleanTrash(System.currentTimeMillis()))
        assertEquals(item.deletedAt, repo.dao.find(item.id)!!.item.deletedAt)
    }
    @Test fun storageCooldownPersistsAndResetsAtExactlyOneGigabyte() = runBlocking {
        repo.maintenance.dismissStorage(now)
        assertEquals(now + 7 * DAY, repo.maintenance.snapshot().nextStorageAlert)
        repo.maintenance.observeStorage(1_000_000_001)
        assertEquals(now + 7 * DAY, repo.maintenance.snapshot().nextStorageAlert)
        repo.maintenance.observeStorage(1_000_000_000)
        assertEquals(0L, repo.maintenance.snapshot().nextStorageAlert)
    }
    @Test fun halfHourSaveExtensionAndBackupPreferencesRoundTrip() = runBlocking {
        val before = System.currentTimeMillis()
        val id = repo.save(EditorDraft(content = "30分钟", duration = HALF_HOUR))
        val expiry = repo.dao.find(id)!!.item.expiresAt!!
        assertTrue(expiry >= before + HALF_HOUR && expiry <= System.currentTimeMillis() + HALF_HOUR)
        repo.setExpiry(listOf(id), HALF_HOUR)
        assertEquals(expiry + HALF_HOUR, repo.dao.find(id)!!.item.expiresAt)
        assertEquals(HALF_HOUR, BackupManager.parsePreferences(BackupManager.preferencesJson(AppPreferences(defaultDuration = HALF_HOUR))).defaultDuration)
    }
    @Test fun restoringUserPreferencesCannotReplaceDeviceCleanupConsentOrCooldown() = runBlocking {
        repo.preferences.update(AppPreferences(defaultDuration = HALF_HOUR, theme = "dark"))
        repo.setAutoCleanup(true, now)
        val file = File(target.filesDir, "images/test-v110-${UUID.randomUUID()}.zip").apply { parentFile!!.mkdirs() }
        outputs.add(file)
        val uri = FileProvider.getUriForFile(target, "${target.packageName}.files", file)
        BackupManager(repo).export(uri)
        repo.setAutoCleanup(false, now); repo.maintenance.dismissStorage(now)
        repo.preferences.update(AppPreferences())
        val expected = repo.maintenance.snapshot()
        BackupManager(repo).import(uri, true)
        assertEquals(expected, repo.maintenance.snapshot())
        assertEquals(HALF_HOUR, repo.preferences.flow.first().defaultDuration)
        assertEquals("dark", repo.preferences.flow.first().theme)
    }
    @Test fun storageUsesSharedFilePriorityAndIncludesPrivateCacheAndOtherFilesOnce() = runBlocking {
        repo.files.root.mkdirs()
        val path = "images/${UUID.randomUUID()}.png"
        val image = repo.files.file(path).apply { writeBytes(ByteArray(97)) }
        val a = StashItem("active", "a", "b", ItemType.IMAGE, now, now)
        val t = oldTrash()
        repo.dao.put(a)
        repo.dao.putAttachments(listOf(Attachment("active-image", a.id, path, "image/png", 97, 0, now), Attachment("trash-image", t.id, path, "image/png", 97, 0, now)))
        File(repo.context.cacheDir, "cache.bin").writeBytes(ByteArray(123))
        File(repo.context.filesDir, "other.bin").writeBytes(ByteArray(71))
        File(repo.context.dataDir, "database-overhead").writeBytes(ByteArray(43))
        val usage = repo.storageUsage()
        assertEquals(0, usage.errors)
        assertEquals(image.length(), usage.bytes.getValue(StorageCategory.ACTIVE))
        assertEquals(0L, usage.bytes.getValue(StorageCategory.TRASH))
        assertEquals(123L, usage.bytes.getValue(StorageCategory.CACHE))
        assertEquals(71L, usage.bytes.getValue(StorageCategory.DRAFTS))
        assertTrue(usage.bytes.getValue(StorageCategory.DATABASE) >= 43)
        assertEquals(usage.bytes.values.sum(), usage.total)
    }
}
