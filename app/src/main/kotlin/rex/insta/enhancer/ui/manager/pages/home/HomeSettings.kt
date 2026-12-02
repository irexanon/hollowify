package rex.insta.enhancer.ui.manager.pages.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.ManageSearch
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavBackStackEntry
import kotlinx.coroutines.launch
import rex.insta.enhancer.common.bridge.wrapper.LocaleWrapper
import rex.insta.enhancer.common.ui.ThemeMode
import rex.insta.enhancer.common.ui.ThemePalette
import rex.insta.enhancer.common.ui.ThemePreferences
import rex.insta.enhancer.ui.manager.Routes
import rex.insta.enhancer.ui.manager.components.AestheticDialog
import rex.insta.enhancer.ui.util.ActivityLauncherHelper
import rex.insta.enhancer.ui.util.chooseFolder

class HomeSettings : Routes.Route() {
    override val translation by lazy { context.translation.getCategory("manager.sections.home_settings") }
    private lateinit var activityLauncherHelper: ActivityLauncherHelper

    override val init: () -> Unit = {
        activityLauncherHelper = ActivityLauncherHelper(context.activity!!)
    }

    @Composable
    private fun SectionHeader(title: String) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(start = 6.dp, top = 8.dp, bottom = 4.dp)
        )
    }

    @Composable
    private fun SettingsCard(content: @Composable ColumnScope.() -> Unit) {
        ElevatedCard(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp),
                content = content
            )
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    override val content: @Composable (NavBackStackEntry) -> Unit = {
        val composeContext = LocalContext.current
        val scope = rememberCoroutineScope()
        val hapticFeedback = LocalHapticFeedback.current
        val currentThemeMode by ThemePreferences.getThemeModeFlow(composeContext)
            .collectAsState(initial = ThemeMode.SYSTEM)
        val currentPalette by ThemePreferences.getThemePaletteFlow(composeContext)
            .collectAsState(initial = ThemePalette.MONOCHROME)

        var hapticEnabled by remember { mutableStateOf(context.config.root.uiSettings.hapticFeedback.get()) }
        var downloadFolder by remember {
            mutableStateOf(
                context.config.root.instagram.downloader.downloaderCustomUri.getNullable()
                    ?.takeIf { it.isNotBlank() }
                    ?: "Default Downloads/Instagram"
            )
        }
        var showLanguageDialog by remember { mutableStateOf(false) }
        var showResetDialog by remember { mutableStateOf(false) }

        if (showResetDialog) {
            AestheticDialog(
                onDismissRequest = { showResetDialog = false },
                title = "Reset All Features",
                text = "Reset all InstaEnhancer Instagram settings to defaults?",
                icon = Icons.Filled.Warning,
                confirmButtonText = "Reset",
                dismissButtonText = "Cancel",
                onConfirm = {
                    showResetDialog = false
                    context.resetInstagramConfig()
                    context.shortToast("Instagram settings reset to defaults")
                },
                onDismiss = { showResetDialog = false },
                showCloseButton = false
            )
        }

        if (showLanguageDialog) {
            val locales = remember { LocaleWrapper.fetchAvailableLocales(composeContext) }
            AlertDialog(
                onDismissRequest = { showLanguageDialog = false },
                title = { Text("Select Language") },
                text = {
                    LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
                        items(locales.size) { idx ->
                            val loc = locales[idx]
                            val selected = loc == context.config.locale
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        showLanguageDialog = false
                                        context.config.locale = loc
                                        context.config.writeConfig()
                                        context.translation.reload(loc)
                                    }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(loc, style = MaterialTheme.typography.bodyMedium)
                                if (selected) {
                                    Icon(Icons.Filled.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showLanguageDialog = false }) { Text("Close") }
                }
            )
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                SectionHeader("Appearance")
                SettingsCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("Theme Mode", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            ThemeMode.entries.forEachIndexed { index, mode ->
                                SegmentedButton(
                                    selected = currentThemeMode == mode,
                                    onClick = {
                                        scope.launch { ThemePreferences.setThemeMode(composeContext, mode) }
                                    },
                                    shape = SegmentedButtonDefaults.itemShape(index = index, count = ThemeMode.entries.size),
                                    modifier = Modifier.testTag("theme_mode_${mode.name.lowercase()}")
                                ) {
                                    Text(mode.name.lowercase().replaceFirstChar { it.uppercase() })
                                }
                            }
                        }

                        Spacer(Modifier.height(4.dp))
                        Text("Color Palette", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ThemePalette.entries.forEach { palette ->
                                val selected = currentPalette == palette
                                FilterChip(
                                    selected = selected,
                                    onClick = {
                                        scope.launch { ThemePreferences.setThemePalette(composeContext, palette) }
                                    },
                                    label = {
                                        Text(
                                            palette.name.lowercase().replace('_', ' ')
                                                .split(' ')
                                                .joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }
                                        )
                                    },
                                    leadingIcon = if (selected) {
                                        { Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                                    } else null
                                )
                            }
                        }
                    }

                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .clickable {
                                if (hapticEnabled) hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
                                hapticEnabled = !hapticEnabled
                                context.config.root.uiSettings.hapticFeedback.set(hapticEnabled)
                                context.config.writeConfig()
                            }
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Haptic Feedback", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                        Switch(checked = hapticEnabled, onCheckedChange = null)
                    }

                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .clickable { showLanguageDialog = true }
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Language", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                            Text(
                                text = context.config.locale,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Icon(Icons.Filled.Language, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    }
                }
            }

            item {
                SectionHeader("Instagram Storage & Cache")
                SettingsCard {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                activityLauncherHelper.chooseFolder { uri ->
                                    if (uri.isNotBlank()) {
                                        downloadFolder = uri
                                        context.config.root.instagram.downloader.downloaderCustomUri.set(uri)
                                        context.config.root.instagram.downloader.downloaderCustomPath.set(uri)
                                        context.config.writeConfig()
                                        context.shortToast("Download folder updated")
                                    }
                                }
                            }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Download Save Folder", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                            Text(
                                text = downloadFolder,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2
                            )
                        }
                        Icon(Icons.Filled.FolderOpen, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    }

                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { context.triggerDexKitRescan() }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Rebuild DexKit Cache", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                            Text(
                                text = "Clears cached offsets and rescans installed Instagram APK",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Icon(Icons.Filled.ManageSearch, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    }

                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showResetDialog = true }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Reset All Settings",
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.error
                            )
                            Text(
                                text = "Restore all InstaEnhancer tweaks to defaults",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Icon(Icons.Filled.DeleteSweep, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }
}
