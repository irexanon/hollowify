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



internal fun InstagramHooks.installDexKitHooks() {
    val s = state
    if (s.localInstagramPlus || s.restoreOldPostReelContextMenu || InstagramHushGramHooks.needsMobileConfigOverrides(s)) {
        installDexKitStep("LocalInstagramPlusDirectFlags") { installLocalInstagramPlusDirectConfigFlagHook() }
        installDexKitStep("LocalInstagramPlusFlags") { installLocalInstagramPlusConfigFlagHook() }
    }
    if (s.localInstagramPlus || s.hushHidePlusUpsells) {
        installDexKitStep("LocalInstagramPlusOfferSuppression") { installLocalInstagramPlusOfferSuppressionHooks() }
        installDexKitStep("LocalInstagramPlusEntrypointGates") { installLocalInstagramPlusEntrypointGateHook() }
    }
    if (s.localInstagramPlus) {
        installDexKitStep("LocalInstagramPlusStoryPeekGate") { installLocalInstagramPlusStoryPeekGateHook() }
        installDexKitStep("LocalInstagramPlusStoryPeekMenu") { installLocalInstagramPlusStoryPeekMenuHook() }
        installDexKitStep("LocalInstagramPlusAppIconCard") { installLocalInstagramPlusAppIconCardHook() }
        installDexKitStep("LocalInstagramPlusAppIconController") { installLocalInstagramPlusAppIconControllerHook() }
        installDexKitStep("LocalInstagramPlusAppIconState") { installLocalInstagramPlusAppIconStateHook() }
        installDexKitStep("LocalInstagramPlusAppIconSwitch") { installLocalInstagramPlusAppIconSwitchHook() }
        installDexKitStep("LocalInstagramPlusBenefitEnum") { installLocalInstagramPlusBenefitEnumHook() }
        installDexKitStep("LocalInstagramPlus") { installLocalInstagramPlusBenefitHook() }
    }
    if (InstagramHushGramHooks.hasAnyActiveFeature(s)) {
        installDexKitStep("HushGramDexHooks") { InstagramHushGramHooks.installDexKitHooks(dexBridge, appClassLoader) }
    }
    if (s.restoreOldPostReelContextMenu) {
        installDexKitStep("OldPostReelContextMenuReelController") { installOldPostReelContextMenuReelControllerHook() }
        installDexKitStep("OldPostReelContextMenuMetaAi") { installOldPostReelContextMenuMetaAiHooks() }
        installDexKitStep("OldPostReelContextMenuContentDeepDive") { installOldPostReelContextMenuContentDeepDiveHooks() }
        installDexKitStep("OldPostReelContextMenuListFilter") { installOldPostReelContextMenuListFilterHook() }
        installDexKitStep("OldPostReelContextMenuClassicSheet") { installOldPostReelContextMenuClassicSheetHook() }
    }
    if (s.enableActivityHistory) installDexKitStep("ActivityHistory") { InstagramActivityHistoryHooks.installDexKitHooks(dexBridge, appClassLoader) }
    if (s.enableCopyBio || s.showFollowerToast) installDexKitStep("CopyBio") { installCopyBioModelHooks() }
    if (s.enableCopyComment) installDexKitStep("CommentCopy") { installCommentCopyLongPressHooks() }
    if (s.isAdBlockEnabled) installDexKitStep("SponsoredModels") { installSponsoredModelHooks() }
    if (s.hideSuggestionsInFeed) installDexKitStep("HideSuggestedFeed") { installHideSuggestedFeedItemsHook() }
    if (s.isGhostSeen || s.quickToggleSeen) installDexKitStep("GhostDmSeen") { installGhostDmSeenHook() }
    if (s.isGhostStory) installDexKitStep("GhostStorySeen") { installGhostStorySeenHook() }
    if (s.enableUnlimitedReplays) installDexKitStep("GhostReplayLimit") { installGhostReplayLimitHooks() }
    if (s.permanentViewMode) installDexKitStep("GhostPermanentView") { installGhostPermanentViewHook() }
    if (s.keepEphemeralMessages) installDexKitStep("GhostEphemeralKeep") { installGhostEphemeralKeepHooks() }
    if (s.keepUnsentMessages) installDexKitStep("KeepUnsentMessages") { installKeepUnsentMessagesHooks() }
    if (s.enableStoryDownload || s.enableStoryMarkSeenButton || s.enableStoryRepostButton || s.enableStoryMentions || s.isGhostStory) installDexKitStep("StoryOverflow") { installStoryOverflowHooks() }
    if (s.isGhostTyping || s.quickToggleTyping) installDexKitStep("GhostTyping") { installGhostTypingHook() }
    if (s.isGhostViewOnce) installDexKitStep("GhostViewOnce") { installGhostViewOnceHook() }
    if (s.hideVoiceMessageSeen) installDexKitStep("GhostVoiceSeen") { installGhostVoiceSeenHooks() }
    if (s.removeBuildExpiredPopup) installDexKitStep("BuildExpiredPopup") { installBuildExpiredPopupHook() }
    if (s.disableVideoAutoPlay) installDexKitStep("VideoAutoPlay") { installVideoAutoPlayDexHook() }
    if (s.disableVideoAutoPlay) installDexKitStep("VideoPrepare") { installVideoPrepareSkipHook() }
    if (s.isGhostScreenshot || s.allowScreenshots) installDexKitStep("GhostScreenshot") { installGhostScreenshotDetectionHook() }
    if (s.disableDoubleTapLike) installDexKitStep("DoubleTapLike") { installDoubleTapLikeDexHooks() }
    if (s.disableStoryFlipping) installDexKitStep("StoryFlipping") { installStoryFlippingDexHook() }
    if (hasValidNotesLocationSpoof(s)) installDexKitStep("NotesLocation") {
        hookDexVoidOrFalse("NotesLocation", listOf("location_note_create_info", "longitude")) { hasValidNotesLocationSpoof() }
        installNotesLocationRequestHooks()
        installNotesLocationFallbackHook()
    }
    if (shouldInstallPostVideoUrlCapture(s)) installDexKitStep("PostVideoUrlCapture") { installPostVideoUrlCaptureHook() }
    if (s.enablePostDownload || s.restoreOldPostReelContextMenu) installDexKitStep("PostDownload") { installPostDownloadMenuHook() }
    if (s.enablePostDownload || s.enableReelDownload || s.restoreOldPostReelContextMenu) {
        installDexKitStep("OldPostReelContextMenuBottomSheetModel") { installOldPostReelContextMenuBottomSheetModelHook() }
        installDexKitStep("OldPostReelContextMenuMediaOverflowSheet") { installOldPostReelContextMenuMediaOverflowSheetHook() }
    }
    if (s.enableReelDownload || s.enableReelThumbnailDownload) installDexKitStep("ReelDownload") { installReelDownloadMenuHook() }
    if (s.enableStoryMentions) installDexKitStep("StoryMention") { installStoryMentionHook() }
    if (s.enableNavigationTabCustomization) installDexKitStep("NavigationTabs") { installNavigationNativeTabFactoryHook() }
    if (s.enableConfirmRefresh) installDexKitStep("ConfirmRefresh") { installConfirmRefreshDexListenerHooks() }
    if (s.enableDmAnyFileUpload) installDexKitStep("DmFileAttachmentBridge") { installDmFileAttachmentBridgeHooks() }
}


