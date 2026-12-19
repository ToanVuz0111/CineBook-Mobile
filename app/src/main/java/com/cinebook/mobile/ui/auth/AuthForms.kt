package com.cinebook.mobile.ui.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cinebook.mobile.data.remote.*
import com.cinebook.mobile.data.repository.AuthRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal fun loginErrors(username: String, password: String) = buildMap {
    when {
        username.isBlank() -> put("username", "Enter your username.")
        username.trim().length > 64 -> put("username", "Use at most 64 characters.")
    }
    when {
        password.isBlank() -> put("password", "Enter your password.")
        password.toByteArray(Charsets.UTF_8).size > 72 -> put("password", "Use at most 72 UTF-8 bytes.")
    }
}

private val emailAtom = """[\p{L}\p{N}!#$%&'*+/=?^_`{|}~-]+"""
private val domainLabel = """[\p{L}\p{N}](?:[\p{L}\p{N}-]{0,61}[\p{L}\p{N}])?"""
private val emailAddress = Regex("""$emailAtom(?:\.$emailAtom)*@$domainLabel(?:\.$domainLabel)*""")

internal fun registrationErrors(request: RegisterRequest, confirmation: String) = buildMap {
    putAll(loginErrors(request.username, request.password))
    when {
        request.fullName.isBlank() -> put("fullName", "Enter your full name.")
        request.fullName.length > 120 -> put("fullName", "Use at most 120 characters.")
    }
    val email = request.email
    if (email != null && (email.length > 254 || !emailAddress.matches(email)))
        put("email", "Enter a valid email address of at most 254 characters.")
    if (request.password != confirmation) put("confirmation", "Passwords do not match.")
}

data class FormState(
    val loading: Boolean = false,
    val fields: Map<String, String> = emptyMap(),
    val message: String? = null,
    val complete: Boolean = false,
)

internal fun NetworkError.userMessage(): String = when (this) {
    NetworkError.Timeout -> "The server took too long to respond."
    NetworkError.Connection -> "Could not reach CineBook. Check your connection."
    NetworkError.InvalidResponse -> "CineBook returned an unexpected response."
    NetworkError.Unconfigured -> "The server address is missing."
    is NetworkError.Http -> when (body?.code) {
        "INVALID_CREDENTIALS" -> "Incorrect username or password."
        "USERNAME_ALREADY_EXISTS" -> "That username is already in use."
        "AUTHENTICATION_REQUIRED" -> "Your session has ended. Sign in again."
        "VALIDATION_ERROR" -> "Check your entries and try again."
        else -> when (status) {
            403 -> "The server denied this request."
            503 -> "CineBook is temporarily unavailable."
            else -> "CineBook could not complete the request (HTTP $status)."
        }
    }
}

// Submission state is scoped to one destination. It contains no credentials.
internal class FormSubmission {
    private val mutable = MutableStateFlow(FormState())
    val state = mutable.asStateFlow()

    suspend fun submit(fields: Map<String, String>, action: suspend () -> Unit) {
        val previous = mutable.value
        if (previous.loading || previous.complete) return
        if (fields.isNotEmpty()) {
            mutable.value = FormState(fields = fields)
            return
        }
        if (!mutable.compareAndSet(previous, FormState(loading = true))) return
        try {
            action()
            mutable.value = FormState(complete = true)
        } catch (failure: NetworkFailure) {
            val error = failure.error
            val http = error as? NetworkError.Http
            val fieldErrors = if (http?.body?.code == "USERNAME_ALREADY_EXISTS")
                mapOf("username" to error.userMessage()) else http?.body?.fieldErrors.orEmpty()
            mutable.value = FormState(fields = fieldErrors, message = error.userMessage())
        } catch (failure: WebOnlyAccount) {
            val message = if (failure.logoutConfirmed) "This account uses CineBook on the web."
                else "Use CineBook on the web. Mobile access was cleared; server sign-out could not be confirmed."
            mutable.value = FormState(message = message)
        } finally {
            if (mutable.value.loading) mutable.value = FormState()
        }
    }
}

class LoginViewModel(private val auth: AuthRepository) : ViewModel() {
    private val submission = FormSubmission()
    val state = submission.state
    fun login(username: String, password: String) = viewModelScope.launch {
        submission.submit(loginErrors(username, password)) { auth.login(LoginRequest(username.trim(), password)) }
    }
}

class RegisterViewModel(private val auth: AuthRepository) : ViewModel() {
    private val submission = FormSubmission()
    val state = submission.state
    fun register(fullName: String, username: String, email: String, password: String, confirmation: String) =
        viewModelScope.launch {
            val request = RegisterRequest(username.trim(), password, fullName.trim(), email.trim().ifEmpty { null })
            submission.submit(registrationErrors(request, confirmation)) { auth.register(request) }
        }
}
