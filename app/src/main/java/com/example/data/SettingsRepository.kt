package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.model.EmojiSourceMode
import com.example.model.ExportImageFormat
import com.example.model.ExportResolutionPreset
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "pixelforge_settings")

enum class AppThemeMode(val label: String) {
    AUTO("Auto"),
    LIGHT("Light"),
    DARK("Dark")
}

data class AppSettings(
    val themeMode: AppThemeMode = AppThemeMode.LIGHT,
    val isDarkTheme: Boolean = false,
    val keepLocalMediaCopy: Boolean = true,
    val unlimitedLayers: Boolean = true,
    val emojiSourceMode: EmojiSourceMode = EmojiSourceMode.SYSTEM,
    val appEmojiFontId: String? = null,
    val exportFormat: ExportImageFormat = ExportImageFormat.PNG,
    val exportResolutionPreset: ExportResolutionPreset = ExportResolutionPreset.RES_5K,
    val exportCustomWidth: Int = 1080,
    val exportCustomHeight: Int = 1080,
    val previewWindowEnabled: Boolean = false,
    val tabHideFeatureEnabled: Boolean = true,
    val hiddenTabIds: Set<String> = emptySet(),
    val creatorViewEnabled: Boolean = false,
    val creatorViewColorArgb: Long = 0xFF00FF00L,
    val favoritePresetIds: Set<String> = emptySet(),
    val recentPresetIds: List<String> = emptyList(),
    val selectedBgRemovalModelId: String = ""
)

class SettingsRepository(private val context: Context) {
    private object Keys {
        val THEME_MODE = stringPreferencesKey("app_theme_mode")
        val DARK_THEME = booleanPreferencesKey("is_dark_theme")
        val KEEP_LOCAL_MEDIA_COPY = booleanPreferencesKey("keep_local_media_copy")
        val UNLIMITED_LAYERS = booleanPreferencesKey("unlimited_layers")
        val EMOJI_SOURCE_MODE = stringPreferencesKey("emoji_source_mode")
        val APP_EMOJI_FONT_ID = stringPreferencesKey("app_emoji_font_id")
        val EXPORT_FORMAT = stringPreferencesKey("export_format")
        val EXPORT_RES_PRESET = stringPreferencesKey("export_resolution_preset")
        val EXPORT_CUSTOM_WIDTH = intPreferencesKey("export_custom_width")
        val EXPORT_CUSTOM_HEIGHT = intPreferencesKey("export_custom_height")
        val PREVIEW_WINDOW_ENABLED = booleanPreferencesKey("preview_window_enabled")
        val TAB_HIDE_FEATURE_ENABLED = booleanPreferencesKey("tab_hide_feature_enabled")
        val HIDDEN_TAB_IDS = stringPreferencesKey("hidden_tab_ids")
        val CREATOR_VIEW_ENABLED = booleanPreferencesKey("creator_view_enabled")
        val CREATOR_VIEW_COLOR_ARGB = longPreferencesKey("creator_view_color_argb")
        val FAVORITE_PRESET_IDS = stringPreferencesKey("favorite_preset_ids")
        val RECENT_PRESET_IDS = stringPreferencesKey("recent_preset_ids")
        val SELECTED_BG_MODEL_ID = stringPreferencesKey("selected_bg_removal_model_id")
    }

    val settingsFlow: Flow<AppSettings> = context.settingsDataStore.data.map { prefs ->
        val mode = runCatching {
            EmojiSourceMode.valueOf(prefs[Keys.EMOJI_SOURCE_MODE] ?: EmojiSourceMode.SYSTEM.name)
        }.getOrDefault(EmojiSourceMode.SYSTEM)
        val resolvedThemeMode = prefs[Keys.THEME_MODE]?.let { raw ->
            runCatching { AppThemeMode.valueOf(raw) }.getOrNull()
        } ?: AppThemeMode.LIGHT
        val resolvedIsDarkTheme = when (resolvedThemeMode) {
            AppThemeMode.LIGHT -> false
            AppThemeMode.DARK -> true
            AppThemeMode.AUTO -> prefs[Keys.DARK_THEME] ?: false
        }
        val expFormat = runCatching {
            ExportImageFormat.valueOf(prefs[Keys.EXPORT_FORMAT] ?: ExportImageFormat.PNG.name)
        }.getOrDefault(ExportImageFormat.PNG)
        val expPreset = ExportResolutionPreset.RES_5K
        val hiddenSet = (prefs[Keys.HIDDEN_TAB_IDS] ?: "")
            .split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toSet()

        val favPresets = (prefs[Keys.FAVORITE_PRESET_IDS] ?: "")
            .split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toSet()
        val recentPresets = (prefs[Keys.RECENT_PRESET_IDS] ?: "")
            .split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        val storedEmojiFontId = prefs[Keys.APP_EMOJI_FONT_ID]
        val resolvedAppEmojiFontId = if (
            storedEmojiFontId.isNullOrBlank() ||
            storedEmojiFontId.startsWith("bundled:")
        ) {
            null
        } else {
            storedEmojiFontId
        }
        val storedBgModelId = prefs[Keys.SELECTED_BG_MODEL_ID].orEmpty()
        val resolvedBgModelId = if (storedBgModelId == "MODNET" || storedBgModelId.startsWith("builtin:")) {
            ""
        } else {
            storedBgModelId
        }

        AppSettings(
            themeMode = resolvedThemeMode,
            isDarkTheme = resolvedIsDarkTheme,
            keepLocalMediaCopy = prefs[Keys.KEEP_LOCAL_MEDIA_COPY] ?: true,
            unlimitedLayers = prefs[Keys.UNLIMITED_LAYERS] ?: true,
            emojiSourceMode = mode,
            appEmojiFontId = resolvedAppEmojiFontId,
            exportFormat = expFormat,
            exportResolutionPreset = expPreset,
            exportCustomWidth = (prefs[Keys.EXPORT_CUSTOM_WIDTH] ?: 1080).coerceIn(64, 8192),
            exportCustomHeight = (prefs[Keys.EXPORT_CUSTOM_HEIGHT] ?: 1080).coerceIn(64, 8192),
            previewWindowEnabled = prefs[Keys.PREVIEW_WINDOW_ENABLED] ?: false,
            tabHideFeatureEnabled = prefs[Keys.TAB_HIDE_FEATURE_ENABLED] ?: true,
            hiddenTabIds = hiddenSet,
            creatorViewEnabled = prefs[Keys.CREATOR_VIEW_ENABLED] ?: false,
            creatorViewColorArgb = prefs[Keys.CREATOR_VIEW_COLOR_ARGB] ?: 0xFF00FF00L,
            favoritePresetIds = favPresets,
            recentPresetIds = recentPresets,
            selectedBgRemovalModelId = resolvedBgModelId
        )
    }

