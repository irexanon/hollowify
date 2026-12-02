package rex.insta.enhancer.ui.manager.pages.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.navigation.NavBackStackEntry
import rex.insta.enhancer.R
import rex.insta.enhancer.RemoteSideContext
import rex.insta.enhancer.common.BuildConfig
import rex.insta.enhancer.ui.manager.Routes
import rex.insta.enhancer.ui.util.ActivityLauncherHelper
import rex.insta.enhancer.ui.util.OnLifecycleEvent
import rex.insta.enhancer.ui.util.openFile
import rex.insta.enhancer.ui.util.chooseFolder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private enum class StatusSeverity {
    ACTIVE,
    WARNING,
    NOT_INSTALLED
}

private data class TargetStatusSummary(
    val title: String,
    val subtitle: String,
    val severity: StatusSeverity,
    val detectedPackage: String?,
    val actionLabel: String? = null,
    val onAction: (() -> Unit)? = null
)

private data class CompactQuickTile(
    val label: String,
    val icon: ImageVector,
    val testTag: String,
    val onClick: () -> Unit
)

private val ExpressiveBlobShape = GenericShape { size, _ ->
    val cx = size.width / 2f
    val cy = size.height / 2f
    val baseRadius = minOf(size.width, size.height) * 0.455f
    val amplitude = baseRadius * 0.085f
    val lobes = 5
    val steps = 96
    for (i in 0..steps) {
        val angle = (2.0 * PI * i / steps) - (PI / 2.0)
        val r = baseRadius + (amplitude * cos(lobes * angle)).toFloat()
        val x = cx + (r * cos(angle)).toFloat()
        val y = cy + (r * sin(angle)).toFloat()
        if (i == 0) moveTo(x, y) else lineTo(x, y)
    }
    close()
}

class HomeRootSection : Routes.Route() {
    override val translation by lazy { context.translation.getCategory("manager.sections.home") }
    private lateinit var activityLauncherHelper: ActivityLauncherHelper

    override val title: @Composable (() -> Unit)? = {}

    override val init: () -> Unit = {
        activityLauncherHelper = ActivityLauncherHelper(context.activity!!)
    }

    private fun buildInstagramStatus(): TargetStatusSummary {
        val installed = context.queryInstalledInstagram()
        if (installed == null) {
            return TargetStatusSummary(
                title = "Instagram Not Installed",
                subtitle = "Install Instagram to enable InstaEnhancer hooks.",
                severity = StatusSeverity.NOT_INSTALLED,
                detectedPackage = null
            )
        }
        val (pkg, pkgInfo) = installed
        val version = pkgInfo.versionName ?: pkgInfo.longVersionCode.toString()
        val label = runCatching {
            pkgInfo.applicationInfo?.loadLabel(context.androidContext.packageManager)?.toString()
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: "Instagram"
        val hookedThisBoot = RemoteSideContext.isInstagramHookedThisBoot(
            context.androidContext,
            minTimestamp = pkgInfo.lastUpdateTime
        )
        return if (hookedThisBoot) {
            TargetStatusSummary(
                title = "$label Active",
                subtitle = "v$version • Module hooked",
                severity = StatusSeverity.ACTIVE,
                detectedPackage = pkg,
                actionLabel = "Open",
                onAction = { context.openInstagram() }
            )
        } else {
            TargetStatusSummary(
                title = "Not Active",
                subtitle = "$label v$version • Enable in LSPosed & reopen",
                severity = StatusSeverity.WARNING,
                detectedPackage = pkg,
                actionLabel = "Open",
                onAction = { context.openInstagram() }
            )
        }
    }

    override val topBarActions: @Composable (RowScope.() -> Unit) = {
        val actionColors = IconButtonDefaults.filledTonalIconButtonColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface
        )
        FilledTonalIconButton(
            onClick = { routes.homeLogs.navigate() },
            shape = RoundedCornerShape(14.dp),
            colors = actionColors,
            modifier = Modifier
                .padding(end = 4.dp)
                .testTag("home_logs_button")
        ) {
            Icon(
                Icons.Filled.BugReport,
                contentDescription = context.translation.getOrNull("manager.routes.home_logs") ?: "Logs",
                modifier = Modifier.size(20.dp)
            )
        }
        FilledTonalIconButton(
            onClick = { routes.about.navigate() },
            shape = RoundedCornerShape(14.dp),
            colors = actionColors,
            modifier = Modifier
                .padding(end = 4.dp)
                .testTag("home_about_button")
        ) {
            Icon(
                Icons.Filled.Info,
                contentDescription = context.translation.getOrNull("manager.routes.home_about") ?: "About",
                modifier = Modifier.size(20.dp)
            )
        }
        FilledTonalIconButton(
            onClick = { routes.settings.navigate() },
            shape = RoundedCornerShape(14.dp),
            colors = actionColors,
            modifier = Modifier
                .padding(end = 6.dp)
                .testTag("home_settings_button")
        ) {
            Icon(
                Icons.Filled.Settings,
                contentDescription = context.translation.getOrNull("manager.routes.home_settings") ?: "Settings",
                modifier = Modifier.size(20.dp)
            )
        }
    }

    override val content: @Composable (NavBackStackEntry) -> Unit = {
        val avenirNext = remember {
            FontFamily(Font(R.font.avenir_next_medium, FontWeight.Medium))
        }
        val scrollState = rememberScrollState()
        var statusRefreshTick by remember { mutableIntStateOf(0) }

        OnLifecycleEvent { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                statusRefreshTick++
            }
        }

