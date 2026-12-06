package me.eternal.purrfect.core.features.impl.tweaks

import android.app.Notification
import android.app.NotificationManager
import com.google.gson.JsonObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import me.eternal.purrfect.common.data.ContentType
import me.eternal.purrfect.common.data.MessagingRuleType
import me.eternal.purrfect.core.event.events.impl.ConversationUpdateEvent
import me.eternal.purrfect.core.event.events.impl.NetworkApiRequestEvent
import me.eternal.purrfect.core.event.events.impl.SendMessageWithContentEvent
import me.eternal.purrfect.core.features.MessagingRuleFeature
import me.eternal.purrfect.core.features.impl.messaging.Messaging
import me.eternal.purrfect.core.util.hook.HookStage
import me.eternal.purrfect.core.util.hook.YukiHookCompat
import me.eternal.purrfect.core.util.hook.findRestrictedMethod
import me.eternal.purrfect.core.util.hook.hook
import me.eternal.purrfect.core.util.ktx.getObjectFieldOrNull
import me.eternal.purrfect.core.wrapper.impl.ConversationManager
import me.eternal.purrfect.core.wrapper.impl.SnapUUID
import me.eternal.purrfect.mapper.impl.CallbackMapper
import java.io.InputStreamReader
import java.util.ArrayDeque
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume

class LockRetentionMode : MessagingRuleFeature(
    "Lock Disappear Rule",
    MessagingRuleType.LOCK_RETENTION_MODE
) {
    companion object {
        private const val RETENTION_AFTER_VIEWING_SECONDS = 0L
        private const val RETENTION_24_HOURS_SECONDS = 86_400L
        private const val RETENTION_7_DAYS_SECONDS = 604_800L

        private const val REVERT_DEBOUNCE_DELAY_MS = 350L
        private const val PER_CONVERSATION_COOLDOWN_MS = 5_000L
        private const val BURST_WINDOW_MS = 60_000L
        private const val MAX_REVERTS_PER_WINDOW = 5
        private const val BURST_BACKOFF_MS = 60_000L

        private const val POLICY_FRESHNESS_MS = 15_000L
        private const val PRE_SEND_FETCH_TIMEOUT_MS = 1_800L
        private const val PRE_SEND_UPDATE_TIMEOUT_MS = 2_500L
        private const val NEW_FRIEND_CONV_DELAY_MS = 1_200L
    }

    private data class ConversationPolicySnapshot(
        val unlocked: Boolean,
        val retentionPolicy: Any?,
        val retentionMatches: Boolean,
        val snapViewingMatches: Boolean,
        val observedAtMs: Long
    )

    @OptIn(ExperimentalCoroutinesApi::class)
    private val revertDispatcher = Dispatchers.IO.limitedParallelism(1)

    private val isInternalRevertCall = ThreadLocal.withInitial { false }
    @Volatile
    private var capturedUpdateSource: Any? = null

    private val inFlightConversations = ConcurrentHashMap.newKeySet<String>()
    private val lastRevertAttemptMs = ConcurrentHashMap<String, Long>()
    private val revertHistory = ConcurrentHashMap<String, ArrayDeque<Long>>()
    private val backoffUntilMs = ConcurrentHashMap<String, Long>()
    private val knownConversationStates = ConcurrentHashMap<String, ConversationPolicySnapshot>()

    private val knownFriendUserIds = ConcurrentHashMap.newKeySet<String>()
    @Volatile
    private var friendBaselineInitialized = false

    private val config get() = context.config.messaging.lockRetentionMode

    override fun canUseRule(conversationId: String): Boolean {
        if (config.globalState != true) return false
        return super.canUseRule(conversationId)
    }

    private fun currentTargetMode(): String = config.targetMode.getNullable() ?: "after_viewing"
    private fun currentSnapViewingPolicy(): String = config.snapViewingPolicy.getNullable() ?: "disabled"

    private fun targetRetentionSeconds(targetMode: String): Long = when (targetMode) {
        "24_hours" -> RETENTION_24_HOURS_SECONDS
        "7_days" -> RETENTION_7_DAYS_SECONDS
        else -> RETENTION_AFTER_VIEWING_SECONDS
    }

    private fun isPolicyMatchingTarget(retentionPolicy: Any, targetMode: String): Boolean {
        val infiniteMode = retentionPolicy.getObjectFieldOrNull("mInfiniteMode") as? Boolean ?: false
        val readRetentionSeconds = (retentionPolicy.getObjectFieldOrNull("mReadRetentionTimeSeconds") as? Number)?.toLong()
            ?: return true
        if (infiniteMode) return false
        return readRetentionSeconds == targetRetentionSeconds(targetMode)
    }

    private fun isRequestedRetentionMatchingTarget(modeOrPolicy: Any?, targetMode: String): Boolean {
        if (modeOrPolicy == null) return true
        if (modeOrPolicy.javaClass.isEnum) {
            val normalized = modeOrPolicy.toString().uppercase().replace("_", "")
            val expectedNames = when (targetMode) {
                "24_hours" -> setOf("TWENTYFOURHOURS", "TWENTYFOURHOURSAFTERVIEWING", "24HOURS")
                "7_days" -> setOf("SEVENDAYS", "SEVENDAYSAFTERVIEWING", "7DAYS")
                else -> setOf("IMMEDIATE", "AFTERVIEWING", "DELETEAFTERVIEWING", "VIEWONCE")
            }
            return normalized in expectedNames
        }
        return isPolicyMatchingTarget(modeOrPolicy, targetMode)
    }

    private fun isSnapViewingPolicyMatchingTarget(conversation: Any, targetViewingPolicy: String): Boolean {
        if (targetViewingPolicy == "disabled") return true
        val currentPolicy = conversation.getObjectFieldOrNull("mSnapPostOpenViewingPolicy") ?: return true
        return isRequestedSnapViewingMatchingTarget(currentPolicy, targetViewingPolicy)
    }

    private fun isRequestedSnapViewingMatchingTarget(policyArg: Any?, targetViewingPolicy: String): Boolean {
        if (targetViewingPolicy == "disabled" || policyArg == null) return true
        val normalized = policyArg.toString().uppercase().replace("_", "")
        val expected = when (targetViewingPolicy) {
            "media" -> setOf("MEDIA", "KEEPINCHAT", "UNLIMITED")
            else -> setOf("ENVELOPE", "STANDARD", "AFTERVIEWING")
        }
        return normalized in expected
    }

    private fun isConversationUnlocked(conversation: Any): Boolean {
        val lockedState = conversation.getObjectFieldOrNull("mLockedState")?.toString() ?: return true
        return lockedState.equals("UNLOCKED", ignoreCase = true)
    }

    private fun recordConversationSnapshot(conversationId: String, conversation: Any): ConversationPolicySnapshot {
        val unlocked = isConversationUnlocked(conversation)
        val retentionPolicy = conversation.getObjectFieldOrNull("mRetentionPolicy")
        val targetMode = currentTargetMode()
        val targetViewingPolicy = currentSnapViewingPolicy()
        val retentionMatches = retentionPolicy?.let { isPolicyMatchingTarget(it, targetMode) } ?: true
        val snapViewingMatches = isSnapViewingPolicyMatchingTarget(conversation, targetViewingPolicy)
        val snapshot = ConversationPolicySnapshot(
            unlocked = unlocked,
            retentionPolicy = retentionPolicy,
            retentionMatches = retentionMatches,
            snapViewingMatches = snapViewingMatches,
            observedAtMs = System.currentTimeMillis()
        )
        knownConversationStates[conversationId] = snapshot
        return snapshot
    }

    private fun isInBurstBackoff(conversationId: String): Boolean {
        val backoffUntil = backoffUntilMs[conversationId] ?: 0L
        return System.currentTimeMillis() < backoffUntil
    }

    private fun recordRevertAttemptOrBackoff(conversationId: String): Boolean {
        val now = System.currentTimeMillis()
        val history = revertHistory.computeIfAbsent(conversationId) { ArrayDeque() }
        val exceedsBurstLimit = synchronized(history) {
            while (history.isNotEmpty() && now - history.first() > BURST_WINDOW_MS) {
                history.removeFirst()
            }
            if (history.size >= MAX_REVERTS_PER_WINDOW) {
                true
            } else {
                history.addLast(now)
                false
            }
        }
        if (exceedsBurstLimit) {
            backoffUntilMs[conversationId] = now + BURST_BACKOFF_MS
            context.log.warn(
                "LockRetentionMode: Too many retention reverts for $conversationId in 60s; backing off for 60s"
            )
            return false
        }
        lastRevertAttemptMs[conversationId] = now
        return true
    }

    private suspend fun suspendUpdateRetention(
        conversationManager: ConversationManager,
        conversationId: String,
        targetMode: String,
        currentRetentionPolicy: Any?
    ): Boolean = withTimeoutOrNull(PRE_SEND_UPDATE_TIMEOUT_MS) {
        suspendCancellableCoroutine { cont ->
            isInternalRevertCall.set(true)
            try {
                conversationManager.updateConversationRetentionMode(
                    conversationId = conversationId,
                    modeKey = targetMode,
                    preferredUpdateSource = capturedUpdateSource,
                    currentRetentionPolicy = currentRetentionPolicy
                ) { error ->
                    if (error != null) {
                        context.log.warn(
                            "LockRetentionMode: Failed to set retention for $conversationId to $targetMode: $error"
                        )
                    } else {
                        knownConversationStates[conversationId]?.let { existing ->
                            knownConversationStates[conversationId] = existing.copy(
                                retentionMatches = true,
                                observedAtMs = System.currentTimeMillis()
                            )
                        }
                    }
                    if (cont.isActive) cont.resume(error == null)
                }
            } catch (t: Throwable) {
                context.log.error("LockRetentionMode: Exception setting retention for $conversationId", t)
                if (cont.isActive) cont.resume(false)
            } finally {
                isInternalRevertCall.set(false)
            }
        }
    } ?: false

    private suspend fun suspendUpdateSnapViewingPolicy(
        conversationManager: ConversationManager,
        conversationId: String,
        targetViewingPolicy: String
    ): Boolean = withTimeoutOrNull(PRE_SEND_UPDATE_TIMEOUT_MS) {
        suspendCancellableCoroutine { cont ->
            isInternalRevertCall.set(true)
            try {
                conversationManager.setSnapPostOpenViewingPolicy(
                    conversationId = conversationId,
                    policyKey = targetViewingPolicy
                ) { error ->
                    if (error != null) {
                        context.log.warn(
                            "LockRetentionMode: Failed to set Snap viewing policy for $conversationId to $targetViewingPolicy: $error"
                        )
                    } else {
                        knownConversationStates[conversationId]?.let { existing ->
                            knownConversationStates[conversationId] = existing.copy(
                                snapViewingMatches = true,
                                observedAtMs = System.currentTimeMillis()
                            )
                        }
                    }
                    if (cont.isActive) cont.resume(error == null)
                }
            } catch (t: Throwable) {
                context.log.error("LockRetentionMode: Exception setting Snap viewing policy for $conversationId", t)
                if (cont.isActive) cont.resume(false)
            } finally {
                isInternalRevertCall.set(false)
            }
        }
    } ?: false

    private suspend fun suspendFetchConversation(
        conversationManager: ConversationManager,
        conversationId: String
    ): Any? = withTimeoutOrNull(PRE_SEND_FETCH_TIMEOUT_MS) {
        suspendCancellableCoroutine { cont ->
            runCatching {
                conversationManager.fetchConversation(
                    conversationId = conversationId,
                    onSuccess = { conversation ->
                        if (cont.isActive) cont.resume(conversation)
                    },
                    onError = {
                        if (cont.isActive) cont.resume(null)
                    }
                )
            }.onFailure {
                if (cont.isActive) cont.resume(null)
            }
        }
    }

    private suspend fun enforceSnapshotNow(
        conversationManager: ConversationManager,
        conversationId: String,
        snapshot: ConversationPolicySnapshot,
        source: String
    ) {
        if (!snapshot.unlocked) return
        val targetMode = currentTargetMode()
        val targetViewingPolicy = currentSnapViewingPolicy()
        val fixRetention = !snapshot.retentionMatches
        val fixViewing = targetViewingPolicy != "disabled" && !snapshot.snapViewingMatches
        if (!fixRetention && !fixViewing) return
        if (isInBurstBackoff(conversationId)) return
        if (!recordRevertAttemptOrBackoff(conversationId)) return

        if (fixRetention) {
            val ok = suspendUpdateRetention(
                conversationManager = conversationManager,
                conversationId = conversationId,
                targetMode = targetMode,
                currentRetentionPolicy = snapshot.retentionPolicy
            )
            if (ok) {
                context.log.verbose(
                    "LockRetentionMode: Enforced retention $targetMode for $conversationId ($source)"
                )
            }
        }
        if (fixViewing) {
            val ok = suspendUpdateSnapViewingPolicy(
                conversationManager = conversationManager,
                conversationId = conversationId,
                targetViewingPolicy = targetViewingPolicy
            )
            if (ok) {
                context.log.verbose(
                    "LockRetentionMode: Enforced Snap viewing policy $targetViewingPolicy for $conversationId ($source)"
                )
            }
        }
    }

    private fun inspectConversationAndEnforce(
        conversationId: String?,
        conversation: Any?,
        source: String
    ) {
        if (conversation == null) return
        val resolvedId = conversationId
            ?: conversation.getObjectFieldOrNull("mConversationId")?.let { SnapUUID(it).toString() }
            ?: return

        val snapshot = recordConversationSnapshot(resolvedId, conversation)

        if (!canUseRule(resolvedId)) return
        if (!snapshot.unlocked) return
        if (snapshot.retentionMatches && snapshot.snapViewingMatches) return

        scheduleAutoRevert(resolvedId, snapshot, source)
    }

    private fun scheduleAutoRevert(
        conversationId: String,
        snapshot: ConversationPolicySnapshot,
        source: String
    ) {
        val now = System.currentTimeMillis()
        if (isInBurstBackoff(conversationId)) return

        val lastAttempt = lastRevertAttemptMs[conversationId] ?: 0L
        if (now - lastAttempt < PER_CONVERSATION_COOLDOWN_MS) return

        if (!inFlightConversations.add(conversationId)) return

        context.coroutineScope.launch(revertDispatcher) {
            try {
                // Defer slightly so Arroyo finishes committing the incoming conversation update before calling back into JNI
                delay(REVERT_DEBOUNCE_DELAY_MS)
                if (!canUseRule(conversationId)) return@launch
                val conversationManager = context.feature(Messaging::class).conversationManager ?: return@launch
                enforceSnapshotNow(conversationManager, conversationId, snapshot, source)
            } catch (t: Throwable) {
                context.log.error(
                    "LockRetentionMode: Exception while reverting retention for $conversationId ($source)",
                    t
                )
            } finally {
                inFlightConversations.remove(conversationId)
            }
        }
    }

    private fun rejectLocalCallback(callbackArg: Any?) {
        if (callbackArg == null) return
        val onErrorInvoked = runCatching {
            val onErrorMethod = callbackArg.javaClass.methods.firstOrNull {
                it.name == "onError" && it.parameterCount == 1
            } ?: return@runCatching false
            val paramType = onErrorMethod.parameterTypes[0]
            if (!paramType.isEnum) return@runCatching false
            val constants = paramType.enumConstants ?: return@runCatching false
            val errorStatus = constants.firstOrNull {
                val name = it.toString().uppercase()
                name.contains("CANCELED") || name.contains("FAIL") || name.contains("ERROR")
            } ?: constants.firstOrNull() ?: return@runCatching false
            onErrorMethod.invoke(callbackArg, errorStatus)
            true
        }.getOrDefault(false)

        if (!onErrorInvoked) {
            runCatching {
                callbackArg.javaClass.methods.firstOrNull {
                    it.name == "onSuccess" && it.parameterCount == 0
                }?.invoke(callbackArg)
            }
        }
    }

    private fun hookOutboundRetentionUpdates() {
        val conversationManagerClass = context.classCache.conversationManager
        val retentionMethodNames = listOf("updateConversationRetentionMode", "updateConversationRetentionPolicy")

        fun hasMethodInHierarchy(methodName: String): Boolean {
            return sequence {
                var current: Class<*>? = conversationManagerClass
                while (current != null && current != Any::class.java && current != Object::class.java) {
                    yield(current)
                    current = current.superclass
                }
            }.flatMap { it.declaredMethods.asSequence() }
                .any { it.name == methodName }
        }

        retentionMethodNames.forEach { methodName ->
            if (!hasMethodInHierarchy(methodName)) return@forEach

            runCatching {
                conversationManagerClass.hook(methodName, HookStage.BEFORE) { param ->
                    if (isInternalRevertCall.get() == true) return@hook

                    val args = param.args()
                    args.firstOrNull {
                        it != null && it.javaClass.name.endsWith("ConversationRetentionPolicyUpdateSource")
                    }?.let { capturedUpdateSource = it }

                    if (!config.blockLocalChanges.get()) return@hook

                    val uuidArg = args.firstOrNull {
                        it != null && context.classCache.snapUUID.isInstance(it)
                    } ?: return@hook
                    val conversationId = SnapUUID(uuidArg).toString()
                    if (!canUseRule(conversationId)) return@hook

                    val modeOrPolicyArg = args.firstOrNull { arg ->
                        arg != null && (
                            arg.javaClass.name.endsWith("ConversationRetentionMode") ||
                                arg.javaClass.name.endsWith("ConversationRetentionPolicy")
                            )
                    }
                    val targetMode = currentTargetMode()
                    if (isRequestedRetentionMatchingTarget(modeOrPolicyArg, targetMode)) return@hook

                    rejectLocalCallback(args.lastOrNull())
                    param.setResult(null)
                    context.log.verbose(
                        "LockRetentionMode: Blocked local retention change for $conversationId (locked to $targetMode)"
                    )
                }
            }.onFailure {
                context.log.warn("LockRetentionMode: Failed to hook $methodName: ${it.message}")
            }
        }

        if (hasMethodInHierarchy("setSnapPostOpenViewingPolicy")) {
            runCatching {
                conversationManagerClass.hook("setSnapPostOpenViewingPolicy", HookStage.BEFORE) { param ->
                    if (isInternalRevertCall.get() == true) return@hook
                    if (!config.blockLocalChanges.get()) return@hook

                    val targetViewingPolicy = currentSnapViewingPolicy()
                    if (targetViewingPolicy == "disabled") return@hook

                    val args = param.args()
                    val uuidArg = args.firstOrNull {
                        it != null && context.classCache.snapUUID.isInstance(it)
                    } ?: return@hook
                    val conversationId = SnapUUID(uuidArg).toString()
                    if (!canUseRule(conversationId)) return@hook

                    val viewingArg = args.firstOrNull {
                        it != null && it.javaClass.name.endsWith("SnapPostOpenViewingPolicy")
                    }
                    if (isRequestedSnapViewingMatchingTarget(viewingArg, targetViewingPolicy)) return@hook

                    rejectLocalCallback(args.lastOrNull())
                    param.setResult(null)
                    context.log.verbose(
                        "LockRetentionMode: Blocked local Snap viewing policy change for $conversationId (locked to $targetViewingPolicy)"
                    )
                }
            }.onFailure {
                context.log.warn("LockRetentionMode: Failed to hook setSnapPostOpenViewingPolicy: ${it.message}")
            }
        }
    }

    private fun hookConversationLifecycleCallbacks() {
        context.mappings.useMapper(CallbackMapper::class) {
            callbacks.getClass("ConversationManagerDelegate")?.apply {
                listOf("onConversationReset", "onConversationCreated").forEach { methodName ->
                    val exists = methods.any { it.name == methodName } || declaredMethods.any { it.name == methodName }
                    if (!exists) return@forEach
                    runCatching {
                        hook(methodName, HookStage.AFTER) { param ->
                            inspectConversationAndEnforce(null, param.argNullable(0), methodName)
                        }
                    }.onFailure {
                        context.log.warn("LockRetentionMode: Failed to hook $methodName: ${it.message}")
                    }
                }
            }

            if (config.enforceOnOpen.get()) {
                callbacks.getClass("FetchConversationWithMessagesCallback")?.let { callbackClass ->
                    runCatching {
                        callbackClass.hook("onFetchConversationWithMessagesComplete", HookStage.AFTER) { param ->
                            inspectConversationAndEnforce(
                                null,
                                param.argNullable(0),
                                "onFetchConversationWithMessagesComplete"
                            )
                        }
                    }.onFailure {
                        context.log.warn(
                            "LockRetentionMode: Failed to hook onFetchConversationWithMessagesComplete: ${it.message}"
                        )
                    }
                }
            }
        }
    }

    private fun hookPreSendGuard() {
        context.event.subscribe(SendMessageWithContentEvent::class, priority = 10_000) { event ->
            if (!config.enforceBeforeSending.get()) return@subscribe
            if (event.canceled) return@subscribe
            if (event.messageContent.contentType == ContentType.STATUS) return@subscribe

            val lockedConversations = event.destinations.conversations
                ?.map { it.toString() }
                ?.distinct()
                ?.filter { canUseRule(it) }
                ?.takeIf { it.isNotEmpty() }
                ?: return@subscribe

            val conversationManager = context.feature(Messaging::class).conversationManager ?: return@subscribe
            val now = System.currentTimeMillis()
            val targetViewingPolicy = currentSnapViewingPolicy()

            val allFreshAndMatching = lockedConversations.all { convId ->
                val snapshot = knownConversationStates[convId] ?: return@all false
                if (now - snapshot.observedAtMs >= POLICY_FRESHNESS_MS) return@all false
                !snapshot.unlocked || (
                    snapshot.retentionMatches &&
                        (targetViewingPolicy == "disabled" || snapshot.snapViewingMatches)
                    )
            }
            if (allFreshAndMatching) return@subscribe

            val originalMember = event.adapter.method()
            val originalInstance = event.adapter.nullableThisObject<Any>()
            val originalArgs = event.adapter.args().clone()

            event.canceled = true
            event.adapter.setResult(null)

            context.coroutineScope.launch(revertDispatcher) {
                try {
                    for (convId in lockedConversations) {
                        if (!canUseRule(convId)) continue
                        var snapshot = knownConversationStates[convId]
                        val needsFetch = snapshot == null ||
                            (System.currentTimeMillis() - snapshot.observedAtMs >= POLICY_FRESHNESS_MS)
                        if (needsFetch) {
                            val conversation = suspendFetchConversation(conversationManager, convId)
                            if (conversation != null) {
                                snapshot = recordConversationSnapshot(convId, conversation)
                            }
                        }
                        if (snapshot != null) {
                            enforceSnapshotNow(conversationManager, convId, snapshot, "preSendGuard")
                        }
                    }
                } catch (t: Throwable) {
                    context.log.error("LockRetentionMode: Pre-send guard failed", t)
                } finally {
                    YukiHookCompat.invokeOriginal(originalMember, originalInstance, originalArgs)
                }
            }
        }
    }

    private fun ensureFriendBaselineInitialized() {
        if (friendBaselineInitialized) return
        if (!context.database.hasMain()) return
        val existingIds = runCatching {
            context.database.getAllFriends().mapNotNull { it.userId }
        }.getOrNull().orEmpty()
        if (existingIds.isNotEmpty()) {
            knownFriendUserIds.addAll(existingIds)
            friendBaselineInitialized = true
        }
    }

    private fun hookNewFriendEnforcement() {
        ensureFriendBaselineInitialized()

        context.event.subscribe(NetworkApiRequestEvent::class) { event ->
            if (!config.enforceOnNewFriend.get()) return@subscribe
            if (!event.url.contains("ami/friends")) return@subscribe

            ensureFriendBaselineInitialized()
            val wasBaselineReady = friendBaselineInitialized

            event.onSuccess { buffer ->
                runCatching {
                    val jsonObject = context.gson.fromJson(
                        InputStreamReader(buffer?.inputStream() ?: return@onSuccess, Charsets.UTF_8),
                        JsonObject::class.java
                    )
                    val friendsArray = jsonObject.getAsJsonArray("friends") ?: return@onSuccess
                    val myUserId = runCatching { context.database.myUserId }.getOrNull()

                    val newlyAddedMutualUserIds = mutableListOf<String>()
                    friendsArray.forEach { element ->
                        val friend = element.takeIf { it.isJsonObject }?.asJsonObject ?: return@forEach
                        val userId = friend.get("user_id")?.asString ?: return@forEach
                        if (userId == myUserId) return@forEach

                        val direction = friend.get("direction")?.asString
                        val isDeactivated = friend.get("deactivated")?.takeIf { it.isJsonPrimitive }?.asBoolean == true ||
                            friend.has("deactivated_timestamp")
                        val isNew = knownFriendUserIds.add(userId)
                        if (wasBaselineReady && isNew && !isDeactivated && direction == "BOTH") {
                            newlyAddedMutualUserIds.add(userId)
                        }
                    }

                    if (!friendBaselineInitialized && knownFriendUserIds.isNotEmpty()) {
                        friendBaselineInitialized = true
                    }

                    if (newlyAddedMutualUserIds.isEmpty()) return@onSuccess

                    context.coroutineScope.launch(revertDispatcher) {
                        delay(NEW_FRIEND_CONV_DELAY_MS)
                        val conversationManager = context.feature(Messaging::class).conversationManager ?: return@launch
                        val convPairs = withTimeoutOrNull(PRE_SEND_FETCH_TIMEOUT_MS) {
                            suspendCancellableCoroutine<List<Pair<String, String>>> { cont ->
                                runCatching {
                                    conversationManager.getOneOnOneConversationIds(
                                        newlyAddedMutualUserIds,
                                        onSuccess = { list -> if (cont.isActive) cont.resume(list) },
                                        onError = { if (cont.isActive) cont.resume(emptyList()) }
                                    )
                                }.onFailure {
                                    if (cont.isActive) cont.resume(emptyList())
                                }
                            }
                        }.orEmpty()

                        convPairs.forEach { (_, conversationId) ->
                            if (!canUseRule(conversationId)) return@forEach
                            val conversation = suspendFetchConversation(conversationManager, conversationId)
                                ?: return@forEach
                            val snapshot = recordConversationSnapshot(conversationId, conversation)
                            enforceSnapshotNow(conversationManager, conversationId, snapshot, "newFriend")
                        }
                    }
                }.onFailure {
                    context.log.warn("LockRetentionMode: Failed to inspect ami/friends response: ${it.message}")
                }
            }
        }
    }

    private fun hookLocalNotificationSuppression() {
        if (!config.suppressLocalNotifications.get()) return
        runCatching {
            NotificationManager::class.java.findRestrictedMethod { it.name == "notifyAsUser" }
                ?.hook(HookStage.BEFORE) { param ->
                    val notification = param.argNullable<Notification>(2) ?: return@hook
                    val extras = notification.extras?.getBundle("system_notification_extras") ?: return@hook
                    val notificationType = extras.getString("notification_type")?.lowercase() ?: return@hook
                    val isRetentionNotification = notificationType.contains("retention") ||
                        notificationType.contains("delete_chats") ||
                        notificationType.contains("disappear")
                    if (!isRetentionNotification) return@hook

                    val conversationId = extras.getString("conversation_id")
                    if (conversationId == null || canUseRule(conversationId)) {
                        context.log.verbose(
                            "LockRetentionMode: Suppressed local retention notification ($notificationType)"
                        )
                        param.setResult(null)
                    }
                }
        }.onFailure {
            context.log.warn("LockRetentionMode: Failed to hook local notification suppression: ${it.message}")
        }
    }

    override fun init() {
        if (config.globalState != true) return
        if (context.config.rules.getRuleState(MessagingRuleType.LOCK_RETENTION_MODE) == null) return

        context.event.subscribe(ConversationUpdateEvent::class) { event ->
            inspectConversationAndEnforce(
                conversationId = event.conversationId,
                conversation = event.conversation,
                source = "onConversationUpdated"
            )
        }

        hookPreSendGuard()
        hookNewFriendEnforcement()

        onNextActivityCreate(defer = true) {
            hookOutboundRetentionUpdates()
            hookConversationLifecycleCallbacks()
            hookLocalNotificationSuppression()
        }
    }
}
