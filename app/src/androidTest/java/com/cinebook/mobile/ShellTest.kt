package com.cinebook.mobile

import android.os.Build

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import com.cinebook.mobile.data.local.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

class ShellTest {
    @get:Rule(order = 0) val localServer = LocalServerPermissionRule()
    @get:Rule(order = 1) val rule = createAndroidComposeRule<MainActivity>()

    @Test fun guestTicketsOpenLoginAndBackReturnsHome() {
        rule.onNodeWithText("My Tickets").performClick()
        rule.onNodeWithText("Register").performClick()
        rule.onNodeWithText("Back").performClick()
        rule.onNodeWithText("Back").performClick()
        rule.onNodeWithText("My Tickets").assertIsDisplayed()
    }

    @Test fun readOnlyBackendHealth() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("checkHealth") == "true")
        if (Build.VERSION.SDK_INT >= 37) {
            if (java.net.URI(BuildConfig.API_BASE_URL).host == "10.0.2.2") {
                assertEquals(android.content.pm.PackageManager.PERMISSION_GRANTED,
                    rule.activity.checkSelfPermission(android.Manifest.permission.ACCESS_LOCAL_NETWORK))
            }
        }
        val container = (rule.activity.application as CineBookApplication).container
        assertEquals("UP", runBlocking { container.session.health() }.status)
    }

    @Test fun appearanceSupportsConsecutiveChangesAndRecreation() {
        val preferences = (rule.activity.application as CineBookApplication).container.preferences
        val original = runBlocking { preferences.theme.first() }
        try {
            for (mode in listOf(ThemeMode.Light, ThemeMode.System, ThemeMode.Dark)) {
                rule.onNodeWithText("Appearance").performClick()
                rule.onNodeWithText(mode.name).performClick()
                rule.waitUntil { runBlocking { preferences.theme.first() } == mode }
            }
            rule.activityRule.scenario.recreate()
            rule.onNodeWithText("Appearance").assertIsDisplayed()
            assertEquals(ThemeMode.Dark, runBlocking { preferences.theme.first() })
        } finally { runBlocking { preferences.setTheme(original) } }
    }
}
