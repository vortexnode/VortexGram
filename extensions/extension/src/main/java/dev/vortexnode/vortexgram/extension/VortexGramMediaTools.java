package dev.vortexnode.vortexgram.extension;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.KeyguardManager;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.media.AudioManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.widget.Toast;

import java.io.File;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Runtime hooks for Media & Audio Enhancer patch (6th patch).
 * Handles:
 *  - Start fullscreen videos muted in PhotoViewer (keep_videos_muted) + Volume + unmute.
 *  - Auto-pause on background & lock screen (video, video notes, voice; skips PiP & music).
 *  - Detailed media download diagnostics logging (FileLoadOperation: size, DC, chunk/threads,
 *    faster_downloads status, duration, avg KB/s, stalls/maxGap, retries & TL errors).
 *  - Send regular video as round video note (PhotoViewer long-press Send popup + VideoEditedInfo).
 *  - Clear specific chat cache from ProfileActivity 3-dots menu (with native msg_clearcache icon).
 */
public final class VortexGramMediaTools {

    public static final int OPTION_PROFILE_CLEAR_CACHE = 126;

    private static volatile boolean mediaEnhancerPatched = false;
    private static volatile String mediaBridgeStatus = "none";
    private static volatile String stage2BridgeStatus = "none";

    // PhotoViewer structural bridge (Stage 1)
    private static volatile String pvHasInstanceName = "";
    private static volatile String pvGetInstanceName = "";
    private static volatile String pvIsVisibleName = "";
    private static volatile String pvPauseVideoName = "";
    private static volatile String pvVideoPlayerFieldName = "";

    // VideoPlayer structural bridge
    private static volatile String vpClassName = "";
    private static volatile String vpSetVolumeName = "";
    private static volatile String vpIsPlayingName = "";

    // MediaController & MessageObject structural bridge
    private static volatile String mcGetInstanceName = "";
    private static volatile String mcPauseMessageName = "";
    private static volatile String mcPlayingMsgFieldName = "";
    private static volatile String msgObjClassName = "";
    private static volatile String msgIsVoiceName = "";
    private static volatile String msgIsRoundVideoName = "";

    // Stage 2 structural bridge (Download Diagnostics + Video as Round + Profile Clear Cache)
    private static volatile String flClassName = "";
    private static volatile String flDcIdFieldName = "";
    private static volatile String flTotalBytesFieldName = "";
    private static volatile String flChunkSizeFieldName = "";
    private static volatile String flMaxReqFieldName = "";

    private static volatile String pvIsVideoFieldName = "";
    private static volatile String pvSendPressedName = "";
    private static volatile String ioClassName = "";
    private static volatile String ioAddItemName = "";

    private static volatile String veiClassName = "";
    private static volatile String veiRoundFieldName = "";
    private static volatile String veiStartFieldName = "";
    private static volatile String veiEndFieldName = "";
    private static volatile String veiEstDurFieldName = "";
    private static volatile String veiResWFieldName = "";
    private static volatile String veiResHFieldName = "";
    private static volatile String veiBitrateFieldName = "";

    private static volatile String paOtherItemFieldName = "";
    private static volatile String paGetDialogIdName = "";
    private static volatile String paAddSubItemName = "";

    // Cached reflection handles (Stage 1)
    private static volatile boolean reflectionInit = false;
    private static Method mPvHasInstance;
    private static Method mPvGetInstance;
    private static Method mPvIsVisible;
    private static Method mPvPauseVideo;
    private static Field fPvVideoPlayer;

    private static Method mVpSetVolume;
    private static Method mVpIsPlaying;

    private static Method mMcGetInstance;
    private static Method mMcPauseMessage;
    private static Field fMcPlayingMsg;

    private static Method mMsgIsVoice;
    private static Method mMsgIsRoundVideo;

    // Cached reflection handles (Stage 2)
    private static volatile boolean stage2ReflectionInit = false;
    private static Field fFlDcId;
    private static Field fFlTotalBytes;
    private static Field fFlChunkSize;
    private static Field fFlMaxReq;

    private static Field fPvIsVideo;
    private static Method mPvSendPressed;
    private static Method mIoAddItem;

    private static Field fVeiRound;
    private static Field fVeiStart;
    private static Field fVeiEnd;
    private static Field fVeiEstDur;
    private static Field fVeiResW;
    private static Field fVeiResH;
    private static Field fVeiBitrate;

    private static Field fPaOtherItem;
    private static Method mPaGetDialogId;
    private static Method mPaAddSubItem;

    private static Field fTlErrorCode;
    private static Field fTlErrorText;

    // Mute tracking for current PhotoViewer player instance
    private static volatile WeakReference<Object> lastMutedPlayerRef;
    private static volatile boolean currentPlayerMutedByHook = false;
    private static volatile boolean consumeNextVolumeUpKeyUp = false;
    private static volatile boolean consumeNextVolumeDownKeyUp = false;
    private static final ThreadLocal<Boolean> allowVolumeBypass = new ThreadLocal<>();

    // Send video as round note state
    private static volatile boolean forceNextVideoAsRound = false;
    private static volatile long forceNextVideoAsRoundTs = 0L;

    // Profile menu dedup (per otherItem instance)
    private static final Map<Object, Boolean> profileMenuInjected =
        Collections.synchronizedMap(new WeakHashMap<>());

    // Download diagnostics tracking (per FileLoadOperation instance, zero leak via WeakHashMap)
    private static final Map<Object, DownloadSession> downloadSessions =
        Collections.synchronizedMap(new WeakHashMap<>());

    private static final ExecutorService bgExecutor = Executors.newSingleThreadExecutor();
    private static final Handler mainHandler = new Handler(Looper.getMainLooper());

    private static final class DownloadSession {
        long startMs;
        long lastEventMs;
        long maxGapMs;
        int dcId;
        long totalBytes;
        int chunkSize;
        int maxReq;
        boolean fastEnabled;
        int chunks;
        int retries;
        int pauses;
        String lastError;
        boolean finished;
    }

