package me.eternal.purrfect.core.features.impl.messaging

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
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
        const val AI_LOG_TAG = "AutoReplyAI"
        const val DEFAULT_GEMINI_MODEL = "gemini-3.1-flash-lite-preview"
        private const val MAX_PROCESSED_MESSAGES = 5000
        private const val MAX_BATCH_SIZE = 3
        private const val CLOCK_SKEW_GRACE_MS = 30_000L
        private const val CLEANUP_INTERVAL_MS = 180_000L
        private const val API_TIMEOUT_SECONDS = 30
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
        val senderName: String,
        val contentType: ContentType?,
        val extractedText: String,
        val receivedAtMs: Long,
    )

    private val sessionStartTimeMs = System.currentTimeMillis()
    private val processedMessages = CopyOnWriteArraySet<Long>()
    private val lastCleanup = AtomicLong(System.currentTimeMillis())

    private val messageProcessingMutex = Mutex()
    private val queueMutex = Mutex()
    private val pendingQueues = ConcurrentHashMap<String, ArrayDeque<PendingIncomingMessage>>()
    private val activeWorkers = ConcurrentHashMap.newKeySet<String>()

    private val messagingFeature by lazy { context.feature(Messaging::class) }
    private val store by lazy { AutoReplyStore(context) }
    private val httpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    // === Structured Ubuntu/Linux-style AI Terminal Logger ===
    private fun aiLog(stage: String, message: String, level: String = "INFO") {
        val line = "[$stage] $message"
        when (level) {
            "ERROR" -> context.log.error(line, AI_LOG_TAG)
            "WARN" -> context.log.warn(line, AI_LOG_TAG)
            else -> context.log.info(line, AI_LOG_TAG)
        }
    }

    private fun shortConv(conversationId: String): String = conversationId.take(8)

    private fun maskKey(key: String): String {
        if (key.length <= 10) return "***"
        return "${key.take(5)}...${key.takeLast(4)}"
    }

    private fun previewText(text: String, maxLen: Int = 72): String {
        val clean = text.replace("\n", " ").replace("\r", "").trim()
        return if (clean.length > maxLen) clean.take(maxLen) + "..." else clean
    }

    // === Public API for FriendFeedInfoMenu ===
    suspend fun getCustomRole(conversationId: String): String? = store.getCustomRole(conversationId)

    suspend fun setCustomRole(conversationId: String, role: String?) {
        store.setCustomRole(conversationId, role)
        queueMutex.withLock { pendingQueues.remove(conversationId) }
        val action = if (role.isNullOrBlank()) "reset to global default" else "set custom role (${role.length} chars)"
        aiLog("ROLE", "conv=${shortConv(conversationId)} $action (history cleared)")
    }

    suspend fun clearConversationHistory(conversationId: String) {
        store.clearHistory(conversationId)
        queueMutex.withLock { pendingQueues.remove(conversationId) }
        aiLog("ROLE", "conv=${shortConv(conversationId)} chat history cleared")
    }

    override fun init() {
        val cfg = context.config.messaging.autoReply
        if (cfg.globalState != true) return

        val keysCount = store.parseApiKeys(cfg.aiApiKey.get()).size
        val provider = cfg.aiProvider.get().ifBlank { "gemini" }
        val model = resolveModelName(provider, cfg.aiModel.get())
        val temp = resolveTemperature(cfg.aiTemperature.get())
        val ruleMode = getRuleState()?.name ?: "ALL (rule disabled)"

        aiLog(
            "INIT",
            "AutoReply engine started | provider=$provider | model=$model | temp=$temp | keys=$keysCount | " +
                "history=${cfg.aiHistoryLimit.get()} | delay=${cfg.aiMinDelaySeconds.get()}-${cfg.aiMaxDelaySeconds.get()}s | " +
                "snaps=${if (cfg.aiReplyToSnaps.get()) "ON" else "OFF"} | " +
                "media=${if (cfg.aiReplyToMedia.get()) "ON" else "OFF"} | " +
                "voice=${if (cfg.aiReplyToVoiceNotes.get()) "ON" else "OFF"} | rule=$ruleMode"
        )
        if (keysCount == 0) {
            aiLog("WARN", "No API keys configured yet! Add Gemini/AI keys in Settings -> Messaging -> AI Auto Reply -> API Keys", "WARN")
        }

        if (cfg.allowRunningInBackground.get()) {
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
                aiLog("INIT", "Background duplex keep-alive hook attached")
            }.onFailure {
                aiLog("WARN", "Background keep-alive hook failed: ${it.message}", "WARN")
            }
        }

        context.event.subscribe(ConversationUpdateEvent::class, priority = 100) { event ->
            val currentTime = System.currentTimeMillis()
            try {
                handleConversationUpdate(event, currentTime)
                triggerCleanupIfNeeded(currentTime)
            } catch (e: Exception) {
                aiLog("ERR", "ConversationUpdateEvent error: ${e.message}", "ERROR")
            }
        }

        context.event.subscribe(BuildMessageEvent::class, priority = 100) { event ->
            try {
                val msg = event.message
                if (msg.messageState != MessageState.COMMITTED) return@subscribe
                val myUserId = context.database.myUserId
                val senderId = msg.senderId?.toString() ?: return@subscribe
                if (senderId == myUserId) return@subscribe

                val conversationId = msg.messageDescriptor?.conversationId?.toString() ?: return@subscribe
                val messageId = msg.messageDescriptor?.messageId ?: return@subscribe

                context.coroutineScope.launch(Dispatchers.IO) {
                    enqueueIfEligible(conversationId, msg, messageId, senderId, source = "BuildMessage")
                }
            } catch (e: Exception) {
                aiLog("ERR", "BuildMessageEvent error: ${e.message}", "ERROR")
            }
        }

        context.coroutineScope.launch(Dispatchers.IO) {
            while (true) {
                try {
                    delay(CLEANUP_INTERVAL_MS)
                    performCleanup()
                } catch (e: Exception) {
                    aiLog("WARN", "Cleanup task error: ${e.message}", "WARN")
                }
            }
        }
    }

    private fun handleConversationUpdate(event: ConversationUpdateEvent, currentTime: Long) {
        val conversationId = event.conversationId
        val myUserId = context.database.myUserId

        context.coroutineScope.launch(Dispatchers.IO) {
            try {
                val sorted = event.messages.sortedBy { it.messageMetadata?.createdAt ?: 0L }
                for (message in sorted) {
                    val messageId = message.messageDescriptor?.messageId ?: continue
                    val senderId = message.senderId?.toString() ?: continue
                    if (senderId == myUserId) continue
                    if (message.messageState != MessageState.COMMITTED) continue

                    enqueueIfEligible(conversationId, message, messageId, senderId, source = "ConvUpdate")
                }
            } catch (e: Exception) {
                aiLog("ERR", "ConvUpdate worker error conv=${shortConv(conversationId)}: ${e.message}", "ERROR")
            }
        }
    }

    private fun isConversationAllowedByRule(conversationId: String): Boolean {
        val state = getRuleState() ?: return true
        return canUseRule(conversationId)
    }

    private fun isConversationCurrentlyOpen(conversationId: String): Boolean {
        return messagingFeature.openedConversationUUID?.toString() == conversationId
    }

    private fun resolveSenderDisplayName(senderId: String): String {
        val info = runCatching { context.database.getFriendInfo(senderId) }.getOrNull()
        return info?.displayName?.takeIf { it.isNotBlank() }
            ?: info?.mutableUsername?.takeIf { it.isNotBlank() }
            ?: "Friend"
    }

    private fun detectEffectiveContentType(messageContent: MessageContent?): ContentType? {
        val rawType = messageContent?.contentType
        if (messageContent?.content == null) return rawType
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
            rawType
        } catch (_: Exception) {
            rawType
        }
    }

    private fun isSupportedContentType(
        contentType: ContentType?,
        replyToSnaps: Boolean,
        replyToMedia: Boolean,
        replyToVoiceNotes: Boolean,
    ): Boolean {
        return when (contentType) {
            ContentType.CHAT, ContentType.STORY_REPLY -> true
            ContentType.SNAP, ContentType.TINY_SNAP -> replyToSnaps
            ContentType.EXTERNAL_MEDIA, ContentType.SHARE -> replyToMedia
            ContentType.NOTE -> replyToVoiceNotes
            ContentType.STATUS -> false
            else -> false
        }
    }

    private fun isMediaContentType(contentType: ContentType?): Boolean {
        return when (contentType) {
            ContentType.SNAP,
            ContentType.TINY_SNAP,
            ContentType.EXTERNAL_MEDIA,
            ContentType.SHARE,
            ContentType.NOTE -> true
            else -> false
        }
    }

    private fun resolveTemperature(raw: String): Double {
        return raw.trim().toDoubleOrNull()?.coerceIn(0.0, 2.0) ?: 0.7
    }

    private suspend fun enqueueIfEligible(
        conversationId: String,
        message: Message,
        messageId: Long,
        senderId: String,
        source: String,
    ) {
        val cfg = context.config.messaging.autoReply
        if (cfg.globalState != true) return

        // Fast dedup check before acquiring lock
        if (processedMessages.contains(messageId)) return

        val createdAt = message.messageMetadata?.createdAt ?: 0L
        if (createdAt > 0L && createdAt < sessionStartTimeMs - CLOCK_SKEW_GRACE_MS) {
            // Historical message from before this session started — silently mark processed so we don't spam logs
            processedMessages.add(messageId)
            return
        }

        val detectedType = detectEffectiveContentType(message.messageContent)
        val replyToSnaps = cfg.aiReplyToSnaps.get()
        val replyToMedia = cfg.aiReplyToMedia.get()
        val replyToVoiceNotes = cfg.aiReplyToVoiceNotes.get()
        if (!isSupportedContentType(detectedType, replyToSnaps, replyToMedia, replyToVoiceNotes)) {
            if (detectedType != ContentType.STATUS && detectedType != null) {
                val newlyMarked = messageProcessingMutex.withLock {
                    if (processedMessages.contains(messageId)) false
                    else {
                        processedMessages.add(messageId)
                        true
                    }
                }
                if (newlyMarked) {
                    val reason = when {
                        (detectedType == ContentType.SNAP || detectedType == ContentType.TINY_SNAP) && !replyToSnaps -> "snaps_disabled"
                        (detectedType == ContentType.EXTERNAL_MEDIA || detectedType == ContentType.SHARE) && !replyToMedia -> "chat_media_disabled"
                        detectedType == ContentType.NOTE && !replyToVoiceNotes -> "voice_notes_disabled"
                        else -> "unsupported_type_${detectedType.name}"
                    }
                    aiLog("SKIP", "conv=${shortConv(conversationId)} msg=#$messageId type=${detectedType.name} | reason=$reason")
                }
            }
            return
        }

        if (!isConversationAllowedByRule(conversationId)) {
            val newlyMarked = messageProcessingMutex.withLock {
                if (processedMessages.contains(messageId)) false
                else {
                    processedMessages.add(messageId)
                    true
                }
            }
            if (newlyMarked) {
                aiLog("SKIP", "conv=${shortConv(conversationId)} msg=#$messageId | reason=excluded_by_${getRuleState()?.name ?: "RULE"}")
            }
            return
        }

        if (isConversationCurrentlyOpen(conversationId)) {
            val newlyMarked = messageProcessingMutex.withLock {
                if (processedMessages.contains(messageId)) false
                else {
                    processedMessages.add(messageId)
                    true
                }
            }
            if (newlyMarked) {
                aiLog("SKIP", "conv=${shortConv(conversationId)} msg=#$messageId | reason=chat_currently_open")
            }
            return
        }

        val extractedText = extractMessageText(message, detectedType)
        if (detectedType == ContentType.CHAT && extractedText.isBlank()) {
            // Ignore empty chat frames (e.g. unsent/system placeholders)
            return
        }

        val claimed = messageProcessingMutex.withLock {
            if (processedMessages.contains(messageId)) {
                false
            } else {
                if (processedMessages.size > MAX_PROCESSED_MESSAGES) {
                    processedMessages.clear()
                }
                processedMessages.add(messageId)
                true
            }
        }
        if (!claimed) return

        val senderName = resolveSenderDisplayName(senderId)
        aiLog(
            "RECV",
            "from=$senderName conv=${shortConv(conversationId)} msg=#$messageId type=${detectedType?.name ?: "CHAT"} src=$source | \"${previewText(extractedText)}\""
        )

        val pending = PendingIncomingMessage(
            message = message,
            messageId = messageId,
            senderId = senderId,
            senderName = senderName,
            contentType = detectedType,
            extractedText = extractedText,
            receivedAtMs = System.currentTimeMillis(),
        )

        var shouldStartWorker = false
        var queueDepth = 0
        queueMutex.withLock {
            val q = pendingQueues.getOrPut(conversationId) { ArrayDeque() }
            q.addLast(pending)
            queueDepth = q.size
            if (activeWorkers.add(conversationId)) {
                shouldStartWorker = true
            }
        }

        if (shouldStartWorker) {
            context.coroutineScope.launch(Dispatchers.IO) {
                runConversationWorker(conversationId)
            }
        } else {
            aiLog("QUEUE", "Batched msg #$messageId into active worker for $senderName (pending=$queueDepth)")
        }
    }

    private suspend fun runConversationWorker(conversationId: String) {
        try {
            while (true) {
                val cfg = context.config.messaging.autoReply
                if (cfg.globalState != true) break

                val minDelay = cfg.aiMinDelaySeconds.get().coerceIn(0, 60)
                val maxDelay = cfg.aiMaxDelaySeconds.get().coerceIn(minDelay, 120)
                val delayMs = if (maxDelay > minDelay) {
                    Random.nextLong(minDelay * 1000L, maxDelay * 1000L + 1L)
                } else {
                    minDelay * 1000L
                }

                val firstPeek = queueMutex.withLock { pendingQueues[conversationId]?.peekFirst() }
                if (firstPeek == null) break

                val delaySecFormatted = String.format(Locale.US, "%.1f", delayMs / 1000.0)
                aiLog("QUEUE", "Worker waiting ${delaySecFormatted}s for ${firstPeek.senderName} (conv=${shortConv(conversationId)})")

                if (delayMs > 0L) {
                    val sendTyping = cfg.aiSendTypingIndicator.get() &&
                        !context.config.messaging.hideTypingNotifications.get()
                    if (sendTyping) {
                        val preTypingWait = (delayMs * 35L) / 100L
                        val postTypingWait = (delayMs - preTypingWait).coerceAtLeast(0L)
                        if (preTypingWait > 0L) delay(preTypingWait)
                        if (!isConversationCurrentlyOpen(conversationId)) {
                            sendTypingNotificationSafe(conversationId, firstPeek.senderName)
                        }
                        if (postTypingWait > 0L) delay(postTypingWait)
                    } else {
                        delay(delayMs)
                    }
                }

                // Drain up to MAX_BATCH_SIZE messages into one cohesive turn
                val batch = mutableListOf<PendingIncomingMessage>()
                queueMutex.withLock {
                    val q = pendingQueues[conversationId]
                    while (q != null && q.isNotEmpty() && batch.size < MAX_BATCH_SIZE) {
                        batch.add(q.removeFirst())
                    }
                }
                if (batch.isEmpty()) break

                if (isConversationCurrentlyOpen(conversationId)) {
                    aiLog("SKIP", "Dropped batch (${batch.size} msgs) for ${batch.last().senderName} — user opened chat during wait")
                    continue
                }

                processBatchTurn(conversationId, batch)

                val hasMore = queueMutex.withLock {
                    val q = pendingQueues[conversationId]
                    q != null && q.isNotEmpty()
                }
                if (!hasMore) break
            }
        } catch (e: Exception) {
            aiLog("ERR", "Worker crashed conv=${shortConv(conversationId)}: ${e.message}", "ERROR")
        } finally {
            queueMutex.withLock {
                activeWorkers.remove(conversationId)
                val q = pendingQueues[conversationId]
                if (q != null && q.isNotEmpty() && activeWorkers.add(conversationId)) {
                    context.coroutineScope.launch(Dispatchers.IO) {
                        runConversationWorker(conversationId)
                    }
                } else if (q != null && q.isEmpty()) {
                    pendingQueues.remove(conversationId)
                }
            }
        }
    }

    private suspend fun processBatchTurn(
        conversationId: String,
        batch: List<PendingIncomingMessage>,
    ) {
        val cfg = context.config.messaging.autoReply
        val lastItem = batch.last()
        val senderName = lastItem.senderName
        val provider = cfg.aiProvider.get().ifBlank { "gemini" }

        // Multimodal decoding for enabled Snaps, Chat Photos/Videos, and Voice Notes (Gemini)
        var inlineMedia: AutoReplyMediaHelper.InlineMediaData? = null
        var mediaItemRef: PendingIncomingMessage? = null
        if (provider == "gemini") {
            val mediaItem = batch.lastOrNull { item ->
                when (item.contentType) {
                    ContentType.SNAP, ContentType.TINY_SNAP -> cfg.aiReplyToSnaps.get()
                    ContentType.EXTERNAL_MEDIA, ContentType.SHARE -> cfg.aiReplyToMedia.get()
                    ContentType.NOTE -> cfg.aiReplyToVoiceNotes.get()
                    else -> false
                }
            }
            if (mediaItem != null) {
                mediaItemRef = mediaItem
                aiLog("VISION", "Decoding incoming ${mediaItem.contentType?.name} from $senderName...")
                inlineMedia = AutoReplyMediaHelper.extractInlineMedia(context, mediaItem.message, mediaItem.contentType)
                if (inlineMedia != null) {
                    val kb = (inlineMedia.base64Data.length * 3) / 4096
                    aiLog("VISION", "Extracted ${inlineMedia.kind.name} (${inlineMedia.mimeType}, ~${kb}KB) for Gemini")
                } else {
                    aiLog("VISION", "Media payload unavailable — falling back to text description", "WARN")
                }
            }
        }

        val combinedUserMessage = batch.joinToString("\n") { item ->
            val attachedKind = if (inlineMedia != null && item === mediaItemRef) inlineMedia.kind else null
            formatMessageForPrompt(item.extractedText, item.contentType, attachedKind)
        }.trim()

        if (combinedUserMessage.isBlank() && inlineMedia == null) {
            aiLog("SKIP", "Empty batch payload for $senderName")
            return
        }

        val replyText = generateAiReplyWithRotation(
            conversationId = conversationId,
            senderName = senderName,
            combinedUserMessage = combinedUserMessage,
            inlineMedia = inlineMedia,
        )

        if (replyText.isBlank()) {
            aiLog("WARN", "No reply generated for $senderName (conv=${shortConv(conversationId)}) — nothing sent to user", "WARN")
            return
        }

        // Strict safety guard: NEVER send any API/system error string to a Snapchat user!
        if (looksLikeErrorResponse(replyText)) {
            aiLog("ERR", "Blocked error-like reply from being sent to $senderName: \"${previewText(replyText, 120)}\"", "ERROR")
            return
        }

        val maxChars = cfg.aiMaxResponseChars.get()
        val finalReply = if (maxChars > 0 && replyText.length > maxChars) {
            replyText.take(maxChars).trimEnd()
        } else {
            replyText
        }

        // Save turn to persistent history ONLY after successful AI reply
        if (cfg.aiHistoryLimit.get() > 0) {
            store.appendSuccessfulTurn(
                conversationId = conversationId,
                userContent = combinedUserMessage,
                senderName = senderName,
                contentType = lastItem.contentType?.name,
                botReply = finalReply,
            )
        }

        sendAutoReply(
            conversationId = conversationId,
            senderName = senderName,
            message = finalReply,
            lastMessageId = lastItem.messageId,
            markAsRead = cfg.aiMarkAsRead.get(),
        )
    }

    private fun looksLikeErrorResponse(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return true
        val lower = trimmed.lowercase(Locale.ROOT)
        if (lower.startsWith("<!doctype html") || lower.startsWith("<html")) return true
        if (lower.startsWith("{\"error\"") || lower.startsWith("{ \"error\"")) return true
        if (lower.startsWith("error:") || lower.startsWith("http 4") || lower.startsWith("http 5")) return true
        if (lower.contains("resource_exhausted") || lower.contains("api_key_invalid") || lower.contains("quota exceeded")) return true
        if (lower.contains("rate limit exceeded") && lower.contains("api")) return true
        return false
    }

    private fun resolveModelName(provider: String, configuredModel: String): String {
        val raw = configuredModel.trim()
        return when (provider) {
            "gemini" -> when {
                raw.isBlank() -> DEFAULT_GEMINI_MODEL
                raw.equals("gemini-3.1-flash-lite", ignoreCase = true) -> DEFAULT_GEMINI_MODEL
                else -> raw
            }
            "openai" -> raw.ifBlank { "gpt-4o-mini" }
            "deepseek" -> raw.ifBlank { "deepseek-chat" }
            "openrouter" -> raw.ifBlank { "deepseek/deepseek-r1-0528:free" }
            else -> raw.ifBlank { DEFAULT_GEMINI_MODEL }
        }
    }

    private suspend fun generateAiReplyWithRotation(
        conversationId: String,
        senderName: String,
        combinedUserMessage: String,
        inlineMedia: AutoReplyMediaHelper.InlineMediaData?,
    ): String {
        val cfg = context.config.messaging.autoReply
        val provider = cfg.aiProvider.get().ifBlank { "gemini" }
        val model = resolveModelName(provider, cfg.aiModel.get())
        val temperature = resolveTemperature(cfg.aiTemperature.get())
        val rpmLimit = cfg.aiKeyRpmLimit.get().coerceIn(1, 60)

        val allKeys = store.parseApiKeys(cfg.aiApiKey.get())
        if (allKeys.isEmpty()) {
            notifyAiAlert("AutoReply: No API key configured in Settings")
            aiLog("ERR", "Cannot reply to $senderName — no API keys configured!", "ERROR")
            return ""
        }

        val availableKeys = store.getAvailableKeys(allKeys).toMutableList()
        if (availableKeys.isEmpty()) {
            notifyAiAlert("AutoReply: All ${allKeys.size} API keys are rate-limited or invalid")
            aiLog("ERR", "All ${allKeys.size} API keys are currently blocked/invalid!", "ERROR")
            return ""
        }

        var currentKeyIndex = store.getCurrentKeyIndex(availableKeys.size)
        val hasInlineMedia = inlineMedia != null && provider == "gemini"
        if (hasInlineMedia) {
            val pinned = availableKeys[currentKeyIndex]
            availableKeys.clear()
            availableKeys.add(pinned)
            currentKeyIndex = 0
        }

        val historyLimit = cfg.aiHistoryLimit.get().coerceIn(0, AutoReplyStore.MAX_STORED_HISTORY)
        val historyEntries = if (historyLimit > 0) {
            store.getHistory(conversationId, historyLimit)
        } else {
            emptyList()
        }

        val rolePrompt = store.getCustomRole(conversationId)
            ?: cfg.aiRolePrompt.get().takeIf { it.isNotBlank() }
            ?: "You are a real, casual person chatting on Snapchat. Reply naturally, briefly, and match the user's tone and language."

        val structuredPrompt = buildStructuredPrompt(
            role = rolePrompt,
            historyEntries = historyEntries,
            senderName = senderName,
            userMessage = combinedUserMessage,
            inlineMediaKind = if (hasInlineMedia) inlineMedia?.kind else null,
            timezoneId = cfg.aiTimezone.get().trim(),
        )

        val retriesPerKey = 2
        val totalAttempts = (availableKeys.size * retriesPerKey).coerceAtLeast(1)
        var prohibitedTries = 0

        for (attempt in 0 until totalAttempts) {
            if (availableKeys.isEmpty()) break
            if (currentKeyIndex >= availableKeys.size) currentKeyIndex = 0

            val activeKey = availableKeys[currentKeyIndex]
            val keyNum = currentKeyIndex + 1

            store.enforceLocalRpmLimit(activeKey, rpmLimit)

            val t0 = System.currentTimeMillis()
            aiLog(
                "KEY",
                "Attempt ${attempt + 1}/$totalAttempts | key #$keyNum/${availableKeys.size} (${maskKey(activeKey)}) | rpm_cap=$rpmLimit"
            )
            aiLog(
                "API",
                "POST $provider/$model | temp=$temperature | to=$senderName | history=${historyEntries.size} | media=${inlineMedia?.kind?.name ?: "TEXT"}"
            )

            val result = runCatching {
                performProviderRequest(
                    provider = provider,
                    model = model,
                    apiKey = activeKey,
                    rolePrompt = rolePrompt,
                    structuredPrompt = structuredPrompt,
                    temperature = temperature,
                    inlineMedia = if (hasInlineMedia) inlineMedia else null,
                )
            }

            if (result.isSuccess) {
                val reply = result.getOrNull().orEmpty().trim()
                val elapsedSec = String.format(Locale.US, "%.2f", (System.currentTimeMillis() - t0) / 1000.0)
                if (reply.isNotEmpty()) {
                    store.saveCurrentKeyIndex(currentKeyIndex)
                    aiLog("API", "200 OK (${elapsedSec}s) -> ${reply.length} chars: \"${previewText(reply)}\"")
                    return reply
                }
                aiLog("WARN", "Empty response body from $provider/$model (${elapsedSec}s)", "WARN")
            }

            val err = result.exceptionOrNull()
            val rawError = err?.message.orEmpty()
            val lower = rawError.lowercase(Locale.ROOT)
            val elapsedSec = String.format(Locale.US, "%.2f", (System.currentTimeMillis() - t0) / 1000.0)

            // Case 1: Safety / Prohibited content block
            if (err is PermanentSafetyBlockException ||
                lower.contains("prohibited_content") ||
                lower.contains("block_reason") ||
                lower.contains("candidates is empty") ||
                lower.contains("safety")
            ) {
                prohibitedTries++
                aiLog("WARN", "Safety block on key #$keyNum (${elapsedSec}s) [$prohibitedTries/3]: ${previewText(rawError, 120)}", "WARN")
                if (!hasInlineMedia && availableKeys.size > 1) {
                    currentKeyIndex = (currentKeyIndex + 1) % availableKeys.size
                }
                if (prohibitedTries >= 3) {
                    notifyAiAlert("AutoReply: Prompt blocked by safety filter after 3 tries")
                    aiLog("ERR", "Aborted after 3 safety filter blocks", "ERROR")
                    return ""
                }
                continue
            }

            // Case 2: Invalid / Dead / Suspended API Key
            if (lower.contains("api_key_invalid") ||
                lower.contains("api key not found") ||
                lower.contains("consumer_suspended") ||
                lower.contains("invalid_api_key") ||
                lower.contains("http 401") ||
                (lower.contains("http 403") && (lower.contains("api key") || lower.contains("permission_denied")))
            ) {
                notifyAiAlert("AutoReply: Key #$keyNum is DEAD/invalid. Rotating...")
                aiLog("KEY", "Key #$keyNum (${maskKey(activeKey)}) marked INVALID — removing & rotating: ${previewText(rawError, 120)}", "ERROR")
                store.markKeyInvalid(activeKey)
                availableKeys.removeAt(currentKeyIndex)
                if (availableKeys.isEmpty()) break
                currentKeyIndex %= availableKeys.size
                continue
            }

            // Case 3: Quota / Rate-limit (429 / RESOURCE_EXHAUSTED)
            if (lower.contains("429") || lower.contains("resource_exhausted") || lower.contains("rate limit")) {
                if (lower.contains("requestsperday") || lower.contains("per_day") || lower.contains("daily")) {
                    notifyAiAlert("AutoReply: Key #$keyNum hit RPD daily limit (blocked 24h)")
                    aiLog("KEY", "Key #$keyNum (${maskKey(activeKey)}) hit RPD limit -> blocked 24h, rotating", "WARN")
                    store.blockKeyRpd(activeKey)
                    availableKeys.removeAt(currentKeyIndex)
                    if (availableKeys.isEmpty()) break
                    currentKeyIndex %= availableKeys.size
                } else {
                    aiLog("KEY", "Key #$keyNum (${maskKey(activeKey)}) hit 429 RPM -> cooling down 60s, rotating", "WARN")
                    store.blockKeyRpm(activeKey, seconds = 60L)
                    if (!hasInlineMedia && availableKeys.size > 1) {
                        currentKeyIndex = (currentKeyIndex + 1) % availableKeys.size
                    }
                    delay(4_000L)
                }
                continue
            }

            // Case 4: Model not found (404) — fail fast so user sees exact model error immediately
            if (lower.contains("http 404")) {
                notifyAiAlert("AutoReply: Model '$model' not found (HTTP 404)")
                aiLog("ERR", "HTTP 404 for $provider/$model (${elapsedSec}s): ${previewText(rawError, 160)}", "ERROR")
                return ""
            }

            // Case 5: Transient network/server error -> rotate & retry
            aiLog("WARN", "Request failed (${elapsedSec}s) on key #$keyNum: ${previewText(rawError, 160)}", "WARN")
            if (!hasInlineMedia && availableKeys.size > 1) {
                currentKeyIndex = (currentKeyIndex + 1) % availableKeys.size
            }
            delay(2_000L)
        }

        aiLog("ERR", "All retry attempts exhausted for $senderName (conv=${shortConv(conversationId)})", "ERROR")
        return ""
    }

    private fun buildStructuredPrompt(
        role: String,
        historyEntries: List<AutoReplyStore.StoredChatEntry>,
        senderName: String,
        userMessage: String,
        inlineMediaKind: AutoReplyMediaHelper.MediaKind?,
        timezoneId: String,
    ): String {
        val tz = if (timezoneId.isNotBlank()) TimeZone.getTimeZone(timezoneId) else TimeZone.getDefault()
        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss z", Locale.US).apply { timeZone = tz }
        val timestamp = sdf.format(Date())

        val historyText = if (historyEntries.isEmpty()) {
            "No previous chat history."
        } else {
            historyEntries.joinToString("\n") { entry ->
                val who = if (entry.role == "assistant") "You" else (entry.senderName ?: senderName)
                "$who: ${entry.content}"
            }
        }

        val sb = StringBuilder()
        sb.append("Current Time: ").append(timestamp).append("\n\n")
        sb.append("Role:\n").append(role).append("\n\n")
        sb.append("Chat History:\n").append(historyText).append("\n\n")
        sb.append("User Current Message ($senderName):\n").append(userMessage)
        when (inlineMediaKind) {
            AutoReplyMediaHelper.MediaKind.IMAGE ->
                sb.append("\n\n[Attached photo/snap from $senderName is included above. React naturally to what you see in the image.]")
            AutoReplyMediaHelper.MediaKind.VIDEO ->
                sb.append("\n\n[Attached video snap/clip from $senderName is included above. React naturally to what happens in the video.]")
            AutoReplyMediaHelper.MediaKind.AUDIO ->
                sb.append("\n\n[Attached voice note from $senderName is included above. Listen carefully to what they said and reply naturally in text.]")
            null -> {}
        }
        return sb.toString()
    }

    private suspend fun performProviderRequest(
        provider: String,
        model: String,
        apiKey: String,
        rolePrompt: String,
        structuredPrompt: String,
        temperature: Double,
        inlineMedia: AutoReplyMediaHelper.InlineMediaData?,
    ): String = withTimeout(API_TIMEOUT_SECONDS * 1000L) {
        withContext(Dispatchers.IO) {
            when (provider) {
                "gemini" -> performGeminiRequest(model, apiKey, structuredPrompt, temperature, inlineMedia)
                "openai", "deepseek", "openrouter" -> performOpenAiCompatRequest(
                    provider = provider,
                    model = model,
                    apiKey = apiKey,
                    rolePrompt = rolePrompt,
                    structuredPrompt = structuredPrompt,
                    temperature = temperature,
                )
                else -> throw IllegalArgumentException("Unsupported AI provider: $provider")
            }
        }
    }

    private fun performGeminiRequest(
        model: String,
        apiKey: String,
        structuredPrompt: String,
        temperature: Double,
        inlineMedia: AutoReplyMediaHelper.InlineMediaData?,
    ): String {
        val parts = JsonArray()
        if (inlineMedia != null) {
            parts.add(JsonObject().apply {
                add("inline_data", JsonObject().apply {
                    addProperty("mime_type", inlineMedia.mimeType)
                    addProperty("data", inlineMedia.base64Data)
                })
            })
        }
        parts.add(JsonObject().apply { addProperty("text", structuredPrompt) })

        val payload = JsonObject().apply {
            add("contents", JsonArray().apply {
                add(JsonObject().apply {
                    addProperty("role", "user")
                    add("parts", parts)
                })
            })
            add("safetySettings", JsonArray().apply {
                GEMINI_SAFETY_CATEGORIES.forEach { cat ->
                    add(JsonObject().apply {
                        addProperty("category", cat)
                        addProperty("threshold", "BLOCK_NONE")
                    })
                }
            })
            add("generationConfig", JsonObject().apply {
                addProperty("temperature", temperature)
                addProperty("maxOutputTokens", 512)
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
                throw IllegalStateException("HTTP ${resp.code}: ${body.take(300)}")
            }

            val root = JsonParser.parseString(body).asJsonObject
            val blockReason = root.getAsJsonObject("promptFeedback")?.get("blockReason")?.asString
            if (!blockReason.isNullOrBlank()) {
                throw PermanentSafetyBlockException("block_reason=$blockReason")
            }

            val candidates = root.getAsJsonArray("candidates")
            if (candidates == null || candidates.size() == 0) {
                throw PermanentSafetyBlockException("candidates is empty")
            }

            val firstCandidate = candidates[0].asJsonObject
            val finishReason = firstCandidate.get("finishReason")?.asString
            if (finishReason == "SAFETY" || finishReason == "PROHIBITED_CONTENT" || finishReason == "BLOCKLIST") {
                throw PermanentSafetyBlockException("finishReason=$finishReason")
            }

            val responseParts = firstCandidate.getAsJsonObject("content")?.getAsJsonArray("parts")
            val textBuilder = StringBuilder()
            responseParts?.forEach { el ->
                val partObj = el.asJsonObject
                val isThought = partObj.get("thought")?.asBoolean == true
                if (!isThought) {
                    val piece = partObj.get("text")?.asString
                    if (!piece.isNullOrEmpty()) textBuilder.append(piece)
                }
            }
            return textBuilder.toString().trim()
        }
    }

    private fun performOpenAiCompatRequest(
        provider: String,
        model: String,
        apiKey: String,
        rolePrompt: String,
        structuredPrompt: String,
        temperature: Double,
    ): String {
        val payload = JsonObject().apply {
            addProperty("model", model)
            add("messages", JsonArray().apply {
                add(JsonObject().apply {
                    addProperty("role", "system")
                    addProperty("content", rolePrompt)
                })
                add(JsonObject().apply {
                    addProperty("role", "user")
                    addProperty("content", structuredPrompt)
                })
            })
            addProperty("max_tokens", 512)
            addProperty("temperature", temperature)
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
                .addHeader("HTTP-Referer", "https://hollowify.app")
                .addHeader("X-Title", "Hollowify")
        }

        val request = reqBuilder
            .post(payload.toString().toRequestBody("application/json".toMediaType()))
            .build()

        httpClient.newCall(request).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("HTTP ${resp.code}: ${body.take(300)}")
            }
            return JsonParser.parseString(body)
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

    private fun extractMessageText(message: Message, contentType: ContentType?): String {
        return try {
            val content = message.messageContent
            val bytes = content?.content
            val directText = bytes?.getMessageText(contentType ?: content.contentType ?: ContentType.CHAT)?.trim()
            if (!directText.isNullOrBlank()) return directText

            if (bytes != null && bytes.isNotEmpty()) {
                val reader = ProtoReader(bytes)
                val protoText = reader.getString(2, 1)
                    ?: reader.getString(4, 4, 2, 1)
                    ?: reader.getString(7, 11, 1)
                    ?: reader.getString(11, 1)
                if (!protoText.isNullOrBlank()) return protoText.trim()
            }

            when (contentType) {
                ContentType.SNAP, ContentType.TINY_SNAP -> "[Snap]"
                ContentType.EXTERNAL_MEDIA, ContentType.SHARE -> "[Chat Photo/Video]"
                ContentType.NOTE -> "[Voice Note]"
                ContentType.STORY_REPLY -> "[Story Reply]"
                else -> ""
            }
        } catch (e: Exception) {
            aiLog("WARN", "extractMessageText fallback error: ${e.message}", "WARN")
            ""
        }
    }

    private fun formatMessageForPrompt(
        content: String,
        contentType: ContentType?,
        attachedKind: AutoReplyMediaHelper.MediaKind?,
    ): String {
        return when (contentType) {
            ContentType.SNAP, ContentType.TINY_SNAP -> when (attachedKind) {
                AutoReplyMediaHelper.MediaKind.IMAGE -> "sent a photo snap"
                AutoReplyMediaHelper.MediaKind.VIDEO -> "sent a video snap"
                else -> "sent a snap ($content)"
            }
            ContentType.EXTERNAL_MEDIA, ContentType.SHARE -> when (attachedKind) {
                AutoReplyMediaHelper.MediaKind.IMAGE -> "shared a photo in chat"
                AutoReplyMediaHelper.MediaKind.VIDEO -> "shared a video in chat"
                else -> "shared chat media ($content)"
            }
            ContentType.NOTE -> if (attachedKind == AutoReplyMediaHelper.MediaKind.AUDIO) {
                "sent a voice note"
            } else {
                "sent a voice note ($content)"
            }
            ContentType.STORY_REPLY -> "replied to your story: $content"
            else -> content
        }
    }

    private fun sendTypingNotificationSafe(conversationId: String, senderName: String) {
        runCatching {
            messagingFeature.conversationManager?.sendTypingNotification(conversationId)
            aiLog("TYPING", "Sent typing indicator to $senderName (conv=${shortConv(conversationId)})")
        }
    }

    private fun sendAutoReply(
        conversationId: String,
        senderName: String,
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
                        aiLog("SENT", "Delivered to $senderName (conv=${shortConv(conversationId)}) | markRead=$markAsRead | \"${previewText(message)}\"")
                        if (markAsRead && lastMessageId != null) {
                            runCatching {
                                context.feature(StealthMode::class).addDisplayedMessageException(lastMessageId)
                                messagingFeature.conversationManager?.displayedMessages(conversationId, lastMessageId)
                            }
                        }
                    },
                    onError = { error ->
                        aiLog("ERR", "Snapchat failed to send reply to $senderName: $error", "ERROR")
                    }
                )
            } catch (e: Exception) {
                aiLog("ERR", "Exception while sending reply to $senderName: ${e.message}", "ERROR")
            }
        }
    }

    private fun notifyAiAlert(text: String) {
        if (!context.config.messaging.autoReply.aiNotifyErrors.get()) return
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

    private fun performCleanup() {
        lastCleanup.set(System.currentTimeMillis())
        if (processedMessages.size > MAX_PROCESSED_MESSAGES) {
            processedMessages.clear()
        }
    }
}
