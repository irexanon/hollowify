package me.eternal.purrfect.core.features.impl.messaging

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import me.eternal.purrfect.common.data.ContentType
import me.eternal.purrfect.common.data.MessageState
import me.eternal.purrfect.common.data.MessagingRuleType
import me.eternal.purrfect.common.util.protobuf.ProtoReader
import me.eternal.purrfect.core.event.events.impl.BuildMessageEvent
import me.eternal.purrfect.core.event.events.impl.ConversationUpdateEvent
import me.eternal.purrfect.core.features.MessagingRuleFeature
import me.eternal.purrfect.core.features.impl.spying.HalfSwipeNotifier
import me.eternal.purrfect.core.features.impl.spying.StealthMode
import me.eternal.purrfect.core.util.hook.HookStage
import me.eternal.purrfect.core.util.hook.hook
import me.eternal.purrfect.core.util.hook.hookConstructor
import me.eternal.purrfect.core.wrapper.impl.Message
import me.eternal.purrfect.core.wrapper.impl.MessageContent
import me.eternal.purrfect.core.wrapper.impl.SnapUUID
import me.eternal.purrfect.core.wrapper.impl.getMessageText
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlin.random.Random

class AutoReply : MessagingRuleFeature("Auto Reply", MessagingRuleType.AUTO_REPLY) {
    companion object {
        private const val MAX_PROCESSED_MESSAGES = 5000
        private const val MAX_MESSAGE_INDICES = 500
        private const val MAX_BATCH_SIZE = 3
        private const val CLEANUP_INTERVAL_MS = 180_000L
        private const val COOLDOWN_CLEANUP_THRESHOLD_MS = 24L * 60L * 60L * 1000L
        private const val DEFAULT_FALLBACK_MESSAGE = "I'm currently away and will respond soon!"
        private val GEMINI_SAFETY_CATEGORIES = listOf(
            "HARM_CATEGORY_DANGEROUS_CONTENT",
            "HARM_CATEGORY_HARASSMENT",
            "HARM_CATEGORY_HATE_SPEECH",
            "HARM_CATEGORY_SEXUALLY_EXPLICIT",
        )
    }

    private class PermanentSafetyBlockException(message: String) : Exception(message)

    private data class PendingIncomingMessage(
        val message: Message,
        val messageId: Long,
        val senderId: String,
        val contentType: ContentType?,
        val extractedText: String,
        val receivedAtMs: Long,
    )

    private data class AIMessage(val role: String, val content: String)

    private val processedMessages = CopyOnWriteArraySet<Long>()
    private val conversationCooldowns = ConcurrentHashMap<String, Long>()
    private val messageIndices = ConcurrentHashMap<String, Int>()
    private val lastCleanup = AtomicLong(System.currentTimeMillis())

    private val cooldownMutex = Mutex()
    private val indicesMutex = Mutex()
    private val messageProcessingMutex = Mutex()
    private val queueMutex = Mutex()

    private val pendingQueues = ConcurrentHashMap<String, ArrayDeque<PendingIncomingMessage>>()
    private val activeWorkers = ConcurrentHashMap.newKeySet<String>()

    private val gson = Gson()
    private val messagingFeature by lazy { context.feature(Messaging::class) }
    private val store by lazy { AutoReplyStore(context) }
    private val httpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    // === Public API for FriendFeedInfoMenu ===
    suspend fun getCustomRole(conversationId: String): String? = store.getCustomRole(conversationId)

    suspend fun setCustomRole(conversationId: String, role: String?) {
        store.setCustomRole(conversationId, role)
        queueMutex.withLock { pendingQueues.remove(conversationId) }
    }

    suspend fun clearConversationHistory(conversationId: String) {
        store.clearHistory(conversationId)
        queueMutex.withLock { pendingQueues.remove(conversationId) }
    }

