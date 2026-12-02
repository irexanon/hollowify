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



internal fun InstagramHooks.installOldPostReelContextMenuReelControllerHook() {
    runSafe("Old post/reel reel controller hook") {
        val cacheKey = "OldPostReelContextMenuReelController_v2"
        val cached = if (InstagramDexKitCache.isCacheValid()) {
            InstagramDexKitCache.loadMethods(cacheKey, appClassLoader).orEmpty()
                .filter(::isOldPostReelContextMenuReelOpenMethod)
        } else {
            emptyList()
        }
        val methods = if (cached.isNotEmpty()) {
            cached
        } else {
            val directClasses = listOf("X.0RDY", "X.C0RDY", "p000X.C0RDY", "X.0A9u", "X.C0A9u", "p000X.C0A9u")
                .mapNotNull { name -> runCatching { Class.forName(name, false, appClassLoader) }.getOrNull() }
            val discoveredClasses = dexBridge.findMethodsUsingStrings("ClipsOrganicMediaItemViewMoreOptionsController")
                .map { it.declaringClass }
            (directClasses + discoveredClasses)
                .distinctBy { it.name }
                .flatMap { it.declaredMethods.toList() }
                .filter(::isOldPostReelContextMenuReelOpenMethod)
                .distinctBy(::methodKey)
                .also { found -> if (found.isNotEmpty()) InstagramDexKitCache.saveMethods(cacheKey, found) }
        }
        val hookedController = hookOldPostReelContextMenuReelOpenMethods(methods)
        val hookedSource = installOldPostReelContextMenuClipsViewerSourceHook()
        if (hookedController > 0 || hookedSource > 0) {
            val names = methods.take(8)
                .joinToString { "${it.declaringClass.name}.${it.name}:${it.parameterTypes.size}" }
            logInfo(
                "Installed old post/reel reel-controller hook(s)=$hookedController " +
                    "sourceHooks=$hookedSource methods=$names"
            )
        } else {
            logInfo("Old post/reel reel-controller hook not found")
        }
    }
}


internal fun InstagramHooks.isOldPostReelContextMenuReelOpenMethod(method: Method): Boolean {
    if (method.returnType != java.lang.Void.TYPE) return false
    val params = method.parameterTypes
    if (params.isEmpty() || !View::class.java.isAssignableFrom(params[0])) return false
    if (!Modifier.isStatic(method.modifiers) && params.size == 3) {
        return params.drop(1).all(::isOldPostReelContextMenuControllerParam)
    }
    if (Modifier.isStatic(method.modifiers) && params.size >= 5 && params.any { it == method.declaringClass }) {
        return params.drop(1).all { type ->
            type == java.lang.Boolean.TYPE || isOldPostReelContextMenuControllerParam(type)
        }
    }
    return false
}


internal fun InstagramHooks.isOldPostReelContextMenuControllerParam(type: Class<*>): Boolean {
    return !type.isPrimitive &&
        !type.name.startsWith("java.") &&
        !type.name.startsWith("android.")
}


internal fun InstagramHooks.hookOldPostReelContextMenuReelOpenMethods(methods: List<Method>): Int {
    var hooked = 0
    val logTimes = ConcurrentHashMap<String, Long>()
    methods.forEach { method ->
        val signature = "${methodKey(method)}:old_context_reel_controller"
        if (!hookedDexMethods.add(signature)) return@forEach
        runCatching {
            method.isAccessible = true
            XposedBridge.hookMethod(
                method,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam<*>) {
                        if (!state.restoreOldPostReelContextMenu) return
                        oldPostReelContextMenuOpenDepth.set(oldPostReelContextMenuOpenDepth.get() + 1)
                        val key = "${method.declaringClass.name}.${method.name}"
                        val now = SystemClock.elapsedRealtime()
                        val previous = logTimes[key] ?: 0L
                        if (now - previous >= 2_000L) {
                            logTimes[key] = now
                            if (logTimes.size > 40) logTimes.clear()
                            val view = param.args?.firstOrNull() as? View
                            val viewLocation = IntArray(2)
                            if (view != null) runCatching { view.getLocationOnScreen(viewLocation) }
                            logInfo(
                                "Old post/reel reel controller opening method=${method.declaringClass.name}.${method.name} " +
                                    "static=${Modifier.isStatic(method.modifiers)} depth=${oldPostReelContextMenuOpenDepth.get()} " +
                                    "source=${oldPostReelContextMenuControllerSource(param.thisObject)} " +
                                    "view=${view?.javaClass?.name ?: "null"} id=${view?.let(::resourceEntryName).orEmpty()} " +
                                    "shown=${view?.isShown} loc=${viewLocation[0]},${viewLocation[1]} size=${view?.width ?: 0}x${view?.height ?: 0} " +
                                    "args=${param.args?.map { oldPostReelSafeValueSummary(it) }?.joinToString("|")?.take(900).orEmpty()}"
                            )
                        }
                    }

                    override fun afterHookedMethod(param: MethodHookParam<*>) {
                        val depth = oldPostReelContextMenuOpenDepth.get()
                        if (depth <= 1) oldPostReelContextMenuOpenDepth.set(0) else oldPostReelContextMenuOpenDepth.set(depth - 1)
                    }
                }
            )
            hooked++
        }.onFailure { logError("Failed old post/reel reel-controller hook $signature", it) }
    }
    return hooked
}


internal fun InstagramHooks.installOldPostReelContextMenuClipsViewerSourceHook(): Int {
    val sourceClass = findFirstClass(
        "com.instagram.clips.intf.ClipsViewerSource",
        "com.instagram.clips.model.ClipsViewerSource"
    ) ?: return 0
    val methods = sourceClass.declaredMethods
        .filter { method ->
            !Modifier.isStatic(method.modifiers) &&
                method.name == "A0C" &&
                method.returnType == java.lang.Boolean.TYPE &&
                method.parameterTypes.isEmpty()
        }
    var hooked = 0
    val logTimes = ConcurrentHashMap<String, Long>()
    methods.forEach { method ->
        val signature = "${methodKey(method)}:old_context_reel_source"
        if (!hookedDexMethods.add(signature)) return@forEach
        runCatching {
            method.isAccessible = true
            XposedBridge.hookMethod(
                method,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam<*>) {
                        if (!state.restoreOldPostReelContextMenu || oldPostReelContextMenuOpenDepth.get() <= 0) return
                        param.result = true
                        val source = param.thisObject?.toString().orEmpty()
                        val now = SystemClock.elapsedRealtime()
                        val previous = logTimes[source] ?: 0L
                        if (now - previous >= 2_000L) {
                            logTimes[source] = now
                            if (logTimes.size > 40) logTimes.clear()
                            logInfo(
                                "Old post/reel reel source forced classic branch source=$source " +
                                    "depth=${oldPostReelContextMenuOpenDepth.get()} method=${method.declaringClass.name}.${method.name} " +
                                    "object=${oldPostReelShallowFieldSummary(param.thisObject, 8, 420)}"
                            )
                        }
                    }
                }
            )
            hooked++
        }.onFailure { logError("Failed old post/reel reel source hook $signature", it) }
    }
    return hooked
}


internal fun InstagramHooks.oldPostReelContextMenuControllerSource(controller: Any?): String {
    if (controller == null) return "<none>"
    return runCatching {
        val config = controller.javaClass.declaredFields
            .asSequence()
            .filterNot { Modifier.isStatic(it.modifiers) }
            .firstOrNull { it.type.name.contains("ClipsViewerConfig") }
            ?.let { field ->
                field.isAccessible = true
                field.get(controller)
            }
            ?: return@runCatching "<no-config>"
        config.javaClass.declaredFields
            .asSequence()
            .filterNot { Modifier.isStatic(it.modifiers) }
            .firstOrNull { it.type.name.contains("ClipsViewerSource") }
            ?.let { field ->
                field.isAccessible = true
                field.get(config)?.toString()
            }
            ?: "<no-source>"
    }.getOrDefault("<error>")
}


internal fun InstagramHooks.installOldPostReelContextMenuMarkerStringHook() {
    val cacheKey = "OldPostReelContextMenuMarkerStrings_v1"
    val cached = if (InstagramDexKitCache.isCacheValid()) {
        InstagramDexKitCache.loadMethods(cacheKey, appClassLoader).orEmpty()
            .filter(::isOldPostReelContextMenuMarkerStringMethod)
    } else {
        emptyList()
    }
    val methods = if (cached.isNotEmpty()) {
        cached
    } else {
        val markers = listOf(
            "ig_home:meta_ai_contextual_entrypoint_overflow_menu",
            "ig__home__meta_ai_contextual_entrypoint_overflow_menu",
            "ig__reels__meta_ai_contextual_entrypoint_overflow_menu",
            "ig_home_feed_content_deep_dive_suggested_prompt",
            "ig_reels_viewer_content_deep_dive_suggested_prompt"
        )
        markers
            .flatMap { marker -> dexBridge.findMethodsUsingStrings(marker) }
            .filter(::isOldPostReelContextMenuMarkerStringMethod)
            .distinctBy(::methodKey)
            .also { found -> if (found.isNotEmpty()) InstagramDexKitCache.saveMethods(cacheKey, found) }
    }
    var hooked = 0
    val logTimes = ConcurrentHashMap<String, Long>()
    methods.forEach { method ->
        val signature = "${methodKey(method)}:old_context_marker_string"
        if (!hookedDexMethods.add(signature)) return@forEach
        runCatching {
            method.isAccessible = true
            XposedBridge.hookMethod(
                method,
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam<*>) {
                        if (!state.restoreOldPostReelContextMenu) return
                        val value = param.result as? String ?: return
                        if (!isOldPostReelContextMarker(value)) return
                        param.result = "purrfect_disabled_old_context_${value.hashCode()}"
                        val now = SystemClock.elapsedRealtime()
                        val previous = logTimes[value] ?: 0L
                        if (now - previous >= 5_000L) {
                            logTimes[value] = now
                            if (logTimes.size > 40) logTimes.clear()
                            logInfo("Old post/reel context marker disabled value=${value.take(96)} method=${method.declaringClass.name}.${method.name}")
                        }
                    }
                }
            )
            hooked++
        }.onFailure { logError("Failed old post/reel marker-string hook $signature", it) }
    }
    if (hooked > 0) {
        val names = methods.take(8).joinToString { "${it.declaringClass.name}.${it.name}:${it.parameterTypes.size}" }
        logInfo("Installed old post/reel marker-string hook(s)=$hooked methods=$names")
    } else {
        logInfo("Old post/reel marker-string hook not found")
    }
}


internal fun InstagramHooks.isOldPostReelContextMenuMarkerStringMethod(method: Method): Boolean {
    if (method.returnType != String::class.java) return false
    val params = method.parameterTypes
    return params.size <= 2 && params.all { it == java.lang.Integer.TYPE || it == String::class.java }
}


internal fun InstagramHooks.installOldPostReelContextMenuMetaAiHooks() {
    val cacheKey = "OldPostReelContextMenuMetaAi_v2"
    val cached = if (InstagramDexKitCache.isCacheValid()) {
        InstagramDexKitCache.loadMethods(cacheKey, appClassLoader).orEmpty()
            .filter(::isOldPostReelContextMenuMetaAiMethod)
    } else {
        emptyList()
    }
    if (cached.isNotEmpty()) {
        val hooked = hookOldPostReelContextMenuMetaAiMethods(cached, "cached")
        if (hooked > 0) {
            logInfo("Installed old post/reel Meta AI context menu hook(s)=$hooked source=cached candidates=${cached.size}")
            return
        }
        logInfo("Old post/reel Meta AI cached context menu candidates did not hook; retrying DexKit discovery")
    }

    val markerSets = listOf(
        listOf("ig_home:meta_ai_contextual_entrypoint_overflow_menu"),
        listOf("ig__home__meta_ai_contextual_entrypoint_overflow_menu"),
        listOf("ig__reels__meta_ai_contextual_entrypoint_overflow_menu"),
        listOf("Ask Meta AI about this"),
        listOf("feed_chat_with_ai_cta_impression"),
        listOf("feed_chat_with_ai_cta_click"),
        listOf("MetaAiPromptEligibilityRequest(contentDeepDiveSurface="),
        listOf("argument_content_deep_dive_context"),
        listOf("ig_home_feed_content_deep_dive_suggested_prompt"),
        listOf("ig_reels_viewer_content_deep_dive_suggested_prompt"),
        listOf("IG_HOME_FEED_CONTENT_DEEP_DIVE_SUGGESTED_PROMPT"),
        listOf("IG_REELS_VIEWER_CONTENT_DEEP_DIVE_SUGGESTED_PROMPT")
    )
    val discovered = markerSets
        .flatMap { markers -> dexBridge.findMethodsUsingStrings(*markers.toTypedArray()) }
        .filter(::isOldPostReelContextMenuMetaAiMethod)
        .distinctBy(::methodKey)

    if (discovered.isNotEmpty()) InstagramDexKitCache.saveMethods(cacheKey, discovered)
    val hooked = hookOldPostReelContextMenuMetaAiMethods(discovered, "dex")
    if (hooked > 0) {
        val names = discovered.take(12)
            .joinToString { "${it.declaringClass.name}.${it.name}:${it.returnType.name}/${it.parameterTypes.size}" }
        logInfo("Installed old post/reel Meta AI context menu hook(s)=$hooked source=dex candidates=${discovered.size} methods=$names")
    } else {
        logInfo("Old post/reel Meta AI context menu presenter not found")
    }
}


internal fun InstagramHooks.isOldPostReelContextMenuMetaAiMethod(method: Method): Boolean {
    val returnType = method.returnType
    val booleanReturn = returnType == java.lang.Boolean.TYPE || returnType == java.lang.Boolean::class.java
    val voidReturn = returnType == java.lang.Void.TYPE
    if (!booleanReturn && !voidReturn) return false
    if (method.declaringClass.isEnum) return false
    if (method.declaringClass.name.startsWith("java.") || method.declaringClass.name.startsWith("android.")) return false
    return true
}


internal fun InstagramHooks.hookOldPostReelContextMenuMetaAiMethods(methods: List<Method>, source: String): Int {
    var hooked = 0
    val logTimes = ConcurrentHashMap<String, Long>()
    methods.forEach { method ->
        val signature = "${methodKey(method)}:old_context_meta_ai_$source"
        if (!hookedDexMethods.add(signature)) return@forEach
        runCatching {
            method.isAccessible = true
            XposedBridge.hookMethod(
                method,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam<*>) {
                        if (!state.restoreOldPostReelContextMenu) return
                        if (!oldPostReelContextInvocationHasMarker(param)) return
                        val replacement = when (method.returnType) {
                            java.lang.Boolean.TYPE, java.lang.Boolean::class.java -> false
                            java.lang.Void.TYPE -> null
                            else -> return
                        }
                        param.result = replacement
                        val key = "${method.declaringClass.name}.${method.name}:${method.returnType.name}"
                        val now = SystemClock.elapsedRealtime()
                        val previous = logTimes[key] ?: 0L
                        if (now - previous >= 5_000L) {
                            logTimes[key] = now
                            if (logTimes.size > 80) logTimes.clear()
                            logInfo(
                                    "Blocked Meta AI post/reel context menu method=${method.declaringClass.name}.${method.name} " +
                                    "return=${method.returnType.name} args=${param.args?.size ?: 0} " +
                                    "markers=${oldPostReelContextMarkerSummary(param)}"
                            )
                        }
                    }
                }
            )
            hooked++
        }.onFailure { logError("Failed old post/reel Meta AI context hook $signature", it) }
    }
    return hooked
}


internal fun InstagramHooks.installOldPostReelContextMenuContentDeepDiveHooks() {
    val cacheKey = "OldPostReelContextMenuContentDeepDive_v1"
    val missingKey = "${cacheKey}_missing"
    val cached = if (InstagramDexKitCache.isCacheValid()) {
        InstagramDexKitCache.loadMethods(cacheKey, appClassLoader).orEmpty()
            .filter(::isOldPostReelContextMenuContentDeepDiveMethod)
    } else {
        emptyList()
    }
    if (cached.isNotEmpty()) {
        val hooked = hookOldPostReelContextMenuContentDeepDiveMethods(cached, "cached")
        if (hooked > 0) {
            logInfo("Installed old post/reel content-deep-dive context hook(s)=$hooked source=cached candidates=${cached.size}")
            return
        }
        logInfo("Old post/reel cached content-deep-dive candidates did not hook; retrying discovery")
    }

    if (InstagramDexKitCache.isCacheValid() && InstagramDexKitCache.loadString(missingKey) == "1") {
        logInfo("Old post/reel content-deep-dive discovery skipped; cached missing")
        return
    }

    val direct = runCatching {
        Class.forName("X.03CC", false, appClassLoader).declaredMethods.toList()
    }.getOrDefault(emptyList())
    val markerSets = listOf(
        listOf("ig_home:meta_ai_contextual_entrypoint_overflow_menu"),
        listOf("ig__home__meta_ai_contextual_entrypoint_overflow_menu"),
        listOf("ig__reels__meta_ai_contextual_entrypoint_overflow_menu"),
        listOf("argument_content_deep_dive_context"),
        listOf("ig_home_feed_content_deep_dive_suggested_prompt"),
        listOf("ig_reels_viewer_content_deep_dive_suggested_prompt"),
        listOf("MetaAiPromptEligibilityRequest(contentDeepDiveSurface=")
    )
    val discovered = (direct + markerSets.flatMap { markers -> dexBridge.findMethodsUsingStrings(*markers.toTypedArray()) })
        .filter(::isOldPostReelContextMenuContentDeepDiveMethod)
        .distinctBy(::methodKey)

    if (discovered.isNotEmpty()) {
        InstagramDexKitCache.saveMethods(cacheKey, discovered)
        if (InstagramDexKitCache.isCacheValid()) InstagramDexKitCache.saveString(missingKey, "0")
    }
    val hooked = hookOldPostReelContextMenuContentDeepDiveMethods(discovered, "dex")
    if (hooked > 0) {
        val names = discovered.take(12)
            .joinToString { "${it.declaringClass.name}.${it.name}:${it.returnType.name}/${it.parameterTypes.size}" }
        logInfo("Installed old post/reel content-deep-dive context hook(s)=$hooked source=dex candidates=${discovered.size} methods=$names")
    } else {
        if (InstagramDexKitCache.isCacheValid()) InstagramDexKitCache.saveString(missingKey, "1")
        logInfo("Old post/reel content-deep-dive presenter not found")
    }
}


internal fun InstagramHooks.isOldPostReelContextMenuContentDeepDiveMethod(method: Method): Boolean {
    if (!Modifier.isStatic(method.modifiers)) return false
    if (method.declaringClass.name.startsWith("java.") || method.declaringClass.name.startsWith("android.")) return false
    val returnType = method.returnType
    if (returnType.isPrimitive || returnType == java.lang.Void.TYPE || returnType == String::class.java) return false
    val params = method.parameterTypes
    return params.size >= 6 &&
        params.any { Context::class.java.isAssignableFrom(it) } &&
        params.any { it.name == "com.instagram.common.session.UserSession" } &&
        params.any { it == String::class.java } &&
        params.count { it == java.lang.Boolean.TYPE } >= 2
}


internal fun InstagramHooks.hookOldPostReelContextMenuContentDeepDiveMethods(methods: List<Method>, source: String): Int {
    var hooked = 0
    val logTimes = ConcurrentHashMap<String, Long>()
    methods.forEach { method ->
        val signature = "${methodKey(method)}:old_context_content_deep_dive_$source"
        if (!hookedDexMethods.add(signature)) return@forEach
        runCatching {
            method.isAccessible = true
            XposedBridge.hookMethod(
                method,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam<*>) {
                        if (!state.restoreOldPostReelContextMenu) return
                        if (!oldPostReelContextInvocationHasMarker(param)) return
                        param.result = null
                        val key = "${method.declaringClass.name}.${method.name}"
                        val now = SystemClock.elapsedRealtime()
                        val previous = logTimes[key] ?: 0L
                        if (now - previous >= 2_000L) {
                            logTimes[key] = now
                            if (logTimes.size > 80) logTimes.clear()
                            logInfo(
                                "Blocked content-deep-dive post/reel context presenter method=${method.declaringClass.name}.${method.name} " +
                                    "return=${method.returnType.name} args=${param.args?.size ?: 0} " +
                                    "markers=${oldPostReelContextMarkerSummary(param)}"
                            )
                        }
                    }
                }
            )
            hooked++
        }.onFailure { logError("Failed old post/reel content-deep-dive hook $signature", it) }
    }
    return hooked
}


internal fun InstagramHooks.oldPostReelContextInvocationHasMarker(param: XC_MethodHook.MethodHookParam<*>): Boolean {
    param.args?.forEach { arg ->
        if (oldPostReelContextValueHasMarker(arg)) return true
    }
    return oldPostReelContextValueHasMarker(param.thisObject)
}


internal fun InstagramHooks.oldPostReelContextMarkerSummary(param: XC_MethodHook.MethodHookParam<*>): String {
    val markers = LinkedHashSet<String>()
    fun collect(value: Any?, depth: Int = 0) {
        if (markers.size >= 6 || value == null || depth > 1) return
        when (value) {
            is String -> if (isOldPostReelContextMarker(value)) markers += value.take(96)
            is Bundle -> value.keySet().forEach { key ->
                if (isOldPostReelContextMarker(key)) markers += key.take(96)
                collect(value.get(key), depth + 1)
            }
            is Map<*, *> -> value.entries.take(12).forEach { entry ->
                collect(entry.key, depth + 1)
                collect(entry.value, depth + 1)
            }
        }
    }
    param.args?.forEach(::collect)
    collect(param.thisObject)
    return markers.joinToString("|").ifBlank { "<none>" }
}


internal fun InstagramHooks.oldPostReelContextValueHasMarker(value: Any?, depth: Int = 0): Boolean {
    if (value == null || depth > 1) return false
    when (value) {
        is String -> return isOldPostReelContextMarker(value)
        is Bundle -> {
            value.keySet().forEach { key ->
                if (isOldPostReelContextMarker(key) || oldPostReelContextValueHasMarker(value.get(key), depth + 1)) return true
            }
            return false
        }
        is Map<*, *> -> {
            for (entry in value.entries.take(16)) {
                if (oldPostReelContextValueHasMarker(entry.key, depth + 1) ||
                    oldPostReelContextValueHasMarker(entry.value, depth + 1)
                ) return true
            }
            return false
        }
    }
    if (depth >= 1) return false
    val cls = value.javaClass
    if (cls.isPrimitive || cls.isArray || cls.name.startsWith("java.") || cls.name.startsWith("android.")) return false
    return runCatching {
        cls.declaredFields
            .asSequence()
            .filterNot { Modifier.isStatic(it.modifiers) }
            .take(32)
            .any { field ->
                field.isAccessible = true
                val fieldValue = field.get(value)
                fieldValue is String && isOldPostReelContextMarker(fieldValue)
            }
    }.getOrDefault(false)
}


internal fun InstagramHooks.isOldPostReelContextMarker(value: String): Boolean {
    val lower = value.lowercase(Locale.US)
    return lower.contains("contextual_entrypoint_overflow_menu") ||
        lower.contains("content_deep_dive") ||
        lower.contains("contentdeepdive") ||
        lower.contains("feed_content_deep_dive") ||
        lower.contains("reels_viewer_content_deep_dive") ||
        lower == "content_deep_dive"
}


