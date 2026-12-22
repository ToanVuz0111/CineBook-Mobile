package com.cinebook.mobile.navigation

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.cinebook.mobile.CineBookApplication
import com.cinebook.mobile.data.local.ThemeMode
import com.cinebook.mobile.data.remote.LoginRequest
import com.cinebook.mobile.di.AppContainer
import com.cinebook.mobile.ui.theme.CineBookTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class ShellIntegrationTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val server = ShellBackend()
    private lateinit var container: AppContainer

    @Before fun start() {
        val prefs = (rule.activity.application as CineBookApplication).container.preferences
        container = AppContainer(server.url, prefs)
        attachShell()
    }

    @After fun stop() = server.close()

    private fun attachShell() = rule.activityRule.scenario.onActivity { activity ->
        activity.setContent {
            val mode = container.preferences.theme.collectAsStateWithLifecycle(ThemeMode.Dark).value
            CineBookTheme(mode) { CineBookShell(container, mode) }
        }
    }

    private fun awaitText(label: String) {
        rule.waitUntil(10_000) { rule.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty() }
        rule.waitForIdle()
    }

    private fun click(label: String, scroll: Boolean = false) {
        awaitText(label)
        val node = rule.onNodeWithText(label)
        if (scroll) node.performScrollTo()
        node.performClick()
    }

    private fun systemBack() = rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }

    private fun ticketContentBack() = rule.onNode(hasText("Back") and hasAnyAncestor(hasScrollAction()))
        .performScrollTo().performClick()

    private fun ticketToolbarBack() = rule.onNode(hasText("Back") and !hasAnyAncestor(hasScrollAction()))
        .assertIsNotEnabled().performClick()

    private fun login() = runBlocking {
        container.auth.login(LoginRequest("fixture", java.util.UUID.randomUUID().toString()))
    }

    private fun selectShowtime() {
        awaitText("Search movies")
        click("Shell movie", scroll = true)
        click("Select Showtime", scroll = true)
        awaitText("Showtime Selection")
        rule.onNodeWithText("Tomorrow", substring = true).performClick()
        click("Select Showtime", scroll = true)
    }

    private fun checkout() {
        login()
        selectShowtime()
        click("A01")
        rule.onNodeWithText("Selected").assertIsSelected()
        click("Continue")
        awaitText("Simulated payment")
    }

    @Test fun guestCanBrowseButCannotLoadSeatsOrFollowAnInvalidId() {
        click("Invalid movie", scroll = true)
        rule.onNodeWithText("Search movies").assertIsDisplayed()
        selectShowtime()
        awaitText("Sign in")
        assertEquals(0, server.inventories.get())
        systemBack()
        awaitText("Search movies")
    }

    @Test fun checkoutDraftSurvivesBackAndRecreationAndConfirmationReplacesGraph() {
        checkout()
        click("Failure", scroll = true)
        click("Back")
        rule.onNodeWithText("A01").assertIsSelected()
        click("Continue")
        rule.activityRule.scenario.recreate()
        attachShell()
        awaitText("Failure")
        rule.onNodeWithText("Failure").assertIsSelected()
        rule.onNodeWithText("1 ticket(s)").assertExists()
        assertEquals(1, server.inventories.get())
        assertEquals(0, server.sales.get())
        click("Success", scroll = true)
        server.releaseSale.countDown()
        rule.onNodeWithText("Confirm booking").performScrollTo().performSemanticsAction(SemanticsActions.OnClick) {
            it()
            it()
        }
        awaitText("Booking #42")
        click("View tickets", scroll = true)
        awaitText("Tickets (1)")
        rule.onNodeWithText("Booking #42").assertExists()
        ticketContentBack()
        awaitText("Booking Success")
        systemBack()
        awaitText("Showtime Selection")
        rule.onNodeWithText("Confirm booking").assertDoesNotExist()
        assertEquals(1, server.sales.get())
    }

    @Test fun cancellationRefreshesHistoryAndReopenedInventory() {
        checkout()
        server.releaseSale.countDown()
        click("Confirm booking", scroll = true)
        click("Go to My Tickets", scroll = true)
        click("View tickets", scroll = true)
        click("Cancel this booking", scroll = true)
        click("Cancel booking")
        rule.waitUntil(5000) { server.cancellations.get() == 1 }
        ticketToolbarBack()
        ticketContentBack()
        systemBack()
        awaitText("Cancelling this booking…")
        server.releaseCancel.countDown()
        awaitText("Status · Cancelled (CANCELLED)")
        ticketContentBack()
        awaitText("Booking #42 · Cancelled (CANCELLED)")
        click("Home")
        val previousReads = server.inventories.get()
        selectShowtime()
        awaitText("Available")
        rule.onNodeWithText("A01").assertIsEnabled().assertIsNotSelected()
        assertEquals(previousReads + 1, server.inventories.get())
        assertEquals(1, server.cancellations.get())
        assertEquals(1, server.sales.get())
    }

    @Test fun screeningPricesAndPostingLabelsFollowTheSelectedTicket() {
        awaitText("Shell movie")
        click("My Tickets")
        awaitText("Sign in")
        click("Register", scroll = true)
        rule.onNodeWithText("Create account").performScrollTo()
        systemBack()
        systemBack()
        login()
        click("Profile")
        awaitText("Sign out")
        click("Home")
        awaitText("Search movies")
        click("Shell movie", scroll = true)
        awaitText("Select Showtime")
        click("Select Showtime", scroll = true)
        awaitText("Showtime Selection")
        rule.onNodeWithText("Tomorrow", substring = true).performClick()
        val day = server.tomorrow.format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy"))
        val screening = "$day 19:00"
        awaitText("Start $screening · End $day 20:30")
        rule.onNodeWithText("75.000 ₫").assertExists()
        click("Select Showtime", scroll = true)
        awaitText("Available")
        rule.onNodeWithText("A01").assertIsEnabled().assertIsNotSelected()
        rule.onNodeWithText("Unavailable").assertIsNotEnabled()
        rule.onNodeWithText("Continue").assertIsNotEnabled()
        click("A01")
        rule.onNodeWithText("Selected").assertIsSelected()
        click("Continue")
        awaitText("Estimated total · 75.000 ₫")
        rule.onNodeWithText("Success").assertIsSelected()
        server.releaseSale.countDown()
        click("Confirm booking", scroll = true)
        awaitText("Total (server) · 75.000 ₫")
        rule.onNodeWithText("Showtime · $screening").assertExists()
        click("Go to My Tickets", scroll = true)
        awaitText("75.000 ₫")
        rule.onNodeWithText("Showtime · $screening").assertExists()
        click("View tickets", scroll = true)
        awaitText("#43 · A01 · 75.000 ₫")
        rule.onNodeWithText("Showtime · $screening").assertExists()
        rule.onNodeWithText("Payment (PAYMENT) · Successful (SUCCESS) · 75.000 ₫", substring = true)
            .performScrollTo().assertIsDisplayed()
        click("Cancel this booking", scroll = true)
        rule.onNodeWithText("Cancel booking").assertIsDisplayed()
        server.releaseCancel.countDown()
        click("Cancel booking")
        awaitText("Status · Cancelled (CANCELLED)")
        rule.onNodeWithText("Refund (REFUND) · Successful (SUCCESS) · 75.000 ₫", substring = true)
            .performScrollTo().assertIsDisplayed()
        ticketContentBack()
        awaitText("Booking #42 · Cancelled (CANCELLED)")
    }

    @Test fun interruptedCancellationBlocksBackUntilReadOnlyCheck() {
        checkout()
        server.releaseSale.countDown()
        click("Confirm booking", scroll = true)
        click("View tickets", scroll = true)
        server.ambiguousCancel = true
        server.releaseCancel.countDown()
        click("Cancel this booking", scroll = true)
        click("Cancel booking")
        awaitText("Check cancellation status")
        rule.activityRule.scenario.recreate()
        attachShell()
        awaitText("Check cancellation status")
        ticketToolbarBack()
        systemBack()
        ticketContentBack()
        click("Check cancellation status", scroll = true)
        awaitText("Refund confirmed · 75.000 ₫ · CANCELLED")
        systemBack()
        awaitText("Booking Success")
        assertEquals(1, server.cancellations.get())
        assertEquals(1, server.sales.get())
    }

    @Test fun abandoningDraftThenSelectingAnotherScreeningStartsFresh() {
        checkout()
        systemBack()
        rule.onNodeWithText("A01").assertIsSelected()
        systemBack()
        awaitText("Showtime Selection")
        systemBack()
        server.listedShowtime = 15
        click("Select Showtime", scroll = true)
        awaitText("Showtime Selection")
        rule.onNodeWithText("Tomorrow", substring = true).performClick()
        click("Select Showtime", scroll = true)
        awaitText("Showtime #15")
        awaitText("Available")
        rule.onNodeWithText("A01").assertIsNotSelected()
        rule.onNodeWithText("Continue").assertIsNotEnabled()
        assertEquals(0, server.sales.get())
    }

    @Test fun unresolvedWriteBlocksBothBackActionsUntilExplicitReadReconcilesIt() {
        server.ambiguous = true
        checkout()
        click("Confirm booking", scroll = true)
        rule.waitUntil(5000) { server.sales.get() == 1 }
        click("Back")
        systemBack()
        rule.onNodeWithText("Back to seats").assertIsNotEnabled()
        server.releaseSale.countDown()
        awaitText("Check booking status")
        systemBack()
        click("Back")
        click("Check booking status", scroll = true)
        awaitText("Checking booking history and seat availability…")
        click("Back")
        systemBack()
        rule.onNodeWithText("Back to seats").assertIsNotEnabled()
        server.releaseHistory.countDown()
        awaitText("Booking #42")
        click("Go to My Tickets", scroll = true)
        click("Refresh")
        click("View tickets", scroll = true)
        awaitText("Booking #42")
        assertEquals(1, server.sales.get())
        systemBack()
        server.expired = true
        click("Refresh")
        awaitText("Search movies")
        click("My Tickets")
        awaitText("Sign in")
        systemBack()
        awaitText("Search movies")
        server.expired = false
        server.customer = 2
        login()
        click("My Tickets")
        awaitText("No bookings")
        rule.onNodeWithText("View tickets").assertDoesNotExist()
        click("Profile")
        click("Sign out", scroll = true)
        rule.onNode(hasText("Sign out") and hasAnyAncestor(isDialog())).performClick()
        awaitText("Search movies")
        click("My Tickets")
        awaitText("Sign in")
        systemBack()
        awaitText("Search movies")
        rule.onNodeWithText("View tickets").assertDoesNotExist()
    }

    @Test fun expiryDuringReconciliationDiscardsDraftAndRestoredPrivateTab() {
        login()
        click("My Tickets")
        awaitText("No bookings")
        rule.onNodeWithText("Search by movie title").performTextInput("Private search")
        click("Home")
        selectShowtime()
        click("A01")
        click("Continue")
        server.ambiguous = true
        server.releaseSale.countDown()
        click("Confirm booking", scroll = true)
        awaitText("Check booking status")
        server.expired = true
        click("Check booking status", scroll = true)
        awaitText("Search movies")
        server.customer = 2
        server.expired = false
        login()
        click("My Tickets")
        awaitText("No bookings")
        rule.onNodeWithText("Private search").assertDoesNotExist()
        click("Home")
        selectShowtime()
        awaitText("A01")
        rule.onNodeWithText("A01").assertIsNotSelected()
        rule.onNodeWithText("Continue").assertIsNotEnabled()
        assertEquals(1, server.sales.get())
    }
}