    override fun init() {
        if (context.config.messaging.autoReply.globalState != true) {
            return
        }
        if (getRuleState() == null) return

        context.log.info(
            "AutoReply - Initialized (AI=${context.config.messaging.autoReply.aiConfig.enableAiReplies.get()}, " +
                "mediaVision=${context.config.messaging.autoReply.aiConfig.aiEnableMediaVision.get()})"
        )

        if (context.config.messaging.autoReply.allowRunningInBackground.get()) {
            runCatching {
                findClass("com.snapchat.client.duplex.DuplexClient\$CppProxy").apply {
                    hook("appStateChanged", HookStage.BEFORE) { param ->
                        if (param.arg<Any>(0).toString() == "INACTIVE") param.setResult(null)
                    }
                    hookConstructor(HookStage.AFTER) { param ->
                        methods.first { it.name == "appStateChanged" }.let { method ->
                            method.invoke(
                                param.thisObject(),
                                method.parameterTypes[0].enumConstants!!.first { it.toString() == "ACTIVE" }
                            )
                        }
                    }
                }
            }.onFailure {
                context.log.warn("AutoReply background hook unavailable: ${it.message}")
            }
        }

        context.event.subscribe(ConversationUpdateEvent::class, priority = 100) { event ->
            val currentTime = System.currentTimeMillis()
            try {
                processConversationUpdate(event, currentTime)
                triggerCleanupIfNeeded(currentTime)
            } catch (e: Exception) {
                context.log.error("Error processing conversation update for auto-reply", e)
            }
        }

        context.event.subscribe(BuildMessageEvent::class, priority = 100) { event ->
            val currentTime = System.currentTimeMillis()
            try {
                if (event.message.messageState != MessageState.COMMITTED) return@subscribe
                if (event.message.senderId?.toString() == context.database.myUserId) return@subscribe

                val conversationId = event.message.messageDescriptor?.conversationId?.toString() ?: return@subscribe
                val messageId = event.message.messageDescriptor?.messageId ?: return@subscribe
                val senderId = event.message.senderId?.toString() ?: return@subscribe
                val messageTime = event.message.messageMetadata?.createdAt
                val contentType = event.message.messageContent?.contentType
                val detectedContentType = detectStoryContentType(event.message.messageContent) ?: contentType

                if (!shouldReplyToContentType(detectedContentType)) return@subscribe

                context.coroutineScope.launch(Dispatchers.IO) {
                    enqueueIncomingMessage(
                        conversationId = conversationId,
                        message = event.message,
                        messageId = messageId,
                        senderId = senderId,
                        messageTime = messageTime,
                        detectedContentType = detectedContentType,
                        currentTime = currentTime
                    )
                }
            } catch (e: Exception) {
                context.log.error("Error handling BuildMessageEvent for auto-reply", e)
            }
        }

        context.feature(HalfSwipeNotifier::class).addOnHalfSwipeListener { conversationId, userId, duration ->
            context.coroutineScope.launch(Dispatchers.IO) {
                try {
                    handleHalfSwipe(conversationId, userId, duration)
                } catch (e: Exception) {
                    context.log.error("Error handling half-swipe auto-reply", e)
                }
            }
        }

        context.coroutineScope.launch(Dispatchers.IO) {
            while (true) {
                delay(CLEANUP_INTERVAL_MS)
                performCleanup()
            }
        }
    }

    private fun isConversationCurrentlyOpen(conversationId: String): Boolean {
        return messagingFeature.openedConversationUUID?.toString() == conversationId
    }

    private fun detectStoryContentType(messageContent: MessageContent?): ContentType? {
        if (messageContent?.content == null) return null
        return try {
            val protoReader = ProtoReader(messageContent.content!!)
            if (protoReader.contains(7)) return ContentType.STORY_REPLY
            if (protoReader.contains(5)) {
                protoReader.followPath(5)?.let { share ->
                    if (share.contains(16)) return ContentType.SHARE
                }
            }
            if (protoReader.contains(3)) {
                protoReader.followPath(3)?.let { external ->
                    if (external.contains(7) || external.contains(5)) {
                        if (protoReader.getString(7, 11, 1) != null) return ContentType.STORY_REPLY
                    }
                }
            }
            null
        } catch (e: Exception) {
            null
        }
    }

    private suspend fun canSendAutoReply(
        conversationId: String,
        messageTime: Long? = null,
        isHalfSwipe: Boolean = false,
        checkCooldown: Boolean = true,
    ): Boolean {
        val config = context.config.messaging.autoReply
        val currentTime = System.currentTimeMillis()

        if (config.globalState != true) return false
        if (!canUseRule(conversationId)) return false
        if (isConversationCurrentlyOpen(conversationId)) return false

        if (checkCooldown) {
            val cooldownMs = config.cooldownSeconds.get() * 1000L
            cooldownMutex.withLock {
                val lastReplyTime = conversationCooldowns[conversationId] ?: 0L
                if (currentTime - lastReplyTime < cooldownMs) return false
            }
        }

        messageTime?.let { msgTime ->
            val ageThresholdMs = config.messageAgeThreshold.get() * 1000L
            if (currentTime - msgTime > ageThresholdMs) return false
        }

        if (isHalfSwipe && !config.autoTriggerConfig.autoReplyContentTypes.get().contains("half_swipes")) {
            return false
        }
        return true
    }

    private fun shouldReplyToContentType(contentType: ContentType?): Boolean {
        val selected = context.config.messaging.autoReply.autoTriggerConfig.autoReplyContentTypes.get()
        return when (contentType) {
            ContentType.CHAT -> selected.contains("chat_messages")
            ContentType.SNAP -> selected.contains("snap_messages")
            ContentType.EXTERNAL_MEDIA -> selected.contains("external_media_messages")
            ContentType.STICKER -> selected.contains("sticker_messages")
            ContentType.TINY_SNAP -> selected.contains("tiny_snap_messages")
            ContentType.MAP_REACTION -> selected.contains("map_reaction_messages")
            ContentType.NOTE -> selected.contains("voice_note_messages")
            ContentType.SHARE -> selected.contains("story_share_messages")
            ContentType.STORY_REPLY -> selected.contains("story_reply_messages")
            ContentType.STATUS -> false
            else -> selected.contains("chat_messages")
        }
    }

    private fun processConversationUpdate(event: ConversationUpdateEvent, currentTime: Long) {
        val conversationId = event.conversationId
        context.coroutineScope.launch(Dispatchers.IO) {
            try {
                if (event.messages.isEmpty()) return@launch
                for (message in event.messages) {
                    val messageId = message.messageDescriptor?.messageId ?: continue
                    val senderId = message.senderId?.toString() ?: continue
                    if (senderId == context.database.myUserId) continue
                    if (message.messageState != MessageState.COMMITTED) continue

                    val detectedContentType = detectStoryContentType(message.messageContent)
                        ?: message.messageContent?.contentType
                    if (!shouldReplyToContentType(detectedContentType)) continue

                    val messageTime = message.messageMetadata?.createdAt
                    enqueueIncomingMessage(
                        conversationId = conversationId,
                        message = message,
                        messageId = messageId,
                        senderId = senderId,
                        messageTime = messageTime,
                        detectedContentType = detectedContentType,
                        currentTime = currentTime
                    )
                }
            } catch (e: Exception) {
                context.log.error("Error processing conversation messages for auto-reply", e)
            }
        }
    }