internal fun InstagramHooks.installOldPostReelContextMenuListFilterHook() {
    val cacheKey = "OldPostReelContextMenuListFilter_v1"
    val cached = if (InstagramDexKitCache.isCacheValid()) {
        InstagramDexKitCache.loadMethods(cacheKey, appClassLoader).orEmpty()
            .filter(::isOldPostReelContextMenuListFilterMethod)
    } else {
        emptyList()
    }
    if (cached.isNotEmpty()) {
        val hooked = hookOldPostReelContextMenuListFilterMethods(cached, "cached")
        if (hooked > 0) {
            logInfo("Installed old post/reel context menu list filter hook(s)=$hooked source=cached candidates=${cached.size}")
            return
        }
        logInfo("Old post/reel context menu cached list-filter candidates did not hook; retrying discovery")
    }

    val direct = listOf("X.0ajg", "X.0VeM").flatMap { className ->
        runCatching { Class.forName(className, false, appClassLoader).declaredMethods.toList() }.getOrDefault(emptyList())
    }
    val discovered = (direct + dexBridge.findMethodsByParamTypes("java.util.List", "java.util.List", "boolean"))
        .filter(::isOldPostReelContextMenuListFilterMethod)
        .distinctBy(::methodKey)

    if (discovered.isNotEmpty()) InstagramDexKitCache.saveMethods(cacheKey, discovered)
    val hooked = hookOldPostReelContextMenuListFilterMethods(discovered, "dex")
    if (hooked > 0) {
        val names = discovered.take(12)
            .joinToString { "${it.declaringClass.name}.${it.name}:${it.returnType.name}/${it.parameterTypes.size}" }
        logInfo("Installed old post/reel context menu list filter hook(s)=$hooked source=dex candidates=${discovered.size} methods=$names")
    } else {
        logInfo("Old post/reel context menu list filter not found")
    }
}


internal fun InstagramHooks.isOldPostReelContextMenuListFilterMethod(method: Method): Boolean {
    if (!Modifier.isStatic(method.modifiers)) return false
    if (!java.util.List::class.java.isAssignableFrom(method.returnType)) return false
    val params = method.parameterTypes
    return params.size == 2 &&
        java.util.List::class.java.isAssignableFrom(params[0]) &&
        params[1] == java.lang.Boolean.TYPE
}


internal fun InstagramHooks.hookOldPostReelContextMenuListFilterMethods(methods: List<Method>, source: String): Int {
    var hooked = 0
    val logTimes = ConcurrentHashMap<String, Long>()
    val classicOptions = setOf("COPY_LINK", "COPY_FUNDRAISER_LINK", "SHARE_LINK", "SHARE", "SAVE", "UNSAVE")
    val reducedOptions = setOf("WHY_AM_I_SEEING_THIS", "SEE_MORE", "SEE_FEWER", "ABOUT_THIS_ACCOUNT", "REPORT")
    val optionClassName = "com.instagram.feed.media.mediaoption.MediaOption\$Option"

    fun optionName(value: Any?): String? {
        if (value == null) return null
        if (value.javaClass.name == optionClassName) return value.toString()
        var cls: Class<*>? = value.javaClass
        while (cls != null && cls != Any::class.java) {
            cls.declaredFields.firstOrNull { field -> field.type.name == optionClassName }?.let { field ->
                return runCatching {
                    field.isAccessible = true
                    field.get(value)?.toString()
                }.getOrNull()
            }
            cls = cls.superclass
        }
        return null
    }

    fun optionNames(list: List<*>?): List<String> = list.orEmpty().mapNotNull(::optionName)

    fun hasOldMenuSignature(options: List<String>): Boolean {
        return options.any { it in classicOptions } && options.any { it in reducedOptions }
    }

    fun logFilter(method: Method, input: List<String>, current: List<String>, restored: List<String>) {
        val key = "${method.declaringClass.name}.${method.name}:${input.joinToString("|")}:${current.joinToString("|")}"
        val now = SystemClock.elapsedRealtime()
        val previous = logTimes[key] ?: 0L
        if (now - previous < 2_000L) return
        logTimes[key] = now
        if (logTimes.size > 80) logTimes.clear()
        logInfo(
            "Old post/reel context menu list filter restored method=${method.declaringClass.name}.${method.name} " +
                "input=${input.size}:${input.joinToString("|").take(260)} " +
                "current=${current.size}:${current.joinToString("|").take(220)} " +
                "restored=${restored.size}:${restored.joinToString("|").take(260)}"
        )
    }

    methods.forEach { method ->
        val signature = "${methodKey(method)}:old_context_list_filter_$source"
        if (!hookedDexMethods.add(signature)) return@forEach
        runCatching {
            method.isAccessible = true
            XposedBridge.hookMethod(
                method,
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam<*>) {
                        if (!state.restoreOldPostReelContextMenu) return
                        val inputRows = param.args.getOrNull(0) as? List<*> ?: return
                        val inputOptions = optionNames(inputRows)
                        if (!hasOldMenuSignature(inputOptions)) return
                        val currentOptions = optionNames(param.result as? List<*>)
                        if (currentOptions.any { it in classicOptions } &&
                            currentOptions.size >= inputOptions.size &&
                            currentOptions.none { it == "QR_CODE" }
                        ) return

                        val restoredRows = java.util.ArrayList<Any?>()
                        val seenOptions = LinkedHashSet<String>()
                        val droppedOptions = mutableListOf<String>()
                        inputRows.forEach { row ->
                            val option = optionName(row) ?: return@forEach
                            if (option == "QR_CODE") {
                                droppedOptions += option
                                return@forEach
                            }
                            if (seenOptions.add(option)) restoredRows += row
                        }
                        if (restoredRows.isEmpty()) return
                        val restoredOptions = optionNames(restoredRows)
                        param.result = restoredRows
                        logFilter(method, inputOptions, currentOptions, restoredOptions + droppedOptions.map { "dropped:$it" })
                    }
                }
            )
            hooked++
        }.onFailure { logError("Failed old post/reel context list-filter hook $signature", it) }
    }
    return hooked
}


internal fun InstagramHooks.installOldPostReelContextMenuClassicSheetHook() {
    runSafe("Old post/reel classic sheet hook") {
        val cacheKey = "OldPostReelContextMenuClassicSheet_v1"
        val cached = if (InstagramDexKitCache.isCacheValid()) {
            InstagramDexKitCache.loadMethods(cacheKey, appClassLoader).orEmpty()
                .filter(::isOldPostReelContextMenuClassicSheetShowMethod)
        } else {
            emptyList()
        }
        if (cached.isNotEmpty()) {
            val hooked = hookOldPostReelContextMenuClassicSheetMethods(cached, "cached")
            if (hooked > 0) {
                logInfo("Installed old post/reel classic sheet hook(s)=$hooked source=cached candidates=${cached.size}")
                return@runSafe
            }
            logInfo("Old post/reel classic sheet cached candidates did not hook; retrying DexKit discovery")
        }

        val directClasses = listOf("X.0Bg0", "X.C0Bg0", "X.7Cg", "X.C181637Cg")
            .mapNotNull { name -> runCatching { Class.forName(name, false, appClassLoader) }.getOrNull() }
        val discoveredClasses = dexBridge.findClassNamesUsingStrings("ClipsOrganicMoreOptionsHelper")
            .mapNotNull { name -> runCatching { Class.forName(name, false, appClassLoader) }.getOrNull() }
        val discovered = (directClasses + discoveredClasses)
            .distinctBy { it.name }
            .flatMap { cls -> cls.declaredMethods.toList() }
            .filter(::isOldPostReelContextMenuClassicSheetShowMethod)
            .distinctBy(::methodKey)

        if (discovered.isNotEmpty()) InstagramDexKitCache.saveMethods(cacheKey, discovered)
        val hooked = hookOldPostReelContextMenuClassicSheetMethods(discovered, "dex")
        if (hooked > 0) {
            val names = discovered.take(8)
                .joinToString { "${it.declaringClass.name}.${it.name}:${it.parameterTypes.joinToString { p -> p.name }}" }
            logInfo("Installed old post/reel classic sheet hook(s)=$hooked source=dex candidates=${discovered.size} methods=$names")
        } else {
            logInfo("Old post/reel classic sheet hook not found")
        }
    }
}


internal fun InstagramHooks.isOldPostReelContextMenuClassicSheetShowMethod(method: Method): Boolean {
    if (method.returnType != java.lang.Void.TYPE) return false
    val params = method.parameterTypes
    if (params.size < 2 || !View::class.java.isAssignableFrom(params[0])) return false
    return isOldPostReelContextMenuSheetModelClass(params[1])
}


internal fun InstagramHooks.isOldPostReelContextMenuSheetModelClass(type: Class<*>): Boolean {
    val fields = type.declaredFields.filterNot { Modifier.isStatic(it.modifiers) }
    val hasLinkedRows = fields.any { java.util.LinkedList::class.java.isAssignableFrom(it.type) }
    val listCount = fields.count { java.util.List::class.java.isAssignableFrom(it.type) }
    val hasCallerName = fields.any { it.type == String::class.java }
    val hasCallerConstructor = type.declaredConstructors.any { ctor ->
        val params = ctor.parameterTypes
        params.size == 2 && params[1] == String::class.java
    }
    return hasLinkedRows && listCount >= 3 && hasCallerName && hasCallerConstructor
}


internal fun InstagramHooks.hookOldPostReelContextMenuClassicSheetMethods(methods: List<Method>, source: String): Int {
    var hooked = 0
    val logTimes = ConcurrentHashMap<String, Long>()
    val optionClass = runCatching {
        Class.forName("com.instagram.feed.media.mediaoption.MediaOption\$Option", false, appClassLoader)
    }.getOrNull() ?: return 0
    val dividerClass = findFirstClass("X.0akQ", "X.C0akQ", "X.ORl", "X.C61862ORl")

    methods.forEach { method ->
        val cvvClass = method.parameterTypes.getOrNull(1) ?: return@forEach
        val iconMethod = method.declaringClass.declaredMethods.firstOrNull { candidate ->
            candidate.returnType == java.lang.Void.TYPE &&
                candidate.parameterTypes.size == 2 &&
                candidate.parameterTypes[0] == optionClass &&
                candidate.parameterTypes[1] == cvvClass
        }?.apply { isAccessible = true }
        val rowMethod = method.declaringClass.declaredMethods.firstOrNull { candidate ->
            val params = candidate.parameterTypes
            candidate.returnType == java.lang.Void.TYPE &&
                params.size == 4 &&
                params[0] == optionClass &&
                params[1] == cvvClass &&
                params[2] == java.lang.Integer::class.java &&
                params[3] == String::class.java
        }?.apply { isAccessible = true }
        if (iconMethod == null || rowMethod == null) {
            logInfo(
                "Old post/reel classic sheet add-methods missing show=${method.declaringClass.name}.${method.name} " +
                    "icon=${iconMethod != null} row=${rowMethod != null}"
            )
            return@forEach
        }

        val signature = "${methodKey(method)}:old_context_classic_sheet_$source"
        if (!hookedDexMethods.add(signature)) return@forEach
        runCatching {
            method.isAccessible = true
            XposedBridge.hookMethod(
                method,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam<*>) {
                        if (!state.restoreOldPostReelContextMenu) return
                        val helper = param.thisObject ?: return
                        val sheetModel = param.args.getOrNull(1) ?: return
                        val anchorView = param.args.getOrNull(0) as? View
                        val handled = rewriteOldPostReelClassicSheetModel(
                            context = anchorView?.context,
                            helper = helper,
                            sheetModel = sheetModel,
                            optionClass = optionClass,
                            iconMethod = iconMethod,
                            rowMethod = rowMethod,
                            dividerClass = dividerClass,
                            showMethod = method,
                            logTimes = logTimes
                        )
                        if (handled) param.result = null
                    }
                }
            )
            hooked++
        }.onFailure { logError("Failed old post/reel classic sheet hook $signature", it) }
    }
    return hooked
}


internal fun InstagramHooks.rewriteOldPostReelClassicSheetModel(
    context: Context?,
    helper: Any,
    sheetModel: Any,
    optionClass: Class<*>,
    iconMethod: Method,
    rowMethod: Method,
    dividerClass: Class<*>?,
    showMethod: Method,
    logTimes: ConcurrentHashMap<String, Long>
): Boolean {
    val originalSummary = oldPostReelSheetModelSummary(sheetModel)
    val hasThreeIconRail =
        originalSummary.contains("SHARE|COPY_LINK|SAVE") ||
            originalSummary.contains("SHARE_LINK|COPY_LINK|SAVE") ||
            originalSummary.contains("SHARE|COPY_FUNDRAISER_LINK|SAVE") ||
            originalSummary.contains("SHARE_LINK|COPY_FUNDRAISER_LINK|SAVE")
    val hasQrIcon = originalSummary.contains("QR_CODE")
    if (hasThreeIconRail && !hasQrIcon) {
        logOldPostReelBottomSheetRewrite(
            logTimes,
            "classic_already_icon_rail:${showMethod.declaringClass.name}.${showMethod.name}:${originalSummary.take(160)}",
            "Old post/reel classic sheet already icon rail method=${showMethod.declaringClass.name}.${showMethod.name} " +
                "summary=${originalSummary.take(360)}"
        )
        return false
    }

    fun option(name: String): Any? =
        optionClass.enumConstants?.firstOrNull { it.toString() == name }

    val primaryList = oldPostReelPrimarySheetList(sheetModel) as? MutableList<Any?>
    val actionHeader = oldPostReelActionSheetLists(sheetModel).firstOrNull()
    val headerClickFallbacks = LinkedHashMap<String, View.OnClickListener>()
    val headerActionMethod = oldPostReelHeaderActionMethod(oldPostReelDeclaredMethodsInHierarchy(sheetModel.javaClass))
        ?.apply { isAccessible = true }
    val expectedPrimaryRowClassName = primaryList?.firstOrNull { it != null }?.javaClass?.name

    fun compatibleAddedRows(list: MutableList<Any?>, added: List<Any?>, source: String): List<Any?> {
        val expected = expectedPrimaryRowClassName ?: return added.filterNotNull()
        val compatible = ArrayList<Any?>(added.size)
        added.forEach { row ->
            if (row != null && row.javaClass.name == expected) {
                compatible += row
            } else {
                list.remove(row)
                logInfo(
                        "Old post/reel classic row removed reason=incompatible_row source=$source " +
                        "expected=$expected actual=${row?.javaClass?.name ?: "null"} " +
                        "label=${context?.let { oldPostReelSheetRowLabel(it, row) }.orEmpty()}"
                )
            }
        }
        return compatible
    }

    fun iconDrawableForOption(option: Any?): Int =
        runCatching { option?.javaClass?.getMethod("getIconDrawable")?.invoke(option) as? Int ?: 0 }.getOrDefault(0)

    fun invokeHeaderIcon(names: List<String>, label: String): String? {
        val list = primaryList ?: return null
        val ctx = context ?: return null
        for (name in names) {
            val value = option(name) ?: continue
            val beforeSize = list.size
            val added = runCatching {
                iconMethod.invoke(helper, value, sheetModel)
                list.drop(beforeSize)
            }.onFailure { logError("Old post/reel classic icon add failed option=$name", it) }
                .getOrDefault(emptyList())
            val row = added.firstOrNull()
            added.forEach { list.remove(it) }
            if (row == null) continue
            val rawListener = oldPostReelSheetRowClick(row)
            if (rawListener == null) {
                logInfo("Old post/reel classic header icon missing listener option=$name row=${row.javaClass.name}")
                continue
            }
            val icon = oldPostReelSheetRowIcon(row).takeIf { it != 0 } ?: iconDrawableForOption(value)
            val listener = View.OnClickListener { view ->
                logOldPostReelBottomSheetRewrite(
                    logTimes,
                    "classic_header_click:${showMethod.declaringClass.name}.${showMethod.name}:$label:$name",
                    "Old post/reel classic sheet header click dispatch label=$label option=$name " +
                        "method=${showMethod.declaringClass.name}.${showMethod.name}"
                )
                rawListener.onClick(view)
            }
            val headerMethod = headerActionMethod
            if (headerMethod != null) {
                val callbackBase = headerMethod.parameterTypes[1]
                val callback = createOldPostReelHeaderCallback(listener, callbackBase)
                if (callback != null) {
                    val actionKey = label.lowercase(Locale.US)
                        .replace(Regex("[^a-z0-9_]+"), "_")
                        .trim('_')
                        .ifBlank { name.lowercase(Locale.US) }
                    val invoked = runCatching {
                        headerMethod.invoke(sheetModel, ctx, callback, actionKey, label, label, 1.0f, icon, true)
                        true
                    }.onFailure {
                        logError("Old post/reel classic header method invoke failed option=$name label=$label method=${headerMethod.name}", it)
                    }.getOrDefault(false)
                    if (invoked) {
                        headerClickFallbacks[oldPostReelNormalizeSheetLabel(label)] = listener
                        logOldPostReelBottomSheetRewrite(
                            logTimes,
                            "classic_header_icon:${showMethod.declaringClass.name}.${showMethod.name}:$label:$name",
                            "Old post/reel classic sheet header icon added label=$label option=$name icon=$icon " +
                                "path=method:${headerMethod.name} callback=${callback.javaClass.name}"
                        )
                        return name
                    }
                } else {
                    logInfo(
                        "Old post/reel classic header callback create failed option=$name label=$label " +
                            "base=${oldPostReelTypeSummary(callbackBase, 520)}"
                    )
                }
            }
            val header = actionHeader
            val action = createOldPostReelHeaderAction(
                ctx,
                label,
                icon,
                listener,
                headerActionMethod?.parameterTypes?.getOrNull(1)
            )
            if (action == null || header == null) {
                logInfo(
                    "Old post/reel classic header action create failed option=$name label=$label icon=$icon " +
                        "headerMethod=${headerActionMethod?.name} actionHeader=${header != null}"
                )
                continue
            }
            header.add(action)
            headerClickFallbacks[oldPostReelNormalizeSheetLabel(label)] = listener
            logOldPostReelBottomSheetRewrite(
                logTimes,
                "classic_header_icon:${showMethod.declaringClass.name}.${showMethod.name}:$label:$name",
                "Old post/reel classic sheet header icon added label=$label option=$name icon=$icon " +
                    "path=action row=${row.javaClass.name} headerSize=${header.size}"
            )
            return name
        }
        return null
    }

    fun invokeIcon(name: String): Boolean {
        val value = option(name) ?: return false
        return runCatching {
            iconMethod.invoke(helper, value, sheetModel)
            true
        }.onFailure { logError("Old post/reel classic icon add failed option=$name", it) }.getOrDefault(false)
    }

    fun invokeRow(name: String): Boolean {
        val value = option(name) ?: return false
        val list = primaryList ?: return false
        val beforeSize = list.size
        return runCatching {
            rowMethod.invoke(helper, value, sheetModel, null, null)
            compatibleAddedRows(list, list.drop(beforeSize), "row:$name").isNotEmpty()
        }.onFailure {
            compatibleAddedRows(list, list.drop(beforeSize), "row:$name:failure")
            logError("Old post/reel classic row add failed option=$name", it)
        }.getOrDefault(false)
    }

    fun createCustomHeaderAction(names: List<String>, label: String): OldPostReelMenuAction? {
        val list = primaryList ?: return null
        for (name in names) {
            val value = option(name) ?: continue
            val beforeSize = list.size
            val added = runCatching {
                iconMethod.invoke(helper, value, sheetModel)
                list.drop(beforeSize)
            }.onFailure { logError("Old post/reel custom classic icon create failed option=$name", it) }
                .getOrDefault(emptyList())
            val row = added.firstOrNull()
            added.forEach { list.remove(it) }
            if (row == null) continue
            val rawListener = oldPostReelSheetRowClick(row) ?: continue
            val icon = oldPostReelSheetRowIcon(row).takeIf { it != 0 } ?: iconDrawableForOption(value)
            val listener = View.OnClickListener { view ->
                logOldPostReelBottomSheetRewrite(
                    logTimes,
                    "classic_custom_header_click:${showMethod.declaringClass.name}.${showMethod.name}:$label:$name",
                    "Old post/reel classic custom header click dispatch label=$label option=$name"
                )
                rawListener.onClick(view)
            }
            return OldPostReelMenuAction(name, label, icon, listener, enabled = true)
        }
        return null
    }

    fun createCustomRowAction(
        names: List<String>,
        labelOverride: String? = null,
        dividerBefore: Boolean = false
    ): OldPostReelMenuAction? {
        val list = primaryList ?: return null
        val ctx = context ?: androidContext
        for (name in names) {
            val value = option(name) ?: continue
            val beforeSize = list.size
            val added = runCatching {
                rowMethod.invoke(helper, value, sheetModel, null, null)
                compatibleAddedRows(list, list.drop(beforeSize), "custom_row:$name")
            }.onFailure {
                compatibleAddedRows(list, list.drop(beforeSize), "custom_row:$name:failure")
                logError("Old post/reel custom classic row create failed option=$name", it)
            }.getOrDefault(emptyList())
            val row = added.firstOrNull()
            added.forEach { list.remove(it) }
            if (row == null) continue
            val rawListener = oldPostReelSheetRowClick(row) ?: continue
            val label = labelOverride ?: oldPostReelSheetRowLabel(ctx, row)?.takeIf { it.isNotBlank() }
                ?: oldPostReelLabelForOption(name)
            val icon = oldPostReelSheetRowIcon(row).takeIf { it != 0 } ?: iconDrawableForOption(value)
            val destructive = name == "REPORT" || name.contains("DELETE") || name.contains("REMOVE")
            val listener = View.OnClickListener { view ->
                logOldPostReelBottomSheetRewrite(
                    logTimes,
                    "classic_custom_row_click:${showMethod.declaringClass.name}.${showMethod.name}:$label:$name",
                    "Old post/reel classic custom row click dispatch label=$label option=$name"
                )
                rawListener.onClick(view)
            }
            return OldPostReelMenuAction(
                optionName = name,
                label = label,
                icon = icon,
                listener = listener,
                destructive = destructive,
                enabled = true,
                dividerBefore = dividerBefore
            )
        }
        return null
    }

    fun classicSheetLooksReel(): Boolean {
        val sinceReelMenuMs = SystemClock.elapsedRealtime() - lastReelDownloadMenuBuildAtMs
        return sinceReelMenuMs in 0L..3_000L ||
            isReelsAutoplaySurfaceActive() ||
            helper.javaClass.name.contains("clips", ignoreCase = true) ||
            originalSummary.contains("clips", ignoreCase = true) ||
            originalSummary.contains("0LtM", ignoreCase = true)
    }

    fun addControlledReelDownloadRow(): Boolean {
        val list = primaryList ?: return false
        val ctx = context ?: return false
        val activity = findActivity(ctx) ?: currentActivity ?: return false
        val media = findMediaObject(helper)
            ?: findMediaObject(sheetModel)
            ?: lastReelDownloadMediaRef?.get()
            ?: return false.also {
                logInfo("Old post/reel controlled reel row skipped reason=media_missing helper=${helper.javaClass.name}")
            }
        val controller = lastReelDownloadControllerRef?.get() ?: helper
        val templateOption = option("WHY_AM_I_SEEING_THIS")
            ?: option("ABOUT_THIS_ACCOUNT")
            ?: option("REPORT")
            ?: return false
        val beforeSize = list.size
        val added = runCatching {
            rowMethod.invoke(helper, templateOption, sheetModel, null, null)
            compatibleAddedRows(list, list.drop(beforeSize), "controlled_reel_download_template")
        }.onFailure {
            compatibleAddedRows(list, list.drop(beforeSize), "controlled_reel_download_template:failure")
            logError("Old post/reel controlled reel row template add failed", it)
        }.getOrDefault(emptyList())
        val row = added.firstOrNull() ?: return false.also {
            logInfo("Old post/reel controlled reel row skipped reason=template_row_missing")
        }
        added.drop(1).forEach { list.remove(it) }
        val offeredAtMs = SystemClock.elapsedRealtime()
        val listener = View.OnClickListener {
            val ageMs = SystemClock.elapsedRealtime() - offeredAtMs
            if (ageMs in 0L..650L) {
                logOldPostReelBottomSheetRewrite(
                    logTimes,
                    "classic_controlled_reel_download_initial_click:${showMethod.declaringClass.name}.${showMethod.name}",
                    "Old post/reel controlled reel download click suppressed reason=initial_sheet_guard ageMs=$ageMs"
                )
                return@OnClickListener
            }
            handleReelDownloadClick(activity, media, controller)
        }
        val labelSet = oldPostReelSetSheetRowLabel(row, "Download")
        val clickSet = oldPostReelSetSheetRowClick(row, listener)
        val iconSet = oldPostReelSetSheetRowIcon(row, resolveMediaOptionDownloadIcon(ctx))
        if (!labelSet || !clickSet) {
            list.remove(row)
            logInfo(
                "Old post/reel controlled reel row removed reason=mutate_failed " +
                    "labelSet=$labelSet clickSet=$clickSet iconSet=$iconSet row=${row.javaClass.name}"
            )
            return false
        }
        logDownloadControlGate("reel_classic_sheet_row", "offered")
        logOldPostReelBottomSheetRewrite(
            logTimes,
            "classic_controlled_reel_download_added:${showMethod.declaringClass.name}.${showMethod.name}",
            "Old post/reel controlled reel row added row=${row.javaClass.name} iconSet=$iconSet " +
                "media=${media.javaClass.name} controller=${controller.javaClass.name}"
        )
        return true
    }

    val reelSheet = classicSheetLooksReel()
    val customHeaderActions = listOfNotNull(
        createCustomHeaderAction(listOf("SHARE_LINK", "SHARE"), "Share"),
        createCustomHeaderAction(listOf("COPY_LINK", "COPY_FUNDRAISER_LINK"), "Link"),
        createCustomHeaderAction(listOf("SAVE", "UNSAVE"), "Save")
    )
    val customRowActions = mutableListOf<OldPostReelMenuAction>()
    if (reelSheet && (state.enableReelDownload || state.enableReelThumbnailDownload) && shouldOfferDownloadContextMenu()) {
        createCustomRowAction(listOf("DOWNLOAD"), "Download")?.let { customRowActions += it }
    } else if (!reelSheet && state.enablePostDownload && shouldOfferDownloadContextMenu()) {
        val nativeDownload = createCustomRowAction(listOf("DOWNLOAD", "0LtM"), "Download")
        if (nativeDownload != null) {
            customRowActions += nativeDownload
        } else {
            context?.let { ctx ->
                createOldPostReelPostDownloadAction(
                    context = ctx,
                    media = findMediaObject(helper) ?: findMediaObject(sheetModel),
                    fallbackRoot = helper,
                    source = "classic_fast:${showMethod.declaringClass.name}.${showMethod.name}",
                    logStage = { stage, detail ->
                        logOldPostReelBottomSheetRewrite(
                            logTimes,
                            "classic_post_download:$stage:${showMethod.declaringClass.name}.${showMethod.name}",
                            detail()
                        )
                    }
                )?.let { customRowActions += it }
            }
        }
    }
    createCustomRowAction(listOf("WHY_AM_I_SEEING_THIS"), "Why you're seeing this post")?.let { customRowActions += it }
    createCustomRowAction(listOf("NOT_INTERESTED", "SEE_FEWER", "SEE_FEWER_CONNECTED"), "Not interested")?.let { customRowActions += it }
    createCustomRowAction(listOf("INTERESTED", "SEE_MORE"), "Interested")?.let { customRowActions += it }
    if (!reelSheet) {
        createCustomRowAction(listOf("ABOUT_THIS_ACCOUNT"), "About this account")?.let { customRowActions += it }
    }
    createCustomRowAction(listOf("REPORT"), "Report")?.let { customRowActions += it }
    createCustomRowAction(
        listOf("MANAGE_SUGGESTED_CONTENT", "MANAGE_SUGGESTED_CONTENT_CARRERA", "SEE_YOUR_ALGORITHM"),
        "Manage content preferences",
        dividerBefore = customRowActions.isNotEmpty()
    )?.let { customRowActions += it }

    if (context != null && customHeaderActions.size >= 3 && customRowActions.isNotEmpty()) {
        if (showOldPostReelCustomContextMenu(
                context,
                customHeaderActions,
                customRowActions,
                "classic_fast:${showMethod.declaringClass.name}.${showMethod.name}"
            )
        ) {
            logOldPostReelBottomSheetRewrite(
                logTimes,
                "classic_custom_shown:${showMethod.declaringClass.name}.${showMethod.name}:${customHeaderActions.size}:${customRowActions.size}",
                "Old post/reel classic custom sheet shown headers=${customHeaderActions.joinToString("|") { it.optionName }} " +
                    "rows=${customRowActions.joinToString("|") { it.optionName }} reelSheet=$reelSheet " +
                    "before=${originalSummary.take(320)}"
            )
            return true
        }
    }

    clearOldPostReelSheetModel(sheetModel)

    val iconRequests = listOf(
        "Share" to listOf("SHARE_LINK", "SHARE"),
        "Link" to listOf("COPY_LINK", "COPY_FUNDRAISER_LINK"),
        "Save" to listOf("SAVE", "UNSAVE")
    )
    val icons = iconRequests.mapNotNull { (label, names) ->
        invokeHeaderIcon(names, label)
            ?: names.firstOrNull(::invokeIcon)
    }
    val controlledReelDownloadAdded =
        reelSheet &&
            (state.enableReelDownload || state.enableReelThumbnailDownload) &&
            shouldOfferDownloadContextMenu() &&
            addControlledReelDownloadRow()
    if (reelSheet && !controlledReelDownloadAdded) {
        logDownloadControlGate("reel_classic_sheet_row", "suppressed")
    }
    val classicInfoRows = if (reelSheet) {
        // ABOUT_THIS_ACCOUNT appends an incompatible row class on this Reels sheet variant.
        listOf("WHY_AM_I_SEEING_THIS", "NOT_INTERESTED", "INTERESTED", "REPORT")
    } else {
        listOf("WHY_AM_I_SEEING_THIS", "NOT_INTERESTED", "INTERESTED", "ABOUT_THIS_ACCOUNT", "REPORT")
    }
    val rowRequestsBeforeDivider =
        (if (!reelSheet && state.enablePostDownload && shouldOfferDownloadContextMenu()) listOf("DOWNLOAD") else emptyList()) +
            classicInfoRows
    val rowsBeforeDivider = rowRequestsBeforeDivider.filter(::invokeRow)
    val dividerAdded = !reelSheet && addOldPostReelClassicSheetDivider(sheetModel, dividerClass)
    val rowsAfterDivider = listOf("MANAGE_SUGGESTED_CONTENT").filter(::invokeRow)

    if (context != null && headerClickFallbacks.isNotEmpty()) {
        scheduleOldPostReelHeaderClickFallback(context, headerClickFallbacks)
    }

    val key = "${showMethod.declaringClass.name}.${showMethod.name}:${icons.joinToString("|")}:${rowsBeforeDivider.joinToString("|")}:${rowsAfterDivider.joinToString("|")}"
    val now = SystemClock.elapsedRealtime()
    val previous = logTimes[key] ?: 0L
    if (now - previous >= 2_000L) {
        logTimes[key] = now
        if (logTimes.size > 60) logTimes.clear()
        logInfo(
            "Old post/reel classic sheet restored method=${showMethod.declaringClass.name}.${showMethod.name} " +
                "icons=${icons.joinToString("|")} rows=${(rowsBeforeDivider + rowsAfterDivider).joinToString("|")} " +
                "reelSheet=$reelSheet controlledReelDownload=$controlledReelDownloadAdded " +
                "headerMethod=${headerActionMethod?.name}:${headerActionMethod?.parameterTypes?.getOrNull(1)?.name} " +
                "headerFallbacks=${headerClickFallbacks.keys.joinToString("|")} divider=$dividerAdded " +
                "before=${originalSummary.take(260)} after=${oldPostReelSheetModelSummary(sheetModel).take(320)}"
        )
    }
    return false
}


