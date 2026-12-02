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



internal fun InstagramHooks.installRecentSearchHooks() {
    val insertHook = object : XC_MethodHook() {
        override fun beforeHookedMethod(param: MethodHookParam<*>) {
            val table = param.args.firstOrNull() as? String ?: return
            val values = param.args.firstOrNull { it is ContentValues } as? ContentValues
            maybeCollectDirectChatNamesFromStorageWrite(table, values)
            if (!state.doNotSaveRecentSearches) return
            if (looksLikeRecentSearchStorageKey(table) || contentValuesLookLikeRecentSearch(values)) {
                param.result = 1L
                logInfo("Blocked Instagram recent-search database write")
            }
        }
    }
    val updateHook = object : XC_MethodHook() {
        override fun beforeHookedMethod(param: MethodHookParam<*>) {
            val table = param.args.firstOrNull() as? String ?: return
            val values = param.args.firstOrNull { it is ContentValues } as? ContentValues
            maybeCollectDirectChatNamesFromStorageWrite(table, values)
            if (!state.doNotSaveRecentSearches) return
            if (looksLikeRecentSearchStorageKey(table) || contentValuesLookLikeRecentSearch(values)) {
                param.result = 0
                logInfo("Blocked Instagram recent-search database update")
            }
        }
    }
    val execHook = object : XC_MethodHook() {
        override fun beforeHookedMethod(param: MethodHookParam<*>) {
            if (!state.doNotSaveRecentSearches) return
            val sql = param.args.firstOrNull()?.toString()?.trim()?.lowercase(Locale.US) ?: return
            if (isRecentSearchWriteSql(sql)) {
                param.result = null
                logInfo("Blocked Instagram recent-search SQL")
            }
        }
    }
    val statementHook = object : XC_MethodHook() {
        override fun beforeHookedMethod(param: MethodHookParam<*>) {
            if (!state.doNotSaveRecentSearches) return
            val sql = sqliteStatementSql(param.thisObject)?.trim()?.lowercase(Locale.US) ?: return
            if (!isRecentSearchWriteSql(sql)) return
            param.result = when ((param.method as? Method)?.name) {
                "executeInsert" -> 1L
                "executeUpdateDelete" -> 0
                else -> null
            }
            logInfo("Blocked Instagram recent-search SQLiteStatement")
        }
    }
    val compileStatementHook = object : XC_MethodHook() {
        override fun afterHookedMethod(param: MethodHookParam<*>) {
            val sql = param.args.firstOrNull()?.toString() ?: return
            val statement = param.result ?: return
            sqliteStatementSqlCache[statement] = sql
        }
    }
    runSafe("Recent search privacy SQLite hooks") {
        XposedBridge.hookAllMethods(SQLiteDatabase::class.java, "compileStatement", compileStatementHook)
        XposedBridge.hookAllMethods(SQLiteDatabase::class.java, "insert", insertHook)
        XposedBridge.hookAllMethods(SQLiteDatabase::class.java, "insertOrThrow", insertHook)
        XposedBridge.hookAllMethods(SQLiteDatabase::class.java, "replace", insertHook)
        XposedBridge.hookAllMethods(SQLiteDatabase::class.java, "replaceOrThrow", insertHook)
        XposedBridge.hookAllMethods(SQLiteDatabase::class.java, "insertWithOnConflict", insertHook)
        XposedBridge.hookAllMethods(SQLiteDatabase::class.java, "update", updateHook)
        XposedBridge.hookAllMethods(SQLiteDatabase::class.java, "updateWithOnConflict", updateHook)
        XposedBridge.hookAllMethods(SQLiteDatabase::class.java, "execSQL", execHook)
        XposedBridge.hookAllMethods(SQLiteStatement::class.java, "execute", statementHook)
        XposedBridge.hookAllMethods(SQLiteStatement::class.java, "executeInsert", statementHook)
        XposedBridge.hookAllMethods(SQLiteStatement::class.java, "executeUpdateDelete", statementHook)
    }
}


internal fun InstagramHooks.sqliteStatementSql(statement: Any?): String? {
    sqliteStatementSqlCache[statement]?.let { return it }
    var cls: Class<*>? = statement?.javaClass ?: return null
    while (cls != null && cls != Any::class.java) {
        listOf("mSql", "sql").forEach { fieldName ->
            runCatching {
                val field = cls.getDeclaredField(fieldName)
                field.isAccessible = true
                (field.get(statement) as? String)?.let { return it }
            }
        }
        cls = cls.superclass
    }
    return null
}


internal fun InstagramHooks.contentValuesLookLikeRecentSearch(values: ContentValues?): Boolean {
    values ?: return false
    var hasSearch = false
    var hasPersistence = false
    values.valueSet().forEach { entry ->
        val text = "${entry.key} ${entry.value}".lowercase(Locale.US)
        if (looksLikeRecentSearchStorageKey(text) || looksLikeRecentSearchPersistenceUrl(text)) return true
        if (text.contains("search") || text.contains("serp") || text.contains("typeahead")) hasSearch = true
        if (text.contains("recent") || text.contains("history") || text.contains("nullstate") ||
            text.contains("keyword") || text.contains("entity") || text.contains("profile_grid")
        ) {
            hasPersistence = true
        }
    }
    return hasSearch && hasPersistence
}


internal fun InstagramHooks.isRecentSearchWriteSql(sql: String): Boolean {
    return looksLikeRecentSearchStorageKey(sql) &&
        (sql.startsWith("insert") ||
            sql.startsWith("replace") ||
            sql.startsWith("update") ||
            sql.startsWith("delete") ||
            sql.startsWith("with "))
}


internal fun InstagramHooks.looksLikeRecentSearchStorageKey(value: String?): Boolean {
    val lower = value?.lowercase(Locale.US).orEmpty()
    return lower.contains("recent_search") ||
        lower.contains("recentsearch") ||
        lower.contains("search_history") ||
        lower.contains("searchhistory") ||
        lower.contains("keyword_search") ||
        lower.contains("search_nullstate") ||
        lower.contains("nullstate_search") ||
        lower.contains("search_typeahead") ||
        lower.contains("typeahead_search") ||
        lower.contains("search_recent") ||
        lower.contains("recently_searched") ||
        lower.contains("search_session")
}


internal fun InstagramHooks.installResourceHooks() {
    runSafe("Story ring view sizing hooks") {
        installStoryRingViewSizingHooks()
    }
}


