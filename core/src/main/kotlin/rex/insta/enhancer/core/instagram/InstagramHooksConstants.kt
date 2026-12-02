package rex.insta.enhancer.core.instagram

import android.content.Intent
import java.util.Collections
import java.util.LinkedHashSet
import java.util.WeakHashMap
import java.util.regex.Pattern

internal val activeHooks = Collections.synchronizedSet(
    Collections.newSetFromMap(WeakHashMap<InstagramHooks, Boolean>())
)
internal val urlPattern = Pattern.compile("https?://[^\\s<>\"']+")
internal val dmMediaInfoIdPattern = Pattern.compile("\\d{8,}(?:_\\d+)?")
internal val instagramShareLinkPattern = Pattern.compile(
    "https?://(?:www\\.|m\\.)?(instagram\\.com|instagr\\.am)(/[^\\s<>\"']*)?",
    Pattern.CASE_INSENSITIVE
)
internal val directThreadPathPattern = Pattern.compile("/direct_v2/(?:visual_)?threads/([^/]+)/")
internal val trackingParams = setOf(
    "igsh", "igshid", "ig_rid", "ig_mid", "ig_noroute", "ig_cache_key",
    "fbclid", "gclid", "dclid", "gbraid", "wbraid", "msclkid",
    "mc_cid", "mc_eid", "mibextid", "si", "spm", "ref", "ref_src",
    "share_id", "sharing_source", "tracking_token", "xmt", "utm_source",
    "utm_medium", "utm_campaign", "utm_term", "utm_content", "utm_id",
    "story_media_id", "saved_by", "saved-by"
)
internal const val IS_EMPLOYEE_CONFIG_ID = 36310864701161762L
internal val LOCAL_INSTAGRAM_PLUS_BOOL_OVERRIDES = mapOf(
    "107371::0" to true,
    "107371::20" to false,
    "107371::23" to false,
    "107913::0" to true,
    "107913::4" to true,
    "107913::7" to false,
    "107913::8" to false,
    "107913::12" to true,
    "107913::13" to false,
    "108400::0" to true,
    "108757::0" to true,
    "112822::0" to true,
    "112940::0" to true,
    "112940::1" to true,
    "112940::2" to false,
    "112940::3" to true,
    "116997::0" to false,
    "116997::1" to false,
    "116997::2" to false,
    "116997::3" to false,
    "116997::4" to false,
    "117726::0" to true,
    "117726::1" to false,
    "117726::2" to false
)
internal val LOCAL_INSTAGRAM_PLUS_RAW_BOOL_OVERRIDES = mapOf(
    36326210619330818L to true,
    36332189214008995L to true,
    36332184918976160L to true
)
internal val LOCAL_INSTAGRAM_PLUS_ENTRYPOINT_OVERRIDES = mapOf(
    "AURA_IG_CONTEXTUAL_CUSTOM_APP_ICON_FEED_HEADER_UPSELL" to true,
    "AURA_IG_CONTEXTUAL_CUSTOM_APP_ICON_UPSELL_DIALOG" to true,
    "AURA_IG_CONTEXTUAL_DIRECT_MESSAGE_PEEK_CONTEXT_MENU_UPSELL" to false,
    "AURA_IG_CONTEXTUAL_DIRECT_STORY_PEEK_CONTEXT_MENU_UPSELL" to false
)
internal val LOCAL_INSTAGRAM_PLUS_CONFIG_UNIVERSES =
    LOCAL_INSTAGRAM_PLUS_BOOL_OVERRIDES.keys.mapTo(LinkedHashSet()) { it.substringBefore("::") }
