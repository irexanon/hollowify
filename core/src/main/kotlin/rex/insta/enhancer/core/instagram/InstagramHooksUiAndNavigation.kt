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



internal fun InstagramHooks.installStoryMentionHook() {
    runSafe("Story mention hook") {
        val buttonMethod = (if (InstagramDexKitCache.isCacheValid()) {
            InstagramDexKitCache.loadMethod("MentionButton", appClassLoader)
        } else {
            null
        }) ?: dexBridge.findMethodsUsingStrings("[INTERNAL] Pause Playback")
            .firstOrNull { method ->
                method.returnType.isArray &&
                    CharSequence::class.java.isAssignableFrom(method.returnType.componentType)
            }?.also { InstagramDexKitCache.saveMethod("MentionButton", it) }
        buttonMethod?.let { method ->
            method.isAccessible = true
            val signature = "${method.declaringClass.name}.${method.name}:mentions-button"
            if (hookedDexMethods.add(signature)) {
                XposedBridge.hookMethod(
                    method,
                    object : XC_MethodHook() {
                        override fun afterHookedMethod(param: MethodHookParam<*>) {
                            if (!state.enableStoryMentions) return
                            val original = param.result as? Array<*> ?: return
                            if (original.any { it?.toString() == "View Mentions" }) return
                            param.result = original.map { it as? CharSequence ?: it.toString() }
                                .plus("View Mentions")
                                .toTypedArray<CharSequence>()
                        }
                    }
                )
            }
        }

        val clickMethod = (if (InstagramDexKitCache.isCacheValid()) {
            InstagramDexKitCache.loadMethod("MentionClick", appClassLoader)
        } else {
            null
        }) ?: dexBridge.findMethodsUsingStrings(
            "explore_viewer",
            "friendships/mute_friend_reel/%s/",
            "[INTERNAL] Pause Playback"
        ).firstOrNull { it.returnType == java.lang.Void.TYPE }?.also { InstagramDexKitCache.saveMethod("MentionClick", it) }
            ?: return@runSafe
        clickMethod.isAccessible = true
        val clickSignature = "${clickMethod.declaringClass.name}.${clickMethod.name}:mentions-click"
        if (!hookedDexMethods.add(clickSignature)) return@runSafe
        XposedBridge.hookMethod(
            clickMethod,
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam<*>) {
                    if (!state.enableStoryMentions) return
                    val tapped = param.args.firstOrNull { it is CharSequence }?.toString() ?: return
                    if (tapped != "View Mentions") return
                    param.result = null
                    val media = findMediaObject(param.thisObject) ?: param.args.firstNotNullOfOrNull { findMediaObject(it) }
                    val context = findContextInObjectGraph(param.thisObject)
                        ?: param.args.firstNotNullOfOrNull { findContextInObjectGraph(it) }
                        ?: currentActivity
                        ?: androidContext
                    resolveStoryMentionGetters()
                    showMentionsDialog(context, resolveStoryMentionsFromSources(media, param.thisObject, param.args))
                }
            }
        )
    }
}


internal fun InstagramHooks.resolveStoryMentionGetters() {
    if (storyMentionGetterCandidates.isNotEmpty()) return
    if (InstagramDexKitCache.isCacheValid()) {
        InstagramDexKitCache.loadMethods("MentionGetter", appClassLoader)
            ?.takeIf { it.isNotEmpty() }
            ?.let { cached ->
                storyMentionGetterCandidates.addAll(cached)
                storyMentionGetterMethod = cached.firstOrNull()
                logInfo("Loaded story mention getters from cache=${cached.size}")
                return
            }
        if (InstagramDexKitCache.loadString("MentionGetter_missing_v1") == "1") {
            logInfo("Story mention getter discovery skipped; cached missing")
            return
        }
    }
    dexBridge.findMethodsUsingStrings("Required value was null.")
        .filter { method ->
            method.declaringClass.name == "com.instagram.feed.media.MediaExtKt" &&
                method.returnType == java.util.List::class.java &&
                method.parameterTypes.size == 1
        }
        .forEach { method ->
            method.isAccessible = true
            if (storyMentionGetterCandidates.none { it.declaringClass.name == method.declaringClass.name && it.name == method.name && it.parameterTypes.contentEquals(method.parameterTypes) }) {
                storyMentionGetterCandidates += method
            }
        }
    storyMentionGetterMethod = storyMentionGetterCandidates.firstOrNull()
    if (storyMentionGetterCandidates.isNotEmpty()) {
        InstagramDexKitCache.saveMethods("MentionGetter", storyMentionGetterCandidates.toList())
        if (InstagramDexKitCache.isCacheValid()) InstagramDexKitCache.saveString("MentionGetter_missing_v1", "0")
    } else if (InstagramDexKitCache.isCacheValid()) {
        InstagramDexKitCache.saveString("MentionGetter_missing_v1", "1")
        logInfo("Story mention getter discovery found no candidates")
    }
}


internal fun InstagramHooks.resolveStoryMentions(media: Any?): List<String> {
    if (media == null) return emptyList()
    val candidates = synchronized(storyMentionGetterCandidates) { storyMentionGetterCandidates.toList() }
    if (candidates.isEmpty()) return emptyList()
    if (storyMentionGetterMethod == null || storyMentionGetterMethod == candidates.firstOrNull()) {
        candidates.forEach { candidate ->
            val probe = runCatching { candidate.invoke(null, media) as? List<*> }.getOrNull()
            val first = probe?.firstOrNull()
            if (first != null && first !is String) {
                storyMentionGetterMethod = candidate
                return@forEach
            }
        }
    }
    val result = runCatching { storyMentionGetterMethod?.invoke(null, media) as? List<*> }.getOrNull().orEmpty()
    return result.mapNotNull { item ->
        when (item) {
            null, is String -> null
            else -> usernameFromUserObject(item)
        }
    }.distinct()
}


internal fun InstagramHooks.resolveStoryMentionsFromSources(vararg roots: Any?): List<String> {
    val output = linkedSetOf<String>()
    var getterCount = 0
    var mediaCount = 0
    roots.forEach { root ->
        findStoryMentionMediaObject(root)?.let { media ->
            mediaCount++
            val mentions = resolveStoryMentions(media)
            getterCount += mentions.size
            output += mentions
        }
    }
    val resolved = output
        .mapNotNull { normalizeUsername(it).takeIf(String::isNotBlank) }
        .distinct()
    logInfo("Story mentions resolved total=${resolved.size} getter=$getterCount media=$mediaCount getters=${storyMentionGetterCandidates.size} result=${resolved.joinToString(limit = 6)}")
    return resolved
}


internal fun InstagramHooks.findStoryMentionMediaObject(root: Any?): Any? {
    val visited = Collections.newSetFromMap(IdentityHashMap<Any, Boolean>())
    fun scan(value: Any?, depth: Int): Any? {
        if (value == null || depth > 6 || !visited.add(value)) return null
        val className = value.javaClass.name
        if (className == "com.instagram.feed.media.Media") return value
        if (!className.startsWith("com.instagram.") &&
            !className.startsWith("com.facebook.") &&
            !className.startsWith("X.") &&
            !className.startsWith("p000X.")
        ) return null
        var cls: Class<*>? = value.javaClass
        while (cls != null && cls != Any::class.java) {
            cls.declaredFields.forEach { field ->
                if (Modifier.isStatic(field.modifiers) || field.type.isPrimitive || field.type.isArray) return@forEach
                runCatching {
                    field.isAccessible = true
                    val child = field.get(value) ?: return@runCatching null
                    if (child.javaClass.name == "com.instagram.feed.media.Media") return child
                    scan(child, depth + 1)
                }.getOrNull()?.let { return it }
            }
            cls = cls.superclass
        }
        return null
    }
    return scan(root, 0)
}


internal fun InstagramHooks.collectVisibleStoryOwnerCandidates(): Set<String> {
    val root = currentActivity?.window?.decorView ?: return emptySet()
    val output = linkedSetOf<String>()
    fun addFromText(raw: CharSequence?) {
        val text = raw?.toString()?.trim().orEmpty()
        if (text.isBlank()) return
        normalizeUsername(text).takeIf(String::isNotBlank)?.let {
            output += it
            return
        }
        val firstToken = text.split(Regex("\\s+")).firstOrNull().orEmpty()
        normalizeUsername(firstToken).takeIf(String::isNotBlank)?.let { output += it }
    }
    fun scan(view: View, depth: Int) {
        if (depth > 6 || output.size >= 4) return
        if (view is TextView) {
            addFromText(view.text)
            addFromText(view.contentDescription)
        }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) scan(view.getChildAt(i), depth + 1)
        }
    }
    scan(root, 0)
    return output
}


internal fun InstagramHooks.collectVisibleStoryMentionCandidates(): List<String> {
    val root = currentActivity?.window?.decorView ?: return emptyList()
    val output = linkedSetOf<String>()
    fun scan(view: View, depth: Int) {
        if (depth > 8 || output.size >= 12) return
        if (view is TextView) output += extractMentionUsernamesFromText(view.text?.toString(), visibleText = true)
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) scan(view.getChildAt(i), depth + 1)
        }
    }
    scan(root, 0)
    return output.toList()
}


internal fun InstagramHooks.collectStoryMentionCandidatesFromObject(root: Any?): List<String> {
    val output = linkedSetOf<String>()
    val traces = mutableListOf<String>()
    val visited = Collections.newSetFromMap(IdentityHashMap<Any, Boolean>())
    fun addCandidate(username: String?, source: String) {
        val clean = username?.let(::normalizeUsername).orEmpty()
        if (!isLikelyStoryMentionUsername(clean)) return
        if (output.add(clean) && traces.size < 10) {
            traces += "$clean<$source>"
        }
    }
    fun contextLooksLikeMention(text: String): Boolean {
        val lower = text.lowercase(Locale.US)
        return lower.contains("mention") ||
            lower.contains("tag") ||
            lower.contains("tappable") ||
            lower.contains("sticker") ||
            lower.contains("overlay") ||
            lower.contains("attribution") ||
            lower.contains("reelitem")
    }
    fun contextLooksLikeUser(text: String): Boolean {
        val lower = text.lowercase(Locale.US)
        return lower.contains("username") ||
            lower.contains("user_name") ||
            lower.endsWith(".user") ||
            lower.endsWith("user") ||
            lower.contains(".user.")
    }
    fun scan(value: Any?, depth: Int, hint: String) {
        if (value == null || depth > 8 || output.size >= 16) return
        if (value is String) {
            val mentionContext = contextLooksLikeMention(hint)
            val userContext = contextLooksLikeUser(hint)
            if (value.contains("@") || mentionContext || userContext) {
                extractMentionUsernamesFromText(value, visibleText = false, allowBare = mentionContext || userContext)
                    .forEach { addCandidate(it, "string:$hint") }
            }
            return
        }
        if (!visited.add(value) || !shouldInspectObject(value.javaClass)) return
        val className = value.javaClass.name
        val nextHint = if (hint.isBlank()) className else "$hint.${className.substringAfterLast('.')}"
        val mentionLikeObject = contextLooksLikeMention(nextHint)
        if (mentionLikeObject) addCandidate(usernameFromUserObject(value), "object:$nextHint")
        if (value is Iterable<*>) {
            value.take(40).forEach { scan(it, depth + 1, nextHint) }
            return
        }
        if (value is Map<*, *>) {
            value.entries.take(40).forEach { entry ->
                scan(entry.key, depth + 1, "$nextHint.key")
                scan(entry.value, depth + 1, "$nextHint.value")
            }
            return
        }
        if (value.javaClass.isArray) {
            val count = java.lang.reflect.Array.getLength(value).coerceAtMost(40)
            for (i in 0 until count) scan(java.lang.reflect.Array.get(value, i), depth + 1, nextHint)
            return
        }
        var cls: Class<*>? = value.javaClass
        var fields = 0
        while (cls != null && cls != Any::class.java && fields < 140) {
            cls.declaredFields.forEach { field ->
                if (fields++ >= 140 || Modifier.isStatic(field.modifiers) || field.type.isPrimitive) return@forEach
                runCatching {
                    field.isAccessible = true
                    scan(field.get(value), depth + 1, "$nextHint.${field.name}")
                }
            }
            cls = cls.superclass
        }
    }
    scan(root, 0, "")
    if (traces.isNotEmpty()) logInfo("Story mention candidates ${traces.joinToString(limit = 10)}")
    return output.toList()
}


internal fun InstagramHooks.extractMentionUsernamesFromText(raw: String?, visibleText: Boolean): List<String> {
    return extractMentionUsernamesFromText(raw, visibleText, allowBare = false)
}


internal fun InstagramHooks.extractMentionUsernamesFromText(raw: String?, visibleText: Boolean, allowBare: Boolean): List<String> {
    val text = raw?.trim().orEmpty()
    if (text.length !in 2..300) return emptyList()
    val mentionLike = text.contains("@") ||
        text.contains(" and ", ignoreCase = true) ||
        text.contains("\n") ||
        text.contains(",")
    if (!mentionLike && !allowBare) return emptyList()
    val output = linkedSetOf<String>()
    Regex("@?([A-Za-z0-9._]{2,30})").findAll(text).forEach { match ->
        val token = normalizeUsername(match.groupValues[1])
        if (token.isBlank()) return@forEach
        val lower = token.lowercase(Locale.US)
        if (!isLikelyStoryMentionUsername(token)) return@forEach
        if (lower in setOf("and", "with", "from", "watch", "full", "reel", "story", "mention", "mentions", "profile", "username")) return@forEach
        if (visibleText && !match.value.startsWith("@") && !token.contains('_') && !token.contains('.')) return@forEach
        if (!allowBare && !mentionLike) return@forEach
        output += token
    }
    return output.toList()
}


internal fun InstagramHooks.isLikelyStoryMentionUsername(username: String): Boolean {
    val clean = normalizeUsername(username)
    if (clean.isBlank()) return false
    if (clean.length < 3) return false
    val lower = clean.lowercase(Locale.US).trim('\u200e', '\u200f', ' ')
    if (lower in setOf(
            "en", "in", "us", "uk", "ig", "id", "ar", "de", "es", "fr", "hi", "pt", "ru", "tr",
            "true", "false", "null", "none", "http", "https", "com", "www"
        )
    ) return false
    return true
}


internal fun InstagramHooks.usernameFromUserObject(user: Any): String? {
    listOf("getUsername", "getUserName", "Aso", "BKR").forEach { methodName ->
        runCatching {
            val method = user.javaClass.methods.firstOrNull { it.name == methodName && it.parameterTypes.isEmpty() && it.returnType == String::class.java }
            method?.invoke(user) as? String
        }.getOrNull()?.takeIf { isValidInstagramUsername(it) }?.let { return it }
    }
    user.javaClass.declaredMethods.forEach { method ->
        if (method.parameterTypes.isNotEmpty() || method.returnType != String::class.java) return@forEach
        runCatching {
            method.isAccessible = true
            method.invoke(user) as? String
        }.getOrNull()?.takeIf { isValidInstagramUsername(it) }?.let {
            userUsernameGetter = method
            InstagramDexKitCache.saveMethod("UsernameGetter", method)
            return it
        }
    }
    user.javaClass.declaredFields.forEach { field ->
        if (field.type != String::class.java) return@forEach
        val name = field.name.lowercase(Locale.US)
        if (!name.contains("username") && name !in setOf("bkr", "aso", "a0b", "a0c")) return@forEach
        runCatching {
            field.isAccessible = true
            field.get(user) as? String
        }.getOrNull()?.takeIf { isValidInstagramUsername(it) }?.let { return it }
    }
    return null
}


internal fun InstagramHooks.isValidInstagramUsername(value: String?): Boolean {
    val text = value.orEmpty()
    return text.matches(Regex("^[a-z0-9._]{2,30}$"))
}


internal fun InstagramHooks.showMentionsDialog(context: Context, usernames: List<String>) {
    mainHandler.post {
        val dialogContext = findActivity(context) ?: currentActivity
        if (dialogContext == null || dialogContext.isFinishing) {
            Toast.makeText(context, if (usernames.isEmpty()) "No mentions found" else usernames.joinToString(", ") { "@$it" }, Toast.LENGTH_SHORT).show()
            return@post
        }
        showStoryMentionsBottomSheet(dialogContext, usernames)
    }
}


internal fun InstagramHooks.showStoryMentionsBottomSheet(context: Activity, usernames: List<String>) {
    val density = context.resources.displayMetrics.density
    val dark = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    val sheetBg = if (dark) Color.parseColor("#1C1C1E") else Color.parseColor("#F2F2F7")
    val cardBg = if (dark) Color.parseColor("#2C2C2E") else Color.WHITE
    val textPrimary = if (dark) Color.WHITE else Color.parseColor("#1C1C1E")
    val textSecondary = if (dark) Color.parseColor("#AEAEB2") else Color.parseColor("#6C6C70")
    val accentBg = Color.parseColor("#0A84FF")
    val secondaryBg = if (dark) Color.parseColor("#3A3A3C") else Color.parseColor("#E5E5EA")
    val handleColor = if (dark) Color.parseColor("#48484A") else Color.parseColor("#C7C7CC")
    val dialog = Dialog(context).apply { requestWindowFeature(Window.FEATURE_NO_TITLE) }
    val sheet = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = roundedDrawable(sheetBg, 20f)
        val horizontal = (20 * density).roundToInt()
        setPadding(horizontal, (12 * density).roundToInt(), horizontal, (28 * density).roundToInt())
    }
    sheet.addView(View(context).apply {
        background = roundedDrawable(handleColor, 2f)
        layoutParams = LinearLayout.LayoutParams((40 * density).roundToInt(), (4 * density).roundToInt()).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            bottomMargin = (16 * density).roundToInt()
        }
    })
    sheet.addView(TextView(context).apply {
        text = "Story Mentions"
        setTextColor(textPrimary)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
        typeface = Typeface.DEFAULT_BOLD
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = (4 * density).roundToInt()
        }
    })
    sheet.addView(TextView(context).apply {
        text = if (usernames.isEmpty()) "No mentions found in this story" else "${usernames.size} mention(s)"
        setTextColor(textSecondary)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = (14 * density).roundToInt()
        }
    })
    if (usernames.isNotEmpty()) {
        val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        usernames.forEach { username ->
            list.addView(makeStoryMentionRow(context, dialog, username, cardBg, secondaryBg, textPrimary, density))
        }
        sheet.addView(ScrollView(context).apply {
            addView(list)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        })
        sheet.addView(makeDownloadPillButton(context, "Copy all", accentBg, Color.WHITE, density).apply {
            setOnClickListener {
                dialog.dismiss()
                copyTextToClipboard(context, "Story mentions", usernames.joinToString("\n") { "@$it" }, "Mentions copied")
            }
        })
    }
    dialog.setContentView(sheet)
    dialog.window?.let { window ->
        window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        window.setGravity(Gravity.BOTTOM)
        window.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT)
        val attrs = window.attributes
        val margin = (12 * density).roundToInt()
        attrs.x = margin
        attrs.y = margin
        window.attributes = attrs
    }
    dialog.show()
}


internal fun InstagramHooks.makeStoryMentionRow(
    context: Context,
    dialog: Dialog,
    username: String,
    cardBg: Int,
    copyBg: Int,
    textColor: Int,
    density: Float
): View {
    return LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = roundedDrawable(cardBg, 12f)
        val pad = (12 * density).roundToInt()
        setPadding(pad, pad, pad, pad)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = (8 * density).roundToInt()
        }
        isClickable = true
        setOnClickListener {
            dialog.dismiss()
            openInstagramProfile(context, username)
        }
        addView(TextView(context).apply {
            text = "@$username"
            setTextColor(textColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        addView(Button(context).apply {
            text = "Copy"
            setAllCaps(false)
            setTextColor(textColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            background = roundedDrawable(copyBg, 10f)
            minHeight = 0
            minWidth = 0
            setPadding((14 * density).roundToInt(), (8 * density).roundToInt(), (14 * density).roundToInt(), (8 * density).roundToInt())
            setOnClickListener {
                copyTextToClipboard(context, "username", "@$username", "@$username copied")
            }
        })
    }
}


internal fun InstagramHooks.openInstagramProfile(context: Context, username: String) {
    val clean = normalizeUsername(username)
    if (clean.isBlank()) return
    val appIntent = Intent(Intent.ACTION_VIEW, Uri.parse("instagram://user?username=$clean")).apply {
        setPackage("com.instagram.android")
        putExtra(EXTRA_INTERNAL_PROFILE_OPEN, true)
        if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(appIntent) }
        .onFailure {
            val fallback = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.instagram.com/_u/$clean/")).apply {
                setPackage("com.instagram.android")
                putExtra(EXTRA_INTERNAL_PROFILE_OPEN, true)
                if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { context.startActivity(fallback) }
        }
}


internal fun InstagramHooks.showConfirmRefreshDialog(surface: String, onConfirm: () -> Unit, onCancel: () -> Unit) {
    mainHandler.post {
        val activity = currentActivity
        if (activity == null || activity.isFinishing) {
            onCancel()
            return@post
        }
        val surfaceLabel = if (surface == "feed") "Refresh feed" else "Refresh reels"
        AlertDialog.Builder(activity)
            .setTitle("Confirm refresh")
            .setMessage("Refresh ${if (surface == "feed") "feed" else "reels"}?")
            .setPositiveButton(surfaceLabel) { _, _ -> onConfirm() }
            .setNegativeButton(android.R.string.cancel) { _, _ -> onCancel() }
            .setOnCancelListener { onCancel() }
            .show()
    }
}


internal fun InstagramHooks.allowRefreshSurface(surface: String, windowMs: Long) {
    val until = System.currentTimeMillis() + windowMs.coerceAtLeast(1_000L)
    if (surface == "feed") allowFeedRefreshUntilMs = until else allowReelsRefreshUntilMs = until
}


internal fun InstagramHooks.isRefreshAllowed(surface: String): Boolean {
    val now = System.currentTimeMillis()
    return if (surface == "feed") now <= allowFeedRefreshUntilMs else now <= allowReelsRefreshUntilMs
}


internal fun InstagramHooks.isRefreshDialogPending(surface: String): Boolean {
    return if (surface == "feed") feedRefreshDialogPending else reelsRefreshDialogPending
}


internal fun InstagramHooks.setRefreshDialogPending(surface: String, pending: Boolean) {
    if (surface == "feed") feedRefreshDialogPending = pending else reelsRefreshDialogPending = pending
}


internal fun InstagramHooks.setRefreshing(refreshView: Any?, refreshing: Boolean) {
    runCatching {
        refreshView?.javaClass?.methods
            ?.firstOrNull { it.name == "setRefreshing" && it.parameterTypes.contentEquals(arrayOf(java.lang.Boolean.TYPE)) }
            ?.invoke(refreshView, refreshing)
    }
}


internal fun InstagramHooks.clearVisibleRefreshSpinners(activity: Activity?) {
    val root = activity?.window?.decorView ?: return
    fun visit(view: View, depth: Int) {
        if (depth > 10) return
        setRefreshing(view, false)
        if (view is ViewGroup) {
            val count = view.childCount.coerceAtMost(120)
            for (i in 0 until count) visit(view.getChildAt(i), depth + 1)
        }
    }
    visit(root, 0)
}


internal fun InstagramHooks.surfaceForRefreshView(view: View?): String? {
    val haystack = refreshHierarchySignal(view)
    if (haystack.contains("direct") || haystack.contains("inbox") || haystack.contains("message_list") ||
        haystack.contains("search") || haystack.contains("profile")
    ) {
        return null
    }
    if (haystack.contains("clips") || haystack.contains("reels") || haystack.contains("mixed_media")) return "reels"
    if (haystack.contains("feed") || haystack.contains("timeline") || haystack.contains("refresh")) return "feed"
    if (isRefreshSurfaceForeground("feed")) return "feed"
    if (isRefreshSurfaceForeground("reels")) return "reels"
    return null
}


internal fun InstagramHooks.currentForegroundOrLikelyRefreshSurface(): String? {
    if (isRefreshSurfaceForeground("feed")) return "feed"
    if (isRefreshSurfaceForeground("reels")) return "reels"
    return null
}


internal fun InstagramHooks.isRefreshSurfaceForeground(surface: String): Boolean {
    val activity = currentActivity ?: return false
    if (activity.isFinishing) return false
    if (surface == "feed") {
        val root = activity.window?.decorView
        if (hasVisibleIdContaining(root, "message_list", "direct_inbox", "direct_search", "clips_tab_view_pager")) {
            return false
        }
        return isAnySelected(activity, "feed_tab", "current_feed_tab") ||
            (isAnyVisible(activity, "feed_tab", "current_feed_tab") &&
                !isAnySelected(activity, "direct_tab", "search_tab", "clips_tab"))
    }
    return isAnySelected(activity, "clips_tab") ||
        (isAnyVisible(activity, "clips_tab") &&
            !isAnySelected(activity, "direct_tab", "search_tab", "feed_tab", "current_feed_tab"))
}


internal fun InstagramHooks.isClearlyBackgroundRefresh(surface: String): Boolean {
    val root = currentActivity?.window?.decorView ?: return false
    return if (surface == "feed") {
        hasVisibleIdContaining(
            root,
            "message_list",
            "direct_inbox",
            "direct_search",
            "clips_tab_view_pager",
            "profile_header",
            "search_tab_bar"
        )
    } else {
        hasVisibleIdContaining(
            root,
            "message_list",
            "direct_inbox",
            "direct_search",
            "feed_view",
            "feed_tab",
            "profile_header",
            "search_tab_bar"
        )
    }
}


internal fun InstagramHooks.refreshHierarchySignal(view: View?): String {
    val out = StringBuilder()
    var current = view
    repeat(10) {
        val node = current ?: return@repeat
        out.append(' ').append(resourceEntryName(node).orEmpty())
        out.append(' ').append(node.javaClass.name)
        current = node.parent as? View
    }
    return out.toString().lowercase(Locale.US)
}


internal fun InstagramHooks.hasVisibleIdContaining(view: View?, vararg needles: String): Boolean {
    if (view == null || view.visibility != View.VISIBLE) return false
    val id = resourceEntryName(view).orEmpty().lowercase(Locale.US)
    if (needles.any { id.contains(it) }) return true
    if (view is ViewGroup) {
        val count = view.childCount.coerceAtMost(120)
        for (i in 0 until count) {
            if (hasVisibleIdContaining(view.getChildAt(i), *needles)) return true
        }
    }
    return false
}


internal fun InstagramHooks.isAnySelected(activity: Activity, vararg ids: String): Boolean {
    return ids.any { idName ->
        val id = activity.resources.getIdentifier(idName, "id", activity.packageName)
        id != 0 && isSelectedLike(activity.findViewById(id), 0)
    }
}


internal fun InstagramHooks.isAnyVisible(activity: Activity, vararg ids: String): Boolean {
    return ids.any { idName ->
        val id = activity.resources.getIdentifier(idName, "id", activity.packageName)
        id != 0 && (activity.findViewById<View>(id)?.visibility == View.VISIBLE)
    }
}


internal fun InstagramHooks.isSelectedLike(view: View?, depth: Int): Boolean {
    if (view == null || view.visibility != View.VISIBLE || depth > 4) return false
    if (view.isSelected || view.isActivated || view.isPressed) return true
    val desc = view.contentDescription?.toString()?.lowercase(Locale.US).orEmpty()
    if (desc.contains("selected") || desc.contains("current")) return true
    if (view is ViewGroup) {
        val count = view.childCount.coerceAtMost(16)
        for (i in 0 until count) {
            if (isSelectedLike(view.getChildAt(i), depth + 1)) return true
        }
    }
    return false
}


internal fun InstagramHooks.refreshVisibleRoots(reason: String) {
    ensureRuntimeHooksForCurrentState("refresh:$reason")
    mainHandler.post {
        restoreKnownHiddenViewsIfNoHideRules()
        val roots = LinkedHashSet<View>()
        currentActivity?.window?.decorView?.rootView?.let { roots += it }
        synchronized(trackedRoots) { roots += trackedRoots.filter { it.isAttachedToWindow } }
        if (needsRefreshRootScan(state, reason)) {
            roots.forEach { root ->
                if (!root.isAttachedToWindow) return@forEach
                scanTree(root, "refresh:$reason", REFRESH_VIEW_SCAN_LIMIT)
            }
        }
        currentActivity?.let { activity ->
            wireInstagramEntryPoints(activity)
            applyGhostIndicator(activity)
            applyCaptureOverlay(activity)
            clickDefaultNavigationTab(activity)
        }
    }
}


internal fun InstagramHooks.refreshActivity(activity: Activity, reason: String) {
    val root = activity.window?.decorView ?: return
    if (needsRefreshRootScan(state, reason)) {
        root.post { scanTree(root, reason, REFRESH_VIEW_SCAN_LIMIT) }
    }
    root.post { wireInstagramEntryPoints(activity) }
    root.post { applyCaptureOverlay(activity) }
}


internal fun InstagramHooks.hasExplicitHiddenUiRules(current: InstagramFeatureState = state): Boolean {
    return hiddenUiRules(current).hasExplicit
}


internal fun InstagramHooks.hasBroadViewHideRule(current: InstagramFeatureState = state): Boolean {
    return current.isExtremeMode ||
        current.disableStories ||
        current.disableFeed ||
        current.disableExplore ||
        current.disableComments
}


internal fun InstagramHooks.hasAnyViewHideRule(current: InstagramFeatureState = state): Boolean {
    return hasExplicitHiddenUiRules(current) || hasBroadViewHideRule(current)
}


internal fun InstagramHooks.hiddenUiRules(current: InstagramFeatureState = state): HiddenUiRules {
    val cached = cachedHiddenUiRules
    if (cached.rawIds == current.hiddenUiElementIds &&
        cached.rawSelectors == current.hiddenUiElementSelectors
    ) {
        return cached
    }
    val next = HiddenUiRules(
        rawIds = current.hiddenUiElementIds,
        rawSelectors = current.hiddenUiElementSelectors,
        ids = current.hiddenUiElementIdSet,
        selectors = parseHiddenUiSelectors(current.hiddenUiElementSelectors)
    )
    hiddenUiLoggedKeys.clear()
    cachedHiddenUiRules = next
    return next
}


internal fun InstagramHooks.parseHiddenUiSelectors(raw: String): List<ParsedSelector> {
    if (raw.isBlank()) return emptyList()
    return raw.lineSequence()
        .map { it.trim() }
        .filter { it.startsWith("selector:v1|") }
        .mapNotNull(::parseAnchoredSelector)
        .distinct()
        .toList()
}


internal fun InstagramHooks.needsRefreshRootScan(current: InstagramFeatureState = state, reason: String): Boolean {
    if (needsRootScan(current)) return true
    if (hiddenUiRowAdjustments.isNotEmpty()) return true
    if (!hasExplicitHiddenUiRules(current)) return false
    return reason.startsWith("broadcast") ||
        reason.startsWith("async-load") ||
        reason.startsWith("settings-restore") ||
        reason.startsWith("local-settings") ||
        reason.startsWith("onResume") ||
        reason.startsWith("capture-ui")
}


internal fun InstagramHooks.hasAnyTextHideRule(current: InstagramFeatureState = state): Boolean {
    return current.disableComments ||
        current.disableStories
}


internal fun InstagramHooks.hasAnyTextViewWork(current: InstagramFeatureState = state): Boolean {
    return current.localInstagramPlus || hasBroadTextViewWork(current)
}


internal fun InstagramHooks.hasBroadTextViewWork(current: InstagramFeatureState = state): Boolean {
    return current.isAdBlockEnabled ||
        current.keepUnsentMessages ||
        current.enableCustomDateFormat ||
        current.enableHideChats ||
        current.enableCopyBio ||
        current.enableCopyComment ||
        hasAnyTextHideRule(current)
}


internal fun InstagramHooks.hasKnownHiddenUiState(view: View): Boolean {
    return hiddenUiOriginalStates.containsKey(view) ||
        hiddenUiCollapsedWrappers.containsKey(view) ||
        hiddenUiComposerAdjustments.containsKey(view) ||
        hiddenUiRowAdjustments.containsKey(view)
}


internal fun InstagramHooks.needsContinuousLayoutWork(view: View): Boolean {
    val current = state
    return hasAnyViewHideRule(current) ||
        hasKnownHiddenUiState(view) ||
        storyRingScaleFactor(current) != 1f
}


internal fun InstagramHooks.needsHiddenUiCallbackWork(view: View): Boolean {
    if (hasKnownHiddenUiState(view)) return true
    val current = state
    val rules = hiddenUiRules(current)
    if (rules.ids.isNotEmpty() && view.id != View.NO_ID && view.id != 0) return true
    if (rules.selectors.isNotEmpty() && view.javaClass.name in rules.selectorLeafClasses) return true
    return hasBroadViewHideRule(current)
}


internal fun InstagramHooks.shouldInstallHiddenUiCallbackHooks(current: InstagramFeatureState = state): Boolean {
    return hasAnyViewHideRule(current)
}


internal fun InstagramHooks.processView(view: View, reason: String) {
    val fromLayout = reason == "layout"
    val current = state
    if (!hasAnyProcessViewWork(current)) return
    val isStoryViewerSurface = isStoryViewerSurfaceFast(view)
    if (shouldDeferScrollSensitiveWork()) {
        if (applyExplicitHiddenUiFast(view, "deferred:$reason")) return
        noteScrollDeferredWork(view, "view", reason)
        return
    }
    if (fromLayout && shouldSkipRecentLayoutProcess(view)) return
    if (!fromLayout && shouldSkipRecentAttachedProcess(view)) return
    maybeAutoEnableInstagramSound(view, current)
    if (view is TextView && current.enableHighQualityStoryUpload) maybeRememberStoryComposerText(view)
    if (view is TextView && hasAnyTextViewWork(current)) {
        processTextViewFastOrBroad(view, current, view.text, view.contentDescription, isStoryViewerSurface)
    }
    if (!fromLayout && current.doNotSaveRecentSearches) clearVisibleRecentSearchRowIfNeeded(view)
    if (!fromLayout && !isStoryViewerSurface) processEntryPointCandidate(view)
    if (!fromLayout && !isStoryViewerSurface) maybeActivateDmTouchDispatchHooksFromView(view, current)
    if (current.isAdBlockEnabled && !isStoryViewerSurface && shouldCheckSponsoredContainerView(view)) hideSponsoredSurfaceIfNeeded(view)
    if (current.isGhostLive) hideLivePresenceIfNeeded(view)
    if (current.keepUnsentMessages &&
        !isStoryViewerSurface &&
        isKeepUnsentConversationSurfaceActive(view) &&
        shouldInspectKeepUnsentRowBinding(view) &&
        !(view is TextView && isKeepUnsentDirectTextMessageTextView(view)) &&
        isKeepUnsentMessageContentCandidate(view)
    ) {
        maybeBindKeepUnsentRowFromView(view, knownCandidate = true)
    }
    if (!fromLayout) {
        if (!isStoryViewerSurface) applyDirectGhostSeenControls(view)
        if (!isStoryViewerSurface && (current.enablePostDownload || current.enableReelDownload || current.enableReelThumbnailDownload)) {
            applyFeedPostDownloadControls(view, current)
        }
        if (!isStoryViewerSurface) applyDmAnyFileUploadButton(view)
        if (current.enableUploadInstantsFromGallery &&
            !isStoryViewerSurface &&
            isPotentialInstantUploadSurface(view) &&
            isInstantUploadSignalView(view)
        ) {
            applyInstantGalleryUploadButton(view)
            maybeScheduleInstantUploadButtonPass(view)
        }
        if (!isStoryViewerSurface) applyProfilePictureDownload(view)
    }
    if (!enforceHiddenUiState(view) && hasAnyViewHideRule(current) && shouldHideView(view)) hideView(view, reason)
    if (storyRingScaleFactor(current) != 1f && isStoryRingCandidateFast(view)) {
        applyStoryRingScale(view)
        if (looksLikeHomeStoryTrayContainerName(resourceEntryName(view)) ||
            looksLikeHomeStoryTrayContainerName(view.contentDescription?.toString())
        ) {
            applyStoryRingTreeSoon(view, 120L)
            applyStoryRingTreeSoon(view, 450L)
        }
    }
    if (!fromLayout && !isStoryViewerSurface && current.enableStoryTrayLongPressActions && isStoryTraySurface(view)) {
        view.isLongClickable = true
    }
    if (isNavigationCustomizationActive(current) && isLikelyNavigationCustomizationTarget(view)) {
        applyNavigationTabRules(view)
    }
    if (!fromLayout && !isStoryViewerSurface) scheduleScan(view, reason)
}


internal fun InstagramHooks.applyExplicitHiddenUiFast(view: View, reason: String): Boolean {
    val rules = hiddenUiRules()
    if (!rules.hasExplicit) return false
    if (shouldEnforceHiddenUiView(view, rules)) {
        hideView(view, reason)
        return true
    }
    return false
}


internal fun InstagramHooks.hasAnyProcessViewWork(current: InstagramFeatureState): Boolean {
    return current.isAdBlockEnabled ||
        current.isGhostLive ||
        current.isGhostSeen ||
        current.enableHighQualityStoryUpload ||
        current.keepUnsentMessages ||
        current.doNotSaveRecentSearches ||
        current.enableDmAnyFileUpload ||
        current.enableUploadInstantsFromGallery ||
        current.enableProfileDownload ||
        current.enableStoryTrayLongPressActions ||
        current.customizeStoryRingSize ||
        current.disableComments ||
        current.enableHideChats ||
        current.enableCopyBio ||
        current.enableCustomDateFormat ||
        current.enableNavigationTabCustomization ||
        current.enablePostDownload ||
        current.enableReelDownload ||
        current.enableReelThumbnailDownload ||
        hasHiddenNavigationTargets(current) ||
        hasAnyViewHideRule(current) ||
        hasBroadTextViewWork(current) ||
        current.isGhostTyping ||
        current.showFollowerToast
}


internal fun InstagramHooks.shouldSkipRecentLayoutProcess(view: View): Boolean {
    val now = System.currentTimeMillis()
    val last = processedLayoutViews[view] ?: 0L
    if (now - last < 1_000L) return true
    processedLayoutViews[view] = now
    return false
}


internal fun InstagramHooks.shouldSkipRecentAttachedProcess(view: View): Boolean {
    val now = System.currentTimeMillis()
    val last = processedAttachedViews[view] ?: 0L
    if (now - last < 300L) return true
    processedAttachedViews[view] = now
    return false
}


internal fun InstagramHooks.clearVisibleRecentSearchRowIfNeeded(view: View) {
    val description = view.contentDescription?.toString()?.lowercase(Locale.US) ?: return
    if (!description.startsWith("clear recent search")) return
    val name = resourceEntryName(view)?.lowercase(Locale.US).orEmpty()
    if (name.isNotEmpty() && name != "dismiss_button" && !name.contains("clear")) return
    if (!recentSearchClearButtons.add(view)) return
    hideRecentSearchRowBeforeFirstDraw(view)
    view.post {
        if (!state.doNotSaveRecentSearches || !view.isAttachedToWindow) return@post
        runCatching {
            view.performClick()
            logInfo("Cleared visible Instagram recent search row")
        }.onFailure { logError("Failed clearing visible Instagram recent search row", it) }
    }
}


internal fun InstagramHooks.hideRecentSearchRowBeforeFirstDraw(clearButton: View) {
    clearButton.alpha = 0f
    val row = recentSearchRowForClearButton(clearButton)
    row?.alpha = 0f
    row?.visibility = View.INVISIBLE
}


internal fun InstagramHooks.recentSearchRowForClearButton(clearButton: View): View? {
    var current = clearButton.parent as? View
    var depth = 0
    while (current != null && depth++ < 4) {
        val height = current.height.takeIf { it > 0 } ?: current.layoutParams?.height ?: 0
        val name = resourceEntryName(current)?.lowercase(Locale.US).orEmpty()
        if ((name.contains("row") || name.contains("search")) && height in dp(36)..dp(96) && containsRecentSearchText(current)) {
            return current
        }
        current = current.parent as? View
    }
    return null
}


internal fun InstagramHooks.containsRecentSearchText(view: View): Boolean {
    if (view is TextView) {
        val text = view.text?.toString()?.trim().orEmpty()
        val name = resourceEntryName(view)?.lowercase(Locale.US).orEmpty()
        if (text.isNotEmpty() && name != "title_text_view" && !text.equals("Suggestions", true)) return true
    }
    if (view !is ViewGroup) return false
    for (i in 0 until view.childCount) {
        if (containsRecentSearchText(view.getChildAt(i))) return true
    }
    return false
}


internal fun InstagramHooks.processTextViewFastOrBroad(
    textView: TextView,
    current: InstagramFeatureState,
    rawCandidate: CharSequence?,
    descriptionCandidate: CharSequence?,
    isStoryViewerSurface: Boolean = isStoryViewerSurfaceFast(textView)
) {
    if (!hasAnyTextViewWork(current)) return
    if (current.localInstagramPlus &&
        maybeHideLocalInstagramPlusStoryPeekUpsellTextFast(textView, rawCandidate, descriptionCandidate)
    ) {
        return
    }
    if (isStoryViewerSurface) {
        if (hasAnyTextHideRule(current)) {
            val raw = rawCandidate?.toString().orEmpty()
            val rawDescription = descriptionCandidate?.toString().orEmpty()
            if (shouldHideText(raw) || shouldHideText(rawDescription)) hideView(textView, "text")
        }
        return
    }
    if (hasBroadTextViewWork(current)) processTextView(textView)
}


internal fun InstagramHooks.isStoryViewerSurfaceFast(view: View?): Boolean {
    val start = view ?: return false
    val ownName = resourceEntryName(start).orEmpty()
    if (isStoryViewerResourceName(ownName)) {
        noteStoryViewerSurfaceSeen()
        return true
    }
    if (SystemClock.uptimeMillis() > storyViewerSurfaceActiveUntilMs) return false
    var current = start.parent as? View
    var depth = 0
    while (current != null && depth++ < 12) {
        val name = resourceEntryName(current).orEmpty()
        if (isStoryViewerResourceName(name)) {
            noteStoryViewerSurfaceSeen()
            return true
        }
        current = current.parent as? View
    }
    return false
}


internal fun InstagramHooks.noteStoryViewerSurfaceSeen() {
    val until = SystemClock.uptimeMillis() + 20_000L
    if (until > storyViewerSurfaceActiveUntilMs) storyViewerSurfaceActiveUntilMs = until
}


internal fun InstagramHooks.isStoryViewerResourceName(name: String): Boolean {
    if (name.isBlank()) return false
    val lower = name.lowercase(Locale.US)
    return lower.contains("reel_viewer") ||
        lower.contains("viewer_reel_item") ||
        lower == "reel_view_group" ||
        lower == "header_menu_button" ||
        lower == "reel_header_extras_container" ||
        lower.contains("story_viewer")
}


internal fun InstagramHooks.processTextView(textView: TextView) {
    val current = state
    if (!hasAnyTextViewWork(current)) return
    if (shouldDeferScrollSensitiveWork()) {
        noteScrollDeferredWork(textView, "text", "text")
        return
    }
    if (current.keepUnsentMessages) handleKeepUnsentDirectTextViewChanged(textView)
    val needsRawText = current.isAdBlockEnabled ||
        current.enableCustomDateFormat ||
        current.enableHideChats ||
        current.enableCopyBio ||
        current.enableCopyComment ||
        current.localInstagramPlus ||
        hasAnyTextHideRule(current)
    if (!needsRawText) return
    val raw = textView.text?.toString().orEmpty()
    val rawDescription = textView.contentDescription?.toString().orEmpty()
    if (current.localInstagramPlus && maybeHideLocalInstagramPlusStoryPeekUpsellText(textView, raw, rawDescription)) return
    val dateRaw = raw.ifBlank { textView.contentDescription?.toString().orEmpty() }
    if (current.enableCustomDateFormat && current.customDateFormatComments && isCommentDateSurfaceMarker(dateRaw)) {
        commentDateSurfaceActiveUntilMs = SystemClock.uptimeMillis() + 30_000L
    }
    if (current.enableCustomDateFormat && current.customDateFormatComments && !isCommentDateSurfaceContextActive() && isCommentDateSurfaceByView(textView)) {
        commentDateSurfaceActiveUntilMs = SystemClock.uptimeMillis() + 30_000L
    }
    val isAdDisclosure = isAdDisclosureText(raw) || isAdDisclosureText(rawDescription)
    if (current.isAdBlockEnabled && (isSponsoredText(raw) ||
            isSponsoredText(rawDescription) ||
            (isAdDisclosure && (hasFeedAdDisclosureContext(textView) || hasAdDisclosureNeighborContext(textView)))
        )
    ) {
        hideSponsoredContainer(textView)
    } else if (current.isAdBlockEnabled && shouldCheckSponsoredContainerView(textView)) {
        hideSponsoredSurfaceIfNeeded(textView)
    }
    if (current.enableCustomDateFormat) rewriteRelativeDate(textView, dateRaw)
    if (current.enableHideChats && maybeCollectOrHideChatRow(textView, raw)) return
    if (shouldHideText(raw)) hideView(textView, "text")
    if (current.enableCopyBio) {
        maybeRememberProfileBioCandidate(textView)
        maybeInjectProfileMenuCopyBio(textView)
        maybeInstallCopyBioLongPress(textView)
    }
    if ((current.enableCopyComment || current.enableCopyBio) && shouldMakeCopyable(textView, raw)) {
        textView.setTextIsSelectable(true)
    }
}


internal fun InstagramHooks.scheduleScan(view: View, reason: String) {
    if (!needsRootScan(state)) return
    val root = view.rootView ?: view
    val now = System.currentTimeMillis()
    val last = scannedRoots[root] ?: 0L
    if (now - last < 5_000L || !pendingRootScans.add(root)) return
    scannedRoots[root] = now
    mainHandler.post {
        try {
            scanTree(root, reason)
        } finally {
            pendingRootScans.remove(root)
        }
    }
}


internal fun InstagramHooks.needsRootScan(current: InstagramFeatureState = state): Boolean {
    return hasBroadViewHideRule(current) ||
        needsNavigationRootScan(current)
}


internal fun InstagramHooks.needsNavigationRootScan(current: InstagramFeatureState = state): Boolean {
    return false
}


internal fun InstagramHooks.scanTree(root: View, reason: String, visitLimit: Int = DEFAULT_VIEW_SCAN_LIMIT) {
    if (!root.isAttachedToWindow) return
    if (shouldDeferScrollSensitiveWork()) {
        noteScrollDeferredWork(root, "view", "scan:$reason")
        return
    }
    var visited = 0
    fun visit(view: View) {
        if (visited++ > visitLimit) return
        processViewWithoutScheduling(view, reason)
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) visit(view.getChildAt(i))
        }
    }
    visit(root)
}


internal fun InstagramHooks.processViewWithoutScheduling(view: View, reason: String) {
    val current = state
    if (!hasAnyViewWork(current)) return
    if (shouldDeferScrollSensitiveWork()) {
        if (applyExplicitHiddenUiFast(view, "scan-deferred:$reason")) return
        noteScrollDeferredWork(view, "view", reason)
        return
    }
    maybeAutoEnableInstagramSound(view, current)
    val isStoryViewerSurface = isStoryViewerSurfaceFast(view)
    if (view is TextView && hasAnyTextViewWork(current)) {
        processTextViewFastOrBroad(view, current, view.text, view.contentDescription, isStoryViewerSurface)
    }
    if (current.doNotSaveRecentSearches) clearVisibleRecentSearchRowIfNeeded(view)
    if (!isStoryViewerSurface) processEntryPointCandidate(view)
    if (!isStoryViewerSurface) maybeActivateDmTouchDispatchHooksFromView(view, current)
    if (current.isAdBlockEnabled && !isStoryViewerSurface && shouldCheckSponsoredContainerView(view)) hideSponsoredSurfaceIfNeeded(view)
    if (current.isGhostLive) hideLivePresenceIfNeeded(view)
    if (current.keepUnsentMessages &&
        !isStoryViewerSurface &&
        isKeepUnsentConversationSurfaceActive(view) &&
        shouldInspectKeepUnsentRowBinding(view) &&
        !(view is TextView && isKeepUnsentDirectTextMessageTextView(view)) &&
        isKeepUnsentMessageContentCandidate(view)
    ) {
        maybeBindKeepUnsentRowFromView(view, knownCandidate = true)
    }
    if (!isStoryViewerSurface) {
        applyDirectGhostSeenControls(view)
        applyDmAnyFileUploadButton(view)
        applyProfilePictureDownload(view)
    }
    if (!enforceHiddenUiState(view) && hasAnyViewHideRule(current) && shouldHideView(view)) hideView(view, reason)
    if (storyRingScaleFactor(current) != 1f) applyStoryRingScale(view)
    if (isNavigationCustomizationActive(current) && isLikelyNavigationCustomizationTarget(view)) {
        applyNavigationTabRules(view)
    }
}


internal fun InstagramHooks.hasAnyViewWork(current: InstagramFeatureState): Boolean {
    return current.isAdBlockEnabled ||
        current.isGhostLive ||
        current.isGhostSeen ||
        current.isGhostStory ||
        current.keepUnsentMessages ||
        current.doNotSaveRecentSearches ||
        current.enableNavigationTabCustomization ||
        current.enableCustomDateFormat ||
        current.enableHideChats ||
        current.enableCopyBio ||
        current.enableCopyComment ||
        current.enableDmAnyFileUpload ||
        current.enableUploadInstantsFromGallery ||
        current.enableProfileDownload ||
        current.disableComments ||
        current.disableStories ||
        current.disableFeed ||
        current.disableExplore ||
        hasHiddenNavigationTargets(current) ||
        hasAnyViewHideRule(current) ||
        storyRingScaleFactor(current) != 1f
}


internal fun InstagramHooks.rememberRoot(view: View?) {
    val root = view?.rootView ?: return
    trackedRoots += root
}


internal fun InstagramHooks.enforceHiddenUiState(view: View): Boolean {
    val rules = hiddenUiRules()
    if (shouldEnforceHiddenUiView(view, rules)) {
        forceHiddenUiView(view)
        return true
    }
    if (hasKnownHiddenUiState(view)) {
        restoreHiddenUiView(view)
        enforceComposerUiAdjustment(view)
        enforceHiddenUiRowAdjustment(view)
    }
    return false
}


internal fun InstagramHooks.shouldEnforceHiddenUiView(view: View?, rules: HiddenUiRules = hiddenUiRules()): Boolean {
    if (view == null || shouldSkipHiddenUiInContext(view.context)) return false
    if (matchesExplicitHiddenUiRule(view, rules)) return true
    val source = hiddenUiCollapsedWrappers[view] ?: return false
    val keepHidden = source !== view && matchesExplicitHiddenUiRule(source, rules)
    if (!keepHidden) hiddenUiCollapsedWrappers.remove(view)
    return keepHidden
}


internal fun InstagramHooks.shouldSkipHiddenUiInContext(context: Context?): Boolean {
    return state.enableDmContextMenuOptions &&
        findActivity(context)?.javaClass?.name == "com.instagram.modal.ModalActivity"
}


internal fun InstagramHooks.matchesExplicitHiddenUiRule(view: View?, rules: HiddenUiRules = hiddenUiRules()): Boolean {
    if (view == null || shouldSkipHiddenUiInContext(view.context)) return false
    if (!rules.hasExplicit) return false
    if (rules.ids.isNotEmpty()) {
        val resourceId = resourceEntryName(view)
        if (resourceId != null && resourceId in rules.ids) return true
    }
    if (rules.selectors.isEmpty()) return false
    if (view.javaClass.name !in rules.selectorLeafClasses) return false
    return rules.selectors.any { selector -> selectorMatches(view, selector) }
}


internal fun InstagramHooks.rememberHiddenUiState(view: View) {
    if (hiddenUiOriginalStates.containsKey(view)) return
    hiddenUiOriginalStates[view] = HiddenUiState(view)
}


internal fun InstagramHooks.forceHiddenUiView(view: View) {
    rememberHiddenUiState(view)
    runCatching {
        hiddenUiInternalChange.set(true)
        view.alpha = 0f
        view.isEnabled = false
        view.isClickable = false
        if (view.visibility != View.GONE) view.visibility = View.GONE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN) {
            view.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }
        collapseHiddenUiFootprint(view)
    }.onFailure { logError("Failed to hide explicit Instagram UI view", it) }
    hiddenUiInternalChange.remove()
    if (matchesExplicitHiddenUiRule(view) && !isInstagramScrollHot()) collapseHiddenUiNeighbors(view)
}


internal fun InstagramHooks.restoreHiddenUiView(view: View) {
    if (hiddenUiCollapsedWrappers.containsKey(view)) return
    val original = hiddenUiOriginalStates.remove(view) ?: return
    runCatching {
        hiddenUiInternalChange.set(true)
        restoreHiddenUiFootprint(view, original)
        view.visibility = original.visibility
        view.alpha = original.alpha
        view.isEnabled = original.enabled
        view.isClickable = original.clickable
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN) {
            view.importantForAccessibility = original.importantForAccessibility
        }
    }.onFailure { logError("Failed to restore explicit Instagram UI view", it) }
    hiddenUiInternalChange.remove()
}


internal fun InstagramHooks.restoreKnownHiddenViewsIfNoHideRules() {
    if (hasAnyViewHideRule()) return
    val views = LinkedHashSet<View>()
    synchronized(hiddenUiCollapsedWrappers) {
        views += hiddenUiCollapsedWrappers.keys
        views += hiddenUiCollapsedWrappers.values
        hiddenUiCollapsedWrappers.clear()
    }
    synchronized(hiddenUiOriginalStates) { views += hiddenUiOriginalStates.keys }
    synchronized(hiddenUiComposerAdjustments) { views += hiddenUiComposerAdjustments.keys }
    synchronized(hiddenUiRowAdjustments) { views += hiddenUiRowAdjustments.keys }
    views.forEach { view ->
        restoreHiddenUiView(view)
        restoreComposerUiAdjustment(view)
        hiddenUiRowAdjustments.remove(view)?.let { restoreHiddenUiRowAdjustment(view, it) }
        requestHiddenUiLayout(view)
    }
}


internal fun InstagramHooks.collapseHiddenUiNeighbors(source: View) {
    collapseHiddenUiWrapper(source)
    collapseGenericActionSlot(source)
    collapseCompoundActionItem(source)
    collapseComposerActionParent(source)
    collapseComposerActionSlot(source)
    adjustComposerUiForHiddenAction(source)
    compactRowsAroundHiddenUiView(source, null)
}


internal fun InstagramHooks.collapseHiddenUiWrapper(source: View) {
    val target = findHiddenUiCollapseTarget(source)
    if (target === source) return
    hiddenUiCollapsedWrappers[target] = source
    forceHiddenUiView(target)
}


internal fun InstagramHooks.findHiddenUiCollapseTarget(source: View): View {
    var best = source
    var current = source
    var depth = 0
    while (depth < 3) {
        val parent = current.parent as? ViewGroup ?: break
        if (resourceEntryName(parent) != null || !isHiddenUiLayoutShell(parent, current)) break
        best = parent
        current = parent
        depth++
    }
    return best
}


internal fun InstagramHooks.isHiddenUiLayoutShell(parent: ViewGroup, child: View): Boolean {
    var usefulChildren = 0
    for (index in 0 until parent.childCount) {
        val candidate = parent.getChildAt(index) ?: continue
        if (candidate === child) {
            usefulChildren++
            continue
        }
        if (candidate.visibility == View.GONE || candidate.alpha <= 0.01f) continue
        if (candidate.width <= 0 || candidate.height <= 0) continue
        usefulChildren++
    }
    return usefulChildren <= 1 || hasSameHiddenUiBounds(parent, child)
}


internal fun InstagramHooks.hasSameHiddenUiBounds(parent: View, child: View): Boolean {
    if (parent.width <= 0 || parent.height <= 0 || child.width <= 0 || child.height <= 0) return false
    if (kotlin.math.abs(parent.width - child.width) > 2 || kotlin.math.abs(parent.height - child.height) > 2) return false
    val parentLocation = IntArray(2)
    val childLocation = IntArray(2)
    parent.getLocationOnScreen(parentLocation)
    child.getLocationOnScreen(childLocation)
    return kotlin.math.abs(parentLocation[0] - childLocation[0]) <= 2 &&
        kotlin.math.abs(parentLocation[1] - childLocation[1]) <= 2
}


internal fun InstagramHooks.collapseHiddenUiFootprint(view: View) {
    view.layoutParams?.let { params ->
        var changed = false
        if (params.width != 0) {
            params.width = 0
            changed = true
        }
        if (params.height != 0) {
            params.height = 0
            changed = true
        }
        if (params is ViewGroup.MarginLayoutParams &&
            (params.leftMargin != 0 || params.topMargin != 0 || params.rightMargin != 0 || params.bottomMargin != 0)
        ) {
            params.setMargins(0, 0, 0, 0)
            changed = true
        }
        if (changed) view.layoutParams = params
    }
    view.minimumWidth = 0
    view.minimumHeight = 0
    forceHiddenUiMeasuredSize(view)
    requestHiddenUiLayout(view)
}


internal fun InstagramHooks.restoreHiddenUiFootprint(view: View, original: HiddenUiState) {
    view.layoutParams?.let { params ->
        var changed = false
        if (original.hasLayoutParams && params.width != original.layoutWidth) {
            params.width = original.layoutWidth
            changed = true
        }
        if (original.hasLayoutParams && params.height != original.layoutHeight) {
            params.height = original.layoutHeight
            changed = true
        }
        if (params is ViewGroup.MarginLayoutParams && original.hasMargins &&
            (params.leftMargin != original.leftMargin || params.topMargin != original.topMargin ||
                params.rightMargin != original.rightMargin || params.bottomMargin != original.bottomMargin)
        ) {
            params.setMargins(original.leftMargin, original.topMargin, original.rightMargin, original.bottomMargin)
            changed = true
        }
        if (changed) view.layoutParams = params
    }
    view.minimumWidth = original.minWidth
    view.minimumHeight = original.minHeight
    requestHiddenUiLayout(view)
}


internal fun InstagramHooks.forceHiddenUiMeasuredSize(view: View) {
    runCatching {
        hiddenUiInternalChange.set(true)
        View::class.java.getDeclaredMethod(
            "setMeasuredDimension",
            java.lang.Integer.TYPE,
            java.lang.Integer.TYPE
        ).apply { isAccessible = true }.invoke(view, 0, 0)
    }
    hiddenUiInternalChange.remove()
}


internal fun InstagramHooks.requestHiddenUiLayout(view: View) {
    view.requestLayout()
    view.invalidate()
    (view.parent as? View)?.let {
        it.requestLayout()
        it.invalidate()
    }
}


internal fun InstagramHooks.collapseGenericActionSlot(source: View) {
    if (isComposerOrTextInputUiContext(source)) return
    var current = source
    var depth = 0
    while (depth < 3) {
        val parent = current.parent as? ViewGroup ?: break
        if (!isGenericActionUiSlot(parent, current)) break
        hiddenUiCollapsedWrappers[parent] = source
        forceHiddenUiView(parent)
        current = parent
        depth++
    }
}


internal fun InstagramHooks.collapseCompoundActionItem(source: View) {
    if (isComposerOrTextInputUiContext(source)) return
    var current = source
    var depth = 0
    while (depth < 3) {
        val parent = current.parent as? ViewGroup ?: break
        if (isCompoundActionUiItem(parent, current)) {
            hiddenUiCollapsedWrappers[parent] = source
            forceHiddenUiView(parent)
            current = parent
            depth++
            continue
        }
        if (!isHiddenUiLayoutShell(parent, current) && !hasSameHiddenUiBounds(parent, current)) break
        current = parent
        depth++
    }
}


internal fun InstagramHooks.isGenericActionUiSlot(parent: ViewGroup, child: View): Boolean {
    if (isComposerOrTextInputUiContext(parent) || !isHiddenUiLayoutShell(parent, child)) return false
    val width = maxOf(parent.width, parent.measuredWidth)
    val height = maxOf(parent.height, parent.measuredHeight)
    if (width <= 0 || height <= 0 || width > dp(parent, 240) || height > dp(parent, 180)) return false
    return hasActionUiName(parent) || hasActionUiName(child) || isIconLikeUiView(child)
}


internal fun InstagramHooks.isCompoundActionUiItem(parent: ViewGroup, child: View): Boolean {
    if (isComposerOrTextInputUiContext(parent)) return false
    val width = maxOf(parent.width, parent.measuredWidth)
    val height = maxOf(parent.height, parent.measuredHeight)
    if (width <= 0 || height <= 0 || width > dp(parent, 220) || height > dp(parent, 240)) return false
    val parentName = resourceEntryName(parent).orEmpty().lowercase(Locale.US)
    if (!parentName.contains("item") && !parentName.contains("cell") &&
        (parentName.contains("buttons") || parentName.contains("toolbar") || parentName.contains("navigation") || parentName.contains("tab_bar"))
    ) return false
    var usefulChildren = 0
    var labels = 0
    var iconControls = 0
    for (index in 0 until parent.childCount) {
        val candidate = parent.getChildAt(index) ?: continue
        if (candidate !== child && candidate.visibility == View.GONE && !shouldEnforceHiddenUiView(candidate)) continue
        if (candidate !== child && candidate.alpha <= 0.01f) continue
        usefulChildren++
        if (isIconLikeUiView(candidate) || hasActionUiName(candidate)) iconControls++
        if (isActionTextUiLabel(candidate)) labels++
    }
    return usefulChildren in 2..5 && labels > 0 && (iconControls > 0 || hasActionUiName(parent))
}


internal fun InstagramHooks.isIconLikeUiView(view: View): Boolean {
    var width = maxOf(view.width, view.measuredWidth)
    var height = maxOf(view.height, view.measuredHeight)
    hiddenUiOriginalStates[view]?.let {
        if (width <= 0) width = maxOf(width, it.width)
        if (height <= 0) height = maxOf(height, it.height)
    }
    if (width <= 0 || height <= 0 || width > dp(view, 132) || height > dp(view, 132)) return false
    val className = view.javaClass.name.lowercase(Locale.US)
    return className.contains("image") || className.contains("button") ||
        className.contains("textview") || view.isClickable || view.isLongClickable
}


internal fun InstagramHooks.isActionTextUiLabel(view: View): Boolean {
    val name = resourceEntryName(view).orEmpty().lowercase(Locale.US)
    return name.contains("count") || name.contains("label") || name.contains("text") ||
        name.contains("title") || name.contains("subtitle") || name.contains("number") ||
        view.javaClass.name.lowercase(Locale.US).contains("textview")
}


internal fun InstagramHooks.hasActionUiName(view: View): Boolean {
    val name = "${resourceEntryName(view).orEmpty()} ${view.javaClass.name}".lowercase(Locale.US)
    return name.contains("button") || name.contains("action") || name.contains("icon") ||
        name.contains("ufi") || name.contains("menu") || name.contains("share") ||
        name.contains("save") || name.contains("like") || name.contains("comment")
}


internal fun InstagramHooks.isComposerOrTextInputUiContext(view: View): Boolean {
    var current: View? = view
    repeat(8) {
        val node = current ?: return false
        val name = "${resourceEntryName(node).orEmpty()} ${node.javaClass.name}".lowercase(Locale.US)
        if (name.contains("edittext") || name.contains("textarea") || name.contains("text_area") || name.contains("composer")) return true
        current = node.parent as? View
    }
    return false
}


internal fun InstagramHooks.collapseComposerActionParent(source: View) {
    val action = findComposerUiActionView(source) ?: return
    if (action === source) return
    hiddenUiCollapsedWrappers[action] = source
    forceHiddenUiView(action)
}


internal fun InstagramHooks.collapseComposerActionSlot(source: View) {
    var current = findComposerUiActionView(source) ?: return
    var depth = 0
    while (depth < 3) {
        val parent = current.parent as? ViewGroup ?: break
        if (!isComposerUiActionSlot(parent, current)) break
        hiddenUiCollapsedWrappers[parent] = source
        forceHiddenUiView(parent)
        current = parent
        depth++
    }
}


internal fun InstagramHooks.isComposerUiActionSlot(parent: ViewGroup, child: View): Boolean {
    val name = resourceEntryName(parent).orEmpty().lowercase(Locale.US)
    if (!name.contains("composer")) return false
    if (name.contains("textarea") || name.contains("text_area") || name.contains("edittext") ||
        name.contains("edit_text") || name.contains("buttons_container")
    ) return false
    return name.contains("shortcut_viewgroup") ||
        (name.contains("button") && (name.contains("container") || name.contains("stub")) && isHiddenUiLayoutShell(parent, child)) ||
        (name.contains("viewgroup") && isHiddenUiLayoutShell(parent, child))
}


internal fun InstagramHooks.findComposerUiActionView(source: View): View? {
    var current: View? = source
    repeat(8) {
        val node = current ?: return null
        val name = resourceEntryName(node).orEmpty().lowercase(Locale.US)
        if (isComposerUiActionName(name)) return node
        if (isComposerUiContainerName(name)) return null
        current = node.parent as? View
    }
    return null
}


internal fun InstagramHooks.isComposerUiActionName(name: String): Boolean {
    if (!name.contains("composer")) return false
    if (name.contains("container") || name.contains("edittext") || name.contains("edit_text") ||
        name.contains("textarea") || name.contains("text_area")
    ) return false
    return name.contains("button") || name.contains("icon") || name.contains("camera") ||
        name.contains("gallery") || name.contains("voice") || name.contains("sticker") ||
        name.contains("emoji") || name.contains("overflow")
}


internal fun InstagramHooks.isComposerUiContainerName(name: String): Boolean {
    if (!name.contains("composer")) return false
    if (name.contains("button") || name.contains("icon") || name.contains("shortcut_viewgroup")) return false
    if ((name.contains("edittext") || name.contains("edit_text")) && !name.contains("container")) return false
    return name.contains("container") || name.contains("bar") || name.contains("controls") ||
        name.contains("textarea") || name.contains("text_area")
}


internal fun InstagramHooks.adjustComposerUiForHiddenAction(source: View) {
    val action = findComposerUiActionView(source) ?: return
    val actionState = hiddenUiOriginalStates[action] ?: hiddenUiOriginalStates[source] ?: return
    if (actionState.width <= 0 || actionState.height <= 0) return
    val root = findComposerUiRoot(action) ?: return
    val targets = mutableListOf<View>()
    collectComposerUiTextTargets(root, action, targets)
    targets.filterNot { target -> targets.any { other -> other !== target && isHiddenUiDescendant(target, other) } }
        .forEach { target ->
            val shift = calculateComposerUiShift(actionState, target)
            if (shift > 0) adjustComposerUiTarget(target, shift)
        }
}


internal fun InstagramHooks.enforceComposerUiAdjustment(target: View?) {
    if (target == null || !isComposerUiTextTarget(target)) return
    val root = findComposerUiRoot(target)
    if (root == null) {
        restoreComposerUiAdjustment(target)
        return
    }
    val hiddenActions = mutableListOf<View>()
    collectHiddenComposerUiActions(root, hiddenActions)
    var bestShift = 0
    hiddenActions.forEach { source ->
        val action = findComposerUiActionView(source) ?: return@forEach
        val sourceState = hiddenUiOriginalStates[action] ?: hiddenUiOriginalStates[source] ?: return@forEach
        bestShift = maxOf(bestShift, calculateComposerUiShift(sourceState, target))
    }
    if (bestShift > 0) adjustComposerUiTarget(target, bestShift) else restoreComposerUiAdjustment(target)
}


internal fun InstagramHooks.collectHiddenComposerUiActions(view: View, out: MutableList<View>) {
    if (matchesExplicitHiddenUiRule(view) && findComposerUiActionView(view) != null) out += view
    if (view !is ViewGroup) return
    for (index in 0 until view.childCount) collectHiddenComposerUiActions(view.getChildAt(index), out)
}


internal fun InstagramHooks.findComposerUiRoot(source: View): ViewGroup? {
    var current: View? = source
    var fallback = source.parent as? ViewGroup
    repeat(12) {
        val node = current ?: return fallback
        val group = node as? ViewGroup
        if (group != null && isComposerUiContainerName(resourceEntryName(group).orEmpty().lowercase(Locale.US))) {
            if (containsComposerUiTextTarget(group, source)) return group
            fallback = fallback ?: group
        }
        current = node.parent as? View
    }
    return fallback
}


internal fun InstagramHooks.containsComposerUiTextTarget(root: ViewGroup, source: View): Boolean {
    if (root !== source && !isHiddenUiDescendant(root, source) && isComposerUiTextTarget(root)) return true
    for (index in 0 until root.childCount) {
        val child = root.getChildAt(index)
        if (child === source || isHiddenUiDescendant(child, source)) continue
        if (isComposerUiTextTarget(child)) return true
        if (child is ViewGroup && containsComposerUiTextTarget(child, source)) return true
    }
    return false
}


internal fun InstagramHooks.collectComposerUiTextTargets(view: View, source: View, out: MutableList<View>) {
    if (view === source || isHiddenUiDescendant(view, source)) return
    if (isComposerUiTextTarget(view)) out += view
    if (view !is ViewGroup) return
    for (index in 0 until view.childCount) collectComposerUiTextTargets(view.getChildAt(index), source, out)
}


internal fun InstagramHooks.isComposerUiTextTarget(view: View): Boolean {
    if (view.visibility == View.GONE) return false
    val name = resourceEntryName(view).orEmpty().lowercase(Locale.US)
    if (name.contains("composer") && !name.contains("button") && !name.contains("icon") && !name.contains("send") &&
        (name.contains("edittext") || name.contains("edit_text") || name.contains("textarea") ||
            name.contains("text_area") || name.endsWith("_text"))
    ) return true
    return view.javaClass.name.lowercase(Locale.US).contains("edittext")
}


internal fun InstagramHooks.calculateComposerUiShift(source: HiddenUiState, target: View): Int {
    val location = IntArray(2)
    target.getLocationOnScreen(location)
    val top = location[1]
    val bottom = top + maxOf(target.height, target.measuredHeight)
    if (bottom <= source.screenTop || top >= source.screenBottom) return 0
    if (location[0] <= source.screenLeft + 2) return 0
    val rawShift = location[0] - source.screenLeft
    val sourceFootprint = source.width + source.leftMargin + source.rightMargin
    return minOf(rawShift, maxOf(sourceFootprint, (72f * source.density.coerceAtLeast(1f)).roundToInt()))
}


internal fun InstagramHooks.adjustComposerUiTarget(target: View, shift: Int) {
    if (shift <= 0) return
    val original = hiddenUiComposerAdjustments.getOrPut(target) { ComposerUiAdjustment(target) }
    runCatching {
        hiddenUiInternalChange.set(true)
        var remaining = shift
        val params = target.layoutParams
        if (params is ViewGroup.MarginLayoutParams && original.hasMargins) {
            val leftMargin = maxOf(0, original.leftMargin - remaining)
            remaining -= maxOf(0, original.leftMargin - leftMargin)
            params.setMargins(leftMargin, original.topMargin, original.rightMargin, original.bottomMargin)
            target.layoutParams = params
        }
        val leftPadding = maxOf(0, original.paddingLeft - remaining)
        remaining -= maxOf(0, original.paddingLeft - leftPadding)
        target.setPadding(leftPadding, original.paddingTop, original.paddingRight, original.paddingBottom)
        target.translationX = original.translationX - maxOf(0, remaining)
        requestHiddenUiLayout(target)
    }.onFailure { logError("Failed to adjust Instagram composer after hidden action", it) }
    hiddenUiInternalChange.remove()
}


internal fun InstagramHooks.restoreComposerUiAdjustment(target: View) {
    val original = hiddenUiComposerAdjustments.remove(target) ?: return
    runCatching {
        hiddenUiInternalChange.set(true)
        val params = target.layoutParams
        if (params is ViewGroup.MarginLayoutParams && original.hasMargins) {
            params.setMargins(original.leftMargin, original.topMargin, original.rightMargin, original.bottomMargin)
            target.layoutParams = params
        }
        target.setPadding(original.paddingLeft, original.paddingTop, original.paddingRight, original.paddingBottom)
        target.translationX = original.translationX
        requestHiddenUiLayout(target)
    }.onFailure { logError("Failed to restore Instagram composer hidden-action adjustment", it) }
    hiddenUiInternalChange.remove()
}


internal fun InstagramHooks.collectHiddenUiRowCompactions(view: View, activeTargets: MutableSet<View>) {
    if (view is ViewGroup) {
        compactHiddenUiRowGroup(view, activeTargets)
        for (index in 0 until view.childCount) collectHiddenUiRowCompactions(view.getChildAt(index), activeTargets)
    }
}


internal fun InstagramHooks.compactRowsAroundHiddenUiView(source: View?, activeTargets: MutableSet<View>?) {
    var current = source ?: return
    var depth = 0
    while (depth < 8) {
        val parent = current.parent as? ViewGroup ?: break
        compactHiddenUiRowGroup(parent, activeTargets)
        current = parent
        depth++
    }
}


internal fun InstagramHooks.compactHiddenUiRowGroup(group: ViewGroup, activeTargets: MutableSet<View>?) {
    if (!isCompactableHiddenUiRowGroup(group)) return
    val elements = mutableListOf<HiddenUiRowElement>()
    var hasHidden = false
    for (index in 0 until group.childCount) {
        val element = hiddenUiRowElementFrom(group.getChildAt(index), group) ?: continue
        elements += element
        hasHidden = hasHidden || element.hidden
    }
    if (!hasHidden || elements.size < 2) return
    val broadGroup = isBroadHiddenUiCompactionGroup(group)
    buildHiddenUiRows(elements).forEach { applyHiddenUiRowCompaction(group, it, activeTargets, broadGroup) }
    buildHiddenUiColumns(elements).forEach { applyHiddenUiColumnCompaction(group, it, activeTargets, broadGroup) }
}


internal fun InstagramHooks.hiddenUiRowElementFrom(view: View?, group: ViewGroup): HiddenUiRowElement? {
    if (view == null) return null
    val hidden = shouldEnforceHiddenUiView(view)
    if (hidden) {
        val original = hiddenUiOriginalStates[view] ?: return null
        if (original.width <= 0 || original.height <= 0) return null
        if (!isHiddenUiRowCompactionCandidate(view, original.width, original.height, group, true)) return null
        return HiddenUiRowElement(view, true, original.screenLeft, original.screenTop, original.width, original.height)
    }

    if (view.visibility != View.VISIBLE || view.alpha <= 0.01f) return null
    hiddenUiRowAdjustments[view]?.let { state ->
        if (state.width > 0 && state.height > 0) {
            return HiddenUiRowElement(view, false, state.screenLeft, state.screenTop, state.width, state.height)
        }
    }
    val width = maxOf(view.width, view.measuredWidth)
    val height = maxOf(view.height, view.measuredHeight)
    if (width <= 0 || height <= 0) return null
    if (!isHiddenUiRowCompactionCandidate(view, width, height, group, false)) return null
    val location = IntArray(2)
    view.getLocationOnScreen(location)
    return HiddenUiRowElement(view, false, location[0], location[1], width, height)
}


internal fun InstagramHooks.isCompactableHiddenUiRowGroup(group: ViewGroup): Boolean {
    val childCount = group.childCount
    if (childCount < 2 || childCount > 36) return false
    if (isComposerOrTextInputUiContext(group)) return false
    val width = group.width
    val height = group.height
    if (width <= 0 || height <= 0) return false
    val className = group.javaClass.name
    return !className.contains("RecyclerView") &&
        !className.contains("ScrollView") &&
        !className.contains("ViewPager") &&
        !className.contains("NestedScroll") &&
        !className.contains("SwipeRefresh")
}


internal fun InstagramHooks.isBroadHiddenUiCompactionGroup(group: ViewGroup): Boolean {
    val width = maxOf(group.width, group.measuredWidth)
    val height = maxOf(group.height, group.measuredHeight)
    return height > dp(group, 160) && width > dp(group, 220)
}


internal fun InstagramHooks.buildHiddenUiRows(elements: List<HiddenUiRowElement>): List<List<HiddenUiRowElement>> {
    val sorted = elements.sortedWith { left, right ->
        var topCompare = left.centerY().compareTo(right.centerY())
        if (kotlin.math.abs(left.centerY() - right.centerY()) <= maxOf(8, minOf(left.height, right.height))) topCompare = 0
        if (topCompare != 0) topCompare else left.left.compareTo(right.left)
    }
    val rows = mutableListOf<MutableList<HiddenUiRowElement>>()
    sorted.forEach { element ->
        val row = rows.firstOrNull { it.isNotEmpty() && isSameHiddenUiRow(it[0], element) }
            ?: mutableListOf<HiddenUiRowElement>().also { rows += it }
        row += element
    }
    return rows
}


internal fun InstagramHooks.isSameHiddenUiRow(a: HiddenUiRowElement, b: HiddenUiRowElement): Boolean {
    val overlap = minOf(a.bottom, b.bottom) - maxOf(a.top, b.top)
    if (overlap > minOf(a.height, b.height) / 3) return true
    return kotlin.math.abs(a.centerY() - b.centerY()) <= maxOf(24, minOf(a.height, b.height))
}


internal fun InstagramHooks.buildHiddenUiColumns(elements: List<HiddenUiRowElement>): List<List<HiddenUiRowElement>> {
    val sorted = elements.sortedWith { left, right ->
        var leftCompare = left.centerX().compareTo(right.centerX())
        if (kotlin.math.abs(left.centerX() - right.centerX()) <= maxOf(8, minOf(left.width, right.width))) leftCompare = 0
        if (leftCompare != 0) leftCompare else left.top.compareTo(right.top)
    }
    val columns = mutableListOf<MutableList<HiddenUiRowElement>>()
    sorted.forEach { element ->
        val column = columns.firstOrNull { it.isNotEmpty() && isSameHiddenUiColumn(it[0], element) }
            ?: mutableListOf<HiddenUiRowElement>().also { columns += it }
        column += element
    }
    return columns
}


internal fun InstagramHooks.isSameHiddenUiColumn(a: HiddenUiRowElement, b: HiddenUiRowElement): Boolean {
    val overlap = minOf(a.right, b.right) - maxOf(a.left, b.left)
    if (overlap > minOf(a.width, b.width) / 3) return true
    return kotlin.math.abs(a.centerX() - b.centerX()) <= maxOf(24, minOf(a.width, b.width))
}


internal fun InstagramHooks.applyHiddenUiRowCompaction(group: ViewGroup, row: List<HiddenUiRowElement>, activeTargets: MutableSet<View>?, broadGroup: Boolean) {
    if (row.size < 2) return
    buildHiddenUiRowClusters(group, row.sortedBy { it.left }).forEach { cluster ->
        applyHiddenUiRowClusterCompaction(group, cluster, activeTargets, broadGroup)
    }
}


internal fun InstagramHooks.buildHiddenUiRowClusters(group: ViewGroup, row: List<HiddenUiRowElement>): List<List<HiddenUiRowElement>> {
    val clusters = mutableListOf<MutableList<HiddenUiRowElement>>()
    val gapThreshold = maxOf(dp(group, 72), hiddenUiMedianPositiveGap(row) * 3)
    var current: MutableList<HiddenUiRowElement>? = null
    var previous: HiddenUiRowElement? = null
    row.forEach { element ->
        val gap = previous?.let { element.left - it.right } ?: 0
        if (current == null || gap > gapThreshold) {
            current = mutableListOf()
            clusters += current!!
        }
        current!! += element
        previous = element
    }
    return clusters
}


internal fun InstagramHooks.hiddenUiMedianPositiveGap(row: List<HiddenUiRowElement>): Int {
    val gaps = row.zipWithNext().map { (left, right) -> right.left - left.right }.filter { it > 0 }.sorted()
    return gaps.getOrNull(gaps.size / 2) ?: 0
}


internal fun InstagramHooks.applyHiddenUiRowClusterCompaction(group: ViewGroup, row: List<HiddenUiRowElement>, activeTargets: MutableSet<View>?, broadGroup: Boolean) {
    if (row.size < 2 || row.none { it.hidden } || row.none { !it.hidden }) return
    if (isRedistributableHiddenUiSlotCluster(group, row, horizontal = true, broadGroup = broadGroup)) {
        applyDistributedHiddenUiSlotCompaction(group, row, horizontal = true, activeTargets = activeTargets)
        return
    }
    if (broadGroup && !isHiddenUiActionCluster(group, row, horizontal = true, broadGroup = true)) return
    var cumulativeShift = 0
    var hiddenRunStart: Int? = null
    row.forEach { element ->
        if (element.hidden) {
            if (hiddenRunStart == null) hiddenRunStart = element.left
            return@forEach
        }
        hiddenRunStart?.let { start ->
            val removedWidth = element.left - start
            if (removedWidth > 0) cumulativeShift += minOf(removedWidth, dp(group, 180))
            hiddenRunStart = null
        }
        if (cumulativeShift > 0) adjustHiddenUiRowTarget(group, element.view, cumulativeShift, activeTargets)
    }
}


internal fun InstagramHooks.applyHiddenUiColumnCompaction(group: ViewGroup, column: List<HiddenUiRowElement>, activeTargets: MutableSet<View>?, broadGroup: Boolean) {
    if (column.size < 2) return
    buildHiddenUiColumnClusters(group, column.sortedBy { it.top }).forEach { cluster ->
        applyHiddenUiColumnClusterCompaction(group, cluster, activeTargets, broadGroup)
    }
}


internal fun InstagramHooks.buildHiddenUiColumnClusters(group: ViewGroup, column: List<HiddenUiRowElement>): List<List<HiddenUiRowElement>> {
    val clusters = mutableListOf<MutableList<HiddenUiRowElement>>()
    val gapThreshold = maxOf(dp(group, 64), hiddenUiMedianPositiveVerticalGap(column) * 3)
    var current: MutableList<HiddenUiRowElement>? = null
    var previous: HiddenUiRowElement? = null
    column.forEach { element ->
        val gap = previous?.let { element.top - it.bottom } ?: 0
        if (current == null || gap > gapThreshold) {
            current = mutableListOf()
            clusters += current!!
        }
        current!! += element
        previous = element
    }
    return clusters
}


internal fun InstagramHooks.hiddenUiMedianPositiveVerticalGap(column: List<HiddenUiRowElement>): Int {
    val gaps = column.zipWithNext().map { (top, bottom) -> bottom.top - top.bottom }.filter { it > 0 }.sorted()
    return gaps.getOrNull(gaps.size / 2) ?: 0
}


internal fun InstagramHooks.applyHiddenUiColumnClusterCompaction(group: ViewGroup, column: List<HiddenUiRowElement>, activeTargets: MutableSet<View>?, broadGroup: Boolean) {
    if (column.size < 2 || column.none { it.hidden } || column.none { !it.hidden }) return
    if (isRedistributableHiddenUiSlotCluster(group, column, horizontal = false, broadGroup = broadGroup)) {
        applyDistributedHiddenUiSlotCompaction(group, column, horizontal = false, activeTargets = activeTargets)
        return
    }
    if (broadGroup && !isHiddenUiActionCluster(group, column, horizontal = false, broadGroup = true)) return
    var cumulativeShift = 0
    var hiddenRunStart: Int? = null
    column.forEach { element ->
        if (element.hidden) {
            if (hiddenRunStart == null) hiddenRunStart = element.top
            return@forEach
        }
        hiddenRunStart?.let { start ->
            val removedHeight = element.top - start
            if (removedHeight > 0) cumulativeShift += minOf(removedHeight, dp(group, 180))
            hiddenRunStart = null
        }
        if (cumulativeShift > 0) adjustHiddenUiColumnTarget(group, element.view, cumulativeShift, activeTargets)
    }
}


internal fun InstagramHooks.isRedistributableHiddenUiSlotCluster(group: ViewGroup, cluster: List<HiddenUiRowElement>, horizontal: Boolean, broadGroup: Boolean): Boolean {
    if (cluster.size !in 3..12) return false
    val hiddenCount = cluster.count { it.hidden }
    val visibleCount = cluster.size - hiddenCount
    if (hiddenCount == 0 || visibleCount < 2) return false
    if (!isHiddenUiActionCluster(group, cluster, horizontal, broadGroup)) return false
    val primarySpan = if (horizontal) clusterRight(cluster) - clusterLeft(cluster) else clusterBottom(cluster) - clusterTop(cluster)
    val crossSpan = if (horizontal) clusterBottom(cluster) - clusterTop(cluster) else clusterRight(cluster) - clusterLeft(cluster)
    return if (horizontal) primarySpan >= dp(group, 96) && crossSpan <= dp(group, 150)
    else primarySpan >= dp(group, 120) && crossSpan <= dp(group, 170)
}


internal fun InstagramHooks.isHiddenUiActionCluster(group: ViewGroup, cluster: List<HiddenUiRowElement>, horizontal: Boolean, broadGroup: Boolean): Boolean {
    var actionLike = if (hasHiddenUiSlotContainerName(group)) 1 else 0
    var iconLike = 0
    var textLike = 0
    cluster.forEach { element ->
        if (hasHiddenUiActionLikeName(element.view)) actionLike++
        if (isIconLikeUiView(element.view)) iconLike++
        if (isActionTextUiLabel(element.view)) textLike++
    }
    if (actionLike >= 2 || iconLike >= 2) return true
    if (!broadGroup && actionLike + iconLike + textLike >= 2) return true
    return if (horizontal) isHiddenUiHorizontalEdgeSlotCluster(group, cluster) && actionLike + iconLike >= 1
    else isHiddenUiVerticalEdgeSlotCluster(group, cluster) && actionLike + iconLike >= 1
}


internal fun InstagramHooks.isHiddenUiHorizontalEdgeSlotCluster(group: ViewGroup, cluster: List<HiddenUiRowElement>): Boolean {
    val location = IntArray(2)
    group.getLocationOnScreen(location)
    val groupTop = location[1]
    val groupBottom = groupTop + maxOf(group.height, group.measuredHeight)
    val clusterHeight = clusterBottom(cluster) - clusterTop(cluster)
    if (clusterHeight > dp(group, 150)) return false
    return kotlin.math.abs(clusterTop(cluster) - groupTop) <= dp(group, 96) ||
        kotlin.math.abs(groupBottom - clusterBottom(cluster)) <= dp(group, 160)
}


internal fun InstagramHooks.isHiddenUiVerticalEdgeSlotCluster(group: ViewGroup, cluster: List<HiddenUiRowElement>): Boolean {
    val location = IntArray(2)
    group.getLocationOnScreen(location)
    val groupLeft = location[0]
    val groupRight = groupLeft + maxOf(group.width, group.measuredWidth)
    val clusterWidth = clusterRight(cluster) - clusterLeft(cluster)
    if (clusterWidth > dp(group, 170)) return false
    return kotlin.math.abs(clusterLeft(cluster) - groupLeft) <= dp(group, 96) ||
        kotlin.math.abs(groupRight - clusterRight(cluster)) <= dp(group, 120)
}


internal fun InstagramHooks.applyDistributedHiddenUiSlotCompaction(group: ViewGroup, cluster: List<HiddenUiRowElement>, horizontal: Boolean, activeTargets: MutableSet<View>?) {
    val visible = cluster.filterNot { it.hidden }.sortedBy { if (horizontal) it.centerX() else it.centerY() }
    if (visible.size < 2) return
    val startCenter = if (horizontal) cluster.minOf { it.centerX() } else cluster.minOf { it.centerY() }
    val endCenter = if (horizontal) cluster.maxOf { it.centerX() } else cluster.maxOf { it.centerY() }
    val span = endCenter - startCenter
    if (span <= 0) return
    val step = span / (visible.size - 1).toFloat()
    val maxOffset = maxOf(dp(group, 260), span / 2)
    visible.forEachIndexed { index, element ->
        val targetCenter = (startCenter + step * index).roundToInt()
        val offset = targetCenter - if (horizontal) element.centerX() else element.centerY()
        if (kotlin.math.abs(offset) <= 2 || kotlin.math.abs(offset) > maxOffset) return@forEachIndexed
        if (horizontal) {
            moveHiddenUiRowTargetBy(element.view, offset, 0, updateX = true, updateY = false, activeTargets = activeTargets)
        } else {
            moveHiddenUiRowTargetBy(element.view, 0, offset, updateX = false, updateY = true, activeTargets = activeTargets)
        }
    }
}


internal fun InstagramHooks.clusterLeft(elements: List<HiddenUiRowElement>) = elements.minOfOrNull { it.left } ?: 0

internal fun InstagramHooks.clusterTop(elements: List<HiddenUiRowElement>) = elements.minOfOrNull { it.top } ?: 0

internal fun InstagramHooks.clusterRight(elements: List<HiddenUiRowElement>) = elements.maxOfOrNull { it.right } ?: 0

internal fun InstagramHooks.clusterBottom(elements: List<HiddenUiRowElement>) = elements.maxOfOrNull { it.bottom } ?: 0


internal fun InstagramHooks.adjustHiddenUiRowTarget(group: ViewGroup, target: View, shift: Int, activeTargets: MutableSet<View>?) {
    if (shift > 0) moveHiddenUiRowTargetBy(target, -shift, 0, updateX = true, updateY = false, activeTargets = activeTargets)
}


internal fun InstagramHooks.adjustHiddenUiColumnTarget(group: ViewGroup, target: View, shift: Int, activeTargets: MutableSet<View>?) {
    if (shift > 0) moveHiddenUiRowTargetBy(target, 0, -shift, updateX = false, updateY = true, activeTargets = activeTargets)
}


internal fun InstagramHooks.moveHiddenUiRowTargetBy(target: View, offsetX: Int, offsetY: Int, updateX: Boolean, updateY: Boolean, activeTargets: MutableSet<View>?) {
    activeTargets?.add(target)
    val original = hiddenUiRowAdjustments.getOrPut(target) { HiddenUiRowAdjustment(target) }
    if (updateX) original.appliedShiftX = -offsetX
    if (updateY) original.appliedShiftY = -offsetY
    runCatching {
        hiddenUiInternalChange.set(true)
        target.translationX = original.translationX - original.appliedShiftX
        target.translationY = original.translationY - original.appliedShiftY
        requestHiddenUiLayout(target)
    }.onFailure { logError("Failed to compact Instagram hidden UI row", it) }
    hiddenUiInternalChange.remove()
}


internal fun InstagramHooks.enforceHiddenUiRowAdjustment(target: View?) {
    val original = target?.let { hiddenUiRowAdjustments[it] } ?: return
    if (original.appliedShiftX == 0 && original.appliedShiftY == 0) return
    runCatching {
        hiddenUiInternalChange.set(true)
        target.translationX = original.translationX - original.appliedShiftX
        target.translationY = original.translationY - original.appliedShiftY
    }
    hiddenUiInternalChange.remove()
}


internal fun InstagramHooks.restoreInactiveHiddenUiRowAdjustments(root: View, activeTargets: Set<View>) {
    val entries = synchronized(hiddenUiRowAdjustments) { hiddenUiRowAdjustments.entries.toList() }
    entries.forEach { (target, original) ->
        if (target == null || (target !== root && !isHiddenUiDescendant(target, root))) return@forEach
        if (target in activeTargets) return@forEach
        restoreHiddenUiRowAdjustment(target, original)
        hiddenUiRowAdjustments.remove(target)
    }
}


internal fun InstagramHooks.restoreHiddenUiRowAdjustment(target: View, original: HiddenUiRowAdjustment) {
    runCatching {
        hiddenUiInternalChange.set(true)
        target.translationX = original.translationX
        target.translationY = original.translationY
        requestHiddenUiLayout(target)
    }.onFailure { logError("Failed to restore Instagram hidden UI row compaction", it) }
    hiddenUiInternalChange.remove()
}


internal fun InstagramHooks.isHiddenUiRowCompactionCandidate(view: View, width: Int, height: Int, group: ViewGroup, hidden: Boolean): Boolean {
    if (width <= 0 || height <= 0 || isComposerOrTextInputUiContext(view)) return false
    val groupWidth = maxOf(group.width, group.measuredWidth)
    val maxWidth = maxOf(dp(group, 220), (groupWidth * 0.42f).roundToInt())
    if (width > maxWidth) return false
    if (height > maxOf(dp(group, 96), (maxOf(group.height, group.measuredHeight) * 0.9f).roundToInt())) return false
    val className = view.javaClass.name.lowercase(Locale.US)
    if (className.contains("recyclerview") || className.contains("scrollview") ||
        className.contains("viewpager") || className.contains("nestedscroll") || className.contains("edittext")
    ) return false
    if (className.contains("textview") && width > dp(group, 180)) return false
    if (view is ViewGroup) {
        if (view.childCount > 6) return false
        if (!hidden && width > dp(group, 180) && !hasHiddenUiActionLikeName(view)) return false
    }
    return true
}


internal fun InstagramHooks.hasHiddenUiActionLikeName(view: View): Boolean {
    val lower = "${resourceEntryName(view).orEmpty()} ${view.javaClass.name}".lowercase(Locale.US)
    return lower.contains("action") || lower.contains("button") || lower.contains("icon") ||
        lower.contains("like") || lower.contains("comment") || lower.contains("share") ||
        lower.contains("send") || lower.contains("bookmark") || lower.contains("save") ||
        lower.contains("search") || lower.contains("home") || lower.contains("profile") ||
        lower.contains("avatar") || lower.contains("direct") || lower.contains("message") ||
        lower.contains("camera") || lower.contains("gallery") || lower.contains("voice") ||
        lower.contains("reply") || lower.contains("reaction") || lower.contains("follow") ||
        lower.contains("more") || lower.contains("overflow") || lower.contains("ufi")
}


internal fun InstagramHooks.hasHiddenUiSlotContainerName(view: View): Boolean {
    val lower = resourceEntryName(view).orEmpty().lowercase(Locale.US)
    if (lower.contains("composer")) return false
    return lower.contains("actions") || lower.contains("action_bar") || lower.contains("button_bar") ||
        lower.contains("buttons") || lower.contains("navigation") || lower.contains("nav_bar") ||
        lower.contains("tab_bar") || lower.contains("tabs") || lower.contains("toolbar") ||
        lower.contains("header") || lower.contains("footer") || lower.contains("rail") ||
        lower.contains("tray") || lower.contains("controls") || lower.contains("ufi")
}


internal fun InstagramHooks.isHiddenUiDescendant(view: View, ancestor: View): Boolean {
    var current: View? = view
    while (current != null) {
        if (current === ancestor) return view !== ancestor
        current = current.parent as? View
    }
    return false
}


internal fun InstagramHooks.shouldHideView(view: View): Boolean {
    val current = state
    val rules = hiddenUiRules(current)
    if (!rules.hasExplicit && !hasBroadViewHideRule(current)) return false
    if (matchesExplicitHiddenUiRule(view, rules)) return true
    if (!hasBroadViewHideRule(current)) return false
    val resourceId = resourceEntryName(view)
    val content = view.contentDescription?.toString().orEmpty()
    val haystack = listOfNotNull(resourceId, content, view.javaClass.name)
        .joinToString(" ")
        .lowercase()
    return when {
        current.isExtremeMode && (haystack.contains("feed") || haystack.contains("reel") || haystack.contains("explore") || haystack.contains("story")) -> true
        current.disableStories && (haystack.contains("story") || looksLikeHomeStoryTrayHaystack(haystack)) -> true
        current.disableFeed && haystack.contains("feed") -> true
        current.disableReels && shouldHideForDisabledReels(haystack, current) -> true
        current.disableExplore && (haystack.contains("explore") || haystack.contains("search_tab")) -> true
        current.disableComments && haystack.contains("comment") -> true
        else -> false
    }
}


internal fun InstagramHooks.looksLikeHomeStoryTrayHaystack(haystack: String): Boolean {
    return haystack.contains("story_tray") ||
        haystack.contains("stories_tray") ||
        haystack.contains("stories_in_feed_tray") ||
        haystack.contains("reel_tray") ||
        haystack.contains("reels_tray") ||
        haystack.contains("tray_pulsing_avatar") ||
        haystack.contains("avatar_reel")
}


internal fun InstagramHooks.shouldHideForDisabledReels(haystack: String, current: InstagramFeatureState): Boolean {
    if (current.disableReelsExceptDM && haystack.contains("direct")) return false
    if (looksLikeHomeStoryTrayHaystack(haystack)) return false
    if (haystack.contains("feed_preview") ||
        haystack.contains("row_feed") ||
        haystack.contains("main_feed") ||
        haystack.contains("feed_timeline")
    ) return false
    return haystack.contains("reels_tab") ||
        haystack.contains("reel_tab") ||
        haystack.contains("clips_tab") ||
        haystack.contains("clips_viewer") ||
        haystack.contains("root_clips_layout") ||
        haystack.contains("clips_linear_layout_container") ||
        haystack.contains("clips_ufi")
}


internal fun InstagramHooks.shouldHideText(text: String): Boolean {
    val lower = text.lowercase()
    if (lower.isBlank()) return false
    return when {
        state.disableComments && (lower == "comments" || lower.contains("add a comment")) -> true
        state.disableReels && lower == "reels" -> true
        state.disableStories && lower == "stories" -> true
        else -> false
    }
}


internal fun InstagramHooks.hideLivePresenceIfNeeded(view: View) {
    val name = resourceEntryName(view)
    if (!isLivePresenceName(name)) return

    var target: View = view
    var current: View? = view
    var depth = 0
    while (current != null && depth++ < 3) {
        val parent = current.parent as? View ?: break
        val parentName = resourceEntryName(parent)
        if (parentName != null && (
                parentName.contains("recycler") ||
                    parentName.contains("viewer") ||
                    parentName.contains("broadcast")
                )
        ) {
            break
        }
        target = parent
        current = parent
    }

    target.alpha = 0f
    target.visibility = View.GONE
}


internal fun InstagramHooks.isLivePresenceName(name: String?): Boolean {
    return name != null && (
        name.startsWith("iglive_presence") ||
            name.contains("layout_iglive_presence") ||
            name.contains("live_presence_overlay")
        )
}


internal fun InstagramHooks.hideView(view: View, reason: String) {
    if (view.visibility == View.GONE) return
    val logKey = resourceEntryName(view) ?: view.javaClass.name
    rememberHiddenUiState(view)
    runCatching {
        hiddenUiInternalChange.set(true)
        view.visibility = View.GONE
        view.alpha = 0f
        view.isEnabled = false
        view.isClickable = false
        view.isLongClickable = false
        forceHiddenLayout(view)
    }.onFailure { throwable ->
        logError("Failed to hide Instagram UI view", throwable)
    }
    hiddenUiInternalChange.remove()
    if (hiddenUiLoggedKeys.add(logKey)) {
        logInfo("Hidden Instagram UI element from $reason: $logKey")
    }
}


internal fun InstagramHooks.forceHiddenLayout(view: View) {
    view.layoutParams?.let { params ->
        if (params.width == 0 && params.height == 0) return
        params.width = 0
        params.height = 0
        view.layoutParams = params
    }
}


internal fun InstagramHooks.hideSponsoredSurfaceIfNeeded(view: View?) {
    if (view == null || sponsoredHiddenViews.contains(view)) return
    val name = resourceEntryName(view)
    if (isSponsoredResourceName(name) || isAdDisclosureResourceName(name)) hideSponsoredContainer(view)
}


internal fun InstagramHooks.shouldCheckSponsoredContainerView(view: View): Boolean {
    val name = resourceEntryName(view)
    return isSponsoredResourceName(name) || isAdDisclosureResourceName(name)
}


internal fun InstagramHooks.hasDirectSponsoredSignal(view: View): Boolean {
    val name = resourceEntryName(view)
    if (isSponsoredResourceName(name) || isAdDisclosureResourceName(name)) return true
    if (view is TextView) {
        val text = view.text?.toString().orEmpty()
        val description = view.contentDescription?.toString().orEmpty()
        return isSponsoredText(text) || isSponsoredText(description) ||
            isAdDisclosureText(text) || isAdDisclosureText(description)
    }
    if (view !is ViewGroup) return false
    val limit = minOf(view.childCount, 6)
    for (index in 0 until limit) {
        val child = view.getChildAt(index) ?: continue
        val childName = resourceEntryName(child)
        if (isSponsoredResourceName(childName) || isAdDisclosureResourceName(childName)) return true
        if (child is TextView) {
            val childText = child.text?.toString().orEmpty()
            val childDescription = child.contentDescription?.toString().orEmpty()
            if (isSponsoredText(childText) || isSponsoredText(childDescription) ||
                isAdDisclosureText(childText) || isAdDisclosureText(childDescription)
            ) return true
        }
    }
    return false
}


internal fun InstagramHooks.hideSponsoredContainer(anchor: View) {
    var target = findSponsoredHideTarget(anchor)
    var allowLargeSponsoredTarget = target != null &&
        target !== anchor &&
        runCatching { isSponsoredViewTree(target) }.getOrDefault(false)
    if (target == null || isUnsafeHideTarget(target, allowLargeSponsoredTarget)) {
        target = anchor
        allowLargeSponsoredTarget = false
    }
    if (isUnsafeHideTarget(target, allowLargeSponsoredTarget)) return
    sponsoredHiddenViews += target
    target.alpha = 0f
    target.visibility = View.GONE
}


internal fun InstagramHooks.findSponsoredHideTarget(anchor: View): View? {
    val anchorText = (anchor as? TextView)?.text?.toString()
    val anchorIsDisclosure = isSponsoredText(anchorText) || isAdDisclosureText(anchorText)
    var target: View? = if (isUnsafeHideTarget(anchor)) null else anchor
    var current: View? = anchor
    var depth = 0
    while (depth++ < 12 && current != null) {
        val parentView = current.parent as? View ?: break
        val parentName = resourceEntryName(parentView)
        if (isHardListBoundary(parentView)) break
        if (isStrongSponsoredCardContainer(parentName)) {
            target = parentView
            break
        }
        if (anchorIsDisclosure &&
            !isUnsafeGlobalResourceName(parentName) &&
            isSponsoredViewTree(parentView)
        ) {
            target = parentView
            current = parentView
            continue
        }
        if (isUnsafeHideTarget(parentView)) break
        if (isLikelySponsoredCardContainer(parentName) && !isTooLargeToHide(parentView)) target = parentView
        if (depth <= 1 && isSponsoredResourceName(parentName) && !isTooLargeToHide(parentView)) target = parentView
        current = parentView
    }
    return target
}


internal fun InstagramHooks.isSponsoredViewTree(root: View): Boolean {
    val scan = SponsoredViewScan()
    scanSponsoredViewTree(root, scan, 0)
    return scan.hasSponsoredText ||
        scan.hasSponsoredResource ||
        (scan.hasAdDisclosureText && (scan.hasAdDisclosureResource || scan.hasAdCtaText || scan.hasFeedContainer))
}


internal fun InstagramHooks.scanSponsoredViewTree(view: View?, scan: SponsoredViewScan, depth: Int) {
    if (view == null || scan.visited > 220 || depth > 16) return
    scan.visited++
    val name = resourceEntryName(view)
    if (isSponsoredResourceName(name)) scan.hasSponsoredResource = true
    if (isAdDisclosureResourceName(name)) scan.hasAdDisclosureResource = true
    if (isLikelySponsoredCardContainer(name) || isStrongSponsoredCardContainer(name)) scan.hasFeedContainer = true
    if (view is TextView) {
        val text = view.text?.toString().orEmpty()
        val description = view.contentDescription?.toString().orEmpty()
        if (isSponsoredText(text) || isSponsoredText(description)) scan.hasSponsoredText = true
        if (isAdDisclosureText(text) || isAdDisclosureText(description)) scan.hasAdDisclosureText = true
        if (isAdCtaText(text)) scan.hasAdCtaText = true
    }
    if (view !is ViewGroup) return
    for (i in 0 until view.childCount) {
        scanSponsoredViewTree(view.getChildAt(i), scan, depth + 1)
        if (scan.hasSponsoredText || scan.hasSponsoredResource ||
            (scan.hasAdDisclosureText && (scan.hasAdDisclosureResource || scan.hasAdCtaText || scan.hasFeedContainer))
        ) return
    }
}


internal fun InstagramHooks.isAdCtaText(text: String?): Boolean {
    return when (text?.trim()?.lowercase(Locale.US)) {
        "learn more", "shop now", "sign up", "install", "download", "book now",
        "apply now", "contact us", "send message", "chat on whatsapp", "watch more",
        "get offer", "order now", "subscribe", "follow", "message", "view profile",
        "visit profile", "visit instagram profile", "see more", "try now", "use app",
        "get quote", "view shop" -> true
        else -> false
    }
}


internal fun InstagramHooks.isHardListBoundary(view: View): Boolean {
    val className = view.javaClass.name
    return className.contains("RecyclerView") ||
        className.contains("ViewPager") ||
        className.contains("ViewPager2") ||
        className.contains("NestedScrollView")
}


internal fun InstagramHooks.isLikelySponsoredCardContainer(name: String?): Boolean {
    val value = name?.lowercase(Locale.US) ?: return false
    return value.startsWith("row_feed") ||
        value.contains("feed_item") ||
        value.contains("feed_timeline") ||
        value.startsWith("clips_item") ||
        value.startsWith("clips_viewer_item") ||
        value.startsWith("reel_item") ||
        value.contains("sponsored_card") ||
        value.contains("sponsored_item") ||
        value.contains("sponsored_unit")
}


internal fun InstagramHooks.isStrongSponsoredCardContainer(name: String?): Boolean {
    val value = name?.lowercase(Locale.US) ?: return false
    return value == "in_feed_item_container" ||
        value == "product_feed_item" ||
        value == "shopping_ads_grid_item_sponsored" ||
        value == "custom_ad_row" ||
        value == "on_feed_advertiser_disclosure_view" ||
        value.startsWith("ad_card_") ||
        value.startsWith("collection_ad_") ||
        value.startsWith("intent_aware_ad_") ||
        value.startsWith("lead_gen_card") ||
        value == "lead_ad_multi_submit_row" ||
        value == "promote_ad_messaging_post_selector_card" ||
        value == "profile_extension_ad_two_by_two_grid_card" ||
        value == "sponsored_clips_showreel_view" ||
        value == "sponsored_reel_showreel_composition_view" ||
        value == "story_interstitial_reel_item_container"
}


internal fun InstagramHooks.isSponsoredResourceName(name: String?): Boolean {
    val value = name?.lowercase(Locale.US) ?: return false
    return value.contains("sponsored") ||
        value.contains("advertiser_disclosure") ||
        value.contains("ad_label") ||
        value == "row_feed_cta" ||
        value == "row_feed_cta_stub" ||
        value == "row_feed_cta_wrapper" ||
        value == "row_feed_cta_redesign" ||
        value == "row_feed_cta_overlay" ||
        value.contains("feed_delayed_skip_ad") ||
        value.contains("story_delayed_skip_ad") ||
        value.contains("reel_bottom_ad_banner") ||
        value.contains("reel_item_ad_label") ||
        value.contains("messaging_ad_suggested_post") ||
        value.contains("inbox_messaging_ad_response") ||
        value.contains("ad_overlay") ||
        value.contains("feed_ad_end_card") ||
        value.contains("lead_ad_multi_submit") ||
        value.contains("intent_aware_ad") ||
        value.contains("collection_ad") ||
        value.contains("shopping_ads_grid_item_sponsored") ||
        value.contains("sponsored_label") ||
        value.contains("sponsored_content") ||
        value.contains("clips_sponsored") ||
        value.contains("feed_sponsored") ||
        value.contains("reel_sponsored") ||
        value.contains("on_media_sponsored") ||
        value.contains("bottom_right_sponsored")
}


internal fun InstagramHooks.isSponsoredText(text: String?): Boolean {
    val clean = text?.trim()?.replace("\u00C2\u00B7", "\u00B7").orEmpty()
    if (clean.isEmpty()) return false
    val normalized = clean.trimEnd('.', '\u00B7', '\u2022').trim().lowercase(Locale.US)
    return normalized in sponsoredLabelTexts ||
        clean.equals("Sponsored ·", ignoreCase = true) ||
        clean.matches(sponsoredTextRegex)
}


internal fun InstagramHooks.isAdDisclosureText(text: String?): Boolean {
    val clean = text?.trim().orEmpty()
    if (clean.isEmpty()) return false
    return clean.equals("Ad", ignoreCase = true) ||
        clean.matches(adDisclosureTextRegex)
}


internal fun InstagramHooks.isAdDisclosureResourceName(name: String?): Boolean {
    val value = name?.lowercase(Locale.US) ?: return false
    return value == "on_feed_advertiser_disclosure_view" ||
        value == "label_top_sponsored" ||
        value == "reel_item_ad_label_media_bottom_right" ||
        value.contains("advertiser_disclosure") ||
        value.contains("sponsored_label") ||
        value.contains("_ad_label")
}


internal fun InstagramHooks.hasFeedAdDisclosureContext(view: View): Boolean {
    val ownName = resourceEntryName(view)
    if (isAdDisclosureResourceName(ownName)) return true
    var current: View? = view
    var depth = 0
    while (depth++ < 6 && current != null) {
        val parentView = current.parent as? View ?: break
        val parentName = resourceEntryName(parentView)
        if (parentName != null) {
            val lowerName = parentName.lowercase(Locale.US)
            if (lowerName == "row_feed_profile_header" ||
                lowerName == "on_feed_profile_header_view" ||
                lowerName == "row_feed_media_profile_header" ||
                lowerName.contains("sponsored_label")
            ) return true
            if (isHardListBoundary(parentView) || isUnsafeGlobalResourceName(parentName)) return false
        }
        current = parentView
    }
    return false
}


internal fun InstagramHooks.hasAdDisclosureNeighborContext(view: View): Boolean {
    var current: View? = view
    var depth = 0
    while (depth++ < 8 && current != null) {
        val parentView = current.parent as? View ?: break
        val parentName = resourceEntryName(parentView)
        if (isHardListBoundary(parentView) || isUnsafeGlobalResourceName(parentName)) return false
        val lowerName = parentName?.lowercase(Locale.US).orEmpty()
        if (lowerName.contains("clips") ||
            lowerName.contains("reel") ||
            lowerName.contains("feed") ||
            lowerName.contains("media") ||
            lowerName.contains("profile_header")
        ) return true
        if (isSponsoredViewTree(parentView)) return true
        current = parentView
    }
    return false
}


internal fun InstagramHooks.isUnsafeHideTarget(view: View?, allowLargeSponsored: Boolean = false): Boolean {
    if (view == null) return true
    val name = resourceEntryName(view)
    if (isStrongSponsoredCardContainer(name)) return false
    if (view.rootView == view || isHardListBoundary(view)) return true
    if (!allowLargeSponsored && isTooLargeToHide(view)) return true
    if (isUnsafeGlobalResourceName(name)) return true
    val className = view.javaClass.name
    return className.contains("CoordinatorLayout") ||
        className.contains("DrawerLayout") ||
        className.contains("SwipeRefreshLayout") ||
        className.contains("FragmentContainerView")
}


internal fun InstagramHooks.isUnsafeGlobalResourceName(name: String?): Boolean {
    val lowerName = name?.lowercase(Locale.US) ?: return false
    return lowerName == "content" ||
        lowerName == "android:id/content" ||
        lowerName.contains("root") ||
        lowerName.contains("fragment") ||
        lowerName.contains("main_container") ||
        lowerName.contains("navigation") ||
        lowerName.contains("nav_bar") ||
        lowerName.contains("tab_bar") ||
        lowerName.contains("feed_view") ||
        lowerName.contains("view_pager")
}


internal fun InstagramHooks.isTooLargeToHide(view: View): Boolean {
    val width = view.width
    val height = view.height
    if (width <= 0 || height <= 0) return false
    val metrics = view.resources.displayMetrics
    return width >= metrics.widthPixels * 0.92f && height >= metrics.heightPixels * 0.82f
}


internal fun InstagramHooks.getViewHolderItemView(holder: Any?): View? {
    if (holder == null) return null
    return runCatching {
        val field = holder.javaClass.getField("itemView")
        field.get(holder) as? View
    }.getOrNull()
}


internal fun InstagramHooks.hideConversationRow(textView: TextView) {
    val row = findConversationRowContainer(textView) ?: textView
    row.visibility = View.GONE
    row.alpha = 0f
    row.layoutParams?.let { params ->
        params.height = 0
        row.layoutParams = params
    }
}


internal fun InstagramHooks.findConversationRowContainer(start: View): View? {
    var current: View? = start
    repeat(10) {
        val active = current ?: return@repeat
        val parent = active.parent as? View ?: return active
        val parentId = resourceEntryName(parent).orEmpty()
        val parentClass = parent.javaClass.name
        if (parentId == "inbox_refreshable_thread_list_recyclerview" ||
            parentId == "target_thread_list" ||
            parentId == "existing_thread_recycler_view" ||
            parentClass.contains("RecyclerView") ||
            parentClass.contains("ListView")
        ) {
            return active
        }
        current = parent
    }
    return current
}


internal fun InstagramHooks.maybeCollectOrHideChatRow(textView: TextView, raw: String): Boolean {
    rememberCurrentDirectAccountNameIfAny(textView, raw)
    purgeDirectNoteTrayNameIfAny(textView, raw)
    if (!isDirectConversationNameTextView(textView)) return false
    val displayName = cleanChatName(raw)
    if (displayName.isBlank()) return false
    if (!isInboxConversationListView(textView) || isSearchSurface(textView)) return false
    if (!isDirectThreadNameView(textView) && !isPlausibleChatName(displayName)) return false

    scheduleDirectChatDatabaseSnapshot("direct_inbox", 1_500L)

    recordObservedDirectInboxChatName(displayName)
    recordKnownChatName(displayName)

    if (!state.enableHideChats) return false
    val hiddenNames = parseChatNameLines(state.hiddenChatNames).map { it.lowercase(Locale.US) }.toSet()
    if (hiddenNames.isEmpty() || displayName.lowercase(Locale.US) !in hiddenNames) return false
    hideConversationRow(textView)
    return true
}


internal fun InstagramHooks.rememberCurrentDirectAccountNameIfAny(textView: TextView, raw: String) {
    val ownName = resourceEntryName(textView).orEmpty().lowercase(Locale.US)
    if (ownName != "igds_action_bar_title") return
    if (!hasAncestorNamed(textView, "direct_inbox_action_bar", 6)) return
    val accountName = cleanChatName(raw).takeIf { isPlausibleChatName(it) } ?: return
    purgeKnownChatName(accountName, "direct_account_header")
}


internal fun InstagramHooks.purgeDirectNoteTrayNameIfAny(textView: TextView, raw: String) {
    if (!hasAncestorNamed(textView, "cf_hub_recycler_view", 8)) return
    val name = cleanChatName(raw).takeIf { isPlausibleChatName(it) } ?: return
    purgeKnownChatName(name, "direct_note_tray")
}


internal fun InstagramHooks.isDirectConversationNameTextView(textView: TextView): Boolean {
    val ownName = resourceEntryName(textView).orEmpty().lowercase(Locale.US)
    if (ownName == "ig_text" && hasAncestorNamed(textView, "igds_people_cell", 5)) return false
    if (hasAncestorNamed(textView, "direct_inbox_action_bar", 6)) return false
    if (hasAncestorNamed(textView, "cf_hub_recycler_view", 8)) return false
    if (hasAncestorNamed(textView, "igds_people_cell", 6)) return false
    if (ownName == "row_inbox_username") return hasAncestorNamed(textView, "row_inbox_container", 6)
    if (ownName == "thread_name" ||
        ownName == "thread_title" ||
        ownName == "direct_action_row_name" ||
        ownName == "direct_inbox_campaign_thread_name" ||
        ownName == "direct_unsupported_thread_name"
    ) {
        return hasAncestorNamed(textView, "inbox_refreshable_thread_list_recyclerview", 12) ||
            hasAncestorNamed(textView, "target_thread_list", 12) ||
            hasAncestorNamed(textView, "existing_thread_recycler_view", 12)
    }
    return false
}


internal fun InstagramHooks.hasAncestorNamed(view: View, name: String, maxDepth: Int): Boolean {
    var current: View? = view
    repeat(maxDepth) {
        val active = current ?: return false
        if (resourceEntryName(active).orEmpty().equals(name, ignoreCase = true)) return true
        current = active.parent as? View
    }
    return false
}


internal fun InstagramHooks.isPotentialDirectChatTextView(textView: TextView): Boolean {
    val ownName = resourceEntryName(textView).orEmpty().lowercase(Locale.US)
    if (ownName == "thread_name" ||
        ownName == "thread_title" ||
        ownName == "direct_action_row_name" ||
        ownName == "direct_inbox_campaign_thread_name" ||
        ownName == "direct_unsupported_thread_name" ||
        ownName.contains("direct") ||
        ownName.contains("inbox") ||
        ownName.contains("thread")
    ) return true
    var current = textView.parent as? View
    repeat(4) {
        val view = current ?: return@repeat
        val name = resourceEntryName(view).orEmpty().lowercase(Locale.US)
        val cls = view.javaClass.name.lowercase(Locale.US)
        if (name.contains("direct") || name.contains("inbox") || name.contains("thread") ||
            cls.contains("direct") || cls.contains("inbox") || cls.contains("thread")
        ) return true
        current = view.parent as? View
    }
    return false
}


internal fun InstagramHooks.purgeKnownChatName(displayName: String, reason: String) {
    val normalized = cleanChatName(displayName).lowercase(Locale.US)
    if (normalized.isBlank()) return
    var changed = false
    synchronized(knownChatNames) {
        if (knownChatNames.isEmpty()) knownChatNames.addAll(parseChatNameLines(state.knownChatNames))
        changed = knownChatNames.removeAll { it.lowercase(Locale.US) == normalized }
    }
    if (changed) {
        scheduleKnownChatNamesPersist()
        logInfo("Removed non-conversation Instagram Direct picker entry reason=$reason")
    }
}


internal fun InstagramHooks.recordObservedDirectInboxChatName(displayName: String) {
    val clean = cleanChatName(displayName).takeIf { isPlausibleChatName(it) } ?: return
    lastObservedDirectInboxChatNameMs = System.currentTimeMillis()
    synchronized(observedDirectInboxChatNames) {
        if (observedDirectInboxChatNames.none { it.equals(clean, ignoreCase = true) }) {
            observedDirectInboxChatNames += clean
        }
    }
    scheduleDirectChatPruneToObservedInbox()
}


internal fun InstagramHooks.scheduleDirectChatPruneToObservedInbox() {
    if (directChatPruneScheduled) return
    directChatPruneScheduled = true
    mainHandler.postDelayed({
        directChatPruneScheduled = false
        if (System.currentTimeMillis() - lastObservedDirectInboxChatNameMs < 2_000L) {
            scheduleDirectChatPruneToObservedInbox()
            return@postDelayed
        }
        pruneKnownChatNamesToObservedInbox()
    }, 3_000L)
}


internal fun InstagramHooks.pruneKnownChatNamesToObservedInbox() {
    collectVisibleDirectInboxRowNames(currentActivity?.window?.decorView)
    val observed = synchronized(observedDirectInboxChatNames) {
        observedDirectInboxChatNames.map { it.lowercase(Locale.US) }.toSet()
    }
    if (observed.size < 2) return
    val hidden = parseChatNameLines(state.hiddenChatNames).map { it.lowercase(Locale.US) }.toSet()
    var removed = 0
    synchronized(knownChatNames) {
        if (knownChatNames.isEmpty()) knownChatNames.addAll(parseChatNameLines(state.knownChatNames))
        removed = knownChatNames.count { name ->
            val key = name.lowercase(Locale.US)
            key !in observed && key !in hidden
        }
        if (removed > 0) knownChatNames.removeAll { name ->
            val key = name.lowercase(Locale.US)
            key !in observed && key !in hidden
        }
    }
    if (removed > 0) {
        scheduleKnownChatNamesPersist()
        logInfo("Pruned $removed non-visible Instagram Direct picker entries to match inbox rows")
    }
}


internal fun InstagramHooks.collectVisibleDirectInboxRowNames(root: View?) {
    if (root == null) return
    var visited = 0
    fun visit(view: View) {
        if (visited++ > 900 || view.visibility != View.VISIBLE) return
        if (view is TextView && isDirectConversationNameTextView(view)) {
            val name = cleanChatName(view.text?.toString().orEmpty())
            if (isPlausibleChatName(name)) {
                synchronized(observedDirectInboxChatNames) {
                    if (observedDirectInboxChatNames.none { it.equals(name, ignoreCase = true) }) {
                        observedDirectInboxChatNames += name
                    }
                }
            }
        }
        if (view is ViewGroup) {
            val count = view.childCount.coerceAtMost(120)
            for (i in 0 until count) visit(view.getChildAt(i))
        }
    }
    visit(root)
}


internal fun InstagramHooks.recordKnownChatName(displayName: String) {
    val normalized = cleanChatName(displayName).lowercase(Locale.US)
    if (normalized.isBlank()) return
    synchronized(knownChatNames) {
        if (knownChatNames.isEmpty()) knownChatNames.addAll(parseChatNameLines(state.knownChatNames))
        if (knownChatNames.any { it.lowercase(Locale.US) == normalized }) return
        knownChatNames += displayName
        scheduleKnownChatNamesPersist()
        logInfo("Collected Instagram Direct chat for picker: $displayName")
    }
}


internal fun InstagramHooks.scheduleKnownChatNamesPersist() {
    if (knownChatNamesPersistScheduled) return
    knownChatNamesPersistScheduled = true
    mainHandler.postDelayed({
        val snapshot = synchronized(knownChatNames) { knownChatNames.joinToString("\n") }
        knownChatNamesPersistScheduled = false
        persistStringFeatureUpdate("knownChatNames", snapshot)
    }, 1_000L)
}


internal fun InstagramHooks.scheduleDirectChatDatabaseSnapshot(reason: String, delayMs: Long = 0L) {
    if (!state.enableHideChats) return
    val now = System.currentTimeMillis()
    if (directChatDatabaseSnapshotScheduled) return
    if (!reason.startsWith("direct_") &&
        now - lastDirectChatDatabaseSnapshotMs < 10 * 60_000L &&
        lastDirectChatDatabaseSnapshotSource == "database"
    ) return
    directChatDatabaseSnapshotScheduled = true
    mainHandler.postDelayed({
        Thread({
            try {
                val names = snapshotDirectChatNamesFromDatabases()
                lastDirectChatDatabaseSnapshotMs = System.currentTimeMillis()
                if (names.isNotEmpty()) {
                    lastDirectChatDatabaseSnapshotSource = "database"
                    mergeKnownChatNames(names)
                    logInfo("Instagram Direct chat database snapshot collected ${names.size} names reason=$reason")
                } else {
                    lastDirectChatDatabaseSnapshotSource = "empty"
                    logInfo("Instagram Direct chat database snapshot found no names reason=$reason")
                }
            } finally {
                directChatDatabaseSnapshotScheduled = false
            }
        }, "Purrfect-InstagramDirectDbSnapshot").start()
    }, delayMs)
}


internal fun InstagramHooks.mergeKnownChatNames(names: Collection<String>) {
    val cleanNames = names.map(::cleanChatName)
        .filter(::isPlausibleChatName)
        .distinctBy { it.lowercase(Locale.US) }
    if (cleanNames.isEmpty()) return
    var changed = false
    synchronized(knownChatNames) {
        if (knownChatNames.isEmpty()) knownChatNames.addAll(parseChatNameLines(state.knownChatNames))
        cleanNames.forEach { name ->
            if (knownChatNames.none { it.equals(name, ignoreCase = true) }) {
                knownChatNames += name
                changed = true
            }
        }
    }
    if (changed) scheduleKnownChatNamesPersist()
}


internal fun InstagramHooks.maybeCollectDirectChatNamesFromStorageWrite(table: String, values: ContentValues?) {
    if (values == null || values.size() == 0) return
    val keys = values.keySet().map { it.toString() }
    if (!looksLikeDirectChatStorage(table, keys)) return
    val names = keys.mapNotNull { key ->
        if (!looksLikeDirectChatNameColumn(key)) return@mapNotNull null
        values.getAsString(key)?.let(::cleanChatName)?.takeIf(::isPlausibleChatName)
    }.distinctBy { it.lowercase(Locale.US) }
    if (names.isEmpty()) return
    mergeKnownChatNames(names)
    logInfo("Collected Instagram Direct chats from SQLite write: count=${names.size} table=$table")
}


internal fun InstagramHooks.looksLikeDirectChatStorage(table: String, keys: Collection<String>): Boolean {
    val lowerTable = table.lowercase(Locale.US)
    if (lowerTable.contains("direct") ||
        lowerTable.contains("inbox") ||
        lowerTable.contains("thread") ||
        lowerTable.contains("conversation") ||
        lowerTable.contains("recipient") ||
        lowerTable.contains("participant")
    ) return true
    return keys.any { key ->
        val lower = key.lowercase(Locale.US)
        lower.contains("direct") ||
            lower.contains("thread") ||
            lower.contains("conversation") ||
            lower.contains("recipient") ||
            lower.contains("participant")
    }
}


internal fun InstagramHooks.looksLikeDirectChatNameColumn(column: String): Boolean {
    val lower = column.lowercase(Locale.US)
    return lower == "username" ||
        lower == "user_name" ||
        lower == "full_name" ||
        lower == "display_name" ||
        lower == "thread_title" ||
        lower == "thread_name" ||
        lower == "conversation_title" ||
        lower == "conversation_name" ||
        lower == "recipient_name" ||
        lower == "participant_name" ||
        lower.endsWith("_username") ||
        lower.endsWith("_full_name")
}


internal fun InstagramHooks.snapshotDirectChatNamesFromDatabases(): List<String> {
    val dbDir = androidContext.getDatabasePath("purrfect-probe").parentFile ?: return emptyList()
    val files = dbDir.listFiles().orEmpty()
        .filter { file ->
            file.isFile &&
                !file.name.endsWith("-wal") &&
                !file.name.endsWith("-shm") &&
                !file.name.endsWith("-journal") &&
                file.length() > 0L
        }
        .sortedByDescending { file -> if (file.name.contains("direct", ignoreCase = true) || file.name.contains("thread", ignoreCase = true)) 1 else 0 }
        .take(24)
    val result = linkedSetOf<String>()
    files.forEach { file ->
        if (result.size >= 250) return@forEach
        scanDirectChatDatabaseFile(file, result)
    }
    return result.toList()
}


internal fun InstagramHooks.scanDirectChatDatabaseFile(file: File, out: MutableSet<String>) {
    val db = runCatching {
        SQLiteDatabase.openDatabase(file.absolutePath, null, SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS)
    }.getOrElse { return }
    try {
        val tables = mutableListOf<String>()
        db.rawQuery("SELECT name FROM sqlite_master WHERE type='table'", null).use { cursor ->
            while (cursor.moveToNext()) cursor.getStringOrNullSafe("name")?.let { tables += it }
        }
        var schemaLogBudget = 18
        tables.take(220).forEach { table ->
            if (out.size >= 250) return@forEach
            schemaLogBudget = scanDirectChatTable(db, file.name, table, out, schemaLogBudget)
        }
    } catch (t: Throwable) {
        logError("Failed scanning Instagram Direct database ${file.name}", t)
    } finally {
        runCatching { db.close() }
    }
}


internal fun InstagramHooks.scanDirectChatTable(
    db: SQLiteDatabase,
    dbName: String,
    table: String,
    out: MutableSet<String>,
    schemaLogBudget: Int
): Int {
    var remainingSchemaLogs = schemaLogBudget
    val columns = tableColumns(db, table)
    if (columns.isEmpty()) return remainingSchemaLogs
    val lowerTable = table.lowercase(Locale.US)
    val lowerColumns = columns.map { it.lowercase(Locale.US) }
    val sourceLooksDirect = lowerTable.contains("direct") ||
        lowerTable.contains("inbox") ||
        lowerTable.contains("thread") ||
        lowerTable.contains("conversation") ||
        lowerTable.contains("recipient") ||
        lowerTable.contains("participant") ||
        lowerColumns.any { column ->
            column.contains("thread") ||
                column.contains("conversation") ||
                column.contains("recipient") ||
                column.contains("participant") ||
                column.contains("direct")
        }
    if (!sourceLooksDirect) return remainingSchemaLogs
    val nameColumns = columns.filter { column ->
        looksLikeDirectChatNameColumn(column)
    }.take(8)
    val payloadColumns = columns.filter { column ->
        looksLikeDirectChatPayloadColumn(column) && column !in nameColumns
    }.take(6)
    if (remainingSchemaLogs > 0 && (nameColumns.isNotEmpty() || payloadColumns.isNotEmpty())) {
        logInfo(
            "Instagram Direct DB candidate db=$dbName table=$table " +
                "nameColumns=${nameColumns.joinToString("|")} payloadColumns=${payloadColumns.joinToString("|")}"
        )
        remainingSchemaLogs--
    }
    val trustedInboxSource = isTrustedDirectInboxDatabaseSource(dbName, table)
    if (!trustedInboxSource) return remainingSchemaLogs
    val scanColumns = (nameColumns + payloadColumns).distinct()
    if (scanColumns.isEmpty()) return remainingSchemaLogs
    val quotedTable = quoteSqlIdentifier(table)
    val projection = scanColumns.joinToString(",") { quoteSqlIdentifier(it) }
    runCatching {
        db.rawQuery("SELECT $projection FROM $quotedTable LIMIT 600", null).use { cursor ->
            while (cursor.moveToNext() && out.size < 250) {
                nameColumns.indices.forEach { index ->
                    val value = cursor.getStringOrNull(index)?.let(::cleanChatName) ?: return@forEach
                    if (isPlausibleChatName(value)) out += value
                }
                payloadColumns.indices.forEach { payloadIndex ->
                    val index = nameColumns.size + payloadIndex
                    val payload = cursor.getStringOrNull(index) ?: return@forEach
                    extractDirectChatNamesFromPayload(payload).forEach { out += it }
                }
            }
        }
    }
    return remainingSchemaLogs
}


internal fun InstagramHooks.isTrustedDirectInboxDatabaseSource(dbName: String, table: String): Boolean {
    val source = "${dbName.lowercase(Locale.US)} ${table.lowercase(Locale.US)}"
    if (source.contains("ranked") ||
        source.contains("call_") ||
        source.contains("call-") ||
        source.contains("recipient") ||
        source.contains("user_model") ||
        source.contains("media_key") ||
        source.contains("crypto") ||
        source.contains("incoming_db") ||
        source.contains("pending") ||
        source.contains("message_persistence") ||
        source.contains("deleted_message") ||
        source.contains("sequence")
    ) return false
    return source.contains("direct") &&
        (source.contains("inbox") || source.contains("thread") || source.contains("conversation")) &&
        !source.contains("suggest")
}


internal fun InstagramHooks.looksLikeDirectChatPayloadColumn(column: String): Boolean {
    val lower = column.lowercase(Locale.US)
    return lower.contains("json") ||
        lower.contains("data") ||
        lower.contains("payload") ||
        lower.contains("blob") ||
        lower.contains("serialized") ||
        lower.contains("value") ||
        lower.contains("response")
}


internal fun InstagramHooks.extractDirectChatNamesFromPayload(payload: String): List<String> {
    if (payload.length < 8 || payload.length > 250_000) return emptyList()
    val readable = payload.replace("\\\"", "\"")
    val names = linkedSetOf<String>()
    Regex(
        "\"(?:username|user_name|full_name|display_name|thread_title|thread_name|conversation_title|conversation_name|recipient_name|participant_name)\"\\s*:\\s*\"([^\"\\\\]{2,120})\""
    ).findAll(readable).forEach { match ->
        val value = cleanChatName(match.groupValues.getOrNull(1).orEmpty())
        if (isPlausibleChatName(value)) names += value
    }
    return names.toList()
}


internal fun InstagramHooks.tableColumns(db: SQLiteDatabase, table: String): List<String> {
    return runCatching {
        val columns = mutableListOf<String>()
        db.rawQuery("PRAGMA table_info(${quoteSqlIdentifier(table)})", null).use { cursor ->
            while (cursor.moveToNext()) cursor.getStringOrNullSafe("name")?.let { columns += it }
        }
        columns
    }.getOrDefault(emptyList())
}


internal fun InstagramHooks.quoteSqlIdentifier(value: String): String {
    return "\"" + value.replace("\"", "\"\"") + "\""
}


internal fun Cursor.getStringOrNull(index: Int): String? {
    if (index < 0 || index >= columnCount || isNull(index)) return null
    return runCatching { getString(index) }.getOrNull()
}


internal fun Cursor.getStringOrNullSafe(column: String): String? {
    return getStringOrNull(getColumnIndex(column))
}


internal fun InstagramHooks.isDirectThreadNameView(textView: TextView): Boolean {
    return when (resourceEntryName(textView).orEmpty()) {
        "thread_name",
        "thread_title",
        "direct_action_row_name",
        "direct_inbox_campaign_thread_name",
        "direct_unsupported_thread_name",
        "meta_ai_voice_thread_name" -> true
        else -> false
    }
}


internal fun InstagramHooks.isInboxConversationListView(view: View): Boolean {
    var current: View? = view
    repeat(12) {
        val id = current?.let { resourceEntryName(it) }.orEmpty()
        if (id == "inbox_refreshable_thread_list_recyclerview" ||
            id == "thread_list_container" ||
            id == "target_thread_list" ||
            id == "existing_thread_recycler_view" ||
            id == "direct_inbox_action_bar"
        ) return true
        current = current?.parent as? View
    }
    return false
}


internal fun InstagramHooks.isSearchSurface(view: View): Boolean {
    if (hasActiveSearchInput(view.rootView ?: view)) return true
    var current: View? = view
    repeat(12) {
        val id = current?.let { resourceEntryName(it) }.orEmpty().lowercase(Locale.US)
        val cls = current?.javaClass?.name.orEmpty().lowercase(Locale.US)
        if (id.contains("search") || cls.contains("search")) return true
        current = current?.parent as? View
    }
    return false
}


internal fun InstagramHooks.hasActiveSearchInput(view: View?): Boolean {
    if (view == null || view.visibility != View.VISIBLE) return false
    val id = resourceEntryName(view).orEmpty().lowercase(Locale.US)
    if ((id.contains("search") || id.contains("target_thread_search")) &&
        view is EditText &&
        (view.hasFocus() || (view.text?.isNotEmpty() == true))
    ) return true
    if (view is ViewGroup) {
        val count = view.childCount.coerceAtMost(120)
        for (i in 0 until count) {
            if (hasActiveSearchInput(view.getChildAt(i))) return true
        }
    }
    return false
}


internal fun InstagramHooks.isPlausibleChatName(value: String): Boolean {
    val clean = cleanChatName(value)
    if (clean.length !in 2..80) return false
    val lower = clean.lowercase(Locale.US)
    if (lower.contains("sent ") ||
        lower.contains("you:") ||
        lower.contains("seen") ||
        lower.contains("active") ||
        lower.contains("typing") ||
        lower.contains("replied") ||
        lower.contains("liked") ||
        lower.contains("shared") ||
        lower.contains("turned on disappearing messages") ||
        lower.contains("turned off disappearing messages") ||
        lower.contains(" ·") ||
        lower.contains("·") ||
        timeAgoPattern.matches(lower) ||
        isoDatePattern.matches(lower) ||
        timeOfDayPattern.matches(lower) ||
        lower.endsWith("...") ||
        lower.endsWith("…") ||
        lower == "notes" ||
        lower == "note" ||
        lower == "your note" ||
        lower == "add note" ||
        lower == "map" ||
        lower == "play" ||
        lower == "just curious" ||
        lower == "inspo needed" ||
        lower == "start your first note" ||
        lower == "try sharing a song" ||
        lower == "make this space yours" ||
        lower == "ask friends anything" ||
        lower == "your thoughts go here" ||
        lower == "can't decide" ||
        lower == "obsessed with" ||
        lower == "ready for" ||
        lower == "today's vibe" ||
        lower == "unpopular opinion" ||
        lower == "central park" ||
        lower == "civic center" ||
        lower == "rabindra sarovar" ||
        lower == "reply?" ||
        lower == "reply" ||
        lower == "requests" ||
        lower == "messages"
    ) return false
    return true
}


internal fun InstagramHooks.parseChatNameLines(raw: String): List<String> {
    if (raw.isBlank()) return emptyList()
    return raw.split('\n', ',')
        .map { cleanChatName(it) }
        .filter { isPlausibleChatName(it) }
        .distinctBy { it.lowercase(Locale.US) }
}


internal fun InstagramHooks.cleanChatName(value: String): String = value
    .replace('\n', ' ')
    .replace('\u00A0', ' ')
    .replace("Â", "")
    .trim()
    .trim('\u200e', '\u200f', ' ')


internal fun InstagramHooks.matchesHiddenSelector(view: View): Boolean {
    val rules = hiddenUiRules()
    if (rules.selectors.isEmpty()) return false
    if (view.javaClass.name !in rules.selectorLeafClasses) return false
    return rules.selectors.any { selector -> selectorMatches(view, selector) }
}


internal fun InstagramHooks.installNavigationNativeTabFactoryHook() {
    runSafe("Navigation native tab factory hook") {
        val candidates = linkedSetOf<Class<*>>()
        runCatching { Class.forName("com.instagram.mainactivity.InstagramMainActivity", false, appClassLoader) }
            .getOrNull()
            ?.let(candidates::add)
        if (candidates.isEmpty()) {
            listOf("InstagramMainActivity.createTabButton(", "feed_tab", "clips_tab").forEach { marker ->
                dexBridge.findClassNamesUsingStrings(marker).forEach { className ->
                    runCatching { Class.forName(className, false, appClassLoader) }.getOrNull()?.let(candidates::add)
                }
            }
        }
        var hooked = 0
        candidates.forEach { cls ->
            cls.declaredMethods.filter(::looksLikeNavigationTabFactory).forEach { method ->
                val signature = "${method.declaringClass.name}.${method.name}:navigation_native_tab_factory"
                if (!hookedDexMethods.add(signature)) return@forEach
                method.isAccessible = true
                XposedBridge.hookMethod(
                    method,
                    object : XC_MethodHook() {
                        override fun afterHookedMethod(param: MethodHookParam<*>) {
                            val tabView = param.result as? View ?: return
                            val enumArg = findNavigationTabEnumArg(param.args)
                            val key = inferNavigationTabKey(tabView, -1, -1) ?: mapNavigationTabEnum(enumArg) ?: return
                            nativeNavigationTabKeys[tabView] = key
                            navigationObservedTabKeys += key
                            applySingleNavigationTabVisibility(tabView, key)
                            val parent = findViewGroupArg(param.args) ?: tabView.parent as? ViewGroup
                            if (parent != null) {
                                nativeNavigationTabBars += parent
                                listOf(0L, 96L, 420L).forEach { delay ->
                                    mainHandler.postDelayed({
                                        applyNavigationTabBar(parent)
                                        (findActivity(parent.context) ?: currentActivity)?.let { clickDefaultNavigationTab(it) }
                                    }, delay)
                                }
                            }
                            maybeClickDefaultNavigationTab(tabView, key)
                            mainHandler.post { applyNearNativeNavigationTab(tabView) }
                            mainHandler.postDelayed({ applyNearNativeNavigationTab(tabView) }, 160L)
                        }
                    }
                )
                hooked++
            }
        }
        logInfo("Installed native navigation tab factories=$hooked classes=${candidates.size}")
    }
}


internal fun InstagramHooks.looksLikeNavigationTabFactory(method: Method): Boolean {
    if (!View::class.java.isAssignableFrom(method.returnType) || method.parameterTypes.size < 3) return false
    val hasViewGroup = method.parameterTypes.any { ViewGroup::class.java.isAssignableFrom(it) }
    val hasEnumish = method.parameterTypes.any { type ->
        val name = type.name.lowercase(Locale.US)
        type.isEnum || name.contains("enumc") || name.contains("tab") || name.contains("76162") || name.contains("2rs")
    }
    val owner = "${method.declaringClass.name} ${method.name}".lowercase(Locale.US)
    return hasViewGroup && (hasEnumish || owner.contains("instagrammainactivity"))
}


internal fun InstagramHooks.findNavigationTabEnumArg(args: Array<Any?>?): Any? {
    args?.forEach { arg ->
        if (arg == null || arg is Context || arg is View || arg is ViewGroup) return@forEach
        val desc = describeNavigationTabEnum(arg)
        if (desc.length <= 320 &&
            (mapNavigationTabEnum(arg) != null || desc.contains("fragment_") ||
                desc.contains("_tab") || desc.contains("direct_inbox") || desc.contains("clips"))
        ) return arg
    }
    return null
}


internal fun InstagramHooks.findViewGroupArg(args: Array<Any?>?): ViewGroup? = args?.firstOrNull { it is ViewGroup } as? ViewGroup


internal fun InstagramHooks.applyNearNativeNavigationTab(tabView: View) {
    val bar = findNativeNavigationSiblingBar(tabView) ?: return
    nativeNavigationTabBars += bar
    applyNavigationTabBar(bar)
    (findActivity(bar.context) ?: currentActivity)?.let { clickDefaultNavigationTab(it) }
}


internal fun InstagramHooks.findNativeNavigationSiblingBar(tabView: View): ViewGroup? {
    var current: View? = tabView
    var best: ViewGroup? = null
    repeat(10) {
        val group = current as? ViewGroup
        if (group != null) {
            val nativeCount = countNativeNavigationTabs(group, 0)
            val tabs = directNavigationTabChildren(group)
            if (nativeCount >= 3 || tabs.count { it.key != null } >= 3) {
                best = group
                if (tabs.size in 3..8) return best
            }
        }
        current = current?.parent as? View
    }
    return best
}


internal fun InstagramHooks.countNativeNavigationTabs(view: View, depth: Int): Int {
    if (depth > 9) return 0
    var count = if (nativeNavigationTabKeys.containsKey(view)) 1 else 0
    if (view is ViewGroup) {
        for (index in 0 until view.childCount) count += countNativeNavigationTabs(view.getChildAt(index), depth + 1)
    }
    return count
}


internal fun InstagramHooks.mapNavigationTabEnum(value: Any?): String? {
    val desc = describeNavigationTabEnum(value)
    if (desc.isBlank() || desc.length > 500 || (desc.contains("activity_task") && desc.contains("window"))) return null
    return when {
        desc.contains("direct") || desc.contains("inbox") || desc.contains("messenger") -> "direct"
        desc.contains("clips") || desc.contains("reels") || desc.contains("reel") -> "reels"
        desc.contains("search") || desc.contains("explore") -> "search"
        desc.contains("profile") || desc.contains("account") -> "profile"
        desc.contains("creation") || desc.contains("share") || desc.contains("gallery_camera") ||
            desc.contains("new_post") || desc.contains("camera") -> "create"
        desc.contains("shopping") || desc.contains("shop") -> "shop"
        desc.contains("feed_switcher") || desc.contains("fragment_feed") || desc.contains("feed_tab") || desc.contains("feed") -> "home"
        else -> null
    }
}


internal fun InstagramHooks.describeNavigationTabEnum(value: Any?): String {
    if (value == null) return ""
    val output = StringBuilder(value.toString())
    runCatching { value.javaClass.getMethod("name").invoke(value)?.let { output.append(' ').append(it) } }
    var cls: Class<*>? = value.javaClass
    while (cls != null && cls != Any::class.java) {
        cls.declaredFields.forEach { field ->
            if (field.type != String::class.java || Modifier.isStatic(field.modifiers)) return@forEach
            runCatching {
                field.isAccessible = true
                field.get(value)?.let { output.append(' ').append(it) }
            }
        }
        cls = cls.superclass
    }
    return output.toString().lowercase(Locale.US)
}


internal fun InstagramHooks.applyMonetThemeToView(view: View) {
    if (!monetActive() || !isInstagramView(view)) return
    recolorMonetView(view)
    if (view is TextView) handleMonetTextSignal(view)
}


internal fun InstagramHooks.applyMonetToActivity(activity: Activity) {
    if (!monetActiveActivity(activity)) return
    val palette = monetPalette() ?: return
    activity.window?.let { window ->
        applyMonetSystemBars(window, palette)
        val decor = window.decorView
        decor.post { applyMonetSystemBars(window, palette) }
        decor.postDelayed({ applyMonetSystemBars(window, palette) }, 80L)
        decor.postDelayed({ applyMonetSystemBars(window, palette) }, 250L)
    }
}


internal fun InstagramHooks.applyMonetSystemBars(window: Window, palette: MonetPalette) {
    window.statusBarColor = palette.surface
    window.navigationBarColor = palette.surface
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        window.navigationBarDividerColor = palette.outline
    }
    val decor = window.decorView
    var flags = decor.systemUiVisibility
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
        flags = if (palette.light) flags or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
        else flags and View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR.inv()
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        flags = if (palette.light) flags or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        else flags and View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR.inv()
    }
    decor.systemUiVisibility = flags
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        val mask = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
            android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        val appearance = if (palette.light) mask else 0
        window.insetsController?.setSystemBarsAppearance(appearance, mask)
    }
}


internal fun InstagramHooks.handleMonetTextSignal(textView: TextView) {
    val palette = monetPalette() ?: return
    if (!isInstagramView(textView)) return
    if (isPrimaryActionText(textView)) {
        textView.setTextColor(monetReadableOn(palette.primary))
        findPrimaryActionTarget(textView)?.let { tintOrPaintMonetBackground(it, palette.primary, roundedFallback = false, allowMissing = false) }
        return
    }
    val descriptor = monetViewDescriptor(textView)
    if (isSearchPromptText(textView) || isSearchSurfaceRole(textView, descriptor) || isCommentTextSignal(textView) ||
        isNotificationTextSignal(textView) || isDiscoveryTextSignal(textView)
    ) {
        var current: View? = textView
        var depth = 0
        while (current != null && depth++ < 5) {
            val name = monetViewDescriptor(current)
            if (isSearchContainer(current, name) || isSurfaceViewName(name) || isSurfaceContainerName(name) ||
                isElevatedViewName(name) || isUtilitySurface(current, name, drawableDefaultColor(current.background) ?: palette.surface)
            ) {
                tintOrPaintMonetBackground(
                    current,
                    if (isElevatedViewName(name) || isSearchContainer(current, name)) palette.surfaceElevated else palette.surfaceContainer,
                    roundedFallback = isRoundedSurfaceName(name),
                    allowMissing = true
                )
            }
            current = current.parent as? View
        }
    }
}


internal fun InstagramHooks.recolorMonetView(view: View) {
    val palette = monetPalette() ?: return
    val name = monetViewDescriptor(view)
    if (isMediaScoped(name) || isMediaViewName(name) || isDirectThreadBodySurface(name) || isTransientDirectOverlay(name)) return
    val backgroundColor = drawableDefaultColor(view.background)
    when {
        view is TextView && isPrimaryActionText(view) -> handleMonetTextSignal(view)
        backgroundColor != null && isInsetSpacerCandidate(view, backgroundColor) ->
            tintOrPaintMonetBackground(view, palette.surfaceContainer, roundedFallback = false, allowMissing = true)
        isButtonLikeView(view, name) || isAccentViewName(name) ->
            tintOrPaintMonetBackground(view, palette.primary, roundedFallback = false, allowMissing = false)
        isElevatedViewName(name) ->
            tintOrPaintMonetBackground(view, palette.surfaceElevated, roundedFallback = isRoundedSurfaceName(name), allowMissing = true)
        isSearchSurfaceRole(view, name) || isSearchContainer(view, name) ->
            tintOrPaintMonetBackground(view, palette.surfaceElevated, roundedFallback = true, allowMissing = true)
        isCommentSurfaceName(name) || isNotificationScreenSurface(view, name) ->
            tintOrPaintMonetBackground(view, palette.surfaceContainer, roundedFallback = isRoundedSurfaceName(name), allowMissing = true)
        backgroundColor != null && isUtilitySurface(view, name, backgroundColor) ->
            tintOrPaintMonetBackground(view, palette.surfaceContainer, roundedFallback = shouldRoundUtilitySurface(view, name), allowMissing = true)
        isSurfaceViewName(name) || isAnonymousNeutralPanel(view, name) ->
            tintOrPaintMonetBackground(view, palette.surfaceContainer, roundedFallback = false, allowMissing = shouldPaintMissingBackground(view, name))
        backgroundColor != null && isSafeNeutralContainer(view, name, backgroundColor) ->
            tintOrPaintMonetBackground(view, palette.surfaceContainer, roundedFallback = false, allowMissing = true)
    }
}


internal fun InstagramHooks.recolorMonetAssignedBackground(view: View, drawable: Drawable?) {
    if (drawable == null || !isInstagramView(view)) return
    val color = drawableDefaultColor(drawable)
    val name = monetViewDescriptor(view)
    val actionRole = isPrimaryActionRole(view, name)
    val searchRole = isSearchSurfaceRole(view, name)
    if (color != null && !isNeutralColor(color) && colorForKnownInstagramBlue(color) == null && !actionRole && !searchRole) return
    if (isMediaScoped(name) || isMediaViewName(name) || isDirectThreadBodySurface(name) || isTransientDirectOverlay(name)) return
    if (drawable is ColorDrawable || drawable is GradientDrawable || actionRole || searchRole ||
        isAccentViewName(name) || isElevatedViewName(name) || isSurfaceViewName(name)
    ) {
        recolorMonetView(view)
        if (view.width <= 0 || view.height <= 0) view.post { recolorMonetView(view) }
    }
}


internal fun InstagramHooks.tintOrPaintMonetBackground(view: View?, color: Int, roundedFallback: Boolean, allowMissing: Boolean) {
    if (view == null || !isInstagramView(view)) return
    val marker = monetBackgroundMarker(color, roundedFallback)
    if (monetAppliedBackgrounds[view] == marker && view.background != null) return
    val background = view.background
    var changed = false
    runCatching {
        when (background) {
            is ColorDrawable -> {
                background.mutate()
                background.color = color
                view.invalidate()
                changed = true
            }
            is GradientDrawable -> {
                background.mutate()
                background.setColor(color)
                view.invalidate()
                changed = true
            }
            null -> {
                if (allowMissing && view is ViewGroup) {
                    view.background = if (roundedFallback) roundedMonetBackground(view, color) else ColorDrawable(color)
                    changed = true
                }
            }
            else -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                    view.backgroundTintList = ColorStateList.valueOf(color)
                    changed = true
                }
            }
        }
    }
    if (changed) monetAppliedBackgrounds[view] = marker
}


internal fun InstagramHooks.clearMonetAppliedBackground(view: View) {
    monetAppliedBackgrounds.remove(view)
}


internal fun InstagramHooks.monetBackgroundMarker(color: Int, roundedFallback: Boolean): Int {
    return color xor if (roundedFallback) 0x40000000 else 0
}


internal fun InstagramHooks.monetBackgroundColorForView(view: View, original: Int): Int? {
    if (!isInstagramView(view)) return null
    val palette = monetPalette() ?: return null
    val knownBlue = colorForKnownInstagramBlue(original) != null
    val name = monetViewDescriptor(view)
    val actionRole = isPrimaryActionRole(view, name)
    val searchRole = isSearchSurfaceRole(view, name)
    if (!knownBlue && !isNeutralColor(original) && !actionRole && !searchRole) return null
    if (isMediaScoped(name) || isMediaViewName(name) || isDirectThreadBodySurface(name) || isTransientDirectOverlay(name)) return null
    if (isReelsScopedAction(view, name) && actionRole) return null
    if (isInsetSpacerCandidate(view, original)) return withOriginalAlpha(palette.surfaceContainer, original)
    if (actionRole || isAccentViewName(name)) return colorForKnownInstagramBlue(original) ?: withOriginalAlpha(palette.primary, original)
    if (searchRole || (isSearchContainer(view, name) && isNeutralColor(original))) return withOriginalAlpha(palette.surfaceElevated, original)
    if (isElevatedViewName(name) && isNeutralColor(original)) return withOriginalAlpha(palette.surfaceElevated, original)
    if (isUtilitySurface(view, name, original)) return withOriginalAlpha(palette.surfaceContainer, original)
    if ((isSurfaceViewName(name) || isAnonymousNeutralPanel(view, name)) && isNeutralColor(original)) return withOriginalAlpha(palette.surfaceContainer, original)
    if (isSafeNeutralContainer(view, name, original)) return withOriginalAlpha(palette.surfaceContainer, original)
    return null
}


internal fun InstagramHooks.monetBackgroundTintForView(view: View, original: ColorStateList): ColorStateList? {
    return monetBackgroundColorForView(view, original.defaultColor)?.let { ColorStateList.valueOf(it) }
}


internal fun InstagramHooks.monetColorForTypedValue(resources: Resources, value: TypedValue?, original: Int): Int? {
    return value?.resourceId?.takeIf { it != 0 }?.let { monetColorForResource(resources, it, original) }
}


internal fun InstagramHooks.monetColorForResource(resources: Resources, resId: Int, original: Int?): Int? {
    if (!isInstagramResource(resources, resId)) return null
    return monetColorForName(resourceEntryName(resources, resId), original)
}


internal fun InstagramHooks.monetColorForThemeAttr(attrName: String?, original: Int?): Int? {
    val palette = monetPalette() ?: return null
    val name = normalized(attrName)
    if (isMediaScoped(name)) return null
    return when {
        isAccentAttr(name) -> withOriginalAlpha(palette.primary, original)
        isAccentContainerAttr(name) -> withOriginalAlpha(palette.primaryContainer, original)
        isElevatedAttr(name) -> withOriginalAlpha(palette.surfaceElevated, original)
        isSurfaceContainerAttr(name) -> withOriginalAlpha(palette.surfaceContainer, original)
        isSurfaceAttr(name) -> withOriginalAlpha(palette.surface, original)
        isOutlineAttr(name) -> withOriginalAlpha(palette.outline, original)
        else -> null
    }
}


internal fun InstagramHooks.monetColorForName(resourceName: String?, original: Int?): Int? {
    val palette = monetPalette() ?: return null
    val name = normalized(resourceName)
    if (name.isBlank() || isMediaScoped(name)) return null
    return when {
        isAccentName(name) -> withOriginalAlpha(palette.primary, original)
        isAccentContainerName(name) -> withOriginalAlpha(palette.primaryContainer, original)
        isElevatedName(name) -> withOriginalAlpha(palette.surfaceElevated, original)
        isSurfaceContainerName(name) -> withOriginalAlpha(palette.surfaceContainer, original)
        isSurfaceName(name) -> withOriginalAlpha(palette.surface, original)
        isOutlineName(name) -> withOriginalAlpha(palette.outline, original)
        else -> null
    }
}


internal fun InstagramHooks.monetColorStateListForName(resourceName: String?, original: ColorStateList?): ColorStateList? {
    val color = monetColorForName(resourceName, original?.defaultColor) ?: return null
    val name = normalized(resourceName)
    if (!isAccentName(name) && !isAccentContainerName(name)) return ColorStateList.valueOf(color)
    val palette = monetPalette() ?: return ColorStateList.valueOf(color)
    val disabled = withAlpha(color, 0x61)
    return ColorStateList(
        arrayOf(
            intArrayOf(android.R.attr.state_enabled, android.R.attr.state_checked),
            intArrayOf(android.R.attr.state_enabled, android.R.attr.state_pressed),
            intArrayOf(-android.R.attr.state_enabled),
            intArrayOf()
        ),
        intArrayOf(palette.primary, palette.primaryStrong, disabled, color)
    )
}


internal fun InstagramHooks.monetShapeColorReplacement(color: Int, palette: MonetPalette): Int? {
    if (Color.alpha(color) < 0xc0 || !isNeutralColor(color)) return null
    return withOriginalAlpha(palette.surfaceContainer, color)
}


internal fun InstagramHooks.refreshMonetPalette(context: Context?) {
    context ?: return
    monetPalette = MonetPalette.from(context)
    monetAppliedBackgrounds.clear()
}


internal fun InstagramHooks.monetPalette(): MonetPalette? {
    monetPalette?.let { return it }
    refreshMonetPalette(currentActivity ?: androidContext)
    return monetPalette
}


internal fun InstagramHooks.monetActive(): Boolean = false


internal fun InstagramHooks.monetActiveActivity(activity: Activity?): Boolean {
    return false
}


internal fun InstagramHooks.monetReadableOn(color: Int): Int {
    return if (luminance(color) > 0.62) Color.BLACK else Color.WHITE
}


internal fun InstagramHooks.roundedMonetBackground(view: View, color: Int): GradientDrawable {
    return GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        setColor(color)
        cornerRadius = if (view.height in 1..dp(view, 56)) maxOf(dp(view, 8).toFloat(), view.height / 2f) else dp(view, 8).toFloat()
    }
}


internal fun InstagramHooks.drawableDefaultColor(drawable: Drawable?): Int? {
    return when (drawable) {
        is ColorDrawable -> drawable.color
        else -> null
    }
}


internal fun InstagramHooks.isColorValue(value: TypedValue?): Boolean {
    return value != null && value.type >= TypedValue.TYPE_FIRST_COLOR_INT && value.type <= TypedValue.TYPE_LAST_COLOR_INT
}


internal fun InstagramHooks.isInstagramResource(resources: Resources, resId: Int): Boolean {
    if (resId <= 0x00FFFFFF) return false
    return runCatching { isSupportedInstagramPackage(resources.getResourcePackageName(resId)) }.getOrDefault(false)
}


internal fun InstagramHooks.isInstagramView(view: View?): Boolean {
    view ?: return false
    return isSupportedInstagramPackage(view.context?.packageName)
}


internal fun InstagramHooks.isSupportedInstagramPackage(packageName: String?): Boolean {
    packageName ?: return false
    if (packageName in Constants.INSTAGRAM_PACKAGE_NAMES) return true
    val lower = packageName.lowercase(Locale.US)
    return lower.contains("insta") || lower == "cc.honista.app"
}


internal fun InstagramHooks.instagramResourceId(context: Context?, name: String): Int {
    val ctx = context ?: return 0
    val pkg = ctx.packageName
    val key = "$pkg:id:$name"
    instagramResourceIdCache[key]?.let { return it }
    val id = runCatching { ctx.resources.getIdentifier(name, "id", pkg) }.getOrDefault(0)
    instagramResourceIdCache[key] = id
    return id
}


internal fun InstagramHooks.hasInstagramResourceId(view: View?, name: String): Boolean {
    view ?: return false
    val id = view.id
    if (id == View.NO_ID || id == 0) return false
    val expected = instagramResourceId(view.context, name)
    return expected != 0 && id == expected
}


internal fun InstagramHooks.resourceEntryName(resources: Resources, resId: Int): String? {
    if (resId <= 0x00FFFFFF) return null
    return runCatching { resources.getResourceEntryName(resId) }.getOrNull()
}


internal fun InstagramHooks.monetViewDescriptor(view: View?): String {
    view ?: return ""
    val builder = StringBuilder()
    var current: View? = view
    var depth = 0
    while (current != null && depth++ < 4) {
        builder.append(' ').append(resourceEntryName(current).orEmpty())
        builder.append(' ').append(current.javaClass.name)
        builder.append(' ').append(current.contentDescription?.toString().orEmpty())
        if (current is TextView) {
            builder.append(' ').append(current.text?.toString().orEmpty())
            builder.append(' ').append(current.hint?.toString().orEmpty())
        }
        current = current.parent as? View
    }
    return builder.toString().lowercase(Locale.US)
}


internal fun InstagramHooks.primaryTextOrHint(textView: TextView): String {
    val text = textView.text?.toString().orEmpty()
    if (text.isNotBlank()) return text
    return textView.hint?.toString().orEmpty()
}


internal fun InstagramHooks.findPrimaryActionTarget(textView: TextView): View? {
    var current: View? = textView
    var depth = 0
    while (current != null && depth++ < 4) {
        val name = monetViewDescriptor(current)
        if (current.background != null && (isPrimaryActionRole(current, name) || isPrimaryActionContainer(current, name))) return current
        current = current.parent as? View
    }
    return null
}


internal fun InstagramHooks.isPrimaryActionContainer(view: View, name: String): Boolean {
    if (view !is ViewGroup) return false
    return isPrimaryActionName(name) || name.contains("button_container") || name.contains("action_container")
}


internal fun InstagramHooks.isPrimaryActionText(view: View?): Boolean {
    val textView = view as? TextView ?: return false
    val text = normalized(primaryTextOrHint(textView)).trim()
    return text == "follow" || text == "follow back" || text == "get app" || text == "install" ||
        text == "create" || text == "connect" || (text == "search" && isSearchActionText(textView)) ||
        text == "confirm" || text == "done" || text == "send" || text == "message"
}


internal fun InstagramHooks.isSearchActionText(view: View): Boolean {
    return monetViewDescriptor(view).contains("search")
}


internal fun InstagramHooks.normalized(value: String?): String = value?.lowercase(Locale.US).orEmpty()


internal fun InstagramHooks.isMediaScoped(name: String): Boolean {
    return name.contains("on_media") || name.contains("media_background") ||
        name.contains("photo_overlay") || name.contains("photo_placeholder") ||
        name.contains("camera_") || name.contains("clips_progress") || name.contains("shutter")
}


internal fun InstagramHooks.isMediaViewName(name: String): Boolean {
    return name.contains("avatar") ||
        name.contains("profile_pic") ||
        name.contains("profile_photo") ||
        name.contains("profile_picture") ||
        name.contains("user_picture") ||
        name.contains("media_item") ||
        name.contains("media_container") ||
        name.contains("photo_grid") ||
        name.contains("cover_photo") ||
        name.contains("thumbnail") ||
        name.contains("igimageview") ||
        name.contains("drawee") ||
        name.contains("video_container") ||
        name.contains("video_preview") ||
        name.contains("video_player") ||
        name.contains("video_surface") ||
        name.contains("story_tray_item") ||
        name.contains("camera_preview") ||
        name.contains("gallery_grid") ||
        name.contains("gallery_item") ||
        name.contains("feed_media_preview") ||
        name.contains("feed_preview") ||
        name.contains("media_group") ||
        name.contains("row_feed_carousel_media") ||
        name.contains("row_feed_media_image") ||
        name.contains("row_feed_media_video") ||
        name.contains("row_feed_collection_thumbnail_media") ||
        name.contains("row_feed_collection_main_media") ||
        name.contains("textureview") ||
        name.contains("surfaceview") ||
        name.contains("photo_view") ||
        name.contains("video_view") ||
        name.contains("media_view") ||
        name.contains("reel_viewer") ||
        name.contains("clips_viewer") ||
        name.contains("story_viewer")
}


internal fun InstagramHooks.isDirectThreadBodySurface(name: String): Boolean {
    return name.contains("direct_thread_content_below_action_bar") ||
        name.contains("thread_toggle_child_fragment_container") ||
        name.contains("thread_view_root") ||
        name.contains("message_thread_container") ||
        name.contains("message_list_refresh_container") ||
        name.contains("message_list") || name.contains("thread_message_list") ||
        name.contains("direct_thread_recycler") || name.contains("direct_thread_view") ||
        name.contains("messagethread") && !name.contains("actionbar") && !name.contains("composer")
}


internal fun InstagramHooks.isTransientDirectOverlay(name: String): Boolean {
    return name.contains("message_actions_fragment") ||
        name.contains("composer_overlay_top") ||
        name.contains("drag_and_drop_reaction_overlay") ||
        name.contains("direct_suggested_media_overlay") ||
        name.contains("thread_background_view_overlay") ||
        name.contains("direct_visual_message") || name.contains("view_once") ||
        name.contains("ephemeral") || name.contains("replay") || name.contains("media_overlay")
}


internal fun InstagramHooks.isForegroundColorName(name: String): Boolean {
    return name.contains("text") || name.contains("label") || name.contains("icon") ||
        name.contains("glyph") || name.contains("foreground") || name.contains("control") ||
        name.contains("tint") || name.contains("link") || name.contains("action_color") ||
        name.contains("indicator") || name.contains("ripple") || name.contains("graph")
}


internal fun InstagramHooks.isGenericBackgroundName(name: String): Boolean {
    if (isMediaScoped(name) || isForegroundColorName(name)) return false
    if (name.contains("action_bar_default_button") || name.contains("igds_action_bar_default_button") ||
        name.contains("default_button_background") || name.contains("dialog_button") ||
        name.contains("secondary_button") || name.contains("transparent_button") ||
        name.contains("borderless_button") || name.contains("icon_button") ||
        name.contains("camera_button") || name.contains("close_button") ||
        name.contains("more_button") || name.contains("like_button") ||
        name.contains("share_button") || name.contains("save_button") ||
        name.contains("comment_button")
    ) return false
    return name.contains("background") || name.contains("_bg") ||
        name.contains("bg_color") || name.contains("bgcolor") || name.contains("surface")
}


internal fun InstagramHooks.isAccentAttr(name: String): Boolean {
    if (isForegroundColorName(name)) return false
    return name == "igds_color_primary_button" || name == "igds_color_primary_button_indigo" ||
        name == "igds_color_prism_primary_button_background_indigo" ||
        name == "igds_search_meta_ai_send_button_background_color" ||
        name == "ig_search_meta_ai_send_button_background_color" ||
        name == "igds_color_list_badge" ||
        name.contains("primarybuttonbackground") || name.contains("primary_button_background") ||
        name.contains("primary_pill_button_background") || name.contains("ctabuttonbackground") ||
        name.contains("cta_button_background") || name.contains("confirmbuttonbackground") ||
        name.contains("confirm_button_background") || name.contains("sendbuttonbackground") ||
        name.contains("send_button_background") || name.contains("badgebackground") ||
        name.contains("badge_background")
}


internal fun InstagramHooks.isAccentContainerAttr(name: String): Boolean {
    return name == "igds_color_pill_active_background" ||
        name == "igds_color_secondary_button_selected_panavision" ||
        name == "igds_color_secondary_button_selected_pressed_panavision" ||
        name == "igds_color_temporary_highlight" ||
        name.contains("selectedpillbg") || name.contains("activebadge")
}


internal fun InstagramHooks.isSurfaceAttr(name: String): Boolean {
    return name == "backgroundcolorprimary" || name == "igdsprimarybackground" ||
        name == "igds_color_primary_background" || name == "android_colorbackground" ||
        name == "windowbackground" || name == "actionbarbackgroundcolor" ||
        name == "statusbarbackgroundcolor" || name == "tabbarbackgroundcolor" ||
        name == "fds_usage_tab_bar_background" || name == "igds_color_clips_tab_bar_background" ||
        name == "directthreadactionbarbackgroundcolor" || name == "modalactionbarbackground" ||
        name == "permissionbannerbackground" || name == "messagecomposerbackgroundcolor" ||
        isGenericBackgroundName(name)
}


internal fun InstagramHooks.isSurfaceContainerAttr(name: String): Boolean {
    return name == "backgroundcolorsecondary" || name == "igdssecondarybackground" ||
        name == "igds_color_secondary_background" || name == "igds_color_highlight_background" ||
        name == "igds_color_tertiary_background" || name == "fds_usage_new_notification_background" ||
        name == "igds_color_notification_background" || name == "igds_color_pill_background" ||
        name == "igds_color_form_field_background_default_color" ||
        name == "igds_color_inbox_filter_chip_pressed_background" ||
        name == "igds_color_inbox_filter_chip_selected_background" ||
        name == "igds_color_prism_card_background" || name == "igds_color_prism_chip_background" ||
        name == "igds_color_media_thumbnail_tray_background" || name == "directrowbackgroundresource" ||
        name == "directrowdynamichoverbackgroundresource" || name == "directinboxfooterbackground" ||
        name == "inlinesearchbarbackground" || name == "messagecomposerredesignbackgroundcolor" ||
        name == "messagefromothersgraybackground" || name == "commentsmessagepillbackgroundcolor" ||
        name == "reactionsmessagepillbackgroundcolor" || name == "forwardingandreplyshortcuticonbackgroundcolor"
}


internal fun InstagramHooks.isElevatedAttr(name: String): Boolean {
    return name == "elevatedbackgroundcolor" || name == "bottomsheetbackgroundcolor" ||
        name == "bottomsheetbackground" || name == "cardbackgroundcolor" ||
        name == "igds_color_elevated_background" || name == "igds_color_elevated_background_dark" ||
        name == "igds_color_elevated_highlight_background" || name == "directsharesheetbackground" ||
        name == "modalbottomsheetbackground" || name == "reactionspickerbackground" ||
        name == "reactionslistbackground"
}


internal fun InstagramHooks.isOutlineAttr(name: String): Boolean {
    return name == "dividercolor" || name == "elevateddividercolor" ||
        name == "messagecomposerbordercolor" || name == "igds_color_separator" ||
        name == "igds_color_stroke" || name == "igds_color_border_secondary" ||
        name.contains("bordercolor")
}


internal fun InstagramHooks.isAccentName(name: String): Boolean {
    if (isForegroundColorName(name)) return false
    return name == "ig_search_meta_ai_send_button_background_color" ||
        name == "igds_search_meta_ai_send_button_background_color" ||
        name == "igds_primary_button" || name == "igds_prism_primary_button_background_indigo" ||
        name.contains("primary_button_background") || name.contains("primary_pill_button_background") ||
        name.contains("follow_button_background") || name.contains("feed_cta_button") ||
        name.contains("cta_button_background") || name.contains("confirm_button_background") ||
        name.contains("send_button_background") || name.contains("reg_blue_button_background") ||
        name.contains("smashable_post_button_background") || name.contains("smashable_send_button_background") ||
        name.contains("button_background_indigo") || name.contains("badge_background") ||
        name.contains("list_badge")
}


internal fun InstagramHooks.isAccentContainerName(name: String): Boolean {
    return name == "blue_5_10_transparent" || name == "blue_5_20_transparent" ||
        name == "blue_5_50_transparent" || name == "blue_5_60_transparent" ||
        name == "bds_blue_5_30_transparent" || name == "bds_blue_5_70_transparent" ||
        name.contains("pill_active_background") || name.contains("secondary_button_selected") ||
        name.contains("temporary_highlight") || name.contains("selected_text_background")
}


internal fun InstagramHooks.isSurfaceName(name: String): Boolean {
    return name == "igds_primary_background" || name == "igds_color_primary_background" ||
        name == "default_bg_color_baseline" || name == "default_bg_color_light" ||
        name == "default_bg_color_dark" || name == "dialog_bg_color_baseline" ||
        name == "menu_item_bg_color" || name == "ig_splash_screen_background" ||
        isGenericBackgroundName(name)
}


internal fun InstagramHooks.isSurfaceContainerName(name: String): Boolean {
    return name == "igds_secondary_background" || name == "igds_highlight_background" ||
        name == "igds_elevated_highlight_background" || name == "igds_color_secondary_background" ||
        name == "igds_color_highlight_background" || name == "igds_color_tertiary_background" ||
        name == "igds_color_pill_background" || name == "chat_sticker_chat_bubble_color" ||
        name == "comments_message_pill_background_color" || name == "notes_bubble_background" ||
        name == "igds_color_inbox_filter_chip_pressed_background" ||
        name == "igds_color_inbox_filter_chip_selected_background" ||
        name == "igds_color_media_thumbnail_tray_background" ||
        name == "igds_color_prism_card_background" || name == "igds_color_prism_chip_background" ||
        name == "meta_ai_composer_background" || name == "notification_background" ||
        name == "direct_search_bar_background" || name == "direct_inbox_search_bar_background" ||
        name == "inbox_search_bar_background" || name == "inlinesearchbarbackground" ||
        name == "prompt_creation_card_background_color" || name == "xav_post_card_surface_background" ||
        name.contains("comment_thread") || name.contains("comment_row") ||
        name.contains("comment_cell") || name.contains("comment_list") ||
        name.contains("comments_v2") || name.contains("comments_background") ||
        name.contains("composer_background") || name.contains("direct_search") ||
        name.contains("inbox_search") || name.contains("discover_people") ||
        name.contains("find_friends") || name.contains("connect_contacts") ||
        name.contains("search_for_friends") || name.contains("accounts_to_follow") ||
        name.contains("suggested_users") || name.contains("notification") ||
        name.contains("activity_feed") || name.contains("newsfeed_you") ||
        name.contains("reaction_tray") || name.contains("reactions_tray") ||
        name.contains("emoji_tray") || name.contains("reply_pill_background")
}


internal fun InstagramHooks.isElevatedName(name: String): Boolean {
    return name == "igds_elevated_background" || name == "igds_context_menu_background_color" ||
        name == "bottom_sheet_background" || name == "toast_bg_color_baseline" ||
        name == "tooltip_banner_background" || name == "igds_creation_menu_background" ||
        name.contains("elevated_background") || name.contains("bottom_sheet_background")
}


internal fun InstagramHooks.isOutlineName(name: String): Boolean {
    return name == "igds_separator" || name == "igds_stroke" ||
        name == "context_line_color" || name == "border_primary" ||
        name == "divider_color_baseline" || name == "hairline_stroke_color_baseline" ||
        name.contains("border_color") || name.contains("divider") || name.contains("separator")
}


internal fun InstagramHooks.isSurfaceViewName(name: String): Boolean {
    return isSurfaceName(name) || isSurfaceContainerName(name) ||
        name.contains("action_bar") || name.contains("actionbar") || name.contains("toolbar") ||
        name.contains("tab_bar") || name.contains("tabbar") || name.contains("fds_usage_tab_bar") ||
        name.contains("bottom_navigation") || name.contains("bottom_nav") ||
        name.contains("navigation_bar") || name.contains("nav_bar") ||
        name.contains("layout_container_main") ||
        name.contains("activity_and_camera_shared_views_main_container") ||
        name.contains("swipeable_tab_view_pager") ||
        name.contains("viewpager") || name.contains("view_pager") ||
        name.contains("message_composer") || name.contains("composer") ||
        name.contains("message_composer_bar") ||
        name.contains("comment_composer") || name.contains("composer_container") ||
        name.contains("thread_action_bar") || name.contains("thread_header") ||
        name.contains("direct_thread_header") ||
        name.contains("thread_fragment_container") ||
        name.contains("thread_list") || name.contains("inbox_header") ||
        name.contains("direct_inbox") || name.contains("direct_row") ||
        name.contains("direct_thread") || name.contains("direct_background_view") ||
        name.contains("existing_thread_row") || name.contains("thread_row") ||
        name.contains("create_new_thread_row") ||
        name.contains("inbox") || name.contains("search_bar") || name.contains("searchbar") ||
        name.contains("search_container") || name.contains("search_background_view") ||
        name.contains("search_header_container") || name.contains("search_box") ||
        name.contains("nav_buttons_and_title") || name.contains("title_text_view") ||
        name.contains("drawer_container") || name.contains("main_container") ||
        name.contains("root_view") || name.contains("fragment_container") ||
        name.contains("composeview") || name.contains("androidcomposeview") ||
        name.contains("content_container") || name.contains("screen_container") ||
        name.contains("recycler_view") || name.contains("recyclerview") ||
        name.contains("recycler") || name.contains("list_view") || name.contains("listview") ||
        name.contains("listview_progressbar") ||
        name.contains("scrollview") || name.contains("nestedscrollview") ||
        name.contains("feed_list") || name.contains("newsfeed") ||
        name.contains("fragment_newsfeed") ||
        name.contains("stories_in_feed_tray") || name.contains("stories_tray") ||
        name.contains("reel_tray") || name.contains("notes_tray") || name.contains("note_tray") ||
        name.contains("profile_header") || name.contains("profile_grid") ||
        name.contains("profile_content") || name.contains("clips_profile") ||
        name.contains("accounts_to_follow") ||
        name.contains("suggested_users") || name.contains("discover_people") ||
        name.contains("find_friends") || name.contains("connect_contacts") ||
        name.contains("search_for_friends") || name.contains("notification") ||
        name.contains("activity_feed") || name.contains("newsfeed_you") ||
        name.contains("reaction_tray") || name.contains("reactions_tray") ||
        name.contains("emoji_tray") || name.contains("comment")
}


internal fun InstagramHooks.isElevatedViewName(name: String): Boolean {
    return isElevatedName(name) || name.contains("bottom_sheet") ||
        name.contains("modal") || name.contains("dialog") || name.contains("popup") ||
        name.contains("popover") || name.contains("tooltip") ||
        name.contains("context_menu") || name.contains("menu_container") ||
        name.contains("card_container") || name.contains("direct_search") ||
        name.contains("direct_user_search") || name.contains("inbox_search") ||
        name.contains("meta_ai_search") || name.contains("search_bar") ||
        name.contains("searchbar") || name.contains("search_box") ||
        name.contains("search_field") || name.contains("composer_bar") ||
        name.contains("composer_background") || name.contains("pill_background") ||
        name.contains("reply_pill") || name.contains("share_sheet")
}


internal fun InstagramHooks.isAccentViewName(name: String): Boolean {
    return isAccentName(name) ||
        name.contains("blue_button") ||
        name.contains("selected_pill") ||
        name.contains("active_badge") ||
        name.contains("list_badge") ||
        name.contains("meta_ai_send")
}


internal fun InstagramHooks.isPrimaryActionName(name: String): Boolean {
    if (name.contains("action_bar") || name.contains("actionbar") || name.contains("toolbar")) return false
    return name.contains("primary_button") || name.contains("primary_pill_button") ||
        name.contains("follow_button") || name.contains("feed_cta_button") ||
        name.contains("cta_button") || name.contains("confirm_button") ||
        name.contains("done_button") || name.contains("send_button") ||
        name.contains("create_button") || name.contains("connect_button") ||
        name.contains("search_button") || name.contains("install_button") ||
        name.contains("get_app_button") || name.contains("reg_blue_button_background") ||
        name.contains("smashable_post_button_background") || name.contains("smashable_send_button_background") ||
        name.contains("ig_search_meta_ai_send_button") || name.contains("igds_search_meta_ai_send_button") ||
        name.contains("meta_ai_send")
}


internal fun InstagramHooks.isPrimaryActionRole(view: View, name: String): Boolean {
    return isButtonLikeView(view, name) || isPrimaryActionName(name)
}


internal fun InstagramHooks.isButtonLikeView(view: View, name: String): Boolean {
    if (isMediaScoped(name) || isMediaViewName(name)) return false
    if (isReelsScopedAction(view, name) && isPrimaryActionText(view)) return false
    if (name.contains("icon_button") || name.contains("back_button") || name.contains("close_button") ||
        name.contains("more_button") || name.contains("menu_button") || name.contains("like_button") ||
        name.contains("share_button") || name.contains("save_button") || name.contains("comment_button") ||
        name.contains("camera_button") || name.contains("tab_button") ||
        name.contains("feed_header_chevron")
    ) return false
    val namedButton = isPrimaryActionName(name) || isPrimaryActionText(view)
    if (!namedButton) return false
    val width = view.width
    val height = view.height
    return width >= dp(view, 64) && height in dp(view, 28)..dp(view, 88) && width >= height
}


internal fun InstagramHooks.isSearchPromptText(textView: TextView): Boolean {
    val text = normalized(primaryTextOrHint(textView)).trim()
    return text == "search" ||
        text.startsWith("search or ask") ||
        text.startsWith("search messages") ||
        text.startsWith("search in chat") ||
        text.startsWith("search chats") ||
        text.contains("search instagram")
}


internal fun InstagramHooks.isCommentTextSignal(textView: TextView): Boolean {
    val hay = monetViewDescriptor(textView)
    val text = normalized(primaryTextOrHint(textView)).trim()
    return hay.contains("comment") ||
        text == "comments" ||
        text == "reply" ||
        text == "see translation" ||
        (text.startsWith("view ") && text.contains(" repl")) ||
        text.startsWith("add a comment") ||
        text.startsWith("join the conversation") ||
        text.startsWith("comment as ") ||
        text.contains("add a comment for ")
}


internal fun InstagramHooks.isDiscoveryTextSignal(textView: TextView): Boolean {
    val hay = monetViewDescriptor(textView)
    val text = normalized(primaryTextOrHint(textView)).trim()
    return hay.contains("discover_people") || hay.contains("suggested") ||
        hay.contains("find_friends") || hay.contains("connect_contacts") ||
        text == "find friends to follow and message" ||
        text == "connect contacts" ||
        text == "find people you know" ||
        text == "search for friends" ||
        text == "find your friends' accounts." ||
        text == "find your friends' accounts" ||
        text == "accounts to follow" ||
        text == "suggested for you" ||
        text == "follow suggestions" ||
        text == "suggested users" ||
        text == "see all"
}


internal fun InstagramHooks.isNotificationTextSignal(textView: TextView): Boolean {
    val hay = monetViewDescriptor(textView)
    val text = normalized(primaryTextOrHint(textView)).trim()
    return hay.contains("notification") || hay.contains("activity_feed") || hay.contains("newsfeed") ||
        text == "notifications" ||
        text == "yesterday" ||
        text == "today" ||
        text == "this week" ||
        text == "last 7 days" ||
        text == "earlier" ||
        text.startsWith("follow suggestions")
}


internal fun InstagramHooks.isSearchContainer(view: View, name: String): Boolean {
    return name.contains("search_bar") || name.contains("searchbar") ||
        name.contains("inline_search") || name.contains("inlinesearch") ||
        name.contains("direct_user_search") || name.contains("meta_ai") ||
        name.contains("search_box") || name.contains("search_container") ||
        name.contains("search_input") || (view is ViewGroup && name.contains("search"))
}


internal fun InstagramHooks.isSearchSurfaceRole(view: View, name: String): Boolean {
    return isSearchContainer(view, name) || name.contains("search_surface") ||
        name.contains("direct_search") || name.contains("direct_user_search_bar") ||
        name.contains("inbox_search") || name.contains("meta_ai_search") ||
        name.contains("search_bar_rounded_background") ||
        name.contains("search_bar_field_container")
}


internal fun InstagramHooks.isCommentSurfaceName(name: String): Boolean {
    return name.contains("comment_thread") || name.contains("comment_row") ||
        name.contains("comment_cell") || name.contains("comment_list") ||
        name.contains("comments_v2") || name.contains("comments_background") ||
        name.contains("comment_composer") || name.contains("comments_sheet") ||
        name.contains("comments_bottom_sheet") || name.contains("reply_bar") ||
        name.contains("reactions_tray") || name.contains("emoji_reaction") ||
        name.contains("reply_pill") || (name.contains("bottom_sheet") && name.contains("comment"))
}


internal fun InstagramHooks.isNotificationScreenSurface(view: View, name: String): Boolean {
    return view is ViewGroup && (name.contains("notification") || name.contains("activity_feed") ||
        name.contains("newsfeed") || name.contains("fragment_newsfeed") ||
        name.contains("composeview") || name.contains("androidcomposeview"))
}


internal fun InstagramHooks.isUtilitySurface(view: View, name: String, original: Int): Boolean {
    if (!isNeutralColor(original)) return false
    return view is ViewGroup && (
        name.contains("discover_people") || name.contains("suggested_users") ||
            name.contains("accounts_to_follow") || name.contains("find_friends") ||
            name.contains("connect_contacts") || name.contains("prompt_creation_card") ||
            name.contains("xav_post_card") || name.contains("reaction_tray") ||
            name.contains("reactions_tray") || name.contains("emoji_tray") ||
            name.contains("emoji_reaction") || name.contains("comment_quick_reaction")
        )
}


internal fun InstagramHooks.isAnonymousNeutralPanel(view: View, name: String): Boolean {
    if (view !is ViewGroup || name.isNotBlank()) return false
    val width = view.width
    val height = view.height
    if (width <= 0 || height <= 0) return false
    return width < view.resources.displayMetrics.widthPixels * 0.95f &&
        height < view.resources.displayMetrics.heightPixels * 0.70f
}


internal fun InstagramHooks.isSafeNeutralContainer(view: View, name: String, original: Int): Boolean {
    if (view !is ViewGroup || view is TextView || !isNeutralColor(original)) return false
    if (isMediaScoped(name) || isMediaViewName(name) || isDirectThreadBodySurface(name) ||
        isTransientDirectOverlay(name) || isButtonLikeView(view, name) || isAccentViewName(name)
    ) return false
    return Color.alpha(original) >= 0xc0
}


internal fun InstagramHooks.isInsetSpacerCandidate(view: View, original: Int): Boolean {
    if (!isNeutralColor(original)) return false
    val name = monetViewDescriptor(view)
    return name.contains("status_bar") || name.contains("navigation_bar") ||
        name.contains("inset") || name.contains("system_bar") ||
        (view.height in 1..dp(view, 48) && view.width >= view.resources.displayMetrics.widthPixels * 0.75f)
}


internal fun InstagramHooks.isRoundedSurfaceName(name: String): Boolean {
    return name.contains("pill") || name.contains("chip") || name.contains("card") ||
        name.contains("button") || name.contains("search") || name.contains("composer") ||
        name.contains("bottom_sheet") || name.contains("dialog")
}


internal fun InstagramHooks.shouldRoundUtilitySurface(view: View, name: String): Boolean {
    return isRoundedSurfaceName(name) || view.height in 1..dp(view, 96)
}


internal fun InstagramHooks.shouldPaintMissingBackground(view: View, name: String): Boolean {
    if (view !is ViewGroup) return false
    if (name.contains("row_feed") || name.contains("feed_media") ||
        name.contains("feed_preview") || name.contains("media_group") ||
        name.contains("carousel") || name.contains("stories_tray") ||
        name.contains("story_tray") || name.contains("reel_tray") ||
        name.contains("newsfeed")
    ) return false
    if (isMediaScoped(name) || isMediaViewName(name) || isDirectThreadBodySurface(name)) return false
    return isSurfaceViewName(name) || isSearchContainer(view, name) || isCommentSurfaceName(name) ||
        isNotificationScreenSurface(view, name) || isUtilitySurface(view, name, monetPalette()?.surface ?: Color.TRANSPARENT)
}


internal fun InstagramHooks.isReelsScopedAction(view: View, name: String): Boolean {
    if (name.contains("clips_viewer") || name.contains("clipsviewer") ||
        name.contains("reel_viewer") || name.contains("reelviewer") ||
        name.contains("reels_viewer") || name.contains("clips_tab") ||
        name.contains("layout_clips_viewer_media_info") || name.contains("reel_item_follow_button") ||
        name.contains("reel_header_follow_button") || (name.contains("row_reel_viewer") && name.contains("follow_button"))
    ) return true
    var current: View? = view
    var depth = 0
    while (current != null && depth++ < 4) {
        val currentName = monetViewDescriptor(current)
        if (currentName.contains("clips_viewer") || currentName.contains("reel_viewer") ||
            currentName.contains("reelviewer") || currentName.contains("reel_item_follow_button") ||
            currentName.contains("reel_header_follow_button")
        ) return true
        current = current.parent as? View
    }
    return false
}


internal fun InstagramHooks.isNeutralColor(color: Int): Boolean {
    if (Color.alpha(color) < 0x20) return false
    val red = Color.red(color)
    val green = Color.green(color)
    val blue = Color.blue(color)
    val max = maxOf(red, green, blue)
    val min = minOf(red, green, blue)
    return max - min <= 18 || max <= 36 || min >= 224
}


internal fun InstagramHooks.colorForKnownInstagramBlue(original: Int): Int? {
    val palette = monetPalette() ?: return null
    return when (original and 0x00ffffff) {
        0x0095f6, 0x0064d1, 0x1d85fc, 0x47afff, 0x0074cc, 0x0057a3,
        0x00376b, 0x4a5df9, 0x576aff, 0x3b52e7, 0x4150f7, 0x3143e3, 0x8592ff ->
            withOriginalAlpha(pickByLuminance(original, palette), original)
        0xe0f1ff, 0xb3dbff, 0xa1bbff, 0xc7cdff, 0xdbdfff ->
            withOriginalAlpha(palette.primaryContainer, original)
        else -> null
    }
}


internal fun InstagramHooks.pickByLuminance(original: Int, palette: MonetPalette): Int {
    val lum = luminance(original)
    return when {
        lum > 0.78 -> palette.primaryContainer
        lum < 0.24 -> palette.primaryStrong
        else -> palette.primary
    }
}


internal fun InstagramHooks.withOriginalAlpha(color: Int, original: Int?): Int = if (original == null) color else withAlpha(color, Color.alpha(original))


internal fun InstagramHooks.withAlpha(color: Int, alpha: Int): Int = (color and 0x00ffffff) or ((alpha and 0xff) shl 24)


internal fun InstagramHooks.luminance(color: Int): Double {
    return (0.2126 * Color.red(color) + 0.7152 * Color.green(color) + 0.0722 * Color.blue(color)) / 255.0
}


internal fun InstagramHooks.blend(from: Int, to: Int, amount: Float): Int {
    val clamped = amount.coerceIn(0f, 1f)
    val a = (Color.alpha(from) + (Color.alpha(to) - Color.alpha(from)) * clamped).roundToInt()
    val r = (Color.red(from) + (Color.red(to) - Color.red(from)) * clamped).roundToInt()
    val g = (Color.green(from) + (Color.green(to) - Color.green(from)) * clamped).roundToInt()
    val b = (Color.blue(from) + (Color.blue(to) - Color.blue(from)) * clamped).roundToInt()
    return Color.argb(a, r, g, b)
}


internal fun InstagramHooks.inStoryTrayResolve(): Boolean = (storyRingTrayResolveDepth.get() ?: 0) > 0


internal fun InstagramHooks.isResolvingHomeStoryTray(): Boolean {
    return stackLooksLikeHomeStoryTraySurface()
}


internal fun InstagramHooks.storyRingScaleFactor(): Float {
    return storyRingScaleFactor(state)
}


internal fun InstagramHooks.storyRingScaleFactor(current: InstagramFeatureState): Float {
    val raw = current.storyRingSize.trim()
    raw.removeSuffix("%").toFloatOrNull()?.let { percent ->
        return (percent / 100f).coerceIn(0.60f, 1.60f)
    }
    return when (raw.lowercase(Locale.US)) {
        "small" -> 0.85f
        "large" -> 1.15f
        "huge" -> 1.30f
        else -> 1f
    }
}


internal fun InstagramHooks.storyRingDimenName(resources: Resources, id: Int): String {
    storyRingIdNameCache[id]?.let { return it }
    val name = runCatching {
        if (id <= 0x00FFFFFF || resources.getResourceTypeName(id) != "dimen") ""
        else resources.getResourceEntryName(id).lowercase(Locale.US)
    }.getOrDefault("")
    storyRingIdNameCache[id] = name
    return name
}


internal fun InstagramHooks.installStoryRingViewSizingHooks() {
    if (!storyRingViewHooksInstalled.compareAndSet(false, true)) return
    runSafe("Story ring view sizing hooks") {
        XposedBridge.hookAllMethods(
            View::class.java,
            "setLayoutParams",
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam<*>) {
                    val view = param.thisObject as? View ?: return
                    val params = param.args.firstOrNull() as? ViewGroup.LayoutParams ?: return
                    maybeScaleStoryRingLayout(view, params, "setLayoutParams")
                }
            }
        )
        XposedBridge.hookAllMethods(
            View::class.java,
            "onLayout",
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam<*>) {
                    val view = param.thisObject as? View ?: return
                    applyStoryTraySpacingAfterLayout(view)
                }
            }
        )
    }
}


internal fun InstagramHooks.installStoryRingTrayConstructorHook() {
    if (!storyRingTrayConstructorHooked.compareAndSet(false, true)) return
    runSafe("Story ring tray constructor hook") {
        if (InstagramDexKitCache.isCacheValid()) {
            InstagramDexKitCache.loadString("StoryRingTrayClass")
                ?.takeIf { it.isNotBlank() }
                ?.let { cachedClass ->
                    val hooked = hookStoryRingTrayConstructors(cachedClass)
                    if (hooked > 0) {
                        logInfo("Installed cached story ring tray constructor hook: $cachedClass")
                        return@runSafe
                    }
                }
        }
        val resources = androidContext.resources
        val pkg = androidContext.packageName
        val ids = listOf(
            "avatar_size_ridiculously_large_plus",
            "prism_avatar_story_ring_size_medium_device",
            "prism_avatar_story_ring_width_large_device",
            "prism_avatar_story_ring_width_small_device",
            "tray_pulsing_avatar_size_small"
        ).map { resources.getIdentifier(it, "dimen", pkg) }
        if (ids.any { it == 0 }) return@runSafe
        val classNames = dexBridge.findClassNamesUsingNumbers(*ids.toIntArray())
        var hooked = 0
        classNames.forEach { className ->
            val classHooked = hookStoryRingTrayConstructors(className)
            if (classHooked > 0) {
                InstagramDexKitCache.saveString("StoryRingTrayClass", className)
                hooked += classHooked
                return@forEach
            }
        }
        logInfo("Installed story ring tray constructor hooks=$hooked")
    }
}


internal fun InstagramHooks.hookStoryRingTrayConstructors(className: String): Int {
    val cls = runCatching { Class.forName(className, false, appClassLoader) }.getOrNull() ?: return 0
    var hooked = 0
    cls.declaredConstructors.forEach { constructor ->
        val signature = "${cls.name}#<init>(${constructor.parameterTypes.joinToString { it.name }})"
        if (!hookedDexMethods.add("StoryRingTray:$signature")) return@forEach
        runCatching {
            constructor.isAccessible = true
            XposedBridge.hookMethod(
                constructor,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam<*>) {
                        storyRingTrayResolveDepth.set((storyRingTrayResolveDepth.get() ?: 0) + 1)
                    }

                    override fun afterHookedMethod(param: MethodHookParam<*>) {
                        storyRingTrayResolveDepth.set(((storyRingTrayResolveDepth.get() ?: 0) - 1).coerceAtLeast(0))
                    }
                }
            )
            hooked++
        }.onFailure { logError("Failed story ring tray constructor hook $signature", it) }
    }
    return hooked
}


internal fun InstagramHooks.applyStoryRingTreeSoon(root: View, delayMs: Long) {
    root.postDelayed({ applyStoryRingTree(root) }, delayMs.coerceAtLeast(0L))
}


internal fun InstagramHooks.maybeScheduleStoryRingPassForAddedView(parent: View, child: View) {
    if (storyRingScaleFactor() == 1f) return
    val childName = resourceEntryName(child)?.lowercase(Locale.US)
    val parentName = resourceEntryName(parent)?.lowercase(Locale.US)
    if (childName != "outer_container" &&
        !looksLikeStoryTrayAvatarName(childName) &&
        !looksLikeHomeStoryTrayContainerName(parentName) &&
        !looksLikeHomeStoryTrayContainerName(parent.contentDescription?.toString())
    ) return
    applyStoryRingTreeSoon(child, 80L)
    applyStoryRingTreeSoon(child, 260L)
}


internal fun InstagramHooks.applyStoryRingTree(root: View?) {
    root ?: return
    val params = root.layoutParams
    if (params != null && maybeScaleStoryRingLayout(root, params, "tree")) root.layoutParams = params
    applyStoryTrayCellSpacingTransform(root)
    applyStoryRingVisualTransform(root)
    if (root is ViewGroup) {
        for (i in 0 until root.childCount) applyStoryRingTree(root.getChildAt(i))
    }
}


internal fun InstagramHooks.maybeScaleStoryRingLayout(view: View, params: ViewGroup.LayoutParams, source: String): Boolean {
    val factor = storyRingLayoutScaleFactor(view)
    if (!isStoryRingLayoutTarget(view)) {
        if (factor != 1f && storyRingOriginalLayoutSizes.containsKey(view) && looksLikeStoryTraySizingName(resourceEntryName(view))) {
            return false
        }
        return restoreStoryRingLayoutIfNeeded(view, params, source)
    }
    val scaleHeight = !isStoryTraySpacingTarget(view)
    if (wasAlreadyScaledByStoryRingResourceHook(params)) {
        storyRingOriginalLayoutSizes[view] = OriginalLayoutSize(
            width = if (params.width > 0) (params.width / factor).roundToInt().coerceAtLeast(1) else params.width,
            height = if (scaleHeight && params.height > 0) (params.height / factor).roundToInt().coerceAtLeast(1) else params.height,
            scaledWidth = params.width,
            scaledHeight = params.height
        )
        return false
    }
    if (factor == 1f) return restoreStoryRingLayoutIfNeeded(view, params, source)
    val originalWidth = storyRingOriginalLayoutWidth(view, params)
    val originalHeight = storyRingOriginalLayoutHeight(view, params)
    val original = storyRingOriginalLayoutSizes[view]?.takeIf { saved ->
        (params.width <= 0 || kotlin.math.abs(params.width - saved.scaledWidth) <= 2) &&
            (params.height <= 0 || kotlin.math.abs(params.height - saved.scaledHeight) <= 2)
    } ?: OriginalLayoutSize(originalWidth, originalHeight).also { storyRingOriginalLayoutSizes[view] = it }
    var changed = false
    if (original.width > 0) {
        val scaled = storyRingScaledLayoutWidth(view, original.width, factor)
        if (params.width != scaled) {
            params.width = scaled
            changed = true
        }
        storyRingScaledDimenPixels.add(scaled)
        original.scaledWidth = scaled
    }
    if (scaleHeight && original.height > 0) {
        val scaled = storyRingScaledLayoutHeight(view, original.height, factor)
        if (params.height != scaled) {
            params.height = scaled
            changed = true
        }
        storyRingScaledDimenPixels.add(scaled)
        original.scaledHeight = scaled
    } else {
        original.scaledHeight = original.height
    }
    if (changed) logStoryRingTarget(source, storyRingViewIdentity(view), factor, "${original.width}x${original.height}", "${params.width}x${params.height}")
    return changed
}


internal fun InstagramHooks.applyStoryTraySpacingAfterLayout(view: View) {
    if (storyRingScaleFactor() == 1f) return
    if (!isStoryTraySpacingTarget(view)) return
    val params = view.layoutParams ?: return
    if (maybeScaleStoryRingLayout(view, params, "layout")) view.layoutParams = params
}


internal fun InstagramHooks.storyRingOriginalLayoutWidth(view: View, params: ViewGroup.LayoutParams): Int {
    if (params.width > 0) return params.width
    if (isStoryTraySpacingTarget(view) && view.width > 0) return view.width
    return params.width
}


internal fun InstagramHooks.storyRingOriginalLayoutHeight(view: View, params: ViewGroup.LayoutParams): Int {
    if (params.height > 0) return params.height
    return params.height
}


internal fun InstagramHooks.storyRingScaledLayoutWidth(view: View, originalWidth: Int, factor: Float): Int {
    val scaled = (originalWidth * factor).roundToInt().coerceAtLeast(1)
    return scaled
}


internal fun InstagramHooks.storyRingScaledLayoutHeight(view: View, originalHeight: Int, factor: Float): Int {
    return (originalHeight * factor).roundToInt().coerceAtLeast(1)
}


internal fun InstagramHooks.canonicalStoryTraySlotWidth(candidate: Int, factor: Float): Int {
    synchronized(storyRingCanonicalSlotLock) {
        if (kotlin.math.abs(storyRingCanonicalSlotFactor - factor) > 0.001f) {
            storyRingCanonicalSlotFactor = factor
            storyRingCanonicalSlotWidth = 0
        }
        if (storyRingCanonicalSlotWidth <= 0 || candidate < storyRingCanonicalSlotWidth) {
            storyRingCanonicalSlotWidth = candidate
        }
        return storyRingCanonicalSlotWidth
    }
}


internal fun InstagramHooks.currentCanonicalStoryTraySlotWidth(factor: Float): Int? {
    synchronized(storyRingCanonicalSlotLock) {
        if (kotlin.math.abs(storyRingCanonicalSlotFactor - factor) > 0.001f || storyRingCanonicalSlotWidth <= 0) return null
        return storyRingCanonicalSlotWidth
    }
}


internal fun InstagramHooks.restoreStoryRingLayoutIfNeeded(view: View, params: ViewGroup.LayoutParams, source: String): Boolean {
    val original = storyRingOriginalLayoutSizes.remove(view) ?: return false
    var changed = false
    if (original.width > 0 && params.width != original.width) {
        params.width = original.width
        changed = true
    }
    if (original.height > 0 && params.height != original.height) {
        params.height = original.height
        changed = true
    }
    if (changed) logStoryRingTarget(source, storyRingViewIdentity(view), 1f, "${original.scaledWidth}x${original.scaledHeight}", "${params.width}x${params.height}")
    return changed
}


internal fun InstagramHooks.wasAlreadyScaledByStoryRingResourceHook(params: ViewGroup.LayoutParams): Boolean {
    return (params.width > 0 && storyRingScaledDimenPixels.contains(params.width)) ||
        (params.height > 0 && storyRingScaledDimenPixels.contains(params.height))
}


internal fun InstagramHooks.isStoryRingView(view: View): Boolean {
    storyRingCandidateViews[view]?.let { return it }
    val inStoryTray = isInsideHomeStoryTray(view)
    if (!inStoryTray) {
        return false
    }
    val ownName = resourceEntryName(view)
    if (looksLikeStoryTrayAvatarName(ownName) || looksLikeStoryTraySizingName(ownName)) {
        storyRingCandidateViews[view] = true
        return true
    }
    if (looksLikeStoryRingName(ownName)) {
        storyRingCandidateViews[view] = true
        return true
    }
    if (looksLikeStoryRingName(view.javaClass.name)) {
        storyRingCandidateViews[view] = true
        return true
    }
    var parent = view.parent as? View
    var depth = 0
    while (parent != null && depth++ < 4) {
        if (looksLikeStoryRingName(resourceEntryName(parent)) || looksLikeStoryRingName(parent.javaClass.name)) {
            storyRingCandidateViews[view] = true
            return true
        }
        parent = parent.parent as? View
    }
    return false
}


internal fun InstagramHooks.looksLikeStoryRingName(value: String?): Boolean {
    val lower = value?.lowercase(Locale.US) ?: return false
    return lower.contains("reel_ring") || lower.contains("story_ring") ||
        lower.contains("avatarreel") || lower.contains("reelring") || lower.contains("storyring")
}


internal fun InstagramHooks.looksLikeStoryTrayAvatarName(value: String?): Boolean {
    val lower = value?.lowercase(Locale.US) ?: return false
    return lower == "avatar_view" || lower == "avatar_container" || lower == "avatar_image_view" ||
        lower == "seen_state" || lower.contains("reel_avatar") || lower.contains("story_avatar")
}


internal fun InstagramHooks.looksLikeStoryTraySizingName(value: String?): Boolean {
    val lower = value?.lowercase(Locale.US) ?: return false
    return lower == "reels_tray_container" || lower == "outer_container"
}


internal fun InstagramHooks.isStoryRingLayoutTarget(view: View): Boolean {
    return isStoryTraySpacingTarget(view)
}


internal fun InstagramHooks.isStoryTraySpacingTarget(view: View): Boolean {
    if (resourceEntryName(view)?.lowercase(Locale.US) != "outer_container") return false
    return isInsideHomeStoryTray(view) || looksLikeTopStoryTrayCell(view) || isResolvingHomeStoryTray()
}


internal fun InstagramHooks.looksLikeTopStoryTrayCell(view: View): Boolean {
    if (view !is ViewGroup) return false
    val height = view.height.takeIf { it > 0 } ?: view.layoutParams?.height ?: 0
    if (view.top > dp(420) || height !in dp(80)..dp(240)) return false
    return hasDescendantNamed(view, "avatar_view", 3) && hasDescendantNamed(view, "username", 3)
}


internal fun InstagramHooks.hasDescendantNamed(view: View, targetName: String, maxDepth: Int): Boolean {
    if (maxDepth < 0 || view !is ViewGroup) return false
    for (i in 0 until view.childCount) {
        val child = view.getChildAt(i)
        if (resourceEntryName(child)?.lowercase(Locale.US) == targetName) return true
        if (hasDescendantNamed(child, targetName, maxDepth - 1)) return true
    }
    return false
}


internal fun InstagramHooks.storyRingLayoutScaleFactor(view: View): Float {
    val factor = storyRingScaleFactor()
    if (!isStoryTraySpacingTarget(view)) return factor
    return if (factor < 1f) factor.coerceAtLeast(0.62f) else factor
}


internal fun InstagramHooks.isStoryRingVisualScaleTarget(view: View): Boolean {
    if (!isInsideHomeStoryTray(view) && !isInsideTopStoryTrayCell(view)) return false
    val name = resourceEntryName(view)?.lowercase(Locale.US).orEmpty()
    return (name == "avatar_view" && (!hasStorySeenStateDescendant(view) || isFullSlotTopStoryAvatarView(view))) ||
        name == "avatar_container" ||
        looksLikeStoryRingName(name) ||
        looksLikeStoryRingName(view.javaClass.name)
}


internal fun InstagramHooks.hasStorySeenStateDescendant(view: View): Boolean {
    if (view !is ViewGroup) return false
    fun scan(group: ViewGroup, depth: Int): Boolean {
        if (depth > 3) return false
        for (i in 0 until group.childCount) {
            val child = group.getChildAt(i)
            if (resourceEntryName(child)?.lowercase(Locale.US) == "seen_state") return true
            if (child is ViewGroup && scan(child, depth + 1)) return true
        }
        return false
    }
    return scan(view, 0)
}


internal fun InstagramHooks.allowStoryRingOverflow(view: View) {
    var parent = view.parent as? ViewGroup
    var depth = 0
    while (parent != null && depth++ < 4) {
        parent.clipChildren = false
        parent.clipToPadding = false
        parent = parent.parent as? ViewGroup
    }
}


internal fun InstagramHooks.applyStoryRingVisualTransform(view: View) {
    if (!isStoryRingVisualScaleTarget(view)) return
    val baseScale = storyRingScaleFactor()
    val scale = normalizedStoryRingVisualScale(view, baseScale)
    allowStoryRingOverflow(view)
    view.pivotX = view.width / 2f
    view.pivotY = view.height / 2f
    if (view.scaleX != scale) view.scaleX = scale
    if (view.scaleY != scale) view.scaleY = scale
    if (scale != 1f) logStoryRingTarget("transform", storyRingViewIdentity(view), scale, "1.0", scale)
}


internal fun InstagramHooks.normalizedStoryRingVisualScale(view: View, baseScale: Float): Float {
    if (baseScale >= 1f || !isInsideTopStoryTrayCell(view)) return baseScale
    val name = resourceEntryName(view)?.lowercase(Locale.US).orEmpty()
    if (name == "avatar_container" && isInsideFullSlotTopStoryAvatarView(view)) return 1f
    if (name != "avatar_container" && name != "avatar_view") return baseScale
    if (!isFullSlotTopStoryAvatarView(view)) return baseScale
    return (baseScale * baseScale).coerceAtLeast(0.36f)
}


internal fun InstagramHooks.isInsideFullSlotTopStoryAvatarView(view: View): Boolean {
    val parent = view.parent as? View ?: return false
    return resourceEntryName(parent)?.lowercase(Locale.US) == "avatar_view" && isFullSlotTopStoryAvatarView(parent)
}


internal fun InstagramHooks.isFullSlotTopStoryAvatarView(view: View): Boolean {
    if (resourceEntryName(view)?.lowercase(Locale.US) != "avatar_view") return false
    val parent = view.parent as? View ?: return false
    return parent.width > 0 && view.width >= parent.width - dp(4)
}


internal fun InstagramHooks.applyStoryTrayCellSpacingTransform(view: View) {
    if (!isStoryTraySpacingTarget(view)) return
    val factor = storyRingLayoutScaleFactor(view)
    val targetTranslation = if (factor == 1f) 0f else view.left * (factor - 1f)
    allowStoryRingOverflow(view)
    if (kotlin.math.abs(view.translationX - targetTranslation) > 0.5f) {
        view.translationX = targetTranslation
        if (factor != 1f) logStoryRingTarget("spacing", storyRingViewIdentity(view), factor, view.left, targetTranslation)
    }
}


internal fun InstagramHooks.isInsideHomeStoryTray(view: View): Boolean {
    var current: View? = view
    var depth = 0
    while (current != null && depth++ < 8) {
        if (looksLikeHomeStoryTrayContainerName(resourceEntryName(current)) ||
            looksLikeHomeStoryTrayContainerName(current.contentDescription?.toString()) ||
            looksLikeHomeStoryTrayContainerName(current.javaClass.name)
        ) return true
        current = current.parent as? View
    }
    return false
}


internal fun InstagramHooks.isInsideTopStoryTrayCell(view: View): Boolean {
    var current: View? = view
    var depth = 0
    while (current != null && depth++ < 5) {
        if (looksLikeTopStoryTrayCell(current)) return true
        current = current.parent as? View
    }
    return false
}


internal fun InstagramHooks.looksLikeHomeStoryTrayContainerName(value: String?): Boolean {
    val lower = value?.lowercase(Locale.US) ?: return false
    return lower.contains("reels_tray_container") || lower.contains("reels tray container") ||
        lower.contains("story_tray") || lower.contains("stories_tray")
}


internal fun InstagramHooks.storyRingViewIdentity(view: View): String {
    return "view:${resourceEntryName(view).orEmpty().ifBlank { view.javaClass.simpleName }}"
}


internal fun InstagramHooks.logStoryRingTarget(method: String, name: String, factor: Float, from: Any?, to: Any?) {
    val key = "$method:$name:$factor"
    if (!storyRingLoggedTargets.add(key)) return
    logInfo("Story ring scaled $name via $method factor=$factor from=$from to=$to")
}


internal fun InstagramHooks.applyStoryRingScale(view: View) {
    if (!isStoryRingCandidateFast(view)) return
    val scale = storyRingScaleFactor()
    view.layoutParams?.let { params ->
        if (maybeScaleStoryRingLayout(view, params, "attach")) view.layoutParams = params
    }
    applyStoryTrayCellSpacingTransform(view)
    applyStoryRingVisualTransform(view)
    if (view is ViewGroup) applyStoryRingTree(view)
}


internal fun InstagramHooks.isStoryRingCandidateFast(view: View): Boolean {
    storyRingCandidateViews[view]?.let { return it }
    val name = resourceEntryName(view)
    val trayNamed = looksLikeStoryRingName(name) ||
        looksLikeStoryTrayAvatarName(name) ||
        looksLikeStoryTraySizingName(name) ||
        looksLikeHomeStoryTrayContainerName(name)
    val description = view.contentDescription?.toString()
    val descriptionNamed = looksLikeStoryRingName(description) || looksLikeHomeStoryTrayContainerName(description)
    if (!trayNamed && !descriptionNamed) return false
    if (looksLikeHomeStoryTrayContainerName(name) ||
        looksLikeHomeStoryTrayContainerName(description) ||
        isInsideHomeStoryTray(view) ||
        isInsideTopStoryTrayCell(view) ||
        looksLikeTopStoryTrayCell(view)
    ) {
        storyRingCandidateViews[view] = true
        return true
    }
    return false
}


internal fun InstagramHooks.stackLooksLikeHomeStoryTraySurface(): Boolean {
    return Thread.currentThread().stackTrace.take(40).any { frame ->
        val text = "${frame.className}.${frame.methodName}".lowercase(Locale.US)
        !text.contains("direct") && !text.contains("message") && !text.contains("inbox") &&
            (text.contains("storytray") || text.contains("storiestray") ||
                text.contains("reeltray") || text.contains("reelstray") ||
                text.contains("avatarreel"))
    }
}


internal fun InstagramHooks.applyNavigationTabRules(view: View) {
    if (!isNavigationCustomizationActive()) return
    if (view is ViewGroup && isLikelyNavigationTabBarContainer(view)) applyNavigationTabBar(view)
    val key = navigationTabKeyForScopedView(view) ?: return
    applySingleNavigationTabVisibility(view, key)
}


internal fun InstagramHooks.isLikelyNavigationCustomizationTarget(view: View): Boolean {
    if (nativeNavigationTabKeys.containsKey(view)) return true
    if ((view.parent as? ViewGroup) in nativeNavigationTabBars) return true
    if (view is ViewGroup && isLikelyNavigationTabBarContainer(view)) return true
    return navigationTabKeyForScopedView(view) != null
}


internal fun InstagramHooks.isLikelyNavigationTabBarContainer(group: ViewGroup): Boolean {
    if (group in nativeNavigationTabBars) return true
    val name = resourceEntryName(group)?.lowercase(Locale.US).orEmpty()
    val height = maxOf(group.height, group.measuredHeight)
    val bottom = viewBottomOnScreen(group)
    val nearBottom = bottom > 0 && bottom >= rootScreenHeight(group) - dp(220)
    if (name == "tab_bar" || name == "bottom_navigation" || name == "bottom_nav" || name == "navigation_bar") return true
    if (name.contains("tab_bar") || name.contains("bottom_nav") || name.contains("navigation_bar")) {
        return height <= dp(140) || nearBottom
    }
    if (group.childCount !in 3..8 || height <= 0 || height > dp(150) || !nearBottom) return false
    return navigationSignalCount(collectShortViewText(group, 0).lowercase(Locale.US)) >= 3
}


internal fun InstagramHooks.viewBottomOnScreen(view: View): Int {
    val location = IntArray(2)
    return runCatching {
        view.getLocationOnScreen(location)
        location[1] + maxOf(view.height, view.measuredHeight)
    }.getOrDefault(0)
}


internal fun InstagramHooks.navigationSignalCount(text: String): Int {
    var count = 0
    if (text.contains("home") || text.contains("feed")) count++
    if (text.contains("search") || text.contains("explore")) count++
    if (text.contains("reel") || text.contains("clip")) count++
    if (text.contains("direct") || text.contains("inbox") || text.contains("message")) count++
    if (text.contains("profile") || text.contains("account") || text.contains("user_tab")) count++
    if (text.contains("create") || text.contains("new_post") || text.contains("plus")) count++
    if (text.contains("shop")) count++
    return count
}


internal fun InstagramHooks.navigationTabKeyForScopedView(view: View): String? {
    nativeNavigationTabKeys[view]?.let { return it }
    val name = resourceEntryName(view)?.lowercase(Locale.US).orEmpty()
    val parent = view.parent as? ViewGroup
    if (parent in nativeNavigationTabBars || (parent != null && isLikelyNavigationTabBarContainer(parent))) {
        return when (name) {
            "feed_tab", "home_tab" -> "home"
            "search_tab", "explore_tab" -> "search"
            "clips_tab", "reels_tab", "reel_tab" -> "reels"
            "create_tab", "creation_tab", "new_post_tab" -> "create"
            "direct_tab", "inbox_tab", "messages_tab" -> "direct"
            "shop_tab" -> "shop"
            "profile_tab", "user_tab", "account_tab" -> "profile"
            else -> nativeNavigationTabKeyInTree(view, 0)
        }
    }
    return null
}


internal fun InstagramHooks.rootScreenHeight(view: View): Int {
    val root = view.rootView
    return root?.height?.takeIf { it > 0 } ?: view.resources.displayMetrics.heightPixels
}


internal fun InstagramHooks.applyNavigationTabBar(group: ViewGroup) {
    if (!isNavigationCustomizationActive()) return
    val count = group.childCount
    if (count !in 3..10 && group !in nativeNavigationTabBars) return
    val groupHint = collectShortViewText(group, 0).lowercase(Locale.US)
    val looksLikeTabBar = groupHint.contains("tab") || groupHint.contains("nav") ||
        groupHint.contains("bottom") || groupHint.contains("navigation")
    val tabs = directNavigationTabChildren(group).toMutableList()
    val resolvedTabs = if (tabs.count { it.key != null } >= 3) {
        tabs
    } else if (looksLikeTabBar && count in 5..7 && tabs.size >= 4) {
        val defaults = listOf("home", "search", "reels", "create", "direct", "shop", "profile")
        tabs.map { if (it.key == null) it.copy(key = defaults.getOrNull(it.originalIndex)) else it }
    } else {
        return
    }
    if (resolvedTabs.size < 4 || resolvedTabs.count { it.key != null } < 3) return

    val hidden = effectiveHiddenNavigationTabs()
    val order = parseNavigationOrder(state.navigationTabOrder)
    val orderIndex = order.withIndex().associate { it.value to it.index }
    val sorted = resolvedTabs.sortedWith(
        compareBy<NavigationTabView> { tab -> tab.key?.let { orderIndex[it] } ?: 1000 + tab.originalIndex }
            .thenBy { it.originalIndex }
    )
    val signature = resolvedTabs.joinToString("|") { "${it.key}:${it.originalIndex}:${it.view.visibility}" } +
        ";hidden=${hidden.joinToString(",")};order=${order.joinToString(",")}"
    if (navigationAppliedBars[group] == signature) return

    resolvedTabs.forEach { tab ->
        val key = tab.key ?: return@forEach
        navigationObservedTabKeys += key
        if (key in hidden) {
            if (tab.view.visibility != View.GONE) tab.view.visibility = View.GONE
            navigationHiddenViews += tab.view
        } else if (navigationHiddenViews.remove(tab.view) && tab.view.visibility == View.GONE) {
            tab.view.visibility = View.VISIBLE
        }
    }

    if (sorted.map { it.view } != (0 until count).map { group.getChildAt(it) }) {
        runCatching {
            sorted.forEach { group.removeView(it.view) }
            sorted.forEach { group.addView(it.view) }
        }
    }
    navigationAppliedBars[group] = signature
}


internal fun InstagramHooks.directNavigationTabChildren(group: ViewGroup): List<NavigationTabView> {
    val tabs = mutableListOf<NavigationTabView>()
    for (index in 0 until group.childCount) {
        val child = group.getChildAt(index)
        val key = inferNavigationTabKey(child, index, group.childCount)
        if (key != null || child.isClickable || child.hasOnClickListeners()) tabs += NavigationTabView(child, key, index)
    }
    if (tabs.count { it.key != null } >= 3 || tabs.size >= 4) return fillNavigationPositionKeys(tabs)

    val leaves = mutableListOf<View>()
    collectNavigationTabLeaves(group, leaves, 0, IntArray(1))
    val slots = LinkedHashMap<View, String?>()
    leaves.forEach { leaf ->
        val slot = topChildUnder(group, leaf) ?: return@forEach
        val key = inferNavigationTabKey(leaf, -1, -1)
        if (!slots.containsKey(slot) || slots[slot] == null) slots[slot] = key
    }
    val slotViews = slots.keys.sortedBy(::centerXOnScreen)
    if (slotViews.size in 3..8) {
        val nested = slotViews.mapIndexed { index, slot ->
            NavigationTabView(slot, slots[slot] ?: positionNavigationFallbackKey(index, slotViews.size), group.indexOfChild(slot))
        }
        if (nested.count { it.key != null } >= 3) return nested
    }
    return fillNavigationPositionKeys(tabs)
}


internal fun InstagramHooks.applySingleNavigationTabVisibility(view: View, key: String) {
    val hidden = effectiveHiddenNavigationTabs()
    if (key in hidden) {
        if (view.visibility != View.GONE) view.visibility = View.GONE
        navigationHiddenViews += view
    } else if (navigationHiddenViews.remove(view) && view.visibility == View.GONE) {
        view.visibility = View.VISIBLE
    }
}


internal fun InstagramHooks.maybeClickDefaultNavigationTab(tabView: View, key: String) {
    val target = normalizeNavigationTabKey(state.navigationDefaultTab) ?: return
    if (target == "home" || target != key || target in effectiveHiddenNavigationTabs()) return
    val root = tabView.rootView ?: tabView
    val clickKey: Any = findActivity(tabView.context) ?: root
    if (navigationDefaultClickedTargets[clickKey] == true) return
    fun click() {
        if (navigationDefaultClickedTargets[clickKey] == true) return
        if (tabView.visibility != View.VISIBLE) return
        if (tabView.performClick() && tabView.isAttachedToWindow) navigationDefaultClickedTargets[clickKey] = true
    }
    mainHandler.postAtFrontOfQueue { click() }
    mainHandler.post { click() }
    mainHandler.postDelayed({ click() }, 24L)
    mainHandler.postDelayed({ click() }, 80L)
    mainHandler.postDelayed({ click() }, 180L)
}


internal fun InstagramHooks.inferNavigationTabKey(view: View, index: Int, count: Int): String? {
    nativeNavigationTabKeyInTree(view, 0)?.let { return it }
    val text = collectShortViewText(view, 0).lowercase(Locale.US)
    val key = when {
        text.contains("home") || text.contains("feed") -> "home"
        text.contains("search") || text.contains("explore") -> "search"
        text.contains("reel") || text.contains("clip") -> "reels"
        text.contains("create") || text.contains("new_post") || text.contains("plus") -> "create"
        text.contains("direct") || text.contains("inbox") || text.contains("message") || text.contains("messenger") -> "direct"
        text.contains("shop") -> "shop"
        text.contains("profile") || text.contains("avatar") || text.contains("account") || text.contains("user_tab") -> "profile"
        else -> null
    }
    if (key != null) return key
    return positionNavigationFallbackKey(index, count)
}


internal fun InstagramHooks.nativeNavigationTabKeyInTree(view: View?, depth: Int): String? {
    if (view == null || depth > 5) return null
    nativeNavigationTabKeys[view]?.let { return it }
    if (view is ViewGroup) {
        for (index in 0 until view.childCount) nativeNavigationTabKeyInTree(view.getChildAt(index), depth + 1)?.let { return it }
    }
    return null
}


internal fun InstagramHooks.collectNavigationTabLeaves(view: View, out: MutableList<View>, depth: Int, visited: IntArray) {
    if (depth > 8 || visited[0]++ > 220 || out.size > 24) return
    if (view.visibility == View.VISIBLE && view.width > 0 && view.height > 0) {
        val key = inferNavigationTabKey(view, -1, -1)
        if (key != null || view.isClickable || view.hasOnClickListeners()) out += view
    }
    if (view !is ViewGroup) return
    for (index in 0 until view.childCount) collectNavigationTabLeaves(view.getChildAt(index), out, depth + 1, visited)
}


internal fun InstagramHooks.fillNavigationPositionKeys(tabs: List<NavigationTabView>): List<NavigationTabView> {
    if (tabs.isEmpty()) return tabs
    val sorted = tabs.sortedBy { centerXOnScreen(it.view) }
    val fallback = sorted.mapIndexedNotNull { index, tab ->
        if (tab.key == null) tab.view to positionNavigationFallbackKey(index, sorted.size) else null
    }.toMap()
    if (fallback.isEmpty()) return tabs
    return tabs.map { if (it.key == null) it.copy(key = fallback[it.view]) else it }
}


internal fun InstagramHooks.positionNavigationFallbackKey(index: Int, count: Int): String? {
    if (index < 0) return null
    val common = when (count) {
        4 -> listOf("home", "search", "reels", "profile")
        5 -> listOf("home", "search", "reels", "direct", "profile")
        6 -> listOf("home", "search", "reels", "create", "direct", "profile")
        7 -> listOf("home", "search", "reels", "create", "direct", "shop", "profile")
        else -> return null
    }
    return common.getOrNull(index)
}


internal fun InstagramHooks.topChildUnder(ancestor: ViewGroup, descendant: View): View? {
    var current: View? = descendant
    while (current != null && current !== ancestor) {
        val parent = current.parent as? View ?: return null
        if (parent === ancestor) return current
        current = parent
    }
    return null
}


internal fun InstagramHooks.centerXOnScreen(view: View): Int {
    val location = IntArray(2)
    runCatching { view.getLocationOnScreen(location) }
    return location[0] + view.width / 2
}


internal fun InstagramHooks.collectShortViewText(view: View, depth: Int): String {
    if (depth > 2) return ""
    val own = buildString {
        append(' ').append(resourceEntryName(view).orEmpty())
        append(' ').append(view.contentDescription?.toString().orEmpty())
        append(' ').append(view.javaClass.name)
        if (view is TextView) append(' ').append(view.text?.toString().orEmpty())
    }
    if (view !is ViewGroup) return own
    return buildString {
        append(own)
        for (i in 0 until view.childCount.coerceAtMost(6)) {
            append(' ').append(collectShortViewText(view.getChildAt(i), depth + 1))
        }
    }
}


internal fun InstagramHooks.effectiveHiddenNavigationTabs(current: InstagramFeatureState = state): Set<String> {
    val hidden = LinkedHashSet(parseCsv(current.navigationTabHidden))
    if (current.disableFeed) hidden += "home"
    if (current.disableReels || current.disableReelsExceptDM) hidden += "reels"
    if (current.disableExplore) hidden += "search"
    return hidden
}


internal fun InstagramHooks.hasHiddenNavigationTargets(current: InstagramFeatureState = state): Boolean {
    if (current.navigationTabHidden.isBlank() &&
        !current.disableFeed &&
        !current.disableReels &&
        !current.disableReelsExceptDM &&
        !current.disableExplore
    ) return false
    return effectiveHiddenNavigationTabs(current).isNotEmpty()
}


internal fun InstagramHooks.parseCsv(value: String): Set<String> {
    return value.split(",").mapNotNull(::normalizeNavigationTabKey).toSet()
}


internal fun InstagramHooks.parseNavigationOrder(value: String): List<String> {
    val defaults = listOf("home", "search", "reels", "create", "direct", "shop", "profile")
    val parsed = value.split(",").mapNotNull(::normalizeNavigationTabKey).filter { it in defaults }.distinct()
    return (parsed + defaults).distinct()
}


internal fun InstagramHooks.normalizeNavigationTabKey(value: String?): String? {
    val key = value?.trim()?.lowercase(Locale.US)?.replace(" ", "_")
    return when (key) {
        "explore" -> "search"
        "clips", "reel" -> "reels"
        "inbox", "dm", "messages" -> "direct"
        "home", "search", "reels", "create", "direct", "shop", "profile" -> key
        else -> null
    }
}


internal fun InstagramHooks.isNavigationCustomizationActive(current: InstagramFeatureState = state): Boolean {
    if (current.enableNavigationTabCustomization) return true
    val hidden = effectiveHiddenNavigationTabs(current)
    val order = current.navigationTabOrder.trim().replace(" ", "").lowercase(Locale.US)
    val default = normalizeNavigationTabKey(current.navigationDefaultTab)
    return hidden.isNotEmpty() ||
        (order.isNotEmpty() && order != "home,search,reels,create,direct,shop,profile") ||
        (default != null && default != "home")
}


internal fun InstagramHooks.clickDefaultNavigationTab(activity: Activity) {
    if (!isNavigationCustomizationActive()) return
    val target = normalizeNavigationTabKey(state.navigationDefaultTab)?.takeIf { it != "home" } ?: return
    val hidden = effectiveHiddenNavigationTabs()
    if (target in hidden) return
    if (navigationDefaultClickedTargets[activity] == true) return
    val root = activity.window?.decorView ?: return
    fun clickMatching() {
        if (navigationDefaultClickedTargets[activity] == true) return
        val clicked = findView(root) { view ->
            val resourceName = resourceEntryName(view).orEmpty().lowercase()
            val contentDesc = view.contentDescription?.toString().orEmpty().lowercase()
            val name = resourceName + " " + contentDesc + " " + (view as? TextView)?.text?.toString().orEmpty().lowercase()
            // Require it to be in a tab bar or have a specific tab-like name, and exactly match the target to avoid "share to direct"
            val isTabBarChild = buildList {
                var p = view.parent
                while (p is View) {
                    add(resourceEntryName(p).orEmpty().lowercase())
                    p = p.parent
                }
            }.any { it.contains("tab_bar") || it.contains("tabbar") || it.contains("bottom_nav") }
            
            (isTabBarChild || resourceName.contains("tab")) && name.contains(target) && view.isClickable
        }?.performClick() == true
        if (clicked) navigationDefaultClickedTargets[activity] = true
    }
    root.post { clickMatching() }
    root.postDelayed({ clickMatching() }, 80L)
    root.postDelayed({ clickMatching() }, 180L)
    root.postDelayed({ clickMatching() }, 450L)
}


internal fun InstagramHooks.wireInstagramEntryPoints(activity: Activity) {
    currentActivity = activity
    val root = activity.window?.decorView ?: return
    ensureEntryPointIdsCached(activity)

    if (shouldUseHomeSettingsLongPressFallback()) {
        entryFeedTabId.takeIf { it != 0 }?.let { root.findViewById<View>(it) }?.let {
            processHomeSettingsFallbackView(activity, it)
        }
    }

    var anySearchFound = false
    entrySearchTabId.takeIf { it != 0 }?.let { root.findViewById<View>(it) }?.let {
        processSearchView(activity, it, "search_tab")
        anySearchFound = true
    }
    if (!anySearchFound) {
        entryActionBarEndId.takeIf { it != 0 }?.let { root.findViewById<View>(it) }?.let {
            processSearchView(activity, it, "action_bar_end_action_buttons")
            anySearchFound = true
        }
    }

    entryInboxButtonId.takeIf { it != 0 }?.let { root.findViewById<View>(it) }?.let {
        applyInboxLongPress(activity, it)
    }
    entryDirectTabId.takeIf { it != 0 }?.let { root.findViewById<View>(it) }?.let {
        applyInboxLongPress(activity, it)
    }
    if (state.enableDmAnyFileUpload) {
        ensureUploadButton(activity)
    }
    if (state.enableUploadInstantsFromGallery) {
        scheduleInstantUploadButtonPass(activity)
    }
    if (!anySearchFound) retrySearchEntryPointWiringAfterLayout(activity, root)
    else entryPointSearchWiringDone[activity] = true
    applyGhostIndicator(activity)
}


internal fun InstagramHooks.ensureEntryPointIdsCached(activity: Activity) {
    if (entryFeedTabId != 0 && entrySearchTabId != 0 && entryActionBarEndId != 0 &&
        entryInboxButtonId != 0 && entryDirectTabId != 0
    ) return
    runCatching {
        val pkg = activity.packageName
        val resources = activity.resources
        if (entryFeedTabId == 0) entryFeedTabId = resources.getIdentifier("feed_tab", "id", pkg)
        if (entrySearchTabId == 0) entrySearchTabId = resources.getIdentifier("search_tab", "id", pkg)
        if (entryActionBarEndId == 0) entryActionBarEndId = resources.getIdentifier("action_bar_end_action_buttons", "id", pkg)
        if (entryInboxButtonId == 0) entryInboxButtonId = resources.getIdentifier("action_bar_inbox_button", "id", pkg)
        if (entryDirectTabId == 0) entryDirectTabId = resources.getIdentifier("direct_tab", "id", pkg)
    }.onFailure { logError("Failed to cache Instagram entry-point ids", it) }
}


internal fun InstagramHooks.retrySearchEntryPointWiringAfterLayout(activity: Activity, root: View) {
    if (entryPointSearchWiringDone[activity] == true) return
    if (!entryPointLayoutRetries.add(activity)) return
    root.viewTreeObserver.addOnGlobalLayoutListener(object : android.view.ViewTreeObserver.OnGlobalLayoutListener {
        override fun onGlobalLayout() {
            if (!root.isAttachedToWindow) {
                runCatching { root.viewTreeObserver.removeOnGlobalLayoutListener(this) }
                entryPointLayoutRetries.remove(activity)
                return
            }
            var found = false
            if (shouldUseHomeSettingsLongPressFallback()) {
                entryFeedTabId.takeIf { it != 0 }?.let { root.findViewById<View>(it) }?.let {
                    processHomeSettingsFallbackView(activity, it)
                }
            }
            entrySearchTabId.takeIf { it != 0 }?.let { root.findViewById<View>(it) }?.let {
                processSearchView(activity, it, "search_tab")
                found = true
            }
            if (!found) {
                entryActionBarEndId.takeIf { it != 0 }?.let { root.findViewById<View>(it) }?.let {
                    processSearchView(activity, it, "action_bar_end_action_buttons")
                    found = true
                }
            }
            if (found) {
                runCatching { root.viewTreeObserver.removeOnGlobalLayoutListener(this) }
                entryPointLayoutRetries.remove(activity)
                entryPointSearchWiringDone[activity] = true
            }
        }
    })
}


internal fun InstagramHooks.processEntryPointCandidate(view: View) {
    val id = view.id
    if (entryFeedTabId != 0 &&
        entrySearchTabId != 0 &&
        entryActionBarEndId != 0 &&
        entryInboxButtonId != 0 &&
        entryDirectTabId != 0 &&
        id != entryFeedTabId &&
        id != entrySearchTabId &&
        id != entryActionBarEndId &&
        id != entryInboxButtonId &&
        id != entryDirectTabId
    ) return
    val activity = currentActivity ?: findActivity(view.context) ?: return
    ensureEntryPointIdsCached(activity)
    when (id) {
        entryFeedTabId -> if (entryFeedTabId != 0 && shouldUseHomeSettingsLongPressFallback()) {
            processHomeSettingsFallbackView(activity, view)
            return
        }
        entrySearchTabId -> if (entrySearchTabId != 0) {
            processSearchView(activity, view, "search_tab")
            return
        }
        entryActionBarEndId -> if (entryActionBarEndId != 0) {
            processSearchView(activity, view, "action_bar_end_action_buttons")
            return
        }
        entryInboxButtonId -> if (entryInboxButtonId != 0) {
            applyInboxLongPress(activity, view)
            return
        }
        entryDirectTabId -> if (entryDirectTabId != 0) {
            applyInboxLongPress(activity, view)
            return
        }
    }
    if (entryFeedTabId != 0 &&
        entrySearchTabId != 0 &&
        entryActionBarEndId != 0 &&
        entryInboxButtonId != 0 &&
        entryDirectTabId != 0
    ) return
    val name = resourceEntryName(view).orEmpty()
    when {
        ((entryFeedTabId != 0 && id == entryFeedTabId) || name == "feed_tab") && shouldUseHomeSettingsLongPressFallback() ->
            processHomeSettingsFallbackView(activity, view)
        (entrySearchTabId != 0 && id == entrySearchTabId) || name == "search_tab" ->
            processSearchView(activity, view, "search_tab")
        (entryActionBarEndId != 0 && id == entryActionBarEndId) || name == "action_bar_end_action_buttons" ->
            processSearchView(activity, view, "action_bar_end_action_buttons")
        (entryInboxButtonId != 0 && id == entryInboxButtonId) || name == "action_bar_inbox_button" ->
            applyInboxLongPress(activity, view)
        (entryDirectTabId != 0 && id == entryDirectTabId) || name == "direct_tab" ->
            applyInboxLongPress(activity, view)
    }
}


internal fun InstagramHooks.processSearchView(activity: Activity, view: View, idName: String) {
    if (idName == "action_bar_end_action_buttons" && view is ViewGroup) {
        for (i in 0 until view.childCount) {
            val child = view.getChildAt(i)
            val description = child.contentDescription?.toString()?.lowercase(Locale.US).orEmpty()
            if (description.contains("search")) applySearchLongPress(activity, child)
        }
    } else {
        applySearchLongPress(activity, view)
    }
}


internal fun InstagramHooks.processHomeSettingsFallbackView(activity: Activity, view: View) {
    if (!shouldUseHomeSettingsLongPressFallback()) return
    applySearchLongPress(activity, view)
}


internal fun InstagramHooks.shouldUseHomeSettingsLongPressFallback(): Boolean {
    return "search" in effectiveHiddenNavigationTabs()
}


internal fun InstagramHooks.applySearchLongPress(activity: Activity, view: View) {
    if (searchHookedViews.add(view)) {
        logInfo("Hooked Instagram search long-press settings entry")
    }
    view.isLongClickable = true
    view.setOnLongClickListener {
        showPurrfectInstaOptionsDialog(activity)
        vibrate(activity)
        true
    }
}


internal fun InstagramHooks.applyInboxLongPress(activity: Activity, view: View) {
    if (inboxHookedViews.add(view)) {
        logInfo("Hooked Instagram inbox/direct long-press ghost toggle")
    }
    view.isLongClickable = true
    view.setOnLongClickListener {
        toggleSelectedGhostOptions(activity)
        vibrate(activity)
        true
    }
}


internal fun InstagramHooks.handleEntryPointLongPress(view: View): Boolean {
    val activity = currentActivity ?: findActivity(view.context) ?: return false
    ensureEntryPointIdsCached(activity)
    val name = resourceEntryName(view).orEmpty()
    if (shouldUseHomeSettingsLongPressFallback() && isHomeEntryPointView(view, activity, name)) {
        showPurrfectInstaOptionsDialog(activity)
        vibrate(activity)
        return true
    }
    if (isSearchEntryPointView(view, activity, name)) {
        showPurrfectInstaOptionsDialog(activity)
        vibrate(activity)
        return true
    }
    val isInbox = (entryInboxButtonId != 0 && view.id == entryInboxButtonId) ||
        (entryDirectTabId != 0 && view.id == entryDirectTabId) ||
        name == "action_bar_inbox_button" ||
        name == "direct_tab"
    if (isInbox) {
        toggleSelectedGhostOptions(activity)
        vibrate(activity)
        return true
    }
    return false
}


internal fun InstagramHooks.isSearchEntryPointView(view: View, activity: Activity, viewName: String = resourceEntryName(view).orEmpty()): Boolean {
    ensureEntryPointIdsCached(activity)
    if ((entrySearchTabId != 0 && view.id == entrySearchTabId) || viewName == "search_tab") return true

    val description = view.contentDescription?.toString()?.lowercase(Locale.US).orEmpty()
    val isSearchish = description.contains("search") || viewName.contains("search")
    if ((entryActionBarEndId != 0 && view.id == entryActionBarEndId) || viewName == "action_bar_end_action_buttons") {
        return isSearchish || view is ViewGroup
    }

    var parent = view.parent as? View
    repeat(8) {
        val node = parent ?: return@repeat
        val name = resourceEntryName(node).orEmpty()
        if ((entrySearchTabId != 0 && node.id == entrySearchTabId) || name == "search_tab") return true
        val isActionBarEnd = (entryActionBarEndId != 0 && node.id == entryActionBarEndId) ||
            name == "action_bar_end_action_buttons"
        if (isActionBarEnd && isSearchish) return true
        parent = node.parent as? View
    }
    return false
}


internal fun InstagramHooks.showPurrfectInstaOptionsDialog(activity: Activity) {
    currentSettingsDialog?.takeIf { it.isShowing }?.dismiss()
    currentSettingsDialog = null

    val layout = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, dp(8), 0, dp(12))
        background = GradientDrawable().apply {
            setColor(Color.rgb(28, 28, 30))
            cornerRadii = floatArrayOf(40f, 40f, 40f, 40f, 0f, 0f, 0f, 0f)
        }
    }
    layout.addView(createDragHandle(activity))
    layout.addView(createDialogTitle(activity, "PurrfectInsta"))
    layout.addView(createDivider(activity))
    hostFeatureSections().forEach { section ->
        layout.addView(createActionRow(activity, section.title) {
            showFeatureSectionDialog(activity, section)
        })
    }
    layout.addView(createDivider(activity))
    layout.addView(createActionRow(activity, "Activity History") {
        currentSettingsDialog?.dismiss()
        InstagramActivityHistoryDialog.show(activity)
    })
    layout.addView(createActionRow(activity, "Analytics") {
        currentSettingsDialog?.dismiss()
        InstagramFollowerListLogger.show(activity, lastInstagramUserSession)
    })
    layout.addView(createActionRow(activity, "Backup & Restore") {
        showBackupRestoreSection(activity)
    })
    layout.addView(createActionRow(activity, "About") {
        showAboutSection(activity)
    })
    layout.addView(createActionRow(activity, "Restart App") {
        showRestartSection(activity)
    })
    layout.addView(createActionRow(activity, "Clear Hooks Cache") {
        showClearHooksCacheSection(activity)
    })
    layout.addView(createActionRow(activity, "Close", Color.rgb(255, 69, 58)) {
        currentSettingsDialog?.dismiss()
    })

    val scroll = ScrollView(activity).apply { addView(layout) }
    currentSettingsDialog = createBottomDialog(activity, scroll).also { it.show() }
}


internal fun InstagramHooks.showHostActionSection(activity: Activity, title: String, buildContent: LinearLayout.() -> Unit) {
    currentSettingsDialog?.dismiss()
    val content = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, dp(8), 0, dp(12))
        background = GradientDrawable().apply {
            setColor(Color.rgb(28, 28, 30))
            cornerRadii = floatArrayOf(40f, 40f, 40f, 40f, 0f, 0f, 0f, 0f)
        }
    }
    content.addView(createDragHandle(activity))
    content.addView(createActionRow(activity, "<  $title", Color.rgb(10, 132, 255)) {
        showPurrfectInstaOptionsDialog(activity)
    })
    content.addView(createDivider(activity))
    content.buildContent()
    content.addView(createDivider(activity))
    content.addView(createActionRow(activity, "Back", Color.rgb(10, 132, 255)) {
        showPurrfectInstaOptionsDialog(activity)
    })
    val scroll = ScrollView(activity).apply { addView(content) }
    currentSettingsDialog = createBottomDialog(activity, scroll).also { it.show() }
}


internal fun InstagramHooks.showBackupRestoreSection(activity: Activity) {
    showHostActionSection(activity, "Backup & Restore") {
        addView(createActionRow(activity, "Backup Settings", Color.rgb(48, 209, 88)) {
            exportInstagramSettingsBackup(activity)
        })
        addView(createActionRow(activity, "Restore Settings", Color.rgb(10, 132, 255)) {
            importInstagramSettingsBackup(activity)
        })
    }
}


internal fun InstagramHooks.showAboutSection(activity: Activity) {
    showHostActionSection(activity, "About") {
        addView(createDialogTitle(activity, "InstaEclipse \uD83C\uDF18"))
        addView(TextView(activity).apply {
            text = "Created by @reso7200"
            setTextColor(Color.rgb(142, 142, 147))
            textSize = 14f
            gravity = Gravity.CENTER
            setPadding(dp(24), 0, dp(24), dp(14))
        })
        addView(createActionRow(activity, "GitHub", Color.rgb(10, 132, 255)) {
            openUrl(activity, "https://github.com/ReSo7200/InstaEclipse")
        })
        addView(createActionRow(activity, "Telegram", Color.rgb(41, 182, 246)) {
            openUrl(activity, "https://t.me/purrfect_tg")
        })
    }
}


internal fun InstagramHooks.showRestartSection(activity: Activity) {
    showHostActionSection(activity, "Restart App") {
        addView(TextView(activity).apply {
            text = "Clear app cache and restart?"
            setTextColor(Color.WHITE)
            textSize = 18f
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(18), dp(24), dp(18))
        })
        addView(createActionRow(activity, "Restart Now", Color.rgb(255, 69, 58)) {
            restartInstagram(activity)
        })
    }
}


internal fun InstagramHooks.showClearHooksCacheSection(activity: Activity) {
    showHostActionSection(activity, "Clear Hooks Cache") {
        addView(TextView(activity).apply {
            text = "This will force InstaEclipse to re-scan Instagram on next launch. The app will restart."
            setTextColor(Color.WHITE)
            textSize = 16f
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(18), dp(24), dp(18))
        })
        addView(createActionRow(activity, "Clear Cache & Restart", Color.rgb(255, 159, 10)) {
            InstagramDexKitCache.clearCache()
            restartInstagram(activity)
        })
    }
}


internal fun InstagramHooks.showFeatureSectionDialog(activity: Activity, section: HostFeatureSection) {
    currentSettingsDialog?.dismiss()
    val content = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, dp(8), 0, dp(12))
        background = GradientDrawable().apply {
            setColor(Color.rgb(28, 28, 30))
            cornerRadii = floatArrayOf(40f, 40f, 40f, 40f, 0f, 0f, 0f, 0f)
        }
    }
    content.addView(createDragHandle(activity))
    content.addView(createActionRow(activity, "<  ${section.title}", Color.rgb(10, 132, 255)) {
        showPurrfectInstaOptionsDialog(activity)
    })
    content.addView(createDivider(activity))
    section.features.forEach { feature ->
        when (feature) {
            is HostFeature.BooleanFeature -> content.addView(createSwitchRow(activity, feature))
            is HostFeature.StringFeature -> content.addView(createStringRow(activity, feature))
            is HostFeature.SliderFeature -> content.addView(createSliderRow(activity, feature))
            is HostFeature.ActionFeature -> content.addView(
                createActionRow(activity, feature.label, feature.color) {
                    feature.action(activity)
                }
            )
        }
    }
    content.addView(createDivider(activity))
    content.addView(createActionRow(activity, "Back", Color.rgb(10, 132, 255)) {
        showPurrfectInstaOptionsDialog(activity)
    })
    val scroll = ScrollView(activity).apply { addView(content) }
    currentSettingsDialog = createBottomDialog(activity, scroll).also { it.show() }
}


internal fun InstagramHooks.createSwitchRow(activity: Activity, feature: HostFeature.BooleanFeature): View {
    val row = LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(24), dp(8), dp(20), dp(8))
        isClickable = true
    }
    val label = TextView(activity).apply {
        text = feature.label
        setTextColor(Color.WHITE)
        textSize = 16f
    }
    val toggle = Switch(activity).apply {
        isChecked = feature.value(state)
        thumbTintList = switchThumbTint()
        trackTintList = switchTrackTint()
    }
    row.addView(label, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
    row.addView(toggle)
    row.setOnClickListener { toggle.isChecked = !toggle.isChecked }
    toggle.setOnCheckedChangeListener { _, checked ->
        feature.update?.invoke(activity, checked) ?: persistBooleanFeatureUpdate(feature.key, checked)
    }
    return row
}


internal fun InstagramHooks.createSliderRow(activity: Activity, feature: HostFeature.SliderFeature): View {
    val container = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(24), dp(10), dp(20), dp(10))
    }
    val current = feature.value(state).coerceIn(feature.min, feature.max)
    val label = TextView(activity).apply {
        text = "${feature.label}: ${feature.display(current)}"
        setTextColor(Color.WHITE)
        textSize = 16f
    }
    val row = LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    val slider = SeekBar(activity).apply {
        max = ((feature.max - feature.min) / feature.step).roundToInt()
        progress = ((current - feature.min) / feature.step).roundToInt().coerceIn(0, max)
    }
    val reset = Button(activity).apply {
        text = "Reset"
        setTextColor(Color.WHITE)
        backgroundTintList = ColorStateList.valueOf(Color.rgb(58, 58, 60))
    }
    row.addView(slider, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
    row.addView(reset, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
    container.addView(label)
    container.addView(row)
    fun persist(progress: Int) {
        val value = (feature.min + progress * feature.step).coerceIn(feature.min, feature.max)
        label.text = "${feature.label}: ${feature.display(value)}"
        feature.update(activity, value)
    }
    slider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
            if (fromUser) persist(progress)
        }

        override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
        override fun onStopTrackingTouch(seekBar: SeekBar?) {
            persist(seekBar?.progress ?: slider.progress)
        }
    })
    reset.setOnClickListener {
        slider.progress = ((feature.defaultValue - feature.min) / feature.step).roundToInt().coerceIn(0, slider.max)
        persist(slider.progress)
    }
    return container
}


internal fun InstagramHooks.createStringRow(activity: Activity, feature: HostFeature.StringFeature): View {
    if (feature.key == "dmMarkSeenControlMode") {
        return createActionRow(activity, "${feature.label}: ${dmMarkSeenModeLabel(feature.value(state))}") {
            val values = arrayOf("eye", "hold_gallery")
            val labels = arrayOf<CharSequence>("Eye icon", "Tap and hold gallery icon")
            val currentIndex = values.indexOf(feature.value(state)).takeIf { it >= 0 } ?: 0
            AlertDialog.Builder(activity)
                .setTitle(feature.label)
                .setSingleChoiceItems(labels, currentIndex) { dialog, which ->
                    persistStringFeatureUpdate(feature.key, values[which])
                    dialog.dismiss()
                    findHostFeatureSectionContaining(feature.key)
                        ?.let { showFeatureSectionDialog(activity, it) }
                }
                .setNegativeButton("Cancel", null)
                .show()
        }
    }
    if (feature.key == "hiddenChatNames") {
        return createActionRow(activity, "${feature.label}: ${parseChatNameLines(feature.value(state)).size} selected") {
            showHiddenChatsPicker(activity)
        }
    }
    return createActionRow(activity, "${feature.label}: ${feature.value(state).ifBlank { "not set" }}") {
        val input = EditText(activity).apply {
            setText(feature.value(state))
            setSingleLine(false)
            minLines = 1
            setTextColor(Color.WHITE)
        }
        AlertDialog.Builder(activity)
            .setTitle(feature.label)
            .setView(input)
            .setPositiveButton("Save") { _, _ ->
                persistStringFeatureUpdate(feature.key, input.text?.toString().orEmpty())
                findHostFeatureSectionContaining(feature.key)
                    ?.let { showFeatureSectionDialog(activity, it) }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }
}


internal fun InstagramHooks.showHiddenChatsPicker(activity: Activity) {
    val known = (parseChatNameLines(state.knownChatNames) + parseChatNameLines(state.hiddenChatNames))
        .distinctBy { it.lowercase(Locale.US) }
        .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it })
    if (known.isEmpty()) {
        Toast.makeText(activity, "Open Instagram Direct once so Purrfect can collect conversation names.", Toast.LENGTH_LONG).show()
        return
    }
    val selected = parseChatNameLines(state.hiddenChatNames).map { it.lowercase(Locale.US) }.toMutableSet()
    val labels = known.toTypedArray<CharSequence>()
    val checked = known.map { it.lowercase(Locale.US) in selected }.toBooleanArray()
    AlertDialog.Builder(activity)
        .setTitle("Hide conversations")
        .setMultiChoiceItems(labels, checked) { _, which, isChecked ->
            val key = known.getOrNull(which)?.lowercase(Locale.US) ?: return@setMultiChoiceItems
            if (isChecked) selected += key else selected -= key
        }
        .setPositiveButton("Save") { _, _ ->
            val next = known.filter { it.lowercase(Locale.US) in selected }.joinToString("\n")
            persistStringFeatureUpdate("hiddenChatNames", next)
            findHostFeatureSectionContaining("hiddenChatNames")?.let { showFeatureSectionDialog(activity, it) }
        }
        .setNegativeButton("Cancel", null)
        .show()
}


internal fun InstagramHooks.dmMarkSeenModeLabel(mode: String): String {
    return if (mode == "hold_gallery") "Tap and hold gallery icon" else "Eye icon"
}


internal fun InstagramHooks.createDialogTitle(context: Context, titleText: String): View {
    return TextView(context).apply {
        text = titleText
        setTextColor(Color.WHITE)
        textSize = 20f
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        setPadding(dp(24), dp(6), dp(24), dp(14))
    }
}


internal fun InstagramHooks.createDragHandle(context: Context): View {
    return LinearLayout(context).apply {
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(0, dp(10), 0, dp(6))
        addView(View(context).apply {
            background = GradientDrawable().apply {
                setColor(Color.rgb(72, 72, 74))
                cornerRadius = 4f
            }
        }, LinearLayout.LayoutParams(dp(72), dp(4)))
    }
}


internal fun InstagramHooks.createDivider(context: Context): View {
    return View(context).apply {
        setBackgroundColor(Color.rgb(58, 58, 60))
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1).apply {
            setMargins(0, dp(8), 0, dp(8))
        }
    }
}


internal fun InstagramHooks.createActionRow(
    context: Context,
    labelText: String,
    color: Int = Color.WHITE,
    onClick: () -> Unit
): View {
    return TextView(context).apply {
        text = labelText
        setTextColor(color)
        textSize = 16f
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(24), dp(15), dp(24), dp(15))
        isClickable = true
        setOnClickListener { onClick() }
    }
}


internal fun InstagramHooks.createBottomDialog(context: Context, view: View): AlertDialog {
    return AlertDialog.Builder(context)
        .setView(view)
        .setCancelable(true)
        .create()
        .apply {
            setOnShowListener {
                window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
                window?.setGravity(Gravity.BOTTOM)
                window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            }
        }
}


internal fun InstagramHooks.switchThumbTint() = ColorStateList(
    arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
    intArrayOf(Color.rgb(10, 132, 255), Color.WHITE)
)


internal fun InstagramHooks.switchTrackTint() = ColorStateList(
    arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
    intArrayOf(Color.rgb(28, 76, 120), Color.rgb(108, 108, 112))
)


internal fun InstagramHooks.applyGhostIndicator(activity: Activity) {
    val root = activity.window?.decorView ?: return
    val inbox = activity.resources.getIdentifier("action_bar_inbox_button", "id", activity.packageName)
        .takeIf { it != 0 }?.let { root.findViewById<View>(it) }
    val direct = activity.resources.getIdentifier("direct_tab", "id", activity.packageName)
        .takeIf { it != 0 }?.let { root.findViewById<View>(it) }
    val image = findFirstImageView(inbox ?: direct ?: return) ?: return
    if (isGhostQuickToggleActive(state)) {
        image.setColorFilter(Color.rgb(255, 215, 0), PorterDuff.Mode.SRC_ATOP)
    } else {
        image.clearColorFilter()
    }
}


internal fun InstagramHooks.applyDirectGhostSeenControls(view: View) {
    if (!state.isGhostSeen) return
    val name = resourceEntryName(view).orEmpty()
    when (name) {
        "row_thread_composer_button_gallery" -> {
            if (state.dmMarkSeenControlMode == "hold_gallery") {
                view.isLongClickable = true
                view.setOnLongClickListener {
                    triggerDirectSeen(view, 200, 300L, "Seen sent", markAfterReply = true)
                    true
                }
            }
        }
        "row_thread_composer_buttons_container" -> {
            if (state.dmMarkSeenControlMode != "hold_gallery") {
                val parent = view.parent as? ViewGroup ?: return
                injectDirectSeenButton(parent, view)
            }
        }
        "seen_state_text" -> {
            val textView = view as? TextView ?: return
            if (isDirectHeaderWithCallsOrBlend(view.rootView)) return
            if (!directSeenControls.add(textView)) return
            textView.setTextColor(Color.CYAN)
            val currentText = textView.text?.toString().orEmpty()
            if (!currentText.contains("\uD83D\uDC7B")) textView.text = "$currentText \uD83D\uDC7B"
            textView.setOnClickListener { triggerDirectSeen(textView, 300, 400L, "Channel seen sent", markAfterReply = false) }
        }
    }
}


internal fun InstagramHooks.applyDmAnyFileUploadButton(view: View) {
    if (!state.enableDmAnyFileUpload) return
    cacheComposerIds(view)
    if (isComposerUploadAnchor(view)) ensureUploadButton(view)
}


internal fun InstagramHooks.applyInstantGalleryUploadButton(view: View) {
    if (!state.enableUploadInstantsFromGallery) return
    val activity = findActivity(view.context) ?: currentActivity ?: return
    val root = activity.window?.decorView ?: view.rootView ?: return
    if (!isTransparentInstagramModal(root, activity)) return
    if (isInstantsViewerSurface(root)) {
        hideInstantUploadButton(activity)
        ensureInstantViewerDownloadButton(activity, root)
        return
    }
    if (!isInstantsCameraSurface(root, activity)) {
        if (isTransparentInstagramModal(root, activity)) hideInstantUploadButton(activity)
        hideInstantViewerDownloadButton(activity)
        return
    }
    hideInstantViewerDownloadButton(activity)
    ensureInstantUploadButton(activity, root)
}


internal fun InstagramHooks.shouldHandleInstantUploadTouch(activity: Activity): Boolean {
    if (!state.enableUploadInstantsFromGallery) return false
    val root = activity.window?.decorView ?: return false
    return isTransparentInstagramModal(root, activity)
}


internal fun InstagramHooks.maybeScheduleInstantUploadButtonPass(view: View) {
    if (!state.enableUploadInstantsFromGallery) return
    val activity = findActivity(view.context) ?: currentActivity ?: return
    val root = activity.window?.decorView ?: return
    if (!isTransparentInstagramModal(root, activity)) return
    val now = SystemClock.elapsedRealtime()
    if (now - lastInstantUploadPassMs < 550L) return
    lastInstantUploadPassMs = now
    logInstantUploadDebug("signal-schedule-first-open-pass", activity)
    scheduleInstantUploadButtonPass(activity)
}


internal fun InstagramHooks.scheduleInstantUploadButtonPass(activity: Activity) {
    val root = activity.window?.decorView ?: run {
        logInfo("InstantsUpload[first-open-pass-skip] root=null activity=${activity.javaClass.name}")
        return
    }
    logInstantUploadDebug("first-open-pass-scheduled", activity, root)
    longArrayOf(20L, 80L, 180L, 380L, 800L, 1_300L).forEach { delay ->
        root.postDelayed({
            if (!state.enableUploadInstantsFromGallery) {
                logInfo("InstantsUpload[first-open-pass-$delay] feature disabled")
                return@postDelayed
            }
            if (!isTransparentInstagramModal(root, activity)) {
                suppressInstantUploadUntilModalExit = false
                return@postDelayed
            }
            maybeClearInstantUploadSuppression(root)
            logInstantUploadDebug("first-open-pass-$delay-before-decision", activity, root)
            if (isInstantsViewerSurface(root)) {
                hideInstantUploadButton(activity)
                ensureInstantViewerDownloadButton(activity, root)
            } else if (isInstantsCameraSurface(root, activity)) {
                hideInstantViewerDownloadButton(activity)
                logInfo("Instants camera surface detected; ensuring gallery upload button")
                ensureInstantUploadButton(activity, root)
            } else if (isTransparentInstagramModal(root, activity)) {
                logInstantUploadDebug("first-open-pass-$delay-hide-not-surface", activity, root)
                hideInstantUploadButton(activity)
                hideInstantViewerDownloadButton(activity)
            }
        }, delay)
    }
}


internal fun InstagramHooks.maybeProbeInstantUploadButton(activity: Activity, vararg delays: Long) {
    if (!state.enableUploadInstantsFromGallery) return
    val root = activity.window?.decorView ?: run {
        logInfo("InstantsUpload[probe-skip] root=null activity=${activity.javaClass.name}")
        return
    }
    if (!isTransparentInstagramModal(root, activity)) {
        suppressInstantUploadUntilModalExit = false
        return
    }
    val now = SystemClock.elapsedRealtime()
    if (now - lastInstantUploadProbeMs < 300L) {
        logInstantUploadDebug("probe-throttled", activity, root)
        return
    }
    lastInstantUploadProbeMs = now
    delays.forEach { delay ->
        root.postDelayed({
            if (!state.enableUploadInstantsFromGallery) return@postDelayed
            val currentRoot = activity.window?.decorView ?: run {
                logInfo("InstantsUpload[probe-$delay-skip] root=null activity=${activity.javaClass.name}")
                return@postDelayed
            }
            maybeClearInstantUploadSuppression(currentRoot)
            logInstantUploadDebug("probe-$delay-before-decision", activity, currentRoot)
            if (isInstantsViewerSurface(currentRoot)) {
                hideInstantUploadButton(activity)
                ensureInstantViewerDownloadButton(activity, currentRoot)
            } else if (isInstantsCameraSurface(currentRoot, activity)) {
                hideInstantViewerDownloadButton(activity)
                ensureInstantUploadButton(activity, currentRoot)
            } else {
                logInstantUploadDebug("probe-$delay-hide-not-surface", activity, currentRoot)
                hideInstantUploadButton(activity)
                hideInstantViewerDownloadButton(activity)
            }
        }, delay)
    }
}


internal fun InstagramHooks.restoreInstantUploadWithFirstOpenPass(activity: Activity) {
    if (!state.enableUploadInstantsFromGallery) {
        logInfo("InstantsUpload[restore-skip] feature disabled")
        return
    }
    val targetActivity = currentInstantsActivity(activity)
    val root = targetActivity.window?.decorView ?: run {
        logInfo("InstantsUpload[restore-skip] target root=null activity=${targetActivity.javaClass.name}")
        return
    }
    if (!isTransparentInstagramModal(root, targetActivity)) {
        suppressInstantUploadUntilModalExit = false
        return
    }
    logInstantUploadDebug("restore-entry", targetActivity, root)
    suppressInstantUploadUntilModalExit = false
    lastInstantUploadShelfTapMs = 0L
    instantUploadSuppressionWatcherActive = false
    logInstantUploadDebug("restore-running-first-open-pass", targetActivity, root)
    scheduleInstantUploadButtonPass(targetActivity)
    maybeProbeInstantUploadButton(targetActivity, 80L, 220L, 520L, 900L, 1_400L)
}


internal fun InstagramHooks.logInstantUploadDebug(label: String, activity: Activity, root: View? = activity.window?.decorView) {
    if (!ENABLE_INSTANT_UPLOAD_DEBUG_LOGS) return
    if (!state.enableUploadInstantsFromGallery) return
    runCatching {
        val current = currentActivity
        val last = lastInstantCameraActivity?.get()
        val overlayParent = activity.findViewById<View>(android.R.id.content) as? ViewGroup
        val upload = overlayParent?.let { findInstantUploadButton(it) }
        val uploadState = when (upload?.visibility) {
            View.VISIBLE -> "visible"
            View.INVISIBLE -> "invisible"
            View.GONE -> "gone"
            null -> "missing"
            else -> upload.visibility.toString()
        }
        val transparent = root?.let { isTransparentInstagramModal(it, activity) } ?: false
        val controls = root?.let { hasInstantCameraVisibleControls(it) } ?: false
        val quick = root?.let { hasQuickSnapNativeSurface(it) } ?: false
        val native = root?.let { hasInstantCameraNativeSurface(it) } ?: false
        val surface = root?.let { isInstantsCameraSurface(it, activity) } ?: false
        val shelf = root?.let { findInstantShelfAnchor(it) }
        val sinceShelf = if (lastInstantUploadShelfTapMs == 0L) -1L else SystemClock.elapsedRealtime() - lastInstantUploadShelfTapMs
        logInfo(
            "InstantsUpload[$label] activity=${activity.javaClass.simpleName} " +
                "current=${current?.javaClass?.simpleName} last=${last?.javaClass?.simpleName} " +
                "root=${root != null} shown=${root?.isShown} size=${root?.width}x${root?.height} " +
                "transparent=$transparent controls=$controls quick=$quick native=$native surface=$surface " +
                "shelf=${shelf != null} shelfBounds=${shelf?.let { viewBoundsString(it) }} " +
                "upload=$uploadState uploadBounds=${upload?.let { viewBoundsString(it) }} " +
                "suppress=$suppressInstantUploadUntilModalExit sinceShelfMs=$sinceShelf watcher=$instantUploadSuppressionWatcherActive"
        )
    }.onFailure {
        logError("InstantsUpload[$label] debug logging failed", it)
    }
}


internal fun InstagramHooks.viewBoundsString(view: View): String {
    val loc = IntArray(2)
    view.getLocationOnScreen(loc)
    return "${loc[0]},${loc[1]},${loc[0] + view.width},${loc[1] + view.height}"
}


internal fun InstagramHooks.isPotentialInstantUploadSurface(view: View): Boolean {
    var context: Context? = view.context
    repeat(5) {
        val name = context?.javaClass?.name.orEmpty()
        if (name.contains("TransparentModalActivity")) return true
        context = (context as? ContextWrapper)?.baseContext
    }
    return currentActivity?.javaClass?.name?.contains("TransparentModalActivity") == true
}


internal fun InstagramHooks.isInstantUploadSignalView(view: View): Boolean {
    if (!view.isShown) return false
    val name = resourceEntryName(view).orEmpty().lowercase(Locale.US)
    if (name.contains("camera") || name.contains("quick") || name.contains("capture") || name.contains("shelf")) return true
    val description = view.contentDescription?.toString()?.trim()?.lowercase(Locale.US).orEmpty()
    if (description == "capture" || description == "switch cameras" || description == "flash" || description == "friends") return true
    if (view.width <= 0 || view.height <= 0) return false
    val root = view.rootView ?: return false
    if (root.width <= 0 || root.height <= 0) return false
    val rootLoc = IntArray(2)
    val loc = IntArray(2)
    root.getLocationOnScreen(rootLoc)
    view.getLocationOnScreen(loc)
    val relX = loc[0] - rootLoc[0]
    val relY = loc[1] - rootLoc[1]
    return view.width in dp(36)..dp(96) &&
        view.height in dp(36)..dp(96) &&
        relX > root.width * 0.72f &&
        relY >= 0 &&
        relY < root.height * 0.18f
}


internal fun InstagramHooks.handleDirectSeenLongPress(view: View): Boolean {
    if (!state.isGhostSeen || state.dmMarkSeenControlMode != "hold_gallery") return false
    if (resourceEntryName(view) != "row_thread_composer_button_gallery") return false
    triggerDirectSeen(view, 200, 300L, "Seen sent", markAfterReply = true)
    return true
}


internal fun InstagramHooks.handleUploadLongPress(view: View): Boolean {
    if (!state.enableDmAnyFileUpload || view.tag != UPLOAD_BUTTON_TAG) return false
    launchAnyFilePicker(view.context)
    return true
}


internal fun InstagramHooks.handleUploadClick(view: View): Boolean {
    if (!state.enableDmAnyFileUpload || view.tag != UPLOAD_BUTTON_TAG) return false
    launchAnyFilePicker(view.context)
    return true
}


internal fun InstagramHooks.handleInstantUploadClick(view: View): Boolean {
    if (!state.enableUploadInstantsFromGallery || view.tag != INSTANT_UPLOAD_BUTTON_TAG) return false
    launchInstantImagePicker(view.context)
    return true
}


internal fun InstagramHooks.handleInstantDownloadClick(view: View): Boolean {
    if (!state.enableUploadInstantsFromGallery || view.tag != INSTANT_DOWNLOAD_BUTTON_TAG) return false
    val activity = findActivity(view.context) ?: currentActivity ?: return true
    val root = activity.window?.decorView ?: view.rootView
    val url = root?.let { findCurrentInstantViewerUrl(it) }
    if (url != null) {
        enqueueDownload(url, DownloadMetadata(type = "instant"))
        return true
    }
    view.postDelayed({
        val retryRoot = activity.window?.decorView ?: view.rootView
        val retryUrl = retryRoot?.let { findCurrentInstantViewerUrl(it) }
        if (retryUrl != null) {
            enqueueDownload(retryUrl, DownloadMetadata(type = "instant"))
        } else if (retryRoot != null && saveCurrentInstantSnapshot(activity, retryRoot)) {
            logInfo("Instant viewer download saved visible snapshot fallback")
        } else {
            Toast.makeText(view.context, "Instant download failed", Toast.LENGTH_SHORT).show()
            logInfo("Instant viewer download skipped: no media URL found scoped=${instantViewerRecentCount()}")
        }
    }, 650L)
    return true
}


internal fun InstagramHooks.rememberStoryShareTouch(activity: Activity, event: MotionEvent) {
    if (!state.enableHighQualityStoryUpload || event.actionMasked != MotionEvent.ACTION_DOWN) return
    val root = activity.window?.decorView ?: return
    if (event.rawY < root.height * 0.72f) return
    if (!isPotentialStoryShareTouchSurface(activity, root)) return
    if (!rootHasVisibleText(root, setOf("Your story", "Close Friends"), 500)) return
    lastStoryShareTapAtMs = SystemClock.elapsedRealtime()
    if (uploadQualityLogCount < 12) logInfo("Detected story share tap for high-quality upload")
}


internal fun InstagramHooks.isPotentialStoryShareTouchSurface(activity: Activity, root: View): Boolean {
    val activityName = activity.javaClass.name.lowercase(Locale.US)
    if (activityName.contains("transparentmodal") ||
        activityName.contains("story") ||
        activityName.contains("camera") ||
        recentStoryComposerSeen()
    ) {
        return true
    }
    val rootName = resourceEntryName(root).orEmpty().lowercase(Locale.US)
    return rootName.contains("story") ||
        rootName.contains("camera") ||
        rootName.contains("composer") ||
        rootName.contains("quick")
}


internal fun InstagramHooks.maybeRememberStoryComposerText(textView: TextView) {
    if (!textView.isShown) return
    val raw = textView.text?.toString()?.trim().orEmpty()
    if (raw != "Your story" && raw != "Close Friends" && raw != "Add a caption...") return
    if (!storyComposerContextLikely(textView)) return
    lastStoryComposerSeenAtMs = SystemClock.elapsedRealtime()
}


internal fun InstagramHooks.storyComposerContextLikely(view: View): Boolean {
    var current: View? = view
    repeat(8) {
        val node = current ?: return false
        val combined = (resourceEntryName(node).orEmpty() + " " +
            node.contentDescription?.toString().orEmpty() + " " +
            node.javaClass.name).lowercase(Locale.US)
        if (combined.contains("direct") || combined.contains("thread") || combined.contains("inbox")) return false
        if (combined.contains("story") || combined.contains("camera") || combined.contains("composer") ||
            combined.contains("quickcapture") || combined.contains("share")
        ) {
            return true
        }
        current = node.parent as? View
    }
    return true
}


internal fun InstagramHooks.recentStoryShareTap(): Boolean {
    return state.enableHighQualityStoryUpload &&
        SystemClock.elapsedRealtime() - lastStoryShareTapAtMs in 0L..20_000L
}


internal fun InstagramHooks.recentStoryComposerSeen(): Boolean {
    return state.enableHighQualityStoryUpload &&
        SystemClock.elapsedRealtime() - lastStoryComposerSeenAtMs in 0L..45_000L
}


internal fun InstagramHooks.rootHasVisibleText(root: View, targets: Set<String>, limit: Int): Boolean {
    var visited = 0
    fun walk(view: View?): Boolean {
        if (view == null || visited++ > limit || !view.isShown) return false
        if (view is TextView) {
            val text = view.text?.toString()?.trim()
            if (text != null && targets.any { it.equals(text, ignoreCase = true) }) return true
        }
        val group = view as? ViewGroup ?: return false
        for (index in 0 until group.childCount) {
            if (walk(group.getChildAt(index))) return true
        }
        return false
    }
    return walk(root)
}


internal fun InstagramHooks.handleUploadTouch(activity: Activity, event: MotionEvent): Boolean {
    if (!state.enableDmAnyFileUpload) return false
    val action = event.actionMasked
    if (action != MotionEvent.ACTION_DOWN && action != MotionEvent.ACTION_UP) return false
    val upload = findRememberedUploadButton(activity)?.takeIf { it.isShown } ?: return false
    val location = IntArray(2)
    upload.getLocationOnScreen(location)
    val x = event.rawX.toInt()
    val y = event.rawY.toInt()
    val hit = x >= location[0] &&
        x <= location[0] + upload.width &&
        y >= location[1] &&
        y <= location[1] + upload.height
    if (!hit) return false
    if (action == MotionEvent.ACTION_DOWN) launchUploadPickerDebounced(upload.context)
    return true
}


internal fun InstagramHooks.launchUploadPickerDebounced(context: Context?) {
    val now = System.currentTimeMillis()
    if (now - uploadPickerLastLaunchAt < 700L) return
    uploadPickerLastLaunchAt = now
    launchAnyFilePicker(context)
}


internal fun InstagramHooks.cacheComposerIds(view: View) {
    if (composerOverflowButtonId != 0 &&
        composerOverflowLeftButtonId != 0 &&
        composerButtonsContainerId != 0 &&
        composerGalleryButtonId != 0 &&
        composerVoiceButtonId != 0 &&
        composerStickerButtonId != 0 &&
        composerTextAreaContainerId != 0 &&
        composerCameraButtonId != 0
    ) return
    runCatching {
        val resources = view.resources
        val pkg = view.context.packageName
        composerOverflowButtonId = resources.getIdentifier("row_thread_composer_button_overflow", "id", pkg)
        composerOverflowLeftButtonId = resources.getIdentifier("row_thread_composer_button_overflow_left_aligned", "id", pkg)
        composerButtonsContainerId = resources.getIdentifier("row_thread_composer_buttons_container", "id", pkg)
        composerGalleryButtonId = resources.getIdentifier("row_thread_composer_button_gallery", "id", pkg)
        composerVoiceButtonId = resources.getIdentifier("row_thread_composer_voice", "id", pkg)
        composerStickerButtonId = resources.getIdentifier("row_thread_composer_button_sticker", "id", pkg)
        composerTextAreaContainerId = resources.getIdentifier("row_thread_composer_textarea_container", "id", pkg)
        composerCameraButtonId = resources.getIdentifier("row_thread_composer_button_camera", "id", pkg)
        if (!loggedComposerIds) {
            loggedComposerIds = true
            logInfo(
                "DM any-file composer ids container=$composerButtonsContainerId gallery=$composerGalleryButtonId " +
                    "voice=$composerVoiceButtonId sticker=$composerStickerButtonId " +
                    "camera=$composerCameraButtonId textarea=$composerTextAreaContainerId " +
                    "overflow=$composerOverflowButtonId,$composerOverflowLeftButtonId"
            )
        }
    }
}


internal fun InstagramHooks.isComposerUploadAnchor(view: View): Boolean {
    val id = view.id
    return (composerOverflowButtonId != 0 && id == composerOverflowButtonId) ||
        (composerOverflowLeftButtonId != 0 && id == composerOverflowLeftButtonId) ||
        (composerButtonsContainerId != 0 && id == composerButtonsContainerId) ||
        (composerGalleryButtonId != 0 && id == composerGalleryButtonId) ||
        (composerVoiceButtonId != 0 && id == composerVoiceButtonId) ||
        (composerStickerButtonId != 0 && id == composerStickerButtonId) ||
        (composerTextAreaContainerId != 0 && id == composerTextAreaContainerId) ||
        (composerCameraButtonId != 0 && id == composerCameraButtonId)
}


internal fun InstagramHooks.ensureUploadButton(anchor: View) {
    val activity = findActivity(anchor.context) ?: return
    ensureUploadButton(activity)
}


internal fun InstagramHooks.ensureUploadButton(activity: Activity) {
    val root = activity.window?.decorView ?: return
    val overlayParent = activity.findViewById<View>(android.R.id.content) as? FrameLayout ?: return
    cacheComposerIds(root)
    removeNestedUploadButtons(root, overlayParent)
    val reference = firstExisting(
        root,
        composerVoiceButtonId,
        composerGalleryButtonId,
        composerOverflowButtonId,
        composerOverflowLeftButtonId,
        composerStickerButtonId
    )?.takeIf { it.isShown } ?: return

    val upload = findUploadButton(overlayParent) ?: ImageView(overlayParent.context).apply {
        tag = UPLOAD_BUTTON_TAG
        setImageDrawable(UploadGlyphDrawable())
        scaleType = ImageView.ScaleType.CENTER
        adjustViewBounds = false
        contentDescription = "Pick file"
        isClickable = true
        isFocusable = true
        setOnClickListener { launchAnyFilePicker(it.context) }
        setOnLongClickListener {
            launchAnyFilePicker(it.context)
            true
        }
        overlayParent.addView(this)
    }
    uploadButtons += upload
    applyReferenceTint(upload, reference)
    positionUploadOverlay(overlayParent, upload, reference)
    upload.visibility = View.VISIBLE
    upload.bringToFront()
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) upload.elevation = dp(12).toFloat()
}


internal fun InstagramHooks.ensureInlineUploadButton(root: View, overlayParent: ViewGroup): Boolean {
    val composerRow = composerTextAreaContainerId
        .takeIf { it != 0 }
        ?.let { root.findViewById<View>(it) as? LinearLayout }
        ?: return false
    removeNestedUploadButtons(root, composerRow)
    val reference = firstExisting(
        root,
        composerCameraButtonId,
        composerGalleryButtonId,
        composerVoiceButtonId,
        composerOverflowButtonId,
        composerOverflowLeftButtonId,
        composerStickerButtonId
    )
    val upload = findUploadButton(composerRow) ?: ImageButton(composerRow.context).apply {
        tag = UPLOAD_BUTTON_TAG
        setImageDrawable(UploadGlyphDrawable())
        scaleType = ImageView.ScaleType.CENTER
        adjustViewBounds = false
        contentDescription = "Pick file"
        isClickable = true
        isFocusable = true
        background = null
        setOnClickListener { launchAnyFilePicker(it.context) }
        setOnLongClickListener {
            launchAnyFilePicker(it.context)
            true
        }
        composerRow.addView(this, composerRow.childCount)
    }
    uploadButtons += upload
    reference?.let { applyReferenceTint(upload, it) }
    upload.visibility = View.VISIBLE
    upload.bringToFront()
    upload.layoutParams = LinearLayout.LayoutParams(dp(44), ViewGroup.LayoutParams.MATCH_PARENT).apply {
        marginStart = dp(2)
        marginEnd = dp(2)
    }
    overlayParent.invalidate()
    return true
}


internal fun InstagramHooks.findUploadButton(parent: ViewGroup): ImageView? {
    for (i in 0 until parent.childCount) {
        val child = parent.getChildAt(i)
        if (child.tag == UPLOAD_BUTTON_TAG && child is ImageView) return child
    }
    return null
}


internal fun InstagramHooks.findUploadButtonInTree(view: View): View? {
    if (view.tag == UPLOAD_BUTTON_TAG) return view
    val group = view as? ViewGroup ?: return null
    for (i in 0 until group.childCount) {
        findUploadButtonInTree(group.getChildAt(i))?.let { return it }
    }
    return null
}


internal fun InstagramHooks.findRememberedUploadButton(activity: Activity): View? {
    val root = activity.window?.decorView?.rootView
    synchronized(uploadButtons) {
        uploadButtons.forEach { upload ->
            if (upload.isAttachedToWindow && (root == null || upload.rootView === root)) return upload
        }
    }
    return null
}


internal fun InstagramHooks.removeNestedUploadButtons(view: View, keepParent: ViewGroup) {
    val group = view as? ViewGroup ?: return
    for (i in group.childCount - 1 downTo 0) {
        val child = group.getChildAt(i)
        if (child.tag == UPLOAD_BUTTON_TAG && group != keepParent) {
            uploadButtons.remove(child)
            group.removeViewAt(i)
            continue
        }
        removeNestedUploadButtons(child, keepParent)
    }
}


internal fun InstagramHooks.firstExisting(root: View, vararg ids: Int): View? {
    ids.forEach { id ->
        if (id != 0) root.findViewById<View>(id)?.let { return it }
    }
    return null
}


internal fun InstagramHooks.applyReferenceTint(upload: ImageView, reference: View) {
    if (reference is ImageView) {
        runCatching { upload.setColorFilter(reference.colorFilter) }
        upload.alpha = reference.alpha
    }
}


internal fun InstagramHooks.positionUploadOverlay(parent: FrameLayout, upload: ImageView, reference: View, attempt: Int = 0) {
    val refWidth = reference.width
    val refHeight = reference.height
    if (refWidth <= 0 || refHeight <= 0 || parent.width <= 0) {
        if (attempt < 3) reference.post { positionUploadOverlay(parent, upload, reference, attempt + 1) }
        return
    }
    val size = dp(38).coerceAtLeast(maxOf(refWidth, refHeight).coerceAtMost(dp(54)))
    val padding = dp(6).coerceAtLeast(size / 7)
    upload.setPadding(padding, padding, padding, padding)

    val parentLoc = IntArray(2)
    val refLoc = IntArray(2)
    parent.getLocationOnScreen(parentLoc)
    reference.getLocationOnScreen(refLoc)

    val gap = dp(8)
    var left = refLoc[0] - parentLoc[0] - size - gap
    val top = refLoc[1] - parentLoc[1] + maxOf(0, (refHeight - size) / 2)
    if (left < gap) left = refLoc[0] - parentLoc[0] + refWidth + gap
    left = left.coerceIn(gap, (parent.width - size - gap).coerceAtLeast(gap))

    upload.layoutParams = FrameLayout.LayoutParams(size, size).apply {
        leftMargin = left
        topMargin = top.coerceAtLeast(0)
    }
}


internal fun InstagramHooks.isInstantsCameraSurface(root: View, activity: Activity? = null): Boolean {
    if (!root.isShown) return false
    if (!isTransparentInstagramModal(root, activity)) return false
    if (isVisibleInstagramResource(root, "compose_bottom_sheet_container", "bottom_sheet_compose_view")) return false
    if (isInstantsArchiveSurface(root)) return false
    if (isInstantsViewerSurface(root)) return false
    if (!hasQuickSnapNativeSurface(root)) return false
    return hasInstantCameraNativeSurface(root) || (findInstantShelfAnchor(root) != null && hasInstantCameraControlSurface(root))
}


internal fun InstagramHooks.isTransparentInstagramModal(root: View, activity: Activity? = null): Boolean {
    return activity?.javaClass?.name?.contains("TransparentModalActivity") == true ||
        findActivity(root.context)?.javaClass?.name?.contains("TransparentModalActivity") == true ||
        root.context?.javaClass?.name?.contains("TransparentModalActivity") == true
}


internal fun InstagramHooks.hasQuickSnapNativeSurface(root: View): Boolean {
    return isVisibleInstagramResource(
        root,
        "quick_snap_empty_archive_qs_camera",
        "direct_quick_snap_consumption_preview"
    ) || rootHasClassName(root, "quicksnap", 700)
}


internal fun InstagramHooks.isInstantsArchiveSurface(root: View): Boolean {
    if (containsVisibleHeaderText(root, "your instants", maxDepth = 14, maxVisited = 900)) return true
    return containsVisibleHeaderText(root, "this is only visible to you", maxDepth = 14, maxVisited = 900)
}


internal fun InstagramHooks.isInstantsViewerSurface(root: View): Boolean {
    if (containsVisibleTextPrefix(root, "reply to ", maxDepth = 18, maxVisited = 1_600)) return true
    if (containsVisibleText(root, "send message", maxDepth = 18, maxVisited = 1_600)) return true
    if (containsAccessibilityAnyTextPrefix(root, "reply to ", maxVisited = 1_600)) return true
    if (containsAccessibilityAnyText(root, "send message", maxVisited = 1_600)) return true
    if (containsVisibleLowerTextPrefix(root, "reply to ", maxDepth = 16, maxVisited = 1_200)) return true
    if (containsVisibleLowerText(root, "send message", maxDepth = 16, maxVisited = 1_200)) return true
    if (hasInstantCameraNativeSurface(root) || hasInstantCameraControlSurface(root)) return false
    return hasQuickSnapNativeSurface(root) &&
        !hasInstantCameraControlSurface(root) &&
        instantTopRightNativeActionCount(root) >= 2 &&
        !isInstantsArchiveSurface(root)
}


internal fun InstagramHooks.instantTopRightNativeActionCount(root: View): Int {
    if (root.width <= 0 || root.height <= 0) return 0
    val rootLoc = IntArray(2)
    root.getLocationOnScreen(rootLoc)
    var count = 0
    var visited = 0
    fun walk(view: View?) {
        if (view == null || visited++ > 700 || !view.isShown) return
        if (view.tag == INSTANT_UPLOAD_BUTTON_TAG || view.tag == INSTANT_DOWNLOAD_BUTTON_TAG) return
        val width = view.width
        val height = view.height
        if (view.isClickable && width in dp(36)..dp(112) && height in dp(36)..dp(112)) {
            val loc = IntArray(2)
            view.getLocationOnScreen(loc)
            val relX = loc[0] - rootLoc[0]
            val relY = loc[1] - rootLoc[1]
            if (relX > root.width * 0.58f && relY >= 0 && relY < root.height * 0.18f) {
                count++
                if (count >= 2) return
            }
        }
        val group = view as? ViewGroup ?: return
        for (index in 0 until group.childCount) {
            walk(group.getChildAt(index))
            if (count >= 2) return
        }
    }
    walk(root)
    return count
}


internal fun InstagramHooks.containsVisibleHeaderText(root: View?, lowerNeedle: String, maxDepth: Int, maxVisited: Int): Boolean {
    if (root == null || root.width <= 0 || root.height <= 0) return false
    val rootLoc = IntArray(2)
    root.getLocationOnScreen(rootLoc)
    var visited = 0
    fun walk(view: View?, depth: Int): Boolean {
        if (view == null || depth > maxDepth || visited++ > maxVisited || !view.isShown) return false
        if (view is TextView && view.text?.toString()?.trim()?.lowercase(Locale.US) == lowerNeedle) {
            if (view.alpha <= 0.05f || view.width <= 0 || view.height <= 0) return false
            val rect = Rect()
            if (!view.getGlobalVisibleRect(rect) || rect.width() <= 0 || rect.height() <= 0) return false
            val centerX = rect.centerX() - rootLoc[0]
            val centerY = rect.centerY() - rootLoc[1]
            return centerX in (root.width * 0.18f).toInt()..(root.width * 0.82f).toInt() &&
                centerY in 0..(root.height * 0.18f).toInt()
        }
        val group = view as? ViewGroup ?: return false
        for (index in 0 until group.childCount) {
            if (walk(group.getChildAt(index), depth + 1)) return true
        }
        return false
    }
    return walk(root, 0)
}


internal fun InstagramHooks.containsAccessibilityLowerTextMatch(
    root: View?,
    maxVisited: Int,
    matcher: (String) -> Boolean
): Boolean {
    if (root == null || root.width <= 0 || root.height <= 0) return false
    val rootLoc = IntArray(2)
    root.getLocationOnScreen(rootLoc)
    val rootInfo = runCatching { root.createAccessibilityNodeInfo() }.getOrNull() ?: return false
    var visited = 0
    fun walk(node: android.view.accessibility.AccessibilityNodeInfo?): Boolean {
        if (node == null) return false
        try {
            if (visited++ > maxVisited) return false
            val text = node.text?.toString()?.trim()?.lowercase(Locale.US).orEmpty()
            if (text.isNotBlank() && matcher(text)) {
                val rect = Rect()
                node.getBoundsInScreen(rect)
                val centerY = rect.centerY() - rootLoc[1]
                if (rect.width() > 0 && rect.height() > 0 && centerY > root.height * 0.72f) return true
            }
            for (index in 0 until node.childCount) {
                val child = runCatching { node.getChild(index) }.getOrNull()
                if (walk(child)) return true
            }
            return false
        } finally {
            if (node !== rootInfo) runCatching { node.recycle() }
        }
    }
    return try {
        walk(rootInfo)
    } finally {
        runCatching { rootInfo.recycle() }
    }
}


internal fun InstagramHooks.containsAccessibilityAnyTextPrefix(root: View?, lowerPrefix: String, maxVisited: Int): Boolean {
    return containsAccessibilityAnyTextMatch(root, maxVisited) { text ->
        text.startsWith(lowerPrefix)
    }
}


internal fun InstagramHooks.containsAccessibilityAnyText(root: View?, lowerNeedle: String, maxVisited: Int): Boolean {
    return containsAccessibilityAnyTextMatch(root, maxVisited) { text ->
        text == lowerNeedle || text.contains(lowerNeedle)
    }
}


internal fun InstagramHooks.containsAccessibilityAnyTextMatch(
    root: View?,
    maxVisited: Int,
    matcher: (String) -> Boolean
): Boolean {
    if (root == null || root.width <= 0 || root.height <= 0) return false
    val rootInfo = runCatching { root.createAccessibilityNodeInfo() }.getOrNull() ?: return false
    var visited = 0
    fun walk(node: android.view.accessibility.AccessibilityNodeInfo?): Boolean {
        if (node == null) return false
        try {
            if (visited++ > maxVisited) return false
            val text = node.text?.toString()?.trim()?.lowercase(Locale.US).orEmpty()
            val description = node.contentDescription?.toString()?.trim()?.lowercase(Locale.US).orEmpty()
            if ((text.isNotBlank() && matcher(text)) || (description.isNotBlank() && matcher(description))) return true
            for (index in 0 until node.childCount) {
                val child = runCatching { node.getChild(index) }.getOrNull()
                if (walk(child)) return true
            }
            return false
        } finally {
            if (node !== rootInfo) runCatching { node.recycle() }
        }
    }
    return try {
        walk(rootInfo)
    } finally {
        runCatching { rootInfo.recycle() }
    }
}


internal fun InstagramHooks.containsVisibleLowerTextPrefix(root: View?, lowerPrefix: String, maxDepth: Int, maxVisited: Int): Boolean {
    return containsVisibleLowerTextMatch(root, maxDepth, maxVisited) { text ->
        text.startsWith(lowerPrefix)
    }
}


internal fun InstagramHooks.containsVisibleLowerText(root: View?, lowerNeedle: String, maxDepth: Int, maxVisited: Int): Boolean {
    return containsVisibleLowerTextMatch(root, maxDepth, maxVisited) { text ->
        text == lowerNeedle
    }
}


internal fun InstagramHooks.containsVisibleTextPrefix(root: View?, lowerPrefix: String, maxDepth: Int, maxVisited: Int): Boolean {
    return containsVisibleTextMatch(root, maxDepth, maxVisited) { text ->
        text.startsWith(lowerPrefix)
    }
}


internal fun InstagramHooks.containsVisibleText(root: View?, lowerNeedle: String, maxDepth: Int, maxVisited: Int): Boolean {
    return containsVisibleTextMatch(root, maxDepth, maxVisited) { text ->
        text == lowerNeedle || text.contains(lowerNeedle)
    }
}


internal fun InstagramHooks.containsVisibleTextMatch(
    root: View?,
    maxDepth: Int,
    maxVisited: Int,
    matcher: (String) -> Boolean
): Boolean {
    if (root == null || root.width <= 0 || root.height <= 0) return false
    var visited = 0
    fun walk(view: View?, depth: Int): Boolean {
        if (view == null || depth > maxDepth || visited++ > maxVisited || !view.isShown) return false
        if (view is TextView) {
            val text = view.text?.toString()?.trim()?.lowercase(Locale.US).orEmpty()
            if (text.isNotBlank() && matcher(text)) {
                val rect = Rect()
                if (view.alpha > 0.05f && view.getGlobalVisibleRect(rect) && rect.width() > 0 && rect.height() > 0) return true
            }
        }
        val group = view as? ViewGroup ?: return false
        for (index in 0 until group.childCount) {
            if (walk(group.getChildAt(index), depth + 1)) return true
        }
        return false
    }
    return walk(root, 0)
}


internal fun InstagramHooks.containsVisibleLowerTextMatch(
    root: View?,
    maxDepth: Int,
    maxVisited: Int,
    matcher: (String) -> Boolean
): Boolean {
    if (root == null || root.width <= 0 || root.height <= 0) return false
    val rootLoc = IntArray(2)
    root.getLocationOnScreen(rootLoc)
    var visited = 0
    fun walk(view: View?, depth: Int): Boolean {
        if (view == null || depth > maxDepth || visited++ > maxVisited || !view.isShown) return false
        if (view is TextView) {
            val text = view.text?.toString()?.trim()?.lowercase(Locale.US).orEmpty()
            if (text.isNotBlank() && matcher(text)) {
                val rect = Rect()
                if (view.alpha > 0.05f && view.getGlobalVisibleRect(rect) && rect.width() > 0 && rect.height() > 0) {
                    val centerY = rect.centerY() - rootLoc[1]
                    if (centerY > root.height * 0.72f) return true
                }
            }
        }
        val group = view as? ViewGroup ?: return false
        for (index in 0 until group.childCount) {
            if (walk(group.getChildAt(index), depth + 1)) return true
        }
        return false
    }
    return walk(root, 0) || containsAccessibilityLowerTextMatch(root, maxVisited, matcher)
}


internal fun InstagramHooks.isVisibleInstagramResource(root: View, vararg names: String): Boolean {
    val resources = root.resources ?: return false
    val pkg = root.context?.packageName ?: return false
    names.forEach { name ->
        val id = resources.getIdentifier(name, "id", pkg)
        if (id != 0 && root.findViewById<View>(id)?.isShown == true) return true
    }
    return false
}


internal fun InstagramHooks.rootHasClassName(root: View, needle: String, limit: Int): Boolean {
    var visited = 0
    val lowerNeedle = needle.lowercase(Locale.US)
    fun walk(view: View?): Boolean {
        if (view == null || visited++ > limit || !view.isShown) return false
        if (view.javaClass.name.lowercase(Locale.US).contains(lowerNeedle)) return true
        val group = view as? ViewGroup ?: return false
        for (index in 0 until group.childCount) {
            if (walk(group.getChildAt(index))) return true
        }
        return false
    }
    return walk(root)
}


internal fun InstagramHooks.hasInstantCameraNativeSurface(root: View): Boolean {
    val resources = root.resources ?: return false
    val pkg = root.context?.packageName ?: return false
    val containerId = resources.getIdentifier("camera_container_view", "id", pkg)
    val cameraId = resources.getIdentifier("camera_view", "id", pkg)
    val container = containerId.takeIf { it != 0 }?.let { root.findViewById<View>(it) }
    val camera = cameraId.takeIf { it != 0 }?.let { root.findViewById<View>(it) }
    return container?.isShown == true &&
        camera?.isShown == true &&
        container.width >= root.width * 0.75f &&
        container.height >= root.height * 0.35f
}


internal fun InstagramHooks.hasInstantCaptureSurface(root: View): Boolean {
    if (hasInstantCameraVisibleControls(root)) return true
    return containsAccessibilityText(root, "capture", maxVisited = 1_200)
}


internal fun InstagramHooks.containsAccessibilityText(root: View?, lowerNeedle: String, maxVisited: Int): Boolean {
    if (root == null) return false
    val rootInfo = runCatching { root.createAccessibilityNodeInfo() }.getOrNull() ?: return false
    var visited = 0
    fun walk(node: android.view.accessibility.AccessibilityNodeInfo?): Boolean {
        if (node == null) return false
        try {
            if (visited++ > maxVisited) return false
            val text = node.text?.toString()?.trim()?.lowercase(Locale.US).orEmpty()
            val description = node.contentDescription?.toString()?.trim()?.lowercase(Locale.US).orEmpty()
            if (text == lowerNeedle || description == lowerNeedle) return true
            for (index in 0 until node.childCount) {
                val child = runCatching { node.getChild(index) }.getOrNull()
                if (walk(child)) return true
            }
            return false
        } finally {
            if (node !== rootInfo) runCatching { node.recycle() }
        }
    }
    return try {
        walk(rootInfo)
    } finally {
        runCatching { rootInfo.recycle() }
    }
}


internal fun InstagramHooks.maybeClearInstantUploadSuppression(root: View) {
    if (suppressInstantUploadUntilModalExit && isInstantsCameraSurface(root)) {
        logInfo("InstantsUpload[clear-suppression] native Instants camera surface visible again")
        suppressInstantUploadUntilModalExit = false
        lastInstantUploadShelfTapMs = 0L
    }
}


internal fun InstagramHooks.hasInstantCameraVisibleControls(root: View): Boolean {
    if (root.width <= 0 || root.height <= 0) return false
    val rootLoc = IntArray(2)
    root.getLocationOnScreen(rootLoc)
    var captureLike = false
    var lowerControlCount = 0
    var visited = 0
    fun walk(view: View?) {
        if (view == null || visited++ > 650 || !view.isShown || (captureLike && lowerControlCount >= 2)) return
        if (view.tag == INSTANT_UPLOAD_BUTTON_TAG || view.tag == INSTANT_DOWNLOAD_BUTTON_TAG) return
        val width = view.width
        val height = view.height
        if (width > 0 && height > 0) {
            val description = view.contentDescription?.toString()?.trim().orEmpty()
            val loc = IntArray(2)
            view.getLocationOnScreen(loc)
            val relX = loc[0] - rootLoc[0]
            val relY = loc[1] - rootLoc[1]
            val centerX = relX + width / 2
            val centerY = relY + height / 2
            if (centerY > root.height * 0.70f && centerY < root.height * 0.93f) {
                if (description.equals("Capture", ignoreCase = true) ||
                    (centerX > root.width * 0.34f && centerX < root.width * 0.66f &&
                        width in dp(72)..dp(280) && height in dp(72)..dp(280))
                ) {
                    captureLike = true
                } else if (view.isClickable && width in dp(36)..dp(260) && height in dp(36)..dp(170)) {
                    lowerControlCount++
                }
            }
        }
        val group = view as? ViewGroup ?: return
        for (index in 0 until group.childCount) walk(group.getChildAt(index))
    }
    walk(root)
    return captureLike || lowerControlCount >= 2
}


internal fun InstagramHooks.hasInstantCameraControlSurface(root: View): Boolean {
    if (hasInstantCameraVisibleControls(root)) return true
    return containsAccessibilityText(root, "flash", maxVisited = 1_200) &&
        containsAccessibilityText(root, "switch cameras", maxVisited = 1_200)
}


internal fun InstagramHooks.currentInstantsActivity(fallback: Activity): Activity {
    val current = currentActivity
    val currentRoot = current?.window?.decorView
    return if (current != null && currentRoot != null && isTransparentInstagramModal(currentRoot, current)) {
        current
    } else {
        val last = lastInstantCameraActivity?.get()
        val lastRoot = last?.window?.decorView
        if (last != null && lastRoot != null && !last.isFinishing &&
            isTransparentInstagramModal(lastRoot, last) && lastRoot.isShown
        ) {
            last
        } else {
            fallback
        }
    }
}


internal fun InstagramHooks.currentReadyInstantsActivity(fallback: Activity): Activity {
    val current = currentActivity
    val currentRoot = current?.window?.decorView
    if (current != null && currentRoot != null && isTransparentInstagramModal(currentRoot, current) &&
        isInstantsCameraSurface(currentRoot, current)
    ) {
        return current
    }
    val last = lastInstantCameraActivity?.get()
    val lastRoot = last?.window?.decorView
    return if (last != null && lastRoot != null && !last.isFinishing &&
        isTransparentInstagramModal(lastRoot, last) && isInstantsCameraSurface(lastRoot, last)
    ) {
        last
    } else {
        fallback
    }
}


internal fun InstagramHooks.activeInstantsCameraActivity(fallback: Activity): Activity {
    val current = currentActivity
    val currentRoot = current?.window?.decorView
    if (current != null && currentRoot != null && !current.isFinishing &&
        isInstantsCameraSurface(currentRoot, current)
    ) {
        return current
    }
    val last = lastInstantCameraActivity?.get()
    val lastRoot = last?.window?.decorView
    if (last != null && lastRoot != null && !last.isFinishing &&
        isInstantsCameraSurface(lastRoot, last)
    ) {
        return last
    }
    return fallback
}


internal fun InstagramHooks.ensureInstantUploadButton(activity: Activity, root: View) {
    logInstantUploadDebug("ensure-entry", activity, root)
    maybeClearInstantUploadSuppression(root)
    if (suppressInstantUploadUntilModalExit) {
        logInstantUploadDebug("ensure-skip-suppressed", activity, root)
        return
    }
    if (SystemClock.elapsedRealtime() - lastInstantUploadShelfTapMs < 2_500L) {
        logInstantUploadDebug("ensure-skip-recent-shelf-tap", activity, root)
        return
    }
    if (isInstantsCameraSurface(root, activity)) {
        lastInstantCameraActivity = WeakReference(activity)
        logInstantUploadDebug("ensure-remembered-camera-activity", activity, root)
    }
    val overlayParent = activity.findViewById<View>(android.R.id.content) as? FrameLayout
        ?: run {
            logInfo("Instants gallery upload button skipped: overlay parent unavailable")
            return
        }
    hideInstantViewerDownloadButton(activity)
    val close = findInstantCloseAnchor(root)
    val shelf = findInstantShelfAnchor(root)
    val existingUpload = findInstantUploadButton(overlayParent)
    val upload = existingUpload ?: ImageView(overlayParent.context).apply {
        tag = INSTANT_UPLOAD_BUTTON_TAG
        setImageDrawable(UploadGlyphDrawable())
        scaleType = ImageView.ScaleType.CENTER
        adjustViewBounds = false
        contentDescription = "Upload instant from gallery"
        isClickable = true
        isFocusable = true
        setOnClickListener { launchInstantImagePicker(it.context) }
        setOnLongClickListener {
            launchInstantImagePicker(it.context)
            true
        }
        overlayParent.addView(this)
        logInfo("Injected Instants gallery upload button")
    }
    instantUploadButtons += upload
    applyInstantUploadTint(upload)
    if (close != null) {
        positionInstantUploadBesideClose(overlayParent, upload, close)
    } else {
        positionInstantUploadBesideCloseFallback(overlayParent, upload)
    }
    upload.visibility = View.VISIBLE
    upload.bringToFront()
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) upload.elevation = dp(14).toFloat()
    logInstantUploadDebug("ensure-visible", activity, root)
    scheduleInstantUploadVisibilityGuard(activity, upload)
}


internal fun InstagramHooks.applyInstantUploadTint(upload: ImageView) {
    upload.alpha = 1f
    upload.setColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN)
}


internal fun InstagramHooks.scheduleInstantUploadVisibilityGuard(activity: Activity, upload: ImageView) {
    if (!instantUploadGuardedButtons.add(upload)) {
        logInstantUploadDebug("guard-already-active", activity)
        return
    }
    fun check() {
        if (!instantUploadGuardedButtons.contains(upload)) return
        if (!state.enableUploadInstantsFromGallery || upload.visibility != View.VISIBLE) {
            logInstantUploadDebug("guard-hide-feature-or-upload-not-visible", activity)
            instantUploadGuardedButtons.remove(upload)
            hideInstantUploadButton(activity)
            return
        }
        val root = activity.window?.decorView
        if (root != null && isInstantsViewerSurface(root)) {
            logInstantUploadDebug("guard-hide-viewer-surface", activity, root)
            instantUploadGuardedButtons.remove(upload)
            hideInstantUploadButton(activity)
            ensureInstantViewerDownloadButton(activity, root)
            return
        }
        if (root == null || !isInstantsCameraSurface(root, activity) || (findInstantCloseAnchor(root) == null && findInstantShelfAnchor(root) == null)) {
            logInstantUploadDebug("guard-hide-not-surface-or-no-anchor", activity, root)
            instantUploadGuardedButtons.remove(upload)
            hideInstantUploadButton(activity)
            return
        }
        logInstantUploadDebug("guard-keep-visible", activity, root)
        upload.postDelayed(::check, 600L)
    }
    upload.postDelayed(::check, 600L)
}


internal fun InstagramHooks.positionInstantUploadBesideClose(parent: FrameLayout, upload: ImageView, close: View, attempt: Int = 0) {
    if (parent.width <= 0 || parent.height <= 0 || close.width <= 0 || close.height <= 0) {
        if (attempt < 4) parent.post { positionInstantUploadBesideClose(parent, upload, close, attempt + 1) }
        return
    }
    val size = dp(48)
    val padding = dp(8)
    upload.setPadding(padding, padding, padding, padding)

    val parentLoc = IntArray(2)
    val closeLoc = IntArray(2)
    parent.getLocationOnScreen(parentLoc)
    close.getLocationOnScreen(closeLoc)

    val gap = dp(2)
    val closeLeft = closeLoc[0] - parentLoc[0]
    val closeTop = closeLoc[1] - parentLoc[1]
    val nearCloseMax = dp(168).coerceAtMost((parent.width - size - gap).coerceAtLeast(gap))
    val left = (closeLeft + close.width + gap).coerceIn(gap, nearCloseMax.coerceAtLeast(gap))
    val top = (closeTop + (close.height - size) / 2).coerceIn(0, (parent.height - size).coerceAtLeast(0))

    upload.layoutParams = FrameLayout.LayoutParams(size, size).apply {
        gravity = Gravity.TOP or Gravity.LEFT
        leftMargin = 0
        topMargin = 0
    }
    placeInstantUploadAbsolute(upload, left, top)
    if (attempt < 2) parent.post { positionInstantUploadBesideClose(parent, upload, close, attempt + 1) }
}


internal fun InstagramHooks.positionInstantUploadBesideCloseFallback(parent: FrameLayout, upload: ImageView, attempt: Int = 0) {
    if (parent.width <= 0 || parent.height <= 0) {
        if (attempt < 4) parent.post { positionInstantUploadBesideCloseFallback(parent, upload, attempt + 1) }
        return
    }
    val size = dp(48)
    val padding = dp(8)
    upload.setPadding(padding, padding, padding, padding)
    val left = dp(72).coerceIn(dp(8), (parent.width - size - dp(8)).coerceAtLeast(dp(8)))
    val top = dp(37).coerceIn(0, (parent.height - size).coerceAtLeast(0))
    upload.layoutParams = FrameLayout.LayoutParams(size, size).apply {
        gravity = Gravity.TOP or Gravity.LEFT
        leftMargin = 0
        topMargin = 0
    }
    placeInstantUploadAbsolute(upload, left, top)
    if (attempt < 2) parent.post { positionInstantUploadBesideCloseFallback(parent, upload, attempt + 1) }
}


internal fun InstagramHooks.positionInstantUploadBesideShelf(parent: FrameLayout, upload: ImageView, shelf: View, attempt: Int = 0) {
    if (parent.width <= 0 || parent.height <= 0 || shelf.width <= 0 || shelf.height <= 0) {
        if (attempt < 4) parent.post { positionInstantUploadBesideShelf(parent, upload, shelf, attempt + 1) }
        return
    }
    val size = dp(48)
    val padding = dp(8)
    upload.setPadding(padding, padding, padding, padding)

    val parentLoc = IntArray(2)
    val shelfLoc = IntArray(2)
    parent.getLocationOnScreen(parentLoc)
    shelf.getLocationOnScreen(shelfLoc)

    val gap = dp(8)
    val shelfTop = shelfLoc[1] - parentLoc[1]
    val left = instantUploadLeft(parent, size, gap)
    val top = (shelfTop + (shelf.height - size) / 2 - dp(4)).coerceIn(0, (parent.height - size).coerceAtLeast(0))

    upload.layoutParams = FrameLayout.LayoutParams(size, size).apply {
        gravity = Gravity.TOP or Gravity.LEFT
        leftMargin = 0
        topMargin = 0
    }
    placeInstantUploadAbsolute(upload, left, top)
    if (attempt < 2) parent.post { positionInstantUploadBesideShelf(parent, upload, shelf, attempt + 1) }
}


internal fun InstagramHooks.instantUploadLeft(parent: FrameLayout, size: Int, gap: Int): Int {
    val shelfSlotWidth = dp(52)
    return (parent.width - shelfSlotWidth - gap - size)
        .coerceIn(gap, (parent.width - size - gap).coerceAtLeast(gap))
}


internal fun InstagramHooks.placeInstantUploadAbsolute(upload: ImageView, left: Int, top: Int) {
    upload.x = left.toFloat()
    upload.y = top.toFloat()
    upload.post {
        upload.x = left.toFloat()
        upload.y = top.toFloat()
    }
}



internal fun InstagramHooks.positionInstantUploadFallback(parent: FrameLayout, upload: ImageView, attempt: Int = 0) {
    if (parent.width <= 0 || parent.height <= 0) {
        if (attempt < 3) parent.post { positionInstantUploadFallback(parent, upload, attempt + 1) }
        return
    }
    val size = dp(48)
    val padding = dp(8)
    upload.setPadding(padding, padding, padding, padding)
    val gap = dp(8)
    val left = instantUploadLeft(parent, size, gap)
    val top = dp(37).coerceAtLeast(0)
    upload.layoutParams = FrameLayout.LayoutParams(size, size).apply {
        gravity = Gravity.TOP or Gravity.LEFT
        leftMargin = 0
        topMargin = 0
    }
    placeInstantUploadAbsolute(upload, left, top)
}


internal fun InstagramHooks.isInstantUploadPlacedLeftOfShelf(parent: FrameLayout, upload: ImageView, shelf: View): Boolean {
    if (upload.width <= 0 || upload.height <= 0 || shelf.width <= 0 || shelf.height <= 0) return false
    val parentLoc = IntArray(2)
    val uploadLoc = IntArray(2)
    val shelfLoc = IntArray(2)
    parent.getLocationOnScreen(parentLoc)
    upload.getLocationOnScreen(uploadLoc)
    shelf.getLocationOnScreen(shelfLoc)
    val uploadLeft = uploadLoc[0] - parentLoc[0]
    val uploadTop = uploadLoc[1] - parentLoc[1]
    val uploadRight = uploadLeft + upload.width
    val uploadCenterY = uploadTop + upload.height / 2
    val shelfLeft = shelfLoc[0] - parentLoc[0]
    val shelfTop = shelfLoc[1] - parentLoc[1]
    val shelfCenterY = shelfTop + shelf.height / 2
    return uploadLeft >= dp(8) &&
        uploadRight <= shelfLeft - dp(4) &&
        abs(uploadCenterY - shelfCenterY) <= dp(16)
}


internal fun InstagramHooks.findInstantUploadButton(parent: ViewGroup): ImageView? {
    for (i in 0 until parent.childCount) {
        val child = parent.getChildAt(i)
        if (child.tag == INSTANT_UPLOAD_BUTTON_TAG && child is ImageView) return child
    }
    return null
}


internal fun InstagramHooks.findInstantViewerDownloadButton(parent: ViewGroup): ImageView? {
    for (i in 0 until parent.childCount) {
        val child = parent.getChildAt(i)
        if (child.tag == INSTANT_DOWNLOAD_BUTTON_TAG && child is ImageView) return child
    }
    return null
}


internal fun InstagramHooks.hideInstantUploadButton(activity: Activity) {
    val overlayParent = activity.findViewById<View>(android.R.id.content) as? ViewGroup ?: return
    val upload = findInstantUploadButton(overlayParent)
    upload?.visibility = View.GONE
    logInstantUploadDebug("hide-button", activity)
}


internal fun InstagramHooks.hideInstantViewerDownloadButton(activity: Activity) {
    val overlayParent = activity.findViewById<View>(android.R.id.content) as? ViewGroup ?: return
    findInstantViewerDownloadButton(overlayParent)?.visibility = View.GONE
}


internal fun InstagramHooks.ensureInstantViewerDownloadButton(activity: Activity, root: View) {
    if (!isInstantsViewerSurface(root)) {
        hideInstantViewerDownloadButton(activity)
        return
    }
    markInstantViewerSeen()
    val overlayParent = activity.findViewById<View>(android.R.id.content) as? FrameLayout ?: return
    findInstantUploadButton(overlayParent)?.visibility = View.GONE
    val collection = findInstantViewerCollectionAnchor(root)
    val download = findInstantViewerDownloadButton(overlayParent) ?: ImageView(overlayParent.context).apply {
        tag = INSTANT_DOWNLOAD_BUTTON_TAG
        setImageDrawable(DownloadGlyphDrawable())
        scaleType = ImageView.ScaleType.CENTER
        adjustViewBounds = false
        contentDescription = "Download viewed instant"
        isClickable = true
        isFocusable = true
        setOnClickListener { handleInstantDownloadClick(this) }
        overlayParent.addView(this)
        logInfo("Injected Instants viewer download button")
    }
    download.alpha = 1f
    download.setColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN)
    if (collection != null) {
        positionInstantDownloadBesideCollection(overlayParent, download, collection)
    } else {
        positionInstantDownloadFallback(overlayParent, download)
    }
    download.visibility = View.VISIBLE
    download.bringToFront()
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) download.elevation = dp(14).toFloat()
    scheduleInstantDownloadVisibilityGuard(activity, download)
}


internal fun InstagramHooks.scheduleInstantDownloadVisibilityGuard(activity: Activity, download: ImageView) {
    fun check() {
        if (!state.enableUploadInstantsFromGallery || download.visibility != View.VISIBLE) {
            hideInstantViewerDownloadButton(activity)
            return
        }
        val root = activity.window?.decorView
        if (root == null || !isInstantsViewerSurface(root)) {
            hideInstantViewerDownloadButton(activity)
            return
        }
        val parent = activity.findViewById<View>(android.R.id.content) as? FrameLayout
        if (parent != null) findInstantViewerCollectionAnchor(root)?.let { positionInstantDownloadBesideCollection(parent, download, it) }
        download.postDelayed(::check, 750L)
    }
    download.postDelayed(::check, 750L)
}


internal fun InstagramHooks.positionInstantDownloadBesideCollection(parent: FrameLayout, download: ImageView, collection: View, attempt: Int = 0) {
    if (parent.width <= 0 || parent.height <= 0 || collection.width <= 0 || collection.height <= 0) {
        if (attempt < 4) parent.post { positionInstantDownloadBesideCollection(parent, download, collection, attempt + 1) }
        return
    }
    val size = dp(48)
    val padding = dp(8)
    download.setPadding(padding, padding, padding, padding)

    val parentLoc = IntArray(2)
    val collectionLoc = IntArray(2)
    parent.getLocationOnScreen(parentLoc)
    collection.getLocationOnScreen(collectionLoc)

    val gap = dp(8)
    val screenWidth = parent.resources.displayMetrics.widthPixels.takeIf { it > 0 } ?: parent.width
    val collectionLeft = collectionLoc[0] - parentLoc[0]
    val collectionTop = collectionLoc[1] - parentLoc[1]
    val targetLeft = if (collectionLeft in 0 until screenWidth) {
        collectionLeft - size - gap
    } else {
        screenWidth - size * 3 - gap * 2
    }
    val left = targetLeft.coerceIn(gap, (screenWidth - size - gap).coerceAtLeast(gap))
    val top = (collectionTop + (collection.height - size) / 2).coerceIn(0, (parent.height - size).coerceAtLeast(0))

    download.layoutParams = FrameLayout.LayoutParams(size, size).apply {
        gravity = Gravity.TOP or Gravity.LEFT
        leftMargin = 0
        topMargin = 0
    }
    placeInstantUploadAbsolute(download, left, top)
    if (attempt < 2) parent.post { positionInstantDownloadBesideCollection(parent, download, collection, attempt + 1) }
}


internal fun InstagramHooks.positionInstantDownloadFallback(parent: FrameLayout, download: ImageView) {
    if (parent.width <= 0 || parent.height <= 0) return
    val size = dp(48)
    val padding = dp(8)
    val gap = dp(8)
    val screenWidth = parent.resources.displayMetrics.widthPixels.takeIf { it > 0 } ?: parent.width
    download.setPadding(padding, padding, padding, padding)
    download.layoutParams = FrameLayout.LayoutParams(size, size).apply {
        gravity = Gravity.TOP or Gravity.LEFT
        leftMargin = 0
        topMargin = 0
    }
    placeInstantUploadAbsolute(download, (screenWidth - size * 3 - gap * 2).coerceIn(gap, (screenWidth - size - gap).coerceAtLeast(gap)), dp(37))
}


internal fun InstagramHooks.hideInstantUploadOnShelfTap(activity: Activity, event: MotionEvent) {
    if (!state.enableUploadInstantsFromGallery) return
    val root = activity.window?.decorView ?: return
    if (!isTransparentInstagramModal(root, activity)) return
    val overlayParent = activity.findViewById<View>(android.R.id.content) as? ViewGroup ?: return
    val upload = findInstantUploadButton(overlayParent) ?: return
    if (upload.visibility != View.VISIBLE) return
    val rootLoc = IntArray(2)
    val uploadLoc = IntArray(2)
    root.getLocationOnScreen(rootLoc)
    upload.getLocationOnScreen(uploadLoc)
    val x = event.rawX - rootLoc[0]
    val y = event.rawY - rootLoc[1]
    val uploadLeft = uploadLoc[0] - rootLoc[0]
    val uploadTop = uploadLoc[1] - rootLoc[1]
    val insideUpload = x >= uploadLeft && x <= uploadLeft + upload.width && y >= uploadTop && y <= uploadTop + upload.height
    if (!insideUpload && x > root.width * 0.84f && y < root.height * 0.14f) {
        logInstantUploadDebug("shelf-tap-hide-before", activity, root)
        lastInstantUploadShelfTapMs = SystemClock.elapsedRealtime()
        suppressInstantUploadUntilModalExit = true
        hideInstantUploadButton(activity)
        logInstantUploadDebug("shelf-tap-hide-after", activity, root)
        scheduleInstantUploadSuppressionWatcher(activity)
    }
}


internal fun InstagramHooks.scheduleInstantUploadSuppressionWatcher(activity: Activity) {
    if (instantUploadSuppressionWatcherActive) {
        logInstantUploadDebug("suppression-watcher-already-active", activity)
        return
    }
    instantUploadSuppressionWatcherActive = true
    logInstantUploadDebug("suppression-watcher-start", activity)
    val startedAt = SystemClock.elapsedRealtime()
    fun check() {
        if (!state.enableUploadInstantsFromGallery || !suppressInstantUploadUntilModalExit) {
            logInstantUploadDebug("suppression-watcher-stop-feature-or-unsuppressed", activity)
            instantUploadSuppressionWatcherActive = false
            return
        }
        val root = activity.window?.decorView
        if (root == null || !isTransparentInstagramModal(root, activity)) {
            logInstantUploadDebug("suppression-watcher-modal-exit", activity, root)
            suppressInstantUploadUntilModalExit = false
            instantUploadSuppressionWatcherActive = false
            return
        }
        logInstantUploadDebug("suppression-watcher-check", activity, root)
        if (isInstantsCameraSurface(root, activity)) {
            logInstantUploadDebug("suppression-watcher-restore", activity, root)
            instantUploadSuppressionWatcherActive = false
            restoreInstantUploadWithFirstOpenPass(activity)
            return
        }
        if (SystemClock.elapsedRealtime() - startedAt > 45_000L) {
            logInstantUploadDebug("suppression-watcher-timeout", activity, root)
            instantUploadSuppressionWatcherActive = false
            return
        }
        root.postDelayed(::check, 450L)
    }
    activity.window?.decorView?.postDelayed(::check, 250L)
}


internal fun InstagramHooks.findInstantShelfAnchor(root: View): View? {
    val rootLoc = IntArray(2)
    root.getLocationOnScreen(rootLoc)
    val candidates = mutableListOf<View>()
    fun walk(view: View?) {
        if (view == null || !view.isShown) return
        if (view.tag == INSTANT_UPLOAD_BUTTON_TAG || view.tag == INSTANT_DOWNLOAD_BUTTON_TAG) return
        val width = view.width
        val height = view.height
        if (view.isClickable && width in dp(36)..dp(96) && height in dp(36)..dp(96)) {
            val loc = IntArray(2)
            view.getLocationOnScreen(loc)
            val relX = loc[0] - rootLoc[0]
            val relY = loc[1] - rootLoc[1]
            if (relX > root.width * 0.72f && relY >= 0 && relY < root.height * 0.18f) {
                candidates += view
            }
        }
        val group = view as? ViewGroup ?: return
        for (i in 0 until group.childCount) walk(group.getChildAt(i))
    }
    walk(root)
    return candidates.maxByOrNull {
        val loc = IntArray(2)
        it.getLocationOnScreen(loc)
        loc[0]
    }
}


internal fun InstagramHooks.findInstantCloseAnchor(root: View): View? {
    if (root.width <= 0 || root.height <= 0) return null
    val rootLoc = IntArray(2)
    root.getLocationOnScreen(rootLoc)
    val candidates = mutableListOf<View>()
    fun walk(view: View?) {
        if (view == null || !view.isShown) return
        if (view.tag == INSTANT_UPLOAD_BUTTON_TAG || view.tag == INSTANT_DOWNLOAD_BUTTON_TAG) return
        val width = view.width
        val height = view.height
        if (view.isClickable && width in dp(36)..dp(112) && height in dp(36)..dp(112)) {
            val loc = IntArray(2)
            view.getLocationOnScreen(loc)
            val relX = loc[0] - rootLoc[0]
            val relY = loc[1] - rootLoc[1]
            if (relX >= 0 && relX < root.width * 0.22f && relY >= 0 && relY < root.height * 0.18f) {
                candidates += view
            }
        }
        val group = view as? ViewGroup ?: return
        for (i in 0 until group.childCount) walk(group.getChildAt(i))
    }
    walk(root)
    return candidates.minWithOrNull(
        compareBy<View> {
            val loc = IntArray(2)
            it.getLocationOnScreen(loc)
            loc[0] - rootLoc[0]
        }.thenBy {
            val loc = IntArray(2)
            it.getLocationOnScreen(loc)
            loc[1] - rootLoc[1]
        }
    )
}


internal fun InstagramHooks.findInstantViewerCollectionAnchor(root: View): View? {
    if (root.width <= 0 || root.height <= 0) return null
    val rootLoc = IntArray(2)
    root.getLocationOnScreen(rootLoc)
    val candidates = mutableListOf<View>()
    fun walk(view: View?) {
        if (view == null || !view.isShown) return
        if (view.tag == INSTANT_UPLOAD_BUTTON_TAG || view.tag == INSTANT_DOWNLOAD_BUTTON_TAG) return
        val width = view.width
        val height = view.height
        if (view.isClickable && width in dp(36)..dp(132) && height in dp(36)..dp(132)) {
            val loc = IntArray(2)
            view.getLocationOnScreen(loc)
            val relX = loc[0] - rootLoc[0]
            val relY = loc[1] - rootLoc[1]
            if (relX > root.width * 0.58f && relY >= 0 && relY < root.height * 0.18f) {
                candidates += view
            }
        }
        val group = view as? ViewGroup ?: return
        for (i in 0 until group.childCount) walk(group.getChildAt(i))
    }
    walk(root)
    return candidates.minByOrNull {
        val loc = IntArray(2)
        it.getLocationOnScreen(loc)
        loc[0]
    }
}


internal fun InstagramHooks.findCurrentInstantViewerUrl(root: View): String? {
    val rootRect = Rect()
    root.getGlobalVisibleRect(rootRect)
    val candidates = mutableListOf<ViewUrlCandidate>()
    var visited = 0
    fun walk(view: View?, depth: Int) {
        if (view == null || depth > 18 || visited++ > 1_600 || !view.isShown) return
        extractMediaUrlFromView(view)
            ?.takeIf { looksLikeMediaUrl(it) && !looksLikeProfileImageUrl(it) }
            ?.let { url ->
                val rect = Rect()
                if (view.getGlobalVisibleRect(rect) && rect.width() > 0 && rect.height() > 0) {
                    val area = (rect.width() * rect.height()).coerceAtLeast(1)
                    val distance = abs(rect.centerX() - rootRect.centerX()) + abs(rect.centerY() - rootRect.centerY())
                    candidates += ViewUrlCandidate(url, area, distance)
                }
            }
        val group = view as? ViewGroup ?: return
        for (index in 0 until group.childCount) walk(group.getChildAt(index), depth + 1)
    }
    walk(root, 0)
    candidates.sortedWith(
        compareByDescending<ViewUrlCandidate> { it.area }
            .thenBy { it.distance }
    ).firstOrNull()?.url?.let { return it }
    return bestInstantViewerRecentUrl()
}


internal fun InstagramHooks.markInstantViewerSeen() {
    val now = System.currentTimeMillis()
    val previousSeen = lastInstantViewerSeenAtMs
    if (previousSeen == 0L || now - previousSeen > 3_000L) {
        instantViewerSessionStartedAtMs = (now - 15_000L).coerceAtLeast(0L)
        synchronized(instantViewerRecentUrls) {
            instantViewerRecentUrls.clear()
        }
        synchronized(recentMediaUrlEvents) {
            recentMediaUrlEvents
                .filter { it.timeMs >= instantViewerSessionStartedAtMs && isInstantDownloadCandidateUrl(it.url) }
                .forEach { rememberInstantViewerMediaUrl(it.url, it.timeMs) }
        }
    }
    lastInstantViewerSeenAtMs = now
}


internal fun InstagramHooks.bestInstantViewerRecentUrl(): String? {
    val since = instantViewerSessionStartedAtMs.takeIf { it > 0L }
        ?: (System.currentTimeMillis() - 15_000L)
    val urls = synchronized(instantViewerRecentUrls) {
        instantViewerRecentUrls
            .filter { it.timeMs >= since && isInstantDownloadCandidateUrl(it.url) }
            .map { it.url }
            .distinct()
    }
    return urls.maxWithOrNull(
        compareBy<String> { instantViewerMediaScore(it) }
            .thenBy { it.length }
    )
}


internal fun InstagramHooks.rememberInstantViewerMediaUrl(url: String, timeMs: Long = System.currentTimeMillis()) {
    if (!isInstantDownloadCandidateUrl(url)) return
    synchronized(instantViewerRecentUrls) {
        val iterator = instantViewerRecentUrls.iterator()
        while (iterator.hasNext()) {
            if (iterator.next().url == url) iterator.remove()
        }
        instantViewerRecentUrls.addFirst(RecentMediaUrl(url, timeMs))
        val cutoff = timeMs - 60_000L
        while (instantViewerRecentUrls.size > 40) instantViewerRecentUrls.removeLast()
        while (instantViewerRecentUrls.isNotEmpty() && instantViewerRecentUrls.peekLast().timeMs < cutoff) {
            instantViewerRecentUrls.removeLast()
        }
    }
}


internal fun InstagramHooks.instantViewerRecentCount(): Int = synchronized(instantViewerRecentUrls) { instantViewerRecentUrls.size }


internal fun InstagramHooks.isInstantDownloadCandidateUrl(url: String): Boolean {
    if (!looksLikeMediaUrl(url) || looksLikeProfileImageUrl(url)) return false
    val lower = url.lowercase(Locale.US)
    if (lower.contains("sprite") || lower.contains("emoji") || lower.contains("placeholder")) return false
    return true
}


internal fun InstagramHooks.instantViewerMediaScore(url: String): Int {
    val lower = url.lowercase(Locale.US)
    var score = 0
    if (lower.contains(".mp4") || lower.contains("video")) score += 200_000_000
    if (lower.contains("s150x150") || lower.contains("s240x240") || lower.contains("s320x320")) score -= 50_000_000
    val dimensionMatch = dimensionPattern.findAll(lower)
        .mapNotNull { match ->
            val width = match.groupValues.getOrNull(1)?.toIntOrNull() ?: return@mapNotNull null
            val height = match.groupValues.getOrNull(2)?.toIntOrNull() ?: return@mapNotNull null
            width * height
        }
        .maxOrNull()
    if (dimensionMatch != null) score += dimensionMatch.coerceAtMost(100_000_000)
    if (lower.contains("/t51.") && !lower.contains("-19")) score += 2_000_000
    if (lower.contains("cdninstagram") || lower.contains("fbcdn")) score += 1_000
    return score
}


internal fun InstagramHooks.saveCurrentInstantSnapshot(activity: Activity, root: View): Boolean {
    val mediaRect = findCurrentInstantMediaRect(root) ?: return false
    if (root.width <= 0 || root.height <= 0) return false
    return runCatching {
        val rootRect = Rect()
        root.getGlobalVisibleRect(rootRect)
        val localRect = Rect(mediaRect).apply {
            offset(-rootRect.left, -rootRect.top)
            intersect(0, 0, root.width, root.height)
        }
        if (localRect.width() < dp(120) || localRect.height() < dp(120)) return false
        val full = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(full))
        val crop = Bitmap.createBitmap(full, localRect.left, localRect.top, localRect.width(), localRect.height())
        full.recycle()
        val fileName = "unknown_instant_snapshot_${java.text.SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())}.jpg"
        Thread({
            runCatching {
                openDownloadOutputStream(activity, fileName, "image/jpeg", "instant").use { output ->
                    check(crop.compress(Bitmap.CompressFormat.JPEG, 95, output)) { "Unable to encode instant snapshot" }
                }
            }.onSuccess {
                mainHandler.post { Toast.makeText(androidContext, "Saved: $fileName", Toast.LENGTH_SHORT).show() }
            }.onFailure { throwable ->
                logError("Instant snapshot save failed", throwable)
                mainHandler.post { Toast.makeText(androidContext, "Instant download failed", Toast.LENGTH_SHORT).show() }
            }
            crop.recycle()
        }, "PurrfectInstantSnapshot").start()
        Toast.makeText(androidContext, "Instagram download started", Toast.LENGTH_SHORT).show()
        true
    }.onFailure {
        logError("Instant snapshot capture failed", it)
    }.getOrDefault(false)
}


internal fun InstagramHooks.findCurrentInstantMediaRect(root: View): Rect? {
    val rootRect = Rect()
    if (!root.getGlobalVisibleRect(rootRect) || rootRect.width() <= 0 || rootRect.height() <= 0) return null
    val candidates = mutableListOf<Pair<Rect, Int>>()
    var visited = 0
    fun walk(view: View?, depth: Int) {
        if (view == null || depth > 18 || visited++ > 1_600 || !view.isShown) return
        if (view !is TextView && view !is EditText) {
            val rect = Rect()
            if (view.getGlobalVisibleRect(rect)) {
                val relTop = rect.top - rootRect.top
                val relBottom = rect.bottom - rootRect.top
                val minWidth = (rootRect.width() * 0.35f).roundToInt()
                val minHeight = (rootRect.height() * 0.18f).roundToInt()
                val area = rect.width() * rect.height()
                if (rect.width() >= minWidth &&
                    rect.height() >= minHeight &&
                    relTop > rootRect.height() * 0.08f &&
                    relBottom < rootRect.height() * 0.78f &&
                    area < rootRect.width() * rootRect.height() * 0.75f
                ) {
                    val centerPenalty = abs(rect.centerX() - rootRect.centerX()) + abs(rect.centerY() - (rootRect.top + rootRect.height() * 0.36f).roundToInt())
                    candidates += rect to (area - centerPenalty * 250)
                }
            }
        }
        val group = view as? ViewGroup ?: return
        for (index in 0 until group.childCount) walk(group.getChildAt(index), depth + 1)
    }
    walk(root, 0)
    return candidates.maxByOrNull { it.second }?.first
}


internal fun InstagramHooks.launchAnyFilePicker(context: Context?) {
    val activity = findActivity(context) ?: return
    runCatching {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_MIME_TYPES, broadMimeTypes)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        activity.startActivityForResult(intent, REQUEST_PICK_ANY_FILE)
    }.onFailure { logError("DM any-file picker launch failed", it) }
}


internal fun InstagramHooks.launchInstantImagePicker(context: Context?) {
    val baseActivity = findActivity(context) ?: currentActivity ?: return
    val activity = activeInstantsCameraActivity(baseActivity)
    runCatching {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "image/*"
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("image/jpeg", "image/png", "image/webp", "image/heic", "image/heif"))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        activity.startActivityForResult(intent, REQUEST_PICK_INSTANT_IMAGE)
    }.onFailure { logError("Instant image picker launch failed", it) }
}


internal fun InstagramHooks.handlePickedInstantImage(activity: Activity, resultCode: Int, data: Intent?) {
    val uri = data?.data
    if (resultCode != Activity.RESULT_OK || uri == null) return
    val mime = activity.contentResolver.getType(uri).orEmpty()
    if (!mime.startsWith("image/")) {
        Toast.makeText(activity, "Pick a picture for Instants", Toast.LENGTH_SHORT).show()
        return
    }
    runCatching {
        activity.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    runCatching {
        val replacement = prepareInstantReplacementImage(activity, uri)
        pendingInstantImageReplacement = PendingInstantImageReplacement(
            imageFile = replacement,
            queuedAtMs = SystemClock.elapsedRealtime()
        )
        Toast.makeText(activity, "Uploading image to Instants...", Toast.LENGTH_SHORT).show()
        val root = activity.window?.decorView
        if (root != null) {
            root.postDelayed({
                triggerNativeInstantCaptureWhenReady(activity)
            }, 450L)
        } else {
            triggerNativeInstantCaptureWhenReady(activity)
        }
    }.onFailure {
        logError("Instant image send failed", it)
        Toast.makeText(activity, "Instant upload failed", Toast.LENGTH_SHORT).show()
    }
}


internal fun InstagramHooks.prepareInstantReplacementImage(activity: Activity, uri: Uri): File {
    val bitmap = decodeInstantReplacementBitmap(activity, uri)
    val dir = File(activity.cacheDir, "purrfect_instants").apply { mkdirs() }
    val outFile = File(dir, "gallery_instant_${System.currentTimeMillis()}.jpg")
    outFile.outputStream().use { output ->
        check(bitmap.compress(Bitmap.CompressFormat.JPEG, 96, output)) { "Unable to encode selected image" }
    }
    bitmap.recycle()
    return outFile
}


internal fun InstagramHooks.decodeInstantReplacementBitmap(activity: Activity, uri: Uri): Bitmap {
    decodeInstantBitmapWithImageDecoder(activity, uri)?.let { return it }
    decodeInstantBitmapFromDescriptor(activity, uri)?.let { return it }
    decodeInstantBitmapFromStream(activity, uri)?.let { return it }
    error("Unable to decode selected image uri=$uri")
}


internal fun InstagramHooks.decodeInstantBitmapWithImageDecoder(activity: Activity, uri: Uri): Bitmap? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return null
    return runCatching {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(activity.contentResolver, uri)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val options = BitmapFactory.Options().apply {
                outWidth = info.size.width
                outHeight = info.size.height
            }
            decoder.setTargetSampleSize(instantBitmapSampleSize(options))
        }
    }.onFailure {
        logError("Instant ImageDecoder decode failed uri=$uri", it)
    }.getOrNull()
}


internal fun InstagramHooks.decodeInstantBitmapFromDescriptor(activity: Activity, uri: Uri): Bitmap? = runCatching {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    activity.contentResolver.openFileDescriptor(uri, "r")?.use { descriptor ->
        BitmapFactory.decodeFileDescriptor(descriptor.fileDescriptor, null, bounds)
    } ?: return@runCatching null
    val options = BitmapFactory.Options().apply {
        inSampleSize = instantBitmapSampleSize(bounds)
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    activity.contentResolver.openFileDescriptor(uri, "r")?.use { descriptor ->
        BitmapFactory.decodeFileDescriptor(descriptor.fileDescriptor, null, options)
    }
}.onFailure {
    logError("Instant descriptor decode failed uri=$uri", it)
}.getOrNull()


internal fun InstagramHooks.decodeInstantBitmapFromStream(activity: Activity, uri: Uri): Bitmap? = runCatching {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    activity.contentResolver.openInputStream(uri)?.use { input ->
        BitmapFactory.decodeStream(input, null, bounds)
    } ?: return@runCatching null
    val options = BitmapFactory.Options().apply {
        inSampleSize = instantBitmapSampleSize(bounds)
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    activity.contentResolver.openInputStream(uri)?.use { input ->
        BitmapFactory.decodeStream(input, null, options)
    }
}.onFailure {
    logError("Instant stream decode failed uri=$uri", it)
}.getOrNull()


internal fun InstagramHooks.instantBitmapSampleSize(bounds: BitmapFactory.Options): Int {
    val width = bounds.outWidth.takeIf { it > 0 } ?: return 1
    val height = bounds.outHeight.takeIf { it > 0 } ?: return 1
    val maxDimension = 2160
    var sampleSize = 1
    while ((width / sampleSize) > maxDimension || (height / sampleSize) > maxDimension) {
        sampleSize *= 2
    }
    return sampleSize.coerceAtLeast(1)
}


internal fun InstagramHooks.triggerNativeInstantCapture(activity: Activity) {
    val root = activity.window?.decorView ?: error("Instagram window unavailable")
    val capture = findView(root) { view ->
        view.isShown && view.contentDescription?.toString()?.equals("Capture", ignoreCase = true) == true
    }
    val rootLocation = IntArray(2)
    val captureLocation = IntArray(2)
    root.getLocationOnScreen(rootLocation)
    val (x, y) = if (capture != null && capture.width > 0 && capture.height > 0) {
        capture.getLocationOnScreen(captureLocation)
        (captureLocation[0] - rootLocation[0] + capture.width / 2f) to
            (captureLocation[1] - rootLocation[1] + capture.height / 2f)
    } else {
        root.width / 2f to root.height * 0.81f
    }
    dispatchInstantTap(root, x, y, rootLocation[0] + x, rootLocation[1] + y)
    logInfo("Triggered native Instants capture for gallery replacement")
}


internal fun InstagramHooks.triggerNativeInstantCaptureWhenReady(activity: Activity, attempt: Int = 0) {
    val targetActivity = currentReadyInstantsActivity(activity)
    val root = targetActivity.window?.decorView
    if (root == null || !isInstantsCameraSurface(root, targetActivity)) {
        if (attempt < 16) {
            (root ?: targetActivity.window?.decorView ?: activity.window?.decorView)?.postDelayed({
                triggerNativeInstantCaptureWhenReady(targetActivity, attempt + 1)
            }, 250L) ?: Handler(Looper.getMainLooper()).postDelayed({
                triggerNativeInstantCaptureWhenReady(targetActivity, attempt + 1)
            }, 250L)
        } else {
            pendingInstantImageReplacement = null
            Toast.makeText(targetActivity, "Instant upload failed", Toast.LENGTH_SHORT).show()
            logInfo("Instant capture trigger skipped: Instants camera surface not visible")
        }
        return
    }
    suppressInstantUploadUntilModalExit = false
    lastInstantUploadShelfTapMs = 0L
    ensureInstantUploadButton(targetActivity, root)
    triggerNativeInstantCapture(targetActivity)
    scheduleInstantReplacementPasses(targetActivity)
}


internal fun InstagramHooks.dispatchInstantTap(root: View, x: Float, y: Float, rawX: Float, rawY: Float) {
    val downTime = SystemClock.uptimeMillis()
    Thread({
        val down = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, rawX, rawY, 0).apply {
            source = InputDevice.SOURCE_TOUCHSCREEN
        }
        val up = MotionEvent.obtain(downTime, downTime + 80L, MotionEvent.ACTION_UP, rawX, rawY, 0).apply {
            source = InputDevice.SOURCE_TOUCHSCREEN
        }
        runCatching {
            val instrumentation = Instrumentation()
            instrumentation.sendPointerSync(down)
            Thread.sleep(80L)
            instrumentation.sendPointerSync(up)
        }.onFailure {
            logError("Instant instrumentation tap failed", it)
            root.post {
                val localDown = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, x, y, 0)
                val localUp = MotionEvent.obtain(downTime, downTime + 80L, MotionEvent.ACTION_UP, x, y, 0)
                root.dispatchTouchEvent(localDown)
                root.postDelayed({
                    runCatching { root.dispatchTouchEvent(localUp) }
                    localUp.recycle()
                }, 80L)
                localDown.recycle()
            }
        }
        down.recycle()
        up.recycle()
    }, "PurrfectInstantTap").start()
}


internal fun InstagramHooks.scheduleInstantReplacementPasses(activity: Activity) {
    val delays = longArrayOf(15L, 35L, 60L, 90L, 130L, 180L, 250L, 350L, 500L, 700L, 950L, 1300L, 1700L, 2200L, 3000L)
    Thread({
        var previousDelay = 0L
        delays.forEach { delay ->
            val sleepFor = (delay - previousDelay).coerceAtLeast(0L)
            if (sleepFor > 0L) Thread.sleep(sleepFor)
            replaceNewestNativeInstantIfPending(activity)
            previousDelay = delay
        }
    }, "PurrfectInstantReplace").start()
}


internal fun InstagramHooks.replaceNewestNativeInstantIfPending(activity: Activity) {
    val pending = pendingInstantImageReplacement ?: return
    if (SystemClock.elapsedRealtime() - pending.queuedAtMs > 6_000L) {
        pendingInstantImageReplacement = null
        return
    }
    val target = newestNativeInstantFile(activity) ?: return
    runCatching {
        pending.imageFile.inputStream().use { input ->
            target.outputStream().use { output -> input.copyTo(output) }
        }
        target.setLastModified(System.currentTimeMillis())
        logInfo("Replaced native Instants capture with gallery image path=${target.absolutePath}")
    }.onFailure {
        logError("Failed replacing native Instants capture", it)
    }
}


internal fun InstagramHooks.newestNativeInstantFile(activity: Activity): File? {
    val root = File(activity.filesDir, "ig_original_images")
    if (!root.exists()) return null
    val minLastModified = System.currentTimeMillis() - 10_000L
    var newest: File? = null
    fun walk(file: File, depth: Int) {
        if (depth > 3 || !file.exists()) return
        if (file.isFile) {
            val name = file.name.lowercase(Locale.US)
            if (name.startsWith("quicksnap_") && name.endsWith(".jpg") && file.lastModified() >= minLastModified) {
                if (newest == null || file.lastModified() > newest!!.lastModified()) newest = file
            }
            return
        }
        file.listFiles()?.forEach { walk(it, depth + 1) }
    }
    walk(root, 0)
    return newest
}


internal fun InstagramHooks.handlePickedAnyFile(activity: Activity, resultCode: Int, data: Intent?) {
    val uri = data?.data
    if (resultCode != Activity.RESULT_OK || uri == null) return
    runCatching {
        activity.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    runCatching {
        queueDirectFileUpload(activity, uri)
    }.onFailure {
        logError("DM any-file internal upload failed", it)
        Toast.makeText(activity, "File upload failed", Toast.LENGTH_SHORT).show()
    }
}


internal fun InstagramHooks.queueDirectFileUpload(activity: Activity, uri: Uri) {
    val session = lastInstagramUserSession ?: findUserSession(lastDirectFileBroadcaster)
        ?: findUserSession(lastDirectMediaCoordinator)
        ?: error("Instagram session unavailable")
    val coordinator = directMediaCoordinator(session) ?: error("Instagram direct upload coordinator unavailable")
    val threadId = lastDirectThreadId ?: error("Direct thread id unavailable")
    val displayName = displayNameForUri(activity, uri).ifBlank { "document" }
    val mime = activity.contentResolver.getType(uri)?.takeIf { it.isNotBlank() } ?: "application/octet-stream"
    val key = "purrfect_${System.currentTimeMillis()}_${displayName.hashCode().toUInt()}"
    val uploadId = System.currentTimeMillis().toString()
    val localFile = File(activity.cacheDir, "purrfect_dm_uploads").apply { mkdirs() }
        .resolve("$key-${displayName.replace(Regex("[^A-Za-z0-9._-]"), "_")}")
    activity.contentResolver.openInputStream(uri)?.use { input ->
        localFile.outputStream().use { output -> input.copyTo(output) }
    } ?: error("Unable to read selected file")

    val pendingClass = findFirstClass("X.05sL", "p000X.C05sL", "X.03tI", "p000X.C03tI")
        ?: error("PendingMedia class unavailable")
    val pending = pendingClass
        .getConstructor(String::class.java)
        .newInstance(key)
    val isV457Pending = pendingClass.name.contains("05sL")
    if (isV457Pending) {
        setField(pending, "A4j", key)
        setField(pending, "A4W", localFile.absolutePath)
        setField(pending, "A4V", mime)
        setField(pending, "A5C", uploadId)
        setField(pending, "A4m", displayName)
        setField(pending, "A09", localFile.length().coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
        setField(pending, "A1Q", createIgDirectParams(key))
        setField(pending, "A12", directFileMediaType())
    } else {
        setField(pending, "A4m", key)
        setField(pending, "A4Z", localFile.absolutePath)
        setField(pending, "A4Y", mime)
        setField(pending, "A5D", uploadId)
        setField(pending, "A4p", displayName)
        setField(pending, "A09", localFile.length().coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
        setField(pending, "A1N", createIgDirectParams(key))
        setField(pending, "A0z", directFileMediaType())
    }

    pendingDirectFileUploads[key] = DirectFileUpload(
        key = key,
        threadId = threadId,
        mutationToken = key,
        sendAttribution = "direct_thread",
        localFile = localFile
    )

    pendingMediaStore()?.let { store ->
        store.javaClass.methods.firstOrNull { it.name == "A0J" && it.parameterTypes.size == 2 }
            ?.invoke(store, pending, true)
    }

    val coordinatorClass = coordinator.javaClass
    val queueMethod = coordinatorClass.methods.firstOrNull { it.name == "A01" && Modifier.isStatic(it.modifiers) }
        ?: coordinatorClass.declaredMethods.firstOrNull { it.name == "A01" && Modifier.isStatic(it.modifiers) }
        ?: findFirstClass("X.05sa", "p000X.C05sa", "X.04tm", "p000X.C04tm")?.declaredMethods?.firstOrNull {
            it.name == "A01" && Modifier.isStatic(it.modifiers)
        }
        ?: error("Direct upload queue method unavailable")
    queueMethod.isAccessible = true
    queueMethod.invoke(null, coordinator, key)
    Toast.makeText(activity, "Uploading file...", Toast.LENGTH_SHORT).show()
    logInfo("Queued DM file upload key=$key thread=$threadId path=${localFile.absolutePath} mime=$mime")
}


internal fun InstagramHooks.broadcastDirectFileAttachment(upload: DirectFileUpload, attachmentFbid: String) {
    runCatching {
        val session = lastInstagramUserSession ?: findUserSession(lastDirectFileBroadcaster) ?: error("Instagram session unavailable")
        val builderFactory = getStaticField("X.01z1", "A01")
            ?: getStaticField("X.03zX", "A01")
            ?: error("request builder factory unavailable")
        val marker = getStaticField("X.0BRa", "A00") ?: getStaticField("X.0J46", "A00")
        val builder = builderFactory.javaClass.methods.firstOrNull { it.name == "A01" && it.parameterTypes.size == 3 }
            ?.invoke(builderFactory, marker, marker, session)
            ?: error("request builder unavailable")
        (getStaticField("X.0007", "A01") ?: getStaticField("X.000A", "A01"))?.let { integer ->
            builder.javaClass.methods.firstOrNull { it.name == "A08" && it.parameterTypes.size == 1 }
                ?.invoke(builder, integer)
        }
        (builder.javaClass.methods.firstOrNull { it.name == "A0E" && it.parameterTypes.contentEquals(arrayOf(String::class.java)) }
            ?: builder.javaClass.methods.firstOrNull { it.name == "A0B" && it.parameterTypes.contentEquals(arrayOf(String::class.java)) })
            ?.invoke(builder, "direct_v2/threads/broadcast/file_attachment/")
            ?: error("request path setter unavailable")
        val addParam = builder.javaClass.methods.firstOrNull {
            (it.name == "APN" || it.name == "ABv") &&
                it.parameterTypes.size == 2 &&
                it.parameterTypes.all { type -> type == String::class.java }
        } ?: error("request param setter unavailable")
        addParam.invoke(builder, "attachment_fbid", attachmentFbid)
        addParam.invoke(builder, "mutation_token", upload.mutationToken)
        addParam.invoke(builder, "nav_chain", currentNavChain())
        addParam.invoke(builder, "thread_id", upload.threadId)
        addParam.invoke(builder, "send_attribution", upload.sendAttribution)
        val request = (builder.javaClass.methods.firstOrNull { it.name == "A0P" && it.parameterTypes.isEmpty() }
            ?: builder.javaClass.methods.firstOrNull { it.name == "A0L" && it.parameterTypes.isEmpty() })
            ?.invoke(builder)
            ?: error("request finalizer unavailable")
        val dispatcher = findFirstClass("X.03AB", "p000X.C03AB", "X.02oh", "p000X.C02oh")
            ?: error("request dispatcher class unavailable")
        val submit = dispatcher.methods.firstOrNull { (it.name == "A05" || it.name == "A06") && it.parameterTypes.size == 2 && it.parameterTypes[1] == Integer.TYPE }
            ?: dispatcher.declaredMethods.firstOrNull { (it.name == "A05" || it.name == "A06") && it.parameterTypes.size == 2 && it.parameterTypes[1] == Integer.TYPE }
            ?: error("request dispatcher unavailable")
        submit.isAccessible = true
        submit.invoke(null, request, 319)
        pendingDirectFileUploads.remove(upload.key)
        upload.localFile.delete()
        logInfo("Broadcasted DM file attachment key=${upload.key} thread=${upload.threadId} fbid=$attachmentFbid")
        Toast.makeText(currentActivity ?: androidContext, "File sent", Toast.LENGTH_SHORT).show()
    }.onFailure {
        upload.broadcastStarted.set(false)
        logError("DM file attachment broadcast failed key=${upload.key}", it)
        Toast.makeText(currentActivity ?: androidContext, "File upload failed", Toast.LENGTH_SHORT).show()
    }
}


internal fun InstagramHooks.createIgDirectParams(mutationToken: String): Any {
    return Class.forName("com.instagram.pendingmedia.model.IGDirectParams", false, appClassLoader)
        .getConstructor()
        .newInstance()
        .also {
            setField(it, "A03", mutationToken)
            setField(it, "A04", "direct_thread")
        }
}


internal fun InstagramHooks.directFileMediaType(): Any? {
    val cls = findFirstClass("com.instagram.model.mediatype.MediaType", "X.05zk", "p000X.C05zk") ?: return null
    val constants = cls.enumConstants
    if (constants != null) {
        return constants.firstOrNull { it.toString().equals("FILE", true) || it.toString().contains("FILE", true) }
            ?: runCatching { cls.getField("A0B").get(null) }.getOrNull()
            ?: runCatching { cls.getField("A0A").get(null) }.getOrNull()
            ?: constants.firstOrNull()
    }
    return runCatching { cls.getField("A0B").get(null) }.getOrNull()
        ?: runCatching { cls.getField("A0A").get(null) }.getOrNull()
}


internal fun InstagramHooks.pendingMediaStore(): Any? {
    fun fromLazy(owner: Any?, fieldName: String): Any? {
        val lazy = getField(owner, fieldName) ?: return null
        return lazy.javaClass.methods.firstOrNull { it.name == "getValue" && it.parameterTypes.isEmpty() }?.invoke(lazy)
    }
    return fromLazy(lastDirectFileBroadcaster, "A02")
        ?: fromLazy(lastDirectMediaCoordinator, "A04")
        ?: fromLazy(lastDirectMediaCoordinator, "A05")
}


internal fun InstagramHooks.directMediaCoordinator(session: Any): Any? {
    lastDirectMediaCoordinator?.let { return it }
    return (providerService("X.05sc", session) ?: providerService("X.04tn", session))
        ?.also { lastDirectMediaCoordinator = it }
}


internal fun InstagramHooks.directFileBroadcaster(session: Any): Any? {
    lastDirectFileBroadcaster?.let { return it }
    return (providerService("X.05sj", session) ?: providerService("X.04tx", session))
        ?.also { lastDirectFileBroadcaster = it }
}


internal fun InstagramHooks.providerService(providerClassName: String, session: Any): Any? {
    return runCatching {
        val cls = Class.forName(providerClassName, false, appClassLoader)
        val provider = getStaticField(providerClassName, "A00")
            ?: cls.getDeclaredConstructor().also { it.isAccessible = true }.newInstance()
        (provider.javaClass.methods.firstOrNull { it.name == "B7c" && it.parameterTypes.size == 1 }
            ?: provider.javaClass.methods.firstOrNull { it.name == "B00" && it.parameterTypes.size == 1 })
            ?.invoke(provider, session)
    }.onFailure { logError("DM file provider service failed for $providerClassName", it) }.getOrNull()
}


internal fun InstagramHooks.rememberDirectThreadFromUri(uri: URI) {
    val path = uri.path ?: return
    if (!path.contains("/direct_v2/")) return
    val match = directThreadPathPattern.matcher(path).takeIf { it.find() } ?: return
    val id = match.group(1)?.takeIf { it.isNotBlank() } ?: return
    if (id != "broadcast") lastDirectThreadId = id
}


internal fun InstagramHooks.maybeScheduleDirectChatSnapshotFromUri(uri: URI) {
    if (!state.enableHideChats) return
    val path = uri.path?.lowercase(Locale.US).orEmpty()
    val query = uri.query?.lowercase(Locale.US).orEmpty()
    if (path.contains("/direct_v2/") ||
        path.contains("/direct/") ||
        path.contains("direct_v2") ||
        path.contains("direct_inbox") ||
        query.contains("direct_v2") ||
        query.contains("direct_inbox")
    ) {
        scheduleDirectChatDatabaseSnapshot("direct_network", 2_500L)
    }
}


internal fun InstagramHooks.displayNameForUri(context: Context, uri: Uri): String {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) {
            val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (index >= 0) cursor.getString(index)?.takeIf { it.isNotBlank() }?.let { return it }
        }
    }
    return uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "document"
}


internal fun InstagramHooks.currentNavChain(): String {
    return runCatching {
        val holder = getStaticField("X.03fe", "A00") ?: getStaticField("X.03qV", "A00") ?: return@runCatching ""
        val value = getField(getField(holder, "A02"), "A02") as? String
        value.orEmpty()
    }.getOrDefault("")
}


internal fun InstagramHooks.findUserSession(root: Any?): Any? {
    if (root == null) return null
    if (root.javaClass.name == "com.instagram.common.session.UserSession") return root
    var cls: Class<*>? = root.javaClass
    while (cls != null && cls != Any::class.java) {
        cls.declaredFields.forEach { field ->
            if (field.type.name == "com.instagram.common.session.UserSession") {
                return runCatching {
                    field.isAccessible = true
                    field.get(root)
                }.getOrNull()
            }
        }
        cls = cls.superclass
    }
    return null
}


internal fun InstagramHooks.getStaticField(className: String, fieldName: String): Any? {
    return runCatching {
        val cls = Class.forName(className, false, appClassLoader)
        val field = cls.getDeclaredField(fieldName)
        field.isAccessible = true
        field.get(null)
    }.getOrNull()
}


internal fun InstagramHooks.getField(target: Any?, fieldName: String): Any? {
    if (target == null) return null
    var cls: Class<*>? = target.javaClass
    while (cls != null && cls != Any::class.java) {
        val field = runCatching { cls.getDeclaredField(fieldName) }.getOrNull()
        if (field != null) {
            return runCatching {
                field.isAccessible = true
                field.get(target)
            }.getOrNull()
        }
        cls = cls.superclass
    }
    return null
}


internal fun InstagramHooks.setField(target: Any, fieldName: String, value: Any?) {
    var cls: Class<*>? = target.javaClass
    while (cls != null && cls != Any::class.java) {
        val field = runCatching { cls.getDeclaredField(fieldName) }.getOrNull()
        if (field != null) {
            field.isAccessible = true
            field.set(target, value)
            return
        }
        cls = cls.superclass
    }
}


internal fun InstagramHooks.injectDirectSeenButton(parent: ViewGroup, anchor: View) {
    if (parent.findViewWithTag<View>("ie_ghost_seen_btn") != null) return
    if (!directSeenControls.add(parent)) return
    val button = ImageButton(parent.context).apply {
        tag = "ie_ghost_seen_btn"
        val eye = loadModuleDrawable("ic_eye")
        if (eye != null) {
            setImageDrawable(eye)
        } else {
            setImageResource(android.R.drawable.ic_menu_view)
            setColorFilter(Color.WHITE)
        }
        background = null
        setOnClickListener { triggerDirectSeen(anchor, 200, 300L, "Seen sent", markAfterReply = true) }
        contentDescription = "Mark seen"
    }
    val params: ViewGroup.LayoutParams = when (parent) {
        is FrameLayout -> FrameLayout.LayoutParams(dp(35), dp(35), Gravity.CENTER_VERTICAL or Gravity.START).apply {
            marginStart = dp(5)
            topMargin = 25
        }
        is LinearLayout -> LinearLayout.LayoutParams(dp(35), dp(35)).apply {
            marginStart = dp(5)
            topMargin = 25
        }
        else -> ViewGroup.LayoutParams(dp(35), dp(35))
    }
    parent.post {
        runCatching {
            parent.addView(button, parent.childCount.coerceAtMost(3), params)
        }.onFailure {
            runCatching { parent.addView(button, params) }
        }
    }
}


internal fun InstagramHooks.loadModuleDrawable(name: String): Drawable? {
    return runCatching {
        val moduleContext = androidContext.createPackageContext(
            Constants.MODULE_PACKAGE_NAME,
            Context.CONTEXT_IGNORE_SECURITY
        )
        val id = moduleContext.resources.getIdentifier(name, "drawable", Constants.MODULE_PACKAGE_NAME)
        if (id == 0) return@runCatching null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            moduleContext.resources.getDrawable(id, moduleContext.theme)
        } else {
            @Suppress("DEPRECATION")
            moduleContext.resources.getDrawable(id)
        }
    }.getOrNull()
}


internal fun InstagramHooks.isDirectHeaderWithCallsOrBlend(root: View?): Boolean {
    root ?: return false
    val context = root.context ?: return false
    val headerId = context.resources.getIdentifier("header_right_buttons", "id", context.packageName)
    val header = headerId.takeIf { it != 0 }?.let { root.findViewById<View>(it) } as? ViewGroup ?: return false
    for (i in 0 until header.childCount) {
        val desc = header.getChildAt(i).contentDescription?.toString()?.lowercase(Locale.US).orEmpty()
        if (desc.contains("audio call") || desc.contains("video call") || desc.contains("blend")) return true
    }
    return false
}


internal fun InstagramHooks.triggerDirectSeen(view: View, scrollDelta: Int, delayMs: Long, toast: String, markAfterReply: Boolean) {
    val root = view.rootView ?: return
    val context = view.context ?: androidContext
    val messageListId = context.resources.getIdentifier("message_list", "id", context.packageName)
    val messageList = messageListId.takeIf { it != 0 }?.let { root.findViewById<View>(it) } as? ViewGroup
    val previous = state
    if (markAfterReply) markDmSeenAfterReply(root, view)
    messageList?.scrollBy(0, 100_000)
    InstagramFeatureStateStore.update(previous.copy(isGhostSeen = false, source = "manual-dm-seen"))
    messageList?.scrollBy(0, -scrollDelta)
    view.postDelayed({
        messageList?.scrollBy(0, scrollDelta)
        val current = state
        if (!current.isGhostSeen) {
            InstagramFeatureStateStore.update(current.copy(isGhostSeen = previous.isGhostSeen, source = previous.source))
        }
        Toast.makeText(context, toast, Toast.LENGTH_SHORT).show()
        refreshVisibleRoots("manual-dm-seen")
    }, delayMs)
}


internal fun InstagramHooks.applyCaptureOverlay(activity: Activity) {
    if (!state.captureUiElementIdsEnabled) {
        captureOverlayStates.remove(activity)?.remove()
        return
    }
    val decor = activity.window?.decorView as? ViewGroup ?: return
    val overlayState = captureOverlayStates.getOrPut(activity) { CaptureOverlayState() }
    val button = overlayState.button ?: createCaptureButton(activity, decor, overlayState).also {
        overlayState.button = it
    }
    if (button.parent != decor) {
        removeFromParent(button)
        decor.addView(button, createInitialCaptureButtonLayout(activity))
    }
}


internal fun InstagramHooks.createCaptureButton(activity: Activity, decor: ViewGroup, overlayState: CaptureOverlayState): TextView {
    return TextView(activity).apply {
        text = "ID"
        setTextColor(Color.WHITE)
        textSize = 14f
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        isClickable = true
        isFocusable = true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) elevation = dp(12).toFloat()
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(0xE6000000.toInt())
            setStroke(dp(2), Color.WHITE)
        }
        setOnTouchListener(object : View.OnTouchListener {
            private val touchSlop = ViewConfiguration.get(activity).scaledTouchSlop
            private var downRawX = 0f
            private var downRawY = 0f
            private var downLeft = 0
            private var downTop = 0
            private var dragging = false

            override fun onTouch(view: View, event: MotionEvent): Boolean {
                val currentDecor = view.parent as? ViewGroup ?: decor
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downRawX = event.rawX
                        downRawY = event.rawY
                        val params = frameParams(view)
                        downLeft = params.leftMargin
                        downTop = params.topMargin
                        dragging = false
                        return true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = event.rawX - downRawX
                        val dy = event.rawY - downRawY
                        if (kotlin.math.abs(dx) > touchSlop || kotlin.math.abs(dy) > touchSlop) dragging = true
                        if (dragging) moveCaptureButton(activity, currentDecor, view, downLeft + dx.roundToInt(), downTop + dy.roundToInt())
                        return true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        if (!dragging && event.actionMasked == MotionEvent.ACTION_UP) {
                            startCapturePicker(activity, currentDecor, overlayState)
                        }
                        return true
                    }
                }
                return true
            }
        })
    }
}


internal fun InstagramHooks.createInitialCaptureButtonLayout(activity: Activity): FrameLayout.LayoutParams {
    val size = dp(52)
    val margin = dp(16)
    val width = activity.resources.displayMetrics.widthPixels
    return FrameLayout.LayoutParams(size, size, Gravity.TOP or Gravity.START).apply {
        leftMargin = (width - size - margin).coerceAtLeast(margin)
        topMargin = dp(160)
    }
}


internal fun InstagramHooks.frameParams(view: View): FrameLayout.LayoutParams {
    val raw = view.layoutParams
    if (raw is FrameLayout.LayoutParams) {
        raw.gravity = Gravity.TOP or Gravity.START
        return raw
    }
    return FrameLayout.LayoutParams(raw?.width ?: ViewGroup.LayoutParams.WRAP_CONTENT, raw?.height ?: ViewGroup.LayoutParams.WRAP_CONTENT).apply {
        gravity = Gravity.TOP or Gravity.START
        view.layoutParams = this
    }
}


internal fun InstagramHooks.moveCaptureButton(activity: Activity, decor: ViewGroup, button: View, left: Int, top: Int) {
    val params = frameParams(button)
    val width = decor.width.takeIf { it > 0 } ?: activity.resources.displayMetrics.widthPixels
    val height = decor.height.takeIf { it > 0 } ?: activity.resources.displayMetrics.heightPixels
    val buttonWidth = button.width.takeIf { it > 0 } ?: params.width
    val buttonHeight = button.height.takeIf { it > 0 } ?: params.height
    params.leftMargin = left.coerceIn(0, (width - buttonWidth).coerceAtLeast(0))
    params.topMargin = top.coerceIn(0, (height - buttonHeight).coerceAtLeast(0))
    button.layoutParams = params
}


internal fun InstagramHooks.startCapturePicker(activity: Activity, decor: ViewGroup, overlayState: CaptureOverlayState) {
    removeFromParent(overlayState.pickerOverlay)
    val overlay = FrameLayout(activity).apply {
        isClickable = true
        isFocusable = true
        setBackgroundColor(0x330A84FF)
    }
    val label = TextView(activity).apply {
        text = "Tap an element"
        setTextColor(Color.WHITE)
        textSize = 14f
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        setPadding(dp(16), dp(8), dp(16), dp(8))
        background = GradientDrawable().apply {
            setColor(0xE6000000.toInt())
            cornerRadius = dp(20).toFloat()
        }
    }
    overlay.addView(label, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
        topMargin = dp(28)
    })
    overlay.setOnTouchListener { _, event ->
        if (event.actionMasked != MotionEvent.ACTION_UP) return@setOnTouchListener true
        removeFromParent(overlay)
        overlayState.pickerOverlay = null
        val target = findBestCaptureViewAt(decor, event.rawX, event.rawY, overlayState)
        showCapturedView(activity, decor, target)
        true
    }
    overlayState.pickerOverlay = overlay
    decor.addView(overlay, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
}


internal fun InstagramHooks.findBestCaptureViewAt(root: View, rawX: Float, rawY: Float, overlayState: CaptureOverlayState): View? {
    val candidates = mutableListOf<CaptureCandidate>()
    fun collect(view: View, depth: Int) {
        if (view == root) {
            if (view is ViewGroup) for (i in view.childCount - 1 downTo 0) collect(view.getChildAt(i), depth + 1)
            return
        }
        if (view == overlayState.button || view == overlayState.pickerOverlay) return
        if (view.visibility != View.VISIBLE || view.alpha <= 0.01f) return
        if (!isPointInside(view, rawX, rawY)) return
        if (view is ViewGroup) for (i in view.childCount - 1 downTo 0) collect(view.getChildAt(i), depth + 1)
        if (view.width > 0 && view.height > 0 && !view.javaClass.name.contains("Guideline") && !view.javaClass.name.contains("ViewStub")) {
            candidates += CaptureCandidate(view, depth)
        }
    }
    collect(root, 0)
    return candidates.minWithOrNull(
        compareBy<CaptureCandidate> { it.area }
            .thenBy { it.isViewGroup }
            .thenByDescending { it.depth }
            .thenByDescending { it.hasId }
            .thenByDescending { it.interactive }
    )?.view
}


internal fun InstagramHooks.isPointInside(view: View, rawX: Float, rawY: Float): Boolean {
    val location = IntArray(2)
    view.getLocationOnScreen(location)
    return view.width > 0 && view.height > 0 &&
        rawX >= location[0] && rawX <= location[0] + view.width &&
        rawY >= location[1] && rawY <= location[1] + view.height
}


internal fun InstagramHooks.showCapturedView(activity: Activity, root: View, target: View?) {
    if (target == null) {
        Toast.makeText(activity, "No UI element found here.", Toast.LENGTH_SHORT).show()
        return
    }
    val targetId = resourceEntryName(target)
    val namedTarget = targetId?.let { target } ?: findNearestNamedAncestor(target, root)
    val nearestId = namedTarget?.let { resourceEntryName(it) }
    val selector = if (targetId == null) buildSelector(target, root).orEmpty() else ""
    val copyValue = targetId ?: selector.ifBlank { nearestId ?: describeViewPath(target, root) }
    val hideValue = targetId ?: selector
    val message = buildString {
        append("Selected: ").append(target.javaClass.name).append('\n')
        append("ID: ").append(targetId?.let { "#$it" } ?: "NO_ID").append('\n')
        if (targetId == null && nearestId != null) {
            append("Nearest ID: #").append(nearestId).append('\n')
            append("Nearest view: ").append(namedTarget?.javaClass?.name).append('\n')
        }
        if (targetId == null && selector.isNotBlank()) {
            append("Exact selector: ").append(selectorDisplayName(selector)).append('\n')
        }
        append('\n').append("Path: ").append(describeViewPath(target, root))
    }
    val builder = AlertDialog.Builder(activity)
        .setTitle("UI Element ID")
        .setMessage(message)
        .setPositiveButton("Copy") { _, _ ->
            val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            clipboard?.setPrimaryClip(ClipData.newPlainText("Instagram UI element ID", copyValue))
            Toast.makeText(activity, "Copied: $copyValue", Toast.LENGTH_SHORT).show()
        }
        .setNegativeButton("Close", null)
    if (hideValue.isNotBlank()) {
        builder.setNeutralButton("Hide") { _, _ -> hideCapturedElement(activity, hideValue, target) }
    }
    builder.show()
}


internal fun InstagramHooks.hideCapturedElement(activity: Activity, idOrSelector: String, target: View?) {
    if (idOrSelector.startsWith("selector:v1|")) {
        val clean = idOrSelector.trim()
        if (clean.isBlank()) return
        val old = state
        val next = (old.hiddenUiElementSelectors.lineSequence().map { it.trim() }.filter { it.isNotEmpty() } + clean)
            .distinct()
            .joinToString("\n")
        InstagramFeatureStateStore.update(old.copy(hiddenUiElementSelectors = next, source = "capture-ui"))
        hideCapturedTargetImmediately(activity, target, "capture-ui-selector")
        persistStringFeatureUpdateBroadcastOnly("hiddenUiElementSelectors", next)
        Toast.makeText(activity, "Hidden exact element.", Toast.LENGTH_SHORT).show()
        return
    }
    val clean = InstagramFeatureState.normalizeUiElementId(idOrSelector)
    if (clean.isBlank()) {
        Toast.makeText(activity, "This element has no resource ID.", Toast.LENGTH_SHORT).show()
        return
    }
    val old = state
    val next = (old.hiddenUiElementIds.lineSequence().map { it.trim() }.filter { it.isNotEmpty() } + clean)
        .distinct()
        .joinToString("\n")
    InstagramFeatureStateStore.update(old.copy(hiddenUiElementIds = next, source = "capture-ui"))
    hideCapturedTargetImmediately(activity, target, "capture-ui-id")
    persistStringFeatureUpdateBroadcastOnly("hiddenUiElementIds", next)
    Toast.makeText(activity, "Hidden: $clean", Toast.LENGTH_SHORT).show()
}


internal fun InstagramHooks.hideCapturedTargetImmediately(activity: Activity, target: View?, reason: String) {
    val view = target?.takeIf { it.isAttachedToWindow && it.visibility == View.VISIBLE }
    if (view != null) {
        hideView(view, reason)
        view.post {
            compactRowsAroundHiddenUiView(view, Collections.newSetFromMap(IdentityHashMap<View, Boolean>()))
            applyCaptureOverlay(activity)
        }
        return
    }
    activity.window?.decorView?.let { root ->
        root.post { scanTree(root, reason, 120) }
    }
}


internal fun InstagramHooks.persistStringFeatureUpdateBroadcastOnly(key: String, value: String) {
    mainHandler.post {
        androidContext.sendBroadcast(
            Intent(Constants.INSTAGRAM_FEATURE_PREF_UPDATE_ACTION)
                .setPackage(Constants.MODULE_PACKAGE_NAME)
                .putExtra(Constants.INSTAGRAM_FEATURE_PREF_KEY_EXTRA, key)
                .putExtra(Constants.INSTAGRAM_FEATURE_PREF_STRING_EXTRA, value)
                .putExtra(Constants.INSTAGRAM_FEATURE_PREF_IS_STRING_EXTRA, true)
        )
    }
}


internal fun InstagramHooks.removeFromParent(view: View?) {
    val parent = view?.parent as? ViewGroup ?: return
    parent.removeView(view)
}


internal fun InstagramHooks.findFirstImageView(view: View): ImageView? {
    if (view is ImageView) return view
    if (view is ViewGroup) {
        for (i in 0 until view.childCount) {
            findFirstImageView(view.getChildAt(i))?.let { return it }
        }
    }
    return null
}


internal fun InstagramHooks.toggleSelectedGhostOptions(activity: Activity) {
    val old = state
    val selectedStates = listOf(
        old.quickToggleSeen to old.isGhostSeen,
        old.quickToggleTyping to old.isGhostTyping,
        old.quickToggleScreenshot to old.isGhostScreenshot,
        old.quickToggleViewOnce to old.isGhostViewOnce,
        old.quickToggleStory to old.isGhostStory,
        old.quickToggleLive to old.isGhostLive,
        old.quickToggleEphemeral to old.keepEphemeralMessages,
        old.quickToggleUnsend to old.keepUnsentMessages,
        old.quickToggleReplays to old.enableUnlimitedReplays,
        old.quickTogglePermanentView to old.permanentViewMode,
        old.quickToggleAllowScreenshots to old.allowScreenshots
    )
    if (selectedStates.none { it.first }) {
        Toast.makeText(activity, "No Ghost Mode options selected", Toast.LENGTH_SHORT).show()
        applyGhostIndicator(activity)
        return
    }
    val newValue = !selectedStates.any { (selected, active) -> selected && active }
    val changes = linkedMapOf<String, Boolean>()
    fun change(enabled: Boolean, key: String) {
        if (enabled) changes[key] = newValue
    }
    change(old.quickToggleSeen, "isGhostSeen")
    change(old.quickToggleTyping, "isGhostTyping")
    change(old.quickToggleScreenshot, "isGhostScreenshot")
    change(old.quickToggleViewOnce, "isGhostViewOnce")
    change(old.quickToggleStory, "isGhostStory")
    change(old.quickToggleLive, "isGhostLive")
    change(old.quickToggleEphemeral, "keepEphemeralMessages")
    change(old.quickToggleUnsend, "keepUnsentMessages")
    change(old.quickToggleReplays, "enableUnlimitedReplays")
    change(old.quickTogglePermanentView, "permanentViewMode")
    change(old.quickToggleAllowScreenshots, "allowScreenshots")

    val next = old.copy(
        isGhostSeen = changes["isGhostSeen"] ?: old.isGhostSeen,
        isGhostTyping = changes["isGhostTyping"] ?: old.isGhostTyping,
        isGhostScreenshot = changes["isGhostScreenshot"] ?: old.isGhostScreenshot,
        isGhostViewOnce = changes["isGhostViewOnce"] ?: old.isGhostViewOnce,
        isGhostStory = changes["isGhostStory"] ?: old.isGhostStory,
        isGhostLive = changes["isGhostLive"] ?: old.isGhostLive,
        keepEphemeralMessages = changes["keepEphemeralMessages"] ?: old.keepEphemeralMessages,
        keepUnsentMessages = changes["keepUnsentMessages"] ?: old.keepUnsentMessages,
        enableUnlimitedReplays = changes["enableUnlimitedReplays"] ?: old.enableUnlimitedReplays,
        permanentViewMode = changes["permanentViewMode"] ?: old.permanentViewMode,
        allowScreenshots = changes["allowScreenshots"] ?: old.allowScreenshots,
        source = "inbox-long-press"
    )
    InstagramFeatureStateStore.update(next)
    persistBooleanFeatureUpdates(changes)
    if (next.allowScreenshots) activity.window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    applyGhostIndicator(activity)
    Toast.makeText(activity, if (newValue) "Ghost Mode Enabled" else "Ghost Mode Disabled", Toast.LENGTH_SHORT).show()
}


internal fun InstagramHooks.updateHostFeatureGroup(activity: Activity, keys: List<String>, checked: Boolean, sectionTitle: String) {
    keys.forEach { persistBooleanFeatureUpdate(it, checked) }
    findHostFeatureSection(sectionTitle)
        ?.let { showFeatureSectionDialog(activity, it) }
}

