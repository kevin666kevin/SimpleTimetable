package com.local.simpletimetable.data.backup

import com.local.simpletimetable.data.db.Course
import com.local.simpletimetable.data.db.CourseSlot
import com.local.simpletimetable.data.db.CourseWithSlots
import com.local.simpletimetable.data.db.SectionTime
import com.local.simpletimetable.data.db.Timetable
import com.local.simpletimetable.data.repo.TimetableRepository
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.time.LocalTime

@Serializable
data class BackupPayload(
    val schemaVersion: Int = 1,
    val exportedAt: String,
    val timetables: List<BackupTimetable>,
)

@Serializable
data class BackupTimetable(
    val name: String,
    val startDate: String, // ISO-8601 yyyy-MM-dd
    val totalWeeks: Int = 20,
    val sectionsPerDay: Int = 12,
    val showWeekend: Boolean = true,
    val sectionTimes: List<BackupSectionTime> = emptyList(),
    val courses: List<BackupCourse> = emptyList(),
)

@Serializable
data class BackupSectionTime(
    val sectionIndex: Int,
    val startTime: String, // HH:mm
    val endTime: String,   // HH:mm
)

@Serializable
data class BackupCourse(
    val name: String,
    val teacher: String = "",
    val color: Int,
    val credit: Float? = null,
    val category: String = "",
    val code: String = "",
    val note: String = "",
    val slots: List<BackupSlot> = emptyList(),
)

@Serializable
data class BackupSlot(
    val dayOfWeek: Int,
    val startSection: Int,
    val endSection: Int,
    val weeks: List<Int>,
    val location: String = "",
)

class BackupManager(private val repository: TimetableRepository) {

    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    suspend fun exportAllToJson(): String {
        val timetables = repository.getAllTimetables()
        val backupTimetables = timetables.map { tt ->
            val times = repository.getSectionTimes(tt.id)
            val courses = repository.getCoursesWithSlots(tt.id)
            BackupTimetable(
                name = tt.name,
                startDate = tt.startDate.toString(),
                totalWeeks = tt.totalWeeks,
                sectionsPerDay = tt.sectionsPerDay,
                showWeekend = tt.showWeekend,
                sectionTimes = times.map { st ->
                    BackupSectionTime(
                        sectionIndex = st.sectionIndex,
                        startTime = st.startTime.toString(),
                        endTime = st.endTime.toString(),
                    )
                },
                courses = courses.map { cws ->
                    BackupCourse(
                        name = cws.course.name,
                        teacher = cws.course.teacher,
                        color = cws.course.color,
                        credit = cws.course.credit,
                        category = cws.course.category,
                        code = cws.course.code,
                        note = cws.course.note,
                        slots = cws.slots.map { s ->
                            BackupSlot(
                                dayOfWeek = s.dayOfWeek,
                                startSection = s.startSection,
                                endSection = s.endSection,
                                weeks = s.weeks.sorted(),
                                location = s.location,
                            )
                        },
                    )
                },
            )
        }
        val payload = BackupPayload(
            schemaVersion = 1,
            exportedAt = LocalDate.now().toString(),
            timetables = backupTimetables,
        )
        return json.encodeToString(payload)
    }

    /**
     * Imports timetables from backup JSON.
     * @param replaceAll if true, deletes all existing timetables before importing.
     * @return count of imported timetables and courses.
     */
    suspend fun importFromJson(rawJson: String, replaceAll: Boolean): Pair<Int, Int> {
        val payload = json.decodeFromString<BackupPayload>(rawJson)
        require(payload.timetables.isNotEmpty()) { "备份文件中没有课表数据" }

        if (replaceAll) {
            repository.deleteAllTimetables()
        }

        var importedTimetables = 0
        var importedCourses = 0
        var lastId = 0L

        for (bt in payload.timetables) {
            val parsedDate = runCatching { LocalDate.parse(bt.startDate) }.getOrDefault(LocalDate.now())
            val ttId = repository.createTimetable(
                Timetable(
                    name = bt.name.ifBlank { "导入课表" },
                    startDate = parsedDate,
                    totalWeeks = bt.totalWeeks.coerceIn(1, 30),
                    sectionsPerDay = bt.sectionsPerDay.coerceIn(1, 16),
                    showWeekend = bt.showWeekend,
                ),
                generateDefaultTimes = bt.sectionTimes.isEmpty(),
            )
            if (bt.sectionTimes.isNotEmpty()) {
                val sectionEntities = bt.sectionTimes.mapNotNull { st ->
                    val s = runCatching { LocalTime.parse(st.startTime) }.getOrNull()
                    val e = runCatching { LocalTime.parse(st.endTime) }.getOrNull()
                    if (s != null && e != null) {
                        SectionTime(
                            timetableId = ttId,
                            sectionIndex = st.sectionIndex,
                            startTime = s,
                            endTime = e,
                        )
                    } else null
                }
                if (sectionEntities.isNotEmpty()) {
                    repository.saveSectionTimes(ttId, sectionEntities)
                }
            }
            for (bc in bt.courses) {
                val course = Course(
                    timetableId = ttId,
                    name = bc.name,
                    teacher = bc.teacher,
                    color = bc.color,
                    credit = bc.credit,
                    category = bc.category,
                    code = bc.code,
                    note = bc.note,
                )
                val slots = bc.slots.map { bs ->
                    CourseSlot(
                        dayOfWeek = bs.dayOfWeek.coerceIn(1, 7),
                        startSection = bs.startSection.coerceAtLeast(1),
                        endSection = bs.endSection.coerceAtLeast(bs.startSection),
                        weeks = bs.weeks.toSet(),
                        location = bs.location,
                    )
                }
                repository.saveCourseWithSlots(course, slots)
                importedCourses++
            }
            lastId = ttId
            importedTimetables++
        }

        if (lastId != 0L) {
            repository.switchTimetable(lastId)
        }
        return importedTimetables to importedCourses
    }
}
