package dev.vortexnode.vortexgram.extension;

import android.app.AlertDialog;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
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
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Audio player enhancements (Stage 4.1):
 *  - Sleep Timer (15/30/45/60 min, End of Track, Custom minutes) with 5s smooth fade-out
 *    and automatic cancel on manual pause.
 *  - Synced & Plain Lyrics via LRCLIB (lrclib.net) with Telegram tag cleaning,
 *    /api/get -> /api/search fallback, manual search picker, copy, and local LRU disk cache.
 */
public final class VortexGramAudioPlayer {

    public static final int OPTION_SLEEP_TIMER = 125;
    public static final int OPTION_LYRICS = 126;

    private static final String LRCLIB_UA = "VortexGram/0.1.0 (https://github.com/vortexnode/VortexGram)";
    private static final int MAX_CACHE_FILES = 100;
    private static final long FADE_OUT_MS = 5000L;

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
    private static volatile String amiAddSubItemMethodName = "";

    private static volatile boolean reflectionInit = false;
    private static Method mMcGetInstance;
    private static Method mMcPauseMessage;
    private static Field fMcPlayingMsg;
    private static Field fMcAudioPlayer;
    private static Method mMcIsPaused;
    private static Method mMcGetCurPos;
    private static Method mVpSetVolume;
    private static Field fMsgOwner;
    private static Method mAmiAddSubItem;

    // Active AudioPlayerAlert sub-item references for live label/visibility refresh
    private static WeakReference<View> sleepSubItemRef = null;
    private static WeakReference<View> lyricsSubItemRef = null;

    // Sleep timer state
    private static final Handler mainHandler = new Handler(Looper.getMainLooper());
    private static final ExecutorService netExecutor = Executors.newFixedThreadPool(2);
    private static volatile boolean sleepTimerActive = false;
    private static volatile boolean sleepEndOfTrack = false;
    private static volatile long sleepEndUptimeMs = 0L;
    private static volatile String sleepInitialTrackKey = "";
    private static volatile boolean sleepFadeApplied = false;
    private static volatile long sleepPausedSinceMs = 0L;
    private static Runnable sleepTickRunnable = null;
    private static WeakReference<TextView> sleepDialogStatusRef = null;

    private static final Pattern LRC_LINE_PATTERN = Pattern.compile("\\[(\\d{1,2}):(\\d{2})(?:\\.(\\d{1,3}))?\\]");

    private VortexGramAudioPlayer() {}

    public static void registerAudioPlayerBridge(String packed) {
        if (packed == null || packed.isEmpty()) return;
        String[] parts = packed.split("\\|", -1);
        if (parts.length >= 10) {
            bridgeStatus = parts[0];
            mcGetInstanceName = parts[1];
            mcPauseMessageName = parts[2];
            mcPlayingMsgFieldName = parts[3];
            mcAudioPlayerFieldName = parts[4];
            mcIsPausedMethodName = parts[5];
            mcGetCurPosMethodName = parts[6];
            vpSetVolumeMethodName = parts[7];
            msgOwnerFieldName = parts[8];
            amiAddSubItemMethodName = parts[9];
            reflectionInit = false;
        }
        Context ctx = VortexGramPrefs.getAppContext();
        if (ctx != null) {
            VortexGramLogManager.i(ctx, "[AudioPlayer] bridge=" + bridgeStatus);
        }
    }

    public static String getBridgeStatus() {
        return bridgeStatus;
    }

