package rex.insta.enhancer.core.instagram

import android.app.Activity
import android.app.AlertDialog
import android.app.DownloadManager
import android.app.KeyguardManager
import android.app.Notification
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentResolver
import android.content.Context
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.media.ExifInterface
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.MediaStore
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import java.io.File
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.Collections
import java.util.IdentityHashMap
import java.util.Locale
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

internal object InstagramHushGramHooks {
    private const val TAG = "PurrfectInstaHush"
    private const val PREF_HUSH_STATE = "purrfect_hushgram_state_v1"
    private const val KEY_SEEN_REELS = "seen_reel_ids"
    private const val KEY_STORY_VIEWERS_PREFIX = "story_viewers_"
    private const val CONFIG_MASK_56 = 0x00FF_FFFF_FFFF_FFFFL

    // Exact IG v457 MobileConfig flag specifiers ported from HushGram
    private val REEL_SEEKBAR_BOOL_FALSE_FLAGS = setOf(
        0x8108b1001031dcL, // ORGANIC_LAZY
        0x8108b1001431dfL, // UNIVERSAL_PASS_THROUGH
        0x8108b1001131ddL  // ATTACHED_PASS_THROUGH
    )
    private const val REEL_SEEKBAR_ORGANIC_MIN_SECONDS_FLAG = 0x8208b100291340L

    private val FEED_2X_AND_ZOOM_BOOL_TRUE_FLAGS = setOf(
        // HoldFeedVideoFastPatch (IG v457)
        0x810e7300025129L,
        0x810e730004512bL,
        0x810e730005512cL,
        0x810e730003512aL,
        0x810e7300015128L,
        0x810e7300005127L,
        0x20810e730006512dL,
        0x810e730006512dL,
        // PinchZoomReelsPatch (IG v457)
        0x8105b700011aa5L,
        0x208105b700021aa6L,
        0x8105b700021aa6L
    )

    private const val STORY_LOOP_FLAG = 0x810f4a00015588L

    private val HIDE_META_AI_BOOL_FALSE_FLAGS = setOf(
        0x8103d0001b0fe1L,
        0x8103d200060febL,
        0x8103d5001b0fe8L,
        0x8103d700060ff2L,
        0x8103d9001b1007L,
        0x8103db00061011L,
        0x8103e4001b1031L,
        0x8103e60006103bL,
        0x8103fe001b105eL,
        0x81040000061068L,
        0x81061f00111db1L,
        0x81062600111dbbL,
        0x81062e00111dfbL,
        0x81063c00111e3bL,
        0x81066200111e66L,
        0x8115ab00017750L,
        0x8115d5000176efL,
        0x8115fa00017601L,
        0x811616000174d6L,
        0x81166400017394L
    )

    private val DARK_BG_COLORS = setOf(
        0xFF0C1014.toInt(),
        0xFF0B1014.toInt(),
        0xFF121212.toInt(),
        0xFF15181C.toInt(),
        0xFF16181C.toInt(),
        0xFF18191A.toInt(),
        0xFF1A1A1A.toInt(),
        0xFF1C1E21.toInt(),
        0xFF1E1E1E.toInt(),
        0xFF212328.toInt(),
        0xFF262626.toInt()
    )

    private val installedRuntime = AtomicBoolean(false)
    private val installedFeatures = ConcurrentHashMap.newKeySet<String>()
    private val hookedSignatures = ConcurrentHashMap.newKeySet<String>()
    private val decoratedViews = Collections.synchronizedMap(WeakHashMap<View, Boolean>())
    private val seenReelIds = Collections.synchronizedSet(LinkedHashSet<String>())
    private val cachedStoryViewers = ConcurrentHashMap<String, LinkedHashSet<String>>()
    private val cachedThreads = ConcurrentHashMap<String, MutableList<String>>()
    private val confirmActionBypass = ThreadLocal.withInitial { false }
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var appContextRef: Context? = null

    @Volatile
    private var prefsRef: SharedPreferences? = null

    @Volatile
    private var foregroundActivityRef: WeakReference<Activity>? = null

    @Volatile
    private var lastInboxUnlockElapsed = 0L

    @Volatile
    private var lastObservedVoiceUrl: String? = null

    @Volatile
    private var lastObservedThreadTitle: String? = null

    @Volatile
    private var lastObservedThreadMessages: List<String> = emptyList()

    @Volatile
    private var lastFollowsYouState: Boolean? = null

    @Volatile
    private var pandoFollowedByGetter: Method? = null

    @Volatile
    private var pandoPaidPartnershipGetter: Method? = null

    @Volatile
    private var pandoBoostedStatusGetter: Method? = null

    @Volatile
    private var pandoMediaCommentInfoGetter: Method? = null

    @Volatile
    private var mediaClassRef: Class<*>? = null

    @Volatile
    private var mediaIdGetter: Method? = null

    private val state: InstagramFeatureState
        get() = InstagramFeatureStateStore.current

    fun hasAnyActiveFeature(s: InstagramFeatureState): Boolean {
        return s.hushHidePlusUpsells ||
            s.hushChatPreview ||
            s.hushChatLock ||
            s.hushShowFollowsYou ||
            s.hushVoiceDownload ||
            s.hushCommentMediaSave ||
            s.hushHideMetaAi ||
            s.hushVideoSeekbarsAndControls ||
            s.hushBackgroundPlay ||
            s.hushConfirmActions ||
            s.hushCallBlocker ||
            s.hushPureBlackAmoled ||
            s.hushHideSeenReels ||
            s.hushKeepStoryViewers ||
            s.hushLoopStories ||
            s.hushMarkViewOnceMedia ||
            s.hushStripPhotoExifLocation ||
            s.hushClearMediaCache
    }

    fun needsMobileConfigOverrides(s: InstagramFeatureState = state): Boolean {
        return s.hushVideoSeekbarsAndControls || s.hushLoopStories || s.hushHideMetaAi
    }

    fun resolveBoolConfigOverride(specifier: Long, s: InstagramFeatureState = state): Boolean? {
        val masked = specifier and CONFIG_MASK_56
        if (s.hushVideoSeekbarsAndControls) {
            if (specifier in REEL_SEEKBAR_BOOL_FALSE_FLAGS || masked in REEL_SEEKBAR_BOOL_FALSE_FLAGS) {
                return false
            }
            if (specifier in FEED_2X_AND_ZOOM_BOOL_TRUE_FLAGS || masked in FEED_2X_AND_ZOOM_BOOL_TRUE_FLAGS) {
                return true
            }
        }
        if (s.hushLoopStories) {
            if (specifier == STORY_LOOP_FLAG || masked == STORY_LOOP_FLAG) {
                return true
            }
        }
        if (s.hushHideMetaAi) {
            if (specifier in HIDE_META_AI_BOOL_FALSE_FLAGS || masked in HIDE_META_AI_BOOL_FALSE_FLAGS) {
                return false
            }
        }
        return null
    }

    fun resolveLongConfigOverride(specifier: Long, s: InstagramFeatureState = state): Long? {
        if (!s.hushVideoSeekbarsAndControls) return null
        val masked = specifier and CONFIG_MASK_56
        if (specifier == REEL_SEEKBAR_ORGANIC_MIN_SECONDS_FLAG || masked == REEL_SEEKBAR_ORGANIC_MIN_SECONDS_FLAG) {
            return 0L
        }
        return null
    }

    fun install(context: Context, classLoader: ClassLoader) {
        val appCtx = context.applicationContext ?: context
        appContextRef = appCtx
        if (prefsRef == null) {
            prefsRef = appCtx.getSharedPreferences(PREF_HUSH_STATE, Context.MODE_PRIVATE)
            loadPersistedSeenReels()
        }
        val current = state
        if (current.hushClearMediaCache && installedFeatures.add("runtime_cache_trim")) {
            trimHeavyMediaCacheAsync(appCtx)
        }
        if (current.hushPureBlackAmoled && installedFeatures.add("runtime_pure_black_dsp")) {
            installPureBlackDspAndComposeHooks(classLoader)
        }
        if (current.hushStripPhotoExifLocation && installedFeatures.add("runtime_exif_mediastore")) {
            installMediaStoreAndExifRuntimeHooks()
        }
        if (!hasAnyActiveFeature(current)) return
        if (installedRuntime.compareAndSet(false, true)) {
            installActivityAndViewHooks(appCtx)
            installMediaPlayerVoiceCaptureHook()
            log("Installed HushGram runtime hooks")
        }
    }

    fun installDexKitHooks(dexBridge: InstagramDexKitBridge, classLoader: ClassLoader) {
        val current = state
        if (!hasAnyActiveFeature(current)) return

        if (current.hushVideoSeekbarsAndControls && installedFeatures.add("dex_mc_long")) {
            installMobileConfigLongHooks(dexBridge, classLoader)
        }
        if (current.hushHidePlusUpsells && installedFeatures.add("dex_plus_upsell")) {
            installHidePlusUpsellDexHooks(dexBridge, classLoader)
        }
        if (current.hushChatPreview && installedFeatures.add("dex_chat_preview")) {
            installChatPreviewDexHooks(dexBridge, classLoader)
        }
        if (current.hushChatLock && installedFeatures.add("dex_chat_lock")) {
            installChatLockDexHooks(dexBridge, classLoader)
        }
        if (current.hushShowFollowsYou && installedFeatures.add("dex_follows_you")) {
            installFollowsYouDexHooks(dexBridge, classLoader)
        }
        if (current.hushVoiceDownload && installedFeatures.add("dex_voice_download")) {
            installVoiceDownloadDexHooks(dexBridge, classLoader)
        }
        if (current.hushCommentMediaSave && installedFeatures.add("dex_comment_media")) {
            installCommentMediaSaveDexHooks(dexBridge, classLoader)
        }
        if (current.hushHideMetaAi && installedFeatures.add("dex_hide_meta_ai")) {
            installHideMetaAiDexHooks(dexBridge, classLoader)
        }
        if (current.hushBackgroundPlay && installedFeatures.add("dex_background_play")) {
            installBackgroundPlayDexHooks(dexBridge, classLoader)
        }
        if (current.hushConfirmActions && installedFeatures.add("dex_confirm_actions")) {
            installConfirmActionsDexHooks(dexBridge, classLoader)
        }
        if (current.hushCallBlocker && installedFeatures.add("dex_call_blocker")) {
            installCallBlockerDexHooks(dexBridge, classLoader)
        }
        if (current.hushHideSeenReels && installedFeatures.add("dex_hide_seen_reels")) {
            installHideSeenAndPartnershipReelsDexHooks(dexBridge, classLoader)
        }
        if (current.hushKeepStoryViewers && installedFeatures.add("dex_keep_story_viewers")) {
            installKeepStoryViewersDexHooks(dexBridge, classLoader)
        }
        if (current.hushLoopStories && installedFeatures.add("dex_loop_stories")) {
            installLoopStoriesDexHooks(dexBridge, classLoader)
        }
        if (current.hushMarkViewOnceMedia && installedFeatures.add("dex_mark_view_once")) {
            installMarkViewOnceDexHooks(dexBridge, classLoader)
        }
        if (current.hushStripPhotoExifLocation && installedFeatures.add("dex_strip_exif")) {
            installStripExifDexHooks(dexBridge, classLoader)
        }
        if (current.hushClearMediaCache && installedFeatures.add("dex_clear_media_cache")) {
            installMediaCacheDexHooks(dexBridge, classLoader)
        }
        if (current.hushPureBlackAmoled && installedFeatures.add("runtime_pure_black_dsp")) {
            installPureBlackDspAndComposeHooks(classLoader)
        }
    }