internal fun InstagramHooks.installManualVideoPlayOverlayHooks() {
    if (!manualPlayOverlayHooksInstalled.compareAndSet(false, true)) return
    runSafe("Manual video play overlay hooks") {
        val drawableLoadHook = object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam<*>) {
                val resources = param.thisObject as? Resources ?: return
                val resId = param.args.firstOrNull() as? Int ?: return
                val drawable = param.result as? Drawable ?: return
                if (isManualVideoPlayDrawableResource(resources, resId)) rememberPlayDrawable(drawable)
            }
        }
        XposedBridge.hookAllMethods(Resources::class.java, "getDrawable", drawableLoadHook)
        XposedBridge.hookAllMethods(Resources::class.java, "getDrawableForDensity", drawableLoadHook)

        XposedBridge.hookAllMethods(
            ImageView::class.java,
            "setImageResource",
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam<*>) {
                    val imageView = param.thisObject as? ImageView ?: return
                    val resId = param.args.firstOrNull() as? Int ?: return
                    if (isManualVideoPlayDrawableResource(imageView.resources, resId)) markPlayDrawableView(imageView)
                }
            }
        )
        XposedBridge.hookAllMethods(
            ImageView::class.java,
            "setImageDrawable",
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam<*>) {
                    val imageView = param.thisObject as? ImageView ?: return
                    val drawable = param.args.firstOrNull() as? Drawable ?: return
                    if (isRememberedPlayDrawable(drawable)) markPlayDrawableView(imageView)
                }
            }
        )

        val clickHook = object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam<*>) {
                if (!state.disableVideoAutoPlay) return
                val view = param.thisObject as? View ?: return
                if (isManualVideoPlayTarget(view)) schedulePlayOverlayHide(view)
            }
        }
        XposedBridge.hookAllMethods(View::class.java, "performClick", clickHook)
        XposedBridge.hookAllMethods(View::class.java, "callOnClick", clickHook)
    }
}


internal fun InstagramHooks.schedulePlayOverlayHide(clickedView: View) {
    val hide = Runnable { hideNearbyPlayOverlays(clickedView) }
    clickedView.post(hide)
    clickedView.postDelayed(hide, 80L)
    clickedView.postDelayed(hide, 250L)
    clickedView.postDelayed(hide, 700L)
}


internal fun InstagramHooks.hideNearbyPlayOverlays(clickedView: View) {
    val anchor = closestPlayOverlayView(clickedView) ?: clickedView
    hidePlayOverlayIfSafe(anchor)
    hidePlayOverlayDescendants(anchor, 0)

    var current: View? = anchor
    var depth = 0
    while (current != null && depth++ < 5) {
        val parentView = current.parent as? View ?: break
        if (isPlayOverlayContainer(parentView)) hidePlayOverlayIfSafe(parentView)
        hidePlayOverlayDescendants(parentView, 0)
        current = parentView
    }
}


internal fun InstagramHooks.closestPlayOverlayView(view: View): View? {
    var current: View? = view
    var depth = 0
    while (current != null && depth++ < 7) {
        if (isHideablePlayOverlay(current)) return current
        current = current.parent as? View
    }
    return null
}


internal fun InstagramHooks.hidePlayOverlayDescendants(view: View, depth: Int) {
    if (view !is ViewGroup || depth > 4) return
    val childCount = minOf(view.childCount, 80)
    for (i in 0 until childCount) {
        val child = view.getChildAt(i)
        hidePlayOverlayIfSafe(child)
        hidePlayOverlayDescendants(child, depth + 1)
    }
}


internal fun InstagramHooks.hidePlayOverlayIfSafe(view: View) {
    if (!isHideablePlayOverlay(view)) return
    view.isPressed = false
    view.visibility = View.GONE
}


internal fun InstagramHooks.isManualVideoPlayTarget(view: View): Boolean {
    if (isMarkedPlayDrawableView(view) && hasVideoContext(view)) return true

    var current: View? = view
    var depth = 0
    while (current != null && depth++ < 7) {
        val name = resourceEntryName(current)
        if (isStrongPlayOverlayName(name)) return true
        if (isGenericPlayOverlayName(name) && hasVideoContext(current)) return true
        current = current.parent as? View
    }
    return false
}


internal fun InstagramHooks.isHideablePlayOverlay(view: View): Boolean {
    if (isMainVideoSurface(view)) return false
    if (isMarkedPlayDrawableView(view) && hasVideoContext(view)) return true

    val name = resourceEntryName(view)
    return isStrongPlayOverlayName(name) || (isGenericPlayOverlayName(name) && hasVideoContext(view))
}


internal fun InstagramHooks.isPlayOverlayContainer(view: View): Boolean {
    return when (resourceEntryName(view)) {
        "view_play_button_container",
        "play_button_stub",
        "play_icon_view_stub",
        "zero_rating_video_play_button_stub" -> true
        else -> false
    }
}


internal fun InstagramHooks.hasVideoContext(view: View): Boolean {
    var current: View? = view
    var depth = 0
    while (current != null && depth++ < 8) {
        val name = resourceEntryName(current)
        if (name != null && (
                name.contains("video") ||
                    name.contains("clips") ||
                    name.contains("reel") ||
                    name.contains("media")
                )
        ) {
            return true
        }
        current = current.parent as? View
    }
    return false
}


internal fun InstagramHooks.isMainVideoSurface(view: View): Boolean {
    return when (resourceEntryName(view)) {
        "video_player_container",
        "video_player_view",
        "clips_video_player",
        "clips_video_container",
        "map_video_player_container",
        "content_note_quick_reply_video_player_container" -> true
        else -> false
    }
}


internal fun InstagramHooks.isStrongPlayOverlayName(name: String?): Boolean {
    return when (name) {
        "video_play_icon",
        "video_play_pause_button",
        "video_play_toggle_button",
        "fullscreen_video_play_icon",
        "clips_play_button",
        "view_play_button",
        "view_play_button_container",
        "zero_rating_video_play_button_stub" -> true
        else -> false
    }
}


internal fun InstagramHooks.isGenericPlayOverlayName(name: String?): Boolean {
    return when (name) {
        "play_button",
        "play_button_stub",
        "play_icon_view_stub",
        "suggested_media_play_button",
        "question_media_play_button",
        "mention_thumbnail_video_play_button" -> true
        else -> false
    }
}


