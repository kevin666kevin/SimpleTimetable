package com.local.simpletimetable.ocr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CourseTextParserTest {

    @Test
    fun `parse sample screenshot clean OCR output`() {
        val raw = """
            K100320635_03 置入 正常 3.5学分
            操作系统
            赵宇* 吴江红
            1-14周>>星期二>>1-2节
            1-14周>>星期三>>10-11节
            泰达西院>>8->>311(d)
            泰达西院>>8->>210(d)
            日历 v 大纲 v 必修 专业课
        """.trimIndent()

        val result = CourseTextParser.parseFromRawText(raw)
        assertEquals(1, result.size)

        val os = result.first()
        assertEquals("操作系统", os.name)
        assertEquals("赵宇 吴江红", os.teacher)
        assertEquals("K100320635_03", os.code)
        assertEquals(3.5f, os.credit)
        assertEquals("必修·专业课", os.category)
        assertEquals(2, os.slots.size)

        val s1 = os.slots[0]
        assertEquals(2, s1.dayOfWeek)
        assertEquals(1, s1.startSection)
        assertEquals(2, s1.endSection)
        assertEquals((1..14).toSet(), s1.weeks)
        assertEquals("泰达西院 8-311(d)", s1.location)

        val s2 = os.slots[1]
        assertEquals(3, s2.dayOfWeek)
        assertEquals(10, s2.startSection)
        assertEquals(11, s2.endSection)
        assertEquals((1..14).toSet(), s2.weeks)
        assertEquals("泰达西院 8-210(d)", s2.location)
    }

    @Test
    fun `parse sample screenshot with heavy OCR noise and typos`() {
        val raw = """
            K100320635_03
            置入
            正常
            3.5学分
            目 操作系统
            8 赵宇*吴江红
            ① l-14周》星期二》1-2节
            1-14周 > > 星期三 >> 1O-11节
            9泰达西院》8-》311(d)
            泰达西院 >> 8->> 210(d)
            日历∨
            大纲∨
            必修
            专业课
        """.trimIndent()

        val result = CourseTextParser.parseFromRawText(raw)
        assertEquals(1, result.size)

        val os = result.first()
        assertEquals("操作系统", os.name)
        assertEquals("赵宇 吴江红", os.teacher)
        assertEquals(3.5f, os.credit)
        assertEquals("必修·专业课", os.category)
        assertEquals(2, os.slots.size)
        assertEquals((1..14).toSet(), os.slots[0].weeks)
        assertEquals("泰达西院 8-311(d)", os.slots[0].location)
        assertEquals(10, os.slots[1].startSection)
        assertEquals(11, os.slots[1].endSection)
        assertEquals("泰达西院 8-210(d)", os.slots[1].location)
    }

    @Test
    fun `parse multiple course cards in single screenshot`() {
        val raw = """
            K100320635_03 置入 正常 3.5学分
            操作系统
            赵宇* 吴江红
            1-14周>>星期二>>1-2节
            1-14周>>星期三>>10-11节
            泰达西院>>8->>311(d)
            泰达西院>>8->>210(d)
            日历 大纲 必修 专业课
            K100320888_01 正常 2.0学分
            计算机网络
            李明
            1-16周(单)>>星期四>>3-4节
            1-8,10-14周>>星期五>>5-6节
            泰达西院>>7->>105
            日历 大纲 选修 专业课
        """.trimIndent()

        val result = CourseTextParser.parseFromRawText(raw)
        assertEquals(2, result.size)

        assertEquals("操作系统", result[0].name)
        assertEquals(2, result[0].slots.size)

        val net = result[1]
        assertEquals("计算机网络", net.name)
        assertEquals("李明", net.teacher)
        assertEquals(2.0f, net.credit)
        assertEquals("选修·专业课", net.category)
        assertEquals(2, net.slots.size)
        assertEquals(setOf(1, 3, 5, 7, 9, 11, 13, 15), net.slots[0].weeks)
        assertEquals(4, net.slots[0].dayOfWeek)
        assertEquals("泰达西院 7-105", net.slots[0].location)
        // Single location applies to both slots
        assertEquals("泰达西院 7-105", net.slots[1].location)
        assertEquals(((1..8) + (10..14)).toSet(), net.slots[1].weeks)
    }

    @Test
    fun `parse common non-arrow formats and odd even weeks`() {
        val raw = """
            高等数学
            张教授
            周二 第1-2节 (1-16周)
            周四 3-4节 1-16周(双)
            主教学楼 201
            主教学楼 305
        """.trimIndent()

        val result = CourseTextParser.parseFromRawText(raw)
        assertEquals(1, result.size)
        val math = result.first()
        assertEquals("高等数学", math.name)
        assertEquals("张教授", math.teacher)
        assertEquals(2, math.slots.size)
        assertEquals(2, math.slots[0].dayOfWeek)
        assertEquals((1..16).toSet(), math.slots[0].weeks)
        assertEquals("主教学楼 201", math.slots[0].location)
        assertEquals(4, math.slots[1].dayOfWeek)
        assertEquals(setOf(2, 4, 6, 8, 10, 12, 14, 16), math.slots[1].weeks)
        assertEquals("主教学楼 305", math.slots[1].location)
    }

    @Test
    fun `parse mismatched location counts safely leaves extras blank`() {
        val raw = """
            大学物理
            王老师
            1-12周>>星期一>>1-2节
            1-12周>>星期三>>3-4节
            1-12周>>星期五>>5-6节
            理学院 101
            理学院 202
        """.trimIndent()

        val result = CourseTextParser.parseFromRawText(raw)
        assertEquals(1, result.size)
        val slots = result.first().slots
        assertEquals(3, slots.size)
        assertEquals("理学院 101", slots[0].location)
        assertEquals("理学院 202", slots[1].location)
        assertEquals("", slots[2].location)
    }

    @Test
    fun `sortAndMergeOcrLines groups horizontal row tokens cleanly`() {
        val items = listOf(
            OcrLineItem("3.5学分", left = 800, top = 42, right = 950, bottom = 92),
            OcrLineItem("K100320635_03", left = 40, top = 40, right = 340, bottom = 90),
            OcrLineItem("操作系统", left = 100, top = 180, right = 350, bottom = 235),
            OcrLineItem("置入", left = 560, top = 41, right = 660, bottom = 91),
            OcrLineItem("正常", left = 680, top = 42, right = 780, bottom = 91),
        )
        val merged = CourseTextParser.sortAndMergeOcrLines(items)
        assertEquals(2, merged.size)
        assertEquals("K100320635_03 置入 正常 3.5学分", merged[0])
        assertEquals("操作系统", merged[1])
    }

    @Test
    fun `preserve legitimate course name starting with character ri`() {
        val raw = """
            日语精读
            佐藤
            1-16周>>星期一>>3-4节
            外语楼 204
        """.trimIndent()
        val result = CourseTextParser.parseFromRawText(raw)
        assertEquals(1, result.size)
        assertEquals("日语精读", result.first().name)
        assertNotNull(result.first().slots.firstOrNull())
        assertTrue(result.first().slots.first().location == "外语楼 204")
    }

    @Test
    fun `parseCardBox strictly maps line1 course, line2 teacher, then times, then locations`() {
        val body = listOf(
            "操作系统",
            "赵宇* 吴江红",
            "1-14周>>星期二>>1-2节",
            "1-14周>>星期三>>10-11节",
            "泰达西院>>8->>311(d)",
            "泰达西院>>8->>210(d)",
        )
        val header = listOf("K100320635_03 置入 正常 3.5学分")
        val footer = listOf("日历 v 大纲 v 必修 专业课")

        val parsed = CourseTextParser.parseCardBox(
            bodyLines = body,
            headerLines = header,
            footerLines = footer,
        )
        assertNotNull(parsed)
        parsed!!
        assertEquals("操作系统", parsed.name)
        assertEquals("赵宇 吴江红", parsed.teacher)
        assertEquals("K100320635_03", parsed.code)
        assertEquals(3.5f, parsed.credit)
        assertEquals("必修·专业课", parsed.category)
        assertEquals(2, parsed.slots.size)
        assertEquals(2, parsed.slots[0].dayOfWeek)
        assertEquals(1..2, parsed.slots[0].startSection..parsed.slots[0].endSection)
        assertEquals("泰达西院 8-311(d)", parsed.slots[0].location)
        assertEquals(3, parsed.slots[1].dayOfWeek)
        assertEquals(10..11, parsed.slots[1].startSection..parsed.slots[1].endSection)
        assertEquals("泰达西院 8-210(d)", parsed.slots[1].location)
    }

    @Test
    fun `parseCardBox preserves course names that resemble badge words and handles noisy separators`() {
        val body = listOf(
            "专业课导论",
            "王强*",
            "1-16周(单) > 星期四 > 5-6",
            "东校区>>3->>402",
        )
        val parsed = CourseTextParser.parseCardBox(bodyLines = body)
        assertNotNull(parsed)
        parsed!!
        assertEquals("专业课导论", parsed.name)
        assertEquals("王强", parsed.teacher)
        assertEquals(1, parsed.slots.size)
        assertEquals(4, parsed.slots[0].dayOfWeek)
        assertEquals(5, parsed.slots[0].startSection)
        assertEquals(6, parsed.slots[0].endSection)
        assertEquals(setOf(1, 3, 5, 7, 9, 11, 13, 15), parsed.slots[0].weeks)
        assertEquals("东校区 3-402", parsed.slots[0].location)
    }

    @Test
    fun `parseFromRawText reparses structured card blocks cleanly`() {
        val raw = """
            --- 卡片 1 ---
            操作系统
            赵宇* 吴江红
            1-14周>>星期二>>1-2节
            1-14周>>星期三>>10-11节
            泰达西院>>8->>311(d)
            泰达西院>>8->>210(d)
            学分：3.5学分
            性质：必修·专业课

            --- 卡片 2 ---
            数据结构
            李华
            1-16周>>星期一>>3-4节
            主楼>>205
        """.trimIndent()

        val result = CourseTextParser.parseFromRawText(raw)
        assertEquals(2, result.size)
        assertEquals("操作系统", result[0].name)
        assertEquals("赵宇 吴江红", result[0].teacher)
        assertEquals(3.5f, result[0].credit)
        assertEquals("必修·专业课", result[0].category)
        assertEquals("数据结构", result[1].name)
        assertEquals("李华", result[1].teacher)
        assertEquals("主楼 205", result[1].slots[0].location)
    }

    @Test
    fun `parseCardBox accurately handles all real screenshot edge cases`() {
        // Case 1: 1-14周单周 + 基础理论必修课
        val mao = CourseTextParser.parseCardBox(
            bodyLines = listOf(
                "毛泽东思想和中国特色社会主义理论体系概论",
                "李丽华*",
                "1-13周>>星期三>>7-8节",
                "1-14周单周>>星期五>>7-8节",
                "泰达西院>>10->>110(d)",
                "泰达西院>>11->>110(d)",
            ),
            headerLines = listOf("K160100225_35 置入 正常 2.5学分"),
            footerLines = listOf("必修 基础理论必修课"),
        )!!
        assertEquals("毛泽东思想和中国特色社会主义理论体系概论", mao.name)
        assertEquals("李丽华", mao.teacher)
        assertEquals(2.5f, mao.credit)
        assertEquals("必修·基础理论必修课", mao.category)
        assertEquals(2, mao.slots.size)
        assertEquals((1..13).toSet(), mao.slots[0].weeks)
        assertEquals("泰达西院 10-110(d)", mao.slots[0].location)
        assertEquals(setOf(1, 3, 5, 7, 9, 11, 13), mao.slots[1].weeks)
        assertEquals(5, mao.slots[1].dayOfWeek)
        assertEquals(7..8, mao.slots[1].startSection..mao.slots[1].endSection)
        assertEquals("泰达西院 11-110(d)", mao.slots[1].location)

        // Case 2: Single section without '节' (>>9) and single week (第3周)
        val practice = CourseTextParser.parseCardBox(
            bodyLines = listOf(
                "思想政治理论课综合实践",
                "李茹*",
                "4-18周>>星期三>>9",
                "第3周>>星期四>>5-6节",
                "泰达西院>>西院实训->>思政实践002",
                "泰达西院>>12->>110(d)",
            ),
            headerLines = listOf("S160100520_51 置入 正常 2学分"),
            footerLines = listOf("必修 基础理论必修课"),
        )!!
        assertEquals(2, practice.slots.size)
        assertEquals(3, practice.slots[0].dayOfWeek)
        assertEquals(9, practice.slots[0].startSection)
        assertEquals(9, practice.slots[0].endSection)
        assertEquals((4..18).toSet(), practice.slots[0].weeks)
        assertEquals("泰达西院 西院实训-思政实践002", practice.slots[0].location)
        assertEquals(setOf(3), practice.slots[1].weeks)
        assertEquals(4, practice.slots[1].dayOfWeek)
        assertEquals(5..6, practice.slots[1].startSection..practice.slots[1].endSection)
        assertEquals("泰达西院 12-110(d)", practice.slots[1].location)

        // Case 3: 1-14周双周 + 10-13节 + 3 slots + virtual classroom location
        val xi = CourseTextParser.parseCardBox(
            bodyLines = listOf(
                "习近平新时代中国特色社会主义思想概论",
                "罗丁紫*",
                "4-16周>>星期二>>3-4节",
                "1-14周双周>>星期五>>7-8节",
                "15-16周>>星期六>>10-13节",
                "泰达西院>>10->>111(d)",
                "泰达西院>>10->>210(d)",
                "泰达西院>>学院教室 （虚拟） >>教室44",
            ),
            headerLines = listOf("K160500230_35 置入 正常 3学分"),
            footerLines = listOf("必修 基础理论必修课"),
        )!!
        assertEquals(3, xi.slots.size)
        assertEquals(setOf(2, 4, 6, 8, 10, 12, 14), xi.slots[1].weeks)
        assertEquals(6, xi.slots[2].dayOfWeek)
        assertEquals(10..13, xi.slots[2].startSection..xi.slots[2].endSection)
        assertEquals("泰达西院 学院教室 (虚拟) 教室44", xi.slots[2].location)

        // Case 4: 0学分 + 普通理论课 + hyphen in course name
        val policy = CourseTextParser.parseCardBox(
            bodyLines = listOf(
                "形势与政策-4",
                "赵含宇*",
                "15-16周>>星期四>>5-6节",
                "泰达西院>>10->>110(d)",
            ),
            headerLines = listOf("K161204120_52 置入 正常 0学分"),
            footerLines = listOf("必修 普通理论课"),
        )!!
        assertEquals("形势与政策-4", policy.name)
        assertEquals(0f, policy.credit)
        assertEquals("必修·普通理论课", policy.category)
        assertEquals(1, policy.slots.size)
    }
}