    private VortexGramMediaTools() {}

    public static void markMediaEnhancerPatched() {
        mediaEnhancerPatched = true;
    }

    public static boolean isMediaEnhancerPatched() {
        return mediaEnhancerPatched;
    }

    public static String getMediaBridgeStatus() {
        if ("none".equals(stage2BridgeStatus)) return mediaBridgeStatus;
        return mediaBridgeStatus + "," + stage2BridgeStatus;
    }

    public static void registerMediaBridge(String packed) {
        if (packed == null || packed.isEmpty()) return;
        String[] p = packed.split("\\|", -1);
        if (p.length >= 1) mediaBridgeStatus = p[0];
        if (p.length >= 2) pvHasInstanceName = p[1];
        if (p.length >= 3) pvGetInstanceName = p[2];
        if (p.length >= 4) pvIsVisibleName = p[3];
        if (p.length >= 5) pvPauseVideoName = p[4];
        if (p.length >= 6) pvVideoPlayerFieldName = p[5];
        if (p.length >= 7) vpClassName = p[6];
        if (p.length >= 8) vpSetVolumeName = p[7];
        if (p.length >= 9) vpIsPlayingName = p[8];
        if (p.length >= 10) mcGetInstanceName = p[9];
        if (p.length >= 11) mcPauseMessageName = p[10];
        if (p.length >= 12) mcPlayingMsgFieldName = p[11];
        if (p.length >= 13) msgObjClassName = p[12];
        if (p.length >= 14) msgIsVoiceName = p[13];
        if (p.length >= 15) msgIsRoundVideoName = p[14];
        reflectionInit = false;
    }

    public static void registerStage2Bridge(String packed) {
        if (packed == null || packed.isEmpty()) return;
        String[] p = packed.split("\\|", -1);
        if (p.length >= 1) stage2BridgeStatus = p[0];
        if (p.length >= 2) flClassName = p[1];
        if (p.length >= 3) flDcIdFieldName = p[2];
        if (p.length >= 4) flTotalBytesFieldName = p[3];
        if (p.length >= 5) flChunkSizeFieldName = p[4];
        if (p.length >= 6) flMaxReqFieldName = p[5];
        if (p.length >= 7) pvIsVideoFieldName = p[6];
        if (p.length >= 8) pvSendPressedName = p[7];
        if (p.length >= 9) ioClassName = p[8];
        if (p.length >= 10) ioAddItemName = p[9];
        if (p.length >= 11) veiClassName = p[10];
        if (p.length >= 12) veiRoundFieldName = p[11];
        if (p.length >= 13) veiStartFieldName = p[12];
        if (p.length >= 14) veiEndFieldName = p[13];
        if (p.length >= 15) veiEstDurFieldName = p[14];
        if (p.length >= 16) veiResWFieldName = p[15];
        if (p.length >= 17) veiResHFieldName = p[16];
        if (p.length >= 18) veiBitrateFieldName = p[17];
        if (p.length >= 19) paOtherItemFieldName = p[18];
        if (p.length >= 20) paGetDialogIdName = p[19];
        if (p.length >= 21) paAddSubItemName = p[20];
        stage2ReflectionInit = false;
    }

    private static void ensureReflection(ClassLoader cl) {
        if (reflectionInit) return;
        synchronized (VortexGramMediaTools.class) {
            if (reflectionInit) return;
            try {
                ClassLoader loader = cl != null ? cl : VortexGramMediaTools.class.getClassLoader();
                if (loader == null) return;

                try {
                    Class<?> pvCls = Class.forName("org.telegram.ui.PhotoViewer", false, loader);
                    if (!pvHasInstanceName.isEmpty()) {
                        mPvHasInstance = pvCls.getDeclaredMethod(pvHasInstanceName);
                        mPvHasInstance.setAccessible(true);
                    }
                    if (!pvGetInstanceName.isEmpty()) {
                        mPvGetInstance = pvCls.getDeclaredMethod(pvGetInstanceName);
                        mPvGetInstance.setAccessible(true);
                    }
                    if (!pvIsVisibleName.isEmpty()) {
                        mPvIsVisible = pvCls.getDeclaredMethod(pvIsVisibleName);
                        mPvIsVisible.setAccessible(true);
                    }
                    if (!pvPauseVideoName.isEmpty()) {
                        mPvPauseVideo = pvCls.getDeclaredMethod(pvPauseVideoName);
                        mPvPauseVideo.setAccessible(true);
                    }
                    if (!pvVideoPlayerFieldName.isEmpty()) {
                        fPvVideoPlayer = pvCls.getDeclaredField(pvVideoPlayerFieldName);
                        fPvVideoPlayer.setAccessible(true);
                    }
                } catch (Throwable ignored) {}

                try {
                    if (!vpClassName.isEmpty()) {
                        Class<?> vpCls = Class.forName(vpClassName, false, loader);
                        if (!vpSetVolumeName.isEmpty()) {
                            mVpSetVolume = vpCls.getDeclaredMethod(vpSetVolumeName, float.class);
                            mVpSetVolume.setAccessible(true);
                        }
                        if (!vpIsPlayingName.isEmpty()) {
                            mVpIsPlaying = vpCls.getDeclaredMethod(vpIsPlayingName);
                            mVpIsPlaying.setAccessible(true);
                        }
                    }
                } catch (Throwable ignored) {}

                try {
                    Class<?> msgCls = !msgObjClassName.isEmpty()
                        ? Class.forName(msgObjClassName, false, loader)
                        : null;
                    if (msgCls != null) {
                        if (!msgIsVoiceName.isEmpty()) {
                            mMsgIsVoice = msgCls.getDeclaredMethod(msgIsVoiceName);
                            mMsgIsVoice.setAccessible(true);
                        }
                        if (!msgIsRoundVideoName.isEmpty()) {
                            mMsgIsRoundVideo = msgCls.getDeclaredMethod(msgIsRoundVideoName);
                            mMsgIsRoundVideo.setAccessible(true);
                        }
                    }
                    Class<?> mcCls = Class.forName("org.telegram.messenger.MediaController", false, loader);
                    if (!mcGetInstanceName.isEmpty()) {
                        mMcGetInstance = mcCls.getDeclaredMethod(mcGetInstanceName);
                        mMcGetInstance.setAccessible(true);
                    }
                    if (!mcPlayingMsgFieldName.isEmpty()) {
                        fMcPlayingMsg = mcCls.getDeclaredField(mcPlayingMsgFieldName);
                        fMcPlayingMsg.setAccessible(true);
                    }
                    if (!mcPauseMessageName.isEmpty() && msgCls != null) {
                        mMcPauseMessage = mcCls.getDeclaredMethod(mcPauseMessageName, msgCls, boolean.class);
                        mMcPauseMessage.setAccessible(true);
                    }
                } catch (Throwable ignored) {}
            } finally {
                reflectionInit = true;
            }
        }
    }

