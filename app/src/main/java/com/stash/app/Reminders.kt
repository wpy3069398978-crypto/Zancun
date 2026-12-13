package com.stash.app

import com.stash.app.i18n.tr
import com.stash.app.R

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.*
import com.stash.app.data.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.TimeUnit

object ReminderScheduler {
    const val CHANNEL = "stash_expiry"
    fun createChannel(context: Context) {
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, tr(R.string.expiry_reminders_ce425c), NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = tr(R.string.only_for_expiry_reminders_you_choose_to_enable_808d7e); lockscreenVisibility = NotificationCompat.VISIBILITY_PRIVATE
            })
    }
    fun permitted(context: Context): Boolean =
        (Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
            NotificationManagerCompat.from(context).areNotificationsEnabled() &&
            context.getSystemService(NotificationManager::class.java).getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE

    fun sync(context: Context, item: StashItem) {
        if(item.status != Storage.ACTIVE || !item.isReminderEnabled || item.expiresAt == null || item.notifiedAt != null) { cancel(context, item.id); return }
        val expiry = item.expiresAt
        if(expiry <= System.currentTimeMillis()) return // Existing delayed work may finish; don't enqueue historical reminders.
        val request = OneTimeWorkRequestBuilder<ExpiryWorker>()
            .setInputData(workDataOf("id" to item.id, "expiry" to expiry))
            .setInitialDelay((expiry - System.currentTimeMillis()).coerceAtLeast(0), TimeUnit.MILLISECONDS)
            .addTag("item-${item.id}").build()
        WorkManager.getInstance(context).enqueueUniqueWork("expiry-${item.id}", ExistingWorkPolicy.REPLACE, request)
    }
    fun cancel(context: Context, id: String) {
        WorkManager.getInstance(context).cancelUniqueWork("expiry-${id}")
        NotificationManagerCompat.from(context).cancel(id.hashCode())
    }
}

class ExpiryWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val id = inputData.getString("id") ?: return Result.success()
        val expiry = inputData.getLong("expiry", -1)
        val repo = (applicationContext.applicationContext as StashApplication).repository
        return try { repo.mutex.withLock {
            val item = repo.dao.find(id)?.item ?: return@withLock Result.success()
            val now = System.currentTimeMillis()
            if(item.status != Storage.ACTIVE || !item.isReminderEnabled || item.expiresAt != expiry || item.notifiedAt != null || !ReminderScheduler.permitted(applicationContext)) return@withLock Result.success()
            if(now < expiry) { ReminderScheduler.sync(applicationContext, item); return@withLock Result.success() }
            val prefs = repo.preferences.flow.first()
            val open = Intent(applicationContext, MainActivity::class.java).putExtra("itemId", id)
                .setData(android.net.Uri.parse("stash://item/${id}")).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            val pending = PendingIntent.getActivity(applicationContext, id.hashCode(), open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val notification = NotificationCompat.Builder(applicationContext, ReminderScheduler.CHANNEL)
                .setSmallIcon(com.stash.app.R.drawable.ic_notification)
                .setContentTitle(tr(R.string.a_stash_item_has_expired_e8e54a))
                .setContentText(if(prefs.showNotificationTitle) tr(R.string.has_expired_tap_to_view_64ad24, item.title.take(60)) else tr(R.string.an_item_has_expired_tap_to_view_6040fc))
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setAutoCancel(true).setContentIntent(pending).build()
            if(repo.dao.claimNotification(id, expiry, now) == 1) {
                try { NotificationManagerCompat.from(applicationContext).notify(id.hashCode(), notification) }
                catch (_: SecurityException) { repo.dao.put(item) }
            }
            Result.success()
        } } catch (_: Exception) { Result.retry() }
    }
}

class TimeChangeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if(intent.action != Intent.ACTION_TIME_CHANGED && intent.action != Intent.ACTION_TIMEZONE_CHANGED) return
        val pending = goAsync()
        val app = context.applicationContext as StashApplication
        app.appScope.launch { try { app.repository.dao.all().forEach { ReminderScheduler.sync(context, it.item) } } finally { pending.finish() } }
    }
}
