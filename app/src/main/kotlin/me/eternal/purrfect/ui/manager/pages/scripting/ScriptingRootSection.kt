package me.eternal.purrfect.ui.manager.pages.scripting

import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.documentfile.provider.DocumentFile
import androidx.navigation.NavBackStackEntry
import kotlinx.coroutines.*
import me.eternal.purrfect.common.scripting.type.ModuleInfo
import me.eternal.purrfect.common.scripting.ui.EnumScriptInterface
import me.eternal.purrfect.common.scripting.ui.InterfaceManager
import me.eternal.purrfect.common.scripting.ui.ScriptInterface
import me.eternal.purrfect.common.ui.AsyncUpdateDispatcher
import me.eternal.purrfect.common.ui.rememberAsyncMutableState
import me.eternal.purrfect.common.ui.rememberAsyncUpdateDispatcher
import me.eternal.purrfect.common.ui.theme.LocalPurrfectSkin
import me.eternal.purrfect.common.util.ktx.getUrlFromClipboard
import me.eternal.purrfect.common.util.ktx.openLink
import me.eternal.purrfect.storage.isScriptEnabled
import me.eternal.purrfect.storage.setScriptEnabled
import me.eternal.purrfect.ui.manager.Routes
import me.eternal.purrfect.ui.manager.components.AestheticDialog
import me.eternal.purrfect.ui.manager.components.AestheticEmptyState
import me.eternal.purrfect.ui.util.ActivityLauncherHelper
import me.eternal.purrfect.ui.util.chooseFolder
import me.eternal.purrfect.ui.util.pullrefresh.PullRefreshIndicator
import me.eternal.purrfect.ui.util.pullrefresh.pullRefresh
import me.eternal.purrfect.ui.util.pullrefresh.rememberPullRefreshState
import me.eternal.purrfect.ui.util.purrfectSwitchColors

internal object ScriptingSkinPalette {
    val glowPrimary: Color @Composable get() = LocalPurrfectSkin.current.glowPrimary
    val glowSecondary: Color @Composable get() = LocalPurrfectSkin.current.glowSecondary
    val backgroundGradient: Brush @Composable get() = LocalPurrfectSkin.current.backgroundGradient
    val cardOverlay: Brush @Composable get() = LocalPurrfectSkin.current.cardOverlay
    val textPrimary: Color @Composable get() = LocalPurrfectSkin.current.textPrimary
    val textSecondary: Color @Composable get() = LocalPurrfectSkin.current.textSecondary
    val cardOverlayColor: Color @Composable get() = LocalPurrfectSkin.current.cardOverlayColor
}

class ScriptingRootSection : Routes.Route() {
    override val translation by lazy { context.translation.getCategory("manager.scripting") }
    internal lateinit var activityLauncherHelper: ActivityLauncherHelper
    internal val reloadDispatcher = AsyncUpdateDispatcher(updateOnFirstComposition = false)
    internal var selectedTab by mutableStateOf(0)
    private var showImportDialog by mutableStateOf(false)
    private var hasScriptingFolder by mutableStateOf(false)

    override val init: () -> Unit = {
        activityLauncherHelper = ActivityLauncherHelper(context.activity!!)
    }

    override val topBarActions: @Composable (RowScope.() -> Unit) = {
        val coroutineScope = rememberCoroutineScope()

        IconButton(onClick = { routes.navController.navigate("manage_repos") }) {
            Icon(
                imageVector = Icons.Default.Public,
                contentDescription = translation["manage_repos_button"]
            )
        }
        IconButton(onClick = {
            activityLauncherHelper.chooseFolder {
                context.config.root.scripting.moduleFolder.set(it)
                context.config.writeConfig()
                coroutineScope.launch { reloadDispatcher.dispatch() }
            }
        }) {
            Icon(
                imageVector = Icons.Default.FolderOpen,
                contentDescription = translation["open_scripts_folder_button"]
            )
        }
        IconButton(
            onClick = { showImportDialog = true },
            enabled = hasScriptingFolder
        ) {
            Icon(
                imageVector = Icons.Default.Link,
                contentDescription = translation["import_from_url_button"]
            )
        }
    }

    internal suspend fun isScriptInstalledByUrl(scriptUrl: String): Boolean {
        return try {
            val installedScripts = context.scriptManager.getSyncedModules()
            installedScripts.any { module ->
                module.updateUrl?.equals(scriptUrl, ignoreCase = true) == true
            }
        } catch (e: Exception) {
            false
        }
    }

