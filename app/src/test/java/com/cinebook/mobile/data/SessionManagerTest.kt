package com.cinebook.mobile.data

import com.cinebook.mobile.data.remote.*
import com.cinebook.mobile.di.AppContainer
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.*
import okhttp3.Cookie
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import retrofit2.Call
import retrofit2.http.POST

interface TestWrites {
    @POST("action") fun action(): Call<HealthDto>
}

class SessionManagerTest {
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    private lateinit var session: SessionManager
    private val tokens = AtomicInteger()
    private val writes = AtomicInteger()
    private val identity = """{"userId":1,"username":"fixture","roles":["CUSTOMER"]}"""
    private val ok = """{"application":"fixture","status":"UP"}"""
    private fun HttpExchange.reply(status: Int, json: String) {
        val bytes = json.toByteArray()
        sendResponseHeaders(status, bytes.size.toLong())
        responseBody.use { it.write(bytes) }
    }

    @Before fun start() {
        server.createContext("/auth/csrf") { ex ->
            val sequence = tokens.incrementAndGet()
            if (ex.requestHeaders.getFirst("Cookie") == null)
                ex.responseHeaders.add("Set-Cookie", "JSESSIONID=anon; Path=/; HttpOnly")
            ex.reply(200, """{"headerName":"X-Fixture","token":"t$sequence"}""")
        }
        server.createContext("/auth/login") { ex ->
            if (ex.requestHeaders.getFirst("Cookie") == "JSESSIONID=anon" &&
                ex.requestHeaders.getFirst("X-Fixture") == "t1") {
                ex.responseHeaders.add("Set-Cookie", "JSESSIONID=rotated; Path=/; HttpOnly")
                ex.reply(200, identity)
            } else ex.reply(401, """{"code":"INVALID_CREDENTIALS","message":"invalid"}""")
        }
        server.start()
        session = SessionManager(ApiClient("http://127.0.0.1:${server.address.port}/", AppContainer.createMoshi()))
    }
    @After fun stop() { server.stop(0) }

    @Test fun webOnlyLoginEndsSessionAndForgetsCookieEvenIfLogoutFails() = runBlocking {
        server.removeContext("/auth/login")
        val logouts = AtomicInteger()
        for ((role, status) in listOf("STAFF" to 204, "ADMIN" to 503)) {
            server.createContext("/auth/login") { ex ->
                ex.responseHeaders.add("Set-Cookie", "JSESSIONID=web; Path=/")
                ex.reply(200, identity.replace("CUSTOMER", role))
            }
            server.createContext("/auth/logout") { ex ->
                if (ex.requestHeaders.getFirst("Cookie") == "JSESSIONID=web" &&
                    ex.requestHeaders.getFirst("X-Fixture") == "t${tokens.get()}") logouts.incrementAndGet()
                if (status == 204) { ex.sendResponseHeaders(204, -1); ex.close() } else ex.reply(status, "{}")
            }
            try { session.login(LoginRequest("fixture", "fixture")); fail() } catch (failure: WebOnlyAccount) {
                assertEquals(status == 204, failure.logoutConfirmed)
            }
            assertNull(session.identity.value)
            server.createContext("/health") { ex ->
                if (ex.requestHeaders.getFirst("Cookie") == null) ex.reply(200, ok) else ex.reply(403, "{}")
            }
            assertEquals("UP", session.health().status)
            server.removeContext("/health")
            server.removeContext("/auth/login")
            server.removeContext("/auth/logout")
        }
        assertEquals(2, logouts.get())
        assertEquals(4, tokens.get())
    }

    @Test fun ambiguousLogoutIsNotReplayedAndMeCanConfirmExpiry() = runBlocking {
        session.login(LoginRequest("fixture", "fixture"))
        server.createContext("/auth/logout") { writes.incrementAndGet(); it.close() }
        failure { session.logout() }
        assertEquals(1, writes.get())
        assertNotNull(session.identity.value)
        server.createContext("/auth/me") { it.reply(401, """{"code":"AUTHENTICATION_REQUIRED","message":"expired"}""") }
        failure { session.me() }
        assertNull(session.identity.value)
    }

    @Test fun incompleteLoginResponseDiscardsRotatedCookie() = runBlocking {
        server.removeContext("/auth/login")
        server.createContext("/auth/login") {
            it.responseHeaders.add("Set-Cookie", "JSESSIONID=unknown; Path=/")
            it.reply(200, "{}")
        }
        assertEquals(NetworkError.InvalidResponse, failure { session.login(LoginRequest("fixture", "fixture")) })
        assertNull(session.identity.value)
        server.createContext("/health") {
            if (it.requestHeaders.getFirst("Cookie") == null) it.reply(200, ok) else it.reply(403, "{}")
        }
        assertEquals("UP", session.health().status)
    }

