package com.local.simpletimetable.ocr

import com.local.simpletimetable.domain.WeekCalculator

/** Shared by WebView text, OCR lines and weekly table cells. Input is normalized to half-width. */
internal object ScheduleText {
    private const val RANGE = """\d{1,2}(?:\s*[-~至到]\s*\d{1,2})?"""
    private const val WEEK = """第?\s*($RANGE(?:\s*[,、]\s*$RANGE)*)\s*(?:([单双])\s*周|周(?:\s*\(?\s*([单双])\s*周?\s*\)?)?)"""
    val weekPattern = Regex("""(?<!\d)$WEEK""")
    private const val WEEKS = """(?<!\d)$WEEK(?:\s*[,、]\s*$WEEK)*"""
    private const val DAY = """(?:星\s*期?|礼拜|周)\s*([一二三四五六日天七1-7])"""
    private const val SEP = """[>»›/\\|:;,\s()\[\]]*"""
    private const val PERIOD = """第?\s*(\d{1,2})(?:\s*[-~至到]\s*(\d{1,2}))?(?!\d|\s*[-~至到]\s*\d)\s*"""
    private val time = Regex("""($WEEKS)$SEP$DAY$SEP${PERIOD}节?|$DAY$SEP${PERIOD}节$SEP($WEEKS)""")
    private val dayPattern = Regex(DAY)
    private val periodPattern = Regex(PERIOD)
    private val separator = Regex("""^[\s,;:>()\[\]|/]+|[\s,;:>()\[\]|/]+$""")
    private val rangeSeparator = Regex("""[~至到]""")

    fun weeks(text: String, maxWeek: Int): Set<Int> = weekPattern.findAll(text).flatMap { match ->
        val expr = match.groupValues[1].replace(rangeSeparator, "-")
        val parity = match.groupValues[2].ifEmpty { match.groupValues[3] }
        WeekCalculator.parseWeeksExpression(expr, maxWeek).filter {
            when (parity) {
                "单" -> it % 2 == 1
                "双" -> it % 2 == 0
                else -> true
            }
        }
    }.toSet()

    fun slots(line: String, maxWeek: Int, maxSection: Int): List<ParsedSlot> {
        val text = CourseTextParser.fixNumericOcrTypos(line)
        return time.findAll(text).mapNotNull { match ->
            val dayMatch = dayPattern.find(match.value) ?: return@mapNotNull null
            val token = dayMatch.groupValues[1]
            val day = token.toIntOrNull() ?: ("一二三四五六".indexOf(token) + 1).let { if (it == 0) 7 else it }
            val section = periodPattern.find(match.value, dayMatch.range.last + 1) ?: return@mapNotNull null
            val start = section.groupValues[1].toInt()
            val end = section.groupValues[2].toIntOrNull() ?: start
            val weeks = weeks(match.value, maxWeek)
            if (weeks.isEmpty() || start !in 1..maxSection || end !in start..maxSection) return@mapNotNull null
            ParsedSlot(dayOfWeek = day, startSection = start, endSection = end, weeks = weeks)
        }.toList()
    }

    /** Rejoin a wrapped time only if the match spans the break. Keep inline rooms as separate rows. */
    fun rows(lines: List<String>): List<String> = buildList {
        var i = 0
        while (i < lines.size) {
            var line = lines[i++]
            if (!line.contains('周') && !dayPattern.containsMatchIn(line)) {
                add(line)
                continue
            }
            var fixed = CourseTextParser.fixNumericOcrTypos(line)
            var match = time.find(fixed)
            if (match == null) {
                for (j in i..minOf(i + 2, lines.lastIndex)) {
                    val candidate = line + " " + lines.subList(i, j + 1).joinToString(" ")
                    val joined = CourseTextParser.fixNumericOcrTypos(candidate)
                    val found = time.find(joined) ?: continue
                    if (found.range.first >= line.length || found.range.last < line.length) break
                    line = candidate
                    fixed = joined
                    match = found
                    i = j + 1
                    break
                }
            }
            if (match == null) {
                add(line)
                continue
            }
            var cursor = 0
            for (m in time.findAll(fixed)) {
                val before = line.substring(cursor, m.range.first).replace(separator, "")
                if (before.isNotBlank() && before !in listOf("上课时间", "时间") && before.any { it.isLetterOrDigit() }) add(before)
                add(m.value)
                cursor = m.range.last + 1
            }
            val tail = line.substring(cursor).trimStart(' ', ']', ')', '>', ',', ';', '|', '/')
            if (tail.isNotBlank()) add(tail)
        }
    }
}
