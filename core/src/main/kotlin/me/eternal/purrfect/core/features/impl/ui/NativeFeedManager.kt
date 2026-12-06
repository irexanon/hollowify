package me.eternal.purrfect.core.features.impl.ui

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.PersonRemove
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import me.eternal.purrfect.common.data.ContentType
import me.eternal.purrfect.common.messaging.MessagingConstraints
import me.eternal.purrfect.common.messaging.MessagingTask
import me.eternal.purrfect.common.messaging.MessagingTaskType
import me.eternal.purrfect.common.ui.theme.LocalPurrfectSkin
import me.eternal.purrfect.core.event.events.impl.BindViewEvent
import me.eternal.purrfect.core.features.Feature
import me.eternal.purrfect.core.features.impl.experiments.AddFriendSourceSpoof
import me.eternal.purrfect.core.features.impl.messaging.Messaging
import me.eternal.purrfect.core.ui.CustomComposable
import me.eternal.purrfect.core.ui.PurrfectGlassCard
import me.eternal.purrfect.core.ui.addForegroundDrawable
import me.eternal.purrfect.core.ui.randomTag
import me.eternal.purrfect.core.ui.removeForegroundDrawable
import me.eternal.purrfect.core.util.dataBuilder
import me.eternal.purrfect.core.util.hook.HookStage
import me.eternal.purrfect.core.util.hook.hook
import me.eternal.purrfect.core.util.hook.hookConstructor
import me.eternal.purrfect.core.util.ktx.getObjectFieldOrNull
import me.eternal.purrfect.core.util.ktx.isDarkTheme
import me.eternal.purrfect.mapper.impl.FriendRelationshipChangerMapper
import me.eternal.purrfect.mapper.impl.FriendsFeedEventDispatcherMapper
import me.eternal.purrfect.mapper.impl.FriendsFeedSectionMapper
import java.lang.ref.WeakReference
import java.lang.reflect.Field
import java.lang.reflect.Modifier as ReflectModifier
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume
import kotlin.random.Random

class NativeFeedManager : Feature("NativeFeedManager") {
    data class SelectedConversation(
        val conversationId: String,
        val displayName: String,
        val isGroup: Boolean,
        val otherUserId: String?,
    )

    private data class CachedConvMeta(
        val displayName: String,
        val isGroup: Boolean,
        val otherUserId: String?,
    )

    private enum class ConfirmActionType {
        CLEAR_MESSAGES,
        REMOVE_FRIENDS
    }

    companion object {
        private const val SELECTION_DRAWABLE_TAG = "nativeFeedManagerSelection"
        private val ROW_CLICK_METHODS = arrayOf(
            "onClickFeed",
            "onDoubleClickFeed",
            "onClickFriendAvatar",
            "onClickChatButton",
            "onClickReply",
            "onClickStory",
            "onItemLongPress"
        )
    }

    private var isSelectionMode by mutableStateOf(false)

    private var isProcessingAction by mutableStateOf(false)

    private var actionProgressText by mutableStateOf("")

    private var activeConfirmDialog by mutableStateOf<ConfirmActionType?>(null)

    private var alsoClearFromFeed by mutableStateOf(false)

    private val selectedConversations = mutableStateMapOf<String, SelectedConversation>()

    private val convMetaCache = ConcurrentHashMap<String, CachedConvMeta>()
    private val trackedRowViews = Collections.synchronizedMap(WeakHashMap<View, String>())
    private val boundConversationTag = randomTag()

    @Volatile
    private var sectionMapperViewModelInnerField: String? = null

    @Volatile
    private var sectionMapperConversationIdField: String? = null

    @Volatile
    private var sectionMapperFeedEntryHolderField: String? = null

    @Volatile
    private var sectionMapperFeedEntryField: String? = null

    @Volatile
    private var sectionMapperViewModelClass: Class<*>? = null

    @Volatile
    private var feedRecyclerViewRef: WeakReference<ViewGroup>? = null

    @Volatile
    private var localFriendRelationshipChangerRef: WeakReference<Any>? = null

    @Volatile
    private var overlayComposable: CustomComposable? = null

    private val tr get() = context.translation

