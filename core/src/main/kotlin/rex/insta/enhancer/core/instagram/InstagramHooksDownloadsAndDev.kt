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



internal fun InstagramHooks.installDevOptionsStableHooks(reason: String): Int {
    if (!state.isDevEnabled) return 0
    val start = System.currentTimeMillis()
    logInfo("DevOptions install start reason=$reason cacheValid=${InstagramDexKitCache.isCacheValid()}")
    var installedHooks = 0
    var cachedOrInstalled = false
    if (InstagramDexKitCache.isCacheValid()) {
        val cachedMethod = InstagramDexKitCache.loadMethod("DevOptionsMethod", appClassLoader)
        if (cachedMethod != null) {
            logInfo("DevOptions trying cached structural method: ${cachedMethod.declaringClass.name}.${cachedMethod.name}")
            if (hookBooleanMethodOnce("DevOptionsStructural", cachedMethod, true) { state.isDevEnabled }) {
                installedHooks++
                cachedOrInstalled = true
            }
        } else {
            val cachedClass = InstagramDexKitCache.loadString("DevOptionsClass")
            if (!cachedClass.isNullOrBlank()) cachedClass.let { className ->
                logInfo("DevOptions trying cached boolean class: $className")
                val cachedHooks = hookDevOptionsUserSessionBooleans(className)
                installedHooks += cachedHooks
                cachedOrInstalled = cachedOrInstalled || cachedHooks > 0
                if (!cachedOrInstalled) logInfo("DevOptions cached class had no usable hooks: $className")
            }
        }
    } else {
        logInfo("DevOptions cache invalid; using known class hooks only")
    }
    runSafe("DevOptions E2E blocker") {
        val cls = Class.forName("com.facebook.endtoend.EndToEnd", false, appClassLoader)
        cls.declaredMethods
            .filter { method ->
                (method.returnType == java.lang.Boolean.TYPE || method.returnType == java.lang.Boolean::class.java) &&
                    method.parameterTypes.isEmpty() &&
                    (method.name == "A07" ||
                        method.name.contains("enabled", ignoreCase = true) ||
                        method.name.contains("e2e", ignoreCase = true))
            }
            .forEach { method ->
                hookBooleanMethodOnce("DevOptionsE2E", method, false) { state.isDevEnabled }
            }
    }
    if (!cachedOrInstalled) {
        installDexKitStep("DevOptions Dynamic Discovery") {
            val structuralMethod = dexBridge.findDevOptionsStructuralGate()
            if (structuralMethod != null) {
                if (InstagramDexKitCache.isCacheValid()) InstagramDexKitCache.saveMethod("DevOptionsMethod", structuralMethod)
                if (hookBooleanMethodOnce("DevOptionsStructural", structuralMethod, true) { state.isDevEnabled }) {
                    installedHooks++
                    cachedOrInstalled = true
                    logInfo("Found DevOptions via structural match: ${structuralMethod.declaringClass.name}.${structuralMethod.name}")
                    return@installDexKitStep
                }
            }
            
            val ids = longArrayOf(36310834636390667L, 36310830341423371L, 36310856111227168L, 36310864701161762L)
            for (id in ids) {
                val legacyClass = dexBridge.findDevOptionsLegacyConfigId(id)
                if (legacyClass != null) {
                    if (InstagramDexKitCache.isCacheValid()) InstagramDexKitCache.saveString("DevOptionsClass", legacyClass)
                    val hooked = hookDevOptionsUserSessionBooleans(legacyClass)
                    if (hooked > 0) {
                        installedHooks += hooked
                        cachedOrInstalled = true
                        logInfo("Found DevOptions via config ID fallback in $legacyClass (id=$id)")
                        return@installDexKitStep
                    }
                }
            }
        }
    }

    if (!cachedOrInstalled && installedHooks == 0) {
        val missingKey = "DevOptionsBooleanClass_missing_v1"
        if (InstagramDexKitCache.isCacheValid() && InstagramDexKitCache.loadString(missingKey) == "1") {
            return installedHooks
        } else {
            if (InstagramDexKitCache.isCacheValid()) InstagramDexKitCache.saveString(missingKey, "1")
            InstagramDexKitCache.requestBackgroundScan(androidContext, "dev options boolean class missing")
        }
    } else if (InstagramDexKitCache.isCacheValid()) {
        InstagramDexKitCache.saveString("DevOptionsBooleanClass_missing_v1", "0")
    }
    logInfo("DevOptions install complete reason=$reason elapsed=${System.currentTimeMillis() - start}ms; booleanHooks=$installedHooks")
    return installedHooks
}


internal fun InstagramHooks.hookDevOptionsUserSessionBooleans(className: String): Int {
    if (missingDevOptionsBooleanClasses.contains(className)) return 0
    var hooked = 0
    runCatching {
        val cls = Class.forName(className, false, appClassLoader)
        cls.declaredMethods
            .filter { method ->
                (method.returnType == java.lang.Boolean.TYPE || method.returnType == java.lang.Boolean::class.java) &&
                    method.parameterTypes.size == 1 &&
                    method.parameterTypes[0].name == "com.instagram.common.session.UserSession"
            }
            .forEach { method ->
                if (hookBooleanMethodOnce("DevOptionsStable", method, true) { state.isDevEnabled }) hooked++
            }
    }.onFailure { throwable ->
        if (throwable is ClassNotFoundException) {
            missingDevOptionsBooleanClasses += className
        } else {
            logError("DevOptions class $className", throwable)
        }
    }
    return hooked
}


internal fun InstagramHooks.hookBooleanMethodOnce(name: String, method: Method, result: Boolean, enabled: () -> Boolean): Boolean {
    val signature = "${method.declaringClass.name}.${method.name}:${method.parameterTypes.size}:$result"
    if (!hookedDexMethods.add(signature)) return false
    var installed = false
    runCatching {
        method.isAccessible = true
        XposedBridge.hookMethod(
            method,
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam<*>) {
                    if (enabled()) param.result = result
                }
            }
        )
        logInfo("Boolean hook installed: $name -> $signature")
        installed = true
    }.onFailure { logError("Failed boolean hook $name $signature", it) }
    return installed
}


internal fun InstagramHooks.installSponsoredModelHooks() {
    if (!sponsoredModelHooksInstalled.compareAndSet(false, true)) return
    runSafe("Sponsored model blockers") {
        val sponsoredContentClass = findFirstClass("X.D4s", "p000X.C33719D4s")
        hookSponsoredControllerMethods(sponsoredContentClass)
        var hooked = 0
        hooked += hookClipsSponsoredMerge(sponsoredContentClass)
        hooked += hookSponsoredResponseSink(sponsoredContentClass)
        hooked += hookFeedDataSource(sponsoredContentClass)
        hooked += hookMainFeedCache(sponsoredContentClass)
        if (hookSponsoredContentInsertItemCheck()) hooked++
        logInfo("Installed sponsored model blockers=$hooked")
    }
}


internal fun InstagramHooks.hookSponsoredControllerMethods(sponsoredContentClass: Class<*>?) {
    if (InstagramDexKitCache.isCacheValid()) {
        InstagramDexKitCache.loadMethods("AdBlockerControllerMethods", appClassLoader)
            ?.takeIf { it.isNotEmpty() }
            ?.let { cached ->
                val hooked = hookSponsoredControllerTargets(cached, sponsoredContentClass)
                logInfo("Hooked cached sponsored controller methods=$hooked")
                return
            }
    }

    val targets = linkedSetOf<Method>()
    listOf(
        "SponsoredContentController.insertItem",
        "SponsoredContentController.processValidatedContent",
        "onSponsoredContentDelivered",
        "onInjectionRuleStatusUpdated"
    ).forEach { marker ->
        dexBridge.findMethodsUsingStrings(marker).forEach { method ->
            if (isSponsoredControllerCandidate(method)) targets += method
        }
    }
    if (targets.isNotEmpty()) {
        InstagramDexKitCache.saveMethods("AdBlockerControllerMethods", targets.toList())
    }
    val hooked = hookSponsoredControllerTargets(targets, sponsoredContentClass)
    if (hooked > 0) {
        logInfo("Hooked sponsored controller methods=$hooked")
    } else {
        logInfo("No sponsored controller methods found")
    }
}


internal fun InstagramHooks.hookSponsoredControllerTargets(targets: Collection<Method>, sponsoredContentClass: Class<*>?): Int {
    var hooked = 0
    targets.forEach { method ->
        val signature = "${methodKey(method)}:sponsored_controller"
        if (!hookedDexMethods.add(signature)) return@forEach
        runCatching {
            method.isAccessible = true
            XposedBridge.hookMethod(
                method,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam<*>) {
                        if (!state.isAdBlockEnabled) return
                        if (method.returnType == java.lang.Boolean.TYPE || method.returnType == java.lang.Boolean::class.java) {
                            param.result = false
                        } else {
                            val removed = stripSponsoredListArgs(param, sponsoredContentClass)
                            if (removed > 0) {
                                logInfo("Stripped sponsored controller list items=$removed from ${method.declaringClass.name}.${method.name}")
                            }
                        }
                    }
                }
            )
            hooked++
        }.onFailure { logError("Failed sponsored controller hook $signature", it) }
    }
    return hooked
}


internal fun InstagramHooks.hookSponsoredContentInsertItemCheck(): Boolean {
    val missingKey = "AdBlocker_insert_item_missing_v1"
    val hook = object : XC_MethodHook() {
        override fun beforeHookedMethod(param: MethodHookParam<*>) {
            if (state.isAdBlockEnabled) param.result = false
        }
    }

    if (InstagramDexKitCache.isCacheValid()) {
        InstagramDexKitCache.loadMethod("AdBlocker", appClassLoader)?.let { method ->
            val signature = "${methodKey(method)}:adblocker_cached"
            if (!hookedDexMethods.add(signature)) return false
            return runCatching {
                XposedBridge.hookMethod(method, hook)
                logInfo("Hooked cached SponsoredContentController.insertItem: ${method.declaringClass.name}.${method.name}")
                true
            }.getOrElse {
                logError("Failed cached SponsoredContentController hook $signature", it)
                false
            }
        }
    }

    if (InstagramDexKitCache.isCacheValid() && InstagramDexKitCache.loadString(missingKey) == "1") {
        logInfo("SponsoredContentController.insertItem discovery skipped; cached missing")
        return false
    }

    dexBridge.findMethodsUsingStrings("SponsoredContentController.insertItem")
        .firstOrNull { method -> method.returnType == java.lang.Boolean.TYPE || method.returnType == java.lang.Boolean::class.java }
        ?.let { method ->
            val signature = "${methodKey(method)}:adblocker_insert_item"
            if (!hookedDexMethods.add(signature)) return false
            return runCatching {
                method.isAccessible = true
                InstagramDexKitCache.saveMethod("AdBlocker", method)
                if (InstagramDexKitCache.isCacheValid()) InstagramDexKitCache.saveString(missingKey, "0")
                XposedBridge.hookMethod(method, hook)
                logInfo("Hooked SponsoredContentController.insertItem: ${method.declaringClass.name}.${method.name}")
                true
            }.getOrElse {
                logError("Failed SponsoredContentController.insertItem hook $signature", it)
                false
            }
        }
    if (InstagramDexKitCache.isCacheValid()) InstagramDexKitCache.saveString(missingKey, "1")
    logInfo("No valid SponsoredContentController.insertItem method hooked")
    return false
}