internal fun InstagramHooks.shouldInstallPostVideoUrlCapture(current: InstagramFeatureState = state): Boolean {
    // On-demand media extraction avoids a global getUrl hook that fires thousands of times while scrolling.
    return current.enablePostDownload && ENABLE_GENERIC_POST_VIDEO_URL_CAPTURE
}


internal fun InstagramHooks.installDexKitStep(name: String, block: () -> Unit) {
    val started = SystemClock.uptimeMillis()
    runCatching(block)
        .onSuccess {
            logInfo("DexKit step installed name=$name elapsed=${SystemClock.uptimeMillis() - started}ms")
        }
        .onFailure {
            logError("DexKit step failed name=$name elapsed=${SystemClock.uptimeMillis() - started}ms", it)
        }
}


internal fun InstagramHooks.installLocalInstagramPlusDirectConfigFlagHook() {
    val cacheKey = "LocalInstagramPlusDirectMobileConfigBool_v1"
    val interfaceMethods = localInstagramPlusMobileConfigTypes()
        .flatMap { type -> type.declaredMethods.toList() }
        .filter(::isLocalInstagramPlusDirectMobileConfigBoolMethod)
        .distinctBy(::methodKey)
    if (interfaceMethods.isNotEmpty()) {
        val names = interfaceMethods.joinToString { "${it.declaringClass.name}.${it.name}/${it.parameterTypes.size}" }
        logInfo(
            "Local Instagram Plus direct MobileConfig interface bool candidates=${interfaceMethods.size} " +
                "abstractHookSkipped=true methods=$names"
        )
    }
    installLocalInstagramPlusDirectConfigClassLoadHook()

    val cached = if (InstagramDexKitCache.isCacheValid()) {
        InstagramDexKitCache.loadMethods(cacheKey, appClassLoader).orEmpty()
            .filter(::isLocalInstagramPlusDirectMobileConfigBoolMethod)
            .filter(::isLocalInstagramPlusMobileConfigOwner)
    } else {
        emptyList()
    }

    if (cached.isNotEmpty()) {
        val hooked = hookLocalInstagramPlusDirectConfigFlagMethods(cached, "cached")
        if (hooked > 0) {
            logInfo(
                "Installed Local Instagram Plus direct MobileConfig bool hook(s)=$hooked " +
                    "source=cached candidates=${cached.size} concrete=$hooked"
            )
            return
        }
        logInfo("Local Instagram Plus cached direct MobileConfig candidates did not hook; retrying DexKit discovery")
    }

    val discovered = discoverLocalInstagramPlusDirectConfigBoolMethods()
    if (discovered.isNotEmpty()) InstagramDexKitCache.saveMethods(cacheKey, discovered)
    val hooked = hookLocalInstagramPlusDirectConfigFlagMethods(discovered, "dex")
    if (hooked > 0) {
        val owners = discovered.map { it.declaringClass.name }.distinct().take(8).joinToString()
        logInfo(
            "Installed Local Instagram Plus direct MobileConfig bool hook(s)=$hooked " +
                "source=dex candidates=${discovered.size} concrete=$hooked owners=$owners"
        )
    } else {
        logInfo("Local Instagram Plus direct MobileConfig bool getter not found")
    }
}


internal fun InstagramHooks.installLocalInstagramPlusDirectConfigClassLoadHook() {
    if (!localPlusDirectConfigClassLoadHookInstalled.compareAndSet(false, true)) return
    val mobileConfigTypes = localInstagramPlusMobileConfigTypes()
    if (mobileConfigTypes.isEmpty()) {
        logInfo("Local Instagram Plus direct MobileConfig class-load hook skipped: interface missing")
        return
    }
    XposedBridge.hookAllMethods(
        ClassLoader::class.java,
        "loadClass",
        object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam<*>) {
                if (!state.localInstagramPlus && !state.restoreOldPostReelContextMenu && !InstagramHushGramHooks.needsMobileConfigOverrides(state)) return
                val clazz = param.result as? Class<*> ?: return
                if (clazz.isInterface || Modifier.isAbstract(clazz.modifiers)) return
                if (clazz.name.startsWith("java.") || clazz.name.startsWith("android.")) return
                if (mobileConfigTypes.none { type -> type.isAssignableFrom(clazz) }) return
                val methods = clazz.declaredMethods
                    .filter(::isLocalInstagramPlusDirectMobileConfigBoolMethod)
                    .distinctBy(::methodKey)
                if (methods.isEmpty()) return
                val hooked = hookLocalInstagramPlusDirectConfigFlagMethods(methods, "classload")
                if (hooked > 0 && localPlusDirectConfigHookedOwners.add(clazz.name)) {
                    val names = methods.joinToString { "${it.name}/${it.parameterTypes.size}" }
                    logInfo(
                        "Installed Local Instagram Plus class-load MobileConfig bool hook(s)=$hooked " +
                            "class=${clazz.name} methods=$names"
                    )
                }
            }
        }
    )
    logInfo("Installed Local Instagram Plus direct MobileConfig class-load mapper")
}


internal fun InstagramHooks.installLocalInstagramPlusStoryPeekGateHook() {
    val cacheKey = "LocalInstagramPlusStoryPeekGate_v1"
    val cached = if (InstagramDexKitCache.isCacheValid()) {
        InstagramDexKitCache.loadMethods(cacheKey, appClassLoader).orEmpty()
            .filter(::isLocalInstagramPlusStoryPeekGateMethod)
    } else {
        emptyList()
    }
    if (cached.isNotEmpty()) {
        val hooked = hookLocalInstagramPlusStoryPeekGateMethods(cached, "cached")
        if (hooked > 0) {
            logInfo("Installed Local Instagram Plus story peek gate hook(s)=$hooked source=cached candidates=${cached.size}")
            return
        }
        logInfo("Local Instagram Plus cached story peek gate candidates did not hook; retrying DexKit discovery")
    }

    val discovered = dexBridge.findMethodsUsingStringsConstrained(
        listOf("instagram.features.stories.storypeek.ui.compose.StoryPeekContent.<anonymous> (StoryPeekContent.kt:70)"),
        paramCount = 2,
        returnType = "java.lang.Object"
    ).filter(::isLocalInstagramPlusStoryPeekGateMethod)
        .distinctBy(::methodKey)

    if (discovered.isNotEmpty()) InstagramDexKitCache.saveMethods(cacheKey, discovered)
    val hooked = hookLocalInstagramPlusStoryPeekGateMethods(discovered, "dex")
    if (hooked > 0) {
        logInfo("Installed Local Instagram Plus story peek gate hook(s)=$hooked source=dex candidates=${discovered.size}")
    } else {
        logInfo("Local Instagram Plus story peek gate not found")
    }
}


internal fun InstagramHooks.isLocalInstagramPlusStoryPeekGateMethod(method: Method): Boolean {
    return method.name == "invoke" &&
        method.parameterTypes.size == 2 &&
        method.returnType == Any::class.java &&
        localInstagramPlusStoryPeekGateField(method.declaringClass) != null
}


internal fun InstagramHooks.localInstagramPlusStoryPeekGateField(type: Class<*>): Field? {
    return type.declaredFields.firstOrNull { field ->
        field.type == java.lang.Integer::class.java || field.type == java.lang.Integer.TYPE
    }?.apply { isAccessible = true }
}


