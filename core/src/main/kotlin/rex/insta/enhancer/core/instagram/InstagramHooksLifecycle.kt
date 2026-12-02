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



internal fun InstagramHooks.installScreenshotAndWindowHooks() {
    val hook = object : XC_MethodHook() {
        override fun beforeHookedMethod(param: MethodHookParam<*>) {
            if (!state.allowScreenshots) return
            val flags = param.args.getOrNull(0) as? Int ?: return
            if ((flags and WindowManager.LayoutParams.FLAG_SECURE) != 0) {
                if (param.method.name == "addFlags") {
                    param.args[0] = flags and WindowManager.LayoutParams.FLAG_SECURE.inv()
                } else if (param.args.size >= 2) {
                    val mask = param.args[1] as? Int ?: return
                    param.args[0] = flags and WindowManager.LayoutParams.FLAG_SECURE.inv()
                    param.args[1] = mask and WindowManager.LayoutParams.FLAG_SECURE.inv()
                }
                logInfo("Stripped Instagram secure screenshot flag")
            }
        }
    }
    runSafe("Window screenshot hooks") {
        XposedBridge.hookAllMethods(Window::class.java, "addFlags", hook)
        XposedBridge.hookAllMethods(Window::class.java, "setFlags", hook)
    }
}


internal fun InstagramHooks.installActivityHooks() {
    if (!activityHooksInstalled.compareAndSet(false, true)) return
    runSafe("Activity lifecycle hooks") {
        fun applyMonetActivity(activity: Activity) {
            currentActivity = activity
            activeActivities.add(activity)
            rememberInstagramFragmentActivity(activity)
            return
            refreshMonetPalette(activity)
            applyMonetToActivity(activity)
        }
        val monetActivityHook = object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam<*>) {
                applyMonetActivity(param.thisObject as? Activity ?: return)
            }
        }
        XposedBridge.hookAllMethods(
            Activity::class.java,
            "onCreate",
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam<*>) {
                    val activity = param.thisObject as? Activity ?: return
                    rememberInstagramFragmentActivity(activity)
                    maybeHandleDevOptionsIntent(activity, activity.intent, "onCreate")
                }

                override fun afterHookedMethod(param: MethodHookParam<*>) {
                    val activity = param.thisObject as? Activity ?: return
                    currentActivity = activity
                    rememberInstagramFragmentActivity(activity)
                    maybeOpenPendingDevOptions(activity, "onCreate")
                }
            }
        )
        XposedBridge.hookAllMethods(
            Activity::class.java,
            "onResume",
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam<*>) {
                    val activity = param.thisObject as? Activity ?: return
                    currentActivity = activity
                    rememberInstagramFragmentActivity(activity)
                    maybeHandleDevOptionsIntent(activity, activity.intent, "onResume")
                    maybeOpenPendingDevOptions(activity, "onResume")
                    applySmoothActivityTuning(activity)
                    activity.window?.decorView?.postDelayed({ applySmoothActivityTuning(activity) }, 750L)
                    if (state.allowScreenshots) activity.window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                    rememberRoot(activity.window?.decorView)
                    if (false) {
                        refreshMonetPalette(activity)
                        applyMonetToActivity(activity)
                    }
                    refreshActivity(activity, "onResume")
                    wireInstagramEntryPoints(activity)
                    maybeProbeInstantUploadButton(activity, 40L, 120L, 260L, 520L, 900L, 1_450L)
                    applyGhostIndicator(activity)
                    applyCaptureOverlay(activity)
                    clickDefaultNavigationTab(activity)
                    activity.window?.decorView?.postDelayed({
                        InstagramFeatureStatus.maybeShowLoadedToast(activity, state)
                    }, 1_500L)
                }
            }
        )
        listOf("onStart", "onPostResume", "onAttachedToWindow", "setContentView").forEach { methodName ->
            runCatching { XposedBridge.hookAllMethods(Activity::class.java, methodName, monetActivityHook) }
        }
        XposedBridge.hookAllMethods(
            Activity::class.java,
            "onNewIntent",
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam<*>) {
                    val activity = param.thisObject as? Activity ?: return
                    currentActivity = activity
                    rememberInstagramFragmentActivity(activity)
                    maybeHandleDevOptionsIntent(activity, param.args.firstOrNull() as? Intent, "onNewIntent")
                    maybeOpenPendingDevOptions(activity, "onNewIntent")
                }
            }
        )
        XposedBridge.hookAllMethods(
            Activity::class.java,
            "onWindowFocusChanged",
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam<*>) {
                    if (param.args.firstOrNull() != true) return
                    val activity = param.thisObject as? Activity ?: return
                    applySmoothActivityTuning(activity)
                    applyMonetActivity(activity)
                    maybeProbeInstantUploadButton(activity, 40L, 140L, 320L, 700L, 1_200L)
                }
            }
        )
        XposedBridge.hookAllMethods(
            Activity::class.java,
            "dispatchTouchEvent",
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam<*>) {
                    val activity = param.thisObject as? Activity ?: return
                    val event = param.args.firstOrNull() as? MotionEvent ?: return
                    noteInputScrollBusy(event)
                    if (ENABLE_FLICK_PERF_DIAGNOSTICS) rememberFlickPerfDispatchStart(event)
                    val purrfectStartedNanos = if (ENABLE_FLICK_PERF_DIAGNOSTICS) {
                        SystemClock.elapsedRealtimeNanos()
                    } else {
                        0L
                    }
                    try {
                        val action = event.actionMasked
                        val root = activity.window?.decorView
                        if (action == MotionEvent.ACTION_MOVE) {
                            if (isDirectMessageAutoscrollPreventionEnabled() &&
                                hasActiveDirectMessageAutoscrollGuard()
                            ) {
                                releaseDirectMessageAutoscrollFromRootTouch(root, event)
                            }
                            return
                        }
                        if (action == MotionEvent.ACTION_DOWN ||
                            action == MotionEvent.ACTION_UP ||
                            action == MotionEvent.ACTION_CANCEL
                        ) {
                            updateDmTouchDispatchHooksForRoot(root, "activity-touch")
                        }
                        if (isDirectMessageAutoscrollPreventionEnabled()) {
                            when (action) {
                                MotionEvent.ACTION_DOWN -> if (dmDirectSurfaceActive || dmMessageListViewRef?.get()?.isShown == true) {
                                    noteDirectMessageListUserTouchFromRoot(root, event)
                                }
                                MotionEvent.ACTION_MOVE -> if (hasActiveDirectMessageAutoscrollGuard()) {
                                    releaseDirectMessageAutoscrollFromRootTouch(root, event)
                                }
                            }
                        }
                        rememberStoryShareTouch(activity, event)
                        if (action == MotionEvent.ACTION_DOWN) {
                            rememberInstagramSoundTouchDown(event)
                        } else if (action == MotionEvent.ACTION_UP) {
                            rememberManualInstagramSoundMuteFromTouch(event)
                        }
                        if (action == MotionEvent.ACTION_DOWN) {
                            rememberDmPotentialLongPressTouchPoint(event)
                            rememberDmMessageActionRootTouchPoint(root, event)
                        }
                        if (action == MotionEvent.ACTION_UP) {
                            if (shouldHandleInstantUploadTouch(activity)) {
                                hideInstantUploadOnShelfTap(activity, event)
                                maybeProbeInstantUploadButton(activity, 60L, 180L, 420L, 900L, 1_800L, 3_000L)
                            }
                            if (hasCachedDirectTouchSurface()) handleNativeDmUnsendActivityTouch(activity, event)
                        }
                        if (handleUploadTouch(activity, event)) {
                            flickPerfActivityClaimedBy = "dm-upload-touch"
                            param.result = true
                        }
                    } finally {
                        if (ENABLE_FLICK_PERF_DIAGNOSTICS) {
                            flickPerfPurrfectBeforeNanos.set(SystemClock.elapsedRealtimeNanos() - purrfectStartedNanos)
                        }
                    }
                }

                override fun afterHookedMethod(param: MethodHookParam<*>) {
                    if (!ENABLE_FLICK_PERF_DIAGNOSTICS) return
                    val activity = param.thisObject as? Activity ?: return
                    val event = param.args.firstOrNull() as? MotionEvent ?: return
                    finishFlickPerfActivityDispatch(activity, event, param.result == true)
                }
            }
        )
        XposedBridge.hookAllMethods(
            Activity::class.java,
            "dispatchKeyEvent",
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam<*>) {
                    val activity = param.thisObject as? Activity ?: return
                    val event = param.args.firstOrNull() as? KeyEvent ?: return
                    if (event.action == KeyEvent.ACTION_UP && event.keyCode == KeyEvent.KEYCODE_BACK) {
                        logInstantUploadDebug("back-key-before-restore", activity)
                        restoreInstantUploadWithFirstOpenPass(activity)
                    }
                }
            }
        )
        runCatching {
            XposedBridge.hookAllMethods(
                Activity::class.java,
                "onBackPressed",
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam<*>) {
                        val activity = param.thisObject as? Activity ?: return
                        logInstantUploadDebug("onBackPressed-after-before-restore", activity)
                        restoreInstantUploadWithFirstOpenPass(activity)
                    }
                }
            )
        }
        XposedBridge.hookAllMethods(
            Instrumentation::class.java,
            "callActivityOnPause",
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam<*>) {
                    val throwable = param.throwable ?: return
                    val activity = param.args.firstOrNull() as? Activity ?: return
                    if (!shouldSuppressDmModalPauseCrash(activity, throwable)) return
                    logInfo("Suppressed Instagram DM modal pause crash after custom action")
                    param.throwable = null
                }
            }
        )
        listOf("callActivityOnStop", "callActivityOnDestroy").forEach { methodName ->
            runCatching {
                XposedBridge.hookAllMethods(
                    Instrumentation::class.java,
                    methodName,
                    object : XC_MethodHook() {
                        override fun afterHookedMethod(param: MethodHookParam<*>) {
                            val throwable = param.throwable ?: return
                            val activity = param.args.firstOrNull() as? Activity ?: return
                            if (!shouldSuppressDmModalPauseCrash(activity, throwable)) return
                            logInfo("Suppressed Instagram DM modal ${methodName.removePrefix("callActivityOn").lowercase(Locale.US)} crash after custom action")
                            param.throwable = null
                        }
                    }
                )
            }
        }
        XposedBridge.hookAllMethods(
            Activity::class.java,
            "onDestroy",
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam<*>) {
                    val activity = param.thisObject as? Activity
                    quickToggleButtons.remove(activity)
                    activity?.let {
                        captureOverlayStates.remove(it)?.remove()
                        if (currentActivity == it) currentActivity = null
                        activeActivities.remove(it)
                    }
                }
            }
        )
        XposedBridge.hookAllMethods(
            Activity::class.java,
            "onActivityResult",
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam<*>) {
                    val requestCode = param.args.getOrNull(0) as? Int ?: return
                    if (requestCode == REQUEST_PICK_INSTANT_IMAGE) {
                        if (!state.enableUploadInstantsFromGallery) return
                        val activity = param.thisObject as? Activity ?: return
                        val resultCode = param.args.getOrNull(1) as? Int ?: Activity.RESULT_CANCELED
                        val data = param.args.getOrNull(2) as? Intent
                        handlePickedInstantImage(activity, resultCode, data)
                        param.result = null
                        return
                    }
                    if (!state.enableDmAnyFileUpload) return
                    if (requestCode != REQUEST_PICK_ANY_FILE) return
                    val activity = param.thisObject as? Activity ?: return
                    val resultCode = param.args.getOrNull(1) as? Int ?: Activity.RESULT_CANCELED
                    val data = param.args.getOrNull(2) as? Intent
                    handlePickedAnyFile(activity, resultCode, data)
                    param.result = null
                }
            }
        )
    }
}


internal fun InstagramHooks.applySmoothActivityTuning(activity: Activity) {
    runCatching {
        val window = activity.window ?: return@runCatching
        val display = activity.display
        val fastestMode = display?.supportedModes?.maxByOrNull { it.refreshRate }
        val maxRefreshRate = fastestMode?.refreshRate ?: 120f
        window.attributes = window.attributes.apply {
            if (fastestMode != null) preferredDisplayModeId = fastestMode.modeId
            preferredRefreshRate = maxRefreshRate.coerceAtLeast(90f)
            flags = flags or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED
        }
        applyMaximumViewFrameRate(window.decorView, maxRefreshRate.coerceAtLeast(90f))
    }
}


