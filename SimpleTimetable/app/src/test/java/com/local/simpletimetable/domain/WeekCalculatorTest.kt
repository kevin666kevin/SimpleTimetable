package com.local.simpletimetable.domain

import com.local.simpletimetable.data.db.Course
import com.local.simpletimetable.data.db.CourseSlot
import com.local.simpletimetable.data.db.CourseWithSlots
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class WeekCalculatorTest {

    @Test
    fun `currentWeekInfo handles before start, in progress, and ended`() {
        val start = LocalDate.of(2026, 9, 7) // Monday

        val before = WeekCalculator.currentWeekInfo(start, 20, LocalDate.of(2026, 9, 5))
        assertEquals(SemesterStatus.BEFORE_START, before.status)
        assertEquals(1, before.displayWeek)
        assertEquals(2L, before.daysUntilStart)

        val week1 = WeekCalculator.currentWeekInfo(start, 20, LocalDate.of(2026, 9, 7))
        assertEquals(SemesterStatus.IN_PROGRESS, week1.status)
        assertEquals(1, week1.rawWeek)

        val week3Tue = WeekCalculator.currentWeekInfo(start, 20, LocalDate.of(2026, 9, 22))
        assertEquals(SemesterStatus.IN_PROGRESS, week3Tue.status)
        assertEquals(3, week3Tue.rawWeek)

        val ended = WeekCalculator.currentWeekInfo(start, 16, LocalDate.of(2027, 1, 15))
        assertEquals(SemesterStatus.ENDED, ended.status)
        assertEquals(16, ended.displayWeek)
    }

    @Test
    fun `formatWeeks compresses contiguous, odd, even, and mixed weeks`() {
        assertEquals("1-14周", WeekCalculator.formatWeeks((1..14).toSet()))
        assertEquals("1-13周(单)", WeekCalculator.formatWeeks(setOf(1, 3, 5, 7, 9, 11, 13)))
        assertEquals("2-16周(双)", WeekCalculator.formatWeeks(setOf(2, 4, 6, 8, 10, 12, 14, 16)))
        assertEquals("1-8,10-14周", WeekCalculator.formatWeeks(((1..8) + (10..14)).toSet()))
        assertEquals("第5周", WeekCalculator.formatWeeks(setOf(5)))
    }

    @Test
    fun `parseWeeksExpression handles ranges, commas, and odd even`() {
        assertEquals((1..14).toSet(), WeekCalculator.parseWeeksExpression("1-14周"))
        assertEquals(setOf(1, 3, 5, 7), WeekCalculator.parseWeeksExpression("1-7(单)"))
        assertEquals(setOf(2, 4, 6, 8), WeekCalculator.parseWeeksExpression("1-8(双)"))
        assertEquals(setOf(1, 3, 5, 6, 7, 8, 9), WeekCalculator.parseWeeksExpression("1,3,5-9周"))
    }

    @Test
    fun `findConflicts detects overlapping weekday, section, and week`() {
        val existing = listOf(
            CourseWithSlots(
                course = Course(id = 10, timetableId = 1, name = "操作系统", color = 0xFF4A78D6.toInt()),
                slots = listOf(
                    CourseSlot(id = 1, courseId = 10, dayOfWeek = 2, startSection = 1, endSection = 2, weeks = (1..14).toSet()),
                ),
            ),
        )

        val overlapping = listOf(
            CourseSlot(dayOfWeek = 2, startSection = 2, endSection = 3, weeks = (10..16).toSet()),
        )
        val conflicts = WeekCalculator.findConflicts(overlapping, existing)
        assertEquals(1, conflicts.size)
        assertEquals("操作系统", conflicts.first().existingCourseName)
        assertEquals(2..2, conflicts.first().overlappingSections)
        assertEquals((10..14).toSet(), conflicts.first().overlappingWeeks)

        val nonOverlappingWeek = listOf(
            CourseSlot(dayOfWeek = 2, startSection = 1, endSection = 2, weeks = (15..18).toSet()),
        )
        assertTrue(WeekCalculator.findConflicts(nonOverlappingWeek, existing).isEmpty())

        // Excluding the same course id should report no self-conflict
        assertTrue(WeekCalculator.findConflicts(overlapping, existing, excludeCourseId = 10).isEmpty())
    }
}