internal fun InstagramHooks.hookLocalInstagramPlusStoryPeekGateMethods(methods: List<Method>, source: String): Int {
    if (methods.isEmpty()) return 0
    var hooked = 0
    methods.forEach { method ->
        val gateField = localInstagramPlusStoryPeekGateField(method.declaringClass) ?: return@forEach
        val signature = "${methodKey(method)}:local_instagram_plus_story_peek_gate_$source"
        if (!hookedDexMethods.add(signature)) return@forEach
        runCatching {
            method.isAccessible = true
            XposedBridge.hookMethod(
                method,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam<*>) {
                        if (!state.localInstagramPlus) return
                        val current = (gateField.get(param.thisObject) as? Number)?.toInt() ?: return
                        if (current != 2) return
                        gateField.set(param.thisObject, java.lang.Integer.valueOf(1))
                        logLocalInstagramPlusStoryPeekGate(method, current, 1)
                    }
                }
            )
            hooked++
        }.onFailure { logError("Failed Local Instagram Plus story peek gate hook $signature", it) }
    }
    return hooked
}


internal fun InstagramHooks.logLocalInstagramPlusStoryPeekGate(method: Method, from: Int, to: Int) {
    val key = "${method.declaringClass.name}:$from:$to"
    val now = SystemClock.elapsedRealtime()
    val previous = localPlusStoryPeekGateLogTimes[key] ?: 0L
    if (now - previous < 10_000L) return
    localPlusStoryPeekGateLogTimes[key] = now
    if (localPlusStoryPeekGateLogTimes.size > 80) localPlusStoryPeekGateLogTimes.clear()
    logInfo("Local Instagram Plus story peek gate mode $from->$to method=${method.declaringClass.name}.${method.name}")
}


internal fun InstagramHooks.installLocalInstagramPlusStoryPeekMenuHook() {
    val cacheKey = "LocalInstagramPlusStoryPeekMenu_v1"
    var hooked = hookLocalInstagramPlusStoryPeekMenuMethods(directLocalInstagramPlusStoryPeekMenuMethods(), "direct")
    if (hooked > 0) {
        logInfo("Installed Local Instagram Plus story peek menu hook(s)=$hooked source=direct")
    } else {
        val cached = if (InstagramDexKitCache.isCacheValid()) {
            InstagramDexKitCache.loadMethods(cacheKey, appClassLoader).orEmpty()
                .filter(::isLocalInstagramPlusStoryPeekMenuMethod)
        } else {
            emptyList()
        }
        if (cached.isNotEmpty()) {
            hooked = hookLocalInstagramPlusStoryPeekMenuMethods(cached, "cached")
            if (hooked > 0) {
                logInfo("Installed Local Instagram Plus story peek menu hook(s)=$hooked source=cached candidates=${cached.size}")
            } else {
                logInfo("Local Instagram Plus cached story peek menu candidates did not hook; retrying DexKit discovery")
            }
        }

        if (hooked == 0) {
            val discovered = discoverLocalInstagramPlusStoryPeekMenuMethods()
            if (discovered.isNotEmpty()) InstagramDexKitCache.saveMethods(cacheKey, discovered)
            hooked = hookLocalInstagramPlusStoryPeekMenuMethods(discovered, "dex")
            if (hooked > 0) {
                logInfo("Installed Local Instagram Plus story peek menu hook(s)=$hooked source=dex candidates=${discovered.size}")
            } else {
                logInfo("Local Instagram Plus story peek menu not found")
            }
        }
    }

    installLocalInstagramPlusStoryPeekRenderStringHook()
    installLocalInstagramPlusStoryPeekRowGuardHook()
}


internal fun InstagramHooks.directLocalInstagramPlusStoryPeekMenuMethods(): List<Method> {
    val direct = findFirstClass("X.Qkd") ?: return emptyList()
    return direct.declaredMethods
        .filter { method -> method.name == "A00" && isLocalInstagramPlusStoryPeekMenuMethod(method) }
}


internal fun InstagramHooks.discoverLocalInstagramPlusStoryPeekMenuMethods(): List<Method> {
    val marker = "instagram.features.stories.storypeek.ui.compose.StoryPeekContextMenu (StoryPeekContextMenu.kt:32)"
    return (
        dexBridge.findMethodsUsingStringsConstrained(listOf(marker), returnType = "void") +
            dexBridge.findMethodsUsingStringsConstrained(listOf("story_peek_context_menu"), returnType = "void")
        )
        .filter(::isLocalInstagramPlusStoryPeekMenuMethod)
        .distinctBy(::methodKey)
}


internal fun InstagramHooks.isLocalInstagramPlusStoryPeekMenuMethod(method: Method): Boolean {
    val params = method.parameterTypes
    return method.returnType == java.lang.Void.TYPE &&
        params.size in 4..16 &&
        params.any { type -> type.name.startsWith("kotlin.jvm.functions.Function") } &&
        params.any { type -> type == java.lang.Float.TYPE || type == java.lang.Float::class.java } &&
        params.count { type -> type == java.lang.Integer.TYPE || type == java.lang.Integer::class.java } >= 2
}


internal fun InstagramHooks.hookLocalInstagramPlusStoryPeekMenuMethods(methods: List<Method>, source: String): Int {
    if (methods.isEmpty()) return 0
    var hooked = 0
    methods.forEach { method ->
        val signature = "${methodKey(method)}:local_instagram_plus_story_peek_menu_$source"
        if (!hookedDexMethods.add(signature)) return@forEach
        runCatching {
            method.isAccessible = true
            XposedBridge.hookMethod(
                method,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam<*>) {
                        if (!state.localInstagramPlus) return
                        localPlusStoryPeekMenuDepth.set(localPlusStoryPeekMenuDepth.get() + 1)
                        runCatching {
                            installLocalInstagramPlusStoryPeekSubtitleHooks(param.args)
                            val removed = removeLocalInstagramPlusStoryPeekUpsellRows(param.args, method.parameterTypes, method)
                            if (removed > 0) logLocalInstagramPlusStoryPeekMenu(method, "removed upsell model rows=$removed")
                        }.onFailure { logError("Local Instagram Plus story peek menu filter failed", it) }
                    }

                    override fun afterHookedMethod(param: MethodHookParam<*>) {
                        val depth = localPlusStoryPeekMenuDepth.get()
                        localPlusStoryPeekMenuDepth.set((depth - 1).coerceAtLeast(0))
                    }
                }
            )
            hooked++
        }.onFailure { logError("Failed Local Instagram Plus story peek menu hook $signature", it) }
    }
    return hooked
}


internal fun InstagramHooks.installLocalInstagramPlusStoryPeekRenderStringHook() {
    val renderClass = findFirstClass("X.BEc") ?: return
    renderClass.declaredMethods
        .filter { method ->
            method.name == "A04" &&
                method.returnType == java.lang.Void.TYPE &&
                method.parameterTypes.size >= 12 &&
                method.parameterTypes.count { type ->
                    type == String::class.java || CharSequence::class.java.isAssignableFrom(type)
                } >= 2
        }
        .forEach { method ->
            val signature = "${methodKey(method)}:local_instagram_plus_story_peek_render_string"
            if (!hookedDexMethods.add(signature)) return@forEach
            runCatching {
                method.isAccessible = true
                XposedBridge.hookMethod(
                    method,
                    object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam<*>) {
                            if (!state.localInstagramPlus || localPlusStoryPeekMenuDepth.get() <= 0) return
                            var suppressed = false
                            param.args?.indices?.forEach { index ->
                                val label = param.args[index] as? CharSequence ?: return@forEach
                                if (!isLocalInstagramPlusStoryPeekUpsellLabel(label.toString())) return@forEach
                                param.args[index] = null
                                suppressed = true
                            }
                            if (suppressed) logLocalInstagramPlusStoryPeekMenu(method, "suppressed rendered upsell subtitle")
                        }
                    }
                )
            }.onFailure { logError("Failed Local Instagram Plus story peek render string hook $signature", it) }
        }
}


