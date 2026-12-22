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
import com.cinebook.mobile.data.model.PaymentPostingDto
import com.cinebook.mobile.data.model.RefundDto
import com.cinebook.mobile.data.model.SeatInventoryDto
import com.cinebook.mobile.data.model.TicketDto
import com.cinebook.mobile.data.remote.NetworkError
import com.cinebook.mobile.data.remote.NetworkFailure
import com.cinebook.mobile.data.repository.BookingDataSource
import com.cinebook.mobile.ui.tickets.CancelState
import com.cinebook.mobile.ui.tickets.TicketDetailLoadState
import com.cinebook.mobile.ui.tickets.TicketDetailViewModel
import java.time.Duration
import java.time.Instant
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TicketDetailViewModelTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val showStart: Instant = Instant.parse("2026-12-21T10:00:00Z")

    @Test
    fun detailShowsOwnedBookingTicketsAndPaymentPostingsOnce() {
        val repository = FakeTicketDataSource(confirmedDetail())
        val viewModel = createViewModel(SavedStateHandle(mapOf("bookingId" to 50)), repository)

        await { viewModel.state.value.detail is TicketDetailLoadState.Content }

        val detail = (viewModel.state.value.detail as TicketDetailLoadState.Content).detail
        assertEquals(50, viewModel.bookingId)
        assertEquals("Inception", detail.booking.movieTitle)
        assertEquals("CONFIRMED", detail.booking.status)
        assertEquals(185_000L, detail.booking.totalAmount)
        assertEquals(listOf("A01", "C01"), detail.tickets.map { it.seatCode })
        assertEquals(listOf(75_000L, 110_000L), detail.tickets.map { it.price })
        assertEquals(listOf(901, 902), detail.tickets.map { it.ticketId })
        assertEquals(listOf("PAYMENT"), detail.payments.map { it.paymentType })
        assertEquals(1, detail.payments.size)
    }

    @Test
    fun ownershipDenialsAreNeutralAndDetailReadsRemainRetryable() {
        val repository = FakeTicketDataSource(confirmedDetail())
        repository.detailAction = {
            throw NetworkFailure(NetworkError.Http(403, ApiErrorDto("ACCESS_DENIED", "ignored")))
        }
        val viewModel = createViewModel(SavedStateHandle(mapOf("bookingId" to 50)), repository)

        await { viewModel.state.value.detail is TicketDetailLoadState.Failed }
        assertTrue(
            (viewModel.state.value.detail as TicketDetailLoadState.Failed).message.contains("not available")
        )

        repository.detailAction = {
            throw NetworkFailure(NetworkError.Http(404, ApiErrorDto("BOOKING_NOT_FOUND", "ignored")))
        }
        onMain { viewModel.retryDetail() }
        await { repository.detailCalls.get() == 2 }
        assertTrue(
            (viewModel.state.value.detail as TicketDetailLoadState.Failed).message.contains("not available")
        )
    }

    @Test
    fun cancellationWindowOpensAtExactlyThirtyMinutesAndClosesUnderIt() {
        val repository = FakeTicketDataSource(confirmedDetail())

        val atCutoff = createViewModel(
            SavedStateHandle(mapOf("bookingId" to 50)),
            repository,
            clock = { showStart.minus(Duration.ofMinutes(30)) },
        )
        await { atCutoff.state.value.detail is TicketDetailLoadState.Content }
        assertTrue(atCutoff.state.value.cancelWindowOpen)
        assertTrue(atCutoff.state.value.canRequestCancel)

        val underCutoff = createViewModel(
            SavedStateHandle(mapOf("bookingId" to 50)),
            repository,
            clock = { showStart.minus(Duration.ofMinutes(30)).plusSeconds(1) },
        )
        await { underCutoff.state.value.detail is TicketDetailLoadState.Content }
        assertFalse(underCutoff.state.value.cancelWindowOpen)
        assertFalse(underCutoff.state.value.canRequestCancel)

        val cancelled = FakeTicketDataSource(cancelledDetail())
        val cancelledViewModel = createViewModel(
            SavedStateHandle(mapOf("bookingId" to 50)),
            cancelled,
            clock = { showStart.minus(Duration.ofHours(2)) },
        )
        await { cancelledViewModel.state.value.detail is TicketDetailLoadState.Content }
        assertFalse(cancelledViewModel.state.value.canRequestCancel)
    }

    @Test
    fun cancellationWindowIsRecheckedBeforeSendingAfterDialogWait() {
        var now = showStart.minus(Duration.ofMinutes(31))
        val repository = FakeTicketDataSource(confirmedDetail())
        val viewModel = createViewModel(
            SavedStateHandle(mapOf("bookingId" to 50)),
            repository,
            clock = { now },
        )
        await { viewModel.state.value.detail is TicketDetailLoadState.Content }

        onMain { viewModel.promptCancel() }
        assertEquals(CancelState.AwaitingConfirmation, viewModel.state.value.cancel)
        now = showStart.minus(Duration.ofMinutes(29))

        onMain { viewModel.confirmCancel() }
        await { viewModel.state.value.cancel is CancelState.Rejected }

        assertEquals(0, repository.cancelCalls.get())
        assertFalse(viewModel.state.value.cancelWindowOpen)
        assertFalse(viewModel.state.value.canRequestCancel)
    }

    @Test
    fun confirmedCancelSubmitsOnceShowsServerRefundAndRefreshesDetail() {
        val repository = FakeTicketDataSource(confirmedDetail())
        val handle = SavedStateHandle(mapOf("bookingId" to 50))
        val viewModel = createViewModel(handle, repository)
        await { viewModel.state.value.detail is TicketDetailLoadState.Content }

        onMain {
            viewModel.promptCancel()
            viewModel.confirmCancel()
            viewModel.confirmCancel()
        }
        await { viewModel.state.value.cancel is CancelState.Refunded }

        assertEquals(1, repository.cancelCalls.get())
        val refund = (viewModel.state.value.cancel as CancelState.Refunded).refund
        assertEquals(185_000L, refund.refundAmount)
        assertEquals("CANCELLED", refund.status)
        assertTrue(repository.detailCalls.get() >= 2)
        assertFalse(handle.get<Boolean>("cancelUnresolved") ?: true)
        assertEquals(185_000L, handle.get<Long>("cancelRefundAmount"))
        assertEquals("CANCELLED", handle.get<String>("cancelRefundStatus"))
    }

    @Test
    fun alreadyCancelledConflictRefreshesDetailAndStopsOfferingCancel() {
        val repository = FakeTicketDataSource(confirmedDetail())
        repository.cancelAction = {
            throw NetworkFailure(NetworkError.Http(409, ApiErrorDto("BOOKING_ALREADY_CANCELLED", "ignored")))
        }
        val handle = SavedStateHandle(mapOf("bookingId" to 50))
        val viewModel = createViewModel(handle, repository)
        await { viewModel.state.value.detail is TicketDetailLoadState.Content }
        repository.detailAction = { cancelledDetail() }

        onMain {
            viewModel.promptCancel()
            viewModel.confirmCancel()
        }
        await { viewModel.state.value.cancel is CancelState.Rejected && repository.detailCalls.get() >= 2 }

        assertTrue(
            (viewModel.state.value.cancel as CancelState.Rejected).message.contains("already cancelled")
        )
        val detail = viewModel.state.value.detail as TicketDetailLoadState.Content
        assertEquals("CANCELLED", detail.detail.booking.status)
        assertEquals(listOf("PAYMENT", "REFUND"), detail.detail.payments.map { it.paymentType })
        assertFalse(viewModel.state.value.canRequestCancel)
        assertFalse(handle.get<Boolean>("cancelUnresolved") ?: true)
    }

    @Test
    fun deadlinePassedConflictRefreshesDetailAndClosesTheWindow() {
        val repository = FakeTicketDataSource(confirmedDetail())
        repository.cancelAction = {
            throw NetworkFailure(NetworkError.Http(409, ApiErrorDto("CANCELLATION_DEADLINE_PASSED", "ignored")))
        }
        val handle = SavedStateHandle(mapOf("bookingId" to 50))
        val viewModel = createViewModel(handle, repository)
        await { viewModel.state.value.detail is TicketDetailLoadState.Content }
        repository.detailAction = { confirmedDetail(startTime = showStart.minus(Duration.ofMinutes(91)).toString()) }

        onMain {
            viewModel.promptCancel()
            viewModel.confirmCancel()
        }
        await { viewModel.state.value.cancel is CancelState.Rejected && repository.detailCalls.get() >= 2 }

        assertTrue(
            (viewModel.state.value.cancel as CancelState.Rejected).message.contains("deadline")
        )
        val refreshed = viewModel.state.value
        assertFalse(refreshed.cancelWindowOpen)
        assertFalse(refreshed.canRequestCancel)
        assertFalse(handle.get<Boolean>("cancelUnresolved") ?: true)
    }

    @Test
    fun connectionLossKeepsCancelUnknownWithoutReplayUntilDetailReconciles() {
        val repository = FakeTicketDataSource(confirmedDetail())
        repository.cancelAction = { throw NetworkFailure(NetworkError.Connection) }
        val handle = SavedStateHandle(mapOf("bookingId" to 50))
        val viewModel = createViewModel(handle, repository)
        await { viewModel.state.value.detail is TicketDetailLoadState.Content }

        onMain {
            viewModel.promptCancel()
            viewModel.confirmCancel()
            viewModel.confirmCancel()
        }
        await { viewModel.state.value.cancel is CancelState.OutcomeUnknown }

        assertEquals(1, repository.cancelCalls.get())
        assertTrue(handle.get<Boolean>("cancelUnresolved") == true)
        repository.detailAction = { cancelledDetail() }
        onMain {
            viewModel.promptCancel()
            viewModel.confirmCancel()
        }
        instrumentation.waitForIdleSync()
        assertEquals(1, repository.cancelCalls.get())

        onMain { viewModel.reconcileUnknownCancel() }
        await { viewModel.state.value.cancel is CancelState.Refunded }
        val refund = (viewModel.state.value.cancel as CancelState.Refunded).refund
        assertEquals(185_000L, refund.refundAmount)
        assertFalse(handle.get<Boolean>("cancelUnresolved") ?: true)
    }

    @Test
    fun restoredUnresolvedCancelStaysUnknownWithoutAnyWriteUntilReconciled() {
        val repository = FakeTicketDataSource(confirmedDetail())
        repository.detailAction = { cancelledDetail() }
        val handle = SavedStateHandle(
            mapOf(
                "bookingId" to 50,
                "cancelUnresolved" to true,
            )
        )
        val viewModel = createViewModel(handle, repository)
        await { viewModel.state.value.detail is TicketDetailLoadState.Content }

        assertTrue(viewModel.state.value.cancel is CancelState.OutcomeUnknown)
        assertFalse(viewModel.state.value.canRequestCancel)
        assertEquals(0, repository.cancelCalls.get())

        onMain {
            viewModel.promptCancel()
            viewModel.confirmCancel()
        }
        instrumentation.waitForIdleSync()
        assertEquals(0, repository.cancelCalls.get())

        onMain { viewModel.reconcileUnknownCancel() }
        await { viewModel.state.value.cancel is CancelState.Refunded }
        assertEquals(0, repository.cancelCalls.get())
    }

    @Test
    fun deniedCancelReconciliationHidesCachedDetailAndKeepsOutcomeUnknown() {
        val repository = FakeTicketDataSource(confirmedDetail()).apply {
            cancelAction = { throw NetworkFailure(NetworkError.Connection) }
        }
        val handle = SavedStateHandle(mapOf("bookingId" to 50))
        val viewModel = createViewModel(handle, repository)
        await { viewModel.state.value.detail is TicketDetailLoadState.Content }

        onMain {
            viewModel.promptCancel()
            viewModel.confirmCancel()
        }
        await { viewModel.state.value.cancel is CancelState.OutcomeUnknown }
        assertEquals(1, repository.cancelCalls.get())
        assertTrue(handle.get<Boolean>("cancelUnresolved") == true)

        repository.detailAction = {
            throw NetworkFailure(
                NetworkError.Http(403, ApiErrorDto("ACCESS_DENIED", "ignored"))
            )
        }
        onMain { viewModel.reconcileUnknownCancel() }
        await {
            viewModel.state.value.detail is TicketDetailLoadState.Failed &&
                viewModel.state.value.cancel is CancelState.OutcomeUnknown
        }

        assertFalse(viewModel.state.value.detail is TicketDetailLoadState.Content)
        assertTrue(handle.get<Boolean>("cancelUnresolved") == true)
        assertEquals(1, repository.cancelCalls.get())
    }

    @Test
    fun cancelledBookingWithoutRefundPostingDoesNotConfirmRefund() {
        assertCancelledWithoutConfirmedRefund(payments = emptyList())
    }

    @Test
    fun failedRefundPostingDoesNotConfirmRefund() {
        assertCancelledWithoutConfirmedRefund(
            payments = listOf(
                PaymentPostingDto("REFUND", "FAILED", 185_000, "2026-12-19T11:00:00Z")
            )
        )
    }

    @Test
    fun restoredCancellationUpdatesToRefundedWhenDetailLaterReportsSuccessfulRefund() {
        val repository = FakeTicketDataSource(confirmedDetail()).apply {
            detailAction = { cancelledDetail(payments = emptyList()) }
        }
        val handle = SavedStateHandle(
            mapOf(
                "bookingId" to 50,
                "cancelUnresolved" to true,
            )
        )
        val initial = createViewModel(handle, repository)
        await { initial.state.value.detail is TicketDetailLoadState.Content }

        onMain { initial.reconcileUnknownCancel() }
        await { initial.state.value.cancel == CancelState.Cancelled }
        assertTrue(handle.get<Boolean>("cancelConfirmed") == true)

        repository.detailAction = { cancelledDetail() }
        val restored = createViewModel(handle, repository)
        await {
            restored.state.value.detail is TicketDetailLoadState.Content &&
                restored.state.value.cancel is CancelState.Refunded
        }

        val refund = (restored.state.value.cancel as CancelState.Refunded).refund
        assertEquals(185_000L, refund.refundAmount)
        assertEquals("CANCELLED", refund.status)
        assertEquals(185_000L, handle.get<Long>("cancelRefundAmount"))
    }

    @Test
    fun foreignCancelDenialIsNeutralAndDefinitive() {
        val repository = FakeTicketDataSource(confirmedDetail())
        repository.cancelAction = {
            throw NetworkFailure(NetworkError.Http(403, ApiErrorDto("ACCESS_DENIED", "ignored")))
        }
        val handle = SavedStateHandle(mapOf("bookingId" to 50))
        val viewModel = createViewModel(handle, repository)
        await { viewModel.state.value.detail is TicketDetailLoadState.Content }

        onMain {
            viewModel.promptCancel()
            viewModel.confirmCancel()
        }
        await { viewModel.state.value.cancel is CancelState.Rejected }

        assertTrue(
            (viewModel.state.value.cancel as CancelState.Rejected).message.contains("not available")
        )
        assertEquals(1, repository.cancelCalls.get())
        assertFalse(handle.get<Boolean>("cancelUnresolved") ?: true)
        assertTrue(viewModel.state.value.detail is TicketDetailLoadState.Failed)
        assertFalse(viewModel.state.value.canRequestCancel)
        onMain {
            viewModel.promptCancel()
            viewModel.confirmCancel()
        }
        instrumentation.waitForIdleSync()
        assertEquals(1, repository.cancelCalls.get())
    }

    private fun assertCancelledWithoutConfirmedRefund(payments: List<PaymentPostingDto>) {
        val repository = FakeTicketDataSource(confirmedDetail()).apply {
            detailAction = { cancelledDetail(payments) }
        }
        val handle = SavedStateHandle(
            mapOf(
                "bookingId" to 50,
                "cancelUnresolved" to true,
                "cancelRefundAmount" to 185_000L,
                "cancelRefundStatus" to "CANCELLED",
            )
        )
        val viewModel = createViewModel(handle, repository)
        await { viewModel.state.value.detail is TicketDetailLoadState.Content }

        onMain { viewModel.reconcileUnknownCancel() }
        await { viewModel.state.value.cancel == CancelState.Cancelled }

        assertEquals("CANCELLED", viewModel.state.value.bookingStatus)
        assertFalse(viewModel.state.value.cancel is CancelState.Refunded)
        assertFalse(handle.get<Boolean>("cancelUnresolved") ?: true)
        assertTrue(handle.get<Boolean>("cancelConfirmed") == true)
        assertTrue(handle.get<Long>("cancelRefundAmount") == null)
        assertTrue(handle.get<String>("cancelRefundStatus") == null)

        val restored = createViewModel(handle, repository)
        await { restored.state.value.detail is TicketDetailLoadState.Content }
        assertEquals(CancelState.Cancelled, restored.state.value.cancel)
    }

    private fun confirmedDetail(startTime: String = showStart.toString()) = BookingDetailDto(
        booking = summary("CONFIRMED", startTime),
        tickets = listOf(
            TicketDto(901, "A01", 75_000),
            TicketDto(902, "C01", 110_000),
        ),
        payments = listOf(PaymentPostingDto("PAYMENT", "SUCCESS", 185_000, "2026-12-19T10:00:00Z")),
    )

    private fun cancelledDetail(
        payments: List<PaymentPostingDto> = listOf(
            PaymentPostingDto("PAYMENT", "SUCCESS", 185_000, "2026-12-19T10:00:00Z"),
            PaymentPostingDto("REFUND", "SUCCESS", 185_000, "2026-12-19T11:00:00Z"),
        ),
    ) = BookingDetailDto(
        booking = summary("CANCELLED", showStart.toString()),
        tickets = listOf(
            TicketDto(901, "A01", 75_000),
            TicketDto(902, "C01", 110_000),
        ),
        payments = payments,
    )

    private fun summary(status: String, startTime: String) = BookingSummaryDto(
        bookingId = 50,
        showtimeId = 12,
        movieTitle = "Inception",
        startTime = startTime,
        bookedUtc = "2026-12-19T09:30:00Z",
        status = status,
        totalAmount = 185_000,
    )

    private fun createViewModel(
        handle: SavedStateHandle,
        repository: FakeTicketDataSource,
        clock: () -> Instant = { showStart.minus(Duration.ofHours(2)) },
    ): TicketDetailViewModel {
        lateinit var viewModel: TicketDetailViewModel
        onMain { viewModel = TicketDetailViewModel(handle, repository, clock) }
        instrumentation.waitForIdleSync()
        return viewModel
    }

    private fun onMain(block: () -> Unit) = instrumentation.runOnMainSync(block)

    private fun await(condition: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8)
        while (!condition()) {
            instrumentation.waitForIdleSync()
            if (System.nanoTime() >= deadline) error("Timed out waiting for ViewModel state.")
            Thread.sleep(10)
        }
    }

    private class FakeTicketDataSource(private val detail: BookingDetailDto) : BookingDataSource {
        val detailCalls = AtomicInteger()
        val cancelCalls = AtomicInteger()
        var detailAction: suspend () -> BookingDetailDto = { detail }
        var cancelAction: suspend () -> RefundDto = { RefundDto(50, "CANCELLED", 185_000) }

        override suspend fun inventory(showtimeId: Int): SeatInventoryDto =
            throw NetworkFailure(NetworkError.InvalidResponse)

        override suspend fun create(request: BookingRequestDto): BookingConfirmationDto =
            throw NetworkFailure(NetworkError.InvalidResponse)

        override suspend fun history(page: Int, size: Int, search: String?): PageDto<BookingSummaryDto> =
            throw NetworkFailure(NetworkError.InvalidResponse)

        override suspend fun detail(bookingId: Int): BookingDetailDto {
            detailCalls.incrementAndGet()
            assertEquals(50, bookingId)
            return detailAction()
        }

        override suspend fun cancel(bookingId: Int): RefundDto {
            cancelCalls.incrementAndGet()
            assertEquals(50, bookingId)
            return cancelAction()
        }
    }
}
