package com.cinebook.mobile.data.model

import java.time.LocalDate
import java.time.format.DateTimeParseException

object MovieStatus {
    const val ACTIVE = "ACTIVE"
    const val INACTIVE = "INACTIVE"
}

data class GenreDto(
    val genreId: Int,
    val genreName: String,
)

data class MovieDto(
    val movieId: Int,
    val title: String,
    val durationMinutes: Int,
    val releaseDate: String? = null,
    val genres: List<String>,
    val status: String,
)

fun MovieDto.releaseLocalDate(): LocalDate? =
    releaseDate?.let { raw ->
        try {
            LocalDate.parse(raw)
        } catch (_: DateTimeParseException) {
            null
        }
    }
