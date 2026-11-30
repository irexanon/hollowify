package me.eternal.purrfect.ui.manager.pages.features

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import me.eternal.purrfect.common.Constants
import me.eternal.purrfect.common.config.ConfigContainer
import me.eternal.purrfect.common.config.PropertyPair
import me.eternal.purrfect.ui.util.openFile
import java.io.File

internal const val INSTAGRAM_EMOJI_FONT_URI = "content://${Constants.MODULE_PACKAGE_NAME}.instagram.emoji/font"

internal val instagramSelectionStringProperties = setOf(
    "navigationTabHidden",
    "navigationTabOrder",
    "navigationDefaultTab",
    "likeReactionAnimation",
    "confirmRefreshScope"
)

internal val instagramNavigationTabs = listOf(
    "home" to "Home",
    "search" to "Search",
    "reels" to "Reels",
    "create" to "Create",
    "direct" to "Direct",
    "shop" to "Shop",
    "profile" to "Profile"
)

internal val instagramLikeReactionAnimations = listOf(
    "ARES_LIKE_ACTIVATION" to "Ares",
    "ANYWAY_LIKE_ACTIVATION" to "Anyway",
    "RINGS_LIKE_ADRIAN" to "Adrian",
    "RINGS_LIKE_AKI_KOCHI" to "Aki Kochi",
    "RINGS_LIKE_BRIAN" to "Brian",
    "RINGS_LIKE_BRICKLEY" to "Brickley",
    "RINGS_LIKE_COLE" to "Cole",
    "RINGS_LIKE_DJAG" to "DJAG",
    "RINGS_LIKE_DOLLY" to "Dolly",
    "RINGS_LIKE_ELYSE" to "Elyse",
    "RINGS_LIKE_FILM" to "Film",
    "RINGS_LIKE_FUTURA" to "Futura",
    "RINGS_LIKE_GABRIEL" to "Gabriel",
    "RINGS_LIKE_GOLLORIA" to "Golloria",
    "RINGS_LIKE_HOMESTEAD" to "Homestead",
    "RINGS_LIKE_KIDS" to "Kids",
    "RINGS_LIKE_LAUFEY" to "Laufey",
    "RINGS_LIKE_LINDA" to "Linda",
    "RINGS_LIKE_MIMLES" to "Mimles",
    "RINGS_LIKE_NIGEL" to "Nigel",
    "RINGS_LIKE_NINA" to "Nina",
    "RINGS_LIKE_OLIVIA" to "Olivia",
    "RINGS_LIKE_SEB" to "Seb",
    "RINGS_LIKE_TWINS" to "Twins",
    "RINGS_LIKE_TYSHAWN" to "Tyshawn",
    "RINGS_LIKE_ZARNA" to "Zarna"
)

internal val instagramConfirmRefreshScopes = listOf(
    "both" to "Feed + Reels",
    "feed" to "Feed only",
    "reels" to "Reels only"
)

internal fun FeaturesRootSection.installedInstagramPackages(): List<String> {
    val packageManager = context.androidContext.packageManager
    return Constants.INSTAGRAM_PACKAGE_NAMES.filter { packageName ->
        runCatching {
            @Suppress("DEPRECATION")
            packageManager.getPackageInfo(packageName, 0)
            true
        }.getOrDefault(false)
    }
}

internal fun FeaturesRootSection.primaryInstagramPackage(): String {
    return installedInstagramPackages().firstOrNull() ?: Constants.INSTAGRAM_PACKAGE_NAME
}

internal fun FeaturesRootSection.persistInstagramConfig(onConfigChanged: () -> Unit) {
    context.config.writeConfig()
    context.mirrorInstagramFeaturePrefs()
    onConfigChanged()
}

internal fun FeaturesRootSection.syncInstagramContainerGlobalState(propertyName: String, enabled: Boolean) {
    if (!context.isInstagramMode) return
    val misc = context.config.root.instagram.misc
    when (propertyName) {
        "notes_location" -> misc.enableNotesLocationSpoof.set(enabled)
        "hidden_chats" -> misc.enableHideChats.set(enabled)
        "custom_date_format" -> misc.enableCustomDateFormat.set(enabled)
        "share_link_domain" -> misc.replaceShareLinkDomain.set(enabled)
    }
}

