package com.local.simpletimetable.data.repo

import com.local.simpletimetable.data.db.AppDatabase
import com.local.simpletimetable.data.db.Course
import com.local.simpletimetable.data.db.CourseSlot
import com.local.simpletimetable.data.db.CourseWithSlots
import com.local.simpletimetable.data.db.SectionTime
import com.local.simpletimetable.data.db.Timetable
import com.local.simpletimetable.data.prefs.SettingsStore
import com.local.simpletimetable.domain.CoursePalette
import com.local.simpletimetable.domain.DefaultScheduleTemplates
import com.local.simpletimetable.domain.WeekCalculator
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import java.time.LocalDate

class TimetableRepository(
    private val db: AppDatabase,
    private val settingsStore: SettingsStore,
    private val onDataChanged: suspend () -> Unit = {},
) {
    private val timetableDao = db.timetableDao()
    private val courseDao = db.courseDao()
    private val sectionTimeDao = db.sectionTimeDao()

    val allTimetablesFlow: Flow<List<Timetable>> = timetableDao.observeAll()

    @OptIn(ExperimentalCoroutinesApi::class)
    val activeTimetableFlow: Flow<Timetable?> = settingsStore.settingsFlow
        .map { it.currentTimetableId }
        .flatMapLatest { id ->
            if (id > 0L) {
                timetableDao.observeById(id)
            } else {
                timetableDao.observeAll().map { it.firstOrNull() }
            }
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    val activeCoursesFlow: Flow<List<CourseWithSlots>> = activeTimetableFlow
        .flatMapLatest { tt ->
            if (tt == null) flowOf(emptyList())
            else courseDao.observeCoursesWithSlots(tt.id)
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    val activeSectionTimesFlow: Flow<List<SectionTime>> = activeTimetableFlow
        .flatMapLatest { tt ->
            if (tt == null) flowOf(emptyList())
            else sectionTimeDao.observeByTimetable(tt.id)
        }

    suspend fun ensureDefaultTimetable(): Timetable {
        val existing = timetableDao.getAll()
        if (existing.isNotEmpty()) {
            val savedId = settingsStore.getSettings().currentTimetableId
            val active = existing.firstOrNull { it.id == savedId } ?: existing.first()
            if (active.id != savedId) {
                settingsStore.setCurrentTimetableId(active.id)
            }
            if (sectionTimeDao.getByTimetable(active.id).isEmpty()) {
                sectionTimeDao.insertAll(
                    DefaultScheduleTemplates.generateDefault(active.id, active.sectionsPerDay)
                )
            }
            return active
        }
        val monday = WeekCalculator.normalizeToMonday(LocalDate.now())
        val defaultTt = Timetable(
            name = "我的课表",
            startDate = monday,
            totalWeeks = 20,
            sectionsPerDay = 12,
            showWeekend = true,
        )
        val id = createTimetable(defaultTt, generateDefaultTimes = true)
        settingsStore.setCurrentTimetableId(id)
        return defaultTt.copy(id = id)
    }

    suspend fun getAllTimetables(): List<Timetable> = timetableDao.getAll()

    suspend fun getActiveTimetable(): Timetable = ensureDefaultTimetable()

    suspend fun getTimetable(id: Long): Timetable? = timetableDao.getById(id)

    suspend fun getCoursesWithSlots(timetableId: Long): List<CourseWithSlots> =
        courseDao.getCoursesWithSlots(timetableId)

    suspend fun getCourseWithSlots(courseId: Long): CourseWithSlots? =
        courseDao.getCourseWithSlots(courseId)

    suspend fun getSectionTimes(timetableId: Long): List<SectionTime> =
        sectionTimeDao.getByTimetable(timetableId)

    fun observeSectionTimes(timetableId: Long): Flow<List<SectionTime>> =
        sectionTimeDao.observeByTimetable(timetableId)

    suspend fun createTimetable(
        timetable: Timetable,
        generateDefaultTimes: Boolean = true,
    ): Long {
        val normalized = timetable.copy(
            startDate = WeekCalculator.normalizeToMonday(timetable.startDate),
            totalWeeks = timetable.totalWeeks.coerceIn(1, 30),
            sectionsPerDay = timetable.sectionsPerDay.coerceIn(1, 16),
        )
        val id = timetableDao.insert(normalized)
        if (generateDefaultTimes) {
            sectionTimeDao.insertAll(
                buildInitialSectionTimes(id, normalized.sectionsPerDay)
            )
        }
        onDataChanged()
        return id
    }

    private suspend fun buildInitialSectionTimes(timetableId: Long, sectionsPerDay: Int): List<SectionTime> {
        val saved = settingsStore.getSavedDefaultSectionTimes(timetableId)
        val fallback = DefaultScheduleTemplates.generateDefault(timetableId, sectionsPerDay)
        if (saved.isEmpty()) return fallback
        val savedMap = saved.associateBy { it.sectionIndex }
        return (1..sectionsPerDay).map { idx ->
            savedMap[idx] ?: fallback.first { it.sectionIndex == idx }
        }
    }

    suspend fun updateTimetable(timetable: Timetable) {
        val normalized = timetable.copy(
            startDate = WeekCalculator.normalizeToMonday(timetable.startDate),
            totalWeeks = timetable.totalWeeks.coerceIn(1, 30),
            sectionsPerDay = timetable.sectionsPerDay.coerceIn(1, 16),
        )
        timetableDao.update(normalized)
        // Ensure section times cover the updated sectionsPerDay
        val currentTimes = sectionTimeDao.getByTimetable(normalized.id)
        if (currentTimes.size < normalized.sectionsPerDay) {
            val defaults = DefaultScheduleTemplates.generateDefault(
                normalized.id,
                normalized.sectionsPerDay,
            )
            val existingMap = currentTimes.associateBy { it.sectionIndex }
            val merged = (1..normalized.sectionsPerDay).map { idx ->
                existingMap[idx] ?: defaults.first { it.sectionIndex == idx }
            }
            sectionTimeDao.replaceForTimetable(normalized.id, merged)
        } else if (currentTimes.size > normalized.sectionsPerDay) {
            sectionTimeDao.replaceForTimetable(
                normalized.id,
                currentTimes.filter { it.sectionIndex <= normalized.sectionsPerDay },
            )
        }
        onDataChanged()
    }

    suspend fun deleteTimetable(timetable: Timetable) {
        timetableDao.delete(timetable)
        val remaining = timetableDao.getAll()
        if (remaining.isEmpty()) {
            ensureDefaultTimetable()
        } else {
            val currentId = settingsStore.getSettings().currentTimetableId
            if (currentId == timetable.id) {
                settingsStore.setCurrentTimetableId(remaining.first().id)
            }
        }
        onDataChanged()
    }

    suspend fun deleteAllTimetables() {
        timetableDao.deleteAll()
    }

    suspend fun switchTimetable(timetableId: Long) {
        settingsStore.setCurrentTimetableId(timetableId)
        onDataChanged()
    }

    suspend fun saveSectionTimes(timetableId: Long, times: List<SectionTime>) {
        sectionTimeDao.replaceForTimetable(timetableId, times.map { it.copy(timetableId = timetableId) })
        onDataChanged()
    }

    suspend fun saveSectionTimesAsDefault(timetableId: Long, times: List<SectionTime>) {
        val normalized = times.map { it.copy(timetableId = timetableId) }.sortedBy { it.sectionIndex }
        sectionTimeDao.replaceForTimetable(timetableId, normalized)
        settingsStore.saveDefaultSectionTimes(normalized)
        onDataChanged()
    }

    suspend fun applySavedDefaultSectionTimes(timetableId: Long, sectionsPerDay: Int): Boolean {
        val saved = settingsStore.getSavedDefaultSectionTimes(timetableId)
        if (saved.isEmpty()) return false
        val merged = buildInitialSectionTimes(timetableId, sectionsPerDay)
        sectionTimeDao.replaceForTimetable(timetableId, merged)
        onDataChanged()
        return true
    }

    suspend fun clearCoursesInTimetable(timetableId: Long): Int {
        val deleted = courseDao.deleteCoursesByTimetable(timetableId)
        onDataChanged()
        return deleted
    }

    suspend fun saveCourseWithSlots(course: Course, slots: List<CourseSlot>): Long {
        val id = courseDao.upsertCourseWithSlots(course, slots)
        onDataChanged()
        return id
    }

    suspend fun deleteCourse(courseId: Long) {
        courseDao.deleteCourseById(courseId)
        onDataChanged()
    }

    /**
     * Imports a list of courses into [timetableId].
     * When [mergeByName] is true, courses matching an existing name in the timetable have
     * their new non-duplicate slots merged into the existing course.
     */
    suspend fun importCourses(
        timetableId: Long,
        items: List<Pair<Course, List<CourseSlot>>>,
        mergeByName: Boolean = true,
    ): Int {
        var existingColors = courseDao.getCoursesWithSlots(timetableId)
            .map { it.course.color }
            .toMutableSet()
        var importedCount = 0

        for ((rawCourse, rawSlots) in items) {
            val name = rawCourse.name.trim()
            if (name.isEmpty()) continue
            val cleanSlots = rawSlots.filter { it.weeks.isNotEmpty() && it.startSection <= it.endSection }
            if (cleanSlots.isEmpty()) continue

            val existing = if (mergeByName) courseDao.findByName(timetableId, name, rawCourse.code.trim()) else null
            if (existing != null) {
                val mergedCourse = existing.course.copy(
                    teacher = existing.course.teacher.ifBlank { rawCourse.teacher },
                    credit = existing.course.credit ?: rawCourse.credit,
                    category = existing.course.category.ifBlank { rawCourse.category },
                    code = existing.course.code.ifBlank { rawCourse.code },
                    note = existing.course.note.ifBlank { rawCourse.note },
                )
                val mergedSlots = existing.slots.toMutableList()
                for (slot in cleanSlots) {
                    val isDup = mergedSlots.any {
                        it.dayOfWeek == slot.dayOfWeek &&
                            it.startSection == slot.startSection &&
                            it.endSection == slot.endSection &&
                            it.weeks == slot.weeks &&
                            it.location == slot.location
                    }
                    if (!isDup) {
                        mergedSlots += slot.copy(id = 0, courseId = existing.course.id)
                    }
                }
                courseDao.upsertCourseWithSlots(mergedCourse, mergedSlots)
            } else {
                val chosenColor = if (rawCourse.color != 0) {
                    rawCourse.color
                } else {
                    CoursePalette.colorForName(name, existingColors)
                }
                existingColors += chosenColor
                courseDao.upsertCourseWithSlots(
                    rawCourse.copy(
                        id = 0,
                        timetableId = timetableId,
                        name = name,
                        color = chosenColor,
                    ),
                    cleanSlots,
                )
            }
            importedCount++
        }
        if (importedCount > 0) {
            onDataChanged()
        }
        return importedCount
    }
}