internal val RESTORE_OLD_CONTEXT_MENU_BOOL_OVERRIDES = mapOf(
    36318715901388696L to false,
    36318715902437276L to false,
    36318715902568350L to false,
    36318715902633887L to false,
    36315417367090355L to false,
    36315417367483575L to false,
    36315417367614648L to false,
    36318514038253429L to false,
    36318514038777720L to false,
    36319428867403105L to false,
    36319712335244821L to false,
    36326584281682353L to false,
    36328821959514430L to false,
    36328821959579967L to false,
    36328821959842115L to false,
    36328821960431946L to false,
    36328821960497483L to false,
    36328821960563020L to false,
    36328182009386859L to true,
    36328182009714544L to true,
    36328182010435449L to true,
    36323887042151873L to false,
    36323887042217410L to false
)
internal val RESTORE_OLD_CONTEXT_MENU_SUPPRESSED_OPTION_NAMES = setOf(
    "CONTENT_DEEP_DIVE",
    "CLIPS_MEDIA_REMIX",
    "AI_REMIX",
    "GEN_AI",
    "GEN_AI_INFO",
    "META_AI_DEP_ASK"
)
internal const val REQUEST_PICK_ANY_FILE = 0x1EAF120
internal const val REQUEST_PICK_INSTANT_IMAGE = 0x1EAF121
internal const val UPLOAD_BUTTON_TAG = "purrfect_insta_upload_file_button"
internal const val INSTANT_UPLOAD_BUTTON_TAG = "purrfect_insta_upload_instant_button"
internal const val INSTANT_DOWNLOAD_BUTTON_TAG = "purrfect_insta_download_instant_button"
internal const val FEED_DOWNLOAD_BUTTON_TAG = "ie_media_download_btn"
internal const val TARGET_STORY_UPLOAD_QUALITY = 100
internal const val HEIC_ENCODER_UNKNOWN = 0
internal const val HEIC_ENCODER_WORKING = 1
internal const val HEIC_ENCODER_BROKEN = 2
internal val TAG_REEL_MEDIA = "ie_reel_media".hashCode()
internal const val DM_ACTION_DOWNLOAD = 0
internal const val DM_ACTION_OPEN_APPS = 1
internal const val DM_ACTION_PREVIEW = 2
internal const val DM_ACTION_REPOST = 3
internal const val DM_ACTION_WHATSAPP_STORY = 4
internal const val DM_MESSAGE_ACTION_MARKER_PREFIX = "IE_DM_CONTEXT:"
internal const val DM_LONG_PRESS_DETECTION_MAX_AGE_MS = 4_000L
internal const val DM_LONG_PRESS_CONTEXT_MAX_AGE_MS = 20_000L
internal const val DM_RENDERED_MENU_CONTEXT_MAX_AGE_MS = 5 * 60_000L
internal const val DM_CUSTOM_ACTION_RESTORE_MAX_AGE_MS = 3_000L
internal const val DM_CUSTOM_ACTION_RESTORE_MIN_DELTA_PX = 24
internal const val ENABLE_FLICK_PERF_DIAGNOSTICS = false
internal const val ENABLE_GENERIC_MEDIA_URL_CAPTURE = false
internal const val ENABLE_GENERIC_POST_VIDEO_URL_CAPTURE = false
internal const val ENABLE_INSTANT_UPLOAD_DEBUG_LOGS = false
internal const val STORY_OPTION_DOWNLOAD = "Download"
internal const val STORY_OPTION_MARK_SEEN = "Mark as Seen"
internal const val STORY_OPTION_REPOST = "Repost Story"
internal const val STORY_OPTION_MENTIONS = "View Mentions"
internal const val EXTRA_INTERNAL_PROFILE_OPEN = "rex.insta.enhancer.extra.INTERNAL_PROFILE_OPEN"
internal const val KEEP_UNSENT_MARKER_TAG = "ie_keep_unsent_message_deleted_marker"
internal const val KEEP_UNSENT_MARKER_TEXT = "Message Deleted"
internal const val KEEP_UNSENT_PREFS = "instaeclipse_keep_unsent_deleted"
internal const val KEEP_UNSENT_PREF_IDS = "deleted_message_ids"
internal const val KEEP_UNSENT_PREF_TEXTS = "deleted_message_texts"
internal const val KEEP_UNSENT_PREF_TEXTS_JSON = "deleted_message_texts_json"
internal const val MIN_KEEP_UNSENT_PERSISTED_TEXT_LENGTH = 4
internal const val MAX_KEEP_UNSENT_IDS = 1024
internal const val KEEP_UNSENT_RECENT_TEXT_TTL_MS = 30 * 60 * 1000L
internal const val ENABLE_KEEP_UNSENT_VERBOSE_LOGS = false
internal const val KEEP_UNSENT_DEBUG_LOG_LIMIT = 650
internal const val KEEP_UNSENT_DEBUG_HARD_LOG_LIMIT = 900
internal const val KEEP_UNSENT_DEBUG_MIN_INTERVAL_MS = 160L
internal const val DEFAULT_VIEW_SCAN_LIMIT = 500
internal const val REFRESH_VIEW_SCAN_LIMIT = 1_200
internal const val BIOGRAPHY_HASH = 60358643
internal val broadMimeTypes = arrayOf(
    "*/*",
    "audio/*",
    "image/*",
    "video/*",
    "application/octet-stream",
    "application/pdf",
    "application/msword",
    "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
    "application/vnd.ms-excel",
    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
    "application/vnd.ms-powerpoint",
    "application/vnd.openxmlformats-officedocument.presentationml.presentation",
    "application/zip",
    "application/x-7z-compressed",
    "application/vnd.android.package-archive",
    "text/plain"
)
internal val pickerActions = setOf(Intent.ACTION_GET_CONTENT, Intent.ACTION_OPEN_DOCUMENT, Intent.ACTION_PICK)
internal val mediaStoreDownloadRoots = setOf(
    "Download",
    "Downloads",
    "Pictures",
    "DCIM",
    "Movies",
    "Music",
    "Ringtones",
    "Alarms",
    "Notifications",
    "Podcasts",
    "Audiobooks"
)
internal val dmActionLabels = arrayOf(
    "Download",
    "Open by Phone Apps",
    "Preview",
    "Repost",
    "Share to Whatsapp Story"
)
