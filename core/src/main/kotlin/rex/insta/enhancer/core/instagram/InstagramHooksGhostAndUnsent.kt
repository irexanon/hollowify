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



internal fun InstagramHooks.installGhostTypingHook() {
    runSafe("Ghost typing hook") {
        val hook = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam<*>) {
                if (state.isGhostTyping) param.result = null
            }
        }
        if (InstagramDexKitCache.isCacheValid()) {
            InstagramDexKitCache.loadMethod("GhostTyping", appClassLoader)?.let { cached ->
                val signature = "${methodKey(cached)}:ghost_typing_cached"
                if (hookedDexMethods.add(signature)) {
                    XposedBridge.hookMethod(cached, hook)
                    logInfo("DexKit cached hook installed: GhostTyping -> $signature")
                }
                return@runSafe
            }
        }
        val method = dexBridge.findMethodsUsingStrings("is_typing_indicator_enabled")
            .firstOrNull { candidate ->
                Modifier.isStatic(candidate.modifiers) &&
                    Modifier.isFinal(candidate.modifiers) &&
                    candidate.returnType == Void.TYPE &&
                    candidate.parameterTypes.size == 2 &&
                    candidate.parameterTypes[1] == java.lang.Boolean.TYPE
            }
            ?: return@runSafe
        val signature = "${methodKey(method)}:ghost_typing"
        if (!hookedDexMethods.add(signature)) return@runSafe
        method.isAccessible = true
        XposedBridge.hookMethod(method, hook)
        InstagramDexKitCache.saveMethod("GhostTyping", method)
        logInfo("Installed Ghost typing hook on ${method.declaringClass.name}.${method.name}")
    }
}


internal fun InstagramHooks.installGhostViewOnceHook() {
    runSafe("Ghost view-once hook") {
        val hook = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam<*>) {
                if (!state.isGhostViewOnce) return
                val marker = param.args.getOrNull(2) ?: return
                if (objectExposesViewOnceSeenMarker(marker)) param.result = null
            }
        }
        if (InstagramDexKitCache.isCacheValid()) {
            InstagramDexKitCache.loadMethod("GhostViewOnce", appClassLoader)?.let { cached ->
                val signature = "${methodKey(cached)}:ghost_view_once_cached"
                if (hookedDexMethods.add(signature)) {
                    XposedBridge.hookMethod(cached, hook)
                    logInfo("DexKit cached hook installed: GhostViewOnce -> $signature")
                }
                return@runSafe
            }
        }
        val method = dexBridge.findMethodsUsingStrings("visual_item_seen")
            .firstOrNull { it.returnType == Void.TYPE && it.parameterTypes.size == 3 }
            ?: return@runSafe
        val signature = "${methodKey(method)}:ghost_view_once"
        if (!hookedDexMethods.add(signature)) return@runSafe
        method.isAccessible = true
        XposedBridge.hookMethod(method, hook)
        InstagramDexKitCache.saveMethod("GhostViewOnce", method)
        logInfo("Installed Ghost view-once hook on ${method.declaringClass.name}.${method.name}")
    }
}


internal fun InstagramHooks.objectExposesViewOnceSeenMarker(target: Any): Boolean {
    target.javaClass.declaredMethods.forEach { method ->
        if (method.parameterTypes.isNotEmpty() || method.returnType != String::class.java) return@forEach
        val value = runCatching {
            method.isAccessible = true
            method.invoke(target) as? String
        }.getOrNull()
        if (value != null && (
                value.contains("visual_item_seen") ||
                    value.contains("send_visual_item_seen_marker")
                )
        ) {
            return true
        }
    }
    return false
}


internal fun InstagramHooks.installGhostScreenshotDetectionHook() {
    runSafe("Ghost screenshot detection hook") {
        val hook = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam<*>) {
                if (state.isGhostScreenshot) param.result = null
            }
        }
        if (InstagramDexKitCache.isCacheValid()) {
            InstagramDexKitCache.loadMethod("GhostScreenshot", appClassLoader)?.let { cached ->
                val signature = "${methodKey(cached)}:ghost_screenshot_cached"
                if (hookedDexMethods.add(signature)) {
                    XposedBridge.hookMethod(cached, hook)
                    logInfo("DexKit cached hook installed: GhostScreenshot -> $signature")
                }
                return@runSafe
            }
        }
        dexBridge.findClassNamesUsingStrings("ScreenshotNotificationManager").forEach { className ->
            val cls = runCatching { Class.forName(className, false, appClassLoader) }.getOrNull() ?: return@forEach
            val method = cls.declaredMethods.firstOrNull {
                it.returnType == Void.TYPE &&
                    it.parameterTypes.size == 1 &&
                    it.parameterTypes[0] == java.lang.Long.TYPE
            } ?: return@forEach
            val signature = "${methodKey(method)}:ghost_screenshot"
            if (!hookedDexMethods.add(signature)) return@forEach
            method.isAccessible = true
            XposedBridge.hookMethod(method, hook)
            InstagramDexKitCache.saveMethod("GhostScreenshot", method)
            logInfo("Installed Ghost screenshot hook on ${method.declaringClass.name}.${method.name}")
            return@runSafe
        }
    }
}


internal fun InstagramHooks.installGhostVoiceSeenHooks() {
    runSafe("Ghost voice-message seen hooks") {
        hookKnownVoiceSeenHandler()
        hookKnownVoiceRequestFactory()
        hookKnownVoiceRequestSchedulers()

        dexBridge.findMethodsUsingStrings("voice_item_seen")
            .filter { it.returnType == Void.TYPE && it.parameterTypes.size == 3 }
            .forEach { method -> hookVoiceBlockingMethod(method, "voice_seen_shape") }

        dexBridge.findMethodsUsingStrings("direct_v2/visual_threads/%s/item_seen/", "voice_item_seen")
            .forEach { method -> hookVoiceTrackingMethod(method, "voice_seen_factory_strings") }

        dexBridge.findMethodsUsingStrings("direct_v2/visual_threads/%s/item_seen/", "voice_media")
            .forEach { method -> hookVoiceTrackingMethod(method, "voice_seen_factory_strings_v457") }

        dexBridge.findMethodsUsingStrings("voice_item_seen")
            .filter { it.returnType == Void.TYPE }
            .forEach { method -> hookVoiceBlockingMethod(method, "voice_seen_string") }

        dexBridge.findMethodsUsingStrings("send_voice_item_seen_marker")
            .filter { it.returnType == Void.TYPE }
            .forEach { method -> hookVoiceBlockingMethod(method, "voice_seen_marker") }
    }
}


internal fun InstagramHooks.hookKnownVoiceSeenHandler() {
    listOf("X.05ui", "p000X.C05ui", "X.4yz", "p000X.C131534yz", "X.C131534yz", "C131534yz").forEach { className ->
        val cls = runCatching { Class.forName(className, false, appClassLoader) }.getOrNull() ?: return@forEach
        val hooked = cls.declaredMethods.count { method ->
            (method.name == "HDM" || method.name == "Elf" || method.name == "G5C") &&
                hookVoiceBlockingMethod(method, "known_voice_handler")
        }
        if (hooked > 0) return
    }
}


internal fun InstagramHooks.hookKnownVoiceRequestFactory() {
    listOf("p000X.JD5", "X.JD5", "JD5").forEach { className ->
        val cls = runCatching { Class.forName(className, false, appClassLoader) }.getOrNull() ?: return@forEach
        val hooked = cls.declaredMethods.count { method ->
            val params = method.parameterTypes
            params.size >= 2 &&
                params[1] == String::class.java &&
                method.returnType != Void.TYPE &&
                hookVoiceTrackingMethod(method, "known_voice_factory")
        }
        if (hooked > 0) return
    }
}


internal fun InstagramHooks.hookKnownVoiceRequestSchedulers() {
    listOf("X.03AB", "p000X.C03AB", "X.1qG", "p000X.C49681qG", "X.C49681qG", "C49681qG").forEach { className ->
        val cls = runCatching { Class.forName(className, false, appClassLoader) }.getOrNull() ?: return@forEach
        val hooked = cls.declaredMethods.count { method ->
            method.returnType == Void.TYPE &&
                method.parameterTypes.isNotEmpty() &&
                hookVoiceSchedulerMethod(method, "known_voice_scheduler")
        }
        if (hooked > 0) return
    }
}


internal fun InstagramHooks.hookVoiceBlockingMethod(method: Method, source: String): Boolean {
    val signature = "${methodKey(method)}:voice_seen_block"
    if (!hookedDexMethods.add(signature)) return false
    return runCatching {
        method.isAccessible = true
        XposedBridge.hookMethod(
            method,
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam<*>) {
                    if (state.hideVoiceMessageSeen) param.result = null
                }
            }
        )
        true
    }.onFailure { logError("Failed voice seen blocking hook $signature", it) }.getOrDefault(false)
}


internal fun InstagramHooks.hookVoiceTrackingMethod(method: Method, source: String): Boolean {
    val signature = "${methodKey(method)}:voice_seen_track"
    if (!hookedDexMethods.add(signature)) return false
    return runCatching {
        method.isAccessible = true
        XposedBridge.hookMethod(
            method,
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam<*>) {
                    if (!state.hideVoiceMessageSeen || param.args.size < 2) return
                    if (param.args[1] != "voice_item_seen" && param.args[1] != "voice_media") return
                    param.result?.let { voiceSeenRequests += it }
                }
            }
        )
        true
    }.onFailure { logError("Failed voice seen tracking hook $signature", it) }.getOrDefault(false)
}


internal fun InstagramHooks.hookVoiceSchedulerMethod(method: Method, source: String): Boolean {
    val signature = "${methodKey(method)}:voice_seen_schedule"
    if (!hookedDexMethods.add(signature)) return false
    return runCatching {
        method.isAccessible = true
        XposedBridge.hookMethod(
            method,
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam<*>) {
                    if (!state.hideVoiceMessageSeen || param.args.isEmpty()) return
                    val request = param.args[0] ?: return
                    if (voiceSeenRequests.remove(request)) param.result = null
                }
            }
        )
        true
    }.onFailure { logError("Failed voice seen scheduler hook $signature", it) }.getOrDefault(false)
}


internal fun InstagramHooks.installGhostDmSeenHook() {
    runSafe("Ghost DM seen hook") {
        val hook = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam<*>) {
                if (!state.isGhostSeen || allowManualDmSeen.get() == true) return
                lastBlockedDmSeenMethodCall = BlockedSeenMethodCall(
                    param.method as Method,
                    param.thisObject,
                    param.args?.copyOf() ?: emptyArray(),
                    System.currentTimeMillis()
                )
                param.result = null
            }
        }
        if (InstagramDexKitCache.isCacheValid()) {
            InstagramDexKitCache.loadMethod("GhostSeen", appClassLoader)?.let { cached ->
                val signature = "${methodKey(cached)}:ghost_dm_seen_cached"
                if (hookedDexMethods.add(signature)) {
                    XposedBridge.hookMethod(cached, hook)
                    logInfo("DexKit cached hook installed: GhostSeen -> $signature")
                }
                return@runSafe
            }
        }
        var hooked = 0
        dexBridge.findMethodsUsingStrings("mark_thread_seen-")
            .filter { method ->
                Modifier.isStatic(method.modifiers) &&
                    Modifier.isFinal(method.modifiers) &&
                    method.returnType == Void.TYPE &&
                    method.parameterTypes.size >= 3
            }
            .forEach { method ->
                val signature = "${method.declaringClass.name}.${method.name}:ghost_dm_seen"
                if (!hookedDexMethods.add(signature)) return@forEach
                method.isAccessible = true
                XposedBridge.hookMethod(method, hook)
                if (hooked == 0) InstagramDexKitCache.saveMethod("GhostSeen", method)
                hooked++
            }
        logInfo("Installed Ghost DM seen method hooks=$hooked")
    }
}


internal fun InstagramHooks.installGhostStorySeenHook() {
    runSafe("Ghost story seen hook") {
        val seenHook = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam<*>) {
                if (!state.isGhostStory || allowManualStorySeen.get() == true) return
                param.thisObject?.let { lastBlockedStorySeenOwner = WeakReference(it) }
                param.result = null
            }
        }
        fun hookMethods(methods: List<Method>, source: String): Pair<Int, Int> {
            var seenHooks = 0
            var builderHooks = 0
            methods.forEach { method ->
                val signature = "${method.declaringClass.name}.${method.name}:${method.parameterTypes.size}:ghost_story_seen_$source"
                if (!hookedDexMethods.add(signature)) return@forEach
                method.isAccessible = true
                if (method.returnType == Void.TYPE && method.parameterTypes.isEmpty()) {
                    XposedBridge.hookMethod(method, seenHook)
                    if (!storySeenMethods.contains(method)) storySeenMethods += method
                    seenHooks++
                } else {
                    XposedBridge.hookMethod(
                        method,
                        object : XC_MethodHook() {
                            override fun beforeHookedMethod(param: MethodHookParam<*>) {
                                if (!state.isGhostStory) return
                                param.thisObject?.let { lastSeenStoryBuilderOwner = WeakReference(it) }
                                lastSeenStoryBuilderArgs = param.args?.copyOf() ?: emptyArray()
                            }
                        }
                    )
                    if (!storySeenBuilderMethods.contains(method)) storySeenBuilderMethods += method
                    builderHooks++
                }
            }
            return seenHooks to builderHooks
        }
        if (InstagramDexKitCache.isCacheValid()) {
            val cached = InstagramDexKitCache.loadMethods("GhostStorySeen_all_v1", appClassLoader)
                ?.takeIf { it.isNotEmpty() }
                ?: InstagramDexKitCache.loadMethod("GhostStorySeen", appClassLoader)?.let(::listOf)
            if (!cached.isNullOrEmpty()) {
                val (seenHooks, builderHooks) = hookMethods(cached, "cached")
                if (seenHooks + builderHooks > 0) {
                    logInfo("Installed cached Ghost story seen hooks=$seenHooks builders=$builderHooks")
                    return@runSafe
                }
            }
        }
        val discovered = dexBridge.findMethodsUsingStrings("media/seen/")
        if (discovered.isNotEmpty()) InstagramDexKitCache.saveMethods("GhostStorySeen_all_v1", discovered)
        val (seenHooks, builderHooks) = hookMethods(discovered, "dex")
        logInfo("Installed Ghost story seen hooks=$seenHooks builders=$builderHooks")
    }
}


internal fun InstagramHooks.installGhostReplayLimitHooks() {
    runSafe("Unlimited replay hooks") {
        val updateHook = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam<*>) {
                if (state.enableUnlimitedReplays) param.result = null
            }
        }
        val parseHook = object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam<*>) {
                if (!state.enableUnlimitedReplays) return
                zeroReplayCountFields(param.thisObject)
                param.result?.takeIf { it !== param.thisObject }?.let { zeroReplayCountFields(it) }
            }
        }
        val syncHook = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam<*>) {
                if (state.enableUnlimitedReplays) param.result = null
            }
        }

        var updateHooks = 0
        if (InstagramDexKitCache.isCacheValid()) {
            InstagramDexKitCache.loadMethod("Replays_update", appClassLoader)?.let { method ->
                val signature = "${methodKey(method)}:replay_update_cached"
                if (hookedDexMethods.add(signature)) {
                    XposedBridge.hookMethod(method, updateHook)
                    updateHooks++
                }
            }
        }
        dexBridge.findMethodsUsingStrings(
            "Entry should exist before function call",
            "Visual message is missing from thread entry"
        ).forEach { method ->
            if (method.returnType != Void.TYPE) return@forEach
            val signature = "${method.declaringClass.name}.${method.name}:replay_update"
            if (!hookedDexMethods.add(signature)) return@forEach
            method.isAccessible = true
            XposedBridge.hookMethod(method, updateHook)
            if (updateHooks == 0) InstagramDexKitCache.saveMethod("Replays_update", method)
            updateHooks++
        }

        var parseHooks = 0
        if (InstagramDexKitCache.isCacheValid()) {
            InstagramDexKitCache.loadMethods("Replays_parse", appClassLoader)?.forEach { method ->
                val signature = "${methodKey(method)}:replay_parse_cached"
                if (hookedDexMethods.add(signature)) {
                    XposedBridge.hookMethod(method, parseHook)
                    parseHooks++
                }
            }
        }
        val parsedMethods = ArrayList<Method>()
        dexBridge.findMethodsUsingStrings("seen_count", "tap_models").forEach { method ->
            val signature = "${method.declaringClass.name}.${method.name}:replay_parse"
            if (!hookedDexMethods.add(signature)) return@forEach
            method.isAccessible = true
            XposedBridge.hookMethod(method, parseHook)
            parsedMethods += method
            parseHooks++
        }
        if (parsedMethods.isNotEmpty()) InstagramDexKitCache.saveMethods("Replays_parse", parsedMethods)

        var syncHooks = 0
        if (InstagramDexKitCache.isCacheValid()) {
            InstagramDexKitCache.loadMethod("Replays_sync", appClassLoader)?.let { method ->
                val signature = "${methodKey(method)}:replay_sync_cached"
                if (hookedDexMethods.add(signature)) {
                    XposedBridge.hookMethod(method, syncHook)
                    syncHooks++
                }
            }
        }
        dexBridge.findMethodsByParamTypesWithWildcards(
            returnType = "void",
            paramTypeNames = listOf("com.instagram.common.session.UserSession", null, null)
        ).firstOrNull { Modifier.isSynchronized(it.modifiers) }?.let { method ->
            val signature = "${methodKey(method)}:replay_sync"
            if (hookedDexMethods.add(signature)) {
                method.isAccessible = true
                XposedBridge.hookMethod(method, syncHook)
                InstagramDexKitCache.saveMethod("Replays_sync", method)
                syncHooks++
            }
        }
        logInfo("Installed unlimited replay hooks update=$updateHooks parse=$parseHooks sync=$syncHooks")
    }
}


internal fun InstagramHooks.zeroReplayCountFields(target: Any?) {
    if (target == null) return
    var cls: Class<*>? = target.javaClass
    while (cls != null && cls != Any::class.java) {
        cls.declaredFields.forEach { field ->
            if (field.type != java.lang.Integer.TYPE) return@forEach
            runCatching {
                field.isAccessible = true
                val value = field.getInt(target)
                if (value in 1..10) field.setInt(target, 0)
            }
        }
        cls = cls.superclass
    }
}


internal fun InstagramHooks.installGhostPermanentViewHook() {
    runSafe("Permanent view parser hook") {
        val hook = object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam<*>) {
                if (!state.permanentViewMode) return
                applyPermanentViewMode(param.result)
            }
        }
        if (InstagramDexKitCache.isCacheValid()) {
            InstagramDexKitCache.loadMethod("ViewOnceMedia", appClassLoader)?.let { cached ->
                val signature = "${methodKey(cached)}:permanent_view_cached"
                if (hookedDexMethods.add(signature)) {
                    XposedBridge.hookMethod(cached, hook)
                    logInfo("DexKit cached hook installed: ViewOnceMedia -> $signature")
                }
                return@runSafe
            }
        }
        val target = dexBridge.findMethodsUsingStrings("archived_media_timestamp", "view_mode")
            .filter { it.parameterTypes.size == 1 }
            .firstOrNull { it.returnType != Void.TYPE }
            ?: dexBridge.findMethodsUsingStrings("archived_media_timestamp", "view_mode")
                .firstOrNull { it.parameterTypes.size == 1 }
            ?: return@runSafe
        val signature = "${target.declaringClass.name}.${target.name}:permanent_view"
        if (!hookedDexMethods.add(signature)) return@runSafe
        target.isAccessible = true
        XposedBridge.hookMethod(target, hook)
        InstagramDexKitCache.saveMethod("ViewOnceMedia", target)
        logInfo("Installed permanent-view parser hook on ${target.declaringClass.name}.${target.name}")
    }
}


internal fun InstagramHooks.applyPermanentViewMode(result: Any?) {
    if (result == null) return
    var seenCount = 0
    var cls: Class<*>? = result.javaClass
    while (cls != null && cls != Any::class.java) {
        cls.declaredFields.forEach { field ->
            if (field.type == java.lang.Integer.TYPE) {
                runCatching {
                    field.isAccessible = true
                    seenCount = field.getInt(result)
                }
            }
        }
        cls = cls.superclass
    }

    cls = result.javaClass
    while (cls != null && cls != Any::class.java) {
        cls.declaredFields.forEach { field ->
            if (field.type != String::class.java) return@forEach
            runCatching {
                field.isAccessible = true
                when (field.get(result) as? String) {
                    "once" -> if (seenCount < 1) field.set(result, "permanent")
                    "replayable", "allow_replay" -> if (seenCount < 2) field.set(result, "permanent")
                }
            }
        }
        cls = cls.superclass
    }
}


internal fun InstagramHooks.installGhostEphemeralKeepHooks() {
    runSafe("Keep ephemeral hooks") {
        val blockHook = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam<*>) {
                if (state.keepEphemeralMessages) param.result = null
            }
        }
        val expiryHook = object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam<*>) {
                if (!state.keepEphemeralMessages) return
                clearExpiryTimestamp(param.thisObject)
                param.result?.takeIf { it !== param.thisObject }?.let { clearExpiryTimestamp(it) }
            }
        }

        var vanishHooks = 0
        if (InstagramDexKitCache.isCacheValid()) {
            InstagramDexKitCache.loadMethod("Ephemeral_vanish", appClassLoader)?.let { method ->
                val signature = "${methodKey(method)}:ephemeral_vanish_cached"
                if (hookedDexMethods.add(signature)) {
                    XposedBridge.hookMethod(method, blockHook)
                    vanishHooks++
                }
            }
        }
        dexBridge.findMethodsUsingStrings("igThreadIgid")
            .filter { method ->
                method.returnType == Void.TYPE &&
                    method.parameterTypes.size == 2 &&
                    method.parameterTypes[0].name == "com.instagram.model.direct.DirectThreadKey" &&
                    method.parameterTypes[1] == java.lang.Boolean.TYPE
            }
            .forEach { method ->
                val signature = "${method.declaringClass.name}.${method.name}:ephemeral_vanish"
                if (!hookedDexMethods.add(signature)) return@forEach
                method.isAccessible = true
                XposedBridge.hookMethod(method, blockHook)
                if (vanishHooks == 0) InstagramDexKitCache.saveMethod("Ephemeral_vanish", method)
                vanishHooks++
        }

        var serverHooks = 0
        if (InstagramDexKitCache.isCacheValid()) {
            InstagramDexKitCache.loadMethod("Ephemeral_ping", appClassLoader)?.let { method ->
                val signature = "${methodKey(method)}:ephemeral_ping_cached"
                if (hookedDexMethods.add(signature)) {
                    XposedBridge.hookMethod(method, blockHook)
                    serverHooks++
                }
            }
        }
        dexBridge.findMethodsUsingStrings("mark_ephemeral_item_ranges_viewed")
            .firstOrNull { it.returnType == Void.TYPE }
            ?.let { method ->
                val signature = "${methodKey(method)}:ephemeral_ping"
                if (hookedDexMethods.add(signature)) {
                    method.isAccessible = true
                    XposedBridge.hookMethod(method, blockHook)
                    InstagramDexKitCache.saveMethod("Ephemeral_ping", method)
                    serverHooks++
                }
            }

        var expiryHooks = 0
        if (InstagramDexKitCache.isCacheValid()) {
            InstagramDexKitCache.loadMethods("Ephemeral_expiry", appClassLoader)?.forEach { method ->
                val signature = "${methodKey(method)}:ephemeral_expiry_cached"
                if (hookedDexMethods.add(signature)) {
                    XposedBridge.hookMethod(method, expiryHook)
                    expiryHooks++
                }
            }
        }
        val expiryMethods = ArrayList<Method>()
        dexBridge.findMethodsUsingStrings("message_expiration_timestamp_ms").forEach { method ->
            val signature = "${method.declaringClass.name}.${method.name}:ephemeral_expiry"
            if (!hookedDexMethods.add(signature)) return@forEach
            method.isAccessible = true
            XposedBridge.hookMethod(method, expiryHook)
            expiryMethods += method
            expiryHooks++
        }
        if (expiryMethods.isNotEmpty()) InstagramDexKitCache.saveMethods("Ephemeral_expiry", expiryMethods)
        logInfo("Installed keep-ephemeral hooks vanish=$vanishHooks server=$serverHooks expiry=$expiryHooks")
    }
}


internal fun InstagramHooks.clearExpiryTimestamp(target: Any?) {
    if (target == null) return
    val now = System.currentTimeMillis()
    val year2100 = 4_102_444_800_000L
    var cls: Class<*>? = target.javaClass
    while (cls != null && cls != Any::class.java) {
        cls.declaredFields.forEach { field ->
            if (field.type != java.lang.Long.TYPE) return@forEach
            runCatching {
                field.isAccessible = true
                val value = field.getLong(target)
                if (value > now && value < year2100) field.setLong(target, 0L)
            }
        }
        cls = cls.superclass
    }
}


