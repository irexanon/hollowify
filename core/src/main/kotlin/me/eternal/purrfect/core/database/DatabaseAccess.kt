package me.eternal.purrfect.core.database

import android.content.ContentValues
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteDatabase.OpenParams
import android.database.sqlite.SQLiteDatabaseCorruptException
import me.eternal.purrfect.common.data.ContentType
import me.eternal.purrfect.common.database.DatabaseObject
import me.eternal.purrfect.common.database.impl.*
import me.eternal.purrfect.common.util.ktx.getBlobOrNull
import me.eternal.purrfect.common.util.ktx.getIntOrNull
import me.eternal.purrfect.common.util.ktx.getInteger
import me.eternal.purrfect.common.util.ktx.getStringOrNull
import me.eternal.purrfect.common.util.protobuf.ProtoReader
import me.eternal.purrfect.core.ModContext
import me.eternal.purrfect.core.wrapper.impl.toSnapUUID
import me.eternal.purrfect.nativelib.NativeLib
import java.util.Optional
import java.util.concurrent.ConcurrentHashMap


data class FeedSortStats(
    val conversationId: String,
    val conversationType: Int?,
    val lastUpdatedTimestamp: Long,
    val streakCount: Int,
    val streakExpirationMs: Long,
    val consecutiveUnopenedSentSnaps: Int,
    val totalUnopenedSentSnaps: Int,
    val latestSentSnapTimestamp: Long,
)

enum class DatabaseType(
    val fileName: String
) {
    MAIN("main.db"),
    CORE("core.db"),
    ARROYO("arroyo.db"),
    SIMPLE_DB_HELPER("simple_db_helper.db")
}

