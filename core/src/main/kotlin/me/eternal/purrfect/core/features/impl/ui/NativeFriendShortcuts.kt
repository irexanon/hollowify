package me.eternal.purrfect.core.features.impl.ui

import android.os.Bundle
import android.os.SystemClock
import android.view.View
import me.eternal.purrfect.core.Purrfect
import me.eternal.purrfect.core.event.events.impl.AddViewEvent
import me.eternal.purrfect.core.event.events.impl.BindViewEvent
import me.eternal.purrfect.core.features.Feature
import me.eternal.purrfect.core.ui.getValdiContext
import me.eternal.purrfect.core.util.hook.HookStage
import me.eternal.purrfect.core.util.hook.Hooker
import me.eternal.purrfect.core.util.hook.hook
import java.lang.ref.WeakReference
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.lang.reflect.ParameterizedType
import java.util.Collections
import java.util.Locale
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap

/**
 * 100% Native Valdi SendToListPickerV2 implementation verified against Snapchat 13.80.0.51 DEX
 * and `send_to_lists.valdimodule` (`src/SendToListPickerV2.js`):
 *
 * 1. Old-Style Friend Shortcuts (`old_style_friend_shortcuts`):
 *    - Intercepts Friends Feed `SendToListPickerViewModel` (`LRDg`) before Valdi renders it.
 *    - Disables V2 capsule UI (`_enableV2UI = false`, `_enableNewUI = false`, `_forceLoadNewUI = false`,
 *      `_enableAllChatsShortcut = false`, `_enableAllChatsWhenSelected = false`) so
 *      `SendToListPickerV2.js` natively renders `onRenderLegacyUI()` -> `ShortcutButton`.
 *    - Removes the "All" pill, enforces deterministic static pill ordering, ensures every item
 *      has a valid `_icon`, and sets `_isContextual = false` so `ShortcutButton` renders compact
 *      individual icon-only rounded pills.
 *
 * 2. Send To 'Select All' Shortcut (`send_to_select_all_shortcut`):
 *    - Injects a native `SendToListPickerItemModel` (`LPDg`) pill (`⚡ All` / `✅ All ✓`) at
 *      index 0 of Send To's `SendToListPickerViewModel._listModels` with BOTH `_icon` (Legacy UI)
 *      and `_leadingIcon` (V2 UI) populated.
 *    - Intercepts `SendToListPickerContext` (`LTkd`) `onPillSelected(String?, String?)` (both
 *      1st tap selection and 2nd tap `null, null` deselection), `onPillSelectedDoubleTap`,
 *      `onPillLongPressed`, and `onResetPicker`.
 *    - Delegates to `SendToSelectAllController`, which natively selects/deselects ALL friend &
 *      group (`FRIEND` / `MISCHIEF`) recipients via Snapchat's own `SendToPresenter.onSelectionEvent`
 *      and `SendToSelectionManager`.
 */
class NativeFriendShortcuts : Feature("Native Friend Shortcuts") {

    companion object {
        private const val SELECT_ALL_LIST_ID = "__hollowify_select_all__"
        private const val SELECT_ALL_DEBOUNCE_MS = 280L

        private val FRIENDS_FEED_ONLY_IDS = setOf(
            "unread-chat-list-id",
            "unreplied-chat-list-id",
            "stories-chat-list-id",
            "delphi-chat-list-id",
            "call-log-list-id",
            "my_ai-list-id",
            "public-groups-id",
            "near-me",
            "sent",
            "community-chat-list-id"
        )

        private val BUILTIN_STATIC_ORDER = mapOf(
            "unread-chat-list-id" to 0,
            "unreplied-chat-list-id" to 1,
            "groups-chat-list-id" to 2,
            "stories-chat-list-id" to 3,
            "best-friends-list-id" to 4,
            "streaks-list-id" to 5,
            "birthdays-list-id" to 6,
            "call-log-list-id" to 7,
            "new-friends-list-id" to 8,
            "recently-active-friends-list-id" to 9,
            "recents-list-id" to 10,
            "community-chat-list-id" to 11,
            "nearby-friends-list-id" to 12,
            "delphi-chat-list-id" to 13,
            "sent" to 14,
            "public-groups-id" to 15,
            "near-me" to 16,
            "my_ai-list-id" to 17,
        )

        private val ALL_CHATS_LIST_IDS = setOf(
            "all",
            "all-chats",
            "all-chats-list-id",
            "all-list-id",
            "all_chats"
        )

        private val CLASSIC_FALLBACK_EMOJIS = mapOf(
            "unread-chat-list-id" to "💬",
            "unreplied-chat-list-id" to "↩️",
            "groups-chat-list-id" to "👥",
            "stories-chat-list-id" to "📖",
            "best-friends-list-id" to "💛",
            "streaks-list-id" to "🔥",
            "birthdays-list-id" to "🎂",
            "call-log-list-id" to "📞",
            "my_ai-list-id" to "🤖",
            "recents-list-id" to "🕒",
            "recently-active-friends-list-id" to "🟢",
            "nearby-friends-list-id" to "📍",
            "new-friends-list-id" to "👋",
            "sent" to "📤",
            "community-chat-list-id" to "🎓",
            "public-groups-id" to "🌐",
            "near-me" to "📍",
        )
    }

    private lateinit var selectAllController: SendToSelectAllController

    private val isListPickerViewModelCache = ConcurrentHashMap<Class<*>, Boolean>()
    private val fieldCache = ConcurrentHashMap<Pair<Class<*>, String>, Field?>()
    private val hookedPickerContextClasses = ConcurrentHashMap<Class<*>, Boolean>()

