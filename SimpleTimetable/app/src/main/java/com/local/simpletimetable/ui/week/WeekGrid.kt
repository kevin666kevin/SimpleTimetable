package com.local.simpletimetable.ui.week

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.local.simpletimetable.data.db.CourseSlot
import com.local.simpletimetable.data.db.CourseWithSlots
import com.local.simpletimetable.data.db.SectionTime
import com.local.simpletimetable.domain.DefaultScheduleTemplates
import java.time.format.DateTimeFormatter

data class PositionedSlotEntry(
    val courseWithSlots: CourseWithSlots,
    val slot: CourseSlot,
    val isCurrentWeek: Boolean,
)

data class SlotCluster(
    val dayOfWeek: Int,
    val primary: PositionedSlotEntry,
    val overlapping: List<PositionedSlotEntry>,
)

@Composable
fun WeekGrid(
    weekNumber: Int,
    dayCount: Int,
    sectionsPerDay: Int,
    courses: List<CourseWithSlots>,
    sectionTimes: List<SectionTime>,
    showNonCurrentWeek: Boolean,
    cardAlpha: Float,
    todayDayOfWeek: Int?, // 1..7 if this page is the current real week, else null
    onEmptyCellClick: (dayOfWeek: Int, section: Int) -> Unit,
    onClusterClick: (SlotCluster) -> Unit,
    modifier: Modifier = Modifier,
    rowHeight: Dp = 64.dp,
    leftColumnWidth: Dp = 44.dp,
) {
    val timeMap = remember(sectionTimes) { sectionTimes.associateBy { it.sectionIndex } }
    val timeFmt = remember { DateTimeFormatter.ofPattern("HH:mm") }
    val gridLineColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
    val todayHighlightColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.22f)

    // Group visible slots per day into overlapping clusters so current-week courses stay on top
    val clusters = remember(courses, weekNumber, dayCount, showNonCurrentWeek, sectionsPerDay) {
        buildSlotClusters(
            courses = courses,
            weekNumber = weekNumber,
            dayCount = dayCount,
            sectionsPerDay = sectionsPerDay,
            showNonCurrentWeek = showNonCurrentWeek,
        )
    }

    val totalHeight = rowHeight * sectionsPerDay

    Row(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
    ) {
        // Left time axis column
        Column(
            modifier = Modifier
                .width(leftColumnWidth)
                .height(totalHeight),
        ) {
            for (sec in 1..sectionsPerDay) {
                val st = timeMap[sec]?.startTime ?: DefaultScheduleTemplates.fallbackStartTime(sec)
                val et = timeMap[sec]?.endTime ?: DefaultScheduleTemplates.fallbackEndTime(sec)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(rowHeight),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = "$sec",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = st.format(timeFmt),
                            fontSize = 9.sp,
                            lineHeight = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = et.format(timeFmt),
                            fontSize = 9.sp,
                            lineHeight = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                        )
                    }
                }
            }
        }

        // Main schedule grid area
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .height(totalHeight),
        ) {
            val colWidth = maxWidth / dayCount

            // Today subtle column highlight
            if (todayDayOfWeek != null && todayDayOfWeek in 1..dayCount) {
                Box(
                    modifier = Modifier
                        .offset(x = colWidth * (todayDayOfWeek - 1), y = 0.dp)
                        .width(colWidth)
                        .fillMaxHeight()
                        .background(todayHighlightColor),
                )
            }

            // Grid divider lines
            Canvas(modifier = Modifier.fillMaxSize()) {
                val cellH = rowHeight.toPx()
                val cellW = size.width / dayCount
                for (s in 0..sectionsPerDay) {
                    val y = s * cellH
                    drawLine(
                        color = gridLineColor,
                        start = Offset(0f, y),
                        end = Offset(size.width, y),
                        strokeWidth = 1f,
                    )
                }
                for (d in 0..dayCount) {
                    val x = d * cellW
                    drawLine(
                        color = gridLineColor,
                        start = Offset(x, 0f),
                        end = Offset(x, size.height),
                        strokeWidth = 1f,
                    )
                }
            }

            // Clickable empty cell layer underneath course blocks
            for (d in 1..dayCount) {
                for (s in 1..sectionsPerDay) {
                    Box(
                        modifier = Modifier
                            .offset(
                                x = colWidth * (d - 1),
                                y = rowHeight * (s - 1),
                            )
                            .width(colWidth)
                            .height(rowHeight)
                            .clickable { onEmptyCellClick(d, s) },
                    )
                }
            }

            // Course cards layer
            clusters.forEach { cluster ->
                val primary = cluster.primary
                val startSec = primary.slot.startSection.coerceIn(1, sectionsPerDay)
                val endSec = primary.slot.endSection.coerceIn(startSec, sectionsPerDay)
                val span = endSec - startSec + 1
                val cardH = rowHeight * span

                val bgColor = if (primary.isCurrentWeek) {
                    Color(primary.courseWithSlots.course.color).copy(alpha = cardAlpha)
                } else {
                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f)
                }
                val textColor = if (primary.isCurrentWeek) {
                    Color.White
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f)
                }

                Box(
                    modifier = Modifier
                        .offset(
                            x = colWidth * (cluster.dayOfWeek - 1),
                            y = rowHeight * (startSec - 1),
                        )
                        .width(colWidth)
                        .height(cardH)
                        .padding(1.5.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(bgColor)
                        .clickable { onClusterClick(cluster) }
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                ) {
                    Column(modifier = Modifier.fillMaxSize()) {
                        if (!primary.isCurrentWeek) {
                            Text(
                                text = "非本周",
                                fontSize = 9.sp,
                                lineHeight = 11.sp,
                                fontWeight = FontWeight.Medium,
                                color = textColor,
                                maxLines = 1,
                            )
                        }
                        Text(
                            text = primary.courseWithSlots.course.name,
                            fontSize = if (dayCount <= 5) 12.sp else 11.sp,
                            lineHeight = if (dayCount <= 5) 14.5.sp else 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = textColor,
                            maxLines = if (span >= 2) 3 else 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (primary.slot.location.isNotBlank()) {
                            Text(
                                text = "@${primary.slot.location}",
                                fontSize = if (dayCount <= 5) 10.5.sp else 9.5.sp,
                                lineHeight = 12.sp,
                                color = textColor.copy(alpha = 0.92f),
                                maxLines = if (span >= 2) 3 else 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                        if (span >= 2 && primary.courseWithSlots.course.teacher.isNotBlank()) {
                            Text(
                                text = primary.courseWithSlots.course.teacher,
                                fontSize = 9.5.sp,
                                lineHeight = 11.5.sp,
                                color = textColor.copy(alpha = 0.85f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 1.dp),
                            )
                        }
                    }

                    // Overlap badge when multiple courses share the slot
                    if (cluster.overlapping.size > 1) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = Color.Black.copy(alpha = 0.45f),
                            modifier = Modifier.align(Alignment.BottomEnd),
                        ) {
                            Text(
                                text = "+${cluster.overlapping.size - 1}",
                                fontSize = 9.sp,
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun buildSlotClusters(
    courses: List<CourseWithSlots>,
    weekNumber: Int,
    dayCount: Int,
    sectionsPerDay: Int,
    showNonCurrentWeek: Boolean,
): List<SlotCluster> {
    val entriesByDay = courses
        .flatMap { cws ->
            cws.slots.map { slot ->
                PositionedSlotEntry(
                    courseWithSlots = cws,
                    slot = slot,
                    isCurrentWeek = weekNumber in slot.weeks,
                )
            }
        }
        .filter { entry ->
            entry.slot.dayOfWeek in 1..dayCount &&
                entry.slot.startSection <= sectionsPerDay &&
                (entry.isCurrentWeek || showNonCurrentWeek)
        }
        .groupBy { it.slot.dayOfWeek }

    val result = mutableListOf<SlotCluster>()
    for ((day, dayEntries) in entriesByDay) {
        val sorted = dayEntries.sortedWith(
            compareByDescending<PositionedSlotEntry> { it.isCurrentWeek }
                .thenBy { it.slot.startSection }
                .thenByDescending { it.slot.endSection - it.slot.startSection }
                .thenBy { it.courseWithSlots.course.id },
        )

        val used = BooleanArray(sorted.size)
        for (i in sorted.indices) {
            if (used[i]) continue
            val group = mutableListOf(sorted[i])
            used[i] = true
            var minSec = sorted[i].slot.startSection
            var maxSec = sorted[i].slot.endSection

            var changed = true
            while (changed) {
                changed = false
                for (j in sorted.indices) {
                    if (used[j]) continue
                    val s = sorted[j].slot
                    if (s.startSection <= maxSec && s.endSection >= minSec) {
                        group += sorted[j]
                        used[j] = true
                        minSec = minOf(minSec, s.startSection)
                        maxSec = maxOf(maxSec, s.endSection)
                        changed = true
                    }
                }
            }

            // Pick best primary: prefer current week first
            val orderedGroup = group.sortedWith(
                compareByDescending<PositionedSlotEntry> { it.isCurrentWeek }
                    .thenBy { it.slot.startSection }
                    .thenBy { it.courseWithSlots.course.name },
            )
            result += SlotCluster(
                dayOfWeek = day,
                primary = orderedGroup.first(),
                overlapping = orderedGroup,
            )
        }
    }
    return result
}