internal fun InstagramHooks.applyMaximumViewFrameRate(view: View?, refreshRate: Float) {
    if (view == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
    runCatching {
        View::class.java
            .getMethod("setFrameRate", java.lang.Float.TYPE, java.lang.Integer.TYPE)
            .invoke(view, refreshRate, 0)
    }
}


internal fun InstagramHooks.installViewHooks() {
    if (!viewHooksInstalled.compareAndSet(false, true)) return
    val attachHook = object : XC_MethodHook() {
        override fun afterHookedMethod(param: MethodHookParam<*>) {
            val view = param.thisObject as? View ?: return
            if (shouldBypassGlobalViewHookForScroll(view)) {
                applyExplicitHiddenUiFast(view, "attach-scroll")
                return
            }
            rememberRoot(view)
            processView(view, "attach")
        }
    }
    runSafe("View hooks") {
        XposedBridge.hookAllMethods(View::class.java, "onAttachedToWindow", attachHook)
        XposedBridge.hookAllMethods(
            ViewGroup::class.java,
            "addView",
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam<*>) {
                    val child = param.args.firstOrNull { it is View } as? View ?: return
                    if (shouldBypassGlobalViewHookForScroll(child)) {
                        applyExplicitHiddenUiFast(child, "addView-scroll")
                        return
                    }
                    processView(child, "addView")
                    (param.thisObject as? View)?.let { parent ->
                        maybeScheduleStoryRingPassForAddedView(parent, child)
                        if (state.isAdBlockEnabled) hideSponsoredSurfaceIfNeeded(parent)
                        if (state.enableStoryTrayLongPressActions) maybeInjectStoryTrayActionsIntoNativeMenu(parent)
                        if (state.enableProfileDownload && suppressProfileActionBarChildHook.get() != true && parent is ViewGroup && isProfileShareCardFast(parent)) {
                            scheduleProfileCardInjection(parent, 64L)
                        }
                    }
                }
            }
        )
        XposedBridge.hookAllMethods(
            ViewStub::class.java,
            "inflate",
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam<*>) {
                    (param.result as? View)?.let { view ->
                        if (shouldBypassGlobalViewHookForScroll(view)) {
                            applyExplicitHiddenUiFast(view, "inflate-scroll")
                        } else {
                            processView(view, "inflate")
                        }
                    }
                }
            }
        )
        XposedBridge.hookAllMethods(
            ViewGroup::class.java,
            "onViewAdded",
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam<*>) {
                    if (!state.enableProfileDownload || suppressProfileActionBarChildHook.get() == true) return
                    val parent = param.thisObject as? ViewGroup ?: return
                    ensureProfileResourceIds(parent.context)
                    if (isProfileShareCardFast(parent)) scheduleProfileCardInjection(parent, 64L)
                }
            }
        )
        XposedBridge.hookAllMethods(
            ViewGroup::class.java,
            "removeAllViews",
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam<*>) {
                    if (!state.enableProfileDownload || suppressProfileActionBarChildHook.get() == true) return
                    val parent = param.thisObject as? ViewGroup ?: return
                    ensureProfileResourceIds(parent.context)
                    if (isProfileShareCardFast(parent)) scheduleProfileCardInjection(parent, 96L)
                }
            }
        )
        if (hiddenUiCallbackHooksInstalled.compareAndSet(false, true)) {
            XposedBridge.hookAllMethods(
                View::class.java,
                "setVisibility",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam<*>) {
                        if (hiddenUiInternalChange.get() == true) return
                        val view = param.thisObject as? View ?: return
                        if (!needsHiddenUiCallbackWork(view)) return
                        if (shouldEnforceHiddenUiView(view)) {
                            rememberHiddenUiState(view)
                            param.args[0] = View.GONE
                        } else if (hasAnyViewHideRule() && shouldHideView(view)) {
                            rememberHiddenUiState(view)
                            param.args[0] = View.GONE
                        }
                    }
                }
            )
            XposedBridge.hookAllMethods(
                View::class.java,
                "setAlpha",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam<*>) {
                        if (hiddenUiInternalChange.get() == true) return
                        val view = param.thisObject as? View ?: return
                        if (!needsHiddenUiCallbackWork(view)) return
                        if (shouldEnforceHiddenUiView(view)) {
                            rememberHiddenUiState(view)
                            param.args[0] = 0f
                        } else if (hasAnyViewHideRule() && shouldHideView(view)) {
                            rememberHiddenUiState(view)
                            param.args[0] = 0f
                        }
                    }
                }
            )
            XposedBridge.hookAllMethods(
                View::class.java,
                "setEnabled",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam<*>) {
                        if (hiddenUiInternalChange.get() == true) return
                        val view = param.thisObject as? View ?: return
                        if (!needsHiddenUiCallbackWork(view)) return
                        if (shouldEnforceHiddenUiView(view)) {
                            rememberHiddenUiState(view)
                            param.args[0] = false
                        } else if (hasAnyViewHideRule() && shouldHideView(view)) {
                            rememberHiddenUiState(view)
                            param.args[0] = false
                        }
                    }
                }
            )
            XposedBridge.hookAllMethods(
                View::class.java,
                "setClickable",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam<*>) {
                        if (hiddenUiInternalChange.get() == true) return
                        val view = param.thisObject as? View ?: return
                        if (!needsHiddenUiCallbackWork(view)) return
                        if (shouldEnforceHiddenUiView(view)) {
                            rememberHiddenUiState(view)
                            param.args[0] = false
                        } else if (hasAnyViewHideRule() && shouldHideView(view)) {
                            rememberHiddenUiState(view)
                            param.args[0] = false
                        }
                    }
                }
            )
            XposedBridge.hookAllMethods(
                View::class.java,
                "setLayoutParams",
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam<*>) {
                        if (hiddenUiInternalChange.get() == true) return
                        val view = param.thisObject as? View ?: return
                        if (!needsHiddenUiCallbackWork(view)) return
                        if (shouldEnforceHiddenUiView(view)) {
                            rememberHiddenUiState(view)
                            forceHiddenUiView(view)
                        } else if (hasAnyViewHideRule() && shouldHideView(view)) {
                            rememberHiddenUiState(view)
                            forceHiddenLayout(view)
                        }
                    }
                }
            )
            listOf("setPadding", "setPaddingRelative").forEach { methodName ->
                XposedBridge.hookAllMethods(
                    View::class.java,
                    methodName,
                    object : XC_MethodHook() {
                        override fun afterHookedMethod(param: MethodHookParam<*>) {
                            if (hiddenUiInternalChange.get() == true) return
                            val view = param.thisObject as? View ?: return
                            if (!needsHiddenUiCallbackWork(view)) return
                            enforceComposerUiAdjustment(view)
                        }
                    }
                )
            }
        }
        XposedBridge.hookAllMethods(
            View::class.java,
            "performLongClick",
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam<*>) {
                    val view = param.thisObject as? View ?: return
                    rememberKeepUnsentActionRowFromLongClick(view)
                    rememberDmMessageActionLongPress(view, "performLongClick")
                    if (handleUploadLongPress(view) || handleInstantUploadClick(view) || handleInstantDownloadClick(view) || handleDirectSeenLongPress(view) || handleEntryPointLongPress(view) || handleStoryTrayLongPress(view) || handleCopyLongPress(view) || handleCaptureLongPress(view)) {
                        param.result = true
                    }
                }
            }
        )
        XposedBridge.hookAllMethods(
            View::class.java,
            "performClick",
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam<*>) {
                    val view = param.thisObject as? View ?: return
                    rememberManualInstagramSoundMute(view)
                    noteDirectComposerSendClick(view)
                    if (handleUploadClick(view) || handleInstantUploadClick(view) || handleInstantDownloadClick(view) || handleCopyBioMenuClick(view)) param.result = true
                    if (handleDmMessageActionOverlayClick(view)) param.result = true
                }

                override fun afterHookedMethod(param: MethodHookParam<*>) {
                    val view = param.thisObject as? View ?: return
                    handleDmMessageActionOverlayClick(view)
                }
            }
        )
        XposedBridge.hookAllMethods(
            View::class.java,
            "setContentDescription",
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam<*>) {
                    val view = param.thisObject as? View ?: return
                    if (shouldBypassGlobalViewHookForScroll(view)) return
                    val description = param.args.firstOrNull()?.toString()?.trim()?.lowercase(Locale.US) ?: return
                    when (description) {
                        "turn sound on" -> {
                            soundOffControlViews.remove(view)
                            maybeAutoEnableInstagramSound(view)
                        }
                        "turn sound off" -> rememberVisibleSoundOffControl(view, "content-description")
                    }
                }
            }
        )
        updateDmTouchDispatchHooksForRoot(currentActivity?.window?.decorView, "view-hooks-init")
    }
}


internal fun InstagramHooks.needsDmTouchDispatchHooks(current: InstagramFeatureState = state): Boolean =
    current.enableDmContextMenuOptions ||
        current.keepUnsentMessages


internal fun InstagramHooks.updateDmTouchDispatchHooksForRoot(root: View?, reason: String) {
    val current = state
    if (!needsDmTouchDispatchHooks(current)) {
        uninstallDmTouchDispatchHooks("$reason:disabled")
        return
    }
    val base = root?.rootView ?: root
    if (base == null) {
        uninstallDmTouchDispatchHooks("$reason:no-root")
        return
    }
    if (reason == "activity-touch" && dmTouchDispatchHooksInstalled) {
        uninstallDmTouchDispatchHooks("$reason:cleanup")
        return
    }
    val allowOverlayScan = reason == "direct-view" || dmTouchDispatchHooksInstalled
    if (shouldInstallDmTouchDispatchHooksForRoot(base, current, allowOverlayScan)) {
        installDmTouchDispatchHooks("$reason:message-actions")
    } else {
        uninstallDmTouchDispatchHooks("$reason:no-message-actions")
    }
}


internal fun InstagramHooks.maybeActivateDmTouchDispatchHooksFromView(view: View, current: InstagramFeatureState) {
    if (!needsDmTouchDispatchHooks(current)) return
    val root = view.rootView ?: view
    if (dmTouchDispatchHooksInstalled && hasRecentDmTouchHookSurface(root)) return
    if (!isPotentialDmTouchHookMarker(view)) return
    updateDmTouchDispatchHooksForRoot(view.rootView ?: view, "direct-view")
}


internal fun InstagramHooks.shouldInstallDmTouchDispatchHooksForRoot(
    root: View,
    current: InstagramFeatureState,
    allowOverlayScan: Boolean
): Boolean {
    if (!needsDmTouchDispatchHooks(current)) return false
    if (hasRecentDmTouchHookSurface(root)) return true
    if (!allowOverlayScan) return false
    return rootContainsActiveDmMessageActionsOverlay(root) || hasPurrfectDmActionRowsVisible(root)
}


internal fun InstagramHooks.hasRecentDmTouchHookSurface(root: View?, maxAgeMs: Long = 420L): Boolean {
    val base = root?.rootView ?: root ?: return false
    val now = SystemClock.uptimeMillis()
    if (dmOverlayRootRef?.get() === base &&
        now - dmOverlayRootCheckAtMs in 0L..maxAgeMs &&
        dmOverlayRootActive
    ) {
        return true
    }
    if (dmActiveOverlayRootRef?.get() === base &&
        now - dmActiveOverlayCheckAtMs in 0L..maxAgeMs &&
        dmActiveOverlayVisibleCached
    ) {
        return true
    }
    if (dmPurrfectRowsRootRef?.get() === base &&
        now - dmPurrfectRowsCheckAtMs in 0L..maxAgeMs &&
        dmPurrfectRowsVisibleCached
    ) {
        return true
    }
    return false
}


internal fun InstagramHooks.isPotentialDmTouchHookMarker(view: View): Boolean {
    val id = view.id
    if (id != View.NO_ID && id != 0) {
        val name = resourceEntryName(view).orEmpty().lowercase(Locale.US)
        if (name == "context_menu" ||
            name == "message_actions_fragment" ||
            name == "message_actions_container" ||
            name.contains("message_actions") ||
            name.contains("context_menu")
        ) {
            return true
        }
    }
    if (view is TextView && actionFromDmCustomLabel(view.text?.toString()) >= 0) return true
    val cls = view.javaClass.name.lowercase(Locale.US)
    return cls.contains("popupdecorview") ||
        cls.contains("contextmenu") ||
        cls.contains("messageactions")
}


