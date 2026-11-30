package me.eternal.purrfect.ui.manager.pages.tracker

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Rule
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoGraph
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.Store
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.navigation.NavBackStackEntry
import kotlinx.coroutines.launch
import me.eternal.purrfect.common.ui.rememberAsyncMutableState
import me.eternal.purrfect.common.ui.rememberAsyncMutableStateList
import me.eternal.purrfect.common.ui.rememberAsyncUpdateDispatcher
import me.eternal.purrfect.common.ui.theme.LocalPurrfectSkin
import me.eternal.purrfect.common.util.snap.BitmojiSelfie
import me.eternal.purrfect.storage.*
import me.eternal.purrfect.ui.manager.Routes
import me.eternal.purrfect.ui.manager.components.AestheticDialog
import me.eternal.purrfect.ui.manager.components.AestheticEmptyState
import me.eternal.purrfect.ui.util.ActivityLauncherHelper
import me.eternal.purrfect.ui.util.coil.BitmojiImage
import me.eternal.purrfect.ui.util.openFile
import me.eternal.purrfect.ui.util.purrfectSwitchColors

internal object TrackerSkinPalette {
    val glowPrimary: Color @Composable get() = LocalPurrfectSkin.current.glowPrimary
    val glowSecondary: Color @Composable get() = LocalPurrfectSkin.current.glowSecondary
    val backgroundGradient: Brush @Composable get() = LocalPurrfectSkin.current.backgroundGradient
    val cardOverlay: Brush @Composable get() = LocalPurrfectSkin.current.cardOverlay
    val textPrimary: Color @Composable get() = LocalPurrfectSkin.current.textPrimary
    val textSecondary: Color @Composable get() = LocalPurrfectSkin.current.textSecondary
    val cardOverlayColor: Color @Composable get() = LocalPurrfectSkin.current.cardOverlayColor
}

@OptIn(ExperimentalFoundationApi::class)
class FriendTrackerManagerRoot : Routes.Route() {
    enum class FilterType {
        CONVERSATION, USERNAME, EVENT
    }

    override val translation by lazy { context.translation.getCategory("manager.friend_tracker") }
    internal val titles by lazy {
        listOf(
            translation["rules_tab"],
            translation["logs_tab"]
        )
    }
    internal var currentPage by mutableIntStateOf(0)
    internal lateinit var logDeleteAction: () -> Unit
    internal lateinit var exportAction: () -> Unit

    override val topBarActions: @Composable RowScope.() -> Unit = {
        var showExportDialog by remember { mutableStateOf(false) }
        var showSingleExportDialog by remember { mutableStateOf(false) }
        var showImportDialog by remember { mutableStateOf(false) }
        var showInvalidImportTypeDialog by remember { mutableStateOf(false) }

        if (showExportDialog) {
            AestheticDialog(
                onDismissRequest = { showExportDialog = false },
                title = translation["export_dialog_title"],
                text = translation["export_logs_dialog_confirm_text"],
                icon = Icons.Default.SaveAlt,
                confirmButtonText = translation["bulk_export_button"],
                onConfirm = {
                    showExportDialog = false
                    routes.friendTrackerConfigExport.navigate()
                },
                dismissButtonText = translation["individual_export_button"],
                onDismiss = {
                    showExportDialog = false
                    showSingleExportDialog = true
                },
                opaque = true,
                showCloseButton = false
            )
        }

        if (showSingleExportDialog) {
            val rules = rememberAsyncMutableStateList(defaultValue = emptyList()) {
                context.database.getTrackerRulesDesc()
            }
            SelectRuleDialog(
                onDismissRequest = { showSingleExportDialog = false },
                rules = rules,
                onRuleSelected = { rule ->
                    showSingleExportDialog = false
                    routes.friendTrackerConfigExport.navigate {
                        this["rule_id"] = rule.id.toString()
                    }
                },
                translation = translation
            )
        }

        fun handleImport(type: me.eternal.purrfect.common.data.ExportType) {
            routes.activityLauncher.openFile("application/json") { uri ->
                runCatching {
                    val content = context.androidContext.contentResolver.openInputStream(android.net.Uri.parse(uri))?.use {
                        it.readBytes().toString(Charsets.UTF_8)
                    } ?: return@runCatching
                    val exportedData = context.gson.fromJson(content, me.eternal.purrfect.common.data.ExportedTrackerData::class.java)
                    if (exportedData.type != type) {
                        showInvalidImportTypeDialog = true
                        return@runCatching
                    }
                    routes.friendTrackerConfigJsonForImport = content
                    routes.friendTrackerConfigImport.navigate()
                }.onFailure {
                    context.longToast(
                        translation.format("read_file_failed_toast", "message" to (it.message ?: ""))
                    )
                }
            }
        }

        if (showInvalidImportTypeDialog) {
            AlertDialog(
                onDismissRequest = { showInvalidImportTypeDialog = false },
                title = { Text(translation["invalid_import_type_dialog_title"]) },
                text = { Text(translation["invalid_import_type_dialog_text"]) },
                confirmButton = {
                    Button(onClick = { showInvalidImportTypeDialog = false }) {
                        Text(translation["button.ok"])
                    }
                }
            )
        }

        if (showImportDialog) {
            AestheticDialog(
                onDismissRequest = { showImportDialog = false },
                title = translation["import_dialog_title"],
                text = translation["import_dialog_subtitle"] ?: translation["import_dialog_title"],
                icon = Icons.Default.FolderOpen,
                confirmButtonText = translation["bulk_import_button"],
                onConfirm = {
                    showImportDialog = false
                    handleImport(me.eternal.purrfect.common.data.ExportType.BULK)
                },
                dismissButtonText = translation["individual_import_button"],
                onDismiss = {
                    showImportDialog = false
                    handleImport(me.eternal.purrfect.common.data.ExportType.SINGLE)
                },
                opaque = true,
                showCloseButton = false
            )
        }

        if (currentPage == 0) {
            IconButton(onClick = { showImportDialog = true }) {
                Icon(
                    imageVector = Icons.Default.FolderOpen,
                    contentDescription = translation["import_button_description"]
                )
            }
            IconButton(onClick = { showExportDialog = true }) {
                Icon(
                    imageVector = Icons.Default.SaveAlt,
                    contentDescription = translation["export_button_description"]
                )
            }
        }
    }

