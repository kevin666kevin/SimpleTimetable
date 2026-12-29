package com.local.simpletimetable.eduimport

import com.local.simpletimetable.domain.CoursePalette
import com.local.simpletimetable.domain.WeekCalculator
import com.local.simpletimetable.ocr.CourseTextParser
import com.local.simpletimetable.ocr.ParsedCourse
import com.local.simpletimetable.ocr.ParsedSlot
import com.local.simpletimetable.ocr.ScheduleText
import com.local.simpletimetable.ocr.mergeParsedCourses

enum class WebParseSource {
    CARD_LIST,
    WEEK_TABLE,
    FULL_TEXT,
    NONE,
}

data class WebParseResult(
    val source: WebParseSource,
    val courses: List<ParsedCourse>,
    val debugRawText: String,
)

object EduWebCourseParser {

    private val SECTION_RANGE_IN_TEXT = Regex("""(?:第)?\s*(\d{1,2})\s*[-~—–至到]\s*(\d{1,2})\s*节""")
    private val SINGLE_SECTION_IN_TEXT = Regex("""第\s*(\d{1,2})\s*节""")
    private val BIG_SECTION_REGEX = Regex("""第?([一二三四五六七八1-8])大节""")
    private val WEEKS_INLINE_REGEX = ScheduleText.weekPattern

    private val cardMarker = Regex("""(?m)^--- 卡片 \d+ ---\s*$""")
    private val cellMarker = Regex("""(?m)^\[周([一二三四五六日]) 第(\d+)-(\d+)节]$""")

    /** The editor contains raw web cards with their original headers, unlike cropped OCR bodies. */
    fun reparse(text: String): List<ParsedCourse> {
        if (cardMarker.containsMatchIn(text)) {
            val cards = cardMarker.split(text).map { it.trim() }.filter { it.isNotBlank() }
            return parsePayload(WebExtractionPayload(cards = cards)).courses
        }
        val markers = cellMarker.findAll(text).toList()
        if (markers.isNotEmpty()) {
            val cells = markers.mapIndexed { i, m ->
                val end = markers.getOrNull(i + 1)?.range?.first ?: text.length
                ExtractedTableCell(
                    dayOfWeek = "一二三四五六日".indexOf(m.groupValues[1]) + 1,
                    rowIndex = i,
                    rowHeader = "${m.groupValues[2]}-${m.groupValues[3]}节",
                    text = text.substring(m.range.last + 1, end).trim(),
                )
            }
            return parseTimetableTables(listOf(ExtractedTable(0, cells)), 30, 16)
        }
        return parsePayload(WebExtractionPayload(fullText = text)).courses
    }

