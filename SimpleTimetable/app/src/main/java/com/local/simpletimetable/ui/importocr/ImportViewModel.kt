package com.local.simpletimetable.ui.importocr

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.local.simpletimetable.data.repo.TimetableRepository
import com.local.simpletimetable.ocr.CourseTextParser
import com.local.simpletimetable.ocr.OcrEngine
import com.local.simpletimetable.ocr.ParsedCourse
import com.local.simpletimetable.ocr.mergeParsedCourses
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ImportUiState(
    val selectedUris: List<Uri> = emptyList(),
    val isRecognizing: Boolean = false,
    val progressText: String = "",
    val detectedBoxCount: Int = 0,
    val rawText: String = "",
    val parsedCourses: List<ParsedCourse> = emptyList(),
    val mergeSameName: Boolean = true,
    val errorMessage: String? = null,
    val importCompletedCount: Int? = null,
)

class ImportViewModel(
    private val ocrEngine: OcrEngine,
    private val repository: TimetableRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(ImportUiState())
    val uiState: StateFlow<ImportUiState> = _uiState.asStateFlow()

    fun processImages(uris: List<Uri>, append: Boolean = false) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val tt = repository.getActiveTimetable()
            val targetUris = if (append) _uiState.value.selectedUris + uris else uris
            _uiState.update {
                it.copy(
                    selectedUris = targetUris,
                    isRecognizing = true,
                    errorMessage = null,
                    progressText = "正在定位并识别第 1 / ${uris.size} 张图片中的课程方框…",
                )
            }

            val rawBlocks = mutableListOf<String>()
            if (append && _uiState.value.rawText.isNotBlank()) {
                rawBlocks += _uiState.value.rawText
            }
            val parsedAll = if (append) _uiState.value.parsedCourses.toMutableList() else mutableListOf()
            val usedColors = parsedAll.map { it.color }.toMutableSet()
            var totalDetectedBoxes = if (append) _uiState.value.detectedBoxCount else 0
            var failCount = 0

            uris.forEachIndexed { idx, uri ->
                _uiState.update {
                    it.copy(progressText = "正在定位并识别第 ${idx + 1} / ${uris.size} 张图片中的课程方框…")
                }
                val result = runCatching { ocrEngine.recognizeCardsFromUri(uri) }
                result.onSuccess { batch ->
                    for (cardData in batch.cards) {
                        totalDetectedBoxes++
                        val parsed = CourseTextParser.parseCardBox(
                            bodyLines = cardData.bodyLines,
                            headerLines = cardData.headerLines,
                            footerLines = cardData.footerLines,
                            maxWeek = maxOf(tt.totalWeeks, 30),
                            maxSection = 16,
                            existingColors = usedColors,
                        )
                        if (parsed != null) {
                            usedColors += parsed.color
                            parsedAll += parsed
                        }
                        rawBlocks += buildString {
                            appendLine("--- 卡片 $totalDetectedBoxes ---")
                            cardData.bodyLines.forEach { appendLine(it) }
                            if (!parsed?.code.isNullOrBlank()) appendLine("代码：${parsed?.code}")
                            if (parsed?.credit != null) appendLine("学分：${parsed.credit}学分")
                            if (!parsed?.category.isNullOrBlank()) appendLine("性质：${parsed?.category}")
                        }.trimEnd()
                    }
                }.onFailure {
                    failCount++
                }
            }

            val mergedRaw = rawBlocks.joinToString("\n\n")
            val mergedCourses = mergeParsedCourses(parsedAll)
            val err = when {
                failCount == uris.size -> "图片读取或识别失败，请更换清晰的截图重试"
                totalDetectedBoxes == 0 -> "未在图片中检测到带横线的彩色课程方框。请上传教务系统的课程卡片截图（只识别方框内内容）"
                mergedCourses.isEmpty() -> "检测到 $totalDetectedBoxes 个课程方框，但未能解析出有效课程，可展开下方「原始识别文本」检查修改"
                failCount > 0 -> "有 $failCount 张图片未能识别，其余已解析完成"
                else -> null
            }
            _uiState.update {
                it.copy(
                    isRecognizing = false,
                    progressText = "",
                    detectedBoxCount = totalDetectedBoxes,
                    rawText = mergedRaw,
                    parsedCourses = mergedCourses,
                    errorMessage = err,
                )
            }
        }
    }

    fun updateRawText(newText: String) {
        _uiState.update { it.copy(rawText = newText) }
    }

    fun reparseRawText() {
        viewModelScope.launch {
            val tt = repository.getActiveTimetable()
            val parsed = CourseTextParser.parseFromRawText(
                rawText = _uiState.value.rawText,
                maxWeek = maxOf(tt.totalWeeks, 30),
                maxSection = 16,
            )
            _uiState.update {
                it.copy(
                    parsedCourses = mergeParsedCourses(parsed),
                    errorMessage = if (parsed.isEmpty()) "未解析出课程，请确认每张卡片按「课程 / 老师 / 时间 / 地点」分行" else null,
                )
            }
        }
    }

    fun toggleSelect(courseId: String) {
        _uiState.update { state ->
            state.copy(
                parsedCourses = state.parsedCourses.map {
                    if (it.id == courseId) it.copy(selected = !it.selected) else it
                },
            )
        }
    }

    fun setSelectAll(selected: Boolean) {
        _uiState.update { state ->
            state.copy(parsedCourses = state.parsedCourses.map { it.copy(selected = selected) })
        }
    }

    fun setMergeSameName(merge: Boolean) {
        _uiState.update { it.copy(mergeSameName = merge) }
    }

    fun updateCourse(updated: ParsedCourse) {
        _uiState.update { state ->
            state.copy(
                parsedCourses = state.parsedCourses.map {
                    if (it.id == updated.id) updated else it
                },
            )
        }
    }

    fun removeCourse(courseId: String) {
        _uiState.update { state ->
            state.copy(parsedCourses = state.parsedCourses.filterNot { it.id == courseId })
        }
    }

    fun clearError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    fun confirmImport() {
        viewModelScope.launch {
            val selected = _uiState.value.parsedCourses.filter { it.selected && it.slots.isNotEmpty() }
            if (selected.isEmpty()) {
                _uiState.update { it.copy(errorMessage = "请至少勾选一门带有有效上课时段的课程") }
                return@launch
            }
            val tt = repository.getActiveTimetable()
            // Auto-expand timetable bounds if imported courses have higher sections (e.g. 13), weeks, or weekend slots
            val allSlots = selected.flatMap { it.slots }
            val maxSlotSec = allSlots.maxOfOrNull { it.endSection } ?: tt.sectionsPerDay
            val maxSlotWeek = allSlots.flatMap { it.weeks }.maxOrNull() ?: tt.totalWeeks
            val hasWeekend = allSlots.any { it.dayOfWeek >= 6 }
            val needUpdate = maxSlotSec > tt.sectionsPerDay ||
                maxSlotWeek > tt.totalWeeks ||
                (hasWeekend && !tt.showWeekend)
            if (needUpdate) {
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
            val count = repository.importCourses(
                timetableId = tt.id,
                items = payload,
                mergeByName = _uiState.value.mergeSameName,
            )
            _uiState.update { it.copy(importCompletedCount = count) }
        }
    }

    class Factory(
        private val ocrEngine: OcrEngine,
        private val repository: TimetableRepository,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ImportViewModel(ocrEngine, repository) as T
        }
    }
}
