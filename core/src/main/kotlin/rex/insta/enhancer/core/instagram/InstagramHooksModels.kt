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



internal data class OldPostReelHeaderRow(val row: Any, val label: String)


internal data class OldPostReelMenuAction(
    val optionName: String,
    val label: String,
    val icon: Int,
    val listener: View.OnClickListener,
    val destructive: Boolean = false,
    val enabled: Boolean = true,
    val dividerBefore: Boolean = false
)


internal data class StoryImageCandidate(val url: String, val area: Int)


internal data class KeepUnsentPendingDelete(
    val deletedAt: Long,
    val baselineCounts: Map<String, Int>,
    val createdAt: Long
)


internal data class KeepUnsentRecentText(
    val text: String,
    val atMs: Long,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
) {
    val hasBounds: Boolean = left >= 0 && top >= 0 && right > left && bottom > top

    fun distanceTo(x: Int, y: Int): Int {
        val clampedX = x.coerceIn(left, right)
        val clampedY = y.coerceIn(top, bottom)
        return abs(clampedX - x) + abs(clampedY - y)
    }
}


internal data class DirectSurfaceMarkerSnapshot(
    var reels: Boolean = false,
    var threadRoot: Boolean = false,
    var messageList: Boolean = false,
    var threadChrome: Boolean = false,
    var inbox: Boolean = false
)


internal data class SponsoredViewScan(
    var visited: Int = 0,
    var hasSponsoredText: Boolean = false,
    var hasSponsoredResource: Boolean = false,
    var hasAdDisclosureText: Boolean = false,
    var hasAdDisclosureResource: Boolean = false,
    var hasAdCtaText: Boolean = false,
    var hasFeedContainer: Boolean = false
)


internal data class MonetPalette(
    val light: Boolean,
    val primary: Int,
    val primaryStrong: Int,
    val primaryContainer: Int,
    val surface: Int,
    val surfaceContainer: Int,
    val surfaceElevated: Int,
    val outline: Int
) {
    companion object {
        fun from(context: Context): MonetPalette {
            val light = (context.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) !=
                android.content.res.Configuration.UI_MODE_NIGHT_YES
            val seed = wallpaperSeed(context)
            val fallbackPrimary = if (light) blendStatic(seed, Color.BLACK, 0.18f) else blendStatic(seed, Color.WHITE, 0.35f)
            val fallbackStrong = if (light) blendStatic(seed, Color.BLACK, 0.34f) else blendStatic(seed, Color.WHITE, 0.52f)
            val fallbackContainer = if (light) blendStatic(seed, Color.WHITE, 0.78f) else blendStatic(seed, Color.BLACK, 0.52f)
            val fallbackSurface = if (light) blendStatic(seed, Color.WHITE, 0.96f) else blendStatic(seed, Color.BLACK, 0.88f)
            val fallbackSurfaceContainer = if (light) blendStatic(seed, Color.WHITE, 0.90f) else blendStatic(seed, Color.BLACK, 0.78f)
            val fallbackSurfaceElevated = if (light) blendStatic(seed, Color.WHITE, 0.84f) else blendStatic(seed, Color.BLACK, 0.68f)
            val fallbackOutline = if (light) blendStatic(seed, Color.WHITE, 0.55f) else blendStatic(seed, Color.BLACK, 0.36f)
            return MonetPalette(
                light,
                systemColor(context, if (light) "system_accent1_600" else "system_accent1_200", fallbackPrimary),
                systemColor(context, if (light) "system_accent1_700" else "system_accent1_100", fallbackStrong),
                systemColor(context, if (light) "system_accent1_100" else "system_accent1_800", fallbackContainer),
                systemColor(context, if (light) "system_neutral1_99" else "system_neutral1_10", fallbackSurface),
                systemColor(context, if (light) "system_neutral1_95" else "system_neutral1_20", fallbackSurfaceContainer),
                systemColor(context, if (light) "system_neutral2_90" else "system_neutral2_30", fallbackSurfaceElevated),
                systemColor(context, if (light) "system_neutral2_80" else "system_neutral2_60", fallbackOutline)
            )
        }

        private fun wallpaperSeed(context: Context): Int {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                runCatching {
                    val colors: WallpaperColors? = WallpaperManager.getInstance(context)
                        .getWallpaperColors(WallpaperManager.FLAG_SYSTEM)
                    colors?.primaryColor?.toArgb()
                }.getOrNull()?.let { return it }
            }
            val value = TypedValue()
            runCatching {
                if (context.theme.resolveAttribute(android.R.attr.colorAccent, value, true)) {
                    if (value.resourceId != 0) {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) context.getColor(value.resourceId)
                        else context.resources.getColor(value.resourceId)
                    } else if (value.type >= TypedValue.TYPE_FIRST_COLOR_INT && value.type <= TypedValue.TYPE_LAST_COLOR_INT) {
                        value.data
                    } else null
                } else null
            }.getOrNull()?.let { return it }
            return 0xff0095f6.toInt()
        }

        private fun systemColor(context: Context, name: String, fallback: Int): Int {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return fallback
            return runCatching {
                val id = context.resources.getIdentifier(name, "color", "android")
                if (id != 0) context.getColor(id) else fallback
            }.getOrDefault(fallback)
        }

        private fun blendStatic(from: Int, to: Int, amount: Float): Int {
            val clamped = amount.coerceIn(0f, 1f)
            val a = (Color.alpha(from) + (Color.alpha(to) - Color.alpha(from)) * clamped).roundToInt()
            val r = (Color.red(from) + (Color.red(to) - Color.red(from)) * clamped).roundToInt()
            val g = (Color.green(from) + (Color.green(to) - Color.green(from)) * clamped).roundToInt()
            val b = (Color.blue(from) + (Color.blue(to) - Color.blue(from)) * clamped).roundToInt()
            return Color.argb(a, r, g, b)
        }
    }
}