    fun parsePayload(
        payload: WebExtractionPayload,
        maxWeek: Int = 30,
        maxSection: Int = 16,
    ): WebParseResult {
        // Strategy 1: Structured course cards (e.g. mobile "选课结果" cards)
        if (payload.cards.isNotEmpty()) {
            val cardCourses = mutableListOf<ParsedCourse>()
            val rawBlocks = mutableListOf<String>()
            payload.cards.forEachIndexed { idx, cardText ->
                val parsed = CourseTextParser.parseFromRawText(cardText, maxWeek = maxWeek, maxSection = maxSection)
                    .filter { it.slots.isNotEmpty() }
                if (parsed.isNotEmpty()) {
                    cardCourses += parsed
                    rawBlocks += "--- 卡片 ${idx + 1} ---\n$cardText"
                }
            }
            val merged = mergeCoursesByName(cardCourses)
            if (merged.isNotEmpty()) {
                return WebParseResult(
                    source = WebParseSource.CARD_LIST,
                    courses = merged,
                    debugRawText = rawBlocks.joinToString("\n\n"),
                )
            }
        }

        // Strategy 2: Standard weekly timetable HTML <table>
        if (payload.tables.isNotEmpty()) {
            val tableCourses = parseTimetableTables(payload.tables, maxWeek = maxWeek, maxSection = maxSection)
            if (tableCourses.isNotEmpty()) {
                val debugText = payload.tables.flatMap { table ->
                    val doubled = table.totalBodyRows in 4..7 && table.cells.none { it.rowSpan >= 2 }
                    table.cells.map { c ->
                        val (start, end) = inferSectionsFromTableCell(c.rowHeader, c.rowIndex, c.rowSpan, doubled, maxSection)
                        "[${WeekCalculator.dayOfWeekShortName(c.dayOfWeek)} 第${start}-${end}节]\n${c.text}"
                    }
                }.joinToString("\n\n")
                return WebParseResult(
                    source = WebParseSource.WEEK_TABLE,
                    courses = tableCourses,
                    debugRawText = debugText,
                )
            }
        }

        // Strategy 3: Full visible text fallback (only keep entries with valid parsed time slots)
        if (payload.fullText.isNotBlank()) {
            val fallback = CourseTextParser.parseFromRawText(payload.fullText, maxWeek = maxWeek, maxSection = maxSection)
                .filter { it.slots.isNotEmpty() }
            val merged = mergeCoursesByName(fallback)
            if (merged.isNotEmpty()) {
                return WebParseResult(
                    source = WebParseSource.FULL_TEXT,
                    courses = merged,
                    debugRawText = payload.fullText,
                )
            }
        }

        return WebParseResult(
            source = WebParseSource.NONE,
            courses = emptyList(),
            debugRawText = payload.fullText,
        )
    }

    private fun parseTimetableTables(
        tables: List<ExtractedTable>,
        maxWeek: Int,
        maxSection: Int,
    ): List<ParsedCourse> {
        val collected = mutableListOf<ParsedCourse>()
        for (table in tables) {
            val isDoubleSectionRows = table.totalBodyRows in 4..7 &&
                table.cells.none { it.rowSpan >= 2 }

            for (cell in table.cells) {
                val (defaultStart, defaultEnd) = inferSectionsFromTableCell(
                    rowHeader = cell.rowHeader,
                    rowIndex = cell.rowIndex,
                    rowSpan = cell.rowSpan,
                    isDoubleSectionRows = isDoubleSectionRows,
                    maxSection = maxSection,
                )

                val blocks = splitTableCellIntoCourseBlocks(cell.text)
                for (blockLines in blocks) {
                    val parsed = parseTableCourseBlock(
                        lines = blockLines,
                        dayOfWeek = cell.dayOfWeek,
                        defaultStart = defaultStart,
                        defaultEnd = defaultEnd,
                        maxWeek = maxWeek,
                        maxSection = maxSection,
                    )
                    if (parsed != null) collected += parsed
                }
            }
        }
        return mergeCoursesByName(collected)
    }

    private fun inferSectionsFromTableCell(
        rowHeader: String,
        rowIndex: Int,
        rowSpan: Int,
        isDoubleSectionRows: Boolean,
        maxSection: Int,
    ): Pair<Int, Int> {
        val cleanHeader = CourseTextParser.normalizeLine(rowHeader)

        // e.g. "1-2节" or "3-4"
        SECTION_RANGE_IN_TEXT.find(cleanHeader + "节")?.let { m ->
            val s = m.groupValues[1].toIntOrNull()
            val e = m.groupValues[2].toIntOrNull()
            if (s != null && e != null) {
                val low = minOf(s, e).coerceIn(1, maxSection)
                val high = maxOf(s, e).coerceIn(low, maxSection)
                return low to high
            }
        }

        // e.g. "第一大节" -> 1-2, "第二大节" -> 3-4
        BIG_SECTION_REGEX.find(cleanHeader)?.let { m ->
            val big = parseChineseOrDigit(m.groupValues[1])
            if (big != null) {
                val start = ((big - 1) * 2 + 1).coerceIn(1, maxSection)
                val end = (start + 1).coerceIn(start, maxSection)
                return start to end
            }
        }

        // e.g. "第3节" or plain "3"
        val singleNum = SINGLE_SECTION_IN_TEXT.find(cleanHeader)?.groupValues?.get(1)?.toIntOrNull()
            ?: Regex("""\b(\d{1,2})\b""").find(cleanHeader)?.groupValues?.get(1)?.toIntOrNull()
        if (singleNum != null && singleNum in 1..maxSection) {
            val end = (singleNum + rowSpan.coerceAtLeast(1) - 1).coerceIn(singleNum, maxSection)
            return singleNum to end
        }

        // Fallback from row index
        return if (isDoubleSectionRows) {
            val start = (rowIndex * 2 + 1).coerceIn(1, maxSection)
            val end = (start + 1).coerceIn(start, maxSection)
            start to end
        } else {
            val start = (rowIndex + 1).coerceIn(1, maxSection)
            val end = (start + rowSpan.coerceAtLeast(1) - 1).coerceIn(start, maxSection)
            start to end
        }
    }

