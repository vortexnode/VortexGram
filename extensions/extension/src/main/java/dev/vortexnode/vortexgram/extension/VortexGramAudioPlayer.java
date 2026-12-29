package dev.vortexnode.vortexgram.extension;

import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Audio player enhancements (Stage 4.1):
 *  - Native Telegram-themed BottomSheet dialogs (Sleep Timer, Custom Time, Synced Lyrics, Manual Search)
 *  - Live dynamic Sleep Timer button inside AudioPlayerAlert next to album cover
 *  - Sleep Timer (15/30/45/60 min, End of Track, Custom minutes) with 5s smooth fade-out
 *    that stays active across pauses until completed, turned off, or playback is closed
 *  - Synced & Plain Lyrics via LRCLIB (lrclib.net) with smart multi-segment YouTube/Telegram tag
 *    cleaning, /api/get -> /api/search fallback, manual search picker, copy, and local LRU disk cache.
 */
public final class VortexGramAudioPlayer {

    private static final String LRCLIB_UA = "VortexGram/0.1.0 (https://github.com/vortexnode/VortexGram)";
    private static final int MAX_CACHE_FILES = 100;
    private static final long FADE_OUT_MS = 5000L;
    private static final String TAG_SLEEP_BADGE = "vg_sleep_timer_btn";

    // Structural bridge populated by MediaAndAudioEnhancerPatch
    private static volatile String bridgeStatus = "none";
    private static volatile String mcGetInstanceName = "";
    private static volatile String mcPauseMessageName = "";
    private static volatile String mcPlayingMsgFieldName = "";
    private static volatile String mcAudioPlayerFieldName = "";
    private static volatile String mcIsPausedMethodName = "";
    private static volatile String mcGetCurPosMethodName = "";
    private static volatile String vpSetVolumeMethodName = "";
    private static volatile String msgOwnerFieldName = "";
    private static volatile String ioAddDrawableMethodName = "";
    private static volatile String ioAddGapMethodName = "";
    private static volatile String ioThemeClassName = "";
    private static volatile String ioThemeIconKeyField = "";
    private static volatile String ioThemeTextKeyField = "";
    private static volatile String alertDurationFieldName = "";

    private static volatile boolean reflectionInit = false;
    private static Method mMcGetInstance;
    private static Method mMcPauseMessage;
    private static Field fMcPlayingMsg;
    private static Field fMcAudioPlayer;
    private static Method mMcIsPaused;
    private static Method mMcGetCurPos;
    private static Method mVpSetVolume;
    private static Field fMsgOwner;
    private static Field fAlertDurationView;
    private static Method mIoAddDrawable;
    private static Method mIoAddGap;
    private static int cachedThemeIconKey = 0;
    private static int cachedThemeTextKey = 0;
    private static boolean themeKeysResolved = false;

    // Sleep timer state
    private static final Handler mainHandler = new Handler(Looper.getMainLooper());
    private static final ExecutorService netExecutor = Executors.newFixedThreadPool(2);
    private static volatile boolean sleepTimerActive = false;
    private static volatile boolean sleepEndOfTrack = false;
    private static volatile long sleepEndUptimeMs = 0L;
    private static volatile String sleepInitialTrackKey = "";
    private static volatile boolean sleepFadeApplied = false;
    private static final long LYRICS_BASE_LEAD_MS = 350L;
    private static Runnable sleepTickRunnable = null;
    private static WeakReference<TextView> sleepDialogStatusRef = null;

    // Live player badge references (weak to prevent any AudioPlayerAlert leak)
    private static WeakReference<LinearLayout> playerBadgeRootRef = null;
    private static WeakReference<ImageView> playerBadgeIconRef = null;
    private static WeakReference<TextView> playerBadgeTextRef = null;

    private static final Pattern LRC_LINE_PATTERN = Pattern.compile("\\[(\\d{1,2}):(\\d{2})(?:\\.(\\d{1,3}))?\\]");

    private VortexGramAudioPlayer() {}

    public static void registerAudioPlayerBridge(String packed) {
        if (packed == null || packed.isEmpty()) return;
        String[] parts = packed.split("\\|", -1);
        if (parts.length >= 14) {
            bridgeStatus = parts[0];
            mcGetInstanceName = parts[1];
            mcPauseMessageName = parts[2];
            mcPlayingMsgFieldName = parts[3];
            mcAudioPlayerFieldName = parts[4];
            mcIsPausedMethodName = parts[5];
            mcGetCurPosMethodName = parts[6];
            vpSetVolumeMethodName = parts[7];
            msgOwnerFieldName = parts[8];
            ioAddDrawableMethodName = parts[9];
            ioAddGapMethodName = parts[10];
            ioThemeClassName = parts[11];
            ioThemeIconKeyField = parts[12];
            ioThemeTextKeyField = parts[13];
            if (parts.length >= 15) {
                alertDurationFieldName = parts[14];
            }
            reflectionInit = false;
            themeKeysResolved = false;
            fAlertDurationView = null;
        }
        Context ctx = VortexGramPrefs.getAppContext();
        if (ctx != null) {
            VortexGramLogManager.i(ctx, "[AudioPlayer] bridge=" + bridgeStatus);
        }
    }

    public static String getBridgeStatus() {
        return bridgeStatus;
    }