    private suspend fun enqueueIncomingMessage(
        conversationId: String,
        message: Message,
        messageId: Long,
        senderId: String,
        messageTime: Long?,
        detectedContentType: ContentType?,
        currentTime: Long,
    ) {
        val aiEnabled = context.config.messaging.autoReply.aiConfig.enableAiReplies.get()

        // If a worker is already waiting in its batch delay for this chat, allow follow-up msgs to batch
        val workerActive = activeWorkers.contains(conversationId)
        val shouldAccept = messageProcessingMutex.withLock {
            if (processedMessages.contains(messageId)) return@withLock false
            if (!canSendAutoReply(conversationId, messageTime, checkCooldown = !workerActive)) {
                return@withLock false
            }
            if (processedMessages.size > MAX_PROCESSED_MESSAGES) {
                processedMessages.clear()
            }
            processedMessages.add(messageId)
            true
        }
        if (!shouldAccept) return

        if (!aiEnabled) {
            val templateReply = buildTemplateReply(senderId, conversationId, detectedContentType)
            if (templateReply.isNotEmpty()) {
                sendAutoReply(conversationId, templateReply, messageId, markAsRead = false)
                updateCooldown(conversationId, currentTime)
            }
            return
        }

        val extracted = extractMessageContent(message, detectedContentType)
        if (extracted.startsWith("Reacted to this message with")) return

        val pending = PendingIncomingMessage(
            message = message,
            messageId = messageId,
            senderId = senderId,
            contentType = detectedContentType,
            extractedText = extracted,
            receivedAtMs = currentTime,
        )

        queueMutex.withLock {
            val q = pendingQueues.getOrPut(conversationId) { ArrayDeque() }
            if (q.size < 15) {
                q.addLast(pending)
            }
        }

        if (activeWorkers.add(conversationId)) {
            context.coroutineScope.launch(Dispatchers.IO) {
                processConversationQueue(conversationId)
            }
        }
    }

    private suspend fun processConversationQueue(conversationId: String) {
        try {
            while (true) {
                val hasMore = queueMutex.withLock { pendingQueues[conversationId]?.isNotEmpty() == true }
                if (!hasMore) break

                val aiCfg = context.config.messaging.autoReply.aiConfig
                val minDelay = aiCfg.aiMinDelaySeconds.get().coerceAtLeast(0)
                val maxDelay = aiCfg.aiMaxDelaySeconds.get().coerceAtLeast(minDelay)
                val totalDelaySec = if (maxDelay > minDelay) {
                    Random.nextInt(minDelay, maxDelay + 1)
                } else {
                    minDelay
                }

                // Wait initial 3s (or less if delay < 3s), then periodically trigger typing during remaining delay
                if (totalDelaySec > 0) {
                    val initialWait = minOf(3, totalDelaySec)
                    delay(initialWait * 1000L)
                    var remaining = totalDelaySec - initialWait
                    while (remaining > 0) {
                        if (isConversationCurrentlyOpen(conversationId)) {
                            queueMutex.withLock { pendingQueues.remove(conversationId) }
                            return
                        }
                        if (aiCfg.aiSendTypingIndicator.get()) {
                            messagingFeature.conversationManager?.sendTypingNotification(conversationId)
                        }
                        val step = minOf(4, remaining)
                        delay(step * 1000L)
                        remaining -= step
                    }
                }

                if (isConversationCurrentlyOpen(conversationId)) {
                    queueMutex.withLock { pendingQueues.remove(conversationId) }
                    return
                }

                // Batch up to 3 consecutive messages (chat.py pattern)
                val batch = ArrayList<PendingIncomingMessage>(MAX_BATCH_SIZE)
                queueMutex.withLock {
                    val q = pendingQueues[conversationId]
                    if (q != null) {
                        repeat(MAX_BATCH_SIZE) {
                            val next = q.pollFirst() ?: return@repeat
                            batch.add(next)
                        }
                        if (q.isEmpty()) pendingQueues.remove(conversationId)
                    }
                }
                if (batch.isEmpty()) break

                val latest = batch.last()
                val combinedUserText = batch.joinToString(" ") { item ->
                    formatMessageForAI(item.extractedText, item.contentType)
                }.trim()
                val templateFallback = buildTemplateReply(latest.senderId, conversationId, latest.contentType)

                // Optional Phase 2: Extract incoming photo/snap images ONLY if enabled in config
                val provider = aiCfg.aiProvider.get()
                val inlineImages = if (aiCfg.aiEnableMediaVision.get() && provider == "gemini") {
                    batch.mapNotNull { item ->
                        AutoReplyMediaHelper.extractInlinePhoto(context, item.message, item.contentType)
                    }
                } else {
                    emptyList()
                }

                val friendInfo = runCatching { context.database.getFriendInfo(latest.senderId) }.getOrNull()
                val senderName = friendInfo?.displayName?.takeIf { it.isNotBlank() }
                    ?: friendInfo?.mutableUsername?.takeIf { it.isNotBlank() }
                    ?: "User"

                val replyText = try {
                    generateAiReplyForBatch(
                        conversationId = conversationId,
                        senderId = latest.senderId,
                        senderName = senderName,
                        combinedUserText = combinedUserText,
                        contentType = latest.contentType,
                        inlineImages = inlineImages,
                        fallback = templateFallback,
                    )
                } catch (e: PermanentSafetyBlockException) {
                    notifyAiAlert("AutoReply: prompt blocked by safety filter (dropped)")
                    ""
                } catch (e: Exception) {
                    context.log.warn("AutoReply batch failed for $conversationId: ${e.message}")
                    if (aiCfg.aiFallbackToTemplate.get()) templateFallback else ""
                }

                if (replyText.isNotBlank() && !isConversationCurrentlyOpen(conversationId)) {
                    val maxChars = aiCfg.aiMaxResponseChars.get()
                    val finalReply = if (maxChars > 0 && replyText.length > maxChars) {
                        replyText.take(maxChars).trimEnd() + "..."
                    } else {
                        replyText
                    }

                    sendAutoReply(
                        conversationId = conversationId,
                        message = finalReply,
                        lastMessageId = latest.messageId,
                        markAsRead = aiCfg.aiMarkAsRead.get()
                    )

                    if (aiCfg.aiUseConversationHistory.get()) {
                        store.appendSuccessfulTurn(
                            conversationId = conversationId,
                            userContent = combinedUserText,
                            senderName = senderName,
                            contentType = latest.contentType?.name,
                            botReply = finalReply,
                        )
                    }
                    updateCooldown(conversationId, System.currentTimeMillis())
                }
            }
        } catch (e: Exception) {
            context.log.error("Error in AutoReply worker for $conversationId", e)
        } finally {
            activeWorkers.remove(conversationId)
        }
    }

