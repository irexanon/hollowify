package rex.insta.enhancer.ui.manager.pages.features

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import rex.insta.enhancer.common.config.*
import rex.insta.enhancer.common.ui.theme.LocalPurrfectSkin
import rex.insta.enhancer.ui.util.CircularAlphaTile
import rex.insta.enhancer.ui.util.Dialog as CustomDialog
import rex.insta.enhancer.ui.util.chooseFolder
import rex.insta.enhancer.ui.util.purrfectSwitchColors
import java.io.File

internal data class HiddenUiElementEntry(
    val value: String,
    val label: String,
    val isSelector: Boolean
)

internal fun FeaturesRootSection.queryDisplayName(uri: Uri): String {
    val resolver = context.androidContext.contentResolver
    return runCatching {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index >= 0) cursor.getString(index).orEmpty() else ""
            } else ""
        }.orEmpty()
    }.getOrDefault("")
}

internal fun FeaturesRootSection.makeWorldReadable(file: File) {
    runCatching {
        file.parentFile?.setReadable(true, false)
        file.parentFile?.setExecutable(true, false)
        file.setReadable(true, false)
    }
}

internal fun FeaturesRootSection.getFolderReadablePath(folderUri: String?): String? {
    if (folderUri.isNullOrBlank()) return null
    return runCatching {
        val uri = Uri.parse(folderUri)
        val path = uri.path ?: return folderUri
        if (path.contains("tree/")) {
            path.substringAfter("tree/").replace("primary:", "Internal Storage/").replace(":", "/")
        } else folderUri
    }.getOrDefault(folderUri)
}

internal fun FeaturesRootSection.hiddenUiElementEntries(): List<HiddenUiElementEntry> {
    val uiElements = context.config.root.instagram.hiddenUiElements
    val ids = uiElements.hiddenUiElementIds.getNullable().orEmpty()
        .lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.distinct().toList()
    val selectors = uiElements.hiddenUiElementSelectors.getNullable().orEmpty()
        .lineSequence().map { it.trim() }.filter { it.startsWith("selector:v1|") }.distinct().toList()

    return buildList {
        ids.forEach { add(HiddenUiElementEntry(value = it, label = it, isSelector = false)) }
        selectors.forEach { sel ->
            val label = sel.removePrefix("selector:v1|").split('|').firstOrNull { it.isNotBlank() } ?: sel
            add(HiddenUiElementEntry(value = sel, label = label, isSelector = true))
        }
    }
}

internal fun FeaturesRootSection.removeHiddenUiElement(entry: HiddenUiElementEntry, onConfigChanged: () -> Unit) {
    val uiElements = context.config.root.instagram.hiddenUiElements
    val ids = uiElements.hiddenUiElementIds.getNullable().orEmpty()
        .lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toMutableList()
    val selectors = uiElements.hiddenUiElementSelectors.getNullable().orEmpty()
        .lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toMutableList()

    if (entry.isSelector) selectors.removeAll { it == entry.value }
    else ids.removeAll { it == entry.value }

    uiElements.hiddenUiElementIds.set(ids.joinToString("\n"))
    uiElements.hiddenUiElementSelectors.set(selectors.joinToString("\n"))
    persistInstagramConfig(onConfigChanged)
}

internal fun FeaturesRootSection.clearHiddenUiElements(onConfigChanged: () -> Unit) {
    val uiElements = context.config.root.instagram.hiddenUiElements
    uiElements.hiddenUiElementIds.set("")
    uiElements.hiddenUiElementSelectors.set("")
    persistInstagramConfig(onConfigChanged)
}

