package rex.insta.enhancer.ui.manager.pages.home

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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
import rex.insta.enhancer.LogLine
import rex.insta.enhancer.common.logger.LogLevel
import rex.insta.enhancer.common.util.ktx.copyToClipboard
import rex.insta.enhancer.ui.manager.Routes
import rex.insta.enhancer.ui.manager.components.AestheticEmptyState
import rex.insta.enhancer.ui.util.ActivityLauncherHelper
import rex.insta.enhancer.ui.util.saveFile

class HomeLogs : Routes.Route() {
    internal val logListState = LazyListState()
    internal lateinit var activityLauncherHelper: ActivityLauncherHelper
    private var refreshTick by mutableIntStateOf(0)

    enum class LevelFilter(val label: String) {
        ALL("All"),
        ERRORS("Errors"),
        WARNINGS("Warnings"),
        INFO("Info")
    }

    override val init: () -> Unit = {
        activityLauncherHelper = ActivityLauncherHelper(context.activity!!)
    }

    private fun clearLogsAndReload() {
        context.coroutineScope.launch {
            context.log.clearLogs()
            withContext(Dispatchers.Main) { refreshTick++ }
        }
    }

    private fun exportLogs() {
        activityLauncherHelper.saveFile("instaenhancer-logs-${System.currentTimeMillis()}.zip", "application/zip") { uri ->
            context.coroutineScope.launch {
                context.shortToast("Saving logs...")
                context.androidContext.contentResolver.openOutputStream(Uri.parse(uri))?.use {
                    runCatching {
                        context.log.exportLogsToZip(it)
                        context.longToast("Logs saved successfully")
                    }.onFailure { error ->
                        context.longToast("Failed to save logs")
                        context.log.error("Failed to save logs to $uri", error)
                    }
                }
            }
        }
    }

    override val topBarActions: @Composable (RowScope.() -> Unit) = {
        var showDropDown by remember { mutableStateOf(false) }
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
            DropdownMenu(expanded = showDropDown, onDismissRequest = { showDropDown = false }) {
                DropdownMenuItem(
                    text = { Text("Export Logs") },
                    leadingIcon = { Icon(Icons.Filled.Download, contentDescription = null) },
                    onClick = {
                        exportLogs()
                        showDropDown = false
                    }
                )
                DropdownMenuItem(
                    text = { Text("Clear Logs") },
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
        val firstVisible by remember { derivedStateOf { logListState.firstVisibleItemIndex } }
        val layoutInfo by remember { derivedStateOf { logListState.layoutInfo } }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalIconButton(
                onClick = { coroutineScope.launch { logListState.scrollToItem(0) } },
                enabled = firstVisible != 0
            ) {
                Icon(Icons.Filled.KeyboardDoubleArrowUp, contentDescription = "Scroll to top")
            }
            FilledTonalIconButton(
                onClick = {
                    coroutineScope.launch {
                        val lastIndex = (layoutInfo.totalItemsCount - 1).coerceAtLeast(0)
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

    override val content: @Composable (NavBackStackEntry) -> Unit = {
        var searchQuery by remember { mutableStateOf("") }
        var levelFilter by remember { mutableStateOf(LevelFilter.ALL) }
        var logs by remember { mutableStateOf<List<LogLine>>(emptyList()) }

        LaunchedEffect(refreshTick) {
            logs = withContext(Dispatchers.IO) {
                context.log.readRecentLines(limit = 600).reversed()
            }
        }

        val filtered = remember(logs, searchQuery, levelFilter) {
            val q = searchQuery.trim().lowercase()
            logs.filter { line ->
                val levelOk = when (levelFilter) {
                    LevelFilter.ALL -> true
                    LevelFilter.ERRORS -> line.logLevel == LogLevel.ERROR || line.logLevel == LogLevel.ASSERT
                    LevelFilter.WARNINGS -> line.logLevel == LogLevel.WARN
                    LevelFilter.INFO -> line.logLevel == LogLevel.INFO || line.logLevel == LogLevel.DEBUG || line.logLevel == LogLevel.VERBOSE
                }
                val textOk = q.isEmpty() ||
                    line.message.lowercase().contains(q) ||
                    line.tag.lowercase().contains(q)
                levelOk && textOk
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("logs_search_input"),
                placeholder = { Text("Search logs...") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Filled.Close, contentDescription = "Clear search")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp)
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                LevelFilter.entries.forEach { filter ->
                    FilterChip(
                        selected = levelFilter == filter,
                        onClick = { levelFilter = filter },
                        label = { Text(filter.label) }
                    )
                }
            }

            if (filtered.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    AestheticEmptyState(
                        icon = Icons.Filled.BugReport,
                        title = "No Logs Yet",
                        subtitle = "Instagram hook & module events will appear here."
                    )
                }
            } else {
                LazyColumn(
                    state = logListState,
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    contentPadding = PaddingValues(bottom = 72.dp)
                ) {
                    items(filtered) { line ->
                        val accent = when (line.logLevel) {
                            LogLevel.ERROR, LogLevel.ASSERT -> Color(0xFFF85149)
                            LogLevel.WARN -> Color(0xFFE3B341)
                            LogLevel.INFO -> Color(0xFF58A6FF)
                            else -> Color(0xFF8B949E)
                        }
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    context.androidContext.copyToClipboard(
                                        "[${line.dateTime}] [${line.logLevel.shortName}] [${line.tag}] ${line.message}",
                                        "Log line"
                                    )
                                    context.shortToast("Copied log line")
                                },
                            shape = RoundedCornerShape(12.dp),
                            color = Color(0xFF0D1117)
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .background(accent.copy(alpha = 0.2f), RoundedCornerShape(6.dp))
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            text = line.logLevel.shortName.uppercase(),
                                            color = accent,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            fontFamily = FontFamily.Monospace
                                        )
                                    }
                                    Text(
                                        text = line.tag,
                                        color = Color(0xFF79C0FF),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        fontFamily = FontFamily.Monospace,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = line.dateTime.substringAfter(' '),
                                        color = Color(0xFF8B949E),
                                        fontSize = 10.sp,
                                        fontFamily = FontFamily.Monospace
                                    )
                                }
                                Text(
                                    text = line.message,
                                    color = Color(0xFFE6EDF3),
                                    fontSize = 12.sp,
                                    lineHeight = 16.sp,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
