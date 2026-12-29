package com.local.simpletimetable.ui.share

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.FileProvider
import com.local.simpletimetable.data.db.CourseWithSlots
import com.local.simpletimetable.data.db.SectionTime
import com.local.simpletimetable.data.db.Timetable
import com.local.simpletimetable.domain.DefaultScheduleTemplates
import com.local.simpletimetable.domain.WeekCalculator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.time.format.DateTimeFormatter

object TimetableImageExporter {

    private val timeFmt = DateTimeFormatter.ofPattern("HH:mm")

    suspend fun exportWeekToImageUri(
        context: Context,
        timetable: Timetable,
        weekNumber: Int,
        courses: List<CourseWithSlots>,
        sectionTimes: List<SectionTime>,
        showNonCurrentWeek: Boolean,
    ): Uri = withContext(Dispatchers.IO) {
        val dayCount = if (timetable.showWeekend) 7 else 5
        val sections = timetable.sectionsPerDay.coerceIn(1, 16)
        val width = 1080
        val titleHeight = 136
        val headerHeight = 92
        val leftColWidth = 108
        val rowHeight = 132
        val bottomPadding = 40
        val height = titleHeight + headerHeight + sections * rowHeight + bottomPadding
        val colWidth = (width - leftColWidth).toFloat() / dayCount

        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)

        val weekDates = WeekCalculator.datesOfWeek(timetable.startDate, weekNumber)
        val dateRangeText = "${weekDates.first().monthValue}/${weekDates.first().dayOfMonth} - ${weekDates[dayCount - 1].monthValue}/${weekDates[dayCount - 1].dayOfMonth}"

        // Title bar
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1A1C1E")
            textSize = 42f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val subtitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#5F6368")
            textSize = 26f
        }
        canvas.drawText(timetable.name, 40f, 64f, titlePaint)
        canvas.drawText("第 $weekNumber 周  ·  $dateRangeText", 40f, 108f, subtitlePaint)

        // Header bar background
        val headerBgPaint = Paint().apply { color = Color.parseColor("#F5F7FA") }
        canvas.drawRect(0f, titleHeight.toFloat(), width.toFloat(), (titleHeight + headerHeight).toFloat(), headerBgPaint)

        // Month text in top-left cell
        val monthPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#3D63DD")
            textSize = 28f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("${weekDates.first().monthValue}月", leftColWidth / 2f, titleHeight + 56f, monthPaint)

        val dayNamePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1A1C1E")
            textSize = 28f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val dayDatePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#6E737A")
            textSize = 22f
            textAlign = Paint.Align.CENTER
        }

        for (d in 1..dayCount) {
            val cx = leftColWidth + (d - 0.5f) * colWidth
            val date = weekDates[d - 1]
            canvas.drawText("周${WeekCalculator.dayOfWeekTinyName(d)}", cx, titleHeight + 40f, dayNamePaint)
            canvas.drawText("${date.dayOfMonth}日", cx, titleHeight + 74f, dayDatePaint)
        }

        // Grid lines and left section column
        val gridPaint = Paint().apply {
            color = Color.parseColor("#EAECEF")
            strokeWidth = 2f
        }
        val secIdxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#202124")
            textSize = 26f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val secTimePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#757B84")
            textSize = 20f
            textAlign = Paint.Align.CENTER
        }

        val timeMap = sectionTimes.associateBy { it.sectionIndex }
        val gridTop = titleHeight + headerHeight

        for (s in 1..sections) {
            val yTop = (gridTop + (s - 1) * rowHeight).toFloat()
            canvas.drawLine(0f, yTop, width.toFloat(), yTop, gridPaint)

            val st = timeMap[s]?.startTime ?: DefaultScheduleTemplates.fallbackStartTime(s)
            val et = timeMap[s]?.endTime ?: DefaultScheduleTemplates.fallbackEndTime(s)
            val cx = leftColWidth / 2f
            canvas.drawText("$s", cx, yTop + 44f, secIdxPaint)
            canvas.drawText(st.format(timeFmt), cx, yTop + 76f, secTimePaint)
            canvas.drawText(et.format(timeFmt), cx, yTop + 104f, secTimePaint)
        }
        canvas.drawLine(0f, (gridTop + sections * rowHeight).toFloat(), width.toFloat(), (gridTop + sections * rowHeight).toFloat(), gridPaint)

        for (d in 0..dayCount) {
            val x = leftColWidth + d * colWidth
            canvas.drawLine(x, titleHeight.toFloat(), x, (gridTop + sections * rowHeight).toFloat(), gridPaint)
        }

        // Collect cards: draw non-current week first, then current week on top
        val entries = courses.flatMap { cws ->
            cws.slots.map { slot -> Triple(cws.course, slot, weekNumber in slot.weeks) }
        }.filter { (_, slot, isCurrent) ->
            slot.dayOfWeek in 1..dayCount && (isCurrent || showNonCurrentWeek)
        }.sortedBy { it.third } // false first, true last

        val cardBgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG)

        for ((course, slot, isCurrent) in entries) {
            val startSec = slot.startSection.coerceIn(1, sections)
            val endSec = slot.endSection.coerceIn(startSec, sections)
            val left = leftColWidth + (slot.dayOfWeek - 1) * colWidth + 6f
            val right = leftColWidth + slot.dayOfWeek * colWidth - 6f
            val top = gridTop + (startSec - 1) * rowHeight + 6f
            val bottom = gridTop + endSec * rowHeight - 6f
            val rect = RectF(left, top, right, bottom)

            cardBgPaint.color = if (isCurrent) {
                course.color
            } else {
                Color.parseColor("#E3E6EC")
            }
            canvas.drawRoundRect(rect, 16f, 16f, cardBgPaint)

            val cardText = buildString {
                if (!isCurrent) append("[非本周]\n")
                append(course.name)
                if (slot.location.isNotBlank()) {
                    append("\n@")
                    append(slot.location)
                }
                if (course.teacher.isNotBlank() && (endSec - startSec + 1) >= 2) {
                    append("\n")
                    append(course.teacher)
                }
            }

            textPaint.color = if (isCurrent) Color.WHITE else Color.parseColor("#6E737A")
            textPaint.textSize = if (dayCount <= 5) 24f else 21f
            textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)

            val pad = 10f
            val availableWidth = (rect.width() - pad * 2).toInt().coerceAtLeast(20)
            val staticLayout = StaticLayout.Builder
                .obtain(cardText, 0, cardText.length, textPaint, availableWidth)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(2f, 1.05f)
                .build()

            canvas.save()
            canvas.clipRect(rect.left + pad, rect.top + pad, rect.right - pad, rect.bottom - pad)
            canvas.translate(rect.left + pad, rect.top + pad)
            staticLayout.draw(canvas)
            canvas.restore()
        }

        val outDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val outFile = File(outDir, "timetable_week_${weekNumber}_${System.currentTimeMillis()}.png")
        FileOutputStream(outFile).use { fos ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 95, fos)
        }
        bitmap.recycle()

        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile)
    }
}
