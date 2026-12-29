package com.local.simpletimetable.ui.today

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.EventAvailable
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.local.simpletimetable.data.db.CourseWithSlots
import com.local.simpletimetable.data.repo.TimetableRepository
import com.local.simpletimetable.domain.ClassProgressStatus
import com.local.simpletimetable.domain.TodayClassItem
import com.local.simpletimetable.domain.WeekCalculator
import com.local.simpletimetable.ui.common.CourseDetailSheet
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TodayScreen(
    repository: TimetableRepository,
    onEditCourse: (Long) -> Unit,
) {
    val activeTimetable by repository.activeTimetableFlow.collectAsStateWithLifecycle(initialValue = null)
    val courses by repository.activeCoursesFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val sectionTimes by repository.activeSectionTimesFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val scope = rememberCoroutineScope()

    var dayOffset by remember { mutableIntStateOf(0) } // 0 = Today, 1 = Tomorrow
    var now by remember { mutableStateOf(LocalDateTime.now()) }
    var selectedDetail by remember { mutableStateOf<CourseWithSlots?>(null) }

    // Refresh countdown every 30 seconds
    LaunchedEffect(Unit) {
        while (true) {
            now = LocalDateTime.now()
            delay(30_000L)
        }
    }

    val tt = activeTimetable
    val targetDate = now.toLocalDate().plusDays(dayOffset.toLong())
    val targetWeek = tt?.let { WeekCalculator.weekOfDate(it.startDate, targetDate) } ?: 0
    val items = remember(tt, courses, sectionTimes, targetDate, now) {
        if (tt == null) emptyList()
        else WeekCalculator.scheduleForDate(tt, courses, sectionTimes, targetDate, now)
    }

    val courseMap = remember(courses) { courses.associateBy { it.course.id } }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = if (dayOffset == 0) "今日课程" else "明日课程",
                            style = MaterialTheme.typography.titleLarge,
                        )
                        val weekLabel = if (tt != null && targetWeek in 1..tt.totalWeeks) {
                            "第 $targetWeek 周 · "
                        } else ""
                        Text(
                            text = "$weekLabel${targetDate.monthValue}月${targetDate.dayOfMonth}日 ${WeekCalculator.dayOfWeekFullName(targetDate.dayOfWeek.value)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = {
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.padding(end = 12.dp)) {
                        SegmentedButton(
                            selected = dayOffset == 0,
                            onClick = { dayOffset = 0 },
                            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                            label = { Text("今天") },
                        )
                        SegmentedButton(
                            selected = dayOffset == 1,
                            onClick = { dayOffset = 1 },
                            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                            label = { Text("明天") },
                        )
                    }
                },
            )
        },
    ) { padding ->
        if (items.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Outlined.EventAvailable,
                        contentDescription = null,
                        modifier = Modifier.size(56.dp),
                        tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.6f),
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = if (dayOffset == 0) "今天没有课程安排" else "明天没有课程安排",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "好好休息或自主安排时间吧",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            val ongoing = items.firstOrNull { it.status == ClassProgressStatus.ONGOING }
            val nextUpcoming = items.firstOrNull { it.status == ClassProgressStatus.UPCOMING }

            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Status hero card (for Today only)
                if (dayOffset == 0) {
                    item {
                        HeroStatusCard(ongoing = ongoing, nextUpcoming = nextUpcoming)
                    }
                }

                items(items, key = { "${it.course.id}_${it.slot.id}" }) { item ->
                    TodayCourseCard(
                        item = item,
                        onClick = {
                            selectedDetail = courseMap[item.course.id]
                        },
                    )
                }
            }
        }
    }

    selectedDetail?.let { detail ->
        CourseDetailSheet(
            courseWithSlots = detail,
            sectionTimes = sectionTimes,
            currentDisplayWeek = targetWeek.takeIf { it > 0 },
            onDismiss = { selectedDetail = null },
            onEdit = { id -> onEditCourse(id) },
            onDelete = { id ->
                scope.launch { repository.deleteCourse(id) }
            },
        )
    }
}

@Composable
private fun HeroStatusCard(
    ongoing: TodayClassItem?,
    nextUpcoming: TodayClassItem?,
) {
    val timeFmt = remember { DateTimeFormatter.ofPattern("HH:mm") }
    val (badge, title, subtitle) = when {
        ongoing != null -> Triple(
            "正在上课",
            ongoing.course.name,
            "距下课还有 ${formatDurationMinutes(ongoing.minutesDiff)}" +
                if (ongoing.slot.location.isNotBlank()) " · ${ongoing.slot.location}" else "",
        )
        nextUpcoming != null -> Triple(
            "下节课",
            nextUpcoming.course.name,
            "${formatDurationMinutes(nextUpcoming.minutesDiff)}后开始 (${nextUpcoming.startTime.format(timeFmt)})" +
                if (nextUpcoming.slot.location.isNotBlank()) " · ${nextUpcoming.slot.location}" else "",
        )
        else -> Triple(
            "已完成",
            "今日课程已全部结束",
            "辛苦了，注意劳逸结合",
        )
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.primary,
            ) {
                Text(
                    text = badge,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
            )
        }
    }
}

@Composable
private fun TodayCourseCard(
    item: TodayClassItem,
    onClick: () -> Unit,
) {
    val timeFmt = remember { DateTimeFormatter.ofPattern("HH:mm") }
    val isFinished = item.status == ClassProgressStatus.FINISHED
    val secLabel = if (item.slot.startSection == item.slot.endSection) {
        "第${item.slot.startSection}节"
    } else {
        "第${item.slot.startSection}-${item.slot.endSection}节"
    }

    ElevatedCard(
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Time column
            Column(
                modifier = Modifier.width(54.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = item.startTime.format(timeFmt),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (isFinished) MaterialTheme.colorScheme.onSurfaceVariant
                    else MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = item.endTime.format(timeFmt),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Spacer(Modifier.width(10.dp))

            // Color bar
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .height(52.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(
                        if (isFinished) MaterialTheme.colorScheme.outlineVariant
                        else Color(item.course.color),
                    ),
            )

            Spacer(Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = item.course.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = if (isFinished) MaterialTheme.colorScheme.onSurfaceVariant
                        else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    val statusLabel = when (item.status) {
                        ClassProgressStatus.ONGOING -> "进行中"
                        ClassProgressStatus.FINISHED -> "已结束"
                        ClassProgressStatus.UPCOMING -> secLabel
                    }
                    Text(
                        text = statusLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = when (item.status) {
                            ClassProgressStatus.ONGOING -> MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }

                Spacer(Modifier.height(6.dp))

                if (item.slot.location.isNotBlank()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Outlined.LocationOn,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = item.slot.location,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                Row(
                    modifier = Modifier.padding(top = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (item.course.teacher.isNotBlank()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Outlined.Person,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = item.course.teacher,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Outlined.Schedule,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = secLabel,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

private fun formatDurationMinutes(minutes: Long): String {
    val safe = minutes.coerceAtLeast(1)
    val h = safe / 60
    val m = safe % 60
    return when {
        h > 0 && m > 0 -> "${h}小时${m}分钟"
        h > 0 -> "${h}小时"
        else -> "${m}分钟"
    }
}
