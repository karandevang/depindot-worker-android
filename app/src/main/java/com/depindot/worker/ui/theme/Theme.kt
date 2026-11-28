package com.depindot.worker.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val DarkColorScheme = darkColorScheme(
    primary = DepinDotColors.NeonGreen,
    secondary = DepinDotColors.NeonGreenDark,
    tertiary = DepinDotColors.Gray400,
    background = DepinDotColors.Black,
    surface = DepinDotColors.NeumorphLight,
    onPrimary = DepinDotColors.Black,
    onSecondary = DepinDotColors.White,
    onTertiary = DepinDotColors.White,
    onBackground = DepinDotColors.White,
    onSurface = DepinDotColors.White,
)

@Composable
fun DepinDotWorkerTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = DarkColorScheme,
        typography = Typography,
        content = content
    )
}