internal fun InstagramHooks.isSponsoredControllerCandidate(method: Method): Boolean {
    if (method.returnType == java.lang.Boolean.TYPE || method.returnType == java.lang.Boolean::class.java) return true
    return method.parameterTypes.any { List::class.java.isAssignableFrom(it) }
}


internal fun InstagramHooks.stripSponsoredListArgs(param: XC_MethodHook.MethodHookParam<*>, sponsoredContentClass: Class<*>?): Int {
    var removed = 0
    param.args?.indices?.forEach { index ->
        val arg = param.args[index]
        if (arg is List<*> && arg.isNotEmpty()) {
            val kept = ArrayList<Any?>(arg.size)
            var removedFromArg = 0
            arg.forEach { item ->
                if (isAdPayload(item, sponsoredContentClass)) removedFromArg++ else kept += item
            }
            if (removedFromArg > 0) {
                param.args[index] = kept
                removed += removedFromArg
            }
        }
    }
    return removed
}


internal fun InstagramHooks.hookClipsSponsoredMerge(sponsoredContentClass: Class<*>?): Int {
    val mergeClass = findFirstClass("X.4Xr", "p000X.AbstractC115434Xr") ?: return 0
    var hooked = 0
    mergeClass.declaredMethods.forEach { method ->
        val params = method.parameterTypes
        if (!Modifier.isStatic(method.modifiers) || params.size != 5 ||
            !List::class.java.isAssignableFrom(params[1]) ||
            !List::class.java.isAssignableFrom(params[2])
        ) return@forEach
        if (hookAdMethodOnce("clips merge", method) { param ->
                sanitizeAdListArg(param, 1, sponsoredContentClass) + sanitizeAdListArg(param, 2, sponsoredContentClass)
            }
        ) hooked++
    }
    return hooked
}


internal fun InstagramHooks.hookSponsoredResponseSink(sponsoredContentClass: Class<*>?): Int {
    val responseClass = findFirstClass("X.4Xv", "p000X.C115474Xv") ?: return 0
    var hooked = 0
    responseClass.declaredMethods.forEach { method ->
        val params = method.parameterTypes
        if (Modifier.isStatic(method.modifiers) || method.returnType != Void.TYPE || params.size != 5 ||
            params[2] != String::class.java || !List::class.java.isAssignableFrom(params[3]) ||
            params[4] != java.lang.Boolean.TYPE
        ) return@forEach
        if (hookAdMethodOnce("sponsored response", method) { param -> sanitizeAdListArg(param, 3, sponsoredContentClass) }) hooked++
    }
    return hooked
}


internal fun InstagramHooks.hookFeedDataSource(sponsoredContentClass: Class<*>?): Int {
    val dataSourceClass = findFirstClass("X.BXf", "p000X.AbstractC29367BXf") ?: return 0
    var hooked = 0
    dataSourceClass.declaredMethods.forEach { method ->
        val params = method.parameterTypes
        if (method.returnType != Void.TYPE) return@forEach
        when {
            Modifier.isStatic(method.modifiers) && method.name == "A03" && params.size == 5 && params[0] == dataSourceClass -> {
                if (hookAdMethodOnce("feed datasource single", method) { param ->
                        if (isAdPayload(param.args.getOrNull(2), sponsoredContentClass)) {
                            param.result = null
                            1
                        } else 0
                    }
                ) hooked++
            }
            Modifier.isStatic(method.modifiers) && method.name == "A04" && params.size == 2 &&
                params[0] == dataSourceClass && List::class.java.isAssignableFrom(params[1]) -> {
                if (hookAdMethodOnce("feed datasource snapshot", method) { param -> sanitizeAdListArg(param, 1, sponsoredContentClass) }) hooked++
            }
            !Modifier.isStatic(method.modifiers) && method.name == "A0D" && params.size == 1 -> {
                if (hookAdMethodOnce("feed datasource append single", method) { param ->
                        if (isAdPayload(param.args.firstOrNull(), sponsoredContentClass)) {
                            param.result = null
                            1
                        } else 0
                    }
                ) hooked++
            }
            !Modifier.isStatic(method.modifiers) && method.name == "A0E" && params.size == 1 &&
                List::class.java.isAssignableFrom(params[0]) -> {
                if (hookAdMethodOnce("feed datasource append", method) { param -> sanitizeAdListArg(param, 0, sponsoredContentClass) }) hooked++
            }
        }
    }
    return hooked
}


internal fun InstagramHooks.hookMainFeedCache(sponsoredContentClass: Class<*>?): Int {
    val cacheClass = findFirstClass("com.instagram.mainfeed.network.MainFeedCacheDataSource") ?: return 0
    var hooked = 0
    cacheClass.declaredMethods.forEach { method ->
        val params = method.parameterTypes
        if (method.returnType != Void.TYPE || Modifier.isStatic(method.modifiers)) return@forEach
        when {
            method.name == "A0G" && params.size == 5 && params[0] == String::class.java &&
                List::class.java.isAssignableFrom(params[1]) -> {
                if (hookAdMethodOnce("main feed cache list", method) { param -> sanitizeAdListArg(param, 1, sponsoredContentClass) }) hooked++
            }
            method.name == "A0E" && params.size == 1 && isInstagramFeedItemClass(params[0].name) -> {
                if (hookAdMethodOnce("main feed cache single", method) { param ->
                        if (isAdPayload(param.args.firstOrNull(), sponsoredContentClass)) {
                            param.result = null
                            1
                        } else 0
                    }
                ) hooked++
            }
        }
    }
    return hooked
}


internal fun InstagramHooks.hookAdMethodOnce(name: String, method: Method, action: (XC_MethodHook.MethodHookParam<*>) -> Int): Boolean {
    val signature = "${methodKey(method)}:$name"
    if (!hookedDexMethods.add(signature)) return false
    return runCatching {
        method.isAccessible = true
        XposedBridge.hookMethod(
            method,
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam<*>) {
                    if (!state.isAdBlockEnabled) return
                    val removed = action(param)
                    if (removed > 0) logInfo("Stripped $removed sponsored item(s) from $name")
                }
            }
        )
        true
    }.getOrElse {
        logError("Failed ad method hook $signature", it)
        false
    }
}


internal fun InstagramHooks.sanitizeAdListArg(param: XC_MethodHook.MethodHookParam<*>, argIndex: Int, sponsoredContentClass: Class<*>?): Int {
    val args = param.args ?: return 0
    if (argIndex !in args.indices) return 0
    val collection = args[argIndex] as? Collection<*> ?: return 0
    if (collection.isEmpty()) return 0
    val kept = ArrayList<Any?>()
    var removed = 0
    collection.forEach { item ->
        if (isAdPayload(item, sponsoredContentClass)) removed++ else kept += item
    }
    if (removed > 0) args[argIndex] = kept
    return removed
}


internal fun InstagramHooks.isAdPayload(item: Any?, sponsoredContentClass: Class<*>?): Boolean {
    if (item == null) return false
    if (isSponsoredContentObject(item, sponsoredContentClass)) return true
    if (looksLikeSponsoredPayloadClass(item.javaClass.name)) return true
    if (isAdMediaObject(item)) return true
    if (isInstagramFeedItemClass(item.javaClass.name)) return isAdMediaObject(invokeNoArg(item, "A0A") ?: invokeNoArg(item, "A05"))
    if (isInstagramClipsItemClass(item.javaClass.name)) {
        if (invokeBooleanNoArg(item, "Dwa")) return true
        val media = invokeNoArg(item, "A06")
        if (isAdMediaObject(media)) return true
        return isAdMediaObject(getFieldValue(item, "A0T"))
    }
    return false
}


internal fun InstagramHooks.isSponsoredContentObject(item: Any, sponsoredContentClass: Class<*>?): Boolean {
    if (sponsoredContentClass?.isInstance(item) == true) return true
    val className = item.javaClass.name
    return className == "X.D4s" || className == "p000X.C33719D4s"
}


internal fun InstagramHooks.isAdMediaObject(item: Any?): Boolean = item != null && isInstagramObject(item) && invokeBooleanNoArg(item, "Dwa")


internal fun InstagramHooks.isInstagramFeedItemClass(className: String): Boolean =
    className == "X.02gI" || className == "p000X.C02gI" || className == "X.5hx" || className == "p000X.C146455hx"


internal fun InstagramHooks.isInstagramClipsItemClass(className: String): Boolean = className == "X.5gB" || className == "p000X.C145355gB"


internal fun InstagramHooks.isInstagramObject(item: Any): Boolean {
    val className = item.javaClass.name
    return className.startsWith("X.") || className.startsWith("p000X.") || className.startsWith("com.instagram.")
}


internal fun InstagramHooks.invokeNoArg(target: Any?, methodName: String): Any? {
    if (target == null) return null
    return runCatching {
        val method = target.javaClass.getDeclaredMethod(methodName)
        method.isAccessible = true
        method.invoke(target)
    }.getOrNull()
}


internal fun InstagramHooks.invokeBooleanNoArg(target: Any?, methodName: String): Boolean = invokeNoArg(target, methodName) as? Boolean ?: false


internal fun InstagramHooks.getFieldValue(target: Any?, fieldName: String): Any? {
    if (target == null) return null
    return runCatching {
        val field = target.javaClass.getDeclaredField(fieldName)
        field.isAccessible = true
        field.get(target)
    }.getOrNull()
}


internal fun InstagramHooks.findFirstClass(vararg names: String): Class<*>? {
    names.forEach { name ->
        runCatching { Class.forName(name, false, appClassLoader) }.getOrNull()?.let { return it }
    }
    return null
}


internal fun InstagramHooks.methodKey(method: Method): String {
    return buildString {
        append(method.declaringClass.name)
        append('#')
        append(method.name)
        append('(')
        method.parameterTypes.forEach { append(it.name).append(',') }
        append("):")
        append(method.returnType.name)
    }
}


internal fun InstagramHooks.installNotesLocationFallbackHook() {
    runSafe("Notes location known-class fallback") {
        val cls = Class.forName(
            "com.instagram.direct.inbox.notes.data.repository.GraphqlOptimisticPostOperation",
            false,
            appClassLoader
        )
        cls.declaredMethods
            .filter { it.parameterTypes.isNotEmpty() }
            .forEach { method ->
                val signature = "${method.declaringClass.name}.${method.name}:notes-fallback"
                if (!hookedDexMethods.add(signature)) return@forEach
                method.isAccessible = true
                XposedBridge.hookMethod(
                    method,
                    object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam<*>) {
                            if (hasValidNotesLocationSpoof()) applyNotesLocationSpoof(param)
                        }
                    }
                )
            }
    }
}