internal fun FeaturesRootSection.instagramContainerGlobalState(propertyName: String, container: ConfigContainer): Boolean {
    if (!context.isInstagramMode) return container.globalState ?: false
    val misc = context.config.root.instagram.misc
    return when (propertyName) {
        "notes_location" -> misc.notesLocation.globalState ?: misc.enableNotesLocationSpoof.get()
        "hidden_chats" -> misc.hiddenChats.globalState ?: misc.enableHideChats.get()
        "custom_date_format" -> misc.customDateFormat.globalState ?: misc.enableCustomDateFormat.get()
        "share_link_domain" -> misc.shareLinkDomain.globalState ?: misc.replaceShareLinkDomain.get()
        else -> container.globalState ?: false
    }
}

internal fun FeaturesRootSection.applyInstagramBooleanSideEffects(propertyName: String, enabled: Boolean) {
    if (!context.isInstagramMode) return
    val distraction = context.config.root.instagram.distractionFree
    when (propertyName) {
        "isExtremeMode" -> if (enabled) distraction.isDistractionFree.set(true)
        "disableReels" -> if (!enabled) distraction.disableReelsExceptDM.set(false)
        "disableReelsExceptDM" -> if (enabled) distraction.disableReels.set(true)
    }
}

internal fun FeaturesRootSection.importInstagramEmojiFontFromManager(onConfigChanged: () -> Unit) {
    routes.activityLauncher.openFile("*/*") { uriString ->
        if (uriString.isBlank()) return@openFile
        val uri = uriString.toUri()
        runCatching {
            val appContext = context.androidContext
            val displayName = queryDisplayName(uri).ifBlank { uri.lastPathSegment ?: "custom_emoji_font.ttf" }
            val fontFile = File(File(appContext.filesDir, "emoji"), "custom_emoji_font.ttf")
            fontFile.parentFile?.mkdirs()
            appContext.contentResolver.openInputStream(uri)?.use { input ->
                fontFile.outputStream().use { output -> input.copyTo(output) }
            } ?: error("Unable to open selected font")
            Typeface.createFromFile(fontFile)
            makeWorldReadable(fontFile)
            val emojiConfig = context.config.root.instagram.misc.customEmojiFont
            context.config.root.instagram.misc.customEmojiFontEnabled.set(true)
            emojiConfig.customEmojiFontName.set(displayName)
            emojiConfig.customEmojiFontPath.set(fontFile.absolutePath)
            emojiConfig.customEmojiFontUri.set(INSTAGRAM_EMOJI_FONT_URI)
            persistInstagramConfig(onConfigChanged)
            context.shortToast(
                context.translation["features.properties.instagram.properties.misc.custom_emoji_font.imported_toast"]
                    ?: "Custom emoji font imported."
            )
        }.onFailure {
            context.log.error("Failed to import Instagram emoji font", it)
            context.shortToast(
                context.translation["features.properties.instagram.properties.misc.custom_emoji_font.failed_toast"]
                    ?: "Custom emoji font import failed"
            )
        }
    }
}

internal fun FeaturesRootSection.resetInstagramEmojiFont(onConfigChanged: () -> Unit) {
    runCatching {
        File(File(context.androidContext.filesDir, "emoji"), "custom_emoji_font.ttf").delete()
    }
    val emojiConfig = context.config.root.instagram.misc.customEmojiFont
    context.config.root.instagram.misc.customEmojiFontEnabled.set(false)
    emojiConfig.customEmojiFontName.set("")
    emojiConfig.customEmojiFontPath.set("")
    emojiConfig.customEmojiFontUri.set("")
    persistInstagramConfig(onConfigChanged)
    context.shortToast(
        context.translation["features.properties.instagram.properties.misc.custom_emoji_font.reset_toast"]
            ?: "Custom emoji font reset."
    )
}

