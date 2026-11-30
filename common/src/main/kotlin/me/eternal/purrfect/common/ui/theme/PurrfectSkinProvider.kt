package me.eternal.purrfect.common.ui.theme

import android.content.Context
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import me.eternal.purrfect.common.ui.toMaterialPurrfectColorSet

val LocalPurrfectSkin = compositionLocalOf<PurrfectColorSet> { PurrfectPalette }

/**
 * Clean Material 3 compatibility wrapper for any caller expecting AphelionSkinProvider.
 * Derives colors directly from MaterialTheme.colorScheme with zero polling.
 */
@Composable
fun AphelionSkinProvider(
    context: Context,
    content: @Composable () -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val isDark = isSystemInDarkTheme()
    val materialSkin = remember(colorScheme, isDark) {
        colorScheme.toMaterialPurrfectColorSet(isDark)
    }
    CompositionLocalProvider(
        LocalPurrfectSkin provides materialSkin,
        content = content
    )
}

fun resolveColorFromBrush(brush: Brush): Color? {
    if (brush is SolidColor) return brush.value
    return runCatching {
        val field = brush::class.java.getDeclaredField("colors").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        val colors = field.get(brush) as? List<Color>
        colors?.firstOrNull()
    }.getOrNull()
}