internal fun InstagramHooks.installLocalInstagramPlusStoryPeekSubtitleHooks(args: Array<Any?>?) {
    args?.forEach { arg ->
        when (arg) {
            is Iterable<*> -> {
                var inspected = 0
                arg.forEach { item ->
                    if (inspected++ >= 32) return@forEach
                    item?.javaClass?.let(::installLocalInstagramPlusStoryPeekSubtitleHook)
                }
            }
            is Array<*> -> arg.take(32).forEach { item ->
                item?.javaClass?.let(::installLocalInstagramPlusStoryPeekSubtitleHook)
            }
        }
    }
}


internal fun InstagramHooks.installLocalInstagramPlusStoryPeekSubtitleHook(type: Class<*>) {
    if (!localPlusStoryPeekSubtitleHookedClasses.add(type.name)) return
    type.methods
        .filter { method ->
            method.name == "DNL" &&
                method.parameterTypes.isEmpty() &&
                method.returnType == java.lang.Integer::class.java
        }
        .forEach { method ->
            runCatching {
                method.isAccessible = true
                XposedBridge.hookMethod(
                    method,
                    object : XC_MethodHook() {
                        override fun afterHookedMethod(param: MethodHookParam<*>) {
                            if (!state.localInstagramPlus || localPlusStoryPeekMenuDepth.get() <= 0) return
                            if (param.result == null) return
                            if (!shouldSuppressLocalInstagramPlusStoryPeekSubtitle(param.thisObject)) return
                            param.result = null
                            logLocalInstagramPlusStoryPeekMenu(method, "suppressed upsell subtitle class=${type.name}")
                        }
                    }
                )
            }.onFailure {
                logError("Failed Local Instagram Plus story peek subtitle hook ${type.name}.${method.name}", it)
            }
        }
}


internal fun InstagramHooks.installLocalInstagramPlusStoryPeekRowGuardHook() {
    val cacheKey = "LocalInstagramPlusStoryPeekMenuRow_v1"
    val missingKey = "${cacheKey}_missing"
    var hooked = 0
    val cached = if (InstagramDexKitCache.isCacheValid()) {
        InstagramDexKitCache.loadMethods(cacheKey, appClassLoader).orEmpty()
            .filter(::isLocalInstagramPlusStoryPeekRowMethod)
    } else {
        emptyList()
    }
    if (cached.isNotEmpty()) {
        hooked = hookLocalInstagramPlusStoryPeekRowMethods(cached, "cached")
        if (hooked > 0) {
            logInfo("Installed Local Instagram Plus story peek row guard hook(s)=$hooked source=cached candidates=${cached.size}")
            return
        }
        logInfo("Local Instagram Plus cached story peek row guard candidates did not hook; retrying DexKit discovery")
    }

    if (InstagramDexKitCache.isCacheValid() && InstagramDexKitCache.loadString(missingKey) == "1") {
        logInfo("Local Instagram Plus story peek row guard discovery skipped; cached missing")
        return
    }

    val discovered = discoverLocalInstagramPlusStoryPeekRowMethods()
    if (discovered.isNotEmpty()) {
        InstagramDexKitCache.saveMethods(cacheKey, discovered)
        if (InstagramDexKitCache.isCacheValid()) InstagramDexKitCache.saveString(missingKey, "0")
    }
    hooked = hookLocalInstagramPlusStoryPeekRowMethods(discovered, "dex")
    if (hooked > 0) {
        logInfo("Installed Local Instagram Plus story peek row guard hook(s)=$hooked source=dex candidates=${discovered.size}")
    } else {
        if (InstagramDexKitCache.isCacheValid()) InstagramDexKitCache.saveString(missingKey, "1")
        logInfo("Local Instagram Plus story peek row guard not found")
    }
}


internal fun InstagramHooks.discoverLocalInstagramPlusStoryPeekRowMethods(): List<Method> {
    val marker = "instagram.features.stories.storypeek.ui.compose.StoryPeekContextMenu (StoryPeekContextMenu.kt:32)"
    val invoked = (
        dexBridge.findMethodRefsUsingStrings("story_peek_context_menu") +
            dexBridge.findMethodRefsUsingStrings(marker)
        ).flatMap { ref -> ref.invokes }
        .mapNotNull { ref -> ref.method }
    val fallback = findFirstClass("X.0BrI")?.declaredMethods?.toList().orEmpty()
    return (invoked + fallback)
        .filter(::isLocalInstagramPlusStoryPeekRowMethod)
        .distinctBy(::methodKey)
}


internal fun InstagramHooks.isLocalInstagramPlusStoryPeekRowMethod(method: Method): Boolean {
    val params = method.parameterTypes
    return method.returnType == java.lang.Void.TYPE &&
        params.size >= 8 &&
        params.count { type ->
            type == String::class.java ||
                CharSequence::class.java.isAssignableFrom(type) ||
                type == java.lang.Integer.TYPE ||
                type == java.lang.Integer::class.java
        } >= 1 &&
        params.any { type -> type.name.startsWith("kotlin.jvm.functions.Function") }
}


internal fun InstagramHooks.hookLocalInstagramPlusStoryPeekRowMethods(methods: List<Method>, source: String): Int {
    if (methods.isEmpty()) return 0
    var hooked = 0
    methods.forEach { method ->
        val signature = "${methodKey(method)}:local_instagram_plus_story_peek_row_$source"
        if (!hookedDexMethods.add(signature)) return@forEach
        runCatching {
            method.isAccessible = true
            XposedBridge.hookMethod(
                method,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam<*>) {
                        if (!state.localInstagramPlus) return
                        val labels = param.args?.flatMap { value ->
                            when (value) {
                                is String -> listOf(value)
                                is CharSequence -> listOf(value.toString())
                                is Number -> listOfNotNull(localInstagramPlusStringResource(value.toInt()))
                                else -> emptyList()
                            }
                        }.orEmpty()
                        if (labels.none(::isLocalInstagramPlusStoryPeekUpsellLabel)) return
                        param.result = null
                        logLocalInstagramPlusStoryPeekMenu(method, "suppressed upsell render row")
                    }
                }
            )
            hooked++
        }.onFailure { logError("Failed Local Instagram Plus story peek row guard hook $signature", it) }
    }
    return hooked
}