    private static void ensureReflection(Object sampleMsgObj, Object sampleItemOptions) {
        if (sampleItemOptions != null) {
            if (mIoAddDrawable == null && !ioAddDrawableMethodName.isEmpty()) {
                try {
                    mIoAddDrawable = sampleItemOptions.getClass().getDeclaredMethod(
                        ioAddDrawableMethodName,
                        int.class, Drawable.class, CharSequence.class, String.class, int.class, int.class, Runnable.class
                    );
                    mIoAddDrawable.setAccessible(true);
                } catch (Throwable ignored) {}
            }
            if (mIoAddGap == null && !ioAddGapMethodName.isEmpty()) {
                try {
                    mIoAddGap = sampleItemOptions.getClass().getDeclaredMethod(ioAddGapMethodName);
                    mIoAddGap.setAccessible(true);
                } catch (Throwable ignored) {}
            }
        }
        if (!themeKeysResolved && !ioThemeClassName.isEmpty() && !ioThemeIconKeyField.isEmpty() && !ioThemeTextKeyField.isEmpty()) {
            try {
                Class<?> themeCls = Class.forName(ioThemeClassName);
                Field fIcon = themeCls.getDeclaredField(ioThemeIconKeyField);
                fIcon.setAccessible(true);
                cachedThemeIconKey = fIcon.getInt(null);
                Field fText = themeCls.getDeclaredField(ioThemeTextKeyField);
                fText.setAccessible(true);
                cachedThemeTextKey = fText.getInt(null);
                themeKeysResolved = true;
            } catch (Throwable ignored) {}
        }
        if (reflectionInit) {
            if (fMsgOwner == null && sampleMsgObj != null && !msgOwnerFieldName.isEmpty()) {
                try {
                    fMsgOwner = sampleMsgObj.getClass().getDeclaredField(msgOwnerFieldName);
                    fMsgOwner.setAccessible(true);
                } catch (Throwable ignored) {}
            }
            return;
        }
        try {
            Class<?> mcClass = Class.forName("org.telegram.messenger.MediaController");
            if (!mcGetInstanceName.isEmpty()) {
                mMcGetInstance = mcClass.getDeclaredMethod(mcGetInstanceName);
                mMcGetInstance.setAccessible(true);
            }
            if (!mcPlayingMsgFieldName.isEmpty()) {
                fMcPlayingMsg = mcClass.getDeclaredField(mcPlayingMsgFieldName);
                fMcPlayingMsg.setAccessible(true);
            }
            if (!mcAudioPlayerFieldName.isEmpty()) {
                fMcAudioPlayer = mcClass.getDeclaredField(mcAudioPlayerFieldName);
                fMcAudioPlayer.setAccessible(true);
            }
            if (!mcIsPausedMethodName.isEmpty()) {
                mMcIsPaused = mcClass.getDeclaredMethod(mcIsPausedMethodName);
                mMcIsPaused.setAccessible(true);
            }
            if (!mcPauseMessageName.isEmpty()) {
                for (Method m : mcClass.getDeclaredMethods()) {
                    if (m.getName().equals(mcPauseMessageName)
                        && m.getParameterTypes().length == 2
                        && m.getParameterTypes()[1] == boolean.class) {
                        mMcPauseMessage = m;
                        mMcPauseMessage.setAccessible(true);
                        break;
                    }
                }
            }
            if (!mcGetCurPosMethodName.isEmpty()) {
                for (Method m : mcClass.getDeclaredMethods()) {
                    if (m.getName().equals(mcGetCurPosMethodName)
                        && m.getParameterTypes().length == 1
                        && m.getReturnType() == long.class) {
                        mMcGetCurPos = m;
                        mMcGetCurPos.setAccessible(true);
                        break;
                    }
                }
            }
            if (sampleMsgObj != null && !msgOwnerFieldName.isEmpty()) {
                fMsgOwner = sampleMsgObj.getClass().getDeclaredField(msgOwnerFieldName);
                fMsgOwner.setAccessible(true);
            }
            reflectionInit = true;
        } catch (Throwable t) {
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx != null) {
                VortexGramLogManager.e(ctx, "[AudioPlayer] reflection init failed", t);
            }
        }
    }

    // -------------------------------------------------------------------------
    // AudioPlayerAlert.<init> live Sleep Timer badge hook
    // -------------------------------------------------------------------------

    public static void onAudioPlayerCreated(Object alertObj) {
        if (alertObj == null || alertDurationFieldName.isEmpty()) return;
        try {
            final Context ctx = extractContext(alertObj);
            if (ctx == null) return;
            VortexGramPrefs.init(ctx);
            if (!VortexGramPrefs.isAudioSleepTimer(ctx)) return;

            if (fAlertDurationView == null) {
                fAlertDurationView = alertObj.getClass().getDeclaredField(alertDurationFieldName);
                fAlertDurationView.setAccessible(true);
            }
            Object durObj = fAlertDurationView.get(alertObj);
            if (!(durObj instanceof View)) return;
            View durView = (View) durObj;
            if (!(durView.getParent() instanceof ViewGroup)) return;
            ViewGroup parent = (ViewGroup) durView.getParent();

            View existing = parent.findViewWithTag(TAG_SLEEP_BADGE);
            if (existing != null) {
                parent.removeView(existing);
            }

            LinearLayout badge = new LinearLayout(ctx);
            badge.setTag(TAG_SLEEP_BADGE);
            badge.setOrientation(LinearLayout.HORIZONTAL);
            badge.setGravity(Gravity.CENTER_VERTICAL);
            badge.setClickable(true);
            badge.setFocusable(true);
            badge.setContentDescription(VortexGramLocales.t(ctx, "audio_sleep_timer_menu"));

            ImageView iconView = new ImageView(ctx);
            iconView.setScaleType(ImageView.ScaleType.FIT_CENTER);
            int iconSize = dp(ctx, 17);
            badge.addView(iconView, new LinearLayout.LayoutParams(iconSize, iconSize));

            TextView timerText = new TextView(ctx);
            timerText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
            timerText.setTypeface(Typeface.DEFAULT_BOLD);
            timerText.setSingleLine(true);
            timerText.setIncludeFontPadding(false);
            LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tLp.leftMargin = dp(ctx, 6);
            badge.addView(timerText, tLp);

            badge.setOnClickListener(v -> showSleepTimerDialog(ctx));

            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                dp(ctx, 30),
                Gravity.TOP | Gravity.RIGHT
            );
            lp.topMargin = dp(ctx, 40);
            lp.rightMargin = dp(ctx, 78);
            parent.addView(badge, lp);

            playerBadgeRootRef = new WeakReference<>(badge);
            playerBadgeIconRef = new WeakReference<>(iconView);
            playerBadgeTextRef = new WeakReference<>(timerText);

            updatePlayerTimerBadge(ctx);
            VortexGramLogManager.i(ctx, "[AudioPlayer] Live sleep timer button attached");
        } catch (Throwable t) {
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx != null) VortexGramLogManager.e(ctx, "[AudioPlayer] onAudioPlayerCreated failed", t);
        }
    }

    private static void updatePlayerTimerBadge(Context ctx) {
        LinearLayout badge = playerBadgeRootRef != null ? playerBadgeRootRef.get() : null;
        ImageView iconView = playerBadgeIconRef != null ? playerBadgeIconRef.get() : null;
        TextView timerText = playerBadgeTextRef != null ? playerBadgeTextRef.get() : null;
        if (badge == null || iconView == null || timerText == null) return;
        Context c = badge.getContext() != null ? badge.getContext() : ctx;
        if (c == null) return;

        SheetPalette pal = SheetPalette.from(c);
        int idleFg = withAlpha(pal.text, pal.dark ? 225 : 210);
        int activeBg = pal.playerAccent;
        int activeFg = isLightColor(activeBg) ? 0xFF111418 : 0xFFFFFFFF;

        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(c, 15));

        if (sleepTimerActive) {
            bg.setColor(activeBg);
            badge.setPadding(dp(c, 11), 0, dp(c, 12), 0);
            iconView.setImageDrawable(createSleepTimerIcon(c, activeFg, 2.3f));
            timerText.setTextColor(activeFg);
            timerText.setText(formatSleepBadgeText(c));
            timerText.setVisibility(View.VISIBLE);
        } else {
            bg.setColor(pal.surface);
            bg.setStroke(Math.max(1, dp(c, 1)), withAlpha(pal.text, pal.dark ? 50 : 38));
            badge.setPadding(dp(c, 9), 0, dp(c, 9), 0);
            iconView.setImageDrawable(createSleepTimerIcon(c, idleFg, 2.3f));
            timerText.setVisibility(View.GONE);
        }

        GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        mask.setCornerRadius(dp(c, 15));
        int rippleCol = pal.dark ? 0x30FFFFFF : 0x20000000;
        badge.setBackground(new RippleDrawable(ColorStateList.valueOf(rippleCol), bg, mask));
    }

    private static String formatSleepBadgeText(Context ctx) {
        if (!sleepTimerActive) return "";
        if (sleepEndOfTrack) {
            return VortexGramLocales.t(ctx, "audio_sleep_end_of_track_short");
        }
        long remMs = Math.max(0L, sleepEndUptimeMs - SystemClock.elapsedRealtime());
        return formatCountdown(remMs);
    }

    // -------------------------------------------------------------------------
    // AudioPlayerAlert ItemOptions popup hook
    // -------------------------------------------------------------------------

    public static void onAudioPlayerOptionsMenu(Object alertObj, Object itemOptionsObj) {
        if (alertObj == null || itemOptionsObj == null) return;
        try {
            final Context ctx = extractContext(alertObj);
            if (ctx == null) return;
            VortexGramPrefs.init(ctx);
            boolean showSleep = VortexGramPrefs.isAudioSleepTimer(ctx);
            boolean showLyrics = VortexGramPrefs.isAudioLyrics(ctx);
            if (!showSleep && !showLyrics) return;

            ensureReflection(null, itemOptionsObj);
            if (mIoAddDrawable == null) {
                VortexGramLogManager.w(ctx, "[AudioPlayer] ItemOptions.addDrawable unresolved, skipping menu inject");
                return;
            }

            if (mIoAddGap != null) {
                try {
                    mIoAddGap.invoke(itemOptionsObj);
                } catch (Throwable ignored) {}
            }

            int iconColorKey = cachedThemeIconKey;
            int textColorKey = cachedThemeTextKey;

            if (showSleep) {
                String label = VortexGramLocales.t(ctx, "audio_sleep_timer_menu");
                String subtext = formatSleepMenuSubtext(ctx);
                Drawable icon = createSleepTimerIcon(ctx, Color.WHITE);
                Runnable action = () -> showSleepTimerDialog(ctx);
                mIoAddDrawable.invoke(itemOptionsObj, 0, icon, label, subtext, iconColorKey, textColorKey, action);
            }

            if (showLyrics) {
                String label = VortexGramLocales.t(ctx, "audio_lyrics_menu");
                Drawable icon = createLyricsIcon(ctx, Color.WHITE);
                Runnable action = () -> showLyricsDialog(ctx);
                mIoAddDrawable.invoke(itemOptionsObj, 0, icon, label, null, iconColorKey, textColorKey, action);
            }

            VortexGramLogManager.i(ctx, "[AudioPlayer] ItemOptions menu injected (sleep=" + showSleep
                + ", lyrics=" + showLyrics + ", themeKeys=" + themeKeysResolved + ")");
        } catch (Throwable t) {
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx != null) VortexGramLogManager.e(ctx, "[AudioPlayer] onAudioPlayerOptionsMenu failed", t);
        }
    }

    private static Context extractContext(Object alertObj) {
        if (alertObj instanceof Dialog) {
            return ((Dialog) alertObj).getContext();
        }
        return VortexGramPrefs.getAppContext();
    }

    private static String formatSleepMenuSubtext(Context ctx) {
        if (!sleepTimerActive) return null;
        if (sleepEndOfTrack) {
            return VortexGramLocales.t(ctx, "audio_sleep_end_of_track_short");
        }
        long remMs = Math.max(0L, sleepEndUptimeMs - SystemClock.elapsedRealtime());
        return formatCountdown(remMs);
    }

    private static String formatCountdown(long ms) {
        long totalSec = (ms + 999L) / 1000L;
        long h = totalSec / 3600L;
        long m = (totalSec % 3600L) / 60L;
        long s = totalSec % 60L;
        if (h > 0) {
            return String.format(Locale.US, "%d:%02d:%02d", h, m, s);
        }
        return String.format(Locale.US, "%02d:%02d", m, s);
    }

    // -------------------------------------------------------------------------
    // MediaController helpers
    // -------------------------------------------------------------------------

    private static Object getMediaController() {
        ensureReflection(null, null);
        if (mMcGetInstance == null) return null;
        try {
            return mMcGetInstance.invoke(null);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Object getPlayingMessageObject(Object mc) {
        if (mc == null || fMcPlayingMsg == null) return null;
        try {
            return fMcPlayingMsg.get(mc);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static boolean isMediaPaused(Object mc) {
        if (mc == null || mMcIsPaused == null) return false;
        try {
            Object res = mMcIsPaused.invoke(mc);
            return res instanceof Boolean && (Boolean) res;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static long getCurrentPositionMs(Object mc, Object msgObj) {
        if (mc == null || msgObj == null || mMcGetCurPos == null) return -1L;
        try {
            Object res = mMcGetCurPos.invoke(mc, msgObj);
            return res instanceof Long ? (Long) res : -1L;
        } catch (Throwable ignored) {
            return -1L;
        }
    }

    private static void setAudioPlayerVolume(Object mc, float volume) {
        if (mc == null || fMcAudioPlayer == null || vpSetVolumeMethodName.isEmpty()) return;
        try {
            Object player = fMcAudioPlayer.get(mc);
            if (player == null) return;
            if (mVpSetVolume == null) {
                mVpSetVolume = player.getClass().getDeclaredMethod(vpSetVolumeMethodName, float.class);
                mVpSetVolume.setAccessible(true);
            }
            mVpSetVolume.invoke(player, volume);
        } catch (Throwable ignored) {}
    }

    private static void pauseCurrentPlayback(Object mc, Object msgObj) {
        if (mc == null || msgObj == null || mMcPauseMessage == null) return;
        try {
            mMcPauseMessage.invoke(mc, msgObj, false);
        } catch (Throwable t) {
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx != null) VortexGramLogManager.e(ctx, "[AudioPlayer] pauseMessage failed", t);
        }
    }

    private static final class TrackMeta {
        String rawTitle = "";
        String rawArtist = "";
        String cleanTitle = "";
        String cleanArtist = "";
        int durationSec = 0;
        boolean isVoice = false;
        String trackKey = "";
    }

    private static TrackMeta extractTrackMeta(Object msgObj) {
        TrackMeta meta = new TrackMeta();
        if (msgObj == null) return meta;
        ensureReflection(msgObj, null);
        try {
            Object ownerObj = fMsgOwner != null ? fMsgOwner.get(msgObj) : null;
            if (ownerObj == null) return meta;
            int msgId = getIntField(ownerObj, "id", 0);
            long docId = 0L;
            String fileName = "";
            Object mediaObj = getObjField(ownerObj, "media");
            Object docObj = mediaObj != null ? getObjField(mediaObj, "document") : null;
            if (docObj != null) {
                docId = getLongField(docObj, "id", 0L);
                Object attrsObj = getObjField(docObj, "attributes");
                if (attrsObj instanceof List) {
                    List<?> attrs = (List<?>) attrsObj;
                    for (int i = 0; i < attrs.size(); i++) {
                        Object attr = attrs.get(i);
                        if (attr == null) continue;
                        String cn = attr.getClass().getName();
                        if (cn.endsWith("TL_documentAttributeAudio")) {
                            meta.isVoice = getBoolField(attr, "voice", false);
                            String t = getStrField(attr, "title");
                            if (!t.isEmpty()) meta.rawTitle = t;
                            String perf = getStrField(attr, "performer");
                            if (!perf.isEmpty()) meta.rawArtist = perf;
                            double dur = getDoubleField(attr, "duration", 0.0);
                            if (dur > 0) meta.durationSec = (int) Math.round(dur);
                        } else if (cn.endsWith("TL_documentAttributeFilename")) {
                            String fn = getStrField(attr, "file_name");
                            if (!fn.isEmpty()) fileName = fn;
                        }
                    }
                }
            }
            meta.trackKey = docId + "_" + msgId;

            String title = meta.rawTitle;
            String artist = meta.rawArtist;
            if (title.isEmpty() && !fileName.isEmpty()) {
                title = stripExtension(fileName);
                meta.rawTitle = title;
            }

            title = cleanTagNoise(title);
            artist = cleanTagNoise(artist);

            if (artist.isEmpty() && title.contains(" - ")) {
                int sep = title.indexOf(" - ");
                String left = title.substring(0, sep).trim();
                String right = title.substring(sep + 3).trim();
                if (!left.isEmpty() && !right.isEmpty()) {
                    artist = left;
                    title = right;
                }
            }
            meta.cleanTitle = title;
            meta.cleanArtist = artist;
        } catch (Throwable t) {
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx != null) VortexGramLogManager.e(ctx, "[AudioPlayer] extractTrackMeta failed", t);
        }
        return meta;
    }

    private static Object getObjField(Object obj, String name) {
        try { return obj.getClass().getField(name).get(obj); } catch (Throwable ignored) { return null; }
    }

    private static String getStrField(Object obj, String name) {
        Object v = getObjField(obj, name);
        return v instanceof String ? ((String) v).trim() : "";
    }

    private static int getIntField(Object obj, String name, int def) {
        try { return obj.getClass().getField(name).getInt(obj); } catch (Throwable ignored) { return def; }
    }

    private static long getLongField(Object obj, String name, long def) {
        try { return obj.getClass().getField(name).getLong(obj); } catch (Throwable ignored) { return def; }
    }

    private static boolean getBoolField(Object obj, String name, boolean def) {
        try { return obj.getClass().getField(name).getBoolean(obj); } catch (Throwable ignored) { return def; }
    }

    private static double getDoubleField(Object obj, String name, double def) {
        try { return obj.getClass().getField(name).getDouble(obj); } catch (Throwable ignored) { return def; }
    }

    private static String stripExtension(String name) {
        return name.replaceAll("(?i)\\.(mp3|flac|m4a|ogg|opus|wav|aac|wma)$", "").trim();
    }

    private static String cleanTagNoise(String raw) {
        if (raw == null || raw.isEmpty()) return "";
        String s = raw;
        s = s.replaceAll("https?://\\S+", " ");
        s = s.replaceAll("(?i)t\\.me/\\S+", " ");
        s = s.replaceAll("@[A-Za-z0-9_]{2,}", " ");
        s = s.replaceAll("(?i)\\[(320\\s*kbps|256\\s*kbps|128\\s*kbps|mp3|flac|hq|hd|official[^\\]]*)\\]", " ");
        s = s.replaceAll("(?i)\\((official\\s+(music\\s+)?(video|audio)|lyric\\s+video|lyrics|visualizer|explicit|hq|hd|audio)\\)", " ");
        s = s.replace('_', ' ');
        s = s.replaceAll("\\s{2,}", " ").trim();
        return s;
    }

    private static String stripParenthesesNoise(String raw) {
        if (raw == null || raw.isEmpty()) return "";
        String s = raw.replaceAll("\\([^)]*\\)", " ").replaceAll("\\[[^\\]]*\\]", " ");
        return s.replaceAll("\\s{2,}", " ").trim();
    }

    // -------------------------------------------------------------------------
    // Theme-aware Native BottomSheet Builder
    // -------------------------------------------------------------------------

    private static final class SheetPalette {
        final boolean dark;
        final int bg;
        final int surface;
        final int text;
        final int sub;
        final int dimLine;
        final int divider;
        final int accent;
        final int accentText;
        final int dangerBg;
        final int dangerText;
        final int handle;
        final int ripple;
        final int playerTime;
        final int playerAccent;

        private SheetPalette(
            boolean dark, int bg, int surface, int text, int sub, int dimLine,
            int divider, int accent, int accentText, int dangerBg, int dangerText,
            int handle, int ripple, int playerTime, int playerAccent
        ) {
            this.dark = dark;
            this.bg = bg;
            this.surface = surface;
            this.text = text;
            this.sub = sub;
            this.dimLine = dimLine;
            this.divider = divider;
            this.accent = accent;
            this.accentText = accentText;
            this.dangerBg = dangerBg;
            this.dangerText = dangerText;
            this.handle = handle;
            this.ripple = ripple;
            this.playerTime = playerTime;
            this.playerAccent = playerAccent;
        }

        static SheetPalette from(Context ctx) {
            boolean dark = VortexGramOneUi.isDark(ctx);
            int bg = VortexGramHooks.getTelegramThemeColor(ctx, "dialogBackground",
                dark ? 0xFF1C2026 : 0xFFFFFFFF);
            int surface = VortexGramHooks.getTelegramThemeColor(ctx, "dialogBackgroundGray",
                dark ? 0xFF262B34 : 0xFFF2F4F7);
            if (surface == bg) {
                surface = shiftBrightness(bg, dark ? 16 : -12);
            }
            int text = VortexGramHooks.getTelegramThemeColor(ctx, "dialogTextBlack",
                dark ? 0xFFF2F4F8 : 0xFF14181F);
            int sub = VortexGramHooks.getTelegramThemeColor(ctx, "dialogTextGray3",
                dark ? 0xFF9AA3B2 : 0xFF6B7785);
            int dimLine = withAlpha(text, dark ? 140 : 125);
            int divider = VortexGramHooks.getTelegramThemeColor(ctx, "divider",
                dark ? 0xFF2A303B : 0xFFE6EAF0);
            int accent = VortexGramHooks.getTelegramThemeColor(ctx, "featuredStickers_addButton",
                dark ? 0xFF52A8E8 : 0xFF2481CC);
            int accentText = isLightColor(accent) ? 0xFF111418 : 0xFFFFFFFF;
            int dangerBg = dark ? 0xFF3A2328 : 0xFFFDE8EC;
            int dangerText = dark ? 0xFFFF7B89 : 0xFFC62828;
            int handle = withAlpha(sub, 95);
            int ripple = dark ? 0x26FFFFFF : 0x18000000;
            int playerTime = VortexGramHooks.getTelegramThemeColor(ctx, "player_time", sub);
            int playerAccent = VortexGramHooks.getTelegramThemeColor(ctx, "player_progress", accent);
            return new SheetPalette(dark, bg, surface, text, sub, dimLine, divider,
                accent, accentText, dangerBg, dangerText, handle, ripple, playerTime, playerAccent);
        }
    }

    private static LinearLayout createSheetRoot(Context ctx, SheetPalette pal, int horizontalPadDp, int bottomPadDp) {
        final int padH = dp(ctx, horizontalPadDp);
        final int padTop = dp(ctx, 10);
        final int basePadBottom = dp(ctx, bottomPadDp);

        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(padH, padTop, padH, basePadBottom);

        float r = dp(ctx, 24);
        GradientDrawable rootBg = new GradientDrawable();
        rootBg.setColor(pal.bg);
        rootBg.setCornerRadii(new float[] { r, r, r, r, 0f, 0f, 0f, 0f });
        root.setBackground(rootBg);

        if (Build.VERSION.SDK_INT >= 20) {
            root.setOnApplyWindowInsetsListener((v, insets) -> {
                int navBottom = 0;
                if (Build.VERSION.SDK_INT >= 30) {
                    navBottom = insets.getInsets(WindowInsets.Type.navigationBars()).bottom;
                } else {
                    navBottom = insets.getSystemWindowInsetBottom();
                }
                v.setPadding(padH, padTop, padH, basePadBottom + navBottom);
                return insets;
            });
        }

        // Top drag handle bar
        View handle = new View(ctx);
        GradientDrawable hBg = new GradientDrawable();
        hBg.setColor(pal.handle);
        hBg.setCornerRadius(dp(ctx, 2));
        handle.setBackground(hBg);
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(dp(ctx, 36), dp(ctx, 4));
        hLp.gravity = Gravity.CENTER_HORIZONTAL;
        hLp.bottomMargin = dp(ctx, 14);
        root.addView(handle, hLp);

        return root;
    }

    private static Dialog createBottomSheetDialog(Context ctx, View contentView, boolean withIme) {
        Dialog dialog = new Dialog(ctx);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(contentView);
        dialog.setCancelable(true);
        dialog.setCanceledOnTouchOutside(true);

        Window w = dialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.getDecorView().setPadding(0, 0, 0, 0);
            WindowManager.LayoutParams lp = w.getAttributes();
            int screenW = ctx.getResources().getDisplayMetrics().widthPixels;
            int maxW = dp(ctx, 540);
            lp.width = Math.min(screenW, maxW);
            lp.height = WindowManager.LayoutParams.WRAP_CONTENT;
            lp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
            lp.dimAmount = 0.48f;
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setAttributes(lp);
            w.setWindowAnimations(android.R.style.Animation_InputMethod);
            if (withIme) {
                w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE
                    | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            }
        }
        return dialog;
    }

    // -------------------------------------------------------------------------
    // Sleep Timer UI & Engine
    // -------------------------------------------------------------------------

    public static void showSleepTimerDialog(Context ctx) {
        if (ctx == null) return;
        SheetPalette pal = SheetPalette.from(ctx);

        LinearLayout root = createSheetRoot(ctx, pal, 20, 20);

        // Header row: icon + title + status
        LinearLayout headerRow = new LinearLayout(ctx);
        headerRow.setOrientation(LinearLayout.HORIZONTAL);
        headerRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams hdrLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hdrLp.bottomMargin = dp(ctx, 16);
        root.addView(headerRow, hdrLp);

        FrameLayout iconBadge = new FrameLayout(ctx);
        GradientDrawable ibBg = new GradientDrawable();
        ibBg.setColor(withAlpha(pal.accent, 30));
        ibBg.setCornerRadius(dp(ctx, 12));
        iconBadge.setBackground(ibBg);
        ImageView iv = new ImageView(ctx);
        iv.setImageDrawable(createSleepTimerIcon(ctx, pal.accent));
        FrameLayout.LayoutParams ivLp = new FrameLayout.LayoutParams(dp(ctx, 20), dp(ctx, 20), Gravity.CENTER);
        iconBadge.addView(iv, ivLp);
        LinearLayout.LayoutParams ibLp = new LinearLayout.LayoutParams(dp(ctx, 40), dp(ctx, 40));
        ibLp.rightMargin = dp(ctx, 12);
        headerRow.addView(iconBadge, ibLp);

        LinearLayout titleCol = new LinearLayout(ctx);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        headerRow.addView(titleCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView titleView = new TextView(ctx);
        titleView.setText(VortexGramLocales.t(ctx, "audio_sleep_timer_menu"));
        titleView.setTextColor(pal.text);
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
        titleView.setTypeface(Typeface.DEFAULT_BOLD);
        titleCol.addView(titleView);

        TextView statusView = new TextView(ctx);
        statusView.setTextColor(sleepTimerActive ? pal.accent : pal.sub);
        statusView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        statusView.setPadding(0, dp(ctx, 2), 0, 0);
        statusView.setText(buildSleepStatusText(ctx));
        titleCol.addView(statusView);
        sleepDialogStatusRef = new WeakReference<>(statusView);

        final Dialog dialog = createBottomSheetDialog(ctx, root, false);

        // Preset buttons grid (2 columns: 15m, 30m / 45m, 60m)
        int[][] rows = new int[][] { {15, 30}, {45, 60} };
        for (int[] rowMins : rows) {
            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.bottomMargin = dp(ctx, 10);
            root.addView(row, rlp);

            for (int i = 0; i < rowMins.length; i++) {
                final int mins = rowMins[i];
                TextView btn = buildSheetButton(ctx,
                    mins + " " + VortexGramLocales.t(ctx, "audio_sleep_min_short"),
                    pal.surface, pal.text, pal.ripple, 14);
                LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                    0, dp(ctx, 48), 1f);
                if (i == 0) blp.rightMargin = dp(ctx, 10);
                btn.setOnClickListener(v -> {
                    startSleepTimerMinutes(ctx, mins);
                    dialog.dismiss();
                });
                row.addView(btn, blp);
            }
        }

        // End of track button
        TextView endTrackBtn = buildSheetButton(ctx,
            VortexGramLocales.t(ctx, "audio_sleep_end_of_track"),
            pal.surface, pal.text, pal.ripple, 14);
        LinearLayout.LayoutParams etLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 48));
        etLp.bottomMargin = dp(ctx, 10);
        endTrackBtn.setOnClickListener(v -> {
            startSleepTimerEndOfTrack(ctx);
            dialog.dismiss();
        });
        root.addView(endTrackBtn, etLp);

        // Custom minutes button
        TextView customBtn = buildSheetButton(ctx,
            VortexGramLocales.t(ctx, "audio_sleep_custom"),
            pal.surface, pal.text, pal.ripple, 14);
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 48));
        cLp.bottomMargin = dp(ctx, 14);
        customBtn.setOnClickListener(v -> {
            dialog.dismiss();
            showCustomSleepTimerDialog(ctx);
        });
        root.addView(customBtn, cLp);

        // Bottom row: Turn off (if active) + Close
        LinearLayout bottomRow = new LinearLayout(ctx);
        bottomRow.setOrientation(LinearLayout.HORIZONTAL);
        root.addView(bottomRow, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        if (sleepTimerActive) {
            TextView offBtn = buildSheetButton(ctx,
                VortexGramLocales.t(ctx, "audio_sleep_turn_off"),
                pal.dangerBg, pal.dangerText, pal.ripple, 14);
            LinearLayout.LayoutParams offLp = new LinearLayout.LayoutParams(0, dp(ctx, 48), 1f);
            offLp.rightMargin = dp(ctx, 10);
            offBtn.setOnClickListener(v -> {
                cancelSleepTimer(ctx, true, "user");
                dialog.dismiss();
            });
            bottomRow.addView(offBtn, offLp);
        }

        TextView closeBtn = buildSheetButton(ctx,
            VortexGramLocales.t(ctx, "btn_close"),
            pal.accent, pal.accentText, pal.ripple, 14);
        LinearLayout.LayoutParams closeLp = new LinearLayout.LayoutParams(0, dp(ctx, 48), 1f);
        closeBtn.setOnClickListener(v -> dialog.dismiss());
        bottomRow.addView(closeBtn, closeLp);

        dialog.setOnDismissListener(d -> sleepDialogStatusRef = null);
        dialog.show();
    }

    private static void showCustomSleepTimerDialog(Context ctx) {
        SheetPalette pal = SheetPalette.from(ctx);

        LinearLayout root = createSheetRoot(ctx, pal, 20, 20);

        TextView titleView = new TextView(ctx);
        titleView.setText(VortexGramLocales.t(ctx, "audio_sleep_custom"));
        titleView.setTextColor(pal.text);
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
        titleView.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(titleView);

        EditText input = new EditText(ctx);
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        input.setImeOptions(EditorInfo.IME_ACTION_DONE);
        input.setSingleLine(true);
        input.setHint(VortexGramLocales.t(ctx, "audio_sleep_custom_hint"));
        input.setHintTextColor(pal.sub);
        input.setTextColor(pal.text);
        input.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        input.setPadding(dp(ctx, 16), dp(ctx, 14), dp(ctx, 16), dp(ctx, 14));
        GradientDrawable inBg = new GradientDrawable();
        inBg.setColor(pal.surface);
        inBg.setCornerRadius(dp(ctx, 14));
        inBg.setStroke(Math.max(1, dp(ctx, 1)), withAlpha(pal.accent, 70));
        input.setBackground(inBg);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ilp.topMargin = dp(ctx, 14);
        ilp.bottomMargin = dp(ctx, 16);
        root.addView(input, ilp);

        final Dialog dialog = createBottomSheetDialog(ctx, root, true);

        Runnable applyAction = () -> {
            String raw = input.getText() != null ? input.getText().toString().trim() : "";
            int mins = 0;
            try { mins = Integer.parseInt(raw); } catch (Throwable ignored) {}
            if (mins < 1 || mins > 360) {
                Toast.makeText(ctx, VortexGramLocales.t(ctx, "audio_sleep_custom_hint"), Toast.LENGTH_SHORT).show();
                return;
            }
            startSleepTimerMinutes(ctx, mins);
            dialog.dismiss();
        };

        input.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE
                || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER && event.getAction() == KeyEvent.ACTION_DOWN)) {
                applyAction.run();
                return true;
            }
            return false;
        });

        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        root.addView(row, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView cancelBtn = buildSheetButton(ctx,
            VortexGramLocales.t(ctx, "btn_cancel"),
            pal.surface, pal.text, pal.ripple, 14);
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(0, dp(ctx, 48), 1f);
        cLp.rightMargin = dp(ctx, 10);
        cancelBtn.setOnClickListener(v -> dialog.dismiss());
        row.addView(cancelBtn, cLp);

        TextView okBtn = buildSheetButton(ctx,
            VortexGramLocales.t(ctx, "audio_sleep_apply"),
            pal.accent, pal.accentText, pal.ripple, 14);
        LinearLayout.LayoutParams oLp = new LinearLayout.LayoutParams(0, dp(ctx, 48), 1f);
        okBtn.setOnClickListener(v -> applyAction.run());
        row.addView(okBtn, oLp);

        dialog.show();
        input.requestFocus();
    }

    private static String buildSleepStatusText(Context ctx) {
        if (!sleepTimerActive) {
            return VortexGramLocales.t(ctx, "audio_sleep_status_off");
        }
        if (sleepEndOfTrack) {
            return VortexGramLocales.t(ctx, "audio_sleep_status_eot");
        }
        long remMs = Math.max(0L, sleepEndUptimeMs - SystemClock.elapsedRealtime());
        return VortexGramLocales.t(ctx, "audio_sleep_status_active") + ": " + formatCountdown(remMs);
    }

    private static void startSleepTimerMinutes(Context ctx, int minutes) {
        stopSleepTickerOnly();
        sleepTimerActive = true;
        sleepEndOfTrack = false;
        sleepFadeApplied = false;
        sleepEndUptimeMs = SystemClock.elapsedRealtime() + minutes * 60_000L;
        Object mc = getMediaController();
        if (mc != null) setAudioPlayerVolume(mc, 1.0f);
        startSleepTicker(ctx.getApplicationContext());
        updatePlayerTimerBadge(ctx);
        VortexGramLogManager.i(ctx, "[AudioPlayer] SleepTimer started: " + minutes + " min");
        Toast.makeText(ctx,
            VortexGramLocales.t(ctx, "audio_sleep_toast_set") + ": " + minutes + " "
                + VortexGramLocales.t(ctx, "audio_sleep_min_short"),
            Toast.LENGTH_SHORT).show();
    }

    private static void startSleepTimerEndOfTrack(Context ctx) {
        Object mc = getMediaController();
        Object msgObj = getPlayingMessageObject(mc);
        if (msgObj == null) {
            Toast.makeText(ctx, VortexGramLocales.t(ctx, "audio_sleep_no_track"), Toast.LENGTH_SHORT).show();
            return;
        }
        TrackMeta meta = extractTrackMeta(msgObj);
        stopSleepTickerOnly();
        sleepTimerActive = true;
        sleepEndOfTrack = true;
        sleepFadeApplied = false;
        sleepInitialTrackKey = meta.trackKey;
        setAudioPlayerVolume(mc, 1.0f);
        startSleepTicker(ctx.getApplicationContext());
        updatePlayerTimerBadge(ctx);
        VortexGramLogManager.i(ctx, "[AudioPlayer] SleepTimer started: end_of_track key=" + sleepInitialTrackKey);
        Toast.makeText(ctx,
            VortexGramLocales.t(ctx, "audio_sleep_toast_set") + ": "
                + VortexGramLocales.t(ctx, "audio_sleep_end_of_track"),
            Toast.LENGTH_SHORT).show();
    }

    private static void cancelSleepTimer(Context ctx, boolean showToast, String reason) {
        boolean wasActive = sleepTimerActive;
        stopSleepTickerOnly();
        sleepTimerActive = false;
        sleepEndOfTrack = false;
        sleepEndUptimeMs = 0L;
        sleepInitialTrackKey = "";
        if (sleepFadeApplied) {
            Object mc = getMediaController();
            if (mc != null) setAudioPlayerVolume(mc, 1.0f);
            sleepFadeApplied = false;
        }
        updatePlayerTimerBadge(ctx);
        if (ctx != null) {
            if (wasActive) {
                VortexGramLogManager.i(ctx, "[AudioPlayer] SleepTimer cancelled reason=" + reason);
            }
            if (showToast) {
                Toast.makeText(ctx, VortexGramLocales.t(ctx, "audio_sleep_toast_off"), Toast.LENGTH_SHORT).show();
            }
        }
    }

    private static void stopSleepTickerOnly() {
        if (sleepTickRunnable != null) {
            mainHandler.removeCallbacks(sleepTickRunnable);
            sleepTickRunnable = null;
        }
    }

    private static void startSleepTicker(final Context appCtx) {
        sleepTickRunnable = new Runnable() {
            @Override
            public void run() {
                if (!sleepTimerActive) return;
                Object mc = getMediaController();
                Object msgObj = getPlayingMessageObject(mc);
                long now = SystemClock.elapsedRealtime();

                if (mc == null || msgObj == null) {
                    cancelSleepTimer(appCtx, false, "playback_stopped");
                    return;
                }
                boolean paused = isMediaPaused(mc);

                if (sleepEndOfTrack) {
                    if (!paused) {
                        TrackMeta meta = extractTrackMeta(msgObj);
                        if (!sleepInitialTrackKey.isEmpty() && !meta.trackKey.equals(sleepInitialTrackKey)) {
                            triggerSleepPause(appCtx, mc, msgObj, "track_changed");
                            return;
                        }
                        long curMs = getCurrentPositionMs(mc, msgObj);
                        long durMs = meta.durationSec * 1000L;
                        if (curMs >= 0 && durMs > 0) {
                            long remMs = durMs - curMs;
                            if (remMs <= 350L) {
                                triggerSleepPause(appCtx, mc, msgObj, "end_of_track_reached");
                                return;
                            }
                            if (remMs <= FADE_OUT_MS) {
                                float vol = Math.max(0.05f, (float) remMs / (float) FADE_OUT_MS);
                                setAudioPlayerVolume(mc, vol);
                                sleepFadeApplied = true;
                            }
                        }
                    }
                } else {
                    long remMs = sleepEndUptimeMs - now;
                    if (remMs <= 0L) {
                        if (paused) {
                            cancelSleepTimer(appCtx, false, "countdown_finished_while_paused");
                        } else {
                            triggerSleepPause(appCtx, mc, msgObj, "countdown_finished");
                        }
                        return;
                    }
                    if (!paused && remMs <= FADE_OUT_MS) {
                        float vol = Math.max(0.05f, (float) remMs / (float) FADE_OUT_MS);
                        setAudioPlayerVolume(mc, vol);
                        sleepFadeApplied = true;
                    }
                }

                // Update open dialog status & live player badge
                TextView statusView = sleepDialogStatusRef != null ? sleepDialogStatusRef.get() : null;
                if (statusView != null) {
                    statusView.setText(buildSleepStatusText(appCtx));
                }
                updatePlayerTimerBadge(appCtx);

                mainHandler.postDelayed(this, 250L);
            }
        };
        mainHandler.postDelayed(sleepTickRunnable, 250L);
    }

    private static void triggerSleepPause(Context appCtx, Object mc, Object msgObj, String reason) {
        stopSleepTickerOnly();
        sleepTimerActive = false;
        sleepEndOfTrack = false;
        sleepEndUptimeMs = 0L;
        sleepInitialTrackKey = "";
        pauseCurrentPlayback(mc, msgObj);
        updatePlayerTimerBadge(appCtx);
        VortexGramLogManager.i(appCtx, "[AudioPlayer] SleepTimer triggered pause reason=" + reason);
        mainHandler.postDelayed(() -> {
            Object curMc = getMediaController();
            if (curMc != null) setAudioPlayerVolume(curMc, 1.0f);
            sleepFadeApplied = false;
        }, 180L);
    }

    // -------------------------------------------------------------------------
    // Lyrics (LRCLIB) UI, Parser, Network & Cache
    // -------------------------------------------------------------------------

    private static final class LrcLine {
        final long timeMs;
        final String text;
        LrcLine(long timeMs, String text) {
            this.timeMs = timeMs;
            this.text = text;
        }
    }

    private static final class LyricsResult {
        String trackName = "";
        String artistName = "";
        int durationSec = 0;
        boolean instrumental = false;
        String syncedLyrics = "";
        String plainLyrics = "";
        String source = "";
        long syncOffsetMs = 0L;
    }

    public static void showLyricsDialog(Context ctx) {
        if (ctx == null) return;
        Object mc = getMediaController();
        Object msgObj = getPlayingMessageObject(mc);
        TrackMeta meta = extractTrackMeta(msgObj);
        openLyricsSheet(ctx, meta);
    }

    private static void openLyricsSheet(final Context ctx, final TrackMeta meta) {
        final String initialArtist = meta.cleanArtist;
        final String initialTitle = meta.cleanTitle;
        final SheetPalette pal = SheetPalette.from(ctx);

        LinearLayout root = createSheetRoot(ctx, pal, 20, 18);

        // Header row: Track info + Search + Copy
        LinearLayout header = new LinearLayout(ctx);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        root.addView(header, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout titleCol = new LinearLayout(ctx);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        header.addView(titleCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView trackTitleTv = new TextView(ctx);
        trackTitleTv.setText(!initialTitle.isEmpty() ? initialTitle : VortexGramLocales.t(ctx, "audio_lyrics_menu"));
        trackTitleTv.setTextColor(pal.text);
        trackTitleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        trackTitleTv.setTypeface(Typeface.DEFAULT_BOLD);
        trackTitleTv.setMaxLines(2);
        trackTitleTv.setEllipsize(TextUtils.TruncateAt.END);
        titleCol.addView(trackTitleTv);

        TextView artistTv = new TextView(ctx);
        artistTv.setText(initialArtist);
        artistTv.setTextColor(pal.sub);
        artistTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        artistTv.setMaxLines(1);
        artistTv.setEllipsize(TextUtils.TruncateAt.END);
        artistTv.setPadding(0, dp(ctx, 2), 0, 0);
        artistTv.setVisibility(initialArtist.isEmpty() ? View.GONE : View.VISIBLE);
        titleCol.addView(artistTv);

        final String[] currentCopyText = new String[] { "" };
        final String[] curArtistHolder = new String[] { initialArtist };
        final String[] curTitleHolder = new String[] { initialTitle };

        TextView searchBtn = buildSmallChipButton(ctx,
            VortexGramLocales.t(ctx, "audio_lyrics_search_btn"),
            pal.surface, pal.text, pal.ripple);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, dp(ctx, 36));
        sLp.leftMargin = dp(ctx, 10);
        header.addView(searchBtn, sLp);

        TextView copyBtn = buildSmallChipButton(ctx,
            VortexGramLocales.t(ctx, "audio_lyrics_copy_btn"),
            pal.surface, pal.text, pal.ripple);
        LinearLayout.LayoutParams cpLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, dp(ctx, 36));
        cpLp.leftMargin = dp(ctx, 8);
        copyBtn.setVisibility(View.GONE);
        copyBtn.setOnClickListener(v -> {
            if (!currentCopyText[0].isEmpty()) {
                ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null) {
                    cm.setPrimaryClip(ClipData.newPlainText("lyrics", currentCopyText[0]));
                    Toast.makeText(ctx, VortexGramLocales.t(ctx, "audio_lyrics_copied"), Toast.LENGTH_SHORT).show();
                }
            }
        });
        header.addView(copyBtn, cpLp);

        // Divider
        View div = new View(ctx);
        div.setBackgroundColor(pal.divider);
        LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(ctx, 0.8f)));
        dLp.topMargin = dp(ctx, 14);
        dLp.bottomMargin = dp(ctx, 10);
        root.addView(div, dLp);

        // Body container with generous comfortable height
        int screenH = ctx.getResources().getDisplayMetrics().heightPixels;
        int bodyHeight = Math.min(dp(ctx, 500), (int) (screenH * 0.56f));

        FrameLayout bodyFrame = new FrameLayout(ctx);
        root.addView(bodyFrame, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, bodyHeight));

        // Loading state
        LinearLayout loadingBox = new LinearLayout(ctx);
        loadingBox.setOrientation(LinearLayout.VERTICAL);
        loadingBox.setGravity(Gravity.CENTER);
        ProgressBar pb = new ProgressBar(ctx);
        loadingBox.addView(pb);
        TextView loadingTv = new TextView(ctx);
        loadingTv.setText(VortexGramLocales.t(ctx, "audio_lyrics_loading"));
        loadingTv.setTextColor(pal.sub);
        loadingTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        loadingTv.setPadding(0, dp(ctx, 12), 0, 0);
        loadingBox.addView(loadingTv);
        bodyFrame.addView(loadingBox, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Scrollable lyrics area
        final long[] manualScrollUntil = new long[] { 0L };
        ScrollView scrollView = new ScrollView(ctx) {
            @Override
            public boolean onTouchEvent(MotionEvent ev) {
                manualScrollUntil[0] = SystemClock.elapsedRealtime() + 4000L;
                return super.onTouchEvent(ev);
            }
        };
        scrollView.setVerticalScrollBarEnabled(true);
        scrollView.setVisibility(View.GONE);
        LinearLayout lyricsContainer = new LinearLayout(ctx);
        lyricsContainer.setOrientation(LinearLayout.VERTICAL);
        lyricsContainer.setPadding(dp(ctx, 2), dp(ctx, 10), dp(ctx, 2), dp(ctx, 48));
        scrollView.addView(lyricsContainer, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        bodyFrame.addView(scrollView, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Footer row: source badge + sync offset controls (for synced LRC) + Close button
        LinearLayout footer = new LinearLayout(ctx);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams fLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        fLp.topMargin = dp(ctx, 12);
        root.addView(footer, fLp);

        TextView sourceTv = new TextView(ctx);
        sourceTv.setText("LRCLIB");
        sourceTv.setTextColor(pal.sub);
        sourceTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        sourceTv.setSingleLine(true);
        sourceTv.setEllipsize(TextUtils.TruncateAt.END);
        footer.addView(sourceTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout offsetRow = new LinearLayout(ctx);
        offsetRow.setOrientation(LinearLayout.HORIZONTAL);
        offsetRow.setGravity(Gravity.CENTER_VERTICAL);
        offsetRow.setVisibility(View.GONE);
        LinearLayout.LayoutParams orLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        orLp.rightMargin = dp(ctx, 10);
        footer.addView(offsetRow, orLp);

        TextView minusBtn = buildCompactAdjustButton(ctx, "-0.5s", pal.surface, pal.text, pal.ripple);
        offsetRow.addView(minusBtn, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, dp(ctx, 34)));

        TextView offsetValTv = new TextView(ctx);
        offsetValTv.setText("0.0s");
        offsetValTv.setTextColor(pal.sub);
        offsetValTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        offsetValTv.setTypeface(Typeface.DEFAULT_BOLD);
        offsetValTv.setGravity(Gravity.CENTER);
        offsetValTv.setMinWidth(dp(ctx, 44));
        offsetValTv.setPadding(dp(ctx, 4), 0, dp(ctx, 4), 0);
        offsetRow.addView(offsetValTv, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, dp(ctx, 34)));

        TextView plusBtn = buildCompactAdjustButton(ctx, "+0.5s", pal.surface, pal.text, pal.ripple);
        offsetRow.addView(plusBtn, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, dp(ctx, 34)));

        TextView closeBtn = buildSmallChipButton(ctx,
            VortexGramLocales.t(ctx, "btn_close"),
            pal.accent, pal.accentText, pal.ripple);
        footer.addView(closeBtn, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, dp(ctx, 40)));

        final Dialog dialog = createBottomSheetDialog(ctx, root, false);

        final Runnable[] syncTickerHolder = new Runnable[1];
        final boolean[] dismissed = new boolean[] { false };
        Runnable stopSyncTicker = () -> {
            if (syncTickerHolder[0] != null) {
                mainHandler.removeCallbacks(syncTickerHolder[0]);
                syncTickerHolder[0] = null;
            }
        };

        closeBtn.setOnClickListener(v -> dialog.dismiss());
        dialog.setOnDismissListener(d -> {
            dismissed[0] = true;
            stopSyncTicker.run();
        });

        final LyricsRenderCallback renderCallback = (res, errMsg) -> mainHandler.post(() -> {
            if (dismissed[0]) return;
            stopSyncTicker.run();
            loadingBox.setVisibility(View.GONE);
            lyricsContainer.removeAllViews();
            scrollView.setVisibility(View.VISIBLE);
            scrollView.scrollTo(0, 0);

            offsetRow.setVisibility(View.GONE);
            if (res == null) {
                copyBtn.setVisibility(View.GONE);
                currentCopyText[0] = "";
                TextView emptyTv = new TextView(ctx);
                emptyTv.setText(errMsg != null ? errMsg : VortexGramLocales.t(ctx, "audio_lyrics_not_found"));
                emptyTv.setTextColor(pal.sub);
                emptyTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
                emptyTv.setGravity(Gravity.CENTER);
                emptyTv.setPadding(dp(ctx, 16), dp(ctx, 56), dp(ctx, 16), dp(ctx, 22));
                lyricsContainer.addView(emptyTv);

                TextView retryBtn = buildSheetButton(ctx,
                    VortexGramLocales.t(ctx, "audio_lyrics_manual_search"),
                    pal.accent, pal.accentText, pal.ripple, 14);
                LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(ctx, 44));
                rLp.gravity = Gravity.CENTER_HORIZONTAL;
                retryBtn.setPadding(dp(ctx, 24), 0, dp(ctx, 24), 0);
                retryBtn.setOnClickListener(v -> searchBtn.performClick());
                lyricsContainer.addView(retryBtn, rLp);
                return;
            }

            if (!res.trackName.isEmpty()) trackTitleTv.setText(res.trackName);
            if (!res.artistName.isEmpty()) {
                artistTv.setText(res.artistName);
                artistTv.setVisibility(View.VISIBLE);
            }
            sourceTv.setText("LRCLIB" + (res.source.isEmpty() ? "" : " (" + res.source + ")"));

            if (res.instrumental) {
                copyBtn.setVisibility(View.GONE);
                currentCopyText[0] = "";
                TextView instTv = new TextView(ctx);
                instTv.setText(VortexGramLocales.t(ctx, "audio_lyrics_instrumental"));
                instTv.setTextColor(pal.sub);
                instTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
                instTv.setGravity(Gravity.CENTER);
                instTv.setPadding(dp(ctx, 16), dp(ctx, 64), dp(ctx, 16), dp(ctx, 24));
                lyricsContainer.addView(instTv);
                return;
            }

            List<LrcLine> synced = parseLrc(res.syncedLyrics);
            if (!synced.isEmpty()) {
                StringBuilder copySb = new StringBuilder();
                final List<TextView> lineViews = new ArrayList<>(synced.size());
                for (LrcLine line : synced) {
                    if (copySb.length() > 0) copySb.append('\n');
                    copySb.append(line.text);

                    TextView tv = new TextView(ctx);
                    tv.setText(line.text.isEmpty() ? "..." : line.text);
                    tv.setTextColor(pal.dimLine);
                    tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16.5f);
                    tv.setLineSpacing(dp(ctx, 3), 1.0f);
                    tv.setPadding(dp(ctx, 6), dp(ctx, 7), dp(ctx, 6), dp(ctx, 7));
                    lyricsContainer.addView(tv);
                    lineViews.add(tv);
                }
                currentCopyText[0] = copySb.toString();
                copyBtn.setVisibility(View.VISIBLE);

                sourceTv.setText("LRCLIB");
                offsetRow.setVisibility(View.VISIBLE);
                final long[] curOffsetMs = new long[] { res.syncOffsetMs };
                Runnable refreshOffsetLabel = () -> {
                    long off = curOffsetMs[0];
                    offsetValTv.setText(formatOffsetLabel(off));
                    offsetValTv.setTextColor(off == 0L ? pal.sub : pal.accent);
                };
                refreshOffsetLabel.run();

                final int[] lastActiveIdx = new int[] { -1 };
                syncTickerHolder[0] = new Runnable() {
                    @Override
                    public void run() {
                        if (dismissed[0]) return;
                        Object mc = getMediaController();
                        Object curMsg = getPlayingMessageObject(mc);
                        long posMs = getCurrentPositionMs(mc, curMsg);
                        if (posMs >= 0) {
                            int active = findActiveLrcIndex(synced, posMs + LYRICS_BASE_LEAD_MS + curOffsetMs[0]);
                            if (active != lastActiveIdx[0]) {
                                if (lastActiveIdx[0] >= 0 && lastActiveIdx[0] < lineViews.size()) {
                                    TextView prev = lineViews.get(lastActiveIdx[0]);
                                    prev.setTextColor(pal.dimLine);
                                    prev.setTypeface(Typeface.DEFAULT);
                                    prev.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16.5f);
                                }
                                if (active >= 0 && active < lineViews.size()) {
                                    TextView cur = lineViews.get(active);
                                    cur.setTextColor(pal.accent);
                                    cur.setTypeface(Typeface.DEFAULT_BOLD);
                                    cur.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18.5f);
                                    if (SystemClock.elapsedRealtime() > manualScrollUntil[0]) {
                                        int targetY = Math.max(0, cur.getTop() - scrollView.getHeight() / 3);
                                        scrollView.smoothScrollTo(0, targetY);
                                    }
                                }
                                lastActiveIdx[0] = active;
                            }
                        }
                        mainHandler.postDelayed(this, 100L);
                    }
                };
                Runnable applyOffsetChange = () -> {
                    res.syncOffsetMs = curOffsetMs[0];
                    refreshOffsetLabel.run();
                    manualScrollUntil[0] = 0L;
                    netExecutor.execute(() -> saveLyricsCache(ctx, initialArtist, initialTitle, res));
                    if (syncTickerHolder[0] != null) {
                        mainHandler.removeCallbacks(syncTickerHolder[0]);
                        mainHandler.post(syncTickerHolder[0]);
                    }
                };
                minusBtn.setOnClickListener(v -> {
                    curOffsetMs[0] = Math.max(-15000L, curOffsetMs[0] - 500L);
                    applyOffsetChange.run();
                });
                plusBtn.setOnClickListener(v -> {
                    curOffsetMs[0] = Math.min(15000L, curOffsetMs[0] + 500L);
                    applyOffsetChange.run();
                });
                offsetValTv.setOnClickListener(v -> {
                    if (curOffsetMs[0] != 0L) {
                        curOffsetMs[0] = 0L;
                        applyOffsetChange.run();
                    }
                });
                mainHandler.post(syncTickerHolder[0]);
            } else if (!res.plainLyrics.trim().isEmpty()) {
                currentCopyText[0] = res.plainLyrics.trim();
                copyBtn.setVisibility(View.VISIBLE);
                TextView plainTv = new TextView(ctx);
                plainTv.setText(currentCopyText[0]);
                plainTv.setTextColor(pal.text);
                plainTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
                plainTv.setLineSpacing(dp(ctx, 5), 1.0f);
                plainTv.setTextIsSelectable(true);
                lyricsContainer.addView(plainTv);
            } else {
                copyBtn.setVisibility(View.GONE);
                currentCopyText[0] = "";
                TextView emptyTv = new TextView(ctx);
                emptyTv.setText(VortexGramLocales.t(ctx, "audio_lyrics_not_found"));
                emptyTv.setTextColor(pal.sub);
                emptyTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
                emptyTv.setGravity(Gravity.CENTER);
                emptyTv.setPadding(dp(ctx, 16), dp(ctx, 56), dp(ctx, 16), dp(ctx, 20));
                lyricsContainer.addView(emptyTv);
            }
        });

        searchBtn.setOnClickListener(v -> showManualLyricsSearchDialog(
            ctx, curArtistHolder[0], curTitleHolder[0],
            (selected) -> {
                curArtistHolder[0] = selected.artistName;
                curTitleHolder[0] = selected.trackName;
                saveLyricsCache(ctx, initialArtist, initialTitle, selected);
                renderCallback.onResult(selected, null);
            }
        ));

        dialog.show();

        if (initialTitle.isEmpty() && initialArtist.isEmpty()) {
            renderCallback.onResult(null, VortexGramLocales.t(ctx, "audio_lyrics_no_tags"));
            return;
        }
        netExecutor.execute(() -> {
            long startMs = SystemClock.elapsedRealtime();
            LyricsResult cached = loadLyricsCache(ctx, initialArtist, initialTitle);
            if (cached != null) {
                cached.source = "cache";
                VortexGramLogManager.i(ctx, "[AudioPlayer] Lyrics cache hit for '" + initialArtist + " - " + initialTitle + "'");
                renderCallback.onResult(cached, null);
                return;
            }
            try {
                LyricsResult res = fetchLyricsWithFallbacks(meta);
                long dt = SystemClock.elapsedRealtime() - startMs;
                if (res != null) {
                    saveLyricsCache(ctx, initialArtist, initialTitle, res);
                    VortexGramLogManager.i(ctx, "[AudioPlayer] Lyrics found via " + res.source
                        + " synced=" + (!res.syncedLyrics.isEmpty()) + " in " + dt + "ms");
                    renderCallback.onResult(res, null);
                } else {
                    VortexGramLogManager.i(ctx, "[AudioPlayer] Lyrics not found for '" + initialArtist + " - " + initialTitle + "' in " + dt + "ms");
                    renderCallback.onResult(null, null);
                }
            } catch (Throwable t) {
                VortexGramLogManager.e(ctx, "[AudioPlayer] Lyrics fetch error", t);
                renderCallback.onResult(null, VortexGramLocales.t(ctx, "audio_lyrics_error"));
            }
        });
    }

    private interface LyricsRenderCallback {
        void onResult(LyricsResult result, String errorMessage);
    }

    private interface ManualPickCallback {
        void onPick(LyricsResult result);
    }

    private static void showManualLyricsSearchDialog(
        Context ctx,
        String artist,
        String title,
        ManualPickCallback callback
    ) {
        SheetPalette pal = SheetPalette.from(ctx);

        LinearLayout root = createSheetRoot(ctx, pal, 20, 18);

        TextView titleTv = new TextView(ctx);
        titleTv.setText(VortexGramLocales.t(ctx, "audio_lyrics_manual_search"));
        titleTv.setTextColor(pal.text);
        titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
        titleTv.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(titleTv);

        EditText queryInput = new EditText(ctx);
        String prefill = (artist.isEmpty() ? "" : artist + " ") + title;
        queryInput.setText(prefill.trim());
        queryInput.setHint(VortexGramLocales.t(ctx, "audio_lyrics_search_hint"));
        queryInput.setHintTextColor(pal.sub);
        queryInput.setTextColor(pal.text);
        queryInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
        queryInput.setSingleLine(true);
        queryInput.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        queryInput.setPadding(dp(ctx, 16), dp(ctx, 13), dp(ctx, 16), dp(ctx, 13));
        GradientDrawable inBg = new GradientDrawable();
        inBg.setColor(pal.surface);
        inBg.setCornerRadius(dp(ctx, 14));
        inBg.setStroke(Math.max(1, dp(ctx, 1)), withAlpha(pal.accent, 65));
        queryInput.setBackground(inBg);
        LinearLayout.LayoutParams qLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        qLp.topMargin = dp(ctx, 12);
        qLp.bottomMargin = dp(ctx, 10);
        root.addView(queryInput, qLp);

        TextView goBtn = buildSheetButton(ctx,
            VortexGramLocales.t(ctx, "audio_lyrics_search_btn"),
            pal.accent, pal.accentText, pal.ripple, 14);
        LinearLayout.LayoutParams gLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 46));
        gLp.bottomMargin = dp(ctx, 12);
        root.addView(goBtn, gLp);

        ScrollView resultsScroll = new ScrollView(ctx);
        LinearLayout resultsList = new LinearLayout(ctx);
        resultsList.setOrientation(LinearLayout.VERTICAL);
        resultsScroll.addView(resultsList);
        LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 280));
        root.addView(resultsScroll, rLp);

        final Dialog dialog = createBottomSheetDialog(ctx, root, true);

        Runnable doSearch = () -> {
            String q = queryInput.getText() != null ? queryInput.getText().toString().trim() : "";
            if (q.isEmpty()) return;
            resultsList.removeAllViews();
            TextView loading = new TextView(ctx);
            loading.setText(VortexGramLocales.t(ctx, "audio_lyrics_loading"));
            loading.setTextColor(pal.sub);
            loading.setGravity(Gravity.CENTER);
            loading.setPadding(0, dp(ctx, 28), 0, 0);
            resultsList.addView(loading);

            netExecutor.execute(() -> {
                List<LyricsResult> items = searchLrclibCandidates(q);
                mainHandler.post(() -> {
                    resultsList.removeAllViews();
                    if (items.isEmpty()) {
                        TextView empty = new TextView(ctx);
                        empty.setText(VortexGramLocales.t(ctx, "audio_lyrics_not_found"));
                        empty.setTextColor(pal.sub);
                        empty.setGravity(Gravity.CENTER);
                        empty.setPadding(0, dp(ctx, 28), 0, 0);
                        resultsList.addView(empty);
                        return;
                    }
                    int count = Math.min(items.size(), 10);
                    for (int i = 0; i < count; i++) {
                        final LyricsResult item = items.get(i);
                        LinearLayout row = new LinearLayout(ctx);
                        row.setOrientation(LinearLayout.VERTICAL);
                        row.setPadding(dp(ctx, 14), dp(ctx, 11), dp(ctx, 14), dp(ctx, 11));
                        row.setBackground(createRippleDrawable(ctx, pal.surface, pal.ripple, 14));
                        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                        rowLp.bottomMargin = dp(ctx, 8);

                        TextView t1 = new TextView(ctx);
                        String badge = !item.syncedLyrics.isEmpty() ? "[LRC] " : (item.instrumental ? "[INST] " : "[TXT] ");
                        t1.setText(badge + item.trackName);
                        t1.setTextColor(pal.text);
                        t1.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
                        t1.setTypeface(Typeface.DEFAULT_BOLD);
                        t1.setMaxLines(1);
                        t1.setEllipsize(TextUtils.TruncateAt.END);
                        row.addView(t1);

                        TextView t2 = new TextView(ctx);
                        String durStr = item.durationSec > 0 ? " (" + formatCountdown(item.durationSec * 1000L) + ")" : "";
                        t2.setText(item.artistName + durStr);
                        t2.setTextColor(pal.sub);
                        t2.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
                        t2.setMaxLines(1);
                        t2.setEllipsize(TextUtils.TruncateAt.END);
                        row.addView(t2);

                        row.setOnClickListener(rv -> {
                            item.source = "search";
                            callback.onPick(item);
                            dialog.dismiss();
                        });
                        resultsList.addView(row, rowLp);
                    }
                });
            });
        };

        goBtn.setOnClickListener(v -> doSearch.run());
        queryInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH
                || actionId == EditorInfo.IME_ACTION_DONE
                || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER && event.getAction() == KeyEvent.ACTION_DOWN)) {
                doSearch.run();
                return true;
            }
            return false;
        });

        dialog.show();
    }

    private static LyricsResult fetchLyricsWithFallbacks(TrackMeta meta) throws Exception {
        // 1. Primary attempt with cleaned artist & title
        LyricsResult res = fetchLyricsFromLrclib(meta.cleanArtist, meta.cleanTitle, meta.durationSec);
        if (res != null) return res;

        // 2. Build smart fallback candidates (split on ||, |, / and strip parentheticals)
        Set<String> titleCandidates = new LinkedHashSet<>();
        String baseTitle = !meta.cleanTitle.isEmpty() ? meta.cleanTitle : meta.rawTitle;
        if (baseTitle.contains("|") || baseTitle.contains("/")) {
            String[] segs = baseTitle.split("\\s*(?:\\|\\||\\||/)\\s*");
            // Prefer right-hand segment first when left-hand looks like a show/channel title
            for (int i = segs.length - 1; i >= 0; i--) {
                String seg = cleanTagNoise(segs[i]);
                if (seg.length() >= 3) {
                    String stripped = stripParenthesesNoise(seg);
                    if (stripped.length() >= 3) titleCandidates.add(stripped);
                    titleCandidates.add(seg);
                }
            }
        }
        String strippedBase = stripParenthesesNoise(baseTitle);
        if (strippedBase.length() >= 3 && !strippedBase.equalsIgnoreCase(baseTitle)) {
            titleCandidates.add(strippedBase);
        }

        // Try each candidate with artist first, then title-only (handles YouTube uploaders as artist)
        for (String cand : titleCandidates) {
            if (!meta.cleanArtist.isEmpty()) {
                res = pickBestCandidate(searchLrclibCandidates(meta.cleanArtist + " " + cand), meta.durationSec);
                if (res != null) return res;
            }
            res = pickBestCandidate(searchLrclibCandidates(cand), meta.durationSec);
            if (res != null) return res;
        }

        // 3. Final fallback: title-only search without uploader/artist if artist was present
        if (!meta.cleanArtist.isEmpty() && !meta.cleanTitle.isEmpty() && !meta.cleanTitle.contains("|")) {
            res = pickBestCandidate(searchLrclibCandidates(meta.cleanTitle), meta.durationSec);
            if (res != null) return res;
        }
        return null;
    }

    private static LyricsResult fetchLyricsFromLrclib(String artist, String title, int durationSec) throws Exception {
        if (!artist.isEmpty() && !title.isEmpty()) {
            StringBuilder urlSb = new StringBuilder("https://lrclib.net/api/get?artist_name=");
            urlSb.append(URLEncoder.encode(artist, "UTF-8"));
            urlSb.append("&track_name=").append(URLEncoder.encode(title, "UTF-8"));
            if (durationSec > 0 && durationSec <= 3600) {
                urlSb.append("&duration=").append(durationSec);
            }
            String body = httpGet(urlSb.toString());
            if (body != null && body.startsWith("{")) {
                LyricsResult r = parseLyricsJson(new JSONObject(body));
                if (r != null) {
                    r.source = "exact";
                    return r;
                }
            }
        }
        String q = (artist.isEmpty() ? "" : artist + " ") + title;
        return pickBestCandidate(searchLrclibCandidates(q.trim()), durationSec);
    }

    private static LyricsResult pickBestCandidate(List<LyricsResult> candidates, int durationSec) {
        if (candidates == null || candidates.isEmpty()) return null;
        LyricsResult best = null;
        int bestScore = Integer.MIN_VALUE;
        for (LyricsResult c : candidates) {
            int score = 0;
            if (!c.syncedLyrics.isEmpty()) score += 50;
            else if (!c.plainLyrics.isEmpty()) score += 20;
            if (durationSec > 0 && c.durationSec > 0) {
                int diff = Math.abs(durationSec - c.durationSec);
                if (diff <= 3) score += 40;
                else if (diff <= 10) score += 20;
                else if (diff > 30) score -= 25;
            }
            if (score > bestScore) {
                bestScore = score;
                best = c;
            }
        }
        if (best != null) best.source = "search";
        return best;
    }

    private static List<LyricsResult> searchLrclibCandidates(String query) {
        List<LyricsResult> out = new ArrayList<>();
        if (query == null || query.isEmpty()) return out;
        try {
            String url = "https://lrclib.net/api/search?q=" + URLEncoder.encode(query, "UTF-8");
            String body = httpGet(url);
            if (body == null || !body.startsWith("[")) return out;
            JSONArray arr = new JSONArray(body);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject obj = arr.optJSONObject(i);
                if (obj == null) continue;
                LyricsResult r = parseLyricsJson(obj);
                if (r != null) out.add(r);
            }
        } catch (Throwable ignored) {}
        return out;
    }

    private static LyricsResult parseLyricsJson(JSONObject obj) {
        if (obj == null) return null;
        LyricsResult r = new LyricsResult();
        r.trackName = obj.optString("trackName", obj.optString("name", "")).trim();
        r.artistName = obj.optString("artistName", "").trim();
        r.durationSec = (int) Math.round(obj.optDouble("duration", 0.0));
        r.instrumental = obj.optBoolean("instrumental", false);
        r.syncedLyrics = obj.isNull("syncedLyrics") ? "" : obj.optString("syncedLyrics", "");
        r.plainLyrics = obj.isNull("plainLyrics") ? "" : obj.optString("plainLyrics", "");
        r.syncOffsetMs = obj.optLong("syncOffsetMs", 0L);
        if (!r.instrumental && r.syncedLyrics.trim().isEmpty() && r.plainLyrics.trim().isEmpty()) {
            return null;
        }
        return r;
    }

    private static String httpGet(String urlStr) throws Exception {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(urlStr);
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(10000);
            conn.setRequestProperty("User-Agent", LRCLIB_UA);
            conn.setRequestProperty("Accept", "application/json");
            int code = conn.getResponseCode();
            if (code == 404) return null;
            if (code < 200 || code >= 300) {
                throw new Exception("HTTP " + code);
            }
            InputStream is = conn.getInputStream();
            BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) {
                sb.append(line).append('\n');
            }
            br.close();
            return sb.toString().trim();
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static List<LrcLine> parseLrc(String synced) {
        List<LrcLine> list = new ArrayList<>();
        if (synced == null || synced.trim().isEmpty()) return list;
        String[] rawLines = synced.split("\\r?\\n");
        for (String raw : rawLines) {
            Matcher m = LRC_LINE_PATTERN.matcher(raw);
            List<Long> times = new ArrayList<>();
            int lastEnd = 0;
            while (m.find()) {
                long min = parseLongSafe(m.group(1));
                long sec = parseLongSafe(m.group(2));
                String frac = m.group(3);
                long ms = 0L;
                if (frac != null && !frac.isEmpty()) {
                    if (frac.length() == 1) ms = parseLongSafe(frac) * 100L;
                    else if (frac.length() == 2) ms = parseLongSafe(frac) * 10L;
                    else ms = parseLongSafe(frac.substring(0, 3));
                }
                times.add(min * 60_000L + sec * 1000L + ms);
                lastEnd = m.end();
            }
            if (!times.isEmpty()) {
                String text = raw.substring(lastEnd).trim();
                for (Long t : times) {
                    list.add(new LrcLine(t, text));
                }
            }
        }
        Collections.sort(list, Comparator.comparingLong(a -> a.timeMs));
        return list;
    }

    private static int findActiveLrcIndex(List<LrcLine> lines, long effectivePosMs) {
        int lo = 0;
        int hi = lines.size() - 1;
        int ans = -1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            if (lines.get(mid).timeMs <= effectivePosMs) {
                ans = mid;
                lo = mid + 1;
            } else {
                hi = mid - 1;
            }
        }
        return ans;
    }

    private static long parseLongSafe(String s) {
        if (s == null || s.isEmpty()) return 0L;
        try { return Long.parseLong(s); } catch (Throwable ignored) { return 0L; }
    }

    // -------------------------------------------------------------------------
    // Local Disk LRU Cache for Lyrics
    // -------------------------------------------------------------------------

    private static File getCacheFile(Context ctx, String artist, String title) {
        File dir = new File(ctx.getCacheDir(), "vg_lyrics_cache");
        if (!dir.exists()) dir.mkdirs();
        String key = (artist == null ? "" : artist.toLowerCase(Locale.US).trim())
            + "|" + (title == null ? "" : title.toLowerCase(Locale.US).trim());
        return new File(dir, sha256Short(key) + ".json");
    }

    private static LyricsResult loadLyricsCache(Context ctx, String artist, String title) {
        try {
            File f = getCacheFile(ctx, artist, title);
            if (!f.exists() || f.length() == 0) return null;
            f.setLastModified(System.currentTimeMillis());
            FileInputStream fis = new FileInputStream(f);
            byte[] data = new byte[(int) f.length()];
            int read = fis.read(data);
            fis.close();
            if (read <= 0) return null;
            return parseLyricsJson(new JSONObject(new String(data, 0, read, StandardCharsets.UTF_8)));
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void saveLyricsCache(Context ctx, String artist, String title, LyricsResult res) {
        if (res == null) return;
        try {
            File f = getCacheFile(ctx, artist, title);
            JSONObject obj = new JSONObject();
            obj.put("trackName", res.trackName);
            obj.put("artistName", res.artistName);
            obj.put("duration", res.durationSec);
            obj.put("instrumental", res.instrumental);
            obj.put("syncedLyrics", res.syncedLyrics);
            obj.put("plainLyrics", res.plainLyrics);
            obj.put("syncOffsetMs", res.syncOffsetMs);
            FileOutputStream fos = new FileOutputStream(f);
            fos.write(obj.toString().getBytes(StandardCharsets.UTF_8));
            fos.close();
            pruneCacheDir(f.getParentFile());
        } catch (Throwable ignored) {}
    }

    private static void pruneCacheDir(File dir) {
        if (dir == null || !dir.isDirectory()) return;
        File[] files = dir.listFiles();
        if (files == null || files.length <= MAX_CACHE_FILES) return;
        Arrays.sort(files, Comparator.comparingLong(File::lastModified));
        int toDelete = files.length - MAX_CACHE_FILES;
        for (int i = 0; i < toDelete; i++) {
            files[i].delete();
        }
    }

    private static String sha256Short(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] dig = md.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(16);
            for (int i = 0; i < 8; i++) {
                sb.append(String.format(Locale.US, "%02x", dig[i]));
            }
            return sb.toString();
        } catch (Throwable ignored) {
            return String.valueOf(input.hashCode());
        }
    }

    // -------------------------------------------------------------------------
    // UI Helpers & Vector Drawables
    // -------------------------------------------------------------------------

    private static TextView buildSheetButton(
        Context ctx, String label, int bgColor, int textColor, int rippleColor, float cornerDp
    ) {
        TextView tv = new TextView(ctx);
        tv.setText(label);
        tv.setTextColor(textColor);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setGravity(Gravity.CENTER);
        tv.setSingleLine(true);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        tv.setPadding(dp(ctx, 14), 0, dp(ctx, 14), 0);
        tv.setBackground(createRippleDrawable(ctx, bgColor, rippleColor, cornerDp));
        return tv;
    }

    private static TextView buildSmallChipButton(
        Context ctx, String label, int bgColor, int textColor, int rippleColor
    ) {
        TextView tv = new TextView(ctx);
        tv.setText(label);
        tv.setTextColor(textColor);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setGravity(Gravity.CENTER);
        tv.setSingleLine(true);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        tv.setPadding(dp(ctx, 14), 0, dp(ctx, 14), 0);
        tv.setBackground(createRippleDrawable(ctx, bgColor, rippleColor, 12));
        return tv;
    }

    private static Drawable createRippleDrawable(Context ctx, int fillColor, int rippleColor, float cornerDp) {
        GradientDrawable content = new GradientDrawable();
        content.setColor(fillColor);
        content.setCornerRadius(dp(ctx, cornerDp));
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        mask.setCornerRadius(dp(ctx, cornerDp));
        return new RippleDrawable(ColorStateList.valueOf(rippleColor), content, mask);
    }

    private static int withAlpha(int color, int alpha) {
        return Color.argb(Math.max(0, Math.min(255, alpha)),
            Color.red(color), Color.green(color), Color.blue(color));
    }

    private static int shiftBrightness(int color, int delta) {
        int r = Math.max(0, Math.min(255, Color.red(color) + delta));
        int g = Math.max(0, Math.min(255, Color.green(color) + delta));
        int b = Math.max(0, Math.min(255, Color.blue(color) + delta));
        return Color.argb(Color.alpha(color), r, g, b);
    }

    private static boolean isLightColor(int color) {
        double lum = (0.299 * Color.red(color) + 0.587 * Color.green(color) + 0.114 * Color.blue(color)) / 255.0;
        return lum > 0.60;
    }

    private static int dp(Context ctx, float value) {
        return Math.round(TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, value, ctx.getResources().getDisplayMetrics()));
    }

    private static TextView buildCompactAdjustButton(
        Context ctx, String label, int bgColor, int textColor, int rippleColor
    ) {
        TextView tv = new TextView(ctx);
        tv.setText(label);
        tv.setTextColor(textColor);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setGravity(Gravity.CENTER);
        tv.setSingleLine(true);
        tv.setPadding(dp(ctx, 9), 0, dp(ctx, 9), 0);
        tv.setBackground(createRippleDrawable(ctx, bgColor, rippleColor, 10));
        return tv;
    }

    private static String formatOffsetLabel(long offsetMs) {
        if (offsetMs == 0L) return "0.0s";
        double sec = offsetMs / 1000.0;
        return String.format(Locale.US, "%+.1fs", sec);
    }

    private static Drawable createSleepTimerIcon(Context ctx, int color) {
        return createSleepTimerIcon(ctx, color, 2.0f);
    }

    private static Drawable createSleepTimerIcon(Context ctx, int color, float strokeDp) {
        final int size = dp(ctx, 24);
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(color);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(dp(ctx, strokeDp));
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);

        return new Drawable() {
            @Override
            public void draw(Canvas canvas) {
                int w = getBounds().width() > 0 ? getBounds().width() : size;
                int h = getBounds().height() > 0 ? getBounds().height() : size;
                float cx = w * 0.5f;
                float cy = h * 0.54f;
                float r = Math.min(w, h) * 0.34f;
                canvas.drawCircle(cx, cy, r, p);
                canvas.drawLine(cx - r * 0.35f, cy - r * 1.25f, cx + r * 0.35f, cy - r * 1.25f, p);
                canvas.drawLine(cx, cy, cx, cy - r * 0.55f, p);
                canvas.drawLine(cx, cy, cx + r * 0.42f, cy + r * 0.18f, p);
            }
            @Override public void setAlpha(int alpha) { p.setAlpha(alpha); }
            @Override public void setColorFilter(ColorFilter cf) { p.setColorFilter(cf); }
            @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
            @Override public int getIntrinsicWidth() { return size; }
            @Override public int getIntrinsicHeight() { return size; }
        };
    }

    private static Drawable createLyricsIcon(Context ctx, int color) {
        final int size = dp(ctx, 24);
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(color);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(dp(ctx, 1.9f));
        p.setStrokeCap(Paint.Cap.ROUND);

        return new Drawable() {
            @Override
            public void draw(Canvas canvas) {
                int w = getBounds().width() > 0 ? getBounds().width() : size;
                int h = getBounds().height() > 0 ? getBounds().height() : size;
                float left = w * 0.16f;
                float right = w * 0.84f;
                canvas.drawLine(left, h * 0.28f, right, h * 0.28f, p);
                canvas.drawLine(left, h * 0.50f, right, h * 0.50f, p);
                canvas.drawLine(left, h * 0.72f, w * 0.60f, h * 0.72f, p);
            }
            @Override public void setAlpha(int alpha) { p.setAlpha(alpha); }
            @Override public void setColorFilter(ColorFilter cf) { p.setColorFilter(cf); }
            @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
            @Override public int getIntrinsicWidth() { return size; }
            @Override public int getIntrinsicHeight() { return size; }
        };
    }
}
