package com.cinebook.mobile.data.repository

import com.cinebook.mobile.data.model.GenreDto
import com.cinebook.mobile.data.model.MovieDto
import com.cinebook.mobile.data.model.MovieStatus
import com.cinebook.mobile.data.model.PageDto
import com.cinebook.mobile.data.remote.MovieApi
import com.cinebook.mobile.data.remote.NetworkError
import com.cinebook.mobile.data.remote.NetworkFailure
import com.cinebook.mobile.data.remote.SessionManager

interface MovieCatalogSource {
    suspend fun movies(
        page: Int = 0,
        size: Int = MovieRepository.DEFAULT_PAGE_SIZE,
        search: String? = null,
        status: String? = MovieStatus.ACTIVE,
    ): PageDto<MovieDto>

    suspend fun movie(id: Int): MovieDto

    suspend fun genres(): List<GenreDto>
}

class MovieRepository(private val session: SessionManager) : MovieCatalogSource {
    override suspend fun movies(
        page: Int,
        size: Int,
        search: String?,
        status: String?,
    ): PageDto<MovieDto> {
        val query = search?.trim()?.ifEmpty { null }
        val filter = status?.trim()?.ifEmpty { null }
        return session.read {
            service(MovieApi::class.java).list(
                page = page,
                size = size,
                search = query,
                status = filter,
            )
        }
    }

    override suspend fun movie(id: Int): MovieDto =
        session.read { service(MovieApi::class.java).detail(id) }

    override suspend fun genres(): List<GenreDto> =
        session.read { service(MovieApi::class.java).genres() }

    companion object {
        const val DEFAULT_PAGE_SIZE = 20
        const val MAX_PAGE_SIZE = 100
        const val MAX_SEARCH_LENGTH = 200
    }
}

sealed interface CatalogError {
    val message: String
    val canRetry: Boolean

    data class NotFound(override val message: String, val code: String? = null) : CatalogError {
        override val canRetry: Boolean = false
    }

    data class InvalidQuery(
        override val message: String,
        val fieldErrors: Map<String, String> = emptyMap(),
    ) : CatalogError {
        override val canRetry: Boolean = false
    }

    data class Transient(override val message: String) : CatalogError {
        override val canRetry: Boolean = true
    }

    data object Unconfigured : CatalogError {
        override val message: String = "The server address is missing."
        override val canRetry: Boolean = false
    }

    data object InvalidResponse : CatalogError {
        override val message: String = "CineBook returned an unexpected response."
        override val canRetry: Boolean = false
    }

    data class OperationFailed(override val message: String, val status: Int? = null) : CatalogError {
        override val canRetry: Boolean = false
    }
}

fun NetworkFailure.toCatalogError(): CatalogError = error.toCatalogError()

fun NetworkError.toCatalogError(): CatalogError = when (this) {
    NetworkError.Connection -> CatalogError.Transient("Could not reach CineBook. Check your connection.")
    NetworkError.Timeout -> CatalogError.Transient("The server took too long to respond.")
    NetworkError.Unconfigured -> CatalogError.Unconfigured
    NetworkError.InvalidResponse -> CatalogError.InvalidResponse
    is NetworkError.Http -> when {
        status == 404 || body?.code == "MOVIE_NOT_FOUND" || body?.code == "SHOWTIME_NOT_FOUND" -> {
            val message = if (body?.code == "SHOWTIME_NOT_FOUND") {
                "This showtime is no longer available."
            } else {
                "This movie is no longer available."
            }
            CatalogError.NotFound(message = message, code = body?.code)
        }
        status == 400 || body?.code == "VALIDATION_ERROR" ->
            CatalogError.InvalidQuery(
                message = "Check your search or filters and try again.",
                fieldErrors = body?.fieldErrors.orEmpty(),
            )
        status == 503 || body?.code == "SERVICE_UNAVAILABLE" ->
            CatalogError.Transient("CineBook is temporarily unavailable.")
        status == 401 ->
            CatalogError.OperationFailed("Your session has ended. Sign in again.", status)
        status == 403 ->
            CatalogError.OperationFailed("The server denied this request.", status)
        status >= 500 ->
            CatalogError.OperationFailed("CineBook could not complete this operation.", status)
        else ->
            CatalogError.OperationFailed("CineBook could not complete the request (HTTP $status).", status)
    }
}
