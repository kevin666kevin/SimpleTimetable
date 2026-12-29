package com.local.simpletimetable.data.backup

import com.local.simpletimetable.data.db.Course
import com.local.simpletimetable.data.db.CourseSlot
import com.local.simpletimetable.data.db.CourseWithSlots
import com.local.simpletimetable.data.db.Timetable
import com.local.simpletimetable.domain.DefaultScheduleTemplates
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class IcsImporterTest {

    @Test
    fun `parses WakeUp-style ICS calendar with RRULE, UTC UNTIL, VALARM, odd-even weeks, and weekend slots`() {
        val syntheticIcs = """
            BEGIN:VCALENDAR
            VERSION:2.0
            PRODID:-//WakeUpSchedule//EN
            BEGIN:VTIMEZONE
            TZID:Asia/Shanghai
            BEGIN:STANDARD
            TZNAME:CST
            TZOFFSETFROM:+0800
            TZOFFSETTO:+0800
            DTSTART:19700101T000000
            END:STANDARD
            END:VTIMEZONE
            BEGIN:VEVENT
            UID:sample-os-1
            SUMMARY:操作系统
            DTSTART;TZID=Asia/Shanghai:20270223T080000
            DTEND;TZID=Asia/Shanghai:20270223T095000
            RRULE:FREQ=WEEKLY;UNTIL=20270531T160000Z;INTERVAL=1
            LOCATION:教学楼A-301 张老师 李老师
            DESCRIPTION:第1 - 2节\n教学楼A-301\n张老师 李老师
            BEGIN:VALARM
            ACTION:DISPLAY
            TRIGGER;RELATED=START:-PT20M
            DESCRIPTION:操作系统@教学楼A-301\n
            END:VALARM
            END:VEVENT
            BEGIN:VEVENT
            UID:sample-os-2
            SUMMARY:操作系统
            DTSTART;TZID=Asia/Shanghai:20270224T193000
            DTEND;TZID=Asia/Shanghai:20270224T212000
            RRULE:FREQ=WEEKLY;UNTIL=20270601T160000Z;INTERVAL=1
            LOCATION:教学楼A-210 张老师 李老师
            DESCRIPTION:第10 - 11节\n教学楼A-210\n张老师 李老师
            END:VEVENT
            BEGIN:VEVENT
            UID:sample-odd-w1
            SUMMARY:形势与政策
            DTSTART;TZID=Asia/Shanghai:20270226T154000
            DTEND;TZID=Asia/Shanghai:20270226T173000
            RRULE:FREQ=WEEKLY;UNTIL=20270304T160000Z;INTERVAL=1
            LOCATION:教学楼B-110 王老师
            DESCRIPTION:第7 - 8节\n教学楼B-110\n王老师
            END:VEVENT
            BEGIN:VEVENT
            UID:sample-odd-w3
            SUMMARY:形势与政策
            DTSTART;TZID=Asia/Shanghai:20270312T154000
            DTEND;TZID=Asia/Shanghai:20270312T173000
            RRULE:FREQ=WEEKLY;UNTIL=20270318T160000Z;INTERVAL=1
            LOCATION:教学楼B-110 王老师
            DESCRIPTION:第7 - 8节\n教学楼B-110\n王老师
            END:VEVENT
            BEGIN:VEVENT
            UID:sample-odd-w5
            SUMMARY:形势与政策
            DTSTART;TZID=Asia/Shanghai:20270326T154000
            DTEND;TZID=Asia/Shanghai:20270326T173000
            RRULE:FREQ=WEEKLY;UNTIL=20270401T160000Z;INTERVAL=1
            LOCATION:教学楼B-110 王老师
            DESCRIPTION:第7 - 8节\n教学楼B-110\n王老师
            END:VEVENT
            BEGIN:VEVENT
            UID:sample-weekend-13
            SUMMARY:综合实践
            DTSTART;TZID=Asia/Shanghai:20270605T193000
            DTEND;TZID=Asia/Shanghai:20270605T214000
            RRULE:FREQ=WEEKLY;UNTIL=20270618T160000Z;INTERVAL=1
            LOCATION:实验楼C-102 陈老师
            DESCRIPTION:第10 - 13节\n实验楼C-102\n陈老师
            END:VEVENT
            BEGIN:VEVENT
            UID:sample-single-sec
            SUMMARY:综合实践
            DTSTART;TZID=Asia/Shanghai:20270317T183000
            DTEND;TZID=Asia/Shanghai:20270317T192000
            RRULE:FREQ=WEEKLY;UNTIL=20270629T160000Z;INTERVAL=1
            LOCATION:实验楼C-102 陈老师
            DESCRIPTION:第9 - 9节\n实验楼C-102\n陈老师
            END:VEVENT
            END:VCALENDAR
        """.trimIndent()

        val preview = IcsImporter.parseIcs(
            icsContent = syntheticIcs,
            fallbackName = "示例学期日历",
            defaultZone = ZoneId.of("Asia/Shanghai"),
        )

        assertEquals("示例学期日历", preview.calendarName)
        assertEquals(LocalDate.of(2027, 2, 22), preview.inferredStartDate)
        assertEquals(18, preview.inferredTotalWeeks)
        assertEquals(13, preview.inferredMaxSection)
        assertTrue(preview.hasWeekend)
        assertEquals(3, preview.courses.size)

        val byName = preview.courses.associateBy { it.name }

        val os = byName["操作系统"]!!
        assertEquals("张老师 李老师", os.teacher)
        assertEquals(2, os.slots.size)
        assertEquals(2, os.slots[0].dayOfWeek)
        assertEquals(1..2, os.slots[0].startSection..os.slots[0].endSection)
        assertEquals((1..14).toSet(), os.slots[0].weeks)
        assertEquals("教学楼A-301", os.slots[0].location)
        assertEquals(3, os.slots[1].dayOfWeek)
        assertEquals(10..11, os.slots[1].startSection..os.slots[1].endSection)
        assertEquals((1..14).toSet(), os.slots[1].weeks)

        val policy = byName["形势与政策"]!!
        assertEquals("王老师", policy.teacher)
        assertEquals(1, policy.slots.size)
        assertEquals(setOf(1, 3, 5), policy.slots.single().weeks)
        assertEquals("教学楼B-110", policy.slots.single().location)

        val practice = byName["综合实践"]!!
        assertEquals(2, practice.slots.size)
        assertEquals(9..9, practice.slots[0].startSection..practice.slots[0].endSection)
        assertEquals((4..18).toSet(), practice.slots[0].weeks)
        assertEquals(6, practice.slots[1].dayOfWeek)
        assertEquals(10..13, practice.slots[1].startSection..practice.slots[1].endSection)
        assertEquals(setOf(15, 16), practice.slots[1].weeks)
    }

    @Test
    fun `round-trip export and re-import preserves courses, weeks, and metadata`() {
        val tt = Timetable(
            id = 1,
            name = "2026秋季学期",
            startDate = LocalDate.of(2026, 9, 7),
            totalWeeks = 18,
            sectionsPerDay = 12,
        )
        val times = DefaultScheduleTemplates.generateDefault(1, 12)
        val courses = listOf(
            CourseWithSlots(
                course = Course(
                    id = 1,
                    timetableId = 1,
                    name = "编译原理",
                    teacher = "张老师",
                    color = 0xFF4A78D6.toInt(),
                    credit = 3.0f,
                    category = "必修·专业课",
                    note = "带实验报告",
                ),
                slots = listOf(
                    CourseSlot(
                        id = 1,
                        courseId = 1,
                        dayOfWeek = 1,
                        startSection = 1,
                        endSection = 2,
                        weeks = setOf(1, 3, 5, 7, 9),
                        location = "主楼 302",
                    ),
                ),
            ),
        )

        val ics = IcsExporter.exportTimetableToIcs(tt, courses, times)
        val preview = IcsImporter.parseIcs(ics, referenceSectionTimes = times)

        assertEquals("2026秋季学期", preview.calendarName)
        assertEquals(LocalDate.of(2026, 9, 7), preview.inferredStartDate)
        assertEquals(1, preview.courses.size)
        val c = preview.courses.first()
        assertEquals("编译原理", c.name)
        assertEquals("张老师", c.teacher)
        assertEquals(3.0f, c.credit)
        assertEquals("必修·专业课", c.category)
        assertEquals("带实验报告", c.note)
        assertEquals(1, c.slots.size)
        assertEquals(setOf(1, 3, 5, 7, 9), c.slots.first().weeks)
        assertEquals("主楼 302", c.slots.first().location)
    }
}
