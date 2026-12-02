package rex.insta.enhancer.core.instagram

import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.app.Instrumentation
import android.app.Notification
import android.app.NotificationManager
import android.app.WallpaperColors
import android.app.WallpaperManager
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.ContentValues
import android.content.Context
import android.content.ContextWrapper
import android.content.DialogInterface
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.content.res.Resources
import android.content.res.TypedArray
import android.database.Cursor
import android.graphics.BitmapFactory
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteStatement
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.text.BoringLayout
import android.text.StaticLayout
import android.text.SpannableString
import android.text.Spanned
import android.text.Spannable
import android.text.TextPaint
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.util.SparseArray
import android.util.TypedValue
import android.view.GestureDetector
import android.view.Gravity
import android.view.InputDevice
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.Choreographer
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.view.ViewStub
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeProvider
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.Button
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.MediaController
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Space
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import android.widget.VideoView
import dalvik.system.DexClassLoader
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import rex.insta.enhancer.common.Constants
import rex.insta.enhancer.core.logger.CoreLogger
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.lang.ref.WeakReference
import java.lang.reflect.Constructor
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.lang.reflect.Proxy
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.text.ParsePosition
import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Calendar
import java.util.Collections
import java.util.Date
import java.util.HashSet
import java.util.IdentityHashMap
import java.util.LinkedHashMap
import java.util.LinkedHashSet
import java.util.Locale
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.regex.Pattern
import java.util.zip.GZIPInputStream
import java.util.zip.ZipFile
import kotlin.math.abs
import kotlin.math.roundToInt



internal fun InstagramHooks.installLocalInstagramPlusBenefitHook() {
    val cacheKey = "LocalInstagramPlusActiveBenefit_v2"
    val cached = if (InstagramDexKitCache.isCacheValid()) {
        InstagramDexKitCache.loadMethods(cacheKey, appClassLoader).orEmpty()
            .filter(::isLocalInstagramPlusBenefitMethod)
    } else {
        emptyList()
    }

    if (cached.isNotEmpty()) {
        val hooked = hookLocalInstagramPlusBenefitMethods(cached, "cached")
        if (hooked > 0) {
            logInfo("Installed Local Instagram Plus benefit hook(s)=$hooked source=cached candidates=${cached.size}")
            return
        }
        logInfo("Local Instagram Plus cached candidates did not hook; retrying DexKit discovery")
    }

    val discovered = discoverLocalInstagramPlusBenefitMethods()
    if (discovered.isNotEmpty()) InstagramDexKitCache.saveMethods(cacheKey, discovered)
    val hooked = hookLocalInstagramPlusBenefitMethods(discovered, "dex")
    if (hooked > 0) {
        logInfo("Installed Local Instagram Plus benefit hook(s)=$hooked source=dex candidates=${discovered.size}")
    } else {
        logInfo("Local Instagram Plus benefit checker not found; requesting DexKit cache refresh")
        InstagramDexKitCache.requestBackgroundScan(androidContext, "local Instagram Plus benefit checker missing")
    }
}


internal fun InstagramHooks.installLocalInstagramPlusAppIconCardHook() {
    val cacheKey = "LocalInstagramPlusAppIconCardRender_v1"
    val cached = if (InstagramDexKitCache.isCacheValid()) {
        InstagramDexKitCache.loadMethods(cacheKey, appClassLoader).orEmpty()
            .filter(::isLocalInstagramPlusAppIconCardRenderMethod)
    } else {
        emptyList()
    }

    if (cached.isNotEmpty()) {
        val hooked = hookLocalInstagramPlusAppIconCardRenderMethods(cached, "cached")
        if (hooked > 0) {
            logInfo("Installed Local Instagram Plus app icon card hook(s)=$hooked source=cached candidates=${cached.size}")
            return
        }
        logInfo("Local Instagram Plus cached app icon card candidates did not hook; retrying DexKit discovery")
    }

    val discovered = discoverLocalInstagramPlusAppIconCardRenderMethods()
    if (discovered.isNotEmpty()) InstagramDexKitCache.saveMethods(cacheKey, discovered)
    val hooked = hookLocalInstagramPlusAppIconCardRenderMethods(discovered, "dex")
    if (hooked > 0) {
        logInfo("Installed Local Instagram Plus app icon card hook(s)=$hooked source=dex candidates=${discovered.size}")
    } else {
        logInfo("Local Instagram Plus app icon card renderer not found")
    }
}


internal fun InstagramHooks.discoverLocalInstagramPlusAppIconCardRenderMethods(): List<Method> {
    val candidates = LinkedHashSet<Method>()
    listOf("X.0Uvy", "p000X.C0Uvy", "X.AbstractC774890Uvy").forEach { className ->
        runCatching {
            val clazz = Class.forName(className, false, appClassLoader)
            candidates += clazz.declaredMethods.filter(::isLocalInstagramPlusAppIconCardRenderMethod)
        }
    }
    dexBridge.findMethodsUsingStrings(
        "com.instagram.aura.appicon.ui.AuraAppIconCell (AuraAppIconPickerContent.kt:184)"
    )
        .filter(::isLocalInstagramPlusAppIconCardRenderMethod)
        .forEach { method -> candidates += method }

    val filtered = candidates.distinctBy(::methodKey)
    if (filtered.isNotEmpty()) {
        logInfo(
            "Local Instagram Plus app icon card discovery candidates=${filtered.size} " +
                filtered.take(6).joinToString { method ->
                    "${method.declaringClass.name}.${method.name}(${method.parameterTypes.joinToString { it.simpleName }})"
                }
        )
    }
    return filtered
}


internal fun InstagramHooks.isLocalInstagramPlusAppIconCardRenderMethod(method: Method): Boolean {
    return Modifier.isStatic(method.modifiers) &&
        method.returnType == java.lang.Void.TYPE &&
        method.parameterTypes.any { type -> localInstagramPlusAppIconStatusField(type) != null }
}


