package com.cinebook.mobile.data

import com.cinebook.mobile.data.remote.ApiClient
import com.cinebook.mobile.data.remote.NetworkError
import com.cinebook.mobile.data.remote.NetworkFailure
import com.cinebook.mobile.data.model.BookingRequestDto
import com.cinebook.mobile.data.model.PaymentOutcome
import com.cinebook.mobile.data.repository.BookingRepository
import com.cinebook.mobile.di.AppContainer
import com.cinebook.mobile.data.remote.SessionManager
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class BookingRepositoryTest {
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    private lateinit var repository: BookingRepository
    private val creates = AtomicInteger()
    private val cancellations = AtomicInteger()

    private fun HttpExchange.reply(status: Int, json: String) {
        val bytes = json.toByteArray()
        sendResponseHeaders(status, bytes.size.toLong())
        responseBody.use { it.write(bytes) }
    }

    @Before
    fun start() {
        server.createContext("/api/auth/csrf") { exchange ->
            exchange.responseHeaders.add("Set-Cookie", "JSESSIONID=fixture; Path=/; HttpOnly")
            exchange.reply(200, """{"headerName":"X-Fixture","token":"csrf-fixture"}""")
        }
        server.createContext("/api/showtimes/12/seats") { exchange ->
            assertEquals("GET", exchange.requestMethod)
            exchange.reply(
                200,
                """{"showtimeId":12,"seats":[{"seatId":7,"seatCode":"A01","seatType":"STANDARD","price":75000,"available":true}]}"""
            )
        }
        server.createContext("/api/bookings") { exchange ->
            assertEquals("POST", exchange.requestMethod)
            assertEquals("csrf-fixture", exchange.requestHeaders.getFirst("X-Fixture"))
            assertEquals("JSESSIONID=fixture", exchange.requestHeaders.getFirst("Cookie"))
            val payload = exchange.requestBody.bufferedReader().use { it.readText() }
            assertTrue(payload.contains(""""showtimeId":12"""))
            assertTrue(payload.contains(""""seatIds":[7]"""))
            assertTrue(payload.contains(""""paymentOutcome":"SUCCESS""""))
            creates.incrementAndGet()
            exchange.reply(
                201,
                """{"bookingId":50,"showtimeId":12,"status":"CONFIRMED","totalAmount":75000,"tickets":[{"ticketId":90,"seatCode":"A01","price":75000}]}"""
            )
        }
        server.createContext("/api/bookings/me") { exchange ->
            assertEquals("page=0&size=20&search=Inception", exchange.requestURI.rawQuery)
            exchange.reply(
                200,
                """{"items":[{"bookingId":50,"showtimeId":12,"movieTitle":"Inception","startTime":"2026-12-20T10:00:00Z","bookedUtc":"2026-12-19T10:00:00Z","status":"CONFIRMED","totalAmount":75000}],"page":0,"size":20,"totalElements":1,"totalPages":1}"""
            )
        }
        server.createContext("/api/bookings/50") { exchange ->
            if (exchange.requestURI.path.endsWith("/cancel")) {
                assertEquals("POST", exchange.requestMethod)
                cancellations.incrementAndGet()
                exchange.reply(200, """{"bookingId":50,"status":"CANCELLED","refundAmount":75000}""")
            } else {
                exchange.reply(
                    200,
                    """{"booking":{"bookingId":50,"showtimeId":12,"movieTitle":"Inception","startTime":"2026-12-20T10:00:00Z","bookedUtc":"2026-12-19T10:00:00Z","status":"CONFIRMED","totalAmount":75000},"tickets":[{"ticketId":90,"seatCode":"A01","price":75000}],"payments":[{"paymentType":"PAYMENT","paymentStatus":"SUCCESS","amount":75000,"transactionUtc":"2026-12-19T10:00:00Z"}]}"""
                )
            }
        }
        server.start()
        val session = SessionManager(
            ApiClient("http://127.0.0.1:${server.address.port}/api/", AppContainer.createMoshi())
        )
        repository = BookingRepository(session)
    }

    @After
    fun stop() {
        server.stop(0)
    }

    @Test
    fun operationsUseSharedSessionAndDecodeBackendResponses() = runBlocking {
        val inventory = repository.inventory(12)
        assertEquals(7, inventory.seats.single().seatId)

        val created = repository.create(BookingRequestDto(12, listOf(7), PaymentOutcome.SUCCESS))
        assertEquals(50, created.bookingId)
        assertEquals(75_000L, created.totalAmount)
        assertEquals(1, creates.get())

        val history = repository.history(0, 20, "Inception")
        assertEquals(50, history.items.single().bookingId)
        assertEquals(1L, history.totalPages)

        val detail = repository.detail(50)
        assertEquals("A01", detail.tickets.single().seatCode)
        assertEquals(1, detail.payments.size)

        val refund = repository.cancel(50)
        assertEquals(75_000L, refund.refundAmount)
        assertEquals(1, cancellations.get())
    }

    @Test
    fun bookingConflictPreservesHttpStatusAndServerCode() = runBlocking {
        server.removeContext("/api/bookings")
        server.createContext("/api/bookings") { exchange ->
            creates.incrementAndGet()
            exchange.reply(409, """{"code":"SEAT_UNAVAILABLE","message":"internal diagnostic"}""")
        }
        try {
            repository.create(BookingRequestDto(12, listOf(7), PaymentOutcome.SUCCESS))
            throw AssertionError("Expected a booking conflict")
        } catch (failure: NetworkFailure) {
            val http = failure.error as NetworkError.Http
            assertEquals(409, http.status)
            assertEquals("SEAT_UNAVAILABLE", http.body?.code)
            assertEquals(1, creates.get())
        }
    }

    @Test
    fun rejectsInvalidIdsAndSelectionsBeforeNetworkCall() = runBlocking {
        val invalidRequests = listOf(
            BookingRequestDto(0, listOf(7), PaymentOutcome.SUCCESS),
            BookingRequestDto(12, emptyList(), PaymentOutcome.SUCCESS),
            BookingRequestDto(12, listOf(7, 7), PaymentOutcome.SUCCESS),
            BookingRequestDto(12, listOf(0), PaymentOutcome.SUCCESS),
        )
        invalidRequests.forEach { request ->
            try {
                repository.create(request)
                throw AssertionError("Expected local request validation to fail")
            } catch (_: IllegalArgumentException) {
                assertEquals(0, creates.get())
            }
        }
    }
}