internal fun InstagramHooks.isManualVideoPlayDrawableResource(resources: Resources?, resId: Int): Boolean {
    if (resources == null || resId == 0) return false
    return runCatching {
        resId > 0x00FFFFFF && resources.getResourceTypeName(resId) == "drawable" &&
            resourceEntryName(resources, resId).let { it == "play_button" || it == "play_button_large" }
    }.getOrDefault(false)
}


internal fun InstagramHooks.rememberPlayDrawable(drawable: Drawable) {
    manualPlayDrawables += drawable
    drawable.constantState?.let { manualPlayDrawableStates += it }
}


internal fun InstagramHooks.isRememberedPlayDrawable(drawable: Drawable?): Boolean {
    drawable ?: return false
    if (manualPlayDrawables.contains(drawable)) return true
    val constantState = drawable.constantState ?: return false
    return manualPlayDrawableStates.contains(constantState)
}


internal fun InstagramHooks.markPlayDrawableView(imageView: ImageView) {
    manualPlayDrawableViews += imageView
}


internal fun InstagramHooks.isMarkedPlayDrawableView(view: View): Boolean {
    return view is ImageView && manualPlayDrawableViews.contains(view)
}


internal fun InstagramHooks.installMonetThemeHooks() {
    if (!monetHooksInstalled.compareAndSet(false, true)) return
    runSafe("Monet theme hooks") {
        val colorHook = object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam<*>) {
                if (!monetActive()) return
                val resources = param.thisObject as? Resources ?: return
                val resId = param.args.firstOrNull() as? Int ?: return
                val original = param.result as? Int ?: return
                monetColorForResource(resources, resId, original)?.let { param.result = it }
            }
        }
        XposedBridge.hookAllMethods(Resources::class.java, "getColor", colorHook)

        XposedBridge.hookAllMethods(
            Resources::class.java,
            "getColorStateList",
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam<*>) {
                    if (!monetActive()) return
                    val resources = param.thisObject as? Resources ?: return
                    val resId = param.args.firstOrNull() as? Int ?: return
                    val name = resourceEntryName(resources, resId) ?: return
                    if (!isInstagramResource(resources, resId)) return
                    monetColorStateListForName(name, param.result as? ColorStateList)?.let { param.result = it }
                }
            }
        )

        XposedBridge.hookAllMethods(
            Resources.Theme::class.java,
            "resolveAttribute",
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam<*>) {
                    if (!monetActive() || param.result != true) return
                    val theme = param.thisObject as? Resources.Theme ?: return
                    val attrId = param.args.getOrNull(0) as? Int ?: return
                    val value = param.args.getOrNull(1) as? TypedValue ?: return
                    val attrName = resourceEntryName(theme.resources, attrId)
                    val original = if (isColorValue(value)) value.data else null
                    val replacement = if (value.resourceId != 0) {
                        monetColorForResource(theme.resources, value.resourceId, original)
                    } else null
                    val resolved = replacement ?: monetColorForThemeAttr(attrName, original) ?: return
                    value.data = resolved
                    if (value.resourceId == 0) value.type = TypedValue.TYPE_INT_COLOR_ARGB8
                    param.result = true
                }
            }
        )

        XposedBridge.hookAllMethods(
            TypedArray::class.java,
            "getColor",
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam<*>) {
                    if (!monetActive()) return
                    val array = param.thisObject as? TypedArray ?: return
                    val index = param.args.firstOrNull() as? Int ?: return
                    val original = param.result as? Int ?: return
                    monetColorForTypedValue(array.resources, array.peekValue(index), original)?.let { param.result = it }
                }
            }
        )

        XposedBridge.hookAllMethods(
            TypedArray::class.java,
            "getColorStateList",
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam<*>) {
                    if (!monetActive()) return
                    val array = param.thisObject as? TypedArray ?: return
                    val index = param.args.firstOrNull() as? Int ?: return
                    val value = array.peekValue(index) ?: return
                    if (value.resourceId == 0) return
                    val resources = array.resources
                    val name = resourceEntryName(resources, value.resourceId) ?: return
                    if (!isInstagramResource(resources, value.resourceId)) return
                    monetColorStateListForName(name, param.result as? ColorStateList)?.let { param.result = it }
                }
            }
        )

        XposedBridge.hookAllMethods(
            GradientDrawable::class.java,
            "setColor",
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam<*>) {
                    val palette = monetPalette() ?: return
                    return
                    when (val arg = param.args[0]) {
                        is Int -> monetShapeColorReplacement(arg, palette)?.let { param.args[0] = it }
                        is ColorStateList -> monetShapeColorReplacement(arg.defaultColor, palette)
                            ?.let { param.args[0] = ColorStateList.valueOf(it) }
                    }
                }
            }
        )

        XposedBridge.hookAllMethods(
            View::class.java,
            "setBackgroundColor",
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam<*>) {
                    if (!monetActive()) return
                    val view = param.thisObject as? View ?: return
                    val original = param.args.firstOrNull() as? Int ?: return
                    clearMonetAppliedBackground(view)
                    monetBackgroundColorForView(view, original)?.let { param.args[0] = it }
                }
            }
        )

        XposedBridge.hookAllMethods(
            View::class.java,
            "setBackgroundTintList",
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam<*>) {
                    if (!monetActive()) return
                    val view = param.thisObject as? View ?: return
                    val original = param.args.firstOrNull() as? ColorStateList ?: return
                    clearMonetAppliedBackground(view)
                    monetBackgroundTintForView(view, original)?.let { param.args[0] = it }
                }
            }
        )

        val backgroundHook = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam<*>) {
                (param.thisObject as? View)?.let(::clearMonetAppliedBackground)
            }

            override fun afterHookedMethod(param: MethodHookParam<*>) {
                if (!monetActive()) return
                val view = param.thisObject as? View ?: return
                recolorMonetAssignedBackground(view, view.background)
            }
        }
        XposedBridge.hookAllMethods(View::class.java, "setBackground", backgroundHook)
        XposedBridge.hookAllMethods(View::class.java, "setBackgroundResource", backgroundHook)

        XposedBridge.hookAllMethods(
            TextView::class.java,
            "setHint",
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam<*>) {
                    if (monetActive()) (param.thisObject as? TextView)?.let(::handleMonetTextSignal)
                }
            }
        )
    }
}


internal fun InstagramHooks.installGestureHooks() {
    // Double-tap like is handled through the source-shaped DexKit hooks below.
}


