package me.eternal.purrfect.common.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import me.eternal.purrfect.common.ui.theme.LocalPurrfectSkin
import me.eternal.purrfect.common.ui.theme.PurrfectColorSet

// ---------- Classic Material 3 Light color palette ----------
val md_theme_light_primary = Color(0xFF6750A4)
val md_theme_light_onPrimary = Color(0xFFFFFFFF)
val md_theme_light_primaryContainer = Color(0xFFE9DDFF)
val md_theme_light_onPrimaryContainer = Color(0xFF22005D)
val md_theme_light_secondary = Color(0xFF625B71)
val md_theme_light_onSecondary = Color(0xFFFFFFFF)
val md_theme_light_secondaryContainer = Color(0xFFE8DEF8)
val md_theme_light_onSecondaryContainer = Color(0xFF1E192B)
val md_theme_light_tertiary = Color(0xFF3C5BA9)
val md_theme_light_onTertiary = Color(0xFFFFFFFF)
val md_theme_light_tertiaryContainer = Color(0xFFDBE1FF)
val md_theme_light_onTertiaryContainer = Color(0xFF001849)
val md_theme_light_error = Color(0xFFBA1A1A)
val md_theme_light_errorContainer = Color(0xFFFFDAD6)
val md_theme_light_onError = Color(0xFFFFFFFF)
val md_theme_light_onErrorContainer = Color(0xFF410002)
val md_theme_light_background = Color(0xFFFFFBFF)
val md_theme_light_onBackground = Color(0xFF1C1B1E)
val md_theme_light_surface = Color(0xFFFFFBFF)
val md_theme_light_onSurface = Color(0xFF1C1B1E)
val md_theme_light_surfaceVariant = Color(0xFFE7E0EB)
val md_theme_light_onSurfaceVariant = Color(0xFF49454E)
val md_theme_light_outline = Color(0xFF7A757F)
val md_theme_light_inverseOnSurface = Color(0xFFF4EFF4)
val md_theme_light_inverseSurface = Color(0xFF313033)
val md_theme_light_inversePrimary = Color(0xFFCFBCFF)
val md_theme_light_surfaceTint = Color(0xFF6750A4)
val md_theme_light_outlineVariant = Color(0xFFCAC4CF)
val md_theme_light_scrim = Color(0xFF000000)

// ---------- Classic Material 3 Dark color palette ----------
val md_theme_dark_primary = Color(0xFFCFBCFF)
val md_theme_dark_onPrimary = Color(0xFF381E72)
val md_theme_dark_primaryContainer = Color(0xFF4F378A)
val md_theme_dark_onPrimaryContainer = Color(0xFFE9DDFF)
val md_theme_dark_secondary = Color(0xFFCBC2DB)
val md_theme_dark_onSecondary = Color(0xFF332D41)
val md_theme_dark_secondaryContainer = Color(0xFF4A4458)
val md_theme_dark_onSecondaryContainer = Color(0xFFE8DEF8)
val md_theme_dark_tertiary = Color(0xFFB3C5FF)
val md_theme_dark_onTertiary = Color(0xFF002B75)
val md_theme_dark_tertiaryContainer = Color(0xFF21428F)
val md_theme_dark_onTertiaryContainer = Color(0xFFDBE1FF)
val md_theme_dark_error = Color(0xFFFFB4AB)
val md_theme_dark_errorContainer = Color(0xFF93000A)
val md_theme_dark_onError = Color(0xFF690005)
val md_theme_dark_onErrorContainer = Color(0xFFFFDAD6)
val md_theme_dark_background = Color(0xFF141218)
val md_theme_dark_onBackground = Color(0xFFE6E0E9)
val md_theme_dark_surface = Color(0xFF141218)
val md_theme_dark_onSurface = Color(0xFFE6E0E9)
val md_theme_dark_surfaceVariant = Color(0xFF49454F)
val md_theme_dark_onSurfaceVariant = Color(0xFFCAC4D0)
val md_theme_dark_outline = Color(0xFF938F99)
val md_theme_dark_inverseOnSurface = Color(0xFF1C1B1E)
val md_theme_dark_inverseSurface = Color(0xFFE6E0E9)
val md_theme_dark_inversePrimary = Color(0xFF6750A4)
val md_theme_dark_surfaceTint = Color(0xFFCFBCFF)
val md_theme_dark_outlineVariant = Color(0xFF49454F)
val md_theme_dark_scrim = Color(0xFF000000)

// ---------- AMOLED overrides ----------
val md_theme_amoled_background = Color(0xFF000000)
val md_theme_amoled_surface = Color(0xFF000000)
val md_theme_amoled_onBackground = Color(0xFFE6E1E6)
val md_theme_amoled_onSurface = Color(0xFFE6E1E6)