    override fun init() {
        onNextActivityCreate {
            resolveFeedViewModelMappings()

            // Backup capture of FriendRelationshipChanger in case AddFriendSourceSpoof did not run
            context.mappings.useMapper(FriendRelationshipChangerMapper::class) {
                classReference.get()?.hookConstructor(HookStage.AFTER) { param ->
                    localFriendRelationshipChangerRef = WeakReference(param.thisObject())
                }
            }

            // 1. Intercept all row clicks ONLY while Selection Mode is active (Shortcuts stay 100% native & clickable)
            context.mappings.useMapper(FriendsFeedEventDispatcherMapper::class) {
                if (classReference.get() == null || viewModelField.get() == null) {
                    runCatching { context.mappings.refresh() }.onFailure {
                        context.log.error("Failed to refresh mappings for NativeFeedManager clicks", it)
                    }
                    classLoader = context.androidContext.classLoader
                }

                val dispatcherClass = classReference.get() ?: return@useMapper
                val vmFieldName = viewModelField.get()?.toString() ?: return@useMapper
                val availableMethods = dispatcherClass.declaredMethods.map { it.name }.toSet() +
                    dispatcherClass.methods.map { it.name }.toSet()

                ROW_CLICK_METHODS.forEach { methodName ->
                    if (!availableMethods.contains(methodName)) return@forEach
                    runCatching {
                        dispatcherClass.hook(methodName, HookStage.BEFORE) { param ->
                            if (!isSelectionMode) return@hook
                            val eventObj = param.argNullable<Any>(0) ?: return@hook
                            val viewModel = eventObj.getObjectFieldOrNull(vmFieldName) ?: return@hook
                            val conversationId = extractConversationIdFromViewModel(viewModel) ?: return@hook

                            param.setResult(null)
                            if (isProcessingAction) return@hook

                            toggleSelection(conversationId, viewModel)
                        }
                    }.onFailure {
                        context.log.warn("NativeFeedManager could not hook $methodName: ${it.message}")
                    }
                }
            }

            // 2. Track bound rows and paint selection highlight
            context.event.subscribe(BindViewEvent::class) { event ->
                val conversationId = event.getFeedConversationId() ?: return@subscribe
                val view = event.view

                view.setTag(boundConversationTag, conversationId)
                synchronized(trackedRowViews) {
                    trackedRowViews[view] = conversationId
                }

                val selected = isSelectionMode && selectedConversations.containsKey(conversationId)
                updateViewHighlight(view, selected)
            }
        }
    }

    private fun resolveFeedViewModelMappings() {
        context.mappings.useMapper(FriendsFeedSectionMapper::class) {
            if (viewModelClass.getAsClass() == null || conversationIdField.get() == null) {
                runCatching { context.mappings.refresh() }.onFailure {
                    context.log.error("Failed to refresh mappings for NativeFeedManager viewModel", it)
                }
                classLoader = context.androidContext.classLoader
            }
            sectionMapperViewModelClass = viewModelClass.getAsClass()
            sectionMapperViewModelInnerField = viewModelInnerField.get()
            sectionMapperConversationIdField = conversationIdField.get()
            sectionMapperFeedEntryHolderField = feedEntryHolderField.get()
            sectionMapperFeedEntryField = feedEntryField.get()
        }
    }

    fun enterSelectionMode() {
        val activity = context.mainActivity ?: return
        activity.runOnUiThread {
            isSelectionMode = true
            alsoClearFromFeed = false
            activeConfirmDialog = null
            findFeedRecyclerView()?.let { rv ->
                syncVisibleRowsFromRecyclerView(rv)
            }
            attachOverlayIfNeeded()
            refreshAllTrackedHighlights()
        }
    }

    fun exitSelectionMode() {
        context.mainActivity?.runOnUiThread {
            isSelectionMode = false
            isProcessingAction = false
            activeConfirmDialog = null
            actionProgressText = ""
            selectedConversations.clear()
            refreshAllTrackedHighlights()
            overlayComposable?.let {
                context.inAppOverlay.removeCustomComposable(it)
            }
            overlayComposable = null
        }
    }

    private fun extractViewModelFromViewHolder(vh: Any): Any? {
        val vmClass = sectionMapperViewModelClass
        val visited = java.util.IdentityHashMap<Any, Boolean>()
        fun scan(obj: Any?, depth: Int): Any? {
            if (obj == null || depth > 2 || visited.put(obj, true) != null) return null
            if (vmClass != null && vmClass.isInstance(obj)) return obj
            val cn = obj.javaClass.name
            if (cn.startsWith("android.") || cn.startsWith("androidx.") || cn.startsWith("java.") || cn.startsWith("kotlin.")) return null
            if (depth > 0 && extractConversationIdFromViewModel(obj) != null) return obj
            var c: Class<*>? = obj.javaClass
            while (c != null && c != Any::class.java) {
                if (c.name.startsWith("android.") || c.name.startsWith("java.")) break
                for (f in c.declaredFields) {
                    if (ReflectModifier.isStatic(f.modifiers) || f.type.isPrimitive || f.type == String::class.java) continue
                    val v = runCatching { f.isAccessible = true; f.get(obj) }.getOrNull() ?: continue
                    if (v is View) continue
                    if (vmClass != null && vmClass.isInstance(v)) return v
                    if (depth < 2) {
                        scan(v, depth + 1)?.let { return it }
                    }
                }
                c = c.superclass
            }
            return null
        }
        return scan(vh, 0)
    }