internal fun InstagramHooks.hookLocalInstagramPlusAppIconCardRenderMethods(methods: List<Method>, source: String): Int {
    if (methods.isEmpty()) return 0
    var hooked = 0
    methods.forEach { method ->
        val signature = "${methodKey(method)}:local_instagram_plus_app_icon_card_$source"
        if (!hookedDexMethods.add(signature)) return@forEach
        runCatching {
            method.isAccessible = true
            XposedBridge.hookMethod(
                method,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam<*>) {
                        if (!state.localInstagramPlus) return
                        val args = param.args.orEmpty()
                        val beforeStatus = args.firstNotNullOfOrNull(::localInstagramPlusAppIconItemStatusName)
                        val changed = args.sumOf { arg -> normalizeLocalInstagramPlusAppIconItems(arg) }
                        val afterStatus = args.firstNotNullOfOrNull(::localInstagramPlusAppIconItemStatusName)
                        if (beforeStatus != null || afterStatus != null) {
                            logLocalInstagramPlusAppIconState(
                                method,
                                "render-card status=${beforeStatus ?: "unknown"}->${afterStatus ?: "unknown"} changed=$changed"
                            )
                        }
                        if (changed > 0) {
                            logLocalInstagramPlusAppIconState(method, "normalized-card-statuses=$changed render")
                        }
                    }
                }
            )
            hooked++
        }.onFailure { logError("Failed Local Instagram Plus app icon card hook $signature", it) }
    }
    return hooked
}


internal fun InstagramHooks.installLocalInstagramPlusAppIconControllerHook() {
    val candidates = discoverLocalInstagramPlusAppIconControllerMethods()
    val hooked = hookLocalInstagramPlusAppIconControllerMethods(candidates, "direct")
    if (hooked > 0) {
        logInfo("Installed Local Instagram Plus app icon controller hook(s)=$hooked source=direct candidates=${candidates.size}")
    } else {
        logInfo("Local Instagram Plus app icon controller not found")
    }
}


internal fun InstagramHooks.discoverLocalInstagramPlusAppIconControllerMethods(): List<Method> {
    val candidates = LinkedHashSet<Method>()
    listOf("X.0EMX", "p000X.C0EMX", "X.C0EMX").forEach { className ->
        runCatching {
            val clazz = Class.forName(className, false, appClassLoader)
            candidates += clazz.declaredMethods.filter(::isLocalInstagramPlusAppIconControllerMethod)
        }
    }
    val filtered = candidates.distinctBy(::methodKey)
    if (filtered.isNotEmpty()) {
        logInfo(
            "Local Instagram Plus app icon controller discovery candidates=${filtered.size} " +
                filtered.take(4).joinToString { method ->
                    "${method.declaringClass.name}.${method.name}(${method.parameterTypes.joinToString { it.simpleName }})"
                }
        )
    }
    return filtered
}


internal fun InstagramHooks.isLocalInstagramPlusAppIconControllerMethod(method: Method): Boolean {
    if (method.returnType != java.lang.Void.TYPE) return false
    val params = method.parameterTypes
    return if (Modifier.isStatic(method.modifiers)) {
        params.any { type -> type == method.declaringClass }
    } else {
        params.size == 1
    }
}


internal fun InstagramHooks.hookLocalInstagramPlusAppIconControllerMethods(methods: List<Method>, source: String): Int {
    if (methods.isEmpty()) return 0
    var hooked = 0
    methods.forEach { method ->
        val signature = "${methodKey(method)}:local_instagram_plus_app_icon_controller_$source"
        if (!hookedDexMethods.add(signature)) return@forEach
        runCatching {
            method.isAccessible = true
            XposedBridge.hookMethod(
                method,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam<*>) {
                        if (!state.localInstagramPlus) return
                        logLocalInstagramPlusAppIconControllerSummary(method, "controller-before", param)
                        val changed = normalizeLocalInstagramPlusAppIconController(param.thisObject) +
                            param.args.orEmpty().sumOf { arg -> normalizeLocalInstagramPlusAppIconController(arg) }
                        if (changed > 0) {
                            logLocalInstagramPlusAppIconState(method, "normalized-controller-state=$changed before")
                        }
                    }

                    override fun afterHookedMethod(param: MethodHookParam<*>) {
                        if (!state.localInstagramPlus) return
                        val changed = normalizeLocalInstagramPlusAppIconController(param.thisObject) +
                            param.args.orEmpty().sumOf { arg -> normalizeLocalInstagramPlusAppIconController(arg) }
                        if (changed > 0) {
                            logLocalInstagramPlusAppIconState(method, "normalized-controller-state=$changed after")
                        }
                        logLocalInstagramPlusAppIconControllerSummary(method, "controller-after", param)
                    }
                }
            )
            hooked++
        }.onFailure { logError("Failed Local Instagram Plus app icon controller hook $signature", it) }
    }
    return hooked
}


internal fun InstagramHooks.installLocalInstagramPlusAppIconStateHook() {
    val cacheKey = "LocalInstagramPlusAppIconStateFactory_v1"
    val cached = if (InstagramDexKitCache.isCacheValid()) {
        InstagramDexKitCache.loadMethods(cacheKey, appClassLoader).orEmpty()
            .filter(::isLocalInstagramPlusAppIconStateFactoryMethod)
    } else {
        emptyList()
    }

    if (cached.isNotEmpty()) {
        val hooked = hookLocalInstagramPlusAppIconStateFactoryMethods(cached, "cached")
        if (hooked > 0) {
            logInfo("Installed Local Instagram Plus app icon state hook(s)=$hooked source=cached candidates=${cached.size}")
            return
        }
        logInfo("Local Instagram Plus cached app icon state candidates did not hook; retrying DexKit discovery")
    }

    val discovered = discoverLocalInstagramPlusAppIconStateFactoryMethods()
    if (discovered.isNotEmpty()) InstagramDexKitCache.saveMethods(cacheKey, discovered)
    val hooked = hookLocalInstagramPlusAppIconStateFactoryMethods(discovered, "dex")
    if (hooked > 0) {
        logInfo("Installed Local Instagram Plus app icon state hook(s)=$hooked source=dex candidates=${discovered.size}")
    } else {
        logInfo("Local Instagram Plus app icon state factory not found")
    }
}


internal fun InstagramHooks.discoverLocalInstagramPlusAppIconStateFactoryMethods(): List<Method> {
    val candidates = LinkedHashSet<Method>()
    listOf("X.0TqD", "p000X.C0TqD", "X.0C5O", "p000X.C0C5O").forEach { className ->
        runCatching {
            val clazz = Class.forName(className, false, appClassLoader)
            candidates += clazz.declaredMethods.filter(::isLocalInstagramPlusAppIconStateFactoryMethod)
        }
    }
    dexBridge.findMethodsUsingStrings("SELECT_ICON", "UPSELL_FREE_TRIAL", "UPSELL_PAID")
        .map { method -> method.declaringClass }
        .distinctBy { type -> type.name }
        .flatMap { type -> type.declaredMethods.toList() }
        .filter(::isLocalInstagramPlusAppIconStateFactoryMethod)
        .forEach { method -> candidates += method }

    val filtered = candidates.distinctBy(::methodKey)
    if (filtered.isNotEmpty()) {
        logInfo(
            "Local Instagram Plus app icon state discovery candidates=${filtered.size} " +
                filtered.take(6).joinToString { method ->
                    "${method.declaringClass.name}.${method.name}(${method.parameterTypes.joinToString { it.simpleName }})"
                }
        )
    }
    return filtered
}


