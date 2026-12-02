package rex.insta.enhancer.ui.manager.pages.features

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import rex.insta.enhancer.common.Constants
import rex.insta.enhancer.common.config.*
import rex.insta.enhancer.ui.manager.Routes
import rex.insta.enhancer.ui.manager.components.FloatingTopBar
import rex.insta.enhancer.ui.manager.rememberRouteLazyListState
import rex.insta.enhancer.ui.util.AlertDialogs
import rex.insta.enhancer.ui.util.openFile

class FeaturesRootSection : Routes.Route() {
    companion object {
        const val FEATURE_CONTAINER_ROUTE = "feature_container/{path}"
        const val SEARCH_FEATURE_ROUTE = "search_feature"
    }

    internal val dialogs by lazy { AlertDialogs(context.translation) }
    override val translation by lazy { context.translation.getCategory("manager.sections.features") }

    private data class FlattenedProperty(
        val property: PropertyPair<*>,
        val categoryLabel: String,
        val pathPrefix: String
    )

    private fun featureRootContainer(): ConfigContainer = context.config.root.instagram

    private fun resolveContainerByPath(path: String): Pair<ConfigContainer, String>? {
        val segments = path.split('/').filter { it.isNotBlank() }
        var current: ConfigContainer = featureRootContainer()
        var title = "Features"
        for (segment in segments) {
            val pair = current.properties.entries.firstOrNull { it.key.name == segment } ?: return null
            val child = pair.value.getNullable() as? ConfigContainer ?: return null
            title = formatPropertyDisplayName(PropertyPair(pair.key, pair.value))
            current = child
        }
        return current to title
    }

    private fun flattenProperties(
        container: ConfigContainer,
        categoryLabel: String = "",
        pathPrefix: String = ""
    ): List<FlattenedProperty> {
        val result = mutableListOf<FlattenedProperty>()
        container.properties.forEach { (key, value) ->
            if (ConfigFlag.HIDDEN in key.params.flags) return@forEach
            val pair = PropertyPair(key, value)
            if (key.dataType.type == DataProcessors.Type.CONTAINER) {
                val child = value.getNullable() as? ConfigContainer ?: return@forEach
                val childTitle = formatPropertyDisplayName(pair)
                val nextCategory = if (categoryLabel.isBlank()) childTitle else "$categoryLabel › $childTitle"
                val nextPath = if (pathPrefix.isBlank()) key.name else "$pathPrefix/${key.name}"
                result.addAll(flattenProperties(child, nextCategory, nextPath))
            } else {
                result.add(FlattenedProperty(pair, categoryLabel, pathPrefix))
            }
        }
        return result
    }

    private fun countActiveBooleans(container: ConfigContainer): Int {
        var count = 0
        container.properties.forEach { (key, value) ->
            if (ConfigFlag.HIDDEN in key.params.flags) return@forEach
            when (key.dataType.type) {
                DataProcessors.Type.BOOLEAN -> if (value.getNullable() == true) count++
                DataProcessors.Type.CONTAINER -> {
                    val child = value.getNullable() as? ConfigContainer
                    if (child != null) {
                        if (child.hasGlobalState && instagramContainerGlobalState(key.name, child)) count++
                        count += countActiveBooleans(child)
                    }
                }
                else -> {}
            }
        }
        return count
    }