    private fun findFeedRecyclerView(): ViewGroup? {
        feedRecyclerViewRef?.get()?.let { existing ->
            if (existing.isAttachedToWindow && existing.visibility == View.VISIBLE && existing.childCount > 0) {
                return existing
            }
        }
        val decor = context.mainActivity?.window?.decorView ?: return feedRecyclerViewRef?.get()
        val queue = ArrayDeque<View>()
        queue.add(decor)
        var bestRv: ViewGroup? = null
        var bestScore = -1

        while (queue.isNotEmpty()) {
            val v = queue.removeFirst()
            if (v is ViewGroup && v.visibility == View.VISIBLE) {
                if (v.javaClass.name.contains("RecyclerView") && v.childCount > 0) {
                    val getChildVh = v.javaClass.methods.firstOrNull {
                        it.name == "getChildViewHolder" && it.parameterCount == 1
                    }
                    val getAdapter = v.javaClass.methods.firstOrNull {
                        it.name == "getAdapter" && it.parameterCount == 0
                    }
                    val adapter = runCatching { getAdapter?.invoke(v) }.getOrNull()
                    if (adapter != null) {
                        var hasFeedVm = false
                        val checkLimit = minOf(v.childCount, 6)
                        for (i in 0 until checkLimit) {
                            val child = v.getChildAt(i) ?: continue
                            if (child.getTag(boundConversationTag) is String) {
                                hasFeedVm = true
                                break
                            }
                            val vh = runCatching { getChildVh?.invoke(v, child) }.getOrNull()
                            if (vh != null && extractViewModelFromViewHolder(vh) != null) {
                                hasFeedVm = true
                                break
                            }
                        }
                        val canScrollV = v.canScrollVertically(1) || v.canScrollVertically(-1) || v.height > v.width
                        val itemCount = runCatching {
                            adapter.javaClass.getMethod("getItemCount").invoke(adapter) as? Int
                        }.getOrNull() ?: 0
                        val score = (if (hasFeedVm) 1_000_000 else 0) + (if (canScrollV) 10_000 else 0) + itemCount
                        if (hasFeedVm && score > bestScore) {
                            bestScore = score
                            bestRv = v
                        }
                    }
                }
                for (i in 0 until v.childCount) {
                    queue.add(v.getChildAt(i))
                }
            }
        }

        if (bestRv != null) {
            feedRecyclerViewRef = WeakReference(bestRv)
            return bestRv
        }
        return feedRecyclerViewRef?.get()
    }

    private fun syncVisibleRowsFromRecyclerView(rv: ViewGroup) {
        val getChildVh = rv.javaClass.methods.firstOrNull {
            it.name == "getChildViewHolder" && it.parameterCount == 1
        } ?: return
        for (i in 0 until rv.childCount) {
            val child = rv.getChildAt(i) ?: continue
            if (!child.isAttachedToWindow || child.visibility != View.VISIBLE) continue
            val existingTag = child.getTag(boundConversationTag) as? String
            if (existingTag != null) {
                synchronized(trackedRowViews) { trackedRowViews[child] = existingTag }
                continue
            }
            val vh = runCatching { getChildVh.invoke(rv, child) }.getOrNull() ?: continue
            val vm = extractViewModelFromViewHolder(vh) ?: continue
            val convId = extractConversationIdFromViewModel(vm) ?: continue
            child.setTag(boundConversationTag, convId)
            synchronized(trackedRowViews) {
                trackedRowViews[child] = convId
            }
            if (isSelectionMode) {
                updateViewHighlight(child, selectedConversations.containsKey(convId))
            }
        }
    }

    private fun extractConversationIdFromViewModel(viewModel: Any): String? {
        val innerFieldName = sectionMapperViewModelInnerField
        val convFieldName = sectionMapperConversationIdField
        if (innerFieldName != null && convFieldName != null) {
            val inner = viewModel.getObjectFieldOrNull(innerFieldName)
            val convId = inner?.getObjectFieldOrNull(convFieldName) as? String
            if (!convId.isNullOrBlank()) return convId
        }
        val str = viewModel.toString()
        if (!str.startsWith("FriendFeedItemViewModel")) return null
        return str.substringAfter("conversationId: ", "").substringBefore("\n").takeIf { it.isNotBlank() }
    }

    private fun extractFeedEntryObject(viewModel: Any): Any? {
        val innerFieldName = sectionMapperViewModelInnerField ?: return null
        val holderFieldName = sectionMapperFeedEntryHolderField ?: return null
        val feedEntryFieldName = sectionMapperFeedEntryField ?: return null
        return viewModel.getObjectFieldOrNull(innerFieldName)
            ?.getObjectFieldOrNull(holderFieldName)
            ?.getObjectFieldOrNull(feedEntryFieldName)
    }