    private fun splitTableCellIntoCourseBlocks(cellText: String): List<List<String>> {
        val normalized = cellText.replace("\r\n", "\n").replace("\r", "\n")
        // Split by blank lines or horizontal rule dividers (----- / =====)
        val rawSegments = normalized.split(Regex("""\n\s*\n|\n\s*[-=─—]{3,}\s*\n"""))
        val blocks = mutableListOf<List<String>>()
        for (seg in rawSegments) {
            val lines = seg.lines().map { it.trim() }.filter { it.isNotEmpty() }
            if (lines.isEmpty()) continue
            // If a single dense segment contains multiple week expressions (2+ courses in one cell without blank line),
            // split right before the line preceding each subsequent week expression.
            val weekLineIndices = lines.indices.filter { WEEKS_INLINE_REGEX.containsMatchIn(CourseTextParser.normalizeLine(lines[it])) }
            if (weekLineIndices.size >= 2) {
                var startIdx = 0
                for (wPos in 1 until weekLineIndices.size) {
                    val previous = weekLineIndices[wPos - 1]
                    val next = weekLineIndices[wPos]
                    // For repeated [name, teacher, weeks, room] groups, keep the teacher with its name.
                    val room = (previous + 1 until next).lastOrNull { looksLikePlace(lines[it]) }
                    val splitAt = when {
                        room != null && room + 1 < next -> room + 1
                        next - previous >= 4 -> next - 2
                        else -> next - 1
                    }.coerceAtLeast(startIdx + 1)
                    if (splitAt > startIdx && splitAt < lines.size) {
                        blocks += lines.subList(startIdx, splitAt)
                        startIdx = splitAt
                    }
                }
                if (startIdx < lines.size) blocks += lines.subList(startIdx, lines.size)
            } else {
                blocks += lines
            }
        }
        return blocks
    }

