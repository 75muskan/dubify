package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.core.AppUiLanguage
import com.example.core.OutputMode
import com.example.core.TargetLanguage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dubifyDataStore: DataStore<Preferences> by preferencesDataStore(name = "dubify_prefs")

class LanguagePreferences(private val context: Context) {
    private object Keys {
        val UI_LANGUAGE = stringPreferencesKey("ui_language")
        val TARGET_LANGUAGE = stringPreferencesKey("target_language")
        val OUTPUT_MODE = stringPreferencesKey("output_mode")
    }

    val uiLanguageFlow: Flow<AppUiLanguage> = context.dubifyDataStore.data.map { prefs ->
        AppUiLanguage.fromCode(prefs[Keys.UI_LANGUAGE])
    }

    val targetLanguageFlow: Flow<TargetLanguage> = context.dubifyDataStore.data.map { prefs ->
        TargetLanguage.fromCode(prefs[Keys.TARGET_LANGUAGE])
    }

    val outputModeFlow: Flow<OutputMode> = context.dubifyDataStore.data.map { prefs ->
        OutputMode.fromCode(prefs[Keys.OUTPUT_MODE])
    }

    suspend fun setUiLanguage(language: AppUiLanguage) {
        context.dubifyDataStore.edit { prefs ->
            prefs[Keys.UI_LANGUAGE] = language.code
        }
    }

    suspend fun setTargetLanguage(language: TargetLanguage) {
        context.dubifyDataStore.edit { prefs ->
            prefs[Keys.TARGET_LANGUAGE] = language.code
        }
    }

    suspend fun setOutputMode(mode: OutputMode) {
        context.dubifyDataStore.edit { prefs ->
            prefs[Keys.OUTPUT_MODE] = mode.code
        }
    }
}