internal fun InstagramHooks.clearOldPostReelSheetModel(sheetModel: Any) {
    sheetModel.javaClass.declaredFields
        .filterNot { Modifier.isStatic(it.modifiers) }
        .forEach { field ->
            runCatching {
                field.isAccessible = true
                val value = field.get(sheetModel)
                if (value is MutableList<*>) {
                    value.clear()
                } else if (!Modifier.isFinal(field.modifiers) && CharSequence::class.java.isAssignableFrom(field.type)) {
                    field.set(sheetModel, null)
                }
            }
        }
}


internal fun InstagramHooks.addOldPostReelClassicSheetDivider(sheetModel: Any, dividerClass: Class<*>?): Boolean {
    val list = oldPostReelPrimarySheetList(sheetModel) ?: return false
    val divider = runCatching {
        dividerClass?.getDeclaredConstructor()?.apply { isAccessible = true }?.newInstance()
    }.getOrNull() ?: return false
    return runCatching {
        @Suppress("UNCHECKED_CAST")
        (list as MutableList<Any?>).add(divider)
        true
    }.getOrDefault(false)
}


internal fun InstagramHooks.oldPostReelPrimarySheetList(sheetModel: Any): MutableList<*>? {
    val fields = oldPostReelDeclaredFieldsInHierarchy(sheetModel.javaClass)
        .filterNot { Modifier.isStatic(it.modifiers) }
        .onEach { it.isAccessible = true }
    fields.firstOrNull { java.util.LinkedList::class.java.isAssignableFrom(it.type) }?.let { field ->
        (runCatching { field.get(sheetModel) }.getOrNull() as? MutableList<*>)?.let { return it }
    }
    fields.firstOrNull { java.util.List::class.java.isAssignableFrom(it.type) }?.let { field ->
        return runCatching { field.get(sheetModel) }.getOrNull() as? MutableList<*>
    }
    return null
}


internal fun InstagramHooks.oldPostReelSheetModelSummary(sheetModel: Any): String {
    return runCatching {
        oldPostReelDeclaredFieldsInHierarchy(sheetModel.javaClass)
            .filterNot { Modifier.isStatic(it.modifiers) }
            .mapNotNull { field ->
                field.isAccessible = true
                val value = field.get(sheetModel)
                when (value) {
                    is List<*> -> {
                        val itemNames = value.mapNotNull(::oldPostReelSheetItemName).joinToString("|").take(160)
                        "${field.name}=${value.size}[$itemNames]"
                    }
                    is CharSequence -> "${field.name}=${value.toString().take(80)}"
                    else -> null
                }
            }
            .joinToString(";")
    }.getOrDefault("<summary-error>")
}


internal fun InstagramHooks.oldPostReelDeclaredFieldsInHierarchy(type: Class<*>): List<Field> {
    val fields = ArrayList<Field>()
    var current: Class<*>? = type
    while (current != null && current != Any::class.java) {
        fields += current.declaredFields
        current = current.superclass
    }
    return fields
}


internal fun InstagramHooks.oldPostReelDeclaredMethodsInHierarchy(type: Class<*>): List<Method> {
    val methods = ArrayList<Method>()
    var current: Class<*>? = type
    while (current != null && current != Any::class.java) {
        methods += current.declaredMethods
        current = current.superclass
    }
    return methods
}


internal fun InstagramHooks.oldPostReelMethodSummary(methods: Collection<Method>, maxChars: Int = 360): String =
    methods.joinToString("|") { method ->
        "${method.declaringClass.name}.${method.name}:${method.parameterTypes.joinToString(",") { it.name }}->${method.returnType.name}"
    }.take(maxChars)


internal fun InstagramHooks.installOldPostReelContextMenuBottomSheetModelHook() {
    runSafe("Old post/reel bottom sheet model hook") {
        val presenterClass = findFirstClass("X.PLg", "X.C64246PLg")
        if (presenterClass == null) {
            logInfo("Old post/reel bottom sheet model hook presenter class not found")
            return@runSafe
        }
        val methods = presenterClass.declaredMethods.filter { method ->
            method.returnType == java.lang.Void.TYPE &&
                method.parameterTypes.size == 1 &&
                Context::class.java.isAssignableFrom(method.parameterTypes[0])
        }
        val logTimes = ConcurrentHashMap<String, Long>()
        var hooked = 0
        methods.forEach { method ->
            val signature = "${methodKey(method)}:old_context_bottom_sheet_model"
            if (!hookedDexMethods.add(signature)) return@forEach
            runCatching {
                method.isAccessible = true
                XposedBridge.hookMethod(
                    method,
                    object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam<*>) {
                            if (!state.restoreOldPostReelContextMenu) return
                            val presenter = param.thisObject ?: return
                            val context = param.args.firstOrNull() as? Context ?: return
                            val sheetModel = oldPostReelField(presenter, "A09") ?: return
                            if (tryShowOldPostReelCustomFromSheetModelRows(context, sheetModel, method, logTimes)) {
                                param.result = null
                                return
                            }
                            rewriteOldPostReelBottomSheetModel(context, sheetModel, method, logTimes)
                        }
                    }
                )
                hooked++
            }.onFailure { logError("Failed old post/reel bottom sheet model hook $signature", it) }
        }
        logInfo("Installed old post/reel bottom sheet model hook(s)=$hooked class=${presenterClass.name}")
    }
}


internal fun InstagramHooks.tryShowOldPostReelCustomFromSheetModelRows(
    context: Context,
    sheetModel: Any,
    showMethod: Method,
    logTimes: ConcurrentHashMap<String, Long>
): Boolean {
    val primaryList = oldPostReelPrimarySheetList(sheetModel) as? MutableList<Any?> ?: return false
    if (primaryList.isEmpty()) return false
    val originalRows = primaryList.toList()
    val used = Collections.newSetFromMap(IdentityHashMap<Any, Boolean>())

    fun rowLabel(row: Any?): String = oldPostReelSheetRowLabel(context, row).orEmpty()
    fun normalized(row: Any?): String = oldPostReelNormalizeSheetLabel(rowLabel(row))
    fun optionName(row: Any?): String = oldPostReelSheetItemName(row).orEmpty()
    fun matchesAny(value: String, names: Set<String>): Boolean =
        names.any { wanted -> value.equals(wanted, ignoreCase = true) }

    fun takeRow(
        optionNames: Set<String>,
        labelMatches: Set<String> = emptySet(),
        labelPredicate: (String) -> Boolean = { false }
    ): Any? {
        val row = originalRows.firstOrNull { candidate ->
            candidate != null &&
                candidate !in used &&
                (
                    matchesAny(optionName(candidate), optionNames) ||
                        normalized(candidate) in labelMatches ||
                        labelPredicate(normalized(candidate))
                    )
        } ?: return null
        used += row
        return row
    }

    fun buildAction(
        row: Any,
        label: String,
        preferredOptionName: String,
        destructive: Boolean = false,
        dividerBefore: Boolean = false
    ): OldPostReelMenuAction? {
        val rawListener = oldPostReelSheetRowClick(row) ?: return null
        val rawOptionName = optionName(row)
        val resolvedOptionName = rawOptionName.takeIf { raw ->
            raw.isNotBlank() &&
                (
                    raw == "0LtM" ||
                        raw.contains('_') ||
                        raw == raw.uppercase(Locale.US)
                    )
        } ?: preferredOptionName
        val listener = View.OnClickListener { view ->
            logOldPostReelBottomSheetRewrite(
                logTimes,
                "model_custom_click:${showMethod.declaringClass.name}.${showMethod.name}:$label:$resolvedOptionName",
                "Old post/reel bottom sheet custom row click dispatch label=$label option=$resolvedOptionName " +
                    "method=${showMethod.declaringClass.name}.${showMethod.name}"
            )
            rawListener.onClick(view)
        }
        return OldPostReelMenuAction(
            optionName = resolvedOptionName.ifBlank { preferredOptionName },
            label = label,
            icon = oldPostReelSheetRowIcon(row),
            listener = listener,
            destructive = destructive,
            enabled = true,
            dividerBefore = dividerBefore
        )
    }

    val shareRow = takeRow(
        setOf("SHARE_LINK", "SHARE"),
        setOf("share", "share to", "send to")
    )
    val linkRow = takeRow(
        setOf("COPY_LINK", "COPY_FUNDRAISER_LINK"),
        setOf("link", "copy link", "copy fundraiser link")
    )
    val saveRow = takeRow(
        setOf("SAVE", "UNSAVE"),
        setOf("save", "saved", "unsave")
    )
    val headerActions = listOfNotNull(
        shareRow?.let { buildAction(it, "Share", "SHARE_LINK") },
        linkRow?.let { buildAction(it, "Link", "COPY_LINK") },
        saveRow?.let { buildAction(it, "Save", "SAVE") }
    )
    if (headerActions.size < 3) return false

    val rowActions = mutableListOf<OldPostReelMenuAction>()
    val nativeDownloadRow = takeRow(setOf("DOWNLOAD", "0LtM"), setOf("download"))
    if (nativeDownloadRow != null) {
        buildAction(nativeDownloadRow, "Download", "DOWNLOAD")?.let(rowActions::add)
    } else if (!isReelsAutoplaySurfaceActive()) {
        createOldPostReelPostDownloadAction(
            context = context,
            media = findMediaObject(sheetModel),
            fallbackRoot = sheetModel,
            source = "model_rows:${showMethod.declaringClass.name}.${showMethod.name}",
            logStage = { stage, detail ->
                logOldPostReelBottomSheetRewrite(
                    logTimes,
                    "model_post_download:$stage:${showMethod.declaringClass.name}.${showMethod.name}",
                    detail()
                )
            }
        )?.let(rowActions::add)
    }
    takeRow(
        setOf("WHY_AM_I_SEEING_THIS"),
        setOf("why you're seeing this post", "why you are seeing this post"),
        { it.startsWith("why ") }
    )?.let {
        buildAction(it, "Why you're seeing this post", "WHY_AM_I_SEEING_THIS")?.let(rowActions::add)
    }
    takeRow(
        setOf("NOT_INTERESTED", "SEE_FEWER", "SEE_FEWER_CONNECTED"),
        setOf("not interested", "see fewer", "see fewer like this")
    )?.let {
        buildAction(it, "Not interested", "SEE_FEWER")?.let(rowActions::add)
    }
    takeRow(
        setOf("INTERESTED", "SEE_MORE"),
        setOf("interested", "see more", "see more like this")
    )?.let {
        buildAction(it, "Interested", "SEE_MORE")?.let(rowActions::add)
    }
    takeRow(setOf("ABOUT_THIS_ACCOUNT"), setOf("about this account"))?.let {
        buildAction(it, "About this account", "ABOUT_THIS_ACCOUNT")?.let(rowActions::add)
    }
    takeRow(setOf("REPORT"), setOf("report"))?.let {
        buildAction(it, "Report", "REPORT", destructive = true)?.let(rowActions::add)
    }
    takeRow(
        setOf("MANAGE_SUGGESTED_CONTENT", "MANAGE_SUGGESTED_CONTENT_CARRERA", "SEE_YOUR_ALGORITHM"),
        setOf("manage content preferences", "manage suggested content", "see your algorithm")
    )?.let {
        buildAction(
            it,
            "Manage content preferences",
            "MANAGE_SUGGESTED_CONTENT",
            dividerBefore = rowActions.isNotEmpty()
        )?.let(rowActions::add)
    }
    if (rowActions.isEmpty()) return false

    val sawPostReelRows = rowActions.any {
        it.optionName in setOf(
            "WHY_AM_I_SEEING_THIS",
            "SEE_FEWER",
            "SEE_MORE",
            "ABOUT_THIS_ACCOUNT",
            "REPORT",
            "MANAGE_SUGGESTED_CONTENT",
            "MANAGE_SUGGESTED_CONTENT_CARRERA",
            "SEE_YOUR_ALGORITHM"
        )
    }
    if (!sawPostReelRows) return false

    val shown = showOldPostReelCustomContextMenu(
        context,
        headerActions,
        rowActions,
        "model_rows:${showMethod.declaringClass.name}.${showMethod.name}"
    )
    if (shown) {
        logOldPostReelBottomSheetRewrite(
            logTimes,
            "model_custom_shown:${showMethod.declaringClass.name}.${showMethod.name}:${headerActions.size}:${rowActions.size}",
            "Old post/reel bottom sheet custom sheet shown source=model_rows " +
                "headers=${headerActions.joinToString("|") { it.optionName }} " +
                "rows=${rowActions.joinToString("|") { it.optionName }} " +
                "beforeRows=${oldPostReelBottomSheetRowDetails(context, originalRows).take(520)}"
        )
    }
    return shown
}


