package com.local.simpletimetable.ocr

import com.local.simpletimetable.domain.CoursePalette

object CourseTextParser {

    // Matches course code like K100320635_03, CS101001, A123456-01
    private val COURSE_CODE_REGEX = Regex("""(?<![A-Za-z0-9_])([A-Za-z]{1,6}\d{4,}(?:[_-]\d{1,4})?)(?![A-Za-z0-9_])""")

    // Matches credit like 3.5学分, 2 学分
    private val CREDIT_REGEX = Regex("""(\d+(?:\.\d+)?)\s*学分""")

    // Selection badges can be separate OCR rows or share the header with a code and credits.
    private val selectionBadge = Regex("""(?:^|(?<=\s))[\[(【]?\s*(?:已选中|选中|已选|置入|正常|选课成功)(?:正常)?\s*[\])】]?(?=\s|$)""")

    internal fun removeSelectionBadges(line: String): String =
        selectionBadge.replace(line, " ").trim()

    private val CATEGORY_TOKENS = listOf(
        "基础理论必修课", "基础理论选修课", "专业理论必修课", "专业理论选修课",
        "专业必修课", "专业选修课", "通识必修课", "通识选修课", "公共必修课", "公共选修课",
        "普通理论课", "理论必修课", "理论选修课",
        "专业必修", "专业选修", "通识必修", "通识选修", "公共必修", "公共选修",
        "必修课", "选修课", "限选课", "任选课", "公选课",
        "专业课", "通识课", "公共课", "实践课", "实验课", "基础课", "核心课", "理论课",
        "必修", "选修", "限选", "任选", "公选", "考查", "考试",
    )

    private val UI_NOISE_PATTERNS = listOf(
        Regex("""教学日历\s*[vV∨√^>▼▽]?"""),
        Regex("""教学大纲\s*[vV∨√^>▼▽]?"""),
        Regex("""日历\s*[vV∨√^>▼▽]?"""),
        Regex("""大纲\s*[vV∨√^>▼▽]?"""),
        Regex("""(?:置入|正常|退选|重修|已选|待定|查看|详情|课程详情|评教|成绩)"""),
    )

    private val LOCATION_HINT_REGEX = Regex(
        """(>>|校区|院|楼|教\d*|室|馆|厅|场|区|座|栋|层|机房|实验|操场|体育|中心|教室|\d+\s*-\s*\d+|\([a-zA-Z]\)|[A-Za-z]\d{2,4})"""
    )

    private val CARD_BLOCK_HEADER_REGEX = Regex("""^---+\s*卡片\s*\d*\s*---+$""")

    /**
     * Merges OCR bounding-box lines that share the same visual horizontal row,
     * then orders all rows top-to-bottom.
     */
    fun sortAndMergeOcrLines(items: List<OcrLineItem>): List<String> {
        if (items.isEmpty()) return emptyList()
        val sortedByTop = items
            .filter { it.text.isNotBlank() }
            .sortedWith(compareBy({ it.top }, { it.left }))

        val rows = mutableListOf<MutableList<OcrLineItem>>()
        for (item in sortedByTop) {
            val matchingRow = rows.lastOrNull { row ->
                val avgCenterY = row.map { it.centerY }.average()
                val avgHeight = row.map { it.height }.average().coerceAtLeast(12.0)
                kotlin.math.abs(item.centerY - avgCenterY) <= avgHeight * 0.58
            }
            if (matchingRow != null) {
                matchingRow += item
            } else {
                rows += mutableListOf(item)
            }
        }
        return rows.map { row ->
            row.sortedBy { it.left }
                .joinToString(" ") { it.text.trim() }
                .trim()
        }.filter { it.isNotBlank() }
    }

