package com.local.simpletimetable.data.backup

import com.local.simpletimetable.data.db.SectionTime
import com.local.simpletimetable.domain.CoursePalette
import com.local.simpletimetable.domain.DefaultScheduleTemplates
import com.local.simpletimetable.domain.WeekCalculator
import com.local.simpletimetable.ocr.ParsedCourse
import com.local.simpletimetable.ocr.ParsedSlot
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlin.math.abs

data class IcsImportPreview(
    val calendarName: String,
    val inferredStartDate: LocalDate,
    val inferredTotalWeeks: Int,
    val inferredMaxSection: Int,
    val hasWeekend: Boolean,
    val courses: List<ParsedCourse>,
    val totalEventCount: Int,
)

object IcsImporter {

    private val UTC_DT_FMT = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'")
    private val LOCAL_DT_FMT = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")
    private val DATE_ONLY_FMT = DateTimeFormatter.ofPattern("yyyyMMdd")

    private val SECTION_REGEX = Regex("""第?\s*(\d{1,2})\s*(?:[-~—–至到]\s*(\d{1,2}))?\s*节""")
    private val CREDIT_REGEX = Regex("""学分\s*[:：]\s*(\d+(?:\.\d+)?)""")

    private data class RawEvent(
        var summary: String = "",
        var dtStartRaw: String = "",
        var dtStartParams: Map<String, String> = emptyMap(),
        var dtEndRaw: String = "",
        var dtEndParams: Map<String, String> = emptyMap(),
        var rrule: String = "",
        var location: String = "",
        var description: String = "",
        val exDates: MutableList<Pair<String, Map<String, String>>> = mutableListOf(),
    )

    private data class ExpandedOccurrence(
        val summary: String,
        val start: ZonedDateTime,
        val end: ZonedDateTime,
        val startSection: Int,
        val endSection: Int,
        val location: String,
        val teacher: String,
        val credit: Float?,
        val category: String,
        val note: String,
    )

    private data class SlotGroupKey(
        val dayOfWeek: Int,
        val startSection: Int,
        val endSection: Int,
        val location: String,
    )

