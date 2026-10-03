package de.project.lukas.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val RoyalBlue = Color(0xFF4169E1)
private val SteelBlue = Color(0xFF4682B4)
private val Coral = Color(0xFFFF7043)

// Background behind the device/remote lists (matches the original #eceff1).
val ListBackground = Color(0xFFECEFF1)

// Button palette, taken verbatim from the original layouts.
val MotorBlue = Color(0xFF03A9F4)
val MotorBlueDark = Color(0xFF0288D1)
val LightOrange = Color(0xFFFFA726)
val LedOrange = Color(0xFFEF6C00)
val Toggle1Green = Color(0xFF8FBC8F) // DarkSeaGreen
val Toggle2Green = Color(0xFF2E8B57) // SeaGreen

// LEGO Power Functions IR: red output in a muted terracotta (a pure red reads like an error),
// the blue output uses the motor blues. Pairs follow the light/dark scheme of the motor buttons.
val IrRed = Color(0xFFE2725B)
val IrRedDark = Color(0xFFC4553F)
val IrBlue = MotorBlue
val IrBlueDark = MotorBlueDark

// Fixed marker colour per IR channel 1-4 (chosen so they do not clash with the red/blue outputs).
val IrChannelColors = listOf(
    Color(0xFFFBC02D), // 1 yellow
    Color(0xFF43A047), // 2 green
    Color(0xFF8E24AA), // 3 purple
    Color(0xFF00ACC1) // 4 cyan
)

// Floating action buttons.
val ScanGreen = Color(0xFF43A047)
val ScanStopRed = Color(0xFFE53935)
val StopAllRed = Color(0xFF8B0000) // DarkRed

private val LightColors = lightColorScheme(
    primary = RoyalBlue,
    secondary = Coral
)

private val DarkColors = darkColorScheme(
    primary = SteelBlue,
    secondary = Coral
)

@Composable
fun LukasTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = content
    )
}
