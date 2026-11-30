package me.eternal.purrfect.ui.manager

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.navigation
import me.eternal.purrfect.RemoteSideContext

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
class Navigation(
    internal val context: RemoteSideContext,
    private val navController: NavHostController,
    val routes: Routes = Routes(context).also { it.navController = navController }
) {
    private val translation by lazy { context.translation.getCategory("manager.navigation") }
    var openBottomBarCustomization by mutableStateOf(false)
    var globalScrollOffset by mutableIntStateOf(0)

    @Composable
    fun TopBar(
        scrollBehavior: TopAppBarScrollBehavior? = null,
        windowInsets: WindowInsets = TopAppBarDefaults.windowInsets,
        onClose: (() -> Unit)? = null
    ) {
        val navBackStackEntry by navController.currentBackStackEntryAsState()
        val currentRoute = remember(navBackStackEntry) { routes.getCurrentRoute(navBackStackEntry) }
        if (currentRoute?.routeInfo?.hasOwnTopBar == true) return

        val canGoBack = remember(navBackStackEntry) {
            currentRoute?.let {
                !it.routeInfo.primary || it.routeInfo.childIds.contains(routes.currentDestination)
            } == true
        }

        TopAppBar(
            scrollBehavior = scrollBehavior,
            windowInsets = windowInsets,
            title = {
                currentRoute?.apply {
                    title?.invoke() ?: routeInfo.translatedKey?.value?.let {
                        Text(
                            text = it,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            },
            navigationIcon = {
                if (canGoBack) {
                    IconButton(
                        onClick = { navController.popBackStack() },
                        modifier = Modifier.testTag("top_bar_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back"
                        )
                    }
                }
            },
            actions = {
                currentRoute?.topBarActions?.invoke(this)
                if (onClose != null) {
                    IconButton(
                        onClick = onClose,
                        modifier = Modifier.testTag("overlay_close_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "Close"
                        )
                    }
                }
            }
        )
    }

    @Composable
    fun BottomBar() {
        val navBackStackEntry by navController.currentBackStackEntryAsState()
        val currentRoute = remember(navBackStackEntry) { routes.getCurrentRoute(navBackStackEntry) }

        val isLimitedTargetMode = context.isLimitedTargetMode
        val availableRoutes = remember(isLimitedTargetMode) {
            if (isLimitedTargetMode) {
                listOf(routes.home, routes.features)
            } else {
                listOf(routes.home, routes.features, routes.tasks, routes.social, routes.scripting, routes.friendTracker)
            }
        }
        val availableRouteMap = remember(availableRoutes) { availableRoutes.associateBy { it.routeInfo.id } }

        val prefs = remember { context.sharedPreferences }
        val defaultOrder = remember(isLimitedTargetMode) {
            if (isLimitedTargetMode) listOf("home", "features") else listOf("home", "features", "tasks")
        }

        fun loadSelected(): List<String> {
            if (isLimitedTargetMode) return defaultOrder
            val raw = prefs.getString("manager_nav_tabs", null)
                ?.split(',')
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                ?: emptyList()
            val cleaned = raw.filter { availableRouteMap.containsKey(it) }
            val list = (if (cleaned.isNotEmpty()) cleaned else defaultOrder).distinct()
            return list.take(5)
        }

        var defaultTabId by remember(isLimitedTargetMode) {
            mutableStateOf(if (isLimitedTargetMode) "home" else prefs.getString("manager_default_tab", "home") ?: "home")
        }
        fun saveDefault(id: String) {
            if (isLimitedTargetMode) return
            defaultTabId = id
            prefs.edit().putString("manager_default_tab", id).apply()
        }

        fun saveSelected(ids: List<String>) {
            if (isLimitedTargetMode) return
            if (defaultTabId !in ids) {
                val candidate = when {
                    "home" in ids -> "home"
                    ids.isNotEmpty() -> ids.first()
                    else -> defaultTabId
                }
                saveDefault(candidate)
            }
            prefs.edit().putString("manager_nav_tabs", ids.joinToString(",")).apply()
        }

        var selectedTabIds by remember(isLimitedTargetMode) { mutableStateOf(loadSelected()) }
        val selectedRoutes = remember(selectedTabIds, availableRouteMap) { selectedTabIds.mapNotNull { availableRouteMap[it] } }

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("bottom_navigation_bar"),
            color = MaterialTheme.colorScheme.surfaceContainer
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                selectedRoutes.forEach { route ->
                    val isSelected = currentRoute == route || currentRoute?.parentRoute == route
                    val label = context.translation["manager.routes.${route.routeInfo.key.substringBefore("/")}"] ?: route.routeInfo.id

                    Surface(
                        onClick = { route.navigateReset() },
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 56.dp)
                            .testTag("nav_tab_${route.routeInfo.id}"),
                        shape = RoundedCornerShape(22.dp),
                        color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                        contentColor = if (isSelected) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp, vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically)
                        ) {
                            Icon(
                                imageVector = if (isSelected) route.routeInfo.icon else route.routeInfo.unselectedIcon,
                                contentDescription = label,
                                modifier = Modifier.size(22.dp)
                            )
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            }
        }

        if (openBottomBarCustomization) {
            val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
            ModalBottomSheet(
                onDismissRequest = { openBottomBarCustomization = false },
                sheetState = sheetState
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = translation["customize_bottom_bar_title"] ?: "Customize Bottom Bar",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = translation["customize_bottom_bar_subtitle"] ?: "Select up to 5 tabs and pick default tab",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 300.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        itemsIndexed(selectedTabIds, key = { _, id -> id }) { index, id ->
                            val route = availableRouteMap[id] ?: return@itemsIndexed
                            val label = context.translation["manager.routes.${route.routeInfo.key.substringBefore("/")}"] ?: id
                            ElevatedCard(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(route.routeInfo.icon, contentDescription = null)
                                    Spacer(Modifier.width(12.dp))
                                    Text(
                                        text = label,
                                        modifier = Modifier.weight(1f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    IconButton(
                                        onClick = {
                                            if (index > 0) {
                                                val list = selectedTabIds.toMutableList()
                                                list.add(index - 1, list.removeAt(index))
                                                selectedTabIds = list
                                                saveSelected(list)
                                            }
                                        },
                                        enabled = index > 0
                                    ) {
                                        Icon(Icons.Filled.KeyboardArrowUp, contentDescription = "Move up")
                                    }
                                    IconButton(
                                        onClick = {
                                            if (index < selectedTabIds.lastIndex) {
                                                val list = selectedTabIds.toMutableList()
                                                list.add(index + 1, list.removeAt(index))
                                                selectedTabIds = list
                                                saveSelected(list)
                                            }
                                        },
                                        enabled = index < selectedTabIds.lastIndex
                                    ) {
                                        Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Move down")
                                    }
                                    RadioButton(
                                        selected = defaultTabId == id,
                                        onClick = { saveDefault(id) }
                                    )
                                    IconButton(
                                        onClick = {
                                            if (selectedTabIds.size > 1 && id != defaultTabId && id != "home") {
                                                val list = selectedTabIds.toMutableList().also { it.removeAt(index) }
                                                selectedTabIds = list
                                                saveSelected(list)
                                            }
                                        },
                                        enabled = id != defaultTabId && id != "home"
                                    ) {
                                        Icon(Icons.Filled.Close, contentDescription = "Remove")
                                    }
                                }
                            }
                        }
                    }

                    val unselectedRoutes = availableRoutes.filter { it.routeInfo.id !in selectedTabIds }
                    if (unselectedRoutes.isNotEmpty() && selectedTabIds.size < 5) {
                        Text(
                            text = translation["available_tabs_title"] ?: "Available Tabs",
                            style = MaterialTheme.typography.titleSmall
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            unselectedRoutes.forEach { route ->
                                val id = route.routeInfo.id
                                val label = context.translation["manager.routes.${route.routeInfo.key.substringBefore("/")}"] ?: id
                                AssistChip(
                                    onClick = {
                                        if (selectedTabIds.size < 5) {
                                            selectedTabIds = selectedTabIds + id
                                            saveSelected(selectedTabIds)
                                        }
                                    },
                                    label = { Text(label) },
                                    leadingIcon = { Icon(route.routeInfo.icon, contentDescription = null) }
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        OutlinedButton(
                            onClick = {
                                selectedTabIds = defaultOrder
                                saveSelected(defaultOrder)
                                saveDefault("home")
                            }
                        ) {
                            Text(translation["reset_button"] ?: "Reset")
                        }
                        Button(onClick = { openBottomBarCustomization = false }) {
                            Text(translation["done_button"] ?: "Done")
                        }
                    }
                }
            }
        }
    }

    @Composable
    fun FloatingBottomBar() = BottomBar()

    @Composable
    fun Fab() {
        val navBackStackEntry by navController.currentBackStackEntryAsState()
        remember(navBackStackEntry) { routes.getCurrentRoute(navBackStackEntry) }?.floatingActionButton?.invoke()
    }

    @Composable
    fun NavContent(paddingValues: PaddingValues, startDestination: String) {
        NavHost(
            navController = navController,
            startDestination = startDestination,
            modifier = Modifier.padding(paddingValues),
            enterTransition = { EnterTransition.None },
            exitTransition = { ExitTransition.None },
            popEnterTransition = { EnterTransition.None },
            popExitTransition = { ExitTransition.None }
        ) {
            routes.getRoutes().filter { it.parentRoute == null }.forEach { route ->
                val children = routes.getRoutes().filter { it.parentRoute == route }
                if (children.isEmpty()) {
                    val isSummaryScreen = route.routeInfo.id == Routes.CONFIG_IMPORT_CONFIRMATION_ROUTE ||
                            route.routeInfo.id == Routes.CONFIG_EXPORT_SUMMARY_ROUTE ||
                            route.routeInfo.id == Routes.FRIEND_TRACKER_CONFIG_EXPORT_ROUTE ||
                            route.routeInfo.id == Routes.FRIEND_TRACKER_CONFIG_IMPORT_ROUTE
                    val animatedRoutes = setOf("friend_tracker_catalog", "manage_friend_tracker_repos", "manage_script_repos", "manage_repos")
                    val isAnimatedRoute = animatedRoutes.contains(route.routeInfo.id)
                    composable(
                        route.routeInfo.id,
                        enterTransition = { if (isSummaryScreen || isAnimatedRoute) slideInHorizontally { it } else EnterTransition.None },
                        exitTransition = { if (isSummaryScreen || isAnimatedRoute) slideOutHorizontally { -it } else ExitTransition.None },
                        popEnterTransition = { if (isSummaryScreen || isAnimatedRoute) slideInHorizontally { -it } else EnterTransition.None },
                        popExitTransition = { if (isSummaryScreen || isAnimatedRoute) slideOutHorizontally { it } else ExitTransition.None }
                    ) { route.content.invoke(it) }
                    route.customComposables.invoke(this)
                } else {
                    navigation("main_" + route.routeInfo.id, route.routeInfo.id) {
                        composable("main_" + route.routeInfo.id) { route.content.invoke(it) }
                        children.forEach { child ->
                            composable(child.routeInfo.id) { child.content.invoke(it) }
                        }
                        route.customComposables.invoke(this)
                    }
                }
            }
        }
    }

    @Composable fun FloatingActionButton() = Fab()
    @Composable fun Content(paddingValues: PaddingValues, startDestination: String) = NavContent(paddingValues, startDestination)
}