    fun parseIcs(
        icsContent: String,
        fallbackName: String = "导入日历课表",
        referenceSectionTimes: List<SectionTime> = emptyList(),
        fixedStartDate: LocalDate? = null,
        defaultZone: ZoneId = ZoneId.systemDefault(),
    ): IcsImportPreview {
        val unfoldedLines = unfoldLines(icsContent)
        var calName = ""
        val rawEvents = mutableListOf<RawEvent>()

        var currentEvent: RawEvent? = null
        var inAlarm = false

        for (line in unfoldedLines) {
            val trimmed = line.trim()
            if (trimmed.isEmpty()) continue

            when {
                trimmed.equals("BEGIN:VEVENT", ignoreCase = true) -> {
                    currentEvent = RawEvent()
                    inAlarm = false
                }
                trimmed.equals("END:VEVENT", ignoreCase = true) -> {
                    currentEvent?.let { if (it.summary.isNotBlank() && it.dtStartRaw.isNotBlank()) rawEvents += it }
                    currentEvent = null
                    inAlarm = false
                }
                trimmed.equals("BEGIN:VALARM", ignoreCase = true) -> {
                    inAlarm = true
                }
                trimmed.equals("END:VALARM", ignoreCase = true) -> {
                    inAlarm = false
                }
                inAlarm -> continue
                else -> {
                    val colonIdx = line.indexOf(':')
                    if (colonIdx <= 0) continue
                    val left = line.substring(0, colonIdx)
                    val value = line.substring(colonIdx + 1)

                    val parts = left.split(';')
                    val propName = parts.first().uppercase()
                    val params = parts.drop(1).associate { p ->
                        val eq = p.indexOf('=')
                        if (eq > 0) p.substring(0, eq).uppercase() to p.substring(eq + 1)
                        else p.uppercase() to ""
                    }

                    val ev = currentEvent
                    if (ev == null) {
                        if (propName == "X-WR-CALNAME" && calName.isBlank()) {
                            calName = unescapeIcsText(value).trim()
                        }
                    } else {
                        when (propName) {
                            "SUMMARY" -> ev.summary = unescapeIcsText(value).trim()
                            "DTSTART" -> {
                                ev.dtStartRaw = value.trim()
                                ev.dtStartParams = params
                            }
                            "DTEND" -> {
                                ev.dtEndRaw = value.trim()
                                ev.dtEndParams = params
                            }
                            "RRULE" -> ev.rrule = value.trim()
                            "LOCATION" -> ev.location = unescapeIcsText(value).trim()
                            "DESCRIPTION" -> ev.description = unescapeIcsText(value)
                            "EXDATE" -> {
                                value.split(',').forEach { token ->
                                    if (token.isNotBlank()) ev.exDates += token.trim() to params
                                }
                            }
                        }
                    }
                }
            }
        }

        require(rawEvents.isNotEmpty()) { "日历文件中未找到有效课程事件 (VEVENT)" }

        val refTimes = if (referenceSectionTimes.isNotEmpty()) {
            referenceSectionTimes
        } else {
            DefaultScheduleTemplates.generateDefault(0L, sectionsPerDay = 16)
        }

        val occurrences = mutableListOf<ExpandedOccurrence>()
        for (ev in rawEvents) {
            val startZdt = parseDateTime(ev.dtStartRaw, ev.dtStartParams, defaultZone) ?: continue
            val endZdt = parseDateTime(ev.dtEndRaw, ev.dtEndParams, startZdt.zone)
                ?: startZdt.plusMinutes(90)

            val parsedMeta = extractEventMetadata(
                location = ev.location,
                description = ev.description,
                startTime = startZdt.toLocalTime(),
                endTime = endZdt.toLocalTime(),
                refTimes = refTimes,
            )

            val excludedDates = ev.exDates.mapNotNull { (raw, params) ->
                parseDateTime(raw, params, startZdt.zone)?.toLocalDate()
            }.toSet()

            val expandedStarts = expandRrule(startZdt, ev.rrule)
                .filter { it.toLocalDate() !in excludedDates }

            val durationMinutes = ChronoUnit.MINUTES.between(startZdt, endZdt).coerceAtLeast(1)
            for (occStart in expandedStarts) {
                occurrences += ExpandedOccurrence(
                    summary = ev.summary,
                    start = occStart,
                    end = occStart.plusMinutes(durationMinutes),
                    startSection = parsedMeta.startSection,
                    endSection = parsedMeta.endSection,
                    location = parsedMeta.location,
                    teacher = parsedMeta.teacher,
                    credit = parsedMeta.credit,
                    category = parsedMeta.category,
                    note = parsedMeta.note,
                )
            }
        }

        require(occurrences.isNotEmpty()) { "未能从日历中展开有效的课程日期" }

        val earliestDate = occurrences.minOf { it.start.toLocalDate() }
        val latestDate = occurrences.maxOf { it.start.toLocalDate() }
        val baseMonday = WeekCalculator.normalizeToMonday(fixedStartDate ?: earliestDate)

        // Group occurrences by course name, then merge identical (dayOfWeek, startSection, endSection, location)
        val byCourse = linkedMapOf<String, MutableList<ExpandedOccurrence>>()
        for (occ in occurrences) {
            byCourse.getOrPut(occ.summary) { mutableListOf() } += occ
        }

        val usedColors = mutableSetOf<Int>()
        val courses = mutableListOf<ParsedCourse>()
        var maxWeekSeen = 1
        var maxSectionSeen = 1
        var hasWeekend = false

        for ((courseName, courseOccs) in byCourse) {
            val slotBuckets = linkedMapOf<SlotGroupKey, MutableSet<Int>>()
            var teacher = ""
            var credit: Float? = null
            var category = ""
            var note = ""

            for (occ in courseOccs) {
                if (teacher.isBlank() && occ.teacher.isNotBlank()) teacher = occ.teacher
                if (credit == null && occ.credit != null) credit = occ.credit
                if (category.isBlank() && occ.category.isNotBlank()) category = occ.category
                if (note.isBlank() && occ.note.isNotBlank()) note = occ.note

                val week = WeekCalculator.weekOfDate(baseMonday, occ.start.toLocalDate())
                if (week !in 1..30) continue
                val dow = occ.start.dayOfWeek.value
                if (dow >= 6) hasWeekend = true
                if (week > maxWeekSeen) maxWeekSeen = week
                if (occ.endSection > maxSectionSeen) maxSectionSeen = occ.endSection

                val key = SlotGroupKey(
                    dayOfWeek = dow,
                    startSection = occ.startSection,
                    endSection = occ.endSection,
                    location = occ.location,
                )
                slotBuckets.getOrPut(key) { linkedSetOf() } += week
            }

            if (slotBuckets.isEmpty()) continue

            val slots = slotBuckets.entries
                .sortedWith(compareBy({ it.key.dayOfWeek }, { it.key.startSection }, { it.key.endSection }))
                .map { (key, weeks) ->
                    ParsedSlot(
                        dayOfWeek = key.dayOfWeek,
                        startSection = key.startSection,
                        endSection = key.endSection,
                        weeks = weeks.toSet(),
                        location = key.location,
                    )
                }

            val color = CoursePalette.colorForName(courseName, usedColors)
            usedColors += color
            courses += ParsedCourse(
                name = courseName,
                teacher = teacher,
                credit = credit,
                category = category,
                color = color,
                note = note,
                slots = slots,
            )
        }

        require(courses.isNotEmpty()) { "未解析出符合学期周次范围内的课程" }

        val inferredSpanWeeks = WeekCalculator.weekOfDate(baseMonday, latestDate).coerceIn(1, 30)
        return IcsImportPreview(
            calendarName = calName.ifBlank { fallbackName },
            inferredStartDate = baseMonday,
            inferredTotalWeeks = maxOf(inferredSpanWeeks, maxWeekSeen).coerceIn(1, 30),
            inferredMaxSection = maxSectionSeen.coerceIn(1, 16),
            hasWeekend = hasWeekend,
            courses = courses,
            totalEventCount = rawEvents.size,
        )
    }

