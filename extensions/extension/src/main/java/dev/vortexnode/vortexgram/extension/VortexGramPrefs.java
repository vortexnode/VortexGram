package dev.vortexnode.vortexgram.extension;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;
import java.util.Map;
import java.util.Collections;

public final class VortexGramPrefs {
    private static final String PREFS_NAME = "vortexgram_prefs";

    public static final String KEY_DISABLE_UPDATE_CHECKS = "vg_disable_update_checks";
    public static final String KEY_PREFER_IN_APP_LOGIN_CODES = "vg_prefer_in_app_login_codes";
    public static final String KEY_DISABLE_ANALYTICS = "vg_disable_analytics";
    public static final String KEY_HIDE_ADS = "vg_hide_ads";
    public static final String KEY_HIDE_STORIES = "vg_hide_stories";
    public static final String KEY_STORIES_MODE = "vg_stories_mode";
    public static final int STORIES_MODE_SHOW = 0;
    public static final int STORIES_MODE_MENU = 1;
    public static final int STORIES_MODE_HIDE = 2;
    public static final String KEY_HIDE_UPSELLS = "vg_hide_upsells";
    public static final String KEY_EXACT_COUNTERS = "vg_exact_counters";
    public static final String KEY_SHOW_SECONDS = "vg_show_seconds";
    public static final String KEY_HIDE_PHONE_NUMBER = "vg_hide_phone_number";
    public static final String KEY_AUTO_EXPAND_QUOTES = "vg_auto_expand_quotes";
    public static final String KEY_AMOLED_BLACK = "vg_amoled_black";
    public static final String KEY_USE_SYSTEM_FONT = "vg_use_system_font";
    public static final String KEY_ROUND_VIDEO_NATIVE_60FPS = "vg_round_video_native_60fps";
    public static final String KEY_FORUM_VIEW_MODE = "vg_forum_view_mode";
    public static final String KEY_DISABLE_CHANNEL_MUTE_BTN = "vg_disable_channel_mute_btn";
    public static final String KEY_HIDE_CHANNEL_GIFT_BTN = "vg_hide_channel_gift_btn";
    public static final String KEY_HIDE_CHANNEL_SUGGEST_BTN = "vg_hide_channel_suggest_btn";
    public static final String KEY_HIDE_CHANNEL_SEARCH_BTN = "vg_hide_channel_search_btn";
    public static final String KEY_HIDE_BLOCKED_MESSAGES = "vg_hide_blocked_messages";
    public static final String KEY_FAST_UPLOAD = "vg_fast_upload";
    private static final String KEY_SAFE_MODE_NEXT_LAUNCH = "vg_safe_mode_next_launch";
    public static final String KEY_MATERIAL_YOU = "vg_material_you";
    public static final String KEY_DISABLE_CHAT_SWIPE = "vg_disable_chat_swipe";
    public static final String KEY_DISABLE_NEXT_CHANNEL = "vg_disable_next_channel";
    public static final String KEY_DISABLE_PULL_TO_ARCHIVE = "vg_disable_pull_to_archive";
    public static final String KEY_DISABLE_NEXT_TOPIC = "vg_disable_next_topic";
    public static final String KEY_LOCAL_PREMIUM = "vg_local_premium";
    public static final String KEY_FORWARD_NO_AUTHOR = "vg_forward_no_author";
    public static final String KEY_REAR_CAMERA_VIDEO_NOTES = "vg_rear_camera_video_notes";
    public static final String KEY_ORIGINAL_FILENAME = "vg_original_filename";
    public static final String KEY_VOICE_IN_FULL_PLAYER = "vg_voice_in_full_player";
    public static final String KEY_FASTER_DOWNLOADS = "vg_faster_downloads";
    public static final String KEY_DISABLE_DOUBLE_TAP_REACTION = "vg_disable_double_tap_reaction";
    public static final String KEY_DISABLE_AUTO_NEXT_VOICE = "vg_disable_auto_next_voice";
    public static final String KEY_DISABLE_SCREENSHOT_NOTIFICATION = "vg_disable_screenshot_notification";
    public static final String KEY_CLEAN_URL_TRACKERS = "vg_clean_url_trackers";
    public static final String KEY_HIDE_PINNED_MESSAGES = "vg_hide_pinned_messages";
    public static final String KEY_HIDE_KEYBOARD_ON_SCROLL = "vg_hide_keyboard_on_scroll";
    public static final String KEY_OPEN_LINKS_EXTERNAL = "vg_open_links_external";
    public static final String KEY_CONFIRM_BEFORE_CALL = "vg_confirm_before_call";
    public static final String KEY_PHOTO_HD_DEFAULT = "vg_photo_hd_default";
    public static final String KEY_ALWAYS_ADD_TO_FOLDER = "vg_always_add_to_folder";
    public static final String KEY_AUTODOWNLOAD_WHITELIST = "vg_autodownload_whitelist";
    public static final String KEY_AUTODOWNLOAD_TITLE_PREFIX = "vg_autodl_title_";
    public static final String KEY_CYCLIC_FOLDERS = "vg_cyclic_folders";
    public static final String KEY_ONEUI_FOLDER_CHIP = "vg_oneui_folder_chip";
    public static final String KEY_QUICK_SAVE_BUTTON = "vg_quick_save_button";
    public static final String KEY_ALLOW_SCREENSHOTS = "vg_allow_screenshots";
    public static final String KEY_SHOW_PEER_ID = "vg_show_peer_id";
    public static final String KEY_BYPASS_RESTRICTIONS = "vg_bypass_restrictions";
    public static final String KEY_TRANSLATE_OWN_MESSAGES = "vg_translate_own_messages";
    public static final String KEY_ANTI_DELETE_MESSAGES = "vg_anti_delete_messages";
    public static final String KEY_HIDE_SEARCH_ADS = "vg_hide_search_ads";
    public static final String KEY_HIDE_PROMO_BANNERS = "vg_hide_promo_banners";
    public static final String KEY_HIDE_SIMILAR_CHANNELS = "vg_hide_similar_channels";
    public static final String KEY_HIDE_POPULAR_APPS = "vg_hide_popular_apps";
    public static final String KEY_HIDE_GREETING_STICKER = "vg_hide_greeting_sticker";
    public static final String KEY_HIDE_CONTACTS_NAG = "vg_hide_contacts_nag";
    public static final String KEY_HIDE_DRAWER_PROMO = "vg_hide_drawer_promo";
    public static final String KEY_CONFIRM_SEND_STICKER = "vg_confirm_send_sticker";
    public static final String KEY_CONFIRM_SEND_GIF = "vg_confirm_send_gif";
    public static final String KEY_CONFIRM_SEND_VOICE = "vg_confirm_send_voice";
    public static final String KEY_CONFIRM_SEND_VIDEO_NOTE = "vg_confirm_send_video_note";
    public static final String KEY_CONFIRM_SEND_PHOTO = "vg_confirm_send_photo";
    public static final String KEY_QUICK_SHARE_BUTTON = "vg_quick_share_button";
    public static final String KEY_SMART_BTN_ICON = "vg_smart_btn_icon";
    public static final int SMART_ICON_SOLID_CUTOUT = 0;
    public static final int SMART_ICON_OUTLINE_ARROW = 1;
    public static final String KEY_SMART_BTN_SURFACE = "vg_smart_btn_surface";
    public static final int SMART_SURFACE_LIQUID_GLASS = 0;
    public static final int SMART_SURFACE_MONET_GLASS = 1;
    public static final String KEY_EXTENDED_SHARE_MENU = "vg_extended_share_menu";
    public static final String KEY_COLLAPSE_LONG_POSTS = "vg_collapse_long_posts";
    public static final String KEY_COLLAPSE_LONG_POSTS_LINES = "vg_collapse_long_posts_lines";
    public static final String KEY_SHARE_AS_LIST = "vg_share_as_list";
    private static final String KEY_DELETED_MESSAGES_STORE = "vg_deleted_messages_v1";
    public static final String KEY_DEFAULT_VIDEO_QUALITY = "vg_default_video_quality";
    public static final String VIDEO_QUALITY_BEST = "best";
    public static final String VIDEO_QUALITY_AUTO = "auto";
    public static final String VIDEO_QUALITY_1080 = "1080";
    public static final String VIDEO_QUALITY_720 = "720";
    public static final String VIDEO_QUALITY_480 = "480";
    public static final String VIDEO_QUALITY_360 = "360";
    public static final String VIDEO_QUALITY_240 = "240";
    public static final String KEY_VERBOSE_LOGGING = "vg_verbose_logging";
    public static final String KEY_HIGHLIGHT_DAYS = "vg_highlight_days";
    public static final String KEY_ALL_VIEWED_AT = "vg_all_viewed_at";
    public static final String KEY_FIRST_SEEN_PREFIX = "vg_feat_seen_";
    public static final String KEY_PENDING_CRASH_DIALOG = "vg_pending_crash_dialog";
    public static final String KEY_MSG_MENU_COPY_PART = "vg_msg_menu_copy_part";
    public static final String KEY_MSG_MENU_COPY_PHOTO = "vg_msg_menu_copy_photo";
    public static final String KEY_MSG_MENU_DETAILS = "vg_msg_menu_details";
    public static final String KEY_MSG_MENU_DETAILS_JSON = "vg_msg_menu_details_json";
    public static final String KEY_MSG_MENU_REPEAT = "vg_msg_menu_repeat";
    public static final String KEY_MSG_MENU_REPEAT_NO_QUOTE = "vg_msg_menu_repeat_no_quote";
    public static final String KEY_MSG_MENU_REPLY_PM = "vg_msg_menu_reply_pm";
    public static final String KEY_MSG_MENU_BOOKMARKS = "vg_msg_menu_bookmarks";
    public static final String KEY_MSG_MENU_HIDE_FOR_ME = "vg_msg_menu_hide_for_me";
    public static final String KEY_STICKER_SIZE = "vg_sticker_size";
    public static final String KEY_HIDE_TIME_ON_STICKERS = "vg_hide_time_on_stickers";
    public static final String KEY_NORMAL_PASTE = "vg_normal_paste";
    public static final String KEY_OPEN_LINKS_NO_CONFIRM = "vg_open_links_no_confirm";
    public static final String KEY_HIDE_CAMERA_TILE = "vg_hide_camera_tile";
    public static final String KEY_SHOW_DC_IN_PROFILE = "vg_show_dc_in_profile";
    public static final String KEY_BACK_AFTER_PINNED_JUMP = "vg_back_after_pinned_jump";
    public static final String KEY_FLOATING_DATE_FULL = "vg_floating_date_full";
    public static final String KEY_PINNED_MENU_ENABLED = "vg_pinned_menu_enabled";
    public static final String KEY_PINNED_MANUAL_HIDE = "vg_pinned_manual_hide";
    public static final String KEY_PINNED_GLOBAL_SHOW = "vg_pinned_global_show";
    public static final String KEY_KEEP_VIDEOS_MUTED = "vg_keep_videos_muted";
    public static final String KEY_AUTOPAUSE_VIDEO_BG = "vg_autopause_video_bg";
    public static final String KEY_AUTOPAUSE_VIDEO_LOCK = "vg_autopause_video_lock";
    public static final String KEY_AUTOPAUSE_ROUND_BG = "vg_autopause_round_bg";
    public static final String KEY_AUTOPAUSE_ROUND_LOCK = "vg_autopause_round_lock";
    public static final String KEY_AUTOPAUSE_VOICE_BG = "vg_autopause_voice_bg";
    public static final String KEY_AUTOPAUSE_VOICE_LOCK = "vg_autopause_voice_lock";
    public static final String KEY_ENHANCED_MEDIA_SEND_MENU = "vg_enhanced_media_send_menu";
    public static final String KEY_CLEAR_CHAT_CACHE = "vg_clear_chat_cache";
    public static final String KEY_PAUSE_VIDEO_PREFETCH = "vg_pause_video_prefetch";
    public static final String KEY_VIDEO_PLAYER_HUD = "vg_video_player_hud";
    public static final String KEY_DOUBLE_TAP_SEEK_SEC = "vg_double_tap_seek_sec";
    public static final String KEY_DISABLE_PROXIMITY_SENSOR = "vg_disable_proximity_sensor";
    public static final String KEY_APP_ICON = "vg_app_icon";
    public static final String KEY_NOTIF_ICON = "vg_notif_icon";
    public static final String KEY_VORTEX_AUDIO_PLAYER = "vg_vortex_audio_player";
    public static final String KEY_AUDIO_WAVE_REACTIVE = "vg_audio_wave_reactive";
    public static final String KEY_LOCKSCREEN_PLAYER = "vg_lockscreen_player";
    public static final String KEY_PLAYER_COVER_FULLBLEED = "vg_player_cover_fullbleed";
    public static final String KEY_AUDIO_SLEEP_TIMER = "vg_audio_sleep_timer";
    public static final String KEY_AUDIO_LYRICS = "vg_audio_lyrics";
    public static final int MSG_MENU_TOTAL_COUNT = 7;