    private static void ensureReflection(Object sampleMsgObj, Object sampleOptionsBtn) {
        if (reflectionInit) {
            if (fMsgOwner == null && sampleMsgObj != null && !msgOwnerFieldName.isEmpty()) {
                try {
                    fMsgOwner = sampleMsgObj.getClass().getDeclaredField(msgOwnerFieldName);
                    fMsgOwner.setAccessible(true);
                } catch (Throwable ignored) {}
            }
            if (mAmiAddSubItem == null && sampleOptionsBtn != null && !amiAddSubItemMethodName.isEmpty()) {
                try {
                    mAmiAddSubItem = sampleOptionsBtn.getClass().getMethod(
                        amiAddSubItemMethodName,
                        Drawable.class, String.class, int.class, boolean.class, int.class
                    );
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
            if (sampleOptionsBtn != null && !amiAddSubItemMethodName.isEmpty()) {
                mAmiAddSubItem = sampleOptionsBtn.getClass().getMethod(
                    amiAddSubItemMethodName,
                    Drawable.class, String.class, int.class, boolean.class, int.class
                );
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
    // AudioPlayerAlert hooks
    // -------------------------------------------------------------------------

    public static void onAudioPlayerCreated(Object alertObj, Object optionsButtonObj) {
        if (alertObj == null || optionsButtonObj == null) return;
        try {
            Context ctx = extractContext(alertObj);
            if (ctx == null) return;
            VortexGramPrefs.init(ctx);
            ensureReflection(null, optionsButtonObj);
            if (mAmiAddSubItem == null) {
                VortexGramLogManager.w(ctx, "[AudioPlayer] addSubItem method unresolved, skipping menu inject");
                return;
            }
            boolean dark = VortexGramOneUi.isDark(ctx);
            int iconColor = dark ? 0xFFE5E9F0 : 0xFF333940;

            Object sleepView = mAmiAddSubItem.invoke(
                optionsButtonObj,
                createSleepTimerIcon(ctx, iconColor),
                formatSleepMenuLabel(ctx),
                OPTION_SLEEP_TIMER,
                false,
                0
            );
            if (sleepView instanceof View) {
                View v = (View) sleepView;
                v.setVisibility(VortexGramPrefs.isAudioSleepTimer(ctx) ? View.VISIBLE : View.GONE);
                sleepSubItemRef = new WeakReference<>(v);
            }

            Object lyricsView = mAmiAddSubItem.invoke(
                optionsButtonObj,
                createLyricsIcon(ctx, iconColor),
                VortexGramLocales.t(ctx, "audio_lyrics_menu"),
                OPTION_LYRICS,
                false,
                0
            );
            if (lyricsView instanceof View) {
                View v = (View) lyricsView;
                v.setVisibility(VortexGramPrefs.isAudioLyrics(ctx) ? View.VISIBLE : View.GONE);
                lyricsSubItemRef = new WeakReference<>(v);
            }
            VortexGramLogManager.i(ctx, "[AudioPlayer] menu injected (sleep=" + VortexGramPrefs.isAudioSleepTimer(ctx)
                + ", lyrics=" + VortexGramPrefs.isAudioLyrics(ctx) + ")");
        } catch (Throwable t) {
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx != null) VortexGramLogManager.e(ctx, "[AudioPlayer] onAudioPlayerCreated failed", t);
        }
    }

    public static void onAudioPlayerUpdated(Object alertObj) {
        try {
            Context ctx = extractContext(alertObj);
            if (ctx == null) return;
            refreshMenuItemsUi(ctx);
        } catch (Throwable ignored) {}
    }

    public static boolean onAudioPlayerMenuClick(Object alertObj, int itemId) {
        if (itemId != OPTION_SLEEP_TIMER && itemId != OPTION_LYRICS) {
            return false;
        }
        Context ctx = extractContext(alertObj);
        if (ctx == null) return true;
        if (itemId == OPTION_SLEEP_TIMER) {
            showSleepTimerDialog(ctx);
            return true;
        }
        if (itemId == OPTION_LYRICS) {
            showLyricsDialog(ctx);
            return true;
        }
        return false;
    }

    private static Context extractContext(Object alertObj) {
        if (alertObj instanceof Dialog) {
            return ((Dialog) alertObj).getContext();
        }
        return VortexGramPrefs.getAppContext();
    }

    private static void refreshMenuItemsUi(Context ctx) {
        View sleepV = sleepSubItemRef != null ? sleepSubItemRef.get() : null;
        if (sleepV != null) {
            boolean enabled = VortexGramPrefs.isAudioSleepTimer(ctx);
            sleepV.setVisibility(enabled ? View.VISIBLE : View.GONE);
            updateSubItemText(sleepV, formatSleepMenuLabel(ctx));
        }
        View lyricsV = lyricsSubItemRef != null ? lyricsSubItemRef.get() : null;
        if (lyricsV != null) {
            lyricsV.setVisibility(VortexGramPrefs.isAudioLyrics(ctx) ? View.VISIBLE : View.GONE);
        }
    }

    private static void updateSubItemText(View subItem, String text) {
        if (subItem == null || text == null) return;
        try {
            Method setText = subItem.getClass().getMethod("setText", CharSequence.class);
            setText.invoke(subItem, text);
            return;
        } catch (Throwable ignored) {}
        if (subItem instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) subItem;
            for (int i = 0; i < vg.getChildCount(); i++) {
                View child = vg.getChildAt(i);
                if (child instanceof TextView) {
                    ((TextView) child).setText(text);
                    return;
                }
            }
        }
    }

    private static String formatSleepMenuLabel(Context ctx) {
        String base = VortexGramLocales.t(ctx, "audio_sleep_timer_menu");
        if (!sleepTimerActive) return base;
        if (sleepEndOfTrack) {
            return base + " (" + VortexGramLocales.t(ctx, "audio_sleep_end_of_track_short") + ")";
        }
        long remMs = Math.max(0L, sleepEndUptimeMs - SystemClock.elapsedRealtime());
        return base + " (" + formatCountdown(remMs) + ")";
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

            // Fallback to filename when title is missing
            String title = meta.rawTitle;
            String artist = meta.rawArtist;
            if (title.isEmpty() && !fileName.isEmpty()) {
                title = stripExtension(fileName);
            }

            title = cleanTagNoise(title);
            artist = cleanTagNoise(artist);

            // Split "Artist - Title" when performer tag is missing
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
        s = s.replaceAll("(?i)\\|.*$", " ");
        s = s.replace('_', ' ');
        s = s.replaceAll("\\s{2,}", " ").trim();
        return s;
    }

    // -------------------------------------------------------------------------
    // Sleep Timer UI & Engine
    // -------------------------------------------------------------------------

    public static void showSleepTimerDialog(Context ctx) {
        if (ctx == null) return;
        boolean dark = VortexGramOneUi.isDark(ctx);
        int bgColor = dark ? 0xFF1C1F26 : 0xFFFFFFFF;
        int surfaceColor = dark ? 0xFF262A34 : 0xFFF2F4F7;
        int textColor = dark ? 0xFFF2F4F8 : 0xFF14181F;
        int subColor = dark ? 0xFF9AA3B2 : 0xFF5F6B7A;
        int accent = VortexGramOneUi.getAccentColor(ctx);
        int accentText = isLightColor(accent) ? 0xFF111418 : 0xFFFFFFFF;

        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(ctx, 20), dp(ctx, 20), dp(ctx, 20), dp(ctx, 16));
        GradientDrawable rootBg = new GradientDrawable();
        rootBg.setColor(bgColor);
        rootBg.setCornerRadius(dp(ctx, 24));
        root.setBackground(rootBg);

        TextView titleView = new TextView(ctx);
        titleView.setText(VortexGramLocales.t(ctx, "audio_sleep_timer_menu"));
        titleView.setTextColor(textColor);
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
        titleView.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(titleView);

        TextView statusView = new TextView(ctx);
        statusView.setTextColor(sleepTimerActive ? accent : subColor);
        statusView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        statusView.setPadding(0, dp(ctx, 4), 0, dp(ctx, 14));
        statusView.setText(buildSleepStatusText(ctx));
        root.addView(statusView);
        sleepDialogStatusRef = new WeakReference<>(statusView);

        AlertDialog dialog = new AlertDialog.Builder(ctx)
            .setView(root)
            .create();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        }

        // Preset buttons grid (2 columns: 15m, 30m / 45m, 60m)
        int[][] rows = new int[][] { {15, 30}, {45, 60} };
        for (int[] rowMins : rows) {
            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.bottomMargin = dp(ctx, 8);
            root.addView(row, rlp);

            for (int i = 0; i < rowMins.length; i++) {
                final int mins = rowMins[i];
                TextView btn = buildTileButton(ctx,
                    mins + " " + VortexGramLocales.t(ctx, "audio_sleep_min_short"),
                    surfaceColor, textColor);
                LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                    0, dp(ctx, 46), 1f);
                if (i == 0) blp.rightMargin = dp(ctx, 8);
                btn.setOnClickListener(v -> {
                    startSleepTimerMinutes(ctx, mins);
                    dialog.dismiss();
                });
                row.addView(btn, blp);
            }
        }

        // End of track button
        TextView endTrackBtn = buildTileButton(ctx,
            VortexGramLocales.t(ctx, "audio_sleep_end_of_track"),
            surfaceColor, textColor);
        LinearLayout.LayoutParams etLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 46));
        etLp.bottomMargin = dp(ctx, 8);
        endTrackBtn.setOnClickListener(v -> {
            startSleepTimerEndOfTrack(ctx);
            dialog.dismiss();
        });
        root.addView(endTrackBtn, etLp);

        // Custom minutes button
        TextView customBtn = buildTileButton(ctx,
            VortexGramLocales.t(ctx, "audio_sleep_custom"),
            surfaceColor, textColor);
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 46));
        cLp.bottomMargin = dp(ctx, 12);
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
            TextView offBtn = buildTileButton(ctx,
                VortexGramLocales.t(ctx, "audio_sleep_turn_off"),
                dark ? 0xFF3A2328 : 0xFFFDE8EC,
                dark ? 0xFFFF7B89 : 0xFFC62828);
            LinearLayout.LayoutParams offLp = new LinearLayout.LayoutParams(0, dp(ctx, 44), 1f);
            offLp.rightMargin = dp(ctx, 8);
            offBtn.setOnClickListener(v -> {
                cancelSleepTimer(ctx, true, "user");
                dialog.dismiss();
            });
            bottomRow.addView(offBtn, offLp);
        }

        TextView closeBtn = buildTileButton(ctx,
            VortexGramLocales.t(ctx, "btn_close"),
            accent, accentText);
        LinearLayout.LayoutParams closeLp = new LinearLayout.LayoutParams(0, dp(ctx, 44), 1f);
        closeBtn.setOnClickListener(v -> dialog.dismiss());
        bottomRow.addView(closeBtn, closeLp);

        dialog.setOnDismissListener(d -> sleepDialogStatusRef = null);
        dialog.show();
    }

    private static void showCustomSleepTimerDialog(Context ctx) {
        boolean dark = VortexGramOneUi.isDark(ctx);
        int bgColor = dark ? 0xFF1C1F26 : 0xFFFFFFFF;
        int surfaceColor = dark ? 0xFF262A34 : 0xFFF2F4F7;
        int textColor = dark ? 0xFFF2F4F8 : 0xFF14181F;
        int subColor = dark ? 0xFF9AA3B2 : 0xFF5F6B7A;
        int accent = VortexGramOneUi.getAccentColor(ctx);
        int accentText = isLightColor(accent) ? 0xFF111418 : 0xFFFFFFFF;

        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(ctx, 20), dp(ctx, 20), dp(ctx, 20), dp(ctx, 16));
        GradientDrawable rootBg = new GradientDrawable();
        rootBg.setColor(bgColor);
        rootBg.setCornerRadius(dp(ctx, 24));
        root.setBackground(rootBg);

        TextView titleView = new TextView(ctx);
        titleView.setText(VortexGramLocales.t(ctx, "audio_sleep_custom"));
        titleView.setTextColor(textColor);
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        titleView.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(titleView);

        EditText input = new EditText(ctx);
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        input.setHint(VortexGramLocales.t(ctx, "audio_sleep_custom_hint"));
        input.setHintTextColor(subColor);
        input.setTextColor(textColor);
        input.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        input.setPadding(dp(ctx, 14), dp(ctx, 12), dp(ctx, 14), dp(ctx, 12));
        GradientDrawable inBg = new GradientDrawable();
        inBg.setColor(surfaceColor);
        inBg.setCornerRadius(dp(ctx, 14));
        input.setBackground(inBg);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ilp.topMargin = dp(ctx, 14);
        ilp.bottomMargin = dp(ctx, 16);
        root.addView(input, ilp);

        AlertDialog dialog = new AlertDialog.Builder(ctx)
            .setView(root)
            .create();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
            dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        }

        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        root.addView(row);

        TextView cancelBtn = buildTileButton(ctx, VortexGramLocales.t(ctx, "btn_cancel"), surfaceColor, textColor);
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(0, dp(ctx, 44), 1f);
        cLp.rightMargin = dp(ctx, 8);
        cancelBtn.setOnClickListener(v -> dialog.dismiss());
        row.addView(cancelBtn, cLp);

        TextView okBtn = buildTileButton(ctx, VortexGramLocales.t(ctx, "audio_sleep_apply"), accent, accentText);
        LinearLayout.LayoutParams oLp = new LinearLayout.LayoutParams(0, dp(ctx, 44), 1f);
        okBtn.setOnClickListener(v -> {
            String raw = input.getText() != null ? input.getText().toString().trim() : "";
            int mins = 0;
            try { mins = Integer.parseInt(raw); } catch (Throwable ignored) {}
            if (mins < 1 || mins > 360) {
                Toast.makeText(ctx, VortexGramLocales.t(ctx, "audio_sleep_custom_hint"), Toast.LENGTH_SHORT).show();
                return;
            }
            startSleepTimerMinutes(ctx, mins);
            dialog.dismiss();
        });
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
        sleepPausedSinceMs = 0L;
        sleepEndUptimeMs = SystemClock.elapsedRealtime() + minutes * 60_000L;
        Object mc = getMediaController();
        if (mc != null) setAudioPlayerVolume(mc, 1.0f);
        startSleepTicker(ctx.getApplicationContext());
        refreshMenuItemsUi(ctx);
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
        sleepPausedSinceMs = 0L;
        sleepInitialTrackKey = meta.trackKey;
        setAudioPlayerVolume(mc, 1.0f);
        startSleepTicker(ctx.getApplicationContext());
        refreshMenuItemsUi(ctx);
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
        sleepPausedSinceMs = 0L;
        if (sleepFadeApplied) {
            Object mc = getMediaController();
            if (mc != null) setAudioPlayerVolume(mc, 1.0f);
            sleepFadeApplied = false;
        }
        if (ctx != null) {
            refreshMenuItemsUi(ctx);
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

                // Cancel automatically if playback stopped or manually paused for >2.5s
                if (mc == null || msgObj == null) {
                    cancelSleepTimer(appCtx, false, "playback_stopped");
                    return;
                }
                if (isMediaPaused(mc)) {
                    if (sleepPausedSinceMs == 0L) {
                        sleepPausedSinceMs = now;
                    } else if (now - sleepPausedSinceMs >= 2500L) {
                        cancelSleepTimer(appCtx, false, "manual_pause");
                        return;
                    }
                    mainHandler.postDelayed(this, 500L);
                    return;
                } else {
                    sleepPausedSinceMs = 0L;
                }

                if (sleepEndOfTrack) {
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
                } else {
                    long remMs = sleepEndUptimeMs - now;
                    if (remMs <= 0L) {
                        triggerSleepPause(appCtx, mc, msgObj, "countdown_finished");
                        return;
                    }
                    if (remMs <= FADE_OUT_MS) {
                        float vol = Math.max(0.05f, (float) remMs / (float) FADE_OUT_MS);
                        setAudioPlayerVolume(mc, vol);
                        sleepFadeApplied = true;
                    }
                }

                // Update dialog & menu label live
                TextView statusView = sleepDialogStatusRef != null ? sleepDialogStatusRef.get() : null;
                if (statusView != null) {
                    statusView.setText(buildSleepStatusText(appCtx));
                }
                View sleepV = sleepSubItemRef != null ? sleepSubItemRef.get() : null;
                if (sleepV != null && sleepV.isShown()) {
                    updateSubItemText(sleepV, formatSleepMenuLabel(appCtx));
                }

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
        sleepPausedSinceMs = 0L;
        pauseCurrentPlayback(mc, msgObj);
        VortexGramLogManager.i(appCtx, "[AudioPlayer] SleepTimer triggered pause reason=" + reason);
        // Restore volume slightly after pause so next manual play starts at full volume
        mainHandler.postDelayed(() -> {
            Object curMc = getMediaController();
            if (curMc != null) setAudioPlayerVolume(curMc, 1.0f);
            sleepFadeApplied = false;
            refreshMenuItemsUi(appCtx);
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
    }

    public static void showLyricsDialog(Context ctx) {
        if (ctx == null) return;
        Object mc = getMediaController();
        Object msgObj = getPlayingMessageObject(mc);
        TrackMeta meta = extractTrackMeta(msgObj);
        openLyricsSheet(ctx, meta.cleanArtist, meta.cleanTitle, meta.durationSec, meta.trackKey);
    }

    private static void openLyricsSheet(
        final Context ctx,
        final String initialArtist,
        final String initialTitle,
        final int durationSec,
        final String trackKey
    ) {
        boolean dark = VortexGramOneUi.isDark(ctx);
        int bgColor = dark ? 0xFF161920 : 0xFFFFFFFF;
        int surfaceColor = dark ? 0xFF232732 : 0xFFF2F4F7;
        int textColor = dark ? 0xFFF2F4F8 : 0xFF14181F;
        int subColor = dark ? 0xFF9AA3B2 : 0xFF5F6B7A;
        int dimLineColor = dark ? 0xFF778091 : 0xFF8C96A5;
        int accent = VortexGramOneUi.getAccentColor(ctx);
        int accentText = isLightColor(accent) ? 0xFF111418 : 0xFFFFFFFF;

        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(ctx, 18), dp(ctx, 18), dp(ctx, 18), dp(ctx, 14));
        GradientDrawable rootBg = new GradientDrawable();
        rootBg.setColor(bgColor);
        rootBg.setCornerRadius(dp(ctx, 24));
        root.setBackground(rootBg);

        // Header row: Track info + Search + Copy + Close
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
        trackTitleTv.setTextColor(textColor);
        trackTitleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        trackTitleTv.setTypeface(Typeface.DEFAULT_BOLD);
        trackTitleTv.setMaxLines(2);
        trackTitleTv.setEllipsize(TextUtils.TruncateAt.END);
        titleCol.addView(trackTitleTv);

        TextView artistTv = new TextView(ctx);
        artistTv.setText(initialArtist);
        artistTv.setTextColor(subColor);
        artistTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        artistTv.setMaxLines(1);
        artistTv.setEllipsize(TextUtils.TruncateAt.END);
        artistTv.setVisibility(initialArtist.isEmpty() ? View.GONE : View.VISIBLE);
        titleCol.addView(artistTv);

        final String[] currentCopyText = new String[] { "" };
        final String[] curArtistHolder = new String[] { initialArtist };
        final String[] curTitleHolder = new String[] { initialTitle };

        TextView searchBtn = buildSmallChipButton(ctx, VortexGramLocales.t(ctx, "audio_lyrics_search_btn"), surfaceColor, textColor);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(ctx, 34));
        sLp.leftMargin = dp(ctx, 8);
        header.addView(searchBtn, sLp);

        TextView copyBtn = buildSmallChipButton(ctx, VortexGramLocales.t(ctx, "audio_lyrics_copy_btn"), surfaceColor, textColor);
        LinearLayout.LayoutParams cpLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(ctx, 34));
        cpLp.leftMargin = dp(ctx, 6);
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
        div.setBackgroundColor(dark ? 0xFF282D38 : 0xFFE6EAF0);
        LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 1));
        dLp.topMargin = dp(ctx, 12);
        dLp.bottomMargin = dp(ctx, 10);
        root.addView(div, dLp);

        // Body container with fixed comfortable height
        int screenH = ctx.getResources().getDisplayMetrics().heightPixels;
        int bodyHeight = Math.min(dp(ctx, 460), (int) (screenH * 0.58f));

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
        loadingTv.setTextColor(subColor);
        loadingTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        loadingTv.setPadding(0, dp(ctx, 10), 0, 0);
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
        lyricsContainer.setPadding(dp(ctx, 4), dp(ctx, 12), dp(ctx, 4), dp(ctx, 48));
        scrollView.addView(lyricsContainer, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        bodyFrame.addView(scrollView, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Footer row: source badge + Close button
        LinearLayout footer = new LinearLayout(ctx);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams fLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        fLp.topMargin = dp(ctx, 10);
        root.addView(footer, fLp);

        TextView sourceTv = new TextView(ctx);
        sourceTv.setText("LRCLIB");
        sourceTv.setTextColor(subColor);
        sourceTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        footer.addView(sourceTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView closeBtn = buildSmallChipButton(ctx, VortexGramLocales.t(ctx, "btn_close"), accent, accentText);
        footer.addView(closeBtn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(ctx, 38)));

        AlertDialog dialog = new AlertDialog.Builder(ctx)
            .setView(root)
            .create();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        }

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

        // Helper to render a LyricsResult into the dialog
        final LyricsRenderCallback renderCallback = (res, errMsg) -> mainHandler.post(() -> {
            if (dismissed[0]) return;
            stopSyncTicker.run();
            loadingBox.setVisibility(View.GONE);
            lyricsContainer.removeAllViews();
            scrollView.setVisibility(View.VISIBLE);
            scrollView.scrollTo(0, 0);

            if (res == null) {
                copyBtn.setVisibility(View.GONE);
                currentCopyText[0] = "";
                TextView emptyTv = new TextView(ctx);
                emptyTv.setText(errMsg != null ? errMsg : VortexGramLocales.t(ctx, "audio_lyrics_not_found"));
                emptyTv.setTextColor(subColor);
                emptyTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
                emptyTv.setGravity(Gravity.CENTER);
                emptyTv.setPadding(dp(ctx, 12), dp(ctx, 48), dp(ctx, 12), dp(ctx, 20));
                lyricsContainer.addView(emptyTv);

                TextView retryBtn = buildTileButton(ctx, VortexGramLocales.t(ctx, "audio_lyrics_manual_search"), accent, accentText);
                LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(ctx, 42));
                rLp.gravity = Gravity.CENTER_HORIZONTAL;
                retryBtn.setPadding(dp(ctx, 20), 0, dp(ctx, 20), 0);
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
                instTv.setTextColor(subColor);
                instTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
                instTv.setGravity(Gravity.CENTER);
                instTv.setPadding(dp(ctx, 12), dp(ctx, 64), dp(ctx, 12), dp(ctx, 24));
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
                    tv.setTextColor(dimLineColor);
                    tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
                    tv.setLineSpacing(dp(ctx, 3), 1.0f);
                    tv.setPadding(dp(ctx, 6), dp(ctx, 7), dp(ctx, 6), dp(ctx, 7));
                    lyricsContainer.addView(tv);
                    lineViews.add(tv);
                }
                currentCopyText[0] = copySb.toString();
                copyBtn.setVisibility(View.VISIBLE);

                final int[] lastActiveIdx = new int[] { -1 };
                syncTickerHolder[0] = new Runnable() {
                    @Override
                    public void run() {
                        if (dismissed[0]) return;
                        Object mc = getMediaController();
                        Object curMsg = getPlayingMessageObject(mc);
                        long posMs = getCurrentPositionMs(mc, curMsg);
                        if (posMs >= 0) {
                            int active = findActiveLrcIndex(synced, posMs);
                            if (active != lastActiveIdx[0]) {
                                if (lastActiveIdx[0] >= 0 && lastActiveIdx[0] < lineViews.size()) {
                                    TextView prev = lineViews.get(lastActiveIdx[0]);
                                    prev.setTextColor(dimLineColor);
                                    prev.setTypeface(Typeface.DEFAULT);
                                    prev.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
                                }
                                if (active >= 0 && active < lineViews.size()) {
                                    TextView cur = lineViews.get(active);
                                    cur.setTextColor(accent);
                                    cur.setTypeface(Typeface.DEFAULT_BOLD);
                                    cur.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
                                    if (SystemClock.elapsedRealtime() > manualScrollUntil[0]) {
                                        int targetY = Math.max(0, cur.getTop() - scrollView.getHeight() / 3);
                                        scrollView.smoothScrollTo(0, targetY);
                                    }
                                }
                                lastActiveIdx[0] = active;
                            }
                        }
                        mainHandler.postDelayed(this, 220L);
                    }
                };
                mainHandler.post(syncTickerHolder[0]);
            } else if (!res.plainLyrics.trim().isEmpty()) {
                currentCopyText[0] = res.plainLyrics.trim();
                copyBtn.setVisibility(View.VISIBLE);
                TextView plainTv = new TextView(ctx);
                plainTv.setText(currentCopyText[0]);
                plainTv.setTextColor(textColor);
                plainTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
                plainTv.setLineSpacing(dp(ctx, 5), 1.0f);
                plainTv.setTextIsSelectable(true);
                lyricsContainer.addView(plainTv);
            } else {
                copyBtn.setVisibility(View.GONE);
                currentCopyText[0] = "";
                TextView emptyTv = new TextView(ctx);
                emptyTv.setText(VortexGramLocales.t(ctx, "audio_lyrics_not_found"));
                emptyTv.setTextColor(subColor);
                emptyTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
                emptyTv.setGravity(Gravity.CENTER);
                emptyTv.setPadding(dp(ctx, 12), dp(ctx, 48), dp(ctx, 12), dp(ctx, 20));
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

        // Start fetch in background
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
                LyricsResult res = fetchLyricsFromLrclib(initialArtist, initialTitle, durationSec);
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
        boolean dark = VortexGramOneUi.isDark(ctx);
        int bgColor = dark ? 0xFF1C1F26 : 0xFFFFFFFF;
        int surfaceColor = dark ? 0xFF262A34 : 0xFFF2F4F7;
        int textColor = dark ? 0xFFF2F4F8 : 0xFF14181F;
        int subColor = dark ? 0xFF9AA3B2 : 0xFF5F6B7A;
        int accent = VortexGramOneUi.getAccentColor(ctx);
        int accentText = isLightColor(accent) ? 0xFF111418 : 0xFFFFFFFF;

        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(ctx, 18), dp(ctx, 18), dp(ctx, 18), dp(ctx, 14));
        GradientDrawable rootBg = new GradientDrawable();
        rootBg.setColor(bgColor);
        rootBg.setCornerRadius(dp(ctx, 24));
        root.setBackground(rootBg);

        TextView titleTv = new TextView(ctx);
        titleTv.setText(VortexGramLocales.t(ctx, "audio_lyrics_manual_search"));
        titleTv.setTextColor(textColor);
        titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        titleTv.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(titleTv);

        EditText queryInput = new EditText(ctx);
        String prefill = (artist.isEmpty() ? "" : artist + " ") + title;
        queryInput.setText(prefill.trim());
        queryInput.setHint(VortexGramLocales.t(ctx, "audio_lyrics_search_hint"));
        queryInput.setHintTextColor(subColor);
        queryInput.setTextColor(textColor);
        queryInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        queryInput.setSingleLine(true);
        queryInput.setPadding(dp(ctx, 14), dp(ctx, 11), dp(ctx, 14), dp(ctx, 11));
        GradientDrawable inBg = new GradientDrawable();
        inBg.setColor(surfaceColor);
        inBg.setCornerRadius(dp(ctx, 14));
        queryInput.setBackground(inBg);
        LinearLayout.LayoutParams qLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        qLp.topMargin = dp(ctx, 12);
        qLp.bottomMargin = dp(ctx, 10);
        root.addView(queryInput, qLp);

        TextView goBtn = buildTileButton(ctx, VortexGramLocales.t(ctx, "audio_lyrics_search_btn"), accent, accentText);
        LinearLayout.LayoutParams gLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 42));
        gLp.bottomMargin = dp(ctx, 10);
        root.addView(goBtn, gLp);

        ScrollView resultsScroll = new ScrollView(ctx);
        LinearLayout resultsList = new LinearLayout(ctx);
        resultsList.setOrientation(LinearLayout.VERTICAL);
        resultsScroll.addView(resultsList);
        LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 260));
        root.addView(resultsScroll, rLp);

        AlertDialog dialog = new AlertDialog.Builder(ctx)
            .setView(root)
            .create();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        }

        goBtn.setOnClickListener(v -> {
            String q = queryInput.getText() != null ? queryInput.getText().toString().trim() : "";
            if (q.isEmpty()) return;
            resultsList.removeAllViews();
            TextView loading = new TextView(ctx);
            loading.setText(VortexGramLocales.t(ctx, "audio_lyrics_loading"));
            loading.setTextColor(subColor);
            loading.setGravity(Gravity.CENTER);
            loading.setPadding(0, dp(ctx, 24), 0, 0);
            resultsList.addView(loading);

            netExecutor.execute(() -> {
                List<LyricsResult> items = searchLrclibCandidates(q);
                mainHandler.post(() -> {
                    resultsList.removeAllViews();
                    if (items.isEmpty()) {
                        TextView empty = new TextView(ctx);
                        empty.setText(VortexGramLocales.t(ctx, "audio_lyrics_not_found"));
                        empty.setTextColor(subColor);
                        empty.setGravity(Gravity.CENTER);
                        empty.setPadding(0, dp(ctx, 24), 0, 0);
                        resultsList.addView(empty);
                        return;
                    }
                    int count = Math.min(items.size(), 10);
                    for (int i = 0; i < count; i++) {
                        final LyricsResult item = items.get(i);
                        LinearLayout row = new LinearLayout(ctx);
                        row.setOrientation(LinearLayout.VERTICAL);
                        row.setPadding(dp(ctx, 12), dp(ctx, 10), dp(ctx, 12), dp(ctx, 10));
                        GradientDrawable rowBg = new GradientDrawable();
                        rowBg.setColor(surfaceColor);
                        rowBg.setCornerRadius(dp(ctx, 12));
                        row.setBackground(rowBg);
                        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                        rowLp.bottomMargin = dp(ctx, 6);

                        TextView t1 = new TextView(ctx);
                        String badge = !item.syncedLyrics.isEmpty() ? "[LRC] " : (item.instrumental ? "[INST] " : "[TXT] ");
                        t1.setText(badge + item.trackName);
                        t1.setTextColor(textColor);
                        t1.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
                        t1.setTypeface(Typeface.DEFAULT_BOLD);
                        t1.setMaxLines(1);
                        t1.setEllipsize(TextUtils.TruncateAt.END);
                        row.addView(t1);

                        TextView t2 = new TextView(ctx);
                        String durStr = item.durationSec > 0 ? " (" + formatCountdown(item.durationSec * 1000L) + ")" : "";
                        t2.setText(item.artistName + durStr);
                        t2.setTextColor(subColor);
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
        });

        dialog.show();
    }

    private static LyricsResult fetchLyricsFromLrclib(String artist, String title, int durationSec) throws Exception {
        // 1. Exact /api/get when both artist & title exist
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
        // 2. Fallback /api/search
        String q = (artist.isEmpty() ? "" : artist + " ") + title;
        List<LyricsResult> candidates = searchLrclibCandidates(q.trim());
        if (candidates.isEmpty()) return null;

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

    private static int findActiveLrcIndex(List<LrcLine> lines, long posMs) {
        int lo = 0;
        int hi = lines.size() - 1;
        int ans = -1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            if (lines.get(mid).timeMs <= posMs + 150L) {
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

    private static TextView buildTileButton(Context ctx, String label, int bgColor, int textColor) {
        TextView tv = new TextView(ctx);
        tv.setText(label);
        tv.setTextColor(textColor);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setGravity(Gravity.CENTER);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(bgColor);
        bg.setCornerRadius(dp(ctx, 14));
        tv.setBackground(bg);
        return tv;
    }

    private static TextView buildSmallChipButton(Context ctx, String label, int bgColor, int textColor) {
        TextView tv = new TextView(ctx);
        tv.setText(label);
        tv.setTextColor(textColor);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(ctx, 12), 0, dp(ctx, 12), 0);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(bgColor);
        bg.setCornerRadius(dp(ctx, 12));
        tv.setBackground(bg);
        return tv;
    }

    private static boolean isLightColor(int color) {
        double lum = (0.299 * Color.red(color) + 0.587 * Color.green(color) + 0.114 * Color.blue(color)) / 255.0;
        return lum > 0.60;
    }

    private static int dp(Context ctx, float value) {
        return Math.round(TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, value, ctx.getResources().getDisplayMetrics()));
    }

    private static Drawable createSleepTimerIcon(Context ctx, int color) {
        final int size = dp(ctx, 24);
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(color);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(dp(ctx, 1.9f));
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
                // Clock circle
                canvas.drawCircle(cx, cy, r, p);
                // Top crown
                canvas.drawLine(cx - r * 0.35f, cy - r * 1.25f, cx + r * 0.35f, cy - r * 1.25f, p);
                // Hands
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