internal fun InstagramHooks.installDmTouchDispatchHooks(reason: String) {
    synchronized(dmTouchDispatchHookLock) {
        if (dmTouchDispatchHooksInstalled) return
        val viewHook = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam<*>) {
                val started = SystemClock.elapsedRealtimeNanos()
                try {
                    handleDmViewDispatchTouch(param)
                } finally {
                    recordFlickPerfNestedHook(started)
                }
            }
        }
        val groupHook = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam<*>) {
                val started = SystemClock.elapsedRealtimeNanos()
                try {
                    handleDmViewGroupDispatchTouch(param)
                } finally {
                    recordFlickPerfNestedHook(started)
                }
            }
        }
        dmTouchDispatchUnhooks.addAll(XposedBridge.hookAllMethods(View::class.java, "dispatchTouchEvent", viewHook))
        dmTouchDispatchUnhooks.addAll(XposedBridge.hookAllMethods(ViewGroup::class.java, "dispatchTouchEvent", groupHook))
        dmTouchDispatchHooksInstalled = true
    }
    logDmTouchDispatchHookState("installed", reason)
}


internal fun InstagramHooks.uninstallDmTouchDispatchHooks(reason: String) {
    val unhooks = synchronized(dmTouchDispatchHookLock) {
        if (!dmTouchDispatchHooksInstalled) return
        dmTouchDispatchHooksInstalled = false
        val copy = dmTouchDispatchUnhooks.toList()
        dmTouchDispatchUnhooks.clear()
        copy
    }
    unhooks.forEach { unhook -> runCatching { unhook.unhook() } }
    logDmTouchDispatchHookState("uninstalled", reason)
}


internal fun InstagramHooks.logDmTouchDispatchHookState(action: String, reason: String) {
    val now = SystemClock.uptimeMillis()
    if (now - dmTouchDispatchLastLogAtMs < 700L) return
    dmTouchDispatchLastLogAtMs = now
    logInfo("DM touch dispatch hooks $action reason=$reason")
}


internal fun InstagramHooks.handleDmViewDispatchTouch(param: XC_MethodHook.MethodHookParam<*>) {
    val view = param.thisObject as? View ?: return
    val event = param.args.firstOrNull() as? MotionEvent ?: return
    val action = event.actionMasked
    val autoscrollPrevention = isDirectMessageAutoscrollPreventionEnabled()
    if (autoscrollPrevention) {
        when (action) {
            MotionEvent.ACTION_DOWN -> {
                if (dmDirectSurfaceActive || dmOverlayRootActive || isLikelyDirectTouchPath(view)) {
                    noteDirectComposerTouch(view, event)
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if ((dmDirectSurfaceActive || dmOverlayRootActive || hasActiveDirectMessageAutoscrollGuard()) &&
                    shouldRunDirectMessageMoveMaintenance(event)
                ) {
                    releaseDirectMessageAutoscrollFromTouch(view, event)
                    noteDirectMessageListManualScroll(view)
                }
                return
            }
        }
    } else if (action == MotionEvent.ACTION_MOVE) {
        return
    }
    if (action == MotionEvent.ACTION_DOWN && shouldAttemptKeepUnsentTouchCapture(view)) {
        val root = view.rootView ?: view
        rememberKeepUnsentActionRowFromTouchedView(view, event)
        rememberKeepUnsentActionRowFromRawTouchDeferred(root, event, view)
    }
    val current = state
    if (current.enableDmContextMenuOptions &&
        action == MotionEvent.ACTION_DOWN &&
        isLikelyDirectTouchPath(view)
    ) {
        rememberDmOverlayGestureDown(view, event)
    } else if (current.enableDmContextMenuOptions &&
        (action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_OUTSIDE)
    ) {
        clearDmOverlayGestureDown()
    }
    if (!current.enableDmContextMenuOptions) return
    val cachedDirectSurface = hasCachedDirectTouchSurface()
    val localLikelyDirectPath = action == MotionEvent.ACTION_DOWN && isLikelyDirectTouchPath(view)
    if (!cachedDirectSurface && !localLikelyDirectPath) return
    val activeDmRuntime = cachedDirectSurface && hasActiveDmActionRuntime()
    val likelyDirectTouchPath =
        localLikelyDirectPath ||
            (activeDmRuntime && isLikelyDirectTouchPath(view))
    val mayBeDirectTouch = dmDirectSurfaceActive ||
        dmOverlayRootActive ||
        (action == MotionEvent.ACTION_DOWN &&
            likelyDirectTouchPath &&
            isDirectMessageSurfaceActive())
    if (!mayBeDirectTouch) return
    if (action == MotionEvent.ACTION_DOWN) rememberDmMessageActionTouchCandidate(view, event)
    if (handleDmMessageActionOverlayTouch(view, event)) param.result = true
}


internal fun InstagramHooks.handleDmViewGroupDispatchTouch(param: XC_MethodHook.MethodHookParam<*>) {
    if (!state.enableDmContextMenuOptions) return
    val group = param.thisObject as? ViewGroup ?: return
    val event = param.args.firstOrNull() as? MotionEvent ?: return
    val action = event.actionMasked
    if (action == MotionEvent.ACTION_MOVE) return
    if (action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_OUTSIDE) {
        clearDmOverlayGestureDown()
        return
    }
    val cachedDirectSurface = hasCachedDirectTouchSurface()
    val localLikelyDirectPath = action == MotionEvent.ACTION_DOWN && isLikelyDirectTouchPath(group)
    if (!cachedDirectSurface && !localLikelyDirectPath) return
    val activeDmRuntime = cachedDirectSurface && hasActiveDmActionRuntime()
    val likelyDirectTouchPath =
        localLikelyDirectPath ||
            (activeDmRuntime && isLikelyDirectTouchPath(group))
    if (action == MotionEvent.ACTION_DOWN && likelyDirectTouchPath) rememberDmOverlayGestureDown(group, event)
    val mayBeDirectTouch = dmDirectSurfaceActive ||
        dmOverlayRootActive ||
        (action == MotionEvent.ACTION_DOWN &&
            likelyDirectTouchPath &&
            isDirectMessageSurfaceActive())
    if (!mayBeDirectTouch) return
    if (handleDmMessageActionOverlayTouch(group, event)) param.result = true
}


internal fun InstagramHooks.recordFlickPerfNestedHook(startedNanos: Long) {
    if (!ENABLE_FLICK_PERF_DIAGNOSTICS) return
    if (flickPerfDispatchStartNanos.get() <= 0L) return
    val elapsed = (SystemClock.elapsedRealtimeNanos() - startedNanos).coerceAtLeast(0L)
    flickPerfNestedPurrfectNanos.set(flickPerfNestedPurrfectNanos.get() + elapsed)
    flickPerfNestedHookCalls.set((flickPerfNestedHookCalls.get() + 1).coerceAtMost(100_000))
}


internal fun InstagramHooks.installDirectMessageBehaviorHooks() {
    val recyclerClass = listOf(
        "androidx.recyclerview.widget.RecyclerView",
        "android.support.v7.widget.RecyclerView"
    ).firstNotNullOfOrNull { className -> runCatching { Class.forName(className, false, appClassLoader) }.getOrNull() }
        ?: return
    runSafe("Direct message RecyclerView behavior hooks") {
        XposedBridge.hookAllMethods(
            recyclerClass,
            "dispatchTouchEvent",
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam<*>) {
                    val view = param.thisObject as? View ?: return
                    val event = param.args.firstOrNull() as? MotionEvent ?: return
                    if (isDirectMessageAutoscrollPreventionEnabled() && isDirectMessageListView(view)) {
                        when (event.actionMasked) {
                            MotionEvent.ACTION_DOWN -> noteDirectMessageListUserTouch(view)
                            MotionEvent.ACTION_MOVE -> releaseDirectMessageAutoscrollForManualScroll(view)
                        }
                    }
                }
            }
        )
        hookRecyclerPositionScroll(recyclerClass, "scrollToPosition")
        hookRecyclerPositionScroll(recyclerClass, "smoothScrollToPosition")
        hookRecyclerDeltaScroll(recyclerClass, "scrollBy")
        hookRecyclerDeltaScroll(recyclerClass, "smoothScrollBy")
        hookRecyclerRequestChildFocus(recyclerClass)
        hookRecyclerRequestChildRectangle(recyclerClass)
        hookRecyclerOnScrolled(recyclerClass)
        hookRecyclerOffsetChildren(recyclerClass)
        hookRecyclerLayoutManagerScrolls("androidx.recyclerview.widget.LinearLayoutManager")
        hookRecyclerLayoutManagerScrolls("android.support.v7.widget.LinearLayoutManager")
        hookRecyclerLayoutManagerScrolls("androidx.recyclerview.widget.StaggeredGridLayoutManager")
        hookRecyclerLayoutManagerScrolls("android.support.v7.widget.StaggeredGridLayoutManager")
    }
}


internal fun InstagramHooks.installFlickPerfRecyclerHooks() {
    if (!flickPerfRecyclerHooked.compareAndSet(false, true)) return
    val recyclerClass = listOf(
        "androidx.recyclerview.widget.RecyclerView",
        "android.support.v7.widget.RecyclerView"
    ).firstNotNullOfOrNull { className -> runCatching { Class.forName(className, false, appClassLoader) }.getOrNull() }
        ?: return
    runSafe("Instagram FlickPerf RecyclerView hook") {
        XposedBridge.hookAllMethods(
            recyclerClass,
            "onScrolled",
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam<*>) {
                    val view = param.thisObject as? View ?: return
                    val dx = param.args.getOrNull(0) as? Int ?: 0
                    val dy = param.args.getOrNull(1) as? Int ?: 0
                    recordFlickPerfRecyclerScrolled(view, dx, dy)
                }
            }
        )
        logInfo("Installed Instagram FlickPerf RecyclerView observer")
    }
}


internal fun InstagramHooks.installKeepWarmReceiverGuard() {
    if (!keepWarmReceiverGuardHooked.compareAndSet(false, true)) return
    runSafe("Instagram KeepWarmReceiver guard") {
        val cls = runCatching {
            Class.forName("com.instagram.util.startup.appwarmer.KeepWarmReceiver", false, appClassLoader)
                .asSubclass(BroadcastReceiver::class.java)
        }.getOrNull() ?: return@runSafe
        val onReceive = cls.methods.firstOrNull { method ->
            method.name == "onReceive" &&
                method.parameterTypes.size == 2 &&
                Context::class.java.isAssignableFrom(method.parameterTypes[0]) &&
                Intent::class.java.isAssignableFrom(method.parameterTypes[1])
        } ?: return@runSafe
        XposedBridge.hookMethod(
            onReceive,
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam<*>) {
                    if (!shouldSuppressKeepWarmReceiverDuringScroll()) return
                    param.result = null
                    logInfoThrottled("keepwarm:suppressed-scroll", 8_000L) {
                        "Suppressed Instagram KeepWarmReceiver during active scroll"
                    }
                }
            }
        )
        logInfo("Installed Instagram KeepWarmReceiver scroll guard")
    }
}


internal fun InstagramHooks.shouldSuppressKeepWarmReceiverDuringScroll(now: Long = SystemClock.uptimeMillis()): Boolean {
    if (now > scrollHotUntilMs()) return false
    if (dmDirectSurfaceActive || dmOverlayRootActive || hasCachedDirectTouchSurface()) return false
    return true
}


internal fun InstagramHooks.noteInputScrollBusy(event: MotionEvent) {
    val extensionMs = when (event.actionMasked) {
        MotionEvent.ACTION_MOVE -> 1_100L
        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> 900L
        MotionEvent.ACTION_DOWN -> 520L
        else -> return
    }
    val until = SystemClock.uptimeMillis() + extensionMs
    if (until > flickPerfInputBusyUntilMs) flickPerfInputBusyUntilMs = until
    noteActivityHistoryScrollBusy(until)
}


internal fun InstagramHooks.rememberFlickPerfDispatchStart(event: MotionEvent) {
    when (event.actionMasked) {
        MotionEvent.ACTION_DOWN,
        MotionEvent.ACTION_MOVE,
        MotionEvent.ACTION_UP,
        MotionEvent.ACTION_CANCEL -> {
            val busyUntil = SystemClock.uptimeMillis() + 1_100L
            flickPerfInputBusyUntilMs = busyUntil
            noteActivityHistoryScrollBusy(busyUntil)
            flickPerfDispatchStartNanos.set(SystemClock.elapsedRealtimeNanos())
            flickPerfNestedPurrfectNanos.set(0L)
            flickPerfNestedHookCalls.set(0)
        }
    }
}