internal fun InstagramHooks.installKeepUnsentMessagesHooks() {
    runSafe("Keep unsent messages hooks") {
        loadKeepUnsentDeletedIds(androidContext)
        fun hookKeepUnsentMethods(
            cacheKey: String,
            signatureSuffix: String,
            methods: List<Method>,
            hook: XC_MethodHook,
            afterHook: ((Method) -> Int)? = null,
            save: Boolean = true
        ): Int {
            var hooked = 0
            val saved = ArrayList<Method>()
            methods.forEach { method ->
                val signature = "${methodKey(method)}:$signatureSuffix"
                if (!hookedDexMethods.add(signature)) return@forEach
                runCatching {
                    method.isAccessible = true
                    XposedBridge.hookMethod(method, hook)
                    saved += method
                    hooked++
                    afterHook?.let { hooked += it(method) }
                }.onFailure { logError("Failed keep-unsent hook $signature", it) }
            }
            if (save && saved.isNotEmpty()) InstagramDexKitCache.saveMethods(cacheKey, saved)
            return hooked
        }

        fun hookCachedKeepUnsentMethods(
            cacheKey: String,
            signatureSuffix: String,
            hook: XC_MethodHook,
            afterHook: ((Method) -> Int)? = null,
            validator: (Method) -> Boolean = { true }
        ): Int {
            if (!InstagramDexKitCache.isCacheValid()) return 0
            val cached = InstagramDexKitCache.loadMethods(cacheKey, appClassLoader).orEmpty()
                .filter(validator)
            if (cached.isEmpty()) return 0
            val hooked = hookKeepUnsentMethods(cacheKey, signatureSuffix, cached, hook, afterHook, save = false)
            if (hooked > 0) logInfo("Installed cached keep-unsent hooks $cacheKey=$hooked")
            return hooked
        }

        fun isRenderMethod(method: Method): Boolean = method.parameterTypes.size == 1

        fun isProcessMethod(method: Method): Boolean =
            method.returnType == Void.TYPE &&
                method.parameterTypes.size == 4 &&
                method.parameterTypes[1] == String::class.java &&
                List::class.java.isAssignableFrom(method.parameterTypes[2]) &&
                method.parameterTypes[3] == java.lang.Boolean.TYPE

        fun isRealtimeRemoveMethod(method: Method): Boolean = method.parameterTypes.size == 8

        fun isStoreDeleteMethod(method: Method): Boolean =
            method.returnType == Void.TYPE &&
                method.parameterTypes.size == 5 &&
                method.parameterTypes[1] == java.lang.Integer::class.java &&
                method.parameterTypes[2] == String::class.java &&
                method.parameterTypes[3] == String::class.java &&
                method.parameterTypes[4] == java.lang.Boolean.TYPE

        fun isLegacyPushMethod(method: Method): Boolean =
            method.returnType == Void.TYPE &&
                method.parameterTypes.isNotEmpty() &&
                !Modifier.isStatic(method.modifiers)

        fun hookCachedStoreDeleteMethods(hook: XC_MethodHook): Int {
            if (!InstagramDexKitCache.isCacheValid()) return 0
            val cached = InstagramDexKitCache.loadMethods("KeepUnsent_store_delete", appClassLoader).orEmpty()
            if (cached.isEmpty()) return 0
            var hooked = 0
            cached.forEach { method ->
                if (method.returnType != Void.TYPE) return@forEach
                val signature = "${methodKey(method)}:keep_unsent_store_delete_cached"
                if (!hookedDexMethods.add(signature)) return@forEach
                runCatching {
                    method.isAccessible = true
                    XposedBridge.hookMethod(method, hook)
                    hooked++
                    if (isStoreDeleteMethod(method)) {
                        hooked += hookKeepUnsentStoreDeleteWrappers(method.declaringClass, hook).size
                    }
                }.onFailure { logError("Failed cached keep-unsent store hook $signature", it) }
            }
            if (hooked > 0) logInfo("Installed cached keep-unsent hooks KeepUnsent_store_delete=$hooked")
            return hooked
        }

        val renderHook = object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam<*>) {
                if (!state.keepUnsentMessages) return
                val result = param.result as? List<*> ?: return
                val filtered = filterRemoveOperations(result)
                if (filtered !== result) param.result = filtered
            }
        }
        var renderHooks = hookCachedKeepUnsentMethods(
            "KeepUnsent_render_results",
            "keep_unsent_render_cached",
            renderHook,
            validator = ::isRenderMethod
        )
        if (renderHooks == 0) {
            renderHooks = hookKeepUnsentMethods(
                "KeepUnsent_render_results",
                "keep_unsent_render",
                dexBridge.findMethodsUsingStringsConstrained(
                    listOf("replace_message", "remove_message", "noop"),
                    paramCount = 1
                ).filter(::isRenderMethod),
                renderHook
            )
        }

        val processHook = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam<*>) {
                if (!state.keepUnsentMessages) return
                val operations = param.args?.getOrNull(2) as? List<*> ?: return
                val deleteIds = collectRemoveOperationIds(operations)
                if (deleteIds.isNotEmpty()) {
                    rememberKeepUnsentDeletedIds(deleteIds, operations)
                    rememberScopedDeleteIds(param, deleteIds)
                }
                val filtered = filterRemoveOperations(operations)
                if (filtered !== operations) param.args[2] = filtered
            }

            override fun afterHookedMethod(param: MethodHookParam<*>) {
                restoreScopedDeleteIds(param)
            }
        }
        var processHooks = hookCachedKeepUnsentMethods(
            "KeepUnsent_process_ops",
            "keep_unsent_process_cached",
            processHook,
            validator = ::isProcessMethod
        )
        if (processHooks == 0) {
            processHooks = hookKeepUnsentMethods(
                "KeepUnsent_process_ops",
                "keep_unsent_process",
                dexBridge.findMethodsUsingStringsConstrained(
                    listOf("process_start", "process_end"),
                    paramCount = 4,
                    returnType = "void"
                ).filter(::isProcessMethod),
                processHook
            )
        }

        val realtimeHook = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam<*>) {
                if (!state.keepUnsentMessages) return
                val deleteIds = collectRealtimeRemoveIds(param.args)
                if (deleteIds.isNotEmpty()) {
                    rememberKeepUnsentDeletedIds(deleteIds, param.args)
                    rememberScopedDeleteIds(param, deleteIds)
                }
            }

            override fun afterHookedMethod(param: MethodHookParam<*>) {
                restoreScopedDeleteIds(param)
            }
        }
        var realtimeHooks = hookCachedKeepUnsentMethods(
            "KeepUnsent_delta_remove",
            "keep_unsent_delta_remove_cached",
            realtimeHook,
            validator = ::isRealtimeRemoveMethod
        )
        if (realtimeHooks == 0) {
            realtimeHooks = hookKeepUnsentMethods(
                "KeepUnsent_delta_remove",
                "keep_unsent_delta_remove",
                dexBridge.findMethodsUsingStringsConstrained(
                    listOf(
                        "NewMessageDeltaProcessor",
                        "Invalid DirectMessage format",
                        "persist_message_success",
                        "remove"
                    ),
                    paramCount = 8
                ).filter(::isRealtimeRemoveMethod),
                realtimeHook
            )
        }

        val legacyHook = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam<*>) {
                if (state.keepUnsentMessages && containsLegacyDeleteItemPayload(param.args)) {
                    rememberKeepUnsentDeletedIds(collectUsefulIdsDeep(param.args), param.args)
                    param.result = null
                }
            }
        }
        var legacyHooks = hookCachedKeepUnsentMethods(
            "KeepUnsent_legacy_push",
            "keep_unsent_legacy_cached",
            legacyHook,
            validator = ::isLegacyPushMethod
        )
        if (legacyHooks == 0) {
            val legacyMethods = dexBridge.findMethodsUsingStrings(
                "direct_v2_delete_item",
                "direct_v2_edit_message",
                "direct_v2_reply_reminder"
            ).map { it.declaringClass }
                .toSet()
                .flatMap { clazz ->
                    clazz.declaredMethods
                        .filter(::isLegacyPushMethod)
                }
            legacyHooks = hookKeepUnsentMethods("KeepUnsent_legacy_push", "keep_unsent_legacy", legacyMethods, legacyHook)
        }

        val storeHook = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam<*>) {
                if (!state.keepUnsentMessages) return
                if (isScopedRemoteDelete(param.args) || isOneIdServerDelete(param.args)) {
                    rememberKeepUnsentDeletedIds(collectUsefulIdsDeep(param.args), param.args)
                    param.result = null
                }
            }
        }
        var storeHooks = hookCachedStoreDeleteMethods(storeHook)
        if (storeHooks == 0) {
            val discoveredStoreMethods = dexBridge.findMethodsUsingStringsConstrained(
                listOf("Client context should not be null if messageId is null."),
                paramCount = 5,
                returnType = "void"
            ).filter(::isStoreDeleteMethod)
            val wrapperMethods = ArrayList<Method>()
            storeHooks = hookKeepUnsentMethods(
                "KeepUnsent_store_delete",
                "keep_unsent_store_delete",
                discoveredStoreMethods,
                storeHook,
                afterHook = { method ->
                    val wrappers = hookKeepUnsentStoreDeleteWrappers(method.declaringClass, storeHook)
                    wrapperMethods += wrappers
                    wrappers.size
                },
                save = false
            )
            if (discoveredStoreMethods.isNotEmpty() || wrapperMethods.isNotEmpty()) {
                InstagramDexKitCache.saveMethods("KeepUnsent_store_delete", discoveredStoreMethods + wrapperMethods)
            }
        }

        val rowHooks = installKeepUnsentDeletedIndicatorHooks()

        logInfo("Installed keep-unsent hooks render=$renderHooks process=$processHooks realtime=$realtimeHooks legacy=$legacyHooks store=$storeHooks rows=$rowHooks")
    }
}


internal fun InstagramHooks.filterRemoveOperations(operations: List<*>): List<*> {
    var changed = false
    val filtered = ArrayList<Any?>()
    operations.forEach { operation ->
        if (isLikelyRemoveMessageOperation(operation)) {
            rememberKeepUnsentDeletedIds(collectStringFields(operation), operation)
            changed = true
        } else {
            filtered += operation
        }
    }
    return if (changed) filtered else operations
}


internal fun InstagramHooks.isLikelyRemoveMessageOperation(operation: Any?): Boolean {
    if (operation == null) return false
    val className = operation.javaClass.name
    if (className.endsWith(".WH1") || operation.javaClass.simpleName == "WH1") return true

    var stringFieldCount = 0
    var hasMessageModelObject = false
    var nonStringObjects = 0
    var cls: Class<*>? = operation.javaClass
    var depth = 0
    while (cls != null && cls != Any::class.java && depth++ < 4) {
        cls.declaredFields.forEach { field ->
            if (Modifier.isStatic(field.modifiers) || field.isSynthetic) return@forEach
            runCatching {
                field.isAccessible = true
                val value = field.get(operation) ?: return@forEach
                if (value is String) {
                    stringFieldCount++
                } else if (!isPrimitiveLike(value)) {
                    nonStringObjects++
                    if (looksLikeDirectMessageModel(value)) hasMessageModelObject = true
                }
            }
        }
        cls = cls.superclass
    }
    return stringFieldCount >= 2 && nonStringObjects > 0 && !hasMessageModelObject
}


internal fun InstagramHooks.containsLegacyDeleteItemPayload(args: Array<Any?>?): Boolean {
    return args?.any { containsStringFieldValue(it, "direct_v2_delete_item") } == true
}


internal fun InstagramHooks.containsStringFieldValue(value: Any?, target: String): Boolean {
    if (value == null) return false
    if (value == target) return true
    var cls: Class<*>? = value.javaClass
    var depth = 0
    while (cls != null && cls != Any::class.java && depth++ < 4) {
        cls.declaredFields.forEach { field ->
            if (Modifier.isStatic(field.modifiers) || field.isSynthetic || field.type != String::class.java) return@forEach
            val found = runCatching {
                field.isAccessible = true
                field.get(value) == target
            }.getOrDefault(false)
            if (found) return true
        }
        cls = cls.superclass
    }
    return false
}


internal fun InstagramHooks.isOneIdServerDelete(args: Array<Any?>?): Boolean {
    if (args == null) return false
    val clientContext: String?
    val messageId: String?
    if (args.size == 3) {
        clientContext = args.getOrNull(1) as? String
        messageId = args.getOrNull(2) as? String
    } else if (args.size == 5) {
        clientContext = args.getOrNull(2) as? String
        messageId = args.getOrNull(3) as? String
    } else {
        return false
    }
    return isUsefulMessageId(clientContext) xor isUsefulMessageId(messageId)
}


internal fun InstagramHooks.isUsefulMessageId(value: String?): Boolean {
    val trimmed = value?.trim().orEmpty()
    val lower = trimmed.lowercase(Locale.US)
    return trimmed.length >= 4 &&
        lower !in setOf("null", "none", "remove", "remove_message", "direct_v2_delete_item")
}


internal fun InstagramHooks.looksLikeDirectMessageModel(value: Any?): Boolean {
    if (value == null) return false
    var hasMessageIdGetter = false
    var hasClientContextGetter = false
    var cls: Class<*>? = value.javaClass
    var depth = 0
    while (cls != null && cls != Any::class.java && depth++ < 4) {
        cls.declaredMethods.forEach { method ->
            if (method.parameterTypes.isNotEmpty() || method.returnType != String::class.java) return@forEach
            if (method.name == "A0o") hasMessageIdGetter = true
            if (method.name == "A0p") hasClientContextGetter = true
        }
        cls = cls.superclass
    }
    return hasMessageIdGetter && hasClientContextGetter
}


internal fun InstagramHooks.isPrimitiveLike(value: Any): Boolean {
    val cls = value.javaClass
    return value is Number ||
        value is Boolean ||
        value is Char ||
        cls.isEnum
}


internal fun InstagramHooks.installCopyBioModelHooks() {
    runSafe("Copy bio model hooks") {
        var hooked = 0
        arrayOf("com.instagram.user.model.LiveTreeUserDict", "p000X.C2A5", "X.C2A5").forEach { className ->
            hooked += hookBiographyStringMethods(className, exactOnly = true)
        }
        hooked += hookBiographyHashMethods()
        hooked += hookDexDiscoveredBiographyClasses()
        hooked += hookProfileActionSheetControllers()
        logInfo("Installed copy-bio source-style hooks=$hooked")
    }
}


internal fun InstagramHooks.hookDexDiscoveredBiographyClasses(): Int {
    val persisted = if (InstagramDexKitCache.isCacheValid()) {
        InstagramDexKitCache.loadString("CopyBio_Classes")
    } else null
    if (!persisted.isNullOrBlank()) {
        val classNames = persisted.split('\u0000').filter { it.isNotBlank() }
        return classNames.sumOf { hookBiographyStringMethods(it, exactOnly = false) }
    }
    if (copyBioClassesCached) {
        return copyBioCachedClassNames.sumOf { hookBiographyStringMethods(it, exactOnly = false) }
    }
    var hooked = 0
    val seen = HashSet<String>()
    arrayOf("biography", "biography_with_entities", "profile_header_bio").forEach { marker ->
        dexBridge.findClassNamesUsingStrings(marker).forEach { className ->
            if (!seen.add(className)) return@forEach
            hooked += hookBiographyStringMethods(className, exactOnly = false)
        }
    }
    copyBioClassesCached = true
    copyBioCachedClassNames.addAll(seen)
    if (seen.isNotEmpty()) {
        InstagramDexKitCache.saveString("CopyBio_Classes", seen.joinToString("\u0000"))
    }
    return hooked
}


internal fun InstagramHooks.hookBiographyStringMethods(className: String, exactOnly: Boolean): Int {
    val cls = runCatching { Class.forName(className, false, appClassLoader) }.getOrNull() ?: return 0
    var hooked = 0
    cls.declaredMethods.forEach { method ->
        if (method.parameterTypes.isNotEmpty() || method.returnType != String::class.java) return@forEach
        if (exactOnly && method.name != "BCv") return@forEach
        if (!exactOnly && !looksLikeBiographyGetterMethod(cls, method)) return@forEach
        val signature = "${cls.name}.${method.name}:copy_bio_getter"
        if (!hookedDexMethods.add(signature)) return@forEach
        method.isAccessible = true
        XposedBridge.hookMethod(
            method,
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam<*>) {
                    if (!state.enableCopyBio) return
                    val bio = (param.result as? String)?.trim().orEmpty()
                    if (!isReliableBioText(bio)) return
                    rememberBioText(findUsernameOnModel(param.thisObject), bio)
                }
            }
        )
        hooked++
    }
    return hooked
}


internal fun InstagramHooks.hookBiographyHashMethods(): Int {
    var hooked = 0
    dexBridge.findMethodsUsingNumbers(BIOGRAPHY_HASH).forEach { method ->
        if (method.returnType != String::class.java && method.returnType != Any::class.java) return@forEach
        val signature = "${method.declaringClass.name}.${method.name}:copy_bio_hash"
        if (!hookedDexMethods.add(signature)) return@forEach
        method.isAccessible = true
        XposedBridge.hookMethod(
            method,
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam<*>) {
                    if (!state.enableCopyBio) return
                    val bio = (param.result as? String)?.trim().orEmpty()
                    if (bio.isBlank() || isNeverBioText(bio.lowercase(Locale.US))) return
                    val model = param.thisObject ?: param.args?.firstOrNull()
                    rememberExactBioText(findUsernameOnModel(model), bio, "hash:${method.name}")
                }
            }
        )
        hooked++
    }
    return hooked
}


internal fun InstagramHooks.hookProfileActionSheetControllers(): Int {
    var hooked = 0
    dexBridge.findClassNamesUsingStrings("copy_profile_url").forEach { className ->
        val cls = runCatching { Class.forName(className, false, appClassLoader) }.getOrNull() ?: return@forEach
        runCatching {
            XposedBridge.hookAllConstructors(
                cls,
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam<*>) {
                        if (state.enableCopyBio || state.showFollowerToast) rememberProfileControllerUser(param.thisObject)
                    }
                }
            )
        }
        cls.declaredMethods.filter { it.parameterTypes.size <= 3 }.forEach { method ->
            val signature = "${cls.name}.${method.name}:copy_bio_controller"
            if (!hookedDexMethods.add(signature)) return@forEach
            method.isAccessible = true
            XposedBridge.hookMethod(
                method,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam<*>) {
                        if (state.enableCopyBio || state.showFollowerToast) rememberProfileControllerUser(param.thisObject)
                    }
                }
            )
        }
        hooked++
    }
    return hooked
}


internal fun InstagramHooks.rememberProfileControllerUser(controller: Any?) {
    val user = findInstagramUserObject(controller) ?: return
    val username = extractUsernameFromUser(user)
    if (state.showFollowerToast) rememberFollowDisplayName(user, username)
    val bio = extractBiographyFromUser(user)?.trim().orEmpty()
    if (bio.isBlank() || isNeverBioText(bio.lowercase(Locale.US))) return
    rememberBioText(username, bio)
    currentProfileBioText = bio
    currentProfileUsername = normalizeUsername(username).ifBlank { null }
    currentProfileBioAtMs = System.currentTimeMillis()
}


internal fun InstagramHooks.findInstagramUserObject(owner: Any?): Any? {
    if (owner == null) return null
    if (owner.javaClass.name == "com.instagram.user.model.User") return owner
    var cls: Class<*>? = owner.javaClass
    var checked = 0
    while (cls != null && cls != Any::class.java && checked < 80) {
        cls.declaredFields.forEach { field ->
            if (checked++ >= 80) return@forEach
            runCatching {
                field.isAccessible = true
                val value = field.get(owner)
                if (value?.javaClass?.name == "com.instagram.user.model.User") return value
            }
        }
        cls = cls.superclass
    }
    return null
}


internal fun InstagramHooks.extractUsernameFromUser(user: Any?): String? {
    if (user != null && (userClass?.isInstance(user) == true || user.javaClass.name == "com.instagram.user.model.User")) {
        userUsernameGetter?.let { getter ->
            runCatching { getter.invoke(user) as? String }
                .getOrNull()
                ?.takeIf { normalizeUsername(it).isNotBlank() }
                ?.let { return it }
        }
    }
    invokeStringNoArg(user, "getUsername")?.takeIf { normalizeUsername(it).isNotBlank() }?.let { return it }
    return findUsernameOnModel(userDict(user))
}


internal fun InstagramHooks.extractBiographyFromUser(user: Any?): String? {
    val dict = userDict(user)
    invokeStringNoArg(dict, "BCv")?.let { return it }
    return invokeBiographyByHash(dict)
}


internal fun InstagramHooks.userDict(user: Any?): Any? {
    if (user == null) return null
    return runCatching {
        val field = user.javaClass.getDeclaredField("A00")
        field.isAccessible = true
        field.get(user)
    }.getOrNull()
}


internal fun InstagramHooks.invokeBiographyByHash(dict: Any?): String? {
    if (dict == null) return null
    var cls: Class<*>? = dict.javaClass
    while (cls != null && cls != Any::class.java) {
        cls.declaredMethods.forEach { method ->
            runCatching {
                val params = method.parameterTypes
                method.isAccessible = true
                val value = when {
                    Modifier.isStatic(method.modifiers) &&
                        params.size == 2 &&
                        params[0].isAssignableFrom(dict.javaClass) &&
                        params[1] == java.lang.Integer.TYPE &&
                        (method.returnType == Any::class.java || method.returnType == String::class.java) ->
                        method.invoke(null, dict, BIOGRAPHY_HASH)
                    !Modifier.isStatic(method.modifiers) &&
                        params.size == 1 &&
                        params[0] == java.lang.Integer.TYPE &&
                        (method.returnType == Any::class.java || method.returnType == String::class.java) ->
                        method.invoke(dict, BIOGRAPHY_HASH)
                    else -> null
                }
                if (value is String) return value
            }
        }
        cls = cls.superclass
    }
    cls = dict.javaClass
    while (cls != null && cls != Any::class.java) {
        cls.declaredFields.forEach { field ->
            runCatching {
                field.isAccessible = true
                val value = field.get(dict) ?: return@forEach
                val getter = value.javaClass.getMethod("getOptionalStringValueByHashCode", java.lang.Integer.TYPE)
                (getter.invoke(value, BIOGRAPHY_HASH) as? String)?.let { return it }
            }
        }
        cls = cls.superclass
    }
    return null
}


internal fun InstagramHooks.maybeInstallCopyBioLongPress(textView: TextView) {
    if (!isProfileBioText(textView)) return
    rememberBioText(null, textView.text)
    synchronized(copyBioHookedTextViews) {
        if (!copyBioHookedTextViews.add(textView)) return
    }
    textView.isLongClickable = true
    textView.setOnLongClickListener { view ->
        val text = (view as? TextView)?.text?.toString()?.trim().orEmpty()
        if (text.isBlank()) return@setOnLongClickListener false
        copyTextToClipboard(view.context, "Instagram bio", text, "Bio copied")
        true
    }
}


internal fun InstagramHooks.maybeRememberProfileBioCandidate(textView: TextView) {
    val text = textView.text?.toString()?.trim().orEmpty()
    if (text.isBlank() || isNeverBioText(text.lowercase(Locale.US))) return
    val name = resourceEntryName(textView).orEmpty()
    val exactBioId = name == "profile_header_bio_text" ||
        name == "pbia_profile_header_bio" ||
        name == "biography" ||
        (name.contains("profile", ignoreCase = true) && name.contains("bio", ignoreCase = true))
    val score = scoreBioCandidate(textView.rootView, textView, text)
    val likelyBio = isReliableBioText(text) && (exactBioId || score >= 45 || (hasProfileBioAncestor(textView) && score >= 25))
    if (!likelyBio) return
    rememberBioText(findVisibleProfileUsername(textView.rootView), text)
}


internal fun InstagramHooks.maybeInjectProfileMenuCopyBio(anchor: TextView) {
    val text = anchor.text?.toString()?.trim().orEmpty()
    if (!text.equals("Copy profile URL", ignoreCase = true) && !text.equals("Copy profile url", ignoreCase = true)) return
    synchronized(copyBioProfileMenuRows) { copyBioProfileMenuRows.add(anchor) }
    rememberVisibleBio(anchor.rootView)
    copyBioMenuActiveUntilMs = System.currentTimeMillis() + 120_000L
    anchor.text = "Copy bio"
    anchor.isLongClickable = false
    val row = findMenuActionRow(anchor)
    val action = View.OnClickListener { view -> copyVisibleBio(view.context, anchor.rootView) }
    anchor.setOnClickListener(action)
    row?.takeIf { it !== anchor }?.let {
        it.isClickable = true
        it.setOnClickListener(action)
    }
}


internal fun InstagramHooks.handleCopyBioMenuClick(view: View): Boolean {
    if (!state.enableCopyBio || handlingCopyBioMenuClick.get()) return false
    if (!isCopyBioProfileMenuClickTarget(view)) return false
    handlingCopyBioMenuClick.set(true)
    return try {
        copyBioMenuActiveUntilMs = System.currentTimeMillis() + 120_000L
        rememberVisibleBio(view.rootView)
        copyVisibleBio(view.context, view.rootView)
        true
    } finally {
        handlingCopyBioMenuClick.set(false)
    }
}


internal fun InstagramHooks.copyVisibleBio(context: Context, root: View?) {
    val bio = bestKnownBioForRoot(root)
    if (!isReliableBioText(bio)) {
        Toast.makeText(context, "No bio found", Toast.LENGTH_SHORT).show()
        return
    }
    copyTextToClipboard(context, "Instagram bio", bio, "Bio copied")
}


internal fun InstagramHooks.bestKnownBioForRoot(root: View?): String {
    val searchRoot = bestProfileSearchRoot(root)
    rememberVisibleBio(searchRoot)
    val visibleUsername = findVisibleProfileUsername(searchRoot)
    val current = currentProfileBioText?.takeIf { System.currentTimeMillis() - currentProfileBioAtMs < 5 * 60_000L }
    val currentUser = currentProfileUsername
    if (isReliableBioText(current) &&
        (visibleUsername == null || currentUser == null || currentUser == normalizeUsername(visibleUsername))
    ) {
        return current!!.trim()
    }
    val visible = scanVisibleBioText(searchRoot)
    if (isReliableBioText(visible)) return visible.trim()
    val cached = normalizeUsername(visibleUsername).takeIf { it.isNotBlank() }?.let { recentBiosByUsername[it] }
    if (isReliableBioText(cached)) return cached!!.trim()
    if (lastSeenBioUsername != null &&
        visibleUsername != null &&
        lastSeenBioUsername == normalizeUsername(visibleUsername) &&
        isReliableBioText(lastSeenBioText)
    ) {
        return lastSeenBioText!!.trim()
    }
    return ""
}


internal fun InstagramHooks.rememberVisibleBio(root: View?) {
    val searchRoot = bestProfileSearchRoot(root)
    val bio = scanVisibleBioText(searchRoot)
    if (isReliableBioText(bio)) rememberBioText(findVisibleProfileUsername(searchRoot), bio)
}


internal fun InstagramHooks.bestProfileSearchRoot(root: View?): View? {
    val decor = currentActivity?.window?.decorView
    if (decor != null && (root == null || decor === root || decor.height >= root.height)) return decor
    return root
}


internal fun InstagramHooks.scanVisibleBioText(root: View?): String {
    if (root == null) return ""
    val best = BioCandidate("", Int.MIN_VALUE)
    var visited = 0
    fun visit(view: View) {
        if (visited++ > 600) return
        if (view is TextView) {
            val text = view.text?.toString()?.trim().orEmpty()
            val score = scoreBioCandidate(root, view, text)
            if (score > best.score) {
                best.text = text
                best.score = score
            }
        }
        if (view is ViewGroup) for (i in 0 until view.childCount) visit(view.getChildAt(i))
    }
    visit(root)
    return if (best.score >= 45 && isReliableBioText(best.text)) best.text else ""
}


internal fun InstagramHooks.isProfileBioText(textView: TextView): Boolean {
    val text = textView.text?.toString()?.trim().orEmpty()
    val name = resourceEntryName(textView).orEmpty().lowercase(Locale.US)
    if (name.contains("translation") || name.contains("translate")) return false
    if (isNeverBioText(text.lowercase(Locale.US))) return false
    if (name == "profile_header_bio_text" ||
        name == "pbia_profile_header_bio" ||
        name == "biography" ||
        (name.contains("profile") && name.contains("bio"))
    ) {
        return text.isNotBlank()
    }
    if (text.length < 2 || text.length > 300) return false
    if (text.startsWith("@")) return false
    return name.contains("bio") && hasProfileBioAncestor(textView)
}


internal fun InstagramHooks.hasProfileBioAncestor(view: View): Boolean {
    var current: View? = view
    repeat(8) {
        val hay = "${current?.let { resourceEntryName(it) }.orEmpty()} ${current?.javaClass?.name.orEmpty()}".lowercase(Locale.US)
        if ((hay.contains("profile") && hay.contains("bio")) ||
            hay.contains("profile_header") ||
            hay.contains("pbia_profile") ||
            hay.contains("user_profile_header")
        ) {
            return true
        }
        current = current?.parent as? View
    }
    return false
}


internal fun InstagramHooks.findVisibleProfileUsername(root: View?): String? {
    if (root == null) return null
    val best = UsernameCandidate(null, Int.MIN_VALUE)
    var visited = 0
    fun visit(view: View) {
        if (visited++ > 700) return
        if (view is TextView) {
            val name = resourceEntryName(view).orEmpty().lowercase(Locale.US)
            val raw = view.text?.toString()?.trim().orEmpty()
            val username = normalizeUsername(raw)
            if (username.isNotBlank() && raw.length <= 64) {
                var score = 0
                if (name.contains("username")) score += 80
                if (name.contains("profile_header") || name.contains("action_bar")) score += 35
                if (raw.startsWith("@")) score += 20
                if (hasProfileBioAncestor(view)) score += 10
                if (raw.contains(" ")) score -= 60
                runCatching {
                    val loc = IntArray(2)
                    view.getLocationOnScreen(loc)
                    if (loc[1] < maxOf(240, (view.rootView.height * 0.35f).roundToInt())) score += 20
                }
                if (score > best.score) {
                    best.username = username
                    best.score = score
                }
            }
        }
        if (view is ViewGroup) for (i in 0 until view.childCount) visit(view.getChildAt(i))
    }
    visit(root)
    return best.username?.takeIf { best.score >= 15 }
}


internal fun InstagramHooks.rememberBioText(username: String?, bioValue: CharSequence?) {
    val bio = bioValue?.toString()?.trim().orEmpty()
    if (!isReliableBioText(bio)) return
    lastSeenBioText = bio
    val cleanUser = normalizeUsername(username)
    if (cleanUser.isNotBlank()) {
        lastSeenBioUsername = cleanUser
        recentBiosByUsername[cleanUser] = bio
    }
    if (copyBioLogCount++ < 12) logInfo("Cached Instagram bio${cleanUser.takeIf { it.isNotBlank() }?.let { " for @$it" }.orEmpty()}")
}