@Composable
internal fun FeaturesRootSection.HiddenUiElementsManager(
    refreshNonce: Int,
    onConfigChanged: () -> Unit
) {
    val entries = remember(refreshNonce) { hiddenUiElementEntries() }
    val skin = LocalPurrfectSkin.current
    val cardShape = RoundedCornerShape(18.dp)

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        shape = cardShape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = context.translation.getOrNull("features.properties.instagram.properties.hidden_ui_elements.hidden_elements_title")
                        ?: "Hidden Elements",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                TextButton(
                    onClick = { clearHiddenUiElements(onConfigChanged) },
                    enabled = entries.isNotEmpty(),
                    modifier = Modifier.testTag("clear_hidden_elements_button")
                ) {
                    Icon(Icons.Filled.DeleteSweep, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Unhide All")
                }
            }

            if (entries.isEmpty()) {
                Text(
                    text = "No hidden elements yet. Enable capture mode above and long-press UI elements inside Instagram.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                entries.forEachIndexed { idx, entry ->
                    if (idx > 0) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = entry.label,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (entry.isSelector) "Exact selector" else "Resource ID",
                                style = MaterialTheme.typography.labelSmall,
                                color = skin.textSecondary
                            )
                        }
                        Switch(
                            checked = true,
                            onCheckedChange = { checked ->
                                if (!checked) removeHiddenUiElement(entry, onConfigChanged)
                            },
                            colors = purrfectSwitchColors()
                        )
                    }
                }
            }
        }
    }
}

internal fun FeaturesRootSection.formatPropertyDisplayName(property: PropertyPair<*>): String {
    return context.translation.getOrNull(property.key.propertyName())
        ?: property.key.name
            .replace(Regex("([a-z])([A-Z])"), "$1 $2")
            .replace('_', ' ')
            .replaceFirstChar { it.uppercase() }
}

internal fun FeaturesRootSection.formatPropertyDescription(property: PropertyPair<*>): String? {
    return context.translation.getOrNull(property.key.propertyDescription())?.takeIf { it.isNotBlank() }
}

internal fun FeaturesRootSection.formatPropertyValuePreview(property: PropertyPair<*>): String {
    val raw = property.value.getNullable()
    if (property.key.params.flags.contains(ConfigFlag.FOLDER)) {
        return getFolderReadablePath(raw?.toString()) ?: "Default (Movies/Pictures)"
    }
    return when (property.key.dataType.type) {
        DataProcessors.Type.STRING_UNIQUE_SELECTION -> {
            val key = raw?.toString() ?: "null"
            property.key.propertyOption(context.translation, key)
        }
        DataProcessors.Type.STRING_MULTIPLE_SELECTION -> {
            val list = (raw as? List<*>)?.mapNotNull { it?.toString() }.orEmpty()
            if (list.isEmpty()) "None" else list.joinToString(", ") { property.key.propertyOption(context.translation, it) }
        }
        else -> {
            val text = raw?.toString().orEmpty()
            when (property.key.name) {
                "navigationDefaultTab" -> instagramNavigationTabs.firstOrNull { it.first == text }?.second ?: text
                "confirmRefreshScope" -> instagramConfirmRefreshScopes.firstOrNull { it.first == text }?.second ?: text
                "likeReactionAnimation" -> instagramLikeReactionAnimations.firstOrNull { it.first == text }?.second ?: text
                "navigationTabHidden" -> {
                    val items = text.split(',').map { it.trim() }.filter { it.isNotEmpty() }
                    if (items.isEmpty()) "None" else items.joinToString(", ") { k ->
                        instagramNavigationTabs.firstOrNull { it.first == k }?.second ?: k
                    }
                }
                else -> text.ifBlank { "Not set" }
            }
        }
    }
}