internal fun InstagramHooks.finishFlickPerfActivityDispatch(activity: Activity, event: MotionEvent, activityResult: Boolean) {
    val action = event.actionMasked
    val startNanos = flickPerfDispatchStartNanos.get()
    flickPerfDispatchStartNanos.set(0L)
    val dispatchMs = if (startNanos > 0L) {
        ((SystemClock.elapsedRealtimeNanos() - startNanos).coerceAtLeast(0L) / 1_000_000f)
    } else {
        0f
    }
    val purrfectBeforeMs = (flickPerfPurrfectBeforeNanos.get().coerceAtLeast(0L) / 1_000_000f)
    flickPerfPurrfectBeforeNanos.set(0L)
    val purrfectNestedMs = (flickPerfNestedPurrfectNanos.get().coerceAtLeast(0L) / 1_000_000f)
    val nestedHookCalls = flickPerfNestedHookCalls.get()
    flickPerfNestedPurrfectNanos.set(0L)
    flickPerfNestedHookCalls.set(0)
    val now = SystemClock.uptimeMillis()
    when (action) {
        MotionEvent.ACTION_DOWN -> {
            flickPerfDownEventMs = event.eventTime
            flickPerfDownWallMs = now
            flickPerfDownX = event.rawX
            flickPerfDownY = event.rawY
            flickPerfUpWallMs = 0L
            flickPerfUpX = -1f
            flickPerfUpY = -1f
            flickPerfDurationMs = 0L
            flickPerfDistanceX = 0f
            flickPerfDistanceY = 0f
            flickPerfEventCount = 1
            flickPerfMaxDispatchMs = dispatchMs
            flickPerfDownDispatchMs = dispatchMs
            flickPerfUpDispatchMs = 0f
            flickPerfMaxPurrfectBeforeMs = purrfectBeforeMs
            flickPerfDownPurrfectBeforeMs = purrfectBeforeMs
            flickPerfUpPurrfectBeforeMs = 0f
            flickPerfMaxPurrfectNestedMs = purrfectNestedMs
            flickPerfDownPurrfectNestedMs = purrfectNestedMs
            flickPerfUpPurrfectNestedMs = 0f
            flickPerfNestedHookCallTotal = nestedHookCalls
            flickPerfActivityClaimedBy = "-"
            flickPerfAwaitScrollUntilMs = 0L
            flickPerfSurfaceAtDown = flickPerfActivitySurfaceHint(activity)
            flickPerfRootRef = activity.window?.decorView?.rootView?.let(::WeakReference)
        }
        MotionEvent.ACTION_MOVE -> {
            if (flickPerfDownWallMs <= 0L) return
            flickPerfEventCount = (flickPerfEventCount + 1).coerceAtMost(10_000)
            if (dispatchMs > flickPerfMaxDispatchMs) flickPerfMaxDispatchMs = dispatchMs
            if (purrfectBeforeMs > flickPerfMaxPurrfectBeforeMs) flickPerfMaxPurrfectBeforeMs = purrfectBeforeMs
            if (purrfectNestedMs > flickPerfMaxPurrfectNestedMs) flickPerfMaxPurrfectNestedMs = purrfectNestedMs
            flickPerfNestedHookCallTotal = (flickPerfNestedHookCallTotal + nestedHookCalls).coerceAtMost(100_000)
        }
        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
            if (flickPerfDownWallMs <= 0L) return
            flickPerfEventCount = (flickPerfEventCount + 1).coerceAtMost(10_000)
            if (dispatchMs > flickPerfMaxDispatchMs) flickPerfMaxDispatchMs = dispatchMs
            if (purrfectBeforeMs > flickPerfMaxPurrfectBeforeMs) flickPerfMaxPurrfectBeforeMs = purrfectBeforeMs
            if (purrfectNestedMs > flickPerfMaxPurrfectNestedMs) flickPerfMaxPurrfectNestedMs = purrfectNestedMs
            flickPerfNestedHookCallTotal = (flickPerfNestedHookCallTotal + nestedHookCalls).coerceAtMost(100_000)
            flickPerfUpDispatchMs = dispatchMs
            flickPerfUpPurrfectBeforeMs = purrfectBeforeMs
            flickPerfUpPurrfectNestedMs = purrfectNestedMs
            flickPerfUpWallMs = now
            flickPerfUpX = event.rawX
            flickPerfUpY = event.rawY
            flickPerfDistanceX = event.rawX - flickPerfDownX
            flickPerfDistanceY = event.rawY - flickPerfDownY
            flickPerfDurationMs = (event.eventTime - flickPerfDownEventMs).takeIf { it >= 0L }
                ?: (now - flickPerfDownWallMs).coerceAtLeast(0L)
            if (action == MotionEvent.ACTION_UP && isMeasuredShortVerticalFlick()) {
                val generation = flickPerfGeneration + 1
                flickPerfGeneration = generation
                flickPerfScrollLoggedGeneration = 0L
                flickPerfAwaitScrollUntilMs = now + 1_250L
                val velocityY = abs(flickPerfDistanceY) / flickPerfDurationMs.coerceAtLeast(1L).toFloat()
                if (shouldEmitFlickPerfDetail(now)) {
                    logInfo(
                        "FlickPerf short-flick gen=$generation surface=$flickPerfSurfaceAtDown " +
                            "duration=${flickPerfDurationMs}ms dx=${flickPerfDistanceX.toInt()} dy=${flickPerfDistanceY.toInt()} " +
                            "velocityY=${formatFlickMs(velocityY)}px/ms events=$flickPerfEventCount dispatchDown=${formatFlickMs(flickPerfDownDispatchMs)}ms " +
                            "dispatchUp=${formatFlickMs(flickPerfUpDispatchMs)}ms dispatchMax=${formatFlickMs(flickPerfMaxDispatchMs)}ms " +
                            "purrfectBeforeDown=${formatFlickMs(flickPerfDownPurrfectBeforeMs)}ms " +
                            "purrfectBeforeUp=${formatFlickMs(flickPerfUpPurrfectBeforeMs)}ms " +
                            "purrfectBeforeMax=${formatFlickMs(flickPerfMaxPurrfectBeforeMs)}ms " +
                            "purrfectNestedDown=${formatFlickMs(flickPerfDownPurrfectNestedMs)}ms " +
                            "purrfectNestedUp=${formatFlickMs(flickPerfUpPurrfectNestedMs)}ms " +
                            "purrfectNestedMax=${formatFlickMs(flickPerfMaxPurrfectNestedMs)}ms " +
                            "nestedCalls=$flickPerfNestedHookCallTotal dmTouchHooks=$dmTouchDispatchHooksInstalled " +
                            "activityResult=$activityResult claimedBy=$flickPerfActivityClaimedBy " +
                            "keepUnsent=${state.keepUnsentMessages} dmContext=${state.enableDmContextMenuOptions}"
                    )
                    if (shouldRunFlickPerfFrameSampler()) startFlickPerfFrameSampler(generation)
                    mainHandler.postDelayed({
                        if (flickPerfGeneration == generation &&
                            flickPerfScrollLoggedGeneration != generation &&
                            SystemClock.uptimeMillis() <= flickPerfAwaitScrollUntilMs + 80L
                        ) {
                            flickPerfScrollLoggedGeneration = generation
                            logInfo(
                                "FlickPerf no-observer-scroll gen=$generation surface=$flickPerfSurfaceAtDown " +
                                    "after=${SystemClock.uptimeMillis() - flickPerfUpWallMs}ms " +
                                    "duration=${flickPerfDurationMs}ms dy=${flickPerfDistanceY.toInt()} " +
                                    "dispatchMax=${formatFlickMs(flickPerfMaxDispatchMs)}ms " +
                                    "purrfectBeforeMax=${formatFlickMs(flickPerfMaxPurrfectBeforeMs)}ms " +
                                    "purrfectNestedMax=${formatFlickMs(flickPerfMaxPurrfectNestedMs)}ms " +
                                    "nestedCalls=$flickPerfNestedHookCallTotal keepUnsent=${state.keepUnsentMessages}"
                            )
                        }
                    }, 700L)
                } else {
                    flickPerfScrollLoggedGeneration = generation
                    flickPerfAwaitScrollUntilMs = 0L
                }
            }
        }
    }
}


internal fun InstagramHooks.isMeasuredShortVerticalFlick(): Boolean {
    val absDx = abs(flickPerfDistanceX)
    val absDy = abs(flickPerfDistanceY)
    return flickPerfDurationMs in 20L..360L &&
        absDy >= 160f &&
        absDy >= absDx * 1.25f
}


internal fun InstagramHooks.startFlickPerfFrameSampler(generation: Long) {
    if (Looper.myLooper() != Looper.getMainLooper()) {
        mainHandler.post { startFlickPerfFrameSampler(generation) }
        return
    }
    val until = SystemClock.uptimeMillis() + 900L
    flickPerfFrameGeneration = generation
    flickPerfFrameUntilMs = until
    flickPerfFrameLastNanos = 0L
    flickPerfFrameSamples = 0
    flickPerfFrameJank17 = 0
    flickPerfFrameJank33 = 0
    flickPerfFrameJank50 = 0
    flickPerfFrameMaxMs = 0f
    runCatching {
        Choreographer.getInstance().postFrameCallback(object : Choreographer.FrameCallback {
            override fun doFrame(frameTimeNanos: Long) {
                if (flickPerfFrameGeneration != generation) return
                val last = flickPerfFrameLastNanos
                if (last > 0L && frameTimeNanos > last) {
                    val frameMs = (frameTimeNanos - last) / 1_000_000f
                    flickPerfFrameSamples = (flickPerfFrameSamples + 1).coerceAtMost(10_000)
                    if (frameMs > 17f) flickPerfFrameJank17++
                    if (frameMs > 33f) flickPerfFrameJank33++
                    if (frameMs > 50f) flickPerfFrameJank50++
                    if (frameMs > flickPerfFrameMaxMs) flickPerfFrameMaxMs = frameMs
                }
                flickPerfFrameLastNanos = frameTimeNanos
                if (SystemClock.uptimeMillis() < flickPerfFrameUntilMs) {
                    Choreographer.getInstance().postFrameCallback(this)
                } else {
                    logInfo(
                        "FlickPerf frames gen=$generation surface=$flickPerfSurfaceAtDown " +
                            "samples=$flickPerfFrameSamples jank17=$flickPerfFrameJank17 " +
                            "jank33=$flickPerfFrameJank33 jank50=$flickPerfFrameJank50 " +
                            "maxFrame=${formatFlickMs(flickPerfFrameMaxMs)}ms " +
                            "dispatchMax=${formatFlickMs(flickPerfMaxDispatchMs)}ms " +
                            "purrfectNestedMax=${formatFlickMs(flickPerfMaxPurrfectNestedMs)}ms " +
                            "keepUnsent=${state.keepUnsentMessages}"
                    )
                }
            }
        })
    }.onFailure { throwable -> logError("Failed starting FlickPerf frame sampler", throwable) }
}


internal fun InstagramHooks.shouldRunFlickPerfFrameSampler(): Boolean = ENABLE_FLICK_PERF_DIAGNOSTICS


internal fun InstagramHooks.recordFlickPerfRecyclerScrolled(view: View, dx: Int, dy: Int) {
    if (dx == 0 && dy == 0) return
    noteInstagramScrollBusy(dx, dy)
    if (!ENABLE_FLICK_PERF_DIAGNOSTICS) return
    val now = SystemClock.uptimeMillis()
    val until = flickPerfAwaitScrollUntilMs
    if (until <= 0L || now > until) return
    val generation = flickPerfGeneration
    if (generation <= 0L || flickPerfScrollLoggedGeneration == generation) return
    val root = flickPerfRootRef?.get()
    if (root != null && view.rootView !== root) return
    flickPerfScrollLoggedGeneration = generation
    flickPerfAwaitScrollUntilMs = 0L
    val offset = runCatching {
        view.javaClass.methods.firstOrNull { method ->
            method.name == "computeVerticalScrollOffset" && method.parameterTypes.isEmpty()
        }?.invoke(view) as? Int
    }.getOrNull() ?: -1
    logInfo(
        "FlickPerf first-scroll gen=$generation surface=${flickPerfScrollableSurfaceHint(view)} " +
        "age=${now - flickPerfUpWallMs}ms dx=$dx dy=$dy offset=$offset " +
        "flickDy=${flickPerfDistanceY.toInt()} duration=${flickPerfDurationMs}ms events=$flickPerfEventCount " +
        "dispatchMax=${formatFlickMs(flickPerfMaxDispatchMs)}ms " +
        "purrfectBeforeMax=${formatFlickMs(flickPerfMaxPurrfectBeforeMs)}ms " +
        "purrfectNestedMax=${formatFlickMs(flickPerfMaxPurrfectNestedMs)}ms " +
        "nestedCalls=$flickPerfNestedHookCallTotal recycler=${describeViewBrief(view)}"
    )
}


