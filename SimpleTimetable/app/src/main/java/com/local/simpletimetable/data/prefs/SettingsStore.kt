package com.local.simpletimetable.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.local.simpletimetable.data.db.SectionTime
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.LocalTime

@Serializable
data class EduBookmark(
    val name: String,
    val url: String,
)

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

enum class ThemeMode {
    SYSTEM, LIGHT, DARK
}

data class AppSettings(
    val currentTimetableId: Long = 0L,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = true,
    val showNonCurrentWeekCourses: Boolean = true,
    val reminderEnabled: Boolean = false,
    val reminderMinutesBefore: Int = 15,
    val backgroundImagePath: String? = null,
    val backgroundAlpha: Float = 0.22f,
    val cardAlpha: Float = 0.92f,
    val hasSavedDefaultSectionTimes: Boolean = false,
    val eduLastUrl: String = "",
    val eduBookmarks: List<EduBookmark> = emptyList(),
)

class SettingsStore(private val context: Context) {

    private val json = Json { ignoreUnknownKeys = true }

    private object Keys {
        val CURRENT_TIMETABLE_ID = longPreferencesKey("current_timetable_id")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        val SHOW_NON_CURRENT = booleanPreferencesKey("show_non_current_week_courses")
        val REMINDER_ENABLED = booleanPreferencesKey("reminder_enabled")
        val REMINDER_MINUTES = intPreferencesKey("reminder_minutes_before")
        val BG_IMAGE_PATH = stringPreferencesKey("background_image_path")
        val BG_ALPHA = floatPreferencesKey("background_alpha")
        val CARD_ALPHA = floatPreferencesKey("card_alpha")
        val SAVED_DEFAULT_SECTION_TIMES = stringPreferencesKey("saved_default_section_times")
        val EDU_LAST_URL = stringPreferencesKey("edu_last_url")
        val EDU_BOOKMARKS = stringPreferencesKey("edu_bookmarks")
    }

    val settingsFlow: Flow<AppSettings> = context.dataStore.data.map { prefs ->
        val themeStr = prefs[Keys.THEME_MODE] ?: ThemeMode.SYSTEM.name
        val themeMode = runCatching { ThemeMode.valueOf(themeStr) }.getOrDefault(ThemeMode.SYSTEM)
        val bookmarks = prefs[Keys.EDU_BOOKMARKS]?.let { raw ->
            runCatching { json.decodeFromString<List<EduBookmark>>(raw) }.getOrDefault(emptyList())
        }.orEmpty()
        AppSettings(
            currentTimetableId = prefs[Keys.CURRENT_TIMETABLE_ID] ?: 0L,
            themeMode = themeMode,
            dynamicColor = prefs[Keys.DYNAMIC_COLOR] ?: true,
            showNonCurrentWeekCourses = prefs[Keys.SHOW_NON_CURRENT] ?: true,
            reminderEnabled = prefs[Keys.REMINDER_ENABLED] ?: false,
            reminderMinutesBefore = prefs[Keys.REMINDER_MINUTES] ?: 15,
            backgroundImagePath = prefs[Keys.BG_IMAGE_PATH]?.takeIf { it.isNotBlank() },
            backgroundAlpha = prefs[Keys.BG_ALPHA] ?: 0.22f,
            cardAlpha = prefs[Keys.CARD_ALPHA] ?: 0.92f,
            hasSavedDefaultSectionTimes = !prefs[Keys.SAVED_DEFAULT_SECTION_TIMES].isNullOrBlank(),
            eduLastUrl = prefs[Keys.EDU_LAST_URL].orEmpty(),
            eduBookmarks = bookmarks,
        )
    }

    suspend fun getSettings(): AppSettings = settingsFlow.first()

