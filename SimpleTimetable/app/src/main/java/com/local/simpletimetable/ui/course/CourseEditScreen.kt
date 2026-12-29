package com.local.simpletimetable.ui.course

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.local.simpletimetable.data.db.Course
import com.local.simpletimetable.data.db.CourseSlot
import com.local.simpletimetable.data.repo.TimetableRepository
import com.local.simpletimetable.domain.CoursePalette
import com.local.simpletimetable.domain.WeekCalculator
import com.local.simpletimetable.ui.common.WeekPickerDialog
import kotlinx.coroutines.launch
import java.util.UUID

data class EditableSlotState(
    val key: String = UUID.randomUUID().toString(),
    val dayOfWeek: Int = 1,
    val startSection: Int = 1,
    val endSection: Int = 2,
    val weeks: Set<Int> = (1..16).toSet(),
    val location: String = "",
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CourseEditScreen(
    repository: TimetableRepository,
    courseId: Long?,
    initialDay: Int?,
    initialStartSection: Int?,
    onBack: () -> Unit,
) {
    val activeTimetable by repository.activeTimetableFlow.collectAsStateWithLifecycle(initialValue = null)
    val existingCourses by repository.activeCoursesFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val scope = rememberCoroutineScope()

    val totalWeeks = activeTimetable?.totalWeeks ?: 20
    val maxSections = activeTimetable?.sectionsPerDay ?: 12

    var loaded by remember(courseId) { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var teacher by remember { mutableStateOf("") }
    var creditText by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var selectedColor by remember { mutableIntStateOf(CoursePalette.colors.first()) }
    val slots = remember { mutableStateListOf<EditableSlotState>() }

    var editingWeeksSlotIndex by remember { mutableStateOf<Int?>(null) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showNameError by remember { mutableStateOf(false) }

    LaunchedEffect(courseId, activeTimetable?.id) {
        if (loaded) return@LaunchedEffect
        val tt = activeTimetable ?: return@LaunchedEffect
        if (courseId != null && courseId > 0L) {
            val cws = repository.getCourseWithSlots(courseId)
            if (cws != null) {
                name = cws.course.name
                teacher = cws.course.teacher
                creditText = cws.course.credit?.let {
                    if (it % 1f == 0f) it.toInt().toString() else it.toString()
                }.orEmpty()
                category = cws.course.category
                code = cws.course.code
                note = cws.course.note
                selectedColor = cws.course.color
                slots.clear()
                cws.slots.forEach { s ->
                    slots += EditableSlotState(
                        dayOfWeek = s.dayOfWeek,
                        startSection = s.startSection,
                        endSection = s.endSection,
                        weeks = s.weeks,
                        location = s.location,
                    )
                }
            }
        } else {
            val usedColors = existingCourses.map { it.course.color }
            selectedColor = CoursePalette.colorForName("course_${existingCourses.size}", usedColors)
            val startSec = (initialStartSection ?: 1).coerceIn(1, tt.sectionsPerDay)
            val endSec = (startSec + 1).coerceAtMost(tt.sectionsPerDay)
            slots.clear()
            slots += EditableSlotState(
                dayOfWeek = (initialDay ?: 1).coerceIn(1, 7),
                startSection = startSec,
                endSection = endSec,
                weeks = (1..minOf(16, tt.totalWeeks)).toSet(),
            )
        }
        loaded = true
    }

    val candidateCourseSlots = remember(slots.toList()) {
        slots.map {
            CourseSlot(
                dayOfWeek = it.dayOfWeek,
                startSection = it.startSection,
                endSection = it.endSection,
                weeks = it.weeks,
                location = it.location.trim(),
            )
        }
    }

    val conflicts = remember(candidateCourseSlots, existingCourses, courseId) {
        WeekCalculator.findConflicts(
            candidates = candidateCourseSlots,
            existingCourses = existingCourses,
            excludeCourseId = courseId,
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (courseId != null && courseId > 0L) "编辑课程" else "添加课程") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    if (courseId != null && courseId > 0L) {
                        IconButton(onClick = { showDeleteConfirm = true }) {
                            Icon(Icons.Outlined.Delete, contentDescription = "删除")
                        }
                    }
                    TextButton(
                        onClick = {
                            val trimmedName = name.trim()
                            if (trimmedName.isEmpty()) {
                                showNameError = true
                                return@TextButton
                            }
                            val tt = activeTimetable ?: return@TextButton
                            val validSlots = slots
                                .filter { it.weeks.isNotEmpty() }
                                .map {
                                    CourseSlot(
                                        dayOfWeek = it.dayOfWeek,
                                        startSection = it.startSection.coerceIn(1, maxSections),
                                        endSection = it.endSection.coerceIn(it.startSection, maxSections),
                                        weeks = it.weeks,
                                        location = it.location.trim(),
                                    )
                                }
                            if (validSlots.isEmpty()) return@TextButton

                            val courseEntity = Course(
                                id = courseId ?: 0L,
                                timetableId = tt.id,
                                name = trimmedName,
                                teacher = teacher.trim(),
                                color = selectedColor,
                                credit = creditText.trim().toFloatOrNull(),
                                category = category.trim(),
                                code = code.trim(),
                                note = note.trim(),
                            )
                            scope.launch {
                                repository.saveCourseWithSlots(courseEntity, validSlots)
                                onBack()
                            }
                        },
                    ) {
                        Text("保存")
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                OutlinedTextField(
                    value = name,
                    onValueChange = {
                        name = it
                        showNameError = false
                    },
                    label = { Text("课程名称 *") },
                    isError = showNameError,
                    supportingText = if (showNameError) {
                        { Text("请输入课程名称") }
                    } else null,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            item {
                OutlinedTextField(
                    value = teacher,
                    onValueChange = { teacher = it },
                    label = { Text("授课教师") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            // Color palette picker
            item {
                Column {
                    Text(
                        text = "课程颜色",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(CoursePalette.colors) { colorInt ->
                            val isSelected = colorInt == selectedColor
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(Color(colorInt))
                                    .then(
                                        if (isSelected) Modifier.border(
                                            2.5.dp,
                                            MaterialTheme.colorScheme.onSurface,
                                            CircleShape,
                                        ) else Modifier
                                    )
                                    .clickable { selectedColor = colorInt },
                                contentAlignment = Alignment.Center,
                            ) {
                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Outlined.Check,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Conflicts warning banner
            if (conflicts.isNotEmpty()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.WarningAmber,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "检测到时间冲突（仍可保存）",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                )
                                conflicts.take(3).forEach { c ->
                                    Text(
                                        text = "与「${c.existingCourseName}」在 ${WeekCalculator.dayOfWeekShortName(c.dayOfWeek)} 第${c.overlappingSections.first}-${c.overlappingSections.last}节（${WeekCalculator.formatWeeks(c.overlappingWeeks)}）重叠",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Time slots header
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "上课时段",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    FilledTonalButton(
                        onClick = {
                            val last = slots.lastOrNull()
                            slots += EditableSlotState(
                                dayOfWeek = ((last?.dayOfWeek ?: 1) % 7) + 1,
                                startSection = last?.startSection ?: 1,
                                endSection = last?.endSection ?: minOf(2, maxSections),
                                weeks = last?.weeks ?: (1..minOf(16, totalWeeks)).toSet(),
                                location = last?.location.orEmpty(),
                            )
                        },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    ) {
                        Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("添加时段")
                    }
                }
            }

            itemsIndexed(slots, key = { _, item -> item.key }) { index, slot ->
                SlotEditorCard(
                    index = index,
                    slot = slot,
                    maxSections = maxSections,
                    canDelete = slots.size > 1,
                    onUpdate = { updated -> slots[index] = updated },
                    onPickWeeks = { editingWeeksSlotIndex = index },
                    onDelete = { slots.removeAt(index) },
                )
            }

            // Optional metadata section
            item {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "补充信息（选填）",
                    style = MaterialTheme.typography.titleMedium,
                )
            }

            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = creditText,
                        onValueChange = { creditText = it },
                        label = { Text("学分") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = category,
                        onValueChange = { category = it },
                        label = { Text("课程性质") },
                        placeholder = { Text("如 必修·专业课") },
                        singleLine = true,
                        modifier = Modifier.weight(1.4f),
                    )
                }
            }

            item {
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it },
                    label = { Text("课程代码") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            item {
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("备注") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            item { Spacer(Modifier.height(24.dp)) }
        }
    }

    editingWeeksSlotIndex?.let { idx ->
        val slot = slots.getOrNull(idx)
        if (slot != null) {
            WeekPickerDialog(
                initialWeeks = slot.weeks,
                totalWeeks = totalWeeks,
                onDismiss = { editingWeeksSlotIndex = null },
                onConfirm = { newWeeks ->
                    slots[idx] = slot.copy(weeks = newWeeks)
                    editingWeeksSlotIndex = null
                },
            )
        }
    }

    if (showDeleteConfirm && courseId != null) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("删除课程") },
            text = { Text("确定要删除「$name」吗？") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteConfirm = false
                        scope.launch {
                            repository.deleteCourse(courseId)
                            onBack()
                        }
                    },
                ) {
                    Text("删除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("取消") }
            },
        )
    }
}

@Composable
fun SlotEditorCard(
    index: Int,
    slot: EditableSlotState,
    maxSections: Int,
    canDelete: Boolean,
    onUpdate: (EditableSlotState) -> Unit,
    onPickWeeks: () -> Unit,
    onDelete: () -> Unit,
) {
    var showDayMenu by remember { mutableStateOf(false) }
    var showStartMenu by remember { mutableStateOf(false) }
    var showEndMenu by remember { mutableStateOf(false) }

    OutlinedCard(
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "时段 ${index + 1}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                if (canDelete) {
                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier.size(28.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Delete,
                            contentDescription = "删除时段",
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // Day selector
                Box(modifier = Modifier.weight(1.1f)) {
                    OutlinedButton(
                        onClick = { showDayMenu = true },
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                    ) {
                        Text(WeekCalculator.dayOfWeekFullName(slot.dayOfWeek))
                    }
                    DropdownMenu(
                        expanded = showDayMenu,
                        onDismissRequest = { showDayMenu = false },
                    ) {
                        (1..7).forEach { d ->
                            DropdownMenuItem(
                                text = { Text(WeekCalculator.dayOfWeekFullName(d)) },
                                onClick = {
                                    showDayMenu = false
                                    onUpdate(slot.copy(dayOfWeek = d))
                                },
                            )
                        }
                    }
                }

                // Start section
                Box(modifier = Modifier.weight(1f)) {
                    OutlinedButton(
                        onClick = { showStartMenu = true },
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                    ) {
                        Text("第${slot.startSection}节")
                    }
                    DropdownMenu(
                        expanded = showStartMenu,
                        onDismissRequest = { showStartMenu = false },
                    ) {
                        (1..maxSections).forEach { sec ->
                            DropdownMenuItem(
                                text = { Text("第 $sec 节") },
                                onClick = {
                                    showStartMenu = false
                                    onUpdate(
                                        slot.copy(
                                            startSection = sec,
                                            endSection = maxOf(sec, slot.endSection),
                                        ),
                                    )
                                },
                            )
                        }
                    }
                }

                // End section
                Box(modifier = Modifier.weight(1f)) {
                    OutlinedButton(
                        onClick = { showEndMenu = true },
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                    ) {
                        Text("至第${slot.endSection}节")
                    }
                    DropdownMenu(
                        expanded = showEndMenu,
                        onDismissRequest = { showEndMenu = false },
                    ) {
                        (slot.startSection..maxSections).forEach { sec ->
                            DropdownMenuItem(
                                text = { Text("至第 $sec 节") },
                                onClick = {
                                    showEndMenu = false
                                    onUpdate(slot.copy(endSection = sec))
                                },
                            )
                        }
                    }
                }
            }

            // Week picker trigger
            OutlinedButton(
                onClick = onPickWeeks,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Outlined.CalendarMonth, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("周次：${WeekCalculator.formatWeeks(slot.weeks)}")
            }

            OutlinedTextField(
                value = slot.location,
                onValueChange = { onUpdate(slot.copy(location = it)) },
                label = { Text("上课地点") },
                placeholder = { Text("如 泰达西院 8-311(d)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