internal fun InstagramHooks.isLocalInstagramPlusAppIconStateFactoryMethod(method: Method): Boolean {
    return Modifier.isStatic(method.modifiers) &&
        method.returnType == method.declaringClass &&
        method.parameterTypes.size == 5
}


internal fun InstagramHooks.hookLocalInstagramPlusAppIconStateFactoryMethods(methods: List<Method>, source: String): Int {
    if (methods.isEmpty()) return 0
    var hooked = 0
    methods.forEach { method ->
        val signature = "${methodKey(method)}:local_instagram_plus_app_icon_state_$source"
        if (!hookedDexMethods.add(signature)) return@forEach
        runCatching {
            method.isAccessible = true
            XposedBridge.hookMethod(
                method,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam<*>) {
                        if (!state.localInstagramPlus) return
                        val args = param.args ?: return
                        logLocalInstagramPlusAppIconState(
                            method,
                            "factory-before ${localInstagramPlusAppIconFactorySummary(args)}"
                        )
                        val changed = args.sumOf { arg -> normalizeLocalInstagramPlusAppIconItems(arg) }
                        val modeChanges = normalizeLocalInstagramPlusAppIconFactoryModes(args)
                        if (changed > 0) {
                            logLocalInstagramPlusAppIconState(method, "normalized-card-statuses=$changed before")
                        }
                        if (modeChanges > 0) {
                            logLocalInstagramPlusAppIconState(method, "factory-modes-reset=$modeChanges")
                        }
                    }

                    override fun afterHookedMethod(param: MethodHookParam<*>) {
                        if (!state.localInstagramPlus) return
                        val changed = normalizeLocalInstagramPlusAppIconState(param.result)
                        if (changed > 0) {
                            logLocalInstagramPlusAppIconState(method, "normalized-card-statuses=$changed after")
                        }
                        localInstagramPlusAppIconStateSummary(param.result)?.let { summary ->
                            logLocalInstagramPlusAppIconState(method, "factory-after $summary")
                        }
                    }
                }
            )
            hooked++
        }.onFailure { logError("Failed Local Instagram Plus app icon state hook $signature", it) }
    }
    return hooked
}


internal fun InstagramHooks.installLocalInstagramPlusAppIconSwitchHook() {
    val cacheKey = "LocalInstagramPlusAppIconSwitch_v1"
    val cached = if (InstagramDexKitCache.isCacheValid()) {
        InstagramDexKitCache.loadMethods(cacheKey, appClassLoader).orEmpty()
            .filter(::isLocalInstagramPlusAppIconSwitchMethod)
    } else {
        emptyList()
    }
    val methods = if (cached.isNotEmpty()) {
        logInfo("Loaded Local Instagram Plus app icon switch methods from cache=${cached.size}")
        cached
    } else {
        discoverLocalInstagramPlusAppIconSwitchMethods().also { discovered ->
            if (discovered.isNotEmpty()) InstagramDexKitCache.saveMethods(cacheKey, discovered)
        }
    }
    if (methods.isEmpty()) {
        logInfo("Local Instagram Plus app icon switch manager not found")
        return
    }

    var hooked = 0
    methods.forEach { switchMethod ->
        val signature = "${methodKey(switchMethod)}:local_instagram_plus_app_icon_switch"
        if (!hookedDexMethods.add(signature)) return@forEach

        runCatching {
            switchMethod.isAccessible = true
            XposedBridge.hookMethod(
                switchMethod,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam<*>) {
                        if (!state.localInstagramPlus) return
                        val icon = localInstagramPlusAppIconArg(param.args)
                        logInfo(
                            "Local Instagram Plus app icon switch requested " +
                                "target=${localInstagramPlusAppIconIdentity(icon)} " +
                                "entry=${param.args?.firstOrNull { it is String }} method=${switchMethod.declaringClass.name}.${switchMethod.name}"
                        )
                    }

                    override fun afterHookedMethod(param: MethodHookParam<*>) {
                        if (!state.localInstagramPlus) return
                        val context = param.args?.firstOrNull { it is Context } as? Context ?: return
                        val icon = localInstagramPlusAppIconArg(param.args) ?: return
                        applyLocalInstagramPlusLauncherIcon(context, icon)
                    }
                }
            )
            hooked++
        }.onFailure { logError("Failed Local Instagram Plus app icon switch hook $signature", it) }
    }

    if (hooked > 0) {
        logInfo(
            "Installed Local Instagram Plus app icon switch hook(s)=$hooked " +
                "methods=${methods.take(4).joinToString { "${it.declaringClass.name}.${it.name}" }}"
        )
    } else {
        logInfo("Local Instagram Plus app icon switch candidates did not hook")
    }
}


internal fun InstagramHooks.discoverLocalInstagramPlusAppIconSwitchMethods(): List<Method> {
    val candidates = LinkedHashSet<Method>()
    listOf("X.07ui", "p000X.C07ui", "X.C07ui", "X.03R3", "p000X.C03R3", "X.C03R3").forEach { className ->
        runCatching {
            Class.forName(className, false, appClassLoader)
                .declaredMethods
                .filter(::isLocalInstagramPlusAppIconSwitchMethod)
                .forEach { method -> candidates += method }
        }
    }
    listOf(
        listOf("source_icon", "target_icon"),
        listOf("AuraAppIconSwitchManager", "Failed to get current app icon"),
        listOf("benefit_usage_success", "ig_app_icon_selection_screen")
    ).forEach { markers ->
        dexBridge.findMethodsUsingStrings(*markers.toTypedArray())
            .filter(::isLocalInstagramPlusAppIconSwitchMethod)
            .forEach { method -> candidates += method }
    }

    return candidates.distinctBy(::methodKey)
}


internal fun InstagramHooks.isLocalInstagramPlusAppIconSwitchMethod(method: Method): Boolean {
    if (method.returnType != java.lang.Void.TYPE) return false
    val params = method.parameterTypes
    return params.any { type -> Context::class.java.isAssignableFrom(type) } &&
        params.any { type ->
            runCatching {
                localInstagramPlusAppIconValues(type).isNotEmpty()
            }.getOrDefault(false)
        }
}


