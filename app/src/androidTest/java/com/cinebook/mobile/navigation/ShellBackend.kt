package com.cinebook.mobile.navigation

import java.io.Closeable
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/** Loopback only. Both the normal response and the ambiguous response record one sale. */
internal class ShellBackend : Closeable {
    private val socket = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
    val url = "http://127.0.0.1:${socket.localPort}/api/"
    val sales = AtomicInteger()
    val inventories = AtomicInteger()
    val cancellations = AtomicInteger()
    val releaseCancel = CountDownLatch(1)
    val releaseSale = CountDownLatch(1)
    val releaseHistory = CountDownLatch(1)
    @Volatile var ambiguous = false
    @Volatile var ambiguousCancel = false
    @Volatile var listedShowtime = 9
    @Volatile var expired = false
    @Volatile var customer = 1
    private var owner = 0
    private var cancelled = false
    val tomorrow = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(1)
    private fun movie(id: Int, title: String) =
        """{"movieId":$id,"title":"$title","durationMinutes":90,"releaseDate":null,"genres":[],"status":"ACTIVE"}"""
    private val tickets = """[{"ticketId":43,"seatCode":"A01","price":75000}]"""
    private val worker = thread(name = "shell-test-api", isDaemon = true) {
        while (!socket.isClosed) {
            try {
                socket.accept().use(::serve)
            } catch (e: IOException) {
                if (!socket.isClosed) throw e
            }
        }
    }

    private fun page(items: String, count: Int) =
        """{"items":[$items],"page":0,"size":20,"totalElements":$count,"totalPages":${if (count == 0) 0 else 1}}"""

    private fun serve(connection: Socket) {
        val reader = connection.getInputStream().bufferedReader(Charsets.US_ASCII)
        val line = reader.readLine() ?: return
        val path = line.split(' ')[1].substringBefore('?').removePrefix("/api/")
        var length = 0
        while (true) {
            val header = reader.readLine() ?: return
            if (header.isEmpty()) break
            if (header.startsWith("Content-Length:", ignoreCase = true)) length = header.substringAfter(':').trim().toInt()
        }
        val payload = buildString { repeat(length) { append(reader.read().toChar()) } }
        val bookingStatus = if (cancelled) "CANCELLED" else "CONFIRMED"
        val summary = """{"bookingId":42,"showtimeId":9,"movieTitle":"Shell movie","startTime":"${tomorrow}T19:00:00+07:00","bookedUtc":"${Instant.now()}","status":"$bookingStatus","totalAmount":75000}"""
        var status = 200
        val body = when (path) {
            "movies" -> page(listOf(movie(4, "Shell movie"), movie(0, "Invalid movie")).joinToString(), 2)
            "movies/4" -> movie(4, "Shell movie")
            "showtimes" -> if ("movieId=4" in line) """[{"showtimeId":$listedShowtime,"movieId":4,"roomId":1,"startTime":"${tomorrow}T19:00:00+07:00","endTime":"${tomorrow}T20:30:00+07:00","standardPrice":75000,"vipPrice":110000,"status":"SCHEDULED"}]""" else "[]"
            "showtimes/9/seats", "showtimes/15/seats" -> {
                inventories.incrementAndGet()
                val showtime = path.split('/')[1].toInt()
                val available = showtime != 9 || owner == 0 || cancelled
                """{"showtimeId":$showtime,"seats":[{"seatId":7,"seatCode":"A01","seatType":"STANDARD","price":75000,"available":$available},{"seatId":8,"seatCode":"A02","seatType":"VIP","price":110000,"available":false}]}"""
            }
            "auth/csrf" -> """{"headerName":"X-CSRF-TOKEN","token":"fixture"}"""
            "auth/login", "auth/me" -> """{"userId":$customer,"username":"Customer$customer","roles":["CUSTOMER"]}"""
            "auth/logout" -> { status = 204; "" }
            "bookings" -> run {
                sales.incrementAndGet()
                val request = org.json.JSONObject(payload)
                if (request.getInt("showtimeId") != 9 || request.getJSONArray("seatIds").toString() != "[7]") {
                    status = 400
                    return@run "{}"
                }
                owner = customer
                releaseSale.await(8, TimeUnit.SECONDS)
                status = if (ambiguous) 503 else 201
                if (ambiguous) """{"code":"SERVICE_UNAVAILABLE","message":"Unavailable"}"""
                else """{"bookingId":42,"showtimeId":9,"status":"CONFIRMED","totalAmount":75000,"tickets":$tickets}"""
            }
            "bookings/me" -> when {
                expired -> {
                    status = 401
                    """{"code":"AUTHENTICATION_REQUIRED","message":"Sign in"}"""
                }
                owner == customer -> {
                    if (ambiguous) releaseHistory.await(8, TimeUnit.SECONDS)
                    page(summary, 1)
                }
                else -> page("", 0)
            }
            "bookings/42" -> {
                val types = if (cancelled) listOf("PAYMENT", "REFUND") else listOf("PAYMENT")
                val payments = types.joinToString(prefix = "[", postfix = "]") {
                    """{"paymentType":"$it","paymentStatus":"SUCCESS","amount":75000,"transactionUtc":"${Instant.now()}"}"""
                }
                """{"booking":$summary,"tickets":$tickets,"payments":$payments}"""
            }
            "bookings/42/cancel" -> {
                cancellations.incrementAndGet()
                releaseCancel.await(20, TimeUnit.SECONDS)
                cancelled = true
                if (ambiguousCancel) {
                    status = 503
                    """{"code":"SERVICE_UNAVAILABLE","message":"Unavailable"}"""
                } else """{"bookingId":42,"status":"CANCELLED","refundAmount":75000}"""
            }
            else -> { status = 404; "{}" }
        }
        val bytes = body.toByteArray()
        connection.getOutputStream().apply {
            write("HTTP/1.1 $status Fixture\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray())
            write(bytes)
            flush()
        }
    }

    override fun close() {
        releaseSale.countDown()
        releaseHistory.countDown()
        releaseCancel.countDown()
        socket.close()
        worker.join(2000)
    }
}
