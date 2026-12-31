package dev.vortexnode.vortexgram.extension;

import android.app.Dialog;
import android.media.audiofx.Equalizer;
import android.media.audiofx.BassBoost;
import android.media.audiofx.AudioEffect;
import android.content.SharedPreferences;
import android.content.Intent;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RectF;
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
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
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
import java.util.Iterator;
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
 *  - Bottom Action Dock inside AudioPlayerAlert replacing wide "Add to Profile" with:
 *    [Sleep Timer (live countdown, long-press cancel)] + [Lyrics] + [compact Profile icon]
 *  - Native Telegram-themed BottomSheet dialogs (Sleep Timer, Custom Time, Synced Lyrics, Manual Search)
 *  - Sleep Timer (15/30/45/60 min, End of Track, Custom minutes) with 5s smooth fade-out
 *    that stays active across pauses until completed, turned off, or playback is closed
 *  - Synced & Plain Lyrics via LRCLIB (lrclib.net) with smart multi-segment YouTube/Telegram tag
 *    cleaning, tap-to-seek on synced lines, -0.5s/+0.5s sync offset, bilingual karaoke translation
 *    (Google NMT) to device language, manual search picker, copy, and local LRU disk cache.
 */
public final class VortexGramAudioPlayer {

    private static final String LRCLIB_UA = "VortexGram/0.1.0 (https://github.com/vortexnode/VortexGram)";
    private static final int MAX_CACHE_FILES = 100;
    private static final long FADE_OUT_MS = 5000L;
    static final long LYRICS_BASE_LEAD_MS = 750L;
    private static final String TAG_ACTION_DOCK = "vg_audio_action_dock";

    // Structural bridge populated by MediaAndAudioEnhancerPatch
    private static volatile String bridgeStatus = "none";
    private static volatile String mcGetInstanceName = "";
    private static volatile String mcPauseMessageName = "";
    private static volatile String mcPlayingMsgFieldName = "";
    private static volatile String mcAudioPlayerFieldName = "";
    private static volatile String mcIsPausedMethodName = "";
    private static volatile String mcGetCurPosMethodName = "";
    private static volatile String mcSeekToProgressMethodName = "";
    private static volatile String mcSetPlaybackSpeedMethodName = "";
    private static volatile String mcPlaybackSpeedFieldName = "";
    private static volatile String mcPlaylistFieldName = "";
    private static volatile String mcPlayMessageMethodName = "";
    private static volatile String vpSetVolumeMethodName = "";
    private static volatile String msgOwnerFieldName = "";
    private static volatile String alertAddProfileFieldName = "";
    private static volatile String alertInProfileFieldName = "";
    private static volatile String alertButtonsFieldName = "";
    private static volatile String alertCoverViewFieldName = "";

    private static volatile boolean reflectionInit = false;
    private static Method mMcGetInstance;
    private static Method mMcPauseMessage;
    private static Field fMcPlayingMsg;
    private static Field fMcAudioPlayer;
    private static Method mMcIsPaused;
    private static Method mMcGetCurPos;
    private static Method mMcSeekToProgress;
    private static Method mMcSetPlaybackSpeed;
    private static Field fMcPlaybackSpeed;
    private static Field fMcPlaylist;
    private static Method mMcPlayMessage;
    private static Method mVpSetVolume;
    private static Field fMsgOwner;
    private static Field fAlertAddProfile;
    private static Field fAlertInProfile;
    private static Field fAlertButtons;
    private static Field fAlertCoverView;
    private static WeakReference<Runnable> vortexTimerListenerRef = null;
    private static WeakReference<Object> sLastAlertRef = null;

    // Sleep timer state
    static final Handler mainHandler = new Handler(Looper.getMainLooper());
    static final ExecutorService netExecutor = Executors.newFixedThreadPool(2);
    private static volatile boolean sleepTimerActive = false;
    private static volatile boolean sleepEndOfTrack = false;
    private static volatile long sleepEndUptimeMs = 0L;
    private static volatile String sleepInitialTrackKey = "";
    private static volatile boolean sleepFadeApplied = false;
    private static Runnable sleepTickRunnable = null;
    private static WeakReference<TextView> sleepDialogStatusRef = null;

    // Live bottom dock Sleep Timer button references (weak to prevent any AudioPlayerAlert leak)
    private static WeakReference<LinearLayout> playerBadgeRootRef = null;
    private static WeakReference<ImageView> playerBadgeIconRef = null;
    private static WeakReference<TextView> playerBadgeTextRef = null;

    private static final Pattern LRC_LINE_PATTERN = Pattern.compile("\\[(\\d{1,2}):(\\d{2})(?:\\.(\\d{1,3}))?\\]");

    private VortexGramAudioPlayer() {}

    public static void registerAudioPlayerBridge(String packed) {
        if (packed == null || packed.isEmpty()) return;
        String[] parts = packed.split("\\|", -1);
        if (parts.length >= 18) {
            bridgeStatus = parts[0];
            mcGetInstanceName = parts[1];
            mcPauseMessageName = parts[2];
            mcPlayingMsgFieldName = parts[3];
            mcAudioPlayerFieldName = parts[4];
            mcIsPausedMethodName = parts[5];
            mcGetCurPosMethodName = parts[6];
            mcSeekToProgressMethodName = parts[7];
            mcSetPlaybackSpeedMethodName = parts[8];
            mcPlaybackSpeedFieldName = parts[9];
            mcPlaylistFieldName = parts[10];
            mcPlayMessageMethodName = parts[11];
            vpSetVolumeMethodName = parts[12];
            msgOwnerFieldName = parts[13];
            alertAddProfileFieldName = parts[14];
            alertInProfileFieldName = parts[15];
            alertButtonsFieldName = parts[16];
            alertCoverViewFieldName = parts[17];
            reflectionInit = false;
            fAlertAddProfile = null;
            fAlertInProfile = null;
            fAlertButtons = null;
            fAlertCoverView = null;
        }
        Context ctx = VortexGramPrefs.getAppContext();
        if (ctx != null) {
            VortexGramLogManager.i(ctx, "[AudioPlayer] bridge=" + bridgeStatus);
        }
    }

    public static String getBridgeStatus() {
        return bridgeStatus;
    }