internal fun InstagramHooks.localInstagramPlusAppIconArg(args: Array<Any?>?): Any? {
    return args?.firstOrNull { value ->
        !localInstagramPlusAppIconComponentName(value).isNullOrBlank()
    }
}


internal fun InstagramHooks.normalizeLocalInstagramPlusAppIconState(value: Any?): Int {
    value ?: return 0
    var changed = 0
    runCatching {
        value.javaClass.declaredFields
            .filter { field -> !Modifier.isStatic(field.modifiers) }
            .forEach { field ->
                field.isAccessible = true
                changed += normalizeLocalInstagramPlusAppIconItems(field.get(value))
                if (field.type == java.lang.Integer::class.java) {
                    val current = field.get(value) as? Number
                    if (current != null && current.toInt() != 0) {
                        field.set(value, java.lang.Integer.valueOf(0))
                        changed++
                    }
                }
            }
    }.onFailure { logError("Local Instagram Plus app icon state normalize failed", it) }
    return changed
}


internal fun InstagramHooks.applyLocalInstagramPlusLauncherIcon(context: Context, targetIcon: Any) {
    val targetComponent = localInstagramPlusAppIconComponentName(targetIcon)
    val targetName = localInstagramPlusAppIconDisplayName(targetIcon)
    if (targetComponent.isNullOrBlank()) {
        logInfo("Local Instagram Plus app icon switch skipped; missing target component for ${targetIcon.javaClass.name}")
        return
    }

    runCatching {
        val appContext = context.applicationContext ?: context
        val packageName = appContext.packageName
        val packageManager = appContext.packageManager
        val icons = localInstagramPlusAppIconValues(targetIcon.javaClass)
        if (icons.isEmpty()) {
            logInfo("Local Instagram Plus app icon switch skipped; no icon values for ${targetIcon.javaClass.name}")
            return
        }

        var enabled = 0
        var disabled = 0
        icons.forEach { icon ->
            val component = localInstagramPlusAppIconComponentName(icon) ?: return@forEach
            val mode = if (component == targetComponent) {
                android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            } else {
                android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            }
            val componentName = ComponentName(packageName, component)
            if (packageManager.getComponentEnabledSetting(componentName) != mode) {
                packageManager.setComponentEnabledSetting(
                    componentName,
                    mode,
                    android.content.pm.PackageManager.DONT_KILL_APP
                )
                if (mode == android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED) enabled++ else disabled++
            }
        }

        setLocalInstagramPlusCurrentAppIcon(targetIcon, icons.firstOrNull {
            localInstagramPlusAppIconComponentName(it) == targetComponent
        } ?: targetIcon)

        logInfo(
            "Local Instagram Plus app icon switch applied target=${targetName ?: targetComponent} " +
                "component=$targetComponent enabled=$enabled disabled=$disabled values=${icons.size}"
        )
    }.onFailure { error ->
        logError("Local Instagram Plus app icon switch apply failed target=${targetName ?: targetComponent}", error)
    }
}


internal fun InstagramHooks.localInstagramPlusAppIconValues(type: Class<*>): List<Any> {
    return runCatching {
        val values = type.methods.firstOrNull { method ->
            Modifier.isStatic(method.modifiers) &&
                method.name == "values" &&
                method.parameterTypes.isEmpty() &&
                method.returnType.isArray
        }?.invoke(null)
        (values as? Array<*>)?.filterNotNull().orEmpty()
    }.getOrDefault(emptyList())
}


internal fun InstagramHooks.setLocalInstagramPlusCurrentAppIcon(targetIcon: Any, currentIcon: Any) {
    runCatching {
        targetIcon.javaClass.declaredFields
            .firstOrNull { field ->
                Modifier.isStatic(field.modifiers) &&
                    field.type == targetIcon.javaClass &&
                    field.name == "A02"
            }
            ?.apply { isAccessible = true }
            ?.set(null, currentIcon)
    }
}


internal fun InstagramHooks.localInstagramPlusAppIconIdentity(icon: Any?): String {
    icon ?: return "<null>"
    val name = localInstagramPlusAppIconDisplayName(icon) ?: icon.javaClass.name
    val component = localInstagramPlusAppIconComponentName(icon) ?: "component=?"
    return "$name/$component"
}


internal fun InstagramHooks.localInstagramPlusAppIconDisplayName(icon: Any?): String? {
    icon ?: return null
    return runCatching {
        icon.javaClass.declaredFields
            .filter { field -> !Modifier.isStatic(field.modifiers) && field.type == String::class.java }
            .mapNotNull { field ->
                field.isAccessible = true
                (field.get(icon) as? String)?.trim()
            }
            .firstOrNull { value ->
                value.isNotBlank() && !value.contains('.') && !value.contains('/')
            }
    }.getOrNull()
}


internal fun InstagramHooks.localInstagramPlusAppIconComponentName(icon: Any?): String? {
    icon ?: return null
    return runCatching {
        icon.javaClass.declaredFields
            .filter { field -> !Modifier.isStatic(field.modifiers) && field.type == String::class.java }
            .mapNotNull { field ->
                field.isAccessible = true
                (field.get(icon) as? String)?.trim()
            }
            .firstOrNull { value ->
                value.startsWith("com.instagram.android.") && value.contains("MainTabActivity")
            }
    }.getOrNull()
}


internal fun InstagramHooks.normalizeLocalInstagramPlusAppIconItems(value: Any?): Int {
    var changed = 0
    changed += normalizeLocalInstagramPlusAppIconItem(value)
    val iterable = value as? Iterable<*> ?: return changed
    iterable.forEach { item ->
        changed += normalizeLocalInstagramPlusAppIconItem(item)
    }
    return changed
}


internal fun InstagramHooks.normalizeLocalInstagramPlusAppIconItem(item: Any?): Int {
    item ?: return 0
    val statusField = localInstagramPlusAppIconStatusField(item.javaClass) ?: return 0
    val current = runCatching {
        statusField.isAccessible = true
        statusField.get(item)
    }.getOrNull() ?: return 0
    val statusName = localInstagramPlusAppIconStatusName(current) ?: return 0
    if (statusName != "IG_PLUS_LOCKED" && statusName != "CANNES") return 0
    val available = localInstagramPlusAvailableAppIconStatus(current.javaClass) ?: return 0
    return runCatching {
        statusField.set(item, available)
        1
    }.onFailure { logError("Local Instagram Plus app icon card status write failed", it) }
        .getOrDefault(0)
}


