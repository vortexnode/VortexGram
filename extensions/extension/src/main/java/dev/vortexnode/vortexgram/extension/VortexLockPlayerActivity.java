package dev.vortexnode.vortexgram.extension;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.KeyguardManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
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
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.PathInterpolator;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextClock;
import android.widget.TextView;

import java.lang.ref.WeakReference;
import java.util.List;
import java.util.Locale;

/**
 * Fullscreen Lockscreen Music Player unified with Vortex Player (One UI 9 Silk Wave SeekBar,
 * live 3-blob ambient mesh background, radial cover glow, crisp vector transport icons,
 * quality badge, A-B / bookmark markers, and optional live LRCLIB lyric line).
 */
public final class VortexLockPlayerActivity extends Activity {
    private static final String TAG = "[VortexLockPlayer] ";
    private static final String FSI_CHANNEL_ID = "vg_lockscreen_player_fsi";
    private static final int FSI_NOTIF_ID = 0x56474C50; // "VGLP"
    private static final long TICK_INTERVAL_MS = 350L;
    private static final long NO_TRACK_FINISH_MS = 1800L;

    private static volatile boolean sReceiverRegistered = false;
    private static BroadcastReceiver sLockReceiver = null;
    private static WeakReference<VortexLockPlayerActivity> sActiveInstanceRef = null;
    private static volatile long sLastManualDismissMs = 0L;
    private static volatile long sLastLaunchAttemptMs = 0L;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private FrameLayout rootLayout;
    private VortexGramPlayerView.LiveAmbientBackgroundView liveAmbientBg;
    private VortexGramPlayerView.FullBleedCoverView fullBleedCoverView;
    private VortexGramPlayerView.AmbientGlowView coverGlowView;
    private FrameLayout coverStage;
    private TextClock clockView;
    private TextClock dateClockView;
    private ImageView coverView;
    private ImageView coverPlaceholder;
    private FrameLayout coverCard;
    private TextView titleView;
    private TextView artistView;
    private TextView qualityBadgeView;
    private TextView lyricView;
    private VortexGramPlayerView.OneUi9CometSeekBar seekBar;
    private TextView timeCurrentView;
    private TextView timeTotalView;
    private ImageView playPauseBtn;

    private String lastTrackKey = "";
    private Bitmap lastCoverBmp = null;
    private int currentAccentColor = VortexGramPlayerView.DEFAULT_ACCENT_COLOR;
    private boolean userSeeking = false;
    private long noTrackSinceMs = 0L;
    private boolean lastPlayingState = false;
    private boolean playIconInitialized = false;
    private boolean activityVisible = false;
    private int lastBookmarkCount = -1;
    private int lastTopInset = 0;
    private boolean fullBleedEnabled = false;
    private float fullBleedProgress = 0f;
    private boolean hasActiveCover = false;
    private ValueAnimator fullBleedAnimator = null;
    private final RectF coverMorphStartRect = new RectF();

    private final Runnable tickRunnable = new Runnable() {
        @Override
        public void run() {
            if (!activityVisible || isFinishing()) return;
            updateUiState();
            handler.postDelayed(this, TICK_INTERVAL_MS);
        }
    };

