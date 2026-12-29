package com.local.simpletimetable.eduimport

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EduWebCourseParserTest {

    @Test
    fun `parses card list DOM extraction matching real mobile course selection page`() {
        val payload = WebExtractionPayload(
            url = "https://jw.example.edu.cn/xk/result",
            title = "选课结果",
            cards = listOf(
                """
                K101001940_01
                置入 正常 4学分
                机器学习
                赵婷婷* 潘旭冉
                1-16周>>星期一>>3-4节
                1-16周>>星期二>>7-8节
                泰达西院>>8->>5阶梯(d)
                泰达西院>>8->>210(d)
                日历 大纲 必修 专业课
                """.trimIndent(),
                """
                K160100225_35
                置入 正常 2.5学分
                毛泽东思想和中国特色社会主义理论体系概论
                李丽华*
                1-13周>>星期三>>7-8节
                1-14周单周>>星期五>>7-8节
                泰达西院>>10->>110(d)
                泰达西院>>11->>110(d)
                日历 大纲 必修 基础理论必修课
                """.trimIndent(),
                """
                S160100520_51
                置入 正常 2学分
                思想政治理论课综合实践
                李茹*
                4-18周>>星期三>>9
                第3周>>星期四>>5-6节
                泰达西院>>西院实训->>思政实践002
                泰达西院>>12->>110(d)
                日历 大纲 必修 基础理论必修课
                """.trimIndent(),
                """
                K160500230_35
                置入 正常 3学分
                习近平新时代中国特色社会主义思想概论
                罗丁紫*
                4-16周>>星期二>>3-4节
                1-14周双周>>星期五>>7-8节
                15-16周>>星期六>>10-13节
                泰达西院>>10->>111(d)
                泰达西院>>10->>210(d)
                泰达西院>>学院教室 （虚拟） >>教室44
                日历 大纲 必修 基础理论必修课
                """.trimIndent(),
            ),
        )

        val result = EduWebCourseParser.parsePayload(payload)
        assertEquals(WebParseSource.CARD_LIST, result.source)
        assertEquals(4, result.courses.size)

        val byName = result.courses.associateBy { it.name }

        val ml = byName["机器学习"]!!
        assertEquals("赵婷婷 潘旭冉", ml.teacher)
        assertEquals(4.0f, ml.credit)
        assertEquals("必修·专业课", ml.category)
        assertEquals(2, ml.slots.size)
        assertEquals("泰达西院 8-5阶梯(d)", ml.slots[0].location)
        assertEquals("泰达西院 8-210(d)", ml.slots[1].location)

        val mao = byName["毛泽东思想和中国特色社会主义理论体系概论"]!!
        assertEquals(setOf(1, 3, 5, 7, 9, 11, 13), mao.slots[1].weeks)
        assertEquals("必修·基础理论必修课", mao.category)

        val practice = byName["思想政治理论课综合实践"]!!
        assertEquals(9..9, practice.slots[0].startSection..practice.slots[0].endSection)
        assertEquals(setOf(3), practice.slots[1].weeks)
        assertEquals("泰达西院 西院实训-思政实践002", practice.slots[0].location)

        val xi = byName["习近平新时代中国特色社会主义思想概论"]!!
        assertEquals(3, xi.slots.size)
        assertEquals(setOf(2, 4, 6, 8, 10, 12, 14), xi.slots[1].weeks)
        assertEquals(6, xi.slots[2].dayOfWeek)
        assertEquals(10..13, xi.slots[2].startSection..xi.slots[2].endSection)
    }

    @Test
    fun `parses weekly timetable HTML table with rowspan and multi-course cells`() {
        val payload = WebExtractionPayload(
            url = "https://jw.example.edu.cn/kb/week",
            title = "个人课表",
            tables = listOf(
                ExtractedTable(
                    totalBodyRows = 12,
                    cells = listOf(
                        ExtractedTableCell(
                            dayOfWeek = 2,
                            rowIndex = 0,
                            rowHeader = "1",
                            rowSpan = 2,
                            text = "操作系统\n赵宇 吴江红\n1-14周\n泰达西院 8-311(d)",
                        ),
                        ExtractedTableCell(
                            dayOfWeek = 5,
                            rowIndex = 6,
                            rowHeader = "7-8节",
                            rowSpan = 2,
                            text = "毛泽东思想概论\n李丽华\n1-14周(单)\n泰达西院 11-110(d)\n\n习近平新时代思想概论\n罗丁紫\n1-14周(双)\n泰达西院 10-210(d)",
                        ),
                    ),
                ),
            ),
        )

        val result = EduWebCourseParser.parsePayload(payload)
        assertEquals(WebParseSource.WEEK_TABLE, result.source)
        assertEquals(3, result.courses.size)

        val byName = result.courses.associateBy { it.name }
        val os = byName["操作系统"]!!
        assertEquals(2, os.slots[0].dayOfWeek)
        assertEquals(1..2, os.slots[0].startSection..os.slots[0].endSection)
        assertEquals((1..14).toSet(), os.slots[0].weeks)
        assertEquals("泰达西院 8-311(d)", os.slots[0].location)

        val mao = byName["毛泽东思想概论"]!!
        assertEquals(5, mao.slots[0].dayOfWeek)
        assertEquals(7..8, mao.slots[0].startSection..mao.slots[0].endSection)
        assertEquals(setOf(1, 3, 5, 7, 9, 11, 13), mao.slots[0].weeks)

        val xi = byName["习近平新时代思想概论"]!!
        assertEquals(setOf(2, 4, 6, 8, 10, 12, 14), xi.slots[0].weeks)
    }

    @Test
    fun `decodes double-quoted JSON returned by WebView evaluateJavascript`() {
        val sample = WebExtractionPayload(
            url = "http://jw.tust.edu.cn/",
            title = "选课结果",
            cards = listOf("操作系统\n赵宇\n1-14周>>星期二>>1-2节\n泰达西院 8-311(d)"),
        )
        val innerJson = Json.encodeToString(sample)
        val webViewReturn = Json.encodeToString(innerJson) // Android WebView wraps string return in quotes

        val decoded = EduWebJsExtractor.decodeJsResult(webViewReturn)
        assertNotNull(decoded)
        assertEquals("选课结果", decoded!!.title)
        assertEquals(1, decoded.cards.size)
    }

    @Test
    fun `returns empty result safely on login or homepage without courses`() {
        val payload = WebExtractionPayload(
            url = "https://auth.example.edu.cn/login",
            title = "统一身份认证",
            fullText = "统一身份认证\n用户名\n密码\n记住我\n登录\n忘记密码",
        )
        val result = EduWebCourseParser.parsePayload(payload)
        assertEquals(WebParseSource.NONE, result.source)
        assertTrue(result.courses.isEmpty())
    }
}