class DatabaseAccess(
    private val context: ModContext
) {
    private val openedDatabases = ConcurrentHashMap<DatabaseType, SQLiteDatabase>()
    private val openedWriteDatabases = ConcurrentHashMap<DatabaseType, SQLiteDatabase>()
    private val dbOpenLock = Any()

    private data class CachedEntry<T>(val value: T?, val timestampMs: Long)
    private val friendInfoCache = ConcurrentHashMap<String, CachedEntry<FriendInfo>>()
    private val conversationTypeCache = ConcurrentHashMap<String, CachedEntry<Int>>()

    private fun <T> getOrLoadCached(
        cache: ConcurrentHashMap<String, CachedEntry<T>>,
        key: String,
        ttlMs: Long,
        maxEntries: Int = 512,
        loader: () -> T?
    ): T? {
        val now = System.currentTimeMillis()
        cache[key]?.takeIf { now - it.timestampMs < ttlMs }?.let { return it.value }
        val loaded = loader()
        if (cache.size >= maxEntries) {
            cache.clear()
        }
        cache[key] = CachedEntry(loaded, now)
        return loaded
    }

    private val hasArroyoConversationTable by lazy {
        useDatabase(DatabaseType.ARROYO)?.performOperation {
            safeRawQuery("SELECT name FROM sqlite_master WHERE type = 'table' AND name = 'conversation'")?.use { query ->
                query.moveToFirst() && query.getStringOrNull("name") == "conversation"
            }
        } == true
    }

    private val hasMainFriendsFeedView by lazy {
        useDatabase(DatabaseType.MAIN)?.performOperation {
            safeRawQuery("SELECT name FROM sqlite_master WHERE name = 'FriendsFeedView'")?.use { query ->
                query.moveToFirst() && query.getStringOrNull("name") == "FriendsFeedView"
            }
        } == true
    }

    private val hasArroyoUserConversationTable by lazy {
        useDatabase(DatabaseType.ARROYO)?.performOperation {
            safeRawQuery("SELECT name FROM sqlite_master WHERE type = 'table' AND name = 'user_conversation'")?.use { query ->
                query.moveToFirst() && query.getStringOrNull("name") == "user_conversation"
            }
        } == true
    }

    private fun useDatabase(database: DatabaseType, writeMode: Boolean = false): SQLiteDatabase? {
        val cache = if (writeMode) openedWriteDatabases else openedDatabases
        cache[database]?.takeIf { it.isOpen }?.let { return it }

        return synchronized(dbOpenLock) {
            cache[database]?.takeIf { it.isOpen }?.let { return@synchronized it }

            val dbPath = context.androidContext.getDatabasePath(database.fileName)
            if (!dbPath.exists()) return@synchronized null

            runCatching {
                SQLiteDatabase.openDatabase(
                    dbPath,
                    OpenParams.Builder()
                        .setOpenFlags(
                            if (writeMode) SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.ENABLE_WRITE_AHEAD_LOGGING
                            else SQLiteDatabase.OPEN_READONLY
                        )
                        .setErrorHandler {
                            context.androidContext.deleteDatabase(dbPath.absolutePath)
                            context.softRestartApp()
                        }.build()
                )
            }.onFailure {
                context.log.error("Failed to open database ${database.fileName}!", it)
            }.getOrNull()?.also {
                cache[database] = it
            }
        }
    }

    private fun <T> SQLiteDatabase.performOperation(query: SQLiteDatabase.() -> T?): T? {
        return runCatching {
            if (NativeLib.initialized && openedWriteDatabases[DatabaseType.ARROYO] == this) {
                var result: T? = null
                context.native.lockNativeDatabase(DatabaseType.ARROYO.fileName) {
                    result = query()
                }
                result
            } else synchronized(this) {
                query()
            }
        }.onFailure {
            context.log.error("Database operation failed", it)
        }.getOrNull()
    }

    private fun SQLiteDatabase.safeRawQuery(query: String, args: Array<String>? = null): Cursor? {
        return runCatching {
            rawQuery(query, args)
        }.onFailure {
            if (it !is SQLiteDatabaseCorruptException) {
                context.log.error("Failed to execute query $query", it)
                return@onFailure
            }
            context.longToast(
                context.translation.format(
                    "toast_database_corrupted",
                    "path" to this.path
                )
            )
            context.androidContext.deleteDatabase(this.path)
            context.crash("Database ${this.path} is corrupted!", it)
        }.getOrNull()
    }

    private val friendDMsCache = ConcurrentHashMap<String, Optional<String>>()
    private val dmOtherParticipantCache = ConcurrentHashMap<String, Optional<String>>()

    fun hasMain(): Boolean = useDatabase(DatabaseType.MAIN)?.isOpen == true
    fun hasArroyo(): Boolean = useDatabase(DatabaseType.ARROYO)?.isOpen == true

    fun init() {
        val prefs = context.androidContext.getSharedPreferences("purrfect_db_health", 0)
        val lastCheck = prefs.getLong("last_integrity_check", 0L)
        val weekMs = 7 * 24 * 60 * 60 * 1000L

        // Skip integrity check if performed within the last 7 days
        if (System.currentTimeMillis() - lastCheck < weekMs) {
            context.log.verbose("Skipping weekly database integrity checks")
            return
        }

        DatabaseType.entries.forEach { type ->
            useDatabase(type, writeMode = true)?.apply {
                rawQuery("PRAGMA integrity_check", null).use { query ->
                    if (!query.moveToFirst() || query.getString(0).lowercase() != "ok") {
                        context.log.error("Failed to perform integrity check on ${type.fileName}")
                        context.androidContext.deleteDatabase(type.fileName)
                    }
                }
            }
        }
        prefs.edit().putLong("last_integrity_check", System.currentTimeMillis()).apply()
    }

    fun finalize() {
        friendInfoCache.clear()
        conversationTypeCache.clear()
        openedDatabases.values.forEach { runCatching { it.close() } }
        openedWriteDatabases.values.forEach { runCatching { it.close() } }
        openedDatabases.clear()
        openedWriteDatabases.clear()
    }

    private fun <T : DatabaseObject> SQLiteDatabase.readDatabaseObject(
        obj: T,
        table: String,
        where: String,
        args: Array<String>
    ): T? = this.safeRawQuery("SELECT * FROM $table WHERE $where", args)?.use {
        if (!it.moveToFirst()) {
            return null
        }
        try {
            obj.write(it)
        } catch (e: Throwable) {
            context.log.error("Failed to read database object", e)
        }
        obj
    }

    val myUserId by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        context.androidContext.getSharedPreferences("user_session_shared_pref", 0).getString("key_user_id", null) ?:
        useDatabase(DatabaseType.ARROYO)?.performOperation {
            safeRawQuery(buildString {
                append("SELECT value FROM required_values WHERE key = 'USERID'")
            }, null)?.use { query ->
                if (!query.moveToFirst()) {
                    return@performOperation null
                }
                query.getStringOrNull("value")!!
            }
        }!!
    }

    fun getFeedEntryByConversationId(conversationId: String): FriendFeedEntry? {
        return useDatabase(DatabaseType.ARROYO)?.performOperation {
            readDatabaseObject(
                FriendFeedEntry(),
                "feed_entry",
                "client_conversation_id = ?",
                arrayOf(conversationId)
            )
        } ?: if (hasMainFriendsFeedView) {
            useDatabase(DatabaseType.MAIN)?.performOperation {
                readDatabaseObject(
                    FriendFeedEntry(),
                    "FriendsFeedView",
                    "key = ?",
                    arrayOf(conversationId)
                )
            }
        } else null
    }

    fun getFriendInfo(userId: String): FriendInfo? {
        return getOrLoadCached(friendInfoCache, userId, ttlMs = 5_000L) {
            useDatabase(DatabaseType.MAIN)?.performOperation {
                readDatabaseObject(
                    FriendInfo(),
                    "FriendWithUsername",
                    "userId = ?",
                    arrayOf(userId)
                )
            }
        }
    }

    fun getFriendOriginalUsername(mutableUsername: String): String? {
        return useDatabase(DatabaseType.MAIN)?.performOperation {
            safeRawQuery(
                "SELECT originalUsername FROM CombinedUsername WHERE mutableUsername = ?",
                arrayOf(mutableUsername)
            )?.use { query ->
                if (!query.moveToFirst()) {
                    return@performOperation null
                }
                query.getStringOrNull("originalUsername")
            }
        }
    }

    fun getFriendInfoByUsername(username: String): FriendInfo? {
        return useDatabase(DatabaseType.MAIN)?.performOperation {
            readDatabaseObject(
                FriendInfo(),
                "FriendWithUsername",
                "usernameForSorting = ?",
                arrayOf(username)
            )
        }
    }

    fun getAllFriends(): List<FriendInfo> {
        return useDatabase(DatabaseType.MAIN)?.performOperation {
            safeRawQuery(
                "SELECT * FROM FriendWithUsername",
                null
            )?.use { query ->
                val list = mutableListOf<FriendInfo>()
                while (query.moveToNext()) {
                    val friendInfo = FriendInfo()
                    try {
                        friendInfo.write(query)
                    } catch (_: Throwable) {}
                    list.add(friendInfo)
                }
                list
            }
        } ?: emptyList()
    }

    fun getFeedEntries(limit: Int, whereClause: String? = null): List<FriendFeedEntry> {
        val entries = mutableListOf<FriendFeedEntry>()
        return useDatabase(DatabaseType.ARROYO)?.performOperation {
            safeRawQuery(
                "SELECT * FROM feed_entry ${whereClause?.let { "WHERE $it" }.orEmpty()} ORDER BY last_updated_timestamp DESC LIMIT ?",
                arrayOf(limit.toString())
            )?.use { query ->
                while (query.moveToNext()) {
                    val friendFeedEntry = FriendFeedEntry()
                    try {
                        friendFeedEntry.write(query)
                    } catch (_: Throwable) {}
                    entries.add(friendFeedEntry)
                }
                entries
            }
        } ?: useDatabase(DatabaseType.MAIN)?.performOperation {
            safeRawQuery(
                "SELECT * FROM FriendsFeedView ORDER BY _id LIMIT ?",
                arrayOf(limit.toString())
            )?.use { query ->
                while (query.moveToNext()) {
                    val friendFeedEntry = FriendFeedEntry()
                    try {
                        friendFeedEntry.write(query)
                    } catch (_: Throwable) {}
                    entries.add(friendFeedEntry)
                }
                entries
            }
        } ?: emptyList()
    }

    fun getConversationMessageFromId(clientMessageId: Long): ConversationMessage? {
        return useDatabase(DatabaseType.ARROYO)?.performOperation {
            readDatabaseObject(
                ConversationMessage(),
                "conversation_message",
                "client_message_id = ?",
                arrayOf(clientMessageId.toString())
            )
        }
    }

    fun getConversationServerMessage(conversationId: String, serverId: Long): ConversationMessage? {
        return useDatabase(DatabaseType.ARROYO)?.performOperation {
            readDatabaseObject(
                ConversationMessage(),
                "conversation_message",
                "client_conversation_id = ? AND server_message_id = ?",
                arrayOf(conversationId, serverId.toString())
            )
        }
    }

    fun getConversationType(conversationId: String): Int? {
        return getOrLoadCached(conversationTypeCache, conversationId, ttlMs = 10_000L) {
            if (hasArroyoConversationTable || !hasArroyoUserConversationTable) {
                getFeedEntryByConversationId(conversationId)?.conversationType
            } else {
                useDatabase(DatabaseType.ARROYO)?.performOperation {
                    safeRawQuery(
                        "SELECT conversation_type FROM user_conversation WHERE client_conversation_id = ?",
                        arrayOf(conversationId)
                    )?.use { query ->
                        if (!query.moveToFirst()) {
                            return@performOperation null
                        }
                        query.getInteger("conversation_type")
                    }
                }
            }
        }
    }

    fun getDMConversationId(userId: String): String? {
        friendDMsCache[userId]?.let { return it.orElse(null) }

        val resolved = if (hasArroyoUserConversationTable) {
            useDatabase(DatabaseType.ARROYO)?.performOperation {
                safeRawQuery(
                    "SELECT client_conversation_id FROM user_conversation WHERE user_id = ? AND conversation_type = 0 LIMIT 1",
                    arrayOf(userId)
                )?.use { query ->
                    if (!query.moveToFirst()) null else query.getStringOrNull("client_conversation_id")
                }
            }
        } else {
            getFeedEntries(1000).firstOrNull { entry ->
                entry.conversationType == 0 && entry.participantsSize == 2 && entry.participants?.contains(userId) == true
            }?.key
        }

        friendDMsCache[userId] = Optional.ofNullable(resolved)
        return resolved
    }

    private fun getConversationParticipantsRaw(conversationId: String): List<String>? {
        if (hasArroyoConversationTable) {
            return useDatabase(DatabaseType.ARROYO)?.performOperation {
                safeRawQuery(
                    "SELECT conversation_metadata FROM conversation WHERE client_conversation_id = ?",
                    arrayOf(conversationId)
                )?.use { query ->
                    val participants = mutableListOf<String>()
                    if (!query.moveToFirst()) {
                        return@performOperation null
                    }
                    val conversationMetadata = ProtoReader(query.getBlobOrNull("conversation_metadata") ?: return@performOperation null)

                    conversationMetadata.eachBuffer(3) {
                        participants.add(getByteArray(1, 1)?.toSnapUUID()?.toString() ?: return@eachBuffer)
                    }

                    participants
                }
            }
        }

        if (!hasArroyoUserConversationTable) {
            return getFeedEntryByConversationId(conversationId)?.participants
        }

        return useDatabase(DatabaseType.ARROYO)?.performOperation {
            safeRawQuery(
                "SELECT user_id FROM user_conversation WHERE client_conversation_id = ?",
                arrayOf(conversationId)
            )?.use { query ->
                if (!query.moveToFirst()) {
                    return@performOperation emptyList()
                }
                val participants = mutableListOf<String>()
                do {
                    query.getStringOrNull("user_id")?.let { participants.add(it) }
                } while (query.moveToNext())
                participants
            }
        }
    }

    fun getDMOtherParticipant(conversationId: String): String? {
        dmOtherParticipantCache[conversationId]?.let { return it.orElse(null) }

        val rawParticipants = getConversationParticipantsRaw(conversationId) ?: return null
        val other = rawParticipants.takeIf { it.size == 2 }?.firstOrNull { it != myUserId }
        if (rawParticipants.isNotEmpty()) {
            dmOtherParticipantCache[conversationId] = Optional.ofNullable(other)
            if (other != null) {
                friendDMsCache[other] = Optional.of(conversationId)
            }
        }
        return other
    }

    fun getStoryEntryFromId(storyId: String): StoryEntry? {
        return useDatabase(DatabaseType.MAIN)?.performOperation  {
            readDatabaseObject(StoryEntry(), "Story", "storyId = ?", arrayOf(storyId))
        }
    }

    fun getConversationParticipants(conversationId: String, useCache: Boolean = true): List<String>? {
        if (useCache) dmOtherParticipantCache[conversationId]?.orElse(null)?.let { return listOf(myUserId, it) }

        return getConversationParticipantsRaw(conversationId)?.also {
            if (!dmOtherParticipantCache.containsKey(conversationId)) {
                dmOtherParticipantCache[conversationId] = Optional.ofNullable(it.takeIf { list -> list.size == 2 }?.firstOrNull { uid -> uid != myUserId })
            }
        }
    }

    fun getMessagesFromConversationId(
        conversationId: String,
        limit: Int,
        page: Int = 0,
    ): List<ConversationMessage>? {
        return useDatabase(DatabaseType.ARROYO)?.performOperation {
            safeRawQuery(
                "SELECT * FROM conversation_message WHERE client_conversation_id = ? ORDER BY creation_timestamp DESC LIMIT ? OFFSET ?",
                arrayOf(conversationId, limit.toString(), (limit * page).toString())
            )?.use { query ->
                if (!query.moveToFirst()) {
                    return@performOperation null
                }
                val messages = mutableListOf<ConversationMessage>()
                do {
                    val message = ConversationMessage()
                    message.write(query)
                    messages.add(message)
                } while (query.moveToNext())
                messages
            }
        }
    }

    fun getAddSource(userId: String): String? {
        return useDatabase(DatabaseType.MAIN)?.performOperation  {
            rawQuery(
                "SELECT addSource FROM FriendWhoAddedMe WHERE userId = ?",
                arrayOf(userId)
            ).use {
                if (!it.moveToFirst()) {
                    return@performOperation null
                }
                it.getStringOrNull("addSource")
            }
        }
    }

    /** User IDs in FriendWhoAddedMe with added=0 and ignored=0 (real pending requests as shown in Snapchat). */
    fun getIncomingRequestUserIds(): Set<String> {
        return useDatabase(DatabaseType.MAIN)?.performOperation {
            safeRawQuery(
                "SELECT userId FROM FriendWhoAddedMe WHERE userId IS NOT NULL AND COALESCE(added, 0) = 0 AND COALESCE(ignored, 0) = 0",
                null
            )?.use { query ->
                val set = mutableSetOf<String>()
                while (query.moveToNext()) {
                    query.getStringOrNull("userId")?.let { set.add(it) }
                }
                set
            }
        } ?: emptySet()
    }

    /** Mark an incoming request as ignored locally (FriendWhoAddedMe.ignored = 1). */
    fun setIncomingRequestIgnored(userId: String): Boolean {
        var updated = false
        useDatabase(DatabaseType.MAIN, writeMode = true)?.apply {
            performOperation {
                updated = update(
                    "FriendWhoAddedMe",
                    ContentValues().apply { put("ignored", 1) },
                    "userId = ?",
                    arrayOf(userId)
                ) > 0
            }
            close()
        }
        return updated
    }

    fun setStoriesViewedState(userId: String, viewed: Boolean): Boolean {
        var success = false
        useDatabase(DatabaseType.MAIN, writeMode = true)?.apply {
            performOperation {
                success = update(
                    "StorySnap",
                    ContentValues().apply {
                        put("viewed", if (viewed) 1 else 0)
                    },
                    "userId = ? AND viewed != ?",
                    arrayOf(userId, if (viewed) "1" else "0")
                ) > 0
            }
            close()
        }
        return success
    }

    fun getAccessTokens(userId: String): Map<String, String>? {
        return useDatabase(DatabaseType.MAIN)?.performOperation {
            rawQuery(
                "SELECT accessTokensPb FROM SnapToken WHERE userId = ?",
                arrayOf(userId)
            ).use {
                if (!it.moveToFirst()) {
                    return@performOperation null
                }
                val reader = ProtoReader(it.getBlobOrNull("accessTokensPb") ?: return@performOperation null)
                val services = mutableMapOf<String, String>()

                reader.eachBuffer(1) {
                    val token = getString(1) ?: return@eachBuffer
                    val service = getString(2)?.substringAfterLast("/") ?: return@eachBuffer
                    services[service] = token
                }

                services
            }
        }
    }

    private fun getBestFriends(): List<FriendInfo> {
        return useDatabase(DatabaseType.MAIN)?.performOperation {
            safeRawQuery(
                "SELECT * FROM Friend WHERE friendmojiCategories != ''",
                null
            )?.use { query ->
                val list = mutableListOf<FriendInfo>()
                while (query.moveToNext()) {
                    val friendInfo = FriendInfo()
                    try {
                        friendInfo.write(query)
                    } catch (_: Throwable) {}
                    list.add(friendInfo)
                }
                list
            }
        } ?: emptyList()
    }

    fun updatePinnedBestFriendStatus(userId: String, friendmoji: String) {
        friendInfoCache.clear()
        useDatabase(DatabaseType.MAIN, writeMode = true)?.apply {
            val numberOneBestFriends = getBestFriends().filter { friend ->
                friend.friendmojiCategories?.split(",")?.any { it.startsWith("number_one") } == true
            }
            val friend = getFriendInfo(userId)
            performOperation {
                beginTransaction()
                try {
                    numberOneBestFriends.forEach { friendInfo ->
                        update(
                            "Friend",
                            ContentValues().apply {
                                put("friendmojiCategories", friendInfo.friendmojiCategories?.split(",")?.filter {
                                    it == "on_fire" || it == "birthday"
                                }?.joinToString(",") ?: "")
                                put("isPinnedBestFriend", 0)
                            },
                            "userId = ?",
                            arrayOf(friendInfo.userId)
                        )
                    }
                    if (friend != null) {
                        update(
                            "Friend",
                            ContentValues().apply {
                                put("friendmojiCategories", (friend.friendmojiCategories?.split(",") ?: listOf()).toMutableList().apply {
                                    add(friendmoji)
                                }.joinToString(","))
                                put("isPinnedBestFriend", 1)
                            },
                            "userId = ?",
                            arrayOf(userId)
                        )
                    }
                    setTransactionSuccessful()
                } finally {
                    endTransaction()
                }
            }
            close()
        }
        friendInfoCache.clear()
    }

    fun getStorySnapEntry(rawSnapId: String): StorySnapEntry? {
        return useDatabase(DatabaseType.SIMPLE_DB_HELPER)?.performOperation {
            readDatabaseObject(
                StorySnapEntry(),
                "DiscoverStorySnap",
                "rawSnapId = ?",
                arrayOf(rawSnapId)
            )
        }
    }

    fun setCameraType(cameraType: String) {
        useDatabase(DatabaseType.CORE, writeMode = true)?.use { database ->
            database.performOperation {
                if (rawQuery("SELECT * FROM Preferences WHERE 'key' = 'CAMERA~CAMERA_TYPE'", null).use { !it.moveToFirst() }) {
                    insert(
                        "Preferences",
                        null,
                        ContentValues().apply {
                            put("key", "CAMERA~CAMERA_TYPE")
                            put("type", 0)
                            put("stringValue", cameraType)
                        }
                    )
                } else update(
                    "Preferences",
                    ContentValues().apply {
                        put("stringValue", cameraType)
                    },
                    "key = ?",
                    arrayOf("CAMERA~CAMERA_TYPE")
                )
            }
        }
    }

    fun getFeedSortStatsBatch(limit: Int = 3000): Map<String, FeedSortStats> {
        val result = HashMap<String, FeedSortStats>(256)
        val snapCounts = HashMap<String, Triple<Int, Int, Long>>() // consecutiveUnopened, totalUnopened, latestTs

        useDatabase(DatabaseType.ARROYO)?.performOperation {
            val myId = runCatching { myUserId }.getOrNull()
            if (!myId.isNullOrBlank()) {
                safeRawQuery(
                    "SELECT client_conversation_id, read_timestamp, creation_timestamp " +
                        "FROM conversation_message " +
                        "WHERE sender_id = ? AND content_type = ? " +
                        "ORDER BY creation_timestamp DESC LIMIT 20000",
                    arrayOf(myId, ContentType.SNAP.id.toString())
                )?.use { query ->
                    val openedSeen = HashSet<String>()
                    val convIdx = query.getColumnIndex("client_conversation_id")
                    val readIdx = query.getColumnIndex("read_timestamp")
                    val createdIdx = query.getColumnIndex("creation_timestamp")
                    while (query.moveToNext()) {
                        val convId = if (convIdx >= 0) query.getString(convIdx) else null
                        if (convId.isNullOrBlank()) continue
                        val readTs = if (readIdx >= 0) query.getLong(readIdx) else 0L
                        val createdTs = if (createdIdx >= 0) query.getLong(createdIdx) else 0L
                        val cur = snapCounts[convId] ?: Triple(0, 0, createdTs)
                        val latestTs = maxOf(cur.third, createdTs)
                        if (readTs <= 0L) {
                            val nextConsec = if (openedSeen.contains(convId)) cur.first else cur.first + 1
                            snapCounts[convId] = Triple(nextConsec, cur.second + 1, latestTs)
                        } else {
                            openedSeen.add(convId)
                            if (!snapCounts.containsKey(convId)) {
                                snapCounts[convId] = Triple(0, 0, latestTs)
                            }
                        }
                    }
                }
            }

            safeRawQuery(
                "SELECT client_conversation_id, conversation_type, last_updated_timestamp, streak_count, streak_expiration_timestamp_ms " +
                    "FROM feed_entry ORDER BY last_updated_timestamp DESC LIMIT ?",
                arrayOf(limit.toString())
            )?.use { query ->
                val idIdx = query.getColumnIndex("client_conversation_id")
                val typeIdx = query.getColumnIndex("conversation_type")
                val updIdx = query.getColumnIndex("last_updated_timestamp")
                val scIdx = query.getColumnIndex("streak_count")
                val expIdx = query.getColumnIndex("streak_expiration_timestamp_ms")
                while (query.moveToNext()) {
                    val convId = if (idIdx >= 0) query.getString(idIdx) else null
                    if (convId.isNullOrBlank()) continue
                    val convType = if (typeIdx >= 0 && !query.isNull(typeIdx)) query.getInt(typeIdx) else null
                    val lastUpdated = if (updIdx >= 0 && !query.isNull(updIdx)) query.getLong(updIdx) else 0L
                    val streakCount = if (scIdx >= 0 && !query.isNull(scIdx)) query.getInt(scIdx) else 0
                    val streakExp = if (expIdx >= 0 && !query.isNull(expIdx)) query.getLong(expIdx) else 0L
                    val snaps = snapCounts[convId]
                    result[convId] = FeedSortStats(
                        conversationId = convId,
                        conversationType = convType,
                        lastUpdatedTimestamp = lastUpdated,
                        streakCount = streakCount,
                        streakExpirationMs = streakExp,
                        consecutiveUnopenedSentSnaps = snaps?.first ?: 0,
                        totalUnopenedSentSnaps = snaps?.second ?: 0,
                        latestSentSnapTimestamp = snaps?.third ?: 0L,
                    )
                }
            }
        }

        // Fill in conversations with unopened sent snaps that may not have appeared in top feed_entry slice
        snapCounts.forEach { (convId, snaps) ->
            if (!result.containsKey(convId)) {
                result[convId] = FeedSortStats(
                    conversationId = convId,
                    conversationType = 0,
                    lastUpdatedTimestamp = snaps.third,
                    streakCount = 0,
                    streakExpirationMs = 0L,
                    consecutiveUnopenedSentSnaps = snaps.first,
                    totalUnopenedSentSnaps = snaps.second,
                    latestSentSnapTimestamp = snaps.third,
                )
            }
        }
        return result
    }
}