private val LightThemeColors = lightColorScheme(
    primary = md_theme_light_primary,
    onPrimary = md_theme_light_onPrimary,
    primaryContainer = md_theme_light_primaryContainer,
    onPrimaryContainer = md_theme_light_onPrimaryContainer,
    secondary = md_theme_light_secondary,
    onSecondary = md_theme_light_onSecondary,
    secondaryContainer = md_theme_light_secondaryContainer,
    onSecondaryContainer = md_theme_light_onSecondaryContainer,
    tertiary = md_theme_light_tertiary,
    onTertiary = md_theme_light_onTertiary,
    tertiaryContainer = md_theme_light_tertiaryContainer,
    onTertiaryContainer = md_theme_light_onTertiaryContainer,
    error = md_theme_light_error,
    onError = md_theme_light_onError,
    errorContainer = md_theme_light_errorContainer,
    onErrorContainer = md_theme_light_onErrorContainer,
    background = md_theme_light_background,
    onBackground = md_theme_light_onBackground,
    surface = md_theme_light_surface,
    onSurface = md_theme_light_onSurface,
    surfaceVariant = md_theme_light_surfaceVariant,
    onSurfaceVariant = md_theme_light_onSurfaceVariant,
    outline = md_theme_light_outline,
    inverseOnSurface = md_theme_light_inverseOnSurface,
    inverseSurface = md_theme_light_inverseSurface,
    inversePrimary = md_theme_light_inversePrimary,
    surfaceTint = md_theme_light_surfaceTint,
    outlineVariant = md_theme_light_outlineVariant,
    scrim = md_theme_light_scrim
)

private val DarkThemeColors = darkColorScheme(
    primary = md_theme_dark_primary,
    onPrimary = md_theme_dark_onPrimary,
    primaryContainer = md_theme_dark_primaryContainer,
    onPrimaryContainer = md_theme_dark_onPrimaryContainer,
    secondary = md_theme_dark_secondary,
    onSecondary = md_theme_dark_onSecondary,
    secondaryContainer = md_theme_dark_secondaryContainer,
    onSecondaryContainer = md_theme_dark_onSecondaryContainer,
    tertiary = md_theme_dark_tertiary,
    onTertiary = md_theme_dark_onTertiary,
    tertiaryContainer = md_theme_dark_tertiaryContainer,
    onTertiaryContainer = md_theme_dark_onTertiaryContainer,
    error = md_theme_dark_error,
    onError = md_theme_dark_onError,
    errorContainer = md_theme_dark_errorContainer,
    onErrorContainer = md_theme_dark_onErrorContainer,
    background = md_theme_dark_background,
    onBackground = md_theme_dark_onBackground,
    surface = md_theme_dark_surface,
    onSurface = md_theme_dark_onSurface,
    surfaceVariant = md_theme_dark_surfaceVariant,
    onSurfaceVariant = md_theme_dark_onSurfaceVariant,
    outline = md_theme_dark_outline,
    inverseOnSurface = md_theme_dark_inverseOnSurface,
    inverseSurface = md_theme_dark_inverseSurface,
    inversePrimary = md_theme_dark_inversePrimary,
    surfaceTint = md_theme_dark_surfaceTint,
    outlineVariant = md_theme_dark_outlineVariant,
    scrim = md_theme_dark_scrim
)

// Hollowify Default Monochromatic Material 3 Expressive palettes
private val MonochromeLight = lightColorScheme(
    primary = Color(0xFF1A1A1A),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE6E6E6),
    onPrimaryContainer = Color(0xFF121212),
    secondary = Color(0xFF525252),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFEDEDED),
    onSecondaryContainer = Color(0xFF1A1A1A),
    tertiary = Color(0xFF8C5A00),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFFE5B8),
    onTertiaryContainer = Color(0xFF2D1900),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    background = Color(0xFFFAFAFA),
    onBackground = Color(0xFF141414),
    surface = Color(0xFFFAFAFA),
    onSurface = Color(0xFF141414),
    surfaceVariant = Color(0xFFEBEBEB),
    onSurfaceVariant = Color(0xFF525252),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF4F4F4),
    surfaceContainer = Color(0xFFEEEEEE),
    surfaceContainerHigh = Color(0xFFE7E7E7),
    surfaceContainerHighest = Color(0xFFE0E0E0),
    outline = Color(0xFF767676),
    outlineVariant = Color(0xFFD6D6D6),
    inverseSurface = Color(0xFF2B2B2B),
    inverseOnSurface = Color(0xFFF2F2F2),
    inversePrimary = Color(0xFFD9D9D9),
    surfaceTint = Color(0xFF1A1A1A)
)

