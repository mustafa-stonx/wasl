package com.stonx.wasl.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp

val Green = Color(0xFF0E7A5F)
val Bright = Color(0xFF35C48F)
val Red = Color(0xFFD9483B)
val Night = Color(0xFF0C1F19)
val NightHigh = Color(0xFF1A4537)

private val light = lightColorScheme(
    primary = Green, onPrimary = Color.White, primaryContainer = Color(0xFFD9EEE3), onPrimaryContainer = Color(0xFF07402F),
    secondaryContainer = Color(0xFFD9EEE3), onSecondaryContainer = Color(0xFF07402F),
    background = Color(0xFFF5F7F3), onBackground = Color(0xFF13231D), surface = Color(0xFFF5F7F3), onSurface = Color(0xFF13231D),
    surfaceVariant = Color.White, onSurfaceVariant = Color(0xFF55675F), error = Red,
    surfaceContainerHigh = Color.White, surfaceContainerLow = Color.White,
)
private val dark = darkColorScheme(
    primary = Bright, onPrimary = Color(0xFF04261B), primaryContainer = Color(0xFF17473A), onPrimaryContainer = Color(0xFFC9F0DD),
    secondaryContainer = Color(0xFF17473A), onSecondaryContainer = Color(0xFFC9F0DD),
    background = Color(0xFF0D1613), onBackground = Color(0xFFE6EEE9), surface = Color(0xFF0D1613), onSurface = Color(0xFFE6EEE9),
    surfaceVariant = Color(0xFF17231E), onSurfaceVariant = Color(0xFF9DB0A7), error = Color(0xFFFF8A7D),
    surfaceContainerHigh = Color(0xFF17231E), surfaceContainerLow = Color(0xFF17231E),
)

@Composable
fun WaslTheme(content: @Composable () -> Unit) = MaterialTheme(if (isSystemInDarkTheme()) dark else light) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl, content = content)
}

private val faces = listOf(0xFF0E7A5F, 0xFFB4552D, 0xFF3B6BA5, 0xFF8A4F7D, 0xFF8A6D1B, 0xFF4C6B2F).map { Color(it) }

@Composable
fun Face(id: String, name: String, size: Dp) = Box(
    Modifier.size(size).background(faces[Math.floorMod(id.hashCode(), faces.size)], CircleShape), Alignment.Center,
) { Text(name.take(1), color = Color.White, fontSize = (size.value * 0.42f).sp, fontWeight = FontWeight.Bold) }
