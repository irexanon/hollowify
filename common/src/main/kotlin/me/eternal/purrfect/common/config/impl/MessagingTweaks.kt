package me.eternal.purrfect.common.config.impl

import me.eternal.purrfect.common.config.ConfigContainer
import me.eternal.purrfect.common.config.ConfigFlag
import me.eternal.purrfect.common.config.FeatureNotice
import me.eternal.purrfect.common.config.PropertyValue
import me.eternal.purrfect.common.data.NotificationType
import me.eternal.purrfect.common.util.PURGE_DISABLED_KEY
import me.eternal.purrfect.common.util.PURGE_TRANSLATION_KEY
import me.eternal.purrfect.common.util.PURGE_VALUES

class MessagingTweaks : ConfigContainer() {
    companion object {
        const val DELETED_MESSAGE_COLOR = 0x6Eb71c1c;
    }

    inner class HalfSwipeNotifierConfig : ConfigContainer(hasGlobalState = true) {
        val minDuration: PropertyValue<Int> = integer("min_duration", defaultValue = 0) {
            inputCheck = { it.toIntOrNull()?.coerceAtLeast(0) != null && maxDuration.get() >= it.toInt() }
        }
        val maxDuration: PropertyValue<Int> = integer("max_duration", defaultValue = 20) {
            inputCheck = { it.toIntOrNull()?.coerceAtLeast(0) != null && minDuration.get() <= it.toInt() }
        }
    }

    inner class MessageLoggerConfig : ConfigContainer(hasGlobalState = true) {
        val keepMyOwnMessages = boolean("keep_my_own_messages")
        val autoPurge = unique("auto_purge", *PURGE_VALUES) {
            customOptionTranslationPath = PURGE_TRANSLATION_KEY
            disabledKey = PURGE_DISABLED_KEY
        }.apply { set("3_days") }
        val messageFilter = multiple("message_filter", "CHAT",
            "SNAP",
            "NOTE",
            "EXTERNAL_MEDIA",
            "STICKER"
        ) {
            customOptionTranslationPath = "content_type"
        }
        val deletedMessageColor = color("deleted_message_color", DELETED_MESSAGE_COLOR)
    }

    class BetterNotifications: ConfigContainer() {
        val groupNotifications = boolean("group_notifications")
        val chatPreview = boolean("chat_preview")
        val mediaPreview = multiple("media_preview", "SNAP", "EXTERNAL_MEDIA", "STICKER", "SHARE", "TINY_SNAP", "MAP_REACTION") {
            customOptionTranslationPath = "content_type"
        }
        val mediaCaption = boolean("media_caption")
        val stackedMediaMessages = boolean("stacked_media_messages")
        val friendAddSource = boolean("friend_add_source")
        val replyButton = boolean("reply_button") { addNotices(FeatureNotice.UNSTABLE) }
        val smartReplies = boolean("smart_replies")
        val downloadButton = boolean("download_button")
        val markAsReadButton = boolean("mark_as_read_button") { addNotices(FeatureNotice.UNSTABLE) }
        val markAsReadAndSaveInChat = boolean("mark_as_read_and_save_in_chat") { addNotices(FeatureNotice.UNSTABLE) }
    }

    class AutoReplyConfig : ConfigContainer(hasGlobalState = true) {
        val aiProvider = unique("ai_provider", "gemini", "openai", "deepseek", "openrouter") {
            customOptionTranslationPath = "ai_provider"
        }.apply { set("gemini") }
        val aiModel = string("ai_model", defaultValue = "gemini-3.1-flash-lite-preview") {
            inputCheck = { it.isNotBlank() }
        }
        val aiApiKey = string("ai_api_key", defaultValue = "") {
            inputCheck = { true }
        }
        val aiRolePrompt = string(
            "ai_role_prompt",
            defaultValue = "You are a real, casual person chatting on Snapchat. Reply naturally, briefly, and match the user's tone and language."
        ) {
            inputCheck = { it.isNotBlank() }
        }
        val aiTemperature = string("ai_temperature", defaultValue = "0.7") {
            inputCheck = { it.toDoubleOrNull()?.coerceIn(0.0, 2.0) != null }
        }
        val aiHistoryLimit = integer("ai_history_limit", defaultValue = 50) {
            inputCheck = { it.toIntOrNull()?.coerceIn(0, 50) != null }
        }
        val aiReplyToSnaps = boolean("ai_reply_to_snaps", false)
        val aiReplyToMedia = boolean("ai_reply_to_media", false)
        val aiReplyToVoiceNotes = boolean("ai_reply_to_voice_notes", false)
        val aiMinDelaySeconds = integer("ai_min_delay_seconds", defaultValue = 6) {
            inputCheck = { it.toIntOrNull()?.coerceIn(0, 60) != null }
        }
        val aiMaxDelaySeconds = integer("ai_max_delay_seconds", defaultValue = 12) {
            inputCheck = { it.toIntOrNull()?.coerceIn(0, 120) != null }
        }
        val aiKeyRpmLimit = integer("ai_key_rpm_limit", defaultValue = 10) {
            inputCheck = { it.toIntOrNull()?.coerceIn(1, 60) != null }
        }
        val aiMaxResponseChars = integer("ai_max_response_chars", defaultValue = 200) {
            inputCheck = { it.toIntOrNull()?.coerceIn(0, 2000) != null }
        }
        val aiSendTypingIndicator = boolean("ai_send_typing_indicator", true)
        val aiMarkAsRead = boolean("ai_mark_as_read", false)
        val aiTimezone = string("ai_timezone", defaultValue = "") {
            inputCheck = { true }
        }
        val allowRunningInBackground = boolean("allow_running_in_background", false)
        val aiNotifyErrors = boolean("ai_notify_errors", false)
    }