internal fun InstagramHooks.localInstagramPlusAppIconItemStatusName(item: Any?): String? {
    item ?: return null
    val statusField = localInstagramPlusAppIconStatusField(item.javaClass) ?: return null
    val current = runCatching {
        statusField.isAccessible = true
        statusField.get(item)
    }.getOrNull() ?: return null
    return localInstagramPlusAppIconStatusName(current)
}


internal fun InstagramHooks.normalizeLocalInstagramPlusAppIconFactoryModes(args: Array<Any?>): Int {
    var changed = 0
    listOf(1, 2).forEach { index ->
        val oldMode = args.getOrNull(index) as? Number ?: return@forEach
        if (oldMode.toInt() != 0) {
            args[index] = java.lang.Integer.valueOf(0)
            changed++
        }
    }
    return changed
}


internal fun InstagramHooks.localInstagramPlusAppIconFactorySummary(args: Array<Any?>): String {
    val modes = listOf(1, 2).mapNotNull { index ->
        (args.getOrNull(index) as? Number)?.toInt()?.let { value -> "arg$index=$value" }
    }.joinToString(prefix = "modes=[", postfix = "]")
    val itemSummary = args.firstNotNullOfOrNull { arg ->
        localInstagramPlusAppIconItemsSummary(arg)
    } ?: "items=none"
    return "$modes $itemSummary"
}


internal fun InstagramHooks.normalizeLocalInstagramPlusAppIconController(controller: Any?): Int {
    controller ?: return 0
    var changed = normalizeLocalInstagramPlusAppIconItems(controller)
    if (isLocalInstagramPlusAppIconStateShape(controller)) {
        changed += normalizeLocalInstagramPlusAppIconState(controller)
    }
    runCatching {
        controller.javaClass.declaredFields
            .filter { field -> !Modifier.isStatic(field.modifiers) }
            .forEach { field ->
                field.isAccessible = true
                val value = field.get(controller)
                changed += normalizeLocalInstagramPlusAppIconItems(value)
                if (isLocalInstagramPlusAppIconStateShape(value)) {
                    changed += normalizeLocalInstagramPlusAppIconState(value)
                }
                val holderValue = localInstagramPlusAppIconStateHolderValue(value)
                changed += normalizeLocalInstagramPlusAppIconItems(holderValue)
                if (isLocalInstagramPlusAppIconStateShape(holderValue)) {
                    changed += normalizeLocalInstagramPlusAppIconState(holderValue)
                }
            }
    }.onFailure { logError("Local Instagram Plus app icon controller normalize failed", it) }
    return changed
}


internal fun InstagramHooks.logLocalInstagramPlusAppIconControllerSummary(
    method: Method,
    label: String,
    param: XC_MethodHook.MethodHookParam<*>
) {
    val summary = localInstagramPlusAppIconControllerSummary(param.thisObject)
        ?: param.args.orEmpty().firstNotNullOfOrNull(::localInstagramPlusAppIconControllerSummary)
        ?: return
    logLocalInstagramPlusAppIconState(method, "$label $summary")
}


internal fun InstagramHooks.localInstagramPlusAppIconControllerSummary(controller: Any?): String? {
    controller ?: return null
    if (isLocalInstagramPlusAppIconStateShape(controller)) {
        return localInstagramPlusAppIconStateSummary(controller)
    }
    return runCatching {
        controller.javaClass.declaredFields
            .asSequence()
            .filter { field -> !Modifier.isStatic(field.modifiers) }
            .mapNotNull { field ->
                field.isAccessible = true
                val value = field.get(controller)
                localInstagramPlusAppIconStateSummary(value)
                    ?: localInstagramPlusAppIconStateHolderValue(value)?.let(::localInstagramPlusAppIconStateSummary)
            }
            .firstOrNull()
    }.getOrNull()
}


internal fun InstagramHooks.localInstagramPlusAppIconStateSummary(value: Any?): String? {
    value ?: return null
    if (!isLocalInstagramPlusAppIconStateShape(value)) return null
    val modes = ArrayList<String>()
    var itemsSummary: String? = null
    runCatching {
        value.javaClass.declaredFields
            .filter { field -> !Modifier.isStatic(field.modifiers) }
            .forEach { field ->
                field.isAccessible = true
                val fieldValue = field.get(value)
                if (field.type == java.lang.Integer::class.java) {
                    (fieldValue as? Number)?.toInt()?.let { modes += "${field.name}=$it" }
                }
                if (itemsSummary == null) {
                    itemsSummary = localInstagramPlusAppIconItemsSummary(fieldValue)
                }
            }
    }
    return "state modes=[${modes.joinToString()}] ${itemsSummary ?: "items=none"}"
}


internal fun InstagramHooks.localInstagramPlusAppIconItemsSummary(value: Any?): String? {
    val iterable = value as? Iterable<*> ?: return null
    val counts = LinkedHashMap<String, Int>()
    var total = 0
    iterable.forEach { item ->
        val status = localInstagramPlusAppIconItemStatusName(item) ?: return@forEach
        counts[status] = (counts[status] ?: 0) + 1
        total++
    }
    if (total == 0) return null
    return "items=$total ${counts.entries.joinToString(prefix = "{", postfix = "}") { "${it.key}=${it.value}" }}"
}


internal fun InstagramHooks.isLocalInstagramPlusAppIconStateShape(value: Any?): Boolean {
    value ?: return false
    val fields = value.javaClass.declaredFields.filter { field -> !Modifier.isStatic(field.modifiers) }
    if (fields.count { field -> field.type == java.lang.Integer::class.java } == 0) return false
    return fields.any { field ->
        Iterable::class.java.isAssignableFrom(field.type) ||
            Collection::class.java.isAssignableFrom(field.type) ||
            List::class.java.isAssignableFrom(field.type)
    }
}


internal fun InstagramHooks.localInstagramPlusAppIconStateHolderValue(value: Any?): Any? {
    value ?: return null
    val method = value.javaClass.methods.firstOrNull { method ->
        method.name == "getValue" && method.parameterTypes.isEmpty()
    } ?: return null
    return runCatching {
        method.isAccessible = true
        method.invoke(value)
    }.getOrNull()
}


