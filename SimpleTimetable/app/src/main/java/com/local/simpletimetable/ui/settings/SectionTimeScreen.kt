package com.local.simpletimetable.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.local.simpletimetable.data.db.SectionTime
import com.local.simpletimetable.data.prefs.AppSettings
import com.local.simpletimetable.data.prefs.SettingsStore
import com.local.simpletimetable.data.repo.TimetableRepository
import com.local.simpletimetable.domain.DefaultScheduleTemplates
import kotlinx.coroutines.launch
import java.time.LocalTime
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SectionTimeScreen(
    repository: TimetableRepository,
    settingsStore: SettingsStore,
    onBack: () -> Unit,
) {
    val activeTimetable by repository.activeTimetableFlow.collectAsStateWithLifecycle(initialValue = null)
    val sectionTimes by repository.activeSectionTimesFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val settings by settingsStore.settingsFlow.collectAsStateWithLifecycle(initialValue = AppSettings())
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val timeFmt = remember { DateTimeFormatter.ofPattern("HH:mm") }

    val tt = activeTimetable
    val displayList = remember(tt, sectionTimes) {
        if (tt == null) emptyList()
        else {
            val map = sectionTimes.associateBy { it.sectionIndex }
            val defaults = DefaultScheduleTemplates.generateDefault(tt.id, tt.sectionsPerDay)
            (1..tt.sectionsPerDay).map { idx ->
                map[idx] ?: defaults.first { it.sectionIndex == idx }
            }
        }
    }

    var editingSection by remember { mutableStateOf<SectionTime?>(null) }
    var editingStartStep by remember { mutableStateOf(true) }
    var tempStartTime by remember { mutableStateOf(LocalTime.of(8, 0)) }
    var showTemplateDialog by remember { mutableStateOf(false) }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("作息时间设置") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    TextButton(onClick = { showTemplateDialog = true }) {
                        Icon(Icons.Outlined.AutoFixHigh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("一键生成")
                    }
                },
            )
        },
        bottomBar = {
            if (tt != null && displayList.isNotEmpty()) {
                Surface(
                    tonalElevation = 3.dp,
                    shadowElevation = 6.dp,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (settings.hasSavedDefaultSectionTimes) {
                            OutlinedButton(
                                onClick = {
                                    scope.launch {
                                        val ok = repository.applySavedDefaultSectionTimes(tt.id, tt.sectionsPerDay)
                                        snackbarHostState.showSnackbar(
                                            if (ok) "已恢复保存的默认作息" else "尚未保存过默认作息",
                                        )
                                    }
                                },
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Outlined.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("恢复已保存")
                            }
                        }
                        Button(
                            onClick = {
                                scope.launch {
                                    repository.saveSectionTimesAsDefault(tt.id, displayList)
                                    snackbarHostState.showSnackbar("作息已保存为默认，清空课表或新建学期都会自动保留")
                                }
                            },
                            modifier = Modifier.weight(1.3f),
                        ) {
                            Icon(Icons.Outlined.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("保存作息")
                        }
                    }
                }
            }
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Text(
                    text = "点击任意节次修改上下课时间。点击下方「保存作息」可将当前作息存为默认模板，清空课表或新建学期时自动保留。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 4.dp),
                )
            }
            items(displayList, key = { it.sectionIndex }) { st ->
                ElevatedCard(
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            editingSection = st
                            editingStartStep = true
                            tempStartTime = st.startTime
                        },
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "第 ${st.sectionIndex} 节",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Outlined.Schedule,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "${st.startTime.format(timeFmt)} - ${st.endTime.format(timeFmt)}",
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                }
            }
        }
    }

    // Two-step time picker (start -> end)
    editingSection?.let { target ->
        val initialTime = if (editingStartStep) target.startTime else {
            if (target.endTime.isAfter(tempStartTime)) target.endTime else tempStartTime.plusMinutes(45)
        }
        val pickerState = rememberTimePickerState(
            initialHour = initialTime.hour,
            initialMinute = initialTime.minute,
            is24Hour = true,
        )
        AlertDialog(
            onDismissRequest = { editingSection = null },
            title = {
                Text(
                    if (editingStartStep) "第 ${target.sectionIndex} 节 · 上课时间"
                    else "第 ${target.sectionIndex} 节 · 下课时间",
                )
            },
            text = {
                TimePicker(state = pickerState)
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val picked = LocalTime.of(pickerState.hour, pickerState.minute)
                        if (editingStartStep) {
                            tempStartTime = picked
                            editingStartStep = false
                        } else {
                            val finalEnd = if (picked.isAfter(tempStartTime)) picked else tempStartTime.plusMinutes(45)
                            val updatedList = displayList.map {
                                if (it.sectionIndex == target.sectionIndex) {
                                    it.copy(startTime = tempStartTime, endTime = finalEnd)
                                } else it
                            }
                            editingSection = null
                            if (tt != null) {
                                scope.launch {
                                    repository.saveSectionTimes(tt.id, updatedList)
                                }
                            }
                        }
                    },
                ) {
                    Text(if (editingStartStep) "下一步（下课时间）" else "确定")
                }
            },
            dismissButton = {
                TextButton(onClick = { editingSection = null }) { Text("取消") }
            },
        )
    }

    if (showTemplateDialog && tt != null) {
        TemplateGeneratorDialog(
            onDismiss = { showTemplateDialog = false },
            onGenerate = { morningHour, morningMin, afternoonHour, eveningHour, classLen, shortBreak ->
                showTemplateDialog = false
                val generated = DefaultScheduleTemplates.generateDefault(
                    timetableId = tt.id,
                    sectionsPerDay = tt.sectionsPerDay,
                    morningStart = LocalTime.of(morningHour, morningMin),
                    afternoonStart = LocalTime.of(afternoonHour, 0),
                    eveningStart = LocalTime.of(eveningHour, 0),
                    classDurationMinutes = classLen,
                    shortBreakMinutes = shortBreak,
                    bigBreakMinutes = shortBreak + 10,
                )
                scope.launch {
                    repository.saveSectionTimes(tt.id, generated)
                    snackbarHostState.showSnackbar("已按模板生成作息，可点下方「保存作息」设为默认")
                }
            },
        )
    }
}

