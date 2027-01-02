package dev.vortexnode.vortexgram.extension;

import android.app.Activity;
import android.app.Application;
import android.content.ClipData;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.BroadcastReceiver;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Debug;
import android.os.Environment;
import android.os.PowerManager;
import android.os.Process;
import android.os.SystemClock;
import android.provider.DocumentsContract;
import android.provider.MediaStore;
import java.lang.reflect.Method;
import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

public final class VortexGramLogManager {
    private static final String TAG = "VortexGram";
    private static final String LOG_DIR = "vortexgram_logs";
    private static final String CURRENT_LOG = "current.log";
    private static final String LAST_CRASH = "last_crash.txt";
    private static final long MAX_LOG_BYTES = 512 * 1024;
    private static final Object LOCK = new Object();

    private static volatile boolean crashHandlerInstalled = false;
    private static volatile boolean lifecycleInstalled = false;
    private static volatile long processStartElapsed = SystemClock.elapsedRealtime();
    private static volatile long foregroundStartElapsed = 0L;
    private static volatile long totalForegroundMs = 0L;
    private static volatile int startedActivities = 0;

    private static final AtomicInteger adsBlocked = new AtomicInteger(0);
    private static final AtomicInteger analyticsBlocked = new AtomicInteger(0);
    private static final AtomicInteger updatesBlocked = new AtomicInteger(0);
    private static final AtomicInteger upsellsBlocked = new AtomicInteger(0);
    private static final AtomicInteger storiesHidden = new AtomicInteger(0);
    private static final AtomicInteger msgMenuOpened = new AtomicInteger(0);
    private static final AtomicInteger msgMenuInjected = new AtomicInteger(0);
    private static final AtomicInteger msgMenuCopyPart = new AtomicInteger(0);
    private static final AtomicInteger msgMenuCopyPhoto = new AtomicInteger(0);
    private static final AtomicInteger msgMenuDetails = new AtomicInteger(0);
    private static final AtomicInteger msgMenuCoverSave = new AtomicInteger(0);
    private static final AtomicInteger msgMenuJson = new AtomicInteger(0);
    private static final AtomicInteger msgMenuRepeat = new AtomicInteger(0);
    private static final AtomicInteger msgMenuReplyPm = new AtomicInteger(0);
    private static final AtomicInteger msgMenuBookmark = new AtomicInteger(0);
    private static volatile boolean loggedDisablePullToArchive = false;
    private static volatile boolean loggedDisableNextTopic = false;
    private static final AtomicInteger fgTransitions = new AtomicInteger(0);
    private static final AtomicInteger bgTransitions = new AtomicInteger(0);
    private static volatile long lastUpsellBurstMs = 0L;
    private static volatile long lastInjectLogMs = 0L;
    private static volatile boolean storiesHiddenLogged = false;
    private static volatile boolean exactCountersLogged = false;
    private static volatile boolean showSecondsLogged = false;
    private static volatile boolean hidePhoneLogged = false;
    private static volatile boolean autoExpandQuotesLogged = false;
    private static volatile boolean amoledLogged = false;
    private static volatile boolean disableChatSwipeLogged = false;
    private static volatile boolean disableNextChannelLogged = false;
    private static volatile boolean localPremiumLogged = false;
    private static volatile boolean forwardNoAuthorLogged = false;
    private static volatile boolean rearCameraLogged = false;
    private static volatile boolean originalFilenameLogged = false;
    private static volatile boolean voiceFullPlayerLogged = false;
    private static volatile boolean fasterDownloadsLogged = false;
    private static volatile boolean disableDoubleTapLogged = false;
    private static volatile boolean disableAutoNextVoiceLogged = false;
    private static volatile boolean disableScreenshotNoticeLogged = false;
    private static volatile boolean cleanUrlTrackersLogged = false;
    private static volatile boolean hidePinnedMessagesLogged = false;
    private static volatile boolean hideKeyboardOnScrollLogged = false;
    private static volatile boolean openLinksExternalLogged = false;
    private static volatile boolean confirmBeforeCallLogged = false;
    private static volatile boolean photoHdDefaultLogged = false;
    private static volatile boolean alwaysAddToFolderLogged = false;
    private static volatile boolean autoDownloadWhitelistLogged = false;
    private static volatile boolean cyclicFoldersLogged = false;
    private static volatile boolean quickSaveLogged = false;
    private static volatile boolean allowScreenshotsLogged = false;
    private static volatile boolean quickSaveRenderedLogged = false;
    private static volatile boolean peerIdLogged = false;
    private static volatile boolean bypassRestrictionsLogged = false;
    private static volatile boolean defaultVideoQualityLogged = false;
    private static volatile long lastAutoDlDebugMs = 0L;

    // Power, process starts, push transport, and anomaly telemetry
    private static final String TELEMETRY_PREFS = "vortexgram_telemetry";
    private static volatile boolean screenMonitorInstalled = false;
    private static volatile boolean screenOn = true;
    private static volatile int processStartCount = 1;
    private static volatile long prevStartGapSec = -1L;
    private static volatile long bgStartCpuMs = -1L;
    private static volatile long bgStartElapsedMs = -1L;
    private static volatile long totalBgCpuMs = 0L;
    private static final AtomicInteger antiDeleteMarkedCount = new AtomicInteger(0);
    private static final AtomicInteger antiDeleteKeptTotal = new AtomicInteger(0);
    private static final long ANTI_DELETE_THROTTLE_WINDOW_MS = 60_000L;
    private static final int ANTI_DELETE_MAX_BUCKETS = 128;
    private static final Object ANTI_DELETE_LOG_LOCK = new Object();
    private static final Map<Long, AntiDeleteChannelBucket> antiDeleteBuckets = new HashMap<>();

    private static final class AntiDeleteChannelBucket {
        long lastLogElapsedMs;
        int totalEvents;
        int totalMessages;
        int suppressedEvents;
        int suppressedMessages;
        String lastSampleIds;
    }
    private static final AtomicInteger screenOnCount = new AtomicInteger(0);
    private static final AtomicInteger screenOffCount = new AtomicInteger(0);
    private static final AtomicInteger pushRegCount = new AtomicInteger(0);
    private static final AtomicInteger fcmPushCount = new AtomicInteger(0);
    private static final AtomicInteger hcmPushCount = new AtomicInteger(0);
    private static final AtomicInteger nativeServiceStarts = new AtomicInteger(0);
    private static final AtomicInteger nativeServiceDestroys = new AtomicInteger(0);
    private static final AtomicInteger keepAliveWakeups = new AtomicInteger(0);
    private static final AtomicInteger warningCount = new AtomicInteger(0);
    private static final AtomicInteger errorCount = new AtomicInteger(0);
    private static final AtomicInteger anomalyCount = new AtomicInteger(0);
    private static volatile String lastPushTransport = "none";
    private static volatile String lastPushTokenStatus = "pending";
    private static volatile long lastPushLatencyMs = -1L;

    private VortexGramLogManager() {}

    public static void init(Context ctx) {
        if (ctx == null) return;
        Context app = ctx.getApplicationContext();
        processStartElapsed = SystemClock.elapsedRealtime();
        bgStartCpuMs = -1L;
        bgStartElapsedMs = -1L;
        recordProcessColdStart(app);
        installCrashHandler(app);
        installLifecycleMonitor(app);
        installScreenMonitor(app);
        i(app, "=== VortexGram startup (cold_start #" + processStartCount
            + (prevStartGapSec >= 0 ? ", prev_start=" + prevStartGapSec + "s ago" : ", first_recorded") + ") ===");
        i(app, buildDeviceHeader(app));
        i(app, buildPushConfigSnapshot(app));
        i(app, buildPrefsSnapshot(app));
        i(app, buildTelemetrySnapshot(app));
    }

