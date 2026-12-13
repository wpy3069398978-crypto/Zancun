package com.stash.app

import com.stash.app.data.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class MaintenancePolicyTest {
    private val now = 1_800_000_000_000L
    private val enabled = MaintenanceState(confirmed = true)
    private fun trash(deleted: Long = now - MaintenancePolicy.RETENTION) = StashItem("id", "t", "b", ItemType.TEXT, now, now, status = Storage.TRASHED, deletedAt = deleted)
    @Test fun exact365DayBoundary() {
        assertFalse(MaintenancePolicy.eligible(trash(), enabled, now - 1))
        assertTrue(MaintenancePolicy.eligible(trash(), enabled, now))
        assertTrue(MaintenancePolicy.eligible(trash(), enabled, now + 1))
    }
    @Test fun confirmationAndSwitchBothRequired() {
        assertFalse(MaintenancePolicy.eligible(trash(), MaintenanceState(), now))
        assertFalse(MaintenancePolicy.eligible(trash(), enabled.copy(enabled = false), now))
    }
    @Test fun activeArchivedAndMissingDeletedAtNeverEligible() {
        listOf(Storage.ACTIVE, Storage.ARCHIVED).forEach { assertFalse(MaintenancePolicy.eligible(trash().copy(status = it), enabled, now)) }
        assertFalse(MaintenancePolicy.eligible(trash().copy(deletedAt = null), enabled, now))
    }
    @Test fun globalGraceOnlyAffectsPreexistingTrash() {
        val state = enabled.copy(graceBefore = now, graceUntil = now + MaintenancePolicy.GRACE)
        assertFalse(MaintenancePolicy.eligible(trash(), state, now))
        assertTrue(MaintenancePolicy.eligible(trash(), state, now + MaintenancePolicy.GRACE))
        assertEquals(now + 1 + MaintenancePolicy.RETENTION, MaintenancePolicy.deadline(trash(now + 1), state))
    }
    @Test fun importedGraceUsesLaterDeadlineAndExactDeletionIdentity() {
        val state = enabled.copy(protections = mapOf("id" to TrashProtection(trash().deletedAt!!, now + MaintenancePolicy.GRACE)))
        assertEquals(now + MaintenancePolicy.GRACE, MaintenancePolicy.deadline(trash(), state))
        assertEquals(now + MaintenancePolicy.RETENTION, MaintenancePolicy.deadline(trash(now), state))
    }
    @Test fun futureTimestampCannotOverflowIntoDeletion() {
        assertEquals(Long.MAX_VALUE, MaintenancePolicy.deadline(trash(Long.MAX_VALUE - 1), enabled))
        assertFalse(MaintenancePolicy.eligible(trash(Long.MAX_VALUE - 1), enabled, now))
    }
    @Test fun decimalGigabyteBoundaryAndCooldown() {
        assertFalse(MaintenancePolicy.storageAlert(999_999_999, 0, now))
        assertFalse(MaintenancePolicy.storageAlert(1_000_000_000, 0, now))
        assertTrue(MaintenancePolicy.storageAlert(1_000_000_001, 0, now))
        assertFalse(MaintenancePolicy.storageAlert(1_000_000_001, now + 7 * DAY, now + 7 * DAY - 1))
        assertTrue(MaintenancePolicy.storageAlert(1_000_000_001, now + 7 * DAY, now + 7 * DAY))
    }
    @Test fun halfHourLabelsAndExtension() {
        assertEquals(1_800_000L, HALF_HOUR)
        assertEquals(HALF_HOUR, EXPIRY_DURATIONS.first())
        assertEquals(30L, TimePolicy.remainingValue(now + HALF_HOUR, now).count)
        assertEquals(5L, TimePolicy.remainingValue(now + 5 * 60_000, now).count)
        assertEquals(TimePolicy.RemainingUnit.MOMENT, TimePolicy.remainingValue(now + 59_999, now).unit)
        assertEquals(now + HALF_HOUR, TimePolicy.extend(now - DAY, HALF_HOUR, now))
        assertEquals(now + HOUR, TimePolicy.extend(now + HALF_HOUR, HALF_HOUR, now))
    }
    @get:Rule val temp = TemporaryFolder()
    @Test fun physicalStorageDeduplicatesOverlappingRootsAndClassifiesRealLengths() {
        val root = temp.newFolder("private")
        val images = java.io.File(root, "images").apply { mkdirs() }
        val image = java.io.File(images, "shared.png").apply { writeBytes(ByteArray(97)) }
        java.io.File(root, "stash.db").writeBytes(ByteArray(143))
        val result = StorageScanner.scan(listOf(root, images, root), mapOf(image.canonicalPath to StorageCategory.ACTIVE)) { StorageCategory.DATABASE }
        assertEquals(240L, result.total)
        assertEquals(97L, result.bytes.getValue(StorageCategory.ACTIVE))
        assertEquals(143L, result.bytes.getValue(StorageCategory.DATABASE))
        assertEquals(0, result.errors)
    }
}
