package me.eternal.purrfect

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.CoreComponentFactory
import androidx.documentfile.provider.DocumentFile
import coil.ImageLoader
import coil.decode.VideoFrameDecoder
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import me.eternal.purrfect.bridge.BridgeService
import me.eternal.purrfect.common.BuildConfig
import me.eternal.purrfect.common.Constants
import me.eternal.purrfect.common.ReceiversConfig
import me.eternal.purrfect.common.TargetApp
import me.eternal.purrfect.common.action.EnumAction
import me.eternal.purrfect.common.bridge.wrapper.LocaleWrapper
import me.eternal.purrfect.common.bridge.wrapper.LoggerWrapper
import me.eternal.purrfect.common.bridge.wrapper.MappingsWrapper
import me.eternal.purrfect.common.config.ModConfig
import me.eternal.purrfect.common.config.impl.RootConfig
import me.eternal.purrfect.common.logger.fatalCrash
import me.eternal.purrfect.common.util.snap.SnapWidgetBroadcastReceiverHelper
import me.eternal.purrfect.common.util.constantLazyBridge
import me.eternal.purrfect.common.util.getPurgeTime
import me.eternal.purrfect.e2ee.E2EEImplementation
import me.eternal.purrfect.scripting.RemoteScriptManager
import me.eternal.purrfect.storage.AppDatabase
import me.eternal.purrfect.task.RemoteTaskInterface
import me.eternal.purrfect.task.TaskManager
import me.eternal.purrfect.ui.manager.MainActivity
import me.eternal.purrfect.ui.manager.data.InstallationSummary
import me.eternal.purrfect.ui.manager.data.ModInfo
import me.eternal.purrfect.ui.manager.data.PlatformInfo
import me.eternal.purrfect.ui.manager.data.SnapchatAppInfo
import me.eternal.purrfect.ui.overlay.RemoteOverlay
import me.eternal.purrfect.ui.setup.Requirements
import me.eternal.purrfect.ui.setup.SetupActivity
import me.eternal.purrfect.ui.setup.SetupPreferences
import me.eternal.purrfect.task.AnnouncementCheckWorker
import java.io.ByteArrayInputStream
import java.lang.ref.WeakReference
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import com.tonyodev.fetch2.Fetch
import com.tonyodev.fetch2.FetchConfiguration
import java.io.File
import java.util.concurrent.TimeUnit