internal fun InstagramHooks.rewriteOldPostReelBottomSheetModel(
    context: Context,
    sheetModel: Any,
    showMethod: Method,
    logTimes: ConcurrentHashMap<String, Long>
): Boolean {
    val primaryList = oldPostReelPrimarySheetList(sheetModel) as? MutableList<Any?> ?: return false
    if (primaryList.isEmpty()) return false
    val actionLists = oldPostReelActionSheetLists(sheetModel)
    if (actionLists.isEmpty()) return false

    val originalSummary = oldPostReelSheetModelSummary(sheetModel)
    val existingHeaderLabels = oldPostReelHeaderLabels(context, actionLists)
    if (existingHeaderLabels.containsAll(listOf("share", "link", "save")) &&
        existingHeaderLabels.none { it == "qr code" || it.startsWith("qr code") }
    ) {
        return false
    }

    val originalRows = primaryList.toList()
    val used = Collections.newSetFromMap(IdentityHashMap<Any, Boolean>())
    fun label(row: Any?): String = oldPostReelSheetRowLabel(context, row).orEmpty()
    fun normalized(row: Any?): String = oldPostReelNormalizeSheetLabel(label(row))
    fun takeRow(predicate: (String) -> Boolean): Any? {
        val row = originalRows.firstOrNull { candidate ->
            candidate != null && candidate !in used && predicate(normalized(candidate))
        } ?: return null
        used += row
        return row
    }

    val share = takeRow { it == "share to" || it == "share" || it == "send to" }
    val link = takeRow { it == "copy link" || it == "link" || it == "copy fundraiser link" }
    val save = takeRow { it == "save" || it == "saved" || it == "unsave" }
    val iconRows = listOfNotNull(
        share?.let { OldPostReelHeaderRow(it, "Share") },
        link?.let { OldPostReelHeaderRow(it, "Link") },
        save?.let { OldPostReelHeaderRow(it, label(it).takeIf(String::isNotBlank) ?: "Save") }
    )
    if (iconRows.size < 3) {
        if (originalRows.any { row ->
                val name = normalized(row)
                name in setOf("qr code", "copy link", "share to", "save") ||
                    name.startsWith("why ") ||
                    name == "report"
            }
        ) {
            logOldPostReelBottomSheetRewrite(
                logTimes,
                "skip:${showMethod.declaringClass.name}.${showMethod.name}:${originalSummary.take(160)}",
                "Old post/reel bottom sheet restore skipped reason=missing_icon_rows method=${showMethod.declaringClass.name}.${showMethod.name} " +
                    "rows=${oldPostReelBottomSheetRowDetails(context, originalRows).take(420)}"
            )
        }
        return false
    }

    val actionHeader = actionLists.first()
    actionLists.forEach { it.clear() }
    val createdLabels = mutableListOf<String>()
    val headerClickFallbacks = LinkedHashMap<String, View.OnClickListener>()
    iconRows.forEach { header ->
        val row = header.row
        val rawListener = oldPostReelSheetRowClick(row) ?: return@forEach
        val optionName = oldPostReelSheetItemName(row).orEmpty()
        val listener = View.OnClickListener { view ->
            logOldPostReelBottomSheetRewrite(
                logTimes,
                "model_header_click:${showMethod.declaringClass.name}.${showMethod.name}:${header.label}:$optionName",
                "Old post/reel bottom sheet header click dispatch label=${header.label} option=$optionName " +
                    "method=${showMethod.declaringClass.name}.${showMethod.name}"
            )
            rawListener.onClick(view)
        }
        val icon = oldPostReelSheetRowIcon(row)
        val action = createOldPostReelHeaderAction(context, header.label, icon, listener) ?: return@forEach
        actionHeader.add(action)
        createdLabels += header.label
        headerClickFallbacks[oldPostReelNormalizeSheetLabel(header.label)] = listener
    }
    if (createdLabels.size < 3) {
        actionLists.forEach { it.clear() }
        return false
    }

    val orderedRows = mutableListOf<Any?>()
    fun addTaken(predicate: (String) -> Boolean): Any? =
        takeRow(predicate)?.also { orderedRows += it }

    addTaken { it == "download" }
    addTaken { it.startsWith("why ") || it == "why you're seeing this post" || it == "why you are seeing this post" }
    addTaken { it == "not interested" || it == "see fewer" || it == "see fewer like this" }
    addTaken { it == "interested" || it == "see more" || it == "see more like this" }
    addTaken { it == "about this account" }
    addTaken { it == "report" }
    val manageRow = addTaken {
        it == "manage content preferences" ||
            it == "manage suggested content" ||
            it == "see your algorithm"
    }
    val dividerClass = findFirstClass("X.0akQ", "X.C0akQ", "X.ORl", "X.C61862ORl")
    if (manageRow != null) {
        orderedRows.remove(manageRow)
        newOldPostReelDivider(dividerClass)?.let { orderedRows += it }
        orderedRows += manageRow
    }

    originalRows.forEach { row ->
        if (row == null || row in used) return@forEach
        val name = normalized(row)
        if (oldPostReelIsHeaderCandidateLabel(name) || oldPostReelIsNewContextMenuLabel(name) || name.isNotBlank()) used += row
    }

    primaryList.clear()
    primaryList.addAll(orderedRows)

    logOldPostReelBottomSheetRewrite(
        logTimes,
        "restore:${showMethod.declaringClass.name}.${showMethod.name}:${createdLabels.joinToString("|")}:${orderedRows.size}:${originalSummary.take(160)}",
        "Old post/reel bottom sheet icon rail restored method=${showMethod.declaringClass.name}.${showMethod.name} " +
            "icons=${createdLabels.joinToString("|")} manage=${manageRow != null} " +
            "beforeRows=${oldPostReelBottomSheetRowDetails(context, originalRows).take(420)} " +
            "after=${oldPostReelSheetModelSummary(sheetModel).take(360)}"
    )
    scheduleOldPostReelHeaderClickFallback(context, headerClickFallbacks)
    return true
}


internal fun InstagramHooks.createOldPostReelPostDownloadAction(
    context: Context,
    media: Any?,
    fallbackRoot: Any?,
    source: String,
    logStage: ((String, () -> String) -> Unit)? = null
): OldPostReelMenuAction? {
    if (!state.enablePostDownload || !shouldOfferDownloadContextMenu()) return null
    val resolvedMedia = media ?: findMediaObject(fallbackRoot)
    val offeredAtMs = SystemClock.elapsedRealtime()
    return OldPostReelMenuAction(
        optionName = "DOWNLOAD",
        label = "Download",
        icon = resolveMediaOptionDownloadIcon(context),
        listener = View.OnClickListener {
            val ageMs = SystemClock.elapsedRealtime() - offeredAtMs
            if (ageMs in 0L..120L) {
                logStage?.invoke("post_download_click_suppressed") {
                    "Old post/reel post download click suppressed source=$source reason=initial_more_tap_guard ageMs=$ageMs"
                }
                return@OnClickListener
            }
            logStage?.invoke("post_download_click") {
                "Old post/reel post download click source=$source media=${resolvedMedia?.javaClass?.name ?: "missing"}"
            }
            handlePostDownloadFromMedia(context, resolvedMedia, fallbackRoot)
        },
        enabled = true
    )
}


internal fun InstagramHooks.oldPostReelBottomSystemInset(activity: Activity): Int {
    val decor = activity.window?.decorView
    val inset = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        decor?.rootWindowInsets
            ?.getInsets(android.view.WindowInsets.Type.systemBars())
            ?.bottom ?: 0
    } else {
        @Suppress("DEPRECATION")
        decor?.rootWindowInsets?.systemWindowInsetBottom ?: 0
    }
    if (inset > 0) return inset
    val id = activity.resources.getIdentifier("navigation_bar_height", "dimen", "android")
    return if (id > 0) activity.resources.getDimensionPixelSize(id) else 0
}


internal fun InstagramHooks.showOldPostReelCustomContextMenu(
    context: Context,
    headerActions: List<OldPostReelMenuAction>,
    rowActions: List<OldPostReelMenuAction>,
    source: String,
    onShown: (() -> Unit)? = null,
    onDismissed: (() -> Unit)? = null
): Boolean {
    val activity = findActivity(context) ?: currentActivity
    if (activity == null || !isActivityUsable(activity)) {
        logInfo("Old post/reel custom context menu skipped reason=activity_missing source=$source")
        return false
    }
    val headers = headerActions
        .filter {
            val label = oldPostReelNormalizeSheetLabel(it.label)
            label != "qr code" && !oldPostReelIsNewContextMenuLabel(label)
        }
        .distinctBy { it.optionName.ifBlank { oldPostReelNormalizeSheetLabel(it.label) } }
        .take(3)
    val rows = rowActions
        .filter {
            val label = oldPostReelNormalizeSheetLabel(it.label)
            label != "qr code" && !oldPostReelIsNewContextMenuLabel(label)
        }
        .distinctBy { it.optionName.ifBlank { oldPostReelNormalizeSheetLabel(it.label) } }
    if (headers.isEmpty() && rows.isEmpty()) return false

    fun render(): Boolean {
        if (!isActivityUsable(activity)) return false
        val density = activity.resources.displayMetrics.density
        val dark = (activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val sheetBg = if (dark) Color.rgb(17, 24, 28) else Color.WHITE
        val tileBg = if (dark) Color.rgb(36, 40, 46) else Color.rgb(245, 245, 245)
        val rowDivider = if (dark) Color.rgb(37, 43, 48) else Color.rgb(219, 219, 219)
        val handleColor = if (dark) Color.rgb(168, 174, 180) else Color.rgb(150, 150, 150)
        val textPrimary = if (dark) Color.WHITE else Color.rgb(38, 38, 38)
        val textSecondary = if (dark) Color.rgb(245, 245, 245) else Color.rgb(38, 38, 38)
        val reportText = Color.rgb(237, 73, 86)
        val disabledText = if (dark) Color.rgb(120, 125, 130) else Color.rgb(145, 145, 145)
        val radius = 30f * density
        val bottomInset = oldPostReelBottomSystemInset(activity)
        val bottomPadding = (14 * density).roundToInt() + bottomInset
        val dialog = Dialog(activity, android.R.style.Theme_Translucent_NoTitleBar).apply {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
            setCancelable(true)
            setCanceledOnTouchOutside(true)
        }
        val root = FrameLayout(activity).apply {
            isClickable = true
            background = ColorDrawable(Color.TRANSPARENT)
        }
        val dimView = View(activity).apply {
            setBackgroundColor(Color.argb(82, 0, 0, 0))
            alpha = 0f
            isClickable = true
        }
        root.addView(dimView, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ))
        val sheet = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            isClickable = true
            background = GradientDrawable().apply {
                setColor(sheetBg)
                cornerRadii = floatArrayOf(radius, radius, radius, radius, 0f, 0f, 0f, 0f)
            }
            setPadding(0, (11 * density).roundToInt(), 0, bottomPadding)
            translationY = activity.resources.displayMetrics.heightPixels.toFloat()
        }
        val rowScroll = ScrollView(activity).apply {
            isFillViewport = false
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            clipToPadding = false
        }
        val rowContainer = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
        }

        var closing = false
        var dismissedCallbackSent = false
        fun notifyDismissed() {
            if (dismissedCallbackSent) return
            dismissedCallbackSent = true
            onDismissed?.invoke()
        }
        dialog.setOnDismissListener { notifyDismissed() }

        fun finishDismiss(afterDismiss: (() -> Unit)? = null) {
            runCatching { dialog.dismiss() }
            afterDismiss?.invoke()
        }

        fun dismissWithBottomSheetAnimation(afterDismiss: (() -> Unit)? = null) {
            if (closing) return
            closing = true
            val targetY = (sheet.height.takeIf { it > 0 } ?: activity.resources.displayMetrics.heightPixels).toFloat()
            runCatching {
                dimView.animate()
                    .alpha(0f)
                    .setDuration(130L)
                    .setInterpolator(android.view.animation.AccelerateInterpolator())
                    .start()
                sheet.animate()
                    .translationY(targetY)
                    .setDuration(170L)
                    .setInterpolator(android.view.animation.AccelerateInterpolator())
                    .withEndAction { finishDismiss(afterDismiss) }
                    .start()
            }.onFailure {
                finishDismiss(afterDismiss)
            }
        }

        dimView.setOnClickListener { dismissWithBottomSheetAnimation() }
        dialog.setOnKeyListener { _, keyCode, event ->
            if (keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                dismissWithBottomSheetAnimation()
                true
            } else {
                false
            }
        }

        fun invokeAction(action: OldPostReelMenuAction, clicked: View) {
            dismissWithBottomSheetAnimation {
                runCatching { action.listener.onClick(clicked) }
                    .onFailure { logError("Old post/reel custom context menu action failed option=${action.optionName} label=${action.label}", it) }
            }
        }

        fun displayLabel(action: OldPostReelMenuAction): String =
            when (action.optionName) {
                "WHY_AM_I_SEEING_THIS" -> "Why you're seeing this post"
                "MANAGE_SUGGESTED_CONTENT", "MANAGE_SUGGESTED_CONTENT_CARRERA", "SEE_YOUR_ALGORITHM" -> "Manage content preferences"
                else -> action.label
            }

        fun fallbackIconFor(action: OldPostReelMenuAction): Int =
            when (action.optionName) {
                "SHARE_LINK", "SHARE" -> android.R.drawable.ic_menu_share
                "COPY_LINK", "COPY_FUNDRAISER_LINK" -> android.R.drawable.ic_menu_upload
                "SAVE", "UNSAVE" -> android.R.drawable.ic_menu_save
                "WHY_AM_I_SEEING_THIS" -> android.R.drawable.ic_menu_info_details
                "ABOUT_THIS_ACCOUNT" -> android.R.drawable.ic_menu_myplaces
                "REPORT" -> android.R.drawable.ic_dialog_alert
                "MANAGE_SUGGESTED_CONTENT", "MANAGE_SUGGESTED_CONTENT_CARRERA", "SEE_YOUR_ALGORITHM" -> android.R.drawable.ic_menu_manage
                "DOWNLOAD" -> android.R.drawable.stat_sys_download_done
                else -> 0
            }

        fun customLineIconFor(action: OldPostReelMenuAction, color: Int): Drawable? =
            when (action.optionName) {
                "NOT_INTERESTED", "SEE_FEWER", "SEE_FEWER_CONNECTED" -> OldPostReelLineIconDrawable(
                    OldPostReelLineIconDrawable.TYPE_EYE_SLASH,
                    color
                )
                "INTERESTED", "SEE_MORE" -> OldPostReelLineIconDrawable(
                    OldPostReelLineIconDrawable.TYPE_EYE,
                    color
                )
                else -> null
            }

        fun addIconView(parent: ViewGroup, action: OldPostReelMenuAction, sizeDp: Int, color: Int) {
            customLineIconFor(action, color)?.let { drawable ->
                parent.addView(ImageView(activity).apply {
                    setImageDrawable(drawable)
                    scaleType = ImageView.ScaleType.CENTER_INSIDE
                }, FrameLayout.LayoutParams((sizeDp * density).roundToInt(), (sizeDp * density).roundToInt(), Gravity.CENTER))
                return
            }
            val resId = action.icon.takeIf { it != 0 } ?: fallbackIconFor(action)
            if (resId != 0) {
                parent.addView(ImageView(activity).apply {
                    runCatching { setImageResource(resId) }
                        .onFailure {
                            val fallback = fallbackIconFor(action)
                            if (fallback != 0) runCatching { setImageResource(fallback) }
                        }
                    setColorFilter(color)
                    scaleType = ImageView.ScaleType.CENTER_INSIDE
                }, FrameLayout.LayoutParams((sizeDp * density).roundToInt(), (sizeDp * density).roundToInt(), Gravity.CENTER))
            } else {
                parent.addView(TextView(activity).apply {
                    text = displayLabel(action).take(1)
                    setTextColor(color)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, (sizeDp * 0.65f).coerceAtLeast(14f))
                    typeface = Typeface.DEFAULT_BOLD
                    gravity = Gravity.CENTER
                }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            }
        }

        sheet.addView(View(activity).apply {
            background = roundedDrawable(handleColor, 2f)
        }, LinearLayout.LayoutParams((44 * density).roundToInt(), (4 * density).roundToInt()).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            bottomMargin = (18 * density).roundToInt()
        })

        if (headers.isNotEmpty()) {
            val header = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                setPadding((28 * density).roundToInt(), 0, (28 * density).roundToInt(), (14 * density).roundToInt())
            }
            headers.forEach { action ->
                val item = LinearLayout(activity).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    alpha = if (action.enabled) 1f else 0.45f
                    isEnabled = action.enabled
                    isClickable = action.enabled
                    setOnClickListener { if (action.enabled) invokeAction(action, it) }
                }
                val iconFrame = FrameLayout(activity).apply {
                    background = roundedDrawable(tileBg, 20f)
                }
                addIconView(iconFrame, action, 28, if (action.enabled) textPrimary else disabledText)
                item.addView(iconFrame, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (56 * density).roundToInt()).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                })
                item.addView(TextView(activity).apply {
                    text = displayLabel(action)
                    setTextColor(if (action.enabled) textPrimary else disabledText)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                    gravity = Gravity.CENTER
                    maxLines = 1
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = (8 * density).roundToInt()
                })
                header.addView(item, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    leftMargin = (5 * density).roundToInt()
                    rightMargin = (5 * density).roundToInt()
                })
            }
            sheet.addView(header)
        }

        rows.forEach { action ->
            if (action.dividerBefore) {
                rowContainer.addView(View(activity).apply { setBackgroundColor(rowDivider) }, LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    1
                ).apply {
                    topMargin = (6 * density).roundToInt()
                    bottomMargin = (6 * density).roundToInt()
                })
            }
            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                alpha = if (action.enabled) 1f else 0.45f
                isEnabled = action.enabled
                isClickable = action.enabled
                setPadding((24 * density).roundToInt(), 0, (28 * density).roundToInt(), 0)
                setOnClickListener { if (action.enabled) invokeAction(action, it) }
            }
            val rowIcon = FrameLayout(activity)
            addIconView(rowIcon, action, 26, if (action.destructive) reportText else textPrimary)
            row.addView(rowIcon, LinearLayout.LayoutParams((34 * density).roundToInt(), ViewGroup.LayoutParams.MATCH_PARENT).apply {
                rightMargin = (16 * density).roundToInt()
            })
            row.addView(TextView(activity).apply {
                text = displayLabel(action)
                setTextColor(if (action.destructive) reportText else if (action.enabled) textSecondary else disabledText)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
                gravity = Gravity.CENTER_VERTICAL
                maxLines = 2
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
            rowContainer.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (60 * density).roundToInt()))
        }
        if (rows.isNotEmpty()) {
            rowScroll.addView(rowContainer, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ))
            sheet.addView(rowScroll, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ))
        }

        root.addView(sheet, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM
        ))
        dialog.setContentView(root)
        return runCatching {
            dialog.show()
            dialog.window?.let { window ->
                window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
                window.setGravity(Gravity.BOTTOM)
                window.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
                window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                val attrs = window.attributes
                attrs.dimAmount = 0f
                window.attributes = attrs
            }
            sheet.post {
                if (!dialog.isShowing || closing) return@post
                val rootHeight = root.height.takeIf { it > 0 } ?: activity.resources.displayMetrics.heightPixels
                val maxSheetHeight = (rootHeight - (24 * density).roundToInt()).coerceAtLeast((280 * density).roundToInt())
                val sheetHeight = sheet.height.takeIf { it > 0 } ?: sheet.measuredHeight
                val scrollHeight = rowScroll.height.takeIf { it > 0 } ?: rowScroll.measuredHeight
                if (sheetHeight > maxSheetHeight && scrollHeight > 0) {
                    val fixedHeight = (sheetHeight - scrollHeight).coerceAtLeast(0)
                    val maxRowsHeight = (maxSheetHeight - fixedHeight)
                        .coerceAtLeast((180 * density).roundToInt())
                        .coerceAtMost(scrollHeight)
                    val params = rowScroll.layoutParams as? LinearLayout.LayoutParams
                    if (params != null && params.height != maxRowsHeight) {
                        params.height = maxRowsHeight
                        rowScroll.layoutParams = params
                        rowScroll.requestLayout()
                    }
                }
                dimView.animate()
                    .alpha(1f)
                    .setDuration(120L)
                    .setInterpolator(android.view.animation.DecelerateInterpolator())
                    .start()
                sheet.animate()
                    .translationY(0f)
                    .setDuration(220L)
                    .setInterpolator(android.view.animation.DecelerateInterpolator())
                    .start()
            }
            logInfo(
                "Old post/reel custom context menu shown source=$source " +
                    "headers=${headers.joinToString("|") { it.optionName.ifBlank { it.label } }} " +
                    "rows=${rows.joinToString("|") { it.optionName.ifBlank { it.label } }}"
            )
            onShown?.invoke()
            true
        }.onFailure {
            notifyDismissed()
            logError("Failed showing old post/reel custom context menu source=$source", it)
        }.getOrDefault(false)
    }

    return if (Looper.myLooper() == Looper.getMainLooper()) {
        render()
    } else {
        mainHandler.post { render() }
        true
    }
}