    /**
     * Strict structured parser for a single detected course card box.
     *
     * Inside the middle region (below divider line 1, above divider line 2):
     *   Line 1        -> Course Name
     *   Line 2        -> Teacher (unless it already matches a time slot line)
     *   Next 1..N     -> Time slot line(s)
     *   Remaining     -> Location line(s)
     *
     * Optional [headerLines] (above line 1) only contribute course code and credit.
     * Optional [footerLines] (below line 2) only contribute course category badges.
     */
    fun parseCardBox(
        bodyLines: List<String>,
        headerLines: List<String> = emptyList(),
        footerLines: List<String> = emptyList(),
        maxWeek: Int = 25,
        maxSection: Int = 16,
        existingColors: Collection<Int> = emptyList(),
    ): ParsedCourse? {
        val cleanBody = ScheduleText.rows(
            bodyLines.map { removeSelectionBadges(normalizeLine(it)) }.filter { it.isNotBlank() }
        )
        if (cleanBody.isEmpty()) return null

        // Line 1: Course Name
        val courseName = cleanCourseName(cleanBody[0])
        if (courseName.isBlank()) return null

        var teacher = ""
        val slots = mutableListOf<ParsedSlot>()
        val locations = mutableListOf<String>()

        var cursor = 1
        // Line 2: Teacher (unless the card omitted teacher and jumped straight to time)
        if (cursor < cleanBody.size) {
            val secondLineSlots = ScheduleText.slots(cleanBody[cursor], maxWeek, maxSection)
            if (secondLineSlots.isEmpty()) {
                teacher = cleanTeacher(cleanBody[cursor])
                cursor++
            }
        }

        // Some cards alternate time and room. Keep scanning for times after a room.
        while (cursor < cleanBody.size) {
            val line = cleanBody[cursor++]
            val extracted = ScheduleText.slots(line, maxWeek, maxSection)
            when {
                extracted.isNotEmpty() -> slots += extracted
                slots.isNotEmpty() || looksLikeLocation(line) -> {
                    cleanLocation(line).takeIf { it.isNotBlank() }?.let { locations += it }
                }
                else -> teacher = listOf(teacher, cleanTeacher(line)).filter { it.isNotBlank() }.joinToString(" ")
            }
        }

        // Optional metadata from header (code & credit only)
        var code = ""
        var credit: Float? = null
        for (h in headerLines.map { normalizeLine(it) }) {
            if (code.isBlank()) {
                COURSE_CODE_REGEX.find(h)?.let { code = it.groupValues[1] }
            }
            if (credit == null) {
                CREDIT_REGEX.find(h)?.let { credit = it.groupValues[1].toFloatOrNull() }
            }
        }

        // Optional metadata from footer (category badges only)
        val categories = mutableListOf<String>()
        for (f in footerLines.map { normalizeLine(it) }) {
            categories += extractCategoryBadges(f)
        }

        val pairedSlots = pairSlotsWithLocations(slots, locations)
        val color = CoursePalette.colorForName(courseName, existingColors)

        return ParsedCourse(
            name = courseName,
            teacher = teacher,
            credit = credit,
            category = categories.distinct().joinToString("·"),
            code = code,
            color = color,
            slots = pairedSlots,
            selected = pairedSlots.isNotEmpty(),
        )
    }

    /**
     * Parses raw text edited or pasted by the user.
     * Supports structured "--- 卡片 N ---" blocks generated by card OCR as well as free-form card text.
     */
    fun parseFromRawText(rawText: String, maxWeek: Int = 25, maxSection: Int = 16): List<ParsedCourse> {
        val rawLines = rawText.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (rawLines.isEmpty()) return emptyList()

        // If structured card markers exist, split strictly by card block and parse each with parseCardBox
        if (rawLines.any { CARD_BLOCK_HEADER_REGEX.matches(it) }) {
            val blocks = mutableListOf<MutableList<String>>()
            for (line in rawLines) {
                if (CARD_BLOCK_HEADER_REGEX.matches(line)) {
                    blocks.add(mutableListOf())
                } else {
                    if (blocks.isEmpty()) blocks.add(mutableListOf())
                    blocks.last().add(line)
                }
            }
            val usedColors = mutableSetOf<Int>()
            return blocks.mapNotNull { blockLines ->
                val headerMeta = mutableListOf<String>()
                val footerMeta = mutableListOf<String>()
                val body = mutableListOf<String>()
                for (l in blockLines) {
                    when {
                        l.startsWith("代码:") || l.startsWith("代码：") || l.startsWith("学分:") || l.startsWith("学分：") -> {
                            headerMeta += l
                        }
                        l.startsWith("性质:") || l.startsWith("性质：") -> {
                            footerMeta += l.substringAfter(':').substringAfter('：').trim()
                        }
                        else -> body += l
                    }
                }
                parseCardBox(
                    bodyLines = body,
                    headerLines = headerMeta,
                    footerLines = footerMeta,
                    maxWeek = maxWeek,
                    maxSection = maxSection,
                    existingColors = usedColors,
                )?.also { usedColors += it.color }
            }
        }

        return parseLines(rawLines, maxWeek, maxSection)
    }

