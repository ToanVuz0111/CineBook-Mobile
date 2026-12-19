package com.cinebook.mobile

import android.Manifest
import android.os.Build
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.rules.ExternalResource

/** Gradle can reinstall the debug APK between suites, resetting its dev-server permission. */
class LocalServerPermissionRule : ExternalResource() {
    override fun before() {
        if (Build.VERSION.SDK_INT >= 37 && BuildConfig.API_BASE_URL == "http://10.0.2.2:8080/api/") {
            val device = InstrumentationRegistry.getInstrumentation()
            device.uiAutomation.grantRuntimePermission(device.targetContext.packageName, Manifest.permission.ACCESS_LOCAL_NETWORK)
        }
    }
}