internal fun InstagramHooks.installInstagramImageHooks() {
    if (!instagramImageHooksInstalled.compareAndSet(false, true)) return
    runSafe("Instagram image URL hooks") {
        val imageViewClass = listOf(
            "com.instagram.common.ui.widget.imageview.IgImageView",
            "com.instagram.common.p066ui.widget.imageview.IgImageView"
        ).firstNotNullOfOrNull { className ->
            runCatching { Class.forName(className, false, appClassLoader) }.getOrNull()
        } ?: return@runSafe

        imageViewClass.declaredMethods
            .filter { method -> method.name == "setUrl" && method.parameterTypes.isNotEmpty() }
            .forEach { method ->
                method.isAccessible = true
                XposedBridge.hookMethod(
                    method,
                    object : XC_MethodHook() {
                        override fun afterHookedMethod(param: MethodHookParam<*>) {
                            val view = param.thisObject as? View ?: return
                            if (shouldBypassGenericMediaCaptureForScroll(view)) return
                            val url = param.args.firstNotNullOfOrNull(::imageUrlFromObject) ?: return
                            if (isHttpImageUrl(url)) {
                                storyTrayImageUrls[view] = url
                                val profileUrl = looksLikeProfileImageUrl(url)
                                if (profileUrl) {
                                    if (isTrustedProfilePictureContext(view)) {
                                        highQualityProfilePictureUrl(url).let { expandedUrl ->
                                            lastExpandedProfilePicUrl = expandedUrl
                                            lastProfilePicUrl = expandedUrl
                                        }
                                    }
                                } else {
                                    val directFallback = shouldRememberIgImageDmFallback(view)
                                    if (directFallback || shouldRememberGenericMediaUrlNow()) {
                                        rememberMediaUrl(url, directFallback)
                                    }
                                }
                            }
                        }
                    }
                )
        }
        logInfo("Installed Instagram image URL capture on ${imageViewClass.name}")
    }
}


internal fun InstagramHooks.installPostMediaUrlCaptureHooks() {
    if (!postMediaUrlCaptureHooksInstalled.compareAndSet(false, true)) return
    runSafe("Post media Uri capture") {
        XposedBridge.hookAllMethods(
            Uri::class.java,
            "parse",
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam<*>) {
                    if (shouldBypassGenericMediaCaptureForScroll()) return
                    val url = param.args.firstOrNull() as? String ?: return
                    if (state.enablePostDownload &&
                        maybeLooksLikeMediaUrlFast(url) &&
                        looksLikeMediaUrl(url) &&
                        !looksLikeProfileImageUrl(url) &&
                        shouldRememberGenericMediaUrlNow()
                    ) {
                        rememberMediaUrl(url)
                    }
                }
            }
        )
    }
}


internal fun InstagramHooks.installHighQualityUploadHooks() {
    if (!highQualityUploadHooksInstalled.compareAndSet(false, true)) return
    runSafe("High quality upload hooks") {
        XposedBridge.hookAllMethods(
            Bitmap::class.java,
            "compress",
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam<*>) {
                    maybeUpgradeUploadQuality(param, 1, "Bitmap.compress")
                }
            }
        )
    }
    runSafe("Native JPEG upload quality hooks") {
        hookNativeJpegTranscoderQualityIfAvailable()
        XposedBridge.hookAllMethods(
            ClassLoader::class.java,
            "loadClass",
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam<*>) {
                    val name = param.args.firstOrNull() as? String ?: return
                    if (name == "com.facebook.imagepipeline.nativecode.NativeJpegTranscoder") {
                        hookNativeJpegTranscoderQualityIfAvailable(param.result as? Class<*>)
                    }
                }
            }
        )
    }
    runSafe("MediaCodec upload quality hooks") {
        XposedBridge.hookAllMethods(
            MediaCodec::class.java,
            "configure",
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam<*>) {
                    maybeUpgradeUploadMediaFormat(param)
                }
            }
        )
    }
    runSafe("Instagram story renderer quality hook") {
        installImageRendererSaveQualityDexHooks()
    }
}


internal fun InstagramHooks.maybeUpgradeUploadMediaFormat(param: XC_MethodHook.MethodHookParam<*>) {
    if (probingHeicUploadEncoder.get()) return
    val format = param.args.firstOrNull { it is MediaFormat } as? MediaFormat ?: return
    if (!stackLooksLikeUploadPreparation()) return
    val surface = currentUploadSurface()
    val allowed = (surface == UploadSurface.STORY || surface == UploadSurface.UNKNOWN) &&
        state.enableHighQualityStoryUpload
    if (!allowed) return
    val mime = runCatching { format.getString(MediaFormat.KEY_MIME) }.getOrNull().orEmpty()
    if (!mime.startsWith("image/", ignoreCase = true) && !mime.startsWith("video/", ignoreCase = true)) return
    val previous = runCatching { format.getInteger(MediaFormat.KEY_QUALITY) }.getOrNull()
    if (previous != null && previous >= TARGET_STORY_UPLOAD_QUALITY) {
        if (uploadQualityLogCount++ < 12) {
            logInfo("MediaCodec upload quality already $previous surface=$surface mime=$mime")
        }
        return
    }
    format.setInteger(MediaFormat.KEY_QUALITY, TARGET_STORY_UPLOAD_QUALITY)
    if (uploadQualityLogCount++ < 12) {
        logInfo("MediaCodec upload quality ${previous ?: "unset"} -> $TARGET_STORY_UPLOAD_QUALITY surface=$surface mime=$mime stack=${uploadQualityStackSnippet()}")
    }
}


internal fun InstagramHooks.uploadQualityStackSnippet(): String {
    return Thread.currentThread().stackTrace
        .asSequence()
        .map { "${it.className}.${it.methodName}" }
        .filter { frame ->
            frame.startsWith("X.") ||
                frame.contains("instagram", ignoreCase = true) ||
                frame.contains("quickcapture", ignoreCase = true) ||
                frame.contains("pendingmedia", ignoreCase = true)
        }
        .take(8)
        .joinToString(" <- ")
}


