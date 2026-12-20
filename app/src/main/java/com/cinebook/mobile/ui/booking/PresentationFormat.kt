package com.cinebook.mobile.ui.booking

import java.text.NumberFormat
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

/** Integer VND with vi-VN digit grouping and a trailing currency sign, zero decimals. */
internal fun cinemaMoney(amount: Long): String =
    "${NumberFormat.getIntegerInstance(java.util.Locale.forLanguageTag("vi-VN")).format(amount)} ₫"

/** Parses both trailing-Z instant strings and offset date-time strings into comparable instants. */
internal fun parseServerInstant(value: String): Instant = try {
    Instant.parse(value)
} catch (_: DateTimeParseException) {
    OffsetDateTime.parse(value).toInstant()
}

/** Displays a server timestamp in Asia/Ho_Chi_Minh as dd/MM/yyyy HH:mm; malformed input is shown as received. */
internal fun formatCinemaDateTime(value: String): String = try {
    DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm")
        .withZone(ZoneId.of("Asia/Ho_Chi_Minh"))
        .format(parseServerInstant(value))
} catch (_: DateTimeParseException) {
    value
}

/** Status text is displayed alongside the raw server status so color is never the only signal. */
internal fun bookingStatusText(status: String): String {
    val label = when (status) {
        "CONFIRMED" -> "Confirmed"
        "CANCELLED" -> "Cancelled"
        else -> status
    }
    return "$label ($status)"
}