    public static boolean hasOverlayPermission(Context ctx) {
        if (ctx == null) return false;
        if (Build.VERSION.SDK_INT < 23) return true;
        try {
            return Settings.canDrawOverlays(ctx);
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean canUseFullScreenIntent(Context ctx) {
        if (ctx == null) return false;
        if (Build.VERSION.SDK_INT < 29) return true;
        try {
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return false;
            if (Build.VERSION.SDK_INT >= 34) {
                return nm.canUseFullScreenIntent();
            }
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static void openOverlayPermissionSettings(Activity activity) {
        if (activity == null) return;
        try {
            if (Build.VERSION.SDK_INT >= 23) {
                Intent i = new Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + activity.getPackageName())
                );
                activity.startActivity(i);
                VortexGramLogManager.i(activity, TAG + "opened_overlay_settings");
            }
        } catch (Throwable t) {
            VortexGramLogManager.e(activity, TAG + "open_overlay_settings_failed", t);
        }
    }

    public static synchronized void syncReceiverState(Context ctx) {
        if (ctx == null) return;
        Context app = ctx.getApplicationContext();
        if (app == null) app = ctx;
        boolean enabled = VortexGramPrefs.isLockscreenPlayerEnabled(app);
        if (enabled && !sReceiverRegistered) {
            try {
                if (sLockReceiver == null) {
                    sLockReceiver = new BroadcastReceiver() {
                        @Override
                        public void onReceive(Context c, Intent intent) {
                            if (intent == null || intent.getAction() == null) return;
                            String action = intent.getAction();
                            if (Intent.ACTION_SCREEN_OFF.equals(action)) {
                                sLastManualDismissMs = 0L;
                                handleLockTrigger(c, "screen_off");
                            } else if (Intent.ACTION_SCREEN_ON.equals(action)) {
                                handleScreenOn(c);
                            } else if (Intent.ACTION_USER_PRESENT.equals(action)) {
                                handleUserPresent(c);
                            }
                        }
                    };
                }
                IntentFilter filter = new IntentFilter();
                filter.addAction(Intent.ACTION_SCREEN_OFF);
                filter.addAction(Intent.ACTION_SCREEN_ON);
                filter.addAction(Intent.ACTION_USER_PRESENT);
                if (Build.VERSION.SDK_INT >= 33) {
                    app.registerReceiver(sLockReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
                } else {
                    app.registerReceiver(sLockReceiver, filter);
                }
                sReceiverRegistered = true;
                VortexGramLogManager.i(app, TAG + "receiver_registered overlay="
                    + hasOverlayPermission(app) + " fsi=" + canUseFullScreenIntent(app));
            } catch (Throwable t) {
                VortexGramLogManager.e(app, TAG + "receiver_register_failed", t);
            }
        } else if (!enabled && sReceiverRegistered) {
            try {
                if (sLockReceiver != null) {
                    app.unregisterReceiver(sLockReceiver);
                }
                sReceiverRegistered = false;
                VortexGramLogManager.i(app, TAG + "receiver_unregistered");
            } catch (Throwable ignored) {
                sReceiverRegistered = false;
            }
            finishActiveIfAny(app, "disabled");
        }
    }

    private static void handleScreenOn(Context ctx) {
        if (ctx == null) return;
        try {
            KeyguardManager km = (KeyguardManager) ctx.getSystemService(Context.KEYGUARD_SERVICE);
            if (km == null || !km.isKeyguardLocked()) return;
            if (sLastManualDismissMs > 0L && (System.currentTimeMillis() - sLastManualDismissMs) < 15000L) {
                return;
            }
            WeakReference<VortexLockPlayerActivity> ref = sActiveInstanceRef;
            VortexLockPlayerActivity act = ref != null ? ref.get() : null;
            if (act != null && !act.isFinishing()) return;
            if ((System.currentTimeMillis() - sLastLaunchAttemptMs) < 1200L) return;
            handleLockTrigger(ctx, "screen_on_locked");
        } catch (Throwable ignored) {}
    }

    private static void handleLockTrigger(final Context ctx, final String trigger) {
        if (ctx == null) return;
        try {
            if (!VortexGramPrefs.isLockscreenPlayerEnabled(ctx)) {
                VortexGramLogManager.i(ctx, TAG + trigger + " skip=disabled");
                return;
            }
            AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
            if (am != null && am.getMode() != AudioManager.MODE_NORMAL) {
                VortexGramLogManager.i(ctx, TAG + trigger + " skip=call_mode(" + am.getMode() + ")");
                return;
            }
            if (!VortexGramAudioPlayer.isMusicTrackActive()) {
                VortexGramLogManager.i(ctx, TAG + trigger + " skip=not_music");
                return;
            }
            if (!VortexGramAudioPlayer.isMusicPlayingNow()) {
                VortexGramLogManager.i(ctx, TAG + trigger + " skip=paused");
                return;
            }

            final boolean overlay = hasOverlayPermission(ctx);
            final boolean fsi = canUseFullScreenIntent(ctx);
            sLastLaunchAttemptMs = System.currentTimeMillis();

            if (overlay) {
                launchDirect(ctx);
                VortexGramLogManager.i(ctx, TAG + trigger + " launch=direct overlay=true fsi=" + fsi);
                if (fsi) {
                    new Handler(Looper.getMainLooper()).postDelayed(() -> {
                        WeakReference<VortexLockPlayerActivity> ref = sActiveInstanceRef;
                        if (ref == null || ref.get() == null) {
                            launchViaFullScreenIntent(ctx, trigger + "_fallback_fsi");
                        }
                    }, 550L);
                }
            } else if (fsi) {
                launchViaFullScreenIntent(ctx, trigger + "_fsi");
            } else {
                launchDirect(ctx);
                VortexGramLogManager.w(ctx, TAG + trigger
                    + " launch=direct_no_perm overlay=false fsi=false (grant Appear on top)");
            }
        } catch (Throwable t) {
            VortexGramLogManager.e(ctx, TAG + trigger + " launch_failed", t);
        }
    }

    private static void launchDirect(Context ctx) {
        Intent launch = new Intent(ctx, VortexLockPlayerActivity.class);
        launch.addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_SINGLE_TOP
                | Intent.FLAG_ACTIVITY_NO_ANIMATION
        );
        ctx.startActivity(launch);
    }

    private static void launchViaFullScreenIntent(final Context ctx, String tagReason) {
        try {
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            if (Build.VERSION.SDK_INT >= 26) {
                NotificationChannel ch = nm.getNotificationChannel(FSI_CHANNEL_ID);
                if (ch == null) {
                    ch = new NotificationChannel(
                        FSI_CHANNEL_ID,
                        "Lockscreen Music Player",
                        NotificationManager.IMPORTANCE_HIGH
                    );
                    ch.setSound(null, null);
                    ch.enableVibration(false);
                    ch.enableLights(false);
                    ch.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
                    nm.createNotificationChannel(ch);
                }
            }
            Intent launch = new Intent(ctx, VortexLockPlayerActivity.class);
            launch.addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_SINGLE_TOP
                    | Intent.FLAG_ACTIVITY_NO_ANIMATION
            );
            int piFlags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 23) piFlags |= PendingIntent.FLAG_IMMUTABLE;
            PendingIntent pi = PendingIntent.getActivity(ctx, 4201, launch, piFlags);

            Notification.Builder nb = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(ctx, FSI_CHANNEL_ID)
                : new Notification.Builder(ctx);
            nb.setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle("VortexGram")
                .setContentText(VortexGramLocales.t(ctx, "lockscreen_player_setting"))
                .setCategory(Notification.CATEGORY_CALL)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setAutoCancel(true)
                .setOngoing(false)
                .setFullScreenIntent(pi, true);
            if (Build.VERSION.SDK_INT < 26) {
                nb.setPriority(Notification.PRIORITY_HIGH);
            }
            nm.notify(FSI_NOTIF_ID, nb.build());
            VortexGramLogManager.i(ctx, TAG + "launch=" + tagReason + " overlay=false fsi=true");

            new Handler(Looper.getMainLooper()).postDelayed(() -> cancelFsiNotification(ctx), 2500L);
        } catch (Throwable t) {
            VortexGramLogManager.e(ctx, TAG + "fsi_launch_failed", t);
        }
    }

    private static void cancelFsiNotification(Context ctx) {
        if (ctx == null) return;
        try {
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.cancel(FSI_NOTIF_ID);
        } catch (Throwable ignored) {}
    }

    private static void handleUserPresent(Context ctx) {
        cancelFsiNotification(ctx);
        finishActiveIfAny(ctx, "user_present");
    }