internal fun FeaturesRootSection.openInstagramDevOptionsFromManager(onConfigChanged: () -> Unit) {
    val developer = context.config.root.instagram.developer
    if (!developer.isDevEnabled.get()) {
        developer.isDevEnabled.set(true)
        persistInstagramConfig(onConfigChanged)
    }
    val packages = installedInstagramPackages().ifEmpty { listOf(Constants.INSTAGRAM_PACKAGE_NAME) }
    val deepLinks = listOf(
        "instagram://settings_devoptions",
        "instagram://developer_options",
        "instagram://settings/developer_options",
        "instagram://internal_settings",
        "instagram://settings/internal",
        "instagram://debug",
        "instagram://debug_settings"
    )
    var opened = false
    for (pkg in packages) {
        for (link in deepLinks) {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(link)).apply {
                setPackage(pkg)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (runCatching { context.androidContext.startActivity(intent); true }.getOrDefault(false)) {
                opened = true
                break
            }
        }
        if (opened) break
    }
    if (!opened) {
        context.shortToast("Unable to open Instagram developer options")
    }
}

internal fun FeaturesRootSection.importInstagramDevConfigFromManager() {
    runCatching {
        context.androidContext.startActivity(
            Intent().apply {
                component = ComponentName(
                    context.androidContext,
                    "me.eternal.purrfect.instagram.InstagramJsonImportActivity"
                )
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                putExtra("target_package", primaryInstagramPackage())
                putExtra("broadcast_action", Constants.INSTAGRAM_DEV_CONFIG_IMPORT_ACTION)
            }
        )
    }.onFailure {
        context.log.error("Failed to start Instagram developer config import", it)
        context.shortToast("Unable to open config importer")
    }
}

internal fun FeaturesRootSection.exportInstagramDevConfigFromManager() {
    val appContext = context.androidContext
    var handled = false
    lateinit var receiver: BroadcastReceiver
    fun unregisterReceiver() {
        runCatching { appContext.unregisterReceiver(receiver) }
    }
    receiver = object : BroadcastReceiver() {
        override fun onReceive(receiverContext: Context, intent: Intent) {
            if (handled || intent.action != Constants.INSTAGRAM_DEV_CONFIG_SEND_ACTION) return
            handled = true
            unregisterReceiver()
            val error = intent.getStringExtra(Constants.INSTAGRAM_DEV_CONFIG_ERROR_EXTRA)
                ?: intent.getStringExtra("error")
            if (!error.isNullOrBlank()) {
                context.shortToast(error)
                return
            }
            val json = intent.getStringExtra(Constants.INSTAGRAM_DEV_CONFIG_JSON_EXTRA)
                ?: intent.getStringExtra("json_content")
            if (json.isNullOrBlank()) {
                context.shortToast("No config data received.")
                return
            }
            runCatching {
                appContext.startActivity(
                    Intent().apply {
                        component = ComponentName(
                            appContext,
                            "me.eternal.purrfect.instagram.InstagramJsonExportActivity"
                        )
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        putExtra(Constants.INSTAGRAM_DEV_CONFIG_JSON_EXTRA, json)
                        putExtra("json_content", json)
                    }
                )
            }.onFailure {
                context.log.error("Failed to start Instagram developer config export", it)
                context.shortToast("Unable to open config exporter")
            }
        }
    }
    runCatching {
        val filter = IntentFilter(Constants.INSTAGRAM_DEV_CONFIG_SEND_ACTION)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            appContext.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
        } else {
            appContext.registerReceiver(receiver, filter)
        }
        val packages = installedInstagramPackages().ifEmpty { listOf(Constants.INSTAGRAM_PACKAGE_NAME) }
        packages.forEach { packageName ->
            appContext.sendBroadcast(
                Intent(Constants.INSTAGRAM_DEV_CONFIG_EXPORT_REQUEST_ACTION)
                    .setPackage(packageName)
            )
        }
        Handler(Looper.getMainLooper()).postDelayed({
            if (!handled) {
                handled = true
                unregisterReceiver()
                context.shortToast("No config data received.")
            }
        }, 10_000L)
    }.onFailure {
        handled = true
        unregisterReceiver()
        context.log.error("Failed to request Instagram developer config export", it)
        context.shortToast("Unable to request config export")
    }
}

