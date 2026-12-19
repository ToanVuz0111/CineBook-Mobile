package com.cinebook.mobile.ui.auth

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import com.cinebook.mobile.ui.components.*
import com.cinebook.mobile.ui.theme.CinemaSpacing

@Composable
fun LoginScreen(state: FormState, registered: Boolean, submit: (String, String) -> Unit, onRegister: () -> Unit) {
    var username by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    AuthForm {
        if (registered) Text("Account created. Sign in to continue.", color = MaterialTheme.colorScheme.primary)
        CineBookFormField("Username", username, { username = it }, Modifier.fillMaxWidth(),
            error = state.fields["username"], enabled = !state.loading)
        CineBookFormField("Password", password, { password = it }, Modifier.fillMaxWidth(),
            secret = true, error = state.fields["password"], enabled = !state.loading)
        state.message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        PrimaryButton(if (state.loading) "Signing in…" else "Sign in", { submit(username, password) },
            Modifier.fillMaxWidth(), enabled = !state.loading)
        TextButton(onClick = onRegister, enabled = !state.loading) { Text("Register") }
    }
}

@Composable
fun RegisterScreen(state: FormState, submit: (String, String, String, String, String) -> Unit) {
    var fullName by rememberSaveable { mutableStateOf("") }
    var username by rememberSaveable { mutableStateOf("") }
    var email by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    AuthForm {
        CineBookFormField("Full name", fullName, { fullName = it }, Modifier.fillMaxWidth(),
            error = state.fields["fullName"], enabled = !state.loading)
        CineBookFormField("Username", username, { username = it }, Modifier.fillMaxWidth(),
            error = state.fields["username"], enabled = !state.loading)
        CineBookFormField("Email (optional)", email, { email = it }, Modifier.fillMaxWidth(),
            error = state.fields["email"], enabled = !state.loading)
        CineBookFormField("Password", password, { password = it }, Modifier.fillMaxWidth(),
            secret = true, error = state.fields["password"], enabled = !state.loading)
        CineBookFormField("Confirm password", confirmation, { confirmation = it }, Modifier.fillMaxWidth(),
            secret = true, error = state.fields["confirmation"], enabled = !state.loading)
        state.message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        PrimaryButton(if (state.loading) "Creating account…" else "Create account",
            { submit(fullName, username, email, password, confirmation) }, Modifier.fillMaxWidth(),
            enabled = !state.loading && !state.complete)
    }
}

@Composable
private fun AuthForm(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(CinemaSpacing.screen),
        verticalArrangement = Arrangement.spacedBy(CinemaSpacing.group), content = content)
}
