package dev.vortexnode.vortexgram.extension;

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
import android.graphics.Color;
import android.graphics.Typeface;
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
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextClock;
import android.widget.TextView;

import java.lang.ref.WeakReference;
import java.util.Locale;

/**
 * Fullscreen Lockscreen Music Player in Samsung Music / One UI 8 style.
 * Appears only when the user enables vg_lockscreen_player and music (not voice/video notes)
 * is actively playing when the screen turns off or wakes while locked.
 * Supports Android 10-16 Background Activity Launch rules via SYSTEM_ALERT_WINDOW (direct)
 * and USE_FULL_SCREEN_INTENT (silent high-priority fullScreenIntent fallback).
 */
public final class VortexLockPlayerActivity extends Activity {
    private static final String TAG = "[VortexLockPlayer] ";
    private static final String FSI_CHANNEL_ID = "vg_lockscreen_player_fsi";
    private static final int FSI_NOTIF_ID = 0x56474C50; // "VGLP"
    private static final long TICK_INTERVAL_MS = 400L;
    private static final long NO_TRACK_FINISH_MS = 1800L;

    private static volatile boolean sReceiverRegistered = false;
    private static BroadcastReceiver sLockReceiver = null;
    private static WeakReference<VortexLockPlayerActivity> sActiveInstanceRef = null;
    private static volatile long sLastManualDismissMs = 0L;
    private static volatile long sLastLaunchAttemptMs = 0L;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private FrameLayout rootLayout;
    private View ambientBg;
    private ImageView coverView;
    private FrameLayout coverCard;
    private TextView titleView;
    private TextView artistView;
    private TextView lyricView;
    private SeekBar seekBar;
    private TextView timeCurrentView;
    private TextView timeTotalView;
    private ImageView playPauseBtn;