    private val friendsFeedObjects = Collections.synchronizedSet(
        Collections.newSetFromMap(WeakHashMap<Any, Boolean>())
    )
    private val friendsFeedHandles = Collections.synchronizedSet(HashSet<Long>())

    private val firstSeenOrder = ConcurrentHashMap<String, Int>()
    private var nextSeenIndex = 0

    private val pendingCreateIsFriendsFeed = ThreadLocal<Boolean?>()

    @Volatile
    private var cachedItemModelClass: Class<*>? = null

    @Volatile
    private var cachedIconClass: Class<*>? = null

    @Volatile
    private var pickerViewFieldOnController: Field? = null

    @Volatile
    private var pickerContextFieldOnController: Field? = null

    @Volatile
    private var activeSendToControllerRef: WeakReference<Any>? = null

    @Volatile
    private var activeSendToPickerViewRef: WeakReference<View>? = null

    @Volatile
    private var activeSendToPickerHostRef: WeakReference<Any>? = null

    @Volatile
    private var activeSendToViewModelRef: WeakReference<Any>? = null

    @Volatile
    private var isSelectAllActive = false

    @Volatile
    private var isSelectAllPillSelected = false

    @Volatile
    private var lastTappedRealPill = false

    @Volatile
    private var selectedRecipientCount = 0

    @Volatile
    private var lastSelectAllTriggerMs = 0L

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

    override fun init() {
        val oldStyleEnabled = context.config.userInterface.oldStyleFriendShortcuts.get()
        val selectAllEnabled = context.config.userInterface.sendToSelectAllShortcut.get()
        if (!oldStyleEnabled && !selectAllEnabled) return

        selectAllController = SendToSelectAllController(context)
        if (selectAllEnabled) {
            selectAllController.warmLocalCacheAsync()
        }
        cachedIconClass = runCatching { findClass("com.snap.send_to_lists.SendToListPickerIcon") }.getOrNull()

        // Primary 100% DEX-verified anchor discovery from unobfuscated SendToFragment + SendToListPickerView
        hookViaSendToFragmentAnchor(oldStyleEnabled, selectAllEnabled)

        // Secondary Valdi hooks for resilience across all render/update paths
        hookNativeBridge(oldStyleEnabled, selectAllEnabled)
        hookValdiViewAndContextSetViewModel(oldStyleEnabled, selectAllEnabled)

        if (selectAllEnabled) {
            context.event.subscribe(AddViewEvent::class) { event ->
                if (event.viewClassName.contains("SendToListPicker", ignoreCase = true)) {
                    val pickerView = event.view
                    if (!friendsFeedObjects.contains(pickerView)) {
                        activeSendToPickerViewRef = WeakReference(pickerView)
                        pickerView.post {
                            runCatching {
                                val cc = pickerView.getValdiContext()?.componentContext?.get()
                                if (cc != null) {
                                    hookPickerContextClass(cc.javaClass)
                                }
                            }
                        }
                    }
                }
            }

            context.event.subscribe(BindViewEvent::class) { event ->
                selectAllController.observeBoundRow(event.view, event.prevModel)
            }
        }
    }

    // =========================================================================
    // PRIMARY ANCHOR DISCOVERY FROM SendToFragment (ZERO HARDCODED OBFUSCATION)
    // =========================================================================

