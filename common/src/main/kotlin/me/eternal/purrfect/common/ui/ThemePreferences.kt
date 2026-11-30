package me.eternal.purrfect.common.ui

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

val Context.themeDataStore by preferencesDataStore("theme_prefs")

enum class ThemePalette(val key: String, val label: String) {
    DYNAMIC("dynamic", "Dynamic (Material You)"),
    DEFAULT("default", "Classic Purple"),
    MONOCHROME("monochrome", "Monochrome"),
    GREEN_APPLE("green_apple", "Green Apple"),
    TIDAL_WAVE("tidal_wave", "Tidal Wave"),
    STRAWBERRY_DAIQUIRI("strawberry_daiquiri", "Strawberry")
}

object ThemePreferences {
    private val THEME_KEY = stringPreferencesKey("theme_mode")
    private val PALETTE_KEY = stringPreferencesKey("theme_palette")

    fun getThemeModeFlow(context: Context): Flow<ThemeMode> =
        context.themeDataStore.data.map { prefs ->
            when (prefs[THEME_KEY]) {
                ThemeMode.LIGHT.name -> ThemeMode.LIGHT
                ThemeMode.DARK.name -> ThemeMode.DARK
                ThemeMode.AMOLED.name -> ThemeMode.AMOLED
                else -> ThemeMode.SYSTEM
            }
        }

    fun getThemePaletteFlow(context: Context): Flow<ThemePalette> =
        context.themeDataStore.data.map { prefs ->
            val saved = prefs[PALETTE_KEY]
            ThemePalette.entries.firstOrNull { it.key == saved } ?: ThemePalette.MONOCHROME
        }

    suspend fun setThemeMode(context: Context, mode: ThemeMode) {
        context.themeDataStore.edit { it[THEME_KEY] = mode.name }
    }

    suspend fun setThemePalette(context: Context, palette: ThemePalette) {
        context.themeDataStore.edit { it[PALETTE_KEY] = palette.key }
    }
}
