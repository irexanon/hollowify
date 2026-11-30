@file:OptIn(ExperimentalMaterial3Api::class)
package me.eternal.purrfect.ui.manager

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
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
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import me.eternal.purrfect.RemoteSideContext
import me.eternal.purrfect.SharedContextHolder
import me.eternal.purrfect.common.ui.AppMaterialTheme
import me.eternal.purrfect.common.ui.ThemeMode
import me.eternal.purrfect.common.ui.ThemePalette
import me.eternal.purrfect.common.ui.ThemePreferences
import me.eternal.purrfect.ui.manager.components.AestheticDialog
import me.eternal.purrfect.ui.util.ActivityLauncherHelper

class MainActivity : ComponentActivity() {
    private lateinit var navController: NavHostController
    private lateinit var managerContext: RemoteSideContext

    companion object {
        const val RESTART_ACTION = "${me.eternal.purrfect.common.Constants.MODULE_PACKAGE_NAME}.RESTART"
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
        if (::navController.isInitialized.not()) return
        handleAnnouncementIntent(intent)
        handleUpdateIntent(intent)

        intent.getStringExtra("route")?.let { route ->
            navController.popBackStack()
            navController.navigate(route) {
                popUpTo(navController.graph.findStartDestination().id) {
                    inclusive = true
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        if (::managerContext.isInitialized) {
            managerContext.checkForRequirements()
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
            checkForRequirements()
        }
        handleAnnouncementIntent(intent)
        handleUpdateIntent(intent)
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
                intent.getStringExtra("route") ?: run {
                    val def = managerContext.sharedPreferences.getString("manager_default_tab", "home") ?: "home"
                    val allowed = setOf("tasks", "features", "home", "social", "scripts")
                    if (def in allowed) def else "home"
                }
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

                val shouldShowAbiWarning = remember {
                    val deviceIsArm64 = Build.SUPPORTED_ABIS.any { it == "arm64-v8a" || it.startsWith("arm64") }
                    val libDir = context.applicationInfo.nativeLibraryDir.orEmpty()
                    val appIsArm64 = libDir.contains("arm64")
                    deviceIsArm64 && !appIsArm64
                }
                if (shouldShowAbiWarning) {
                    AestheticDialog(
                        onDismissRequest = {},
                        title = managerContext.translation["setup.activity.wrong_apk_title"],
                        text = "",
                        icon = Icons.Filled.Warning,
                        confirmButtonText = managerContext.translation["setup.activity.close_button"],
                        onConfirm = { (context as? Activity)?.finishAffinity() },
                        showCloseButton = false,
                        opaque = true,
                        customContent = {
                            Text(
                                text = managerContext.translation["setup.activity.wrong_apk_message"],
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                lineHeight = 18.sp
                            )
                        }
                    )
                }

                val navBackStackEntry by navController.currentBackStackEntryAsState()
                val currentRoute = navBackStackEntry?.destination?.route
                val fullscreenRoutes = remember {
                    setOf(
                        Routes.CONFIG_IMPORT_CONFIRMATION_ROUTE,
                        Routes.CONFIG_EXPORT_SUMMARY_ROUTE,
                        Routes.FRIEND_TRACKER_CONFIG_EXPORT_ROUTE,
                        Routes.FRIEND_TRACKER_CONFIG_IMPORT_ROUTE
                    )
                }
                val isFullscreen = currentRoute in fullscreenRoutes
                val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()

                // Standard Material 3 Scaffold handles bottomBar padding cleanly via innerPadding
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
        unregisterReceiver(restartReceiver)
    }

    private fun handleAnnouncementIntent(intent: Intent) {
        if (intent.getBooleanExtra("show_announcements", false)) {
            applicationContext.getSharedPreferences("prefs", 0).edit()
                .putBoolean("show_announcements_on_launch", true)
                .apply()
        }
    }

    private fun handleUpdateIntent(intent: Intent) {
        if (intent.getBooleanExtra("show_changelog", false)) {
            val version = intent.getStringExtra("changelog_version")
            applicationContext.getSharedPreferences("prefs", 0).edit()
                .putBoolean("show_changelog_on_launch", true)
                .putString("changelog_version_on_launch", version)
                .apply()
        }
    }
}