    private static void finishActiveIfAny(Context ctx, String reason) {
        WeakReference<VortexLockPlayerActivity> ref = sActiveInstanceRef;
        VortexLockPlayerActivity act = ref != null ? ref.get() : null;
        if (act != null && !act.isFinishing()) {
            VortexGramLogManager.i(ctx, TAG + "finish_active reason=" + reason);
            act.runOnUiThread(() -> {
                if (!act.isFinishing()) {
                    act.finish();
                    act.overridePendingTransition(0, 0);
                }
            });
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        sActiveInstanceRef = new WeakReference<>(this);
        cancelFsiNotification(this);
        VortexGramPrefs.init(this);
        configureLockscreenFlags();
        buildContentView();
        configureSystemBarsAfterContent();
        VortexGramLogManager.i(this, TAG + "activity_created");
        updateUiState();
    }

    @Override
    protected void onResume() {
        super.onResume();
        activityVisible = true;
        noTrackSinceMs = 0L;
        fullBleedEnabled = VortexGramPrefs.isPlayerCoverFullBleed(this);
        if (seekBar != null) {
            seekBar.setAudioReactiveEnabled(VortexGramPrefs.isAudioWaveReactive(this));
        }
        if (rootLayout != null) {
            rootLayout.post(() -> {
                syncFullBleedGeometry();
                applyFullBleedVisual((fullBleedEnabled && hasActiveCover) ? 1f : 0f);
            });
        }
        handler.removeCallbacks(tickRunnable);
        updateUiState();
        handler.postDelayed(tickRunnable, TICK_INTERVAL_MS);
        VortexGramLogManager.i(this, TAG + "activity_resumed");
    }

    @Override
    protected void onPause() {
        activityVisible = false;
        handler.removeCallbacks(tickRunnable);
        if (liveAmbientBg != null) liveAmbientBg.setPlaying(false);
        if (seekBar != null) {
            seekBar.setPlaying(false);
            seekBar.setAudioReactiveEnabled(false);
        }
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        activityVisible = false;
        handler.removeCallbacks(tickRunnable);
        if (fullBleedAnimator != null) {
            fullBleedAnimator.cancel();
            fullBleedAnimator = null;
        }
        cancelFsiNotification(this);
        if (liveAmbientBg != null) liveAmbientBg.setPlaying(false);
        if (seekBar != null) {
            seekBar.setPlaying(false);
            seekBar.setAudioReactiveEnabled(false);
        }
        WeakReference<VortexLockPlayerActivity> ref = sActiveInstanceRef;
        if (ref != null && ref.get() == this) {
            sActiveInstanceRef = null;
        }
        VortexGramLogManager.i(this, TAG + "activity_destroyed");
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        sLastManualDismissMs = System.currentTimeMillis();
        VortexGramLogManager.i(this, TAG + "action=back_close");
        finish();
        overridePendingTransition(0, 0);
    }

    @SuppressWarnings("deprecation")
    private void configureLockscreenFlags() {
        try {
            if (Build.VERSION.SDK_INT >= 27) {
                setShowWhenLocked(true);
                setTurnScreenOn(false);
            } else {
                getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED);
            }
            Window window = getWindow();
            if (window != null) {
                window.addFlags(WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS);
                window.setStatusBarColor(Color.TRANSPARENT);
                window.setNavigationBarColor(Color.TRANSPARENT);
            }
        } catch (Throwable t) {
            VortexGramLogManager.e(this, TAG + "configureLockscreenFlags failed", t);
        }
    }

    private void configureSystemBarsAfterContent() {
        try {
            Window window = getWindow();
            if (window == null) return;
            window.getDecorView();
            if (Build.VERSION.SDK_INT >= 30) {
                window.setDecorFitsSystemWindows(false);
                WindowInsetsController ctrl = window.getInsetsController();
                if (ctrl != null) {
                    ctrl.setSystemBarsAppearance(0, WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS);
                    ctrl.setSystemBarsAppearance(0, WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
                }
            }
        } catch (Throwable t) {
            VortexGramLogManager.e(this, TAG + "configureSystemBars failed", t);
        }
    }

    private void buildContentView() {
        rootLayout = new FrameLayout(this);
        rootLayout.setBackgroundColor(VortexGramPlayerView.DEFAULT_BOT_COLOR);

        // Live 3-blob animated ambient mesh background (shared with Vortex Player)
        liveAmbientBg = new VortexGramPlayerView.LiveAmbientBackgroundView(this);
        rootLayout.addView(liveAmbientBg, new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
        ));

        fullBleedEnabled = VortexGramPrefs.isPlayerCoverFullBleed(this);
        fullBleedCoverView = new VortexGramPlayerView.FullBleedCoverView(this);
        fullBleedCoverView.setVisibility(View.GONE);
        int initScreenH = getResources().getDisplayMetrics().heightPixels;
        rootLayout.addView(fullBleedCoverView, new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            Math.max(dp(340), (int) (initScreenH * 0.57f))
        ));

        rootLayout.setClipChildren(false);
        final LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setGravity(Gravity.CENTER_HORIZONTAL);
        content.setClipChildren(false);
        content.setClipToPadding(false);
        int hPad = dp(24);
        content.setPadding(hPad, dp(28), hPad, dp(28));

        if (Build.VERSION.SDK_INT >= 30) {
            rootLayout.setOnApplyWindowInsetsListener((v, insets) -> {
                int top = insets.getInsets(WindowInsets.Type.statusBars()).top;
                int bot = insets.getInsets(WindowInsets.Type.navigationBars()).bottom;
                lastTopInset = top;
                fullBleedCoverView.setTopScrimHeight(top + dp(164));
                content.setPadding(hPad, top + dp(14), hPad, bot + dp(24));
                rootLayout.post(this::syncFullBleedGeometry);
                return insets;
            });
        }

