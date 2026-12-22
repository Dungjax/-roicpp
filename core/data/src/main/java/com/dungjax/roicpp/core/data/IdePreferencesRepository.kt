package com.dungjax.roicpp.core.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.ideDataStore: DataStore<Preferences> by preferencesDataStore(name = "roicpp_settings")

enum class EditorThemeId(val displayName: String, val isDark: Boolean) {
    ONE_DARK("One Dark", true),
    DRACULA("Dracula", true),
    MONOKAI("Monokai", true),
    LIGHT("GitHub Light", false)
}

data class IdeSettings(
    val editorTheme: EditorThemeId = EditorThemeId.ONE_DARK,
    val fontSizeSp: Float = 14f,
    val tabSize: Int = 4,
    val wordWrap: Boolean = false,
    val autoSaveBeforeBuild: Boolean = true,
    val defaultCppStandard: String = "c++20",
    val lspEnabled: Boolean = true,
    val clangFormatStyle: String = "Google",
    val lastOpenedProjectPath: String? = null,
    val manifestUrl: String = DEFAULT_MANIFEST_URL
) {
    companion object {
        const val DEFAULT_MANIFEST_URL =
            "https://github.com/Dungjax/-roicpp/releases/latest/download/manifest.json"
    }
}

@Singleton
class IdePreferencesRepository @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private object Keys {
        val EDITOR_THEME = stringPreferencesKey("editor_theme")
        val FONT_SIZE_SP = floatPreferencesKey("font_size_sp")
        val TAB_SIZE = intPreferencesKey("tab_size")
        val WORD_WRAP = booleanPreferencesKey("word_wrap")
        val AUTO_SAVE = booleanPreferencesKey("auto_save_before_build")
        val CPP_STANDARD = stringPreferencesKey("default_cpp_standard")
        val LSP_ENABLED = booleanPreferencesKey("lsp_enabled")
        val CLANG_FORMAT_STYLE = stringPreferencesKey("clang_format_style")
        val LAST_PROJECT_PATH = stringPreferencesKey("last_project_path")
        val MANIFEST_URL = stringPreferencesKey("toolchain_manifest_url")
    }

    val settingsFlow: Flow<IdeSettings> = context.ideDataStore.data.map { prefs ->
        val themeName = prefs[Keys.EDITOR_THEME] ?: EditorThemeId.ONE_DARK.name
        IdeSettings(
            editorTheme = runCatching { EditorThemeId.valueOf(themeName) }
                .getOrDefault(EditorThemeId.ONE_DARK),
            fontSizeSp = prefs[Keys.FONT_SIZE_SP] ?: 14f,
            tabSize = prefs[Keys.TAB_SIZE] ?: 4,
            wordWrap = prefs[Keys.WORD_WRAP] ?: false,
            autoSaveBeforeBuild = prefs[Keys.AUTO_SAVE] ?: true,
            defaultCppStandard = prefs[Keys.CPP_STANDARD] ?: "c++20",
            lspEnabled = prefs[Keys.LSP_ENABLED] ?: true,
            clangFormatStyle = prefs[Keys.CLANG_FORMAT_STYLE] ?: "Google",
            lastOpenedProjectPath = prefs[Keys.LAST_PROJECT_PATH],
            manifestUrl = prefs[Keys.MANIFEST_URL] ?: IdeSettings.DEFAULT_MANIFEST_URL
        )
    }

    suspend fun updateEditorTheme(theme: EditorThemeId) {
        context.ideDataStore.edit { it[Keys.EDITOR_THEME] = theme.name }
    }

    suspend fun updateFontSize(sizeSp: Float) {
        context.ideDataStore.edit { it[Keys.FONT_SIZE_SP] = sizeSp.coerceIn(10f, 28f) }
    }

    suspend fun updateTabSize(tabSize: Int) {
        context.ideDataStore.edit { it[Keys.TAB_SIZE] = tabSize.coerceIn(2, 8) }
    }

    suspend fun updateWordWrap(enabled: Boolean) {
        context.ideDataStore.edit { it[Keys.WORD_WRAP] = enabled }
    }

    suspend fun updateDefaultCppStandard(std: String) {
        context.ideDataStore.edit { it[Keys.CPP_STANDARD] = std }
    }

    suspend fun updateLspEnabled(enabled: Boolean) {
        context.ideDataStore.edit { it[Keys.LSP_ENABLED] = enabled }
    }

    suspend fun updateClangFormatStyle(style: String) {
        context.ideDataStore.edit { it[Keys.CLANG_FORMAT_STYLE] = style }
    }

    suspend fun updateLastOpenedProject(path: String?) {
        context.ideDataStore.edit { prefs ->
            if (path == null) prefs.remove(Keys.LAST_PROJECT_PATH)
            else prefs[Keys.LAST_PROJECT_PATH] = path
        }
    }

    suspend fun updateManifestUrl(url: String) {
        context.ideDataStore.edit { it[Keys.MANIFEST_URL] = url.trim() }
    }
}
