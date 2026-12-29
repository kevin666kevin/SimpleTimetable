package com.local.simpletimetable.domain

import com.local.simpletimetable.data.db.Course
import com.local.simpletimetable.data.db.CourseSlot
import com.local.simpletimetable.data.db.CourseWithSlots
import com.local.simpletimetable.data.db.SectionTime
import com.local.simpletimetable.data.db.Timetable
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

enum class SemesterStatus {
    BEFORE_START,
    IN_PROGRESS,
    ENDED,
}

data class CurrentWeekInfo(
    val rawWeek: Int,
    val displayWeek: Int,
    val status: SemesterStatus,
    val daysUntilStart: Long = 0L,
)

data class SlotConflict(
    val candidateSlotIndex: Int,
    val existingCourseName: String,
    val dayOfWeek: Int,
    val overlappingSections: IntRange,
    val overlappingWeeks: Set<Int>,
)

enum class ClassProgressStatus {
    FINISHED,
    ONGOING,
    UPCOMING,
}

data class TodayClassItem(
    val course: Course,
    val slot: CourseSlot,
    val startTime: LocalTime,
    val endTime: LocalTime,
    val status: ClassProgressStatus,
    val minutesDiff: Long, // remaining mins if ONGOING, mins until start if UPCOMING, 0 if FINISHED
)

object WeekCalculator {

    fun normalizeToMonday(date: LocalDate): LocalDate =
        date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

    fun currentWeekInfo(
        startDate: LocalDate,
        totalWeeks: Int,
        today: LocalDate = LocalDate.now(),
    ): CurrentWeekInfo {
        val safeTotal = totalWeeks.coerceAtLeast(1)
        val mondayStart = normalizeToMonday(startDate)
        val daysBetween = ChronoUnit.DAYS.between(mondayStart, today)
        if (daysBetween < 0) {
            return CurrentWeekInfo(
                rawWeek = 0,
                displayWeek = 1,
                status = SemesterStatus.BEFORE_START,
                daysUntilStart = -daysBetween,
            )
        }
        val rawWeek = (daysBetween / 7).toInt() + 1
        return when {
            rawWeek <= safeTotal -> CurrentWeekInfo(
                rawWeek = rawWeek,
                displayWeek = rawWeek,
                status = SemesterStatus.IN_PROGRESS,
            )
            else -> CurrentWeekInfo(
                rawWeek = rawWeek,
                displayWeek = safeTotal,
                status = SemesterStatus.ENDED,
            )
        }
    }

    fun weekOfDate(startDate: LocalDate, date: LocalDate): Int {
        val mondayStart = normalizeToMonday(startDate)
        val daysBetween = ChronoUnit.DAYS.between(mondayStart, date)
        if (daysBetween < 0) return 0
        return (daysBetween / 7).toInt() + 1
    }

    fun datesOfWeek(startDate: LocalDate, weekNumber: Int): List<LocalDate> {
        val mondayStart = normalizeToMonday(startDate)
        val weekMonday = mondayStart.plusWeeks((weekNumber - 1).coerceAtLeast(0).toLong())
        return (0L..6L).map { weekMonday.plusDays(it) }
    }

    fun dateOf(startDate: LocalDate, weekNumber: Int, dayOfWeek: Int): LocalDate {
        val mondayStart = normalizeToMonday(startDate)
        return mondayStart
            .plusWeeks((weekNumber - 1).coerceAtLeast(0).toLong())
            .plusDays((dayOfWeek - 1).coerceIn(0, 6).toLong())
    }

    fun dayOfWeekFullName(dayOfWeek: Int): String = when (dayOfWeek) {
        1 -> "星期一"
        2 -> "星期二"
        3 -> "星期三"
        4 -> "星期四"
        5 -> "星期五"
        6 -> "星期六"
        7 -> "星期日"
        else -> "星期一"
    }

    fun dayOfWeekShortName(dayOfWeek: Int): String = when (dayOfWeek) {
        1 -> "周一"
        2 -> "周二"
        3 -> "周三"
        4 -> "周四"
        5 -> "周五"
        6 -> "周六"
        7 -> "周日"
        else -> "周一"
    }

    fun dayOfWeekTinyName(dayOfWeek: Int): String = when (dayOfWeek) {
        1 -> "一"
        2 -> "二"
        3 -> "三"
        4 -> "四"
        5 -> "五"
        6 -> "六"
        7 -> "日"
        else -> "一"
    }

    fun formatWeeks(weeks: Set<Int>): String {
        val sorted = weeks.filter { it > 0 }.sorted()
        if (sorted.isEmpty()) return "未设周次"
        if (sorted.size == 1) return "第${sorted.first()}周"

        // Check uniform odd or even progression (step == 2, length >= 2)
        val isAllOdd = sorted.all { it % 2 == 1 }
        val isAllEven = sorted.all { it % 2 == 0 }
        val isStepTwo = sorted.zipWithNext().all { (a, b) -> b - a == 2 }
        if (isStepTwo && (isAllOdd || isAllEven)) {
            val tag = if (isAllOdd) "单" else "双"
            return "${sorted.first()}-${sorted.last()}周($tag)"
        }

        // Group contiguous ranges
        val ranges = mutableListOf<IntRange>()
        var rangeStart = sorted.first()
        var prev = sorted.first()
        for (i in 1 until sorted.size) {
            val cur = sorted[i]
            if (cur == prev + 1) {
                prev = cur
            } else {
                ranges += rangeStart..prev
                rangeStart = cur
                prev = cur
            }
        }
        ranges += rangeStart..prev

        val joined = ranges.joinToString(",") { r ->
            if (r.first == r.last) "${r.first}" else "${r.first}-${r.last}"
        }
        return "${joined}周"
    }

