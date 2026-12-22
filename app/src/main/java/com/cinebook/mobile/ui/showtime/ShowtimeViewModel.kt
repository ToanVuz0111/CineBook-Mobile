package com.cinebook.mobile.ui.showtime

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.cinebook.mobile.data.model.MovieDto
import com.cinebook.mobile.data.model.MovieStatus
import com.cinebook.mobile.data.model.ShowtimeDto
import com.cinebook.mobile.data.model.ShowtimeStatus
import com.cinebook.mobile.data.model.cinemaDate
import com.cinebook.mobile.data.model.currentCinemaDate
import com.cinebook.mobile.data.model.endInstant
import com.cinebook.mobile.data.model.filterFutureScheduled
import com.cinebook.mobile.data.model.isFutureScheduled
import com.cinebook.mobile.data.model.startInstant
import com.cinebook.mobile.data.remote.NetworkFailure
import com.cinebook.mobile.data.repository.CatalogError
import com.cinebook.mobile.data.repository.MovieCatalogSource
import com.cinebook.mobile.data.repository.ShowtimeScheduleSource
import com.cinebook.mobile.data.repository.toCatalogError
import com.cinebook.mobile.ui.movie.isValidForId
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

private fun ShowtimeDto.isValidForMovie(expectedMovieId: Int): Boolean {
    val start = startInstant() ?: return false
    val end = endInstant() ?: return false
    return showtimeId > 0 &&
        movieId == expectedMovieId &&
        roomId > 0 &&
        standardPrice > 0L &&
        vipPrice > 0L &&
        end.isAfter(start) &&
        (status == ShowtimeStatus.SCHEDULED || status == ShowtimeStatus.CANCELLED)
}

data class ShowtimeUiState(
    val movieId: Int,
    val movie: MovieDto? = null,
    val availableDates: List<LocalDate> = emptyList(),
    val selectedDate: LocalDate,
    val showtimes: List<ShowtimeDto> = emptyList(),
    val startedOnDateCount: Int = 0,
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val error: CatalogError? = null,
    val selectionNotice: String? = null,
) {
    val isMovieUnavailable: Boolean
        get() = movieId <= 0 ||
            error is CatalogError.NotFound ||
            error is CatalogError.InvalidQuery ||
            (movie != null && (!movie.isValidForId(movieId) || movie.status != MovieStatus.ACTIVE))

    val canSelectShowtimes: Boolean
        get() = !isLoading &&
            !isRefreshing &&
            error == null &&
            !isMovieUnavailable &&
            movie != null &&
            movie.isValidForId(movieId) &&
            movie.status == MovieStatus.ACTIVE

    val isEmptyForDate: Boolean
        get() = !isLoading &&
            !isRefreshing &&
            error == null &&
            !isMovieUnavailable &&
            showtimes.isEmpty()
}

