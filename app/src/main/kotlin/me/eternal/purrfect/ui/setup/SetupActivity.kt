@file:OptIn(ExperimentalMaterial3Api::class)
package me.eternal.purrfect.ui.setup

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import me.eternal.purrfect.RemoteSideContext
import me.eternal.purrfect.SharedContextHolder
import me.eternal.purrfect.common.Constants
import me.eternal.purrfect.common.TargetApp
import me.eternal.purrfect.common.bridge.InternalFileHandleType
import me.eternal.purrfect.common.ui.AppMaterialTheme
import me.eternal.purrfect.common.ui.ThemeMode
import me.eternal.purrfect.common.ui.ThemePalette
import me.eternal.purrfect.common.ui.ThemePreferences
import me.eternal.purrfect.ui.manager.components.AestheticDialog
import me.eternal.purrfect.ui.setup.screens.LocalSetupScrollState
import me.eternal.purrfect.ui.setup.screens.LocalSetupViewportHeight
import me.eternal.purrfect.ui.setup.screens.SetupScreen
import me.eternal.purrfect.ui.setup.screens.impl.MappingsScreen
import me.eternal.purrfect.ui.setup.screens.impl.PermissionsScreen
import me.eternal.purrfect.ui.setup.screens.impl.PickLanguageScreen
import me.eternal.purrfect.ui.setup.screens.impl.SaveFolderScreen
import me.eternal.purrfect.ui.setup.screens.impl.SelectTargetAppsScreen

private const val SETUP_SELECTED_APPS_PREF = SetupPreferences.PROGRESS_SELECTED_TARGET_APPS_PREF
private const val SNAPCHAT_BACKGROUND_RETRIGGER_ACTION =
    "${Constants.MODULE_PACKAGE_NAME}.action.SNAPCHAT_BACKGROUND_RETRIGGER"

private val SetupHeaderHexShape = GenericShape { size, _ ->
    val cx = size.width / 2f
    val cy = size.height / 2f
    val radius = minOf(size.width, size.height) * 0.48f
    for (i in 0 until 6) {
        val angle = (PI / 3.0) * i - (PI / 2.0)
        val x = cx + (radius * cos(angle)).toFloat()
        val y = cy + (radius * sin(angle)).toFloat()
        if (i == 0) moveTo(x, y) else lineTo(x, y)
    }
    close()
}

private data class SetupStepMeta(
    val route: String,
    val title: String,
    val subtitle: String,
    val icon: ImageVector
)

class SetupActivity : ComponentActivity() {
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
        super.onCreate(savedInstanceState)

        val setupContext = SharedContextHolder.remote(this).apply {
            activity = this@SetupActivity
        }
        val mappingCompletionMode = intent.getStringExtra(Constants.MAPPINGS_COMPLETION_MODE_EXTRA)
        fun endActivity() {
            setupContext.reload()
            sendBroadcast(Intent("${Constants.MODULE_PACKAGE_NAME}.RESTART"))
            clearMappingsGenerationState(setupContext)
            handleMappingCompletion(mappingCompletionMode, setupContext)
            finish()
        }

        val requirements = intent.getIntExtra("requirements", Requirements.FIRST_RUN)
        val isSnapchatInstallFlow = requirements and Requirements.INSTALL_SNAPCHAT == Requirements.INSTALL_SNAPCHAT
        val setupPrefs = setupContext.sharedPreferences
        fun hasRequirement(requirement: Int) = requirements and requirement == requirement
        val wasInProgress = setupPrefs.getBoolean("setup_in_progress", false)
        val isFirstRunFlow = hasRequirement(Requirements.FIRST_RUN) || wasInProgress
        val persistedRoute = setupPrefs.getString("setup_current_route", null)

        fun persistProgress(route: String, inProgress: Boolean = true) {
            if (!isFirstRunFlow) return
            setupPrefs.edit()
                .putBoolean("setup_in_progress", inProgress)
                .putString("setup_current_route", route)
                .commit()
        }

        fun clearProgress() {
            setupPrefs.edit()
                .remove("setup_in_progress")
                .remove("setup_current_route")
                .remove(SetupPreferences.PROGRESS_SKIP_PATCH_PREF)
                .remove(SetupPreferences.PROGRESS_INSTALL_MODE_PREF)
                .remove(SETUP_SELECTED_APPS_PREF)
                .remove(SetupPreferences.LEGACY_PROGRESS_SELECTED_TARGET_APPS_PREF)
                .commit()
        }

