package com.local.simpletimetable

import android.app.Application
import android.content.Context
import androidx.glance.appwidget.updateAll
import com.local.simpletimetable.data.backup.BackupManager
import com.local.simpletimetable.data.db.AppDatabase
import com.local.simpletimetable.data.prefs.SettingsStore
import com.local.simpletimetable.data.repo.TimetableRepository
import com.local.simpletimetable.ocr.OcrEngine
import com.local.simpletimetable.reminder.ReminderScheduler
import com.local.simpletimetable.widget.TodayWidget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class AppContainer(context: Context) {
    val appContext: Context = context.applicationContext
    val database: AppDatabase = AppDatabase.getInstance(appContext)
    val settingsStore: SettingsStore = SettingsStore(appContext)
    val ocrEngine: OcrEngine = OcrEngine(appContext)

    val repository: TimetableRepository = TimetableRepository(
        db = database,
        settingsStore = settingsStore,
        onDataChanged = {
            refreshExternalSurfaces()
        },
    )

    val backupManager: BackupManager = BackupManager(repository)

    suspend fun refreshExternalSurfaces() {
        runCatching {
            ReminderScheduler.rescheduleNext(appContext, repository, settingsStore)
        }
        runCatching {
            TodayWidget().updateAll(appContext)
        }
    }
}

class SimpleTimetableApp : Application() {
    lateinit var container: AppContainer
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        ReminderScheduler.createNotificationChannel(this)
        appScope.launch {
            container.repository.ensureDefaultTimetable()
            container.refreshExternalSurfaces()
        }
    }
}
