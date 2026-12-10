package com.stash.app

import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import androidx.core.content.FileProvider
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.stash.app.data.*
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(AndroidJUnit4::class)
class RepositoryTest {
    private val target = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var directory: File
    private lateinit var db: StashDatabase
    private lateinit var repo: StashRepository
    private val outputs = mutableListOf<File>()
    @Before fun setup() {
        directory = File(target.cacheDir, "test-${UUID.randomUUID()}").apply { mkdirs() }
        val context = object : ContextWrapper(target) {
            override fun getFilesDir() = File(directory, "files").apply { mkdirs() }
            override fun getCacheDir() = File(directory, "cache").apply { mkdirs() }
        }
        db = Room.inMemoryDatabaseBuilder(target, StashDatabase::class.java).build()
        repo = StashRepository(context, db, PreferencesStore(target))
    }
    @After fun cleanup() { db.close(); directory.deleteRecursively(); outputs.forEach { it.delete() } }
    private fun outputUri(): android.net.Uri {
        val file = File(target.filesDir, "images/test-${UUID.randomUUID()}.zip").apply { parentFile!!.mkdirs() }
        outputs.add(file)
        return FileProvider.getUriForFile(target, "${target.packageName}.files", file)
    }
    @Test fun savePersistsAndRejectsDuplicateSave() = runBlocking {
        val draft = EditorDraft(content = "取件码 8-2-6031", duration = DAY)
        repo.persistDraft(draft)
        val before = System.currentTimeMillis()
        val id = repo.save(draft)
        val row = repo.dao.find(id)!!
        assertEquals("取件码 8-2-6031", row.item.title)
        assertTrue(row.item.expiresAt!! >= before + DAY)
        assertNull(repo.getDraft(draft.id))
        try { repo.save(draft); fail("duplicate must not create a second item") } catch(_: UserError) { }
        assertEquals(1, repo.dao.all().size)
    }
    @Test fun lifecycleRestoreAndUndoAreIdempotent() = runBlocking {
        val id = repo.save(EditorDraft(content = "测试归档", duration = -1))
        repo.change(listOf(id), "archive")
        assertEquals(Storage.ARCHIVED, repo.dao.find(id)!!.item.status)
        val before = repo.change(listOf(id), "trash")
        repo.change(listOf(id), "trash")
        assertEquals(Storage.ARCHIVED, repo.dao.find(id)!!.item.previousStatus)
        repo.change(listOf(id), "restore")
        assertEquals(Storage.ARCHIVED, repo.dao.find(id)!!.item.status)
        val deleted = repo.change(listOf(id), "trash")
        repo.undo(deleted)
        assertEquals(Storage.ARCHIVED, repo.dao.find(id)!!.item.status)
        assertEquals(1, before.size)
    }
    @Test fun draftsAndAttachmentsSurviveAndDeleteSafely() = runBlocking {
        repo.files.root.mkdirs()
        val image = File(repo.files.root, "${UUID.randomUUID()}.png")
        image.outputStream().use { Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it) }
        val draft = EditorDraft(type = ItemType.IMAGE, images = listOf(DraftImage("images/${image.name}", "image/png", image.length())))
        repo.persistDraft(draft)
        assertEquals(1, repo.getDraft(draft.id)!!.images.size)
        repo.cleanCache()
        assertTrue(image.exists())
        val id = repo.save(draft)
        repo.change(listOf(id), "trash")
        repo.permanentlyDelete(listOf(id))
        assertNull(repo.dao.find(id))
        assertFalse(image.exists())
    }
    @Test fun backupRoundTripDeduplicatesAndPreservesConflicts() = runBlocking {
        val id = repo.save(EditorDraft(content = "备份内容", duration = -1))
        repo.persistDraft(EditorDraft(content = "草稿内容"))
        val uri = outputUri()
        BackupManager(repo).export(uri)
        val repeat = BackupManager(repo).import(uri, false)
        assertEquals(0, repeat.added); assertEquals(2, repeat.skipped)
        val original = repo.dao.find(id)!!.item
        repo.dao.put(original.copy(content = "本机新内容", updatedAt = original.updatedAt + 100))
        val conflict = BackupManager(repo).import(uri, false)
        assertEquals(1, conflict.added); assertEquals(1, conflict.conflicts)
        assertEquals("本机新内容", repo.dao.find(id)!!.item.content)
        val again = BackupManager(repo).import(uri, false)
        assertEquals(0, again.added)
        assertEquals(2, repo.dao.all().size)
    }
    @Test fun unsafeOrIncompleteBackupLeavesDatabaseUntouched() = runBlocking {
        repo.save(EditorDraft(content = "保持不变", duration = -1))
        val uri = outputUri()
        target.contentResolver.openOutputStream(uri)!!.use { out -> ZipOutputStream(out).use {
            it.putNextEntry(ZipEntry("../escaped.txt")); it.write("bad".toByteArray()); it.closeEntry()
        } }
        try { BackupManager(repo).import(uri, false); fail("must reject unsafe path") } catch(_: UserError) { }
        assertEquals("保持不变", repo.dao.all().single().item.content)
        assertFalse(File(directory, "escaped.txt").exists())
    }
    @Test fun staleEditingDraftCannotOverwriteNewerContent() = runBlocking {
        val id = repo.save(EditorDraft(content = "最初内容", duration = -1))
        val editing = repo.beginEdit(id, AppPreferences())
        val current = repo.dao.find(id)!!.item
        repo.dao.put(current.copy(content = "较新的内容", updatedAt = current.updatedAt + 1))
        val saved = repo.save(editing.copy(content = "旧草稿的修改"))
        assertNotEquals(id, saved)
        assertEquals("较新的内容", repo.dao.find(id)!!.item.content)
        assertEquals(2, repo.dao.all().size)
    }
    @Test fun backupRestoresOriginalImagesTrashAndDraftReferences() = runBlocking {
        repo.files.root.mkdirs()
        val image = File(repo.files.root, "${UUID.randomUUID()}.png")
        image.outputStream().use { Bitmap.createBitmap(24, 24, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it) }
        val resource = DraftImage("images/${image.name}", "image/png", image.length())
        val id = repo.save(EditorDraft(type = ItemType.IMAGE, images = listOf(resource), content = "图片说明"))
        repo.change(listOf(id), "trash")
        val draft = EditorDraft(type = ItemType.IMAGE, images = listOf(resource), content = "图片草稿")
        repo.persistDraft(draft)
        val hash = repo.files.sha256(image)
        val uri = outputUri(); BackupManager(repo).export(uri)
        repo.dao.delete(id); repo.dao.deleteDraft(draft.id); image.delete()
        val imported = BackupManager(repo).import(uri, false)
        assertEquals(1, imported.added); assertEquals(1, imported.drafts)
        val restored = repo.dao.all().single()
        assertEquals(Storage.TRASHED, restored.item.status)
        assertEquals(Storage.ACTIVE, restored.item.previousStatus)
        val attachment = restored.attachments.single()
        assertEquals(hash, repo.files.sha256(repo.files.file(attachment.localPath)))
        assertEquals(attachment.localPath, repo.getDraft(draft.id)!!.images.single().path)
        repo.change(listOf(id), "restore")
        assertEquals(Storage.ACTIVE, repo.dao.find(id)!!.item.status)
    }
    @Test fun partialImageFailureMustBeAcknowledgedBeforeSave() = runBlocking {
        val source = File(target.filesDir, "images/test-source-${UUID.randomUUID()}.png").apply { parentFile!!.mkdirs() }
        outputs.add(source)
        source.outputStream().use { Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it) }
        val uri = FileProvider.getUriForFile(target, "${target.packageName}.files", source)
        val (draft, errors) = repo.images(List(21) { uri }, EditorDraft(type = ItemType.IMAGE))
        assertEquals(20, draft.images.size); assertEquals(1, errors.size); assertTrue(draft.partialFailure)
        try { repo.save(draft); fail("partial loss must be acknowledged") } catch(_: UserError) { }
        val id = repo.save(draft.copy(partialFailure = false))
        assertEquals(20, repo.dao.find(id)!!.attachments.size)
        // A delayed autosave must not recreate the finalized draft.
        repo.persistDraft(draft)
        assertNull(repo.getDraft(draft.id))
    }
    @Test fun invalidContentNeverCreatesEmptyOrUnsafeItems() = runBlocking {
        val invalid = listOf(EditorDraft(content = "  "), EditorDraft(type = ItemType.IMAGE),
            EditorDraft(type = ItemType.LINK, content = "javascript:alert(1)"),
            EditorDraft(content = "过去时间", duration = 0, customExpiresAt = 1))
        invalid.forEach { draft -> try { repo.save(draft); fail("invalid content must not save") } catch(_: UserError) { } }
        assertTrue(repo.dao.all().isEmpty())
    }
    @Test fun missingOriginalImageDoesNotBlockRestoringBackup() = runBlocking {
        repo.files.root.mkdirs()
        val image = File(repo.files.root, "${UUID.randomUUID()}.png")
        image.outputStream().use { Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it) }
        val id = repo.save(EditorDraft(type = ItemType.IMAGE, images = listOf(DraftImage("images/${image.name}", "image/png", image.length()))))
        val uri = outputUri(); BackupManager(repo).export(uri); image.delete()
        val imported = BackupManager(repo).import(uri, false)
        assertEquals(1, imported.added); assertEquals(1, imported.conflicts)
        val restored = repo.dao.all().first { it.item.id != id }
        assertTrue(repo.files.file(restored.attachments.single().localPath).isFile)
        assertNotNull(repo.dao.find(id)) // Preserve the broken original as promised; recover a complete copy.
    }
}