    fun parseLines(rawLines: List<String>, maxWeek: Int = 25, maxSection: Int = 16): List<ParsedCourse> {
        val normalizedLines = ScheduleText.rows(rawLines.map { normalizeLine(it) }.filter { it.isNotBlank() })
        if (normalizedLines.isEmpty()) return emptyList()

        val builders = mutableListOf<CardBuilder>()
        var current = CardBuilder()

        fun flushCurrent() {
            if (current.hasAnyContent()) {
                builders += current
                current = CardBuilder()
            }
        }

        for (rawLine in normalizedLines) {
            var working = rawLine

            // 1. Check for course code
            val codeMatch = COURSE_CODE_REGEX.find(working)
            if (codeMatch != null) {
                if (current.name.isNotBlank() || current.slots.isNotEmpty() || current.code.isNotBlank()) {
                    flushCurrent()
                }
                current.code = codeMatch.groupValues[1]
                working = working.removeRange(codeMatch.range).trim()
            }

            // 2. Extract credit
            val creditMatch = CREDIT_REGEX.find(working)
            if (creditMatch != null) {
                if (current.slots.isNotEmpty() && current.credit != null && current.footerSeen) {
                    flushCurrent()
                }
                current.credit = creditMatch.groupValues[1].toFloatOrNull()
                working = working.removeRange(creditMatch.range).trim()
            }

            working = removeSelectionBadges(working)
            // 3. Extract category badges preserving left-to-right order
            var foundFooterOrMeta = false
            val (strippedCats, remainingAfterCat) = stripCategoryBadges(working)
            if (strippedCats.isNotEmpty()) {
                current.categories += strippedCats
                working = remainingAfterCat
                if (current.slots.isNotEmpty()) foundFooterOrMeta = true
            }

            // 4. Strip pure UI noise tokens
            val beforeNoise = working
            for (pattern in UI_NOISE_PATTERNS) {
                working = pattern.replace(working, " ").trim()
            }
            if (working != beforeNoise && current.slots.isNotEmpty() && working.isEmpty()) {
                foundFooterOrMeta = true
            }
            if (foundFooterOrMeta) {
                current.footerSeen = true
            }

            working = working.trim(' ', '\t', '|', '/', '·', '•', '-', '_', 'v', 'V', '∨')
            if (working.isBlank()) continue

            // 5. Try to extract time slot(s)
            val extractedSlots = ScheduleText.slots(working, maxWeek, maxSection)
            if (extractedSlots.isNotEmpty()) {
                if (current.footerSeen) {
                    flushCurrent()
                }
                current.slots += extractedSlots
                continue
            }

            // 6. Classify remaining semantic line
            if (current.slots.isEmpty()) {
                if (current.name.isBlank()) {
                    val cleanedName = cleanCourseName(working)
                    if (cleanedName.isNotBlank()) current.name = cleanedName
                } else if (current.teacher.isBlank()) {
                    val cleanedTeacher = cleanTeacher(working)
                    if (cleanedTeacher.isNotBlank()) current.teacher = cleanedTeacher
                } else {
                    val cleanedExtra = cleanTeacher(working)
                    if (cleanedExtra.isNotBlank()) {
                        current.teacher = "${current.teacher} $cleanedExtra".trim()
                    }
                }
            } else {
                val expectedMoreLocations = current.locations.size < current.slots.size
                val looksLikeLoc = looksLikeLocation(working)

                if (current.footerSeen || (!expectedMoreLocations && !looksLikeLoc) || (!expectedMoreLocations && current.locations.isNotEmpty())) {
                    flushCurrent()
                    val cleanedName = cleanCourseName(working)
                    if (cleanedName.isNotBlank()) current.name = cleanedName
                } else {
                    val cleanedLoc = cleanLocation(working)
                    if (cleanedLoc.isNotBlank()) current.locations += cleanedLoc
                }
            }
        }

        flushCurrent()

        val usedColors = mutableSetOf<Int>()
        return builders.mapNotNull { b ->
            if (b.slots.isEmpty() && b.name.isBlank()) return@mapNotNull null
            val finalName = b.name.ifBlank { b.code.ifBlank { "未识别课程" } }
            val pairedSlots = pairSlotsWithLocations(b.slots, b.locations)
            val color = CoursePalette.colorForName(finalName, usedColors)
            usedColors += color
            ParsedCourse(
                name = finalName,
                teacher = b.teacher,
                credit = b.credit,
                category = b.categories.distinct().joinToString("·"),
                code = b.code,
                color = color,
                slots = pairedSlots,
                selected = pairedSlots.isNotEmpty() && b.name.isNotBlank(),
            )
        }
    }

    private fun extractCategoryBadges(line: String): List<String> = stripCategoryBadges(line).first

    private fun stripCategoryBadges(line: String): Pair<List<String>, String> {
        var working = line
        val matched = mutableListOf<Pair<Int, String>>()
        for (token in CATEGORY_TOKENS) {
            val idx = working.indexOf(token)
            if (idx >= 0) {
                val beforeOk = idx == 0 || working[idx - 1].isWhitespace() || working[idx - 1] in ",，/|·[]()【】"
                val afterIdx = idx + token.length
                val afterOk = afterIdx == working.length || working[afterIdx].isWhitespace() || working[afterIdx] in ",，/|·[]()【】"
                if (beforeOk && afterOk) {
                    val origPos = line.indexOf(token)
                    matched += (if (origPos >= 0) origPos else idx) to token
                    working = (working.substring(0, idx) + " " + working.substring(afterIdx)).trim()
                }
            }
        }
        return matched.sortedBy { it.first }.map { it.second } to working
    }