@Composable
private fun TemplateGeneratorDialog(
    onDismiss: () -> Unit,
    onGenerate: (morningH: Int, morningM: Int, afternoonH: Int, eveningH: Int, classLen: Int, shortBreak: Int) -> Unit,
) {
    var morningOption by remember { mutableIntStateOf(0) }
    var afternoonHour by remember { mutableIntStateOf(14) }
    var eveningHour by remember { mutableIntStateOf(19) }
    var classLen by remember { mutableIntStateOf(45) }
    var shortBreak by remember { mutableIntStateOf(10) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("按模板一键生成作息表") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("上午第一节开始时间", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("08:00", "08:20", "08:30").forEachIndexed { idx, label ->
                        FilterChip(
                            selected = morningOption == idx,
                            onClick = { morningOption = idx },
                            label = { Text(label) },
                        )
                    }
                }

                Text("下午 / 晚上开始时间", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(13 to "下午13:00", 14 to "下午14:00").forEach { (h, label) ->
                        FilterChip(
                            selected = afternoonHour == h,
                            onClick = { afternoonHour = h },
                            label = { Text(label) },
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(18 to "晚上18:00", 19 to "晚上19:00").forEach { (h, label) ->
                        FilterChip(
                            selected = eveningHour == h,
                            onClick = { eveningHour = h },
                            label = { Text(label) },
                        )
                    }
                }

                Text("单节课时长（分钟）", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(40, 45, 50).forEach { len ->
                        FilterChip(
                            selected = classLen == len,
                            onClick = { classLen = len },
                            label = { Text("${len}分钟") },
                        )
                    }
                }

                Text("课间休息（分钟）", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(5, 10, 15).forEach { br ->
                        FilterChip(
                            selected = shortBreak == br,
                            onClick = { shortBreak = br },
                            label = { Text("${br}分钟") },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val mMin = when (morningOption) {
                        1 -> 20
                        2 -> 30
                        else -> 0
                    }
                    onGenerate(8, mMin, afternoonHour, eveningHour, classLen, shortBreak)
                },
            ) {
                Text("生成并覆盖")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}