internal fun InstagramHooks.installHeicUploadFallbackHooks() {
    if (!heicUploadFallbackHooksInstalled.compareAndSet(false, true)) return
    runSafe("HEIC upload fallback hooks") {
        Thread({
            shouldUseHeicUploadFallback()
        }, "PurrfectHeicUploadProbe").apply {
            isDaemon = true
            start()
        }
        XposedBridge.hookAllMethods(
            MediaCodecList::class.java,
            "findEncoderForFormat",
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam<*>) {
                    val format = param.args.firstOrNull() as? MediaFormat ?: return
                    val mime = runCatching { format.getString(MediaFormat.KEY_MIME) }.getOrNull().orEmpty()
                    if (probingHeicUploadEncoder.get()) return
                    if (!isHeicMime(mime) || !stackLooksLikeUploadPreparation() || !shouldUseHeicUploadFallback()) return
                    param.result = null
                    logInfo("Avoided Instagram HEIC upload encoder selection")
                }
            }
        )
        XposedBridge.hookAllMethods(
            MediaCodec::class.java,
            "createEncoderByType",
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam<*>) {
                    val mime = param.args.firstOrNull() as? String ?: return
                    if (probingHeicUploadEncoder.get()) return
                    if (!isHeicMime(mime) || !stackLooksLikeUploadPreparation() || !shouldUseHeicUploadFallback()) return
                    param.throwable = IOException("Purrfect disabled HEIC upload encoder to allow JPEG fallback")
                    logInfo("Forced Instagram HEIC upload encoder fallback")
                }
            }
        )
        XposedBridge.hookAllMethods(
            MediaCodec::class.java,
            "createByCodecName",
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam<*>) {
                    val name = param.args.firstOrNull()?.toString()?.lowercase(Locale.US) ?: return
                    if (probingHeicUploadEncoder.get()) return
                    if (!name.contains("heic") || !stackLooksLikeUploadPreparation() || !shouldUseHeicUploadFallback()) return
                    param.throwable = IOException("Purrfect disabled HEIC upload codec to allow JPEG fallback")
                    logInfo("Forced Instagram HEIC codec-name upload fallback: $name")
                }
            }
        )
    }
}


internal fun InstagramHooks.hookNativeJpegTranscoderQualityIfAvailable(loadedClass: Class<*>? = null) {
    if (nativeJpegTranscoderHooksInstalled) return
    val transcoder = loadedClass ?: runCatching {
        Class.forName("com.facebook.imagepipeline.nativecode.NativeJpegTranscoder", false, appClassLoader)
    }.getOrNull() ?: return
    if (transcoder.name != "com.facebook.imagepipeline.nativecode.NativeJpegTranscoder") return
    nativeJpegTranscoderHooksInstalled = true
    var hooked = 0
    listOf("nativeTranscodeJpeg", "nativeTranscodeJpegWithExifOrientation").forEach { methodName ->
        transcoder.declaredMethods
            .filter { method -> method.name == methodName && method.parameterTypes.lastOrNull() == java.lang.Integer.TYPE }
            .forEach { method ->
                method.isAccessible = true
                val qualityIndex = method.parameterTypes.lastIndex
                XposedBridge.hookMethod(
                    method,
                    object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam<*>) {
                            maybeUpgradeUploadQuality(param, qualityIndex, methodName)
                        }
                    }
                )
                hooked++
            }
    }
    logInfo("Installed native JPEG upload quality hooks=$hooked")
}


internal fun InstagramHooks.installImageRendererSaveQualityDexHooks() {
    val cached = if (InstagramDexKitCache.isCacheValid()) {
        InstagramDexKitCache.loadMethods("ImageRendererSaveQuality_v6", appClassLoader).orEmpty()
    } else {
        emptyList()
    }
    if (cached.isNotEmpty()) {
        hookImageRendererSaveQualityMethods(cached, "cached")
        installImageRendererEncoderConstructorHooks()
        installImageRendererLoggerQualityHook()
        return
    }

    val candidates = LinkedHashSet<Method>()
    listOf(
        dexBridge.findMethodRefsUsingStrings("ImageRendererSaveHelper"),
        dexBridge.findMethodRefsUsingStrings("Rendered", "UPLOAD"),
        dexBridge.findMethodRefsUsingStrings("highres")
    ).flatten().forEach { ref ->
        ref.method?.takeIf(::isImageRendererSaveQualityCandidate)?.let(candidates::add)
    }
    dexBridge.findMethodsUsingNumbersConstrained(
        numbers = listOf(84, 320, 1440),
        returnType = "void"
    ).filterTo(candidates, ::isImageRendererSaveQualityCandidate)
    dexBridge.findMethodsUsingStrings(
        "Unable to get video file path to fetch frame.",
        "Bitmap compression failed for timeUs=%d output=%s"
    ).filterTo(candidates, ::isImageRendererSaveQualityCandidate)
    val highresMethods = dexBridge.findMethodsUsingStrings("highres")
    highresMethods
        .map { it.declaringClass }
        .distinctBy { it.name }
        .forEach { rendererUtility ->
            rendererUtility.declaredMethods
                .filter(::isImageRendererQualityCalculator)
                .forEach(candidates::add)
        }
    XposedBridge.log("[${InstagramFeatureState.TAG}] ImageRendererSaveHelper DexKit candidates=${candidates.size} highres=${highresMethods.size}")
    installImageRendererEncoderConstructorHooks()
    installImageRendererLoggerQualityHook()

    val hooked = hookImageRendererSaveQualityMethods(candidates.toList(), "dexkit")
    if (hooked.isNotEmpty()) InstagramDexKitCache.saveMethods("ImageRendererSaveQuality_v6", hooked)
}