internal data class OriginalLayoutSize(
    val width: Int,
    val height: Int,
    var scaledWidth: Int = width,
    var scaledHeight: Int = height
)


internal sealed class HostFeature(open val key: String, open val label: String) {
    data class BooleanFeature(
        override val key: String,
        override val label: String,
        val update: ((Activity, Boolean) -> Unit)? = null,
        val value: InstagramFeatureState.() -> Boolean
    ) : HostFeature(key, label)

    data class StringFeature(
        override val key: String,
        override val label: String,
        val value: InstagramFeatureState.() -> String
    ) : HostFeature(key, label)

    data class SliderFeature(
        override val key: String,
        override val label: String,
        val min: Float,
        val max: Float,
        val step: Float,
        val defaultValue: Float,
        val display: (Float) -> String,
        val value: InstagramFeatureState.() -> Float,
        val update: (Activity, Float) -> Unit
    ) : HostFeature(key, label)

    data class ActionFeature(
        override val key: String,
        override val label: String,
        val color: Int,
        val action: (Activity) -> Unit
    ) : HostFeature(key, label)
}


internal data class HostFeatureSection(
    val title: String,
    val features: List<HostFeature>
)


internal class HiddenUiState(view: View) {
    val visibility = view.visibility
    val alpha = view.alpha
    val enabled = view.isEnabled
    val clickable = view.isClickable
    val importantForAccessibility = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN) {
        view.importantForAccessibility
    } else {
        View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
    }
    val params = view.layoutParams
    val hasLayoutParams = params != null
    val layoutWidth = params?.width ?: 0
    val layoutHeight = params?.height ?: 0
    val marginParams = params as? ViewGroup.MarginLayoutParams
    val hasMargins = marginParams != null
    val leftMargin = marginParams?.leftMargin ?: 0
    val topMargin = marginParams?.topMargin ?: 0
    val rightMargin = marginParams?.rightMargin ?: 0
    val bottomMargin = marginParams?.bottomMargin ?: 0
    val minWidth = view.minimumWidth
    val minHeight = view.minimumHeight
    val width = maxOf(view.width, view.measuredWidth)
    val height = maxOf(view.height, view.measuredHeight)
    val density = runCatching { view.resources.displayMetrics.density }.getOrDefault(1f)
    private val location = IntArray(2).also { runCatching { view.getLocationOnScreen(it) } }
    val screenLeft = location[0]
    val screenTop = location[1]
    val screenBottom = screenTop + height
}