    private fun hookViaSendToFragmentAnchor(oldStyleEnabled: Boolean, selectAllEnabled: Boolean) {
        val sendToFragmentClass = runCatching {
            findClass("com.snap.messaging.sendto.internal.SendToFragment")
        }.getOrNull()

        val pickerViewClass = runCatching {
            findClass("com.composer.send_to_lists.SendToListPickerView")
        }.getOrNull() ?: runCatching {
            findClass("com.snap.send_to_lists.SendToListPickerView")
        }.getOrNull()

        if (sendToFragmentClass == null) {
            context.log.warn("NativeFriendShortcuts: SendToFragment not found; relying on Valdi fallback hooks")
            return
        }

        // 0. Discover SendToPresenter (LqFg) from SendToFragment's declared fields at startup
        // so we can hook LqFg.s(SendToFragment) (SendTo:init) AND bypass LqFg.v0 client limit
        // in LqFg.onSelectionEvent(LnGg) before the user ever opens Send To.
        if (selectAllEnabled) {
            for (f in sendToFragmentClass.declaredFields) {
                if (Modifier.isStatic(f.modifiers)) continue
                val fType = f.type
                if (fType.isPrimitive || fType.isInterface || Modifier.isAbstract(fType.modifiers)) continue
                val fn = fType.name
                if (fn.startsWith("java.") || fn.startsWith("android.") || fn.startsWith("androidx.")) continue
                val hasOnSelEvent = fType.methods.any { m ->
                    m.name == "onSelectionEvent" &&
                        !Modifier.isStatic(m.modifiers) &&
                        m.parameterTypes.size == 1 &&
                        !m.parameterTypes[0].isPrimitive
                }
                if (hasOnSelEvent) {
                    selectAllController.installPresenterHooks(fType, sendToFragmentClass)
                    break
                }
            }
        }

        // 1. Discover ListPickerViewController (LsTa) field on SendToFragment
        var controllerFieldOnFragment: Field? = null
        var controllerClass: Class<*>? = null
        if (pickerViewClass != null) {
            for (f in sendToFragmentClass.declaredFields) {
                if (Modifier.isStatic(f.modifiers)) continue
                val fType = f.type
                if (fType.isPrimitive || fType.name.startsWith("java.") || fType.name.startsWith("android.")) continue
                val viewField = fType.declaredFields.firstOrNull { sub ->
                    !Modifier.isStatic(sub.modifiers) &&
                        (sub.type == pickerViewClass || sub.type.name.contains("SendToListPickerView"))
                }
                if (viewField != null) {
                    f.isAccessible = true
                    viewField.isAccessible = true
                    controllerFieldOnFragment = f
                    controllerClass = fType
                    pickerViewFieldOnController = viewField
                    break
                }
            }
        }

        // 2. Hook ListPickerViewController.R(LRDg) BEFORE & discover SendToListPickerContext (LTkd)
        if (controllerClass != null) {
            val renderMethod = controllerClass.declaredMethods.firstOrNull { m ->
                !Modifier.isStatic(m.modifiers) &&
                    m.parameterTypes.size == 1 &&
                    findField(m.parameterTypes[0], "_listModels") != null
            }

            if (renderMethod != null) {
                val vmClass = renderMethod.parameterTypes[0]
                findField(vmClass, "_listModels")?.let { listField ->
                    val argType = (listField.genericType as? ParameterizedType)?.actualTypeArguments?.firstOrNull() as? Class<*>
                    if (argType != null) cachedItemModelClass = argType
                }

                runCatching {
                    Hooker.hook(renderMethod, HookStage.BEFORE) { param ->
                        val controller = param.nullableThisObject<Any>()
                        val vm = param.argNullable<Any>(0) ?: return@hook

                        // Ensure SendToListPickerContext (LTkd) on this controller is hooked
                        if (selectAllEnabled && controller != null) {
                            pickerContextFieldOnController?.let { ctxField ->
                                runCatching { ctxField.get(controller) }.getOrNull()?.let { ctxObj ->
                                    hookPickerContextClass(ctxObj.javaClass)
                                }
                            }
                        }

                        val currentPickerView = controller?.let { ctrl ->
                            pickerViewFieldOnController?.let { vf ->
                                runCatching { vf.get(ctrl) as? View }.getOrNull()
                            }
                        }

                        classifyAndHandleViewModel(
                            viewModel = vm,
                            controllerObj = controller,
                            hostObj = currentPickerView,
                            nativeHandle = null,
                            oldStyleEnabled = oldStyleEnabled,
                            selectAllEnabled = selectAllEnabled
                        )
                    }
                    context.log.info("NativeFriendShortcuts: hooked ListPickerViewController ${controllerClass.name}.${renderMethod.name}(${vmClass.name})")
                }.onFailure {
                    context.log.error("NativeFriendShortcuts: failed hooking ListPickerViewController", it)
                }
            }

            // Discover & hook SendToListPickerContext (LTkd) class immediately at startup
            val ctxField = controllerClass.declaredFields.firstOrNull { f ->
                !Modifier.isStatic(f.modifiers) &&
                    f.type.methods.any { m -> m.name == "onPillSelected" && m.parameterTypes.size == 2 }
            }
            if (ctxField != null) {
                ctxField.isAccessible = true
                pickerContextFieldOnController = ctxField
                if (selectAllEnabled) {
                    hookPickerContextClass(ctxField.type)
                }
            }
        }

        // 3. Hook SendToFragment.onViewCreated (obfuscated K1(View, Bundle) in 13.80.0.51)
        if (selectAllEnabled) {
            val onViewCreatedMethod = sendToFragmentClass.declaredMethods.firstOrNull { m ->
                !Modifier.isStatic(m.modifiers) &&
                    m.returnType == Void.TYPE &&
                    m.parameterTypes.size == 2 &&
                    m.parameterTypes[0] == View::class.java &&
                    m.parameterTypes[1] == Bundle::class.java
            }
            if (onViewCreatedMethod != null) {
                runCatching {
                    Hooker.hook(onViewCreatedMethod, HookStage.AFTER) { param ->
                        val fragment = param.nullableThisObject<Any>() ?: return@hook
                        isSelectAllActive = false
                        isSelectAllPillSelected = false
                        lastTappedRealPill = false
                        selectedRecipientCount = 0
                        selectAllController.warmLocalCacheAsync()
                        selectAllController.attachSendToFragment(fragment)

                        controllerFieldOnFragment?.let { cf ->
                            runCatching { cf.get(fragment) }.getOrNull()?.let { ctrl ->
                                activeSendToControllerRef = WeakReference(ctrl)
                                pickerContextFieldOnController?.let { pcf ->
                                    runCatching { pcf.get(ctrl) }.getOrNull()?.let { ctxObj ->
                                        hookPickerContextClass(ctxObj.javaClass)
                                    }
                                }
                            }
                        }
                    }
                    context.log.info("NativeFriendShortcuts: hooked SendToFragment.${onViewCreatedMethod.name}(View, Bundle)")
                }.onFailure {
                    context.log.error("NativeFriendShortcuts: failed hooking SendToFragment", it)
                }
            }
        }
    }

    // =========================================================================
    // SECONDARY VALDI / NATIVEBRIDGE HOOKS
    // =========================================================================