internal fun InstagramHooks.noteInstagramScrollBusy(dx: Int, dy: Int) {
    val now = SystemClock.uptimeMillis()
    val distance = abs(dx) + abs(dy)
    val extensionMs = when {
        distance >= 72 -> 1_000L
        distance >= 16 -> 750L
        else -> 520L
    }
    val until = now + extensionMs
    if (until > instagramScrollBusyUntilMs) instagramScrollBusyUntilMs = until
    noteActivityHistoryScrollBusy(until)
}


internal fun InstagramHooks.noteActivityHistoryScrollBusy(untilMs: Long) {
    if (state.enableActivityHistory) InstagramActivityHistoryHooks.noteScrollBusyUntil(untilMs)
}


internal fun InstagramHooks.scrollHotUntilMs(): Long = maxOf(flickPerfInputBusyUntilMs, instagramScrollBusyUntilMs)


internal fun InstagramHooks.isInstagramScrollHot(now: Long = SystemClock.uptimeMillis()): Boolean =
    now <= scrollHotUntilMs()


internal fun InstagramHooks.shouldDeferScrollSensitiveWork(now: Long = SystemClock.uptimeMillis()): Boolean {
    if (!isInstagramScrollHot(now)) return false
    return true
}


internal fun InstagramHooks.shouldBypassGlobalViewHookForScroll(view: View?): Boolean {
    if (!isInstagramScrollHot()) return false
    if (view != null && hasCachedDirectTouchSurface() && hasLocalDirectTouchHint(view)) return false
    return true
}


internal fun InstagramHooks.shouldDeferGenericMediaCaptureForScroll(now: Long = SystemClock.uptimeMillis()): Boolean {
    val until = scrollHotUntilMs()
    return until > 0L && now <= until + 5_000L
}


internal fun InstagramHooks.shouldEmitFlickPerfDetail(now: Long): Boolean {
    if (flickPerfMaxPurrfectBeforeMs > 1.25f ||
        flickPerfMaxPurrfectNestedMs > 0.75f ||
        flickPerfNestedHookCallTotal > 0
    ) {
        flickPerfLastLogAtMs = now
        return true
    }
    if (now - flickPerfLastLogAtMs < 2_500L) return false
    flickPerfLastLogAtMs = now
    return true
}


internal fun InstagramHooks.noteScrollDeferredWork(view: View?, kind: String, reason: String) {
    val now = SystemClock.uptimeMillis()
    incrementScrollDeferredWork(kind)
    if (ENABLE_FLICK_PERF_DIAGNOSTICS && now - scrollDeferredLastLogAtMs >= 8_000L) {
        scrollDeferredLastLogAtMs = now
        logInfo(
            "ScrollHot deferred work views=$scrollDeferredProcessViews text=$scrollDeferredTextViews " +
                "media=$scrollDeferredMediaUrls remainingMs=${(scrollHotUntilMs() - now).coerceAtLeast(0L)} reason=$reason"
        )
    }
    if (kind != "media" && shouldScheduleScrollIdleCatchUp()) {
        scheduleScrollIdleProcessPass(view, reason, now)
    }
}


internal fun InstagramHooks.incrementScrollDeferredWork(kind: String) {
    when (kind) {
        "text" -> if (scrollDeferredTextViews < 1_000_000) scrollDeferredTextViews++
        "media" -> if (scrollDeferredMediaUrls < 1_000_000) scrollDeferredMediaUrls++
        else -> if (scrollDeferredProcessViews < 1_000_000) scrollDeferredProcessViews++
    }
}


internal fun InstagramHooks.shouldScheduleScrollIdleCatchUp(): Boolean {
    val current = state
    if (needsRootScan(current)) return true
    if (!current.isGhostSeen && !current.enableDmAnyFileUpload) return false
    return dmDirectSurfaceActive || dmOverlayRootActive || hasCachedDirectTouchSurface()
}


internal fun InstagramHooks.scheduleScrollIdleProcessPass(view: View?, reason: String, now: Long = SystemClock.uptimeMillis()) {
    val root = view?.rootView ?: view ?: currentActivity?.window?.decorView ?: return
    val targetUntil = scrollHotUntilMs() + 140L
    if (targetUntil <= now) return
    if (now - scrollIdleScanLastScheduleAtMs < 260L && scrollIdleScanScheduledUntilMs > 0L) return
    scrollIdleScanLastScheduleAtMs = now
    if (scrollIdleScanScheduledUntilMs >= targetUntil - 80L) return
    scrollIdleScanScheduledUntilMs = targetUntil
    val delay = (targetUntil - now).coerceIn(220L, 1_500L)
    mainHandler.postDelayed({
        scrollIdleScanScheduledUntilMs = 0L
        val runAt = SystemClock.uptimeMillis()
        if (runAt <= scrollHotUntilMs()) {
            scheduleScrollIdleProcessPass(root, "reschedule:$reason")
            return@postDelayed
        }
        if (!root.isAttachedToWindow) return@postDelayed
        scanTree(root, "scroll-idle:$reason", 260)
    }, delay)
}


internal fun InstagramHooks.flickPerfActivitySurfaceHint(activity: Activity): String {
    if (hasCachedDirectTouchSurface()) return "direct-cached"
    val name = activity.javaClass.name.substringAfterLast('.').lowercase(Locale.US)
    return when {
        name.contains("reel") || name.contains("clips") -> "reels-activity"
        name.contains("direct") -> "direct-activity"
        name.contains("modal") -> "modal-activity"
        else -> name.ifBlank { "activity" }
    }
}


internal fun InstagramHooks.flickPerfScrollableSurfaceHint(view: View): String {
    val haystack = buildString {
        var current: View? = view
        repeat(8) {
            val node = current ?: return@repeat
            append(' ').append(resourceEntryName(node).orEmpty())
            append(' ').append(node.javaClass.name)
            current = node.parent as? View
        }
    }.lowercase(Locale.US)
    return when {
        haystack.contains("direct") || haystack.contains("message_list") || haystack.contains("thread") -> "direct"
        haystack.contains("clips") || haystack.contains("reel") -> "reels"
        haystack.contains("feed") || haystack.contains("timeline") -> "feed"
        else -> "scroll"
    }
}


internal fun InstagramHooks.formatFlickMs(value: Float): String =
    String.format(Locale.US, "%.2f", value)


internal fun InstagramHooks.installKeepUnsentRecyclerViewHooks() {
    if (!keepUnsentRecyclerHooksInstalled.compareAndSet(false, true)) return
    val recyclerClass = listOf(
        "androidx.recyclerview.widget.RecyclerView",
        "android.support.v7.widget.RecyclerView"
    ).firstNotNullOfOrNull { className -> runCatching { Class.forName(className, false, appClassLoader) }.getOrNull() }
        ?: return
    hookRecyclerAdapterBindViewHolder(recyclerClass)
}


internal fun InstagramHooks.hookRecyclerPositionScroll(recyclerClass: Class<*>, methodName: String) {
    runCatching {
        XposedBridge.hookAllMethods(
            recyclerClass,
            methodName,
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam<*>) {
                    val view = param.thisObject as? View ?: return
                    val position = param.args.firstOrNull() as? Int ?: return
                    if (shouldBlockDirectMessageAutoscroll(view, position)) param.result = null
                }
            }
        )
    }
}


internal fun InstagramHooks.hookRecyclerDeltaScroll(recyclerClass: Class<*>, methodName: String) {
    runCatching {
        XposedBridge.hookAllMethods(
            recyclerClass,
            methodName,
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam<*>) {
                    val view = param.thisObject as? View ?: return
                    if (shouldBlockDirectMessageAutoscroll(view, null)) param.result = null
                }
            }
        )
    }
}


internal fun InstagramHooks.hookRecyclerRequestChildFocus(recyclerClass: Class<*>) {
    runCatching {
        XposedBridge.hookAllMethods(
            recyclerClass,
            "requestChildFocus",
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam<*>) {
                    val view = param.thisObject as? View ?: return
                    if (shouldBlockDirectMessageAutoscroll(view, null)) param.result = null
                }
            }
        )
    }
}


internal fun InstagramHooks.hookRecyclerRequestChildRectangle(recyclerClass: Class<*>) {
    runCatching {
        XposedBridge.hookAllMethods(
            recyclerClass,
            "requestChildRectangleOnScreen",
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam<*>) {
                    val view = param.thisObject as? View ?: return
                    if (shouldBlockDirectMessageAutoscroll(view, null)) param.result = false
                }
            }
        )
    }
}


internal fun InstagramHooks.hookRecyclerOnScrolled(recyclerClass: Class<*>) {
    runCatching {
        XposedBridge.hookAllMethods(
            recyclerClass,
            "onScrolled",
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam<*>) {
                    val view = param.thisObject as? View ?: return
                    val dy = param.args.getOrNull(1) as? Int ?: return
                    if (dy == 0) return
                    if (!isDirectMessageAutoscrollPreventionEnabled()) return
                    if (!isDirectMessageListView(view)) return
                    val shouldBlock = shouldBlockDirectMessageAutoscroll(view, null)
                    if (dmAutoscrollInternalRestore.get() != true && !shouldBlock) {
                        noteDirectMessageListManualScroll(view)
                        return
                    }
                    if (!shouldBlock) return
                    runCatching {
                        dmAutoscrollInternalRestore.set(true)
                        view.javaClass.getMethod("scrollBy", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
                            .invoke(view, 0, -dy)
                    }.onFailure { logError("Direct message list delta restore failed", it) }
                        .also { dmAutoscrollInternalRestore.set(false) }
                }
            }
        )
    }
}


internal fun InstagramHooks.hookRecyclerOffsetChildren(recyclerClass: Class<*>) {
    listOf("offsetChildrenVertical", "offsetChildrenHorizontal").forEach { methodName ->
        runCatching {
            XposedBridge.hookAllMethods(
                recyclerClass,
                methodName,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam<*>) {
                        val view = param.thisObject as? View ?: return
                        if (shouldBlockDirectMessageAutoscroll(view, null)) param.result = null
                    }
                }
            )
        }
    }
}


internal fun InstagramHooks.hookRecyclerLayoutManagerScrolls(className: String) {
    val cls = runCatching { Class.forName(className, false, appClassLoader) }.getOrNull() ?: return
    listOf("scrollToPosition", "scrollToPositionWithOffset", "smoothScrollToPosition").forEach { methodName ->
        runCatching {
            XposedBridge.hookAllMethods(
                cls,
                methodName,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam<*>) {
                        val recycler = recyclerViewFromLayoutManager(param.thisObject) ?: return
                        val position = param.args.firstOrNull { it is Int } as? Int ?: return
                        if (shouldBlockDirectMessageAutoscroll(recycler, position)) param.result = null
                    }
                }
            )
        }
    }
    listOf("scrollVerticallyBy", "scrollHorizontallyBy").forEach { methodName ->
        runCatching {
            XposedBridge.hookAllMethods(
                cls,
                methodName,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam<*>) {
                        val recycler = recyclerViewFromLayoutManager(param.thisObject) ?: return
                        if (shouldBlockDirectMessageAutoscroll(recycler, null)) param.result = 0
                    }
                }
            )
        }
    }
}


