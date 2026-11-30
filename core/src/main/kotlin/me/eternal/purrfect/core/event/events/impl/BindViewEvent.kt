package me.eternal.purrfect.core.event.events.impl

import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import me.eternal.purrfect.common.database.impl.ConversationMessage
import me.eternal.purrfect.core.event.Event
import java.lang.reflect.Field
import java.util.concurrent.ConcurrentHashMap

class BindViewEvent(
    val prevModel: Any,
    val nextModel: Any?,
    var view: View
) : Event() {
    @PublishedApi
    internal enum class ModelKind { UNKNOWN, CHAT, FEED }

    @PublishedApi
    internal data class FeedIdExtractor(
        val modelClass: Class<*>,
        val outerField: Field,
        val innerField: Field
    ) {
        fun extract(model: Any): String? {
            if (!modelClass.isInstance(model)) return null
            val inner = runCatching { outerField.get(model) }.getOrNull() ?: return null
            return runCatching { innerField.get(inner) as? String }.getOrNull()
        }
    }

    companion object {
        @PublishedApi
        internal val modelKindCache = ConcurrentHashMap<Class<*>, ModelKind>()

        @Volatile
        @PublishedApi
        internal var feedIdExtractor: FeedIdExtractor? = null
    }

    private var cachedToString: String? = null
    private var cachedFeedConversationId: String? = null
    private var feedConversationResolved = false

    val databaseMessage by lazy {
        var message: ConversationMessage? = null
        chatMessage { _, messageId ->
            message = context.database.getConversationMessageFromId(messageId.toLong())
        }
        message
    }

    @PublishedApi
    internal fun getModelToString(): String {
        return cachedToString ?: prevModel.toString().also { cachedToString = it }
    }

    @PublishedApi
    internal fun getModelKind(): ModelKind {
        val clazz = prevModel::class.java
        return modelKindCache.computeIfAbsent(clazz) {
            val s = getModelToString()
            when {
                s.startsWith("FriendFeedItemViewModel") -> ModelKind.FEED
                s.startsWith("ChatViewModel") -> ModelKind.CHAT
                else -> ModelKind.UNKNOWN
            }
        }
    }

    private fun discoverFeedIdExtractor(model: Any, conversationId: String) {
        if (feedIdExtractor != null || conversationId.isBlank()) return
        runCatching {
            val modelClass = model::class.java
            for (outerField in modelClass.declaredFields) {
                if (outerField.type.isPrimitive || outerField.type == String::class.java) continue
                outerField.isAccessible = true
                val innerObj = outerField.get(model) ?: continue
                if (innerObj::class.java.name.startsWith("java.")) continue
                for (innerField in innerObj::class.java.declaredFields) {
                    if (innerField.type != String::class.java) continue
                    innerField.isAccessible = true
                    if (innerField.get(innerObj) == conversationId) {
                        feedIdExtractor = FeedIdExtractor(modelClass, outerField, innerField)
                        return
                    }
                }
            }
        }
    }

    fun getFeedConversationId(): String? {
        if (feedConversationResolved) return cachedFeedConversationId
        if (getModelKind() != ModelKind.FEED) {
            feedConversationResolved = true
            cachedFeedConversationId = null
            return null
        }

        val fastId = feedIdExtractor?.extract(prevModel)
        if (!fastId.isNullOrEmpty()) {
            feedConversationResolved = true
            cachedFeedConversationId = fastId
            return fastId
        }

        val modelStr = getModelToString()
        val parsed = modelStr.substringAfter("conversationId: ", "").substringBefore("\n").takeIf { it.isNotEmpty() }
        if (parsed != null) {
            discoverFeedIdExtractor(prevModel, parsed)
        }
        feedConversationResolved = true
        cachedFeedConversationId = parsed
        return parsed
    }

    inline fun chatMessage(block: (conversationId: String, messageId: String) -> Unit) {
        if (getModelKind() != ModelKind.CHAT) return
        val modelToString = getModelToString()
        if (view !is LinearLayout) {
            view = (view as ViewGroup).getChildAt(0)
        }
        modelToString.substringAfter("messageId=").substringBefore(",").split(":").apply {
            if (size != 3) return
            block(this[0], this[2])
        }
    }

    inline fun friendFeedItem(block: (conversationId: String) -> Unit) {
        val conversationId = getFeedConversationId() ?: return
        block(conversationId)
    }
}