    private fun hookNativeBridge(oldStyleEnabled: Boolean, selectAllEnabled: Boolean) {
        val nativeBridge = runCatching { Purrfect.classCache.nativeBridge }.getOrNull() ?: return

        runCatching {
            nativeBridge.hook("createContext", HookStage.BEFORE) { param ->
                val componentPath = param.argNullable<Any>(1) as? String ?: return@hook
                if (!componentPath.contains("SendToListPicker", ignoreCase = true)) return@hook

                val viewModel = param.argNullable<Any>(2)
                val componentContext = param.argNullable<Any>(3)
                if (selectAllEnabled && componentContext != null) {
                    hookPickerContextClass(componentContext.javaClass)
                }

                val isFriendsFeed = if (viewModel != null && isListPickerViewModel(viewModel)) {
                    classifyAndHandleViewModel(
                        viewModel = viewModel,
                        controllerObj = null,
                        hostObj = null,
                        nativeHandle = null,
                        oldStyleEnabled = oldStyleEnabled,
                        selectAllEnabled = selectAllEnabled
                    )
                } else {
                    null
                }
                pendingCreateIsFriendsFeed.set(isFriendsFeed)
            }

            nativeBridge.hook("createContext", HookStage.AFTER) { param ->
                val isFriendsFeed = pendingCreateIsFriendsFeed.get()
                pendingCreateIsFriendsFeed.remove()
                val componentPath = param.argNullable<Any>(1) as? String ?: return@hook
                if (!componentPath.contains("SendToListPicker", ignoreCase = true)) return@hook

                val created = param.getResult() ?: return@hook
                if (isFriendsFeed == true) {
                    markFriendsFeed(created, created as? Long)
                } else if (isFriendsFeed == false && selectAllEnabled) {
                    if (created !is Long) {
                        activeSendToPickerHostRef = WeakReference(created)
                    }
                }
            }
        }.onFailure {
            context.log.error("NativeFriendShortcuts: failed hooking NativeBridge.createContext", it)
        }

        for (methodName in listOf("setViewModel", "setViewModelUntyped")) {
            if (nativeBridge.declaredMethods.none { it.name == methodName }) continue
            runCatching {
                nativeBridge.hook(methodName, HookStage.BEFORE) { param ->
                    val vm = param.args().firstOrNull { it != null && isListPickerViewModel(it) } ?: return@hook
                    val handle = param.argNullable<Any>(0) as? Long
                    classifyAndHandleViewModel(
                        viewModel = vm,
                        controllerObj = null,
                        hostObj = null,
                        nativeHandle = handle,
                        oldStyleEnabled = oldStyleEnabled,
                        selectAllEnabled = selectAllEnabled
                    )
                }
            }.onFailure {
                context.log.error("NativeFriendShortcuts: failed hooking NativeBridge.$methodName", it)
            }
        }
    }

    private fun hookValdiViewAndContextSetViewModel(oldStyleEnabled: Boolean, selectAllEnabled: Boolean) {
        val candidateClassNames = listOf(
            "com.composer.send_to_lists.SendToListPickerView",
            "com.snap.valdi.views.ValdiGeneratedRootView",
            "com.snap.valdi.views.ValdiRootView",
            "com.snap.valdi.context.ValdiContext",
            "com.snap.composer.views.ComposerGeneratedRootView",
            "com.snap.composer.views.ComposerRootView",
            "com.snap.composer.context.ComposerContext"
        )

        val hookedClasses = HashSet<String>()
        for (className in candidateClassNames) {
            val clazz = runCatching { findClass(className) }.getOrNull() ?: continue
            if (clazz.isInterface || Modifier.isAbstract(clazz.modifiers)) continue
            if (!hookedClasses.add(clazz.name)) continue

            for (methodName in listOf("setViewModel", "setViewModelUntyped")) {
                if (clazz.methods.none { it.name == methodName && !Modifier.isAbstract(it.modifiers) }) continue
                runCatching {
                    clazz.hook(methodName, HookStage.BEFORE) { param ->
                        val vm = param.args().firstOrNull { it != null && isListPickerViewModel(it) } ?: return@hook
                        val host = param.nullableThisObject<Any>()
                        val isFriendsFeed = classifyAndHandleViewModel(
                            viewModel = vm,
                            controllerObj = null,
                            hostObj = host,
                            nativeHandle = null,
                            oldStyleEnabled = oldStyleEnabled,
                            selectAllEnabled = selectAllEnabled
                        )
                        if (!isFriendsFeed && selectAllEnabled && host != null) {
                            activeSendToPickerHostRef = WeakReference(host)
                            if (host is View) {
                                activeSendToPickerViewRef = WeakReference(host)
                                runCatching {
                                    host.getValdiContext()?.componentContext?.get()?.let { cc ->
                                        hookPickerContextClass(cc.javaClass)
                                    }
                                }
                            }
                        }
                    }
                }.onFailure {
                    context.log.warn("NativeFriendShortcuts: could not hook ${clazz.simpleName}.$methodName: ${it.message}")
                }
            }
        }
    }

    // =========================================================================
    // EXACT FRIENDS FEED vs SEND TO CLASSIFICATION (100% VERIFIED FROM 13.80 DEX)
    // =========================================================================

    private fun isListPickerViewModel(obj: Any): Boolean {
        val cls = obj.javaClass
        return isListPickerViewModelCache.computeIfAbsent(cls) {
            findField(cls, "_listModels") != null &&
                (findField(cls, "_enableV2UI") != null ||
                    findField(cls, "_forceLoadNewUI") != null ||
                    findField(cls, "_disableNewUISubheader") != null ||
                    findField(cls, "_enableAllChatsShortcut") != null)
        }
    }

    private fun markFriendsFeed(hostObj: Any?, nativeHandle: Long?) {
        if (hostObj != null) friendsFeedObjects.add(hostObj)
        if (nativeHandle != null && nativeHandle != 0L) friendsFeedHandles.add(nativeHandle)
    }

