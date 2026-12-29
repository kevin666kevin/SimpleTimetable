package com.local.simpletimetable.ui.week

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.local.simpletimetable.data.backup.IcsImportPreview
import com.local.simpletimetable.data.db.CourseWithSlots
import com.local.simpletimetable.data.prefs.AppSettings
import com.local.simpletimetable.data.prefs.SettingsStore
import com.local.simpletimetable.data.repo.TimetableRepository
import com.local.simpletimetable.domain.SemesterStatus
import com.local.simpletimetable.domain.WeekCalculator
import com.local.simpletimetable.ui.common.CourseDetailSheet
import com.local.simpletimetable.ui.common.IcsFileReader
import com.local.simpletimetable.ui.common.IcsImportPreviewDialog
import com.local.simpletimetable.ui.common.LocalBitmapUtils
import com.local.simpletimetable.ui.common.commitIcsImport
import com.local.simpletimetable.ui.share.TimetableImageExporter
import kotlinx.coroutines.launch
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WeekScreen(
    repository: TimetableRepository,
    settingsStore: SettingsStore,
    onOpenImport: () -> Unit,
    onOpenEduImport: () -> Unit,
    onAddCourse: (day: Int?, startSection: Int?) -> Unit,
    onEditCourse: (courseId: Long) -> Unit,
    onManageTimetables: () -> Unit,
    snackbarHostState: SnackbarHostState,
) {
    val activeTimetable by repository.activeTimetableFlow.collectAsStateWithLifecycle(initialValue = null)
    val courses by repository.activeCoursesFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val sectionTimes by repository.activeSectionTimesFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val settings by settingsStore.settingsFlow.collectAsStateWithLifecycle(initialValue = AppSettings())

    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val today = remember { LocalDate.now() }
    val tt = activeTimetable

    var showWeekJumpDialog by remember { mutableStateOf(false) }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var showClearCoursesConfirm by remember { mutableStateOf(false) }
    var pendingIcsPreview by remember { mutableStateOf<IcsImportPreview?>(null) }
    var selectedDetailCourse by remember { mutableStateOf<CourseWithSlots?>(null) }
    var overlappingPickerCluster by remember { mutableStateOf<SlotCluster?>(null) }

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

    // Background image loader
    var bgBitmap by remember(settings.backgroundImagePath) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(settings.backgroundImagePath) {
        val path = settings.backgroundImagePath
        bgBitmap = if (path != null) LocalBitmapUtils.loadFromFile(path) else null
    }

    if (tt == null) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("正在加载课表…")
        }
        return
    }

    val weekInfo = remember(tt.startDate, tt.totalWeeks, today) {
        WeekCalculator.currentWeekInfo(tt.startDate, tt.totalWeeks, today)
    }
    val initialPage = (weekInfo.displayWeek - 1).coerceIn(0, (tt.totalWeeks - 1).coerceAtLeast(0))
    val pagerState = rememberPagerState(
        initialPage = initialPage,
        pageCount = { tt.totalWeeks.coerceAtLeast(1) },
    )

    // Re-sync pager when switching timetable
    LaunchedEffect(tt.id) {
        val target = (weekInfo.displayWeek - 1).coerceIn(0, (tt.totalWeeks - 1).coerceAtLeast(0))
        pagerState.scrollToPage(target)
    }

    val viewingWeek = pagerState.currentPage + 1
    val isViewingActualCurrentWeek = weekInfo.status == SemesterStatus.IN_PROGRESS && viewingWeek == weekInfo.rawWeek

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { showWeekJumpDialog = true }
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = "第 $viewingWeek 周",
                                    style = MaterialTheme.typography.titleLarge,
                                )
                                Icon(
                                    imageVector = Icons.Outlined.KeyboardArrowDown,
                                    contentDescription = "切换周次",
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            Text(
                                text = tt.name,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                },
                actions = {
                    IconButton(onClick = onOpenImport) {
                        Icon(Icons.Outlined.AddPhotoAlternate, contentDescription = "图片识别导入")
                    }
                    IconButton(onClick = { onAddCourse(null, null) }) {
                        Icon(Icons.Outlined.Add, contentDescription = "添加课程")
                    }
                    Box {
                        IconButton(onClick = { showOverflowMenu = true }) {
                            Icon(Icons.Outlined.MoreVert, contentDescription = "更多")
                        }
                        DropdownMenu(
                            expanded = showOverflowMenu,
                            onDismissRequest = { showOverflowMenu = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text("从教务系统导入") },
                                leadingIcon = { Icon(Icons.Outlined.Language, contentDescription = null) },
                                onClick = {
                                    showOverflowMenu = false
                                    onOpenEduImport()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("导入日历文件 (.ics)") },
                                leadingIcon = { Icon(Icons.Outlined.FileOpen, contentDescription = null) },
                                onClick = {
                                    showOverflowMenu = false
                                    importIcsLauncher.launch(arrayOf("*/*"))
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("分享本周课表图片") },
                                leadingIcon = { Icon(Icons.Outlined.Share, contentDescription = null) },
                                onClick = {
                                    showOverflowMenu = false
                                    scope.launch {
                                        runCatching {
                                            val uri = TimetableImageExporter.exportWeekToImageUri(
                                                context = context,
                                                timetable = tt,
                                                weekNumber = viewingWeek,
                                                courses = courses,
                                                sectionTimes = sectionTimes,
                                                showNonCurrentWeek = settings.showNonCurrentWeekCourses,
                                            )
                                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                                type = "image/png"
                                                putExtra(Intent.EXTRA_STREAM, uri)
                                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                            }
                                            context.startActivity(Intent.createChooser(shareIntent, "分享课表图片"))
                                        }.onFailure {
                                            snackbarHostState.showSnackbar("导出课表图片失败")
                                        }
                                    }
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("切换 / 管理课表") },
                                leadingIcon = { Icon(Icons.Outlined.SwapHoriz, contentDescription = null) },
                                onClick = {
                                    showOverflowMenu = false
                                    onManageTimetables()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("快速跳转周次") },
                                leadingIcon = { Icon(Icons.Outlined.CalendarMonth, contentDescription = null) },
                                onClick = {
                                    showOverflowMenu = false
                                    showWeekJumpDialog = true
                                },
                            )
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = { Text("清空当前课表（保留作息）", color = MaterialTheme.colorScheme.error) },
                                leadingIcon = {
                                    Icon(
                                        Icons.Outlined.DeleteSweep,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error,
                                    )
                                },
                                onClick = {
                                    showOverflowMenu = false
                                    if (courses.isEmpty()) {
                                        scope.launch { snackbarHostState.showSnackbar("当前课表已经是空的") }
                                    } else {
                                        showClearCoursesConfirm = true
                                    }
                                },
                            )
                        }
                    }
                },
            )
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            // Optional custom local background image
            bgBitmap?.let { img ->
                Image(
                    bitmap = img,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .alpha(settings.backgroundAlpha),
                )
            }

            Column(modifier = Modifier.fillMaxSize()) {
                // Non-current week banner
                if (!isViewingActualCurrentWeek) {
                    val bannerText = when (weekInfo.status) {
                        SemesterStatus.BEFORE_START -> "距离开学还有 ${weekInfo.daysUntilStart} 天"
                        SemesterStatus.IN_PROGRESS -> "当前浏览非本周 · 点此回到第 ${weekInfo.rawWeek} 周"
                        SemesterStatus.ENDED -> "本学期课程已结课（共 ${tt.totalWeeks} 周）"
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.85f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = weekInfo.status == SemesterStatus.IN_PROGRESS) {
                                scope.launch {
                                    pagerState.animateScrollToPage((weekInfo.rawWeek - 1).coerceIn(0, tt.totalWeeks - 1))
                                }
                            },
                    ) {
                        Text(
                            text = bannerText,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                        )
                    }
                }

                // Horizontal pager for weeks
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.weight(1f),
                ) { page ->
                    val pageWeek = page + 1
                    val weekDates = remember(tt.startDate, pageWeek) {
                        WeekCalculator.datesOfWeek(tt.startDate, pageWeek)
                    }
                    val dayCount = if (tt.showWeekend) 7 else 5
                    val isRealCurrentWeekPage = weekInfo.status == SemesterStatus.IN_PROGRESS && pageWeek == weekInfo.rawWeek

                    Column(modifier = Modifier.fillMaxSize()) {
                        // Weekday header row
                        WeekdayHeaderRow(
                            weekDates = weekDates,
                            dayCount = dayCount,
                            today = today,
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                        // Grid body
                        WeekGrid(
                            weekNumber = pageWeek,
                            dayCount = dayCount,
                            sectionsPerDay = tt.sectionsPerDay,
                            courses = courses,
                            sectionTimes = sectionTimes,
                            showNonCurrentWeek = settings.showNonCurrentWeekCourses,
                            cardAlpha = settings.cardAlpha,
                            todayDayOfWeek = if (isRealCurrentWeekPage) today.dayOfWeek.value else null,
                            onEmptyCellClick = { day, sec -> onAddCourse(day, sec) },
                            onClusterClick = { cluster ->
                                if (cluster.overlapping.size == 1) {
                                    selectedDetailCourse = cluster.primary.courseWithSlots
                                } else {
                                    overlappingPickerCluster = cluster
                                }
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }

    // Course detail bottom sheet
    selectedDetailCourse?.let { detail ->
        CourseDetailSheet(
            courseWithSlots = detail,
            sectionTimes = sectionTimes,
            currentDisplayWeek = viewingWeek,
            onDismiss = { selectedDetailCourse = null },
            onEdit = { id -> onEditCourse(id) },
            onDelete = { id ->
                scope.launch {
                    repository.deleteCourse(id)
                    snackbarHostState.showSnackbar("已删除「${detail.course.name}」")
                }
            },
        )
    }

    // Overlapping courses chooser dialog
    overlappingPickerCluster?.let { cluster ->
        AlertDialog(
            onDismissRequest = { overlappingPickerCluster = null },
            title = { Text("该时段有多门课程") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    cluster.overlapping.forEach { entry ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    overlappingPickerCluster = null
                                    selectedDetailCourse = entry.courseWithSlots
                                },
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(Color(entry.courseWithSlots.course.color)),
                                )
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = entry.courseWithSlots.course.name,
                                        style = MaterialTheme.typography.titleSmall,
                                    )
                                    val sub = buildList {
                                        add(if (entry.isCurrentWeek) "本周" else "非本周")
                                        add("第${entry.slot.startSection}-${entry.slot.endSection}节")
                                        if (entry.slot.location.isNotBlank()) add(entry.slot.location)
                                    }.joinToString(" · ")
                                    Text(
                                        text = sub,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { overlappingPickerCluster = null }) { Text("关闭") }
            },
        )
    }

    // Week jump dialog
    if (showWeekJumpDialog) {
        AlertDialog(
            onDismissRequest = { showWeekJumpDialog = false },
            title = { Text("选择查看周次") },
            text = {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(5),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 280.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items((1..tt.totalWeeks).toList()) { w ->
                        val isViewing = w == viewingWeek
                        val isActual = weekInfo.status == SemesterStatus.IN_PROGRESS && w == weekInfo.rawWeek
                        Box(
                            modifier = Modifier
                                .height(42.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    when {
                                        isViewing -> MaterialTheme.colorScheme.primary
                                        isActual -> MaterialTheme.colorScheme.primaryContainer
                                        else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                                    },
                                )
                                .clickable {
                                    showWeekJumpDialog = false
                                    scope.launch { pagerState.animateScrollToPage(w - 1) }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    text = "$w",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = if (isViewing || isActual) FontWeight.Bold else FontWeight.Normal,
                                    color = when {
                                        isViewing -> MaterialTheme.colorScheme.onPrimary
                                        isActual -> MaterialTheme.colorScheme.onPrimaryContainer
                                        else -> MaterialTheme.colorScheme.onSurface
                                    },
                                )
                                if (isActual) {
                                    Text(
                                        text = "本周",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (isViewing) MaterialTheme.colorScheme.onPrimary
                                        else MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                if (weekInfo.status == SemesterStatus.IN_PROGRESS && viewingWeek != weekInfo.rawWeek) {
                    TextButton(
                        onClick = {
                            showWeekJumpDialog = false
                            scope.launch {
                                pagerState.animateScrollToPage((weekInfo.rawWeek - 1).coerceIn(0, tt.totalWeeks - 1))
                            }
                        },
                    ) {
                        Text("回到本周")
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { showWeekJumpDialog = false }) { Text("关闭") }
            },
        )
    }

    if (showClearCoursesConfirm) {
        AlertDialog(
            onDismissRequest = { showClearCoursesConfirm = false },
            title = { Text("一键清空课表") },
            text = {
                Text("确定要清空「${tt.name}」中的全部 ${courses.size} 门课程吗？作息时间与学期设置会完整保留，此操作不可撤销。")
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

    pendingIcsPreview?.let { preview ->
        IcsImportPreviewDialog(
            preview = preview,
            currentTimetableName = tt.name,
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
}

@Composable
private fun WeekdayHeaderRow(
    weekDates: List<LocalDate>,
    dayCount: Int,
    today: LocalDate,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.92f))
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier.width(44.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "${weekDates.first().monthValue}月",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        for (d in 1..dayCount) {
            val date = weekDates[d - 1]
            val isToday = date == today
            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = WeekCalculator.dayOfWeekTinyName(d),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (isToday) FontWeight.Bold else FontWeight.Medium,
                    color = if (isToday) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(2.dp))
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(
                            if (isToday) MaterialTheme.colorScheme.primary
                            else Color.Transparent,
                        )
                        .padding(horizontal = 6.dp, vertical = 1.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (date.dayOfMonth == 1) "${date.monthValue}/1" else "${date.dayOfMonth}",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isToday) MaterialTheme.colorScheme.onPrimary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
