package com.hinz.ideamap.ui

import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color

private val midnight = Color(0xFF0B1324)
private val ice = Color(0xFF8DD8FF)
private val snow = Color(0xFFF1F5FC)
private val mist = Color(0xFFA8BED2)

internal val midnightAndIce = darkColorScheme(
    primary = ice,
    onPrimary = midnight,
    primaryContainer = Color(0xFF233D54),
    onPrimaryContainer = Color(0xFFBCE8FF),
    inversePrimary = Color(0xFF17648A),
    secondary = mist,
    onSecondary = midnight,
    secondaryContainer = Color(0xFF263B50),
    onSecondaryContainer = snow,
    tertiary = Color(0xFFB3C5F0),
    onTertiary = midnight,
    tertiaryContainer = Color(0xFF293654),
    onTertiaryContainer = snow,
    background = midnight,
    onBackground = snow,
    surface = midnight,
    onSurface = snow,
    surfaceVariant = Color(0xFF1C2A3D),
    onSurfaceVariant = mist,
    surfaceTint = ice,
    surfaceDim = midnight,
    surfaceBright = Color(0xFF2A394F),
    surfaceContainerLowest = Color(0xFF080E1B),
    surfaceContainerLow = Color(0xFF111D30),
    surfaceContainer = Color(0xFF152339),
    surfaceContainerHigh = Color(0xFF1C2A3D),
    surfaceContainerHighest = Color(0xFF23334A),
    inverseSurface = snow,
    inverseOnSurface = midnight,
    outline = Color(0xFF8299B1),
    outlineVariant = Color(0xFF34485E),
    error = Color(0xFFFFB3B6),
    onError = Color(0xFF540B16),
    errorContainer = Color(0xFF4D202F),
    onErrorContainer = Color(0xFFFFDADD),
)
