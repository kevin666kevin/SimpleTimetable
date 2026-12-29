package com.local.simpletimetable.domain

import com.local.simpletimetable.data.db.SectionTime
import java.time.LocalTime

object DefaultScheduleTemplates {

    fun generateDefault(
        timetableId: Long,
        sectionsPerDay: Int = 12,
        morningStart: LocalTime = LocalTime.of(8, 0),
        afternoonStart: LocalTime = LocalTime.of(14, 0),
        eveningStart: LocalTime = LocalTime.of(19, 0),
        classDurationMinutes: Int = 45,
        shortBreakMinutes: Int = 10,
        bigBreakMinutes: Int = 20,
        morningSections: Int = 4,
        afternoonSections: Int = 4,
    ): List<SectionTime> {
        val count = sectionsPerDay.coerceIn(1, 16)
        val list = mutableListOf<SectionTime>()
        var cursor = morningStart

        for (index in 1..count) {
            when (index) {
                1 -> cursor = morningStart
                morningSections + 1 -> cursor = afternoonStart
                morningSections + afternoonSections + 1 -> cursor = eveningStart
                else -> {
                    val prevEnd = list.last().endTime
                    val isBigBreak = (index == 3 && morningSections >= 4) ||
                        (index == morningSections + 3 && afternoonSections >= 4)
                    val breakMins = if (isBigBreak) bigBreakMinutes else shortBreakMinutes
                    cursor = prevEnd.plusMinutes(breakMins.toLong())
                }
            }
            val end = cursor.plusMinutes(classDurationMinutes.toLong())
            list += SectionTime(
                timetableId = timetableId,
                sectionIndex = index,
                startTime = cursor,
                endTime = end,
            )
        }
        return list
    }

    fun fallbackStartTime(sectionIndex: Int): LocalTime {
        val generated = generateDefault(0L, sectionsPerDay = maxOf(12, sectionIndex))
        return generated.firstOrNull { it.sectionIndex == sectionIndex }?.startTime
            ?: LocalTime.of(8, 0)
    }

    fun fallbackEndTime(sectionIndex: Int): LocalTime {
        val generated = generateDefault(0L, sectionsPerDay = maxOf(12, sectionIndex))
        return generated.firstOrNull { it.sectionIndex == sectionIndex }?.endTime
            ?: LocalTime.of(8, 45)
    }
}