internal fun InstagramHooks.installSponsoredRecyclerHook() {
    if (!sponsoredRecyclerHooked.compareAndSet(false, true)) return
    runSafe("Sponsored RecyclerView rows") {
        val adapterClass = listOf(
            "androidx.recyclerview.widget.RecyclerView\$Adapter",
            "android.support.v7.widget.RecyclerView\$Adapter"
        ).firstNotNullOfOrNull { className -> runCatching { Class.forName(className, false, appClassLoader) }.getOrNull() }
            ?: return@runSafe
        XposedBridge.hookAllMethods(
            adapterClass,
            "bindViewHolder",
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam<*>) {
                    if (!state.isAdBlockEnabled || param.args.isEmpty()) return
                    val itemView = getViewHolderItemView(param.args[0]) ?: return
                    if (itemView.rootView == itemView || sponsoredHiddenViews.contains(itemView)) return
                    if (shouldBypassGlobalViewHookForScroll(itemView) || shouldDeferScrollSensitiveWork()) {
                        deferSponsoredBindCheck(itemView)
                        return
                    }
                    if (hasDirectSponsoredSignal(itemView)) hideSponsoredContainer(itemView)
                }
            }
        )
    }
}


internal fun InstagramHooks.deferSponsoredBindCheck(itemView: View) {
    if (!state.isAdBlockEnabled) return
    if (sponsoredDeferredBindScheduled.get()) return
    sponsoredDeferredBindViews.add(itemView)
    scheduleDeferredSponsoredBindCheck()
}


internal fun InstagramHooks.scheduleDeferredSponsoredBindCheck() {
    if (!sponsoredDeferredBindScheduled.compareAndSet(false, true)) return
    val now = SystemClock.uptimeMillis()
    val delay = (scrollHotUntilMs() + 140L - now).coerceIn(180L, 1_500L)
    mainHandler.postDelayed({
        sponsoredDeferredBindScheduled.set(false)
        if (!state.isAdBlockEnabled) {
            sponsoredDeferredBindViews.clear()
            return@postDelayed
        }
        if (shouldDeferScrollSensitiveWork()) {
            scheduleDeferredSponsoredBindCheck()
            return@postDelayed
        }
        val views = synchronized(sponsoredDeferredBindViews) {
            sponsoredDeferredBindViews.toList().also { sponsoredDeferredBindViews.clear() }
        }
        views.forEach { view ->
            if (!view.isAttachedToWindow || sponsoredHiddenViews.contains(view)) return@forEach
            if (hasDirectSponsoredSignal(view)) hideSponsoredContainer(view)
        }
        if (sponsoredDeferredBindViews.isNotEmpty()) scheduleDeferredSponsoredBindCheck()
    }, delay)
}


internal fun InstagramHooks.installTextHooks() {
    if (!textHooksInstalled.compareAndSet(false, true)) return
    runSafe("TextView hooks") {
        XposedBridge.hookAllMethods(
            TextView::class.java,
            "setText",
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam<*>) {
                    val textView = param.thisObject as? TextView ?: return
                    val current = state
                    val renderedText = param.args.firstOrNull() as? CharSequence ?: textView.text
                    if (current.localInstagramPlus &&
                        maybeHideLocalInstagramPlusStoryPeekUpsellTextFast(
                            textView,
                            renderedText,
                            textView.contentDescription
                        )
                    ) {
                        return
                    }
                    if (shouldBypassGlobalViewHookForScroll(textView)) return
                    if (shouldDeferScrollSensitiveWork()) {
                        incrementScrollDeferredWork("text")
                        return
                    }
                    processTextViewFastOrBroad(
                        textView,
                        current,
                        renderedText,
                        textView.contentDescription,
                        isStoryViewerSurfaceFast(textView)
                    )
                }
            }
        )
        XposedBridge.hookAllMethods(
            View::class.java,
            "setContentDescription",
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam<*>) {
                    val view = param.thisObject as? View ?: return
                    val current = state
                    val textView = view as? TextView
                    if (textView != null &&
                        current.localInstagramPlus &&
                        maybeHideLocalInstagramPlusStoryPeekUpsellTextFast(
                            textView,
                            textView.text,
                            param.args.firstOrNull() as? CharSequence
                        )
                    ) {
                        return
                    }
                    if (shouldBypassGlobalViewHookForScroll(view)) return
                    if (shouldDeferScrollSensitiveWork()) {
                        incrementScrollDeferredWork("text")
                        return
                    }
                    if (current.doNotSaveRecentSearches) clearVisibleRecentSearchRowIfNeeded(view)
                    textView ?: return
                    processTextViewFastOrBroad(
                        textView,
                        current,
                        textView.text,
                        param.args.firstOrNull() as? CharSequence,
                        isStoryViewerSurfaceFast(textView)
                    )
                }
            }
        )
    }
}


internal fun InstagramHooks.installStaticLayoutDateFormatHooks() {
    if (!staticLayoutDateHooksInstalled.compareAndSet(false, true)) return
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return
    runSafe("StaticLayout comment date hooks") {
        val layoutHook = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam<*>) {
                rewriteCommentDateLayoutArgs(param.args)
            }
        }
        XposedBridge.hookAllMethods(
            StaticLayout.Builder::class.java,
            "obtain",
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam<*>) {
                    if (!state.enableCustomDateFormat || !state.customDateFormatComments) return
                    if (param.args.size < 5) return
                    val source = param.args.getOrNull(0) as? CharSequence ?: return
                    val start = param.args.getOrNull(1) as? Int ?: return
                    val end = param.args.getOrNull(2) as? Int ?: return
                    val paint = param.args.getOrNull(3) as? TextPaint ?: return
                    val width = param.args.getOrNull(4) as? Int
                    val replacement = rewriteStaticLayoutCommentDateText(source, start, end, paint, width) ?: return
                    val fittedPaint = fittedCommentDatePaint(paint, replacement, width)
                    param.args[0] = replacement
                    param.args[1] = 0
                    param.args[2] = replacement.length
                    param.args[3] = fittedPaint
                    if (width != null && fittedPaint === paint) {
                        param.args[4] = commentDateLayoutWidth(width, paint, replacement)
                    }
                }
            }
        )
        XposedBridge.hookAllConstructors(StaticLayout::class.java, layoutHook)
        XposedBridge.hookAllMethods(BoringLayout::class.java, "make", layoutHook)
    }
}


internal fun InstagramHooks.rewriteCommentDateLayoutArgs(args: Array<Any?>?) {
    if (!state.enableCustomDateFormat || !state.customDateFormatComments) return
    val actualArgs = args ?: return
    val textIndex = actualArgs.indexOfFirst { it is CharSequence }
    if (textIndex < 0) return
    val paintIndex = actualArgs.indexOfFirst { it is TextPaint }
    if (paintIndex < 0) return
    val paint = actualArgs[paintIndex] as? TextPaint ?: return
    val source = actualArgs[textIndex] as? CharSequence ?: return
    var start = 0
    var end = source.length
    var startIndex = -1
    var endIndex = -1
    if (textIndex + 2 < actualArgs.size && actualArgs[textIndex + 1] is Int && actualArgs[textIndex + 2] is Int) {
        startIndex = textIndex + 1
        endIndex = textIndex + 2
        start = actualArgs[startIndex] as Int
        end = actualArgs[endIndex] as Int
    }
    val widthIndex = ((paintIndex + 1) until actualArgs.size).firstOrNull { actualArgs[it] is Int }
    val width = widthIndex?.let { actualArgs[it] as? Int }
    val replacement = rewriteStaticLayoutCommentDateText(source, start, end, paint, width) ?: return
    val fittedPaint = fittedCommentDatePaint(paint, replacement, width)
    actualArgs[textIndex] = replacement
    actualArgs[paintIndex] = fittedPaint
    if (startIndex >= 0 && endIndex >= 0) {
        actualArgs[startIndex] = 0
        actualArgs[endIndex] = replacement.length
    }
    if (widthIndex != null && width != null && fittedPaint === paint) {
        actualArgs[widthIndex] = commentDateLayoutWidth(width, paint, replacement)
    }
}


internal fun InstagramHooks.commentDateLayoutWidth(current: Int, paint: TextPaint, text: String): Int {
    if (current <= 0) return current
    val measured = (paint.measureText(text) + paint.textSize.coerceAtLeast(16f) * 0.7f).roundToInt()
    return maxOf(current, measured.coerceAtLeast(1))
}


internal fun InstagramHooks.fittedCommentDatePaint(paint: TextPaint, text: String, availableWidth: Int?): TextPaint {
    val width = availableWidth?.takeIf { it > 4 }?.toFloat() ?: return paint
    val measured = paint.measureText(text)
    if (measured <= 0f || measured <= width) return paint
    val scale = ((width - 1f) / measured).coerceIn(0.32f, 1f)
    if (scale >= 0.98f) return paint
    return TextPaint(paint).apply { textScaleX = paint.textScaleX * scale }
}


internal fun InstagramHooks.rewriteStaticLayoutCommentDateText(
    source: CharSequence,
    start: Int,
    end: Int,
    paint: TextPaint? = null,
    availableWidth: Int? = null
): String? {
    val safeStart = start.coerceIn(0, source.length)
    val safeEnd = end.coerceIn(safeStart, source.length)
    val length = safeEnd - safeStart
    if (length <= 0 || length > 96) return null

    var hasDigit = false
    var hasLetter = false
    var markerCandidate = false
    for (index in safeStart until safeEnd) {
        val ch = source[index]
        when (ch) {
            '\n', '\r' -> return null
            'c', 'C', 'j', 'J', 'w', 'W', 'v', 'V', 'h', 'H', 'r', 'R', 'a', 'A' -> markerCandidate = true
        }
        if (ch.isDigit()) hasDigit = true
        if (ch.isLetter()) hasLetter = true
    }

    val now = SystemClock.uptimeMillis()
    if (!hasDigit) {
        if (length <= 64 && markerCandidate) {
            val clean = cleanInstagramDateText(source.subSequence(safeStart, safeEnd).toString())
            if (isCommentDateSurfaceMarker(clean) ||
                (now <= commentDateSurfaceActiveUntilMs && isCommentDateSurfaceExtensionMarker(clean))
            ) {
                commentDateSurfaceActiveUntilMs = now + 30_000L
            }
        }
        return null
    }
    if (!hasLetter) return null

    val clean = cleanInstagramDateText(source.subSequence(safeStart, safeEnd).toString())
    if (clean.isEmpty() || clean.length > 64 || formattedDateLikePattern.matches(clean)) return null
    if (isCommentDateSurfaceMarker(clean)) {
        commentDateSurfaceActiveUntilMs = now + 30_000L
        return null
    }
    if (now > commentDateSurfaceActiveUntilMs) return null
    if (!looksLikeInstagramDate(clean)) return null
    val date = parseInstagramDate(clean) ?: return null
    return formatCommentInlineDate(date, paint, availableWidth)
}


internal fun InstagramHooks.formatCommentInlineDate(date: Date, paint: TextPaint?, availableWidth: Int?): String {
    val formatted = formatCustomInstagramDate(date)
    val activePaint = paint ?: return formatted
    val dateTime = runCatching { commentInlineDateFormatter.get().format(date) }.getOrDefault(formatted)
    val compact = runCatching { compactCommentInlineDateFormatter.get().format(date) }.getOrDefault(dateTime)
    val width = availableWidth?.takeIf { it > 0 }?.toFloat()
    if (width != null) {
        val slack = activePaint.textSize.coerceAtLeast(16f) * 0.75f
        if (activePaint.measureText(formatted) <= width + slack) return formatted
        if (activePaint.measureText(dateTime) <= width + slack) return dateTime
        return compact
    }
    val maxInlineWidth = activePaint.textSize.coerceAtLeast(16f) * 5.5f
    if (activePaint.measureText(formatted) <= maxInlineWidth) return formatted
    return dateTime
}


internal fun InstagramHooks.isCommentDateSurfaceMarker(raw: String): Boolean {
    val lower = raw.lowercase(Locale.US)
    return lower == "comments" ||
        lower == "comment" ||
        lower == "view comments" ||
        (lower.contains("comments") && (lower.startsWith("view") || lower.startsWith("all") || lower.startsWith("hide"))) ||
        lower.contains("join the conversation") ||
        lower.contains("add a comment") ||
        lower.contains("what do you think") ||
        lower.contains("reply") ||
        lower.startsWith("view replies") ||
        lower.startsWith("view reply")
}