    private suspend fun handleHalfSwipe(conversationId: String, userId: String, duration: Long) {
        val currentTime = System.currentTimeMillis()
        if (!canSendAutoReply(conversationId, currentTime, isHalfSwipe = true)) return

        val config = context.config.messaging.autoReply
        val messageList = parseMessageList(config.autoTriggerConfig.halfSwipeMessages.get())
        val baseMessage = getNextMessage(messageList, conversationId, "HALF_SWIPE")
        val withGreeting = applyFriendGreeting(userId, baseMessage)

        val aiCfg = config.aiConfig
        val replyText = if (aiCfg.enableAiReplies.get()) {
            val friendInfo = runCatching { context.database.getFriendInfo(userId) }.getOrNull()
            val senderName = friendInfo?.displayName ?: friendInfo?.mutableUsername ?: "User"
            runCatching {
                generateAiReplyForBatch(
                    conversationId = conversationId,
                    senderId = userId,
                    senderName = senderName,
                    combinedUserText = "I just half-swiped your chat for ${duration}ms",
                    contentType = null,
                    inlineImages = emptyList(),
                    fallback = withGreeting,
                    isHalfSwipe = true,
                )
            }.getOrElse { if (aiCfg.aiFallbackToTemplate.get()) withGreeting else "" }
        } else {
            withGreeting
        }

        if (replyText.isNotBlank()) {
            sendAutoReply(conversationId, replyText, lastMessageId = null, markAsRead = false)
            updateCooldown(conversationId, currentTime)
        }
    }

    private fun resolveModelForProvider(provider: String, configuredModel: String): String {
        val trimmed = configuredModel.trim()
        val isGeminiModel = trimmed.startsWith("gemini", ignoreCase = true)
        return when (provider) {
            "gemini" -> trimmed.ifBlank { "gemini-2.5-flash" }
            "openai" -> if (trimmed.isBlank() || isGeminiModel) "gpt-4o-mini" else trimmed
            "deepseek" -> if (trimmed.isBlank() || isGeminiModel) "deepseek-chat" else trimmed
            "openrouter" -> if (trimmed.isBlank() || isGeminiModel) "deepseek/deepseek-r1-0528:free" else trimmed
            else -> trimmed.ifBlank { "gemini-2.5-flash" }
        }
    }

