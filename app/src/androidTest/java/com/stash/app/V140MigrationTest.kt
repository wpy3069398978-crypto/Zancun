package com.stash.app

import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.stash.app.data.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.json.JSONObject
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class V140MigrationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test fun legacyItemsAttachmentsAndDraftsSurviveAndOnlyOpenedItemIsReviewed(): Unit = runBlocking {
        val name = "migration-1-2-${UUID.randomUUID()}.db"
        val context = instrumentation.targetContext
        try {
            val schema = instrumentation.context.assets.open("com.stash.app.data.StashDatabase/1.json")
                .bufferedReader().use { JSONObject(it.readText()).getJSONObject("database") }
            val path = context.getDatabasePath(name).also { it.parentFile?.mkdirs() }
            SQLiteDatabase.openOrCreateDatabase(path, null).use { db ->
                for (entity in schema.getJSONArray("entities").objects()) {
                    val table = entity.getString("tableName")
                    db.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", table))
                    val indices = entity.optJSONArray("indices")?.objects().orEmpty()
                    for (index in indices) db.execSQL(index.getString("createSql").replace("\${TABLE_NAME}", table))
                }
                val setup = schema.getJSONArray("setupQueries")
                for (index in 0 until setup.length()) db.execSQL(setup.getString(index))
                db.version = 1
                db.execSQL("INSERT INTO items (id,title,content,type,createdAt,updatedAt,isPinned,isReminderEnabled,status) VALUES ('legacy','Parcel','取件码 482913','TEXT',1,2,1,0,'ACTIVE')")
                db.execSQL("INSERT INTO items (id,title,content,type,createdAt,updatedAt,isPinned,isReminderEnabled,status) VALUES ('image','Image','验证码 827163','IMAGE',2,3,0,0,'ARCHIVED')")
                db.execSQL("INSERT INTO attachments VALUES ('attach','image','images/legacy.png','image/png',123,0,2)")
                db.execSQL("INSERT INTO drafts VALUES ('draft','{}',4)")
            }
            // Opening the production Room database runs its migration and validates all v2 tables.
            val db = Room.databaseBuilder(context, StashDatabase::class.java, name).addMigrations(MIGRATION_1_2).build()
            try {
                val dao = db.dao()
                val repo = StashRepository(context, db, PreferencesStore(context))
                val before = dao.all().associateBy { it.item.id }
                assertEquals(setOf("legacy", "image"), before.keys)
                assertEquals("取件码 482913", before.getValue("legacy").item.content)
                assertTrue(before.getValue("legacy").item.isPinned)
                assertEquals("images/legacy.png", before.getValue("image").attachments.single().localPath)
                assertEquals(DraftRecord("draft", "{}", 4), dao.draft("draft"))
                assertTrue(before.values.all { it.extractedFields.isEmpty() })
                assertTrue(repo.extractSavedFields("legacy"))
                assertEquals("482913", dao.find("legacy")!!.extractedFields.single().value)
                assertEquals(before.getValue("legacy").item, dao.find("legacy")!!.item)
                assertTrue(dao.find("image")!!.extractedFields.isEmpty())
                assertFalse(dao.hasReview("image"))
                dao.delete("legacy")
                assertFalse(dao.hasReview("legacy"))
            } finally { db.close() }
        } finally { context.deleteDatabase(name) }
    }
}
