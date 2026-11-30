package me.eternal.purrfect.ui.manager.pages.home

import android.content.pm.PackageInfo
import android.os.Build
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.DashboardCustomize
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.vectorResource
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.CoreComponentFactory
import androidx.lifecycle.Lifecycle
import androidx.navigation.NavBackStackEntry
import kotlinx.coroutines.launch
import me.eternal.purrfect.R
import me.eternal.purrfect.action.EnumQuickActions
import me.eternal.purrfect.common.BuildConfig
import me.eternal.purrfect.common.Constants
import me.eternal.purrfect.common.TargetApp
import me.eternal.purrfect.common.action.EnumAction
import me.eternal.purrfect.common.ui.rememberAsyncMutableState
import me.eternal.purrfect.common.ui.rememberAsyncMutableStateList
import me.eternal.purrfect.common.util.ktx.openLink
import me.eternal.purrfect.storage.getQuickTiles
import me.eternal.purrfect.storage.setQuickTiles
import me.eternal.purrfect.ui.manager.Routes
import me.eternal.purrfect.ui.manager.data.UpdateDownloader
import me.eternal.purrfect.ui.manager.data.Updater
import me.eternal.purrfect.ui.manager.data.Updater.Channel
import me.eternal.purrfect.ui.setup.Requirements
import me.eternal.purrfect.ui.util.ActivityLauncherHelper
import me.eternal.purrfect.ui.util.OnLifecycleEvent

private enum class StatusSeverity {
    ACTIVE,
    READY,
    WARNING,
    NOT_INSTALLED
}

private data class TargetStatusSummary(
    val title: String,
    val subtitle: String,
    val severity: StatusSeverity,
    val isInstalled: Boolean,
    val detectedPackage: String?,
    val actionLabel: String? = null,
    val onAction: (() -> Unit)? = null
)