internal fun InstagramHooks.installInstagramMapLocationSpoofHooks() {
    if (!notesLocationSpoofHooksInstalled.compareAndSet(false, true)) return
    runSafe("Instagram map location spoof hooks") {
        XposedBridge.hookAllMethods(
            Location::class.java,
            "getLatitude",
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam<*>) {
                    notesSpoofCoordinates()?.let { param.result = it.first }
                }
            }
        )
        XposedBridge.hookAllMethods(
            Location::class.java,
            "getLongitude",
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam<*>) {
                    notesSpoofCoordinates()?.let { param.result = it.second }
                }
            }
        )
        XposedBridge.hookAllMethods(
            LocationManager::class.java,
            "getLastKnownLocation",
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam<*>) {
                    spoofLocation(param.result as? Location)?.let { param.result = it }
                }
            }
        )
        XposedBridge.hookAllMethods(
            Geocoder::class.java,
            "getFromLocation",
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam<*>) {
                    val coords = notesSpoofCoordinates() ?: return
                    if (param.args.size >= 2) {
                        param.args[0] = coords.first
                        param.args[1] = coords.second
                    }
                }
            }
        )
        hookGoogleLocationResult()
    }
}


internal fun InstagramHooks.hookGoogleLocationResult() {
    val cls = runCatching {
        Class.forName("com.google.android.gms.location.LocationResult", false, appClassLoader)
    }.getOrNull() ?: return
    XposedBridge.hookAllMethods(
        cls,
        "getLastLocation",
        object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam<*>) {
                spoofLocation(param.result as? Location)?.let { param.result = it }
            }
        }
    )
    XposedBridge.hookAllMethods(
        cls,
        "getLocations",
        object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam<*>) {
                val locations = (param.result as? List<*>)?.filterIsInstance<Location>() ?: return
                if (locations.isEmpty()) return
                val spoofed = locations.map { spoofLocation(it) ?: it }
                param.result = spoofed
            }
        }
    )
}


internal fun InstagramHooks.installNotesLocationRequestHooks() {
    val searches = listOf(
        listOf("location_note_create_info", "latitude"),
        listOf("location_note_create_info", "longitude"),
        listOf("latitude", "longitude", "note"),
        listOf("lat", "lng", "note")
    )
    searches
        .flatMap { strings -> dexBridge.findMethodsUsingStrings(*strings.toTypedArray()) }
        .distinctBy { method -> "${method.declaringClass.name}.${method.name}:${method.parameterTypes.joinToString { it.name }}" }
        .forEach { method ->
            val signature = "${method.declaringClass.name}.${method.name}:notes-location-request"
            if (!hookedDexMethods.add(signature)) return@forEach
            runCatching {
                method.isAccessible = true
                XposedBridge.hookMethod(
                    method,
                    object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam<*>) {
                            if (hasValidNotesLocationSpoof()) applyNotesLocationSpoof(param)
                        }

                        override fun afterHookedMethod(param: MethodHookParam<*>) {
                            val latitude = parsedNotesSpoofLatitude() ?: return
                            val longitude = parsedNotesSpoofLongitude() ?: return
                            if (applyNotesLocationSpoofToObject(param.result, latitude, longitude) && notesSpoofLogCount++ < 30) {
                                logInfo("Applied Notes location spoof after ${param.method}")
                            }
                        }
                    }
                )
                logInfo("DexKit hook installed: NotesLocationRequest -> $signature")
            }.onFailure { logError("Failed Notes location request hook $signature", it) }
        }
}


internal fun InstagramHooks.downloadTriggerMode(): String {
    return when (state.reelDownloadControlMode) {
        "like_long_press", "both" -> state.reelDownloadControlMode
        else -> "menu"
    }
}


internal fun InstagramHooks.shouldOfferDownloadContextMenu(): Boolean {
    return downloadTriggerMode() != "like_long_press"
}


internal fun InstagramHooks.shouldOfferDownloadLikeLongPress(): Boolean {
    return downloadTriggerMode() != "menu"
}


internal fun InstagramHooks.logDownloadControlGate(surface: String, decision: String) {
    val now = SystemClock.elapsedRealtime()
    val mode = downloadTriggerMode()
    val key = "$surface|$decision|$mode|${state.enablePostDownload}|${state.enableReelDownload}|${state.enableReelThumbnailDownload}"
    if (key == downloadControlLastLogKey && now - downloadControlLastLogAtMs < 5_000L) return
    downloadControlLastLogKey = key
    downloadControlLastLogAtMs = now
    logInfo(
        "Download control $decision surface=$surface mode=$mode " +
            "post=${state.enablePostDownload} reel=${state.enableReelDownload} " +
            "reelThumb=${state.enableReelThumbnailDownload}"
    )
}