    @Composable
    private fun FeaturesOverflowMenu(onResetDone: () -> Unit) {
        var expanded by remember { mutableStateOf(false) }
        var showResetConfirm by remember { mutableStateOf(false) }

        Box {
            IconButton(
                onClick = { expanded = true },
                modifier = Modifier.testTag("features_more_menu_button")
            ) {
                Icon(Icons.Filled.MoreVert, contentDescription = "More options")
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                DropdownMenuItem(
                    text = { Text("Export Config") },
                    leadingIcon = { Icon(Icons.Filled.Upload, contentDescription = null) },
                    onClick = {
                        expanded = false
                        routes.configExportSummary.navigate { put("exportSensitiveData", "false") }
                    }
                )
                DropdownMenuItem(
                    text = { Text("Import Config") },
                    leadingIcon = { Icon(Icons.Filled.Download, contentDescription = null) },
                    onClick = {
                        expanded = false
                        routes.activityLauncher.openFile("application/json") { uriString ->
                            runCatching {
                                val text = context.androidContext.contentResolver
                                    .openInputStream(Uri.parse(uriString))
                                    ?.bufferedReader(Charsets.UTF_8)
                                    ?.use { it.readText() } ?: return@openFile
                                routes.configJsonForImport = text
                                routes.configImportConfirmation.navigate()
                            }.onFailure {
                                context.shortToast("Failed to open config: ${it.message}")
                            }
                        }
                    }
                )
                HorizontalDivider()
                DropdownMenuItem(
                    text = { Text("Import Instagram Dev JSON") },
                    leadingIcon = { Icon(Icons.Filled.FileUpload, contentDescription = null) },
                    onClick = {
                        expanded = false
                        importInstagramDevConfigFromManager()
                    }
                )
                DropdownMenuItem(
                    text = { Text("Export Instagram Dev JSON") },
                    leadingIcon = { Icon(Icons.Filled.FileDownload, contentDescription = null) },
                    onClick = {
                        expanded = false
                        exportInstagramDevConfigFromManager()
                    }
                )
                DropdownMenuItem(
                    text = { Text("Update Instagram Database") },
                    leadingIcon = { Icon(Icons.Filled.Storage, contentDescription = null) },
                    onClick = {
                        expanded = false
                        Constants.INSTAGRAM_PACKAGE_NAMES.forEach { pkg ->
                            runCatching {
                                context.androidContext.sendBroadcast(
                                    Intent(Constants.INSTAGRAM_DB_UPDATE_ACTION).setPackage(pkg)
                                )
                            }
                        }
                        context.shortToast("Database update signal sent to Instagram")
                    }
                )
                DropdownMenuItem(
                    text = { Text("Rescan DexKit Hooks") },
                    leadingIcon = { Icon(Icons.Filled.ManageSearch, contentDescription = null) },
                    onClick = {
                        expanded = false
                        context.triggerDexKitRescan()
                    }
                )
                HorizontalDivider()
                DropdownMenuItem(
                    text = { Text("Reset All Features", color = MaterialTheme.colorScheme.error) },
                    leadingIcon = { Icon(Icons.Filled.RestartAlt, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
                    onClick = {
                        expanded = false
                        showResetConfirm = true
                    }
                )
            }
        }

        if (showResetConfirm) {
            AlertDialog(
                onDismissRequest = { showResetConfirm = false },
                title = { Text("Reset Instagram Features?") },
                text = { Text("All InstaEnhancer feature toggles and custom values will be restored to default.") },
                dismissButton = {
                    TextButton(onClick = { showResetConfirm = false }) { Text("Cancel") }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            context.resetInstagramConfig()
                            showResetConfirm = false
                            onResetDone()
                            context.shortToast("Features reset to defaults")
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                    ) { Text("Reset") }
                }
            )
        }
    }

    @Composable
    private fun ContainerScreen(
        configContainer: ConfigContainer,
        title: String,
        pathPrefix: String,
        stateKey: String,
        canNavigateBack: Boolean
    ) {
        var refreshNonce by remember { mutableIntStateOf(0) }
        val listState = rememberRouteLazyListState(stateKey)
        val visibleProperties = remember(configContainer, refreshNonce) {
            configContainer.properties.entries
                .filter { ConfigFlag.HIDDEN !in it.key.params.flags }
                .map { PropertyPair(it.key, it.value) }
        }

        val instagram = context.config.root.instagram
        val showDevTools = configContainer === instagram.developer
        val showEmojiFontTools = configContainer === instagram.misc
        val showDmMarkSeenTools = configContainer === instagram.privacy
        val showReelDownloadTools = configContainer === instagram.downloader
        val showHiddenUiManager = configContainer === instagram.hiddenUiElements

        Column(modifier = Modifier.fillMaxSize()) {
            FloatingTopBar(
                title = title,
                subtitle = if (!canNavigateBack) "Instagram Module" else null,
                onBack = if (canNavigateBack) ({ routes.navController.popBackStack() }) else null,
                actions = {
                    IconButton(
                        onClick = { routes.navController.navigate(SEARCH_FEATURE_ROUTE) },
                        modifier = Modifier.testTag("features_search_button")
                    ) {
                        Icon(Icons.Filled.Search, contentDescription = "Search features")
                    }
                    IconButton(
                        onClick = { context.forceStopInstagram() },
                        modifier = Modifier.testTag("features_force_stop_button")
                    ) {
                        Icon(Icons.Filled.RestartAlt, contentDescription = "Restart Instagram")
                    }
                    FeaturesOverflowMenu(onResetDone = { refreshNonce++ })
                }
            )

            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("features_list_$stateKey"),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(visibleProperties, key = { it.key.name }) { pair ->
                    val activeBadge = if (pair.key.dataType.type == DataProcessors.Type.CONTAINER) {
                        val child = pair.value.getNullable() as? ConfigContainer
                        val active = child?.let { countActiveBooleans(it) } ?: 0
                        val baseDesc = formatPropertyDescription(pair)
                        when {
                            active > 0 && !baseDesc.isNullOrBlank() -> "$active enabled • $baseDesc"
                            active > 0 -> "$active enabled"
                            else -> baseDesc
                        }
                    } else null

                    PropertyCard(
                        property = pair,
                        refreshNonce = refreshNonce,
                        onConfigChanged = { refreshNonce++ },
                        onNavigateContainer = { childKey ->
                            val nextPath = if (pathPrefix.isBlank()) childKey.name else "$pathPrefix/${childKey.name}"
                            routes.navController.navigate("feature_container/${Uri.encode(nextPath)}")
                        },
                        subtitleOverride = activeBadge
                    )
                }

                if (showDevTools) {
                    item(key = "ig_dev_tools") {
                        InstagramDeveloperToolsCard(onConfigChanged = { refreshNonce++ })
                    }
                }
                if (showEmojiFontTools) {
                    item(key = "ig_emoji_font_tools") {
                        InstagramEmojiFontToolsCard(
                            refreshNonce = refreshNonce,
                            onConfigChanged = { refreshNonce++ }
                        )
                    }
                }
                if (showDmMarkSeenTools) {
                    item(key = "ig_dm_mark_seen_tools") {
                        InstagramDmMarkSeenControlCard(
                            refreshNonce = refreshNonce,
                            onConfigChanged = { refreshNonce++ }
                        )
                    }
                }
                if (showReelDownloadTools) {
                    item(key = "ig_reel_download_tools") {
                        InstagramReelDownloadControlCard(
                            refreshNonce = refreshNonce,
                            onConfigChanged = { refreshNonce++ }
                        )
                    }
                }
                if (showHiddenUiManager) {
                    item(key = "ig_hidden_ui_manager") {
                        HiddenUiElementsManager(
                            refreshNonce = refreshNonce,
                            onConfigChanged = { refreshNonce++ }
                        )
                    }
                }

                item(key = "bottom_spacer") {
                    Spacer(Modifier.height(18.dp))
                }
            }
        }
    }

