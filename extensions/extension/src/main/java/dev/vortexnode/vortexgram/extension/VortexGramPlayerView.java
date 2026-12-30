package dev.vortexnode.vortexgram.extension;

import android.Manifest;
import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.media.audiofx.Visualizer;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.SystemClock;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.view.animation.PathInterpolator;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Full-screen Vortex Player (Stage 4.1 Step 2 - Rev 2):
 *  - Clean Spotify / YouTube Music / Apple Music inspired layout with zero duplicate controls
 *  - Header: Queue position ("Queue · X / Y") + clickable audio quality badge (MP3 · 320 kbps / FLAC)
 *  - Borderless cover art with live radial ambient glow, breathing pause animation, swipe-skip,
 *    and double-tap left/right -10s / +10s seek with flash feedback
 *  - Material 3 Expressive animated wavy SeekBar (flowing wave when playing, straight line when paused)
 *  - Live Repeat/Shuffle states, symmetric 1x speed control, live Add/In-Profile icon
 *  - 4 clean vertical bottom dock slots (Timer | Lyrics | Equalizer | Queue) + swipe-up for Queue
 *  - Synced LRCLIB lyrics (+750ms lead, tap-to-seek, long-press instant 1-tap sync, bilingual NMT)
 *  - Built-in 5-band Dark Glass Equalizer + Bass Boost + 6 presets + System Equalizer / Dolby Atmos.
 */
public final class VortexGramPlayerView extends FrameLayout {

    private static final String TAG_VORTEX_PLAYER = "vg_vortex_player_root";
    static final int DEFAULT_TOP_COLOR = 0xFF1C2538;
    static final int DEFAULT_MID_COLOR = 0xFF111622;
    static final int DEFAULT_BOT_COLOR = 0xFF0A0C12;
    static final int DEFAULT_ACCENT_COLOR = 0xFF4DA6FF;

    private final Context ctx;
    private final WeakReference<Object> alertRef;
    private final WeakReference<Dialog> dialogRef;

    // Saved window bar state for clean restore on dismiss
    private int savedSystemBarsAppearance = -1;
    private int savedSystemUiVis = -1;
    private int savedStatusBarColor = Color.TRANSPARENT;
    private int savedNavBarColor = Color.TRANSPARENT;

    // Root & live animated ambient mesh background
    private final LiveAmbientBackgroundView liveAmbientBg;
    private final FullBleedCoverView fullBleedCoverView;
    private final LinearLayout contentCol;
    private int currentAccentColor = DEFAULT_ACCENT_COLOR;

    // Top bar (source + quality badge)
    private final TextView headerSourceTv;
    private final FrameLayout headerQualityHitBox;
    private final TextView headerQualityTv;

    // Center stage
    private final FrameLayout stageHost;
    private final FrameLayout coverStage;
    private final AmbientGlowView coverGlowView;
    private final FrameLayout coverCard;
    private final ImageView coverImage;
    private final FrameLayout coverPlaceholder;
    private final DoubleTapSeekOverlayView seekOverlayView;
    private final LinearLayout lyricsStage;

    // Inline lyrics UI
    private final ImageView lyrTranslateBtn;
    private final ImageView lyrSearchBtn;
    private final ImageView lyrCopyBtn;
    private final LinearLayout lyrOffsetRow;
    private final TextView lyrMinusBtn;
    private final TextView lyrOffsetValTv;
    private final TextView lyrPlusBtn;
    private final ProgressBar lyrLoadingPb;
    private final ScrollView lyrScrollView;
    private final LinearLayout lyrLinesContainer;

    // Track info & wavy seekbar
    private final TextView titleTv;
    private final TextView artistTv;
    private final ImageView profileBtn;
    private final ImageView bookmarkBtn;
    private final OneUi9CometSeekBar seekBar;
    private final LinearLayout timeRow;
    private final TextView curTimeTv;
    private final TextView abStatusChip;
    private final TextView durTimeTv;

    // Transport & 4-slot vertical bottom dock
    private final ImageView repeatBtn;
    private final FrameLayout playPauseBtn;
    private final ImageView playPauseIcon;
    private final TextView speedBtn;
    private final LinearLayout sleepDockBtn;
    private final ImageView sleepDockIcon;
    private final TextView sleepDockText;
    private final LinearLayout lyricsDockBtn;
    private final ImageView lyricsDockIcon;
    private final TextView lyricsDockText;
    private final View lyricsDockDot;
    private final LinearLayout eqDockBtn;
    private final ImageView eqDockIcon;
    private final TextView eqDockText;
    private final LinearLayout queueDockBtn;

    // Live state
    private boolean lyricsMode = false;
    private boolean isDraggingSeek = false;
    private boolean lastPausedState = false;
    private boolean lastSleepActiveState = false;
    private boolean coverScaleInitialized = false;
    private int lastRepeatVisualState = -1;
    private boolean lastHighQualityTier = false;
    private final Runnable sleepTimerListener = this::updateSleepDockButton;
    private final Runnable abStateListener = this::syncAbAndBookmarksUi;
    private int lastBookmarkCount = -1;
    private String lastTrackKey = "";
    private int lastTrackDurSec = 0;
    private int lastCoverHash = 0;
    private Bitmap lastCoverBmp = null;
    private long manualLyricsScrollUntil = 0L;
    private float dragStartX = 0f;
    private float dragStartY = 0f;
    private float dockDragStartY = 0f;
    private int dragAxis = 0; // 0=none, 1=vertical(dismiss), 2=horizontal(skip)
    private long lastCoverTapTime = 0L;
    private float lastCoverTapX = 0f;
    private long lastAccumSeekTime = 0L;
    private int lastAccumSeekDir = 0;
    private int accumSeekSeconds = 0;
    private boolean attached = true;
    private int lastTopInset = 0;
    private boolean fullBleedEnabled = false;
    private float fullBleedProgress = 0f;
    private boolean hasActiveCover = false;
    private ValueAnimator fullBleedAnimator = null;
    private final RectF coverMorphStartRect = new RectF();
    private final Runnable pendingSingleTapRunnable = this::toggleFullBleedCover;

    // Active inline lyrics state
    private String loadedLyricsTrackKey = "";
    private String loadedInitialArtist = "";
    private String loadedInitialTitle = "";
    private VortexGramAudioPlayer.LyricsResult activeLyricsRes = null;
    private List<VortexGramAudioPlayer.LrcLine> activeSyncedLines = null;
    private final List<LinearLayout> activeLineBoxes = new ArrayList<>();
    private final List<TextView> activeOrigViews = new ArrayList<>();
    private final List<TextView> activeTransViews = new ArrayList<>();
    private final List<String> activeOrigTexts = new ArrayList<>();
    private int lastActiveLrcIdx = -1;
    private boolean translationOn = false;
    private boolean translatingNow = false;
    private String currentCopyText = "";

    private final Runnable uiTicker = new Runnable() {
        @Override
        public void run() {
            if (!attached) return;
            refreshLiveState();
            VortexGramAudioPlayer.mainHandler.postDelayed(this, lyricsMode ? 100L : 200L);
        }
    };

    public static void attach(final Object alertObj, final Context ctx) {
        if (!(alertObj instanceof Dialog) || ctx == null) return;
        final Dialog dialog = (Dialog) alertObj;
        final AtomicBoolean mounted = new AtomicBoolean(false);

        final Runnable mountTask = () -> {
            if (!mounted.compareAndSet(false, true)) return;
            try {
                Window w = dialog.getWindow();
                if (w == null) {
                    VortexGramLogManager.w(ctx, "[VortexPlayer] attach skipped: window is null");
                    return;
                }
                View contentView = w.findViewById(android.R.id.content);
                if (!(contentView instanceof ViewGroup)) {
                    contentView = w.getDecorView();
                }
                if (!(contentView instanceof ViewGroup)) {
                    VortexGramLogManager.w(ctx, "[VortexPlayer] attach skipped: root ViewGroup not found");
                    return;
                }
                final ViewGroup rootGroup = (ViewGroup) contentView;
                View existing = rootGroup.findViewWithTag(TAG_VORTEX_PLAYER);
                if (existing != null) {
                    rootGroup.removeView(existing);
                }

                VortexGramAudioPlayer.ensureEqApplied(ctx);

                final VortexGramPlayerView playerView = new VortexGramPlayerView(ctx, alertObj, dialog);
                playerView.setTag(TAG_VORTEX_PLAYER);
                playerView.applyDarkSystemBars(w);

                FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                );
                rootGroup.addView(playerView, lp);
                if (Build.VERSION.SDK_INT >= 20) {
                    playerView.requestApplyInsets();
                }

                // Subtle Spotify-style entrance transition
                float enterShift = playerView.dp(24);
                playerView.setAlpha(0f);
                playerView.setTranslationY(enterShift);
                playerView.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setDuration(210L)
                    .start();

                int screenW = ctx.getResources().getDisplayMetrics().widthPixels;
                int screenH = ctx.getResources().getDisplayMetrics().heightPixels;
                int qSize = VortexGramAudioPlayer.getPlaylist().size();
                float spd = VortexGramAudioPlayer.getPlaybackSpeed();
                boolean hasCover = VortexGramAudioPlayer.getAlertCoverBitmap(alertObj) != null;
                VortexGramLogManager.i(ctx, "[VortexPlayer] attached mode=vortex_player parent="
                    + rootGroup.getClass().getSimpleName() + " children=" + rootGroup.getChildCount()
                    + " showing=" + dialog.isShowing() + " screen=" + screenW + "x" + screenH
                    + " cover=" + hasCover + " queue=" + qSize + " speed=" + spd
                    + "x eq=" + VortexGramAudioPlayer.isEqEnabled(ctx)
                    + " bridge=" + VortexGramAudioPlayer.getBridgeStatus());

                // Verification log after first layout pass
                VortexGramAudioPlayer.mainHandler.postDelayed(() -> {
                    try {
                        Bitmap cb = VortexGramAudioPlayer.getAlertCoverBitmap(alertObj);
                        VortexGramLogManager.i(ctx, "[VortexPlayer] layout_check size="
                            + playerView.getWidth() + "x" + playerView.getHeight()
                            + " vis=" + playerView.getVisibility()
                            + " attached=" + playerView.isAttachedToWindow()
                            + " parentChildren=" + rootGroup.getChildCount()
                            + " cover=" + (cb != null ? (cb.getWidth() + "x" + cb.getHeight()) : "none"));
                    } catch (Throwable ignored) {}
                }, 350L);
            } catch (Throwable t) {
                VortexGramLogManager.e(ctx, "[VortexPlayer] attach failed", t);
            }
        };

        // Wait until BottomSheet.onCreate() -> setContentView(container) finishes
        View anchor = null;
        View[] btns = VortexGramAudioPlayer.getAlertButtons(alertObj);
        if (btns != null) {
            for (View b : btns) {
                if (b != null) {
                    anchor = b;
                    break;
                }
            }
        }