internal fun InstagramHooks.removeLocalInstagramPlusStoryPeekUpsellRows(
    args: Array<Any?>?,
    paramTypes: Array<Class<*>>,
    method: Method
): Int {
    args ?: return 0
    var removed = 0
    args.indices.forEach { index ->
        val list = args[index] as? List<*> ?: return@forEach
        if (list.isEmpty()) return@forEach
        val removeIndices = list.indices.filter { itemIndex ->
            isLocalInstagramPlusStoryPeekUpsellMenuItem(list[itemIndex])
        }
        if (removeIndices.isEmpty()) return@forEach

        @Suppress("UNCHECKED_CAST")
        val mutable = list as? MutableList<Any?>
        val removedInPlace = mutable?.let { target ->
            runCatching {
                removeIndices.asReversed().forEach { itemIndex -> target.removeAt(itemIndex) }
                true
            }.getOrDefault(false)
        } == true
        if (removedInPlace) {
            removed += removeIndices.size
            return@forEach
        }

        val removeIndexSet = removeIndices.toHashSet()
        val replacement = ArrayList<Any?>(list.size - removeIndices.size)
        list.forEachIndexed { itemIndex, item ->
            if (itemIndex !in removeIndexSet) replacement += item
        }
        val paramType = paramTypes.getOrNull(index)
        if (paramType == null || paramType.isAssignableFrom(replacement.javaClass)) {
            args[index] = replacement
            removed += removeIndices.size
        } else {
            logLocalInstagramPlusStoryPeekMenu(
                method,
                "detected upsell model rows=${removeIndices.size} but preserved typed menu arg=${paramType.name}"
            )
        }
    }
    return removed
}


internal fun InstagramHooks.isLocalInstagramPlusStoryPeekUpsellMenuItem(item: Any?): Boolean {
    item ?: return false
    return localInstagramPlusStoryPeekMenuItemLabels(item)
        .any(::isLocalInstagramPlusStoryPeekUpsellLabel)
}


internal fun InstagramHooks.isLocalInstagramPlusStoryPeekPreviewUpsellItem(item: Any?): Boolean {
    item ?: return false
    return localInstagramPlusStoryPeekMenuItemLabels(item)
        .any { label -> label.trim().equals("See preview", ignoreCase = true) }
}


internal fun InstagramHooks.shouldSuppressLocalInstagramPlusStoryPeekSubtitle(item: Any?): Boolean {
    item ?: return false
    val labels = localInstagramPlusStoryPeekMenuItemLabels(item)
    return labels.isEmpty() || labels.any { label ->
        label.trim().equals("See preview", ignoreCase = true)
    }
}


internal fun InstagramHooks.localInstagramPlusStoryPeekMenuItemLabels(item: Any): List<String> {
    val methods = localInstagramPlusStoryPeekMenuLabelMethods(item.javaClass)
    if (methods.isEmpty()) return emptyList()
    val labels = ArrayList<String>(methods.size)
    methods.forEach { method ->
        val resId = runCatching { (method.invoke(item) as? Number)?.toInt() }.getOrNull() ?: return@forEach
        localInstagramPlusStringResource(resId)?.let { label -> labels += label }
    }
    return labels
}


internal fun InstagramHooks.localInstagramPlusStoryPeekMenuLabelMethods(type: Class<*>): List<Method> {
    localPlusStoryPeekMenuLabelMethods[type]?.let { return it }
    val candidates = LinkedHashSet<Method>()
    fun collect(current: Class<*>?) {
        if (current == null || current == Any::class.java) return
        current.declaredMethods.forEach { method -> candidates += method }
        current.interfaces.forEach { iface -> collect(iface) }
        collect(current.superclass)
    }
    collect(type)
    val methods = candidates
        .filter { method ->
            !Modifier.isStatic(method.modifiers) &&
                method.name != "DNL" &&
                method.parameterTypes.isEmpty() &&
                method.returnType == java.lang.Integer.TYPE
        }
        .onEach { method -> method.isAccessible = true }
        .take(32)
    return localPlusStoryPeekMenuLabelMethods.putIfAbsent(type, methods) ?: methods
}


internal fun InstagramHooks.localInstagramPlusStringResource(resId: Int): String? {
    if (resId < 0x01000000) return null
    return runCatching { androidContext.getString(resId) }.getOrNull()
}


internal fun InstagramHooks.isLocalInstagramPlusStoryPeekUpsellLabel(label: String?): Boolean {
    val normalized = label?.trim()?.lowercase(Locale.US).orEmpty()
    if (normalized.isEmpty()) return false
    return normalized == "try instagram plus" ||
        normalized == "try instagram+" ||
        normalized == "subscribe to instagram plus" ||
        normalized == "subscribe to instagram+" ||
        normalized == "get instagram plus" ||
        normalized == "get instagram+" ||
        (normalized.contains("try") && normalized.contains("instagram plus")) ||
        (normalized.contains("try") && normalized.contains("instagram+")) ||
        (normalized.contains("subscribe") && normalized.contains("instagram plus")) ||
        (normalized.contains("subscribe") && normalized.contains("instagram+")) ||
        (normalized.contains("unlock") && normalized.contains("instagram plus")) ||
        (normalized.contains("unlock") && normalized.contains("instagram+"))
}


internal fun InstagramHooks.couldBeLocalInstagramPlusStoryPeekUpsellLabel(label: CharSequence?): Boolean {
    val length = label?.length ?: return false
    if (length == 0 || length > 96) return false
    return label.indexOf("instagram", ignoreCase = true) >= 0 &&
        (label.indexOf("try", ignoreCase = true) >= 0 ||
            label.indexOf("subscribe", ignoreCase = true) >= 0 ||
            label.indexOf("unlock", ignoreCase = true) >= 0 ||
            label.indexOf("plus", ignoreCase = true) >= 0 ||
            label.indexOf("+", ignoreCase = true) >= 0)
}


internal fun InstagramHooks.maybeHideLocalInstagramPlusStoryPeekUpsellTextFast(
    textView: TextView,
    rawCandidate: CharSequence?,
    descriptionCandidate: CharSequence?
): Boolean {
    if (!couldBeLocalInstagramPlusStoryPeekUpsellLabel(rawCandidate) &&
        !couldBeLocalInstagramPlusStoryPeekUpsellLabel(descriptionCandidate)
    ) {
        return false
    }
    return maybeHideLocalInstagramPlusStoryPeekUpsellText(
        textView,
        rawCandidate?.toString().orEmpty(),
        descriptionCandidate?.toString().orEmpty()
    )
}


internal fun InstagramHooks.maybeHideLocalInstagramPlusStoryPeekUpsellText(textView: TextView, raw: String, rawDescription: String): Boolean {
    if (!isLocalInstagramPlusStoryPeekUpsellLabel(raw) &&
        !isLocalInstagramPlusStoryPeekUpsellLabel(rawDescription)
    ) return false
    val firstHide = localPlusStoryPeekUpsellHiddenViews.add(textView)
    runCatching {
        if (textView.text?.isNotEmpty() == true) textView.text = ""
        textView.contentDescription = null
        textView.alpha = 0f
        textView.visibility = View.GONE
        textView.layoutParams = (textView.layoutParams ?: ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )).apply {
            height = 0
        }
        textView.requestLayout()
        (textView.parent as? View)?.requestLayout()
        if (firstHide) {
            logInfo(
                "Local Instagram Plus story peek visible upsell text hidden " +
                    "view=${textView.javaClass.name} text=${raw.ifBlank { rawDescription }.take(80)}"
            )
        }
    }.onFailure { logError("Failed hiding Local Instagram Plus story peek visible upsell row", it) }
    return true
}