internal fun InstagramHooks.installPostDownloadMenuHook() {
    runSafe("Post download menu hook") {
        val optionClassName = "com.instagram.feed.media.mediaoption.MediaOption\$Option"
        val optionClass = Class.forName(optionClassName, false, appClassLoader)
        val downloadOption = optionClass.enumConstants?.firstOrNull { it.toString() == "DOWNLOAD" }
            ?: optionClass.enumConstants?.firstOrNull { it.toString() == "QR_CODE" }
            ?: return@runSafe

        // IG v457 short feed menu whitelist hook (ported from HushGram DownloadVideoPatch):
        // Instagram v457 filters feed overflow rows through a static (boolean) -> List method
        // returning WHY_AM_I_SEEING_THIS / REPORT. Prepending DOWNLOAD lets IG show the Download row.
        runCatching {
            val shortMenuMethods = dexBridge.findMethodsByParamTypes("java.util.List", "boolean")
                .filter { Modifier.isStatic(it.modifiers) }
            var shortHooks = 0
            shortMenuMethods.forEach { method ->
                val sig = "${method.declaringClass.name}.${method.name}:v457_short_feed_menu"
                if (!hookedDexMethods.add(sig)) return@forEach
                method.isAccessible = true
                XposedBridge.hookMethod(
                    method,
                    object : XC_MethodHook() {
                        override fun afterHookedMethod(param: MethodHookParam<*>) {
                            if (!state.enablePostDownload || !shouldOfferDownloadContextMenu()) return
                            val list = param.result as? List<*> ?: return
                            if (list.isEmpty()) return
                            val names = list.mapNotNull { if (optionClass.isInstance(it)) it.toString() else null }
                            if (names.isEmpty()) return
                            if (!names.contains("REPORT") && !names.contains("WHY_AM_I_SEEING_THIS")) return
                            if (names.contains(downloadOption.toString())) return
                            val updated = ArrayList<Any?>(list.size + 1)
                            updated.add(downloadOption)
                            updated.addAll(list)
                            param.result = updated
                        }
                    }
                )
                shortHooks++
            }
            if (shortHooks > 0) logInfo("Installed v457 short feed menu whitelist hook(s)=$shortHooks")
        }.onFailure { logError("v457 short feed menu whitelist hook", it) }

        var addButtonMethod: Method? = null
        var creatorClass: Class<*>? = null
        var enumIndex = 0
        var optionIndex = 1
        var selfIndex = 2
        var textIndex = 3
        var listIndex = 4
        fun acceptAddButtonCandidate(method: Method, ownerClass: Class<*>? = null): Boolean {
            if (!Modifier.isStatic(method.modifiers) || method.returnType != java.lang.Void.TYPE) return false
            val methodParams = method.parameterTypes
            if (methodParams.size < 4) return false
            val foundOption = methodParams.indexOfFirst { it == optionClass }
            val foundList = methodParams.indexOfFirst { java.util.ArrayList::class.java.isAssignableFrom(it) }
            if (foundOption < 0 || foundList < 0) return false
            addButtonMethod = method.apply { isAccessible = true }
            creatorClass = ownerClass ?: method.declaringClass
            optionIndex = foundOption
            listIndex = foundList
            selfIndex = methodParams.indexOfFirst { it == creatorClass }.takeIf { it >= 0 }
                ?: 2.coerceAtMost(methodParams.lastIndex)
            textIndex = methodParams.indexOfFirst { CharSequence::class.java.isAssignableFrom(it) }.takeIf { it >= 0 }
                ?: 3.coerceAtMost(methodParams.lastIndex)
            enumIndex = methodParams.indices.firstOrNull { methodParams[it].isEnum && it != optionIndex }
                ?: 0
            InstagramDexKitCache.saveMethod("PostDownload_addButton", method)
            InstagramDexKitCache.saveString(
                "PostDownload_addButtonIdx",
                "$enumIndex,$optionIndex,$selfIndex,$textIndex,$listIndex"
            )
            return true
        }

        if (InstagramDexKitCache.isCacheValid()) {
            InstagramDexKitCache.loadMethod("PostDownload_addButton", appClassLoader)?.let { cached ->
                addButtonMethod = cached.apply { isAccessible = true }
                creatorClass = cached.declaringClass
                InstagramDexKitCache.loadString("PostDownload_addButtonIdx")
                    ?.split(',')
                    ?.takeIf { it.size == 5 }
                    ?.mapNotNull { it.toIntOrNull() }
                    ?.takeIf { it.size == 5 }
                    ?.let { indices ->
                        enumIndex = indices[0]
                        optionIndex = indices[1]
                        selfIndex = indices[2]
                        textIndex = indices[3]
                        listIndex = indices[4]
                    }
                logInfo("Loaded cached post download add-button hook ${cached.declaringClass.name}.${cached.name}")
            }
        }

        if (addButtonMethod == null) {
            val creatorClassNames = (
                dexBridge.findClassNamesUsingStrings("MediaOptionsOverflowHelper") +
                    dexBridge.findClassNamesUsingStrings("MediaOptionsOverflowMenuCreator")
                ).distinct()
            creatorClassNames.forEach { creatorClassName ->
                if (addButtonMethod != null) return@forEach
                val cls = runCatching { Class.forName(creatorClassName, false, appClassLoader) }
                    .onFailure { logError("Post download creator class $creatorClassName", it) }
                    .getOrNull()
                    ?: return@forEach
                cls.declaredMethods.firstOrNull { method -> acceptAddButtonCandidate(method, cls) }
            }
            if (addButtonMethod == null) {
                dexBridge.findMethodsByParamTypes("void", optionClassName)
                    .firstOrNull { method -> acceptAddButtonCandidate(method, method.declaringClass) }
            }
        }

        val addingDownload = ThreadLocal<Boolean>()
        val postClickHook = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam<*>) {
                if (addingDownload.get() == true) return
                val clicked = param.args?.firstOrNull { optionClass.isInstance(it) }
                    ?: param.args?.firstOrNull { it?.javaClass?.isEnum == true && it.toString().contains("DOWNLOAD") }
                    ?: return
                val clickedStr = clicked.toString()
                if (clicked != downloadOption && clickedStr != "DOWNLOAD" && clickedStr != "QR_CODE") return
                val reelClick = (state.enableReelDownload || state.enableReelThumbnailDownload) && isReelsAutoplaySurfaceActive()
                if (!state.enablePostDownload && !reelClick) return
                if (!shouldOfferDownloadContextMenu()) {
                    logDownloadControlGate(if (reelClick) "reel_classic_context_click" else "post_menu_click", "suppressed")
                    return
                }
                param.result = null
                val context = findContextInObjectGraph(param.thisObject) ?: currentActivity ?: androidContext
                val media = findMediaViaMenuCreator(param.thisObject)
                    ?: findMediaObject(param.thisObject)
                    ?: lastReelDownloadMediaRef?.get()
                if (reelClick && media != null) {
                    val ageMs = SystemClock.elapsedRealtime() - lastReelDownloadMenuBuildAtMs
                    if (ageMs in 0L..650L) {
                        logDownloadControlGate("reel_classic_context_click", "initial_tap_guard")
                        return
                    }
                    val activity = findActivity(context) ?: currentActivity
                    if (activity != null && !activity.isFinishing && !activity.isDestroyed) {
                        logDownloadControlGate("reel_classic_context_click", "accepted")
                        mainHandler.post { handleReelDownloadClick(activity, media, param.thisObject ?: media) }
                        return
                    }
                }
                if (!state.enablePostDownload) return
                val urls = media?.let { extractAllMediaDownloadUrls(context, it) }
                    .orEmpty()
                    .ifEmpty { collectCdnUrls(media ?: param.thisObject).take(1) }
                if (urls.isEmpty()) {
                    Toast.makeText(context, "No media found for post", Toast.LENGTH_SHORT).show()
                    return
                }
                val downloadContext = downloadContextFrom(media ?: param.thisObject, "post")
                val viewIdx = findCarouselIndexFromView(context, urls.size)
                val carouselIndex = if (viewIdx >= 0) viewIdx else findObjectCarouselIndex(param.thisObject, urls.size)
                mainHandler.post { showPostDownloadChoices(context, urls.distinct(), downloadContext, carouselIndex) }
            }
        }

        // Always hook MediaOptionsOverflowHelper & (MediaOption$Option) -> void click handlers
        val overflowHelperClickMethods = dexBridge.findClassNamesUsingStrings("MediaOptionsOverflowHelper")
            .distinct()
            .flatMap { clsName ->
                runCatching { Class.forName(clsName, false, appClassLoader) }.getOrNull()
                    ?.declaredMethods
                    ?.filter { !Modifier.isStatic(it.modifiers) && it.returnType == Void.TYPE && it.parameterTypes.any { p -> p == optionClass } }
                    .orEmpty()
            }
        val clickMethods = (
            (InstagramDexKitCache.loadMethods("PostDownload_click", appClassLoader)
                ?.takeIf { InstagramDexKitCache.isCacheValid() && it.isNotEmpty() }
                ?: dexBridge.findMethodsByParamTypes("void", optionClassName)
                    .filterNot { Modifier.isStatic(it.modifiers) }
                    .also { if (it.isNotEmpty()) InstagramDexKitCache.saveMethods("PostDownload_click", it) }) +
                overflowHelperClickMethods
            ).distinctBy(::methodKey)
        clickMethods.forEach { method ->
            method.isAccessible = true
            val signature = "${method.declaringClass.name}.${method.name}:${method.parameterTypes.size}"
            if (!hookedDexMethods.add("PostDownloadClick:$signature")) return@forEach
            XposedBridge.hookMethod(method, postClickHook)
        }

        val resolvedAddButtonMethod = addButtonMethod ?: run {
            logInfo("Post download add-button method not found; v457 short-menu + clickHandlers=${clickMethods.size} installed")
            return@runSafe
        }
        val resolvedCreatorClass = creatorClass ?: resolvedAddButtonMethod.declaringClass
        val params = resolvedAddButtonMethod.parameterTypes
        if (optionIndex !in params.indices || params[optionIndex] != optionClass) {
            logInfo("Post download add-button option parameter mismatch")
            return@runSafe
        }
        if (listIndex !in params.indices || !java.util.ArrayList::class.java.isAssignableFrom(params[listIndex])) {
            logInfo("Post download add-button list parameter mismatch")
            return@runSafe
        }
        if (selfIndex !in params.indices) selfIndex = 2.coerceAtMost(params.lastIndex)
        if (textIndex !in params.indices) textIndex = 3.coerceAtMost(params.lastIndex)
        if (enumIndex !in params.indices || !params[enumIndex].isEnum) {
            enumIndex = params.indices.firstOrNull { params[it].isEnum && it != optionIndex } ?: run {
                logInfo("Post download add-button enum parameter not found")
                return@runSafe
            }
        }
        val buttonEnumValue = params[enumIndex].enumConstants?.firstOrNull { it.toString().equals("normal", true) }
            ?: params[enumIndex].enumConstants?.firstOrNull { it.toString().equals("action", true) }
            ?: params[enumIndex].enumConstants?.firstOrNull()
            ?: run {
                logInfo("Post download add-button enum value not found")
                return@runSafe
            }
        val restoringOldContextMenuRows = ThreadLocal<Boolean>()
        val processedCreators = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<Any, Boolean>()))
        val restoredOldContextMenuLists = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<Any, Boolean>()))
        val oldContextMenuRowLogTimes = ConcurrentHashMap<String, Long>()
        val oldContextMenuClassicMethods by lazy(LazyThreadSafetyMode.NONE) {
            listOf("A03", "A04", "A05").mapNotNull { name ->
                resolvedCreatorClass.declaredMethods.firstOrNull { method ->
                    Modifier.isStatic(method.modifiers) &&
                        method.name == name &&
                        method.returnType == java.lang.Void.TYPE &&
                        method.parameterTypes.size == 2 &&
                        method.parameterTypes[0] == resolvedCreatorClass &&
                        java.util.ArrayList::class.java.isAssignableFrom(method.parameterTypes[1])
                }?.apply { isAccessible = true }
            }.also { methods ->
                logInfo(
                    "Old post/reel context menu classic row methods=" +
                        methods.joinToString { "${it.declaringClass.name}.${it.name}" }
                )
            }
        }

        fun oldContextMenuOptionName(value: Any?): String? {
            if (value == null) return null
            if (optionClass.isInstance(value)) return value.toString()
            var cls: Class<*>? = value.javaClass
            while (cls != null && cls != Any::class.java) {
                cls.declaredFields.firstOrNull { it.type == optionClass }?.let { field ->
                    return runCatching {
                        field.isAccessible = true
                        field.get(value)?.toString()
                    }.getOrNull()
                }
                cls = cls.superclass
            }
            return null
        }

        fun oldContextMenuOptionNames(list: java.util.ArrayList<*>): List<String> =
            list.mapNotNull(::oldContextMenuOptionName)

        fun isNativeReelDownloadOption(optionName: String?, text: CharSequence? = null): Boolean {
            val normalizedOption = optionName.orEmpty().lowercase(Locale.US)
            val normalizedText = oldPostReelNormalizeSheetLabel(text?.toString().orEmpty())
            return normalizedOption == "download" ||
                normalizedOption == "upload" ||
                normalizedOption == "0ltm" ||
                normalizedText == "download"
        }

        fun classicContextLooksReel(creator: Any?, options: Collection<String> = emptyList()): Boolean {
            val sinceReelMenuMs = SystemClock.elapsedRealtime() - lastReelDownloadMenuBuildAtMs
            return sinceReelMenuMs in 0L..3_000L ||
                isReelsAutoplaySurfaceActive() ||
                creator?.javaClass?.name?.contains("clips", ignoreCase = true) == true ||
                options.any { option -> isNativeReelDownloadOption(option) && option.equals("0LtM", ignoreCase = true) }
        }

        fun classicContextLooksReel(param: XC_MethodHook.MethodHookParam<*>): Boolean {
            val list = param.args.getOrNull(listIndex) as? java.util.ArrayList<*>
            return classicContextLooksReel(
                param.args.getOrNull(selfIndex),
                list?.let(::oldContextMenuOptionNames).orEmpty()
            )
        }

        fun shouldSuppressNewContextMenuOption(optionName: String): Boolean {
            if (optionName == "QR_CODE") return true
            if (optionName.contains("CONTENT_DEEP_DIVE") ||
                optionName.startsWith("META_AI") ||
                optionName.startsWith("GEN_AI")
            ) return true
            
            if (oldContextMenuClassicMethods.isNotEmpty() && optionName in RESTORE_OLD_CONTEXT_MENU_SUPPRESSED_OPTION_NAMES) {
                return true
            }
            return false
        }

        fun logSuppressedNewContextMenuOption(param: XC_MethodHook.MethodHookParam<*>, optionName: String) {
            val creator = param.args.getOrNull(selfIndex)
            val list = param.args.getOrNull(listIndex) as? java.util.ArrayList<*>
            val existingOptions = list?.let { oldContextMenuOptionNames(it).joinToString("|").take(240) }.orEmpty()
            val key = "suppress_new_context:$optionName:${creator?.javaClass?.name}:$existingOptions"
            val now = SystemClock.elapsedRealtime()
            val previous = oldContextMenuRowLogTimes[key] ?: 0L
            if (now - previous < 2_000L) return
            oldContextMenuRowLogTimes[key] = now
            if (oldContextMenuRowLogTimes.size > 120) oldContextMenuRowLogTimes.clear()
            logInfo(
                "Old post/reel context menu suppressed new-row option=$optionName " +
                    "creator=${creator?.javaClass?.name} existing=$existingOptions"
            )
        }

        fun logOldContextMenuRows(param: XC_MethodHook.MethodHookParam<*>, stage: String) {
            if (!state.restoreOldPostReelContextMenu) return
            val list = param.args.getOrNull(listIndex) as? java.util.ArrayList<*> ?: return
            val creator = param.args.getOrNull(selfIndex)
            val option = param.args.getOrNull(optionIndex)?.toString().orEmpty()
            val text = (param.args.getOrNull(textIndex) as? CharSequence)?.toString().orEmpty()
            val options = oldContextMenuOptionNames(list).joinToString("|").take(240)
            val key = "$stage:${System.identityHashCode(list)}:$option:${list.size}:$options"
            val now = SystemClock.elapsedRealtime()
            val previous = oldContextMenuRowLogTimes[key] ?: 0L
            if (now - previous < 2_000L) return
            oldContextMenuRowLogTimes[key] = now
            if (oldContextMenuRowLogTimes.size > 120) oldContextMenuRowLogTimes.clear()
            logInfo(
                "Old post/reel context menu row stage=$stage option=$option text=$text " +
                    "listSize=${list.size} options=$options creator=${creator?.javaClass?.name}"
            )
        }

        fun maybeRestoreClassicOldContextMenuRows(param: XC_MethodHook.MethodHookParam<*>) {
            if (!state.restoreOldPostReelContextMenu || restoringOldContextMenuRows.get() == true) return
            val creator = param.args.getOrNull(selfIndex) ?: return
            if (!resolvedCreatorClass.isInstance(creator)) return
            val list = param.args.getOrNull(listIndex) as? java.util.ArrayList<Any?> ?: return
            val currentOption = param.args.getOrNull(optionIndex)?.toString().orEmpty()
            val beforeOptions = oldContextMenuOptionNames(list)
            if (currentOption != "REPORT" && beforeOptions.none { it == "REPORT" }) return
            synchronized(restoredOldContextMenuLists) {
                if (!restoredOldContextMenuLists.add(list)) return
            }
            val reelContext = classicContextLooksReel(creator, beforeOptions)

            fun hasAny(vararg names: String) = beforeOptions.any { option -> names.any(option::equals) }
            val methods = oldContextMenuClassicMethods.filter { method ->
                when (method.name) {
                    "A03" -> !hasAny("COPY_LINK", "COPY_FUNDRAISER_LINK")
                    "A04" -> false
                    "A05" -> !hasAny("SHARE_LINK")
                    else -> true
                }
            }
            if (methods.isEmpty()) {
                logInfo("Old post/reel context menu already has classic rows options=${beforeOptions.joinToString("|")}")
                return
            }

            val beforeSize = list.size
            var restoredManageOption = false
            var removedNativeReelDownloadRows = 0
            var restoredReelDownloadOption = false
            restoringOldContextMenuRows.set(true)
            try {
                methods.forEach { method ->
                    runCatching { method.invoke(null, creator, list) }
                        .onFailure { logError("Old post/reel context menu restore ${method.name}", it) }
                }
                if (reelContext) {
                    val iterator = list.listIterator()
                    while (iterator.hasNext()) {
                        val row = iterator.next()
                        val optionName = oldContextMenuOptionName(row)
                        if (isNativeReelDownloadOption(optionName)) {
                            iterator.remove()
                            removedNativeReelDownloadRows++
                        }
                    }
                    if (removedNativeReelDownloadRows > 0) {
                        logInfo(
                            "Old post/reel context menu removed native reel download rows " +
                                "count=$removedNativeReelDownloadRows beforeOptions=${beforeOptions.joinToString("|")} " +
                                "afterRestoreOptions=${oldContextMenuOptionNames(list).joinToString("|")}"
                        )
                    }
                    if ((state.enableReelDownload || state.enableReelThumbnailDownload) && shouldOfferDownloadContextMenu()) {
                        val callArgs = param.args.copyOf(resolvedAddButtonMethod.parameterCount)
                        callArgs[enumIndex] = buttonEnumValue
                        callArgs[optionIndex] = downloadOption
                        callArgs[selfIndex] = creator
                        callArgs[textIndex] = "Download"
                        callArgs[listIndex] = list
                        addingDownload.set(true)
                        try {
                            restoredReelDownloadOption = runCatching {
                                resolvedAddButtonMethod.invoke(null, *callArgs)
                                true
                            }.onFailure {
                                logError("Old post/reel context menu restore controlled reel DOWNLOAD", it)
                            }.getOrDefault(false)
                        } finally {
                            addingDownload.remove()
                        }
                        logDownloadControlGate(
                            "reel_classic_context_row",
                            if (restoredReelDownloadOption) "offered" else "failed"
                        )
                    } else {
                        logDownloadControlGate("reel_classic_context_row", "suppressed")
                    }
                }
                if (!hasAny("MANAGE_SUGGESTED_CONTENT", "MANAGE_SUGGESTED_CONTENT_CARRERA", "SEE_YOUR_ALGORITHM")) {
                    val manageOption = optionClass.enumConstants?.firstOrNull {
                        it.toString() == "MANAGE_SUGGESTED_CONTENT"
                    }
                    if (manageOption != null) {
                        val callArgs = param.args.copyOf(resolvedAddButtonMethod.parameterCount)
                        callArgs[enumIndex] = buttonEnumValue
                        callArgs[optionIndex] = manageOption
                        callArgs[selfIndex] = creator
                        callArgs[textIndex] = "Manage content preferences"
                        callArgs[listIndex] = list
                        restoredManageOption = runCatching {
                            resolvedAddButtonMethod.invoke(null, *callArgs)
                            true
                        }.onFailure {
                            logError("Old post/reel context menu restore MANAGE_SUGGESTED_CONTENT", it)
                        }.getOrDefault(false)
                    }
                }
            } finally {
                restoringOldContextMenuRows.remove()
            }
            logInfo(
                "Old post/reel context menu restore classic_rows methods=${methods.joinToString { it.name }} manage=$restoredManageOption " +
                    "reelContext=$reelContext nativeReelRowsRemoved=$removedNativeReelDownloadRows " +
                    "controlledReelDownload=$restoredReelDownloadOption " +
                    "before=$beforeSize after=${list.size} beforeOptions=${beforeOptions.joinToString("|")} " +
                    "afterOptions=${oldContextMenuOptionNames(list).joinToString("|")}"
            )
        }

        XposedBridge.hookMethod(
            resolvedAddButtonMethod,
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam<*>) {
                    val optionName = param.args.getOrNull(optionIndex)?.toString().orEmpty()
                    val text = param.args.getOrNull(textIndex) as? CharSequence
                    if (addingDownload.get() != true &&
                        state.restoreOldPostReelContextMenu &&
                        classicContextLooksReel(param) &&
                        isNativeReelDownloadOption(optionName, text)
                    ) {
                        param.result = param.thisObject
                        logInfo(
                            "Old post/reel context menu suppressed native reel download row " +
                                "option=$optionName text=${text?.toString().orEmpty()} " +
                                "creator=${param.args.getOrNull(selfIndex)?.javaClass?.name}"
                        )
                        return
                    }
                    if (state.restoreOldPostReelContextMenu && restoringOldContextMenuRows.get() != true) {
                        if (shouldSuppressNewContextMenuOption(optionName)) {
                            param.result = param.thisObject
                            logSuppressedNewContextMenuOption(param, optionName)
                            return
                        }
                    }
                    if (addingDownload.get() == true || !state.enablePostDownload) return
                    if (param.args.getOrNull(optionIndex) == downloadOption) param.result = param.thisObject
                }

                override fun afterHookedMethod(param: MethodHookParam<*>) {
                    if (addingDownload.get() == true || restoringOldContextMenuRows.get() == true) return
                    logOldContextMenuRows(param, "after_add")
                    maybeRestoreClassicOldContextMenuRows(param)
                    if (!state.enablePostDownload) return
                    if (!shouldOfferDownloadContextMenu()) {
                        logDownloadControlGate("post_menu", "suppressed")
                        return
                    }
                    if (param.args.getOrNull(optionIndex) == downloadOption) return
                    val creator = param.args.getOrNull(selfIndex)
                        ?: param.args.getOrNull(listIndex)
                        ?: param.args
                    if (param.args.getOrNull(selfIndex) != null &&
                        !resolvedCreatorClass.isInstance(param.args.getOrNull(selfIndex)) &&
                        selfIndex != 2.coerceAtMost(params.lastIndex)
                    ) return
                    if (state.restoreOldPostReelContextMenu && classicContextLooksReel(param)) {
                        logDownloadControlGate("post_menu_reel_classic", "deferred_reel_row")
                        return
                    }
                    synchronized(processedCreators) {
                        if (!processedCreators.add(creator)) return
                    }
                    val callArgs = param.args.copyOf(resolvedAddButtonMethod.parameterCount)
                    callArgs[enumIndex] = buttonEnumValue
                    callArgs[optionIndex] = downloadOption
                    callArgs[textIndex] = "Download"
                    logDownloadControlGate("post_menu", "offered")
                    addingDownload.set(true)
                    try {
                        runCatching {
                            resolvedAddButtonMethod.invoke(null, *callArgs)
                        }.onFailure {
                            logError("Failed to add download button to post menu", it)
                        }
                    } finally {
                        addingDownload.remove()
                    }
                }
            }
        )

        logInfo("Installed post download menu hook on ${resolvedAddButtonMethod.declaringClass.name}.${resolvedAddButtonMethod.name}; clickHandlers=${clickMethods.size}")
    }
}


