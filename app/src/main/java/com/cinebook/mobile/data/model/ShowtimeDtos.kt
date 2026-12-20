package com.cinebook.mobile.data.model

import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale

val CINEMA_ZONE: ZoneId = ZoneId.of("Asia/Ho_Chi_Minh")

private val CinemaDateTimeFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm", Locale.ROOT)

private val CinemaDateDisplayFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("dd/MM/yyyy", Locale.ROOT)

private val CinemaTimeFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)

object ShowtimeStatus {
    const val SCHEDULED = "SCHEDULED"
    const val CANCELLED = "CANCELLED"
    const val ALL = "ALL"
}

data class ShowtimeDto(
    val showtimeId: Int,
    val movieId: Int,
    val roomId: Int,
    val startTime: String,
    val endTime: String,
    val standardPrice: Long,
    val vipPrice: Long,
    val status: String,
)

fun parseShowtimeInstant(isoOffsetTimestamp: String): Instant? =
    try {
        OffsetDateTime.parse(isoOffsetTimestamp.trim()).toInstant()
    } catch (_: DateTimeParseException) {
        null
    }

fun currentCinemaDate(clock: Clock = Clock.systemUTC()): LocalDate =
    Instant.now(clock).atZone(CINEMA_ZONE).toLocalDate()

fun ShowtimeDto.startInstant(): Instant? = parseShowtimeInstant(startTime)

fun ShowtimeDto.endInstant(): Instant? = parseShowtimeInstant(endTime)

fun ShowtimeDto.startInCinemaZone(): ZonedDateTime? =
    startInstant()?.atZone(CINEMA_ZONE)

fun ShowtimeDto.endInCinemaZone(): ZonedDateTime? =
    endInstant()?.atZone(CINEMA_ZONE)

fun ShowtimeDto.cinemaDate(): LocalDate? =
    startInCinemaZone()?.toLocalDate()

fun ShowtimeDto.isFutureScheduled(now: Instant): Boolean {
    if (status != ShowtimeStatus.SCHEDULED) return false
    val start = startInstant() ?: return false
    return start.isAfter(now)
}

fun List<ShowtimeDto>.filterFutureScheduled(
    now: Instant,
    cinemaDate: LocalDate? = null,
): List<ShowtimeDto> =
    filter { showtime ->
        showtime.isFutureScheduled(now) &&
            (cinemaDate == null || showtime.cinemaDate() == cinemaDate)
    }.sortedWith(
        compareBy<ShowtimeDto> { it.startInstant() ?: Instant.MAX }
            .thenBy { it.showtimeId },
    )

fun formatCinemaDateTime(instant: Instant): String =
    instant.atZone(CINEMA_ZONE).format(CinemaDateTimeFormatter)

fun formatCinemaDateTime(isoOffsetTimestamp: String): String? =
    parseShowtimeInstant(isoOffsetTimestamp)?.let(::formatCinemaDateTime)

fun formatCinemaTime(instant: Instant): String =
    instant.atZone(CINEMA_ZONE).format(CinemaTimeFormatter)

fun formatCinemaTime(isoOffsetTimestamp: String): String? =
    parseShowtimeInstant(isoOffsetTimestamp)?.let(::formatCinemaTime)

fun formatCinemaDate(date: LocalDate): String =
    date.format(CinemaDateDisplayFormatter)

fun formatVnd(amount: Long): String {
    val symbols = DecimalFormatSymbols(Locale.forLanguageTag("vi-VN")).apply {
        groupingSeparator = '.'
    }
    return "${DecimalFormat("#,##0", symbols).format(amount)} \u20AB"
}
