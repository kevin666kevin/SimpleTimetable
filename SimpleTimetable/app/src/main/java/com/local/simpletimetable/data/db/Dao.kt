package com.local.simpletimetable.data.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface TimetableDao {
    @Query("SELECT * FROM timetables ORDER BY id ASC")
    fun observeAll(): Flow<List<Timetable>>

    @Query("SELECT * FROM timetables ORDER BY id ASC")
    suspend fun getAll(): List<Timetable>

    @Query("SELECT * FROM timetables WHERE id = :id")
    fun observeById(id: Long): Flow<Timetable?>

    @Query("SELECT * FROM timetables WHERE id = :id")
    suspend fun getById(id: Long): Timetable?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(timetable: Timetable): Long

    @Update
    suspend fun update(timetable: Timetable)

    @Delete
    suspend fun delete(timetable: Timetable)

    @Query("DELETE FROM timetables")
    suspend fun deleteAll()
}

@Dao
interface CourseDao {
    @Transaction
    @Query("SELECT * FROM courses WHERE timetableId = :timetableId ORDER BY id ASC")
    fun observeCoursesWithSlots(timetableId: Long): Flow<List<CourseWithSlots>>

    @Transaction
    @Query("SELECT * FROM courses WHERE timetableId = :timetableId ORDER BY id ASC")
    suspend fun getCoursesWithSlots(timetableId: Long): List<CourseWithSlots>

    @Transaction
    @Query("SELECT * FROM courses WHERE id = :courseId")
    suspend fun getCourseWithSlots(courseId: Long): CourseWithSlots?

    @Transaction
    @Query("""
        SELECT * FROM courses WHERE timetableId = :timetableId AND name = :name
        AND (code = :code OR code = '' OR :code = '')
        ORDER BY CASE WHEN code = :code THEN 0 ELSE 1 END, id LIMIT 1
    """)
    suspend fun findByName(timetableId: Long, name: String, code: String): CourseWithSlots?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCourse(course: Course): Long

    @Update
    suspend fun updateCourse(course: Course)

    @Query("DELETE FROM courses WHERE id = :courseId")
    suspend fun deleteCourseById(courseId: Long)

    @Query("DELETE FROM courses WHERE timetableId = :timetableId")
    suspend fun deleteCoursesByTimetable(timetableId: Long): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSlots(slots: List<CourseSlot>)

    @Query("DELETE FROM course_slots WHERE courseId = :courseId")
    suspend fun deleteSlotsByCourseId(courseId: Long)

    @Transaction
    suspend fun upsertCourseWithSlots(course: Course, slots: List<CourseSlot>): Long {
        val courseId = if (course.id == 0L) {
            insertCourse(course)
        } else {
            updateCourse(course)
            deleteSlotsByCourseId(course.id)
            course.id
        }
        if (slots.isNotEmpty()) {
            insertSlots(slots.map { it.copy(id = 0, courseId = courseId) })
        }
        return courseId
    }
}

@Dao
interface SectionTimeDao {
    @Query("SELECT * FROM section_times WHERE timetableId = :timetableId ORDER BY sectionIndex ASC")
    fun observeByTimetable(timetableId: Long): Flow<List<SectionTime>>

    @Query("SELECT * FROM section_times WHERE timetableId = :timetableId ORDER BY sectionIndex ASC")
    suspend fun getByTimetable(timetableId: Long): List<SectionTime>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(times: List<SectionTime>)

    @Query("DELETE FROM section_times WHERE timetableId = :timetableId")
    suspend fun deleteByTimetable(timetableId: Long)

    @Transaction
    suspend fun replaceForTimetable(timetableId: Long, times: List<SectionTime>) {
        deleteByTimetable(timetableId)
        insertAll(times)
    }
}