    private static void recordProcessColdStart(Context app) {
        try {
            SharedPreferences sp = app.getSharedPreferences(TELEMETRY_PREFS, Context.MODE_PRIVATE);
            int prev = sp.getInt("process_starts", 0);
            long prevWall = sp.getLong("last_start_wall_ms", 0L);
            long nowWall = System.currentTimeMillis();
            processStartCount = prev + 1;
            if (prevWall > 0L && nowWall >= prevWall) {
                prevStartGapSec = (nowWall - prevWall) / 1000L;
            } else {
                prevStartGapSec = -1L;
            }
            sp.edit()
                .putInt("process_starts", processStartCount)
                .putLong("last_start_wall_ms", nowWall)
                .apply();
        } catch (Throwable ignored) {}
    }

    private static String buildPushConfigSnapshot(Context app) {
        boolean tgPushService = true;
        boolean tgPushConnection = true;
        try {
            SharedPreferences tgSp = app.getSharedPreferences("mainconfig", Context.MODE_PRIVATE);
            tgPushService = tgSp.getBoolean("pushService", true);
            tgPushConnection = tgSp.getBoolean("pushConnection", true);
        } catch (Throwable ignored) {}
        boolean ignoreOpt = false;
        boolean powerSave = false;
        try {
            PowerManager pm = (PowerManager) app.getSystemService(Context.POWER_SERVICE);
            if (pm != null) {
                powerSave = pm.isPowerSaveMode();
                if (Build.VERSION.SDK_INT >= 23) {
                    ignoreOpt = pm.isIgnoringBatteryOptimizations(app.getPackageName());
                }
            }
        } catch (Throwable ignored) {}
        return "PushConfig: tg_pushService=" + tgPushService
            + " | tg_pushConnection=" + tgPushConnection
            + " | ignore_battery_opt=" + ignoreOpt
            + " | power_save=" + powerSave;
    }

    private static void installScreenMonitor(final Context app) {
        if (screenMonitorInstalled) return;
        screenMonitorInstalled = true;
        try {
            PowerManager pm = (PowerManager) app.getSystemService(Context.POWER_SERVICE);
            if (pm != null) {
                screenOn = pm.isInteractive();
            }
            BroadcastReceiver rx = new BroadcastReceiver() {
                @Override
                public void onReceive(Context context, Intent intent) {
                    if (intent == null) return;
                    String action = intent.getAction();
                    if (Intent.ACTION_SCREEN_ON.equals(action)) {
                        screenOn = true;
                        int n = screenOnCount.incrementAndGet();
                        d(app, "Screen -> ON (count=" + n + ")");
                    } else if (Intent.ACTION_SCREEN_OFF.equals(action)) {
                        screenOn = false;
                        int n = screenOffCount.incrementAndGet();
                        VortexGramMediaTools.onScreenOff(app);
                        d(app, "Screen -> OFF (count=" + n + ") | " + buildTelemetrySnapshot(app));
                    }
                }
            };
            IntentFilter filter = new IntentFilter();
            filter.addAction(Intent.ACTION_SCREEN_ON);
            filter.addAction(Intent.ACTION_SCREEN_OFF);
            if (Build.VERSION.SDK_INT >= 33) {
                app.registerReceiver(rx, filter, Context.RECEIVER_NOT_EXPORTED);
            } else {
                app.registerReceiver(rx, filter);
            }
        } catch (Throwable ignored) {}
    }

    public static void recordAdBlocked(String source) {
        int n = adsBlocked.incrementAndGet();
        if (n <= 5 || n % 10 == 0) {
            d(VortexGramPrefs.getAppContext(), "Ad blocked (" + source + "), total=" + n);
        }
    }

    public static void recordAnalyticsBlocked(String source) {
        int n = analyticsBlocked.incrementAndGet();
        if (n <= 5 || n % 10 == 0) {
            d(VortexGramPrefs.getAppContext(), "Analytics blocked (" + source + "), total=" + n);
        }
    }

    public static void recordUpdateBlocked() {
        int n = updatesBlocked.incrementAndGet();
        d(VortexGramPrefs.getAppContext(), "Update check blocked, total=" + n);
    }

    public static void recordUpsellBlocked(String source) {
        int n = upsellsBlocked.incrementAndGet();
        if (n <= 5 || n % 10 == 0) {
            d(VortexGramPrefs.getAppContext(), "Upsell blocked (" + source + "), total=" + n);
        }
    }