        if (anchor != null) {
            if (anchor.isAttachedToWindow() && dialog.isShowing()) {
                anchor.post(mountTask);
            } else {
                final View finalAnchor = anchor;
                finalAnchor.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                    @Override
                    public void onViewAttachedToWindow(View v) {
                        v.removeOnAttachStateChangeListener(this);
                        v.post(mountTask);
                    }

                    @Override
                    public void onViewDetachedFromWindow(View v) {
                        v.removeOnAttachStateChangeListener(this);
                    }
                });
            }
        }

        final int[] attempts = {0};
        final Runnable pollFallback = new Runnable() {
            @Override
            public void run() {
                if (mounted.get()) return;
                if (dialog.isShowing()) {
                    mountTask.run();
                    return;
                }
                if (attempts[0]++ < 20) {
                    VortexGramAudioPlayer.mainHandler.postDelayed(this, 35L);
                }
            }
        };
        VortexGramAudioPlayer.mainHandler.postDelayed(pollFallback, 50L);
    }

    private void applyDarkSystemBars(Window w) {
        if (w == null) return;
        try {
            if (Build.VERSION.SDK_INT >= 21) {
                savedStatusBarColor = w.getStatusBarColor();
                savedNavBarColor = w.getNavigationBarColor();
                w.setStatusBarColor(Color.TRANSPARENT);
                w.setNavigationBarColor(Color.TRANSPARENT);
            }
            if (Build.VERSION.SDK_INT >= 30) {
                WindowInsetsController ic = w.getInsetsController();
                if (ic != null) {
                    savedSystemBarsAppearance = ic.getSystemBarsAppearance();
                    ic.setSystemBarsAppearance(0,
                        WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                            | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
                }
            } else if (Build.VERSION.SDK_INT >= 23) {
                View decor = w.getDecorView();
                savedSystemUiVis = decor.getSystemUiVisibility();
                int flags = savedSystemUiVis & ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                if (Build.VERSION.SDK_INT >= 26) {
                    flags &= ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                }
                decor.setSystemUiVisibility(flags);
            }
        } catch (Throwable ignored) {}
    }

    private void restoreSystemBars() {
        try {
            Dialog d = dialogRef.get();
            if (d == null) return;
            Window w = d.getWindow();
            if (w == null) return;
            if (Build.VERSION.SDK_INT >= 21) {
                w.setStatusBarColor(savedStatusBarColor);
                w.setNavigationBarColor(savedNavBarColor);
            }
            if (Build.VERSION.SDK_INT >= 30 && savedSystemBarsAppearance >= 0) {
                WindowInsetsController ic = w.getInsetsController();
                if (ic != null) {
                    ic.setSystemBarsAppearance(savedSystemBarsAppearance,
                        WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                            | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
                }
            } else if (Build.VERSION.SDK_INT >= 23 && savedSystemUiVis >= 0) {
                w.getDecorView().setSystemUiVisibility(savedSystemUiVis);
            }
        } catch (Throwable ignored) {}
    }

    private VortexGramAudioPlayer.SheetPalette currentDarkPalette() {
        return VortexGramAudioPlayer.SheetPalette.vortexDark(currentAccentColor);
    }

    private VortexGramPlayerView(Context ctx, Object alertObj, Dialog dialog) {
        super(ctx);
        this.ctx = ctx;
        this.alertRef = new WeakReference<>(alertObj);
        this.dialogRef = new WeakReference<>(dialog);

        setClickable(true);
        setFocusable(true);
        setBackgroundColor(DEFAULT_BOT_COLOR);

        liveAmbientBg = new LiveAmbientBackgroundView(ctx);
        addView(liveAmbientBg, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ));

        fullBleedEnabled = VortexGramPrefs.isPlayerCoverFullBleed(ctx);
        fullBleedCoverView = new FullBleedCoverView(ctx);
        fullBleedCoverView.setVisibility(View.GONE);
        int initScreenH = ctx.getResources().getDisplayMetrics().heightPixels;
        addView(fullBleedCoverView, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            Math.max(dp(320), (int) (initScreenH * 0.56f))
        ));

        setClipChildren(false);
        contentCol = new LinearLayout(ctx);
        contentCol.setOrientation(LinearLayout.VERTICAL);
        contentCol.setClipChildren(false);
        int initTopInset = getResourceBarHeight("status_bar_height");
        int initBotInset = getResourceBarHeight("navigation_bar_height");
        lastTopInset = initTopInset;
        fullBleedCoverView.setTopScrimHeight(initTopInset + dp(104));
        contentCol.setPadding(dp(22), dp(8) + initTopInset, dp(22), dp(12) + initBotInset);
        addView(contentCol, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ));

        if (Build.VERSION.SDK_INT >= 20) {
            setOnApplyWindowInsetsListener((v, insets) -> {
                int topInset = 0;
                int bottomInset = 0;
                if (Build.VERSION.SDK_INT >= 30) {
                    topInset = insets.getInsets(WindowInsets.Type.statusBars()).top;
                    bottomInset = insets.getInsets(WindowInsets.Type.navigationBars()).bottom;
                } else {
                    topInset = insets.getSystemWindowInsetTop();
                    bottomInset = insets.getSystemWindowInsetBottom();
                }
                if (topInset <= 0) topInset = getResourceBarHeight("status_bar_height");
                if (bottomInset <= 0) bottomInset = getResourceBarHeight("navigation_bar_height");
                lastTopInset = topInset;
                fullBleedCoverView.setTopScrimHeight(topInset + dp(104));
                contentCol.setPadding(dp(22), dp(8) + topInset, dp(22), dp(12) + bottomInset);
                post(this::syncFullBleedGeometry);
                return insets;
            });
        }

        // ---------------------------------------------------------------------
        // 1. Top Header Bar: [v] | Queue Pos + Codec/Bitrate Badge | [:]
        // ---------------------------------------------------------------------
        LinearLayout header = new LinearLayout(ctx);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams hdrLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(56));
        contentCol.addView(header, hdrLp);

        ImageView dismissBtn = buildCleanIconBtn(createChevronDownIcon(0xEEFFFFFF), 10);
        dismissBtn.setOnClickListener(v -> dismissPlayer("header_btn"));
        header.addView(dismissBtn, new LinearLayout.LayoutParams(dp(40), dp(40)));

        LinearLayout centerInfo = new LinearLayout(ctx);
        centerInfo.setOrientation(LinearLayout.VERTICAL);
        centerInfo.setGravity(Gravity.CENTER);
        header.addView(centerInfo, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        headerSourceTv = new TextView(ctx);
        headerSourceTv.setText(VortexGramLocales.t(ctx, "audio_player_queue").toUpperCase(Locale.getDefault()));
        headerSourceTv.setTextColor(0x99FFFFFF);
        headerSourceTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        headerSourceTv.setTypeface(Typeface.DEFAULT_BOLD);
        headerSourceTv.setLetterSpacing(0.08f);
        headerSourceTv.setSingleLine(true);
        headerSourceTv.setGravity(Gravity.CENTER);
        centerInfo.addView(headerSourceTv);

        headerQualityHitBox = new FrameLayout(ctx);
        headerQualityHitBox.setPadding(dp(12), dp(4), dp(12), dp(4));
        headerQualityHitBox.setVisibility(View.GONE);
        headerQualityHitBox.setClickable(true);
        headerQualityHitBox.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            showEqualizerSheet();
        });

        headerQualityTv = new TextView(ctx);
        headerQualityTv.setTextColor(0xE8FFFFFF);
        headerQualityTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        headerQualityTv.setTypeface(Typeface.DEFAULT_BOLD);
        headerQualityTv.setLetterSpacing(0.03f);
        headerQualityTv.setSingleLine(true);
        headerQualityTv.setGravity(Gravity.CENTER);
        headerQualityTv.setPadding(dp(11), dp(3), dp(11), dp(3));
        headerQualityTv.setBackground(VortexGramAudioPlayer.createRippleDrawable(ctx, 0x24FFFFFF, 0x3CFFFFFF, 11));
        headerQualityHitBox.addView(headerQualityTv, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        LinearLayout.LayoutParams hqLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hqLp.topMargin = dp(1);
        centerInfo.addView(headerQualityHitBox, hqLp);

        ImageView menuBtn = buildCleanIconBtn(createMoreDotsIcon(0xEEFFFFFF), 10);
        menuBtn.setOnClickListener(v -> {
            VortexGramLogManager.i(ctx, "[VortexPlayer] transport=vortex_menu");
            showVortexMenuSheet();
        });
        header.addView(menuBtn, new LinearLayout.LayoutParams(dp(40), dp(40)));

        attachSwipeGestures(header, false);

        // ---------------------------------------------------------------------
        // 2. Center Stage (weight=1f): Cover + Ambient Glow <-> Synced Lyrics
        // ---------------------------------------------------------------------
        stageHost = new FrameLayout(ctx);
        stageHost.setClipChildren(false);
        stageHost.setClipToPadding(false);
        LinearLayout.LayoutParams stageLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        stageLp.topMargin = dp(4);
        stageLp.bottomMargin = dp(10);
        contentCol.addView(stageHost, stageLp);

        // 2a. Cover Stage
        coverStage = new FrameLayout(ctx);
        coverStage.setClipChildren(false);
        coverStage.setClipToPadding(false);
        attachSwipeGestures(coverStage, true);
        stageHost.addView(coverStage, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        int screenW = ctx.getResources().getDisplayMetrics().widthPixels;
        int screenH = ctx.getResources().getDisplayMetrics().heightPixels;
        int coverSide = Math.min(screenW - dp(44), (int) (screenH * 0.42f));
        coverSide = Math.max(dp(220), Math.min(coverSide, dp(364)));

        // Soft colored ambient glow behind cover art (Apple Music / Metrolist effect)
        coverGlowView = new AmbientGlowView(ctx);
        coverGlowView.setGlowColor(currentAccentColor);
        int glowSize = coverSide + dp(68);
        coverStage.addView(coverGlowView, new FrameLayout.LayoutParams(glowSize, glowSize, Gravity.CENTER));

        coverCard = new FrameLayout(ctx);
        if (Build.VERSION.SDK_INT >= 21) {
            coverCard.setElevation(dp(6));
            if (Build.VERSION.SDK_INT >= 28) {
                coverCard.setOutlineAmbientShadowColor(0x33000000);
                coverCard.setOutlineSpotShadowColor(0x4D000000);
            }
            coverCard.setOutlineProvider(new ViewOutlineProvider() {
                @Override
                public void getOutline(View view, Outline outline) {
                    outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dp(18));
                }
            });
            coverCard.setClipToOutline(true);
        }
        coverStage.addView(coverCard, new FrameLayout.LayoutParams(coverSide, coverSide, Gravity.CENTER));

        coverPlaceholder = new FrameLayout(ctx);
        GradientDrawable phBg = new GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            new int[] { 0xFF283347, 0xFF171D2A }
        );
        coverPlaceholder.setBackground(phBg);
        ImageView phNote = new ImageView(ctx);
        phNote.setImageDrawable(createMusicNoteIcon(0x66FFFFFF));
        phNote.setScaleType(ImageView.ScaleType.FIT_CENTER);
        coverPlaceholder.addView(phNote, new FrameLayout.LayoutParams(dp(64), dp(64), Gravity.CENTER));
        coverCard.addView(coverPlaceholder, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        coverImage = new ImageView(ctx);
        coverImage.setScaleType(ImageView.ScaleType.CENTER_CROP);
        coverImage.setVisibility(View.GONE);
        coverCard.addView(coverImage, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Modern YouTube / Apple style double-tap arc ripple overlay (visible in both card & full-bleed modes)
        seekOverlayView = new DoubleTapSeekOverlayView(ctx);
        coverStage.addView(seekOverlayView, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // 2b. Inline Synced Lyrics Stage (Apple Music / Spotify Lyrics style)
        lyricsStage = new LinearLayout(ctx);
        lyricsStage.setOrientation(LinearLayout.VERTICAL);
        lyricsStage.setVisibility(View.GONE);
        stageHost.addView(lyricsStage, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout lyrTools = new LinearLayout(ctx);
        lyrTools.setOrientation(LinearLayout.HORIZONTAL);
        lyrTools.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams ltLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(38));
        ltLp.bottomMargin = dp(6);
        lyricsStage.addView(lyrTools, ltLp);

        lyrTranslateBtn = buildRoundToolBtn(VortexGramAudioPlayer.createTranslateIcon(ctx, 0xEEFFFFFF));
        lyrTranslateBtn.setVisibility(View.GONE);
        LinearLayout.LayoutParams trLp = new LinearLayout.LayoutParams(dp(34), dp(34));
        trLp.rightMargin = dp(6);
        lyrTools.addView(lyrTranslateBtn, trLp);

        lyrSearchBtn = buildRoundToolBtn(VortexGramAudioPlayer.createSearchIcon(ctx, 0xEEFFFFFF));
        LinearLayout.LayoutParams srLp = new LinearLayout.LayoutParams(dp(34), dp(34));
        srLp.rightMargin = dp(6);
        lyrTools.addView(lyrSearchBtn, srLp);

        lyrCopyBtn = buildRoundToolBtn(VortexGramAudioPlayer.createCopyIcon(ctx, 0xEEFFFFFF));
        lyrCopyBtn.setVisibility(View.GONE);
        lyrCopyBtn.setOnClickListener(v -> {
            if (currentCopyText.isEmpty()) return;
            try {
                ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null) {
                    cm.setPrimaryClip(ClipData.newPlainText("Lyrics", currentCopyText));
                    Toast.makeText(ctx, VortexGramLocales.t(ctx, "audio_lyrics_copied"), Toast.LENGTH_SHORT).show();
                }
            } catch (Throwable ignored) {}
        });
        lyrTools.addView(lyrCopyBtn, new LinearLayout.LayoutParams(dp(34), dp(34)));

        lyrTools.addView(new View(ctx), new LinearLayout.LayoutParams(0, 1, 1f));

        lyrOffsetRow = new LinearLayout(ctx);
        lyrOffsetRow.setOrientation(LinearLayout.HORIZONTAL);
        lyrOffsetRow.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable offCapBg = new GradientDrawable();
        offCapBg.setColor(0x1EFFFFFF);
        offCapBg.setCornerRadius(dp(16));
        lyrOffsetRow.setBackground(offCapBg);
        lyrOffsetRow.setPadding(dp(4), dp(2), dp(4), dp(2));
        lyrOffsetRow.setVisibility(View.GONE);

        lyrMinusBtn = buildOffsetTap("-0.5s");
        lyrOffsetValTv = new TextView(ctx);
        lyrOffsetValTv.setTextColor(0xD8FFFFFF);
        lyrOffsetValTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        lyrOffsetValTv.setTypeface(Typeface.DEFAULT_BOLD);
        lyrOffsetValTv.setGravity(Gravity.CENTER);
        lyrOffsetValTv.setPadding(dp(6), 0, dp(6), 0);
        lyrPlusBtn = buildOffsetTap("+0.5s");

        lyrOffsetRow.addView(lyrMinusBtn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(28)));
        lyrOffsetRow.addView(lyrOffsetValTv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(28)));
        lyrOffsetRow.addView(lyrPlusBtn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(28)));
        lyrTools.addView(lyrOffsetRow, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        lyrSearchBtn.setOnClickListener(v -> VortexGramAudioPlayer.showManualLyricsSearchDialog(
            ctx, loadedInitialArtist, loadedInitialTitle,
            picked -> {
                VortexGramAudioPlayer.netExecutor.execute(() ->
                    VortexGramAudioPlayer.saveLyricsCache(ctx, loadedInitialArtist, loadedInitialTitle, picked));
                renderInlineLyrics(picked, null);
            },
            currentDarkPalette()
        ));

        FrameLayout lyrBody = new FrameLayout(ctx);
        LinearLayout.LayoutParams lyrBodyLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        lyrBodyLp.bottomMargin = dp(12);
        lyricsStage.addView(lyrBody, lyrBodyLp);

        lyrLoadingPb = new ProgressBar(ctx);
        lyrLoadingPb.setVisibility(View.GONE);
        lyrBody.addView(lyrLoadingPb, new FrameLayout.LayoutParams(dp(34), dp(34), Gravity.CENTER));

        lyrScrollView = new ScrollView(ctx);
        lyrScrollView.setVerticalScrollBarEnabled(false);
        lyrScrollView.setVerticalFadingEdgeEnabled(true);
        lyrScrollView.setFadingEdgeLength(dp(46));
        lyrScrollView.setOnTouchListener((v, ev) -> {
            manualLyricsScrollUntil = SystemClock.elapsedRealtime() + 4500L;
            return false;
        });

        lyrLinesContainer = new LinearLayout(ctx);
        lyrLinesContainer.setOrientation(LinearLayout.VERTICAL);
        lyrLinesContainer.setPadding(dp(2), dp(14), dp(2), dp(84));
        lyrScrollView.addView(lyrLinesContainer, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        lyrBody.addView(lyrScrollView, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // ---------------------------------------------------------------------
        // 3. Track Info Block: Full-Width Marquee Title + Artist Row with Profile Icon
        // ---------------------------------------------------------------------
        LinearLayout infoCol = new LinearLayout(ctx);
        infoCol.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams infoLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        infoLp.bottomMargin = dp(6);
        contentCol.addView(infoCol, infoLp);

        titleTv = new TextView(ctx);
        titleTv.setTextColor(0xFFFFFFFF);
        titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 21f);
        titleTv.setTypeface(Typeface.DEFAULT_BOLD);
        titleTv.setSingleLine(true);
        titleTv.setEllipsize(TextUtils.TruncateAt.MARQUEE);
        titleTv.setMarqueeRepeatLimit(-1);
        titleTv.setHorizontalFadingEdgeEnabled(true);
        titleTv.setFadingEdgeLength(dp(22));
        titleTv.setSelected(true);
        infoCol.addView(titleTv, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout artistRow = new LinearLayout(ctx);
        artistRow.setOrientation(LinearLayout.HORIZONTAL);
        artistRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams artRowLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        artRowLp.topMargin = dp(1);
        infoCol.addView(artistRow, artRowLp);

        artistTv = new TextView(ctx);
        artistTv.setTextColor(0xB3FFFFFF);
        artistTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        artistTv.setSingleLine(true);
        artistTv.setEllipsize(TextUtils.TruncateAt.END);
        artistRow.addView(artistTv, new LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        profileBtn = buildCleanIconBtn(VortexGramAudioPlayer.createProfileMusicIcon(ctx, 0xB8FFFFFF), 5);
        profileBtn.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            triggerProfileToggle();
        });
        LinearLayout.LayoutParams profLp = new LinearLayout.LayoutParams(dp(32), dp(32));
        profLp.leftMargin = dp(10);
        artistRow.addView(profileBtn, profLp);

        bookmarkBtn = buildCleanIconBtn(createBookmarkIcon(0xB8FFFFFF, false), 6);
        bookmarkBtn.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            showTrackBookmarksSheet();
        });
        bookmarkBtn.setOnLongClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            quickAddBookmark();
            return true;
        });
        LinearLayout.LayoutParams bmLp = new LinearLayout.LayoutParams(dp(32), dp(32));
        bmLp.leftMargin = dp(4);
        artistRow.addView(bookmarkBtn, bmLp);

        // ---------------------------------------------------------------------
        // 4. One UI 9 Comet SeekBar (Glowing Expanding Comet Wedge + Glass Thumb)
        // ---------------------------------------------------------------------
        seekBar = new OneUi9CometSeekBar(ctx);
        seekBar.setAudioReactiveEnabled(VortexGramPrefs.isAudioWaveReactive(ctx));
        seekBar.setPlaybackSpeed(VortexGramAudioPlayer.getPlaybackSpeed());
        seekBar.setOnSeekListener(new OneUi9CometSeekBar.OnSeekListener() {
            @Override
            public void onSeekStart(float fraction) {
                isDraggingSeek = true;
                curTimeTv.setTextColor(0xFFFFFFFF);
                curTimeTv.setTypeface(Typeface.DEFAULT_BOLD);
                timeRow.animate().translationY(dp(2)).setDuration(140L).start();
            }

            @Override
            public void onSeekChange(float fraction) {
                if (lastTrackDurSec > 0) {
                    long targetMs = (long) (fraction * lastTrackDurSec * 1000L);
                    curTimeTv.setText(formatTrackTime(targetMs));
                }
            }

            @Override
            public void onSeekEnd(float fraction) {
                isDraggingSeek = false;
                curTimeTv.setTextColor(0x99FFFFFF);
                curTimeTv.setTypeface(Typeface.DEFAULT);
                timeRow.animate().translationY(0f).setDuration(160L).start();
                if (lastTrackDurSec > 0) {
                    long targetMs = (long) (fraction * lastTrackDurSec * 1000L);
                    VortexGramAudioPlayer.seekToTimestampMs(ctx, targetMs, lastTrackDurSec);
                    VortexGramLogManager.i(ctx, "[VortexPlayer] seek_bar ms=" + targetMs);
                }
            }
        });
        LinearLayout.LayoutParams sbLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(48));
        sbLp.topMargin = 0;
        contentCol.addView(seekBar, sbLp);

        timeRow = new LinearLayout(ctx);
        timeRow.setOrientation(LinearLayout.HORIZONTAL);
        timeRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams timeLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        timeLp.topMargin = dp(1);
        timeLp.bottomMargin = dp(12);
        contentCol.addView(timeRow, timeLp);

        curTimeTv = new TextView(ctx);
        curTimeTv.setText("0:00");
        curTimeTv.setTextColor(0x99FFFFFF);
        curTimeTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        timeRow.addView(curTimeTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        abStatusChip = new TextView(ctx);
        abStatusChip.setTextColor(0xFFFFFFFF);
        abStatusChip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        abStatusChip.setTypeface(Typeface.DEFAULT_BOLD);
        abStatusChip.setSingleLine(true);
        abStatusChip.setGravity(Gravity.CENTER);
        abStatusChip.setPadding(dp(9), dp(2), dp(9), dp(2));
        abStatusChip.setVisibility(View.GONE);
        abStatusChip.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            showAbRepeatSheet();
        });
        abStatusChip.setOnLongClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            VortexGramAudioPlayer.clearAbRepeat(ctx, "chip_long_press", true);
            syncAbAndBookmarksUi();
            return true;
        });
        LinearLayout.LayoutParams abChipLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        abChipLp.leftMargin = dp(6);
        abChipLp.rightMargin = dp(6);
        timeRow.addView(abStatusChip, abChipLp);

        durTimeTv = new TextView(ctx);
        durTimeTv.setText("0:00");
        durTimeTv.setTextColor(0x99FFFFFF);
        durTimeTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        durTimeTv.setGravity(Gravity.END);
        timeRow.addView(durTimeTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        // ---------------------------------------------------------------------
        // 5. Symmetric Transport Row: Live Repeat | Prev | Play/Pause | Next | 1x
        // ---------------------------------------------------------------------
        LinearLayout transportRow = new LinearLayout(ctx);
        transportRow.setOrientation(LinearLayout.HORIZONTAL);
        transportRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams trRowLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(70));
        trRowLp.bottomMargin = dp(14);
        contentCol.addView(transportRow, trRowLp);

        repeatBtn = buildCleanIconBtn(createRepeatIcon(0x88FFFFFF, 0), 10);
        repeatBtn.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            VortexGramLogManager.i(ctx, "[VortexPlayer] transport=repeat_shuffle");
            triggerNativeButton(0);
            VortexGramAudioPlayer.mainHandler.postDelayed(this::syncRepeatButtonVisual, 110L);
        });
        repeatBtn.setOnLongClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            VortexGramAudioPlayer.cycleAbRepeat(ctx);
            syncAbAndBookmarksUi();
            return true;
        });
        transportRow.addView(repeatBtn, new LinearLayout.LayoutParams(dp(44), dp(44)));

        transportRow.addView(new View(ctx), new LinearLayout.LayoutParams(0, 1, 1f));

        ImageView prevBtn = buildCleanIconBtn(createSkipIcon(false, 0xF2FFFFFF), 9);
        prevBtn.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            VortexGramLogManager.i(ctx, "[VortexPlayer] transport=prev");
            VortexGramAudioPlayer.skipTrack(ctx, false, true);
            VortexGramAudioPlayer.mainHandler.postDelayed(this::refreshLiveState, 90L);
        });
        transportRow.addView(prevBtn, new LinearLayout.LayoutParams(dp(48), dp(48)));

        transportRow.addView(new View(ctx), new LinearLayout.LayoutParams(0, 1, 0.8f));

        playPauseBtn = new FrameLayout(ctx);
        playPauseBtn.setBackground(VortexGramAudioPlayer.createRippleDrawable(ctx, 0xFFFFFFFF, 0x26000000, 32));
        if (Build.VERSION.SDK_INT >= 21) {
            playPauseBtn.setElevation(dp(8));
        }
        playPauseIcon = new ImageView(ctx);
        playPauseIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        playPauseBtn.addView(playPauseIcon, new FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER));
        playPauseBtn.setOnTouchListener((v, ev) -> {
            if (ev.getActionMasked() == MotionEvent.ACTION_DOWN) {
                v.animate().scaleX(0.92f).scaleY(0.92f).setDuration(90L).start();
            } else if (ev.getActionMasked() == MotionEvent.ACTION_UP || ev.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                v.animate().scaleX(1f).scaleY(1f).setDuration(140L).start();
            }
            return false;
        });
        playPauseBtn.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            VortexGramLogManager.i(ctx, "[VortexPlayer] transport=play_pause");
            triggerNativeButton(2);
        });
        transportRow.addView(playPauseBtn, new LinearLayout.LayoutParams(dp(64), dp(64)));

        transportRow.addView(new View(ctx), new LinearLayout.LayoutParams(0, 1, 0.8f));

        ImageView nextBtn = buildCleanIconBtn(createSkipIcon(true, 0xF2FFFFFF), 9);
        nextBtn.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            VortexGramLogManager.i(ctx, "[VortexPlayer] transport=next");
            VortexGramAudioPlayer.skipTrack(ctx, true, false);
            VortexGramAudioPlayer.mainHandler.postDelayed(this::refreshLiveState, 90L);
        });
        transportRow.addView(nextBtn, new LinearLayout.LayoutParams(dp(48), dp(48)));

        transportRow.addView(new View(ctx), new LinearLayout.LayoutParams(0, 1, 1f));

        speedBtn = new TextView(ctx);
        speedBtn.setText("1x");
        speedBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        speedBtn.setTypeface(Typeface.DEFAULT_BOLD);
        speedBtn.setGravity(Gravity.CENTER);
        speedBtn.setSingleLine(true);
        styleSpeedButton(false);
        speedBtn.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            showSpeedPickerSheet();
        });
        transportRow.addView(speedBtn, new LinearLayout.LayoutParams(dp(44), dp(34)));

        // ---------------------------------------------------------------------
        // 6. Airy 4-Slot Vertical Bottom Dock: Timer | Lyrics | Equalizer | Queue
        //    (Swipe up on dock opens Queue!)
        // ---------------------------------------------------------------------
        LinearLayout bottomDock = new LinearLayout(ctx);
        bottomDock.setOrientation(LinearLayout.HORIZONTAL);
        bottomDock.setGravity(Gravity.CENTER_VERTICAL);
        bottomDock.setOnTouchListener((v, ev) -> {
            if (ev.getActionMasked() == MotionEvent.ACTION_DOWN) {
                dockDragStartY = ev.getRawY();
            } else if (ev.getActionMasked() == MotionEvent.ACTION_UP) {
                if (dockDragStartY - ev.getRawY() > dp(36)) {
                    showQueueSheet();
                    return true;
                }
            }
            return false;
        });
        contentCol.addView(bottomDock, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(52)));

        // 6a. Sleep Timer
        sleepDockBtn = buildVerticalDockSlot();
        sleepDockIcon = new ImageView(ctx);
        sleepDockIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        sleepDockBtn.addView(sleepDockIcon, new LinearLayout.LayoutParams(dp(21), dp(21)));
        sleepDockText = buildVerticalDockLabel(VortexGramLocales.t(ctx, "audio_player_dock_timer"));
        sleepDockBtn.addView(sleepDockText, buildVerticalDockLabelLp());
        sleepDockBtn.setOnClickListener(v -> VortexGramAudioPlayer.showSleepTimerDialog(ctx, currentDarkPalette()));
        sleepDockBtn.setOnLongClickListener(v -> {
            if (VortexGramAudioPlayer.isSleepTimerActive()) {
                v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                VortexGramAudioPlayer.cancelSleepTimer(ctx, true, "vortex_long_press");
                return true;
            }
            return false;
        });
        bottomDock.addView(sleepDockBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));

        // 6b. Lyrics toggle
        lyricsDockBtn = buildVerticalDockSlot();
        lyricsDockIcon = new ImageView(ctx);
        lyricsDockIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        lyricsDockBtn.addView(lyricsDockIcon, new LinearLayout.LayoutParams(dp(21), dp(21)));
        lyricsDockText = buildVerticalDockLabel(VortexGramLocales.t(ctx, "audio_player_dock_lyrics"));
        lyricsDockBtn.addView(lyricsDockText, buildVerticalDockLabelLp());
        lyricsDockDot = new View(ctx);
        GradientDrawable dotBg = new GradientDrawable();
        dotBg.setShape(GradientDrawable.OVAL);
        dotBg.setColor(0xFFFFFFFF);
        lyricsDockDot.setBackground(dotBg);
        lyricsDockDot.setVisibility(View.INVISIBLE);
        LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(dp(4), dp(4));
        dotLp.topMargin = dp(2);
        lyricsDockBtn.addView(lyricsDockDot, dotLp);
        lyricsDockBtn.setOnClickListener(v -> setLyricsMode(!lyricsMode));
        bottomDock.addView(lyricsDockBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));

        // 6c. Equalizer
        eqDockBtn = buildVerticalDockSlot();
        eqDockIcon = new ImageView(ctx);
        eqDockIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        eqDockBtn.addView(eqDockIcon, new LinearLayout.LayoutParams(dp(21), dp(21)));
        eqDockText = buildVerticalDockLabel(VortexGramLocales.t(ctx, "audio_player_eq"));
        eqDockBtn.addView(eqDockText, buildVerticalDockLabelLp());
        eqDockBtn.setOnClickListener(v -> showEqualizerSheet());
        bottomDock.addView(eqDockBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));

        // 6d. Queue
        queueDockBtn = buildVerticalDockSlot();
        ImageView queueIcon = new ImageView(ctx);
        queueIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        queueIcon.setImageDrawable(createQueuePlayIcon(0xB8FFFFFF));
        queueDockBtn.addView(queueIcon, new LinearLayout.LayoutParams(dp(21), dp(21)));
        TextView queueText = buildVerticalDockLabel(VortexGramLocales.t(ctx, "audio_player_queue"));
        queueDockBtn.addView(queueText, buildVerticalDockLabelLp());
        queueDockBtn.setOnClickListener(v -> showQueueSheet());
        bottomDock.addView(queueDockBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));

        // Initial visual state
        updateLyricsDockVisual();
        updateSleepDockButton();
        updateEqDockVisual();
        syncRepeatButtonVisual();
        VortexGramAudioPlayer.setVortexTimerListener(sleepTimerListener);
        VortexGramAudioPlayer.setVortexAbListener(abStateListener);

        addOnLayoutChangeListener((v, l, t, r, b, ol, ot, orr, ob) -> {
            if (r - l != orr - ol || b - t != ob - ot) {
                post(this::syncFullBleedGeometry);
            }
        });

        refreshLiveState();
        post(this::syncFullBleedGeometry);
        VortexGramAudioPlayer.mainHandler.post(uiTicker);
    }

    @Override
    protected void onDetachedFromWindow() {
        attached = false;
        removeCallbacks(pendingSingleTapRunnable);
        if (fullBleedAnimator != null) {
            fullBleedAnimator.cancel();
            fullBleedAnimator = null;
        }
        VortexGramAudioPlayer.mainHandler.removeCallbacks(uiTicker);
        seekBar.setPlaying(false);
        liveAmbientBg.setPlaying(false);
        VortexGramAudioPlayer.setVortexTimerListener(null);
        VortexGramAudioPlayer.setVortexAbListener(null);
        restoreSystemBars();
        VortexGramLogManager.i(ctx, "[VortexPlayer] detached");
        super.onDetachedFromWindow();
    }

    private void dismissPlayer(String reason) {
        VortexGramLogManager.i(ctx, "[VortexPlayer] dismiss reason=" + reason);
        Dialog d = dialogRef.get();
        if (d != null) {
            try { d.dismiss(); } catch (Throwable ignored) {}
        }
    }

    private void attachSwipeGestures(View target, final boolean allowCoverGestures) {
        target.setOnTouchListener((v, ev) -> {
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    dragStartX = ev.getRawX();
                    dragStartY = ev.getRawY();
                    dragAxis = 0;
                    return true;
                case MotionEvent.ACTION_MOVE:
                    float dx = ev.getRawX() - dragStartX;
                    float dy = ev.getRawY() - dragStartY;
                    if (dragAxis == 0) {
                        if (allowCoverGestures && Math.abs(dx) > dp(16) && Math.abs(dx) > Math.abs(dy) * 1.25f) {
                            dragAxis = 2;
                        } else if (dy > dp(14) && dy > Math.abs(dx) * 1.15f) {
                            dragAxis = 1;
                        }
                    }
                    if (dragAxis == 1) {
                        removeCallbacks(pendingSingleTapRunnable);
                        setTranslationY(Math.max(0f, dy));
                        float alpha = Math.max(0.55f, 1f - dy / (dp(420) * 1f));
                        setAlpha(alpha);
                        return true;
                    } else if (dragAxis == 2) {
                        removeCallbacks(pendingSingleTapRunnable);
                        coverCard.setTranslationX(dx * 0.45f);
                        if (fullBleedProgress > 0.1f) {
                            fullBleedCoverView.setTranslationX(dx * 0.30f);
                        }
                        return true;
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (ev.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                        removeCallbacks(pendingSingleTapRunnable);
                    }
                    if (dragAxis == 1) {
                        float totalDy = ev.getRawY() - dragStartY;
                        dragAxis = 0;
                        if (totalDy > dp(105)) {
                            dismissPlayer("swipe_down");
                        } else {
                            animate().translationY(0f).alpha(1f).setDuration(200L).start();
                        }
                        return true;
                    } else if (dragAxis == 2) {
                        float totalDx = ev.getRawX() - dragStartX;
                        dragAxis = 0;
                        coverCard.animate().translationX(0f).setDuration(180L).start();
                        fullBleedCoverView.animate().translationX(0f).setDuration(180L).start();
                        if (totalDx < -dp(72)) {
                            performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                            VortexGramLogManager.i(ctx, "[VortexPlayer] swipe_skip=next");
                            VortexGramAudioPlayer.skipTrack(ctx, true, false);
                            VortexGramAudioPlayer.mainHandler.postDelayed(this::refreshLiveState, 90L);
                        } else if (totalDx > dp(72)) {
                            performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                            VortexGramLogManager.i(ctx, "[VortexPlayer] swipe_skip=prev");
                            VortexGramAudioPlayer.skipTrack(ctx, false, false);
                            VortexGramAudioPlayer.mainHandler.postDelayed(this::refreshLiveState, 90L);
                        }
                        return true;
                    } else if (allowCoverGestures && ev.getActionMasked() == MotionEvent.ACTION_UP) {
                        // Center single-tap toggles Immersive Full-Bleed Cover immediately;
                        // Left/right third preserves double-tap -10s / +10s seek with 260ms single-tap confirmation
                        long now = SystemClock.elapsedRealtime();
                        float tapX = ev.getX();
                        float w = v.getWidth();
                        if (w > 0) {
                            int sideDir = tapX < w * 0.36f ? -1 : (tapX > w * 0.64f ? 1 : 0);
                            if (sideDir == 0) {
                                removeCallbacks(pendingSingleTapRunnable);
                                lastCoverTapTime = 0L;
                                toggleFullBleedCover();
                            } else if (sideDir == lastAccumSeekDir && (now - lastAccumSeekTime) < 800L) {
                                removeCallbacks(pendingSingleTapRunnable);
                                performRelativeSeek(sideDir * 10000L);
                                lastCoverTapTime = 0L;
                            } else if ((now - lastCoverTapTime) < 280L && Math.abs(tapX - lastCoverTapX) < dp(78)) {
                                removeCallbacks(pendingSingleTapRunnable);
                                lastCoverTapTime = 0L;
                                performRelativeSeek(sideDir * 10000L);
                            } else {
                                lastCoverTapTime = now;
                                lastCoverTapX = tapX;
                                removeCallbacks(pendingSingleTapRunnable);
                                postDelayed(pendingSingleTapRunnable, 270L);
                            }
                        }
                        return true;
                    }
                    return false;
            }
            return false;
        });
    }

    private void performRelativeSeek(long deltaMs) {
        Object mc = VortexGramAudioPlayer.getMediaController();
        Object msgObj = VortexGramAudioPlayer.getPlayingMessageObject(mc);
        long curMs = VortexGramAudioPlayer.getCurrentPositionMs(mc, msgObj);
        if (curMs < 0 || lastTrackDurSec <= 0) return;
        long durMs = lastTrackDurSec * 1000L;
        long targetMs = Math.max(0L, Math.min(durMs - 500L, curMs + deltaMs));
        if (VortexGramAudioPlayer.seekToTimestampMs(ctx, targetMs, lastTrackDurSec)) {
            performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            int dir = deltaMs < 0 ? -1 : 1;
            long now = SystemClock.elapsedRealtime();
            if (dir == lastAccumSeekDir && (now - lastAccumSeekTime) < 850L) {
                accumSeekSeconds += 10;
            } else {
                accumSeekSeconds = 10;
            }
            lastAccumSeekDir = dir;
            lastAccumSeekTime = now;
            String unit = VortexGramLocales.t(ctx, "audio_player_seek_unit_sec");
            String label = (dir < 0 ? "-" : "+") + accumSeekSeconds + " " + unit;
            VortexGramLogManager.i(ctx, "[VortexPlayer] double_tap_seek=" + (dir < 0 ? "-" : "+") + accumSeekSeconds + "s targetMs=" + targetMs);
            seekOverlayView.trigger(dir > 0, label, currentAccentColor);
        }
    }

    private void triggerNativeButton(int index) {
        View[] btns = VortexGramAudioPlayer.getAlertButtons(alertRef.get());
        if (btns != null && index >= 0 && index < btns.length && btns[index] != null) {
            btns[index].callOnClick();
        } else {
            VortexGramLogManager.w(ctx, "[VortexPlayer] native button[" + index + "] unavailable");
        }
    }

    private void triggerProfileToggle() {
        View target = VortexGramAudioPlayer.getAlertAddProfileBtn(alertRef.get());
        View inProf = VortexGramAudioPlayer.getAlertInProfileBtn(alertRef.get());
        boolean alreadyIn = inProf != null && inProf.getVisibility() == View.VISIBLE && inProf.getAlpha() > 0.5f;
        if (alreadyIn) {
            target = inProf;
        }
        if (target != null) {
            VortexGramLogManager.i(ctx, "[VortexPlayer] profile_toggle inProfile=" + alreadyIn);
            target.callOnClick();
            VortexGramAudioPlayer.mainHandler.postDelayed(this::syncProfileButtonTint, 180L);
        }
    }

    private void syncProfileButtonTint() {
        View inProf = VortexGramAudioPlayer.getAlertInProfileBtn(alertRef.get());
        boolean alreadyIn = inProf != null && inProf.getVisibility() == View.VISIBLE && inProf.getAlpha() > 0.5f;
        if (alreadyIn) {
            profileBtn.setImageDrawable(VortexGramAudioPlayer.createProfileCheckIcon(ctx, currentAccentColor));
        } else {
            profileBtn.setImageDrawable(VortexGramAudioPlayer.createProfileMusicIcon(ctx, 0xB8FFFFFF));
        }
    }

    private void syncRepeatButtonVisual() {
        boolean shuffle = VortexGramAudioPlayer.isShuffleMusic(ctx);
        int repeatMode = VortexGramAudioPlayer.getRepeatMode(ctx);
        int visualState = shuffle ? 3 : repeatMode; // 0=off, 1=repeat_all, 2=repeat_one, 3=shuffle
        if (visualState == lastRepeatVisualState) return;
        lastRepeatVisualState = visualState;
        if (visualState == 3) {
            repeatBtn.setImageDrawable(createShuffleIcon(currentAccentColor));
        } else if (visualState == 2) {
            repeatBtn.setImageDrawable(createRepeatIcon(currentAccentColor, 2));
        } else if (visualState == 1) {
            repeatBtn.setImageDrawable(createRepeatIcon(currentAccentColor, 1));
        } else {
            repeatBtn.setImageDrawable(createRepeatIcon(0x88FFFFFF, 0));
        }
    }

    private void styleSpeedButton(boolean active) {
        if (active) {
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(dp(14));
            bg.setColor(VortexGramAudioPlayer.withAlpha(currentAccentColor, 54));
            speedBtn.setBackground(bg);
            speedBtn.setTextColor(0xFFFFFFFF);
        } else {
            speedBtn.setBackground(VortexGramAudioPlayer.createRippleDrawable(ctx, Color.TRANSPARENT, 0x28FFFFFF, 16));
            speedBtn.setTextColor(0xB8FFFFFF);
        }
    }

    private void setLyricsMode(boolean enable) {
        if (lyricsMode == enable) return;
        lyricsMode = enable;
        VortexGramLogManager.i(ctx, "[VortexPlayer] mode_switch=" + (enable ? "lyrics" : "cover"));
        coverStage.setVisibility(enable ? View.GONE : View.VISIBLE);
        lyricsStage.setVisibility(enable ? View.VISIBLE : View.GONE);
        if (enable) {
            removeCallbacks(pendingSingleTapRunnable);
            if (fullBleedAnimator != null) {
                fullBleedAnimator.cancel();
                fullBleedAnimator = null;
            }
            fullBleedCoverView.setVisibility(View.GONE);
        } else {
            syncFullBleedGeometry();
            applyFullBleedVisual((fullBleedEnabled && hasActiveCover) ? 1f : 0f);
        }
        updateLyricsDockVisual();
        if (enable) {
            ensureInlineLyricsLoaded();
        }
    }

    private void toggleFullBleedCover() {
        if (lyricsMode || !hasActiveCover) return;
        fullBleedEnabled = !fullBleedEnabled;
        VortexGramPrefs.setPlayerCoverFullBleed(ctx, fullBleedEnabled);
        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        VortexGramLogManager.i(ctx, "[VortexPlayer] fullbleed=" + fullBleedEnabled);
        animateFullBleedTo(fullBleedEnabled ? 1f : 0f);
    }

    private void syncFullBleedGeometry() {
        int rootH = getHeight();
        int rootW = getWidth();
        if (rootH <= 0 || rootW <= 0) return;
        int targetH;
        if (stageHost != null && stageHost.getHeight() > 0) {
            int stageBottom = computeBottomInRoot(stageHost);
            targetH = stageBottom + dp(28);
            int minH = (int) (rootH * 0.50f);
            int maxH = (int) (rootH * 0.64f);
            targetH = Math.max(minH, Math.min(maxH, targetH));
        } else {
            targetH = (int) (rootH * 0.56f);
        }
        ViewGroup.LayoutParams lp = fullBleedCoverView.getLayoutParams();
        if (lp != null && lp.height != targetH) {
            lp.height = targetH;
            fullBleedCoverView.setLayoutParams(lp);
        }
        fullBleedCoverView.setTopScrimHeight(lastTopInset + dp(104));
        computeCoverCardRect(coverMorphStartRect);
        fullBleedCoverView.setMorphGeometry(coverMorphStartRect, dp(18));
        if (fullBleedEnabled && hasActiveCover && !lyricsMode && fullBleedProgress > 0.99f) {
            applyFullBleedVisual(1f);
        }
    }

    private int computeBottomInRoot(View v) {
        int top = 0;
        View cur = v;
        while (cur != null && cur != this) {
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
            int w = Math.max(1, getWidth());
            int side = Math.min(w - dp(44), dp(300));
            float l = (w - side) * 0.5f;
            float t = lastTopInset + dp(72);
            out.set(l, t, l + side, t + side);
            return;
        }
        float left = 0f;
        float top = 0f;
        View cur = coverCard;
        while (cur != null && cur != this) {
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
            float p = (Float) anim.getAnimatedValue();
            applyFullBleedVisual(p);
        });
        fullBleedAnimator.start();
    }

    private void applyFullBleedVisual(float p) {
        fullBleedProgress = Math.max(0f, Math.min(1f, p));
        if (lyricsMode || !hasActiveCover || fullBleedProgress <= 0.001f) {
            fullBleedCoverView.setVisibility(View.GONE);
            fullBleedCoverView.setMorphProgress(0f);
            coverCard.setAlpha(1f);
            float baseGlow = lastPausedState ? 0.25f : 0.65f;
            coverGlowView.setAlpha(baseGlow);
            return;
        }
        if (fullBleedCoverView.getVisibility() != View.VISIBLE) {
            fullBleedCoverView.setVisibility(View.VISIBLE);
        }
        fullBleedCoverView.setMorphProgress(fullBleedProgress);
        coverCard.setAlpha(0f);
        float baseGlow = lastPausedState ? 0.25f : 0.65f;
        coverGlowView.setAlpha(baseGlow * (1f - fullBleedProgress));
    }

    private void updateLyricsDockVisual() {
        lyricsDockIcon.setImageDrawable(createLyricsQuoteIcon(lyricsMode ? 0xFFFFFFFF : 0xB8FFFFFF));
        lyricsDockText.setTextColor(lyricsMode ? 0xFFFFFFFF : 0xB8FFFFFF);
        lyricsDockText.setTypeface(lyricsMode ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        lyricsDockDot.setVisibility(lyricsMode ? View.VISIBLE : View.INVISIBLE);
    }

    private void updateEqDockVisual() {
        boolean eqOn = VortexGramAudioPlayer.isEqEnabled(ctx);
        int col = eqOn ? currentAccentColor : 0xB8FFFFFF;
        eqDockIcon.setImageDrawable(createEqIcon(col));
        eqDockText.setTextColor(col);
        eqDockText.setTypeface(eqOn ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
    }

    private void updateSleepDockButton() {
        boolean active = VortexGramAudioPlayer.isSleepTimerActive();
        lastSleepActiveState = active;
        if (active) {
            sleepDockIcon.setImageDrawable(VortexGramAudioPlayer.createSleepTimerIcon(ctx, currentAccentColor, 2.2f));
            sleepDockText.setTextColor(currentAccentColor);
            sleepDockText.setTypeface(Typeface.DEFAULT_BOLD);
            sleepDockText.setText(VortexGramAudioPlayer.formatSleepBadgeText(ctx));
        } else {
            sleepDockIcon.setImageDrawable(VortexGramAudioPlayer.createSleepTimerIcon(ctx, 0xB8FFFFFF, 2.0f));
            sleepDockText.setTextColor(0xB8FFFFFF);
            sleepDockText.setTypeface(Typeface.DEFAULT);
            sleepDockText.setText(VortexGramLocales.t(ctx, "audio_player_dock_timer"));
        }
    }

    private void updateHeaderInfo(Object msgObj, VortexGramAudioPlayer.TrackMeta meta) {
        List<Object> pl = VortexGramAudioPlayer.getPlaylist();
        int total = pl.size();
        int pos = -1;
        for (int i = 0; i < total; i++) {
            Object item = pl.get(i);
            if (item == msgObj || (!meta.trackKey.isEmpty() && meta.trackKey.equals(VortexGramAudioPlayer.extractTrackMeta(item).trackKey))) {
                pos = i + 1;
                break;
            }
        }
        String qLabel = VortexGramLocales.t(ctx, "audio_player_queue").toUpperCase(Locale.getDefault());
        if (total > 1 && pos > 0) {
            headerSourceTv.setText(qLabel + " · " + pos + " / " + total);
        } else {
            headerSourceTv.setText(qLabel);
        }

        String quality = meta.formatQualityBadge();
        lastHighQualityTier = meta.isHighQualityTier();
        if (!quality.isEmpty()) {
            headerQualityTv.setText(quality);
            styleQualityBadge();
            headerQualityHitBox.setVisibility(View.VISIBLE);
        } else {
            headerQualityHitBox.setVisibility(View.GONE);
        }
    }

    private void styleQualityBadge() {
        if (lastHighQualityTier) {
            headerQualityTv.setTextColor(currentAccentColor);
            headerQualityTv.setBackground(VortexGramAudioPlayer.createRippleDrawable(
                ctx, VortexGramAudioPlayer.withAlpha(currentAccentColor, 42), 0x3CFFFFFF, 11));
        } else {
            headerQualityTv.setTextColor(0xE8FFFFFF);
            headerQualityTv.setBackground(VortexGramAudioPlayer.createRippleDrawable(
                ctx, 0x24FFFFFF, 0x3CFFFFFF, 11));
        }
    }

    private void refreshLiveState() {
        Object mc = VortexGramAudioPlayer.getMediaController();
        Object msgObj = VortexGramAudioPlayer.getPlayingMessageObject(mc);
        if (msgObj == null) return;

        VortexGramAudioPlayer.TrackMeta meta = VortexGramAudioPlayer.extractTrackMeta(msgObj);
        boolean trackChanged = !meta.trackKey.equals(lastTrackKey);
        if (trackChanged) {
            lastTrackKey = meta.trackKey;
            lastTrackDurSec = meta.durationSec;
            lastCoverHash = 0;

            String displayTitle = !meta.rawTitle.isEmpty() ? meta.rawTitle : meta.cleanTitle;
            if (displayTitle.isEmpty()) displayTitle = "Audio";
            titleTv.setText(displayTitle);
            artistTv.setText(!meta.rawArtist.isEmpty() ? meta.rawArtist : meta.cleanArtist);
            artistTv.setVisibility(artistTv.getText().length() == 0 ? View.GONE : View.VISIBLE);
            durTimeTv.setText(formatTrackTime(meta.durationSec * 1000L));
            updateHeaderInfo(msgObj, meta);
            syncProfileButtonTint();
            lastBookmarkCount = -1;
            syncAbAndBookmarksUi();

            if (lyricsMode) {
                ensureInlineLyricsLoaded();
            }
        }

        // Cover art + rich 3-stop ambient gradient + radial cover glow
        Bitmap coverBmp = VortexGramAudioPlayer.getAlertCoverBitmap(alertRef.get());
        int coverHash = coverBmp != null ? System.identityHashCode(coverBmp) : -1;
        if (coverHash != lastCoverHash || trackChanged) {
            lastCoverHash = coverHash;
            lastCoverBmp = coverBmp;
            if (coverBmp != null && !coverBmp.isRecycled()) {
                Bitmap displayBmp = cropLetterboxBars(coverBmp);
                hasActiveCover = true;
                coverImage.setImageBitmap(displayBmp);
                fullBleedCoverView.setBitmap(displayBmp);
                if (coverImage.getVisibility() != View.VISIBLE) {
                    coverImage.setAlpha(0f);
                    coverImage.setVisibility(View.VISIBLE);
                    coverImage.animate().alpha(1f).setDuration(220L).start();
                }
                coverPlaceholder.setVisibility(View.GONE);

                int[] palette = extractLiveMeshPalette(displayBmp);
                currentAccentColor = palette[4];
                coverGlowView.setGlowColor(currentAccentColor);
                seekBar.setAccentColor(currentAccentColor);
                liveAmbientBg.setPalette(palette[0], palette[1], palette[2], palette[3]);
                fullBleedCoverView.setBaseColor(palette[0]);
                if (fullBleedEnabled && !lyricsMode && (fullBleedAnimator == null || !fullBleedAnimator.isRunning())) {
                    post(() -> {
                        syncFullBleedGeometry();
                        if (fullBleedEnabled && !lyricsMode && hasActiveCover) {
                            applyFullBleedVisual(1f);
                        }
                    });
                }
                styleQualityBadge();
                updateSleepDockButton();
                updateEqDockVisual();
                syncProfileButtonTint();
                lastBookmarkCount = -1;
                syncAbAndBookmarksUi();
                lastRepeatVisualState = -1;
                syncRepeatButtonVisual();

                if (trackChanged) {
                    VortexGramLogManager.i(ctx, "[VortexPlayer] track_changed title='" + meta.cleanTitle
                        + "' artist='" + meta.cleanArtist + "' dur=" + meta.durationSec
                        + "s quality='" + meta.formatQualityBadge() + "' cover="
                        + coverBmp.getWidth() + "x" + coverBmp.getHeight()
                        + " mesh=#" + Integer.toHexString(palette[1])
                        + " accent=#" + Integer.toHexString(palette[4]));
                } else {
                    VortexGramLogManager.i(ctx, "[VortexPlayer] cover_loaded "
                        + coverBmp.getWidth() + "x" + coverBmp.getHeight()
                        + " mesh=#" + Integer.toHexString(palette[1])
                        + " accent=#" + Integer.toHexString(palette[4]));
                }
            } else {
                hasActiveCover = false;
                fullBleedCoverView.setBitmap(null);
                applyFullBleedVisual(0f);
                coverImage.setVisibility(View.GONE);
                coverPlaceholder.setVisibility(View.VISIBLE);
                currentAccentColor = DEFAULT_ACCENT_COLOR;
                coverGlowView.setGlowColor(currentAccentColor);
                seekBar.setAccentColor(currentAccentColor);
                liveAmbientBg.setPalette(DEFAULT_BOT_COLOR, DEFAULT_TOP_COLOR, DEFAULT_MID_COLOR, DEFAULT_ACCENT_COLOR);
                if (trackChanged) {
                    VortexGramLogManager.i(ctx, "[VortexPlayer] track_changed title='" + meta.cleanTitle
                        + "' artist='" + meta.cleanArtist + "' dur=" + meta.durationSec
                        + "s quality='" + meta.formatQualityBadge() + "' cover=none");
                }
            }
        }

        // Play/Pause state + Apple Music breathing cover scale + wavy seekbar animation
        boolean paused = VortexGramAudioPlayer.isMediaPaused(mc);
        if (paused != lastPausedState || !coverScaleInitialized) {
            lastPausedState = paused;
            coverScaleInitialized = true;
            playPauseIcon.setImageDrawable(paused ? createPlayIcon(0xFF0E1117) : createPauseIcon(0xFF0E1117));
            seekBar.setPlaying(!paused);
            liveAmbientBg.setPlaying(!paused);
            float targetScale = paused ? 0.90f : 1.0f;
            float glowAlpha = (paused ? 0.25f : 0.65f) * (1f - fullBleedProgress);
            coverCard.animate()
                .scaleX(targetScale)
                .scaleY(targetScale)
                .setDuration(280L)
                .setInterpolator(new OvershootInterpolator(0.35f))
                .start();
            coverGlowView.animate().alpha(glowAlpha).setDuration(320L).start();
            fullBleedCoverView.setPaused(paused);
        }

        // Live Repeat / Shuffle state
        syncRepeatButtonVisual();

        // Position & Wavy SeekBar
        long posMs = VortexGramAudioPlayer.getCurrentPositionMs(mc, msgObj);
        if (posMs >= 0 && !isDraggingSeek) {
            curTimeTv.setText(formatTrackTime(posMs));
            if (meta.durationSec > 0) {
                float frac = Math.min(1f, Math.max(0f, posMs / (meta.durationSec * 1000f)));
                seekBar.setProgress(frac);
            }
        }

        // Playback speed label
        float spd = VortexGramAudioPlayer.getPlaybackSpeed();
        seekBar.setPlaybackSpeed(spd);
        seekBar.setAudioReactiveEnabled(VortexGramPrefs.isAudioWaveReactive(ctx));
        String spdLabel = formatSpeedShort(spd);
        if (!spdLabel.equals(speedBtn.getText().toString())) {
            speedBtn.setText(spdLabel);
            styleSpeedButton(Math.abs(spd - 1.0f) > 0.04f);
        }

        // Live sleep timer countdown + fail-safe reset when countdown finishes
        boolean sleepNow = VortexGramAudioPlayer.isSleepTimerActive();
        if (sleepNow != lastSleepActiveState) {
            updateSleepDockButton();
        } else if (sleepNow) {
            sleepDockText.setText(VortexGramAudioPlayer.formatSleepBadgeText(ctx));
        }

        // Inline synced lyrics highlight (+750ms base lead)
        if (lyricsMode && activeSyncedLines != null && !activeSyncedLines.isEmpty() && posMs >= 0) {
            long offMs = activeLyricsRes != null ? activeLyricsRes.syncOffsetMs : 0L;
            int active = VortexGramAudioPlayer.findActiveLrcIndex(
                activeSyncedLines, posMs + VortexGramAudioPlayer.LYRICS_BASE_LEAD_MS + offMs);
            if (active != lastActiveLrcIdx) {
                if (lastActiveLrcIdx >= 0 && lastActiveLrcIdx < activeOrigViews.size()) {
                    TextView prev = activeOrigViews.get(lastActiveLrcIdx);
                    prev.setTextColor(0x66FFFFFF);
                    prev.setTypeface(Typeface.DEFAULT);
                    prev.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f);
                    TextView prevTr = activeTransViews.get(lastActiveLrcIdx);
                    prevTr.setTextColor(0x52FFFFFF);
                    prevTr.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
                }
                if (active >= 0 && active < activeOrigViews.size()) {
                    TextView cur = activeOrigViews.get(active);
                    cur.setTextColor(0xFFFFFFFF);
                    cur.setTypeface(Typeface.DEFAULT_BOLD);
                    cur.setTextSize(TypedValue.COMPLEX_UNIT_SP, 21.5f);
                    TextView curTr = activeTransViews.get(active);
                    curTr.setTextColor(0xDDE0F2FF);
                    curTr.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
                    if (SystemClock.elapsedRealtime() > manualLyricsScrollUntil) {
                        LinearLayout curBox = activeLineBoxes.get(active);
                        int targetY = Math.max(0, curBox.getTop() - lyrScrollView.getHeight() / 3);
                        lyrScrollView.smoothScrollTo(0, targetY);
                    }
                }
                lastActiveLrcIdx = active;
            }
        }
    }

    // -------------------------------------------------------------------------
    // Inline Lyrics Loader & Renderer (+1-tap long-press sync)
    // -------------------------------------------------------------------------

    private void ensureInlineLyricsLoaded() {
        Object mc = VortexGramAudioPlayer.getMediaController();
        Object msgObj = VortexGramAudioPlayer.getPlayingMessageObject(mc);
        final VortexGramAudioPlayer.TrackMeta meta = VortexGramAudioPlayer.extractTrackMeta(msgObj);
        if (meta.trackKey.equals(loadedLyricsTrackKey) && activeLyricsRes != null) return;

        loadedLyricsTrackKey = meta.trackKey;
        loadedInitialArtist = meta.cleanArtist;
        loadedInitialTitle = meta.cleanTitle;
        activeLyricsRes = null;
        activeSyncedLines = null;
        lastActiveLrcIdx = -1;
        lyrLinesContainer.removeAllViews();
        lyrTranslateBtn.setVisibility(View.GONE);
        lyrCopyBtn.setVisibility(View.GONE);
        lyrOffsetRow.setVisibility(View.GONE);

        if (loadedInitialTitle.isEmpty() && loadedInitialArtist.isEmpty()) {
            renderInlineLyrics(null, VortexGramLocales.t(ctx, "audio_lyrics_no_tags"));
            return;
        }
        lyrLoadingPb.setVisibility(View.VISIBLE);

        VortexGramAudioPlayer.netExecutor.execute(() -> {
            VortexGramAudioPlayer.LyricsResult cached = VortexGramAudioPlayer.loadLyricsCache(
                ctx, loadedInitialArtist, loadedInitialTitle);
            if (cached != null) {
                VortexGramAudioPlayer.mainHandler.post(() -> {
                    if (attached && meta.trackKey.equals(loadedLyricsTrackKey)) {
                        renderInlineLyrics(cached, null);
                    }
                });
                return;
            }
            try {
                VortexGramAudioPlayer.LyricsResult res = VortexGramAudioPlayer.fetchLyricsWithFallbacks(meta);
                if (res != null) {
                    VortexGramAudioPlayer.saveLyricsCache(ctx, loadedInitialArtist, loadedInitialTitle, res);
                }
                VortexGramAudioPlayer.mainHandler.post(() -> {
                    if (attached && meta.trackKey.equals(loadedLyricsTrackKey)) {
                        renderInlineLyrics(res, null);
                    }
                });
            } catch (Throwable t) {
                VortexGramLogManager.e(ctx, "[VortexPlayer] Inline lyrics fetch error", t);
                VortexGramAudioPlayer.mainHandler.post(() -> {
                    if (attached && meta.trackKey.equals(loadedLyricsTrackKey)) {
                        renderInlineLyrics(null, VortexGramLocales.t(ctx, "audio_lyrics_error"));
                    }
                });
            }
        });
    }

    private void renderInlineLyrics(final VortexGramAudioPlayer.LyricsResult res, String errMsg) {
        lyrLoadingPb.setVisibility(View.GONE);
        lyrLinesContainer.removeAllViews();
        activeLineBoxes.clear();
        activeOrigViews.clear();
        activeTransViews.clear();
        activeOrigTexts.clear();
        activeSyncedLines = null;
        activeLyricsRes = res;
        lastActiveLrcIdx = -1;
        translationOn = false;
        translatingNow = false;
        lyrOffsetRow.setVisibility(View.GONE);
        lyrTranslateBtn.setVisibility(View.GONE);
        lyrCopyBtn.setVisibility(View.GONE);
        currentCopyText = "";
        styleRoundToolBtn(lyrTranslateBtn, VortexGramAudioPlayer.createTranslateIcon(ctx, 0xEEFFFFFF), false);
        lyrTranslateBtn.setAlpha(1.0f);
        lyrScrollView.scrollTo(0, 0);

        if (res == null) {
            TextView emptyTv = new TextView(ctx);
            emptyTv.setText(errMsg != null ? errMsg : VortexGramLocales.t(ctx, "audio_lyrics_not_found"));
            emptyTv.setTextColor(0xB5FFFFFF);
            emptyTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
            emptyTv.setGravity(Gravity.CENTER);
            emptyTv.setPadding(dp(16), dp(56), dp(16), dp(20));
            lyrLinesContainer.addView(emptyTv);

            TextView retryBtn = VortexGramAudioPlayer.buildSheetButton(ctx,
                VortexGramLocales.t(ctx, "audio_lyrics_manual_search"),
                0x2EFFFFFF, 0xFFFFFFFF, 0x45FFFFFF, 16);
            LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(42));
            rLp.gravity = Gravity.CENTER_HORIZONTAL;
            retryBtn.setPadding(dp(24), 0, dp(24), 0);
            retryBtn.setOnClickListener(v -> lyrSearchBtn.performClick());
            lyrLinesContainer.addView(retryBtn, rLp);
            return;
        }

        if (res.instrumental) {
            TextView instTv = new TextView(ctx);
            instTv.setText(VortexGramLocales.t(ctx, "audio_lyrics_instrumental"));
            instTv.setTextColor(0xB5FFFFFF);
            instTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
            instTv.setGravity(Gravity.CENTER);
            instTv.setPadding(dp(16), dp(64), dp(16), dp(24));
            lyrLinesContainer.addView(instTv);
            return;
        }

        final String targetLang = VortexGramAudioPlayer.getDeviceTargetLang();
        List<VortexGramAudioPlayer.LrcLine> synced = VortexGramAudioPlayer.parseLrc(res.syncedLyrics);
        if (!synced.isEmpty()) {
            activeSyncedLines = synced;
            final Runnable refreshOffLabel = () -> {
                lyrOffsetValTv.setText(VortexGramAudioPlayer.formatOffsetLabel(res.syncOffsetMs));
                lyrOffsetValTv.setTextColor(res.syncOffsetMs == 0L ? 0xCCFFFFFF : currentAccentColor);
            };

            StringBuilder copySb = new StringBuilder();
            for (final VortexGramAudioPlayer.LrcLine line : synced) {
                if (copySb.length() > 0) copySb.append('\n');
                copySb.append(line.text);
                activeOrigTexts.add(line.text);

                LinearLayout box = new LinearLayout(ctx);
                box.setOrientation(LinearLayout.VERTICAL);
                box.setPadding(dp(6), dp(9), dp(6), dp(9));
                box.setBackground(VortexGramAudioPlayer.createRippleDrawable(ctx, Color.TRANSPARENT, 0x24FFFFFF, 12));
                box.setClickable(true);

                TextView origTv = new TextView(ctx);
                origTv.setText(line.text.isEmpty() ? "..." : line.text);
                origTv.setTextColor(0x66FFFFFF);
                origTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f);
                origTv.setLineSpacing(dp(2), 1.0f);
                box.addView(origTv);

                TextView trTv = new TextView(ctx);
                trTv.setTextColor(0x52FFFFFF);
                trTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
                trTv.setPadding(0, dp(3), 0, 0);
                trTv.setVisibility(View.GONE);
                box.addView(trTv);

                box.setOnClickListener(v -> {
                    if (VortexGramAudioPlayer.seekToTimestampMs(ctx, line.timeMs, lastTrackDurSec)) {
                        manualLyricsScrollUntil = 0L;
                        VortexGramLogManager.i(ctx, "[VortexPlayer] lyrics_tap_seek ms=" + line.timeMs);
                    }
                });

                // Long-press any line -> 1-tap instant sync to current playback position!
                box.setOnLongClickListener(v -> {
                    Object mc = VortexGramAudioPlayer.getMediaController();
                    Object curMsg = VortexGramAudioPlayer.getPlayingMessageObject(mc);
                    long curPosMs = VortexGramAudioPlayer.getCurrentPositionMs(mc, curMsg);
                    if (curPosMs < 0) return false;
                    v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                    long newOff = line.timeMs - (curPosMs + VortexGramAudioPlayer.LYRICS_BASE_LEAD_MS);
                    // Round to nearest 100ms & clamp to [-30s, +30s]
                    newOff = Math.round(newOff / 100.0) * 100L;
                    res.syncOffsetMs = Math.max(-30000L, Math.min(30000L, newOff));
                    refreshOffLabel.run();
                    manualLyricsScrollUntil = 0L;
                    lastActiveLrcIdx = -1;
                    VortexGramAudioPlayer.netExecutor.execute(() ->
                        VortexGramAudioPlayer.saveLyricsCache(ctx, loadedInitialArtist, loadedInitialTitle, res));
                    VortexGramLogManager.i(ctx, "[VortexPlayer] lyrics_instant_sync offsetMs=" + res.syncOffsetMs);
                    Toast.makeText(ctx,
                        VortexGramLocales.t(ctx, "audio_player_lyrics_synced_toast")
                            + " (" + VortexGramAudioPlayer.formatOffsetLabel(res.syncOffsetMs) + ")",
                        Toast.LENGTH_SHORT).show();
                    return true;
                });

                lyrLinesContainer.addView(box);
                activeLineBoxes.add(box);
                activeOrigViews.add(origTv);
                activeTransViews.add(trTv);
            }
            currentCopyText = copySb.toString();
            lyrCopyBtn.setVisibility(View.VISIBLE);
            lyrTranslateBtn.setVisibility(View.VISIBLE);
            lyrOffsetRow.setVisibility(View.VISIBLE);
            refreshOffLabel.run();

            lyrMinusBtn.setOnClickListener(v -> {
                res.syncOffsetMs = Math.max(-30000L, res.syncOffsetMs - 500L);
                refreshOffLabel.run();
                manualLyricsScrollUntil = 0L;
                VortexGramAudioPlayer.netExecutor.execute(() ->
                    VortexGramAudioPlayer.saveLyricsCache(ctx, loadedInitialArtist, loadedInitialTitle, res));
            });
            lyrPlusBtn.setOnClickListener(v -> {
                res.syncOffsetMs = Math.min(30000L, res.syncOffsetMs + 500L);
                refreshOffLabel.run();
                manualLyricsScrollUntil = 0L;
                VortexGramAudioPlayer.netExecutor.execute(() ->
                    VortexGramAudioPlayer.saveLyricsCache(ctx, loadedInitialArtist, loadedInitialTitle, res));
            });
            lyrOffsetValTv.setOnClickListener(v -> {
                if (res.syncOffsetMs != 0L) {
                    res.syncOffsetMs = 0L;
                    refreshOffLabel.run();
                    VortexGramAudioPlayer.netExecutor.execute(() ->
                        VortexGramAudioPlayer.saveLyricsCache(ctx, loadedInitialArtist, loadedInitialTitle, res));
                }
            });

            wireInlineTranslate(res, targetLang);
        } else if (!res.plainLyrics.trim().isEmpty()) {
            String plain = res.plainLyrics.trim();
            currentCopyText = plain;
            lyrCopyBtn.setVisibility(View.VISIBLE);
            lyrTranslateBtn.setVisibility(View.VISIBLE);
            String[] lines = plain.split("\\r?\\n");
            for (String ln : lines) {
                activeOrigTexts.add(ln);
                TextView origTv = new TextView(ctx);
                origTv.setText(ln);
                origTv.setTextColor(0xEEFFFFFF);
                origTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16.5f);
                origTv.setPadding(dp(4), dp(ln.trim().isEmpty() ? 5 : 4), dp(4), dp(1));
                lyrLinesContainer.addView(origTv);

                TextView trTv = new TextView(ctx);
                trTv.setTextColor(0xB0D8EEFF);
                trTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
                trTv.setPadding(dp(4), 0, dp(4), dp(6));
                trTv.setVisibility(View.GONE);
                lyrLinesContainer.addView(trTv);
                activeTransViews.add(trTv);
            }
            wireInlineTranslate(res, targetLang);
        }
    }

    private void wireInlineTranslate(final VortexGramAudioPlayer.LyricsResult res, final String targetLang) {
        Runnable applyTrans = () -> {
            if (translationOn && !res.translatedText.isEmpty()) {
                String[] parts = res.translatedText.split("\n", -1);
                for (int i = 0; i < activeTransViews.size(); i++) {
                    String tLine = i < parts.length ? parts[i].trim() : "";
                    TextView trTv = activeTransViews.get(i);
                    if (!tLine.isEmpty() && !tLine.equalsIgnoreCase(activeOrigTexts.get(i).trim())) {
                        trTv.setText(tLine);
                        trTv.setVisibility(View.VISIBLE);
                    } else {
                        trTv.setVisibility(View.GONE);
                    }
                }
                styleRoundToolBtn(lyrTranslateBtn, VortexGramAudioPlayer.createTranslateIcon(ctx, 0xFF0E1218), true);
            } else {
                for (TextView trTv : activeTransViews) {
                    trTv.setVisibility(View.GONE);
                }
                styleRoundToolBtn(lyrTranslateBtn, VortexGramAudioPlayer.createTranslateIcon(ctx, 0xEEFFFFFF), false);
            }
        };

        lyrTranslateBtn.setOnClickListener(v -> {
            if (translatingNow) return;
            if (translationOn) {
                translationOn = false;
                applyTrans.run();
                return;
            }
            if (!res.translatedText.isEmpty() && targetLang.equalsIgnoreCase(res.translatedLang)) {
                translationOn = true;
                applyTrans.run();
                return;
            }
            translatingNow = true;
            lyrTranslateBtn.setAlpha(0.45f);
            Toast.makeText(ctx, VortexGramLocales.t(ctx, "audio_lyrics_translating"), Toast.LENGTH_SHORT).show();
            final List<String> linesCopy = new ArrayList<>(activeOrigTexts);
            VortexGramAudioPlayer.netExecutor.execute(() -> {
                List<String> translatedList = VortexGramAudioPlayer.translateLinesGoogle(linesCopy, targetLang);
                String translated = null;
                if (translatedList != null && !translatedList.isEmpty()) {
                    StringBuilder sb = new StringBuilder();
                    for (int i = 0; i < translatedList.size(); i++) {
                        if (i > 0) sb.append('\n');
                        String s = translatedList.get(i);
                        if (s != null) sb.append(s);
                    }
                    translated = sb.toString();
                }
                final String finalTranslated = translated;
                VortexGramAudioPlayer.mainHandler.post(() -> {
                    translatingNow = false;
                    lyrTranslateBtn.setAlpha(1.0f);
                    if (!attached) return;
                    if (finalTranslated != null && !finalTranslated.isEmpty()) {
                        res.translatedLang = targetLang;
                        res.translatedText = finalTranslated;
                        translationOn = true;
                        applyTrans.run();
                        VortexGramAudioPlayer.netExecutor.execute(() ->
                            VortexGramAudioPlayer.saveLyricsCache(ctx, loadedInitialArtist, loadedInitialTitle, res));
                    } else {
                        Toast.makeText(ctx, VortexGramLocales.t(ctx, "audio_lyrics_translate_err"), Toast.LENGTH_SHORT).show();
                    }
                });
            });
        });
    }

    // -------------------------------------------------------------------------
    // Unified Dark Glass BottomSheets (Equalizer, Menu, Speed, Queue)
    // -------------------------------------------------------------------------

    private void showEqualizerSheet() {
        final VortexGramAudioPlayer.SheetPalette pal = currentDarkPalette();
        LinearLayout root = VortexGramAudioPlayer.createSheetRoot(ctx, pal, 20, 20);

        // Header: Title + Reset (0 dB) + smooth One UI Toggle Switch
        LinearLayout hdr = new LinearLayout(ctx);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hLp.bottomMargin = dp(14);
        root.addView(hdr, hLp);

        TextView title = new TextView(ctx);
        title.setText(VortexGramLocales.t(ctx, "audio_player_eq"));
        title.setTextColor(pal.text);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        hdr.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final TextView resetBtn = new TextView(ctx);
        resetBtn.setText(VortexGramLocales.t(ctx, "share_edit_reset"));
        resetBtn.setTextColor(pal.sub);
        resetBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        resetBtn.setGravity(Gravity.CENTER);
        resetBtn.setPadding(dp(10), dp(6), dp(10), dp(6));
        resetBtn.setBackground(VortexGramAudioPlayer.createRippleDrawable(ctx, Color.TRANSPARENT, pal.ripple, 14));
        LinearLayout.LayoutParams rstLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rstLp.rightMargin = dp(6);
        hdr.addView(resetBtn, rstLp);

        final VortexToggleSwitch eqSwitch = new VortexToggleSwitch(ctx, pal.accent);
        hdr.addView(eqSwitch, new LinearLayout.LayoutParams(dp(50), dp(28)));

        final Dialog dlg = VortexGramAudioPlayer.createBottomSheetDialog(ctx, root, false, true);

        // Sleek borderless One UI 5-band vertical sliders card (26dp radius)
        final OneUiEqBandsView eqBands = new OneUiEqBandsView(ctx, pal.accent);
        LinearLayout.LayoutParams eqLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(220));
        eqLp.bottomMargin = dp(14);
        root.addView(eqBands, eqLp);

        // One UI 2-column squircle preset grid (48dp height, 20dp radius)
        final String[] presetKeys = new String[] {
            "audio_player_eq_preset_flat", "audio_player_eq_preset_bass",
            "audio_player_eq_preset_vocal", "audio_player_eq_preset_rock",
            "audio_player_eq_preset_elec", "audio_player_eq_preset_night",
            "audio_player_eq_preset_custom"
        };
        final TextView[] presetBtns = new TextView[7];

        LinearLayout presetGrid = new LinearLayout(ctx);
        presetGrid.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams pgLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pgLp.bottomMargin = dp(14);
        root.addView(presetGrid, pgLp);

        // Unified One UI bottom card: Bass Boost slider + hairline divider + System EQ row
        LinearLayout bottomCard = new LinearLayout(ctx);
        bottomCard.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bcBg = new GradientDrawable();
        bcBg.setColor(0x16FFFFFF);
        bcBg.setCornerRadius(dp(22));
        bottomCard.setBackground(bcBg);
        root.addView(bottomCard, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout bassSection = new LinearLayout(ctx);
        bassSection.setOrientation(LinearLayout.VERTICAL);
        bassSection.setPadding(dp(16), dp(14), dp(16), dp(10));
        bottomCard.addView(bassSection, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout bassHdr = new LinearLayout(ctx);
        bassHdr.setOrientation(LinearLayout.HORIZONTAL);
        bassHdr.setGravity(Gravity.CENTER_VERTICAL);
        bassSection.addView(bassHdr, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView bassLbl = new TextView(ctx);
        bassLbl.setText(VortexGramLocales.t(ctx, "audio_player_eq_bass"));
        bassLbl.setTextColor(pal.text);
        bassLbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        bassLbl.setTypeface(Typeface.DEFAULT_BOLD);
        bassHdr.addView(bassLbl, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final TextView bassValTv = new TextView(ctx);
        bassValTv.setTextColor(pal.accent);
        bassValTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        bassValTv.setTypeface(Typeface.DEFAULT_BOLD);
        bassHdr.addView(bassValTv);

        final OneUiHorizontalSlider bassSlider = new OneUiHorizontalSlider(ctx, pal.accent);
        LinearLayout.LayoutParams bsLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(32));
        bsLp.topMargin = dp(4);
        bassSection.addView(bassSlider, bsLp);

        View divider = new View(ctx);
        divider.setBackgroundColor(0x18FFFFFF);
        LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1) / 2));
        divLp.leftMargin = dp(16);
        divLp.rightMargin = dp(16);
        bottomCard.addView(divider, divLp);

        // System Equalizer / Dolby Atmos list row (One UI Settings style)
        LinearLayout sysRow = new LinearLayout(ctx);
        sysRow.setOrientation(LinearLayout.HORIZONTAL);
        sysRow.setGravity(Gravity.CENTER_VERTICAL);
        sysRow.setPadding(dp(16), dp(14), dp(16), dp(14));
        sysRow.setBackground(VortexGramAudioPlayer.createRippleDrawable(ctx, Color.TRANSPARENT, pal.ripple, 22));
        sysRow.setClickable(true);
        sysRow.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            dlg.dismiss();
            VortexGramAudioPlayer.openSystemEqualizer(ctx);
        });
        bottomCard.addView(sysRow, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView sysLbl = new TextView(ctx);
        sysLbl.setText(VortexGramLocales.t(ctx, "audio_player_eq_system"));
        sysLbl.setTextColor(pal.text);
        sysLbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        sysRow.addView(sysLbl, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView sysArrow = new TextView(ctx);
        sysArrow.setText("›");
        sysArrow.setTextColor(pal.sub);
        sysArrow.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f);
        sysRow.addView(sysArrow);

        final Runnable refreshUi = () -> {
            boolean enabled = VortexGramAudioPlayer.isEqEnabled(ctx);
            int curPreset = VortexGramAudioPlayer.getEqPreset(ctx);
            eqSwitch.setChecked(enabled, true);

            for (int i = 0; i < 7; i++) {
                boolean isSelected = (i < 6 && curPreset == i) || (i == 6 && curPreset < 0);
                int bgCol;
                int txtCol;
                if (isSelected && enabled) {
                    bgCol = pal.accent;
                    txtCol = pal.accentText;
                } else if (isSelected) {
                    bgCol = VortexGramAudioPlayer.withAlpha(pal.accent, 44);
                    txtCol = pal.text;
                } else {
                    bgCol = 0x16FFFFFF;
                    txtCol = enabled ? pal.text : pal.sub;
                }
                presetBtns[i].setTextColor(txtCol);
                presetBtns[i].setBackground(VortexGramAudioPlayer.createRippleDrawable(
                    ctx, bgCol, pal.ripple, 20));
            }
            int[] bands = new int[5];
            for (int i = 0; i < 5; i++) {
                bands[i] = VortexGramAudioPlayer.getEqBandLevel(ctx, i);
            }
            eqBands.setState(bands, enabled);

            int bass = VortexGramAudioPlayer.getEqBassStrength(ctx);
            bassSlider.setState(bass / 1000f, enabled);
            bassValTv.setText((bass / 10) + "%");
            bassValTv.setTextColor(enabled ? pal.accent : pal.sub);
            bassValTv.setAlpha(enabled ? 1f : 0.72f);
            updateEqDockVisual();
        };

        resetBtn.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            VortexGramAudioPlayer.setEqBassStrength(ctx, 0);
            VortexGramAudioPlayer.applyEqPreset(ctx, 0);
            refreshUi.run();
        });

        eqSwitch.setOnCheckedChangeListener(checked -> {
            VortexGramAudioPlayer.setEqEnabled(ctx, checked);
            refreshUi.run();
        });

        for (int row = 0; row < 4; row++) {
            LinearLayout rowLayout = new LinearLayout(ctx);
            rowLayout.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (row > 0) rLp.topMargin = dp(10);
            presetGrid.addView(rowLayout, rLp);

            for (int col = 0; col < 2; col++) {
                final int idx = row * 2 + col;
                LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(0, dp(48), 1f);
                if (col == 1) cLp.leftMargin = dp(10);
                if (idx < 7) {
                    TextView btn = new TextView(ctx);
                    btn.setText(VortexGramLocales.t(ctx, presetKeys[idx]));
                    btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
                    btn.setTypeface(Typeface.DEFAULT_BOLD);
                    btn.setGravity(Gravity.CENTER);
                    btn.setSingleLine(true);
                    btn.setEllipsize(TextUtils.TruncateAt.END);
                    btn.setPadding(dp(12), 0, dp(12), 0);
                    btn.setOnClickListener(v -> {
                        v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                        if (idx < 6) {
                            VortexGramAudioPlayer.applyEqPreset(ctx, idx);
                        } else {
                            VortexGramAudioPlayer.setEqEnabled(ctx, true);
                        }
                        refreshUi.run();
                    });
                    presetBtns[idx] = btn;
                    rowLayout.addView(btn, cLp);
                } else {
                    rowLayout.addView(new View(ctx), cLp);
                }
            }
        }

        eqBands.setOnBandChangeListener(new OneUiEqBandsView.OnBandChangeListener() {
            @Override
            public void onBandChanged(int bandIdx, int levelMb, boolean isFinal) {
                if (isFinal) {
                    VortexGramAudioPlayer.setEqBandLevel(ctx, bandIdx, levelMb);
                    refreshUi.run();
                } else {
                    VortexGramAudioPlayer.setEqBandLevelLive(ctx, bandIdx, levelMb);
                    eqSwitch.setChecked(true, true);
                    for (int i = 0; i < 7; i++) {
                        boolean sel = (i == 6);
                        presetBtns[i].setTextColor(sel ? pal.accentText : pal.text);
                        presetBtns[i].setBackground(VortexGramAudioPlayer.createRippleDrawable(
                            ctx, sel ? pal.accent : 0x16FFFFFF, pal.ripple, 20));
                    }
                    updateEqDockVisual();
                }
            }
        });

        bassSlider.setOnChangeListener((fraction, isFinal) -> {
            int strength = Math.round(fraction * 1000f);
            bassValTv.setText((strength / 10) + "%");
            if (isFinal) {
                VortexGramAudioPlayer.setEqBassStrength(ctx, strength);
                refreshUi.run();
            } else {
                VortexGramAudioPlayer.setEqBassStrengthLive(ctx, strength);
            }
        });

        refreshUi.run();
        dlg.show();
    }


    private void syncAbAndBookmarksUi() {
        String key = lastTrackKey;
        int durSec = lastTrackDurSec;

        // 1. A-B repeat status chip & seekbar overlay
        int abState = VortexGramAudioPlayer.getAbStateForTrack(key);
        if (abState > 0) {
            abStatusChip.setText(VortexGramAudioPlayer.formatAbShortLabel(key));
            abStatusChip.setTextColor(abState == 2 ? currentAccentColor : 0xF2FFFFFF);
            abStatusChip.setBackground(VortexGramAudioPlayer.createRippleDrawable(
                ctx,
                VortexGramAudioPlayer.withAlpha(currentAccentColor, abState == 2 ? 48 : 30),
                0x3CFFFFFF,
                10
            ));
            abStatusChip.setVisibility(View.VISIBLE);
        } else {
            abStatusChip.setVisibility(View.GONE);
        }
        seekBar.setAbRange(
            VortexGramAudioPlayer.getAbStartFraction(key, durSec),
            VortexGramAudioPlayer.getAbEndFraction(key, durSec)
        );

        // 2. Track timestamp bookmarks icon & seekbar ticks
        float[] bmFracs = VortexGramAudioPlayer.getTrackBookmarkFractions(ctx, key, durSec);
        int bmCount = bmFracs != null ? bmFracs.length : 0;
        seekBar.setBookmarkFractions(bmFracs);
        if (bmCount != lastBookmarkCount) {
            lastBookmarkCount = bmCount;
            bookmarkBtn.setImageDrawable(createBookmarkIcon(
                bmCount > 0 ? currentAccentColor : 0xB8FFFFFF,
                bmCount > 0
            ));
        }
    }

    private void quickAddBookmark() {
        Object mc = VortexGramAudioPlayer.getMediaController();
        Object msgObj = VortexGramAudioPlayer.getPlayingMessageObject(mc);
        if (mc == null || msgObj == null) return;
        VortexGramAudioPlayer.TrackMeta meta = VortexGramAudioPlayer.extractTrackMeta(msgObj);
        if (meta.trackKey.isEmpty()) return;
        long posMs = Math.max(0L, VortexGramAudioPlayer.getCurrentPositionMs(mc, msgObj));
        VortexGramAudioPlayer.AudioBookmark bm = VortexGramAudioPlayer.addTrackBookmark(ctx, meta, posMs, "");
        if (bm != null) {
            lastBookmarkCount = -1;
            syncAbAndBookmarksUi();
            Toast.makeText(ctx,
                String.format(VortexGramLocales.t(ctx, "audio_bookmarks_added_toast"), formatTrackTime(bm.timeMs)),
                Toast.LENGTH_SHORT).show();
        }
    }

    private void showAbRepeatSheet() {
        final VortexGramAudioPlayer.SheetPalette pal = currentDarkPalette();
        LinearLayout root = VortexGramAudioPlayer.createSheetRoot(ctx, pal, 20, 20);

        LinearLayout hdr = new LinearLayout(ctx);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams hdrLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hdrLp.bottomMargin = dp(12);
        root.addView(hdr, hdrLp);

        TextView titleTvSheet = new TextView(ctx);
        titleTvSheet.setText(VortexGramLocales.t(ctx, "audio_ab_repeat"));
        titleTvSheet.setTextColor(pal.text);
        titleTvSheet.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18.5f);
        titleTvSheet.setTypeface(Typeface.DEFAULT_BOLD);
        hdr.addView(titleTvSheet, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final TextView livePosTv = new TextView(ctx);
        livePosTv.setTextColor(pal.accent);
        livePosTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        livePosTv.setTypeface(Typeface.DEFAULT_BOLD);
        livePosTv.setPadding(dp(10), dp(4), dp(10), dp(4));
        GradientDrawable liveBg = new GradientDrawable();
        liveBg.setColor(VortexGramAudioPlayer.withAlpha(pal.accent, 34));
        liveBg.setCornerRadius(dp(10));
        livePosTv.setBackground(liveBg);
        hdr.addView(livePosTv);

        final TextView aValTv = new TextView(ctx);
        final TextView bValTv = new TextView(ctx);
        final TextView jumpABtn = new TextView(ctx);
        final TextView clearAbBtn = new TextView(ctx);

        final Runnable[] refreshSheetRef = new Runnable[1];
        Runnable refreshSheet = () -> {
            Object mc = VortexGramAudioPlayer.getMediaController();
            Object msgObj = VortexGramAudioPlayer.getPlayingMessageObject(mc);
            long posMs = (mc != null && msgObj != null)
                ? Math.max(0L, VortexGramAudioPlayer.getCurrentPositionMs(mc, msgObj)) : 0L;
            livePosTv.setText(formatTrackTime(posMs));

            int st = VortexGramAudioPlayer.getAbStateForTrack(lastTrackKey);
            if (st >= 1) {
                aValTv.setText(formatTrackTime(VortexGramAudioPlayer.getAbStartMs()));
                aValTv.setTextColor(pal.accent);
            } else {
                aValTv.setText("--:--");
                aValTv.setTextColor(pal.sub);
            }
            if (st >= 2) {
                bValTv.setText(formatTrackTime(VortexGramAudioPlayer.getAbEndMs()));
                bValTv.setTextColor(pal.accent);
            } else {
                bValTv.setText("--:--");
                bValTv.setTextColor(pal.sub);
            }
            jumpABtn.setEnabled(st >= 1);
            jumpABtn.setAlpha(st >= 1 ? 1f : 0.42f);
            clearAbBtn.setEnabled(st >= 1);
            clearAbBtn.setAlpha(st >= 1 ? 1f : 0.42f);
            syncAbAndBookmarksUi();
        };
        refreshSheetRef[0] = refreshSheet;

        root.addView(buildAbPointRow(pal, VortexGramLocales.t(ctx, "audio_ab_point_a"), aValTv, true, refreshSheet));
        root.addView(buildAbPointRow(pal, VortexGramLocales.t(ctx, "audio_ab_point_b"), bValTv, false, refreshSheet));

        LinearLayout actionsRow = new LinearLayout(ctx);
        actionsRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams actLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        actLp.topMargin = dp(10);
        root.addView(actionsRow, actLp);

        jumpABtn.setText(VortexGramLocales.t(ctx, "audio_ab_jump_a"));
        jumpABtn.setTextColor(pal.text);
        jumpABtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        jumpABtn.setTypeface(Typeface.DEFAULT_BOLD);
        jumpABtn.setGravity(Gravity.CENTER);
        jumpABtn.setPadding(dp(12), dp(11), dp(12), dp(11));
        jumpABtn.setBackground(VortexGramAudioPlayer.createRippleDrawable(ctx, pal.surface, pal.ripple, 14));
        jumpABtn.setOnClickListener(v -> {
            if (VortexGramAudioPlayer.getAbStateForTrack(lastTrackKey) >= 1) {
                v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                VortexGramAudioPlayer.seekToTimestampMs(ctx, VortexGramAudioPlayer.getAbStartMs(), lastTrackDurSec);
            }
        });
        LinearLayout.LayoutParams jLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        jLp.rightMargin = dp(8);
        actionsRow.addView(jumpABtn, jLp);

        clearAbBtn.setText(VortexGramLocales.t(ctx, "audio_ab_clear"));
        clearAbBtn.setTextColor(0xFFFF8A80);
        clearAbBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        clearAbBtn.setTypeface(Typeface.DEFAULT_BOLD);
        clearAbBtn.setGravity(Gravity.CENTER);
        clearAbBtn.setPadding(dp(12), dp(11), dp(12), dp(11));
        clearAbBtn.setBackground(VortexGramAudioPlayer.createRippleDrawable(ctx, 0x26FF5252, pal.ripple, 14));
        clearAbBtn.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            VortexGramAudioPlayer.clearAbRepeat(ctx, "sheet_clear", true);
            refreshSheet.run();
        });
        actionsRow.addView(clearAbBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView hintTv = new TextView(ctx);
        hintTv.setText(VortexGramLocales.t(ctx, "audio_ab_hint"));
        hintTv.setTextColor(pal.sub);
        hintTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        hintTv.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hLp.topMargin = dp(12);
        root.addView(hintTv, hLp);

        final Dialog dlg = VortexGramAudioPlayer.createBottomSheetDialog(ctx, root, false, true);
        final Runnable ticker = new Runnable() {
            @Override
            public void run() {
                if (!dlg.isShowing()) return;
                refreshSheetRef[0].run();
                VortexGramAudioPlayer.mainHandler.postDelayed(this, 250L);
            }
        };
        dlg.setOnDismissListener(d -> VortexGramAudioPlayer.mainHandler.removeCallbacks(ticker));
        refreshSheet.run();
        dlg.show();
        VortexGramAudioPlayer.mainHandler.postDelayed(ticker, 250L);
    }

    private LinearLayout buildAbPointRow(
        final VortexGramAudioPlayer.SheetPalette pal,
        String label,
        TextView valTv,
        final boolean isPointA,
        final Runnable onChanged
    ) {
        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(dp(14), dp(10), dp(10), dp(10));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(pal.surface);
        bg.setCornerRadius(dp(14));
        card.setBackground(bg);
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cLp.bottomMargin = dp(8);
        card.setLayoutParams(cLp);

        LinearLayout left = new LinearLayout(ctx);
        left.setOrientation(LinearLayout.VERTICAL);
        card.addView(left, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView lblTv = new TextView(ctx);
        lblTv.setText(label);
        lblTv.setTextColor(pal.sub);
        lblTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        left.addView(lblTv);

        valTv.setText("--:--");
        valTv.setTextColor(pal.text);
        valTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
        valTv.setTypeface(Typeface.DEFAULT_BOLD);
        left.addView(valTv);

        TextView minusBtn = buildAbStepBtn(pal, "-1s", () -> {
            int st = VortexGramAudioPlayer.getAbStateForTrack(lastTrackKey);
            long base = (isPointA && st >= 1) ? VortexGramAudioPlayer.getAbStartMs()
                : (!isPointA && st >= 2) ? VortexGramAudioPlayer.getAbEndMs() : -1L;
            if (base < 0L) {
                Object mc = VortexGramAudioPlayer.getMediaController();
                Object msgObj = VortexGramAudioPlayer.getPlayingMessageObject(mc);
                base = (mc != null && msgObj != null) ? Math.max(0L, VortexGramAudioPlayer.getCurrentPositionMs(mc, msgObj)) : 0L;
            }
            if (isPointA) {
                VortexGramAudioPlayer.setAbPointA(ctx, Math.max(0L, base - 1000L));
            } else {
                VortexGramAudioPlayer.setAbPointB(ctx, Math.max(0L, base - 1000L));
            }
            onChanged.run();
        });
        LinearLayout.LayoutParams mLp = new LinearLayout.LayoutParams(dp(42), dp(34));
        mLp.rightMargin = dp(6);
        card.addView(minusBtn, mLp);

        TextView nowBtn = new TextView(ctx);
        nowBtn.setText(VortexGramLocales.t(ctx, "audio_ab_set_now"));
        nowBtn.setTextColor(0xFFFFFFFF);
        nowBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        nowBtn.setTypeface(Typeface.DEFAULT_BOLD);
        nowBtn.setGravity(Gravity.CENTER);
        nowBtn.setPadding(dp(12), 0, dp(12), 0);
        nowBtn.setBackground(VortexGramAudioPlayer.createRippleDrawable(
            ctx, VortexGramAudioPlayer.withAlpha(pal.accent, 60), pal.ripple, 10));
        nowBtn.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            Object mc = VortexGramAudioPlayer.getMediaController();
            Object msgObj = VortexGramAudioPlayer.getPlayingMessageObject(mc);
            if (mc == null || msgObj == null) return;
            long posMs = Math.max(0L, VortexGramAudioPlayer.getCurrentPositionMs(mc, msgObj));
            if (isPointA) {
                VortexGramAudioPlayer.setAbPointA(ctx, posMs);
            } else {
                VortexGramAudioPlayer.setAbPointB(ctx, posMs);
            }
            onChanged.run();
        });
        LinearLayout.LayoutParams nLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(34));
        nLp.rightMargin = dp(6);
        card.addView(nowBtn, nLp);

        TextView plusBtn = buildAbStepBtn(pal, "+1s", () -> {
            int st = VortexGramAudioPlayer.getAbStateForTrack(lastTrackKey);
            long base = (isPointA && st >= 1) ? VortexGramAudioPlayer.getAbStartMs()
                : (!isPointA && st >= 2) ? VortexGramAudioPlayer.getAbEndMs() : -1L;
            if (base < 0L) {
                Object mc = VortexGramAudioPlayer.getMediaController();
                Object msgObj = VortexGramAudioPlayer.getPlayingMessageObject(mc);
                base = (mc != null && msgObj != null) ? Math.max(0L, VortexGramAudioPlayer.getCurrentPositionMs(mc, msgObj)) : 0L;
            }
            if (isPointA) {
                VortexGramAudioPlayer.setAbPointA(ctx, base + 1000L);
            } else {
                VortexGramAudioPlayer.setAbPointB(ctx, base + 1000L);
            }
            onChanged.run();
        });
        card.addView(plusBtn, new LinearLayout.LayoutParams(dp(42), dp(34)));

        return card;
    }

    private TextView buildAbStepBtn(VortexGramAudioPlayer.SheetPalette pal, String text, Runnable onClick) {
        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextColor(pal.text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setGravity(Gravity.CENTER);
        tv.setBackground(VortexGramAudioPlayer.createRippleDrawable(ctx, 0x22FFFFFF, pal.ripple, 10));
        tv.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            onClick.run();
        });
        return tv;
    }

    private void showTrackBookmarksSheet() {
        final VortexGramAudioPlayer.SheetPalette pal = currentDarkPalette();
        LinearLayout root = VortexGramAudioPlayer.createSheetRoot(ctx, pal, 18, 18);

        LinearLayout hdr = new LinearLayout(ctx);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams hdrLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hdrLp.bottomMargin = dp(10);
        root.addView(hdr, hdrLp);

        LinearLayout hdrLeft = new LinearLayout(ctx);
        hdrLeft.setOrientation(LinearLayout.VERTICAL);
        hdr.addView(hdrLeft, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView sheetTitle = new TextView(ctx);
        sheetTitle.setText(VortexGramLocales.t(ctx, "audio_bookmarks_title"));
        sheetTitle.setTextColor(pal.text);
        sheetTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18.5f);
        sheetTitle.setTypeface(Typeface.DEFAULT_BOLD);
        hdrLeft.addView(sheetTitle);

        TextView sheetSub = new TextView(ctx);
        sheetSub.setText(titleTv.getText());
        sheetSub.setTextColor(pal.sub);
        sheetSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        sheetSub.setSingleLine(true);
        sheetSub.setEllipsize(TextUtils.TruncateAt.END);
        hdrLeft.addView(sheetSub);

        final TextView addNowBtn = new TextView(ctx);
        addNowBtn.setTextColor(0xFFFFFFFF);
        addNowBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        addNowBtn.setTypeface(Typeface.DEFAULT_BOLD);
        addNowBtn.setGravity(Gravity.CENTER);
        addNowBtn.setSingleLine(true);
        addNowBtn.setPadding(dp(12), dp(10), dp(12), dp(10));
        addNowBtn.setBackground(VortexGramAudioPlayer.createRippleDrawable(
            ctx, VortexGramAudioPlayer.withAlpha(pal.accent, 64), pal.ripple, 14));

        TextView addNoteBtn = new TextView(ctx);
        addNoteBtn.setText(VortexGramLocales.t(ctx, "audio_bookmarks_add_note"));
        addNoteBtn.setTextColor(pal.text);
        addNoteBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        addNoteBtn.setTypeface(Typeface.DEFAULT_BOLD);
        addNoteBtn.setGravity(Gravity.CENTER);
        addNoteBtn.setSingleLine(true);
        addNoteBtn.setPadding(dp(12), dp(10), dp(12), dp(10));
        addNoteBtn.setBackground(VortexGramAudioPlayer.createRippleDrawable(ctx, pal.surface, pal.ripple, 14));

        LinearLayout addRow = new LinearLayout(ctx);
        addRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams arLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        arLp.bottomMargin = dp(12);
        root.addView(addRow, arLp);

        LinearLayout.LayoutParams anLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.3f);
        anLp.rightMargin = dp(8);
        addRow.addView(addNowBtn, anLp);
        addRow.addView(addNoteBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        ScrollView scroll = new ScrollView(ctx);
        scroll.setVerticalScrollBarEnabled(false);
        final LinearLayout listBox = new LinearLayout(ctx);
        listBox.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(listBox, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        int maxH = Math.min(dp(340), (int) (ctx.getResources().getDisplayMetrics().heightPixels * 0.45f));
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, maxH));

        final TextView clearAllBtn = new TextView(ctx);
        clearAllBtn.setText(VortexGramLocales.t(ctx, "audio_bookmarks_clear_all"));
        clearAllBtn.setTextColor(0xFFFF8A80);
        clearAllBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        clearAllBtn.setTypeface(Typeface.DEFAULT_BOLD);
        clearAllBtn.setGravity(Gravity.CENTER);
        clearAllBtn.setPadding(dp(12), dp(10), dp(12), dp(10));
        clearAllBtn.setBackground(VortexGramAudioPlayer.createRippleDrawable(ctx, 0x22FF5252, pal.ripple, 12));
        LinearLayout.LayoutParams clrLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clrLp.topMargin = dp(10);
        clearAllBtn.setVisibility(View.GONE);
        root.addView(clearAllBtn, clrLp);

        final Dialog dlg = VortexGramAudioPlayer.createBottomSheetDialog(ctx, root, false, true);

        final Runnable[] renderListRef = new Runnable[1];
        Runnable renderList = () -> {
            listBox.removeAllViews();
            List<VortexGramAudioPlayer.AudioBookmark> items =
                VortexGramAudioPlayer.getTrackBookmarks(ctx, lastTrackKey);
            if (items.isEmpty()) {
                TextView emptyTv = new TextView(ctx);
                emptyTv.setText(VortexGramLocales.t(ctx, "audio_bookmarks_empty"));
                emptyTv.setTextColor(pal.text);
                emptyTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
                emptyTv.setGravity(Gravity.CENTER);
                emptyTv.setPadding(dp(12), dp(26), dp(12), dp(6));
                listBox.addView(emptyTv);

                TextView hintTv = new TextView(ctx);
                hintTv.setText(VortexGramLocales.t(ctx, "audio_bookmarks_hint"));
                hintTv.setTextColor(pal.sub);
                hintTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
                hintTv.setGravity(Gravity.CENTER);
                hintTv.setPadding(dp(16), 0, dp(16), dp(18));
                listBox.addView(hintTv);
                clearAllBtn.setVisibility(View.GONE);
            } else {
                for (int i = 0; i < items.size(); i++) {
                    final VortexGramAudioPlayer.AudioBookmark bm = items.get(i);
                    final int idx = i + 1;
                    LinearLayout row = new LinearLayout(ctx);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    row.setPadding(dp(12), dp(10), dp(8), dp(10));
                    row.setBackground(VortexGramAudioPlayer.createRippleDrawable(ctx, pal.surface, pal.ripple, 14));
                    LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    rLp.bottomMargin = dp(8);

                    TextView tsBadge = new TextView(ctx);
                    tsBadge.setText(formatTrackTime(bm.timeMs));
                    tsBadge.setTextColor(pal.accent);
                    tsBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
                    tsBadge.setTypeface(Typeface.DEFAULT_BOLD);
                    tsBadge.setPadding(dp(8), dp(4), dp(8), dp(4));
                    GradientDrawable tsBg = new GradientDrawable();
                    tsBg.setColor(VortexGramAudioPlayer.withAlpha(pal.accent, 34));
                    tsBg.setCornerRadius(dp(9));
                    tsBadge.setBackground(tsBg);
                    LinearLayout.LayoutParams tsLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    tsLp.rightMargin = dp(10);
                    row.addView(tsBadge, tsLp);

                    TextView noteTv = new TextView(ctx);
                    String label = !bm.note.isEmpty()
                        ? bm.note
                        : String.format(VortexGramLocales.t(ctx, "audio_bookmarks_default_label"), idx);
                    noteTv.setText(label);
                    noteTv.setTextColor(bm.note.isEmpty() ? pal.sub : pal.text);
                    noteTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
                    noteTv.setSingleLine(true);
                    noteTv.setEllipsize(TextUtils.TruncateAt.END);
                    row.addView(noteTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                    ImageView editBtn = buildCleanIconBtn(createEditNoteIcon(pal.sub), 7);
                    editBtn.setOnClickListener(v -> {
                        v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                        showBookmarkNoteDialog(bm.timeMs, bm.id, bm.note, () -> {
                            lastBookmarkCount = -1;
                            syncAbAndBookmarksUi();
                            renderListRef[0].run();
                        });
                    });
                    row.addView(editBtn, new LinearLayout.LayoutParams(dp(34), dp(34)));

                    ImageView delBtn = buildCleanIconBtn(createDeleteTrashIcon(0xCCFF8A80), 7);
                    delBtn.setOnClickListener(v -> {
                        v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                        if (VortexGramAudioPlayer.deleteTrackBookmark(ctx, lastTrackKey, bm.id)) {
                            lastBookmarkCount = -1;
                            syncAbAndBookmarksUi();
                            renderListRef[0].run();
                            Toast.makeText(ctx, VortexGramLocales.t(ctx, "audio_bookmarks_deleted_toast"), Toast.LENGTH_SHORT).show();
                        }
                    });
                    row.addView(delBtn, new LinearLayout.LayoutParams(dp(34), dp(34)));

                    row.setOnClickListener(v -> {
                        v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                        VortexGramAudioPlayer.seekToTimestampMs(ctx, bm.timeMs, lastTrackDurSec);
                        VortexGramLogManager.i(ctx, "[VortexPlayer] bookmark_jump ms=" + bm.timeMs);
                        dlg.dismiss();
                    });
                    listBox.addView(row, rLp);
                }
                clearAllBtn.setVisibility(items.size() >= 2 ? View.VISIBLE : View.GONE);
            }
        };
        renderListRef[0] = renderList;

        addNowBtn.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            quickAddBookmark();
            renderList.run();
        });

        addNoteBtn.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            Object mc = VortexGramAudioPlayer.getMediaController();
            Object msgObj = VortexGramAudioPlayer.getPlayingMessageObject(mc);
            long posMs = (mc != null && msgObj != null)
                ? Math.max(0L, VortexGramAudioPlayer.getCurrentPositionMs(mc, msgObj)) : 0L;
            showBookmarkNoteDialog(posMs, -1L, "", () -> {
                lastBookmarkCount = -1;
                syncAbAndBookmarksUi();
                renderList.run();
            });
        });

        clearAllBtn.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            if (VortexGramAudioPlayer.clearTrackBookmarks(ctx, lastTrackKey) > 0) {
                lastBookmarkCount = -1;
                syncAbAndBookmarksUi();
                renderList.run();
                Toast.makeText(ctx, VortexGramLocales.t(ctx, "audio_bookmarks_cleared_toast"), Toast.LENGTH_SHORT).show();
            }
        });

        final Runnable updateAddLabel = new Runnable() {
            @Override
            public void run() {
                if (!dlg.isShowing()) return;
                Object mc = VortexGramAudioPlayer.getMediaController();
                Object msgObj = VortexGramAudioPlayer.getPlayingMessageObject(mc);
                long posMs = (mc != null && msgObj != null)
                    ? Math.max(0L, VortexGramAudioPlayer.getCurrentPositionMs(mc, msgObj)) : 0L;
                addNowBtn.setText(String.format(
                    VortexGramLocales.t(ctx, "audio_bookmarks_add_now"), formatTrackTime(posMs)));
                VortexGramAudioPlayer.mainHandler.postDelayed(this, 400L);
            }
        };
        dlg.setOnDismissListener(d -> VortexGramAudioPlayer.mainHandler.removeCallbacks(updateAddLabel));

        Object initMc = VortexGramAudioPlayer.getMediaController();
        Object initMsg = VortexGramAudioPlayer.getPlayingMessageObject(initMc);
        long initPos = (initMc != null && initMsg != null)
            ? Math.max(0L, VortexGramAudioPlayer.getCurrentPositionMs(initMc, initMsg)) : 0L;
        addNowBtn.setText(String.format(
            VortexGramLocales.t(ctx, "audio_bookmarks_add_now"), formatTrackTime(initPos)));
        renderList.run();
        dlg.show();
        VortexGramAudioPlayer.mainHandler.postDelayed(updateAddLabel, 400L);
    }

    private void showBookmarkNoteDialog(final long timeMs, final long editBookmarkId, String initialNote, final Runnable onDone) {
        final VortexGramAudioPlayer.SheetPalette pal = currentDarkPalette();
        LinearLayout root = VortexGramAudioPlayer.createSheetRoot(ctx, pal, 20, 20);

        TextView title = new TextView(ctx);
        title.setText(VortexGramLocales.t(ctx, "audio_bookmarks_title") + " · " + formatTrackTime(timeMs));
        title.setTextColor(pal.text);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tLp.bottomMargin = dp(12);
        root.addView(title, tLp);

        final EditText input = new EditText(ctx);
        input.setHint(VortexGramLocales.t(ctx, "audio_bookmarks_note_hint"));
        input.setHintTextColor(pal.sub);
        input.setTextColor(pal.text);
        input.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        input.setImeOptions(EditorInfo.IME_ACTION_DONE);
        input.setPadding(dp(14), dp(12), dp(14), dp(12));
        GradientDrawable inBg = new GradientDrawable();
        inBg.setColor(pal.surface);
        inBg.setCornerRadius(dp(12));
        input.setBackground(inBg);
        if (initialNote != null && !initialNote.isEmpty()) {
            input.setText(initialNote);
            input.setSelection(initialNote.length());
        }
        LinearLayout.LayoutParams inLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        inLp.bottomMargin = dp(12);
        root.addView(input, inLp);

        final Dialog dlg = VortexGramAudioPlayer.createBottomSheetDialog(ctx, root, true, true);

        // Quick A/B integration directly from an existing bookmark timestamp
        LinearLayout abRow = new LinearLayout(ctx);
        abRow.setVisibility(editBookmarkId >= 0L ? View.VISIBLE : View.GONE);
        abRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams abLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        abLp.bottomMargin = dp(12);
        root.addView(abRow, abLp);

        TextView setABtn = new TextView(ctx);
        setABtn.setText(VortexGramLocales.t(ctx, "audio_bookmarks_set_a"));
        setABtn.setTextColor(pal.accent);
        setABtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        setABtn.setTypeface(Typeface.DEFAULT_BOLD);
        setABtn.setGravity(Gravity.CENTER);
        setABtn.setPadding(dp(10), dp(8), dp(10), dp(8));
        setABtn.setBackground(VortexGramAudioPlayer.createRippleDrawable(
            ctx, VortexGramAudioPlayer.withAlpha(pal.accent, 30), pal.ripple, 10));
        setABtn.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            if (VortexGramAudioPlayer.setAbPointA(ctx, timeMs)) {
                Toast.makeText(ctx,
                    String.format(VortexGramLocales.t(ctx, "audio_ab_set_a_toast"), formatTrackTime(timeMs)),
                    Toast.LENGTH_SHORT).show();
                syncAbAndBookmarksUi();
                dlg.dismiss();
            }
        });
        LinearLayout.LayoutParams saLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        saLp.rightMargin = dp(8);
        abRow.addView(setABtn, saLp);

        TextView setBBtn = new TextView(ctx);
        setBBtn.setText(VortexGramLocales.t(ctx, "audio_bookmarks_set_b"));
        setBBtn.setTextColor(pal.accent);
        setBBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        setBBtn.setTypeface(Typeface.DEFAULT_BOLD);
        setBBtn.setGravity(Gravity.CENTER);
        setBBtn.setPadding(dp(10), dp(8), dp(10), dp(8));
        setBBtn.setBackground(VortexGramAudioPlayer.createRippleDrawable(
            ctx, VortexGramAudioPlayer.withAlpha(pal.accent, 30), pal.ripple, 10));
        setBBtn.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            if (VortexGramAudioPlayer.setAbPointB(ctx, timeMs)) {
                Toast.makeText(ctx,
                    String.format(VortexGramLocales.t(ctx, "audio_ab_active_toast"),
                        formatTrackTime(VortexGramAudioPlayer.getAbStartMs()),
                        formatTrackTime(VortexGramAudioPlayer.getAbEndMs())),
                    Toast.LENGTH_SHORT).show();
                syncAbAndBookmarksUi();
                dlg.dismiss();
            }
        });
        abRow.addView(setBBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout btnRow = new LinearLayout(ctx);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        root.addView(btnRow, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView cancelBtn = new TextView(ctx);
        cancelBtn.setText(VortexGramLocales.t(ctx, "audio_bookmarks_cancel"));
        cancelBtn.setTextColor(pal.sub);
        cancelBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        cancelBtn.setTypeface(Typeface.DEFAULT_BOLD);
        cancelBtn.setGravity(Gravity.CENTER);
        cancelBtn.setPadding(dp(12), dp(11), dp(12), dp(11));
        cancelBtn.setBackground(VortexGramAudioPlayer.createRippleDrawable(ctx, pal.surface, pal.ripple, 12));
        cancelBtn.setOnClickListener(v -> dlg.dismiss());
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        cLp.rightMargin = dp(8);
        btnRow.addView(cancelBtn, cLp);

        Runnable commitAction = () -> {
            String txt = input.getText() != null ? input.getText().toString().trim() : "";
            if (editBookmarkId >= 0L) {
                VortexGramAudioPlayer.updateTrackBookmarkNote(ctx, lastTrackKey, editBookmarkId, txt);
            } else {
                Object mc = VortexGramAudioPlayer.getMediaController();
                Object msgObj = VortexGramAudioPlayer.getPlayingMessageObject(mc);
                if (msgObj != null) {
                    VortexGramAudioPlayer.TrackMeta meta = VortexGramAudioPlayer.extractTrackMeta(msgObj);
                    VortexGramAudioPlayer.AudioBookmark bm = VortexGramAudioPlayer.addTrackBookmark(ctx, meta, timeMs, txt);
                    if (bm != null) {
                        Toast.makeText(ctx,
                            String.format(VortexGramLocales.t(ctx, "audio_bookmarks_added_toast"), formatTrackTime(bm.timeMs)),
                            Toast.LENGTH_SHORT).show();
                    }
                }
            }
            if (onDone != null) onDone.run();
            dlg.dismiss();
        };

        TextView saveBtn = new TextView(ctx);
        saveBtn.setText(VortexGramLocales.t(ctx, "audio_bookmarks_save"));
        saveBtn.setTextColor(0xFFFFFFFF);
        saveBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        saveBtn.setTypeface(Typeface.DEFAULT_BOLD);
        saveBtn.setGravity(Gravity.CENTER);
        saveBtn.setPadding(dp(12), dp(11), dp(12), dp(11));
        saveBtn.setBackground(VortexGramAudioPlayer.createRippleDrawable(
            ctx, VortexGramAudioPlayer.withAlpha(pal.accent, 74), pal.ripple, 12));
        saveBtn.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            commitAction.run();
        });
        btnRow.addView(saveBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        input.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                commitAction.run();
                return true;
            }
            return false;
        });

        dlg.show();
        input.requestFocus();
    }

    private void showVortexMenuSheet() {
        VortexGramAudioPlayer.SheetPalette pal = currentDarkPalette();
        LinearLayout root = VortexGramAudioPlayer.createSheetRoot(ctx, pal, 18, 18);

        LinearLayout trackHdr = new LinearLayout(ctx);
        trackHdr.setOrientation(LinearLayout.HORIZONTAL);
        trackHdr.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams thLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        thLp.bottomMargin = dp(14);
        root.addView(trackHdr, thLp);

        ImageView miniCover = new ImageView(ctx);
        miniCover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        if (lastCoverBmp != null && !lastCoverBmp.isRecycled()) {
            miniCover.setImageBitmap(lastCoverBmp);
        } else {
            GradientDrawable mb = new GradientDrawable();
            mb.setColor(pal.surface);
            mb.setCornerRadius(dp(10));
            miniCover.setBackground(mb);
            miniCover.setPadding(dp(10), dp(10), dp(10), dp(10));
            miniCover.setImageDrawable(createMusicNoteIcon(pal.sub));
        }
        if (Build.VERSION.SDK_INT >= 21) {
            miniCover.setOutlineProvider(new ViewOutlineProvider() {
                @Override
                public void getOutline(View view, Outline outline) {
                    outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dp(10));
                }
            });
            miniCover.setClipToOutline(true);
        }
        LinearLayout.LayoutParams mcLp = new LinearLayout.LayoutParams(dp(44), dp(44));
        mcLp.rightMargin = dp(12);
        trackHdr.addView(miniCover, mcLp);

        LinearLayout hdrTxt = new LinearLayout(ctx);
        hdrTxt.setOrientation(LinearLayout.VERTICAL);
        trackHdr.addView(hdrTxt, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView ht = new TextView(ctx);
        ht.setText(titleTv.getText());
        ht.setTextColor(pal.text);
        ht.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
        ht.setTypeface(Typeface.DEFAULT_BOLD);
        ht.setSingleLine(true);
        ht.setEllipsize(TextUtils.TruncateAt.END);
        hdrTxt.addView(ht);

        if (artistTv.getText().length() > 0) {
            TextView ha = new TextView(ctx);
            ha.setText(artistTv.getText());
            ha.setTextColor(pal.sub);
            ha.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
            ha.setSingleLine(true);
            ha.setEllipsize(TextUtils.TruncateAt.END);
            hdrTxt.addView(ha);
        }

        View div = new View(ctx);
        div.setBackgroundColor(pal.divider);
        LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        divLp.bottomMargin = dp(8);
        root.addView(div, divLp);

        final Dialog dlg = VortexGramAudioPlayer.createBottomSheetDialog(ctx, root, false, true);

        root.addView(buildDarkMenuRow(
            pal,
            VortexGramAudioPlayer.createProfileMusicIcon(ctx, pal.text),
            VortexGramLocales.t(ctx, "audio_player_add_profile"),
            "",
            () -> { dlg.dismiss(); triggerProfileToggle(); }
        ));

        root.addView(buildDarkMenuRow(
            pal,
            createEqIcon(pal.text),
            VortexGramLocales.t(ctx, "audio_player_eq"),
            VortexGramAudioPlayer.isEqEnabled(ctx) ? "ON" : "",
            () -> { dlg.dismiss(); showEqualizerSheet(); }
        ));

        root.addView(buildDarkMenuRow(
            pal,
            createSpeedGaugeIcon(pal.text),
            VortexGramLocales.t(ctx, "audio_player_speed"),
            formatSpeedShort(VortexGramAudioPlayer.getPlaybackSpeed()),
            () -> { dlg.dismiss(); showSpeedPickerSheet(); }
        ));

        String timerSub = VortexGramAudioPlayer.isSleepTimerActive()
            ? VortexGramAudioPlayer.formatSleepBadgeText(ctx) : "";
        LinearLayout sleepMenuRow = buildDarkMenuRow(
            pal,
            VortexGramAudioPlayer.createSleepTimerIcon(ctx, pal.text, 2.0f),
            VortexGramLocales.t(ctx, "audio_sleep_timer_menu"),
            timerSub,
            () -> { dlg.dismiss(); VortexGramAudioPlayer.showSleepTimerDialog(ctx, currentDarkPalette()); }
        );
        final TextView sleepMenuTrailing = (TextView) sleepMenuRow.getTag();
        root.addView(sleepMenuRow);

        int qCount = VortexGramAudioPlayer.getPlaylist().size();
        root.addView(buildDarkMenuRow(
            pal,
            createQueuePlayIcon(pal.text),
            VortexGramLocales.t(ctx, "audio_player_queue"),
            qCount > 0 ? String.valueOf(qCount) : "",
            () -> { dlg.dismiss(); showQueueSheet(); }
        ));

        String abTrail = VortexGramAudioPlayer.formatAbShortLabel(lastTrackKey);
        root.addView(buildDarkMenuRow(
            pal,
            createAbLoopIcon(abTrail.isEmpty() ? pal.text : pal.accent),
            VortexGramLocales.t(ctx, "audio_ab_repeat"),
            abTrail,
            () -> { dlg.dismiss(); showAbRepeatSheet(); }
        ));

        int bmCount = VortexGramAudioPlayer.getTrackBookmarks(ctx, lastTrackKey).size();
        root.addView(buildDarkMenuRow(
            pal,
            createBookmarkIcon(bmCount > 0 ? pal.accent : pal.text, bmCount > 0),
            VortexGramLocales.t(ctx, "audio_bookmarks_title"),
            bmCount > 0 ? String.valueOf(bmCount) : "",
            () -> { dlg.dismiss(); showTrackBookmarksSheet(); }
        ));

        root.addView(buildDarkMenuRow(
            pal,
            createMoreDotsIcon(pal.text),
            VortexGramLocales.t(ctx, "audio_player_more_tg"),
            "",
            () -> {
                dlg.dismiss();
                VortexGramLogManager.i(ctx, "[VortexPlayer] transport=native_menu");
                triggerNativeButton(4);
            }
        ));

        final Runnable menuTimerTick = new Runnable() {
            @Override
            public void run() {
                if (!dlg.isShowing() || sleepMenuTrailing == null) return;
                if (VortexGramAudioPlayer.isSleepTimerActive()) {
                    sleepMenuTrailing.setText(VortexGramAudioPlayer.formatSleepBadgeText(ctx));
                    sleepMenuTrailing.setVisibility(View.VISIBLE);
                    VortexGramAudioPlayer.mainHandler.postDelayed(this, 500L);
                } else {
                    sleepMenuTrailing.setText("");
                    sleepMenuTrailing.setVisibility(View.GONE);
                }
            }
        };
        dlg.setOnDismissListener(d -> VortexGramAudioPlayer.mainHandler.removeCallbacks(menuTimerTick));
        dlg.show();
        if (VortexGramAudioPlayer.isSleepTimerActive()) {
            VortexGramAudioPlayer.mainHandler.postDelayed(menuTimerTick, 500L);
        }
    }

    private LinearLayout buildDarkMenuRow(
        VortexGramAudioPlayer.SheetPalette pal,
        Drawable icon,
        String label,
        String trailing,
        Runnable onClick
    ) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(12), dp(12), dp(12), dp(12));
        row.setBackground(VortexGramAudioPlayer.createRippleDrawable(ctx, Color.TRANSPARENT, pal.ripple, 14));
        row.setClickable(true);

        ImageView iv = new ImageView(ctx);
        iv.setImageDrawable(icon);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        LinearLayout.LayoutParams iLp = new LinearLayout.LayoutParams(dp(22), dp(22));
        iLp.rightMargin = dp(14);
        row.addView(iv, iLp);

        TextView tv = new TextView(ctx);
        tv.setText(label);
        tv.setTextColor(pal.text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
        row.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView tr = new TextView(ctx);
        tr.setTextColor(pal.accent);
        tr.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        tr.setTypeface(Typeface.DEFAULT_BOLD);
        if (trailing != null && !trailing.isEmpty()) {
            tr.setText(trailing);
            tr.setVisibility(View.VISIBLE);
        } else {
            tr.setVisibility(View.GONE);
        }
        row.addView(tr);
        row.setTag(tr);

        row.setOnClickListener(v -> onClick.run());
        return row;
    }

    private void showSpeedPickerSheet() {
        VortexGramAudioPlayer.SheetPalette pal = currentDarkPalette();
        LinearLayout root = VortexGramAudioPlayer.createSheetRoot(ctx, pal, 20, 20);

        TextView title = new TextView(ctx);
        title.setText(VortexGramLocales.t(ctx, "audio_player_speed"));
        title.setTextColor(pal.text);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18.5f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tLp.bottomMargin = dp(16);
        root.addView(title, tLp);

        final Dialog dlg = VortexGramAudioPlayer.createBottomSheetDialog(ctx, root, false, true);
        float curSpeed = VortexGramAudioPlayer.getPlaybackSpeed();

        float[][] rows = new float[][] {
            { 0.5f, 0.75f, 1.0f, 1.25f },
            { 1.5f, 1.75f, 2.0f }
        };

        for (float[] rVals : rows) {
            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(46));
            rLp.bottomMargin = dp(10);
            for (int i = 0; i < rVals.length; i++) {
                final float spd = rVals[i];
                boolean selected = Math.abs(curSpeed - spd) < 0.04f;
                int bg = selected ? pal.accent : pal.surface;
                int fg = selected ? pal.accentText : pal.text;
                TextView btn = VortexGramAudioPlayer.buildSheetButton(
                    ctx, formatSpeedShort(spd), bg, fg, pal.ripple, 14);
                btn.setOnClickListener(v -> {
                    if (VortexGramAudioPlayer.setPlaybackSpeed(ctx, spd)) {
                        speedBtn.setText(formatSpeedShort(spd));
                        styleSpeedButton(Math.abs(spd - 1.0f) > 0.04f);
                    }
                    dlg.dismiss();
                });
                LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
                if (i > 0) bLp.leftMargin = dp(8);
                row.addView(btn, bLp);
            }
            root.addView(row, rLp);
        }

        TextView closeBtn = VortexGramAudioPlayer.buildSheetButton(ctx,
            VortexGramLocales.t(ctx, "btn_close"), pal.surface, pal.sub, pal.ripple, 14);
        closeBtn.setOnClickListener(v -> dlg.dismiss());
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46));
        cLp.topMargin = dp(4);
        root.addView(closeBtn, cLp);

        dlg.show();
    }

    private void showQueueSheet() {
        VortexGramAudioPlayer.SheetPalette pal = currentDarkPalette();
        LinearLayout root = VortexGramAudioPlayer.createSheetRoot(ctx, pal, 18, 16);

        final List<Object> playlist = VortexGramAudioPlayer.getPlaylist();
        VortexGramLogManager.i(ctx, "[VortexPlayer] queue_open size=" + playlist.size());

        LinearLayout hdr = new LinearLayout(ctx);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hLp.bottomMargin = dp(12);
        root.addView(hdr, hLp);

        TextView title = new TextView(ctx);
        title.setText(VortexGramLocales.t(ctx, "audio_player_queue") + " (" + playlist.size() + ")");
        title.setTextColor(pal.text);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18.5f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        hdr.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final Dialog dlg = VortexGramAudioPlayer.createBottomSheetDialog(ctx, root, false, true);

        if (playlist.isEmpty()) {
            TextView empty = new TextView(ctx);
            empty.setText(VortexGramLocales.t(ctx, "audio_player_queue_empty"));
            empty.setTextColor(pal.sub);
            empty.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(dp(12), dp(28), dp(12), dp(28));
            root.addView(empty);
        } else {
            Object mc = VortexGramAudioPlayer.getMediaController();
            Object curMsg = VortexGramAudioPlayer.getPlayingMessageObject(mc);
            String curKey = VortexGramAudioPlayer.extractTrackMeta(curMsg).trackKey;

            ScrollView sv = new ScrollView(ctx);
            sv.setVerticalScrollBarEnabled(false);
            LinearLayout listCol = new LinearLayout(ctx);
            listCol.setOrientation(LinearLayout.VERTICAL);
            sv.addView(listCol, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            int maxH = Math.min(dp(400), (int) (ctx.getResources().getDisplayMetrics().heightPixels * 0.54f));
            root.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, maxH));

            final View[] activeRowHolder = new View[1];
            int limit = Math.min(playlist.size(), 120);
            for (int i = 0; i < limit; i++) {
                final int idx = i;
                final Object itemObj = playlist.get(i);
                VortexGramAudioPlayer.TrackMeta m = VortexGramAudioPlayer.extractTrackMeta(itemObj);
                boolean isCurrent = (itemObj == curMsg) || (!curKey.isEmpty() && curKey.equals(m.trackKey));

                LinearLayout row = new LinearLayout(ctx);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(12), dp(10), dp(12), dp(10));
                int rowBg = isCurrent ? VortexGramAudioPlayer.withAlpha(pal.accent, 36) : Color.TRANSPARENT;
                row.setBackground(VortexGramAudioPlayer.createRippleDrawable(ctx, rowBg, pal.ripple, 12));
                row.setClickable(true);

                if (isCurrent) {
                    activeRowHolder[0] = row;
                    ImageView barsIv = new ImageView(ctx);
                    barsIv.setImageDrawable(createNowPlayingBarsIcon(pal.accent));
                    barsIv.setScaleType(ImageView.ScaleType.FIT_CENTER);
                    LinearLayout.LayoutParams nLp = new LinearLayout.LayoutParams(dp(20), dp(18));
                    nLp.leftMargin = dp(3);
                    nLp.rightMargin = dp(13);
                    row.addView(barsIv, nLp);
                } else {
                    TextView numTv = new TextView(ctx);
                    numTv.setText(String.valueOf(i + 1));
                    numTv.setTextColor(pal.sub);
                    numTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
                    numTv.setGravity(Gravity.CENTER);
                    LinearLayout.LayoutParams nLp = new LinearLayout.LayoutParams(dp(26), ViewGroup.LayoutParams.WRAP_CONTENT);
                    nLp.rightMargin = dp(10);
                    row.addView(numTv, nLp);
                }

                LinearLayout col = new LinearLayout(ctx);
                col.setOrientation(LinearLayout.VERTICAL);
                row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                TextView tTv = new TextView(ctx);
                String tName = !m.rawTitle.isEmpty() ? m.rawTitle : m.cleanTitle;
                tTv.setText(tName.isEmpty() ? ("Track #" + (i + 1)) : tName);
                tTv.setTextColor(isCurrent ? pal.accent : pal.text);
                tTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
                tTv.setTypeface(isCurrent ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
                tTv.setSingleLine(true);
                tTv.setEllipsize(TextUtils.TruncateAt.END);
                col.addView(tTv);

                String aName = !m.rawArtist.isEmpty() ? m.rawArtist : m.cleanArtist;
                if (!aName.isEmpty()) {
                    TextView aTv = new TextView(ctx);
                    aTv.setText(aName);
                    aTv.setTextColor(pal.sub);
                    aTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
                    aTv.setSingleLine(true);
                    aTv.setEllipsize(TextUtils.TruncateAt.END);
                    col.addView(aTv);
                }

                if (m.durationSec > 0) {
                    TextView dTv = new TextView(ctx);
                    dTv.setText(formatTrackTime(m.durationSec * 1000L));
                    dTv.setTextColor(pal.sub);
                    dTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
                    LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    dLp.leftMargin = dp(8);
                    row.addView(dTv, dLp);
                }

                row.setOnClickListener(v -> {
                    VortexGramLogManager.i(ctx, "[VortexPlayer] queue_pick idx=" + idx);
                    VortexGramAudioPlayer.playQueueItem(ctx, itemObj);
                    dlg.dismiss();
                });

                listCol.addView(row, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            }
            if (activeRowHolder[0] != null) {
                sv.post(() -> {
                    int targetY = Math.max(0, activeRowHolder[0].getTop() - (sv.getHeight() / 2) + (activeRowHolder[0].getHeight() / 2));
                    sv.scrollTo(0, targetY);
                });
            }
        }

        dlg.show();
    }

    // -------------------------------------------------------------------------
    // Live Animated Mesh Ambient Background & 4-Zone Palette Extraction
    // -------------------------------------------------------------------------

    /**
     * Removes symmetric pure-black horizontal letterbox bars (common on YouTube 480x480 / 4:3 thumbs)
     * while preserving genuine dark album covers.
     */
    static Bitmap cropLetterboxBars(Bitmap src) {
        if (src == null || src.isRecycled()) return src;
        int w = src.getWidth();
        int h = src.getHeight();
        if (w < 120 || h < 120) return src;
        try {
            int maxBand = (int) (h * 0.25f);
            int topBar = 0;
            for (int y = 0; y < maxBand; y += 2) {
                if (isBlackLetterboxRow(src, w, y)) {
                    topBar = y + 2;
                } else {
                    break;
                }
            }
            if (topBar < (int) (h * 0.06f)) return src;

            int botBar = 0;
            for (int y = h - 1; y >= h - maxBand; y -= 2) {
                if (isBlackLetterboxRow(src, w, y)) {
                    botBar = (h - y) + 1;
                } else {
                    break;
                }
            }
            if (botBar < (int) (h * 0.06f)) return src;

            int maxDiff = Math.max(8, (int) (h * 0.05f));
            if (Math.abs(topBar - botBar) > maxDiff) return src;

            int pad = 2;
            int cropTop = topBar + pad;
            int cropH = h - topBar - botBar - (pad * 2);
            if (cropTop < 0 || cropH < (int) (h * 0.48f) || cropTop + cropH > h) return src;

            // Ensure interior actually has non-black content (do not crop pure-black album covers)
            if (isBlackLetterboxRow(src, w, cropTop + 4) && isBlackLetterboxRow(src, w, cropTop + cropH / 2)) {
                return src;
            }
            return Bitmap.createBitmap(src, 0, cropTop, w, cropH);
        } catch (Throwable ignored) {
            return src;
        }
    }

    private static boolean isBlackLetterboxRow(Bitmap bmp, int w, int y) {
        final int samples = 12;
        for (int i = 1; i <= samples; i++) {
            int x = (w * i) / (samples + 1);
            int px = bmp.getPixel(x, y);
            if (Color.red(px) > 18 || Color.green(px) > 18 || Color.blue(px) > 18) {
                return false;
            }
        }
        return true;
    }

    /**
     * Hardware-accelerated Immersive Full-Bleed Cover renderer with seamless card-to-edge morphing,
     * adaptive top contrast scrim (status bar + header/clock), and true PorterDuff DST_IN alpha
     * feathering at the bottom so the artwork dissolves seamlessly into the live ambient mesh
     * background with zero hard seam. Zero requestLayout() per animation frame.
     */
    static final class FullBleedCoverView extends View {
        private static final int[] MASK_TARGET_ALPHAS = new int[] { 255, 232, 178, 104, 38, 0 };
        private static final float[] MASK_STOPS = new float[] { 0f, 0.20f, 0.44f, 0.68f, 0.88f, 1f };

        private Bitmap bitmap;
        private int baseColor = DEFAULT_BOT_COLOR;
        private float morphProgress = 0f;
        private final RectF startRect = new RectF();
        private float startRadiusPx = 0f;
        private int topScrimHeightPx = 0;

        private final RectF curRect = new RectF();
        private final Path clipPath = new Path();
        private final Matrix drawMatrix = new Matrix();
        private final Paint bitmapPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Paint topScrimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint bottomMaskPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint pauseDimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        private int cachedShaderW = -1;
        private int cachedShaderH = -1;
        private int cachedTopScrimH = -1;
        private LinearGradient cachedFullMaskShader = null;
        private float pauseZoom = 1.0f;
        private ValueAnimator pauseAnim;

        FullBleedCoverView(Context context) {
            super(context);
            topScrimHeightPx = Math.round(138f * context.getResources().getDisplayMetrics().density);
            pauseDimPaint.setColor(0xFF000000);
            bottomMaskPaint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
        }

        void setBitmap(Bitmap bmp) {
            this.bitmap = bmp;
            invalidate();
        }

        void setBaseColor(int color) {
            this.baseColor = color;
        }

        void setTopScrimHeight(int heightPx) {
            if (heightPx > 0 && this.topScrimHeightPx != heightPx) {
                this.topScrimHeightPx = heightPx;
                cachedTopScrimH = -1;
                invalidate();
            }
        }

        void setMorphGeometry(RectF cardRect, float cardRadiusPx) {
            if (cardRect != null) {
                startRect.set(cardRect);
            }
            startRadiusPx = cardRadiusPx;
            invalidate();
        }

        void setMorphProgress(float p) {
            morphProgress = Math.max(0f, Math.min(1f, p));
            invalidate();
        }

        void setPaused(boolean paused) {
            float target = paused ? 1.035f : 1.0f;
            if (Math.abs(pauseZoom - target) < 0.001f) return;
            if (pauseAnim != null) pauseAnim.cancel();
            pauseAnim = ValueAnimator.ofFloat(pauseZoom, target);
            pauseAnim.setDuration(280L);
            pauseAnim.addUpdateListener(a -> {
                pauseZoom = (Float) a.getAnimatedValue();
                invalidate();
            });
            pauseAnim.start();
        }

        @Override
        protected void onDetachedFromWindow() {
            if (pauseAnim != null) {
                pauseAnim.cancel();
                pauseAnim = null;
            }
            super.onDetachedFromWindow();
        }

        private void ensureStaticShaders(int w, int h) {
            if (w <= 0 || h <= 0) return;
            int topH = Math.min(h, Math.max(topScrimHeightPx, (int) (h * 0.30f)));
            if (cachedShaderW != w || cachedTopScrimH != topH) {
                cachedTopScrimH = topH;
                topScrimPaint.setShader(new LinearGradient(
                    0f, 0f, 0f, topH,
                    new int[] { 0xCC000000, 0x84000000, 0x2E000000, 0x00000000 },
                    new float[] { 0f, 0.44f, 0.80f, 1f },
                    Shader.TileMode.CLAMP
                ));
            }
            if (cachedShaderW != w || cachedShaderH != h || cachedFullMaskShader == null) {
                cachedShaderW = w;
                cachedShaderH = h;
                float featherStart = h * 0.46f;
                int[] fullColors = new int[MASK_TARGET_ALPHAS.length];
                for (int i = 0; i < MASK_TARGET_ALPHAS.length; i++) {
                    fullColors[i] = (MASK_TARGET_ALPHAS[i] << 24) | 0x00FFFFFF;
                }
                cachedFullMaskShader = new LinearGradient(
                    0f, featherStart, 0f, h,
                    fullColors,
                    MASK_STOPS,
                    Shader.TileMode.CLAMP
                );
            }
        }

        @Override
        protected void onDraw(Canvas canvas) {
            if (bitmap == null || bitmap.isRecycled()) return;
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;

            float t = morphProgress;
            boolean hasStart = startRect.width() > 1f && startRect.height() > 1f;
            float l = hasStart ? startRect.left * (1f - t) : 0f;
            float top = hasStart ? startRect.top * (1f - t) : 0f;
            float r = hasStart ? startRect.right + (w - startRect.right) * t : w;
            float b = hasStart ? startRect.bottom + (h - startRect.bottom) * t : h;
            float radius = hasStart ? startRadiusPx * (1f - t) : 0f;
            curRect.set(l, top, r, b);

            boolean applyBottomMask = t > 0.05f;
            int layer = applyBottomMask
                ? canvas.saveLayer(0f, 0f, w, h, null)
                : canvas.save();

            if (t < 0.998f && hasStart) {
                clipPath.reset();
                clipPath.addRoundRect(curRect, radius, radius, Path.Direction.CW);
                canvas.clipPath(clipPath);
            }

            // Draw bitmap CENTER_CROP fitted to curRect (exact match with coverCard at t=0 and edge-to-edge at t=1)
            float bw = bitmap.getWidth();
            float bh = bitmap.getHeight();
            float cw = Math.max(1f, curRect.width());
            float ch = Math.max(1f, curRect.height());
            float scale = Math.max(cw / bw, ch / bh) * (1f + (pauseZoom - 1f) * t);
            float dx = curRect.left + (cw - bw * scale) * 0.5f;
            float dy = curRect.top + (ch - bh * scale) * 0.5f;
            drawMatrix.reset();
            drawMatrix.postScale(scale, scale);
            drawMatrix.postTranslate(dx, dy);
            canvas.drawBitmap(bitmap, drawMatrix, bitmapPaint);

            // Subtle pause dim in full-bleed mode
            if (pauseZoom > 1.002f && t > 0.2f) {
                int dimAlpha = Math.round(((pauseZoom - 1f) / 0.035f) * 34f * t);
                pauseDimPaint.setAlpha(Math.max(0, Math.min(48, dimAlpha)));
                canvas.drawRect(curRect, pauseDimPaint);
            }

            // Top contrast scrim for status bar + header / lockscreen clock
            if (applyBottomMask) {
                ensureStaticShaders(w, h);
                float ease = t * t;
                topScrimPaint.setAlpha(Math.round(255f * ease));
                canvas.drawRect(0f, 0f, w, cachedTopScrimH, topScrimPaint);

                // Seamless bottom alpha feather (DST_IN) directly into live ambient mesh
                float featherStart = h * 0.46f;
                if (t >= 0.998f) {
                    bottomMaskPaint.setShader(cachedFullMaskShader);
                } else {
                    int[] animColors = new int[MASK_TARGET_ALPHAS.length];
                    for (int i = 0; i < MASK_TARGET_ALPHAS.length; i++) {
                        int a = Math.round(255f - (255f - MASK_TARGET_ALPHAS[i]) * ease);
                        animColors[i] = (Math.max(0, Math.min(255, a)) << 24) | 0x00FFFFFF;
                    }
                    bottomMaskPaint.setShader(new LinearGradient(
                        0f, featherStart, 0f, h,
                        animColors,
                        MASK_STOPS,
                        Shader.TileMode.CLAMP
                    ));
                }
                canvas.drawRect(0f, featherStart, w, h, bottomMaskPaint);
            }

            canvas.restoreToCount(layer);
        }
    }

    static int[] extractLiveMeshPalette(Bitmap bmp) {
        try {
            int w = bmp.getWidth();
            int h = bmp.getHeight();
            if (w <= 0 || h <= 0) {
                return new int[] { DEFAULT_BOT_COLOR, DEFAULT_TOP_COLOR, DEFAULT_MID_COLOR, DEFAULT_ACCENT_COLOR, DEFAULT_ACCENT_COLOR };
            }
            int z1 = sampleZoneColor(bmp, 0, 0, w / 2, h / 2, DEFAULT_TOP_COLOR);
            int z2 = sampleZoneColor(bmp, w / 2, 0, w, h / 2, DEFAULT_MID_COLOR);
            int z3 = sampleZoneColor(bmp, w / 6, h / 2, (w * 5) / 6, h, DEFAULT_TOP_COLOR);

            float[] h1 = new float[3];
            float[] h2 = new float[3];
            float[] h3 = new float[3];
            Color.colorToHSV(z1, h1);
            Color.colorToHSV(z2, h2);
            Color.colorToHSV(z3, h3);

            // Pick the richest zone as primary hue anchor
            float[] best = h1;
            if (h2[1] * h2[2] > best[1] * best[2]) best = h2;
            if (h3[1] * h3[2] > best[1] * best[2]) best = h3;

            float baseHue = best[0];
            float baseSat = best[1] > 0.08f ? Math.min(0.45f, Math.max(0.18f, best[1] * 0.85f)) : 0.12f;
            int baseDark = Color.HSVToColor(new float[] { baseHue, baseSat, 0.11f });

            // Tune 3 atmospheric mesh blobs so each is lush and visibly distinct on dark OLED
            int blob1 = tuneMeshBlobColor(h1, baseHue, 0f, 0.68f, 0.78f);
            float diff12 = Math.abs(h2[0] - h1[0]);
            if (diff12 > 180f) diff12 = 360f - diff12;
            int blob2 = tuneMeshBlobColor(h2, baseHue, diff12 < 24f ? 34f : 0f, 0.64f, 0.72f);
            float diff13 = Math.abs(h3[0] - h1[0]);
            if (diff13 > 180f) diff13 = 360f - diff13;
            int blob3 = tuneMeshBlobColor(h3, baseHue, diff13 < 24f ? -30f : 0f, 0.58f, 0.64f);

            float accSat = best[1] > 0.10f ? Math.min(0.78f, Math.max(0.48f, best[1] * 1.25f)) : 0.58f;
            int accentColor = best[1] > 0.10f
                ? Color.HSVToColor(new float[] { baseHue, accSat, 0.92f })
                : DEFAULT_ACCENT_COLOR;

            return new int[] { baseDark, blob1, blob2, blob3, accentColor };
        } catch (Throwable ignored) {
            return new int[] { DEFAULT_BOT_COLOR, DEFAULT_TOP_COLOR, DEFAULT_MID_COLOR, DEFAULT_ACCENT_COLOR, DEFAULT_ACCENT_COLOR };
        }
    }

    private static int sampleZoneColor(Bitmap bmp, int x0, int y0, int x1, int y1, int fallback) {
        int zw = Math.max(1, x1 - x0);
        int zh = Math.max(1, y1 - y0);
        int stepX = Math.max(1, zw / 8);
        int stepY = Math.max(1, zh / 8);
        long rSum = 0, gSum = 0, bSum = 0, count = 0;
        long vrSum = 0, vgSum = 0, vbSum = 0, vCount = 0;
        float[] hsv = new float[3];
        for (int y = y0 + stepY / 2; y < y1; y += stepY) {
            for (int x = x0 + stepX / 2; x < x1; x += stepX) {
                int px = bmp.getPixel(x, y);
                if (Color.alpha(px) < 128) continue;
                int r = Color.red(px);
                int g = Color.green(px);
                int b = Color.blue(px);
                rSum += r; gSum += g; bSum += b; count++;
                Color.RGBToHSV(r, g, b, hsv);
                if (hsv[1] > 0.18f && hsv[2] > 0.14f && hsv[2] < 0.95f) {
                    int w = hsv[1] > 0.42f ? 3 : 1;
                    vrSum += (long) r * w;
                    vgSum += (long) g * w;
                    vbSum += (long) b * w;
                    vCount += w;
                }
            }
        }
        if (count == 0) return fallback;
        int r = (int) (vCount > 2 ? (vrSum / vCount) : (rSum / count));
        int g = (int) (vCount > 2 ? (vgSum / vCount) : (gSum / count));
        int b = (int) (vCount > 2 ? (vbSum / vCount) : (bSum / count));
        return Color.rgb(r, g, b);
    }

    private static int tuneMeshBlobColor(float[] hsv, float fallbackHue, float hueShift, float targetSat, float targetVal) {
        float hue = hsv[1] > 0.07f ? hsv[0] : fallbackHue;
        hue = (hue + hueShift + 360f) % 360f;
        float sat = hsv[1] > 0.07f ? Math.min(0.80f, Math.max(0.36f, Math.max(hsv[1] * 1.15f, targetSat))) : 0.22f;
        float val = Math.min(0.82f, Math.max(0.42f, targetVal));
        return Color.HSVToColor(new float[] { hue, sat, val });
    }

    private static int blendColors(int c1, int c2, float ratio) {
        float inv = 1f - ratio;
        int r = (int) (Color.red(c1) * inv + Color.red(c2) * ratio);
        int g = (int) (Color.green(c1) * inv + Color.green(c2) * ratio);
        int b = (int) (Color.blue(c1) * inv + Color.blue(c2) * ratio);
        return Color.rgb(r, g, b);
    }

    static final class LiveAmbientBackgroundView extends View {
        private final Paint[] blobPaints = new Paint[] {
            new Paint(Paint.ANTI_ALIAS_FLAG),
            new Paint(Paint.ANTI_ALIAS_FLAG),
            new Paint(Paint.ANTI_ALIAS_FLAG)
        };
        private final Paint bottomScrimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        private int curBase = DEFAULT_BOT_COLOR;
        private int curBlob0 = DEFAULT_TOP_COLOR;
        private int curBlob1 = DEFAULT_MID_COLOR;
        private int curBlob2 = DEFAULT_ACCENT_COLOR;

        private boolean playing = false;
        private float playIntensity = 0.62f;
        private float phase = 0f;
        private long lastFrameMs = 0L;
        private ValueAnimator colorAnim;

        private final Runnable frameTicker = new Runnable() {
            @Override
            public void run() {
                long now = SystemClock.uptimeMillis();
                float dt = lastFrameMs > 0L ? Math.min(0.10f, (now - lastFrameMs) / 1000f) : 0.033f;
                lastFrameMs = now;

                float targetIntensity = playing ? 1.0f : 0.56f;
                float diff = targetIntensity - playIntensity;
                if (Math.abs(diff) > 0.008f) {
                    playIntensity += diff * Math.min(1f, dt * 4.5f);
                } else {
                    playIntensity = targetIntensity;
                }

                if (playing) {
                    phase += dt * 0.96f;
                    if (phase > 6283f) phase -= 6283f;
                }

                invalidate();
                if (playing || Math.abs(targetIntensity - playIntensity) > 0.008f) {
                    postDelayed(this, 33L);
                } else {
                    lastFrameMs = 0L;
                }
            }
        };

        LiveAmbientBackgroundView(Context ctx) {
            super(ctx);
            rebuildBlobShaders();
        }

        void setPalette(int base, int b0, int b1, int b2) {
            if (base == curBase && b0 == curBlob0 && b1 == curBlob1 && b2 == curBlob2) return;
            if (colorAnim != null) colorAnim.cancel();
            final int sBase = curBase;
            final int s0 = curBlob0;
            final int s1 = curBlob1;
            final int s2 = curBlob2;
            final ArgbEvaluator eval = new ArgbEvaluator();
            colorAnim = ValueAnimator.ofFloat(0f, 1f);
            colorAnim.setDuration(620L);
            colorAnim.addUpdateListener(a -> {
                float f = (float) a.getAnimatedValue();
                curBase = (int) eval.evaluate(f, sBase, base);
                curBlob0 = (int) eval.evaluate(f, s0, b0);
                curBlob1 = (int) eval.evaluate(f, s1, b1);
                curBlob2 = (int) eval.evaluate(f, s2, b2);
                rebuildBlobShaders();
                invalidate();
            });
            colorAnim.start();
        }

        void setPlaying(boolean isPlaying) {
            if (this.playing == isPlaying) return;
            this.playing = isPlaying;
            removeCallbacks(frameTicker);
            lastFrameMs = SystemClock.uptimeMillis();
            post(frameTicker);
        }

        private void rebuildBlobShaders() {
            int[] cols = new int[] { curBlob0, curBlob1, curBlob2 };
            int[] centerAlphas = new int[] { 202, 178, 154 };
            int[] midAlphas = new int[] { 98, 82, 68 };
            for (int i = 0; i < 3; i++) {
                blobPaints[i].setShader(new RadialGradient(
                    0f, 0f, 1f,
                    new int[] {
                        VortexGramAudioPlayer.withAlpha(cols[i], centerAlphas[i]),
                        VortexGramAudioPlayer.withAlpha(cols[i], midAlphas[i]),
                        Color.TRANSPARENT
                    },
                    new float[] { 0.0f, 0.50f, 1.0f },
                    Shader.TileMode.CLAMP
                ));
            }
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            if (h > 0) {
                bottomScrimPaint.setShader(new LinearGradient(
                    0f, h * 0.66f, 0f, h,
                    new int[] { 0x00000000, 0x52080A10, 0xA606080D },
                    new float[] { 0.0f, 0.55f, 1.0f },
                    Shader.TileMode.CLAMP
                ));
            }
        }

        @Override
        protected void onDetachedFromWindow() {
            playing = false;
            removeCallbacks(frameTicker);
            if (colorAnim != null) {
                colorAnim.cancel();
                colorAnim = null;
            }
            super.onDetachedFromWindow();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth();
            float h = getHeight();
            if (w <= 0f || h <= 0f) return;

            canvas.drawColor(curBase);

            int masterAlpha = Math.max(85, Math.min(255, (int) (255f * playIntensity)));
            float t = phase;

            // Blob 0: top-left lush drifting orb
            float cx0 = w * (0.24f + 0.22f * (float) Math.sin(t * 0.76f));
            float cy0 = h * (0.22f + 0.13f * (float) Math.cos(t * 0.58f));
            float r0 = w * (0.90f + 0.15f * (float) Math.sin(t * 0.94f));
            blobPaints[0].setAlpha(masterAlpha);
            canvas.save();
            canvas.translate(cx0, cy0);
            canvas.scale(r0, r0);
            canvas.drawCircle(0f, 0f, 1f, blobPaints[0]);
            canvas.restore();

            // Blob 1: right-mid counter-orbiting orb
            float cx1 = w * (0.78f + 0.20f * (float) Math.cos(t * 0.64f + 1.3f));
            float cy1 = h * (0.42f + 0.15f * (float) Math.sin(t * 0.52f + 0.7f));
            float r1 = w * (0.86f + 0.15f * (float) Math.cos(t * 0.86f + 1.0f));
            blobPaints[1].setAlpha(masterAlpha);
            canvas.save();
            canvas.translate(cx1, cy1);
            canvas.scale(r1, r1);
            canvas.drawCircle(0f, 0f, 1f, blobPaints[1]);
            canvas.restore();

            // Blob 2: lower-center breathing accent orb reaching behind controls
            float cx2 = w * (0.48f + 0.23f * (float) Math.sin(t * 0.57f + 2.5f));
            float cy2 = h * (0.68f + 0.12f * (float) Math.cos(t * 0.71f + 2.0f));
            float r2 = w * (0.80f + 0.14f * (float) Math.sin(t * 0.81f + 1.9f));
            blobPaints[2].setAlpha(masterAlpha);
            canvas.save();
            canvas.translate(cx2, cy2);
            canvas.scale(r2, r2);
            canvas.drawCircle(0f, 0f, 1f, blobPaints[2]);
            canvas.restore();

            // Soft bottom scrim for crisp controls readability
            canvas.drawRect(0f, h * 0.66f, w, h, bottomScrimPaint);
        }
    }

    static final class AmbientGlowView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int glowColor = DEFAULT_ACCENT_COLOR;
        private int lastW = 0;

        AmbientGlowView(Context ctx) {
            super(ctx);
            setAlpha(0.55f);
        }

        void setGlowColor(int color) {
            if (glowColor == color) return;
            glowColor = color;
            lastW = 0;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;
            if (w != lastW) {
                lastW = w;
                float r = Math.min(w, h) * 0.5f;
                int cCenter = VortexGramAudioPlayer.withAlpha(glowColor, 115);
                int cMid = VortexGramAudioPlayer.withAlpha(glowColor, 42);
                paint.setShader(new RadialGradient(
                    w * 0.5f, h * 0.5f, r,
                    new int[] { cCenter, cMid, Color.TRANSPARENT },
                    new float[] { 0.0f, 0.58f, 1.0f },
                    Shader.TileMode.CLAMP
                ));
            }
            canvas.drawRect(0, 0, w, h, paint);
        }
    }

    // -------------------------------------------------------------------------
    // Samsung One UI 9 Comet SeekBar (Expanding Glowing Wedge + Glass Thumb)
    // -------------------------------------------------------------------------

    static final class OneUi9CometSeekBar extends View {

        interface OnSeekListener {
            void onSeekStart(float fraction);
            void onSeekChange(float fraction);
            void onSeekEnd(float fraction);
        }

        private final Context appCtx;
        private final Paint unplayedPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint barGlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint playedBarPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint waveBackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint waveBackRimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint waveFrontPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint waveShimmerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint waveFrontBloomPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint thumbHaloPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint thumbCenterPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint thumbRingPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint abRangePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint abPinPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint bmTickPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        private final Path waveBackPath = new Path();
        private final Path waveBackRimPath = new Path();
        private final Path waveFrontPath = new Path();
        private final Path waveFrontRimPath = new Path();
        private final RectF trackRect = new RectF();
        private final float density;

        private float progress = 0f;
        private boolean playing = false;
        private boolean dragging = false;
        private float dragExpand = 0f;
        private float waveAmp = 0f;
        private float wavePhase = 0f;
        private float playbackSpeed = 1.0f;
        private long lastFrameMs = 0L;
        private int accentColor = DEFAULT_ACCENT_COLOR;
        private ValueAnimator dragAnim;
        private OnSeekListener listener;

        // Optional live beat-reactive mode via Android Visualizer (graceful fallback to procedural wave)
        private boolean audioReactiveEnabled = false;
        private Visualizer visualizer;
        private volatile float liveAudioEnergy = 0f;
        private volatile long lastAudioSignalMs = 0L;
        private float smoothedAudioEnergy = 0f;
        private boolean loggedPermSkip = false;

        // Cached wave shaders
        private float lastWaveTop = -1f;
        private float lastWaveBot = -1f;
        private int lastWaveAccent = 0;
        private float abStartFrac = -1f;
        private float abEndFrac = -1f;
        private float[] bookmarkFractions = null;

        private final Runnable animTicker = new Runnable() {
            @Override
            public void run() {
                long now = SystemClock.uptimeMillis();
                float dt = lastFrameMs > 0L ? Math.min(0.05f, (now - lastFrameMs) / 1000f) : 0.016f;
                lastFrameMs = now;

                float targetAmp = (playing || dragging) ? 1.0f : 0.0f;
                float diff = targetAmp - waveAmp;
                if (Math.abs(diff) > 0.008f) {
                    waveAmp += diff * Math.min(1f, dt * 8.0f);
                } else {
                    waveAmp = targetAmp;
                }

                boolean hasLiveSignal = audioReactiveEnabled && visualizer != null
                    && (now - lastAudioSignalMs) < 900L;
                float targetEnergy = hasLiveSignal ? liveAudioEnergy : 0f;
                float lerpRate = targetEnergy > smoothedAudioEnergy ? 18.0f : 7.5f;
                smoothedAudioEnergy += (targetEnergy - smoothedAudioEnergy) * Math.min(1f, dt * lerpRate);

                if (playing || dragging) {
                    float speedMul = dragging ? 1.38f : playbackSpeed;
                    float beatBoost = hasLiveSignal ? (1.0f + 0.42f * smoothedAudioEnergy) : 1.0f;
                    wavePhase += dt * (3.2f * speedMul * beatBoost);
                    if (wavePhase > 6283f) wavePhase -= 6283f;
                }

                invalidate();
                if (playing || dragging || Math.abs(targetAmp - waveAmp) > 0.008f) {
                    postOnAnimation(this);
                } else {
                    lastFrameMs = 0L;
                }
            }
        };

        OneUi9CometSeekBar(Context ctx) {
            super(ctx);
            this.appCtx = ctx.getApplicationContext();
            this.density = ctx.getResources().getDisplayMetrics().density;

            unplayedPaint.setColor(0x55FFFFFF);
            unplayedPaint.setStyle(Paint.Style.FILL);

            barGlowPaint.setStyle(Paint.Style.FILL);
            playedBarPaint.setStyle(Paint.Style.FILL);

            waveBackPaint.setStyle(Paint.Style.FILL);
            waveBackRimPaint.setStyle(Paint.Style.STROKE);
            waveBackRimPaint.setStrokeWidth(1.0f * density);
            waveBackRimPaint.setStrokeCap(Paint.Cap.ROUND);
            waveBackRimPaint.setStrokeJoin(Paint.Join.ROUND);

            waveFrontPaint.setStyle(Paint.Style.FILL);
            waveShimmerPaint.setStyle(Paint.Style.FILL);

            // Soft pearlescent inner crest bloom (clipped inside waveFrontPath, no harsh outer wire)
            waveFrontBloomPaint.setStyle(Paint.Style.STROKE);
            waveFrontBloomPaint.setStrokeWidth(3.4f * density);
            waveFrontBloomPaint.setStrokeCap(Paint.Cap.ROUND);
            waveFrontBloomPaint.setStrokeJoin(Paint.Join.ROUND);

            thumbHaloPaint.setStyle(Paint.Style.FILL);
            thumbCenterPaint.setStyle(Paint.Style.FILL);

            thumbRingPaint.setColor(0xFFFFFFFF);
            thumbRingPaint.setStyle(Paint.Style.STROKE);
            thumbRingPaint.setStrokeWidth(2.5f * density);

            abRangePaint.setStyle(Paint.Style.FILL);
            abPinPaint.setStyle(Paint.Style.FILL);
            bmTickPaint.setColor(0xE8FFE082);
            bmTickPaint.setStyle(Paint.Style.FILL);
        }

        void setOnSeekListener(OnSeekListener l) {
            this.listener = l;
        }

        void setAccentColor(int color) {
            if (accentColor == color) return;
            accentColor = color;
            lastWaveAccent = 0;
            invalidate();
        }

        void setPlaybackSpeed(float speed) {
            float clamped = Math.max(0.5f, Math.min(2.5f, speed));
            if (Math.abs(clamped - playbackSpeed) < 0.02f) return;
            playbackSpeed = clamped;
        }

        void setAudioReactiveEnabled(boolean enabled) {
            if (audioReactiveEnabled == enabled) return;
            audioReactiveEnabled = enabled;
            loggedPermSkip = false;
            syncVisualizerState();
        }

        void setAbRange(float startFrac, float endFrac) {
            if (Math.abs(startFrac - abStartFrac) < 0.0005f && Math.abs(endFrac - abEndFrac) < 0.0005f) return;
            abStartFrac = startFrac;
            abEndFrac = endFrac;
            invalidate();
        }

        void setBookmarkFractions(float[] fracs) {
            if (Arrays.equals(bookmarkFractions, fracs)) return;
            bookmarkFractions = fracs;
            invalidate();
        }

        void setProgress(float fraction) {
            float clamped = Math.max(0f, Math.min(1f, fraction));
            if (Math.abs(clamped - progress) < 0.0005f) return;
            progress = clamped;
            invalidate();
        }

        void setPlaying(boolean isPlaying) {
            if (this.playing == isPlaying) return;
            this.playing = isPlaying;
            syncVisualizerState();
            removeCallbacks(animTicker);
            lastFrameMs = SystemClock.uptimeMillis();
            postOnAnimation(animTicker);
        }

        private void syncVisualizerState() {
            boolean shouldRun = audioReactiveEnabled && playing && isAttachedToWindow();
            if (!shouldRun) {
                releaseVisualizer();
                return;
            }
            if (visualizer != null) return;
            try {
                if (Build.VERSION.SDK_INT >= 23
                        && appCtx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                    if (!loggedPermSkip) {
                        loggedPermSkip = true;
                        VortexGramLogManager.i(appCtx, "[VortexPlayer] wave_visualizer skipped (no RECORD_AUDIO), using procedural wave");
                    }
                    return;
                }
                int[] range = Visualizer.getCaptureSizeRange();
                int capSize = (range != null && range.length > 0)
                    ? Math.min(256, Math.max(range[0], 128))
                    : 128;
                Visualizer v = new Visualizer(0);
                v.setCaptureSize(capSize);
                int rate = Math.min(Visualizer.getMaxCaptureRate(), 20000);
                v.setDataCaptureListener(new Visualizer.OnDataCaptureListener() {
                    @Override
                    public void onWaveFormDataCapture(Visualizer vis, byte[] waveform, int samplingRate) {}

                    @Override
                    public void onFftDataCapture(Visualizer vis, byte[] fft, int samplingRate) {
                        if (fft == null || fft.length < 12) return;
                        int bins = Math.min(14, (fft.length / 2) - 1);
                        float sum = 0f;
                        for (int i = 1; i <= bins; i++) {
                            int re = fft[2 * i];
                            int im = fft[2 * i + 1];
                            float mag = (float) Math.hypot(re, im);
                            float wBin = i <= 4 ? 1.45f : 0.85f;
                            sum += mag * wBin;
                        }
                        float avg = sum / Math.max(1, bins);
                        if (avg > 0.35f) {
                            lastAudioSignalMs = SystemClock.uptimeMillis();
                        }
                        float norm = Math.max(0f, Math.min(1f, (float) Math.pow(avg / 42f, 0.78)));
                        liveAudioEnergy = norm;
                    }
                }, rate, false, true);
                v.setEnabled(true);
                visualizer = v;
                VortexGramLogManager.i(appCtx, "[VortexPlayer] wave_visualizer attached cap=" + capSize + " rate_mhz=" + rate);
            } catch (Throwable t) {
                releaseVisualizer();
                VortexGramLogManager.w(appCtx, "[VortexPlayer] wave_visualizer unavailable: " + t.getMessage());
            }
        }

        private void releaseVisualizer() {
            if (visualizer != null) {
                try { visualizer.setEnabled(false); } catch (Throwable ignored) {}
                try { visualizer.setDataCaptureListener(null, 0, false, false); } catch (Throwable ignored) {}
                try { visualizer.release(); } catch (Throwable ignored) {}
                visualizer = null;
            }
            liveAudioEnergy = 0f;
            lastAudioSignalMs = 0L;
        }

        private void animateDrag(boolean active) {
            if (dragAnim != null) dragAnim.cancel();
            dragAnim = ValueAnimator.ofFloat(dragExpand, active ? 1f : 0f);
            dragAnim.setDuration(active ? 140L : 190L);
            dragAnim.addUpdateListener(a -> {
                dragExpand = (float) a.getAnimatedValue();
                invalidate();
            });
            dragAnim.start();
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            syncVisualizerState();
        }

        @Override
        protected void onDetachedFromWindow() {
            playing = false;
            dragging = false;
            releaseVisualizer();
            removeCallbacks(animTicker);
            if (dragAnim != null) {
                dragAnim.cancel();
                dragAnim = null;
            }
            super.onDetachedFromWindow();
        }

        private void buildSilkWave(
                Path fillOut, Path rimOut,
                float leftX, float rightX, float baseY,
                float maxHeight, float primaryPhase, float secondaryPhase,
                float freq1, float freq2, float biasRight) {
            fillOut.reset();
            rimOut.reset();

            float len = rightX - leftX;
            if (len < 4f * density || maxHeight < 0.5f) return;

            int steps = Math.max(24, Math.min(80, (int) (len / (3.0f * density))));
            fillOut.moveTo(leftX, baseY);

            float prevX = leftX;
            float prevY = baseY;
            for (int i = 0; i <= steps; i++) {
                float u = i / (float) steps;
                float x = leftX + len * u;

                // Full, sculptural envelope (strictly 0 at ends, gently fuller toward center-right like One UI 9)
                float sinEnv = (float) Math.sin(u * Math.PI);
                float env = (float) Math.pow(sinEnv, 0.70) * (0.88f + biasRight * u);

                // Multi-harmonic fluid music wave with lush crossing hills
                float w1 = 0.50f + 0.50f * (float) Math.sin(u * (float) Math.PI * freq1 - primaryPhase);
                float w2 = 0.50f + 0.50f * (float) Math.sin(u * (float) Math.PI * freq2 + secondaryPhase);
                float w3 = 0.50f + 0.50f * (float) Math.sin(u * (float) Math.PI * (freq1 + 1.4f) - primaryPhase * 1.45f);

                float hVal = maxHeight * env * (0.30f + 0.42f * w1 + 0.18f * w2 + 0.10f * w3);
                float y = baseY - hVal;

                if (i == 0) {
                    rimOut.moveTo(x, y);
                } else {
                    float midX = (prevX + x) * 0.5f;
                    float midY = (prevY + y) * 0.5f;
                    fillOut.quadTo(prevX, prevY, midX, midY);
                    rimOut.quadTo(prevX, prevY, midX, midY);
                }
                prevX = x;
                prevY = y;
            }

            fillOut.lineTo(rightX, baseY);
            fillOut.close();
            rimOut.lineTo(rightX, baseY);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth();
            float h = getHeight();
            if (w <= 0f || h <= 0f) return;

            float padX = 11f * density;
            float leftX = padX;
            float rightX = w - padX;
            float span = Math.max(1f, rightX - leftX);
            // Lower baseline slightly so the tall sculptural wave above the bar sits centered in the 48dp box
            float cy = h * 0.65f;
            float thumbX = leftX + span * progress;
            float thumbR = (8.0f + 1.8f * dragExpand) * density;
            float barHalfH = 2.3f * density;

            // 1. Flat uniform unplayed right track (4.6dp, starting cleanly outside the white ring)
            float unplayedStart = thumbX + thumbR + 0.5f * density;
            if (rightX - unplayedStart > 2f * density) {
                trackRect.set(unplayedStart, cy - barHalfH, rightX, cy + barHalfH);
                canvas.drawRoundRect(trackRect, barHalfH, barHalfH, unplayedPaint);
            }

            int vividAccent = blendColors(accentColor, 0xFFFFFFFF, 0.14f);
            float playedEnd = thumbX - thumbR + 1.2f * density;
            float playedLen = playedEnd - leftX;

            if (playedLen > 2f * density) {
                // Tight upward ambient glow only so bottom edge of playedBar stays razor-crisp like One UI 9
                barGlowPaint.setColor(VortexGramAudioPlayer.withAlpha(accentColor, (int) (32 + 18 * dragExpand)));
                trackRect.set(leftX - 1.2f * density, cy - barHalfH - 2.0f * density, playedEnd + 1.2f * density, cy + barHalfH + 0.3f * density);
                canvas.drawRoundRect(trackRect, barHalfH + 1.2f * density, barHalfH + 1.2f * density, barGlowPaint);

                // 2. Three-layer iridescent One UI 9 Silk Wave rising strictly ABOVE the played bar
                float baseY = cy;
                float lenFactor = Math.min(1f, playedLen / (38f * density));
                boolean hasLiveAudio = audioReactiveEnabled && visualizer != null
                    && (SystemClock.uptimeMillis() - lastAudioSignalMs) < 900L;
                float procRhythm = 0.84f + 0.16f * (float) Math.sin(wavePhase * 0.85f) * (float) Math.cos(wavePhase * 0.42f);
                float rhythm = hasLiveAudio ? (0.48f + 0.82f * smoothedAudioEnergy) : procRhythm;
                float maxWaveH = (17.2f + 2.8f * dragExpand) * density * waveAmp * lenFactor * rhythm;

                if (maxWaveH > 0.6f) {
                    float waveTop = baseY - maxWaveH;
                    if (Math.abs(waveTop - lastWaveTop) > 1f
                            || Math.abs(baseY - lastWaveBot) > 1f
                            || accentColor != lastWaveAccent) {
                        lastWaveTop = waveTop;
                        lastWaveBot = baseY;
                        lastWaveAccent = accentColor;

                        // Back wave: rich luminous accent silk gradient
                        int backTop = VortexGramAudioPlayer.withAlpha(blendColors(accentColor, 0xFFFFFFFF, 0.38f), 224);
                        int backBot = VortexGramAudioPlayer.withAlpha(accentColor, 178);
                        waveBackPaint.setShader(new LinearGradient(
                            0f, waveTop, 0f, baseY,
                            backTop, backBot, Shader.TileMode.CLAMP
                        ));

                        // Front wave: fuller creamy pearlescent white-pastel silk fusing into played bar
                        int frontTop = VortexGramAudioPlayer.withAlpha(blendColors(accentColor, 0xFFFFFFFF, 0.92f), 252);
                        int frontMid = VortexGramAudioPlayer.withAlpha(blendColors(accentColor, 0xFFFFFFFF, 0.60f), 235);
                        int frontBot = VortexGramAudioPlayer.withAlpha(vividAccent, 224);
                        waveFrontPaint.setShader(new LinearGradient(
                            0f, waveTop, 0f, baseY,
                            new int[] { frontTop, frontMid, frontBot },
                            new float[] { 0.0f, 0.58f, 1.0f },
                            Shader.TileMode.CLAMP
                        ));
                    }

                    // Scale spatial wave frequency smoothly with played length in dp so long bars (>50%)
                    // keep 2-3 lush undulating One UI 9 silk hills instead of stretching into one flat arch
                    float playedDp = playedLen / density;
                    float freqScale = Math.max(0.88f, Math.min(2.35f, playedDp / 105f));

                    // Layer A: Back counter-flowing accent silk wave
                    buildSilkWave(
                        waveBackPath, waveBackRimPath,
                        leftX + barHalfH * 0.5f, playedEnd, baseY,
                        maxWaveH * 1.06f,
                        -wavePhase * 0.82f + 1.4f, wavePhase * 0.62f,
                        1.85f * freqScale, 3.1f * freqScale, 0.24f
                    );
                    canvas.drawPath(waveBackPath, waveBackPaint);
                    waveBackRimPaint.setColor(VortexGramAudioPlayer.withAlpha(blendColors(accentColor, 0xFFFFFFFF, 0.50f), 105));
                    canvas.drawPath(waveBackRimPath, waveBackRimPaint);

                    // Layer B: Front forward-flowing bright pearlescent silk wave
                    buildSilkWave(
                        waveFrontPath, waveFrontRimPath,
                        leftX + barHalfH * 0.5f, playedEnd, baseY,
                        maxWaveH * 0.98f,
                        wavePhase, -wavePhase * 0.72f + 2.1f,
                        2.15f * freqScale, 3.5f * freqScale, 0.28f
                    );
                    canvas.drawPath(waveFrontPath, waveFrontPaint);

                    // Layer C: Gliding liquid specular shimmer + soft inner crest luminescence clipped inside front wave
                    float shimmerSpan = playedLen + 56f * density;
                    float shimmerProgress = (wavePhase * 0.16f) % 1.0f;
                    if (shimmerProgress < 0f) shimmerProgress += 1.0f;
                    float sx = leftX - 28f * density + shimmerSpan * shimmerProgress;
                    float shimmerHalfW = Math.max(18f * density, playedLen * 0.22f);
                    waveShimmerPaint.setShader(new LinearGradient(
                        sx - shimmerHalfW, cy, sx + shimmerHalfW, cy,
                        new int[] { 0x00FFFFFF, 0x82FFFFFF, 0x00FFFFFF },
                        new float[] { 0.0f, 0.5f, 1.0f },
                        Shader.TileMode.CLAMP
                    ));
                    waveFrontBloomPaint.setColor(VortexGramAudioPlayer.withAlpha(0xFFFFFFFF, 118));
                    canvas.save();
                    canvas.clipPath(waveFrontPath);
                    canvas.drawRect(leftX, waveTop - 4f * density, playedEnd, baseY, waveShimmerPaint);
                    canvas.drawPath(waveFrontRimPath, waveFrontBloomPaint);
                    canvas.restore();
                }

                // 3. Flat, straight uniform played bar (4.6dp) fused seamlessly with the wave base
                playedBarPaint.setColor(vividAccent);
                trackRect.set(leftX, cy - barHalfH, playedEnd, cy + barHalfH);
                canvas.drawRoundRect(trackRect, barHalfH, barHalfH, playedBarPaint);
            }

            // 3.5. A-B repeat range highlight + pins & timestamp bookmark ticks below track
            if (abStartFrac >= 0f) {
                float ax = leftX + span * Math.max(0f, Math.min(1f, abStartFrac));
                if (abEndFrac > abStartFrac) {
                    float bx = leftX + span * Math.max(0f, Math.min(1f, abEndFrac));
                    abRangePaint.setColor(VortexGramAudioPlayer.withAlpha(blendColors(accentColor, 0xFFFFE082, 0.45f), 120));
                    trackRect.set(ax, cy - barHalfH - 1.2f * density, bx, cy + barHalfH + 1.2f * density);
                    canvas.drawRoundRect(trackRect, barHalfH + 1.2f * density, barHalfH + 1.2f * density, abRangePaint);
                    abPinPaint.setColor(0xFFFFFFFF);
                    float pinHalfW = 1.3f * density;
                    float pinHalfH = 5.6f * density;
                    trackRect.set(bx - pinHalfW, cy - pinHalfH, bx + pinHalfW, cy + pinHalfH);
                    canvas.drawRoundRect(trackRect, pinHalfW, pinHalfW, abPinPaint);
                }
                abPinPaint.setColor(0xFFFFFFFF);
                float pinHalfW = 1.3f * density;
                float pinHalfH = 5.6f * density;
                trackRect.set(ax - pinHalfW, cy - pinHalfH, ax + pinHalfW, cy + pinHalfH);
                canvas.drawRoundRect(trackRect, pinHalfW, pinHalfW, abPinPaint);
            }
            if (bookmarkFractions != null && bookmarkFractions.length > 0) {
                float tickY = cy + barHalfH + 5.2f * density;
                float tickR = 2.1f * density;
                for (int i = 0; i < bookmarkFractions.length; i++) {
                    float bx = leftX + span * Math.max(0f, Math.min(1f, bookmarkFractions[i]));
                    canvas.drawCircle(bx, tickY, tickR, bmTickPaint);
                }
            }

            // 4. Exact One UI 9 Thumb: vivid accent center + crisp 2.5dp pure white ring + soft accent halo
            float haloR = thumbR * (1.85f + 0.20f * dragExpand);
            thumbHaloPaint.setShader(new RadialGradient(
                thumbX, cy, haloR,
                new int[] {
                    VortexGramAudioPlayer.withAlpha(accentColor, (int) (125 + 48 * dragExpand)),
                    VortexGramAudioPlayer.withAlpha(accentColor, (int) (46 + 22 * dragExpand)),
                    Color.TRANSPARENT
                },
                new float[] { 0.0f, 0.55f, 1.0f },
                Shader.TileMode.CLAMP
            ));
            canvas.drawCircle(thumbX, cy, haloR, thumbHaloPaint);

            thumbCenterPaint.setColor(vividAccent);
            canvas.drawCircle(thumbX, cy, thumbR - 1.0f * density, thumbCenterPaint);
            canvas.drawCircle(thumbX, cy, thumbR - 1.25f * density, thumbRingPaint);
        }

        private float touchToFraction(float x) {
            float padX = 11f * density;
            float span = Math.max(1f, getWidth() - padX * 2f);
            return Math.max(0f, Math.min(1f, (x - padX) / span));
        }

        @Override
        public boolean onTouchEvent(MotionEvent ev) {
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    dragging = true;
                    if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                    progress = touchToFraction(ev.getX());
                    animateDrag(true);
                    removeCallbacks(animTicker);
                    lastFrameMs = SystemClock.uptimeMillis();
                    postOnAnimation(animTicker);
                    if (listener != null) {
                        listener.onSeekStart(progress);
                        listener.onSeekChange(progress);
                    }
                    invalidate();
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (dragging) {
                        progress = touchToFraction(ev.getX());
                        if (listener != null) listener.onSeekChange(progress);
                        invalidate();
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (dragging) {
                        dragging = false;
                        progress = touchToFraction(ev.getX());
                        animateDrag(false);
                        if (listener != null) listener.onSeekEnd(progress);
                        invalidate();
                    }
                    return true;
            }
            return super.onTouchEvent(ev);
        }
    }

    // -------------------------------------------------------------------------
    // Pure YouTube Double-Tap Seek Overlay (Clean Translucent Arc + 3 Filled Triangles)
    // -------------------------------------------------------------------------

    private static final class DoubleTapSeekOverlayView extends View {
        private final Paint arcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint triPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path triPath = new Path();
        private final float density;

        private boolean active = false;
        private boolean forward = true;
        private String label = "";
        private long animStartMs = 0L;
        private static final long DURATION_MS = 740L;

        private final Runnable ticker = new Runnable() {
            @Override
            public void run() {
                if (!active) return;
                long elapsed = SystemClock.uptimeMillis() - animStartMs;
                if (elapsed >= DURATION_MS) {
                    active = false;
                    invalidate();
                    return;
                }
                invalidate();
                postOnAnimation(this);
            }
        };

        DoubleTapSeekOverlayView(Context ctx) {
            super(ctx);
            this.density = ctx.getResources().getDisplayMetrics().density;

            arcPaint.setColor(0xFFFFFFFF);
            arcPaint.setStyle(Paint.Style.FILL);

            triPaint.setColor(0xFFFFFFFF);
            triPaint.setStyle(Paint.Style.FILL);

            textPaint.setColor(0xFFFFFFFF);
            textPaint.setTextSize(14.5f * density);
            textPaint.setTypeface(Typeface.DEFAULT_BOLD);
            textPaint.setTextAlign(Paint.Align.CENTER);
            textPaint.setShadowLayer(4f * density, 0f, 1.5f * density, 0x77000000);
        }

        void trigger(boolean isForward, String text, int unusedAccent) {
            this.forward = isForward;
            this.label = text != null ? text : "";
            this.active = true;
            this.animStartMs = SystemClock.uptimeMillis();
            removeCallbacks(ticker);
            postOnAnimation(ticker);
            invalidate();
        }

        @Override
        protected void onDetachedFromWindow() {
            active = false;
            removeCallbacks(ticker);
            super.onDetachedFromWindow();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            if (!active) return;
            float w = getWidth();
            float h = getHeight();
            if (w <= 0f || h <= 0f) return;

            long elapsed = SystemClock.uptimeMillis() - animStartMs;
            float t = Math.max(0f, Math.min(1f, elapsed / (float) DURATION_MS));

            // Fast fade-in (0..0.16), hold (0.16..0.68), smooth fade-out (0.68..1.0)
            float masterAlpha;
            if (t < 0.16f) {
                masterAlpha = t / 0.16f;
            } else if (t < 0.68f) {
                masterAlpha = 1f;
            } else {
                masterAlpha = 1f - ((t - 0.68f) / 0.32f);
            }
            masterAlpha = Math.max(0f, Math.min(1f, masterAlpha));

            // Clean YouTube semicircular soft translucent white arc (~18% opacity, zero border)
            float expand = Math.min(1f, t / 0.28f);
            float easedExpand = 1f - (1f - expand) * (1f - expand);
            float baseRadius = h * 0.70f;
            float radius = baseRadius * (0.78f + 0.22f * easedExpand);
            float cx = forward ? (w + baseRadius * 0.38f) : (-baseRadius * 0.38f);
            float cy = h * 0.5f;

            arcPaint.setAlpha((int) (46 * masterAlpha));
            canvas.drawCircle(cx, cy, radius, arcPaint);

            // 3 filled white triangles pulsing sequentially in seek direction
            float iconCenterX = forward ? (w * 0.75f) : (w * 0.25f);
            float iconCenterY = h * 0.46f;
            float spacing = 12.5f * density;
            float triW = 8.2f * density;
            float triHalfH = 6.0f * density;
            float dirSign = forward ? 1f : -1f;

            for (int i = 0; i < 3; i++) {
                float phase = (t * 2.2f) - i * 0.22f;
                float pulse = (float) Math.max(0.24, Math.sin(Math.max(0f, Math.min(1f, phase)) * Math.PI));
                triPaint.setAlpha((int) (255 * masterAlpha * pulse));

                float xOff = (i - 1) * spacing * dirSign;
                float x = iconCenterX + xOff;
                triPath.reset();
                triPath.moveTo(x - triW * 0.45f * dirSign, iconCenterY - triHalfH);
                triPath.lineTo(x + triW * 0.55f * dirSign, iconCenterY);
                triPath.lineTo(x - triW * 0.45f * dirSign, iconCenterY + triHalfH);
                triPath.close();
                canvas.drawPath(triPath, triPaint);
            }

            // Crisp accumulating label below triangles
            textPaint.setAlpha((int) (255 * masterAlpha));
            canvas.drawText(label, iconCenterX, iconCenterY + 26f * density, textPaint);
        }
    }

    // -------------------------------------------------------------------------
    // Pure Samsung One UI Equalizer Controls (Toggle, 5-Band Sliders, Ring Slider)
    // -------------------------------------------------------------------------

    private static final class VortexToggleSwitch extends View {
        interface OnCheckedChangeListener {
            void onCheckedChanged(boolean checked);
        }

        private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint thumbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private final float density;
        private final int accentColor;
        private boolean checked = false;
        private float animPos = 0f;
        private ValueAnimator anim;
        private OnCheckedChangeListener listener;

        VortexToggleSwitch(Context ctx, int accent) {
            super(ctx);
            this.density = ctx.getResources().getDisplayMetrics().density;
            this.accentColor = accent;
            trackPaint.setStyle(Paint.Style.FILL);
            thumbPaint.setStyle(Paint.Style.FILL);
            thumbPaint.setColor(0xFFFFFFFF);
            setClickable(true);
            setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                setChecked(!checked, true);
                if (listener != null) listener.onCheckedChanged(checked);
            });
        }

        void setOnCheckedChangeListener(OnCheckedChangeListener l) {
            this.listener = l;
        }

        void setChecked(boolean isChecked, boolean animate) {
            if (this.checked == isChecked && (!animate || animPos == (isChecked ? 1f : 0f))) return;
            this.checked = isChecked;
            float target = isChecked ? 1f : 0f;
            if (anim != null) anim.cancel();
            if (animate) {
                anim = ValueAnimator.ofFloat(animPos, target);
                anim.setDuration(180L);
                anim.addUpdateListener(a -> {
                    animPos = (float) a.getAnimatedValue();
                    invalidate();
                });
                anim.start();
            } else {
                animPos = target;
                invalidate();
            }
        }

        @Override
        protected void onDetachedFromWindow() {
            if (anim != null) anim.cancel();
            super.onDetachedFromWindow();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth();
            float h = getHeight();
            if (w <= 0 || h <= 0) return;

            int offTrack = 0x38FFFFFF;
            int blended = (int) new ArgbEvaluator().evaluate(animPos, offTrack, accentColor);
            trackPaint.setColor(blended);
            rect.set(0, 0, w, h);
            canvas.drawRoundRect(rect, h * 0.5f, h * 0.5f, trackPaint);

            float pad = 3f * density;
            float r = (h - pad * 2f) * 0.5f;
            float minX = pad + r;
            float maxX = w - pad - r;
            float cx = minX + (maxX - minX) * animPos;
            canvas.drawCircle(cx, h * 0.5f, r, thumbPaint);
        }
    }

    private static final class OneUiEqBandsView extends View {
        interface OnBandChangeListener {
            void onBandChanged(int bandIdx, int levelMb, boolean isFinal);
        }

        private static final String[] FREQ_LABELS = new String[] { "60", "230", "910", "3.6k", "14k" };

        private final Paint cardPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint trackBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint trackFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint zeroTickPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint thumbHaloPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint thumbCenterPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint thumbRingPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint valPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint freqPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        private final RectF rect = new RectF();
        private final float density;
        private final int accentColor;

        private final int[] bandLevels = new int[5]; // -1000..+1000 mB
        private boolean eqEnabled = false;
        private int activeBand = -1;
        private long lastTapMs = 0L;
        private int lastTapBand = -1;
        private OnBandChangeListener listener;

        OneUiEqBandsView(Context ctx, int accent) {
            super(ctx);
            this.density = ctx.getResources().getDisplayMetrics().density;
            this.accentColor = accent;

            cardPaint.setColor(0x16FFFFFF);
            cardPaint.setStyle(Paint.Style.FILL);

            trackBgPaint.setColor(0x24FFFFFF);
            trackBgPaint.setStyle(Paint.Style.STROKE);
            trackBgPaint.setStrokeWidth(3.2f * density);
            trackBgPaint.setStrokeCap(Paint.Cap.ROUND);

            trackFillPaint.setStyle(Paint.Style.STROKE);
            trackFillPaint.setStrokeWidth(3.2f * density);
            trackFillPaint.setStrokeCap(Paint.Cap.ROUND);

            zeroTickPaint.setColor(0x28FFFFFF);
            zeroTickPaint.setStyle(Paint.Style.STROKE);
            zeroTickPaint.setStrokeWidth(1.0f * density);
            zeroTickPaint.setStrokeCap(Paint.Cap.ROUND);

            thumbHaloPaint.setStyle(Paint.Style.FILL);

            thumbCenterPaint.setColor(0xFF141720);
            thumbCenterPaint.setStyle(Paint.Style.FILL);

            thumbRingPaint.setStyle(Paint.Style.STROKE);
            thumbRingPaint.setStrokeWidth(2.1f * density);

            valPaint.setTextSize(11.5f * density);
            valPaint.setTypeface(Typeface.DEFAULT);
            valPaint.setTextAlign(Paint.Align.CENTER);

            freqPaint.setTextSize(11.5f * density);
            freqPaint.setTypeface(Typeface.DEFAULT);
            freqPaint.setTextAlign(Paint.Align.CENTER);
        }

        void setOnBandChangeListener(OnBandChangeListener l) {
            this.listener = l;
        }

        void setState(int[] levels, boolean enabled) {
            if (levels != null && levels.length == 5) {
                System.arraycopy(levels, 0, bandLevels, 0, 5);
            }
            this.eqEnabled = enabled;
            invalidate();
        }

        private float bandX(int idx, float w) {
            float sidePad = 34f * density;
            float span = Math.max(1f, w - sidePad * 2f);
            return sidePad + span * (idx / 4f);
        }

        private float trackTop() {
            return 38f * density;
        }

        private float trackBottom(float h) {
            return h - 38f * density;
        }

        private float levelToY(int levelMb, float top, float bottom) {
            float norm = (levelMb + 1000f) / 2000f;
            return bottom - norm * (bottom - top);
        }

        private int yToLevel(float y, float top, float bottom) {
            float norm = 1f - ((y - top) / Math.max(1f, bottom - top));
            norm = Math.max(0f, Math.min(1f, norm));
            int raw = Math.round((norm * 2000f) - 1000f);
            return Math.round(raw / 50f) * 50;
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth();
            float h = getHeight();
            if (w <= 0f || h <= 0f) return;

            // Single dark rounded One UI card (26dp radius)
            float radius = 26f * density;
            rect.set(0.5f * density, 0.5f * density, w - 0.5f * density, h - 0.5f * density);
            canvas.drawRoundRect(rect, radius, radius, cardPaint);

            float top = trackTop();
            float bottom = trackBottom(h);
            float midY = (top + bottom) * 0.5f;
            int activeCol = eqEnabled ? accentColor : 0x70FFFFFF;

            for (int i = 0; i < 5; i++) {
                float x = bandX(i, w);
                float thumbY = levelToY(bandLevels[i], top, bottom);
                boolean isDrag = (i == activeBand);

                // Subtle 0 dB center mark behind track
                canvas.drawLine(x - 6f * density, midY, x + 6f * density, midY, zeroTickPaint);

                // Full vertical background rail
                canvas.drawLine(x, top, x, bottom, trackBgPaint);

                // Bottom-up One UI accent fill from bottom to thumb
                if (bottom - thumbY > 1f) {
                    trackFillPaint.setColor(activeCol);
                    canvas.drawLine(x, bottom, x, thumbY, trackFillPaint);
                }

                // Hollow circular ring thumb (dark center + accent ring)
                float ringR = (isDrag ? 8.2f : 6.5f) * density;
                if (isDrag) {
                    thumbHaloPaint.setColor(VortexGramAudioPlayer.withAlpha(activeCol, 56));
                    canvas.drawCircle(x, thumbY, ringR + 6f * density, thumbHaloPaint);
                }
                canvas.drawCircle(x, thumbY, ringR, thumbCenterPaint);
                thumbRingPaint.setColor(activeCol);
                canvas.drawCircle(x, thumbY, ringR, thumbRingPaint);

                // dB value strictly above slider
                int db = Math.round(bandLevels[i] / 100f);
                String dbStr = (db > 0 ? "+" : "") + db;
                valPaint.setColor(isDrag ? 0xFFFFFFFF : (eqEnabled ? 0xCCFFFFFF : 0x66FFFFFF));
                canvas.drawText(dbStr, x, top - 16f * density, valPaint);

                // Frequency label strictly below slider
                freqPaint.setColor(isDrag ? 0xFFFFFFFF : 0xAAFFFFFF);
                canvas.drawText(FREQ_LABELS[i], x, h - 13f * density, freqPaint);
            }
        }

        private int findNearestBand(float x, float w) {
            int best = 0;
            float bestDist = Float.MAX_VALUE;
            for (int i = 0; i < 5; i++) {
                float d = Math.abs(x - bandX(i, w));
                if (d < bestDist) {
                    bestDist = d;
                    best = i;
                }
            }
            return best;
        }

        @Override
        public boolean onTouchEvent(MotionEvent ev) {
            float w = getWidth();
            float h = getHeight();
            if (w <= 0f || h <= 0f) return false;
            float top = trackTop();
            float bottom = trackBottom(h);

            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                    int band = findNearestBand(ev.getX(), w);
                    long now = SystemClock.elapsedRealtime();
                    if (band == lastTapBand && (now - lastTapMs) < 300L) {
                        lastTapMs = 0L;
                        bandLevels[band] = 0;
                        eqEnabled = true;
                        activeBand = -1;
                        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                        if (listener != null) listener.onBandChanged(band, 0, true);
                        invalidate();
                        return true;
                    }
                    lastTapMs = now;
                    lastTapBand = band;
                    activeBand = band;
                    eqEnabled = true;
                    int lvl = yToLevel(ev.getY(), top, bottom);
                    bandLevels[band] = lvl;
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                    if (listener != null) listener.onBandChanged(band, lvl, false);
                    invalidate();
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (activeBand >= 0) {
                        int moveLvl = yToLevel(ev.getY(), top, bottom);
                        if (moveLvl != bandLevels[activeBand]) {
                            eqEnabled = true;
                            bandLevels[activeBand] = moveLvl;
                            if (listener != null) listener.onBandChanged(activeBand, moveLvl, false);
                            invalidate();
                        }
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (activeBand >= 0) {
                        int finalBand = activeBand;
                        int finalLvl = bandLevels[finalBand];
                        activeBand = -1;
                        if (listener != null) listener.onBandChanged(finalBand, finalLvl, true);
                        invalidate();
                    }
                    return true;
            }
            return super.onTouchEvent(ev);
        }
    }

    private static final class OneUiHorizontalSlider extends View {
        interface OnChangeListener {
            void onChanged(float fraction, boolean isFinal);
        }

        private final Paint trackBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint trackFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint thumbHaloPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint thumbCenterPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint thumbRingPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float density;
        private final int accentColor;
        private float value = 0f;
        private boolean enabledState = false;
        private boolean dragging = false;
        private OnChangeListener listener;

        OneUiHorizontalSlider(Context ctx, int accent) {
            super(ctx);
            this.density = ctx.getResources().getDisplayMetrics().density;
            this.accentColor = accent;

            trackBgPaint.setColor(0x24FFFFFF);
            trackBgPaint.setStyle(Paint.Style.STROKE);
            trackBgPaint.setStrokeWidth(3.2f * density);
            trackBgPaint.setStrokeCap(Paint.Cap.ROUND);

            trackFillPaint.setStyle(Paint.Style.STROKE);
            trackFillPaint.setStrokeWidth(3.2f * density);
            trackFillPaint.setStrokeCap(Paint.Cap.ROUND);

            thumbHaloPaint.setStyle(Paint.Style.FILL);

            thumbCenterPaint.setColor(0xFF141720);
            thumbCenterPaint.setStyle(Paint.Style.FILL);

            thumbRingPaint.setStyle(Paint.Style.STROKE);
            thumbRingPaint.setStrokeWidth(2.1f * density);
        }

        void setOnChangeListener(OnChangeListener l) {
            this.listener = l;
        }

        void setState(float frac, boolean enabled) {
            this.value = Math.max(0f, Math.min(1f, frac));
            this.enabledState = enabled;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth();
            float h = getHeight();
            if (w <= 0f || h <= 0f) return;

            float padX = 12f * density;
            float leftX = padX;
            float rightX = w - padX;
            float cy = h * 0.5f;
            float thumbX = leftX + (rightX - leftX) * value;
            int activeCol = enabledState ? accentColor : 0x70FFFFFF;

            canvas.drawLine(leftX, cy, rightX, cy, trackBgPaint);
            if (thumbX - leftX > 1f) {
                trackFillPaint.setColor(activeCol);
                canvas.drawLine(leftX, cy, thumbX, cy, trackFillPaint);
            }

            float ringR = (dragging ? 8.0f : 6.5f) * density;
            if (dragging) {
                thumbHaloPaint.setColor(VortexGramAudioPlayer.withAlpha(activeCol, 56));
                canvas.drawCircle(thumbX, cy, ringR + 5.5f * density, thumbHaloPaint);
            }
            canvas.drawCircle(thumbX, cy, ringR, thumbCenterPaint);
            thumbRingPaint.setColor(activeCol);
            canvas.drawCircle(thumbX, cy, ringR, thumbRingPaint);
        }

        private float touchToFraction(float x) {
            float padX = 12f * density;
            float span = Math.max(1f, getWidth() - padX * 2f);
            return Math.max(0f, Math.min(1f, (x - padX) / span));
        }

        @Override
        public boolean onTouchEvent(MotionEvent ev) {
            float frac = touchToFraction(ev.getX());
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    dragging = true;
                    enabledState = true;
                    if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                    value = frac;
                    if (listener != null) listener.onChanged(value, false);
                    invalidate();
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (dragging) {
                        value = frac;
                        if (listener != null) listener.onChanged(value, false);
                        invalidate();
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (dragging) {
                        dragging = false;
                        value = frac;
                        if (listener != null) listener.onChanged(value, true);
                        invalidate();
                    }
                    return true;
            }
            return super.onTouchEvent(ev);
        }
    }

    // -------------------------------------------------------------------------
    // UI Builders & Vector Icons
    // -------------------------------------------------------------------------

    private ImageView buildCleanIconBtn(Drawable icon, int padDp) {
        ImageView iv = new ImageView(ctx);
        iv.setImageDrawable(icon);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int p = dp(padDp);
        iv.setPadding(p, p, p, p);
        iv.setBackground(VortexGramAudioPlayer.createRippleDrawable(ctx, Color.TRANSPARENT, 0x2EFFFFFF, 24));
        iv.setClickable(true);
        return iv;
    }

    private ImageView buildRoundToolBtn(Drawable icon) {
        ImageView iv = new ImageView(ctx);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int p = dp(8);
        iv.setPadding(p, p, p, p);
        iv.setClickable(true);
        styleRoundToolBtn(iv, icon, false);
        return iv;
    }

    private void styleRoundToolBtn(ImageView iv, Drawable icon, boolean active) {
        iv.setImageDrawable(icon);
        int bg = active ? currentAccentColor : 0x1EFFFFFF;
        iv.setBackground(VortexGramAudioPlayer.createRippleDrawable(ctx, bg, 0x38FFFFFF, 17));
    }

    private TextView buildOffsetTap(String label) {
        TextView tv = new TextView(ctx);
        tv.setText(label);
        tv.setTextColor(0xEEFFFFFF);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(8), 0, dp(8), 0);
        tv.setBackground(VortexGramAudioPlayer.createRippleDrawable(ctx, Color.TRANSPARENT, 0x30FFFFFF, 12));
        tv.setClickable(true);
        return tv;
    }

    private LinearLayout buildVerticalDockSlot() {
        LinearLayout ll = new LinearLayout(ctx);
        ll.setOrientation(LinearLayout.VERTICAL);
        ll.setGravity(Gravity.CENTER_HORIZONTAL | Gravity.TOP);
        ll.setPadding(dp(4), dp(8), dp(4), dp(2));
        ll.setBackground(VortexGramAudioPlayer.createRippleDrawable(ctx, Color.TRANSPARENT, 0x24FFFFFF, 14));
        ll.setClickable(true);
        return ll;
    }

    private TextView buildVerticalDockLabel(String text) {
        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextColor(0xB8FFFFFF);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        tv.setGravity(Gravity.CENTER);
        tv.setSingleLine(true);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        return tv;
    }

    private LinearLayout.LayoutParams buildVerticalDockLabelLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(4);
        return lp;
    }

    private static String formatTrackTime(long ms) {
        long totalSec = Math.max(0L, ms / 1000L);
        long min = totalSec / 60L;
        long sec = totalSec % 60L;
        return min + ":" + (sec < 10 ? "0" : "") + sec;
    }

    private static String formatSpeedShort(float speed) {
        if (Math.abs(speed - 1.0f) < 0.04f) return "1x";
        if (Math.abs(speed - 2.0f) < 0.04f) return "2x";
        if (Math.abs(speed - 1.5f) < 0.04f) return "1.5x";
        if (Math.abs(speed - 0.5f) < 0.04f) return "0.5x";
        return String.format(Locale.US, "%.2fx", speed).replaceAll("0+x$", "x");
    }

    private int getResourceBarHeight(String resName) {
        try {
            int resId = ctx.getResources().getIdentifier(resName, "dimen", "android");
            if (resId > 0) return ctx.getResources().getDimensionPixelSize(resId);
        } catch (Throwable ignored) {}
        return 0;
    }

    private int dp(float v) {
        return Math.round(v * ctx.getResources().getDisplayMetrics().density);
    }

    // -------------------------------------------------------------------------
    // Crisp Custom Vector Icons
    // -------------------------------------------------------------------------

    private Drawable createChevronDownIcon(final int color) {
        return new VectorIconDrawable() {
            @Override
            public void draw(Canvas canvas) {
                Paint p = strokePaint(color, 2.2f);
                float w = getBounds().width(), h = getBounds().height();
                Path path = new Path();
                path.moveTo(w * 0.22f, h * 0.36f);
                path.lineTo(w * 0.50f, h * 0.64f);
                path.lineTo(w * 0.78f, h * 0.36f);
                canvas.drawPath(path, p);
            }
        };
    }

    private Drawable createMoreDotsIcon(final int color) {
        return new VectorIconDrawable() {
            @Override
            public void draw(Canvas canvas) {
                Paint p = fillPaint(color);
                float w = getBounds().width(), h = getBounds().height();
                float r = Math.max(2f, w * 0.085f);
                canvas.drawCircle(w * 0.5f, h * 0.24f, r, p);
                canvas.drawCircle(w * 0.5f, h * 0.50f, r, p);
                canvas.drawCircle(w * 0.5f, h * 0.76f, r, p);
            }
        };
    }

    private Drawable createMusicNoteIcon(final int color) {
        return new VectorIconDrawable() {
            @Override
            public void draw(Canvas canvas) {
                Paint fp = fillPaint(color);
                Paint sp = strokePaint(color, 2.6f);
                float w = getBounds().width(), h = getBounds().height();
                canvas.drawCircle(w * 0.30f, h * 0.72f, w * 0.12f, fp);
                canvas.drawCircle(w * 0.70f, h * 0.64f, w * 0.12f, fp);
                canvas.drawLine(w * 0.40f, h * 0.70f, w * 0.40f, h * 0.24f, sp);
                canvas.drawLine(w * 0.80f, h * 0.62f, w * 0.80f, h * 0.18f, sp);
                canvas.drawLine(w * 0.40f, h * 0.24f, w * 0.80f, h * 0.18f, sp);
            }
        };
    }

    private Drawable createPlayIcon(final int color) {
        return new VectorIconDrawable() {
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

    private Drawable createPauseIcon(final int color) {
        return new VectorIconDrawable() {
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

    private Drawable createSkipIcon(final boolean next, final int color) {
        return new VectorIconDrawable() {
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

    /** mode: 0 = off, 1 = repeat all (dot below), 2 = repeat one ('1' in center). */
    private Drawable createRepeatIcon(final int color, final int mode) {
        return new VectorIconDrawable() {
            @Override
            public void draw(Canvas canvas) {
                Paint p = strokePaint(color, 1.9f);
                Paint fp = fillPaint(color);
                float w = getBounds().width(), h = getBounds().height();
                Path top = new Path();
                top.moveTo(w * 0.18f, h * 0.42f);
                top.lineTo(w * 0.18f, h * 0.30f);
                top.quadTo(w * 0.18f, h * 0.22f, w * 0.28f, h * 0.22f);
                top.lineTo(w * 0.76f, h * 0.22f);
                canvas.drawPath(top, p);
                canvas.drawLine(w * 0.66f, h * 0.12f, w * 0.78f, h * 0.22f, p);
                canvas.drawLine(w * 0.66f, h * 0.32f, w * 0.78f, h * 0.22f, p);

                Path bot = new Path();
                bot.moveTo(w * 0.82f, h * 0.54f);
                bot.lineTo(w * 0.82f, h * 0.66f);
                bot.quadTo(w * 0.82f, h * 0.74f, w * 0.72f, h * 0.74f);
                bot.lineTo(w * 0.24f, h * 0.74f);
                canvas.drawPath(bot, p);
                canvas.drawLine(w * 0.34f, h * 0.64f, w * 0.22f, h * 0.74f, p);
                canvas.drawLine(w * 0.34f, h * 0.84f, w * 0.22f, h * 0.74f, p);

                if (mode == 1) {
                    canvas.drawCircle(w * 0.50f, h * 0.91f, Math.max(2f, w * 0.06f), fp);
                } else if (mode == 2) {
                    Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
                    tp.setColor(color);
                    tp.setTypeface(Typeface.DEFAULT_BOLD);
                    tp.setTextAlign(Paint.Align.CENTER);
                    tp.setTextSize(w * 0.34f);
                    canvas.drawText("1", w * 0.50f, h * 0.59f, tp);
                }
            }
        };
    }

    private Drawable createShuffleIcon(final int color) {
        return new VectorIconDrawable() {
            @Override
            public void draw(Canvas canvas) {
                Paint p = strokePaint(color, 1.9f);
                float w = getBounds().width(), h = getBounds().height();
                Path p1 = new Path();
                p1.moveTo(w * 0.16f, h * 0.28f);
                p1.lineTo(w * 0.36f, h * 0.28f);
                p1.lineTo(w * 0.64f, h * 0.72f);
                p1.lineTo(w * 0.82f, h * 0.72f);
                canvas.drawPath(p1, p);
                canvas.drawLine(w * 0.72f, h * 0.62f, w * 0.84f, h * 0.72f, p);
                canvas.drawLine(w * 0.72f, h * 0.82f, w * 0.84f, h * 0.72f, p);

                Path p2 = new Path();
                p2.moveTo(w * 0.16f, h * 0.72f);
                p2.lineTo(w * 0.36f, h * 0.72f);
                p2.lineTo(w * 0.64f, h * 0.28f);
                p2.lineTo(w * 0.82f, h * 0.28f);
                canvas.drawPath(p2, p);
                canvas.drawLine(w * 0.72f, h * 0.18f, w * 0.84f, h * 0.28f, p);
                canvas.drawLine(w * 0.72f, h * 0.38f, w * 0.84f, h * 0.28f, p);
            }
        };
    }

    private Drawable createLyricsQuoteIcon(final int color) {
        return new VectorIconDrawable() {
            @Override
            public void draw(Canvas canvas) {
                Paint sp = strokePaint(color, 1.8f);
                float w = getBounds().width(), h = getBounds().height();
                RectF bubble = new RectF(w * 0.14f, h * 0.16f, w * 0.86f, h * 0.70f);
                canvas.drawRoundRect(bubble, w * 0.14f, w * 0.14f, sp);
                Path tail = new Path();
                tail.moveTo(w * 0.30f, h * 0.70f);
                tail.lineTo(w * 0.24f, h * 0.86f);
                tail.lineTo(w * 0.44f, h * 0.70f);
                canvas.drawPath(tail, sp);
                canvas.drawLine(w * 0.30f, h * 0.36f, w * 0.70f, h * 0.36f, sp);
                canvas.drawLine(w * 0.30f, h * 0.52f, w * 0.56f, h * 0.52f, sp);
            }
        };
    }

    private Drawable createNowPlayingBarsIcon(final int color) {
        return new Drawable() {
            private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final RectF r = new RectF();
            @Override
            public void draw(Canvas c) {
                float w = getBounds().width();
                float h = getBounds().height();
                if (w <= 0 || h <= 0) return;
                p.setStyle(Paint.Style.FILL);
                p.setColor(color);
                float bw = w * 0.22f;
                float rad = bw * 0.5f;
                float[] hs = new float[] { 0.52f, 0.92f, 0.68f };
                float[] xs = new float[] { w * 0.14f, w * 0.50f, w * 0.86f };
                for (int i = 0; i < 3; i++) {
                    float bh = h * hs[i];
                    r.set(xs[i] - bw * 0.5f, h - bh, xs[i] + bw * 0.5f, h);
                    c.drawRoundRect(r, rad, rad, p);
                }
            }
            @Override public void setAlpha(int alpha) {}
            @Override public void setColorFilter(ColorFilter cf) {}
            @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
        };
    }

    private Drawable createEqIcon(final int color) {
        return new VectorIconDrawable() {
            @Override
            public void draw(Canvas canvas) {
                Paint sp = strokePaint(color, 1.85f);
                Paint fp = fillPaint(color);
                float w = getBounds().width(), h = getBounds().height();
                float r = Math.max(2.2f, w * 0.085f);
                // 3 vertical equalizer sliders
                canvas.drawLine(w * 0.22f, h * 0.18f, w * 0.22f, h * 0.82f, sp);
                canvas.drawCircle(w * 0.22f, h * 0.62f, r, fp);

                canvas.drawLine(w * 0.50f, h * 0.18f, w * 0.50f, h * 0.82f, sp);
                canvas.drawCircle(w * 0.50f, h * 0.36f, r, fp);

                canvas.drawLine(w * 0.78f, h * 0.18f, w * 0.78f, h * 0.82f, sp);
                canvas.drawCircle(w * 0.78f, h * 0.56f, r, fp);
            }
        };
    }

    private Drawable createQueuePlayIcon(final int color) {
        return new VectorIconDrawable() {
            @Override
            public void draw(Canvas canvas) {
                Paint sp = strokePaint(color, 1.9f);
                Paint fp = fillPaint(color);
                float w = getBounds().width(), h = getBounds().height();
                canvas.drawLine(w * 0.16f, h * 0.26f, w * 0.82f, h * 0.26f, sp);
                canvas.drawLine(w * 0.16f, h * 0.50f, w * 0.62f, h * 0.50f, sp);
                canvas.drawLine(w * 0.16f, h * 0.74f, w * 0.50f, h * 0.74f, sp);
                Path tri = new Path();
                tri.moveTo(w * 0.64f, h * 0.56f);
                tri.lineTo(w * 0.88f, h * 0.70f);
                tri.lineTo(w * 0.64f, h * 0.84f);
                tri.close();
                canvas.drawPath(tri, fp);
            }
        };
    }

    private Drawable createSpeedGaugeIcon(final int color) {
        return new VectorIconDrawable() {
            @Override
            public void draw(Canvas canvas) {
                Paint sp = strokePaint(color, 1.9f);
                Paint fp = fillPaint(color);
                float w = getBounds().width(), h = getBounds().height();
                RectF arc = new RectF(w * 0.14f, h * 0.20f, w * 0.86f, h * 0.92f);
                canvas.drawArc(arc, 180f, 180f, false, sp);
                canvas.drawLine(w * 0.50f, h * 0.62f, w * 0.70f, h * 0.36f, sp);
                canvas.drawCircle(w * 0.50f, h * 0.62f, w * 0.08f, fp);
            }
        };
    }


    private Drawable createBookmarkIcon(final int color, final boolean filled) {
        return new VectorIconDrawable() {
            @Override
            public void draw(Canvas canvas) {
                Paint p = filled ? fillPaint(color) : strokePaint(color, 1.9f);
                float w = getBounds().width(), h = getBounds().height();
                Path path = new Path();
                path.moveTo(w * 0.26f, h * 0.16f);
                path.lineTo(w * 0.74f, h * 0.16f);
                path.lineTo(w * 0.74f, h * 0.84f);
                path.lineTo(w * 0.50f, h * 0.68f);
                path.lineTo(w * 0.26f, h * 0.84f);
                path.close();
                canvas.drawPath(path, p);
            }
        };
    }

    private Drawable createAbLoopIcon(final int color) {
        return new VectorIconDrawable() {
            @Override
            public void draw(Canvas canvas) {
                Paint sp = strokePaint(color, 1.85f);
                float w = getBounds().width(), h = getBounds().height();
                canvas.drawLine(w * 0.20f, h * 0.32f, w * 0.78f, h * 0.32f, sp);
                canvas.drawLine(w * 0.66f, h * 0.20f, w * 0.78f, h * 0.32f, sp);
                canvas.drawLine(w * 0.66f, h * 0.44f, w * 0.78f, h * 0.32f, sp);
                canvas.drawLine(w * 0.80f, h * 0.68f, w * 0.22f, h * 0.68f, sp);
                canvas.drawLine(w * 0.34f, h * 0.56f, w * 0.22f, h * 0.68f, sp);
                canvas.drawLine(w * 0.34f, h * 0.80f, w * 0.22f, h * 0.68f, sp);
                canvas.drawLine(w * 0.16f, h * 0.22f, w * 0.16f, h * 0.42f, sp);
                canvas.drawLine(w * 0.84f, h * 0.58f, w * 0.84f, h * 0.78f, sp);
            }
        };
    }

    private Drawable createEditNoteIcon(final int color) {
        return new VectorIconDrawable() {
            @Override
            public void draw(Canvas canvas) {
                Paint sp = strokePaint(color, 1.8f);
                float w = getBounds().width(), h = getBounds().height();
                Path pen = new Path();
                pen.moveTo(w * 0.22f, h * 0.78f);
                pen.lineTo(w * 0.28f, h * 0.58f);
                pen.lineTo(w * 0.68f, h * 0.18f);
                pen.lineTo(w * 0.82f, h * 0.32f);
                pen.lineTo(w * 0.42f, h * 0.72f);
                pen.close();
                canvas.drawPath(pen, sp);
            }
        };
    }

    private Drawable createDeleteTrashIcon(final int color) {
        return new VectorIconDrawable() {
            @Override
            public void draw(Canvas canvas) {
                Paint sp = strokePaint(color, 1.8f);
                float w = getBounds().width(), h = getBounds().height();
                canvas.drawLine(w * 0.20f, h * 0.28f, w * 0.80f, h * 0.28f, sp);
                canvas.drawLine(w * 0.38f, h * 0.18f, w * 0.62f, h * 0.18f, sp);
                Path body = new Path();
                body.moveTo(w * 0.28f, h * 0.28f);
                body.lineTo(w * 0.32f, h * 0.80f);
                body.lineTo(w * 0.68f, h * 0.80f);
                body.lineTo(w * 0.72f, h * 0.28f);
                canvas.drawPath(body, sp);
                canvas.drawLine(w * 0.44f, h * 0.42f, w * 0.44f, h * 0.68f, sp);
                canvas.drawLine(w * 0.56f, h * 0.42f, w * 0.56f, h * 0.68f, sp);
            }
        };
    }

    private abstract class VectorIconDrawable extends Drawable {
        Paint strokePaint(int color, float widthDp) {
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setColor(color);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            p.setStrokeWidth(dp(widthDp));
            return p;
        }

        Paint fillPaint(int color) {
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setColor(color);
            p.setStyle(Paint.Style.FILL);
            return p;
        }

        @Override public void setAlpha(int alpha) {}
        @Override public void setColorFilter(ColorFilter colorFilter) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
