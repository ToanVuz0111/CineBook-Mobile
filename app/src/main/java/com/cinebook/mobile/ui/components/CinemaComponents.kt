package com.cinebook.mobile.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import com.cinebook.mobile.ui.theme.CinemaSpacing

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CineBookTopAppBar(title: String, onBack: (() -> Unit)? = null, backEnabled: Boolean = true,
                      actions: @Composable RowScope.() -> Unit = {}) {
    TopAppBar(title = { Text(title) }, navigationIcon = {
        if (onBack != null) TextButton(onClick = onBack, enabled = backEnabled) { Text("Back") }
    }, actions = actions)
}

@Composable
fun PrimaryButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Button(onClick = onClick, enabled = enabled, modifier = modifier.heightIn(min = CinemaSpacing.touch)) { Text(label) }
}

@Composable
fun LoadingContent(label: String) {
    Column(verticalArrangement = Arrangement.spacedBy(CinemaSpacing.small)) {
        CircularProgressIndicator()
        Text(label)
    }
}

@Composable
fun ErrorContent(message: String, onRetry: () -> Unit) {
    Column { Text(message, color = MaterialTheme.colorScheme.error); TextButton(onClick = onRetry) { Text("Retry") } }
}

@Composable
fun EmptyContent(title: String, detail: String) {
    Column(verticalArrangement = Arrangement.spacedBy(CinemaSpacing.small)) {
        Text(title, style = MaterialTheme.typography.headlineMedium)
        Text(detail, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun ConfirmDialog(title: String, message: String, confirmLabel: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, title = { Text(title) }, text = { Text(message) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(confirmLabel) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}

@Composable
fun CineBookFormField(label: String, value: String, onChange: (String) -> Unit,
                      modifier: Modifier = Modifier, secret: Boolean = false, error: String? = null,
                      enabled: Boolean = true) {
    var visible by remember { mutableStateOf(false) }
    OutlinedTextField(value, onChange, modifier = modifier, singleLine = true, label = { Text(label) },
        isError = error != null, supportingText = error?.let { { Text(it) } },
        keyboardOptions = KeyboardOptions(keyboardType = if (secret) KeyboardType.Password else KeyboardType.Text),
        enabled = enabled,
        trailingIcon = if (secret) ({
            TextButton(onClick = { visible = !visible }) { Text(if (visible) "Hide" else "Show") }
        }) else null,
        visualTransformation = if (secret && !visible) PasswordVisualTransformation() else VisualTransformation.None)
}