internal class ComposerUiAdjustment(target: View) {
    val params = target.layoutParams as? ViewGroup.MarginLayoutParams
    val hasMargins = params != null
    val leftMargin = params?.leftMargin ?: 0
    val topMargin = params?.topMargin ?: 0
    val rightMargin = params?.rightMargin ?: 0
    val bottomMargin = params?.bottomMargin ?: 0
    val paddingLeft = target.paddingLeft
    val paddingTop = target.paddingTop
    val paddingRight = target.paddingRight
    val paddingBottom = target.paddingBottom
    val translationX = target.translationX
}


internal data class HiddenUiRowElement(
    val view: View,
    val hidden: Boolean,
    val left: Int,
    val top: Int,
    val width: Int,
    val height: Int
) {
    val right: Int = left + width
    val bottom: Int = top + height
    fun centerX(): Int = left + width / 2
    fun centerY(): Int = top + height / 2
}


internal class HiddenUiRowAdjustment(target: View) {
    private val location = IntArray(2).also { runCatching { target.getLocationOnScreen(it) } }
    val screenLeft = location[0]
    val screenTop = location[1]
    val width = maxOf(target.width, target.measuredWidth)
    val height = maxOf(target.height, target.measuredHeight)
    val translationX = target.translationX
    val translationY = target.translationY
    var appliedShiftX = 0
    var appliedShiftY = 0
}


internal data class NavigationTabView(
    val view: View,
    val key: String?,
    val originalIndex: Int
)


internal data class CaptureOverlayState(
    var button: TextView? = null,
    var pickerOverlay: View? = null
) {
    fun remove() {
        (pickerOverlay?.parent as? ViewGroup)?.removeView(pickerOverlay)
        (button?.parent as? ViewGroup)?.removeView(button)
        pickerOverlay = null
        button = null
    }
}


internal data class CaptureCandidate(
    val view: View,
    val depth: Int
) {
    val area: Int = view.width.coerceAtLeast(1) * view.height.coerceAtLeast(1)
    val isViewGroup: Boolean = view is ViewGroup
    val hasId: Boolean = view.id != View.NO_ID && view.id != 0
    val interactive: Boolean = view.isClickable || view.isLongClickable || view.isFocusable
}


internal data class ParsedSelector(
    val anchorId: String,
    val indexes: List<Int>,
    val classes: List<String>
)


internal data class HiddenUiRules(
    val rawIds: String = "",
    val rawSelectors: String = "",
    val ids: Set<String> = emptySet(),
    val selectors: List<ParsedSelector> = emptyList()
) {
    val hasExplicit: Boolean = ids.isNotEmpty() || selectors.isNotEmpty()
    val selectorLeafClasses: Set<String> = selectors.mapNotNull { it.classes.lastOrNull() }.toSet()
}


internal data class StoryTrayMedia(
    val profileUrl: String?,
    val coverUrl: String?
)


internal data class PendingStoryTrayMenu(
    val activity: Activity,
    val media: StoryTrayMedia,
    val createdAtMs: Long
)


internal data class ViewUrlCandidate(
    val url: String,
    val area: Int,
    val distance: Int
)


internal data class DownloadMetadata(
    val username: String? = null,
    val mediaId: String? = null,
    val type: String = "",
    val audioUrl: String? = null,
    val folderName: String? = null
)