    private fun pairSlotsWithLocations(
        slots: List<ParsedSlot>,
        locations: List<String>,
    ): List<ParsedSlot> {
        if (slots.isEmpty()) return emptyList()
        if (locations.isEmpty()) return slots
        return when {
            locations.size == slots.size -> slots.mapIndexed { idx, s -> s.copy(location = locations[idx]) }
            locations.size == 1 -> slots.map { it.copy(location = locations.first()) }
            else -> slots.mapIndexed { idx, s ->
                s.copy(location = locations.getOrElse(idx) { "" })
            }
        }
    }

    internal fun normalizeLine(input: String): String {
        val sb = StringBuilder(input.length)
        for (ch in input) {
            val mapped = when {
                ch in '\uFF01'..'\uFF5E' -> (ch.code - 0xFEE0).toChar()
                ch == '\u3000' -> ' '
                ch == '》' -> '>'
                ch == '»' -> '>'
                ch == '›' -> '>'
                ch == '→' -> '>'
                ch == '⇒' -> '>'
                ch == '－' || ch == '–' || ch == '—' || ch == '～' -> '-'
                ch == '，' -> ','
                ch == '（' -> '('
                ch == '）' -> ')'
                else -> ch
            }
            sb.append(mapped)
        }
        var s = sb.toString()
        s = s.replace(Regex(""">\s+>"""), ">>")
        s = s.replace(Regex("""\s+"""), " ").trim()
        return s
    }

    internal fun fixNumericOcrTypos(segment: String): String {
        var s = segment
        repeat(2) {
            s = s.replace(Regex("""(?<=[\d,\-~第\s])[Oo](?=[\d,\-~周节\s]|$)"""), "0")
            s = s.replace(Regex("""(?<=^|[\d,\-~第\s])[lI|](?=[\d,\-~周节])"""), "1")
            s = s.replace(Regex("""(?<=[\d,\-~])[lI|](?=[\d,\-~周节\s]|$)"""), "1")
        }
        return s
    }

    private fun cleanCourseName(raw: String): String {
        var s = raw.trim()
        s = s.replace(Regex("""^[^\p{L}\p{N}]+"""), "")
        s = s.replace(Regex("""^[目日旦口回自白E89OoLl@#*]\s+(?=[\u4e00-\u9fa5A-Za-z])"""), "")
        s = s.replace(Regex("""^(?:课程名称|课程名|课程)\s*[:：]\s*"""), "")
        return s.trim()
    }

    private fun cleanTeacher(raw: String): String {
        var s = raw.trim()
        s = s.replace(Regex("""^[^\p{L}\p{N}]+"""), "")
        s = s.replace(Regex("""^[89OoQ●○人&]\s+(?=[\u4e00-\u9fa5A-Za-z])"""), "")
        s = s.replace(Regex("""^(?:任课教师|授课教师|教师|老师)\s*[:：]\s*"""), "")
        s = s.replace('*', ' ').replace('＊', ' ')
        return s.replace(Regex("""\s+"""), " ").trim()
    }

    private fun cleanLocation(raw: String): String {
        var s = raw.trim()
        s = s.replace(Regex("""^[^\p{L}\p{N}]+"""), "")
        s = s.replace(Regex("""^[9QqOo●○•♥♡📍📌]\s+(?=[\u4e00-\u9fa5A-Za-z])"""), "")
        s = s.replace(Regex("""^[9QqOo](?=[\u4e00-\u9fa5]{2,}(?![号楼教栋层室]))"""), "")
        s = s.replace(Regex("""^(?:上课地点|地点|教室)\s*[:：]\s*"""), "")
        s = s.replace(Regex("""-\s*>+\s*"""), "-")
        s = s.replace(Regex("""\s*>+\s*"""), " ")
        return s.replace(Regex("""\s+"""), " ").trim()
    }

    private fun looksLikeLocation(line: String): Boolean {
        return LOCATION_HINT_REGEX.containsMatchIn(line)
    }

    private class CardBuilder {
        var code: String = ""
        var name: String = ""
        var teacher: String = ""
        var credit: Float? = null
        val categories: MutableList<String> = mutableListOf()
        val slots: MutableList<ParsedSlot> = mutableListOf()
        val locations: MutableList<String> = mutableListOf()
        var footerSeen: Boolean = false

        fun hasAnyContent(): Boolean =
            code.isNotBlank() || name.isNotBlank() || slots.isNotEmpty()
    }
}
