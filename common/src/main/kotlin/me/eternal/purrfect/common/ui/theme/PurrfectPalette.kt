package me.eternal.purrfect.common.ui.theme

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor

/**
 * Neutral Material 3 dark surface default for LocalPurrfectSkin.
 */
val PurrfectPalette = PurrfectColorSet(
    id = "MATERIAL3",
    isDark = true,
    backgroundGradient = SolidColor(Color(0xFF141218)),
    panelGradient = SolidColor(Color(0xFF1D1B20)),
    cardOverlay = SolidColor(Color(0xFF1D1B20)),
    cardOverlayColor = Color(0xFF1D1B20),
    glassSurface = Color(0xFF211F26),
    glassBorder = Color(0xFF49454F),
    glassSpecular = Color(0xFF49454F),
    blurTint = Color(0xFF1D1B20),
    refractiveColor = Color(0xFF141218),
    vibrancyFactor = 1f,
    refractionIntensity = 0f,
    laserBorder = Color(0xFF49454F),
    specularAlpha = 0f,
    glowPrimary = Color(0xFFD0BCFF),
    glowSecondary = Color(0xFFCCC2DC),
    textPrimary = Color(0xFFE6E0E9),
    textSecondary = Color(0xFFCAC4D0),
    primaryButtonText = Color(0xFF381E72),
    iconTint = Color(0xFFE6E0E9)
)

