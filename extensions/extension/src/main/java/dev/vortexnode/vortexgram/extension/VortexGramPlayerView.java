package dev.vortexnode.vortexgram.extension;

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.SystemClock;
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
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Full-screen Vortex Player (Stage 4.1 Step 2):
 *  - Toggleable via VortexGram Settings ("Vortex Player"); stock player stays 100% intact when OFF
 *  - Edge-to-edge white status/nav bar icons & rich 3-stop ambient gradient from live album artwork
 *  - Clean borderless rounded cover art with breathing pause animation & swipe-left/right track skip
 *  - Custom Canvas VortexSeekBar (Spotify / YouTube Music style thin track + circular expanding thumb)
 *  - Segmented Cover | Inline Synced Lyrics stage (Apple Music style typography + bilingual NMT + offset)
 *  - Unified Dark Glass BottomSheets for ALL popups (Menu, Speed, Sleep Timer, Queue, Manual Search)
 *  - Swipe-down to dismiss & comprehensive VortexGramLogManager telemetry.
 */
public final class VortexGramPlayerView extends FrameLayout {

    private static final String TAG_VORTEX_PLAYER = "vg_vortex_player_root";
    private static final int DEFAULT_TOP_COLOR = 0xFF1C2538;
    private static final int DEFAULT_MID_COLOR = 0xFF111622;
    private static final int DEFAULT_BOT_COLOR = 0xFF0A0C12;
    private static final int DEFAULT_ACCENT_COLOR = 0xFF4DA6FF;

    private final Context ctx;
    private final WeakReference<Object> alertRef;
    private final WeakReference<Dialog> dialogRef;

    // Saved window bar state for clean restore on dismiss
    private int savedSystemBarsAppearance = -1;
    private int savedSystemUiVis = -1;
    private int savedStatusBarColor = Color.TRANSPARENT;
    private int savedNavBarColor = Color.TRANSPARENT;

    // Root & dynamic 3-stop gradient
    private final LinearLayout contentCol;
    private int currentTopColor = DEFAULT_TOP_COLOR;
    private int currentMidColor = DEFAULT_MID_COLOR;
    private int currentBotColor = DEFAULT_BOT_COLOR;
    private int currentAccentColor = DEFAULT_ACCENT_COLOR;
    private ValueAnimator bgAnimator;

    // Top bar
    private final TextView tabCoverTv;
    private final TextView tabLyricsTv;

    // Center stage
    private final FrameLayout coverStage;
    private final FrameLayout coverCard;
    private final ImageView coverImage;
    private final FrameLayout coverPlaceholder;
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

    // Track info & custom seekbar
    private final TextView titleTv;
    private final TextView artistTv;
    private final ImageView profileBtn;
    private final VortexSeekBar seekBar;
    private final TextView curTimeTv;
    private final TextView durTimeTv;

    // Transport & bottom dock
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
    private final LinearLayout queueDockBtn;