internal data class PreviewOverlayHandle(
    val overlay: FrameLayout,
    val content: FrameLayout,
    val onDismissCallbacks: MutableList<() -> Unit>,
    val dismiss: () -> Unit
)


internal data class BioCandidate(
    var text: String,
    var score: Int
)


internal data class UsernameCandidate(
    var username: String?,
    var score: Int
)


internal class PendingMediaStoreOutputStream(
    private val context: Context,
    private val uri: Uri,
    private val delegate: OutputStream
) : OutputStream() {
    private var discarded = false
    private var closed = false

    override fun write(b: Int) = delegate.write(b)

    override fun write(b: ByteArray, off: Int, len: Int) = delegate.write(b, off, len)

    override fun flush() = delegate.flush()

    fun discard() {
        discarded = true
    }

    override fun close() {
        if (closed) return
        closed = true
        try {
            delegate.close()
        } finally {
            if (discarded) {
                runCatching { context.contentResolver.delete(uri, null, null) }
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ContentValues().apply {
                    put(MediaStore.MediaColumns.IS_PENDING, 0)
                    context.contentResolver.update(uri, this, null, null)
                }
            }
        }
    }
}


internal data class MediaUrlCandidate(
    val url: String,
    val score: Int,
    val video: Boolean,
    val audio: Boolean,
    val path: String
)


internal data class DmMediaActionChoice(
    val label: String,
    val url: String,
    val isVideo: Boolean
)


internal data class DmCarouselCdnFingerprint(
    val url: String,
    val host: String,
    val cid: String,
    val oc: String,
    val sid: String,
    val cat: String,
    val zt: String
)


internal data class RecentMediaUrl(
    val url: String,
    val timeMs: Long
)


internal data class DmMediaAssetGroup(
    val urls: List<String>,
    val timeMs: Long,
    val source: String
)


internal data class DmMediaInfoCacheEntry(
    val urls: List<String>,
    val timeMs: Long,
    val source: String
)


internal data class DeferredDmAction(
    val action: Int,
    val url: String,
    val createdAtMs: Long,
    val anchorAtMs: Long,
    val touchAtMs: Long,
    val threadId: String?
)


internal data class DmResolvedAction(
    val action: Int,
    val context: Context,
    val anchor: View?,
    val sources: Array<Any?>?,
    val resolvedUrl: String?
)


internal data class DmMessageTypeSignalCache(
    val signal: String,
    val atMs: Long,
    val elapsedMs: Long
)


internal data class DmVisualAnchorHint(
    val visual: Boolean,
    val reason: String,
    val atMs: Long,
    val elapsedMs: Long
)


internal data class DmMessageActionMediaSnapshot(
    val urls: List<String>,
    val voice: Boolean,
    val visual: Boolean,
    val reason: String,
    val atMs: Long,
    val elapsedMs: Long
)


internal data class DmThreadSurfaceStats(
    var hasHeader: Boolean = false,
    var hasComposer: Boolean = false,
    var hasMessageContent: Boolean = false
)


internal data class DmListAnchorSnapshot(
    val list: WeakReference<View>,
    val position: Int,
    val offset: Int,
    val scrollOffset: Int,
    val capturedAtMs: Long
)


internal data class DmMessageActionLifecycle(
    val chromeCallback: Any?,
    val visibilityCallback: Any?,
    val delegateCallback: Any?
)


internal data class VoiceCacheCandidate(
    var file: File? = null,
    var score: Int = Int.MIN_VALUE,
    var modified: Long = 0L
)


internal data class BlockedSeenMethodCall(
    val method: Method,
    val owner: Any?,
    val args: Array<Any?>,
    val atMs: Long
)


internal data class BlockedRefreshRequest(
    val service: Any?,
    val method: Method,
    val args: Array<Any?>,
    val requestObj: Any,
    val uriFieldName: String,
    val originalUri: URI,
    val surface: String
)