internal fun InstagramHooks.logLocalInstagramPlusStoryPeekMenu(method: Method, detail: String) {
    val key = "${method.declaringClass.name}.${method.name}:$detail"
    val now = SystemClock.elapsedRealtime()
    val previous = localPlusStoryPeekMenuLogTimes[key] ?: 0L
    if (now - previous < 5_000L) return
    localPlusStoryPeekMenuLogTimes[key] = now
    if (localPlusStoryPeekMenuLogTimes.size > 100) localPlusStoryPeekMenuLogTimes.clear()
    logInfo("Local Instagram Plus story peek menu $detail method=${method.declaringClass.name}.${method.name}")
}


internal fun InstagramHooks.discoverLocalInstagramPlusDirectConfigBoolMethods(): List<Method> {
    val candidates = LinkedHashSet<Method>()
    val interfaceMethods = localInstagramPlusMobileConfigTypes()
        .flatMap { type -> type.declaredMethods.toList() }
        .filter(::isLocalInstagramPlusDirectMobileConfigBoolMethod)

    interfaceMethods.forEach { interfaceMethod ->
        candidates += dexBridge.findMethodsByName(
            interfaceMethod.name,
            returnType = "boolean",
            paramCount = interfaceMethod.parameterTypes.size
        )
    }

    candidates += dexBridge.findMethodsByParamTypes("boolean", "long")
    candidates += dexBridge.findMethodsByParamTypes("boolean", "long", "boolean")
    candidates += dexBridge.findMethodsByParamTypesWithWildcards("boolean", listOf(null, "long"))
    candidates += dexBridge.findMethodsByParamTypesWithWildcards("boolean", listOf(null, "long", "boolean"))

    return candidates
        .filter(::isLocalInstagramPlusDirectMobileConfigBoolMethod)
        .filter(::isLocalInstagramPlusMobileConfigOwner)
        .filterNot { method -> method.declaringClass.isInterface || Modifier.isAbstract(method.modifiers) }
        .distinctBy(::methodKey)
}


internal fun InstagramHooks.localInstagramPlusMobileConfigTypes(): List<Class<*>> {
    return listOf(
        "com.facebook.mobileconfig.factory.MobileConfigUnsafeContext",
        "X.0A4",
        "p000X.C0A4"
    ).mapNotNull { className ->
        runCatching { Class.forName(className, false, appClassLoader) }.getOrNull()
    }.distinctBy { it.name }
}


internal fun InstagramHooks.isLocalInstagramPlusMobileConfigOwner(method: Method): Boolean {
    val owner = method.declaringClass
    return localInstagramPlusMobileConfigTypes().any { type -> type.isAssignableFrom(owner) }
}


internal fun InstagramHooks.isLocalInstagramPlusDirectMobileConfigBoolMethod(method: Method): Boolean {
    if (method.returnType != java.lang.Boolean.TYPE && method.returnType != java.lang.Boolean::class.java) return false
    val params = method.parameterTypes
    if (params.isEmpty() || params.size > 3) return false
    if (params.none { it == java.lang.Long.TYPE || it == java.lang.Long::class.java }) return false
    return params.withIndex().all { (index, type) ->
        when (index) {
            0 -> type == java.lang.Long.TYPE ||
                type == java.lang.Long::class.java ||
                !type.isPrimitive
            1 -> type == java.lang.Long.TYPE ||
                type == java.lang.Long::class.java ||
                type == java.lang.Boolean.TYPE ||
                type == java.lang.Boolean::class.java
            2 -> type == java.lang.Boolean.TYPE || type == java.lang.Boolean::class.java
            else -> false
        }
    }
}


internal fun InstagramHooks.hookLocalInstagramPlusDirectConfigFlagMethods(methods: List<Method>, source: String): Int {
    if (methods.isEmpty()) return 0
    var hooked = 0
    methods.forEach { method ->
        val signature = "${methodKey(method)}:local_instagram_plus_direct_config_$source"
        if (!hookedDexMethods.add(signature)) return@forEach
        runCatching {
            method.isAccessible = true
            XposedBridge.hookMethod(
                method,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam<*>) {
                        applyLocalInstagramPlusConfigOverride(param, method, traceDirectConfig = true)
                    }
                }
            )
            hooked++
        }.onFailure { logError("Failed Local Instagram Plus direct MobileConfig bool hook $signature", it) }
    }
    return hooked
}


internal fun InstagramHooks.installLocalInstagramPlusEntrypointGateHook() {
    val cacheKey = "LocalInstagramPlusEntrypointGate_v2"
    val candidates = LinkedHashSet<Method>()
    findFirstClass("X.0LXH", "p000X.C0LXH", "X.C0LXH")?.let { gateClass ->
        candidates += gateClass.declaredMethods.filter(::isLocalInstagramPlusEntrypointGateMethod)
    }
    if (candidates.isEmpty() && InstagramDexKitCache.isCacheValid()) {
        candidates += InstagramDexKitCache.loadMethods(cacheKey, appClassLoader).orEmpty()
            .filter(::isLocalInstagramPlusEntrypointGateMethod)
    }
    if (candidates.isEmpty()) {
        val refs = (
            dexBridge.findMethodRefsUsingStrings("AURA_IG_CONTEXTUAL_DIRECT_MESSAGE_PEEK_CONTEXT_MENU_UPSELL") +
                dexBridge.findMethodRefsUsingStrings("AURA_IG_CONTEXTUAL_CUSTOM_APP_ICON_UPSELL_DIALOG") +
                dexBridge.findMethodRefsUsingStrings("AURA_IG_CONTEXTUAL_DIRECT_STORY_PEEK_CONTEXT_MENU_UPSELL")
            )
        refs.flatMap { ref -> ref.invokes }
            .mapNotNull { ref -> ref.method }
            .filter(::isLocalInstagramPlusEntrypointGateMethod)
            .forEach { method -> candidates += method }
        if (candidates.isNotEmpty()) {
            InstagramDexKitCache.saveMethods(cacheKey, candidates.toList())
        }
    }
    val methods = candidates.distinctBy(::methodKey)
    if (methods.isEmpty()) {
        logInfo("Local Instagram Plus entrypoint gate method not found")
        return
    }

    var hooked = 0
    methods.forEach { method ->
        val signature = "${methodKey(method)}:local_instagram_plus_entrypoint_gate"
        if (!hookedDexMethods.add(signature)) return@forEach
        runCatching {
            method.isAccessible = true
            XposedBridge.hookMethod(
                method,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam<*>) {
                        if (!state.localInstagramPlus && !state.hushHidePlusUpsells) return
                        val entrypoint = param.args?.firstOrNull { it is String } as? String ?: return
                        val override = LOCAL_INSTAGRAM_PLUS_ENTRYPOINT_OVERRIDES[entrypoint] ?: return
                        param.result = override
                        logLocalInstagramPlusEntrypointDecision(entrypoint, override, method)
                    }
                }
            )
            hooked++
        }.onFailure { logError("Failed Local Instagram Plus entrypoint gate hook $signature", it) }
    }
    logInfo("Installed Local Instagram Plus entrypoint gate hook(s)=$hooked")
}