    @Test fun registrationUsesAnonymousCsrfAndDoesNotSignIn() = runBlocking {
        server.createContext("/auth/register") { ex ->
            if (ex.requestHeaders.getFirst("Cookie") == "JSESSIONID=anon" &&
                ex.requestHeaders.getFirst("X-Fixture") == "t1") {
                ex.reply(201, """{"userId":2,"username":"guest","fullName":"Guest","roles":["CUSTOMER"]}""")
            } else ex.reply(403, "{}")
        }
        val registered = session.register(RegisterRequest("guest", "fixture", "Guest", null))
        assertEquals("Guest", registered.fullName)
        assertNull(session.identity.value)
    }

    @Test fun rotatesRefreshesAndClearsAfterEmptyLogout() = runBlocking {
        server.createContext("/auth/logout") { ex ->
            if (ex.requestHeaders.getFirst("Cookie") == "JSESSIONID=rotated" &&
                ex.requestHeaders.getFirst("X-Fixture") == "t2") {
                ex.sendResponseHeaders(204, -1)
                ex.close()
            } else ex.reply(403, "{}")
        }
        server.createContext("/action") { ex ->
            if (ex.requestHeaders.getFirst("Cookie") == "JSESSIONID=anon" &&
                ex.requestHeaders.getFirst("X-Fixture") == "t3") ex.reply(200, ok)
            else ex.reply(403, "{}")
        }
        session.login(LoginRequest("fixture", "fixture"))
        assertEquals(1, session.identity.value?.userId)
        session.logout()
        assertNull(session.identity.value)
        coroutineScope { List(5) { async { session.write { service(TestWrites::class.java).action() } } }.awaitAll() }
        assertEquals(3, tokens.get())
    }

    @Test fun noReplayOnDisconnectRedirectOrImmediateServiceRetry() = runBlocking {
        for (status in listOf(503, 307, 0)) {
            server.createContext("/action") { ex ->
                writes.incrementAndGet()
                when (status) {
                    503 -> ex.responseHeaders.add("Retry-After", "0")
                    307 -> ex.responseHeaders.add("Location", "/action")
                }
                if (status == 0) ex.close() else ex.reply(status, "{}")
            }
            val before = writes.get()
            val failure = failure { session.write { service(TestWrites::class.java).action() } }
            if (status != 0) assertEquals(status, (failure as NetworkError.Http).status)
            assertEquals(before + 1, writes.get())
            server.removeContext("/action")
        }
    }

    @Test fun distinguishesCredentialErrorsAuthorizationAndExpiration() = runBlocking {
        session.login(LoginRequest("fixture", "fixture"))
        failure { session.login(LoginRequest("fixture", "fixture")) }
        assertNotNull(session.identity.value)
        server.createContext("/action") { it.reply(403, """{"code":"ACCESS_DENIED","message":"denied"}""") }
        server.createContext("/auth/me") { it.reply(200, identity) }
        failure { session.write { service(TestWrites::class.java).action() } }
        assertNotNull(session.identity.value)
        server.removeContext("/auth/me")
        server.createContext("/auth/me") { it.reply(401, """{"code":"AUTHENTICATION_REQUIRED","message":"expired"}""") }
        failure { session.me() }
        assertNull(session.identity.value)
    }

    @Test fun mapsHttpCodesAndRejectsMalformedSuccess() = runBlocking {
        for (status in listOf(400, 401, 403, 404, 409, 500, 503)) {
            server.createContext("/health") { it.reply(status, """{"code":"FIXTURE_ERROR","message":"private details"}""") }
            val error = failure { session.health() } as NetworkError.Http
            assertEquals(status, error.status)
            assertEquals("FIXTURE_ERROR", error.body?.code)
            assertFalse(error.toString().contains("private details"))
            server.removeContext("/health")
        }
        server.createContext("/health") { it.reply(200, "{}") }
        assertEquals(NetworkError.InvalidResponse, failure { session.health() })
    }

    @Test fun cookiesRespectScopePathReplacementAndExpiry() {
        val url = "https://example.test/api/".toHttpUrl()
        val jar = SessionCookieJar(url)
        fun save(value: String) = jar.saveFromResponse(url, listOf(Cookie.parse(url, value)!!))
        save("session=old; Path=/api; Secure")
        save("session=new; Path=/api; Secure")
        assertEquals("new", jar.loadForRequest(url).single().value)
        assertTrue(jar.loadForRequest(url.resolve("/other")!!).isEmpty())
        assertTrue(jar.loadForRequest(url.newBuilder().port(9999).build()).isEmpty())
        save("session=expired; Max-Age=0; Path=/api; Secure")
        assertTrue(jar.loadForRequest(url).isEmpty())
    }

    private suspend fun failure(action: suspend () -> Any?): NetworkError {
        try { action() } catch (e: NetworkFailure) { return e.error }
        throw AssertionError("Expected a network failure")
    }
}