internal fun InstagramHooks.localInstagramPlusAppIconStatusField(type: Class<*>): Field? {
    return type.declaredFields.firstOrNull { field ->
        !Modifier.isStatic(field.modifiers) &&
            !field.type.isPrimitive &&
            localInstagramPlusAvailableAppIconStatus(field.type) != null
    }?.apply { isAccessible = true }
}


internal fun InstagramHooks.localInstagramPlusAvailableAppIconStatus(type: Class<*>): Any? {
    return runCatching {
        type.declaredFields
            .filter { field -> Modifier.isStatic(field.modifiers) && field.type == type }
            .firstNotNullOfOrNull { field ->
                field.isAccessible = true
                field.get(null)?.takeIf { value -> localInstagramPlusAppIconStatusName(value) == "IG_PLUS_AVAILABLE" }
            }
    }.getOrNull()
}


internal fun InstagramHooks.localInstagramPlusAppIconStatusName(value: Any?): String? {
    value ?: return null
    val direct = runCatching {
        value.javaClass.declaredFields
            .filter { field -> !Modifier.isStatic(field.modifiers) && field.type == String::class.java }
            .firstNotNullOfOrNull { field ->
                field.isAccessible = true
                (field.get(value) as? String)?.trim()
            }
    }.getOrNull()
    return direct?.takeIf { name ->
        name == "IG_PLUS_AVAILABLE" || name == "IG_PLUS_LOCKED" || name == "CANNES" || name == "DEFAULT"
    }
}


internal fun InstagramHooks.logLocalInstagramPlusAppIconState(method: Method, detail: String) {
    val key = detail
    val now = SystemClock.elapsedRealtime()
    val previous = localPlusAppIconLogTimes[key] ?: 0L
    if (now - previous < 5_000L) return
    localPlusAppIconLogTimes[key] = now
    if (localPlusAppIconLogTimes.size > 80) localPlusAppIconLogTimes.clear()
    logInfo("Local Instagram Plus app icon state $detail method=${method.declaringClass.name}.${method.name}")
}


internal fun InstagramHooks.installLocalInstagramPlusBenefitEnumHook() {
    val cacheKey = "LocalInstagramPlusBenefitEnum_v1"
    val cached = if (InstagramDexKitCache.isCacheValid()) {
        InstagramDexKitCache.loadMethods(cacheKey, appClassLoader).orEmpty()
            .filter(::isLocalInstagramPlusBenefitEnumMethod)
    } else {
        emptyList()
    }

    if (cached.isNotEmpty()) {
        val hooked = hookLocalInstagramPlusBenefitEnumMethods(cached, "cached")
        if (hooked > 0) {
            logInfo("Installed Local Instagram Plus enum benefit hook(s)=$hooked source=cached candidates=${cached.size}")
            return
        }
        logInfo("Local Instagram Plus cached enum benefit candidates did not hook; retrying DexKit discovery")
    }

    val discovered = discoverLocalInstagramPlusBenefitEnumMethods()
    if (discovered.isNotEmpty()) InstagramDexKitCache.saveMethods(cacheKey, discovered)
    val hooked = hookLocalInstagramPlusBenefitEnumMethods(discovered, "dex")
    if (hooked > 0) {
        logInfo("Installed Local Instagram Plus enum benefit hook(s)=$hooked source=dex candidates=${discovered.size}")
    } else {
        logInfo("Local Instagram Plus enum benefit checker not found")
    }
}


internal fun InstagramHooks.discoverLocalInstagramPlusBenefitEnumMethods(): List<Method> {
    val candidates = LinkedHashSet<Method>()
    val directClasses = listOf(
        "X.05fR",
        "p000X.C05fR",
        "X.AbstractC1402205fR"
    )
    directClasses.forEach { className ->
        runCatching {
            val clazz = Class.forName(className, false, appClassLoader)
            candidates += clazz.declaredMethods.filter(::isLocalInstagramPlusBenefitEnumMethod)
        }
    }

    val enumTypes = localInstagramPlusBenefitEnumTypes()
    val refs = (
        dexBridge.findMethodRefsUsingStrings("consumer_subs_custom_app_icon_picker") +
            dexBridge.findMethodRefsUsingStrings("AURA_IG_CONTEXTUAL_CUSTOM_APP_ICON_UPSELL_DIALOG") +
            dexBridge.findMethodRefsUsingStrings("AURA_IG_CONTEXTUAL_DIRECT_MESSAGE_PEEK_CONTEXT_MENU_UPSELL") +
            dexBridge.findMethodRefsUsingStrings("message_peek_thread_preview")
        )
    refs.flatMap { ref -> ref.invokes }
        .mapNotNull { ref -> ref.method }
        .filter { method -> isLocalInstagramPlusBenefitEnumMethod(method, enumTypes) }
        .forEach { method -> candidates += method }

    val filtered = candidates
        .filter(::isLocalInstagramPlusBenefitEnumMethod)
        .distinctBy(::methodKey)
    if (filtered.isNotEmpty()) {
        logInfo(
            "Local Instagram Plus enum benefit discovery candidates=${filtered.size} " +
                filtered.take(8).joinToString { method ->
                    "${method.declaringClass.name}.${method.name}(${method.parameterTypes.joinToString { it.simpleName }})"
                }
        )
    }
    return filtered
}


internal fun InstagramHooks.localInstagramPlusBenefitEnumTypes(): Set<Class<*>> {
    return dexBridge.findMethodsUsingStrings("CUSTOM_APP_ICON", "DIRECT_MESSAGE_PEEK")
        .map { method -> method.declaringClass }
        .filter(::isLocalInstagramPlusBenefitEnumType)
        .toSet()
}


internal fun InstagramHooks.isLocalInstagramPlusBenefitEnumType(type: Class<*>): Boolean {
    if (type.isPrimitive || type == String::class.java || CharSequence::class.java.isAssignableFrom(type)) return false
    val fields = type.declaredFields
    return fields.any { field -> field.type == String::class.java } &&
        fields.count { field -> Modifier.isStatic(field.modifiers) && field.type == type } >= 2
}


internal fun InstagramHooks.isLocalInstagramPlusBenefitEnumMethod(method: Method): Boolean {
    return isLocalInstagramPlusBenefitEnumMethod(method, emptySet())
}


internal fun InstagramHooks.isLocalInstagramPlusBenefitEnumMethod(method: Method, enumTypes: Set<Class<*>>): Boolean {
    if (!Modifier.isStatic(method.modifiers)) return false
    if (method.returnType != java.lang.Boolean.TYPE && method.returnType != java.lang.Boolean::class.java) return false
    val params = method.parameterTypes
    if (params.size != 2) return false
    return params.any { type ->
        enumTypes.contains(type) ||
            isLocalInstagramPlusBenefitEnumType(type)
    }
}