internal fun InstagramHooks.installImageRendererLoggerQualityHook() {
    runCatching {
        listOf(
            android.util.Log::class.java.getDeclaredMethod("w", String::class.java, String::class.java),
            android.util.Log::class.java.getDeclaredMethod("w", String::class.java, String::class.java, Throwable::class.java)
        ).forEach { method ->
            val key = "android-log:" + hookKey(method)
            if (!imageRendererQualityHookedMethods.add(key)) return@forEach
            XposedBridge.hookMethod(
                method,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam<*>) {
                        if (!recentStoryComposerSeen() && !recentStoryShareTap()) return
                        val tag = param.args.getOrNull(0) as? String ?: return
                        if (tag != "ImageRendererSaveHelper") return
                        val message = param.args.getOrNull(1) as? String ?: return
                        if (!message.startsWith("Rendered UPLOAD quality ")) return
                        val upgraded = message.replace(
                            Regex("Rendered UPLOAD quality \\d+"),
                            "Rendered UPLOAD quality $TARGET_STORY_UPLOAD_QUALITY"
                        )
                        if (upgraded != message) {
                            param.args[1] = upgraded
                            if (uploadQualityLogCount++ < 12) {
                                logInfo("ImageRendererSaveHelper Android Log quality text -> $TARGET_STORY_UPLOAD_QUALITY")
                            }
                        }
                    }
                }
            )
        }
    }.onFailure { throwable ->
        logError("Failed ImageRendererSaveHelper Android Log hook", throwable)
    }
    val cached = if (InstagramDexKitCache.isCacheValid()) {
        InstagramDexKitCache.loadMethods("ImageRendererLoggerQuality_v1", appClassLoader).orEmpty()
    } else {
        emptyList()
    }
    val methods = cached.ifEmpty {
        dexBridge.findMethodRefsUsingStrings("ImageRendererSaveHelper")
            .flatMap { it.invokes }
            .mapNotNull { it.method }
            .filter { method ->
                method.returnType == Void.TYPE &&
                    method.parameterTypes.size >= 2 &&
                    method.parameterTypes[0] == String::class.java &&
                    method.parameterTypes[1] == String::class.java
            }
            .distinctBy(::hookKey)
    }
    var hooked = 0
    methods.forEach { method ->
        val key = "logger:" + hookKey(method)
        if (!imageRendererQualityHookedMethods.add(key)) return@forEach
        runCatching {
            method.isAccessible = true
            XposedBridge.hookMethod(
                method,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam<*>) {
                        if (!recentStoryComposerSeen() && !recentStoryShareTap()) return
                        val tag = param.args.getOrNull(0) as? String ?: return
                        if (tag != "ImageRendererSaveHelper") return
                        val message = param.args.getOrNull(1) as? String ?: return
                        if (!message.startsWith("Rendered UPLOAD quality ")) return
                        val upgraded = message.replace(
                            Regex("Rendered UPLOAD quality \\d+"),
                            "Rendered UPLOAD quality $TARGET_STORY_UPLOAD_QUALITY"
                        )
                        if (upgraded == message) return
                        param.args[1] = upgraded
                        if (uploadQualityLogCount++ < 12) {
                            logInfo("ImageRendererSaveHelper logger quality text -> $TARGET_STORY_UPLOAD_QUALITY via ${method.declaringClass.name}.${method.name}")
                        }
                    }
                }
            )
            hooked++
        }.onFailure { throwable ->
            imageRendererQualityHookedMethods.remove(key)
            logError("Failed ImageRendererSaveHelper logger hook ${method.declaringClass.name}.${method.name}", throwable)
        }
    }
    if (hooked > 0 && cached.isEmpty()) InstagramDexKitCache.saveMethods("ImageRendererLoggerQuality_v1", methods)
    logInfo("Installed ImageRendererSaveHelper logger quality hooks=$hooked")
}


internal fun InstagramHooks.installImageRendererEncoderConstructorHooks() {
    val cachedClass = if (InstagramDexKitCache.isCacheValid()) {
        InstagramDexKitCache.loadString("ImageRendererHeifEncoderClass_v1")
    } else {
        null
    }
    val classNames = cachedClass?.let(::listOf) ?: dexBridge.findClassNamesUsingStrings("HeifEncoderThread", "invalid encoder inputs")
    var hooked = 0
    classNames.forEach { className ->
        val clazz = runCatching { Class.forName(className, false, appClassLoader) }.getOrNull() ?: return@forEach
        clazz.declaredConstructors
            .filter { constructor ->
                constructor.parameterTypes.count { it == java.lang.Integer.TYPE || it == java.lang.Integer::class.java } >= 3
            }
            .forEach { constructor ->
                val key = clazz.name + constructor.parameterTypes.joinToString(prefix = "(", postfix = ")") { it.name }
                if (!imageRendererQualityHookedConstructors.add(key)) return@forEach
                constructor.isAccessible = true
                XposedBridge.hookMethod(
                    constructor,
                    object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam<*>) {
                            if (!recentStoryComposerSeen() && !recentStoryShareTap()) return
                            var changed = false
                            param.args.indices.forEach { index ->
                                val value = param.args[index] as? Int ?: return@forEach
                                if (value in 80 until TARGET_STORY_UPLOAD_QUALITY) {
                                    param.args[index] = TARGET_STORY_UPLOAD_QUALITY
                                    changed = true
                                }
                            }
                            if (changed && uploadQualityLogCount++ < 12) {
                                logInfo("ImageRendererSaveHelper encoder constructor quality -> $TARGET_STORY_UPLOAD_QUALITY via ${clazz.name}")
                            }
                        }
                    }
                )
                hooked++
            }
        if (hooked > 0) InstagramDexKitCache.saveString("ImageRendererHeifEncoderClass_v1", className)
    }
    XposedBridge.log("[${InstagramFeatureState.TAG}] Installed ImageRendererSaveHelper encoder constructor hooks=$hooked")
}


internal fun InstagramHooks.isImageRendererSaveQualityCandidate(method: Method): Boolean {
    val className = method.declaringClass.name
    if (!className.startsWith("X.") && !className.contains("instagram", ignoreCase = true)) return false
    if (method.parameterTypes.size > 12) return false
    if (Modifier.isAbstract(method.modifiers) || Modifier.isNative(method.modifiers)) return false
    return true
}


internal fun InstagramHooks.isImageRendererQualityCalculator(method: Method): Boolean {
    val className = method.declaringClass.name
    if (!className.startsWith("X.") && !className.contains("instagram", ignoreCase = true)) return false
    if (method.returnType != java.lang.Integer.TYPE) return false
    if (method.parameterTypes.any { it == java.lang.Boolean.TYPE || it == java.lang.Boolean::class.java }) return false
    if (method.parameterTypes.count { it == java.lang.Integer.TYPE || it == java.lang.Integer::class.java } != 1) return false
    if (method.parameterTypes.size !in 1..2) return false
    if (Modifier.isAbstract(method.modifiers) || Modifier.isNative(method.modifiers)) return false
    return true
}