    suspend fun setThemeMode(mode: AppThemeMode) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.THEME_MODE] = mode.name
            when (mode) {
                AppThemeMode.LIGHT -> prefs[Keys.DARK_THEME] = false
                AppThemeMode.DARK -> prefs[Keys.DARK_THEME] = true
                AppThemeMode.AUTO -> Unit
            }
        }
    }

    suspend fun setDarkTheme(enabled: Boolean) {
        setThemeMode(if (enabled) AppThemeMode.DARK else AppThemeMode.LIGHT)
    }

    suspend fun toggleTheme() {
        context.settingsDataStore.edit { prefs ->
            val currentMode = prefs[Keys.THEME_MODE]?.let { raw ->
                runCatching { AppThemeMode.valueOf(raw) }.getOrNull()
            } ?: AppThemeMode.LIGHT
            val nextMode = if (currentMode == AppThemeMode.DARK) AppThemeMode.LIGHT else AppThemeMode.DARK
            prefs[Keys.THEME_MODE] = nextMode.name
            prefs[Keys.DARK_THEME] = (nextMode == AppThemeMode.DARK)
        }
    }

    suspend fun setPreviewWindowEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.PREVIEW_WINDOW_ENABLED] = enabled }
    }

    suspend fun setKeepLocalMediaCopy(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.KEEP_LOCAL_MEDIA_COPY] = enabled }
    }

    suspend fun setUnlimitedLayers(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.UNLIMITED_LAYERS] = enabled }
    }

    suspend fun setTabHideFeatureEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.TAB_HIDE_FEATURE_ENABLED] = enabled }
    }

    suspend fun setHiddenTabIds(ids: Set<String>) {
        context.settingsDataStore.edit {
            it[Keys.HIDDEN_TAB_IDS] = ids.sorted().joinToString(",")
        }
    }

    suspend fun setCreatorViewEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.CREATOR_VIEW_ENABLED] = enabled }
    }

    suspend fun setCreatorViewColorArgb(argb: Long) {
        context.settingsDataStore.edit { it[Keys.CREATOR_VIEW_COLOR_ARGB] = argb }
    }

    suspend fun setEmojiSource(mode: EmojiSourceMode, appEmojiFontId: String?) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.EMOJI_SOURCE_MODE] = mode.name
            if (appEmojiFontId != null) {
                prefs[Keys.APP_EMOJI_FONT_ID] = appEmojiFontId
            } else {
                prefs.remove(Keys.APP_EMOJI_FONT_ID)
            }
        }
    }

    suspend fun setExportPreferences(
        format: ExportImageFormat,
        preset: ExportResolutionPreset,
        customWidth: Int,
        customHeight: Int
    ) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.EXPORT_FORMAT] = format.name
            prefs[Keys.EXPORT_RES_PRESET] = preset.name
            prefs[Keys.EXPORT_CUSTOM_WIDTH] = customWidth.coerceIn(64, 8192)
            prefs[Keys.EXPORT_CUSTOM_HEIGHT] = customHeight.coerceIn(64, 8192)
        }
    }

    suspend fun toggleFavoritePreset(presetId: String) {
        if (presetId.isBlank() || presetId == "none") return
        context.settingsDataStore.edit { prefs ->
            val current = (prefs[Keys.FAVORITE_PRESET_IDS] ?: "")
                .split(',')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .toMutableSet()
            if (!current.add(presetId)) {
                current.remove(presetId)
            }
            prefs[Keys.FAVORITE_PRESET_IDS] = current.joinToString(",")
        }
    }

    suspend fun recordRecentPreset(presetId: String) {
        if (presetId.isBlank() || presetId == "none") return
        context.settingsDataStore.edit { prefs ->
            val current = (prefs[Keys.RECENT_PRESET_IDS] ?: "")
                .split(',')
                .map { it.trim() }
                .filter { it.isNotEmpty() && it != presetId }
            val updated = (listOf(presetId) + current).take(24)
            prefs[Keys.RECENT_PRESET_IDS] = updated.joinToString(",")
        }
    }

    suspend fun setSelectedBgRemovalModelId(modelId: String) {
        context.settingsDataStore.edit { it[Keys.SELECTED_BG_MODEL_ID] = modelId }
    }
}
