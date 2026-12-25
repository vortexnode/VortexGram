package dev.vortexnode.vortexgram.extension;

import android.app.Activity;
import android.app.Application;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.SystemClock;
import android.provider.MediaStore;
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
import java.util.Locale;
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

    private VortexGramLogManager() {}

    public static void init(Context ctx) {
        if (ctx == null) return;
        Context app = ctx.getApplicationContext();
        processStartElapsed = SystemClock.elapsedRealtime();
        installCrashHandler(app);
        installLifecycleMonitor(app);
        i(app, "=== VortexGram startup ===");
        i(app, buildDeviceHeader(app));
        i(app, buildPrefsSnapshot(app));
        i(app, buildTelemetrySnapshot(app));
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
            + " | hide_stories=" + VortexGramPrefs.isHideStories(ctx)
            + " | exact_counters=" + VortexGramPrefs.isExactCounters(ctx)
            + " | show_seconds=" + VortexGramPrefs.isShowSeconds(ctx)
            + " | hide_phone=" + VortexGramPrefs.isHidePhoneNumber(ctx)
            + " | auto_expand_quotes=" + VortexGramPrefs.isAutoExpandQuotes(ctx)
            + " | amoled=" + VortexGramPrefs.isAmoledBlack(ctx)
            + " | disable_chat_swipe=" + VortexGramPrefs.isDisableChatSwipe(ctx)
            + " | disable_next_channel=" + VortexGramPrefs.isDisableNextChannel(ctx)
            + " | forward_no_author=" + VortexGramPrefs.isForwardNoAuthor(ctx)
            + " | rear_camera_video_notes=" + VortexGramPrefs.isRearCameraVideoNotes(ctx)
            + " | original_filename=" + VortexGramPrefs.isOriginalFilename(ctx)
            + " | voice_in_full_player=" + VortexGramPrefs.isVoiceInFullPlayer(ctx)
            + " | faster_downloads=" + VortexGramPrefs.isFasterDownloads(ctx)
            + " | disable_double_tap=" + VortexGramPrefs.isDisableDoubleTapReaction(ctx)
            + " | disable_auto_next_voice=" + VortexGramPrefs.isDisableAutoNextVoice(ctx)
            + " | disable_screenshot_notice=" + VortexGramPrefs.isDisableScreenshotNotification(ctx)
            + " | clean_url_trackers=" + VortexGramPrefs.isCleanUrlTrackers(ctx)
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
                    foregroundStartElapsed = SystemClock.elapsedRealtime();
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
        long uptimeSec = Math.max(0L, (SystemClock.elapsedRealtime() - processStartElapsed) / 1000L);
        long fgSec = totalForegroundMs;
        if (foregroundStartElapsed > 0L) {
            fgSec += Math.max(0L, SystemClock.elapsedRealtime() - foregroundStartElapsed);
        }
        fgSec /= 1000L;
        int threads = Thread.activeCount();
        return "Telemetry: uptime=" + uptimeSec + "s"
            + " | fg=" + fgSec + "s"
            + " | transitions(fg/bg)=" + fgTransitions.get() + "/" + bgTransitions.get()
            + " | ram=" + usedMb + "/" + maxMb + "MB"
            + " | threads=" + threads
            + " | blocked(ads/analytics/updates/upsells/stories)="
            + adsBlocked.get() + "/" + analyticsBlocked.get() + "/" + updatesBlocked.get() + "/" + upsellsBlocked.get() + "/" + storiesHidden.get();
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
            + " | Locale=" + Locale.getDefault().toLanguageTag();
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
        Log.w(TAG, msg);
        appendRaw(ctx, "W", msg);
    }

    public static void e(Context ctx, String msg, Throwable t) {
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

    public static String exportLogToDownloads(Context ctx) {
        String fileName = "vortexgram-log-" + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date()) + ".txt";
        String content = readFullLog(ctx);
        byte[] bytes = content.getBytes(StandardCharsets.UTF_8);

        if (Build.VERSION.SDK_INT >= 29) {
            try {
                ContentResolver cr = ctx.getContentResolver();
                ContentValues cv = new ContentValues();
                cv.put(MediaStore.Downloads.DISPLAY_NAME, fileName);
                cv.put(MediaStore.Downloads.MIME_TYPE, "text/plain");
                cv.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/VortexGram-logs");
                Uri uri = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
                if (uri != null) {
                    try (OutputStream os = cr.openOutputStream(uri)) {
                        if (os != null) {
                            os.write(bytes);
                            os.flush();
                            return "Download/VortexGram-logs/" + fileName;
                        }
                    }
                }
            } catch (Throwable t) {
                e(ctx, "MediaStore export failed", t);
            }
        }

        try {
            File dl = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "VortexGram-logs");
            if (!dl.exists()) dl.mkdirs();
            File out = new File(dl, fileName);
            try (FileOutputStream fos = new FileOutputStream(out)) {
                fos.write(bytes);
            }
            return out.getAbsolutePath();
        } catch (Throwable t) {
            e(ctx, "Legacy export failed", t);
            return null;
        }
    }

    public static void shareLog(Activity activity) {
        String content = readFullLog(activity);
        if (content.length() > 80000) {
            content = content.substring(content.length() - 80000);
        }
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("text/plain");
        send.putExtra(Intent.EXTRA_SUBJECT, "VortexGram Diagnostic Log");
        send.putExtra(Intent.EXTRA_TEXT, content);
        activity.startActivity(Intent.createChooser(send, VortexGramLocales.t(activity, "log_share")));
    }

    public static void recordAntiDeleteBlocked(Context ctx, long channelKey, int count) {
        if (ctx == null || count <= 0) return;
        i(ctx, "Anti-Delete kept " + count + " message(s) (channelKey=" + channelKey + ")");
    }
}
