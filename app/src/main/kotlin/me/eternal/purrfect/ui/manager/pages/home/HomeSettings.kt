package me.eternal.purrfect.ui.manager.pages.home

import android.content.Intent
import android.content.SharedPreferences
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.navigation.NavBackStackEntry
import androidx.work.*
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import me.eternal.purrfect.common.TargetApp
import me.eternal.purrfect.common.action.EnumAction
import me.eternal.purrfect.common.bridge.InternalFileHandleType
import me.eternal.purrfect.common.ui.ThemeMode
import me.eternal.purrfect.common.ui.ThemePalette
import me.eternal.purrfect.common.ui.ThemePreferences
import me.eternal.purrfect.common.ui.rememberAsyncMutableState
import me.eternal.purrfect.storage.getAllScopeNotes
import me.eternal.purrfect.storage.setAllScopeNotes
import me.eternal.purrfect.task.UpdateCheckWorker
import me.eternal.purrfect.ui.manager.Routes
import me.eternal.purrfect.ui.manager.components.AestheticDialog
import me.eternal.purrfect.ui.setup.Requirements
import me.eternal.purrfect.ui.setup.SetupActivity
import me.eternal.purrfect.ui.setup.SetupPreferences
import me.eternal.purrfect.ui.util.ActivityLauncherHelper
import me.eternal.purrfect.ui.util.AlertDialogs
import me.eternal.purrfect.ui.util.openFile
import me.eternal.purrfect.ui.util.saveFile
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

class HomeSettings : Routes.Route() {
    override val translation by lazy { context.translation.getCategory("manager.sections.home_settings") }
    internal lateinit var activityLauncherHelper: ActivityLauncherHelper
    private val dialogs by lazy { AlertDialogs(context.translation) }