internal fun InstagramHooks.tryShowOldPostReelPreemptiveCustomMediaOverflow(
    context: Context,
    media: Any,
    mediaState: Any,
    helper: Any,
    helperClass: Class<*>,
    createHelpers: List<Method>,
    filterList: Collection<*>?,
    mediaIndex: Int,
    includeSelfOptions: Boolean,
    optionClass: Class<*>,
    mediaOverflowLooksReel: Boolean,
    key: String,
    logMediaOverflowStage: (String, () -> String) -> Unit
): Boolean {
    val startedAtMs = SystemClock.elapsedRealtime()
    val filterOptionNames = filterList.orEmpty().mapTo(LinkedHashSet()) { it?.toString().orEmpty() }
    val failures = mutableListOf<String>()

    fun optionByName(name: String): Any? =
        optionClass.enumConstants?.firstOrNull { it.toString() == name }

    fun iconDrawable(option: Any?): Int =
        runCatching { option?.javaClass?.getMethod("getIconDrawable")?.invoke(option) as? Int ?: 0 }.getOrDefault(0)

    fun preferredOptionName(names: List<String>): String? =
        names.firstOrNull { it in filterOptionNames && optionByName(it) != null }
            ?: names.firstOrNull { optionByName(it) != null }

    fun resolveOverflowForClick(names: List<String>, stageName: String): Pair<Any, List<Any>>? {
        for (candidate in createHelpers) {
            val candidateHelper = runCatching {
                candidate.invoke(null, media, mediaState, helper, mediaIndex, includeSelfOptions)
            }.onFailure {
                failures += "click_factory_failed:${candidate.name}:${it.javaClass.simpleName}"
            }.getOrNull() ?: continue
            val allMows = oldPostReelMediaOverflowMows(candidateHelper, null)
            val filteredMows = oldPostReelMediaOverflowMows(candidateHelper, filterList)
            val allOptionNames = allMows.mapNotNull(::oldPostReelMowOptionName)
            val filteredOptionNames = filteredMows.mapNotNull(::oldPostReelMowOptionName)
            val mows = if (allOptionNames.any { it in names }) allMows else filteredMows
            if (mows.isNotEmpty() || allMows.isNotEmpty()) {
                logMediaOverflowStage("preemptive click helper:$stageName") {
                    "factory=${candidate.name}:${candidateHelper.javaClass.name} " +
                        "all=${allOptionNames.joinToString("|").take(420)} " +
                        "filtered=${filteredOptionNames.joinToString("|").take(420)}"
                }
                return candidateHelper to mows.ifEmpty { allMows }
            }
        }
        failures += "click_helper_missing:$stageName"
        return null
    }

    fun clickForOptions(names: List<String>, stageName: String): View.OnClickListener? {
        if (names.none { optionByName(it) != null }) {
            failures += "option_missing:$stageName:${names.joinToString("|")}"
            return null
        }
        return View.OnClickListener { clicked ->
            val clickStartedAtMs = SystemClock.elapsedRealtime()
            logMediaOverflowStage("preemptive click dispatch:$stageName") {
                "options=${names.joinToString("|")}"
            }
            val resolved = resolveOverflowForClick(names, stageName)
            if (resolved == null) {
                logMediaOverflowStage("preemptive click skipped:$stageName") {
                    "reason=helper_missing failures=${failures.joinToString("|").take(500)}"
                }
                return@OnClickListener
            }
            val (resolvedOverflowHelper, mows) = resolved
            val mow = names.firstNotNullOfOrNull { wanted ->
                mows.firstOrNull { oldPostReelMowOptionName(it) == wanted }
            }
            val optionName = mow?.let(::oldPostReelMowOptionName)
                ?: preferredOptionName(names)
                ?: names.first()
            val option = mow?.let(::oldPostReelMowOptionValue) ?: optionByName(optionName)
            val directClickMethod = oldPostReelMediaOverflowOptionHandler(resolvedOverflowHelper, optionClass)
            if (option != null && directClickMethod != null) {
                runCatching {
                    directClickMethod.invoke(resolvedOverflowHelper, option)
                }.onSuccess {
                    logMediaOverflowStage("preemptive click complete:$optionName") {
                        "path=direct handler=${directClickMethod.declaringClass.name}.${directClickMethod.name} " +
                            "elapsed=${SystemClock.elapsedRealtime() - clickStartedAtMs}ms"
                    }
                }.onFailure { throwable ->
                    logError("Old post/reel preemptive direct click failed option=$optionName", throwable)
                }
                return@OnClickListener
            }

            val clickClass = findFirstClass("X.0RDY", "X.C0RDY", "X.AzB", "X.ViewOnClickListenerC27986AzB")
            val clickCtor = clickClass?.declaredConstructors?.firstOrNull { ctor ->
                ctor.parameterTypes.size == 3 && ctor.parameterTypes[0] == java.lang.Integer.TYPE
            }?.apply { isAccessible = true }
            if (mow != null && clickCtor != null) {
                runCatching {
                    (clickCtor.newInstance(39, mow, resolvedOverflowHelper) as? View.OnClickListener)?.onClick(clicked)
                }.onSuccess {
                    logMediaOverflowStage("preemptive click complete:$optionName") {
                        "path=legacy handler=${clickClass.name} elapsed=${SystemClock.elapsedRealtime() - clickStartedAtMs}ms"
                    }
                }.onFailure { throwable ->
                    logError("Old post/reel preemptive legacy click failed option=$optionName", throwable)
                }
            } else {
                logMediaOverflowStage("preemptive click skipped:$optionName") {
                    "reason=handler_missing direct=${directClickMethod != null} legacy=${clickCtor != null} mow=${mow != null}"
                }
            }
        }
    }

    fun action(
        names: List<String>,
        label: String,
        destructive: Boolean = false,
        dividerBefore: Boolean = false
    ): OldPostReelMenuAction? {
        val optionName = preferredOptionName(names) ?: names.firstOrNull()
            ?: return null
        val listener = clickForOptions(names, label) ?: return null
        return OldPostReelMenuAction(
            optionName = optionName,
            label = label,
            icon = iconDrawable(optionByName(optionName)),
            listener = listener,
            destructive = destructive,
            enabled = true,
            dividerBefore = dividerBefore
        )
    }

    val headerActions = listOfNotNull(
        action(listOf("SHARE_LINK", "SHARE"), "Share"),
        action(listOf("COPY_LINK", "COPY_FUNDRAISER_LINK"), "Link"),
        action(listOf("SAVE", "UNSAVE"), "Save")
    )
    val rowActions = mutableListOf<OldPostReelMenuAction>()
    if (mediaOverflowLooksReel && (state.enableReelDownload || state.enableReelThumbnailDownload) && shouldOfferDownloadContextMenu()) {
        val activity = findActivity(context) ?: currentActivity
        if (activity != null && isActivityUsable(activity)) {
            val offeredAtMs = SystemClock.elapsedRealtime()
            rowActions += OldPostReelMenuAction(
                optionName = "DOWNLOAD",
                label = "Download",
                icon = resolveMediaOptionDownloadIcon(context),
                listener = View.OnClickListener {
                    val ageMs = SystemClock.elapsedRealtime() - offeredAtMs
                    if (ageMs in 0L..120L) {
                        logMediaOverflowStage("preemptive download click suppressed") {
                            "reason=initial_more_tap_guard ageMs=$ageMs"
                        }
                        return@OnClickListener
                    }
                    handleReelDownloadClick(activity, media, helper)
                }
            )
            logDownloadControlGate("reel_preemptive_row", "offered")
        }
    } else if (!mediaOverflowLooksReel && state.enablePostDownload && shouldOfferDownloadContextMenu()) {
        createOldPostReelPostDownloadAction(
            context = context,
            media = media,
            fallbackRoot = helper,
            source = "preemptive:$key",
            logStage = logMediaOverflowStage
        )?.let {
            rowActions += it
            logDownloadControlGate("post_preemptive_row", "offered")
        }
    }
    action(listOf("WHY_AM_I_SEEING_THIS"), "Why you're seeing this post")?.let { rowActions += it }
    action(listOf("NOT_INTERESTED", "SEE_FEWER", "SEE_FEWER_CONNECTED"), "Not interested")?.let { rowActions += it }
    action(listOf("INTERESTED", "SEE_MORE"), "Interested")?.let { rowActions += it }
    if (!mediaOverflowLooksReel) {
        action(listOf("ABOUT_THIS_ACCOUNT"), "About this account")?.let { rowActions += it }
    }
    action(listOf("REPORT"), "Report", destructive = true)?.let { rowActions += it }
    action(
        listOf("MANAGE_SUGGESTED_CONTENT", "MANAGE_SUGGESTED_CONTENT_CARRERA", "SEE_YOUR_ALGORITHM"),
        "Manage content preferences",
        dividerBefore = rowActions.isNotEmpty()
    )?.let { rowActions += it }

    if (headerActions.size < 3 || rowActions.isEmpty()) {
        logMediaOverflowStage("preemptive custom skipped") {
            "reason=incomplete headers=${headerActions.map { it.optionName }.joinToString("|")} " +
                "rows=${rowActions.map { it.optionName }.joinToString("|")} failures=${failures.joinToString("|").take(500)}"
        }
        return false
    }

    val shown = showOldPostReelCustomContextMenu(context, headerActions, rowActions, "preemptive:$key")
    if (shown) {
        logMediaOverflowStage("preemptive custom shown") {
            "elapsed=${SystemClock.elapsedRealtime() - startedAtMs}ms " +
                "headers=${headerActions.joinToString("|") { it.optionName }} " +
                "rows=${rowActions.joinToString("|") { it.optionName }} " +
                "helperClass=${helperClass.name}"
        }
    }
    return shown
}


internal fun InstagramHooks.tryShowOldPostReelFastCustomMediaOverflow(
    context: Context,
    media: Any,
    helper: Any,
    helperClass: Class<*>,
    overflowHelper: Any,
    mows: List<Any>,
    optionNames: List<String>,
    optionClass: Class<*>,
    directClickMethod: Method?,
    clickCtor: Constructor<*>?,
    manageClickCtor: Constructor<*>?,
    mediaOverflowLooksReel: Boolean,
    key: String,
    logMediaOverflowStage: (String, () -> String) -> Unit
): Boolean {
    val startedAtMs = SystemClock.elapsedRealtime()
    val headerActions = mutableListOf<OldPostReelMenuAction>()
    val rowActions = mutableListOf<OldPostReelMenuAction>()
    val headerKeys = LinkedHashSet<String>()
    val rowKeys = LinkedHashSet<String>()
    val used = LinkedHashSet<Any>()
    val failures = mutableListOf<String>()

    fun optionByName(name: String): Any? =
        optionClass.enumConstants?.firstOrNull { it.toString() == name }

    fun iconDrawable(option: Any?): Int =
        runCatching { option?.javaClass?.getMethod("getIconDrawable")?.invoke(option) as? Int ?: 0 }.getOrDefault(0)

    fun customActionKey(action: OldPostReelMenuAction): String =
        action.optionName.ifBlank { oldPostReelNormalizeSheetLabel(action.label) }

    fun rememberHeader(action: OldPostReelMenuAction) {
        if (headerKeys.add(customActionKey(action))) headerActions += action
    }

    fun rememberRow(action: OldPostReelMenuAction) {
        if (rowKeys.add(customActionKey(action))) rowActions += action
    }

    fun clickFor(mow: Any): View.OnClickListener? {
        val option = oldPostReelMowOptionValue(mow)
        val optionName = option?.toString() ?: oldPostReelMowOptionName(mow).orEmpty()
        if (option != null && directClickMethod != null) {
            return View.OnClickListener {
                logMediaOverflowStage("fast click dispatch:$optionName") {
                    "path=direct handler=${directClickMethod.declaringClass.name}.${directClickMethod.name} option=$optionName"
                }
                runCatching {
                    directClickMethod.invoke(overflowHelper, option)
                }.onSuccess {
                    logMediaOverflowStage("fast click complete:$optionName") {
                        "path=direct handler=${directClickMethod.declaringClass.name}.${directClickMethod.name} option=$optionName"
                    }
                }.onFailure { throwable ->
                    logError("Old post/reel fast custom direct click failed option=$optionName", throwable)
                }
            }
        }

        val ctor = clickCtor ?: run {
            failures += "click_missing:$optionName"
            return null
        }
        return runCatching { ctor.newInstance(39, mow, overflowHelper) as? View.OnClickListener }
            .map { original ->
                original?.let {
                    View.OnClickListener { view ->
                        logMediaOverflowStage("fast click dispatch:$optionName") {
                            "path=legacy handler=${it.javaClass.name} option=$optionName"
                        }
                        it.onClick(view)
                    }
                }
            }
            .onFailure { failures += "legacy_click_failed:$optionName:${it.javaClass.simpleName}" }
            .getOrNull()
    }

    fun clickForOption(optionName: String): View.OnClickListener? {
        val option = optionByName(optionName) ?: return null.also { failures += "option_missing:$optionName" }
        val direct = directClickMethod ?: return null.also { failures += "direct_click_missing:$optionName" }
        return View.OnClickListener {
            logMediaOverflowStage("fast click dispatch:$optionName") {
                "path=direct_fallback handler=${direct.declaringClass.name}.${direct.name} option=$optionName"
            }
            runCatching {
                direct.invoke(overflowHelper, option)
            }.onSuccess {
                logMediaOverflowStage("fast click complete:$optionName") {
                    "path=direct_fallback handler=${direct.declaringClass.name}.${direct.name} option=$optionName"
                }
            }.onFailure { throwable ->
                logError("Old post/reel fast custom fallback click failed option=$optionName", throwable)
            }
        }
    }

    fun findMow(vararg names: String): Any? =
        names.firstNotNullOfOrNull { wanted ->
            mows.firstOrNull { mow -> mow !in used && oldPostReelMowOptionName(mow) == wanted }
        }?.also { used += it }

    fun addHeader(mow: Any?, label: String): Boolean {
        mow ?: return false
        val optionName = oldPostReelMowOptionName(mow) ?: return false.also { failures += "header_option_missing:$label" }
        val listener = clickFor(mow) ?: return false
        val option = optionByName(optionName)
        rememberHeader(
            OldPostReelMenuAction(
                optionName = optionName,
                label = label,
                icon = oldPostReelIconForMow(helperClass, mow, option) ?: iconDrawable(option),
                listener = listener,
                enabled = true
            )
        )
        return true
    }

    fun addRowForMow(mow: Any?, forcedLabel: String? = null, dividerBefore: Boolean = false): Boolean {
        mow ?: return false
        val optionName = oldPostReelMowOptionName(mow) ?: return false.also { failures += "row_option_missing:${mow.javaClass.name}" }
        val listener = clickFor(mow) ?: return false
        val option = optionByName(optionName)
        val label = forcedLabel ?: oldPostReelMowText(mow) ?: oldPostReelLabelForOption(optionName)
        val destructive = optionName in setOf("REPORT", "DELETE", "DELETE_NOW") || optionName.contains("REMOVE")
        rememberRow(
            OldPostReelMenuAction(
                optionName = optionName,
                label = label,
                icon = oldPostReelIconForMow(helperClass, mow, option) ?: iconDrawable(option),
                listener = listener,
                destructive = destructive,
                enabled = true,
                dividerBefore = dividerBefore
            )
        )
        return true
    }

    fun addRowForOption(optionName: String, label: String, dividerBefore: Boolean = false): Boolean {
        val listener = clickForOption(optionName) ?: return false
        val option = optionByName(optionName)
        val destructive = optionName in setOf("REPORT", "DELETE", "DELETE_NOW") || optionName.contains("REMOVE")
        rememberRow(
            OldPostReelMenuAction(
                optionName = optionName,
                label = label,
                icon = iconDrawable(option),
                listener = listener,
                destructive = destructive,
                enabled = true,
                dividerBefore = dividerBefore
            )
        )
        return true
    }

    fun isDownloadMow(mow: Any): Boolean {
        val optionName = oldPostReelMowOptionName(mow).orEmpty()
        val normalizedOption = optionName.lowercase(Locale.US)
        val label = oldPostReelNormalizeSheetLabel(oldPostReelMowText(mow).orEmpty())
        return optionName == "DOWNLOAD" ||
            normalizedOption == "download" ||
            normalizedOption == "upload" ||
            optionName == "0LtM" ||
            label == "download"
    }

    fun findDownloadMow(): Any? =
        mows.firstOrNull { mow -> mow !in used && isDownloadMow(mow) }?.also { used += it }

    fun addExplicitReelDownloadRow(): Boolean {
        if (!mediaOverflowLooksReel || (!state.enableReelDownload && !state.enableReelThumbnailDownload)) return false
        if (!shouldOfferDownloadContextMenu()) {
            logDownloadControlGate("reel_classic_fast_row", "suppressed")
            return false
        }
        val activity = findActivity(context) ?: currentActivity
        if (activity == null || activity.isFinishing || activity.isDestroyed) {
            failures += "reel_download_activity_missing"
            return false
        }
        val offeredAtMs = SystemClock.elapsedRealtime()
        val listener = View.OnClickListener {
            val ageMs = SystemClock.elapsedRealtime() - offeredAtMs
            if (ageMs in 0L..120L) {
                logMediaOverflowStage("fast download click suppressed") {
                    "reason=initial_more_tap_guard ageMs=$ageMs"
                }
                return@OnClickListener
            }
            handleReelDownloadClick(activity, media, helper)
        }
        rememberRow(
            OldPostReelMenuAction(
                optionName = "DOWNLOAD",
                label = "Download",
                icon = resolveMediaOptionDownloadIcon(context),
                listener = listener
            )
        )
        logDownloadControlGate("reel_classic_fast_row", "offered")
        return true
    }

    fun addExplicitPostDownloadRow(): Boolean {
        if (mediaOverflowLooksReel || !state.enablePostDownload) return false
        if (!shouldOfferDownloadContextMenu()) {
            logDownloadControlGate("post_classic_fast_row", "suppressed")
            return false
        }
        val action = createOldPostReelPostDownloadAction(
            context = context,
            media = media,
            fallbackRoot = helper,
            source = "fast:$key",
            logStage = logMediaOverflowStage
        ) ?: return false.also { failures += "post_download_action_missing" }
        rememberRow(action)
        logDownloadControlGate("post_classic_fast_row", "offered")
        return true
    }

    addHeader(findMow("SHARE_LINK", "SHARE"), "Share")
    addHeader(findMow("COPY_LINK", "COPY_FUNDRAISER_LINK"), "Link")
    val save = findMow("SAVE", "UNSAVE")
    addHeader(save, save?.let(::oldPostReelMowText) ?: "Save")

    if (mediaOverflowLooksReel) {
        val nativeDownloadMows = mows.filter { mow -> mow !in used && isDownloadMow(mow) }
        used.addAll(nativeDownloadMows)
        if (nativeDownloadMows.isNotEmpty()) {
            logMediaOverflowStage("fast native download suppressed") {
                "reason=avoid_open_tap_auto_download options=${nativeDownloadMows.mapNotNull(::oldPostReelMowOptionName).joinToString("|")} " +
                    "labels=${nativeDownloadMows.mapNotNull(::oldPostReelMowText).joinToString("|")}"
            }
        }
        addExplicitReelDownloadRow()
    } else {
        if (!addRowForMow(findDownloadMow(), "Download")) {
            addExplicitPostDownloadRow()
        }
    }

    addRowForMow(findMow("WHY_AM_I_SEEING_THIS"), "Why you're seeing this post") ||
        addRowForOption("WHY_AM_I_SEEING_THIS", "Why you're seeing this post")
    addRowForMow(findMow("NOT_INTERESTED", "SEE_FEWER", "SEE_FEWER_CONNECTED"))
    addRowForMow(findMow("INTERESTED", "SEE_MORE"))
    addRowForMow(findMow("ABOUT_THIS_ACCOUNT"))
    addRowForMow(findMow("REPORT"))

    val manageMow = findMow("MANAGE_SUGGESTED_CONTENT_CARRERA", "MANAGE_SUGGESTED_CONTENT", "SEE_YOUR_ALGORITHM")
    val shouldAddManage = optionNames.any { it in setOf("WHY_AM_I_SEEING_THIS", "SEE_FEWER", "SEE_MORE", "NOT_INTERESTED", "INTERESTED") }
    if (manageMow != null) {
        addRowForMow(manageMow, "Manage content preferences", dividerBefore = rowActions.isNotEmpty())
    } else if (shouldAddManage && manageClickCtor != null) {
        val manageOption = optionByName("MANAGE_SUGGESTED_CONTENT_CARRERA") ?: optionByName("MANAGE_SUGGESTED_CONTENT")
        val manageListener = runCatching { manageClickCtor.newInstance(helper, 20) as? View.OnClickListener }.getOrNull()
        if (manageListener != null) {
            rememberRow(
                OldPostReelMenuAction(
                    optionName = "MANAGE_SUGGESTED_CONTENT",
                    label = "Manage content preferences",
                    icon = iconDrawable(manageOption),
                    listener = manageListener,
                    dividerBefore = rowActions.isNotEmpty()
                )
            )
        }
    }

    val suppressed = RESTORE_OLD_CONTEXT_MENU_SUPPRESSED_OPTION_NAMES + setOf(
        "META_AI_DEP_ASK",
        "CONTENT_DEEP_DIVE",
        "SHARE_LINK",
        "SHARE",
        "COPY_LINK",
        "COPY_FUNDRAISER_LINK",
        "SAVE",
        "UNSAVE",
        "DOWNLOAD",
        "QR_CODE",
        "MANAGE_SUGGESTED_CONTENT",
        "MANAGE_SUGGESTED_CONTENT_CARRERA",
        "SEE_YOUR_ALGORITHM"
    )
    val extraSuppressedOptions = mows.filter { mow ->
        mow !in used &&
            !(mediaOverflowLooksReel && isDownloadMow(mow)) &&
            oldPostReelMowOptionName(mow)?.let { it !in suppressed } == true
    }.mapNotNull(::oldPostReelMowOptionName)
    if (extraSuppressedOptions.isNotEmpty()) {
        logMediaOverflowStage("fast extra rows suppressed") {
            "reason=match_classic_target options=${extraSuppressedOptions.joinToString("|").take(240)}"
        }
    }

    if (headerActions.size < 3 || rowActions.isEmpty()) {
        logMediaOverflowStage("fast custom skipped") {
            "reason=incomplete headers=${headerActions.map { it.optionName }.joinToString("|")} " +
                "rows=${rowActions.map { it.optionName }.joinToString("|")} failures=${failures.joinToString("|").take(700)}"
        }
        return false
    }

    val shown = showOldPostReelCustomContextMenu(context, headerActions, rowActions, "fast:$key")
    if (shown) {
        logMediaOverflowStage("fast custom shown") {
            "elapsed=${SystemClock.elapsedRealtime() - startedAtMs}ms " +
                "headers=${headerActions.map { it.optionName }.joinToString("|")} " +
                "rows=${rowActions.map { it.optionName }.joinToString("|")} " +
                "failures=${failures.joinToString("|").take(500)}"
        }
    }
    return shown
}


internal fun InstagramHooks.oldPostReelActionSheetLists(sheetModel: Any): List<MutableList<Any?>> {
    return oldPostReelDeclaredFieldsInHierarchy(sheetModel.javaClass)
        .filterNot { Modifier.isStatic(it.modifiers) }
        .filter { java.util.List::class.java.isAssignableFrom(it.type) && !java.util.LinkedList::class.java.isAssignableFrom(it.type) }
        .mapNotNull { field ->
            runCatching {
                field.isAccessible = true
                @Suppress("UNCHECKED_CAST")
                field.get(sheetModel) as? MutableList<Any?>
            }.getOrNull()
        }
}


internal fun InstagramHooks.oldPostReelHeaderLabels(context: Context, actionLists: List<List<Any?>>): List<String> =
    actionLists.flatten().mapNotNull { oldPostReelSheetRowLabel(context, it) }
        .map(::oldPostReelNormalizeSheetLabel)


internal fun InstagramHooks.oldPostReelSheetRowLabel(context: Context, item: Any?): String? {
    if (item == null) return null
    val fields = oldPostReelDeclaredFieldsInHierarchy(item.javaClass)
        .filterNot { Modifier.isStatic(it.modifiers) }
        .onEach { it.isAccessible = true }
    val stringFieldNames = listOf("A08", "A0B", "A05", "A0A", "A06", "A07", "A0C", "A0D")
    stringFieldNames.forEach { name ->
        fields.firstOrNull { it.name == name && CharSequence::class.java.isAssignableFrom(it.type) }?.let { field ->
            val value = runCatching { field.get(item) as? CharSequence }.getOrNull()?.toString()
            if (!value.isNullOrBlank()) return value
        }
    }
    val resourceFieldNames = listOf("A03", "A07")
    resourceFieldNames.forEach { name ->
        fields.firstOrNull { it.name == name && it.type == java.lang.Integer.TYPE }?.let { field ->
            val resId = runCatching { field.getInt(item) }.getOrDefault(0)
            if (resId > 0) {
                val value = runCatching { context.getString(resId) }.getOrNull()
                if (!value.isNullOrBlank()) return value
            }
        }
    }
    return oldPostReelSheetItemName(item)
}


internal fun InstagramHooks.oldPostReelNormalizeSheetLabel(label: String): String =
    label.replace('\n', ' ')
        .replace('\r', ' ')
        .trim()
        .lowercase(Locale.US)
        .replace(Regex("\\s+"), " ")


internal fun InstagramHooks.oldPostReelSheetRowIcon(item: Any?): Int {
    if (item == null) return 0
    val fields = oldPostReelDeclaredFieldsInHierarchy(item.javaClass)
        .filterNot { Modifier.isStatic(it.modifiers) }
        .onEach { it.isAccessible = true }
    listOf("A01", "A06").forEach { name ->
        fields.firstOrNull { it.name == name && it.type == java.lang.Integer.TYPE }?.let { field ->
            val value = runCatching { field.getInt(item) }.getOrDefault(0)
            if (value > 0) return value
        }
    }
    return 0
}


internal fun InstagramHooks.oldPostReelSheetRowClick(item: Any?): View.OnClickListener? {
    if (item == null) return null
    return oldPostReelDeclaredFieldsInHierarchy(item.javaClass)
        .filterNot { Modifier.isStatic(it.modifiers) }
        .firstNotNullOfOrNull { field ->
            if (!View.OnClickListener::class.java.isAssignableFrom(field.type)) return@firstNotNullOfOrNull null
            runCatching {
                field.isAccessible = true
                field.get(item) as? View.OnClickListener
            }.getOrNull()
        }
}


internal fun InstagramHooks.oldPostReelSetSheetRowLabel(item: Any?, label: String): Boolean {
    if (item == null) return false
    var changed = false
    oldPostReelDeclaredFieldsInHierarchy(item.javaClass)
        .filterNot { Modifier.isStatic(it.modifiers) }
        .filter { CharSequence::class.java.isAssignableFrom(it.type) }
        .forEach { field ->
            runCatching {
                field.isAccessible = true
                field.set(item, label)
                changed = true
            }
        }
    return changed
}


internal fun InstagramHooks.oldPostReelSetSheetRowIcon(item: Any?, icon: Int): Boolean {
    if (item == null || icon <= 0) return false
    var changed = false
    oldPostReelDeclaredFieldsInHierarchy(item.javaClass)
        .filterNot { Modifier.isStatic(it.modifiers) }
        .filter { it.type == java.lang.Integer.TYPE && it.name in setOf("A01", "A06") }
        .forEach { field ->
            runCatching {
                field.isAccessible = true
                field.setInt(item, icon)
                changed = true
            }
        }
    return changed
}


