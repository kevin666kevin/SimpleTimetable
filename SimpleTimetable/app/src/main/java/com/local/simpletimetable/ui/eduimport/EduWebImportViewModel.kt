package com.local.simpletimetable.ui.eduimport

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.local.simpletimetable.data.db.Timetable
import com.local.simpletimetable.data.prefs.SettingsStore
import com.local.simpletimetable.data.repo.TimetableRepository
import com.local.simpletimetable.domain.WeekCalculator
import com.local.simpletimetable.eduimport.EduWebCourseParser
import com.local.simpletimetable.eduimport.EduWebJsExtractor
import com.local.simpletimetable.eduimport.WebParseSource
import com.local.simpletimetable.ocr.ParsedCourse
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate

data class EduWebImportUiState(
    val addressInput: String = "",
    val activeUrl: String = "",
    val pageTitle: String = "",
    val loadProgress: Int = 0,
    val isLoading: Boolean = false,
    val desktopMode: Boolean = false,
    val isExtracting: Boolean = false,
    val showReviewStep: Boolean = false,
    val parseSource: WebParseSource = WebParseSource.NONE,
    val rawExtractedText: String = "",
    val parsedCourses: List<ParsedCourse> = emptyList(),
    val mergeSameName: Boolean = true,
    val createNewTimetable: Boolean = false,
    val firstMonday: LocalDate? = null,
    val newTimetableName: String = "教务导入课表",
    val statusMessage: String? = null,
    val importCompleted: Pair<String, Int>? = null, // (targetTimetableName, count)
)

