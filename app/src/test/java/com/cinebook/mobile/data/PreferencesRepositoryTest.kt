package com.cinebook.mobile.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.cinebook.mobile.data.local.PreferencesRepository
import com.cinebook.mobile.data.local.ThemeMode
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Test
import org.junit.Rule
import org.junit.Assert.assertEquals
import org.junit.rules.TemporaryFolder

class PreferencesRepositoryTest {
    @get:Rule val folder = TemporaryFolder()
    @Test fun defaultsToDarkAndRestoresSavedModeAfterReopen() = runBlocking {
        suspend fun openStore(name: String, invalid: Boolean = false, block: suspend (PreferencesRepository) -> Unit) {
            val file = folder.root.resolve("$name.preferences_pb")
            val job = SupervisorJob()
            val store = PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) { file }
            try {
                if (invalid) store.edit { it[stringPreferencesKey("theme")] = "unknown" }
                block(PreferencesRepository(store))
            } finally { job.cancelAndJoin() }
        }
        for (mode in ThemeMode.entries) {
            openStore(mode.name) {
                assertEquals(ThemeMode.Dark, it.theme.first())
                it.setTheme(mode)
                assertEquals(mode, it.theme.first())
            }
            openStore(mode.name) { assertEquals(mode, it.theme.first()) }
        }
        openStore("unknown", invalid = true) { assertEquals(ThemeMode.Dark, it.theme.first()) }
    }
}
