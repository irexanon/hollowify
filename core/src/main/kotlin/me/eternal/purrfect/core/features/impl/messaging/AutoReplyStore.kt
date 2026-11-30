package me.eternal.purrfect.core.features.impl.messaging

import com.google.gson.Gson
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import me.eternal.purrfect.core.ModContext
import java.io.File
import java.util.ArrayDeque
import java.util.concurrent.ConcurrentHashMap

class AutoReplyStore(private val context: ModContext) {
    companion object {
        const val MAX_STORED_HISTORY = 50
        private const val RPM_WINDOW_MS = 60_000L
        private const val RPD_BLOCK_MS = 24L * 60L * 60L * 1000L
        private const val STORE_FILE_NAME = "purrfect_autoreply_store.json"
    }

    data class KeyLimitRecord(
        var rpmBlockUntilMs: Long = 0L,
        var rpdBlockUntilMs: Long = 0L,
        var invalid: Boolean = false,
        var invalidatedAtMs: Long = 0L,
    )

    data class StoredChatEntry(
        val role: String, // "user" or "assistant"
        val senderName: String? = null,
        val content: String,
        val contentType: String? = null,
        val timestampMs: Long = System.currentTimeMillis(),
    )

    private data class PersistedData(
        var currentKeyIndex: Int = 0,
        var keyLimits: MutableMap<String, KeyLimitRecord> = mutableMapOf(),
        var customRoles: MutableMap<String, String> = mutableMapOf(),
        var chatHistories: MutableMap<String, MutableList<StoredChatEntry>> = mutableMapOf(),
    )

    private val gson = Gson()
    private val storeMutex = Mutex()
    private val rpmMutex = Mutex()
    private val keyRequestTimes = ConcurrentHashMap<String, ArrayDeque<Long>>()

    @Volatile
    private var loaded = false
    private var data = PersistedData()

    private fun storeFile(): File = File(context.androidContext.filesDir, STORE_FILE_NAME)

    private fun ensureLoadedLocked() {
        if (loaded) return
        loaded = true
        val file = storeFile()
        if (!file.exists()) return
        runCatching {
            val raw = file.readText(Charsets.UTF_8)
            if (raw.isNotBlank()) {
                val parsed = gson.fromJson(raw, PersistedData::class.java)
                if (parsed != null) {
                    data = PersistedData(
                        currentKeyIndex = parsed.currentKeyIndex,
                        keyLimits = parsed.keyLimits ?: mutableMapOf(),
                        customRoles = parsed.customRoles ?: mutableMapOf(),
                        chatHistories = parsed.chatHistories ?: mutableMapOf(),
                    )
                }
            }
        }.onFailure {
            context.log.warn("Failed to load AutoReplyStore: ${it.message}")
        }
    }

    private fun persistLocked() {
        runCatching {
            val file = storeFile()
            val tmp = File(file.parentFile, "$STORE_FILE_NAME.tmp")
            tmp.writeText(gson.toJson(data), Charsets.UTF_8)
            if (!tmp.renameTo(file)) {
                file.writeText(tmp.readText(Charsets.UTF_8), Charsets.UTF_8)
                tmp.delete()
            }
        }.onFailure {
            context.log.warn("Failed to persist AutoReplyStore: ${it.message}")
        }
    }

    fun parseApiKeys(rawKeys: String): List<String> {
        if (rawKeys.isBlank()) return emptyList()
        return rawKeys
            .split('\n', '\r', ',', ';')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
    }

    suspend fun getAvailableKeys(allKeys: List<String>): List<String> = storeMutex.withLock {
        ensureLoadedLocked()
        val now = System.currentTimeMillis()
        allKeys.filter { key ->
            val rec = data.keyLimits[key] ?: return@filter true
            if (rec.invalid) return@filter false
            if (rec.rpmBlockUntilMs > now) return@filter false
            if (rec.rpdBlockUntilMs > now) return@filter false
            true
        }
    }

    suspend fun getCurrentKeyIndex(availableCount: Int): Int = storeMutex.withLock {
        ensureLoadedLocked()
        if (availableCount <= 0) return@withLock 0
        val idx = data.currentKeyIndex
        if (idx in 0 until availableCount) idx else 0
    }

    suspend fun saveCurrentKeyIndex(index: Int) = storeMutex.withLock {
        ensureLoadedLocked()
        if (data.currentKeyIndex != index) {
            data.currentKeyIndex = index
            persistLocked()
        }
    }

