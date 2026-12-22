package com.cinebook.mobile

import androidx.lifecycle.SavedStateHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.cinebook.mobile.data.model.ApiErrorDto
import com.cinebook.mobile.data.model.BookingConfirmationDto
import com.cinebook.mobile.data.model.BookingDetailDto
import com.cinebook.mobile.data.model.BookingRequestDto
import com.cinebook.mobile.data.model.BookingSummaryDto
import com.cinebook.mobile.data.model.PageDto
import com.cinebook.mobile.data.model.PaymentOutcome
import com.cinebook.mobile.data.model.RefundDto
import com.cinebook.mobile.data.model.SeatDto
import com.cinebook.mobile.data.model.SeatInventoryDto
import com.cinebook.mobile.data.remote.NetworkError
import com.cinebook.mobile.data.remote.NetworkFailure
import com.cinebook.mobile.data.repository.BookingDataSource
import com.cinebook.mobile.navigation.BookingFlow
import com.cinebook.mobile.ui.booking.BookingSubmissionState
import com.cinebook.mobile.ui.booking.BookingViewModel
import com.cinebook.mobile.ui.booking.InventoryState
import java.time.Instant
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BookingViewModelTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test
    fun restoredSelectionDropsUnavailableSeatsAndRecalculatesEstimate() {
        val repository = FakeBookingDataSource(
            SeatInventoryDto(
                12,
                listOf(
                    SeatDto(7, "A01", "STANDARD", 75_000, true),
                    SeatDto(8, "A02", "STANDARD", 75_000, false),
                    SeatDto(21, "C01", "VIP", 110_000, true),
                ),
            )
        )
        val handle = SavedStateHandle(
            mapOf(
                "showtimeId" to 12,
                BookingFlow.selectedSeatIds to intArrayOf(7, 8, 21),
                "bookingPaymentOutcome" to "FAILURE",
            )
        )
        val viewModel = createViewModel(handle, repository)
        await { viewModel.state.value.inventory is InventoryState.Content }

        assertEquals(setOf(7, 21), viewModel.state.value.selectedSeatIds)
        assertEquals(185_000L, viewModel.state.value.estimatedTotal)
        assertEquals(PaymentOutcome.FAILURE, viewModel.state.value.paymentOutcome)
        assertEquals(intArrayOf(7, 21).toList(), handle.get<IntArray>(BookingFlow.selectedSeatIds)?.toList())

        onMain { viewModel.toggleSeat(7) }
        assertEquals(setOf(21), viewModel.state.value.selectedSeatIds)
        assertEquals(110_000L, viewModel.state.value.estimatedTotal)
        onMain { viewModel.toggleSeat(8) }
        assertEquals(setOf(21), viewModel.state.value.selectedSeatIds)
        onMain { viewModel.setPaymentOutcome(PaymentOutcome.SUCCESS) }
        assertEquals("SUCCESS", handle.get<String>("bookingPaymentOutcome"))
    }

    @Test
    fun rapidConfirmSubmitsOnceAndUsesServerConfirmation() {
        val repository = FakeBookingDataSource(availableSeatInventory())
        val response = confirmationResponse()
        val gate = CompletableDeferred<BookingConfirmationDto>()
        repository.createAction = { gate.await() }
        val handle = savedState()
        val viewModel = createViewModel(handle, repository)
        await { viewModel.state.value.inventory is InventoryState.Content }
        onMain {
            viewModel.toggleSeat(7)
            viewModel.submitBooking()
            viewModel.submitBooking()
        }
        await {
            repository.createCalls.get() == 1 &&
                repository.requests.size == 1 &&
                viewModel.state.value.submission is BookingSubmissionState.Submitting
        }
        assertEquals(1, repository.requests.size)
        assertEquals(listOf(7), repository.requests.single().seatIds)
        assertEquals(PaymentOutcome.SUCCESS, repository.requests.single().paymentOutcome)

        gate.complete(response)
        await { viewModel.state.value.submission is BookingSubmissionState.Confirmed }
        val confirmed = viewModel.state.value.submission as BookingSubmissionState.Confirmed
        assertEquals(700, confirmed.booking.bookingId)
        assertEquals(75_000L, confirmed.booking.totalAmount)
        assertFalse(handle.get<Boolean>("bookingSubmissionUnresolved") ?: true)

        onMain { viewModel.submitBooking() }
        instrumentation.waitForIdleSync()
        assertEquals(1, repository.createCalls.get())
    }

    @Test
    fun restoredUnknownOutcomeWithoutBaselineEvidenceStaysUnknown() {
        val repository = FakeBookingDataSource(availableSeatInventory())
        val handle = SavedStateHandle(
            mapOf(
                "showtimeId" to 12,
                BookingFlow.selectedSeatIds to intArrayOf(7),
                "bookingSubmissionUnresolved" to true,
                "pendingBookingSeatCodes" to arrayOf("A01"),
                "pendingBookingAttemptStartedAt" to System.currentTimeMillis(),
            )
        )
        val viewModel = createViewModel(handle, repository)
        await { viewModel.state.value.inventory is InventoryState.Content }

        assertTrue(viewModel.state.value.submission is BookingSubmissionState.OutcomeUnknown)
        onMain { viewModel.reconcileUnknownOutcome() }
        instrumentation.waitForIdleSync()
        assertTrue(viewModel.state.value.submission is BookingSubmissionState.OutcomeUnknown)
        assertEquals(0, repository.historyCalls.get())
        assertEquals(0, repository.createCalls.get())
        assertTrue(handle.get<Boolean>("bookingSubmissionUnresolved") == true)
    }

    @Test
    fun emptyHistoryAndAvailableSeatsDoNotClearUnknownOutcome() {
        val repository = FakeBookingDataSource(availableSeatInventory())
        val handle = unresolvedState(preSubmissionBookingIds = intArrayOf())
        val viewModel = createViewModel(handle, repository)
        await { viewModel.state.value.inventory is InventoryState.Content }

        onMain { viewModel.reconcileUnknownOutcome() }
        await {
            val submission = viewModel.state.value.submission
            submission is BookingSubmissionState.OutcomeUnknown &&
                submission.message.contains("does not prove")
        }
        assertTrue(handle.get<Boolean>("bookingSubmissionUnresolved") == true)
        assertEquals(1, repository.historyCalls.get())
        onMain { viewModel.submitBooking() }
        instrumentation.waitForIdleSync()
        assertEquals(0, repository.createCalls.get())
    }

    @Test
    fun ambiguousWriteStaysUnknownWhenHistoryAndInventoryCannotReconcile() {
        val unavailable = SeatInventoryDto(
            12,
            listOf(SeatDto(7, "A01", "STANDARD", 75_000, false)),
        )
        val repository = FakeBookingDataSource(availableSeatInventory()).apply {
            historyItems = listOf(
                BookingSummaryDto(
                    bookingId = 699,
                    showtimeId = 12,
                    movieTitle = "Earlier booking",
                    startTime = "2026-12-20T10:00:00Z",
                    bookedUtc = "2026-12-19T10:00:00Z",
                    status = "CANCELLED",
                    totalAmount = 75_000,
                )
            )
            detailResult = BookingDetailDto(historyItems.single(), emptyList(), emptyList())
            inventoryAction = { unavailable }
        }
        val handle = SavedStateHandle(
            mapOf(
                "showtimeId" to 12,
                BookingFlow.selectedSeatIds to intArrayOf(7),
                "bookingSubmissionUnresolved" to true,
                "pendingBookingSeatCodes" to arrayOf("A01"),
                "pendingBookingAttemptStartedAt" to System.currentTimeMillis(),
                "preSubmissionBookingIds" to intArrayOf(),
                "preSubmissionSnapshotCaptured" to true,
            )
        )
        val viewModel = createViewModel(handle, repository)
        await { viewModel.state.value.inventory is InventoryState.Content }
        onMain { viewModel.reconcileUnknownOutcome() }
        await {
            val submission = viewModel.state.value.submission
            submission is BookingSubmissionState.OutcomeUnknown &&
                submission.message.contains("seats are unavailable")
        }
        assertTrue(handle.get<Boolean>("bookingSubmissionUnresolved") == true)
        onMain { viewModel.submitBooking() }
        instrumentation.waitForIdleSync()
        assertEquals(0, repository.createCalls.get())
    }

    @Test
    fun ambiguousWriteIsNotReplayedAndMatchingHistoryConfirmsIt() {
        val summary = bookingSummary(701, "CONFIRMED")
        val repository = FakeBookingDataSource(availableSeatInventory()).apply {
            createAction = { throw NetworkFailure(NetworkError.Connection) }
            historyAction = { _, _, call ->
                if (call == 1) emptyList() else listOf(summary)
            }
            detailResults[summary.bookingId] = bookingDetail(summary)
        }
        val handle = savedState()
        val viewModel = createViewModel(handle, repository)
        await { viewModel.state.value.inventory is InventoryState.Content }
        onMain {
            viewModel.toggleSeat(7)
            viewModel.submitBooking()
        }
        await { viewModel.state.value.submission is BookingSubmissionState.OutcomeUnknown }
        assertTrue(handle.get<Boolean>("bookingSubmissionUnresolved") == true)

        onMain {
            viewModel.submitBooking()
            viewModel.reconcileUnknownOutcome()
        }
        await { viewModel.state.value.submission is BookingSubmissionState.Confirmed }
        val confirmation = (viewModel.state.value.submission as BookingSubmissionState.Confirmed).booking
        assertEquals(701, confirmation.bookingId)
        assertEquals(1, repository.createCalls.get())
        assertFalse(handle.get<Boolean>("bookingSubmissionUnresolved") ?: true)
    }

    @Test
    fun cancelledBookingWithMatchingSeatsDoesNotResolveCurrentAttempt() {
        val cancelled = bookingSummary(702, "CANCELLED")
        val repository = FakeBookingDataSource(availableSeatInventory()).apply {
            createAction = { throw NetworkFailure(NetworkError.Connection) }
            historyAction = { _, _, call ->
                if (call == 1) emptyList() else listOf(cancelled)
            }
            detailResults[cancelled.bookingId] = bookingDetail(cancelled)
        }
        val handle = savedState()
        val viewModel = createViewModel(handle, repository)
        await { viewModel.state.value.inventory is InventoryState.Content }
        onMain {
            viewModel.toggleSeat(7)
            viewModel.submitBooking()
        }
        await { viewModel.state.value.submission is BookingSubmissionState.OutcomeUnknown }

        onMain { viewModel.reconcileUnknownOutcome() }
        await {
            val submission = viewModel.state.value.submission
            submission is BookingSubmissionState.OutcomeUnknown &&
                submission.message.contains("does not prove")
        }
        assertTrue(handle.get<Boolean>("bookingSubmissionUnresolved") == true)
        assertEquals(0, repository.detailCalls.get())
        assertEquals(1, repository.createCalls.get())
    }

    @Test
    fun preexistingBookingWithinClockSkewWindowIsNotMatchedToCurrentAttempt() {
        val previous = bookingSummary(
            bookingId = 703,
            status = "CONFIRMED",
            bookedUtc = Instant.now().minusSeconds(120).toString(),
        )
        val repository = FakeBookingDataSource(availableSeatInventory()).apply {
            createAction = { throw NetworkFailure(NetworkError.Connection) }
            historyItems = listOf(previous)
            detailResults[previous.bookingId] = bookingDetail(previous)
        }
        val handle = savedState()
        val viewModel = createViewModel(handle, repository)
        await { viewModel.state.value.inventory is InventoryState.Content }
        onMain {
            viewModel.toggleSeat(7)
            viewModel.submitBooking()
        }
        await { viewModel.state.value.submission is BookingSubmissionState.OutcomeUnknown }

        onMain { viewModel.reconcileUnknownOutcome() }
        await {
            val submission = viewModel.state.value.submission
            submission is BookingSubmissionState.OutcomeUnknown &&
                submission.message.contains("does not prove")
        }
        assertTrue(703 in handle.get<IntArray>("preSubmissionBookingIds")!!.toSet())
        assertEquals(0, repository.detailCalls.get())
        assertTrue(handle.get<Boolean>("bookingSubmissionUnresolved") == true)
    }

    @Test
    fun multipleNewMatchingBookingsKeepOutcomeUnknown() {
        val first = bookingSummary(704, "CONFIRMED")
        val second = bookingSummary(705, "CONFIRMED")
        val repository = FakeBookingDataSource(availableSeatInventory()).apply {
            createAction = { throw NetworkFailure(NetworkError.Connection) }
            historyAction = { _, _, call ->
                if (call == 1) emptyList() else listOf(first, second)
            }
            detailResults[first.bookingId] = bookingDetail(first)
            detailResults[second.bookingId] = bookingDetail(second)
        }
        val handle = savedState()
        val viewModel = createViewModel(handle, repository)
        await { viewModel.state.value.inventory is InventoryState.Content }
        onMain {
            viewModel.toggleSeat(7)
            viewModel.submitBooking()
        }
        await { viewModel.state.value.submission is BookingSubmissionState.OutcomeUnknown }

        onMain { viewModel.reconcileUnknownOutcome() }
        await {
            val submission = viewModel.state.value.submission
            submission is BookingSubmissionState.OutcomeUnknown &&
                submission.message.contains("More than one")
        }
        assertTrue(handle.get<Boolean>("bookingSubmissionUnresolved") == true)
        assertEquals(1, repository.createCalls.get())
    }

    @Test
    fun delayedServerCompletionStaysUnknownUntilMatchingBookingAppears() {
        val lateBooking = bookingSummary(706, "CONFIRMED")
        val serverCompleted = AtomicBoolean(false)
        val repository = FakeBookingDataSource(availableSeatInventory()).apply {
            createAction = { throw NetworkFailure(NetworkError.Connection) }
            historyAction = { _, _, call ->
                if (call == 1 || !serverCompleted.get()) emptyList() else listOf(lateBooking)
            }
            detailResults[lateBooking.bookingId] = bookingDetail(lateBooking)
        }
        val handle = savedState()
        val viewModel = createViewModel(handle, repository)
        await { viewModel.state.value.inventory is InventoryState.Content }
        onMain {
            viewModel.toggleSeat(7)
            viewModel.submitBooking()
        }
        await { viewModel.state.value.submission is BookingSubmissionState.OutcomeUnknown }

        onMain { viewModel.reconcileUnknownOutcome() }
        await {
            val submission = viewModel.state.value.submission
            submission is BookingSubmissionState.OutcomeUnknown &&
                submission.message.contains("does not prove")
        }
        assertTrue(handle.get<Boolean>("bookingSubmissionUnresolved") == true)
        assertEquals(1, repository.createCalls.get())

        serverCompleted.set(true)
        onMain { viewModel.reconcileUnknownOutcome() }
        await { viewModel.state.value.submission is BookingSubmissionState.Confirmed }
        assertEquals(706, (viewModel.state.value.submission as BookingSubmissionState.Confirmed).booking.bookingId)
        assertEquals(1, repository.createCalls.get())
    }

    @Test
    fun failedHistoryReadKeepsOutcomeUnknown() {
        val repository = FakeBookingDataSource(availableSeatInventory()).apply {
            createAction = { throw NetworkFailure(NetworkError.Connection) }
            historyAction = { _, _, call ->
                if (call == 1) emptyList() else throw NetworkFailure(NetworkError.Connection)
            }
        }
        val handle = savedState()
        val viewModel = createViewModel(handle, repository)
        await { viewModel.state.value.inventory is InventoryState.Content }
        onMain {
            viewModel.toggleSeat(7)
            viewModel.submitBooking()
        }
        await { viewModel.state.value.submission is BookingSubmissionState.OutcomeUnknown }

        onMain { viewModel.reconcileUnknownOutcome() }
        await {
            val submission = viewModel.state.value.submission
            submission is BookingSubmissionState.OutcomeUnknown &&
                submission.message.contains("outcome is still unknown")
        }
        assertTrue(handle.get<Boolean>("bookingSubmissionUnresolved") == true)
        assertEquals(1, repository.createCalls.get())
    }

    @Test
    fun paymentFailureIsDefinitiveAndRefreshesInventory() {
        assertDefinitiveWriteFailure(
            status = 400,
            code = "PAYMENT_FAILED",
            expectedMessage = "simulated payment was declined",
            expectedInventoryCalls = 2,
        )
    }

    @Test
    fun paymentChoiceAndSelectionSurviveDefinitiveFailureRecreation() {
        val repository = FakeBookingDataSource(availableSeatInventory()).apply {
            createAction = {
                throw NetworkFailure(
                    NetworkError.Http(400, ApiErrorDto("PAYMENT_FAILED", "safe fixture error"))
                )
            }
        }
        val handle = savedState()
        val viewModel = createViewModel(handle, repository)
        await { viewModel.state.value.inventory is InventoryState.Content }
        onMain {
            viewModel.setPaymentOutcome(PaymentOutcome.FAILURE)
            viewModel.toggleSeat(7)
            viewModel.submitBooking()
        }
        await {
            viewModel.state.value.submission is BookingSubmissionState.Rejected &&
                repository.inventoryCalls.get() == 2 &&
                viewModel.state.value.inventory is InventoryState.Content
        }
        assertEquals("FAILURE", handle.get<String>("bookingPaymentOutcome"))
        assertEquals(listOf(7), handle.get<IntArray>(BookingFlow.selectedSeatIds)?.toList())
        assertFalse(handle.get<Boolean>("bookingSubmissionUnresolved") ?: true)

        val restored = createViewModel(handle, repository)
        await { restored.state.value.inventory is InventoryState.Content }
        assertEquals(PaymentOutcome.FAILURE, restored.state.value.paymentOutcome)
        assertEquals(setOf(7), restored.state.value.selectedSeatIds)
    }

    @Test
    fun failedPreflightHistoryDoesNotSendBooking() {
        val repository = FakeBookingDataSource(availableSeatInventory()).apply {
            historyAction = { _, _, _ -> throw NetworkFailure(NetworkError.Connection) }
        }
        val handle = savedState()
        val viewModel = createViewModel(handle, repository)
        await { viewModel.state.value.inventory is InventoryState.Content }
        onMain {
            viewModel.toggleSeat(7)
            viewModel.submitBooking()
        }
        await { viewModel.state.value.submission is BookingSubmissionState.Rejected }

        val rejected = viewModel.state.value.submission as BookingSubmissionState.Rejected
        assertTrue(rejected.message.contains("No booking was sent"))
        assertEquals(0, repository.createCalls.get())
        assertFalse(handle.get<Boolean>("bookingSubmissionUnresolved") == true)
    }

    @Test
    fun staleSeatConflictIsDefinitiveAndRefreshesInventory() {
        assertDefinitiveWriteFailure(
            status = 409,
            code = "SEAT_UNAVAILABLE",
            expectedMessage = "no longer available",
            expectedInventoryCalls = 2,
        )
    }

    @Test
    fun sessionExpiryIsDefinitiveAndAsksCustomerToSignInAgain() {
        assertDefinitiveWriteFailure(
            status = 401,
            code = "AUTHENTICATION_REQUIRED",
            expectedMessage = "Sign in again",
            expectedInventoryCalls = 1,
        )
    }

    private fun assertDefinitiveWriteFailure(
        status: Int,
        code: String,
        expectedMessage: String,
        expectedInventoryCalls: Int,
    ) {
        val repository = FakeBookingDataSource(availableSeatInventory()).apply {
            createAction = {
                throw NetworkFailure(NetworkError.Http(status, ApiErrorDto(code, "safe fixture error")))
            }
        }
        val handle = savedState()
        val viewModel = createViewModel(handle, repository)
        await { viewModel.state.value.inventory is InventoryState.Content }
        onMain {
            viewModel.toggleSeat(7)
            viewModel.submitBooking()
        }
        await {
            viewModel.state.value.submission is BookingSubmissionState.Rejected &&
                repository.inventoryCalls.get() == expectedInventoryCalls &&
                (viewModel.state.value.inventory is InventoryState.Content)
        }

        val rejected = viewModel.state.value.submission as BookingSubmissionState.Rejected
        assertTrue(rejected.message.contains(expectedMessage, ignoreCase = true))
        assertFalse(handle.get<Boolean>("bookingSubmissionUnresolved") ?: true)
        assertEquals(1, repository.createCalls.get())
    }

    private fun createViewModel(
        handle: SavedStateHandle,
        repository: FakeBookingDataSource,
    ): BookingViewModel {
        lateinit var viewModel: BookingViewModel
        onMain { viewModel = BookingViewModel(handle, repository) }
        instrumentation.waitForIdleSync()
        return viewModel
    }

    private fun savedState() = SavedStateHandle(mapOf("showtimeId" to 12))

    private fun unresolvedState(preSubmissionBookingIds: IntArray) = SavedStateHandle(
        mapOf(
            "showtimeId" to 12,
            BookingFlow.selectedSeatIds to intArrayOf(7),
            "bookingSubmissionUnresolved" to true,
            "pendingBookingSeatCodes" to arrayOf("A01"),
            "pendingBookingAttemptStartedAt" to System.currentTimeMillis(),
            "preSubmissionBookingIds" to preSubmissionBookingIds,
            "preSubmissionSnapshotCaptured" to true,
        )
    )

    private fun availableSeatInventory() = SeatInventoryDto(
        12,
        listOf(SeatDto(7, "A01", "STANDARD", 75_000, true)),
    )

    private fun bookingSummary(
        bookingId: Int,
        status: String,
        bookedUtc: String = Instant.now().toString(),
    ) = BookingSummaryDto(
        bookingId = bookingId,
        showtimeId = 12,
        movieTitle = "Inception",
        startTime = "2026-12-20T10:00:00Z",
        bookedUtc = bookedUtc,
        status = status,
        totalAmount = 75_000,
    )

    private fun bookingDetail(summary: BookingSummaryDto) = BookingDetailDto(
        booking = summary,
        tickets = listOf(com.cinebook.mobile.data.model.TicketDto(900 + summary.bookingId, "A01", 75_000)),
        payments = emptyList(),
    )

    private fun onMain(block: () -> Unit) = instrumentation.runOnMainSync(block)

    private fun await(condition: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8)
        while (!condition()) {
            instrumentation.waitForIdleSync()
            if (System.nanoTime() >= deadline) error("Timed out waiting for ViewModel state.")
            Thread.sleep(10)
        }
    }

    private class FakeBookingDataSource(
        initialInventory: SeatInventoryDto,
    ) : BookingDataSource {
        val createCalls = AtomicInteger()
        val inventoryCalls = AtomicInteger()
        val historyCalls = AtomicInteger()
        val detailCalls = AtomicInteger()
        private val submittedRequests = mutableListOf<BookingRequestDto>()
        val requests: List<BookingRequestDto>
            get() = synchronized(submittedRequests) { submittedRequests.toList() }
        var createAction: suspend (BookingRequestDto) -> BookingConfirmationDto = { confirmationResponse() }
        var inventoryAction: suspend () -> SeatInventoryDto = { initialInventory }
        var historyItems: List<BookingSummaryDto> = emptyList()
        var historyAction: suspend (Int, Int, Int) -> List<BookingSummaryDto> =
            { _, _, _ -> historyItems }
        var detailResult: BookingDetailDto? = null
        val detailResults = mutableMapOf<Int, BookingDetailDto>()

        override suspend fun inventory(showtimeId: Int): SeatInventoryDto {
            inventoryCalls.incrementAndGet()
            return inventoryAction()
        }

        override suspend fun create(request: BookingRequestDto): BookingConfirmationDto {
            createCalls.incrementAndGet()
            synchronized(submittedRequests) { submittedRequests += request }
            return createAction(request)
        }

        override suspend fun history(
            page: Int,
            size: Int,
            search: String?,
        ): PageDto<BookingSummaryDto> {
            val items = historyAction(page, size, historyCalls.incrementAndGet())
            return PageDto(
                items,
                page,
                size,
                items.size.toLong(),
                if (items.isEmpty()) 0 else 1,
            )
        }

        override suspend fun detail(bookingId: Int): BookingDetailDto {
            detailCalls.incrementAndGet()
            return detailResults[bookingId] ?: detailResult?.takeIf {
                it.booking.bookingId == bookingId
            } ?: throw NetworkFailure(NetworkError.InvalidResponse)
        }

        override suspend fun cancel(bookingId: Int): RefundDto =
            throw NetworkFailure(NetworkError.InvalidResponse)
    }
}

private fun confirmationResponse() = BookingConfirmationDto(
    bookingId = 700,
    showtimeId = 12,
    status = "CONFIRMED",
    totalAmount = 75_000,
    tickets = emptyList(),
)