private val MonochromeDark = darkColorScheme(
    primary = Color(0xFFEAEAEA),
    onPrimary = Color(0xFF141414),
    primaryContainer = Color(0xFF2A2A2A),
    onPrimaryContainer = Color(0xFFF5F5F5),
    secondary = Color(0xFFBDBDBD),
    onSecondary = Color(0xFF1B1B1B),
    secondaryContainer = Color(0xFF252525),
    onSecondaryContainer = Color(0xFFEAEAEA),
    tertiary = Color(0xFFF4C97A),
    onTertiary = Color(0xFF3E2800),
    tertiaryContainer = Color(0xFF4A3512),
    onTertiaryContainer = Color(0xFFFFE5B8),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF561212),
    errorContainer = Color(0xFF561F1B),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF0E0E0E),
    onBackground = Color(0xFFEEEEEE),
    surface = Color(0xFF0E0E0E),
    onSurface = Color(0xFFEEEEEE),
    surfaceVariant = Color(0xFF262626),
    onSurfaceVariant = Color(0xFFB0B0B0),
    surfaceContainerLowest = Color(0xFF080808),
    surfaceContainerLow = Color(0xFF151515),
    surfaceContainer = Color(0xFF1A1A1A),
    surfaceContainerHigh = Color(0xFF222222),
    surfaceContainerHighest = Color(0xFF2C2C2C),
    outline = Color(0xFF7A7A7A),
    outlineVariant = Color(0xFF363636),
    inverseSurface = Color(0xFFE8E8E8),
    inverseOnSurface = Color(0xFF161616),
    inversePrimary = Color(0xFF2E2E2E),
    surfaceTint = Color(0xFFEAEAEA)
)

private val GreenAppleLight = lightColorScheme(
    primary = Color(0xFF188140),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFA6F2B8),
    onPrimaryContainer = Color(0xFF00210C),
    secondary = Color(0xFF506352),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFD3E8D3),
    onSecondaryContainer = Color(0xFF0E1F12),
    background = Color(0xFFF7FBF2),
    surface = Color(0xFFF7FBF2),
    onSurface = Color(0xFF181D18),
    onSurfaceVariant = Color(0xFF414941),
    outlineVariant = Color(0xFFC1C9BF)
)

private val GreenAppleDark = darkColorScheme(
    primary = Color(0xFF7ADB8F),
    onPrimary = Color(0xFF003917),
    primaryContainer = Color(0xFF005324),
    onPrimaryContainer = Color(0xFFA6F2B8),
    secondary = Color(0xFFB7CCB7),
    onSecondary = Color(0xFF233426),
    secondaryContainer = Color(0xFF394B3B),
    onSecondaryContainer = Color(0xFFD3E8D3),
    background = Color(0xFF101510),
    surface = Color(0xFF101510),
    onSurface = Color(0xFFE0E4DC),
    onSurfaceVariant = Color(0xFFC1C9BF),
    outlineVariant = Color(0xFF414941)
)

private val TidalWaveLight = lightColorScheme(
    primary = Color(0xFF006494),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFCBE6FF),
    onPrimaryContainer = Color(0xFF001E30),
    secondary = Color(0xFF50606F),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFD3E5F6),
    onSecondaryContainer = Color(0xFF0C1D29),
    background = Color(0xFFF7F9FC),
    surface = Color(0xFFF7F9FC),
    onSurface = Color(0xFF181C20),
    onSurfaceVariant = Color(0xFF41474D),
    outlineVariant = Color(0xFFC1C7CE)
)

private val TidalWaveDark = darkColorScheme(
    primary = Color(0xFF8FCEFF),
    onPrimary = Color(0xFF00344F),
    primaryContainer = Color(0xFF004B70),
    onPrimaryContainer = Color(0xFFCBE6FF),
    secondary = Color(0xFFB7C9D9),
    onSecondary = Color(0xFF22323F),
    secondaryContainer = Color(0xFF384956),
    onSecondaryContainer = Color(0xFFD3E5F6),
    background = Color(0xFF101418),
    surface = Color(0xFF101418),
    onSurface = Color(0xFFE0E2E8),
    onSurfaceVariant = Color(0xFFC1C7CE),
    outlineVariant = Color(0xFF41474D)
)

private val StrawberryLight = lightColorScheme(
    primary = Color(0xFFB61E40),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFFFD9DE),
    onPrimaryContainer = Color(0xFF3F0012),
    secondary = Color(0xFF76565B),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFFFD9DE),
    onSecondaryContainer = Color(0xFF2C1519),
    background = Color(0xFFFFF8F7),
    surface = Color(0xFFFFF8F7),
    onSurface = Color(0xFF22191A),
    onSurfaceVariant = Color(0xFF524345),
    outlineVariant = Color(0xFFD6C2C4)
)