    // -------------------------------------------------------------------------
    // 1. MobileConfig Long Flag Hook (Reel SeekBar Organic Min Seconds = 0)
    // -------------------------------------------------------------------------
    private fun installMobileConfigLongHooks(dexBridge: InstagramDexKitBridge, classLoader: ClassLoader) {
        runCatching {
            val mcTypes = listOf(
                "com.facebook.mobileconfig.factory.MobileConfigUnsafeContext",
                "X.0A4",
                "p000X.C0A4"
            ).mapNotNull { runCatching { Class.forName(it, false, classLoader) }.getOrNull() }
            if (mcTypes.isEmpty()) return

            val candidates = LinkedHashSet<Method>()
            candidates += dexBridge.findMethodsByParamTypes("long", "long")
            candidates += dexBridge.findMethodsByParamTypes("long", "long", "long")
            candidates += dexBridge.findMethodsByParamTypesWithWildcards("long", listOf(null, "long"))
            val concrete = candidates.filter { m ->
                !m.declaringClass.isInterface &&
                    !Modifier.isAbstract(m.modifiers) &&
                    mcTypes.any { it.isAssignableFrom(m.declaringClass) }
            }
            var hooked = 0
            concrete.forEach { method ->
                val sig = "${method.declaringClass.name}.${method.name}:${method.parameterTypes.size}:hush_mc_long"
                if (!hookedSignatures.add(sig)) return@forEach
                method.isAccessible = true
                XposedBridge.hookMethod(
                    method,
                    object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam<*>) {
                            val spec = param.args?.firstOrNull { it is Long } as? Long ?: return
                            val override = resolveLongConfigOverride(spec) ?: return
                            param.result = override
                        }
                    }
                )
                hooked++
            }
            log("Installed HushGram MobileConfig long hooks count=$hooked")
        }.onFailure { log("MobileConfig long hook failed: ${it.message}") }
    }

    // -------------------------------------------------------------------------
    // 2. Hide Instagram Plus Upsells (HidePlusUpsellPatch)
    // -------------------------------------------------------------------------
    private fun installHidePlusUpsellDexHooks(dexBridge: InstagramDexKitBridge, classLoader: ClassLoader) {
        runCatching {
            var hooked = 0
            val methods = (
                dexBridge.findMethodsUsingStrings("MetaSubsEntrypointExperienceBatchQuery") +
                    dexBridge.findMethodsUsingStrings("eligibility_decision", "server_unavailable") +
                    dexBridge.findMethodsUsingStrings("See preview")
                ).distinctBy { "${it.declaringClass.name}.${it.name}:${it.parameterTypes.size}" }

            methods.take(16).forEach { method ->
                val sig = "${method.declaringClass.name}.${method.name}:${method.parameterTypes.size}:hush_plus_upsell"
                if (!hookedSignatures.add(sig)) return@forEach
                method.isAccessible = true
                XposedBridge.hookMethod(
                    method,
                    object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam<*>) {
                            if (!state.hushHidePlusUpsells) return
                            when (method.returnType) {
                                java.lang.Boolean.TYPE, java.lang.Boolean::class.java -> param.result = false
                                Void.TYPE -> {
                                    if (method.declaringClass.name.contains("Upsell", ignoreCase = true) ||
                                        method.declaringClass.name.contains("Subs", ignoreCase = true)
                                    ) {
                                        param.result = null
                                    }
                                }
                            }
                        }

                        override fun afterHookedMethod(param: MethodHookParam<*>) {
                            if (!state.hushHidePlusUpsells) return
                            val res = param.result ?: return
                            if (res.javaClass.name.contains("MetaSubsEntrypointExperienceSnapshot")) {
                                param.result = null
                            } else if (res is Map<*, *> && method.declaringClass.name.contains("Subs", ignoreCase = true)) {
                                param.result = emptyMap<Any, Any>()
                            }
                        }
                    }
                )
                hooked++
            }
            log("Installed HushGram Hide Plus Upsell hooks count=$hooked")
        }.onFailure { log("Hide Plus Upsell hook failed: ${it.message}") }
    }

    // -------------------------------------------------------------------------
    // 3. Chat Preview Without Marking Seen (PreviewChatsPatch)
    // -------------------------------------------------------------------------
    private fun installChatPreviewDexHooks(dexBridge: InstagramDexKitBridge, classLoader: ClassLoader) {
        runCatching {
            var hooked = 0
            // Real IG v457 anchor: inbox thread long-press label array builder loads "[DEBUG] Thread info"
            val labelMethods = dexBridge.findMethodsUsingStrings("[DEBUG] Thread info")
            labelMethods.forEach { method ->
                val sig = "${method.declaringClass.name}.${method.name}:${method.parameterTypes.size}:hush_chat_preview_labels"
                if (!hookedSignatures.add(sig)) return@forEach
                method.isAccessible = true
                XposedBridge.hookMethod(
                    method,
                    object : XC_MethodHook() {
                        override fun afterHookedMethod(param: MethodHookParam<*>) {
                            if (!state.hushChatPreview) return
                            val res = param.result
                            if (res is Array<*> && res.all { it is CharSequence || it == null }) {
                                val list = res.mapNotNull { it?.toString() }.toMutableList()
                                if (list.none { it.equals("Preview", ignoreCase = true) }) {
                                    list.add(0, "Preview")
                                    param.result = list.toTypedArray()
                                }
                            } else if (res is MutableList<*>) {
                                @Suppress("UNCHECKED_CAST")
                                val mutable = res as MutableList<Any?>
                                if (mutable.isNotEmpty() && mutable.first() is CharSequence &&
                                    mutable.none { it?.toString().equals("Preview", ignoreCase = true) }
                                ) {
                                    mutable.add(0, "Preview")
                                }
                            }
                        }
                    }
                )
                hooked++
            }

            // Capture thread menu tap handler on classes referencing THREAD_LEVEL_DEBUG or [DEBUG] Thread info
            val threadMenuClasses = (
                dexBridge.findClassNamesUsingStrings("THREAD_LEVEL_DEBUG") +
                    dexBridge.findClassNamesUsingStrings("[DEBUG] Thread info")
                ).distinct()
            threadMenuClasses.take(8).forEach { clsName ->
                val cls = runCatching { Class.forName(clsName, false, classLoader) }.getOrNull() ?: return@forEach
                cls.declaredMethods.filter { m ->
                    m.returnType == Void.TYPE && m.parameterTypes.any { it.isEnum || CharSequence::class.java.isAssignableFrom(it) }
                }.forEach { method ->
                    val sig = "${method.declaringClass.name}.${method.name}:${method.parameterTypes.size}:hush_chat_preview_click"
                    if (!hookedSignatures.add(sig)) return@forEach
                    method.isAccessible = true
                    XposedBridge.hookMethod(
                        method,
                        object : XC_MethodHook() {
                            override fun beforeHookedMethod(param: MethodHookParam<*>) {
                                if (!state.hushChatPreview) return
                                val matchedPreview = param.args?.any { arg ->
                                    val s = arg?.toString().orEmpty()
                                    s.equals("Preview", ignoreCase = true) || s == "THREAD_LEVEL_DEBUG"
                                } == true
                                // Capture thread messages whenever the menu is interacted with
                                val extracted = extractPreviewStringsFromGraph(param.thisObject, param.args)
                                if (extracted.isNotEmpty()) {
                                    lastObservedThreadMessages = extracted
                                }
                                if (!matchedPreview) return
                                val ctx = extractContextFromArgs(param.thisObject, param.args)
                                    ?: foregroundActivityRef?.get()
                                    ?: appContextRef
                                    ?: return
                                param.result = null
                                mainHandler.post {
                                    showChatPreviewDialog(ctx, lastObservedThreadTitle, extracted.ifEmpty { lastObservedThreadMessages })
                                }
                            }
                        }
                    )
                    hooked++
                }
            }
            log("Installed HushGram Chat Preview hooks count=$hooked")
        }.onFailure { log("Chat Preview dex hook failed: ${it.message}") }
    }

    // -------------------------------------------------------------------------
    // 4. Chat Lock + Notification Redaction (LockMessagesPatch)
    // -------------------------------------------------------------------------
    private fun installChatLockDexHooks(dexBridge: InstagramDexKitBridge, classLoader: ClassLoader) {
        runCatching {
            var hooked = 0
            // Real IG v457 anchor: DirectThreadController.onResume
            val resumeMethods = dexBridge.findMethodsUsingStrings("DirectThreadController.onResume")
            resumeMethods.take(6).forEach { method ->
                val sig = "${method.declaringClass.name}.${method.name}:${method.parameterTypes.size}:hush_chat_lock_resume"
                if (!hookedSignatures.add(sig)) return@forEach
                method.isAccessible = true
                XposedBridge.hookMethod(
                    method,
                    object : XC_MethodHook() {
                        override fun afterHookedMethod(param: MethodHookParam<*>) {
                            if (!state.hushChatLock) return
                            if (isInboxUnlockedRecently()) return
                            val activity = foregroundActivityRef?.get()
                                ?: findActivity(extractContextFromArgs(param.thisObject, param.args))
                                ?: return
                            if (!shouldGateWithKeyguard(activity)) return
                            mainHandler.post {
                                promptDeviceCredentialGate(
                                    context = activity,
                                    onUnlocked = { lastInboxUnlockElapsed = SystemClock.elapsedRealtime() },
                                    onCancelled = { runCatching { activity.onBackPressed() } }
                                )
                            }
                        }
                    }
                )
                hooked++
            }

            // Redact DM notification previews when Chat Lock is active & locked
            val notifMethods = dexBridge.findMethodsUsingStrings("android.support.useSideChannel")
                .filter { it.parameterTypes.any { p -> p == Notification::class.java } }
            notifMethods.take(4).forEach { method ->
                val sig = "${method.declaringClass.name}.${method.name}:${method.parameterTypes.size}:hush_chat_lock_notif"
                if (!hookedSignatures.add(sig)) return@forEach
                method.isAccessible = true
                XposedBridge.hookMethod(
                    method,
                    object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam<*>) {
                            if (!state.hushChatLock || isInboxUnlockedRecently()) return
                            val notif = param.args?.firstOrNull { it is Notification } as? Notification ?: return
                            val extras = notif.extras ?: return
                            val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
                            if (text.isNotEmpty()) {
                                extras.putCharSequence(Notification.EXTRA_TEXT, "Locked message (HushGram Chat Lock)")
                                extras.putCharSequence(Notification.EXTRA_BIG_TEXT, "Locked message")
                            }
                        }
                    }
                )
                hooked++
            }

            // Suppress in-app message banner while locked
            val inAppMethods = dexBridge.findMethodsUsingStrings("no foreground activity to render in-app notification")
            inAppMethods.take(4).forEach { method ->
                val sig = "${method.declaringClass.name}.${method.name}:${method.parameterTypes.size}:hush_chat_lock_inapp"
                if (!hookedSignatures.add(sig)) return@forEach
                method.isAccessible = true
                XposedBridge.hookMethod(
                    method,
                    object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam<*>) {
                            if (!state.hushChatLock || isInboxUnlockedRecently()) return
                            param.result = null
                        }
                    }
                )
                hooked++
            }
            log("Installed HushGram Chat Lock hooks count=$hooked")
        }.onFailure { log("Chat Lock dex hook failed: ${it.message}") }
    }

    // -------------------------------------------------------------------------
    // 5. Follows You Profile Indicator (FriendshipStatusPatch)
    // -------------------------------------------------------------------------
    private fun installFollowsYouDexHooks(dexBridge: InstagramDexKitBridge, classLoader: ClassLoader) {
        runCatching {
            // Resolve IG v457 Pando getter for "followed_by" by field hashCode
            if (pandoFollowedByGetter == null) {
                val hash = "followed_by".hashCode()
                pandoFollowedByGetter = dexBridge.findMethodsUsingNumbers(hash)
                    .firstOrNull { m ->
                        m.parameterTypes.isEmpty() &&
                            (m.returnType == java.lang.Boolean.TYPE || m.returnType == java.lang.Boolean::class.java)
                    }?.apply { isAccessible = true }
            }

            var hooked = 0
            // Real IG v457 anchor: profile header full-name binder loads "bindFullName"
            val bindMethods = (
                dexBridge.findMethodsUsingStrings("bindFullName") +
                    dexBridge.findMethodsUsingStrings("profile_header_full_name_above_vanity")
                ).distinctBy { "${it.declaringClass.name}.${it.name}:${it.parameterTypes.size}" }

            bindMethods.take(12).forEach { method ->
                val sig = "${method.declaringClass.name}.${method.name}:${method.parameterTypes.size}:hush_follows_you_bind"
                if (!hookedSignatures.add(sig)) return@forEach
                method.isAccessible = true
                XposedBridge.hookMethod(
                    method,
                    object : XC_MethodHook() {
                        override fun afterHookedMethod(param: MethodHookParam<*>) {
                            if (!state.hushShowFollowsYou) return
                            val followsYou = findFollowedByInArgs(param.thisObject, param.args)
                            if (followsYou != null) {
                                lastFollowsYouState = followsYou
                                decorateActiveProfileHeaderWithFollowBadge(followsYou)
                            }
                        }
                    }
                )
                hooked++
            }

            // Also hook UserDetailViewModel / UserDetailFragment friendship updates as backup
            val userDetailClasses = listOf(
                "com.instagram.profile.fragment.UserDetailFragment",
                "com.instagram.profile.fragment.UserDetailViewModel"
            )
            userDetailClasses.forEach { clsName ->
                val cls = runCatching { Class.forName(clsName, false, classLoader) }.getOrNull() ?: return@forEach
                cls.declaredMethods.filter { m ->
                    m.parameterTypes.any { it.name == "com.instagram.user.model.User" }
                }.take(6).forEach { method ->
                    val sig = "${method.declaringClass.name}.${method.name}:${method.parameterTypes.size}:hush_follows_you_user"
                    if (!hookedSignatures.add(sig)) return@forEach
                    method.isAccessible = true
                    XposedBridge.hookMethod(
                        method,
                        object : XC_MethodHook() {
                            override fun afterHookedMethod(param: MethodHookParam<*>) {
                                if (!state.hushShowFollowsYou) return
                                val followsYou = findFollowedByInArgs(param.thisObject, param.args) ?: return
                                lastFollowsYouState = followsYou
                                decorateActiveProfileHeaderWithFollowBadge(followsYou)
                            }
                        }
                    )
                    hooked++
                }
            }
            log("Installed HushGram Follows You hooks count=$hooked pandoGetter=${pandoFollowedByGetter?.name}")
        }.onFailure { log("Follows You dex hook failed: ${it.message}") }
    }

    private fun findFollowedByInArgs(thisObj: Any?, args: Array<Any?>?): Boolean? {
        val candidates = ArrayList<Any>()
        thisObj?.let { candidates.add(it) }
        args?.forEach { it?.let(candidates::add) }
        val visited = Collections.newSetFromMap(IdentityHashMap<Any, Boolean>())
        fun scan(obj: Any?, depth: Int): Boolean? {
            if (obj == null || depth > 3 || !visited.add(obj)) return null
            val getter = pandoFollowedByGetter
            if (getter != null && getter.declaringClass.isInstance(obj)) {
                runCatching { getter.invoke(obj) as? Boolean }.getOrNull()?.let { return it }
            }
            readBooleanFieldOrGetter(obj, "followed_by", "isFollowedBy", "followedBy", "getFollowedBy")?.let { return it }
            val clsName = obj.javaClass.name
            if (clsName.startsWith("android.") || clsName.startsWith("java.") || clsName.startsWith("kotlin.")) return null
            var cls: Class<*>? = obj.javaClass
            var fieldsChecked = 0
            while (cls != null && cls != Any::class.java && fieldsChecked < 24) {
                cls.declaredFields.forEach { f ->
                    if (fieldsChecked++ >= 24 || f.type.isPrimitive || Modifier.isStatic(f.modifiers)) return@forEach
                    runCatching {
                        f.isAccessible = true
                        scan(f.get(obj), depth + 1)
                    }.getOrNull()?.let { return it }
                }
                cls = cls.superclass
            }
            return null
        }
        candidates.forEach { c -> scan(c, 0)?.let { return it } }
        return null
    }

    private fun decorateActiveProfileHeaderWithFollowBadge(followsYou: Boolean) {
        mainHandler.post {
            runCatching {
                val activity = foregroundActivityRef?.get() ?: return@runCatching
                val root = activity.window?.decorView as? ViewGroup ?: return@runCatching
                val badgeText = if (followsYou) " · Follows you" else " · Doesn't follow you"
                fun walk(group: ViewGroup) {
                    for (i in 0 until group.childCount) {
                        val child = group.getChildAt(i)
                        if (child is TextView) {
                            val res = viewResourceEntryName(child).lowercase(Locale.US)
                            if (res == "profile_header_full_name_above_vanity" ||
                                res.contains("profile_header_full_name") ||
                                res.contains("row_profile_header_textview_fullname")
                            ) {
                                val current = child.text?.toString().orEmpty()
                                val clean = current
                                    .substringBefore(" · Follows you")
                                    .substringBefore(" · Doesn't follow you")
                                    .substringBefore(" • Follows You")
                                    .substringBefore(" • Doesn't Follow You")
                                if (clean.isNotBlank()) {
                                    child.text = clean + badgeText
                                }
                            }
                        } else if (child is ViewGroup) {
                            walk(child)
                        }
                    }
                }
                walk(root)
            }
        }
    }

    // -------------------------------------------------------------------------
    // 6. Download DM Voice Messages (DownloadVoiceMessagesPatch)
    // -------------------------------------------------------------------------
    private fun installVoiceDownloadDexHooks(dexBridge: InstagramDexKitBridge, classLoader: ClassLoader) {
        runCatching {
            var hooked = 0
            // Real IG v457 anchor 1: voice audio player prepares source link
            val audioSourceMethods = dexBridge.findMethodsUsingStrings("prepare audio source link")
            audioSourceMethods.take(6).forEach { method ->
                val sig = "${method.declaringClass.name}.${method.name}:${method.parameterTypes.size}:hush_voice_prepare"
                if (!hookedSignatures.add(sig)) return@forEach
                method.isAccessible = true
                XposedBridge.hookMethod(
                    method,
                    object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam<*>) {
                            if (!state.hushVoiceDownload) return
                            val url = findHttpUrlInObjectGraph(param.args) ?: findHttpUrlInObjectGraph(param.thisObject)
                            if (!url.isNullOrBlank()) {
                                lastObservedVoiceUrl = url
                            }
                        }
                    }
                )
                hooked++
            }

            // Real IG v457 anchor 2: DirectThreadMediaSaver handles SaveMedia on voice messages
            val saverMethods = (
                dexBridge.findMethodsUsingStrings("DirectThreadMediaSaver") +
                    dexBridge.findMethodsUsingStrings("Invalid message contentType: ")
                ).distinctBy { "${it.declaringClass.name}.${it.name}:${it.parameterTypes.size}" }
            saverMethods.take(8).forEach { method ->
                val sig = "${method.declaringClass.name}.${method.name}:${method.parameterTypes.size}:hush_voice_saver"
                if (!hookedSignatures.add(sig)) return@forEach
                method.isAccessible = true
                XposedBridge.hookMethod(
                    method,
                    object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam<*>) {
                            if (!state.hushVoiceDownload) return
                            val url = findHttpUrlInObjectGraph(param.args) ?: lastObservedVoiceUrl ?: return
                            if (url.contains("audio", ignoreCase = true) ||
                                url.contains(".m4a", ignoreCase = true) ||
                                url.contains("voice", ignoreCase = true) ||
                                url.contains(".aac", ignoreCase = true)
                            ) {
                                val ctx = extractContextFromArgs(param.thisObject, param.args) ?: appContextRef ?: return
                                enqueueMediaDownload(
                                    ctx,
                                    url,
                                    "hush_voice_${System.currentTimeMillis()}.m4a",
                                    "Downloading DM voice message..."
                                )
                                param.result = null
                            }
                        }
                    }
                )
                hooked++
            }
            log("Installed HushGram Voice Download hooks count=$hooked")
        }.onFailure { log("Voice Download dex hook failed: ${it.message}") }
    }

    // -------------------------------------------------------------------------
    // 7. Save Comment Photos / GIFs / Stickers (CommentDiscovery / CommentPhotoDiscovery)
    // -------------------------------------------------------------------------
    private fun installCommentMediaSaveDexHooks(dexBridge: InstagramDexKitBridge, classLoader: ClassLoader) {
        runCatching {
            if (pandoMediaCommentInfoGetter == null) {
                pandoMediaCommentInfoGetter = dexBridge.findMethodsUsingNumbers("media_comment_info".hashCode())
                    .firstOrNull { it.parameterTypes.isEmpty() }
                    ?.apply { isAccessible = true }
            }
            val giphyIntf = runCatching {
                Class.forName("com.instagram.api.schemas.CommentGiphyMediaInfoIntf", false, classLoader)
            }.getOrNull()

            var hooked = 0
            val commentMenuMethods = (
                dexBridge.findMethodsUsingStrings("comment_options_menu_rendered") +
                    dexBridge.findMethodsUsingStrings("select_comment_screen_comment_select_tap_") +
                    dexBridge.findMethodsUsingStrings("instagram_share_comment_to_story_entrypoint_impression")
                ).distinctBy { "${it.declaringClass.name}.${it.name}:${it.parameterTypes.size}" }

            commentMenuMethods.take(10).forEach { method ->
                val sig = "${method.declaringClass.name}.${method.name}:${method.parameterTypes.size}:hush_comment_media"
                if (!hookedSignatures.add(sig)) return@forEach
                method.isAccessible = true
                XposedBridge.hookMethod(
                    method,
                    object : XC_MethodHook() {
                        override fun afterHookedMethod(param: MethodHookParam<*>) {
                            if (!state.hushCommentMediaSave) return
                            val mediaUrl = extractCommentMediaUrl(param.thisObject, param.args, giphyIntf) ?: return
                            val activity = foregroundActivityRef?.get()
                                ?: findActivity(extractContextFromArgs(param.thisObject, param.args))
                                ?: return
                            mainHandler.post {
                                AlertDialog.Builder(activity)
                                    .setTitle("Save Comment Media")
                                    .setMessage("Download this comment photo / GIF?")
                                    .setPositiveButton("Download") { _, _ ->
                                        val ext = when {
                                            mediaUrl.contains(".mp4", ignoreCase = true) -> "mp4"
                                            mediaUrl.contains(".gif", ignoreCase = true) -> "gif"
                                            mediaUrl.contains(".webp", ignoreCase = true) -> "webp"
                                            else -> "jpg"
                                        }
                                        enqueueMediaDownload(
                                            activity,
                                            mediaUrl,
                                            "hush_comment_${System.currentTimeMillis()}.$ext",
                                            "Downloading comment media..."
                                        )
                                    }
                                    .setNegativeButton("Cancel", null)
                                    .show()
                            }
                        }
                    }
                )
                hooked++
            }
            log("Installed HushGram Comment Media Save hooks count=$hooked")
        }.onFailure { log("Comment Media Save dex hook failed: ${it.message}") }
    }

    private fun extractCommentMediaUrl(thisObj: Any?, args: Array<Any?>?, giphyIntf: Class<*>?): String? {
        val roots = ArrayList<Any>()
        args?.forEach { it?.let(roots::add) }
        thisObj?.let(roots::add)
        val visited = Collections.newSetFromMap(IdentityHashMap<Any, Boolean>())
        fun scan(obj: Any?, depth: Int): String? {
            if (obj == null || depth > 4 || !visited.add(obj)) return null
            if (obj is String && isCdnMediaUrl(obj)) return obj
            val commentInfoGetter = pandoMediaCommentInfoGetter
            if (commentInfoGetter != null && commentInfoGetter.declaringClass.isInstance(obj)) {
                runCatching { commentInfoGetter.invoke(obj) }.getOrNull()?.let { info ->
                    scan(info, depth + 1)?.let { return it }
                }
            }
            if (giphyIntf != null && giphyIntf.isInstance(obj)) {
                findHttpUrlInObjectGraph(obj)?.let { return it }
            }
            if (obj is Iterable<*>) {
                obj.take(10).forEach { scan(it, depth + 1)?.let { u -> return u } }
                return null
            }
            val name = obj.javaClass.name
            if (name.startsWith("android.") || name.startsWith("java.")) return null
            var cls: Class<*>? = obj.javaClass
            var count = 0
            while (cls != null && cls != Any::class.java && count < 28) {
                cls.declaredFields.forEach { f ->
                    if (count++ >= 28 || f.type.isPrimitive || Modifier.isStatic(f.modifiers)) return@forEach
                    runCatching {
                        f.isAccessible = true
                        scan(f.get(obj), depth + 1)
                    }.getOrNull()?.let { return it }
                }
                cls = cls.superclass
            }
            return null
        }
        roots.forEach { r -> scan(r, 0)?.let { return it } }
        return null
    }

    // -------------------------------------------------------------------------
    // 8. Hide Meta AI Surfaces (HideMetaAiPatch + sub-patches)
    // -------------------------------------------------------------------------
    private fun installHideMetaAiDexHooks(dexBridge: InstagramDexKitBridge, classLoader: ClassLoader) {
        runCatching {
            var hooked = 0
            // Profile Muse banner ("impression_muse_banner" / "Meet Muse, your personal AI agent")
            val bannerMethods = (
                dexBridge.findMethodsUsingStrings("impression_muse_banner") +
                    dexBridge.findMethodsUsingStrings("Meet Muse, your personal AI agent") +
                    dexBridge.findMethodsUsingStrings("HatchInboxRow") +
                    dexBridge.findMethodsUsingStrings("HatchUpsellVideoButton") +
                    dexBridge.findMethodsUsingStrings("Restyled with Meta AI")
                ).distinctBy { "${it.declaringClass.name}.${it.name}:${it.parameterTypes.size}" }

            bannerMethods.take(20).forEach { method ->
                val sig = "${method.declaringClass.name}.${method.name}:${method.parameterTypes.size}:hush_hide_meta_ai"
                if (!hookedSignatures.add(sig)) return@forEach
                method.isAccessible = true
                XposedBridge.hookMethod(
                    method,
                    object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam<*>) {
                            if (!state.hushHideMetaAi) return
                            if (method.returnType == java.lang.Boolean.TYPE || method.returnType == java.lang.Boolean::class.java) {
                                param.result = false
                            }
                        }

                        override fun afterHookedMethod(param: MethodHookParam<*>) {
                            if (!state.hushHideMetaAi) return
                            val view = param.result as? View
                            if (view != null) {
                                hideViewSafely(view)
                            }
                        }
                    }
                )
                hooked++
            }
            log("Installed HushGram Hide Meta AI hooks count=$hooked (+20 MobileConfig bool flags)")
        }.onFailure { log("Hide Meta AI dex hook failed: ${it.message}") }
    }

    // -------------------------------------------------------------------------
    // 9. Background Video Play (BackgroundPlayPatch)
    // -------------------------------------------------------------------------
    private fun installBackgroundPlayDexHooks(dexBridge: InstagramDexKitBridge, classLoader: ClassLoader) {
        runCatching {
            var hooked = 0
            // Real IG v457 anchor: video player class loading both "fragment_paused" and "single_tap_paused"
            val playerClasses = dexBridge.findClassNamesUsingStrings("fragment_paused", "single_tap_paused")
                .ifEmpty { dexBridge.findClassNamesUsingStrings("fragment_paused") }
            playerClasses.take(8).forEach { clsName ->
                val cls = runCatching { Class.forName(clsName, false, classLoader) }.getOrNull() ?: return@forEach
                cls.declaredMethods.filter { m ->
                    !Modifier.isStatic(m.modifiers) &&
                        m.returnType == Void.TYPE &&
                        m.parameterTypes.any { it == String::class.java }
                }.forEach { method ->
                    val sig = "${method.declaringClass.name}.${method.name}:${method.parameterTypes.size}:hush_bg_play"
                    if (!hookedSignatures.add(sig)) return@forEach
                    method.isAccessible = true
                    XposedBridge.hookMethod(
                        method,
                        object : XC_MethodHook() {
                            override fun beforeHookedMethod(param: MethodHookParam<*>) {
                                if (!state.hushBackgroundPlay) return
                                val reason = param.args?.firstOrNull { it is String } as? String ?: return
                                if (reason == "fragment_paused" || reason == "activity_paused" || reason == "backgrounded") {
                                    param.result = null
                                }
                            }
                        }
                    )
                    hooked++
                }
            }
            log("Installed HushGram Background Play hooks count=$hooked")
        }.onFailure { log("Background Play dex hook failed: ${it.message}") }
    }

    // -------------------------------------------------------------------------
    // 10. Ask Before Like / Follow / Call (AskBeforeLike/Follow/CallPatch)
    // -------------------------------------------------------------------------
    private fun installConfirmActionsDexHooks(dexBridge: InstagramDexKitBridge, classLoader: ClassLoader) {
        runCatching {
            var hooked = 0

            // A) Feed Like confirmation: non-static void method loading "like_media" taking Media
            val likeMethods = (
                dexBridge.findMethodsUsingStrings("like_media")
                    .filter { !Modifier.isStatic(it.modifiers) && it.returnType == Void.TYPE && it.parameterTypes.any { p -> p.name == "com.instagram.feed.media.Media" } } +
                    dexBridge.findClassNamesUsingStrings("LikeActionHandler").flatMap { clsName ->
                        runCatching { Class.forName(clsName, false, classLoader) }.getOrNull()
                            ?.declaredMethods
                            ?.filter { !Modifier.isStatic(it.modifiers) && it.returnType == Void.TYPE && it.parameterTypes.any { p -> p.name == "com.instagram.feed.media.Media" } }
                            .orEmpty()
                    }
                ).distinctBy { "${it.declaringClass.name}.${it.name}:${it.parameterTypes.size}" }

            likeMethods.take(8).forEach { method ->
                if (hookWithConfirmDialog(method, "hush_confirm_like", "Like this post/reel?")) hooked++
            }

            // B) Follow confirmation: FollowButtonBase.getHelper() class -> 9-param follow action method
            runCatching {
                val followBase = Class.forName("com.instagram.user.follow.FollowButtonBase", false, classLoader)
                val helperType = followBase.declaredMethods.firstOrNull { it.name == "getHelper" }?.returnType
                helperType?.declaredMethods?.filter { m ->
                    !Modifier.isStatic(m.modifiers) &&
                        m.returnType == Void.TYPE &&
                        m.parameterTypes.size >= 5 &&
                        m.parameterTypes.any { it.name == "com.instagram.common.session.UserSession" }
                }?.take(4)?.forEach { method ->
                    if (hookWithConfirmDialog(method, "hush_confirm_follow", "Change follow status?")) hooked++
                }
            }

            // C) Call confirmation: non-static void taking RtcStartCoWatchPlaybackArguments or in DirectStartCallDelegate
            val callStartMethods = (
                dexBridge.findMethodsByParamTypesWithWildcards(
                    "void",
                    listOf(null, null, "com.instagram.model.rtc.cowatch.RtcStartCoWatchPlaybackArguments", "boolean")
                ) +
                    dexBridge.findMethodsUsingStrings("DirectStartCallDelegate.startCall called while in cleared state. Entry point: %s")
                ).filter { !Modifier.isStatic(it.modifiers) && it.returnType == Void.TYPE }
                .distinctBy { "${it.declaringClass.name}.${it.name}:${it.parameterTypes.size}" }

            callStartMethods.take(6).forEach { method ->
                val sig = "${method.declaringClass.name}.${method.name}:${method.parameterTypes.size}:hush_confirm_or_block_call"
                if (!hookedSignatures.add(sig)) return@forEach
                method.isAccessible = true
                XposedBridge.hookMethod(
                    method,
                    object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam<*>) {
                            if (confirmActionBypass.get() == true) return
                            if (state.hushCallBlocker) {
                                param.result = null
                                foregroundActivityRef?.get()?.let { act ->
                                    mainHandler.post { Toast.makeText(act, "Call blocked by HushGram", Toast.LENGTH_SHORT).show() }
                                }
                                return
                            }
                            if (!state.hushConfirmActions) return
                            val activity = foregroundActivityRef?.get() ?: return
                            val thisObj = param.thisObject
                            val argsCopy = param.args?.clone() ?: emptyArray()
                            param.result = null
                            mainHandler.post {
                                AlertDialog.Builder(activity)
                                    .setTitle("Confirm Call")
                                    .setMessage("Are you sure you want to start this call?")
                                    .setPositiveButton("Call") { _, _ ->
                                        invokeWithConfirmBypass(method, thisObj, argsCopy)
                                    }
                                    .setNegativeButton("Cancel", null)
                                    .show()
                            }
                        }
                    }
                )
                hooked++
            }
            log("Installed HushGram Confirm Actions hooks count=$hooked")
        }.onFailure { log("Confirm Actions dex hook failed: ${it.message}") }
    }

    private fun hookWithConfirmDialog(method: Method, tag: String, message: String): Boolean {
        val sig = "${method.declaringClass.name}.${method.name}:${method.parameterTypes.size}:$tag"
        if (!hookedSignatures.add(sig)) return false
        method.isAccessible = true
        XposedBridge.hookMethod(
            method,
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam<*>) {
                    if (!state.hushConfirmActions || confirmActionBypass.get() == true) return
                    val activity = foregroundActivityRef?.get() ?: return
                    val thisObj = param.thisObject
                    val argsCopy = param.args?.clone() ?: emptyArray()
                    param.result = null
                    mainHandler.post {
                        AlertDialog.Builder(activity)
                            .setTitle("Confirm Action")
                            .setMessage(message)
                            .setPositiveButton("Yes") { _, _ ->
                                invokeWithConfirmBypass(method, thisObj, argsCopy)
                            }
                            .setNegativeButton("Cancel", null)
                            .show()
                    }
                }
            }
        )
        return true
    }

    private fun invokeWithConfirmBypass(method: Method, thisObj: Any?, args: Array<Any?>) {
        confirmActionBypass.set(true)
        try {
            runCatching { method.invoke(thisObj, *args) }
                .onFailure { log("Confirm action re-invoke failed on ${method.name}: ${it.message}") }
        } finally {
            confirmActionBypass.set(false)
        }
    }

    // -------------------------------------------------------------------------
    // 11. Call Blocker (CallBlockerPatch)
    // -------------------------------------------------------------------------
    private fun installCallBlockerDexHooks(dexBridge: InstagramDexKitBridge, classLoader: ClassLoader) {
        runCatching {
            var hooked = 0
            // Real IG v457 anchor: incoming call ring handler loading "rtc_call_activity_intent_action_incoming_call"
            val incomingMethods = dexBridge.findMethodsUsingStrings("rtc_call_activity_intent_action_incoming_call")
                .filter { m ->
                    m.returnType == Void.TYPE &&
                        m.parameterTypes.any { it.name == "com.instagram.rtc.signaling.models.RtcConnectionEntity" }
                }
                .ifEmpty {
                    dexBridge.findMethodsUsingStrings("rtc_call_activity_intent_action_incoming_call")
                        .filter { it.returnType == Void.TYPE }
                }

            incomingMethods.take(6).forEach { method ->
                val sig = "${method.declaringClass.name}.${method.name}:${method.parameterTypes.size}:hush_call_blocker"
                if (!hookedSignatures.add(sig)) return@forEach
                method.isAccessible = true
                XposedBridge.hookMethod(
                    method,
                    object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam<*>) {
                            if (!state.hushCallBlocker) return
                            param.result = null
                            log("Dropped incoming Instagram call via ${method.declaringClass.name}.${method.name}")
                        }
                    }
                )
                hooked++
            }
            log("Installed HushGram Call Blocker hooks count=$hooked")
        }.onFailure { log("Call Blocker dex hook failed: ${it.message}") }
    }

    // -------------------------------------------------------------------------
    // 12. Pure Black AMOLED Mode (PureBlackPatch: ColorData + BasePrismColors)
    // -------------------------------------------------------------------------
    private fun installPureBlackDspAndComposeHooks(classLoader: ClassLoader) {
        // A) Hook com.facebook.dsp.core.ColorData constructors (dark theme gray -> #FF000000)
        runCatching {
            val colorDataCls = Class.forName("com.facebook.dsp.core.ColorData", false, classLoader)
            colorDataCls.declaredConstructors.forEach { ctor ->
                val sig = "${colorDataCls.name}.<init>:${ctor.parameterTypes.size}:hush_pure_black_dsp"
                if (!hookedSignatures.add(sig)) return@forEach
                ctor.isAccessible = true
                XposedBridge.hookMethod(
                    ctor,
                    object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam<*>) {
                            if (!state.hushPureBlackAmoled) return
                            val args = param.args ?: return
                            for (i in args.indices) {
                                val v = args[i] as? Int ?: continue
                                if (isDarkSurfaceColor(v)) {
                                    args[i] = Color.BLACK
                                }
                            }
                        }
                    }
                )
            }
            log("Hooked ColorData constructors for Pure Black AMOLED")
        }.onFailure { log("ColorData hook skipped: ${it.message}") }

        // B) Patch BasePrismColors & BasePrismColorsV2 static fields (0xFF0C1014 -> 0xFF000000)
        val prismClasses = listOf(
            "com.instagram.compose.core.theme.BasePrismColors",
            "com.instagram.compose.core.theme.BasePrismColorsV2"
        )
        prismClasses.forEach { clsName ->
            runCatching {
                val cls = Class.forName(clsName, true, classLoader)
                var patched = 0
                cls.declaredFields.forEach { field ->
                    if (!Modifier.isStatic(field.modifiers)) return@forEach
                    field.isAccessible = true
                    when (field.type) {
                        java.lang.Long.TYPE -> {
                            val current = field.getLong(null)
                            val argb = (current ushr 32).toInt()
                            if (isDarkSurfaceColor(argb)) {
                                field.setLong(null, 0xFF000000L shl 32)
                                patched++
                            }
                        }
                        java.lang.Integer.TYPE -> {
                            val current = field.getInt(null)
                            if (isDarkSurfaceColor(current)) {
                                field.setInt(null, Color.BLACK)
                                patched++
                            }
                        }
                    }
                }
                if (patched > 0) {
                    log("Patched $patched dark colors in $clsName to Pure Black")
                }
            }
        }
    }

    private fun isDarkSurfaceColor(color: Int): Boolean {
        if (color == Color.BLACK) return false
        if (color in DARK_BG_COLORS) return true
        val a = Color.alpha(color)
        if (a < 240) return false
        val r = Color.red(color)
        val g = Color.green(color)
        val b = Color.blue(color)
        return r in 4..42 && g in 4..45 && b in 4..52 &&
            kotlin.math.abs(r - g) <= 12 && kotlin.math.abs(g - b) <= 16
    }

    // -------------------------------------------------------------------------
    // 13. Hide Seen & Paid Partnership Reels (HideSeenReelsPatch + HidePaidPartnershipReelsPatch)
    // -------------------------------------------------------------------------
    private fun installHideSeenAndPartnershipReelsDexHooks(dexBridge: InstagramDexKitBridge, classLoader: ClassLoader) {
        runCatching {
            if (mediaClassRef == null) {
                mediaClassRef = runCatching { Class.forName("com.instagram.feed.media.Media", false, classLoader) }.getOrNull()
                mediaIdGetter = mediaClassRef?.declaredMethods?.firstOrNull {
                    it.name == "getId" && it.parameterTypes.isEmpty() && it.returnType == String::class.java
                }?.apply { isAccessible = true }
            }
            if (pandoPaidPartnershipGetter == null) {
                pandoPaidPartnershipGetter = dexBridge.findMethodsUsingNumbers("is_paid_partnership".hashCode())
                    .firstOrNull { it.parameterTypes.isEmpty() && (it.returnType == java.lang.Boolean.TYPE || it.returnType == java.lang.Boolean::class.java) }
                    ?.apply { isAccessible = true }
            }
            if (pandoBoostedStatusGetter == null) {
                pandoBoostedStatusGetter = dexBridge.findMethodsUsingNumbers("boosted_status".hashCode())
                    .firstOrNull { it.parameterTypes.isEmpty() && it.returnType == String::class.java }
                    ?.apply { isAccessible = true }
            }

            var hooked = 0
            // A) Record watched reel IDs via IG v457 PendingClipsSeenState class
            val seenBatchClasses = dexBridge.findClassNamesUsingStrings("PendingClipsSeenState#progressImpressionsEncodeFailure")
            seenBatchClasses.take(4).forEach { clsName ->
                val cls = runCatching { Class.forName(clsName, false, classLoader) }.getOrNull() ?: return@forEach
                cls.declaredMethods.filter { m ->
                    val p = m.parameterTypes
                    (p.size == 2 && p[0] == String::class.java && p[1] == String::class.java) ||
                        (p.size == 3 && p[1] == String::class.java && p[2] == String::class.java)
                }.forEach { method ->
                    val sig = "${method.declaringClass.name}.${method.name}:${method.parameterTypes.size}:hush_record_seen_reel"
                    if (!hookedSignatures.add(sig)) return@forEach
                    method.isAccessible = true
                    XposedBridge.hookMethod(
                        method,
                        object : XC_MethodHook() {
                            override fun beforeHookedMethod(param: MethodHookParam<*>) {
                                val mediaId = param.args?.firstOrNull { it is String && it.isNotBlank() } as? String ?: return
                                recordSeenReelId(mediaId)
                            }
                        }
                    )
                    hooked++
                }
            }

            // B) Filter Reels page & data-source insertions (clips_delivery_prefetch / AbstractPaginatingClipsItemsFetcher)
            val fetcherClasses = (
                dexBridge.findClassNamesUsingStrings("AbstractPaginatingClipsItemsFetcher.maybeFetchInternal") +
                    dexBridge.findClassNamesUsingStrings("clips_delivery_prefetch")
                ).distinct()
            fetcherClasses.take(6).forEach { clsName ->
                val cls = runCatching { Class.forName(clsName, false, classLoader) }.getOrNull() ?: return@forEach
                cls.declaredMethods.filter { m ->
                    m.parameterTypes.any { List::class.java.isAssignableFrom(it) } ||
                        List::class.java.isAssignableFrom(m.returnType)
                }.take(10).forEach { method ->
                    val sig = "${method.declaringClass.name}.${method.name}:${method.parameterTypes.size}:hush_filter_reels"
                    if (!hookedSignatures.add(sig)) return@forEach
                    method.isAccessible = true
                    XposedBridge.hookMethod(
                        method,
                        object : XC_MethodHook() {
                            override fun beforeHookedMethod(param: MethodHookParam<*>) {
                                if (!state.hushHideSeenReels) return
                                val args = param.args ?: return
                                for (i in args.indices) {
                                    val list = args[i] as? List<*> ?: continue
                                    val filtered = filterSeenAndPaidReels(list)
                                    if (filtered !== list) {
                                        args[i] = filtered
                                    }
                                }
                            }

                            override fun afterHookedMethod(param: MethodHookParam<*>) {
                                if (!state.hushHideSeenReels) return
                                val list = param.result as? List<*> ?: return
                                val filtered = filterSeenAndPaidReels(list)
                                if (filtered !== list) {
                                    param.result = filtered
                                }
                            }
                        }
                    )
                    hooked++
                }
            }
            log("Installed HushGram Hide Seen & Paid Partnership Reels hooks count=$hooked")
        }.onFailure { log("Hide Seen Reels dex hook failed: ${it.message}") }
    }

    private fun filterSeenAndPaidReels(list: List<*>): List<*> {
        if (list.isEmpty()) return list
        val mCls = mediaClassRef ?: return list
        var changed = false
        val kept = ArrayList<Any?>(list.size)
        for (item in list) {
            val media = unwrapMedia(item, mCls)
            if (media == null) {
                kept.add(item)
                continue
            }
            val id = runCatching { mediaIdGetter?.invoke(media) as? String }.getOrNull()
            val isSeen = !id.isNullOrBlank() && seenReelIds.contains(id)
            val isPaid = isPaidPartnershipOrBoosted(media)
            if (isSeen || isPaid) {
                changed = true
            } else {
                kept.add(item)
            }
        }
        return if (changed && kept.isNotEmpty()) kept else list
    }

    private fun unwrapMedia(item: Any?, mediaCls: Class<*>): Any? {
        if (item == null) return null
        if (mediaCls.isInstance(item)) return item
        var cls: Class<*>? = item.javaClass
        var checked = 0
        while (cls != null && cls != Any::class.java && checked < 14) {
            cls.declaredFields.forEach { f ->
                if (checked++ >= 14 || f.type.isPrimitive || Modifier.isStatic(f.modifiers)) return@forEach
                if (f.type == mediaCls) {
                    return runCatching {
                        f.isAccessible = true
                        f.get(item)
                    }.getOrNull()
                }
            }
            cls = cls.superclass
        }
        return null
    }

    private fun isPaidPartnershipOrBoosted(media: Any): Boolean {
        pandoPaidPartnershipGetter?.let { g ->
            if (g.declaringClass.isInstance(media)) {
                if (runCatching { g.invoke(media) as? Boolean }.getOrNull() == true) return true
            }
        }
        pandoBoostedStatusGetter?.let { g ->
            if (g.declaringClass.isInstance(media)) {
                val status = runCatching { g.invoke(media) as? String }.getOrNull()
                if (!status.isNullOrBlank() && !status.equals("not_boosted", ignoreCase = true)) return true
            }
        }
        return readBooleanFieldOrGetter(media, "is_paid_partnership", "isPaidPartnership") == true
    }

    private fun loadPersistedSeenReels() {
        runCatching {
            val stored = prefsRef?.getStringSet(KEY_SEEN_REELS, null) ?: return
            seenReelIds.addAll(stored)
        }
    }

    private fun recordSeenReelId(mediaId: String) {
        if (!seenReelIds.add(mediaId)) return
        if (seenReelIds.size > 1200) {
            val iter = seenReelIds.iterator()
            var drop = seenReelIds.size - 1000
            while (drop-- > 0 && iter.hasNext()) {
                iter.next()
                iter.remove()
            }
        }
        runCatching {
            prefsRef?.edit()?.putStringSet(KEY_SEEN_REELS, HashSet(seenReelIds))?.apply()
        }
    }

    // -------------------------------------------------------------------------
    // 14. Keep Story Viewers Beyond 24h (KeepStoryViewersPatch)
    // -------------------------------------------------------------------------
    private fun installKeepStoryViewersDexHooks(dexBridge: InstagramDexKitBridge, classLoader: ClassLoader) {
        runCatching {
            var hooked = 0
            // Real IG v457 anchors: "fetched_ig_viewers_count" & "media/%s/list_reel_media_viewer/"
            val viewerMethods = (
                dexBridge.findMethodsUsingStrings("fetched_ig_viewers_count") +
                    dexBridge.findMethodsUsingStrings("media/%s/list_reel_media_viewer/")
                ).distinctBy { "${it.declaringClass.name}.${it.name}:${it.parameterTypes.size}" }

            viewerMethods.take(10).forEach { method ->
                val sig = "${method.declaringClass.name}.${method.name}:${method.parameterTypes.size}:hush_story_viewers"
                if (!hookedSignatures.add(sig)) return@forEach
                method.isAccessible = true
                XposedBridge.hookMethod(
                    method,
                    object : XC_MethodHook() {
                        override fun afterHookedMethod(param: MethodHookParam<*>) {
                            if (!state.hushKeepStoryViewers) return
                            val usernames = extractUsernamesFromGraph(param.result) + extractUsernamesFromGraph(param.args)
                            if (usernames.isNotEmpty()) {
                                val storyKey = findStoryKeyFromGraph(param.thisObject, param.args) ?: "latest"
                                val set = cachedStoryViewers.getOrPut(storyKey) { LinkedHashSet() }
                                val before = set.size
                                set.addAll(usernames)
                                if (set.size > before) {
                                    prefsRef?.edit()?.putStringSet(KEY_STORY_VIEWERS_PREFIX + storyKey, HashSet(set))?.apply()
                                    log("Cached story viewers story=$storyKey total=${set.size}")
                                }
                            }
                        }
                    }
                )
                hooked++
            }
            log("Installed HushGram Keep Story Viewers hooks count=$hooked")
        }.onFailure { log("Keep Story Viewers dex hook failed: ${it.message}") }
    }

    // -------------------------------------------------------------------------
    // 15. Loop Stories Automatically (LoopStoryPatch)
    // -------------------------------------------------------------------------
    private fun installLoopStoriesDexHooks(dexBridge: InstagramDexKitBridge, classLoader: ClassLoader) {
        runCatching {
            var hooked = 0
            // Direct method hook on methods loading STORY_LOOP_FLAG (0x810f4a00015588L) returning boolean
            val loopMethods = dexBridge.findMethodsUsingNumbers(STORY_LOOP_FLAG)
                .filter { it.returnType == java.lang.Boolean.TYPE || it.returnType == java.lang.Boolean::class.java }
            loopMethods.take(8).forEach { method ->
                val sig = "${method.declaringClass.name}.${method.name}:${method.parameterTypes.size}:hush_loop_stories"
                if (!hookedSignatures.add(sig)) return@forEach
                method.isAccessible = true
                XposedBridge.hookMethod(
                    method,
                    object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam<*>) {
                            if (!state.hushLoopStories) return
                            param.result = true
                        }
                    }
                )
                hooked++
            }
            log("Installed HushGram Loop Stories hooks count=$hooked (+MobileConfig flag 0x810f4a00015588)")
        }.onFailure { log("Loop Stories dex hook failed: ${it.message}") }
    }

    // -------------------------------------------------------------------------
    // 16. Mark View-Once Media in DM (MarkViewOncePatch)
    // -------------------------------------------------------------------------
    private fun installMarkViewOnceDexHooks(dexBridge: InstagramDexKitBridge, classLoader: ClassLoader) {
        runCatching {
            var hooked = 0
            // Real IG v457 anchor: 2-param bind method loading "story_camera_reply" and "story_remix_reply"
            val bindMethods = dexBridge.findMethodsUsingStrings("story_camera_reply", "story_remix_reply")
                .filter { it.returnType == Void.TYPE }
            bindMethods.take(6).forEach { method ->
                val sig = "${method.declaringClass.name}.${method.name}:${method.parameterTypes.size}:hush_mark_view_once"
                if (!hookedSignatures.add(sig)) return@forEach
                method.isAccessible = true
                XposedBridge.hookMethod(
                    method,
                    object : XC_MethodHook() {
                        override fun afterHookedMethod(param: MethodHookParam<*>) {
                            if (!state.hushMarkViewOnceMedia) return
                            val isOnce = containsViewOnceMarker(param.args)
                            if (!isOnce) return
                            val container = findFirstViewInArgs(param.thisObject, param.args) ?: return
                            mainHandler.post { decorateViewOnceContainer(container) }
                        }
                    }
                )
                hooked++
            }
            log("Installed HushGram Mark View-Once hooks count=$hooked")
        }.onFailure { log("Mark View-Once dex hook failed: ${it.message}") }
    }

    private fun containsViewOnceMarker(args: Array<Any?>?): Boolean {
        args ?: return false
        val visited = Collections.newSetFromMap(IdentityHashMap<Any, Boolean>())
        fun scan(obj: Any?, depth: Int): Boolean {
            if (obj == null || depth > 2 || !visited.add(obj)) return false
            if (obj is String) return obj.equals("once", ignoreCase = true) || obj.equals("view_once", ignoreCase = true)
            if (obj is Enum<*>) return obj.name.equals("ONCE", ignoreCase = true) || obj.name.contains("VIEW_ONCE", ignoreCase = true)
            val clsName = obj.javaClass.name
            if (clsName.startsWith("android.") || clsName.startsWith("java.")) return false
            var cls: Class<*>? = obj.javaClass
            var count = 0
            while (cls != null && cls != Any::class.java && count < 18) {
                cls.declaredFields.forEach { f ->
                    if (count++ >= 18 || f.type.isPrimitive || Modifier.isStatic(f.modifiers)) return@forEach
                    val v = runCatching { f.isAccessible = true; f.get(obj) }.getOrNull()
                    if (scan(v, depth + 1)) return true
                }
                cls = cls.superclass
            }
            return false
        }
        return args.any { scan(it, 0) }
    }

    private fun decorateViewOnceContainer(view: View) {
        runCatching {
            val border = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 24f
                setColor(Color.TRANSPARENT)
                setStroke(4, Color.parseColor("#FFFF453A"))
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                view.foreground = border
            }
            if (view is FrameLayout && view.findViewWithTag<View>("hush_view_once_badge") == null) {
                val badge = TextView(view.context).apply {
                    tag = "hush_view_once_badge"
                    text = "1x"
                    textSize = 11f
                    setTextColor(Color.WHITE)
                    setPadding(12, 4, 12, 4)
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = 16f
                        setColor(Color.parseColor("#CCFF3B30"))
                    }
                    layoutParams = FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply {
                        setMargins(10, 10, 10, 10)
                    }
                }
                view.addView(badge)
            }
        }
    }

    // -------------------------------------------------------------------------
    // 17. Strip Photo EXIF GPS Location (KeepPhotoLocationsPatch)
    // -------------------------------------------------------------------------
    private fun installMediaStoreAndExifRuntimeHooks() {
        // Real IG v457 anchor 1: MediaStore.setRequireOriginal(Uri) -> return original Uri unredacted-free!
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                val m = MediaStore::class.java.getDeclaredMethod("setRequireOriginal", Uri::class.java)
                val sig = "MediaStore.setRequireOriginal:hush_exif"
                if (hookedSignatures.add(sig)) {
                    XposedBridge.hookMethod(
                        m,
                        object : XC_MethodHook() {
                            override fun beforeHookedMethod(param: MethodHookParam<*>) {
                                if (!state.hushStripPhotoExifLocation) return
                                val uri = param.args?.firstOrNull() as? Uri ?: return
                                param.result = uri
                            }
                        }
                    )
                }
            }
        }

        // Defense-in-depth: strip GPS tags when ExifInterface opens cached upload photos
        runCatching {
            val sig = "ExifInterface.<init>:hush_exif"
            if (!hookedSignatures.add(sig)) return
            XposedBridge.hookAllConstructors(
                ExifInterface::class.java,
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam<*>) {
                        if (!state.hushStripPhotoExifLocation) return
                        val exif = param.thisObject as? ExifInterface ?: return
                        val fileArg = param.args?.firstOrNull()
                        val path = when (fileArg) {
                            is String -> fileArg
                            is File -> fileArg.absolutePath
                            else -> null
                        } ?: return
                        if (!path.contains("/cache/") && !path.contains("temp")) return
                        runCatching {
                            val gpsTags = listOf(
                                ExifInterface.TAG_GPS_LATITUDE,
                                ExifInterface.TAG_GPS_LATITUDE_REF,
                                ExifInterface.TAG_GPS_LONGITUDE,
                                ExifInterface.TAG_GPS_LONGITUDE_REF,
                                ExifInterface.TAG_GPS_ALTITUDE,
                                ExifInterface.TAG_GPS_ALTITUDE_REF,
                                ExifInterface.TAG_GPS_TIMESTAMP,
                                ExifInterface.TAG_GPS_DATESTAMP,
                                ExifInterface.TAG_GPS_PROCESSING_METHOD
                            )
                            var modified = false
                            gpsTags.forEach { tag ->
                                if (exif.getAttribute(tag) != null) {
                                    exif.setAttribute(tag, null)
                                    modified = true
                                }
                            }
                            if (modified) exif.saveAttributes()
                        }
                    }
                }
            )
        }
    }

    private fun installStripExifDexHooks(dexBridge: InstagramDexKitBridge, classLoader: ClassLoader) {
        runCatching {
            var hooked = 0
            // Real IG v457 anchors 2 & 3: double[] extractors loading "Could not extract media location." & "GPSLatitude"
            val locExtractors = (
                dexBridge.findMethodsUsingStrings("Could not extract media location.")
                    .filter { it.returnType == DoubleArray::class.java || it.parameterTypes.any { p -> p == ContentResolver::class.java } } +
                    dexBridge.findMethodsUsingStrings("GPSLatitude")
                        .filter { it.returnType == DoubleArray::class.java }
                ).distinctBy { "${it.declaringClass.name}.${it.name}:${it.parameterTypes.size}" }

            locExtractors.take(8).forEach { method ->
                val sig = "${method.declaringClass.name}.${method.name}:${method.parameterTypes.size}:hush_strip_gps"
                if (!hookedSignatures.add(sig)) return@forEach
                method.isAccessible = true
                XposedBridge.hookMethod(
                    method,
                    object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam<*>) {
                            if (!state.hushStripPhotoExifLocation) return
                            if (method.returnType == DoubleArray::class.java) {
                                param.result = null
                            }
                        }
                    }
                )
                hooked++
            }
            log("Installed HushGram Strip Photo EXIF Location hooks count=$hooked")
        }.onFailure { log("Strip EXIF dex hook failed: ${it.message}") }
    }

    // -------------------------------------------------------------------------
    // 18. Auto-Clear Heavy Media Cache (MediaCachePatch)
    // -------------------------------------------------------------------------
    private fun installMediaCacheDexHooks(dexBridge: InstagramDexKitBridge, classLoader: ClassLoader) {
        runCatching {
            var hooked = 0
            // Real IG v457 anchor: ExoPlayer cache directory factory loading "/ExoPlayerCacheDir/videocache"
            val cacheMethods = dexBridge.findMethodsUsingStrings("/ExoPlayerCacheDir/videocache")
                .filter { it.returnType == File::class.java }
            cacheMethods.take(4).forEach { method ->
                val sig = "${method.declaringClass.name}.${method.name}:${method.parameterTypes.size}:hush_media_cache"
                if (!hookedSignatures.add(sig)) return@forEach
                method.isAccessible = true
                XposedBridge.hookMethod(
                    method,
                    object : XC_MethodHook() {
                        override fun afterHookedMethod(param: MethodHookParam<*>) {
                            if (!state.hushClearMediaCache) return
                            val dir = param.result as? File ?: return
                            if (dir.exists() && dir.isDirectory) {
                                pruneCacheDirIfLarge(dir, maxBytes = 64L * 1024L * 1024L)
                            }
                        }
                    }
                )
                hooked++
            }
            log("Installed HushGram Media Cache hooks count=$hooked")
        }.onFailure { log("Media Cache dex hook failed: ${it.message}") }
    }

    private fun pruneCacheDirIfLarge(dir: File, maxBytes: Long) {
        Thread {
            runCatching {
                val files = dir.walkTopDown().filter { it.isFile }.toList()
                var total = files.sumOf { it.length() }
                if (total <= maxBytes) return@runCatching
                val sorted = files.sortedBy { it.lastModified() }
                var removed = 0
                for (f in sorted) {
                    if (total <= maxBytes / 2) break
                    val len = f.length()
                    if (runCatching { f.delete() }.getOrDefault(false)) {
                        total -= len
                        removed++
                    }
                }
                if (removed > 0) log("Pruned ExoPlayer cache dir=${dir.name} removedFiles=$removed")
            }
        }.apply {
            name = "PurrfectHushExoPrune"
            isDaemon = true
            start()
        }
    }

    private fun trimHeavyMediaCacheAsync(context: Context) {
        Thread {
            runCatching {
                val maxAgeMs = 12L * 60L * 60L * 1000L
                val now = System.currentTimeMillis()
                val dirs = listOfNotNull(context.cacheDir, context.externalCacheDir)
                var removedBytes = 0L
                var removedFiles = 0
                dirs.forEach { root ->
                    root.walkBottomUp().forEach { file ->
                        if (file.isFile && (file.length() > 6L * 1024L * 1024L || now - file.lastModified() > maxAgeMs)) {
                            val pathLower = file.absolutePath.lowercase(Locale.US)
                            val name = file.name.lowercase(Locale.US)
                            if (pathLower.contains("exoplayercachedir") ||
                                name.endsWith(".mp4") || name.endsWith(".exo") || name.endsWith(".cnt") ||
                                name.endsWith(".jpg") || name.endsWith(".webp") || name.contains("video")
                            ) {
                                val len = file.length()
                                if (runCatching { file.delete() }.getOrDefault(false)) {
                                    removedBytes += len
                                    removedFiles++
                                }
                            }
                        }
                    }
                }
                if (removedFiles > 0) {
                    log("Trimmed Instagram media cache files=$removedFiles bytes=$removedBytes")
                }
            }
        }.apply {
            name = "PurrfectHushCacheTrim"
            isDaemon = true
            start()
        }
    }

    // -------------------------------------------------------------------------
    // Runtime UI / Activity / View Hooks (complements DexKit hooks cleanly)
    // -------------------------------------------------------------------------
    private fun installActivityAndViewHooks(appContext: Context) {
        XposedBridge.hookAllMethods(
            Activity::class.java,
            "onResume",
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam<*>) {
                    val activity = param.thisObject as? Activity ?: return
                    foregroundActivityRef = WeakReference(activity)
                    if (state.hushPureBlackAmoled) {
                        applyPureBlackAmoledToWindow(activity)
                    }
                }
            }
        )

        XposedBridge.hookAllMethods(
            View::class.java,
            "onAttachedToWindow",
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam<*>) {
                    val view = param.thisObject as? View ?: return
                    inspectAttachedView(appContext, view)
                }
            }
        )

        XposedBridge.hookAllMethods(
            TextView::class.java,
            "setText",
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam<*>) {
                    val tv = param.thisObject as? TextView ?: return
                    val text = tv.text?.toString()?.trim().orEmpty()
                    if (text.isEmpty()) return
                    val s = state
                    if (s.hushHideMetaAi && looksLikeMetaAiSurfaceText(text)) {
                        hideViewSafely(tv)
                        return
                    }
                    if (s.hushMarkViewOnceMedia && looksLikeViewOnceLabel(text)) {
                        highlightViewOnceBadge(tv)
                    }
                    if (s.hushChatPreview) {
                        captureInboxSnippetIfPossible(tv, text)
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
                    if (view.getTag(0x70554851) == java.lang.Boolean.TRUE) {
                        view.setTag(0x70554851, null)
                        return
                    }
                    val s = state
                    val desc = (view.contentDescription?.toString() ?: (view as? TextView)?.text?.toString()).orEmpty()
                    val resName = viewResourceEntryName(view)

                    if (s.hushChatLock && isDirectInboxEntryView(desc, resName)) {
                        if (!isInboxUnlockedRecently() && shouldGateWithKeyguard(view.context)) {
                            param.result = true
                            promptDeviceCredentialGate(
                                context = view.context,
                                onUnlocked = {
                                    lastInboxUnlockElapsed = SystemClock.elapsedRealtime()
                                    replayClick(view)
                                }
                            )
                            return
                        }
                    }

                    if (s.hushCallBlocker && isCallActionView(desc, resName)) {
                        Toast.makeText(view.context, "Call blocked by HushGram Call Blocker", Toast.LENGTH_SHORT).show()
                        param.result = true
                        return
                    }
                }
            }
        )
    }

    private fun installMediaPlayerVoiceCaptureHook() {
        runCatching {
            XposedBridge.hookAllMethods(
                MediaPlayer::class.java,
                "setDataSource",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam<*>) {
                        val firstString = param.args?.firstOrNull { it is String } as? String
                            ?: (param.args?.firstOrNull { it is Uri } as? Uri)?.toString()
                            ?: return
                        if ((firstString.startsWith("http://") || firstString.startsWith("https://")) &&
                            (firstString.contains("audio", true) || firstString.contains(".m4a", true) ||
                                firstString.contains("voice", true) || firstString.contains(".mp4", true))
                        ) {
                            lastObservedVoiceUrl = firstString
                        }
                    }
                }
            )
        }
    }

    private fun inspectAttachedView(appContext: Context, view: View) {
        val s = state
        if (s.hushPureBlackAmoled) {
            applyPureBlackToView(view)
        }
        val desc = view.contentDescription?.toString().orEmpty()
        val resName = viewResourceEntryName(view)

        if (s.hushHideMetaAi && (looksLikeMetaAiResource(resName) || looksLikeMetaAiSurfaceText(desc))) {
            hideViewSafely(view)
            return
        }
        if (s.hushVoiceDownload && isVoiceMessageView(resName, desc)) {
            attachVoiceDownloadLongPressHelper(appContext, view)
        }
        if (s.hushCommentMediaSave && isCommentMediaView(resName, desc, view)) {
            attachCommentMediaSaveHelper(appContext, view)
        }
    }

    private fun applyPureBlackAmoledToWindow(activity: Activity) {
        runCatching {
            activity.window?.let { win ->
                win.setBackgroundDrawable(ColorDrawable(Color.BLACK))
                @Suppress("DEPRECATION")
                win.statusBarColor = Color.BLACK
                @Suppress("DEPRECATION")
                win.navigationBarColor = Color.BLACK
                win.decorView.setBackgroundColor(Color.BLACK)
            }
        }
    }

    private fun applyPureBlackToView(view: View) {
        runCatching {
            val bg = view.background
            if (bg is ColorDrawable && isDarkSurfaceColor(bg.color)) {
                view.setBackgroundColor(Color.BLACK)
            }
        }
    }

    private fun looksLikeMetaAiResource(resName: String): Boolean {
        val lower = resName.lowercase(Locale.US)
        return lower.contains("meta_ai") ||
            lower.contains("ai_agent") ||
            lower.contains("write_with_ai") ||
            lower.contains("imagine_me") ||
            lower.contains("ai_search") ||
            lower.contains("restyle") ||
            lower.contains("ai_summary") ||
            lower.contains("hatch_inbox") ||
            lower.contains("muse_banner")
    }

    private fun looksLikeMetaAiSurfaceText(text: String): Boolean {
        val lower = text.trim().lowercase(Locale.US)
        if (lower.isEmpty() || lower.length > 76) return false
        return lower == "ask meta ai" ||
            lower == "ask meta ai or search" ||
            lower == "meta ai" ||
            lower == "ask a follow-up…" ||
            lower == "ask a follow-up..." ||
            lower == "meet muse, your personal ai agent" ||
            lower.startsWith("ask meta ai ") ||
            lower.startsWith("summarize with meta ai") ||
            lower == "write with ai"
    }

    private fun looksLikeViewOnceLabel(text: String): Boolean {
        val lower = text.lowercase(Locale.US)
        return lower == "view once" ||
            lower.contains("view once photo") ||
            lower.contains("view once video")
    }

    private fun highlightViewOnceBadge(textView: TextView) {
        runCatching {
            val badge = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 18f
                setColor(Color.parseColor("#33FF3B30"))
                setStroke(2, Color.parseColor("#FFFF453A"))
            }
            textView.background = badge
            textView.setPadding(16, 6, 16, 6)
            if (!textView.text.toString().contains("[1x]")) {
                textView.text = "[1x] ${textView.text}"
            }
        }
    }

    private fun isDirectInboxEntryView(desc: String, resName: String): Boolean {
        val d = desc.lowercase(Locale.US)
        val r = resName.lowercase(Locale.US)
        return r.contains("action_bar_inbox_button") ||
            r.contains("direct_tab") ||
            d == "messenger" ||
            d == "direct" ||
            d.startsWith("messages")
    }

    private fun isInboxUnlockedRecently(): Boolean {
        val elapsed = SystemClock.elapsedRealtime() - lastInboxUnlockElapsed
        return lastInboxUnlockElapsed > 0L && elapsed < 5 * 60 * 1000L
    }

    private fun shouldGateWithKeyguard(context: Context): Boolean {
        val km = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager ?: return false
        return km.isKeyguardSecure
    }

    private fun promptDeviceCredentialGate(
        context: Context,
        onUnlocked: () -> Unit,
        onCancelled: (() -> Unit)? = null
    ) {
        val activity = findActivity(context)
        if (activity == null) {
            onUnlocked()
            return
        }
        val km = activity.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        if (km == null || !km.isKeyguardSecure) {
            onUnlocked()
            return
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val executor = activity.mainExecutor
                val promptBuilder = android.hardware.biometrics.BiometricPrompt.Builder(activity)
                    .setTitle("HushGram Chat Lock")
                    .setDescription("Authenticate to open Direct messages")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    promptBuilder.setAllowedAuthenticators(
                        android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_STRONG or
                            android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL
                    )
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    @Suppress("DEPRECATION")
                    promptBuilder.setDeviceCredentialAllowed(true)
                }
                val prompt = promptBuilder.build()
                prompt.authenticate(
                    android.os.CancellationSignal(),
                    executor,
                    object : android.hardware.biometrics.BiometricPrompt.AuthenticationCallback() {
                        override fun onAuthenticationSucceeded(result: android.hardware.biometrics.BiometricPrompt.AuthenticationResult?) {
                            mainHandler.post(onUnlocked)
                        }

                        override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                            onCancelled?.let { mainHandler.post(it) }
                        }
                    }
                )
                return
            }
            showFallbackPinConfirmDialog(activity, onUnlocked, onCancelled)
        }.onFailure {
            showFallbackPinConfirmDialog(activity, onUnlocked, onCancelled)
        }
    }

    private fun showFallbackPinConfirmDialog(activity: Activity, onUnlocked: () -> Unit, onCancelled: (() -> Unit)?) {
        AlertDialog.Builder(activity)
            .setTitle("HushGram Chat Lock")
            .setMessage("Unlock Direct Inbox?")
            .setPositiveButton("Unlock") { _, _ -> onUnlocked() }
            .setNegativeButton("Cancel") { _, _ -> onCancelled?.invoke() }
            .setOnCancelListener { onCancelled?.invoke() }
            .show()
    }

    private fun isCallActionView(desc: String, resName: String): Boolean {
        val d = desc.lowercase(Locale.US)
        val r = resName.lowercase(Locale.US)
        return r.contains("audio_call") ||
            r.contains("video_call") ||
            r.contains("rtc_call") ||
            d == "audio call" ||
            d == "video call" ||
            d.startsWith("audio call ") ||
            d.startsWith("video call ")
    }

    private fun replayClick(view: View) {
        view.setTag(0x70554851, java.lang.Boolean.TRUE)
        view.performClick()
    }

    private fun captureInboxSnippetIfPossible(tv: TextView, text: String) {
        val resName = viewResourceEntryName(tv).lowercase(Locale.US)
        when {
            resName.contains("row_inbox_username") || resName.contains("thread_title") -> {
                lastObservedThreadTitle = text
            }
            resName.contains("row_inbox_digest") || resName.contains("thread_snippet") -> {
                val title = lastObservedThreadTitle ?: return
                val list = cachedThreads.getOrPut(title) { Collections.synchronizedList(ArrayList()) }
                if (!list.contains(text)) {
                    list.add(text)
                    if (list.size > 15) list.removeAt(0)
                }
            }
        }
    }

    fun showChatPreviewDialog(context: Context, titleHint: String? = null, extraMessages: List<String> = emptyList()) {
        val activity = findActivity(context) ?: foregroundActivityRef?.get() ?: return
        val threadTitle = titleHint?.takeIf { it.isNotBlank() } ?: lastObservedThreadTitle ?: "Chat Preview"
        val messages = LinkedHashSet<String>()
        cachedThreads[threadTitle]?.let { messages.addAll(it) }
        messages.addAll(extraMessages.filter { it.isNotBlank() })

        val layout = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 32, 48, 24)
        }
        val body = TextView(activity).apply {
            text = if (messages.isEmpty()) {
                "Unread preview ready (no Seen receipt sent)."
            } else {
                messages.joinToString("\n\n• ", prefix = "• ")
            }
            textSize = 15f
            setTextIsSelectable(true)
        }
        val scroll = ScrollView(activity).apply { addView(body) }
        layout.addView(scroll)

        AlertDialog.Builder(activity)
            .setTitle("Preview: $threadTitle")
            .setView(layout)
            .setPositiveButton("Copy") { _, _ ->
                val cm = activity.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                cm?.setPrimaryClip(ClipData.newPlainText("Chat Preview", body.text))
                Toast.makeText(activity, "Copied preview", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun isVoiceMessageView(resName: String, desc: String): Boolean {
        val r = resName.lowercase(Locale.US)
        val d = desc.lowercase(Locale.US)
        return r.contains("voice_message") || r.contains("direct_voice") || d.contains("voice message")
    }

    private fun attachVoiceDownloadLongPressHelper(appContext: Context, view: View) {
        if (decoratedViews.put(view, true) != null) return
        view.setOnLongClickListener { v ->
            val url = findHttpUrlInViewContext(v) ?: lastObservedVoiceUrl
            if (!url.isNullOrBlank()) {
                enqueueMediaDownload(appContext, url, "hush_voice_${System.currentTimeMillis()}.m4a", "Downloading DM voice message...")
                true
            } else {
                Toast.makeText(v.context, "Tap play on the voice message once, then long-press to download", Toast.LENGTH_SHORT).show()
                false
            }
        }
    }

    private fun isCommentMediaView(resName: String, desc: String, view: View): Boolean {
        if (view !is ImageView) return false
        val r = resName.lowercase(Locale.US)
        val d = desc.lowercase(Locale.US)
        return r.contains("comment_image") ||
            r.contains("comment_gif") ||
            r.contains("comment_media") ||
            (d.contains("gif") && r.contains("comment"))
    }

    private fun attachCommentMediaSaveHelper(appContext: Context, view: View) {
        if (decoratedViews.put(view, true) != null) return
        view.setOnLongClickListener { v ->
            val url = findHttpUrlInViewContext(v)
            if (!url.isNullOrBlank()) {
                val ext = if (url.contains(".gif", ignoreCase = true)) "gif" else "jpg"
                enqueueMediaDownload(appContext, url, "hush_comment_${System.currentTimeMillis()}.$ext", "Downloading comment media...")
                true
            } else {
                false
            }
        }
    }

    private fun enqueueMediaDownload(context: Context, url: String, fileName: String, toastMessage: String) {
        runCatching {
            val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager ?: return
            val request = DownloadManager.Request(Uri.parse(url))
                .setTitle(fileName)
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "Hollowify/$fileName")
            dm.enqueue(request)
            mainHandler.post {
                Toast.makeText(context, toastMessage, Toast.LENGTH_SHORT).show()
            }
        }.onFailure {
            log("Failed to enqueue HushGram download url=$url err=${it.message}")
        }
    }

    // -------------------------------------------------------------------------
    // Generic Reflection & Object-Graph Utilities
    // -------------------------------------------------------------------------
    private fun isCdnMediaUrl(url: String): Boolean {
        if (!url.startsWith("https://") && !url.startsWith("http://")) return false
        val lower = url.lowercase(Locale.US)
        return lower.contains("cdninstagram.com") ||
            lower.contains("fbcdn.net") ||
            lower.contains("giphy.com") ||
            lower.contains(".mp4") ||
            lower.contains(".m4a") ||
            lower.contains(".jpg") ||
            lower.contains(".webp") ||
            lower.contains(".gif")
    }

    private fun findHttpUrlInObjectGraph(root: Any?): String? {
        root ?: return null
        val visited = Collections.newSetFromMap(IdentityHashMap<Any, Boolean>())
        fun scan(obj: Any?, depth: Int): String? {
            if (obj == null || depth > 4 || !visited.add(obj)) return null
            if (obj is String && isCdnMediaUrl(obj)) return obj
            if (obj is Uri) {
                val s = obj.toString()
                if (isCdnMediaUrl(s)) return s
            }
            if (obj is Array<*>) {
                obj.forEach { scan(it, depth + 1)?.let { u -> return u } }
                return null
            }
            if (obj is Iterable<*>) {
                obj.take(12).forEach { scan(it, depth + 1)?.let { u -> return u } }
                return null
            }
            val clsName = obj.javaClass.name
            if (clsName.startsWith("android.") || clsName.startsWith("java.")) return null
            var cls: Class<*>? = obj.javaClass
            var count = 0
            while (cls != null && cls != Any::class.java && count < 32) {
                cls.declaredFields.forEach { f ->
                    if (count++ >= 32 || f.type.isPrimitive || Modifier.isStatic(f.modifiers)) return@forEach
                    runCatching { f.isAccessible = true; scan(f.get(obj), depth + 1) }.getOrNull()?.let { return it }
                }
                cls = cls.superclass
            }
            return null
        }
        return scan(root, 0)
    }

    private fun findHttpUrlInViewContext(view: View): String? {
        findHttpUrlInObjectGraph(view.tag)?.let { return it }
        var parent = view.parent
        var hops = 0
        while (parent is View && hops++ < 4) {
            findHttpUrlInObjectGraph(parent.tag)?.let { return it }
            parent = parent.parent
        }
        return null
    }

    private fun findFirstViewInArgs(thisObj: Any?, args: Array<Any?>?): View? {
        args?.forEach { if (it is View) return it }
        if (thisObj is View) return thisObj
        val all = ArrayList<Any>()
        args?.forEach { it?.let(all::add) }
        thisObj?.let(all::add)
        all.forEach { obj ->
            var cls: Class<*>? = obj.javaClass
            var count = 0
            while (cls != null && cls != Any::class.java && count < 18) {
                cls.declaredFields.forEach { f ->
                    if (count++ >= 18 || f.type.isPrimitive || Modifier.isStatic(f.modifiers)) return@forEach
                    if (View::class.java.isAssignableFrom(f.type)) {
                        runCatching { f.isAccessible = true; f.get(obj) as? View }.getOrNull()?.let { return it }
                    }
                }
                cls = cls.superclass
            }
        }
        return null
    }

    private fun extractUsernamesFromGraph(root: Any?): Set<String> {
        root ?: return emptySet()
        val out = LinkedHashSet<String>()
        val visited = Collections.newSetFromMap(IdentityHashMap<Any, Boolean>())
        fun scan(obj: Any?, depth: Int) {
            if (obj == null || depth > 3 || out.size >= 80 || !visited.add(obj)) return
            when (obj) {
                is Array<*> -> obj.take(40).forEach { scan(it, depth + 1) }
                is Iterable<*> -> obj.take(40).forEach { scan(it, depth + 1) }
                else -> {
                    readStringFieldOrGetter(obj, "getUsername", "username")?.let { u ->
                        if (u.length in 2..32 && !u.contains(' ')) out.add(u)
                    }
                    val name = obj.javaClass.name
                    if (name.startsWith("android.") || name.startsWith("java.")) return
                    var cls: Class<*>? = obj.javaClass
                    var count = 0
                    while (cls != null && cls != Any::class.java && count < 20) {
                        cls.declaredFields.forEach { f ->
                            if (count++ >= 20 || f.type.isPrimitive || Modifier.isStatic(f.modifiers)) return@forEach
                            runCatching { f.isAccessible = true; scan(f.get(obj), depth + 1) }
                        }
                        cls = cls.superclass
                    }
                }
            }
        }
        scan(root, 0)
        return out
    }

    private fun findStoryKeyFromGraph(thisObj: Any?, args: Array<Any?>?): String? {
        args?.forEach { arg ->
            if (arg is String && arg.length in 6..40 && arg.all { it.isDigit() || it == '_' }) return arg
        }
        return readStringFieldOrGetter(thisObj, "getId", "id", "mediaId")
    }

    private fun extractContextFromArgs(thisObj: Any?, args: Array<Any?>?): Context? {
        args?.forEach { arg -> if (arg is Context) return arg }
        if (thisObj is Context) return thisObj
        return foregroundActivityRef?.get()
    }

    private fun extractPreviewStringsFromGraph(thisObj: Any?, args: Array<Any?>?): List<String> {
        val out = LinkedHashSet<String>()
        val visited = Collections.newSetFromMap(IdentityHashMap<Any, Boolean>())
        fun scan(obj: Any?, depth: Int) {
            if (obj == null || depth > 3 || out.size >= 16 || !visited.add(obj)) return
            when (obj) {
                is String -> {
                    val trimmed = obj.trim()
                    if (trimmed.length in 2..220 &&
                        !trimmed.startsWith("http") &&
                        !trimmed.contains("_") &&
                        !trimmed.startsWith("com.")
                    ) {
                        out.add(trimmed)
                    }
                }
                is Iterable<*> -> obj.take(20).forEach { scan(it, depth + 1) }
                is Array<*> -> obj.take(20).forEach { scan(it, depth + 1) }
                else -> {
                    val name = obj.javaClass.name
                    if (name.startsWith("android.") || name.startsWith("java.")) return
                    var cls: Class<*>? = obj.javaClass
                    var count = 0
                    while (cls != null && cls != Any::class.java && count < 24) {
                        cls.declaredFields.forEach { f ->
                            if (count++ >= 24 || f.type.isPrimitive || Modifier.isStatic(f.modifiers)) return@forEach
                            runCatching { f.isAccessible = true; scan(f.get(obj), depth + 1) }
                        }
                        cls = cls.superclass
                    }
                }
            }
        }
        args?.forEach { scan(it, 0) }
        scan(thisObj, 0)
        return out.toList()
    }

    private fun readBooleanFieldOrGetter(target: Any, vararg names: String): Boolean? {
        val cls = target.javaClass
        names.forEach { name ->
            runCatching {
                val m = cls.methods.firstOrNull { it.name.equals(name, ignoreCase = true) && it.parameterTypes.isEmpty() }
                if (m != null) {
                    val res = m.invoke(target)
                    if (res is Boolean) return res
                }
            }
            var cur: Class<*>? = cls
            while (cur != null && cur != Any::class.java) {
                runCatching {
                    val f = cur.declaredFields.firstOrNull { it.name.equals(name, ignoreCase = true) }
                    if (f != null) {
                        f.isAccessible = true
                        val res = f.get(target)
                        if (res is Boolean) return res
                    }
                }
                cur = cur.superclass
            }
        }
        return null
    }

    private fun readStringFieldOrGetter(target: Any?, vararg names: String): String? {
        target ?: return null
        val cls = target.javaClass
        names.forEach { name ->
            runCatching {
                val m = cls.methods.firstOrNull { it.name.equals(name, ignoreCase = true) && it.parameterTypes.isEmpty() }
                if (m != null) {
                    val res = m.invoke(target) as? String
                    if (!res.isNullOrBlank()) return res
                }
            }
            var cur: Class<*>? = cls
            while (cur != null && cur != Any::class.java) {
                runCatching {
                    val f = cur.declaredFields.firstOrNull { it.name.equals(name, ignoreCase = true) }
                    if (f != null) {
                        f.isAccessible = true
                        val res = f.get(target) as? String
                        if (!res.isNullOrBlank()) return res
                    }
                }
                cur = cur.superclass
            }
        }
        return null
    }

    private fun hideViewSafely(view: View) {
        runCatching {
            view.visibility = View.GONE
            view.layoutParams?.let { lp ->
                lp.height = 0
                lp.width = 0
                view.layoutParams = lp
            }
        }
    }

    private fun viewResourceEntryName(view: View): String {
        val id = view.id
        if (id == View.NO_ID || id == 0) return ""
        return runCatching { view.resources.getResourceEntryName(id) }.getOrDefault("")
    }

    private fun findActivity(context: Context?): Activity? {
        var ctx = context
        while (ctx is android.content.ContextWrapper) {
            if (ctx is Activity) return ctx
            ctx = ctx.baseContext
        }
        return foregroundActivityRef?.get()
    }

    private fun log(message: String) {
        XposedBridge.log("[$TAG] $message")
    }
}