class RemoteSideContext(
    val androidContext: Context
) {
    val fetch: Fetch by lazy {
        val fetchConfiguration = FetchConfiguration.Builder(androidContext)
            .setDownloadConcurrentLimit(3)
            .build()
        Fetch.getInstance(fetchConfiguration)
    }
    val coroutineScope = CoroutineScope(Dispatchers.IO)

    private var _activity: WeakReference<ComponentActivity>? = null
    var bridgeService: BridgeService? = null

    var activity: ComponentActivity?
        get() = _activity?.get()
        set(value) { _activity?.clear(); _activity = WeakReference(value) }

    val sharedPreferences: SharedPreferences get() = androidContext.getSharedPreferences("prefs", 0)
    private val _targetAppOverride = mutableStateOf<TargetApp?>(null)
    private var storedTargetApp by mutableStateOf(TargetApp.SNAPCHAT)
    val activeTargetApp: TargetApp
        get() = _targetAppOverride.value ?: storedTargetApp
    val fileHandleManager = RemoteFileHandleManager(this)
    val database = AppDatabase(this)
    val trackerDataManager = me.eternal.purrfect.storage.TrackerDataManagerImpl(database)
    val config = ModConfig(androidContext, constantLazyBridge { fileHandleManager })
    val translation = LocaleWrapper(androidContext, constantLazyBridge { fileHandleManager })
    val mappings = MappingsWrapper(constantLazyBridge { fileHandleManager })
    val taskManager = TaskManager(this)
    val taskInterface = RemoteTaskInterface(this)
    val streaksReminder = StreaksReminder(this)
    val log = LogManager(this)
    val scriptManager = RemoteScriptManager(this)
    val remoteOverlay = RemoteOverlay(this)
    val e2eeImplementation = E2EEImplementation(this)
    val messageLogger by lazy { LoggerWrapper(androidContext) }
    val tracker = RemoteTracker(this)
    val accountStorage = RemoteAccountStorage(this)
    val locationManager = RemoteLocationManager(this)

    init {
        val prefs = androidContext.getSharedPreferences("prefs", 0)
        if (!prefs.contains("debug_test_mode")) {
            prefs.edit().putBoolean("debug_test_mode", true).apply()
        }
    }

    //used to load bitmoji selfies and download previews
    val imageLoader by lazy {
        ImageLoader.Builder(androidContext)
            .dispatcher(Dispatchers.IO)
            .memoryCache {
                MemoryCache.Builder(androidContext)
                    .maxSizePercent(0.25)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(androidContext.cacheDir.resolve("coil-disk-cache"))
                    .maxSizeBytes(1024 * 1024 * 100) // 100MB
                    .build()
            }
            .components { add(VideoFrameDecoder.Factory()) }.build()
    }

    val gson: Gson by lazy { GsonBuilder().setPrettyPrinting().create() }

    fun reload() {
        runCatching {
            runBlocking(Dispatchers.IO) {
                log.init()
                log.verbose("Loading RemoteSideContext")
                config.load()
                ensureAutoUpdateCheckOnUpgrade()
                launch {
                    mappings.apply {
                        init(androidContext)
                    }
                }
                translation.apply {
                    userLocale = config.locale
                    load()
                }
                scheduleAnnouncementCheck()
                database.init()
                streaksReminder.init()
                scriptManager.init()
                launch {
                    taskManager.init()
                    config.root.messaging.messageLogger.takeIf {
                        it.globalState == true
                    }?.autoPurge?.let { getPurgeTime(it.getNullable()) }?.let {
                        messageLogger.purgeAll(it)
                    }

                    config.root.friendTracker.takeIf {
                        it.globalState == true
                    }?.autoPurge?.let { getPurgeTime(it.getNullable()) }?.let {
                        messageLogger.purgeTrackerLogs(it)
                    }
                }
            }
        }.onFailure {
            log.error("Failed to load RemoteSideContext", it)
            androidContext.fatalCrash(it)
        }

        scriptManager.runtime.eachModule {
            callFunction("module.onPurrfectLoad", androidContext)
        }
    }

    val installationSummary by lazy {
        InstallationSummary(
            snapchatInfo = mappings.getSnapchatPackageInfo()?.let {
                val packageName = requireNotNull(it.packageName) { "Package name cannot be null" }
                SnapchatAppInfo(
                    packageName = packageName,
                    version = it.versionName ?: "unknown",
                    versionCode = it.longVersionCode,
                    isLSPatched = it.applicationInfo?.appComponentFactory != CoreComponentFactory::class.java.name,
                    isSplitApk = it.splitNames?.isNotEmpty() ?: false
                )
            },
            modInfo = ModInfo(
                loaderPackageName = MainActivity::class.java.`package`?.name,
                buildPackageName = androidContext.packageName,
                buildVersion = BuildConfig.VERSION_NAME,
                buildVersionCode = BuildConfig.VERSION_CODE.toLong(),
                buildIssuer = androidContext.packageManager.getPackageInfo(androidContext.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
                    ?.signingInfo?.apkContentsSigners?.firstOrNull()?.let {
                        val certFactory = CertificateFactory.getInstance("X509")
                        val cert = certFactory.generateCertificate(ByteArrayInputStream(it.toByteArray())) as X509Certificate
                        cert.issuerDN.toString()
                    } ?: throw Exception("Failed to get certificate info"),
                gitHash = BuildConfig.GIT_HASH,
                isDebugBuild = BuildConfig.DEBUG,
                mappingVersion = mappings.getGeneratedBuildNumber(),
                mappingsOutdated = mappings.isMappingsOutdated()
            ),
            platformInfo = PlatformInfo(
                device = Build.DEVICE,
                androidVersion = Build.VERSION.RELEASE,
                systemAbi = Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown"
            )
        )
    }

    fun longToast(message: Any) {
        androidContext.mainExecutor.execute {
            Toast.makeText(androidContext, message.toString(), Toast.LENGTH_LONG).show()
        }
        log.debug(message.toString())
    }

    fun shortToast(message: Any) {
        androidContext.mainExecutor.execute {
            Toast.makeText(androidContext, message.toString(), Toast.LENGTH_SHORT).show()
        }
        log.debug(message.toString())
    }

    fun hasMessagingBridge() = bridgeService != null && bridgeService?.messagingBridge != null && bridgeService?.messagingBridge?.asBinder()?.pingBinder() == true

    fun checkForRequirements(overrideRequirements: Int? = null): Boolean {
        var requirements = overrideRequirements ?: 0
        if (sharedPreferences.getBoolean("setup_in_progress", false)) {
            requirements = requirements or Requirements.FIRST_RUN
        }
        if (!config.wasPresent) {
            requirements = requirements or Requirements.FIRST_RUN
        }

        val shouldCheckSnapchatSetup = activeTargetApp == TargetApp.SNAPCHAT ||
                SetupPreferences.hasCompletedTarget(sharedPreferences, TargetApp.SNAPCHAT)
        if (shouldCheckSnapchatSetup) {
            config.root.downloader.saveFolder.get().let {
                val allowDefaultSaveFolder = sharedPreferences.getBoolean("downloader_use_default_save_folder", false)
                if (it.isEmpty()) {
                    if (!allowDefaultSaveFolder) {
                        requirements = requirements or Requirements.SAVE_FOLDER
                    }
                } else if (run {
                        val documentFile = runCatching { DocumentFile.fromTreeUri(androidContext, Uri.parse(it)) }.getOrNull()
                        documentFile == null || !documentFile.exists() || !documentFile.canWrite()
                    }) {
                    requirements = requirements or Requirements.SAVE_FOLDER
                }
            }

            if (!sharedPreferences.getBoolean("debug_disable_mapper", false) && mappings.getSnapchatPackageInfo() != null && mappings.isMappingsOutdated()) {
                requirements = requirements or Requirements.MAPPINGS
            }
        }

        if (requirements == 0) return false

        val currentContext = activity ?: androidContext

        Intent(currentContext, SetupActivity::class.java).apply {
            putExtra("requirements", requirements)
            if (currentContext !is Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            currentContext.startActivity(this)
            return true
        }
    }

    fun launchActionIntent(action: EnumAction) {
        val intent = androidContext.packageManager.getLaunchIntentForPackage(
            Constants.SNAPCHAT_PACKAGE_NAME
        )
        if (intent == null) {
            shortToast(translation["toast_snapchat_not_installed"])
            return
        }
        remoteOverlay.close()
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        intent.putExtra(EnumAction.ACTION_PARAMETER, action.key)
        androidContext.startActivity(intent)
    }

    fun openTargetPackage(packageName: String, appLabel: String) {
        val intent = androidContext.packageManager
            .getLaunchIntentForPackage(packageName)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (intent == null) {
            shortToast("$appLabel is not installed")
            return
        }
        androidContext.startActivity(intent)
    }

    fun setActiveTargetApp(targetApp: TargetApp) {
        storedTargetApp = TargetApp.SNAPCHAT
        sharedPreferences.edit().putString(TargetApp.PREF_KEY, TargetApp.SNAPCHAT.key).commit()
    }

    fun packageNameForTargetApp(targetApp: TargetApp): String {
        return Constants.SNAPCHAT_PACKAGE_NAME
    }

    fun setTargetAppOverride(targetApp: TargetApp?) {
        _targetAppOverride.value = targetApp
    }

    fun resetActiveTargetConfig() {
        config.reset()
        config.writeConfig()
    }

    fun requestSocialSnapshotRefresh(
        openSnapchatFirst: Boolean = true,
        snapchatWarmupDelayMs: Long = 1200L,
        returnDelayMs: Long = 1200L
    ) {
        fun sendSocialSnapshotBroadcast() {
            runCatching {
                androidContext.sendBroadcast(
                    SnapWidgetBroadcastReceiverHelper.create(ReceiversConfig.BRIDGE_SYNC_ACTION) {}
                )
            }.onFailure {
                log.error("Failed to request latest social snapshot", it)
            }
        }

        if (!openSnapchatFirst) {
            sendSocialSnapshotBroadcast()
            return
        }

        val snapchatIntent = androidContext.packageManager
            .getLaunchIntentForPackage(Constants.SNAPCHAT_PACKAGE_NAME)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)

        if (snapchatIntent == null) {
            shortToast(translation["toast_snapchat_not_installed"])
            sendSocialSnapshotBroadcast()
            return
        }

        val returnIntent = Intent(androidContext, MainActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP
            )
        }

        val mainHandler = Handler(Looper.getMainLooper())
        runCatching {
            androidContext.startActivity(snapchatIntent)
            mainHandler.postDelayed(
                {
                    runCatching {
                        androidContext.startActivity(returnIntent)
                    }.onFailure {
                        log.error("Failed to return to Purrfect after Snapchat handoff", it)
                    }
                    mainHandler.postDelayed(
                        { sendSocialSnapshotBroadcast() },
                        returnDelayMs
                    )
                },
                snapchatWarmupDelayMs
            )
        }.onFailure {
            log.error("Failed to launch Snapchat for social snapshot refresh", it)
            sendSocialSnapshotBroadcast()
        }
    }

    private fun scheduleAnnouncementCheck() {
        WorkManager.getInstance(androidContext).cancelUniqueWork("purrfect_announcement_check")
    }

    private fun ensureAutoUpdateCheckOnUpgrade() {
        val currentVersion = BuildConfig.VERSION_CODE.toLong()
        val lastVersion = sharedPreferences.getLong("last_build_version_code", -1L)
        val reenabledOnce = sharedPreferences.getBoolean("auto_update_reenabled_once", false)
        if (lastVersion == currentVersion) return
        if (!reenabledOnce) {
            config.root.global.updateSettings.autoUpdateCheck.set(true)
            config.writeConfig()
            sharedPreferences.edit()
                .putBoolean("auto_update_reenabled_once", true)
                .apply()
        }
        sharedPreferences.edit().putLong("last_build_version_code", currentVersion).apply()
    }

    fun syncSkinSettings() {
        runCatching {
            val uiSettings = config.root.global.uiSettings
            sharedPreferences.edit()
                .putString("manager_theme", uiSettings.managerTheme.get())
                .putString("aphelion_skin", uiSettings.aphelionSkin.get())
                .putString("lumina_mode", uiSettings.luminaMode.get())
                .putString("lumina_accent", uiSettings.luminaAccent.get())
                .putString("aether_mode", uiSettings.aetherMode.get())
                .putString("aether_accent", uiSettings.aetherAccent.get())
                .putBoolean("aether_amoled", uiSettings.aetherAmoled.get())
                .putString("cyberware_style", uiSettings.cyberwareStyle.get())
                .apply()
        }
    }

    companion object {
        fun markTargetHooked(context: Context, targetApp: TargetApp) {
            runCatching {
                context.getSharedPreferences("prefs", 0)
                    .edit()
                    .putLong("last_hooked_${targetApp.key}", System.currentTimeMillis())
                    .apply()
            }
        }

        fun isTargetHookedThisBoot(context: Context, targetApp: TargetApp, minTimestamp: Long = 0L): Boolean {
            val lastHooked = context.getSharedPreferences("prefs", 0)
                .getLong("last_hooked_${targetApp.key}", 0L)
            if (lastHooked <= 0L) return false
            val bootEpoch = System.currentTimeMillis() - android.os.SystemClock.elapsedRealtime()
            return lastHooked >= (bootEpoch - 5_000L) && lastHooked >= minTimestamp
        }
    }
}