    private static void ensureReflection(Object sampleMsgObj) {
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
            if (!mcSeekToProgressMethodName.isEmpty()) {
                for (Method m : mcClass.getDeclaredMethods()) {
                    if (m.getName().equals(mcSeekToProgressMethodName)
                        && m.getParameterTypes().length == 2
                        && m.getParameterTypes()[1] == float.class) {
                        mMcSeekToProgress = m;
                        mMcSeekToProgress.setAccessible(true);
                        break;
                    }
                }
            }
            if (!mcSetPlaybackSpeedMethodName.isEmpty()) {
                try {
                    mMcSetPlaybackSpeed = mcClass.getDeclaredMethod(mcSetPlaybackSpeedMethodName, boolean.class, float.class);
                    mMcSetPlaybackSpeed.setAccessible(true);
                } catch (Throwable ignored) {}
            }
            if (!mcPlaybackSpeedFieldName.isEmpty()) {
                try {
                    fMcPlaybackSpeed = mcClass.getDeclaredField(mcPlaybackSpeedFieldName);
                    fMcPlaybackSpeed.setAccessible(true);
                } catch (Throwable ignored) {}
            }
            if (!mcPlaylistFieldName.isEmpty()) {
                try {
                    fMcPlaylist = mcClass.getDeclaredField(mcPlaylistFieldName);
                    fMcPlaylist.setAccessible(true);
                } catch (Throwable ignored) {}
            }
            if (!mcPlayMessageMethodName.isEmpty()) {
                for (Method m : mcClass.getDeclaredMethods()) {
                    if (m.getName().equals(mcPlayMessageMethodName)
                        && m.getParameterTypes().length == 1
                        && m.getReturnType() == boolean.class) {
                        mMcPlayMessage = m;
                        mMcPlayMessage.setAccessible(true);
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
    // AudioPlayerAlert.<init> bottom Action Dock (Timer + Lyrics + Profile)
    // -------------------------------------------------------------------------

    public static void onAudioPlayerCreated(Object alertObj) {
        if (alertObj == null) return;
        try {
            final Context ctx = extractContext(alertObj);
            if (ctx == null) return;
            VortexGramPrefs.init(ctx);
            sLastAlertRef = new WeakReference<>(alertObj);
            VortexLockPlayerActivity.syncReceiverState(ctx);
            if (VortexGramPrefs.isVortexAudioPlayer(ctx)) {
                VortexGramPlayerView.attach(alertObj, ctx);
                return;
            }
            if (alertAddProfileFieldName.isEmpty()) return;
            boolean showSleep = VortexGramPrefs.isAudioSleepTimer(ctx);
            boolean showLyrics = VortexGramPrefs.isAudioLyrics(ctx);
            if (!showSleep && !showLyrics) return;

            if (fAlertAddProfile == null) {
                fAlertAddProfile = alertObj.getClass().getDeclaredField(alertAddProfileFieldName);
                fAlertAddProfile.setAccessible(true);
            }
            Object addObj = fAlertAddProfile.get(alertObj);
            if (!(addObj instanceof View)) return;
            final View addProfileBtn = (View) addObj;

            View inProfileBtnTemp = null;
            if (!alertInProfileFieldName.isEmpty()) {
                try {
                    if (fAlertInProfile == null) {
                        fAlertInProfile = alertObj.getClass().getDeclaredField(alertInProfileFieldName);
                        fAlertInProfile.setAccessible(true);
                    }
                    Object inObj = fAlertInProfile.get(alertObj);
                    if (inObj instanceof View) {
                        inProfileBtnTemp = (View) inObj;
                    }
                } catch (Throwable ignored) {}
            }
            final View inProfileBtn = inProfileBtnTemp;

            if (!(addProfileBtn.getParent() instanceof ViewGroup)) return;
            ViewGroup parent = (ViewGroup) addProfileBtn.getParent();

            View existing = parent.findViewWithTag(TAG_ACTION_DOCK);
            if (existing != null) {
                parent.removeView(existing);
            }

            // Keep stock profile buttons alive for native J0(Z) state & clicks, shifted off-screen
            float hideOffset = dp(ctx, 220);
            addProfileBtn.setTranslationY(hideOffset);
            if (inProfileBtn != null) {
                inProfileBtn.setTranslationY(hideOffset);
            }

            SheetPalette pal = SheetPalette.from(ctx);

            LinearLayout dock = new LinearLayout(ctx);
            dock.setTag(TAG_ACTION_DOCK);
            dock.setOrientation(LinearLayout.HORIZONTAL);
            dock.setGravity(Gravity.CENTER_VERTICAL);
            dock.setClickable(true);

            // 1. Sleep Timer button (wide, dynamic countdown, long-press to turn off)
            if (showSleep) {
                LinearLayout sleepBtn = new LinearLayout(ctx);
                sleepBtn.setOrientation(LinearLayout.HORIZONTAL);
                sleepBtn.setGravity(Gravity.CENTER);
                sleepBtn.setClickable(true);
                sleepBtn.setFocusable(true);
                sleepBtn.setContentDescription(VortexGramLocales.t(ctx, "audio_sleep_timer_menu"));

                ImageView iconView = new ImageView(ctx);
                iconView.setScaleType(ImageView.ScaleType.FIT_CENTER);
                int iconSize = dp(ctx, 18);
                sleepBtn.addView(iconView, new LinearLayout.LayoutParams(iconSize, iconSize));

                TextView timerText = new TextView(ctx);
                timerText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
                timerText.setTypeface(Typeface.DEFAULT_BOLD);
                timerText.setSingleLine(true);
                timerText.setEllipsize(TextUtils.TruncateAt.END);
                timerText.setIncludeFontPadding(false);
                LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                tLp.leftMargin = dp(ctx, 7);
                sleepBtn.addView(timerText, tLp);

                sleepBtn.setOnClickListener(v -> showSleepTimerDialog(ctx));
                sleepBtn.setOnLongClickListener(v -> {
                    if (sleepTimerActive) {
                        v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                        cancelSleepTimer(ctx, true, "long_press");
                        return true;
                    }
                    return false;
                });

                LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
                dock.addView(sleepBtn, sLp);

                playerBadgeRootRef = new WeakReference<>(sleepBtn);
                playerBadgeIconRef = new WeakReference<>(iconView);
                playerBadgeTextRef = new WeakReference<>(timerText);
            } else {
                playerBadgeRootRef = null;
                playerBadgeIconRef = null;
                playerBadgeTextRef = null;
            }

            // 2. Lyrics button (wide)
            if (showLyrics) {
                LinearLayout lyricsBtn = new LinearLayout(ctx);
                lyricsBtn.setOrientation(LinearLayout.HORIZONTAL);
                lyricsBtn.setGravity(Gravity.CENTER);
                lyricsBtn.setClickable(true);
                lyricsBtn.setFocusable(true);
                lyricsBtn.setPadding(dp(ctx, 10), 0, dp(ctx, 10), 0);
                lyricsBtn.setContentDescription(VortexGramLocales.t(ctx, "audio_lyrics_menu"));

                int fg = withAlpha(pal.text, pal.dark ? 235 : 225);
                GradientDrawable lBg = new GradientDrawable();
                lBg.setColor(pal.surface);
                lBg.setCornerRadius(dp(ctx, 14));
                lBg.setStroke(Math.max(1, dp(ctx, 1)), withAlpha(pal.text, pal.dark ? 45 : 32));
                GradientDrawable lMask = new GradientDrawable();
                lMask.setColor(Color.WHITE);
                lMask.setCornerRadius(dp(ctx, 14));
                lyricsBtn.setBackground(new RippleDrawable(ColorStateList.valueOf(pal.ripple), lBg, lMask));

                ImageView lIcon = new ImageView(ctx);
                lIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
                lIcon.setImageDrawable(createLyricsIcon(ctx, fg));
                int lIconSize = dp(ctx, 18);
                lyricsBtn.addView(lIcon, new LinearLayout.LayoutParams(lIconSize, lIconSize));

                TextView lText = new TextView(ctx);
                lText.setText(VortexGramLocales.t(ctx, "audio_lyrics_menu"));
                lText.setTextColor(fg);
                lText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
                lText.setTypeface(Typeface.DEFAULT_BOLD);
                lText.setSingleLine(true);
                lText.setEllipsize(TextUtils.TruncateAt.END);
                lText.setIncludeFontPadding(false);
                LinearLayout.LayoutParams ltLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                ltLp.leftMargin = dp(ctx, 7);
                lyricsBtn.addView(lText, ltLp);

                lyricsBtn.setOnClickListener(v -> showLyricsDialog(ctx));

                LinearLayout.LayoutParams lLp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
                if (showSleep) lLp.leftMargin = dp(ctx, 8);
                dock.addView(lyricsBtn, lLp);
            }

            // 3. Compact "Add to Profile" icon button on the right (42x42dp, high contrast)
            FrameLayout profileBtn = new FrameLayout(ctx);
            profileBtn.setClickable(true);
            profileBtn.setFocusable(true);
            int accentBg = pal.playerAccent;
            int accentFg = isLightColor(accentBg) ? 0xFF111418 : 0xFFFFFFFF;
            profileBtn.setBackground(createRippleDrawable(ctx, accentBg, pal.ripple, 14));

            ImageView pIcon = new ImageView(ctx);
            pIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
            pIcon.setImageDrawable(createProfileMusicIcon(ctx, accentFg));
            profileBtn.addView(pIcon, new FrameLayout.LayoutParams(dp(ctx, 20), dp(ctx, 20), Gravity.CENTER));

            profileBtn.setOnClickListener(v -> {
                if (inProfileBtn != null && inProfileBtn.getVisibility() == View.VISIBLE && inProfileBtn.getAlpha() > 0.5f) {
                    inProfileBtn.callOnClick();
                } else {
                    addProfileBtn.callOnClick();
                }
            });

            LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(dp(ctx, 42), dp(ctx, 42));
            pLp.leftMargin = dp(ctx, 8);
            dock.addView(profileBtn, pLp);

            FrameLayout.LayoutParams dockLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(ctx, 42),
                Gravity.BOTTOM | Gravity.FILL_HORIZONTAL
            );
            int m12 = dp(ctx, 12);
            dockLp.setMargins(m12, m12, m12, m12);
            parent.addView(dock, dockLp);

            if (showSleep) {
                updatePlayerTimerBadge(ctx);
            }
            VortexGramLogManager.i(ctx, "[AudioPlayer] Bottom action dock attached (sleep=" + showSleep + ", lyrics=" + showLyrics + ")");
        } catch (Throwable t) {
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx != null) VortexGramLogManager.e(ctx, "[AudioPlayer] onAudioPlayerCreated failed", t);
        }
    }

    static void setVortexTimerListener(Runnable r) {
        vortexTimerListenerRef = r != null ? new WeakReference<>(r) : null;
    }

    static boolean isSleepTimerActive() {
        return sleepTimerActive;
    }

    private static void updatePlayerTimerBadge(Context ctx) {
        Runnable vl = vortexTimerListenerRef != null ? vortexTimerListenerRef.get() : null;
        if (vl != null) {
            try { vl.run(); } catch (Throwable ignored) {}
        }
        LinearLayout btn = playerBadgeRootRef != null ? playerBadgeRootRef.get() : null;
        ImageView iconView = playerBadgeIconRef != null ? playerBadgeIconRef.get() : null;
        TextView timerText = playerBadgeTextRef != null ? playerBadgeTextRef.get() : null;
        if (btn == null || iconView == null || timerText == null) return;
        Context c = btn.getContext() != null ? btn.getContext() : ctx;
        if (c == null) return;

        SheetPalette pal = SheetPalette.from(c);
        int idleFg = withAlpha(pal.text, pal.dark ? 235 : 225);
        int activeBg = pal.playerAccent;
        int activeFg = isLightColor(activeBg) ? 0xFF111418 : 0xFFFFFFFF;

        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(c, 14));

        if (sleepTimerActive) {
            bg.setColor(activeBg);
            btn.setPadding(dp(c, 10), 0, dp(c, 10), 0);
            iconView.setImageDrawable(createSleepTimerIcon(c, activeFg, 2.2f));
            timerText.setTextColor(activeFg);
            timerText.setText(formatSleepBadgeText(c));
        } else {
            bg.setColor(pal.surface);
            bg.setStroke(Math.max(1, dp(c, 1)), withAlpha(pal.text, pal.dark ? 45 : 32));
            btn.setPadding(dp(c, 10), 0, dp(c, 10), 0);
            iconView.setImageDrawable(createSleepTimerIcon(c, idleFg, 2.2f));
            timerText.setTextColor(idleFg);
            timerText.setText(VortexGramLocales.t(c, "audio_sleep_timer_menu"));
        }

        GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        mask.setCornerRadius(dp(c, 14));
        btn.setBackground(new RippleDrawable(ColorStateList.valueOf(pal.ripple), bg, mask));
    }

    static String formatSleepBadgeText(Context ctx) {
        if (!sleepTimerActive) return "";
        if (sleepEndOfTrack) {
            return VortexGramLocales.t(ctx, "audio_sleep_end_of_track_short");
        }
        long remMs = Math.max(0L, sleepEndUptimeMs - SystemClock.elapsedRealtime());
        return formatCountdown(remMs);
    }

    private static Context extractContext(Object alertObj) {
        if (alertObj instanceof Dialog) {
            return ((Dialog) alertObj).getContext();
        }
        return VortexGramPrefs.getAppContext();
    }

    static String formatCountdown(long ms) {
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

    static Object getMediaController() {
        ensureReflection(null);
        if (mMcGetInstance == null) return null;
        try {
            return mMcGetInstance.invoke(null);
        } catch (Throwable ignored) {
            return null;
        }
    }

    static Object getPlayingMessageObject(Object mc) {
        if (mc == null || fMcPlayingMsg == null) return null;
        try {
            return fMcPlayingMsg.get(mc);
        } catch (Throwable ignored) {
            return null;
        }
    }

    static boolean isMediaPaused(Object mc) {
        if (mc == null || mMcIsPaused == null) return false;
        try {
            Object res = mMcIsPaused.invoke(mc);
            return res instanceof Boolean && (Boolean) res;
        } catch (Throwable ignored) {
            return false;
        }
    }

    static boolean isMusicTrackActive() {
        Object mc = getMediaController();
        Object msgObj = getPlayingMessageObject(mc);
        if (mc == null || msgObj == null) return false;
        TrackMeta meta = extractTrackMeta(msgObj);
        return !meta.isVoice;
    }

    static boolean isMusicPlayingNow() {
        Object mc = getMediaController();
        Object msgObj = getPlayingMessageObject(mc);
        if (mc == null || msgObj == null) return false;
        if (isMediaPaused(mc)) return false;
        TrackMeta meta = extractTrackMeta(msgObj);
        return !meta.isVoice;
    }

    static void togglePlayPause(Context ctx) {
        Object mc = getMediaController();
        Object msgObj = getPlayingMessageObject(mc);
        if (mc == null || msgObj == null) return;
        if (isMediaPaused(mc)) {
            playQueueItem(ctx, msgObj);
        } else {
            pauseCurrentPlayback(mc, msgObj);
        }
    }

    static Bitmap getCurrentCoverBitmap() {
        WeakReference<Object> ref = sLastAlertRef;
        Object alertObj = ref != null ? ref.get() : null;
        if (alertObj != null) {
            Bitmap b = getAlertCoverBitmap(alertObj);
            if (b != null && !b.isRecycled()) return b;
        }
        try {
            Object mc = getMediaController();
            if (mc != null) {
                Method mInfo = mc.getClass().getMethod("getAudioInfo");
                Object info = mInfo.invoke(mc);
                if (info != null) {
                    for (String name : new String[]{"getCover", "getSmallCover"}) {
                        try {
                            Method mCov = info.getClass().getMethod(name);
                            Object res = mCov.invoke(info);
                            if (res instanceof Bitmap && !((Bitmap) res).isRecycled()) {
                                return (Bitmap) res;
                            }
                        } catch (Throwable ignored) {}
                    }
                }
            }
        } catch (Throwable ignored) {}
        return null;
    }

    static String getCachedActiveLyricLine(Context ctx, Object msgObj, long posMs) {
        if (ctx == null || msgObj == null) return "";
        try {
            TrackMeta meta = extractTrackMeta(msgObj);
            if (meta.cleanTitle.isEmpty()) return "";
            LyricsResult cached = loadLyricsCache(ctx, meta.cleanArtist, meta.cleanTitle);
            if (cached == null || cached.syncedLyrics == null || cached.syncedLyrics.isEmpty()) return "";
            List<LrcLine> lines = parseLrc(cached.syncedLyrics);
            if (lines == null || lines.isEmpty()) return "";
            int idx = findActiveLrcIndex(lines, posMs + LYRICS_BASE_LEAD_MS);
            if (idx >= 0 && idx < lines.size()) {
                return lines.get(idx).text;
            }
        } catch (Throwable ignored) {}
        return "";
    }

    static long getCurrentPositionMs(Object mc, Object msgObj) {
        if (mc == null || msgObj == null || mMcGetCurPos == null) return -1L;
        try {
            Object res = mMcGetCurPos.invoke(mc, msgObj);
            return res instanceof Long ? (Long) res : -1L;
        } catch (Throwable ignored) {
            return -1L;
        }
    }

    static boolean seekToTimestampMs(Context ctx, long timeMs, int fallbackDurationSec) {
        Object mc = getMediaController();
        Object msgObj = getPlayingMessageObject(mc);
        if (mc == null || msgObj == null || mMcSeekToProgress == null) return false;
        TrackMeta curMeta = extractTrackMeta(msgObj);
        int durSec = curMeta.durationSec > 0 ? curMeta.durationSec : fallbackDurationSec;
        if (durSec <= 0) return false;
        float progress = (float) timeMs / (float) (durSec * 1000L);
        if (progress < 0f) progress = 0f;
        if (progress > 0.995f) progress = 0.995f;
        try {
            mMcSeekToProgress.invoke(mc, msgObj, progress);
            return true;
        } catch (Throwable t) {
            if (ctx != null) VortexGramLogManager.e(ctx, "[AudioPlayer] seekToProgress failed", t);
            return false;
        }
    }

    static float getPlaybackSpeed() {
        Object mc = getMediaController();
        if (mc == null || fMcPlaybackSpeed == null) return 1.0f;
        try {
            float v = fMcPlaybackSpeed.getFloat(mc);
            return v > 0.1f ? v : 1.0f;
        } catch (Throwable ignored) {
            return 1.0f;
        }
    }

    static boolean setPlaybackSpeed(Context ctx, float speed) {
        Object mc = getMediaController();
        if (mc == null || mMcSetPlaybackSpeed == null) return false;
        try {
            mMcSetPlaybackSpeed.invoke(mc, true, speed);
            if (ctx != null) VortexGramLogManager.i(ctx, "[VortexPlayer] speed_set=" + speed + "x");
            return true;
        } catch (Throwable t) {
            if (ctx != null) VortexGramLogManager.e(ctx, "[VortexPlayer] setPlaybackSpeed failed", t);
            return false;
        }
    }

    @SuppressWarnings("unchecked")
    static List<Object> getPlaylist() {
        Object mc = getMediaController();
        if (mc == null || fMcPlaylist == null) return Collections.emptyList();
        try {
            Object raw = fMcPlaylist.get(mc);
            if (raw instanceof List) {
                return new ArrayList<>((List<Object>) raw);
            }
        } catch (Throwable ignored) {}
        return Collections.emptyList();
    }

    static boolean playQueueItem(Context ctx, Object msgObj) {
        Object mc = getMediaController();
        if (mc == null || msgObj == null || mMcPlayMessage == null) return false;
        try {
            mMcPlayMessage.invoke(mc, msgObj);
            return true;
        } catch (Throwable t) {
            if (ctx != null) VortexGramLogManager.e(ctx, "[VortexPlayer] playMessage failed", t);
            return false;
        }
    }

    static boolean skipTrack(Context ctx, boolean next, boolean allowRestart) {
        Object mc = getMediaController();
        if (mc == null) {
            if (ctx != null) VortexGramLogManager.w(ctx, "[VortexPlayer] skip_track skipped: mc=null");
            return false;
        }
        Object curMsg = getPlayingMessageObject(mc);
        List<Object> playlist = getPlaylist();
        int size = playlist.size();
        if (size == 0) {
            if (ctx != null) VortexGramLogManager.w(ctx, "[VortexPlayer] skip_track skipped: empty playlist");
            return false;
        }

        TrackMeta curMeta = extractTrackMeta(curMsg);
        if (!next && allowRestart && curMsg != null) {
            long posMs = getCurrentPositionMs(mc, curMsg);
            if (posMs > 3500L || size == 1) {
                boolean sought = seekToTimestampMs(ctx, 0L, curMeta.durationSec);
                if (ctx != null) {
                    VortexGramLogManager.i(ctx, "[VortexPlayer] skip_track dir=prev action=restart posMs=" + posMs + " ok=" + sought);
                }
                return sought;
            }
        }

        if (size == 1) {
            boolean sought = seekToTimestampMs(ctx, 0L, curMeta.durationSec);
            if (ctx != null) {
                VortexGramLogManager.i(ctx, "[VortexPlayer] skip_track dir=" + (next ? "next" : "prev") + " single_track_restart ok=" + sought);
            }
            return sought;
        }

        int curIdx = -1;
        for (int i = 0; i < size; i++) {
            if (playlist.get(i) == curMsg) {
                curIdx = i;
                break;
            }
        }
        if (curIdx < 0 && !curMeta.trackKey.isEmpty()) {
            for (int i = 0; i < size; i++) {
                if (curMeta.trackKey.equals(extractTrackMeta(playlist.get(i)).trackKey)) {
                    curIdx = i;
                    break;
                }
            }
        }
        if (curIdx < 0) curIdx = 0;

        boolean shuffle = isShuffleMusic(ctx);
        int targetIdx;
        if (shuffle && size > 1) {
            int r = new java.util.Random().nextInt(size - 1);
            targetIdx = r >= curIdx ? r + 1 : r;
        } else {
            targetIdx = next ? (curIdx + 1) % size : (curIdx - 1 + size) % size;
        }

        Object targetObj = playlist.get(targetIdx);
        boolean ok = playQueueItem(ctx, targetObj);
        if (ok && abStartMs >= 0L) {
            clearAbRepeat(ctx, "skip_track", false);
        }
        if (ctx != null) {
            VortexGramLogManager.i(ctx, "[VortexPlayer] skip_track dir=" + (next ? "next" : "prev")
                + " from=" + curIdx + " to=" + targetIdx + " size=" + size
                + " shuffle=" + shuffle + " ok=" + ok);
        }
        return ok;
    }

    static View[] getAlertButtons(Object alertObj) {
        if (alertObj == null || alertButtonsFieldName.isEmpty()) return null;
        try {
            if (fAlertButtons == null) {
                fAlertButtons = alertObj.getClass().getDeclaredField(alertButtonsFieldName);
                fAlertButtons.setAccessible(true);
            }
            Object o = fAlertButtons.get(alertObj);
            return o instanceof View[] ? (View[]) o : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    static View getAlertAddProfileBtn(Object alertObj) {
        if (alertObj == null || alertAddProfileFieldName.isEmpty()) return null;
        try {
            if (fAlertAddProfile == null) {
                fAlertAddProfile = alertObj.getClass().getDeclaredField(alertAddProfileFieldName);
                fAlertAddProfile.setAccessible(true);
            }
            Object o = fAlertAddProfile.get(alertObj);
            return o instanceof View ? (View) o : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    static View getAlertInProfileBtn(Object alertObj) {
        if (alertObj == null || alertInProfileFieldName.isEmpty()) return null;
        try {
            if (fAlertInProfile == null) {
                fAlertInProfile = alertObj.getClass().getDeclaredField(alertInProfileFieldName);
                fAlertInProfile.setAccessible(true);
            }
            Object o = fAlertInProfile.get(alertObj);
            return o instanceof View ? (View) o : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static volatile boolean coverContainerResolved = false;
    private static Field fAlertCoverContainer;
    private static Field fCoverContainerViews;
    private static Field fCoverContainerActive;
    private static Method mBackupGetImageReceiver;
    private static Method mImageReceiverGetBitmap;

    private static Bitmap extractBitmapFromBackupImageView(Object backupView) {
        if (backupView == null) return null;
        try {
            if (mBackupGetImageReceiver == null) {
                mBackupGetImageReceiver = backupView.getClass().getMethod("getImageReceiver");
            }
            Object rec = mBackupGetImageReceiver.invoke(backupView);
            if (rec == null) return null;
            if (mImageReceiverGetBitmap == null) {
                // In R8-obfuscated Telegram (13.5.0), ImageReceiver.getBitmap() is renamed to n()Landroid/graphics/Bitmap;
                Method found = null;
                try {
                    found = rec.getClass().getMethod("getBitmap");
                } catch (Throwable ignored) {}
                if (found == null) {
                    for (Method m : rec.getClass().getDeclaredMethods()) {
                        if (m.getParameterTypes().length == 0 && m.getReturnType() == Bitmap.class) {
                            m.setAccessible(true);
                            found = m;
                            break;
                        }
                    }
                }
                mImageReceiverGetBitmap = found;
            }
            if (mImageReceiverGetBitmap == null) return null;
            Object bmp = mImageReceiverGetBitmap.invoke(rec);
            if (bmp instanceof Bitmap && !((Bitmap) bmp).isRecycled()) {
                return (Bitmap) bmp;
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private static void resolveCoverContainerIfNeeded(Object alertObj) {
        if (coverContainerResolved || alertObj == null) return;
        coverContainerResolved = true;
        try {
            for (Field f : alertObj.getClass().getDeclaredFields()) {
                Class<?> ft = f.getType();
                if (ft.isPrimitive() || ft.isArray()) continue;
                String fn = ft.getName();
                if (fn.startsWith("android.") || fn.startsWith("java.")) continue;
                Field viewsArrF = null;
                Field activeBoolF = null;
                for (Field sub : ft.getDeclaredFields()) {
                    Class<?> st = sub.getType();
                    if (st.isArray() && !st.getComponentType().isPrimitive()) {
                        try {
                            Method mRec = st.getComponentType().getMethod("getImageReceiver");
                            if (mRec != null) viewsArrF = sub;
                        } catch (Throwable ignored) {}
                    } else if (st == boolean.class) {
                        activeBoolF = sub;
                    }
                }
                if (viewsArrF != null && activeBoolF != null) {
                    f.setAccessible(true);
                    viewsArrF.setAccessible(true);
                    activeBoolF.setAccessible(true);
                    fAlertCoverContainer = f;
                    fCoverContainerViews = viewsArrF;
                    fCoverContainerActive = activeBoolF;
                    break;
                }
            }
        } catch (Throwable ignored) {}
    }

    static Bitmap getAlertCoverBitmap(Object alertObj) {
        if (alertObj == null) return null;
        try {
            // Primary source: AudioPlayerAlert.coverContainer (CoverContainer: BackupImageView[2] + active boolean)
            resolveCoverContainerIfNeeded(alertObj);
            if (fAlertCoverContainer != null && fCoverContainerViews != null && fCoverContainerActive != null) {
                Object container = fAlertCoverContainer.get(alertObj);
                if (container != null) {
                    Object arrObj = fCoverContainerViews.get(container);
                    if (arrObj instanceof Object[]) {
                        Object[] arr = (Object[]) arrObj;
                        int activeIdx = fCoverContainerActive.getBoolean(container) ? 1 : 0;
                        if (activeIdx < arr.length) {
                            Bitmap bmp = extractBitmapFromBackupImageView(arr[activeIdx]);
                            if (bmp != null) return bmp;
                        }
                        int otherIdx = activeIdx == 1 ? 0 : 1;
                        if (otherIdx < arr.length) {
                            Bitmap bmp = extractBitmapFromBackupImageView(arr[otherIdx]);
                            if (bmp != null) return bmp;
                        }
                    }
                }
            }
            // Secondary fallback: zoom preview BackupImageView (Y1)
            if (!alertCoverViewFieldName.isEmpty()) {
                if (fAlertCoverView == null) {
                    fAlertCoverView = alertObj.getClass().getDeclaredField(alertCoverViewFieldName);
                    fAlertCoverView.setAccessible(true);
                }
                Bitmap bmp = extractBitmapFromBackupImageView(fAlertCoverView.get(alertObj));
                if (bmp != null) return bmp;
            }
        } catch (Throwable ignored) {}
        return null;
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

    static final class TrackMeta {
        String rawTitle = "";
        String rawArtist = "";
        String cleanTitle = "";
        String cleanArtist = "";
        int durationSec = 0;
        boolean isVoice = false;
        String trackKey = "";
        String codec = "";
        int bitrateKbps = 0;
        long fileSizeBytes = 0L;

        String formatQualityTier() {
            String c = codec != null ? codec.toUpperCase(Locale.US) : "";
            boolean losslessCodec = "FLAC".equals(c) || "ALAC".equals(c) || "WAV".equals(c) || "AIFF".equals(c) || "APE".equals(c);
            if (losslessCodec) {
                return bitrateKbps > 1411 ? "Hi-Res" : "Lossless";
            }
            if (bitrateKbps <= 0) return "";
            if ("OPUS".equals(c) || "OGG".equals(c)) {
                if (bitrateKbps >= 128) return "HQ";
                if (bitrateKbps >= 64) return "SQ";
                return "LQ";
            }
            if ("M4A".equals(c) || "AAC".equals(c)) {
                if (bitrateKbps >= 192) return "HQ";
                if (bitrateKbps >= 96) return "SQ";
                return "LQ";
            }
            if (bitrateKbps >= 256) return "HQ";
            if (bitrateKbps >= 128) return "SQ";
            return "LQ";
        }

        boolean isHighQualityTier() {
            String tier = formatQualityTier();
            return "Hi-Res".equals(tier) || "Lossless".equals(tier) || "HQ".equals(tier);
        }

        String formatQualityBadge() {
            if (codec.isEmpty() && bitrateKbps <= 0) return "";
            String tier = formatQualityTier();
            StringBuilder sb = new StringBuilder();
            if (!tier.isEmpty()) sb.append(tier);
            if (!codec.isEmpty()) {
                if (sb.length() > 0) sb.append(" · ");
                sb.append(codec);
            }
            if (bitrateKbps > 0) {
                if (sb.length() > 0) sb.append(" · ");
                sb.append(bitrateKbps).append(" kbps");
            }
            return sb.toString();
        }
    }

    static TrackMeta extractTrackMeta(Object msgObj) {
        TrackMeta meta = new TrackMeta();
        if (msgObj == null) return meta;
        ensureReflection(msgObj);
        try {
            Object ownerObj = fMsgOwner != null ? fMsgOwner.get(msgObj) : null;
            if (ownerObj == null) return meta;
            int msgId = getIntField(ownerObj, "id", 0);
            long docId = 0L;
            String fileName = "";
            Object mediaObj = getObjField(ownerObj, "media");
            Object docObj = mediaObj != null ? getObjField(mediaObj, "document") : null;
            String mimeType = "";
            if (docObj != null) {
                docId = getLongField(docObj, "id", 0L);
                meta.fileSizeBytes = getLongField(docObj, "size", 0L);
                mimeType = getStrField(docObj, "mime_type");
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
            meta.codec = detectAudioCodec(mimeType, fileName, meta.isVoice);
            if (meta.fileSizeBytes > 0 && meta.durationSec > 0) {
                int kbps = (int) Math.round((meta.fileSizeBytes * 8.0) / (meta.durationSec * 1000.0));
                if (kbps >= 16 && kbps <= 3200) {
                    meta.bitrateKbps = kbps;
                }
            }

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

    static final class SheetPalette {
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

        static SheetPalette vortexDark(int accentColor) {
            int acc = accentColor != 0 ? accentColor : 0xFF4DA6FF;
            int accText = isLightColor(acc) ? 0xFF0E1218 : 0xFFFFFFFF;
            return new SheetPalette(
                true,
                0xFF141821,
                0xFF1E2430,
                0xFFF3F6FB,
                0xFF9AA5B8,
                0x8CFFFFFF,
                0x1EFFFFFF,
                acc,
                accText,
                0xFF3A2228,
                0xFFFF7B89,
                0x44FFFFFF,
                0x28FFFFFF,
                0xFF9AA5B8,
                acc
            );
        }
    }

    static LinearLayout createSheetRoot(Context ctx, SheetPalette pal, int horizontalPadDp, int bottomPadDp) {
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

    static Dialog createBottomSheetDialog(Context ctx, View contentView, boolean withIme) {
        return createBottomSheetDialog(ctx, contentView, withIme, false);
    }

    static Dialog createBottomSheetDialog(Context ctx, View contentView, boolean withIme, boolean forceDark) {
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
            lp.dimAmount = forceDark ? 0.62f : 0.48f;
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setAttributes(lp);
            w.setWindowAnimations(android.R.style.Animation_InputMethod);
            if (forceDark) {
                if (Build.VERSION.SDK_INT >= 21) {
                    w.setNavigationBarColor(0xFF141821);
                }
                if (Build.VERSION.SDK_INT >= 30) {
                    WindowInsetsController ic = w.getInsetsController();
                    if (ic != null) {
                        ic.setSystemBarsAppearance(0, WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
                    }
                } else if (Build.VERSION.SDK_INT >= 26) {
                    int flags = w.getDecorView().getSystemUiVisibility();
                    w.getDecorView().setSystemUiVisibility(flags & ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
                }
            }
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
        showSleepTimerDialog(ctx, null);
    }

    static void showSleepTimerDialog(Context ctx, SheetPalette customPal) {
        if (ctx == null) return;
        final SheetPalette pal = customPal != null ? customPal : SheetPalette.from(ctx);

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

        final Dialog dialog = createBottomSheetDialog(ctx, root, false, pal.dark);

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
            showCustomSleepTimerDialog(ctx, pal);
        });
        root.addView(customBtn, cLp);

        // Show Turn Off button only when timer is active (sheet dismisses via swipe/outside tap)
        if (sleepTimerActive) {
            TextView offBtn = buildSheetButton(ctx,
                VortexGramLocales.t(ctx, "audio_sleep_turn_off"),
                pal.dangerBg, pal.dangerText, pal.ripple, 16);
            LinearLayout.LayoutParams offLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 48));
            offBtn.setOnClickListener(v -> {
                cancelSleepTimer(ctx, true, "user");
                dialog.dismiss();
            });
            root.addView(offBtn, offLp);
        }

        dialog.setOnDismissListener(d -> sleepDialogStatusRef = null);
        dialog.show();
    }

    private static void showCustomSleepTimerDialog(Context ctx, SheetPalette customPal) {
        SheetPalette pal = customPal != null ? customPal : SheetPalette.from(ctx);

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

        final Dialog dialog = createBottomSheetDialog(ctx, root, true, pal.dark);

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

    static void cancelSleepTimer(Context ctx, boolean showToast, String reason) {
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

    static final class LrcLine {
        final long timeMs;
        final String text;
        LrcLine(long timeMs, String text) {
            this.timeMs = timeMs;
            this.text = text;
        }
    }

    static final class LyricsResult {
        String trackName = "";
        String artistName = "";
        int durationSec = 0;
        boolean instrumental = false;
        String syncedLyrics = "";
        String plainLyrics = "";
        String source = "";
        long syncOffsetMs = 0L;
        String translatedLang = "";
        String translatedText = "";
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
        final boolean[] translationOn = new boolean[] { false };
        final boolean[] translatingNow = new boolean[] { false };

        ImageView translateBtn = buildHeaderIconButton(ctx,
            createTranslateIcon(ctx, pal.text), pal.surface, pal.ripple,
            VortexGramLocales.t(ctx, "audio_lyrics_translate_btn"));
        LinearLayout.LayoutParams trLp = new LinearLayout.LayoutParams(dp(ctx, 36), dp(ctx, 36));
        trLp.leftMargin = dp(ctx, 8);
        translateBtn.setVisibility(View.GONE);
        header.addView(translateBtn, trLp);

        ImageView searchBtn = buildHeaderIconButton(ctx,
            createSearchIcon(ctx, pal.text), pal.surface, pal.ripple,
            VortexGramLocales.t(ctx, "audio_lyrics_search_btn"));
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(dp(ctx, 36), dp(ctx, 36));
        sLp.leftMargin = dp(ctx, 6);
        header.addView(searchBtn, sLp);

        ImageView copyBtn = buildHeaderIconButton(ctx,
            createCopyIcon(ctx, pal.text), pal.surface, pal.ripple,
            VortexGramLocales.t(ctx, "audio_lyrics_copy_btn"));
        LinearLayout.LayoutParams cpLp = new LinearLayout.LayoutParams(dp(ctx, 36), dp(ctx, 36));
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
            translateBtn.setVisibility(View.GONE);
            translationOn[0] = false;
            translatingNow[0] = false;
            styleHeaderIconButton(ctx, translateBtn, createTranslateIcon(ctx, pal.text), pal.surface, pal.ripple);
            translateBtn.setAlpha(1.0f);
            translateBtn.setOnClickListener(null);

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

            final String targetLang = getDeviceTargetLang();
            List<LrcLine> synced = parseLrc(res.syncedLyrics);
            if (!synced.isEmpty()) {
                StringBuilder copySb = new StringBuilder();
                final List<LinearLayout> lineBoxes = new ArrayList<>(synced.size());
                final List<TextView> origViews = new ArrayList<>(synced.size());
                final List<TextView> transViews = new ArrayList<>(synced.size());
                final List<String> origTexts = new ArrayList<>(synced.size());
                final int dimTransColor = withAlpha(pal.text, pal.dark ? 150 : 140);
                final int activeTransColor = withAlpha(pal.accent, 220);

                for (final LrcLine line : synced) {
                    if (copySb.length() > 0) copySb.append('\n');
                    copySb.append(line.text);
                    origTexts.add(line.text);

                    LinearLayout lineBox = new LinearLayout(ctx);
                    lineBox.setOrientation(LinearLayout.VERTICAL);
                    lineBox.setPadding(dp(ctx, 8), dp(ctx, 7), dp(ctx, 8), dp(ctx, 7));
                    lineBox.setBackground(createRippleDrawable(ctx, Color.TRANSPARENT, pal.ripple, 10));
                    lineBox.setClickable(true);

                    TextView tv = new TextView(ctx);
                    tv.setText(line.text.isEmpty() ? "..." : line.text);
                    tv.setTextColor(pal.dimLine);
                    tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16.5f);
                    tv.setLineSpacing(dp(ctx, 2), 1.0f);
                    lineBox.addView(tv);

                    TextView trTv = new TextView(ctx);
                    trTv.setTextColor(dimTransColor);
                    trTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
                    trTv.setLineSpacing(dp(ctx, 1), 1.0f);
                    trTv.setPadding(0, dp(ctx, 2), 0, 0);
                    trTv.setVisibility(View.GONE);
                    lineBox.addView(trTv);

                    lineBox.setOnClickListener(v -> {
                        if (seekToTimestampMs(ctx, line.timeMs, meta.durationSec)) {
                            manualScrollUntil[0] = 0L;
                            if (syncTickerHolder[0] != null) {
                                mainHandler.removeCallbacks(syncTickerHolder[0]);
                                mainHandler.post(syncTickerHolder[0]);
                            }
                        }
                    });

                    lyricsContainer.addView(lineBox);
                    lineBoxes.add(lineBox);
                    origViews.add(tv);
                    transViews.add(trTv);
                }
                currentCopyText[0] = copySb.toString();
                copyBtn.setVisibility(View.VISIBLE);
                translateBtn.setVisibility(View.VISIBLE);

                Runnable applyTranslatedLinesToUi = () -> {
                    if (translationOn[0] && !res.translatedText.isEmpty()) {
                        String[] parts = res.translatedText.split("\n", -1);
                        for (int i = 0; i < transViews.size(); i++) {
                            String tLine = i < parts.length ? parts[i].trim() : "";
                            TextView trTv = transViews.get(i);
                            if (!tLine.isEmpty() && !tLine.equalsIgnoreCase(origTexts.get(i).trim())) {
                                trTv.setText(tLine);
                                trTv.setVisibility(View.VISIBLE);
                            } else {
                                trTv.setVisibility(View.GONE);
                            }
                        }
                        styleHeaderIconButton(ctx, translateBtn, createTranslateIcon(ctx, pal.accentText), pal.accent, pal.ripple);
                    } else {
                        for (TextView trTv : transViews) {
                            trTv.setVisibility(View.GONE);
                        }
                        styleHeaderIconButton(ctx, translateBtn, createTranslateIcon(ctx, pal.text), pal.surface, pal.ripple);
                    }
                };

                translateBtn.setOnClickListener(v -> {
                    if (translatingNow[0]) return;
                    if (translationOn[0]) {
                        translationOn[0] = false;
                        applyTranslatedLinesToUi.run();
                        return;
                    }
                    if (targetLang.equals(res.translatedLang) && !res.translatedText.isEmpty()) {
                        translationOn[0] = true;
                        applyTranslatedLinesToUi.run();
                        return;
                    }
                    translatingNow[0] = true;
                    translateBtn.setAlpha(0.45f);
                    Toast.makeText(ctx, VortexGramLocales.t(ctx, "audio_lyrics_translating"), Toast.LENGTH_SHORT).show();
                    netExecutor.execute(() -> {
                        List<String> translated = translateLinesGoogle(origTexts, targetLang);
                        mainHandler.post(() -> {
                            translatingNow[0] = false;
                            translateBtn.setAlpha(1.0f);
                            if (dismissed[0]) return;
                            if (translated != null && !translated.isEmpty()) {
                                StringBuilder tb = new StringBuilder();
                                for (int i = 0; i < translated.size(); i++) {
                                    if (i > 0) tb.append('\n');
                                    tb.append(translated.get(i));
                                }
                                res.translatedLang = targetLang;
                                res.translatedText = tb.toString();
                                translationOn[0] = true;
                                applyTranslatedLinesToUi.run();
                                netExecutor.execute(() -> saveLyricsCache(ctx, initialArtist, initialTitle, res));
                                VortexGramLogManager.i(ctx, "[AudioPlayer] Lyrics translated to " + targetLang + " (" + translated.size() + " lines)");
                            } else {
                                Toast.makeText(ctx, VortexGramLocales.t(ctx, "audio_lyrics_translate_err"), Toast.LENGTH_SHORT).show();
                            }
                        });
                    });
                });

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
                                if (lastActiveIdx[0] >= 0 && lastActiveIdx[0] < origViews.size()) {
                                    TextView prev = origViews.get(lastActiveIdx[0]);
                                    prev.setTextColor(pal.dimLine);
                                    prev.setTypeface(Typeface.DEFAULT);
                                    prev.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16.5f);
                                    TextView prevTr = transViews.get(lastActiveIdx[0]);
                                    prevTr.setTextColor(dimTransColor);
                                    prevTr.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
                                }
                                if (active >= 0 && active < origViews.size()) {
                                    TextView cur = origViews.get(active);
                                    cur.setTextColor(pal.accent);
                                    cur.setTypeface(Typeface.DEFAULT_BOLD);
                                    cur.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18.5f);
                                    TextView curTr = transViews.get(active);
                                    curTr.setTextColor(activeTransColor);
                                    curTr.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
                                    if (SystemClock.elapsedRealtime() > manualScrollUntil[0]) {
                                        LinearLayout curBox = lineBoxes.get(active);
                                        int targetY = Math.max(0, curBox.getTop() - scrollView.getHeight() / 3);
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
                final String plainOrig = res.plainLyrics.trim();
                currentCopyText[0] = plainOrig;
                copyBtn.setVisibility(View.VISIBLE);
                translateBtn.setVisibility(View.VISIBLE);

                final String[] rawLines = plainOrig.split("\r?\n");
                final List<String> plainList = new ArrayList<>(rawLines.length);
                final List<TextView> plainTransViews = new ArrayList<>(rawLines.length);
                final int dimTransColor = withAlpha(pal.text, pal.dark ? 155 : 145);

                for (String ln : rawLines) {
                    plainList.add(ln);
                    TextView origTv = new TextView(ctx);
                    origTv.setText(ln);
                    origTv.setTextColor(pal.text);
                    origTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
                    origTv.setPadding(dp(ctx, 4), dp(ctx, ln.trim().isEmpty() ? 4 : 3), dp(ctx, 4), dp(ctx, 1));
                    origTv.setTextIsSelectable(true);
                    lyricsContainer.addView(origTv);

                    TextView trTv = new TextView(ctx);
                    trTv.setTextColor(dimTransColor);
                    trTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
                    trTv.setPadding(dp(ctx, 4), 0, dp(ctx, 4), dp(ctx, 5));
                    trTv.setVisibility(View.GONE);
                    lyricsContainer.addView(trTv);
                    plainTransViews.add(trTv);
                }

                Runnable applyPlainTrans = () -> {
                    if (translationOn[0] && !res.translatedText.isEmpty()) {
                        String[] parts = res.translatedText.split("\n", -1);
                        for (int i = 0; i < plainTransViews.size(); i++) {
                            String tLine = i < parts.length ? parts[i].trim() : "";
                            TextView trTv = plainTransViews.get(i);
                            if (!tLine.isEmpty() && !tLine.equalsIgnoreCase(plainList.get(i).trim())) {
                                trTv.setText(tLine);
                                trTv.setVisibility(View.VISIBLE);
                            } else {
                                trTv.setVisibility(View.GONE);
                            }
                        }
                        styleHeaderIconButton(ctx, translateBtn, createTranslateIcon(ctx, pal.accentText), pal.accent, pal.ripple);
                    } else {
                        for (TextView trTv : plainTransViews) trTv.setVisibility(View.GONE);
                        styleHeaderIconButton(ctx, translateBtn, createTranslateIcon(ctx, pal.text), pal.surface, pal.ripple);
                    }
                };

                translateBtn.setOnClickListener(v -> {
                    if (translatingNow[0]) return;
                    if (translationOn[0]) {
                        translationOn[0] = false;
                        applyPlainTrans.run();
                        return;
                    }
                    if (targetLang.equals(res.translatedLang) && !res.translatedText.isEmpty()) {
                        translationOn[0] = true;
                        applyPlainTrans.run();
                        return;
                    }
                    translatingNow[0] = true;
                    translateBtn.setAlpha(0.45f);
                    Toast.makeText(ctx, VortexGramLocales.t(ctx, "audio_lyrics_translating"), Toast.LENGTH_SHORT).show();
                    netExecutor.execute(() -> {
                        List<String> translated = translateLinesGoogle(plainList, targetLang);
                        mainHandler.post(() -> {
                            translatingNow[0] = false;
                            translateBtn.setAlpha(1.0f);
                            if (dismissed[0]) return;
                            if (translated != null && !translated.isEmpty()) {
                                StringBuilder tb = new StringBuilder();
                                for (int i = 0; i < translated.size(); i++) {
                                    if (i > 0) tb.append('\n');
                                    tb.append(translated.get(i));
                                }
                                res.translatedLang = targetLang;
                                res.translatedText = tb.toString();
                                translationOn[0] = true;
                                applyPlainTrans.run();
                                netExecutor.execute(() -> saveLyricsCache(ctx, initialArtist, initialTitle, res));
                            } else {
                                Toast.makeText(ctx, VortexGramLocales.t(ctx, "audio_lyrics_translate_err"), Toast.LENGTH_SHORT).show();
                            }
                        });
                    });
                });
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

    interface ManualPickCallback {
        void onPick(LyricsResult result);
    }

    static void showManualLyricsSearchDialog(
        Context ctx,
        String artist,
        String title,
        ManualPickCallback callback
    ) {
        showManualLyricsSearchDialog(ctx, artist, title, callback, null);
    }

    static void showManualLyricsSearchDialog(
        Context ctx,
        String artist,
        String title,
        ManualPickCallback callback,
        SheetPalette customPal
    ) {
        SheetPalette pal = customPal != null ? customPal : SheetPalette.from(ctx);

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

        final Dialog dialog = createBottomSheetDialog(ctx, root, true, pal.dark);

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

    static LyricsResult fetchLyricsWithFallbacks(TrackMeta meta) throws Exception {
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
        r.translatedLang = obj.optString("translatedLang", "");
        r.translatedText = obj.optString("translatedText", "");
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

    static List<LrcLine> parseLrc(String synced) {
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

    static int findActiveLrcIndex(List<LrcLine> lines, long effectivePosMs) {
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

    static LyricsResult loadLyricsCache(Context ctx, String artist, String title) {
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

    static void saveLyricsCache(Context ctx, String artist, String title, LyricsResult res) {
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
            obj.put("translatedLang", res.translatedLang);
            obj.put("translatedText", res.translatedText);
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

    static TextView buildSheetButton(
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

    static Drawable createRippleDrawable(Context ctx, int fillColor, int rippleColor, float cornerDp) {
        GradientDrawable content = new GradientDrawable();
        content.setColor(fillColor);
        content.setCornerRadius(dp(ctx, cornerDp));
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        mask.setCornerRadius(dp(ctx, cornerDp));
        return new RippleDrawable(ColorStateList.valueOf(rippleColor), content, mask);
    }

    static int withAlpha(int color, int alpha) {
        return Color.argb(Math.max(0, Math.min(255, alpha)),
            Color.red(color), Color.green(color), Color.blue(color));
    }

    private static int shiftBrightness(int color, int delta) {
        int r = Math.max(0, Math.min(255, Color.red(color) + delta));
        int g = Math.max(0, Math.min(255, Color.green(color) + delta));
        int b = Math.max(0, Math.min(255, Color.blue(color) + delta));
        return Color.argb(Color.alpha(color), r, g, b);
    }

    static boolean isLightColor(int color) {
        double lum = (0.299 * Color.red(color) + 0.587 * Color.green(color) + 0.114 * Color.blue(color)) / 255.0;
        return lum > 0.60;
    }

    static int dp(Context ctx, float value) {
        return Math.round(TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, value, ctx.getResources().getDisplayMetrics()));
    }

    static TextView buildCompactAdjustButton(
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

    static String formatOffsetLabel(long offsetMs) {
        if (offsetMs == 0L) return "0.0s";
        double sec = offsetMs / 1000.0;
        return String.format(Locale.US, "%+.1fs", sec);
    }

    static Drawable createSleepTimerIcon(Context ctx, int color) {
        return createSleepTimerIcon(ctx, color, 2.0f);
    }

    static Drawable createSleepTimerIcon(Context ctx, int color, float strokeDp) {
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

    static Drawable createLyricsIcon(Context ctx, int color) {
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

    // -------------------------------------------------------------------------
    // Lyrics Translation (Google NMT free endpoint, chunked, cached per track)
    // -------------------------------------------------------------------------

    static String getDeviceTargetLang() {
        String lang = Locale.getDefault().getLanguage();
        if (lang == null || lang.isEmpty()) return "en";
        lang = lang.toLowerCase(Locale.US);
        if ("iw".equals(lang)) return "he";
        if ("in".equals(lang)) return "id";
        if ("ji".equals(lang)) return "yi";
        return lang;
    }

    static List<String> translateLinesGoogle(List<String> lines, String targetLang) {
        if (lines == null || lines.isEmpty()) return null;
        try {
            List<String> result = new ArrayList<>(lines.size());
            int idx = 0;
            while (idx < lines.size()) {
                List<String> chunk = new ArrayList<>();
                int charBudget = 0;
                while (idx < lines.size()) {
                    String ln = lines.get(idx);
                    int addLen = (ln == null ? 0 : ln.length()) + 2;
                    if (!chunk.isEmpty() && charBudget + addLen > 1200) break;
                    chunk.add(ln == null ? "" : ln);
                    charBudget += addLen;
                    idx++;
                }
                List<String> translatedChunk = translateChunkGoogle(chunk, targetLang);
                if (translatedChunk == null) return null;
                result.addAll(translatedChunk);
            }
            return result;
        } catch (Throwable t) {
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx != null) VortexGramLogManager.e(ctx, "[AudioPlayer] Lyrics translation failed", t);
            return null;
        }
    }

    private static List<String> translateChunkGoogle(List<String> chunk, String targetLang) throws Exception {
        StringBuilder joined = new StringBuilder();
        for (int i = 0; i < chunk.size(); i++) {
            if (i > 0) joined.append('\n');
            String ln = chunk.get(i).trim();
            joined.append(ln.isEmpty() ? "~" : ln);
        }
        String url = "https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl="
            + URLEncoder.encode(targetLang, "UTF-8")
            + "&dt=t&q=" + URLEncoder.encode(joined.toString(), "UTF-8");
        String body = httpGet(url);
        if (body == null || !body.startsWith("[")) return null;
        JSONArray root = new JSONArray(body);
        JSONArray segments = root.optJSONArray(0);
        if (segments == null) return null;
        StringBuilder fullOut = new StringBuilder();
        for (int i = 0; i < segments.length(); i++) {
            JSONArray seg = segments.optJSONArray(i);
            if (seg != null && !seg.isNull(0)) {
                fullOut.append(seg.optString(0, ""));
            }
        }
        String[] split = fullOut.toString().split("\r?\n", -1);
        List<String> out = new ArrayList<>(chunk.size());
        for (int i = 0; i < chunk.size(); i++) {
            if (chunk.get(i).trim().isEmpty()) {
                out.add("");
            } else if (i < split.length) {
                String t = split[i].trim();
                out.add("~".equals(t) ? "" : t);
            } else {
                out.add("");
            }
        }
        return out;
    }

    static ImageView buildHeaderIconButton(
        Context ctx, Drawable icon, int bgColor, int rippleColor, String contentDesc
    ) {
        ImageView iv = new ImageView(ctx);
        iv.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        iv.setPadding(dp(ctx, 8), dp(ctx, 8), dp(ctx, 8), dp(ctx, 8));
        iv.setClickable(true);
        iv.setFocusable(true);
        iv.setContentDescription(contentDesc);
        styleHeaderIconButton(ctx, iv, icon, bgColor, rippleColor);
        return iv;
    }

    static void styleHeaderIconButton(
        Context ctx, ImageView iv, Drawable icon, int bgColor, int rippleColor
    ) {
        iv.setImageDrawable(icon);
        iv.setBackground(createRippleDrawable(ctx, bgColor, rippleColor, 11));
    }

    static Drawable createProfileMusicIcon(Context ctx, int color) {
        final int size = dp(ctx, 24);
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(color);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(dp(ctx, 2.0f));
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);

        return new Drawable() {
            @Override
            public void draw(Canvas canvas) {
                int w = getBounds().width() > 0 ? getBounds().width() : size;
                int h = getBounds().height() > 0 ? getBounds().height() : size;
                // Person head
                canvas.drawCircle(w * 0.40f, h * 0.30f, w * 0.16f, p);
                // Person shoulders arc
                RectF arc = new RectF(w * 0.12f, h * 0.56f, w * 0.68f, h * 1.02f);
                canvas.drawArc(arc, 195f, 150f, false, p);
                // Plus sign on right
                float px = w * 0.78f;
                float py = h * 0.46f;
                float pr = w * 0.13f;
                canvas.drawLine(px - pr, py, px + pr, py, p);
                canvas.drawLine(px, py - pr, px, py + pr, p);
            }
            @Override public void setAlpha(int alpha) { p.setAlpha(alpha); }
            @Override public void setColorFilter(ColorFilter cf) { p.setColorFilter(cf); }
            @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
            @Override public int getIntrinsicWidth() { return size; }
            @Override public int getIntrinsicHeight() { return size; }
        };
    }

    static Drawable createTranslateIcon(Context ctx, int color) {
        final int size = dp(ctx, 24);
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(color);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(dp(ctx, 1.85f));
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);

        return new Drawable() {
            @Override
            public void draw(Canvas canvas) {
                int w = getBounds().width() > 0 ? getBounds().width() : size;
                int h = getBounds().height() > 0 ? getBounds().height() : size;
                float cx = w * 0.5f;
                float cy = h * 0.5f;
                float r = Math.min(w, h) * 0.37f;
                // Globe outline
                canvas.drawCircle(cx, cy, r, p);
                // Horizontal equator
                canvas.drawLine(cx - r, cy, cx + r, cy, p);
                // Vertical meridian oval
                RectF oval = new RectF(cx - r * 0.46f, cy - r, cx + r * 0.46f, cy + r);
                canvas.drawOval(oval, p);
            }
            @Override public void setAlpha(int alpha) { p.setAlpha(alpha); }
            @Override public void setColorFilter(ColorFilter cf) { p.setColorFilter(cf); }
            @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
            @Override public int getIntrinsicWidth() { return size; }
            @Override public int getIntrinsicHeight() { return size; }
        };
    }

    static Drawable createSearchIcon(Context ctx, int color) {
        final int size = dp(ctx, 24);
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(color);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(dp(ctx, 2.0f));
        p.setStrokeCap(Paint.Cap.ROUND);

        return new Drawable() {
            @Override
            public void draw(Canvas canvas) {
                int w = getBounds().width() > 0 ? getBounds().width() : size;
                int h = getBounds().height() > 0 ? getBounds().height() : size;
                float cx = w * 0.44f;
                float cy = h * 0.44f;
                float r = Math.min(w, h) * 0.27f;
                canvas.drawCircle(cx, cy, r, p);
                canvas.drawLine(cx + r * 0.72f, cy + r * 0.72f, w * 0.84f, h * 0.84f, p);
            }
            @Override public void setAlpha(int alpha) { p.setAlpha(alpha); }
            @Override public void setColorFilter(ColorFilter cf) { p.setColorFilter(cf); }
            @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
            @Override public int getIntrinsicWidth() { return size; }
            @Override public int getIntrinsicHeight() { return size; }
        };
    }

    static Drawable createCopyIcon(Context ctx, int color) {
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
                float rad = dp(ctx, 2.5f);
                RectF front = new RectF(w * 0.34f, h * 0.32f, w * 0.82f, h * 0.84f);
                canvas.drawRoundRect(front, rad, rad, p);
                canvas.drawLine(w * 0.22f, h * 0.66f, w * 0.22f, h * 0.20f, p);
                canvas.drawLine(w * 0.22f, h * 0.20f, w * 0.66f, h * 0.20f, p);
            }
            @Override public void setAlpha(int alpha) { p.setAlpha(alpha); }
            @Override public void setColorFilter(ColorFilter cf) { p.setColorFilter(cf); }
            @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
            @Override public int getIntrinsicWidth() { return size; }
            @Override public int getIntrinsicHeight() { return size; }
        };
    }

    // -------------------------------------------------------------------------
    // Audio Quality Detection, Live Repeat/Shuffle & Built-in 5-Band Equalizer
    // -------------------------------------------------------------------------

    private static String detectAudioCodec(String mimeType, String fileName, boolean isVoice) {
        String m = mimeType != null ? mimeType.toLowerCase(Locale.US) : "";
        String fn = fileName != null ? fileName.toLowerCase(Locale.US) : "";
        if (m.contains("flac") || fn.endsWith(".flac")) return "FLAC";
        if (m.contains("wav") || fn.endsWith(".wav")) return "WAV";
        if (m.contains("alac") || fn.endsWith(".alac")) return "ALAC";
        if (m.contains("mpeg") || m.contains("mp3") || fn.endsWith(".mp3")) return "MP3";
        if (m.contains("mp4") || m.contains("aac") || m.contains("m4a") || fn.endsWith(".m4a") || fn.endsWith(".aac")) return "M4A";
        if (m.contains("opus") || fn.endsWith(".opus")) return "OPUS";
        if (m.contains("ogg") || fn.endsWith(".ogg") || fn.endsWith(".oga")) return isVoice ? "OPUS" : "OGG";
        if (isVoice) return "OPUS";
        return "";
    }

    static int getRepeatMode(Context ctx) {
        if (ctx == null) return 0;
        try {
            return ctx.getSharedPreferences("mainconfig", Context.MODE_PRIVATE).getInt("repeatMode", 0);
        } catch (Throwable ignored) {
            return 0;
        }
    }

    static boolean isShuffleMusic(Context ctx) {
        if (ctx == null) return false;
        try {
            return ctx.getSharedPreferences("mainconfig", Context.MODE_PRIVATE).getBoolean("shuffleMusic", false);
        } catch (Throwable ignored) {
            return false;
        }
    }

    // 6 EQ Presets (5 bands in millibels: 60Hz, 230Hz, 910Hz, 3.6kHz, 14kHz)
    static final int[][] EQ_PRESET_BANDS = new int[][] {
        {    0,    0,    0,    0,    0 }, // 0: Flat
        {  700,  450,    0,  150,  250 }, // 1: Bass
        { -200,  150,  550,  400,  100 }, // 2: Vocal
        {  500,  250, -100,  350,  550 }, // 3: Rock
        {  550,  300,   50,  200,  600 }, // 4: Electro
        {  300,  150,  100, -150, -300 }  // 5: Night
    };
    static final int[] EQ_PRESET_BASS = new int[] { 0, 650, 0, 300, 500, 200 };

    private static final String PREF_EQ_FILE = "vortexgram_eq_prefs";
    private static Equalizer activeEqualizer;
    private static BassBoost activeBassBoost;

    static boolean isEqEnabled(Context ctx) {
        if (ctx == null) return false;
        return ctx.getSharedPreferences(PREF_EQ_FILE, Context.MODE_PRIVATE).getBoolean("eq_enabled", false);
    }

    static int getEqPreset(Context ctx) {
        if (ctx == null) return 0;
        return ctx.getSharedPreferences(PREF_EQ_FILE, Context.MODE_PRIVATE).getInt("eq_preset", 0);
    }

    static int getEqBandLevel(Context ctx, int bandIdx) {
        if (ctx == null || bandIdx < 0 || bandIdx >= 5) return 0;
        return ctx.getSharedPreferences(PREF_EQ_FILE, Context.MODE_PRIVATE).getInt("eq_band_" + bandIdx, 0);
    }

    static int getEqBassStrength(Context ctx) {
        if (ctx == null) return 0;
        return ctx.getSharedPreferences(PREF_EQ_FILE, Context.MODE_PRIVATE).getInt("eq_bass", 0);
    }

    static void setEqEnabled(Context ctx, boolean enabled) {
        if (ctx == null) return;
        ctx.getSharedPreferences(PREF_EQ_FILE, Context.MODE_PRIVATE).edit().putBoolean("eq_enabled", enabled).apply();
        applyEqEffects(ctx);
    }

    static void applyEqPreset(Context ctx, int presetIdx) {
        if (ctx == null || presetIdx < 0 || presetIdx >= EQ_PRESET_BANDS.length) return;
        SharedPreferences.Editor ed = ctx.getSharedPreferences(PREF_EQ_FILE, Context.MODE_PRIVATE).edit();
        ed.putBoolean("eq_enabled", true);
        ed.putInt("eq_preset", presetIdx);
        int[] bands = EQ_PRESET_BANDS[presetIdx];
        for (int i = 0; i < 5; i++) {
            ed.putInt("eq_band_" + i, bands[i]);
        }
        ed.putInt("eq_bass", EQ_PRESET_BASS[presetIdx]);
        ed.apply();
        applyEqEffects(ctx);
    }

    private static long lastLiveEqApplyMs = 0L;

    static void setEqBandLevelLive(Context ctx, int bandIdx, int levelMb) {
        if (ctx == null || bandIdx < 0 || bandIdx >= 5) return;
        long now = SystemClock.uptimeMillis();
        if (now - lastLiveEqApplyMs < 60L) return;
        lastLiveEqApplyMs = now;
        try {
            if (activeEqualizer == null) {
                activeEqualizer = new Equalizer(0, 0);
            }
            activeEqualizer.setEnabled(true);
            short numBands = activeEqualizer.getNumberOfBands();
            if (numBands > 0) {
                int clamped = Math.max(-1000, Math.min(1000, levelMb));
                short[] range = activeEqualizer.getBandLevelRange();
                short minLvl = range != null && range.length >= 2 ? range[0] : (short) -1500;
                short maxLvl = range != null && range.length >= 2 ? range[1] : (short) 1500;
                short targetBand = (short) Math.min(numBands - 1, Math.round(bandIdx * (numBands - 1) / 4.0f));
                short targetLvl = (short) Math.max(minLvl, Math.min(maxLvl, clamped));
                activeEqualizer.setBandLevel(targetBand, targetLvl);
            }
        } catch (Throwable ignored) {}
    }

    static void setEqBassStrengthLive(Context ctx, int strength) {
        if (ctx == null) return;
        long now = SystemClock.uptimeMillis();
        if (now - lastLiveEqApplyMs < 60L) return;
        lastLiveEqApplyMs = now;
        try {
            if (activeBassBoost == null) {
                activeBassBoost = new BassBoost(0, 0);
            }
            short s = (short) Math.max(0, Math.min(1000, strength));
            activeBassBoost.setEnabled(s > 0);
            if (s > 0) activeBassBoost.setStrength(s);
        } catch (Throwable ignored) {}
    }

    static void setEqBandLevel(Context ctx, int bandIdx, int levelMb) {
        if (ctx == null || bandIdx < 0 || bandIdx >= 5) return;
        int clamped = Math.max(-1000, Math.min(1000, levelMb));
        ctx.getSharedPreferences(PREF_EQ_FILE, Context.MODE_PRIVATE).edit()
            .putBoolean("eq_enabled", true)
            .putInt("eq_preset", -1)
            .putInt("eq_band_" + bandIdx, clamped)
            .apply();
        applyEqEffects(ctx);
    }

    static void setEqBassStrength(Context ctx, int strength) {
        if (ctx == null) return;
        int clamped = Math.max(0, Math.min(1000, strength));
        ctx.getSharedPreferences(PREF_EQ_FILE, Context.MODE_PRIVATE).edit()
            .putBoolean("eq_enabled", true)
            .putInt("eq_preset", -1)
            .putInt("eq_bass", clamped)
            .apply();
        applyEqEffects(ctx);
    }

    static void ensureEqApplied(Context ctx) {
        if (ctx == null) return;
        if (isEqEnabled(ctx)) {
            applyEqEffects(ctx);
        }
    }

    private static long lastEqLogMs = 0L;
    private static int lastEqLogPreset = -1;
    private static int lastEqLogEnabled = -1;

    private static synchronized void applyEqEffects(Context ctx) {
        boolean enabled = isEqEnabled(ctx);
        try {
            if (!enabled) {
                if (activeEqualizer != null) {
                    try { activeEqualizer.setEnabled(false); } catch (Throwable ignored) {}
                }
                if (activeBassBoost != null) {
                    try { activeBassBoost.setEnabled(false); } catch (Throwable ignored) {}
                }
                if (lastEqLogEnabled != 0) {
                    lastEqLogEnabled = 0;
                    lastEqLogPreset = -1;
                    lastEqLogMs = SystemClock.uptimeMillis();
                    VortexGramLogManager.i(ctx, "[VortexPlayer] eq_apply enabled=false");
                }
                return;
            }
            if (activeEqualizer == null) {
                activeEqualizer = new Equalizer(0, 0);
            }
            short numBands = activeEqualizer.getNumberOfBands();
            short[] range = activeEqualizer.getBandLevelRange();
            short minLv = range != null && range.length >= 2 ? range[0] : (short) -1000;
            short maxLv = range != null && range.length >= 2 ? range[1] : (short) 1000;
            for (int i = 0; i < Math.min(5, numBands); i++) {
                int saved = getEqBandLevel(ctx, i);
                short mapped = (short) Math.max(minLv, Math.min(maxLv, (saved * maxLv) / 1000));
                activeEqualizer.setBandLevel((short) i, mapped);
            }
            activeEqualizer.setEnabled(true);

            int bass = getEqBassStrength(ctx);
            if (activeBassBoost == null) {
                try { activeBassBoost = new BassBoost(0, 0); } catch (Throwable ignored) {}
            }
            if (activeBassBoost != null) {
                try {
                    activeBassBoost.setStrength((short) Math.max(0, Math.min(1000, bass)));
                    activeBassBoost.setEnabled(bass > 0);
                } catch (Throwable ignored) {}
            }
            int preset = getEqPreset(ctx);
            long now = SystemClock.uptimeMillis();
            if (lastEqLogEnabled != 1 || preset != lastEqLogPreset || (now - lastEqLogMs) >= 600L) {
                lastEqLogEnabled = 1;
                lastEqLogPreset = preset;
                lastEqLogMs = now;
                VortexGramLogManager.i(ctx, "[VortexPlayer] eq_apply enabled=true preset=" + preset
                    + " bands=" + numBands + " bass=" + bass);
            }
        } catch (Throwable t) {
            VortexGramLogManager.w(ctx, "[VortexPlayer] eq_apply unavailable: " + t.getMessage());
        }
    }

    static void openSystemEqualizer(Context ctx) {
        if (ctx == null) return;
        try {
            Intent intent = new Intent(AudioEffect.ACTION_DISPLAY_AUDIO_EFFECT_CONTROL_PANEL);
            intent.putExtra(AudioEffect.EXTRA_PACKAGE_NAME, ctx.getPackageName());
            intent.putExtra(AudioEffect.EXTRA_CONTENT_TYPE, AudioEffect.CONTENT_TYPE_MUSIC);
            intent.putExtra(AudioEffect.EXTRA_AUDIO_SESSION, 0);
            if (ctx instanceof Activity) {
                ((Activity) ctx).startActivityForResult(intent, 0);
            } else {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(intent);
            }
            VortexGramLogManager.i(ctx, "[VortexPlayer] eq_system_opened");
        } catch (Throwable t) {
            VortexGramLogManager.w(ctx, "[VortexPlayer] eq_system_open failed: " + t.getMessage());
            Toast.makeText(ctx, VortexGramLocales.t(ctx, "audio_player_eq_system"), Toast.LENGTH_SHORT).show();
        }
    }

    static Drawable createProfileCheckIcon(final Context ctx, final int color) {
        return new Drawable() {
            @Override
            public void draw(Canvas canvas) {
                Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
                p.setColor(color);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeCap(Paint.Cap.ROUND);
                p.setStrokeJoin(Paint.Join.ROUND);
                p.setStrokeWidth(dp(ctx, 1.9f));
                float w = getBounds().width();
                float h = getBounds().height();
                canvas.drawCircle(w * 0.42f, h * 0.30f, w * 0.16f, p);
                RectF arc = new RectF(w * 0.12f, h * 0.56f, w * 0.72f, h * 1.04f);
                canvas.drawArc(arc, 195f, 150f, false, p);
                // Checkmark on right
                Path ck = new Path();
                ck.moveTo(w * 0.64f, h * 0.48f);
                ck.lineTo(w * 0.74f, h * 0.58f);
                ck.lineTo(w * 0.90f, h * 0.36f);
                canvas.drawPath(ck, p);
            }
            @Override public void setAlpha(int alpha) {}
            @Override public void setColorFilter(ColorFilter colorFilter) {}
            @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
        };
    }

    // -------------------------------------------------------------------------
    // Pass B (Stage 4.1): A-B Repeat Engine & Track Timestamp Bookmarks
    // -------------------------------------------------------------------------

    static final String AUDIO_BOOKMARKS_FILE_NAME = "vortexgram_audio_bookmarks.json";
    private static final int MAX_BOOKMARKS_PER_TRACK = 50;
    private static final int MAX_BOOKMARKED_TRACKS = 300;
    private static final long AB_MIN_SPAN_MS = 1000L;
    private static final long AB_LOOP_TICK_MS = 180L;
    private static final long AB_LOOP_PAUSED_TICK_MS = 350L;
    private static final long AB_LOOP_DEBOUNCE_MS = 550L;

    private static volatile String abTrackKey = "";
    private static volatile long abStartMs = -1L;
    private static volatile long abEndMs = -1L;
    private static volatile int abDurationSec = 0;
    private static volatile long abLastLoopJumpAtMs = 0L;
    private static volatile long abLastLoopLogAtMs = 0L;
    private static volatile int abLoopCount = 0;
    private static Runnable abLoopTicker = null;
    private static WeakReference<Runnable> vortexAbListenerRef = null;

    private static final Object AUDIO_BM_LOCK = new Object();
    private static JSONObject audioBookmarksCache = null;

    static final class AudioBookmark {
        final long id;
        final long timeMs;
        final String note;

        AudioBookmark(long id, long timeMs, String note) {
            this.id = id;
            this.timeMs = timeMs;
            this.note = note != null ? note : "";
        }
    }

    static void setVortexAbListener(Runnable listener) {
        vortexAbListenerRef = listener != null ? new WeakReference<>(listener) : null;
    }

    private static void notifyVortexAbListener() {
        WeakReference<Runnable> ref = vortexAbListenerRef;
        Runnable r = ref != null ? ref.get() : null;
        if (r != null) {
            mainHandler.post(r);
        }
    }

    static String formatShortTimeMs(long ms) {
        long sec = Math.max(0L, ms / 1000L);
        long h = sec / 3600L;
        long m = (sec % 3600L) / 60L;
        long s = sec % 60L;
        if (h > 0L) {
            return String.format(Locale.US, "%d:%02d:%02d", h, m, s);
        }
        return String.format(Locale.US, "%d:%02d", m, s);
    }

    static int getAbStateForTrack(String trackKey) {
        if (trackKey == null || trackKey.isEmpty()) return 0;
        if (!trackKey.equals(abTrackKey) || abStartMs < 0L) return 0;
        return abEndMs > abStartMs ? 2 : 1;
    }

    static long getAbStartMs() {
        return abStartMs;
    }

    static long getAbEndMs() {
        return abEndMs;
    }

    static float getAbStartFraction(String trackKey, int durSec) {
        if (durSec <= 0 || getAbStateForTrack(trackKey) == 0) return -1f;
        return Math.max(0f, Math.min(1f, abStartMs / (durSec * 1000f)));
    }

    static float getAbEndFraction(String trackKey, int durSec) {
        if (durSec <= 0 || getAbStateForTrack(trackKey) < 2) return -1f;
        return Math.max(0f, Math.min(1f, abEndMs / (durSec * 1000f)));
    }

    static String formatAbShortLabel(String trackKey) {
        int st = getAbStateForTrack(trackKey);
        if (st == 1) {
            return "A " + formatShortTimeMs(abStartMs) + " -> B?";
        }
        if (st == 2) {
            return "A " + formatShortTimeMs(abStartMs) + " - B " + formatShortTimeMs(abEndMs);
        }
        return "";
    }

    static int cycleAbRepeat(Context ctx) {
        if (ctx == null) return 0;
        Object mc = getMediaController();
        Object msgObj = getPlayingMessageObject(mc);
        if (mc == null || msgObj == null) return 0;
        TrackMeta meta = extractTrackMeta(msgObj);
        if (meta.trackKey.isEmpty() || meta.durationSec <= 0) return 0;
        long durMs = meta.durationSec * 1000L;
        long curMs = Math.max(0L, Math.min(durMs, getCurrentPositionMs(mc, msgObj)));

        int st = getAbStateForTrack(meta.trackKey);
        if (st == 0) {
            stopAbLoopTickerOnly();
            abTrackKey = meta.trackKey;
            abStartMs = Math.min(curMs, Math.max(0L, durMs - AB_MIN_SPAN_MS));
            abEndMs = -1L;
            abDurationSec = meta.durationSec;
            abLoopCount = 0;
            VortexGramLogManager.i(ctx, "[VortexPlayer] ab_set_a pos=" + abStartMs + "ms track=" + abTrackKey);
            Toast.makeText(ctx,
                String.format(VortexGramLocales.t(ctx, "audio_ab_set_a_toast"), formatShortTimeMs(abStartMs)),
                Toast.LENGTH_SHORT).show();
            notifyVortexAbListener();
            return 1;
        }
        if (st == 1) {
            if (Math.abs(curMs - abStartMs) < AB_MIN_SPAN_MS) {
                Toast.makeText(ctx, VortexGramLocales.t(ctx, "audio_ab_too_short"), Toast.LENGTH_SHORT).show();
                return 1;
            }
            long start = Math.min(abStartMs, curMs);
            long end = Math.max(abStartMs, curMs);
            abStartMs = start;
            abEndMs = end;
            abDurationSec = meta.durationSec;
            abLoopCount = 0;
            abLastLoopJumpAtMs = 0L;
            abLastLoopLogAtMs = 0L;
            startAbLoopTicker(ctx.getApplicationContext());
            if (curMs >= abEndMs - 120L) {
                abLastLoopJumpAtMs = SystemClock.elapsedRealtime();
                seekToTimestampMs(ctx, abStartMs, meta.durationSec);
            }
            VortexGramLogManager.i(ctx, "[VortexPlayer] ab_set_b a=" + abStartMs + "ms b=" + abEndMs
                + "ms dur=" + meta.durationSec + "s track=" + abTrackKey);
            Toast.makeText(ctx,
                String.format(VortexGramLocales.t(ctx, "audio_ab_active_toast"),
                    formatShortTimeMs(abStartMs), formatShortTimeMs(abEndMs)),
                Toast.LENGTH_SHORT).show();
            notifyVortexAbListener();
            return 2;
        }
        clearAbRepeat(ctx, "user_cycle", true);
        return 0;
    }

    static boolean setAbPointA(Context ctx, long timeMs) {
        if (ctx == null) return false;
        Object mc = getMediaController();
        Object msgObj = getPlayingMessageObject(mc);
        if (mc == null || msgObj == null) return false;
        TrackMeta meta = extractTrackMeta(msgObj);
        if (meta.trackKey.isEmpty() || meta.durationSec <= 0) return false;
        long durMs = meta.durationSec * 1000L;
        long clamped = Math.max(0L, Math.min(Math.max(0L, durMs - AB_MIN_SPAN_MS), timeMs));
        boolean sameTrack = meta.trackKey.equals(abTrackKey);
        abTrackKey = meta.trackKey;
        abDurationSec = meta.durationSec;
        abStartMs = clamped;
        if (!sameTrack || (abEndMs >= 0L && abStartMs >= abEndMs - AB_MIN_SPAN_MS)) {
            abEndMs = -1L;
            stopAbLoopTickerOnly();
        } else if (abEndMs > abStartMs) {
            startAbLoopTicker(ctx.getApplicationContext());
        }
        VortexGramLogManager.i(ctx, "[VortexPlayer] ab_set_a_manual a=" + abStartMs
            + "ms b=" + abEndMs + "ms track=" + abTrackKey);
        notifyVortexAbListener();
        return true;
    }

    static boolean setAbPointB(Context ctx, long timeMs) {
        if (ctx == null) return false;
        Object mc = getMediaController();
        Object msgObj = getPlayingMessageObject(mc);
        if (mc == null || msgObj == null) return false;
        TrackMeta meta = extractTrackMeta(msgObj);
        if (meta.trackKey.isEmpty() || meta.durationSec <= 0) return false;
        long durMs = meta.durationSec * 1000L;
        long clamped = Math.max(0L, Math.min(durMs, timeMs));
        if (!meta.trackKey.equals(abTrackKey) || abStartMs < 0L) {
            abTrackKey = meta.trackKey;
            abStartMs = 0L;
            abDurationSec = meta.durationSec;
        }
        if (Math.abs(clamped - abStartMs) < AB_MIN_SPAN_MS) {
            Toast.makeText(ctx, VortexGramLocales.t(ctx, "audio_ab_too_short"), Toast.LENGTH_SHORT).show();
            return false;
        }
        long start = Math.min(abStartMs, clamped);
        long end = Math.max(abStartMs, clamped);
        abStartMs = start;
        abEndMs = end;
        abDurationSec = meta.durationSec;
        abLoopCount = 0;
        abLastLoopJumpAtMs = 0L;
        abLastLoopLogAtMs = 0L;
        startAbLoopTicker(ctx.getApplicationContext());
        VortexGramLogManager.i(ctx, "[VortexPlayer] ab_set_b_manual a=" + abStartMs
            + "ms b=" + abEndMs + "ms track=" + abTrackKey);
        notifyVortexAbListener();
        return true;
    }

    static void clearAbRepeat(Context ctx, String reason, boolean showToast) {
        boolean wasActive = abStartMs >= 0L || abEndMs >= 0L;
        int loops = abLoopCount;
        stopAbLoopTickerOnly();
        abTrackKey = "";
        abStartMs = -1L;
        abEndMs = -1L;
        abDurationSec = 0;
        abLastLoopJumpAtMs = 0L;
        abLastLoopLogAtMs = 0L;
        abLoopCount = 0;
        if (wasActive && ctx != null) {
            VortexGramLogManager.i(ctx, "[VortexPlayer] ab_clear reason=" + reason + " loops=" + loops);
            if (showToast) {
                Toast.makeText(ctx, VortexGramLocales.t(ctx, "audio_ab_cleared_toast"), Toast.LENGTH_SHORT).show();
            }
        }
        notifyVortexAbListener();
    }

    private static void stopAbLoopTickerOnly() {
        if (abLoopTicker != null) {
            mainHandler.removeCallbacks(abLoopTicker);
            abLoopTicker = null;
        }
    }

    private static void startAbLoopTicker(final Context appCtx) {
        stopAbLoopTickerOnly();
        abLoopTicker = new Runnable() {
            @Override
            public void run() {
                if (abStartMs < 0L || abEndMs <= abStartMs || abTrackKey.isEmpty()) {
                    abLoopTicker = null;
                    return;
                }
                Object mc = getMediaController();
                Object msgObj = getPlayingMessageObject(mc);
                if (mc == null || msgObj == null) {
                    clearAbRepeat(appCtx, "playback_stopped", false);
                    return;
                }
                TrackMeta curMeta = extractTrackMeta(msgObj);
                if (!abTrackKey.equals(curMeta.trackKey)) {
                    clearAbRepeat(appCtx, "track_changed", false);
                    return;
                }
                if (isMediaPaused(mc)) {
                    mainHandler.postDelayed(this, AB_LOOP_PAUSED_TICK_MS);
                    return;
                }
                long posMs = getCurrentPositionMs(mc, msgObj);
                if (posMs >= 0L && posMs >= abEndMs - 120L) {
                    long now = SystemClock.elapsedRealtime();
                    if (now - abLastLoopJumpAtMs >= AB_LOOP_DEBOUNCE_MS) {
                        abLastLoopJumpAtMs = now;
                        abLoopCount++;
                        int durSec = curMeta.durationSec > 0 ? curMeta.durationSec : abDurationSec;
                        seekToTimestampMs(appCtx, abStartMs, durSec);
                        if (abLoopCount <= 3 || (now - abLastLoopLogAtMs >= 15000L)) {
                            abLastLoopLogAtMs = now;
                            VortexGramLogManager.i(appCtx, "[VortexPlayer] ab_loop_jump #" + abLoopCount
                                + " from=" + posMs + "ms to=" + abStartMs + "ms");
                        }
                    }
                }
                mainHandler.postDelayed(this, AB_LOOP_TICK_MS);
            }
        };
        mainHandler.postDelayed(abLoopTicker, AB_LOOP_TICK_MS);
    }

    // --- Track Timestamp Bookmarks persistence ---

    public static void invalidateAudioBookmarksCache() {
        synchronized (AUDIO_BM_LOCK) {
            audioBookmarksCache = null;
        }
    }

    private static JSONObject loadAudioBookmarksLocked(Context app) {
        if (audioBookmarksCache != null) return audioBookmarksCache;
        JSONObject root = new JSONObject();
        try {
            File f = new File(app.getFilesDir(), AUDIO_BOOKMARKS_FILE_NAME);
            if (f.exists() && f.length() > 0L && f.length() <= 4L * 1024L * 1024L) {
                byte[] buf = new byte[(int) f.length()];
                int read = 0;
                try (FileInputStream fis = new FileInputStream(f)) {
                    while (read < buf.length) {
                        int r = fis.read(buf, read, buf.length - read);
                        if (r <= 0) break;
                        read += r;
                    }
                }
                root = new JSONObject(new String(buf, 0, read, StandardCharsets.UTF_8));
            }
        } catch (Throwable t) {
            VortexGramLogManager.w(app, "[VortexPlayer] bookmarks_load failed: " + t.getMessage());
            root = new JSONObject();
        }
        audioBookmarksCache = root;
        return root;
    }

    private static void saveAudioBookmarksLocked(Context app, JSONObject root) {
        try {
            File target = new File(app.getFilesDir(), AUDIO_BOOKMARKS_FILE_NAME);
            if (root == null || root.length() == 0) {
                if (target.exists()) target.delete();
                return;
            }
            byte[] data = root.toString().getBytes(StandardCharsets.UTF_8);
            File tmp = new File(app.getFilesDir(), AUDIO_BOOKMARKS_FILE_NAME + ".tmp");
            try (FileOutputStream fos = new FileOutputStream(tmp)) {
                fos.write(data);
                fos.flush();
            }
            if (!tmp.renameTo(target)) {
                try (FileOutputStream fos = new FileOutputStream(target)) {
                    fos.write(data);
                    fos.flush();
                }
                tmp.delete();
            }
        } catch (Throwable t) {
            VortexGramLogManager.e(app, "[VortexPlayer] bookmarks_save failed", t);
        }
    }

    static List<AudioBookmark> getTrackBookmarks(Context ctx, String trackKey) {
        List<AudioBookmark> out = new ArrayList<>();
        if (ctx == null || trackKey == null || trackKey.isEmpty()) return out;
        Context app = ctx.getApplicationContext();
        synchronized (AUDIO_BM_LOCK) {
            JSONObject root = loadAudioBookmarksLocked(app);
            JSONObject entry = root.optJSONObject(trackKey);
            if (entry == null) return out;
            JSONArray arr = entry.optJSONArray("items");
            if (arr == null) return out;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                long id = o.optLong("id", 0L);
                long ms = o.optLong("ms", -1L);
                String note = o.optString("note", "");
                if (ms >= 0L) {
                    out.add(new AudioBookmark(id, ms, note));
                }
            }
        }
        Collections.sort(out, (a, b) -> Long.compare(a.timeMs, b.timeMs));
        return out;
    }

    static float[] getTrackBookmarkFractions(Context ctx, String trackKey, int durSec) {
        if (ctx == null || trackKey == null || trackKey.isEmpty() || durSec <= 0) return null;
        List<AudioBookmark> list = getTrackBookmarks(ctx, trackKey);
        if (list.isEmpty()) return null;
        float durMs = durSec * 1000f;
        float[] fracs = new float[list.size()];
        for (int i = 0; i < list.size(); i++) {
            fracs[i] = Math.max(0f, Math.min(1f, list.get(i).timeMs / durMs));
        }
        return fracs;
    }

    static AudioBookmark addTrackBookmark(Context ctx, TrackMeta meta, long timeMs, String note) {
        if (ctx == null || meta == null || meta.trackKey == null || meta.trackKey.isEmpty()) return null;
        Context app = ctx.getApplicationContext();
        long durMs = meta.durationSec > 0 ? meta.durationSec * 1000L : Long.MAX_VALUE;
        long clampedMs = Math.max(0L, Math.min(durMs, timeMs));
        String cleanNote = note != null ? note.trim() : "";
        if (cleanNote.length() > 80) cleanNote = cleanNote.substring(0, 80);

        AudioBookmark created = null;
        int totalForTrack = 0;
        synchronized (AUDIO_BM_LOCK) {
            try {
                JSONObject root = loadAudioBookmarksLocked(app);
                JSONObject entry = root.optJSONObject(meta.trackKey);
                if (entry == null) {
                    // Prune oldest track if over limit
                    if (root.length() >= MAX_BOOKMARKED_TRACKS) {
                        String oldestKey = null;
                        long oldestTs = Long.MAX_VALUE;
                        Iterator<String> it = root.keys();
                        while (it.hasNext()) {
                            String k = it.next();
                            JSONObject obj = root.optJSONObject(k);
                            long updated = obj != null ? obj.optLong("updated", 0L) : 0L;
                            if (updated < oldestTs) {
                                oldestTs = updated;
                                oldestKey = k;
                            }
                        }
                        if (oldestKey != null) root.remove(oldestKey);
                    }
                    entry = new JSONObject();
                    root.put(meta.trackKey, entry);
                }
                entry.put("title", !meta.rawTitle.isEmpty() ? meta.rawTitle : meta.cleanTitle);
                entry.put("artist", !meta.rawArtist.isEmpty() ? meta.rawArtist : meta.cleanArtist);
                entry.put("dur", meta.durationSec);
                entry.put("updated", System.currentTimeMillis());

                JSONArray arr = entry.optJSONArray("items");
                if (arr == null) {
                    arr = new JSONArray();
                    entry.put("items", arr);
                }
                // If an existing bookmark is within 600ms, update it instead of creating a duplicate
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o != null && Math.abs(o.optLong("ms", -9999L) - clampedMs) <= 600L) {
                        if (!cleanNote.isEmpty()) o.put("note", cleanNote);
                        created = new AudioBookmark(o.optLong("id", System.currentTimeMillis()), o.optLong("ms", clampedMs), o.optString("note", ""));
                        totalForTrack = arr.length();
                        saveAudioBookmarksLocked(app, root);
                        break;
                    }
                }
                if (created == null) {
                    if (arr.length() >= MAX_BOOKMARKS_PER_TRACK) {
                        JSONArray trimmed = new JSONArray();
                        for (int i = 1; i < arr.length(); i++) {
                            trimmed.put(arr.opt(i));
                        }
                        arr = trimmed;
                        entry.put("items", arr);
                    }
                    long id = System.currentTimeMillis();
                    JSONObject item = new JSONObject();
                    item.put("id", id);
                    item.put("ms", clampedMs);
                    item.put("note", cleanNote);
                    arr.put(item);
                    totalForTrack = arr.length();
                    created = new AudioBookmark(id, clampedMs, cleanNote);
                    saveAudioBookmarksLocked(app, root);
                }
            } catch (Throwable t) {
                VortexGramLogManager.e(app, "[VortexPlayer] bookmark_add failed", t);
            }
        }
        if (created != null) {
            VortexGramLogManager.i(app, "[VortexPlayer] bookmark_add track=" + meta.trackKey
                + " ms=" + created.timeMs + " note_len=" + created.note.length() + " total=" + totalForTrack);
        }
        return created;
    }

    static boolean updateTrackBookmarkNote(Context ctx, String trackKey, long bookmarkId, String newNote) {
        if (ctx == null || trackKey == null || trackKey.isEmpty()) return false;
        Context app = ctx.getApplicationContext();
        String cleanNote = newNote != null ? newNote.trim() : "";
        if (cleanNote.length() > 80) cleanNote = cleanNote.substring(0, 80);
        boolean updated = false;
        synchronized (AUDIO_BM_LOCK) {
            try {
                JSONObject root = loadAudioBookmarksLocked(app);
                JSONObject entry = root.optJSONObject(trackKey);
                JSONArray arr = entry != null ? entry.optJSONArray("items") : null;
                if (arr != null) {
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject o = arr.optJSONObject(i);
                        if (o != null && o.optLong("id", -1L) == bookmarkId) {
                            o.put("note", cleanNote);
                            entry.put("updated", System.currentTimeMillis());
                            updated = true;
                            saveAudioBookmarksLocked(app, root);
                            break;
                        }
                    }
                }
            } catch (Throwable t) {
                VortexGramLogManager.e(app, "[VortexPlayer] bookmark_edit failed", t);
            }
        }
        if (updated) {
            VortexGramLogManager.i(app, "[VortexPlayer] bookmark_edit track=" + trackKey + " id=" + bookmarkId);
        }
        return updated;
    }

    static boolean deleteTrackBookmark(Context ctx, String trackKey, long bookmarkId) {
        if (ctx == null || trackKey == null || trackKey.isEmpty()) return false;
        Context app = ctx.getApplicationContext();
        boolean removed = false;
        synchronized (AUDIO_BM_LOCK) {
            try {
                JSONObject root = loadAudioBookmarksLocked(app);
                JSONObject entry = root.optJSONObject(trackKey);
                JSONArray arr = entry != null ? entry.optJSONArray("items") : null;
                if (arr != null) {
                    JSONArray next = new JSONArray();
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject o = arr.optJSONObject(i);
                        if (o != null && o.optLong("id", -1L) == bookmarkId) {
                            removed = true;
                        } else if (o != null) {
                            next.put(o);
                        }
                    }
                    if (removed) {
                        if (next.length() == 0) {
                            root.remove(trackKey);
                        } else {
                            entry.put("items", next);
                            entry.put("updated", System.currentTimeMillis());
                        }
                        saveAudioBookmarksLocked(app, root);
                    }
                }
            } catch (Throwable t) {
                VortexGramLogManager.e(app, "[VortexPlayer] bookmark_del failed", t);
            }
        }
        if (removed) {
            VortexGramLogManager.i(app, "[VortexPlayer] bookmark_del track=" + trackKey + " id=" + bookmarkId);
        }
        return removed;
    }

    static int clearTrackBookmarks(Context ctx, String trackKey) {
        if (ctx == null || trackKey == null || trackKey.isEmpty()) return 0;
        Context app = ctx.getApplicationContext();
        int count = 0;
        synchronized (AUDIO_BM_LOCK) {
            JSONObject root = loadAudioBookmarksLocked(app);
            JSONObject entry = root.optJSONObject(trackKey);
            JSONArray arr = entry != null ? entry.optJSONArray("items") : null;
            if (arr != null) count = arr.length();
            if (entry != null) {
                root.remove(trackKey);
                saveAudioBookmarksLocked(app, root);
            }
        }
        if (count > 0) {
            VortexGramLogManager.i(app, "[VortexPlayer] bookmark_clear track=" + trackKey + " removed=" + count);
        }
        return count;
    }
}