    // Stage 5.1: Chat List & Folders Pro
    private static final String KEY_HEADER_DOWNLOADS_BTN = "vg_header_downloads_btn";
    private static final String KEY_HEADER_PROXY_BTN = "vg_header_proxy_btn";
    private static final String KEY_BOTTOM_BAR_MODE = "vg_bottom_bar_mode";
    private static final String KEY_BOTTOM_BAR_TABS_MASK = "vg_bottom_bar_tabs_mask";
    private static final String KEY_BOTTOM_BAR_TABS_ORDER = "vg_bottom_bar_tabs_order";
    private static final String KEY_BOTTOM_BAR_LONG_TAP = "vg_bottom_bar_long_tap";
    private static final String KEY_HIDE_CHAT_FAB = "vg_hide_chat_fab";
    private static final String KEY_HIDE_STORIES_FAB = "vg_hide_stories_fab";
    private static final String KEY_FOLDER_TAB_STYLE = "vg_folder_tab_style";
    private static final String KEY_START_FOLDER_ID = "vg_start_folder_id";
    private static final String KEY_HIDE_ALL_CHATS = "vg_hide_all_chats";
    private static final String KEY_ARCHIVE_AS_TAB = "vg_archive_as_tab";
    private static final String KEY_FOLDER_UNREAD_MODE = "vg_folder_unread_mode";
    private static final String KEY_FOLDERS_AT_BOTTOM = "vg_folders_at_bottom";
    private static final String KEY_UNREAD_CHATS_FIRST = "vg_unread_chats_first";
    private static final String KEY_RECENT_CHATS_BAR = "vg_recent_chats_bar";
    private static final String KEY_RECENT_CHATS_COUNT = "vg_recent_chats_count";
    private static final String KEY_RECENT_CHATS_SIDE = "vg_recent_chats_side";
    private static final String KEY_RECENT_CHATS_Y_FRAC = "vg_recent_chats_y_frac";
    private static final String KEY_RECENT_CHATS_HISTORY = "vg_recent_chats_history";
    private static final String KEY_SEARCH_ONLY_MY_CHATS = "vg_search_only_my_chats";
    private static final String KEY_PLAY_GIF_AS_VIDEO = "vg_play_gif_as_video";
    private static final String KEY_CUSTOM_FOLDER_ORDER = "vg_custom_folder_order";
    private static final String KEY_LOG_EXPORT_TREE_URI = "vg_log_export_tree_uri";
    private static final String KEY_LAST_EMERGENCY_DUMP_MS = "vg_last_emergency_dump_ms";

    public static final String FEATURE_CORE_SETTINGS = "feat_core_settings_010";
    public static final String FEATURE_PRIVACY_CLEAN = "feat_privacy_clean_010";
    public static final String FEATURE_DISABLE_UPDATES = "feat_disable_updates_010";
    public static final String FEATURE_IN_APP_CODES = "feat_in_app_codes_010";
    public static final String FEATURE_DIAGNOSTIC_LOGS = "feat_diagnostic_logs_010";
    public static final String FEATURE_ABOUT_UPDATER = "feat_about_updater_010";
    public static final String FEATURE_READABILITY = "feat_readability_011";
    public static final String FEATURE_CHAT_ERGONOMICS = "feat_chat_ergonomics_011";
    public static final String FEATURE_AMOLED = "feat_amoled_012";
    public static final String FEATURE_MATERIAL_YOU_092 = "feat_material_you_092";
    public static final String FEATURE_SWIPE_NEXT = "feat_swipe_next_012";
    public static final String FEATURE_LOCAL_PREMIUM = "feat_local_premium_014";
    public static final String FEATURE_FORWARD_NO_AUTHOR = "feat_forward_no_author_015";
    public static final String FEATURE_MEDIA_BLOCK3 = "feat_media_block3_015";
    public static final String FEATURE_WAVE2_CHATS = "feat_wave2_chats_016";
    public static final String FEATURE_WAVE2_MEDIA = "feat_wave2_media_016";
    public static final String FEATURE_WAVE2_PRIVACY = "feat_wave2_privacy_016";
    public static final String FEATURE_WAVE2_B2_CHATS = "feat_wave2_b2_chats_017";
    public static final String FEATURE_WAVE2_B2_PRIVACY = "feat_wave2_b2_privacy_017";
    public static final String FEATURE_WAVE2_B3_CHATS = "feat_wave2_b3_chats_018";
    public static final String FEATURE_WAVE2_B3_MEDIA = "feat_wave2_b3_media_018";
    public static final String FEATURE_WAVE2_B4_CHATS = "feat_wave2_b4_chats_019";
    public static final String FEATURE_WAVE2_B5_CHATS = "feat_wave2_b5_chats_020";
    public static final String FEATURE_WAVE2_B5_PRIVACY = "feat_wave2_b5_privacy_020";
    public static final String FEATURE_WAVE2_B6_APPEARANCE = "feat_wave2_b6_appearance_022";
    public static final String FEATURE_RESTRICTIONS_PATCH = "feat_restrictions_patch_023";
    public static final String FEATURE_VIDEO_QUALITY = "feat_video_quality_024";
    public static final String FEATURE_TRANSLATE_OWN = "feat_translate_own_026";
    public static final String FEATURE_ANTI_DELETE = "feat_anti_delete_026";
    public static final String FEATURE_CLEANUP_PACK = "feat_cleanup_pack_033";
    public static final String FEATURE_SEND_CONFIRM = "feat_send_confirm_034";
    public static final String FEATURE_QUICK_SHARE = "feat_quick_share_035";
    public static final String FEATURE_EXTENDED_SHARE = "feat_extended_share_036";
    public static final String FEATURE_COLLAPSE_LONG_POSTS = "feat_collapse_long_posts_042";
    public static final String FEATURE_MESSAGE_MENU_STAGE1 = "feat_msg_menu_stage1_058";
    public static final String FEATURE_MESSAGE_MENU_STAGE2 = "feat_msg_menu_stage2_059";
    public static final String FEATURE_MESSAGE_MENU_STAGE3 = "feat_msg_menu_stage3_060";
    public static final String FEATURE_STICKERS_STAGE4 = "feat_stickers_stage4_061";
    public static final String FEATURE_MENU_BACKUP_062 = "feat_menu_backup_062";
    public static final String FEATURE_QOL_PACK1_063 = "feat_qol_pack1_063";
    public static final String FEATURE_MEDIA_ENHANCER_064 = "feat_media_enhancer_064";
    public static final String FEATURE_MEDIA_STAGE2_065 = "feat_media_stage2_065";
    public static final String FEATURE_MEDIA_STAGE3_066 = "feat_media_stage3_066";
    public static final String FEATURE_MEDIA_STAGE32_067 = "feat_media_stage32_067";
    public static final String FEATURE_ICONS_068 = "feat_icons_068";
    public static final String FEATURE_AUDIO_PLAYER_069 = "feat_audio_player_069";
    public static final String FEATURE_VORTEX_PLAYER_072 = "feat_vortex_player_072";
    public static final String FEATURE_LOCKSCREEN_PLAYER_086 = "feat_lockscreen_player_086";
    public static final String FEATURE_ONEUI_FOLDER_CHIP_089 = "feat_oneui_folder_chip_089";
    public static final String FEATURE_CHAT_LIST_PRO_090 = "feat_chat_list_pro_090";
    public static final String FEATURE_CHAT_LIST_FOLDERS_091 = "feat_chat_list_folders_091";
    public static final String FEATURE_CHAT_LIST_STAGE53_129 = "feat_chat_list_stage53_129";
    public static final String FEATURE_BOTTOM_BAR_REORDER_134 = "feat_bottom_bar_reorder_134";
    public static final String FEATURE_STORIES_PRO_138 = "feat_stories_pro_138";
    public static final String FEATURE_SYSTEM_FONT_139 = "feat_system_font_139";
    public static final String FEATURE_ROUND_VIDEO_140 = "feat_round_video_140";
    public static final String FEATURE_FORUM_VIEW_141 = "feat_forum_view_141";
    public static final String FEATURE_CHANNEL_BLOCKED_141 = "feat_channel_blocked_141";
    public static final String FEATURE_FAST_UPLOAD_142 = "feat_fast_upload_142";
    public static final String FEATURE_SAFE_MODE_142 = "feat_safe_mode_142";

    public static final String[] ALL_FEATURES = new String[] {
        FEATURE_CORE_SETTINGS,
        FEATURE_PRIVACY_CLEAN,
        FEATURE_DISABLE_UPDATES,
        FEATURE_IN_APP_CODES,
        FEATURE_DIAGNOSTIC_LOGS,
        FEATURE_ABOUT_UPDATER,
        FEATURE_READABILITY,
        FEATURE_CHAT_ERGONOMICS,
        FEATURE_AMOLED,
        FEATURE_MATERIAL_YOU_092,
        FEATURE_SWIPE_NEXT,
        FEATURE_LOCAL_PREMIUM,
        FEATURE_FORWARD_NO_AUTHOR,
        FEATURE_MEDIA_BLOCK3,
        FEATURE_WAVE2_CHATS,
        FEATURE_WAVE2_MEDIA,
        FEATURE_WAVE2_PRIVACY,
        FEATURE_WAVE2_B2_CHATS,
        FEATURE_WAVE2_B2_PRIVACY,
        FEATURE_WAVE2_B3_CHATS,
        FEATURE_WAVE2_B3_MEDIA,
        FEATURE_WAVE2_B4_CHATS,
        FEATURE_WAVE2_B5_CHATS,
        FEATURE_WAVE2_B5_PRIVACY,
        FEATURE_WAVE2_B6_APPEARANCE,
        FEATURE_RESTRICTIONS_PATCH,
        FEATURE_VIDEO_QUALITY,
        FEATURE_TRANSLATE_OWN,
        FEATURE_ANTI_DELETE,
        FEATURE_CLEANUP_PACK,
        FEATURE_SEND_CONFIRM,
        FEATURE_QUICK_SHARE,
        FEATURE_EXTENDED_SHARE,
        FEATURE_COLLAPSE_LONG_POSTS,
        FEATURE_MESSAGE_MENU_STAGE1,
        FEATURE_MESSAGE_MENU_STAGE2,
        FEATURE_MESSAGE_MENU_STAGE3,
        FEATURE_STICKERS_STAGE4,
        FEATURE_MENU_BACKUP_062,
        FEATURE_QOL_PACK1_063,
        FEATURE_MEDIA_ENHANCER_064,
        FEATURE_MEDIA_STAGE2_065,
        FEATURE_MEDIA_STAGE3_066,
        FEATURE_MEDIA_STAGE32_067,
        FEATURE_ICONS_068,
        FEATURE_AUDIO_PLAYER_069,
        FEATURE_VORTEX_PLAYER_072,
        FEATURE_LOCKSCREEN_PLAYER_086,
        FEATURE_ONEUI_FOLDER_CHIP_089,
        FEATURE_CHAT_LIST_PRO_090,
        FEATURE_CHAT_LIST_FOLDERS_091,
        FEATURE_CHAT_LIST_STAGE53_129,
        FEATURE_BOTTOM_BAR_REORDER_134,
        FEATURE_STORIES_PRO_138,
        FEATURE_SYSTEM_FONT_139,
        FEATURE_ROUND_VIDEO_140,
        FEATURE_FORUM_VIEW_141,
        FEATURE_CHANNEL_BLOCKED_141,
        FEATURE_FAST_UPLOAD_142,
        FEATURE_SAFE_MODE_142
    };

    private static volatile Context appContext;
    private static volatile String cachedVersion;

    private VortexGramPrefs() {}

    private static volatile boolean sSafeModeActive = false;
    private static volatile boolean sSafeModeChecked = false;
    private static final ThreadLocal<Integer> sRawReadDepth = new ThreadLocal<>();

    public static boolean isSafeModeActive() {
        return sSafeModeActive;
    }

    public static void beginRawRead() {
        Integer d = sRawReadDepth.get();
        sRawReadDepth.set(d == null ? 1 : d + 1);
    }

    public static void endRawRead() {
        Integer d = sRawReadDepth.get();
        if (d == null || d <= 1) {
            sRawReadDepth.remove();
        } else {
            sRawReadDepth.set(d - 1);
        }
    }

    public static boolean isHookBypassed() {
        if (!sSafeModeActive) return false;
        Integer d = sRawReadDepth.get();
        return d == null || d <= 0;
    }