internal fun InstagramHooks.installLocalInstagramPlusOfferSuppressionHooks() {
    val offerCheckCacheKey = "LocalInstagramPlusOfferCheck_v1"
    val offerBuildCacheKey = "LocalInstagramPlusOfferBuild_v1"

    val offerCheckMethods = LinkedHashSet<Method>()
    if (InstagramDexKitCache.isCacheValid()) {
        offerCheckMethods += InstagramDexKitCache.loadMethods(offerCheckCacheKey, appClassLoader).orEmpty()
            .filter(::isLocalInstagramPlusOfferCheckMethod)
    }
    if (offerCheckMethods.isEmpty()) {
        val found = dexBridge.findMethodsUsingStrings("eligibility_decision", "server_unavailable")
            .filter(::isLocalInstagramPlusOfferCheckMethod)
            .distinctBy(::methodKey)
        if (found.isNotEmpty()) {
            InstagramDexKitCache.saveMethods(offerCheckCacheKey, found)
            offerCheckMethods += found
        }
    }

    var checkHooked = 0
    offerCheckMethods.forEach { method ->
        val signature = "${methodKey(method)}:local_instagram_plus_offer_check"
        if (!hookedDexMethods.add(signature)) return@forEach
        runCatching {
            method.isAccessible = true
            XposedBridge.hookMethod(
                method,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam<*>) {
                        if (!state.localInstagramPlus && !state.hushHidePlusUpsells) return
                        param.result = false
                    }
                }
            )
            checkHooked++
        }.onFailure { logError("Failed Local Instagram Plus offer check hook $signature", it) }
    }

    val offerBuildMethods = LinkedHashSet<Method>()
    if (InstagramDexKitCache.isCacheValid()) {
        offerBuildMethods += InstagramDexKitCache.loadMethods(offerBuildCacheKey, appClassLoader).orEmpty()
            .filter(::isLocalInstagramPlusOfferBuildMethod)
    }
    if (offerBuildMethods.isEmpty()) {
        val batchClasses = dexBridge.findMethodsUsingStrings("MetaSubsEntrypointExperienceBatchQuery")
            .map { it.declaringClass }
            .distinct()
        val found = batchClasses.flatMap { cls -> cls.declaredMethods.toList() }
            .filter(::isLocalInstagramPlusOfferBuildMethod)
            .distinctBy(::methodKey)
        if (found.isNotEmpty()) {
            InstagramDexKitCache.saveMethods(offerBuildCacheKey, found)
            offerBuildMethods += found
        }
    }

    var buildHooked = 0
    offerBuildMethods.forEach { method ->
        val signature = "${methodKey(method)}:local_instagram_plus_offer_build"
        if (!hookedDexMethods.add(signature)) return@forEach
        runCatching {
            method.isAccessible = true
            XposedBridge.hookMethod(
                method,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam<*>) {
                        if (!state.localInstagramPlus && !state.hushHidePlusUpsells) return
                        param.result = null
                    }
                }
            )
            buildHooked++
        }.onFailure { logError("Failed Local Instagram Plus offer build hook $signature", it) }
    }

    logInfo("Installed Local Instagram Plus offer suppression hooks check=$checkHooked build=$buildHooked")
}


internal fun InstagramHooks.isLocalInstagramPlusOfferCheckMethod(method: Method): Boolean {
    if (!Modifier.isStatic(method.modifiers)) return false
    if (method.returnType != java.lang.Boolean.TYPE && method.returnType != java.lang.Boolean::class.java) return false
    val firstParam = method.parameterTypes.firstOrNull() ?: return false
    return firstParam.name == "com.instagram.common.session.UserSession" ||
        firstParam.simpleName == "UserSession"
}


internal fun InstagramHooks.isLocalInstagramPlusOfferBuildMethod(method: Method): Boolean {
    if (!Modifier.isStatic(method.modifiers)) return false
    if (method.returnType.isPrimitive || method.returnType == Any::class.java) return false
    return method.parameterTypes.any { paramType ->
        paramType.name == "com.meta.foa.subs.entrypointexperience.MetaSubsEntrypointExperienceSnapshot" ||
            paramType.simpleName.contains("MetaSubsEntrypointExperienceSnapshot")
    }
}


internal fun InstagramHooks.isLocalInstagramPlusEntrypointGateMethod(method: Method): Boolean {
    return Modifier.isStatic(method.modifiers) &&
        (method.returnType == java.lang.Boolean.TYPE || method.returnType == java.lang.Boolean::class.java) &&
        method.parameterTypes.size == 2 &&
        method.parameterTypes[1] == String::class.java
}


internal fun InstagramHooks.logLocalInstagramPlusEntrypointDecision(entrypoint: String, value: Boolean, method: Method) {
    val key = "entrypoint:$entrypoint:$value"
    val now = SystemClock.elapsedRealtime()
    val previous = localPlusConfigLogTimes[key] ?: 0L
    if (now - previous < 10_000L) return
    localPlusConfigLogTimes[key] = now
    if (localPlusConfigLogTimes.size > 180) localPlusConfigLogTimes.clear()
    logInfo(
        "Local Instagram Plus entrypoint override entrypoint=$entrypoint value=$value " +
            "method=${method.declaringClass.name}.${method.name}"
    )
}


internal fun InstagramHooks.installLocalInstagramPlusConfigFlagHook() {
    val cacheKey = "LocalInstagramPlusMobileConfigBool_v1"
    val cached = if (InstagramDexKitCache.isCacheValid()) {
        InstagramDexKitCache.loadMethods(cacheKey, appClassLoader).orEmpty()
            .filter(::isLocalInstagramPlusMobileConfigBoolMethod)
    } else {
        emptyList()
    }

    if (cached.isNotEmpty()) {
        val hooked = hookLocalInstagramPlusConfigFlagMethods(cached, "cached")
        if (hooked > 0) {
            logInfo("Installed Local Instagram Plus config bool hook(s)=$hooked source=cached candidates=${cached.size}")
            return
        }
        logInfo("Local Instagram Plus cached config bool candidates did not hook; retrying DexKit discovery")
    }

    val discovered = discoverLocalInstagramPlusConfigBoolMethods()
    if (discovered.isNotEmpty()) InstagramDexKitCache.saveMethods(cacheKey, discovered)
    val hooked = hookLocalInstagramPlusConfigFlagMethods(discovered, "dex")
    if (hooked > 0) {
        logInfo("Installed Local Instagram Plus config bool hook(s)=$hooked source=dex candidates=${discovered.size}")
    } else {
        logInfo("Local Instagram Plus config bool getter not found")
    }
}


internal fun InstagramHooks.discoverLocalInstagramPlusConfigBoolMethods(): List<Method> {
    val candidates = LinkedHashSet<Method>()
    dexBridge.findMethodsUsingStrings("__fbt_null__")
        .filter { method ->
            method.returnType == String::class.java &&
                method.parameterTypes.isNotEmpty()
        }
        .forEach { stringMethod ->
            val wrapperType = stringMethod.parameterTypes.firstOrNull() ?: return@forEach
            stringMethod.declaringClass.declaredMethods
                .filter { method -> isLocalInstagramPlusMobileConfigBoolMethod(method, wrapperType) }
                .forEach { candidates += it }
        }
    return candidates.distinctBy(::methodKey)
}


internal fun InstagramHooks.isLocalInstagramPlusMobileConfigBoolMethod(method: Method): Boolean {
    return (method.returnType == java.lang.Boolean.TYPE || method.returnType == java.lang.Boolean::class.java) &&
        method.parameterTypes.size == 3 &&
        method.parameterTypes.any { it == java.lang.Long.TYPE || it == java.lang.Long::class.java }
}


internal fun InstagramHooks.isLocalInstagramPlusMobileConfigBoolMethod(method: Method, wrapperType: Class<*>): Boolean {
    return isLocalInstagramPlusMobileConfigBoolMethod(method) &&
        method.parameterTypes.firstOrNull() == wrapperType
}