internal fun InstagramHooks.rememberExactBioText(username: String?, bioValue: CharSequence?, source: String) {
    val bio = bioValue?.toString()?.trim().orEmpty()
    if (bio.isBlank() || isNeverBioText(bio.lowercase(Locale.US))) return
    lastSeenBioText = bio
    val cleanUser = normalizeUsername(username)
    if (cleanUser.isNotBlank()) {
        lastSeenBioUsername = cleanUser
        recentBiosByUsername[cleanUser] = bio
    }
    if (copyBioLogCount++ < 20) logInfo("Cached exact Instagram bio source=$source${cleanUser.takeIf { it.isNotBlank() }?.let { " for @$it" }.orEmpty()}")
}


internal fun InstagramHooks.findUsernameOnModel(model: Any?): String? {
    if (model == null) return null
    arrayOf("getUsername", "DJy", "BKR", "A0r").forEach { methodName ->
        val value = invokeStringNoArg(model, methodName)
        if (normalizeUsername(value).isNotBlank()) return value
    }
    var cls: Class<*>? = model.javaClass
    var depth = 0
    while (cls != null && cls != Any::class.java && depth++ < 3) {
        cls.declaredFields.forEach { field ->
            if (Modifier.isStatic(field.modifiers) || field.type != String::class.java) return@forEach
            runCatching {
                field.isAccessible = true
                val value = field.get(model) as? String
                if (normalizeUsername(value).isNotBlank() && field.name.lowercase(Locale.US).contains("user")) return value
            }
        }
        cls = cls.superclass
    }
    return null
}


internal fun InstagramHooks.invokeStringNoArg(target: Any?, methodName: String): String? {
    val value = invokeNoArgDeep(target, methodName)
    return value as? String
}


internal fun InstagramHooks.looksLikeBiographyGetterMethod(cls: Class<*>, method: Method): Boolean {
    val hay = "${cls.name} ${method.name}".lowercase(Locale.US)
    return hay.contains("biograph") || hay.contains("profile_header_bio") || hay.contains("bio_text")
}


internal fun InstagramHooks.isReliableBioText(value: String?): Boolean {
    val text = value?.trim().orEmpty()
    if (text.length < 2 || text.length > 500) return false
    val lower = text.lowercase(Locale.US)
    if (isNeverBioText(lower)) return false
    if (looksLikeLinkOnly(text) || looksLikeDisplayNameOnly(text)) return false
    return looksLikeBioContent(text)
}


internal fun InstagramHooks.scoreBioCandidate(root: View?, textView: TextView, value: String?): Int {
    val text = value?.trim().orEmpty()
    if (text.length < 2 || text.length > 500) return Int.MIN_VALUE
    val lower = text.lowercase(Locale.US)
    if (isNeverBioText(lower)) return Int.MIN_VALUE
    val name = resourceEntryName(textView).orEmpty().lowercase(Locale.US)
    val exactBioId = name.contains("bio") || name.contains("biography")
    if (!exactBioId) return Int.MIN_VALUE
    if (looksLikeLinkOnly(text)) return Int.MIN_VALUE

    var score = 120
    if (hasProfileBioAncestor(textView)) score += 35
    if (text.contains('\n')) score += 45
    if (lower.contains("@") || lower.contains("http") || lower.contains("linktr") ||
        lower.contains(".com") || lower.contains("mail")
    ) {
        score += 12
    }
    if (text.contains(" ") || text.contains(":")) score += 15
    score += minOf(30, text.length / 4)
    runCatching {
        val loc = IntArray(2)
        textView.getLocationOnScreen(loc)
        val rootHeight = root?.height ?: textView.rootView?.height ?: 0
        if (rootHeight > 0 && loc[1] > rootHeight * 0.58f) score -= 120
        if (rootHeight > 0 && loc[1] < rootHeight * 0.08f) score -= 40
    }
    return score
}


internal fun InstagramHooks.looksLikeLinkOnly(value: String?): Boolean {
    val text = value?.trim().orEmpty()
    if (text.isBlank() || text.contains('\n')) return false
    val compact = text.lowercase(Locale.US).replace(" ", "")
    val urlish = compact.startsWith("http://") ||
        compact.startsWith("https://") ||
        compact.startsWith("www.") ||
        compact.startsWith("linktr.ee/") ||
        compact.contains("instagram.com/") ||
        compact.contains("youtube.com/") ||
        compact.contains("youtu.be/") ||
        compact.contains(".com/") ||
        compact.endsWith(".com") ||
        compact.contains(".in/") ||
        compact.endsWith(".in")
    val emailish = compact.matches(emailPattern)
    return (urlish || emailish) && text.split(whitespacePattern).size <= 2
}


internal fun InstagramHooks.looksLikeDisplayNameOnly(value: String?): Boolean {
    val text = value?.trim().orEmpty()
    if (text.length < 2 || text.length > 48) return false
    val lower = text.lowercase(Locale.US)
    if (text.contains('\n') || lower.contains("@") || lower.contains("http")) return false
    if (text.contains("|") || text.contains(":") || text.contains("/") || text.contains("&")) return false
    if (text.split(whitespacePattern).size > 2) return false
    if (text.any { it.isDigit() }) return false
    var offset = 0
    while (offset < text.length) {
        val codePoint = text.codePointAt(offset)
        val type = Character.getType(codePoint)
        if (type == Character.OTHER_SYMBOL.toInt() || type == Character.MATH_SYMBOL.toInt()) return false
        offset += Character.charCount(codePoint)
    }
    return text.matches(displayNamePattern)
}


internal fun InstagramHooks.looksLikeBioContent(value: String?): Boolean {
    val text = value?.trim().orEmpty()
    if (text.length < 2 || text.length > 500) return false
    val lower = text.lowercase(Locale.US)
    if (isNeverBioText(lower) || looksLikeLinkOnly(text) || looksLikeDisplayNameOnly(text)) return false
    if (text.contains('\n')) return true
    if (text.split(whitespacePattern).size >= 3) return true
    if (text.contains("|") || text.contains(":") || text.contains("/") || text.contains("&")) return true
    var offset = 0
    while (offset < text.length) {
        val codePoint = text.codePointAt(offset)
        val type = Character.getType(codePoint)
        if (type == Character.OTHER_SYMBOL.toInt() || type == Character.MATH_SYMBOL.toInt()) return true
        offset += Character.charCount(codePoint)
    }
    return false
}


internal fun InstagramHooks.isNeverBioText(lower: String): Boolean {
    if (lower.isBlank()) return true
    if (lower.matches(Regex("@?\\d{6,}"))) return true
    if (lower.contains("translation")) return true
    return lower == "copy bio" ||
        lower == "copy profile url" ||
        lower == "copy profile link" ||
        lower == "edit profile" ||
        lower == "message" ||
        lower == "follow" ||
        lower == "following" ||
        lower == "id" ||
        lower == "posts" ||
        lower == "followers" ||
        lower == "restrict" ||
        lower == "block" ||
        lower == "report" ||
        lower == "about this account" ||
        lower == "hide your story" ||
        lower == "share this profile" ||
        lower == "qr code" ||
        lower == "add your bio" ||
        lower == "see translation" ||
        lower == "view translation" ||
        lower == "translate" ||
        lower == "original" ||
        lower.matches(Regex("\\d+(\\.\\d+)?[km]?")) ||
        lower.endsWith(" posts") ||
        lower.endsWith(" followers") ||
        lower.endsWith(" following") ||
        lower.contains("followers") ||
        lower.contains("following") ||
        lower.contains("posts")
}


internal fun InstagramHooks.normalizeUsername(value: String?): String {
    val clean = value?.trim()?.removePrefix("@").orEmpty()
    if (clean.length !in 2..30) return ""
    if (!clean.matches(Regex("[A-Za-z0-9._]+"))) return ""
    val lower = clean.lowercase(Locale.US)
    if (lower == "id" || isNeverBioText(lower)) return ""
    return if (lower == "instagram" || lower == "meta") lower else lower
}


internal fun InstagramHooks.findMenuActionRow(child: View): View? {
    var current: View? = child
    var best: View? = child
    repeat(8) {
        val parent = current?.parent as? View ?: return best
        if (parent.javaClass.name.contains("RecyclerView")) return current
        best = parent
        current = parent
    }
    return best
}


internal fun InstagramHooks.isCopyBioProfileMenuClickTarget(view: View): Boolean {
    if (!containsExactText(view, "copy bio", 0, intArrayOf(0))) return false
    var current: View? = view
    repeat(7) {
        val hay = "${current?.javaClass?.name.orEmpty()} ${current?.let { resourceEntryName(it) }.orEmpty()}".lowercase(Locale.US)
        if (hay.contains("recyclerview") || hay.contains("action_sheet") || hay.contains("menu") || hay.contains("sheet")) return true
        current = current?.parent as? View
    }
    return false
}


internal fun InstagramHooks.containsExactText(view: View?, lowerNeedle: String, depth: Int, visited: IntArray): Boolean {
    if (view == null || depth > 5 || visited[0]++ > 120) return false
    if (view is TextView && view.text?.toString()?.trim()?.lowercase(Locale.US) == lowerNeedle) return true
    if (view is ViewGroup) {
        for (i in 0 until view.childCount) if (containsExactText(view.getChildAt(i), lowerNeedle, depth + 1, visited)) return true
    }
    return false
}


internal fun InstagramHooks.rewriteCopyBioClipData(clip: ClipData): ClipData? {
    if (!state.enableCopyBio || System.currentTimeMillis() > copyBioMenuActiveUntilMs || !looksLikeInstagramProfileUrlClip(clip)) return null
    val bio = lastSeenBioText?.trim().orEmpty()
    if (!isReliableBioText(bio)) return null
    return ClipData.newPlainText("Instagram bio", bio)
}


internal fun InstagramHooks.looksLikeInstagramProfileUrlClip(clip: ClipData): Boolean {
    for (i in 0 until clip.itemCount) {
        val item = clip.getItemAt(i)
        if (looksLikeInstagramProfileUrl(item.text?.toString()) || looksLikeInstagramProfileUrl(item.uri?.toString())) return true
    }
    return false
}


internal fun InstagramHooks.looksLikeInstagramProfileUrl(value: String?): Boolean {
    val text = value?.trim().orEmpty()
    if (!text.contains("instagram.com/")) return false
    val uri = runCatching { Uri.parse(text) }.getOrNull() ?: return false
    val host = uri.host?.lowercase(Locale.US).orEmpty()
    if (!host.endsWith("instagram.com")) return false
    val segments = uri.pathSegments.orEmpty().filter { it.isNotBlank() }
    return segments.size == 1 && normalizeUsername(segments[0]).isNotBlank()
}


internal fun InstagramHooks.installCommentCopyLongPressHooks() {
    runSafe("Copy comment long-press hook") {
        val hook = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam<*>) {
                if (!state.enableCopyComment) return
                val text = extractCommentText(param.thisObject)?.trim().orEmpty()
                if (text.isBlank()) return
                val context = currentActivity ?: return
                showCommentCopyPopup(context, text)
            }
        }
        if (InstagramDexKitCache.isCacheValid()) {
            InstagramDexKitCache.loadMethods("CommentCopy_LongPress", appClassLoader)
                ?.takeIf { it.isNotEmpty() }
                ?.let { cached ->
                    cached.forEach { method ->
                        val signature = "${methodKey(method)}:copy_comment_cached"
                        if (hookedDexMethods.add(signature)) XposedBridge.hookMethod(method, hook)
                    }
                    logInfo("Installed cached copy-comment long-press hooks=${cached.size}")
                    return@runSafe
                }
        }
        val classFallbacks = dexBridge.findClassNamesUsingStrings("fb_comment_long_press")
            .flatMap { className ->
                runCatching { Class.forName(className, false, appClassLoader).declaredMethods.toList() }
                    .getOrDefault(emptyList())
            }
        val candidates = (dexBridge.findMethodsUsingStrings("fb_comment_long_press") +
            dexBridge.findMethodsUsingStrings("comment_row_component") +
            classFallbacks)
            .filter { it.name == "onLongPress" }
            .distinctBy(::methodKey)
        var hooked = 0
        candidates.forEach { method ->
            val signature = "${method.declaringClass.name}.${method.name}:copy_comment"
            if (!hookedDexMethods.add(signature)) return@forEach
            method.isAccessible = true
            XposedBridge.hookMethod(method, hook)
            hooked++
        }
        if (candidates.isNotEmpty()) InstagramDexKitCache.saveMethods("CommentCopy_LongPress", candidates)
        logInfo("Installed copy-comment long-press hooks=$hooked")
    }
}


internal fun InstagramHooks.extractCommentText(gestureListener: Any?): String? {
    if (gestureListener == null) return null
    if (InstagramDexKitCache.isCacheValid()) {
        val itemClass = InstagramDexKitCache.loadString("CommentCopy_ItemClass_v3")
        val textField = InstagramDexKitCache.loadString("CommentCopy_TextField_v3")
        if (!itemClass.isNullOrBlank() && !textField.isNullOrBlank()) {
            runCatching {
                val item = findCommentItemByClass(gestureListener, itemClass) ?: return@runCatching null
                if (!looksLikeCommentCopyItem(item)) return@runCatching null
                val field = item.javaClass.getDeclaredField(textField)
                field.isAccessible = true
                (field.get(item) as? String)?.takeIf { isLikelyReadableCommentText(it) }
            }.getOrNull()?.let { return it }
        }
    }
    return discoverCommentText(gestureListener)
}


internal fun InstagramHooks.findCommentItemByClass(gestureListener: Any, targetClassName: String): Any? {
    gestureListener.javaClass.declaredFields.forEach { first ->
        if (!isObfuscatedObjectField(first)) return@forEach
        runCatching {
            first.isAccessible = true
            val holder = first.get(gestureListener) ?: return@forEach
            holder.javaClass.declaredFields.forEach { second ->
                if (!isObfuscatedObjectField(second)) return@forEach
                runCatching {
                    second.isAccessible = true
                    val item = second.get(holder)
                    if (item != null && item.javaClass.name == targetClassName) return item
                }
            }
        }
    }
    return null
}


internal fun InstagramHooks.discoverCommentText(gestureListener: Any): String? {
    val userClass = runCatching { Class.forName("com.instagram.user.model.User", false, gestureListener.javaClass.classLoader) }.getOrNull()
    gestureListener.javaClass.declaredFields.forEach { first ->
        if (!isObfuscatedObjectField(first)) return@forEach
        runCatching {
            first.isAccessible = true
            val holder = first.get(gestureListener) ?: return@forEach
            holder.javaClass.declaredFields.forEach { second ->
                if (!isObfuscatedObjectField(second)) return@forEach
                runCatching {
                    second.isAccessible = true
                    val item = second.get(holder) ?: return@forEach
                    if (userClass != null && !hasFieldOfType(item.javaClass, userClass)) return@forEach
                    if (!looksLikeCommentCopyItem(item)) return@forEach
                    val (fieldName, text) = findBestCommentTextField(item) ?: return@forEach
                    InstagramDexKitCache.saveString("CommentCopy_ItemClass_v3", item.javaClass.name)
                    InstagramDexKitCache.saveString("CommentCopy_TextField_v3", fieldName)
                    logInfo("Copy comment cached ${item.javaClass.name}.$fieldName")
                    return text
                }
            }
        }
    }
    return null
}


internal fun InstagramHooks.looksLikeCommentCopyItem(item: Any): Boolean {
    val cls = item.javaClass
    val name = cls.name.lowercase(Locale.US)
    if (name.contains("media") || name.contains("feed")) return false
    if (hasFieldTypeName(cls, "com.instagram.feed.media.Media")) return false
    if (hasFieldTypeName(cls, "com.instagram.model.mediasize.ExtendedImageUrl")) return false
    if (hasFieldTypeName(cls, "com.instagram.common.typedurl.ImageUrl")) return false
    return true
}


internal fun InstagramHooks.findBestCommentTextField(item: Any): Pair<String, String>? {
    var bestName: String? = null
    var bestValue: String? = null
    item.javaClass.declaredFields.forEach { field ->
        if (field.type != String::class.java) return@forEach
        runCatching {
            field.isAccessible = true
            val value = (field.get(item) as? String)?.trim().orEmpty()
            if (!isLikelyReadableCommentText(value)) return@forEach
            if (bestValue == null || value.length > bestValue!!.length) {
                bestName = field.name
                bestValue = value
            }
        }
    }
    return bestName?.let { name -> bestValue?.let { value -> name to value } }
}


internal fun InstagramHooks.isLikelyReadableCommentText(value: String): Boolean {
    val text = value.trim()
    if (text.isBlank()) return false
    if (text.matches(Regex("\\d+"))) return false
    if (text.matches(Regex("\\d+_\\d+"))) return false
    if (text.startsWith("http", ignoreCase = true)) return false
    if (text.startsWith("{") || text.startsWith("[") || text.contains("\"__typename\"")) return false
    if (text.any { it.code in 0x00..0x08 || it.code in 0x0E..0x1F }) return false
    val compact = text.filterNot(Char::isWhitespace)
    if (compact.length >= 48 && compact.all { it.isLetterOrDigit() || it == '+' || it == '/' || it == '=' || it == '_' || it == '-' }) {
        return false
    }
    if (compact.length >= 32 && compact.all { it in '0'..'9' || it.lowercaseChar() in 'a'..'f' }) return false
    val readable = text.count { it.isLetterOrDigit() || it.isWhitespace() || Character.getType(it) == Character.OTHER_SYMBOL.toInt() }
    return readable >= (text.length * 0.45f).roundToInt().coerceAtLeast(1)
}


internal fun InstagramHooks.isObfuscatedObjectField(field: Field): Boolean {
    val type = field.type
    if (type.isPrimitive || type == String::class.java) return false
    val name = type.name
    return !name.startsWith("android.") && !name.startsWith("java.") && !name.startsWith("kotlin.") && !name.startsWith("androidx.")
}


internal fun InstagramHooks.hasFieldOfType(cls: Class<*>, target: Class<*>): Boolean {
    return cls.declaredFields.any { target.isAssignableFrom(it.type) }
}


internal fun InstagramHooks.hasFieldTypeName(cls: Class<*>, targetTypeName: String): Boolean {
    var current: Class<*>? = cls
    while (current != null && current != Any::class.java) {
        if (current.declaredFields.any { field -> field.type.name == targetTypeName }) return true
        current = current.superclass
    }
    return false
}


internal fun InstagramHooks.showCommentCopyPopup(context: Context, text: String) {
    mainHandler.post {
        runCatching {
            AlertDialog.Builder(context)
                .setTitle("Copy Comment")
                .setMessage(text)
                .setPositiveButton("Copy") { _, _ -> copyTextToClipboard(context, "comment", text, "Comment copied") }
                .setNeutralButton("Select") { _, _ -> showCommentSelectDialog(context, text) }
                .show()
        }.onFailure { logError("Copy comment popup failed", it) }
    }
}


internal fun InstagramHooks.showCommentSelectDialog(context: Context, text: String) {
    val input = EditText(context).apply {
        setText(text)
        setTextIsSelectable(true)
        isFocusableInTouchMode = true
        setSelection(0, text.length)
        minLines = 3
        maxLines = 8
    }
    AlertDialog.Builder(context)
        .setTitle("Select Comment")
        .setView(input)
        .setPositiveButton("Copy Selected") { _, _ ->
            val start = input.selectionStart.coerceAtLeast(0)
            val end = input.selectionEnd.coerceAtLeast(0)
            val selected = if (end > start) text.substring(start, end) else text
            copyTextToClipboard(context, "comment", selected, "Comment copied")
        }
        .setNeutralButton("Copy All") { _, _ -> copyTextToClipboard(context, "comment", text, "Comment copied") }
        .show()
}


internal fun InstagramHooks.copyTextToClipboard(context: Context, label: String, text: String, toast: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
    Toast.makeText(context, toast, Toast.LENGTH_SHORT).show()
}


internal fun InstagramHooks.collectRemoveOperationIds(operations: List<*>): Set<String> {
    val ids = HashSet<String>()
    operations.forEach { operation ->
        if (isLikelyRemoveMessageOperation(operation)) ids += collectStringFields(operation)
    }
    return ids
}


internal fun InstagramHooks.collectRealtimeRemoveIds(args: Array<Any?>?): Set<String> {
    if (args == null || !containsStringFieldValue(args.getOrNull(1), "remove")) return emptySet()
    val ids = HashSet<String>()
    args.forEach { arg ->
        if (arg is Map<*, *>) {
            arg.values.filterIsInstance<String>().forEach { addUsefulId(it, ids) }
        }
    }
    return ids
}


internal fun InstagramHooks.rememberScopedDeleteIds(param: XC_MethodHook.MethodHookParam<*>, deleteIds: Set<String>) {
    val previous = remoteDeleteIds.get()
    param.setObjectExtra("ie_keep_unsent_has_scoped_delete_ids", true)
    param.setObjectExtra("ie_keep_unsent_previous_delete_ids", previous)
    remoteDeleteIds.set((previous.orEmpty() + deleteIds).toSet())
}


@Suppress("UNCHECKED_CAST")
internal fun InstagramHooks.restoreScopedDeleteIds(param: XC_MethodHook.MethodHookParam<*>) {
    if (param.getObjectExtra("ie_keep_unsent_has_scoped_delete_ids") != true) return
    val previous = param.getObjectExtra("ie_keep_unsent_previous_delete_ids") as? Set<String>
    if (previous != null) remoteDeleteIds.set(previous) else remoteDeleteIds.remove()
}


internal fun InstagramHooks.isScopedRemoteDelete(args: Array<Any?>?): Boolean {
    val ids = remoteDeleteIds.get().orEmpty()
    if (ids.isEmpty() || args == null) return false
    return args.any { it is String && ids.contains(it.trim()) }
}


internal fun InstagramHooks.collectStringFields(target: Any?): Set<String> {
    val ids = HashSet<String>()
    if (target == null) return ids
    var cls: Class<*>? = target.javaClass
    var depth = 0
    while (cls != null && cls != Any::class.java && depth++ < 4) {
        cls.declaredFields.forEach { field ->
            if (Modifier.isStatic(field.modifiers) || field.isSynthetic || field.type != String::class.java) return@forEach
            runCatching {
                field.isAccessible = true
                addUsefulId(field.get(target) as? String, ids)
            }
        }
        cls = cls.superclass
    }
    return ids
}


internal fun InstagramHooks.collectUsefulIdsDeep(target: Any?): Set<String> {
    val ids = HashSet<String>()
    collectUsefulIdsDeep(target, ids, Collections.newSetFromMap(IdentityHashMap<Any, Boolean>()), 0)
    return ids
}


internal fun InstagramHooks.collectUsefulIdsDeep(target: Any?, out: MutableSet<String>, seen: MutableSet<Any>, depth: Int) {
    if (target == null || depth > 3) return
    when (target) {
        is String -> {
            addUsefulId(target, out)
            return
        }
        is Array<*> -> {
            target.forEach { collectUsefulIdsDeep(it, out, seen, depth + 1) }
            return
        }
        is Iterable<*> -> {
            target.take(33).forEach { collectUsefulIdsDeep(it, out, seen, depth + 1) }
            return
        }
        is Map<*, *> -> {
            target.values.take(33).forEach { collectUsefulIdsDeep(it, out, seen, depth + 1) }
            return
        }
    }
    if (isPrimitiveLike(target) || !seen.add(target)) return
    var cls: Class<*>? = target.javaClass
    var classDepth = 0
    while (cls != null && cls != Any::class.java && classDepth++ < 4) {
        cls.declaredFields.forEach { field ->
            if (Modifier.isStatic(field.modifiers) || field.isSynthetic || field.type.isPrimitive) return@forEach
            runCatching {
                field.isAccessible = true
                val value = field.get(target) ?: return@forEach
                if (value is String) addUsefulId(value, out) else if (!isPrimitiveLike(value)) {
                    collectUsefulIdsDeep(value, out, seen, depth + 1)
                }
            }
        }
        cls = cls.superclass
    }
}


internal fun InstagramHooks.rememberKeepUnsentDeletedIds(ids: Collection<String>, source: Any? = null) {
    logKeepUnsentDebug(
        "delete-event rawIds=${formatKeepUnsentIds(ids)} source=${source?.javaClass?.name.orEmpty()}"
    )
    val messageIds = extractDeletedMessageIds(ids)
    logKeepUnsentDebug("delete-event extractedIds=${formatKeepUnsentIds(messageIds)}")
    val deletedTexts = (collectKeepUnsentDeletedTexts(source) + recentKeepUnsentTextsForIds(messageIds))
        .mapNotNull(::normalizeKeepUnsentMessageText)
        .filter(::isPersistableKeepUnsentDeletedText)
        .distinct()
    logKeepUnsentDebug("delete-event extractedTexts=${formatKeepUnsentTexts(deletedTexts)}")
    if (messageIds.isEmpty() && deletedTexts.isEmpty()) {
        logKeepUnsentDebug("delete-event skipped: no trustworthy id or text")
        return
    }
    logInfo(
        "Keep-unsent delete event accepted ids=${formatKeepUnsentIds(messageIds)} " +
            "texts=${formatKeepUnsentTexts(deletedTexts)} source=${source?.javaClass?.name.orEmpty()}"
    )
    var added = 0
    val deletedAt = System.currentTimeMillis()
    if (messageIds.isNotEmpty()) {
        synchronized(keepUnsentDeletedIds) {
            messageIds.forEach { id ->
                val key = id.trim()
                if (!keepUnsentDeletedIds.containsKey(key)) added++
                keepUnsentDeletedIds[key] = deletedAt
            }
        }
        if (added > 0) {
            markKeepUnsentPersistDirty(androidContext, "delete-ids")
            logInfo("Marked unsent Direct message ids: $added")
        }
    }
    if (deletedTexts.isNotEmpty()) {
        rememberKeepUnsentDeletedTexts(deletedTexts, deletedAt)
        decorateRecentKeepUnsentActionAnchor(deletedAt, messageIds, deletedTexts)
        decorateKeepUnsentTextRows(deletedTexts, deletedAt)
        scheduleKeepUnsentTextDecorationRetries(deletedTexts, deletedAt)
    }
    if (messageIds.isNotEmpty()) {
        rememberKeepUnsentTemporalDeleteCandidate(deletedAt)
        scanVisibleKeepUnsentRowsSoon("delete-event", 0L)
        scanVisibleKeepUnsentRowsSoon("delete-event-retry", 180L)
        decorateKeepUnsentBoundRows(messageIds)
        mainHandler.postDelayed({ decorateKeepUnsentBoundRows(messageIds) }, 220L)
        decorateRecentKeepUnsentActionAnchor(deletedAt, messageIds, deletedTexts)
        mainHandler.postDelayed({ decorateRecentKeepUnsentActionAnchor(deletedAt, messageIds, deletedTexts) }, 220L)
    }
}


