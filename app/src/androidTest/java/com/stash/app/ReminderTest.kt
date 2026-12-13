package com.stash.app

import android.app.NotificationManager
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.workDataOf
import androidx.work.testing.TestListenableWorkerBuilder
import com.stash.app.data.*
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class ReminderTest {
    @Test fun expiryWorkerSendsOnceAndSkipsArchivedItems() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        if(Build.VERSION.SDK_INT >= 33) instrumentation.uiAutomation.grantRuntimePermission(context.packageName, "android.permission.POST_NOTIFICATIONS")
        val repo = (context.applicationContext as StashApplication).repository
        val now = System.currentTimeMillis(); val id = UUID.randomUUID().toString()
        val item = StashItem(id, "不应显示的私人标题", "不应显示的正文", ItemType.TEXT, now, now, now-1000, isReminderEnabled = true)
        withContext(Dispatchers.IO) { repo.dao.put(item) }
        suspend fun work() = TestListenableWorkerBuilder<ExpiryWorker>(context).setInputData(workDataOf("id" to id, "expiry" to now-1000)).build().doWork()
        try {
            work()
            val first = withContext(Dispatchers.IO) { repo.dao.find(id)!!.item.notifiedAt }
            assertNotNull(first)
            val notification = withTimeout(5000) {
                var delivered = context.getSystemService(NotificationManager::class.java).activeNotifications.firstOrNull { it.id == id.hashCode() }
                while(delivered == null) { delay(50); delivered = context.getSystemService(NotificationManager::class.java).activeNotifications.firstOrNull { it.id == id.hashCode() } }
                delivered.notification
            }
            assertEquals("有一条暂存已到期，点击查看", notification.extras.getString("android.text"))
            work()
            assertEquals(first, withContext(Dispatchers.IO) { repo.dao.find(id)!!.item.notifiedAt })
            withContext(Dispatchers.IO) { repo.dao.put(item.copy(status = Storage.ARCHIVED, notifiedAt = null)) }
            work()
            assertNull(withContext(Dispatchers.IO) { repo.dao.find(id)!!.item.notifiedAt })
        } finally { withContext(Dispatchers.IO) { repo.dao.delete(id) }; ReminderScheduler.cancel(context, id) }
    }
}