internal fun InstagramHooks.oldPostReelSetSheetRowClick(item: Any?, listener: View.OnClickListener): Boolean {
    if (item == null) return false
    var changed = false
    oldPostReelDeclaredFieldsInHierarchy(item.javaClass)
        .filterNot { Modifier.isStatic(it.modifiers) }
        .filter { View.OnClickListener::class.java.isAssignableFrom(it.type) }
        .forEach { field ->
            runCatching {
                field.isAccessible = true
                field.set(item, listener)
                changed = true
            }
        }
    return changed
}


internal fun InstagramHooks.oldPostReelIsHeaderCandidateLabel(label: String): Boolean =
    label in setOf("share", "share to", "send to", "copy link", "copy fundraiser link", "link", "save", "saved", "unsave", "qr code") ||
        label.startsWith("qr code")


internal fun InstagramHooks.oldPostReelIsNewContextMenuLabel(label: String): Boolean =
    label.contains("meta ai") ||
        label.contains("ask meta") ||
        label.contains("deep dive") ||
        label.contains("remix this reel") ||
        label.contains("ai remix")


internal fun InstagramHooks.createOldPostReelHeaderAction(
    context: Context,
    label: String,
    icon: Int,
    listener: View.OnClickListener,
    callbackBase: Class<*>? = null
): Any? {
    val builderClass = findFirstClass("X.0bUn", "X.C0bUn", "X.cnK", "X.C95171cnK") ?: return null
    val actionClass = findFirstClass("X.0bUn", "X.C0bUn", "X.cVk", "X.C94366cVk") ?: return null
    val callback = createOldPostReelHeaderCallback(listener, callbackBase) ?: return null
    return runCatching {
        val builder = builderClass.declaredConstructors.firstOrNull { ctor ->
            val params = ctor.parameterTypes
            params.size == 2 && Context::class.java.isAssignableFrom(params[0]) && params[1] == String::class.java
        }?.apply { isAccessible = true }?.newInstance(context, label.lowercase(Locale.US).replace(" ", "_"))
            ?: return@runCatching null
        oldPostReelSetField(builder, "A05", label)
        oldPostReelSetField(builder, "A04", callback)
        oldPostReelSetField(builder, "A00", 1.0f)
        oldPostReelSetField(builder, "A06", label)
        oldPostReelSetField(builder, "A07", false)
        oldPostReelSetField(builder, "A08", true)
        if (icon > 0) {
            builderClass.declaredMethods.firstOrNull { method ->
                method.returnType == java.lang.Void.TYPE &&
                    method.parameterTypes.size == 1 &&
                    method.parameterTypes[0] == java.lang.Integer.TYPE
            }?.apply { isAccessible = true }?.invoke(builder, icon)
        }
        actionClass.declaredConstructors.firstOrNull { ctor ->
            ctor.parameterTypes.size == 1 && ctor.parameterTypes[0].isAssignableFrom(builderClass)
        }?.apply { isAccessible = true }?.newInstance(builder)
    }.onFailure { logError("Old post/reel header action create failed label=$label icon=$icon", it) }.getOrNull()
}


internal fun InstagramHooks.createOldPostReelHeaderCallback(listener: View.OnClickListener, callbackBase: Class<*>? = null): Any? {
    createOldPostReelCallbackProxy(listener, callbackBase)?.let { return it }
    createOldPostReelFunction0Callback(listener, callbackBase)?.let { return it }
    val functionClass = oldPostReelKotlinFunctionClass("kotlin.jvm.functions.Function1", callbackBase?.classLoader)
        ?: return null.also {
            logOldPostReelBottomSheetRewrite(
                recentInfoLogs,
                "old_post_reel_function1_class_missing:${callbackBase?.name}",
                "Old post/reel header Function1 class missing base=${callbackBase?.name}"
            )
        }
    val callbackClass = oldPostReelHeaderCallbackClass(callbackBase) ?: return null
    val wrapperClass = oldPostReelHeaderWrapperClass(functionClass) ?: return null
    return runCatching {
        val wrapper = wrapperClass.declaredConstructors.firstOrNull { it.parameterTypes.isEmpty() }
            ?.apply { isAccessible = true }
            ?.newInstance() ?: return@runCatching null
        val function = Proxy.newProxyInstance(
            functionClass.classLoader,
            arrayOf(functionClass)
        ) { proxy, method, args ->
            when (method.name) {
                "invoke" -> {
                    listener.onClick(args?.firstOrNull() as? View)
                    Unit
                }
                "toString" -> "PurrfectOldPostReelHeaderClick"
                "hashCode" -> System.identityHashCode(proxy)
                "equals" -> proxy === args?.firstOrNull()
                else -> null
            }
        }
        oldPostReelSetField(wrapper, "A01", function)
        callbackClass.declaredConstructors.firstOrNull { ctor ->
            val params = ctor.parameterTypes
            params.size == 2 && params[1] == java.lang.Integer.TYPE
        }?.apply { isAccessible = true }?.newInstance(wrapper, 1)
    }.onFailure { logError("Old post/reel header callback create failed", it) }.getOrNull()
}


internal fun InstagramHooks.createOldPostReelCallbackProxy(listener: View.OnClickListener, callbackBase: Class<*>?): Any? {
    if (callbackBase == null || !callbackBase.isInterface) return null
    return runCatching {
        Proxy.newProxyInstance(callbackBase.classLoader ?: appClassLoader, arrayOf(callbackBase)) { proxy, method, args ->
            when (method.name) {
                "invoke", "onClick", "accept", "apply" -> {
                    listener.onClick(args?.firstOrNull() as? View)
                    defaultResult(method.returnType) ?: Unit
                }
                "toString" -> "PurrfectOldPostReelHeaderCallback"
                "hashCode" -> System.identityHashCode(proxy)
                "equals" -> proxy === args?.firstOrNull()
                else -> defaultResult(method.returnType)
            }
        }
    }.onFailure {
        logError("Old post/reel header callback proxy failed base=${callbackBase.name}", it)
    }.getOrNull()
}


internal fun InstagramHooks.createOldPostReelFunction0Callback(listener: View.OnClickListener, callbackBase: Class<*>?): Any? {
    if (callbackBase == null) return null
    val callbackClass = findFirstClass("X.0G9q", "X.C410160G9q")
        ?.takeIf { callbackBase.isAssignableFrom(it) } ?: return null.also {
            logOldPostReelBottomSheetRewrite(
                recentInfoLogs,
                "old_post_reel_function0_callback_impl_missing:${callbackBase.name}",
                "Old post/reel header Function0 callback impl missing base=${oldPostReelTypeSummary(callbackBase, 620)} " +
                    "lookup=${oldPostReelClassLookupReport(listOf("X.0G9q", "X.C410160G9q"), 700)}"
            )
        }
    val function0Class = oldPostReelKotlinFunctionClass("kotlin.jvm.functions.Function0", callbackClass.classLoader)
        ?: return null.also {
            logOldPostReelBottomSheetRewrite(
                recentInfoLogs,
                "old_post_reel_function0_class_missing:${callbackBase.name}",
                "Old post/reel header Function0 class missing base=${callbackBase.name} impl=${callbackClass.name}"
            )
        }
    val ctor = callbackClass.declaredConstructors.firstOrNull { constructor ->
        val params = constructor.parameterTypes
        params.size == 3 && params[0] == java.lang.Integer.TYPE
    }?.apply { isAccessible = true } ?: return null.also {
        logOldPostReelBottomSheetRewrite(
            recentInfoLogs,
            "old_post_reel_function0_ctor_missing:${callbackBase.name}",
            "Old post/reel header Function0 callback ctor missing base=${callbackBase.name} impl=${oldPostReelTypeSummary(callbackClass, 760)}"
        )
    }
    return runCatching {
        val function = Proxy.newProxyInstance(function0Class.classLoader ?: appClassLoader, arrayOf(function0Class)) { proxy, method, args ->
            when (method.name) {
                "invoke" -> {
                    listener.onClick(null)
                    defaultResult(method.returnType) ?: Unit
                }
                "toString" -> "PurrfectOldPostReelHeaderFunction0"
                "hashCode" -> System.identityHashCode(proxy)
                "equals" -> proxy === args?.firstOrNull()
                else -> defaultResult(method.returnType)
            }
        }
        ctor.newInstance(7, function, null).also { callback ->
            logOldPostReelBottomSheetRewrite(
                recentInfoLogs,
                "old_post_reel_function0_callback_created:${callbackBase.name}",
                "Old post/reel header Function0 callback created base=${callbackBase.name} impl=${callbackClass.name} " +
                    "function=${function0Class.name} ctor=${oldPostReelConstructorSummary(callbackClass, 240)} callback=${callback?.javaClass?.name}"
            )
        }
    }.onFailure {
        logError("Old post/reel header Function0 callback failed base=${callbackBase.name} impl=${callbackClass.name}", it)
    }.getOrNull()
}


internal fun InstagramHooks.oldPostReelKotlinFunctionClass(name: String, preferredLoader: ClassLoader?): Class<*>? {
    val loaders = listOfNotNull(
        preferredLoader,
        appClassLoader,
        InstagramHooks::class.java.classLoader,
        Thread.currentThread().contextClassLoader
    ).distinct()
    loaders.forEach { loader ->
        runCatching { Class.forName(name, false, loader) }.getOrNull()?.let { return it }
    }
    return runCatching { Class.forName(name) }.getOrNull()
}


internal fun InstagramHooks.newOldPostReelDivider(dividerClass: Class<*>?): Any? =
    runCatching {
        dividerClass?.getDeclaredConstructor()?.apply { isAccessible = true }?.newInstance()
    }.getOrNull()


internal fun InstagramHooks.oldPostReelBottomSheetRowDetails(context: Context, rows: List<Any?>): String =
    rows.joinToString("|") { row ->
        val label = oldPostReelSheetRowLabel(context, row).orEmpty().replace("|", "/")
        val icon = oldPostReelSheetRowIcon(row)
        val listener = oldPostReelSheetRowClick(row)?.javaClass?.name ?: "-"
        "${row?.javaClass?.name ?: "null"}:$label:icon=$icon:click=$listener"
    }


internal fun InstagramHooks.oldPostReelSafeValueSummary(value: Any?): String {
    if (value == null) return "null"
    return runCatching {
        when (value) {
            is CharSequence -> value.toString().replace('\n', ' ').replace('\r', ' ').take(80)
            is Number, is Boolean -> value.toString()
            is Collection<*> -> {
                val items = value.take(5).joinToString(",") { oldPostReelSafeValueSummary(it).take(40) }
                "${value.javaClass.name}[size=${value.size};$items]"
            }
            is Map<*, *> -> "${value.javaClass.name}[size=${value.size}]"
            is View -> "View(${value.javaClass.name})"
            is Context -> "Context(${value.javaClass.name})"
            else -> {
                val cls = value.javaClass
                if (cls.isEnum) value.toString() else cls.name
            }
        }
    }.getOrDefault(value.javaClass.name)
}


internal fun InstagramHooks.oldPostReelShallowFieldSummary(value: Any?, maxFields: Int = 18, maxChars: Int = 900): String {
    if (value == null) return "null"
    return runCatching {
        oldPostReelDeclaredFieldsInHierarchy(value.javaClass)
            .asSequence()
            .filterNot { Modifier.isStatic(it.modifiers) }
            .take(maxFields)
            .joinToString("|") { field ->
                field.isAccessible = true
                "${field.name}:${field.type.name}=${oldPostReelSafeValueSummary(field.get(value)).take(90)}"
            }
            .take(maxChars)
    }.getOrDefault("<fields-error:${value.javaClass.name}>")
}


internal fun InstagramHooks.oldPostReelCollectionSummary(values: Collection<*>?, maxItems: Int = 14, maxChars: Int = 900): String {
    if (values == null) return "null"
    return values.take(maxItems)
        .joinToString("|") { value -> oldPostReelSafeValueSummary(value).replace("|", "/").take(80) }
        .let { "${values.javaClass.name}[size=${values.size};$it]" }
        .take(maxChars)
}


internal fun InstagramHooks.oldPostReelMowDetails(mows: Collection<Any>, maxItems: Int = 14, maxChars: Int = 1800): String =
    mows.take(maxItems).joinToString(" || ") { mow ->
        val option = oldPostReelMowOptionName(mow).orEmpty()
        val text = oldPostReelMowText(mow).orEmpty().replace('\n', ' ').replace('\r', ' ')
        val enabled = oldPostReelMowEnabled(mow)
        "${mow.javaClass.name}{option=$option;text=${text.take(80)};enabled=$enabled;" +
            "fields=${oldPostReelShallowFieldSummary(mow, 8, 260)}}"
    }.take(maxChars)


internal fun InstagramHooks.oldPostReelConstructorSummary(type: Class<*>?, maxChars: Int = 600): String {
    if (type == null) return "null"
    return runCatching {
        type.declaredConstructors.joinToString("|") { ctor ->
            "${type.name}(${ctor.parameterTypes.joinToString(",") { it.name }})"
        }.take(maxChars)
    }.getOrDefault("<ctor-error:${type.name}>")
}


internal fun InstagramHooks.oldPostReelTypeSummary(type: Class<*>?, maxChars: Int = 1000): String {
    if (type == null) return "null"
    return runCatching {
        val methods = type.declaredMethods
            .filterNot { Modifier.isStatic(it.modifiers) }
            .joinToString("|") { method ->
                "${method.name}(${method.parameterTypes.joinToString(",") { it.name }}):${method.returnType.name}"
            }
            .take(420)
        val fields = oldPostReelDeclaredFieldsInHierarchy(type)
            .filterNot { Modifier.isStatic(it.modifiers) }
            .take(14)
            .joinToString("|") { field -> "${field.name}:${field.type.name}" }
            .take(260)
        "name=${type.name} interface=${type.isInterface} abstract=${Modifier.isAbstract(type.modifiers)} " +
            "super=${type.superclass?.name} interfaces=${type.interfaces.joinToString(",") { it.name }.take(260)} " +
            "ctors=${oldPostReelConstructorSummary(type, 260)} fields=$fields methods=$methods"
    }.getOrDefault("<type-error:${type.name}>").take(maxChars)
}


internal fun InstagramHooks.oldPostReelHeaderCallbackReport(callbackBase: Class<*>?, maxClasses: Int = 18, maxChars: Int = 1800): String {
    val functionName = runCatching { Class.forName("kotlin.jvm.functions.Function1", false, appClassLoader).name }
        .getOrDefault("kotlin.jvm.functions.Function1")
    val names = LinkedHashSet<String>()
    listOf(
        "X.0cGo",
        "X.C0cGo",
        "X.TLt",
        "X.C73834TLt",
        "X.0G9q",
        "X.C410160G9q",
        "X.0RLr",
        "X.C693410RLr",
        callbackBase?.name
    ).filterNotNull().forEach { names += it }
    runCatching { names += dexBridge.findClassNamesWithFieldNames("\$t", "A00").take(160) }
    runCatching { names += dexBridge.findClassNamesWithFieldNames("\$t", "A00", "A01").take(160) }
    runCatching { names += dexBridge.findClassNamesWithFieldTypes(functionName).take(120) }
    return names.asSequence()
        .mapNotNull { name -> runCatching { Class.forName(name, false, appClassLoader) }.getOrNull() }
        .distinctBy { it.name }
        .filter { cls ->
            cls == callbackBase ||
                callbackBase == null ||
                callbackBase.isAssignableFrom(cls) ||
                cls.interfaces.any { iface -> iface.name == callbackBase.name }
        }
        .take(maxClasses)
        .joinToString(" || ") { cls -> oldPostReelTypeSummary(cls, 360) }
        .ifBlank { "<none> base=${oldPostReelTypeSummary(callbackBase, 520)}" }
        .take(maxChars)
}


internal fun InstagramHooks.oldPostReelClassLookupReport(names: Collection<String>, maxChars: Int = 1200): String =
    names.distinct().joinToString("|") { name ->
        runCatching {
            val cls = Class.forName(name, false, appClassLoader)
            "$name=ok:onClick=${View.OnClickListener::class.java.isAssignableFrom(cls)};ctors=${oldPostReelConstructorSummary(cls, 220)}"
        }.getOrElse { throwable ->
            "$name=miss:${throwable.javaClass.simpleName}:${throwable.message.orEmpty().take(90)}"
        }
    }.take(maxChars)


internal fun InstagramHooks.oldPostReelLegacyClickCandidateReport(maxClasses: Int = 24, maxChars: Int = 1800): String {
    val names = LinkedHashSet<String>()
    names += "X.0RDY"
    names += "X.C0RDY"
    names += "X.AzB"
    names += "X.ViewOnClickListenerC27986AzB"
    runCatching { names += dexBridge.findClassNamesWithFieldNames("\$t", "A00", "A01").take(80) }
    runCatching {
        names += dexBridge.findMethodsUsingNumbersConstrained(listOf(39), paramCount = 1, returnType = "void")
            .map { it.declaringClass.name }
            .take(80)
    }
    return names.mapNotNull { name ->
        runCatching { Class.forName(name, false, appClassLoader) }.getOrNull()
    }
        .distinctBy { it.name }
        .filter { cls ->
            View.OnClickListener::class.java.isAssignableFrom(cls) &&
                cls.declaredConstructors.any { ctor ->
                    ctor.parameterTypes.size == 3 && ctor.parameterTypes[0] == java.lang.Integer.TYPE
                }
        }
        .take(maxClasses)
        .joinToString("|") { cls ->
            "${cls.name}:fields=${oldPostReelDeclaredFieldsInHierarchy(cls).filterNot { Modifier.isStatic(it.modifiers) }.joinToString(",") { "${it.name}:${it.type.name}" }.take(180)}"
        }
        .ifBlank { "<none>" }
        .take(maxChars)
}


internal fun InstagramHooks.oldPostReelMediaOverflowOptionHandler(overflowHelper: Any, optionClass: Class<*>): Method? =
    oldPostReelDeclaredMethodsInHierarchy(overflowHelper.javaClass)
        .firstOrNull { candidate ->
            !Modifier.isStatic(candidate.modifiers) &&
                candidate.returnType == java.lang.Void.TYPE &&
                candidate.parameterTypes.size == 1 &&
                candidate.parameterTypes[0].isAssignableFrom(optionClass)
        }?.apply { isAccessible = true }


internal fun InstagramHooks.oldPostReelHeaderActionMethod(methods: Collection<Method>): Method? =
    methods.firstOrNull { candidate ->
        val params = candidate.parameterTypes
        candidate.returnType == java.lang.Void.TYPE &&
            params.size == 8 &&
            Context::class.java.isAssignableFrom(params[0]) &&
            !params[1].isPrimitive &&
            params[2] == String::class.java &&
            params[3] == String::class.java &&
            params[4] == String::class.java &&
            params[5] == java.lang.Float.TYPE &&
            params[6] == java.lang.Integer.TYPE &&
            params[7] == java.lang.Boolean.TYPE
    }?.apply { isAccessible = true }


internal fun InstagramHooks.oldPostReelHeaderCallbackClass(callbackBase: Class<*>?): Class<*>? {
    fun matches(cls: Class<*>): Boolean =
        (callbackBase == null || callbackBase.isAssignableFrom(cls)) &&
            cls.declaredConstructors.any { ctor ->
                val params = ctor.parameterTypes
                params.size == 2 && !params[0].isPrimitive && params[1] == java.lang.Integer.TYPE
            }

    listOf("X.0cGo", "X.C0cGo", "X.TLt", "X.C73834TLt").forEach { name ->
        runCatching { Class.forName(name, false, appClassLoader) }.getOrNull()
            ?.takeIf(::matches)
            ?.let { return it }
    }

    val names = LinkedHashSet<String>()
    runCatching { names += dexBridge.findClassNamesWithFieldNames("\$t", "A00").take(140) }
    return names.asSequence()
        .mapNotNull { name -> runCatching { Class.forName(name, false, appClassLoader) }.getOrNull() }
        .distinctBy { it.name }
        .firstOrNull(::matches)
}


internal fun InstagramHooks.oldPostReelHeaderWrapperClass(functionClass: Class<*>): Class<*>? {
    fun matches(cls: Class<*>): Boolean =
        cls.declaredConstructors.any { it.parameterTypes.isEmpty() } &&
            oldPostReelDeclaredFieldsInHierarchy(cls).any { field ->
                !Modifier.isStatic(field.modifiers) &&
                    field.name == "A01" &&
                    field.type.isAssignableFrom(functionClass)
            }

    listOf("X.0Lp3", "X.C0Lp3", "X.POB").forEach { name ->
        runCatching { Class.forName(name, false, appClassLoader) }.getOrNull()
            ?.takeIf(::matches)
            ?.let { return it }
    }

    val names = LinkedHashSet<String>()
    runCatching { names += dexBridge.findClassNamesWithFieldTypes(functionClass.name).take(80) }
    return names.asSequence()
        .mapNotNull { name -> runCatching { Class.forName(name, false, appClassLoader) }.getOrNull() }
        .distinctBy { it.name }
        .firstOrNull(::matches)
}


internal fun InstagramHooks.scheduleOldPostReelHeaderClickFallback(
    context: Context,
    listeners: Map<String, View.OnClickListener>
) {
    if (listeners.isEmpty()) return
    val activity = findActivity(context) ?: currentActivity ?: return
    val root = activity.window?.decorView ?: return
    val stableListeners = LinkedHashMap(listeners)
    listOf(120L, 420L, 900L, 1_600L, 2_600L).forEach { delayMs ->
        mainHandler.postDelayed({
            val liveRoot = (findActivity(context) ?: currentActivity)?.window?.decorView ?: root
            val bindReport = bindOldPostReelHeaderClickFallback(liveRoot, stableListeners)
            logOldPostReelBottomSheetRewrite(
                recentInfoLogs,
                "old_post_reel_header_click_fallback_bound:${stableListeners.keys.joinToString(",")}:$delayMs",
                "Old post/reel media overflow header click fallback delay=$delayMs $bindReport " +
                    "labels=${stableListeners.keys.joinToString("|")} root=${liveRoot.javaClass.name}"
            )
        }, delayMs)
    }
}