internal fun InstagramHooks.loadKeepUnsentDeletedIds(context: Context?) {
    if (keepUnsentPersistedLoaded || context == null) return
    synchronized(keepUnsentPersistLock) {
        if (keepUnsentPersistedLoaded) return
        runCatching {
            val app = context.applicationContext ?: context
            val savedPrefs = app.getSharedPreferences(KEEP_UNSENT_PREFS, Context.MODE_PRIVATE)
            val saved = savedPrefs.getStringSet(KEEP_UNSENT_PREF_IDS, null)
            saved.orEmpty().forEach { id ->
                val parts = id.split("|", limit = 2)
                val key = parts[0].trim()
                val at = parts.getOrNull(1)?.toLongOrNull() ?: 0L
                if (isMessageScopedId(key, allowNumeric = true)) keepUnsentDeletedIds[key] = at
            }
            val savedTexts = savedPrefs.getStringSet(KEEP_UNSENT_PREF_TEXTS, null)
            savedTexts.orEmpty().forEach { entry ->
                runCatching {
                    val json = JSONObject(entry)
                    val text = normalizeKeepUnsentMessageText(json.optString("text"))
                    val at = json.optLong("at", 0L)
                    if (text != null && isPersistableKeepUnsentDeletedText(text) && at > 0L) keepUnsentDeletedTexts[text] = at
                }
            }
            val savedTextsJson = savedPrefs.getString(KEEP_UNSENT_PREF_TEXTS_JSON, null)
            if (!savedTextsJson.isNullOrBlank()) {
                runCatching {
                    val array = JSONArray(savedTextsJson)
                    for (i in 0 until array.length()) {
                        val json = array.optJSONObject(i) ?: continue
                        val text = normalizeKeepUnsentMessageText(json.optString("text"))
                        val at = json.optLong("at", 0L)
                        if (text != null && isPersistableKeepUnsentDeletedText(text) && at > 0L) keepUnsentDeletedTexts[text] = at
                    }
                }
            }
            keepUnsentPersistedLoaded = true
            val idCount = synchronized(keepUnsentDeletedIds) { keepUnsentDeletedIds.size }
            val textCount = synchronized(keepUnsentDeletedTexts) { keepUnsentDeletedTexts.size }
            logInfo("Keep-unsent persisted state loaded ids=$idCount texts=$textCount context=${context.packageName}")
        }.onFailure { logError("Failed loading unsent Direct ids", it) }
    }
}


internal fun InstagramHooks.markKeepUnsentPersistDirty(context: Context?, reason: String) {
    synchronized(keepUnsentPersistLock) {
        keepUnsentPersistDirty = true
        keepUnsentPersistGeneration++
    }
    scheduleKeepUnsentPersistIfDirty(context, reason)
}


internal fun InstagramHooks.persistKeepUnsentDeletedIds(context: Context?) {
    scheduleKeepUnsentPersistIfDirty(context, "legacy")
}


internal fun InstagramHooks.scheduleKeepUnsentPersistIfDirty(context: Context?, reason: String) {
    if (context == null || !keepUnsentPersistDirty) return
    val app = context.applicationContext ?: context
    var generation = 0L
    var shouldSchedule = false
    synchronized(keepUnsentPersistLock) {
        if (keepUnsentPersistDirty && !keepUnsentPersistScheduled) {
            keepUnsentPersistScheduled = true
            generation = keepUnsentPersistGeneration
            shouldSchedule = true
        }
    }
    if (!shouldSchedule) return
    runCatching {
        keepUnsentPersistExecutor.execute {
            writeKeepUnsentPersistSnapshot(app, generation, reason)
        }
    }.onFailure { error ->
        synchronized(keepUnsentPersistLock) {
            keepUnsentPersistScheduled = false
        }
        logError("Failed scheduling keep-unsent Direct prefs persistence", error)
    }
}


internal fun InstagramHooks.writeKeepUnsentPersistSnapshot(context: Context, generation: Long, reason: String) {
    var committed = false
    var idsCount = 0
    var textsCount = 0
    runCatching {
        val ids = synchronized(keepUnsentDeletedIds) {
            keepUnsentDeletedIds.entries.map { "${it.key}|${it.value}" }
        }
            .takeLast(MAX_KEEP_UNSENT_IDS)
            .filterTo(HashSet()) { isMessageScopedId(it.substringBefore("|"), allowNumeric = true) }
        val textEntries = synchronized(keepUnsentDeletedTexts) {
            keepUnsentDeletedTexts.entries.toList().takeLast(MAX_KEEP_UNSENT_IDS)
        }
        val texts = HashSet<String>()
        val textsJson = JSONArray()
        textEntries.forEach { entry ->
            val text = entry.key
            val at = entry.value
            if (isPersistableKeepUnsentDeletedText(text) && at > 0L) {
                val json = JSONObject().put("text", text).put("at", at)
                texts += json.toString()
                textsJson.put(json)
            }
        }
        val ok = context.getSharedPreferences(KEEP_UNSENT_PREFS, Context.MODE_PRIVATE)
            .edit()
            .putStringSet(KEEP_UNSENT_PREF_IDS, ids)
            .putStringSet(KEEP_UNSENT_PREF_TEXTS, texts)
            .putString(KEEP_UNSENT_PREF_TEXTS_JSON, textsJson.toString())
            .commit()
        committed = ok
        idsCount = ids.size
        textsCount = texts.size
    }.onFailure { logError("Failed persisting unsent Direct ids", it) }

    var reschedule = false
    synchronized(keepUnsentPersistLock) {
        keepUnsentPersistScheduled = false
        if (committed && keepUnsentPersistGeneration == generation) {
            keepUnsentPersistDirty = false
        } else if (committed && keepUnsentPersistDirty) {
            reschedule = true
        }
    }
    if (committed) {
        logInfoThrottled("keep-unsent:prefs-commit", 2_500L) {
            "Keep-unsent prefs committed ids=$idsCount texts=$textsCount reason=$reason"
        }
    } else {
        logInfo("Failed committing unsent Direct prefs ids=$idsCount texts=$textsCount reason=$reason")
    }
    if (reschedule) scheduleKeepUnsentPersistIfDirty(context, "coalesced")
}


internal fun InstagramHooks.persistKeepUnsentDeletedTextOnce(context: Context?, text: String, deletedAt: Long) {
    if (deletedAt <= 0L) return
    val normalized = normalizeKeepUnsentMessageText(text) ?: return
    if (!isPersistableKeepUnsentDeletedText(normalized)) return
    var changed = false
    synchronized(keepUnsentDeletedTexts) {
        if (keepUnsentDeletedTexts[normalized] != deletedAt) {
            keepUnsentDeletedTexts[normalized] = deletedAt
            changed = true
        }
    }
    val firstMarkerPersist = synchronized(keepUnsentRenderedMarkerPersistedTexts) {
        if (keepUnsentRenderedMarkerPersistedTexts.contains(normalized)) {
            false
        } else {
            keepUnsentRenderedMarkerPersistedTexts.add(normalized)
            while (keepUnsentRenderedMarkerPersistedTexts.size > MAX_KEEP_UNSENT_IDS) {
                keepUnsentRenderedMarkerPersistedTexts.remove(keepUnsentRenderedMarkerPersistedTexts.first())
            }
            true
        }
    }
    if (changed || firstMarkerPersist) {
        logInfoThrottled("keep-unsent:text-persist-request", 1_500L) {
            "Keep-unsent text persist queued text=${formatKeepUnsentText(normalized)} at=$deletedAt context=${context?.packageName ?: "-"}"
        }
        markKeepUnsentPersistDirty(context, "text-marker")
    } else {
        scheduleKeepUnsentPersistIfDirty(context, "text-marker-dirty")
        logKeepUnsentDebug("persist-text skipped already queued text=${formatKeepUnsentText(normalized)}")
    }
}


internal fun InstagramHooks.keepUnsentDeletedAt(ids: Set<String>): Long {
    val rowIds = extractRowBindableIds(ids).filterNot { keepUnsentAmbiguousBoundIds.contains(it) }.toSet()
    if (rowIds.isEmpty()) return 0L
    synchronized(keepUnsentDeletedIds) {
        rowIds.firstNotNullOfOrNull { keepUnsentDeletedIds[it.trim()] }?.let { return it }
        if (rowIds.size > 4) return 0L
        keepUnsentDeletedIds.forEach { (deletedId, deletedAt) ->
            if (rowIds.any { idsLikelyMatch(it, deletedId) }) {
                logKeepUnsentFuzzyMatchOnce()
                return deletedAt
            }
        }
    }
    return 0L
}


internal fun InstagramHooks.containsKeepUnsentDeletedId(ids: Set<String>): Boolean {
    return keepUnsentDeletedAt(ids) > 0L
}


internal fun InstagramHooks.extractDeletedMessageIds(ids: Collection<String>?): Set<String> {
    val parsed = HashSet<String>()
    val fallback = HashSet<String>()
    ids.orEmpty().forEach { raw ->
        val trimmed = raw.trim()
        collectUriMessageIds(trimmed, parsed, strictMessageOnly = true)
        if (isMessageScopedId(trimmed, allowNumeric = true)) fallback += trimmed
    }
    val result = if (parsed.isNotEmpty()) parsed else fallback
    if (!ids.isNullOrEmpty()) {
        logKeepUnsentDebug(
            "extract-delete-ids raw=${formatKeepUnsentIds(ids)} parsed=${formatKeepUnsentIds(parsed)} fallback=${formatKeepUnsentIds(fallback)} result=${formatKeepUnsentIds(result)}"
        )
    }
    return result
}


internal fun InstagramHooks.extractRowBindableIds(ids: Collection<String>?): Set<String> {
    val out = HashSet<String>()
    ids.orEmpty().forEach { id ->
        if (isMessageScopedId(id, allowNumeric = true)) out += id.trim()
    }
    if (!ids.isNullOrEmpty()) {
        logKeepUnsentDebug("extract-row-ids raw=${formatKeepUnsentIds(ids)} result=${formatKeepUnsentIds(out)}")
    }
    return out
}


internal fun InstagramHooks.addUsefulId(value: String?, out: MutableSet<String>) {
    val trimmed = value?.trim().orEmpty()
    if (trimmed.isBlank()) return
    if (collectUriMessageIds(trimmed, out, strictMessageOnly = false)) return
    if (isUsefulMessageId(trimmed)) out += trimmed
}


internal fun InstagramHooks.collectKeepUnsentDeletedTexts(source: Any?): Set<String> {
    val out = LinkedHashSet<String>()
    collectKeepUnsentDeletedTexts(source, out, Collections.newSetFromMap(IdentityHashMap<Any, Boolean>()), 0)
    return out.take(8).toSet()
}


internal fun InstagramHooks.collectKeepUnsentActionTexts(source: Any?): List<String> {
    val out = LinkedHashSet<String>()
    collectKeepUnsentActionTexts(source, out, Collections.newSetFromMap(IdentityHashMap<Any, Boolean>()), 0)
    return out
        .mapNotNull(::normalizeKeepUnsentMessageText)
        .filter(::isPersistableKeepUnsentDeletedText)
        .filterNot(::isDmMessageActionMenuOrChromeText)
        .distinct()
        .take(6)
}


internal fun InstagramHooks.collectKeepUnsentActionTexts(source: Any?, out: MutableSet<String>, seen: MutableSet<Any>, depth: Int) {
    if (source == null || depth > 6 || out.size >= 24) return
    when (source) {
        is CharSequence -> {
            normalizeKeepUnsentMessageText(source)?.let(out::add)
            return
        }
        is Array<*> -> {
            source.take(48).forEach { collectKeepUnsentActionTexts(it, out, seen, depth + 1) }
            return
        }
        is Iterable<*> -> {
            source.take(48).forEach { collectKeepUnsentActionTexts(it, out, seen, depth + 1) }
            return
        }
        is Map<*, *> -> {
            source.values.take(48).forEach { collectKeepUnsentActionTexts(it, out, seen, depth + 1) }
            return
        }
    }
    if (isPrimitiveLike(source) || source is View || !seen.add(source)) return
    val className = source.javaClass.name
    if (className.startsWith("android.") ||
        className.startsWith("androidx.") ||
        className.startsWith("java.") ||
        className.startsWith("kotlin.") ||
        className.contains("UserSession")
    ) return
    var cls: Class<*>? = source.javaClass
    var classDepth = 0
    while (cls != null && cls != Any::class.java && classDepth++ < 5 && out.size < 24) {
        cls.declaredFields.forEach { field ->
            if (out.size >= 24 || Modifier.isStatic(field.modifiers) || field.isSynthetic || field.type.isPrimitive) return@forEach
            runCatching {
                field.isAccessible = true
                val value = field.get(source) ?: return@forEach
                if (value is CharSequence) {
                    normalizeKeepUnsentMessageText(value)?.let(out::add)
                } else if (!isPrimitiveLike(value) && value !is View) {
                    collectKeepUnsentActionTexts(value, out, seen, depth + 1)
                }
            }
        }
        cls.declaredMethods
            .asSequence()
            .filter { method ->
                !Modifier.isStatic(method.modifiers) &&
                    !method.isSynthetic &&
                    method.parameterTypes.isEmpty() &&
                    CharSequence::class.java.isAssignableFrom(method.returnType)
            }
            .take(16)
            .forEach { method ->
                runCatching {
                    method.isAccessible = true
                    val value = method.invoke(source) as? CharSequence ?: return@runCatching
                    normalizeKeepUnsentMessageText(value)?.let(out::add)
                }
            }
        cls = cls.superclass
    }
}


internal fun InstagramHooks.collectKeepUnsentDeletedTexts(source: Any?, out: MutableSet<String>, seen: MutableSet<Any>, depth: Int) {
    if (source == null || depth > 3 || out.size >= 8) return
    when (source) {
        is CharSequence -> {
            normalizeKeepUnsentMessageText(source)?.let(out::add)
            return
        }
        is Array<*> -> {
            source.take(24).forEach { collectKeepUnsentDeletedTexts(it, out, seen, depth + 1) }
            return
        }
        is Iterable<*> -> {
            source.take(24).forEach { collectKeepUnsentDeletedTexts(it, out, seen, depth + 1) }
            return
        }
        is Map<*, *> -> {
            source.values.take(24).forEach { collectKeepUnsentDeletedTexts(it, out, seen, depth + 1) }
            return
        }
    }
    if (isPrimitiveLike(source) || source is View || !seen.add(source)) return
    var cls: Class<*>? = source.javaClass
    var classDepth = 0
    while (cls != null && cls != Any::class.java && classDepth++ < 4 && out.size < 8) {
        cls.declaredFields.forEach { field ->
            if (out.size >= 8 || Modifier.isStatic(field.modifiers) || field.isSynthetic || field.type.isPrimitive) return@forEach
            runCatching {
                field.isAccessible = true
                val value = field.get(source) ?: return@forEach
                if (value is CharSequence) {
                    normalizeKeepUnsentMessageText(value)?.let(out::add)
                } else if (!isPrimitiveLike(value) && value !is View) {
                    collectKeepUnsentDeletedTexts(value, out, seen, depth + 1)
                }
            }
        }
        cls = cls.superclass
    }
}


internal fun InstagramHooks.normalizeKeepUnsentMessageText(value: CharSequence?): String? {
    val text = cleanMessageDeletedLines(value).trim()
    if (text.isBlank() || text.length > 500) return null
    val lower = text.lowercase(Locale.US)
    if (lower.length < 2) return null
    if (lower.all { it in '0'..'9' }) return null
    if (lower.startsWith("-") && lower.drop(1).all { it in '0'..'9' }) return null
    if (lower == KEEP_UNSENT_MARKER_TEXT.lowercase(Locale.US)) return null
    if (lower.contains("://") || lower.startsWith("{") || lower.startsWith("[") || lower.contains("\"")) return null
    if (lower.contains("direct_v2") || lower.contains("remove_message") || lower.contains("delete_item")) return null
    if (lower.contains("message is no longer available") && lower.contains("unsent")) return null
    if (lower in setOf(
            "remove",
            "delete",
            "replace",
            "replace_message",
            "noop",
            "default",
            "process_start",
            "process_end",
            "deltamessagedelete",
            "slideuqppdeletemessage"
        )
    ) {
        return null
    }
    if (looksLikeKeepUnsentInternalIdentifier(text)) return null
    return text
}


internal fun InstagramHooks.looksLikeKeepUnsentInternalIdentifier(value: String): Boolean {
    val text = value.trim()
    val lower = text.lowercase(Locale.US)
    if (lower.count { it == ':' } == 1 &&
        lower.filterNot { it == '-' || it == ':' }.all { it in '0'..'9' }
    ) {
        return true
    }
    if (isUuidLike(lower)) return true
    if (lower.startsWith("mid.") || lower.startsWith("mid$") || lower.startsWith("mid:")) return true
    if (lower.contains("messageid") || lower.contains("client_context")) return true
    val canonical = canonicalMessageId(lower)
    if (canonical.length < 24) return false
    if (text.any { it.isWhitespace() }) return false
    val digitCount = canonical.count { it in '0'..'9' }
    val letterCount = canonical.count { it in 'a'..'z' }
    if (digitCount == canonical.length) return true
    if (canonical.length >= 28 && digitCount >= 4 && letterCount >= 4) return true
    return canonical.length >= 32 && digitCount >= 12
}


internal fun InstagramHooks.collectUriMessageIds(value: String?, out: MutableSet<String>, strictMessageOnly: Boolean): Boolean {
    if (value.isNullOrBlank() || !value.contains("=")) return false
    var added = false
    runCatching {
        val uri = Uri.parse(value)
        arrayOf("did", "id", "message_id", "item_id", "client_context", "client_context_id").forEach { name ->
            val queryValue = uri.getQueryParameter(name)?.trim().orEmpty()
            if (queryValue.isNotBlank()) {
                if (strictMessageOnly) {
                    if (isMessageScopedId(queryValue, allowNumeric = true)) added = out.add(queryValue) || added
                } else {
                    val before = out.size
                    if (isUsefulMessageId(queryValue)) out += queryValue
                    added = added || out.size != before
                }
            }
        }
    }
    return added
}


internal fun InstagramHooks.isMessageScopedId(value: String?, allowNumeric: Boolean): Boolean {
    if (!isUsefulMessageId(value)) return false
    val trimmed = value!!.trim()
    val lower = trimmed.lowercase(Locale.US)
    if (lower.contains("?") || lower.contains("=") || lower.contains("://")) return false
    if (lower.contains("thread") || lower.contains("inbox") || lower.contains("cursor")) return false
    if (lower.contains("viewer") || lower.contains("sender") || lower.contains("recipient")) return false
    if (isUuidLike(lower) || lower.startsWith("mid") || lower.contains("messageid")) return true
    val canonical = canonicalMessageId(lower)
    if (canonical.length < 8) return false
    val hasDigit = canonical.any { it in '0'..'9' }
    val hasLetter = canonical.any { it in 'a'..'z' }
    if (hasDigit && hasLetter && canonical.length >= 12) return true
    return allowNumeric && !hasLetter && hasDigit && canonical.length >= 10
}


internal fun InstagramHooks.isUuidLike(value: String?): Boolean {
    if (value == null || value.length != 36) return false
    return value.withIndex().all { (index, c) ->
        if (index in setOf(8, 13, 18, 23)) c == '-' else c in '0'..'9' || c in 'a'..'f'
    }
}


internal fun InstagramHooks.idsLikelyMatch(left: String?, right: String?): Boolean {
    if (left == null || right == null) return false
    val trimmedLeft = left.trim()
    val trimmedRight = right.trim()
    if (trimmedLeft == trimmedRight) return true
    val canonicalLeft = canonicalMessageId(trimmedLeft)
    val canonicalRight = canonicalMessageId(trimmedRight)
    if (canonicalLeft.length < 8 || canonicalRight.length < 8) return false
    if (canonicalLeft == canonicalRight) return true
    val sharedLength = minOf(canonicalLeft.length, canonicalRight.length)
    if (sharedLength >= 12 && (canonicalLeft.contains(canonicalRight) || canonicalRight.contains(canonicalLeft))) return true
    val tailLength = minOf(18, sharedLength)
    return tailLength >= 12 &&
        canonicalLeft.takeLast(tailLength) == canonicalRight.takeLast(tailLength)
}


internal fun InstagramHooks.canonicalMessageId(value: String?): String {
    if (value == null) return ""
    return buildString(value.length) {
        value.trim().lowercase(Locale.US).forEach { c ->
            if (c in 'a'..'z' || c in '0'..'9') append(c)
        }
    }
}


internal fun InstagramHooks.logKeepUnsentFuzzyMatchOnce() {
    if (!keepUnsentFuzzyMatchSeen) {
        keepUnsentFuzzyMatchSeen = true
        logInfo("Matched deleted Direct row with compatible message id")
    }
}


internal fun InstagramHooks.hookKeepUnsentStoreDeleteWrappers(storeClass: Class<*>, hook: XC_MethodHook? = null): List<Method> {
    val hooked = ArrayList<Method>()
    storeClass.declaredMethods.forEach { method ->
        val params = method.parameterTypes
        if (method.returnType != Void.TYPE || params.size != 3 || params[1] != String::class.java || params[2] != String::class.java) {
            return@forEach
        }
        val signature = "${storeClass.name}.${method.name}:keep_unsent_store_delete_wrapper"
        if (!hookedDexMethods.add(signature)) return@forEach
        method.isAccessible = true
        XposedBridge.hookMethod(
            method,
            hook ?: object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam<*>) {
                    if (!state.keepUnsentMessages) return
                    if (isScopedRemoteDelete(param.args) || isOneIdServerDelete(param.args)) {
                        rememberKeepUnsentDeletedIds(collectUsefulIdsDeep(param.args), param.args)
                        param.result = null
                    }
                }
            }
        )
        hooked += method
    }
    return hooked
}


internal fun InstagramHooks.installKeepUnsentDeletedIndicatorHooks(): Int {
    val hook = object : XC_MethodHook() {
        override fun afterHookedMethod(param: MethodHookParam<*>) {
            if (!state.keepUnsentMessages || param.args == null || param.args.size < 2) return
            val bound = findKeepUnsentRowBinding(param.args) ?: return
            val rowIds = bound.first
            val rowRoot = bound.second
            if (rowRoot == null || rowIds.isEmpty()) return
            loadKeepUnsentDeletedIds(rowRoot.context)
            scheduleKeepUnsentPersistIfDirty(rowRoot.context, "row-bind")
            if (!keepUnsentRowDecoratorSeen) {
                keepUnsentRowDecoratorSeen = true
                logInfo("Keep-unsent deleted marker row binder active")
            }
            rememberKeepUnsentBoundRows(rowIds, rowRoot)
            applyKeepUnsentDeletedMarkerFromSignals(rowRoot, rowIds)
        }
    }

    var hooked = 0
    val hookedMethods = ArrayList<Method>()
    fun hookRowMethod(method: Method, suffix: String): Boolean {
        val signature = "${methodKey(method)}:$suffix"
        if (!hookedDexMethods.add(signature)) return false
        return runCatching {
            method.isAccessible = true
            XposedBridge.hookMethod(method, hook)
            hookedMethods += method
            hooked++
            true
        }.onFailure { logError("Failed keep-unsent row hook $signature", it) }.getOrDefault(false)
    }

    if (InstagramDexKitCache.isCacheValid()) {
        InstagramDexKitCache.loadMethods("KeepUnsent_row_decorator", appClassLoader)
            .orEmpty()
            .filter { it.returnType == Void.TYPE && it.parameterTypes.size == 2 }
            .forEach { method -> hookRowMethod(method, "keep_unsent_row_cached") }
    }

    arrayOf("X.0FmT", "p000X.C0FmT", "X.07t7", "p000X.C07t7", "X.8Ox", "p000X.AbstractC215078Ox").forEach { className ->
        runCatching {
            val cls = Class.forName(className, false, appClassLoader)
            cls.declaredMethods.forEach { method ->
                if ((method.name != "A03" && method.name != "AZS" && method.name != "A0J") ||
                    method.returnType != Void.TYPE ||
                    method.parameterTypes.size != 2
                ) return@forEach
                hookRowMethod(method, "keep_unsent_row_known")
            }
        }
    }
    if (hooked > 0) {
        if (InstagramDexKitCache.isCacheValid()) InstagramDexKitCache.saveString("KeepUnsent_row_decorator_missing", "0")
        return hooked
    }
    if (InstagramDexKitCache.isCacheValid() &&
        InstagramDexKitCache.loadString("KeepUnsent_row_decorator_missing") == "1"
    ) {
        return 0
    }

    val tagId = resolveInstagramRId("message_content_view_tag").takeIf { it != 0 } ?: 2131437323
    val textId = resolveInstagramRId("direct_text_message_text_view").takeIf { it != 0 } ?: 2131432202
    val contentId = resolveInstagramRId("message_content_horizontal_linear_layout").takeIf { it != 0 } ?: 2131437312
    val dexCandidates = LinkedHashSet<Method>()
    dexCandidates += dexBridge.findMethodsUsingNumbersConstrained(
        listOf(tagId),
        paramCount = 2,
        returnType = "void"
    )
    dexCandidates += dexBridge.findMethodsUsingNumbersConstrained(
        listOf(textId),
        paramCount = 2,
        returnType = "void"
    )
    dexCandidates += dexBridge.findMethodsUsingNumbersConstrained(
        listOf(contentId),
        paramCount = 2,
        returnType = "void"
    )
    if (dexCandidates.isEmpty()) {
        dexCandidates += dexBridge.findMethodsUsingNumbers(tagId, textId, contentId)
            .filter { method ->
                method.returnType == Void.TYPE &&
                    method.parameterTypes.size in 2..4 &&
                    !Modifier.isStatic(method.modifiers)
            }
    }
    dexCandidates
        .filter { it.returnType == Void.TYPE && it.parameterTypes.size in 2..4 }
        .forEach { method -> hookRowMethod(method, "keep_unsent_row_dex") }
    if (hookedMethods.isNotEmpty()) {
        InstagramDexKitCache.saveMethods("KeepUnsent_row_decorator", hookedMethods)
        if (InstagramDexKitCache.isCacheValid()) InstagramDexKitCache.saveString("KeepUnsent_row_decorator_missing", "0")
    }
    if (hooked == 0) {
        if (InstagramDexKitCache.isCacheValid()) InstagramDexKitCache.saveString("KeepUnsent_row_decorator_missing", "1")
        logInfo("Keep-unsent deleted marker row binder not found; using Direct view fallback")
    }
    return hooked
}


internal fun InstagramHooks.findKeepUnsentRowBinding(args: Array<Any?>): Pair<Set<String>, View>? {
    for (modelIndex in args.indices) {
        val rowIds = collectRowIds(args[modelIndex])
        if (rowIds.isEmpty()) continue
        for (holderIndex in args.indices) {
            if (holderIndex == modelIndex) continue
            val rowRoot = findViewHolderRootForKeepUnsent(args[holderIndex]) ?: continue
            return rowIds to rowRoot
        }
    }
    return null
}


internal fun InstagramHooks.resolveInstagramRId(name: String): Int {
    runCatching {
        androidContext.resources.getIdentifier(name, "id", androidContext.packageName)
    }.getOrDefault(0).takeIf { it != 0 }?.let { return it }
    arrayOf(
        "androidx.compose.ui.tooling.data.R\$id",
        "androidx.compose.ui.tooling.data.C0010R\$id",
        "androidx.compose.p003ui.tooling.data.C0010R\$id"
    ).forEach { className ->
        runCatching {
            val cls = Class.forName(className, false, appClassLoader)
            val field = cls.getDeclaredField(name)
            field.isAccessible = true
            return field.getInt(null)
        }
    }
    return 0
}


internal fun InstagramHooks.collectRowIds(rowModel: Any?): Set<String> {
    val ids = HashSet<String>()
    addRowMessageId(invokeStringLikeNoArg(rowModel, "getKey"), ids, allowLooseKey = true)
    invokeNoArgDeep(rowModel, "getKey")?.takeIf { it !is String && !isPrimitiveLike(it) }?.let {
        collectRowIdentityIds(it, ids, Collections.newSetFromMap(IdentityHashMap<Any, Boolean>()), 0)
    }
    collectRowIdentityIds(rowModel, ids, Collections.newSetFromMap(IdentityHashMap<Any, Boolean>()), 0)
    arrayOf("BS5", "BRw", "Cj0").forEach { methodName ->
        collectRowIdentityIds(invokeNoArgDeep(rowModel, methodName), ids, Collections.newSetFromMap(IdentityHashMap<Any, Boolean>()), 0)
    }
    collectDirectMessageGetterIds(rowModel, ids, Collections.newSetFromMap(IdentityHashMap<Any, Boolean>()), 0)
    return ids
}


