package me.eternal.purrfect.core.features.impl.ui

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.ShapeDrawable
import android.graphics.drawable.shapes.Shape
import android.text.TextPaint
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.eternal.purrfect.common.data.ContentType
import me.eternal.purrfect.common.util.protobuf.ProtoReader
import me.eternal.purrfect.core.event.events.impl.BindViewEvent
import me.eternal.purrfect.core.event.events.impl.BuildMessageEvent
import me.eternal.purrfect.core.features.Feature
import me.eternal.purrfect.core.features.impl.experiments.EndToEndEncryption
import me.eternal.purrfect.core.ui.addForegroundDrawable
import me.eternal.purrfect.core.ui.randomTag
import me.eternal.purrfect.core.ui.removeForegroundDrawable
import me.eternal.purrfect.core.util.EvictingMap
import me.eternal.purrfect.core.util.ktx.getId
import me.eternal.purrfect.core.wrapper.impl.getMessageText
import me.eternal.purrfect.core.wrapper.impl.sanitizeForLayout
import java.util.WeakHashMap
import kotlin.math.absoluteValue

class FriendFeedMessagePreview : Feature("FriendFeedMessagePreview") {
    @OptIn(ExperimentalCoroutinesApi::class)
    private val coroutineDispatcher = Dispatchers.IO.limitedParallelism(1)
    private val setting get() = context.config.userInterface.friendFeedMessagePreview

    private val boundConversationTag = randomTag()
    private val cachedLayouts = WeakHashMap<String, View>()
    private val messageCache = EvictingMap<String, List<String>>(200)
    private val friendNameCache = EvictingMap<String, String>(200)

    private suspend fun fetchMessages(conversationId: String, callback: suspend () -> Unit) {
        val messages = context.database.getMessagesFromConversationId(conversationId, setting.amount.get().absoluteValue)?.mapNotNull { message ->
            val messageContainer =
                message.messageContent
                    ?.let { ProtoReader(it) }
                    ?.followPath(4, 4)?.let {
                        if (context.config.experimental.e2eEncryption.globalState == true) context.feature(EndToEndEncryption::class).decryptDatabaseMessage(message) else it
                    }
                    ?: return@mapNotNull null

            val contentType = ContentType.fromMessageContainer(messageContainer) ?: ContentType.fromId(message.contentType)
            val messageString = messageContainer.getBuffer().getMessageText(contentType) ?: "[${context.translation.getCategory("content_type")[contentType.name]}]"

            val senderId = message.senderId ?: return@mapNotNull null
            val friendName = synchronized(friendNameCache) {
                friendNameCache[senderId]
            } ?: context.database.getFriendInfo(senderId)?.let { it.displayName ?: it.mutableUsername }.orEmpty().ifBlank { "Unknown" }.also {
                synchronized(friendNameCache) { friendNameCache[senderId] = it }
            }
            "${friendName.sanitizeForLayout()}: ${messageString.sanitizeForLayout()}"
        }?.takeIf { it.isNotEmpty() }?.reversed()

        withContext(Dispatchers.Main) {
            synchronized(messageCache) {
                if (messages != null) messageCache[conversationId] = messages else messageCache.remove(conversationId)
            }
            callback()
        }
    }

    override fun init() {
        if (setting.globalState != true) return

        onNextActivityCreate {
            val ffItemId = context.resources.getId("ff_item")

            val density = context.resources.displayMetrics.density
            val ffSdlAvatarMargin = (7 * density).toInt()
            val ffSdlAvatarSize = (43 * density).toInt()
            val ffSdlPrimaryTextStartMargin = 6 * density

            val feedEntryHeight = ffSdlAvatarSize + ffSdlAvatarMargin * 2 + (4 * density).toInt()
            val safetyGap = (6 * density).toInt()
            val universalTextSize = 12 * density
            val textPaint = TextPaint().apply {
                textSize = universalTextSize
                isAntiAlias = true
            }
            val fontMetrics = textPaint.fontMetrics
            val lineHeight = (fontMetrics.descent - fontMetrics.ascent).toInt()
            val spacing = (4 * density).toInt()

            fun applyMessagesToRow(
                frameLayout: ViewGroup,
                ffItem: View,
                conversationId: String,
                messages: List<String>?
            ) {
                if (frameLayout.getTag(boundConversationTag) != conversationId) return
                frameLayout.removeForegroundDrawable("ffItem")
                val previewContainerHeight = if (messages.isNullOrEmpty()) 0 else (messages.size * (lineHeight + spacing))

                if (previewContainerHeight == 0) {
                    if (ffItem.layoutParams.height != ViewGroup.LayoutParams.MATCH_PARENT) {
                        ffItem.layoutParams = ffItem.layoutParams.apply {
                            height = ViewGroup.LayoutParams.MATCH_PARENT
                        }
                    }
                    return
                }

                val targetHeight = feedEntryHeight + safetyGap + previewContainerHeight
                if (ffItem.layoutParams.height != targetHeight) {
                    ffItem.layoutParams = ffItem.layoutParams.apply {
                        height = targetHeight
                    }
                }

                synchronized(cachedLayouts) {
                    cachedLayouts[conversationId] = frameLayout
                }

                frameLayout.addForegroundDrawable("ffItem", ShapeDrawable(object : Shape() {
                    override fun draw(canvas: Canvas, paint: Paint) {
                        val startY = feedEntryHeight.toFloat() - (9 * density)
                        paint.textSize = universalTextSize
                        paint.color = Color(context.userInterface.colorPrimary).copy(alpha = 0.85f).toArgb()
                        paint.typeface = Typeface.DEFAULT
                        paint.isAntiAlias = true

                        messages?.forEachIndexed { index, messageString ->
                            canvas.drawText(
                                messageString,
                                ffSdlAvatarSize + ffSdlAvatarMargin + (ffSdlPrimaryTextStartMargin * 3),
                                startY + (index + 1) * lineHeight + (index * spacing),
                                paint
                            )
                        }
                    }
                }))
            }

            context.event.subscribe(BuildMessageEvent::class) { param ->
                val conversationId = param.message.messageDescriptor?.conversationId?.toString() ?: return@subscribe
                val cachedView = synchronized(cachedLayouts) { cachedLayouts[conversationId] } ?: return@subscribe
                context.coroutineScope.launch(coroutineDispatcher) {
                    fetchMessages(conversationId) {
                        cachedView.postInvalidateDelayed(100L)
                    }
                }
            }

            context.event.subscribe(BindViewEvent::class) { param ->
                param.friendFeedItem { conversationId ->
                    val frameLayout = param.view as? ViewGroup ?: return@subscribe
                    val ffItem = frameLayout.findViewById<View>(ffItemId) ?: return@subscribe
                    frameLayout.setTag(boundConversationTag, conversationId)

                    val warmMessages = synchronized(messageCache) { messageCache[conversationId] }
                    if (warmMessages != null) {
                        applyMessagesToRow(frameLayout, ffItem, conversationId, warmMessages)
                    } else {
                        frameLayout.removeForegroundDrawable("ffItem")
                    }

                    context.coroutineScope.launch(coroutineDispatcher) {
                        fetchMessages(conversationId) {
                            val latestMessages = synchronized(messageCache) { messageCache[conversationId] }
                            applyMessagesToRow(frameLayout, ffItem, conversationId, latestMessages)
                        }
                    }
                }
            }
        }
    }
}
