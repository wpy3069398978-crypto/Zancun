package com.stash.app

import android.app.Application
import androidx.room.Room
import com.stash.app.data.PreferencesStore
import com.stash.app.data.StashDatabase
import com.stash.app.data.StashRepository
import kotlinx.coroutines.*

class StashApplication : Application() {
    var hasPresentedUi = false
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val repository by lazy {
        StashRepository(this, Room.databaseBuilder(this, StashDatabase::class.java, "stash.db").build(), PreferencesStore(this))
    }
    override fun onCreate() {
        super.onCreate()
        ReminderScheduler.createChannel(this)
        MaintenanceScheduler.schedule(this)
        appScope.launch { runCatching { repository.autoCleanTrash() } }
        appScope.launch { runCatching { repository.dao.all().forEach { ReminderScheduler.sync(this@StashApplication, it.item) } } }
    }
}