    private data class EventMeta(
        val startSection: Int,
        val endSection: Int,
        val location: String,
        val teacher: String,
        val credit: Float?,
        val category: String,
        val note: String,
    )

    private fun extractEventMetadata(
        location: String,
        description: String,
        startTime: LocalTime,
        endTime: LocalTime,
        refTimes: List<SectionTime>,
    ): EventMeta {
        val descLines = description
            .replace("\r\n", "\n")
            .lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        var startSec: Int? = null
        var endSec: Int? = null
        var teacher = ""
        var credit: Float? = null
        var category = ""
        var note = ""
        val plainLines = mutableListOf<String>()

        for (line in descLines) {
            if (startSec == null) {
                val secMatch = SECTION_REGEX.find(line)
                if (secMatch != null) {
                    val s = secMatch.groupValues[1].toIntOrNull()
                    val e = secMatch.groupValues[2].toIntOrNull() ?: s
                    if (s != null && e != null) {
                        startSec = minOf(s, e).coerceIn(1, 16)
                        endSec = maxOf(s, e).coerceIn(startSec!!, 16)
                    }
                    // If the line only contained week + section info, don't treat as plain location/teacher
                    val remainder = SECTION_REGEX.replace(line, "")
                        .replace(Regex("""第\d+周"""), "")
                        .trim()
                    if (remainder.isEmpty()) continue
                }
            }

            when {
                line.startsWith("教师:") || line.startsWith("教师：") ||
                    line.startsWith("老师:") || line.startsWith("老师：") -> {
                    teacher = line.substringAfter(':').substringAfter('：').trim()
                }
                CREDIT_REGEX.containsMatchIn(line) -> {
                    credit = CREDIT_REGEX.find(line)?.groupValues?.get(1)?.toFloatOrNull()
                }
                line.startsWith("性质:") || line.startsWith("性质：") -> {
                    category = line.substringAfter(':').substringAfter('：').trim()
                }
                line.startsWith("备注:") || line.startsWith("备注：") -> {
                    note = line.substringAfter(':').substringAfter('：').trim()
                }
                else -> plainLines += line
            }
        }

        // Resolve clean location & teacher from WakeUp-style description or LOCATION field.
        // WakeUp puts: LOCATION = "<room> <teacher>", DESCRIPTION = "第1 - 2节\n<room>\n<teacher>"
        var cleanLocation = location.trim()
        if (plainLines.size >= 2 && teacher.isBlank()) {
            val candLoc = plainLines[0]
            val candTeacher = plainLines[1]
            if (cleanLocation.isBlank() ||
                cleanLocation.startsWith(candLoc) && cleanLocation.endsWith(candTeacher)
            ) {
                cleanLocation = candLoc
                teacher = candTeacher
            } else if (cleanLocation == candLoc) {
                teacher = candTeacher
            }
        } else if (plainLines.size == 1) {
            val only = plainLines[0]
            if (cleanLocation.isBlank()) {
                cleanLocation = only
            } else if (teacher.isBlank() && only != cleanLocation) {
                // If LOCATION contains "<room> <teacher>" and only line is teacher or room
                if (cleanLocation.endsWith(only) && cleanLocation.length > only.length) {
                    cleanLocation = cleanLocation.removeSuffix(only).trim()
                    teacher = only
                } else if (!cleanLocation.contains(only)) {
                    teacher = only
                }
            }
        }

        // Fallback section inference from startTime/endTime if description didn't specify sections
        if (startSec == null || endSec == null) {
            val (inferredStart, inferredEnd) = inferSectionsFromClockTime(startTime, endTime, refTimes)
            startSec = inferredStart
            endSec = inferredEnd
        }

        return EventMeta(
            startSection = startSec,
            endSection = endSec,
            location = cleanLocation,
            teacher = teacher,
            credit = credit,
            category = category,
            note = note,
        )
    }

