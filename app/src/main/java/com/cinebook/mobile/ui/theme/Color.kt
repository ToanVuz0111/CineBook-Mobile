package com.cinebook.mobile.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

internal val CinemaDark = darkColorScheme(
    primary = Color(0xFFA78BFA), onPrimary = Color(0xFF21133D),
    primaryContainer = Color(0xFF46366D), onPrimaryContainer = Color(0xFFF3EBFF),
    secondary = Color(0xFFE4BCA8), secondaryContainer = Color(0xFF483B55),
    onSecondaryContainer = Color(0xFFF7E8FF),
    background = Color(0xFF111118), onBackground = Color(0xFFF5F5F7),
    surface = Color(0xFF21212D), onSurface = Color(0xFFF5F5F7),
    surfaceContainer = Color(0xFF242330), onSurfaceVariant = Color(0xFFCDC7D9)
)
internal val CinemaLight = lightColorScheme(
    primary = Color(0xFF604397), onPrimary = Color.White,
    primaryContainer = Color(0xFFECDDFF), onPrimaryContainer = Color(0xFF291047),
    secondary = Color(0xFF76503F), secondaryContainer = Color(0xFFEADFF3),
    onSecondaryContainer = Color(0xFF32263E),
    background = Color(0xFFFBF8FF), onBackground = Color(0xFF201C29),
    surface = Color(0xFFFFFBFF), onSurface = Color(0xFF201C29),
    surfaceContainer = Color(0xFFF2ECF5), onSurfaceVariant = Color(0xFF51495C)
)