internal fun InstagramHooks.handleKeepUnsentDirectTextViewChanged(textView: TextView) {
    if (!state.keepUnsentMessages) return
    if (!hasCachedDirectTouchSurface()) return
    if (!hasLocalDirectTouchHint(textView) && !dmDirectSurfaceActive && !dmOverlayRootActive) return
    if (!isKeepUnsentDirectTextMessageTextView(textView)) return
    if (!isKeepUnsentDirectViewPath(textView)) return
    val renderedText = textView.text
    discardStaleKeepUnsentTextViewOriginal(textView, renderedText)
    val renderedDescription = textView.contentDescription
    val persistedFromMarker = persistKeepUnsentMarkerTextFromRenderedText(textView.context, renderedText) != null ||
        persistKeepUnsentMarkerTextFromRenderedText(textView.context, renderedDescription) != null
    if (persistedFromMarker) {
        logKeepUnsentDebug("rendered marker observed text=${formatKeepUnsentText(renderedText?.toString())} desc=${formatKeepUnsentText(renderedDescription?.toString())}")
        allowKeepUnsentMarkerMultiline(textView)
        return
    }
    rememberKeepUnsentDirectTextViewBinding(textView)
    if (maybeApplyKeepUnsentMarkerFromDirectTextView(textView)) return
}


internal fun InstagramHooks.discardStaleKeepUnsentTextViewOriginal(textView: TextView, renderedText: CharSequence?) {
    val currentNormalized = normalizeKeepUnsentMessageText(renderedText) ?: return
    synchronized(keepUnsentMarkedTextOriginals) {
        val stored = keepUnsentMarkedTextOriginals[textView]?.let(::cleanMessageDeletedLines) ?: return
        val storedNormalized = normalizeKeepUnsentMessageText(stored) ?: return
        if (storedNormalized != currentNormalized) {
            keepUnsentMarkedTextOriginals.remove(textView)
            logKeepUnsentDebug(
                "inline-marker recycled view reset stored=${formatKeepUnsentText(storedNormalized)} current=${formatKeepUnsentText(currentNormalized)}"
            )
        }
    }
}


internal fun InstagramHooks.persistKeepUnsentMarkerTextFromRenderedText(context: Context?, rendered: CharSequence?): String? {
    val value = rendered?.toString().orEmpty()
    if (!value.contains(KEEP_UNSENT_MARKER_TEXT)) return null
    val text = normalizeKeepUnsentMessageText(value) ?: return null
    if (!isPersistableKeepUnsentDeletedText(text)) return null
    loadKeepUnsentDeletedIds(context)
    val knownAt = synchronized(keepUnsentDeletedTexts) { keepUnsentDeletedTexts[text] ?: 0L }
    logKeepUnsentDebug("marker text recovered from rendered view text=${formatKeepUnsentText(text)} knownAt=$knownAt")
    persistKeepUnsentDeletedTextOnce(context, text, knownAt.takeIf { it > 0L } ?: System.currentTimeMillis())
    return text
}


internal fun InstagramHooks.maybeApplyKeepUnsentMarkerFromDirectTextView(textView: TextView): Boolean {
    val text = normalizeKeepUnsentMessageText(textView.text) ?: return false
    loadKeepUnsentDeletedIds(textView.context)
    val textDeletedAt = synchronized(keepUnsentDeletedTexts) { keepUnsentDeletedTexts[text] ?: 0L }
    if (textDeletedAt <= 0L) return false
    val rowRoot = nearestKeepUnsentRowRoot(textView) ?: textView
    rememberKeepUnsentVisibleRowTextMapping(rowRoot, text)
    val rowIds = extractRowBindableIds(collectKeepUnsentViewRowIds(rowRoot, rowRoot) + collectKeepUnsentRecyclerHolderIds(rowRoot))
    val idDeletedAt = if (rowIds.isEmpty()) 0L else keepUnsentDeletedAt(rowIds)
    val deletedAt = when {
        idDeletedAt > 0L -> maxOf(idDeletedAt, textDeletedAt)
        rowIds.isNotEmpty() -> {
            logKeepUnsentDebug(
                "persisted text match skipped because row ids do not match deleted ids text=${formatKeepUnsentText(text)} ids=${formatKeepUnsentIds(rowIds)}"
            )
            0L
        }
        shouldApplyKeepUnsentTextOnlyMarker(rowRoot, text) -> textDeletedAt
        else -> 0L
    }
    if (deletedAt <= 0L) return false
    logKeepUnsentDebug("persisted text matched visible row text=${formatKeepUnsentText(text)} deletedAt=$deletedAt idMatch=${idDeletedAt > 0L}")
    if (textView.text?.toString().orEmpty().contains(KEEP_UNSENT_MARKER_TEXT)) {
        allowKeepUnsentMarkerMultiline(textView)
        return true
    }
    return applyKeepUnsentDeletedMarkerToTextView(textView, deletedAt, "direct-text-match")
}


internal fun InstagramHooks.maybeBindKeepUnsentRowFromView(view: View, knownCandidate: Boolean = false) {
    if (!state.keepUnsentMessages) return
    if (!isKeepUnsentConversationSurfaceActive(view)) return
    if (!knownCandidate && !isKeepUnsentMessageContentCandidate(view)) return
    if (!isKeepUnsentDirectViewPath(view)) return
    if (view is TextView && isKeepUnsentDirectTextMessageTextView(view)) {
        rememberKeepUnsentDirectTextViewBinding(view)
        maybeApplyKeepUnsentMarkerFromDirectTextView(view)
        return
    }
    if (!keepUnsentViewCandidateSeen) {
        keepUnsentViewCandidateSeen = true
        logInfo("Keep-unsent Direct view fallback candidate ${describeViewBrief(view)}")
    }
    val rowRoot = nearestKeepUnsentRowRoot(view) ?: return
    if (findKeepUnsentDirectTextView(rowRoot) != null) {
        rememberKeepUnsentVisibleTextRow(rowRoot)
        return
    }
    if (!shouldProcessKeepUnsentRowNow(rowRoot)) return
    rememberKeepUnsentVisibleTextRow(rowRoot)
    val rowIds = collectKeepUnsentViewRowIds(view, rowRoot)
        .toMutableSet()
        .also { it += collectKeepUnsentRecyclerHolderIds(rowRoot) }
    rememberKeepUnsentRecentRowText(rowRoot, rowIds)
    loadKeepUnsentDeletedIds(view.context)
    scheduleKeepUnsentPersistIfDirty(view.context, "view-bind")
    if (rowIds.isEmpty()) {
        applyKeepUnsentDeletedMarkerFromSignals(rowRoot, emptySet())
        if (!keepUnsentViewNoIdsSeen) {
            keepUnsentViewNoIdsSeen = true
            logInfo("Keep-unsent Direct view fallback found no row ids view=${describeViewBrief(view)} root=${describeViewBrief(rowRoot)}")
        }
        if (rowRoot.width > 0 && rowRoot.height > 0 && !keepUnsentViewNoIdsLaidOutSeen) {
            keepUnsentViewNoIdsLaidOutSeen = true
            logInfo("Keep-unsent Direct laid-out row still has no ids view=${describeViewBrief(view)} root=${describeViewBrief(rowRoot)}")
        }
        return
    }
    if (!keepUnsentRowDecoratorSeen) {
        keepUnsentRowDecoratorSeen = true
        logInfo("Keep-unsent deleted marker view fallback active")
    }
    rememberKeepUnsentBoundRows(rowIds, rowRoot)
    applyKeepUnsentDeletedMarkerFromSignals(rowRoot, rowIds)
}


internal fun InstagramHooks.shouldProcessKeepUnsentRowNow(rowRoot: View): Boolean {
    val existingMarker = findKeepUnsentMarkerView(rowRoot) != null ||
        ((findViewByResourceName(rowRoot, "direct_text_message_text_view") as? TextView)
            ?.text
            ?.toString()
            ?.contains(KEEP_UNSENT_MARKER_TEXT) == true)
    if (existingMarker && keepUnsentDeletedTextAt(rowRoot) > 0L) return false
    val now = SystemClock.uptimeMillis()
    val last = keepUnsentRowLastProcessedAt[rowRoot] ?: 0L
    if (now - last < 900L) return false
    keepUnsentRowLastProcessedAt[rowRoot] = now
    return true
}


internal fun InstagramHooks.findKeepUnsentMarkerView(root: View?): View? {
    if (root == null) return null
    if (root.tag == KEEP_UNSENT_MARKER_TAG) return root
    val group = root as? ViewGroup ?: return null
    for (i in 0 until group.childCount) {
        findKeepUnsentMarkerView(group.getChildAt(i))?.let { return it }
    }
    return null
}


internal fun InstagramHooks.scheduleKeepUnsentViewRowRetry(rowRoot: View) {
    val attempt = synchronized(keepUnsentViewRetryCounts) {
        val next = (keepUnsentViewRetryCounts[rowRoot] ?: 0) + 1
        if (next > 2) return
        keepUnsentViewRetryCounts[rowRoot] = next
        next
    }
    rowRoot.postDelayed({
        if (rowRoot.parent != null) maybeBindKeepUnsentRowFromView(rowRoot)
    }, when (attempt) {
        1 -> 160L
        else -> 350L
    })
}


internal fun InstagramHooks.maybeBindKeepUnsentRowFromHolder(
    holder: Any?,
    adapter: Any? = null,
    position: Int = -1,
    rowRootOverride: View? = null
) {
    val rowRoot = rowRootOverride ?: findViewHolderRootForKeepUnsent(holder) ?: return
    if (!isKeepUnsentDirectViewPath(rowRoot)) return
    if (!isKeepUnsentConversationSurfaceActive(rowRoot)) return
    if (!containsKeepUnsentMessageContent(rowRoot)) return
    if (!keepUnsentRecyclerBindSeen) {
        keepUnsentRecyclerBindSeen = true
        logInfo("Keep-unsent RecyclerView fallback bind holder=${holder?.javaClass?.name} root=${describeViewBrief(rowRoot)}")
    }
    val rowIds = HashSet<String>()
    rememberKeepUnsentVisibleTextRow(rowRoot)
    rowIds += collectRowIds(holder)
    if (adapter != null && position >= 0) {
        val adapterIds = collectKeepUnsentAdapterItemIds(adapter, position)
        if (adapterIds.isNotEmpty()) {
            logKeepUnsentDebug("holder-bind adapter position=$position ids=${formatKeepUnsentIds(adapterIds)} rowText=${formatKeepUnsentText(keepUnsentRowMessageText(rowRoot))}")
            rowIds += adapterIds
        }
    }
    rowIds += collectKeepUnsentViewRowIds(rowRoot, rowRoot)
    rememberKeepUnsentRecentRowText(rowRoot, rowIds)
    loadKeepUnsentDeletedIds(rowRoot.context)
    scheduleKeepUnsentPersistIfDirty(rowRoot.context, "holder-bind")
    if (rowIds.isEmpty()) {
        applyKeepUnsentDeletedMarkerFromSignals(rowRoot, emptySet())
        if (!keepUnsentHolderNoIdsSeen) {
            keepUnsentHolderNoIdsSeen = true
            logInfo("Keep-unsent RecyclerView fallback found no row ids holder=${holder?.javaClass?.name} root=${describeViewBrief(rowRoot)}")
        }
        return
    }
    logKeepUnsentDebug("holder-bind final ids=${formatKeepUnsentIds(rowIds)} rowText=${formatKeepUnsentText(keepUnsentRowMessageText(rowRoot))}")
    if (!keepUnsentRowDecoratorSeen) {
        keepUnsentRowDecoratorSeen = true
        logInfo("Keep-unsent deleted marker RecyclerView fallback active")
    }
    rememberKeepUnsentBoundRows(rowIds, rowRoot)
    applyKeepUnsentDeletedMarkerFromSignals(rowRoot, rowIds)
}


internal fun InstagramHooks.containsKeepUnsentMessageContent(view: View?): Boolean {
    if (view == null) return false
    if (isKeepUnsentMessageContentCandidate(view)) return true
    if (view !is ViewGroup) return false
    for (i in 0 until view.childCount) {
        if (containsKeepUnsentMessageContent(view.getChildAt(i))) return true
    }
    return false
}


internal fun InstagramHooks.shouldInspectKeepUnsentRowBinding(view: View): Boolean {
    if (!state.keepUnsentMessages) return false
    if (!hasCachedDirectTouchSurface()) return false
    if (isKeepUnsentConversationSurfaceActive(view) && isKeepUnsentDirectViewPath(view)) return true

    val now = SystemClock.elapsedRealtime()
    if (now - keepUnsentLastNonDirectProcessSkipLogAtMs > 5_000L) {
        keepUnsentLastNonDirectProcessSkipLogAtMs = now
        logInfo(
            "Skipped keep-unsent row binding outside Direct " +
                "view=${describeViewBrief(view)} root=${describeViewBrief(view.rootView ?: view)}"
        )
    }
    return false
}


internal fun InstagramHooks.isKeepUnsentMessageContentCandidate(view: View): Boolean {
    if (isKnownKeepUnsentMessageContentResource(view)) return true
    if (!dmDirectSurfaceActive && !dmOverlayRootActive) return false
    val name = resourceEntryName(view).orEmpty()
    if (name == "direct_text_message_text_view" ||
        name == "message_content" ||
        name == "message_content_horizontal_linear_layout" ||
        name == "direct_text_message_text_view_stub"
    ) {
        return true
    }
    val tagId = instagramResourceId(view.context, "message_content_view_tag")
    return tagId != 0 && runCatching { view.getTag(tagId) != null }.getOrDefault(false)
}


internal fun InstagramHooks.isKnownKeepUnsentMessageContentResource(view: View): Boolean {
    return hasInstagramResourceId(view, "direct_text_message_text_view") ||
        hasInstagramResourceId(view, "message_content") ||
        hasInstagramResourceId(view, "message_content_horizontal_linear_layout") ||
        hasInstagramResourceId(view, "direct_text_message_text_view_stub")
}


internal fun InstagramHooks.isKeepUnsentDirectTextMessageTextView(view: View): Boolean {
    if (hasInstagramResourceId(view, "direct_text_message_text_view")) return true
    if (!dmDirectSurfaceActive && !dmOverlayRootActive) return false
    return resourceEntryName(view) == "direct_text_message_text_view"
}


internal fun InstagramHooks.nearestKeepUnsentRowRoot(view: View): View? {
    var current: View? = view
    var best: View? = view
    repeat(8) {
        val node = current ?: return@repeat
        val parent = node.parent as? View
        if (parent != null && parent.javaClass.name.contains("RecyclerView")) return node
        val name = resourceEntryName(node).orEmpty().lowercase(Locale.US)
        val cls = node.javaClass.name.lowercase(Locale.US)
        if ((name.contains("message") || name.contains("direct") || cls.contains("recyclerview")) &&
            (node.width > 0 || node.height > 0 || best?.parent == null)
        ) {
            best = node
        }
        if (parent == null || parent.javaClass.name.contains("RecyclerView")) return best
        current = parent
    }
    return best
}


internal fun InstagramHooks.scanVisibleKeepUnsentRowsSoon(reason: String, delayMs: Long) {
    val root = currentActivity?.window?.decorView ?: return
    if (!isKeepUnsentConversationSurfaceActive(root)) return
    mainHandler.postDelayed({
        if (!state.keepUnsentMessages || !root.isAttachedToWindow || !isKeepUnsentConversationSurfaceActive(root)) return@postDelayed
        logKeepUnsentDebug("visible-row-scan reason=$reason")
        scanVisibleKeepUnsentRowsOnly(root)
        resolveKeepUnsentTemporalDeleteCandidates()
    }, delayMs)
}


internal fun InstagramHooks.scanVisibleKeepUnsentRowsAfterListVisible(reason: String, list: View? = dmMessageListViewRef?.get()) {
    if (!state.keepUnsentMessages) return
    if (!isKeepUnsentConversationSurfaceActive(list ?: currentActivity?.window?.decorView)) return
    if (reason == "manual-scroll" || reason == "list-touch" || reason == "composer-touch" || reason == "bindViewHolder") {
        logKeepUnsentDebug("visible keep-unsent scan skipped during $reason; direct text bind is synchronous")
        return
    }
    val target = list?.takeIf { it.isShown && isDirectMessageListView(it) } ?: currentActivity?.window?.decorView ?: return
    val now = SystemClock.uptimeMillis()
    if (now - keepUnsentLastVisibleListScanAtMs < 650L) return
    keepUnsentLastVisibleListScanAtMs = now
    target.post { scanVisibleKeepUnsentRowsOnly(target) }
    logKeepUnsentDebug("scheduled visible keep-unsent scan reason=$reason")
}


internal fun InstagramHooks.schedulePersistVisibleKeepUnsentRenderedMarkers(reason: String) {
    logInfo("Scheduled keep-unsent rendered marker persistence reason=$reason")
    listOf(120L, 420L, 1_200L, 2_400L, 5_000L, 8_000L).forEach { delay ->
        mainHandler.postDelayed({
            persistVisibleKeepUnsentRenderedMarkers(reason)
        }, delay)
    }
}


internal fun InstagramHooks.persistVisibleKeepUnsentRenderedMarkers(reason: String) {
    val root = dmMessageListViewRef?.get()?.takeIf { it.isShown && isDirectMessageListView(it) }
        ?: currentActivity?.window?.decorView
        ?: return
    if (!isKeepUnsentConversationSurfaceActive(root)) return
    val persisted = persistVisibleKeepUnsentRenderedMarkers(root, intArrayOf(900))
    val accessibilityPersisted = persistAccessibilityKeepUnsentRenderedMarkers(root)
    val total = persisted + accessibilityPersisted
    logInfo("Keep-unsent rendered marker sweep reason=$reason count=$total view=$persisted accessibility=$accessibilityPersisted root=${describeViewBrief(root)}")
    if (total > 0) logKeepUnsentDebug("persisted rendered keep-unsent markers reason=$reason count=$total")
}


internal fun InstagramHooks.persistVisibleKeepUnsentRenderedMarkers(view: View?, budget: IntArray): Int {
    if (view == null || budget[0]-- <= 0 || !view.isShown) return 0
    var persisted = 0
    if (view is TextView && resourceEntryName(view) == "direct_text_message_text_view") {
        val rendered = view.text?.toString().orEmpty()
        val described = view.contentDescription?.toString().orEmpty()
        val value = when {
            rendered.contains(KEEP_UNSENT_MARKER_TEXT) -> rendered
            described.contains(KEEP_UNSENT_MARKER_TEXT) -> described
            else -> ""
        }
        if (value.isNotBlank()) {
            val text = normalizeKeepUnsentMessageText(value)
            if (text != null) {
                val knownAt = synchronized(keepUnsentDeletedTexts) { keepUnsentDeletedTexts[text] ?: 0L }
                persistKeepUnsentDeletedTextOnce(view.context, text, knownAt.takeIf { it > 0L } ?: System.currentTimeMillis())
                allowKeepUnsentMarkerMultiline(view)
                persisted++
            }
        }
    }
    if (view is ViewGroup) {
        for (i in 0 until view.childCount) {
            persisted += persistVisibleKeepUnsentRenderedMarkers(view.getChildAt(i), budget)
            if (budget[0] <= 0) return persisted
        }
    }
    return persisted
}


internal fun InstagramHooks.persistAccessibilityKeepUnsentRenderedMarkers(root: View): Int {
    return runCatching {
        val node = root.createAccessibilityNodeInfo() ?: return@runCatching 0
        try {
            persistAccessibilityKeepUnsentRenderedMarkers(node, root.context, intArrayOf(1_200))
        } finally {
            node.recycle()
        }
    }.getOrElse {
        logError("Keep-unsent accessibility marker sweep failed", it)
        0
    }
}


internal fun InstagramHooks.persistAccessibilityKeepUnsentRenderedMarkers(
    node: AccessibilityNodeInfo?,
    context: Context?,
    budget: IntArray
): Int {
    if (node == null || budget[0]-- <= 0) return 0
    var persisted = 0
    val text = node.text?.toString().orEmpty()
    val description = node.contentDescription?.toString().orEmpty()
    val viewId = runCatching { node.viewIdResourceName.orEmpty() }.getOrDefault("")
    val rendered = when {
        text.contains(KEEP_UNSENT_MARKER_TEXT) -> text
        description.contains(KEEP_UNSENT_MARKER_TEXT) -> description
        else -> ""
    }
    if (rendered.isNotBlank() &&
        (viewId.endsWith(":id/direct_text_message_text_view") ||
            viewId.endsWith("/direct_text_message_text_view") ||
            rendered.contains('\n'))
    ) {
        val normalized = normalizeKeepUnsentMessageText(rendered)
        if (normalized != null && isPersistableKeepUnsentDeletedText(normalized)) {
            val knownAt = synchronized(keepUnsentDeletedTexts) { keepUnsentDeletedTexts[normalized] ?: 0L }
            persistKeepUnsentDeletedTextOnce(context ?: androidContext, normalized, knownAt.takeIf { it > 0L } ?: System.currentTimeMillis())
            persisted++
        }
    }
    for (i in 0 until node.childCount) {
        val child = runCatching { node.getChild(i) }.getOrNull() ?: continue
        try {
            persisted += persistAccessibilityKeepUnsentRenderedMarkers(child, context, budget)
        } finally {
            child.recycle()
        }
        if (budget[0] <= 0) return persisted
    }
    return persisted
}


internal fun InstagramHooks.scanVisibleKeepUnsentRowsOnly(root: View) {
    val started = SystemClock.uptimeMillis()
    loadKeepUnsentDeletedIds(root.context)
    val rows = ArrayList<View>()
    val scanRoot = dmMessageListViewRef?.get()?.takeIf { it.isShown && isDirectMessageListView(it) } ?: root
    collectVisibleKeepUnsentTextRowRoots(scanRoot, rows, intArrayOf(650))
    val distinct = rows.distinctBy { System.identityHashCode(it) }
    var applied = 0
    distinct.forEach { rowRoot ->
        rememberKeepUnsentVisibleTextRow(rowRoot)
        keepUnsentDeletedTextAt(rowRoot).takeIf { it > 0L }?.let {
            applied++
            applyKeepUnsentDeletedMarker(rowRoot, it)
        }
    }
    logKeepUnsentDebug("visible-row-scan complete rows=${distinct.size} applied=$applied elapsed=${SystemClock.uptimeMillis() - started}ms root=${describeViewBrief(scanRoot)}")
}


internal fun InstagramHooks.collectKeepUnsentViewRowIds(view: View, rowRoot: View): Set<String> {
    val ids = HashSet<String>()
    val tagIds = intArrayOf(
        instagramResourceId(view.context, "message_content_view_tag"),
        2131437323,
        2131437280
    ).filter { it != 0 }.distinct()
    var current: View? = view
    repeat(8) {
        val node = current ?: return@repeat
        collectRowIdentityIds(node.tag, ids, Collections.newSetFromMap(IdentityHashMap<Any, Boolean>()), 0)
        tagIds.forEach { tagId ->
            runCatching {
                collectRowIdentityIds(node.getTag(tagId), ids, Collections.newSetFromMap(IdentityHashMap<Any, Boolean>()), 0)
            }
        }
        if (node === rowRoot) return@repeat
        current = node.parent as? View
    }
    return ids
}


internal fun InstagramHooks.collectKeepUnsentRecyclerHolderIds(rowRoot: View): Set<String> {
    var child: View? = rowRoot
    var parent = child?.parent
    while (child != null && parent is View) {
        val parentView = parent as View
        if (parentView.javaClass.name.contains("RecyclerView")) {
            val ids = HashSet<String>()
            val holder = invokeRecyclerChildViewHolder(parentView, child)
            val position = invokeRecyclerChildPosition(parentView, child)
            val childIndex = (parentView as? ViewGroup)?.indexOfChild(child) ?: -1
            if (holder == null) {
                if (!keepUnsentRecyclerHolderNullSeen) {
                    keepUnsentRecyclerHolderNullSeen = true
                    logInfo("Keep-unsent RecyclerView holder lookup returned null recycler=${describeViewBrief(parentView)} child=${describeViewBrief(child)} position=$position childIndex=$childIndex")
                }
            } else {
                logKeepUnsentDebug("view-holder lookup holder=${holder.javaClass.name} position=$position childIndex=$childIndex rowText=${formatKeepUnsentText(keepUnsentRowMessageText(rowRoot))}")
                ids += collectRowIds(holder)
            }
            ids += collectKeepUnsentAdapterPositionIds(parentView, child)
            logKeepUnsentDebug("view-holder ids=${formatKeepUnsentIds(ids)} rowText=${formatKeepUnsentText(keepUnsentRowMessageText(rowRoot))}")
            return ids
        }
        child = parentView
        parent = child.parent
    }
    logKeepUnsentDebug("view-holder lookup skipped: no RecyclerView parent rowText=${formatKeepUnsentText(keepUnsentRowMessageText(rowRoot))} root=${describeViewBrief(rowRoot)}")
    return emptySet()
}


internal fun InstagramHooks.invokeRecyclerChildViewHolder(recyclerView: View, child: View): Any? {
    arrayOf("getChildViewHolder", "findContainingViewHolder").forEach { name ->
        invokeOneArgDeep(recyclerView, name, child)?.let { return it }
    }
    var cls: Class<*>? = recyclerView.javaClass
    var depth = 0
    while (cls != null && cls != Any::class.java && depth++ < 6) {
        cls.declaredMethods.forEach { method ->
            if ((method.name == "findContainingViewHolder" ||
                    method.name == "getChildViewHolder" ||
                    method.name == "getChildViewHolderInt") &&
                method.parameterTypes.size == 1 &&
                View::class.java.isAssignableFrom(method.parameterTypes[0])
            ) {
                val holder = runCatching {
                    method.isAccessible = true
                    method.invoke(recyclerView, child)
                }.getOrNull()
                if (holder != null) return holder
            }
        }
        cls = cls.superclass
    }
    recyclerViewHolderFromLayoutParams(child)?.let { return it }
    return null
}


internal fun InstagramHooks.recyclerViewHolderFromLayoutParams(child: View): Any? {
    val params = runCatching { child.layoutParams }.getOrNull() ?: return null
    val fieldsForLog = ArrayList<String>(10)
    var cls: Class<*>? = params.javaClass
    var depth = 0
    while (cls != null && cls != Any::class.java && depth++ < 5) {
        cls.declaredFields.forEach { field ->
            val lower = field.name.lowercase(Locale.US)
            if (fieldsForLog.size < 10) fieldsForLog += "${field.name}:${field.type.name.substringAfterLast('.')}"
            if (!lower.contains("holder") && !lower.contains("viewholder")) return@forEach
            val value = runCatching {
                field.isAccessible = true
                field.get(params)
            }.getOrNull() ?: return@forEach
            logInfoThrottled("recycler:layout-holder:${params.javaClass.name}:${value.javaClass.name}", 1_500L) {
                "Recycler holder recovered from layout params child=${describeViewBrief(child)} " +
                    "params=${params.javaClass.name} field=${field.name} holder=${value.javaClass.name}"
            }
            return value
        }
        cls = cls.superclass
    }
    logInfoThrottled("recycler:layout-holder-miss:${params.javaClass.name}:${describeViewBrief(child)}", 1_500L) {
        "Recycler holder missing in layout params child=${describeViewBrief(child)} " +
            "params=${params.javaClass.name} fields=${fieldsForLog.joinToString("|").ifBlank { "-" }}"
    }
    return null
}