@Composable
internal fun FeaturesRootSection.InstagramDeveloperToolsCard(
    onConfigChanged: () -> Unit
) {
    ElevatedCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Developer Config Tools",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            FilledTonalButton(
                onClick = { openInstagramDevOptionsFromManager(onConfigChanged) },
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Filled.DeveloperMode, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Open Instagram Developer Options")
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { importInstagramDevConfigFromManager() },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Filled.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Import JSON", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                OutlinedButton(
                    onClick = { exportInstagramDevConfigFromManager() },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Filled.FileDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Export JSON", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
internal fun FeaturesRootSection.InstagramEmojiFontToolsCard(
    refreshNonce: Int,
    onConfigChanged: () -> Unit
) {
    val currentFontName = remember(refreshNonce) {
        context.config.root.instagram.misc.customEmojiFont.customEmojiFontName.getNullable().orEmpty()
    }
    ElevatedCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = context.translation["features.properties.instagram.properties.misc.custom_emoji_font.name"]
                    ?: "Custom Emoji Font",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = if (currentFontName.isNotBlank()) "Current font: $currentFontName" else "No custom .ttf emoji font imported",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilledTonalButton(
                    onClick = { importInstagramEmojiFontFromManager(onConfigChanged) },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Filled.FontDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = context.translation["features.properties.instagram.properties.misc.custom_emoji_font.import"]
                            ?: "Import Font",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                OutlinedButton(
                    onClick = { resetInstagramEmojiFont(onConfigChanged) },
                    enabled = currentFontName.isNotBlank()
                ) {
                    Text(
                        text = context.translation["features.properties.instagram.properties.misc.custom_emoji_font.reset"]
                            ?: "Reset"
                    )
                }
            }
        }
    }
}

@Composable
internal fun FeaturesRootSection.InstagramDmMarkSeenControlCard(
    refreshNonce: Int,
    onConfigChanged: () -> Unit
) {
    var selectedMode by remember(refreshNonce) {
        mutableStateOf(context.config.root.instagram.privacy.dmMarkSeenControlMode.get())
    }
    val options = listOf(
        "eye" to (context.translation["features.properties.instagram.properties.privacy.mark_seen_eye"] ?: "Eye Button"),
        "hold_gallery" to (context.translation["features.properties.instagram.properties.privacy.mark_seen_gallery_hold"] ?: "Hold Gallery")
    )
    ElevatedCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = context.translation["features.properties.instagram.properties.privacy.mark_seen_control_title"]
                    ?: "DM Mark Seen Control",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                options.forEach { (mode, label) ->
                    val selected = selectedMode == mode
                    FilterChip(
                        selected = selected,
                        onClick = {
                            selectedMode = mode
                            context.config.root.instagram.privacy.dmMarkSeenControlMode.set(mode)
                            persistInstagramConfig(onConfigChanged)
                        },
                        label = { Text(label) },
                        leadingIcon = if (selected) {
                            { Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                        } else null
                    )
                }
            }
        }
    }
}

@Composable
internal fun FeaturesRootSection.InstagramReelDownloadControlCard(
    refreshNonce: Int,
    onConfigChanged: () -> Unit
) {
    var selectedMode by remember(refreshNonce) {
        mutableStateOf(context.config.root.instagram.downloader.reelDownloadControlMode.get())
    }
    val options = listOf(
        "menu" to "Menu",
        "like_long_press" to "Long-Press Like",
        "both" to "Both"
    )
    ElevatedCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = context.translation["features.properties.instagram.properties.downloader.reel_download_mode_title"]
                    ?: "Reel Download Trigger",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                options.forEach { (mode, label) ->
                    val selected = selectedMode == mode
                    FilterChip(
                        selected = selected,
                        onClick = {
                            selectedMode = mode
                            context.config.root.instagram.downloader.reelDownloadControlMode.set(mode)
                            persistInstagramConfig(onConfigChanged)
                        },
                        label = { Text(label) },
                        leadingIcon = if (selected) {
                            { Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                        } else null
                    )
                }
            }
        }
    }
}