    class AutoOpenSnapsConfig : ConfigContainer(hasGlobalState = true) {
        val allowRunningInBackground = boolean("allow_running_in_background", false)
        val minDelay = integer("min_delay", defaultValue = 50) {
            inputCheck = { it.toIntOrNull()?.coerceAtLeast(0) != null }
        }
        val maxDelayMs = integer("max_delay_ms", defaultValue = 100) {
            inputCheck = { it.toIntOrNull()?.coerceAtLeast(0) != null && it.toInt() > minDelay.get() }
        }
        val queueSize = integer("queue_size", defaultValue = 700) {
            inputCheck = { it.toIntOrNull()?.coerceAtLeast(1) != null }
        }
        val retryAttempts = integer("retry_attempts", defaultValue = 5) {
            inputCheck = { it.toIntOrNull()?.coerceAtLeast(1) != null }
        }
        val delayBetweenSnaps = integer("delay_between_snaps", defaultValue = 100) {
            inputCheck = { it.toIntOrNull()?.coerceAtLeast(0) != null }
        }
        val delayBetweenConversations = integer("delay_between_conversations", defaultValue = 500) {
            inputCheck = { it.toIntOrNull()?.coerceAtLeast(0) != null }
        }
        val retryDelay = integer("retry_delay", defaultValue = 3000) {
            inputCheck = { it.toIntOrNull()?.coerceAtLeast(1000) != null }
        }
        val compactNotification = boolean("compact_notification", false)
        val showLifetimeStats = boolean("show_lifetime_stats", false)
        val showQueuePreview = boolean("show_queue_preview", true)
        val thermalProtection = boolean("thermal_protection", false)
        
        val onlyOnWifi = boolean("only_on_wifi", false)
        val safeProcessing = boolean("safe_processing", true)
        val onlyWhenIdle = boolean("only_when_idle", false)
        val sleepWindow = string("sleep_window", defaultValue = "23:00-07:00") {
            addFlags(ConfigFlag.NO_DISABLE_KEY)
            inputCheck = { it.matches(Regex("^([01]\\d|2[0-3]):([0-5]\\d)-([01]\\d|2[0-3]):([0-5]\\d)$")) }
        }
    }

    class AutoDeleteSentMessagesConfig : ConfigContainer(hasGlobalState = true) {
        val allowRunningInBackground = boolean("allow_running_in_background", false)
        val deleteAfterValue = integer("delete_after_value", defaultValue = 10) {
            inputCheck = { it.toIntOrNull()?.coerceAtLeast(1) != null }
        }
        val deleteAfterUnit = unique("delete_after_unit", "seconds", "minutes", "hours") {
            customOptionTranslationPath = "features.options.delete_after_unit"
            addFlags(ConfigFlag.NO_DISABLE_KEY)
        }.apply { set("seconds") }
        val messageTypes = multiple("message_types", "CHAT", "SNAP", "NOTE", "EXTERNAL_MEDIA", "STICKER") {
            customOptionTranslationPath = "content_type"
        }.apply {
            set(mutableListOf("CHAT"))
        }
        val showCountdown = boolean("show_countdown", defaultValue = true)
        val showNotification = boolean("show_notification", defaultValue = true)
    }

