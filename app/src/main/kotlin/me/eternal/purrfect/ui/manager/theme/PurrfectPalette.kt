package me.eternal.purrfect.ui.manager.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import me.eternal.purrfect.common.ui.theme.LocalPurrfectSkin

/**
 * Material 3 compatibility bridge for legacy PurrfectPalette callers.
 */
object PurrfectPalette {
    val backgroundGradient: Brush @Composable get() = LocalPurrfectSkin.current.backgroundGradient
    val panelGradient: Brush @Composable get() = LocalPurrfectSkin.current.cardOverlay
    val glowPrimary: Color @Composable get() = LocalPurrfectSkin.current.glowPrimary
    val glowSecondary: Color @Composable get() = LocalPurrfectSkin.current.glowSecondary
    val iconTint: Color @Composable get() = LocalPurrfectSkin.current.iconTint
    val textPrimary: Color @Composable get() = LocalPurrfectSkin.current.textPrimary
    val textSecondary: Color @Composable get() = LocalPurrfectSkin.current.textSecondary
    val cardOverlayColor: Color @Composable get() = LocalPurrfectSkin.current.cardOverlayColor
    val cardOverlay: Brush @Composable get() = LocalPurrfectSkin.current.cardOverlay
}
