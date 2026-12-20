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
import com.cinebook.mobile.data.remote.NetworkError
import com.cinebook.mobile.data.remote.NetworkFailure
import com.cinebook.mobile.data.repository.BookingDataSource
import com.cinebook.mobile.ui.tickets.TicketsLoadState
import com.cinebook.mobile.ui.tickets.TicketsViewModel
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TicketsViewModelTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test
    fun initialLoadUsesFirstPageAndKeepsServerOrder() {
        val newest = summary(5)
        val older = summary(4)
        val repository = FakeHistorySource(paged = { page, _, _ ->
            pageOf(listOf(newest, older), page, totalPages = 1)
        })
        val viewModel = createViewModel(SavedStateHandle(), repository)

        await { viewModel.state.value.status is TicketsLoadState.Content }

        val state = viewModel.state.value
        assertEquals(listOf(5, 4), state.items.map { it.bookingId })
        assertEquals(listOf(Triple(0, 20, null)), repository.requests)
        assertEquals(0, state.page)
        assertEquals(1L, state.totalPages)
        assertFalse(state.canLoadMore)
    }

    @Test
    fun loadMoreAppendsNextPageThenStopsAtTotalPages() {
        val repository = FakeHistorySource(paged = { page, _, _ ->
            if (page == 0) pageOf(listOf(summary(7)), 0, totalPages = 2)
            else pageOf(listOf(summary(8)), 1, totalPages = 2)
        })
        val viewModel = createViewModel(SavedStateHandle(), repository)
        await { viewModel.state.value.status is TicketsLoadState.Content }

        onMain {
            viewModel.loadMore()
            viewModel.loadMore()
        }
        await {
            viewModel.state.value.items.size == 2 && viewModel.state.value.page == 1
        }

        val state = viewModel.state.value
        assertEquals(listOf(7, 8), state.items.map { it.bookingId })
        assertFalse(state.canLoadMore)
        onMain { viewModel.loadMore() }
        instrumentation.waitForIdleSync()
        assertEquals(listOf(0, 1), repository.requests.map { it.first })
    }

    @Test
    fun submittedSearchResetsPagingAndSendsTrimmedTitle() {
        val repository = FakeHistorySource(paged = { page, _, search ->
            pageOf(listOf(summary(9)), page, totalPages = 1).let {
                if (search == null) PageDto(emptyList(), page, 20, 0, 0)
                else it.copy(items = listOf(summary(9)))
            }
        })
        val handle = SavedStateHandle()
        val viewModel = createViewModel(handle, repository)
        await { viewModel.state.value.status is TicketsLoadState.Empty }

        onMain {
            viewModel.setQuery("  Inception  ")
            viewModel.submitSearch()
        }
        await { viewModel.state.value.status is TicketsLoadState.Content }

        val state = viewModel.state.value
        assertEquals(listOf(9), state.items.map { it.bookingId })
        assertEquals(0, state.page)
        assertEquals(Triple(0, 20, "Inception"), repository.requests.last())
        assertEquals("  Inception  ", handle.get<String>("ticketsSearchQuery"))
    }

    @Test
    fun staleSearchResponseIsDiscardedForNewerSearch() {
        val stale = summary(11)
        val fresh = summary(12)
        val releaseStale = CompletableDeferred<Unit>()
        val repository = FakeHistorySource(paged = { page, _, search ->
            when (search) {
                null -> pageOf(emptyList(), page, totalPages = 0)
                "Old" -> {
                    releaseStale.await()
                    pageOf(listOf(stale), page, totalPages = 1)
                }
                else -> pageOf(listOf(fresh), page, totalPages = 1)
            }
        })
        val viewModel = createViewModel(SavedStateHandle(), repository)
        await { viewModel.state.value.status is TicketsLoadState.Empty }

        onMain {
            viewModel.setQuery("Old")
            viewModel.submitSearch()
        }
        await { repository.historyCalls.get() == 2 }

        onMain {
            viewModel.setQuery("New")
            viewModel.submitSearch()
        }
        releaseStale.complete(Unit)
        await { viewModel.state.value.status is TicketsLoadState.Content }

        val state = viewModel.state.value
        assertEquals(listOf(12), state.items.map { it.bookingId })
        assertFalse(state.items.any { it.bookingId == 11 })
    }

    @Test
    fun readFailureIsRetryableAndRecovers() {
        val repository = FakeHistorySource(paged = { page, _, _ ->
            pageOf(emptyList(), page, totalPages = 0)
        })
        val viewModel = createViewModel(SavedStateHandle(), repository)
        await { viewModel.state.value.status is TicketsLoadState.Empty }

        repository.paged = { _, _, _ -> throw NetworkFailure(NetworkError.Connection) }
        onMain { viewModel.refresh() }
        await {
            viewModel.state.value.status is TicketsLoadState.Failed &&
                repository.historyCalls.get() == 2
        }
        assertTrue(
            (viewModel.state.value.status as TicketsLoadState.Failed).message.contains("Could not reach CineBook")
        )

        repository.paged = { page, _, _ -> pageOf(listOf(summary(6)), page, totalPages = 1) }
        onMain { viewModel.refresh() }
        await { viewModel.state.value.status is TicketsLoadState.Content }
        assertEquals(listOf(6), viewModel.state.value.items.map { it.bookingId })
    }

    @Test
    fun emptyStatesDistinguishMissingBookingsFromEmptySearch() {
        val repository = FakeHistorySource(paged = { page, _, _ ->
            pageOf(emptyList(), page, totalPages = 0)
        })
        val viewModel = createViewModel(SavedStateHandle(), repository)
        await { viewModel.state.value.status is TicketsLoadState.Empty }
        assertNullSearch(viewModel)

        onMain { viewModel.setQuery("Ghost title"); viewModel.submitSearch() }
        await { repository.historyCalls.get() == 2 }
        val searched = viewModel.state.value.status
        assertTrue(searched is TicketsLoadState.Empty)
        assertEquals("Ghost title", (searched as TicketsLoadState.Empty).search)
    }

    @Test
    fun restoredQueryReloadsWithTheSavedSearch() {
        val repository = FakeHistorySource(paged = { page, _, _ ->
            pageOf(listOf(summary(13)), page, totalPages = 1)
        })
        val handle = SavedStateHandle(mapOf("ticketsSearchQuery" to "Inception"))
        val viewModel = createViewModel(handle, repository)

        await { viewModel.state.value.status is TicketsLoadState.Content }

        assertEquals("Inception", viewModel.state.value.query)
        assertEquals(Triple(0, 20, "Inception"), repository.requests.single())
    }

    @Test
    fun validationFailureSurfacesNeutralMessage() {
        val repository = FakeHistorySource(paged = { page, _, _ ->
            pageOf(listOf(summary(6)), page, totalPages = 1)
        })
        val viewModel = createViewModel(SavedStateHandle(), repository)
        await { viewModel.state.value.status is TicketsLoadState.Content }

        repository.paged = { _, _, _ ->
            throw NetworkFailure(NetworkError.Http(400, ApiErrorDto("VALIDATION_ERROR", "ignored")))
        }
        onMain { viewModel.refresh() }
        await { viewModel.state.value.status is TicketsLoadState.Failed }
        assertTrue(
            (viewModel.state.value.status as TicketsLoadState.Failed).message.contains("search")
        )
    }

    @Test
    fun searchDuringInFlightPaginationResetsFlagsAndStaysUsable() {
        val releaseMore = CompletableDeferred<Unit>()
        var blockNextPage = true
        val repository = FakeHistorySource(paged = { page, _, search ->
            when {
                search == null && page == 0 -> pageOf(listOf(summary(7)), 0, totalPages = 3)
                search == null && page == 1 && blockNextPage -> {
                    releaseMore.await()
                    pageOf(listOf(summary(8)), 1, totalPages = 3)
                }
                search == "New" && page == 0 -> pageOf(listOf(summary(9)), 0, totalPages = 2)
                else -> pageOf(listOf(summary(10)), 1, totalPages = 2)
            }
        })
        val viewModel = createViewModel(SavedStateHandle(), repository)
        await { viewModel.state.value.status is TicketsLoadState.Content }

        onMain { viewModel.loadMore() }
        await {
            repository.historyCalls.get() == 2 && viewModel.state.value.loadingMore
        }

        onMain {
            viewModel.setQuery("New")
            viewModel.submitSearch()
        }
        await { viewModel.state.value.items.map { it.bookingId } == listOf(9) }

        val superseded = viewModel.state.value
        assertEquals(false, superseded.loadingMore)
        assertEquals(false, superseded.refreshing)
        assertEquals(0, superseded.page)
        assertEquals(2L, superseded.totalPages)
        assertTrue(superseded.canLoadMore)
        assertEquals(3, repository.historyCalls.get())

        blockNextPage = false
        releaseMore.complete(Unit)
        instrumentation.waitForIdleSync()
        val staleDiscarded = viewModel.state.value
        assertEquals(listOf(9), staleDiscarded.items.map { it.bookingId })
        assertEquals(0, staleDiscarded.page)
        assertEquals(3, repository.historyCalls.get())

        onMain { viewModel.loadMore() }
        await {
            viewModel.state.value.items.map { it.bookingId } == listOf(9, 10) &&
                viewModel.state.value.page == 1
        }
        val resumed = viewModel.state.value
        assertEquals(false, resumed.loadingMore)
        assertEquals(false, resumed.canLoadMore)
        assertEquals(4, repository.historyCalls.get())
        assertEquals(
            listOf(0, 1, 0, 1),
            repository.requests.map { it.first },
        )
        assertEquals(
            listOf(null, null, "New", "New"),
            repository.requests.map { it.third },
        )
    }

    @Test
    fun refreshDuringInFlightPaginationClearsLoadingFlagAndPagingContinues() {
        val releaseMore = CompletableDeferred<Unit>()
        var blockNextPage = true
        val repository = FakeHistorySource(paged = { page, _, search ->
            when {
                search != null -> throw NetworkFailure(NetworkError.InvalidResponse)
                page == 0 -> pageOf(listOf(summary(7)), 0, totalPages = 3)
                blockNextPage -> {
                    releaseMore.await()
                    pageOf(listOf(summary(8)), 1, totalPages = 3)
                }
                else -> pageOf(listOf(summary(8)), 1, totalPages = 3)
            }
        })
        val viewModel = createViewModel(SavedStateHandle(), repository)
        await { viewModel.state.value.status is TicketsLoadState.Content }

        onMain { viewModel.loadMore() }
        await {
            repository.historyCalls.get() == 2 && viewModel.state.value.loadingMore
        }

        onMain { viewModel.refresh() }
        await {
            repository.historyCalls.get() == 3 && !viewModel.state.value.loadingMore
        }
        val refreshed = viewModel.state.value
        assertEquals(listOf(7), refreshed.items.map { it.bookingId })
        assertEquals(false, refreshed.refreshing)
        assertEquals(0, refreshed.page)
        assertTrue(refreshed.canLoadMore)

        blockNextPage = false
        releaseMore.complete(Unit)
        instrumentation.waitForIdleSync()
        val staleDiscarded = viewModel.state.value
        assertEquals(listOf(7), staleDiscarded.items.map { it.bookingId })
        assertEquals(0, staleDiscarded.page)
        assertEquals(3, repository.historyCalls.get())

        onMain { viewModel.loadMore() }
        await {
            viewModel.state.value.items.map { it.bookingId } == listOf(7, 8) &&
                viewModel.state.value.page == 1
        }
        assertEquals(false, viewModel.state.value.loadingMore)
        assertEquals(4, repository.historyCalls.get())
    }

    @Test
    fun appendedHistoryItemsAreDeduplicatedByBookingId() {
        val repository = FakeHistorySource(paged = { page, _, _ ->
            if (page == 0) pageOf(listOf(summary(7)), 0, totalPages = 2)
            else pageOf(listOf(summary(8), summary(7), summary(9)), 1, totalPages = 2)
        })
        val viewModel = createViewModel(SavedStateHandle(), repository)
        await { viewModel.state.value.status is TicketsLoadState.Content }

        onMain { viewModel.loadMore() }
        await { viewModel.state.value.page == 1 }

        val state = viewModel.state.value
        assertEquals(listOf(7, 8, 9), state.items.map { it.bookingId })
        assertEquals(3L, state.totalElements)
        assertEquals(false, state.loadingMore)
        assertEquals(false, state.canLoadMore)
    }

    private fun assertNullSearch(viewModel: TicketsViewModel) {
        val empty = viewModel.state.value.status as TicketsLoadState.Empty
        assertEquals(null, empty.search)
    }

    private fun pageOf(items: List<BookingSummaryDto>, page: Int, totalPages: Long) =
        PageDto(items, page, 20, items.size.toLong(), totalPages)

    private fun summary(bookingId: Int) = BookingSummaryDto(
        bookingId = bookingId,
        showtimeId = 12,
        movieTitle = "Inception",
        startTime = "2026-12-20T10:00:00Z",
        bookedUtc = "2026-12-19T10:00:00Z",
        status = "CONFIRMED",
        totalAmount = 75_000,
    )

    private fun createViewModel(handle: SavedStateHandle, repository: FakeHistorySource): TicketsViewModel {
        lateinit var viewModel: TicketsViewModel
        onMain { viewModel = TicketsViewModel(handle, repository) }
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

    private class FakeHistorySource(
        paged: suspend (Int, Int, String?) -> PageDto<BookingSummaryDto>,
    ) : BookingDataSource {
        val historyCalls = AtomicInteger()
        private val recorded = mutableListOf<Triple<Int, Int, String?>>()
        val requests: List<Triple<Int, Int, String?>>
            get() = synchronized(recorded) { recorded.toList() }
        var paged: suspend (Int, Int, String?) -> PageDto<BookingSummaryDto> = paged

        override suspend fun inventory(showtimeId: Int): SeatInventoryDto =
            throw NetworkFailure(NetworkError.InvalidResponse)

        override suspend fun create(request: BookingRequestDto): BookingConfirmationDto =
            throw NetworkFailure(NetworkError.InvalidResponse)

        override suspend fun history(page: Int, size: Int, search: String?): PageDto<BookingSummaryDto> {
            historyCalls.incrementAndGet()
            synchronized(recorded) { recorded += Triple(page, size, search) }
            return paged(page, size, search)
        }

        override suspend fun detail(bookingId: Int): BookingDetailDto =
            throw NetworkFailure(NetworkError.InvalidResponse)

        override suspend fun cancel(bookingId: Int): RefundDto =
            throw NetworkFailure(NetworkError.InvalidResponse)
    }
}