    private fun resolveConversationMeta(conversationId: String, viewModel: Any?): CachedConvMeta {
        convMetaCache[conversationId]?.let { return it }

        var displayName: String? = null
        var isGroup = false

        viewModel?.let { vm ->
            extractFeedEntryObject(vm)?.let { fe ->
                val title = fe.getObjectFieldOrNull("mTitle") as? String
                if (!title.isNullOrBlank()) displayName = title
                val participants = fe.getObjectFieldOrNull("mParticipants") as? List<*>
                val convTypeStr = fe.getObjectFieldOrNull("mConversationType")?.toString()
                if (convTypeStr?.contains("USERCREATEDGROUP", ignoreCase = true) == true ||
                    (participants != null && participants.size > 2)
                ) {
                    isGroup = true
                }
            }
        }

        val entry = context.database.getFeedEntryByConversationId(conversationId)
        if (entry != null) {
            if (entry.conversationType == 1 || (entry.participantsSize ?: 0) > 2) {
                isGroup = true
            }
            if (displayName.isNullOrBlank()) {
                displayName = entry.feedDisplayName ?: entry.friendDisplayName ?: entry.friendDisplayUsername
            }
        }

        val otherUserId = if (isGroup) null else context.database.getDMOtherParticipant(conversationId)
        if (otherUserId == null && entry == null) {
            val convType = context.database.getConversationType(conversationId)
            if (convType == 1) isGroup = true
        }
        if (!isGroup && displayName.isNullOrBlank() && otherUserId != null) {
            displayName = context.database.getFriendInfo(otherUserId)?.let {
                it.displayName ?: it.mutableUsername
            }
        }

        return CachedConvMeta(
            displayName = displayName?.takeIf { it.isNotBlank() } ?: conversationId.take(8),
            isGroup = isGroup,
            otherUserId = otherUserId
        ).also {
            convMetaCache[conversationId] = it
        }
    }

    private fun toggleSelection(conversationId: String, viewModel: Any?) {
        val alreadySelected = selectedConversations.containsKey(conversationId)
        if (alreadySelected) {
            selectedConversations.remove(conversationId)
            paintConversationRows(conversationId, false)
            hapticTickForConversation(conversationId)
            return
        }

        // Optimistic instant selection + visual highlight; enrich metadata asynchronously
        val quickMeta = convMetaCache[conversationId]
        selectedConversations[conversationId] = SelectedConversation(
            conversationId = conversationId,
            displayName = quickMeta?.displayName ?: conversationId.take(8),
            isGroup = quickMeta?.isGroup ?: false,
            otherUserId = quickMeta?.otherUserId
        )
        paintConversationRows(conversationId, true)
        hapticTickForConversation(conversationId)

        if (quickMeta == null) {
            context.coroutineScope.launch(Dispatchers.IO) {
                val resolved = resolveConversationMeta(conversationId, viewModel)
                withContext(Dispatchers.Main) {
                    if (selectedConversations.containsKey(conversationId)) {
                        selectedConversations[conversationId] = SelectedConversation(
                            conversationId = conversationId,
                            displayName = resolved.displayName,
                            isGroup = resolved.isGroup,
                            otherUserId = resolved.otherUserId
                        )
                    }
                }
            }
        }
    }

    private fun hapticTickForConversation(conversationId: String) {
        val targetView = synchronized(trackedRowViews) {
            trackedRowViews.entries.firstOrNull { it.value == conversationId }?.key
        }
        targetView?.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
    }

    private fun paintConversationRows(conversationId: String, selected: Boolean) {
        val matchingViews = synchronized(trackedRowViews) {
            trackedRowViews.entries.filter { it.value == conversationId }.map { it.key }
        }
        context.mainActivity?.runOnUiThread {
            matchingViews.forEach { view ->
                if (view.getTag(boundConversationTag) == conversationId) {
                    updateViewHighlight(view, selected && isSelectionMode)
                }
            }
        }
    }

    private fun refreshAllTrackedHighlights() {
        val snapshot = synchronized(trackedRowViews) {
            trackedRowViews.entries.map { it.key to it.value }
        }
        snapshot.forEach { (view, convId) ->
            val currentId = (view.getTag(boundConversationTag) as? String) ?: convId
            val selected = isSelectionMode && selectedConversations.containsKey(currentId)
            updateViewHighlight(view, selected)
        }
    }

