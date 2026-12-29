package com.local.simpletimetable.ui.eduimport

import android.annotation.SuppressLint
import android.net.http.SslError
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JsResult
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.local.simpletimetable.data.db.CourseWithSlots
import com.local.simpletimetable.data.prefs.AppSettings
import com.local.simpletimetable.data.prefs.EduBookmark
import com.local.simpletimetable.data.prefs.SettingsStore
import com.local.simpletimetable.data.repo.TimetableRepository
import com.local.simpletimetable.domain.WeekCalculator
import com.local.simpletimetable.eduimport.EduWebJsExtractor
import com.local.simpletimetable.eduimport.WebParseSource
import com.local.simpletimetable.ocr.ParsedCourse
import com.local.simpletimetable.ocr.ParsedSlot
import com.local.simpletimetable.ui.common.WeekPickerDialog
import com.local.simpletimetable.ui.course.EditableSlotState
import com.local.simpletimetable.ui.course.SlotEditorCard
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

private const val DESKTOP_USER_AGENT =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EduWebImportScreen(
    repository: TimetableRepository,
    settingsStore: SettingsStore,
    onBack: () -> Unit,
    onImported: (targetName: String, count: Int) -> Unit,
) {
    val vm: EduWebImportViewModel = viewModel(
        factory = EduWebImportViewModel.Factory(repository, settingsStore),
    )
    val state by vm.uiState.collectAsStateWithLifecycle()
    val settings by settingsStore.settingsFlow.collectAsStateWithLifecycle(initialValue = AppSettings())
    val activeTimetable by repository.activeTimetableFlow.collectAsStateWithLifecycle(initialValue = null)
    val existingCourses by repository.activeCoursesFlow.collectAsStateWithLifecycle(initialValue = emptyList())

    val focusManager = LocalFocusManager.current
    val snackbarHostState = remember { SnackbarHostState() }

    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var defaultUserAgent by remember { mutableStateOf("") }
    var canGoBack by remember { mutableStateOf(false) }
    var canGoForward by remember { mutableStateOf(false) }

    var showMoreMenu by remember { mutableStateOf(false) }
    var showBookmarksDialog by remember { mutableStateOf(false) }
    var showAddBookmarkDialog by remember { mutableStateOf(false) }
    var pendingSslDialog by remember { mutableStateOf<Pair<SslErrorHandler, String>?>(null) }
    var pendingJsAlert by remember { mutableStateOf<Pair<String, JsResult>?>(null) }
    var pendingJsConfirm by remember { mutableStateOf<Pair<String, JsResult>?>(null) }

    LaunchedEffect(state.importCompleted) {
        val done = state.importCompleted
        if (done != null) {
            onImported(done.first, done.second)
        }
    }

    LaunchedEffect(state.statusMessage) {
        val msg = state.statusMessage ?: return@LaunchedEffect
        val actionLabel = if (!state.showReviewStep && state.rawExtractedText.isNotBlank() && state.parsedCourses.isEmpty()) {
            "查看文本"
        } else null
        val res = snackbarHostState.showSnackbar(
            message = msg,
            actionLabel = actionLabel,
            duration = SnackbarDuration.Long,
        )
        if (res == SnackbarResult.ActionPerformed) {
            vm.openReviewForManualDebug()
        }
        vm.clearStatusMessage()
    }

    // Cancel any unresolved SSL/JS dialog handlers on dispose
    DisposableEffect(Unit) {
        onDispose {
            pendingSslDialog?.first?.cancel()
            pendingJsAlert?.second?.cancel()
            pendingJsConfirm?.second?.cancel()
            webViewRef?.destroy()
            webViewRef = null
        }
    }

    // Back button behavior: exit review -> webView back -> leave screen
    BackHandler(enabled = state.showReviewStep || canGoBack) {
        if (state.showReviewStep) {
            vm.backToBrowser()
        } else {
            webViewRef?.goBack()
        }
    }

    if (state.showReviewStep) {
        EduWebReviewView(
            state = state,
            currentTimetableName = activeTimetable?.name ?: "当前课表",
            totalWeeks = activeTimetable?.totalWeeks ?: 20,
            maxSections = maxOf(activeTimetable?.sectionsPerDay ?: 12, 16),
            existingCourses = existingCourses,
            snackbarHostState = snackbarHostState,
            onBackToBrowser = { vm.backToBrowser() },
            onToggleSelect = { vm.toggleSelect(it) },
            onSelectAll = { vm.setSelectAll(it) },
            onUpdateCourse = { vm.updateCourse(it) },
            onRemoveCourse = { vm.removeCourse(it) },
            onMergeSameNameChange = { vm.setMergeSameName(it) },
            onCreateNewChange = { vm.setCreateNewTimetable(it) },
            onFirstWeekChange = vm::setFirstWeek,
            onNewTimetableNameChange = { vm.setNewTimetableName(it) },
            onRawTextChange = { vm.updateRawText(it) },
            onReparseRawText = { vm.reparseRawText() },
            onConfirmImport = { vm.confirmImport() },
        )
        return
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
                    }
                },
                title = {
                    OutlinedTextField(
                        value = state.addressInput,
                        onValueChange = { vm.onAddressInputChange(it) },
                        placeholder = { Text("输入学校教务网址…", style = MaterialTheme.typography.bodyMedium) },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Uri,
                            imeAction = ImeAction.Go,
                        ),
                        keyboardActions = KeyboardActions(
                            onGo = {
                                focusManager.clearFocus()
                                val target = vm.navigateTo(state.addressInput)
                                if (target.isNotBlank()) webViewRef?.loadUrl(target)
                            },
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp),
                    )
                },
                actions = {
                    IconButton(onClick = { showBookmarksDialog = true }) {
                        Icon(Icons.Outlined.Bookmarks, contentDescription = "书签")
                    }
                    Box {
                        IconButton(onClick = { showMoreMenu = true }) {
                            Icon(Icons.Outlined.MoreVert, contentDescription = "更多")
                        }
                        DropdownMenu(
                            expanded = showMoreMenu,
                            onDismissRequest = { showMoreMenu = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text("刷新页面") },
                                leadingIcon = { Icon(Icons.Outlined.Refresh, contentDescription = null) },
                                enabled = state.activeUrl.isNotBlank(),
                                onClick = {
                                    showMoreMenu = false
                                    webViewRef?.reload()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("后退") },
                                leadingIcon = { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = null) },
                                enabled = canGoBack,
                                onClick = {
                                    showMoreMenu = false
                                    webViewRef?.goBack()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("前进") },
                                leadingIcon = { Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = null) },
                                enabled = canGoForward,
                                onClick = {
                                    showMoreMenu = false
                                    webViewRef?.goForward()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("收藏当前网址") },
                                leadingIcon = { Icon(Icons.Outlined.BookmarkAdd, contentDescription = null) },
                                enabled = state.activeUrl.isNotBlank() || state.addressInput.isNotBlank(),
                                onClick = {
                                    showMoreMenu = false
                                    showAddBookmarkDialog = true
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(if (state.desktopMode) "切换为手机版网页" else "切换为电脑版网页") },
                                leadingIcon = {
                                    Icon(
                                        if (state.desktopMode) Icons.Outlined.PhoneAndroid else Icons.Outlined.Computer,
                                        contentDescription = null,
                                    )
                                },
                                onClick = {
                                    showMoreMenu = false
                                    vm.toggleDesktopMode()
                                    webViewRef?.let { wv ->
                                        val nextDesktop = !state.desktopMode
                                        wv.settings.userAgentString = if (nextDesktop) DESKTOP_USER_AGENT else defaultUserAgent
                                        if (state.activeUrl.isNotBlank()) wv.reload()
                                    }
                                },
                            )
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = { Text("清除登录态与缓存", color = MaterialTheme.colorScheme.error) },
                                leadingIcon = {
                                    Icon(
                                        Icons.Outlined.CleaningServices,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error,
                                    )
                                },
                                onClick = {
                                    showMoreMenu = false
                                    CookieManager.getInstance().removeAllCookies(null)
                                    CookieManager.getInstance().flush()
                                    WebStorage.getInstance().deleteAllData()
                                    webViewRef?.clearCache(true)
                                    webViewRef?.clearHistory()
                                    vm.showMessage("已清除全部浏览器 Cookie 与缓存")
                                },
                            )
                        }
                    }
                },
            )
        },
        bottomBar = {
            if (state.activeUrl.isNotBlank()) {
                Surface(
                    tonalElevation = 3.dp,
                    shadowElevation = 6.dp,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Button(
                            onClick = {
                                val wv = webViewRef ?: return@Button
                                vm.beginExtraction()
                                wv.evaluateJavascript(EduWebJsExtractor.EXTRACT_SCRIPT) { result ->
                                    vm.onExtractionResult(result)
                                }
                            },
                            enabled = !state.isExtracting,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            if (state.isExtracting) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                )
                                Spacer(Modifier.width(8.dp))
                                Text("正在提取页面课程…")
                            } else {
                                Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("一键提取当前页课表")
                            }
                        }
                    }
                }
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            if (state.isLoading) {
                LinearProgressIndicator(
                    progress = { state.loadProgress / 100f },
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            if (state.activeUrl.isBlank()) {
                EduPortalLanding(
                    addressInput = state.addressInput,
                    bookmarks = settings.eduBookmarks,
                    onGo = { url ->
                        focusManager.clearFocus()
                        vm.navigateTo(url)
                    },
                    onRemoveBookmark = { vm.removeBookmark(it) },
                )
            } else {
                // Embedded WebView
                EduPortalWebView(
                    initialUrl = state.activeUrl,
                    desktopMode = state.desktopMode,
                    onWebViewReady = { wv, origUa ->
                        webViewRef = wv
                        defaultUserAgent = origUa
                    },
                    onNavigationStateChanged = { back, forward ->
                        canGoBack = back
                        canGoForward = forward
                    },
                    onPageUrlUpdated = { url, title -> vm.onPageUrlUpdated(url, title) },
                    onProgressChanged = { vm.onProgressChanged(it) },
                    onSslErrorPrompt = { handler, host -> pendingSslDialog = handler to host },
                    onJsAlert = { msg, res -> pendingJsAlert = msg to res },
                    onJsConfirm = { msg, res -> pendingJsConfirm = msg to res },
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                )
            }
        }
    }

    // Bookmarks selector dialog
    if (showBookmarksDialog) {
        AlertDialog(
            onDismissRequest = { showBookmarksDialog = false },
            title = { Text("教务网址书签") },
            text = {
                if (settings.eduBookmarks.isEmpty()) {
                    Text(
                        text = "还没有收藏的网址。打开学校教务页后，点右上角「⋮ → 收藏当前网址」即可保存。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 320.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        settings.eduBookmarks.forEach { bm ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        showBookmarksDialog = false
                                        val target = vm.navigateTo(bm.url)
                                        if (target.isNotBlank()) webViewRef?.loadUrl(target)
                                    },
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(bm.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(
                                            bm.url,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    IconButton(
                                        onClick = { vm.removeBookmark(bm.url) },
                                        modifier = Modifier.size(32.dp),
                                    ) {
                                        Icon(Icons.Outlined.Delete, contentDescription = "删除书签", modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                if (state.activeUrl.isNotBlank() || state.addressInput.isNotBlank()) {
                    TextButton(
                        onClick = {
                            showBookmarksDialog = false
                            showAddBookmarkDialog = true
                        },
                    ) {
                        Text("收藏当前页")
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { showBookmarksDialog = false }) { Text("关闭") }
            },
        )
    }

    // Add bookmark dialog
    if (showAddBookmarkDialog) {
        var bookmarkName by remember(state.pageTitle, state.activeUrl) {
            mutableStateOf(state.pageTitle.ifBlank { "学校教务系统" })
        }
        AlertDialog(
            onDismissRequest = { showAddBookmarkDialog = false },
            title = { Text("收藏教务网址") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = bookmarkName,
                        onValueChange = { bookmarkName = it },
                        label = { Text("书签名称") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        text = state.activeUrl.ifBlank { state.addressInput },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showAddBookmarkDialog = false
                        vm.saveCurrentBookmark(bookmarkName)
                    },
                ) {
                    Text("保存")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddBookmarkDialog = false }) { Text("取消") }
            },
        )
    }

    // SSL error explicit confirmation dialog (never silently ignore SSL errors)
    pendingSslDialog?.let { (handler, host) ->
        AlertDialog(
            onDismissRequest = {
                handler.cancel()
                pendingSslDialog = null
            },
            title = { Text("安全证书提示") },
            text = {
                Text("网站 $host 的 SSL 证书未受系统信任（部分校内网/自签名教务页面常见此情况）。请仅在确认已连接可信校园网或官方 VPN 时选择继续访问。")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        handler.proceed()
                        pendingSslDialog = null
                    },
                ) {
                    Text("临时继续访问", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        handler.cancel()
                        pendingSslDialog = null
                    },
                ) {
                    Text("取消")
                }
            },
        )
    }

    pendingJsAlert?.let { (msg, res) ->
        AlertDialog(
            onDismissRequest = {
                res.confirm()
                pendingJsAlert = null
            },
            title = { Text("网页提示") },
            text = { Text(msg) },
            confirmButton = {
                TextButton(
                    onClick = {
                        res.confirm()
                        pendingJsAlert = null
                    },
                ) { Text("确定") }
            },
        )
    }

    pendingJsConfirm?.let { (msg, res) ->
        AlertDialog(
            onDismissRequest = {
                res.cancel()
                pendingJsConfirm = null
            },
            title = { Text("网页确认") },
            text = { Text(msg) },
            confirmButton = {
                TextButton(
                    onClick = {
                        res.confirm()
                        pendingJsConfirm = null
                    },
                ) { Text("确定") }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        res.cancel()
                        pendingJsConfirm = null
                    },
                ) { Text("取消") }
            },
        )
    }
}