        val targetStatus = remember(statusRefreshTick) { buildInstagramStatus() }

        val quickTiles = remember {
            listOf(
                CompactQuickTile(
                    label = "Open IG",
                    icon = Icons.Filled.PhotoCamera,
                    testTag = "quick_open_instagram",
                    onClick = { context.openInstagram() }
                ),
                CompactQuickTile(
                    label = "Force Stop",
                    icon = Icons.Filled.StopCircle,
                    testTag = "quick_force_stop",
                    onClick = { context.forceStopInstagram() }
                ),
                CompactQuickTile(
                    label = "DexKit Scan",
                    icon = Icons.Filled.ManageSearch,
                    testTag = "quick_dexkit_rescan",
                    onClick = { context.triggerDexKitRescan() }
                ),
                CompactQuickTile(
                    label = "Save Folder",
                    icon = Icons.Filled.FolderOpen,
                    testTag = "quick_save_folder",
                    onClick = {
                        activityLauncherHelper.chooseFolder { uri ->
                            if (uri.isNotBlank()) {
                                context.config.root.instagram.downloader.downloaderCustomUri.set(uri)
                                context.config.root.instagram.downloader.downloaderCustomPath.set(uri)
                                context.config.writeConfig()
                                context.shortToast("Download folder updated")
                            }
                        }
                    }
                ),
                CompactQuickTile(
                    label = "Export Config",
                    icon = Icons.Filled.Upload,
                    testTag = "quick_export_config",
                    onClick = {
                        routes.configExportSummary.navigate {
                            put("exportSensitiveData", "false")
                        }
                    }
                ),
                CompactQuickTile(
                    label = "Import Config",
                    icon = Icons.Filled.Download,
                    testTag = "quick_import_config",
                    onClick = {
                        activityLauncherHelper.openFile("application/json") { uriString ->
                            runCatching {
                                val text = context.androidContext.contentResolver
                                    .openInputStream(android.net.Uri.parse(uriString))
                                    ?.bufferedReader(Charsets.UTF_8)
                                    ?.use { it.readText() }
                                    ?: return@openFile
                                routes.configJsonForImport = text
                                routes.configImportConfirmation.navigate()
                            }.onFailure {
                                context.shortToast("Failed to read config: ${it.message}")
                            }
                        }
                    }
                ),
                CompactQuickTile(
                    label = "Features",
                    icon = Icons.Filled.Tune,
                    testTag = "quick_features",
                    onClick = { routes.features.navigateReset() }
                ),
                CompactQuickTile(
                    label = "View Logs",
                    icon = Icons.Filled.BugReport,
                    testTag = "quick_logs",
                    onClick = { routes.homeLogs.navigate() }
                )
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Header brand banner
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "InstaEnhancer",
                        fontFamily = avenirNext,
                        fontWeight = FontWeight.Bold,
                        fontSize = 28.sp,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "v${BuildConfig.VERSION_NAME} • Standalone Instagram Module",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Surface(
                    shape = ExpressiveBlobShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(52.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Filled.AutoAwesome,
                            contentDescription = "InstaEnhancer",
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }
            }

            // Status Hero Card
            val containerColor = when (targetStatus.severity) {
                StatusSeverity.ACTIVE -> MaterialTheme.colorScheme.primaryContainer
                StatusSeverity.WARNING -> MaterialTheme.colorScheme.tertiaryContainer
                StatusSeverity.NOT_INSTALLED -> MaterialTheme.colorScheme.errorContainer
            }
            val contentColor = when (targetStatus.severity) {
                StatusSeverity.ACTIVE -> MaterialTheme.colorScheme.onPrimaryContainer
                StatusSeverity.WARNING -> MaterialTheme.colorScheme.onTertiaryContainer
                StatusSeverity.NOT_INSTALLED -> MaterialTheme.colorScheme.onErrorContainer
            }
            val statusIcon = when (targetStatus.severity) {
                StatusSeverity.ACTIVE -> Icons.Filled.CheckCircle
                StatusSeverity.WARNING -> Icons.Filled.Warning
                StatusSeverity.NOT_INSTALLED -> Icons.Filled.ErrorOutline
            }

            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("instagram_status_card"),
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(
                    containerColor = containerColor,
                    contentColor = contentColor
                )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = contentColor.copy(alpha = 0.14f),
                        modifier = Modifier.size(46.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = statusIcon,
                                contentDescription = null,
                                tint = contentColor,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = targetStatus.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = targetStatus.subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = contentColor.copy(alpha = 0.85f)
                        )
                        targetStatus.detectedPackage?.let { pkg ->
                            Text(
                                text = pkg,
                                style = MaterialTheme.typography.labelSmall,
                                color = contentColor.copy(alpha = 0.7f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    if (targetStatus.actionLabel != null && targetStatus.onAction != null) {
                        FilledTonalButton(
                            onClick = targetStatus.onAction,
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                            modifier = Modifier.testTag("status_action_button")
                        ) {
                            Text(targetStatus.actionLabel, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }

            // Quick Actions Section
            Text(
                text = "Quick Actions",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 4.dp, top = 2.dp)
            )

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                quickTiles.chunked(2).forEach { rowTiles ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        rowTiles.forEach { tile ->
                            Surface(
                                onClick = tile.onClick,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 68.dp)
                                    .testTag(tile.testTag),
                                shape = RoundedCornerShape(18.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = MaterialTheme.colorScheme.secondaryContainer,
                                        modifier = Modifier.size(38.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = tile.icon,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                    }
                                    Text(
                                        text = tile.label,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                        if (rowTiles.size == 1) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}
