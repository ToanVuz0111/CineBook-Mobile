package com.cinebook.mobile

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.espresso.Espresso
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import retrofit2.Call
import retrofit2.http.GET
import java.util.UUID

data class DatabaseProbe(val connected: Boolean, val database: String?, val status: String)
interface VerificationApi {
    @GET("health/database") fun database(): Call<DatabaseProbe>
}

class CustomerAuthenticationTest {
    @get:Rule(order = 0) val localServer = LocalServerPermissionRule()
    @get:Rule(order = 1) val rule = createAndroidComposeRule<MainActivity>()

    @Test fun loginValidatesBeforeSubmitting() {
        rule.onNodeWithText("My Tickets").performClick()
        rule.onNodeWithText("Sign in").performClick()
        rule.onNodeWithText("Enter your username.").assertIsDisplayed()
        rule.onNodeWithText("Enter your password.").assertIsDisplayed()
        rule.onNodeWithText("Show").performClick()
        rule.onNodeWithText("Hide").assertIsDisplayed()
    }

    @Test fun isolatedCustomerJourney() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("verifyIsolatedAuth") == "true")
        val container = (rule.activity.application as CineBookApplication).container
        check(container.apiBaseUrl == "http://10.0.2.2:8080/api/") { "Expected local emulator API" }
        if (Build.VERSION.SDK_INT >= 37) {
            assertEquals(PackageManager.PERMISSION_GRANTED,
                rule.activity.checkSelfPermission(Manifest.permission.ACCESS_LOCAL_NETWORK))
        }
        runBlocking {
            val health = container.session.health()
            assertEquals("CineBook", health.application)
            assertEquals("UP", health.status)
            val db = container.session.read { service(VerificationApi::class.java).database() }
            assertTrue(db.connected)
            assertEquals("UP", db.status)
            assertEquals("CineBook_Mobile_Test", db.database)
        }
        val username = "f05_" + UUID.randomUUID().toString().replace("-", "")
        val password = UUID.randomUUID().toString()
        rule.onNodeWithText("Profile").performClick()
        rule.onNodeWithText("Register").performClick()
        fill("Full name", "Mobile Test Customer")
        fill("Username", username)
        fill("Password", password)
        fill("Confirm password", password)
        Espresso.closeSoftKeyboard()
        rule.onNodeWithText("Create account").performScrollTo().performClick()
        awaitText("Account created. Sign in to continue.")
        assertNull(container.auth.identity.value)
        fill("Username", username)
        fill("Password", password)
        Espresso.closeSoftKeyboard()
        rule.onNodeWithText("Sign in").performScrollTo().performClick()
        awaitText("My Tickets")
        rule.onNodeWithText("Profile").performClick()
        awaitText(username)
        val actor = requireNotNull(container.auth.identity.value)
        rule.onNodeWithText("User ID · ${actor.userId}").assertIsDisplayed()
        rule.onNodeWithText("Role · CUSTOMER").assertIsDisplayed()
        rule.onNodeWithText("Sign out").performScrollTo().performClick()
        rule.onNode(hasText("Sign out") and hasAnyAncestor(isDialog())).performClick()
        rule.waitUntil(10_000) { container.auth.identity.value == null }
        awaitText("Development placeholder")
        rule.onNodeWithText("Profile").performClick()
        awaitText("Sign in")
        rule.onNodeWithText("Back").performClick()
        awaitText("My Tickets")
        rule.onNodeWithText(username).assertDoesNotExist()
    }

    private fun fill(label: String, value: String) {
        rule.onNode(hasSetTextAction() and hasText(label)).performScrollTo().performTextReplacement(value)
    }

    private fun awaitText(value: String) {
        rule.waitUntil(15_000) { rule.onAllNodesWithText(value).fetchSemanticsNodes().isNotEmpty() }
    }
}