    private suspend fun generateAiReplyForBatch(
        conversationId: String,
        senderId: String,
        senderName: String,
        combinedUserText: String,
        contentType: ContentType?,
        inlineImages: List<AutoReplyMediaHelper.InlineImageData>,
        fallback: String,
        isHalfSwipe: Boolean = false,
    ): String {
        val config = context.config.messaging.autoReply
        val aiCfg = config.aiConfig
        val provider = aiCfg.aiProvider.get()
        val allKeys = store.parseApiKeys(aiCfg.aiApiKey.get())

        if (allKeys.isEmpty()) {
            context.log.warn("AutoReply AI skipped: missing API key for $provider")
            return if (aiCfg.aiFallbackToTemplate.get()) fallback else ""
        }

        val availableKeys = store.getAvailableKeys(allKeys).toMutableList()
        if (availableKeys.isEmpty()) {
            notifyAiAlert("AutoReply: All ${allKeys.size} API key(s) blocked or invalid")
            return if (aiCfg.aiFallbackToTemplate.get()) fallback else ""
        }

        val model = resolveModelForProvider(provider, aiCfg.aiModel.get())
        val timeoutSec = aiCfg.aiRequestTimeout.get().coerceIn(5, 60)
        val retriesPerKey = aiCfg.aiRetryAttempts.get().coerceIn(1, 5)
        val temp = (aiCfg.aiTemperature.get().toDoubleOrNull() ?: 0.7).coerceIn(0.0, 2.0)
        val maxTokens = aiCfg.aiMaxTokens.get().coerceAtLeast(64)
        val rpmLimit = aiCfg.aiKeyRpmLimit.get().coerceIn(1, 60)

        val customRole = store.getCustomRole(conversationId)
        val systemPrompt = buildSystemPrompt(
            senderId = senderId,
            senderName = senderName,
            customRole = customRole,
            contentType = contentType,
            hasInlineImages = inlineImages.isNotEmpty(),
            isHalfSwipe = isHalfSwipe,
        )

        val historyEntries = if (aiCfg.aiUseConversationHistory.get()) {
            store.getHistory(conversationId, aiCfg.aiContextLength.get())
        } else {
            emptyList()
        }

        // Build clean turn list WITHOUT duplicating the current incoming message
        val messages = ArrayList<AIMessage>(historyEntries.size + 2)
        messages.add(AIMessage("system", systemPrompt))
        historyEntries.forEach { entry ->
            val role = if (entry.role == "assistant") "assistant" else "user"
            val label = if (role == "user" && !entry.senderName.isNullOrBlank()) {
                "${entry.senderName}: ${entry.content}"
            } else {
                entry.content
            }
            messages.add(AIMessage(role, label))
        }
        val currentTurnText = buildString {
            append("$senderName: $combinedUserText")
            if (inlineImages.isNotEmpty()) {
                append(" [Attached ${inlineImages.size} photo(s)]")
            }
        }
        messages.add(AIMessage("user", currentTurnText))

        var currentKeyIndex = store.getCurrentKeyIndex(availableKeys.size)
        val totalAttempts = (availableKeys.size * retriesPerKey).coerceAtMost(30)
        var prohibitedTries = 0
        var lastError: Throwable? = null

        repeat(totalAttempts) {
            if (availableKeys.isEmpty()) return@repeat
            currentKeyIndex %= availableKeys.size
            val activeKey = availableKeys[currentKeyIndex]
            val keyNum = currentKeyIndex + 1

            store.enforceLocalRpmLimit(activeKey, rpmLimit)

            val attemptResult = runCatching {
                performAiRequest(
                    provider = provider,
                    model = model,
                    apiKey = activeKey,
                    messages = messages,
                    inlineImages = inlineImages,
                    timeoutSec = timeoutSec,
                    temp = temp,
                    maxTokens = maxTokens,
                )
            }

            if (attemptResult.isSuccess) {
                val reply = attemptResult.getOrNull()?.trim().orEmpty()
                if (reply.isNotEmpty()) {
                    store.saveCurrentKeyIndex(currentKeyIndex)
                    return reply
                }
                // Empty response — treat as safety/empty candidate
                prohibitedTries++
                if (prohibitedTries >= 3) {
                    throw PermanentSafetyBlockException("Empty candidates after 3 attempts")
                }
                currentKeyIndex = (currentKeyIndex + 1) % availableKeys.size
                return@repeat
            }

            val err = attemptResult.exceptionOrNull()!!
            lastError = err
            val rawErr = err.message ?: err.toString()
            val errLower = rawErr.lowercase(Locale.ROOT)
            context.log.warn("AutoReply key #$keyNum ($provider/$model) error: ${rawErr.take(180)}")

            when {
                // Case 1: Safety / Prohibited block -> retry up to 3 keys then permanently drop
                errLower.contains("prohibited_content") ||
                    errLower.contains("block_reason") ||
                    errLower.contains("candidates is empty") ||
                    errLower.contains("safety") -> {
                    prohibitedTries++
                    if (prohibitedTries >= 3) {
                        throw PermanentSafetyBlockException(rawErr)
                    }
                    currentKeyIndex = (currentKeyIndex + 1) % availableKeys.size
                }

                // Case 2: Invalid / Suspended key -> permanently mark invalid & remove from pool
                errLower.contains("api_key_invalid") ||
                    errLower.contains("api key not found") ||
                    errLower.contains("consumer_suspended") ||
                    errLower.contains("invalid_api_key") ||
                    errLower.contains("ai error 401") -> {
                    notifyAiAlert("AutoReply: Key #$keyNum invalid/suspended — rotating")
                    store.markKeyInvalid(activeKey)
                    availableKeys.removeAt(currentKeyIndex)
                    if (availableKeys.isNotEmpty()) {
                        currentKeyIndex %= availableKeys.size
                    }
                }

                // Case 3: Quota / 429 errors -> RPM (60s) or RPD (24h)
                errLower.contains("429") ||
                    errLower.contains("resource_exhausted") ||
                    errLower.contains("rate_limit") -> {
                    if (errLower.contains("requestsperday") || errLower.contains("perday") || errLower.contains("daily")) {
                        notifyAiAlert("AutoReply: Key #$keyNum hit daily RPD limit (24h cooldown)")
                        store.blockKeyRpd(activeKey)
                        availableKeys.removeAt(currentKeyIndex)
                        if (availableKeys.isNotEmpty()) {
                            currentKeyIndex %= availableKeys.size
                        }
                    } else {
                        store.blockKeyRpm(activeKey, seconds = 60L)
                        delay(3000L)
                        currentKeyIndex = (currentKeyIndex + 1) % availableKeys.size
                    }
                }

                // Case 4: Generic error -> short backoff & rotate
                else -> {
                    delay(1200L)
                    currentKeyIndex = (currentKeyIndex + 1) % availableKeys.size
                }
            }
        }

        notifyAiAlert("AutoReply: All API keys failed (${lastError?.message?.take(60) ?: "unknown"})")
        return if (aiCfg.aiFallbackToTemplate.get()) fallback else ""
    }

