package com.cinebook.mobile

import android.app.Application
import com.cinebook.mobile.di.AppContainer
import com.cinebook.mobile.data.local.PreferencesRepository
import com.cinebook.mobile.data.local.themeStore

class CineBookApplication : Application() {
    val container by lazy { AppContainer(BuildConfig.API_BASE_URL, PreferencesRepository(themeStore)) }
}