    /**
     * Verified against `LYg8.a` (Friends Feed) vs `LNGg`/`Lf8g` (Send To) in Snapchat 13.80.0.51:
     *  - Send To ALWAYS calls `vm.h()` (`_forceLoadNewUI = true`), `vm.c()` (`_disableNewUISubheader = true`),
     *    and `vm.i()` (`_includeTopPadding = false`), and leaves `_enableV2UI = null`.
     *  - Friends Feed ALWAYS calls `vm.g()` (`_enableV2UI = true`), `vm.d()` (`_enableAllChatsShortcut = true`),
     *    `vm.e()` (`_enableAllChatsWhenSelected = true`), and leaves `_forceLoadNewUI = null`,
     *    `_disableNewUISubheader = null`, `_includeTopPadding = null`.
     *
     * Returns `true` if Friends Feed, `false` if Send To.
     */
    private fun classifyAndHandleViewModel(
        viewModel: Any,
        controllerObj: Any?,
        hostObj: Any?,
        nativeHandle: Long?,
        oldStyleEnabled: Boolean,
        selectAllEnabled: Boolean
    ): Boolean {
        val listModels = readFieldValue(viewModel, "_listModels") as? List<*>
        if (cachedItemModelClass == null && listModels != null) {
            listModels.firstOrNull { it != null }?.let { cachedItemModelClass = it.javaClass }
        }

        val isKnownSendToController = controllerObj != null && activeSendToControllerRef?.get() === controllerObj
        val forceLoadNewUI = readFieldValue(viewModel, "_forceLoadNewUI") as? Boolean
        val disableNewUISubheader = readFieldValue(viewModel, "_disableNewUISubheader") as? Boolean
        val includeTopPadding = readFieldValue(viewModel, "_includeTopPadding") as? Boolean
        val hasSendToSignature = isKnownSendToController ||
            forceLoadNewUI == true ||
            disableNewUISubheader == true ||
            includeTopPadding == false

        val alreadyTaggedFriendsFeed = friendsFeedObjects.contains(viewModel) ||
            (controllerObj != null && friendsFeedObjects.contains(controllerObj)) ||
            (hostObj != null && friendsFeedObjects.contains(hostObj)) ||
            (nativeHandle != null && friendsFeedHandles.contains(nativeHandle))

        val enableV2Ui = readFieldValue(viewModel, "_enableV2UI") as? Boolean == true
        val enableAllChats = readFieldValue(viewModel, "_enableAllChatsShortcut") as? Boolean == true
        val enableAllChatsSelected = readFieldValue(viewModel, "_enableAllChatsWhenSelected") as? Boolean == true
        val hasFriendsFeedOnlyIds = listModels != null && hasFriendsFeedOnlyBuiltinIds(listModels)

        val isFriendsFeed = when {
            hasSendToSignature -> false
            alreadyTaggedFriendsFeed -> true
            enableV2Ui || enableAllChats || enableAllChatsSelected -> true
            hasFriendsFeedOnlyIds -> true
            else -> false
        }

        if (isFriendsFeed) {
            friendsFeedObjects.add(viewModel)
            if (controllerObj != null) friendsFeedObjects.add(controllerObj)
            markFriendsFeed(hostObj, nativeHandle)
            if (oldStyleEnabled) {
                transformFriendsFeedViewModel(viewModel)
            }
            return true
        }

        // Send To SendToListPickerV2
        if (selectAllEnabled) {
            activeSendToViewModelRef = WeakReference(viewModel)
            if (controllerObj != null) {
                activeSendToControllerRef = WeakReference(controllerObj)
            }
            if (hostObj != null) {
                activeSendToPickerHostRef = WeakReference(hostObj)
                if (hostObj is View) {
                    activeSendToPickerViewRef = WeakReference(hostObj)
                }
            }
            injectSendToSelectAllPill(viewModel)
        }
        return false
    }

    private fun hasFriendsFeedOnlyBuiltinIds(listModels: List<*>): Boolean {
        for (item in listModels) {
            if (item == null) continue
            val listId = (readFieldValue(item, "_listId") as? String)?.lowercase(Locale.US) ?: continue
            if (FRIENDS_FEED_ONLY_IDS.contains(listId) || ALL_CHATS_LIST_IDS.contains(listId)) {
                return true
            }
        }
        return false
    }

    // =========================================================================
    // FEATURE 1: OLD-STYLE FRIEND SHORTCUTS (100% NATIVE SendToListPickerV2)
    // =========================================================================

    private fun transformFriendsFeedViewModel(viewModel: Any) {
        // Force SendToListPickerV2.js into onRenderLegacyUI() -> classic individual rounded pills
        setBooleanField(viewModel, "_enableV2UI", false)
        setBooleanField(viewModel, "_enableNewUI", false)
        setBooleanField(viewModel, "_forceLoadNewUI", false)
        setBooleanField(viewModel, "_enableAllChatsShortcut", false)
        setBooleanField(viewModel, "_enableAllChatsWhenSelected", false)
        setBooleanField(viewModel, "_hideDivider", true)

        val rawList = readFieldValue(viewModel, "_listModels") as? List<*> ?: return
        val filtered = rawList.filterNotNull().filter { item ->
            val listId = (readFieldValue(item, "_listId") as? String)?.lowercase(Locale.US) ?: ""
            val name = (readFieldValue(item, "_name") as? String)?.trim()?.lowercase(Locale.US) ?: ""
            if (listId in ALL_CHATS_LIST_IDS) return@filter false
            if (name == "all" && !hasVisualIcon(item)) return@filter false
            true
        }

        for (item in filtered) {
            val id = readFieldValue(item, "_listId") as? String ?: continue
            firstSeenOrder.computeIfAbsent(id) { nextSeenIndex++ }
        }

        val sorted = filtered.sortedWith { a, b ->
            val (ga, ra) = getStaticRank(a)
            val (gb, rb) = getStaticRank(b)
            when {
                ga != gb -> ga.compareTo(gb)
                ra != rb -> ra.compareTo(rb)
                else -> {
                    val idA = readFieldValue(a, "_listId") as? String ?: ""
                    val idB = readFieldValue(b, "_listId") as? String ?: ""
                    idA.compareTo(idB)
                }
            }
        }

        for (item in sorted) {
            normalizeLegacyShortcutItem(item)
        }

        writeFieldValue(viewModel, "_listModels", ArrayList(sorted))
    }

