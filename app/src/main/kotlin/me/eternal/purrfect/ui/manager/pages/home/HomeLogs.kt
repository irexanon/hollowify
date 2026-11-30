package me.eternal.purrfect.ui.manager.pages.home

import android.net.Uri
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavBackStackEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.eternal.purrfect.LogLine
import me.eternal.purrfect.LogReader
import me.eternal.purrfect.common.TargetApp
import me.eternal.purrfect.common.logger.LogChannel
import me.eternal.purrfect.common.logger.LogLevel
import me.eternal.purrfect.common.util.ktx.copyToClipboard
import me.eternal.purrfect.ui.manager.Routes
import me.eternal.purrfect.ui.manager.components.AestheticEmptyState
import me.eternal.purrfect.ui.util.ActivityLauncherHelper
import me.eternal.purrfect.ui.util.saveFile

class HomeLogs : Routes.Route() {
    internal val logListState = LazyListState()
    internal lateinit var activityLauncherHelper: ActivityLauncherHelper
    private var showFilterDialog by mutableStateOf(false)
    private var refreshTick by mutableIntStateOf(0)

    enum class LevelFilter(val label: String) {
        ALL("All"),
        ERRORS("Errors"),
        WARNINGS("Warnings"),
        INFO("Info")
    }

    enum class LogCategory(val translationKey: String, val fallbackLabel: String, val tags: List<String>) {
        CORE("log_category_core", "Core", listOf("core", "hook", "module", "mappings")),
        AUTO_OPEN("log_category_auto_open", "Auto-Open", listOf("autoopenengine", "autoopen")),
        MEDIA("log_category_media", "Media", listOf("downloader", "ffmpeg", "media", "video")),
        BRIDGE("log_category_bridge", "Bridge", listOf("messagingbridge", "bridge", "ipc")),
        SYSTEM("log_category_system", "System", listOf("systemguard", "thermal", "battery", "wakelock")),
        TRACKER("log_category_tracker", "Tracker", listOf("tracker", "friendtracker")),
        CONTINUOUS_SEND("log_category_continuous_send", "Continuous Send", listOf("continuoussend", "sendoverride", "scheduledsend"))
    }

    val enabledCategories = mutableStateMapOf<LogCategory, Boolean>().apply {
        LogCategory.entries.forEach { put(it, true) }
    }

    private companion object {
        val NOISY_SYSTEM_TAGS = setOf(
            "fa", "fa-svc", "firebaseanalytics", "firebase", "firebaseapp",
            "gmsclient", "dynamitemodule", "trafficstats", "chromium",
            "ads", "admob", "measurement", "appmeasurement"
        )
    }

    override val init: () -> Unit = {
        activityLauncherHelper = ActivityLauncherHelper(context.activity!!)
    }

    private fun clearLogsAndReload() {
        context.coroutineScope.launch {
            context.log.clearLogs()
            withContext(Dispatchers.Main) {
                refreshTick++
            }
        }
    }

    private fun exportLogs() {
        val prefix = when (context.activeTargetApp) {
            TargetApp.REDDIT -> "purrfectreddit"
            TargetApp.INSTAGRAM -> "purrfectinsta"
            TargetApp.WHATSAPP -> "purrfectwa"
            TargetApp.SNAPCHAT -> "purrfectsnap"
        }
        activityLauncherHelper.saveFile("$prefix-logs-${System.currentTimeMillis()}.zip", "application/zip") { uri ->
            context.coroutineScope.launch {
                context.shortToast(translation.getOrNull("saving_logs_toast") ?: "Saving logs...")
                context.androidContext.contentResolver.openOutputStream(Uri.parse(uri))?.use {
                    runCatching {
                        context.log.exportLogsToZip(it, context.activeTargetApp)
                        context.longToast(translation.getOrNull("saved_logs_success_toast") ?: "Logs saved successfully")
                    }.onFailure { error ->
                        context.longToast(translation.getOrNull("saved_logs_failure_toast") ?: "Failed to save logs")
                        context.log.error("Failed to save logs to $uri!", error)
                    }
                }
            }
        }
    }