internal data class BlockedSeenNetworkRequest(
    val service: Any,
    val method: Method,
    val args: Array<Any?>,
    val requestObj: Any,
    val uriFieldName: String,
    val originalUri: URI,
    val atMs: Long
)


internal enum class UploadSurface {
    UNKNOWN,
    STORY,
    DIRECT
}


internal data class DirectFileUpload(
    val key: String,
    val threadId: String,
    val mutationToken: String,
    val sendAttribution: String,
    val localFile: File,
    val broadcastStarted: AtomicBoolean = AtomicBoolean(false)
)


internal data class PendingInstantImageReplacement(
    val imageFile: File,
    val queuedAtMs: Long
)


internal class OldPostReelLineIconDrawable(
    private val type: Int,
    private val lineColor: Int
) : android.graphics.drawable.Drawable() {
    companion object {
        const val TYPE_EYE_SLASH = 1
        const val TYPE_EYE = 2
    }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = lineColor
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        val size = minOf(b.width(), b.height()).toFloat()
        if (size <= 0f) return
        val cx = b.left + b.width() / 2f
        val cy = b.top + b.height() / 2f
        val width = size * 0.86f
        val height = size * 0.52f
        val oval = android.graphics.RectF(
            cx - width / 2f,
            cy - height / 2f,
            cx + width / 2f,
            cy + height / 2f
        )
        paint.color = lineColor
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = maxOf(2.5f, size * 0.085f)
        canvas.drawArc(oval, 200f, 140f, false, paint)
        canvas.drawArc(oval, 20f, 140f, false, paint)
        if (type == TYPE_EYE) {
            canvas.drawCircle(cx, cy, size * 0.115f, paint)
        } else {
            canvas.drawLine(cx - width * 0.46f, cy + height * 0.63f, cx + width * 0.46f, cy - height * 0.63f, paint)
        }
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
        invalidateSelf()
    }

    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}


internal class UploadGlyphDrawable : android.graphics.drawable.Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        val w = b.width().toFloat()
        val h = b.height().toFloat()
        val cx = b.left + w / 2f
        val top = b.top + h * 0.20f
        val mid = b.top + h * 0.34f
        val shaftBottom = b.top + h * 0.62f
        val trayTop = b.top + h * 0.66f
        val trayBottom = b.top + h * 0.80f
        val left = b.left + w * 0.26f
        val right = b.left + w * 0.74f
        paint.strokeWidth = maxOf(2.5f, w * 0.075f)

        canvas.drawLine(cx, top, cx, shaftBottom, paint)
        canvas.drawLine(cx, top, b.left + w * 0.37f, mid, paint)
        canvas.drawLine(cx, top, b.left + w * 0.63f, mid, paint)
        canvas.drawLine(left, trayTop, left, trayBottom, paint)
        canvas.drawLine(left, trayBottom, right, trayBottom, paint)
        canvas.drawLine(right, trayBottom, right, trayTop, paint)
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
    }

    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}


internal class DownloadGlyphDrawable : android.graphics.drawable.Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        val w = b.width().toFloat()
        val h = b.height().toFloat()
        val cx = b.left + w / 2f
        val top = b.top + h * 0.20f
        val tip = b.top + h * 0.62f
        val arrowY = b.top + h * 0.48f
        val trayTop = b.top + h * 0.68f
        val trayBottom = b.top + h * 0.82f
        val left = b.left + w * 0.26f
        val right = b.left + w * 0.74f
        paint.strokeWidth = maxOf(2.5f, w * 0.075f)

        canvas.drawLine(cx, top, cx, tip, paint)
        canvas.drawLine(cx, tip, b.left + w * 0.37f, arrowY, paint)
        canvas.drawLine(cx, tip, b.left + w * 0.63f, arrowY, paint)
        canvas.drawLine(left, trayTop, left, trayBottom, paint)
        canvas.drawLine(left, trayBottom, right, trayBottom, paint)
        canvas.drawLine(right, trayBottom, right, trayTop, paint)
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
    }

    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

