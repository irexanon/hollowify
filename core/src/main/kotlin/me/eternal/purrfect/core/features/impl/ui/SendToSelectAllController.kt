package me.eternal.purrfect.core.features.impl.ui

import android.content.Context
import android.content.res.Resources
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.ConcatAdapter
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.eternal.purrfect.common.data.FriendLinkType
import me.eternal.purrfect.core.ModContext
import me.eternal.purrfect.core.util.hook.HookStage
import me.eternal.purrfect.core.util.hook.Hooker
import java.lang.ref.Reference
import java.lang.ref.WeakReference
import java.lang.reflect.Constructor
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.lang.reflect.ParameterizedType
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference

/**
 * 100% Native Send To Select All engine verified against Snapchat 13.80.0.51 DEX bytecode.
 *
 * Uses Snapchat's own internal Send To architecture (resolved dynamically from unobfuscated
 * anchors so no obfuscated class names are hardcoded):
 *  - `com.snap.messaging.sendto.internal.SendToFragment`
 *  - `SendToPresenter` (identified via unobfuscated `onSelectionEvent(SendToSelectionEvent)`)
 *  - `SendToSelectionManager` (batch select/deselect + `isSelected(key): Boolean` + `BehaviorSubject`)
 *  - `SendToBaseViewModel` -> `SendToSelectionKey` -> `SendToTargetIdentifier(type, id)`
 *    where `type.name` is strictly `"FRIEND"` or `"MISCHIEF"` (Group Chat).
 *
 * Collects ALL loaded friend & group recipients in strict top-to-bottom UI order
 * (linear Adapter scan + orderedSectionDataSource/BehaviorSubject walk + visible ViewHolder
 * inspection + BindViewEvent cache) and dispatches a single native selection/deselection
 * event with ZERO artificial limits or toasts.
 */
