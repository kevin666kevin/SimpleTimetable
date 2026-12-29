package com.local.simpletimetable.ocr

import com.local.simpletimetable.data.db.Course
import com.local.simpletimetable.data.db.CourseSlot
import java.util.UUID

data class OcrLineItem(
    val text: String,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
) {
    val height: Int get() = (bottom - top).coerceAtLeast(1)
    val centerY: Int get() = (top + bottom) / 2
}

data class ParsedSlot(
    val id: String = UUID.randomUUID().toString(),
    val dayOfWeek: Int, // 1..7
    val startSection: Int,
    val endSection: Int,
    val weeks: Set<Int>,
    val location: String = "",
) {
    fun toCourseSlot(): CourseSlot = CourseSlot(
        dayOfWeek = dayOfWeek,
        startSection = startSection,
        endSection = endSection,
        weeks = weeks,
        location = location,
    )
}

/** Never combine distinct course codes, even when two cards have the same title. */
internal fun mergeParsedCourses(courses: List<ParsedCourse>): List<ParsedCourse> {
    val grouped = linkedMapOf<Pair<String, String>, ParsedCourse>()
    for (course in courses) {
        val name = course.name.trim()
        if (name.isBlank()) continue
        val key = name to course.code.trim()
        val old = grouped[key]
        if (old == null) {
            grouped[key] = course.copy(name = name)
            continue
        }
        val slots = (old.slots + course.slots).distinctBy { it.copy(id = "") }
        grouped[key] = old.copy(
            teacher = old.teacher.ifBlank { course.teacher },
            credit = old.credit ?: course.credit,
            category = old.category.ifBlank { course.category },
            note = old.note.ifBlank { course.note },
            slots = slots,
            selected = old.selected && course.selected && slots.all { it.weeks.isNotEmpty() },
        )
    }
    return grouped.values.toList()
}

data class ParsedCourse(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val teacher: String = "",
    val credit: Float? = null,
    val category: String = "",
    val code: String = "",
    val note: String = "",
    val color: Int = 0,
    val slots: List<ParsedSlot>,
    val selected: Boolean = true,
) {
    fun toCourse(timetableId: Long): Course = Course(
        timetableId = timetableId,
        name = name.trim(),
        teacher = teacher.trim(),
        color = color,
        credit = credit,
        category = category.trim(),
        code = code.trim(),
        note = note.trim(),
    )
}