    class InstantTranslationConfig : ConfigContainer(hasGlobalState = true) {
        val enabled = boolean("enabled", false)
        val sourceLanguage = string("source_language", defaultValue = "auto") {
            inputCheck = { it.isNotBlank() }
        }
        val targetLanguage = string("target_language", defaultValue = "en") {
            inputCheck = { it.isNotBlank() }
        }
        val showOriginal = boolean("show_original", defaultValue = true)
        val showTranslation = boolean("show_translation", defaultValue = true)
        val translationPosition = unique("translation_position", "above", "below", "inline") {
            customOptionTranslationPath = "translation_position"
        }.apply { set("below") }
        val autoTranslate = boolean("auto_translate", defaultValue = true)
        val translateOnTap = boolean("translate_on_tap", defaultValue = false)
        val pauseOnError = boolean("pause_on_error", defaultValue = true)
        val maxRetries = integer("max_retries", defaultValue = 3) {
            inputCheck = { it.toIntOrNull()?.coerceIn(1, 10) != null }
        }
        val retryDelay = integer("retry_delay", defaultValue = 1000) {
            inputCheck = { it.toIntOrNull()?.coerceAtLeast(500) != null }
        }

        val supportedLanguages = multiple("supported_languages",
            "en", "es", "fr", "de", "it", "pt", "ru", "ja", "ko", "zh", "ar", "hi", "tr", "nl", "pl", "sv", "da", "no", "fi", "cs", "hu", "ro", "bg", "hr", "sk", "sl", "et", "lv", "lt", "mt", "ga", "cy"
        ) {
            customOptionTranslationPath = "language_codes"
        }.apply {
            set(mutableListOf("en", "es", "fr", "de", "it", "pt", "ru", "ja", "ko", "zh", "ar", "hi", "tr"))
        }
    }

    val bypassScreenshotDetection = boolean("bypass_screenshot_detection") { requireRestart() }
    val anonymousStoryViewing = boolean("anonymous_story_viewing")
    val preventStoryRewatchIndicator = boolean("prevent_story_rewatch_indicator") { requireRestart() }
    val hidePeekAPeek = boolean("hide_peek_a_peek")
    val hideBitmojiPresence = boolean("hide_bitmoji_presence")
    val spoofViewingGalleryPresence = boolean("spoof_viewing_gallery_presence")
    val spoofReplyCameraPresence = boolean("spoof_reply_camera_presence")
    val hideTypingNotifications = boolean("hide_typing_notifications")
    val unlimitedSnapViewTime = boolean("unlimited_snap_view_time")
    val autoMarkAsRead = multiple("auto_mark_as_read", "snap_reply", "conversation_read", "save_snap_in_chat") { requireRestart() }
    val markSnapAsSeenButton = boolean("mark_snap_as_seen_button") { requireRestart() }
    val markSnapAsSeenProcessingMode = unique("mark_snap_as_seen_processing_mode", "limit", "complete").apply {
        set("limit")
    }
    val markSnapAsSeenLimit = integer("mark_snap_as_seen_limit", defaultValue = 50) {
        inputCheck = { it.toIntOrNull()?.coerceAtLeast(1) != null }
    }
    val skipWhenMarkingAsSeen = boolean("skip_when_marking_as_seen") { requireRestart() }
    val loopMediaPlayback = boolean("loop_media_playback") { requireRestart() }
    val disableReplayInFF = boolean("disable_replay_in_ff")
    val halfSwipeNotifier = container("half_swipe_notifier", HalfSwipeNotifierConfig()) { requireRestart()}
    val callStartConfirmation = boolean("call_start_confirmation") { requireRestart() }
    val blockCalls = boolean("block_calls") { requireRestart() }
    val callMetadataNotifier = boolean("call_metadata_notifier") { requireRestart(); addNotices(FeatureNotice.UNSTABLE) }
    val conversationSoundEffectsStyle = unique("conversation_sound_effects_style", "disabled", "imessage", "telegram", "whatsapp", "subtle") {
        requireRestart()
        customOptionTranslationPath = "conversation_sound_effects_style"
        addFlags(ConfigFlag.NO_TRANSLATE)
        addFlags(ConfigFlag.NO_DISABLE_KEY)
    }.apply { set("disabled") }
    val unlimitedConversationPinning = boolean("unlimited_conversation_pinning") { requireRestart() }
    val disableSnapModeRestrictions = boolean("disable_snap_mode_restrictions") { requireRestart() }
    val autoSaveMessagesInConversations = multiple("auto_save_messages_in_conversations",
        "CHAT",
        "SNAP",
        "NOTE",
        "EXTERNAL_MEDIA",
        "STICKER"
    ) { requireRestart(); customOptionTranslationPath = "content_type" }
    
