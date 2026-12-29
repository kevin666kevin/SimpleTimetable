package com.local.simpletimetable.ocr

import com.local.simpletimetable.eduimport.*
import org.junit.Assert.*
import org.junit.Test

class ImportAccuracyTest {
    @Test fun selectionStatusMustNotBecomeCourseNameOrMergeUnrelatedTraining() {
        val body = listOf("选中", "数学建模", "可婷*", "2-17周>>星期三>>3-4节",
            "3-18周单周>>星期四>>3-4节", "泰达西院>>8->>210(d)", "泰达西院>>8->>310(d)")
        val header = "K100703730_01 3学分"
        val training = "K100123456_01 选中 1学分\n智能实训\n王老师\n19-20周>>星期三>>9\n泰达西院>>西院实训->>智能001"
        val cards = listOf((listOf(header) + body).joinToString("\n"), training)
        val web = EduWebCourseParser.parsePayload(WebExtractionPayload(cards = cards))
        assertEquals(listOf("数学建模", "智能实训"), web.courses.map { it.name })
        val fromPhoto = CourseTextParser.parseCardBox(body, listOf(header))!!
        val pasted = CourseTextParser.parseFromRawText(cards.joinToString("\n"))
        for (course in listOf(web.courses.first(), fromPhoto, pasted.first())) {
            assertEquals("数学建模", course.name)
            assertEquals("可婷", course.teacher)
            assertEquals("K100703730_01", course.code)
            assertEquals(3f, course.credit)
            assertEquals(listOf(3, 4), course.slots.map { it.dayOfWeek })
            assertTrue(course.slots.all { it.startSection == 3 && it.endSection == 4 })
            assertEquals((2..17).toSet(), course.slots.first().weeks)
            assertEquals((3..17 step 2).toSet(), course.slots.last().weeks)
            assertEquals(listOf("泰达西院 8-210(d)", "泰达西院 8-310(d)"), course.slots.map { it.location })
        }
        assertEquals(setOf(19,20), web.courses.last().slots.single().weeks)
    }

    @Test fun originalSelectionPageAndEditedTextGiveSameSchedule() {
        val cards = listOf(
            "K100320635_03\n置入 正常 3.5学分\n操作系统\n赵宇* 吴江红\n1-14周>>星期二>>1-2节\n1-14周>>星期三>>10-11节\n泰达西院>>8->>311(d)\n泰达西院>>8->>210(d)\n日历 大纲 必修 专业课",
            "K100703730_01\n选中 正常 3学分\n数学建模\n可婷*\n2-17周>>星期三>>3-4节\n3-18周单周>>星期四>>3-4节\n泰达西院>>8->>210(d)\n泰达西院>>8->>310(d)\n日历 大纲 限选 专业课 考查",
        )
        val result = EduWebCourseParser.parsePayload(WebExtractionPayload(cards = cards))
        val reparsed = EduWebCourseParser.reparse(result.debugRawText)
        for (parsed in listOf(result.courses, reparsed)) {
            assertEquals(listOf("操作系统", "数学建模"), parsed.map { it.name })
            assertEquals("赵宇 吴江红", parsed.first().teacher)
            assertEquals(listOf(1,10), parsed.first().slots.map { it.startSection })
            val math = parsed.last()
            assertEquals("可婷", math.teacher)
            assertEquals("K100703730_01", math.code)
            assertEquals(3f, math.credit)
            assertEquals("限选·专业课·考查", math.category)
            assertEquals(listOf(3,4), math.slots.map { it.dayOfWeek })
            assertEquals((3..17 step 2).toSet(), math.slots.last().weeks)
            assertEquals(listOf("泰达西院 8-210(d)", "泰达西院 8-310(d)"), math.slots.map { it.location })
        }
    }

    @Test fun concatenatedBadgesAreMetadataEvenWithoutSpaces() {
        val raw = "K100703730_01选中正常3学分\n数学建模\n可婷*\n2-17周>>星期三>>3-4节\n泰达西院>>8->>210(d)"
        val course = CourseTextParser.parseFromRawText(raw).single()
        assertEquals("数学建模", course.name)
        assertEquals("可婷", course.teacher)
        assertEquals("K100703730_01", course.code)
        assertEquals(3f, course.credit)
    }

