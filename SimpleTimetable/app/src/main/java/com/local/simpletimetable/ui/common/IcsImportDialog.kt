package com.local.simpletimetable.ui.common

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.local.simpletimetable.data.backup.IcsImportPreview
import com.local.simpletimetable.data.backup.IcsImporter
import com.local.simpletimetable.data.db.SectionTime
import com.local.simpletimetable.data.db.Timetable
import com.local.simpletimetable.data.repo.TimetableRepository
import com.local.simpletimetable.domain.WeekCalculator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object IcsFileReader {

    suspend fun readAndParse(
        context: Context,
        uri: Uri,
        referenceSectionTimes: List<SectionTime>,
    ): IcsImportPreview = withContext(Dispatchers.IO) {
        val displayName = queryDisplayName(context, uri)
            ?.removeSuffix(".ics")
            ?.removeSuffix(".ICS")
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: "导入日历课表"

        val content = context.contentResolver.openInputStream(uri)
            ?.bufferedReader(Charsets.UTF_8)
            ?.use { it.readText() }
            ?: throw IllegalArgumentException("无法读取所选日历文件")

        IcsImporter.parseIcs(
            icsContent = content,
            fallbackName = displayName,
            referenceSectionTimes = referenceSectionTimes,
        )
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull()
    }
}

suspend fun commitIcsImport(
    repository: TimetableRepository,
    preview: IcsImportPreview,
    createNewTimetable: Boolean,
    newTimetableName: String,
    syncStartDateToCurrent: Boolean,
): Pair<String, Int> {
    if (createNewTimetable) {
        val ttName = newTimetableName.trim().ifBlank { preview.calendarName }
        val newId = repository.createTimetable(
            Timetable(
                name = ttName,
                startDate = preview.inferredStartDate,
                totalWeeks = preview.inferredTotalWeeks.coerceIn(1, 30),
                sectionsPerDay = maxOf(12, preview.inferredMaxSection).coerceIn(1, 16),
                showWeekend = preview.hasWeekend,
            ),
            generateDefaultTimes = true,
        )
        val payload = preview.courses.map { pc ->
            pc.toCourse(newId) to pc.slots.map { it.toCourseSlot() }
        }
        val count = repository.importCourses(newId, payload, mergeByName = true)
        repository.switchTimetable(newId)
        return ttName to count
    } else {
        val tt = repository.getActiveTimetable()
        val updatedTt = tt.copy(
            startDate = if (syncStartDateToCurrent) preview.inferredStartDate else tt.startDate,
            totalWeeks = maxOf(tt.totalWeeks, preview.inferredTotalWeeks).coerceIn(1, 30),
            sectionsPerDay = maxOf(tt.sectionsPerDay, preview.inferredMaxSection).coerceIn(1, 16),
            showWeekend = tt.showWeekend || preview.hasWeekend,
        )
        if (updatedTt != tt) {
            repository.updateTimetable(updatedTt)
        }
        val payload = preview.courses.map { pc ->
            pc.toCourse(tt.id) to pc.slots.map { it.toCourseSlot() }
        }
        val count = repository.importCourses(tt.id, payload, mergeByName = true)
        return tt.name to count
    }
}

@Composable
fun IcsImportPreviewDialog(
    preview: IcsImportPreview,
    currentTimetableName: String,
    onDismiss: () -> Unit,
    onConfirm: (createNewTimetable: Boolean, newName: String, syncStartDate: Boolean) -> Unit,
) {
    var createNew by remember(preview) { mutableStateOf(true) }
    var newName by remember(preview) { mutableStateOf(preview.calendarName) }
    var syncStartDate by remember(preview) { mutableStateOf(true) }
    val totalSlots = remember(preview) { preview.courses.sumOf { it.slots.size } }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("导入日历文件 (.ics)") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Text(
                            text = "已解析 ${preview.courses.size} 门课程（共 $totalSlots 个上课时段）",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        Text(
                            text = "推断开学周一：${preview.inferredStartDate} · 共 ${preview.inferredTotalWeeks} 周 · 最高第 ${preview.inferredMaxSection} 节",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                        )
                    }
                }

                // Mode 1: Create new timetable
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { createNew = true },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = createNew, onClick = { createNew = true })
                    Spacer(Modifier.width(4.dp))
                    Column {
                        Text("新建为独立课表（推荐）", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                        Text(
                            "自动设置开学日期与节数，沿用已保存的默认作息",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                if (createNew) {
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        label = { Text("新课表名称") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                // Mode 2: Merge into current timetable
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { createNew = false },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = !createNew, onClick = { createNew = false })
                    Spacer(Modifier.width(4.dp))
                    Column {
                        Text("导入到「$currentTimetableName」", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                        Text(
                            "保留现有作息与课程，同名课程自动合并时段",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                if (!createNew) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "同步更新开学日期为 ${preview.inferredStartDate}",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f),
                        )
                        Switch(checked = syncStartDate, onCheckedChange = { syncStartDate = it })
                    }
                }

                HorizontalDivider()

                Text(
                    text = "课程预览",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    preview.courses.forEach { course ->
                        val slotSummary = course.slots.joinToString("；") { s ->
                            val sec = if (s.startSection == s.endSection) "${s.startSection}节"
                            else "${s.startSection}-${s.endSection}节"
                            "${WeekCalculator.dayOfWeekShortName(s.dayOfWeek)}$sec(${WeekCalculator.formatWeeks(s.weeks)})"
                        }
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = course.name + if (course.teacher.isNotBlank()) " · ${course.teacher}" else "",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = slotSummary,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(createNew, newName, syncStartDate) }) {
                Text("确认导入")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}