        val selectedAppsState = mutableStateOf(setOf(TargetApp.SNAPCHAT))

        val requiredScreens = mutableListOf<SetupScreen>().apply {
            if (isFirstRunFlow || hasRequirement(Requirements.LANGUAGE)) {
                add(PickLanguageScreen().apply { route = "language" })
            }
            if (isFirstRunFlow || hasRequirement(Requirements.GRANT_PERMISSIONS) || isSnapchatInstallFlow) {
                add(PermissionsScreen(
                    selectedAppsProvider = { selectedAppsState.value.ifEmpty { setOf(TargetApp.SNAPCHAT) } }
                ).apply { route = "permissions" })
            }
            if (isFirstRunFlow || hasRequirement(Requirements.SAVE_FOLDER) || isSnapchatInstallFlow) {
                add(SaveFolderScreen().apply { route = "saveFolder" })
            }
            if (isFirstRunFlow || hasRequirement(Requirements.MAPPINGS) || isSnapchatInstallFlow) {
                add(
                    MappingsScreen(
                        autoStartWhenInstalled = !isFirstRunFlow && hasRequirement(Requirements.MAPPINGS)
                    ).apply { route = "mappings" }
                )
            }
        }

        if (requiredScreens.isEmpty()) {
            endActivity()
            return
        }
        requiredScreens.forEach { screen ->
            screen.context = setupContext
            screen.isFirstRunFlow = isFirstRunFlow
            screen.init()
        }

        if (!isFirstRunFlow && !isSnapchatInstallFlow) {
            clearProgress()
        }

        setContent {
            val context = LocalContext.current
            val themeMode by ThemePreferences.getThemeModeFlow(context).collectAsState(initial = ThemeMode.SYSTEM)
            val themePalette by ThemePreferences.getThemePaletteFlow(context).collectAsState(initial = ThemePalette.MONOCHROME)

            AppMaterialTheme(themeMode = themeMode, themePalette = themePalette) {
                val translation = setupContext.translation
                val navController = rememberNavController()
                var canGoNext by remember { mutableStateOf(false) }
                var lastRoute by rememberSaveable { mutableStateOf("") }
                var currentRoute by rememberSaveable {
                    mutableStateOf(
                        persistedRoute?.takeIf { route -> requiredScreens.any { it.route == route } }
                            ?: requiredScreens.first().route
                    )
                }
                var skipAction by remember { mutableStateOf<(() -> Unit)?>(null) }
                var skipLabel by remember { mutableStateOf<String?>(null) }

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
                        title = translation["setup.activity.wrong_apk_title"],
                        text = "",
                        icon = Icons.Filled.Warning,
                        confirmButtonText = translation["setup.activity.close_button"],
                        onConfirm = { (context as? Activity)?.finishAffinity() },
                        showCloseButton = false,
                        opaque = true,
                        customContent = {
                            Text(
                                text = translation["setup.activity.wrong_apk_message"],
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                lineHeight = 18.sp
                            )
                        }
                    )
                }

                val selectedApps = selectedAppsState.value
                val visibleScreens = remember(selectedApps, isFirstRunFlow, isSnapchatInstallFlow) {
                    val includeMappings = !isFirstRunFlow || isSnapchatInstallFlow || (TargetApp.SNAPCHAT in selectedApps)
                    requiredScreens.filter { screen ->
                        screen.route != "mappings" || includeMappings
                    }
                }
                val currentLocaleKey = setupContext.translation.userLocale
                val stepMeta = remember(currentLocaleKey, visibleScreens) { visibleScreens.map { it.meta(setupContext) } }
                val currentStepIndex = visibleScreens.indexOfFirst { it.route == currentRoute }.let {
                    if (it == -1) 0 else it
                }
                val currentStep = stepMeta[currentStepIndex]
                val currentSetupScreen = visibleScreens.getOrNull(currentStepIndex)
                val animatedProgress by animateFloatAsState(
                    targetValue = (currentStepIndex + 1f) / stepMeta.size.toFloat(),
                    label = "SetupProgress"
                )