    class UnsaveableMessagesConfig : ConfigContainer() {
        val chat = boolean("chat", defaultValue = true)
        val snap = boolean("snap")
        val externalMedia = boolean("external_media")
        val sticker = boolean("sticker")
        val share = boolean("share")
        val note = boolean("note")
        val storyReply = boolean("story_reply")
    }

    val unsaveableMessages = container("unsaveable_messages", UnsaveableMessagesConfig()) { requireRestart() }

    class LockRetentionModeConfig : ConfigContainer(hasGlobalState = true) {
        val targetMode = unique("target_mode", "after_viewing", "24_hours", "7_days") {
            customOptionTranslationPath = "features.options.lock_retention_target_mode"
            addFlags(ConfigFlag.NO_DISABLE_KEY)
        }.apply { set("after_viewing") }
        val snapViewingPolicy = unique("snap_viewing_policy", "disabled", "envelope", "media") {
            customOptionTranslationPath = "features.options.lock_snap_viewing_policy"
            addFlags(ConfigFlag.NO_DISABLE_KEY)
        }.apply { set("disabled") }
        val enforceOnOpen = boolean("enforce_on_open", defaultValue = true)
        val enforceBeforeSending = boolean("enforce_before_sending", defaultValue = true)
        val enforceOnNewFriend = boolean("enforce_on_new_friend", defaultValue = true)
        val blockLocalChanges = boolean("block_local_changes", defaultValue = true)
        val suppressLocalNotifications = boolean("suppress_local_notifications", defaultValue = false)
    }

    val lockRetentionMode = container("lock_retention_mode", LockRetentionModeConfig()) { requireRestart() }

    val preventMessageSending = multiple("prevent_message_sending", *NotificationType.getOutgoingValues().map { it.key }.toTypedArray()) {
        customOptionTranslationPath = "features.options.notifications"
    }
    val friendMutationNotifier = multiple("friend_mutation_notifier",
        "remove_friend",
        "deactivated_friend",
        "birthday_changes",
        "bitmoji_selfie_changes",
        "bitmoji_avatar_changes",
        "bitmoji_background_changes",
        "bitmoji_scene_changes",
    ) { requireRestart() }
    val betterNotifications = container("better_notifications", BetterNotifications()) { requireRestart() }
    val notificationBlacklist = multiple("notification_blacklist", *NotificationType.getIncomingValues().map { it.key }.toTypedArray()) {
        customOptionTranslationPath = "features.options.notifications"
    }
    val messageLogger = container("message_logger", MessageLoggerConfig()) { requireRestart() }

    class GalleryMediaSendOverrideConfig : ConfigContainer() {
        val mode = unique("mode", "always_ask", "SNAP", "NOTE", "SAVEABLE_SNAP") {
            requireRestart()
            customOptionTranslationPath = "gallery_media_send_override"
        }
        val includeCameraSnaps = boolean("include_camera_snaps", false) { requireRestart() }
    }

    val galleryMediaSendOverride = container("gallery_media_send_override", GalleryMediaSendOverrideConfig()) { requireRestart() }
    val scheduledSendAllowRunningInBackground = boolean("scheduled_send_allow_running_in_background", false)
    val stripMediaMetadata = multiple("strip_media_metadata", "hide_caption_text", "hide_snap_filters", "hide_extras", "remove_audio_note_duration", "remove_audio_note_transcript_capability") { requireRestart() }
    val bypassMessageRetentionPolicy = boolean("bypass_message_retention_policy") { addNotices(FeatureNotice.UNSTABLE); requireRestart() }
    val bypassMessageActionRestrictions = boolean("bypass_message_action_restrictions") { requireRestart() }
    val removeGroupsLockedStatus = boolean("remove_groups_locked_status") { requireRestart() }
    val doubleTapChatAction = unique("double_tap_chat_action", "like_message", "copy_text", "delete_message", "mark_as_read", "custom_emoji_reaction") { requireRestart() }
    val doubleTapChatActionCustomEmoji = string("double_tap_chat_action_custom_emoji") {
        inputCheck = { it.length == 2 && it.toByteArray(Charsets.UTF_8).size >= 4 } }
    val autoReply = container("auto_reply", AutoReplyConfig()) { requireRestart() }
    val autoDeleteSentMessages = container("auto_delete_sent_messages", AutoDeleteSentMessagesConfig()) { requireRestart() }
    
    val autoOpenSnaps = container("auto_open_snaps", AutoOpenSnapsConfig()) { requireRestart(); addNotices(FeatureNotice.BAN_RISK, FeatureNotice.UNSTABLE) }
    val preFetchSnaps = boolean("pre_fetch_snaps", false)
    val instantTranslation = container("instant_translation", InstantTranslationConfig()) { requireRestart() }
}
