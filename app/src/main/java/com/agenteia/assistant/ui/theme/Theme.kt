package com.agenteia.assistant.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val BgDeep = Color(0xFF06070D)
val BgSurface = Color(0xFF0D101D)
val BgCard = Color(0xFF13182B)
val AccentCyan = Color(0xFF00F0FF)
val AccentViolet = Color(0xFFFF2A85)
val AccentEmerald = Color(0xFF00FF9C)
val AccentAmber = Color(0xFFFCEE0A)
val AccentRose = Color(0xFFFF1E56)
val TextPrimary = Color(0xFFF4F7FF)
val TextSecondary = Color(0xFF8C9BB8)
val DividerSubtle = Color(0xFF232C4A)

private val CapriCyberpunkScheme = darkColorScheme(
    primary = AccentCyan,
    onPrimary = Color(0xFF040912),
    secondary = AccentViolet,
    onSecondary = Color(0xFF1A0411),
    tertiary = AccentAmber,
    background = BgDeep,
    onBackground = TextPrimary,
    surface = BgSurface,
    onSurface = TextPrimary,
    surfaceVariant = BgCard,
    onSurfaceVariant = TextSecondary,
    error = AccentRose,
    outline = DividerSubtle
)

@Composable
fun AuraAssistantTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = CapriCyberpunkScheme,
        content = content
    )
}