                LaunchedEffect(selectedApps) {
                    if (isFirstRunFlow) {
                        setupPrefs.edit()
                            .putString(SETUP_SELECTED_APPS_PREF, SetupPreferences.formatTargetApps(selectedApps))
                            .apply()
                    }
                }

                LaunchedEffect(currentRoute) {
                    persistProgress(currentRoute, true)
                    if (navController.currentDestination?.route != currentRoute) {
                        navController.navigate(currentRoute) {
                            popUpTo(requiredScreens.first().route) { inclusive = false }
                            launchSingleTop = true
                        }
                    }
                    lastRoute = currentRoute
                }

                fun nextScreen() {
                    if (!canGoNext) return
                    canGoNext = false
                    val currentScreen = visibleScreens.getOrNull(currentStepIndex)
                    val proceed = {
                        currentScreen?.onLeave()
                        if (currentStepIndex < visibleScreens.lastIndex) {
                            canGoNext = false
                            skipAction = null
                            skipLabel = null
                            val nextRoute = visibleScreens[currentStepIndex + 1].route
                            currentRoute = nextRoute
                        } else {
                            val finalApps = selectedAppsState.value.ifEmpty { setOf(TargetApp.SNAPCHAT) }
                            if (isFirstRunFlow || isSnapchatInstallFlow) {
                                SetupPreferences.saveSetupChoices(
                                    setupPrefs,
                                    selectedApps = finalApps,
                                    installModeName = null,
                                    skippedAutoSetup = false
                                )
                                SetupPreferences.addCompletedTargets(setupPrefs, finalApps)
                                setupContext.setActiveTargetApp(finalApps.first())
                            }
                            setupContext.config.writeConfig()
                            clearProgress()
                            endActivity()
                        }
                    }
                    currentScreen?.onNext { proceed() } ?: proceed()
                }

                val avenirNext = remember {
                    FontFamily(Font(me.eternal.purrfect.R.font.avenir_next_medium, FontWeight.Medium))
                }