    internal lateinit var activityLauncherHelper: ActivityLauncherHelper

    override val init: () -> Unit = {
        activityLauncherHelper = ActivityLauncherHelper(context.activity!!)
    }

    override val floatingActionButton: @Composable () -> Unit = {
        when (currentPage) {
            1 -> {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    horizontalAlignment = Alignment.End
                ) {
                    ExtendedFloatingActionButton(
                        onClick = { context.coroutineScope.launch { exportAction() } },
                        icon = { Icon(Icons.Default.SaveAlt, contentDescription = null) },
                        text = { Text(translation["export_button"]) },
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    ExtendedFloatingActionButton(
                        onClick = { context.coroutineScope.launch { logDeleteAction() } },
                        icon = { Icon(Icons.Default.DeleteOutline, contentDescription = null) },
                        text = { Text(translation["delete_button"]) },
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer
                    )
                }
            }
            0 -> {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    horizontalAlignment = Alignment.End
                ) {
                    ExtendedFloatingActionButton(
                        onClick = { routes.friendTrackerCatalog.navigate() },
                        icon = { Icon(Icons.Default.Store, contentDescription = null) },
                        text = { Text(translation["catalog_button"]) },
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    ExtendedFloatingActionButton(
                        onClick = { routes.editRule.navigate() },
                        icon = { Icon(Icons.Default.Add, contentDescription = null) },
                        text = { Text(translation["add_rule_button"]) },
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }
        }
    }

    @Composable
    internal fun ConfigRulesTab() {
        val updateRules = rememberAsyncUpdateDispatcher()
        val rules = rememberAsyncMutableStateList(defaultValue = listOf(), updateDispatcher = updateRules) {
            context.database.getTrackerRulesDesc()
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 12.dp,
                end = 12.dp,
                top = 12.dp,
                bottom = routes.bottomPadding + 140.dp
            ),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (rules.isEmpty()) {
                item {
                    AestheticEmptyState(
                        icon = Icons.Filled.AutoGraph,
                        title = translation["no_rules_found"],
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 36.dp)
                    )
                }
            }
            items(rules, key = { it.id }) { rule ->
                val ruleName by rememberAsyncMutableState(defaultValue = rule.name) {
                    context.database.getTrackerRule(rule.id)?.name ?: translation["empty_rule_name"]
                }
                val eventCount by rememberAsyncMutableState(defaultValue = 0) {
                    context.database.getTrackerEvents(rule.id).size
                }
                val scopeCount by rememberAsyncMutableState(defaultValue = 0) {
                    context.database.getRuleTrackerScopes(rule.id).size
                }
                var enabled by rememberAsyncMutableState(defaultValue = rule.enabled) {
                    context.database.getTrackerRule(rule.id)?.enabled ?: false
                }

                ElevatedCard(
                    onClick = {
                        routes.editRule.navigate {
                            this["rule_id"] = rule.id.toString()
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            modifier = Modifier.size(44.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.Rule,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                            }
                        }

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = ruleName,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = buildString {
                                    append(eventCount)
                                    append(" ")
                                    append(translation["events_suffix"])
                                    if (scopeCount > 0) {
                                        append(" • ")
                                        append(scopeCount)
                                        append(" ")
                                        append(translation["scopes_suffix"])
                                    }
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (scopeCount > 0) {
                                val scopesBitmoji = rememberAsyncMutableStateList(defaultValue = emptyList()) {
                                    context.database.getRuleTrackerScopes(rule.id, limit = 8).mapNotNull {
                                        context.database.getFriendInfo(it.key)?.let { friend ->
                                            friend.selfieId to friend.bitmojiId
                                        }
                                    }
                                }
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy((-8).dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    scopesBitmoji.take(4).forEach { friend ->
                                        BitmojiImage(
                                            size = 30,
                                            modifier = Modifier
                                                .border(
                                                    BorderStroke(1.dp, MaterialTheme.colorScheme.surface),
                                                    CircleShape
                                                )
                                                .background(MaterialTheme.colorScheme.surfaceVariant, CircleShape)
                                                .clip(CircleShape),
                                            context = context,
                                            url = BitmojiSelfie.getBitmojiSelfie(
                                                friend.first,
                                                friend.second,
                                                BitmojiSelfie.BitmojiSelfieType.NEW_THREE_D
                                            ),
                                        )
                                    }
                                    if (scopeCount > scopesBitmoji.size) {
                                        Surface(
                                            shape = CircleShape,
                                            color = MaterialTheme.colorScheme.surfaceContainerHighest
                                        ) {
                                            Text(
                                                text = "+${scopeCount - scopesBitmoji.size}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        Switch(
                            checked = enabled,
                            onCheckedChange = {
                                enabled = it
                                context.database.setTrackerRuleState(rule.id, it)
                            },
                            colors = purrfectSwitchColors()
                        )
                    }
                }
            }
        }
    }

    @Composable
    internal fun FriendTrackerScreen(nav: NavBackStackEntry) {
        val coroutineScope = rememberCoroutineScope()
        val pagerState = rememberPagerState(initialPage = 0) { titles.size }
        currentPage = pagerState.currentPage

        Column(modifier = Modifier.fillMaxSize()) {
            TabRow(
                selectedTabIndex = pagerState.currentPage,
                containerColor = MaterialTheme.colorScheme.surface
            ) {
                titles.forEachIndexed { index, text ->
                    Tab(
                        selected = pagerState.currentPage == index,
                        onClick = { coroutineScope.launch { pagerState.animateScrollToPage(index) } },
                        text = { Text(text = text) }
                    )
                }
            }

            HorizontalPager(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                state = pagerState
            ) { page ->
                when (page) {
                    1 -> LogsTab(
                        context = context,
                        activityLauncherHelper = activityLauncherHelper,
                        deleteAction = { logDeleteAction = it },
                        exportAction = { exportAction = it },
                        bottomPadding = routes.bottomPadding
                    )
                    0 -> ConfigRulesTab()
                }
            }
        }
    }

    override val content: @Composable (NavBackStackEntry) -> Unit = { nav ->
        FriendTrackerScreen(nav)
    }
}

@Composable
private fun SelectRuleDialog(
    onDismissRequest: () -> Unit,
    rules: List<me.eternal.purrfect.common.data.TrackerRule>,
    onRuleSelected: (me.eternal.purrfect.common.data.TrackerRule) -> Unit,
    translation: me.eternal.purrfect.common.bridge.wrapper.LocaleWrapper
) {
    Dialog(onDismissRequest = onDismissRequest) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = translation["manager.friend_tracker.select_rule_to_export_title"] ?: "Select Rule",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold
                )
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.heightIn(max = 360.dp)
                ) {
                    items(rules) { rule ->
                        ElevatedCard(
                            onClick = { onRuleSelected(rule) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = rule.name,
                                modifier = Modifier.padding(16.dp),
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
                TextButton(onClick = onDismissRequest) {
                    Text(translation["button.cancel"] ?: "Cancel")
                }
            }
        }
    }
}