    // Live state
    private boolean lyricsMode = false;
    private boolean isDraggingSeek = false;
    private boolean lastPausedState = false;
    private boolean coverScaleInitialized = false;
    private String lastTrackKey = "";
    private int lastTrackDurSec = 0;
    private int lastCoverHash = 0;
    private Bitmap lastCoverBmp = null;
    private long manualLyricsScrollUntil = 0L;
    private float dragStartX = 0f;
    private float dragStartY = 0f;
    private int dragAxis = 0; // 0=none, 1=vertical(dismiss), 2=horizontal(skip)
    private boolean attached = true;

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
                    + "x bridge=" + VortexGramAudioPlayer.getBridgeStatus());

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
        applyAmbientGradient(currentTopColor, currentMidColor, currentBotColor);

        contentCol = new LinearLayout(ctx);
        contentCol.setOrientation(LinearLayout.VERTICAL);
        int initTopInset = getResourceBarHeight("status_bar_height");
        int initBotInset = getResourceBarHeight("navigation_bar_height");
        contentCol.setPadding(dp(22), dp(8) + initTopInset, dp(22), dp(14) + initBotInset);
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
                contentCol.setPadding(dp(22), dp(8) + topInset, dp(22), dp(14) + bottomInset);
                return insets;
            });
        }

        // ---------------------------------------------------------------------
        // 1. Top Header Bar: [v] | [Cover | Lyrics] | [:]
        // ---------------------------------------------------------------------
        LinearLayout header = new LinearLayout(ctx);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams hdrLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(46));
        contentCol.addView(header, hdrLp);

        ImageView dismissBtn = buildCleanIconBtn(createChevronDownIcon(0xEEFFFFFF), 11);
        dismissBtn.setOnClickListener(v -> dismissPlayer("header_btn"));
        header.addView(dismissBtn, new LinearLayout.LayoutParams(dp(40), dp(40)));

        // Center segmented switcher (YouTube Music style dark translucent capsule)
        FrameLayout centerWrap = new FrameLayout(ctx);
        header.addView(centerWrap, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout segWrap = new LinearLayout(ctx);
        segWrap.setOrientation(LinearLayout.HORIZONTAL);
        segWrap.setGravity(Gravity.CENTER_VERTICAL);
        segWrap.setPadding(dp(3), dp(3), dp(3), dp(3));
        GradientDrawable segBg = new GradientDrawable();
        segBg.setColor(0x30000000);
        segBg.setCornerRadius(dp(17));
        segWrap.setBackground(segBg);
        centerWrap.addView(segWrap, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, dp(34), Gravity.CENTER));

        tabCoverTv = buildSegmentTab(VortexGramLocales.t(ctx, "audio_player_tab_cover"));
        tabLyricsTv = buildSegmentTab(VortexGramLocales.t(ctx, "audio_lyrics_menu"));
        tabCoverTv.setOnClickListener(v -> setLyricsMode(false));
        tabLyricsTv.setOnClickListener(v -> setLyricsMode(true));
        segWrap.addView(tabCoverTv, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));
        segWrap.addView(tabLyricsTv, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));

        ImageView menuBtn = buildCleanIconBtn(createMoreDotsIcon(0xEEFFFFFF), 11);
        menuBtn.setOnClickListener(v -> {
            VortexGramLogManager.i(ctx, "[VortexPlayer] transport=vortex_menu");
            showVortexMenuSheet();
        });
        header.addView(menuBtn, new LinearLayout.LayoutParams(dp(40), dp(40)));

        attachSwipeGestures(header, false);

        // ---------------------------------------------------------------------
        // 2. Center Stage (weight=1f): Clean Cover Art <-> Synced Lyrics
        // ---------------------------------------------------------------------
        FrameLayout stageHost = new FrameLayout(ctx);
        LinearLayout.LayoutParams stageLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        stageLp.topMargin = dp(8);
        stageLp.bottomMargin = dp(12);
        contentCol.addView(stageHost, stageLp);

        // 2a. Cover Stage (swipe down to dismiss, swipe left/right to skip track)
        coverStage = new FrameLayout(ctx);
        attachSwipeGestures(coverStage, true);
        stageHost.addView(coverStage, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        int screenW = ctx.getResources().getDisplayMetrics().widthPixels;
        int screenH = ctx.getResources().getDisplayMetrics().heightPixels;
        int coverSide = Math.min(screenW - dp(48), (int) (screenH * 0.41f));
        coverSide = Math.max(dp(220), Math.min(coverSide, dp(360)));

        coverCard = new FrameLayout(ctx);
        if (Build.VERSION.SDK_INT >= 21) {
            coverCard.setElevation(dp(18));
            coverCard.setOutlineProvider(new ViewOutlineProvider() {
                @Override
                public void getOutline(View view, Outline outline) {
                    outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dp(16));
                }
            });
            coverCard.setClipToOutline(true);
        }
        coverStage.addView(coverCard, new FrameLayout.LayoutParams(coverSide, coverSide, Gravity.CENTER));

        // Single clean gradient placeholder (no double box!)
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

        // 2b. Inline Synced Lyrics Stage (Apple Music / Spotify Lyrics style)
        lyricsStage = new LinearLayout(ctx);
        lyricsStage.setOrientation(LinearLayout.VERTICAL);
        lyricsStage.setVisibility(View.GONE);
        stageHost.addView(lyricsStage, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Clean compact lyrics toolbar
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

        View lyrSpacer = new View(ctx);
        lyrTools.addView(lyrSpacer, new LinearLayout.LayoutParams(0, 1, 1f));

        // Unified compact sync offset capsule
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
        lyricsStage.addView(lyrBody, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        lyrLoadingPb = new ProgressBar(ctx);
        lyrLoadingPb.setVisibility(View.GONE);
        lyrBody.addView(lyrLoadingPb, new FrameLayout.LayoutParams(dp(34), dp(34), Gravity.CENTER));

        lyrScrollView = new ScrollView(ctx);
        lyrScrollView.setVerticalScrollBarEnabled(false);
        lyrScrollView.setVerticalFadingEdgeEnabled(true);
        lyrScrollView.setFadingEdgeLength(dp(36));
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
        // 3. Track Info Row: Marquee Title + Artist + Clean Add-to-Profile Icon
        // ---------------------------------------------------------------------
        LinearLayout infoRow = new LinearLayout(ctx);
        infoRow.setOrientation(LinearLayout.HORIZONTAL);
        infoRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams infoLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        infoLp.bottomMargin = dp(12);
        contentCol.addView(infoRow, infoLp);

        LinearLayout textCol = new LinearLayout(ctx);
        textCol.setOrientation(LinearLayout.VERTICAL);
        infoRow.addView(textCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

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
        textCol.addView(titleTv);

        artistTv = new TextView(ctx);
        artistTv.setTextColor(0xB3FFFFFF);
        artistTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        artistTv.setSingleLine(true);
        artistTv.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams artLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        artLp.topMargin = dp(3);
        textCol.addView(artistTv, artLp);

        profileBtn = buildCleanIconBtn(VortexGramAudioPlayer.createProfileMusicIcon(ctx, 0xD8FFFFFF), 9);
        profileBtn.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            triggerProfileToggle();
        });
        LinearLayout.LayoutParams profLp = new LinearLayout.LayoutParams(dp(40), dp(40));
        profLp.leftMargin = dp(10);
        infoRow.addView(profileBtn, profLp);

        // ---------------------------------------------------------------------
        // 4. Custom Spotify/YTM Canvas SeekBar + Timestamps
        // ---------------------------------------------------------------------
        seekBar = new VortexSeekBar(ctx);
        seekBar.setOnSeekListener(new VortexSeekBar.OnSeekListener() {
            @Override
            public void onSeekStart(float fraction) {
                isDraggingSeek = true;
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
                if (lastTrackDurSec > 0) {
                    long targetMs = (long) (fraction * lastTrackDurSec * 1000L);
                    VortexGramAudioPlayer.seekToTimestampMs(ctx, targetMs, lastTrackDurSec);
                    VortexGramLogManager.i(ctx, "[VortexPlayer] seek_bar ms=" + targetMs);
                }
            }
        });
        contentCol.addView(seekBar, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(28)));

        LinearLayout timeRow = new LinearLayout(ctx);
        timeRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams timeLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        timeLp.topMargin = dp(1);
        timeLp.bottomMargin = dp(14);
        contentCol.addView(timeRow, timeLp);

        curTimeTv = new TextView(ctx);
        curTimeTv.setText("0:00");
        curTimeTv.setTextColor(0x99FFFFFF);
        curTimeTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        timeRow.addView(curTimeTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        durTimeTv = new TextView(ctx);
        durTimeTv.setText("0:00");
        durTimeTv.setTextColor(0x99FFFFFF);
        durTimeTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        durTimeTv.setGravity(Gravity.END);
        timeRow.addView(durTimeTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        // ---------------------------------------------------------------------
        // 5. Transport Row: Repeat | Prev | Play/Pause (64dp) | Next | Speed
        // ---------------------------------------------------------------------
        LinearLayout transportRow = new LinearLayout(ctx);
        transportRow.setOrientation(LinearLayout.HORIZONTAL);
        transportRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams trRowLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(72));
        trRowLp.bottomMargin = dp(18);
        contentCol.addView(transportRow, trRowLp);

        ImageView repeatBtn = buildCleanIconBtn(createRepeatIcon(0xCCFFFFFF), 11);
        repeatBtn.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            VortexGramLogManager.i(ctx, "[VortexPlayer] transport=repeat_shuffle");
            triggerNativeButton(0);
        });
        transportRow.addView(repeatBtn, new LinearLayout.LayoutParams(dp(44), dp(44)));

        transportRow.addView(new View(ctx), new LinearLayout.LayoutParams(0, 1, 1f));

        ImageView prevBtn = buildCleanIconBtn(createSkipIcon(false, 0xF2FFFFFF), 9);
        prevBtn.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            VortexGramLogManager.i(ctx, "[VortexPlayer] transport=prev");
            triggerNativeButton(1);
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
            triggerNativeButton(3);
        });
        transportRow.addView(nextBtn, new LinearLayout.LayoutParams(dp(48), dp(48)));

        transportRow.addView(new View(ctx), new LinearLayout.LayoutParams(0, 1, 1f));

        speedBtn = new TextView(ctx);
        speedBtn.setText("1x");
        speedBtn.setTextColor(0xD8FFFFFF);
        speedBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        speedBtn.setTypeface(Typeface.DEFAULT_BOLD);
        speedBtn.setGravity(Gravity.CENTER);
        speedBtn.setSingleLine(true);
        styleSpeedButton(false);
        speedBtn.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            showSpeedPickerSheet();
        });
        transportRow.addView(speedBtn, new LinearLayout.LayoutParams(dp(44), dp(32)));

        // ---------------------------------------------------------------------
        // 6. Clean Bottom Bar (YouTube Music style: borderless tabs + unique icons)
        // ---------------------------------------------------------------------
        LinearLayout bottomDock = new LinearLayout(ctx);
        bottomDock.setOrientation(LinearLayout.HORIZONTAL);
        bottomDock.setGravity(Gravity.CENTER_VERTICAL);
        contentCol.addView(bottomDock, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(42)));

        // 6a. Sleep Timer
        sleepDockBtn = buildCleanDockSlot();
        sleepDockIcon = new ImageView(ctx);
        sleepDockIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        sleepDockBtn.addView(sleepDockIcon, new LinearLayout.LayoutParams(dp(18), dp(18)));
        sleepDockText = buildDockLabel(VortexGramLocales.t(ctx, "audio_sleep_timer_menu"));
        sleepDockBtn.addView(sleepDockText, buildDockLabelLp());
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

        // 6b. Lyrics toggle (unique quote/lyrics icon + bottom indicator dot)
        LinearLayout lyricsWrap = new LinearLayout(ctx);
        lyricsWrap.setOrientation(LinearLayout.VERTICAL);
        lyricsWrap.setGravity(Gravity.CENTER);

        lyricsDockBtn = buildCleanDockSlot();
        lyricsDockIcon = new ImageView(ctx);
        lyricsDockIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        lyricsDockIcon.setImageDrawable(createLyricsQuoteIcon(0xB8FFFFFF));
        lyricsDockBtn.addView(lyricsDockIcon, new LinearLayout.LayoutParams(dp(18), dp(18)));
        lyricsDockText = buildDockLabel(VortexGramLocales.t(ctx, "audio_lyrics_menu"));
        lyricsDockBtn.addView(lyricsDockText, buildDockLabelLp());
        lyricsDockBtn.setOnClickListener(v -> setLyricsMode(!lyricsMode));
        lyricsWrap.addView(lyricsDockBtn, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(36)));

        lyricsDockDot = new View(ctx);
        GradientDrawable dotBg = new GradientDrawable();
        dotBg.setShape(GradientDrawable.OVAL);
        dotBg.setColor(0xFFFFFFFF);
        lyricsDockDot.setBackground(dotBg);
        lyricsDockDot.setVisibility(View.INVISIBLE);
        lyricsWrap.addView(lyricsDockDot, new LinearLayout.LayoutParams(dp(4), dp(4)));

        bottomDock.addView(lyricsWrap, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));

        // 6c. Queue button (unique playlist-play icon)
        queueDockBtn = buildCleanDockSlot();
        ImageView queueIcon = new ImageView(ctx);
        queueIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        queueIcon.setImageDrawable(createQueuePlayIcon(0xB8FFFFFF));
        queueDockBtn.addView(queueIcon, new LinearLayout.LayoutParams(dp(18), dp(18)));
        TextView queueText = buildDockLabel(VortexGramLocales.t(ctx, "audio_player_queue"));
        queueDockBtn.addView(queueText, buildDockLabelLp());
        queueDockBtn.setOnClickListener(v -> showQueueSheet());
        bottomDock.addView(queueDockBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));

        // Initial visual state
        updateSegmentedTabs();
        updateSleepDockButton();
        VortexGramAudioPlayer.setVortexTimerListener(this::updateSleepDockButton);

        refreshLiveState();
        VortexGramAudioPlayer.mainHandler.post(uiTicker);
    }

    @Override
    protected void onDetachedFromWindow() {
        attached = false;
        VortexGramAudioPlayer.mainHandler.removeCallbacks(uiTicker);
        if (bgAnimator != null) {
            bgAnimator.cancel();
            bgAnimator = null;
        }
        VortexGramAudioPlayer.setVortexTimerListener(null);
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

    private void attachSwipeGestures(View target, final boolean allowHorizontalSkip) {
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
                        if (allowHorizontalSkip && Math.abs(dx) > dp(16) && Math.abs(dx) > Math.abs(dy) * 1.25f) {
                            dragAxis = 2;
                        } else if (dy > dp(14) && dy > Math.abs(dx) * 1.15f) {
                            dragAxis = 1;
                        }
                    }
                    if (dragAxis == 1) {
                        setTranslationY(Math.max(0f, dy));
                        float alpha = Math.max(0.55f, 1f - dy / (dp(420) * 1f));
                        setAlpha(alpha);
                        return true;
                    } else if (dragAxis == 2) {
                        coverCard.setTranslationX(dx * 0.45f);
                        return true;
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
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
                        if (totalDx < -dp(72)) {
                            performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                            VortexGramLogManager.i(ctx, "[VortexPlayer] swipe_skip=next");
                            triggerNativeButton(3);
                        } else if (totalDx > dp(72)) {
                            performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                            VortexGramLogManager.i(ctx, "[VortexPlayer] swipe_skip=prev");
                            triggerNativeButton(1);
                        }
                        return true;
                    }
                    return false;
            }
            return false;
        });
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
            VortexGramAudioPlayer.mainHandler.postDelayed(this::syncProfileButtonTint, 160L);
        }
    }

    private void syncProfileButtonTint() {
        View inProf = VortexGramAudioPlayer.getAlertInProfileBtn(alertRef.get());
        boolean alreadyIn = inProf != null && inProf.getVisibility() == View.VISIBLE && inProf.getAlpha() > 0.5f;
        int tint = alreadyIn ? currentAccentColor : 0xD8FFFFFF;
        profileBtn.setImageDrawable(VortexGramAudioPlayer.createProfileMusicIcon(ctx, tint));
    }

    private void styleSpeedButton(boolean active) {
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(14));
        if (active) {
            bg.setColor(VortexGramAudioPlayer.withAlpha(currentAccentColor, 50));
            bg.setStroke(Math.max(1, dp(1)), VortexGramAudioPlayer.withAlpha(currentAccentColor, 160));
            speedBtn.setTextColor(0xFFFFFFFF);
        } else {
            bg.setColor(Color.TRANSPARENT);
            bg.setStroke(Math.max(1, dp(1)), 0x38FFFFFF);
            speedBtn.setTextColor(0xCCFFFFFF);
        }
        speedBtn.setBackground(bg);
    }

    private void setLyricsMode(boolean enable) {
        if (lyricsMode == enable) return;
        lyricsMode = enable;
        VortexGramLogManager.i(ctx, "[VortexPlayer] mode_switch=" + (enable ? "lyrics" : "cover"));
        coverStage.setVisibility(enable ? View.GONE : View.VISIBLE);
        lyricsStage.setVisibility(enable ? View.VISIBLE : View.GONE);
        updateSegmentedTabs();
        if (enable) {
            ensureInlineLyricsLoaded();
        }
    }

    private void updateSegmentedTabs() {
        styleSegmentTab(tabCoverTv, !lyricsMode);
        styleSegmentTab(tabLyricsTv, lyricsMode);

        lyricsDockIcon.setImageDrawable(createLyricsQuoteIcon(lyricsMode ? 0xFFFFFFFF : 0xB8FFFFFF));
        lyricsDockText.setTextColor(lyricsMode ? 0xFFFFFFFF : 0xB8FFFFFF);
        lyricsDockText.setTypeface(lyricsMode ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        lyricsDockDot.setVisibility(lyricsMode ? View.VISIBLE : View.INVISIBLE);
    }

    private void styleSegmentTab(TextView tv, boolean active) {
        if (active) {
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(0x2EFFFFFF);
            bg.setCornerRadius(dp(14));
            tv.setBackground(bg);
            tv.setTextColor(0xFFFFFFFF);
            tv.setTypeface(Typeface.DEFAULT_BOLD);
        } else {
            tv.setBackground(null);
            tv.setTextColor(0x99FFFFFF);
            tv.setTypeface(Typeface.DEFAULT);
        }
    }

    private void updateSleepDockButton() {
        boolean active = VortexGramAudioPlayer.isSleepTimerActive();
        if (active) {
            int bgCol = VortexGramAudioPlayer.withAlpha(currentAccentColor, 56);
            sleepDockBtn.setBackground(VortexGramAudioPlayer.createRippleDrawable(ctx, bgCol, 0x40FFFFFF, 16));
            sleepDockIcon.setImageDrawable(VortexGramAudioPlayer.createSleepTimerIcon(ctx, 0xFFFFFFFF, 2.1f));
            sleepDockText.setTextColor(0xFFFFFFFF);
            sleepDockText.setTypeface(Typeface.DEFAULT_BOLD);
            sleepDockText.setText(VortexGramAudioPlayer.formatSleepBadgeText(ctx));
        } else {
            sleepDockBtn.setBackground(VortexGramAudioPlayer.createRippleDrawable(ctx, Color.TRANSPARENT, 0x26FFFFFF, 16));
            sleepDockIcon.setImageDrawable(VortexGramAudioPlayer.createSleepTimerIcon(ctx, 0xB8FFFFFF, 2.0f));
            sleepDockText.setTextColor(0xB8FFFFFF);
            sleepDockText.setTypeface(Typeface.DEFAULT);
            sleepDockText.setText(VortexGramLocales.t(ctx, "audio_sleep_timer_menu"));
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
            syncProfileButtonTint();

            if (lyricsMode) {
                ensureInlineLyricsLoaded();
            }
        }

        // Cover art + rich 3-stop ambient gradient extraction
        Bitmap coverBmp = VortexGramAudioPlayer.getAlertCoverBitmap(alertRef.get());
        int coverHash = coverBmp != null ? System.identityHashCode(coverBmp) : -1;
        if (coverHash != lastCoverHash || trackChanged) {
            lastCoverHash = coverHash;
            lastCoverBmp = coverBmp;
            if (coverBmp != null && !coverBmp.isRecycled()) {
                coverImage.setImageBitmap(coverBmp);
                if (coverImage.getVisibility() != View.VISIBLE) {
                    coverImage.setAlpha(0f);
                    coverImage.setVisibility(View.VISIBLE);
                    coverImage.animate().alpha(1f).setDuration(220L).start();
                }
                coverPlaceholder.setVisibility(View.GONE);

                int[] palette = extractAmbientPalette(coverBmp);
                currentAccentColor = palette[3];
                animateAmbientGradient(palette[0], palette[1], palette[2]);
                updateSleepDockButton();
                syncProfileButtonTint();

                if (trackChanged) {
                    VortexGramLogManager.i(ctx, "[VortexPlayer] track_changed title='" + meta.cleanTitle
                        + "' artist='" + meta.cleanArtist + "' dur=" + meta.durationSec + "s cover="
                        + coverBmp.getWidth() + "x" + coverBmp.getHeight()
                        + " ambient=#" + Integer.toHexString(palette[0])
                        + " accent=#" + Integer.toHexString(palette[3]));
                } else {
                    VortexGramLogManager.i(ctx, "[VortexPlayer] cover_loaded "
                        + coverBmp.getWidth() + "x" + coverBmp.getHeight()
                        + " ambient=#" + Integer.toHexString(palette[0])
                        + " accent=#" + Integer.toHexString(palette[3]));
                }
            } else {
                coverImage.setVisibility(View.GONE);
                coverPlaceholder.setVisibility(View.VISIBLE);
                currentAccentColor = DEFAULT_ACCENT_COLOR;
                animateAmbientGradient(DEFAULT_TOP_COLOR, DEFAULT_MID_COLOR, DEFAULT_BOT_COLOR);
                if (trackChanged) {
                    VortexGramLogManager.i(ctx, "[VortexPlayer] track_changed title='" + meta.cleanTitle
                        + "' artist='" + meta.cleanArtist + "' dur=" + meta.durationSec + "s cover=none");
                }
            }
        }

        // Play/Pause state + Apple Music breathing cover scale
        boolean paused = VortexGramAudioPlayer.isMediaPaused(mc);
        if (paused != lastPausedState || !coverScaleInitialized) {
            lastPausedState = paused;
            coverScaleInitialized = true;
            playPauseIcon.setImageDrawable(paused ? createPlayIcon(0xFF0E1117) : createPauseIcon(0xFF0E1117));
            float targetScale = paused ? 0.90f : 1.0f;
            coverCard.animate()
                .scaleX(targetScale)
                .scaleY(targetScale)
                .setDuration(280L)
                .setInterpolator(new OvershootInterpolator(0.35f))
                .start();
        }

        // Position & Custom SeekBar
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
        String spdLabel = formatSpeedShort(spd);
        if (!spdLabel.equals(speedBtn.getText().toString())) {
            speedBtn.setText(spdLabel);
            boolean nonDefault = Math.abs(spd - 1.0f) > 0.04f;
            styleSpeedButton(nonDefault);
        }

        // Live sleep timer countdown
        if (VortexGramAudioPlayer.isSleepTimerActive()) {
            sleepDockText.setText(VortexGramAudioPlayer.formatSleepBadgeText(ctx));
        }

        // Inline synced lyrics highlight (Apple Music large bold active line)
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
    // Inline Lyrics Loader & Renderer (reuses VortexGramAudioPlayer engine)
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

                lyrLinesContainer.addView(box);
                activeLineBoxes.add(box);
                activeOrigViews.add(origTv);
                activeTransViews.add(trTv);
            }
            currentCopyText = copySb.toString();
            lyrCopyBtn.setVisibility(View.VISIBLE);
            lyrTranslateBtn.setVisibility(View.VISIBLE);
            lyrOffsetRow.setVisibility(View.VISIBLE);

            Runnable refreshOffLabel = () -> {
                lyrOffsetValTv.setText(VortexGramAudioPlayer.formatOffsetLabel(res.syncOffsetMs));
                lyrOffsetValTv.setTextColor(res.syncOffsetMs == 0L ? 0xCCFFFFFF : currentAccentColor);
            };
            refreshOffLabel.run();

            lyrMinusBtn.setOnClickListener(v -> {
                res.syncOffsetMs = Math.max(-15000L, res.syncOffsetMs - 500L);
                refreshOffLabel.run();
                manualLyricsScrollUntil = 0L;
                VortexGramAudioPlayer.netExecutor.execute(() ->
                    VortexGramAudioPlayer.saveLyricsCache(ctx, loadedInitialArtist, loadedInitialTitle, res));
            });
            lyrPlusBtn.setOnClickListener(v -> {
                res.syncOffsetMs = Math.min(15000L, res.syncOffsetMs + 500L);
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
    // Unified Dark Glass BottomSheets (Menu, Speed, Queue)
    // -------------------------------------------------------------------------

    private void showVortexMenuSheet() {
        VortexGramAudioPlayer.SheetPalette pal = currentDarkPalette();
        LinearLayout root = VortexGramAudioPlayer.createSheetRoot(ctx, pal, 18, 18);

        // Mini track header inside menu (Spotify style)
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

        // 1. Add to profile
        root.addView(buildDarkMenuRow(
            pal,
            VortexGramAudioPlayer.createProfileMusicIcon(ctx, pal.text),
            VortexGramLocales.t(ctx, "audio_player_add_profile"),
            "",
            () -> {
                dlg.dismiss();
                triggerProfileToggle();
            }
        ));

        // 2. Playback speed
        root.addView(buildDarkMenuRow(
            pal,
            createSpeedGaugeIcon(pal.text),
            VortexGramLocales.t(ctx, "audio_player_speed"),
            formatSpeedShort(VortexGramAudioPlayer.getPlaybackSpeed()),
            () -> {
                dlg.dismiss();
                showSpeedPickerSheet();
            }
        ));

        // 3. Sleep timer
        String timerSub = VortexGramAudioPlayer.isSleepTimerActive()
            ? VortexGramAudioPlayer.formatSleepBadgeText(ctx) : "";
        root.addView(buildDarkMenuRow(
            pal,
            VortexGramAudioPlayer.createSleepTimerIcon(ctx, pal.text, 2.0f),
            VortexGramLocales.t(ctx, "audio_sleep_timer_menu"),
            timerSub,
            () -> {
                dlg.dismiss();
                VortexGramAudioPlayer.showSleepTimerDialog(ctx, currentDarkPalette());
            }
        ));

        // 4. Queue
        int qCount = VortexGramAudioPlayer.getPlaylist().size();
        root.addView(buildDarkMenuRow(
            pal,
            createQueuePlayIcon(pal.text),
            VortexGramLocales.t(ctx, "audio_player_queue"),
            qCount > 0 ? String.valueOf(qCount) : "",
            () -> {
                dlg.dismiss();
                showQueueSheet();
            }
        ));

        // 5. Native Telegram actions (Save, Forward, Share, Show in chat, Chromecast)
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

        dlg.show();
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
        row.setPadding(dp(12), dp(13), dp(12), dp(13));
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

        if (trailing != null && !trailing.isEmpty()) {
            TextView tr = new TextView(ctx);
            tr.setText(trailing);
            tr.setTextColor(pal.accent);
            tr.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
            tr.setTypeface(Typeface.DEFAULT_BOLD);
            row.addView(tr);
        }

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

                TextView numTv = new TextView(ctx);
                numTv.setText(isCurrent ? ">" : String.valueOf(i + 1));
                numTv.setTextColor(isCurrent ? pal.accent : pal.sub);
                numTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
                numTv.setTypeface(isCurrent ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
                numTv.setGravity(Gravity.CENTER);
                LinearLayout.LayoutParams nLp = new LinearLayout.LayoutParams(dp(26), ViewGroup.LayoutParams.WRAP_CONTENT);
                nLp.rightMargin = dp(10);
                row.addView(numTv, nLp);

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
        }

        TextView closeBtn = VortexGramAudioPlayer.buildSheetButton(ctx,
            VortexGramLocales.t(ctx, "btn_close"), pal.surface, pal.sub, pal.ripple, 14);
        closeBtn.setOnClickListener(v -> dlg.dismiss());
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46));
        cLp.topMargin = dp(10);
        root.addView(closeBtn, cLp);

        dlg.show();
    }

    // -------------------------------------------------------------------------
    // Dynamic 3-Stop Ambient Gradient & Vibrant Accent Extraction
    // -------------------------------------------------------------------------

    private void applyAmbientGradient(int topColor, int midColor, int botColor) {
        GradientDrawable grad = new GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            new int[] { topColor, midColor, botColor }
        );
        setBackground(grad);
    }

    private void animateAmbientGradient(int targetTop, int targetMid, int targetBot) {
        if (targetTop == currentTopColor && targetMid == currentMidColor && targetBot == currentBotColor) return;
        if (bgAnimator != null) {
            bgAnimator.cancel();
        }
        final int startTop = currentTopColor;
        final int startMid = currentMidColor;
        final int startBot = currentBotColor;
        final ArgbEvaluator eval = new ArgbEvaluator();
        bgAnimator = ValueAnimator.ofFloat(0f, 1f);
        bgAnimator.setDuration(480L);
        bgAnimator.addUpdateListener(anim -> {
            float f = (float) anim.getAnimatedValue();
            currentTopColor = (int) eval.evaluate(f, startTop, targetTop);
            currentMidColor = (int) eval.evaluate(f, startMid, targetMid);
            currentBotColor = (int) eval.evaluate(f, startBot, targetBot);
            applyAmbientGradient(currentTopColor, currentMidColor, currentBotColor);
        });
        bgAnimator.start();
    }

    /**
     * Returns [topColor, midColor, botColor, vibrantAccentColor] extracted from cover art.
     */
    private static int[] extractAmbientPalette(Bitmap bmp) {
        try {
            int w = bmp.getWidth();
            int h = bmp.getHeight();
            if (w <= 0 || h <= 0) {
                return new int[] { DEFAULT_TOP_COLOR, DEFAULT_MID_COLOR, DEFAULT_BOT_COLOR, DEFAULT_ACCENT_COLOR };
            }
            int stepX = Math.max(1, w / 16);
            int stepY = Math.max(1, h / 16);
            long rSum = 0, gSum = 0, bSum = 0, count = 0;
            long vrSum = 0, vgSum = 0, vbSum = 0, vCount = 0;
            float[] hsv = new float[3];

            for (int y = stepY; y < h - stepY; y += stepY) {
                for (int x = stepX; x < w - stepX; x += stepX) {
                    int px = bmp.getPixel(x, y);
                    if (Color.alpha(px) < 128) continue;
                    int r = Color.red(px);
                    int g = Color.green(px);
                    int b = Color.blue(px);
                    rSum += r; gSum += g; bSum += b; count++;
                    Color.RGBToHSV(r, g, b, hsv);
                    if (hsv[1] > 0.20f && hsv[2] > 0.16f && hsv[2] < 0.94f) {
                        int weight = hsv[1] > 0.45f ? 3 : 1;
                        vrSum += (long) r * weight;
                        vgSum += (long) g * weight;
                        vbSum += (long) b * weight;
                        vCount += weight;
                    }
                }
            }
            if (count == 0) {
                return new int[] { DEFAULT_TOP_COLOR, DEFAULT_MID_COLOR, DEFAULT_BOT_COLOR, DEFAULT_ACCENT_COLOR };
            }
            int baseR = (int) (vCount > 4 ? (vrSum / vCount) : (rSum / count));
            int baseG = (int) (vCount > 4 ? (vgSum / vCount) : (gSum / count));
            int baseB = (int) (vCount > 4 ? (vbSum / vCount) : (bSum / count));

            Color.RGBToHSV(baseR, baseG, baseB, hsv);
            float hHue = hsv[0];
            float sBase = hsv[1];

            // Rich top color (Spotify / YouTube Music style)
            float topS = sBase > 0.08f ? Math.min(0.68f, Math.max(0.30f, sBase * 1.15f)) : 0.14f;
            float topV = 0.44f;
            int topColor = Color.HSVToColor(new float[] { hHue, topS, topV });

            // Deep mid color
            float midS = Math.min(0.55f, topS * 0.90f);
            float midV = 0.21f;
            int midColor = Color.HSVToColor(new float[] { hHue, midS, midV });

            // Velvet dark bottom with subtle tint of cover hue
            int botColor = blendColors(DEFAULT_BOT_COLOR, topColor, 0.16f);

            // Vibrant accent for sheets & active badges
            float accS = sBase > 0.10f ? Math.min(0.75f, Math.max(0.45f, sBase * 1.25f)) : 0.55f;
            int accentColor = sBase > 0.10f
                ? Color.HSVToColor(new float[] { hHue, accS, 0.90f })
                : DEFAULT_ACCENT_COLOR;

            return new int[] { topColor, midColor, botColor, accentColor };
        } catch (Throwable ignored) {
            return new int[] { DEFAULT_TOP_COLOR, DEFAULT_MID_COLOR, DEFAULT_BOT_COLOR, DEFAULT_ACCENT_COLOR };
        }
    }

    private static int blendColors(int c1, int c2, float ratio) {
        float inv = 1f - ratio;
        int r = (int) (Color.red(c1) * inv + Color.red(c2) * ratio);
        int g = (int) (Color.green(c1) * inv + Color.green(c2) * ratio);
        int b = (int) (Color.blue(c1) * inv + Color.blue(c2) * ratio);
        return Color.rgb(r, g, b);
    }

    // -------------------------------------------------------------------------
    // Custom Canvas SeekBar (Spotify / YouTube Music thin track + round thumb)
    // -------------------------------------------------------------------------

    private static final class VortexSeekBar extends View {

        interface OnSeekListener {
            void onSeekStart(float fraction);
            void onSeekChange(float fraction);
            void onSeekEnd(float fraction);
        }

        private final Paint trackBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint trackFgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint thumbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private final float density;

        private float progress = 0f;
        private boolean dragging = false;
        private float thumbExpand = 0f;
        private ValueAnimator thumbAnim;
        private OnSeekListener listener;

        VortexSeekBar(Context ctx) {
            super(ctx);
            this.density = ctx.getResources().getDisplayMetrics().density;
            trackBgPaint.setColor(0x38FFFFFF);
            trackBgPaint.setStyle(Paint.Style.FILL);
            trackFgPaint.setColor(0xFFFFFFFF);
            trackFgPaint.setStyle(Paint.Style.FILL);
            thumbPaint.setColor(0xFFFFFFFF);
            thumbPaint.setStyle(Paint.Style.FILL);
        }

        void setOnSeekListener(OnSeekListener l) {
            this.listener = l;
        }

        void setProgress(float fraction) {
            float clamped = Math.max(0f, Math.min(1f, fraction));
            if (Math.abs(clamped - progress) > 0.0005f) {
                progress = clamped;
                invalidate();
            }
        }

        private void animateThumb(boolean expanded) {
            if (thumbAnim != null) thumbAnim.cancel();
            thumbAnim = ValueAnimator.ofFloat(thumbExpand, expanded ? 1f : 0f);
            thumbAnim.setDuration(140L);
            thumbAnim.addUpdateListener(a -> {
                thumbExpand = (float) a.getAnimatedValue();
                invalidate();
            });
            thumbAnim.start();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth();
            float h = getHeight();
            if (w <= 0 || h <= 0) return;

            float pad = 8.5f * density;
            float left = pad;
            float right = w - pad;
            if (right <= left) return;

            float cy = h * 0.5f;
            float trackH = (3.4f + 1.6f * thumbExpand) * density;
            float halfH = trackH * 0.5f;
            float corner = halfH;

            // Unplayed track
            rect.set(left, cy - halfH, right, cy + halfH);
            canvas.drawRoundRect(rect, corner, corner, trackBgPaint);

            // Played track
            float thumbX = left + (right - left) * progress;
            rect.set(left, cy - halfH, Math.max(left + trackH, thumbX), cy + halfH);
            canvas.drawRoundRect(rect, corner, corner, trackFgPaint);

            // Round white thumb
            float thumbR = (5.8f + 2.6f * thumbExpand) * density;
            canvas.drawCircle(thumbX, cy, thumbR, thumbPaint);
        }

        @Override
        public boolean onTouchEvent(MotionEvent ev) {
            float w = getWidth();
            float pad = 8.5f * density;
            float usable = Math.max(1f, w - pad * 2f);
            float frac = Math.max(0f, Math.min(1f, (ev.getX() - pad) / usable));

            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    dragging = true;
                    if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                    progress = frac;
                    animateThumb(true);
                    if (listener != null) listener.onSeekStart(progress);
                    if (listener != null) listener.onSeekChange(progress);
                    invalidate();
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (dragging) {
                        progress = frac;
                        if (listener != null) listener.onSeekChange(progress);
                        invalidate();
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (dragging) {
                        dragging = false;
                        progress = frac;
                        animateThumb(false);
                        if (listener != null) listener.onSeekEnd(progress);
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

    private TextView buildSegmentTab(String label) {
        TextView tv = new TextView(ctx);
        tv.setText(label);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(15), 0, dp(15), 0);
        tv.setSingleLine(true);
        return tv;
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

    private LinearLayout buildCleanDockSlot() {
        LinearLayout ll = new LinearLayout(ctx);
        ll.setOrientation(LinearLayout.HORIZONTAL);
        ll.setGravity(Gravity.CENTER);
        ll.setPadding(dp(6), 0, dp(6), 0);
        ll.setBackground(VortexGramAudioPlayer.createRippleDrawable(ctx, Color.TRANSPARENT, 0x26FFFFFF, 16));
        ll.setClickable(true);
        return ll;
    }

    private TextView buildDockLabel(String text) {
        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextColor(0xB8FFFFFF);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        tv.setSingleLine(true);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        return tv;
    }

    private LinearLayout.LayoutParams buildDockLabelLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(6);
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
    // Crisp Custom Vector Icons (No external drawables needed)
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

    private Drawable createRepeatIcon(final int color) {
        return new VectorIconDrawable() {
            @Override
            public void draw(Canvas canvas) {
                Paint p = strokePaint(color, 1.9f);
                float w = getBounds().width(), h = getBounds().height();
                Path top = new Path();
                top.moveTo(w * 0.18f, h * 0.44f);
                top.lineTo(w * 0.18f, h * 0.32f);
                top.quadTo(w * 0.18f, h * 0.24f, w * 0.28f, h * 0.24f);
                top.lineTo(w * 0.76f, h * 0.24f);
                canvas.drawPath(top, p);
                canvas.drawLine(w * 0.66f, h * 0.14f, w * 0.78f, h * 0.24f, p);
                canvas.drawLine(w * 0.66f, h * 0.34f, w * 0.78f, h * 0.24f, p);

                Path bot = new Path();
                bot.moveTo(w * 0.82f, h * 0.56f);
                bot.lineTo(w * 0.82f, h * 0.68f);
                bot.quadTo(w * 0.82f, h * 0.76f, w * 0.72f, h * 0.76f);
                bot.lineTo(w * 0.24f, h * 0.76f);
                canvas.drawPath(bot, p);
                canvas.drawLine(w * 0.34f, h * 0.66f, w * 0.22f, h * 0.76f, p);
                canvas.drawLine(w * 0.34f, h * 0.86f, w * 0.22f, h * 0.76f, p);
            }
        };
    }

    /** Unique quote/speech-bubble lyrics icon (distinct from Queue icon). */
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

    /** Unique playlist-with-play-triangle icon for Queue. */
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