internal class SendToSelectAllController(
    private val context: ModContext
) {
    data class ToggleResult(
        val toggledCount: Int,
        val totalEligible: Int,
        val selectedCount: Int,
        val allSelected: Boolean,
        val foundRecyclerView: Boolean,
        val usedNativeEvent: Boolean
    )

    private data class EligibleRecipient(
        val dedupKey: String,
        val selectionKey: Any,
        val targetType: String,
        val targetId: String,
        val displayName: String
    )

    private data class CachedRecipientMeta(
        val dedupKey: String,
        val targetType: String,
        val targetId: String,
        val displayName: String
    )

    private data class SelectionKeySchema(
        val keyClass: Class<*>,
        val template: Any,
        val targetIdField: Field,
        val templateTargetIdObj: Any,
        val templateTargetIdStr: String,
        val templateDisplayNameStr: String,
        val displayInfoField: Field?,
        val templateDisplayInfoObj: Any?,
        val displayInfoStringFields: List<Field>,
        val allFields: List<Field>,
        val stringFields: List<Field>,
        val hashCodeFields: List<Field>
    )

    companion object {
        private val ALLOWED_TARGET_TYPES = setOf("FRIEND")

        private val SYSTEM_BLACKLIST_IDS = setOf(
            "b42f1f70-5a8b-4c53-8c25-34e7ec9e6781", // My AI
            "84ee8839-3911-492d-8b94-72dd80f3713a", // Team Snapchat
            "myai",
            "teamsnapchat"
        )

        private val SYSTEM_BLACKLIST_NAMES = setOf(
            "my ai",
            "team snapchat"
        )

        private const val MAX_ADAPTER_ITEMS = 5000
        private const val MAX_WALK_DEPTH = 8
        private const val MAX_VISITED_OBJECTS = 6000
        private const val CACHE_PREF_NAME = "hollowify_sendto_cache"
        private const val PREF_SNAP_VERSION = "snap_version_code"
        private const val PREF_FRIEND_KEY_CLS = "friend_key_cls"
        private const val PREF_GROUP_KEY_CLS = "group_key_cls"
        private const val PREF_TARGET_ID_CLS = "target_id_cls"
        private const val PREF_TARGET_ENUM_CLS = "target_enum_cls"
        private const val PREF_RECIPIENTS = "observed_recipients_v1"
        private const val DB_REFRESH_INTERVAL_MS = 15_000L
    }

    @Volatile
    private var activeFragmentRef: WeakReference<Any>? = null

    @Volatile
    private var activePresenterRef: WeakReference<Any>? = null

    @Volatile
    private var activeSelectionManagerRef: WeakReference<Any>? = null

    @Volatile
    private var verifiedRecyclerViewRef: WeakReference<RecyclerView>? = null

    @Volatile
    private var activeRecyclerViewRef: WeakReference<RecyclerView>? = null

    @Volatile
    private var onSelectionEventMethod: Method? = null

    @Volatile
    private var selectionEventClass: Class<*>? = null

    @Volatile
    private var selectionEventPrimaryCtor: Constructor<*>? = null

    @Volatile
    private var selectionEventSyntheticCtor: Constructor<*>? = null

    @Volatile
    private var isSelectedMethod: Method? = null

    @Volatile
    private var batchSelect3Method: Method? = null

    @Volatile
    private var batchSelect2Method: Method? = null

    @Volatile
    private var singleSelect2Method: Method? = null

    @Volatile
    private var selectionMapField: Field? = null

    @Volatile
    private var cachedSelectionKeyClass: Class<*>? = null

    @Volatile
    private var sendToBaseViewModelClass: Class<*>? = null

    @Volatile
    private var presenterLimitFields: List<Field> = emptyList()

    @Volatile
    private var friendSelectionKeyClass: Class<*>? = null

    @Volatile
    private var friendKeyTemplate: Any? = null

    @Volatile
    private var groupSelectionKeyClass: Class<*>? = null

    @Volatile
    private var groupKeyTemplate: Any? = null

    @Volatile
    private var cachedTargetIdentifierClass: Class<*>? = null

    @Volatile
    private var cachedTargetTypeEnumClass: Class<*>? = null

    @Volatile
    private var cachedTargetIdCtor: Constructor<*>? = null

    @Volatile
    private var cachedTargetIdCtorEnumFirst = true

    @Volatile
    private var cachedTargetIdEnumField: Field? = null

    @Volatile
    private var cachedTargetIdStrField: Field? = null

    @Volatile
    private var dbFriendsSnapshot: List<CachedRecipientMeta> = emptyList()

    @Volatile
    private var dbGroupsSnapshot: List<CachedRecipientMeta> = emptyList()

    @Volatile
    private var mutualFriendIdsSnapshot: Set<String> = emptySet()

    @Volatile
    private var hasLoadedMutualFriendsFromDb = false

    @Volatile
    private var lastDbWarmMs = 0L

    @Volatile
    private var prefsLoaded = false

    @Volatile
    private var lastPersistScheduleMs = 0L

    private val dbLock = Any()

    private val sessionRecipients = LinkedHashMap<String, EligibleRecipient>()
    private val selectedByUs = LinkedHashMap<String, Any>()
    private val observedRecipientHistory = ConcurrentHashMap<String, CachedRecipientMeta>()
    private val keySchemaCache = ConcurrentHashMap<Class<*>, SelectionKeySchema>()
    private val classFieldsCache = ConcurrentHashMap<Class<*>, List<Field>>()
    private val knownModelClasses = ConcurrentHashMap<Class<*>, Boolean>()
    private val nonModelClassCache = ConcurrentHashMap<Class<*>, Boolean>()
    private val hookedPresenterClasses = ConcurrentHashMap<Class<*>, Boolean>()

    private val unsafeInstance: Any? by lazy {
        runCatching {
            val unsafeClass = Class.forName("sun.misc.Unsafe")
            val f = unsafeClass.getDeclaredField("theUnsafe")
            f.isAccessible = true
            f.get(null)
        }.getOrNull()
    }

    private val unsafeAllocateMethod by lazy {
        runCatching {
            Class.forName("sun.misc.Unsafe").getMethod("allocateInstance", Class::class.java)
        }.getOrNull()
    }

    fun resetSession() {
        synchronized(sessionRecipients) { sessionRecipients.clear() }
        synchronized(selectedByUs) { selectedByUs.clear() }
        verifiedRecyclerViewRef = null
        activeRecyclerViewRef = null
    }

    /**
     * Installs dynamic hooks on `SendToPresenter` (`LqFg` in 13.80.0.51):
     *  1. `onSelectionEvent(LnGg)` BEFORE -> clears `LqFg.v0: Long?` so Snapchat never
     *     aborts selection with the client-side max-recipient toast (`R.string.0x7f1335c6`).
     *  2. `s(SendToFragment)` AFTER -> attaches `SendToFragment`, `SendToPresenter`,
     *     `SendToSelectionManager`, and `RecyclerView` as soon as `SendTo:init` completes
     *     (since `SendToFragment.Q0` and `p1.adapter` are null during `onViewCreated` `K1`).
     */
    fun installPresenterHooks(presenterClass: Class<*>, sendToFragmentClass: Class<*>) {
        if (hookedPresenterClasses.putIfAbsent(presenterClass, true) != null) return

        val selEventMethod = findOnSelectionEventMethod(presenterClass)
        if (selEventMethod != null) {
            onSelectionEventMethod = selEventMethod
            cacheSelectionEventConstructors(selEventMethod.parameterTypes[0])
            presenterLimitFields = getAllInstanceFields(presenterClass).filter {
                it.type == java.lang.Long::class.java
            }
            runCatching {
                Hooker.hook(selEventMethod, HookStage.BEFORE) { param ->
                    val presenter = param.nullableThisObject<Any>() ?: return@hook
                    clearRecipientLimitFields(presenter)
                }
                context.log.info(
                    "SendToSelectAllController: hooked ${presenterClass.name}.${selEventMethod.name} " +
                        "BEFORE to bypass client recipient limit (limitFields=${presenterLimitFields.size})"
                )
            }.onFailure {
                context.log.warn("SendToSelectAllController: failed hooking ${presenterClass.name}.onSelectionEvent: ${it.message}")
            }
        }

        val initMethod = presenterClass.declaredMethods.firstOrNull { m ->
            !Modifier.isStatic(m.modifiers) &&
                m.parameterTypes.size == 1 &&
                m.parameterTypes[0] == sendToFragmentClass
        }
        if (initMethod != null) {
            runCatching {
                Hooker.hook(initMethod, HookStage.AFTER) { param ->
                    val presenter = param.nullableThisObject<Any>() ?: return@hook
                    val fragment = param.argNullable<Any>(0) ?: return@hook
                    clearRecipientLimitFields(presenter)
                    attachSendToFragment(fragment, presenter)
                }
                context.log.info("SendToSelectAllController: hooked ${presenterClass.name}.${initMethod.name}(SendToFragment) AFTER")
            }.onFailure {
                context.log.warn("SendToSelectAllController: failed hooking ${presenterClass.name}.${initMethod.name}: ${it.message}")
            }
        }
    }

    private fun clearRecipientLimitFields(presenter: Any) {
        val fields = presenterLimitFields.ifEmpty {
            getAllInstanceFields(presenter.javaClass).filter { it.type == java.lang.Long::class.java }
        }
        for (f in fields) {
            runCatching {
                if (f.get(presenter) != null) {
                    f.set(presenter, null)
                }
            }
        }
    }

    fun attachSendToFragment(fragment: Any, knownPresenter: Any? = null) {
        val prev = activeFragmentRef?.get()
        if (prev !== fragment) {
            resetSession()
        }
        activeFragmentRef = WeakReference(fragment)
        if (knownPresenter != null) {
            activePresenterRef = WeakReference(knownPresenter)
            clearRecipientLimitFields(knownPresenter)
            installPresenterHooks(knownPresenter.javaClass, fragment.javaClass)
        }
        resolveFragmentHandles(fragment)
    }

    /**
     * Called from BindViewEvent so every bound SendToBaseViewModel is recorded in exact
     * bind order AND its ancestor RecyclerView is locked in as the verified Send To list.
     */
    fun observeBoundRow(view: View, model: Any?) {
        if (model == null) return
        val recipient = extractEligibleRecipient(model) ?: return
        synchronized(sessionRecipients) {
            sessionRecipients[recipient.dedupKey] = recipient
        }

        var p = view.parent
        while (p != null) {
            if (p is RecyclerView) {
                verifiedRecyclerViewRef = WeakReference(p)
                activeRecyclerViewRef = WeakReference(p)
                break
            }
            p = p.parent
        }
    }

    fun getCurrentSelectedCount(): Int {
        val manager = resolveManager()
        val mapCount = getSelectionMapSize(manager)
        if (mapCount != null) return mapCount
        return synchronized(selectedByUs) { selectedByUs.size }
    }

    /**
     * Deterministic Select All / Deselect All with ZERO artificial limits:
     *  - `select = true`: collects all loaded FRIEND + MISCHIEF recipients in top-to-bottom
     *    order and dispatches native `SendToSelectionEvent(..., isSelectAll = true)`.
     *  - `select = false`: deselects every key currently in SendToSelectionManager, every key
     *    we selected, and every eligible key.
     */
    fun setSelectAll(anchorView: View?, select: Boolean): ToggleResult {
        activeFragmentRef?.get()?.let { resolveFragmentHandles(it) }

        val rv = findSendToRecyclerView(anchorView)
        if (rv != null && (activePresenterRef?.get() == null || activeSelectionManagerRef?.get() == null)) {
            rv.adapter?.let { discoverHandlesFromObject(it) }
        }
        val presenter = activePresenterRef?.get()
        val manager = resolveManager()
        val eligible = collectAllEligibleRecipients(rv)

        if (!select) {
            return performDeselectAll(rv, presenter, manager, eligible)
        }

        if (eligible.isEmpty()) {
            context.log.warn(
                "SendToSelectAllController: 0 eligible FRIEND/MISCHIEF recipients found " +
                    "(rv=${rv != null}, adapterCount=${rv?.adapter?.itemCount ?: -1})"
            )
            return ToggleResult(
                toggledCount = 0,
                totalEligible = 0,
                selectedCount = getSelectionMapSize(manager) ?: synchronized(selectedByUs) { selectedByUs.size },
                allSelected = false,
                foundRecyclerView = rv != null,
                usedNativeEvent = false
            )
        }

        val unselectedItems = ArrayList<EligibleRecipient>(eligible.size)
        val alreadySelectedItems = ArrayList<EligibleRecipient>(eligible.size)
        for (item in eligible) {
            val isSel = if (manager != null) {
                isKeySelected(manager, item.selectionKey)
            } else {
                synchronized(selectedByUs) { selectedByUs.containsKey(item.dedupKey) }
            }
            if (isSel) {
                alreadySelectedItems.add(item)
            } else {
                unselectedItems.add(item)
            }
        }

        synchronized(selectedByUs) {
            for (item in alreadySelectedItems) {
                selectedByUs[item.dedupKey] = item.selectionKey
            }
        }

        var dispatched = alreadySelectedItems.isNotEmpty()
        if (unselectedItems.isNotEmpty()) {
            val keysToSelect = unselectedItems.map { it.selectionKey }
            val beforeCount = getSelectionMapSize(manager)

            if (presenter != null) {
                dispatched = dispatchViaPresenter(presenter, keysToSelect, selected = true, isSelectAllFlag = true)
            }
            val afterPresenterCount = getSelectionMapSize(manager)
            val presenterAdded = if (beforeCount != null && afterPresenterCount != null) {
                afterPresenterCount > beforeCount
            } else {
                dispatched
            }

            if (manager != null) {
                val missingKeys = if (!presenterAdded) {
                    keysToSelect
                } else if (afterPresenterCount != null && beforeCount != null && afterPresenterCount < beforeCount + keysToSelect.size) {
                    keysToSelect.filter { !isKeySelected(manager, it) }
                } else {
                    emptyList()
                }
                if (missingKeys.isNotEmpty() && dispatchViaSelectionManager(manager, missingKeys, selected = true)) {
                    dispatched = true
                }
            }

            if (dispatched) {
                synchronized(selectedByUs) {
                    for (item in unselectedItems) {
                        if (manager == null || isKeySelected(manager, item.selectionKey)) {
                            selectedByUs[item.dedupKey] = item.selectionKey
                        }
                    }
                    // If manager isSelected didn't match, still track all dispatched keys so Deselect All can untick them
                    if (selectedByUs.isEmpty()) {
                        for (item in unselectedItems) {
                            selectedByUs[item.dedupKey] = item.selectionKey
                        }
                    }
                }
            }
        }

        val liveSelectedCount = getSelectionMapSize(manager)?.takeIf { it > 0 }
            ?: synchronized(selectedByUs) { selectedByUs.size }
                .coerceAtLeast(if (dispatched) eligible.size else alreadySelectedItems.size)

        if (dispatched && rv != null) {
            forceRefreshSendToRecyclerView(rv)
        }

        context.log.info(
            "SendToSelectAllController: SELECT dispatched=$dispatched requested=${unselectedItems.size} " +
                "eligible=${eligible.size} liveSelected=$liveSelectedCount " +
                "adapterCount=${rv?.adapter?.itemCount ?: -1} managerFound=${manager != null}"
        )

        return ToggleResult(
            toggledCount = if (dispatched) unselectedItems.size else 0,
            totalEligible = eligible.size,
            selectedCount = liveSelectedCount,
            allSelected = liveSelectedCount > 0,
            foundRecyclerView = rv != null,
            usedNativeEvent = dispatched
        )
    }

    private fun performDeselectAll(
        rv: RecyclerView?,
        presenter: Any?,
        manager: Any?,
        eligible: List<EligibleRecipient>
    ): ToggleResult {
        val keysMap = LinkedHashMap<String, Any>()

        // 1. Every key currently tracked in SendToSelectionManager's internal Map
        if (manager != null) {
            for (k in extractCurrentlySelectedKeysFromManager(manager)) {
                val id = extractDedupKeyFromSelectionKey(k) ?: System.identityHashCode(k).toString()
                keysMap.putIfAbsent(id, k)
            }
        }

        // 2. Every key we previously selected
        synchronized(selectedByUs) {
            for ((dedupKey, selKey) in selectedByUs) {
                keysMap.putIfAbsent(dedupKey, selKey)
            }
        }

        // 3. Every eligible key currently selected (or all eligible if manager unavailable)
        for (item in eligible) {
            if (manager == null || isKeySelected(manager, item.selectionKey)) {
                keysMap.putIfAbsent(item.dedupKey, item.selectionKey)
            }
        }

        val keysToDeselect = keysMap.values.toList()
        if (keysToDeselect.isEmpty()) {
            synchronized(selectedByUs) { selectedByUs.clear() }
            return ToggleResult(
                toggledCount = 0,
                totalEligible = eligible.size,
                selectedCount = 0,
                allSelected = false,
                foundRecyclerView = rv != null,
                usedNativeEvent = true
            )
        }

        var dispatched = false

        // Attempt 1: Native SendToPresenter.onSelectionEvent(selected = false, isSelectAll = false)
        if (presenter != null) {
            if (dispatchViaPresenter(presenter, keysToDeselect, selected = false, isSelectAllFlag = false)) {
                dispatched = true
            }
        }

        var remaining = getSelectionMapSize(manager)

        // Attempt 2: Try isSelectAll = true with selected = false if still selected
        if (presenter != null && (!dispatched || (remaining != null && remaining > 0))) {
            if (dispatchViaPresenter(presenter, keysToDeselect, selected = false, isSelectAllFlag = true)) {
                dispatched = true
            }
            remaining = getSelectionMapSize(manager)
        }

        // Attempt 3: Direct SendToSelectionManager batch deselect (updates Map + emits BehaviorSubject)
        if (manager != null && (!dispatched || (remaining != null && remaining > 0))) {
            if (dispatchViaSelectionManager(manager, keysToDeselect, selected = false)) {
                dispatched = true
            }
            remaining = getSelectionMapSize(manager)
        }

        // Attempt 4: Per-item presenter deselection fallback if batch was ignored
        if (presenter != null && remaining != null && remaining > 0) {
            for (k in keysToDeselect) {
                dispatchViaPresenter(presenter, listOf(k), selected = false, isSelectAllFlag = false)
            }
            remaining = getSelectionMapSize(manager)
        }

        synchronized(selectedByUs) { selectedByUs.clear() }
        val finalCount = remaining ?: 0

        if (dispatched && rv != null) {
            forceRefreshSendToRecyclerView(rv)
        }

        context.log.info(
            "SendToSelectAllController: DESELECT dispatched=$dispatched requested=${keysToDeselect.size} " +
                "remaining=$finalCount managerFound=${manager != null}"
        )

        return ToggleResult(
            toggledCount = keysToDeselect.size,
            totalEligible = eligible.size,
            selectedCount = finalCount,
            allSelected = false,
            foundRecyclerView = rv != null,
            usedNativeEvent = dispatched
        )
    }

    private fun forceRefreshSendToRecyclerView(rv: RecyclerView) {
        fun refreshNow(allowMicroNudge: Boolean) {
            if (!rv.isAttachedToWindow) return
            if (rv.isComputingLayout) {
                rv.post { refreshNow(allowMicroNudge) }
                return
            }
            val adapter = rv.adapter
            if (adapter != null) {
                val count = runCatching { adapter.itemCount }.getOrDefault(0)
                if (count > 0) {
                    runCatching { adapter.notifyItemRangeChanged(0, count) }
                }
            }
            runCatching { rv.invalidateItemDecorations() }
            runCatching { rv.requestLayout() }
            runCatching { rv.invalidate() }
            if (allowMicroNudge && rv.childCount > 0) {
                runCatching {
                    when {
                        rv.canScrollVertically(1) -> {
                            rv.scrollBy(0, 1)
                            rv.scrollBy(0, -1)
                        }
                        rv.canScrollVertically(-1) -> {
                            rv.scrollBy(0, -1)
                            rv.scrollBy(0, 1)
                        }
                    }
                }
            }
        }
        rv.post { refreshNow(allowMicroNudge = true) }
        rv.postDelayed({ refreshNow(allowMicroNudge = false) }, 80L)
    }

    private fun discoverHandlesFromObject(root: Any, maxDepth: Int = 2) {
        val visited = HashSet<Int>()
        val queue = ArrayDeque<Pair<Any, Int>>()
        queue.add(root to 0)
        while (queue.isNotEmpty() && visited.size < 400) {
            val (cur, depth) = queue.removeFirst()
            if (!visited.add(System.identityHashCode(cur))) continue

            if (activePresenterRef?.get() == null) {
                val selEventMethod = findOnSelectionEventMethod(cur.javaClass)
                if (selEventMethod != null) {
                    activePresenterRef = WeakReference(cur)
                    onSelectionEventMethod = selEventMethod
                    cacheSelectionEventConstructors(selEventMethod.parameterTypes[0])
                    clearRecipientLimitFields(cur)
                    activeFragmentRef?.get()?.let { frag ->
                        installPresenterHooks(cur.javaClass, frag.javaClass)
                    }
                }
            }
            if (activeSelectionManagerRef?.get() == null) {
                inspectSelectionManagerCandidate(cur)
            }
            if (activePresenterRef?.get() != null && activeSelectionManagerRef?.get() != null) return

            if (depth >= maxDepth) continue
            for (field in getAllInstanceFields(cur.javaClass)) {
                val value = runCatching { field.get(cur) }.getOrNull() ?: continue
                if (value is View || isSkippableStdClass(value.javaClass.name)) continue
                queue.add(value to (depth + 1))
            }
        }
    }

    // =========================================================================
    // NATIVE DISCOVERY FROM SendToFragment (ZERO HARDCODED OBFUSCATED NAMES)
    // =========================================================================

    private fun resolveManager(): Any? {
        return activeSelectionManagerRef?.get()
            ?: activePresenterRef?.get()?.let { findSelectionManagerOnPresenter(it) }
            ?: activeFragmentRef?.get()?.let { findSelectionManagerInObject(it, depth = 0, visited = HashSet()) }
    }

    private fun resolveFragmentHandles(fragment: Any) {
        var bestRv: RecyclerView? = verifiedRecyclerViewRef?.get()?.takeIf { it.isAttachedToWindow && it.adapter != null }
        var bestRvScore = bestRv?.let { scoreRecyclerView(it) } ?: -1
        var foundPresenter: Any? = activePresenterRef?.get()

        for (field in getAllInstanceFields(fragment.javaClass)) {
            val value = runCatching { field.get(fragment) }.getOrNull() ?: continue
            if (value is RecyclerView) {
                val score = scoreRecyclerView(value)
                if (score > bestRvScore) {
                    bestRvScore = score
                    bestRv = value
                }
            }
            if (foundPresenter == null) {
                val selEventMethod = findOnSelectionEventMethod(value.javaClass)
                if (selEventMethod != null) {
                    foundPresenter = value
                    activePresenterRef = WeakReference(value)
                    onSelectionEventMethod = selEventMethod
                    cacheSelectionEventConstructors(selEventMethod.parameterTypes[0])
                    clearRecipientLimitFields(value)
                    installPresenterHooks(value.javaClass, fragment.javaClass)
                }
            }
        }

        if (bestRv != null) {
            activeRecyclerViewRef = WeakReference(bestRv)
        }

        if (foundPresenter != null) {
            clearRecipientLimitFields(foundPresenter)
            if (activeSelectionManagerRef?.get() == null) {
                findSelectionManagerOnPresenter(foundPresenter)
            }
        }
        if (activeSelectionManagerRef?.get() == null) {
            findSelectionManagerInObject(fragment, depth = 0, visited = HashSet())
        }
    }

    private fun scoreRecyclerView(rv: RecyclerView): Int {
        val adapter = rv.adapter ?: return -1
        val isVertical = rv.layoutManager?.canScrollVertically() == true
        val count = runCatching { adapter.itemCount }.getOrDefault(0)
        return (if (isVertical) 100000 else 0) + (if (rv.visibility == View.VISIBLE) 10000 else 0) + count
    }

    private fun findOnSelectionEventMethod(clazz: Class<*>): Method? {
        return clazz.methods.firstOrNull { m ->
            m.name == "onSelectionEvent" &&
                !Modifier.isStatic(m.modifiers) &&
                m.parameterTypes.size == 1 &&
                !m.parameterTypes[0].isPrimitive
        }
    }

    private fun cacheSelectionEventConstructors(eventClass: Class<*>) {
        if (selectionEventClass == eventClass &&
            (selectionEventPrimaryCtor != null || selectionEventSyntheticCtor != null)
        ) {
            return
        }
        selectionEventClass = eventClass

        for (f in getAllInstanceFields(eventClass)) {
            if (List::class.java.isAssignableFrom(f.type)) {
                val arg = (f.genericType as? ParameterizedType)?.actualTypeArguments?.firstOrNull() as? Class<*>
                if (arg != null && !isSkippableStdClass(arg.name)) {
                    // Canonical SendToSelectionKey base class (LvDg) supersedes narrower leaf subclasses (Lbkk/Lhuc)
                    cachedSelectionKeyClass = arg
                    break
                }
            }
        }

        for (ctor in eventClass.declaredConstructors) {
            val p = ctor.parameterTypes
            if (p.size == 7 &&
                List::class.java.isAssignableFrom(p[0]) &&
                p[1] == Boolean::class.javaPrimitiveType &&
                p[2] == Int::class.javaPrimitiveType &&
                p[5] == Boolean::class.javaPrimitiveType
            ) {
                ctor.isAccessible = true
                selectionEventPrimaryCtor = ctor
            }
            if (p.size == 4 &&
                p[0] == Int::class.javaPrimitiveType &&
                p[1] == Int::class.javaPrimitiveType &&
                List::class.java.isAssignableFrom(p[2]) &&
                p[3] == Boolean::class.javaPrimitiveType
            ) {
                ctor.isAccessible = true
                selectionEventSyntheticCtor = ctor
            }
        }
    }

    private fun findSelectionManagerOnPresenter(presenter: Any): Any? {
        return findSelectionManagerInObject(presenter, depth = 0, visited = HashSet())
    }

    private fun findSelectionManagerInObject(root: Any, depth: Int, visited: MutableSet<Int>): Any? {
        if (depth > 2) return null
        if (!visited.add(System.identityHashCode(root))) return null

        for (field in getAllInstanceFields(root.javaClass)) {
            val candidate = runCatching { field.get(root) }.getOrNull() ?: continue
            val cls = candidate.javaClass
            val name = cls.name
            if (isSkippableStdClass(name) || candidate is View) continue

            if (inspectSelectionManagerCandidate(candidate)) {
                return candidate
            }

            if (depth < 1) {
                val nested = findSelectionManagerInObject(candidate, depth + 1, visited)
                if (nested != null) return nested
            }
        }
        return null
    }

    private fun inspectSelectionManagerCandidate(candidate: Any): Boolean {
        val cls = candidate.javaClass
        val fields = getAllInstanceFields(cls)

        val mapField = fields.firstOrNull { f ->
            Map::class.java.isAssignableFrom(f.type) ||
                runCatching { f.get(candidate) is Map<*, *> }.getOrDefault(false)
        } ?: return false

        val hasSubject = fields.any { f ->
            val tn = f.type.name
            if (tn.contains("Subject") || tn.contains("BehaviorSubject") || tn.contains("PublishSubject")) {
                true
            } else {
                val rv = runCatching { f.get(candidate) }.getOrNull()
                rv != null && rv.javaClass.name.contains("Subject")
            }
        }
        if (!hasSubject) return false

        val allMethods = (cls.declaredMethods.toList() + cls.methods.toList()).distinctBy {
            "${it.name}:${it.parameterTypes.joinToString(",") { p -> p.name }}"
        }

        val b3 = allMethods.firstOrNull { m ->
            !Modifier.isStatic(m.modifiers) &&
                m.returnType == Void.TYPE &&
                m.parameterTypes.size == 3 &&
                Collection::class.java.isAssignableFrom(m.parameterTypes[0]) &&
                m.parameterTypes[1] == Boolean::class.javaPrimitiveType
        }
        val b2 = allMethods.firstOrNull { m ->
            !Modifier.isStatic(m.modifiers) &&
                m.returnType == Void.TYPE &&
                m.parameterTypes.size == 2 &&
                Collection::class.java.isAssignableFrom(m.parameterTypes[0]) &&
                m.parameterTypes[1] == Boolean::class.javaPrimitiveType
        }
        val single2 = allMethods.firstOrNull { m ->
            !Modifier.isStatic(m.modifiers) &&
                m.returnType == Void.TYPE &&
                m.parameterTypes.size == 2 &&
                !m.parameterTypes[0].isPrimitive &&
                !Collection::class.java.isAssignableFrom(m.parameterTypes[0]) &&
                m.parameterTypes[1] == Boolean::class.javaPrimitiveType
        }
        if (b3 == null && b2 == null && single2 == null) return false

        val checkMethod = allMethods.firstOrNull { m ->
            !Modifier.isStatic(m.modifiers) &&
                m.returnType == Boolean::class.javaPrimitiveType &&
                m.parameterTypes.size == 1 &&
                !m.parameterTypes[0].isPrimitive &&
                m.name != "equals"
        }

        if (checkMethod != null && !isSkippableStdClass(checkMethod.parameterTypes[0].name)) {
            val baseKeyClass = checkMethod.parameterTypes[0]
            val existing = cachedSelectionKeyClass
            if (existing == null || baseKeyClass.isAssignableFrom(existing)) {
                cachedSelectionKeyClass = baseKeyClass
            }
        }

        activeSelectionManagerRef = WeakReference(candidate)
        selectionMapField = mapField
        batchSelect3Method = b3?.apply { isAccessible = true }
        batchSelect2Method = b2?.apply { isAccessible = true }
        singleSelect2Method = single2?.apply { isAccessible = true }
        isSelectedMethod = checkMethod?.apply { isAccessible = true }
        context.log.info("SendToSelectAllController: bound SendToSelectionManager ${cls.name}")
        return true
    }

    private fun getSelectionMap(manager: Any?): Map<*, *>? {
        if (manager == null) return null
        return selectionMapField?.let { runCatching { it.get(manager) as? Map<*, *> }.getOrNull() }
    }

    private fun getSelectionMapSize(manager: Any?): Int? {
        return getSelectionMap(manager)?.size
    }

    private fun extractCurrentlySelectedKeysFromManager(manager: Any): List<Any> {
        val map = getSelectionMap(manager) ?: return emptyList()
        val found = ArrayList<Any>(map.size)
        val keyCls = cachedSelectionKeyClass
        for ((k, v) in map) {
            when {
                k != null && isSelectionKeyObject(k, keyCls) -> found.add(k)
                v != null && isSelectionKeyObject(v, keyCls) -> found.add(v)
                v != null -> extractSelectionKeyFromModel(v)?.let { found.add(it) }
            }
        }
        return found
    }

    private fun isSelectionKeyObject(obj: Any, knownKeyClass: Class<*>?): Boolean {
        if (knownKeyClass != null && knownKeyClass.isInstance(obj)) return true
        return findTargetIdentifierObject(obj) != null && hasStringField(obj)
    }

    private fun isKeySelected(manager: Any, selectionKey: Any): Boolean {
        val m = isSelectedMethod
        if (m != null && m.parameterTypes[0].isInstance(selectionKey)) {
            val res = runCatching { m.invoke(manager, selectionKey) as? Boolean }.getOrNull()
            if (res != null) return res
        }
        val map = getSelectionMap(manager) ?: return false
        if (map.containsKey(selectionKey)) return true
        val targetIdObj = findTargetIdentifierObject(selectionKey) ?: return false
        return map.containsKey(targetIdObj)
    }

    private fun dispatchViaPresenter(
        presenter: Any,
        keys: List<Any>,
        selected: Boolean,
        isSelectAllFlag: Boolean
    ): Boolean {
        val method = onSelectionEventMethod ?: findOnSelectionEventMethod(presenter.javaClass)?.also {
            onSelectionEventMethod = it
            cacheSelectionEventConstructors(it.parameterTypes[0])
        } ?: return false

        val event = buildSelectionEvent(keys, selected, isSelectAllFlag) ?: return false
        clearRecipientLimitFields(presenter)
        return runCatching {
            method.isAccessible = true
            method.invoke(presenter, event)
            true
        }.onFailure {
            context.log.warn("SendToSelectAllController: presenter.onSelectionEvent failed: ${it.message}")
        }.getOrDefault(false)
    }

    private fun buildSelectionEvent(keys: List<Any>, selected: Boolean, isSelectAllFlag: Boolean): Any? {
        val listArg = ArrayList(keys)
        selectionEventPrimaryCtor?.let { ctor ->
            runCatching {
                // (sendToItems, selected, sectionId, variableAutoScrollOffset, replyAutoScrollEnabled, isSelectAll, recentSectionAutoScrollEnabled)
                return ctor.newInstance(listArg, selected, 0, null, null, isSelectAllFlag, null)
            }
        }
        selectionEventSyntheticCtor?.let { ctor ->
            runCatching {
                // mask 88 (0x58) sets isSelectAll = true, mask 120 (0x78) sets isSelectAll = false
                val mask = if (isSelectAllFlag) 88 else 120
                return ctor.newInstance(0, mask, listArg, selected)
            }
        }
        return null
    }

    private fun dispatchViaSelectionManager(
        manager: Any,
        keys: List<Any>,
        selected: Boolean
    ): Boolean {
        val listArg = ArrayList(keys)
        batchSelect3Method?.let { m ->
            val thirdArg: Any? = if (m.parameterTypes[2].isPrimitive) 0 else null
            val ok = runCatching {
                m.invoke(manager, listArg, selected, thirdArg)
                true
            }.getOrDefault(false)
            if (ok) return true
        }
        batchSelect2Method?.let { m ->
            val ok = runCatching {
                m.invoke(manager, listArg, selected)
                true
            }.getOrDefault(false)
            if (ok) return true
        }
        singleSelect2Method?.let { m ->
            var anyOk = false
            for (k in listArg) {
                if (m.parameterTypes[0].isInstance(k)) {
                    if (runCatching { m.invoke(manager, k, selected); true }.getOrDefault(false)) {
                        anyOk = true
                    }
                }
            }
            if (anyOk) return true
        }
        return false
    }

    // =========================================================================
    // RECIPIENT COLLECTION (LINEAR ADAPTER + SECTION WALK + VISIBLE VIEWHOLDERS)
    // =========================================================================

    private fun collectAllEligibleRecipients(rv: RecyclerView?): List<EligibleRecipient> {
        ensureDbSnapshotLoaded(forceRefresh = true)
        val result = LinkedHashMap<String, EligibleRecipient>()

        val consumer: (Any) -> Unit = { model ->
            val recipient = extractEligibleRecipient(model)
            if (recipient != null) {
                result.putIfAbsent(recipient.dedupKey, recipient)
            }
        }

        // Source 1: Visible RecyclerView child ViewHolders in top-to-bottom screen order
        if (rv != null) {
            extractFromVisibleViewHolders(rv, consumer)
        }

        // Source 2: Linear 0..itemCount-1 scan of the Send To RecyclerView.Adapter
        val adapter = rv?.adapter
        val visited = HashSet<Int>()
        if (adapter != null) {
            extractLinearModelsFromAdapter(adapter, consumer)
            // Source 3a: Always walk Adapter's SectionDataSource / BehaviorSubject / List backing stores
            // additively (with putIfAbsent) so multi-section adapters never miss off-screen friends
            walkObjectForModels(adapter, depth = 0, maxDepth = MAX_WALK_DEPTH, visited = visited, consumer = consumer)
        }

        // Source 3b: Walk SendToPresenter section sources / subjects (e.g. LqFg.N / LqFg.D0)
        // to capture pre-loaded recipients not yet bound into RecyclerView child views
        activePresenterRef?.get()?.let { presenter ->
            walkObjectForModels(presenter, depth = 0, maxDepth = 7, visited = visited, consumer = consumer)
        }

        // Source 3c: Walk SendToFragment non-View fields for any detached section stores
        activeFragmentRef?.get()?.let { fragment ->
            walkObjectForModels(fragment, depth = 0, maxDepth = 5, visited = visited, consumer = consumer)
        }

        // Source 4: Live BindViewEvent cache for the current Send To session
        synchronized(sessionRecipients) {
            for ((dedupKey, recipient) in sessionRecipients) {
                if (!isMutualFriendAllowed(recipient.targetType, recipient.targetId)) continue
                result.putIfAbsent(dedupKey, recipient)
            }
        }

        // Source 5: Local cache + Snapchat database (FriendWithUsername mutual friends only)
        // Synthesizes genuine Lbkk SendToSelectionKey instances for off-screen friends
        // so tapping Select All selects every mutual friend immediately without scrolling.
        appendDatabaseAndCachedRecipients(result)

        return result.values.toList()
    }

    /**
     * Inspects currently attached child views/ViewHolders on the Send To RecyclerView in
     * top-to-bottom visual order so visible rows are ALWAYS found even if BindViewEvent
     * hasn't fired or the Adapter uses a non-indexed SectionDataSource.
     */
    private fun extractFromVisibleViewHolders(rv: RecyclerView, consumer: (Any) -> Unit) {
        val count = rv.childCount
        if (count <= 0) return

        val children = ArrayList<View>(count)
        for (i in 0 until count) {
            rv.getChildAt(i)?.let { children.add(it) }
        }
        children.sortBy { it.top }

        for (child in children) {
            val vh = runCatching { rv.getChildViewHolder(child) }.getOrNull() ?: continue
            val visited = HashSet<Int>()
            walkObjectForModels(vh, depth = 0, maxDepth = 3, visited = visited, consumer = consumer)
        }
    }

    private fun extractLinearModelsFromAdapter(adapter: RecyclerView.Adapter<*>, consumer: (Any) -> Unit): Int {
        if (adapter is ConcatAdapter) {
            var total = 0
            for (sub in adapter.adapters) {
                total += extractLinearModelsFromAdapter(sub, consumer)
            }
            return total
        }

        val itemCount = runCatching { adapter.itemCount }.getOrDefault(0).coerceAtMost(MAX_ADAPTER_ITEMS)
        if (itemCount <= 0) return 0

        for (indexedMethod in findIndexedModelGetters(adapter.javaClass)) {
            var hits = 0
            for (i in 0 until itemCount) {
                val item = runCatching { indexedMethod.invoke(adapter, i) }.getOrNull() ?: continue
                if (isCandidateRecipientModel(item)) {
                    consumer(item)
                    hits++
                }
            }
            if (hits > 0) return hits
        }
        return 0
    }

    private fun findIndexedModelGetters(clazz: Class<*>): List<Method> {
        val skipNames = setOf(
            "getItemViewType",
            "getItemId",
            "getStateRestorationPolicy",
            "notifyItemChanged",
            "notifyItemInserted",
            "notifyItemRemoved",
            "findViewHolderForAdapterPosition",
            "findViewHolderForLayoutPosition"
        )
        val methods = mutableListOf<Method>()
        val seen = HashSet<String>()

        fun consider(m: Method) {
            if (Modifier.isStatic(m.modifiers)) return
            if (m.name in skipNames) return
            if (m.parameterTypes.size != 1 || m.parameterTypes[0] != Int::class.javaPrimitiveType) return
            if (m.returnType == Void.TYPE || m.returnType.isPrimitive) return
            if (m.returnType == String::class.java || View::class.java.isAssignableFrom(m.returnType)) return
            if (seen.add("${m.name}:${m.returnType.name}")) {
                runCatching { m.isAccessible = true }
                methods.add(m)
            }
        }

        var cur: Class<*>? = clazz
        while (cur != null && cur != RecyclerView.Adapter::class.java && cur != Any::class.java) {
            for (m in cur.declaredMethods) consider(m)
            cur = cur.superclass
        }
        for (m in clazz.methods) {
            if (m.declaringClass != RecyclerView.Adapter::class.java && m.declaringClass != Any::class.java) {
                consider(m)
            }
        }
        return methods
    }

    private fun walkObjectForModels(
        obj: Any?,
        depth: Int,
        maxDepth: Int,
        visited: MutableSet<Int>,
        consumer: (Any) -> Unit
    ) {
        if (obj == null || depth > maxDepth || visited.size >= MAX_VISITED_OBJECTS) return
        val id = System.identityHashCode(obj)
        if (!visited.add(id)) return

        if (depth > 0 && (isCandidateRecipientModel(obj) || isStandaloneSelectionKey(obj))) {
            consumer(obj)
            return
        }

        if (obj is ConcatAdapter) {
            for (subAdapter in obj.adapters) {
                walkObjectForModels(subAdapter, depth + 1, maxDepth, visited, consumer)
            }
            return
        }

        when (obj) {
            is Collection<*> -> {
                var idx = 0
                for (elem in obj) {
                    if (idx++ >= MAX_ADAPTER_ITEMS) break
                    if (elem == null) continue
                    if (isCandidateRecipientModel(elem)) {
                        consumer(elem)
                    } else if (depth < maxDepth && !isSkippableStdClass(elem.javaClass.name)) {
                        walkObjectForModels(elem, depth + 1, maxDepth, visited, consumer)
                    }
                }
                return
            }
            is Array<*> -> {
                val limit = minOf(obj.size, MAX_ADAPTER_ITEMS)
                for (i in 0 until limit) {
                    val elem = obj[i] ?: continue
                    if (isCandidateRecipientModel(elem)) {
                        consumer(elem)
                    } else if (depth < maxDepth && !isSkippableStdClass(elem.javaClass.name)) {
                        walkObjectForModels(elem, depth + 1, maxDepth, visited, consumer)
                    }
                }
                return
            }
            is Map<*, *> -> {
                var idx = 0
                for ((_, v) in obj) {
                    if (idx++ >= MAX_ADAPTER_ITEMS) break
                    if (v == null) continue
                    if (isCandidateRecipientModel(v)) {
                        consumer(v)
                    } else if (depth < maxDepth && !isSkippableStdClass(v.javaClass.name)) {
                        walkObjectForModels(v, depth + 1, maxDepth, visited, consumer)
                    }
                }
                return
            }
            is AtomicReference<*> -> {
                walkObjectForModels(obj.get(), depth + 1, maxDepth, visited, consumer)
                return
            }
            is Reference<*> -> {
                walkObjectForModels(obj.get(), depth + 1, maxDepth, visited, consumer)
                return
            }
            is Lazy<*> -> {
                if (obj.isInitialized()) {
                    walkObjectForModels(obj.value, depth + 1, maxDepth, visited, consumer)
                }
                return
            }
        }

        val clsName = obj.javaClass.name

        if (clsName.startsWith("io.reactivex")) {
            if (clsName.contains("Subject") || clsName.contains("Processor")) {
                val latest = extractRxSubjectValue(obj)
                if (latest != null) {
                    walkObjectForModels(latest, depth + 1, maxDepth, visited, consumer)
                }
            }
            return
        }

        if (isSkippableObject(obj)) return

        // Indexed SectionDataSource (e.g. Snapchat's LH5 / InterfaceC4597Hfi)
        if (depth > 0) {
            val sizeMethods = obj.javaClass.methods.filter {
                !Modifier.isStatic(it.modifiers) &&
                    it.parameterTypes.isEmpty() &&
                    it.returnType == Int::class.javaPrimitiveType &&
                    (it.name == "size" || it.name == "getSize" || it.name == "getCount" || it.name == "a" || it.name == "b" || it.name == "c")
            }
            if (sizeMethods.isNotEmpty()) {
                val getters = findIndexedModelGetters(obj.javaClass)
                if (getters.isNotEmpty()) {
                    for (sm in sizeMethods) {
                        val sz = runCatching { (sm.invoke(obj) as? Int) ?: 0 }.getOrDefault(0)
                        if (sz !in 1..MAX_ADAPTER_ITEMS) continue
                        for (gm in getters) {
                            var foundAny = false
                            for (i in 0 until sz) {
                                val elem = runCatching { gm.invoke(obj, i) }.getOrNull() ?: continue
                                if (isCandidateRecipientModel(elem)) {
                                    consumer(elem)
                                    foundAny = true
                                }
                            }
                            if (foundAny) return
                        }
                    }
                }
            }

            if (obj is Iterable<*>) {
                var idx = 0
                var foundIterableModel = false
                runCatching {
                    for (elem in obj) {
                        if (idx++ >= MAX_ADAPTER_ITEMS) break
                        if (elem == null) continue
                        if (isCandidateRecipientModel(elem) || isStandaloneSelectionKey(elem)) {
                            consumer(elem)
                            foundIterableModel = true
                        }
                    }
                }
                if (foundIterableModel) return
            }
        }

        for (f in getAllInstanceFields(obj.javaClass)) {
            val v = runCatching { f.get(obj) }.getOrNull() ?: continue
            if (v is Collection<*> || v is Array<*> || v is Map<*, *> || v is AtomicReference<*> || v is Lazy<*>) {
                walkObjectForModels(v, depth + 1, maxDepth, visited, consumer)
            } else if (depth < maxDepth) {
                val vn = v.javaClass.name
                if (v is ConcatAdapter || vn.contains("Subject") || vn.contains("Processor") || !isSkippableObject(v)) {
                    walkObjectForModels(v, depth + 1, maxDepth, visited, consumer)
                }
            }
        }
    }

    private fun isSkippableObject(obj: Any): Boolean {
        if (obj is View || obj is Context || obj is Resources || obj is ClassLoader) {
            return true
        }
        return isSkippableStdClass(obj.javaClass.name)
    }

    private fun isSkippableStdClass(clsName: String): Boolean {
        return clsName.startsWith("java.") ||
            clsName.startsWith("javax.") ||
            clsName.startsWith("android.") ||
            (clsName.startsWith("androidx.") && !clsName.startsWith("androidx.recyclerview.widget.ConcatAdapter") && !clsName.startsWith("androidx.recyclerview.widget.ListAdapter") && !clsName.startsWith("androidx.recyclerview.widget.AsyncListDiffer") && !clsName.startsWith("androidx.lifecycle.")) ||
            clsName.startsWith("kotlin.") ||
            clsName.startsWith("kotlinx.") ||
            clsName.startsWith("io.reactivex")
    }

    // =========================================================================
    // SendToBaseViewModel -> SendToSelectionKey -> SendToTargetIdentifier FILTER
    // =========================================================================

    private fun isCandidateRecipientModel(model: Any): Boolean {
        val cls = model.javaClass
        if (knownModelClasses.containsKey(cls)) return true
        if (nonModelClassCache.containsKey(cls)) return false
        if (isSkippableObject(model)) {
            nonModelClassCache[cls] = true
            return false
        }

        val cachedBase = sendToBaseViewModelClass
        if (cachedBase != null && cachedBase.isInstance(model)) {
            knownModelClasses[cls] = true
            return true
        }

        val str = runCatching { model.toString() }.getOrNull()
        if (str != null && str.startsWith("SendToBaseViewModel(")) {
            knownModelClasses[cls] = true
            cacheSendToBaseViewModelClass(cls)
            return true
        }

        // Handle LuBg subclasses that override toString(): LuBg exposes public getDisplayName(): String
        // and public final f0(): Object -> SendToTargetIdentifier(...)
        val hasDisplayName = cls.methods.any { m ->
            !Modifier.isStatic(m.modifiers) &&
                m.name == "getDisplayName" &&
                m.parameterTypes.isEmpty() &&
                m.returnType == String::class.java
        }
        if (hasDisplayName) {
            val f0Method = runCatching { cls.getMethod("f0") }.getOrNull()
            val f0Val = if (f0Method != null && !Modifier.isStatic(f0Method.modifiers)) {
                runCatching { f0Method.invoke(model) }.getOrNull()
            } else {
                null
            }
            val f0Str = f0Val?.let { runCatching { it.toString() }.getOrNull() }
            if (f0Str != null && f0Str.startsWith("SendToTargetIdentifier(")) {
                knownModelClasses[cls] = true
                if (f0Method != null && f0Method.declaringClass != Any::class.java) {
                    sendToBaseViewModelClass = f0Method.declaringClass
                }
                return true
            }
        }

        nonModelClassCache[cls] = true
        return false
    }

    private fun cacheSendToBaseViewModelClass(leafClass: Class<*>) {
        if (sendToBaseViewModelClass != null) return
        val getDisplayMethod = runCatching { leafClass.getMethod("getDisplayName") }.getOrNull()
        val decl = getDisplayMethod?.declaringClass
        if (decl != null && decl != Any::class.java) {
            sendToBaseViewModelClass = decl
        }
    }

    private fun isStandaloneSelectionKey(obj: Any): Boolean {
        if (isSkippableObject(obj)) return false
        val known = cachedSelectionKeyClass
        if (known != null && known.isInstance(obj)) return true
        if (findTargetIdentifierObject(obj) == null || !hasStringField(obj)) return false
        // Reject LuBg/LZvg wrappers whose child fields already contain a SendToSelectionKey
        for (f in getAllInstanceFields(obj.javaClass)) {
            val v = runCatching { f.get(obj) }.getOrNull() ?: continue
            if (isSkippableObject(v)) continue
            if (findTargetIdentifierObject(v) != null && hasStringField(v)) return false
        }
        return true
    }

    private fun extractRxSubjectValue(subject: Any): Any? {
        runCatching { subject.javaClass.getMethod("getValue").invoke(subject) }.getOrNull()?.let { value ->
            if (!value.javaClass.name.startsWith("io.reactivex.")) return value
        }
        runCatching {
            subject.javaClass.methods.firstOrNull {
                !Modifier.isStatic(it.modifiers) &&
                    it.parameterTypes.isEmpty() &&
                    it.returnType == Any::class.java &&
                    it.name == "U0"
            }?.invoke(subject)
        }.getOrNull()?.let { value ->
            if (!value.javaClass.name.startsWith("io.reactivex.")) return value
        }
        for (f in getAllInstanceFields(subject.javaClass)) {
            val ref = runCatching { f.get(subject) }.getOrNull() ?: continue
            if (ref is AtomicReference<*>) {
                val value = ref.get() ?: continue
                if (!value.javaClass.name.startsWith("io.reactivex.")) return value
            } else if (ref.javaClass.name.contains("Subject")) {
                extractRxSubjectValue(ref)?.let { return it }
            }
        }
        return null
    }

    private fun extractEligibleRecipient(model: Any): EligibleRecipient? {
        val isModel = isCandidateRecipientModel(model)
        val selectionKey = when {
            isModel -> extractSelectionKeyFromModel(model) ?: return null
            isStandaloneSelectionKey(model) -> model
            else -> return null
        }
        updateCachedSelectionKeyBaseClass(selectionKey.javaClass)

        val targetIdentifier = findTargetIdentifierObject(selectionKey) ?: return null

        var targetType: String? = null
        var targetId: String? = null
        var enumObj: Enum<*>? = null
        var enumField: Field? = null
        var strField: Field? = null
        for (f in getAllInstanceFields(targetIdentifier.javaClass)) {
            val v = runCatching { f.get(targetIdentifier) }.getOrNull() ?: continue
            when {
                v is Enum<*> && targetType == null -> {
                    targetType = v.name
                    enumObj = v
                    enumField = f
                }
                v is String && targetId == null -> {
                    targetId = v.trim()
                    strField = f
                }
            }
        }

        val typeName = targetType?.uppercase(Locale.US) ?: return null
        if (typeName !in ALLOWED_TARGET_TYPES) return null

        val idStr = targetId ?: return null
        if (idStr.isEmpty()) return null
        if (idStr.lowercase(Locale.US) in SYSTEM_BLACKLIST_IDS) return null

        val displayName = extractDisplayName(model, selectionKey)
        if (displayName.lowercase(Locale.US) in SYSTEM_BLACKLIST_NAMES) return null

        val dedupKey = "$typeName:$idStr"
        val isAllowed = isMutualFriendAllowed(typeName, idStr)
        captureLiveExemplar(
            dedupKey = dedupKey,
            targetType = typeName,
            targetId = idStr,
            displayName = displayName,
            selectionKey = selectionKey,
            targetIdentifier = targetIdentifier,
            enumObj = enumObj,
            enumField = enumField,
            strField = strField,
            recordRecipientInHistory = isAllowed
        )
        if (!isAllowed) return null

        return EligibleRecipient(
            dedupKey = dedupKey,
            selectionKey = selectionKey,
            targetType = typeName,
            targetId = idStr,
            displayName = displayName
        )
    }

    private fun isMutualFriendAllowed(targetType: String, targetId: String): Boolean {
        if (targetType != "FRIEND") return false
        if (!hasLoadedMutualFriendsFromDb) return false
        return targetId in mutualFriendIdsSnapshot
    }

    // =========================================================================
    // LOCAL PERSISTENT CACHE + DATABASE BACKFILL (ZERO SCROLL SELECT ALL)
    // =========================================================================

    fun warmLocalCacheAsync() {
        context.coroutineScope.launch(Dispatchers.IO) {
            runCatching {
                loadPersistedCacheIfNeeded()
                refreshDatabaseSnapshotIfStale(force = false)
            }.onFailure {
                context.log.warn("SendToSelectAllController: warmLocalCacheAsync failed: ${it.message}")
            }
        }
    }

    private fun ensureDbSnapshotLoaded(forceRefresh: Boolean = false) {
        loadPersistedCacheIfNeeded()
        if (forceRefresh || !hasLoadedMutualFriendsFromDb || dbFriendsSnapshot.isEmpty()) {
            refreshDatabaseSnapshotIfStale(force = forceRefresh || !hasLoadedMutualFriendsFromDb)
        }
    }

    private fun getSnapchatVersionCode(): Long {
        return runCatching {
            val pm = context.androidContext.packageManager
            val info = pm.getPackageInfo(context.androidContext.packageName, 0)
            info.longVersionCode
        }.getOrDefault(0L)
    }

    private fun loadPersistedCacheIfNeeded() {
        if (prefsLoaded) return
        synchronized(dbLock) {
            if (prefsLoaded) return
            runCatching {
                val prefs = context.androidContext.getSharedPreferences(CACHE_PREF_NAME, Context.MODE_PRIVATE)
                val currentVer = getSnapchatVersionCode()
                val savedVer = prefs.getLong(PREF_SNAP_VERSION, -1L)
                val loader = context.androidContext.classLoader

                if (currentVer > 0L && savedVer == currentVer) {
                    prefs.getString(PREF_FRIEND_KEY_CLS, null)?.let { name ->
                        runCatching { loader.loadClass(name) }.getOrNull()?.let { cls ->
                            if (friendSelectionKeyClass == null) friendSelectionKeyClass = cls
                            updateCachedSelectionKeyBaseClass(cls)
                        }
                    }
                    prefs.getString(PREF_GROUP_KEY_CLS, null)?.let { name ->
                        runCatching { loader.loadClass(name) }.getOrNull()?.let { cls ->
                            if (groupSelectionKeyClass == null) groupSelectionKeyClass = cls
                            updateCachedSelectionKeyBaseClass(cls)
                        }
                    }
                    prefs.getString(PREF_TARGET_ID_CLS, null)?.let { name ->
                        runCatching { loader.loadClass(name) }.getOrNull()?.let { cls ->
                            if (cachedTargetIdentifierClass == null) cachedTargetIdentifierClass = cls
                        }
                    }
                    prefs.getString(PREF_TARGET_ENUM_CLS, null)?.let { name ->
                        runCatching { loader.loadClass(name) }.getOrNull()?.let { cls ->
                            if (cachedTargetTypeEnumClass == null) cachedTargetTypeEnumClass = cls
                        }
                    }
                }

                prefs.getString(PREF_RECIPIENTS, null)?.lineSequence()?.forEach { line ->
                    val parts = line.split('\t', limit = 3)
                    if (parts.size >= 2) {
                        val type = parts[0].trim().uppercase(Locale.US)
                        val id = parts[1].trim()
                        val name = parts.getOrNull(2)?.trim().orEmpty()
                        if (type in ALLOWED_TARGET_TYPES && id.isNotEmpty() && id.lowercase(Locale.US) !in SYSTEM_BLACKLIST_IDS) {
                            observedRecipientHistory.putIfAbsent(
                                "$type:$id",
                                CachedRecipientMeta("$type:$id", type, id, name)
                            )
                        }
                    }
                }
            }
            prefsLoaded = true
        }
    }

    private fun refreshDatabaseSnapshotIfStale(force: Boolean) {
        val now = System.currentTimeMillis()
        if (!force && now - lastDbWarmMs < DB_REFRESH_INTERVAL_MS && hasLoadedMutualFriendsFromDb) return

        synchronized(dbLock) {
            val nowInner = System.currentTimeMillis()
            if (!force && nowInner - lastDbWarmMs < DB_REFRESH_INTERVAL_MS && hasLoadedMutualFriendsFromDb) return

            val myId = runCatching { context.database.myUserId }.getOrNull()?.trim()

            var friendsQuerySucceeded = false
            val friends = runCatching {
                if (!context.database.hasMain()) {
                    emptyList()
                } else {
                    val rows = context.database.getAllFriends()
                    friendsQuerySucceeded = true
                    rows.asSequence()
                        .filter { f ->
                            val uid = f.userId?.trim().orEmpty()
                            uid.isNotEmpty() &&
                                uid != myId &&
                                uid.lowercase(Locale.US) !in SYSTEM_BLACKLIST_IDS &&
                                f.friendLinkType == FriendLinkType.MUTUAL.value &&
                                (f.addedTimestamp > 0L || f.reverseAddedTimestamp > 0L)
                        }
                        .mapNotNull { f ->
                            val uid = f.userId?.trim() ?: return@mapNotNull null
                            val name = (f.displayName?.takeIf { it.isNotBlank() }
                                ?: f.serverDisplayName?.takeIf { it.isNotBlank() }
                                ?: f.mutableUsername?.takeIf { it.isNotBlank() }
                                ?: "").trim()
                            if (name.lowercase(Locale.US) in SYSTEM_BLACKLIST_NAMES) return@mapNotNull null
                            CachedRecipientMeta("FRIEND:$uid", "FRIEND", uid, name)
                        }
                        .distinctBy { it.dedupKey }
                        .toList()
                }
            }.getOrElse { emptyList() }

            if (friendsQuerySucceeded) {
                val validIds = friends.mapTo(HashSet(friends.size)) { it.targetId }
                dbFriendsSnapshot = friends
                dbGroupsSnapshot = emptyList()
                mutualFriendIdsSnapshot = validIds
                hasLoadedMutualFriendsFromDb = true
                observedRecipientHistory.entries.removeIf { (_, meta) ->
                    meta.targetType != "FRIEND" || meta.targetId !in validIds
                }
            }
            lastDbWarmMs = nowInner
        }
    }

    private fun captureLiveExemplar(
        dedupKey: String,
        targetType: String,
        targetId: String,
        displayName: String,
        selectionKey: Any,
        targetIdentifier: Any,
        enumObj: Enum<*>?,
        enumField: Field?,
        strField: Field?,
        recordRecipientInHistory: Boolean
    ) {
        var changed = false
        if (cachedTargetIdentifierClass == null) {
            cachedTargetIdentifierClass = targetIdentifier.javaClass
            changed = true
        }
        if (enumObj != null && cachedTargetTypeEnumClass == null) {
            cachedTargetTypeEnumClass = enumObj.javaClass
            changed = true
        }
        if (enumField != null && cachedTargetIdEnumField == null) cachedTargetIdEnumField = enumField
        if (strField != null && cachedTargetIdStrField == null) cachedTargetIdStrField = strField

        if (targetType == "FRIEND") {
            if (friendSelectionKeyClass != selectionKey.javaClass) {
                friendSelectionKeyClass = selectionKey.javaClass
                changed = true
            }
            if (friendKeyTemplate == null) {
                friendKeyTemplate = selectionKey
            }
        } else if (targetType == "MISCHIEF") {
            if (groupSelectionKeyClass != selectionKey.javaClass) {
                groupSelectionKeyClass = selectionKey.javaClass
                changed = true
            }
            if (groupKeyTemplate == null) {
                groupKeyTemplate = selectionKey
            }
        }

        if (recordRecipientInHistory) {
            val prev = observedRecipientHistory.put(
                dedupKey,
                CachedRecipientMeta(dedupKey, targetType, targetId, displayName)
            )
            if (prev == null || changed) {
                schedulePersistCache()
            }
        } else if (changed) {
            schedulePersistCache()
        }
    }

    private fun schedulePersistCache() {
        val now = System.currentTimeMillis()
        if (now - lastPersistScheduleMs < 2000L) return
        lastPersistScheduleMs = now

        context.coroutineScope.launch(Dispatchers.IO) {
            delay(1200L)
            runCatching {
                val prefs = context.androidContext.getSharedPreferences(CACHE_PREF_NAME, Context.MODE_PRIVATE)
                val editor = prefs.edit()
                val ver = getSnapchatVersionCode()
                if (ver > 0L) editor.putLong(PREF_SNAP_VERSION, ver)
                friendSelectionKeyClass?.name?.let { editor.putString(PREF_FRIEND_KEY_CLS, it) }
                groupSelectionKeyClass?.name?.let { editor.putString(PREF_GROUP_KEY_CLS, it) }
                cachedTargetIdentifierClass?.name?.let { editor.putString(PREF_TARGET_ID_CLS, it) }
                cachedTargetTypeEnumClass?.name?.let { editor.putString(PREF_TARGET_ENUM_CLS, it) }

                val serialized = observedRecipientHistory.values
                    .take(2500)
                    .joinToString("\n") { meta ->
                        val cleanName = meta.displayName.replace('\t', ' ').replace('\n', ' ')
                        "${meta.targetType}\t${meta.targetId}\t$cleanName"
                    }
                editor.putString(PREF_RECIPIENTS, serialized)
                editor.apply()
            }
        }
    }

    private fun appendDatabaseAndCachedRecipients(result: LinkedHashMap<String, EligibleRecipient>) {
        ensureDbSnapshotLoaded()

        val candidates = ArrayList<CachedRecipientMeta>(
            dbFriendsSnapshot.size + observedRecipientHistory.size
        )
        candidates.addAll(dbFriendsSnapshot)
        candidates.addAll(observedRecipientHistory.values)

        if (candidates.isEmpty()) return

        val beforeBackfill = result.size
        var addedFromCache = 0
        for (meta in candidates) {
            if (!isMutualFriendAllowed(meta.targetType, meta.targetId)) continue
            if (result.containsKey(meta.dedupKey)) continue
            val synthesizedKey = synthesizeSelectionKey(meta) ?: continue
            if (result.putIfAbsent(
                    meta.dedupKey,
                    EligibleRecipient(
                        dedupKey = meta.dedupKey,
                        selectionKey = synthesizedKey,
                        targetType = meta.targetType,
                        targetId = meta.targetId,
                        displayName = meta.displayName
                    )
                ) == null
            ) {
                addedFromCache++
            }
        }
        context.log.info(
            "SendToSelectAllController: recipient collection uiLoaded=$beforeBackfill " +
                "cacheSynthesized=$addedFromCache total=${result.size} " +
                "(dbFriends=${dbFriendsSnapshot.size}, friendTpl=${friendKeyTemplate != null})"
        )
    }

    private fun synthesizeSelectionKey(meta: CachedRecipientMeta): Any? {
        val targetKeyClass: Class<*>?
        val template: Any?
        if (meta.targetType == "FRIEND") {
            template = friendKeyTemplate
            targetKeyClass = friendSelectionKeyClass ?: template?.javaClass
        } else {
            val gCls = groupSelectionKeyClass
            val gTpl = groupKeyTemplate
            if (gTpl != null) {
                template = gTpl
                targetKeyClass = gCls ?: gTpl.javaClass
            } else if (gCls != null && friendKeyTemplate != null && isGroupClassSafeFromFriendTemplate(gCls)) {
                template = friendKeyTemplate
                targetKeyClass = gCls
            } else {
                return null
            }
        }

        if (template == null || targetKeyClass == null) return null
        val schema = resolveKeySchema(template) ?: return null
        val newTargetId = createTargetIdentifier(meta.targetType, meta.targetId, schema.templateTargetIdObj)
            ?: return null
        val newKey = allocateObject(targetKeyClass) ?: return null

        val tplClass = template.javaClass
        val tplHashSet = schema.hashCodeFields.toHashSet()
        val targetFields = getAllInstanceFields(targetKeyClass)

        for (f in targetFields) {
            runCatching {
                when {
                    f.name == schema.targetIdField.name && f.type.isAssignableFrom(newTargetId.javaClass) -> {
                        f.set(newKey, newTargetId)
                    }
                    schema.displayInfoField != null &&
                        f.name == schema.displayInfoField.name &&
                        schema.templateDisplayInfoObj != null -> {
                        val clonedInfo = cloneDisplayInfo(
                            templateInfo = schema.templateDisplayInfoObj,
                            newDisplayName = meta.displayName.ifEmpty { meta.targetId },
                            newTargetId = meta.targetId,
                            schema = schema
                        )
                        if (clonedInfo != null && f.type.isAssignableFrom(clonedInfo.javaClass)) {
                            f.set(newKey, clonedInfo)
                        }
                    }
                    f in tplHashSet || (f.type == Int::class.javaPrimitiveType && f.name.contains("hash", ignoreCase = true)) -> {
                        f.setInt(newKey, 0)
                    }
                    f.type == String::class.java && (tplClass == targetKeyClass || f.declaringClass.isAssignableFrom(tplClass)) -> {
                        val tv = f.get(template) as? String
                        val newVal = when {
                            tv == null -> null
                            schema.templateTargetIdStr.isNotEmpty() && tv == schema.templateTargetIdStr -> meta.targetId
                            schema.templateTargetIdStr.isNotEmpty() && tv.contains(schema.templateTargetIdStr) ->
                                tv.replace(schema.templateTargetIdStr, meta.targetId)
                            schema.templateDisplayNameStr.isNotEmpty() && tv == schema.templateDisplayNameStr ->
                                meta.displayName.ifEmpty { meta.targetId }
                            else -> tv
                        }
                        f.set(newKey, newVal)
                    }
                    f.declaringClass.isAssignableFrom(tplClass) -> {
                        val tv = if (tplClass == targetKeyClass || f in schema.allFields) f.get(template) else null
                        if (tv != null && (f.type.isPrimitive || f.type.isAssignableFrom(tv.javaClass))) {
                            f.set(newKey, tv)
                        }
                    }
                }
            }
        }
        return newKey
    }

    private fun isGroupClassSafeFromFriendTemplate(groupClass: Class<*>): Boolean {
        return groupClass.declaredFields.all { f ->
            Modifier.isStatic(f.modifiers) || f.type.isPrimitive || f.type == String::class.java
        }
    }

    private fun resolveKeySchema(template: Any): SelectionKeySchema? {
        return keySchemaCache[template.javaClass] ?: run {
            val fields = getAllInstanceFields(template.javaClass)
            var targetIdField: Field? = null
            var targetIdObj: Any? = null
            var displayInfoField: Field? = null
            var displayInfoObj: Any? = null
            val stringFields = ArrayList<Field>()
            val hashFields = ArrayList<Field>()

            for (f in fields) {
                val v = runCatching { f.get(template) }.getOrNull()
                if (f.type == String::class.java) {
                    stringFields.add(f)
                } else if (f.type == Int::class.javaPrimitiveType && f.name.contains("hash", ignoreCase = true)) {
                    hashFields.add(f)
                } else if (v != null && !f.type.isPrimitive && !isSkippableObject(v)) {
                    val vs = runCatching { v.toString() }.getOrNull().orEmpty()
                    if (vs.startsWith("SendToTargetIdentifier(") ||
                        (cachedTargetIdentifierClass != null && cachedTargetIdentifierClass!!.isInstance(v))
                    ) {
                        targetIdField = f
                        targetIdObj = v
                    } else if (displayInfoField == null) {
                        val subStrings = getAllInstanceFields(v.javaClass).filter { it.type == String::class.java }
                        if (subStrings.isNotEmpty()) {
                            displayInfoField = f
                            displayInfoObj = v
                        }
                    }
                }
            }

            if (targetIdField == null || targetIdObj == null) return null

            var tplIdStr = ""
            for (sf in getAllInstanceFields(targetIdObj.javaClass)) {
                if (sf.type == String::class.java) {
                    val s = runCatching { sf.get(targetIdObj) as? String }.getOrNull()?.trim()
                    if (!s.isNullOrEmpty()) {
                        tplIdStr = s
                        break
                    }
                }
            }

            val tplDisplayName = extractDisplayName(template, template)
            val infoStringFields = if (displayInfoObj != null) {
                getAllInstanceFields(displayInfoObj.javaClass).filter { it.type == String::class.java }
            } else {
                emptyList()
            }

            SelectionKeySchema(
                keyClass = template.javaClass,
                template = template,
                targetIdField = targetIdField,
                templateTargetIdObj = targetIdObj,
                templateTargetIdStr = tplIdStr,
                templateDisplayNameStr = tplDisplayName,
                displayInfoField = displayInfoField,
                templateDisplayInfoObj = displayInfoObj,
                displayInfoStringFields = infoStringFields,
                allFields = fields,
                stringFields = stringFields,
                hashCodeFields = hashFields
            ).also {
                keySchemaCache[template.javaClass] = it
            }
        }
    }

    private fun cloneDisplayInfo(
        templateInfo: Any,
        newDisplayName: String,
        newTargetId: String,
        schema: SelectionKeySchema
    ): Any? {
        val copy = allocateObject(templateInfo.javaClass) ?: return null
        val fields = getAllInstanceFields(templateInfo.javaClass)
        var updatedPrimaryName = false
        for (f in fields) {
            runCatching {
                val tv = f.get(templateInfo)
                if (f.type == String::class.java) {
                    val ts = tv as? String
                    val replacement = when {
                        ts == null -> null
                        schema.templateTargetIdStr.isNotEmpty() && ts == schema.templateTargetIdStr -> newTargetId
                        schema.templateDisplayNameStr.isNotEmpty() && ts == schema.templateDisplayNameStr -> {
                            updatedPrimaryName = true
                            newDisplayName
                        }
                        !updatedPrimaryName && ts.isNotBlank() -> {
                            updatedPrimaryName = true
                            newDisplayName
                        }
                        else -> ts
                    }
                    f.set(copy, replacement)
                } else {
                    f.set(copy, tv)
                }
            }
        }
        return copy
    }

    private fun createTargetIdentifier(
        targetType: String,
        targetId: String,
        templateTargetIdObj: Any
    ): Any? {
        val idCls = cachedTargetIdentifierClass ?: templateTargetIdObj.javaClass
        val enumCls = cachedTargetTypeEnumClass
            ?: cachedTargetIdEnumField?.type
            ?: getAllInstanceFields(idCls).firstOrNull { it.type.isEnum }?.type
            ?: return null

        val enumConst = (enumCls.enumConstants as? Array<*>)?.firstOrNull {
            (it as? Enum<*>)?.name.equals(targetType, ignoreCase = true)
        } ?: return null

        var ctor = cachedTargetIdCtor
        if (ctor == null) {
            for (c in idCls.declaredConstructors) {
                val pt = c.parameterTypes
                if (pt.size == 2) {
                    if (pt[0] == enumCls && pt[1] == String::class.java) {
                        c.isAccessible = true
                        ctor = c
                        cachedTargetIdCtor = c
                        cachedTargetIdCtorEnumFirst = true
                        break
                    } else if (pt[0] == String::class.java && pt[1] == enumCls) {
                        c.isAccessible = true
                        ctor = c
                        cachedTargetIdCtor = c
                        cachedTargetIdCtorEnumFirst = false
                        break
                    }
                }
            }
        }

        if (ctor != null) {
            val constructed = runCatching {
                if (cachedTargetIdCtorEnumFirst) ctor.newInstance(enumConst, targetId)
                else ctor.newInstance(targetId, enumConst)
            }.getOrNull()
            if (constructed != null) return constructed
        }

        val allocated = allocateObject(idCls) ?: return null
        val enumField = cachedTargetIdEnumField ?: getAllInstanceFields(idCls).firstOrNull { it.type == enumCls }
        val strField = cachedTargetIdStrField ?: getAllInstanceFields(idCls).firstOrNull { it.type == String::class.java }
        for (f in getAllInstanceFields(idCls)) {
            runCatching {
                when (f) {
                    enumField -> f.set(allocated, enumConst)
                    strField -> f.set(allocated, targetId)
                    else -> f.set(allocated, f.get(templateTargetIdObj))
                }
            }
        }
        return allocated
    }

    private fun allocateObject(clazz: Class<*>): Any? {
        return runCatching {
            val noArg = clazz.getDeclaredConstructor().apply { isAccessible = true }
            noArg.newInstance()
        }.getOrNull() ?: runCatching {
            val u = unsafeInstance ?: return@runCatching null
            unsafeAllocateMethod?.invoke(u, clazz)
        }.getOrNull()
    }

    private fun extractDisplayName(model: Any, selectionKey: Any): String {
        val fromGetter = runCatching {
            model.javaClass.getMethod("getDisplayName").invoke(model) as? String
        }.getOrNull()?.trim()
        if (!fromGetter.isNullOrEmpty()) return fromGetter

        // LvDg.c -> KE6.d (or any nested info object's String display field)
        for (f in getAllInstanceFields(selectionKey.javaClass)) {
            if (f.type == String::class.java || f.type.isPrimitive) continue
            val sub = runCatching { f.get(selectionKey) }.getOrNull() ?: continue
            val subStr = runCatching { sub.toString() }.getOrNull() ?: ""
            if (subStr.startsWith("SendToTargetIdentifier(")) continue
            for (sf in getAllInstanceFields(sub.javaClass)) {
                if (sf.type == String::class.java) {
                    val s = runCatching { sf.get(sub) as? String }.getOrNull()?.trim()
                    if (!s.isNullOrEmpty()) return s
                }
            }
        }

        for (f in getAllInstanceFields(selectionKey.javaClass)) {
            if (f.type == String::class.java) {
                val s = runCatching { f.get(selectionKey) as? String }.getOrNull()?.trim()
                if (!s.isNullOrEmpty()) return s
            }
        }
        return ""
    }

    private fun updateCachedSelectionKeyBaseClass(cls: Class<*>) {
        val current = cachedSelectionKeyClass
        if (current != null && current.isAssignableFrom(cls)) return

        // Walk upward through superclasses that declare a target identifier & String key field
        // so sibling subclasses (e.g. Lbkk Friend & Lhuc Group) normalize to base class LvDg.
        var base: Class<*> = cls
        var sup = cls.superclass
        while (sup != null && sup != Any::class.java && !isSkippableStdClass(sup.name)) {
            val hasTargetIdField = sup.declaredFields.any { f ->
                !Modifier.isStatic(f.modifiers) &&
                    !isSkippableStdClass(f.type.name) &&
                    f.type.declaredFields.any { sf -> !Modifier.isStatic(sf.modifiers) && sf.type.isEnum } &&
                    f.type.declaredFields.any { sf -> !Modifier.isStatic(sf.modifiers) && sf.type == String::class.java }
            }
            val hasStrField = sup.declaredFields.any { !Modifier.isStatic(it.modifiers) && it.type == String::class.java }
            if (hasTargetIdField && hasStrField) {
                base = sup
                sup = sup.superclass
            } else {
                break
            }
        }

        cachedSelectionKeyClass = if (current != null && base.isAssignableFrom(current)) {
            base
        } else {
            current ?: base
        }
    }

    private fun extractDedupKeyFromSelectionKey(selectionKey: Any): String? {
        val targetIdentifier = findTargetIdentifierObject(selectionKey) ?: return null
        var targetType: String? = null
        var targetId: String? = null
        for (f in getAllInstanceFields(targetIdentifier.javaClass)) {
            val v = runCatching { f.get(targetIdentifier) }.getOrNull() ?: continue
            when {
                v is Enum<*> && targetType == null -> targetType = v.name
                v is String && targetId == null -> targetId = v.trim()
            }
        }
        if (targetType == null || targetId.isNullOrEmpty()) return null
        return "${targetType.uppercase(Locale.US)}:$targetId"
    }

    private fun extractSelectionKeyFromModel(model: Any): Any? {
        val knownKeyCls = cachedSelectionKeyClass

        // Pass 1: Exact base/class match (preferring unwrapped leaf LvDg inside LZvg wrapper)
        if (knownKeyCls != null) {
            for (f in getAllInstanceFields(model.javaClass)) {
                val v = runCatching { f.get(model) }.getOrNull() ?: continue
                if (isSkippableObject(v)) continue
                if (knownKeyCls.isInstance(v)) return v

                for (subField in getAllInstanceFields(v.javaClass)) {
                    val sv = runCatching { subField.get(v) }.getOrNull() ?: continue
                    if (isSkippableObject(sv)) continue
                    if (knownKeyCls.isInstance(sv)) return sv
                }
            }
        }

        // Pass 2: Structural fallback (handles Lbkk/Lhuc siblings even before LvDg is cached;
        // always check wrapper children first so LZvg never shadows inner LvDg)
        for (f in getAllInstanceFields(model.javaClass)) {
            val v = runCatching { f.get(model) }.getOrNull() ?: continue
            if (isSkippableObject(v)) continue

            for (subField in getAllInstanceFields(v.javaClass)) {
                val sv = runCatching { subField.get(v) }.getOrNull() ?: continue
                if (isSkippableObject(sv)) continue
                if (findTargetIdentifierObject(sv) != null && hasStringField(sv)) {
                    return sv
                }
            }

            if (findTargetIdentifierObject(v) != null && hasStringField(v)) {
                return v
            }
        }
        return null
    }

    private fun findTargetIdentifierObject(obj: Any): Any? {
        for (f in getAllInstanceFields(obj.javaClass)) {
            val v = runCatching { f.get(obj) }.getOrNull() ?: continue
            val vn = v.javaClass.name
            if (isSkippableStdClass(vn) || v is View) continue
            val s = runCatching { v.toString() }.getOrNull() ?: continue
            if (s.startsWith("SendToTargetIdentifier(")) {
                return v
            }
        }
        return null
    }

    private fun hasStringField(obj: Any): Boolean {
        return getAllInstanceFields(obj.javaClass).any { it.type == String::class.java }
    }

    /**
     * Classifies a RecyclerView before trusting it as the Send To list:
     *  - `+1`: verified Send To RecyclerView (contains SendToBaseViewModel / SendToTargetIdentifier)
     *  - `-1`: explicitly NOT Send To (e.g. background Friends Feed RecyclerView still attached in decorView)
     *  - `0`: undetermined (empty or headers only so far)
     */
    private fun inspectRecyclerViewKind(rv: RecyclerView): Int {
        var sawFriendFeed = false

        fun classifyCandidate(obj: Any?): Int {
            if (obj == null) return 0
            if (isCandidateRecipientModel(obj) || isStandaloneSelectionKey(obj)) return 1
            val clsName = obj.javaClass.name
            if (clsName.contains("FriendFeed", ignoreCase = true) || clsName.contains("FeedItemViewModel", ignoreCase = true)) {
                return -1
            }
            val str = runCatching { obj.toString() }.getOrNull() ?: return 0
            if (str.startsWith("SendToBaseViewModel(") || str.contains("SendToTargetIdentifier(")) return 1
            if (str.contains("FriendFeedItemViewModel") || str.contains("FriendFeed")) return -1
            return 0
        }

        // 1. Inspect currently attached child ViewHolders (fast, zero-scroll)
        val childLimit = minOf(rv.childCount, 8)
        for (i in 0 until childLimit) {
            val child = rv.getChildAt(i) ?: continue
            val vh = runCatching { rv.getChildViewHolder(child) }.getOrNull() ?: continue
            for (f in getAllInstanceFields(vh.javaClass)) {
                val v = runCatching { f.get(vh) }.getOrNull() ?: continue
                if (v is View || isSkippableStdClass(v.javaClass.name)) continue
                when (classifyCandidate(v)) {
                    1 -> return 1
                    -1 -> sawFriendFeed = true
                }
            }
        }

        // 2. Inspect first few items directly from the adapter (works even before layout/scroll)
        val adapter = rv.adapter
        if (adapter != null) {
            val adaptersToCheck = if (adapter is ConcatAdapter) adapter.adapters else listOf(adapter)
            for (sub in adaptersToCheck) {
                val count = runCatching { sub.itemCount }.getOrDefault(0)
                if (count <= 0) continue
                val sampleLimit = minOf(count, 6)
                for (getter in findIndexedModelGetters(sub.javaClass)) {
                    for (idx in 0 until sampleLimit) {
                        val item = runCatching { getter.invoke(sub, idx) }.getOrNull() ?: continue
                        when (classifyCandidate(item)) {
                            1 -> return 1
                            -1 -> sawFriendFeed = true
                        }
                    }
                }
            }
        }

        return if (sawFriendFeed) -1 else 0
    }

    private fun findSendToRecyclerView(anchorView: View?): RecyclerView? {
        verifiedRecyclerViewRef?.get()?.let { verified ->
            if (verified.isAttachedToWindow &&
                verified.visibility == View.VISIBLE &&
                verified.adapter != null &&
                inspectRecyclerViewKind(verified) >= 0
            ) {
                return verified
            }
        }

        // Search anchorView's own Send To container ancestors FIRST before falling back to decorView,
        // so we never accidentally select the background Friends Feed RecyclerView before the first scroll.
        val roots = ArrayList<Pair<View, Boolean>>(6)
        val seenRoots = HashSet<Int>()
        fun addRoot(v: View?, isLocalSubtree: Boolean) {
            if (v != null && seenRoots.add(System.identityHashCode(v))) {
                roots.add(v to isLocalSubtree)
            }
        }

        var parent: View? = anchorView?.parent as? View
        var hops = 0
        while (parent != null && hops < 4) {
            addRoot(parent, isLocalSubtree = true)
            parent = parent.parent as? View
            hops++
        }
        addRoot(anchorView?.rootView, isLocalSubtree = false)
        addRoot(context.mainActivity?.window?.decorView, isLocalSubtree = false)

        var bestRv: RecyclerView? = null
        var bestScore = Int.MIN_VALUE
        var bestKind = 0
        val visitedRvs = HashSet<Int>()

        for ((root, isLocalSubtree) in roots) {
            val queue = ArrayDeque<View>()
            queue.add(root)
            while (queue.isNotEmpty()) {
                val v = queue.removeFirst()
                if (v is RecyclerView && v.visibility == View.VISIBLE && v.adapter != null) {
                    if (visitedRvs.add(System.identityHashCode(v))) {
                        val kind = inspectRecyclerViewKind(v)
                        if (kind < 0) continue // Skip Friends Feed RecyclerView behind Send To
                        val kindBonus = if (kind > 0) 500_000 else 0
                        val localBonus = if (isLocalSubtree) 200_000 else 0
                        val score = kindBonus + localBonus + scoreRecyclerView(v)
                        if (score > bestScore) {
                            bestScore = score
                            bestRv = v
                            bestKind = kind
                        }
                    }
                }
                if (v is ViewGroup && v.visibility == View.VISIBLE) {
                    for (i in 0 until v.childCount) {
                        queue.add(v.getChildAt(i))
                    }
                }
            }
            if (bestRv != null && bestKind > 0) break
        }

        if (bestRv != null) {
            activeRecyclerViewRef = WeakReference(bestRv)
            if (bestKind > 0) {
                verifiedRecyclerViewRef = WeakReference(bestRv)
            }
            return bestRv
        }
        return activeRecyclerViewRef?.get()?.takeIf {
            it.isAttachedToWindow && it.adapter != null && inspectRecyclerViewKind(it) >= 0
        }
    }

    private fun getAllInstanceFields(clazz: Class<*>): List<Field> {
        return classFieldsCache.computeIfAbsent(clazz) { cls ->
            val list = ArrayList<Field>()
            var cur: Class<*>? = cls
            while (cur != null && cur != Any::class.java) {
                for (f in cur.declaredFields) {
                    if (Modifier.isStatic(f.modifiers)) continue
                    runCatching {
                        f.isAccessible = true
                        list.add(f)
                    }
                }
                cur = cur.superclass
            }
            list
        }
    }
}