    private static void ensureStage2Reflection(ClassLoader cl) {
        if (stage2ReflectionInit) return;
        synchronized (VortexGramMediaTools.class) {
            if (stage2ReflectionInit) return;
            try {
                ClassLoader loader = cl != null ? cl : VortexGramMediaTools.class.getClassLoader();
                if (loader == null) return;

                try {
                    if (!flClassName.isEmpty()) {
                        Class<?> flCls = Class.forName(flClassName, false, loader);
                        if (!flDcIdFieldName.isEmpty()) {
                            fFlDcId = flCls.getDeclaredField(flDcIdFieldName);
                            fFlDcId.setAccessible(true);
                        }
                        if (!flTotalBytesFieldName.isEmpty()) {
                            fFlTotalBytes = flCls.getDeclaredField(flTotalBytesFieldName);
                            fFlTotalBytes.setAccessible(true);
                        }
                        if (!flChunkSizeFieldName.isEmpty()) {
                            fFlChunkSize = flCls.getDeclaredField(flChunkSizeFieldName);
                            fFlChunkSize.setAccessible(true);
                        }
                        if (!flMaxReqFieldName.isEmpty()) {
                            fFlMaxReq = flCls.getDeclaredField(flMaxReqFieldName);
                            fFlMaxReq.setAccessible(true);
                        }
                    }
                } catch (Throwable ignored) {}

                try {
                    Class<?> errCls = Class.forName("org.telegram.tgnet.TLRPC$TL_error", false, loader);
                    fTlErrorCode = errCls.getField("code");
                    fTlErrorText = errCls.getField("text");
                } catch (Throwable ignored) {}

                try {
                    Class<?> pvCls = Class.forName("org.telegram.ui.PhotoViewer", false, loader);
                    if (!pvIsVideoFieldName.isEmpty()) {
                        fPvIsVideo = pvCls.getDeclaredField(pvIsVideoFieldName);
                        fPvIsVideo.setAccessible(true);
                    }
                    if (!pvSendPressedName.isEmpty()) {
                        mPvSendPressed = pvCls.getDeclaredMethod(
                            pvSendPressedName,
                            boolean.class, int.class, int.class, boolean.class, boolean.class, boolean.class
                        );
                        mPvSendPressed.setAccessible(true);
                    }
                } catch (Throwable ignored) {}

                try {
                    if (!ioClassName.isEmpty() && !ioAddItemName.isEmpty()) {
                        Class<?> ioCls = Class.forName(ioClassName, false, loader);
                        mIoAddItem = ioCls.getDeclaredMethod(
                            ioAddItemName,
                            int.class, CharSequence.class, Runnable.class, boolean.class
                        );
                        mIoAddItem.setAccessible(true);
                    }
                } catch (Throwable ignored) {}

                try {
                    if (!veiClassName.isEmpty()) {
                        Class<?> veiCls = Class.forName(veiClassName, false, loader);
                        if (!veiRoundFieldName.isEmpty()) {
                            fVeiRound = veiCls.getDeclaredField(veiRoundFieldName);
                            fVeiRound.setAccessible(true);
                        }
                        if (!veiStartFieldName.isEmpty()) {
                            fVeiStart = veiCls.getDeclaredField(veiStartFieldName);
                            fVeiStart.setAccessible(true);
                        }
                        if (!veiEndFieldName.isEmpty()) {
                            fVeiEnd = veiCls.getDeclaredField(veiEndFieldName);
                            fVeiEnd.setAccessible(true);
                        }
                        if (!veiEstDurFieldName.isEmpty()) {
                            fVeiEstDur = veiCls.getDeclaredField(veiEstDurFieldName);
                            fVeiEstDur.setAccessible(true);
                        }
                        if (!veiResWFieldName.isEmpty()) {
                            fVeiResW = veiCls.getDeclaredField(veiResWFieldName);
                            fVeiResW.setAccessible(true);
                        }
                        if (!veiResHFieldName.isEmpty()) {
                            fVeiResH = veiCls.getDeclaredField(veiResHFieldName);
                            fVeiResH.setAccessible(true);
                        }
                        if (!veiBitrateFieldName.isEmpty()) {
                            fVeiBitrate = veiCls.getDeclaredField(veiBitrateFieldName);
                            fVeiBitrate.setAccessible(true);
                        }
                    }
                } catch (Throwable ignored) {}

                try {
                    Class<?> paCls = Class.forName("org.telegram.ui.ProfileActivity", false, loader);
                    if (!paOtherItemFieldName.isEmpty()) {
                        fPaOtherItem = paCls.getDeclaredField(paOtherItemFieldName);
                        fPaOtherItem.setAccessible(true);
                    }
                    if (!paGetDialogIdName.isEmpty()) {
                        mPaGetDialogId = paCls.getDeclaredMethod(paGetDialogIdName);
                        mPaGetDialogId.setAccessible(true);
                    }
                    if (fPaOtherItem != null && !paAddSubItemName.isEmpty()) {
                        Class<?> itemCls = fPaOtherItem.getType();
                        mPaAddSubItem = findMethodInHierarchy(itemCls, paAddSubItemName, int.class, int.class, String.class);
                        if (mPaAddSubItem != null) mPaAddSubItem.setAccessible(true);
                    }
                } catch (Throwable ignored) {}
            } finally {
                stage2ReflectionInit = true;
            }
        }
    }