internal fun InstagramHooks.hookLocalInstagramPlusBenefitEnumMethods(methods: List<Method>, source: String): Int {
    if (methods.isEmpty()) return 0
    var hooked = 0
    methods.forEach { method ->
        val signature = "${methodKey(method)}:local_instagram_plus_enum_$source"
        if (!hookedDexMethods.add(signature)) return@forEach
        runCatching {
            method.isAccessible = true
            XposedBridge.hookMethod(
                method,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam<*>) {
                        if (!state.localInstagramPlus) return
                        val benefit = param.args
                            ?.asSequence()
                            ?.mapNotNull(::localInstagramPlusBenefitName)
                            ?.firstOrNull()
                        if (benefit.isNullOrBlank()) {
                            logLocalInstagramPlusBenefitDecision("enum:${method.parameterTypes.joinToString { it.simpleName }}", "skipped-unrecognized-enum", method)
                            return
                        }
                        if (shouldSkipLocalInstagramPlusBenefit(benefit)) {
                            logLocalInstagramPlusBenefitDecision(benefit, "skipped-guarded-enum", method)
                            return
                        }
                        param.result = true
                        logLocalInstagramPlusBenefitDecision(benefit, "enabled-enum", method)
                    }
                }
            )
            hooked++
        }.onFailure { logError("Failed Local Instagram Plus enum benefit hook $signature", it) }
    }
    return hooked
}


internal fun InstagramHooks.discoverLocalInstagramPlusBenefitMethods(): List<Method> {
    val candidates = LinkedHashSet<Method>()
    val markerSets = listOf(
        listOf("isBenefitActive: Is benefit ", " active: "),
        listOf("CUSTOM_APP_ICON"),
        listOf("DIRECT_MESSAGE_PEEK"),
        listOf("CUSTOM_PROFILE_BIO_FONT"),
        listOf("STORY_VIEWER_LIST"),
        listOf("message_peek_thread_preview"),
        listOf("aura_app_icon_picker")
    )

    markerSets.forEach { markers ->
        candidates += dexBridge.findMethodsUsingStringsConstrained(
            markers,
            paramCount = 1,
            returnType = "boolean"
        )
    }

    if (candidates.isEmpty()) {
        listOf(
            "isBenefitActive",
            "CUSTOM_APP_ICON",
            "DIRECT_MESSAGE_PEEK",
            "CUSTOM_PROFILE_BIO_FONT",
            "STORY_VIEWER_LIST"
        ).forEach { marker ->
            candidates += dexBridge.findMethodsUsingStrings(marker)
        }
    }
    val filtered = candidates
        .filter(::isLocalInstagramPlusBenefitMethod)
        .distinctBy(::methodKey)
    if (filtered.isNotEmpty()) {
        logInfo(
            "Local Instagram Plus benefit discovery candidates=${filtered.size} " +
                filtered.take(8).joinToString { method ->
                    "${method.declaringClass.name}.${method.name}(${method.parameterTypes.joinToString { it.simpleName }})"
                }
        )
    }
    return filtered
}


internal fun InstagramHooks.isLocalInstagramPlusBenefitMethod(method: Method): Boolean {
    if (method.returnType != java.lang.Boolean.TYPE && method.returnType != java.lang.Boolean::class.java) return false
    val params = method.parameterTypes
    if (params.size != 1) return false
    val type = params[0]
    return type == String::class.java ||
        CharSequence::class.java.isAssignableFrom(type) ||
        type.isEnum ||
        (!type.isPrimitive &&
            type != java.lang.Boolean::class.java &&
            !Number::class.java.isAssignableFrom(type))
}


internal fun InstagramHooks.hookLocalInstagramPlusBenefitMethods(methods: List<Method>, source: String): Int {
    if (methods.isEmpty()) return 0
    var hooked = 0
    methods.forEach { method ->
        val signature = "${methodKey(method)}:local_instagram_plus_$source"
        if (!hookedDexMethods.add(signature)) return@forEach
        runCatching {
            method.isAccessible = true
            XposedBridge.hookMethod(
                method,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam<*>) {
                        if (!state.localInstagramPlus) return
                        val benefitArg = param.args?.firstOrNull()
                        val benefit = localInstagramPlusBenefitName(benefitArg)
                        if (benefit.isNullOrBlank()) {
                            val argType = benefitArg?.javaClass?.name ?: "<null>"
                            logLocalInstagramPlusBenefitDecision(argType, "skipped-unrecognized-arg", method)
                            return
                        }
                        if (shouldSkipLocalInstagramPlusBenefit(benefit)) {
                            logLocalInstagramPlusBenefitDecision(benefit, "skipped-guarded", method)
                            return
                        }
                        param.result = true
                        logLocalInstagramPlusBenefitDecision(benefit, "enabled", method)
                    }
                }
            )
            hooked++
        }.onFailure { logError("Failed Local Instagram Plus benefit hook $signature", it) }
    }
    return hooked
}


internal fun InstagramHooks.localInstagramPlusBenefitName(value: Any?): String? {
    value ?: return null
    when (value) {
        is String -> return value.trim().takeIf(::looksLikeLocalInstagramPlusBenefitName)
        is CharSequence -> return value.toString().trim().takeIf(::looksLikeLocalInstagramPlusBenefitName)
        is Enum<*> -> return value.name.takeIf(::looksLikeLocalInstagramPlusBenefitName)
    }

    listOf("name", "getName", "getId", "getType", "getBenefitType").forEach { methodName ->
        val direct = runCatching {
            val method = value.javaClass.methods.firstOrNull { candidate ->
                candidate.name == methodName &&
                    candidate.parameterTypes.isEmpty() &&
                    String::class.java.isAssignableFrom(candidate.returnType)
            } ?: return@runCatching null
            method.isAccessible = true
            (method.invoke(value) as? String)?.trim()
        }.getOrNull()
        if (!direct.isNullOrBlank() && looksLikeLocalInstagramPlusBenefitName(direct)) return direct
    }

    runCatching {
        value.javaClass.declaredFields
            .filter { field -> !Modifier.isStatic(field.modifiers) && field.type == String::class.java }
            .take(12)
            .forEach { field ->
                field.isAccessible = true
                val candidate = (field.get(value) as? String)?.trim()
                if (!candidate.isNullOrBlank() && looksLikeLocalInstagramPlusBenefitName(candidate)) return candidate
            }
    }

    val rendered = runCatching { value.toString().trim() }.getOrNull().orEmpty()
    if (rendered.isNotEmpty() &&
        !rendered.contains('@') &&
        looksLikeLocalInstagramPlusBenefitName(rendered)
    ) {
        return rendered
    }
    return null
}