    private fun findBitmojiCircleInRow(rowView: View, density: Float): Triple<Float, Float, Float> {
        val w = rowView.width.toFloat()
        val h = rowView.height.toFloat()
        val isRtl = rowView.layoutDirection == View.LAYOUT_DIRECTION_RTL

        if (rowView is ViewGroup && w > 0f && h > 0f) {
            val minAvatarPx = 32f * density
            val maxAvatarPx = 76f * density
            val edgeMarginPx = 44f * density
            val tempRect = Rect()
            var bestCandidate: Triple<Float, Float, Float>? = null

            fun scan(group: ViewGroup, depth: Int) {
                if (depth > 4) return
                for (i in 0 until group.childCount) {
                    val child = group.getChildAt(i)
                    if (child.visibility != View.VISIBLE || child.width <= 0 || child.height <= 0) continue
                    val cw = child.width.toFloat()
                    val ch = child.height.toFloat()
                    val isSquareish = cw in minAvatarPx..maxAvatarPx &&
                        ch in minAvatarPx..maxAvatarPx &&
                        kotlin.math.abs(cw - ch) <= 14f * density
                    if (isSquareish) {
                        tempRect.set(0, 0, child.width, child.height)
                        val ok = runCatching {
                            rowView.offsetDescendantRectToMyCoords(child, tempRect)
                            true
                        }.getOrDefault(false)
                        if (ok) {
                            val nearStartEdge = if (isRtl) {
                                tempRect.right >= w - edgeMarginPx
                            } else {
                                tempRect.left <= edgeMarginPx
                            }
                            if (nearStartEdge) {
                                val cx = tempRect.exactCenterX()
                                val cy = tempRect.exactCenterY()
                                val r = (maxOf(cw, ch) / 2f) + (1.5f * density)
                                if (bestCandidate == null || r > bestCandidate!!.third) {
                                    bestCandidate = Triple(cx, cy, r)
                                }
                            }
                        }
                    }
                    if (child is ViewGroup) {
                        scan(child, depth + 1)
                    }
                }
            }
            scan(rowView, 0)
            if (bestCandidate != null) return bestCandidate!!
        }

        // Standard Snapchat Friend Feed Bitmoji position fallback (works even for canvas/Valdi rows)
        val fallbackRadius = minOf(h * 0.36f, 25f * density).coerceAtLeast(18f * density)
        val fallbackCx = if (isRtl) w - (38f * density) else (38f * density)
        val fallbackCy = h / 2f
        return Triple(fallbackCx, fallbackCy, fallbackRadius)
    }

