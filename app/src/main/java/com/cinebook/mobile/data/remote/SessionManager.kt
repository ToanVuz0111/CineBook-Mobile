package com.cinebook.mobile.data.remote

import com.cinebook.mobile.data.model.IdentityDto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import retrofit2.Call

class SessionManager(private val client: ApiClient) {
    private val auth by lazy { client.service(AuthApi::class.java) }
    private val mutableIdentity = MutableStateFlow<IdentityDto?>(null)
    val identity = mutableIdentity.asStateFlow()
    private val mutex = Mutex()

    // Cookie receipt, decoding and identity/token changes finish together, even when
    // the calling screen disappears during an in-flight write.
    private suspend fun <T> transaction(block: () -> T): T = withContext(Dispatchers.IO) {
        mutex.withLock {
            try { block() } catch (failure: NetworkFailure) {
                val http = failure.error as? NetworkError.Http
                if (http?.status == 401 && http.body?.code == "AUTHENTICATION_REQUIRED") clear()
                throw failure
            }
        }
    }

    private fun clear() {
        client.cookies.clear()
        client.csrf = null
        mutableIdentity.value = null
    }

    private fun <T> protectedWrite(block: () -> T): T {
        if (client.csrf == null) {
            val fresh = client.body(auth.csrf())
            if (!fresh.headerName.matches(Regex("[A-Za-z0-9_-]+")) || fresh.token.isEmpty() ||
                fresh.token.any { it.code !in 33..126 }) throw NetworkFailure(NetworkError.InvalidResponse)
            client.csrf = fresh
        }
        try { return block() } catch (failure: NetworkFailure) {
            client.csrf = null
            if ((failure.error as? NetworkError.Http)?.status == 403 && identity.value != null) {
                try { acceptCustomer(client.body(auth.me())) } catch (probe: NetworkFailure) {
                    val error = probe.error as? NetworkError.Http
                    if (error?.status == 401 && error.body?.code == "AUTHENTICATION_REQUIRED") clear()
                    // Preserve the original write failure; the probe never repeats it.
                }
            }
            throw failure
        }
    }

    suspend fun <T> read(call: ApiClient.() -> Call<T>): T = transaction {
        val request = client.call()
        require(request.request().method == "GET")
        client.body(request)
    }

    suspend fun <T> write(call: ApiClient.() -> Call<T>): T = transaction {
        protectedWrite { client.body(client.call()) }
    }

    suspend fun health() = read { service(HealthApi::class.java).health() }
    suspend fun register(request: RegisterRequest) = write { auth.register(request) }
    suspend fun login(request: LoginRequest) = transaction {
        val actor = try {
            protectedWrite { client.body(auth.login(request)) }
        } catch (failure: NetworkFailure) {
            // An incomplete response may already have rotated the server session.
            if (failure.error !is NetworkError.Http || failure.error.status >= 500) clear()
            throw failure
        }
        client.csrf = null
        acceptCustomer(actor)
    }

    private fun acceptCustomer(actor: IdentityDto): IdentityDto {
        if ("CUSTOMER" !in actor.roles) {
            // Never publish the web identity. Detach the previous identity before
            // cleanup so a denied logout cannot trigger another identity probe.
            mutableIdentity.value = null
            try {
                protectedWrite { client.execute(auth.logout()) }
            } catch (failure: NetworkFailure) {
                throw WebOnlyAccount(logoutConfirmed = false)
            } finally {
                clear()
            }
            throw WebOnlyAccount(logoutConfirmed = true)
        }
        mutableIdentity.value = actor
        return actor
    }
    suspend fun me() = transaction { acceptCustomer(client.body(auth.me())) }
    suspend fun logout() = transaction {
        protectedWrite { client.execute(auth.logout()) }
        clear()
    }
}

class WebOnlyAccount(val logoutConfirmed: Boolean) : Exception("Web-only account")