internal fun InstagramHooks.collectKeepUnsentAdapterPositionIds(recyclerView: View, child: View): Set<String> {
    val position = invokeRecyclerChildPosition(recyclerView, child)
    val childIndex = (recyclerView as? ViewGroup)?.indexOfChild(child) ?: -1
    if (position < 0 && childIndex < 0) {
        if (!keepUnsentAdapterPositionMissingSeen) {
            keepUnsentAdapterPositionMissingSeen = true
            logInfo("Keep-unsent adapter-position fallback could not resolve position recycler=${describeViewBrief(recyclerView)} child=${describeViewBrief(child)}")
        }
        return emptySet()
    }
    val ids = HashSet<String>()
    val adapter = invokeNoArgDeep(recyclerView, "getAdapter")
        ?: invokeNoArgDeep(recyclerView, "getBindingAdapter")
    if (adapter != null) {
        if (position >= 0) ids += collectKeepUnsentAdapterItemIds(adapter, position)
        if (ids.isEmpty() && childIndex >= 0 && childIndex != position) {
            ids += collectKeepUnsentAdapterItemIds(adapter, childIndex)
        }
        if (ids.size > 4) {
            if (!keepUnsentAdapterPositionNoIdsSeen) {
                keepUnsentAdapterPositionNoIdsSeen = true
                logInfo("Keep-unsent adapter-position fallback rejected broad row ids position=$position childIndex=$childIndex ids=${ids.size} adapter=${adapter.javaClass.name}")
            }
            return emptySet()
        }
    }
    if (ids.isNotEmpty()) {
        if (!keepUnsentAdapterPositionSeen) {
            keepUnsentAdapterPositionSeen = true
            logInfo("Keep-unsent adapter-position fallback resolved row ids position=$position childIndex=$childIndex ids=${ids.size}")
        }
    } else if (!keepUnsentAdapterPositionNoIdsSeen) {
        keepUnsentAdapterPositionNoIdsSeen = true
        logInfo("Keep-unsent adapter-position fallback found no ids position=$position childIndex=$childIndex adapter=${adapter?.javaClass?.name}")
        if (adapter != null && !keepUnsentAdapterShapeSeen) {
            keepUnsentAdapterShapeSeen = true
            logInfo("Keep-unsent adapter shape ${describeKeepUnsentAdapterShape(adapter)}")
        }
    }
    return ids
}


internal fun InstagramHooks.invokeRecyclerChildPosition(recyclerView: View, child: View): Int {
    arrayOf("getChildAdapterPosition", "getChildLayoutPosition", "getChildPosition").forEach { name ->
        val result = invokeOneArgDeep(recyclerView, name, child)
        if (result is Number) return result.toInt()
    }
    val holder = invokeRecyclerChildViewHolder(recyclerView, child) ?: recyclerViewHolderFromLayoutParams(child)
    val holderPosition = recyclerViewHolderPosition(holder)
    if (holderPosition >= 0) {
        logInfoThrottled("recycler:holder-position:${holder?.javaClass?.name}:${describeViewBrief(child)}", 1_500L) {
            "Recycler child position recovered from holder class=${holder?.javaClass?.name ?: "-"} " +
                "position=$holderPosition child=${describeViewBrief(child)} recycler=${describeViewBrief(recyclerView)}"
        }
        return holderPosition
    }
    return -1
}


internal fun InstagramHooks.recyclerViewHolderPosition(holder: Any?): Int {
    holder ?: return -1
    arrayOf(
        "getBindingAdapterPosition",
        "getAbsoluteAdapterPosition",
        "getAdapterPosition",
        "getLayoutPosition",
        "getOldPosition"
    ).forEach { name ->
        val result = invokeNoArgDeep(holder, name)
        if (result is Number && result.toInt() >= 0) return result.toInt()
    }
    var cls: Class<*>? = holder.javaClass
    var depth = 0
    while (cls != null && cls != Any::class.java && depth++ < 6) {
        cls.declaredFields.forEach { field ->
            val lower = field.name.lowercase(Locale.US)
            if (!lower.contains("position") && field.name !in setOf("mPosition", "mOldPosition", "mPreLayoutPosition")) return@forEach
            val value = runCatching {
                field.isAccessible = true
                field.get(holder)
            }.getOrNull() as? Number ?: return@forEach
            val position = value.toInt()
            if (position >= 0) return position
        }
        cls = cls.superclass
    }
    return -1
}


internal fun InstagramHooks.collectKeepUnsentAdapterItemIds(adapter: Any, position: Int): Set<String> {
    val ids = HashSet<String>()
    collectKeepUnsentAdapterItemIds(adapter, position, ids, Collections.newSetFromMap(IdentityHashMap<Any, Boolean>()), 0)
    return ids
}


internal fun InstagramHooks.collectKeepUnsentAdapterItemIds(
    adapter: Any?,
    position: Int,
    ids: MutableSet<String>,
    seen: MutableSet<Any>,
    depth: Int
) {
    if (adapter == null || depth > 1 || isPrimitiveLike(adapter) || !seen.add(adapter)) return
    arrayOf("getItem", "getItemAt", "getItemAtPosition").forEach { name ->
        invokeOneArgDeep(adapter, name, position)?.let { item ->
            collectRowIdentityIds(item, ids, Collections.newSetFromMap(IdentityHashMap<Any, Boolean>()), 0)
        }
    }
    collectKeepUnsentAdapterListIds(adapter, position, ids)
}


internal fun InstagramHooks.collectKeepUnsentAdapterListIds(adapter: Any, position: Int, ids: MutableSet<String>) {
    val seen = Collections.newSetFromMap(IdentityHashMap<Any, Boolean>())
    var cls: Class<*>? = adapter.javaClass
    var classDepth = 0
    while (cls != null && cls != Any::class.java && classDepth++ < 5) {
        cls.declaredFields.forEach { field ->
            if (Modifier.isStatic(field.modifiers) || field.isSynthetic) return@forEach
            runCatching {
                field.isAccessible = true
                when (val value = field.get(adapter)) {
                    is List<*> -> collectKeepUnsentNearbyListItems(value, position, ids, seen)
                    is Array<*> -> collectKeepUnsentNearbyListItems(value.asList(), position, ids, seen)
                }
            }
        }
        cls = cls.superclass
    }
}


internal fun InstagramHooks.collectKeepUnsentNearbyListItems(
    items: List<*>,
    position: Int,
    ids: MutableSet<String>,
    seen: MutableSet<Any>
) {
    if (items.isEmpty()) return
    intArrayOf(position).forEach { index ->
        if (index in items.indices) {
            collectRowIdentityIds(items[index], ids, seen, 0)
        }
    }
}


internal fun InstagramHooks.invokeOneArgDeep(target: Any?, methodName: String, arg: Any?): Any? {
    if (target == null) return null
    var cls: Class<*>? = target.javaClass
    var depth = 0
    while (cls != null && cls != Any::class.java && depth++ < 8) {
        cls.declaredMethods.forEach { method ->
            if (method.name == methodName && method.parameterTypes.size == 1 && isReflectArgCompatible(method.parameterTypes[0], arg)) {
                return runCatching {
                    method.isAccessible = true
                    method.invoke(target, arg)
                }.getOrNull()
            }
        }
        cls = cls.superclass
    }
    return null
}


internal fun InstagramHooks.isReflectArgCompatible(type: Class<*>, arg: Any?): Boolean {
    if (arg == null) return !type.isPrimitive
    if (type.isAssignableFrom(arg.javaClass)) return true
    if (arg is Int) {
        return type == Integer.TYPE || type == Integer::class.java ||
            type == Long::class.javaPrimitiveType || type == java.lang.Long::class.java
    }
    return false
}


internal fun InstagramHooks.shouldTraverseKeepUnsentAdapter(value: Any?, depth: Int): Boolean {
    if (value == null || depth >= 3 || value is View || isPrimitiveLike(value)) return false
    val className = value.javaClass.name
    if (className.startsWith("android.") ||
        className.startsWith("androidx.") ||
        className.startsWith("java.") ||
        className.startsWith("kotlin.")
    ) return false
    val lower = className.lowercase(Locale.US)
    return lower.contains("adapter") ||
        lower.contains("binder") ||
        lower.contains("model") ||
        lower.contains("message") ||
        lower.contains("direct") ||
        className.startsWith("X.")
}


internal fun InstagramHooks.describeKeepUnsentAdapterShape(adapter: Any): String {
    val parts = ArrayList<String>()
    var cls: Class<*>? = adapter.javaClass
    var depth = 0
    while (cls != null && cls != Any::class.java && depth++ < 3 && parts.size < 18) {
        cls.declaredFields.forEach { field ->
            if (parts.size >= 18 || Modifier.isStatic(field.modifiers) || field.isSynthetic) return@forEach
            runCatching {
                field.isAccessible = true
                val value = field.get(adapter)
                val summary = when (value) {
                    null -> "null"
                    is Collection<*> -> "${value.javaClass.simpleName}[${value.size}]"
                    is Array<*> -> "Array[${value.size}]"
                    else -> value.javaClass.name
                }
                parts += "${field.name}:${summary}"
            }
        }
        cls = cls.superclass
    }
    return "${adapter.javaClass.name} fields=${parts.joinToString(",")}"
}


internal fun InstagramHooks.collectRowIdentityIds(target: Any?, ids: MutableSet<String>, seen: MutableSet<Any>, depth: Int) {
    if (target == null || depth > 4) return
    when (target) {
        is String -> {
            addRowMessageId(target, ids, allowLooseKey = depth > 0)
            return
        }
        is Array<*> -> {
            target.take(24).forEach { collectRowIdentityIds(it, ids, seen, depth + 1) }
            return
        }
        is Iterable<*> -> {
            target.take(24).forEach { collectRowIdentityIds(it, ids, seen, depth + 1) }
            return
        }
        is Map<*, *> -> {
            target.values.take(24).forEach { collectRowIdentityIds(it, ids, seen, depth + 1) }
            return
        }
    }
    if (isPrimitiveLike(target) || !seen.add(target)) return
    val scopedIdentityObject = looksLikeDirectMessageIdentityObject(target)
    if (isMessageIdentifierObject(target)) collectMessageIdentifierFields(target, ids)

    arrayOf("getKey", "A0o", "A0p", "A0r", "A0s").forEach { methodName ->
        val value = invokeNoArgDeep(target, methodName)
        if (value is String) {
            if (methodName == "getKey") addRowMessageId(value, ids, allowLooseKey = true) else addMessageIdentifierId(value, ids)
        } else if (value != null && !isPrimitiveLike(value)) {
            collectRowIdentityIds(value, ids, seen, depth + 1)
        }
    }
    arrayOf("BS4", "CHD", "Baq", "BX3", "A0e").forEach { methodName ->
        invokeNoArgDeep(target, methodName)?.takeIf { !isPrimitiveLike(it) }?.let {
            collectRowIdentityIds(it, ids, seen, depth + 1)
        }
    }

    var cls: Class<*>? = target.javaClass
    var classDepth = 0
    while (cls != null && cls != Any::class.java && classDepth++ < 4) {
        cls.declaredFields.forEach { field ->
            if (Modifier.isStatic(field.modifiers) || field.isSynthetic || field.type.isPrimitive) return@forEach
            runCatching {
                field.isAccessible = true
                val value = field.get(target) ?: return@forEach
                if (value is String) addRowMessageId(value, ids, allowLooseKey = scopedIdentityObject || depth > 0)
                else if (shouldTraverseRowIdentityObject(value, depth)) collectRowIdentityIds(value, ids, seen, depth + 1)
            }
        }
        cls = cls.superclass
    }
}


internal fun InstagramHooks.looksLikeDirectMessageIdentityObject(target: Any?): Boolean {
    val lower = target?.javaClass?.name?.lowercase(Locale.US).orEmpty()
    return lower.contains("message") ||
        lower.contains("direct") ||
        lower.contains("threaditem") ||
        lower.contains("identifier") ||
        lower.contains("itemid")
}


internal fun InstagramHooks.collectDirectMessageGetterIds(target: Any?, ids: MutableSet<String>, seen: MutableSet<Any>, depth: Int) {
    if (target == null || depth > 3 || isPrimitiveLike(target) || !seen.add(target)) return
    arrayOf("A0o", "A0p", "A0r", "A0s").forEach { addMessageIdentifierId(invokeStringLikeNoArg(target, it), ids) }
    var cls: Class<*>? = target.javaClass
    var classDepth = 0
    while (cls != null && cls != Any::class.java && classDepth++ < 4) {
        cls.declaredFields.forEach { field ->
            if (Modifier.isStatic(field.modifiers) || field.isSynthetic || field.type.isPrimitive || field.type == String::class.java) return@forEach
            runCatching {
                field.isAccessible = true
                val value = field.get(target) ?: return@forEach
                if (!isPrimitiveLike(value)) collectDirectMessageGetterIds(value, ids, seen, depth + 1)
            }
        }
        cls = cls.superclass
    }
}


internal fun InstagramHooks.addRowMessageId(value: String?, out: MutableSet<String>, allowLooseKey: Boolean): Boolean {
    val trimmed = value?.trim().orEmpty()
    if (!isMessageScopedId(trimmed, allowNumeric = allowLooseKey)) return false
    return out.add(trimmed)
}


internal fun InstagramHooks.addMessageIdentifierId(value: String?, out: MutableSet<String>): Boolean {
    val trimmed = value?.trim().orEmpty()
    if (!isMessageScopedId(trimmed, allowNumeric = true)) return false
    return out.add(trimmed)
}


internal fun InstagramHooks.isMessageIdentifierObject(target: Any?): Boolean {
    val className = target?.javaClass?.name?.lowercase(Locale.US).orEmpty()
    return className.contains("messageidentifier") ||
        className.contains("directmessageidentifier") ||
        className.contains("messageid")
}


internal fun InstagramHooks.collectMessageIdentifierFields(target: Any?, ids: MutableSet<String>) {
    var cls: Class<*>? = target?.javaClass
    var depth = 0
    while (cls != null && cls != Any::class.java && depth++ < 4) {
        cls.declaredFields.forEach { field ->
            if (Modifier.isStatic(field.modifiers) || field.isSynthetic || field.type != String::class.java) return@forEach
            runCatching {
                field.isAccessible = true
                addMessageIdentifierId(field.get(target) as? String, ids)
            }
        }
        cls = cls.superclass
    }
}


internal fun InstagramHooks.shouldTraverseRowIdentityObject(value: Any?, depth: Int): Boolean {
    if (value == null || depth >= 4 || value is View || isPrimitiveLike(value)) return false
    val className = value.javaClass.name
    if (className.startsWith("android.") ||
        className.startsWith("androidx.") ||
        className.startsWith("java.") ||
        className.startsWith("kotlin.") ||
        className.contains("UserSession")
    ) return false
    val lower = className.lowercase(Locale.US)
    return depth < 2 ||
        lower.contains("message") ||
        lower.contains("direct") ||
        lower.contains("identifier") ||
        className.startsWith("p000X.")
}


internal fun InstagramHooks.rememberKeepUnsentBoundRows(ids: Set<String>, rowRoot: View) {
    val rowIds = extractRowBindableIds(ids)
    if (rowIds.isEmpty()) return
    if (!keepUnsentRowBindingSeen) {
        keepUnsentRowBindingSeen = true
        logInfo("Keep-unsent bound Direct row ids: ${rowIds.size}")
    }
    synchronized(keepUnsentBoundRows) {
        rowIds.forEach { rawId ->
            val id = rawId.trim()
            if (keepUnsentAmbiguousBoundIds.contains(id)) return@forEach
            val existing = keepUnsentBoundRows[id]?.get()
            if (existing != null && existing.parent != null && existing !== rowRoot) {
                keepUnsentBoundRows.remove(id)
                keepUnsentAmbiguousBoundIds += id
                while (keepUnsentAmbiguousBoundIds.size > MAX_KEEP_UNSENT_IDS) {
                    keepUnsentAmbiguousBoundIds.remove(keepUnsentAmbiguousBoundIds.first())
                }
                logKeepUnsentDebug("bound-id ambiguous id=${formatKeepUnsentId(id)} oldText=${formatKeepUnsentText(keepUnsentRowMessageText(existing))} newText=${formatKeepUnsentText(keepUnsentRowMessageText(rowRoot))}")
            } else {
                keepUnsentBoundRows[id] = WeakReference(rowRoot)
            }
        }
    }
    rememberKeepUnsentRecentRowText(rowRoot, rowIds)
}


internal fun InstagramHooks.rememberKeepUnsentVisibleTextRow(rowRoot: View) {
    loadKeepUnsentDeletedIds(rowRoot.context)
    ensureKeepUnsentInlineMarkerVisible(rowRoot)
    val text = keepUnsentRowMessageText(rowRoot) ?: return
    logKeepUnsentDebug("visible-text-row text=${formatKeepUnsentText(text)} root=${describeViewBrief(rowRoot)}")
    rememberKeepUnsentVisibleRowTextMapping(rowRoot, text)
    rememberKeepUnsentRecentRowText(rowRoot, emptySet(), text, collectIdsIfMissing = false)
    val textDeletedAt = synchronized(keepUnsentDeletedTexts) { keepUnsentDeletedTexts[text] ?: 0L }
    if (textDeletedAt <= 0L) return
    val rowIds = extractRowBindableIds(collectKeepUnsentViewRowIds(rowRoot, rowRoot) + collectKeepUnsentRecyclerHolderIds(rowRoot))
    val idDeletedAt = if (rowIds.isEmpty()) 0L else keepUnsentDeletedAt(rowIds)
    val deletedAt = when {
        idDeletedAt > 0L -> maxOf(idDeletedAt, textDeletedAt)
        rowIds.isNotEmpty() -> 0L
        shouldApplyKeepUnsentTextOnlyMarker(rowRoot, text) -> textDeletedAt
        else -> 0L
    }
    if (deletedAt > 0L) applyKeepUnsentDeletedMarker(rowRoot, deletedAt)
}


internal fun InstagramHooks.rememberKeepUnsentDeletedTexts(texts: Collection<String>, deletedAt: Long) {
    var added = 0
    var changed = false
    synchronized(keepUnsentDeletedTexts) {
        texts.mapNotNull(::normalizeKeepUnsentMessageText).forEach { text ->
            if (!isPersistableKeepUnsentDeletedText(text)) return@forEach
            if (!keepUnsentDeletedTexts.containsKey(text)) added++
            if (keepUnsentDeletedTexts[text] != deletedAt) changed = true
            keepUnsentDeletedTexts[text] = deletedAt
        }
    }
    logKeepUnsentDebug("remember-deleted-texts normalized=${formatKeepUnsentTexts(texts)} added=$added")
    if (changed) {
        markKeepUnsentPersistDirty(androidContext, "deleted-texts")
    }
    if (added > 0) logInfo("Marked unsent Direct message texts: $added")
}


internal fun InstagramHooks.rememberKeepUnsentDirectTextViewBinding(textView: TextView) {
    val text = normalizeKeepUnsentMessageText(textView.text) ?: return
    if (!isPersistableKeepUnsentDeletedText(text)) return
    val rowRoot = nearestKeepUnsentRowRoot(textView) ?: textView
    logKeepUnsentDebug("direct-text binding text=${formatKeepUnsentText(text)} row=${describeViewBrief(rowRoot)}")
    rememberKeepUnsentVisibleRowTextMapping(rowRoot, text)
    rememberKeepUnsentRecentRowText(rowRoot, emptySet(), text, collectIdsIfMissing = false)
}


internal fun InstagramHooks.rememberKeepUnsentVisibleRowTextMapping(rowRoot: View, text: String) {
    synchronized(keepUnsentVisibleRowsByText) {
        val rows = keepUnsentVisibleRowsByText.getOrPut(text) { mutableListOf() }
        rows.removeAll { ref ->
            val row = ref.get()
            row == null || row.parent == null || row === rowRoot || keepUnsentRowMessageText(row) != text
        }
        rows += WeakReference(rowRoot)
        while (rows.size > 4) rows.removeAt(0)
    }
}


internal fun InstagramHooks.rememberKeepUnsentRecentRowText(
    rowRoot: View,
    ids: Set<String> = emptySet(),
    rawText: String? = null,
    collectIdsIfMissing: Boolean = true
) {
    val text = normalizeKeepUnsentMessageText(rawText ?: keepUnsentRowMessageText(rowRoot)) ?: return
    if (!isPersistableKeepUnsentDeletedText(text)) return
    val now = System.currentTimeMillis()
    val bounds = Rect()
    val boundsSource = findKeepUnsentDirectTextView(rowRoot) ?: rowRoot
    val hasBounds = boundsSource.getGlobalVisibleRect(bounds) || rowRoot.getGlobalVisibleRect(bounds)
    val entry = KeepUnsentRecentText(
        text = text,
        atMs = now,
        left = if (hasBounds) bounds.left else -1,
        top = if (hasBounds) bounds.top else -1,
        right = if (hasBounds) bounds.right else -1,
        bottom = if (hasBounds) bounds.bottom else -1
    )
    keepUnsentRecentTextByRow[rowRoot] = entry
    val rowIds = extractRowBindableIds(
        if (ids.isEmpty() && collectIdsIfMissing) {
            collectKeepUnsentViewRowIds(rowRoot, rowRoot) + collectKeepUnsentRecyclerHolderIds(rowRoot)
        } else {
            ids
        }
    )
    logKeepUnsentDebug(
        "recent-row-text stored text=${formatKeepUnsentText(text)} ids=${formatKeepUnsentIds(rowIds)} bounds=${entry.left},${entry.top},${entry.right},${entry.bottom} row=${describeViewBrief(rowRoot)}"
    )
    if (rowIds.isEmpty()) return
    synchronized(keepUnsentRecentTextById) {
        rowIds.forEach { rawId ->
            val id = rawId.trim()
            if (id.isNotBlank() && !keepUnsentAmbiguousBoundIds.contains(id)) keepUnsentRecentTextById[id] = entry
        }
    }
}


internal fun InstagramHooks.recentKeepUnsentTextsForIds(ids: Collection<String>): List<String> {
    val lookupIds = (extractDeletedMessageIds(ids) + extractRowBindableIds(ids))
        .map { it.trim() }
        .filter { it.isNotBlank() }
        .distinct()
    if (lookupIds.isEmpty()) return emptyList()
    val now = System.currentTimeMillis()
    val output = LinkedHashSet<String>()
    synchronized(keepUnsentRecentTextById) {
        lookupIds.forEach { id ->
            keepUnsentRecentTextById[id]
                ?.takeIf { now - it.atMs in 0L..KEEP_UNSENT_RECENT_TEXT_TTL_MS }
                ?.let { output += it.text }
        }
        if (output.isEmpty()) {
            keepUnsentRecentTextById.forEach { (boundId, entry) ->
                if (now - entry.atMs !in 0L..KEEP_UNSENT_RECENT_TEXT_TTL_MS) return@forEach
                if (lookupIds.any { lookup -> idsLikelyMatch(boundId, lookup) }) output += entry.text
            }
        }
    }
    if (output.isNotEmpty()) logInfo("Recovered keep-unsent Direct text from recent ids: ${output.size}")
    return output.toList()
}


internal fun InstagramHooks.recentKeepUnsentTextNearLastTouch(): String? {
    val touchAge = System.currentTimeMillis() - dmLastMessageActionTouchAtMs
    if (touchAge !in 0..30_000L) return null
    val x = dmLastMessageActionTouchX.toInt()
    val y = dmLastMessageActionTouchY.toInt()
    if (x < 0 || y < 0) return null
    currentActivity?.window?.decorView?.let { root ->
        keepUnsentAccessibilityTextAtPoint(root, x, y)?.let { return it }
    }
    val now = System.currentTimeMillis()
    val entries = LinkedHashSet<KeepUnsentRecentText>()
    synchronized(keepUnsentRecentTextByRow) {
        entries += keepUnsentRecentTextByRow.values.filter { now - it.atMs in 0L..KEEP_UNSENT_RECENT_TEXT_TTL_MS }
    }
    synchronized(keepUnsentRecentTextById) {
        entries += keepUnsentRecentTextById.values.filter { now - it.atMs in 0L..KEEP_UNSENT_RECENT_TEXT_TTL_MS }
    }
    if (entries.isEmpty()) {
        logInfo("Keep-unsent recent text recovery failed: cache empty touchAge=$touchAge x=$x y=$y")
        return null
    }
    val touchSlop = dp(currentActivity?.window?.decorView ?: return null, 72)
    val nearTouch = entries
        .filter { it.hasBounds && x in (it.left - touchSlop)..(it.right + touchSlop) && y in (it.top - touchSlop)..(it.bottom + touchSlop) }
        .minByOrNull { it.distanceTo(x, y) }
    val chosen = nearTouch ?: entries.maxByOrNull { it.atMs }?.takeIf { now - it.atMs <= 2 * 60 * 1000L }
    if (chosen != null) {
        logInfo(
            "Recovered keep-unsent Direct text from recent visible row text=${formatKeepUnsentText(chosen.text)} " +
                "nearTouch=${nearTouch != null} distance=${chosen.distanceTo(x, y)} entries=${entries.size}"
        )
    } else {
        logInfo("Keep-unsent recent text recovery failed: no near/fresh row touchAge=$touchAge entries=${entries.size} x=$x y=$y")
    }
    return chosen?.text
}


internal fun InstagramHooks.keepUnsentAccessibilityTextAtPoint(root: View, rawX: Int, rawY: Int): String? {
    return runCatching {
        val hits = ArrayList<Pair<String, Int>>()
        val decorNodes = intArrayOf(0)
        val node = root.createAccessibilityNodeInfo()
        if (node != null) {
            try {
                collectKeepUnsentAccessibilityTextHits(node, rawX, rawY, hits, intArrayOf(1_200), decorNodes)
            } finally {
                node.recycle()
            }
        }
        val providerStats = intArrayOf(0, 0, 0)
        if (hits.isEmpty()) {
            collectKeepUnsentAccessibilityProviderTextHits(
                root,
                rawX,
                rawY,
                hits,
                viewBudget = intArrayOf(600),
                nodeBudget = intArrayOf(1_200),
                stats = providerStats
            )
        }
        val chosen = hits.minByOrNull { it.second }?.first
        if (chosen != null) {
            logInfo(
                "Recovered keep-unsent Direct text from accessibility touch text=${formatKeepUnsentText(chosen)} " +
                    "x=$rawX y=$rawY hits=${hits.size} decorNodes=${decorNodes[0]} providerViews=${providerStats[0]} " +
                    "providers=${providerStats[1]} providerNodes=${providerStats[2]}"
            )
        } else {
            logInfo(
                "Keep-unsent accessibility touch found no message text x=$rawX y=$rawY decorNodes=${decorNodes[0]} " +
                    "providerViews=${providerStats[0]} providers=${providerStats[1]} providerNodes=${providerStats[2]}"
            )
        }
        chosen
    }.getOrElse {
        logError("Keep-unsent accessibility touch recovery failed", it)
        null
    }
}


internal fun InstagramHooks.collectKeepUnsentAccessibilityTextHits(
    node: AccessibilityNodeInfo?,
    rawX: Int,
    rawY: Int,
    hits: MutableList<Pair<String, Int>>,
    budget: IntArray,
    visited: IntArray? = null,
    visitedIndex: Int = 0
) {
    if (node == null || budget[0]-- <= 0) return
    visited?.let { it[visitedIndex]++ }
    val rect = Rect()
    runCatching { node.getBoundsInScreen(rect) }
    if (!rect.isEmpty && rect.contains(rawX, rawY)) {
        val viewId = runCatching { node.viewIdResourceName.orEmpty() }.getOrDefault("")
        val text = node.text?.toString().orEmpty()
        val description = node.contentDescription?.toString().orEmpty()
        keepUnsentAccessibilityMessageText(text, description, viewId)?.let { normalized ->
            hits += normalized to (rect.width().coerceAtLeast(1) * rect.height().coerceAtLeast(1))
        }
    }
    for (i in 0 until node.childCount) {
        val child = runCatching { node.getChild(i) }.getOrNull() ?: continue
        try {
            collectKeepUnsentAccessibilityTextHits(child, rawX, rawY, hits, budget, visited, visitedIndex)
        } finally {
            child.recycle()
        }
        if (budget[0] <= 0) return
    }
}


