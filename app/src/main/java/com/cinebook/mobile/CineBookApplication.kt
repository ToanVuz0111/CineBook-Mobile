package com.cinebook.mobile

import android.app.Application
import com.cinebook.mobile.di.AppContainer

class CineBookApplication : Application() {
    val container by lazy { AppContainer(BuildConfig.API_BASE_URL) }
}