internal fun InstagramHooks.isCommentDateSurfaceByView(view: View): Boolean {
    var current: View? = view
    var depth = 0
    while (current != null && depth < 8) {
        val entryName = resourceEntryName(current)
        if (entryName != null) {
            val lower = entryName.lowercase(Locale.US)
            if (lower.contains("comment") || lower.contains("_ufi_") || lower.contains("row_feed_comment")) return true
        }
        val className = current.javaClass.name.lowercase(Locale.US)
        if (className.contains("comment") && !className.contains("comment_")) return true
        current = current.parent as? View
        depth++
    }
    return false
}


internal fun InstagramHooks.isCommentDateSurfaceContextActive(): Boolean {
    return SystemClock.uptimeMillis() <= commentDateSurfaceActiveUntilMs
}


internal fun InstagramHooks.isCommentDateSurfaceExtensionMarker(raw: String): Boolean {
    val lower = raw.lowercase(Locale.US)
    return lower == "reply" ||
        lower.startsWith("view replies") ||
        lower.startsWith("view reply") ||
        lower.startsWith("hide replies") ||
        lower.startsWith("hide reply")
}


internal fun InstagramHooks.installMenuInjectionHooks() {
    if (!menuInjectionHooksInstalled.compareAndSet(false, true)) return
    runSafe("Instagram menu item injection hooks") {
        XposedBridge.hookAllMethods(
            AlertDialog.Builder::class.java,
            "setItems",
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam<*>) {
                    if (param.args.size < 2) return
                    val labels = param.args[0] as? Array<*> ?: return
                    val listener = param.args[1] as? DialogInterface.OnClickListener ?: return
                    maybeAppendStoryTrayItems(labels, listener)?.let { replacement ->
                        param.args[0] = replacement.first
                        param.args[1] = replacement.second
                    }
                }
            }
        )
    }
}


internal fun InstagramHooks.maybeAppendStoryTrayItems(
    labels: Array<*>,
    original: DialogInterface.OnClickListener
): Pair<Array<CharSequence>, DialogInterface.OnClickListener>? {
    val pending = validPendingStoryTrayMenu() ?: return null
    val originalLabels = labels.mapNotNull { it as? CharSequence }
    if (originalLabels.size != labels.size) return null
    if (originalLabels.any { it.toString().contains("profile picture", ignoreCase = true) || it.toString().contains("cover photo", ignoreCase = true) }) return null
    val extraLabels = mutableListOf<CharSequence>()
    val extraUrls = mutableListOf<String>()
    pending.media.profileUrl?.let {
        extraLabels += "View profile picture"
        extraUrls += it
    }
    pending.media.coverUrl?.let {
        extraLabels += "View cover photo"
        extraUrls += it
    }
    if (extraLabels.isEmpty()) return null
    val merged = (originalLabels + extraLabels).toTypedArray()
    val listener = DialogInterface.OnClickListener { dialog, which ->
        if (which < originalLabels.size) {
            original.onClick(dialog, which)
            return@OnClickListener
        }
        val index = (which - originalLabels.size).coerceIn(extraUrls.indices)
        showImagePreview(pending.activity, extraLabels[index].toString(), extraUrls[index])
    }
    logInfo("Injected Story tray actions into Instagram menu extra=${extraLabels.size}")
    pendingStoryTrayMenu = null
    return merged to listener
}


internal fun InstagramHooks.maybeInjectStoryTrayActionsIntoNativeMenu(view: View) {
    val pending = validPendingStoryTrayMenu() ?: return
    val container = findInstagramNativeActionMenuContainer(view) ?: return
    if (!nativeMenuLooksLikeStoryTrayMenu(container)) return
    if (!storyTrayInjectedMenuContainers.add(container)) return
    val rows = buildList<Pair<String, String>> {
        pending.media.profileUrl?.let { add("View profile picture" to it) }
        pending.media.coverUrl?.let { add("View cover photo" to it) }
    }
    if (rows.isEmpty() || containsStoryTrayInjectedLabels(container)) return
    val context = container.context
    if (container.childCount > 0) {
        container.addView(View(context).apply {
            setBackgroundColor(Color.argb(45, 255, 255, 255))
        }, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)))
    }
    rows.forEach { (label, url) ->
        container.addView(TextView(context).apply {
            text = label
            setTextColor(Color.WHITE)
            textSize = 16f
            gravity = Gravity.CENTER_VERTICAL
            minHeight = dp(52)
            setPadding(dp(24), 0, dp(24), 0)
            isClickable = true
            setOnClickListener { showImagePreview(pending.activity, label, url) }
        }, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)))
    }
    container.requestLayout()
    (container.parent as? View)?.requestLayout()
    logInfo("Injected Story tray actions into native Instagram menu rows=${rows.size}")
    pendingStoryTrayMenu = null
}


internal fun InstagramHooks.scheduleNativeMenuInjection(root: View?) {
    root ?: return
    longArrayOf(80L, 220L, 420L, 900L, 1_450L, 1_900L).forEach { delay ->
        mainHandler.postDelayed({
            if (state.enableStoryTrayLongPressActions) findNativeMenuContainers(root) { maybeInjectStoryTrayActionsIntoNativeMenu(it) }
        }, delay)
    }
}


internal fun InstagramHooks.validPendingStoryTrayMenu(): PendingStoryTrayMenu? {
    val pending = pendingStoryTrayMenu ?: return null
    if (System.currentTimeMillis() - pending.createdAtMs < 4_000L) return pending
    pendingStoryTrayMenu = null
    return null
}


internal fun InstagramHooks.findInstagramNativeActionMenuContainer(view: View): ViewGroup? {
    var current: View? = view
    repeat(6) {
        val group = current as? ViewGroup ?: return@repeat
        val name = resourceEntryName(group).orEmpty().lowercase(Locale.US)
        val className = group.javaClass.name.lowercase(Locale.US)
        if ((name.contains("bottom_sheet") || name.contains("context") || name.contains("menu") ||
                name.contains("action_sheet") || name == "recycler_view" ||
                (name.contains("sheet") && nativeMenuHasActionRows(group)) ||
                className.contains("bottomsheet") || className.contains("contextmenu")) &&
            group.childCount in 1..24
        ) {
            return nativeMenuInjectionParent(group)
        }
        current = group.parent as? View
    }
    return null
}


internal fun InstagramHooks.findNativeMenuContainers(root: View, onContainer: (View) -> Unit) {
    var visited = 0
    fun visit(view: View, depth: Int) {
        if (depth > 12 || visited++ > 420) return
        val group = view as? ViewGroup ?: return
        val name = resourceEntryName(group).orEmpty().lowercase(Locale.US)
        if (name.contains("action_sheet") || name.contains("bottom_sheet") ||
            name.contains("context_menu") || name == "recycler_view"
        ) {
            onContainer(group)
        }
        for (i in 0 until group.childCount) visit(group.getChildAt(i), depth + 1)
    }
    visit(root, 0)
}


internal fun InstagramHooks.nativeMenuInjectionParent(group: ViewGroup): ViewGroup? {
    val parent = group.parent as? ViewGroup
    val parentName = parent?.let { resourceEntryName(it) }.orEmpty().lowercase(Locale.US)
    return when {
        group is LinearLayout -> group
        parent is LinearLayout && parentName.contains("action_sheet") -> parent
        parent is LinearLayout && nativeMenuHasActionRows(group) -> parent
        else -> null
    }
}


internal fun InstagramHooks.nativeMenuHasActionRows(root: ViewGroup): Boolean {
    fun scan(view: View, depth: Int): Boolean {
        if (depth > 4) return false
        if (view is TextView) {
            val text = view.text?.toString()?.lowercase(Locale.US).orEmpty()
            if (text.contains("view profile") || text.contains("mute") ||
                text.contains("report") || text.contains("block") ||
                text.contains("creator") || text.contains("hide suggestion")
            ) return true
        }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) if (scan(view.getChildAt(i), depth + 1)) return true
        }
        return false
    }
    return scan(root, 0)
}


internal fun InstagramHooks.nativeMenuLooksLikeStoryTrayMenu(root: ViewGroup): Boolean {
    var hasViewProfile = false
    var hasMute = false
    var hasSuggestionOnly = false
    fun scan(view: View, depth: Int) {
        if (depth > 5) return
        if (view is TextView) {
            val text = view.text?.toString()?.trim()?.lowercase(Locale.US).orEmpty()
            if (text == "view profile") hasViewProfile = true
            if (text == "mute") hasMute = true
            if (text == "hide suggestion") hasSuggestionOnly = true
        }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) scan(view.getChildAt(i), depth + 1)
        }
    }
    scan(root, 0)
    return hasViewProfile && hasMute && !hasSuggestionOnly
}


internal fun InstagramHooks.containsStoryTrayInjectedLabels(root: ViewGroup): Boolean {
    return containsMenuLabel(root, "View profile picture") || containsMenuLabel(root, "View cover photo")
}


internal fun InstagramHooks.containsMenuLabel(root: ViewGroup, label: String): Boolean {
    fun scan(view: View, depth: Int): Boolean {
        if (depth > 5) return false
        if (view is TextView) {
            val text = view.text?.toString().orEmpty()
            if (text.equals(label, ignoreCase = true)) return true
        }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) if (scan(view.getChildAt(i), depth + 1)) return true
        }
        return false
    }
    return scan(root, 0)
}


internal fun InstagramHooks.installIntentAndClipboardHooks() {
    if (!intentClipboardHooksInstalled.compareAndSet(false, true)) return
    runSafe("Clipboard and Intent hooks") {
        XposedBridge.hookAllMethods(
            ClipboardManager::class.java,
            "setPrimaryClip",
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam<*>) {
                    val clip = param.args.firstOrNull() as? ClipData ?: return
                    rewriteCopyBioClipData(clip)?.let {
                        param.args[0] = it
                        return
                    }
                    val sanitized = sanitizeClipData(clip)
                    if (sanitized != null) param.args[0] = sanitized
                }
            }
        )
        XposedBridge.hookAllMethods(
            ClipboardManager::class.java,
            "setText",
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam<*>) {
                    if (!state.enableCopyBio || System.currentTimeMillis() > copyBioMenuActiveUntilMs) return
                    val copied = param.args.firstOrNull()?.toString().orEmpty()
                    if (!looksLikeInstagramProfileUrl(copied)) return
                    val bio = lastSeenBioText?.trim().orEmpty()
                    if (isReliableBioText(bio)) param.args[0] = bio
                }
            }
        )
        XposedBridge.hookAllMethods(
            Intent::class.java,
            "putExtra",
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam<*>) {
                    if (param.args.size != 2 || param.args[0] !is String) return
                    val intent = param.thisObject as? Intent
                    val key = param.args[0] as String
                    val value = param.args[1]
                    if (state.enableDmAnyFileUpload && key == Intent.EXTRA_MIME_TYPES && value is Array<*> && looksLikePicker(intent)) {
                        @Suppress("UNCHECKED_CAST")
                        param.args[1] = mergeMimeTypes(value.filterIsInstance<String>().toTypedArray())
                        return
                    }
                    when (value) {
                        is String -> param.args[1] = sanitizeTextForSharing(value)
                        is CharSequence -> param.args[1] = sanitizeTextForSharing(value.toString())
                        is Uri -> sanitizeUri(value)?.let { param.args[1] = it }
                        is ArrayList<*> -> {
                            var changed = false
                            val rewritten = ArrayList<Uri>()
                            value.forEach { item ->
                                val uri = item as? Uri ?: return@forEach
                                rewritten += sanitizeUri(uri)?.also { changed = true } ?: uri
                            }
                            if (changed && rewritten.size == value.size) param.args[1] = rewritten
                        }
                    }
                }
            }
        )
        XposedBridge.hookAllMethods(
            Intent::class.java,
            "setData",
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam<*>) {
                    val uri = param.args.firstOrNull() as? Uri ?: return
                    sanitizeUri(uri, allowShareDomainRewrite = false)?.let { param.args[0] = it }
                }
            }
        )
        XposedBridge.hookAllMethods(
            Intent::class.java,
            "setDataAndType",
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam<*>) {
                    val uri = param.args.firstOrNull() as? Uri ?: return
                    sanitizeUri(uri, allowShareDomainRewrite = false)?.let { param.args[0] = it }
                }
            }
        )
        val launchHook = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam<*>) {
                val intents = param.args.filterIsInstance<Intent>()
                val context = param.thisObject as? Context
                intents.forEach { intent ->
                    if (context == null || !isInstagramInternalNavigationIntent(context, intent)) {
                        sanitizeIntent(intent)
                    }
                    if (state.enableDmAnyFileUpload) widenFilePicker(intent)
                }
                if (state.openLinksExternally && param.method.name == "startActivity") {
                    val intent = intents.firstOrNull()
                    if (intent != null && context != null && launchExternalBrowserIfNeeded(context, intent)) {
                        param.result = null
                        return
                    }
                }
            }
        }
        XposedBridge.hookAllMethods(Activity::class.java, "startActivity", launchHook)
        XposedBridge.hookAllMethods(Activity::class.java, "startActivityForResult", launchHook)
        XposedBridge.hookAllMethods(ContextWrapper::class.java, "startActivity", launchHook)
        XposedBridge.hookAllMethods(
            Intent::class.java,
            "setType",
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam<*>) {
                    if (!state.enableDmAnyFileUpload) return
                    val intent = param.thisObject as? Intent ?: return
                    if (looksLikePicker(intent) && shouldWidenType(param.args.firstOrNull() as? String)) {
                        param.args[0] = "*/*"
                        intent.putExtra(Intent.EXTRA_MIME_TYPES, broadMimeTypes)
                    }
                }
            }
        )
    }
}