    private static Method findMethodInHierarchy(Class<?> cls, String name, Class<?>... paramTypes) {
        Class<?> cur = cls;
        while (cur != null && cur != Object.class) {
            try {
                return cur.getDeclaredMethod(name, paramTypes);
            } catch (NoSuchMethodException ignored) {
                cur = cur.getSuperclass();
            }
        }
        return null;
    }

    private static Field findFieldInHierarchy(Class<?> cls, String name) {
        Class<?> cur = cls;
        while (cur != null && cur != Object.class) {
            try {
                Field f = cur.getDeclaredField(name);
                f.setAccessible(true);
                return f;
            } catch (NoSuchFieldException ignored) {
                cur = cur.getSuperclass();
            }
        }
        return null;
    }

    // =========================================================================
    // STAGE 1: KeepVideosMuted + Volume+ + Auto-Pause
    // =========================================================================

    private static boolean isPlayerMutedByUs(Object player) {
        if (!currentPlayerMutedByHook || player == null) return false;
        WeakReference<Object> ref = lastMutedPlayerRef;
        return ref != null && ref.get() == player;
    }

    private static void setPlayerVolumeInternal(Object player, float volume) {
        if (player == null || mVpSetVolume == null) return;
        allowVolumeBypass.set(Boolean.TRUE);
        try {
            mVpSetVolume.invoke(player, volume);
        } catch (Throwable ignored) {
        } finally {
            allowVolumeBypass.remove();
        }
    }

    public static void onPhotoViewerPrepared(Object photoViewer) {
        if (photoViewer == null) return;
        Context ctx = VortexGramPrefs.getAppContext();
        if (ctx == null) return;

        currentPlayerMutedByHook = false;
        lastMutedPlayerRef = null;
        consumeNextVolumeUpKeyUp = false;
        consumeNextVolumeDownKeyUp = false;

        if (!VortexGramPrefs.isKeepVideosMuted(ctx)) return;

        ensureReflection(photoViewer.getClass().getClassLoader());
        if (fPvVideoPlayer == null || mVpSetVolume == null) return;

        try {
            Object videoPlayer = fPvVideoPlayer.get(photoViewer);
            if (videoPlayer == null) return;
            lastMutedPlayerRef = new WeakReference<>(videoPlayer);
            currentPlayerMutedByHook = true;
            setPlayerVolumeInternal(videoPlayer, 0.0f);
            VortexGramLogManager.i(ctx, "[MediaTools] KeepVideosMuted: muted PhotoViewer video");
        } catch (Throwable t) {
            VortexGramLogManager.w(ctx, "[MediaTools] KeepVideosMuted error: " + t.getMessage());
        }
    }

    public static void onVideoPlayerExoCreated(Object videoPlayer) {
        if (!isPlayerMutedByUs(videoPlayer)) return;
        ensureReflection(videoPlayer.getClass().getClassLoader());
        setPlayerVolumeInternal(videoPlayer, 0.0f);
    }

    public static float filterVideoPlayerVolume(Object videoPlayer, float volume) {
        if (Boolean.TRUE.equals(allowVolumeBypass.get())) return volume;
        if (volume > 0.0f && isPlayerMutedByUs(videoPlayer)) {
            return 0.0f;
        }
        return volume;
    }

    public static boolean filterVideoPlayerMute(Object videoPlayer, boolean mute) {
        if (Boolean.TRUE.equals(allowVolumeBypass.get())) return mute;
        if (!mute && isPlayerMutedByUs(videoPlayer)) {
            return true;
        }
        return mute;
    }