    override val topBarActions: @Composable (RowScope.() -> Unit) = {
        var showDropDown by remember { mutableStateOf(false) }
        IconButton(
            onClick = { showFilterDialog = true },
            modifier = Modifier.testTag("logs_category_filter_button")
        ) {
            Icon(Icons.Filled.FilterList, contentDescription = "Filter Categories")
        }
        IconButton(
            onClick = { refreshTick++ },
            modifier = Modifier.testTag("logs_refresh_button")
        ) {
            Icon(Icons.Filled.Refresh, contentDescription = "Refresh Logs")
        }
        Box {
            IconButton(
                onClick = { showDropDown = true },
                modifier = Modifier.testTag("logs_more_button")
            ) {
                Icon(Icons.Filled.MoreVert, contentDescription = "More")
            }
            DropdownMenu(
                expanded = showDropDown,
                onDismissRequest = { showDropDown = false }
            ) {
                DropdownMenuItem(
                    text = { Text(translation.getOrNull("export_logs_button") ?: "Export Logs") },
                    leadingIcon = { Icon(Icons.Filled.Download, contentDescription = null) },
                    onClick = {
                        exportLogs()
                        showDropDown = false
                    }
                )
                DropdownMenuItem(
                    text = { Text(translation.getOrNull("clear_logs_button") ?: "Clear Logs") },
                    leadingIcon = { Icon(Icons.Filled.DeleteSweep, contentDescription = null) },
                    onClick = {
                        clearLogsAndReload()
                        showDropDown = false
                    }
                )
            }
        }
    }

