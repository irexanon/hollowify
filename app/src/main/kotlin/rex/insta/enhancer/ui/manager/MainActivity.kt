@file:OptIn(ExperimentalMaterial3Api::class)
package rex.insta.enhancer.ui.manager

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import rex.insta.enhancer.RemoteSideContext
import rex.insta.enhancer.SharedContextHolder
import rex.insta.enhancer.common.Constants
import rex.insta.enhancer.common.ui.AppMaterialTheme
import rex.insta.enhancer.common.ui.ThemeMode
import rex.insta.enhancer.common.ui.ThemePalette
import rex.insta.enhancer.common.ui.ThemePreferences
import rex.insta.enhancer.ui.util.ActivityLauncherHelper

class MainActivity : ComponentActivity() {
    private lateinit var navController: NavHostController
    private lateinit var managerContext: RemoteSideContext

    companion object {
        const val RESTART_ACTION = "${Constants.MODULE_PACKAGE_NAME}.RESTART"
    }

    private val restartReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == RESTART_ACTION) {
                recreate()
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (!::navController.isInitialized) return
        intent.getStringExtra("route")?.let { route ->
            navController.popBackStack()
            navController.navigate(route) {
                popUpTo(navController.graph.findStartDestination().id) {
                    inclusive = true
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(
                Color.Transparent.toArgb(),
                Color.Transparent.toArgb()
            ),
            navigationBarStyle = SystemBarStyle.auto(
                Color.Transparent.toArgb(),
                Color.Transparent.toArgb()
            )
        )
        AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }

        ContextCompat.registerReceiver(
            this,
            restartReceiver,
            IntentFilter(RESTART_ACTION),
            ContextCompat.RECEIVER_EXPORTED
        )

        managerContext = SharedContextHolder.remote(this).apply {
            activity = this@MainActivity
        }

        val routes = Routes(managerContext)
        routes.activityLauncher = ActivityLauncherHelper(this)
        routes.getRoutes().forEach { it.init() }

        setContent {
            val context = LocalContext.current
            val themeMode by ThemePreferences.getThemeModeFlow(context).collectAsState(initial = ThemeMode.SYSTEM)
            val themePalette by ThemePreferences.getThemePaletteFlow(context).collectAsState(initial = ThemePalette.MONOCHROME)

            navController = rememberNavController()
            val navigation = remember {
                Navigation(managerContext, navController, routes.also {
                    it.navController = navController
                })
            }
            routes.navigation = navigation

            val startDestination = remember {
                intent.getStringExtra("route")?.takeIf { it in setOf("home", "features") } ?: "home"
            }

            AppMaterialTheme(
                themeMode = themeMode,
                themePalette = themePalette
            ) {
                val background = MaterialTheme.colorScheme.background
                val isLight = background.luminance() > 0.5f
                val view = LocalView.current
                SideEffect {
                    val window = (view.context as Activity).window
                    WindowCompat.setDecorFitsSystemWindows(window, false)
                    val insetsController = WindowInsetsControllerCompat(window, window.decorView)
                    insetsController.isAppearanceLightStatusBars = isLight
                    insetsController.isAppearanceLightNavigationBars = isLight
                }

                val navBackStackEntry by navController.currentBackStackEntryAsState()
                val currentRoute = navBackStackEntry?.destination?.route
                val fullscreenRoutes = remember {
                    setOf(
                        Routes.CONFIG_IMPORT_CONFIRMATION_ROUTE,
                        Routes.CONFIG_EXPORT_SUMMARY_ROUTE
                    )
                }
                val isFullscreen = currentRoute in fullscreenRoutes
                val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()

                routes.bottomPadding = 16.dp

                Scaffold(
                    modifier = Modifier
                        .fillMaxSize()
                        .nestedScroll(scrollBehavior.nestedScrollConnection),
                    containerColor = MaterialTheme.colorScheme.background,
                    topBar = {
                        if (!isFullscreen) {
                            navigation.TopBar(scrollBehavior)
                        }
                    },
                    bottomBar = {
                        if (!isFullscreen) {
                            navigation.BottomBar()
                        }
                    },
                    floatingActionButton = {
                        if (!isFullscreen) {
                            navigation.Fab()
                        }
                    }
                ) { innerPadding ->
                    navigation.NavContent(innerPadding, startDestination)
                }
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        runCatching { unregisterReceiver(restartReceiver) }
    }
}