    public static void recordUpsellBatch(Context ctx, java.util.List<String> titles) {
        if (titles == null || titles.isEmpty()) return;
        long now = SystemClock.elapsedRealtime();
        if (now - lastUpsellBurstMs < 1500L) return;
        lastUpsellBurstMs = now;
        int total = upsellsBlocked.addAndGet(titles.size());
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < titles.size(); i++) {
            if (i > 0) sb.append(", ");
            sb.append(titles.get(i));
        }
        i(ctx, "Filtered " + titles.size() + " promo rows from Settings (" + sb + "), total=" + total);
    }

    public static void dInjectSettingsCard(Context ctx, int idx, int total) {
        long now = SystemClock.elapsedRealtime();
        if (now - lastInjectLogMs < 1500L) return;
        lastInjectLogMs = now;
        d(ctx, "injectSettingsCard: inserted at idx=" + idx + " (total=" + total + ")");
    }

    public static void recordStoriesHidden(Context ctx, String source) {
        int n = storiesHidden.incrementAndGet();
        if (!storiesHiddenLogged) {
            storiesHiddenLogged = true;
            i(ctx, "Hide Stories bar active (" + source + "), total=" + n);
        } else if (n <= 3 || n % 20 == 0) {
            d(ctx, "Stories hidden (" + source + "), total=" + n);
        }
    }

    public static void recordExactCountersActive(Context ctx) {
        if (!exactCountersLogged) {
            exactCountersLogged = true;
            i(ctx, "Exact counters hook active");
        }
    }

    public static void recordShowSecondsActive(Context ctx, String pattern) {
        if (!showSecondsLogged) {
            showSecondsLogged = true;
            i(ctx, "Show seconds hook active (pattern=" + pattern + ")");
        }
    }

    public static void recordHidePhoneActive(Context ctx, String source) {
        if (!hidePhoneLogged) {
            hidePhoneLogged = true;
            i(ctx, "Hide phone number hook active (" + source + ")");
        }
    }

    public static void recordAutoExpandQuotesActive(Context ctx) {
        if (!autoExpandQuotesLogged) {
            autoExpandQuotesLogged = true;
            i(ctx, "Auto-expand quotes hook active");
        }
    }

    public static void recordAmoledActive(Context ctx, int keyCount) {
        if (!amoledLogged) {
            amoledLogged = true;
            i(ctx, "AMOLED Black hook active (mapped_keys=" + keyCount + ")");
        }
    }

    public static void recordDisableChatSwipeActive(Context ctx) {
        if (!disableChatSwipeLogged) {
            disableChatSwipeLogged = true;
            i(ctx, "Disable chat swipe hook active");
        }
    }

    public static void recordDisableNextChannelActive(Context ctx) {
        if (!disableNextChannelLogged) {
            disableNextChannelLogged = true;
            i(ctx, "Disable auto-jump to next channel hook active");
        }
    }

    public static void recordLocalPremiumActive(Context ctx) {
        if (!localPremiumLogged) {
            localPremiumLogged = true;
            i(ctx, "Local Telegram Premium hook active");
        }
    }

    public static void recordForwardNoAuthorActive(Context ctx) {
        if (!forwardNoAuthorLogged) {
            forwardNoAuthorLogged = true;
            i(ctx, "Forward without author hook active");
        }
    }

    public static void recordRearCameraActive(Context ctx) {
        if (!rearCameraLogged) {
            rearCameraLogged = true;
            i(ctx, "Rear camera for video notes hook active");
        }
    }

    public static void recordOriginalFilenameActive(Context ctx) {
        if (!originalFilenameLogged) {
            originalFilenameLogged = true;
            i(ctx, "Original document filename hook active");
        }
    }

    public static void recordVoiceFullPlayerActive(Context ctx) {
        if (!voiceFullPlayerLogged) {
            voiceFullPlayerLogged = true;
            i(ctx, "Voice in full player hook active");
        }
    }

    public static void recordFasterDownloadsActive(Context ctx) {
        if (!fasterDownloadsLogged) {
            fasterDownloadsLogged = true;
            i(ctx, "Faster downloads (512 KB x 8) hook active");
        }
    }

    public static void recordDisableDoubleTapActive(Context ctx) {
        if (!disableDoubleTapLogged) {
            disableDoubleTapLogged = true;
            i(ctx, "Disable double-tap reaction hook active");
        }
    }

    public static void recordDisableAutoNextVoiceActive(Context ctx) {
        if (!disableAutoNextVoiceLogged) {
            disableAutoNextVoiceLogged = true;
            i(ctx, "Disable auto-next voice hook active");
        }
    }

    public static void recordDisableScreenshotNoticeActive(Context ctx) {
        if (!disableScreenshotNoticeLogged) {
            disableScreenshotNoticeLogged = true;
            i(ctx, "Disable screenshot notification hook active");
        }
    }

    public static void recordCleanUrlTrackersActive(Context ctx, int removedCount) {
        if (!cleanUrlTrackersLogged) {
            cleanUrlTrackersLogged = true;
            i(ctx, "Clean URL trackers hook active (removed=" + removedCount + ")");
        } else {
            d(ctx, "Cleaned URL trackers (removed=" + removedCount + ")");
        }
    }

    public static void recordHidePinnedMessagesActive(Context ctx) {
        if (!hidePinnedMessagesLogged) {
            hidePinnedMessagesLogged = true;
            i(ctx, "Hide pinned messages hook active");
        }
    }

    public static void recordHideKeyboardOnScrollActive(Context ctx) {
        if (!hideKeyboardOnScrollLogged) {
            hideKeyboardOnScrollLogged = true;
            i(ctx, "Hide keyboard on scroll hook active");
        }
    }

    public static void recordOpenLinksExternalActive(Context ctx) {
        if (!openLinksExternalLogged) {
            openLinksExternalLogged = true;
            i(ctx, "Open links in external browser hook active");
        }
    }

    public static void recordConfirmBeforeCallActive(Context ctx, boolean confirmed) {
        if (!confirmBeforeCallLogged) {
            confirmBeforeCallLogged = true;
            i(ctx, "Confirm before call hook active (confirmed=" + confirmed + ")");
        } else {
            d(ctx, "Confirm before call dialog (confirmed=" + confirmed + ")");
        }
    }

    public static void recordPhotoHdDefaultActive(Context ctx) {
        if (!photoHdDefaultLogged) {
            photoHdDefaultLogged = true;
            i(ctx, "Photo HD default (2560px) hook active");
        }
    }

    public static void recordAlwaysAddToFolderActive(Context ctx) {
        if (!alwaysAddToFolderLogged) {
            alwaysAddToFolderLogged = true;
            i(ctx, "Always show Add to folder hook active");
        }
    }

    public static void recordAutoDownloadWhitelistActive(Context ctx, long dialogId) {
        if (!autoDownloadWhitelistLogged) {
            autoDownloadWhitelistLogged = true;
            i(ctx, "Per-chat auto-download whitelist hook active (dialogId=" + dialogId + ")");
        } else {
            long now = System.currentTimeMillis();
            if (now - lastAutoDlDebugMs > 15000L) {
                lastAutoDlDebugMs = now;
                d(ctx, "Auto-download allowed by whitelist (dialogId=" + dialogId + ")");
            }
        }
    }

    public static void recordCyclicFoldersActive(Context ctx) {
        if (!cyclicFoldersLogged) {
            cyclicFoldersLogged = true;
            i(ctx, "Cyclic folder switching hook active");
        }
    }

    public static void recordQuickSaveActive(Context ctx) {
        if (!quickSaveLogged) {
            quickSaveLogged = true;
            i(ctx, "Quick save to Saved Messages hook active");
        }
    }

    public static void recordAllowScreenshotsActive(Context ctx) {
        if (!allowScreenshotsLogged) {
            allowScreenshotsLogged = true;
            i(ctx, "Allow screenshots (FLAG_SECURE removed) hook active");
        }
    }

    public static void recordQuickSaveRendered(Context ctx) {
        if (!quickSaveRenderedLogged) {
            quickSaveRenderedLogged = true;
            i(ctx, "Quick save cloud button rendered");
        }
    }

    public static void recordPeerIdActive(Context ctx) {
        if (!peerIdLogged) {
            peerIdLogged = true;
            i(ctx, "Profile Peer ID badge hook active");
        }
    }

    public static void recordBypassRestrictionsActive(Context ctx) {
        if (!bypassRestrictionsLogged) {
            bypassRestrictionsLogged = true;
            i(ctx, "Bypass channel/chat restrictions (noforwards) hook active");
        }
    }

    public static void recordDefaultVideoQualityActive(Context ctx, String pref, String chosen) {
        if (!defaultVideoQualityLogged) {
            defaultVideoQualityLogged = true;
            i(ctx, "Default video quality hook active (pref=" + pref + ", selected=" + chosen + ")");
        }
    }

    public static String buildPrefsSnapshot(Context ctx) {
        return "Prefs: hide_ads=" + VortexGramPrefs.isHideAds(ctx)
            + " | disable_analytics=" + VortexGramPrefs.isDisableAnalytics(ctx)
            + " | disable_updates=" + VortexGramPrefs.isDisableUpdateChecks(ctx)
            + " | hide_upsells=" + VortexGramPrefs.isHideUpsells(ctx)
            + " | stories_mode=" + VortexGramPrefs.getStoriesMode(ctx)
            + " | hide_stories_fab=" + VortexGramPrefs.isHideStoriesFabEnabled(ctx)
            + " | exact_counters=" + VortexGramPrefs.isExactCounters(ctx)
            + " | show_seconds=" + VortexGramPrefs.isShowSeconds(ctx)
            + " | hide_phone=" + VortexGramPrefs.isHidePhoneNumber(ctx)
            + " | auto_expand_quotes=" + VortexGramPrefs.isAutoExpandQuotes(ctx)
            + " | material_you=" + VortexGramPrefs.isMaterialYou(ctx)
            + " | monet_sys=" + VortexGramMonet.isSystemMonetActive(ctx)
            + " | amoled=" + VortexGramPrefs.isAmoledBlack(ctx)
            + " | disable_chat_swipe=" + VortexGramPrefs.isDisableChatSwipe(ctx)
            + " | disable_next_channel=" + VortexGramPrefs.isDisableNextChannel(ctx)
            + " | disable_pull_to_archive=" + VortexGramPrefs.isDisablePullToArchive(ctx)
            + " | disable_next_topic=" + VortexGramPrefs.isDisableNextTopic(ctx)
            + " | forward_no_author=" + VortexGramPrefs.isForwardNoAuthor(ctx)
            + " | rear_camera_video_notes=" + VortexGramPrefs.isRearCameraVideoNotes(ctx)
                    + " | rv_60fps=" + VortexGramPrefs.isRoundVideoNative60Fps(ctx)
            + " | original_filename=" + VortexGramPrefs.isOriginalFilename(ctx)
            + " | voice_in_full_player=" + VortexGramPrefs.isVoiceInFullPlayer(ctx)
            + " | faster_downloads=" + VortexGramPrefs.isFasterDownloads(ctx)
            + " | disable_double_tap=" + VortexGramPrefs.isDisableDoubleTapReaction(ctx)
            + " | disable_auto_next_voice=" + VortexGramPrefs.isDisableAutoNextVoice(ctx)
            + " | disable_proximity_sensor=" + VortexGramPrefs.isDisableProximitySensor(ctx)
            + " | app_icon=" + VortexGramPrefs.getAppIcon(ctx)
            + " | notif_icon=" + VortexGramPrefs.getNotifIcon(ctx)
            + " | icons_bridge=" + VortexGramIcons.getBridgeStatus()
            + " | disable_screenshot_notice=" + VortexGramPrefs.isDisableScreenshotNotification(ctx)
            + " | clean_url_trackers=" + VortexGramPrefs.isCleanUrlTrackers(ctx)
            + " | pinned_menu=" + VortexGramPrefs.isPinnedMenuEnabled(ctx)
            + " | hide_pinned=" + VortexGramPrefs.isHidePinnedMessages(ctx)
            + " | hide_kbd_scroll=" + VortexGramPrefs.isHideKeyboardOnScroll(ctx)
            + " | open_links_ext=" + VortexGramPrefs.isOpenLinksExternal(ctx)
            + " | confirm_call=" + VortexGramPrefs.isConfirmBeforeCall(ctx)
            + " | photo_hd=" + VortexGramPrefs.isPhotoHdDefault(ctx)
            + " | always_add_folder=" + VortexGramPrefs.isAlwaysAddToFolder(ctx)
            + " | autodl_whitelist=" + VortexGramPrefs.getAutoDownloadWhitelistCount(ctx)
            + " | cyclic_folders=" + VortexGramPrefs.isCyclicFoldersEnabled(ctx)
            + " | quick_save=" + VortexGramPrefs.isQuickSaveButtonEnabled(ctx)
            + " | allow_screenshots=" + VortexGramPrefs.isAllowScreenshotsEnabled(ctx)
            + " | show_peer_id=" + VortexGramPrefs.isShowPeerId(ctx)
            + " | bypass_restrictions=" + VortexGramPrefs.isBypassRestrictions(ctx)
            + " | video_quality=" + VortexGramPrefs.getDefaultVideoQuality(ctx)
            + " | translate_own=" + VortexGramPrefs.isTranslateOwnMessages(ctx)
            + " | anti_delete=" + VortexGramPrefs.isAntiDeleteMessages(ctx)
            + " | in_app_codes=" + VortexGramPrefs.isPreferInAppLoginCodes(ctx)
            + " | ext_msg_actions_patch=" + VortexGramHooks.isExtendedMessageActionsPatched()
            + " | msg_menu_bridge=" + VortexGramMessageMenu.getBridgeStatus()
            + " | smart_icon=" + (VortexGramPrefs.getSmartBtnIcon(ctx) == VortexGramPrefs.SMART_ICON_OUTLINE_ARROW ? "outline" : "solid")
            + " | smart_glass=" + (VortexGramPrefs.getSmartBtnSurface(ctx) == VortexGramPrefs.SMART_SURFACE_MONET_GLASS ? "monet" : "neutral")
            + " | ext_share_menu=" + VortexGramPrefs.isExtendedShareMenuEnabled(ctx)
            + " | collapse_long_posts=" + VortexGramPrefs.isCollapseLongPostsEnabled(ctx)
            + "(" + VortexGramPrefs.getCollapseLongPostsLines(ctx) + ")"
            + " | send_confirm(st/gif/v/vn/ph)="
            + VortexGramPrefs.isConfirmSendSticker(ctx) + "/"
            + VortexGramPrefs.isConfirmSendGif(ctx) + "/"
            + VortexGramPrefs.isConfirmSendVoice(ctx) + "/"
            + VortexGramPrefs.isConfirmSendVideoNote(ctx) + "/"
            + VortexGramPrefs.isConfirmSendPhoto(ctx)
            + " | msg_menu(part/photo/det/json/rep/rpm/bm/hide)="
            + VortexGramPrefs.isMsgMenuCopyPartEnabled(ctx) + "/"
            + VortexGramPrefs.isMsgMenuCopyPhotoEnabled(ctx) + "/"
            + VortexGramPrefs.isMsgMenuDetailsEnabled(ctx) + "/"
            + VortexGramPrefs.isMsgMenuDetailsJsonEnabled(ctx) + "/"
            + VortexGramPrefs.isMsgMenuRepeatEnabled(ctx) + "/"
            + VortexGramPrefs.isMsgMenuReplyPmEnabled(ctx) + "/"
            + VortexGramPrefs.isMsgMenuBookmarksEnabled(ctx) + "/"
            + VortexGramPrefs.isMsgMenuHideForMeEnabled(ctx)
            + " | hidden_msgs=" + VortexGramMessageMenu.getHiddenMessagesCount(ctx)
            + " | folder_emojis=" + VortexGramHooks.getSavedFolderEmojisCount(ctx)
            + " | folder_swipes=" + VortexGramHooks.getFolderSwipeDiagSummary()
            + " | oneui_folder_chip=" + VortexGramPrefs.isOneUiFolderChipEnabled(ctx)
            + " | chatlist_patch=" + VortexGramChatList.isChatListPatched()
            + " | chatlist_bridge=" + VortexGramChatList.getBridgeStatus()
            + " | search_filter=" + VortexGramSearchFilter.getBridgeStatus()
            + " | chatlist_51(dl/px/bar/mask/order/lt/fab)="
            + VortexGramPrefs.isHeaderDownloadsButtonEnabled(ctx) + "/"
            + VortexGramPrefs.isHeaderProxyButtonEnabled(ctx) + "/"
            + VortexGramPrefs.getBottomBarMode(ctx) + "/"
            + VortexGramPrefs.getBottomBarTabsMask(ctx) + "/"
            + (VortexGramPrefs.getBottomBarTabsOrder(ctx).isEmpty() ? "stock" : VortexGramPrefs.getBottomBarTabsOrder(ctx)) + "/"
            + VortexGramPrefs.isBottomBarLongTapEnabled(ctx) + "/"
            + VortexGramPrefs.isHideChatFabEnabled(ctx)
            + " | stickers_bridge=" + VortexGramHooks.getStickersBridgeStatus()
            + " | sys_font=" + VortexGramPrefs.isUseSystemFont(ctx)
            + " | sys_font_bridge=" + VortexGramHooks.getSystemFontBridgeStatus()
            + " | stage53_bridge=" + VortexGramHooks.getStage53BridgeStatus()
            + " | stage53(forum/mute/gift/suggest/blocked)="
            + VortexGramPrefs.getForumViewMode(ctx) + "/"
            + VortexGramPrefs.isDisableChannelMuteBtn(ctx) + "/"
            + VortexGramPrefs.isHideChannelGiftBtn(ctx) + "/"
            + VortexGramPrefs.isHideChannelSuggestBtn(ctx) + "/"
            + VortexGramPrefs.isHideBlockedMessages(ctx)
            + " | fast_upload=" + VortexGramPrefs.isFastUploadEnabled(ctx)
            + " | safe_mode=" + VortexGramPrefs.isSafeModeActive()
            + " | stickers(size/hideTime)=" + VortexGramPrefs.getStickerSize(ctx) + "%/" + VortexGramPrefs.isHideTimeOnStickersEnabled(ctx)
            + " | qol1_bridge=" + VortexGramInputTools.getQolBridgeStatus()
            + " | qol1(paste/links/cam/dc/pinBack/floatDate)="
            + VortexGramPrefs.isNormalPaste(ctx) + "/"
            + VortexGramPrefs.isOpenLinksNoConfirm(ctx) + "/"
            + VortexGramPrefs.isHideCameraTile(ctx) + "/"
            + VortexGramPrefs.isShowDcInProfile(ctx) + "/"
            + VortexGramPrefs.isBackAfterPinnedJump(ctx) + "/"
            + VortexGramPrefs.isFloatingDateFull(ctx)
            + " | media_enhancer_patch=" + VortexGramMediaTools.isMediaEnhancerPatched()
            + " | media_bridge=" + VortexGramMediaTools.getMediaBridgeStatus()
            + " | audio_player_bridge=" + VortexGramAudioPlayer.getBridgeStatus()
            + " | media_enh(mute/vidBg/vidLk/rndBg/rndLk/vceBg/vceLk)="
            + VortexGramPrefs.isKeepVideosMuted(ctx) + "/"
            + VortexGramPrefs.isAutoPauseVideoBg(ctx) + "/"
            + VortexGramPrefs.isAutoPauseVideoLock(ctx) + "/"
            + VortexGramPrefs.isAutoPauseRoundBg(ctx) + "/"
            + VortexGramPrefs.isAutoPauseRoundLock(ctx) + "/"
            + VortexGramPrefs.isAutoPauseVoiceBg(ctx) + "/"
            + VortexGramPrefs.isAutoPauseVoiceLock(ctx)
            + " | media_s2(sendMenu/cache)="
            + VortexGramPrefs.isEnhancedMediaSendMenu(ctx) + "/"
            + VortexGramPrefs.isClearChatCache(ctx)
            + " | verbose=" + VortexGramPrefs.isVerboseLogging(ctx);
    }

    private static void installLifecycleMonitor(final Context app) {
        if (lifecycleInstalled || !(app instanceof Application)) return;
        lifecycleInstalled = true;
        ((Application) app).registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
            @Override
            public void onActivityCreated(Activity activity, Bundle savedInstanceState) {}

            @Override
            public void onActivityStarted(Activity activity) {
                if (startedActivities == 0) {
                    long now = SystemClock.elapsedRealtime();
                    if (bgStartElapsedMs > 0L && bgStartCpuMs >= 0L) {
                        long bgDur = now - bgStartElapsedMs;
                        long bgCpuDelta = Math.max(0L, Process.getElapsedCpuTime() - bgStartCpuMs);
                        totalBgCpuMs += bgCpuDelta;
                        if (bgDur >= 10000L) {
                            long bgPct = (bgCpuDelta * 100L) / bgDur;
                            if (bgPct >= 15L) {
                                recordAnomaly(app, "High background CPU: " + bgPct + "% (" + bgCpuDelta + "ms in " + (bgDur / 1000L) + "s)");
                            }
                        }
                        bgStartElapsedMs = -1L;
                        bgStartCpuMs = -1L;
                    }
                    foregroundStartElapsed = now;
                    int fg = fgTransitions.incrementAndGet();
                    d(app, "App -> FOREGROUND (count=" + fg + ")");
                }
                startedActivities++;
            }

            @Override
            public void onActivityResumed(Activity activity) {}

            @Override
            public void onActivityPaused(Activity activity) {}

            @Override
            public void onActivityStopped(Activity activity) {
                if (startedActivities > 0) startedActivities--;
                if (startedActivities == 0) {
                    long now = SystemClock.elapsedRealtime();
                    if (foregroundStartElapsed > 0L) {
                        totalForegroundMs += Math.max(0L, now - foregroundStartElapsed);
                        foregroundStartElapsed = 0L;
                    }
                    bgStartElapsedMs = now;
                    bgStartCpuMs = Process.getElapsedCpuTime();
                    int bg = bgTransitions.incrementAndGet();
                    d(app, "App -> BACKGROUND (count=" + bg + ") | " + buildTelemetrySnapshot(app));
                }
            }

            @Override
            public void onActivitySaveInstanceState(Activity activity, Bundle outState) {}

            @Override
            public void onActivityDestroyed(Activity activity) {}
        });
    }

    public static String buildTelemetrySnapshot(Context ctx) {
        Runtime rt = Runtime.getRuntime();
        long usedMb = (rt.totalMemory() - rt.freeMemory()) / (1024L * 1024L);
        long maxMb = rt.maxMemory() / (1024L * 1024L);
        long nativeMb = Debug.getNativeHeapAllocatedSize() / (1024L * 1024L);
        long pssMb = -1L;
        try {
            Debug.MemoryInfo mi = new Debug.MemoryInfo();
            Debug.getMemoryInfo(mi);
            pssMb = mi.getTotalPss() / 1024L;
        } catch (Throwable ignored) {}

        long nowElapsed = SystemClock.elapsedRealtime();
        long uptimeMs = Math.max(1L, nowElapsed - processStartElapsed);
        long uptimeSec = uptimeMs / 1000L;
        long fgSec = totalForegroundMs;
        if (foregroundStartElapsed > 0L) {
            fgSec += Math.max(0L, nowElapsed - foregroundStartElapsed);
        }
        fgSec /= 1000L;
        long bgSec = Math.max(0L, uptimeSec - fgSec);

        long cpuTotalMs = Process.getElapsedCpuTime();
        long cpuPct = (cpuTotalMs * 100L) / uptimeMs;
        long liveBgCpuMs = totalBgCpuMs;
        if (startedActivities == 0 && bgStartElapsedMs > 0L && bgStartCpuMs >= 0L) {
            long curBgDur = nowElapsed - bgStartElapsedMs;
            long curBgCpu = Math.max(0L, cpuTotalMs - bgStartCpuMs);
            liveBgCpuMs += curBgCpu;
            if (curBgDur >= 15000L) {
                long curBgPct = (curBgCpu * 100L) / curBgDur;
                if (curBgPct >= 15L) {
                    recordAnomaly(ctx, "High background CPU: " + curBgPct + "% (" + curBgCpu + "ms in " + (curBgDur / 1000L) + "s)");
                    bgStartElapsedMs = nowElapsed;
                    bgStartCpuMs = cpuTotalMs;
                    totalBgCpuMs += curBgCpu;
                }
            }
        }
        if (maxMb > 0L && (usedMb * 100L / maxMb) >= 85L) {
            recordAnomaly(ctx, "High Java heap: " + usedMb + "/" + maxMb + "MB");
        } else if (pssMb >= 500L) {
            recordAnomaly(ctx, "High total PSS memory: " + pssMb + "MB");
        }

        String batteryStr = "n/a";
        if (ctx != null) {
            try {
                Intent bat = ctx.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
                if (bat != null) {
                    int lvl = bat.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                    int scale = bat.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
                    int pct = (lvl >= 0 && scale > 0) ? (lvl * 100 / scale) : -1;
                    int plugged = bat.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
                    String plugStr = plugged == BatteryManager.BATTERY_PLUGGED_AC ? "ac"
                        : plugged == BatteryManager.BATTERY_PLUGGED_USB ? "usb"
                        : plugged == BatteryManager.BATTERY_PLUGGED_WIRELESS ? "wireless" : "bat";
                    int tempTenths = bat.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0);
                    String tempStr = tempTenths > 0 ? String.format(Locale.US, "%.1fC", tempTenths / 10.0f) : "?C";
                    batteryStr = pct + "%(" + plugStr + "," + tempStr + ")";
                }
            } catch (Throwable ignored) {}
        }

        int threads = Thread.activeCount();
        return "Telemetry: starts=" + processStartCount
            + " | uptime=" + uptimeSec + "s(fg=" + fgSec + "s,bg=" + bgSec + "s)"
            + " | fg/bg=" + fgTransitions.get() + "/" + bgTransitions.get()
            + " | scr=" + (screenOn ? "ON" : "OFF") + "(" + screenOnCount.get() + "/" + screenOffCount.get() + ")"
            + " | cpu=" + cpuTotalMs + "ms(" + cpuPct + "%,bg=" + liveBgCpuMs + "ms)"
            + " | bat=" + batteryStr
            + " | ram(java/native/pss)=" + usedMb + "/" + maxMb + "MB/" + nativeMb + "MB/" + (pssMb >= 0 ? pssMb + "MB" : "n/a")
            + " | threads=" + threads
            + " | push(mode=" + lastPushTransport + ",token=" + lastPushTokenStatus
            + ",fcm/hcm=" + fcmPushCount.get() + "/" + hcmPushCount.get()
            + ",nativeSvc=" + nativeServiceStarts.get() + "/" + nativeServiceDestroys.get()
            + ",keepAlive=" + keepAliveWakeups.get() + ")"
            + " | health(W/E/A)=" + warningCount.get() + "/" + errorCount.get() + "/" + anomalyCount.get()
            + " | blocked(ads/analytics/updates/upsells/stories)="
            + adsBlocked.get() + "/" + analyticsBlocked.get() + "/" + updatesBlocked.get() + "/" + upsellsBlocked.get() + "/" + storiesHidden.get()
            + " | msgMenu(open/inj/part/photo/det/cov/json/rep/rpm/bm)="
            + msgMenuOpened.get() + "/" + msgMenuInjected.get() + "/"
            + msgMenuCopyPart.get() + "/" + msgMenuCopyPhoto.get() + "/"
            + msgMenuDetails.get() + "/" + msgMenuCoverSave.get() + "/" + msgMenuJson.get() + "/"
            + msgMenuRepeat.get() + "/" + msgMenuReplyPm.get() + "/" + msgMenuBookmark.get();
    }

    private static void installCrashHandler(final Context app) {
        if (crashHandlerInstalled) return;
        crashHandlerInstalled = true;
        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            @Override
            public void uncaughtException(Thread t, Throwable e) {
                try {
                    String report = buildCrashReport(app, t, e);
                    writeCrashFile(app, report);
                    VortexGramPrefs.setPendingCrashDialog(app, true);
                    appendRaw(app, "CRASH", report);
                    writeEmergencyCrashDump(app, report);
                } catch (Throwable ignored) {
                }
                if (prev != null) {
                    prev.uncaughtException(t, e);
                }
            }
        });
    }

    public static String buildDeviceHeader(Context ctx) {
        String pkg = ctx.getPackageName();
        String appVer = "unknown";
        try {
            PackageInfo pi = ctx.getPackageManager().getPackageInfo(pkg, 0);
            long vc = Build.VERSION.SDK_INT >= 28 ? pi.getLongVersionCode() : pi.versionCode;
            appVer = pi.versionName + " (" + vc + ")";
        } catch (Throwable ignored) {
        }
        return "VortexGram=" + VortexGramPrefs.getBuildVersion(ctx)
            + " | Package=" + pkg
            + " | Telegram=" + appVer
            + " | Device=" + Build.MANUFACTURER + " " + Build.MODEL
            + " | Android=" + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")"
            + " | Locale=" + Locale.getDefault().toLanguageTag() + " (tg=" + VortexGramLocales.resolveLang(ctx) + ")";
    }

    private static String buildCrashReport(Context ctx, Thread t, Throwable e) {
        StringWriter sw = new StringWriter();
        PrintWriter pw = new PrintWriter(sw);
        pw.println("=== VortexGram Crash Report ===");
        pw.println("Time: " + timestamp());
        pw.println(buildDeviceHeader(ctx));
        pw.println(buildTelemetrySnapshot(ctx));
        pw.println("Thread: " + (t != null ? t.getName() : "unknown"));
        pw.println();
        e.printStackTrace(pw);
        pw.flush();
        return sw.toString();
    }

    public static void d(Context ctx, String msg) {
        if (ctx != null && !VortexGramPrefs.isVerboseLogging(ctx)) return;
        Log.d(TAG, msg);
        appendRaw(ctx, "D", msg);
    }

    public static void i(Context ctx, String msg) {
        Log.i(TAG, msg);
        appendRaw(ctx, "I", msg);
    }

    public static void w(Context ctx, String msg) {
        warningCount.incrementAndGet();
        Log.w(TAG, msg);
        appendRaw(ctx, "W", msg);
    }

    public static void recordAnomaly(Context ctx, String msg) {
        int n = anomalyCount.incrementAndGet();
        Log.w(TAG, "[ANOMALY #" + n + "] " + msg);
        appendRaw(ctx, "ANOMALY", "#" + n + " " + msg);
    }

    public static void e(Context ctx, String msg, Throwable t) {
        errorCount.incrementAndGet();
        Log.e(TAG, msg, t);
        String full = msg;
        if (t != null) {
            StringWriter sw = new StringWriter();
            t.printStackTrace(new PrintWriter(sw));
            full = msg + "\n" + sw.toString();
        }
        appendRaw(ctx, "E", full);
    }

    private static String timestamp() {
        return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(new Date());
    }

    private static File getLogDir(Context ctx) {
        File dir = new File(ctx.getFilesDir(), LOG_DIR);
        if (!dir.exists()) {
            dir.mkdirs();
        }
        return dir;
    }

    private static void appendRaw(Context ctx, String level, String msg) {
        Context c = ctx != null ? ctx.getApplicationContext() : VortexGramPrefs.getAppContext();
        if (c == null) return;
        synchronized (LOCK) {
            try {
                File f = new File(getLogDir(c), CURRENT_LOG);
                if (f.exists() && f.length() > MAX_LOG_BYTES) {
                    File old = new File(getLogDir(c), "previous.log");
                    if (old.exists()) old.delete();
                    f.renameTo(old);
                }
                String line = timestamp() + " [" + level + "] " + msg + "\n";
                try (FileOutputStream fos = new FileOutputStream(f, true)) {
                    fos.write(line.getBytes(StandardCharsets.UTF_8));
                }
            } catch (Throwable ignored) {
            }
        }
    }

    private static void writeCrashFile(Context ctx, String content) {
        synchronized (LOCK) {
            try {
                File f = new File(getLogDir(ctx), LAST_CRASH);
                try (FileOutputStream fos = new FileOutputStream(f, false)) {
                    fos.write(content.getBytes(StandardCharsets.UTF_8));
                }
            } catch (Throwable ignored) {
            }
        }
    }

    public static String readLastCrash(Context ctx) {
        File f = new File(getLogDir(ctx), LAST_CRASH);
        if (!f.exists()) return null;
        return readFile(f);
    }

    public static String readFullLog(Context ctx) {
        if (ctx != null) flushPendingAntiDeleteSummaries(ctx);
        StringBuilder sb = new StringBuilder();
        sb.append(buildDeviceHeader(ctx)).append("\n");
        sb.append(buildTelemetrySnapshot(ctx)).append("\n\n");
        String crash = readLastCrash(ctx);
        if (crash != null && !crash.isEmpty()) {
            sb.append(crash).append("\n");
        }
        File f = new File(getLogDir(ctx), CURRENT_LOG);
        if (f.exists()) {
            sb.append("=== Runtime Log ===\n");
            sb.append(readFile(f));
        }
        return sb.toString();
    }

    public static void clearLogs(Context ctx) {
        synchronized (ANTI_DELETE_LOG_LOCK) {
            antiDeleteBuckets.clear();
        }
        synchronized (LOCK) {
            File dir = getLogDir(ctx);
            File[] files = dir.listFiles();
            if (files != null) {
                for (File f : files) {
                    f.delete();
                }
            }
            VortexGramPrefs.setPendingCrashDialog(ctx, false);
        }
        i(ctx, "Logs cleared by user");
    }

    private static String readFile(File f) {
        StringBuilder sb = new StringBuilder();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) {
                sb.append(line).append("\n");
            }
        } catch (Throwable ignored) {
        }
        return sb.toString();
    }

    private static final String DEFAULT_LOG_EXPORT_SUBDIR = "VortexGram-logs";
    private static final long EMERGENCY_DUMP_COOLDOWN_MS = 10_000L;
    private static volatile Method sLogFileProviderGetUri;
    private static volatile boolean sLogFileProviderChecked;

    /**
     * Human-readable display path of the currently bound log export folder
     * (either the user-selected SAF folder or default Download/VortexGram-logs).
     */
    public static String getLogExportFolderDisplay(Context ctx) {
        if (ctx != null) {
            String treeStr = VortexGramPrefs.getLogExportTreeUri(ctx);
            if (treeStr != null && !treeStr.isEmpty()) {
                try {
                    Uri treeUri = Uri.parse(treeStr);
                    String docId = DocumentsContract.getTreeDocumentId(treeUri);
                    if (docId != null && !docId.isEmpty()) {
                        int colon = docId.indexOf(':');
                        String rel = (colon >= 0 && colon + 1 < docId.length()) ? docId.substring(colon + 1) : docId;
                        if (!rel.isEmpty()) return rel;
                    }
                } catch (Throwable ignored) {}
                return treeStr;
            }
        }
        return "Download/" + DEFAULT_LOG_EXPORT_SUBDIR;
    }

    private static void writeEmergencyCrashDump(Context ctx, String crashReport) {
        if (ctx == null || crashReport == null) return;
        try {
            long now = System.currentTimeMillis();
            long prev = VortexGramPrefs.getLastEmergencyDumpMs(ctx);
            if (prev > 0L && now >= prev && (now - prev) < EMERGENCY_DUMP_COOLDOWN_MS) {
                return;
            }
            VortexGramPrefs.setLastEmergencyDumpMs(ctx, now);

            StringBuilder sb = new StringBuilder();
            sb.append(crashReport).append("\n");
            File cur = new File(getLogDir(ctx), CURRENT_LOG);
            if (cur.exists()) {
                String tail = readFile(cur);
                if (tail.length() > 65536) {
                    tail = tail.substring(tail.length() - 65536);
                }
                sb.append("=== Runtime Log (tail before crash) ===\n");
                sb.append(tail);
            }
            String fileName = "vortexgram-EMERGENCY-crash-"
                + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date(now)) + ".txt";
            writeExternalLogFile(ctx, fileName, sb.toString(), true);
        } catch (Throwable ignored) {}
    }

    private static String writeExternalLogFile(Context ctx, String fileName, String content, boolean silent) {
        byte[] bytes = content.getBytes(StandardCharsets.UTF_8);

        // 1. Smart SAF tree binding: if user selected a custom log folder, always write there first.
        String treeStr = VortexGramPrefs.getLogExportTreeUri(ctx);
        if (treeStr != null && !treeStr.isEmpty()) {
            try {
                ContentResolver cr = ctx.getContentResolver();
                Uri treeUri = Uri.parse(treeStr);
                String treeDocId = DocumentsContract.getTreeDocumentId(treeUri);
                Uri parentDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, treeDocId);
                Uri docUri = DocumentsContract.createDocument(cr, parentDocUri, "text/plain", fileName);
                if (docUri != null) {
                    try (OutputStream os = cr.openOutputStream(docUri)) {
                        if (os != null) {
                            os.write(bytes);
                            os.flush();
                            return getLogExportFolderDisplay(ctx) + "/" + fileName;
                        }
                    }
                }
            } catch (Throwable t) {
                if (!silent) {
                    e(ctx, "SAF log export failed, falling back to Downloads", t);
                }
            }
        }

        // 2. Default MediaStore Downloads/VortexGram-logs (API 29+)
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                ContentResolver cr = ctx.getContentResolver();
                ContentValues cv = new ContentValues();
                cv.put(MediaStore.Downloads.DISPLAY_NAME, fileName);
                cv.put(MediaStore.Downloads.MIME_TYPE, "text/plain");
                cv.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/" + DEFAULT_LOG_EXPORT_SUBDIR);
                Uri uri = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
                if (uri != null) {
                    try (OutputStream os = cr.openOutputStream(uri)) {
                        if (os != null) {
                            os.write(bytes);
                            os.flush();
                            return "Download/" + DEFAULT_LOG_EXPORT_SUBDIR + "/" + fileName;
                        }
                    }
                }
            } catch (Throwable t) {
                if (!silent) {
                    e(ctx, "MediaStore export failed", t);
                }
            }
        }

        // 3. Legacy direct file write fallback
        try {
            File dl = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), DEFAULT_LOG_EXPORT_SUBDIR);
            if (!dl.exists()) dl.mkdirs();
            File out = new File(dl, fileName);
            try (FileOutputStream fos = new FileOutputStream(out)) {
                fos.write(bytes);
            }
            return out.getAbsolutePath();
        } catch (Throwable t) {
            if (!silent) {
                e(ctx, "Legacy export failed", t);
            }
            return null;
        }
    }

    public static String exportLogToDownloads(Context ctx) {
        String fileName = "vortexgram-log-" + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date()) + ".txt";
        String content = readFullLog(ctx);
        return writeExternalLogFile(ctx, fileName, content, false);
    }

    private static Uri resolveFileProviderUri(Context ctx, File file) {
        try {
            if (!sLogFileProviderChecked) {
                sLogFileProviderChecked = true;
                Class<?> fpCls = Class.forName("androidx.core.content.FileProvider");
                for (Method m : fpCls.getMethods()) {
                    if ("getUriForFile".equals(m.getName())) {
                        Class<?>[] pts = m.getParameterTypes();
                        if (pts.length == 3
                                && Context.class.isAssignableFrom(pts[0])
                                && pts[1] == String.class
                                && pts[2] == File.class) {
                            sLogFileProviderGetUri = m;
                            break;
                        }
                    }
                }
            }
            if (sLogFileProviderGetUri != null) {
                String authority = ctx.getPackageName() + ".provider";
                return (Uri) sLogFileProviderGetUri.invoke(null, ctx, authority, file);
            }
        } catch (Throwable ignored) {}
        return null;
    }

    public static void shareLog(Activity activity) {
        if (activity == null) return;
        String fileName = "vortexgram-log-" + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date()) + ".txt";
        String content = readFullLog(activity);
        byte[] bytes = content.getBytes(StandardCharsets.UTF_8);

        Uri shareUri = null;
        try {
            File baseDir = activity.getExternalCacheDir();
            if (baseDir == null) baseDir = activity.getCacheDir();
            File shareDir = new File(baseDir, "vgram_share_logs");
            if (!shareDir.exists()) shareDir.mkdirs();

            long nowMs = System.currentTimeMillis();
            File[] oldFiles = shareDir.listFiles();
            if (oldFiles != null) {
                for (File f : oldFiles) {
                    if (nowMs - f.lastModified() > 2L * 60L * 60L * 1000L) {
                        f.delete();
                    }
                }
            }

            File out = new File(shareDir, fileName);
            try (FileOutputStream fos = new FileOutputStream(out, false)) {
                fos.write(bytes);
                fos.flush();
            }
            shareUri = resolveFileProviderUri(activity, out);
        } catch (Throwable t) {
            e(activity, "shareLog FileProvider export failed", t);
        }

        // Fallback: create a real MediaStore Downloads .txt URI if FileProvider is unavailable
        if (shareUri == null && Build.VERSION.SDK_INT >= 29) {
            try {
                ContentResolver cr = activity.getContentResolver();
                ContentValues cv = new ContentValues();
                cv.put(MediaStore.Downloads.DISPLAY_NAME, fileName);
                cv.put(MediaStore.Downloads.MIME_TYPE, "text/plain");
                cv.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/" + DEFAULT_LOG_EXPORT_SUBDIR);
                Uri uri = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
                if (uri != null) {
                    try (OutputStream os = cr.openOutputStream(uri)) {
                        if (os != null) {
                            os.write(bytes);
                            os.flush();
                            shareUri = uri;
                        }
                    }
                }
            } catch (Throwable t) {
                e(activity, "shareLog MediaStore fallback failed", t);
            }
        }

        if (shareUri == null) {
            android.widget.Toast.makeText(
                activity,
                VortexGramLocales.t(activity, "log_share_err"),
                android.widget.Toast.LENGTH_LONG
            ).show();
            return;
        }

        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("text/plain");
        send.putExtra(Intent.EXTRA_STREAM, shareUri);
        send.putExtra(Intent.EXTRA_SUBJECT, fileName);
        send.setClipData(ClipData.newRawUri(fileName, shareUri));
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        activity.startActivity(Intent.createChooser(send, VortexGramLocales.t(activity, "log_share")));
    }

    public static void recordAntiDeleteBlocked(Context ctx, long channelKey, int count, String sampleIds) {
        if (ctx == null || count <= 0) return;
        antiDeleteKeptTotal.addAndGet(count);
        long now = SystemClock.elapsedRealtime();
        String logLine = null;
        synchronized (ANTI_DELETE_LOG_LOCK) {
            AntiDeleteChannelBucket b = antiDeleteBuckets.get(channelKey);
            if (b == null) {
                if (antiDeleteBuckets.size() >= ANTI_DELETE_MAX_BUCKETS) {
                    antiDeleteBuckets.clear();
                }
                b = new AntiDeleteChannelBucket();
                antiDeleteBuckets.put(channelKey, b);
            }
            if (b.totalEvents == 0) {
                b.totalEvents = 1;
                b.totalMessages = count;
                b.lastLogElapsedMs = now;
                b.lastSampleIds = sampleIds;
                logLine = "Anti-Delete kept " + count + " message(s) (channelKey=" + channelKey + ", ids=" + sampleIds + ")";
            } else if (now - b.lastLogElapsedMs < ANTI_DELETE_THROTTLE_WINDOW_MS) {
                b.suppressedEvents++;
                b.suppressedMessages += count;
                b.totalEvents++;
                b.totalMessages += count;
                b.lastSampleIds = sampleIds;
            } else {
                int supEv = b.suppressedEvents;
                int supMsg = b.suppressedMessages;
                b.suppressedEvents = 0;
                b.suppressedMessages = 0;
                b.totalEvents++;
                b.totalMessages += count;
                b.lastLogElapsedMs = now;
                b.lastSampleIds = sampleIds;
                if (supEv > 0) {
                    logLine = "Anti-Delete kept " + count + " message(s) + " + supMsg
                        + " in " + supEv + " throttled update(s) (channelKey=" + channelKey
                        + ", lastIds=" + sampleIds + ", sessionTotal=" + b.totalMessages + ")";
                } else {
                    logLine = "Anti-Delete kept " + count + " message(s) (channelKey=" + channelKey
                        + ", ids=" + sampleIds + ", sessionTotal=" + b.totalMessages + ")";
                }
            }
        }
        if (logLine != null) {
            i(ctx, logLine);
        }
    }

    private static void flushPendingAntiDeleteSummaries(Context ctx) {
        if (ctx == null) return;
        java.util.ArrayList<String> lines = null;
        long now = SystemClock.elapsedRealtime();
        synchronized (ANTI_DELETE_LOG_LOCK) {
            for (Map.Entry<Long, AntiDeleteChannelBucket> e : antiDeleteBuckets.entrySet()) {
                AntiDeleteChannelBucket b = e.getValue();
                if (b != null && b.suppressedEvents > 0) {
                    if (lines == null) lines = new java.util.ArrayList<>();
                    lines.add("Anti-Delete summary: +" + b.suppressedMessages + " message(s) in "
                        + b.suppressedEvents + " throttled update(s) (channelKey=" + e.getKey()
                        + ", lastIds=" + b.lastSampleIds + ", sessionTotal=" + b.totalMessages + ")");
                    b.suppressedEvents = 0;
                    b.suppressedMessages = 0;
                    b.lastLogElapsedMs = now;
                }
            }
        }
        if (lines != null) {
            for (String line : lines) {
                i(ctx, line);
            }
        }
    }

    public static void recordAntiDeleteMarked(Context ctx, long channelKey, int msgId) {
        int n = antiDeleteMarkedCount.incrementAndGet();
        if (n <= 10 || n % 10 == 0) {
            i(ctx, "Anti-Delete UI marked deleted message (channelKey=" + channelKey + ", msgId=" + msgId + ", total=" + n + ")");
        }
    }

    public static void recordPushRegistration(int pushType, String token) {
        Context ctx = VortexGramPrefs.getAppContext();
        String typeName = pushType == 2 ? "FCM" : (pushType == 13 ? "HCM" : ("type=" + pushType));
        lastPushTransport = typeName;
        int n = pushRegCount.incrementAndGet();
        if (token == null || token.trim().isEmpty()) {
            lastPushTokenStatus = "EMPTY";
            recordAnomaly(ctx, "Push registration returned EMPTY token (" + typeName + ", attempt=" + n + ") -> Telegram will rely on built-in NotificationsService");
        } else {
            lastPushTokenStatus = "ok(" + token.length() + ")";
            i(ctx, "Push registered (" + typeName + ", token_len=" + token.length() + ", total_regs=" + n + ")");
        }
    }

    public static void recordPushReceived(int pushType, long sentTimeMs) {
        Context ctx = VortexGramPrefs.getAppContext();
        String typeName = pushType == 2 ? "FCM" : "HCM";
        int total = (pushType == 2) ? fcmPushCount.incrementAndGet() : hcmPushCount.incrementAndGet();
        long latency = (sentTimeMs > 0L) ? Math.max(0L, System.currentTimeMillis() - sentTimeMs) : -1L;
        lastPushLatencyMs = latency;
        if (total <= 10 || total % 10 == 0) {
            i(ctx, "Push received via " + typeName + " (total=" + total
                + (latency >= 0L ? ", latency=" + latency + "ms" : "") + ")");
        }
    }

    public static void recordNativePushServiceEvent(boolean created) {
        Context ctx = VortexGramPrefs.getAppContext();
        if (created) {
            int n = nativeServiceStarts.incrementAndGet();
            i(ctx, "Built-in NotificationsService started (count=" + n + ", pushToken=" + lastPushTokenStatus + ")");
        } else {
            int n = nativeServiceDestroys.incrementAndGet();
            d(ctx, "Built-in NotificationsService destroyed/restarting (count=" + n + ")");
            if (n == 3 || (n > 3 && n % 5 == 0)) {
                recordAnomaly(ctx, "Built-in NotificationsService restarted " + n + " times in one session");
            }
        }
    }

    public static void recordKeepAliveWakeup() {
        Context ctx = VortexGramPrefs.getAppContext();
        int n = keepAliveWakeups.incrementAndGet();
        if (n <= 5 || n % 10 == 0) {
            d(ctx, "KeepAliveJob background wakeup (count=" + n + ")");
        }
    }

    public static void recordPasskeyError(Object errorObj) {
        Context ctx = VortexGramPrefs.getAppContext();
        String cls = errorObj != null ? errorObj.getClass().getName() : "null";
        String msg = errorObj != null ? String.valueOf(errorObj) : "null";
        recordAnomaly(ctx, "Passkey login failed: " + cls + " -> " + msg);
    }

    public static void recordMsgMenuOpened() {
        msgMenuOpened.incrementAndGet();
    }

    public static void recordMsgMenuInjected(int count) {
        msgMenuInjected.addAndGet(count);
    }

    public static void recordMsgMenuCopyPart() {
        msgMenuCopyPart.incrementAndGet();
    }

    public static void recordMsgMenuCopyPhoto() {
        msgMenuCopyPhoto.incrementAndGet();
    }

    public static void recordMsgMenuDetails() {
        msgMenuDetails.incrementAndGet();
    }

    public static void recordMsgMenuCoverSave() {
        msgMenuCoverSave.incrementAndGet();
    }

    public static void recordMsgMenuJson() {
        msgMenuJson.incrementAndGet();
    }

    public static void recordMsgMenuRepeat() {
        msgMenuRepeat.incrementAndGet();
    }

    public static void recordMsgMenuReplyPm() {
        msgMenuReplyPm.incrementAndGet();
    }

    public static void recordMsgMenuBookmark() {
        msgMenuBookmark.incrementAndGet();
    }

    public static void recordDisablePullToArchiveActive(Context ctx) {
        if (!loggedDisablePullToArchive) {
            loggedDisablePullToArchive = true;
            i(ctx, "Disable pull-to-archive hook active");
        }
    }

    public static void recordDisableNextTopicActive(Context ctx) {
        if (!loggedDisableNextTopic) {
            loggedDisableNextTopic = true;
            i(ctx, "Disable auto-jump to next topic hook active");
        }
    }
}
