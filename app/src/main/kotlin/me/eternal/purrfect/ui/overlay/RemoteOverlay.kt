@file:OptIn(
    androidx.compose.animation.ExperimentalAnimationApi::class,
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.material3.ExperimentalMaterial3Api::class
)
package me.eternal.purrfect.ui.overlay

import android.app.Dialog
import android.content.Intent
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.provider.Settings
import android.view.WindowManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.navigation.compose.rememberNavController
import me.eternal.purrfect.R
import me.eternal.purrfect.RemoteSideContext
import me.eternal.purrfect.common.TargetApp
import me.eternal.purrfect.common.ui.AppMaterialTheme
import me.eternal.purrfect.common.ui.ThemeMode
import me.eternal.purrfect.common.ui.ThemePalette
import me.eternal.purrfect.common.ui.ThemePreferences
import me.eternal.purrfect.common.ui.createComposeView
import me.eternal.purrfect.ui.manager.Navigation
import me.eternal.purrfect.ui.manager.Routes

class RemoteOverlay(
    private val context: RemoteSideContext
) {
    private lateinit var dialog: Dialog
    private var dismissCallback: (() -> Boolean)? = null

    @Composable
    private fun OverlayContent(startRoute: (Routes) -> Routes.Route) {
        val navHostController = rememberNavController()
        LaunchedEffect(Unit) { dismissCallback = { navHostController.popBackStack() } }
        val navigation = remember { Navigation(context, navHostController) }

        Scaffold(
            containerColor = MaterialTheme.colorScheme.surface,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            topBar = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    navigation.TopBar(
                        windowInsets = WindowInsets(0, 0, 0, 0),
                        onClose = { close() }
                    )
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                    )
                }
            }
        ) { innerPadding ->
            navigation.NavContent(
                innerPadding,
                startDestination = remember { startRoute(navigation.routes).routeInfo.id }
            )
        }
    }

    fun close() {
        if (!::dialog.isInitialized || !dialog.isShowing) return
        dismissCallback = null
        context.setTargetAppOverride(null)
        context.sharedPreferences.edit().putBoolean("overlay_active", false).apply()
        context.androidContext.mainExecutor.execute { dialog.dismiss() }
    }

    fun show(targetAppOverride: TargetApp? = null, route: (Routes) -> Routes.Route) {
        if (!Settings.canDrawOverlays(context.androidContext)) {
            val myIntent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)
            myIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            myIntent.setData(Uri.parse("package:" + context.androidContext.packageName))
            context.androidContext.startActivity(myIntent)
            return
        }

        if (::dialog.isInitialized && dialog.isShowing) return

        context.setTargetAppOverride(targetAppOverride)
        context.sharedPreferences.edit().putBoolean("overlay_active", true).apply()
        context.androidContext.mainExecutor.execute {
            dialog = object : Dialog(context.androidContext, R.style.FullscreenOverlayDialog) {
                override fun dismiss() {
                    dismissCallback?.also { if (it()) return }
                    super.dismiss()
                    this@RemoteOverlay.context.sharedPreferences.edit().putBoolean("overlay_active", false).apply()
                    this@RemoteOverlay.context.setTargetAppOverride(null)
                    this@RemoteOverlay.context.config.writeConfig()
                }
            }
            dialog.window?.apply {
                setBackgroundDrawable(ColorDrawable(android.graphics.Color.TRANSPARENT))
                setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
                clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
            }

            dialog.setContentView(
                createComposeView(context.androidContext) {
                    val themeMode by ThemePreferences.getThemeModeFlow(context.androidContext)
                        .collectAsState(initial = ThemeMode.SYSTEM)
                    val themePalette by ThemePreferences.getThemePaletteFlow(context.androidContext)
                        .collectAsState(initial = ThemePalette.MONOCHROME)

                    AppMaterialTheme(themeMode = themeMode, themePalette = themePalette) {
                        val shape = RoundedCornerShape(24.dp)
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.48f))
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null
                                ) { close() }
                                .systemBarsPadding()
                                .padding(horizontal = 14.dp, vertical = 16.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Surface(
                                modifier = Modifier
                                    .widthIn(max = 560.dp)
                                    .fillMaxSize()
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null
                                    ) {},
                                shape = shape,
                                color = MaterialTheme.colorScheme.surface,
                                tonalElevation = 3.dp,
                                shadowElevation = 16.dp,
                                border = BorderStroke(
                                    1.dp,
                                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                                )
                            ) {
                                OverlayContent(route)
                            }
                        }
                    }
                }
            )
            dialog.setCancelable(true)
            dialog.show()
        }
    }
}