private data class CompactQuickTile(
    val label: String,
    val icon: ImageVector,
    val enabled: Boolean = true,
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

private val ExpressiveHexagonShape = GenericShape { size, _ ->
    val cx = size.width / 2f
    val cy = size.height / 2f
    val radius = minOf(size.width, size.height) * 0.48f
    for (i in 0 until 6) {
        val angle = (PI / 3.0) * i - (PI / 2.0)
        val x = cx + (radius * cos(angle)).toFloat()
        val y = cy + (radius * sin(angle)).toFloat()
        if (i == 0) moveTo(x, y) else lineTo(x, y)
    }
    close()
}

class HomeRootSection : Routes.Route() {
    override val translation by lazy { context.translation.getCategory("manager.sections.home") }

    companion object {
        val cardMargin = 10.dp
    }

    private lateinit var activityLauncherHelper: ActivityLauncherHelper

    internal val cards by lazy {
        EnumQuickActions.entries.map {
            (context.translation["actions.${it.key}.name"] to it.icon) to it.action
        }.associate {
            it.first to it.second
        }.toMutableMap().apply {
            EnumAction.entries.forEach { action ->
                this[context.translation["actions.${action.key}.name"] to action.icon] = {
                    context.launchActionIntent(action)
                }
            }
        }
    }

    private fun queryInstalledPackage(packageName: String): PackageInfo? {
        return runCatching {
            @Suppress("DEPRECATION")
            context.androidContext.packageManager.getPackageInfo(packageName, 0)
        }.getOrNull()
    }

    private fun buildTargetStatus(targetApp: TargetApp): TargetStatusSummary {
        return when (targetApp) {
            TargetApp.SNAPCHAT -> {
                val pkgInfo = queryInstalledPackage(Constants.SNAPCHAT_PACKAGE_NAME)
                if (pkgInfo == null) {
                    TargetStatusSummary(
                        title = "Snapchat Not Installed",
                        subtitle = "Install Snapchat to enable Hollowify hooks.",
                        severity = StatusSeverity.NOT_INSTALLED,
                        isInstalled = false,
                        detectedPackage = null
                    )
                } else {
                    val version = pkgInfo.versionName ?: pkgInfo.longVersionCode.toString()
                    val isLSPatched = pkgInfo.applicationInfo?.appComponentFactory != CoreComponentFactory::class.java.name
                    val mappingsOutdated = runCatching { context.mappings.isMappingsOutdated() }.getOrDefault(true)
                    val hasBridge = context.hasMessagingBridge()
                    val hookedThisBoot = me.eternal.purrfect.RemoteSideContext.isTargetHookedThisBoot(
                        context.androidContext,
                        TargetApp.SNAPCHAT,
                        minTimestamp = pkgInfo.lastUpdateTime
                    )

                    when {
                        mappingsOutdated -> TargetStatusSummary(
                            title = "Mappings Needed",
                            subtitle = "Snapchat v$version • Generate mappings to activate",
                            severity = StatusSeverity.WARNING,
                            isInstalled = true,
                            detectedPackage = Constants.SNAPCHAT_PACKAGE_NAME,
                            actionLabel = "Generate",
                            onAction = { context.checkForRequirements(Requirements.MAPPINGS) }
                        )
                        hasBridge -> TargetStatusSummary(
                            title = "Snapchat Active",
                            subtitle = buildString {
                                append("v$version • Bridge connected")
                                if (isLSPatched) append(" • LSPatch")
                            },
                            severity = StatusSeverity.ACTIVE,
                            isInstalled = true,
                            detectedPackage = Constants.SNAPCHAT_PACKAGE_NAME,
                            actionLabel = "Open",
                            onAction = { context.openTargetPackage(Constants.SNAPCHAT_PACKAGE_NAME, "Snapchat") }
                        )
                        hookedThisBoot || isLSPatched -> TargetStatusSummary(
                            title = "Snapchat Active",
                            subtitle = buildString {
                                append("v$version • Hooked & ready")
                                if (isLSPatched) append(" • LSPatch")
                            },
                            severity = StatusSeverity.READY,
                            isInstalled = true,
                            detectedPackage = Constants.SNAPCHAT_PACKAGE_NAME,
                            actionLabel = "Open",
                            onAction = { context.openTargetPackage(Constants.SNAPCHAT_PACKAGE_NAME, "Snapchat") }
                        )
                        else -> TargetStatusSummary(
                            title = "Not Active",
                            subtitle = "Snapchat v$version • Enable in LSPosed & reopen",
                            severity = StatusSeverity.WARNING,
                            isInstalled = true,
                            detectedPackage = Constants.SNAPCHAT_PACKAGE_NAME,
                            actionLabel = "Open",
                            onAction = { context.openTargetPackage(Constants.SNAPCHAT_PACKAGE_NAME, "Snapchat") }
                        )
                    }
                }
            }

            TargetApp.INSTAGRAM -> {
                val installed = Constants.INSTAGRAM_PACKAGE_NAMES.firstNotNullOfOrNull { pkg ->
                    queryInstalledPackage(pkg)?.let { pkg to it }
                }
                if (installed == null) {
                    TargetStatusSummary(
                        title = "Instagram Not Installed",
                        subtitle = "Install Instagram to enable Hollowify hooks.",
                        severity = StatusSeverity.NOT_INSTALLED,
                        isInstalled = false,
                        detectedPackage = null
                    )
                } else {
                    val (pkg, pkgInfo) = installed
                    val version = pkgInfo.versionName ?: pkgInfo.longVersionCode.toString()
                    val label = runCatching {
                        pkgInfo.applicationInfo?.loadLabel(context.androidContext.packageManager)?.toString()
                    }.getOrNull()?.takeIf { it.isNotBlank() } ?: "Instagram"
                    val hookedThisBoot = me.eternal.purrfect.RemoteSideContext.isTargetHookedThisBoot(
                        context.androidContext,
                        TargetApp.INSTAGRAM,
                        minTimestamp = pkgInfo.lastUpdateTime
                    )
                    if (hookedThisBoot) {
                        TargetStatusSummary(
                            title = "$label Active",
                            subtitle = "v$version • Module hooked",
                            severity = StatusSeverity.ACTIVE,
                            isInstalled = true,
                            detectedPackage = pkg,
                            actionLabel = "Open",
                            onAction = { context.openTargetPackage(pkg, label) }
                        )
                    } else {
                        TargetStatusSummary(
                            title = "Not Active",
                            subtitle = "$label v$version • Enable in LSPosed & reopen",
                            severity = StatusSeverity.WARNING,
                            isInstalled = true,
                            detectedPackage = pkg,
                            actionLabel = "Open",
                            onAction = { context.openTargetPackage(pkg, label) }
                        )
                    }
                }
            }

            TargetApp.WHATSAPP -> {
                val pkgInfo = queryInstalledPackage(Constants.WHATSAPP_PACKAGE_NAME)
                if (pkgInfo == null) {
                    TargetStatusSummary(
                        title = "WhatsApp Not Installed",
                        subtitle = "Install WhatsApp to enable Hollowify hooks.",
                        severity = StatusSeverity.NOT_INSTALLED,
                        isInstalled = false,
                        detectedPackage = null
                    )
                } else {
                    val version = pkgInfo.versionName ?: pkgInfo.longVersionCode.toString()
                    val hookedThisBoot = me.eternal.purrfect.RemoteSideContext.isTargetHookedThisBoot(
                        context.androidContext,
                        TargetApp.WHATSAPP,
                        minTimestamp = pkgInfo.lastUpdateTime
                    )
                    if (hookedThisBoot) {
                        TargetStatusSummary(
                            title = "WhatsApp Active",
                            subtitle = "v$version • Module hooked",
                            severity = StatusSeverity.ACTIVE,
                            isInstalled = true,
                            detectedPackage = Constants.WHATSAPP_PACKAGE_NAME,
                            actionLabel = "Open",
                            onAction = { context.openTargetPackage(Constants.WHATSAPP_PACKAGE_NAME, "WhatsApp") }
                        )
                    } else {
                        TargetStatusSummary(
                            title = "Not Active",
                            subtitle = "WhatsApp v$version • Enable in LSPosed & reopen",
                            severity = StatusSeverity.WARNING,
                            isInstalled = true,
                            detectedPackage = Constants.WHATSAPP_PACKAGE_NAME,
                            actionLabel = "Open",
                            onAction = { context.openTargetPackage(Constants.WHATSAPP_PACKAGE_NAME, "WhatsApp") }
                        )
                    }
                }
            }
            TargetApp.REDDIT -> {
                val pkgInfo = queryInstalledPackage(Constants.REDDIT_PACKAGE_NAME)
                if (pkgInfo == null) {
                    TargetStatusSummary(
                        title = "Reddit Not Installed",
                        subtitle = "Install Reddit to enable Hollowify hooks.",
                        severity = StatusSeverity.NOT_INSTALLED,
                        isInstalled = false,
                        detectedPackage = null
                    )
                } else {
                    val version = pkgInfo.versionName ?: pkgInfo.longVersionCode.toString()
                    val hookedThisBoot = me.eternal.purrfect.RemoteSideContext.isTargetHookedThisBoot(
                        context.androidContext,
                        TargetApp.REDDIT,
                        minTimestamp = pkgInfo.lastUpdateTime
                    )
                    if (hookedThisBoot) {
                        TargetStatusSummary(
                            title = "Reddit Active",
                            subtitle = "v$version • Module hooked",
                            severity = StatusSeverity.ACTIVE,
                            isInstalled = true,
                            detectedPackage = Constants.REDDIT_PACKAGE_NAME,
                            actionLabel = "Open",
                            onAction = { context.openTargetPackage(Constants.REDDIT_PACKAGE_NAME, "Reddit") }
                        )
                    } else {
                        TargetStatusSummary(
                            title = "Not Active",
                            subtitle = "Reddit v$version • Enable in LSPosed & reopen",
                            severity = StatusSeverity.WARNING,
                            isInstalled = true,
                            detectedPackage = Constants.REDDIT_PACKAGE_NAME,
                            actionLabel = "Open",
                            onAction = { context.openTargetPackage(Constants.REDDIT_PACKAGE_NAME, "Reddit") }
                        )
                    }
                }
            }
        }
    }

    override val title: @Composable (() -> Unit)? = {}

    override val init: () -> Unit = {
        activityLauncherHelper = ActivityLauncherHelper(context.activity!!)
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
                contentDescription = context.translation["manager.routes.home_logs"],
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
                contentDescription = context.translation["manager.routes.home_about"],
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
                contentDescription = context.translation["manager.routes.home_settings"],
                modifier = Modifier.size(20.dp)
            )
        }
    }

    @OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
    override val content: @Composable (NavBackStackEntry) -> Unit = {
        val avenirNext = remember {
            FontFamily(Font(R.font.avenir_next_medium, FontWeight.Medium))
        }
        val scrollState = rememberScrollState()
        val coroutineScope = rememberCoroutineScope()
        val activeTargetApp = context.activeTargetApp
        var statusRefreshTick by remember { mutableIntStateOf(0) }

        OnLifecycleEvent { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                statusRefreshTick++
            }
        }

        val targetStatus = remember(activeTargetApp, statusRefreshTick) {
            buildTargetStatus(activeTargetApp)
        }

        val latestUpdate by rememberAsyncMutableState<Updater.LatestRelease?>(defaultValue = null) {
            Updater.getLatestRelease(Channel.STABLE)
        }
        val downloadState by UpdateDownloader.downloadState.collectAsState()
        val downloadProgress by UpdateDownloader.downloadProgress.collectAsState()

        val selectedTiles = rememberAsyncMutableStateList<String>(defaultValue = emptyList()) {
            context.database.getQuickTiles()
        }
        val mappedTiles by remember(selectedTiles.size, context.translation.loadedLocale) {
            derivedStateOf {
                selectedTiles.mapNotNull { tileKey ->
                    cards.entries.find { it.key.first == tileKey }
                }
            }
        }

        var showQuickActionsSheet by rememberSaveable { mutableStateOf(false) }

        val gitHashShort = remember {
            (context.installationSummary.modInfo?.gitHash ?: BuildConfig.GIT_HASH).take(7)
        }

        val tileHeight = LocalDensity.current.run {
            remember {
                ((context.androidContext.resources.displayMetrics.widthPixels / 3).toDp() - cardMargin)
                    .coerceIn(116.dp, 134.dp)
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Expressive Hollowify Brand Hero Card
            val heroContainerColor = MaterialTheme.colorScheme.primaryContainer
            val heroContentColor = MaterialTheme.colorScheme.onPrimaryContainer
            val heroAccentOrbColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
            val heroPillColor = heroContentColor.copy(alpha = 0.12f)
            val heroBadgeColor = MaterialTheme.colorScheme.surfaceContainerLowest

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("home_hero_card"),
                shape = RoundedCornerShape(28.dp),
                color = heroContainerColor,
                contentColor = heroContentColor
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .drawBehind {
                            drawCircle(
                                color = heroAccentOrbColor,
                                radius = size.height * 0.78f,
                                center = Offset(size.width * 0.90f, size.height * 0.50f)
                            )
                        }
                        .padding(horizontal = 20.dp, vertical = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "Hollowify",
                            fontSize = 30.sp,
                            lineHeight = 34.sp,
                            fontFamily = avenirNext,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = (-0.6).sp,
                            color = heroContentColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = heroPillColor,
                                contentColor = heroContentColor,
                                modifier = Modifier.heightIn(min = 38.dp)
                            ) {
                                Box(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "v${BuildConfig.VERSION_NAME}",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1
                                    )
                                }
                            }

                            Surface(
                                onClick = {
                                    context.androidContext.openLink(
                                        "https://t.me/iarshman",
                                        context.translation["toast_open_link_failed"]
                                    )
                                },
                                modifier = Modifier
                                    .heightIn(min = 38.dp)
                                    .testTag("home_link_telegram"),
                                shape = RoundedCornerShape(14.dp),
                                color = heroPillColor,
                                contentColor = heroContentColor
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = ImageVector.vectorResource(id = R.drawable.ic_telegram),
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = "Telegram",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .size(68.dp)
                            .clip(ExpressiveBlobShape)
                            .background(heroBadgeColor),
                        contentAlignment = Alignment.Center
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.ic_hollowify_ghost),
                            contentDescription = "Hollowify Mascot",
                            modifier = Modifier.size(38.dp)
                        )
                    }
                }
            }

            // Update & Real Target App Status Cards
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .animateContentSize(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (latestUpdate != null) {
                    ElevatedCard(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = translation.getOrNull("update_title") ?: "Update Available",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = translation.format(
                                        "update_content",
                                        "version" to latestUpdate!!.versionName
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            AnimatedContent(targetState = downloadState, label = "update_state") { state ->
                                when (state) {
                                    UpdateDownloader.DownloadState.IDLE,
                                    UpdateDownloader.DownloadState.FAILED -> {
                                        FilledTonalIconButton(
                                            onClick = {
                                                latestUpdate?.let { update ->
                                                    val deviceAbi = Build.SUPPORTED_ABIS.firstOrNull() ?: "arm64"
                                                    val downloadUrl = if (deviceAbi.contains("64")) {
                                                        update.assetDownloads["arm64"] ?: update.releaseUrl
                                                    } else {
                                                        update.assetDownloads["armv7"]
                                                            ?: update.assetDownloads["arm64"]
                                                            ?: update.releaseUrl
                                                    }
                                                    UpdateDownloader.downloadAndInstall(
                                                        remoteContext = context,
                                                        downloadUrl = downloadUrl,
                                                        fileName = "Hollowify-${update.versionName}.apk",
                                                        scope = coroutineScope
                                                    )
                                                }
                                            }
                                        ) {
                                            Icon(Icons.Filled.Download, contentDescription = "Download Update")
                                        }
                                    }

                                    UpdateDownloader.DownloadState.DOWNLOADING -> {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            CircularProgressIndicator(
                                                progress = { downloadProgress },
                                                modifier = Modifier.size(24.dp),
                                                strokeWidth = 3.dp
                                            )
                                            Text(
                                                text = "${(downloadProgress * 100).toInt()}%",
                                                style = MaterialTheme.typography.labelMedium
                                            )
                                        }
                                    }

                                    UpdateDownloader.DownloadState.COMPLETED -> {
                                        Icon(
                                            imageVector = Icons.Filled.Check,
                                            contentDescription = "Ready",
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Material 3 Expressive live installation & hook status banner
                val statusContainerColor = when (targetStatus.severity) {
                    StatusSeverity.ACTIVE, StatusSeverity.READY -> MaterialTheme.colorScheme.secondaryContainer
                    StatusSeverity.WARNING -> MaterialTheme.colorScheme.tertiaryContainer
                    StatusSeverity.NOT_INSTALLED -> MaterialTheme.colorScheme.errorContainer
                }
                val statusOnContainerColor = when (targetStatus.severity) {
                    StatusSeverity.ACTIVE, StatusSeverity.READY -> MaterialTheme.colorScheme.onSecondaryContainer
                    StatusSeverity.WARNING -> MaterialTheme.colorScheme.onTertiaryContainer
                    StatusSeverity.NOT_INSTALLED -> MaterialTheme.colorScheme.onErrorContainer
                }
                val statusBadgeBg = when (targetStatus.severity) {
                    StatusSeverity.ACTIVE, StatusSeverity.READY -> MaterialTheme.colorScheme.primary
                    StatusSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
                    StatusSeverity.NOT_INSTALLED -> MaterialTheme.colorScheme.error
                }
                val statusBadgeFg = when (targetStatus.severity) {
                    StatusSeverity.ACTIVE, StatusSeverity.READY -> MaterialTheme.colorScheme.onPrimary
                    StatusSeverity.WARNING -> MaterialTheme.colorScheme.onTertiary
                    StatusSeverity.NOT_INSTALLED -> MaterialTheme.colorScheme.onError
                }
                val statusIcon = when (targetStatus.severity) {
                    StatusSeverity.ACTIVE, StatusSeverity.READY -> Icons.Filled.Check
                    StatusSeverity.WARNING -> Icons.Filled.PriorityHigh
                    StatusSeverity.NOT_INSTALLED -> Icons.Filled.PriorityHigh
                }
                val statusAccentOrb = statusBadgeBg.copy(alpha = 0.14f)

                val statusCardShape = RoundedCornerShape(28.dp)
                val statusCardBorder = BorderStroke(1.dp, statusBadgeBg.copy(alpha = 0.24f))
                val statusCardModifier = Modifier
                    .fillMaxWidth()
                    .testTag("home_target_status_card")

                val statusCardBody: @Composable () -> Unit = {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .drawBehind {
                                drawCircle(
                                    color = statusAccentOrb,
                                    radius = size.height * 0.85f,
                                    center = Offset(size.width * 0.92f, size.height * 0.18f)
                                )
                            }
                            .padding(horizontal = 14.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(ExpressiveHexagonShape)
                                .background(statusBadgeBg),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = statusIcon,
                                contentDescription = null,
                                tint = statusBadgeFg,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(
                                text = targetStatus.title,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = (-0.2).sp,
                                color = statusOnContainerColor,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = targetStatus.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                lineHeight = 16.sp,
                                color = statusOnContainerColor.copy(alpha = 0.88f),
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (targetStatus.actionLabel != null && targetStatus.onAction != null) {
                            Button(
                                onClick = targetStatus.onAction,
                                shape = CircleShape,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = statusBadgeBg,
                                    contentColor = statusBadgeFg
                                ),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                modifier = Modifier
                                    .defaultMinSize(minWidth = 1.dp, minHeight = 40.dp)
                                    .testTag("home_status_action_button")
                            ) {
                                Text(
                                    text = targetStatus.actionLabel,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    softWrap = false,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }

                if (targetStatus.onAction != null) {
                    Surface(
                        onClick = targetStatus.onAction,
                        modifier = statusCardModifier,
                        shape = statusCardShape,
                        color = statusContainerColor,
                        contentColor = statusOnContainerColor,
                        border = statusCardBorder,
                        content = statusCardBody
                    )
                } else {
                    Surface(
                        modifier = statusCardModifier,
                        shape = statusCardShape,
                        color = statusContainerColor,
                        contentColor = statusOnContainerColor,
                        border = statusCardBorder,
                        content = statusCardBody
                    )
                }
            }

            if (context.isLimitedTargetMode) {
                val activeLabel = if (context.isInstagramMode) "Instagram" else "Reddit"
                val targetPkg = targetStatus.detectedPackage ?: context.packageNameForTargetApp(activeTargetApp)
                val targetTiles = remember(activeTargetApp, targetStatus.isInstalled, targetPkg) {
                    listOf(
                        CompactQuickTile(
                            label = "Features",
                            icon = Icons.Filled.Tune,
                            onClick = { routes.features.navigateReset() }
                        ),
                        CompactQuickTile(
                            label = "Open $activeLabel",
                            icon = Icons.Filled.Launch,
                            enabled = targetStatus.isInstalled,
                            onClick = { context.openTargetPackage(targetPkg, activeLabel) }
                        ),
                        CompactQuickTile(
                            label = "Restart App",
                            icon = Icons.Filled.RestartAlt,
                            enabled = targetStatus.isInstalled,
                            onClick = { context.forceStopTargetPackage(targetPkg, activeLabel) }
                        ),
                        CompactQuickTile(
                            label = "Logs",
                            icon = Icons.Filled.BugReport,
                            onClick = { routes.homeLogs.navigate() }
                        ),
                        CompactQuickTile(
                            label = "Settings",
                            icon = Icons.Filled.Settings,
                            onClick = { routes.settings.navigate() }
                        )
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = translation.getOrNull("quick_actions_title") ?: "Quick Actions",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                }

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    maxItemsInEachRow = 3,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    targetTiles.forEach { tile ->
                        Surface(
                            modifier = Modifier
                                .height(tileHeight)
                                .weight(1f),
                            onClick = {
                                if (tile.enabled) tile.onClick()
                                else context.shortToast("$activeLabel is not installed")
                            },
                            shape = RoundedCornerShape(22.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(
                                1.dp,
                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.30f)
                            )
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 8.dp, vertical = 12.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(
                                            if (tile.enabled) {
                                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)
                                            } else {
                                                MaterialTheme.colorScheme.surfaceContainerHigh
                                            }
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = tile.icon,
                                        contentDescription = tile.label,
                                        tint = if (tile.enabled) {
                                            MaterialTheme.colorScheme.onPrimaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                                        },
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                                Text(
                                    text = tile.label,
                                    fontSize = 12.sp,
                                    lineHeight = 14.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = if (tile.enabled) {
                                        MaterialTheme.colorScheme.onSurface
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                                    },
                                    textAlign = TextAlign.Center,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            } else {
                // Quick Actions Section (Material 3 Expressive)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = translation.getOrNull("quick_actions_title") ?: "Quick Actions",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    FilledTonalIconButton(
                        onClick = { showQuickActionsSheet = true },
                        shape = CircleShape,
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = MaterialTheme.colorScheme.onSurface
                        ),
                        modifier = Modifier
                            .testTag("edit_quick_actions_button")
                    ) {
                        Icon(
                            imageVector = if (mappedTiles.isEmpty()) Icons.Filled.Add else Icons.Filled.Edit,
                            contentDescription = "Edit Quick Actions",
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                if (mappedTiles.isEmpty()) {
                    OutlinedCard(
                        onClick = { showQuickActionsSheet = true },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("quick_actions_empty_card"),
                        shape = RoundedCornerShape(24.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 28.dp, horizontal = 16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.DashboardCustomize,
                                contentDescription = null,
                                modifier = Modifier.size(44.dp),
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = translation.getOrNull("quick_actions_empty_title") ?: "No Quick Actions yet",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = translation.getOrNull("quick_actions_empty_subtitle") ?: "Tap here or + to pin your favorite shortcuts.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                } else {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        maxItemsInEachRow = 3,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        mappedTiles.forEach { (card, action) ->
                            Surface(
                                modifier = Modifier
                                    .height(tileHeight)
                                    .weight(1f),
                                onClick = { action(routes) },
                                shape = RoundedCornerShape(22.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                border = BorderStroke(
                                    1.dp,
                                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.30f)
                                )
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(horizontal = 8.dp, vertical = 12.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = card.second,
                                            contentDescription = card.first,
                                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
                                    Text(
                                        text = card.first,
                                        fontSize = 12.sp,
                                        lineHeight = 14.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        textAlign = TextAlign.Center,
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
        }

        if (showQuickActionsSheet) {
            val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
            ModalBottomSheet(
                onDismissRequest = { showQuickActionsSheet = false },
                sheetState = sheetState
            ) {
                val cardList = remember(cards) { cards.toList() }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 24.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = translation.getOrNull("quick_actions_title") ?: "Quick Actions",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                    cardList.forEach { (cardInfo, _) ->
                        val (title, icon) = cardInfo
                        fun toggle(state: Boolean? = null) {
                            val isSelected = selectedTiles.contains(title)
                            val target = state ?: !isSelected
                            if (target) {
                                if (!isSelected) selectedTiles.add(0, title)
                            } else {
                                selectedTiles.remove(title)
                            }
                            context.coroutineScope.launch {
                                context.database.setQuickTiles(selectedTiles)
                            }
                        }
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { toggle() }
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(
                                    imageVector = icon,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = title,
                                    style = MaterialTheme.typography.bodyLarge,
                                    modifier = Modifier.weight(1f)
                                )
                                Checkbox(
                                    checked = selectedTiles.contains(title),
                                    onCheckedChange = { toggle(it) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