@Composable
internal fun FeaturesRootSection.PropertyCard(
    property: PropertyPair<*>,
    refreshNonce: Int,
    onConfigChanged: () -> Unit,
    onNavigateContainer: (PropertyKey<*>) -> Unit,
    subtitleOverride: String? = null
) {
    val dataType = property.key.dataType.type
    val title = remember(property.key) { formatPropertyDisplayName(property) }
    val description = subtitleOverride ?: remember(property.key) { formatPropertyDescription(property) }
    val requiresRestart = ConfigFlag.REQUIRE_RESTART in property.key.params.flags
    val notices = property.key.params.notices

    var showDialog by remember { mutableStateOf(false) }
    var booleanState by remember(refreshNonce, property.key) {
        mutableStateOf(
            when (dataType) {
                DataProcessors.Type.BOOLEAN -> property.value.getNullable() as? Boolean ?: false
                DataProcessors.Type.CONTAINER -> {
                    val container = property.value.get() as ConfigContainer
                    instagramContainerGlobalState(property.key.name, container)
                }
                else -> false
            }
        )
    }

    val valuePreview = remember(refreshNonce, showDialog) {
        if (dataType != DataProcessors.Type.BOOLEAN && dataType != DataProcessors.Type.CONTAINER) {
            formatPropertyValuePreview(property)
        } else null
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("feature_card_${property.key.name}"),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
        onClick = {
            when {
                dataType == DataProcessors.Type.BOOLEAN -> {
                    val next = !booleanState
                    booleanState = next
                    property.value.setAny(next)
                    applyInstagramBooleanSideEffects(property.key.name, next)
                    persistInstagramConfig(onConfigChanged)
                }
                dataType == DataProcessors.Type.CONTAINER -> {
                    onNavigateContainer(property.key)
                }
                property.key.params.flags.contains(ConfigFlag.FOLDER) -> {
                    routes.activityLauncher.chooseFolder { uri ->
                        if (uri.isNotBlank()) {
                            property.value.setAny(uri)
                            if (property.key.name == "downloaderCustomPath") {
                                context.config.root.instagram.downloader.downloaderCustomUri.set(uri)
                            }
                            persistInstagramConfig(onConfigChanged)
                        }
                    }
                }
                else -> showDialog = true
            }
        }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            property.key.params.icon?.let { icon ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                    modifier = Modifier.size(40.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (requiresRestart) {
                        Icon(
                            imageVector = Icons.Filled.RestartAlt,
                            contentDescription = "Restart required",
                            tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.75f),
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }

                if (!description.isNullOrBlank()) {
                    Text(
                        text = description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (!valuePreview.isNullOrBlank()) {
                    Text(
                        text = valuePreview,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (notices.isNotEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        notices.forEach { notice ->
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.8f)
                            ) {
                                Text(
                                    text = notice.key.replace('_', ' ').uppercase(),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontSize = 10.sp,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                }
            }

            when (dataType) {
                DataProcessors.Type.BOOLEAN -> {
                    Switch(
                        checked = booleanState,
                        onCheckedChange = { next ->
                            booleanState = next
                            property.value.setAny(next)
                            applyInstagramBooleanSideEffects(property.key.name, next)
                            persistInstagramConfig(onConfigChanged)
                        },
                        colors = purrfectSwitchColors(),
                        modifier = Modifier.testTag("feature_switch_${property.key.name}")
                    )
                }
                DataProcessors.Type.CONTAINER -> {
                    val container = property.value.get() as ConfigContainer
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (container.hasGlobalState) {
                            Switch(
                                checked = booleanState,
                                onCheckedChange = { next ->
                                    booleanState = next
                                    container.globalState = next
                                    syncInstagramContainerGlobalState(property.key.name, next)
                                    persistInstagramConfig(onConfigChanged)
                                },
                                colors = purrfectSwitchColors(),
                                modifier = Modifier.testTag("feature_container_switch_${property.key.name}")
                            )
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = "Open $title",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                DataProcessors.Type.INT_COLOR -> {
                    val colorInt = property.value.getNullable() as? Int
                    CircularAlphaTile(selectedColor = colorInt?.let { Color(it) })
                }
                else -> {
                    Icon(
                        imageVector = if (property.key.params.flags.contains(ConfigFlag.FOLDER)) Icons.Filled.FolderOpen else Icons.Filled.Edit,
                        contentDescription = "Edit $title",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }

    if (showDialog) {
        if (dataType == DataProcessors.Type.STRING && property.key.name in instagramSelectionStringProperties) {
            InstagramSelectionStringDialog(
                property = property,
                onDismiss = { showDialog = false },
                onPersist = { persistInstagramConfig(onConfigChanged) }
            )
        } else {
            CustomDialog(onDismissRequest = {
                persistInstagramConfig(onConfigChanged)
                showDialog = false
            }) {
                when (dataType) {
                    DataProcessors.Type.STRING_UNIQUE_SELECTION -> {
                        dialogs.UniqueSelectionDialog(property)
                    }
                    DataProcessors.Type.STRING_MULTIPLE_SELECTION -> {
                        dialogs.MultipleSelectionDialog(property)
                    }
                    DataProcessors.Type.INT_COLOR -> {
                        dialogs.ColorPickerPropertyDialog(property) {
                            persistInstagramConfig(onConfigChanged)
                            showDialog = false
                        }
                    }
                    else -> {
                        dialogs.KeyboardInputDialog(property) {
                            persistInstagramConfig(onConfigChanged)
                            showDialog = false
                        }
                    }
                }
            }
        }
    }
}