    public static boolean onPhotoViewerDispatchKeyEvent(Object photoViewer, KeyEvent event) {
        if (photoViewer == null || event == null) return false;
        int keyCode = event.getKeyCode();
        if (keyCode != KeyEvent.KEYCODE_VOLUME_UP && keyCode != KeyEvent.KEYCODE_VOLUME_DOWN) {
            return false;
        }

        int action = event.getAction();
        if (action == KeyEvent.ACTION_UP) {
            if (keyCode == KeyEvent.KEYCODE_VOLUME_UP && consumeNextVolumeUpKeyUp) {
                consumeNextVolumeUpKeyUp = false;
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN && consumeNextVolumeDownKeyUp) {
                consumeNextVolumeDownKeyUp = false;
                return true;
            }
            return false;
        }
        if (action != KeyEvent.ACTION_DOWN || event.getRepeatCount() != 0) {
            return false;
        }

        Context ctx = VortexGramPrefs.getAppContext();
        if (ctx == null || !VortexGramPrefs.isKeepVideosMuted(ctx)) return false;

        ensureReflection(photoViewer.getClass().getClassLoader());
        if (fPvVideoPlayer == null || mVpSetVolume == null) return false;

        try {
            Object videoPlayer = fPvVideoPlayer.get(photoViewer);
            if (!isPlayerMutedByUs(videoPlayer)) return false;

            AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
            int streamVol = am != null ? am.getStreamVolume(AudioManager.STREAM_MUSIC) : 1;

            if (keyCode == KeyEvent.KEYCODE_VOLUME_UP) {
                currentPlayerMutedByHook = false;
                lastMutedPlayerRef = null;
                setPlayerVolumeInternal(videoPlayer, 1.0f);
                if (streamVol > 0) {
                    consumeNextVolumeUpKeyUp = true;
                    VortexGramLogManager.i(ctx, "[MediaTools] KeepVideosMuted: unmuted via Volume + (vol=" + streamVol + ")");
                    return true;
                }
                VortexGramLogManager.i(ctx, "[MediaTools] KeepVideosMuted: unmuted via Volume + from vol=0");
                return false;
            } else {
                if (am != null) {
                    am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI);
                }
                consumeNextVolumeDownKeyUp = true;
                return true;
            }
        } catch (Throwable t) {
            VortexGramLogManager.w(ctx, "[MediaTools] VolumeKey error: " + t.getMessage());
        }
        return false;
    }

    private static boolean isScreenOffOrLocked(Context ctx) {
        if (ctx == null) return false;
        try {
            PowerManager pm = (PowerManager) ctx.getSystemService(Context.POWER_SERVICE);
            if (pm != null && !pm.isInteractive()) return true;
        } catch (Throwable ignored) {}
        try {
            KeyguardManager km = (KeyguardManager) ctx.getSystemService(Context.KEYGUARD_SERVICE);
            if (km != null && km.isKeyguardLocked()) return true;
        } catch (Throwable ignored) {}
        return false;
    }

    public static void onLaunchActivityPause(Activity activity) {
        if (activity == null) return;
        Context ctx = activity.getApplicationContext();
        if (ctx == null) ctx = VortexGramPrefs.getAppContext();
        if (ctx == null) return;

        boolean screenLocked = isScreenOffOrLocked(ctx);
        boolean pauseVideo = screenLocked ? VortexGramPrefs.isAutoPauseVideoLock(ctx) : VortexGramPrefs.isAutoPauseVideoBg(ctx);
        boolean pauseRound = screenLocked ? VortexGramPrefs.isAutoPauseRoundLock(ctx) : VortexGramPrefs.isAutoPauseRoundBg(ctx);
        boolean pauseVoice = screenLocked ? VortexGramPrefs.isAutoPauseVoiceLock(ctx) : VortexGramPrefs.isAutoPauseVoiceBg(ctx);
        if (!pauseVideo && !pauseRound && !pauseVoice) return;

        boolean inPip = Build.VERSION.SDK_INT >= 24 && activity.isInPictureInPictureMode();
        pauseEnabledMedia(ctx, activity.getClass().getClassLoader(), inPip, pauseVideo, pauseRound, pauseVoice, screenLocked ? "lock" : "bg");
    }

    public static void onScreenOff(Context ctx) {
        if (ctx == null) return;
        boolean pauseVideo = VortexGramPrefs.isAutoPauseVideoLock(ctx);
        boolean pauseRound = VortexGramPrefs.isAutoPauseRoundLock(ctx);
        boolean pauseVoice = VortexGramPrefs.isAutoPauseVoiceLock(ctx);
        if (!pauseVideo && !pauseRound && !pauseVoice) return;
        pauseEnabledMedia(ctx, ctx.getClassLoader(), false, pauseVideo, pauseRound, pauseVoice, "screen_off");
    }

    private static void pauseEnabledMedia(
        Context ctx, ClassLoader cl, boolean inPip,
        boolean pauseVideo, boolean pauseRound, boolean pauseVoice, String trigger
    ) {
        if (!pauseVideo && !pauseRound && !pauseVoice) return;

        ensureReflection(cl);

        if (pauseVideo && !inPip) {
            try {
                if (mPvHasInstance != null && mPvGetInstance != null && mPvIsVisible != null
                        && mPvPauseVideo != null && fPvVideoPlayer != null) {
                    Object hasInst = mPvHasInstance.invoke(null);
                    if (Boolean.TRUE.equals(hasInst)) {
                        Object pv = mPvGetInstance.invoke(null);
                        if (pv != null && Boolean.TRUE.equals(mPvIsVisible.invoke(pv))) {
                            Object vp = fPvVideoPlayer.get(pv);
                            if (vp != null) {
                                boolean playing = mVpIsPlaying == null || Boolean.TRUE.equals(mVpIsPlaying.invoke(vp));
                                if (playing) {
                                    mPvPauseVideo.invoke(pv);
                                    VortexGramLogManager.i(ctx, "[MediaTools] AutoPause(" + trigger + "): paused PhotoViewer video");
                                }
                            }
                        }
                    }
                }
            } catch (Throwable t) {
                VortexGramLogManager.w(ctx, "[MediaTools] AutoPause(Video) error: " + t.getMessage());
            }
        }

        if (pauseRound || pauseVoice) {
            try {
                if (mMcGetInstance != null && fMcPlayingMsg != null && mMcPauseMessage != null) {
                    Object mc = mMcGetInstance.invoke(null);
                    if (mc != null) {
                        Object msgObj = fMcPlayingMsg.get(mc);
                        if (msgObj != null) {
                            boolean isRound = pauseRound && mMsgIsRoundVideo != null
                                && Boolean.TRUE.equals(mMsgIsRoundVideo.invoke(msgObj));
                            boolean isVoice = !isRound && pauseVoice && mMsgIsVoice != null
                                && Boolean.TRUE.equals(mMsgIsVoice.invoke(msgObj));
                            if (isRound || isVoice) {
                                mMcPauseMessage.invoke(mc, msgObj, Boolean.FALSE);
                                VortexGramLogManager.i(ctx, "[MediaTools] AutoPause(" + trigger + "): paused " + (isRound ? "video note" : "voice message"));
                            }
                        }
                    }
                }
            } catch (Throwable t) {
                VortexGramLogManager.w(ctx, "[MediaTools] AutoPause(MediaController) error: " + t.getMessage());
            }
        }
    }

    // =========================================================================
    // STAGE 2 (1): Detailed Media Download Diagnostics (FileLoadOperation)
    // =========================================================================

    private static DownloadSession getOrCreateDownloadSession(Object op) {
        DownloadSession s = downloadSessions.get(op);
        if (s == null) {
            s = new DownloadSession();
            long now = SystemClock.elapsedRealtime();
            s.startMs = now;
            s.lastEventMs = now;
            Context ctx = VortexGramPrefs.getAppContext();
            s.fastEnabled = ctx != null && VortexGramPrefs.isFasterDownloads(ctx);
            downloadSessions.put(op, s);
        }
        return s;
    }

    private static void readFileLoadOpFields(Object op, DownloadSession s) {
        if (op == null || s == null) return;
        ensureStage2Reflection(op.getClass().getClassLoader());
        try {
            if (fFlDcId != null) s.dcId = fFlDcId.getInt(op);
            if (fFlTotalBytes != null) s.totalBytes = fFlTotalBytes.getLong(op);
            if (fFlChunkSize != null) s.chunkSize = fFlChunkSize.getInt(op);
            if (fFlMaxReq != null) s.maxReq = fFlMaxReq.getByte(op) & 0xFF;
        } catch (Throwable ignored) {}
    }

    public static void onDownloadParams(Object op) {
        if (op == null) return;
        try {
            DownloadSession s = getOrCreateDownloadSession(op);
            readFileLoadOpFields(op, s);
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx != null) s.fastEnabled = VortexGramPrefs.isFasterDownloads(ctx);
        } catch (Throwable ignored) {}
    }

    public static void onDownloadStart(Object op) {
        if (op == null) return;
        try {
            DownloadSession s = getOrCreateDownloadSession(op);
            long now = SystemClock.elapsedRealtime();
            if (s.chunks == 0 && s.retries == 0) {
                s.startMs = now;
            }
            s.lastEventMs = now;
            s.finished = false;
            readFileLoadOpFields(op, s);
        } catch (Throwable ignored) {}
    }

    public static void onDownloadChunkResult(Object op, Object tlError) {
        if (op == null) return;
        try {
            DownloadSession s = getOrCreateDownloadSession(op);
            long now = SystemClock.elapsedRealtime();
            long gap = now - s.lastEventMs;
            if (gap > s.maxGapMs) s.maxGapMs = gap;
            s.lastEventMs = now;

            if (tlError != null) {
                s.retries++;
                ensureStage2Reflection(op.getClass().getClassLoader());
                try {
                    int code = fTlErrorCode != null ? fTlErrorCode.getInt(tlError) : 0;
                    String text = fTlErrorText != null ? String.valueOf(fTlErrorText.get(tlError)) : "";
                    s.lastError = code + ":" + text;
                } catch (Throwable ignored) {}
            } else {
                s.chunks++;
            }
        } catch (Throwable ignored) {}
    }

    public static void onDownloadPause(Object op) {
        if (op == null) return;
        try {
            DownloadSession s = downloadSessions.get(op);
            if (s != null) {
                s.pauses++;
            }
        } catch (Throwable ignored) {}
    }

    public static void onDownloadFinished(Object op, String status, int reason) {
        if (op == null) return;
        try {
            DownloadSession s = downloadSessions.get(op);
            if (s == null || s.finished) return;
            s.finished = true;
            readFileLoadOpFields(op, s);

            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx == null) return;

            boolean verbose = VortexGramPrefs.isVerboseLogging(ctx);
            long minBytes = verbose ? 32768L : 262144L;
            boolean hasIssue = s.retries > 0 || ("fail".equals(status) && reason != 1);
            if (s.totalBytes < minBytes && !hasIssue) return;
            if (s.chunks == 0 && s.retries == 0 && "done".equals(status)) return;

            long durMs = Math.max(1L, SystemClock.elapsedRealtime() - s.startMs);
            long avgKbs = (s.totalBytes > 0) ? ((s.totalBytes * 1000L) / (durMs * 1024L)) : 0L;
            int chunkKb = s.chunkSize > 0 ? (s.chunkSize / 1024) : 0;

            StringBuilder sb = new StringBuilder();
            sb.append("[DownloadDiag] ").append(status);
            if ("fail".equals(status)) sb.append("(r=").append(reason).append(")");
            sb.append(" | size=").append(formatBytesShort(s.totalBytes));
            sb.append(" | dc=").append(s.dcId);
            sb.append(" | chunk=").append(chunkKb).append("KBx").append(s.maxReq);
            sb.append(" | fast=").append(s.fastEnabled ? "on" : "off");
            sb.append(" | dur=").append(durMs).append("ms");
            sb.append(" | avg=").append(avgKbs).append("KB/s");
            sb.append(" | chunks=").append(s.chunks);
            sb.append(" | maxGap=").append(s.maxGapMs).append("ms");
            if (s.pauses > 0) sb.append(" | pauses=").append(s.pauses);
            sb.append(" | retries=").append(s.retries);
            if (s.lastError != null && !s.lastError.isEmpty()) {
                sb.append(" | err=").append(s.lastError);
            }
            VortexGramLogManager.i(ctx, sb.toString());
        } catch (Throwable ignored) {}
    }

    private static String formatBytesShort(long bytes) {
        if (bytes < 1024L) return bytes + "B";
        if (bytes < 1024L * 1024L) return String.format(Locale.US, "%.1fKB", bytes / 1024.0);
        return String.format(Locale.US, "%.2fMB", bytes / (1024.0 * 1024.0));
    }

    // =========================================================================
    // STAGE 2 (2): Send Regular Video as Round Video Note (PhotoViewer)
    // =========================================================================

    public static void onPhotoViewerSendPopup(Object photoViewer, Object itemOptions) {
        if (photoViewer == null || itemOptions == null) return;
        Context ctx = VortexGramPrefs.getAppContext();
        if (ctx == null || !VortexGramPrefs.isSendVideoAsRound(ctx)) return;

        ensureStage2Reflection(photoViewer.getClass().getClassLoader());
        if (fPvIsVideo == null || mPvSendPressed == null || mIoAddItem == null) return;

        try {
            boolean isVideo = fPvIsVideo.getBoolean(photoViewer);
            if (!isVideo) return;

            int iconRes = resolveDrawableId(ctx, "input_video", "msg_video");
            String label = VortexGramLocales.t(ctx, "send_video_as_round_action");
            Runnable action = () -> {
                forceNextVideoAsRound = true;
                forceNextVideoAsRoundTs = SystemClock.uptimeMillis();
                try {
                    mPvSendPressed.invoke(photoViewer, Boolean.TRUE, 0, 0, Boolean.FALSE, Boolean.FALSE, Boolean.FALSE);
                } catch (Throwable t) {
                    forceNextVideoAsRound = false;
                    VortexGramLogManager.w(ctx, "[MediaTools] SendVideoAsRound invoke error: " + t.getMessage());
                }
            };
            mIoAddItem.invoke(itemOptions, iconRes, label, action, Boolean.TRUE);
        } catch (Throwable t) {
            VortexGramLogManager.w(ctx, "[MediaTools] SendVideoAsRound popup error: " + t.getMessage());
        }
    }

    public static void maybeConvertVideoEditedInfoToRound(Object vei) {
        if (vei == null || !forceNextVideoAsRound) return;
        long age = SystemClock.uptimeMillis() - forceNextVideoAsRoundTs;
        forceNextVideoAsRound = false;
        if (age > 15000L) return;

        Context ctx = VortexGramPrefs.getAppContext();
        ensureStage2Reflection(vei.getClass().getClassLoader());
        if (fVeiRound == null) return;

        try {
            fVeiRound.setBoolean(vei, true);
            if (fVeiResW != null) fVeiResW.setInt(vei, 384);
            if (fVeiResH != null) fVeiResH.setInt(vei, 384);
            if (fVeiBitrate != null) fVeiBitrate.setInt(vei, 1000000);

            long startUs = fVeiStart != null ? fVeiStart.getLong(vei) : -1L;
            long endUs = fVeiEnd != null ? fVeiEnd.getLong(vei) : -1L;
            long estDurMs = fVeiEstDur != null ? fVeiEstDur.getLong(vei) : 0L;
            long maxUs = 60_000_000L;

            if (startUs < 0L) startUs = 0L;
            boolean trimmed = false;
            if (endUs > 0L && (endUs - startUs) > maxUs) {
                endUs = startUs + maxUs;
                if (fVeiStart != null) fVeiStart.setLong(vei, startUs);
                if (fVeiEnd != null) fVeiEnd.setLong(vei, endUs);
                if (fVeiEstDur != null) fVeiEstDur.setLong(vei, 60_000L);
                trimmed = true;
            } else if (endUs <= 0L && estDurMs > 60_000L) {
                if (fVeiStart != null) fVeiStart.setLong(vei, 0L);
                if (fVeiEnd != null) fVeiEnd.setLong(vei, maxUs);
                if (fVeiEstDur != null) fVeiEstDur.setLong(vei, 60_000L);
                trimmed = true;
            }

            if (ctx != null) {
                VortexGramLogManager.i(ctx, "[MediaTools] SendVideoAsRound: applied (384x384, trimmed60s=" + trimmed + ")");
            }
        } catch (Throwable t) {
            if (ctx != null) {
                VortexGramLogManager.w(ctx, "[MediaTools] SendVideoAsRound convert error: " + t.getMessage());
            }
        }
    }

    // =========================================================================
    // STAGE 2 (3): Clear Specific Chat Cache from ProfileActivity 3-dots menu
    // =========================================================================

    public static void onProfileMenuCreated(Object profileActivity) {
        if (profileActivity == null) return;
        Context ctx = VortexGramPrefs.getAppContext();
        if (ctx == null || !VortexGramPrefs.isClearChatCacheProfile(ctx)) return;

        ensureStage2Reflection(profileActivity.getClass().getClassLoader());
        if (fPaOtherItem == null || mPaGetDialogId == null || mPaAddSubItem == null) return;

        try {
            long dialogId = (Long) mPaGetDialogId.invoke(profileActivity);
            if (dialogId == 0L) return;

            Object otherItem = fPaOtherItem.get(profileActivity);
            if (otherItem == null) return;
            if (Boolean.TRUE.equals(profileMenuInjected.get(otherItem))) return;

            int iconRes = resolveDrawableId(ctx, "msg_clearcache", "menu_clear_cache", "msg_clear");
            String title = VortexGramLocales.t(ctx, "clear_chat_cache_menu");
            mPaAddSubItem.invoke(otherItem, OPTION_PROFILE_CLEAR_CACHE, iconRes, title);
            profileMenuInjected.put(otherItem, Boolean.TRUE);
        } catch (Throwable t) {
            VortexGramLogManager.w(ctx, "[MediaTools] ProfileClearCache menu error: " + t.getMessage());
        }
    }

    public static boolean onProfileMenuClick(Object profileActivity, Context uiCtx, int itemId) {
        if (itemId != OPTION_PROFILE_CLEAR_CACHE) return false;
        Context appCtx = VortexGramPrefs.getAppContext();
        Context ctx = uiCtx != null ? uiCtx : appCtx;
        if (profileActivity == null || ctx == null) return true;

        ensureStage2Reflection(profileActivity.getClass().getClassLoader());
        if (mPaGetDialogId == null) return true;

        final long dialogId;
        final int account;
        try {
            dialogId = (Long) mPaGetDialogId.invoke(profileActivity);
            Field fAcc = findFieldInHierarchy(profileActivity.getClass(), "currentAccount");
            account = fAcc != null ? fAcc.getInt(profileActivity) : 0;
        } catch (Throwable t) {
            VortexGramLogManager.w(ctx, "[MediaTools] ClearChatCache read dialogId error: " + t.getMessage());
            return true;
        }
        if (dialogId == 0L) return true;

        bgExecutor.execute(() -> {
            File dbFile = resolveFilePathDb(ctx, account);
            List<String> existingPaths = new ArrayList<>();
            long totalBytes = 0L;

            if (dbFile != null && dbFile.exists()) {
                SQLiteDatabase db = null;
                Cursor c = null;
                try {
                    db = SQLiteDatabase.openDatabase(dbFile.getAbsolutePath(), null, SQLiteDatabase.OPEN_READONLY);
                    c = db.rawQuery(
                        "SELECT path FROM paths_by_dialog_id WHERE dialog_id = ?",
                        new String[]{ String.valueOf(dialogId) }
                    );
                    while (c.moveToNext()) {
                        String p = c.getString(0);
                        if (p == null || p.isEmpty()) continue;
                        File f = new File(p);
                        if (f.exists() && f.isFile()) {
                            existingPaths.add(p);
                            totalBytes += f.length();
                        }
                    }
                } catch (Throwable t) {
                    VortexGramLogManager.w(ctx, "[MediaTools] ClearChatCache scan error: " + t.getMessage());
                } finally {
                    if (c != null) try { c.close(); } catch (Throwable ignored) {}
                    if (db != null) try { db.close(); } catch (Throwable ignored) {}
                }
            }

            final int count = existingPaths.size();
            final long bytes = totalBytes;
            mainHandler.post(() -> {
                if (count == 0) {
                    Toast.makeText(ctx, VortexGramLocales.t(ctx, "clear_chat_cache_empty"), Toast.LENGTH_SHORT).show();
                    return;
                }
                showClearCacheConfirmDialog(ctx, dbFile, dialogId, existingPaths, bytes);
            });
        });
        return true;
    }

    private static void showClearCacheConfirmDialog(
        Context ctx, File dbFile, long dialogId, List<String> paths, long totalBytes
    ) {
        try {
            String sizeStr = formatBytesShort(totalBytes);
            String title = VortexGramLocales.t(ctx, "clear_chat_cache_confirm_title");
            String msg = VortexGramLocales.t(ctx, "clear_chat_cache_confirm_msg")
                .replace("%d", String.valueOf(paths.size()))
                .replace("%s", sizeStr);
            String okText = VortexGramLocales.t(ctx, "clear_chat_cache_btn");
            String cancelText = VortexGramLocales.t(ctx, "cancel");

            int theme = VortexGramOneUi.isDark(ctx)
                ? android.R.style.Theme_DeviceDefault_Dialog_Alert
                : android.R.style.Theme_DeviceDefault_Light_Dialog_Alert;

            new AlertDialog.Builder(ctx, theme)
                .setTitle(title)
                .setMessage(msg)
                .setNegativeButton(cancelText, null)
                .setPositiveButton(okText, (d, w) -> executeClearChatCache(ctx, dbFile, dialogId, paths))
                .show();
        } catch (Throwable t) {
            VortexGramLogManager.w(ctx, "[MediaTools] ClearChatCache dialog error: " + t.getMessage());
        }
    }

    private static void executeClearChatCache(Context ctx, File dbFile, long dialogId, List<String> paths) {
        bgExecutor.execute(() -> {
            int deletedFiles = 0;
            long freedBytes = 0L;
            for (String p : paths) {
                try {
                    File f = new File(p);
                    if (f.exists() && f.isFile()) {
                        long len = f.length();
                        if (f.delete()) {
                            deletedFiles++;
                            freedBytes += len;
                        }
                    }
                } catch (Throwable ignored) {}
            }

            if (dbFile != null && dbFile.exists()) {
                SQLiteDatabase db = null;
                try {
                    db = SQLiteDatabase.openDatabase(dbFile.getAbsolutePath(), null, SQLiteDatabase.OPEN_READWRITE);
                    db.beginTransaction();
                    try {
                        db.execSQL(
                            "DELETE FROM paths WHERE path IN (SELECT path FROM paths_by_dialog_id WHERE dialog_id = ?)",
                            new Object[]{ dialogId }
                        );
                        db.execSQL(
                            "DELETE FROM paths_by_dialog_id WHERE dialog_id = ?",
                            new Object[]{ dialogId }
                        );
                        db.setTransactionSuccessful();
                    } finally {
                        db.endTransaction();
                    }
                } catch (Throwable t) {
                    VortexGramLogManager.w(ctx, "[MediaTools] ClearChatCache DB cleanup error: " + t.getMessage());
                } finally {
                    if (db != null) try { db.close(); } catch (Throwable ignored) {}
                }
            }

            final int finalCount = deletedFiles;
            final String sizeStr = formatBytesShort(freedBytes);
            VortexGramLogManager.i(
                ctx,
                "[MediaTools] ClearChatCache: dialogId=" + dialogId + " deleted=" + finalCount + " files (" + sizeStr + ")"
            );
            mainHandler.post(() -> {
                String done = VortexGramLocales.t(ctx, "clear_chat_cache_done")
                    .replace("%s", sizeStr)
                    .replace("%d", String.valueOf(finalCount));
                Toast.makeText(ctx, done, Toast.LENGTH_SHORT).show();
            });
        });
    }

    private static File resolveFilePathDb(Context ctx, int account) {
        File filesDir = ctx.getFilesDir();
        if (filesDir == null) return null;
        if (account > 0) {
            File accDir = new File(filesDir, "account" + account);
            return new File(accDir, "file_to_path.db");
        }
        return new File(filesDir, "file_to_path.db");
    }

    private static int resolveDrawableId(Context ctx, String... names) {
        if (ctx == null) return 0;
        String pkg = ctx.getPackageName();
        for (String name : names) {
            int id = ctx.getResources().getIdentifier(name, "drawable", pkg);
            if (id != 0) return id;
        }
        return 0;
    }
}
