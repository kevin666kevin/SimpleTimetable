package com.local.simpletimetable.ui.settings

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccessTime
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.automirrored.outlined.EventNote
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.local.simpletimetable.BuildConfig
import com.local.simpletimetable.data.backup.BackupManager
import com.local.simpletimetable.data.backup.IcsExporter
import com.local.simpletimetable.data.backup.IcsImportPreview
import com.local.simpletimetable.data.prefs.AppSettings
import com.local.simpletimetable.data.prefs.SettingsStore
import com.local.simpletimetable.data.prefs.ThemeMode
import com.local.simpletimetable.data.repo.TimetableRepository
import com.local.simpletimetable.domain.WeekCalculator
import com.local.simpletimetable.reminder.ReminderScheduler
import com.local.simpletimetable.ui.common.IcsFileReader
import com.local.simpletimetable.ui.common.IcsImportPreviewDialog
import com.local.simpletimetable.ui.common.LocalBitmapUtils
import com.local.simpletimetable.ui.common.commitIcsImport
import com.local.simpletimetable.ui.share.TimetableImageExporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    repository: TimetableRepository,
    settingsStore: SettingsStore,
    backupManager: BackupManager,
    onOpenTimetableManage: () -> Unit,
    onOpenSectionTime: () -> Unit,
    onOpenImport: () -> Unit,
    onOpenEduImport: () -> Unit,
    snackbarHostState: SnackbarHostState,
) {
    val settings by settingsStore.settingsFlow.collectAsStateWithLifecycle(initialValue = AppSettings())
    val activeTimetable by repository.activeTimetableFlow.collectAsStateWithLifecycle(initialValue = null)
    val courses by repository.activeCoursesFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val sectionTimes by repository.activeSectionTimesFlow.collectAsStateWithLifecycle(initialValue = emptyList())

    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var pendingImportJson by remember { mutableStateOf<String?>(null) }
    var pendingIcsPreview by remember { mutableStateOf<IcsImportPreview?>(null) }
    var showClearCoursesConfirm by remember { mutableStateOf(false) }

    // Import ICS launcher (use "*/*" because Android often reports .ics as application/octet-stream)
    val importIcsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                runCatching {
                    IcsFileReader.readAndParse(context, uri, sectionTimes)
                }.onSuccess { preview ->
                    pendingIcsPreview = preview
                }.onFailure { err ->
                    snackbarHostState.showSnackbar("解析日历失败：${err.localizedMessage ?: "格式不支持"}")
                }
            }
        }
    }

    // Notification permission launcher (Android 13+)
    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        scope.launch {
            if (granted) {
                settingsStore.setReminderEnabled(true)
                ReminderScheduler.rescheduleNext(context, repository, settingsStore)
                snackbarHostState.showSnackbar("已开启上课提醒")
            } else {
                snackbarHostState.showSnackbar("未授予通知权限，无法发送提醒")
            }
        }
    }

    // Export JSON backup launcher
    val exportJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                runCatching {
                    val json = backupManager.exportAllToJson()
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openOutputStream(uri)?.use { out ->
                            out.write(json.toByteArray(Charsets.UTF_8))
                        }
                    }
                }.onSuccess {
                    snackbarHostState.showSnackbar("JSON 备份已导出")
                }.onFailure {
                    snackbarHostState.showSnackbar("导出失败：${it.localizedMessage}")
                }
            }
        }
    }

    // Import JSON backup launcher
    val importJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                runCatching {
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                    }
                }.onSuccess { content ->
                    if (!content.isNullOrBlank()) {
                        pendingImportJson = content
                    } else {
                        snackbarHostState.showSnackbar("所选文件为空")
                    }
                }.onFailure {
                    snackbarHostState.showSnackbar("读取文件失败")
                }
            }
        }
    }

    // Export ICS launcher
    val exportIcsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/calendar"),
    ) { uri ->
        val tt = activeTimetable
        if (uri != null && tt != null) {
            scope.launch {
                runCatching {
                    val ics = IcsExporter.exportTimetableToIcs(tt, courses, sectionTimes)
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openOutputStream(uri)?.use { out ->
                            out.write(ics.toByteArray(Charsets.UTF_8))
                        }
                    }
                }.onSuccess {
                    snackbarHostState.showSnackbar("已导出 .ics 日历文件，可用系统日历打开导入")
                }.onFailure {
                    snackbarHostState.showSnackbar("导出日历失败")
                }
            }
        }
    }

    // Background image picker
    val bgPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val savedPath = LocalBitmapUtils.copyUriToPrivateBackground(context, uri)
                if (savedPath != null) {
                    settingsStore.setBackgroundImagePath(savedPath)
                    snackbarHostState.showSnackbar("已更新课表背景图")
                } else {
                    snackbarHostState.showSnackbar("背景图保存失败")
                }
            }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(title = { Text("设置") })
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Section 1: Timetable & Schedule
            item {
                SettingsGroupCard(title = "课表与作息") {
                    SettingsNavItem(
                        icon = Icons.Outlined.CalendarMonth,
                        title = "多课表 / 学期管理",
                        subtitle = activeTimetable?.let {
                            "当前：${it.name}（开学 ${it.startDate}，共 ${it.totalWeeks} 周，${it.sectionsPerDay} 节/天）"
                        } ?: "管理课表",
                        onClick = onOpenTimetableManage,
                    )
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    SettingsNavItem(
                        icon = Icons.Outlined.AccessTime,
                        title = "作息时间设置",
                        subtitle = if (settings.hasSavedDefaultSectionTimes) {
                            "自定义上下课时间（已保存默认作息）"
                        } else {
                            "自定义每节课上下课时间、模板生成或保存为默认"
                        },
                        onClick = onOpenSectionTime,
                    )
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    SettingsNavItem(
                        icon = Icons.Outlined.DeleteSweep,
                        title = "一键清空当前课表",
                        subtitle = "清空「${activeTimetable?.name ?: "当前课表"}」全部 ${courses.size} 门课程，保留作息时间",
                        onClick = {
                            if (courses.isEmpty()) {
                                scope.launch { snackbarHostState.showSnackbar("当前课表已经是空的") }
                            } else {
                                showClearCoursesConfirm = true
                            }
                        },
                    )
                }
            }

            // Section 2: Import, Backup & Share
            item {
                SettingsGroupCard(title = "导入、备份与导出") {
                    SettingsNavItem(
                        icon = Icons.Outlined.Language,
                        title = "从教务系统导入（内置浏览器）",
                        subtitle = "登录学校教务网，一键提取「选课结果」或「个人课表」",
                        onClick = onOpenEduImport,
                    )
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    SettingsNavItem(
                        icon = Icons.Outlined.AddPhotoAlternate,
                        title = "图片自动识别导入",
                        subtitle = "上传教务课程截图，离线 OCR 识别并导入",
                        onClick = onOpenImport,
                    )
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    SettingsNavItem(
                        icon = Icons.Outlined.FileOpen,
                        title = "导入日历文件 (.ics)",
                        subtitle = "支持 WakeUp 课表、系统日历及本软件导出的 .ics 文件",
                        onClick = {
                            importIcsLauncher.launch(arrayOf("*/*"))
                        },
                    )
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    SettingsNavItem(
                        icon = Icons.Outlined.Backup,
                        title = "导出 JSON 备份",
                        subtitle = "将全部课表、课程与作息保存为本地文件",
                        onClick = {
                            exportJsonLauncher.launch("simple_timetable_backup_${LocalDate.now()}.json")
                        },
                    )
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    SettingsNavItem(
                        icon = Icons.Outlined.Restore,
                        title = "从 JSON 恢复备份",
                        subtitle = "导入之前导出的备份文件",
                        onClick = {
                            importJsonLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                        },
                    )
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    SettingsNavItem(
                        icon = Icons.AutoMirrored.Outlined.EventNote,
                        title = "导出为系统日历 (.ics)",
                        subtitle = "导出当前课表全部周次日程，兼容安卓/iOS/电脑日历",
                        onClick = {
                            val safeName = (activeTimetable?.name ?: "课表").replace(Regex("""[\\/:*?"<>|]"""), "_")
                            exportIcsLauncher.launch("${safeName}.ics")
                        },
                    )
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    SettingsNavItem(
                        icon = Icons.Outlined.Share,
                        title = "导出本周课表图片",
                        subtitle = "生成高清周课表长图并分享或保存",
                        onClick = {
                            val tt = activeTimetable ?: return@SettingsNavItem
                            scope.launch {
                                val week = WeekCalculator.currentWeekInfo(tt.startDate, tt.totalWeeks).displayWeek
                                runCatching {
                                    val uri = TimetableImageExporter.exportWeekToImageUri(
                                        context = context,
                                        timetable = tt,
                                        weekNumber = week,
                                        courses = courses,
                                        sectionTimes = sectionTimes,
                                        showNonCurrentWeek = settings.showNonCurrentWeekCourses,
                                    )
                                    val intent = Intent(Intent.ACTION_SEND).apply {
                                        type = "image/png"
                                        putExtra(Intent.EXTRA_STREAM, uri)
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    context.startActivity(Intent.createChooser(intent, "分享课表图片"))
                                }.onFailure {
                                    snackbarHostState.showSnackbar("导出课表图片失败")
                                }
                            }
                        },
                    )
                }
            }

            // Section 3: Reminder
            item {
                val exactAlarmAllowed = ReminderScheduler.canScheduleExactAlarms(context)
                SettingsGroupCard(title = "上课提醒") {
                    ListItem(
                        leadingContent = { Icon(Icons.Outlined.NotificationsActive, contentDescription = null) },
                        headlineContent = { Text("课前通知提醒") },
                        supportingContent = { Text("重启手机后自动恢复提醒排程") },
                        trailingContent = {
                            Switch(
                                checked = settings.reminderEnabled,
                                onCheckedChange = { wantEnable ->
                                    if (!wantEnable) {
                                        scope.launch {
                                            settingsStore.setReminderEnabled(false)
                                            ReminderScheduler.cancel(context)
                                        }
                                    } else {
                                        val needPerm = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                            ContextCompat.checkSelfPermission(
                                                context,
                                                Manifest.permission.POST_NOTIFICATIONS,
                                            ) != PackageManager.PERMISSION_GRANTED
                                        if (needPerm) {
                                            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                        } else {
                                            scope.launch {
                                                settingsStore.setReminderEnabled(true)
                                                ReminderScheduler.rescheduleNext(context, repository, settingsStore)
                                                snackbarHostState.showSnackbar("已开启上课提醒")
                                            }
                                        }
                                    }
                                },
                            )
                        },
                    )

                    if (settings.reminderEnabled) {
                        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                            Text(
                                text = "提前提醒时间",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(6.dp))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(5, 10, 15, 20, 30).forEach { mins ->
                                    FilterChip(
                                        selected = settings.reminderMinutesBefore == mins,
                                        onClick = {
                                            scope.launch {
                                                settingsStore.setReminderMinutesBefore(mins)
                                                ReminderScheduler.rescheduleNext(context, repository, settingsStore)
                                            }
                                        },
                                        label = { Text("${mins}分钟") },
                                    )
                                }
                            }
                        }

                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !exactAlarmAllowed) {
                            HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                            SettingsNavItem(
                                icon = Icons.Outlined.Alarm,
                                title = "授予精确闹钟权限（推荐）",
                                subtitle = "未授权时提醒可能延迟数分钟，点此前往系统设置开启",
                                onClick = {
                                    runCatching {
                                        val intent = Intent(
                                            Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                                            Uri.parse("package:${context.packageName}"),
                                        )
                                        context.startActivity(intent)
                                    }
                                },
                            )
                        }
                    }
                }
            }

            // Section 4: Display & Appearance
            item {
                SettingsGroupCard(title = "显示与外观") {
                    ListItem(
                        leadingContent = { Icon(Icons.Outlined.Visibility, contentDescription = null) },
                        headlineContent = { Text("显示非本周课程") },
                        supportingContent = { Text("开启时以浅灰色显示非本周课程，关闭则隐藏") },
                        trailingContent = {
                            Switch(
                                checked = settings.showNonCurrentWeekCourses,
                                onCheckedChange = {
                                    scope.launch { settingsStore.setShowNonCurrentWeekCourses(it) }
                                },
                            )
                        },
                    )

                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))

                    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.Palette, contentDescription = null, modifier = Modifier.size(22.dp))
                            Spacer(Modifier.width(12.dp))
                            Text("主题模式", style = MaterialTheme.typography.bodyLarge)
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(
                                ThemeMode.SYSTEM to "跟随系统",
                                ThemeMode.LIGHT to "浅色",
                                ThemeMode.DARK to "深色",
                            ).forEach { (mode, label) ->
                                FilterChip(
                                    selected = settings.themeMode == mode,
                                    onClick = { scope.launch { settingsStore.setThemeMode(mode) } },
                                    label = { Text(label) },
                                )
                            }
                        }
                    }

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                        ListItem(
                            headlineContent = { Text("Material You 动态取色") },
                            supportingContent = { Text("跟随系统壁纸自动调整配色") },
                            trailingContent = {
                                Switch(
                                    checked = settings.dynamicColor,
                                    onCheckedChange = { scope.launch { settingsStore.setDynamicColor(it) } },
                                )
                            },
                        )
                    }

                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))

                    SettingsNavItem(
                        icon = Icons.Outlined.Image,
                        title = "课表背景图片",
                        subtitle = if (settings.backgroundImagePath != null) "已设置自定义背景图，点击更换" else "点击从相册挑选背景图",
                        onClick = {
                            bgPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                    )

                    if (settings.backgroundImagePath != null) {
                        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text("背景显示透明度", style = MaterialTheme.typography.bodySmall)
                                Text("${(settings.backgroundAlpha * 100).toInt()}%", style = MaterialTheme.typography.bodySmall)
                            }
                            Slider(
                                value = settings.backgroundAlpha,
                                onValueChange = { v -> scope.launch { settingsStore.setBackgroundAlpha(v) } },
                                valueRange = 0.08f..0.75f,
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text("课程卡片不透明度", style = MaterialTheme.typography.bodySmall)
                                Text("${(settings.cardAlpha * 100).toInt()}%", style = MaterialTheme.typography.bodySmall)
                            }
                            Slider(
                                value = settings.cardAlpha,
                                onValueChange = { v -> scope.launch { settingsStore.setCardAlpha(v) } },
                                valueRange = 0.60f..1.0f,
                            )
                            TextButton(
                                onClick = {
                                    scope.launch {
                                        settings.backgroundImagePath?.let { runCatching { File(it).delete() } }
                                        settingsStore.setBackgroundImagePath(null)
                                        snackbarHostState.showSnackbar("已清除背景图")
                                    }
                                },
                                modifier = Modifier.align(Alignment.End),
                            ) {
                                Icon(Icons.Outlined.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("清除背景图")
                            }
                        }
                    }
                }
            }

            // Section 5: About
            item {
                SettingsGroupCard(title = "关于") {
                    ListItem(
                        leadingContent = { Icon(Icons.Outlined.Info, contentDescription = null) },
                        headlineContent = { Text("简课表 v${BuildConfig.VERSION_NAME}") },
                        supportingContent = { Text("纯本地存储 · 无广告 · 无后台 · 仅教务网页导入页按需联网") },
                    )
                }
            }

            item { Spacer(Modifier.height(16.dp)) }
        }
    }

    // ICS import preview & confirmation dialog
    pendingIcsPreview?.let { preview ->
        IcsImportPreviewDialog(
            preview = preview,
            currentTimetableName = activeTimetable?.name ?: "当前课表",
            onDismiss = { pendingIcsPreview = null },
            onConfirm = { createNew, newName, syncStartDate ->
                pendingIcsPreview = null
                scope.launch {
                    runCatching {
                        commitIcsImport(
                            repository = repository,
                            preview = preview,
                            createNewTimetable = createNew,
                            newTimetableName = newName,
                            syncStartDateToCurrent = syncStartDate,
                        )
                    }.onSuccess { (targetName, count) ->
                        snackbarHostState.showSnackbar("已从日历导入 $count 门课程到「$targetName」")
                    }.onFailure { err ->
                        snackbarHostState.showSnackbar("导入失败：${err.localizedMessage}")
                    }
                }
            },
        )
    }

    // Clear current timetable courses confirmation dialog (keeps section times intact)
    if (showClearCoursesConfirm && activeTimetable != null) {
        val tt = activeTimetable!!
        AlertDialog(
            onDismissRequest = { showClearCoursesConfirm = false },
            title = { Text("一键清空课表") },
            text = {
                Text("确定要清空「${tt.name}」中的全部 ${courses.size} 门课程吗？作息时间与学期设置将完整保留，此操作不可撤销。")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearCoursesConfirm = false
                        scope.launch {
                            val removed = repository.clearCoursesInTimetable(tt.id)
                            snackbarHostState.showSnackbar("已清空 $removed 门课程，作息时间已保留")
                        }
                    },
                ) {
                    Text("确认清空", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearCoursesConfirm = false }) { Text("取消") }
            },
        )
    }

    // Import JSON confirmation dialog
    pendingImportJson?.let { raw ->
        AlertDialog(
            onDismissRequest = { pendingImportJson = null },
            title = { Text("选择恢复方式") },
            text = { Text("要将备份里的课表追加到当前列表，还是清空现有数据并完全覆盖？") },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingImportJson = null
                        scope.launch {
                            runCatching { backupManager.importFromJson(raw, replaceAll = false) }
                                .onSuccess { (ttCount, cCount) ->
                                    snackbarHostState.showSnackbar("已追加导入 $ttCount 个课表，共 $cCount 门课程")
                                }
                                .onFailure {
                                    snackbarHostState.showSnackbar("备份文件解析失败：${it.localizedMessage}")
                                }
                        }
                    },
                ) {
                    Text("追加导入")
                }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { pendingImportJson = null }) { Text("取消") }
                    TextButton(
                        onClick = {
                            pendingImportJson = null
                            scope.launch {
                                runCatching { backupManager.importFromJson(raw, replaceAll = true) }
                                    .onSuccess { (ttCount, cCount) ->
                                        snackbarHostState.showSnackbar("已覆盖恢复 $ttCount 个课表，共 $cCount 门课程")
                                    }
                                    .onFailure {
                                        snackbarHostState.showSnackbar("备份文件解析失败：${it.localizedMessage}")
                                    }
                            }
                        },
                    ) {
                        Text("覆盖全部", color = MaterialTheme.colorScheme.error)
                    }
                }
            },
        )
    }
}

@Composable
private fun SettingsGroupCard(
    title: String,
    content: @Composable () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 6.dp),
        )
        ElevatedCard(
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                content()
            }
        }
    }
}

@Composable
private fun SettingsNavItem(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    ListItem(
        leadingContent = { Icon(icon, contentDescription = null) },
        headlineContent = { Text(title) },
        supportingContent = { Text(subtitle) },
        trailingContent = { Icon(Icons.Outlined.ChevronRight, contentDescription = null) },
        modifier = Modifier.clickable(onClick = onClick),
    )
}