internal fun InstagramHooks.collectKeepUnsentAccessibilityProviderTextHits(
    view: View?,
    rawX: Int,
    rawY: Int,
    hits: MutableList<Pair<String, Int>>,
    viewBudget: IntArray,
    nodeBudget: IntArray,
    stats: IntArray
) {
    if (view == null || viewBudget[0]-- <= 0 || view.visibility != View.VISIBLE) return
    val rect = Rect()
    if (!view.getGlobalVisibleRect(rect) || rect.isEmpty || !rect.contains(rawX, rawY)) return
    stats[0]++
    val provider = runCatching { view.accessibilityNodeProvider }.getOrNull()
    if (provider != null) {
        stats[1]++
        val beforeHits = hits.size
        val providerNode = runCatching {
            provider.createAccessibilityNodeInfo(AccessibilityNodeProvider.HOST_VIEW_ID)
        }.getOrNull()
        if (providerNode != null) {
            try {
                collectKeepUnsentAccessibilityTextHits(providerNode, rawX, rawY, hits, nodeBudget, stats, 2)
            } finally {
                providerNode.recycle()
            }
        }
        if (hits.size == beforeHits && nodeBudget[0] > 0) {
            val searched = runCatching {
                provider.findAccessibilityNodeInfosByText("", AccessibilityNodeProvider.HOST_VIEW_ID).orEmpty()
            }.getOrDefault(emptyList())
            searched.asSequence().take(120).forEach { node ->
                try {
                    collectKeepUnsentAccessibilityTextHits(node, rawX, rawY, hits, nodeBudget, stats, 2)
                } finally {
                    node.recycle()
                }
                if (nodeBudget[0] <= 0) return@forEach
            }
        }
    }
    if (view is ViewGroup) {
        for (i in view.childCount - 1 downTo 0) {
            collectKeepUnsentAccessibilityProviderTextHits(view.getChildAt(i), rawX, rawY, hits, viewBudget, nodeBudget, stats)
            if (viewBudget[0] <= 0 || nodeBudget[0] <= 0) return
        }
    }
}


internal fun InstagramHooks.keepUnsentAccessibilityMessageText(text: String, description: String, viewId: String): String? {
    val raw = text.ifBlank { description }
    val normalized = normalizeKeepUnsentMessageText(raw) ?: return null
    if (!isPersistableKeepUnsentDeletedText(normalized)) return null
    val lower = normalized.lowercase(Locale.US)
    if (lower.startsWith("double tap to") || lower.startsWith("view photo") || lower.startsWith("view video")) return null
    val lowerDesc = description.lowercase(Locale.US)
    if (lowerDesc.startsWith("view photo") || lowerDesc.startsWith("view video")) return null
    val lowerId = viewId.lowercase(Locale.US)
    if (lowerId.contains("visual") ||
        lowerId.contains("digest") ||
        lowerId.contains("footer") ||
        lowerId.contains("header") ||
        lowerId.contains("username") ||
        lowerId.contains("profile_attribution") ||
        lowerId.endsWith("/title_text") ||
        lowerId.endsWith(":id/title_text")
    ) {
        return null
    }
    return normalized
}


internal fun InstagramHooks.isPersistableKeepUnsentDeletedText(text: String): Boolean {
    val normalized = normalizeKeepUnsentMessageText(text) ?: return false
    return normalized.length >= MIN_KEEP_UNSENT_PERSISTED_TEXT_LENGTH &&
        !isDmMessageActionMenuOrChromeText(normalized)
}


internal fun InstagramHooks.markRecentKeepUnsentNativeUnsend(root: View? = null, rawX: Float? = null, rawY: Float? = null, retryAfterOverlayClose: Boolean = false) {
    val existingLastText = keepUnsentLastActionRowText
    if (existingLastText == null || !isPersistableKeepUnsentDeletedText(existingLastText)) {
        rememberNewestVisibleKeepUnsentActionRow("native-unsend")
    }
    val deletedAt = System.currentTimeMillis()
    val overlayActive = root?.let { rootContainsActiveDmMessageActionsOverlay(it) || hasPurrfectDmActionRowsVisible(it) } == true
    val snapshotRow = keepUnsentLastActionRowRoot?.get()
        ?.let { nearestKeepUnsentRowRoot(it) }
        ?.takeIf(::hasKeepUnsentDirectTextRow)
    val touchRow = findKeepUnsentRowNearLastMessageActionTouch()
        ?.takeIf(::hasKeepUnsentDirectTextRow)
    val pointRow = if (!overlayActive && root != null && rawX != null && rawY != null) {
        findKeepUnsentRowAtScreenPoint(root, rawX, rawY)?.takeIf(::hasKeepUnsentDirectTextRow)
    } else {
        null
    }
    val rowRoot = snapshotRow ?: touchRow ?: pointRow
    val lastActionText = keepUnsentLastActionRowText?.takeIf(::isPersistableKeepUnsentDeletedText)
    val rowIds = rowRoot?.let { collectKeepUnsentViewRowIds(it, it) + collectKeepUnsentRecyclerHolderIds(it) }.orEmpty()
    val rowMatchesActionSnapshot = rowRoot != null && (
        rowRoot === snapshotRow ||
            rowRoot === touchRow ||
            (rowIds.isNotEmpty() && keepUnsentLastActionRowIds.any { snapshotId ->
                rowIds.any { rowId -> rowId == snapshotId || idsLikelyMatch(rowId, snapshotId) }
            })
        )
    val trustedRowIds = if (rowMatchesActionSnapshot) rowIds else emptySet()
    val rowText = if (rowMatchesActionSnapshot) rowRoot?.let { keepUnsentRowMessageText(it) } else null
    val deletedIds = extractDeletedMessageIds(trustedRowIds + keepUnsentLastActionRowIds)
    val cachedTexts = recentKeepUnsentTextsForIds(trustedRowIds + keepUnsentLastActionRowIds)
        .filter(::isPersistableKeepUnsentDeletedText)
    val touchRecoveredText = if (deletedIds.isEmpty() && rowMatchesActionSnapshot && rowText == null && lastActionText == null && cachedTexts.isEmpty()) {
        recentKeepUnsentTextNearLastTouch()
    } else {
        null
    }
    val deletedTexts = (listOfNotNull(rowText, lastActionText, touchRecoveredText) + cachedTexts)
        .mapNotNull(::normalizeKeepUnsentMessageText)
        .filter(::isPersistableKeepUnsentDeletedText)
        .distinct()
    logInfo(
        "Keep-unsent native-unsend summary retry=$retryAfterOverlayClose root=${describeViewBrief(root)} row=${describeViewBrief(rowRoot)} " +
            "raw=${rawX?.toInt() ?: -1},${rawY?.toInt() ?: -1} rowText=${formatKeepUnsentText(rowText)} " +
            "lastText=${formatKeepUnsentText(lastActionText)} cachedTexts=${formatKeepUnsentTexts(cachedTexts)} " +
            "touchText=${formatKeepUnsentText(touchRecoveredText)} rowIds=${formatKeepUnsentIds(rowIds)} " +
            "rowMatches=$rowMatchesActionSnapshot lastIds=${formatKeepUnsentIds(keepUnsentLastActionRowIds)} deletedIds=${formatKeepUnsentIds(deletedIds)} " +
            "deletedTexts=${formatKeepUnsentTexts(deletedTexts)}"
    )

    if (deletedIds.isNotEmpty()) {
        var changed = false
        synchronized(keepUnsentDeletedIds) {
            deletedIds.forEach { id ->
                val key = id.trim()
                if (keepUnsentDeletedIds[key] != deletedAt) changed = true
                keepUnsentDeletedIds[key] = deletedAt
            }
        }
        if (changed) {
            markKeepUnsentPersistDirty(androidContext, "native-unsend-ids")
        }
        rememberKeepUnsentTemporalDeleteCandidate(deletedAt)
        decorateKeepUnsentBoundRows(deletedIds)
        mainHandler.postDelayed({ decorateKeepUnsentBoundRows(deletedIds) }, 220L)
    }

    if (deletedTexts.isNotEmpty()) {
        rememberKeepUnsentDeletedTexts(deletedTexts, deletedAt)
        deletedTexts.forEach { persistKeepUnsentDeletedTextOnce(androidContext, it, deletedAt) }
        decorateKeepUnsentTextRows(deletedTexts, deletedAt)
        scheduleKeepUnsentTextDecorationRetries(deletedTexts, deletedAt)
    } else {
        logInfo("Keep-unsent native-unsend had no recoverable message text; marker may be visual-only unless rendered sweep recovers it")
    }
    val decorated = decorateRecentKeepUnsentActionAnchor(deletedAt, deletedIds, deletedTexts)
    logInfo("Keep-unsent native-unsend decoration decorated=$decorated rowPresent=${rowRoot != null} texts=${deletedTexts.size} ids=${deletedIds.size}")
    if (!decorated && rowMatchesActionSnapshot && hasKeepUnsentDirectTextRow(rowRoot)) {
        val stableRowText = rowText ?: lastActionText ?: rowRoot?.let { keepUnsentRowMessageText(it) }
        if (stableRowText != null) {
            logInfo("Keep-unsent native-unsend applying direct row fallback text=${formatKeepUnsentText(stableRowText)}")
            rememberKeepUnsentDeletedTexts(listOf(stableRowText), deletedAt)
            persistKeepUnsentDeletedTextOnce(rowRoot!!.context, stableRowText, deletedAt)
            scheduleKeepUnsentTextDecorationRetries(listOf(stableRowText), deletedAt)
        } else {
            logInfo("Keep-unsent native-unsend direct row fallback had no stable text row=${describeViewBrief(rowRoot)}")
        }
        applyKeepUnsentDeletedMarker(rowRoot!!, deletedAt)
    }
    scanVisibleKeepUnsentRowsSoon("native-unsend", 0L)
    scanVisibleKeepUnsentRowsSoon("native-unsend-retry", 180L)
    schedulePersistVisibleKeepUnsentRenderedMarkers("native-unsend")
    mainHandler.postDelayed({ decorateRecentKeepUnsentActionAnchor(deletedAt, deletedIds, deletedTexts) }, 220L)
    if (!retryAfterOverlayClose && rawX != null && rawY != null && deletedIds.isEmpty()) {
        val tapX = rawX
        val tapY = rawY
        mainHandler.postDelayed({
            val latestRoot = currentActivity?.window?.decorView ?: root
            if (latestRoot != null) markRecentKeepUnsentNativeUnsend(latestRoot, tapX, tapY, retryAfterOverlayClose = true)
        }, 90L)
    }
}


internal fun InstagramHooks.findKeepUnsentRowAtScreenPoint(root: View, rawX: Float, rawY: Float): View? {
    findKeepUnsentLooseTextRowAtScreenPoint(root, rawX.toInt(), rawY.toInt(), intArrayOf(900))?.let { return it }
    findKeepUnsentTextRowAtScreenPoint(root, rawX.toInt(), rawY.toInt(), intArrayOf(900))?.let { return it }
    val rows = ArrayList<View>()
    collectVisibleKeepUnsentTextRowRoots(root, rows, intArrayOf(650))
    val rect = Rect()
    val distinct = rows.distinctBy { System.identityHashCode(it) }
    distinct.firstOrNull { row ->
        row.getGlobalVisibleRect(rect) && rect.contains(rawX.toInt(), rawY.toInt())
    }?.let { return it }
    return distinct
        .filter { row ->
            row.getGlobalVisibleRect(rect) &&
                rawY.toInt() in (rect.top - dp(row, 36))..(rect.bottom + dp(row, 36)) &&
                rawX >= rect.left - dp(row, 48) &&
                rawX <= rect.right + dp(row, 48)
        }
        .minByOrNull { row ->
            row.getGlobalVisibleRect(rect)
            abs(rect.centerY() - rawY.toInt())
        }
}


internal fun InstagramHooks.findKeepUnsentTextRowAtScreenPoint(view: View?, rawX: Int, rawY: Int, budget: IntArray): View? {
    if (view == null || budget[0]-- <= 0 || view.visibility != View.VISIBLE) return null
    val rect = Rect()
    if (!view.getGlobalVisibleRect(rect) || !rect.contains(rawX, rawY)) return null
    if (view is TextView && isKeepUnsentMessageTextCandidate(view)) {
        nearestKeepUnsentRowRoot(view)?.let { return it }
    }
    if (view is ViewGroup) {
        for (i in view.childCount - 1 downTo 0) {
            findKeepUnsentTextRowAtScreenPoint(view.getChildAt(i), rawX, rawY, budget)?.let { return it }
            if (budget[0] <= 0) return null
        }
    }
    return null
}


internal fun InstagramHooks.findKeepUnsentLooseTextRowAtScreenPoint(view: View?, rawX: Int, rawY: Int, budget: IntArray): View? {
    if (view == null || budget[0]-- <= 0 || view.visibility != View.VISIBLE) return null
    val rect = Rect()
    if (view is TextView && isKeepUnsentMessageTextCandidate(view) && view.getGlobalVisibleRect(rect) && rect.contains(rawX, rawY)) {
        nearestKeepUnsentRowRoot(view)?.let { return it }
    }
    if (view is ViewGroup) {
        for (i in view.childCount - 1 downTo 0) {
            findKeepUnsentLooseTextRowAtScreenPoint(view.getChildAt(i), rawX, rawY, budget)?.let { return it }
            if (budget[0] <= 0) return null
        }
    }
    return null
}


internal fun InstagramHooks.decorateRecentKeepUnsentActionAnchor(
    deletedAt: Long,
    deletedIds: Set<String>,
    deletedTexts: Collection<String> = emptySet()
): Boolean {
    val normalizedDeletedTexts = deletedTexts.mapNotNull(::normalizeKeepUnsentMessageText).toSet()
    val candidates = listOfNotNull(
        keepUnsentLastActionRowRoot?.get(),
        findKeepUnsentRowNearLastMessageActionTouch(),
        recentDmMessageActionAnchor()
    ).distinctBy { System.identityHashCode(nearestKeepUnsentRowRoot(it) ?: it) }
    logKeepUnsentDebug("decorate-anchor candidates=${candidates.size} ids=${formatKeepUnsentIds(deletedIds)} texts=${formatKeepUnsentTexts(normalizedDeletedTexts)}")
    candidates.forEach { anchor ->
        val rowRoot = nearestKeepUnsentRowRoot(anchor) ?: return@forEach
        if (findViewByResourceName(rowRoot, "direct_text_message_text_view") == null) return@forEach
        val rowText = keepUnsentRowMessageText(rowRoot)
        val rowIds = collectKeepUnsentViewRowIds(rowRoot, rowRoot) + collectKeepUnsentRecyclerHolderIds(rowRoot)
        val idsMatch = rowIds.isNotEmpty() && deletedIds.any { rowIds.contains(it) }
        val textMatches = rowText != null && rowText in normalizedDeletedTexts
        val touchMatches = isLastMessageActionTouchInsideRow(rowRoot)
        val recentActionMatches = isRecentKeepUnsentActionRow(rowRoot, rowIds, rowText)
        logKeepUnsentDebug(
            "decorate-anchor candidate row=${describeViewBrief(rowRoot)} rowText=${formatKeepUnsentText(rowText)} " +
                "rowIds=${formatKeepUnsentIds(rowIds)} idsMatch=$idsMatch textMatch=$textMatches touchMatch=$touchMatches recentMatch=$recentActionMatches"
        )
        if (!idsMatch && !textMatches && !touchMatches && !recentActionMatches) return@forEach
        rowText?.let { text ->
            rememberKeepUnsentVisibleTextRow(rowRoot)
            rememberKeepUnsentDeletedTexts(listOf(text), deletedAt)
            persistKeepUnsentDeletedTextOnce(rowRoot.context, text, deletedAt)
        }
        applyKeepUnsentDeletedMarker(rowRoot, deletedAt)
        return true
    }
    return false
}


internal fun InstagramHooks.isRecentKeepUnsentActionRow(rowRoot: View, rowIds: Set<String>, rowText: String?): Boolean {
    val age = System.currentTimeMillis() - keepUnsentLastActionRowAtMs
    if (age !in 0..30_000L) return false
    keepUnsentLastActionRowRoot?.get()?.let { if (it === rowRoot) return true }
    val snapshotIds = keepUnsentLastActionRowIds
    if (snapshotIds.isNotEmpty() && rowIds.any { it in snapshotIds }) return true
    val snapshotText = keepUnsentLastActionRowText
    return snapshotText != null && rowText != null && snapshotText == rowText && isLastMessageActionTouchInsideRow(rowRoot)
}


internal fun InstagramHooks.isLastMessageActionTouchInsideRow(rowRoot: View): Boolean {
    val age = System.currentTimeMillis() - dmLastMessageActionTouchAtMs
    if (age !in 0..15_000L) return false
    val x = dmLastMessageActionTouchX.toInt()
    val y = dmLastMessageActionTouchY.toInt()
    if (x < 0 || y < 0) return false
    val rect = Rect()
    return rowRoot.getGlobalVisibleRect(rect) && rect.contains(x, y)
}


internal fun InstagramHooks.findKeepUnsentRowNearLastMessageActionTouch(): View? {
    val age = System.currentTimeMillis() - dmLastMessageActionTouchAtMs
    if (age !in 0..15_000L) return null
    val x = dmLastMessageActionTouchX.toInt()
    val y = dmLastMessageActionTouchY.toInt()
    if (x < 0 || y < 0) return null
    val root = currentActivity?.window?.decorView ?: return null
    val rows = ArrayList<View>()
    val scanRoot = dmMessageListViewRef?.get()?.takeIf { it.isShown && isDirectMessageListView(it) } ?: root
    collectVisibleKeepUnsentTextRowRoots(scanRoot, rows, intArrayOf(650))
    val distinct = rows.distinctBy { System.identityHashCode(it) }
    val rect = Rect()
    distinct.forEach { row ->
        if (row.getGlobalVisibleRect(rect) && rect.contains(x, y)) return row
    }
    return distinct
        .filter { it.getGlobalVisibleRect(rect) && y in (rect.top - dp(it, 24))..(rect.bottom + dp(it, 24)) }
        .minByOrNull {
            it.getGlobalVisibleRect(rect)
            val cx = rect.centerX()
            abs(cx - x)
        }
}


internal fun InstagramHooks.findKeepUnsentRowNearViewCenter(view: View): View? {
    val rect = Rect()
    if (!view.getGlobalVisibleRect(rect)) return null
    val root = view.rootView ?: currentActivity?.window?.decorView ?: return null
    return findKeepUnsentRowAtScreenPoint(root, rect.centerX().toFloat(), rect.centerY().toFloat())
}


internal fun InstagramHooks.decorateKeepUnsentTextRows(texts: Collection<String>, deletedAt: Long) {
    val normalized = texts.mapNotNull(::normalizeKeepUnsentMessageText).distinct()
    if (normalized.isEmpty()) {
        logKeepUnsentDebug("decorate-text skipped: no normalized texts raw=${formatKeepUnsentTexts(texts)}")
        return
    }
    val broadNormalized = normalized.filter(::isPersistableKeepUnsentDeletedText)
    if (broadNormalized.isEmpty()) {
        logKeepUnsentDebug("decorate-text skipped broad scan for ambiguous short text=${formatKeepUnsentTexts(normalized)}")
        return
    }
    val views = ArrayList<View>()
    synchronized(keepUnsentVisibleRowsByText) {
        broadNormalized.forEach { text ->
            val rows = keepUnsentVisibleRowsByText[text] ?: return@forEach
            rows.removeAll { it.get()?.parent == null }
            rows.lastOrNull()?.get()?.let { views += it }
        }
    }
    logKeepUnsentDebug("decorate-text mapMatches=${views.size} wanted=${formatKeepUnsentTexts(broadNormalized)}")
    if (views.isEmpty()) {
        val scanned = findVisibleKeepUnsentTextRows(broadNormalized)
        logKeepUnsentDebug("decorate-text scanMatches=${scanned.size} wanted=${formatKeepUnsentTexts(broadNormalized)}")
        views += scanned
    }
    if (views.isEmpty()) {
        logKeepUnsentDebug("decorate-text skipped: no exact visible row for ${formatKeepUnsentTexts(broadNormalized)}")
        return
    }
    views.distinctBy { System.identityHashCode(it) }.forEach {
        logKeepUnsentDebug("decorate-text applying rowText=${formatKeepUnsentText(keepUnsentRowMessageText(it))} root=${describeViewBrief(it)}")
        applyKeepUnsentDeletedMarker(it, deletedAt)
    }
}


internal fun InstagramHooks.scheduleKeepUnsentTextDecorationRetries(texts: Collection<String>, deletedAt: Long) {
    val normalized = texts.mapNotNull(::normalizeKeepUnsentMessageText).distinct()
    if (normalized.isEmpty() || deletedAt <= 0L) return
    listOf(120L, 350L, 900L, 1_600L).forEach { delay ->
        mainHandler.postDelayed({
            if (state.keepUnsentMessages) decorateKeepUnsentTextRows(normalized, deletedAt)
        }, delay)
    }
}


internal fun InstagramHooks.findVisibleKeepUnsentTextRows(texts: Collection<String>): List<View> {
    val root = currentActivity?.window?.decorView ?: return emptyList()
    val wanted = texts.toSet()
    val out = ArrayList<View>()
    val scanRoot = dmMessageListViewRef?.get()?.takeIf { it.isShown && isDirectMessageListView(it) } ?: root
    findVisibleKeepUnsentTextRows(scanRoot, wanted, out, intArrayOf(650))
    return out.distinctBy { System.identityHashCode(it) }.takeLast(2)
}


internal fun InstagramHooks.shouldApplyKeepUnsentTextOnlyMarker(rowRoot: View, text: String): Boolean {
    val now = System.currentTimeMillis()
    val recent = synchronized(keepUnsentRecentTextByRow) {
        keepUnsentRecentTextByRow[rowRoot]?.takeIf { it.text == text && now - it.atMs in 0L..KEEP_UNSENT_RECENT_TEXT_TTL_MS }
    }
    if (recent == null) {
        logKeepUnsentDebug("text-only marker skipped: row not recently bound text=${formatKeepUnsentText(text)} row=${describeViewBrief(rowRoot)}")
        return false
    }
    val visibleMatches = countVisibleKeepUnsentRowsWithText(text, 2)
    if (visibleMatches > 1) {
        logKeepUnsentDebug("text-only marker skipped: duplicate visible rows=$visibleMatches text=${formatKeepUnsentText(text)}")
        return false
    }
    return true
}


internal fun InstagramHooks.countVisibleKeepUnsentRowsWithText(text: String, limit: Int): Int {
    val root = currentActivity?.window?.decorView ?: return 0
    val scanRoot = dmMessageListViewRef?.get()?.takeIf { it.isShown && isDirectMessageListView(it) } ?: root
    val seen = Collections.newSetFromMap(IdentityHashMap<View, Boolean>())
    fun visit(view: View?, budget: IntArray): Int {
        if (view == null || budget[0]-- <= 0 || !view.isShown) return 0
        var count = 0
        if (view is TextView && isKeepUnsentMessageTextCandidate(view) && normalizeKeepUnsentMessageText(view.text) == text) {
            val row = nearestKeepUnsentRowRoot(view) ?: view
            if (seen.add(row)) count++
            if (count >= limit) return count
        }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                count += visit(view.getChildAt(i), budget)
                if (count >= limit) return count
            }
        }
        return count
    }
    return visit(scanRoot, intArrayOf(650))
}


internal fun InstagramHooks.findVisibleKeepUnsentTextRows(view: View?, texts: Set<String>, out: MutableList<View>, budget: IntArray) {
    if (view == null || budget[0]-- <= 0 || !view.isShown) return
    if (view is TextView && isKeepUnsentMessageTextCandidate(view)) {
        val text = normalizeKeepUnsentMessageText(view.text)
        if (text != null && text in texts) {
            nearestKeepUnsentRowRoot(view)?.let { out += it }
            logKeepUnsentDebug("visible-scan exact text=${formatKeepUnsentText(text)} view=${describeViewBrief(view)}")
        } else if (text != null) {
            logKeepUnsentDebug("visible-scan candidate text=${formatKeepUnsentText(text)} wanted=${formatKeepUnsentTexts(texts)}")
        }
    }
    if (view is ViewGroup) {
        for (i in 0 until view.childCount) {
            findVisibleKeepUnsentTextRows(view.getChildAt(i), texts, out, budget)
            if (budget[0] <= 0) return
        }
    }
}


internal fun InstagramHooks.collectVisibleKeepUnsentTextRowRoots(view: View?, out: MutableList<View>, budget: IntArray) {
    if (view == null || budget[0]-- <= 0 || !view.isShown) return
    if (view is TextView && isKeepUnsentMessageTextCandidate(view)) {
        nearestKeepUnsentRowRoot(view)?.let { out += it }
    }
    if (view is ViewGroup) {
        for (i in 0 until view.childCount) {
            collectVisibleKeepUnsentTextRowRoots(view.getChildAt(i), out, budget)
            if (budget[0] <= 0) return
        }
    }
}


internal fun InstagramHooks.isKeepUnsentDirectTextView(view: TextView): Boolean {
    if (resourceEntryName(view) == "direct_text_message_text_view") return true
    val text = normalizeKeepUnsentMessageText(view.text) ?: return false
    if (!isPersistableKeepUnsentDeletedText(text) || isDmMessageActionMenuOrChromeText(text)) return false
    if (hasKeepUnsentVisualMessageAncestor(view)) return false
    val rowRoot = nearestKeepUnsentRowRoot(view) ?: return false
    val descriptor = monetViewDescriptor(rowRoot).lowercase(Locale.US)
    return descriptor.contains("message") || descriptor.contains("direct")
}


internal fun InstagramHooks.findNewestVisibleIncomingKeepUnsentRow(): View? {
    val root = currentActivity?.window?.decorView ?: return null
    val rows = ArrayList<View>()
    val scanRoot = dmMessageListViewRef?.get()?.takeIf { it.isShown && isDirectMessageListView(it) } ?: root
    collectVisibleIncomingKeepUnsentRows(scanRoot, rows, intArrayOf(650))
    return rows.distinctBy { System.identityHashCode(it) }.lastOrNull()
}


internal fun InstagramHooks.rememberKeepUnsentTemporalDeleteCandidate(deletedAt: Long) {
    val baseline = snapshotVisibleIncomingKeepUnsentTextCounts()
    synchronized(keepUnsentPendingTemporalDeletes) {
        keepUnsentPendingTemporalDeletes += KeepUnsentPendingDelete(deletedAt, baseline, System.currentTimeMillis())
        while (keepUnsentPendingTemporalDeletes.size > 4) keepUnsentPendingTemporalDeletes.removeAt(0)
    }
    logKeepUnsentDebug("temporal-delete baseline=${baseline.entries.joinToString(",") { "${formatKeepUnsentText(it.key)}:${it.value}" }}")
}


internal fun InstagramHooks.snapshotVisibleIncomingKeepUnsentTextCounts(): Map<String, Int> {
    val root = currentActivity?.window?.decorView ?: return emptyMap()
    val rows = ArrayList<View>()
    val scanRoot = dmMessageListViewRef?.get()?.takeIf { it.isShown && isDirectMessageListView(it) } ?: root
    collectVisibleIncomingKeepUnsentRows(scanRoot, rows, intArrayOf(650))
    val counts = LinkedHashMap<String, Int>()
    rows.forEach { row ->
        val text = keepUnsentRowMessageText(row) ?: return@forEach
        counts[text] = (counts[text] ?: 0) + 1
    }
    return counts
}