class EduWebImportViewModel(
    private val repository: TimetableRepository,
    private val settingsStore: SettingsStore,
) : ViewModel() {

    private val _uiState = MutableStateFlow(EduWebImportUiState())
    val uiState: StateFlow<EduWebImportUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            val savedUrl = settingsStore.getSettings().eduLastUrl
            if (savedUrl.isNotBlank()) {
                _uiState.update {
                    it.copy(addressInput = savedUrl, activeUrl = savedUrl)
                }
            }
        }
    }

    fun onAddressInputChange(text: String) {
        _uiState.update { it.copy(addressInput = text) }
    }

    fun navigateTo(rawUrl: String): String {
        val normalized = normalizeUrl(rawUrl)
        if (normalized.isBlank()) return ""
        _uiState.update {
            it.copy(
                addressInput = normalized,
                activeUrl = normalized,
                showReviewStep = false,
                statusMessage = null,
            )
        }
        viewModelScope.launch {
            settingsStore.setEduLastUrl(normalized)
        }
        return normalized
    }

    fun onPageUrlUpdated(url: String, title: String?) {
        _uiState.update {
            it.copy(
                addressInput = url.ifBlank { it.addressInput },
                activeUrl = url.ifBlank { it.activeUrl },
                pageTitle = title?.takeIf { t -> t.isNotBlank() } ?: it.pageTitle,
            )
        }
        if (url.startsWith("http://") || url.startsWith("https://")) {
            viewModelScope.launch { settingsStore.setEduLastUrl(url) }
        }
    }

    fun onProgressChanged(progress: Int) {
        _uiState.update {
            it.copy(
                loadProgress = progress,
                isLoading = progress in 1..99,
            )
        }
    }

    fun toggleDesktopMode() {
        _uiState.update { it.copy(desktopMode = !it.desktopMode) }
    }

    fun saveCurrentBookmark(customName: String) {
        val url = _uiState.value.activeUrl.ifBlank { normalizeUrl(_uiState.value.addressInput) }
        if (url.isBlank()) return
        val name = customName.trim().ifBlank { _uiState.value.pageTitle.ifBlank { url } }
        viewModelScope.launch {
            settingsStore.saveEduBookmark(name, url)
            _uiState.update { it.copy(statusMessage = "已收藏书签「$name」") }
        }
    }

    fun removeBookmark(url: String) {
        viewModelScope.launch {
            settingsStore.removeEduBookmark(url)
        }
    }

    fun beginExtraction() {
        _uiState.update { it.copy(isExtracting = true, statusMessage = null) }
    }

    fun onExtractionResult(rawJsReturn: String?) {
        viewModelScope.launch {
            val payload = EduWebJsExtractor.decodeJsResult(rawJsReturn)
            if (payload == null) {
                _uiState.update {
                    it.copy(
                        isExtracting = false,
                        statusMessage = "无法读取当前页面内容，请等待网页完全加载后再试",
                    )
                }
                return@launch
            }

            val result = EduWebCourseParser.parsePayload(payload, maxWeek = 30, maxSection = 16)
            if (result.courses.isEmpty()) {
                _uiState.update {
                    it.copy(
                        isExtracting = false,
                        parseSource = WebParseSource.NONE,
                        parsedCourses = emptyList(),
                        rawExtractedText = result.debugRawText,
                        statusMessage = "当前页面未检测到课程数据。请先登录并进入「选课结果」或「个人课表」页面后再点击提取",
                    )
                }
            } else {
                val suggestedName = payload.title
                    .takeIf { it.isNotBlank() && it.length <= 20 && !it.contains("登录") }
                    ?: "教务导入课表"
                _uiState.update {
                    it.copy(
                        isExtracting = false,
                        showReviewStep = true,
                        parseSource = result.source,
                        rawExtractedText = result.debugRawText,
                        parsedCourses = result.courses,
                        newTimetableName = suggestedName,
                        statusMessage = null,
                    )
                }
            }
        }
    }

    fun openReviewForManualDebug() {
        _uiState.update { it.copy(showReviewStep = true) }
    }

    fun backToBrowser() {
        _uiState.update { it.copy(showReviewStep = false) }
    }

    fun updateRawText(text: String) {
        _uiState.update { it.copy(rawExtractedText = text) }
    }

    fun reparseRawText() {
        val parsed = EduWebCourseParser.reparse(_uiState.value.rawExtractedText)
        _uiState.update {
            it.copy(
                parsedCourses = parsed,
                statusMessage = if (parsed.isEmpty()) "未解析出有效课程时段，请检查格式" else "已重新解析出 ${parsed.size} 门课程",
            )
        }
    }

    fun toggleSelect(courseId: String) {
        _uiState.update { s ->
            s.copy(
                parsedCourses = s.parsedCourses.map {
                    if (it.id == courseId) it.copy(selected = !it.selected) else it
                },
            )
        }
    }

    fun setSelectAll(selected: Boolean) {
        _uiState.update { s ->
            s.copy(parsedCourses = s.parsedCourses.map { it.copy(selected = selected) })
        }
    }

    fun setMergeSameName(merge: Boolean) {
        _uiState.update { it.copy(mergeSameName = merge) }
    }

    fun setCreateNewTimetable(createNew: Boolean) {
        _uiState.update { it.copy(createNewTimetable = createNew) }
    }

    fun setFirstWeek(date: LocalDate) {
        _uiState.update { it.copy(firstMonday = WeekCalculator.normalizeToMonday(date)) }
    }

    fun setNewTimetableName(name: String) {
        _uiState.update { it.copy(newTimetableName = name) }
    }

    fun updateCourse(updated: ParsedCourse) {
        _uiState.update { s ->
            s.copy(parsedCourses = s.parsedCourses.map { if (it.id == updated.id) updated else it })
        }
    }

    fun removeCourse(courseId: String) {
        _uiState.update { s ->
            s.copy(parsedCourses = s.parsedCourses.filterNot { it.id == courseId })
        }
    }

    fun showMessage(msg: String) {
        _uiState.update { it.copy(statusMessage = msg) }
    }

    fun clearStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    fun confirmImport() {
        viewModelScope.launch {
            val state = _uiState.value
            val selected = state.parsedCourses.filter { it.selected && it.slots.isNotEmpty() }
            if (selected.isEmpty()) {
                _uiState.update { it.copy(statusMessage = "请至少勾选一门带有有效上课时段的课程") }
                return@launch
            }

            if (selected.any { c -> c.slots.any { it.weeks.isEmpty() } }) {
                showMessage("请先编辑补全所选课程的周次，或取消勾选该课程")
                return@launch
            }
            val allSlots = selected.flatMap { it.slots }
            val maxSlotSec = allSlots.maxOfOrNull { it.endSection } ?: 12
            val maxSlotWeek = allSlots.flatMap { it.weeks }.maxOrNull() ?: 20
            val hasWeekend = allSlots.any { it.dayOfWeek >= 6 }

            if (state.createNewTimetable) {
                val firstMonday = state.firstMonday ?: run {
                    showMessage("请选择新学期第 1 周的日期")
                    return@launch
                }
                val ttName = state.newTimetableName.trim().ifBlank { "教务导入课表" }
                val newId = repository.createTimetable(
                    Timetable(
                        name = ttName,
                        startDate = firstMonday,
                        totalWeeks = maxOf(20, maxSlotWeek).coerceIn(1, 30),
                        sectionsPerDay = maxOf(12, maxSlotSec).coerceIn(1, 16),
                        showWeekend = hasWeekend,
                    ),
                    generateDefaultTimes = true,
                )
                val payload = selected.map { pc ->
                    pc.toCourse(newId) to pc.slots.map { it.toCourseSlot() }
                }
                val count = repository.importCourses(newId, payload, mergeByName = true)
                repository.switchTimetable(newId)
                _uiState.update { it.copy(importCompleted = ttName to count) }
            } else {
                val tt = repository.getActiveTimetable()
                val needExpand = maxSlotSec > tt.sectionsPerDay ||
                    maxSlotWeek > tt.totalWeeks ||
                    (hasWeekend && !tt.showWeekend)
                if (needExpand) {
                    repository.updateTimetable(
                        tt.copy(
                            sectionsPerDay = maxOf(tt.sectionsPerDay, maxSlotSec).coerceAtMost(16),
                            totalWeeks = maxOf(tt.totalWeeks, maxSlotWeek).coerceAtMost(30),
                            showWeekend = tt.showWeekend || hasWeekend,
                        ),
                    )
                }
                val payload = selected.map { pc ->
                    pc.toCourse(tt.id) to pc.slots.map { it.toCourseSlot() }
                }
                val count = repository.importCourses(tt.id, payload, mergeByName = state.mergeSameName)
                _uiState.update { it.copy(importCompleted = tt.name to count) }
            }
        }
    }

    private fun normalizeUrl(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        return when {
            trimmed.startsWith("http://", ignoreCase = true) ||
                trimmed.startsWith("https://", ignoreCase = true) -> trimmed
            else -> "https://$trimmed"
        }
    }

    class Factory(
        private val repository: TimetableRepository,
        private val settingsStore: SettingsStore,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return EduWebImportViewModel(repository, settingsStore) as T
        }
    }
}