    private fun inferSectionsFromClockTime(
        startTime: LocalTime,
        endTime: LocalTime,
        refTimes: List<SectionTime>,
    ): Pair<Int, Int> {
        val sorted = refTimes.sortedBy { it.sectionIndex }
        if (sorted.isEmpty()) return 1 to 2

        val startSec = sorted.minBy { abs(ChronoUnit.MINUTES.between(it.startTime, startTime)) }.sectionIndex
        val endCandidate = sorted
            .filter { it.sectionIndex >= startSec }
            .minByOrNull { abs(ChronoUnit.MINUTES.between(it.endTime, endTime)) }
            ?.sectionIndex ?: startSec
        return startSec to maxOf(startSec, endCandidate)
    }

    private fun expandRrule(dtStart: ZonedDateTime, rrule: String): List<ZonedDateTime> {
        if (rrule.isBlank()) return listOf(dtStart)

        val parts = rrule.split(';').mapNotNull { token ->
            val eq = token.indexOf('=')
            if (eq > 0) token.substring(0, eq).uppercase() to token.substring(eq + 1).trim()
            else null
        }.toMap()

        val freq = parts["FREQ"]?.uppercase() ?: return listOf(dtStart)
        val interval = parts["INTERVAL"]?.toIntOrNull()?.coerceAtLeast(1) ?: 1
        val countLimit = parts["COUNT"]?.toIntOrNull()?.coerceIn(1, 60)
        val untilRaw = parts["UNTIL"]
        val untilInstant = untilRaw?.let { parseUntilInstant(it, dtStart.zone) }
        val byDays = parts["BYDAY"]?.split(',')?.mapNotNull { parseIcsDayOfWeek(it) }.orEmpty()

        val maxItems = countLimit ?: 60
        val result = mutableListOf<ZonedDateTime>()

        when (freq) {
            "WEEKLY" -> {
                if (byDays.isEmpty()) {
                    var cursor = dtStart
                    while (result.size < maxItems) {
                        if (untilInstant != null && cursor.toInstant().isAfter(untilInstant)) break
                        result += cursor
                        cursor = cursor.plusWeeks(interval.toLong())
                    }
                } else {
                    val weekStartMonday = WeekCalculator.normalizeToMonday(dtStart.toLocalDate())
                    var weekStep = 0L
                    while (result.size < maxItems && weekStep < 60L) {
                        val monday = weekStartMonday.plusWeeks(weekStep * interval)
                        var hitUntil = false
                        for (dow in byDays.sortedBy { it.value }) {
                            val date = monday.plusDays((dow.value - 1).toLong())
                            val candidate = ZonedDateTime.of(date, dtStart.toLocalTime(), dtStart.zone)
                            if (candidate.isBefore(dtStart)) continue
                            if (untilInstant != null && candidate.toInstant().isAfter(untilInstant)) {
                                hitUntil = true
                                break
                            }
                            result += candidate
                            if (result.size >= maxItems) break
                        }
                        if (hitUntil) break
                        weekStep++
                    }
                }
            }
            "DAILY" -> {
                var cursor = dtStart
                while (result.size < maxItems) {
                    if (untilInstant != null && cursor.toInstant().isAfter(untilInstant)) break
                    result += cursor
                    cursor = cursor.plusDays(interval.toLong())
                }
            }
            else -> result += dtStart
        }

        return if (result.isEmpty()) listOf(dtStart) else result
    }