internal fun InstagramHooks.installReelDownloadMenuHook() {
    runSafe("Reel download menu hook") {
        val mediaClassName = "com.instagram.feed.media.Media"
        val optionClassName = "com.instagram.feed.media.mediaoption.MediaOption\$Option"
        val optionClass = runCatching { Class.forName(optionClassName, false, appClassLoader) }.getOrNull()
        val downloadOption = optionClass?.enumConstants?.firstOrNull { it.toString() == "DOWNLOAD" }

        // --- IG v457 Real Reel Download Hooks (ported from HushGram DownloadReelPatch) ---
        // 1. Force third-party downloads eligibility check to true so IG's Reel overflow menu includes DOWNLOAD
        runCatching {
            val eligClasses = dexBridge.findClassNamesUsingStrings("clips/item/check_third_party_downloads_eligibility/").distinct()
            var eligHooks = 0
            eligClasses.forEach { clsName ->
                val cls = runCatching { Class.forName(clsName, false, appClassLoader) }.getOrNull() ?: return@forEach
                cls.declaredMethods.filter { m ->
                    (m.returnType == java.lang.Boolean.TYPE || m.returnType == java.lang.Boolean::class.java) &&
                        m.parameterTypes.any { it.name == "com.instagram.common.session.UserSession" }
                }.forEach { method ->
                    val sig = "${method.declaringClass.name}.${method.name}:${method.parameterTypes.size}:v457_reel_elig"
                    if (!hookedDexMethods.add(sig)) return@forEach
                    method.isAccessible = true
                    XposedBridge.hookMethod(
                        method,
                        object : XC_MethodHook() {
                            override fun beforeHookedMethod(param: MethodHookParam<*>) {
                                if ((state.enableReelDownload || state.enableReelThumbnailDownload) && shouldOfferDownloadContextMenu()) {
                                    param.result = true
                                }
                            }
                        }
                    )
                    eligHooks++
                }
            }
            if (eligHooks > 0) logInfo("Installed v457 reel eligibility hook(s)=$eligHooks")
        }.onFailure { logError("v457 reel eligibility hook", it) }

        // 2. Inject DOWNLOAD into ReducedOptionsOverflowBottomSheet option lists
        if (optionClass != null && downloadOption != null) {
            runCatching {
                val reducedClasses = dexBridge.findClassNamesUsingStrings("ReducedOptionsOverflowBottomSheet").distinct()
                var reducedHooks = 0
                reducedClasses.forEach { clsName ->
                    val cls = runCatching { Class.forName(clsName, false, appClassLoader) }.getOrNull() ?: return@forEach
                    cls.declaredMethods.filter { m -> List::class.java.isAssignableFrom(m.returnType) }.forEach { method ->
                        val sig = "${method.declaringClass.name}.${method.name}:${method.parameterTypes.size}:v457_reel_reduced"
                        if (!hookedDexMethods.add(sig)) return@forEach
                        method.isAccessible = true
                        XposedBridge.hookMethod(
                            method,
                            object : XC_MethodHook() {
                                override fun afterHookedMethod(param: MethodHookParam<*>) {
                                    if ((!state.enableReelDownload && !state.enableReelThumbnailDownload) || !shouldOfferDownloadContextMenu()) return
                                    val list = param.result as? List<*> ?: return
                                    if (list.isEmpty() || list.none { optionClass.isInstance(it) }) return
                                    if (list.any { it == downloadOption || it?.toString() == "DOWNLOAD" }) return
                                    val updated = ArrayList<Any?>(list.size + 1)
                                    updated.add(downloadOption)
                                    updated.addAll(list)
                                    param.result = updated
                                }
                            }
                        )
                        reducedHooks++
                    }
                }
                if (reducedHooks > 0) logInfo("Installed v457 reduced reel sheet hook(s)=$reducedHooks")
            }.onFailure { logError("v457 reduced reel sheet hook", it) }

            // 3. Intercept Reel overflow DOWNLOAD tap directly on ClipsEditingToolsQuery handler class
            runCatching {
                val tapClasses = dexBridge.findClassNamesUsingStrings("ClipsEditingToolsQuery").distinct()
                var tapHooks = 0
                tapClasses.forEach { clsName ->
                    val cls = runCatching { Class.forName(clsName, false, appClassLoader) }.getOrNull() ?: return@forEach
                    cls.declaredMethods.filter { m ->
                        m.returnType == Void.TYPE && m.parameterTypes.any { it == optionClass }
                    }.forEach { method ->
                        val sig = "${method.declaringClass.name}.${method.name}:${method.parameterTypes.size}:v457_reel_tap"
                        if (!hookedDexMethods.add(sig)) return@forEach
                        method.isAccessible = true
                        XposedBridge.hookMethod(
                            method,
                            object : XC_MethodHook() {
                                override fun beforeHookedMethod(param: MethodHookParam<*>) {
                                    if ((!state.enableReelDownload && !state.enableReelThumbnailDownload) || !shouldOfferDownloadContextMenu()) return
                                    val tapped = param.args?.firstOrNull { optionClass.isInstance(it) } ?: return
                                    if (tapped != downloadOption && tapped.toString() != "DOWNLOAD") return
                                    val media = findMediaViaMenuCreator(param.thisObject)
                                        ?: findMediaObject(param.thisObject)
                                        ?: lastReelDownloadMediaRef?.get()
                                        ?: return
                                    val ctx = findContextInObjectGraph(param.thisObject) ?: currentActivity ?: androidContext
                                    val activity = findActivity(ctx) ?: currentActivity ?: return
                                    if (activity.isFinishing || activity.isDestroyed) return
                                    param.result = null
                                    logDownloadControlGate("reel_v457_menu_click", "accepted")
                                    mainHandler.post { handleReelDownloadClick(activity, media, param.thisObject ?: media) }
                                }
                            }
                        )
                        tapHooks++
                    }
                }
                if (tapHooks > 0) logInfo("Installed v457 reel DOWNLOAD tap hook(s)=$tapHooks")
            }.onFailure { logError("v457 reel DOWNLOAD tap hook", it) }
        }

        // --- Legacy ClipsOrganicMediaItemViewMoreOptionsController fallback ---
        val optionsMethod = InstagramDexKitCache.loadMethod("ReelDownload", appClassLoader)
            ?.takeIf { InstagramDexKitCache.isCacheValid() }
            ?: run {
                val controllerClass = dexBridge.findMethodsUsingStrings("ClipsOrganicMediaItemViewMoreOptionsController")
                    .firstOrNull()
                    ?.declaringClass
                    ?: return@runSafe
                controllerClass.declaredMethods.firstOrNull { method ->
                    method.returnType == java.lang.Void.TYPE &&
                        method.parameterTypes.size >= 2 &&
                        method.parameterTypes[0].name == mediaClassName &&
                        !method.parameterTypes[1].isPrimitive &&
                        method.parameterTypes[1] != String::class.java
                }?.also { InstagramDexKitCache.saveMethod("ReelDownload", it) }
            }
            ?: return@runSafe
        optionsMethod.isAccessible = true
        var buttonAdderMethod: Method? = null
        var activityField: Field? = null

        XposedBridge.hookMethod(
            optionsMethod,
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam<*>) {
                    if (!state.enableReelDownload && !state.enableReelThumbnailDownload) return
                    if (!shouldOfferDownloadContextMenu()) {
                        logDownloadControlGate("reel_menu", "suppressed")
                        return
                    }
                    val controller = param.thisObject ?: return
                    val media = param.args.getOrNull(0) ?: return
                    val buttonAdder = param.args.getOrNull(1) ?: return
                    lastReelDownloadMenuBuildAtMs = SystemClock.elapsedRealtime()
                    lastReelDownloadMediaRef = WeakReference(media)
                    lastReelDownloadControllerRef = WeakReference(controller)
                    if (state.restoreOldPostReelContextMenu) {
                        logDownloadControlGate("reel_menu", "deferred_classic_sheet")
                        return
                    }

                    if (activityField == null) {
                        activityField = controller.javaClass.declaredFields.firstOrNull { Activity::class.java.isAssignableFrom(it.type) }?.apply {
                            isAccessible = true
                        }
                    }
                    val activity = runCatching { activityField?.get(controller) as? Activity }.getOrNull()
                        ?: currentActivity
                        ?: return
                    if (buttonAdderMethod == null) {
                        buttonAdderMethod = buttonAdder.javaClass.declaredMethods.firstOrNull { method ->
                            val p = method.parameterTypes
                            p.size == 4 &&
                                Context::class.java.isAssignableFrom(p[0]) &&
                                View.OnClickListener::class.java.isAssignableFrom(p[1]) &&
                                p[2] == String::class.java &&
                                p[3] == java.lang.Integer.TYPE
                        }?.apply { isAccessible = true }
                    }
                    val addButton = buttonAdderMethod ?: return
                    val offeredAtMs = SystemClock.elapsedRealtime()
                    val click = View.OnClickListener {
                        val ageMs = SystemClock.elapsedRealtime() - offeredAtMs
                        if (ageMs in 0L..650L) {
                            logDownloadControlGate("reel_menu_click", "initial_tap_guard")
                            return@OnClickListener
                        }
                        handleReelDownloadClick(activity, media, controller)
                    }
                    logDownloadControlGate("reel_menu", "offered")
                    runCatching { addButton.invoke(buttonAdder, activity, click, "Download", resolveMediaOptionDownloadIcon(activity)) }
                }
            }
        )
        logInfo("Installed legacy reel download menu hook on ${optionsMethod.declaringClass.name}.${optionsMethod.name}")
    }
}


