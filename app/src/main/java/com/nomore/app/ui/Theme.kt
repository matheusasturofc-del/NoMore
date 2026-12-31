package com.nomore.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Colors = darkColorScheme(
    primary = Color(0xFF7DE2B4),
    onPrimary = Color(0xFF06281B),
    primaryContainer = Color(0xFF12372A),
    onPrimaryContainer = Color(0xFFBFF3DB),
    secondaryContainer = Color(0xFF24313A),
    onSecondaryContainer = Color(0xFFDCE5EA),
    background = Color(0xFF0F1419),
    onBackground = Color(0xFFE6EBEF),
    surface = Color(0xFF0F1419),
    onSurface = Color(0xFFE6EBEF),
    onSurfaceVariant = Color(0xFFA9B5BE),
    surfaceContainer = Color(0xFF192128),
    surfaceContainerHigh = Color(0xFF1F2931),
    error = Color(0xFFFFB4A6),
    onError = Color(0xFF561E12),
    errorContainer = Color(0xFF4A2019),
    onErrorContainer = Color(0xFFFFDAD3),
)

@Composable
fun NoMoreTheme(content: @Composable () -> Unit) = MaterialTheme(colorScheme = Colors, content = content)