    public static void armSafeModeNextLaunch(Context ctx) {
        SharedPreferences p = prefs(ctx);
        if (p != null) {
            p.edit().putBoolean(KEY_SAFE_MODE_NEXT_LAUNCH, true).commit();
        }
    }

    private static void checkSafeModeOnStartup(Context ctx) {
        if (sSafeModeChecked || ctx == null) return;
        sSafeModeChecked = true;
        try {
            SharedPreferences p = prefs(ctx);
            if (p != null && p.getBoolean(KEY_SAFE_MODE_NEXT_LAUNCH, false)) {
                sSafeModeActive = true;
                p.edit().putBoolean(KEY_SAFE_MODE_NEXT_LAUNCH, false).commit();
            }
        } catch (Throwable ignored) {}
    }

    public static void init(Context ctx) {
        if (ctx != null && appContext == null) {
            appContext = ctx.getApplicationContext();
            ensureFeatureTimestamps(appContext);
        checkSafeModeOnStartup(appContext);
            VortexGramMediaTools.ensureInappCameraRestored(appContext);
        }
    }

    public static Context getAppContext() {
        return appContext;
    }

    private static SharedPreferences prefs(Context ctx) {
        Context c = ctx != null ? ctx.getApplicationContext() : appContext;
        return c.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    private static void ensureFeatureTimestamps(Context ctx) {
        SharedPreferences sp = prefs(ctx);
        SharedPreferences.Editor ed = sp.edit();
        long now = System.currentTimeMillis();
        boolean changed = false;
        for (String feat : ALL_FEATURES) {
            String key = KEY_FIRST_SEEN_PREFIX + feat;
            if (!sp.contains(key)) {
                ed.putLong(key, now);
                changed = true;
            }
        }
        if (changed) ed.apply();
    }

    public static boolean isDisableUpdateChecks(Context ctx) {
        if (isHookBypassed()) return false;
        return prefs(ctx).getBoolean(KEY_DISABLE_UPDATE_CHECKS, true);
    }
    public static void setDisableUpdateChecks(Context ctx, boolean v) {
        prefs(ctx).edit().putBoolean(KEY_DISABLE_UPDATE_CHECKS, v).apply();
    }

    public static boolean isPreferInAppLoginCodes(Context ctx) {
        if (isHookBypassed()) return false;
        return prefs(ctx).getBoolean(KEY_PREFER_IN_APP_LOGIN_CODES, false);
    }
    public static void setPreferInAppLoginCodes(Context ctx, boolean v) {
        prefs(ctx).edit().putBoolean(KEY_PREFER_IN_APP_LOGIN_CODES, v).apply();
    }

    public static boolean isDisableAnalytics(Context ctx) {
        if (isHookBypassed()) return false;
        return prefs(ctx).getBoolean(KEY_DISABLE_ANALYTICS, true);
    }
    public static void setDisableAnalytics(Context ctx, boolean v) {
        prefs(ctx).edit().putBoolean(KEY_DISABLE_ANALYTICS, v).apply();
    }

    public static boolean isHideAds(Context ctx) {
        if (isHookBypassed()) return false;
        return prefs(ctx).getBoolean(KEY_HIDE_ADS, true);
    }
    public static void setHideAds(Context ctx, boolean v) {
        prefs(ctx).edit().putBoolean(KEY_HIDE_ADS, v).apply();
    }

    public static boolean isHideSearchAds(Context ctx) {
        if (isHookBypassed()) return false;
        return prefs(ctx).getBoolean(KEY_HIDE_SEARCH_ADS, false);
    }
    public static void setHideSearchAds(Context ctx, boolean v) {
        prefs(ctx).edit().putBoolean(KEY_HIDE_SEARCH_ADS, v).apply();
    }

    public static boolean isHidePromoBanners(Context ctx) {
        if (isHookBypassed()) return false;
        return prefs(ctx).getBoolean(KEY_HIDE_PROMO_BANNERS, false);
    }
    public static void setHidePromoBanners(Context ctx, boolean v) {
        prefs(ctx).edit().putBoolean(KEY_HIDE_PROMO_BANNERS, v).apply();
    }

    public static boolean isHideSimilarChannels(Context ctx) {
        if (isHookBypassed()) return false;
        return prefs(ctx).getBoolean(KEY_HIDE_SIMILAR_CHANNELS, false);
    }
    public static void setHideSimilarChannels(Context ctx, boolean v) {
        prefs(ctx).edit().putBoolean(KEY_HIDE_SIMILAR_CHANNELS, v).apply();
    }

    public static boolean isHidePopularApps(Context ctx) {
        if (isHookBypassed()) return false;
        return prefs(ctx).getBoolean(KEY_HIDE_POPULAR_APPS, false);
    }
    public static void setHidePopularApps(Context ctx, boolean v) {
        prefs(ctx).edit().putBoolean(KEY_HIDE_POPULAR_APPS, v).apply();
    }

    public static boolean isHideGreetingSticker(Context ctx) {
        if (isHookBypassed()) return false;
        return prefs(ctx).getBoolean(KEY_HIDE_GREETING_STICKER, false);
    }
    public static void setHideGreetingSticker(Context ctx, boolean v) {
        prefs(ctx).edit().putBoolean(KEY_HIDE_GREETING_STICKER, v).apply();
    }

    public static boolean isHideContactsNag(Context ctx) {
        if (isHookBypassed()) return false;
        return prefs(ctx).getBoolean(KEY_HIDE_CONTACTS_NAG, false);
    }
    public static void setHideContactsNag(Context ctx, boolean v) {
        prefs(ctx).edit().putBoolean(KEY_HIDE_CONTACTS_NAG, v).apply();
    }

    public static boolean isHideDrawerPromo(Context ctx) {
        if (isHookBypassed()) return false;
        return prefs(ctx).getBoolean(KEY_HIDE_DRAWER_PROMO, false);
    }
    public static void setHideDrawerPromo(Context ctx, boolean v) {
        prefs(ctx).edit().putBoolean(KEY_HIDE_DRAWER_PROMO, v).apply();
    }

    public static int getActiveCleanupCount(Context ctx) {
        int c = 0;
        if (isHideAds(ctx)) c++;
        if (isHideSearchAds(ctx)) c++;
        if (isHidePromoBanners(ctx)) c++;
        if (isHideSimilarChannels(ctx)) c++;
        if (isHidePopularApps(ctx)) c++;
        if (isHideGreetingSticker(ctx)) c++;
        if (isHideContactsNag(ctx)) c++;
        if (isHideDrawerPromo(ctx)) c++;
        return c;
    }

    public static int getStoriesMode(Context ctx) {
        if (isHookBypassed()) return STORIES_MODE_SHOW;
        SharedPreferences sp = prefs(ctx);
        if (sp.contains(KEY_STORIES_MODE)) {
            int m = sp.getInt(KEY_STORIES_MODE, STORIES_MODE_SHOW);
            if (m < STORIES_MODE_SHOW || m > STORIES_MODE_HIDE) return STORIES_MODE_SHOW;
            return m;
        }
        return sp.getBoolean(KEY_HIDE_STORIES, false) ? STORIES_MODE_HIDE : STORIES_MODE_SHOW;
    }
    public static void setStoriesMode(Context ctx, int mode) {
        int safe = Math.max(STORIES_MODE_SHOW, Math.min(STORIES_MODE_HIDE, mode));
        prefs(ctx).edit()
            .putInt(KEY_STORIES_MODE, safe)
            .putBoolean(KEY_HIDE_STORIES, safe != STORIES_MODE_SHOW)
            .apply();
    }
    public static boolean isHideStories(Context ctx) {
        if (isHookBypassed()) return false;
        return getStoriesMode(ctx) != STORIES_MODE_SHOW;
    }
    public static void setHideStories(Context ctx, boolean v) {
        setStoriesMode(ctx, v ? STORIES_MODE_HIDE : STORIES_MODE_SHOW);
    }

    public static boolean isHideUpsells(Context ctx) {
        if (isHookBypassed()) return false;
        return prefs(ctx).getBoolean(KEY_HIDE_UPSELLS, false);
    }
    public static void setHideUpsells(Context ctx, boolean v) {
        prefs(ctx).edit().putBoolean(KEY_HIDE_UPSELLS, v).apply();
    }

    public static boolean isExactCounters(Context ctx) {
        if (isHookBypassed()) return false;
        return prefs(ctx).getBoolean(KEY_EXACT_COUNTERS, false);
    }
    public static void setExactCounters(Context ctx, boolean v) {
        prefs(ctx).edit().putBoolean(KEY_EXACT_COUNTERS, v).apply();
    }

    public static boolean isShowSeconds(Context ctx) {
        if (isHookBypassed()) return false;
        return prefs(ctx).getBoolean(KEY_SHOW_SECONDS, false);
    }
    public static void setShowSeconds(Context ctx, boolean v) {
        prefs(ctx).edit().putBoolean(KEY_SHOW_SECONDS, v).apply();
    }

    public static boolean isHidePhoneNumber(Context ctx) {
        if (isHookBypassed()) return false;
        return prefs(ctx).getBoolean(KEY_HIDE_PHONE_NUMBER, false);
    }
    public static void setHidePhoneNumber(Context ctx, boolean v) {
        prefs(ctx).edit().putBoolean(KEY_HIDE_PHONE_NUMBER, v).apply();
    }

    public static boolean isAutoExpandQuotes(Context ctx) {
        if (isHookBypassed()) return false;
        return prefs(ctx).getBoolean(KEY_AUTO_EXPAND_QUOTES, false);
    }
    public static void setAutoExpandQuotes(Context ctx, boolean v) {
        prefs(ctx).edit().putBoolean(KEY_AUTO_EXPAND_QUOTES, v).apply();
    }

    public static boolean isAmoledBlack(Context ctx) {
        if (isHookBypassed()) return false;
        return prefs(ctx).getBoolean(KEY_AMOLED_BLACK, false);
    }
    public static void setAmoledBlack(Context ctx, boolean v) {
        prefs(ctx).edit().putBoolean(KEY_AMOLED_BLACK, v).apply();
    }

    public static boolean isUseSystemFont(Context ctx) {
        if (isHookBypassed()) return false;
        return prefs(ctx).getBoolean(KEY_USE_SYSTEM_FONT, false);
    }
    public static void setUseSystemFont(Context ctx, boolean v) {
        prefs(ctx).edit().putBoolean(KEY_USE_SYSTEM_FONT, v).apply();
        VortexGramHooks.setCachedUseSystemFont(v);
    }

    public static boolean isMaterialYou(Context ctx) {
        if (isHookBypassed()) return false;
        return prefs(ctx).getBoolean(KEY_MATERIAL_YOU, false);
    }
    public static void setMaterialYou(Context ctx, boolean v) {
        prefs(ctx).edit().putBoolean(KEY_MATERIAL_YOU, v).apply();
    }

    public static boolean isDisableChatSwipe(Context ctx) {
        if (isHookBypassed()) return false;
        return prefs(ctx).getBoolean(KEY_DISABLE_CHAT_SWIPE, false);
    }
    public static void setDisableChatSwipe(Context ctx, boolean v) {
        prefs(ctx).edit().putBoolean(KEY_DISABLE_CHAT_SWIPE, v).apply();
    }

    public static boolean isDisableNextChannel(Context ctx) {
        if (isHookBypassed()) return false;
        return prefs(ctx).getBoolean(KEY_DISABLE_NEXT_CHANNEL, false);
    }
    public static void setDisableNextChannel(Context ctx, boolean v) {
        prefs(ctx).edit().putBoolean(KEY_DISABLE_NEXT_CHANNEL, v).apply();
    }

    public static boolean isDisablePullToArchive(Context ctx) {
        if (isHookBypassed()) return false;
        return prefs(ctx).getBoolean(KEY_DISABLE_PULL_TO_ARCHIVE, false);
    }

    public static void setDisablePullToArchive(Context ctx, boolean v) {
        prefs(ctx).edit().putBoolean(KEY_DISABLE_PULL_TO_ARCHIVE, v).apply();
        VortexGramHooks.setCachedDisablePullToArchive(v);
    }

    public static boolean isDisableNextTopic(Context ctx) {
        if (isHookBypassed()) return false;
        return prefs(ctx).getBoolean(KEY_DISABLE_NEXT_TOPIC, false);
    }

    public static void setDisableNextTopic(Context ctx, boolean v) {
        prefs(ctx).edit().putBoolean(KEY_DISABLE_NEXT_TOPIC, v).apply();
    }

    public static boolean isLocalPremium(Context ctx) {
        if (isHookBypassed()) return false;
        return prefs(ctx).getBoolean(KEY_LOCAL_PREMIUM, false);
    }
    public static void setLocalPremium(Context ctx, boolean v) {
        prefs(ctx).edit().putBoolean(KEY_LOCAL_PREMIUM, v).apply();
    }

    public static boolean isForwardNoAuthor(Context ctx) {
        if (isHookBypassed()) return false;
        return prefs(ctx).getBoolean(KEY_FORWARD_NO_AUTHOR, false);
    }
    public static void setForwardNoAuthor(Context ctx, boolean v) {
        prefs(ctx).edit().putBoolean(KEY_FORWARD_NO_AUTHOR, v).apply();
    }

    public static boolean isRearCameraVideoNotes(Context ctx) {
        if (isHookBypassed()) return false;
        return prefs(ctx).getBoolean(KEY_REAR_CAMERA_VIDEO_NOTES, false);
    }
    public static void setRearCameraVideoNotes(Context ctx, boolean v) {
        prefs(ctx).edit().putBoolean(KEY_REAR_CAMERA_VIDEO_NOTES, v).apply();
    }

    public static boolean isOriginalFilename(Context ctx) {
        if (isHookBypassed()) return false;
        return prefs(ctx).getBoolean(KEY_ORIGINAL_FILENAME, false);
    }
    public static void setOriginalFilename(Context ctx, boolean v) {
        prefs(ctx).edit().putBoolean(KEY_ORIGINAL_FILENAME, v).apply();
    }

    public static boolean isVoiceInFullPlayer(Context ctx) {
        if (isHookBypassed()) return false;
        return prefs(ctx).getBoolean(KEY_VOICE_IN_FULL_PLAYER, false);
    }
    public static void setVoiceInFullPlayer(Context ctx, boolean v) {
        prefs(ctx).edit().putBoolean(KEY_VOICE_IN_FULL_PLAYER, v).apply();
    }

    public static boolean isFasterDownloads(Context ctx) {
        if (isHookBypassed()) return false;
        return prefs(ctx).getBoolean(KEY_FASTER_DOWNLOADS, false);
    }
    public static void setFasterDownloads(Context ctx, boolean v) {
        prefs(ctx).edit().putBoolean(KEY_FASTER_DOWNLOADS, v).apply();
    }

    public static boolean isDisableDoubleTapReaction(Context ctx) {
        if (isHookBypassed()) return false;
        return prefs(ctx).getBoolean(KEY_DISABLE_DOUBLE_TAP_REACTION, false);
    }
    public static void setDisableDoubleTapReaction(Context ctx, boolean v) {
        prefs(ctx).edit().putBoolean(KEY_DISABLE_DOUBLE_TAP_REACTION, v).apply();
    }

    public static boolean isDisableAutoNextVoice(Context ctx) {
        if (isHookBypassed()) return false;
        return prefs(ctx).getBoolean(KEY_DISABLE_AUTO_NEXT_VOICE, false);
    }
    public static void setDisableAutoNextVoice(Context ctx, boolean v) {
        prefs(ctx).edit().putBoolean(KEY_DISABLE_AUTO_NEXT_VOICE, v).apply();
    }

    public static boolean isDisableScreenshotNotification(Context ctx) {
        if (isHookBypassed()) return false;
        return prefs(ctx).getBoolean(KEY_DISABLE_SCREENSHOT_NOTIFICATION, false);
    }
    public static void setDisableScreenshotNotification(Context ctx, boolean v) {
        prefs(ctx).edit().putBoolean(KEY_DISABLE_SCREENSHOT_NOTIFICATION, v).apply();
    }

    public static boolean isCleanUrlTrackers(Context ctx) {
        if (isHookBypassed()) return false;
        return prefs(ctx).getBoolean(KEY_CLEAN_URL_TRACKERS, false);
    }
    public static void setCleanUrlTrackers(Context ctx, boolean v) {
        prefs(ctx).edit().putBoolean(KEY_CLEAN_URL_TRACKERS, v).apply();
    }

    public static boolean isHidePinnedMessages(Context ctx) {
        if (isHookBypassed()) return false;
        return prefs(ctx).getBoolean(KEY_HIDE_PINNED_MESSAGES, false);
    }
    public static void setHidePinnedMessages(Context ctx, boolean v) {
        prefs(ctx).edit()
            .putBoolean(KEY_HIDE_PINNED_MESSAGES, v)
            .putString(KEY_PINNED_GLOBAL_SHOW, "")
            .apply();
    }

    public static boolean isHideKeyboardOnScroll(Context ctx) {
        if (isHookBypassed()) return false;
        return prefs(ctx).getBoolean(KEY_HIDE_KEYBOARD_ON_SCROLL, false);
    }
    public static void setHideKeyboardOnScroll(Context ctx, boolean v) {
        prefs(ctx).edit().putBoolean(KEY_HIDE_KEYBOARD_ON_SCROLL, v).apply();
    }

    public static boolean isOpenLinksExternal(Context ctx) {
        if (isHookBypassed()) return false;
        return prefs(ctx).getBoolean(KEY_OPEN_LINKS_EXTERNAL, false);
    }
    public static void setOpenLinksExternal(Context ctx, boolean v) {
        prefs(ctx).edit().putBoolean(KEY_OPEN_LINKS_EXTERNAL, v).apply();
    }

    public static boolean isConfirmBeforeCall(Context ctx) {
        if (isHookBypassed()) return false;
        return prefs(ctx).getBoolean(KEY_CONFIRM_BEFORE_CALL, false);
    }
    public static void setConfirmBeforeCall(Context ctx, boolean v) {
        prefs(ctx).edit().putBoolean(KEY_CONFIRM_BEFORE_CALL, v).apply();
    }

    public static boolean isPhotoHdDefault(Context ctx) {
        if (isHookBypassed()) return false;
        return prefs(ctx).getBoolean(KEY_PHOTO_HD_DEFAULT, false);
    }
    public static void setPhotoHdDefault(Context ctx, boolean v) {
        prefs(ctx).edit().putBoolean(KEY_PHOTO_HD_DEFAULT, v).apply();
    }

    public static boolean isAlwaysAddToFolder(Context ctx) {
        if (isHookBypassed()) return false;
        return prefs(ctx).getBoolean(KEY_ALWAYS_ADD_TO_FOLDER, false);
    }
    public static void setAlwaysAddToFolder(Context ctx, boolean v) {
        prefs(ctx).edit().putBoolean(KEY_ALWAYS_ADD_TO_FOLDER, v).apply();
    }

    public static Set<String> getAutoDownloadWhitelist(Context ctx) {
        Set<String> stored = prefs(ctx).getStringSet(KEY_AUTODOWNLOAD_WHITELIST, null);
        return stored != null ? new HashSet<>(stored) : new HashSet<>();
    }
    public static boolean isAutoDownloadWhitelisted(Context ctx, long dialogId) {
        if (isHookBypassed()) return false;
        Set<String> stored = prefs(ctx).getStringSet(KEY_AUTODOWNLOAD_WHITELIST, null);
        return stored != null && stored.contains(Long.toString(dialogId));
    }
    public static void setAutoDownloadWhitelist(Context ctx, Set<String> ids) {
        prefs(ctx).edit().putStringSet(KEY_AUTODOWNLOAD_WHITELIST, new HashSet<>(ids)).apply();
    }
    public static int getAutoDownloadWhitelistCount(Context ctx) {
        Set<String> stored = prefs(ctx).getStringSet(KEY_AUTODOWNLOAD_WHITELIST, null);
        return stored != null ? stored.size() : 0;
    }
    public static void setAutoDownloadTitle(Context ctx, long dialogId, String title) {
        if (title == null || title.trim().isEmpty()) return;
        prefs(ctx).edit().putString(KEY_AUTODOWNLOAD_TITLE_PREFIX + dialogId, title.trim()).apply();
    }
    public static String getAutoDownloadTitle(Context ctx, String dialogIdStr) {
        return prefs(ctx).getString(KEY_AUTODOWNLOAD_TITLE_PREFIX + dialogIdStr, null);
    }
    public static void removeAutoDownloadWhitelistId(Context ctx, String dialogIdStr) {
        Set<String> set = getAutoDownloadWhitelist(ctx);
        set.remove(dialogIdStr);
        prefs(ctx).edit()
            .putStringSet(KEY_AUTODOWNLOAD_WHITELIST, set)
            .remove(KEY_AUTODOWNLOAD_TITLE_PREFIX + dialogIdStr)
            .apply();
    }
    public static void clearAutoDownloadWhitelist(Context ctx) {
        Set<String> existing = getAutoDownloadWhitelist(ctx);
        android.content.SharedPreferences.Editor ed = prefs(ctx).edit().remove(KEY_AUTODOWNLOAD_WHITELIST);
        for (String id : existing) {
            ed.remove(KEY_AUTODOWNLOAD_TITLE_PREFIX + id);
        }
        ed.apply();
    }

    public static boolean isCyclicFoldersEnabled(Context ctx) {
        if (isHookBypassed()) return false;
        return prefs(ctx).getBoolean(KEY_CYCLIC_FOLDERS, false);
    }
    public static void setCyclicFoldersEnabled(Context ctx, boolean v) {
        prefs(ctx).edit().putBoolean(KEY_CYCLIC_FOLDERS, v).apply();
    }
    public static boolean isOneUiFolderChipEnabled(Context ctx) {
        if (isHookBypassed()) return false;
        return prefs(ctx).getBoolean(KEY_ONEUI_FOLDER_CHIP, true);
    }
    public static void setOneUiFolderChipEnabled(Context ctx, boolean v) {
        prefs(ctx).edit().putBoolean(KEY_ONEUI_FOLDER_CHIP, v).apply();
    }

    public static boolean isQuickSaveButtonEnabled(Context ctx) {
        if (isHookBypassed()) return false;
        return prefs(ctx).getBoolean(KEY_QUICK_SAVE_BUTTON, false);
    }
    public static void setQuickSaveButtonEnabled(Context ctx, boolean v) {
        prefs(ctx).edit().putBoolean(KEY_QUICK_SAVE_BUTTON, v).apply();
    }

    public static boolean isAllowScreenshotsEnabled(Context ctx) {
        if (isHookBypassed()) return false;
        return prefs(ctx).getBoolean(KEY_ALLOW_SCREENSHOTS, false);
    }
    public static void setAllowScreenshotsEnabled(Context ctx, boolean v) {
        prefs(ctx).edit().putBoolean(KEY_ALLOW_SCREENSHOTS, v).apply();
    }

    public static boolean isShowPeerId(Context ctx) {
        if (isHookBypassed()) return false;
        return prefs(ctx).getBoolean(KEY_SHOW_PEER_ID, false);
    }
    public static void setShowPeerId(Context ctx, boolean v) {
        prefs(ctx).edit().putBoolean(KEY_SHOW_PEER_ID, v).apply();
    }

    public static String getDefaultVideoQuality(Context ctx) {
        if (isHookBypassed()) return VIDEO_QUALITY_AUTO;
        String v = prefs(ctx).getString(KEY_DEFAULT_VIDEO_QUALITY, VIDEO_QUALITY_AUTO);
        return (v == null || v.isEmpty()) ? VIDEO_QUALITY_AUTO : v;
    }

    public static void setDefaultVideoQuality(Context ctx, String value) {
        if (value == null || value.isEmpty()) value = VIDEO_QUALITY_AUTO;
        prefs(ctx).edit().putString(KEY_DEFAULT_VIDEO_QUALITY, value).apply();
    }

    public static boolean isBypassRestrictions(Context ctx) {
        if (isHookBypassed()) return false;
        return prefs(ctx).getBoolean(KEY_BYPASS_RESTRICTIONS, false);
    }

    public static void setBypassRestrictions(Context ctx, boolean v) {
        prefs(ctx).edit().putBoolean(KEY_BYPASS_RESTRICTIONS, v).apply();
    }

    public static boolean isTranslateOwnMessages(Context ctx) {
        if (isHookBypassed()) return false;
        return prefs(ctx).getBoolean(KEY_TRANSLATE_OWN_MESSAGES, false);
    }

    public static void setTranslateOwnMessages(Context ctx, boolean v) {
        prefs(ctx).edit().putBoolean(KEY_TRANSLATE_OWN_MESSAGES, v).apply();
    }

    public static boolean isAntiDeleteMessages(Context ctx) {
        if (isHookBypassed()) return false;
        return prefs(ctx).getBoolean(KEY_ANTI_DELETE_MESSAGES, false);
    }

    public static void setAntiDeleteMessages(Context ctx, boolean v) {
        prefs(ctx).edit().putBoolean(KEY_ANTI_DELETE_MESSAGES, v).apply();
    }

    private static final Object DELETED_LOCK = new Object();
    private static java.util.LinkedHashSet<String> deletedCache;

    private static java.util.LinkedHashSet<String> ensureDeletedCache(Context ctx) {
        if (deletedCache != null) return deletedCache;
        java.util.LinkedHashSet<String> set = new java.util.LinkedHashSet<>();
        try {
            String raw = prefs(ctx).getString(KEY_DELETED_MESSAGES_STORE, "");
            if (raw != null && !raw.isEmpty()) {
                String[] parts = raw.split(";");
                for (String p : parts) {
                    if (p != null && !p.isEmpty()) set.add(p);
                }
            }
        } catch (Throwable ignored) {}
        deletedCache = set;
        return deletedCache;
    }

    public static void recordDeletedMessages(Context ctx, long channelKey, java.util.List<Integer> ids) {
        if (ids == null || ids.isEmpty()) return;
        synchronized (DELETED_LOCK) {
            java.util.LinkedHashSet<String> set = ensureDeletedCache(ctx);
            boolean changed = false;
            for (Integer id : ids) {
                if (id == null) continue;
                String key = channelKey + ":" + id;
                if (set.add(key)) changed = true;
            }
            if (!changed) return;
            while (set.size() > 2000) {
                java.util.Iterator<String> it = set.iterator();
                if (it.hasNext()) {
                    it.next();
                    it.remove();
                } else {
                    break;
                }
            }
            StringBuilder sb = new StringBuilder(set.size() * 14);
            for (String k : set) {
                if (sb.length() > 0) sb.append(';');
                sb.append(k);
            }
            prefs(ctx).edit().putString(KEY_DELETED_MESSAGES_STORE, sb.toString()).apply();
        }
    }

    public static boolean isMessageDeleted(Context ctx, long channelKey, int msgId) {
        synchronized (DELETED_LOCK) {
            return ensureDeletedCache(ctx).contains(channelKey + ":" + msgId);
        }
    }

    public static boolean isVerboseLogging(Context ctx) {
        return prefs(ctx).getBoolean(KEY_VERBOSE_LOGGING, true);
    }
    public static void setVerboseLogging(Context ctx, boolean v) {
        prefs(ctx).edit().putBoolean(KEY_VERBOSE_LOGGING, v).apply();
    }

    public static int getHighlightDays(Context ctx) {
        int val = prefs(ctx).getInt(KEY_HIGHLIGHT_DAYS, 7);
        return Math.max(1, Math.min(30, val));
    }
    public static void setHighlightDays(Context ctx, int days) {
        prefs(ctx).edit().putInt(KEY_HIGHLIGHT_DAYS, Math.max(1, Math.min(30, days))).apply();
    }

    public static boolean hasPendingCrashDialog(Context ctx) {
        return prefs(ctx).getBoolean(KEY_PENDING_CRASH_DIALOG, false);
    }
    public static void setPendingCrashDialog(Context ctx, boolean pending) {
        prefs(ctx).edit().putBoolean(KEY_PENDING_CRASH_DIALOG, pending).apply();
    }

    /** Strictly 2 teal-dot dismissal rules: highlight_days expiry OR "Mark all as viewed". */
    public static boolean isFeatureNew(Context ctx, String featureId) {
        SharedPreferences sp = prefs(ctx);
        long now = System.currentTimeMillis();
        long firstSeen = sp.getLong(KEY_FIRST_SEEN_PREFIX + featureId, 0L);
        if (firstSeen == 0L) {
            sp.edit().putLong(KEY_FIRST_SEEN_PREFIX + featureId, now).apply();
            firstSeen = now;
        }
        long allViewedAt = sp.getLong(KEY_ALL_VIEWED_AT, 0L);
        if (allViewedAt >= firstSeen) {
            return false;
        }
        long ttlMs = (long) getHighlightDays(ctx) * 24L * 60L * 60L * 1000L;
        return (now - firstSeen) < ttlMs;
    }

    public static boolean hasAnyNewFeatures(Context ctx) {
        for (String feat : ALL_FEATURES) {
            if (isFeatureNew(ctx, feat)) return true;
        }
        return false;
    }

    public static void markAllFeaturesViewed(Context ctx) {
        prefs(ctx).edit().putLong(KEY_ALL_VIEWED_AT, System.currentTimeMillis()).apply();
    }

    public static String getBuildVersion(Context ctx) {
        if (cachedVersion != null) return cachedVersion;
        Context c = ctx != null ? ctx.getApplicationContext() : appContext;
        if (c != null) {
            try (InputStream is = c.getAssets().open("vortexgram_build_meta.properties");
                 BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) {
                    if (line.startsWith("version=")) {
                        cachedVersion = line.substring("version=".length()).trim();
                        return cachedVersion;
                    }
                }
            } catch (Throwable ignored) {}
        }
        cachedVersion = "0.1.0-test26";
        return cachedVersion;
    }

