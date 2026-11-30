package me.eternal.purrfect.core.features.impl.ui

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.ShapeDrawable
import android.graphics.drawable.shapes.Shape
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.PersonRemove
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Whatshot
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import me.eternal.purrfect.common.data.ContentType
import me.eternal.purrfect.common.messaging.MessagingConstraints
import me.eternal.purrfect.common.messaging.MessagingTask
import me.eternal.purrfect.common.messaging.MessagingTaskType
import me.eternal.purrfect.common.ui.theme.LocalPurrfectSkin
import me.eternal.purrfect.core.database.FeedSortStats
import me.eternal.purrfect.core.event.events.impl.BindViewEvent
import me.eternal.purrfect.core.features.Feature
import me.eternal.purrfect.core.features.impl.experiments.AddFriendSourceSpoof
import me.eternal.purrfect.core.features.impl.messaging.Messaging
import me.eternal.purrfect.core.ui.CustomComposable
import me.eternal.purrfect.core.ui.addForegroundDrawable
import me.eternal.purrfect.core.ui.randomTag
import me.eternal.purrfect.core.ui.removeForegroundDrawable
import me.eternal.purrfect.core.util.dataBuilder
import me.eternal.purrfect.core.util.hook.HookStage
import me.eternal.purrfect.core.util.hook.hook
import me.eternal.purrfect.core.util.hook.hookConstructor
import me.eternal.purrfect.core.util.ktx.getObjectFieldOrNull
import me.eternal.purrfect.mapper.impl.FriendRelationshipChangerMapper
import me.eternal.purrfect.mapper.impl.FriendsFeedEventDispatcherMapper
import me.eternal.purrfect.mapper.impl.FriendsFeedSectionMapper
import java.lang.ref.WeakReference
import java.lang.reflect.Constructor
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier as ReflectModifier
import java.lang.reflect.Proxy
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume

class NativeFeedManager : Feature("NativeFeedManager") {
    enum class SortMode {
        DEFAULT,
        INACTIVE_FIRST,
        UNOPENED_STREAKS_FIRST
    }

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

    private data class AdapterSubjectBinding(
        val adapterRef: WeakReference<Any>,
        val subjectField: Field,
        val getValueMethod: Method,
        val onNextMethod: Method,
    )

    private enum class ConfirmActionType {
        CLEAR_MESSAGES,
        REMOVE_FRIENDS
    }