internal fun InstagramHooks.resolveKeepUnsentTemporalDeleteCandidates() {
    val pending = synchronized(keepUnsentPendingTemporalDeletes) { keepUnsentPendingTemporalDeletes.toList() }
    if (pending.isEmpty()) return
    val root = currentActivity?.window?.decorView ?: return
    val rows = ArrayList<View>()
    val scanRoot = dmMessageListViewRef?.get()?.takeIf { it.isShown && isDirectMessageListView(it) } ?: root
    collectVisibleIncomingKeepUnsentRows(scanRoot, rows, intArrayOf(650))
    val rowsByText = LinkedHashMap<String, MutableList<View>>()
    rows.distinctBy { System.identityHashCode(it) }.forEach { row ->
        val text = keepUnsentRowMessageText(row) ?: return@forEach
        rowsByText.getOrPut(text) { mutableListOf() } += row
    }
    val now = System.currentTimeMillis()
    val resolved = ArrayList<KeepUnsentPendingDelete>()
    pending.forEach { event ->
        var chosen: View? = null
        var chosenText: String? = null
        rowsByText.forEach { (text, textRows) ->
            val extra = textRows.size - (event.baselineCounts[text] ?: 0)
            if (extra > 0) {
                chosen = textRows.takeLast(extra).lastOrNull()
                chosenText = text
            }
        }
        if (chosen != null) {
            logKeepUnsentDebug(
                "temporal-delete applying text=${formatKeepUnsentText(chosenText)} root=${describeViewBrief(chosen)}"
            )
            chosenText?.let { text ->
                rememberKeepUnsentDeletedTexts(listOf(text), event.deletedAt)
            }
            applyKeepUnsentDeletedMarker(chosen, event.deletedAt)
            resolved += event
        } else if (now - event.createdAt > 5_000L) {
            logKeepUnsentDebug("temporal-delete expired rows=${rowsByText.mapValues { it.value.size }}")
            resolved += event
        }
    }
    if (resolved.isNotEmpty()) {
        synchronized(keepUnsentPendingTemporalDeletes) {
            keepUnsentPendingTemporalDeletes.removeAll(resolved.toSet())
        }
    }
}


internal fun InstagramHooks.collectVisibleIncomingKeepUnsentRows(view: View?, out: MutableList<View>, budget: IntArray) {
    if (view == null || budget[0]-- <= 0 || !view.isShown) return
    if (view is TextView && resourceEntryName(view) == "direct_text_message_text_view") {
        val rowRoot = nearestKeepUnsentRowRoot(view)
        val text = normalizeKeepUnsentMessageText(view.text)
        if (rowRoot != null && text != null && findViewByResourceName(rowRoot, "sender_avatar") != null) {
            out += rowRoot
        }
    }
    if (view is ViewGroup) {
        for (i in 0 until view.childCount) {
            collectVisibleIncomingKeepUnsentRows(view.getChildAt(i), out, budget)
            if (budget[0] <= 0) return
        }
    }
}


internal fun InstagramHooks.keepUnsentDeletedTextAt(rowRoot: View, rowIds: Set<String> = emptySet()): Long {
    val text = keepUnsentRowMessageText(rowRoot) ?: return 0L
    val deletedAt = synchronized(keepUnsentDeletedTexts) { keepUnsentDeletedTexts[text] ?: 0L }
    if (deletedAt <= 0L) return 0L
    if (rowIds.isNotEmpty() && keepUnsentDeletedAt(rowIds) <= 0L) {
        logKeepUnsentDebug(
            "row-text match ignored because ids do not match deleted ids text=${formatKeepUnsentText(text)} ids=${formatKeepUnsentIds(rowIds)} root=${describeViewBrief(rowRoot)}"
        )
        return 0L
    }
    if (rowIds.isEmpty() && !shouldApplyKeepUnsentTextOnlyMarker(rowRoot, text)) return 0L
    logKeepUnsentDebug("row-text matched deleted text=${formatKeepUnsentText(text)} root=${describeViewBrief(rowRoot)}")
    return deletedAt
}


internal fun InstagramHooks.applyKeepUnsentDeletedMarkerFromSignals(rowRoot: View, rowIds: Set<String>): Long {
    val textDeletedAt = keepUnsentDeletedTextAt(rowRoot, rowIds)
    val idDeletedAt = if (rowIds.isEmpty()) 0L else keepUnsentDeletedAt(rowIds)
    val deletedAt = maxOf(textDeletedAt, idDeletedAt)
    logKeepUnsentDebug(
        "apply-signal row=${describeViewBrief(rowRoot)} ids=${formatKeepUnsentIds(rowIds)} " +
            "textDeletedAt=$textDeletedAt idDeletedAt=$idDeletedAt chosen=$deletedAt rowText=${formatKeepUnsentText(keepUnsentRowMessageText(rowRoot))}"
    )
    if (deletedAt > 0L) {
        applyKeepUnsentDeletedMarker(rowRoot, deletedAt)
    } else if (findKeepUnsentMarkerView(rowRoot) != null ||
        ((findViewByResourceName(rowRoot, "direct_text_message_text_view") as? TextView)
            ?.text
            ?.toString()
            ?.contains(KEEP_UNSENT_MARKER_TEXT) == true)
    ) {
        applyKeepUnsentDeletedMarker(rowRoot, 0L)
    }
    return deletedAt
}


internal fun InstagramHooks.keepUnsentRowMessageText(rowRoot: View): String? {
    val textView = findKeepUnsentDirectTextView(rowRoot) ?: return null
    return normalizeKeepUnsentMessageText(textView.text)
}


internal fun InstagramHooks.hasKeepUnsentDirectTextRow(rowRoot: View?): Boolean {
    return rowRoot != null && findKeepUnsentDirectTextView(rowRoot) != null
}


internal fun InstagramHooks.findKeepUnsentDirectTextView(rowRoot: View): TextView? {
    if (rowRoot is TextView && resourceEntryName(rowRoot) == "direct_text_message_text_view") return rowRoot
    (findViewByResourceName(rowRoot, "direct_text_message_text_view") as? TextView)?.let { return it }
    return findLikelyKeepUnsentTextBubble(rowRoot, intArrayOf(120))
}


internal fun InstagramHooks.findLikelyKeepUnsentTextBubble(view: View?, budget: IntArray): TextView? {
    if (view == null || budget[0]-- <= 0 || !view.isShown) return null
    if (view is TextView && isKeepUnsentMessageTextCandidate(view)) return view
    if (view is ViewGroup) {
        for (i in 0 until view.childCount) {
            findLikelyKeepUnsentTextBubble(view.getChildAt(i), budget)?.let { return it }
            if (budget[0] <= 0) return null
        }
    }
    return null
}


internal fun InstagramHooks.isKeepUnsentMessageTextCandidate(view: View): Boolean {
    if (view !is TextView) return false
    val text = normalizeKeepUnsentMessageText(view.text) ?: return false
    if (!isPersistableKeepUnsentDeletedText(text)) return false
    if (hasKeepUnsentVisualMessageAncestor(view)) return false
    if (isInsideDmMessageActionsOverlay(view)) return false
    return isKeepUnsentDirectTextView(view) ||
        hasKeepUnsentMessageListAncestor(view)
}


internal fun InstagramHooks.hasKeepUnsentVisualMessageAncestor(view: View): Boolean {
    var current: View? = view
    repeat(8) {
        val node = current ?: return false
        val name = resourceEntryName(node).orEmpty().lowercase(Locale.US)
        val desc = node.contentDescription?.toString().orEmpty().lowercase(Locale.US)
        if (name.contains("visual") ||
            name.contains("xma") ||
            name.contains("caption") ||
            name.contains("clips") ||
            name.contains("reel") ||
            name.contains("voice_message") ||
            name.contains("media_container") ||
            name.contains("message_content_visual") ||
            desc.startsWith("view photo") ||
            desc.startsWith("view video") ||
            desc.contains("voice message")
        ) {
            return true
        }
        current = node.parent as? View
    }
    return false
}


internal fun InstagramHooks.hasKeepUnsentMessageListAncestor(view: View): Boolean {
    var current: View? = view
    repeat(10) {
        val node = current ?: return false
        if (isDirectMessageListView(node)) return true
        val name = resourceEntryName(node).orEmpty().lowercase(Locale.US)
        val cls = node.javaClass.name.lowercase(Locale.US)
        if (name == "message_list" ||
            name == "message_content" ||
            name == "message_content_horizontal_linear_layout" ||
            name == "direct_text_message_text_view" ||
            cls.contains("directthreadmessagerecyclerview")
        ) {
            return true
        }
        current = node.parent as? View
    }
    return false
}


internal fun InstagramHooks.decorateKeepUnsentBoundRows(ids: Collection<String>) {
    val lookupIds = extractDeletedMessageIds(ids).filterNot { keepUnsentAmbiguousBoundIds.contains(it) }.toList()
    if (lookupIds.isEmpty()) {
        logKeepUnsentDebug("decorate-id skipped: no lookup ids raw=${formatKeepUnsentIds(ids)}")
        return
    }
    val views = ArrayList<View>()
    val seenViews = Collections.newSetFromMap(IdentityHashMap<View, Boolean>())
    val stale = ArrayList<String>()
    var usedCompatibleId = false
    synchronized(keepUnsentBoundRows) {
        lookupIds.forEach { id ->
            val view = keepUnsentBoundRows[id]?.get()
            if (view == null) {
                stale += id
                logKeepUnsentDebug("decorate-id no-bound-row id=${formatKeepUnsentId(id)}")
            } else if (seenViews.add(view)) {
                logKeepUnsentDebug("decorate-id exact id=${formatKeepUnsentId(id)} rowText=${formatKeepUnsentText(keepUnsentRowMessageText(view))}")
                views += view
            }
        }
        keepUnsentBoundRows.forEach { (boundId, ref) ->
            val view = ref.get()
            if (view == null) {
                stale += boundId
            } else if (!lookupIds.contains(boundId) && lookupIds.any { idsLikelyMatch(boundId, it) } && seenViews.add(view)) {
                logKeepUnsentDebug("decorate-id compatible bound=${formatKeepUnsentId(boundId)} lookup=${formatKeepUnsentIds(lookupIds)} rowText=${formatKeepUnsentText(keepUnsentRowMessageText(view))}")
                views += view
                usedCompatibleId = true
            }
        }
        stale.forEach { keepUnsentBoundRows.remove(it) }
    }
    if (usedCompatibleId) logKeepUnsentFuzzyMatchOnce()
    if (views.isEmpty() && !keepUnsentMissedDecorationSeen) {
        keepUnsentMissedDecorationSeen = true
        logInfo("Keep-unsent marker had deleted ids but no bound Direct row match yet")
    }
    val deletedAt = lookupIds.firstNotNullOfOrNull { id -> synchronized(keepUnsentDeletedIds) { keepUnsentDeletedIds[id] } } ?: System.currentTimeMillis()
    views.forEach { applyKeepUnsentDeletedMarker(it, deletedAt) }
}


internal fun InstagramHooks.findViewHolderRootForKeepUnsent(holder: Any?): View? {
    if (holder is View) return holder
    if (holder == null) return null
    
    val holderClass = holder.javaClass
    if (keepUnsentViewHolderFieldCache.containsKey(holderClass)) {
        val field = keepUnsentViewHolderFieldCache[holderClass] ?: return null
        return runCatching { 
            field.isAccessible = true
            field.get(holder) as? View 
        }.getOrNull()
    }

    runCatching {
        var cls: Class<*>? = holderClass
        while (cls != null && cls != Any::class.java) {
            if (cls.name.endsWith("RecyclerView\$ViewHolder") || cls.simpleName == "ViewHolder") {
                val field = cls.getDeclaredField("itemView")
                field.isAccessible = true
                keepUnsentViewHolderFieldCache[holderClass] = field
                return field.get(holder) as? View
            }
            cls = cls.superclass
        }
    }

    findFieldDeep(holderClass, "A0I")?.let { field ->
        runCatching {
            field.isAccessible = true
            val view = field.get(holder) as? View
            if (view != null) {
                keepUnsentViewHolderFieldCache[holderClass] = field
                return view
            }
        }
    }

    var cls: Class<*>? = holderClass
    var depth = 0
    while (cls != null && cls != Any::class.java && depth++ < 5) {
        cls.declaredFields.forEach { field ->
            if (!View::class.java.isAssignableFrom(field.type)) return@forEach
            runCatching {
                field.isAccessible = true
                val view = field.get(holder) as? View
                if (view != null) {
                    keepUnsentViewHolderFieldCache[holderClass] = field
                    return view
                }
            }
        }
        cls = cls.superclass
    }
    keepUnsentViewHolderFieldCache[holderClass] = null
    return null
}


internal fun InstagramHooks.findFieldDeep(start: Class<*>?, name: String): Field? {
    var cls = start
    var depth = 0
    while (cls != null && cls != Any::class.java && depth++ < 8) {
        runCatching { return cls.getDeclaredField(name) }
        cls = cls.superclass
    }
    return null
}


internal fun InstagramHooks.invokeNoArgDeep(target: Any?, methodName: String): Any? {
    if (target == null) return null
    var cls: Class<*>? = target.javaClass
    var depth = 0
    while (cls != null && cls != Any::class.java && depth++ < 6) {
        cls.declaredMethods.forEach { method ->
            if (method.name == methodName && method.parameterTypes.isEmpty()) {
                return runCatching {
                    method.isAccessible = true
                    method.invoke(target)
                }.getOrNull()
            }
        }
        cls = cls.superclass
    }
    return null
}


internal fun InstagramHooks.invokeStringLikeNoArg(target: Any?, methodName: String): String? = invokeNoArgDeep(target, methodName)?.toString()


internal fun InstagramHooks.applyKeepUnsentDeletedMarkerToTextView(textView: TextView, deletedAt: Long, source: String): Boolean {
    if (deletedAt <= 0L) return false
    val current = cleanMessageDeletedLines(textView.text)
    if (current.isBlank()) return false
    val normalized = normalizeKeepUnsentMessageText(current) ?: return false
    if (!isPersistableKeepUnsentDeletedText(normalized)) return false
    val started = SystemClock.uptimeMillis()
    val applied = decorateKeepUnsentTextView(textView, keepUnsentMarkerText(deletedAt), deletedAt, source)
    if (applied) {
        logKeepUnsentDebug(
            "instant-text-marker source=$source elapsed=${SystemClock.uptimeMillis() - started}ms text=${formatKeepUnsentText(normalized)}"
        )
    }
    return applied
}


internal fun InstagramHooks.applyKeepUnsentDeletedMarker(rowRoot: View, deletedAt: Long) {
    val started = SystemClock.uptimeMillis()
    val rowTextBefore = keepUnsentRowMessageText(rowRoot)
    logKeepUnsentDebug("apply marker requested deletedAt=$deletedAt row=${describeViewBrief(rowRoot)} rowText=${formatKeepUnsentText(rowTextBefore)}")
    if (deletedAt > 0L) {
        rowTextBefore?.let { text ->
            rememberKeepUnsentDeletedTexts(listOf(text), deletedAt)
            persistKeepUnsentDeletedTextOnce(rowRoot.context, text, deletedAt)
        }
    }
    if (Looper.myLooper() == Looper.getMainLooper()) {
        applyKeepUnsentDeletedMarkerNow(rowRoot, deletedAt, started)
    } else {
        rowRoot.post {
            applyKeepUnsentDeletedMarkerNow(rowRoot, deletedAt, started)
        }
    }
}


internal fun InstagramHooks.applyKeepUnsentDeletedMarkerNow(rowRoot: View, deletedAt: Long, started: Long): Boolean {
    return runCatching {
        removeKeepUnsentDeletedMarkers(rowRoot)
        restoreKeepUnsentMarkedText(rowRoot)
        if (deletedAt <= 0L) return@runCatching true
        keepUnsentRowMessageText(rowRoot)?.let { text ->
            rememberKeepUnsentDeletedTexts(listOf(text), deletedAt)
            persistKeepUnsentDeletedTextOnce(rowRoot.context, text, deletedAt)
        }
        if ((findKeepUnsentDirectTextView(rowRoot))?.let { applyKeepUnsentDeletedMarkerToTextView(it, deletedAt, "row-signal") } == true) {
            logKeepUnsentDebug("marker applied inline immediate row=${describeViewBrief(rowRoot)} elapsed=${SystemClock.uptimeMillis() - started}ms")
            return@runCatching true
        }
        val markerText = keepUnsentMarkerText(deletedAt)
        val content = findKeepUnsentMessageContentView(rowRoot)
        val parent = findKeepUnsentMarkerParent(content ?: rowRoot, rowRoot) ?: return@runCatching false
        removeKeepUnsentDeletedMarkers(parent)
        val marker = TextView(parent.context).apply {
            tag = KEEP_UNSENT_MARKER_TAG
            text = markerText
            setTextColor(Color.rgb(160, 166, 173))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setIncludeFontPadding(false)
            setSingleLine(true)
            gravity = Gravity.START
            alpha = 0.95f
        }
        parent.addView(marker, createKeepUnsentMarkerLayoutParams(parent))
        logKeepUnsentDebug("marker applied child view parent=${describeViewBrief(parent)} row=${describeViewBrief(rowRoot)} elapsed=${SystemClock.uptimeMillis() - started}ms")
        if (!keepUnsentMarkerAppliedSeen) {
            keepUnsentMarkerAppliedSeen = true
            logInfo("Applied keep-unsent Message Deleted indicator")
        }
        true
    }.onFailure { logError("Keep-unsent marker decoration failed", it) }.getOrDefault(false)
}


internal fun InstagramHooks.decorateKeepUnsentTextMessage(rowRoot: View, markerText: String, deletedAt: Long): Boolean {
    val textView = findKeepUnsentDirectTextView(rowRoot) ?: return false
    return decorateKeepUnsentTextView(textView, markerText, deletedAt, "row")
}


internal fun InstagramHooks.decorateKeepUnsentTextView(textView: TextView, markerText: String, deletedAt: Long, source: String): Boolean {
    val current = cleanMessageDeletedLines(textView.text)
    if (current.isBlank()) return false
    val normalizedCurrent = normalizeKeepUnsentMessageText(current)
    val original = synchronized(keepUnsentMarkedTextOriginals) {
        val stored = keepUnsentMarkedTextOriginals[textView]?.let(::cleanMessageDeletedLines)
        val storedMatchesCurrent = stored?.let { value ->
            val normalizedStored = normalizeKeepUnsentMessageText(value)
            normalizedStored == null || normalizedCurrent == null || normalizedStored == normalizedCurrent
        } ?: false
        val base = if (storedMatchesCurrent) stored ?: current else current
        keepUnsentMarkedTextOriginals[textView] = base
        base
    }
    val normalizedOriginal = normalizeKeepUnsentMessageText(original)
    if (normalizedOriginal != null) {
        rememberKeepUnsentDeletedTexts(listOf(normalizedOriginal), deletedAt)
        persistKeepUnsentDeletedTextOnce(textView.context, normalizedOriginal, deletedAt)
    } else {
        logInfo("Keep-unsent inline marker skipped non-persistable base text=${formatKeepUnsentText(original)}")
    }
    val markerPrefix = "\n"
    val text = SpannableString(original + markerPrefix + markerText)
    val start = original.length + markerPrefix.length
    text.setSpan(ForegroundColorSpan(Color.rgb(160, 166, 173)), start, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    text.setSpan(RelativeSizeSpan(0.78f), start, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    allowKeepUnsentMarkerMultiline(textView)
    textView.text = text
    normalizeKeepUnsentMessageText(text)?.let { renderedText ->
        rememberKeepUnsentDeletedTexts(listOf(renderedText), deletedAt)
        persistKeepUnsentDeletedTextOnce(textView.context, renderedText, deletedAt)
    } ?: logInfo("Keep-unsent inline marker rendered text was not persistable text=${formatKeepUnsentText(text.toString())}")
    logKeepUnsentDebug("inline-marker source=$source marker=${formatKeepUnsentText(markerText)} base=${formatKeepUnsentText(original)}")
    if (!keepUnsentMarkerAppliedSeen) {
        keepUnsentMarkerAppliedSeen = true
        logInfo("Applied keep-unsent Message Deleted indicator")
    }
    return true
}


internal fun InstagramHooks.ensureKeepUnsentInlineMarkerVisible(rowRoot: View) {
    val textView = findKeepUnsentDirectTextView(rowRoot) ?: return
    if (!textView.text?.toString().orEmpty().contains(KEEP_UNSENT_MARKER_TEXT)) return
    allowKeepUnsentMarkerMultiline(textView)
}


internal fun InstagramHooks.allowKeepUnsentMarkerMultiline(textView: TextView) {
    textView.setSingleLine(false)
    textView.maxLines = Int.MAX_VALUE
    textView.minLines = 2
    textView.ellipsize = null
    textView.includeFontPadding = true
    textView.requestLayout()
    (textView.parent as? View)?.requestLayout()
}


internal fun InstagramHooks.cleanMessageDeletedLines(value: CharSequence?): String {
    val text = value?.toString()?.replace("\r\n", "\n")?.replace('\r', '\n').orEmpty()
    val lines = text.split('\n')
    if (lines.size == 1) return text
    return lines.filterNot { it.trim().startsWith(KEEP_UNSENT_MARKER_TEXT) }.joinToString("\n").trimEnd('\n')
}


internal fun InstagramHooks.keepUnsentMarkerText(deletedAt: Long): String {
    val timestamp = if (deletedAt > 0L) {
        runCatching { SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(deletedAt)) }.getOrDefault("")
    } else ""
    return if (timestamp.isBlank()) KEEP_UNSENT_MARKER_TEXT else "$KEEP_UNSENT_MARKER_TEXT | $timestamp"
}


internal fun InstagramHooks.findKeepUnsentMessageContentView(root: View): View? {
    findViewByResourceName(root, "direct_text_message_text_view")?.let { return it }
    val tagId = instagramResourceId(root.context, "message_content_view_tag")
    if (tagId != 0) findTaggedView(root, tagId)?.let { return it }
    return findViewByResourceName(root, "message_content_horizontal_linear_layout") ?: root
}


internal fun InstagramHooks.findTaggedView(view: View?, tagId: Int): View? {
    if (view == null) return null
    runCatching { if (view.getTag(tagId) != null) return view }
    if (view is ViewGroup) {
        for (i in 0 until view.childCount) {
            findTaggedView(view.getChildAt(i), tagId)?.let { return it }
        }
    }
    return null
}


internal fun InstagramHooks.findViewByResourceName(view: View?, resourceName: String): View? {
    if (view == null) return null
    if (hasInstagramResourceId(view, resourceName) || resourceEntryName(view) == resourceName) return view
    if (view is ViewGroup) {
        for (i in 0 until view.childCount) {
            findViewByResourceName(view.getChildAt(i), resourceName)?.let { return it }
        }
    }
    return null
}


internal fun InstagramHooks.describeViewBrief(view: View?): String {
    if (view == null) return "null"
    val name = resourceEntryName(view).orEmpty().ifBlank { "no-id" }
    return "${view.javaClass.name}#$name ${view.width}x${view.height}"
}


internal fun InstagramHooks.describeObjectBrief(value: Any?): String {
    if (value == null) return "null"
    if (value is View) return describeViewBrief(value)
    return "${value.javaClass.name}@${System.identityHashCode(value).toString(16)}"
}


internal fun InstagramHooks.logKeepUnsentDebug(message: String) {
    if (!state.keepUnsentMessages) return
    val important = message.startsWith("delete-event") ||
        message.startsWith("temporal-delete") ||
        message.startsWith("visible-row-scan complete")
    if (!important && !ENABLE_KEEP_UNSENT_VERBOSE_LOGS) return
    val now = SystemClock.uptimeMillis()
    val count = keepUnsentDebugLogCount
    if (count >= KEEP_UNSENT_DEBUG_HARD_LOG_LIMIT) return
    if (!important) {
        if (count >= KEEP_UNSENT_DEBUG_LOG_LIMIT) return
        if (now - keepUnsentDebugLastAtMs < KEEP_UNSENT_DEBUG_MIN_INTERVAL_MS) return
    }
    keepUnsentDebugLastAtMs = now
    keepUnsentDebugLogCount = count + 1
    logInfo("Keep-unsent debug $now $message")
}


internal fun InstagramHooks.formatKeepUnsentIds(ids: Collection<String>?): String {
    val values = ids.orEmpty().map(::formatKeepUnsentId).take(12)
    return "[${values.joinToString(",")}] size=${ids?.size ?: 0}"
}


internal fun InstagramHooks.formatKeepUnsentId(id: String?): String {
    val value = id?.trim().orEmpty()
    if (value.isBlank()) return "blank"
    return "${value.take(16)}${if (value.length > 16) "..." else ""}(len=${value.length})"
}


internal fun InstagramHooks.formatKeepUnsentTexts(texts: Collection<String>?): String {
    val values = texts.orEmpty().map(::formatKeepUnsentText).take(8)
    return "[${values.joinToString(" | ")}] size=${texts?.size ?: 0}"
}


internal fun InstagramHooks.formatKeepUnsentText(text: String?): String {
    val value = cleanMessageDeletedLines(text).replace('\n', ' ').trim()
    if (value.isBlank()) return "blank"
    val shown = value.take(80).replace("|", "\\|")
    return "\"$shown${if (value.length > 80) "..." else ""}\"(len=${value.length})"
}


internal fun InstagramHooks.findKeepUnsentMarkerParent(content: View, rowRoot: View): ViewGroup? {
    if (content is ViewGroup && content !== rowRoot) return content
    (content.parent as? ViewGroup)?.takeIf { it !== rowRoot }?.let { return it }
    var current: View? = content
    while (current != null) {
        if (current is LinearLayout && current.orientation == LinearLayout.VERTICAL) return current
        if (current === rowRoot) break
        current = current.parent as? View
    }
    if (content is ViewGroup && content !is LinearLayout) return content
    var parent = content.parent as? View
    while (parent != null) {
        if (parent is ViewGroup && !(parent is LinearLayout && parent.orientation == LinearLayout.HORIZONTAL)) return parent
        if (parent === rowRoot) break
        parent = parent.parent as? View
    }
    return rowRoot as? ViewGroup
}


internal fun InstagramHooks.createKeepUnsentMarkerLayoutParams(parent: ViewGroup): ViewGroup.LayoutParams {
    val top = dp(parent, 2)
    val horizontal = dp(parent, 4)
    val bottom = dp(parent, 1)
    return when (parent) {
        is LinearLayout -> LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = top
            marginStart = horizontal
            gravity = Gravity.START
        }
        is FrameLayout -> FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.START).apply {
            marginStart = horizontal
            bottomMargin = bottom
        }
        else -> ViewGroup.MarginLayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = top
            marginStart = horizontal
        }
    }
}


internal fun InstagramHooks.dp(view: View, value: Int): Int =
    TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), view.resources.displayMetrics).roundToInt()


internal fun InstagramHooks.removeKeepUnsentDeletedMarkers(view: View) {
    if (view !is ViewGroup) return
    for (i in view.childCount - 1 downTo 0) {
        val child = view.getChildAt(i)
        if (child.tag == KEEP_UNSENT_MARKER_TAG) view.removeViewAt(i) else removeKeepUnsentDeletedMarkers(child)
    }
}


internal fun InstagramHooks.restoreKeepUnsentMarkedText(view: View) {
    if (view is TextView) {
        val original = synchronized(keepUnsentMarkedTextOriginals) { keepUnsentMarkedTextOriginals.remove(view) }
        if (original != null) {
            view.text = cleanMessageDeletedLines(original)
        } else {
            val cleaned = cleanMessageDeletedLines(view.text)
            if (cleaned != view.text?.toString().orEmpty()) view.text = cleaned
        }
        return
    }
    if (view is ViewGroup) {
        for (i in 0 until view.childCount) restoreKeepUnsentMarkedText(view.getChildAt(i))
    }
}


internal fun InstagramHooks.ensureDevOptionsStableHooks(reason: String) {
    if (!state.isDevEnabled || devOptionsStableHooksInstalled) return
    val now = SystemClock.uptimeMillis()
    if (now - devOptionsStableHooksLastAttemptMs < 2_000L) return
    devOptionsStableHooksLastAttemptMs = now
    val hooked = installDevOptionsStableHooks(reason)
    if (hooked > 0) devOptionsStableHooksInstalled = true
}