    public static boolean isTestBuild(Context ctx) {
        return getBuildVersion(ctx).contains("-test");
    }

    public static boolean isConfirmSendSticker(Context ctx) {
        if (isHookBypassed()) return false;
        SharedPreferences p = prefs(ctx);
        return p != null && p.getBoolean(KEY_CONFIRM_SEND_STICKER, false);
    }

    public static void setConfirmSendSticker(Context ctx, boolean enabled) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putBoolean(KEY_CONFIRM_SEND_STICKER, enabled).apply();
    }

    public static boolean isConfirmSendGif(Context ctx) {
        if (isHookBypassed()) return false;
        SharedPreferences p = prefs(ctx);
        return p != null && p.getBoolean(KEY_CONFIRM_SEND_GIF, false);
    }

    public static void setConfirmSendGif(Context ctx, boolean enabled) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putBoolean(KEY_CONFIRM_SEND_GIF, enabled).apply();
    }

    public static boolean isConfirmSendVoice(Context ctx) {
        if (isHookBypassed()) return false;
        SharedPreferences p = prefs(ctx);
        return p != null && p.getBoolean(KEY_CONFIRM_SEND_VOICE, false);
    }

    public static void setConfirmSendVoice(Context ctx, boolean enabled) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putBoolean(KEY_CONFIRM_SEND_VOICE, enabled).apply();
    }

    public static boolean isConfirmSendVideoNote(Context ctx) {
        if (isHookBypassed()) return false;
        SharedPreferences p = prefs(ctx);
        return p != null && p.getBoolean(KEY_CONFIRM_SEND_VIDEO_NOTE, false);
    }

    public static void setConfirmSendVideoNote(Context ctx, boolean enabled) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putBoolean(KEY_CONFIRM_SEND_VIDEO_NOTE, enabled).apply();
    }

    public static boolean isAnySendConfirmEnabled(Context ctx) {
        if (isHookBypassed()) return false;
        SharedPreferences p = prefs(ctx);
        if (p == null) return false;
        return p.getBoolean(KEY_CONFIRM_SEND_STICKER, false)
            || p.getBoolean(KEY_CONFIRM_SEND_GIF, false)
            || p.getBoolean(KEY_CONFIRM_SEND_VOICE, false)
            || p.getBoolean(KEY_CONFIRM_SEND_VIDEO_NOTE, false)
            || p.getBoolean(KEY_CONFIRM_SEND_PHOTO, false);
    }

    public static int getSendConfirmEnabledCount(Context ctx) {
        SharedPreferences p = prefs(ctx);
        if (p == null) return 0;
        int count = 0;
        if (p.getBoolean(KEY_CONFIRM_SEND_STICKER, false)) count++;
        if (p.getBoolean(KEY_CONFIRM_SEND_GIF, false)) count++;
        if (p.getBoolean(KEY_CONFIRM_SEND_VOICE, false)) count++;
        if (p.getBoolean(KEY_CONFIRM_SEND_VIDEO_NOTE, false)) count++;
        if (p.getBoolean(KEY_CONFIRM_SEND_PHOTO, false)) count++;
        return count;
    }

    public static boolean isConfirmSendPhoto(Context ctx) {
        if (isHookBypassed()) return false;
        SharedPreferences p = prefs(ctx);
        return p != null && p.getBoolean(KEY_CONFIRM_SEND_PHOTO, false);
    }

    public static void setConfirmSendPhoto(Context ctx, boolean enabled) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putBoolean(KEY_CONFIRM_SEND_PHOTO, enabled).apply();
    }

    public static boolean isQuickShareButtonEnabled(Context ctx) {
        if (isHookBypassed()) return false;
        return isQuickSaveButtonEnabled(ctx);
    }

    public static void setQuickShareButtonEnabled(Context ctx, boolean enabled) {
        setQuickSaveButtonEnabled(ctx, enabled);
    }

    public static int getSmartBtnIcon(Context ctx) {
        SharedPreferences p = prefs(ctx);
        int v = p != null ? p.getInt(KEY_SMART_BTN_ICON, SMART_ICON_SOLID_CUTOUT) : SMART_ICON_SOLID_CUTOUT;
        return (v == SMART_ICON_OUTLINE_ARROW) ? SMART_ICON_OUTLINE_ARROW : SMART_ICON_SOLID_CUTOUT;
    }

    public static void setSmartBtnIcon(Context ctx, int icon) {
        SharedPreferences p = prefs(ctx);
        int clamped = (icon == SMART_ICON_OUTLINE_ARROW) ? SMART_ICON_OUTLINE_ARROW : SMART_ICON_SOLID_CUTOUT;
        if (p != null) p.edit().putInt(KEY_SMART_BTN_ICON, clamped).apply();
    }

    public static int getSmartBtnSurface(Context ctx) {
        SharedPreferences p = prefs(ctx);
        int v = p != null ? p.getInt(KEY_SMART_BTN_SURFACE, SMART_SURFACE_LIQUID_GLASS) : SMART_SURFACE_LIQUID_GLASS;
        return (v == SMART_SURFACE_MONET_GLASS) ? SMART_SURFACE_MONET_GLASS : SMART_SURFACE_LIQUID_GLASS;
    }

    public static void setSmartBtnSurface(Context ctx, int surface) {
        SharedPreferences p = prefs(ctx);
        int clamped = (surface == SMART_SURFACE_MONET_GLASS) ? SMART_SURFACE_MONET_GLASS : SMART_SURFACE_LIQUID_GLASS;
        if (p != null) p.edit().putInt(KEY_SMART_BTN_SURFACE, clamped).apply();
    }


    public static boolean isExtendedShareMenuEnabled(Context ctx) {
        if (isHookBypassed()) return false;
        SharedPreferences p = prefs(ctx);
        return p != null && p.getBoolean(KEY_EXTENDED_SHARE_MENU, false);
    }

    public static void setExtendedShareMenuEnabled(Context ctx, boolean enabled) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putBoolean(KEY_EXTENDED_SHARE_MENU, enabled).apply();
    }

    public static boolean isShareAsList(Context ctx) {
        if (isHookBypassed()) return false;
        SharedPreferences p = prefs(ctx);
        return p != null && p.getBoolean(KEY_SHARE_AS_LIST, false);
    }

    public static void setShareAsList(Context ctx, boolean asList) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putBoolean(KEY_SHARE_AS_LIST, asList).apply();
    }

    public static boolean isCollapseLongPostsEnabled(Context ctx) {
        if (isHookBypassed()) return false;
        SharedPreferences p = prefs(ctx);
        return p != null && p.getBoolean(KEY_COLLAPSE_LONG_POSTS, false);
    }

    public static void setCollapseLongPostsEnabled(Context ctx, boolean enabled) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putBoolean(KEY_COLLAPSE_LONG_POSTS, enabled).apply();
    }

    public static int getCollapseLongPostsLines(Context ctx) {
        SharedPreferences p = prefs(ctx);
        int v = p != null ? p.getInt(KEY_COLLAPSE_LONG_POSTS_LINES, 12) : 12;
        if (v < 5) return 5;
        if (v > 30) return 30;
        return v;
    }

    public static void setCollapseLongPostsLines(Context ctx, int lines) {
        int clamped = Math.max(5, Math.min(30, lines));
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putInt(KEY_COLLAPSE_LONG_POSTS_LINES, clamped).apply();
    }

    public static int getStickerSize(Context ctx) {
        if (isHookBypassed()) {
            VortexGramHooks.setCachedStickerSize(100);
            return 100;
        }
        SharedPreferences p = prefs(ctx);
        int raw = p != null ? p.getInt(KEY_STICKER_SIZE, 100) : 100;
        int clamped = Math.max(50, Math.min(150, Math.round(raw / 5.0f) * 5));
        VortexGramHooks.setCachedStickerSize(clamped);
        return clamped;
    }

    public static void setStickerSize(Context ctx, int percent) {
        int clamped = Math.max(50, Math.min(150, Math.round(percent / 5.0f) * 5));
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putInt(KEY_STICKER_SIZE, clamped).apply();
        VortexGramHooks.setCachedStickerSize(clamped);
    }

    public static boolean isHideTimeOnStickersEnabled(Context ctx) {
        if (isHookBypassed()) return false;
        SharedPreferences p = prefs(ctx);
        boolean v = p != null && p.getBoolean(KEY_HIDE_TIME_ON_STICKERS, false);
        VortexGramHooks.setCachedHideTimeOnStickers(v);
        return v;
    }

    public static void setHideTimeOnStickersEnabled(Context ctx, boolean enabled) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putBoolean(KEY_HIDE_TIME_ON_STICKERS, enabled).apply();
        VortexGramHooks.setCachedHideTimeOnStickers(enabled);
    }

    public static boolean isMsgMenuCopyPartEnabled(Context ctx) {
        if (isHookBypassed()) return false;
        SharedPreferences p = prefs(ctx);
        return p != null && p.getBoolean(KEY_MSG_MENU_COPY_PART, false);
    }

    public static void setMsgMenuCopyPartEnabled(Context ctx, boolean enabled) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putBoolean(KEY_MSG_MENU_COPY_PART, enabled).apply();
    }

    public static boolean isMsgMenuCopyPhotoEnabled(Context ctx) {
        if (isHookBypassed()) return false;
        SharedPreferences p = prefs(ctx);
        return p != null && p.getBoolean(KEY_MSG_MENU_COPY_PHOTO, false);
    }

    public static void setMsgMenuCopyPhotoEnabled(Context ctx, boolean enabled) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putBoolean(KEY_MSG_MENU_COPY_PHOTO, enabled).apply();
    }

    public static boolean isMsgMenuDetailsEnabled(Context ctx) {
        if (isHookBypassed()) return false;
        SharedPreferences p = prefs(ctx);
        return p != null && p.getBoolean(KEY_MSG_MENU_DETAILS, false);
    }

    public static void setMsgMenuDetailsEnabled(Context ctx, boolean enabled) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putBoolean(KEY_MSG_MENU_DETAILS, enabled).apply();
    }

    public static boolean isMsgMenuDetailsJsonEnabled(Context ctx) {
        if (isHookBypassed()) return false;
        SharedPreferences p = prefs(ctx);
        return p != null && p.getBoolean(KEY_MSG_MENU_DETAILS_JSON, false);
    }

    public static void setMsgMenuDetailsJsonEnabled(Context ctx, boolean enabled) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putBoolean(KEY_MSG_MENU_DETAILS_JSON, enabled).apply();
    }

    public static boolean isMsgMenuRepeatEnabled(Context ctx) {
        if (isHookBypassed()) return false;
        SharedPreferences p = prefs(ctx);
        return p != null && p.getBoolean(KEY_MSG_MENU_REPEAT, false);
    }

    public static void setMsgMenuRepeatEnabled(Context ctx, boolean enabled) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putBoolean(KEY_MSG_MENU_REPEAT, enabled).apply();
    }

    public static boolean isMsgMenuRepeatNoQuoteEnabled(Context ctx) {
        if (isHookBypassed()) return false;
        SharedPreferences p = prefs(ctx);
        return p == null || p.getBoolean(KEY_MSG_MENU_REPEAT_NO_QUOTE, true);
    }

    public static void setMsgMenuRepeatNoQuoteEnabled(Context ctx, boolean enabled) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putBoolean(KEY_MSG_MENU_REPEAT_NO_QUOTE, enabled).apply();
    }

    public static boolean isMsgMenuReplyPmEnabled(Context ctx) {
        if (isHookBypassed()) return false;
        SharedPreferences p = prefs(ctx);
        return p != null && p.getBoolean(KEY_MSG_MENU_REPLY_PM, false);
    }

    public static void setMsgMenuReplyPmEnabled(Context ctx, boolean enabled) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putBoolean(KEY_MSG_MENU_REPLY_PM, enabled).apply();
    }

    public static boolean isMsgMenuBookmarksEnabled(Context ctx) {
        if (isHookBypassed()) return false;
        SharedPreferences p = prefs(ctx);
        return p != null && p.getBoolean(KEY_MSG_MENU_BOOKMARKS, false);
    }

    public static void setMsgMenuBookmarksEnabled(Context ctx, boolean enabled) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putBoolean(KEY_MSG_MENU_BOOKMARKS, enabled).apply();
    }

    public static boolean isMsgMenuHideForMeEnabled(Context ctx) {
        if (isHookBypassed()) return false;
        SharedPreferences p = prefs(ctx);
        return p != null && p.getBoolean(KEY_MSG_MENU_HIDE_FOR_ME, false);
    }

    public static void setMsgMenuHideForMeEnabled(Context ctx, boolean enabled) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putBoolean(KEY_MSG_MENU_HIDE_FOR_ME, enabled).apply();
    }

    public static int getMsgMenuEnabledCount(Context ctx) {
        int c = 0;
        if (isMsgMenuCopyPartEnabled(ctx)) c++;
        if (isMsgMenuCopyPhotoEnabled(ctx)) c++;
        if (isMsgMenuDetailsEnabled(ctx)) c++;
        if (isMsgMenuRepeatEnabled(ctx)) c++;
        if (isMsgMenuReplyPmEnabled(ctx)) c++;
        if (isMsgMenuBookmarksEnabled(ctx)) c++;
        if (isMsgMenuHideForMeEnabled(ctx)) c++;
        return c;
    }

    public static Map<String, ?> getAllPrefsMap(Context ctx) {
        SharedPreferences p = prefs(ctx);
        if (p == null) return Collections.emptyMap();
        return p.getAll();
    }

    @SuppressWarnings("unchecked")
    public static void applyBackupMap(Context ctx, Map<String, Object> entries) {
        SharedPreferences p = prefs(ctx);
        if (p == null || entries == null) return;
        SharedPreferences.Editor ed = p.edit();
        Map<String, ?> existing = p.getAll();
        for (String oldKey : existing.keySet()) {
            if (oldKey != null && !VortexGramBackup.isTransientPrefKey(oldKey)) {
                ed.remove(oldKey);
            }
        }
        for (Map.Entry<String, Object> e : entries.entrySet()) {
            String key = e.getKey();
            Object val = e.getValue();
            if (key == null || val == null || VortexGramBackup.isTransientPrefKey(key)) continue;
            if (val instanceof Boolean) {
                ed.putBoolean(key, ((Boolean) val).booleanValue());
            } else if (val instanceof Integer) {
                ed.putInt(key, ((Integer) val).intValue());
            } else if (val instanceof Long) {
                ed.putLong(key, ((Long) val).longValue());
            } else if (val instanceof Float) {
                ed.putFloat(key, ((Float) val).floatValue());
            } else if (val instanceof String) {
                ed.putString(key, (String) val);
            } else if (val instanceof Set<?>) {
                ed.putStringSet(key, (Set<String>) val);
            }
        }
        ed.commit();
        syncVolatileCaches(ctx);
    }

    public static void syncVolatileCaches(Context ctx) {
        VortexGramHooks.setCachedDisablePullToArchive(isDisablePullToArchive(ctx));
        VortexGramHooks.setCachedStickerSize(getStickerSize(ctx));
        VortexGramHooks.setCachedHideTimeOnStickers(isHideTimeOnStickersEnabled(ctx));
        VortexGramInputTools.setCachedNormalPaste(isNormalPaste(ctx));
        VortexGramInputTools.setCachedOpenLinksNoConfirm(isOpenLinksNoConfirm(ctx));
        VortexGramInputTools.setCachedHideCameraTile(isHideCameraTile(ctx));
        VortexGramInputTools.setCachedBackAfterPinnedJump(isBackAfterPinnedJump(ctx));
    }

    public static boolean isNormalPaste(Context ctx) {
        if (isHookBypassed()) return false;
        SharedPreferences p = prefs(ctx);
        return p != null && p.getBoolean(KEY_NORMAL_PASTE, false);
    }

    public static void setNormalPaste(Context ctx, boolean enabled) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putBoolean(KEY_NORMAL_PASTE, enabled).apply();
        VortexGramInputTools.setCachedNormalPaste(enabled);
    }

    public static boolean isOpenLinksNoConfirm(Context ctx) {
        if (isHookBypassed()) return false;
        SharedPreferences p = prefs(ctx);
        return p != null && p.getBoolean(KEY_OPEN_LINKS_NO_CONFIRM, false);
    }

    public static void setOpenLinksNoConfirm(Context ctx, boolean enabled) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putBoolean(KEY_OPEN_LINKS_NO_CONFIRM, enabled).apply();
        VortexGramInputTools.setCachedOpenLinksNoConfirm(enabled);
    }

    public static boolean isHideCameraTile(Context ctx) {
        if (isHookBypassed()) return false;
        SharedPreferences p = prefs(ctx);
        return p != null && p.getBoolean(KEY_HIDE_CAMERA_TILE, false);
    }

    public static void setHideCameraTile(Context ctx, boolean enabled) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putBoolean(KEY_HIDE_CAMERA_TILE, enabled).apply();
        VortexGramInputTools.setCachedHideCameraTile(enabled);
    }

    public static boolean isShowDcInProfile(Context ctx) {
        if (isHookBypassed()) return false;
        SharedPreferences p = prefs(ctx);
        return p != null && p.getBoolean(KEY_SHOW_DC_IN_PROFILE, false);
    }

    public static void setShowDcInProfile(Context ctx, boolean enabled) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putBoolean(KEY_SHOW_DC_IN_PROFILE, enabled).apply();
    }

    public static boolean isBackAfterPinnedJump(Context ctx) {
        if (isHookBypassed()) return false;
        SharedPreferences p = prefs(ctx);
        return p != null && p.getBoolean(KEY_BACK_AFTER_PINNED_JUMP, false);
    }

    public static void setBackAfterPinnedJump(Context ctx, boolean enabled) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putBoolean(KEY_BACK_AFTER_PINNED_JUMP, enabled).apply();
        VortexGramInputTools.setCachedBackAfterPinnedJump(enabled);
    }

    public static boolean isFloatingDateFull(Context ctx) {
        if (isHookBypassed()) return false;
        SharedPreferences p = prefs(ctx);
        return p != null && p.getBoolean(KEY_FLOATING_DATE_FULL, false);
    }

    public static void setFloatingDateFull(Context ctx, boolean enabled) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putBoolean(KEY_FLOATING_DATE_FULL, enabled).apply();
        VortexGramInputTools.setCachedFloatingDateFull(enabled);
    }

    public static boolean isPinnedMenuEnabled(Context ctx) {
        if (isHookBypassed()) return false;
        SharedPreferences p = prefs(ctx);
        return p != null && p.getBoolean(KEY_PINNED_MENU_ENABLED, false);
    }

    public static void setPinnedMenuEnabled(Context ctx, boolean enabled) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putBoolean(KEY_PINNED_MENU_ENABLED, enabled).apply();
    }

    private static boolean containsDialogId(String raw, long dialogId) {
        if (raw == null || raw.isEmpty() || dialogId == 0L) return false;
        String target = Long.toString(dialogId);
        for (String e : raw.split(";")) {
            if (target.equals(e)) return true;
        }
        return false;
    }

    private static void updateDialogIdList(Context ctx, String key, long dialogId, boolean present) {
        if (dialogId == 0L) return;
        SharedPreferences p = prefs(ctx);
        if (p == null) return;
        String raw = p.getString(key, "");
        String target = Long.toString(dialogId);
        StringBuilder sb = new StringBuilder();
        if (raw != null && !raw.isEmpty()) {
            for (String e : raw.split(";")) {
                if (e.isEmpty() || target.equals(e)) continue;
                if (sb.length() > 0) sb.append(';');
                sb.append(e);
            }
        }
        if (present) {
            if (sb.length() > 0) sb.append(';');
            sb.append(target);
        }
        p.edit().putString(key, sb.toString()).apply();
    }

    public static boolean isPinnedManualHidden(Context ctx, long dialogId) {
        SharedPreferences p = prefs(ctx);
        return p != null && containsDialogId(p.getString(KEY_PINNED_MANUAL_HIDE, ""), dialogId);
    }

    public static void setPinnedManualHidden(Context ctx, long dialogId, boolean hidden) {
        updateDialogIdList(ctx, KEY_PINNED_MANUAL_HIDE, dialogId, hidden);
    }

    public static boolean isPinnedGlobalShown(Context ctx, long dialogId) {
        SharedPreferences p = prefs(ctx);
        return p != null && containsDialogId(p.getString(KEY_PINNED_GLOBAL_SHOW, ""), dialogId);
    }

    public static void setPinnedGlobalShown(Context ctx, long dialogId, boolean shown) {
        updateDialogIdList(ctx, KEY_PINNED_GLOBAL_SHOW, dialogId, shown);
    }

    public static boolean isKeepVideosMuted(Context ctx) {
        if (isHookBypassed()) return false;
        SharedPreferences p = prefs(ctx);
        return p != null && p.getBoolean(KEY_KEEP_VIDEOS_MUTED, false);
    }

    public static void setKeepVideosMuted(Context ctx, boolean enabled) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putBoolean(KEY_KEEP_VIDEOS_MUTED, enabled).apply();
    }

    public static boolean isAutoPauseVideoBg(Context ctx) {
        if (isHookBypassed()) return false;
        SharedPreferences p = prefs(ctx);
        return p != null && p.getBoolean(KEY_AUTOPAUSE_VIDEO_BG, false);
    }

    public static void setAutoPauseVideoBg(Context ctx, boolean enabled) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putBoolean(KEY_AUTOPAUSE_VIDEO_BG, enabled).apply();
    }

    public static boolean isAutoPauseVideoLock(Context ctx) {
        if (isHookBypassed()) return false;
        SharedPreferences p = prefs(ctx);
        return p != null && p.getBoolean(KEY_AUTOPAUSE_VIDEO_LOCK, false);
    }

    public static void setAutoPauseVideoLock(Context ctx, boolean enabled) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putBoolean(KEY_AUTOPAUSE_VIDEO_LOCK, enabled).apply();
    }

    public static boolean isAutoPauseRoundBg(Context ctx) {
        if (isHookBypassed()) return false;
        SharedPreferences p = prefs(ctx);
        return p != null && p.getBoolean(KEY_AUTOPAUSE_ROUND_BG, false);
    }

    public static void setAutoPauseRoundBg(Context ctx, boolean enabled) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putBoolean(KEY_AUTOPAUSE_ROUND_BG, enabled).apply();
    }

    public static boolean isAutoPauseRoundLock(Context ctx) {
        if (isHookBypassed()) return false;
        SharedPreferences p = prefs(ctx);
        return p != null && p.getBoolean(KEY_AUTOPAUSE_ROUND_LOCK, false);
    }

    public static void setAutoPauseRoundLock(Context ctx, boolean enabled) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putBoolean(KEY_AUTOPAUSE_ROUND_LOCK, enabled).apply();
    }

    public static boolean isAutoPauseVoiceBg(Context ctx) {
        if (isHookBypassed()) return false;
        SharedPreferences p = prefs(ctx);
        return p != null && p.getBoolean(KEY_AUTOPAUSE_VOICE_BG, false);
    }

    public static void setAutoPauseVoiceBg(Context ctx, boolean enabled) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putBoolean(KEY_AUTOPAUSE_VOICE_BG, enabled).apply();
    }

    public static boolean isAutoPauseVoiceLock(Context ctx) {
        if (isHookBypassed()) return false;
        SharedPreferences p = prefs(ctx);
        return p != null && p.getBoolean(KEY_AUTOPAUSE_VOICE_LOCK, false);
    }

    public static void setAutoPauseVoiceLock(Context ctx, boolean enabled) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putBoolean(KEY_AUTOPAUSE_VOICE_LOCK, enabled).apply();
    }

    public static boolean isEnhancedMediaSendMenu(Context ctx) {
        if (isHookBypassed()) return false;
        SharedPreferences p = prefs(ctx);
        return p != null && p.getBoolean(KEY_ENHANCED_MEDIA_SEND_MENU, false);
    }

    public static void setEnhancedMediaSendMenu(Context ctx, boolean enabled) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putBoolean(KEY_ENHANCED_MEDIA_SEND_MENU, enabled).apply();
    }

    public static boolean isClearChatCache(Context ctx) {
        if (isHookBypassed()) return false;
        SharedPreferences p = prefs(ctx);
        return p != null && p.getBoolean(KEY_CLEAR_CHAT_CACHE, false);
    }

    public static void setClearChatCache(Context ctx, boolean enabled) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putBoolean(KEY_CLEAR_CHAT_CACHE, enabled).apply();
    }

    public static boolean isPauseVideoPrefetch(Context ctx) {
        if (isHookBypassed()) return false;
        SharedPreferences p = prefs(ctx);
        return p != null && p.getBoolean(KEY_PAUSE_VIDEO_PREFETCH, false);
    }

    public static void setPauseVideoPrefetch(Context ctx, boolean enabled) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putBoolean(KEY_PAUSE_VIDEO_PREFETCH, enabled).apply();
    }

    public static boolean isVideoPlayerHud(Context ctx) {
        if (isHookBypassed()) return false;
        SharedPreferences p = prefs(ctx);
        return p != null && p.getBoolean(KEY_VIDEO_PLAYER_HUD, false);
    }

    public static void setVideoPlayerHud(Context ctx, boolean enabled) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putBoolean(KEY_VIDEO_PLAYER_HUD, enabled).apply();
    }

    public static int getDoubleTapSeekSec(Context ctx) {
        if (isHookBypassed()) return 10;
        SharedPreferences p = prefs(ctx);
        int sec = p != null ? p.getInt(KEY_DOUBLE_TAP_SEEK_SEC, 10) : 10;
        if (sec != 5 && sec != 10 && sec != 15 && sec != 30) return 10;
        return sec;
    }

    public static void setDoubleTapSeekSec(Context ctx, int sec) {
        if (sec != 5 && sec != 10 && sec != 15 && sec != 30) sec = 10;
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putInt(KEY_DOUBLE_TAP_SEEK_SEC, sec).apply();
    }

    public static boolean isDisableProximitySensor(Context ctx) {
        if (isHookBypassed()) return false;
        SharedPreferences p = prefs(ctx);
        return p != null && p.getBoolean(KEY_DISABLE_PROXIMITY_SENSOR, false);
    }

    public static void setDisableProximitySensor(Context ctx, boolean enabled) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putBoolean(KEY_DISABLE_PROXIMITY_SENSOR, enabled).apply();
    }

    public static String getAppIcon(Context ctx) {
        SharedPreferences p = prefs(ctx);
        String v = p != null ? p.getString(KEY_APP_ICON, "default") : "default";
        return (v != null && !v.isEmpty()) ? v : "default";
    }

    public static void setAppIcon(Context ctx, String key) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putString(KEY_APP_ICON, key != null ? key : "default").commit();
    }

    public static String getNotifIcon(Context ctx) {
        SharedPreferences p = prefs(ctx);
        String v = p != null ? p.getString(KEY_NOTIF_ICON, "default") : "default";
        return (v != null && !v.isEmpty()) ? v : "default";
    }

    public static void setNotifIcon(Context ctx, String key) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putString(KEY_NOTIF_ICON, key != null ? key : "default").apply();
    }

    public static boolean isAudioSleepTimer(Context ctx) {
        if (isHookBypassed()) return false;
        SharedPreferences p = prefs(ctx);
        return p == null || p.getBoolean(KEY_AUDIO_SLEEP_TIMER, true);
    }

    public static void setAudioSleepTimer(Context ctx, boolean enabled) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putBoolean(KEY_AUDIO_SLEEP_TIMER, enabled).apply();
    }

    public static boolean isAudioLyrics(Context ctx) {
        if (isHookBypassed()) return false;
        SharedPreferences p = prefs(ctx);
        return p == null || p.getBoolean(KEY_AUDIO_LYRICS, true);
    }

    public static void setAudioLyrics(Context ctx, boolean enabled) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putBoolean(KEY_AUDIO_LYRICS, enabled).apply();
    }

    public static boolean isVortexAudioPlayer(Context ctx) {
        if (isHookBypassed()) return false;
        SharedPreferences p = prefs(ctx);
        return p != null && p.getBoolean(KEY_VORTEX_AUDIO_PLAYER, false);
    }

    public static void setVortexAudioPlayer(Context ctx, boolean enabled) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putBoolean(KEY_VORTEX_AUDIO_PLAYER, enabled).apply();
    }

    public static boolean isAudioWaveReactive(Context ctx) {
        if (isHookBypassed()) return false;
        SharedPreferences p = prefs(ctx);
        return p != null && p.getBoolean(KEY_AUDIO_WAVE_REACTIVE, false);
    }

    public static void setAudioWaveReactive(Context ctx, boolean enabled) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putBoolean(KEY_AUDIO_WAVE_REACTIVE, enabled).apply();
    }

    public static boolean isLockscreenPlayerEnabled(Context ctx) {
        if (isHookBypassed()) return false;
        SharedPreferences p = prefs(ctx);
        return p != null && p.getBoolean(KEY_LOCKSCREEN_PLAYER, false);
    }

    public static void setLockscreenPlayerEnabled(Context ctx, boolean enabled) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putBoolean(KEY_LOCKSCREEN_PLAYER, enabled).apply();
    }

    public static boolean isPlayerCoverFullBleed(Context ctx) {
        if (isHookBypassed()) return false;
        SharedPreferences p = prefs(ctx);
        return p != null && p.getBoolean(KEY_PLAYER_COVER_FULLBLEED, false);
    }

    public static void setPlayerCoverFullBleed(Context ctx, boolean enabled) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putBoolean(KEY_PLAYER_COVER_FULLBLEED, enabled).apply();
    }

    // --- Stage 5.1: Chat List & Folders Pro ---

    public static boolean isHeaderDownloadsButtonEnabled(Context ctx) {
        if (isHookBypassed()) return false;
        SharedPreferences p = prefs(ctx);
        return p != null && p.getBoolean(KEY_HEADER_DOWNLOADS_BTN, false);
    }

    public static void setHeaderDownloadsButtonEnabled(Context ctx, boolean enabled) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putBoolean(KEY_HEADER_DOWNLOADS_BTN, enabled).apply();
    }

    public static boolean isHeaderProxyButtonEnabled(Context ctx) {
        if (isHookBypassed()) return false;
        SharedPreferences p = prefs(ctx);
        return p != null && p.getBoolean(KEY_HEADER_PROXY_BTN, false);
    }

    public static void setHeaderProxyButtonEnabled(Context ctx, boolean enabled) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putBoolean(KEY_HEADER_PROXY_BTN, enabled).apply();
    }

    public static int getBottomBarMode(Context ctx) {
        if (isHookBypassed()) return VortexGramChatList.BOTTOM_BAR_STANDARD;
        SharedPreferences p = prefs(ctx);
        int v = (p != null) ? p.getInt(KEY_BOTTOM_BAR_MODE, VortexGramChatList.BOTTOM_BAR_STANDARD) : VortexGramChatList.BOTTOM_BAR_STANDARD;
        return Math.max(0, Math.min(3, v));
    }

    public static void setBottomBarMode(Context ctx, int mode) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putInt(KEY_BOTTOM_BAR_MODE, Math.max(0, Math.min(3, mode))).apply();
    }

    public static int getBottomBarTabsMask(Context ctx) {
        if (isHookBypassed()) return VortexGramChatList.TAB_MASK_STOCK;
        SharedPreferences p = prefs(ctx);
        return (p != null) ? p.getInt(KEY_BOTTOM_BAR_TABS_MASK, VortexGramChatList.TAB_MASK_STOCK) : VortexGramChatList.TAB_MASK_STOCK;
    }

    public static void setBottomBarTabsMask(Context ctx, int mask) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putInt(KEY_BOTTOM_BAR_TABS_MASK, mask).apply();
    }

    public static String getBottomBarTabsOrder(Context ctx) {
        if (isHookBypassed()) return "";
        SharedPreferences p = prefs(ctx);
        String v = (p != null) ? p.getString(KEY_BOTTOM_BAR_TABS_ORDER, "") : "";
        return v != null ? v.trim() : "";
    }

    public static void setBottomBarTabsOrder(Context ctx, String order) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putString(KEY_BOTTOM_BAR_TABS_ORDER, order != null ? order.trim() : "").apply();
    }

    public static boolean isBottomBarLongTapEnabled(Context ctx) {
        if (isHookBypassed()) return false;
        SharedPreferences p = prefs(ctx);
        return p != null && p.getBoolean(KEY_BOTTOM_BAR_LONG_TAP, false);
    }

    public static void setBottomBarLongTapEnabled(Context ctx, boolean enabled) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putBoolean(KEY_BOTTOM_BAR_LONG_TAP, enabled).apply();
    }

    public static boolean isHideChatFabEnabled(Context ctx) {
        if (isHookBypassed()) return false;
        SharedPreferences p = prefs(ctx);
        return p != null && p.getBoolean(KEY_HIDE_CHAT_FAB, false);
    }

    public static void setHideChatFabEnabled(Context ctx, boolean enabled) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putBoolean(KEY_HIDE_CHAT_FAB, enabled).apply();
    }

    public static boolean isHideStoriesFabEnabled(Context ctx) {
        if (isHookBypassed()) return false;
        SharedPreferences p = prefs(ctx);
        return p != null && p.getBoolean(KEY_HIDE_STORIES_FAB, false);
    }

    public static void setHideStoriesFabEnabled(Context ctx, boolean enabled) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putBoolean(KEY_HIDE_STORIES_FAB, enabled).apply();
    }

    public static int getFolderTabStyle(Context ctx) {
        if (isHookBypassed()) return VortexGramChatList.FOLDER_STYLE_ICONS_TEXT;
        SharedPreferences p = prefs(ctx);
        int v = (p != null) ? p.getInt(KEY_FOLDER_TAB_STYLE, VortexGramChatList.FOLDER_STYLE_ICONS_TEXT) : VortexGramChatList.FOLDER_STYLE_ICONS_TEXT;
        return Math.max(0, Math.min(2, v));
    }

    public static void setFolderTabStyle(Context ctx, int style) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putInt(KEY_FOLDER_TAB_STYLE, Math.max(0, Math.min(2, style))).apply();
    }

    public static int getStartFolderId(Context ctx) {
        if (isHookBypassed()) return -1;
        SharedPreferences p = prefs(ctx);
        return (p != null) ? p.getInt(KEY_START_FOLDER_ID, -1) : -1;
    }

    public static void setStartFolderId(Context ctx, int folderId) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putInt(KEY_START_FOLDER_ID, folderId).apply();
    }

    public static boolean isHideAllChatsEnabled(Context ctx) {
        if (isHookBypassed()) return false;
        SharedPreferences p = prefs(ctx);
        return p != null && p.getBoolean(KEY_HIDE_ALL_CHATS, false);
    }

    public static void setHideAllChatsEnabled(Context ctx, boolean enabled) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putBoolean(KEY_HIDE_ALL_CHATS, enabled).apply();
    }

    public static boolean isArchiveAsTabEnabled(Context ctx) {
        if (isHookBypassed()) return false;
        SharedPreferences p = prefs(ctx);
        return p != null && p.getBoolean(KEY_ARCHIVE_AS_TAB, false);
    }

    public static void setArchiveAsTabEnabled(Context ctx, boolean enabled) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putBoolean(KEY_ARCHIVE_AS_TAB, enabled).apply();
    }

    public static int getFolderUnreadMode(Context ctx) {
        if (isHookBypassed()) return VortexGramChatList.FOLDER_UNREAD_STANDARD;
        SharedPreferences p = prefs(ctx);
        int v = (p != null) ? p.getInt(KEY_FOLDER_UNREAD_MODE, VortexGramChatList.FOLDER_UNREAD_STANDARD) : VortexGramChatList.FOLDER_UNREAD_STANDARD;
        return Math.max(0, Math.min(2, v));
    }

    public static void setFolderUnreadMode(Context ctx, int mode) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putInt(KEY_FOLDER_UNREAD_MODE, Math.max(0, Math.min(2, mode))).apply();
    }

    public static boolean isFoldersAtBottomEnabled(Context ctx) {
        if (isHookBypassed()) return false;
        SharedPreferences p = prefs(ctx);
        return p != null && p.getBoolean(KEY_FOLDERS_AT_BOTTOM, false);
    }

    public static void setFoldersAtBottomEnabled(Context ctx, boolean enabled) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putBoolean(KEY_FOLDERS_AT_BOTTOM, enabled).apply();
    }

    public static int getUnreadChatsFirstMode(Context ctx) {
        if (isHookBypassed()) return 0;
        SharedPreferences p = prefs(ctx);
        int v = (p != null) ? p.getInt(KEY_UNREAD_CHATS_FIRST, 0) : 0;
        return (v >= 0 && v <= 2) ? v : 0;
    }

    public static void setUnreadChatsFirstMode(Context ctx, int mode) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putInt(KEY_UNREAD_CHATS_FIRST, Math.max(0, Math.min(2, mode))).apply();
    }

    public static boolean isRecentChatsBarEnabled(Context ctx) {
        if (isHookBypassed()) return false;
        SharedPreferences p = prefs(ctx);
        return p != null && p.getBoolean(KEY_RECENT_CHATS_BAR, false);
    }

    public static void setRecentChatsBarEnabled(Context ctx, boolean enabled) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putBoolean(KEY_RECENT_CHATS_BAR, enabled).apply();
    }

    public static int getRecentChatsCount(Context ctx) {
        SharedPreferences p = prefs(ctx);
        int v = (p != null) ? p.getInt(KEY_RECENT_CHATS_COUNT, 7) : 7;
        return (v == 5 || v == 7 || v == 10) ? v : 7;
    }

    public static void setRecentChatsCount(Context ctx, int count) {
        int c = (count == 5 || count == 7 || count == 10) ? count : 7;
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putInt(KEY_RECENT_CHATS_COUNT, c).apply();
    }

    public static int getRecentChatsSide(Context ctx) {
        SharedPreferences p = prefs(ctx);
        int v = (p != null) ? p.getInt(KEY_RECENT_CHATS_SIDE, 0) : 0;
        return (v == 1) ? 1 : 0;
    }

    public static float getRecentChatsYFrac(Context ctx) {
        SharedPreferences p = prefs(ctx);
        float v = (p != null) ? p.getFloat(KEY_RECENT_CHATS_Y_FRAC, 0f) : 0f;
        return Math.max(0f, Math.min(1f, v));
    }

    public static void setRecentChatsPosition(Context ctx, int side, float yFrac) {
        SharedPreferences p = prefs(ctx);
        if (p != null) {
            p.edit()
                .putInt(KEY_RECENT_CHATS_SIDE, (side == 1) ? 1 : 0)
                .putFloat(KEY_RECENT_CHATS_Y_FRAC, Math.max(0f, Math.min(1f, yFrac)))
                .apply();
        }
    }

    public static String getRecentChatsHistory(Context ctx) {
        SharedPreferences p = prefs(ctx);
        return (p != null) ? p.getString(KEY_RECENT_CHATS_HISTORY, "") : "";
    }

    public static void setRecentChatsHistory(Context ctx, String csv) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putString(KEY_RECENT_CHATS_HISTORY, csv != null ? csv : "").apply();
    }

    public static boolean isSearchOnlyMyChatsEnabled(Context ctx) {
        if (isHookBypassed()) return false;
        SharedPreferences p = prefs(ctx);
        return p != null && p.getBoolean(KEY_SEARCH_ONLY_MY_CHATS, false);
    }

    public static void setSearchOnlyMyChatsEnabled(Context ctx, boolean enabled) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putBoolean(KEY_SEARCH_ONLY_MY_CHATS, enabled).apply();
    }

    public static boolean isPlayGifAsVideoEnabled(Context ctx) {
        if (isHookBypassed()) return false;
        SharedPreferences p = prefs(ctx);
        return p != null && p.getBoolean(KEY_PLAY_GIF_AS_VIDEO, false);
    }

    public static void setPlayGifAsVideoEnabled(Context ctx, boolean enabled) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putBoolean(KEY_PLAY_GIF_AS_VIDEO, enabled).apply();
    }

    public static String getCustomFolderOrder(Context ctx) {
        if (isHookBypassed()) return "";
        SharedPreferences p = prefs(ctx);
        return (p != null) ? p.getString(KEY_CUSTOM_FOLDER_ORDER, "") : "";
    }

    public static void setCustomFolderOrder(Context ctx, String csv) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putString(KEY_CUSTOM_FOLDER_ORDER, csv != null ? csv : "").apply();
    }

    public static String getLogExportTreeUri(Context ctx) {
        SharedPreferences p = prefs(ctx);
        return (p != null) ? p.getString(KEY_LOG_EXPORT_TREE_URI, "") : "";
    }

    public static void setLogExportTreeUri(Context ctx, String uriStr) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putString(KEY_LOG_EXPORT_TREE_URI, uriStr != null ? uriStr : "").commit();
    }

    public static long getLastEmergencyDumpMs(Context ctx) {
        SharedPreferences p = prefs(ctx);
        return (p != null) ? p.getLong(KEY_LAST_EMERGENCY_DUMP_MS, 0L) : 0L;
    }

    public static void setLastEmergencyDumpMs(Context ctx, long ms) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putLong(KEY_LAST_EMERGENCY_DUMP_MS, ms).commit();
    }

    public static boolean isRoundVideoNative60Fps(Context ctx) {
        if (isHookBypassed()) return false;
        SharedPreferences p = prefs(ctx);
        return p != null && p.getBoolean(KEY_ROUND_VIDEO_NATIVE_60FPS, false);
    }

    public static void setRoundVideoNative60Fps(Context ctx, boolean enabled) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putBoolean(KEY_ROUND_VIDEO_NATIVE_60FPS, enabled).apply();
    }

    public static final int FORUM_VIEW_DEFAULT = 0;
    public static final int FORUM_VIEW_TOPICS_LIST = 1;
    public static final int FORUM_VIEW_NORMAL_CHAT = 2;
    public static final int FORUM_VIEW_TABS = 3;

    public static boolean hasForumViewModeSet(Context ctx) {
        SharedPreferences p = prefs(ctx);
        return p != null && p.contains(KEY_FORUM_VIEW_MODE);
    }

    public static int getForumViewMode(Context ctx) {
        if (isHookBypassed()) return FORUM_VIEW_DEFAULT;
        SharedPreferences p = prefs(ctx);
        int v = (p != null) ? p.getInt(KEY_FORUM_VIEW_MODE, FORUM_VIEW_DEFAULT) : FORUM_VIEW_DEFAULT;
        return (v >= 0 && v <= 3) ? v : FORUM_VIEW_DEFAULT;
    }

    public static void setForumViewMode(Context ctx, int mode) {
        SharedPreferences p = prefs(ctx);
        int clamped = (mode >= 0 && mode <= 3) ? mode : FORUM_VIEW_DEFAULT;
        if (p != null) p.edit().putInt(KEY_FORUM_VIEW_MODE, clamped).apply();
    }

    public static boolean isDisableChannelMuteBtn(Context ctx) {
        if (isHookBypassed()) return false;
        SharedPreferences p = prefs(ctx);
        return p != null && p.getBoolean(KEY_DISABLE_CHANNEL_MUTE_BTN, false);
    }

    public static void setDisableChannelMuteBtn(Context ctx, boolean enabled) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putBoolean(KEY_DISABLE_CHANNEL_MUTE_BTN, enabled).apply();
    }

    public static boolean isHideChannelGiftBtn(Context ctx) {
        if (isHookBypassed()) return false;
        SharedPreferences p = prefs(ctx);
        return p != null && p.getBoolean(KEY_HIDE_CHANNEL_GIFT_BTN, false);
    }

    public static void setHideChannelGiftBtn(Context ctx, boolean enabled) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putBoolean(KEY_HIDE_CHANNEL_GIFT_BTN, enabled).apply();
    }

    public static boolean isHideChannelSuggestBtn(Context ctx) {
        if (isHookBypassed()) return false;
        SharedPreferences p = prefs(ctx);
        return p != null && p.getBoolean(KEY_HIDE_CHANNEL_SUGGEST_BTN, false);
    }

    public static void setHideChannelSuggestBtn(Context ctx, boolean enabled) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putBoolean(KEY_HIDE_CHANNEL_SUGGEST_BTN, enabled).apply();
    }

    public static boolean isHideChannelSearchBtn(Context ctx) {
        if (isHookBypassed()) return false;
        SharedPreferences p = prefs(ctx);
        return p == null || p.getBoolean(KEY_HIDE_CHANNEL_SEARCH_BTN, true);
    }

    public static void setHideChannelSearchBtn(Context ctx, boolean enabled) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putBoolean(KEY_HIDE_CHANNEL_SEARCH_BTN, enabled).apply();
    }

    public static boolean isHideBlockedMessages(Context ctx) {
        if (isHookBypassed()) return false;
        SharedPreferences p = prefs(ctx);
        return p != null && p.getBoolean(KEY_HIDE_BLOCKED_MESSAGES, false);
    }

    public static void setHideBlockedMessages(Context ctx, boolean enabled) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putBoolean(KEY_HIDE_BLOCKED_MESSAGES, enabled).apply();
    }

    public static boolean isFastUploadEnabled(Context ctx) {
        if (isHookBypassed()) return false;
        SharedPreferences p = prefs(ctx);
        return p != null && p.getBoolean(KEY_FAST_UPLOAD, false);
    }

    public static void setFastUploadEnabled(Context ctx, boolean enabled) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putBoolean(KEY_FAST_UPLOAD, enabled).apply();
    }
}