    internal fun scheduleUpdateCheck() {
        val workManager = WorkManager.getInstance(context.androidContext)
        val autoUpdateCheck = context.config.root.global.updateSettings.autoUpdateCheck.get()
        if (autoUpdateCheck) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val inputData = Data.Builder()
                .putString("channel_name", translation["update_notification_channel_name"])
                .putString("channel_description", translation["update_notification_channel_description"])
                .putString("notification_title", translation["update_notification_title"])
                .putString("notification_text", translation["update_notification_text"])
                .putString("update_channel", "stable")
                .build()
            val workRequest = PeriodicWorkRequestBuilder<UpdateCheckWorker>(1, TimeUnit.DAYS)
                .setConstraints(constraints)
                .setInputData(inputData)
                .build()
            workManager.enqueueUniquePeriodicWork(
                "purrfect_update_check",
                ExistingPeriodicWorkPolicy.REPLACE,
                workRequest
            )
        } else {
            workManager.cancelUniqueWork("purrfect_update_check")
        }
    }

    override val init: () -> Unit = {
        activityLauncherHelper = ActivityLauncherHelper(context.activity!!)
    }

    override val topBarActions: @Composable (RowScope.() -> Unit) = {
        IconButton(onClick = { routes.navigation?.openBottomBarCustomization = true }) {
            Icon(Icons.Filled.Tune, contentDescription = "Customize Bottom Bar")
        }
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

    @Composable
    private fun RowAction(key: String, requireConfirmation: Boolean = false, action: () -> Unit) {
        var confirmationDialog by remember { mutableStateOf(false) }
        fun takeAction() {
            if (requireConfirmation) confirmationDialog = true else action()
        }
        if (requireConfirmation && confirmationDialog) {
            Dialog(onDismissRequest = { confirmationDialog = false }) {
                dialogs.ConfirmDialog(
                    title = context.translation.getOrNull("manager.dialogs.action_confirm.title") ?: "Confirm Action",
                    onConfirm = {
                        action()
                        confirmationDialog = false
                    },
                    onDismiss = { confirmationDialog = false }
                )
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .clickable { takeAction() }
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = context.translation["actions.$key.name"],
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium
                )
                context.translation.getOrNull("actions.$key.description")?.let { desc ->
                    Text(
                        text = desc,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
    }

    @Composable
    private fun PreferenceToggle(
        sharedPreferences: SharedPreferences,
        key: String,
        text: String,
        defaultValue: Boolean = false,
        confirmDisableTitle: String? = null,
        confirmDisableText: String? = null
    ) {
        val realKey = "debug_$key"
        var value by remember { mutableStateOf(sharedPreferences.getBoolean(realKey, defaultValue)) }
        var showDisableDialog by remember { mutableStateOf(false) }
        val hapticFeedback = LocalHapticFeedback.current

        LaunchedEffect(realKey) {
            if (!sharedPreferences.contains(realKey)) {
                sharedPreferences.edit { putBoolean(realKey, defaultValue) }
                value = defaultValue
            }
        }

        if (showDisableDialog) {
            AestheticDialog(
                onDismissRequest = { showDisableDialog = false },
                title = confirmDisableTitle ?: translation["reset_setup_dialog_title"],
                text = confirmDisableText.orEmpty(),
                icon = Icons.Filled.Warning,
                confirmButtonText = context.translation["button.positive"],
                dismissButtonText = context.translation["button.negative"],
                onConfirm = {
                    value = false
                    sharedPreferences.edit { putBoolean(realKey, false) }
                    showDisableDialog = false
                },
                onDismiss = { showDisableDialog = false },
                showCloseButton = false
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .clickable {
                    if (context.config.root.global.uiSettings.hapticFeedback.get()) {
                        hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
                    }
                    val next = !value
                    if (!next && confirmDisableTitle != null) {
                        showDisableDialog = true
                    } else {
                        value = next
                        sharedPreferences.edit { putBoolean(realKey, value) }
                    }
                }
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 12.dp)
            )
            Switch(
                checked = value,
                onCheckedChange = null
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

        var showResetSetupDialog by remember { mutableStateOf(false) }

        if (showResetSetupDialog) {
            AestheticDialog(
                onDismissRequest = { showResetSetupDialog = false },
                title = translation["reset_setup_dialog_title"],
                text = translation["reset_setup_dialog_text"],
                icon = Icons.Filled.Warning,
                confirmButtonText = context.translation["button.positive"],
                dismissButtonText = context.translation["button.negative"],
                onConfirm = {
                    showResetSetupDialog = false
                    context.sharedPreferences.edit()
                        .remove("setup_in_progress")
                        .remove("setup_current_route")
                        .remove("setup_skip_patch")
                        .remove("setup_install_mode")
                        .remove("setup_selected_apps")
                        .apply()
                    SetupPreferences.clearSetupChoices(context.sharedPreferences)
                    context.config.reset()
                    context.config.writeConfig()
                    val intent = Intent(context.androidContext, SetupActivity::class.java)
                    intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                    context.androidContext.startActivity(intent)
                    routes.navController.popBackStack()
                },
                onDismiss = { showResetSetupDialog = false },
                showCloseButton = false
            )
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Appearance & Theme (Classic SE-Extended Material 3)
            item {
                SectionHeader(translation["ui_theme_title"] ?: "Appearance")
                SettingsCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Theme Mode",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ThemeMode.entries.forEach { mode ->
                                val selected = currentThemeMode == mode
                                FilterChip(
                                    selected = selected,
                                    onClick = {
                                        scope.launch { ThemePreferences.setThemeMode(composeContext, mode) }
                                    },
                                    label = { Text(mode.name.lowercase().replaceFirstChar { it.uppercase() }) },
                                    leadingIcon = if (selected) {
                                        { Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                                    } else null
                                )
                            }
                        }

                        Text(
                            text = "Color Palette",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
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
                                    label = { Text(palette.label) },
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
                            .clickable { routes.navigation?.openBottomBarCustomization = true }
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Customize Bottom Navigation", style = MaterialTheme.typography.bodyLarge)
                        Icon(Icons.Filled.Tune, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = translation["haptic_feedback_label"] ?: "Haptic Feedback",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        var hapticEnabled by remember {
                            mutableStateOf(context.config.root.global.uiSettings.hapticFeedback.getNullable() ?: true)
                        }
                        Switch(
                            checked = hapticEnabled,
                            onCheckedChange = {
                                if (it) hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
                                hapticEnabled = it
                                context.config.root.global.uiSettings.hapticFeedback.set(it)
                                context.config.writeConfig()
                            }
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = translation["use_system_toasts_label"] ?: "Use System Toasts",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        var useSystemToasts by remember {
                            mutableStateOf(context.config.root.global.uiSettings.useSystemToasts.getNullable() ?: false)
                        }
                        Switch(
                            checked = useSystemToasts,
                            onCheckedChange = {
                                useSystemToasts = it
                                context.config.root.global.uiSettings.useSystemToasts.set(it)
                                context.config.writeConfig()
                            }
                        )
                    }
                }
            }

            // Actions
            if (!context.isLimitedTargetMode) {
                item {
                    SectionHeader(translation["actions_title"] ?: "Actions")
                    SettingsCard {
                        EnumAction.entries.forEach { enumAction ->
                            RowAction(key = enumAction.key) { context.launchActionIntent(enumAction) }
                        }
                        RowAction(key = "regen_mappings") { context.checkForRequirements(Requirements.MAPPINGS) }
                        RowAction(key = "change_language") { context.checkForRequirements(Requirements.LANGUAGE) }
                    }
                }
            } else {
                item {
                    SectionHeader(translation["actions_title"] ?: "Actions")
                    SettingsCard {
                        RowAction(key = "change_language") { context.checkForRequirements(Requirements.LANGUAGE) }
                    }
                }
            }

            // Updates
            item {
                SectionHeader(translation["updates_title"] ?: "Updates")
                SettingsCard {
                    var autoUpdateCheck by remember {
                        mutableStateOf(context.config.root.global.updateSettings.autoUpdateCheck.getNullable() ?: true)
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = translation["auto_update_check"] ?: "Auto Check Updates",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Switch(
                            checked = autoUpdateCheck,
                            onCheckedChange = {
                                autoUpdateCheck = it
                                context.config.root.global.updateSettings.autoUpdateCheck.set(it)
                                context.config.writeConfig()
                                scheduleUpdateCheck()
                            }
                        )
                    }
                }
            }

            // Message Logger
            if (!context.isLimitedTargetMode) {
                item {
                    SectionHeader(translation["message_logger_title"] ?: "Message Logger")
                SettingsCard {
                    var storedMessagesCount by rememberAsyncMutableState(defaultValue = 0) {
                        context.messageLogger.getStoredMessageCount()
                    }
                    var storedStoriesCount by rememberAsyncMutableState(defaultValue = 0) {
                        context.messageLogger.getStoredStoriesCount()
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = translation.format(
                                "message_logger_summary",
                                "messageCount" to storedMessagesCount.toString(),
                                "storyCount" to storedStoriesCount.toString()
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilledTonalButton(
                                modifier = Modifier.weight(1f),
                                onClick = { routes.loggerHistory.navigate() }
                            ) {
                                Text(translation["view_logger_history_button"] ?: "View History")
                            }
                            OutlinedButton(
                                onClick = {
                                    runCatching {
                                        activityLauncherHelper.saveFile("message_logger.db", "application/octet-stream") { uri ->
                                            scope.launch(Dispatchers.IO) {
                                                runCatching {
                                                    context.androidContext.contentResolver.openOutputStream(uri.toUri())?.use { out ->
                                                        context.messageLogger.databaseFile.inputStream().use { input ->
                                                            input.copyTo(out)
                                                        }
                                                    }
                                                    context.shortToast(translation.getOrNull("export_success_toast") ?: "Exported successfully")
                                                }.onFailure {
                                                    context.log.error("Failed to export message logger db", it)
                                                    context.shortToast(translation.getOrNull("export_failed_toast") ?: "Export failed")
                                                }
                                            }
                                        }
                                    }
                                }
                            ) {
                                Text(translation["export_button"] ?: "Export")
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    runCatching {
                                        activityLauncherHelper.openFile("application/octet-stream") { uri ->
                                            val added = context.androidContext.contentResolver.openInputStream(uri.toUri())?.use { input ->
                                                context.messageLogger.importDatabase(input)
                                            } ?: 0
                                            storedMessagesCount = context.messageLogger.getStoredMessageCount()
                                            storedStoriesCount = context.messageLogger.getStoredStoriesCount()
                                            context.shortToast("Imported $added entries")
                                        }
                                    }
                                }
                            ) {
                                Text(translation["import_button"] ?: "Import")
                            }
                            OutlinedButton(
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                onClick = {
                                    runCatching {
                                        context.messageLogger.purgeAll()
                                        storedMessagesCount = 0
                                        storedStoriesCount = 0
                                        context.shortToast(translation["success_toast"] ?: "Cleared")
                                    }
                                }
                            ) {
                                Text(translation["clear_button"] ?: "Clear")
                            }
                        }
                    }
                }
                }
            }

            // Friend Notes
            if (!context.isLimitedTargetMode) {
                item {
                    SectionHeader(translation["friend_notes_title"] ?: "Friend Notes")
                SettingsCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = translation["friend_notes_description"] ?: "Backup or restore your friend notes.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilledTonalButton(
                                onClick = {
                                    runCatching {
                                        val notes = context.database.getAllScopeNotes()
                                        if (notes.isEmpty()) return@runCatching
                                        val json = context.gson.toJson(notes)
                                        activityLauncherHelper.saveFile("notes.json", "application/json") { uri ->
                                            context.androidContext.contentResolver.openOutputStream(uri.toUri())?.use {
                                                it.write(json.toByteArray())
                                            }
                                            context.shortToast(translation["friend_notes_backup_success"])
                                        }
                                    }
                                }
                            ) {
                                Text(translation["backup_button"] ?: "Backup")
                            }
                            OutlinedButton(
                                onClick = {
                                    runCatching {
                                        activityLauncherHelper.openFile("application/json") { uri ->
                                            context.androidContext.contentResolver.openInputStream(uri.toUri())?.use {
                                                val json = it.reader().readText()
                                                val notes = context.gson.fromJson<Map<String, String>>(
                                                    json,
                                                    object : TypeToken<Map<String, String>>() {}.type
                                                )
                                                context.database.setAllScopeNotes(notes)
                                                context.shortToast(translation["friend_notes_restore_success"])
                                            }
                                        }
                                    }
                                }
                            ) {
                                Text(translation["restore_button"] ?: "Restore")
                            }
                        }
                    }
                }
                }
            }

            // Reset Setup
            item {
                SectionHeader(translation["reset_setup_title"] ?: "Setup")
                SettingsCard {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .clickable { showResetSetupDialog = true }
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = translation["reset_setup_action"] ?: "Reset Setup",
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium
                        )
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Debug
            item {
                SectionHeader(translation["debug_title"] ?: "Debug")
                SettingsCard {
                    var selectedFileType by remember { mutableStateOf(InternalFileHandleType.entries.first()) }
                    var expanded by remember { mutableStateOf(false) }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ExposedDropdownMenuBox(
                            expanded = expanded,
                            onExpandedChange = { expanded = it },
                            modifier = Modifier.weight(1f)
                        ) {
                            OutlinedTextField(
                                value = translation.getOrNull("debug_file_${selectedFileType.name.lowercase()}") ?: selectedFileType.fileName,
                                onValueChange = {},
                                readOnly = true,
                                singleLine = true,
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                            )
                            ExposedDropdownMenu(
                                expanded = expanded,
                                onDismissRequest = { expanded = false }
                            ) {
                                InternalFileHandleType.entries.forEach { fileType ->
                                    DropdownMenuItem(
                                        text = { Text(translation.getOrNull("debug_file_${fileType.name.lowercase()}") ?: fileType.fileName) },
                                        onClick = {
                                            selectedFileType = fileType
                                            expanded = false
                                        }
                                    )
                                }
                            }
                        }
                        FilledTonalButton(
                            onClick = {
                                runCatching {
                                    scope.launch { selectedFileType.resolve(context.androidContext).delete() }
                                }.onSuccess {
                                    context.shortToast(translation["success_toast"])
                                }
                            }
                        ) {
                            Icon(Icons.Filled.DeleteSweep, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(translation["clear_button"] ?: "Clear")
                        }
                    }

                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))

                    PreferenceToggle(
                        sharedPreferences = context.sharedPreferences,
                        key = "test_mode",
                        text = translation["test_mode_label"] ?: "PurrAura Test Mode",
                        defaultValue = true,
                        confirmDisableTitle = translation["purr_aura_disable_title"],
                        confirmDisableText = translation["purr_aura_disable_text"]
                    )
                    PreferenceToggle(
                        sharedPreferences = context.sharedPreferences,
                        key = "disable_feature_loading",
                        text = translation["disable_feature_loading_label"] ?: "Disable Feature Loading"
                    )
                    PreferenceToggle(
                        sharedPreferences = context.sharedPreferences,
                        key = "disable_mapper",
                        text = translation["disable_auto_mapper_label"] ?: "Disable Auto Mapper"
                    )
                    PreferenceToggle(
                        sharedPreferences = context.sharedPreferences,
                        key = "disable_bypass_indicator",
                        text = translation["disable_bypass_indicator_label"] ?: "Disable Bypass Indicator"
                    )
                    PreferenceToggle(
                        sharedPreferences = context.sharedPreferences,
                        key = "disable_cant_login_button",
                        text = translation.getOrNull("disable_cant_login_button_label") ?: "Hide \"Can't Log In\" Button"
                    )
                }
            }

            item { Spacer(Modifier.height(12.dp)) }
        }
    }
}
