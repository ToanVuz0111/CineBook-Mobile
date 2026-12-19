package com.cinebook.mobile.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.map

internal val Context.themeStore by preferencesDataStore(name = "appearance")
enum class ThemeMode { Dark, Light, System }

class PreferencesRepository(private val store: DataStore<Preferences>) {
    private val key = stringPreferencesKey("theme")
    val theme = store.data.map { prefs ->
        ThemeMode.entries.find { it.name == prefs[key] } ?: ThemeMode.Dark
    }
    suspend fun setTheme(mode: ThemeMode) { store.edit { it[key] = mode.name } }
}
