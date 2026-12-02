package rex.insta.enhancer.ui.manager

import androidx.compose.foundation.layout.RowScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavGraphBuilder
import rex.insta.enhancer.RemoteSideContext
import rex.insta.enhancer.ui.manager.pages.features.ConfigExportSummaryScreen
import rex.insta.enhancer.ui.manager.pages.features.ConfigImportConfirmationScreen
import rex.insta.enhancer.ui.manager.pages.features.FeaturesRootSection
import rex.insta.enhancer.ui.manager.pages.home.HomeAbout
import rex.insta.enhancer.ui.manager.pages.home.HomeLogs
import rex.insta.enhancer.ui.manager.pages.home.HomeRootSection
import rex.insta.enhancer.ui.manager.pages.home.HomeSettings
import rex.insta.enhancer.ui.util.ActivityLauncherHelper

data class RouteInfo(
    val id: String,
    val key: String = id,
    val icon: ImageVector = Icons.Default.Home,
    val unselectedIcon: ImageVector = icon,
    val primary: Boolean = false,
    val showInNavBar: Boolean = primary,
    val hasOwnTopBar: Boolean = false,
) {
    var translatedKey: Lazy<String>? = null
    val childIds = mutableListOf<String>()
}

@Suppress("unused", "MemberVisibilityCanBePrivate")
class Routes(
    private val context: RemoteSideContext,
) {
    companion object {
        const val CONFIG_IMPORT_CONFIRMATION_ROUTE = "config_import_confirmation"
        const val CONFIG_EXPORT_SUMMARY_ROUTE = "config_export_summary/?exportSensitiveData={exportSensitiveData}"
    }

    lateinit var navController: NavController
    lateinit var activityLauncher: ActivityLauncherHelper
    var navigation: Navigation? = null
    private val routes = mutableListOf<Route>()
    var bottomPadding: androidx.compose.ui.unit.Dp = 0.dp
    var configJsonForImport: String? = null

    val configImportConfirmation = route(
        RouteInfo(CONFIG_IMPORT_CONFIRMATION_ROUTE, hasOwnTopBar = true),
        ConfigImportConfirmationScreen()
    )
    val configExportSummary = route(
        RouteInfo(CONFIG_EXPORT_SUMMARY_ROUTE, hasOwnTopBar = true),
        ConfigExportSummaryScreen()
    )

    val home = route(
        RouteInfo("home", icon = Icons.Filled.Home, unselectedIcon = Icons.Outlined.Home, primary = true, hasOwnTopBar = false),
        HomeRootSection()
    )
    val features = route(
        RouteInfo("features", icon = Icons.Filled.Star, unselectedIcon = Icons.Outlined.StarOutline, primary = true, hasOwnTopBar = true),
        FeaturesRootSection()
    )
    val about = route(RouteInfo("home_about", hasOwnTopBar = false), HomeAbout()).parent(home)
    val settings = route(RouteInfo("home_settings", hasOwnTopBar = false), HomeSettings()).parent(home)
    val homeLogs = route(RouteInfo("home_logs", hasOwnTopBar = false), HomeLogs()).parent(home)

    open class Route {
        open val init: () -> Unit = {}
        open val title: @Composable (() -> Unit)? = null
        open val topBarActions: @Composable RowScope.() -> Unit = {}
        open val floatingActionButton: @Composable () -> Unit = {}
        open val content: @Composable (NavBackStackEntry) -> Unit = {}
        open val customComposables: NavGraphBuilder.() -> Unit = {}

        var parentRoute: Route? = null
            private set

        lateinit var context: RemoteSideContext
        lateinit var routeInfo: RouteInfo
        lateinit var routes: Routes

        open val translation by lazy { context.translation.getCategory("manager.sections.${routeInfo.key.substringBefore("/")}") }

        private fun replaceArguments(id: String, args: Map<String, String>) = args.takeIf { it.isNotEmpty() }?.let {
            args.entries.fold(id) { acc, (key, value) -> acc.replace("{$key}", value) }
        } ?: id

        fun navigate(args: MutableMap<String, String>.() -> Unit = {}) {
            routes.navController.navigate(replaceArguments(routeInfo.id, HashMap<String, String>().apply { args() }))
        }

        fun navigateReset(args: MutableMap<String, String>.() -> Unit = {}) {
            routes.navController.navigate(replaceArguments(routeInfo.id, HashMap<String, String>().apply { args() })) {
                popUpTo(routes.navController.graph.findStartDestination().id) {
                    saveState = true
                }
                launchSingleTop = true
                restoreState = true
            }
        }

        fun parent(route: Route): Route {
            parentRoute = route
            return this
        }
    }

    val currentDestination: String?
        get() = navController.currentBackStackEntry?.destination?.route

    fun getCurrentRoute(navBackStackEntry: NavBackStackEntry?): Route? {
        if (navBackStackEntry == null) return null
        return navBackStackEntry.destination.hierarchy.firstNotNullOfOrNull { destination ->
            routes.firstOrNull { route ->
                route.routeInfo.id == destination.route || route.routeInfo.childIds.contains(destination.route)
            }
        }
    }

    fun getRoutes(): List<Route> = routes

    private fun route(routeInfo: RouteInfo, route: Route): Route {
        route.apply {
            this.routeInfo = routeInfo
            routes = this@Routes
            context = this@Routes.context
            this.routeInfo.translatedKey = lazy {
                context.translation.getOrNull("manager.routes.${route.routeInfo.key.substringBefore("/")}")
                    ?: route.routeInfo.id.replace('_', ' ').replaceFirstChar { it.uppercase() }
            }
        }
        routes.add(route)
        return route
    }
}
