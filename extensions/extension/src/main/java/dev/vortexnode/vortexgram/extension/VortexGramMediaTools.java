package dev.vortexnode.vortexgram.extension;

import android.app.Activity;
import android.app.KeyguardManager;
import android.content.Context;
import android.media.AudioManager;
import android.os.Build;
import android.view.KeyEvent;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Runtime hooks for Media & Audio Enhancer patch (6th patch).
 * Handles:
 *  - Start videos muted in PhotoViewer (keep_videos_muted)
 *  - Volume buttons unmute/mute control in PhotoViewer (volume_buttons_video_control)
 *  - Auto-pause video and video notes when app goes to background (autopause_video_on_bg)
 *  - Locked-screen guard against accidental voice / video-note playback (locked_voice_guard)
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

    private static void setPlayerVolume(Object player, float volume) {
        if (player == null || mVpSetVolume == null) return;
        try {
            mVpSetVolume.invoke(player, volume);
        } catch (Throwable ignored) {}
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
            setPlayerVolume(videoPlayer, 0.0f);
            lastMutedPlayerRef = new WeakReference<>(videoPlayer);
            currentPlayerMutedByHook = true;
            VortexGramLogManager.i(ctx, "[MediaTools] KeepVideosMuted: muted PhotoViewer video");
        } catch (Throwable t) {
            VortexGramLogManager.w(ctx, "[MediaTools] KeepVideosMuted error: " + t.getMessage());
        }
    }

    /**
     * Hooked at the start of PhotoViewer$WindowView.dispatchKeyEvent(KeyEvent).
     * Returns true if the key event was consumed.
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
        if (ctx == null) return false;

        boolean keepMuted = VortexGramPrefs.isKeepVideosMuted(ctx);
        boolean volCtrl = VortexGramPrefs.isVolumeButtonsVideoControl(ctx);
        if (!keepMuted && !volCtrl) return false;

        ensureReflection(photoViewer.getClass().getClassLoader());
        if (fPvVideoPlayer == null || mVpSetVolume == null) return false;

        try {
            Object videoPlayer = fPvVideoPlayer.get(photoViewer);
            if (videoPlayer == null) return false;

            boolean mutedByUs = isPlayerMutedByUs(videoPlayer);
            AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
            int streamVol = am != null ? am.getStreamVolume(AudioManager.STREAM_MUSIC) : 1;

            if (keyCode == KeyEvent.KEYCODE_VOLUME_UP) {
                if (mutedByUs) {
                    setPlayerVolume(videoPlayer, 1.0f);
                    currentPlayerMutedByHook = false;
                    lastMutedPlayerRef = null;
                    if (streamVol > 0) {
                        consumeNextVolumeUpKeyUp = true;
                        VortexGramLogManager.i(ctx, "[MediaTools] VolumeKey: unmuted PhotoViewer video (vol=" + streamVol + ")");
                        return true;
                    }
                    VortexGramLogManager.i(ctx, "[MediaTools] VolumeKey: unmuted PhotoViewer video from vol=0");
                    return false;
                } else if (volCtrl) {
                    setPlayerVolume(videoPlayer, 1.0f);
                    return false;
                }
            } else if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
                if (mutedByUs) {
                    if (am != null) {
                        am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI);
                    }
                    consumeNextVolumeDownKeyUp = true;
                    return true;
                }
                if (volCtrl && streamVol <= 1) {
                    setPlayerVolume(videoPlayer, 0.0f);
                    lastMutedPlayerRef = new WeakReference<>(videoPlayer);
                    currentPlayerMutedByHook = true;
                    if (am != null) {
                        am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI);
                    }
                    consumeNextVolumeDownKeyUp = true;
                    VortexGramLogManager.i(ctx, "[MediaTools] VolumeKey: muted PhotoViewer video at min volume");
                    return true;
                }
            }
        } catch (Throwable t) {
            VortexGramLogManager.w(ctx, "[MediaTools] VolumeKey error: " + t.getMessage());
        }
        return false;
    }

    /**
     * Hooked right after super.onPause() in LaunchActivity.onPause().
     * Pauses fullscreen PhotoViewer video and playing video notes (round videos),
     * skipping Picture-in-Picture mode and never touching music or voice messages.
     */
    public static void onLaunchActivityPause(Activity activity) {
        if (activity == null) return;
        Context ctx = activity.getApplicationContext();
        if (ctx == null) ctx = VortexGramPrefs.getAppContext();
        if (ctx == null || !VortexGramPrefs.isAutoPauseVideoOnBg(ctx)) return;

        if (Build.VERSION.SDK_INT >= 24 && activity.isInPictureInPictureMode()) {
            return;
        }

        ensureReflection(activity.getClass().getClassLoader());

        // 1. Pause PhotoViewer video if visible and playing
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
                                VortexGramLogManager.i(ctx, "[MediaTools] AutoPauseBg: paused PhotoViewer video");
                            }
                        }
                    }
                }
            }
        } catch (Throwable t) {
            VortexGramLogManager.w(ctx, "[MediaTools] AutoPauseBg(PhotoViewer) error: " + t.getMessage());
        }

        // 2. Pause playing round video note in MediaController (never touch voice/music)
        try {
            if (mMcGetInstance != null && fMcPlayingMsg != null && mMcPauseMessage != null && mMsgIsRoundVideo != null) {
                Object mc = mMcGetInstance.invoke(null);
                if (mc != null) {
                    Object msgObj = fMcPlayingMsg.get(mc);
                    if (msgObj != null && Boolean.TRUE.equals(mMsgIsRoundVideo.invoke(msgObj))) {
                        mMcPauseMessage.invoke(mc, msgObj, Boolean.FALSE);
                        VortexGramLogManager.i(ctx, "[MediaTools] AutoPauseBg: paused playing video note");
                    }
                }
            }
        } catch (Throwable t) {
            VortexGramLogManager.w(ctx, "[MediaTools] AutoPauseBg(RoundVideo) error: " + t.getMessage());
        }
    }

    /**
     * Hooked at the start of MediaController.playMessage(MessageObject)Z.
     * Blocks voice messages and video notes when the device screen is locked (keyguard active).
     * Never blocks regular music/audio tracks.
     */
    public static boolean shouldBlockLockedVoicePlayback(Object messageObject) {
        if (messageObject == null) return false;
        Context ctx = VortexGramPrefs.getAppContext();
        if (ctx == null || !VortexGramPrefs.isLockedVoiceGuard(ctx)) return false;

        ensureReflection(messageObject.getClass().getClassLoader());
        boolean isVoiceOrRound = false;
        try {
            if (mMsgIsVoice != null && Boolean.TRUE.equals(mMsgIsVoice.invoke(messageObject))) {
                isVoiceOrRound = true;
            } else if (mMsgIsRoundVideo != null && Boolean.TRUE.equals(mMsgIsRoundVideo.invoke(messageObject))) {
                isVoiceOrRound = true;
            }
        } catch (Throwable ignored) {}

        if (!isVoiceOrRound) return false;

        try {
            KeyguardManager km = (KeyguardManager) ctx.getSystemService(Context.KEYGUARD_SERVICE);
            if (km != null && km.isKeyguardLocked()) {
                VortexGramLogManager.i(ctx, "[MediaTools] LockedVoiceGuard: blocked voice/video-note playback while screen locked");
                return true;
            }
        } catch (Throwable ignored) {}

        return false;
    }
}
