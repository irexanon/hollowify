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
import androidx.compose.material.icons.filled.Info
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
import java.util.concurrent.CopyOnWriteArrayList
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
        val subjectRef: WeakReference<Any>,
        val onNextMethod: Method,
    )

    private data class FeedObserverEntry(
        val observerRef: WeakReference<Any>,
        val onNextMethod: Method,
        val lock: Any = Any(),
        @Volatile var isFeedListStream: Boolean = false,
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
    private var sectionMapperViewModelClass: Class<*>? = null

    @Volatile
    private var sectionMapperListWrapperClass: Class<*>? = null

    @Volatile
    private var sectionMapperListWrapperField: String? = null

    @Volatile
    private var sectionMapperListWrapperCtor: Constructor<*>? = null

    private val adapterSubjects = CopyOnWriteArrayList<AdapterSubjectBinding>()

    @Volatile
    private var feedRecyclerViewRef: WeakReference<ViewGroup>? = null

    @Volatile
    private var lastRawFeedWrapper: Any? = null

    @Volatile
    private var lastRawFeedItems: List<Any?>? = null

    @Volatile
    private var lastSortMatchCount: Int = 0

    private val isRebuildingSortedWrapper = ThreadLocal.withInitial { false }

    private val activeFeedObservers = CopyOnWriteArrayList<FeedObserverEntry>()
    private val activeFeedSections = CopyOnWriteArrayList<WeakReference<Any>>()
    private var visibleRowsTick by mutableIntStateOf(0)

    @Volatile
    private var localFriendRelationshipChangerRef: WeakReference<Any>? = null

    @Volatile
    private var overlayComposable: CustomComposable? = null

    private val tr get() = context.translation

    override fun init() {
        // Attach FriendsFeedSection & LTa wrapper hooks immediately in init() BEFORE Snapchat constructs the Feed!
        installFeedSectionSortingHooks()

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

            // 2. Track bound rows, paint selection highlight, and capture RecyclerView Adapter BehaviorSubjects
            context.event.subscribe(BindViewEvent::class) { event ->
                val conversationId = event.getFeedConversationId() ?: return@subscribe
                val view = event.view

                captureInteractionStateFromViewModel(conversationId, event.prevModel)
                view.setTag(boundConversationTag, conversationId)
                synchronized(trackedRowViews) {
                    trackedRowViews[view] = conversationId
                }

                if (feedRecyclerViewRef?.get() == null || adapterSubjects.isEmpty()) {
                    tryCaptureRecyclerAdapter(view)
                }

                val selected = isSelectionMode && selectedConversations.containsKey(conversationId)
                updateViewHighlight(view, selected)
                if (isSelectionMode) {
                    visibleRowsTick++
                }
            }
        }
    }

    private fun installFeedSectionSortingHooks() {
        context.mappings.useMapper(FriendsFeedSectionMapper::class) {
            if (classReference.get() == null || feedObservableMethod.get() == null || listWrapperClass.getAsClass() == null) {
                runCatching { context.mappings.refresh() }.onFailure {
                    context.log.error("Failed to refresh mappings for NativeFeedManager section", it)
                }
                classLoader = context.androidContext.classLoader
            }

            sectionMapperViewModelClass = viewModelClass.getAsClass()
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

            // Layer A: Hook LTa(List) constructor BEFORE so EVERY feed list created by Snapchat
            // (initial load, Shortcut click, live snap arrival) records pristine native order and sorts if active!
            sectionMapperListWrapperClass?.let { wrapperCls ->
                runCatching {
                    wrapperCls.hookConstructor(HookStage.BEFORE) { param ->
                        if (isRebuildingSortedWrapper.get() == true) return@hookConstructor
                        if (param.args().size != 1) return@hookConstructor
                        val incomingList = param.argNullable<Any>(0) as? List<*> ?: return@hookConstructor
                        if (!looksLikeFeedItemList(incomingList)) return@hookConstructor

                        // Always capture the raw unsorted list from Snapchat
                        lastRawFeedItems = ArrayList(incomingList)
                        if (sortMode != SortMode.DEFAULT && incomingList.size > 1) {
                            param.setArg(0, sortFeedItemList(incomingList))
                        }
                    }
                    context.log.info("NativeFeedManager: hooked feed list wrapper ctor ${wrapperCls.name}")
                }.onFailure {
                    context.log.warn("NativeFeedManager: failed to hook wrapper ctor: ${it.message}")
                }
            }

            // Layer B: Hook ALL zero-arg () -> Observable methods on FriendsFeedSection so we never miss
            // the live feed Observable even if the section exposes multiple Observable getters!
            val sectionClass = classReference.get() ?: return@useMapper
            val classLoader = context.androidContext.classLoader
            val obsClass = runCatching {
                classLoader.loadClass("io.reactivex.rxjava3.core.Observable")
            }.getOrNull() ?: return@useMapper
            val obsMapClass = runCatching {
                classLoader.loadClass("io.reactivex.rxjava3.internal.operators.observable.ObservableMap")
            }.getOrNull() ?: return@useMapper
            val obsSourceClass = runCatching {
                classLoader.loadClass("io.reactivex.rxjava3.core.ObservableSource")
            }.getOrNull() ?: return@useMapper
            val rxObserverClass = runCatching {
                classLoader.loadClass("io.reactivex.rxjava3.core.Observer")
            }.getOrNull() ?: return@useMapper
            val rxFunctionClass = runCatching {
                classLoader.loadClass("io.reactivex.rxjava3.functions.Function")
            }.getOrNull() ?: return@useMapper
            val obsMapCtor = runCatching {
                obsMapClass.getConstructor(obsSourceClass, rxFunctionClass)
            }.getOrNull() ?: return@useMapper
            val subscribeMethod = obsSourceClass.declaredMethods.firstOrNull {
                it.parameterCount == 1
            } ?: return@useMapper
            val observerOnNextMethod = rxObserverClass.methods.firstOrNull {
                it.name == "onNext" && it.parameterCount == 1
            } ?: return@useMapper

            val candidateMethodNames = LinkedHashSet<String>()
            feedObservableMethod.get()?.toString()?.takeIf { it.isNotBlank() }?.let { candidateMethodNames.add(it) }
            (sectionClass.declaredMethods.toList() + sectionClass.methods.toList()).forEach { m ->
                if (!ReflectModifier.isStatic(m.modifiers) &&
                    m.parameterCount == 0 &&
                    obsClass.isAssignableFrom(m.returnType)
                ) {
                    candidateMethodNames.add(m.name)
                }
            }

            candidateMethodNames.forEach { methodName ->
                runCatching {
                    sectionClass.hook(methodName, HookStage.AFTER) { param ->
                        val sectionObj = param.nullableThisObject<Any>()
                        if (sectionObj != null) {
                            activeFeedSections.removeIf { it.get() == null }
                            if (activeFeedSections.none { it.get() === sectionObj }) {
                                activeFeedSections.add(WeakReference(sectionObj))
                            }
                        }
                        val originalObservable = param.getResult() ?: return@hook
                        if (!obsSourceClass.isInstance(originalObservable)) return@hook

                        val sourceProxy = Proxy.newProxyInstance(
                            classLoader,
                            arrayOf(obsSourceClass)
                        ) { _, method, args ->
                            if (method.name == subscribeMethod.name && args?.size == 1 && args[0] != null) {
                                val downstreamObserver = args[0]
                                val entry = FeedObserverEntry(
                                    observerRef = WeakReference(downstreamObserver),
                                    onNextMethod = observerOnNextMethod
                                )
                                activeFeedObservers.removeIf { it.observerRef.get() == null }
                                activeFeedObservers.add(entry)

                                val forwardingObserver = Proxy.newProxyInstance(
                                    classLoader,
                                    arrayOf(rxObserverClass)
                                ) { _, obsMethod, obsArgs ->
                                    when (obsMethod.name) {
                                        "onNext" -> {
                                            val raw = obsArgs?.getOrNull(0)
                                            if (raw != null && isFeedWrapper(raw)) {
                                                entry.isFeedListStream = true
                                                lastRawFeedWrapper = raw
                                            }
                                            synchronized(entry.lock) {
                                                obsMethod.invoke(downstreamObserver, *(obsArgs ?: emptyArray()))
                                            }
                                        }
                                        "onComplete", "onError" -> {
                                            activeFeedObservers.remove(entry)
                                            synchronized(entry.lock) {
                                                obsMethod.invoke(downstreamObserver, *(obsArgs ?: emptyArray()))
                                            }
                                        }
                                        else -> obsMethod.invoke(downstreamObserver, *(obsArgs ?: emptyArray()))
                                    }
                                }
                                subscribeMethod.invoke(originalObservable, forwardingObserver)
                            } else {
                                method.invoke(originalObservable, *(args ?: emptyArray()))
                            }
                        }

                        val proxyFunction = Proxy.newProxyInstance(
                            classLoader,
                            arrayOf(rxFunctionClass)
                        ) { _, method, args ->
                            if (method.name == "apply") {
                                val rawWrapper = args?.getOrNull(0)
                                if (rawWrapper != null && isFeedWrapper(rawWrapper)) {
                                    lastRawFeedWrapper = rawWrapper
                                    applySortToWrapper(rawWrapper)
                                } else {
                                    rawWrapper
                                }
                            } else {
                                null
                            }
                        }

                        runCatching {
                            param.setResult(obsMapCtor.newInstance(sourceProxy, proxyFunction))
                        }.onFailure {
                            context.log.error("Failed to wrap FriendsFeedSection.$methodName observable", it)
                        }
                    }
                }.onFailure {
                    context.log.warn("NativeFeedManager could not hook FriendsFeedSection.$methodName: ${it.message}")
                }
            }
            context.log.info("NativeFeedManager: hooked ${sectionClass.name} methods=$candidateMethodNames")
        }
    }

    fun enterSelectionMode() {
        val activity = context.mainActivity ?: return
        activity.runOnUiThread {
            isSelectionMode = true
            alsoClearFromFeed = false
            activeConfirmDialog = null
            // Proactively discover the visible Friends Feed RecyclerView & its rows BEFORE any user scroll!
            findFeedRecyclerView()?.let { rv ->
                syncVisibleRowsFromRecyclerView(rv)
            }
            attachOverlayIfNeeded()
            refreshAllTrackedHighlights()
            visibleRowsTick++
        }
        context.coroutineScope.launch(Dispatchers.IO) {
            precomputeSortStats()
            if (sortMode != SortMode.DEFAULT) {
                triggerFeedRefresh(scrollToTop = true)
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
        val changed = sortMode != newMode
        sortMode = newMode
        context.coroutineScope.launch(Dispatchers.IO) {
            if (newMode != SortMode.DEFAULT) {
                precomputeSortStats()
            }
            val emitted = triggerFeedRefresh(scrollToTop = true)
            if (changed || emitted) {
                val toastMsg = when (newMode) {
                    SortMode.DEFAULT -> "Default chat order restored"
                    SortMode.INACTIVE_FIRST -> {
                        val n = lastSortMatchCount
                        if (n > 0) "Sorted: Inactive chats on top ($n)" else "Sorted: Oldest chats on top"
                    }
                    SortMode.UNOPENED_STREAKS_FIRST -> {
                        val n = lastSortMatchCount
                        if (n > 0) "Sorted: 5-8+ Unopened streaks on top ($n)" else "Sorted: Unopened snaps on top"
                    }
                }
                context.inAppOverlay.showStatusToast(Icons.Default.Info, toastMsg, durationMs = 1800)
            }
        }
    }

    private fun precomputeSortStats() {
        runCatching {
            sortStatsMap = context.database.getFeedSortStatsBatch(limit = 3000)
        }.onFailure {
            context.log.error("Failed to precompute feed sort stats", it)
        }
    }

    private fun looksLikeFeedItemList(list: List<*>): Boolean {
        if (list.isEmpty()) return false
        val vmClass = sectionMapperViewModelClass
        var checked = 0
        for (item in list) {
            if (item == null) continue
            if (vmClass != null && vmClass.isInstance(item)) return true
            if (extractConversationIdFromViewModel(item) != null) return true
            checked++
            if (checked >= 4) break
        }
        return false
    }

    private fun extractListFromWrapper(wrapper: Any?): List<Any?>? {
        if (wrapper == null) return null
        if (wrapper is List<*>) return wrapper
        val wrapperCls = sectionMapperListWrapperClass
        val fieldName = sectionMapperListWrapperField
        if (wrapperCls != null && fieldName != null && wrapperCls.isInstance(wrapper)) {
            @Suppress("UNCHECKED_CAST")
            val direct = wrapper.getObjectFieldOrNull(fieldName) as? List<Any?>
            if (direct != null) return direct
        }
        if (wrapper is Iterable<*>) {
            val out = ArrayList<Any?>()
            var count = 0
            for (el in wrapper) {
                out.add(el)
                if (++count >= 3000) break
            }
            if (out.isNotEmpty()) return out
        }
        return null
    }

    private fun isFeedWrapper(obj: Any?): Boolean {
        val list = extractListFromWrapper(obj) ?: return false
        return looksLikeFeedItemList(list)
    }

    private fun buildWrapperWithoutHook(items: List<Any?>): Any? {
        val ctor = sectionMapperListWrapperCtor ?: return null
        isRebuildingSortedWrapper.set(true)
        return try {
            runCatching { ctor.newInstance(ArrayList(items)) }.getOrNull()
        } finally {
            isRebuildingSortedWrapper.set(false)
        }
    }

    private fun extractRxSubjectValue(subject: Any): Any? {
        // 1. Try AtomicReference field directly (works even when BehaviorSubject.getValue() is R8-obfuscated)
        var cls: Class<*>? = subject.javaClass
        while (cls != null && cls != Any::class.java) {
            for (f in cls.declaredFields) {
                if (java.util.concurrent.atomic.AtomicReference::class.java.isAssignableFrom(f.type)) {
                    runCatching {
                        f.isAccessible = true
                        val ref = f.get(subject) as? java.util.concurrent.atomic.AtomicReference<*>
                        val value = ref?.get()
                        if (value != null && !value.javaClass.name.contains("NotificationLite")) {
                            return value
                        }
                    }
                }
            }
            cls = cls.superclass
        }
        // 2. Try zero-arg Object getters (getValue / U0)
        for (name in listOf("getValue", "U0")) {
            val m = runCatching { subject.javaClass.getMethod(name) }.getOrNull() ?: continue
            if (m.parameterCount == 0) {
                val v = runCatching { m.invoke(subject) }.getOrNull()
                if (v != null) return v
            }
        }
        return null
    }

    private fun collectFeedSubjectsFromObject(root: Any, maxDepth: Int = 4): List<AdapterSubjectBinding> {
        val visited = java.util.IdentityHashMap<Any, Boolean>()
        val found = mutableListOf<AdapterSubjectBinding>()
        var visitedCount = 0

        fun scan(obj: Any?, depth: Int) {
            if (obj == null || depth > maxDepth || visitedCount > 1500) return
            if (visited.put(obj, true) != null) return
            visitedCount++
            val clsName = obj.javaClass.name
            if (clsName.startsWith("android.") || clsName.startsWith("androidx.") ||
                clsName.startsWith("java.") || clsName.startsWith("kotlin.")
            ) return

            if (clsName.contains("BehaviorSubject") || clsName.contains("Subject")) {
                val onNext = obj.javaClass.methods.firstOrNull { it.name == "onNext" && it.parameterCount == 1 }
                val currentVal = extractRxSubjectValue(obj)
                if (onNext != null && currentVal != null && isFeedWrapper(currentVal)) {
                    if (lastRawFeedItems == null) {
                        extractListFromWrapper(currentVal)?.let { lastRawFeedItems = ArrayList(it) }
                    }
                    if (lastRawFeedWrapper == null) {
                        lastRawFeedWrapper = currentVal
                    }
                    found.add(AdapterSubjectBinding(WeakReference(obj), onNext))
                }
                return
            }

            if (obj is Iterable<*> && depth > 0) {
                var idx = 0
                for (child in obj) {
                    if (++idx > 32) break
                    if (child != null && depth < maxDepth) scan(child, depth + 1)
                }
                return
            }

            var c: Class<*>? = obj.javaClass
            while (c != null && c != Any::class.java) {
                if (c.name.startsWith("android.") || c.name.startsWith("androidx.") || c.name.startsWith("java.")) break
                for (f in c.declaredFields) {
                    if (ReflectModifier.isStatic(f.modifiers)) continue
                    val ft = f.type
                    if (ft.isPrimitive || ft == String::class.java) continue
                    runCatching {
                        f.isAccessible = true
                        val child = f.get(obj)
                        if (child != null && child !is View) {
                            val cn = child.javaClass.name
                            if (cn.contains("Subject") || depth < maxDepth) {
                                scan(child, depth + 1)
                            }
                        }
                    }
                }
                c = c.superclass
            }
        }

        scan(root, 0)
        return found
    }

    private fun collectFeedSubjectsFromAdapter(adapter: Any) {
        val found = collectFeedSubjectsFromObject(adapter, maxDepth = 4)
        if (found.isNotEmpty()) {
            adapterSubjects.clear()
            adapterSubjects.addAll(found)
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
            if (adapterSubjects.isEmpty()) {
                val getAdapter = bestRv.javaClass.methods.firstOrNull { it.name == "getAdapter" && it.parameterCount == 0 }
                runCatching { getAdapter?.invoke(bestRv) }.getOrNull()?.let { collectFeedSubjectsFromAdapter(it) }
            }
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
            captureInteractionStateFromViewModel(convId, vm)
            child.setTag(boundConversationTag, convId)
            synchronized(trackedRowViews) {
                trackedRowViews[child] = convId
            }
            if (isSelectionMode) {
                updateViewHighlight(child, selectedConversations.containsKey(convId))
            }
        }
    }

    private fun tryCaptureRecyclerAdapter(rowView: View) {
        var current: Any? = rowView.parent
        repeat(8) {
            if (current == null) return@repeat
            val clsName = current!!::class.java.name
            if (clsName.contains("RecyclerView") && current is ViewGroup) {
                feedRecyclerViewRef = WeakReference(current as ViewGroup)
                val getAdapterMethod = current!!::class.java.methods.firstOrNull {
                    it.name == "getAdapter" && it.parameterCount == 0
                } ?: return
                val adapter = runCatching { getAdapterMethod.invoke(current) }.getOrNull() ?: return
                collectFeedSubjectsFromAdapter(adapter)
                return
            }
            current = (current as? View)?.parent
        }
    }

    private fun nudgeAndScrollFeedRecyclerView(scrollToTop: Boolean, forceMicroNudge: Boolean) {
        val rv = findFeedRecyclerView() ?: return
        val scrollToPosMethod = rv::class.java.methods.firstOrNull {
            it.name == "scrollToPosition" &&
                it.parameterCount == 1 &&
                it.parameterTypes[0] == Int::class.javaPrimitiveType
        }
        val scrollByMethod = rv::class.java.methods.firstOrNull {
            it.name == "scrollBy" &&
                it.parameterCount == 2 &&
                it.parameterTypes[0] == Int::class.javaPrimitiveType &&
                it.parameterTypes[1] == Int::class.javaPrimitiveType
        }

        // Zero-net micro-nudge wakes scroll-reactive FriendsFeedSection when no stream observer fired yet
        if (forceMicroNudge && scrollByMethod != null) {
            rv.post {
                runCatching {
                    scrollByMethod.invoke(rv, 0, 2)
                    scrollByMethod.invoke(rv, 0, -2)
                }
            }
        }

        // Re-sync layout and snap to top after DiffUtil commits on main thread (no manual scroll required!)
        for (delayMs in longArrayOf(60L, 190L)) {
            rv.postDelayed({
                runCatching {
                    if (scrollToTop) {
                        scrollToPosMethod?.invoke(rv, 0)
                    }
                    rv.requestLayout()
                    rv.invalidate()
                    syncVisibleRowsFromRecyclerView(rv)
                    refreshAllTrackedHighlights()
                    visibleRowsTick++
                }
            }, delayMs)
        }
    }

    private fun triggerFeedRefresh(scrollToTop: Boolean = false): Boolean {
        val mainActivity = context.mainActivity
        activeFeedObservers.removeIf { it.observerRef.get() == null }
        val streamObservers = activeFeedObservers.filter { it.isFeedListStream }

        // Ensure RecyclerView + adapter subjects are discovered even before the user ever scrolls!
        val discoveredRv = if (mainActivity != null) {
            var rvRef: ViewGroup? = feedRecyclerViewRef?.get()
            if (rvRef == null || !rvRef.isAttachedToWindow) {
                val latch = java.util.concurrent.CountDownLatch(1)
                mainActivity.runOnUiThread {
                    rvRef = findFeedRecyclerView()
                    latch.countDown()
                }
                runCatching { latch.await(250L, java.util.concurrent.TimeUnit.MILLISECONDS) }
            }
            rvRef
        } else {
            feedRecyclerViewRef?.get()
        }

        if (streamObservers.isEmpty() && adapterSubjects.isEmpty()) {
            discoveredRv?.let { rv ->
                val getAdapter = rv.javaClass.methods.firstOrNull { it.name == "getAdapter" && it.parameterCount == 0 }
                val adapter = runCatching { getAdapter?.invoke(rv) }.getOrNull()
                if (adapter != null) collectFeedSubjectsFromAdapter(adapter)
            }
            if (adapterSubjects.isEmpty()) {
                activeFeedSections.removeIf { it.get() == null }
                for (ref in activeFeedSections) {
                    val sec = ref.get() ?: continue
                    val found = collectFeedSubjectsFromObject(sec, maxDepth = 3)
                    if (found.isNotEmpty()) {
                        adapterSubjects.addAll(found)
                        break
                    }
                }
            }
        }

        val rawBaseWrapper = lastRawFeedWrapper ?: lastRawFeedItems?.let { buildWrapperWithoutHook(it) }
        var emitted = false
        var usedPath = "none"

        // Path 1: Re-emit into live FriendsFeedSection ObservableMap observers (identical pipeline to clicking a Shortcut!)
        if (rawBaseWrapper != null && streamObservers.isNotEmpty() && mainActivity != null) {
            mainActivity.runOnUiThread {
                for (entry in streamObservers) {
                    val observer = entry.observerRef.get() ?: continue
                    runCatching {
                        synchronized(entry.lock) {
                            entry.onNextMethod.invoke(observer, rawBaseWrapper)
                        }
                    }.onFailure {
                        context.log.warn("NativeFeedManager upstream re-emit error: ${it.message}")
                    }
                }
            }
            emitted = true
            usedPath = "observable_map(${streamObservers.size})"
        }

        // Path 2: Direct BehaviorSubject emission into the captured Feed RecyclerView Adapter or Section
        if (!emitted && mainActivity != null) {
            adapterSubjects.removeIf { it.subjectRef.get() == null }
            val targetWrapper = buildTargetWrapperForCurrentMode(rawBaseWrapper)
            if (targetWrapper != null && adapterSubjects.isNotEmpty()) {
                mainActivity.runOnUiThread {
                    for (binding in adapterSubjects) {
                        val subject = binding.subjectRef.get() ?: continue
                        runCatching {
                            binding.onNextMethod.invoke(subject, targetWrapper)
                        }.onFailure {
                            context.log.warn("NativeFeedManager adapter subject re-emit error: ${it.message}")
                        }
                    }
                }
                emitted = true
                usedPath = "adapter_subject(${adapterSubjects.size})"
            }
        }

        context.log.info(
            "NativeFeedManager: refresh sort=$sortMode rawItems=${lastRawFeedItems?.size ?: 0} " +
                "matches=$lastSortMatchCount streamObs=${streamObservers.size} subjects=${adapterSubjects.size} path=$usedPath"
        )

        if (mainActivity != null) {
            mainActivity.runOnUiThread {
                nudgeAndScrollFeedRecyclerView(
                    scrollToTop = scrollToTop,
                    forceMicroNudge = !emitted
                )
            }
        }
        return emitted
    }

    private fun buildTargetWrapperForCurrentMode(fallbackWrapper: Any?): Any? {
        val rawItems = lastRawFeedItems ?: extractListFromWrapper(fallbackWrapper) ?: return fallbackWrapper
        if (sortMode == SortMode.DEFAULT) {
            lastSortMatchCount = 0
            return buildWrapperWithoutHook(rawItems) ?: fallbackWrapper
        }
        val sorted = sortFeedItemList(rawItems)
        return buildWrapperWithoutHook(sorted) ?: fallbackWrapper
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
        val rowRef = WeakReference(view)
        view.addForegroundDrawable(SELECTION_DRAWABLE_TAG, object : Drawable() {
            private val rowTintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = 0x247C4DFF
            }
            private val leftBarPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = 0xFF9E7BFF.toInt()
            }
            private val bitmojiShadePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = 0xB81B0F36.toInt()
            }
            private val bitmojiRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 2.6f * density
                color = 0xFFB388FF.toInt()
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

                // 1. Subtle full-row selection wash + crisp start-edge accent bar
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

                // 2. Prominent dark-purple shade + glowing ring + bold checkmark directly over the Bitmoji avatar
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

    private fun applySortToWrapper(rawWrapper: Any?): Any? {
        if (rawWrapper == null) return null
        val sourceList = lastRawFeedItems ?: extractListFromWrapper(rawWrapper) ?: return rawWrapper
        if (sortMode == SortMode.DEFAULT) {
            lastSortMatchCount = 0
            return buildWrapperWithoutHook(sourceList) ?: rawWrapper
        }
        if (sourceList.size <= 1) return rawWrapper
        val sortedList = sortFeedItemList(sourceList)
        return buildWrapperWithoutHook(sortedList) ?: rawWrapper
    }

    private fun sortFeedItemList(originalList: List<Any?>): List<Any?> {
        if (originalList.size <= 1 || sortMode == SortMode.DEFAULT) return ArrayList(originalList)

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
                        unopenedCount >= 5 -> 4 to (unopenedCount + if (streakCount > 0 || isPendingSentSnap) 100 else 0)
                        unopenedCount >= 1 || isPendingSentSnap -> 3 to (unopenedCount + if (streakCount > 0) 20 else 0)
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

        lastSortMatchCount = when (mode) {
            SortMode.INACTIVE_FIRST -> feedItems.count {
                it.activityTimestamp > 0L && (nowMs - it.activityTimestamp >= INACTIVE_THRESHOLD_MS)
            }
            SortMode.UNOPENED_STREAKS_FIRST -> feedItems.count { it.tier >= 4 }
            SortMode.DEFAULT -> 0
        }

        feedItems.sortWith { a, b ->
            val tierCmp = b.tier.compareTo(a.tier)
            if (tierCmp != 0) return@sortWith tierCmp

            if (mode == SortMode.UNOPENED_STREAKS_FIRST && a.tier >= 3) {
                val secCmp = b.secondaryScore.compareTo(a.secondaryScore)
                if (secCmp != 0) return@sortWith secCmp
            }

            val aTs = if (a.activityTimestamp > 0L) a.activityTimestamp else Long.MAX_VALUE
            val bTs = if (b.activityTimestamp > 0L) b.activityTimestamp else Long.MAX_VALUE
            val tsCmp = aTs.compareTo(bTs)
            if (tsCmp != 0) return@sortWith tsCmp

            val secCmp = b.secondaryScore.compareTo(a.secondaryScore)
            if (secCmp != 0) return@sortWith secCmp

            a.index.compareTo(b.index)
        }

        return ArrayList<Any?>(originalList.size).apply {
            addAll(nonFeedItems)
            feedItems.forEach { add(it.item) }
        }
    }

    private fun getCurrentlyVisibleConversationIds(): List<String> {
        findFeedRecyclerView()?.let { syncVisibleRowsFromRecyclerView(it) }
        return synchronized(trackedRowViews) {
            trackedRowViews.entries.mapNotNull { (view, fallbackId) ->
                if (!view.isAttachedToWindow || view.visibility != View.VISIBLE || view.width <= 0 || view.height <= 0) {
                    return@mapNotNull null
                }
                (view.getTag(boundConversationTag) as? String) ?: fallbackId
            }.distinct()
        }
    }

    private fun areAllVisibleRowsSelected(): Boolean {
        val visibleIds = synchronized(trackedRowViews) {
            trackedRowViews.entries.mapNotNull { (view, fallbackId) ->
                if (!view.isAttachedToWindow || view.visibility != View.VISIBLE || view.width <= 0 || view.height <= 0) {
                    return@mapNotNull null
                }
                (view.getTag(boundConversationTag) as? String) ?: fallbackId
            }.distinct()
        }
        return visibleIds.isNotEmpty() && visibleIds.all { selectedConversations.containsKey(it) }
    }

    private fun toggleSelectAllVisibleRows() {
        val visibleIds = getCurrentlyVisibleConversationIds()
        if (visibleIds.isEmpty()) return

        val allAlreadySelected = visibleIds.all { selectedConversations.containsKey(it) }
        if (allAlreadySelected) {
            // Second tap -> unselect all visible rows (and clear highlights immediately)
            visibleIds.forEach { convId ->
                selectedConversations.remove(convId)
            }
            refreshAllTrackedHighlights()
            visibleRowsTick++
            return
        }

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
        visibleRowsTick++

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
                            val allVisibleSelected = remember(count, visibleRowsTick) {
                                areAllVisibleRowsSelected()
                            }
                            FilterChip(
                                selected = allVisibleSelected,
                                enabled = !processing,
                                onClick = { toggleSelectAllVisibleRows() },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Default.DoneAll,
                                        contentDescription = null,
                                        modifier = Modifier.size(15.dp)
                                    )
                                },
                                label = {
                                    Text(
                                        text = if (allVisibleSelected) {
                                            tr.getOrNull("native_feed_manager.unselect_visible") ?: "Unselect All"
                                        } else {
                                            tr.getOrNull("native_feed_manager.select_visible") ?: "Select All"
                                        },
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