    private String lastTrackKey = "";
    private Bitmap lastCoverBmp = null;
    private int lastAccentColor = 0xFF1A2538;
    private boolean userSeeking = false;
    private long noTrackSinceMs = 0L;
    private boolean lastPlayingState = false;
    private boolean activityVisible = false;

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
                    + " launch=direct_no_perm overlay=false fsi=false (Android BAL may block; grant Appear on top)");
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
        handler.removeCallbacks(tickRunnable);
        updateUiState();
        handler.postDelayed(tickRunnable, TICK_INTERVAL_MS);
        VortexGramLogManager.i(this, TAG + "activity_resumed");
    }

    @Override
    protected void onPause() {
        activityVisible = false;
        handler.removeCallbacks(tickRunnable);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        activityVisible = false;
        handler.removeCallbacks(tickRunnable);
        cancelFsiNotification(this);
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
        rootLayout.setBackgroundColor(0xFF07090F);

        ambientBg = new View(this);
        rootLayout.addView(ambientBg, new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
        ));
        applyAmbientBackground(lastAccentColor);

        final LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setGravity(Gravity.CENTER_HORIZONTAL);
        int hPad = dp(24);
        content.setPadding(hPad, dp(28), hPad, dp(28));

        if (Build.VERSION.SDK_INT >= 30) {
            rootLayout.setOnApplyWindowInsetsListener((v, insets) -> {
                int top = insets.getInsets(WindowInsets.Type.statusBars()).top;
                int bot = insets.getInsets(WindowInsets.Type.navigationBars()).bottom;
                content.setPadding(hPad, top + dp(18), hPad, bot + dp(20));
                return insets;
            });
        }

        // Top bar: lock indicator + close button
        FrameLayout topBar = new FrameLayout(this);
        ImageView lockIcon = new ImageView(this);
        lockIcon.setImageResource(android.R.drawable.ic_lock_lock);
        lockIcon.setColorFilter(0x99FFFFFF);
        FrameLayout.LayoutParams lockLp = new FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER);
        topBar.addView(lockIcon, lockLp);

        TextView closeBtn = new TextView(this);
        closeBtn.setText("×");
        closeBtn.setTextColor(0xCCFFFFFF);
        closeBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 26);
        closeBtn.setGravity(Gravity.CENTER);
        closeBtn.setBackground(makeCircleBg(0x24FFFFFF));
        closeBtn.setOnClickListener(v -> {
            sLastManualDismissMs = System.currentTimeMillis();
            VortexGramLogManager.i(this, TAG + "action=close_btn");
            finish();
            overridePendingTransition(0, 0);
        });
        FrameLayout.LayoutParams closeLp = new FrameLayout.LayoutParams(dp(38), dp(38), Gravity.END | Gravity.CENTER_VERTICAL);
        topBar.addView(closeBtn, closeLp);
        content.addView(topBar, new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(42)
        ));

        // Lockscreen clock
        TextClock clock = new TextClock(this);
        clock.setFormat24Hour("HH:mm");
        clock.setFormat12Hour("h:mm");
        clock.setTextColor(Color.WHITE);
        clock.setTextSize(TypedValue.COMPLEX_UNIT_SP, 48);
        clock.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        clock.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams clockLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        );
        clockLp.topMargin = dp(4);
        content.addView(clock, clockLp);

        TextClock dateClock = new TextClock(this);
        dateClock.setFormat24Hour("EEE, d MMM");
        dateClock.setFormat12Hour("EEE, d MMM");
        dateClock.setTextColor(0xB3FFFFFF);
        dateClock.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        dateClock.setGravity(Gravity.CENTER);
        content.addView(dateClock, new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ));

        // Flexible spacer above cover
        content.addView(new View(this), new LinearLayout.LayoutParams(1, 0, 1f));

        // Album art card with swipe left/right to skip track
        int screenW = getResources().getDisplayMetrics().widthPixels;
        int coverSize = Math.min(screenW - dp(68), dp(300));
        coverCard = new FrameLayout(this);
        coverCard.setBackground(makeRoundedBg(0xFF1A2230, dp(24)));
        coverCard.setClipToOutline(true);
        if (Build.VERSION.SDK_INT >= 21) {
            coverCard.setElevation(dp(16));
        }

        coverView = new ImageView(this);
        coverView.setScaleType(ImageView.ScaleType.CENTER_CROP);
        coverView.setImageResource(android.R.drawable.ic_media_play);
        coverView.setColorFilter(0x44FFFFFF);
        coverCard.addView(coverView, new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
        ));
        attachCoverSwipeListener(coverCard);

        LinearLayout.LayoutParams coverLp = new LinearLayout.LayoutParams(coverSize, coverSize);
        coverLp.gravity = Gravity.CENTER_HORIZONTAL;
        content.addView(coverCard, coverLp);

        // Track title & artist
        titleView = new TextView(this);
        titleView.setTextColor(Color.WHITE);
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        titleView.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        titleView.setSingleLine(true);
        titleView.setEllipsize(TextUtils.TruncateAt.MARQUEE);
        titleView.setMarqueeRepeatLimit(-1);
        titleView.setSelected(true);
        titleView.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        );
        titleLp.topMargin = dp(24);
        content.addView(titleView, titleLp);

        artistView = new TextView(this);
        artistView.setTextColor(0xB8FFFFFF);
        artistView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        artistView.setSingleLine(true);
        artistView.setEllipsize(TextUtils.TruncateAt.END);
        artistView.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams artistLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        );
        artistLp.topMargin = dp(4);
        content.addView(artistView, artistLp);

        // Optional live LRCLIB lyric line
        lyricView = new TextView(this);
        lyricView.setTextColor(0xE6D8ECFF);
        lyricView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        lyricView.setTypeface(Typeface.create("sans-serif", Typeface.ITALIC));
        lyricView.setMaxLines(2);
        lyricView.setEllipsize(TextUtils.TruncateAt.END);
        lyricView.setGravity(Gravity.CENTER);
        lyricView.setVisibility(View.INVISIBLE);
        LinearLayout.LayoutParams lyricLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        );
        lyricLp.topMargin = dp(10);
        lyricLp.height = dp(38);
        content.addView(lyricView, lyricLp);

        // Seek bar
        seekBar = new SeekBar(this);
        seekBar.setMax(1000);
        if (Build.VERSION.SDK_INT >= 21) {
            seekBar.getProgressDrawable().setTint(Color.WHITE);
            seekBar.getThumb().setTint(Color.WHITE);
        }
        seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                if (!fromUser) return;
                Object mc = VortexGramAudioPlayer.getMediaController();
                Object msg = VortexGramAudioPlayer.getPlayingMessageObject(mc);
                if (msg == null) return;
                VortexGramAudioPlayer.TrackMeta meta = VortexGramAudioPlayer.extractTrackMeta(msg);
                long durMs = Math.max(1000L, meta.durationSec * 1000L);
                long posMs = (long) ((progress / 1000f) * durMs);
                timeCurrentView.setText(formatTime(posMs));
            }

            @Override
            public void onStartTrackingTouch(SeekBar sb) {
                userSeeking = true;
            }

            @Override
            public void onStopTrackingTouch(SeekBar sb) {
                userSeeking = false;
                Object mc = VortexGramAudioPlayer.getMediaController();
                Object msg = VortexGramAudioPlayer.getPlayingMessageObject(mc);
                if (msg == null) return;
                VortexGramAudioPlayer.TrackMeta meta = VortexGramAudioPlayer.extractTrackMeta(msg);
                long durMs = Math.max(1000L, meta.durationSec * 1000L);
                long posMs = (long) ((sb.getProgress() / 1000f) * durMs);
                VortexGramAudioPlayer.seekToTimestampMs(VortexLockPlayerActivity.this, posMs, meta.durationSec);
                VortexGramLogManager.i(VortexLockPlayerActivity.this, TAG + "action=seek posMs=" + posMs);
            }
        });
        LinearLayout.LayoutParams seekLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        );
        seekLp.topMargin = dp(10);
        content.addView(seekBar, seekLp);

        // Timestamps row
        LinearLayout timeRow = new LinearLayout(this);
        timeRow.setOrientation(LinearLayout.HORIZONTAL);
        timeCurrentView = new TextView(this);
        timeCurrentView.setTextColor(0xB3FFFFFF);
        timeCurrentView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        timeCurrentView.setText("0:00");
        timeTotalView = new TextView(this);
        timeTotalView.setTextColor(0xB3FFFFFF);
        timeTotalView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        timeTotalView.setText("0:00");
        timeRow.addView(timeCurrentView, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        timeRow.addView(timeTotalView, new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ));
        content.addView(timeRow, new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ));

        // Main transport controls (Prev | Play/Pause | Next)
        LinearLayout controlsRow = new LinearLayout(this);
        controlsRow.setOrientation(LinearLayout.HORIZONTAL);
        controlsRow.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams controlsLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        );
        controlsLp.topMargin = dp(20);

        ImageView prevBtn = new ImageView(this);
        prevBtn.setImageResource(android.R.drawable.ic_media_previous);
        prevBtn.setColorFilter(Color.WHITE);
        prevBtn.setPadding(dp(12), dp(12), dp(12), dp(12));
        prevBtn.setBackground(makeCircleBg(0x1FFFFFFF));
        prevBtn.setOnClickListener(v -> {
            VortexGramLogManager.i(this, TAG + "action=prev");
            VortexGramAudioPlayer.skipTrack(this, false, true);
            handler.postDelayed(this::updateUiState, 180L);
        });
        controlsRow.addView(prevBtn, new LinearLayout.LayoutParams(dp(56), dp(56)));

        playPauseBtn = new ImageView(this);
        playPauseBtn.setImageResource(android.R.drawable.ic_media_pause);
        playPauseBtn.setColorFilter(0xFF0A0F18);
        playPauseBtn.setPadding(dp(20), dp(20), dp(20), dp(20));
        playPauseBtn.setBackground(makeCircleBg(Color.WHITE));
        playPauseBtn.setOnClickListener(v -> {
            VortexGramLogManager.i(this, TAG + "action=toggle_play_pause");
            VortexGramAudioPlayer.togglePlayPause(this);
            handler.postDelayed(this::updateUiState, 120L);
        });
        LinearLayout.LayoutParams ppLp = new LinearLayout.LayoutParams(dp(76), dp(76));
        ppLp.leftMargin = dp(28);
        ppLp.rightMargin = dp(28);
        controlsRow.addView(playPauseBtn, ppLp);

        ImageView nextBtn = new ImageView(this);
        nextBtn.setImageResource(android.R.drawable.ic_media_next);
        nextBtn.setColorFilter(Color.WHITE);
        nextBtn.setPadding(dp(12), dp(12), dp(12), dp(12));
        nextBtn.setBackground(makeCircleBg(0x1FFFFFFF));
        nextBtn.setOnClickListener(v -> {
            VortexGramLogManager.i(this, TAG + "action=next");
            VortexGramAudioPlayer.skipTrack(this, true, false);
            handler.postDelayed(this::updateUiState, 180L);
        });
        controlsRow.addView(nextBtn, new LinearLayout.LayoutParams(dp(56), dp(56)));
        content.addView(controlsRow, controlsLp);

        // Flexible spacer below controls
        content.addView(new View(this), new LinearLayout.LayoutParams(1, 0, 1f));

        // Open app button
        TextView openBtn = new TextView(this);
        openBtn.setText(VortexGramLocales.t(this, "lockscreen_player_open_app"));
        openBtn.setTextColor(Color.WHITE);
        openBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        openBtn.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        openBtn.setPadding(dp(20), dp(10), dp(20), dp(10));
        openBtn.setBackground(makeRoundedBg(0x28FFFFFF, dp(22)));
        openBtn.setOnClickListener(v -> requestUnlockAndOpenApp());
        content.addView(openBtn, new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ));

        TextView swipeHint = new TextView(this);
        swipeHint.setText(VortexGramLocales.t(this, "lockscreen_player_swipe_hint"));
        swipeHint.setTextColor(0x80FFFFFF);
        swipeHint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        swipeHint.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams hintLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        );
        hintLp.topMargin = dp(10);
        content.addView(swipeHint, hintLp);

        attachVerticalDismissGesture(rootLayout);
        rootLayout.addView(content, new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
        ));
        setContentView(rootLayout);
    }

    private void attachCoverSwipeListener(View target) {
        final float[] downX = new float[1];
        target.setOnTouchListener((v, ev) -> {
            if (ev.getAction() == MotionEvent.ACTION_DOWN) {
                downX[0] = ev.getX();
                return true;
            }
            if (ev.getAction() == MotionEvent.ACTION_UP) {
                float dx = ev.getX() - downX[0];
                if (Math.abs(dx) > dp(52)) {
                    boolean next = dx < 0;
                    VortexGramLogManager.i(this, TAG + "action=swipe_" + (next ? "next" : "prev"));
                    VortexGramAudioPlayer.skipTrack(this, next, !next);
                    handler.postDelayed(this::updateUiState, 180L);
                }
                return true;
            }
            return false;
        });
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
        if (playing != lastPlayingState) {
            lastPlayingState = playing;
            playPauseBtn.setImageResource(playing
                ? android.R.drawable.ic_media_pause
                : android.R.drawable.ic_media_play);
            float scale = playing ? 1f : 0.94f;
            coverCard.animate().scaleX(scale).scaleY(scale).setDuration(220L).start();
        }

        if (!meta.trackKey.equals(lastTrackKey)) {
            lastTrackKey = meta.trackKey;
            titleView.setText(!meta.cleanTitle.isEmpty() ? meta.cleanTitle : meta.rawTitle);
            artistView.setText(!meta.cleanArtist.isEmpty() ? meta.cleanArtist : meta.rawArtist);
            lastCoverBmp = null;
            VortexGramLogManager.i(this, TAG + "track_changed key=" + meta.trackKey);
        }

        Bitmap cover = VortexGramAudioPlayer.getCurrentCoverBitmap();
        if (cover != null && !cover.isRecycled() && cover != lastCoverBmp) {
            lastCoverBmp = cover;
            coverView.setColorFilter(null);
            coverView.setImageBitmap(cover);
            int accent = sampleAccentColor(cover);
            lastAccentColor = accent;
            applyAmbientBackground(accent);
        }

        long posMs = VortexGramAudioPlayer.getCurrentPositionMs(mc, msgObj);
        long durMs = Math.max(0L, meta.durationSec * 1000L);
        if (posMs < 0L) posMs = 0L;
        if (!userSeeking && durMs > 0L) {
            int p = (int) Math.max(0L, Math.min(1000L, (posMs * 1000L) / durMs));
            seekBar.setProgress(p);
            timeCurrentView.setText(formatTime(posMs));
        }
        timeTotalView.setText(formatTime(durMs));

        String lyric = VortexGramAudioPlayer.getCachedActiveLyricLine(this, msgObj, posMs);
        if (lyric != null && !lyric.isEmpty()) {
            if (!lyric.equals(lyricView.getText().toString())) {
                lyricView.setText(lyric);
            }
            lyricView.setVisibility(View.VISIBLE);
        } else {
            lyricView.setVisibility(View.INVISIBLE);
        }
    }

    private int sampleAccentColor(Bitmap bmp) {
        try {
            int w = bmp.getWidth();
            int h = bmp.getHeight();
            if (w <= 0 || h <= 0) return 0xFF1A2538;
            int stepX = Math.max(1, w / 8);
            int stepY = Math.max(1, h / 8);
            long r = 0, g = 0, b = 0, count = 0;
            for (int y = stepY / 2; y < h; y += stepY) {
                for (int x = stepX / 2; x < w; x += stepX) {
                    int px = bmp.getPixel(x, y);
                    r += Color.red(px);
                    g += Color.green(px);
                    b += Color.blue(px);
                    count++;
                }
            }
            if (count == 0) return 0xFF1A2538;
            int ar = (int) Math.min(140, (r / count) * 0.55f);
            int ag = (int) Math.min(140, (g / count) * 0.55f);
            int ab = (int) Math.min(165, (b / count) * 0.62f);
            return Color.rgb(ar, ag, ab);
        } catch (Throwable ignored) {
            return 0xFF1A2538;
        }
    }

    private void applyAmbientBackground(int accent) {
        int mid = blendColor(accent, 0xFF0A0D14, 0.58f);
        GradientDrawable gd = new GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            new int[]{accent, mid, 0xFF05070B}
        );
        ambientBg.setBackground(gd);
    }

    private static int blendColor(int c1, int c2, float ratio) {
        float inv = 1f - ratio;
        int r = (int) (Color.red(c1) * inv + Color.red(c2) * ratio);
        int g = (int) (Color.green(c1) * inv + Color.green(c2) * ratio);
        int b = (int) (Color.blue(c1) * inv + Color.blue(c2) * ratio);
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

    private GradientDrawable makeRoundedBg(int color, int radiusPx) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE);
        d.setCornerRadius(radiusPx);
        d.setColor(color);
        return d;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
