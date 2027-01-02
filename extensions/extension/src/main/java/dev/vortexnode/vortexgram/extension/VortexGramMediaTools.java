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
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.TrafficStats;
import android.os.Process;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;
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
import java.util.Set;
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
 *  - Unified enhanced media send menu (gallery & PhotoViewer long-press Send + SendMessagesHelper).
 *  - Clear specific chat cache (ChatActivity 3-dots menu & DialogsActivity multi-select).
 */
public final class VortexGramMediaTools {

    public static final int OPTION_CLEAR_CHAT_CACHE = 124;

    private static volatile boolean mediaEnhancerPatched = false;
    private static volatile String mediaBridgeStatus = "none";
    private static volatile String stage2BridgeStatus = "none";
    private static volatile String stage3BridgeStatus = "none";
    private static volatile String roundVideoBridgeStatus = "none";
    private static volatile String rvG3gClass = "";
    private static volatile String rvNoiseField = "";
    private static volatile String rvOutResField = "";
    private static volatile String rvCamResField = "";
    private static volatile String rvFpsField = "";
    private static volatile String rvBitrateField = "";
    private static volatile String rvY04SetMethod = "";
    private static volatile String rvOq5FlagField = "";
    private static volatile String rvOq5ValField = "";
    private static volatile String rvSharedConfigClass = "";
    private static volatile String rvInappCameraField = "";
    private static volatile String rvForceForumTabsField = "";
    private static volatile String gifMsgObjClassName = "";
    private static volatile String gifIsVideoObjName = "";
    private static volatile String gifIsVideoMsgName = "";
    private static volatile String gifIsVideoDocName = "";
    private static volatile String gifIsNewGifObjName = "";
    private static volatile String gifIsNewGifDocName = "";
    private static volatile String gifGetMediaName = "";
    private static volatile boolean gifVideoReflectionInit = false;
    private static volatile Method sMsgIsVideoObjMethod = null;
    private static volatile Method sMsgIsVideoMsgMethod = null;
    private static volatile Method sMsgIsVideoDocMethod = null;
    private static volatile Method sMsgIsNewGifObjMethod = null;
    private static volatile Method sMsgIsNewGifDocMethod = null;
    private static volatile Method sMsgGetMediaMethod = null;
    private static volatile Field sMediaDocField = null;
    private static volatile Field sMediaWebpageField = null;
    private static volatile Field sWebpageDocField = null;
    private static volatile long sLastPlayGifLogMs = 0L;
    private static volatile long sLastPlayGifErrMs = 0L;
    private static volatile String pvWindowViewFieldName = "";
    private static volatile String vpGetBufPosName = "";
    private static volatile String vpGetCurPosName = "";
    private static volatile String vpGetDurName = "";
    private static volatile String flStartDlReqName = "";
    private static volatile String utilStageQueueFieldName = "";
    private static volatile String dispatchQueuePostName = "";
    private static volatile String flPauseName = "";
    private static volatile String flPausedFieldName = "";
    private static volatile String flClearOpName = "";
    private static volatile String flAccountFieldName = "";
    private static volatile String flFileNameFieldName = "";
    private static volatile String fileLoaderClassName = "";
    private static volatile String fileLoaderGetInstName = "";
    private static volatile String fileLoaderCancelName = "";
    private static volatile boolean stage3ReflectionInit = false;
    private static Field fPvWindowView;
    private static Method mVpGetBufPos;
    private static Method mVpGetCurPos;
    private static Method mVpGetDur;
    private static Method mFlStartDlReq;
    private static Method mFlPause;
    private static Field fFlPaused;
    private static Method mFlClearOp;
    private static Field fFlAccount;
    private static Field fFlFileName;
    private static Method mFileLoaderGetInst;
    private static Method mFileLoaderCancel;
    private static Field fUtilStageQueue;
    private static Method mDispatchQueuePost;
    private static final Map<Object, WeakReference<Object>> loadControlToPlayer = Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<Object, Boolean> playerPausedMap = Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<Object, Long> playerSeekGraceUntil = Collections.synchronizedMap(new WeakHashMap<>());
    private static final Set<Object> activeStreamOps = Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    private static final Set<Object> pausedStreamOps = Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    private static volatile WeakReference<Object> activePhotoViewerRef = null;
    private static volatile WeakReference<Object> activePhotoViewerPlayerRef = null;
    private static volatile long lastPrefetchBlockLogMs = 0L;
    private static volatile long lastKnownBufAheadMs = -1L;
    private static volatile long lastProxBlockLogMs = 0L;
    private static volatile long hudStartUptimeMs = 0L;
    private static volatile boolean hudLoggedFirstTick = false;
    private static WeakReference<TextView> hudViewRef = null;
    private static int hudLastIconType = -1;
    private static int hudLastLayoutMode = -1;
    private static Runnable hudTickRunnable = null;
    private static long hudLastRxBytes = -1L;
    private static long hudLastSampleMs = 0L;
    private static double hudSmoothedBps = 0.0;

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

    // Stage 2 structural bridge (Download Diagnostics + Smart Faster Downloads + Unified Media Send Menu + Chat Cache)
    private static volatile String flClassName = "";
    private static volatile String flDcIdFieldName = "";
    private static volatile String flTotalBytesFieldName = "";
    private static volatile String flChunkSizeFieldName = "";
    private static volatile String flMaxReqFieldName = "";

    private static volatile String pvIsVideoFieldName = "";
    private static volatile String pvSendPressedName = "";
    private static volatile String ioClassName = "";
    private static volatile String ioPvAddItemName = "";
    private static volatile String ioGalAddItemName = "";
    private static volatile String ioDismissName = "";

    private static volatile String caClassName = "";
    private static volatile String caPhotoLayoutFieldName = "";
    private static volatile String caSendPressedName = "";
    private static volatile String caSendPopupFieldName = "";
    private static volatile String plSelectedPhotosFieldName = "";
    private static volatile String plMenuClickName = "";
    private static volatile String plUncompItemFieldName = "";
    private static volatile String plSpoilerItemFieldName = "";
    private static volatile String peIsVideoFieldName = "";

    private static volatile String smhClassName = "";
    private static volatile String smhCreateVeiName = "";
    private static volatile String smiPathFieldName = "";
    private static volatile String smiVeiFieldName = "";
    private static volatile String smiIsVideoFieldName = "";
    private static volatile String smiSpoilerFieldName = "";

    private static volatile String veiClassName = "";
    private static volatile String veiRoundFieldName = "";
    private static volatile String veiMutedFieldName = "";
    private static volatile String veiStartFieldName = "";
    private static volatile String veiEndFieldName = "";
    private static volatile String veiEstDurFieldName = "";
    private static volatile String veiResWFieldName = "";
    private static volatile String veiResHFieldName = "";
    private static volatile String veiBitrateFieldName = "";
    private static volatile String veiOrigPathFieldName = "";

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
    private static Method mIoPvAddItem;
    private static Method mIoGalAddItem;
    private static Method mIoDismiss;

    private static Field fCaPhotoLayout;
    private static Method mCaSendPressed;
    private static Field fCaSendPopup;
    private static Field fPlSelectedPhotos;
    private static Method mPlMenuClick;
    private static Field fPlUncompItem;
    private static Field fPlSpoilerItem;

    private static Method mSmhCreateVei;
    private static Field fSmiPath;
    private static Field fSmiVei;
    private static Field fSmiIsVideo;
    private static Field fSmiSpoiler;