internal fun InstagramHooks.hookLocalInstagramPlusConfigFlagMethods(methods: List<Method>, source: String): Int {
    if (methods.isEmpty()) return 0
    var hooked = 0
    methods.forEach { method ->
        val signature = "${methodKey(method)}:local_instagram_plus_config_$source"
        if (!hookedDexMethods.add(signature)) return@forEach
        runCatching {
            method.isAccessible = true
            XposedBridge.hookMethod(
                method,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam<*>) {
                        applyLocalInstagramPlusConfigOverride(param, method, traceDirectConfig = false)
                    }
                }
            )
            hooked++
        }.onFailure { logError("Failed Local Instagram Plus config bool hook $signature", it) }
    }
    return hooked
}


internal fun InstagramHooks.applyLocalInstagramPlusConfigOverride(
    param: XC_MethodHook.MethodHookParam<*>,
    method: Method,
    traceDirectConfig: Boolean
) {
    val specifier = param.args?.firstOrNull { arg -> arg is Long } as? Long ?: return
    InstagramHushGramHooks.resolveBoolConfigOverride(specifier)?.let { override ->
        param.result = override
        logInstagramRawConfigDecision("hushgram", specifier, override, method)
        return
    }
    if (state.restoreOldPostReelContextMenu) {
        RESTORE_OLD_CONTEXT_MENU_BOOL_OVERRIDES[specifier]?.let { override ->
            param.result = override
            logInstagramRawConfigDecision("old_context_menu", specifier, override, method)
            return
        }
    }
    if (!state.localInstagramPlus) return
    LOCAL_INSTAGRAM_PLUS_RAW_BOOL_OVERRIDES[specifier]?.let { override ->
        param.result = override
        logInstagramRawConfigDecision("local_instagram_plus", specifier, override, method)
        return
    }
    val configId = localInstagramPlusConfigId(specifier) ?: return
    val override = LOCAL_INSTAGRAM_PLUS_BOOL_OVERRIDES[configId]
    if (override == null) {
        if (traceDirectConfig) logLocalInstagramPlusDirectConfigTrace(configId, specifier, method)
        logLocalInstagramPlusConfigObserved(configId, specifier, method)
        return
    }
    param.result = override
    logLocalInstagramPlusConfigDecision(configId, specifier, override, method)
}


internal fun InstagramHooks.logInstagramRawConfigDecision(feature: String, specifier: Long, value: Boolean, method: Method) {
    val key = "$feature:$specifier:$value"
    val now = SystemClock.elapsedRealtime()
    val previous = localPlusConfigLogTimes[key] ?: 0L
    if (now - previous < 10_000L) return
    localPlusConfigLogTimes[key] = now
    if (localPlusConfigLogTimes.size > 180) localPlusConfigLogTimes.clear()
    logInfo(
        "Instagram raw config override feature=$feature specifier=$specifier value=$value " +
            "method=${method.declaringClass.name}.${method.name}"
    )
}


internal fun InstagramHooks.localInstagramPlusConfigId(specifier: Long): String? {
    localPlusConfigIdCache[specifier]?.let { return it }
    val universeId = decodeMobileConfigUniverseId(specifier) ?: return null
    val shifted = specifier ushr 16
    val wideParam = ((specifier ushr 62) and 1L) == 1L
    val paramId = if (wideParam) shifted and 0xffffL else shifted and 0xfffL
    val configId = "$universeId::$paramId"
    if (localPlusConfigIdCache.size > 768) localPlusConfigIdCache.clear()
    localPlusConfigIdCache[specifier] = configId
    return configId
}


internal fun InstagramHooks.decodeMobileConfigUniverseId(specifier: Long): String? {
    val method = mobileConfigUniverseIdMethod ?: findMobileConfigUniverseIdMethod()
    if (method == null) {
        if (!mobileConfigUniverseIdMethodMissing) {
            mobileConfigUniverseIdMethodMissing = true
            logInfo("Local Instagram Plus config decoder helper not found")
        }
        return null
    }
    return runCatching {
        (method.invoke(null, specifier) as? Number)?.toInt()?.toString()
    }.onFailure {
        logError("Local Instagram Plus config decoder failed", it)
    }.getOrNull()
}


internal fun InstagramHooks.findMobileConfigUniverseIdMethod(): Method? {
    if (mobileConfigUniverseIdMethodMissing) return null
    listOf("X.07wW", "p000X.C07wW", "X.08Bd", "p000X.C08Bd", "X.05TE", "p000X.C05TE", "X.0B3D", "p000X.C0B3D").forEach { className ->
        runCatching {
            val cls = Class.forName(className, false, appClassLoader)
            cls.declaredMethods.firstOrNull { method ->
                method.name == "A00" &&
                    method.parameterTypes.size == 1 &&
                    method.parameterTypes[0] == java.lang.Long.TYPE &&
                    (method.returnType == java.lang.Integer.TYPE || method.returnType == java.lang.Integer::class.java)
            }?.let { method ->
                method.isAccessible = true
                mobileConfigUniverseIdMethod = method
                logInfo("Local Instagram Plus config decoder helper=$className.${method.name}")
                return method
            }
        }
    }
    mobileConfigUniverseIdMethodMissing = true
    return null
}


internal fun InstagramHooks.logLocalInstagramPlusConfigDecision(configId: String, specifier: Long, value: Boolean, method: Method) {
    val key = "$configId:$value"
    val now = SystemClock.elapsedRealtime()
    val previous = localPlusConfigLogTimes[key] ?: 0L
    if (now - previous < 10_000L) return
    localPlusConfigLogTimes[key] = now
    if (localPlusConfigLogTimes.size > 160) localPlusConfigLogTimes.clear()
    logInfo(
        "Local Instagram Plus config override id=$configId value=$value specifier=$specifier " +
            "method=${method.declaringClass.name}.${method.name}"
    )
}


internal fun InstagramHooks.logLocalInstagramPlusDirectConfigTrace(configId: String, specifier: Long, method: Method) {
    if (!localPlusDirectConfigTraceLogTimes.containsKey(configId) && localPlusDirectConfigTraceLogTimes.size >= 60) return
    val now = SystemClock.elapsedRealtime()
    val previous = localPlusDirectConfigTraceLogTimes[configId] ?: 0L
    if (now - previous < 60_000L) return
    localPlusDirectConfigTraceLogTimes[configId] = now
    logInfo(
        "Local Instagram Plus direct config trace id=$configId specifier=$specifier noOverride=true " +
            "method=${method.declaringClass.name}.${method.name}"
    )
}


internal fun InstagramHooks.logLocalInstagramPlusConfigObserved(configId: String, specifier: Long, method: Method) {
    val universe = configId.substringBefore("::")
    if (!LOCAL_INSTAGRAM_PLUS_CONFIG_UNIVERSES.contains(universe)) return
    val now = SystemClock.elapsedRealtime()
    val previous = localPlusObservedConfigLogTimes[configId] ?: 0L
    if (now - previous < 30_000L) return
    localPlusObservedConfigLogTimes[configId] = now
    if (localPlusObservedConfigLogTimes.size > 120) localPlusObservedConfigLogTimes.clear()
    logInfo(
        "Local Instagram Plus config observed id=$configId specifier=$specifier noOverride=true " +
            "method=${method.declaringClass.name}.${method.name}"
    )
}