internal fun InstagramHooks.installConfirmRefreshHooks() {
    if (!confirmRefreshHooksInstalled.compareAndSet(false, true)) return
    val refreshClasses = listOf(
        "X.060N",
        "p000X.C060N",
        "X.G56",
        "p000X.G56",
        "com.instagram.ui.widget.refresh.IgSwipeRefreshLayout",
        "com.instagram.p131ui.widget.refresh.IgSwipeRefreshLayout",
        "androidx.swiperefreshlayout.widget.SwipeRefreshLayout",
        "android.support.v4.widget.SwipeRefreshLayout",
        "com.instagram.features.clips.viewer.ui.ClipsSwipeRefreshLayout",
        "instagram.features.clips.viewer.ui.ClipsSwipeRefreshLayout",
        "instagram.features.clips.viewer.p154ui.HomecomingSwipeRefreshLayout",
        "instagram.features.clips.viewer.ui.HomecomingSwipeRefreshLayout",
        "com.instagram.ui.widget.refresh.RefreshableNestedScrollingParent"
    )
    var directHookedClasses = 0
    refreshClasses.forEach { className ->
        runCatching {
            val cls = Class.forName(className, false, appClassLoader)
            var classHooked = false
            var methodCount = 0
            cls.declaredMethods
                .filter { method ->
                    method.name == "setOnRefreshListener" &&
                        method.parameterTypes.size == 1 &&
                        method.parameterTypes[0].isInterface
                }
                .forEach { method ->
                    method.isAccessible = true
                    val listenerClass = method.parameterTypes[0]
                    XposedBridge.hookMethod(
                        method,
                        object : XC_MethodHook() {
                            override fun beforeHookedMethod(param: MethodHookParam<*>) {
                                val original = param.args.firstOrNull() ?: return
                                if (Proxy.isProxyClass(original.javaClass)) return
                                param.args[0] = wrapRefreshListener(param.thisObject, original, listenerClass)
                            }
                        }
                    )
                    classHooked = true
                    methodCount++
                }
            if (classHooked) {
                confirmRefreshUiGuardHookedClasses++
                directHookedClasses++
                logInfo("Hooked refresh listener class=$className methods=$methodCount")
            }
        }
    }
    var mrqHookedClasses = 0
    listOf("X.0Mtm", "p000X.C0Mtm", "X.MRQ", "p000X.MRQ").forEach { className ->
        runCatching {
            val cls = Class.forName(className, false, appClassLoader)
            var classHooked = false
            cls.declaredMethods
                .filter { method -> (method.name == "GEK" || method.name == "FFM") && method.parameterTypes.isEmpty() && method.returnType == java.lang.Void.TYPE }
                .forEach { method ->
                    method.isAccessible = true
                    XposedBridge.hookMethod(
                        method,
                        object : XC_MethodHook() {
                            override fun beforeHookedMethod(param: MethodHookParam<*>) {
                                if (!state.enableConfirmRefresh) return
                                val surface = currentForegroundOrLikelyRefreshSurface() ?: run {
                                    logRefreshDecision("mrq-no-surface", null, "ignored", "no foreground feed/reels")
                                    return
                                }
                                if (!state.shouldConfirmRefresh(surface)) {
                                    logRefreshDecision("mrq-scope", surface, "allowed", "scope=${state.confirmRefreshScope}")
                                    return
                                }
                                if (isRefreshAllowed(surface)) {
                                    logRefreshDecision("mrq-allowed", surface, "allowed", "recent user confirmation")
                                    return
                                }
                                clearVisibleRefreshSpinners(currentActivity)
                                if (isRefreshDialogPending(surface)) {
                                    logRefreshDecision("mrq-pending", surface, "blocked", "dialog already pending")
                                    param.result = null
                                    return
                                }
                                setRefreshDialogPending(surface, true)
                                logRefreshDecision("mrq-dialog", surface, "dialog", "showing confirm dialog")
                                showConfirmRefreshDialog(
                                    surface,
                                    onConfirm = {
                                        setRefreshDialogPending(surface, false)
                                        allowRefreshSurface(surface, 3_000L)
                                        logRefreshDecision("mrq-confirm", surface, "allowed", "user confirmed")
                                        runCatching { XposedBridge.invokeOriginalMethod(method, param.thisObject, emptyArray<Any>()) }
                                            .onFailure { logError("Confirmed refresh callback failed", it) }
                                    },
                                    onCancel = {
                                        setRefreshDialogPending(surface, false)
                                        clearVisibleRefreshSpinners(currentActivity)
                                        logRefreshDecision("mrq-cancel", surface, "blocked", "user cancelled")
                                    }
                                )
                                param.result = null
                            }
                        }
                    )
                    classHooked = true
                }
            if (classHooked) {
                confirmRefreshUiGuardHookedClasses++
                mrqHookedClasses++
                logInfo("Hooked MRQ refresh callback class=$className")
            }
        }
    }
    logInfo(
        "Confirm-refresh direct hooks installed listenerClasses=$directHookedClasses mrqClasses=$mrqHookedClasses " +
            "totalUiGuards=$confirmRefreshUiGuardHookedClasses scope=${state.confirmRefreshScope}"
    )
}


internal fun InstagramHooks.installConfirmRefreshDexListenerHooks() {
    var hooked = 0
    val hookedOwners = HashSet<String>()
    dexBridge.findMethodsByName("setOnRefreshListener", returnType = "void", paramCount = 1).forEach { method ->
        val params = method.parameterTypes
        if (params.size != 1 || !params[0].isInterface) return@forEach
        val signature = "${methodKey(method)}:confirm_refresh_listener"
        if (!hookedDexMethods.add(signature)) return@forEach
        runCatching {
            method.isAccessible = true
            val listenerClass = params[0]
            XposedBridge.hookMethod(
                method,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam<*>) {
                        val original = param.args.firstOrNull() ?: return
                        if (Proxy.isProxyClass(original.javaClass)) return
                        param.args[0] = wrapRefreshListener(param.thisObject, original, listenerClass)
                    }
                }
            )
            if (hookedOwners.add(method.declaringClass.name)) hooked++
            logInfo("Hooked Dex refresh listener ${method.declaringClass.name}.${method.name}")
        }.onFailure { logError("Failed Dex refresh listener hook $signature", it) }
    }
    if (hooked > 0) logInfo("Dex refresh guard hooked classes=$hooked")
    if (hooked > 0) confirmRefreshUiGuardHookedClasses += hooked
}


internal fun InstagramHooks.wrapRefreshListener(refreshView: Any?, original: Any, listenerClass: Class<*>): Any {
    return Proxy.newProxyInstance(listenerClass.classLoader, arrayOf(listenerClass)) { proxy, method, args ->
        val isRefreshCallback = method.name == "onRefresh" || (method.name == "FFM" && method.parameterTypes.isEmpty())
        if (!state.enableConfirmRefresh || !isRefreshCallback) {
            return@newProxyInstance method.invoke(original, *(args ?: emptyArray()))
        }
        val surface = surfaceForRefreshView(refreshView as? View)
        if (surface == null) {
            logRefreshDecision("listener-no-surface", null, "allowed", "refreshView=${(refreshView as? View)?.let(::describeViewBrief) ?: refreshView?.javaClass?.name}")
            return@newProxyInstance method.invoke(original, *(args ?: emptyArray()))
        }
        if (!state.shouldConfirmRefresh(surface)) {
            logRefreshDecision("listener-scope", surface, "allowed", "scope=${state.confirmRefreshScope}")
            return@newProxyInstance method.invoke(original, *(args ?: emptyArray()))
        }
        if (isRefreshAllowed(surface)) {
            logRefreshDecision("listener-allowed", surface, "allowed", "recent user confirmation")
            return@newProxyInstance method.invoke(original, *(args ?: emptyArray()))
        }
        setRefreshing(refreshView, false)
        if (!isRefreshSurfaceForeground(surface)) {
            logRefreshDecision("listener-hidden", surface, "blocked", "spinner released")
            return@newProxyInstance defaultResult(method.returnType)
        }
        if (isRefreshDialogPending(surface)) {
            logRefreshDecision("listener-pending", surface, "blocked", "dialog already pending")
            return@newProxyInstance defaultResult(method.returnType)
        }
        setRefreshDialogPending(surface, true)
        logRefreshDecision("listener-dialog", surface, "dialog", "showing confirm dialog")
        showConfirmRefreshDialog(
            surface,
            onConfirm = {
                setRefreshDialogPending(surface, false)
                allowRefreshSurface(surface, 3_000L)
                logRefreshDecision("listener-confirm", surface, "allowed", "user confirmed")
                runCatching { method.invoke(original, *(args ?: emptyArray())) }
                    .onFailure { logError("Confirmed refresh listener failed", it) }
            },
            onCancel = {
                setRefreshDialogPending(surface, false)
                setRefreshing(refreshView, false)
                logRefreshDecision("listener-cancel", surface, "blocked", "user cancelled")
            }
        )
        defaultResult(method.returnType)
    }
}


internal fun InstagramHooks.installNotificationHooks() {
    runSafe("Notification hooks") {
        val hook = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam<*>) {
                val notification = param.args.filterIsInstance<Notification>().firstOrNull() ?: return
                if (shouldBlockNotification(notification)) {
                    param.result = null
                    logInfo("Blocked Instagram DM media notification")
                }
            }
        }
        listOf("notify", "notifyAsUser", "notifyAsPackage").forEach { method ->
            XposedBridge.hookAllMethods(NotificationManager::class.java, method, hook)
        }
    }
}


internal fun InstagramHooks.installPreferenceHooks() {
    if (!preferenceHooksInstalled.compareAndSet(false, true)) return
    runSafe("SharedPreferences hooks") {
        val prefsClass = Class.forName("android.app.SharedPreferencesImpl")
        XposedBridge.hookAllMethods(
            prefsClass,
            "getBoolean",
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam<*>) {
                    val key = param.args.firstOrNull()?.toString()?.lowercase() ?: return
                    when {
                        state.disableVideoAutoPlay && key.contains("autoplay") && isReelsAutoplaySurfaceActive() && key.contains("disable") -> param.result = false
                        state.disableVideoAutoPlay && key.contains("autoplay") && isFeedAutoplaySurfaceActive() -> param.result = false
                        state.enableHighQualityStoryUpload && (key.contains("high_quality") || key.contains("usehighestquality")) -> param.result = true
                    }
                }
            }
        )
        XposedBridge.hookAllMethods(
            prefsClass,
            "getInt",
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam<*>) {
                    val key = param.args.firstOrNull()?.toString()?.lowercase(Locale.US) ?: return
                    val value = storyUploadQualityPreferenceOverride(key) ?: return
                    param.result = value
                }
            }
        )
        val editorClass = Class.forName("android.app.SharedPreferencesImpl\$EditorImpl")
        val editorHook = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam<*>) {
                val key = param.args.firstOrNull()?.toString()?.lowercase() ?: return
                if (state.doNotSaveRecentSearches && looksLikeRecentSearchStorageKey(key)) {
                    param.result = param.thisObject
                }
            }
        }
        XposedBridge.hookAllMethods(editorClass, "putBoolean", editorHook)
        XposedBridge.hookAllMethods(editorClass, "putString", editorHook)
        XposedBridge.hookAllMethods(editorClass, "putStringSet", editorHook)
    }
}