        // Top bar: lock icon + glass close button
        FrameLayout topBar = new FrameLayout(this);
        ImageView lockIcon = new ImageView(this);
        lockIcon.setImageDrawable(createLockVectorDrawable(0xB3FFFFFF));
        FrameLayout.LayoutParams lockLp = new FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER);
        topBar.addView(lockIcon, lockLp);

        ImageView closeBtn = new ImageView(this);
        closeBtn.setImageDrawable(createCloseVectorDrawable(0xE6FFFFFF));
        closeBtn.setPadding(dp(10), dp(10), dp(10), dp(10));
        closeBtn.setBackground(makeGlassCircleBg(0x1EFFFFFF, 0x2EFFFFFF));
        closeBtn.setOnClickListener(v -> {
            sLastManualDismissMs = System.currentTimeMillis();
            VortexGramLogManager.i(this, TAG + "action=close_btn");
            finish();
            overridePendingTransition(0, 0);
        });
        FrameLayout.LayoutParams closeLp = new FrameLayout.LayoutParams(dp(38), dp(38), Gravity.END | Gravity.CENTER_VERTICAL);
        topBar.addView(closeBtn, closeLp);
        content.addView(topBar, new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(40)
        ));

        // Lockscreen clock + date
        clockView = new TextClock(this);
        clockView.setFormat24Hour("HH:mm");
        clockView.setFormat12Hour("h:mm");
        clockView.setTextColor(Color.WHITE);
        clockView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 44);
        clockView.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        clockView.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams clockLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        );
        clockLp.topMargin = dp(2);
        content.addView(clockView, clockLp);

        dateClockView = new TextClock(this);
        dateClockView.setFormat24Hour("EEE, d MMM");
        dateClockView.setFormat12Hour("EEE, d MMM");
        dateClockView.setTextColor(0xB3FFFFFF);
        dateClockView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        dateClockView.setGravity(Gravity.CENTER);
        content.addView(dateClockView, new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ));

        // Flexible spacer above cover
        content.addView(new View(this), new LinearLayout.LayoutParams(1, 0, 1f));

        // Cover stage with AmbientGlowView behind coverCard (unified with Vortex Player)
        int screenW = getResources().getDisplayMetrics().widthPixels;
        int coverSize = Math.min(screenW - dp(68), dp(292));
        int glowSize = coverSize + dp(56);
        coverStage = new FrameLayout(this);
        coverStage.setClipChildren(false);
        coverStage.setClipToPadding(false);

        coverGlowView = new VortexGramPlayerView.AmbientGlowView(this);
        FrameLayout.LayoutParams glowLp = new FrameLayout.LayoutParams(glowSize, glowSize, Gravity.CENTER);
        coverStage.addView(coverGlowView, glowLp);

        coverCard = new FrameLayout(this);
        coverCard.setBackground(makeRoundedBg(0xFF141926, dp(24)));
        coverCard.setClipToOutline(true);
        if (Build.VERSION.SDK_INT >= 21) {
            coverCard.setElevation(dp(6));
            if (Build.VERSION.SDK_INT >= 28) {
                coverCard.setOutlineAmbientShadowColor(0x33000000);
                coverCard.setOutlineSpotShadowColor(0x4D000000);
            }
        }

        coverPlaceholder = new ImageView(this);
        coverPlaceholder.setImageDrawable(createMusicNoteVectorDrawable(0x66FFFFFF));
        coverPlaceholder.setPadding(dp(72), dp(72), dp(72), dp(72));
        coverCard.addView(coverPlaceholder, new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
        ));

        coverView = new ImageView(this);
        coverView.setScaleType(ImageView.ScaleType.CENTER_CROP);
        coverView.setVisibility(View.GONE);
        coverCard.addView(coverView, new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
        ));
        attachCoverSwipeListener(coverStage);

        FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(coverSize, coverSize, Gravity.CENTER);
        coverStage.addView(coverCard, cardLp);

        LinearLayout.LayoutParams stageLp = new LinearLayout.LayoutParams(glowSize, coverSize + dp(12));
        stageLp.gravity = Gravity.CENTER_HORIZONTAL;
        content.addView(coverStage, stageLp);

        // Track title, artist & quality badge
        titleView = new TextView(this);
        titleView.setTextColor(Color.WHITE);
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 21);
        titleView.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        titleView.setSingleLine(true);
        titleView.setEllipsize(TextUtils.TruncateAt.MARQUEE);
        titleView.setMarqueeRepeatLimit(-1);
        titleView.setHorizontalFadingEdgeEnabled(true);
        titleView.setFadingEdgeLength(dp(24));
        titleView.setSelected(true);
        titleView.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        );
        titleLp.topMargin = dp(16);
        content.addView(titleView, titleLp);

        artistView = new TextView(this);
        artistView.setTextColor(0xC0FFFFFF);
        artistView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        artistView.setSingleLine(true);
        artistView.setEllipsize(TextUtils.TruncateAt.END);
        artistView.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams artistLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        );
        artistLp.topMargin = dp(3);
        content.addView(artistView, artistLp);

        qualityBadgeView = new TextView(this);
        qualityBadgeView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        qualityBadgeView.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        qualityBadgeView.setPadding(dp(10), dp(3), dp(10), dp(3));
        qualityBadgeView.setVisibility(View.GONE);
        LinearLayout.LayoutParams qLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        );
        qLp.topMargin = dp(7);
        content.addView(qualityBadgeView, qLp);

        // Optional live LRCLIB lyric line
        lyricView = new TextView(this);
        lyricView.setTextColor(0xE0DCEEFF);
        lyricView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        lyricView.setTypeface(Typeface.create("sans-serif", Typeface.ITALIC));
        lyricView.setMaxLines(2);
        lyricView.setEllipsize(TextUtils.TruncateAt.END);
        lyricView.setGravity(Gravity.CENTER);
        lyricView.setVisibility(View.GONE);
        LinearLayout.LayoutParams lyricLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        );
        lyricLp.topMargin = dp(8);
        content.addView(lyricView, lyricLp);

        // One UI 9 Silk Wave SeekBar (exact same component as Vortex Player)
        seekBar = new VortexGramPlayerView.OneUi9CometSeekBar(this);
        seekBar.setAccentColor(currentAccentColor);
        seekBar.setAudioReactiveEnabled(VortexGramPrefs.isAudioWaveReactive(this));
        seekBar.setOnSeekListener(new VortexGramPlayerView.OneUi9CometSeekBar.OnSeekListener() {
            @Override
            public void onSeekStart(float fraction) {
                userSeeking = true;
            }

            @Override
            public void onSeekChange(float fraction) {
                Object mc = VortexGramAudioPlayer.getMediaController();
                Object msg = VortexGramAudioPlayer.getPlayingMessageObject(mc);
                if (msg == null) return;
                VortexGramAudioPlayer.TrackMeta meta = VortexGramAudioPlayer.extractTrackMeta(msg);
                long durMs = Math.max(1000L, meta.durationSec * 1000L);
                timeCurrentView.setText(formatTime((long) (fraction * durMs)));
            }

            @Override
            public void onSeekEnd(float fraction) {
                userSeeking = false;
                Object mc = VortexGramAudioPlayer.getMediaController();
                Object msg = VortexGramAudioPlayer.getPlayingMessageObject(mc);
                if (msg == null) return;
                VortexGramAudioPlayer.TrackMeta meta = VortexGramAudioPlayer.extractTrackMeta(msg);
                long durMs = Math.max(1000L, meta.durationSec * 1000L);
                long posMs = (long) (fraction * durMs);
                VortexGramAudioPlayer.seekToTimestampMs(VortexLockPlayerActivity.this, posMs, meta.durationSec);
                VortexGramLogManager.i(VortexLockPlayerActivity.this, TAG + "action=seek posMs=" + posMs);
            }
        });
        LinearLayout.LayoutParams seekLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(38)
        );
        seekLp.topMargin = dp(8);
        content.addView(seekBar, seekLp);

        // Timestamps row (pulled close to seekbar for clean visual pairing)
        LinearLayout timeRow = new LinearLayout(this);
        timeRow.setOrientation(LinearLayout.HORIZONTAL);
        timeCurrentView = new TextView(this);
        timeCurrentView.setTextColor(0xB8FFFFFF);
        timeCurrentView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        timeCurrentView.setText("0:00");
        timeTotalView = new TextView(this);
        timeTotalView.setTextColor(0xB8FFFFFF);
        timeTotalView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        timeTotalView.setText("0:00");
        timeRow.addView(timeCurrentView, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        timeRow.addView(timeTotalView, new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ));
        LinearLayout.LayoutParams timeLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        );
        timeLp.topMargin = -dp(4);
        content.addView(timeRow, timeLp);

        // Main transport controls (Vortex Player custom vector Prev | Play/Pause | Next)
        LinearLayout controlsRow = new LinearLayout(this);
        controlsRow.setOrientation(LinearLayout.HORIZONTAL);
        controlsRow.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams controlsLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        );
        controlsLp.topMargin = dp(18);

        ImageView prevBtn = new ImageView(this);
        prevBtn.setImageDrawable(createSkipVectorDrawable(false, 0xF2FFFFFF));
        prevBtn.setPadding(dp(12), dp(12), dp(12), dp(12));
        prevBtn.setBackground(makeGlassCircleBg(0x16FFFFFF, 0x26FFFFFF));
        prevBtn.setOnClickListener(v -> {
            VortexGramLogManager.i(this, TAG + "action=prev");
            VortexGramAudioPlayer.skipTrack(this, false, true);
            handler.postDelayed(this::updateUiState, 180L);
        });
        controlsRow.addView(prevBtn, new LinearLayout.LayoutParams(dp(54), dp(54)));

        playPauseBtn = new ImageView(this);
        playPauseBtn.setImageDrawable(createPauseVectorDrawable(0xFF0E1117));
        playPauseBtn.setPadding(dp(20), dp(20), dp(20), dp(20));
        playPauseBtn.setBackground(makeCircleBg(Color.WHITE));
        if (Build.VERSION.SDK_INT >= 21) {
            playPauseBtn.setElevation(dp(8));
        }
        playPauseBtn.setOnClickListener(v -> {
            VortexGramLogManager.i(this, TAG + "action=toggle_play_pause");
            VortexGramAudioPlayer.togglePlayPause(this);
            handler.postDelayed(this::updateUiState, 120L);
        });
        LinearLayout.LayoutParams ppLp = new LinearLayout.LayoutParams(dp(72), dp(72));
        ppLp.leftMargin = dp(30);
        ppLp.rightMargin = dp(30);
        controlsRow.addView(playPauseBtn, ppLp);

        ImageView nextBtn = new ImageView(this);
        nextBtn.setImageDrawable(createSkipVectorDrawable(true, 0xF2FFFFFF));
        nextBtn.setPadding(dp(12), dp(12), dp(12), dp(12));
        nextBtn.setBackground(makeGlassCircleBg(0x16FFFFFF, 0x26FFFFFF));
        nextBtn.setOnClickListener(v -> {
            VortexGramLogManager.i(this, TAG + "action=next");
            VortexGramAudioPlayer.skipTrack(this, true, false);
            handler.postDelayed(this::updateUiState, 180L);
        });
        controlsRow.addView(nextBtn, new LinearLayout.LayoutParams(dp(54), dp(54)));
        content.addView(controlsRow, controlsLp);

        // Flexible spacer below controls
        content.addView(new View(this), new LinearLayout.LayoutParams(1, 0, 1f));

        // Dark glass Open VortexGram button
        TextView openBtn = new TextView(this);
        openBtn.setText(VortexGramLocales.t(this, "lockscreen_player_open_app"));
        openBtn.setTextColor(0xF2FFFFFF);
        openBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        openBtn.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        openBtn.setPadding(dp(22), dp(10), dp(22), dp(10));
        openBtn.setBackground(makeGlassRoundedBg(0x1EFFFFFF, 0x33FFFFFF, dp(22)));
        openBtn.setOnClickListener(v -> requestUnlockAndOpenApp());
        content.addView(openBtn, new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ));

        TextView swipeHint = new TextView(this);
        swipeHint.setText(VortexGramLocales.t(this, "lockscreen_player_swipe_hint"));
        swipeHint.setTextColor(0x99FFFFFF);
        swipeHint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        swipeHint.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams hintLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        );
        hintLp.topMargin = dp(8);
        content.addView(swipeHint, hintLp);

        attachVerticalDismissGesture(rootLayout);
        rootLayout.addView(content, new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
        ));
        rootLayout.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, orr, ob) -> {
            if (r - l != orr - ol || b - t != ob - ot) {
                rootLayout.post(this::syncFullBleedGeometry);
            }
        });
        setContentView(rootLayout);
        rootLayout.post(this::syncFullBleedGeometry);
    }

    private void attachCoverSwipeListener(View target) {
        final float[] downX = new float[1];
        final float[] downY = new float[1];
        final boolean[] draggingHoriz = new boolean[1];
        target.setOnTouchListener((v, ev) -> {
            int action = ev.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                downX[0] = ev.getRawX();
                downY[0] = ev.getRawY();
                draggingHoriz[0] = false;
                return true;
            }
            if (action == MotionEvent.ACTION_MOVE) {
                float dx = ev.getRawX() - downX[0];
                float dy = ev.getRawY() - downY[0];
                if (!draggingHoriz[0] && Math.abs(dx) > dp(16) && Math.abs(dx) > Math.abs(dy) * 1.2f) {
                    draggingHoriz[0] = true;
                }
                if (draggingHoriz[0]) {
                    coverCard.setTranslationX(dx * 0.45f);
                    if (fullBleedProgress > 0.1f) {
                        fullBleedCoverView.setTranslationX(dx * 0.30f);
                    }
                }
                return true;
            }
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                float dx = ev.getRawX() - downX[0];
                float dy = ev.getRawY() - downY[0];
                if (draggingHoriz[0]) {
                    coverCard.animate().translationX(0f).setDuration(180L).start();
                    fullBleedCoverView.animate().translationX(0f).setDuration(180L).start();
                }
                draggingHoriz[0] = false;
                if (action == MotionEvent.ACTION_CANCEL) return true;
                if (Math.abs(dx) > dp(52) && Math.abs(dx) > Math.abs(dy)) {
                    boolean next = dx < 0;
                    v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                    VortexGramLogManager.i(this, TAG + "action=swipe_" + (next ? "next" : "prev"));
                    VortexGramAudioPlayer.skipTrack(this, next, !next);
                    handler.postDelayed(this::updateUiState, 180L);
                } else if (dy < -dp(95) && Math.abs(dy) > Math.abs(dx) * 1.4f) {
                    sLastManualDismissMs = System.currentTimeMillis();
                    VortexGramLogManager.i(this, TAG + "action=swipe_up_dismiss");
                    finish();
                    overridePendingTransition(0, 0);
                } else if (Math.abs(dx) < dp(14) && Math.abs(dy) < dp(14)) {
                    toggleFullBleedCover();
                }
                return true;
            }
            return false;
        });
    }

    private void toggleFullBleedCover() {
        if (!hasActiveCover) return;
        fullBleedEnabled = !fullBleedEnabled;
        VortexGramPrefs.setPlayerCoverFullBleed(this, fullBleedEnabled);
        if (rootLayout != null) {
            rootLayout.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        }
        VortexGramLogManager.i(this, TAG + "fullbleed=" + fullBleedEnabled);
        animateFullBleedTo(fullBleedEnabled ? 1f : 0f);
    }

    private void syncFullBleedGeometry() {
        if (rootLayout == null || fullBleedCoverView == null) return;
        int rootH = rootLayout.getHeight();
        int rootW = rootLayout.getWidth();
        if (rootH <= 0 || rootW <= 0) return;
        int targetH;
        if (coverStage != null && coverStage.getHeight() > 0) {
            int stageBottom = computeBottomInRoot(coverStage);
            targetH = stageBottom + dp(32);
            int minH = (int) (rootH * 0.52f);
            int maxH = (int) (rootH * 0.64f);
            targetH = Math.max(minH, Math.min(maxH, targetH));
        } else {
            targetH = (int) (rootH * 0.57f);
        }
        ViewGroup.LayoutParams lp = fullBleedCoverView.getLayoutParams();
        if (lp != null && lp.height != targetH) {
            lp.height = targetH;
            fullBleedCoverView.setLayoutParams(lp);
        }
        fullBleedCoverView.setTopScrimHeight(lastTopInset + dp(164));
        computeCoverCardRect(coverMorphStartRect);
        fullBleedCoverView.setMorphGeometry(coverMorphStartRect, dp(24));
        if (fullBleedEnabled && hasActiveCover && fullBleedProgress > 0.99f) {
            applyFullBleedVisual(1f);
        }
    }

    private int computeBottomInRoot(View v) {
        int top = 0;
        View cur = v;
        while (cur != null && cur != rootLayout) {
            top += cur.getTop();
            if (cur.getParent() instanceof View) {
                cur = (View) cur.getParent();
            } else {
                break;
            }
        }
        return top + v.getHeight();
    }

    private void computeCoverCardRect(RectF out) {
        if (coverCard == null || coverCard.getWidth() <= 0 || coverCard.getHeight() <= 0) {
            int w = rootLayout != null ? Math.max(1, rootLayout.getWidth()) : dp(360);
            int side = Math.min(w - dp(68), dp(292));
            float l = (w - side) * 0.5f;
            float t = lastTopInset + dp(160);
            out.set(l, t, l + side, t + side);
            return;
        }
        float left = 0f;
        float top = 0f;
        View cur = coverCard;
        while (cur != null && cur != rootLayout) {
            left += cur.getLeft();
            top += cur.getTop();
            if (cur.getParent() instanceof View) {
                cur = (View) cur.getParent();
            } else {
                break;
            }
        }
        out.set(left, top, left + coverCard.getWidth(), top + coverCard.getHeight());
    }

    private void animateFullBleedTo(final float target) {
        syncFullBleedGeometry();
        if (fullBleedAnimator != null) {
            fullBleedAnimator.cancel();
            fullBleedAnimator = null;
        }
        float start = fullBleedProgress;
        if (Math.abs(start - target) < 0.001f) {
            applyFullBleedVisual(target);
            return;
        }
        fullBleedAnimator = ValueAnimator.ofFloat(start, target);
        fullBleedAnimator.setDuration(340L);
        if (Build.VERSION.SDK_INT >= 21) {
            fullBleedAnimator.setInterpolator(new PathInterpolator(0.22f, 1f, 0.36f, 1f));
        } else {
            fullBleedAnimator.setInterpolator(new DecelerateInterpolator(2.2f));
        }
        fullBleedAnimator.addUpdateListener(anim -> {
            float val = (Float) anim.getAnimatedValue();
            applyFullBleedVisual(val);
        });
        fullBleedAnimator.start();
    }

    private void applyFullBleedVisual(float p) {
        fullBleedProgress = Math.max(0f, Math.min(1f, p));
        if (!hasActiveCover || fullBleedProgress <= 0.001f) {
            fullBleedCoverView.setVisibility(View.GONE);
            fullBleedCoverView.setMorphProgress(0f);
            coverCard.setAlpha(1f);
            coverGlowView.setAlpha(1f);
            if (clockView != null) clockView.setShadowLayer(0f, 0f, 0f, Color.TRANSPARENT);
            if (dateClockView != null) dateClockView.setShadowLayer(0f, 0f, 0f, Color.TRANSPARENT);
            return;
        }
        if (fullBleedCoverView.getVisibility() != View.VISIBLE) {
            fullBleedCoverView.setVisibility(View.VISIBLE);
        }
        fullBleedCoverView.setMorphProgress(fullBleedProgress);
        coverCard.setAlpha(0f);
        coverGlowView.setAlpha(1f - fullBleedProgress);
        int shadowAlpha = Math.round(130f * fullBleedProgress);
        int shadowColor = (shadowAlpha << 24);
        if (clockView != null) clockView.setShadowLayer(dp(6), 0f, dp(2), shadowColor);
        if (dateClockView != null) dateClockView.setShadowLayer(dp(4), 0f, dp(1), shadowColor);
    }

    private void attachVerticalDismissGesture(View target) {
        final float[] downY = new float[1];
        final float[] downX = new float[1];
        target.setOnTouchListener((v, ev) -> {
            if (ev.getAction() == MotionEvent.ACTION_DOWN) {
                downY[0] = ev.getY();
                downX[0] = ev.getX();
                return false;
            }
            if (ev.getAction() == MotionEvent.ACTION_UP) {
                float dy = ev.getY() - downY[0];
                float dx = ev.getX() - downX[0];
                if (dy < -dp(110) && Math.abs(dy) > Math.abs(dx) * 1.4f) {
                    sLastManualDismissMs = System.currentTimeMillis();
                    VortexGramLogManager.i(this, TAG + "action=swipe_up_dismiss");
                    finish();
                    overridePendingTransition(0, 0);
                    return true;
                }
            }
            return false;
        });
    }

    private void requestUnlockAndOpenApp() {
        sLastManualDismissMs = System.currentTimeMillis();
        VortexGramLogManager.i(this, TAG + "action=open_app");
        KeyguardManager km = (KeyguardManager) getSystemService(Context.KEYGUARD_SERVICE);
        if (Build.VERSION.SDK_INT >= 26 && km != null && km.isKeyguardLocked()) {
            km.requestDismissKeyguard(this, new KeyguardManager.KeyguardDismissCallback() {
                @Override
                public void onDismissSucceeded() {
                    launchMainAppAndFinish();
                }
            });
        } else {
            launchMainAppAndFinish();
        }
    }

    private void launchMainAppAndFinish() {
        try {
            Intent i = getPackageManager().getLaunchIntentForPackage(getPackageName());
            if (i != null) {
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                startActivity(i);
            }
        } catch (Throwable ignored) {}
        finish();
        overridePendingTransition(0, 0);
    }

    private void updateUiState() {
        Object mc = VortexGramAudioPlayer.getMediaController();
        Object msgObj = VortexGramAudioPlayer.getPlayingMessageObject(mc);
        if (mc == null || msgObj == null) {
            if (noTrackSinceMs == 0L) {
                noTrackSinceMs = System.currentTimeMillis();
            } else if (System.currentTimeMillis() - noTrackSinceMs > NO_TRACK_FINISH_MS) {
                VortexGramLogManager.i(this, TAG + "finish reason=no_track");
                finish();
                overridePendingTransition(0, 0);
            }
            return;
        }
        noTrackSinceMs = 0L;

        VortexGramAudioPlayer.TrackMeta meta = VortexGramAudioPlayer.extractTrackMeta(msgObj);
        if (meta.isVoice) {
            VortexGramLogManager.i(this, TAG + "finish reason=switched_to_voice");
            finish();
            overridePendingTransition(0, 0);
            return;
        }

        boolean playing = !VortexGramAudioPlayer.isMediaPaused(mc);
        if (!playIconInitialized || playing != lastPlayingState) {
            playIconInitialized = true;
            lastPlayingState = playing;
            playPauseBtn.setImageDrawable(playing
                ? createPauseVectorDrawable(0xFF0E1117)
                : createPlayVectorDrawable(0xFF0E1117));
            float scale = playing ? 1f : 0.94f;
            coverCard.animate().scaleX(scale).scaleY(scale).setDuration(220L).start();
            if (fullBleedCoverView != null) fullBleedCoverView.setPaused(!playing);
        }
        liveAmbientBg.setPlaying(activityVisible && playing);
        seekBar.setPlaying(activityVisible && playing);

        boolean trackChanged = !meta.trackKey.equals(lastTrackKey);
        if (trackChanged) {
            lastTrackKey = meta.trackKey;
            titleView.setText(!meta.cleanTitle.isEmpty() ? meta.cleanTitle : meta.rawTitle);
            artistView.setText(!meta.cleanArtist.isEmpty() ? meta.cleanArtist : meta.rawArtist);
            lastCoverBmp = null;
            lastBookmarkCount = -1;
            updateQualityBadge(meta);
            VortexGramLogManager.i(this, TAG + "track_changed key=" + meta.trackKey);
        }

        Bitmap cover = VortexGramAudioPlayer.getCurrentCoverBitmap();
        if (cover != null && !cover.isRecycled()) {
            if (cover != lastCoverBmp) {
                lastCoverBmp = cover;
                Bitmap displayCover = VortexGramPlayerView.cropLetterboxBars(cover);
                hasActiveCover = true;
                coverView.setImageBitmap(displayCover);
                fullBleedCoverView.setBitmap(displayCover);
                coverView.setVisibility(View.VISIBLE);
                coverPlaceholder.setVisibility(View.GONE);
                int[] palette = VortexGramPlayerView.extractLiveMeshPalette(displayCover);
                currentAccentColor = palette[4];
                liveAmbientBg.setPalette(palette[0], palette[1], palette[2], palette[3]);
                fullBleedCoverView.setBaseColor(palette[0]);
                coverGlowView.setGlowColor(currentAccentColor);
                seekBar.setAccentColor(currentAccentColor);
                updateQualityBadge(meta);
                if (fullBleedEnabled && (fullBleedAnimator == null || !fullBleedAnimator.isRunning())) {
                    rootLayout.post(() -> {
                        syncFullBleedGeometry();
                        if (fullBleedEnabled && hasActiveCover) {
                            applyFullBleedVisual(1f);
                        }
                    });
                }
            }
        } else if (trackChanged) {
            hasActiveCover = false;
            fullBleedCoverView.setBitmap(null);
            applyFullBleedVisual(0f);
            coverView.setVisibility(View.GONE);
            coverPlaceholder.setVisibility(View.VISIBLE);
            currentAccentColor = VortexGramPlayerView.DEFAULT_ACCENT_COLOR;
            liveAmbientBg.setPalette(
                VortexGramPlayerView.DEFAULT_BOT_COLOR,
                VortexGramPlayerView.DEFAULT_TOP_COLOR,
                VortexGramPlayerView.DEFAULT_MID_COLOR,
                VortexGramPlayerView.DEFAULT_ACCENT_COLOR
            );
            coverGlowView.setGlowColor(currentAccentColor);
            seekBar.setAccentColor(currentAccentColor);
            updateQualityBadge(meta);
        }

        long posMs = VortexGramAudioPlayer.getCurrentPositionMs(mc, msgObj);
        long durMs = Math.max(0L, meta.durationSec * 1000L);
        if (posMs < 0L) posMs = 0L;
        if (!userSeeking && durMs > 0L) {
            float frac = Math.max(0f, Math.min(1f, (float) posMs / (float) durMs));
            seekBar.setProgress(frac);
            timeCurrentView.setText(formatTime(posMs));
        }
        timeTotalView.setText(formatTime(durMs));

        // Sync A-B repeat pins & bookmark dots onto OneUi9CometSeekBar
        if (durMs > 0L) {
            long abA = VortexGramAudioPlayer.getAbStartMs();
            long abB = VortexGramAudioPlayer.getAbEndMs();
            float aFrac = abA >= 0L ? Math.max(0f, Math.min(1f, (float) abA / (float) durMs)) : -1f;
            float bFrac = abB >= 0L ? Math.max(0f, Math.min(1f, (float) abB / (float) durMs)) : -1f;
            seekBar.setAbRange(aFrac, bFrac);

            List<VortexGramAudioPlayer.AudioBookmark> bms =
                VortexGramAudioPlayer.getTrackBookmarks(this, meta.trackKey);
            int bmCount = bms != null ? bms.size() : 0;
            if (bmCount != lastBookmarkCount) {
                lastBookmarkCount = bmCount;
                if (bmCount > 0) {
                    float[] fracs = new float[bmCount];
                    for (int i = 0; i < bmCount; i++) {
                        fracs[i] = Math.max(0f, Math.min(1f, (float) bms.get(i).timeMs / (float) durMs));
                    }
                    seekBar.setBookmarkFractions(fracs);
                } else {
                    seekBar.setBookmarkFractions(null);
                }
            }
        }

        String lyric = VortexGramAudioPlayer.getCachedActiveLyricLine(this, msgObj, posMs);
        if (lyric != null && !lyric.isEmpty()) {
            if (!lyric.equals(lyricView.getText().toString())) {
                lyricView.setText(lyric);
            }
            lyricView.setVisibility(View.VISIBLE);
        } else {
            lyricView.setVisibility(View.GONE);
        }
    }

    private void updateQualityBadge(VortexGramAudioPlayer.TrackMeta meta) {
        String badge = meta.formatQualityBadge();
        if (badge == null || badge.isEmpty()) {
            qualityBadgeView.setVisibility(View.GONE);
            return;
        }
        qualityBadgeView.setText(badge);
        boolean hq = meta.isHighQualityTier();
        int fill = hq ? VortexGramAudioPlayer.withAlpha(currentAccentColor, 38) : 0x1AFFFFFF;
        int stroke = hq ? VortexGramAudioPlayer.withAlpha(currentAccentColor, 115) : 0x2EFFFFFF;
        int textColor = hq ? blendWithWhite(currentAccentColor, 0.55f) : 0xCCFFFFFF;
        qualityBadgeView.setTextColor(textColor);
        qualityBadgeView.setBackground(makeGlassRoundedBg(fill, stroke, dp(11)));
        qualityBadgeView.setVisibility(View.VISIBLE);
    }

    private static int blendWithWhite(int color, float whiteRatio) {
        float inv = 1f - whiteRatio;
        int r = (int) (Color.red(color) * inv + 255f * whiteRatio);
        int g = (int) (Color.green(color) * inv + 255f * whiteRatio);
        int b = (int) (Color.blue(color) * inv + 255f * whiteRatio);
        return Color.rgb(r, g, b);
    }

    private static String formatTime(long ms) {
        long totalSec = Math.max(0L, ms / 1000L);
        long min = totalSec / 60L;
        long sec = totalSec % 60L;
        return String.format(Locale.US, "%d:%02d", min, sec);
    }

    private GradientDrawable makeCircleBg(int color) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(color);
        return d;
    }

    private GradientDrawable makeGlassCircleBg(int fillColor, int strokeColor) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(fillColor);
        d.setStroke(dp(1), strokeColor);
        return d;
    }

    private GradientDrawable makeRoundedBg(int color, int radiusPx) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE);
        d.setCornerRadius(radiusPx);
        d.setColor(color);
        return d;
    }

    private GradientDrawable makeGlassRoundedBg(int fillColor, int strokeColor, int radiusPx) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE);
        d.setCornerRadius(radiusPx);
        d.setColor(fillColor);
        d.setStroke(dp(1), strokeColor);
        return d;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    // -------------------------------------------------------------------------
    // Crisp Vector Drawables (matching VortexGramPlayerView geometry)
    // -------------------------------------------------------------------------

    private abstract static class SimpleVectorDrawable extends Drawable {
        static Paint fillPaint(int color) {
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setColor(color);
            p.setStyle(Paint.Style.FILL);
            return p;
        }

        static Paint strokePaint(int color, float strokePx) {
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setColor(color);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            p.setStrokeWidth(strokePx);
            return p;
        }

        @Override public void setAlpha(int alpha) {}
        @Override public void setColorFilter(ColorFilter colorFilter) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    private static Drawable createPlayVectorDrawable(final int color) {
        return new SimpleVectorDrawable() {
            @Override
            public void draw(Canvas canvas) {
                Paint p = fillPaint(color);
                float w = getBounds().width(), h = getBounds().height();
                Path path = new Path();
                path.moveTo(w * 0.26f, h * 0.15f);
                path.lineTo(w * 0.84f, h * 0.50f);
                path.lineTo(w * 0.26f, h * 0.85f);
                path.close();
                canvas.drawPath(path, p);
            }
        };
    }

    private static Drawable createPauseVectorDrawable(final int color) {
        return new SimpleVectorDrawable() {
            @Override
            public void draw(Canvas canvas) {
                Paint p = fillPaint(color);
                float w = getBounds().width(), h = getBounds().height();
                float r = w * 0.08f;
                canvas.drawRoundRect(new RectF(w * 0.22f, h * 0.16f, w * 0.42f, h * 0.84f), r, r, p);
                canvas.drawRoundRect(new RectF(w * 0.58f, h * 0.16f, w * 0.78f, h * 0.84f), r, r, p);
            }
        };
    }

    private static Drawable createSkipVectorDrawable(final boolean next, final int color) {
        return new SimpleVectorDrawable() {
            @Override
            public void draw(Canvas canvas) {
                Paint p = fillPaint(color);
                float w = getBounds().width(), h = getBounds().height();
                float r = w * 0.06f;
                Path tri = new Path();
                if (next) {
                    tri.moveTo(w * 0.18f, h * 0.20f);
                    tri.lineTo(w * 0.65f, h * 0.50f);
                    tri.lineTo(w * 0.18f, h * 0.80f);
                    tri.close();
                    canvas.drawPath(tri, p);
                    canvas.drawRoundRect(new RectF(w * 0.69f, h * 0.21f, w * 0.82f, h * 0.79f), r, r, p);
                } else {
                    tri.moveTo(w * 0.82f, h * 0.20f);
                    tri.lineTo(w * 0.35f, h * 0.50f);
                    tri.lineTo(w * 0.82f, h * 0.80f);
                    tri.close();
                    canvas.drawPath(tri, p);
                    canvas.drawRoundRect(new RectF(w * 0.18f, h * 0.21f, w * 0.31f, h * 0.79f), r, r, p);
                }
            }
        };
    }

    private static Drawable createCloseVectorDrawable(final int color) {
        return new SimpleVectorDrawable() {
            @Override
            public void draw(Canvas canvas) {
                float w = getBounds().width(), h = getBounds().height();
                Paint p = strokePaint(color, Math.max(2f, w * 0.11f));
                canvas.drawLine(w * 0.22f, h * 0.22f, w * 0.78f, h * 0.78f, p);
                canvas.drawLine(w * 0.78f, h * 0.22f, w * 0.22f, h * 0.78f, p);
            }
        };
    }

    private static Drawable createLockVectorDrawable(final int color) {
        return new SimpleVectorDrawable() {
            @Override
            public void draw(Canvas canvas) {
                float w = getBounds().width(), h = getBounds().height();
                Paint sp = strokePaint(color, Math.max(2f, w * 0.11f));
                canvas.drawArc(new RectF(w * 0.28f, h * 0.12f, w * 0.72f, h * 0.58f), 180f, 180f, false, sp);
                Paint fp = fillPaint(color);
                canvas.drawRoundRect(new RectF(w * 0.18f, h * 0.44f, w * 0.82f, h * 0.90f), w * 0.14f, w * 0.14f, fp);
            }
        };
    }

    private static Drawable createMusicNoteVectorDrawable(final int color) {
        return new SimpleVectorDrawable() {
            @Override
            public void draw(Canvas canvas) {
                float w = getBounds().width(), h = getBounds().height();
                Paint p = fillPaint(color);
                Paint sp = strokePaint(color, Math.max(3f, w * 0.08f));
                canvas.drawCircle(w * 0.32f, h * 0.74f, w * 0.14f, p);
                canvas.drawCircle(w * 0.72f, h * 0.66f, w * 0.14f, p);
                canvas.drawLine(w * 0.44f, h * 0.72f, w * 0.44f, h * 0.24f, sp);
                canvas.drawLine(w * 0.84f, h * 0.64f, w * 0.84f, h * 0.16f, sp);
                canvas.drawLine(w * 0.44f, h * 0.24f, w * 0.84f, h * 0.16f, sp);
            }
        };
    }
}