@Composable
private fun EduPortalLanding(
    addressInput: String,
    bookmarks: List<EduBookmark>,
    onGo: (String) -> Unit,
    onRemoveBookmark: (String) -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            ElevatedCard(
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Language, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(8.dp))
                        Text("从教务系统导入课表", style = MaterialTheme.typography.titleMedium)
                    }
                    Text(
                        text = "1. 在上方地址栏输入或粘贴学校教务网址（校外请先连接学校 VPN）\n2. 在内置浏览器中正常登录并进入「选课结果」或「个人课表」页面\n3. 点击底部「一键提取当前页课表」，核对无误后即可一次性导入整学期课程",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (addressInput.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Button(
                            onClick = { onGo(addressInput) },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("打开网址")
                        }
                    }
                }
            }
        }

        item {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Security,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "隐私说明：本应用不会读取或保存你的教务账号密码，仅在你点击提取时读取当前页面的课表文字；导入完成后可随时在右上角菜单一键清除登录态与缓存。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
            }
        }

        if (bookmarks.isNotEmpty()) {
            item {
                Text(
                    text = "已收藏的教务网址",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            items(bookmarks, key = { it.url }) { bm ->
                ElevatedCard(
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onGo(bm.url) },
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(bm.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                bm.url,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        IconButton(onClick = { onRemoveBookmark(bm.url) }) {
                            Icon(Icons.Outlined.Delete, contentDescription = "删除书签", modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun EduPortalWebView(
    initialUrl: String,
    desktopMode: Boolean,
    onWebViewReady: (WebView, String) -> Unit,
    onNavigationStateChanged: (canGoBack: Boolean, canGoForward: Boolean) -> Unit,
    onPageUrlUpdated: (url: String, title: String?) -> Unit,
    onProgressChanged: (Int) -> Unit,
    onSslErrorPrompt: (SslErrorHandler, String) -> Unit,
    onJsAlert: (String, JsResult) -> Unit,
    onJsConfirm: (String, JsResult) -> Unit,
    modifier: Modifier = Modifier,
) {
    AndroidView(
        modifier = modifier,
        factory = { context ->
            WebView(context).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
                val origUa = settings.userAgentString.orEmpty()
                settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    databaseEnabled = true
                    useWideViewPort = true
                    loadWithOverviewMode = true
                    builtInZoomControls = true
                    displayZoomControls = false
                    setSupportMultipleWindows(false)
                    mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                    if (desktopMode) userAgentString = DESKTOP_USER_AGENT
                }
                CookieManager.getInstance().setAcceptCookie(true)
                CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                        val scheme = request?.url?.scheme?.lowercase()
                        // Allow normal http/https inside WebView; block unknown custom intents
                        return scheme != "http" && scheme != "https"
                    }

                    override fun onPageFinished(view: WebView?, url: String?) {
                        super.onPageFinished(view, url)
                        if (view != null) {
                            onNavigationStateChanged(view.canGoBack(), view.canGoForward())
                            onPageUrlUpdated(url.orEmpty(), view.title)
                        }
                    }

                    override fun onReceivedSslError(view: WebView?, handler: SslErrorHandler?, error: SslError?) {
                        if (handler == null) return
                        val host = error?.url?.let { runCatching { java.net.URI(it).host }.getOrNull() }
                            ?: "教务网站"
                        onSslErrorPrompt(handler, host)
                    }
                }

                webChromeClient = object : WebChromeClient() {
                    override fun onProgressChanged(view: WebView?, newProgress: Int) {
                        onProgressChanged(newProgress)
                    }

                    override fun onReceivedTitle(view: WebView?, title: String?) {
                        onPageUrlUpdated(view?.url.orEmpty(), title)
                    }

                    override fun onJsAlert(view: WebView?, url: String?, message: String?, result: JsResult?): Boolean {
                        if (result == null) return false
                        onJsAlert(message.orEmpty(), result)
                        return true
                    }

                    override fun onJsConfirm(view: WebView?, url: String?, message: String?, result: JsResult?): Boolean {
                        if (result == null) return false
                        onJsConfirm(message.orEmpty(), result)
                        return true
                    }
                }

                onWebViewReady(this, origUa)
                if (initialUrl.isNotBlank()) {
                    loadUrl(initialUrl)
                }
            }
        },
        update = { wv ->
            onNavigationStateChanged(wv.canGoBack(), wv.canGoForward())
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EduWebReviewView(
    state: EduWebImportUiState,
    currentTimetableName: String,
    totalWeeks: Int,
    maxSections: Int,
    existingCourses: List<CourseWithSlots>,
    snackbarHostState: SnackbarHostState,
    onBackToBrowser: () -> Unit,
    onToggleSelect: (String) -> Unit,
    onSelectAll: (Boolean) -> Unit,
    onUpdateCourse: (ParsedCourse) -> Unit,
    onRemoveCourse: (String) -> Unit,
    onMergeSameNameChange: (Boolean) -> Unit,
    onCreateNewChange: (Boolean) -> Unit,
    onFirstWeekChange: (LocalDate) -> Unit,
    onNewTimetableNameChange: (String) -> Unit,
    onRawTextChange: (String) -> Unit,
    onReparseRawText: () -> Unit,
    onConfirmImport: () -> Unit,
) {
    var editingCourse by remember { mutableStateOf<ParsedCourse?>(null) }
    var showRawPanel by remember { mutableStateOf(state.parsedCourses.isEmpty()) }

    var showDatePicker by remember { mutableStateOf(false) }
    if (showDatePicker) {
        val picker = rememberDatePickerState(
            initialSelectedDateMillis = state.firstMonday?.atStartOfDay(ZoneOffset.UTC)?.toInstant()?.toEpochMilli(),
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    enabled = picker.selectedDateMillis != null,
                    onClick = {
                        picker.selectedDateMillis?.let {
                            onFirstWeekChange(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate())
                        }
                        showDatePicker = false
                    },
                ) { Text("确定") }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) { Text("取消") }
            },
        ) { DatePicker(state = picker) }
    }

    val selectedCount = state.parsedCourses.count { it.selected }
    val allSelected = state.parsedCourses.isNotEmpty() && selectedCount == state.parsedCourses.size

    val sourceDesc = when (state.parseSource) {
        WebParseSource.CARD_LIST -> "已通过「选课结果卡片」提取 ${state.parsedCourses.size} 门课程"
        WebParseSource.WEEK_TABLE -> "已通过「周课表表格」提取 ${state.parsedCourses.size} 门课程"
        WebParseSource.FULL_TEXT -> "已通过「页面文本」提取 ${state.parsedCourses.size} 门课程"
        WebParseSource.NONE -> "未自动解析出课程，可检查下方抓取文本并手动修改重解析"
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("确认导入教务课表") },
                navigationIcon = {
                    IconButton(onClick = onBackToBrowser) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回浏览器")
                    }
                },
            )
        },
        bottomBar = {
            if (state.parsedCourses.isNotEmpty()) {
                Surface(tonalElevation = 3.dp, shadowElevation = 6.dp) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                modifier = Modifier.clickable { onCreateNewChange(false) },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RadioButton(selected = !state.createNewTimetable, onClick = { onCreateNewChange(false) })
                                Text("加入当前课表", style = MaterialTheme.typography.bodySmall)
                            }
                            Row(
                                modifier = Modifier.clickable { onCreateNewChange(true) },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RadioButton(selected = state.createNewTimetable, onClick = { onCreateNewChange(true) })
                                Text("新建独立课表", style = MaterialTheme.typography.bodySmall)
                            }
                        }

                        if (state.createNewTimetable) {
                            OutlinedTextField(
                                value = state.newTimetableName,
                                onValueChange = onNewTimetableNameChange,
                                label = { Text("新课表名称") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            OutlinedButton(
                                onClick = { showDatePicker = true },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(state.firstMonday?.let { "第 1 周周一  $it" } ?: "请选择开学第 1 周的日期")
                            }
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text("同名课程自动合并时段", style = MaterialTheme.typography.bodySmall)
                                Switch(checked = state.mergeSameName, onCheckedChange = onMergeSameNameChange)
                            }
                        }

                        Button(
                            onClick = onConfirmImport,
                            enabled = selectedCount > 0 && (!state.createNewTimetable || state.firstMonday != null),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            val target = if (state.createNewTimetable) {
                                state.newTimetableName.ifBlank { "新课表" }
                            } else currentTimetableName
                            Text("导入到「$target」（已选 $selectedCount 门）")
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
            item {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = sourceDesc,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }

            if (state.parsedCourses.isNotEmpty()) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("提取结果（${state.parsedCourses.size} 门）", style = MaterialTheme.typography.titleMedium)
                        TextButton(onClick = { onSelectAll(!allSelected) }) {
                            Text(if (allSelected) "取消全选" else "全选")
                        }
                    }
                }

                items(state.parsedCourses, key = { it.id }) { course ->
                    WebParsedCourseCard(
                        course = course,
                        existingCourses = if (state.createNewTimetable) emptyList() else existingCourses,
                        onToggle = { onToggleSelect(course.id) },
                        onEdit = { editingCourse = course },
                        onRemove = { onRemoveCourse(course.id) },
                    )
                }
            }

            // Expandable raw text debug & reparse panel
            item {
                OutlinedCard(
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showRawPanel = !showRawPanel },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("页面抓取原始文本（可修改后重新解析）", style = MaterialTheme.typography.titleSmall)
                            Icon(
                                imageVector = if (showRawPanel) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                                contentDescription = null,
                            )
                        }
                        AnimatedVisibility(visible = showRawPanel) {
                            Column(modifier = Modifier.padding(top = 10.dp)) {
                                OutlinedTextField(
                                    value = state.rawExtractedText,
                                    onValueChange = onRawTextChange,
                                    minLines = 6,
                                    maxLines = 14,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Spacer(Modifier.height(8.dp))
                                FilledTonalButton(
                                    onClick = onReparseRawText,
                                    enabled = state.rawExtractedText.isNotBlank(),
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
        WebParsedCourseEditDialog(
            course = target,
            totalWeeks = maxOf(totalWeeks, 20),
            maxSections = maxSections,
            onDismiss = { editingCourse = null },
            onSave = { updated ->
                onUpdateCourse(updated)
                editingCourse = null
            },
        )
    }
}

@Composable
private fun WebParsedCourseCard(
    course: ParsedCourse,
    existingCourses: List<CourseWithSlots>,
    onToggle: () -> Unit,
    onEdit: () -> Unit,
    onRemove: () -> Unit,
) {
    val conflicts = remember(course, existingCourses) {
        if (existingCourses.isEmpty()) emptyList()
        else WeekCalculator.findConflicts(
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
                Checkbox(checked = course.selected, onCheckedChange = { onToggle() })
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

            if (course.slots.isNotEmpty()) {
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
                                text = if (slot.weeks.isEmpty()) "请编辑补全周次" else WeekCalculator.formatWeeks(slot.weeks),
                                style = MaterialTheme.typography.bodySmall,
                                color = if (slot.weeks.isEmpty()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (slot.location.isNotBlank()) {
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = slot.location,
                                    style = MaterialTheme.typography.bodySmall,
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
private fun WebParsedCourseEditDialog(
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
        title = { Text("编辑提取课程") },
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
                            editableSlots += EditableSlotState(weeks = (1..minOf(16, totalWeeks)).toSet())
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
                enabled = editableSlots.all { it.weeks.isNotEmpty() },
                onClick = {
                    val cleanName = name.trim().ifBlank { "未命名课程" }
                    val finalSlots = editableSlots.map {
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
                            selected = course.selected || course.slots.any { it.weeks.isEmpty() },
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