    private fun getStaticRank(item: Any): Pair<Int, Int> {
        val id = readFieldValue(item, "_listId") as? String ?: ""
        val builtin = BUILTIN_STATIC_ORDER[id]
        if (builtin != null) return 0 to builtin
        val isContextual = readFieldValue(item, "_isContextual") as? Boolean == true
        val seen = firstSeenOrder[id] ?: Int.MAX_VALUE
        return (if (isContextual) 1 else 2) to seen
    }

    private fun hasVisualIcon(item: Any): Boolean {
        val icon = readFieldValue(item, "_icon")
        if (icon != null && iconHasEmojiOrImage(icon)) return true
        val leading = readFieldValue(item, "_leadingIcon")
        if (leading != null && iconHasEmojiOrImage(leading)) return true
        return false
    }

    private fun iconHasEmojiOrImage(icon: Any): Boolean {
        val emoji = readFieldValue(icon, "_emoji") as? String
        if (!emoji.isNullOrBlank()) return true
        val imageSrc = readFieldValue(icon, "_imageSrc") as? String
        return !imageSrc.isNullOrBlank()
    }

    private fun normalizeLegacyShortcutItem(item: Any) {
        val listId = readFieldValue(item, "_listId") as? String ?: ""
        var icon = readFieldValue(item, "_icon")
        val leadingIcon = readFieldValue(item, "_leadingIcon")

        if (icon == null || !iconHasEmojiOrImage(icon)) {
            val targetIcon = icon ?: createIconInstance(item, leadingIcon)
            if (targetIcon != null) {
                var filled = false
                if (leadingIcon != null) {
                    val leadEmoji = readFieldValue(leadingIcon, "_emoji") as? String
                    val leadImg = readFieldValue(leadingIcon, "_imageSrc") as? String
                    if (!leadEmoji.isNullOrBlank()) {
                        writeFieldValue(targetIcon, "_emoji", leadEmoji)
                        filled = true
                    }
                    if (!leadImg.isNullOrBlank()) {
                        writeFieldValue(targetIcon, "_imageSrc", leadImg)
                        filled = true
                    }
                }
                if (!filled) {
                    val itemNameLower = (readFieldValue(item, "_name") as? String)?.trim()?.lowercase(Locale.US) ?: ""
                    val fallbackEmoji = CLASSIC_FALLBACK_EMOJIS[listId] ?: when {
                        itemNameLower.contains("best friend") -> "💛"
                        itemNameLower.contains("streak") -> "🔥"
                        itemNameLower.contains("call") -> "📞"
                        itemNameLower.contains("birthday") -> "🎂"
                        itemNameLower.contains("unread") -> "💬"
                        itemNameLower.contains("unreplied") -> "↩️"
                        itemNameLower.contains("group") -> "👥"
                        itemNameLower.contains("stor") -> "📖"
                        itemNameLower == "my ai" -> "🤖"
                        itemNameLower.contains("recent") -> "🕒"
                        itemNameLower.contains("nearby") -> "📍"
                        else -> null
                    }
                    if (fallbackEmoji != null) {
                        writeFieldValue(targetIcon, "_emoji", fallbackEmoji)
                        filled = true
                    }
                }
                if (filled && icon == null) {
                    writeFieldValue(item, "_icon", targetIcon)
                }
                icon = targetIcon
            }
        }

        // Legacy ShortcutButton hides title when _isContextual == false -> classic compact icon-only rounded pills
        if (icon != null && iconHasEmojiOrImage(icon)) {
            setBooleanField(item, "_isContextual", false)
        }
    }

    private fun createIconInstance(item: Any, templateIcon: Any?): Any? {
        val iconClass = templateIcon?.javaClass
            ?: cachedIconClass
            ?: findField(item.javaClass, "_icon")?.type
            ?: findField(item.javaClass, "_leadingIcon")?.type
            ?: runCatching { findClass("com.snap.send_to_lists.SendToListPickerIcon") }.getOrNull()
            ?: return null
        cachedIconClass = iconClass
        return runCatching {
            val noArg = iconClass.getDeclaredConstructor().apply { isAccessible = true }
            noArg.newInstance()
        }.getOrNull() ?: allocateObject(iconClass)
    }

    // =========================================================================
    // FEATURE 2: SEND TO SCREEN NATIVE 'SELECT ALL' SHORTCUT
    // =========================================================================

