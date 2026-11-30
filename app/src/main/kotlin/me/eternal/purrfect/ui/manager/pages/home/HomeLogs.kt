package me.eternal.purrfect.ui.manager.pages.home

import android.net.Uri
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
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
    internal val aiTerminalListState = LazyListState()
    internal lateinit var activityLauncherHelper: ActivityLauncherHelper
    private var showFilterDialog by mutableStateOf(false)
    private var refreshTick by mutableIntStateOf(0)
    private var activeTab by mutableStateOf(LoggerTab.SYSTEM)

    enum class LoggerTab {
        SYSTEM,
        AI_TERMINAL
    }

    enum class LevelFilter(val label: String) {
        ALL("All"),
        ERRORS("Errors"),
        WARNINGS("Warnings"),
        INFO("Info")
    }

    enum class LogCategory(val translationKey: String, val fallbackLabel: String, val tags: List<String>) {
        CORE("log_category_core", "Core", listOf("core", "hook", "module", "mappings")),
        AI_AUTO_REPLY("log_category_ai_auto_reply", "AI Auto Reply", listOf("autoreplyai", "autoreply")),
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

        // Authentic Ubuntu / Linux dark terminal palette
        val TERM_BG = Color(0xFF0D1117)
        val TERM_HEADER_BG = Color(0xFF161B22)
        val TERM_BORDER = Color(0xFF30363D)
        val TERM_TEXT = Color(0xFFE6EDF3)
        val TERM_MUTED = Color(0xFF8B949E)
        val TERM_GREEN = Color(0xFF39D353)
        val TERM_EMERALD = Color(0xFF2EA043)
        val TERM_BLUE = Color(0xFF58A6FF)
        val TERM_CYAN = Color(0xFF79C0FF)
        val TERM_PURPLE = Color(0xFFD2A8FF)
        val TERM_PINK = Color(0xFFF778BA)
        val TERM_AMBER = Color(0xFFE3B341)
        val TERM_RED = Color(0xFFF85149)
        val TERM_PROMPT_GREEN = Color(0xFF7EE787)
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
        if (activeTab == LoggerTab.SYSTEM) {
            IconButton(
                onClick = { showFilterDialog = true },
                modifier = Modifier.testTag("logs_category_filter_button")
            ) {
                Icon(Icons.Filled.FilterList, contentDescription = "Filter Categories")
            }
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
        val currentState = if (activeTab == LoggerTab.AI_TERMINAL) aiTerminalListState else logListState
        val firstVisibleItem by remember(currentState) { derivedStateOf { currentState.firstVisibleItemIndex } }
        val layoutInfo by remember(currentState) { derivedStateOf { currentState.layoutInfo } }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalIconButton(
                onClick = { coroutineScope.launch { currentState.scrollToItem(0) } },
                enabled = firstVisibleItem != 0
            ) {
                Icon(Icons.Filled.KeyboardDoubleArrowUp, contentDescription = "Scroll to top")
            }
            FilledTonalIconButton(
                onClick = {
                    coroutineScope.launch {
                        val lastIndex = (currentState.layoutInfo.totalItemsCount - 1).coerceAtLeast(0)
                        currentState.scrollToItem(lastIndex)
                    }
                },
                enabled = layoutInfo.totalItemsCount > 0 &&
                    layoutInfo.visibleItemsInfo.lastOrNull()?.index != layoutInfo.totalItemsCount - 1
            ) {
                Icon(Icons.Filled.KeyboardDoubleArrowDown, contentDescription = "Scroll to bottom")
            }
        }
    }

    private fun isAiLogLine(line: LogLine): Boolean {
        val tagLower = line.tag.trim().lowercase()
        val msg = line.message
        return tagLower.contains("autoreplyai") ||
            tagLower.contains("autoreply") ||
            msg.contains("AutoReply", ignoreCase = true) ||
            msg.startsWith("[INIT]") ||
            msg.startsWith("[RECV]") ||
            msg.startsWith("[QUEUE]") ||
            msg.startsWith("[TYPING]") ||
            msg.startsWith("[VISION]") ||
            msg.startsWith("[KEY]") ||
            msg.startsWith("[API]") ||
            msg.startsWith("[SENT]") ||
            msg.startsWith("[ROLE]") ||
            msg.startsWith("[SKIP]")
    }

    private fun getCategoryForLog(line: LogLine): LogCategory? {
        val tag = line.tag.lowercase()
        val message = line.message.lowercase()
        return LogCategory.entries.find { category ->
            category.tags.any { tag.contains(it) || message.contains("[$it]") }
        }
    }

    private fun isNoisySystemLog(line: LogLine): Boolean {
        if (isAiLogLine(line)) return false
        if (line.logLevel == LogLevel.ERROR || line.logLevel == LogLevel.ASSERT) return false
        val tag = line.tag.trim().lowercase()
        val msg = line.message.lowercase()
        return tag in NOISY_SYSTEM_TAGS ||
            msg.contains("app measurement") ||
            msg.contains("adb shell setprop log.tag.fa") ||
            msg.contains("debug.firebase.analytics")
    }

    private fun shouldHideLog(line: LogLine): Boolean {
        if (isAiLogLine(line)) return false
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
            "autoreplyai" -> "AI Auto Reply"
            else -> channelName
        }
    }

    private fun resolveTerminalStageColor(stage: String, level: LogLevel): Color = when (stage.uppercase()) {
        "INIT" -> TERM_BLUE
        "RECV" -> TERM_CYAN
        "QUEUE", "TYPING" -> TERM_PURPLE
        "VISION" -> TERM_PINK
        "KEY" -> TERM_AMBER
        "API" -> TERM_GREEN
        "SENT" -> TERM_EMERALD
        "ROLE" -> Color(0xFFA5D6FF)
        "SKIP" -> TERM_MUTED
        "WARN" -> TERM_AMBER
        "ERR", "ERROR" -> TERM_RED
        else -> when (level) {
            LogLevel.ERROR, LogLevel.ASSERT -> TERM_RED
            LogLevel.WARN -> TERM_AMBER
            else -> TERM_GREEN
        }
    }

    @Composable
    private fun levelBadgeColors(logLevel: LogLevel): Pair<Color, Color> = when (logLevel) {
        LogLevel.ERROR, LogLevel.ASSERT -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
        LogLevel.WARN -> MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
        LogLevel.INFO -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
        LogLevel.DEBUG, LogLevel.VERBOSE -> MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
    }

    @Composable
    private fun AiTerminalView(
        aiLogs: List<LogLine>,
        isLoading: Boolean,
        onClearLogs: () -> Unit,
    ) {
        val composeContext = LocalContext.current
        var terminalFilter by remember { mutableStateOf("") }
        var autoFollow by remember { mutableStateOf(true) }

        val filteredAiLogs by remember(aiLogs, terminalFilter) {
            derivedStateOf {
                val q = terminalFilter.trim().lowercase()
                if (q.isEmpty()) aiLogs
                else aiLogs.filter {
                    it.message.lowercase().contains(q) ||
                        it.dateTime.lowercase().contains(q) ||
                        it.logLevel.name.lowercase().contains(q)
                }
            }
        }

        LaunchedEffect(filteredAiLogs.size, autoFollow) {
            if (autoFollow && filteredAiLogs.isNotEmpty()) {
                aiTerminalListState.scrollToItem((filteredAiLogs.size - 1).coerceAtLeast(0))
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Terminal Window Frame
            Surface(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = TERM_BG,
                border = BorderStroke(1.dp, TERM_BORDER)
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    // Authentic Ubuntu/Linux Terminal Title Bar
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(TERM_HEADER_BG)
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(Color(0xFFFF5F56))
                        )
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(Color(0xFFFFBD2E))
                        )
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF27C93F))
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "hollowify@ai-logger: ~/autoreply.log",
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold
                            ),
                            color = TERM_TEXT,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = if (autoFollow) TERM_EMERALD.copy(alpha = 0.22f) else TERM_BORDER
                        ) {
                            Text(
                                text = if (autoFollow) "LIVE • ${filteredAiLogs.size}" else "${filteredAiLogs.size} lines",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = if (autoFollow) TERM_GREEN else TERM_MUTED,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                    }

                    HorizontalDivider(color = TERM_BORDER)

                    // Compact Linux Console Toolbar (grep + FOLLOW + Copy + Clear)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFF11161D))
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "grep>",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp
                            ),
                            color = TERM_PROMPT_GREEN
                        )
                        Box(modifier = Modifier.weight(1f)) {
                            androidx.compose.foundation.text.BasicTextField(
                                value = terminalFilter,
                                onValueChange = { terminalFilter = it },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodySmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 12.sp,
                                    color = TERM_TEXT
                                ),
                                cursorBrush = androidx.compose.ui.graphics.SolidColor(TERM_GREEN),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("ai_terminal_grep_input"),
                                decorationBox = { inner ->
                                    if (terminalFilter.isEmpty()) {
                                        Text(
                                            text = "filter [KEY], [API], [ERR], name...",
                                            style = MaterialTheme.typography.bodySmall.copy(
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 11.5.sp
                                            ),
                                            color = TERM_MUTED.copy(alpha = 0.7f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    inner()
                                }
                            )
                        }
                        if (terminalFilter.isNotEmpty()) {
                            IconButton(
                                onClick = { terminalFilter = "" },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(
                                    Icons.Filled.Close,
                                    contentDescription = "Clear grep",
                                    tint = TERM_MUTED,
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                        }
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = if (autoFollow) TERM_BLUE.copy(alpha = 0.22f) else TERM_HEADER_BG,
                            border = BorderStroke(1.dp, if (autoFollow) TERM_BLUE.copy(alpha = 0.6f) else TERM_BORDER),
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { autoFollow = !autoFollow }
                                .testTag("ai_terminal_follow_toggle")
                        ) {
                            Text(
                                text = "tail -f",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = if (autoFollow) TERM_BLUE else TERM_MUTED,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp)
                            )
                        }
                        IconButton(
                            onClick = {
                                if (filteredAiLogs.isEmpty()) {
                                    context.shortToast("No AI logs to copy")
                                } else {
                                    val dump = filteredAiLogs.joinToString("\n") { line ->
                                        "${formatShortTime(line.dateTime)} ${line.message.replace("\r", "").trim()}"
                                    }
                                    composeContext.copyToClipboard(dump)
                                    context.shortToast("Copied ${filteredAiLogs.size} AI log lines")
                                }
                            },
                            modifier = Modifier
                                .size(30.dp)
                                .testTag("ai_terminal_copy_all_button")
                        ) {
                            Icon(
                                Icons.Outlined.ContentCopy,
                                contentDescription = "Copy all AI logs",
                                tint = TERM_CYAN,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        IconButton(
                            onClick = onClearLogs,
                            modifier = Modifier
                                .size(30.dp)
                                .testTag("ai_terminal_clear_button")
                        ) {
                            Icon(
                                Icons.Outlined.DeleteSweep,
                                contentDescription = "Clear logs",
                                tint = TERM_RED.copy(alpha = 0.9f),
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }

                    HorizontalDivider(color = TERM_BORDER.copy(alpha = 0.7f))

                    // Live Monospace Stream Viewport
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .background(TERM_BG)
                    ) {
                        if (isLoading && filteredAiLogs.isEmpty()) {
                            CircularProgressIndicator(
                                color = TERM_GREEN,
                                modifier = Modifier.align(Alignment.Center)
                            )
                        } else if (filteredAiLogs.isEmpty()) {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = buildAnnotatedString {
                                        withStyle(SpanStyle(color = TERM_PROMPT_GREEN, fontWeight = FontWeight.Bold)) {
                                            append("hollowify@ai-logger")
                                        }
                                        withStyle(SpanStyle(color = TERM_TEXT)) { append(":") }
                                        withStyle(SpanStyle(color = TERM_BLUE, fontWeight = FontWeight.Bold)) {
                                            append("~")
                                        }
                                        withStyle(SpanStyle(color = TERM_TEXT)) {
                                            append("$ journalctl -f -u autoreply-ai")
                                        }
                                    },
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 12.sp
                                    )
                                )
                                Text(
                                    text = if (terminalFilter.isNotBlank()) {
                                        "-- No lines matched grep \"$terminalFilter\" --"
                                    } else {
                                        "-- Listening for live AI Auto Reply events...\n-- Enable AI Auto Reply in Features -> Messaging, add your Gemini API key(s), restart Snapchat, and receive a chat message to see real-time [INIT], [RECV], [QUEUE], [KEY], [API], [SENT], [SKIP], and [ERR] logs here."
                                    },
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 11.5.sp,
                                        lineHeight = 17.sp
                                    ),
                                    color = TERM_MUTED
                                )
                            }
                        } else {
                            LazyColumn(
                                state = aiTerminalListState,
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 8.dp, bottom = 84.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                itemsIndexed(
                                    items = filteredAiLogs,
                                    key = { idx, line -> "ai_${idx}_${line.dateTime}_${line.message.hashCode()}" }
                                ) { _, line ->
                                    val cleanMsg = line.message.replace("\r", "").trim()
                                    val timeStr = formatShortTime(line.dateTime)
                                    val stageMatch = Regex("^\\[([A-Z]+)]\\s*(.*)$", RegexOption.DOT_MATCHES_ALL)
                                        .find(cleanMsg)
                                    val stage = stageMatch?.groupValues?.getOrNull(1) ?: levelShortLabel(line.logLevel)
                                    val body = stageMatch?.groupValues?.getOrNull(2) ?: cleanMsg
                                    val stageColor = resolveTerminalStageColor(stage, line.logLevel)
                                    val isError = line.logLevel == LogLevel.ERROR || line.logLevel == LogLevel.ASSERT || stage == "ERR"
                                    val isWarn = line.logLevel == LogLevel.WARN || stage == "WARN"
                                    val bodyColor = when {
                                        isError -> Color(0xFFFFA198)
                                        isWarn -> Color(0xFFF2CC60)
                                        stage == "SKIP" -> TERM_MUTED
                                        else -> TERM_TEXT
                                    }

                                    val fullCopy = "$timeStr [$stage] $body"

                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(
                                                when {
                                                    isError -> TERM_RED.copy(alpha = 0.08f)
                                                    isWarn -> TERM_AMBER.copy(alpha = 0.06f)
                                                    else -> Color.Transparent
                                                }
                                            )
                                            .pointerInput(fullCopy) {
                                                detectTapGestures(
                                                    onTap = {
                                                        composeContext.copyToClipboard(fullCopy)
                                                        context.shortToast("Copied line")
                                                    },
                                                    onLongPress = {
                                                        composeContext.copyToClipboard(fullCopy)
                                                        context.shortToast("Copied line")
                                                    }
                                                )
                                            }
                                            .padding(horizontal = 4.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            text = buildAnnotatedString {
                                                withStyle(SpanStyle(color = TERM_MUTED)) {
                                                    append(timeStr)
                                                    append(" ")
                                                }
                                                withStyle(SpanStyle(color = stageColor, fontWeight = FontWeight.Bold)) {
                                                    append("[")
                                                    append(stage)
                                                    append("] ")
                                                }
                                                withStyle(SpanStyle(color = bodyColor)) {
                                                    append(body)
                                                }
                                            },
                                            style = MaterialTheme.typography.bodySmall.copy(
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 11.5.sp,
                                                lineHeight = 16.sp
                                            )
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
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

        val aiLogs by remember {
            derivedStateOf {
                allTargetLogs.filter(::isAiLogLine)
            }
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

        LaunchedEffect(displayedLogs.size, isLoading, activeTab) {
            if (activeTab == LoggerTab.SYSTEM && !isLoading && displayedLogs.isNotEmpty() && searchQuery.isBlank() && selectedLevel == LevelFilter.ALL) {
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
            // Top Mode Switcher: System Logs | >_ AI Terminal
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (activeTab == LoggerTab.SYSTEM) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(
                        1.dp,
                        if (activeTab == LoggerTab.SYSTEM) MaterialTheme.colorScheme.primary.copy(alpha = 0.6f) else MaterialTheme.colorScheme.outlineVariant
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { activeTab = LoggerTab.SYSTEM }
                        .testTag("logs_tab_system")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            Icons.Outlined.Article,
                            contentDescription = null,
                            tint = if (activeTab == LoggerTab.SYSTEM) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "System Logs",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = if (activeTab == LoggerTab.SYSTEM) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (activeTab == LoggerTab.AI_TERMINAL) TERM_BG else MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(
                        1.dp,
                        if (activeTab == LoggerTab.AI_TERMINAL) TERM_GREEN.copy(alpha = 0.7f) else MaterialTheme.colorScheme.outlineVariant
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { activeTab = LoggerTab.AI_TERMINAL }
                        .testTag("logs_tab_ai_terminal")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = ">_",
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.ExtraBold
                            ),
                            color = if (activeTab == LoggerTab.AI_TERMINAL) TERM_GREEN else MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "AI Logging",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = if (activeTab == LoggerTab.AI_TERMINAL) TERM_TEXT else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (aiLogs.isNotEmpty()) {
                            Spacer(Modifier.width(6.dp))
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = if (activeTab == LoggerTab.AI_TERMINAL) TERM_EMERALD.copy(alpha = 0.3f) else MaterialTheme.colorScheme.primaryContainer
                            ) {
                                Text(
                                    text = aiLogs.size.toString(),
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    color = if (activeTab == LoggerTab.AI_TERMINAL) TERM_GREEN else MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                )
                            }
                        }
                    }
                }
            }

            if (activeTab == LoggerTab.AI_TERMINAL) {
                AiTerminalView(
                    aiLogs = aiLogs,
                    isLoading = isLoading,
                    onClearLogs = ::clearLogsAndReload
                )
            } else {
                // Summary + Search + Quick Filter Controls
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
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
}