private val StrawberryDark = darkColorScheme(
    primary = Color(0xFFFFB2BE),
    onPrimary = Color(0xFF67001E),
    primaryContainer = Color(0xFF91002E),
    onPrimaryContainer = Color(0xFFFFD9DE),
    secondary = Color(0xFFE5BDC2),
    onSecondary = Color(0xFF43292D),
    secondaryContainer = Color(0xFF5C3F43),
    onSecondaryContainer = Color(0xFFFFD9DE),
    background = Color(0xFF191112),
    surface = Color(0xFF191112),
    onSurface = Color(0xFFEFDFE0),
    onSurfaceVariant = Color(0xFFD6C2C4),
    outlineVariant = Color(0xFF524345)
)

fun ColorScheme.toMaterialPurrfectColorSet(isDark: Boolean): PurrfectColorSet {
    return PurrfectColorSet(
        id = if (isDark) "MATERIAL_DARK" else "MATERIAL_LIGHT",
        isDark = isDark,
        backgroundGradient = SolidColor(background),
        panelGradient = SolidColor(surfaceContainerLow),
        cardOverlay = SolidColor(surfaceContainer),
        cardOverlayColor = surfaceContainerHigh,
        glassSurface = surfaceContainer,
        glassBorder = outlineVariant,
        glassSpecular = outlineVariant.copy(alpha = 0.2f),
        blurTint = surfaceContainer,
        refractiveColor = surfaceContainerLow,
        vibrancyFactor = 1.0f,
        refractionIntensity = 0.0f,
        laserBorder = outlineVariant,
        specularAlpha = 0.0f,
        glowPrimary = primary,
        glowSecondary = secondary,
        textPrimary = onSurface,
        textSecondary = onSurfaceVariant,
        primaryButtonText = onPrimary,
        iconTint = onSurfaceVariant
    )
}

@Composable
fun AppMaterialTheme(
    isDarkTheme: Boolean = isSystemInDarkTheme(),
    themeMode: ThemeMode? = null,
    themePalette: ThemePalette = ThemePalette.MONOCHROME,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val dynamicColor = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val effectiveThemeMode = themeMode ?: if (isDarkTheme) ThemeMode.DARK else ThemeMode.LIGHT
    val systemDark = isSystemInDarkTheme()
    val useDark = when (effectiveThemeMode) {
        ThemeMode.LIGHT -> false
        ThemeMode.DARK, ThemeMode.AMOLED -> true
        ThemeMode.SYSTEM -> systemDark
    }

    val baseScheme = when (themePalette) {
        ThemePalette.DYNAMIC -> when {
            dynamicColor && useDark -> dynamicDarkColorScheme(context)
            dynamicColor && !useDark -> dynamicLightColorScheme(context)
            useDark -> DarkThemeColors
            else -> LightThemeColors
        }
        ThemePalette.DEFAULT -> if (useDark) DarkThemeColors else LightThemeColors
        ThemePalette.MONOCHROME -> if (useDark) MonochromeDark else MonochromeLight
        ThemePalette.GREEN_APPLE -> if (useDark) GreenAppleDark else GreenAppleLight
        ThemePalette.TIDAL_WAVE -> if (useDark) TidalWaveDark else TidalWaveLight
        ThemePalette.STRAWBERRY_DAIQUIRI -> if (useDark) StrawberryDark else StrawberryLight
    }

    val colorScheme = if (effectiveThemeMode == ThemeMode.AMOLED) {
        baseScheme.copy(
            background = md_theme_amoled_background,
            onBackground = md_theme_amoled_onBackground,
            surface = md_theme_amoled_surface,
            onSurface = md_theme_amoled_onSurface,
            surfaceContainerLowest = Color(0xFF000000),
            surfaceContainerLow = Color(0xFF0A0A0A),
            surfaceContainer = Color(0xFF121212),
            surfaceContainerHigh = Color(0xFF1A1A1A),
            surfaceContainerHighest = Color(0xFF222222)
        )
    } else {
        baseScheme
    }

    val shapes = Shapes(
        extraSmall = RoundedCornerShape(4.dp),
        small = RoundedCornerShape(8.dp),
        medium = RoundedCornerShape(12.dp),
        large = RoundedCornerShape(16.dp),
        extraLarge = RoundedCornerShape(28.dp)
    )

    val materialSkin = remember(colorScheme, useDark) {
        colorScheme.toMaterialPurrfectColorSet(useDark)
    }

    MaterialTheme(
        colorScheme = colorScheme,
        shapes = shapes
    ) {
        CompositionLocalProvider(
            LocalPurrfectSkin provides materialSkin,
            content = content
        )
    }
}
