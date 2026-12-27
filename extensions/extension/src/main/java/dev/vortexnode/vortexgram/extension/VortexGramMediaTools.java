package dev.vortexnode.vortexgram.extension;

import android.app.Activity;
import android.app.KeyguardManager;
import android.content.Context;
import android.media.AudioManager;
import android.os.Build;
import android.os.PowerManager;
import android.view.KeyEvent;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Runtime hooks for Media & Audio Enhancer patch (6th patch).
 * Handles:
 *  - Start fullscreen videos muted in PhotoViewer (keep_videos_muted):
 *    mutes VideoPlayer on prepare + async ExoPlayer creation, blocks automatic unmute
 *    until Volume + is pressed, and keeps Volume - from unmuting.
 *  - Auto-pause on background & lock screen (autopause_video, autopause_round, autopause_voice):
 *    uses stock PhotoViewer.pauseVideo() and MediaController.pauseMessage() so One UI MediaSession
 *    transitions cleanly to PAUSED without hanging. Skips PiP mode and never touches music.
 */
public final class VortexGramMediaTools {

    private static volatile boolean mediaEnhancerPatched = false;
    private static volatile String mediaBridgeStatus = "none";

    // PhotoViewer structural bridge
    private static volatile String pvHasInstanceName = "";
    private static volatile String pvGetInstanceName = "";
    private static volatile String pvIsVisibleName = "";
    private static volatile String pvPauseVideoName = "";
    private static volatile String pvVideoPlayerFieldName = "";

    // VideoPlayer (Lobc) structural bridge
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

    // Cached reflection handles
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

    // Mute tracking for current PhotoViewer player instance
    private static volatile WeakReference<Object> lastMutedPlayerRef;
    private static volatile boolean currentPlayerMutedByHook = false;
    private static volatile boolean consumeNextVolumeUpKeyUp = false;
    private static volatile boolean consumeNextVolumeDownKeyUp = false;
    private static final ThreadLocal<Boolean> allowVolumeBypass = new ThreadLocal<>();

    private VortexGramMediaTools() {}

    public static void markMediaEnhancerPatched() {
        mediaEnhancerPatched = true;
    }

    public static boolean isMediaEnhancerPatched() {
        return mediaEnhancerPatched;
    }

    public static String getMediaBridgeStatus() {
        return mediaBridgeStatus;
    }

    /**
     * Packed format (15 pipe-separated fields):
     * 0: statusSummary
     * 1: pvHasInstanceName
     * 2: pvGetInstanceName
     * 3: pvIsVisibleName
     * 4: pvPauseVideoName
     * 5: pvVideoPlayerFieldName
     * 6: vpClassName
     * 7: vpSetVolumeName
     * 8: vpIsPlayingName
     * 9: mcGetInstanceName
     * 10: mcPauseMessageName
     * 11: mcPlayingMsgFieldName
     * 12: msgObjClassName
     * 13: msgIsVoiceName
     * 14: msgIsRoundVideoName
     */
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

    /**
     * Hooked at the end of PhotoViewer.preparePlayer (t1).
     */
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

    /**
     * Hooked inside VideoPlayer.ensurePlayerCreated (obc.I) right after ExoPlayer field assignment.
     * Catches async HLS/multi-quality ExoPlayer creation that finishes after PhotoViewer.preparePlayer returns.
     */
    public static void onVideoPlayerExoCreated(Object videoPlayer) {
        if (!isPlayerMutedByUs(videoPlayer)) return;
        ensureReflection(videoPlayer.getClass().getClassLoader());
        setPlayerVolumeInternal(videoPlayer, 0.0f);
    }

    /**
     * Hooked at index 0 of VideoPlayer.setVolume(float) (obc.A0).
     * Prevents stock PhotoViewer transitions from silently unmuting a video muted by keep_videos_muted.
     */
    public static float filterVideoPlayerVolume(Object videoPlayer, float volume) {
        if (Boolean.TRUE.equals(allowVolumeBypass.get())) return volume;
        if (volume > 0.0f && isPlayerMutedByUs(videoPlayer)) {
            return 0.0f;
        }
        return volume;
    }

    /**
     * Hooked at index 0 of VideoPlayer.setMute(boolean) (obc.s0).
     * Prevents stock PhotoViewer.J2/s2 from unmuting a video muted by keep_videos_muted.
     */
    public static boolean filterVideoPlayerMute(Object videoPlayer, boolean mute) {
        if (Boolean.TRUE.equals(allowVolumeBypass.get())) return mute;
        if (!mute && isPlayerMutedByUs(videoPlayer)) {
            return true;
        }
        return mute;
    }

    /**
     * Hooked at the start of PhotoViewer$WindowView.dispatchKeyEvent(KeyEvent).
     * When keep_videos_muted is active and the current video is muted by us:
     *  - Volume + unmutes cleanly.
     *  - Volume - adjusts system volume down and stays muted (blocks stock unmute).
     */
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

    /**
     * Hooked right after super.onPause() in LaunchActivity.onPause().
     * Distinguishes app minimize vs screen lock using PowerManager/KeyguardManager.
     */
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

    /**
     * Called from VortexGramLogManager's ACTION_SCREEN_OFF BroadcastReceiver.
     * Catches both foreground screen-off (if isInteractive() was still true during onPause)
     * and locking the screen while Telegram is already running in the background.
     */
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

        // 1. Pause fullscreen PhotoViewer video (skip PiP)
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

        // 2. Pause playing video note and/or voice message in MediaController (never touches music)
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
}
