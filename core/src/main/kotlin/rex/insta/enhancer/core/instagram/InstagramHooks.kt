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

class InstagramHooks(
    internal val androidContext: Context,
    internal val appClassLoader: ClassLoader = androidContext.classLoader,
    internal val sourceApkPath: String? = null,
    internal val moduleSourcePath: String? = null
) {
    companion object {
        fun refreshActiveHooks(reason: String) {
            synchronized(activeHooks) { activeHooks.toList() }.forEach { it.refreshVisibleRoots(reason) }
        }
    }

    internal val installed = AtomicBoolean(false)
    internal val hookedDexMethods = Collections.synchronizedSet(mutableSetOf<String>())
    internal val scannedRoots = Collections.synchronizedMap(WeakHashMap<View, Long>())
    internal val pendingRootScans = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<View, Boolean>()))
    internal val processedLayoutViews = Collections.synchronizedMap(WeakHashMap<View, Long>())
    internal val processedAttachedViews = Collections.synchronizedMap(WeakHashMap<View, Long>())
    internal val trackedRoots = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<View, Boolean>()))
    internal val resourceEntryNameCache = ConcurrentHashMap<Int, String?>()
    internal val instagramResourceIdCache = ConcurrentHashMap<String, Int>()
    @Volatile internal var cachedHiddenUiRules = HiddenUiRules()
    internal val hiddenUiLoggedKeys = Collections.synchronizedSet(mutableSetOf<String>())
    internal val recentInfoLogs = ConcurrentHashMap<String, Long>()
    internal val localPlusBenefitLogTimes = ConcurrentHashMap<String, Long>()
    internal val localPlusAppIconLogTimes = ConcurrentHashMap<String, Long>()
    internal val localPlusStoryPeekGateLogTimes = ConcurrentHashMap<String, Long>()
    internal val localPlusStoryPeekMenuLogTimes = ConcurrentHashMap<String, Long>()
    internal val localPlusStoryPeekMenuLabelMethods = ConcurrentHashMap<Class<*>, List<Method>>()
    internal val localPlusStoryPeekSubtitleHookedClasses = Collections.synchronizedSet(mutableSetOf<String>())
    internal val localPlusStoryPeekMenuDepth = object : ThreadLocal<Int>() {
        override fun initialValue(): Int = 0
    }
    internal val localPlusConfigLogTimes = ConcurrentHashMap<String, Long>()
    internal val localPlusObservedConfigLogTimes = ConcurrentHashMap<String, Long>()
    internal val localPlusDirectConfigTraceLogTimes = ConcurrentHashMap<String, Long>()
    internal val localPlusConfigIdCache = ConcurrentHashMap<Long, String?>()
    internal val localPlusDirectConfigHookedOwners = Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())
    internal val sqliteStatementSqlCache = Collections.synchronizedMap(WeakHashMap<Any, String>())
    internal val exactCurrentDatePattern = Regex("^(now|just now|moments ago)$", RegexOption.IGNORE_CASE)
    internal val timeAgoPattern = Regex(".*\\b\\d+[smhdw]\\b.*")
    internal val isoDatePattern = Regex("^\\d{4}-\\d{2}-\\d{2}(?:\\s+\\d{1,2}:\\d{2})?$")
    internal val timeOfDayPattern = Regex("\\d{1,2}:\\d{2}.*")
    internal val relativeDatePattern = Regex(
        "^(?:about\\s+)?(\\d+)\\s*(s|sec|secs|second|seconds|m|min|mins|minute|minutes|h|hr|hrs|hour|hours|d|day|days|w|wk|wks|week|weeks|mo|mon|mons|month|months|y|yr|yrs|year|years)(?:\\s+ago)?$",
        RegexOption.IGNORE_CASE
    )
    internal val absoluteDatePatterns = arrayOf("MMMM d, yyyy", "MMM d, yyyy", "MMMM d", "MMM d")
    internal val formattedDateLikePattern = Regex("^\\d{4}[-/]\\d{1,2}[-/]\\d{1,2}(?:[ T]\\d{1,2}:\\d{2})?.*$")
    internal val relativeDateNeedles = arrayOf("sec", "min", "hr", "hour", "day", "wk", "week", "mo", "mon", "month", "yr", "year")
    internal val absoluteMonthNeedles = arrayOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")
    internal val dmVisualStrongNodeTokens = arrayOf(
        "direct_visual_message",
        "message_content_visual",
        "visual_message",
        "visual_bubble",
        "message_content_raven",
        "raven_media",
        "expiring_media",
        "direct_reel",
        "reel_share",
        "clips_share",
        "clips_media",
        "xdtclips",
        "message_content_media",
        "media_container",
        "media_thumbnail",
        "media_overlay",
        "media_share",
        "post_media",
        "feed_media",
        "photo_message",
        "video_message",
        "carousel",
        "sidecar",
        "album_share",
        "view_photo",
        "view_video"
    )
    internal val dmVisualContextTokens = arrayOf(
        "message_content",
        "direct_thread",
        "messagethread",
        "xma",
        "visual",
        "media_container",
        "direct_reel",
        "reel_share",
        "clips_share",
        "clips_media"
    )
    internal val dmVisualImageNodeTokens = arrayOf("thumbnail", "image", "photo", "video", "media", "preview")
    internal val quickToggleButtons = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<Activity, Boolean>()))
    internal val recentMediaUrls = Collections.synchronizedList(mutableListOf<String>())
    internal val recentMediaUrlEvents = ArrayDeque<RecentMediaUrl>()
    internal val recentMediaUrlLastSeen = ConcurrentHashMap<String, Long>()
    internal val imageUrlMethodCache = ConcurrentHashMap<Class<*>, List<Method>>()
    internal val imageUrlFieldCache = ConcurrentHashMap<Class<*>, List<Field>>()
    internal val requestUrlMethodCache = ConcurrentHashMap<Class<*>, Method>()
    internal val requestUrlMethodMissing = Collections.newSetFromMap(ConcurrentHashMap<Class<*>, Boolean>())
    internal val dmMediaAssetGroupsByIdentity = ConcurrentHashMap<String, DmMediaAssetGroup>()
    internal val dmMediaInfoUrlsById = ConcurrentHashMap<String, DmMediaInfoCacheEntry>()
    internal val dmMediaInfoFetchesInFlight = Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())
    internal val dmDeferredMediaInfoActions = ConcurrentHashMap<String, Long>()
    internal val instantViewerRecentUrls = ArrayDeque<RecentMediaUrl>()
    internal val searchHookedViews = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<View, Boolean>()))
    internal val recentSearchClearButtons = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<View, Boolean>()))
    internal val inboxHookedViews = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<View, Boolean>()))
    internal val entryPointLayoutRetries = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<Activity, Boolean>()))
    internal val entryPointSearchWiringDone = Collections.synchronizedMap(WeakHashMap<Activity, Boolean>())
    internal val directSeenControls = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<View, Boolean>()))
    internal val uploadButtonAnchors = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<View, Boolean>()))
    internal val uploadButtons = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<View, Boolean>()))
    internal val instantUploadButtons = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<View, Boolean>()))
    internal val instantUploadGuardedButtons = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<View, Boolean>()))
    @Volatile internal var lastInstantUploadPassMs = 0L
    @Volatile internal var lastInstantUploadProbeMs = 0L
    @Volatile internal var lastInstantUploadShelfTapMs = 0L
    @Volatile internal var instantViewerSessionStartedAtMs = 0L
    @Volatile internal var lastInstantViewerSeenAtMs = 0L
    @Volatile internal var suppressInstantUploadUntilModalExit = false
    @Volatile internal var instantUploadSuppressionWatcherActive = false
    @Volatile internal var lastInstantCameraActivity: WeakReference<Activity>? = null
    @Volatile internal var pendingInstantImageReplacement: PendingInstantImageReplacement? = null
    internal val pendingDirectFileUploads = ConcurrentHashMap<String, DirectFileUpload>()
    internal val captureOverlayStates = Collections.synchronizedMap(WeakHashMap<Activity, CaptureOverlayState>())
    internal val missingDevOptionsBooleanClasses = Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())
    internal val storyTrayImageUrls = Collections.synchronizedMap(WeakHashMap<View, String>())
    internal val storyTraySurfaceViews = Collections.synchronizedMap(WeakHashMap<View, Boolean>())
    @Volatile internal var storyViewerSurfaceActiveUntilMs = 0L
    internal val commentSurfaceViews = Collections.synchronizedMap(WeakHashMap<View, Boolean>())
    @Volatile internal var commentDateSurfaceActiveUntilMs = 0L
    internal val autoSoundClickedViews = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<View, Boolean>()))
    internal val soundOffControlViews = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<View, Boolean>()))
    @Volatile internal var lastSoundOffCandidateTouchAtMs = 0L
    @Volatile internal var lastSoundOffCandidateTouchX = 0
    @Volatile internal var lastSoundOffCandidateTouchY = 0
    @Volatile internal var lastSoundOffCandidateReason = ""
    @Volatile internal var lastSoundOffCandidateView = ""
    @Volatile internal var lastInstagramSoundTouchDownTime = 0L
    @Volatile internal var lastInstagramSoundTouchDownX = 0f
    @Volatile internal var lastInstagramSoundTouchDownY = 0f
    internal val storyTrayInjectedMenuContainers = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<ViewGroup, Boolean>()))
    @Volatile internal var pendingStoryTrayMenu: PendingStoryTrayMenu? = null
    internal val profileDownloadHookedPics = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<View, Boolean>()))
    internal val profilePendingRootInjections = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<View, Boolean>()))
    internal val profilePendingCardInjections = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<ViewGroup, Boolean>()))
    internal val feedDownloadButtonUrls = Collections.synchronizedMap(WeakHashMap<View, List<String>>())
    internal val feedDownloadControlSignatures = Collections.synchronizedMap(WeakHashMap<View, String>())
    internal val dmMenuAnchors = Collections.synchronizedMap(WeakHashMap<Any, View>())
    internal val oldPostReelPopupShowSuppressions = Collections.synchronizedMap(WeakHashMap<Any, Long>())
    internal val dmImageViewUrls = Collections.synchronizedMap(WeakHashMap<View, String>())
    internal val dmCustomLongPressActions = Collections.synchronizedMap(WeakHashMap<Any, Int>())
    internal val dmCustomLongPressEnumActions = Collections.synchronizedMap(WeakHashMap<Any, Int>())
    internal val dmMessageActionControllers = Collections.synchronizedMap(WeakHashMap<Any, Any>())
    internal val dmMessageActionLifecycles = Collections.synchronizedMap(WeakHashMap<Any, DmMessageActionLifecycle>())
    internal val dmNonStaticFieldCache = ConcurrentHashMap<Class<*>, List<Field>>()
    internal val dmUrlGetterMethodCache = ConcurrentHashMap<Class<*>, List<Method>>()
    internal val dmMessageViewModelFieldCache = ConcurrentHashMap<Class<*>, List<Field>>()
    internal val dmControllerFieldCache = ConcurrentHashMap<Class<*>, List<Field>>()
    internal val dmNamedFieldCache = ConcurrentHashMap<String, Field>()
    internal val dmNamedFieldMissingCache = Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())
    internal val dmNoArgMethodCache = ConcurrentHashMap<String, Method>()
    internal val dmNoArgMethodMissingCache = Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())
    internal val dmRecyclerMethodCache = ConcurrentHashMap<String, Method>()
    internal val dmRecyclerMethodMissingCache = Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())
    internal val dmMessageTypeSignalCache = Collections.synchronizedMap(WeakHashMap<Any, DmMessageTypeSignalCache>())
    internal val dmVisualAnchorHintCache = Collections.synchronizedMap(WeakHashMap<View, DmVisualAnchorHint>())
    internal val dmMessageActionMediaSnapshotCache = Collections.synchronizedMap(WeakHashMap<View, DmMessageActionMediaSnapshot>())
    internal val dmKnownAudioUrls = ArrayDeque<String>()
    internal val dmRecentUrls = ArrayDeque<RecentMediaUrl>()
    internal val navigationHiddenViews = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<View, Boolean>()))
    internal val navigationObservedTabKeys = Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())
    internal val navigationAppliedBars = Collections.synchronizedMap(WeakHashMap<ViewGroup, String>())
    internal val nativeNavigationTabKeys = Collections.synchronizedMap(WeakHashMap<View, String>())
    internal val nativeNavigationTabBars = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<ViewGroup, Boolean>()))
    internal val navigationDefaultClickedTargets = Collections.synchronizedMap(WeakHashMap<Any, Boolean>())
    internal val sponsoredHiddenViews = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<View, Boolean>()))
    internal val hiddenUiOriginalStates = Collections.synchronizedMap(WeakHashMap<View, HiddenUiState>())
    internal val hiddenUiCollapsedWrappers = Collections.synchronizedMap(WeakHashMap<View, View>())
    internal val hiddenUiComposerAdjustments = Collections.synchronizedMap(WeakHashMap<View, ComposerUiAdjustment>())
    internal val hiddenUiRowAdjustments = Collections.synchronizedMap(WeakHashMap<View, HiddenUiRowAdjustment>())
    internal val hiddenUiInternalChange = ThreadLocal<Boolean>()
    internal val pendingDmDispatcherAction = ThreadLocal<DmResolvedAction?>()
    internal val monetAppliedBackgrounds = Collections.synchronizedMap(WeakHashMap<View, Int>())
    internal val storyRingIdNameCache = Collections.synchronizedMap(LinkedHashMap<Int, String>())
    internal val storyRingCandidateViews = Collections.synchronizedMap(WeakHashMap<View, Boolean>())
    internal val storyRingOriginalLayoutSizes = Collections.synchronizedMap(WeakHashMap<View, OriginalLayoutSize>())
    internal val storyRingLoggedTargets = Collections.synchronizedSet(mutableSetOf<String>())
    internal val storyRingScaledDimenPixels = Collections.synchronizedSet(mutableSetOf<Int>())
    internal val storyRingCanonicalSlotLock = Any()
    internal val storyRingTrayResolveDepth = ThreadLocal.withInitial { 0 }
    internal val manualPlayDrawables = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<Drawable, Boolean>()))
    internal val manualPlayDrawableStates = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<Drawable.ConstantState, Boolean>()))
    internal val manualPlayDrawableViews = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<View, Boolean>()))
    internal val suppressProfileActionBarChildHook = ThreadLocal<Boolean>()
    internal val oldPostReelContextMenuOpenDepth = ThreadLocal.withInitial { 0 }
    internal val sponsoredRecyclerHooked = AtomicBoolean(false)
    internal val sponsoredDeferredBindScheduled = AtomicBoolean(false)
    internal val sponsoredDeferredBindViews = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<View, Boolean>()))
    internal val sponsoredModelHooksInstalled = AtomicBoolean(false)
    internal val activityHooksInstalled = AtomicBoolean(false)
    internal val viewHooksInstalled = AtomicBoolean(false)
    internal val hiddenUiCallbackHooksInstalled = AtomicBoolean(false)
    internal val textHooksInstalled = AtomicBoolean(false)
    internal val keepUnsentRecyclerHooksInstalled = AtomicBoolean(false)
    internal val dmContextMenuHooksInstalled = AtomicBoolean(false)
    internal val intentClipboardHooksInstalled = AtomicBoolean(false)
    internal val preferenceHooksInstalled = AtomicBoolean(false)
    internal val instagramImageHooksInstalled = AtomicBoolean(false)
    internal val networkHooksInstalled = AtomicBoolean(false)
    internal val tigonHooksInstalled = AtomicBoolean(false)
    internal val staticLayoutDateHooksInstalled = AtomicBoolean(false)
    internal val menuInjectionHooksInstalled = AtomicBoolean(false)
    internal val confirmRefreshHooksInstalled = AtomicBoolean(false)
    internal val postMediaUrlCaptureHooksInstalled = AtomicBoolean(false)
    internal val highQualityUploadHooksInstalled = AtomicBoolean(false)
    internal val heicUploadFallbackHooksInstalled = AtomicBoolean(false)
    internal val startVideosWithSoundHooksInstalled = AtomicBoolean(false)
    internal val notesLocationSpoofHooksInstalled = AtomicBoolean(false)
    internal val monetHooksInstalled = AtomicBoolean(false)
    internal val storyRingViewHooksInstalled = AtomicBoolean(false)
    internal val storyRingTrayConstructorHooked = AtomicBoolean(false)
    @Volatile internal var storyRingCanonicalSlotFactor = 0f
    @Volatile internal var storyRingCanonicalSlotWidth = 0
    internal val manualPlayOverlayHooksInstalled = AtomicBoolean(false)
    internal val flickPerfRecyclerHooked = AtomicBoolean(false)
    internal val keepWarmReceiverGuardHooked = AtomicBoolean(false)
    internal val pendingFollowCallbacks = ConcurrentHashMap<Int, String>()
    internal val hookedFollowCallbackClasses = Collections.synchronizedSet(mutableSetOf<String>())
    internal val followDisplayNames = ConcurrentHashMap<String, String>()
    internal val storyMentionGetterCandidates = Collections.synchronizedList(mutableListOf<Method>())
    internal val storySeenMethods = CopyOnWriteArrayList<Method>()
    internal val storySeenBuilderMethods = CopyOnWriteArrayList<Method>()
    internal val keepUnsentDeletedIds = Collections.synchronizedMap(
        object : LinkedHashMap<String, Long>(MAX_KEEP_UNSENT_IDS + 1, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>?): Boolean = size > MAX_KEEP_UNSENT_IDS
        }
    )
    internal val keepUnsentViewRetryCounts = Collections.synchronizedMap(WeakHashMap<View, Int>())
    internal val keepUnsentRowLastProcessedAt = Collections.synchronizedMap(WeakHashMap<View, Long>())
    @Volatile internal var keepUnsentLastVisibleListScanAtMs = 0L
    internal val keepUnsentBoundRows = Collections.synchronizedMap(
        object : LinkedHashMap<String, WeakReference<View>>(MAX_KEEP_UNSENT_IDS + 1, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, WeakReference<View>>?): Boolean = size > MAX_KEEP_UNSENT_IDS
        }
    )
    internal val keepUnsentRecentTextById = Collections.synchronizedMap(
        object : LinkedHashMap<String, KeepUnsentRecentText>(MAX_KEEP_UNSENT_IDS + 1, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, KeepUnsentRecentText>?): Boolean = size > MAX_KEEP_UNSENT_IDS
        }
    )
    internal val keepUnsentRecentTextByRow = Collections.synchronizedMap(WeakHashMap<View, KeepUnsentRecentText>())
    internal val keepUnsentAmbiguousBoundIds = Collections.synchronizedSet(LinkedHashSet<String>())
    internal val keepUnsentVisibleRowsByText = Collections.synchronizedMap(
        object : LinkedHashMap<String, MutableList<WeakReference<View>>>(MAX_KEEP_UNSENT_IDS + 1, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, MutableList<WeakReference<View>>>?): Boolean = size > MAX_KEEP_UNSENT_IDS
        }
    )
    internal val keepUnsentDeletedTexts = Collections.synchronizedMap(
        object : LinkedHashMap<String, Long>(MAX_KEEP_UNSENT_IDS + 1, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>?): Boolean = size > MAX_KEEP_UNSENT_IDS
        }
    )
    internal val keepUnsentRenderedMarkerPersistedTexts = Collections.synchronizedSet(LinkedHashSet<String>())
    internal val keepUnsentPendingTemporalDeletes = Collections.synchronizedList(mutableListOf<KeepUnsentPendingDelete>())
    internal val keepUnsentMarkedTextOriginals = Collections.synchronizedMap(WeakHashMap<TextView, CharSequence>())
    internal val keepUnsentPersistLock = Any()
    internal val keepUnsentPersistExecutor by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "PurrfectIgKeepUnsentPersist").apply {
                isDaemon = true
                priority = Thread.MIN_PRIORITY
            }
        }
    }
    internal val remoteDeleteIds = ThreadLocal<Set<String>?>()
    internal val copyBioHookedTextViews = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<TextView, Boolean>()))
    internal val copyBioProfileMenuRows = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<TextView, Boolean>()))
    internal val localPlusStoryPeekUpsellHiddenViews = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<View, Boolean>()))
    internal val recentBiosByUsername = Collections.synchronizedMap(
        object : LinkedHashMap<String, String>(80, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean = size > 80
        }
    )
    internal val knownChatNames = Collections.synchronizedSet(LinkedHashSet<String>())
    internal val observedDirectInboxChatNames = Collections.synchronizedSet(LinkedHashSet<String>())
    internal val voiceSeenRequests = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<Any, Boolean>()))
    internal val mainHandler = Handler(Looper.getMainLooper())
    internal val flickPerfDispatchStartNanos = ThreadLocal.withInitial { 0L }
    internal val flickPerfPurrfectBeforeNanos = ThreadLocal.withInitial { 0L }
    internal val flickPerfNestedPurrfectNanos = ThreadLocal.withInitial { 0L }
    internal val flickPerfNestedHookCalls = ThreadLocal.withInitial { 0 }
    internal val dexBridge by lazy { InstagramDexKitBridge(sourceApkPath, appClassLoader, moduleSourcePath) }
    internal val state get() = InstagramFeatureStateStore.current
    @Volatile internal var currentActivity: Activity? = null
    internal val activeActivities = Collections.newSetFromMap(java.util.WeakHashMap<Activity, Boolean>())
    internal var currentSettingsDialog: AlertDialog? = null
    @Volatile internal var lastInstagramUserSession: Any? = null
    @Volatile internal var lastInstagramFragmentActivity: WeakReference<Activity>? = null
    @Volatile internal var fragmentActivityClass: Class<*>? = null
    @Volatile internal var lastDevOptionsIntentUri: String? = null
    @Volatile internal var lastDevOptionsIntentAtMs: Long = 0L
    @Volatile internal var pendingDevOptionsIntentUri: String? = null
    @Volatile internal var pendingDevOptionsOpenUntilMs: Long = 0L
    @Volatile internal var devOptionsStableHooksInstalled = false
    @Volatile internal var devOptionsStableHooksLastAttemptMs = 0L
    @Volatile internal var devOptionsAssetClassLoader: ClassLoader? = null
    @Volatile internal var devOptionsAssetDexFile: File? = null
    @Volatile internal var devOptionsAssetFragmentClassCandidates: List<String>? = null
    @Volatile internal var lastDirectFileBroadcaster: Any? = null
    @Volatile internal var lastDirectMediaCoordinator: Any? = null
    @Volatile internal var lastDirectThreadId: String? = null
    @Volatile internal var allowDmSeenUntilMs: Long = 0L
    @Volatile internal var allowStorySeenUntilMs: Long = 0L
    @Volatile internal var lastBlockedDmSeenMethodCall: BlockedSeenMethodCall? = null
    @Volatile internal var lastBlockedDmSeenNetworkRequest: BlockedSeenNetworkRequest? = null
    @Volatile internal var lastBlockedStorySeenOwner: WeakReference<Any>? = null
    @Volatile internal var lastSeenStoryBuilderOwner: WeakReference<Any>? = null
    @Volatile internal var lastSeenStoryBuilderArgs: Array<Any?>? = null
    @Volatile internal var lastBlockedStorySeenNetworkRequest: BlockedSeenNetworkRequest? = null
    @Volatile internal var entryFeedTabId = 0
    @Volatile internal var entrySearchTabId = 0
    @Volatile internal var entryActionBarEndId = 0
    @Volatile internal var entryInboxButtonId = 0
    @Volatile internal var entryDirectTabId = 0
    @Volatile internal var composerOverflowButtonId = 0
    @Volatile internal var composerOverflowLeftButtonId = 0
    @Volatile internal var composerButtonsContainerId = 0
    @Volatile internal var composerGalleryButtonId = 0
    @Volatile internal var composerVoiceButtonId = 0
    @Volatile internal var composerStickerButtonId = 0
    @Volatile internal var composerTextAreaContainerId = 0
    @Volatile internal var composerCameraButtonId = 0
    @Volatile internal var loggedComposerIds = false
    @Volatile internal var uploadPickerLastLaunchAt = 0L
    @Volatile internal var uploadQualityLogCount = 0
    @Volatile internal var uploadQualitySkippedLogCount = 0
    @Volatile internal var uploadNetworkLogCount = 0
    @Volatile internal var lastStoryComposerSeenAtMs = 0L
    @Volatile internal var lastStoryShareTapAtMs = 0L
    @Volatile internal var nativeJpegTranscoderHooksInstalled = false
    internal val imageRendererQualityHookedMethods = Collections.synchronizedSet(mutableSetOf<String>())
    internal val imageRendererQualityHookedConstructors = Collections.synchronizedSet(mutableSetOf<String>())
    @Volatile internal var heicUploadEncoderState = HEIC_ENCODER_UNKNOWN
    internal val probingHeicUploadEncoder = ThreadLocal.withInitial { false }
    @Volatile internal var mediaClass: Class<*>? = null
    @Volatile internal var mediaImageUrlMethod: Method? = null
    @Volatile internal var mutableMediaDictIntfClass: Class<*>? = null
    @Volatile internal var userClass: Class<*>? = null
    @Volatile internal var userUsernameGetter: Method? = null
    internal val mediaCarouselCandidates = CopyOnWriteArrayList<Method>()
    @Volatile internal var storyVideoVersionIntfClass: Class<*>? = null
    @Volatile internal var storyVideoVersionGetUrl: Method? = null
    @Volatile internal var mediaPandoVideoVersionsGetter: Method? = null
    @Volatile internal var mediaPandoImageInfoGetter: Method? = null
    @Volatile internal var mediaPandoCarouselGetter: Method? = null
    @Volatile internal var imageInfoPandoCandidatesGetter: Method? = null
    @Volatile internal var pandoMediaReflectionAttempted = false
    @Volatile internal var dmMenuClickInterfaceClass: Class<*>? = null
    @Volatile internal var dmPrismItemConstructor: Constructor<*>? = null
    @Volatile internal var dmLegacyItemConstructor: Constructor<*>? = null
    @Volatile internal var dmMessageActionsViewModelClass: Class<*>? = null
    @Volatile internal var dmMessageActionsControllerClass: Class<*>? = null
    @Volatile internal var dmLongPressActionDataClass: Class<*>? = null
    @Volatile internal var dmLongPressActionEnumClass: Class<*>? = null
    @Volatile internal var dmLongPressActionDataConstructor: Constructor<*>? = null
    @Volatile internal var dmNormalLongPressType: Any? = null
    @Volatile internal var dmCustomLongPressEnum: Any? = null
    @Volatile internal var dmPassiveLongPressEnum: Any? = null
    @Volatile internal var dmImageUrlClass: Class<*>? = null
    @Volatile internal var dmMessageActionClickHooked = false
    internal val dmSavedStateLongPressGuardInstallStarted = AtomicBoolean(false)
    @Volatile internal var dmSavedStateLongPressGuardInstalled = false
    internal val dmTouchDispatchHookLock = Any()
    internal val dmTouchDispatchUnhooks = mutableListOf<XC_MethodHook.Unhook>()
    @Volatile internal var dmTouchDispatchHooksInstalled = false
    @Volatile internal var dmTouchDispatchLastLogAtMs = 0L
    @Volatile internal var dmNativeModalSuppressorHooked = false
    @Volatile internal var dmDeferredActionResumeHooked = false
    @Volatile internal var dmSuppressModalLaunchUntilMs = 0L
    @Volatile internal var dmPendingDeferredAction: DeferredDmAction? = null
    @Volatile internal var dmLatestStableActionActivity: WeakReference<Activity>? = null
    @Volatile internal var dmLatestMessageActionLifecycle: DmMessageActionLifecycle? = null
    @Volatile internal var dmLatestMessageActionController: Any? = null
    @Volatile internal var dmLatestMessageActionAnchor: WeakReference<View>? = null
    @Volatile internal var dmLatestMessageActionAnchorAtMs = 0L
    @Volatile internal var dmLatestMessageActionLongPressAtMs = 0L
    @Volatile internal var dmLatestMessageActionWasVoice = false
    @Volatile internal var dmLatestMessageActionWasVisual = false
    @Volatile internal var dmLatestMessageActionMenuWasVoice = false
    @Volatile internal var dmLatestMessageActionMenuWasVisual = false
    @Volatile internal var dmLatestMessageActionMenuTypeSignal = ""
    @Volatile internal var dmLatestMessageActionMenuAtMs = 0L
    @Volatile internal var dmLastRenderedMessageActionMenuVoiceContext: Boolean? = null
    @Volatile internal var dmLastRenderedMessageActionMenuAtMs = 0L
    @Volatile internal var dmLatestMessageActionMediaSnapshot: DmMessageActionMediaSnapshot? = null
    @Volatile internal var dmLatestMessageActionsViewModel: WeakReference<Any>? = null
    @Volatile internal var dmLatestMessageActionsViewModelAtMs = 0L
    @Volatile internal var dmLatestMessageActionVoiceAtMs = 0L
    @Volatile internal var dmLastMessageActionTouchX = -1f
    @Volatile internal var dmLastMessageActionTouchY = -1f
    @Volatile internal var dmLastMessageActionTouchAtMs = 0L
    @Volatile internal var dmLastPotentialLongPressTouchX = -1f
    @Volatile internal var dmLastPotentialLongPressTouchY = -1f
    @Volatile internal var dmLastPotentialLongPressTouchAtMs = 0L
    @Volatile internal var dmSavedStateLongPressGuardUntilMs = 0L
    @Volatile internal var dmLastSavedStateGuardLogAtMs = 0L
    @Volatile internal var dmLastSavedStateGuardDecisionLogAtMs = 0L
    @Volatile internal var dmLastTouchCandidateLogAtMs = 0L
    @Volatile internal var dmLastRestoreUiScheduleLogAtMs = 0L
    @Volatile internal var dmLastCustomActionRowTouchAction = -1
    @Volatile internal var dmLastCustomActionRowTouchAtMs = 0L
    @Volatile internal var dmLastCustomActionRowTouchView = ""
    @Volatile internal var dmLastCustomActionRowVoiceContext: Boolean? = null
    @Volatile internal var dmOverlayGestureDownX = -1f
    @Volatile internal var dmOverlayGestureDownY = -1f
    @Volatile internal var dmOverlayGestureDownAtMs = 0L
    @Volatile internal var dmOverlayGestureHadOverlayAtDown = false
    @Volatile internal var dmLastIgnoredOverlayGestureLogAtMs = 0L
    @Volatile internal var dmLastNonDirectActionRejectLogAtMs = 0L
    @Volatile internal var dmLastMediaCaptureSkipLogAtMs = 0L
    @Volatile internal var dmNonDirectMediaSurfaceCheckAtMs = 0L
    @Volatile internal var dmNonDirectMediaSurfaceActive = false
    @Volatile internal var dmNonDirectMediaSurfaceRoot: WeakReference<View>? = null
    @Volatile internal var mediaUrlDuplicateSkips = 0
    @Volatile internal var mediaUrlFastDuplicateSkips = 0
    @Volatile internal var mediaUrlInputBusySkips = 0
    @Volatile internal var mediaUrlGenericRemembers = 0
    @Volatile internal var mediaUrlDmFallbackRemembers = 0
    @Volatile internal var mediaUrlStatsLastLogAtMs = 0L
    @Volatile internal var keepUnsentLastActionRowRoot: WeakReference<View>? = null
    @Volatile internal var keepUnsentLastActionRowText: String? = null
    @Volatile internal var keepUnsentLastActionRowIds: Set<String> = emptySet()
    @Volatile internal var keepUnsentLastActionRowAtMs = 0L
    @Volatile internal var keepUnsentLastNativeUnsendMarkAtMs = 0L
    @Volatile internal var keepUnsentLastRawTouchScanEventTime = 0L
    @Volatile internal var keepUnsentLastRawTouchScanX = -1f
    @Volatile internal var keepUnsentLastRawTouchScanY = -1f
    @Volatile internal var keepUnsentLastRawTouchCaptureLogAtMs = 0L
    @Volatile internal var keepUnsentLastRawTouchMissLogAtMs = 0L
    @Volatile internal var keepUnsentDeferredRawTouchRoot: WeakReference<View>? = null
    @Volatile internal var keepUnsentDeferredRawTouchView: WeakReference<View>? = null
    @Volatile internal var keepUnsentDeferredRawTouchEventTime = 0L
    @Volatile internal var keepUnsentDeferredRawTouchX = -1f
    @Volatile internal var keepUnsentDeferredRawTouchY = -1f
    @Volatile internal var keepUnsentLastNonDirectProcessSkipLogAtMs = 0L
    @Volatile internal var keepUnsentLastMenuSnapshotMissLogAtMs = 0L
    @Volatile internal var keepUnsentLastNativeUnsendMissLogAtMs = 0L
    @Volatile internal var dmLastOverlayActionKey: String? = null
    @Volatile internal var dmLastOverlayActionAtMs = 0L
    @Volatile internal var dmLastVoiceContextAtMs = 0L
    @Volatile internal var dmDirectSurfaceCheckAtMs = 0L
    @Volatile internal var dmDirectSurfaceActive = false
    @Volatile internal var dmDirectSurfaceRootRef: WeakReference<View>? = null
    @Volatile internal var dmDirectSurfaceReasonCached: String? = null
    @Volatile internal var dmDirectSurfaceLastReason = ""
    @Volatile internal var dmDirectSurfaceLastLogAtMs = 0L
    @Volatile internal var dmOverlayRootCheckAtMs = 0L
    @Volatile internal var dmOverlayRootActive = false
    @Volatile internal var dmOverlayRootRef: WeakReference<View>? = null
    @Volatile internal var dmActiveOverlayRootRef: WeakReference<View>? = null
    @Volatile internal var dmActiveOverlayCheckAtMs = 0L
    @Volatile internal var dmActiveOverlayVisibleCached = false
    @Volatile internal var dmPurrfectRowsRootRef: WeakReference<View>? = null
    @Volatile internal var dmPurrfectRowsCheckAtMs = 0L
    @Volatile internal var dmPurrfectRowsVisibleCached = false
    @Volatile internal var dmMessageListUserScrolledUntilMs = 0L
    @Volatile internal var dmMessageListAutoscrollSuppressUntilMs = 0L
    @Volatile internal var dmLastAutoscrollBlockAtMs = 0L
    @Volatile internal var dmMessageListViewRef: WeakReference<View>? = null
    @Volatile internal var dmMessageListAnchorPosition = -1
    @Volatile internal var dmMessageListAnchorOffset = 0
    @Volatile internal var dmMessageListAnchorScrollOffset = -1
    @Volatile internal var dmLastMoveMaintenanceAtMs = 0L
    @Volatile internal var dmLastMoveMaintenanceX = -1f
    @Volatile internal var dmLastMoveMaintenanceY = -1f
    @Volatile internal var dmLastListAnchorCaptureAtMs = 0L
    @Volatile internal var dmCustomActionPositionGuardUntilMs = 0L
    @Volatile internal var dmLastManualMessageScrollLogAtMs = 0L
    @Volatile internal var dmLastLayoutSuppressLogAtMs = 0L
    @Volatile internal var dmMessageListUserTouchUntilMs = 0L
    internal val dmAutoscrollInternalRestore = ThreadLocal.withInitial { false }
    @Volatile internal var reelsAutoplaySurfaceCheckAtMs = 0L
    @Volatile internal var reelsAutoplaySurfaceActive = false
    @Volatile internal var suppressDmModalPauseCrashUntilMs = 0L
    @Volatile internal var lastProfilePicUrl: String? = null
    @Volatile internal var lastExpandedProfilePicUrl: String? = null
    @Volatile internal var profileResourceIdsResolved = false
    @Volatile internal var expandedProfilePicId = 0x7f0b1651
    @Volatile internal var profileShareCardId = 0x7f0b30cd
    @Volatile internal var profileShareCardDownloadButtonId = 0x7f0b30d1
    @Volatile internal var profileShareCardDownloadSpacerId = 0x7f0b30d2
    @Volatile internal var profileInteractionIconId = 0x7f0b30a3
    @Volatile internal var profileInteractionLabelId = 0x7f0b30a4
    @Volatile internal var profileInteractionLayoutId = 0x7f0e0aca
    @Volatile internal var feedRefreshDialogPending = false
    @Volatile internal var reelsRefreshDialogPending = false
    @Volatile internal var monetPalette: MonetPalette? = null
    @Volatile internal var allowFeedRefreshUntilMs = 0L
    @Volatile internal var allowReelsRefreshUntilMs = 0L
    @Volatile internal var confirmRefreshUiGuardHookedClasses = 0
    @Volatile internal var currentFollowStatusUserId: String? = null
    @Volatile internal var lastFollowToastUserId: String? = null
    @Volatile internal var lastFollowToastAtMs = 0L
    internal val followerToastModelHookInstalled = AtomicBoolean(false)
    @Volatile internal var storyMentionGetterMethod: Method? = null
    @Volatile internal var notesSpoofLogCount = 0
    @Volatile internal var keepUnsentPersistedLoaded = false
    @Volatile internal var keepUnsentPersistDirty = false
    @Volatile internal var keepUnsentPersistScheduled = false
    @Volatile internal var keepUnsentPersistGeneration = 0L
    @Volatile internal var keepUnsentRowDecoratorSeen = false
    @Volatile internal var keepUnsentMarkerAppliedSeen = false
    @Volatile internal var keepUnsentFuzzyMatchSeen = false
    @Volatile internal var keepUnsentRowBindingSeen = false
    @Volatile internal var keepUnsentMissedDecorationSeen = false
    @Volatile internal var keepUnsentViewCandidateSeen = false
    @Volatile internal var keepUnsentViewNoIdsSeen = false
    @Volatile internal var keepUnsentViewNoIdsLaidOutSeen = false
    @Volatile internal var keepUnsentRecyclerBindSeen = false
    @Volatile internal var keepUnsentHolderNoIdsSeen = false
    @Volatile internal var keepUnsentRecyclerHolderNullSeen = false
    @Volatile internal var keepUnsentAdapterPositionSeen = false
    @Volatile internal var keepUnsentAdapterPositionNoIdsSeen = false
    @Volatile internal var keepUnsentAdapterPositionMissingSeen = false
    @Volatile internal var keepUnsentAdapterShapeSeen = false
    @Volatile internal var keepUnsentDebugLogCount = 0
    @Volatile internal var keepUnsentDebugLastAtMs = 0L
    @Volatile internal var flickPerfDownEventMs = 0L
    @Volatile internal var flickPerfDownWallMs = 0L
    @Volatile internal var flickPerfDownX = -1f
    @Volatile internal var flickPerfDownY = -1f
    @Volatile internal var flickPerfRootRef: WeakReference<View>? = null
    @Volatile internal var flickPerfSurfaceAtDown = ""
    @Volatile internal var flickPerfUpWallMs = 0L
    @Volatile internal var flickPerfUpX = -1f
    @Volatile internal var flickPerfUpY = -1f
    @Volatile internal var flickPerfDurationMs = 0L
    @Volatile internal var flickPerfDistanceX = 0f
    @Volatile internal var flickPerfDistanceY = 0f
    @Volatile internal var flickPerfEventCount = 0
    @Volatile internal var flickPerfMaxDispatchMs = 0f
    @Volatile internal var flickPerfDownDispatchMs = 0f
    @Volatile internal var flickPerfUpDispatchMs = 0f
    @Volatile internal var flickPerfMaxPurrfectBeforeMs = 0f
    @Volatile internal var flickPerfDownPurrfectBeforeMs = 0f
    @Volatile internal var flickPerfUpPurrfectBeforeMs = 0f
    @Volatile internal var flickPerfMaxPurrfectNestedMs = 0f
    @Volatile internal var flickPerfDownPurrfectNestedMs = 0f
    @Volatile internal var flickPerfUpPurrfectNestedMs = 0f
    @Volatile internal var flickPerfNestedHookCallTotal = 0
    @Volatile internal var flickPerfAwaitScrollUntilMs = 0L
    @Volatile internal var flickPerfGeneration = 0L
    @Volatile internal var flickPerfScrollLoggedGeneration = 0L
    @Volatile internal var flickPerfLastLogAtMs = 0L
    @Volatile internal var flickPerfFrameGeneration = 0L
    @Volatile internal var flickPerfFrameUntilMs = 0L
    @Volatile internal var flickPerfFrameLastNanos = 0L
    @Volatile internal var flickPerfFrameSamples = 0
    @Volatile internal var flickPerfFrameJank17 = 0
    @Volatile internal var flickPerfFrameJank33 = 0
    @Volatile internal var flickPerfFrameJank50 = 0
    @Volatile internal var flickPerfFrameMaxMs = 0f
    @Volatile internal var flickPerfInputBusyUntilMs = 0L
    @Volatile internal var instagramScrollBusyUntilMs = 0L
    @Volatile internal var scrollDeferredProcessViews = 0
    @Volatile internal var scrollDeferredTextViews = 0
    @Volatile internal var scrollDeferredMediaUrls = 0
    @Volatile internal var scrollDeferredLastLogAtMs = 0L
    @Volatile internal var scrollIdleScanScheduledUntilMs = 0L
    @Volatile internal var scrollIdleScanLastScheduleAtMs = 0L
    @Volatile internal var flickPerfActivityClaimedBy = "-"
    @Volatile internal var knownChatNamesPersistScheduled = false
    @Volatile internal var directChatPruneScheduled = false
    @Volatile internal var lastObservedDirectInboxChatNameMs = 0L
    @Volatile internal var directChatDatabaseSnapshotScheduled = false
    @Volatile internal var lastDirectChatDatabaseSnapshotMs = 0L
    @Volatile internal var lastDirectChatDatabaseSnapshotSource = ""
    @Volatile internal var lastSeenBioText: String? = null
    @Volatile internal var lastSeenBioUsername: String? = null
    @Volatile internal var currentProfileBioText: String? = null
    @Volatile internal var currentProfileUsername: String? = null
    @Volatile internal var currentProfileBioAtMs = 0L
    @Volatile internal var copyBioMenuActiveUntilMs = 0L
    @Volatile internal var copyBioLogCount = 0
    @Volatile internal var commentCopyLogCount = 0
    @Volatile internal var downloadControlLastLogKey = ""
    @Volatile internal var downloadControlLastLogAtMs = 0L
    @Volatile internal var lastReelDownloadMenuBuildAtMs = 0L
    @Volatile internal var lastReelDownloadMediaRef: WeakReference<Any>? = null
    @Volatile internal var lastReelDownloadControllerRef: WeakReference<Any>? = null
    @Volatile internal var userMutedInstagramSoundUntilRestart = false
    @Volatile internal var autoSoundTapInProgress = false
    @Volatile internal var lastAutoSoundDispatchAtMs = 0L
    @Volatile internal var earlyDav1dLibraryBlockInstalled = false
    @Volatile internal var earlyDav1dSystemLoadBlockInstalled = false
    @Volatile internal var earlyDav1dAdapterBlockInstalled = false
    @Volatile internal var dav1dClassLoadMapperInstalled = false
    @Volatile internal var mobileConfigUniverseIdMethod: Method? = null
    @Volatile internal var mobileConfigUniverseIdMethodMissing = false
    internal val localPlusDirectConfigClassLoadHookInstalled = AtomicBoolean(false)
    internal val hookedDav1dRuntimeClasses = Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())
    internal val allowManualDmSeen = ThreadLocal.withInitial { false }
    internal val allowManualStorySeen = ThreadLocal.withInitial { false }
    internal val launchingExternalBrowser = ThreadLocal.withInitial { false }
    internal val suppressDmMessageActionOpenLifecycle = ThreadLocal.withInitial { false }
    internal val handlingCopyBioMenuClick = ThreadLocal.withInitial { false }

    fun init() {
        synchronized(activeHooks) { activeHooks += this }
        if (!installed.compareAndSet(false, true)) return
        val initStarted = SystemClock.uptimeMillis()
        val initialState = state
        val ringScale = storyRingScaleFactor(initialState)
        val shouldInstallNetwork = shouldInstallNetworkHooks(initialState)
        val anyDownloadFeature = hasAnyDownloadFeature()
        val shouldInstallIntentClipboard = shouldInstallIntentAndClipboardHooks(initialState)
        val shouldInstallPreferences = shouldInstallPreferenceHooks(initialState)
        val shouldInstallImageHooks = shouldInstallImageUrlHooks(initialState)
        val shouldInstallActivity = shouldInstallActivityHooks(initialState)
        val shouldInstallView = shouldInstallViewHooks(initialState)
        val shouldInstallScrollBusy = shouldInstallScrollBusyHooks(initialState)
        val shouldInstallDexKit = shouldInstallDexKitHooks(initialState)
        logInfo(
            "Installing Instagram hooks from ${initialState.source}: " +
                "privacy=${initialState.isGhostSeen || initialState.isGhostTyping || initialState.isGhostStory}, " +
                "localPlus=${initialState.localInstagramPlus}, storyLongPress=${initialState.enableStoryTrayLongPressActions}, " +
                "dmContext=${initialState.enableDmContextMenuOptions}, keepUnsent=${initialState.keepUnsentMessages}, " +
                "ui=${initialState.hasAnyFeedSuppression()}, downloads=$anyDownloadFeature, " +
                "network=${initialState.isAdBlockEnabled || initialState.isAnalyticsBlocked || initialState.disableTrackingLinks}"
        )
        logInfo(
            "Instagram diagnostics config confirmRefresh=${initialState.enableConfirmRefresh}/${initialState.confirmRefreshScope} " +
                "startSoundFeed=${initialState.feedVideosStartWithSound} startSoundStories=${initialState.storiesStartWithSound} " +
                "adBlock=${initialState.isAdBlockEnabled} analyticsBlock=${initialState.isAnalyticsBlocked} " +
                "downloadMode=${initialState.reelDownloadControlMode} postDownload=${initialState.enablePostDownload} " +
                "reelDownload=${initialState.enableReelDownload} dmContext=${initialState.enableDmContextMenuOptions} " +
                "keepUnsent=${initialState.keepUnsentMessages} preventDmAutoscroll=${initialState.preventDmMessageListAutoscroll}"
        )
        installHookStep("ScreenshotWindow") { installScreenshotAndWindowHooks() }
        installHookStep("Activity", shouldInstallActivity) { installActivityHooks() }
        installHookStep("DevOptionsStable", initialState.isDevEnabled) { ensureDevOptionsStableHooks("startup") }
        installHookStep("KeepWarmReceiverGuard") { installKeepWarmReceiverGuard() }
        installHookStep("View", shouldInstallView) { installViewHooks() }
        installHookStep("FlickPerf", shouldInstallScrollBusy) { installFlickPerfRecyclerHooks() }
        installHookStep("DirectMessageBehavior", initialState.preventDmMessageListAutoscroll) { installDirectMessageBehaviorHooks() }
        installHookStep("KeepUnsentRecyclerView", initialState.keepUnsentMessages) { installKeepUnsentRecyclerViewHooks() }
        installHookStep("StoryTrayMenuInjection", initialState.enableStoryTrayLongPressActions) { installMenuInjectionHooks() }
        installHookStep("DirectMessageContextMenu", initialState.enableDmContextMenuOptions || initialState.keepUnsentMessages) { installDirectMessageContextMenuHook() }
        installHookStep("SponsoredRecycler", initialState.isAdBlockEnabled) { installSponsoredRecyclerHook() }
        installHookStep("Text", initialState.keepUnsentMessages || hasAnyTextViewWork(initialState)) { installTextHooks() }
        installHookStep("StaticLayoutDateFormat", initialState.enableCustomDateFormat && initialState.customDateFormatComments) { installStaticLayoutDateFormatHooks() }
        installHookStep("IntentClipboard", shouldInstallIntentClipboard) { installIntentAndClipboardHooks() }
        installHookStep("NotesLocationSpoof", hasValidNotesLocationSpoof(initialState)) { installInstagramMapLocationSpoofHooks() }
        installHookStep("ConfirmRefresh", initialState.enableConfirmRefresh) { installConfirmRefreshHooks() }
        installHookStep("Preferences", shouldInstallPreferences) { installPreferenceHooks() }
        installHookStep("RecentSearch", initialState.doNotSaveRecentSearches || initialState.enableHideChats) { installRecentSearchHooks() }
        installHookStep("Resources", ringScale != 1f) { installResourceHooks() }
        installHookStep("ManualVideoOverlay", initialState.disableVideoAutoPlay) { installManualVideoPlayOverlayHooks() }
        installHookStep("Gesture", false) { installGestureHooks() }
        installHookStep("InstagramImage", shouldInstallImageHooks) { installInstagramImageHooks() }
        installHookStep("PostMediaUrlCapture", shouldInstallGenericPostMediaUrlCapture(initialState)) { installPostMediaUrlCaptureHooks() }
        installHookStep("HighQualityUpload", initialState.enableHighQualityStoryUpload) {
            installHighQualityUploadHooks()
            installHeicUploadFallbackHooks()
        }
        installHookStep("StartVideosWithSound", initialState.feedVideosStartWithSound || initialState.storiesStartWithSound) { installStartVideosWithSoundHooks() }
        installHookStep(
            "StoryVideoReflection",
            initialState.enableStoryDownload || initialState.enablePostDownload || initialState.enableReelDownload || initialState.enableReelThumbnailDownload
        ) {
            initStoryVideoVersionReflection()
        }
        installHookStep("MediaDownloadReflection", anyDownloadFeature || initialState.enableDmContextMenuOptions) { initMediaDownloadReflection() }
        installHookStep("CustomEmojiFont", initialState.customEmojiFontEnabled) { InstagramCustomEmojiFontHooks.install(androidContext, appClassLoader) }
        installHookStep("ShareSheetEmojiShortcuts", initialState.enableShareSheetEmojiShortcuts) { InstagramShareSheetEmojiShortcutHooks.install(appClassLoader) }
        installHookStep("DisableShareSheetGroupCreation", initialState.disableGroupCreationFromShareSheet) { InstagramShareSheetGroupCreationHooks.install(appClassLoader) }
        installHookStep("ActivityHistory", initialState.enableActivityHistory) { InstagramActivityHistoryHooks.install(androidContext, appClassLoader) }
        installHookStep("Network", shouldInstallNetwork) {
            installOkHttpHooks()
            installTigonHooks()
        }
        installHookStep("DexKit", shouldInstallDexKit) { installDexKitHooks() }
        if (initialState.enableHideChats) scheduleDirectChatDatabaseSnapshot("startup", 8_000L)
        logInfo(
            "Instagram hook init complete elapsed=${SystemClock.uptimeMillis() - initStarted}ms " +
                "dexMethods=${hookedDexMethods.size} refreshUiGuards=$confirmRefreshUiGuardHookedClasses"
        )
    }

    internal val commentInlineDateFormatter = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue(): SimpleDateFormat = SimpleDateFormat("M/d HH:mm", Locale.getDefault())
    }

    internal val compactCommentInlineDateFormatter = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue(): SimpleDateFormat = SimpleDateFormat("HH:mm", Locale.getDefault())
    }

    internal var copyBioClassesCached = false
    internal val copyBioCachedClassNames = HashSet<String>()

    internal val keepUnsentViewHolderFieldCache = ConcurrentHashMap<Class<*>, Field?>()

    internal inner class DmMessageActionClickListener(
        private val action: Int,
        private val original: View.OnClickListener
    ) : View.OnClickListener {
        override fun onClick(view: View) {
            if (!state.enableDmContextMenuOptions) {
                original.onClick(view)
                return
            }
            if (!shouldClaimDmCustomAction(view, "listener-click")) {
                original.onClick(view)
                return
            }
            clearDmOverlayGestureDown()
            val context = stableDmActionContext(view.context ?: currentActivity ?: androidContext)
            val anchor = recentDmMessageActionAnchor() ?: view
            val sources = dmMessageActionSources(
                owner = original,
                anchor = anchor,
                view = view
            )
            val forcedVoiceContext = recentDmCustomActionRowVoiceContext()
            val url = resolveDmContextUrl(null, anchor, sources)
            logInfo("Claimed custom DM MessageActions listener action=$action voice=${forcedVoiceContext ?: looksLikeVoiceMessageContext(sources, anchor)} forcedVoice=$forcedVoiceContext")
            suppressNativeDmModalLaunch(2_500L)
            restoreDmMessageActionsUiSoon(anchor, sources)
            handleResolvedDmAction(context, null, anchor, action, sources, url, forcedVoiceContext)
            restoreDmMessageActionsUiSoon(anchor, sources)
            dismissDmActionModalSafelySoon()
        }
    }

    internal inner class DmNativeUnsendClickListener(
        private val original: View.OnClickListener
    ) : View.OnClickListener {
        override fun onClick(view: View) {
            original.onClick(view)
            if (state.keepUnsentMessages) markRecentKeepUnsentNativeUnsend()
        }
    }

    internal val keepUnsentDirectViewPathCache = Collections.synchronizedMap(WeakHashMap<View, Boolean>())

    internal val likelyDirectTouchPathCache = Collections.synchronizedMap(WeakHashMap<View, Boolean>())

    internal val sponsoredTextRegex = Regex("^sponsored\\s*[·.]*\\s*$", RegexOption.IGNORE_CASE)
    internal val sponsoredLabelTexts = setOf(
        "sponsored",
        "anzeige",
        "gesponsert",
        "werbung",
        "publicidad",
        "patrocinado",
        "sponsorizzato",
        "reklama",
        "reklame",
        "advertentie",
        "anuncio",
        "annuncio",
        "promocionado",
        "promovido"
    )
    internal val adDisclosureTextRegex = Regex("^ad\\s*\\W{0,2}\\s*$", RegexOption.IGNORE_CASE)
    internal val emailPattern = Regex("[a-z0-9._%+-]+@[a-z0-9.-]+\\.[a-z]{2,}")
    internal val displayNamePattern = Regex("[\\p{L} ._'-]+")
    internal val dimensionPattern = Regex("""(?:s|p)?(\d{2,4})x(\d{2,4})""")
    internal val whitespacePattern = Regex("\\s+")

    internal val hostQuickToggleMasterKeys = listOf(
        "quickToggleSeen", "quickToggleTyping", "quickToggleScreenshot", "quickToggleViewOnce",
        "quickToggleStory", "quickToggleLive", "quickToggleEphemeral", "quickToggleUnsend",
        "quickToggleReplays", "quickTogglePermanentView", "quickToggleAllowScreenshots"
    )

    internal val hostGhostMasterKeys = listOf(
        "isGhostSeen", "isGhostTyping", "isGhostStory", "isGhostLive", "hideVoiceMessageSeen",
        "allowScreenshots", "isGhostScreenshot", "isGhostViewOnce", "enableUnlimitedReplays",
        "permanentViewMode", "keepEphemeralMessages", "keepUnsentMessages",
        "markTextsSeenAfterReply", "storyInteractionSendsSeen"
    )
    internal val hostDistractionMasterKeys = listOf(
        "disableStories", "disableFeed", "disableReels", "disableReelsExceptDM",
        "disableExplore", "disableComments"
    )
    internal val hostMiscMasterKeys = listOf(
        "disableStoryFlipping", "disableVideoAutoPlay", "feedVideosStartWithSound",
        "storiesStartWithSound", "showFollowerToast", "showFeatureToasts",
        "enableStoryMentions", "enableCopyComment", "enableCopyBio",
        "disableDoubleTapLike", "enableMonetTheme", "customEmojiFontEnabled",
        "enableShareSheetEmojiShortcuts", "enableActivityHistory", "enableNavigationTabCustomization",
        "enableConfirmRefresh", "enableNotesLocationSpoof", "enableHideChats",
        "stripShareTrackingParameters", "doNotSaveRecentSearches", "enableCustomDateFormat",
        "openLinksExternally", "replaceShareLinkDomain", "enableStoryTrayLongPressActions"
    )
    internal val hostDownloaderMasterKeys = listOf(
        "enablePostDownload", "enableStoryDownload", "enableReelDownload", "enableProfileDownload",
        "enableReelThumbnailDownload",
        "enableStoryMarkSeenButton", "enableStoryRepostButton", "enableHighQualityStoryUpload",
        "enableDmAnyFileUpload", "enableUploadInstantsFromGallery"
    )

    internal val toJsonStringCache = Collections.synchronizedMap(object : LinkedHashMap<String, String?>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String?>?): Boolean = size > 64
    })

    internal val cachedAbsoluteFormatters = ConcurrentHashMap<String, ThreadLocal<SimpleDateFormat>>()
    internal val cachedCustomDateFormatter = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue(): SimpleDateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
    }
    @Volatile internal var lastCustomDateFormatPattern: String = "yyyy-MM-dd HH:mm"

    internal val dateSurfaceCache = Collections.synchronizedMap(WeakHashMap<View, Boolean>())

}