    fun parseWeeksExpression(expr: String, maxWeek: Int = 30): Set<Int> {
        val normalized = expr
            .replace("，", ",")
            .replace("、", ",")
            .replace("—", "-")
            .replace("–", "-")
            .replace("~", "-")
            .replace("～", "-")
            .replace("（", "(")
            .replace("）", ")")
            .replace("周", "")
            .replace("第", "")
            .trim()
        if (normalized.isBlank()) return emptySet()

        val result = linkedSetOf<Int>()
        // Split by commas while preserving optional (单)/(双)
        val globalOdd = normalized.contains("单") && !normalized.contains(",")
        val globalEven = normalized.contains("双") && !normalized.contains(",")

        for (part in normalized.split(",")) {
            val p = part.trim()
            if (p.isEmpty()) continue
            val isOdd = p.contains("单") || globalOdd
            val isEven = p.contains("双") || globalEven
            val cleaned = p.replace(Regex("""[()单双\s]"""), "")
            if (cleaned.contains("-")) {
                val pieces = cleaned.split("-")
                val start = pieces.getOrNull(0)?.toIntOrNull()
                val end = pieces.getOrNull(1)?.toIntOrNull()
                if (start != null && end != null) {
                    val low = minOf(start, end).coerceAtLeast(1)
                    val high = maxOf(start, end).coerceAtMost(maxWeek)
                    for (w in low..high) {
                        if (isOdd && w % 2 == 0) continue
                        if (isEven && w % 2 == 1) continue
                        result += w
                    }
                }
            } else {
                val single = cleaned.toIntOrNull()
                if (single != null && single in 1..maxWeek) {
                    result += single
                }
            }
        }
        return result
    }

    fun findConflicts(
        candidates: List<CourseSlot>,
        existingCourses: List<CourseWithSlots>,
        excludeCourseId: Long? = null,
    ): List<SlotConflict> {
        val conflicts = mutableListOf<SlotConflict>()
        candidates.forEachIndexed { idx, candidate ->
            for (courseWithSlots in existingCourses) {
                if (excludeCourseId != null && courseWithSlots.course.id == excludeCourseId) continue
                for (existing in courseWithSlots.slots) {
                    if (existing.dayOfWeek != candidate.dayOfWeek) continue
                    val overlapStart = maxOf(candidate.startSection, existing.startSection)
                    val overlapEnd = minOf(candidate.endSection, existing.endSection)
                    if (overlapStart > overlapEnd) continue
                    val overlapWeeks = candidate.weeks intersect existing.weeks
                    if (overlapWeeks.isEmpty()) continue
                    conflicts += SlotConflict(
                        candidateSlotIndex = idx,
                        existingCourseName = courseWithSlots.course.name,
                        dayOfWeek = candidate.dayOfWeek,
                        overlappingSections = overlapStart..overlapEnd,
                        overlappingWeeks = overlapWeeks,
                    )
                }
            }
        }
        return conflicts
    }

    fun scheduleForDate(
        timetable: Timetable,
        courses: List<CourseWithSlots>,
        sectionTimes: List<SectionTime>,
        targetDate: LocalDate,
        now: LocalDateTime = LocalDateTime.now(),
    ): List<TodayClassItem> {
        val week = weekOfDate(timetable.startDate, targetDate)
        if (week !in 1..timetable.totalWeeks) return emptyList()
        val dow = targetDate.dayOfWeek.value // 1..7
        val timeMap = sectionTimes.associateBy { it.sectionIndex }

        val items = mutableListOf<TodayClassItem>()
        for (cws in courses) {
            for (slot in cws.slots) {
                if (slot.dayOfWeek != dow || week !in slot.weeks) continue
                val startTime = timeMap[slot.startSection]?.startTime
                    ?: DefaultScheduleTemplates.fallbackStartTime(slot.startSection)
                val endTime = timeMap[slot.endSection]?.endTime
                    ?: DefaultScheduleTemplates.fallbackEndTime(slot.endSection)

                val startDateTime = LocalDateTime.of(targetDate, startTime)
                val endDateTime = LocalDateTime.of(targetDate, endTime)
                val (status, diff) = when {
                    now.isAfter(endDateTime) -> ClassProgressStatus.FINISHED to 0L
                    !now.isBefore(startDateTime) && !now.isAfter(endDateTime) -> {
                        val rem = ChronoUnit.MINUTES.between(now, endDateTime).coerceAtLeast(1)
                        ClassProgressStatus.ONGOING to rem
                    }
                    else -> {
                        val until = ChronoUnit.MINUTES.between(now, startDateTime).coerceAtLeast(0)
                        ClassProgressStatus.UPCOMING to until
                    }
                }
                items += TodayClassItem(
                    course = cws.course,
                    slot = slot,
                    startTime = startTime,
                    endTime = endTime,
                    status = status,
                    minutesDiff = diff,
                )
            }
        }
        return items.sortedWith(compareBy({ it.slot.startSection }, { it.slot.endSection }, { it.course.name }))
    }
}