    suspend fun setCurrentTimetableId(id: Long) {
        context.dataStore.edit { it[Keys.CURRENT_TIMETABLE_ID] = id }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.dataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setDynamicColor(enabled: Boolean) {
        context.dataStore.edit { it[Keys.DYNAMIC_COLOR] = enabled }
    }

    suspend fun setShowNonCurrentWeekCourses(show: Boolean) {
        context.dataStore.edit { it[Keys.SHOW_NON_CURRENT] = show }
    }

    suspend fun setReminderEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.REMINDER_ENABLED] = enabled }
    }

    suspend fun setReminderMinutesBefore(minutes: Int) {
        context.dataStore.edit { it[Keys.REMINDER_MINUTES] = minutes.coerceIn(1, 120) }
    }

    suspend fun setBackgroundImagePath(path: String?) {
        context.dataStore.edit {
            if (path.isNullOrBlank()) {
                it.remove(Keys.BG_IMAGE_PATH)
            } else {
                it[Keys.BG_IMAGE_PATH] = path
            }
        }
    }

    suspend fun setBackgroundAlpha(alpha: Float) {
        context.dataStore.edit { it[Keys.BG_ALPHA] = alpha.coerceIn(0.05f, 0.85f) }
    }

    suspend fun setCardAlpha(alpha: Float) {
        context.dataStore.edit { it[Keys.CARD_ALPHA] = alpha.coerceIn(0.55f, 1.0f) }
    }

    suspend fun saveDefaultSectionTimes(times: List<SectionTime>) {
        val serialized = times
            .sortedBy { it.sectionIndex }
            .joinToString(";") { "${it.sectionIndex},${it.startTime},${it.endTime}" }
        context.dataStore.edit {
            if (serialized.isBlank()) {
                it.remove(Keys.SAVED_DEFAULT_SECTION_TIMES)
            } else {
                it[Keys.SAVED_DEFAULT_SECTION_TIMES] = serialized
            }
        }
    }

    suspend fun getSavedDefaultSectionTimes(timetableId: Long): List<SectionTime> {
        val raw = context.dataStore.data.first()[Keys.SAVED_DEFAULT_SECTION_TIMES].orEmpty()
        if (raw.isBlank()) return emptyList()
        return raw.split(";").mapNotNull { entry ->
            val parts = entry.split(",")
            if (parts.size != 3) return@mapNotNull null
            val idx = parts[0].toIntOrNull() ?: return@mapNotNull null
            val start = runCatching { LocalTime.parse(parts[1]) }.getOrNull() ?: return@mapNotNull null
            val end = runCatching { LocalTime.parse(parts[2]) }.getOrNull() ?: return@mapNotNull null
            SectionTime(
                timetableId = timetableId,
                sectionIndex = idx,
                startTime = start,
                endTime = end,
            )
        }.sortedBy { it.sectionIndex }
    }

    suspend fun setEduLastUrl(url: String) {
        context.dataStore.edit { it[Keys.EDU_LAST_URL] = url.trim() }
    }

    suspend fun saveEduBookmark(name: String, url: String) {
        val cleanUrl = url.trim()
        if (cleanUrl.isBlank()) return
        val cleanName = name.trim().ifBlank { cleanUrl }
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.EDU_BOOKMARKS]?.let { raw ->
                runCatching { json.decodeFromString<List<EduBookmark>>(raw) }.getOrDefault(emptyList())
            }.orEmpty().filterNot { it.url == cleanUrl }
            val updated = listOf(EduBookmark(cleanName, cleanUrl)) + current
            prefs[Keys.EDU_BOOKMARKS] = json.encodeToString(updated.take(12))
        }
    }

    suspend fun removeEduBookmark(url: String) {
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.EDU_BOOKMARKS]?.let { raw ->
                runCatching { json.decodeFromString<List<EduBookmark>>(raw) }.getOrDefault(emptyList())
            }.orEmpty().filterNot { it.url == url }
            prefs[Keys.EDU_BOOKMARKS] = json.encodeToString(current)
        }
    }
}