    suspend fun blockKeyRpm(apiKey: String, seconds: Long = 60L) = storeMutex.withLock {
        ensureLoadedLocked()
        val now = System.currentTimeMillis()
        val rec = data.keyLimits.getOrPut(apiKey) { KeyLimitRecord() }
        if (rec.rpmBlockUntilMs > now) return@withLock
        rec.rpmBlockUntilMs = now + (seconds * 1000L)
        persistLocked()
    }

    suspend fun blockKeyRpd(apiKey: String) = storeMutex.withLock {
        ensureLoadedLocked()
        val now = System.currentTimeMillis()
        val rec = data.keyLimits.getOrPut(apiKey) { KeyLimitRecord() }
        if (rec.rpdBlockUntilMs > now) return@withLock
        rec.rpdBlockUntilMs = now + RPD_BLOCK_MS
        persistLocked()
    }

    suspend fun markKeyInvalid(apiKey: String) = storeMutex.withLock {
        ensureLoadedLocked()
        val rec = data.keyLimits.getOrPut(apiKey) { KeyLimitRecord() }
        rec.invalid = true
        rec.invalidatedAtMs = System.currentTimeMillis()
        persistLocked()
    }

    suspend fun enforceLocalRpmLimit(apiKey: String, rpmLimit: Int) {
        val safeLimit = rpmLimit.coerceAtLeast(1)
        var waitMs = 0L
        rpmMutex.withLock {
            val now = System.currentTimeMillis()
            val q = keyRequestTimes.getOrPut(apiKey) { ArrayDeque() }
            while (q.isNotEmpty() && now - q.peekFirst() > RPM_WINDOW_MS) {
                q.removeFirst()
            }
            if (q.size >= safeLimit) {
                waitMs = (RPM_WINDOW_MS - (now - q.peekFirst())).coerceAtLeast(50L)
            } else {
                q.addLast(now)
            }
        }
        if (waitMs > 0L) {
            delay(waitMs)
            rpmMutex.withLock {
                val now = System.currentTimeMillis()
                val q = keyRequestTimes.getOrPut(apiKey) { ArrayDeque() }
                while (q.isNotEmpty() && now - q.peekFirst() > RPM_WINDOW_MS) {
                    q.removeFirst()
                }
                q.addLast(now)
            }
        }
    }

    suspend fun getCustomRole(conversationId: String): String? = storeMutex.withLock {
        ensureLoadedLocked()
        data.customRoles[conversationId]?.takeIf { it.isNotBlank() }
    }

    suspend fun setCustomRole(conversationId: String, role: String?) = storeMutex.withLock {
        ensureLoadedLocked()
        val cleaned = role?.trim().orEmpty()
        if (cleaned.isEmpty()) {
            data.customRoles.remove(conversationId)
        } else {
            data.customRoles[conversationId] = cleaned
        }
        // Reset history on role change so new persona takes effect immediately (matches chat.py /role)
        data.chatHistories.remove(conversationId)
        persistLocked()
    }

    suspend fun getHistory(conversationId: String, limit: Int): List<StoredChatEntry> = storeMutex.withLock {
        ensureLoadedLocked()
        val list = data.chatHistories[conversationId] ?: return@withLock emptyList()
        val cutoff = System.currentTimeMillis() - (7L * 24L * 60L * 60L * 1000L)
        list.removeAll { it.timestampMs < cutoff }
        if (limit <= 0) list.toList() else list.takeLast(limit)
    }

    suspend fun appendSuccessfulTurn(
        conversationId: String,
        userContent: String,
        senderName: String?,
        contentType: String?,
        botReply: String,
    ) = storeMutex.withLock {
        ensureLoadedLocked()
        val list = data.chatHistories.getOrPut(conversationId) { mutableListOf() }
        val now = System.currentTimeMillis()
        if (userContent.isNotBlank()) {
            list.add(
                StoredChatEntry(
                    role = "user",
                    senderName = senderName,
                    content = userContent,
                    contentType = contentType,
                    timestampMs = now,
                )
            )
        }
        if (botReply.isNotBlank()) {
            list.add(
                StoredChatEntry(
                    role = "assistant",
                    senderName = null,
                    content = botReply,
                    contentType = "CHAT",
                    timestampMs = now + 1L,
                )
            )
        }
        while (list.size > MAX_STORED_HISTORY) {
            list.removeAt(0)
        }
        persistLocked()
    }

    suspend fun clearHistory(conversationId: String) = storeMutex.withLock {
        ensureLoadedLocked()
        if (data.chatHistories.remove(conversationId) != null) {
            persistLocked()
        }
    }
}
