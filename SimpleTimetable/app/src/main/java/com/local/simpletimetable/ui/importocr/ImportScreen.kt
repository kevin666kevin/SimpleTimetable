package com.local.simpletimetable.ui.importocr

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.local.simpletimetable.data.db.CourseWithSlots
import com.local.simpletimetable.data.repo.TimetableRepository
import com.local.simpletimetable.domain.WeekCalculator
import com.local.simpletimetable.ocr.OcrEngine
import com.local.simpletimetable.ocr.ParsedCourse
import com.local.simpletimetable.ocr.ParsedSlot
import com.local.simpletimetable.ui.common.LocalBitmapUtils
import com.local.simpletimetable.ui.common.WeekPickerDialog
import com.local.simpletimetable.ui.course.EditableSlotState
import com.local.simpletimetable.ui.course.SlotEditorCard
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImportScreen(
    ocrEngine: OcrEngine,
    repository: TimetableRepository,
    onBack: () -> Unit,
    onImported: (Int) -> Unit,
) {
    val vm: ImportViewModel = viewModel(factory = ImportViewModel.Factory(ocrEngine, repository))
    val state by vm.uiState.collectAsStateWithLifecycle()
    val activeTimetable by repository.activeTimetableFlow.collectAsStateWithLifecycle(initialValue = null)
    val existingCourses by repository.activeCoursesFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val context = LocalContext.current

    var showRawTextPanel by remember { mutableStateOf(false) }
    var editingCourse by remember { mutableStateOf<ParsedCourse?>(null) }
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }

    LaunchedEffect(state.importCompletedCount) {
        val count = state.importCompletedCount
        if (count != null) {
            onImported(count)
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 10),
    ) { uris ->
        if (uris.isNotEmpty()) {
            vm.processImages(uris, append = state.parsedCourses.isNotEmpty())
        }
    }

    val takePictureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture(),
    ) { success ->
        val uri = pendingCameraUri
        if (success && uri != null) {
            vm.processImages(listOf(uri), append = state.parsedCourses.isNotEmpty())
        }
    }

    val selectedCount = state.parsedCourses.count { it.selected }
    val allSelected = state.parsedCourses.isNotEmpty() && selectedCount == state.parsedCourses.size

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("图片识别导入") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
                    }
                },
            )
        },
        bottomBar = {
            if (state.parsedCourses.isNotEmpty()) {
                Surface(
                    tonalElevation = 3.dp,
                    shadowElevation = 6.dp,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "同名课程自动合并时段",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Switch(
                                checked = state.mergeSameName,
                                onCheckedChange = { vm.setMergeSameName(it) },
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Button(
                            onClick = { vm.confirmImport() },
                            enabled = selectedCount > 0 && !state.isRecognizing,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("加入「${activeTimetable?.name ?: "当前课表"}」（已选 $selectedCount 门）")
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
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Source selection card
            item {
                ElevatedCard(
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = "上传教务课程卡片截图（仅识别方框内）",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "自动定位彩色课程方框及第一条横线下方区域，严格按「课程 → 老师 → 时间 → 地点」提取，自动忽略框外文字，支持多图与长截图。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(14.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Button(
                                onClick = {
                                    photoPickerLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                },
                                enabled = !state.isRecognizing,
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Outlined.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("相册选图")
                            }
                            FilledTonalButton(
                                onClick = {
                                    val captureDir = File(context.cacheDir, "captures").apply { mkdirs() }
                                    val file = File(captureDir, "capture_${System.currentTimeMillis()}.jpg")
                                    val uri = FileProvider.getUriForFile(
                                        context,
                                        "${context.packageName}.fileprovider",
                                        file,
                                    )
                                    pendingCameraUri = uri
                                    takePictureLauncher.launch(uri)
                                },
                                enabled = !state.isRecognizing,
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Outlined.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("拍照识别")
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = { showRawTextPanel = true },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.Outlined.ContentPaste, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("粘贴或编辑文本直接解析")
                        }
                    }
                }
            }

            // Recognizing progress
            if (state.isRecognizing) {
                item {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        Text(
                            text = state.progressText,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }

            // Selected thumbnails
            if (state.selectedUris.isNotEmpty()) {
                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(state.selectedUris) { uri ->
                            ThumbnailPreview(uri = uri)
                        }
                    }
                }
            }

            // Error / hint banner
            state.errorMessage?.let { msg ->
                item {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.WarningAmber,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = msg,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }

            // Parsed courses header
            if (state.parsedCourses.isNotEmpty()) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = if (state.detectedBoxCount > 0) {
                                "识别结果（检测到 ${state.detectedBoxCount} 个方框，${state.parsedCourses.size} 门课）"
                            } else {
                                "识别结果（${state.parsedCourses.size} 门课）"
                            },
                            style = MaterialTheme.typography.titleMedium,
                        )
                        TextButton(onClick = { vm.setSelectAll(!allSelected) }) {
                            Text(if (allSelected) "取消全选" else "全选")
                        }
                    }
                }

                items(state.parsedCourses, key = { it.id }) { course ->
                    ParsedCourseCard(
                        course = course,
                        existingCourses = existingCourses,
                        onToggle = { vm.toggleSelect(course.id) },
                        onEdit = { editingCourse = course },
                        onRemove = { vm.removeCourse(course.id) },
                    )
                }
            }

            // Expandable raw text editor for manual correction + reparse
            item {
                OutlinedCard(
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showRawTextPanel = !showRawTextPanel },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "原始识别文本（可修改后重新解析）",
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Icon(
                                imageVector = if (showRawTextPanel) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                                contentDescription = null,
                            )
                        }
                        AnimatedVisibility(visible = showRawTextPanel) {
                            Column(modifier = Modifier.padding(top = 10.dp)) {
                                OutlinedTextField(
                                    value = state.rawText,
                                    onValueChange = { vm.updateRawText(it) },
                                    placeholder = {
                                        Text("可粘贴或修改识别文字，例如：\n操作系统\n赵宇 吴江红\n1-14周>>星期二>>1-2节\n泰达西院>>8->>311(d)")
                                    },
                                    minLines = 5,
                                    maxLines = 12,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Spacer(Modifier.height(8.dp))
                                FilledTonalButton(
                                    onClick = { vm.reparseRawText() },
                                    enabled = state.rawText.isNotBlank(),
                                    modifier = Modifier.align(Alignment.End),
                                ) {
                                    Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("重新解析")
                                }
                            }
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(16.dp)) }
        }
    }

    editingCourse?.let { target ->
        ParsedCourseEditDialog(
            course = target,
            totalWeeks = activeTimetable?.totalWeeks ?: 20,
            maxSections = activeTimetable?.sectionsPerDay ?: 12,
            onDismiss = { editingCourse = null },
            onSave = { updated ->
                vm.updateCourse(updated)
                editingCourse = null
            },
        )
    }
}