    @Test fun sameTitleWithDifferentCodesRemainsSeparate() {
        val cards = listOf("K100703730_01", "K100703730_02").map { code ->
            "$code 选中 正常 3学分\n数学建模\n可婷*\n2-17周>>星期三>>3-4节\nA301"
        }
        val result = EduWebCourseParser.parsePayload(WebExtractionPayload(cards = cards + cards))
        assertEquals(2, result.courses.size)
        assertTrue(result.courses.all { it.name == "数学建模" && it.slots.size == 1 })
    }

    @Test fun wrappedTimeAndInterleavedRooms() {
        val body = listOf("计算机网络", "赵宇", "第 1 - 8、10 - 16 周（单周）", "星期 二", "第 1-2 节",
            "泰达西院>>8->>311(d)", "周五第3-4节 2-8周(双)", "泰达西院>>8->>210(d)")
        val fromImage = CourseTextParser.parseCardBox(body)!!
        val web = EduWebCourseParser.parsePayload(WebExtractionPayload(cards = listOf(body.joinToString("\n"))))
        for (course in listOf(fromImage, web.courses.single())) {
            assertEquals("赵宇", course.teacher)
            assertEquals(listOf(2, 5), course.slots.map { it.dayOfWeek })
            assertEquals(setOf(1,3,5,7,11,13,15), course.slots.first().weeks)
            assertEquals(setOf(2,4,6,8), course.slots.last().weeks)
            assertEquals(listOf("泰达西院 8-311(d)", "泰达西院 8-210(d)"), course.slots.map { it.location })
        }
    }

    @Test fun compactRowsWithRoomAndDifferentFormats() {
        val input = "高等数学\n张老师\n1-4周、6-8周星期一第1-2节 A101\n周三[03-04节]第2至6周(双) 地点：B201"
        val course = CourseTextParser.parseFromRawText(input).single()
        assertEquals(listOf("A101", "B201"), course.slots.map { it.location })
        assertEquals(setOf(1,2,3,4,6,7,8), course.slots.first().weeks)
        assertEquals(setOf(2,4,6), course.slots.last().weeks)
    }

    @Test fun outOfRangeSectionsAreNotSilentlyMovedToLastPeriod() {
        val course = CourseTextParser.parseCardBox(listOf("英语", "赵宇", "1-16周>>星期三>>19-20节"))!!
        assertTrue(course.slots.isEmpty())
    }

    private fun table(text: String, header: String = "3-4") = EduWebCourseParser.parsePayload(
        WebExtractionPayload(tables = listOf(ExtractedTable(6, listOf(ExtractedTableCell(3, 1, header, 1, text)))))
    )

    @Test fun twoCoursesInOneCellWithoutBlankLines() {
        val result = table("高数\n李明\n1-16周(单)\nA301\n英语\n王华\n1-16周(双)\nB202")
        val courses = result.courses
        val edited = EduWebCourseParser.reparse(result.debugRawText.replace("B202", "B205"))
        assertEquals("B205", edited.last().slots.single().location)
        assertEquals(4, edited.last().slots.single().endSection)
        assertEquals(listOf("高数", "英语"), courses.map { it.name })
        assertEquals(listOf("李明", "王华"), courses.map { it.teacher })
        assertEquals(listOf("A301", "B202"), courses.map { it.slots.single().location })
        assertEquals(4, courses.last().slots.single().endSection)
    }

    @Test fun missingWeekDoesNotInventSixteenWeeks() {
        val course = table("物理\n张老师\nB301").courses.single()
        assertTrue(course.slots.single().weeks.isEmpty())
        assertFalse(course.selected)
    }

    @Test fun inlineWeekSectionAndLabels() {
        val course = table("操作系统 (第5-6节) 1-8周、10-14周\n任课教师：李明\n上课地点：A101").courses.single()
        assertEquals("操作系统", course.name)
        assertEquals("李明", course.teacher)
        assertEquals("A101", course.slots.single().location)
        assertEquals(5, course.slots.single().startSection)
        assertEquals(((1..8)+(10..14)).toSet(), course.slots.single().weeks)
    }
}