internal fun InstagramHooks.hookImageRendererSaveQualityMethods(methods: List<Method>, source: String): List<Method> {
    val hooked = mutableListOf<Method>()
    methods.forEach { method ->
        val key = hookKey(method)
        if (!imageRendererQualityHookedMethods.add(key)) return@forEach
        runCatching {
            method.isAccessible = true
            XposedBridge.hookMethod(
                method,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam<*>) {
                        if (!recentStoryComposerSeen() && !recentStoryShareTap()) return
                        var changed = false
                        param.args.indices.forEach { index ->
                            val text = param.args[index] as? String
                            if (text != null && text.contains("Rendered UPLOAD quality ")) {
                                val upgraded = text.replace(Regex("Rendered UPLOAD quality \\d+"), "Rendered UPLOAD quality $TARGET_STORY_UPLOAD_QUALITY")
                                if (upgraded != text) {
                                    param.args[index] = upgraded
                                    changed = true
                                }
                                return@forEach
                            }
                            val value = param.args[index] as? Int ?: return@forEach
                            if (value in 80 until TARGET_STORY_UPLOAD_QUALITY) {
                                param.args[index] = TARGET_STORY_UPLOAD_QUALITY
                                changed = true
                            }
                        }
                        changed = upgradeRendererQualityFields(param.thisObject, 2) || changed
                        param.args.forEach { arg ->
                            changed = upgradeRendererQualityFields(arg, 2) || changed
                        }
                        if (changed && uploadQualityLogCount++ < 12) {
                            logInfo("ImageRendererSaveHelper quality -> $TARGET_STORY_UPLOAD_QUALITY via ${method.declaringClass.name}.${method.name}")
                        }
                    }

                    override fun afterHookedMethod(param: MethodHookParam<*>) {
                        if (!isImageRendererQualityCalculator(method)) return
                        if (!recentStoryComposerSeen() && !recentStoryShareTap()) return
                        val previous = param.result as? Int ?: return
                        if (previous >= TARGET_STORY_UPLOAD_QUALITY) return
                        param.result = TARGET_STORY_UPLOAD_QUALITY
                        if (uploadQualityLogCount++ < 12) {
                            logInfo("ImageRendererSaveHelper calculated quality $previous -> $TARGET_STORY_UPLOAD_QUALITY via ${method.declaringClass.name}.${method.name}")
                        }
                    }
                }
            )
            hooked += method
        }.onFailure { throwable ->
            imageRendererQualityHookedMethods.remove(key)
            logError("Failed ImageRendererSaveHelper quality hook ${method.declaringClass.name}.${method.name}", throwable)
        }
    }
    logInfo("Installed ImageRendererSaveHelper quality hooks=${hooked.size} source=$source")
    return hooked
}


internal fun InstagramHooks.hookKey(method: Method): String {
    return buildString {
        append(method.declaringClass.name).append('#').append(method.name).append('(')
        method.parameterTypes.forEach { append(it.name).append(';') }
        append(')').append(method.returnType.name)
    }
}


internal fun InstagramHooks.upgradeRendererQualityFields(target: Any?, depth: Int): Boolean {
    if (target == null || depth < 0) return false
    val clsName = target.javaClass.name
    if (clsName.startsWith("java.") || clsName.startsWith("android.")) return false
    var changed = false
    var cls: Class<*>? = target.javaClass
    while (cls != null && cls != Any::class.java) {
        cls.declaredFields.forEach { field ->
            if (Modifier.isStatic(field.modifiers)) return@forEach
            runCatching {
                field.isAccessible = true
                when (field.type) {
                    java.lang.Integer.TYPE -> {
                        val value = field.getInt(target)
                        if (value in 80 until TARGET_STORY_UPLOAD_QUALITY) {
                            field.setInt(target, TARGET_STORY_UPLOAD_QUALITY)
                            changed = true
                        }
                    }
                    java.lang.Integer::class.java -> {
                        val value = field.get(target) as? Int
                        if (value != null && value in 80 until TARGET_STORY_UPLOAD_QUALITY) {
                            field.set(target, TARGET_STORY_UPLOAD_QUALITY)
                            changed = true
                        }
                    }
                    else -> if (depth > 0 && field.type.name.startsWith("X.")) {
                        changed = upgradeRendererQualityFields(field.get(target), depth - 1) || changed
                    }
                }
            }
        }
        cls = cls.superclass
    }
    return changed
}


internal fun InstagramHooks.installStartVideosWithSoundHooks() {
    if (!startVideosWithSoundHooksInstalled.compareAndSet(false, true)) return
    val shouldForceSound = { shouldForceInstagramSound() }
    logInfo(
        "Installing start-with-sound hooks feed=${state.feedVideosStartWithSound} stories=${state.storiesStartWithSound} " +
            "userMutedUntilRestart=$userMutedInstagramSoundUntilRestart"
    )
    fun hookBooleanFalse(className: String, methodName: String) {
        runSafe("Start-with-sound $className.$methodName") {
            val cls = Class.forName(className, false, appClassLoader)
            XposedBridge.hookAllMethods(
                cls,
                methodName,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam<*>) {
                        if (shouldForceSound()) {
                            logInfoThrottled("sound:boolean:$className.$methodName", 4_000L) {
                                "Start-with-sound forced muted boolean=false method=$className.$methodName"
                            }
                            param.result = false
                        }
                    }
                }
            )
            logInfo("Hooked start-with-sound boolean $className.$methodName")
        }
    }

    listOf(
        "com.instagram.api.schemas.AudioMutingInfo" to "Cnm",
        "com.instagram.api.schemas.AudioMutingInfo" to "DXu",
        "com.instagram.api.schemas.ImmutablePandoAudioMutingInfo" to "Cnm",
        "com.instagram.api.schemas.ImmutablePandoAudioMutingInfo" to "DXu",
        "com.instagram.api.schemas.OriginalSoundData" to "DVu",
        "com.instagram.api.schemas.ImmutablePandoOriginalSoundData" to "DVu",
        "com.instagram.api.schemas.AudioMutingInfo" to "CLG",
        "com.instagram.api.schemas.AudioMutingInfo" to "Cvw",
        "com.instagram.api.schemas.ImmutablePandoAudioMutingInfo" to "CLG",
        "com.instagram.api.schemas.ImmutablePandoAudioMutingInfo" to "Cvw",
        "com.instagram.api.schemas.OriginalSoundData" to "Ctf",
        "com.instagram.api.schemas.ImmutablePandoOriginalSoundData" to "Ctf",
        "com.instagram.api.schemas.OriginalSoundConsumptionInfo" to "Dg4",
        "com.instagram.api.schemas.ImmutablePandoOriginalSoundConsumptionInfo" to "Dg4"
    ).forEach { (className, methodName) -> hookBooleanFalse(className, methodName) }

    runSafe("MediaPlayer start-with-sound") {
        XposedBridge.hookAllMethods(
            MediaPlayer::class.java,
            "setVolume",
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam<*>) {
                    if (param.args.size < 2) return
                    val left = param.args[0]
                    val right = param.args[1]
                    if (shouldDeferStartWithSoundForInputBusy()) return
                    if (maybeRememberManualInstagramSoundMuteFromVolume("MediaPlayer.setVolume", left, right)) return
                    if (!shouldForceSound()) return
                    param.args[0] = 1.0f
                    param.args[1] = 1.0f
                    logInfoThrottled("sound:mediaplayer-volume", 4_000L) {
                        "Start-with-sound MediaPlayer.setVolume forced $left,$right -> 1.0,1.0"
                    }
                }
            }
        )
        logInfo("Hooked start-with-sound MediaPlayer.setVolume")
    }
    runSafe("AudioTrack start-with-sound") {
        XposedBridge.hookAllMethods(
            AudioTrack::class.java,
            "setVolume",
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam<*>) {
                    if (param.args.isEmpty()) return
                    val original = param.args[0]
                    if (shouldDeferStartWithSoundForInputBusy()) return
                    if (maybeRememberManualInstagramSoundMuteFromVolume("AudioTrack.setVolume", original)) return
                    if (!shouldForceSound()) return
                    param.args[0] = 1.0f
                    logInfoThrottled("sound:audiotrack-volume", 4_000L) {
                        "Start-with-sound AudioTrack.setVolume forced $original -> 1.0"
                    }
                }
            }
        )
        logInfo("Hooked start-with-sound AudioTrack.setVolume")
    }
    listOf(
        "androidx.media3.exoplayer.ExoPlayerImpl",
        "com.google.android.exoplayer2.ExoPlayerImpl",
        "com.google.android.exoplayer2.SimpleExoPlayer"
    ).forEach { className ->
        runCatching {
            val cls = Class.forName(className, false, appClassLoader)
            XposedBridge.hookAllMethods(
                cls,
                "setVolume",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam<*>) {
                        if (param.args.isEmpty()) return
                        val original = param.args[0]
                        if (shouldDeferStartWithSoundForInputBusy()) return
                        if (maybeRememberManualInstagramSoundMuteFromVolume("$className.setVolume", original)) return
                        if (!shouldForceSound()) return
                        param.args[0] = 1.0f
                        logInfoThrottled("sound:exoplayer-volume:$className", 4_000L) {
                            "Start-with-sound $className.setVolume forced $original -> 1.0"
                        }
                    }
                }
            )
            logInfo("Hooked start-with-sound $className.setVolume")
        }
    }
}


