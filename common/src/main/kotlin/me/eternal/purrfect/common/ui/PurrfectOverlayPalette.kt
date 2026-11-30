package me.eternal.purrfect.common.ui

import android.content.Context
import android.view.ViewTreeObserver
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Brightness4
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.InvertColors // AMOLED icon
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material3.*
import androidx.compose.material3.ElevatedButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import me.eternal.purrfect.common.bridge.wrapper.LocaleWrapper

/**
 * Shared palette for Purrfect overlay UI (dialogs, story overlays) shown inside Snapchat.
 * Matches the Purrfect manager app's premium look. Used by core module.
 */
object PurrfectOverlayPalette {
    val glowPrimary = Color(0xFFFFFFFF)
    val glowSecondary = Color(0xFFC6C6C6)
    val textPrimary = Color(0xFFE2E2E2)
    val textSecondary = Color(0xFFABABAB)
    val cardOverlayColor = Color(0xFF1A1A1A).copy(alpha = 0.96f)
    val cardOverlay = Brush.linearGradient(
        listOf(
            Color(0xFF1E1E1E).copy(alpha = 0.96f),
            Color(0xFF141414).copy(alpha = 0.96f)
        )
    )
}
