package com.local.simpletimetable.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.local.simpletimetable.data.db.Timetable
import com.local.simpletimetable.data.repo.TimetableRepository
import com.local.simpletimetable.domain.WeekCalculator
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimetableManageScreen(
    repository: TimetableRepository,
    onBack: () -> Unit,
) {
    val timetables by repository.allTimetablesFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val activeTimetable by repository.activeTimetableFlow.collectAsStateWithLifecycle(initialValue = null)
    val scope = rememberCoroutineScope()

    var editingTimetable by remember { mutableStateOf<Timetable?>(null) }
    var isCreatingNew by remember { mutableStateOf(false) }
    var deletingTimetable by remember { mutableStateOf<Timetable?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("课表与学期管理") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
                    }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    isCreatingNew = true
                    editingTimetable = Timetable(
                        name = "",
                        startDate = WeekCalculator.normalizeToMonday(LocalDate.now()),
                        totalWeeks = 20,
                        sectionsPerDay = 12,
                        showWeekend = true,
                    )
                },
            ) {
                Icon(Icons.Outlined.Add, contentDescription = "新建课表")
            }
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(timetables, key = { it.id }) { tt ->
                val isCurrent = tt.id == activeTimetable?.id
                ElevatedCard(
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            if (!isCurrent) {
                                scope.launch { repository.switchTimetable(tt.id) }
                            }
                        },
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = tt.name,
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                if (isCurrent) {
                                    Spacer(Modifier.width(8.dp))
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = MaterialTheme.colorScheme.primaryContainer,
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.CheckCircle,
                                                contentDescription = null,
                                                modifier = Modifier.size(13.dp),
                                                tint = MaterialTheme.colorScheme.primary,
                                            )
                                            Spacer(Modifier.width(3.dp))
                                            Text(
                                                text = "当前使用",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            )
                                        }
                                    }
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "开学：${tt.startDate} · 共 ${tt.totalWeeks} 周 · 每天 ${tt.sectionsPerDay} 节 · ${if (tt.showWeekend) "含周末" else "仅工作日"}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        IconButton(
                            onClick = {
                                isCreatingNew = false
                                editingTimetable = tt
                            },
                        ) {
                            Icon(Icons.Outlined.Edit, contentDescription = "编辑")
                        }
                        if (timetables.size > 1) {
                            IconButton(onClick = { deletingTimetable = tt }) {
                                Icon(Icons.Outlined.Delete, contentDescription = "删除")
                            }
                        }
                    }
                }
            }
        }
    }

    editingTimetable?.let { target ->
        TimetableEditDialog(
            initial = target,
            isNew = isCreatingNew,
            onDismiss = { editingTimetable = null },
            onSave = { updated ->
                editingTimetable = null
                scope.launch {
                    if (isCreatingNew) {
                        val id = repository.createTimetable(updated, generateDefaultTimes = true)
                        repository.switchTimetable(id)
                    } else {
                        repository.updateTimetable(updated)
                    }
                }
            },
        )
    }

    deletingTimetable?.let { target ->
        AlertDialog(
            onDismissRequest = { deletingTimetable = null },
            title = { Text("删除课表") },
            text = { Text("确定要删除「${target.name}」及其中的所有课程吗？此操作无法撤销。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        deletingTimetable = null
                        scope.launch { repository.deleteTimetable(target) }
                    },
                ) {
                    Text("删除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingTimetable = null }) { Text("取消") }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimetableEditDialog(
    initial: Timetable,
    isNew: Boolean,
    onDismiss: () -> Unit,
    onSave: (Timetable) -> Unit,
) {
    var name by remember(initial) { mutableStateOf(initial.name) }
    var startDate by remember(initial) { mutableStateOf(WeekCalculator.normalizeToMonday(initial.startDate)) }
    var totalWeeks by remember(initial) { mutableIntStateOf(initial.totalWeeks) }
    var sectionsPerDay by remember(initial) { mutableIntStateOf(initial.sectionsPerDay) }
    var showWeekend by remember(initial) { mutableStateOf(initial.showWeekend) }
    var showDatePicker by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isNew) "新建课表" else "编辑课表") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("课表 / 学期名称") },
                    placeholder = { Text("例如：2026秋季学期") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                OutlinedButton(
                    onClick = { showDatePicker = true },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Outlined.CalendarMonth, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("第 1 周周一：$startDate")
                }

                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("学期总周数", style = MaterialTheme.typography.bodyMedium)
                        Text("$totalWeeks 周", color = MaterialTheme.colorScheme.primary)
                    }
                    Slider(
                        value = totalWeeks.toFloat(),
                        onValueChange = { totalWeeks = it.roundToInt().coerceIn(1, 30) },
                        valueRange = 1f..30f,
                    )
                }

                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("每天最多节数", style = MaterialTheme.typography.bodyMedium)
                        Text("$sectionsPerDay 节", color = MaterialTheme.colorScheme.primary)
                    }
                    Slider(
                        value = sectionsPerDay.toFloat(),
                        onValueChange = { sectionsPerDay = it.roundToInt().coerceIn(4, 16) },
                        valueRange = 4f..16f,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("显示周六和周日", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = showWeekend, onCheckedChange = { showWeekend = it })
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onSave(
                        initial.copy(
                            name = name.trim().ifBlank { "我的课表" },
                            startDate = startDate,
                            totalWeeks = totalWeeks,
                            sectionsPerDay = sectionsPerDay,
                            showWeekend = showWeekend,
                        ),
                    )
                },
            ) {
                Text("保存")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )

    if (showDatePicker) {
        val initialMillis = startDate.atStartOfDay(ZoneId.of("UTC")).toInstant().toEpochMilli()
        val datePickerState = rememberDatePickerState(initialSelectedDateMillis = initialMillis)
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        val millis = datePickerState.selectedDateMillis
                        if (millis != null) {
                            val picked = Instant.ofEpochMilli(millis).atZone(ZoneId.of("UTC")).toLocalDate()
                            startDate = WeekCalculator.normalizeToMonday(picked)
                        }
                        showDatePicker = false
                    },
                ) {
                    Text("确定")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) { Text("取消") }
            },
        ) {
            DatePicker(state = datePickerState)
        }
    }
}
