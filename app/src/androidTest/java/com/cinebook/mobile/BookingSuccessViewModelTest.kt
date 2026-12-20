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
import com.cinebook.mobile.data.model.RefundDto
import com.cinebook.mobile.data.model.SeatInventoryDto
import com.cinebook.mobile.data.model.TicketDto
import com.cinebook.mobile.data.remote.NetworkError
import com.cinebook.mobile.data.remote.NetworkFailure
import com.cinebook.mobile.data.repository.BookingDataSource
import com.cinebook.mobile.ui.booking.BookingSuccessViewModel
import com.cinebook.mobile.ui.booking.SuccessDetailState
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BookingSuccessViewModelTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test
    fun showsServerTicketPricesTotalStatusAndBookingId() {
        val repository = FakeSuccessDataSource(detail = confirmedDetail())
        val viewModel = createViewModel(SavedStateHandle(mapOf("bookingId" to 50)), repository)

        await { viewModel.state.value.detail is SuccessDetailState.Content }

        val state = viewModel.state.value
        assertEquals(50, viewModel.bookingId)
        assertEquals(50, state.bookingId)
        val detail = (state.detail as SuccessDetailState.Content).detail
        assertEquals("CONFIRMED", detail.booking.status)
        assertEquals(185_000L, detail.booking.totalAmount)
        assertEquals(listOf("A01", "C01"), detail.tickets.map { it.seatCode })
        assertEquals(listOf(75_000L, 110_000L), detail.tickets.map { it.price })
    }

    @Test
    fun connectionFailureOffersSafeReadRetry() {
        val gate = CompletableDeferred<Unit>()
        val repository = FakeSuccessDataSource(detail = confirmedDetail()).apply {
            detailAction = {
                gate.await()
                throw NetworkFailure(NetworkError.Connection)
            }
        }
        val viewModel = createViewModel(SavedStateHandle(mapOf("bookingId" to 50)), repository)
        await { repository.detailCalls.get() == 1 }

        repository.detailAction = { confirmedDetail() }
        gate.complete(Unit)
        await { viewModel.state.value.detail is SuccessDetailState.Failed }

        val failed = viewModel.state.value.detail as SuccessDetailState.Failed
        assertTrue(failed.message.contains("Could not reach CineBook"))
        assertEquals(50, viewModel.state.value.bookingId)

        onMain { viewModel.retry() }
        await { viewModel.state.value.detail is SuccessDetailState.Content }
        assertEquals(2, repository.detailCalls.get())
    }

    @Test
    fun ownershipDenialsAreNeutralAndKeepBookingIdReachable() {
        val repository = FakeSuccessDataSource(detail = confirmedDetail()).apply {
            detailAction = {
                throw NetworkFailure(NetworkError.Http(403, ApiErrorDto("ACCESS_DENIED", "ignored")))
            }
        }
        val viewModel = createViewModel(SavedStateHandle(mapOf("bookingId" to 50)), repository)

        await { viewModel.state.value.detail is SuccessDetailState.Failed }
        assertTrue(
            (viewModel.state.value.detail as SuccessDetailState.Failed).message.contains("not available")
        )
        assertEquals(50, viewModel.state.value.bookingId)

        repository.detailAction = {
            throw NetworkFailure(NetworkError.Http(404, ApiErrorDto("BOOKING_NOT_FOUND", "ignored")))
        }
        onMain { viewModel.retry() }
        await { repository.detailCalls.get() == 2 }
        assertTrue(
            (viewModel.state.value.detail as SuccessDetailState.Failed).message.contains("not available")
        )
    }

    private fun confirmedDetail() = BookingDetailDto(
        booking = BookingSummaryDto(
            bookingId = 50,
            showtimeId = 12,
            movieTitle = "Inception",
            startTime = "2026-12-20T10:00:00Z",
            bookedUtc = "2026-12-19T10:00:00Z",
            status = "CONFIRMED",
            totalAmount = 185_000,
        ),
        tickets = listOf(
            TicketDto(900, "A01", 75_000),
            TicketDto(901, "C01", 110_000),
        ),
        payments = emptyList(),
    )

    private fun createViewModel(handle: SavedStateHandle, repository: FakeSuccessDataSource): BookingSuccessViewModel {
        lateinit var viewModel: BookingSuccessViewModel
        onMain { viewModel = BookingSuccessViewModel(handle, repository) }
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

    private class FakeSuccessDataSource(private val detail: BookingDetailDto) : BookingDataSource {
        val detailCalls = AtomicInteger()
        var detailAction: suspend () -> BookingDetailDto = { detail }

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

        override suspend fun cancel(bookingId: Int): RefundDto =
            throw NetworkFailure(NetworkError.InvalidResponse)
    }
}