class ShowtimeViewModel(
    private val movieId: Int,
    private val movieRepository: MovieCatalogSource,
    private val showtimeRepository: ShowtimeScheduleSource,
    private val clock: Clock = Clock.systemUTC(),
    dateWindowDays: Int = DEFAULT_DATE_WINDOW_DAYS,
    coroutineScope: CoroutineScope? = null,
) : ViewModel() {
    private val scope: CoroutineScope = coroutineScope ?: viewModelScope
    private val initialToday: LocalDate = currentCinemaDate(clock)
    private val dates: List<LocalDate> = List(dateWindowDays.coerceAtLeast(1)) { offset ->
        initialToday.plusDays(offset.toLong())
    }

    private val mutableState = MutableStateFlow(
        ShowtimeUiState(
            movieId = movieId,
            availableDates = dates,
            selectedDate = dates.first(),
        ),
    )
    val state: StateFlow<ShowtimeUiState> = mutableState.asStateFlow()

    private var loadJob: Job? = null
    private var requestGeneration: Long = 0L
    private var hasResolvedInitialDate: Boolean = false

    init {
        if (movieId <= 0) {
            mutableState.value = mutableState.value.copy(
                isLoading = false,
                error = CatalogError.InvalidQuery("Invalid movie selection."),
            )
        } else {
            loadSchedule(
                date = dates.first(),
                isRefresh = false,
                revalidateMovie = true,
                autoSelectNextAvailableDate = true,
            )
        }
    }

    fun selectDate(date: LocalDate) {
        if (movieId <= 0) return
        val current = mutableState.value
        if (date == current.selectedDate &&
            !current.isLoading &&
            !current.isRefreshing &&
            current.error == null
        ) {
            return
        }
        hasResolvedInitialDate = true
        val updatedDates = if (date in current.availableDates) {
            current.availableDates
        } else {
            (current.availableDates + date).distinct().sorted()
        }
        mutableState.value = current.copy(
            availableDates = updatedDates,
            selectedDate = date,
            showtimes = emptyList(),
            startedOnDateCount = 0,
            selectionNotice = null,
            error = null,
        )
        loadSchedule(
            date = date,
            isRefresh = false,
            revalidateMovie = current.movie == null || current.error != null,
            autoSelectNextAvailableDate = false,
        )
    }

    fun refresh() {
        if (movieId <= 0) return
        val current = mutableState.value
        if (current.isLoading || current.isRefreshing) return
        loadSchedule(
            date = current.selectedDate,
            isRefresh = current.showtimes.isNotEmpty(),
            revalidateMovie = true,
            autoSelectNextAvailableDate = false,
        )
    }

    fun retry() {
        if (movieId <= 0) return
        val current = mutableState.value
        val activeError = current.error ?: return
        if (!activeError.canRetry) return
        loadSchedule(
            date = current.selectedDate,
            isRefresh = false,
            revalidateMovie = true,
            autoSelectNextAvailableDate = !hasResolvedInitialDate,
        )
    }

    /**
     * Blocks selection while loading/refreshing, after unavailable/error responses, and when a
     * screening's start instant has passed according to [clock].
     */
    fun validateSelection(showtimeId: Int): Boolean {
        val current = mutableState.value
        if (!current.canSelectShowtimes || showtimeId <= 0 || loadJob?.isActive == true) {
            return false
        }
        val target = current.showtimes.find { it.showtimeId == showtimeId } ?: return false
        if (!target.isValidForMovie(movieId) || target.cinemaDate() != current.selectedDate) {
            return false
        }
        val now = Instant.now(clock)
        if (target.isFutureScheduled(now)) {
            if (current.selectionNotice != null) {
                mutableState.value = current.copy(selectionNotice = null)
            }
            return true
        }

        val remaining = current.showtimes.filterFutureScheduled(
            now = now,
            cinemaDate = current.selectedDate,
        )
        val newlyExpired = (current.showtimes.size - remaining.size).coerceAtLeast(1)
        mutableState.value = current.copy(
            showtimes = remaining,
            startedOnDateCount = current.startedOnDateCount + newlyExpired,
            selectionNotice = "That screening has already started. Choose an upcoming showtime.",
        )
        return false
    }

    private fun loadSchedule(
        date: LocalDate,
        isRefresh: Boolean,
        revalidateMovie: Boolean,
        autoSelectNextAvailableDate: Boolean,
    ) {
        loadJob?.cancel()
        val generation = ++requestGeneration
        val current = mutableState.value
        mutableState.value = current.copy(
            isLoading = !isRefresh,
            isRefreshing = isRefresh,
            error = null,
            selectionNotice = null,
        )

        loadJob = scope.launch {
            try {
                val existingMovie = mutableState.value.movie
                val movie = if (revalidateMovie || existingMovie == null) {
                    movieRepository.movie(movieId)
                } else {
                    existingMovie
                }
                if (generation != requestGeneration) return@launch

                if (!movie.isValidForId(movieId)) {
                    mutableState.value = mutableState.value.copy(
                        movie = null,
                        showtimes = emptyList(),
                        startedOnDateCount = 0,
                        isLoading = false,
                        isRefreshing = false,
                        error = CatalogError.InvalidResponse,
                    )
                    return@launch
                }

                if (movie.status != MovieStatus.ACTIVE) {
                    hasResolvedInitialDate = true
                    mutableState.value = mutableState.value.copy(
                        movie = movie,
                        showtimes = emptyList(),
                        startedOnDateCount = 0,
                        isLoading = false,
                        isRefreshing = false,
                        error = null,
                    )
                    return@launch
                }

                val rawShowtimes = showtimeRepository.showtimes(
                    movieId = movieId,
                    date = date,
                    status = ShowtimeStatus.SCHEDULED,
                )
                if (generation != requestGeneration) return@launch

                if (rawShowtimes.any { !it.isValidForMovie(movieId) }) {
                    mutableState.value = mutableState.value.copy(
                        movie = movie,
                        showtimes = emptyList(),
                        startedOnDateCount = 0,
                        isLoading = false,
                        isRefreshing = false,
                        error = CatalogError.InvalidResponse,
                    )
                    return@launch
                }

                val now = Instant.now(clock)
                val matchingCinemaDay = rawShowtimes.filter {
                    it.status == ShowtimeStatus.SCHEDULED && it.cinemaDate() == date
                }
                val futureShowtimes = matchingCinemaDay.filterFutureScheduled(
                    now = now,
                    cinemaDate = date,
                )
                val startedCount = (matchingCinemaDay.size - futureShowtimes.size).coerceAtLeast(0)

                if (futureShowtimes.isEmpty() && autoSelectNextAvailableDate) {
                    val allScheduled = showtimeRepository.showtimes(
                        movieId = movieId,
                        date = null,
                        status = ShowtimeStatus.SCHEDULED,
                    )
                    if (generation != requestGeneration) return@launch

                    if (allScheduled.any { !it.isValidForMovie(movieId) }) {
                        mutableState.value = mutableState.value.copy(
                            movie = movie,
                            showtimes = emptyList(),
                            startedOnDateCount = 0,
                            isLoading = false,
                            isRefreshing = false,
                            error = CatalogError.InvalidResponse,
                        )
                        return@launch
                    }

                    val refreshedNow = Instant.now(clock)
                    val allFuture = allScheduled.filterFutureScheduled(now = refreshedNow)
                    val nextDate = allFuture.firstOrNull()?.cinemaDate()
                    if (nextDate != null && nextDate != date) {
                        val nextDayMatches = allScheduled.filter {
                            it.status == ShowtimeStatus.SCHEDULED && it.cinemaDate() == nextDate
                        }
                        val nextDayFuture = allFuture.filter { it.cinemaDate() == nextDate }
                        val nextDayStarted = (nextDayMatches.size - nextDayFuture.size).coerceAtLeast(0)
                        val latest = mutableState.value
                        val updatedDates = if (nextDate in latest.availableDates) {
                            latest.availableDates
                        } else {
                            (latest.availableDates + nextDate).distinct().sorted()
                        }
                        hasResolvedInitialDate = true
                        mutableState.value = latest.copy(
                            movie = movie,
                            availableDates = updatedDates,
                            selectedDate = nextDate,
                            showtimes = nextDayFuture,
                            startedOnDateCount = nextDayStarted,
                            isLoading = false,
                            isRefreshing = false,
                            error = null,
                        )
                        return@launch
                    }
                }

                hasResolvedInitialDate = true
                mutableState.value = mutableState.value.copy(
                    movie = movie,
                    showtimes = futureShowtimes,
                    startedOnDateCount = startedCount,
                    isLoading = false,
                    isRefreshing = false,
                    error = null,
                )
            } catch (failure: NetworkFailure) {
                if (generation != requestGeneration) return@launch
                val catalogError = failure.toCatalogError()
                val clearCachedMovie = catalogError is CatalogError.NotFound ||
                    catalogError is CatalogError.InvalidQuery ||
                    catalogError is CatalogError.InvalidResponse
                mutableState.value = mutableState.value.copy(
                    movie = if (clearCachedMovie) null else mutableState.value.movie,
                    showtimes = emptyList(),
                    startedOnDateCount = 0,
                    isLoading = false,
                    isRefreshing = false,
                    error = catalogError,
                )
            }
        }
    }

    companion object {
        const val DEFAULT_DATE_WINDOW_DAYS = 14

        fun factory(
            movieId: Int,
            movieRepository: MovieCatalogSource,
            showtimeRepository: ShowtimeScheduleSource,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                ShowtimeViewModel(
                    movieId = movieId,
                    movieRepository = movieRepository,
                    showtimeRepository = showtimeRepository,
                )
            }
        }
    }
}