    private static Class<?> clsVei;
    private static Field fVeiRound;
    private static Field fVeiMuted;
    private static Field fVeiStart;
    private static Field fVeiEnd;
    private static Field fVeiEstDur;
    private static Field fVeiResW;
    private static Field fVeiResH;
    private static Field fVeiBitrate;
    private static Field fVeiOrigPath;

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
        StringBuilder sb = new StringBuilder(mediaBridgeStatus);
        if (!"none".equals(stage2BridgeStatus)) {
            sb.append(",").append(stage2BridgeStatus);
        }
        if (!"none".equals(stage3BridgeStatus)) {
            sb.append(",").append(stage3BridgeStatus);
        }
        if (!"none".equals(roundVideoBridgeStatus)) {
            sb.append(",").append(roundVideoBridgeStatus);
        }
        return sb.toString();
    }

    public static void registerStage3Bridge(String packed) {
        if (packed == null || packed.isEmpty()) return;
        String[] p = packed.split("\\|", -1);
        if (p.length >= 1) stage3BridgeStatus = p[0];
        if (p.length >= 2) pvWindowViewFieldName = p[1];
        if (p.length >= 3) vpGetBufPosName = p[2];
        if (p.length >= 4) vpGetCurPosName = p[3];
        if (p.length >= 5) vpGetDurName = p[4];
        if (p.length >= 6) flStartDlReqName = p[5];
        if (p.length >= 7) utilStageQueueFieldName = p[6];
        if (p.length >= 8) dispatchQueuePostName = p[7];
        if (p.length >= 9) flPauseName = p[8];
        if (p.length >= 10) flPausedFieldName = p[9];
        if (p.length >= 11) flClearOpName = p[10];
        if (p.length >= 12) flAccountFieldName = p[11];
        if (p.length >= 13) flFileNameFieldName = p[12];
        if (p.length >= 14) fileLoaderClassName = p[13];
        if (p.length >= 15) fileLoaderGetInstName = p[14];
        if (p.length >= 16) fileLoaderCancelName = p[15];
        if (p.length >= 17) gifMsgObjClassName = p[16];
        if (p.length >= 18) gifIsVideoObjName = p[17];
        if (p.length >= 19) gifIsVideoMsgName = p[18];
        if (p.length >= 20) gifIsVideoDocName = p[19];
        if (p.length >= 21) gifIsNewGifObjName = p[20];
        if (p.length >= 22) gifIsNewGifDocName = p[21];
        if (p.length >= 23) gifGetMediaName = p[22];
        stage3ReflectionInit = false;
        gifVideoReflectionInit = false;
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
        if (p.length >= 10) ioPvAddItemName = p[9];
        if (p.length >= 11) ioGalAddItemName = p[10];
        if (p.length >= 12) caClassName = p[11];
        if (p.length >= 13) caPhotoLayoutFieldName = p[12];
        if (p.length >= 14) caSendPressedName = p[13];
        if (p.length >= 15) plSelectedPhotosFieldName = p[14];
        if (p.length >= 16) plMenuClickName = p[15];
        if (p.length >= 17) plUncompItemFieldName = p[16];
        if (p.length >= 18) plSpoilerItemFieldName = p[17];
        if (p.length >= 19) peIsVideoFieldName = p[18];
        if (p.length >= 20) smhClassName = p[19];
        if (p.length >= 21) smhCreateVeiName = p[20];
        if (p.length >= 22) smiPathFieldName = p[21];
        if (p.length >= 23) smiVeiFieldName = p[22];
        if (p.length >= 24) smiIsVideoFieldName = p[23];
        if (p.length >= 25) smiSpoilerFieldName = p[24];
        if (p.length >= 26) veiClassName = p[25];
        if (p.length >= 27) veiRoundFieldName = p[26];
        if (p.length >= 28) veiStartFieldName = p[27];
        if (p.length >= 29) veiEndFieldName = p[28];
        if (p.length >= 30) veiEstDurFieldName = p[29];
        if (p.length >= 31) veiResWFieldName = p[30];
        if (p.length >= 32) veiResHFieldName = p[31];
        if (p.length >= 33) veiBitrateFieldName = p[32];
        if (p.length >= 34) veiOrigPathFieldName = p[33];
        if (p.length >= 35) veiMutedFieldName = p[34];
        if (p.length >= 36) ioDismissName = p[35];
        if (p.length >= 37) caSendPopupFieldName = p[36];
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
                        if (!flDcIdFieldName.isEmpty()) fFlDcId = findFieldInHierarchy(flCls, flDcIdFieldName);
                        if (!flTotalBytesFieldName.isEmpty()) fFlTotalBytes = findFieldInHierarchy(flCls, flTotalBytesFieldName);
                        if (!flChunkSizeFieldName.isEmpty()) fFlChunkSize = findFieldInHierarchy(flCls, flChunkSizeFieldName);
                        if (!flMaxReqFieldName.isEmpty()) fFlMaxReq = findFieldInHierarchy(flCls, flMaxReqFieldName);
                    }
                } catch (Throwable ignored) {}

                try {
                    Class<?> errCls = Class.forName("org.telegram.tgnet.TLRPC$TL_error", false, loader);
                    fTlErrorCode = findFieldInHierarchy(errCls, "code");
                    fTlErrorText = findFieldInHierarchy(errCls, "text");
                } catch (Throwable ignored) {}

                try {
                    Class<?> pvCls = Class.forName("org.telegram.ui.PhotoViewer", false, loader);
                    if (!pvIsVideoFieldName.isEmpty()) fPvIsVideo = findFieldInHierarchy(pvCls, pvIsVideoFieldName);
                    if (!pvSendPressedName.isEmpty()) {
                        mPvSendPressed = pvCls.getDeclaredMethod(
                            pvSendPressedName, boolean.class, int.class, int.class, boolean.class, boolean.class, boolean.class
                        );
                        mPvSendPressed.setAccessible(true);
                    }
                } catch (Throwable ignored) {}

                try {
                    if (!ioClassName.isEmpty()) {
                        Class<?> ioCls = Class.forName(ioClassName, false, loader);
                        if (!ioPvAddItemName.isEmpty()) {
                            mIoPvAddItem = ioCls.getDeclaredMethod(
                                ioPvAddItemName, int.class, CharSequence.class, Runnable.class, boolean.class
                            );
                            mIoPvAddItem.setAccessible(true);
                        }
                        if (!ioGalAddItemName.isEmpty()) {
                            mIoGalAddItem = ioCls.getDeclaredMethod(
                                ioGalAddItemName, int.class, CharSequence.class, Runnable.class, boolean.class
                            );
                            mIoGalAddItem.setAccessible(true);
                        }
                        if (!ioDismissName.isEmpty()) {
                            mIoDismiss = ioCls.getDeclaredMethod(ioDismissName);
                            mIoDismiss.setAccessible(true);
                        }
                    }
                } catch (Throwable ignored) {}

                try {
                    if (!caClassName.isEmpty()) {
                        Class<?> caCls = Class.forName(caClassName, false, loader);
                        if (!caPhotoLayoutFieldName.isEmpty()) fCaPhotoLayout = findFieldInHierarchy(caCls, caPhotoLayoutFieldName);
                        if (!caSendPopupFieldName.isEmpty()) fCaSendPopup = findFieldInHierarchy(caCls, caSendPopupFieldName);
                        if (!caSendPressedName.isEmpty()) {
                            mCaSendPressed = caCls.getDeclaredMethod(caSendPressedName);
                            mCaSendPressed.setAccessible(true);
                        }
                    }
                    Class<?> plCls = Class.forName("org.telegram.ui.Components.ChatAttachAlertPhotoLayout", false, loader);
                    if (!plSelectedPhotosFieldName.isEmpty()) fPlSelectedPhotos = findFieldInHierarchy(plCls, plSelectedPhotosFieldName);
                    if (!plMenuClickName.isEmpty()) {
                        mPlMenuClick = plCls.getDeclaredMethod(plMenuClickName, int.class);
                        mPlMenuClick.setAccessible(true);
                    }
                    if (!plUncompItemFieldName.isEmpty()) fPlUncompItem = findFieldInHierarchy(plCls, plUncompItemFieldName);
                    if (!plSpoilerItemFieldName.isEmpty()) fPlSpoilerItem = findFieldInHierarchy(plCls, plSpoilerItemFieldName);
                } catch (Throwable ignored) {}

                try {
                    if (!smhClassName.isEmpty() && !smhCreateVeiName.isEmpty()) {
                        Class<?> smhCls = Class.forName(smhClassName, false, loader);
                        mSmhCreateVei = smhCls.getDeclaredMethod(smhCreateVeiName, long.class, String.class);
                        mSmhCreateVei.setAccessible(true);
                    }
                } catch (Throwable ignored) {}

                try {
                    if (!veiClassName.isEmpty()) {
                        clsVei = Class.forName(veiClassName, false, loader);
                        if (!veiRoundFieldName.isEmpty()) fVeiRound = findFieldInHierarchy(clsVei, veiRoundFieldName);
                        if (!veiMutedFieldName.isEmpty()) fVeiMuted = findFieldInHierarchy(clsVei, veiMutedFieldName);
                        if (!veiStartFieldName.isEmpty()) fVeiStart = findFieldInHierarchy(clsVei, veiStartFieldName);
                        if (!veiEndFieldName.isEmpty()) fVeiEnd = findFieldInHierarchy(clsVei, veiEndFieldName);
                        if (!veiEstDurFieldName.isEmpty()) fVeiEstDur = findFieldInHierarchy(clsVei, veiEstDurFieldName);
                        if (!veiResWFieldName.isEmpty()) fVeiResW = findFieldInHierarchy(clsVei, veiResWFieldName);
                        if (!veiResHFieldName.isEmpty()) fVeiResH = findFieldInHierarchy(clsVei, veiResHFieldName);
                        if (!veiBitrateFieldName.isEmpty()) fVeiBitrate = findFieldInHierarchy(clsVei, veiBitrateFieldName);
                        if (!veiOrigPathFieldName.isEmpty()) fVeiOrigPath = findFieldInHierarchy(clsVei, veiOrigPathFieldName);
                    }
                } catch (Throwable ignored) {}
            } catch (Throwable ignored) {
            } finally {
                stage2ReflectionInit = true;
            }
        }
    }

    // =========================================================================
    // STAGE 2 (1): Smart Faster Downloads (>= 3 MB) & Detailed Download Diagnostics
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

        ClassLoader cl = photoViewer.getClass().getClassLoader();
        ensureReflection(cl);
        ensureStage3Reflection(cl);

        Object videoPlayer = null;
        if (fPvVideoPlayer != null) {
            try {
                videoPlayer = fPvVideoPlayer.get(photoViewer);
            } catch (Throwable ignored) {}
        }
        activePhotoViewerRef = new WeakReference<>(photoViewer);
        activePhotoViewerPlayerRef = videoPlayer != null ? new WeakReference<>(videoPlayer) : null;
        startOrRefreshVideoHud(ctx, photoViewer, videoPlayer);

        if (!VortexGramPrefs.isKeepVideosMuted(ctx)) return;
        if (videoPlayer == null || mVpSetVolume == null) return;

        try {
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

    private static Field findFieldInHierarchy(Class<?> cls, String name) {
        Class<?> c = cls;
        while (c != null && c != Object.class) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                return f;
            } catch (Throwable ignored) {}
            c = c.getSuperclass();
        }
        return null;
    }

    private static final long FAST_DOWNLOAD_MIN_BYTES = 3L * 1024L * 1024L;
    private static volatile boolean forceNextMediaSpoiler = false;
    private static volatile long forceNextMediaSpoilerTs = 0L;

    public static boolean shouldUseFasterDownloads(Object fileLoadOp) {
        Context ctx = VortexGramPrefs.getAppContext();
        if (ctx == null || !VortexGramPrefs.isFasterDownloads(ctx)) return false;
        if (fileLoadOp == null) return false;
        ensureStage2Reflection(fileLoadOp.getClass().getClassLoader());
        try {
            if (fFlTotalBytes != null) {
                long total = fFlTotalBytes.getLong(fileLoadOp);
                // Only engage 512KBx8 on files >= 3 MB so small thumbnails/photos don't saturate DC sockets
                return total >= FAST_DOWNLOAD_MIN_BYTES;
            }
        } catch (Throwable ignored) {}
        return false;
    }

    private static DownloadSession getOrCreateDownloadSession(Object op) {
        DownloadSession s = downloadSessions.get(op);
        if (s == null) {
            s = new DownloadSession();
            long now = SystemClock.elapsedRealtime();
            s.startMs = now;
            s.lastEventMs = now;
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx != null) s.fastEnabled = VortexGramPrefs.isFasterDownloads(ctx);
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
        activeStreamOps.remove(op);
        pausedStreamOps.remove(op);
        try {
            DownloadSession s = downloadSessions.get(op);
            if (s == null || s.finished) return;
            s.finished = true;
            readFileLoadOpFields(op, s);

            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx == null) return;

            // Skip noisy scroll-cancellation events for small thumbnails (reason=0, 0 chunks, 0 retries)
            if ("fail".equals(status) && reason == 0 && s.chunks == 0 && s.retries == 0 && s.totalBytes < 262144L) {
                return;
            }
            boolean verbose = VortexGramPrefs.isVerboseLogging(ctx);
            long minBytes = verbose ? 65536L : 262144L;
            boolean hasIssue = s.retries > 0 || ("fail".equals(status) && reason != 0 && reason != 1);
            if (s.totalBytes < minBytes && !hasIssue) return;
            if (s.chunks == 0 && s.retries == 0 && "done".equals(status)) return;

            long durMs = Math.max(1L, SystemClock.elapsedRealtime() - s.startMs);
            long downloadedBytes;
            if ("done".equals(status)) {
                downloadedBytes = s.totalBytes;
            } else {
                long est = (s.chunks > 0 && s.chunkSize > 0) ? ((long) s.chunks * (long) s.chunkSize) : 0L;
                downloadedBytes = (s.totalBytes > 0L && est > s.totalBytes) ? s.totalBytes : est;
            }
            long avgKbs = (downloadedBytes > 0L) ? ((downloadedBytes * 1000L) / (durMs * 1024L)) : 0L;
            int chunkKb = s.chunkSize > 0 ? (s.chunkSize / 1024) : 0;

            StringBuilder sb = new StringBuilder();
            sb.append("[DownloadDiag] ").append(status);
            if ("fail".equals(status)) sb.append("(r=").append(reason).append(")");
            sb.append(" | size=").append(formatBytesShort(s.totalBytes));
            sb.append(" | dc=").append(s.dcId);
            sb.append(" | chunk=").append(chunkKb).append("KBx").append(s.maxReq);
            sb.append(" | fast=").append(s.fastEnabled ? "smart" : "off");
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
    // STAGE 2 (2): Unified Enhanced Media Send Menu (Gallery + PhotoViewer + SendMessagesHelper)
    // =========================================================================

    public static void onGallerySendPopup(Object chatAttachAlert, Object itemOptions) {
        if (chatAttachAlert == null || itemOptions == null) return;
        Context ctx = VortexGramPrefs.getAppContext();
        if (ctx == null || !VortexGramPrefs.isEnhancedMediaSendMenu(ctx)) return;

        ensureStage2Reflection(chatAttachAlert.getClass().getClassLoader());
        if (mIoGalAddItem == null || mCaSendPressed == null) return;

        try {
            Object photoLayout = fCaPhotoLayout != null ? fCaPhotoLayout.get(chatAttachAlert) : null;
            boolean singleVideo = isSingleVideoSelectedInGallery();

            if (singleVideo) {
                int roundIcon = resolveDrawableId(ctx, "input_video", 0x7f080324);
                String roundLabel = VortexGramLocales.t(ctx, "send_video_as_round_action");
                Runnable roundAction = () -> {
                    dismissGallerySendPopup(chatAttachAlert, itemOptions);
                    forceNextMediaSpoiler = false;
                    forceNextVideoAsRound = true;
                    forceNextVideoAsRoundTs = SystemClock.uptimeMillis();
                    try {
                        mCaSendPressed.invoke(chatAttachAlert);
                    } catch (Throwable t) {
                        forceNextVideoAsRound = false;
                        VortexGramLogManager.w(ctx, "[MediaTools] Gallery SendVideoAsRound error: " + t.getMessage());
                    }
                };
                mIoGalAddItem.invoke(itemOptions, roundIcon, roundLabel, roundAction, Boolean.FALSE);
            }

            if (photoLayout != null && mPlMenuClick != null) {
                int fileIcon = resolveDrawableId(ctx, "msg_filehq", 0x7f080598);
                String fileLabel = VortexGramLocales.t(ctx, "send_without_compression_action");
                Runnable fileAction = () -> {
                    dismissGallerySendPopup(chatAttachAlert, itemOptions);
                    forceNextVideoAsRound = false;
                    forceNextMediaSpoiler = false;
                    try {
                        // id=1 in ChatAttachAlertPhotoLayout.onMenuItemClick -> SendWithoutCompression (button=4)
                        mPlMenuClick.invoke(photoLayout, 1);
                    } catch (Throwable t) {
                        VortexGramLogManager.w(ctx, "[MediaTools] Gallery SendUncompressed error: " + t.getMessage());
                    }
                };
                mIoGalAddItem.invoke(itemOptions, fileIcon, fileLabel, fileAction, Boolean.FALSE);
            }

            int spoilerIcon = resolveDrawableId(ctx, "msg_spoiler", 0x7f08068c);
            String spoilerLabel = VortexGramLocales.t(ctx, "send_with_spoiler_action");
            Runnable spoilerAction = () -> {
                dismissGallerySendPopup(chatAttachAlert, itemOptions);
                forceNextVideoAsRound = false;
                forceNextMediaSpoiler = true;
                forceNextMediaSpoilerTs = SystemClock.uptimeMillis();
                try {
                    mCaSendPressed.invoke(chatAttachAlert);
                } catch (Throwable t) {
                    forceNextMediaSpoiler = false;
                    VortexGramLogManager.w(ctx, "[MediaTools] Gallery SendWithSpoiler error: " + t.getMessage());
                }
            };
            mIoGalAddItem.invoke(itemOptions, spoilerIcon, spoilerLabel, spoilerAction, Boolean.FALSE);
        } catch (Throwable t) {
            VortexGramLogManager.w(ctx, "[MediaTools] Gallery send popup error: " + t.getMessage());
        }
    }

    public static void onGalleryMenuUpdated(Object photoLayout) {
        if (photoLayout == null) return;
        Context ctx = VortexGramPrefs.getAppContext();
        if (ctx == null || !VortexGramPrefs.isEnhancedMediaSendMenu(ctx)) return;

        ensureStage2Reflection(photoLayout.getClass().getClassLoader());
        try {
            if (fPlUncompItem != null) {
                Object v = fPlUncompItem.get(photoLayout);
                if (v instanceof android.view.View) ((android.view.View) v).setVisibility(android.view.View.GONE);
            }
            if (fPlSpoilerItem != null) {
                Object v = fPlSpoilerItem.get(photoLayout);
                if (v instanceof android.view.View) ((android.view.View) v).setVisibility(android.view.View.GONE);
            }
        } catch (Throwable ignored) {}
    }

    @SuppressWarnings("unchecked")
    private static boolean isSingleVideoSelectedInGallery() {
        try {
            if (fPlSelectedPhotos == null || peIsVideoFieldName.isEmpty()) return false;
            Object mapObj = fPlSelectedPhotos.get(null);
            if (!(mapObj instanceof Map)) return false;
            Map<?, ?> map = (Map<?, ?>) mapObj;
            if (map.size() != 1) return false;
            Object entry = map.values().iterator().next();
            if (entry == null) return false;
            Field fIsVid = findFieldInHierarchy(entry.getClass(), peIsVideoFieldName);
            return fIsVid != null && fIsVid.getBoolean(entry);
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static void onPhotoViewerSendPopup(Object photoViewer, Object itemOptions) {
        if (photoViewer == null || itemOptions == null) return;
        Context ctx = VortexGramPrefs.getAppContext();
        if (ctx == null || !VortexGramPrefs.isEnhancedMediaSendMenu(ctx)) return;

        ensureStage2Reflection(photoViewer.getClass().getClassLoader());
        if (mPvSendPressed == null || mIoPvAddItem == null) return;

        try {
            boolean isVideo = fPvIsVideo != null && fPvIsVideo.getBoolean(photoViewer);
            if (isVideo) {
                int iconRes = resolveDrawableId(ctx, "input_video", 0x7f080324);
                String label = VortexGramLocales.t(ctx, "send_video_as_round_action");
                Runnable action = () -> {
                    forceNextMediaSpoiler = false;
                    forceNextVideoAsRound = true;
                    forceNextVideoAsRoundTs = SystemClock.uptimeMillis();
                    try {
                        mPvSendPressed.invoke(photoViewer, Boolean.TRUE, 0, 0, Boolean.FALSE, Boolean.FALSE, Boolean.FALSE);
                    } catch (Throwable t) {
                        forceNextVideoAsRound = false;
                        VortexGramLogManager.w(ctx, "[MediaTools] Editor SendVideoAsRound invoke error: " + t.getMessage());
                    }
                };
                mIoPvAddItem.invoke(itemOptions, iconRes, label, action, Boolean.TRUE);
            }

            int spoilerIcon = resolveDrawableId(ctx, "msg_spoiler", 0x7f08068c);
            String spoilerLabel = VortexGramLocales.t(ctx, "send_with_spoiler_action");
            Runnable spoilerAction = () -> {
                forceNextVideoAsRound = false;
                forceNextMediaSpoiler = true;
                forceNextMediaSpoilerTs = SystemClock.uptimeMillis();
                try {
                    mPvSendPressed.invoke(photoViewer, Boolean.TRUE, 0, 0, Boolean.FALSE, Boolean.FALSE, Boolean.FALSE);
                } catch (Throwable t) {
                    forceNextMediaSpoiler = false;
                    VortexGramLogManager.w(ctx, "[MediaTools] Editor SendWithSpoiler invoke error: " + t.getMessage());
                }
            };
            mIoPvAddItem.invoke(itemOptions, spoilerIcon, spoilerLabel, spoilerAction, Boolean.TRUE);
        } catch (Throwable t) {
            VortexGramLogManager.w(ctx, "[MediaTools] PhotoViewer send popup error: " + t.getMessage());
        }
    }

    public static void onPrepareSendingMedia(ArrayList<?> mediaList) {
        if (mediaList == null || mediaList.isEmpty()) return;

        Context ctx = VortexGramPrefs.getAppContext();
        Object first = mediaList.get(0);

        boolean wantRound = false;
        if (forceNextVideoAsRound) {
            long age = SystemClock.uptimeMillis() - forceNextVideoAsRoundTs;
            forceNextVideoAsRound = false;
            wantRound = age <= 15000L;
        }

        boolean wantSpoiler = false;
        if (forceNextMediaSpoiler) {
            long age = SystemClock.uptimeMillis() - forceNextMediaSpoilerTs;
            forceNextMediaSpoiler = false;
            wantSpoiler = age <= 15000L;
        }

        boolean trackConfirmBatch = (ctx != null && VortexGramPrefs.isConfirmSendPhoto(ctx));

        if (!wantRound && !wantSpoiler && !trackConfirmBatch) return;
        if (first == null) return;

        if (wantRound || wantSpoiler) {
            ClassLoader cl = first.getClass().getClassLoader();
            ensureStage2Reflection(cl);
        }

        try {
            if (fSmiPath == null && !smiPathFieldName.isEmpty()) fSmiPath = findFieldInHierarchy(first.getClass(), smiPathFieldName);
            if (fSmiVei == null && !smiVeiFieldName.isEmpty()) fSmiVei = findFieldInHierarchy(first.getClass(), smiVeiFieldName);
            if (fSmiIsVideo == null && !smiIsVideoFieldName.isEmpty()) fSmiIsVideo = findFieldInHierarchy(first.getClass(), smiIsVideoFieldName);
            if (fSmiSpoiler == null && !smiSpoilerFieldName.isEmpty()) fSmiSpoiler = findFieldInHierarchy(first.getClass(), smiSpoilerFieldName);

            if (trackConfirmBatch) {
                boolean hasPhoto = false;
                for (Object item : mediaList) {
                    if (item == null) continue;
                    boolean isVid = false;
                    try {
                        Object vei = fSmiVei != null ? fSmiVei.get(item) : null;
                        String path = fSmiPath != null ? (String) fSmiPath.get(item) : null;
                        isVid = (fSmiIsVideo != null && fSmiIsVideo.getBoolean(item))
                            || vei != null
                            || isVideoPath(path);
                    } catch (Throwable ignored) {}
                    if (!isVid) {
                        hasPhoto = true;
                        break;
                    }
                }
                VortexGramHooks.onPrepareSendingMediaBatch(mediaList.size(), hasPhoto);
            }

            if (!wantRound && !wantSpoiler) return;

            for (Object item : mediaList) {
                if (item == null) continue;
                if (wantSpoiler && fSmiSpoiler != null) {
                    fSmiSpoiler.setBoolean(item, true);
                }
                if (wantRound) {
                    Object vei = fSmiVei != null ? fSmiVei.get(item) : null;
                    String path = fSmiPath != null ? (String) fSmiPath.get(item) : null;
                    boolean isVid = (fSmiIsVideo != null && fSmiIsVideo.getBoolean(item))
                        || vei != null
                        || isVideoPath(path);
                    if (isVid) {
                        if (vei == null && path != null && !path.isEmpty()) {
                            if (mSmhCreateVei != null) {
                                vei = mSmhCreateVei.invoke(null, 0L, path);
                            }
                            if (vei == null && clsVei != null) {
                                vei = clsVei.getDeclaredConstructor().newInstance();
                                if (fVeiOrigPath != null) fVeiOrigPath.set(vei, path);
                            }
                        }
                        if (vei != null) {
                            boolean hadVei = (fSmiVei != null && fSmiVei.get(item) != null);
                            boolean origIsVid = (fSmiIsVideo != null && fSmiIsVideo.getBoolean(item));
                            applyRoundVideoParams(ctx, vei);
                            if (fSmiVei != null) fSmiVei.set(item, vei);
                            if (fSmiIsVideo != null && !origIsVid) fSmiIsVideo.setBoolean(item, true);
                            if (ctx != null) {
                                String pShort = (path == null) ? "null" : path.substring(Math.max(0, path.lastIndexOf('/') + 1));
                                VortexGramLogManager.i(ctx, "[MediaTools] SendVideoAsRound: smi(hadVei=" + hadVei + ", origIsVid=" + origIsVid + ", file=" + pShort + ")");
                            }
                            wantRound = false;
                        }
                    }
                }
            }
            if (wantSpoiler && ctx != null) {
                VortexGramLogManager.i(ctx, "[MediaTools] SendWithSpoiler: applied to " + mediaList.size() + " item(s)");
            }
        } catch (Throwable t) {
            if (ctx != null) {
                VortexGramLogManager.w(ctx, "[MediaTools] onPrepareSendingMedia error: " + t.getMessage());
            }
        }
    }

    private static void dismissItemOptions(Object itemOptions) {
        if (itemOptions == null || mIoDismiss == null) return;
        try {
            mIoDismiss.invoke(itemOptions);
        } catch (Throwable ignored) {}
    }

    private static void dismissGallerySendPopup(Object chatAttachAlert, Object itemOptions) {
        dismissItemOptions(itemOptions);
        if (chatAttachAlert == null || fCaSendPopup == null) return;
        try {
            Object popup = fCaSendPopup.get(chatAttachAlert);
            if (popup instanceof android.app.Dialog) {
                ((android.app.Dialog) popup).dismiss();
            }
            fCaSendPopup.set(chatAttachAlert, null);
        } catch (Throwable ignored) {}
    }

    private static boolean isVideoPath(String path) {
        if (path == null || path.isEmpty()) return false;
        String lower = path.toLowerCase(Locale.US);
        return lower.endsWith(".mp4")
            || lower.endsWith(".mov")
            || lower.endsWith(".mkv")
            || lower.endsWith(".webm")
            || lower.endsWith(".3gp")
            || lower.endsWith(".m4v");
    }

    private static void applyRoundVideoParams(Context ctx, Object vei) throws Throwable {
        if (vei == null || fVeiRound == null) return;
        fVeiRound.setBoolean(vei, true);
        if (fVeiMuted != null) fVeiMuted.setBoolean(vei, false);
        if (fVeiResW != null) fVeiResW.setInt(vei, 384);
        if (fVeiResH != null) fVeiResH.setInt(vei, 384);
        if (fVeiBitrate != null) fVeiBitrate.setInt(vei, 1000000);

        long startUs = fVeiStart != null ? fVeiStart.getLong(vei) : -1L;
        long endUs = fVeiEnd != null ? fVeiEnd.getLong(vei) : -1L;
        long estDurMs = fVeiEstDur != null ? fVeiEstDur.getLong(vei) : 0L;
        long maxUs = 60_000_000L;

        // Force VideoEditedInfo.needConvert() to return true for gallery/editor videos:
        // when roundVideo==true && startTime<=0 && endTime==-1, Telegram assumes the clip was
        // already recorded as a 384x384 circle and skips square transcoding.
        if (startUs <= 0L) {
            startUs = 1L;
            if (fVeiStart != null) fVeiStart.setLong(vei, startUs);
        }
        boolean trimmed = false;
        if (endUs > 0L && (endUs - startUs) > maxUs) {
            endUs = startUs + maxUs;
            if (fVeiEnd != null) fVeiEnd.setLong(vei, endUs);
            if (fVeiEstDur != null) fVeiEstDur.setLong(vei, 60_000L);
            trimmed = true;
        } else if (endUs <= 0L && estDurMs > 0L) {
            long targetDurMs = Math.min(estDurMs, 60_000L);
            endUs = targetDurMs * 1000L;
            if (fVeiEnd != null) fVeiEnd.setLong(vei, endUs);
            if (estDurMs > 60_000L) {
                if (fVeiEstDur != null) fVeiEstDur.setLong(vei, 60_000L);
                trimmed = true;
            }
        }

        if (ctx != null) {
            VortexGramLogManager.i(ctx, "[MediaTools] SendVideoAsRound: applied (384x384, muted=false, trimmed60s=" + trimmed + ", startUs=" + startUs + ", endUs=" + endUs + ", estDurMs=" + estDurMs + ")");
        }
    }

    private static volatile Field fDocAttrRoundMsg = null;

    public static Object[] filterSentFileCacheForRound(Object[] cached, Object vei) {
        if (vei == null) return cached;
        try {
            ensureStage2Reflection(vei.getClass().getClassLoader());
            if (fVeiRound != null && fVeiRound.getBoolean(vei)) {
                Context ctx = VortexGramPrefs.getAppContext();
                if (ctx != null) {
                    VortexGramLogManager.i(ctx, "[MediaTools] SendVideoAsRound: cache hook (hit=" + (cached != null) + ")");
                }
                return null;
            }
        } catch (Throwable ignored) {}
        return cached;
    }

    public static void applyRoundVideoAttribute(Object docAttr, Object vei) {
        if (docAttr == null || vei == null) return;
        try {
            ensureStage2Reflection(vei.getClass().getClassLoader());
            if (fVeiRound == null || !fVeiRound.getBoolean(vei)) return;
            if (fDocAttrRoundMsg == null) {
                fDocAttrRoundMsg = findFieldInHierarchy(docAttr.getClass(), "round_message");
            }
            if (fDocAttrRoundMsg != null) {
                fDocAttrRoundMsg.setBoolean(docAttr, true);
                Context ctx = VortexGramPrefs.getAppContext();
                if (ctx != null) {
                    VortexGramLogManager.i(ctx, "[MediaTools] SendVideoAsRound: round_message=true applied");
                }
            }
        } catch (Throwable t) {
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx != null) {
                VortexGramLogManager.w(ctx, "[MediaTools] applyRoundVideoAttribute error: " + t.getMessage());
            }
        }
    }

    // =========================================================================
    // STAGE 2 (3): Clear Specific Chat Cache (ChatActivity 3-dots + DialogsActivity multi-select)
    // =========================================================================

    public static void triggerClearChatCacheFromChat(Object chatActivity, Context uiCtx, long dialogId) {
        Context appCtx = VortexGramPrefs.getAppContext();
        Context ctx = uiCtx != null ? uiCtx : appCtx;
        if (chatActivity == null || ctx == null || dialogId == 0L) return;

        int account = 0;
        try {
            Field fAcc = findFieldInHierarchy(chatActivity.getClass(), "currentAccount");
            if (fAcc != null) account = fAcc.getInt(chatActivity);
        } catch (Throwable ignored) {}

        List<Long> ids = new ArrayList<>(1);
        ids.add(dialogId);
        scanAndPromptClearCache(ctx, account, ids);
    }

    public static void onDialogsUpdateClearCacheItem(Object subItem) {
        if (!(subItem instanceof android.view.View)) return;
        Context ctx = VortexGramPrefs.getAppContext();
        if (ctx == null || !VortexGramPrefs.isClearChatCache(ctx)) return;
        try {
            ((android.view.View) subItem).setVisibility(android.view.View.VISIBLE);
            int iconRes = resolveDrawableId(ctx, "msg_clearcache", 0x7f080573);
            String label = VortexGramLocales.t(ctx, "clear_chat_cache_menu");
            try {
                Method mSetIcon = subItem.getClass().getMethod("setIcon", int.class);
                mSetIcon.invoke(subItem, iconRes);
            } catch (Throwable ignored) {}
            try {
                Method mSetText = subItem.getClass().getMethod("setText", CharSequence.class);
                mSetText.invoke(subItem, label);
            } catch (Throwable ignored) {}
        } catch (Throwable ignored) {}
    }

    public static boolean onDialogsSelectedAction(Object dialogsActivity, ArrayList<?> selectedDialogs, int actionId) {
        if (actionId != 103) return false; // 0x67 = Clear from cache in DialogsActivity
        Context appCtx = VortexGramPrefs.getAppContext();
        if (appCtx == null || !VortexGramPrefs.isClearChatCache(appCtx)) return false;
        if (dialogsActivity == null || selectedDialogs == null || selectedDialogs.isEmpty()) return false;

        Context uiCtx = appCtx;
        int account = 0;
        try {
            Method mParent = dialogsActivity.getClass().getMethod("getParentActivity");
            Object act = mParent.invoke(dialogsActivity);
            if (act instanceof Context) uiCtx = (Context) act;
        } catch (Throwable ignored) {}
        try {
            Field fAcc = findFieldInHierarchy(dialogsActivity.getClass(), "currentAccount");
            if (fAcc != null) account = fAcc.getInt(dialogsActivity);
        } catch (Throwable ignored) {}

        List<Long> ids = new ArrayList<>(selectedDialogs.size());
        for (Object o : selectedDialogs) {
            if (o instanceof Long) {
                long id = (Long) o;
                if (id != 0L) ids.add(id);
            }
        }
        if (ids.isEmpty()) return false;

        scanAndPromptClearCache(uiCtx, account, ids);
        return true;
    }

    private static void scanAndPromptClearCache(Context ctx, int account, List<Long> dialogIds) {
        bgExecutor.execute(() -> {
            File dbFile = resolveFilePathDb(ctx, account);
            List<String> existingPaths = new ArrayList<>();
            long totalBytes = 0L;

            if (dbFile != null && dbFile.exists()) {
                SQLiteDatabase db = null;
                Cursor c = null;
                try {
                    db = SQLiteDatabase.openDatabase(dbFile.getAbsolutePath(), null, SQLiteDatabase.OPEN_READONLY);
                    StringBuilder ph = new StringBuilder();
                    String[] args = new String[dialogIds.size()];
                    for (int i = 0; i < dialogIds.size(); i++) {
                        if (i > 0) ph.append(',');
                        ph.append('?');
                        args[i] = String.valueOf(dialogIds.get(i));
                    }
                    c = db.rawQuery(
                        "SELECT DISTINCT path FROM paths_by_dialog_id WHERE dialog_id IN (" + ph + ")",
                        args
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
                showClearCacheConfirmDialog(ctx, dbFile, dialogIds, existingPaths, bytes);
            });
        });
    }

    private static void showClearCacheConfirmDialog(
        Context ctx, File dbFile, List<Long> dialogIds, List<String> paths, long totalBytes
    ) {
        try {
            String sizeStr = formatBytesShort(totalBytes);
            String title = VortexGramLocales.t(ctx, "clear_chat_cache_confirm_title");
            String msg = VortexGramLocales.t(ctx, "clear_chat_cache_confirm_msg")
                .replace("%d", String.valueOf(paths.size()))
                .replace("%s", sizeStr);
            String okText = VortexGramLocales.t(ctx, "clear_chat_cache_btn");
            String cancelText = VortexGramLocales.t(ctx, "btn_cancel");

            int theme = VortexGramOneUi.isDark(ctx)
                ? android.R.style.Theme_DeviceDefault_Dialog_Alert
                : android.R.style.Theme_DeviceDefault_Light_Dialog_Alert;

            new AlertDialog.Builder(ctx, theme)
                .setTitle(title)
                .setMessage(msg)
                .setNegativeButton(cancelText, null)
                .setPositiveButton(okText, (d, w) -> executeClearChatCache(ctx, dbFile, dialogIds, paths))
                .show();
        } catch (Throwable t) {
            VortexGramLogManager.w(ctx, "[MediaTools] ClearChatCache dialog error: " + t.getMessage());
        }
    }

    private static void executeClearChatCache(Context ctx, File dbFile, List<Long> dialogIds, List<String> paths) {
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
                        for (long dialogId : dialogIds) {
                            db.execSQL(
                                "DELETE FROM paths WHERE path IN (SELECT path FROM paths_by_dialog_id WHERE dialog_id = ?)",
                                new Object[]{ dialogId }
                            );
                            db.execSQL(
                                "DELETE FROM paths_by_dialog_id WHERE dialog_id = ?",
                                new Object[]{ dialogId }
                            );
                        }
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
                "[MediaTools] ClearChatCache: chats=" + dialogIds.size() + " deleted=" + finalCount + " files (" + sizeStr + ")"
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

    private static int resolveDrawableId(Context ctx, String name, int fallbackId) {
        if (ctx != null && name != null) {
            try {
                int id = ctx.getResources().getIdentifier(name, "drawable", ctx.getPackageName());
                if (id != 0) return id;
                id = ctx.getResources().getIdentifier(name, "drawable", "org.telegram.messenger.web");
                if (id != 0) return id;
                id = ctx.getResources().getIdentifier(name, "drawable", "org.telegram.messenger");
                if (id != 0) return id;
            } catch (Throwable ignored) {}
        }
        return fallbackId;
    }

    // ==================== Stage 3.1: Pause Prefetch, Video HUD, Double-Tap Seek ====================

    private static synchronized void ensureStage3Reflection(ClassLoader cl) {
        if (stage3ReflectionInit || cl == null) return;
        try {
            if (pvWindowViewFieldName != null && !pvWindowViewFieldName.isEmpty()) {
                Class<?> pvCls = cl.loadClass("org.telegram.ui.PhotoViewer");
                fPvWindowView = pvCls.getDeclaredField(pvWindowViewFieldName);
                fPvWindowView.setAccessible(true);
            }
            if (vpClassName != null && !vpClassName.isEmpty()) {
                Class<?> vpCls = cl.loadClass(vpClassName);
                if (vpGetBufPosName != null && !vpGetBufPosName.isEmpty()) {
                    mVpGetBufPos = vpCls.getDeclaredMethod(vpGetBufPosName);
                    mVpGetBufPos.setAccessible(true);
                }
                if (vpGetCurPosName != null && !vpGetCurPosName.isEmpty()) {
                    mVpGetCurPos = vpCls.getDeclaredMethod(vpGetCurPosName);
                    mVpGetCurPos.setAccessible(true);
                }
                if (vpGetDurName != null && !vpGetDurName.isEmpty()) {
                    mVpGetDur = vpCls.getDeclaredMethod(vpGetDurName);
                    mVpGetDur.setAccessible(true);
                }
            }
            if (flClassName != null && !flClassName.isEmpty()) {
                Class<?> flCls = cl.loadClass(flClassName);
                if (flStartDlReqName != null && !flStartDlReqName.isEmpty()) {
                    mFlStartDlReq = flCls.getDeclaredMethod(flStartDlReqName, int.class);
                    mFlStartDlReq.setAccessible(true);
                }
                if (flPauseName != null && !flPauseName.isEmpty()) {
                    mFlPause = flCls.getDeclaredMethod(flPauseName);
                    mFlPause.setAccessible(true);
                }
                if (flPausedFieldName != null && !flPausedFieldName.isEmpty()) {
                    fFlPaused = flCls.getDeclaredField(flPausedFieldName);
                    fFlPaused.setAccessible(true);
                }
                if (flClearOpName != null && !flClearOpName.isEmpty()) {
                    for (Method m : flCls.getDeclaredMethods()) {
                        Class<?>[] pts = m.getParameterTypes();
                        if (m.getName().equals(flClearOpName) && pts.length == 3
                                && pts[1] == boolean.class && pts[2] == boolean.class) {
                            m.setAccessible(true);
                            mFlClearOp = m;
                            break;
                        }
                    }
                }
                if (flAccountFieldName != null && !flAccountFieldName.isEmpty()) {
                    fFlAccount = flCls.getDeclaredField(flAccountFieldName);
                    fFlAccount.setAccessible(true);
                }
                if (flFileNameFieldName != null && !flFileNameFieldName.isEmpty()) {
                    fFlFileName = flCls.getDeclaredField(flFileNameFieldName);
                    fFlFileName.setAccessible(true);
                }
            }
            if (fileLoaderClassName != null && !fileLoaderClassName.isEmpty()) {
                Class<?> loaderCls = cl.loadClass(fileLoaderClassName);
                if (fileLoaderGetInstName != null && !fileLoaderGetInstName.isEmpty()) {
                    mFileLoaderGetInst = loaderCls.getDeclaredMethod(fileLoaderGetInstName, int.class);
                    mFileLoaderGetInst.setAccessible(true);
                }
                if (fileLoaderCancelName != null && !fileLoaderCancelName.isEmpty()) {
                    for (Method m : loaderCls.getDeclaredMethods()) {
                        if (m.getName().equals(fileLoaderCancelName) && m.getParameterTypes().length == 6) {
                            m.setAccessible(true);
                            mFileLoaderCancel = m;
                            break;
                        }
                    }
                }
            }
            if (utilStageQueueFieldName != null && !utilStageQueueFieldName.isEmpty()
                    && dispatchQueuePostName != null && !dispatchQueuePostName.isEmpty()) {
                Class<?> utilCls = cl.loadClass("org.telegram.messenger.Utilities");
                fUtilStageQueue = utilCls.getDeclaredField(utilStageQueueFieldName);
                fUtilStageQueue.setAccessible(true);
                Object dq = fUtilStageQueue.get(null);
                if (dq != null) {
                    mDispatchQueuePost = dq.getClass().getDeclaredMethod(dispatchQueuePostName, Runnable.class);
                    mDispatchQueuePost.setAccessible(true);
                }
            }
            stage3ReflectionInit = true;
        } catch (Throwable t) {
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx != null) {
                VortexGramLogManager.w(ctx, "[MediaTools] Stage3 reflection error: " + t.getMessage());
            }
        }
    }

    public static void registerVideoLoadControl(Object videoPlayer, Object loadControl) {
        if (videoPlayer == null || loadControl == null) return;
        loadControlToPlayer.put(loadControl, new WeakReference<>(videoPlayer));
    }

    public static void onVideoPlayerPaused(Object videoPlayer) {
        if (videoPlayer == null) return;
        playerPausedMap.put(videoPlayer, Boolean.TRUE);
        updateBufAheadFromMainThread(videoPlayer);
        pauseActiveStreamOpsIfEnabled(videoPlayer);
    }

    public static void onVideoPlayerPlaying(Object videoPlayer) {
        if (videoPlayer == null) return;
        playerPausedMap.put(videoPlayer, Boolean.FALSE);
        resumePausedStreamOps(videoPlayer.getClass().getClassLoader());
    }

    public static void onVideoPlayerPlayWhenReady(Object videoPlayer, boolean playWhenReady) {
        if (videoPlayer == null) return;
        playerPausedMap.put(videoPlayer, !playWhenReady);
        if (playWhenReady) {
            resumePausedStreamOps(videoPlayer.getClass().getClassLoader());
        } else {
            updateBufAheadFromMainThread(videoPlayer);
            pauseActiveStreamOpsIfEnabled(videoPlayer);
        }
    }

    public static void onVideoPlayerSeek(Object videoPlayer) {
        if (videoPlayer == null) return;
        playerSeekGraceUntil.put(videoPlayer, SystemClock.uptimeMillis() + 2500L);
        resumePausedStreamOps(videoPlayer.getClass().getClassLoader());
    }

    public static void onVideoPlayerReleased(Object videoPlayer) {
        if (videoPlayer == null) return;
        playerPausedMap.remove(videoPlayer);
        playerSeekGraceUntil.remove(videoPlayer);
        WeakReference<Object> activeVpRef = activePhotoViewerPlayerRef;
        boolean isActivePv = activeVpRef != null && activeVpRef.get() == videoPlayer;
        if (isActivePv) {
            cancelActiveStreamOpsOnExit(videoPlayer.getClass().getClassLoader());
            activePhotoViewerPlayerRef = null;
            lastKnownBufAheadMs = -1L;
            stopVideoHud("player_released");
        }
        synchronized (pausedStreamOps) {
            pausedStreamOps.clear();
        }
    }

    private static void cancelActiveStreamOpsOnExit(ClassLoader cl) {
        Context ctx = VortexGramPrefs.getAppContext();
        if (ctx == null || !VortexGramPrefs.isPauseVideoPrefetch(ctx)) return;
        if (activeStreamOps.isEmpty()) return;
        final List<Object> ops = new ArrayList<>();
        synchronized (activeStreamOps) {
            ops.addAll(activeStreamOps);
        }
        if (ops.isEmpty()) return;
        ensureStage3Reflection(cl);
        int cancelled = 0;
        for (Object op : ops) {
            if (op == null) continue;
            try {
                if (mFlPause != null) {
                    mFlPause.invoke(op);
                }
                if (fFlAccount != null && fFlFileName != null && mFileLoaderGetInst != null && mFileLoaderCancel != null) {
                    int account = fFlAccount.getInt(op);
                    Object fname = fFlFileName.get(op);
                    if (fname instanceof String && !((String) fname).isEmpty()) {
                        Object fl = mFileLoaderGetInst.invoke(null, account);
                        if (fl != null) {
                            mFileLoaderCancel.invoke(fl, null, null, null, null, null, fname);
                            cancelled++;
                        }
                    }
                }
            } catch (Throwable ignored) {}
        }
        synchronized (activeStreamOps) {
            activeStreamOps.clear();
        }
        VortexGramLogManager.i(ctx, "[DownloadDiag] PausePrefetch: exit cancel " + cancelled + "/" + ops.size()
            + " stream op(s) (cancelMethod=" + (mFileLoaderCancel != null) + ")");
    }

    private static void updateBufAheadFromMainThread(Object vp) {
        if (vp == null || Looper.myLooper() != Looper.getMainLooper()) return;
        long posMs = invokeLongGetter(mVpGetCurPos, vp);
        long bufMs = invokeLongGetter(mVpGetBufPos, vp);
        if (posMs >= 0 && bufMs >= 0) {
            lastKnownBufAheadMs = Math.max(0L, bufMs - posMs);
        }
    }

    public static boolean shouldBlockPausedPrefetch(Object loadControl, long bufferedDurationUs) {
        if (loadControl == null) return false;
        Context ctx = VortexGramPrefs.getAppContext();
        if (ctx == null || !VortexGramPrefs.isPauseVideoPrefetch(ctx)) return false;
        WeakReference<Object> vpRef = loadControlToPlayer.get(loadControl);
        Object vp = vpRef != null ? vpRef.get() : null;
        if (vp == null) return false;
        if (!Boolean.TRUE.equals(playerPausedMap.get(vp))) return false;
        Long graceUntil = playerSeekGraceUntil.get(vp);
        if (graceUntil != null && SystemClock.uptimeMillis() < graceUntil) return false;
        return true;
    }

    public static void onStreamLoadOpActive(Object fileLoadOp) {
        if (fileLoadOp == null) return;
        activeStreamOps.add(fileLoadOp);
        Context ctx = VortexGramPrefs.getAppContext();
        if (ctx == null || !VortexGramPrefs.isPauseVideoPrefetch(ctx)) return;
        WeakReference<Object> vpRef = activePhotoViewerPlayerRef;
        Object vp = vpRef != null ? vpRef.get() : null;
        if (vp != null && Boolean.TRUE.equals(playerPausedMap.get(vp))) {
            Long graceUntil = playerSeekGraceUntil.get(vp);
            if (graceUntil == null || SystemClock.uptimeMillis() >= graceUntil) {
                pauseSingleStreamOp(fileLoadOp, vp.getClass().getClassLoader());
            }
        }
    }

    public static boolean shouldBlockStreamDownloadRequest(Object fileLoadOp) {
        if (fileLoadOp == null || !activeStreamOps.contains(fileLoadOp)) return false;
        Context ctx = VortexGramPrefs.getAppContext();
        if (ctx == null || !VortexGramPrefs.isPauseVideoPrefetch(ctx)) return false;
        WeakReference<Object> vpRef = activePhotoViewerPlayerRef;
        Object vp = vpRef != null ? vpRef.get() : null;
        if (vp == null || !Boolean.TRUE.equals(playerPausedMap.get(vp))) return false;
        Long graceUntil = playerSeekGraceUntil.get(vp);
        if (graceUntil != null && SystemClock.uptimeMillis() < graceUntil) return false;

        pausedStreamOps.add(fileLoadOp);
        long cachedAhead = lastKnownBufAheadMs;
        long now = SystemClock.uptimeMillis();
        if (now - lastPrefetchBlockLogMs > 5000L) {
            lastPrefetchBlockLogMs = now;
            VortexGramLogManager.i(ctx, "[DownloadDiag] PausePrefetch: blocked paused video stream request (bufAhead="
                + (cachedAhead >= 0 ? (cachedAhead / 1000L) + "s" : "cached") + ")");
        }
        return true;
    }

    private static boolean pauseSingleStreamOp(Object op, ClassLoader cl) {
        if (op == null) return false;
        ensureStage3Reflection(cl);
        pausedStreamOps.add(op);
        try {
            if (fFlPaused != null) {
                fFlPaused.setBoolean(op, true);
            }
            if (mFlClearOp != null && fUtilStageQueue != null && mDispatchQueuePost != null) {
                Object dq = fUtilStageQueue.get(null);
                if (dq != null) {
                    Runnable r = () -> {
                        try {
                            mFlClearOp.invoke(op, null, false, true);
                        } catch (Throwable ignored) {}
                    };
                    mDispatchQueuePost.invoke(dq, r);
                    return true;
                }
            }
            if (mFlPause != null) {
                mFlPause.invoke(op);
                return true;
            }
        } catch (Throwable ignored) {}
        return false;
    }

    private static void pauseActiveStreamOpsIfEnabled(Object vp) {
        Context ctx = VortexGramPrefs.getAppContext();
        if (ctx == null || !VortexGramPrefs.isPauseVideoPrefetch(ctx)) return;
        WeakReference<Object> activeVpRef = activePhotoViewerPlayerRef;
        if (activeVpRef == null || activeVpRef.get() != vp) return;
        if (activeStreamOps.isEmpty()) return;
        final List<Object> ops = new ArrayList<>();
        synchronized (activeStreamOps) {
            ops.addAll(activeStreamOps);
        }
        int pausedNow = 0;
        ClassLoader cl = vp.getClass().getClassLoader();
        for (Object op : ops) {
            if (pauseSingleStreamOp(op, cl)) {
                pausedNow++;
            }
        }
        if (pausedNow > 0) {
            long cachedAhead = lastKnownBufAheadMs;
            VortexGramLogManager.i(ctx, "[DownloadDiag] PausePrefetch: paused " + pausedNow
                + " stream op(s) immediately (clearOp=" + (mFlClearOp != null)
                + ", bufAhead=" + (cachedAhead >= 0 ? (cachedAhead / 1000L) + "s" : "?") + ")");
        }
    }

    private static void resumePausedStreamOps(ClassLoader cl) {
        if (pausedStreamOps.isEmpty()) return;
        WeakReference<Object> activeVpRef = activePhotoViewerPlayerRef;
        if (activeVpRef == null || activeVpRef.get() == null) {
            synchronized (pausedStreamOps) {
                pausedStreamOps.clear();
            }
            return;
        }
        final List<Object> toResume = new ArrayList<>();
        synchronized (pausedStreamOps) {
            toResume.addAll(pausedStreamOps);
            pausedStreamOps.clear();
        }
        if (toResume.isEmpty()) return;
        ensureStage3Reflection(cl);
        if (mFlStartDlReq == null || fUtilStageQueue == null || mDispatchQueuePost == null) return;
        try {
            Object dq = fUtilStageQueue.get(null);
            if (dq == null) return;
            Runnable r = () -> {
                WeakReference<Object> curVpRef = activePhotoViewerPlayerRef;
                if (curVpRef == null || curVpRef.get() == null) return;
                for (Object op : toResume) {
                    try {
                        if (op != null && activeStreamOps.contains(op)) {
                            if (fFlPaused != null) {
                                fFlPaused.setBoolean(op, false);
                            }
                            mFlStartDlReq.invoke(op, -1);
                        }
                    } catch (Throwable ignored) {}
                }
            };
            mDispatchQueuePost.invoke(dq, r);
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx != null) {
                VortexGramLogManager.i(ctx, "[DownloadDiag] PausePrefetch: resumed " + toResume.size() + " stream op(s)");
            }
        } catch (Throwable t) {
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx != null) {
                VortexGramLogManager.w(ctx, "[DownloadDiag] PausePrefetch resume error: " + t.getMessage());
            }
        }
    }

    public static long getDoubleTapSeekMs() {
        Context ctx = VortexGramPrefs.getAppContext();
        int sec = ctx != null ? VortexGramPrefs.getDoubleTapSeekSec(ctx) : 10;
        return sec * 1000L;
    }

    public static long getDoubleTapSeekNegThresholdMs() {
        long ms = getDoubleTapSeekMs();
        return -(ms - 1000L);
    }

    public static long getDoubleTapSeekMinTailMs() {
        long ms = getDoubleTapSeekMs();
        return Math.min(10000L, ms);
    }

    private static void startOrRefreshVideoHud(Context ctx, Object photoViewer, Object videoPlayer) {
        if (ctx == null || photoViewer == null || videoPlayer == null || !VortexGramPrefs.isVideoPlayerHud(ctx)) {
            stopVideoHud("disabled_or_null");
            return;
        }
        mainHandler.post(() -> {
            try {
                if (!VortexGramPrefs.isVideoPlayerHud(ctx)) {
                    stopVideoHud("pref_off");
                    return;
                }
                if (fPvWindowView == null) {
                    VortexGramLogManager.w(ctx, "[MediaTools] VideoHUD: fPvWindowView is null");
                    return;
                }
                Object winObj = fPvWindowView.get(photoViewer);
                if (!(winObj instanceof FrameLayout)) {
                    VortexGramLogManager.w(ctx, "[MediaTools] VideoHUD: windowView is not FrameLayout ("
                        + (winObj != null ? winObj.getClass().getName() : "null") + ")");
                    return;
                }
                FrameLayout windowView = (FrameLayout) winObj;
                // PhotoViewer$WindowView overrides onLayout without super.onLayout(), so attach to its FrameLayout child (containerView).
                FrameLayout hostView = windowView;
                for (int i = 0; i < windowView.getChildCount(); i++) {
                    View child = windowView.getChildAt(i);
                    if (child instanceof FrameLayout && ((FrameLayout) child).getChildCount() > 0) {
                        hostView = (FrameLayout) child;
                        break;
                    }
                }

                TextView tv = hudViewRef != null ? hudViewRef.get() : null;
                if (tv == null || tv.getParent() != hostView) {
                    if (tv != null && tv.getParent() instanceof ViewGroup) {
                        ((ViewGroup) tv.getParent()).removeView(tv);
                    }
                    tv = createVideoHudView(hostView.getContext());
                    FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        Gravity.TOP | Gravity.END
                    );
                    float density = hostView.getResources().getDisplayMetrics().density;
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                        tv.setElevation(24f * density);
                        tv.setTranslationZ(24f * density);
                    }
                    hostView.addView(tv, lp);
                    tv.bringToFront();
                    hudViewRef = new WeakReference<>(tv);
                }
                hudLastLayoutMode = -1;
                updateHudLayoutForOrientation(tv, hostView);
                hudLastIconType = -1;
                applyHudIcon(tv, HudIconDrawable.TYPE_DOWNLOAD);
                tv.setText("...");
                tv.setVisibility(View.VISIBLE);
                tv.bringToFront();
                hudLastRxBytes = TrafficStats.getUidRxBytes(Process.myUid());
                hudLastSampleMs = SystemClock.uptimeMillis();
                hudStartUptimeMs = hudLastSampleMs;
                hudLoggedFirstTick = false;
                hudSmoothedBps = 0.0;
                VortexGramLogManager.i(ctx, "[MediaTools] VideoHUD: attached to " + hostView.getClass().getSimpleName()
                    + " (attached=" + hostView.isAttachedToWindow() + ")");

                if (hudTickRunnable != null) {
                    mainHandler.removeCallbacks(hudTickRunnable);
                }
                hudTickRunnable = new Runnable() {
                    @Override
                    public void run() {
                        tickVideoHud(ctx);
                    }
                };
                mainHandler.postDelayed(hudTickRunnable, 250L);
            } catch (Throwable t) {
                VortexGramLogManager.w(ctx, "[MediaTools] VideoHUD attach error: " + t.getMessage());
            }
        });
    }

    private static void tickVideoHud(Context ctx) {
        if (ctx == null || !VortexGramPrefs.isVideoPlayerHud(ctx)) {
            stopVideoHud("pref_off");
            return;
        }
        Object pv = activePhotoViewerRef != null ? activePhotoViewerRef.get() : null;
        TextView tv = hudViewRef != null ? hudViewRef.get() : null;
        if (pv == null || tv == null) {
            stopVideoHud("null_ref");
            return;
        }
        long nowMs = SystemClock.uptimeMillis();
        boolean inStartupGrace = (nowMs - hudStartUptimeMs) < 2500L;
        if (!tv.isAttachedToWindow()) {
            if (inStartupGrace && hudTickRunnable != null) {
                mainHandler.postDelayed(hudTickRunnable, 300L);
                return;
            }
            stopVideoHud("detached");
            return;
        }
        try {
            if (mPvIsVisible != null) {
                Object vis = mPvIsVisible.invoke(pv);
                if (!(vis instanceof Boolean) || !((Boolean) vis)) {
                    if (inStartupGrace && hudTickRunnable != null) {
                        mainHandler.postDelayed(hudTickRunnable, 300L);
                        return;
                    }
                    stopVideoHud("pv_hidden");
                    return;
                }
            }
            Object vp = fPvVideoPlayer != null ? fPvVideoPlayer.get(pv) : null;
            if (vp == null) {
                if (inStartupGrace && hudTickRunnable != null) {
                    mainHandler.postDelayed(hudTickRunnable, 300L);
                    return;
                }
                stopVideoHud("vp_null");
                return;
            }
            activePhotoViewerPlayerRef = new WeakReference<>(vp);

            long curRx = TrafficStats.getUidRxBytes(Process.myUid());
            if (curRx >= 0 && hudLastRxBytes >= 0 && nowMs > hudLastSampleMs) {
                long deltaBytes = Math.max(0L, curRx - hudLastRxBytes);
                double instantBps = (deltaBytes * 1000.0) / (nowMs - hudLastSampleMs);
                if (instantBps < 1024.0) {
                    hudSmoothedBps = hudSmoothedBps * 0.25;
                    if (hudSmoothedBps < 1024.0) hudSmoothedBps = 0.0;
                } else {
                    hudSmoothedBps = hudSmoothedBps <= 0.0 ? instantBps : (hudSmoothedBps * 0.4 + instantBps * 0.6);
                }
            }
            hudLastRxBytes = curRx;
            hudLastSampleMs = nowMs;

            long posMs = invokeLongGetter(mVpGetCurPos, vp);
            long bufMs = invokeLongGetter(mVpGetBufPos, vp);
            long durMs = invokeLongGetter(mVpGetDur, vp);
            if (posMs >= 0 && bufMs >= 0) {
                lastKnownBufAheadMs = Math.max(0L, bufMs - posMs);
            }
            boolean playing = false;
            if (mVpIsPlaying != null) {
                Object r = mVpIsPlaying.invoke(vp);
                playing = (r instanceof Boolean) && ((Boolean) r);
            }

            String text;
            int iconType;
            if (durMs > 0 && bufMs >= durMs - 1000L) {
                iconType = HudIconDrawable.TYPE_DONE;
                text = "100%";
            } else {
                long aheadSec = (posMs >= 0 && bufMs >= 0) ? Math.max(0L, (bufMs - posMs) / 1000L) : 0L;
                String speedStr = formatHudSpeed(hudSmoothedBps);
                iconType = playing ? HudIconDrawable.TYPE_DOWNLOAD : HudIconDrawable.TYPE_PAUSE;
                text = speedStr + " · +" + aheadSec + "s";
            }
            if (tv.getParent() instanceof View) {
                updateHudLayoutForOrientation(tv, (View) tv.getParent());
            }
            applyHudIcon(tv, iconType);
            tv.setText(text);
            tv.setVisibility(View.VISIBLE);
            if (!hudLoggedFirstTick) {
                hudLoggedFirstTick = true;
                tv.bringToFront();
                VortexGramLogManager.i(ctx, "[MediaTools] VideoHUD: live (" + text + ", size=" + tv.getWidth() + "x" + tv.getHeight() + ")");
            }
            if (hudTickRunnable != null) {
                mainHandler.postDelayed(hudTickRunnable, 500L);
            }
        } catch (Throwable t) {
            VortexGramLogManager.w(ctx, "[MediaTools] VideoHUD tick error: " + t.getMessage());
            stopVideoHud("tick_err");
        }
    }

    private static void stopVideoHud(String reason) {
        mainHandler.post(() -> {
            if (hudTickRunnable != null) {
                mainHandler.removeCallbacks(hudTickRunnable);
                hudTickRunnable = null;
            }
            TextView tv = hudViewRef != null ? hudViewRef.get() : null;
            if (tv != null) {
                tv.setVisibility(View.GONE);
                if (tv.getParent() instanceof ViewGroup) {
                    ((ViewGroup) tv.getParent()).removeView(tv);
                }
                Context ctx = VortexGramPrefs.getAppContext();
                if (ctx != null) {
                    VortexGramLogManager.i(ctx, "[MediaTools] VideoHUD: stopped (" + reason + ")");
                }
            }
            hudViewRef = null;
            hudLastLayoutMode = -1;
            hudLastRxBytes = -1L;
            hudSmoothedBps = 0.0;
        });
    }

    private static TextView createVideoHudView(Context ctx) {
        TextView tv = new TextView(ctx);
        float d = ctx.getResources().getDisplayMetrics().density;
        tv.setTextColor(Color.WHITE);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tv.setGravity(Gravity.CENTER_VERTICAL);
        tv.setCompoundDrawablePadding(Math.round(5f * d));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            tv.setFontFeatureSettings("tnum");
        }
        int padH = Math.round(10f * d);
        int padV = Math.round(4.5f * d);
        tv.setPadding(padH, padV, padH, padV);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xA6000000);
        bg.setCornerRadius(12f * d);
        tv.setBackground(bg);
        tv.setClickable(false);
        tv.setFocusable(false);
        tv.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return tv;
    }

    private static void updateHudLayoutForOrientation(TextView tv, View hostView) {
        if (tv == null || hostView == null) return;
        int w = hostView.getWidth();
        int h = hostView.getHeight();
        boolean isLandscape;
        if (w > 0 && h > 0) {
            isLandscape = w > h;
        } else {
            isLandscape = hostView.getResources().getConfiguration().orientation
                == android.content.res.Configuration.ORIENTATION_LANDSCAPE;
        }
        int mode = isLandscape ? 1 : 0;
        if (hudLastLayoutMode == mode) return;
        ViewGroup.LayoutParams rawLp = tv.getLayoutParams();
        if (!(rawLp instanceof FrameLayout.LayoutParams)) return;
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) rawLp;
        float density = hostView.getResources().getDisplayMetrics().density;
        if (isLandscape) {
            // Top bar in landscape: sit on the top row in the open gap between "X of Y" and Share/Settings/More
            lp.gravity = Gravity.TOP | Gravity.END;
            lp.topMargin = Math.round(10f * density);
            lp.rightMargin = Math.round(156f * density);
        } else {
            // Portrait: sit cleanly in the top-right letterbox right below the action bar
            int statusBarH = getStatusBarHeightPx(hostView.getContext());
            lp.gravity = Gravity.TOP | Gravity.END;
            lp.topMargin = statusBarH + Math.round(56f * density);
            lp.rightMargin = Math.round(12f * density);
        }
        hudLastLayoutMode = mode;
        tv.setLayoutParams(lp);
    }

    private static void applyHudIcon(TextView tv, int iconType) {
        if (tv == null || hudLastIconType == iconType) return;
        hudLastIconType = iconType;
        float d = tv.getResources().getDisplayMetrics().density;
        tv.setCompoundDrawablesWithIntrinsicBounds(new HudIconDrawable(iconType, d), null, null, null);
    }

    private static final class HudIconDrawable extends Drawable {
        static final int TYPE_DOWNLOAD = 0;
        static final int TYPE_PAUSE = 1;
        static final int TYPE_DONE = 2;

        private final int type;
        private final float density;
        private final int sizePx;
        private final Paint paint;
        private final Path path;

        HudIconDrawable(int type, float density) {
            this.type = type;
            this.density = density;
            this.sizePx = Math.round(13f * density);
            this.paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            this.paint.setStyle(Paint.Style.STROKE);
            this.paint.setStrokeWidth(1.9f * density);
            this.paint.setStrokeCap(Paint.Cap.ROUND);
            this.paint.setStrokeJoin(Paint.Join.ROUND);
            this.paint.setColor(type == TYPE_PAUSE ? 0xFFFFD54F : 0xFF66E080);
            this.path = new Path();
        }

        @Override
        public int getIntrinsicWidth() {
            return sizePx;
        }

        @Override
        public int getIntrinsicHeight() {
            return sizePx;
        }

        @Override
        public void draw(Canvas canvas) {
            float w = sizePx;
            float h = sizePx;
            path.reset();
            if (type == TYPE_DOWNLOAD) {
                float cx = w * 0.5f;
                path.moveTo(cx, h * 0.14f);
                path.lineTo(cx, h * 0.78f);
                path.moveTo(w * 0.22f, h * 0.52f);
                path.lineTo(cx, h * 0.82f);
                path.lineTo(w * 0.78f, h * 0.52f);
                canvas.drawPath(path, paint);
            } else if (type == TYPE_PAUSE) {
                float x1 = w * 0.32f;
                float x2 = w * 0.68f;
                path.moveTo(x1, h * 0.18f);
                path.lineTo(x1, h * 0.82f);
                path.moveTo(x2, h * 0.18f);
                path.lineTo(x2, h * 0.82f);
                canvas.drawPath(path, paint);
            } else {
                path.moveTo(w * 0.16f, h * 0.54f);
                path.lineTo(w * 0.42f, h * 0.80f);
                path.lineTo(w * 0.86f, h * 0.24f);
                canvas.drawPath(path, paint);
            }
        }

        @Override
        public void setAlpha(int alpha) {
            paint.setAlpha(alpha);
        }

        @Override
        public void setColorFilter(ColorFilter colorFilter) {
            paint.setColorFilter(colorFilter);
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    private static int getStatusBarHeightPx(Context ctx) {
        try {
            int resId = ctx.getResources().getIdentifier("status_bar_height", "dimen", "android");
            if (resId > 0) return ctx.getResources().getDimensionPixelSize(resId);
        } catch (Throwable ignored) {}
        return Math.round(28f * ctx.getResources().getDisplayMetrics().density);
    }

    private static long invokeLongGetter(Method m, Object target) {
        if (m == null || target == null) return -1L;
        try {
            Object v = m.invoke(target);
            if (v instanceof Long) return (Long) v;
        } catch (Throwable ignored) {}
        return -1L;
    }

    private static String formatHudSpeed(double bps) {
        if (bps < 1024.0) return "0 KB/s";
        double kb = bps / 1024.0;
        if (kb < 1024.0) return String.format(Locale.US, "%.0f KB/s", kb);
        return String.format(Locale.US, "%.1f MB/s", kb / 1024.0);
    }

    public static boolean shouldDisableProximitySensor() {
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            boolean enabled = ctx != null && VortexGramPrefs.isDisableProximitySensor(ctx);
            if (enabled) {
                long now = SystemClock.elapsedRealtime();
                if (now - lastProxBlockLogMs >= 30000L) {
                    lastProxBlockLogMs = now;
                    VortexGramLogManager.i(ctx, "[MediaTools] ProximitySensor: blocked raise-to-ear");
                }
            }
            return enabled;
        } catch (Throwable ignored) {
            return false;
        }
    }

    // =========================================================================
    // Stage 5.2b Part 2: Auto-preserve Caption on Photo Reorder & Play GIF as Video
    // =========================================================================

    private static volatile String reorderSelectedPhotosField = "";
    private static volatile String reorderSelectedOrderField = "";
    private static volatile String reorderCaptionField = "";
    private static volatile String reorderEntitiesField = "";

    private static Object pendingReorderOldFirstKey = null;
    private static Object pendingReorderOldEntry = null;
    private static CharSequence pendingReorderCaption = null;
    private static Object pendingReorderEntities = null;

    public static void registerPhotoReorderMeta(String meta) {
        if (meta == null || meta.isEmpty()) return;
        try {
            String[] p = meta.split("\\|", -1);
            if (p.length >= 2) {
                reorderSelectedPhotosField = p[0];
                reorderSelectedOrderField = p[1];
            }
            if (p.length >= 4) {
                reorderCaptionField = p[2];
                reorderEntitiesField = p[3];
            }
        } catch (Throwable ignored) {}
    }

    private static Field findFieldInClassHierarchy(Class<?> cls, String name) {
        Class<?> c = cls;
        while (c != null && c != Object.class) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                return f;
            } catch (NoSuchFieldException ignored) {
                c = c.getSuperclass();
            }
        }
        return null;
    }

    private static Field resolveCaptionField(Object entry) {
        if (entry == null) return null;
        if (!reorderCaptionField.isEmpty()) {
            Field f = findFieldInClassHierarchy(entry.getClass(), reorderCaptionField);
            if (f != null && CharSequence.class.isAssignableFrom(f.getType())) return f;
        }
        Class<?> c = entry.getClass();
        while (c != null && c != Object.class) {
            for (Field f : c.getDeclaredFields()) {
                if (f.getType() == CharSequence.class) {
                    f.setAccessible(true);
                    return f;
                }
            }
            c = c.getSuperclass();
        }
        return null;
    }

    private static Field resolveEntitiesField(Object entry) {
        if (entry == null) return null;
        if (!reorderEntitiesField.isEmpty()) {
            Field f = findFieldInClassHierarchy(entry.getClass(), reorderEntitiesField);
            if (f != null) return f;
        }
        return null;
    }

    @SuppressWarnings("rawtypes")
    public static void onBeforeApplyPhotoReorder(Object photoLayout) {
        pendingReorderOldFirstKey = null;
        pendingReorderOldEntry = null;
        pendingReorderCaption = null;
        pendingReorderEntities = null;
        if (photoLayout == null || reorderSelectedPhotosField.isEmpty() || reorderSelectedOrderField.isEmpty()) return;
        try {
            Class<?> plCls = photoLayout.getClass();
            Field mapF = findFieldInClassHierarchy(plCls, reorderSelectedPhotosField);
            Field ordF = findFieldInClassHierarchy(plCls, reorderSelectedOrderField);
            if (mapF == null || ordF == null) return;
            Object mapObj = mapF.get(null);
            Object ordObj = ordF.get(null);
            if (!(mapObj instanceof java.util.Map) || !(ordObj instanceof java.util.List)) return;
            java.util.List ord = (java.util.List) ordObj;
            if (ord.size() < 2) return;
            Object firstKey = ord.get(0);
            Object firstEntry = ((java.util.Map) mapObj).get(firstKey);
            if (firstEntry == null) return;
            Field capF = resolveCaptionField(firstEntry);
            if (capF == null) return;
            Object capObj = capF.get(firstEntry);
            if (capObj instanceof CharSequence && ((CharSequence) capObj).length() > 0) {
                pendingReorderOldFirstKey = firstKey;
                pendingReorderOldEntry = firstEntry;
                pendingReorderCaption = (CharSequence) capObj;
                Field entF = resolveEntitiesField(firstEntry);
                pendingReorderEntities = (entF != null) ? entF.get(firstEntry) : null;
            }
        } catch (Throwable ignored) {}
    }

    @SuppressWarnings("rawtypes")
    public static void onAfterApplyPhotoReorder(Object photoLayout) {
        Object oldKey = pendingReorderOldFirstKey;
        Object oldEntry = pendingReorderOldEntry;
        CharSequence oldCap = pendingReorderCaption;
        Object oldEnt = pendingReorderEntities;
        pendingReorderOldFirstKey = null;
        pendingReorderOldEntry = null;
        pendingReorderCaption = null;
        pendingReorderEntities = null;
        if (oldKey == null || oldEntry == null || oldCap == null || oldCap.length() == 0 || photoLayout == null) return;
        try {
            Class<?> plCls = photoLayout.getClass();
            Field mapF = findFieldInClassHierarchy(plCls, reorderSelectedPhotosField);
            Field ordF = findFieldInClassHierarchy(plCls, reorderSelectedOrderField);
            if (mapF == null || ordF == null) return;
            Object mapObj = mapF.get(null);
            Object ordObj = ordF.get(null);
            if (!(mapObj instanceof java.util.Map) || !(ordObj instanceof java.util.List)) return;
            java.util.List ord = (java.util.List) ordObj;
            if (ord.isEmpty()) return;
            Object newFirstKey = ord.get(0);
            if (oldKey.equals(newFirstKey)) return;
            Object newFirstEntry = ((java.util.Map) mapObj).get(newFirstKey);
            if (newFirstEntry == null || newFirstEntry == oldEntry) return;
            Field capF = resolveCaptionField(newFirstEntry);
            if (capF == null) return;
            Object existingCap = capF.get(newFirstEntry);
            if (existingCap instanceof CharSequence && ((CharSequence) existingCap).length() > 0) return;

            capF.set(newFirstEntry, oldCap);
            capF.set(oldEntry, null);
            Field entF = resolveEntitiesField(newFirstEntry);
            if (entF != null && oldEnt != null) {
                entF.set(newFirstEntry, oldEnt);
                entF.set(oldEntry, null);
            }
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx != null) {
                VortexGramLogManager.d(ctx, "[MediaTools] Preserved album caption across photo reorder");
            }
        } catch (Throwable ignored) {}
    }

    private static void ensureGifVideoResolved() {
        if (gifVideoReflectionInit) return;
        synchronized (VortexGramMediaTools.class) {
            if (gifVideoReflectionInit) return;
            try {
                if (!gifMsgObjClassName.isEmpty()) {
                    ClassLoader loader = VortexGramMediaTools.class.getClassLoader();
                    Class<?> msgCls = Class.forName(gifMsgObjClassName, false, loader);
                    Class<?> tlMsgCls = Class.forName("org.telegram.tgnet.TLRPC$Message", false, loader);
                    Class<?> tlDocCls = Class.forName("org.telegram.tgnet.TLRPC$Document", false, loader);
                    Class<?> tlMediaCls = Class.forName("org.telegram.tgnet.TLRPC$MessageMedia", false, loader);

                    if (!gifIsVideoObjName.isEmpty()) {
                        Method m = msgCls.getDeclaredMethod(gifIsVideoObjName);
                        m.setAccessible(true);
                        sMsgIsVideoObjMethod = m;
                    }
                    if (!gifIsVideoMsgName.isEmpty()) {
                        Method m = msgCls.getDeclaredMethod(gifIsVideoMsgName, tlMsgCls);
                        m.setAccessible(true);
                        sMsgIsVideoMsgMethod = m;
                    }
                    if (!gifIsVideoDocName.isEmpty()) {
                        Method m = msgCls.getDeclaredMethod(gifIsVideoDocName, tlDocCls);
                        m.setAccessible(true);
                        sMsgIsVideoDocMethod = m;
                    }
                    if (!gifIsNewGifObjName.isEmpty()) {
                        Method m = msgCls.getDeclaredMethod(gifIsNewGifObjName);
                        m.setAccessible(true);
                        sMsgIsNewGifObjMethod = m;
                    }
                    if (!gifIsNewGifDocName.isEmpty()) {
                        Method m = msgCls.getDeclaredMethod(gifIsNewGifDocName, tlDocCls);
                        m.setAccessible(true);
                        sMsgIsNewGifDocMethod = m;
                    }
                    if (!gifGetMediaName.isEmpty()) {
                        Method m = msgCls.getDeclaredMethod(gifGetMediaName, tlMsgCls);
                        m.setAccessible(true);
                        sMsgGetMediaMethod = m;
                    }
                    sMediaDocField = tlMediaCls.getField("document");
                    sMediaWebpageField = tlMediaCls.getField("webpage");
                    sWebpageDocField = sMediaWebpageField.getType().getField("document");
                }
            } catch (Throwable t) {
                logPlayGifError("init", t);
            } finally {
                gifVideoReflectionInit = true;
            }
        }
    }

    private static void logPlayGifPromoted(Context ctx, String site) {
        long now = System.currentTimeMillis();
        if (now - sLastPlayGifLogMs > 2000L) {
            sLastPlayGifLogMs = now;
            VortexGramLogManager.d(ctx, "[MediaTools] PlayGifAsVideo: promoted MP4 GIF to VideoPlayer (" + site + ")");
        }
    }

    private static void logPlayGifError(String site, Throwable t) {
        long now = System.currentTimeMillis();
        if (now - sLastPlayGifErrMs > 5000L) {
            sLastPlayGifErrMs = now;
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx != null) {
                VortexGramLogManager.e(ctx, "[MediaTools] PlayGifAsVideo error (" + site + ")", t);
            }
        }
    }

    public static boolean isVideoOrGifObj(Object msgObj) {
        if (msgObj == null) return false;
        ensureGifVideoResolved();
        Method mVid = sMsgIsVideoObjMethod;
        if (mVid == null) return false;
        try {
            if (Boolean.TRUE.equals(mVid.invoke(msgObj))) return true;
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx == null || !VortexGramPrefs.isPlayGifAsVideoEnabled(ctx)) return false;
            Method mGif = sMsgIsNewGifObjMethod;
            if (mGif != null && Boolean.TRUE.equals(mGif.invoke(msgObj))) {
                logPlayGifPromoted(ctx, "obj");
                return true;
            }
            return false;
        } catch (Throwable t) {
            logPlayGifError("obj", t);
            return false;
        }
    }

    public static boolean isVideoOrGifMsg(Object tlMessage) {
        if (tlMessage == null) return false;
        ensureGifVideoResolved();
        Method mVid = sMsgIsVideoMsgMethod;
        if (mVid == null) return false;
        try {
            if (Boolean.TRUE.equals(mVid.invoke(null, tlMessage))) return true;
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx == null || !VortexGramPrefs.isPlayGifAsVideoEnabled(ctx)) return false;
            Method mMedia = sMsgGetMediaMethod;
            Method mGifDoc = sMsgIsNewGifDocMethod;
            if (mMedia == null || mGifDoc == null) return false;
            Object media = mMedia.invoke(null, tlMessage);
            if (media == null) return false;
            Object doc = sMediaDocField != null ? sMediaDocField.get(media) : null;
            if (doc == null && sMediaWebpageField != null && sWebpageDocField != null) {
                Object wp = sMediaWebpageField.get(media);
                if (wp != null) doc = sWebpageDocField.get(wp);
            }
            if (doc != null && Boolean.TRUE.equals(mGifDoc.invoke(null, doc))) {
                logPlayGifPromoted(ctx, "msg");
                return true;
            }
            return false;
        } catch (Throwable t) {
            logPlayGifError("msg", t);
            return false;
        }
    }

    public static boolean isVideoOrGifDoc(Object tlDocument) {
        if (tlDocument == null) return false;
        ensureGifVideoResolved();
        Method mVid = sMsgIsVideoDocMethod;
        if (mVid == null) return false;
        try {
            if (Boolean.TRUE.equals(mVid.invoke(null, tlDocument))) return true;
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx == null || !VortexGramPrefs.isPlayGifAsVideoEnabled(ctx)) return false;
            Method mGifDoc = sMsgIsNewGifDocMethod;
            if (mGifDoc != null && Boolean.TRUE.equals(mGifDoc.invoke(null, tlDocument))) {
                logPlayGifPromoted(ctx, "doc");
                return true;
            }
            return false;
        } catch (Throwable t) {
            logPlayGifError("doc", t);
            return false;
        }
    }


    public static void registerRoundVideoBridge(String packed) {
        if (packed == null || packed.isEmpty()) return;
        String[] p = packed.split("\\|", -1);
        if (p.length >= 1 && !p[0].isEmpty()) roundVideoBridgeStatus = p[0];
        if (p.length >= 2) rvG3gClass = p[1];
        if (p.length >= 3) rvNoiseField = p[2];
        if (p.length >= 4) rvOutResField = p[3];
        if (p.length >= 5) rvCamResField = p[4];
        if (p.length >= 6) rvFpsField = p[5];
        if (p.length >= 7) rvBitrateField = p[6];
        if (p.length >= 8) rvY04SetMethod = p[7];
        if (p.length >= 9) rvOq5FlagField = p[8];
        if (p.length >= 10) rvOq5ValField = p[9];
        if (p.length >= 11) rvSharedConfigClass = p[10];
        if (p.length >= 12) rvInappCameraField = p[11];
        if (p.length >= 13) rvForceForumTabsField = p[12];
        ensureInappCameraRestored(VortexGramPrefs.getAppContext());
        syncForumTabsPrefMigration(VortexGramPrefs.getAppContext());
    }

    public static boolean filterRoundVideo60FpsDisable(boolean disabled) {
        if (!disabled) return false;
        Context ctx = VortexGramPrefs.getAppContext();
        if (ctx != null && VortexGramPrefs.isRoundVideoNative60Fps(ctx)) {
            VortexGramLogManager.i(ctx, "[RoundVideo] cap_bypass: stock_disabled=true -> per_camera_60fps");
            return false;
        }
        return true;
    }

    public static long getRoundVideoNsPerSec() {
        Context ctx = VortexGramPrefs.getAppContext();
        if (ctx != null && VortexGramPrefs.isRoundVideoNative60Fps(ctx)) {
            return 1_030_000_000L;
        }
        return 1_000_000_000L;
    }

    public static void onRoundVideoLog(String msg) {
        if (msg == null || msg.isEmpty()) return;
        if (msg.contains("60 fps") || msg.contains("fps selection") || msg.contains("capture FPS")
                || msg.contains("frame-rate") || msg.contains("fps rejected")) {
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx != null) {
                VortexGramLogManager.i(ctx, "[RoundVideo] " + msg);
            }
        }
    }

    private static android.content.SharedPreferences mainConfig(Context ctx) {
        if (ctx == null) return null;
        return ctx.getApplicationContext().getSharedPreferences("mainconfig", Context.MODE_PRIVATE);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void syncEnumPref(Context ctx, String prefKey, String g3gFieldName, String enumName) {
        android.content.SharedPreferences sp = mainConfig(ctx);
        if (sp != null) {
            sp.edit().putString(prefKey, enumName).apply();
        }
        if (rvG3gClass.isEmpty() || g3gFieldName == null || g3gFieldName.isEmpty() || rvY04SetMethod.isEmpty()) {
            return;
        }
        try {
            Class<?> g3gCls = Class.forName(rvG3gClass);
            Field f = g3gCls.getDeclaredField(g3gFieldName);
            f.setAccessible(true);
            Object holder = f.get(null);
            if (holder == null) return;
            Class<? extends Enum> enumCls = null;
            for (Field hf : holder.getClass().getDeclaredFields()) {
                if (Enum.class.isAssignableFrom(hf.getType())) {
                    hf.setAccessible(true);
                    Object val = hf.get(holder);
                    if (val instanceof Enum) {
                        enumCls = ((Enum<?>) val).getDeclaringClass();
                        break;
                    }
                }
            }
            if (enumCls != null) {
                Enum<?> target = Enum.valueOf(enumCls, enumName);
                Method setter = holder.getClass().getDeclaredMethod(rvY04SetMethod, Enum.class);
                setter.setAccessible(true);
                setter.invoke(holder, target);
            }
        } catch (Throwable t) {
            VortexGramLogManager.w(ctx, "[RoundVideo] syncEnumPref failed key=" + prefKey + " err=" + t);
        }
    }

    public static String getRoundVideoFps(Context ctx) {
        android.content.SharedPreferences sp = mainConfig(ctx);
        return sp != null ? sp.getString("round_video_frame_rate", "FPS_30") : "FPS_30";
    }

    public static void setRoundVideoFps(Context ctx, String enumName) {
        syncEnumPref(ctx, "round_video_frame_rate", rvFpsField, enumName);
    }

    public static String getRoundVideoOutputRes(Context ctx) {
        android.content.SharedPreferences sp = mainConfig(ctx);
        return sp != null ? sp.getString("round_video_output_resolution", "P480") : "P480";
    }

    public static void setRoundVideoOutputRes(Context ctx, String enumName) {
        syncEnumPref(ctx, "round_video_output_resolution", rvOutResField, enumName);
    }

    public static String getRoundVideoCameraRes(Context ctx) {
        android.content.SharedPreferences sp = mainConfig(ctx);
        return sp != null ? sp.getString("round_video_camera_resolution", "HIGH") : "HIGH";
    }

    public static void setRoundVideoCameraRes(Context ctx, String enumName) {
        syncEnumPref(ctx, "round_video_camera_resolution", rvCamResField, enumName);
    }

    public static int getRoundVideoBitrate(Context ctx) {
        android.content.SharedPreferences sp = mainConfig(ctx);
        return sp != null ? sp.getInt("round_video_video_bitrate", 1_200_000) : 1_200_000;
    }

    public static void setRoundVideoBitrate(Context ctx, int bps) {
        android.content.SharedPreferences sp = mainConfig(ctx);
        if (sp != null) {
            sp.edit().putInt("round_video_video_bitrate", bps).apply();
        }
        if (rvG3gClass.isEmpty() || rvBitrateField.isEmpty() || rvOq5FlagField.isEmpty() || rvOq5ValField.isEmpty()) {
            return;
        }
        try {
            Class<?> g3gCls = Class.forName(rvG3gClass);
            Field f = g3gCls.getDeclaredField(rvBitrateField);
            f.setAccessible(true);
            Object holder = f.get(null);
            if (holder != null) {
                Field vf = holder.getClass().getDeclaredField(rvOq5ValField);
                vf.setAccessible(true);
                vf.setInt(holder, bps);
                Field ff = holder.getClass().getDeclaredField(rvOq5FlagField);
                ff.setAccessible(true);
                ff.setBoolean(holder, true);
            }
        } catch (Throwable t) {
            VortexGramLogManager.w(ctx, "[RoundVideo] setBitrate sync failed err=" + t);
        }
    }

    public static boolean isVoiceNoiseSuppressionRnnoise(Context ctx) {
        android.content.SharedPreferences sp = mainConfig(ctx);
        return sp != null && "RNNOISE".equals(sp.getString("audio_recorder_noise_suppression", "DISABLED"));
    }

    public static void setVoiceNoiseSuppressionRnnoise(Context ctx, boolean enabled) {
        syncEnumPref(ctx, "audio_recorder_noise_suppression", rvNoiseField, enabled ? "RNNOISE" : "DISABLED");
    }

    private static void syncSharedConfigBool(Context ctx, String prefKey, String fieldName, boolean val) {
        android.content.SharedPreferences sp = mainConfig(ctx);
        if (sp != null) {
            sp.edit().putBoolean(prefKey, val).apply();
        }
        if (rvSharedConfigClass.isEmpty() || fieldName == null || fieldName.isEmpty()) {
            return;
        }
        try {
            Class<?> scCls = Class.forName(rvSharedConfigClass);
            Field f = scCls.getDeclaredField(fieldName);
            f.setAccessible(true);
            f.setBoolean(null, val);
        } catch (Throwable t) {
            VortexGramLogManager.w(ctx, "[RoundVideo] syncSharedConfigBool failed key=" + prefKey + " err=" + t);
        }
    }

    private static volatile boolean inappCameraPendingFieldSync = false;

    public static void ensureInappCameraRestored(Context ctx) {
        if (ctx == null) return;
        try {
            android.content.SharedPreferences sp = mainConfig(ctx);
            boolean inapp = sp == null || sp.getBoolean("inappCamera", true);
            if (!inapp || inappCameraPendingFieldSync) {
                inappCameraPendingFieldSync = true;
                syncSharedConfigBool(ctx, "inappCamera", rvInappCameraField, true);
                if (!rvSharedConfigClass.isEmpty() && !rvInappCameraField.isEmpty()) {
                    inappCameraPendingFieldSync = false;
                }
                if (!inapp) {
                    VortexGramLogManager.i(ctx, "[RoundVideo] auto-restored inappCamera=true");
                }
            }
        } catch (Throwable ignored) {}
    }

    public static void setForceForumTabs(Context ctx, boolean enabled) {
        syncSharedConfigBool(ctx, "forceForumTabs", rvForceForumTabsField, enabled);
    }

    public static void syncForumTabsPrefMigration(Context ctx) {
        if (ctx == null) return;
        try {
            android.content.SharedPreferences sp = mainConfig(ctx);
            boolean legacyForce = sp != null && sp.getBoolean("forceForumTabs", false);
            if (!VortexGramPrefs.hasForumViewModeSet(ctx) && legacyForce) {
                VortexGramPrefs.setForumViewMode(ctx, VortexGramPrefs.FORUM_VIEW_TABS);
                VortexGramLogManager.i(ctx, "[ForumView] migrated legacy forceForumTabs=true -> mode=3");
            }
            int mode = VortexGramPrefs.getForumViewMode(ctx);
            boolean wantForce = (mode == VortexGramPrefs.FORUM_VIEW_TABS);
            if (legacyForce != wantForce) {
                syncSharedConfigBool(ctx, "forceForumTabs", rvForceForumTabsField, wantForce);
            }
        } catch (Throwable ignored) {}
    }

    public static boolean clearWebViewCookies(Context ctx) {
        try {
            android.webkit.CookieManager cm = android.webkit.CookieManager.getInstance();
            if (cm != null) {
                cm.removeAllCookies(null);
                cm.flush();
            }
            android.webkit.WebStorage ws = android.webkit.WebStorage.getInstance();
            if (ws != null) {
                ws.deleteAllData();
            }
            if (ctx != null) {
                try {
                    android.webkit.WebView wv = new android.webkit.WebView(ctx);
                    wv.clearHistory();
                    wv.clearCache(true);
                    wv.destroy();
                } catch (Throwable ignored) {}
            }
            VortexGramLogManager.i(ctx, "webview_cookies_cleared=true");
            return true;
        } catch (Throwable t) {
            VortexGramLogManager.w(ctx, "webview_cookies_clear_err=" + t);
            return false;
        }
    }
}