    companion object {
        private const val SELECTION_DRAWABLE_TAG = "nativeFeedManagerSelection"
        private const val INACTIVE_THRESHOLD_MS = 3L * 24L * 60L * 60L * 1000L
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

    private var sortMode by mutableStateOf(SortMode.DEFAULT)

    private var keepSortOnClose by mutableStateOf(false)

    private var isProcessingAction by mutableStateOf(false)

    private var actionProgressText by mutableStateOf("")

    private var activeConfirmDialog by mutableStateOf<ConfirmActionType?>(null)

    private var alsoClearFromFeed by mutableStateOf(false)

    private val selectedConversations = mutableStateMapOf<String, SelectedConversation>()

    @Volatile
    private var sortStatsMap: Map<String, FeedSortStats> = emptyMap()

    private val liveInteractionStates = ConcurrentHashMap<String, String>()
    private val convMetaCache = ConcurrentHashMap<String, CachedConvMeta>()
    private val trackedRowViews = Collections.synchronizedMap(WeakHashMap<View, String>())
    private val boundConversationTag = randomTag()

    @Volatile
    private var sectionMapperViewModelInnerField: String? = null

    @Volatile
    private var sectionMapperConversationIdField: String? = null

    @Volatile
    private var sectionMapperInteractionStateField: String? = null

    @Volatile
    private var sectionMapperFeedEntryHolderField: String? = null

    @Volatile
    private var sectionMapperFeedEntryField: String? = null

    @Volatile
    private var sectionMapperListWrapperClass: Class<*>? = null

    @Volatile
    private var sectionMapperListWrapperField: String? = null

    @Volatile
    private var sectionMapperListWrapperCtor: Constructor<*>? = null

    @Volatile
    private var recyclerAdapterBinding: AdapterSubjectBinding? = null

    @Volatile
    private var localFriendRelationshipChangerRef: WeakReference<Any>? = null

    @Volatile
    private var overlayComposable: CustomComposable? = null

    private val tr get() = context.translation

    override fun init() {
        onNextActivityCreate {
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

            // 2. Hook FriendsFeedSection.t() AFTER to intercept Observable emissions and sort items live
            context.mappings.useMapper(FriendsFeedSectionMapper::class) {
                if (classReference.get() == null || feedObservableMethod.get() == null) {
                    runCatching { context.mappings.refresh() }.onFailure {
                        context.log.error("Failed to refresh mappings for NativeFeedManager section", it)
                    }
                    classLoader = context.androidContext.classLoader
                }

                sectionMapperViewModelInnerField = viewModelInnerField.get()
                sectionMapperConversationIdField = conversationIdField.get()
                sectionMapperInteractionStateField = interactionStateField.get()
                sectionMapperFeedEntryHolderField = feedEntryHolderField.get()
                sectionMapperFeedEntryField = feedEntryField.get()
                sectionMapperListWrapperClass = listWrapperClass.getAsClass()
                sectionMapperListWrapperField = listWrapperField.get()
                sectionMapperListWrapperCtor = sectionMapperListWrapperClass?.constructors?.firstOrNull {
                    it.parameterTypes.size == 1 && it.parameterTypes[0] == List::class.java
                }

                val sectionClass = classReference.get() ?: return@useMapper
                val obsMethodName = feedObservableMethod.get()?.toString() ?: return@useMapper

                val classLoader = context.androidContext.classLoader
                val obsMapClass = runCatching {
                    classLoader.loadClass("io.reactivex.rxjava3.internal.operators.observable.ObservableMap")
                }.getOrNull() ?: return@useMapper
                val obsSourceClass = runCatching {
                    classLoader.loadClass("io.reactivex.rxjava3.core.ObservableSource")
                }.getOrNull() ?: return@useMapper
                val rxFunctionClass = runCatching {
                    classLoader.loadClass("io.reactivex.rxjava3.functions.Function")
                }.getOrNull() ?: return@useMapper
                val obsMapCtor = runCatching {
                    obsMapClass.getConstructor(obsSourceClass, rxFunctionClass)
                }.getOrNull() ?: return@useMapper

                sectionClass.hook(obsMethodName, HookStage.AFTER) { param ->
                    val originalObservable = param.getResult() ?: return@hook
                    val proxyFunction = Proxy.newProxyInstance(
                        classLoader,
                        arrayOf(rxFunctionClass)
                    ) { _, method, args ->
                        if (method.name == "apply") {
                            val rawWrapper = args?.getOrNull(0)
                            applySortToWrapper(rawWrapper)
                        } else {
                            null
                        }
                    }
                    runCatching {
                        param.setResult(obsMapCtor.newInstance(originalObservable, proxyFunction))
                    }.onFailure {
                        context.log.error("Failed to wrap FriendsFeedSection observable", it)
                    }
                }
            }

            // 3. Track bound rows, paint selection highlight, and capture RecyclerView Adapter BehaviorSubject
            context.event.subscribe(BindViewEvent::class) { event ->
                val conversationId = event.getFeedConversationId() ?: return@subscribe
                val view = event.view

                captureInteractionStateFromViewModel(conversationId, event.prevModel)
                view.setTag(boundConversationTag, conversationId)
                synchronized(trackedRowViews) {
                    trackedRowViews[view] = conversationId
                }

                if (recyclerAdapterBinding?.adapterRef?.get() == null) {
                    tryCaptureRecyclerAdapter(view)
                }

                val selected = isSelectionMode && selectedConversations.containsKey(conversationId)
                updateViewHighlight(view, selected)
            }
        }
    }

    fun enterSelectionMode() {
        val activity = context.mainActivity ?: return
        activity.runOnUiThread {
            isSelectionMode = true
            alsoClearFromFeed = false
            activeConfirmDialog = null
            attachOverlayIfNeeded()
            refreshAllTrackedHighlights()
        }
        context.coroutineScope.launch(Dispatchers.IO) {
            precomputeSortStats()
            if (sortMode != SortMode.DEFAULT) {
                triggerFeedRefresh()
            }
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
            val shouldResetSort = !keepSortOnClose && sortMode != SortMode.DEFAULT
            if (shouldResetSort) {
                sortMode = SortMode.DEFAULT
            }
            overlayComposable?.let {
                context.inAppOverlay.removeCustomComposable(it)
            }
            overlayComposable = null
            if (shouldResetSort) {
                triggerFeedRefresh()
            }
        }
    }

    private fun switchSortMode(newMode: SortMode) {
        if (sortMode == newMode) return
        sortMode = newMode
        context.coroutineScope.launch(Dispatchers.IO) {
            if (newMode != SortMode.DEFAULT) {
                precomputeSortStats()
            }
            triggerFeedRefresh()
        }
    }

    private fun precomputeSortStats() {
        runCatching {
            sortStatsMap = context.database.getFeedSortStatsBatch(limit = 3000)
        }.onFailure {
            context.log.error("Failed to precompute feed sort stats", it)
        }
    }

    private fun tryCaptureRecyclerAdapter(rowView: View) {
        var current: Any? = rowView.parent
        repeat(6) {
            if (current == null) return@repeat
            val clsName = current!!::class.java.name
            if (clsName.contains("RecyclerView") && current is ViewGroup) {
                val getAdapterMethod = current!!::class.java.methods.firstOrNull {
                    it.name == "getAdapter" && it.parameterCount == 0
                } ?: return
                val adapter = runCatching { getAdapterMethod.invoke(current) }.getOrNull() ?: return
                val subjectField = adapter::class.java.declaredFields.firstOrNull { field ->
                    field.type.name == "io.reactivex.rxjava3.subjects.BehaviorSubject"
                }?.apply { isAccessible = true } ?: return
                val subject = runCatching { subjectField.get(adapter) }.getOrNull() ?: return
                val getValueMethod = subject::class.java.methods.firstOrNull { m ->
                    !ReflectModifier.isStatic(m.modifiers) &&
                        m.parameterCount == 0 &&
                        m.returnType == Any::class.java
                } ?: return
                val onNextMethod = subject::class.java.methods.firstOrNull { m ->
                    m.name == "onNext" && m.parameterCount == 1
                } ?: return

                recyclerAdapterBinding = AdapterSubjectBinding(
                    adapterRef = WeakReference(adapter),
                    subjectField = subjectField,
                    getValueMethod = getValueMethod,
                    onNextMethod = onNextMethod
                )
                return
            }
            current = (current as? View)?.parent
        }
    }

    private fun triggerFeedRefresh() {
        val binding = recyclerAdapterBinding ?: return
        val adapter = binding.adapterRef.get() ?: return
        val mainActivity = context.mainActivity ?: return
        mainActivity.runOnUiThread {
            runCatching {
                val subject = binding.subjectField.get(adapter) ?: return@runCatching
                val currentValue = binding.getValueMethod.invoke(subject) ?: return@runCatching
                binding.onNextMethod.invoke(subject, currentValue)
            }.onFailure {
                context.log.warn("NativeFeedManager could not re-trigger feed adapter: ${it.message}")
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

    private fun captureInteractionStateFromViewModel(conversationId: String, viewModel: Any) {
        val innerFieldName = sectionMapperViewModelInnerField ?: return
        val stateFieldName = sectionMapperInteractionStateField ?: return
        val inner = viewModel.getObjectFieldOrNull(innerFieldName) ?: return
        val stateName = inner.getObjectFieldOrNull(stateFieldName)?.toString() ?: return
        liveInteractionStates[conversationId] = stateName
    }

    private fun extractInteractionStateName(viewModel: Any): String? {
        val innerFieldName = sectionMapperViewModelInnerField ?: return null
        val stateFieldName = sectionMapperInteractionStateField ?: return null
        return viewModel.getObjectFieldOrNull(innerFieldName)
            ?.getObjectFieldOrNull(stateFieldName)
            ?.toString()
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

    private fun updateViewHighlight(view: View, selected: Boolean) {
        if (!selected) {
            view.removeForegroundDrawable(SELECTION_DRAWABLE_TAG)
            return
        }
        val density = context.resources.displayMetrics.density
        view.addForegroundDrawable(SELECTION_DRAWABLE_TAG, ShapeDrawable(object : Shape() {
            private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = 0x337C4DFF
            }
            private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 2f * density
                color = 0xFF9E7BFF.toInt()
            }
            private val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = 0xFF7C4DFF.toInt()
            }
            private val checkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = 0xFFFFFFFF.toInt()
                textSize = 12f * density
                typeface = Typeface.DEFAULT_BOLD
                textAlign = Paint.Align.CENTER
            }

            override fun draw(canvas: Canvas, paint: Paint) {
                val inset = 3f * density
                val rect = RectF(inset, inset, width - inset, height - inset)
                val radius = 12f * density
                canvas.drawRoundRect(rect, radius, radius, fillPaint)
                canvas.drawRoundRect(rect, radius, radius, strokePaint)

                val badgeRadius = 10f * density
                val cx = width - (16f * density)
                val cy = height / 2f
                canvas.drawCircle(cx, cy, badgeRadius, badgePaint)
                val textY = cy - ((checkPaint.descent() + checkPaint.ascent()) / 2f)
                canvas.drawText("\u2713", cx, textY, checkPaint)
            }
        }))
    }

    @Suppress("UNCHECKED_CAST")
    private fun applySortToWrapper(rawWrapper: Any?): Any? {
        if (rawWrapper == null || sortMode == SortMode.DEFAULT) return rawWrapper

        val wrapperFieldName = sectionMapperListWrapperField ?: return rawWrapper
        val wrapperCtor = sectionMapperListWrapperCtor ?: return rawWrapper
        val originalList = rawWrapper.getObjectFieldOrNull(wrapperFieldName) as? List<Any?>
            ?: return rawWrapper
        if (originalList.size <= 1) return rawWrapper

        val statsSnapshot = sortStatsMap
        val mode = sortMode
        val nowMs = System.currentTimeMillis()

        data class IndexedRow(
            val index: Int,
            val item: Any?,
            val conversationId: String?,
            val tier: Int,
            val secondaryScore: Int,
            val streakCount: Int,
            val activityTimestamp: Long,
        )

        val feedItems = ArrayList<IndexedRow>(originalList.size)
        val nonFeedItems = ArrayList<Any?>(4)

        originalList.forEachIndexed { idx, item ->
            val convId = item?.let { extractConversationIdFromViewModel(it) }
            if (convId == null || item == null) {
                nonFeedItems.add(item)
                return@forEachIndexed
            }

            val stats = statsSnapshot[convId]
            val stateName = extractInteractionStateName(item) ?: liveInteractionStates[convId]
            val isPendingSentSnap = stateName != null && (
                stateName.startsWith("SNAP_SENT_SOUND") ||
                    stateName.startsWith("SNAP_SENT_NO_SOUND") ||
                    stateName == "SNAP_SENDING"
                )
            val unopenedCount = maxOf(
                stats?.consecutiveUnopenedSentSnaps ?: 0,
                stats?.totalUnopenedSentSnaps ?: 0
            )
            val streakCount = stats?.streakCount ?: 0
            val feedEntryTs = extractFeedEntryObject(item)?.getObjectFieldOrNull("mLastEventUpdateTimestamp") as? Long ?: 0L
            val lastActivity = maxOf(stats?.lastUpdatedTimestamp ?: 0L, feedEntryTs)
            val isInactive = lastActivity in 1L..Long.MAX_VALUE && (nowMs - lastActivity >= INACTIVE_THRESHOLD_MS)

            val (tier, secondaryScore) = when (mode) {
                SortMode.INACTIVE_FIRST -> {
                    val t = when {
                        lastActivity > 0L -> 2
                        else -> 1
                    }
                    t to unopenedCount
                }
                SortMode.UNOPENED_STREAKS_FIRST -> {
                    when {
                        // 5-8+ unopened sent snaps (with streak/pending prioritized first)
                        unopenedCount >= 5 -> 4 to (unopenedCount + if (streakCount > 0 || isPendingSentSnap) 100 else 0)
                        // 1-4 unopened snaps or active sent pending snap
                        unopenedCount >= 1 || isPendingSentSnap -> 3 to (unopenedCount + if (streakCount > 0) 20 else 0)
                        // Inactive users (oldest interactions at top of inactive tier)
                        isInactive -> 2 to streakCount
                        else -> 1 to streakCount
                    }
                }
                SortMode.DEFAULT -> 0 to 0
            }

            feedItems.add(
                IndexedRow(
                    index = idx,
                    item = item,
                    conversationId = convId,
                    tier = tier,
                    secondaryScore = secondaryScore,
                    streakCount = streakCount,
                    activityTimestamp = lastActivity
                )
            )
        }

        feedItems.sortWith { a, b ->
            val tierCmp = b.tier.compareTo(a.tier)
            if (tierCmp != 0) return@sortWith tierCmp

            if (mode == SortMode.UNOPENED_STREAKS_FIRST && a.tier >= 3) {
                val secCmp = b.secondaryScore.compareTo(a.secondaryScore)
                if (secCmp != 0) return@sortWith secCmp
            }

            // Oldest last activity (most inactive) comes first when both have timestamps
            val aTs = if (a.activityTimestamp > 0L) a.activityTimestamp else Long.MAX_VALUE
            val bTs = if (b.activityTimestamp > 0L) b.activityTimestamp else Long.MAX_VALUE
            val tsCmp = aTs.compareTo(bTs)
            if (tsCmp != 0) return@sortWith tsCmp

            val secCmp = b.secondaryScore.compareTo(a.secondaryScore)
            if (secCmp != 0) return@sortWith secCmp

            a.index.compareTo(b.index)
        }

        val sortedList = ArrayList<Any?>(originalList.size).apply {
            addAll(nonFeedItems)
            feedItems.forEach { add(it.item) }
        }

        return runCatching { wrapperCtor.newInstance(sortedList) }.getOrDefault(rawWrapper)
    }

    private fun selectAllVisibleRows() {
        val visibleIds = synchronized(trackedRowViews) {
            trackedRowViews.entries.mapNotNull { (view, fallbackId) ->
                if (!view.isAttachedToWindow || view.visibility != View.VISIBLE || view.width <= 0 || view.height <= 0) {
                    return@mapNotNull null
                }
                (view.getTag(boundConversationTag) as? String) ?: fallbackId
            }.distinct()
        }
        if (visibleIds.isEmpty()) return

        visibleIds.forEach { convId ->
            if (!selectedConversations.containsKey(convId)) {
                val cached = convMetaCache[convId]
                selectedConversations[convId] = SelectedConversation(
                    conversationId = convId,
                    displayName = cached?.displayName ?: convId.take(8),
                    isGroup = cached?.isGroup ?: false,
                    otherUserId = cached?.otherUserId
                )
            }
        }
        refreshAllTrackedHighlights()

        context.coroutineScope.launch(Dispatchers.IO) {
            val resolved = visibleIds.associateWith { resolveConversationMeta(it, null) }
            withContext(Dispatchers.Main) {
                resolved.forEach { (convId, meta) ->
                    if (selectedConversations.containsKey(convId)) {
                        selectedConversations[convId] = SelectedConversation(
                            conversationId = convId,
                            displayName = meta.displayName,
                            isGroup = meta.isGroup,
                            otherUserId = meta.otherUserId
                        )
                    }
                }
            }
        }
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
            val currentSort = sortMode
            val processing = isProcessingAction
            val progressText = actionProgressText
            val confirmType = activeConfirmDialog

            AnimatedVisibility(
                visible = isSelectionMode,
                enter = slideInVertically { it / 2 } + fadeIn(),
                exit = slideOutVertically { it / 2 } + fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = 10.dp, vertical = 12.dp)
            ) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 520.dp),
                    shape = RoundedCornerShape(22.dp),
                    color = skin.cardOverlayColor,
                    contentColor = skin.textPrimary,
                    shadowElevation = 14.dp,
                    border = BorderStroke(1.dp, skin.glassBorder.copy(alpha = 0.75f))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        // Header Row: Count + Visible/Clear + Done
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = Color(0xFF7C4DFF).copy(alpha = 0.22f),
                                    border = BorderStroke(1.dp, Color(0xFF9E7BFF).copy(alpha = 0.6f))
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Checklist,
                                            contentDescription = null,
                                            tint = Color(0xFFB39DDB),
                                            modifier = Modifier.size(15.dp)
                                        )
                                        Text(
                                            text = "$count selected",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = skin.textPrimary
                                        )
                                    }
                                }
                                Text(
                                    text = if (processing && progressText.isNotBlank()) progressText
                                    else tr.getOrNull("native_feed_manager.shortcuts_hint")
                                        ?: "Tap rows • Shortcuts active",
                                    fontSize = 11.sp,
                                    color = skin.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            IconButton(
                                onClick = { if (!processing) exitSelectionMode() },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = tr.getOrNull("native_feed_manager.close") ?: "Done",
                                    tint = skin.textPrimary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }

                        if (processing) {
                            LinearProgressIndicator(
                                modifier = Modifier.fillMaxWidth(),
                                color = Color(0xFF9E7BFF),
                                trackColor = skin.glassBorder.copy(alpha = 0.3f)
                            )
                        }

                        // Sort Chips + Quick Select Row
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FilterChip(
                                selected = currentSort == SortMode.DEFAULT,
                                enabled = !processing,
                                onClick = { switchSortMode(SortMode.DEFAULT) },
                                label = {
                                    Text(
                                        text = tr.getOrNull("native_feed_manager.sort_default") ?: "Default",
                                        fontSize = 11.5.sp
                                    )
                                }
                            )
                            FilterChip(
                                selected = currentSort == SortMode.INACTIVE_FIRST,
                                enabled = !processing,
                                onClick = { switchSortMode(SortMode.INACTIVE_FIRST) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Default.Schedule,
                                        contentDescription = null,
                                        modifier = Modifier.size(15.dp)
                                    )
                                },
                                label = {
                                    Text(
                                        text = tr.getOrNull("native_feed_manager.sort_inactive") ?: "Inactive",
                                        fontSize = 11.5.sp
                                    )
                                }
                            )
                            FilterChip(
                                selected = currentSort == SortMode.UNOPENED_STREAKS_FIRST,
                                enabled = !processing,
                                onClick = { switchSortMode(SortMode.UNOPENED_STREAKS_FIRST) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Default.Whatshot,
                                        contentDescription = null,
                                        modifier = Modifier.size(15.dp)
                                    )
                                },
                                label = {
                                    Text(
                                        text = tr.getOrNull("native_feed_manager.sort_unopened_streaks") ?: "5-8+ Unopened",
                                        fontSize = 11.5.sp
                                    )
                                }
                            )
                            AssistChip(
                                enabled = !processing,
                                onClick = { selectAllVisibleRows() },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Default.DoneAll,
                                        contentDescription = null,
                                        modifier = Modifier.size(15.dp)
                                    )
                                },
                                label = {
                                    Text(
                                        text = tr.getOrNull("native_feed_manager.select_visible") ?: "Visible",
                                        fontSize = 11.5.sp
                                    )
                                }
                            )
                            if (count > 0) {
                                AssistChip(
                                    enabled = !processing,
                                    onClick = { clearAllSelections() },
                                    label = {
                                        Text(
                                            text = tr.getOrNull("native_feed_manager.clear_selection") ?: "Clear",
                                            fontSize = 11.5.sp
                                        )
                                    }
                                )
                            }
                        }

                        // Primary Action Buttons: Clear Messages & Remove Friends
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 44.dp),
                                enabled = !processing && count > 0,
                                onClick = { activeConfirmDialog = ConfirmActionType.CLEAR_MESSAGES },
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = skin.glassSurface,
                                    contentColor = skin.textPrimary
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
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            Button(
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 44.dp),
                                enabled = !processing && count > 0,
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
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color(0xFFB71C1C).copy(alpha = 0.85f),
                                    contentColor = Color.White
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
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            if (confirmType != null) {
                AlertDialog(
                    onDismissRequest = { activeConfirmDialog = null },
                    containerColor = skin.cardOverlayColor,
                    titleContentColor = skin.textPrimary,
                    textContentColor = skin.textSecondary,
                    title = {
                        Text(
                            text = when (confirmType) {
                                ConfirmActionType.CLEAR_MESSAGES ->
                                    tr.getOrNull("native_feed_manager.confirm_clear_title") ?: "Clear Messages"
                                ConfirmActionType.REMOVE_FRIENDS ->
                                    tr.getOrNull("native_feed_manager.confirm_remove_title") ?: "Remove Friends"
                            },
                            fontWeight = FontWeight.Bold
                        )
                    },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                text = when (confirmType) {
                                    ConfirmActionType.CLEAR_MESSAGES ->
                                        "Clear your messages in $count selected chat(s)?"
                                    ConfirmActionType.REMOVE_FRIENDS ->
                                        "Remove $dmSelectedCount selected friend(s)?" +
                                            if (groupSelectedCount > 0) " ($groupSelectedCount group(s) will be skipped)" else ""
                                }
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = tr.getOrNull("native_feed_manager.also_clear_from_feed")
                                        ?: "Also clear from feed",
                                    fontSize = 13.sp,
                                    color = skin.textPrimary
                                )
                                Checkbox(
                                    checked = alsoClearFromFeed,
                                    onCheckedChange = { alsoClearFromFeed = it }
                                )
                            }
                        }
                    },
                    confirmButton = {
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
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (confirmType == ConfirmActionType.REMOVE_FRIENDS) {
                                    Color(0xFFD32F2F)
                                } else {
                                    Color(0xFF7C4DFF)
                                },
                                contentColor = Color.White
                            )
                        ) {
                            Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Confirm")
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { activeConfirmDialog = null }) {
                            Text("Cancel", color = skin.textPrimary)
                        }
                    }
                )
            }
        }

        overlayComposable = composable
        context.inAppOverlay.addCustomComposable(composable)
    }
}