internal fun InstagramHooks.bindOldPostReelHeaderClickFallback(
    root: View,
    listeners: Map<String, View.OnClickListener>
): String {
    var visited = 0
    var bound = 0
    val candidates = mutableListOf<String>()

    fun hasActionSheetHeaderAncestor(view: View): Boolean {
        var current = view.parent as? View
        repeat(8) {
            val name = current?.let { resourceEntryName(it) }.orEmpty()
            if (name == "custom_header_view" || name == "action_sheet_container") return true
            current = current?.parent as? View
        }
        return false
    }

    fun clickableTarget(view: View): View? {
        if (view.isClickable) return view
        var current = view.parent as? View
        repeat(4) {
            val candidate = current ?: return null
            if (candidate.isClickable) return candidate
            current = candidate.parent as? View
        }
        return null
    }

    fun bindableHeaderTarget(view: View, hasHeaderAncestor: Boolean, looksLikeHeader: Boolean): View? {
        clickableTarget(view)?.let { target ->
            val targetId = resourceEntryName(target).orEmpty()
            if (hasHeaderAncestor || targetId.isBlank()) return target
        }
        val ownId = resourceEntryName(view).orEmpty()
        if (hasHeaderAncestor || (looksLikeHeader && ownId.isBlank())) return view
        return null
    }

    fun locationSummary(view: View): String {
        val location = IntArray(2)
        runCatching { view.getLocationOnScreen(location) }
        return "${location[0]},${location[1]} ${view.width}x${view.height}"
    }

    fun visit(view: View) {
        if (visited++ > 1_400) return
        val label = oldPostReelNormalizeSheetLabel(view.contentDescription?.toString().orEmpty())
        val listener = listeners[label]
        if (listener != null && view.isShown) {
            val hasHeaderAncestor = hasActionSheetHeaderAncestor(view)
            val looksLikeHeader = oldPostReelLooksLikeRenderedHeaderIcon(view)
            val target = bindableHeaderTarget(view, hasHeaderAncestor, looksLikeHeader)
            if (candidates.size < 12) {
                candidates += "$label view=${view.javaClass.name} id=${resourceEntryName(view)} loc=${locationSummary(view)} " +
                    "click=${view.isClickable} target=${target?.javaClass?.name ?: "null"} targetId=${target?.let(::resourceEntryName).orEmpty()} " +
                    "ancestor=$hasHeaderAncestor geometry=$looksLikeHeader"
            }
            if (target != null && (hasHeaderAncestor || looksLikeHeader)) {
                target.isClickable = true
                target.setOnClickListener { clicked ->
                    logOldPostReelBottomSheetRewrite(
                        recentInfoLogs,
                        "old_post_reel_header_click_fallback_dispatch:$label",
                        "Old post/reel media overflow header click fallback dispatch label=$label " +
                            "view=${clicked.javaClass.name} target=${target.javaClass.name}"
                    )
                    listener.onClick(clicked)
                }
                target.setOnTouchListener { touched, event ->
                    if (event.action == MotionEvent.ACTION_UP) {
                        logOldPostReelBottomSheetRewrite(
                            recentInfoLogs,
                            "old_post_reel_header_touch_fallback_dispatch:$label",
                            "Old post/reel media overflow header touch fallback dispatch label=$label " +
                                "view=${touched.javaClass.name} target=${target.javaClass.name}"
                        )
                        listener.onClick(touched)
                    }
                    true
                }
                bound++
            }
        }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) visit(view.getChildAt(i))
        }
    }

    visit(root)
    return "bound=$bound visited=$visited candidates=${candidates.joinToString(" || ").take(1200)}"
}


internal fun InstagramHooks.oldPostReelLooksLikeRenderedHeaderIcon(view: View): Boolean {
    val label = oldPostReelNormalizeSheetLabel(view.contentDescription?.toString().orEmpty())
    if (label !in setOf("share", "link", "save")) return false
    if (view.width < 80 || view.height < 80) return false
    val location = IntArray(2)
    view.getLocationOnScreen(location)
    val rootHeight = view.rootView?.height ?: 0
    return location[1] in 700..1800 && (rootHeight <= 0 || location[1] < rootHeight - 480)
}


internal fun InstagramHooks.logOldPostReelBottomSheetRewrite(
    logTimes: ConcurrentHashMap<String, Long>,
    key: String,
    message: String
) {
    val now = SystemClock.elapsedRealtime()
    val previous = logTimes[key] ?: 0L
    if (now - previous < 2_000L) return
    logTimes[key] = now
    if (logTimes.size > 80) logTimes.clear()
    logInfo(message)
}


internal fun InstagramHooks.oldPostReelSheetItemName(item: Any?): String? {
    if (item == null) return null
    val cls = item.javaClass
    cls.declaredFields.firstOrNull { field ->
        field.type.name == "com.instagram.feed.media.mediaoption.MediaOption\$Option"
    }?.let { field ->
        return runCatching {
            field.isAccessible = true
            field.get(item)?.toString()
        }.getOrNull()
    }
    cls.declaredFields.firstOrNull { field ->
        field.type == String::class.java && field.name in setOf("A0D", "A08", "A07")
    }?.let { field ->
        return runCatching {
            field.isAccessible = true
            field.get(item)?.toString()
        }.getOrNull()
    }
    return cls.simpleName.ifEmpty { cls.name.substringAfterLast('.') }
}


internal fun InstagramHooks.installOldPostReelContextMenuMediaOverflowSheetHook() {
    runSafe("Old post/reel media overflow sheet hook") {
        val cacheKey = "OldPostReelContextMenuMediaOverflowSheet_v1"
        val cached = if (InstagramDexKitCache.isCacheValid()) {
            InstagramDexKitCache.loadMethods(cacheKey, appClassLoader).orEmpty()
                .filter(::isOldPostReelContextMenuMediaOverflowBuildMethod)
        } else {
            emptyList()
        }
        if (cached.isNotEmpty()) {
            val hooked = hookOldPostReelContextMenuMediaOverflowBuildMethods(cached, "cached")
            if (hooked > 0) {
                logInfo("Installed old post/reel media overflow sheet hook(s)=$hooked source=cached candidates=${cached.size}")
                return@runSafe
            }
            logInfo("Old post/reel media overflow cached candidates did not hook; retrying DexKit discovery")
        }

        val directClasses = listOf("X.03r1", "X.C03r1", "X.8vN", "X.C226548vN")
            .mapNotNull { name -> runCatching { Class.forName(name, false, appClassLoader) }.getOrNull() }
        val discoveredClasses = dexBridge.findClassNamesUsingStrings("MediaOverflowBottomSheetHelper")
            .mapNotNull { name -> runCatching { Class.forName(name, false, appClassLoader) }.getOrNull() }
        val discovered = (directClasses + discoveredClasses)
            .distinctBy { it.name }
            .flatMap { cls -> cls.declaredMethods.toList() }
            .filter(::isOldPostReelContextMenuMediaOverflowBuildMethod)
            .distinctBy(::methodKey)

        if (discovered.isNotEmpty()) InstagramDexKitCache.saveMethods(cacheKey, discovered)
        val hooked = hookOldPostReelContextMenuMediaOverflowBuildMethods(discovered, "dex")
        if (hooked > 0) {
            val names = discovered.take(6).joinToString { "${it.declaringClass.name}.${it.name}:${it.parameterTypes.joinToString { p -> p.name }}" }
            logInfo("Installed old post/reel media overflow sheet hook(s)=$hooked source=dex candidates=${discovered.size} methods=$names")
        } else {
            logInfo("Old post/reel media overflow sheet hook not found")
        }
    }
}


internal fun InstagramHooks.isOldPostReelContextMenuMediaOverflowBuildMethod(method: Method): Boolean {
    if (!Modifier.isStatic(method.modifiers) || method.returnType != java.lang.Void.TYPE) return false
    val params = method.parameterTypes
    return params.size == 6 &&
        params.any { it == method.declaringClass } &&
        java.util.List::class.java.isAssignableFrom(params[3]) &&
        params[4] == java.lang.Integer.TYPE &&
        params[5] == java.lang.Boolean.TYPE
}


internal fun InstagramHooks.hookOldPostReelContextMenuMediaOverflowBuildMethods(methods: List<Method>, source: String): Int {
    var hooked = 0
    val logTimes = ConcurrentHashMap<String, Long>()
    methods.forEach { method ->
        val signature = "${methodKey(method)}:old_context_media_overflow_$source"
        if (!hookedDexMethods.add(signature)) return@forEach
        runCatching {
            method.isAccessible = true
            XposedBridge.hookMethod(
                method,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam<*>) {
                        if (!state.restoreOldPostReelContextMenu) return
                        val restored = rebuildAndShowOldPostReelMediaOverflowSheet(method, param.args, logTimes)
                        if (restored) param.result = null
                    }
                }
            )
            hooked++
        }.onFailure { logError("Failed old post/reel media overflow sheet hook $signature", it) }
    }
    return hooked
}


