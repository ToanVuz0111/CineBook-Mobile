package com.cinebook.mobile.ui.auth

import com.cinebook.mobile.data.model.ApiErrorDto
import com.cinebook.mobile.data.remote.*
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class AuthFormsTest {
    @Test fun loginEnforcesTrimmedUsernameAndUtf8PasswordLimits() {
        assertEquals(setOf("username", "password"), loginErrors(" ", "  ").keys)
        assertTrue(loginErrors("a".repeat(64), "猫".repeat(24)).isEmpty())
        assertEquals(setOf("username", "password"), loginErrors("a".repeat(65), "猫".repeat(25)).keys)
    }

    @Test fun registrationValidatesOptionalEmailFullNameAndConfirmation() {
        fun errors(name: String, email: String?, confirmation: String = "猫") =
            registrationErrors(RegisterRequest("guest", "猫", name, email), confirmation)
        assertTrue(errors("x".repeat(120), null).isEmpty())
        assertTrue(errors("Guest", "guest+cinema@example.com").isEmpty())
        assertEquals(setOf("fullName", "email", "confirmation"), errors(" ", "@example.com", "x").keys)
        assertTrue(errors("x".repeat(121), null).containsKey("fullName"))
        assertTrue(errors("Guest", "a".repeat(250) + "@a.com").containsKey("email"))
    }

    @Test fun submittingOncePublishesLoadingThenCompletion() = runBlocking {
        val submission = FormSubmission()
        val gate = CompletableDeferred<Unit>()
        var calls = 0
        val first = launch(start = CoroutineStart.UNDISPATCHED) {
            submission.submit(emptyMap()) { calls++; gate.await() }
        }
        assertTrue(submission.state.value.loading)
        submission.submit(emptyMap()) { calls++ }
        gate.complete(Unit)
        first.join()
        assertEquals(1, calls)
        assertEquals(FormState(complete = true), submission.state.value)
    }

    @Test fun rejectedInputsAndServerErrorsStayOnForm() = runBlocking {
        val form = FormSubmission()
        form.submit(mapOf("username" to "Required")) { fail() }
        assertEquals("Required", form.state.value.fields["username"])
        suspend fun reject(code: String, status: Int, fields: Map<String, String>? = null) {
            form.submit(emptyMap()) { throw NetworkFailure(NetworkError.Http(status, ApiErrorDto(code, "ignored", fields))) }
        }
        reject("INVALID_CREDENTIALS", 401)
        assertEquals("Incorrect username or password.", form.state.value.message)
        reject("USERNAME_ALREADY_EXISTS", 409)
        assertNotNull(form.state.value.fields["username"])
        reject("VALIDATION_ERROR", 400, mapOf("email" to "Invalid value"))
        assertNotNull(form.state.value.fields["email"])
        assertFalse(form.state.value.loading)
        assertFalse(form.state.value.complete)
    }
}