                Scaffold(
                    modifier = Modifier.fillMaxSize(),
                    containerColor = MaterialTheme.colorScheme.background,
                    topBar = {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .statusBarsPadding()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(46.dp)
                                        .clip(SetupHeaderHexShape)
                                        .background(MaterialTheme.colorScheme.primaryContainer),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = currentStep.icon,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = currentStep.title,
                                        fontFamily = avenirNext,
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.Bold,
                                        letterSpacing = (-0.3).sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (currentStep.subtitle.isNotBlank()) {
                                        Text(
                                            text = currentStep.subtitle,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                                ) {
                                    Text(
                                        text = "${currentStepIndex + 1} / ${stepMeta.size}",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                    )
                                }
                            }

                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(7.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxHeight()
                                        .fillMaxWidth(animatedProgress.coerceIn(0f, 1f))
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primary)
                                )
                            }
                        }
                    },
                    bottomBar = {
                        if (currentSetupScreen?.shouldDisableBottomBar != true) {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                tonalElevation = 0.dp,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    HorizontalDivider(
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)
                                    )
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .navigationBarsPadding()
                                            .padding(horizontal = 16.dp, vertical = 14.dp),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        if (skipAction != null) {
                                            OutlinedButton(
                                                onClick = { skipAction?.invoke() },
                                                shape = CircleShape,
                                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                                                modifier = Modifier
                                                    .heightIn(min = 48.dp)
                                                    .testTag("setup_skip_button")
                                            ) {
                                                Text(
                                                    text = skipLabel ?: "Skip",
                                                    style = MaterialTheme.typography.labelLarge,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                            }
                                        }
                                        Button(
                                            onClick = { nextScreen() },
                                            enabled = canGoNext,
                                            shape = CircleShape,
                                            contentPadding = PaddingValues(horizontal = 22.dp, vertical = 12.dp),
                                            modifier = Modifier
                                                .heightIn(min = 48.dp)
                                                .testTag("setup_next_button")
                                        ) {
                                            val isFinal = currentStepIndex >= stepMeta.lastIndex
                                            Text(
                                                text = if (isFinal) {
                                                    translation.getOrNull("setup.activity.finish_button") ?: "Finish"
                                                } else {
                                                    translation.getOrNull("setup.activity.continue_button")
                                                        ?: translation.getOrNull("setup.activity.next_button")
                                                        ?: "Continue"
                                                },
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.Bold
                                            )
                                            Spacer(Modifier.width(8.dp))
                                            Icon(
                                                imageVector = if (isFinal) Icons.Filled.Check else Icons.AutoMirrored.Filled.ArrowForward,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                ) { innerPadding ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        NavHost(
                            navController = navController,
                            startDestination = requiredScreens.first().route,
                            enterTransition = { fadeIn() },
                            exitTransition = { fadeOut() },
                            popEnterTransition = { fadeIn() },
                            popExitTransition = { fadeOut() }
                        ) {
                            requiredScreens.forEach { screen ->
                                val screenRoute = screen.route
                                screen.allowNext = allowNext@{ canGoNextFlag ->
                                    if (screenRoute != currentRoute) return@allowNext
                                    canGoNext = canGoNextFlag
                                }
                                screen.goNext = goNext@{
                                    if (screenRoute != currentRoute) return@goNext
                                    canGoNext = true
                                    nextScreen()
                                }
                                screen.showSkip = { label, action ->
                                    if (screenRoute == currentRoute) {
                                        skipLabel = label
                                        skipAction = action
                                    }
                                }
                                composable(
                                    screen.route,
                                    enterTransition = { slideInHorizontally { it } },
                                    exitTransition = { slideOutHorizontally { -it } },
                                    popEnterTransition = { slideInHorizontally { -it } },
                                    popExitTransition = { slideOutHorizontally { it } }
                                ) {
                                    BackHandler(true) {}
                                    val scrollState = remember(screenRoute) { ScrollState(0) }
                                    LaunchedEffect(screenRoute) {
                                        scrollState.scrollTo(0)
                                    }
                                    BoxWithConstraints(
                                        modifier = Modifier
                                            .widthIn(max = 560.dp)
                                            .fillMaxHeight()
                                    ) {
                                        CompositionLocalProvider(
                                            LocalSetupScrollState provides scrollState,
                                            LocalSetupViewportHeight provides maxHeight
                                        ) {
                                            Box(
                                                modifier = Modifier.fillMaxSize(),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                screen.Content()
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun handleMappingCompletion(mode: String?, setupContext: RemoteSideContext) {
        when (mode) {
            Constants.MAPPINGS_COMPLETION_MODE_FOREGROUND -> reopenSnapchatAfterMappings(setupContext)
            Constants.MAPPINGS_COMPLETION_MODE_BACKGROUND -> retriggerSnapchatInBackground(setupContext)
        }
    }

    private fun clearMappingsGenerationState(setupContext: RemoteSideContext) {
        runCatching {
            val file = InternalFileHandleType.MAPPINGS_GENERATION_STATE.resolve(applicationContext)
            file.delete()
        }.onFailure {
            setupContext.log.warn("Failed to clear mappings generation state after setup completion: ${it.message}")
        }
    }

    private fun reopenSnapchatAfterMappings(setupContext: RemoteSideContext) {
        val launchIntent = packageManager.getLaunchIntentForPackage(Constants.SNAPCHAT_PACKAGE_NAME) ?: return
        startActivity(
            launchIntent.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
        )
    }

    private fun retriggerSnapchatInBackground(setupContext: RemoteSideContext) {
        if (sendSnapchatBackgroundRetriggerBroadcast(setupContext)) return
        startSnapchatBackgroundRetriggerService(setupContext)
    }

    private fun sendSnapchatBackgroundRetriggerBroadcast(setupContext: RemoteSideContext): Boolean {
        val candidates = snapchatBackgroundRetriggerReceivers(setupContext)
        for (receiver in candidates.take(4)) {
            val delivered = runCatching {
                val intent = Intent(SNAPCHAT_BACKGROUND_RETRIGGER_ACTION).apply {
                    component = ComponentName(Constants.SNAPCHAT_PACKAGE_NAME, receiver.name)
                    setPackage(Constants.SNAPCHAT_PACKAGE_NAME)
                    addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
                }
                sendBroadcast(intent)
                true
            }.getOrDefault(false)
            if (delivered) return true
        }
        return false
    }

    private fun startSnapchatBackgroundRetriggerService(setupContext: RemoteSideContext): Boolean {
        val candidates = snapchatBackgroundRetriggerServices(setupContext)
        for (service in candidates.take(2)) {
            val started = runCatching {
                val intent = Intent(SNAPCHAT_BACKGROUND_RETRIGGER_ACTION).apply {
                    component = ComponentName(Constants.SNAPCHAT_PACKAGE_NAME, service.name)
                    setPackage(Constants.SNAPCHAT_PACKAGE_NAME)
                }
                startService(intent)
                true
            }.getOrDefault(false)
            if (started) return true
        }
        return false
    }

    private fun snapchatBackgroundRetriggerReceivers(setupContext: RemoteSideContext): List<ActivityInfo> {
        val receivers = snapPackageInfo(setupContext, PackageManager.GET_RECEIVERS)?.receivers.orEmpty()
        return receivers
            .asSequence()
            .filter { it.exported && it.permission.isNullOrBlank() && it.name.isSafeRetriggerComponentName() }
            .sortedWith(compareByDescending<ActivityInfo> { it.name.receiverRetriggerScore() }.thenBy { it.name })
            .toList()
    }

    private fun snapchatBackgroundRetriggerServices(setupContext: RemoteSideContext): List<ServiceInfo> {
        val services = snapPackageInfo(setupContext, PackageManager.GET_SERVICES)?.services.orEmpty()
        return services
            .asSequence()
            .filter { it.exported && it.permission.isNullOrBlank() && it.name.isSafeRetriggerComponentName() }
            .sortedWith(compareByDescending<ServiceInfo> { it.name.serviceRetriggerScore() }.thenBy { it.name })
            .toList()
    }

    private fun snapPackageInfo(setupContext: RemoteSideContext, flags: Int): PackageInfo? {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.getPackageInfo(
                    Constants.SNAPCHAT_PACKAGE_NAME,
                    PackageManager.PackageInfoFlags.of(flags.toLong())
                )
            } else {
                @Suppress("DEPRECATION")
                packageManager.getPackageInfo(Constants.SNAPCHAT_PACKAGE_NAME, flags)
            }
        }.getOrNull()
    }

    private fun String.isSafeRetriggerComponentName(): Boolean {
        val lowered = lowercase()
        val blockedTokens = listOf(
            "otp", "token", "logout", "payment", "razorpay", "rzp",
            "firebase", "gms", "amazon", "adm", "sms", "authapi"
        )
        return blockedTokens.none { lowered.contains(it) }
    }

    private fun String.receiverRetriggerScore(): Int {
        val lowered = lowercase()
        return when {
            "widgetprovider" in lowered -> 100
            "notification" in lowered -> 60
            "telecom" in lowered || "mute" in lowered -> 30
            else -> 1
        }
    }

    private fun String.serviceRetriggerScore(): Int {
        val lowered = lowercase()
        return when {
            "syncservice" in lowered -> 80
            "authenticatorservice" in lowered -> 40
            else -> 1
        }
    }
}

private fun SetupScreen.meta(context: RemoteSideContext): SetupStepMeta {
    val translation = context.translation
    return when (this) {
        is PickLanguageScreen -> SetupStepMeta(
            route = route,
            title = translation.getOrNull("setup.dialogs.select_language") ?: "Language",
            subtitle = translation.getOrNull("setup.activity.language_subtitle") ?: "",
            icon = Icons.Filled.Language
        )
        is SelectTargetAppsScreen -> SetupStepMeta(
            route = route,
            title = "Choose Apps",
            subtitle = "Select which apps you want to use with Hollowify.",
            icon = Icons.Filled.Apps
        )
        is PermissionsScreen -> SetupStepMeta(
            route = route,
            title = "Permissions",
            subtitle = translation.getOrNull("setup.activity.permissions_subtitle") ?: "",
            icon = Icons.Filled.VerifiedUser
        )
        is SaveFolderScreen -> SetupStepMeta(
            route = route,
            title = "Save Folder",
            subtitle = translation.getOrNull("setup.activity.save_folder_subtitle") ?: "",
            icon = Icons.Filled.Folder
        )
        is MappingsScreen -> SetupStepMeta(
            route = route,
            title = "Snapchat Mappings",
            subtitle = translation.getOrNull("setup.activity.mappings_subtitle") ?: "",
            icon = Icons.Filled.AutoAwesome
        )
        else -> SetupStepMeta(route, route, route, Icons.Filled.Check)
    }
}
