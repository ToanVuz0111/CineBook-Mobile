package com.cinebook.mobile.ui.profile

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import com.cinebook.mobile.data.local.ThemeMode
import com.cinebook.mobile.data.model.IdentityDto
import com.cinebook.mobile.ui.components.*
import com.cinebook.mobile.ui.theme.CinemaSpacing

@Composable
fun ProfileScreen(state: ProfileState, identity: IdentityDto?, mode: ThemeMode, onTheme: (ThemeMode) -> Unit,
                  onRetry: () -> Unit, onLogout: () -> Unit) {
    var confirm by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(CinemaSpacing.screen),
        verticalArrangement = Arrangement.spacedBy(CinemaSpacing.group)) {
        when {
            state.loading -> LoadingContent("Checking your session…")
            state.error != null -> ErrorContent(state.error, onRetry)
            identity != null -> {
                Text(identity.username, style = MaterialTheme.typography.headlineMedium)
                Text("User ID · ${identity.userId}")
                Text("Role · ${identity.roles.joinToString()}")
                HorizontalDivider()
                Text("Appearance", style = MaterialTheme.typography.titleLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(CinemaSpacing.small)) {
                    ThemeMode.entries.forEach { choice ->
                        FilterChip(selected = choice == mode, onClick = { onTheme(choice) }, label = { Text(choice.name) })
                    }
                }
            }
        }
        if (!state.loading && identity != null) {
            OutlinedButton(onClick = { confirm = true }) { Text("Sign out") }
        }
    }
    if (confirm) ConfirmDialog("Sign out of CineBook?", "Your tickets will be available when you sign in again.",
        "Sign out", onConfirm = { confirm = false; onLogout() }, onDismiss = { confirm = false })
}