    private fun injectSendToSelectAllPill(viewModel: Any) {
        val listField = findField(viewModel.javaClass, "_listModels") ?: return
        val existingList = (readFieldValue(viewModel, "_listModels") as? List<*>) ?: emptyList<Any>()

        val title = if (isSelectAllActive && selectedRecipientCount > 0) {
            selectedRecipientCount.toString()
        } else {
            "All"
        }
        val emoji = if (isSelectAllActive) "✅" else "⚡"

        val cleaned = ArrayList<Any>(existingList.size + 1)
        var templateItem: Any? = null
        for (item in existingList) {
            if (item == null) continue
            val id = readFieldValue(item, "_listId") as? String
            if (id == SELECT_ALL_LIST_ID) continue
            if (templateItem == null) {
                templateItem = item
                cachedItemModelClass = item.javaClass
            }
            cleaned.add(item)
        }

        val selectAllItem = buildSelectAllItemModel(listField, templateItem, title, emoji) ?: return
        val updated = ArrayList<Any>(cleaned.size + 1)
        updated.add(selectAllItem)
        updated.addAll(cleaned)
        writeFieldValue(viewModel, "_listModels", updated)

        // Ensure SendToListPickerV2 renders even if user has 0 custom shortcuts
        setBooleanField(viewModel, "_forceLoadNewUI", true)
    }

    private fun buildSelectAllItemModel(
        listField: Field,
        templateItem: Any?,
        title: String,
        emoji: String
    ): Any? {
        val itemClass = templateItem?.javaClass
            ?: cachedItemModelClass
            ?: ((listField.genericType as? ParameterizedType)?.actualTypeArguments?.firstOrNull() as? Class<*>)
            ?: return null

        val instance = allocateObject(itemClass) ?: return null
        writeFieldValue(instance, "_listId", SELECT_ALL_LIST_ID)
        writeFieldValue(instance, "_name", title)
        // _isContextual = true shows label "All" alongside emoji in Legacy UI AND works in V2 UI
        setBooleanField(instance, "_isContextual", true)
        writeFieldValue(instance, "_description", null)
        writeFieldValue(instance, "_badgeCount", null)
        setBooleanField(instance, "_showSolidBadge", false)
        writeFieldValue(instance, "_sectionTitle", null)

        val templateIcon = templateItem?.let { readFieldValue(it, "_icon") ?: readFieldValue(it, "_leadingIcon") }

        // Populate BOTH _icon (ShortcutButton / Legacy UI) AND _leadingIcon (ShortcutButtonV2 / V2 UI)
        val icon = createIconInstance(instance, templateIcon)
        if (icon != null) {
            writeFieldValue(icon, "_emoji", emoji)
            writeFieldValue(icon, "_imageSrc", null)
            writeFieldValue(icon, "_userId", null)
            writeFieldValue(instance, "_icon", icon)
        }
        val leadingIcon = createIconInstance(instance, templateIcon)
        if (leadingIcon != null) {
            writeFieldValue(leadingIcon, "_emoji", emoji)
            writeFieldValue(leadingIcon, "_imageSrc", null)
            writeFieldValue(leadingIcon, "_userId", null)
            writeFieldValue(instance, "_leadingIcon", leadingIcon)
        }

        return instance
    }

    /**
     * Hooks `SendToListPickerContext` (`LTkd`) methods verified in 13.80.0.51 DEX:
     *  - `onPillSelected(String? listId, String? name)`
     *  - `onPillSelectedDoubleTap(String? listId, String? name)`
     *  - `onPillLongPressed(boolean isContextual, String? listId, String? name)`
     *  - `onResetPicker()`
     */
    private fun hookPickerContextClass(ctxClass: Class<*>) {
        if (ctxClass.isInterface || Modifier.isAbstract(ctxClass.modifiers)) return
        if (hookedPickerContextClasses.containsKey(ctxClass)) return

        var hookedAny = false
        for (method in ctxClass.methods) {
            if (method.declaringClass == Any::class.java ||
                Modifier.isStatic(method.modifiers) ||
                Modifier.isAbstract(method.modifiers)
            ) continue
            when (method.name) {
                "onPillSelected" -> {
                    if (method.parameterTypes.size == 2) {
                        runCatching {
                            Hooker.hook(method, HookStage.BEFORE) { param ->
                                val listId = param.argNullable<String>(0)
                                when {
                                    listId == SELECT_ALL_LIST_ID -> {
                                        // Tap on our Select All pill (either select or toggle off if JS reset selection)
                                        param.setResult(null)
                                        lastTappedRealPill = false
                                        onSelectAllPillTapped()
                                    }
                                    listId == null && !lastTappedRealPill && (isSelectAllPillSelected || isSelectAllActive) -> {
                                        // 2nd tap on our already-selected pill (JS sends onPillSelected(undefined, undefined))
                                        param.setResult(null)
                                        onSelectAllPillTapped()
                                    }
                                    else -> {
                                        // Real shortcut pill tapped or cleared
                                        lastTappedRealPill = listId != null
                                        isSelectAllPillSelected = false
                                    }
                                }
                            }
                            hookedAny = true
                        }
                    }
                }
                "onPillSelectedDoubleTap" -> {
                    if (method.parameterTypes.size == 2) {
                        runCatching {
                            Hooker.hook(method, HookStage.BEFORE) { param ->
                                val listId = param.argNullable<String>(0)
                                if (listId == SELECT_ALL_LIST_ID) {
                                    param.setResult(null)
                                    lastTappedRealPill = false
                                    onSelectAllPillTapped()
                                }
                            }
                            hookedAny = true
                        }
                    }
                }
                "onPillLongPressed" -> {
                    if (method.parameterTypes.size == 3) {
                        runCatching {
                            Hooker.hook(method, HookStage.BEFORE) { param ->
                                val listId = param.argNullable<String>(1)
                                if (listId == SELECT_ALL_LIST_ID) {
                                    param.setResult(null)
                                }
                            }
                            hookedAny = true
                        }
                    }
                }
                "onResetPicker" -> {
                    if (method.parameterTypes.isEmpty()) {
                        runCatching {
                            Hooker.hook(method, HookStage.BEFORE) { _ ->
                                if (!isSelectAllActive) {
                                    isSelectAllPillSelected = false
                                }
                            }
                            hookedAny = true
                        }
                    }
                }
            }
        }

        if (hookedAny) {
            hookedPickerContextClasses[ctxClass] = true
            context.log.info("NativeFriendShortcuts: hooked SendToListPickerContext callbacks on ${ctxClass.name}")
        }
    }