    private fun parseDateTime(
        raw: String,
        params: Map<String, String>,
        defaultZone: ZoneId,
    ): ZonedDateTime? {
        if (raw.isBlank()) return null
        val tzid = params["TZID"]?.trim('"')
        val targetZone = if (!tzid.isNullOrBlank()) {
            runCatching { ZoneId.of(tzid) }.getOrDefault(defaultZone)
        } else {
            defaultZone
        }
        return when {
            raw.endsWith("Z", ignoreCase = true) && raw.length >= 16 -> {
                runCatching {
                    val ldt = LocalDateTime.parse(raw.uppercase(), UTC_DT_FMT)
                    ldt.atOffset(ZoneOffset.UTC).atZoneSameInstant(targetZone)
                }.getOrNull()
            }
            raw.contains('T', ignoreCase = true) && raw.length >= 15 -> {
                runCatching {
                    val ldt = LocalDateTime.parse(raw.uppercase(), LOCAL_DT_FMT)
                    ZonedDateTime.of(ldt, targetZone)
                }.getOrNull()
            }
            raw.length == 8 -> {
                runCatching {
                    val ld = LocalDate.parse(raw, DATE_ONLY_FMT)
                    ZonedDateTime.of(ld, LocalTime.of(8, 0), targetZone)
                }.getOrNull()
            }
            else -> null
        }
    }

    private fun parseUntilInstant(raw: String, zone: ZoneId): java.time.Instant? {
        return when {
            raw.endsWith("Z", ignoreCase = true) && raw.length >= 16 -> {
                runCatching {
                    LocalDateTime.parse(raw.uppercase(), UTC_DT_FMT).toInstant(ZoneOffset.UTC)
                }.getOrNull()
            }
            raw.contains('T', ignoreCase = true) && raw.length >= 15 -> {
                runCatching {
                    ZonedDateTime.of(LocalDateTime.parse(raw.uppercase(), LOCAL_DT_FMT), zone).toInstant()
                }.getOrNull()
            }
            raw.length == 8 -> {
                runCatching {
                    ZonedDateTime.of(LocalDate.parse(raw, DATE_ONLY_FMT), LocalTime.MAX, zone).toInstant()
                }.getOrNull()
            }
            else -> null
        }
    }

    private fun parseIcsDayOfWeek(token: String): DayOfWeek? = when (token.trim().uppercase().takeLast(2)) {
        "MO" -> DayOfWeek.MONDAY
        "TU" -> DayOfWeek.TUESDAY
        "WE" -> DayOfWeek.WEDNESDAY
        "TH" -> DayOfWeek.THURSDAY
        "FR" -> DayOfWeek.FRIDAY
        "SA" -> DayOfWeek.SATURDAY
        "SU" -> DayOfWeek.SUNDAY
        else -> null
    }

    private fun unfoldLines(raw: String): List<String> {
        val normalized = raw.replace("\r\n", "\n").replace("\r", "\n")
        val unfolded = normalized.replace(Regex("""\n[ \t]"""), "")
        return unfolded.split('\n')
    }

    private fun unescapeIcsText(text: String): String {
        val sb = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            val ch = text[i]
            if (ch == '\\' && i + 1 < text.length) {
                when (text[i + 1]) {
                    'n', 'N' -> sb.append('\n')
                    ',' -> sb.append(',')
                    ';' -> sb.append(';')
                    '\\' -> sb.append('\\')
                    else -> sb.append(text[i + 1])
                }
                i += 2
            } else {
                sb.append(ch)
                i++
            }
        }
        return sb.toString()
    }
}