    private fun updateViewHighlight(view: View, selected: Boolean) {
        if (!selected) {
            view.removeForegroundDrawable(SELECTION_DRAWABLE_TAG)
            view.invalidate()
            return
        }
        val density = context.resources.displayMetrics.density
        val isDark = runCatching { view.context.isDarkTheme() }.getOrDefault(true)
        val rowRef = WeakReference(view)
        view.addForegroundDrawable(SELECTION_DRAWABLE_TAG, object : Drawable() {
            private val rowTintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = if (isDark) 0x16FFFFFF else 0x121B1B1B
            }
            private val leftBarPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = if (isDark) 0xFFE2E2E2.toInt() else 0xFF1B1B1B.toInt()
            }
            private val bitmojiShadePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = if (isDark) 0xCC121212.toInt() else 0xBB1B1B1B.toInt()
            }
            private val bitmojiRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 2.4f * density
                color = if (isDark) 0xFFE2E2E2.toInt() else 0xFF1B1B1B.toInt()
            }
            private val checkStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 3.0f * density
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
                color = 0xFFFFFFFF.toInt()
            }
            private val checkPath = Path()

            override fun draw(canvas: Canvas) {
                val target = rowRef.get() ?: return
                val vw = target.width.toFloat()
                val vh = target.height.toFloat()
                if (vw <= 0f || vh <= 0f) return

                val isRtl = target.layoutDirection == View.LAYOUT_DIRECTION_RTL

                // 1. Subtle monochrome row selection wash + crisp start-edge accent bar
                val inset = 2f * density
                canvas.drawRoundRect(
                    RectF(inset, inset, vw - inset, vh - inset),
                    12f * density,
                    12f * density,
                    rowTintPaint
                )
                val barW = 3.5f * density
                val barRect = if (isRtl) {
                    RectF(vw - barW - inset, 8f * density, vw - inset, vh - 8f * density)
                } else {
                    RectF(inset, 8f * density, inset + barW, vh - 8f * density)
                }
                canvas.drawRoundRect(barRect, barW, barW, leftBarPaint)

                // 2. Monochrome obsidian shade + crisp ring + bold checkmark directly over the Bitmoji avatar
                val (cx, cy, radius) = findBitmojiCircleInRow(target, density)
                canvas.drawCircle(cx, cy, radius, bitmojiShadePaint)
                canvas.drawCircle(cx, cy, radius, bitmojiRingPaint)

                // Draw crisp vector checkmark centered on the shaded Bitmoji
                checkPath.reset()
                val s = radius * 0.48f
                checkPath.moveTo(cx - s * 0.85f, cy + s * 0.05f)
                checkPath.lineTo(cx - s * 0.18f, cy + s * 0.72f)
                checkPath.lineTo(cx + s * 0.92f, cy - s * 0.62f)
                canvas.drawPath(checkPath, checkStrokePaint)
            }

            override fun setAlpha(alpha: Int) {}
            override fun setColorFilter(colorFilter: ColorFilter?) {}
            @Deprecated("Deprecated in Java")
            override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
        })
        view.invalidate()
    }

    private fun clearAllSelections() {
        selectedConversations.clear()
        refreshAllTrackedHighlights()
    }

    private suspend fun executeClearMessages(targets: List<SelectedConversation>, clearFromFeed: Boolean) {
        isProcessingAction = true
        val messagingFeature = context.feature(Messaging::class)
        var succeeded = 0
        try {
            targets.forEachIndexed { index, target ->
                withContext(Dispatchers.Main) {
                    actionProgressText = "Clearing ${index + 1}/${targets.size}: ${target.displayName}"
                }
                val countState = mutableIntStateOf(0)
                runCatching {
                    MessagingTask(
                        context.messagingBridge,
                        target.conversationId,
                        taskType = MessagingTaskType.DELETE,
                        constraints = listOf(
                            MessagingConstraints.MY_USER_ID(context.messagingBridge),
                            { contentType != ContentType.STATUS.id }
                        ),
                        processedMessageCount = countState,
                    ).run()
                    if (clearFromFeed) {
                        suspendClearFeed(messagingFeature, target.conversationId)
                    }
                    succeeded++
                }.onFailure {
                    context.log.error("NativeFeedManager failed clearing ${target.conversationId}", it)
                }
                delay(Random.nextLong(10L, 40L))
            }
        } finally {
            withContext(Dispatchers.Main) {
                isProcessingAction = false
                actionProgressText = ""
                clearAllSelections()
                context.shortToast("Cleared $succeeded/${targets.size} chat(s)")
            }
        }
    }

    private suspend fun suspendClearFeed(messagingFeature: Messaging, conversationId: String) =
        suspendCancellableCoroutine<Unit> { continuation ->
            runCatching {
                messagingFeature.clearConversationFromFeed(
                    conversationId,
                    onError = {
                        if (!continuation.isCompleted) continuation.resume(Unit)
                    },
                    onSuccess = {
                        if (!continuation.isCompleted) continuation.resume(Unit)
                    }
                )
            }.onFailure {
                if (!continuation.isCompleted) continuation.resume(Unit)
            }
        }

    private suspend fun executeRemoveFriends(targets: List<SelectedConversation>) {
        val dmTargets = targets.mapNotNull { target ->
            if (target.isGroup) return@mapNotNull null
            val uid = target.otherUserId ?: context.database.getDMOtherParticipant(target.conversationId)
            uid?.let { target to it }
        }
        if (dmTargets.isEmpty()) {
            withContext(Dispatchers.Main) {
                context.shortToast(tr.getOrNull("native_feed_manager.no_dm_selected_toast") ?: "Only 1:1 friends can be removed")
            }
            return
        }

        val frcInstance = runCatching {
            context.feature(AddFriendSourceSpoof::class).friendRelationshipChangerInstance
        }.getOrNull() ?: localFriendRelationshipChangerRef?.get()

        if (frcInstance == null) {
            withContext(Dispatchers.Main) {
                context.longToast("FriendRelationshipChanger not ready yet; open a profile or try again")
            }
            return
        }

        isProcessingAction = true
        val messagingFeature = context.feature(Messaging::class)
        var removedCount = 0
        try {
            dmTargets.forEachIndexed { index, (target, userId) ->
                withContext(Dispatchers.Main) {
                    actionProgressText = "Removing ${index + 1}/${dmTargets.size}: ${target.displayName}"
                }
                runCatching {
                    removeFriendByUserId(frcInstance, userId)
                    if (alsoClearFromFeed) {
                        suspendClearFeed(messagingFeature, target.conversationId)
                    }
                    removedCount++
                }.onFailure {
                    context.log.error("NativeFeedManager failed removing $userId", it)
                }
                delay(Random.nextLong(500L, 1200L))
            }
        } finally {
            withContext(Dispatchers.Main) {
                isProcessingAction = false
                actionProgressText = ""
                clearAllSelections()
                context.shortToast("Removed $removedCount/${dmTargets.size} friend(s)")
            }
        }
    }

    private fun removeFriendByUserId(frcInstance: Any, userId: String) {
        context.mappings.useMapper(FriendRelationshipChangerMapper::class) {
            val runFriendDurableJobMethod = classReference.getAsClass()?.methods?.firstOrNull {
                it.name == runFriendDurableJob.getAsString()
            } ?: throw IllegalStateException("Missing runFriendDurableJob method")

            val jobClass = context.androidContext.classLoader.loadClass("com.snap.identity.job.snapchatter.RemoveFriendDurableJob")
            val removeFriendDurableJob = jobClass.constructors.firstOrNull {
                it.parameterTypes.size == 1
            }?.run {
                newInstance(
                    parameterTypes[0].dataBuilder {
                        set("a", userId)
                        set("b", "DELETED_BY_MY_FRIENDS")
                        set("f", "")
                    }
                )
            } ?: throw IllegalStateException("Failed to build RemoveFriendDurableJob")

            val completable = runFriendDurableJobMethod.invoke(
                null,
                frcInstance,
                userId,
                removeFriendDurableJob,
                0x5,
                "DELETED_BY_MY_FRIENDS",
            )!!
            completable::class.java.methods.first {
                it.name == "subscribe" && it.parameterTypes.isEmpty()
            }.invoke(completable)
        }
    }

    private fun attachOverlayIfNeeded() {
        if (overlayComposable != null) {
            context.inAppOverlay.removeCustomComposable(overlayComposable!!)
        }

        val composable: CustomComposable = {
            val skin = LocalPurrfectSkin.current
            val count = selectedConversations.size
            val dmSelectedCount = selectedConversations.values.count { !it.isGroup }
            val groupSelectedCount = count - dmSelectedCount
            val processing = isProcessingAction
            val progressText = actionProgressText
            val confirmType = activeConfirmDialog

            val dangerColor = if (skin.isDark) Color(0xFFFF6B6B) else Color(0xFFC62828)

            AnimatedVisibility(
                visible = isSelectionMode,
                enter = slideInVertically(animationSpec = spring(dampingRatio = 0.85f, stiffness = 420f)) { it / 2 } + fadeIn(),
                exit = slideOutVertically { it / 2 } + fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 12.dp)
            ) {
                val dockShape = RoundedCornerShape(24.dp)
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 520.dp)
                        .shadow(
                            elevation = 18.dp,
                            shape = dockShape,
                            spotColor = skin.glowPrimary.copy(alpha = 0.16f),
                            ambientColor = skin.glowSecondary.copy(alpha = 0.12f)
                        ),
                    shape = dockShape,
                    color = skin.cardOverlayColor,
                    contentColor = skin.textPrimary,
                    tonalElevation = 0.dp,
                    shadowElevation = 0.dp,
                    border = BorderStroke(1.dp, skin.glassBorder.copy(alpha = 0.85f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                Brush.verticalGradient(
                                    listOf(skin.glassSpecular, Color.Transparent)
                                )
                            )
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            // Hollowify Header Row: Icon Badge + Count/Subtitle + Clear All Pill + Done
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(RoundedCornerShape(11.dp))
                                        .background(skin.glassSurface)
                                        .border(1.dp, skin.glassBorder.copy(alpha = 0.85f), RoundedCornerShape(11.dp)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Checklist,
                                        contentDescription = null,
                                        tint = skin.glowPrimary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }

                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "$count selected",
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = skin.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val subtitleText = when {
                                        processing && progressText.isNotBlank() -> progressText
                                        count == 0 -> tr.getOrNull("native_feed_manager.shortcuts_hint")
                                            ?: "Tap chats to select"
                                        groupSelectedCount > 0 -> "$dmSelectedCount friend(s) • $groupSelectedCount group(s)"
                                        else -> "$dmSelectedCount friend(s) ready"
                                    }
                                    Text(
                                        text = subtitleText,
                                        fontSize = 11.5.sp,
                                        color = skin.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                if (count > 0) {
                                    Surface(
                                        onClick = { if (!processing) clearAllSelections() },
                                        enabled = !processing,
                                        shape = CircleShape,
                                        color = skin.glassSurface,
                                        border = BorderStroke(1.dp, skin.glassBorder.copy(alpha = 0.85f)),
                                        modifier = Modifier
                                            .heightIn(min = 36.dp)
                                            .testTag("native_feed_manager_clear_all_button")
                                    ) {
                                        Box(
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = tr.getOrNull("native_feed_manager.clear_selection") ?: "Clear All",
                                                fontSize = 11.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = skin.textPrimary,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }

                                Surface(
                                    onClick = { if (!processing) exitSelectionMode() },
                                    enabled = !processing,
                                    shape = CircleShape,
                                    color = skin.glassSurface,
                                    border = BorderStroke(1.dp, skin.glassBorder.copy(alpha = 0.85f)),
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("native_feed_manager_close_button")
                                ) {
                                    Box(
                                        modifier = Modifier.size(36.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Close,
                                            contentDescription = tr.getOrNull("native_feed_manager.close") ?: "Done",
                                            tint = skin.textPrimary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }

                            if (processing) {
                                LinearProgressIndicator(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(3.dp)
                                        .clip(CircleShape),
                                    color = skin.glowPrimary,
                                    trackColor = skin.glassBorder.copy(alpha = 0.35f)
                                )
                            }

                            // Primary Action Buttons: Clear Messages & Remove Friends
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("native_feed_manager_clear_msgs_button"),
                                    enabled = !processing && count > 0,
                                    onClick = { activeConfirmDialog = ConfirmActionType.CLEAR_MESSAGES },
                                    shape = RoundedCornerShape(14.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = skin.glowPrimary,
                                        contentColor = skin.primaryButtonText,
                                        disabledContainerColor = skin.glassSurface,
                                        disabledContentColor = skin.textSecondary.copy(alpha = 0.45f)
                                    )
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.DeleteSweep,
                                        contentDescription = null,
                                        modifier = Modifier.size(17.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = tr.getOrNull("native_feed_manager.clear_messages") ?: "Clear Msgs",
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                val removeEnabled = !processing && count > 0
                                OutlinedButton(
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("native_feed_manager_remove_friends_button"),
                                    enabled = removeEnabled,
                                    onClick = {
                                        if (dmSelectedCount == 0) {
                                            context.shortToast(
                                                tr.getOrNull("native_feed_manager.no_dm_selected_toast")
                                                    ?: "Only 1:1 friends can be removed (groups skipped)"
                                            )
                                        } else {
                                            activeConfirmDialog = ConfirmActionType.REMOVE_FRIENDS
                                        }
                                    },
                                    shape = RoundedCornerShape(14.dp),
                                    border = BorderStroke(
                                        1.dp,
                                        if (removeEnabled) dangerColor.copy(alpha = 0.48f) else skin.glassBorder.copy(alpha = 0.45f)
                                    ),
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        containerColor = if (removeEnabled) dangerColor.copy(alpha = 0.14f) else skin.glassSurface,
                                        contentColor = dangerColor,
                                        disabledContainerColor = skin.glassSurface,
                                        disabledContentColor = skin.textSecondary.copy(alpha = 0.45f)
                                    )
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.PersonRemove,
                                        contentDescription = null,
                                        modifier = Modifier.size(17.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = tr.getOrNull("native_feed_manager.remove_friends") ?: "Remove Friends",
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (confirmType != null) {
                val isRemoveAction = confirmType == ConfirmActionType.REMOVE_FRIENDS
                Dialog(onDismissRequest = { activeConfirmDialog = null }) {
                    PurrfectGlassCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 420.dp),
                        title = when (confirmType) {
                            ConfirmActionType.CLEAR_MESSAGES ->
                                tr.getOrNull("native_feed_manager.confirm_clear_title") ?: "Clear Messages"
                            ConfirmActionType.REMOVE_FRIENDS ->
                                tr.getOrNull("native_feed_manager.confirm_remove_title") ?: "Remove Friends"
                        },
                        subtitle = if (isRemoveAction) {
                            "$dmSelectedCount friend(s) selected"
                        } else {
                            "$count chat(s) selected"
                        },
                        icon = if (isRemoveAction) Icons.Default.PersonRemove else Icons.Default.DeleteSweep
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = skin.glassSurface,
                                border = BorderStroke(1.dp, skin.glassBorder.copy(alpha = 0.7f))
                            ) {
                                Text(
                                    text = when (confirmType) {
                                        ConfirmActionType.CLEAR_MESSAGES ->
                                            "Clear your messages in $count selected chat(s)?"
                                        ConfirmActionType.REMOVE_FRIENDS ->
                                            "Remove $dmSelectedCount selected friend(s)?" +
                                                if (groupSelectedCount > 0) " ($groupSelectedCount group(s) will be skipped)" else ""
                                    },
                                    fontSize = 13.sp,
                                    color = skin.textSecondary,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp)
                                )
                            }

                            Surface(
                                onClick = { alsoClearFromFeed = !alsoClearFromFeed },
                                shape = RoundedCornerShape(14.dp),
                                color = skin.glassSurface,
                                border = BorderStroke(1.dp, skin.glassBorder.copy(alpha = 0.7f)),
                                modifier = Modifier.testTag("native_feed_manager_also_clear_switch")
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = tr.getOrNull("native_feed_manager.also_clear_from_feed")
                                            ?: "Also clear from feed",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = skin.textPrimary
                                    )
                                    Switch(
                                        checked = alsoClearFromFeed,
                                        onCheckedChange = { alsoClearFromFeed = it },
                                        colors = SwitchDefaults.colors(
                                            checkedThumbColor = skin.primaryButtonText,
                                            checkedTrackColor = skin.glowPrimary,
                                            uncheckedThumbColor = skin.textSecondary,
                                            uncheckedTrackColor = skin.cardOverlayColor,
                                            uncheckedBorderColor = skin.glassBorder
                                        )
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                OutlinedButton(
                                    onClick = { activeConfirmDialog = null },
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("native_feed_manager_cancel_button"),
                                    shape = RoundedCornerShape(14.dp),
                                    border = BorderStroke(1.dp, skin.glassBorder.copy(alpha = 0.85f)),
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        containerColor = skin.glassSurface,
                                        contentColor = skin.textPrimary
                                    )
                                ) {
                                    Text("Cancel", fontWeight = FontWeight.SemiBold)
                                }

                                Button(
                                    onClick = {
                                        val targets = selectedConversations.values.toList()
                                        val clearFeed = alsoClearFromFeed
                                        val actionToRun = confirmType
                                        activeConfirmDialog = null
                                        context.coroutineScope.launch(Dispatchers.IO) {
                                            when (actionToRun) {
                                                ConfirmActionType.CLEAR_MESSAGES ->
                                                    executeClearMessages(targets, clearFeed)
                                                ConfirmActionType.REMOVE_FRIENDS ->
                                                    executeRemoveFriends(targets)
                                            }
                                        }
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("native_feed_manager_confirm_button"),
                                    shape = RoundedCornerShape(14.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (isRemoveAction) Color(0xFFD32F2F) else skin.glowPrimary,
                                        contentColor = if (isRemoveAction) Color.White else skin.primaryButtonText
                                    )
                                ) {
                                    Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Confirm", fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }
        }

        overlayComposable = composable
        context.inAppOverlay.addCustomComposable(composable)
    }
}