internal fun InstagramHooks.rebuildAndShowOldPostReelMediaOverflowSheet(
    buildMethod: Method,
    args: Array<Any?>,
    logTimes: ConcurrentHashMap<String, Long>
): Boolean {
    return runCatching {
        val key = "${buildMethod.declaringClass.name}.${buildMethod.name}"
        fun logMediaOverflowStage(stage: String, detail: () -> String) {
            val now = SystemClock.elapsedRealtime()
            val logKey = "$key:$stage"
            val previous = logTimes[logKey] ?: 0L
            if (now - previous >= 2_000L) {
                logTimes[logKey] = now
                if (logTimes.size > 80) logTimes.clear()
                logInfo("Old post/reel media overflow $stage ${detail().take(2800)} method=$key")
            }
        }
        fun abort(reason: String, detail: () -> String = { "" }): Boolean {
            logMediaOverflowStage("restore skipped") {
                "reason=$reason args=${args.map { it?.javaClass?.name ?: "null" }.joinToString("|").take(260)} ${detail()}"
            }
            return false
        }

        val media = args.getOrNull(0) ?: return@runCatching abort("missing_media")
        val mediaState = args.getOrNull(1) ?: return@runCatching abort("missing_media_state")
        val helper = args.getOrNull(2) ?: return@runCatching abort("missing_helper")
        val filterList = args.getOrNull(3) as? Collection<*>
        val mediaIndex = args.getOrNull(4) as? Int ?: return@runCatching abort("missing_media_index")
        val includeSelfOptions = args.getOrNull(5) as? Boolean ?: false
        val helperSurfaceSummary = oldPostReelShallowFieldSummary(helper, 16, 900)
        val sinceReelDownloadMenuBuildMs = SystemClock.elapsedRealtime() - lastReelDownloadMenuBuildAtMs
        val mediaOverflowLooksReel =
            helper.javaClass.name.contains("clips", ignoreCase = true) ||
                media.javaClass.name.contains("clips", ignoreCase = true) ||
                mediaState.javaClass.name.contains("clips", ignoreCase = true) ||
                helperSurfaceSummary.contains("clips", ignoreCase = true) ||
                helperSurfaceSummary.contains("reel", ignoreCase = true) ||
                sinceReelDownloadMenuBuildMs in 0L..1_500L
        logMediaOverflowStage("restore invoked") {
            "helper=${helper.javaClass.name} filter=${filterList?.size ?: -1} index=$mediaIndex " +
                "includeSelf=$includeSelfOptions media=${media.javaClass.name} state=${mediaState.javaClass.name} " +
                "reelSurface=$mediaOverflowLooksReel sinceReelMenuMs=$sinceReelDownloadMenuBuildMs helperFields=$helperSurfaceSummary " +
                "filterItems=${oldPostReelCollectionSummary(filterList, 16, 700)}"
        }

        val helperClass = buildMethod.declaringClass
        val createHelpers = helperClass.declaredMethods.filter { candidate ->
            Modifier.isStatic(candidate.modifiers) &&
                candidate.returnType != java.lang.Void.TYPE &&
                candidate.parameterTypes.size == 5 &&
                candidate.parameterTypes[0].isAssignableFrom(media.javaClass) &&
                candidate.parameterTypes[1].isAssignableFrom(mediaState.javaClass) &&
                candidate.parameterTypes[2] == helperClass &&
                candidate.parameterTypes[3] == java.lang.Integer.TYPE &&
                candidate.parameterTypes[4] == java.lang.Boolean.TYPE
        }.onEach { it.isAccessible = true }
        if (createHelpers.isEmpty()) {
            return@runCatching abort("create_helper_missing") {
                "helperMethods=${oldPostReelMethodSummary(helperClass.declaredMethods.toList(), 900)}"
            }
        }
        val fragment = oldPostReelField(helper, "A01") ?: return@runCatching abort("fragment_missing")
        val context = fragment.javaClass.methods.firstOrNull { it.name == "requireContext" && it.parameterTypes.isEmpty() }
            ?.invoke(fragment) as? Context ?: return@runCatching abort("context_missing")
        val optionClass = runCatching {
            Class.forName("com.instagram.feed.media.mediaoption.MediaOption\$Option", false, appClassLoader)
        }.getOrNull() ?: return@runCatching abort("option_class_missing")
        if (tryShowOldPostReelPreemptiveCustomMediaOverflow(
                context = context,
                media = media,
                mediaState = mediaState,
                helper = helper,
                helperClass = helperClass,
                createHelpers = createHelpers,
                filterList = filterList,
                mediaIndex = mediaIndex,
                includeSelfOptions = includeSelfOptions,
                optionClass = optionClass,
                mediaOverflowLooksReel = mediaOverflowLooksReel,
                key = key,
                logMediaOverflowStage = { stage, detail -> logMediaOverflowStage(stage, detail) }
            )
        ) {
            return@runCatching true
        }
        val userSession = oldPostReelField(helper, "A04") ?: return@runCatching abort("user_session_missing")
        var overflowHelper: Any? = null
        var mows: List<Any> = emptyList()
        val createSummaries = mutableListOf<String>()
        val mowSummaries = mutableListOf<String>()
        for (candidate in createHelpers) {
            val candidateHelper = runCatching {
                candidate.invoke(null, media, mediaState, helper, mediaIndex, includeSelfOptions)
            }.getOrNull()
            val candidateAllMows = candidateHelper?.let { oldPostReelMediaOverflowMows(it, null) }.orEmpty()
            val candidateFilteredMows = candidateHelper?.let { oldPostReelMediaOverflowMows(it, filterList) }.orEmpty()
            val candidateMows = candidateAllMows.takeIf { list ->
                list.mapNotNull(::oldPostReelMowOptionName)
                    .any { it in setOf("SHARE_LINK", "SHARE", "COPY_LINK", "COPY_FUNDRAISER_LINK", "SAVE", "UNSAVE") }
            } ?: candidateFilteredMows
            createSummaries += "${candidate.name}:${candidate.returnType.name}:${candidateHelper?.javaClass?.name ?: "null"}:${candidateAllMows.size}/${candidateFilteredMows.size}"
            mowSummaries += "${candidate.name}:all=${candidateAllMows.mapNotNull(::oldPostReelMowOptionName).joinToString(",").take(220)}:" +
                "filtered=${candidateFilteredMows.mapNotNull(::oldPostReelMowOptionName).joinToString(",").take(220)}"
            if (candidateHelper != null && candidateMows.isNotEmpty()) {
                overflowHelper = candidateHelper
                mows = candidateMows
                break
            }
        }
        val resolvedOverflowHelper = overflowHelper ?: return@runCatching abort(
            "mows_empty"
        ) {
            "factories=${createSummaries.joinToString("|").take(700)} " +
                "mows=${mowSummaries.joinToString(" || ").take(1200)}"
        }
        val optionNames = mows.mapNotNull(::oldPostReelMowOptionName)
        if (!optionNames.any { it in setOf("SHARE_LINK", "SHARE", "COPY_LINK", "COPY_FUNDRAISER_LINK", "SAVE", "UNSAVE") }) {
            return@runCatching abort("classic_icon_options_missing") {
                "options=${optionNames.joinToString("|").take(500)} mows=${oldPostReelMowDetails(mows)}"
            }
        }
        if (mediaOverflowLooksReel) {
            logMediaOverflowStage("reel detector matched") {
                "sinceReelMenuMs=$sinceReelDownloadMenuBuildMs sourceOptions=${optionNames.joinToString("|").take(700)} " +
                    "helper=${helper.javaClass.name} media=${media.javaClass.name} state=${mediaState.javaClass.name} " +
                    "helperFields=$helperSurfaceSummary mows=${oldPostReelMowDetails(mows)}"
            }
        }
        logMediaOverflowStage("helper resolved") {
            "factories=${createSummaries.joinToString("|").take(700)} " +
                "selectedHelper=${resolvedOverflowHelper.javaClass.name} " +
                "selectedFields=${oldPostReelShallowFieldSummary(resolvedOverflowHelper, 20, 1100)} " +
                "options=${optionNames.joinToString("|").take(700)} " +
                "mows=${oldPostReelMowDetails(mows)}"
        }

        val directClickMethod = oldPostReelMediaOverflowOptionHandler(resolvedOverflowHelper, optionClass)
        val clickClass = if (directClickMethod == null) findFirstClass("X.0RDY", "X.C0RDY", "X.AzB", "X.ViewOnClickListenerC27986AzB") else null
        val clickCtor = clickClass?.declaredConstructors?.firstOrNull { ctor ->
            ctor.parameterTypes.size == 3 && ctor.parameterTypes[0] == java.lang.Integer.TYPE
        }?.apply { isAccessible = true }
        if (directClickMethod == null && clickCtor == null) {
            return@runCatching abort("click_handler_missing") {
                "lookup=${oldPostReelClassLookupReport(listOf("X.0RDY", "X.C0RDY", "X.AzB", "X.ViewOnClickListenerC27986AzB"))} " +
                    "legacyCandidates=${oldPostReelLegacyClickCandidateReport()} " +
                    "overflowMethods=${oldPostReelMethodSummary(oldPostReelDeclaredMethodsInHierarchy(resolvedOverflowHelper.javaClass), 1200)} " +
                    "overflowFields=${oldPostReelShallowFieldSummary(resolvedOverflowHelper, 20, 1100)} " +
                    "mows=${oldPostReelMowDetails(mows)}"
            }
        }
        val manageClickClass = findFirstClass("X.0Juw", "X.C0Juw", "X.Nnr", "X.ViewOnClickListenerC60398Nnr")
        val manageClickCtor = manageClickClass?.declaredConstructors?.firstOrNull { ctor ->
            ctor.parameterTypes.size == 2 && ctor.parameterTypes[1] == java.lang.Integer.TYPE
        }?.apply { isAccessible = true }

        if (tryShowOldPostReelFastCustomMediaOverflow(
                context = context,
                media = media,
                helper = helper,
                helperClass = helperClass,
                overflowHelper = resolvedOverflowHelper,
                mows = mows,
                optionNames = optionNames,
                optionClass = optionClass,
                directClickMethod = directClickMethod,
                clickCtor = clickCtor,
                manageClickCtor = manageClickCtor,
                mediaOverflowLooksReel = mediaOverflowLooksReel,
                key = key,
                logMediaOverflowStage = { stage, detail -> logMediaOverflowStage(stage, detail) }
            )
        ) {
            return@runCatching true
        }

        val showSheet = helperClass.declaredMethods.firstOrNull { candidate ->
            Modifier.isStatic(candidate.modifiers) &&
                candidate.returnType == java.lang.Void.TYPE &&
                candidate.parameterTypes.size == 5 &&
                candidate.parameterTypes[0].isAssignableFrom(media.javaClass) &&
                candidate.parameterTypes[4] == helperClass &&
                isOldPostReelContextMenuSheetModelClass(candidate.parameterTypes[2])
        }?.apply { isAccessible = true } ?: return@runCatching abort("show_sheet_missing") {
            "candidates=" + helperClass.declaredMethods
                .filter { Modifier.isStatic(it.modifiers) && it.returnType == java.lang.Void.TYPE && it.parameterTypes.size == 5 }
                .joinToString("|") { method -> "${method.name}:${method.parameterTypes.joinToString(",") { it.name }}" }
                .take(700)
        }
        val cvvClass = showSheet.parameterTypes[2]
        val cvv = cvvClass.declaredConstructors.firstOrNull { ctor ->
            ctor.parameterTypes.size == 2 && ctor.parameterTypes[1] == String::class.java
        }?.apply { isAccessible = true }?.newInstance(userSession, "MediaOverflowBottomSheetHelper")
            ?: return@runCatching abort("cvv_ctor_missing class=${cvvClass.name}")

        val cvvMethods = oldPostReelDeclaredMethodsInHierarchy(cvvClass)
        val fullRowMethod = cvvMethods.firstOrNull { candidate ->
            val params = candidate.parameterTypes
            candidate.returnType == java.lang.Void.TYPE &&
                params.size == 10 &&
                Context::class.java.isAssignableFrom(params[0]) &&
                View.OnClickListener::class.java.isAssignableFrom(params[1]) &&
                (params[2] == String::class.java || CharSequence::class.java.isAssignableFrom(params[2])) &&
                params[4] == java.lang.Float.TYPE &&
                params[5] == java.lang.Integer.TYPE
        }?.apply { isAccessible = true }
        val compactRowMethod = cvvMethods.firstOrNull { candidate ->
            val params = candidate.parameterTypes
            candidate.returnType == java.lang.Void.TYPE &&
                params.size == 5 &&
                Context::class.java.isAssignableFrom(params[0]) &&
                View.OnClickListener::class.java.isAssignableFrom(params[1]) &&
                (params[2] == String::class.java || CharSequence::class.java.isAssignableFrom(params[2])) &&
                params[3] == java.lang.Integer.TYPE &&
                params[4] == java.lang.Boolean.TYPE
        }?.apply { isAccessible = true }
        val simpleRowMethod = cvvMethods.firstOrNull { candidate ->
            val params = candidate.parameterTypes
            candidate.returnType == java.lang.Void.TYPE &&
                params.size == 4 &&
                Context::class.java.isAssignableFrom(params[0]) &&
                View.OnClickListener::class.java.isAssignableFrom(params[1]) &&
                (params[2] == String::class.java || CharSequence::class.java.isAssignableFrom(params[2])) &&
                params[3] == java.lang.Integer.TYPE
        }?.apply { isAccessible = true }
        val headerActionMethod = oldPostReelHeaderActionMethod(cvvMethods)
        if (fullRowMethod == null && compactRowMethod == null && simpleRowMethod == null) {
            return@runCatching abort(
                "row_method_missing"
            ) {
                "class=${cvvClass.name} methods=${oldPostReelMethodSummary(cvvMethods, 1200)} " +
                    "cvvFields=${oldPostReelShallowFieldSummary(cvv, 20, 1100)}"
            }
        }
        val primaryList = oldPostReelPrimarySheetList(cvv) as? MutableList<Any?>
            ?: return@runCatching abort("primary_list_missing class=${cvvClass.name}")
        val actionHeader = oldPostReelActionSheetLists(cvv).firstOrNull()
            ?: return@runCatching abort("action_header_missing class=${cvvClass.name}")
        val dividerClass = findFirstClass("X.0akQ", "X.C0akQ", "X.ORl", "X.C61862ORl")
        logMediaOverflowStage("sheet builder resolved") {
            "cvv=${cvvClass.name} primary=${primaryList.size} actionHeader=${actionHeader.size} " +
                "rows=full:${fullRowMethod?.name} compact:${compactRowMethod?.name} simple:${simpleRowMethod?.name} " +
                "header=${headerActionMethod?.name}:${headerActionMethod?.parameterTypes?.getOrNull(1)?.name} " +
                "headerBase=${oldPostReelTypeSummary(headerActionMethod?.parameterTypes?.getOrNull(1), 680)} " +
                "clickPath=${directClickMethod?.let { "direct:${it.declaringClass.name}.${it.name}" } ?: "legacy:${clickClass?.name}"} " +
                "legacyLookup=${oldPostReelClassLookupReport(listOf("X.0RDY", "X.C0RDY", "X.AzB", "X.ViewOnClickListenerC27986AzB"), 700)} " +
                "manageClick=${manageClickClass?.name}:${manageClickCtor != null} cvvFields=${oldPostReelShallowFieldSummary(cvv, 20, 1100)}"
        }

        fun optionByName(name: String): Any? =
            optionClass.enumConstants?.firstOrNull { it.toString() == name }

        fun iconDrawable(option: Any?): Int =
            runCatching { option?.javaClass?.getMethod("getIconDrawable")?.invoke(option) as? Int ?: 0 }.getOrDefault(0)

        val renderFailures = mutableListOf<String>()
        var headerCallbackReportLogged = false
        val headerClickFallbacks = LinkedHashMap<String, View.OnClickListener>()
        val customHeaderActions = mutableListOf<OldPostReelMenuAction>()
        val customRowActions = mutableListOf<OldPostReelMenuAction>()
        val customHeaderKeys = LinkedHashSet<String>()
        val customRowKeys = LinkedHashSet<String>()
        var customDividerBeforeNextRow = false

        fun customActionKey(action: OldPostReelMenuAction): String =
            action.optionName.ifBlank { oldPostReelNormalizeSheetLabel(action.label) }

        fun rememberCustomHeader(action: OldPostReelMenuAction) {
            if (customHeaderKeys.add(customActionKey(action))) customHeaderActions += action
        }

        fun rememberCustomRow(action: OldPostReelMenuAction) {
            if (customRowKeys.add(customActionKey(action))) customRowActions += action
        }

        fun clickFor(mow: Any): View.OnClickListener? {
            val option = oldPostReelMowOptionValue(mow)
            val optionName = option?.toString() ?: oldPostReelMowOptionName(mow).orEmpty()
            if (option != null && directClickMethod != null) {
                return object : View.OnClickListener {
                    override fun onClick(view: View) {
                        logMediaOverflowStage("click dispatch:$optionName") {
                            "path=direct handler=${directClickMethod.declaringClass.name}.${directClickMethod.name} option=$optionName"
                        }
                        runCatching {
                            directClickMethod.invoke(resolvedOverflowHelper, option)
                            logMediaOverflowStage("click complete:$optionName") {
                                "path=direct handler=${directClickMethod.declaringClass.name}.${directClickMethod.name} option=$optionName"
                            }
                        }.onFailure { throwable ->
                            logError("Old post/reel media overflow direct click failed option=$optionName", throwable)
                        }
                    }
                }
            }
            val ctor = clickCtor ?: run {
                renderFailures += "click_missing:$optionName"
                return null
            }
            return runCatching { ctor.newInstance(39, mow, resolvedOverflowHelper) as? View.OnClickListener }
                .map { original ->
                    if (original == null) {
                        null
                    } else {
                        View.OnClickListener { view ->
                            logMediaOverflowStage("click dispatch:$optionName") {
                                "path=legacy handler=${original.javaClass.name} option=$optionName"
                            }
                            original.onClick(view)
                        }
                    }
                }
                .onFailure { renderFailures += "legacy_click_failed:$optionName:${it.javaClass.simpleName}" }
                .getOrNull()
        }

        fun addIcon(mow: Any, label: String): Boolean {
            val optionName = oldPostReelMowOptionName(mow) ?: return false.also { renderFailures += "icon_option_missing:$label" }
            val listener = clickFor(mow) ?: return false
            val option = optionByName(optionName)
            val icon = iconDrawable(option)
            rememberCustomHeader(OldPostReelMenuAction(optionName, label, icon, listener, enabled = true))
            val headerMethod = headerActionMethod
            if (headerMethod != null) {
                val callbackBase = headerMethod.parameterTypes[1]
                val callback = createOldPostReelHeaderCallback(listener, callbackBase)
                    ?: return false.also {
                        if (!headerCallbackReportLogged) {
                            headerCallbackReportLogged = true
                            logMediaOverflowStage("header callback unresolved") {
                                "base=${oldPostReelTypeSummary(callbackBase, 760)} " +
                                    "report=${oldPostReelHeaderCallbackReport(callbackBase)}"
                            }
                        }
                        renderFailures += "icon_callback_create_failed:$optionName:$label:${callbackBase.name}"
                    }
                val actionKey = label.lowercase(Locale.US)
                    .replace(Regex("[^a-z0-9_]+"), "_")
                    .trim('_')
                    .ifBlank { optionName.lowercase(Locale.US) }
                return runCatching {
                    headerMethod.invoke(cvv, context, callback, actionKey, label, label, 1.0f, icon, true)
                    headerClickFallbacks[oldPostReelNormalizeSheetLabel(label)] = listener
                    logMediaOverflowStage("icon added:$optionName") {
                        "label=$label actionKey=$actionKey icon=$icon callback=${callback.javaClass.name} fallbackLabels=${headerClickFallbacks.keys.joinToString("|")}"
                    }
                    true
                }.onFailure { throwable ->
                    renderFailures += "icon_header_invoke_failed:$optionName:$label:${throwable.javaClass.simpleName}"
                }.getOrDefault(false)
            }
            val action = createOldPostReelHeaderAction(context, label, icon, listener)
                ?: return false.also { renderFailures += "icon_action_create_failed:$optionName:$label" }
            actionHeader.add(action)
            headerClickFallbacks[oldPostReelNormalizeSheetLabel(label)] = listener
            logMediaOverflowStage("icon added:$optionName") {
                "label=$label icon=$icon path=legacy_action fallbackLabels=${headerClickFallbacks.keys.joinToString("|")}"
            }
            return true
        }

        fun invokeRow(
            listener: View.OnClickListener,
            label: String,
            icon: Int,
            destructive: Boolean,
            enabled: Boolean
        ) {
            when {
                fullRowMethod != null -> fullRowMethod.invoke(cvv, context, listener, label, null, 1.0f, icon, 0, destructive, enabled, true)
                compactRowMethod != null -> compactRowMethod.invoke(cvv, context, listener, label, icon, destructive)
                simpleRowMethod != null -> simpleRowMethod.invoke(cvv, context, listener, label, icon)
            }
        }

        fun addRow(mow: Any): Boolean {
            val optionName = oldPostReelMowOptionName(mow) ?: return false.also { renderFailures += "row_option_missing:${mow.javaClass.name}" }
            val listener = clickFor(mow) ?: return false
            val option = optionByName(optionName)
            val label = oldPostReelMowText(mow) ?: oldPostReelLabelForOption(optionName)
            val destructive = optionName in setOf("REPORT", "DELETE", "DELETE_NOW") || optionName.contains("REMOVE")
            val icon = oldPostReelIconForMow(helperClass, mow, option) ?: iconDrawable(option)
            val enabled = oldPostReelMowEnabled(mow)
            rememberCustomRow(
                OldPostReelMenuAction(
                    optionName = optionName,
                    label = label,
                    icon = icon,
                    listener = listener,
                    destructive = destructive,
                    enabled = true,
                    dividerBefore = customDividerBeforeNextRow
                )
            )
            customDividerBeforeNextRow = false
            return runCatching {
                invokeRow(listener, label, icon, destructive, enabled)
                true
            }.onFailure { throwable ->
                renderFailures += "row_invoke_failed:$optionName:${throwable.javaClass.simpleName}"
            }.getOrDefault(false)
        }

        fun isDownloadMow(mow: Any): Boolean {
            val optionName = oldPostReelMowOptionName(mow).orEmpty()
            val normalizedOption = optionName.lowercase(Locale.US)
            val label = oldPostReelNormalizeSheetLabel(oldPostReelMowText(mow).orEmpty())
            return optionName == "DOWNLOAD" ||
                normalizedOption == "download" ||
                normalizedOption == "upload" ||
                optionName == "0LtM" ||
                label == "download"
        }

        fun addExplicitReelDownloadRow(): Boolean {
            if (!mediaOverflowLooksReel || (!state.enableReelDownload && !state.enableReelThumbnailDownload)) return false
            if (!shouldOfferDownloadContextMenu()) {
                logDownloadControlGate("reel_classic_row", "suppressed")
                return false
            }
            val activity = findActivity(context) ?: currentActivity
            if (activity == null || activity.isFinishing || activity.isDestroyed) {
                renderFailures += "reel_download_activity_missing"
                return false
            }
            val offeredAtMs = SystemClock.elapsedRealtime()
            val listener = View.OnClickListener {
                val ageMs = SystemClock.elapsedRealtime() - offeredAtMs
                if (ageMs in 0L..650L) {
                    logMediaOverflowStage("download click suppressed") {
                        "reason=initial_more_tap_guard ageMs=$ageMs"
                    }
                    return@OnClickListener
                }
                handleReelDownloadClick(activity, media, helper)
            }
            rememberCustomRow(
                OldPostReelMenuAction(
                    optionName = "DOWNLOAD",
                    label = "Download",
                    icon = resolveMediaOptionDownloadIcon(context),
                    listener = listener
                )
            )
            return runCatching {
                invokeRow(listener, "Download", resolveMediaOptionDownloadIcon(context), false, true)
                logDownloadControlGate("reel_classic_row", "offered")
                true
            }.onFailure { throwable ->
                renderFailures += "reel_download_row_failed:${throwable.javaClass.simpleName}"
                logError("Old post/reel explicit reel download row failed", throwable)
            }.getOrDefault(false)
        }

        val used = LinkedHashSet<Any>()
        fun findMow(vararg names: String): Any? =
            names.firstNotNullOfOrNull { wanted ->
                mows.firstOrNull { mow -> mow !in used && oldPostReelMowOptionName(mow) == wanted }
            }?.also { used += it }

        val share = findMow("SHARE_LINK", "SHARE")
        val link = findMow("COPY_LINK", "COPY_FUNDRAISER_LINK")
        val save = findMow("SAVE", "UNSAVE")
        var iconCount = 0
        var rowCount = 0
        listOf(
            share to "Share",
            link to "Link",
            save to (save?.let(::oldPostReelMowText) ?: "Save")
        ).forEach { (mow, label) -> if (mow != null && addIcon(mow, label)) iconCount++ }

        val nativeDownloadMows = if (mediaOverflowLooksReel) {
            mows.filter { mow -> mow !in used && isDownloadMow(mow) }.also { downloadMows -> used.addAll(downloadMows) }
        } else {
            emptyList()
        }
        if (nativeDownloadMows.isNotEmpty()) {
            logMediaOverflowStage("native download suppressed") {
                "reason=avoid_open_tap_auto_download options=${nativeDownloadMows.mapNotNull(::oldPostReelMowOptionName).joinToString("|")} " +
                    "labels=${nativeDownloadMows.mapNotNull(::oldPostReelMowText).joinToString("|")} explicitPurrfectRow=${state.enableReelDownload || state.enableReelThumbnailDownload}"
            }
        }
        if (addExplicitReelDownloadRow()) rowCount++

        listOf(
            arrayOf("WHY_AM_I_SEEING_THIS"),
            arrayOf("NOT_INTERESTED", "SEE_FEWER", "SEE_FEWER_CONNECTED"),
            arrayOf("INTERESTED", "SEE_MORE"),
            arrayOf("ABOUT_THIS_ACCOUNT"),
            arrayOf("REPORT")
        ).forEach { names -> findMow(*names)?.let { if (addRow(it)) rowCount++ } }
        val manageMow = findMow("MANAGE_SUGGESTED_CONTENT_CARRERA", "MANAGE_SUGGESTED_CONTENT", "SEE_YOUR_ALGORITHM")

        val suppressed = RESTORE_OLD_CONTEXT_MENU_SUPPRESSED_OPTION_NAMES + setOf(
            "META_AI_DEP_ASK",
            "CONTENT_DEEP_DIVE",
            "SHARE_LINK",
            "SHARE",
            "COPY_LINK",
            "COPY_FUNDRAISER_LINK",
            "SAVE",
            "UNSAVE",
            "DOWNLOAD",
            "QR_CODE",
            "MANAGE_SUGGESTED_CONTENT",
            "MANAGE_SUGGESTED_CONTENT_CARRERA",
            "SEE_YOUR_ALGORITHM"
        )
        val extraSuppressedOptions = mows.filter { mow ->
            mow !in used &&
                !(mediaOverflowLooksReel && isDownloadMow(mow)) &&
                oldPostReelMowOptionName(mow)?.let { it !in suppressed } == true
        }.mapNotNull(::oldPostReelMowOptionName)
        if (extraSuppressedOptions.isNotEmpty()) {
            logMediaOverflowStage("extra native rows suppressed") {
                "reason=match_classic_target options=${extraSuppressedOptions.joinToString("|").take(240)}"
            }
        }

        val shouldAddManage = optionNames.any { it in setOf("WHY_AM_I_SEEING_THIS", "SEE_FEWER", "SEE_MORE", "NOT_INTERESTED", "INTERESTED") }
        var manageAdded = false
        if (manageMow != null) {
            addOldPostReelClassicSheetDivider(cvv, dividerClass)
            customDividerBeforeNextRow = customRowActions.isNotEmpty()
            if (addRow(manageMow)) {
                rowCount++
                manageAdded = true
            }
        } else if (shouldAddManage && manageClickCtor != null) {
            addOldPostReelClassicSheetDivider(cvv, dividerClass)
            val manageOption = optionByName("MANAGE_SUGGESTED_CONTENT_CARRERA") ?: optionByName("MANAGE_SUGGESTED_CONTENT")
            val manageListener = runCatching { manageClickCtor.newInstance(helper, 20) as? View.OnClickListener }.getOrNull()
            if (manageListener != null) {
                val manageIcon = iconDrawable(manageOption)
                rememberCustomRow(
                    OldPostReelMenuAction(
                        optionName = "MANAGE_SUGGESTED_CONTENT",
                        label = "Manage content preferences",
                        icon = manageIcon,
                        listener = manageListener,
                        dividerBefore = customRowActions.isNotEmpty()
                    )
                )
                if (runCatching {
                        invokeRow(manageListener, "Manage content preferences", manageIcon, false, true)
                        true
                    }.onFailure { throwable ->
                        renderFailures += "manage_row_invoke_failed:${throwable.javaClass.simpleName}"
                    }.getOrDefault(false)
                ) {
                    manageAdded = true
                }
            }
        }

        if (primaryList.isEmpty()) {
            if (showOldPostReelCustomContextMenu(context, customHeaderActions, customRowActions, "primary_empty:$key")) {
                logInfo(
                    "Old post/reel media overflow custom fallback used reason=primary_empty " +
                        "headers=${customHeaderActions.size} rows=${customRowActions.size} manage=$manageAdded " +
                        "failures=${renderFailures.joinToString("|").take(700)}"
                )
                return@runCatching true
            }
            return@runCatching abort("rendered_primary_list_empty") {
                "icons=$iconCount rows=$rowCount manage=$manageAdded failures=${renderFailures.joinToString("|").take(900)} " +
                    "rendered=${oldPostReelSheetModelSummary(cvv).take(700)}"
            }
        }
        if (iconCount < 3) {
            if (showOldPostReelCustomContextMenu(context, customHeaderActions, customRowActions, "icon_fallback:$key")) {
                logInfo(
                    "Old post/reel media overflow custom fallback used reason=icon_rail_incomplete " +
                        "nativeIcons=$iconCount customHeaders=${customHeaderActions.size} rows=${customRowActions.size} " +
                        "manage=$manageAdded failures=${renderFailures.joinToString("|").take(700)}"
                )
                return@runCatching true
            }
            return@runCatching abort("rendered_icon_rail_incomplete") {
                "icons=$iconCount rows=$rowCount manage=$manageAdded failures=${renderFailures.joinToString("|").take(900)} " +
                    "actionHeader=${oldPostReelHeaderLabels(context, oldPostReelActionSheetLists(cvv)).joinToString("|").take(500)} " +
                    "rendered=${oldPostReelSheetModelSummary(cvv).take(700)}"
            }
        }
        logMediaOverflowStage("render prepared") {
            "icons=$iconCount rows=$rowCount manage=$manageAdded failures=${renderFailures.joinToString("|").take(900)} " +
                "summary=${oldPostReelSheetModelSummary(cvv).take(900)} " +
                "primaryRows=${oldPostReelBottomSheetRowDetails(context, primaryList.toList()).take(900)}"
        }
        showSheet.invoke(null, media, null, cvv, null, helper)
        scheduleOldPostReelHeaderClickFallback(context, headerClickFallbacks)

        val now = SystemClock.elapsedRealtime()
        val previous = logTimes[key] ?: 0L
        if (now - previous >= 2_000L) {
            logTimes[key] = now
            if (logTimes.size > 30) logTimes.clear()
            logInfo(
                "Old post/reel media overflow sheet restored method=$key " +
                    "clickPath=${directClickMethod?.let { "direct:${it.declaringClass.name}.${it.name}" } ?: "legacy:${clickClass?.name}"} " +
                    "icons=$iconCount rows=$rowCount manage=$manageAdded " +
                    "sourceOptions=${optionNames.joinToString("|").take(260)} " +
                    "rendered=${oldPostReelSheetModelSummary(cvv).take(320)}"
            )
        }
        true
    }.onFailure { logError("Failed rebuilding old post/reel media overflow sheet", it) }.getOrDefault(false)
}


internal fun InstagramHooks.oldPostReelMediaOverflowMows(overflowHelper: Any, filterList: Collection<*>?): List<Any> {
    val exact = runCatching {
        val menuCreator = oldPostReelField(overflowHelper, "A0R") ?: return@runCatching emptyList()
        val lazyOptions = oldPostReelField(menuCreator, "A0C") ?: return@runCatching emptyList()
        val options = lazyOptions.javaClass.methods.firstOrNull { it.name == "getValue" && it.parameterTypes.isEmpty() }
            ?.invoke(lazyOptions) as? Collection<*>
        oldPostReelFilterMows(options.orEmpty().filterNotNull(), filterList)
    }.getOrDefault(emptyList())
    if (exact.isNotEmpty()) return exact
    return oldPostReelFilterMows(
        oldPostReelCollectMows(overflowHelper, Collections.newSetFromMap(IdentityHashMap<Any, Boolean>()), 0),
        filterList
    )
}


internal fun InstagramHooks.oldPostReelFilterMows(options: Collection<Any>, filterList: Collection<*>?): List<Any> {
    if (filterList.isNullOrEmpty()) return options.toList()
    val allowed = filterList.mapTo(LinkedHashSet()) { it?.toString() }
    return options.filter { mow -> oldPostReelMowOptionName(mow) in allowed }
}


internal fun InstagramHooks.oldPostReelCollectMows(value: Any?, seen: MutableSet<Any>, depth: Int): List<Any> {
    if (value == null || depth > 5 || !seen.add(value)) return emptyList()
    val className = value.javaClass.name
    if (value is CharSequence || value is Number || value is Boolean || value.javaClass.isEnum) return emptyList()
    if (value is Collection<*>) {
        val direct = value.filterNotNull().filter { oldPostReelMowOptionName(it) != null }
        if (direct.isNotEmpty()) return direct
        return value.filterNotNull().flatMap { oldPostReelCollectMows(it, seen, depth + 1) }
    }
    if (
        value is Context ||
        value is View ||
        className.startsWith("android.") ||
        className.startsWith("androidx.") ||
        className.startsWith("java.") ||
        className.startsWith("kotlin.")
    ) {
        return emptyList()
    }
    if (oldPostReelMowOptionName(value) != null) return listOf(value)
    value.javaClass.methods.firstOrNull { it.name == "getValue" && it.parameterTypes.isEmpty() }?.let { method ->
        val lazyValue = runCatching {
            method.isAccessible = true
            method.invoke(value)
        }.getOrNull()
        val lazyMows = oldPostReelCollectMows(lazyValue, seen, depth + 1)
        if (lazyMows.isNotEmpty()) return lazyMows
    }
    return runCatching {
        val collected = mutableListOf<Any>()
        var cls: Class<*>? = value.javaClass
        while (cls != null && cls != Any::class.java) {
            cls.declaredFields
                .asSequence()
                .filterNot { Modifier.isStatic(it.modifiers) }
                .filterNot { it.type.isPrimitive || it.type == String::class.java || Number::class.java.isAssignableFrom(it.type) }
                .forEach { field ->
                    val fieldValue = runCatching {
                        field.isAccessible = true
                        field.get(value)
                    }.getOrNull()
                    if (fieldValue != null) collected.addAll(oldPostReelCollectMows(fieldValue, seen, depth + 1))
                }
            cls = cls.superclass
        }
        collected.distinctBy { System.identityHashCode(it) }
    }.getOrDefault(emptyList())
}


internal fun InstagramHooks.oldPostReelField(instance: Any, name: String): Any? =
    runCatching {
        var type: Class<*>? = instance.javaClass
        while (type != null) {
            val field = type.declaredFields.firstOrNull { it.name == name }
            if (field != null) {
                field.isAccessible = true
                return@runCatching field.get(instance)
            }
            type = type.superclass
        }
        null
    }.getOrNull()


internal fun InstagramHooks.oldPostReelSetField(instance: Any, name: String, value: Any?) {
    runCatching {
        var type: Class<*>? = instance.javaClass
        while (type != null) {
            val field = type.declaredFields.firstOrNull { it.name == name }
            if (field != null) {
                field.isAccessible = true
                field.set(instance, value)
                return@runCatching
            }
            type = type.superclass
        }
    }
}


internal fun InstagramHooks.oldPostReelMowOptionName(mow: Any): String? =
    oldPostReelMowOptionValue(mow)?.toString()


internal fun InstagramHooks.oldPostReelMowOptionValue(value: Any): Any? {
    if (oldPostReelIsMediaOptionClass(value.javaClass)) return value
    var cls: Class<*>? = value.javaClass
    while (cls != null && cls != Any::class.java) {
        cls.declaredFields.firstOrNull { field -> oldPostReelIsMediaOptionClass(field.type) }?.let { field ->
            return runCatching {
                field.isAccessible = true
                field.get(value)
            }.getOrNull()
        }
        cls = cls.superclass
    }
    return null
}


internal fun InstagramHooks.oldPostReelIsMediaOptionClass(type: Class<*>): Boolean {
    if (type.name == "com.instagram.feed.media.mediaoption.MediaOption\$Option") return true
    if (!type.isEnum) return false
    return runCatching {
        type.enumConstants.orEmpty().any { constant ->
            val name = constant?.toString().orEmpty()
            name == "SAVE" || name == "SHARE_LINK" || name == "COPY_LINK" || name == "QR_CODE"
        }
    }.getOrDefault(false)
}


internal fun InstagramHooks.oldPostReelMowText(mow: Any): String? =
    (oldPostReelField(mow, "A02") as? CharSequence)?.toString()


internal fun InstagramHooks.oldPostReelMowEnabled(mow: Any): Boolean =
    (oldPostReelField(mow, "A03") as? Boolean) ?: true


internal fun InstagramHooks.oldPostReelLabelForOption(optionName: String): String =
    optionName.lowercase().split('_').joinToString(" ") { part ->
        part.replaceFirstChar { ch -> ch.titlecase() }
    }


internal fun InstagramHooks.oldPostReelIconForMow(helperClass: Class<*>, mow: Any, option: Any?): Int? =
    runCatching {
        helperClass.declaredMethods.firstOrNull { candidate ->
            Modifier.isStatic(candidate.modifiers) &&
                candidate.returnType == java.lang.Integer.TYPE &&
                candidate.parameterTypes.size == 1 &&
                candidate.parameterTypes[0].isAssignableFrom(mow.javaClass)
        }?.apply { isAccessible = true }?.invoke(null, mow) as? Int
    }.getOrNull() ?: runCatching {
        option?.javaClass?.getMethod("getIconDrawable")?.invoke(option) as? Int
    }.getOrNull()

