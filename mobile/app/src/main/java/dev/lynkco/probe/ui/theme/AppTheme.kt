package dev.lynkco.probe.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Mint = Color(0xFF7CF3C8)
val Ink = Color(0xFF0B1317)
val Muted = Color(0xFFB4C2C7)

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = darkColorScheme(primary = Mint, background = Ink), content = content)
}
