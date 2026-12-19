package com.cinebook.mobile.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import com.cinebook.mobile.data.local.ThemeMode

object CinemaSpacing {
    val small = 8.dp
    val group = 16.dp
    val screen = 24.dp
    val touch = 48.dp
}
private val cinemaShapes = Shapes(small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(16.dp), large = RoundedCornerShape(24.dp))

@Composable
fun CineBookTheme(mode: ThemeMode = ThemeMode.Dark, content: @Composable () -> Unit) {
    val dark = mode == ThemeMode.Dark || (mode == ThemeMode.System && isSystemInDarkTheme())
    MaterialTheme(colorScheme = if (dark) CinemaDark else CinemaLight,
        shapes = cinemaShapes, typography = Typography, content = content)
}