    override val floatingActionButton: @Composable () -> Unit = {
        val coroutineScope = rememberCoroutineScope()
        val firstVisibleItem by remember { derivedStateOf { logListState.firstVisibleItemIndex } }
        val layoutInfo by remember { derivedStateOf { logListState.layoutInfo } }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalIconButton(
                onClick = { coroutineScope.launch { logListState.scrollToItem(0) } },
                enabled = firstVisibleItem != 0
            ) {
                Icon(Icons.Filled.KeyboardDoubleArrowUp, contentDescription = "Scroll to top")
            }
            FilledTonalIconButton(
                onClick = {
                    coroutineScope.launch {
                        val lastIndex = (logListState.layoutInfo.totalItemsCount - 1).coerceAtLeast(0)
                        logListState.scrollToItem(lastIndex)
                    }
                },
                enabled = layoutInfo.totalItemsCount > 0 &&
                    layoutInfo.visibleItemsInfo.lastOrNull()?.index != layoutInfo.totalItemsCount - 1
            ) {
                Icon(Icons.Filled.KeyboardDoubleArrowDown, contentDescription = "Scroll to bottom")
            }
        }
    }

    private fun getCategoryForLog(line: LogLine): LogCategory? {
        val tag = line.tag.lowercase()
        val message = line.message.lowercase()
        return LogCategory.entries.find { category ->
            category.tags.any { tag.contains(it) || message.contains("[$it]") }
        }
    }

    private fun isNoisySystemLog(line: LogLine): Boolean {
        if (line.logLevel == LogLevel.ERROR || line.logLevel == LogLevel.ASSERT) return false
        val tag = line.tag.trim().lowercase()
        val msg = line.message.lowercase()
        return tag in NOISY_SYSTEM_TAGS ||
            msg.contains("app measurement") ||
            msg.contains("adb shell setprop log.tag.fa") ||
            msg.contains("debug.firebase.analytics")
    }

    private fun shouldHideLog(line: LogLine): Boolean {
        if (!context.log.isLogForTarget(line, context.activeTargetApp)) return true
        val category = getCategoryForLog(line)
        if (category != null && enabledCategories[category] == false) return true
        val message = line.message.lowercase()
        val tag = line.tag.lowercase()
        return message.startsWith("blocked ep") ||
            message.startsWith("allowed ep") ||
            message.startsWith("blocked call") ||
            message.contains("detection keyword matched") ||
            message.startsWith("enc:v1:") ||
            message.contains("endpointsblocker") ||
            tag.contains("endpointsblocker") ||
            message.contains("securityfeatures") ||
            tag.contains("securityfeatures")
    }

    private fun levelShortLabel(logLevel: LogLevel): String = when (logLevel) {
        LogLevel.ERROR, LogLevel.ASSERT -> "ERROR"
        LogLevel.WARN -> "WARN"
        LogLevel.INFO -> "INFO"
        LogLevel.DEBUG -> "DEBUG"
        LogLevel.VERBOSE -> "VERB"
    }

    private fun formatShortTime(dateTime: String): String {
        val spaceIdx = dateTime.indexOf(' ')
        return if (spaceIdx in 0 until dateTime.lastIndex) {
            dateTime.substring(spaceIdx + 1)
        } else {
            dateTime
        }
    }

    private fun friendlyTag(tag: String): String {
        val channelName = LogChannel.fromChannel(tag)?.shortName ?: tag
        return when (channelName.lowercase()) {
            "manager" -> "Manager"
            "core" -> "Core"
            "xposed" -> "Xposed"
            else -> channelName
        }
    }

    @Composable
    private fun levelBadgeColors(logLevel: LogLevel): Pair<Color, Color> = when (logLevel) {
        LogLevel.ERROR, LogLevel.ASSERT -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
        LogLevel.WARN -> MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
        LogLevel.INFO -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
        LogLevel.DEBUG, LogLevel.VERBOSE -> MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
    }

    override val content: @Composable (NavBackStackEntry) -> Unit = {
        val coroutineScope = rememberCoroutineScope()
        val composeContext = LocalContext.current
        var logReader by remember { mutableStateOf<LogReader?>(null) }
        val allTargetLogs = remember { mutableStateListOf<LogLine>() }
        var isLoading by remember { mutableStateOf(false) }

        var selectedLevel by remember { mutableStateOf(LevelFilter.ALL) }
        var hideSystemNoise by remember { mutableStateOf(true) }
        var searchQuery by remember { mutableStateOf("") }
        val expandedEntries = remember { mutableStateMapOf<String, Boolean>() }

        val activeTargetLabel = when (context.activeTargetApp) {
            TargetApp.SNAPCHAT -> "Snapchat"
            TargetApp.INSTAGRAM -> "Instagram"
            TargetApp.REDDIT -> "Reddit"
            TargetApp.WHATSAPP -> "WhatsApp"
        }

        val cleanedLogs by remember(hideSystemNoise) {
            derivedStateOf {
                if (hideSystemNoise) allTargetLogs.filterNot(::isNoisySystemLog)
                else allTargetLogs.toList()
            }
        }

        val errorCount by remember {
            derivedStateOf { cleanedLogs.count { it.logLevel == LogLevel.ERROR || it.logLevel == LogLevel.ASSERT } }
        }
        val warnCount by remember {
            derivedStateOf { cleanedLogs.count { it.logLevel == LogLevel.WARN } }
        }

        val displayedLogs by remember(selectedLevel, searchQuery) {
            derivedStateOf {
                val query = searchQuery.trim().lowercase()
                cleanedLogs.filter { line ->
                    val matchesLevel = when (selectedLevel) {
                        LevelFilter.ALL -> true
                        LevelFilter.ERRORS -> line.logLevel == LogLevel.ERROR || line.logLevel == LogLevel.ASSERT
                        LevelFilter.WARNINGS -> line.logLevel == LogLevel.WARN
                        LevelFilter.INFO -> line.logLevel == LogLevel.INFO
                    }
                    if (!matchesLevel) return@filter false
                    if (query.isEmpty()) return@filter true
                    line.tag.lowercase().contains(query) ||
                        friendlyTag(line.tag).lowercase().contains(query) ||
                        line.message.lowercase().contains(query)
                }
            }
        }

        fun loadLogs() {
            isLoading = true
            coroutineScope.launch(Dispatchers.IO) {
                val readerResult = runCatching {
                    context.log.newReader { line ->
                        if (shouldHideLog(line)) return@newReader
                        coroutineScope.launch(Dispatchers.Main) {
                            allTargetLogs.add(line)
                        }
                    }
                }
                readerResult.onFailure {
                    context.longToast(translation.getOrNull("read_logs_failed_toast") ?: "Failed to read logs")
                }
                val reader = readerResult.getOrNull()
                val filtered = reader?.let { r ->
                    (0 until r.lineCount).mapNotNull { idx ->
                        r.getLogLine(idx)?.takeUnless(::shouldHideLog)
                    }
                } ?: emptyList()

                withContext(Dispatchers.Main) {
                    logReader = reader
                    allTargetLogs.clear()
                    allTargetLogs.addAll(filtered)
                    isLoading = false
                }
            }
        }

        LaunchedEffect(refreshTick, context.activeTargetApp) {
            loadLogs()
        }

        LaunchedEffect(displayedLogs.size, isLoading) {
            if (!isLoading && displayedLogs.isNotEmpty() && searchQuery.isBlank() && selectedLevel == LevelFilter.ALL) {
                logListState.scrollToItem((displayedLogs.size - 1).coerceAtLeast(0))
            }
        }

        if (showFilterDialog) {
            AlertDialog(
                onDismissRequest = { showFilterDialog = false },
                title = { Text(translation.getOrNull("filter_logs_title") ?: "Filter Log Categories") },
                text = {
                    Column {
                        LogCategory.entries.forEach { category ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        enabledCategories[category] = !(enabledCategories[category] ?: true)
                                        loadLogs()
                                    }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = enabledCategories[category] == true,
                                    onCheckedChange = { checked ->
                                        enabledCategories[category] = checked
                                        loadLogs()
                                    }
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(translation.getOrNull(category.translationKey) ?: category.fallbackLabel)
                            }
                        }
                    }
                },
                confirmButton = {
                    Button(onClick = { showFilterDialog = false }) {
                        Text(translation.getOrNull("filter_logs_done_button") ?: "Done")
                    }
                }
            )
        }

        Column(modifier = Modifier.fillMaxSize()) {
            // Summary + Search + Quick Filter Controls
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Status summary line
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "$activeTargetLabel Logs",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant
                    ) {
                        Text(
                            text = "${displayedLogs.size} shown",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                    if (errorCount > 0) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.errorContainer
                        ) {
                            Text(
                                text = "$errorCount err",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                    if (warnCount > 0) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.tertiaryContainer
                        ) {
                            Text(
                                text = "$warnCount warn",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                }

                // Inline Search Bar
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("logs_search_input"),
                    placeholder = { Text("Search tags, hooks, or errors...") },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Filled.Close, contentDescription = "Clear search", modifier = Modifier.size(18.dp))
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    textStyle = MaterialTheme.typography.bodyMedium
                )

                // Quick Level & Noise Filter Chips
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LevelFilter.entries.forEach { filter ->
                        item(key = "filter_${filter.name}") {
                            val badgeCount = when (filter) {
                                LevelFilter.ERRORS -> errorCount
                                LevelFilter.WARNINGS -> warnCount
                                else -> 0
                            }
                            val label = if (badgeCount > 0) "${filter.label} ($badgeCount)" else filter.label
                            FilterChip(
                                selected = selectedLevel == filter,
                                onClick = { selectedLevel = filter },
                                label = { Text(label) },
                                modifier = Modifier.testTag("logs_filter_${filter.name.lowercase()}")
                            )
                        }
                    }
                    item(key = "filter_hide_noise") {
                        FilterChip(
                            selected = hideSystemNoise,
                            onClick = { hideSystemNoise = !hideSystemNoise },
                            label = { Text("Hide System Noise") },
                            leadingIcon = if (hideSystemNoise) {
                                { Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                            } else null,
                            modifier = Modifier.testTag("logs_hide_noise_chip")
                        )
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                if (isLoading && displayedLogs.isEmpty()) {
                    CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                } else if (displayedLogs.isEmpty() && logReader != null) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        AestheticEmptyState(
                            icon = if (selectedLevel == LevelFilter.ERRORS) Icons.Outlined.CheckCircle else Icons.Outlined.Info,
                            title = when {
                                searchQuery.isNotBlank() -> "No matching logs"
                                selectedLevel == LevelFilter.ERRORS -> "No errors found"
                                selectedLevel == LevelFilter.WARNINGS -> "No warnings found"
                                else -> translation.getOrNull("no_logs_hint") ?: "No logs available"
                            },
                            subtitle = when {
                                searchQuery.isNotBlank() -> "Try a different keyword or clear the search bar."
                                hideSystemNoise && allTargetLogs.isNotEmpty() -> "System noise is hidden. Tap \"Hide System Noise\" to view raw app logs."
                                else -> translation.getOrNull("refresh_hint") ?: "Trigger an action or tap Refresh to load new entries."
                            }
                        )
                    }
                } else {
                    LazyColumn(
                        state = logListState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 84.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        itemsIndexed(
                            items = displayedLogs,
                            key = { idx, line -> "${idx}_${line.dateTime}_${line.tag}_${line.logLevel}" }
                        ) { idx, line ->
                            val entryKey = "${idx}_${line.dateTime}_${line.tag}"
                            val isExpanded = expandedEntries[entryKey] == true
                            val (badgeBg, badgeFg) = levelBadgeColors(line.logLevel)
                            val isError = line.logLevel == LogLevel.ERROR || line.logLevel == LogLevel.ASSERT
                            val isWarn = line.logLevel == LogLevel.WARN

                            val cardColors = when {
                                isError -> CardDefaults.outlinedCardColors(
                                    containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.22f)
                                )
                                isWarn -> CardDefaults.outlinedCardColors(
                                    containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.18f)
                                )
                                else -> CardDefaults.outlinedCardColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                                )
                            }
                            val cardBorder = when {
                                isError -> BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f))
                                isWarn -> BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.4f))
                                else -> BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                            }

                            val fullCopyText = "[${line.dateTime}] [${levelShortLabel(line.logLevel)}] [${line.tag}] ${line.message.replace("\r", "")}"

                            OutlinedCard(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .animateContentSize()
                                    .pointerInput(entryKey) {
                                        detectTapGestures(
                                            onTap = {
                                                expandedEntries[entryKey] = !isExpanded
                                            },
                                            onLongPress = {
                                                composeContext.copyToClipboard(fullCopyText)
                                                context.shortToast("Copied log entry")
                                            }
                                        )
                                    },
                                shape = RoundedCornerShape(12.dp),
                                colors = cardColors,
                                border = cardBorder
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = badgeBg
                                        ) {
                                            Text(
                                                text = levelShortLabel(line.logLevel),
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = badgeFg,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                        Text(
                                            text = friendlyTag(line.tag),
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Text(
                                            text = if (isExpanded) line.dateTime else formatShortTime(line.dateTime),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }

                                    Text(
                                        text = line.message.replace("\r", "").trim(),
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            fontFamily = if (isExpanded) FontFamily.Monospace else FontFamily.Default,
                                            lineHeight = 18.sp
                                        ),
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = if (isExpanded) Int.MAX_VALUE else 4,
                                        overflow = TextOverflow.Ellipsis
                                    )

                                    if (isExpanded) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.End
                                        ) {
                                            TextButton(
                                                onClick = {
                                                    composeContext.copyToClipboard(fullCopyText)
                                                    context.shortToast("Copied log entry")
                                                },
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                                            ) {
                                                Icon(
                                                    Icons.Outlined.ContentCopy,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                                Spacer(Modifier.width(6.dp))
                                                Text("Copy Entry", style = MaterialTheme.typography.labelMedium)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
