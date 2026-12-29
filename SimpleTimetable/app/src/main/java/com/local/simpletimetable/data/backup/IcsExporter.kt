package com.local.simpletimetable.data.backup

import com.local.simpletimetable.data.db.CourseWithSlots
import com.local.simpletimetable.data.db.SectionTime
import com.local.simpletimetable.data.db.Timetable
import com.local.simpletimetable.domain.DefaultScheduleTemplates
import com.local.simpletimetable.domain.WeekCalculator
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

object IcsExporter {

    private val icsDateTimeFmt = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")

    fun exportTimetableToIcs(
        timetable: Timetable,
        courses: List<CourseWithSlots>,
        sectionTimes: List<SectionTime>,
    ): String {
        val timeMap = sectionTimes.associateBy { it.sectionIndex }
        val zoneId = ZoneId.systemDefault().id
        val dtStamp = LocalDateTime.now().format(icsDateTimeFmt)

        val sb = StringBuilder()
        sb.appendLine("BEGIN:VCALENDAR")
        sb.appendLine("VERSION:2.0")
        sb.appendLine("PRODID:-//SimpleTimetable//Local Offline Timetable//ZH")
        sb.appendLine("CALSCALE:GREGORIAN")
        sb.appendLine("X-WR-CALNAME:${escapeText(timetable.name)}")
        sb.appendLine("X-WR-TIMEZONE:$zoneId")

        for (cws in courses) {
            val c = cws.course
            for (slot in cws.slots) {
                val startTime = timeMap[slot.startSection]?.startTime
                    ?: DefaultScheduleTemplates.fallbackStartTime(slot.startSection)
                val endTime = timeMap[slot.endSection]?.endTime
                    ?: DefaultScheduleTemplates.fallbackEndTime(slot.endSection)

                for (week in slot.weeks.sorted()) {
                    if (week !in 1..timetable.totalWeeks) continue
                    val date = WeekCalculator.dateOf(timetable.startDate, week, slot.dayOfWeek)
                    val startDt = LocalDateTime.of(date, startTime).format(icsDateTimeFmt)
                    val endDt = LocalDateTime.of(date, endTime).format(icsDateTimeFmt)

                    val descParts = buildList {
                        if (c.teacher.isNotBlank()) add("教师：${c.teacher}")
                        add("第${week}周 第${slot.startSection}-${slot.endSection}节")
                        if (c.credit != null) add("学分：${c.credit}")
                        if (c.category.isNotBlank()) add("性质：${c.category}")
                        if (c.note.isNotBlank()) add("备注：${c.note}")
                    }.joinToString("\n")

                    sb.appendLine("BEGIN:VEVENT")
                    sb.appendLine("UID:${UUID.randomUUID()}@simpletimetable.local")
                    sb.appendLine("DTSTAMP:$dtStamp")
                    sb.appendLine("DTSTART;TZID=$zoneId:$startDt")
                    sb.appendLine("DTEND;TZID=$zoneId:$endDt")
                    sb.appendLine("SUMMARY:${escapeText(c.name)}")
                    if (slot.location.isNotBlank()) {
                        sb.appendLine("LOCATION:${escapeText(slot.location)}")
                    }
                    sb.appendLine("DESCRIPTION:${escapeText(descParts)}")
                    sb.appendLine("END:VEVENT")
                }
            }
        }
        sb.appendLine("END:VCALENDAR")
        return sb.toString()
    }

    private fun escapeText(text: String): String = text
        .replace("\\", "\\\\")
        .replace(";", "\\;")
        .replace(",", "\\,")
        .replace("\r\n", "\\n")
        .replace("\n", "\\n")
}
