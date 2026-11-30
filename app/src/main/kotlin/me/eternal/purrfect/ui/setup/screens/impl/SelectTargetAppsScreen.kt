package me.eternal.purrfect.ui.setup.screens.impl

import android.content.pm.PackageInfo
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.eternal.purrfect.common.Constants
import me.eternal.purrfect.common.TargetApp
import me.eternal.purrfect.ui.setup.screens.SetupScreen

private data class TargetAppOption(
    val targetApp: TargetApp,
    val title: String,
    val description: String,
    val icon: ImageVector,
    val installedVersion: String?,
    val installedPackage: String?
)

class SelectTargetAppsScreen(
    private val selectedAppsState: MutableState<Set<TargetApp>>
) : SetupScreen() {

    private fun queryPackageInfo(packageName: String): PackageInfo? {
        return runCatching {
            @Suppress("DEPRECATION")
            context.androidContext.packageManager.getPackageInfo(packageName, 0)
        }.getOrNull()
    }

    private fun detectInstalledTargetApps(): List<TargetAppOption> {
        val snapInfo = queryPackageInfo(Constants.SNAPCHAT_PACKAGE_NAME)
        val igPair = Constants.INSTAGRAM_PACKAGE_NAMES.firstNotNullOfOrNull { pkg ->
            queryPackageInfo(pkg)?.let { pkg to it }
        }
        val redditInfo = queryPackageInfo(Constants.REDDIT_PACKAGE_NAME)

        return listOf(
            TargetAppOption(
                targetApp = TargetApp.SNAPCHAT,
                title = "Snapchat",
                description = "Media downloader, stealth messaging, UI tweaks & scripts",
                icon = Icons.Filled.ChatBubbleOutline,
                installedVersion = snapInfo?.versionName,
                installedPackage = snapInfo?.packageName
            ),
            TargetAppOption(
                targetApp = TargetApp.INSTAGRAM,
                title = "Instagram",
                description = "Ad blocker, ghost mode, reel/story downloader & dev tools",
                icon = Icons.Filled.PhotoCamera,
                installedVersion = igPair?.second?.versionName,
                installedPackage = igPair?.first
            ),
            TargetAppOption(
                targetApp = TargetApp.REDDIT,
                title = "Reddit",
                description = "Promoted post blocker, deleted comment restore & UI cleanups",
                icon = Icons.Filled.Forum,
                installedVersion = redditInfo?.versionName,
                installedPackage = redditInfo?.packageName
            )
        )
    }

    @Composable
    override fun Content() {
        val options = remember { detectInstalledTargetApps() }

        LaunchedEffect(selectedAppsState.value) {
            allowNext(selectedAppsState.value.isNotEmpty())
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Select one or more apps to set up with Hollowify. Nothing is auto-selected — tap the apps you want to manage.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)
                )
            }

            options.forEach { option ->
                val isSelected = option.targetApp in selectedAppsState.value
                val isInstalled = option.installedPackage != null

                val cardContainer by animateColorAsState(
                    targetValue = if (isSelected) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerLow
                    },
                    animationSpec = tween(180),
                    label = "app_card_bg_${option.targetApp.key}"
                )
                val borderColor by animateColorAsState(
                    targetValue = if (isSelected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                    },
                    animationSpec = tween(180),
                    label = "app_card_border_${option.targetApp.key}"
                )

                Surface(
                    onClick = {
                        val current = selectedAppsState.value
                        selectedAppsState.value = if (isSelected) {
                            current - option.targetApp
                        } else {
                            current + option.targetApp
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("setup_select_app_${option.targetApp.key}"),
                    shape = RoundedCornerShape(24.dp),
                    color = cardContainer,
                    border = BorderStroke(if (isSelected) 1.5.dp else 1.dp, borderColor)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = option.icon,
                                    contentDescription = null,
                                    tint = if (isSelected) {
                                        MaterialTheme.colorScheme.onPrimary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        }

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = option.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Surface(
                                    shape = CircleShape,
                                    color = if (isInstalled) {
                                        MaterialTheme.colorScheme.secondaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.surfaceContainerHigh
                                    }
                                ) {
                                    Text(
                                        text = if (isInstalled) "Installed" else "Not installed",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (isInstalled) {
                                            MaterialTheme.colorScheme.onSecondaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        maxLines = 1,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }
                            if (isInstalled && !option.installedVersion.isNullOrBlank()) {
                                Text(
                                    text = "Version ${option.installedVersion}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                text = option.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(
                                    if (isSelected) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.surfaceContainerHigh
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Filled.Check,
                                    contentDescription = "Selected",
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
