package com.stash.app.data

import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

object ItemType { const val TEXT = "TEXT"; const val LINK = "LINK"; const val IMAGE = "IMAGE" }
object Storage { const val ACTIVE = "ACTIVE"; const val ARCHIVED = "ARCHIVED"; const val TRASHED = "TRASHED" }

@Entity(tableName = "items", indices = [Index("status"), Index("expiresAt")])
data class StashItem(
    @PrimaryKey val id: String,
    val title: String,
    val content: String,
    val type: String,
    val createdAt: Long,
    val updatedAt: Long,
    val expiresAt: Long? = null,
    val isPinned: Boolean = false,
    val isReminderEnabled: Boolean = false,
    val status: String = Storage.ACTIVE,
    val previousStatus: String? = null,
    val archivedAt: Long? = null,
    val deletedAt: Long? = null,
    val notifiedAt: Long? = null
)

@Entity(tableName = "attachments", foreignKeys = [ForeignKey(entity = StashItem::class,
    parentColumns = ["id"], childColumns = ["itemId"], onDelete = ForeignKey.CASCADE)], indices = [Index("itemId")])
data class Attachment(
    @PrimaryKey val id: String,
    val itemId: String,
    val localPath: String,
    val mimeType: String,
    val size: Long,
    val position: Int,
    val createdAt: Long
)

data class ItemWithAttachments(
    @Embedded val item: StashItem,
    @Relation(parentColumn = "id", entityColumn = "itemId") val attachments: List<Attachment>,
    @Relation(parentColumn = "id", entityColumn = "itemId") val extractedFields: List<StoredField> = emptyList()
)

@Entity(tableName = "extracted_fields",
    foreignKeys = [ForeignKey(entity = StashItem::class, parentColumns = ["id"], childColumns = ["itemId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["itemId", "position"], unique = true)])
data class StoredField(
    @PrimaryKey val id: String,
    val itemId: String,
    val type: FieldType,
    val label: String,
    val value: String,
    val confidence: FieldConfidence,
    val position: Int,
    val createdAt: Long,
    val sourceText: String,
    val fromImage: Boolean
) {
    fun extracted() = ExtractedField(type, value, confidence, sourceText)
}

// An empty review is meaningful: the user may have removed every suggested field.
@Entity(tableName = "extraction_reviews",
    foreignKeys = [ForeignKey(entity = StashItem::class, parentColumns = ["id"], childColumns = ["itemId"], onDelete = ForeignKey.CASCADE)])
data class ExtractionReview(@PrimaryKey val itemId: String)

@Entity(tableName = "drafts")
data class DraftRecord(@PrimaryKey val id: String, val json: String, val updatedAt: Long)

@Dao
interface StashDao {
    @Transaction @Query("SELECT * FROM items ORDER BY createdAt DESC")
    fun observeItems(): Flow<List<ItemWithAttachments>>
    @Transaction @Query("SELECT * FROM items ORDER BY createdAt DESC")
    suspend fun all(): List<ItemWithAttachments>
    @Transaction @Query("SELECT * FROM items WHERE id = :id")
    suspend fun find(id: String): ItemWithAttachments?
    @Upsert suspend fun put(item: StashItem)
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun putAttachments(attachments: List<Attachment>)
    @Query("DELETE FROM attachments WHERE itemId = :id") suspend fun clearAttachments(id: String)
    @Query("SELECT itemId FROM extraction_reviews") suspend fun reviewedItemIds(): List<String>
    @Query("SELECT EXISTS(SELECT 1 FROM extraction_reviews WHERE itemId = :id)") suspend fun hasReview(id: String): Boolean
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun putReview(review: ExtractionReview)
    @Insert suspend fun putFields(fields: List<StoredField>)
    @Query("DELETE FROM extracted_fields WHERE itemId = :id") suspend fun clearFields(id: String)
    @Query("DELETE FROM items WHERE id = :id") suspend fun delete(id: String)
    @Query("SELECT * FROM drafts ORDER BY updatedAt DESC") fun observeDrafts(): Flow<List<DraftRecord>>
    @Query("SELECT * FROM drafts ORDER BY updatedAt DESC") suspend fun drafts(): List<DraftRecord>
    @Query("SELECT * FROM drafts WHERE id = :id") suspend fun draft(id: String): DraftRecord?
    @Upsert suspend fun putDraft(draft: DraftRecord)
    @Query("DELETE FROM drafts WHERE id = :id") suspend fun deleteDraft(id: String)
    @Query("UPDATE items SET notifiedAt = :now WHERE id = :id AND status = 'ACTIVE' AND isReminderEnabled = 1 AND expiresAt = :expiry AND notifiedAt IS NULL")
    suspend fun claimNotification(id: String, expiry: Long, now: Long): Int
}

val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("""
            CREATE TABLE `extracted_fields` (
                `id` TEXT NOT NULL, `itemId` TEXT NOT NULL, `type` TEXT NOT NULL, `label` TEXT NOT NULL,
                `value` TEXT NOT NULL, `confidence` TEXT NOT NULL, `position` INTEGER NOT NULL,
                `createdAt` INTEGER NOT NULL, `sourceText` TEXT NOT NULL, `fromImage` INTEGER NOT NULL,
                PRIMARY KEY(`id`), FOREIGN KEY(`itemId`) REFERENCES `items`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )
        """.trimIndent())
        db.execSQL("CREATE UNIQUE INDEX `index_extracted_fields_itemId_position` ON `extracted_fields` (`itemId`, `position`)")
        db.execSQL("""
            CREATE TABLE `extraction_reviews` (
                `itemId` TEXT NOT NULL PRIMARY KEY,
                FOREIGN KEY(`itemId`) REFERENCES `items`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )
        """.trimIndent())
    }
}

@Database(entities = [StashItem::class, Attachment::class, DraftRecord::class, StoredField::class, ExtractionReview::class], version = 2, exportSchema = true)
abstract class StashDatabase : RoomDatabase() { abstract fun dao(): StashDao }