@Composable
internal fun FeaturesRootSection.InstagramSelectionStringDialog(
    property: PropertyPair<*>,
    onDismiss: () -> Unit,
    onPersist: () -> Unit
) {
    val propertyName = property.key.name
    val title = context.translation[property.key.propertyName()] ?: propertyName

    when (propertyName) {
        "navigationTabHidden" -> {
            val initial = remember {
                property.value.getNullable()?.toString().orEmpty()
                    .split(',').map { it.trim() }.filter { it.isNotEmpty() }
            }
            val hidden = remember { mutableStateListOf<String>().apply { addAll(initial) } }
            AlertDialog(
                onDismissRequest = onDismiss,
                title = { Text(title) },
                text = {
                    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                        instagramNavigationTabs.forEach { (value, label) ->
                            val isChecked = value in hidden
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        if (isChecked) hidden.remove(value) else if (hidden.size < instagramNavigationTabs.size - 1) hidden.add(value)
                                    }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = isChecked,
                                    onCheckedChange = { checked ->
                                        if (checked && hidden.size < instagramNavigationTabs.size - 1) {
                                            if (value !in hidden) hidden.add(value)
                                        } else if (!checked) {
                                            hidden.remove(value)
                                        }
                                    }
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(label)
                            }
                        }
                    }
                },
                dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
                confirmButton = {
                    Button(onClick = {
                        property.value.setAny(hidden.distinct().joinToString(","))
                        onPersist()
                        onDismiss()
                    }) { Text("Save") }
                }
            )
        }

        "navigationDefaultTab", "likeReactionAnimation", "confirmRefreshScope" -> {
            val choices = when (propertyName) {
                "navigationDefaultTab" -> instagramNavigationTabs
                "likeReactionAnimation" -> instagramLikeReactionAnimations
                else -> instagramConfirmRefreshScopes
            }
            var selected by remember {
                mutableStateOf(property.value.getNullable()?.toString().orEmpty().ifBlank { choices.first().first })
            }
            AlertDialog(
                onDismissRequest = onDismiss,
                title = { Text(title) },
                text = {
                    Column(
                        modifier = Modifier
                            .heightIn(max = 360.dp)
                            .verticalScroll(rememberScrollState())
                    ) {
                        choices.forEach { (value, label) ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { selected = value }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(selected = selected == value, onClick = { selected = value })
                                Spacer(Modifier.width(8.dp))
                                Text(label)
                            }
                        }
                    }
                },
                dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
                confirmButton = {
                    Button(onClick = {
                        property.value.setAny(selected)
                        onPersist()
                        onDismiss()
                    }) { Text("Save") }
                }
            )
        }

        "navigationTabOrder" -> {
            val initialOrder = remember {
                val parsed = property.value.getNullable()?.toString().orEmpty()
                    .split(',').map { it.trim() }.filter { it.isNotEmpty() }.toMutableList()
                instagramNavigationTabs.forEach { (k, _) -> if (k !in parsed) parsed.add(k) }
                parsed
            }
            val order = remember { mutableStateListOf<String>().apply { addAll(initialOrder) } }
            AlertDialog(
                onDismissRequest = onDismiss,
                title = { Text(title) },
                text = {
                    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                        order.forEachIndexed { index, value ->
                            val label = instagramNavigationTabs.firstOrNull { it.first == value }?.second ?: value
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(label, modifier = Modifier.weight(1f))
                                IconButton(
                                    onClick = {
                                        if (index > 0) order.add(index - 1, order.removeAt(index))
                                    },
                                    enabled = index > 0
                                ) { Icon(Icons.Filled.KeyboardArrowUp, contentDescription = "Move up") }
                                IconButton(
                                    onClick = {
                                        if (index < order.lastIndex) order.add(index + 1, order.removeAt(index))
                                    },
                                    enabled = index < order.lastIndex
                                ) { Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Move down") }
                            }
                        }
                    }
                },
                dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
                confirmButton = {
                    Button(onClick = {
                        property.value.setAny(order.joinToString(","))
                        onPersist()
                        onDismiss()
                    }) { Text("Save") }
                }
            )
        }

        else -> onDismiss()
    }
}