    private fun parseTableCourseBlock(
        lines: List<String>,
        dayOfWeek: Int,
        defaultStart: Int,
        defaultEnd: Int,
        maxWeek: Int,
        maxSection: Int,
    ): ParsedCourse? {
        val normalized = lines.map { CourseTextParser.removeSelectionBadges(CourseTextParser.normalizeLine(it)) }.filter { it.isNotBlank() }
        if (normalized.isEmpty()) return null

        val name = normalized.first()
            .replace(WEEKS_INLINE_REGEX, "")
            .replace(SECTION_RANGE_IN_TEXT, "")
            .replace(SINGLE_SECTION_IN_TEXT, "")
            .replace(Regex("""\(\s*\)|\[\s*]"""), "")
            .trimEnd(' ', ',', '、', ';')
            .replace(Regex("""^[★☆●○•\s]+"""), "")
            .replace(Regex("""\[(?:必修|选修|限选|调|停)\]"""), "")
            .trim()
        if (name.isBlank() || name.length > 60) return null
        // Ignore stray table headers / labels mistakenly captured
        if (name in setOf("上午", "下午", "晚上", "节次", "时间", "星期", "备注")) return null

        var startSec = defaultStart
        var endSec = defaultEnd
        val weeks = linkedSetOf<Int>()
        var teacher = ""
        var location = ""

        for (i in normalized.indices) {
            var line = normalized[i]

            // Extract explicit section range if embedded in cell text (e.g. "(1-2节)")
            val section = SECTION_RANGE_IN_TEXT.find(line) ?: SINGLE_SECTION_IN_TEXT.find(line)
            if (section != null) {
                val s = section.groupValues[1].toInt()
                val e = section.groupValues.getOrNull(2)?.toIntOrNull() ?: s
                if (s !in 1..maxSection || e !in s..maxSection) return null
                startSec = s
                endSec = e
                line = line.removeRange(section.range)
            }
            weeks += ScheduleText.weeks(line, maxWeek)
            if (i == 0) continue
            line = WEEKS_INLINE_REGEX.replace(line, " ")
                .replace(Regex("""\(\s*\)|\[\s*]"""), "")
                .trim(' ', '[', ']', ',', ';', '、')
            if (line.isBlank()) continue

            // Labeled teacher / location
            when {
                line.substringBefore(':') in setOf("教师", "老师", "任课教师", "授课教师") -> {
                    teacher = line.substringAfter(':').replace('*', ' ').trim()
                }
                line.substringBefore(':') in setOf("地点", "教室", "上课地点") -> {
                    location = cleanTableLocation(line.substringAfter(':'))
                }
                line.startsWith("@") -> {
                    location = cleanTableLocation(line.removePrefix("@"))
                }
                looksLikePlace(line) && location.isBlank() -> {
                    location = cleanTableLocation(line)
                }
                teacher.isBlank() && line.length <= 20 -> {
                    teacher = line.replace('*', ' ').replace(Regex("""\s+"""), " ").trim()
                }
                location.isBlank() -> {
                    location = cleanTableLocation(line)
                }
            }
        }

        // Reject cells that had neither weeks nor teacher nor location (likely non-course notes)
        if (weeks.isEmpty() && teacher.isBlank() && location.isBlank() && normalized.size == 1) {
            return null
        }

        return ParsedCourse(
            name = name,
            selected = weeks.isNotEmpty(),
            teacher = teacher,
            color = CoursePalette.colorForName(name),
            slots = listOf(
                ParsedSlot(
                    dayOfWeek = dayOfWeek.coerceIn(1, 7),
                    startSection = startSec,
                    endSection = endSec,
                    weeks = weeks.toSet(),
                    location = location,
                ),
            ),
        )
    }

    private fun cleanTableLocation(raw: String): String {
        return raw.trim()
            .replace(Regex("""-\s*>+\s*"""), "-")
            .replace(Regex("""\s*>+\s*"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    private fun looksLikePlace(line: String): Boolean {
        return Regex("""(>>|校区|院|楼|教|室|馆|厅|场|区|座|栋|层|机房|实验|操场|体育|阶梯|\d+\s*-\s*\d+|\([a-zA-Z]\)|[A-Za-z]\d{2,4})""")
            .containsMatchIn(line)
    }

    private fun parseChineseOrDigit(token: String): Int? = when (token) {
        "一", "1" -> 1
        "二", "2" -> 2
        "三", "3" -> 3
        "四", "4" -> 4
        "五", "5" -> 5
        "六", "6" -> 6
        "七", "7" -> 7
        "八", "8" -> 8
        else -> null
    }

    private fun mergeCoursesByName(list: List<ParsedCourse>): List<ParsedCourse> {
        val usedColors = mutableSetOf<Int>()
        return mergeParsedCourses(list).map { course ->
            val color = CoursePalette.colorForName(course.name, usedColors)
            usedColors += color
            course.copy(color = color, slots = course.slots.sortedWith(compareBy({ it.dayOfWeek }, { it.startSection })))
        }
    }
}