@Composable
private fun ThumbnailPreview(uri: Uri) {
    val context = LocalContext.current
    var bitmap by remember(uri) { mutableStateOf<ImageBitmap?>(null) }

    LaunchedEffect(uri) {
        bitmap = LocalBitmapUtils.loadFromUri(context, uri, maxDimension = 260)
    }

    Box(
        modifier = Modifier
            .size(72.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        bitmap?.let { img ->
            Image(
                bitmap = img,
                contentDescription = "已选截图",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
private fun ParsedCourseCard(
    course: ParsedCourse,
    existingCourses: List<CourseWithSlots>,
    onToggle: () -> Unit,
    onEdit: () -> Unit,
    onRemove: () -> Unit,
) {
    val conflicts = remember(course, existingCourses) {
        WeekCalculator.findConflicts(
            candidates = course.slots.map { it.toCourseSlot() },
            existingCourses = existingCourses,
        )
    }

    ElevatedCard(
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(
                    checked = course.selected,
                    onCheckedChange = { onToggle() },
                )
                Box(
                    modifier = Modifier
                        .width(4.dp)
                        .height(32.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(Color(if (course.color != 0) course.color else 0xFF4A78D6.toInt())),
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = course.name,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val meta = buildList {
                        if (course.teacher.isNotBlank()) add(course.teacher)
                        if (course.credit != null) add("${course.credit}学分")
                        if (course.category.isNotBlank()) add(course.category)
                    }.joinToString(" · ")
                    if (meta.isNotBlank()) {
                        Text(
                            text = meta,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                IconButton(onClick = onEdit) {
                    Icon(Icons.Outlined.Edit, contentDescription = "编辑", modifier = Modifier.size(20.dp))
                }
                IconButton(onClick = onRemove) {
                    Icon(Icons.Outlined.Delete, contentDescription = "移除", modifier = Modifier.size(20.dp))
                }
            }

            if (course.slots.isEmpty()) {
                Text(
                    text = "未识别到具体上课时段，请点击编辑补充",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(start = 12.dp, top = 4.dp),
                )
            } else {
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                Column(
                    modifier = Modifier.padding(horizontal = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    course.slots.forEach { slot ->
                        val secStr = if (slot.startSection == slot.endSection) {
                            "第${slot.startSection}节"
                        } else {
                            "第${slot.startSection}-${slot.endSection}节"
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "${WeekCalculator.dayOfWeekShortName(slot.dayOfWeek)} $secStr",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = WeekCalculator.formatWeeks(slot.weeks),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (slot.location.isNotBlank()) {
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = slot.location,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
            }

            if (conflicts.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.WarningAmber,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.onErrorContainer,
                        )
                        Spacer(Modifier.width(6.dp))
                        val first = conflicts.first()
                        Text(
                            text = "与「${first.existingCourseName}」${WeekCalculator.dayOfWeekShortName(first.dayOfWeek)} 第${first.overlappingSections.first}-${first.overlappingSections.last}节冲突",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ParsedCourseEditDialog(
    course: ParsedCourse,
    totalWeeks: Int,
    maxSections: Int,
    onDismiss: () -> Unit,
    onSave: (ParsedCourse) -> Unit,
) {
    var name by remember(course) { mutableStateOf(course.name) }
    var teacher by remember(course) { mutableStateOf(course.teacher) }
    var creditStr by remember(course) { mutableStateOf(course.credit?.toString().orEmpty()) }
    var category by remember(course) { mutableStateOf(course.category) }
    val editableSlots = remember(course) {
        mutableStateListOf<EditableSlotState>().apply {
            if (course.slots.isEmpty()) {
                add(EditableSlotState(weeks = (1..minOf(16, totalWeeks)).toSet()))
            } else {
                course.slots.forEach { s ->
                    add(
                        EditableSlotState(
                            dayOfWeek = s.dayOfWeek,
                            startSection = s.startSection,
                            endSection = s.endSection,
                            weeks = s.weeks,
                            location = s.location,
                        ),
                    )
                }
            }
        }
    }
    var weekPickerIndex by remember { mutableStateOf<Int?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("编辑识别结果") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("课程名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = teacher,
                    onValueChange = { teacher = it },
                    label = { Text("授课教师") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = creditStr,
                        onValueChange = { creditStr = it },
                        label = { Text("学分") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = category,
                        onValueChange = { category = it },
                        label = { Text("性质") },
                        singleLine = true,
                        modifier = Modifier.weight(1.3f),
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("上课时段", style = MaterialTheme.typography.titleSmall)
                    TextButton(
                        onClick = {
                            editableSlots += EditableSlotState(
                                weeks = (1..minOf(16, totalWeeks)).toSet(),
                            )
                        },
                    ) {
                        Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Text("添加")
                    }
                }

                editableSlots.forEachIndexed { idx, slot ->
                    SlotEditorCard(
                        index = idx,
                        slot = slot,
                        maxSections = maxSections,
                        canDelete = editableSlots.size > 1,
                        onUpdate = { editableSlots[idx] = it },
                        onPickWeeks = { weekPickerIndex = idx },
                        onDelete = { editableSlots.removeAt(idx) },
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val cleanName = name.trim().ifBlank { "未命名课程" }
                    val finalSlots = editableSlots.filter { it.weeks.isNotEmpty() }.map {
                        ParsedSlot(
                            dayOfWeek = it.dayOfWeek,
                            startSection = it.startSection,
                            endSection = it.endSection,
                            weeks = it.weeks,
                            location = it.location.trim(),
                        )
                    }
                    onSave(
                        course.copy(
                            name = cleanName,
                            teacher = teacher.trim(),
                            credit = creditStr.trim().toFloatOrNull(),
                            category = category.trim(),
                            slots = finalSlots,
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

    weekPickerIndex?.let { idx ->
        val slot = editableSlots.getOrNull(idx)
        if (slot != null) {
            WeekPickerDialog(
                initialWeeks = slot.weeks,
                totalWeeks = totalWeeks,
                onDismiss = { weekPickerIndex = null },
                onConfirm = { newWeeks ->
                    editableSlots[idx] = slot.copy(weeks = newWeeks)
                    weekPickerIndex = null
                },
            )
        }
    }
}