internal fun InstagramHooks.looksLikeLocalInstagramPlusBenefitName(value: String): Boolean {
    val lower = value.lowercase(Locale.US)
    return lower.contains("benefit") ||
        lower.contains("aura") ||
        lower.contains("ig_plus") ||
        lower.contains("instagram_plus") ||
        lower.contains("message_peek") ||
        lower.contains("direct_message_peek") ||
        lower.contains("custom_app_icon") ||
        lower.contains("app_icon") ||
        lower.contains("bio_font") ||
        lower.contains("story_viewer") ||
        lower.contains("custom_profile_bio_font")
}


internal fun InstagramHooks.shouldSkipLocalInstagramPlusBenefit(benefit: String): Boolean {
    val lower = benefit.lowercase(Locale.US)
    return lower.contains("disappear") ||
        lower.contains("vanish") ||
        lower.contains("ephemeral") ||
        lower.contains("e2ee") ||
        lower.contains("encrypt") ||
        lower.contains("armadillo")
}


internal fun InstagramHooks.logLocalInstagramPlusBenefitDecision(benefit: String, decision: String, method: Method) {
    val safeBenefit = benefit.replace('\n', ' ').replace('\r', ' ').take(160)
    val key = "$decision:${safeBenefit.take(96)}"
    val now = SystemClock.elapsedRealtime()
    val previous = localPlusBenefitLogTimes[key] ?: 0L
    if (now - previous < 10_000L) return
    localPlusBenefitLogTimes[key] = now
    if (localPlusBenefitLogTimes.size > 160) localPlusBenefitLogTimes.clear()
    logInfo(
        "Local Instagram Plus benefit $decision benefit=$safeBenefit " +
            "method=${method.declaringClass.name}.${method.name}"
    )
}


internal fun InstagramHooks.installDmFileAttachmentBridgeHooks() {
    hookUserSessionCapture()
    hookDirectFileServiceConstructors("X.05si", isBroadcaster = true)
    hookDirectFileServiceConstructors("X.05sa", isBroadcaster = false)
    hookDirectFileServiceConstructors("X.04tv", isBroadcaster = true)
    hookDirectFileServiceConstructors("X.04tm", isBroadcaster = false)
    hookDirectFileServiceProvider("X.05sj", isBroadcaster = true)
    hookDirectFileServiceProvider("p000X.C05sj", isBroadcaster = true)
    hookDirectFileServiceProvider("X.05sc", isBroadcaster = false)
    hookDirectFileServiceProvider("p000X.C05sc", isBroadcaster = false)
    hookDirectFileServiceProvider("X.04tx", isBroadcaster = true)
    hookDirectFileServiceProvider("p000X.C04tx", isBroadcaster = true)
    hookDirectFileServiceProvider("X.04tn", isBroadcaster = false)
    hookDirectFileServiceProvider("p000X.C04tn", isBroadcaster = false)
    runCatching {
        val cls = Class.forName("com.instagram.pendingmedia.service.upload.UploadFileStep", false, appClassLoader)
        val uploadHook = object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam<*>) {
                val pending = getField(param.args.firstOrNull(), "A07") ?: return
                val key = (getField(pending, "A4j") as? String)
                    ?: (getField(pending, "A4m") as? String)
                    ?: return
                val upload = pendingDirectFileUploads[key] ?: return
                val attachment = (getField(pending, "A3L") ?: getField(pending, "A3M"))
                    ?.toString()
                    ?.takeIf { it != "null" }
                    ?: return
                if (!upload.broadcastStarted.compareAndSet(false, true)) return
                mainHandler.post {
                    broadcastDirectFileAttachment(upload, attachment)
                }
            }
        }
        listOf("HxJ", "H1d").forEach { methodName ->
            runCatching { XposedBridge.hookAllMethods(cls, methodName, uploadHook) }
        }
        logInfo("Installed DM file upload completion bridge")
    }.onFailure { logError("DM file upload completion bridge failed", it) }
}


internal fun InstagramHooks.hookUserSessionCapture() {
    runCatching {
        val cls = Class.forName("com.instagram.common.session.UserSession", false, appClassLoader)
        XposedBridge.hookAllConstructors(
            cls,
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam<*>) {
                    lastInstagramUserSession = param.thisObject
                }
            }
        )
        logInfo("Installed DM file UserSession capture")
    }.onFailure { logError("DM file UserSession capture failed", it) }
}


internal fun InstagramHooks.hookDirectFileServiceConstructors(className: String, isBroadcaster: Boolean) {
    runCatching {
        val cls = Class.forName(className, false, appClassLoader)
        XposedBridge.hookAllConstructors(
            cls,
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam<*>) {
                    val service = param.thisObject ?: return
                    findUserSession(service)?.let { lastInstagramUserSession = it }
                    if (isBroadcaster) {
                        lastDirectFileBroadcaster = service
                    } else {
                        lastDirectMediaCoordinator = service
                    }
                }
            }
        )
        logInfo("Installed DM file ${if (isBroadcaster) "broadcast" else "upload"} constructor bridge on $className")
    }.onFailure { logError("DM file constructor bridge failed for $className", it) }
}


internal fun InstagramHooks.hookDirectFileServiceProvider(className: String, isBroadcaster: Boolean) {
    runCatching {
        val cls = Class.forName(className, false, appClassLoader)
        val providerHook = object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam<*>) {
                param.args.firstOrNull()?.takeIf { it.javaClass.name == "com.instagram.common.session.UserSession" }?.let {
                    lastInstagramUserSession = it
                }
                val service = param.result ?: return
                if (isBroadcaster) {
                    lastDirectFileBroadcaster = service
                } else {
                    lastDirectMediaCoordinator = service
                }
            }
        }
        listOf("B7c", "B00").forEach { methodName ->
            runCatching { XposedBridge.hookAllMethods(cls, methodName, providerHook) }
        }
        logInfo("Installed DM file ${if (isBroadcaster) "broadcast" else "upload"} provider bridge on $className")
    }.onFailure { logError("DM file provider bridge failed for $className", it) }
}

