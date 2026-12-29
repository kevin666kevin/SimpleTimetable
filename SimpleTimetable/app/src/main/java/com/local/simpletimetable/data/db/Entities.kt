package com.local.simpletimetable.data.db

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation
import java.time.LocalDate
import java.time.LocalTime

@Entity(tableName = "timetables")
data class Timetable(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val startDate: LocalDate,
    val totalWeeks: Int = 20,
    val sectionsPerDay: Int = 12,
    val showWeekend: Boolean = true,
)

@Entity(
    tableName = "courses",
    foreignKeys = [
        ForeignKey(
            entity = Timetable::class,
            parentColumns = ["id"],
            childColumns = ["timetableId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("timetableId")],
)
data class Course(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timetableId: Long,
    val name: String,
    val teacher: String = "",
    val color: Int,
    val credit: Float? = null,
    val category: String = "",
    val code: String = "",
    val note: String = "",
)

@Entity(
    tableName = "course_slots",
    foreignKeys = [
        ForeignKey(
            entity = Course::class,
            parentColumns = ["id"],
            childColumns = ["courseId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("courseId"), Index("dayOfWeek")],
)
data class CourseSlot(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val courseId: Long = 0,
    val dayOfWeek: Int, // 1 = Monday .. 7 = Sunday
    val startSection: Int,
    val endSection: Int,
    val weeks: Set<Int>,
    val location: String = "",
)

@Entity(
    tableName = "section_times",
    primaryKeys = ["timetableId", "sectionIndex"],
    foreignKeys = [
        ForeignKey(
            entity = Timetable::class,
            parentColumns = ["id"],
            childColumns = ["timetableId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("timetableId")],
)
data class SectionTime(
    val timetableId: Long,
    val sectionIndex: Int, // 1-based
    val startTime: LocalTime,
    val endTime: LocalTime,
)

data class CourseWithSlots(
    @Embedded val course: Course,
    @Relation(
        parentColumn = "id",
        entityColumn = "courseId",
    )
    val slots: List<CourseSlot>,
)