    @Composable
    private fun SearchScreen() {
        var query by remember { mutableStateOf("") }
        var refreshNonce by remember { mutableIntStateOf(0) }
        val focusRequester = remember { FocusRequester() }
        val allProperties = remember { flattenProperties(featureRootContainer()) }

        LaunchedEffect(Unit) {
            runCatching { focusRequester.requestFocus() }
        }

        val filtered = remember(query, allProperties) {
            val q = query.trim().lowercase()
            if (q.isEmpty()) allProperties
            else allProperties.filter { item ->
                val name = formatPropertyDisplayName(item.property).lowercase()
                val desc = formatPropertyDescription(item.property).orEmpty().lowercase()
                val key = item.property.key.name.lowercase()
                val cat = item.categoryLabel.lowercase()
                q in name || q in desc || q in key || q in cat
            }
        }

        Column(modifier = Modifier.fillMaxSize()) {
            FloatingTopBar(
                title = "Search Features",
                onBack = { routes.navController.popBackStack() },
                bottomContent = {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = { Text("Search ghost, download, reels, hushgram...") },
                        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                        trailingIcon = {
                            if (query.isNotEmpty()) {
                                IconButton(onClick = { query = "" }) {
                                    Icon(Icons.Filled.Clear, contentDescription = "Clear search")
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                            .focusRequester(focusRequester)
                            .testTag("features_search_input")
                    )
                }
            )

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (filtered.isEmpty()) {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 48.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "No matching features found",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                } else {
                    items(filtered, key = { "${it.pathPrefix}/${it.property.key.name}" }) { item ->
                        val desc = formatPropertyDescription(item.property)
                        val subtitle = if (!desc.isNullOrBlank()) "${item.categoryLabel} • $desc" else item.categoryLabel
                        PropertyCard(
                            property = item.property,
                            refreshNonce = refreshNonce,
                            onConfigChanged = { refreshNonce++ },
                            onNavigateContainer = {},
                            subtitleOverride = subtitle
                        )
                    }
                }
            }
        }
    }

    override val content: @Composable (NavBackStackEntry) -> Unit = {
        ContainerScreen(
            configContainer = featureRootContainer(),
            title = context.translation.getOrNull("manager.routes.features") ?: "Features",
            pathPrefix = "",
            stateKey = routeInfo.id,
            canNavigateBack = false
        )
    }

    override val customComposables: NavGraphBuilder.() -> Unit = {
        routeInfo.childIds.addAll(listOf(FEATURE_CONTAINER_ROUTE, SEARCH_FEATURE_ROUTE))

        composable(
            route = FEATURE_CONTAINER_ROUTE,
            arguments = listOf(navArgument("path") { type = NavType.StringType })
        ) { backStackEntry ->
            val encodedPath = backStackEntry.arguments?.getString("path").orEmpty()
            val decodedPath = Uri.decode(encodedPath)
            val resolved = remember(decodedPath) { resolveContainerByPath(decodedPath) }
            if (resolved == null) {
                LaunchedEffect(Unit) { routes.navController.popBackStack() }
            } else {
                ContainerScreen(
                    configContainer = resolved.first,
                    title = resolved.second,
                    pathPrefix = decodedPath,
                    stateKey = "container_$decodedPath",
                    canNavigateBack = true
                )
            }
        }

        composable(SEARCH_FEATURE_ROUTE) {
            SearchScreen()
        }
    }
}
