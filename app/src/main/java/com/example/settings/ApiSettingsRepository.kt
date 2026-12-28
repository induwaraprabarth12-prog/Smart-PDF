package com.example.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.geminiSettingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "gemini_settings",
)

enum class GeminiModelOption(
    val id: String,
    val displayTitle: String,
    val subtitle: String,
    val isCustom: Boolean = false,
) {
    GEMINI_2_5_FLASH(
        id = "gemini-2.5-flash",
        displayTitle = "gemini-2.5-flash",
        subtitle = "Fast & Recommended",
    ),
    GEMINI_2_5_FLASH_LITE(
        id = "gemini-2.5-flash-lite",
        displayTitle = "gemini-2.5-flash-lite",
        subtitle = "Lightweight & High Limit",
    ),
    GEMINI_2_5_PRO(
        id = "gemini-2.5-pro",
        displayTitle = "gemini-2.5-pro",
        subtitle = "Complex Reasoning",
    ),
    GEMINI_3_FLASH_PREVIEW(
        id = "gemini-3-flash-preview",
        displayTitle = "gemini-3-flash-preview",
        subtitle = "Next-Gen Preview",
    ),
    CUSTOM(
        id = CUSTOM_MODEL_SENTINEL,
        displayTitle = "Custom Model Name",
        subtitle = "Enter any Gemini model ID manually",
        isCustom = true,
    ),
    ;

    companion object {
        fun fromStoredId(id: String?): GeminiModelOption =
            entries.firstOrNull { it.id == id } ?: GEMINI_2_5_FLASH
    }
}

const val CUSTOM_MODEL_SENTINEL = "__custom__"
const val DEFAULT_GEMINI_MODEL_ID = "gemini-2.5-flash"

private val VALID_MODEL_ID_REGEX = Regex("^[a-zA-Z0-9][a-zA-Z0-9._-]{0,100}$")

data class GeminiApiSettings(
    val apiKey: String = "",
    val selectedOption: GeminiModelOption = GeminiModelOption.GEMINI_2_5_FLASH,
    val customModelName: String = "",
) {
    val hasApiKey: Boolean get() = apiKey.isNotBlank()

    val resolvedModelId: String
        get() = if (selectedOption.isCustom) {
            customModelName.trim().ifEmpty { DEFAULT_GEMINI_MODEL_ID }
        } else {
            selectedOption.id
        }
}

class ApiSettingsRepository(private val context: Context) {

    private object Keys {
        val API_KEY = stringPreferencesKey("gemini_api_key")
        val MODEL_OPTION = stringPreferencesKey("gemini_model_option")
        val CUSTOM_MODEL_NAME = stringPreferencesKey("gemini_custom_model_name")
    }

    val settingsFlow: Flow<GeminiApiSettings> =
        context.geminiSettingsDataStore.data.map { prefs ->
            GeminiApiSettings(
                apiKey = prefs[Keys.API_KEY].orEmpty().trim(),
                selectedOption = GeminiModelOption.fromStoredId(prefs[Keys.MODEL_OPTION]),
                customModelName = prefs[Keys.CUSTOM_MODEL_NAME].orEmpty().trim(),
            )
        }

    suspend fun saveSettings(
        apiKey: String,
        selectedOption: GeminiModelOption,
        customModelName: String,
    ) {
        val cleanKey = apiKey.trim()
        val cleanCustom = customModelName.trim()
        if (selectedOption.isCustom && !isValidModelId(cleanCustom)) {
            throw IllegalArgumentException(
                "Please enter a valid custom model ID (letters, numbers, dots, hyphens, or underscores).",
            )
        }
        context.geminiSettingsDataStore.edit { prefs ->
            prefs[Keys.API_KEY] = cleanKey
            prefs[Keys.MODEL_OPTION] = selectedOption.id
            prefs[Keys.CUSTOM_MODEL_NAME] = cleanCustom
        }
    }

    companion object {
        fun isValidModelId(modelId: String): Boolean =
            VALID_MODEL_ID_REGEX.matches(modelId.trim())
    }
}