    private suspend fun performAiRequest(
        provider: String,
        model: String,
        apiKey: String,
        messages: List<AIMessage>,
        inlineImages: List<AutoReplyMediaHelper.InlineImageData>,
        timeoutSec: Int,
        temp: Double,
        maxTokens: Int,
    ): String = withTimeout(timeoutSec * 1000L) {
        withContext(Dispatchers.IO) {
            when (provider) {
                "openrouter", "openai", "deepseek" -> {
                    val payload = JsonObject().apply {
                        addProperty("model", model)
                        add("messages", JsonArray().apply {
                            messages.forEach { msg ->
                                add(JsonObject().apply {
                                    addProperty("role", msg.role)
                                    addProperty("content", msg.content)
                                })
                            }
                        })
                        if (maxTokens > 0) addProperty("max_tokens", maxTokens)
                        addProperty("temperature", temp)
                    }

                    val apiUrl = when (provider) {
                        "openrouter" -> "https://openrouter.ai/api/v1/chat/completions"
                        "openai" -> "https://api.openai.com/v1/chat/completions"
                        else -> "https://api.deepseek.com/v1/chat/completions"
                    }

                    val reqBuilder = Request.Builder()
                        .url(apiUrl)
                        .addHeader("Authorization", "Bearer $apiKey")
                        .addHeader("Content-Type", "application/json")

                    if (provider == "openrouter") {
                        reqBuilder
                            .addHeader("HTTP-Referer", "https://purrfect.app")
                            .addHeader("X-Title", "Hollowify")
                    }

                    val request = reqBuilder
                        .post(payload.toString().toRequestBody("application/json".toMediaType()))
                        .build()

                    httpClient.newCall(request).execute().use { resp ->
                        val body = resp.body?.string().orEmpty()
                        if (!resp.isSuccessful) {
                            throw Throwable("AI error ${resp.code}: ${body.take(220)}")
                        }
                        JsonParser.parseString(body)
                            .asJsonObject
                            .getAsJsonArray("choices")
                            ?.firstOrNull()?.asJsonObject
                            ?.getAsJsonObject("message")
                            ?.get("content")
                            ?.asString
                            ?.trim()
                            .orEmpty()
                    }
                }

                "gemini" -> {
                    val payload = JsonObject().apply {
                        val contents = JsonArray()
                        val systemParts = JsonArray()

                        val mergedTurns = mutableListOf<Pair<String, StringBuilder>>()
                        messages.forEach { msg ->
                            if (msg.role == "system") {
                                systemParts.add(JsonObject().apply { addProperty("text", msg.content) })
                            } else {
                                val geminiRole = if (msg.role == "assistant") "model" else "user"
                                if (mergedTurns.isNotEmpty() && mergedTurns.last().first == geminiRole) {
                                    mergedTurns.last().second.append("\n").append(msg.content)
                                } else {
                                    mergedTurns.add(geminiRole to StringBuilder(msg.content))
                                }
                            }
                        }

                        mergedTurns.forEachIndexed { idx, (role, textBuilder) ->
                            if (contents.size() == 0 && role == "model") return@forEachIndexed
                            val isLastUserTurn = (idx == mergedTurns.lastIndex && role == "user")
                            contents.add(JsonObject().apply {
                                addProperty("role", role)
                                add("parts", JsonArray().apply {
                                    add(JsonObject().apply { addProperty("text", textBuilder.toString()) })
                                    if (isLastUserTurn && inlineImages.isNotEmpty()) {
                                        inlineImages.forEach { img ->
                                            add(JsonObject().apply {
                                                add("inline_data", JsonObject().apply {
                                                    addProperty("mime_type", img.mimeType)
                                                    addProperty("data", img.base64Data)
                                                })
                                            })
                                        }
                                    }
                                })
                            })
                        }

                        add("contents", contents)
                        if (systemParts.size() > 0) {
                            add("system_instruction", JsonObject().apply {
                                add("parts", systemParts)
                            })
                        }

                        // BLOCK_NONE safety settings (matching chat.py)
                        add("safetySettings", JsonArray().apply {
                            GEMINI_SAFETY_CATEGORIES.forEach { category ->
                                add(JsonObject().apply {
                                    addProperty("category", category)
                                    addProperty("threshold", "BLOCK_NONE")
                                })
                            }
                        })

                        add("generationConfig", JsonObject().apply {
                            addProperty("temperature", temp)
                            if (maxTokens > 0) addProperty("maxOutputTokens", maxTokens)
                        })
                    }

                    val apiUrl = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$apiKey"
                    val request = Request.Builder()
                        .url(apiUrl)
                        .addHeader("Content-Type", "application/json")
                        .post(payload.toString().toRequestBody("application/json".toMediaType()))
                        .build()

                    httpClient.newCall(request).execute().use { resp ->
                        val body = resp.body?.string().orEmpty()
                        if (!resp.isSuccessful) {
                            throw Throwable("AI error ${resp.code}: ${body.take(260)}")
                        }
                        val root = JsonParser.parseString(body).asJsonObject
                        val promptFeedback = root.getAsJsonObject("promptFeedback")
                        val blockReason = promptFeedback?.get("blockReason")?.asString
                        if (!blockReason.isNullOrBlank()) {
                            throw Throwable("block_reason: $blockReason")
                        }
                        val candidates = root.getAsJsonArray("candidates")
                        if (candidates == null || candidates.size() == 0) {
                            throw Throwable("candidates is empty")
                        }
                        val firstCandidate = candidates.firstOrNull()?.asJsonObject
                        val finishReason = firstCandidate?.get("finishReason")?.asString
                        val parts = firstCandidate
                            ?.getAsJsonObject("content")
                            ?.getAsJsonArray("parts")
                        val text = parts
                            ?.mapNotNull { it.asJsonObject.get("text")?.asString }
                            ?.joinToString("")
                            ?.trim()
                            .orEmpty()
                        if (text.isEmpty() && finishReason != null &&
                            (finishReason.contains("SAFETY", true) || finishReason.contains("PROHIBITED", true))
                        ) {
                            throw Throwable("prohibited_content: $finishReason")
                        }
                        text
                    }
                }

                else -> throw IllegalArgumentException("Unsupported AI provider: $provider")
            }
        }
    }