    private fun onSelectAllPillTapped() {
        val now = SystemClock.uptimeMillis()
        if (now - lastSelectAllTriggerMs < SELECT_ALL_DEBOUNCE_MS) return
        lastSelectAllTriggerMs = now

        val desiredSelect = !isSelectAllActive

        context.runOnUiThread {
            runCatching {
                val anchorView = activeSendToPickerViewRef?.get() ?: activeSendToControllerRef?.get()?.let { ctrl ->
                    pickerViewFieldOnController?.let { vf -> runCatching { vf.get(ctrl) as? View }.getOrNull() }
                }
                val result = selectAllController.setSelectAll(anchorView, select = desiredSelect)
                if (desiredSelect) {
                    if (result.selectedCount > 0 || result.toggledCount > 0) {
                        isSelectAllActive = true
                        isSelectAllPillSelected = true
                        selectedRecipientCount = result.selectedCount.coerceAtLeast(result.toggledCount)
                    } else {
                        isSelectAllActive = false
                        isSelectAllPillSelected = false
                        selectedRecipientCount = 0
                        context.log.warn(
                            "NativeFriendShortcuts: Select All found 0 eligible recipients (rvFound=${result.foundRecyclerView})"
                        )
                    }
                } else {
                    isSelectAllActive = false
                    isSelectAllPillSelected = false
                    selectedRecipientCount = 0
                }
                refreshSendToPickerViewModel()
            }.onFailure {
                context.log.error("NativeFriendShortcuts: Select All toggle failed", it)
            }
        }
    }

    private fun refreshSendToPickerViewModel() {
        val vm = activeSendToViewModelRef?.get() ?: return
        injectSendToSelectAllPill(vm)

        val pickerView = activeSendToPickerViewRef?.get() ?: activeSendToControllerRef?.get()?.let { ctrl ->
            pickerViewFieldOnController?.let { vf -> runCatching { vf.get(ctrl) as? View }.getOrNull() }
        }
        val host: Any = pickerView ?: activeSendToPickerHostRef?.get() ?: return

        runCatching {
            val method = host.javaClass.methods.firstOrNull { m ->
                (m.name == "setViewModel" || m.name == "setViewModelUntyped") &&
                    m.parameterTypes.size == 1 &&
                    m.parameterTypes[0].isAssignableFrom(vm.javaClass)
            } ?: host.javaClass.methods.firstOrNull { m ->
                (m.name == "setViewModel" || m.name == "setViewModelUntyped") &&
                    m.parameterTypes.size == 1
            }
            method?.invoke(host, vm)
        }.onFailure {
            context.log.warn("NativeFriendShortcuts: failed refreshing picker viewModel: ${it.message}")
        }
    }

    // =========================================================================
    // REFLECTION UTILITIES
    // =========================================================================

    private fun allocateObject(clazz: Class<*>): Any? {
        runCatching {
            val unsafe = unsafeInstance
            val alloc = unsafeAllocateMethod
            if (unsafe != null && alloc != null) {
                return alloc.invoke(unsafe, clazz)
            }
        }
        runCatching {
            val ctor = clazz.declaredConstructors.minByOrNull { it.parameterTypes.size } ?: return null
            ctor.isAccessible = true
            val args = ctor.parameterTypes.map { type ->
                when {
                    type == Boolean::class.javaPrimitiveType || type == java.lang.Boolean::class.java -> false
                    type == Int::class.javaPrimitiveType || type == Integer::class.java -> 0
                    type == Long::class.javaPrimitiveType || type == java.lang.Long::class.java -> 0L
                    type == Double::class.javaPrimitiveType || type == java.lang.Double::class.java -> 0.0
                    type == Float::class.javaPrimitiveType || type == java.lang.Float::class.java -> 0f
                    type == String::class.java -> ""
                    List::class.java.isAssignableFrom(type) -> emptyList<Any>()
                    else -> null
                }
            }.toTypedArray()
            return ctor.newInstance(*args)
        }
        return null
    }

    private fun findField(clazz: Class<*>, name: String): Field? {
        return fieldCache.computeIfAbsent(clazz to name) {
            var cur: Class<*>? = clazz
            while (cur != null && cur != Any::class.java) {
                runCatching {
                    return@computeIfAbsent cur!!.getDeclaredField(name).apply { isAccessible = true }
                }
                cur = cur.superclass
            }
            null
        }
    }

    private fun readFieldValue(target: Any, name: String): Any? {
        val field = findField(target.javaClass, name) ?: return null
        return runCatching { field.get(target) }.getOrNull()
    }

    private fun writeFieldValue(target: Any, name: String, value: Any?) {
        val field = findField(target.javaClass, name) ?: return
        runCatching { field.set(target, value) }
    }

    private fun setBooleanField(target: Any, name: String, value: Boolean) {
        val field = findField(target.javaClass, name) ?: return
        if (field.type == Boolean::class.javaPrimitiveType || field.type == java.lang.Boolean::class.java) {
            runCatching { field.set(target, value) }
        }
    }
}
