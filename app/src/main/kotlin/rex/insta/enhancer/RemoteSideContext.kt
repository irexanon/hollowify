package rex.insta.enhancer

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageInfo
import android.os.Build
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.ComponentActivity
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import rex.insta.enhancer.common.BuildConfig
import rex.insta.enhancer.common.Constants
import rex.insta.enhancer.common.bridge.wrapper.LocaleWrapper
import rex.insta.enhancer.common.config.ModConfig
import rex.insta.enhancer.common.config.impl.RootConfig
import java.io.File
import java.lang.ref.WeakReference

class RemoteSideContext(
    val androidContext: Context
) {
    val coroutineScope = CoroutineScope(Dispatchers.IO)

    private var _activity: WeakReference<ComponentActivity>? = null
    var activity: ComponentActivity?
        get() = _activity?.get()
        set(value) {
            _activity?.clear()
            _activity = value?.let { WeakReference(it) }
        }

    val sharedPreferences: SharedPreferences
        get() = androidContext.getSharedPreferences("prefs", Context.MODE_PRIVATE)

    val config = ModConfig(androidContext)
    val translation = LocaleWrapper(androidContext)
    val log = LogManager(this)
    val gson: Gson by lazy { GsonBuilder().setPrettyPrinting().create() }

    val isInstagramMode: Boolean get() = true

    fun reload() {
        runCatching {
            runBlocking(Dispatchers.IO) {
                log.init()
                config.load()
                config.onConfigWritten = {
                    if (config.isInitialized()) {
                        mirrorInstagramFeaturePrefs()
                    }
                }
                mirrorInstagramFeaturePrefs()
                translation.apply {
                    userLocale = config.locale
                    load()
                }
            }
        }.onFailure {
            log.error("Failed to load RemoteSideContext", it)
        }
    }

    fun shortToast(message: Any) {
        androidContext.mainExecutor.execute {
            Toast.makeText(androidContext, message.toString(), Toast.LENGTH_SHORT).show()
        }
    }

    fun longToast(message: Any) {
        androidContext.mainExecutor.execute {
            Toast.makeText(androidContext, message.toString(), Toast.LENGTH_LONG).show()
        }
    }

    fun queryInstalledInstagram(): Pair<String, PackageInfo>? {
        val pm = androidContext.packageManager
        return Constants.INSTAGRAM_PACKAGE_NAMES.firstNotNullOfOrNull { pkg ->
            runCatching {
                @Suppress("DEPRECATION")
                pkg to pm.getPackageInfo(pkg, 0)
            }.getOrNull()
        }
    }

    fun openInstagram() {
        val installed = queryInstalledInstagram()
        if (installed == null) {
            shortToast("Instagram is not installed")
            return
        }
        val (pkg, _) = installed
        val intent = androidContext.packageManager.getLaunchIntentForPackage(pkg)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (intent == null) {
            shortToast("Unable to launch Instagram")
            return
        }
        runCatching { androidContext.startActivity(intent) }
            .onFailure { shortToast("Failed to open Instagram: ${it.message}") }
    }

    fun forceStopInstagram() {
        Constants.INSTAGRAM_PACKAGE_NAMES.forEach { pkg ->
            runCatching {
                androidContext.sendBroadcast(
                    Intent(Constants.INSTAGRAM_FORCE_STOP_ACTION).setPackage(pkg)
                )
            }
        }
        shortToast("Sent close signal to Instagram")
    }

    fun triggerDexKitRescan() {
        val installed = queryInstalledInstagram()
        if (installed == null) {
            shortToast("Instagram is not installed")
            return
        }
        val (_, pkgInfo) = installed
        val appInfo = pkgInfo.applicationInfo ?: run {
            shortToast("Unable to locate Instagram APK")
            return
        }
        val version = pkgInfo.versionName ?: pkgInfo.longVersionCode.toString()
        val splitPaths = appInfo.splitPublicSourceDirs ?: appInfo.splitSourceDirs
        androidContext.getSharedPreferences("purrfect_insta_dexkit_cache", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .apply()
        val scanIntent = Intent(Constants.INSTAGRAM_DEXKIT_SCAN_ACTION).apply {
            setClassName(androidContext.packageName, "rex.insta.enhancer.instagram.InstagramDexKitScanReceiver")
            putExtra("apk_path", appInfo.sourceDir)
            if (!splitPaths.isNullOrEmpty()) {
                putExtra("apk_paths", splitPaths)
            }
            putExtra("app_version", version)
        }
        androidContext.sendBroadcast(scanIntent)
        shortToast("Started DexKit rescan for Instagram v$version")
    }

    fun getInstagramFeaturesMap(): Map<String, Any> = config.root.instagram.featureMap()

    fun getInstagramFeaturesJson(): String = Gson().toJson(getInstagramFeaturesMap())

    fun mirrorInstagramFeaturePrefs() {
        if (!config.isInitialized()) return
        val featureMap = getInstagramFeaturesMap()
        val json = Gson().toJson(featureMap)

        runCatching {
            val prefs = androidContext.getSharedPreferences(INSTAGRAM_FEATURE_PREFS, Context.MODE_PRIVATE)
            prefs.edit().apply {
                featureMap.forEach { (key, value) ->
                    when (value) {
                        is Boolean -> putBoolean(key, value)
                        is Int -> putInt(key, value)
                        is Long -> putLong(key, value)
                        is Float -> putFloat(key, value)
                        else -> putString(key, value.toString())
                    }
                }
            }.apply()

            val prefsFile = File(androidContext.applicationInfo.dataDir, "shared_prefs/$INSTAGRAM_FEATURE_PREFS.xml")
            if (prefsFile.exists()) {
                prefsFile.setReadable(true, false)
            }
            val internalFile = File(androidContext.filesDir, INSTAGRAM_FEATURE_CONFIG_FILE)
            internalFile.writeText(json, Charsets.UTF_8)
            internalFile.setReadable(true, false)

            instagramFeatureExternalFiles().forEach { extFile ->
                runCatching {
                    extFile.parentFile?.mkdirs()
                    extFile.writeText(json, Charsets.UTF_8)
                }
            }
        }.onFailure {
            log.warn("Failed to mirror Instagram feature prefs: ${it.message}")
        }

        broadcastInstagramFeaturePrefs(json)
    }

    fun broadcastInstagramFeaturePrefs(json: String = getInstagramFeaturesJson()) {
        Constants.INSTAGRAM_PACKAGE_NAMES.forEach { pkg ->
            runCatching {
                androidContext.sendBroadcast(
                    Intent(Constants.INSTAGRAM_CONFIG_UPDATE_ACTION)
                        .setPackage(pkg)
                        .putExtra(Constants.INSTAGRAM_CONFIG_JSON_EXTRA, json)
                )
            }
        }
    }

    fun resetInstagramConfig() {
        val defaults = RootConfig().apply { lateInit(androidContext) }
        config.root.instagram.fromJson(defaults.instagram.toJson())
        config.writeConfig()
        mirrorInstagramFeaturePrefs()
    }

    private fun instagramFeatureExternalFiles(): List<File> {
        return listOf(
            File("/storage/emulated/0/Android/media/${BuildConfig.APPLICATION_ID}/$INSTAGRAM_FEATURE_CONFIG_FILE"),
            File("/sdcard/Android/media/${BuildConfig.APPLICATION_ID}/$INSTAGRAM_FEATURE_CONFIG_FILE")
        ).distinctBy { it.absolutePath }
    }

    fun buildDeviceSummaryMap(): Map<String, Any?> {
        val installed = queryInstalledInstagram()
        return mapOf(
            "appName" to "InstaEnhancer",
            "packageName" to androidContext.packageName,
            "versionName" to BuildConfig.VERSION_NAME,
            "versionCode" to BuildConfig.VERSION_CODE,
            "gitHash" to BuildConfig.GIT_HASH,
            "device" to Build.DEVICE,
            "model" to Build.MODEL,
            "androidVersion" to Build.VERSION.RELEASE,
            "abi" to (Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown"),
            "instagramPackage" to installed?.first,
            "instagramVersion" to installed?.second?.versionName,
            "instagramVersionCode" to installed?.second?.longVersionCode
        )
    }

    companion object {
        const val INSTAGRAM_FEATURE_PREFS = "instagram_features"
        const val INSTAGRAM_FEATURE_CONFIG_FILE = "instagram_features.json"

        fun markInstagramHooked(context: Context) {
            runCatching {
                context.getSharedPreferences("prefs", Context.MODE_PRIVATE)
                    .edit()
                    .putLong("last_hooked_instagram", System.currentTimeMillis())
                    .apply()
            }
        }

        fun isInstagramHookedThisBoot(context: Context, minTimestamp: Long = 0L): Boolean {
            val lastHooked = context.getSharedPreferences("prefs", Context.MODE_PRIVATE)
                .getLong("last_hooked_instagram", 0L)
            if (lastHooked <= 0L) return false
            val bootEpoch = System.currentTimeMillis() - SystemClock.elapsedRealtime()
            return lastHooked >= (bootEpoch - 5_000L) && lastHooked >= minTimestamp
        }
    }
}