    private fun buildCurrentTimestamp(): String {
        val tzId = context.config.messaging.autoReply.aiConfig.aiTimezone.get().trim()
        val tz = if (tzId.isNotEmpty()) TimeZone.getTimeZone(tzId) else TimeZone.getDefault()
        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss z", Locale.US).apply {
            timeZone = tz
        }
        return sdf.format(Date())
    }

    private fun buildSystemPrompt(
        senderId: String,
        senderName: String,
        customRole: String?,
        contentType: ContentType?,
        hasInlineImages: Boolean,
        isHalfSwipe: Boolean,
    ): String {
        val aiCfg = context.config.messaging.autoReply.aiConfig
        val baseRole = customRole?.takeIf { it.isNotBlank() } ?: aiCfg.aiSystemPrompt.get()
        val traits = aiCfg.aiPersonalityTraits.get()
        val style = aiCfg.aiResponseStyle.get()
        val language = aiCfg.aiResponseLanguage.get()

        val sb = StringBuilder()
        sb.append("Current Time: ").append(buildCurrentTimestamp()).append("\n\n")
        sb.append("Role:\n").append(baseRole)

        if (customRole.isNullOrBlank()) {
            if (traits.isNotBlank()) {
                sb.append("\n\nPersonality traits: ").append(traits)
            }
            if (style.isNotBlank()) {
                sb.append("\nResponse style: ").append(style)
            }
        }

        if (language != "auto") {
            sb.append("\nRespond in language code: ").append(language)
        } else {
            sb.append("\nMatch the exact language/script of the user's latest message.")
        }

        if (aiCfg.aiIncludeFriendInfo.get()) {
            sb.append("\nYou are chatting with: ").append(senderName)
        }

        if (isHalfSwipe) {
            sb.append("\nContext: They just half-swiped your chat without opening it.")
        } else if (hasInlineImages) {
            sb.append("\nContext: They sent you a photo/snap attached to this turn. React naturally to what you see in the image.")
        } else if (contentType != null && contentType != ContentType.CHAT) {
            val ctx = when (contentType) {
                ContentType.SNAP -> "They sent you a snap."
                ContentType.STORY_REPLY -> "They replied to your story."
                ContentType.SHARE -> "They shared a story with you."
                ContentType.EXTERNAL_MEDIA -> "They sent you media from their camera roll."
                ContentType.STICKER -> "They sent you a sticker or Bitmoji."
                ContentType.NOTE -> "They sent you a voice note."
                ContentType.TINY_SNAP -> "They sent you a tiny snap."
                ContentType.MAP_REACTION -> "They reacted to your location on the map."
                else -> "They sent you a message."
            }
            sb.append("\nContext: ").append(ctx)
        }

        sb.append("\nReply concisely as a single direct chat message without prefixes or quotes.")
        return sb.toString()
    }

    private fun extractMessageContent(message: Message, contentType: ContentType?): String = try {
        val text = message.messageContent?.content?.let { buf ->
            buf.getMessageText(contentType ?: ContentType.CHAT)
        }
        if (!text.isNullOrBlank() && text != "Failed to parse message") {
            text.trim()
        } else {
            when (contentType) {
                ContentType.SNAP -> "sent a snap"
                ContentType.STORY_REPLY -> "replied to your story"
                ContentType.SHARE -> "shared a story with you"
                ContentType.EXTERNAL_MEDIA -> "shared a photo/media"
                ContentType.STICKER -> "sent a sticker"
                ContentType.NOTE -> "sent a voice note"
                ContentType.TINY_SNAP -> "sent a tiny snap"
                ContentType.MAP_REACTION -> "reacted to your map location"
                else -> "sent a message"
            }
        }
    } catch (e: Exception) {
        "sent a message"
    }

    private fun formatMessageForAI(content: String, contentType: ContentType?): String = when (contentType) {
        ContentType.CHAT -> content
        ContentType.SNAP -> if (content == "sent a snap") content else "sent a snap: $content"
        ContentType.EXTERNAL_MEDIA -> if (content == "shared a photo/media") content else "shared media: $content"
        ContentType.STICKER -> "sent a sticker: $content"
        ContentType.NOTE -> "sent a voice note: $content"
        else -> content
    }

    private suspend fun buildTemplateReply(
        senderId: String,
        conversationId: String,
        contentType: ContentType?,
    ): String {
        val triggerCfg = context.config.messaging.autoReply.autoTriggerConfig
        val messageListJson = when (contentType) {
            ContentType.CHAT -> triggerCfg.chatMessages.get()
            ContentType.SNAP -> triggerCfg.snapMessages.get()
            ContentType.EXTERNAL_MEDIA -> triggerCfg.externalMediaMessages.get()
            ContentType.STICKER -> triggerCfg.stickerMessages.get()
            ContentType.TINY_SNAP -> triggerCfg.tinySnapMessages.get()
            ContentType.MAP_REACTION -> triggerCfg.mapReactionMessages.get()
            ContentType.NOTE -> triggerCfg.voiceNoteMessages.get()
            ContentType.SHARE -> triggerCfg.storyShareMessages.get()
            ContentType.STORY_REPLY -> triggerCfg.storyReplyMessages.get()
            else -> triggerCfg.chatMessages.get()
        }
        val list = parseMessageList(messageListJson)
        val base = getNextMessage(list, conversationId, contentType?.name ?: "CHAT")
        return applyFriendGreeting(senderId, base)
    }

    private fun applyFriendGreeting(senderId: String, baseMessage: String): String {
        val triggerCfg = context.config.messaging.autoReply.autoTriggerConfig
        if (!triggerCfg.friendSpecificGreeting.get()) return baseMessage
        val friendInfo = runCatching { context.database.getFriendInfo(senderId) }.getOrNull()
        val friendName = friendInfo?.displayName ?: friendInfo?.mutableUsername ?: "Friend"
        val greeting = triggerCfg.friendGreeting.get().takeIf { it.isNotBlank() } ?: "Hey"
        return "$greeting $friendName! $baseMessage"
    }

    private fun parseMessageList(jsonString: String): List<String> {
        val input = jsonString.trim()
        if (input.isBlank()) return listOf(DEFAULT_FALLBACK_MESSAGE)
        return try {
            if (input.startsWith("[")) {
                val type = object : TypeToken<List<String>>() {}.type
                val parsed = gson.fromJson<List<String>>(input, type) ?: emptyList()
                parsed.filter { it.isNotBlank() }.ifEmpty { listOf(DEFAULT_FALLBACK_MESSAGE) }
            } else {
                val single = runCatching { gson.fromJson(input, String::class.java) }.getOrElse { input }.trim()
                if (single.isNotBlank()) listOf(single) else listOf(DEFAULT_FALLBACK_MESSAGE)
            }
        } catch (e: Exception) {
            listOf(DEFAULT_FALLBACK_MESSAGE)
        }
    }

    private suspend fun getNextMessage(messageList: List<String>, conversationId: String, contentType: String): String {
        if (messageList.isEmpty()) return DEFAULT_FALLBACK_MESSAGE
        if (messageList.size == 1) return messageList[0]
        val key = "${conversationId}_${contentType}"
        return indicesMutex.withLock {
            if (messageIndices.size > MAX_MESSAGE_INDICES) messageIndices.clear()
            val idx = messageIndices.getOrDefault(key, 0)
            messageIndices[key] = (idx + 1) % messageList.size
            messageList[idx]
        }
    }

    private suspend fun updateCooldown(conversationId: String, currentTime: Long) {
        cooldownMutex.withLock {
            conversationCooldowns[conversationId] = currentTime
        }
    }

    private fun sendAutoReply(
        conversationId: String,
        message: String,
        lastMessageId: Long?,
        markAsRead: Boolean,
    ) {
        context.coroutineScope.launch(Dispatchers.IO) {
            try {
                context.messageSender.sendChatMessage(
                    conversations = listOf(SnapUUID(conversationId)),
                    message = message,
                    onSuccess = {
                        context.log.verbose("Auto-reply sent successfully to $conversationId")
                        if (markAsRead && lastMessageId != null) {
                            runCatching {
                                context.feature(StealthMode::class).addDisplayedMessageException(lastMessageId)
                                messagingFeature.conversationManager?.displayedMessages(conversationId, lastMessageId)
                            }
                        }
                    },
                    onError = { error ->
                        context.log.error("Failed to send auto-reply: $error")
                    }
                )
            } catch (e: Exception) {
                context.log.error("Failed to send auto-reply", e)
            }
        }
    }

    private fun notifyAiAlert(text: String) {
        context.log.warn(text)
        if (!context.config.messaging.autoReply.aiConfig.aiNotifyErrors.get()) return
        runCatching {
            context.inAppOverlay.showStatusToast(
                Icons.Default.Warning,
                text,
                durationMs = 2800
            )
        }
    }

    private fun triggerCleanupIfNeeded(currentTime: Long) {
        if (currentTime - lastCleanup.get() > CLEANUP_INTERVAL_MS) {
            context.coroutineScope.launch(Dispatchers.IO) {
                performCleanup()
            }
        }
    }

    private suspend fun performCleanup() {
        val currentTime = System.currentTimeMillis()
        lastCleanup.set(currentTime)
        try {
            if (processedMessages.size > MAX_PROCESSED_MESSAGES) {
                processedMessages.clear()
            }
            cooldownMutex.withLock {
                conversationCooldowns.entries.removeIf { (_, ts) ->
                    currentTime - ts > COOLDOWN_CLEANUP_THRESHOLD_MS
                }
            }
            indicesMutex.withLock {
                if (messageIndices.size > MAX_MESSAGE_INDICES) {
                    messageIndices.clear()
                }
            }
        } catch (e: Exception) {
            context.log.error("Error during auto-reply cleanup", e)
        }
    }
}