internal fun InstagramHooks.installOkHttpHooks() {
    if (!networkHooksInstalled.compareAndSet(false, true)) return
    runCatching {
        val clientClass = Class.forName("okhttp3.OkHttpClient", false, appClassLoader)
        XposedBridge.hookAllMethods(
            clientClass,
            "newCall",
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam<*>) {
                    val current = state
                    val request = param.args.firstOrNull() ?: return
                    val url = requestUrl(request) ?: return
                    if (shouldRememberFollowerAuth(current)) {
                        InstagramFollowerListLogger.rememberPotentialAuth(request, url)
                    }
                    if (shouldConsiderGenericMediaUrlCapture(current)) maybeRememberGenericMediaUrl(url)
                    if (current.enableHideChats || current.enableHighQualityStoryUpload || current.enableActivityHistory) {
                        runCatching { URI(url) }.getOrNull()?.let { uri ->
                            if (current.enableHideChats) maybeScheduleDirectChatSnapshotFromUri(uri)
                            if (current.enableHighQualityStoryUpload) maybeLogHighQualityUploadNetwork(uri)
                            if (current.enableActivityHistory) InstagramActivityHistoryHooks.recordNetworkRequest(androidContext, uri)
                        }
                    }
                    val rewritten = rewriteOrBlockNetworkUrl(url)
                    if (rewritten != null && rewritten != url) {
                        buildRequestWithUrl(request, rewritten)?.let { param.args[0] = it }
                        logInfo("Rewrote Instagram request: $url -> $rewritten")
                    }
                }
            }
        )
    }
}


internal fun InstagramHooks.installTigonHooks() {
    if (!tigonHooksInstalled.compareAndSet(false, true)) return
    runSafe("Tigon network interceptor") {
        val tigonClass = Class.forName("com.instagram.api.tigon.TigonServiceLayer", false, appClassLoader)
        val startRequest = tigonClass.declaredMethods.firstOrNull {
            it.name == "startRequest" && it.parameterTypes.size == 3
        } ?: return@runSafe
        val requestClass = startRequest.parameterTypes.firstOrNull() ?: return@runSafe
        val uriField = requestClass.declaredFields.firstOrNull { it.type == URI::class.java } ?: return@runSafe
        uriField.isAccessible = true

        XposedBridge.hookMethod(
            startRequest,
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam<*>) {
                    val current = state
                    val requestObj = param.args.firstOrNull() ?: return
                    val uri = runCatching { uriField.get(requestObj) as? URI }.getOrNull() ?: return
                    if (shouldRememberFollowerAuth(current)) {
                        InstagramFollowerListLogger.rememberPotentialAuth(requestObj, uri.toString())
                    }
                    if (shouldConsiderGenericMediaUrlCapture(current)) maybeRememberGenericMediaUrl(uri.toString())
                    if (current.enableDmContextMenuOptions || current.enableDmAnyFileUpload) rememberDirectThreadFromUri(uri)
                    if (current.enableHideChats) maybeScheduleDirectChatSnapshotFromUri(uri)
                    if (current.enableHighQualityStoryUpload) maybeLogHighQualityUploadNetwork(uri)
                    if (current.enableActivityHistory) InstagramActivityHistoryHooks.recordNetworkRequest(androidContext, uri)
                    if (current.showFollowerToast && mightBeFollowStatusRequest(uri)) handleFollowStatusRequest(uri, param.args)

                    if (current.enableConfirmRefresh &&
                        maybeConfirmOrBlockRefresh(param.thisObject, startRequest, param.args, requestObj, uriField.name, uri)
                    ) {
                        param.result = defaultResult(startRequest.returnType)
                        return
                    }

                    if (blockTigonUriIfNeeded(uri, param.thisObject, startRequest, param.args, requestObj, uriField.name)) {
                        param.result = defaultResult(startRequest.returnType)
                    }
                }
            }
        )
        logInfo("Installed Instagram Tigon interceptor on ${startRequest.declaringClass.name}.${startRequest.name}")
    }
}

