package com.local.simpletimetable.reminder

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.local.simpletimetable.data.prefs.SettingsStore
import com.local.simpletimetable.data.repo.TimetableRepository
import com.local.simpletimetable.domain.WeekCalculator
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

object ReminderScheduler {
    const val CHANNEL_ID = "class_reminder_channel"
    const val EXTRA_COURSE_NAME = "extra_course_name"
    const val EXTRA_LOCATION = "extra_location"
    const val EXTRA_TIME_TEXT = "extra_time_text"
    const val EXTRA_SECTION_TEXT = "extra_section_text"
    const val EXTRA_NOTIFICATION_ID = "extra_notification_id"

    private const val REQUEST_CODE = 202601
    private val timeFmt = DateTimeFormatter.ofPattern("HH:mm")

    fun createNotificationChannel(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            "上课提醒",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "课前定时通知即将开始的课程"
            enableVibration(true)
        }
        manager.createNotificationChannel(channel)
    }

    fun canScheduleExactAlarms(context: Context): Boolean {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            alarmManager.canScheduleExactAlarms()
        } else {
            true
        }
    }

    fun cancel(context: Context) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, ReminderReceiver::class.java)
        val pending = PendingIntent.getBroadcast(
            context,
            REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        alarmManager.cancel(pending)
    }

    suspend fun rescheduleNext(
        context: Context,
        repository: TimetableRepository,
        settingsStore: SettingsStore,
    ) {
        cancel(context)
        val settings = settingsStore.getSettings()
        if (!settings.reminderEnabled) return

        val timetable = repository.getActiveTimetable()
        val courses = repository.getCoursesWithSlots(timetable.id)
        if (courses.isEmpty()) return
        val sectionTimes = repository.getSectionTimes(timetable.id)

        val now = LocalDateTime.now()
        val today = LocalDate.now()
        val minutesBefore = settings.reminderMinutesBefore.toLong().coerceIn(1L, 120L)

        var bestTrigger: LocalDateTime? = null
        var bestIntent: Intent? = null

        for (dayOffset in 0L..14L) {
            val date = today.plusDays(dayOffset)
            val items = WeekCalculator.scheduleForDate(timetable, courses, sectionTimes, date, now)
            for (item in items) {
                val classStart = LocalDateTime.of(date, item.startTime)
                val triggerTime = classStart.minusMinutes(minutesBefore)
                if (!triggerTime.isAfter(now)) continue
                if (bestTrigger == null || triggerTime.isBefore(bestTrigger)) {
                    bestTrigger = triggerTime
                    val sectionText = if (item.slot.startSection == item.slot.endSection) {
                        "第${item.slot.startSection}节"
                    } else {
                        "第${item.slot.startSection}-${item.slot.endSection}节"
                    }
                    bestIntent = Intent(context, ReminderReceiver::class.java).apply {
                        putExtra(EXTRA_COURSE_NAME, item.course.name)
                        putExtra(EXTRA_LOCATION, item.slot.location)
                        putExtra(EXTRA_TIME_TEXT, "${item.startTime.format(timeFmt)}-${item.endTime.format(timeFmt)}")
                        putExtra(EXTRA_SECTION_TEXT, sectionText)
                        putExtra(EXTRA_NOTIFICATION_ID, (item.course.id.toInt() * 31 + item.slot.startSection))
                    }
                }
            }
            if (bestTrigger != null) break
        }

        val trigger = bestTrigger ?: return
        val intent = bestIntent ?: return
        val triggerMillis = trigger.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

        val pending = PendingIntent.getBroadcast(
            context,
            REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        if (canScheduleExactAlarms(context)) {
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMillis, pending)
        } else {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMillis, pending)
        }
    }
}