internal fun InstagramHooks.installStoryOverflowHooks() {
    runSafe("Story overflow options hook") {
        initStoryVideoVersionReflection()
        val helpers = linkedSetOf<Class<*>>()
        listOf("X.0jz6", "p000X.C0jz6", "X.0kQX", "p000X.C0kQX", "X.C8BD", "X.8BD", "p000X.C8BD").forEach { className ->
            runCatching { Class.forName(className, false, appClassLoader) }.getOrNull()?.let { helpers += it }
        }
        val hardcodedHelpers = helpers.size
        var storyOverflowBackgroundScanRequested = false
        fun requestStoryOverflowBackgroundScan(reason: String) {
            if (storyOverflowBackgroundScanRequested) return
            storyOverflowBackgroundScanRequested = true
            InstagramDexKitCache.requestBackgroundScan(androidContext, reason)
        }
        val cachedOptionMethods = if (InstagramDexKitCache.isCacheValid()) {
            InstagramDexKitCache.loadMethods("StoryOverflow_options_v2", appClassLoader).orEmpty()
        } else {
            emptyList()
        }
        if (cachedOptionMethods.isNotEmpty()) {
            cachedOptionMethods.filter(::isStoryOverflowOptionMethod).forEach { helpers += it.declaringClass }
        }
        if (cachedOptionMethods.isEmpty() || helpers.size == hardcodedHelpers) {
            InstagramDexKitCache.loadMethod("StoryDownload_button", appClassLoader)
                ?.takeIf { InstagramDexKitCache.isCacheValid() }
                ?.declaringClass
                ?.let { helpers += it }
            // Live IG v457 DexKit discovery using ReelOptionsOverflowHelper + standard markers
            dexBridge.findClassNamesUsingStrings("ReelOptionsOverflowHelper").forEach { clsName ->
                runCatching { Class.forName(clsName, false, appClassLoader) }.getOrNull()?.let { helpers += it }
            }
            val liveOptionMethods = discoverStoryOverflowOptionMethods()
            if (liveOptionMethods.isNotEmpty()) {
                liveOptionMethods.forEach { helpers += it.declaringClass }
                InstagramDexKitCache.saveMethods("StoryOverflow_options_v2", liveOptionMethods)
            }
            requestStoryOverflowBackgroundScan("story overflow v2 option cache missing")
        }

        var arrayHooks = 0
        var arrayParamHooks = 0
        var clickHooks = 0
        helpers.forEach { helper ->
            helper.declaredMethods.forEach { method ->
                method.isAccessible = true
                if ((method.returnType.isArray && CharSequence::class.java.isAssignableFrom(method.returnType.componentType)) ||
                    java.util.Collection::class.java.isAssignableFrom(method.returnType)
                ) {
                    val signature = "${method.declaringClass.name}.${method.name}:story_options_array"
                    if (hookedDexMethods.add(signature)) {
                        XposedBridge.hookMethod(
                            method,
                            object : XC_MethodHook() {
                                override fun afterHookedMethod(param: MethodHookParam<*>) {
                                    if (!shouldOfferAnyStoryOption()) return
                                    val res = param.result
                                    if (res is Array<*>) {
                                        val patched = appendStoryOptions(res.filterIsInstance<CharSequence>().toTypedArray())
                                        if (patched !== res) param.result = patched
                                    } else if (res is java.util.Collection<*>) {
                                        val originalStrings = res.filterIsInstance<CharSequence>().toTypedArray()
                                        if (originalStrings.isNotEmpty()) {
                                            val patchedStrings = appendStoryOptions(originalStrings).toList()
                                            val addedStrings = patchedStrings - originalStrings.toSet()
                                            if (addedStrings.isNotEmpty()) {
                                                val patchedList = ArrayList<Any?>()
                                                patchedList.addAll(res)
                                                patchedList.addAll(addedStrings)
                                                if (res is java.util.ArrayList<*>) {
                                                    param.result = patchedList
                                                    return
                                                } else {
                                                    param.result = patchedList
                                                    return
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        )
                        arrayHooks++
                    }
                }
                if (method.parameterTypes.any { 
                        (it.isArray && CharSequence::class.java.isAssignableFrom(it.componentType)) || 
                        java.util.Collection::class.java.isAssignableFrom(it) 
                    }) {
                    val signature = "${method.declaringClass.name}.${method.name}:story_options_array_param"
                    if (hookedDexMethods.add(signature)) {
                        XposedBridge.hookMethod(
                            method,
                            object : XC_MethodHook() {
                                override fun beforeHookedMethod(param: MethodHookParam<*>) {
                                    if (!shouldOfferAnyStoryOption()) return
                                    param.args?.indices?.forEach { index ->
                                        val arg = param.args[index]
                                        if (arg is Array<*>) {
                                            if (!arg.all { it is CharSequence }) return@forEach
                                            val patched = appendStoryOptions(arg.filterIsInstance<CharSequence>().toTypedArray())
                                            if (patched !== arg) param.args[index] = patched
                                        } else if (arg is java.util.Collection<*>) {
                                            val originalStrings = arg.filterIsInstance<CharSequence>().toTypedArray()
                                            if (originalStrings.isNotEmpty()) {
                                                val patchedStrings = appendStoryOptions(originalStrings).toList()
                                                val addedStrings = patchedStrings - originalStrings.toSet()
                                                if (addedStrings.isNotEmpty() && arg is MutableCollection<*>) {
                                                    (arg as MutableCollection<Any>).addAll(addedStrings)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        )
                        arrayParamHooks++
                    }
                }
                if (method.returnType == Void.TYPE && method.parameterTypes.any { CharSequence::class.java.isAssignableFrom(it) }) {
                    val signature = "${method.declaringClass.name}.${method.name}:story_option_click"
                    if (hookedDexMethods.add(signature)) {
                        XposedBridge.hookMethod(
                            method,
                            object : XC_MethodHook() {
                                override fun beforeHookedMethod(param: MethodHookParam<*>) {
                                    handleStoryOptionClick(param)
                                }
                            }
                        )
                        clickHooks++
                    }
                }
            }
        }

        val directClickMethods = if (InstagramDexKitCache.isCacheValid()) {
            InstagramDexKitCache.loadMethods("StoryOverflow_clicks_v2", appClassLoader).orEmpty()
        } else {
            emptyList()
        }.ifEmpty {
            requestStoryOverflowBackgroundScan("story overflow v2 click cache missing")
            val liveClicks = discoverStoryOverflowClickMethods()
            if (liveClicks.isNotEmpty()) {
                InstagramDexKitCache.saveMethods("StoryOverflow_clicks_v2", liveClicks)
            }
            liveClicks.ifEmpty {
                InstagramDexKitCache.loadMethod("StoryDownload_click", appClassLoader)
                    ?.takeIf { InstagramDexKitCache.isCacheValid() }
                    ?.let(::listOf)
                    .orEmpty()
            }
        }.filter { it.returnType == Void.TYPE }

        directClickMethods
            .forEach { method ->
                val signature = "${method.declaringClass.name}.${method.name}:story_download_click"
                if (!hookedDexMethods.add(signature)) return@forEach
                method.isAccessible = true
                XposedBridge.hookMethod(
                    method,
                    object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam<*>) {
                            handleStoryOptionClick(param)
                        }
                    }
                )
                clickHooks++
            }

        logInfo("Installed story overflow hooks arrays=$arrayHooks arrayParams=$arrayParamHooks clicks=$clickHooks helpers=${helpers.size}")
    }
}


internal fun InstagramHooks.discoverStoryOverflowOptionMethods(): List<Method> {
    val found = linkedMapOf<String, Method>()
    listOf(
        arrayOf("ReelOptionsOverflowHelper"),
        arrayOf("[INTERNAL] Pause Playback"),
        arrayOf("ReelOptionsFragment.ARGUMENTS_KEY_EXTRA_INITIAL_MEDIA_ID")
    ).forEach { markers ->
        dexBridge.findMethodsUsingStrings(*markers).forEach { method ->
            if (isStoryOverflowOptionMethod(method)) {
                found.putIfAbsent(methodKey(method), method)
            }
        }
    }
    return found.values.toList()
}


internal fun InstagramHooks.isStoryOverflowOptionMethod(method: Method): Boolean {
    val hasOptionArrayReturn = (method.returnType.isArray && CharSequence::class.java.isAssignableFrom(method.returnType.componentType)) || java.util.Collection::class.java.isAssignableFrom(method.returnType)
    val hasOptionArrayParam = method.parameterTypes.any {
        (it.isArray && CharSequence::class.java.isAssignableFrom(it.componentType)) || java.util.Collection::class.java.isAssignableFrom(it)
    }
    val hasOptionClickParam = method.returnType == Void.TYPE &&
        method.parameterTypes.any { CharSequence::class.java.isAssignableFrom(it) }
    return hasOptionArrayReturn || hasOptionArrayParam || hasOptionClickParam
}


internal fun InstagramHooks.discoverStoryOverflowClickMethods(): List<Method> {
    val found = linkedMapOf<String, Method>()
    listOf(
        arrayOf("explore_viewer", "friendships/mute_friend_reel/%s/", "[INTERNAL] Pause Playback"),
        arrayOf("ReelOptionsFragment.ARGUMENTS_KEY_EXTRA_INITIAL_MEDIA_ID")
    ).forEach { markers ->
        dexBridge.findMethodsUsingStrings(*markers)
            .filter { method ->
                method.returnType == Void.TYPE &&
                    method.parameterTypes.any { CharSequence::class.java.isAssignableFrom(it) }
            }
            .forEach { method -> found.putIfAbsent(methodKey(method), method) }
    }
    return found.values.toList()
}


internal fun InstagramHooks.shouldOfferMarkSeenStoryOption(): Boolean {
    return state.enableStoryMarkSeenButton || state.enableStoryDownload
}


internal fun InstagramHooks.shouldOfferRepostStoryOption(): Boolean {
    return state.enableStoryRepostButton || state.enableStoryDownload
}


internal fun InstagramHooks.shouldOfferAnyStoryOption(): Boolean {
    return state.enableStoryDownload || shouldOfferMarkSeenStoryOption() ||
        shouldOfferRepostStoryOption() || state.enableStoryMentions
}


internal fun InstagramHooks.initStoryVideoVersionReflection() {
    if (storyVideoVersionIntfClass != null && storyVideoVersionGetUrl != null) return
    val candidates = listOf(
        "com.instagram.api.schemas.VideoVersionIntf",
        "com.instagram.model.mediasize.VideoVersionIntf",
        "com.instagram.api.schemas.ImmutablePandoVideoVersion"
    )
    for (name in candidates) {
        val cls = runCatching { Class.forName(name, false, appClassLoader) }.getOrNull() ?: continue
        storyVideoVersionIntfClass = cls
        storyVideoVersionGetUrl = runCatching { cls.getMethod("getUrl") }.getOrNull()
            ?: dexBridge.findMethodsUsingNumbers("url".hashCode())
                .firstOrNull { m ->
                    m.parameterTypes.isEmpty() &&
                        m.returnType == String::class.java &&
                        (cls.isAssignableFrom(m.declaringClass) || m.declaringClass.name.contains("VideoVersion"))
                }?.apply { isAccessible = true }
            ?: cls.methods.firstOrNull { it.parameterTypes.isEmpty() && it.returnType == String::class.java }
                ?.apply { isAccessible = true }
        if (storyVideoVersionGetUrl != null) break
    }
}


internal fun InstagramHooks.initMediaDownloadReflection() {
    initStoryVideoVersionReflection()
    if (mediaClass == null) {
        runCatching {
            val resolvedMedia = Class.forName("com.instagram.feed.media.Media", false, appClassLoader)
            mediaClass = resolvedMedia
            val mediaExt = runCatching { Class.forName("com.instagram.feed.media.MediaExtKt", false, appClassLoader) }.getOrNull()
            mediaImageUrlMethod = mediaExt?.declaredMethods?.firstOrNull { method ->
                Modifier.isStatic(method.modifiers) &&
                    method.returnType == String::class.java &&
                    method.parameterTypes.size == 2 &&
                    Context::class.java.isAssignableFrom(method.parameterTypes[0]) &&
                    method.parameterTypes[1] == resolvedMedia
            }?.apply { isAccessible = true }
        }.onFailure { logError("Could not resolve Instagram MediaExt download helpers", it) }
    }

    // Resolve IG v457 Pando media getters by field hashCode (ported from HushGram MediaBridges)
    if (!pandoMediaReflectionAttempted) {
        pandoMediaReflectionAttempted = true
        runCatching {
            val resolvedMedia = mediaClass
            mediaPandoVideoVersionsGetter = dexBridge.findMethodsUsingNumbers("video_versions".hashCode())
                .firstOrNull { m ->
                    m.parameterTypes.isEmpty() && List::class.java.isAssignableFrom(m.returnType) &&
                        (resolvedMedia == null || resolvedMedia.isAssignableFrom(m.declaringClass) || m.declaringClass.name.contains("Media", true))
                }?.apply { isAccessible = true }
            mediaPandoImageInfoGetter = dexBridge.findMethodsUsingNumbers("image_versions2".hashCode())
                .firstOrNull { m ->
                    m.parameterTypes.isEmpty() &&
                        (resolvedMedia == null || resolvedMedia.isAssignableFrom(m.declaringClass) || m.declaringClass.name.contains("Media", true))
                }?.apply { isAccessible = true }
            mediaPandoCarouselGetter = dexBridge.findMethodsUsingNumbers("carousel_media".hashCode())
                .firstOrNull { m ->
                    m.parameterTypes.isEmpty() && List::class.java.isAssignableFrom(m.returnType) &&
                        (resolvedMedia == null || resolvedMedia.isAssignableFrom(m.declaringClass) || m.declaringClass.name.contains("Media", true))
                }?.apply { isAccessible = true }
            imageInfoPandoCandidatesGetter = dexBridge.findMethodsUsingNumbers("candidates".hashCode())
                .firstOrNull { m ->
                    m.parameterTypes.isEmpty() && List::class.java.isAssignableFrom(m.returnType) &&
                        m.declaringClass.name.contains("ImageInfo", true)
                }?.apply { isAccessible = true }
            mediaPandoCarouselGetter?.let { g ->
                if (mediaCarouselCandidates.none { it.name == g.name && it.declaringClass == g.declaringClass }) {
                    mediaCarouselCandidates.add(0, g)
                }
            }
            logInfo(
                "Resolved v457 Pando media bridges videoVersions=${mediaPandoVideoVersionsGetter?.name} " +
                    "imageInfo=${mediaPandoImageInfoGetter?.name} carousel=${mediaPandoCarouselGetter?.name} " +
                    "candidates=${imageInfoPandoCandidatesGetter?.name}"
            )
        }
    }

    if (mediaCarouselCandidates.isEmpty()) {
        val dictClass = runCatching {
            Class.forName("com.instagram.feed.media.MutableMediaDictIntf", false, appClassLoader)
        }.getOrNull()
        mutableMediaDictIntfClass = dictClass
        val carouselOwner = dictClass ?: mediaClass
        if (carouselOwner != null) {
            runCatching {
                val seen = linkedSetOf<String>()
                carouselOwner.methods
                    .filter { method ->
                        method.parameterTypes.isEmpty() &&
                            List::class.java.isAssignableFrom(method.returnType) &&
                            seen.add(method.name)
                    }
                    .forEach { method ->
                        method.isAccessible = true
                        mediaCarouselCandidates += method
                    }
            }.onFailure { logError("Could not resolve Instagram carousel media list helpers", it) }
        }
    }
}


internal fun InstagramHooks.resolveUsernameGetter() {
    if (userClass != null && userUsernameGetter != null) return
    if (InstagramDexKitCache.isCacheValid()) {
        val cachedClass = InstagramDexKitCache.loadString("UserClass")
        val cachedGetter = InstagramDexKitCache.loadMethod("UsernameGetter", appClassLoader)
        if (!cachedClass.isNullOrBlank()) {
            runCatching { Class.forName(cachedClass, false, appClassLoader) }.getOrNull()?.let { cached ->
                userClass = cached
                userUsernameGetter = cachedGetter?.apply { isAccessible = true }
                if (userUsernameGetter != null) return
            }
        }
    }

    val resolvedUserClass = dexBridge.findMethodsUsingStrings("username_missing_during_update")
        .firstOrNull()
        ?.declaringClass
        ?: runCatching { Class.forName("com.instagram.user.model.User", false, appClassLoader) }.getOrNull()
        ?: return
    userClass = resolvedUserClass
    InstagramDexKitCache.saveString("UserClass", resolvedUserClass.name)

    val getter = dexBridge.findMethodsUsingNumbers(-265713450)
        .firstOrNull { method ->
            method.declaringClass.name == "com.instagram.user.model.User" &&
                method.returnType == String::class.java &&
                method.parameterTypes.isEmpty()
        }
        ?: resolvedUserClass.declaredMethods.firstOrNull { method ->
            method.name == "getUsername" &&
                method.returnType == String::class.java &&
                method.parameterTypes.isEmpty()
        }
    getter?.let { method ->
        method.isAccessible = true
        userUsernameGetter = method
        InstagramDexKitCache.saveMethod("UsernameGetter", method)
    }
}


internal fun InstagramHooks.appendStoryOptions(original: Array<CharSequence>): Array<CharSequence> {
    if (!shouldOfferAnyStoryOption()) return original
    val labels = original.toMutableList()
    fun addOnce(enabled: Boolean, label: String) {
        if (enabled && labels.none { it.contentEquals(label) }) labels += label
    }
    addOnce(state.enableStoryDownload, STORY_OPTION_DOWNLOAD)
    addOnce(shouldOfferMarkSeenStoryOption(), STORY_OPTION_MARK_SEEN)
    addOnce(shouldOfferRepostStoryOption(), STORY_OPTION_REPOST)
    addOnce(state.enableStoryMentions, STORY_OPTION_MENTIONS)
    return if (labels.size == original.size) original else labels.toTypedArray()
}


internal fun InstagramHooks.handleStoryOptionClick(param: XC_MethodHook.MethodHookParam<*>) {
    if (!shouldOfferAnyStoryOption()) return
    val tapped = param.args?.firstOrNull { it is CharSequence } as? CharSequence ?: return
    val isDownload = state.enableStoryDownload && tapped.contentEquals(STORY_OPTION_DOWNLOAD)
    val isMarkSeen = shouldOfferMarkSeenStoryOption() && tapped.contentEquals(STORY_OPTION_MARK_SEEN)
    val isRepost = shouldOfferRepostStoryOption() && tapped.contentEquals(STORY_OPTION_REPOST)
    val isMentions = state.enableStoryMentions && tapped.contentEquals(STORY_OPTION_MENTIONS)
    if (!isDownload && !isMarkSeen && !isRepost && !isMentions) return

    param.result = null
    val holder = findReelItemHolder(param) ?: param.thisObject
    val context = findContextInObjectGraph(holder) ?: findContextInObjectGraph(param.thisObject) ?: currentActivity ?: androidContext

    if (isMentions) {
        val media = findMediaObject(holder) ?: findMediaObject(param.thisObject) ?: param.args?.firstNotNullOfOrNull { findMediaObject(it) }
        showMentionsDialog(context, resolveStoryMentionsFromSources(media, holder, param.thisObject, param.args))
        return
    }

    if (isMarkSeen) {
        val ok = markStorySeen(holder, param.thisObject, param.args)
        Toast.makeText(context, if (ok) "Story marked as seen" else "Could not mark story as seen", Toast.LENGTH_SHORT).show()
        return
    }

    val url = extractStoryUrl(holder) ?: run {
        Toast.makeText(context, "Story media URL not found", Toast.LENGTH_SHORT).show()
        return
    }
    val isVideo = mimeTypeForUrl(url).startsWith("video")
    val metadata = downloadContextFrom(holder, "story")
    if (isRepost) {
        Toast.makeText(context, "Preparing story repost", Toast.LENGTH_SHORT).show()
        repostStoryMedia(context, url, isVideo)
    } else {
        Toast.makeText(context, if (isVideo) "Downloading story video" else "Downloading story photo", Toast.LENGTH_SHORT).show()
        enqueueDownload(url, metadata)
    }
}


internal fun InstagramHooks.findReelItemHolder(param: XC_MethodHook.MethodHookParam<*>): Any? {
    if (hasFieldByTypeName(param.thisObject, "com.instagram.model.reels.ReelItem")) return param.thisObject
    param.args?.forEach { arg ->
        if (hasFieldByTypeName(arg, "com.instagram.model.reels.ReelItem")) return arg
    }
    return null
}


internal fun InstagramHooks.hasFieldByTypeName(value: Any?, typeName: String): Boolean = readFieldByTypeName(value, typeName) != null


internal fun InstagramHooks.readFieldByTypeName(value: Any?, typeName: String): Any? {
    if (value == null) return null
    if (value.javaClass.name == typeName) return value
    var cls: Class<*>? = value.javaClass
    while (cls != null && cls != Any::class.java) {
        cls.declaredFields.forEach { field ->
            if (field.type.name == typeName) {
                return runCatching {
                    field.isAccessible = true
                    field.get(value)
                }.getOrNull()
            }
        }
        cls = cls.superclass
    }
    return null
}


internal fun InstagramHooks.extractStoryUrl(holder: Any?): String? {
    if (holder == null) return null
    val reelItem = readFieldByTypeName(holder, "com.instagram.model.reels.ReelItem")
    val target = reelItem ?: holder
    findStoryVideoUrl(target, Collections.newSetFromMap(IdentityHashMap()), 0)?.let { return it }

    val candidates = mutableListOf<StoryImageCandidate>()
    collectStoryImageCandidates(target, candidates, Collections.newSetFromMap(IdentityHashMap()), 0)
    if (candidates.isNotEmpty()) return candidates.maxByOrNull { it.area }?.url

    val urls = collectCdnUrls(target)
    return pickBestStoryUrl(urls)
}


internal fun InstagramHooks.pickBestStoryUrl(urls: List<String>): String? {
    val filtered = urls.filter { looksLikeMediaUrl(it) && !looksLikeProfileImageUrl(it) }.distinct()
    filtered.firstOrNull { mimeTypeForUrl(it).startsWith("video") }?.let { return it }
    return filtered.maxByOrNull { parseCdnArea(it) } ?: filtered.firstOrNull()
}


internal fun InstagramHooks.parseCdnArea(url: String): Int {
    var max = 0
    var index = 0
    while (index < url.length) {
        if (!url[index].isDigit()) {
            index++
            continue
        }
        val start = index
        while (index < url.length && url[index].isDigit()) index++
        if (index >= url.length || url[index] != 'x') continue
        val mid = index
        index++
        val heightStart = index
        while (index < url.length && url[index].isDigit()) index++
        val width = url.substring(start, mid).toIntOrNull() ?: continue
        val height = url.substring(heightStart, index).toIntOrNull() ?: continue
        max = max.coerceAtLeast(width * height)
    }
    return max
}


internal fun InstagramHooks.findStoryVideoUrl(value: Any?, visited: MutableSet<Any>, depth: Int): String? {
    if (value == null || depth > 5 || !visited.add(value)) return null
    val videoClass = storyVideoVersionIntfClass
    val getUrl = storyVideoVersionGetUrl
    if (videoClass == null || getUrl == null) return null

    if (videoClass.isInstance(value)) {
        val url = runCatching { getUrl.invoke(value) as? String }.getOrNull()
        if (url != null && isStoryCdnUrl(url) && isStoryVideoUrl(url)) return url
    }

    if (!shouldInspectObject(value.javaClass)) return null

    var cls: Class<*>? = value.javaClass
    while (cls != null && cls != Any::class.java) {
        cls.declaredFields.forEach { field ->
            runCatching {
                field.isAccessible = true
                val nested = field.get(value) ?: return@forEach
                if (nested is Iterable<*>) {
                    nested.forEach { item ->
                        if (item != null && videoClass.isInstance(item)) {
                            val url = runCatching { getUrl.invoke(item) as? String }.getOrNull()
                            if (url != null && isStoryCdnUrl(url) && isStoryVideoUrl(url)) return url
                        }
                    }
                } else if (shouldInspectObject(nested.javaClass)) {
                    findStoryVideoUrl(nested, visited, depth + 1)?.let { return it }
                }
            }
        }
        cls = cls.superclass
    }
    return null
}


internal fun InstagramHooks.collectStoryImageCandidates(value: Any?, out: MutableList<StoryImageCandidate>, visited: MutableSet<Any>, depth: Int) {
    if (value == null || depth > 7 || out.size >= 40 || !visited.add(value)) return
    if (!shouldInspectObject(value.javaClass)) return

    var candidateUrl: String? = null
    val dims = mutableListOf<Int>()

    fun acceptDimension(raw: Long) {
        if (raw in 50L..20_000L) dims += raw.toInt()
    }

    var cls: Class<*>? = value.javaClass
    while (cls != null && cls != Any::class.java) {
        cls.declaredFields.forEach { field ->
            runCatching {
                field.isAccessible = true
                when (field.type) {
                    String::class.java -> {
                        val url = field.get(value) as? String
                        if (url != null && isStoryCdnUrl(url) && !isStoryVideoUrl(url)) candidateUrl = url
                    }
                    java.lang.Integer.TYPE -> acceptDimension(field.getInt(value).toLong())
                    java.lang.Long.TYPE -> acceptDimension(field.getLong(value))
                }
            }
        }
        cls = cls.superclass
    }

    cls = value.javaClass
    while (cls != null && cls != Any::class.java) {
        cls.declaredMethods
            .filter { it.parameterTypes.isEmpty() }
            .forEach { method ->
                runCatching {
                    method.isAccessible = true
                    when (method.returnType) {
                        String::class.java -> {
                            val url = method.invoke(value) as? String
                            if (url != null && isStoryCdnUrl(url) && !isStoryVideoUrl(url) && candidateUrl == null) {
                                candidateUrl = url
                            }
                        }
                        java.lang.Integer.TYPE -> acceptDimension((method.invoke(value) as? Int)?.toLong() ?: return@runCatching)
                        java.lang.Long.TYPE -> acceptDimension(method.invoke(value) as? Long ?: return@runCatching)
                    }
                }
            }
        cls = cls.superclass
    }

    if (candidateUrl != null && dims.size >= 2) {
        val area = dims.sortedDescending().take(2).fold(1) { acc, dim -> acc * dim }
        out += StoryImageCandidate(candidateUrl.orEmpty(), area)
        return
    }

    cls = value.javaClass
    while (cls != null && cls != Any::class.java) {
        cls.declaredFields.forEach { field ->
            runCatching {
                field.isAccessible = true
                val nested = field.get(value) ?: return@forEach
                when (nested) {
                    is String -> return@forEach
                    is Iterable<*> -> nested.forEach { collectStoryImageCandidates(it, out, visited, depth + 1) }
                    else -> if (shouldInspectObject(nested.javaClass)) collectStoryImageCandidates(nested, out, visited, depth + 1)
                }
            }
        }
        cls = cls.superclass
    }
}


internal fun InstagramHooks.isStoryCdnUrl(url: String): Boolean {
    return (url.startsWith("http://") || url.startsWith("https://")) &&
        (url.contains("cdninstagram.com") || url.contains("fbcdn.net")) &&
        !looksLikeProfileImageUrl(url)
}


internal fun InstagramHooks.isStoryVideoUrl(url: String): Boolean {
    return url.contains("t50.") || url.contains("/o1/") || mimeTypeForUrl(url).startsWith("video")
}

