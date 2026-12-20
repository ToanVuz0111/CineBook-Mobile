package com.cinebook.mobile.navigation

enum class Destination(val route: String, val title: String, val customerOnly: Boolean = false) {
    Home("home", "Home"), Tickets("tickets", "My Tickets", true), Profile("profile", "Profile", true),
    Login("login", "Login"), Register("register", "Register"),
    Movie("movies/{movieId}", "Movie Detail"), Showtimes("movies/{movieId}/showtimes", "Showtime Selection"),
    Seats("seats", "Seat Selection", true), Checkout("checkout", "Checkout", true),
    Success("success/{bookingId}", "Booking Success", true), Ticket("tickets/{bookingId}", "Ticket Detail", true);

    fun withId(id: Int): String {
        require(id > 0 && route.contains('{'))
        return route.replaceRange(route.indexOf('{'), route.indexOf('}') + 1, id.toString())
    }
}

object BookingFlow {
    const val route = "booking/{showtimeId}"
    const val selectedSeatIds = "selectedSeatIds"
    fun start(showtimeId: Int): String {
        require(showtimeId > 0)
        return "booking/$showtimeId"
    }
}