    internal fun downloadScript(scriptUrl: String, onComplete: () -> Unit) {
        context.coroutineScope.launch {
            if (isScriptInstalledByUrl(scriptUrl)) {
                context.shortToast(translation["script_already_installed"])
                return@launch
            }

            runCatching {
                context.shortToast(translation["downloading_script"])
                val moduleInfo = context.scriptManager.importFromUrl(scriptUrl)
                context.shortToast(translation.format("script_downloaded", "name" to moduleInfo.name))
                reloadDispatcher.dispatch()
                onComplete()
            }.onFailure {
                context.log.error("Failed to download script", it)
                context.shortToast(translation["download_script_failed"])
            }
        }
    }

    @Composable
    internal fun ImportRemoteScript(dismiss: () -> Unit) {
        var url by remember { mutableStateOf("") }
        val focusRequester = remember { FocusRequester() }
        var isLoading by remember { mutableStateOf(false) }

        LaunchedEffect(Unit) {
            context.androidContext.getUrlFromClipboard()?.let { url = it }
        }

        AestheticDialog(
            onDismissRequest = dismiss,
            title = translation["import_script_from_url_title"] ?: "Import script from URL",
            text = translation["import_script_warning"] ?: "Are you sure you want to import this script?",
            icon = Icons.Default.Link,
            confirmButtonText = translation["import_button"] ?: "Import",
            dismissButtonText = translation["button.cancel"],
            onDismiss = dismiss,
            loading = isLoading,
            confirmEnabled = url.isNotBlank(),
            showCloseButton = false,
            onConfirm = {
                isLoading = true
                context.coroutineScope.launch {
                    runCatching {
                        if (isScriptInstalledByUrl(url)) {
                            context.shortToast(translation["script_already_installed"] ?: "Script already installed")
                            withContext(Dispatchers.Main) { dismiss() }
                            return@launch
                        }

                        val moduleInfo = context.scriptManager.importFromUrl(url)
                        context.shortToast(translation.format("script_imported", "name" to moduleInfo.name))
                        reloadDispatcher.dispatch()
                        withContext(Dispatchers.Main) { dismiss() }
                        return@launch
                    }.onFailure {
                        context.log.error("Failed to import script", it)
                        context.shortToast(
                            translation.format(
                                "import_failed",
                                "message" to (it.message ?: context.translation["common.unknown"])
                            )
                        )
                    }
                    isLoading = false
                }
            },
            customContent = {
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text(text = translation["enter_url_label"] ?: "Enter URL") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester)
                        .onGloballyPositioned { focusRequester.requestFocus() },
                    singleLine = true
                )
            }
        )
    }

    @Composable
    internal fun ModuleActions(
        script: ModuleInfo,
        canUpdate: Boolean,
        dismiss: () -> Unit
    ) {
        AestheticDialog(
            onDismissRequest = dismiss,
            title = script.displayName ?: script.name,
            text = script.description ?: "",
            icon = Icons.Default.Extension,
            confirmButtonText = "",
            onConfirm = {},
            opaque = true,
            showCloseButton = true,
            customContent = {
                val actions = remember(script, canUpdate) {
                    mutableMapOf<Pair<String, ImageVector>, suspend () -> Unit>().apply {
                        if (canUpdate) {
                            put(translation["update_script_button"] to Icons.Default.Update) {
                                script.updateUrl?.let { downloadScript(it, dismiss) }
                            }
                        }
                        put(translation["open_in_external_editor"] to Icons.Default.OpenInNew) {
                            context.scriptManager.getModulePath(script.name)?.let { path ->
                                context.scriptManager.getScriptsFolder()?.findFile(path)?.uri?.let { uri ->
                                    val intent = Intent(Intent.ACTION_VIEW).apply {
                                        setDataAndType(uri, "text/javascript")
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    context.androidContext.startActivity(
                                        Intent.createChooser(intent, translation["choose_editor_title"])
                                    )
                                }
                            }
                        }
                        put(translation["delete_script_button"] to Icons.Default.DeleteForever) {
                            context.scriptManager.apply {
                                runCatching {
                                    val modulePath = getModulePath(script.name)!!
                                    unloadScript(modulePath)
                                    getScriptsFolder()?.findFile(modulePath)?.delete()
                                    reloadDispatcher.dispatch()
                                    context.shortToast(translation.format("deleted_script", "name" to script.name))
                                    dismiss()
                                }.onFailure {
                                    context.log.error("Failed to delete module", it)
                                    context.shortToast(translation["delete_module_failed"])
                                }
                            }
                        }
                    }.toMap()
                }
                Column(modifier = Modifier.fillMaxWidth()) {
                    actions.entries.forEach { action ->
                        ListItem(
                            modifier = Modifier
                                .clickable { context.coroutineScope.launch { action.value(); dismiss() } }
                                .fillMaxWidth(),
                            leadingContent = {
                                Icon(action.key.second, contentDescription = action.key.first)
                            },
                            headlineContent = { Text(action.key.first) },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent)
                        )
                    }
                }
            }
        )
    }

    @Composable
    internal fun ModuleItem(script: ModuleInfo) {
        var enabled by rememberAsyncMutableState(defaultValue = false, keys = arrayOf(script)) {
            context.database.isScriptEnabled(script.name)
        }
        var openSettings by remember(script) { mutableStateOf(false) }
        var openActions by remember { mutableStateOf(false) }

        val dispatcher = rememberAsyncUpdateDispatcher()
        val reloadCallback = remember { suspend { dispatcher.dispatch() } }
        val latestUpdate by rememberAsyncMutableState(
            defaultValue = null,
            updateDispatcher = dispatcher,
            keys = arrayOf(script)
        ) {
            context.scriptManager.checkForUpdate(script)
        }

        LaunchedEffect(Unit) {
            reloadDispatcher.addCallback(reloadCallback)
        }
        DisposableEffect(Unit) {
            onDispose { reloadDispatcher.removeCallback(reloadCallback) }
        }

        ElevatedCard(
            onClick = { if (enabled) openSettings = !openSettings },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier.size(44.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.Extension,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = script.displayName ?: script.name,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = script.description ?: translation["no_description"],
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        latestUpdate?.let {
                            AssistChip(
                                onClick = { openActions = true },
                                leadingIcon = {
                                    Icon(
                                        Icons.Default.Star,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                },
                                label = { Text(translation.format("update_available", "version" to it.version)) }
                            )
                        }
                    }

                    IconButton(onClick = { openActions = !openActions }) {
                        Icon(
                            imageVector = Icons.Default.Build,
                            contentDescription = translation["actions_button"]
                        )
                    }

                    Switch(
                        checked = enabled,
                        onCheckedChange = { isChecked ->
                            openSettings = false
                            context.coroutineScope.launch(Dispatchers.IO) {
                                runCatching {
                                    val modulePath = context.scriptManager.getModulePath(script.name)!!
                                    context.scriptManager.unloadScript(modulePath)
                                    if (isChecked) {
                                        context.scriptManager.loadScript(modulePath)
                                        context.scriptManager.runtime.getModuleByName(script.name)
                                            ?.callFunction("module.onPurrfectLoad")
                                        context.shortToast(translation.format("loaded_script", "name" to script.name))
                                    } else {
                                        context.shortToast(translation.format("unloaded_script", "name" to script.name))
                                    }
                                    context.database.setScriptEnabled(script.name, isChecked)
                                    withContext(Dispatchers.Main) { enabled = isChecked }
                                }.onFailure { throwable ->
                                    withContext(Dispatchers.Main) { enabled = !isChecked }
                                    context.log.error("Failed to ${if (isChecked) "enable" else "disable"} script", throwable)
                                    context.shortToast(
                                        translation.format(
                                            if (isChecked) "enable_script_failed" else "disable_script_failed"
                                        )
                                    )
                                }
                            }
                        },
                        colors = purrfectSwitchColors()
                    )
                }

                if (openSettings) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    ScriptSettings(script)
                }
            }
        }

        if (openActions) {
            ModuleActions(script = script, canUpdate = latestUpdate != null) { openActions = false }
        }
    }

    @Composable
    internal fun ScriptSettings(script: ModuleInfo) {
        val settingsInterface = remember {
            val module =
                context.scriptManager.runtime.getModuleByName(script.name) ?: return@remember null
            (module.getBinding(InterfaceManager::class))?.buildInterface(EnumScriptInterface.SETTINGS)
        }
        if (settingsInterface == null) {
            Text(
                text = translation["no_settings_for_module"],
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(8.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            ScriptInterface(interfaceBuilder = settingsInterface)
        }
    }

    @Composable
    internal fun ScriptingScreen(nav: NavBackStackEntry) {
        val scriptingFolder = rememberAsyncMutableState(defaultValue = null, updateDispatcher = reloadDispatcher) {
            context.scriptManager.getScriptsFolder()
        }
        LaunchedEffect(scriptingFolder.value) {
            hasScriptingFolder = scriptingFolder.value != null
        }
        val titles = listOf(translation["scripts_tab"], translation["catalog_tab"])

        if (showImportDialog) {
            ImportRemoteScript(dismiss = { showImportDialog = false })
        }

        Column(modifier = Modifier.fillMaxSize()) {
            TabRow(
                selectedTabIndex = selectedTab,
                containerColor = MaterialTheme.colorScheme.surface
            ) {
                titles.forEachIndexed { index, title ->
                    Tab(
                        selected = selectedTab == index,
                        onClick = { selectedTab = index },
                        text = {
                            Text(
                                text = title,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                when (selectedTab) {
                    0 -> InstalledTabContent(scriptingFolder.value)
                    1 -> CatalogTabContent(scriptingFolder.value)
                }
            }
        }
    }

    override val content: @Composable (NavBackStackEntry) -> Unit = { nav ->
        ScriptingScreen(nav)
    }

    @Composable
    internal fun InstalledTabContent(scriptingFolder: DocumentFile?) {
        val scriptModules by rememberAsyncMutableState(
            defaultValue = emptyList(),
            updateDispatcher = reloadDispatcher
        ) { context.scriptManager.sync(); context.scriptManager.getSyncedModules() }
        val coroutineScope = rememberCoroutineScope()
        var refreshing by remember { mutableStateOf(false) }

        LaunchedEffect(Unit) {
            refreshing = true
            withContext(Dispatchers.IO) {
                reloadDispatcher.dispatch()
                refreshing = false
            }
        }

        val pullRefreshState = rememberPullRefreshState(refreshing, onRefresh = {
            refreshing = true
            coroutineScope.launch(Dispatchers.IO) {
                reloadDispatcher.dispatch()
                refreshing = false
            }
        })

        Box(modifier = Modifier.fillMaxSize()) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .pullRefresh(pullRefreshState),
                contentPadding = PaddingValues(
                    start = 12.dp,
                    end = 12.dp,
                    top = 12.dp,
                    bottom = routes.bottomPadding + 24.dp
                ),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    if (scriptingFolder == null && !refreshing) {
                        ElevatedCard(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 24.dp),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    modifier = Modifier.size(56.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Default.FolderOpen,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                            modifier = Modifier.size(28.dp)
                                        )
                                    }
                                }
                                Text(
                                    text = translation["no_scripts_folder_selected_title"],
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    textAlign = TextAlign.Center
                                )
                                Text(
                                    text = translation["select_scripts_folder_toast"],
                                    style = MaterialTheme.typography.bodyMedium,
                                    textAlign = TextAlign.Center,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Button(onClick = {
                                    activityLauncherHelper.chooseFolder {
                                        context.config.root.scripting.moduleFolder.set(it)
                                        context.config.writeConfig()
                                        coroutineScope.launch { reloadDispatcher.dispatch() }
                                    }
                                }) {
                                    Icon(Icons.Default.FolderOpen, contentDescription = null)
                                    Spacer(Modifier.width(8.dp))
                                    Text(translation["select_folder_button"])
                                }
                            }
                        }
                    } else if (scriptModules.isEmpty()) {
                        AestheticEmptyState(
                            icon = Icons.Default.DataObject,
                            title = translation["no_scripts_found_title"],
                            subtitle = translation["use_catalog_to_add_scripts"],
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 36.dp)
                        )
                    }
                }
                items(scriptModules.size, key = { scriptModules[it].name.hashCode() }) { index ->
                    ModuleItem(scriptModules[index])
                }
            }

            PullRefreshIndicator(
                refreshing = refreshing,
                state = pullRefreshState,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 8.dp)
            )
        }

        var scriptingWarning by remember {
            mutableStateOf(context.sharedPreferences.run {
                getBoolean("scripting_warning", true).also {
                    edit().putBoolean("scripting_warning", false).apply()
                }
            })
        }
        if (scriptingWarning) {
            var timeout by remember { mutableIntStateOf(10) }
            LaunchedEffect(Unit) {
                while (timeout > 0) {
                    delay(1000)
                    timeout--
                }
            }
            AestheticDialog(
                onDismissRequest = { if (timeout == 0) scriptingWarning = false },
                title = context.translation["manager.dialogs.scripting_warning.title"] ?: "Scripting Warning",
                text = context.translation["manager.dialogs.scripting_warning.content"]
                    ?: "Be careful with third-party scripts.",
                icon = Icons.Default.Warning,
                confirmButtonText = if (timeout > 0) "${translation["button.ok"]} ($timeout)" else translation["button.ok"],
                onConfirm = { if (timeout == 0) scriptingWarning = false },
                confirmEnabled = timeout == 0,
                showCloseButton = false
            )
        }
    }

    @Composable
    internal fun CatalogTabContent(scriptingFolder: DocumentFile?) {
        if (scriptingFolder == null) {
            AestheticEmptyState(
                icon = Icons.Default.FolderOpen,
                title = translation["no_scripts_folder_selected_title"],
                subtitle = translation["select_scripts_folder_toast"],
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 36.dp)
            )
        } else {
            ScriptCatalog(this@ScriptingRootSection)
        }
    }
}
