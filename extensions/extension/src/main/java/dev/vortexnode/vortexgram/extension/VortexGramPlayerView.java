package dev.vortexnode.vortexgram.extension;

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.res.ColorStateList;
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
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.SeekBar;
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
 *  - Dynamic ambient gradient extracted from album artwork with smooth cross-fade
 *  - Segmented Cover | Inline Synced Lyrics stage (LRCLIB + bilingual Google NMT + tap-to-seek + offset)
 *  - Marquee title, artist, compact high-visibility Add-to-Profile icon button
 *  - Smooth SeekBar, native transport controls, Playback Speed picker (0.5x..2.0x),
 *    live Sleep Timer button (long-press cancel), and Queue / Playlist BottomSheet
 *  - Swipe-down to dismiss & comprehensive VortexGramLogManager telemetry.
 */
public final class VortexGramPlayerView extends FrameLayout {

    private static final String TAG_VORTEX_PLAYER = "vg_vortex_player_root";
    private static final int DEFAULT_TOP_COLOR = 0xFF1E2A3A;
    private static final int DEFAULT_MID_COLOR = 0xFF121822;
    private static final int BOTTOM_DARK_COLOR = 0xFF0B0E14;

    private final Context ctx;
    private final WeakReference<Object> alertRef;
    private final WeakReference<Dialog> dialogRef;

    // Root & dynamic gradient
    private final LinearLayout contentCol;
    private int currentTopColor = DEFAULT_TOP_COLOR;
    private int currentMidColor = DEFAULT_MID_COLOR;
    private ValueAnimator bgAnimator;

    // Top bar
    private final TextView tabCoverTv;
    private final TextView tabLyricsTv;

    // Center stage
    private final FrameLayout coverStage;
    private final FrameLayout coverCard;
    private final ImageView coverImage;
    private final ImageView coverPlaceholder;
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

    // Track info & seek
    private final TextView titleTv;
    private final TextView artistTv;
    private final SeekBar seekBar;
    private final TextView curTimeTv;
    private final TextView durTimeTv;

    // Transport & bottom bar
    private final ImageView playPauseIcon;
    private final TextView speedBtn;
    private final LinearLayout sleepDockBtn;
    private final ImageView sleepDockIcon;
    private final TextView sleepDockText;
    private final LinearLayout lyricsDockBtn;
    private final ImageView lyricsDockIcon;
    private final TextView lyricsDockText;

    // Live state
    private boolean lyricsMode = false;
    private boolean isDraggingSeek = false;
    private boolean lastPausedState = false;
    private boolean coverScaleInitialized = false;
    private String lastTrackKey = "";
    private int lastTrackDurSec = 0;
    private int lastCoverHash = 0;
    private long manualLyricsScrollUntil = 0L;
    private float dragStartY = 0f;
    private boolean isSwipeDragging = false;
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
                FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                );
                rootGroup.addView(playerView, lp);
                if (Build.VERSION.SDK_INT >= 20) {
                    playerView.requestApplyInsets();
                }

                // Subtle Spotify-style entrance transition
                float enterShift = playerView.dp(28);
                playerView.setAlpha(0f);
                playerView.setTranslationY(enterShift);
                playerView.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setDuration(220L)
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

                // Verification log after first layout pass to confirm on-screen rendering
                VortexGramAudioPlayer.mainHandler.postDelayed(() -> {
                    try {
                        boolean coverNow = VortexGramAudioPlayer.getAlertCoverBitmap(alertObj) != null;
                        VortexGramLogManager.i(ctx, "[VortexPlayer] layout_check size="
                            + playerView.getWidth() + "x" + playerView.getHeight()
                            + " vis=" + playerView.getVisibility()
                            + " attached=" + playerView.isAttachedToWindow()
                            + " parentChildren=" + rootGroup.getChildCount()
                            + " cover=" + coverNow);
                    } catch (Throwable ignored) {}
                }, 350L);
            } catch (Throwable t) {
                VortexGramLogManager.e(ctx, "[VortexPlayer] attach failed", t);
            }
        };

        // Wait until BottomSheet.onCreate() -> setContentView(container) finishes!
        // In AudioPlayerAlert.<init>(), android.R.id.content already exists on PhoneWindow,
        // so adding synchronously gets wiped by setContentView(container) during dialog.show().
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

        // Safety fallback poll in case anchor was unavailable or already attached before listener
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

    private VortexGramPlayerView(Context ctx, Object alertObj, Dialog dialog) {
        super(ctx);
        this.ctx = ctx;
        this.alertRef = new WeakReference<>(alertObj);
        this.dialogRef = new WeakReference<>(dialog);

        setClickable(true);
        setFocusable(true);
        applyAmbientGradient(currentTopColor, currentMidColor);

        contentCol = new LinearLayout(ctx);
        contentCol.setOrientation(LinearLayout.VERTICAL);
        int initTopInset = getResourceBarHeight("status_bar_height");
        int initBotInset = getResourceBarHeight("navigation_bar_height");
        contentCol.setPadding(dp(20), dp(10) + initTopInset, dp(20), dp(16) + initBotInset);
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
                contentCol.setPadding(dp(20), dp(10) + topInset, dp(20), dp(16) + bottomInset);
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
            ViewGroup.LayoutParams.MATCH_PARENT, dp(48));
        contentCol.addView(header, hdrLp);

        ImageView dismissBtn = buildGlassIconBtn(createChevronDownIcon(0xEEFFFFFF), 0x00000000, 14);
        dismissBtn.setOnClickListener(v -> dismissPlayer("header_btn"));
        header.addView(dismissBtn, new LinearLayout.LayoutParams(dp(42), dp(42)));

        // Center segmented switcher
        FrameLayout centerWrap = new FrameLayout(ctx);
        header.addView(centerWrap, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout segWrap = new LinearLayout(ctx);
        segWrap.setOrientation(LinearLayout.HORIZONTAL);
        segWrap.setGravity(Gravity.CENTER_VERTICAL);
        segWrap.setPadding(dp(3), dp(3), dp(3), dp(3));
        GradientDrawable segBg = new GradientDrawable();
        segBg.setColor(0x22FFFFFF);
        segBg.setCornerRadius(dp(12));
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

        ImageView menuBtn = buildGlassIconBtn(createMoreDotsIcon(0xEEFFFFFF), 0x00000000, 14);
        menuBtn.setOnClickListener(v -> {
            VortexGramLogManager.i(ctx, "[VortexPlayer] transport=menu");
            triggerNativeButton(4);
        });
        header.addView(menuBtn, new LinearLayout.LayoutParams(dp(42), dp(42)));

        // Swipe-down gesture on header
        attachSwipeDismiss(header);

        // ---------------------------------------------------------------------
        // 2. Center Stage (weight=1f): Cover Stage <-> Inline Lyrics Stage
        // ---------------------------------------------------------------------
        FrameLayout stageHost = new FrameLayout(ctx);
        LinearLayout.LayoutParams stageLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        stageLp.topMargin = dp(8);
        stageLp.bottomMargin = dp(10);
        contentCol.addView(stageHost, stageLp);

        // 2a. Cover Stage
        coverStage = new FrameLayout(ctx);
        attachSwipeDismiss(coverStage);
        stageHost.addView(coverStage, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        int screenW = ctx.getResources().getDisplayMetrics().widthPixels;
        int screenH = ctx.getResources().getDisplayMetrics().heightPixels;
        int coverSide = Math.min(screenW - dp(56), (int) (screenH * 0.39f));
        coverSide = Math.max(dp(200), Math.min(coverSide, dp(340)));

        coverCard = new FrameLayout(ctx);
        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setColor(0x28FFFFFF);
        cardBg.setCornerRadius(dp(22));
        coverCard.setBackground(cardBg);
        if (Build.VERSION.SDK_INT >= 21) {
            coverCard.setElevation(dp(14));
            coverCard.setOutlineProvider(new ViewOutlineProvider() {
                @Override
                public void getOutline(View view, Outline outline) {
                    outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dp(22));
                }
            });
            coverCard.setClipToOutline(true);
        }
        coverStage.addView(coverCard, new FrameLayout.LayoutParams(coverSide, coverSide, Gravity.CENTER));

        coverPlaceholder = new ImageView(ctx);
        coverPlaceholder.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        coverPlaceholder.setImageDrawable(createMusicNotePlaceholderIcon(0x66FFFFFF));
        coverCard.addView(coverPlaceholder, new FrameLayout.LayoutParams(dp(96), dp(96), Gravity.CENTER));

        coverImage = new ImageView(ctx);
        coverImage.setScaleType(ImageView.ScaleType.CENTER_CROP);
        coverImage.setVisibility(View.GONE);
        coverCard.addView(coverImage, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // 2b. Inline Synced Lyrics Stage
        lyricsStage = new LinearLayout(ctx);
        lyricsStage.setOrientation(LinearLayout.VERTICAL);
        lyricsStage.setVisibility(View.GONE);
        GradientDrawable lyrPanelBg = new GradientDrawable();
        lyrPanelBg.setColor(0x26000000);
        lyrPanelBg.setCornerRadius(dp(20));
        lyricsStage.setBackground(lyrPanelBg);
        lyricsStage.setPadding(dp(14), dp(10), dp(14), dp(10));
        stageHost.addView(lyricsStage, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Inline lyrics toolbar: [Globe] [Search] [Copy]  ...  [-0.5s | 0.0s | +0.5s]
        LinearLayout lyrToolbar = new LinearLayout(ctx);
        lyrToolbar.setOrientation(LinearLayout.HORIZONTAL);
        lyrToolbar.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams ltLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(36));
        ltLp.bottomMargin = dp(6);
        lyricsStage.addView(lyrToolbar, ltLp);

        lyrTranslateBtn = VortexGramAudioPlayer.buildHeaderIconButton(ctx,
            VortexGramAudioPlayer.createTranslateIcon(ctx, 0xEEFFFFFF),
            0x24FFFFFF, 0x33FFFFFF, VortexGramLocales.t(ctx, "audio_lyrics_translate_btn"));
        lyrTranslateBtn.setVisibility(View.GONE);
        lyrToolbar.addView(lyrTranslateBtn, new LinearLayout.LayoutParams(dp(34), dp(34)));

        lyrSearchBtn = VortexGramAudioPlayer.buildHeaderIconButton(ctx,
            VortexGramAudioPlayer.createSearchIcon(ctx, 0xEEFFFFFF),
            0x24FFFFFF, 0x33FFFFFF, VortexGramLocales.t(ctx, "audio_lyrics_search_btn"));
        LinearLayout.LayoutParams lsLp = new LinearLayout.LayoutParams(dp(34), dp(34));
        lsLp.leftMargin = dp(6);
        lyrToolbar.addView(lyrSearchBtn, lsLp);

        lyrCopyBtn = VortexGramAudioPlayer.buildHeaderIconButton(ctx,
            VortexGramAudioPlayer.createCopyIcon(ctx, 0xEEFFFFFF),
            0x24FFFFFF, 0x33FFFFFF, VortexGramLocales.t(ctx, "audio_lyrics_copy_btn"));
        LinearLayout.LayoutParams lcLp = new LinearLayout.LayoutParams(dp(34), dp(34));
        lcLp.leftMargin = dp(6);
        lyrCopyBtn.setVisibility(View.GONE);
        lyrCopyBtn.setOnClickListener(v -> {
            if (!currentCopyText.isEmpty()) {
                ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null) {
                    cm.setPrimaryClip(ClipData.newPlainText("lyrics", currentCopyText));
                    Toast.makeText(ctx, VortexGramLocales.t(ctx, "audio_lyrics_copied"), Toast.LENGTH_SHORT).show();
                }
            }
        });
        lyrToolbar.addView(lyrCopyBtn, lcLp);

        View spacer = new View(ctx);
        lyrToolbar.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));

        lyrOffsetRow = new LinearLayout(ctx);
        lyrOffsetRow.setOrientation(LinearLayout.HORIZONTAL);
        lyrOffsetRow.setGravity(Gravity.CENTER_VERTICAL);
        lyrOffsetRow.setVisibility(View.GONE);
        lyrToolbar.addView(lyrOffsetRow, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        lyrMinusBtn = VortexGramAudioPlayer.buildCompactAdjustButton(ctx, "-0.5s", 0x24FFFFFF, 0xEEFFFFFF, 0x33FFFFFF);
        lyrOffsetRow.addView(lyrMinusBtn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(30)));

        lyrOffsetValTv = new TextView(ctx);
        lyrOffsetValTv.setText("0.0s");
        lyrOffsetValTv.setTextColor(0xCCFFFFFF);
        lyrOffsetValTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        lyrOffsetValTv.setTypeface(Typeface.DEFAULT_BOLD);
        lyrOffsetValTv.setGravity(Gravity.CENTER);
        lyrOffsetValTv.setMinWidth(dp(40));
        lyrOffsetRow.addView(lyrOffsetValTv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(30)));

        lyrPlusBtn = VortexGramAudioPlayer.buildCompactAdjustButton(ctx, "+0.5s", 0x24FFFFFF, 0xEEFFFFFF, 0x33FFFFFF);
        lyrOffsetRow.addView(lyrPlusBtn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(30)));

        FrameLayout lyrBody = new FrameLayout(ctx);
        lyricsStage.addView(lyrBody, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        lyrLoadingPb = new ProgressBar(ctx);
        lyrLoadingPb.setVisibility(View.GONE);
        lyrBody.addView(lyrLoadingPb, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        lyrScrollView = new ScrollView(ctx) {
            @Override
            public boolean onTouchEvent(MotionEvent ev) {
                manualLyricsScrollUntil = SystemClock.elapsedRealtime() + 4000L;
                return super.onTouchEvent(ev);
            }
        };
        lyrScrollView.setVerticalScrollBarEnabled(false);
        lyrLinesContainer = new LinearLayout(ctx);
        lyrLinesContainer.setOrientation(LinearLayout.VERTICAL);
        lyrLinesContainer.setPadding(dp(2), dp(8), dp(2), dp(40));
        lyrScrollView.addView(lyrLinesContainer, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        lyrBody.addView(lyrScrollView, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        lyrSearchBtn.setOnClickListener(v -> VortexGramAudioPlayer.showManualLyricsSearchDialog(
            ctx, loadedInitialArtist, loadedInitialTitle,
            selected -> {
                VortexGramAudioPlayer.saveLyricsCache(ctx, loadedInitialArtist, loadedInitialTitle, selected);
                renderInlineLyrics(selected, null);
            }
        ));

        // ---------------------------------------------------------------------
        // 3. Track Info Row: Title + Artist | Compact Profile Icon Button
        // ---------------------------------------------------------------------
        LinearLayout infoRow = new LinearLayout(ctx);
        infoRow.setOrientation(LinearLayout.HORIZONTAL);
        infoRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams irLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        irLp.bottomMargin = dp(12);
        contentCol.addView(infoRow, irLp);

        LinearLayout infoCol = new LinearLayout(ctx);
        infoCol.setOrientation(LinearLayout.VERTICAL);
        infoRow.addView(infoCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        titleTv = new TextView(ctx);
        titleTv.setTextColor(0xFFFFFFFF);
        titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 21f);
        titleTv.setTypeface(Typeface.DEFAULT_BOLD);
        titleTv.setSingleLine(true);
        titleTv.setEllipsize(TextUtils.TruncateAt.MARQUEE);
        titleTv.setMarqueeRepeatLimit(-1);
        titleTv.setSelected(true);
        infoCol.addView(titleTv);

        artistTv = new TextView(ctx);
        artistTv.setTextColor(0xB8FFFFFF);
        artistTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        artistTv.setSingleLine(true);
        artistTv.setEllipsize(TextUtils.TruncateAt.END);
        artistTv.setPadding(0, dp(3), 0, 0);
        infoCol.addView(artistTv);

        FrameLayout profileBtn = new FrameLayout(ctx);
        profileBtn.setClickable(true);
        profileBtn.setFocusable(true);
        profileBtn.setBackground(VortexGramAudioPlayer.createRippleDrawable(ctx, 0x26FFFFFF, 0x40FFFFFF, 14));
        ImageView pIcon = new ImageView(ctx);
        pIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        pIcon.setImageDrawable(VortexGramAudioPlayer.createProfileMusicIcon(ctx, 0xFFFFFFFF));
        profileBtn.addView(pIcon, new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER));
        profileBtn.setOnClickListener(v -> {
            VortexGramLogManager.i(ctx, "[VortexPlayer] transport=profile");
            Object aObj = alertRef.get();
            View inBtn = VortexGramAudioPlayer.getAlertInProfileBtn(aObj);
            View addBtn = VortexGramAudioPlayer.getAlertAddProfileBtn(aObj);
            if (inBtn != null && inBtn.getVisibility() == View.VISIBLE && inBtn.getAlpha() > 0.5f) {
                inBtn.callOnClick();
            } else if (addBtn != null) {
                addBtn.callOnClick();
            }
        });
        LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(dp(42), dp(42));
        pLp.leftMargin = dp(12);
        infoRow.addView(profileBtn, pLp);

        // ---------------------------------------------------------------------
        // 4. SeekBar + Timestamps
        // ---------------------------------------------------------------------
        seekBar = new SeekBar(ctx);
        seekBar.setMax(1000);
        seekBar.setPadding(dp(8), dp(6), dp(8), dp(6));
        if (Build.VERSION.SDK_INT >= 21) {
            seekBar.setProgressTintList(ColorStateList.valueOf(0xFFFFFFFF));
            seekBar.setProgressBackgroundTintList(ColorStateList.valueOf(0x45FFFFFF));
            seekBar.setThumbTintList(ColorStateList.valueOf(0xFFFFFFFF));
        }
        seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                if (fromUser && lastTrackDurSec > 0) {
                    long previewMs = (long) ((progress / 1000.0) * lastTrackDurSec * 1000.0);
                    curTimeTv.setText(formatTrackTime(previewMs));
                }
            }
            @Override
            public void onStartTrackingTouch(SeekBar sb) {
                isDraggingSeek = true;
            }
            @Override
            public void onStopTrackingTouch(SeekBar sb) {
                isDraggingSeek = false;
                if (lastTrackDurSec > 0) {
                    long targetMs = (long) ((sb.getProgress() / 1000.0) * lastTrackDurSec * 1000.0);
                    VortexGramLogManager.i(ctx, "[VortexPlayer] seek posMs=" + targetMs);
                    VortexGramAudioPlayer.seekToTimestampMs(ctx, targetMs, lastTrackDurSec);
                }
            }
        });
        contentCol.addView(seekBar, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout timeRow = new LinearLayout(ctx);
        timeRow.setOrientation(LinearLayout.HORIZONTAL);
        timeRow.setPadding(dp(4), 0, dp(4), 0);
        LinearLayout.LayoutParams trLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        trLp.bottomMargin = dp(14);
        contentCol.addView(timeRow, trLp);

        curTimeTv = new TextView(ctx);
        curTimeTv.setText("0:00");
        curTimeTv.setTextColor(0xB5FFFFFF);
        curTimeTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        timeRow.addView(curTimeTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        durTimeTv = new TextView(ctx);
        durTimeTv.setText("0:00");
        durTimeTv.setTextColor(0xB5FFFFFF);
        durTimeTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        durTimeTv.setGravity(Gravity.END);
        timeRow.addView(durTimeTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        // ---------------------------------------------------------------------
        // 5. Main Transport Row: [Repeat] [Prev] [(Play/Pause)] [Next] [1.0x]
        // ---------------------------------------------------------------------
        LinearLayout transportRow = new LinearLayout(ctx);
        transportRow.setOrientation(LinearLayout.HORIZONTAL);
        transportRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams transLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(74));
        transLp.bottomMargin = dp(18);
        contentCol.addView(transportRow, transLp);

        ImageView repeatBtn = buildGlassIconBtn(createRepeatIcon(0xDDFFFFFF), 0x00000000, 14);
        repeatBtn.setOnClickListener(v -> {
            VortexGramLogManager.i(ctx, "[VortexPlayer] transport=repeat_shuffle");
            triggerNativeButton(0);
        });
        transportRow.addView(repeatBtn, new LinearLayout.LayoutParams(dp(46), dp(46)));

        transportRow.addView(new View(ctx), new LinearLayout.LayoutParams(0, 1, 1f));

        ImageView prevBtn = buildGlassIconBtn(createSkipIcon(0xFFFFFFFF, true), 0x00000000, 22);
        prevBtn.setOnClickListener(v -> {
            VortexGramLogManager.i(ctx, "[VortexPlayer] transport=prev");
            triggerNativeButton(1);
        });
        transportRow.addView(prevBtn, new LinearLayout.LayoutParams(dp(52), dp(52)));

        transportRow.addView(new View(ctx), new LinearLayout.LayoutParams(0, 1, 0.7f));

        FrameLayout playBtn = new FrameLayout(ctx);
        playBtn.setClickable(true);
        playBtn.setFocusable(true);
        playBtn.setBackground(VortexGramAudioPlayer.createRippleDrawable(ctx, 0xFFFFFFFF, 0x33000000, 34));
        if (Build.VERSION.SDK_INT >= 21) {
            playBtn.setElevation(dp(8));
        }
        playPauseIcon = new ImageView(ctx);
        playPauseIcon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        playPauseIcon.setImageDrawable(createPauseIcon(0xFF10141A));
        playBtn.addView(playPauseIcon, new FrameLayout.LayoutParams(dp(28), dp(28), Gravity.CENTER));
        playBtn.setOnClickListener(v -> {
            VortexGramLogManager.i(ctx, "[VortexPlayer] transport=play_pause");
            triggerNativeButton(2);
            VortexGramAudioPlayer.mainHandler.postDelayed(this::refreshLiveState, 80L);
        });
        transportRow.addView(playBtn, new LinearLayout.LayoutParams(dp(68), dp(68)));

        transportRow.addView(new View(ctx), new LinearLayout.LayoutParams(0, 1, 0.7f));

        ImageView nextBtn = buildGlassIconBtn(createSkipIcon(0xFFFFFFFF, false), 0x00000000, 22);
        nextBtn.setOnClickListener(v -> {
            VortexGramLogManager.i(ctx, "[VortexPlayer] transport=next");
            triggerNativeButton(3);
        });
        transportRow.addView(nextBtn, new LinearLayout.LayoutParams(dp(52), dp(52)));

        transportRow.addView(new View(ctx), new LinearLayout.LayoutParams(0, 1, 1f));

        speedBtn = new TextView(ctx);
        speedBtn.setText("1x");
        speedBtn.setTextColor(0xEEFFFFFF);
        speedBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        speedBtn.setTypeface(Typeface.DEFAULT_BOLD);
        speedBtn.setGravity(Gravity.CENTER);
        speedBtn.setSingleLine(true);
        speedBtn.setBackground(VortexGramAudioPlayer.createRippleDrawable(ctx, 0x22FFFFFF, 0x40FFFFFF, 12));
        speedBtn.setOnClickListener(v -> showSpeedPickerSheet());
        transportRow.addView(speedBtn, new LinearLayout.LayoutParams(dp(48), dp(36)));

        // ---------------------------------------------------------------------
        // 6. Bottom Utility Bar: [Sleep Timer] [Lyrics] [Queue]
        // ---------------------------------------------------------------------
        LinearLayout bottomDock = new LinearLayout(ctx);
        bottomDock.setOrientation(LinearLayout.HORIZONTAL);
        bottomDock.setGravity(Gravity.CENTER_VERTICAL);
        contentCol.addView(bottomDock, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(44)));

        // 6a. Sleep Timer
        sleepDockBtn = buildUtilityButton();
        sleepDockIcon = new ImageView(ctx);
        sleepDockIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        sleepDockBtn.addView(sleepDockIcon, new LinearLayout.LayoutParams(dp(17), dp(17)));
        sleepDockText = buildUtilityLabel(VortexGramLocales.t(ctx, "audio_sleep_timer_menu"));
        sleepDockBtn.addView(sleepDockText, buildUtilityLabelLp());
        sleepDockBtn.setOnClickListener(v -> VortexGramAudioPlayer.showSleepTimerDialog(ctx));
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
        lyricsDockBtn = buildUtilityButton();
        lyricsDockIcon = new ImageView(ctx);
        lyricsDockIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        lyricsDockIcon.setImageDrawable(VortexGramAudioPlayer.createLyricsIcon(ctx, 0xEEFFFFFF));
        lyricsDockBtn.addView(lyricsDockIcon, new LinearLayout.LayoutParams(dp(17), dp(17)));
        lyricsDockText = buildUtilityLabel(VortexGramLocales.t(ctx, "audio_lyrics_menu"));
        lyricsDockBtn.addView(lyricsDockText, buildUtilityLabelLp());
        lyricsDockBtn.setOnClickListener(v -> setLyricsMode(!lyricsMode));
        LinearLayout.LayoutParams ldLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        ldLp.leftMargin = dp(8);
        bottomDock.addView(lyricsDockBtn, ldLp);

        // 6c. Queue button
        LinearLayout queueDockBtn = buildUtilityButton();
        ImageView queueIcon = new ImageView(ctx);
        queueIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        queueIcon.setImageDrawable(createQueueIcon(0xEEFFFFFF));
        queueDockBtn.addView(queueIcon, new LinearLayout.LayoutParams(dp(17), dp(17)));
        TextView queueText = buildUtilityLabel(VortexGramLocales.t(ctx, "audio_player_queue"));
        queueDockBtn.addView(queueText, buildUtilityLabelLp());
        queueDockBtn.setOnClickListener(v -> showQueueSheet());
        LinearLayout.LayoutParams qdLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        qdLp.leftMargin = dp(8);
        bottomDock.addView(queueDockBtn, qdLp);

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

    private void attachSwipeDismiss(View target) {
        target.setOnTouchListener((v, ev) -> {
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    dragStartY = ev.getRawY();
                    isSwipeDragging = false;
                    return true;
                case MotionEvent.ACTION_MOVE:
                    float dy = ev.getRawY() - dragStartY;
                    if (dy > dp(12)) {
                        isSwipeDragging = true;
                        setTranslationY(dy);
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (isSwipeDragging) {
                        float totalDy = ev.getRawY() - dragStartY;
                        isSwipeDragging = false;
                        if (totalDy > dp(110)) {
                            dismissPlayer("swipe_down");
                        } else {
                            animate().translationY(0f).setDuration(200L).start();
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

        int lyrBg = lyricsMode ? 0x38FFFFFF : 0x1EFFFFFF;
        lyricsDockBtn.setBackground(VortexGramAudioPlayer.createRippleDrawable(ctx, lyrBg, 0x40FFFFFF, 14));
        lyricsDockText.setTextColor(lyricsMode ? 0xFFFFFFFF : 0xDDFFFFFF);
    }

    private void styleSegmentTab(TextView tv, boolean active) {
        if (active) {
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(0x36FFFFFF);
            bg.setCornerRadius(dp(9));
            tv.setBackground(bg);
            tv.setTextColor(0xFFFFFFFF);
        } else {
            tv.setBackground(null);
            tv.setTextColor(0xA8FFFFFF);
        }
    }

    private void updateSleepDockButton() {
        boolean active = VortexGramAudioPlayer.isSleepTimerActive();
        if (active) {
            VortexGramAudioPlayer.SheetPalette pal = VortexGramAudioPlayer.SheetPalette.from(ctx);
            int bgCol = pal.playerAccent;
            int fgCol = VortexGramAudioPlayer.isLightColor(bgCol) ? 0xFF111418 : 0xFFFFFFFF;
            sleepDockBtn.setBackground(VortexGramAudioPlayer.createRippleDrawable(ctx, bgCol, 0x40FFFFFF, 14));
            sleepDockIcon.setImageDrawable(VortexGramAudioPlayer.createSleepTimerIcon(ctx, fgCol, 2.2f));
            sleepDockText.setTextColor(fgCol);
            sleepDockText.setText(VortexGramAudioPlayer.formatSleepBadgeText(ctx));
        } else {
            sleepDockBtn.setBackground(VortexGramAudioPlayer.createRippleDrawable(ctx, 0x1EFFFFFF, 0x40FFFFFF, 14));
            sleepDockIcon.setImageDrawable(VortexGramAudioPlayer.createSleepTimerIcon(ctx, 0xEEFFFFFF, 2.2f));
            sleepDockText.setTextColor(0xDDFFFFFF);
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

            if (lyricsMode) {
                ensureInlineLyricsLoaded();
            }
        }

        // Cover art + ambient gradient extraction
        Bitmap coverBmp = VortexGramAudioPlayer.getAlertCoverBitmap(alertRef.get());
        int coverHash = coverBmp != null ? System.identityHashCode(coverBmp) : -1;
        if (coverHash != lastCoverHash || trackChanged) {
            lastCoverHash = coverHash;
            if (coverBmp != null && !coverBmp.isRecycled()) {
                coverImage.setImageBitmap(coverBmp);
                coverImage.setVisibility(View.VISIBLE);
                coverPlaceholder.setVisibility(View.GONE);
                int[] ambient = extractAmbientColors(coverBmp);
                animateAmbientGradient(ambient[0], ambient[1]);
                if (trackChanged) {
                    VortexGramLogManager.i(ctx, "[VortexPlayer] track_changed title='" + meta.cleanTitle
                        + "' artist='" + meta.cleanArtist + "' dur=" + meta.durationSec + "s cover="
                        + coverBmp.getWidth() + "x" + coverBmp.getHeight()
                        + " ambient=#" + Integer.toHexString(ambient[0]));
                } else {
                    VortexGramLogManager.i(ctx, "[VortexPlayer] cover_loaded "
                        + coverBmp.getWidth() + "x" + coverBmp.getHeight()
                        + " ambient=#" + Integer.toHexString(ambient[0]));
                }
            } else {
                coverImage.setVisibility(View.GONE);
                coverPlaceholder.setVisibility(View.VISIBLE);
                animateAmbientGradient(DEFAULT_TOP_COLOR, DEFAULT_MID_COLOR);
                if (trackChanged) {
                    VortexGramLogManager.i(ctx, "[VortexPlayer] track_changed title='" + meta.cleanTitle
                        + "' artist='" + meta.cleanArtist + "' dur=" + meta.durationSec + "s cover=none");
                }
            }
        }

        // Play/Pause state + cover breathing scale animation
        boolean paused = VortexGramAudioPlayer.isMediaPaused(mc);
        if (paused != lastPausedState || !coverScaleInitialized) {
            lastPausedState = paused;
            coverScaleInitialized = true;
            playPauseIcon.setImageDrawable(paused ? createPlayIcon(0xFF10141A) : createPauseIcon(0xFF10141A));
            float targetScale = paused ? 0.90f : 1.0f;
            coverCard.animate().scaleX(targetScale).scaleY(targetScale).setDuration(260L).start();
        }

        // Position & SeekBar
        long posMs = VortexGramAudioPlayer.getCurrentPositionMs(mc, msgObj);
        if (posMs >= 0 && !isDraggingSeek) {
            curTimeTv.setText(formatTrackTime(posMs));
            if (meta.durationSec > 0) {
                int prog = (int) Math.min(1000L, Math.max(0L, (posMs * 1000L) / (meta.durationSec * 1000L)));
                seekBar.setProgress(prog);
            }
        }

        // Playback speed label
        float spd = VortexGramAudioPlayer.getPlaybackSpeed();
        String spdLabel = formatSpeedShort(spd);
        if (!spdLabel.equals(speedBtn.getText().toString())) {
            speedBtn.setText(spdLabel);
            boolean nonDefault = Math.abs(spd - 1.0f) > 0.04f;
            speedBtn.setTextColor(nonDefault ? 0xFF7CC4FF : 0xEEFFFFFF);
        }

        // Live sleep timer countdown
        if (VortexGramAudioPlayer.isSleepTimerActive()) {
            sleepDockText.setText(VortexGramAudioPlayer.formatSleepBadgeText(ctx));
        }

        // Inline synced lyrics highlight
        if (lyricsMode && activeSyncedLines != null && !activeSyncedLines.isEmpty() && posMs >= 0) {
            long offMs = activeLyricsRes != null ? activeLyricsRes.syncOffsetMs : 0L;
            int active = VortexGramAudioPlayer.findActiveLrcIndex(
                activeSyncedLines, posMs + VortexGramAudioPlayer.LYRICS_BASE_LEAD_MS + offMs);
            if (active != lastActiveLrcIdx) {
                if (lastActiveLrcIdx >= 0 && lastActiveLrcIdx < activeOrigViews.size()) {
                    TextView prev = activeOrigViews.get(lastActiveLrcIdx);
                    prev.setTextColor(0x88FFFFFF);
                    prev.setTypeface(Typeface.DEFAULT);
                    prev.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16.5f);
                    TextView prevTr = activeTransViews.get(lastActiveLrcIdx);
                    prevTr.setTextColor(0x70FFFFFF);
                    prevTr.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
                }
                if (active >= 0 && active < activeOrigViews.size()) {
                    TextView cur = activeOrigViews.get(active);
                    cur.setTextColor(0xFFFFFFFF);
                    cur.setTypeface(Typeface.DEFAULT_BOLD);
                    cur.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f);
                    TextView curTr = activeTransViews.get(active);
                    curTr.setTextColor(0xD8A8DCFF);
                    curTr.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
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
        VortexGramAudioPlayer.styleHeaderIconButton(ctx, lyrTranslateBtn,
            VortexGramAudioPlayer.createTranslateIcon(ctx, 0xEEFFFFFF), 0x24FFFFFF, 0x33FFFFFF);
        lyrTranslateBtn.setAlpha(1.0f);
        lyrScrollView.scrollTo(0, 0);

        if (res == null) {
            TextView emptyTv = new TextView(ctx);
            emptyTv.setText(errMsg != null ? errMsg : VortexGramLocales.t(ctx, "audio_lyrics_not_found"));
            emptyTv.setTextColor(0xB5FFFFFF);
            emptyTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
            emptyTv.setGravity(Gravity.CENTER);
            emptyTv.setPadding(dp(16), dp(52), dp(16), dp(18));
            lyrLinesContainer.addView(emptyTv);

            TextView retryBtn = VortexGramAudioPlayer.buildSheetButton(ctx,
                VortexGramLocales.t(ctx, "audio_lyrics_manual_search"),
                0x36FFFFFF, 0xFFFFFFFF, 0x45FFFFFF, 14);
            LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(42));
            rLp.gravity = Gravity.CENTER_HORIZONTAL;
            retryBtn.setPadding(dp(22), 0, dp(22), 0);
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
            instTv.setPadding(dp(16), dp(60), dp(16), dp(24));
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
                box.setPadding(dp(8), dp(7), dp(8), dp(7));
                box.setBackground(VortexGramAudioPlayer.createRippleDrawable(ctx, Color.TRANSPARENT, 0x30FFFFFF, 10));
                box.setClickable(true);

                TextView origTv = new TextView(ctx);
                origTv.setText(line.text.isEmpty() ? "..." : line.text);
                origTv.setTextColor(0x88FFFFFF);
                origTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16.5f);
                origTv.setLineSpacing(dp(2), 1.0f);
                box.addView(origTv);

                TextView trTv = new TextView(ctx);
                trTv.setTextColor(0x70FFFFFF);
                trTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
                trTv.setPadding(0, dp(2), 0, 0);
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
                lyrOffsetValTv.setTextColor(res.syncOffsetMs == 0L ? 0xCCFFFFFF : 0xFF7CC4FF);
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
                origTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
                origTv.setPadding(dp(4), dp(ln.trim().isEmpty() ? 4 : 3), dp(4), dp(1));
                lyrLinesContainer.addView(origTv);

                TextView trTv = new TextView(ctx);
                trTv.setTextColor(0xA0A8DCFF);
                trTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
                trTv.setPadding(dp(4), 0, dp(4), dp(5));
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
                VortexGramAudioPlayer.styleHeaderIconButton(ctx, lyrTranslateBtn,
                    VortexGramAudioPlayer.createTranslateIcon(ctx, 0xFF10141A), 0xFFFFFFFF, 0x33000000);
            } else {
                for (TextView trTv : activeTransViews) trTv.setVisibility(View.GONE);
                VortexGramAudioPlayer.styleHeaderIconButton(ctx, lyrTranslateBtn,
                    VortexGramAudioPlayer.createTranslateIcon(ctx, 0xEEFFFFFF), 0x24FFFFFF, 0x33FFFFFF);
            }
        };

        lyrTranslateBtn.setOnClickListener(v -> {
            if (translatingNow) return;
            if (translationOn) {
                translationOn = false;
                applyTrans.run();
                return;
            }
            if (targetLang.equals(res.translatedLang) && !res.translatedText.isEmpty()) {
                translationOn = true;
                applyTrans.run();
                return;
            }
            translatingNow = true;
            lyrTranslateBtn.setAlpha(0.45f);
            Toast.makeText(ctx, VortexGramLocales.t(ctx, "audio_lyrics_translating"), Toast.LENGTH_SHORT).show();
            final List<String> linesCopy = new ArrayList<>(activeOrigTexts);
            VortexGramAudioPlayer.netExecutor.execute(() -> {
                List<String> translated = VortexGramAudioPlayer.translateLinesGoogle(linesCopy, targetLang);
                VortexGramAudioPlayer.mainHandler.post(() -> {
                    translatingNow = false;
                    lyrTranslateBtn.setAlpha(1.0f);
                    if (!attached || activeLyricsRes != res) return;
                    if (translated != null && !translated.isEmpty()) {
                        StringBuilder tb = new StringBuilder();
                        for (int i = 0; i < translated.size(); i++) {
                            if (i > 0) tb.append('\n');
                            tb.append(translated.get(i));
                        }
                        res.translatedLang = targetLang;
                        res.translatedText = tb.toString();
                        translationOn = true;
                        applyTrans.run();
                        VortexGramAudioPlayer.netExecutor.execute(() ->
                            VortexGramAudioPlayer.saveLyricsCache(ctx, loadedInitialArtist, loadedInitialTitle, res));
                        VortexGramLogManager.i(ctx, "[VortexPlayer] inline_lyrics_translated lang=" + targetLang);
                    } else {
                        Toast.makeText(ctx, VortexGramLocales.t(ctx, "audio_lyrics_translate_err"), Toast.LENGTH_SHORT).show();
                    }
                });
            });
        });
    }

    // -------------------------------------------------------------------------
    // Playback Speed Picker BottomSheet
    // -------------------------------------------------------------------------

    private void showSpeedPickerSheet() {
        VortexGramAudioPlayer.SheetPalette pal = VortexGramAudioPlayer.SheetPalette.from(ctx);
        LinearLayout root = VortexGramAudioPlayer.createSheetRoot(ctx, pal, 20, 20);

        TextView titleView = new TextView(ctx);
        titleView.setText(VortexGramLocales.t(ctx, "audio_player_speed"));
        titleView.setTextColor(pal.text);
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
        titleView.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tLp.bottomMargin = dp(14);
        root.addView(titleView, tLp);

        final Dialog sheet = VortexGramAudioPlayer.createBottomSheetDialog(ctx, root, false);
        float curSpd = VortexGramAudioPlayer.getPlaybackSpeed();

        // 2 rows of speed chips
        float[][] rows = new float[][] { {0.5f, 0.75f, 1.0f, 1.25f}, {1.5f, 1.75f, 2.0f} };
        for (float[] rowVals : rows) {
            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rLp.bottomMargin = dp(10);
            root.addView(row, rLp);

            for (int i = 0; i < rowVals.length; i++) {
                final float val = rowVals[i];
                boolean selected = Math.abs(curSpd - val) < 0.04f;
                TextView btn = VortexGramAudioPlayer.buildSheetButton(ctx,
                    formatSpeedShort(val),
                    selected ? pal.accent : pal.surface,
                    selected ? pal.accentText : pal.text,
                    pal.ripple, 14);
                LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(0, dp(46), 1f);
                if (i > 0) bLp.leftMargin = dp(8);
                btn.setOnClickListener(v -> {
                    VortexGramAudioPlayer.setPlaybackSpeed(ctx, val);
                    refreshLiveState();
                    sheet.dismiss();
                });
                row.addView(btn, bLp);
            }
        }

        TextView closeBtn = VortexGramAudioPlayer.buildSheetButton(ctx,
            VortexGramLocales.t(ctx, "btn_close"),
            pal.surface, pal.text, pal.ripple, 14);
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(46));
        cLp.topMargin = dp(4);
        closeBtn.setOnClickListener(v -> sheet.dismiss());
        root.addView(closeBtn, cLp);

        sheet.show();
    }

    // -------------------------------------------------------------------------
    // Queue / Playlist BottomSheet
    // -------------------------------------------------------------------------

    private void showQueueSheet() {
        List<Object> queue = VortexGramAudioPlayer.getPlaylist();
        VortexGramLogManager.i(ctx, "[VortexPlayer] queue_open size=" + queue.size());

        VortexGramAudioPlayer.SheetPalette pal = VortexGramAudioPlayer.SheetPalette.from(ctx);
        LinearLayout root = VortexGramAudioPlayer.createSheetRoot(ctx, pal, 20, 18);

        TextView titleView = new TextView(ctx);
        titleView.setText(VortexGramLocales.t(ctx, "audio_player_queue") + " (" + queue.size() + ")");
        titleView.setTextColor(pal.text);
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
        titleView.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tLp.bottomMargin = dp(12);
        root.addView(titleView, tLp);

        final Dialog sheet = VortexGramAudioPlayer.createBottomSheetDialog(ctx, root, false);

        int maxH = Math.min(dp(440), (int) (ctx.getResources().getDisplayMetrics().heightPixels * 0.54f));
        ScrollView scroll = new ScrollView(ctx);
        LinearLayout list = new LinearLayout(ctx);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, maxH));

        if (queue.isEmpty()) {
            TextView empty = new TextView(ctx);
            empty.setText(VortexGramLocales.t(ctx, "audio_player_queue_empty"));
            empty.setTextColor(pal.sub);
            empty.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(dp(16), dp(48), dp(16), dp(48));
            list.addView(empty);
        } else {
            int activeScrollIdx = -1;
            for (int i = 0; i < queue.size(); i++) {
                final int idx = i;
                final Object itemObj = queue.get(i);
                VortexGramAudioPlayer.TrackMeta m = VortexGramAudioPlayer.extractTrackMeta(itemObj);
                boolean isCurrent = m.trackKey.equals(lastTrackKey);
                if (isCurrent) activeScrollIdx = i;

                LinearLayout row = new LinearLayout(ctx);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(12), dp(10), dp(12), dp(10));
                int rowBg = isCurrent ? VortexGramAudioPlayer.withAlpha(pal.accent, 30) : Color.TRANSPARENT;
                row.setBackground(VortexGramAudioPlayer.createRippleDrawable(ctx, rowBg, pal.ripple, 12));

                LinearLayout col = new LinearLayout(ctx);
                col.setOrientation(LinearLayout.VERTICAL);
                row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                TextView tTv = new TextView(ctx);
                String tName = !m.rawTitle.isEmpty() ? m.rawTitle : (!m.cleanTitle.isEmpty() ? m.cleanTitle : "Track " + (i + 1));
                tTv.setText(tName);
                tTv.setTextColor(isCurrent ? pal.accent : pal.text);
                tTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
                tTv.setTypeface(isCurrent ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
                tTv.setSingleLine(true);
                tTv.setEllipsize(TextUtils.TruncateAt.END);
                col.addView(tTv);

                String art = !m.rawArtist.isEmpty() ? m.rawArtist : m.cleanArtist;
                if (!art.isEmpty()) {
                    TextView aTv = new TextView(ctx);
                    aTv.setText(art);
                    aTv.setTextColor(pal.sub);
                    aTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
                    aTv.setSingleLine(true);
                    aTv.setEllipsize(TextUtils.TruncateAt.END);
                    col.addView(aTv);
                }

                if (m.durationSec > 0) {
                    TextView dTv = new TextView(ctx);
                    dTv.setText(formatTrackTime(m.durationSec * 1000L));
                    dTv.setTextColor(isCurrent ? pal.accent : pal.sub);
                    dTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
                    dTv.setPadding(dp(10), 0, 0, 0);
                    row.addView(dTv);
                }

                row.setOnClickListener(v -> {
                    VortexGramLogManager.i(ctx, "[VortexPlayer] queue_pick idx=" + idx + "/" + queue.size());
                    VortexGramAudioPlayer.playQueueItem(ctx, itemObj);
                    sheet.dismiss();
                    VortexGramAudioPlayer.mainHandler.postDelayed(this::refreshLiveState, 120L);
                });

                LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                rLp.bottomMargin = dp(4);
                list.addView(row, rLp);
            }
            if (activeScrollIdx > 2) {
                final int targetIdx = activeScrollIdx;
                scroll.post(() -> {
                    View child = list.getChildAt(targetIdx);
                    if (child != null) scroll.scrollTo(0, Math.max(0, child.getTop() - dp(40)));
                });
            }
        }

        TextView closeBtn = VortexGramAudioPlayer.buildSheetButton(ctx,
            VortexGramLocales.t(ctx, "btn_close"),
            pal.accent, pal.accentText, pal.ripple, 14);
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(46));
        cLp.topMargin = dp(10);
        closeBtn.setOnClickListener(v -> sheet.dismiss());
        root.addView(closeBtn, cLp);

        sheet.show();
    }

    // -------------------------------------------------------------------------
    // Dynamic Ambient Gradient Extraction & Smooth Cross-fade
    // -------------------------------------------------------------------------

    private int[] extractAmbientColors(Bitmap bmp) {
        try {
            Bitmap small = Bitmap.createScaledBitmap(bmp, 12, 12, true);
            float[] hsv = new float[3];
            float bestScore = -1f;
            int bestColor = DEFAULT_TOP_COLOR;
            long rSum = 0, gSum = 0, bSum = 0;
            int count = 0;

            for (int y = 0; y < small.getHeight(); y++) {
                for (int x = 0; x < small.getWidth(); x++) {
                    int px = small.getPixel(x, y);
                    int r = Color.red(px);
                    int g = Color.green(px);
                    int b = Color.blue(px);
                    rSum += r;
                    gSum += g;
                    bSum += b;
                    count++;
                    Color.RGBToHSV(r, g, b, hsv);
                    float s = hsv[1];
                    float v = hsv[2];
                    if (v > 0.16f && v < 0.92f) {
                        float score = s * 2.2f + (1f - Math.abs(v - 0.55f));
                        if (score > bestScore) {
                            bestScore = score;
                            bestColor = px;
                        }
                    }
                }
            }
            if (small != bmp) small.recycle();

            if (bestScore < 0.35f && count > 0) {
                bestColor = Color.rgb((int) (rSum / count), (int) (gSum / count), (int) (bSum / count));
            }

            Color.colorToHSV(bestColor, hsv);
            hsv[1] = Math.min(0.68f, Math.max(0.22f, hsv[1]));
            hsv[2] = 0.36f;
            int top = Color.HSVToColor(hsv);
            hsv[2] = 0.16f;
            int mid = Color.HSVToColor(hsv);
            return new int[] { top, mid };
        } catch (Throwable ignored) {
            return new int[] { DEFAULT_TOP_COLOR, DEFAULT_MID_COLOR };
        }
    }

    private void animateAmbientGradient(final int targetTop, final int targetMid) {
        if (targetTop == currentTopColor && targetMid == currentMidColor) return;
        if (bgAnimator != null) bgAnimator.cancel();
        final int startTop = currentTopColor;
        final int startMid = currentMidColor;
        final ArgbEvaluator eval = new ArgbEvaluator();
        bgAnimator = ValueAnimator.ofFloat(0f, 1f);
        bgAnimator.setDuration(420L);
        bgAnimator.addUpdateListener(anim -> {
            float f = (Float) anim.getAnimatedValue();
            currentTopColor = (Integer) eval.evaluate(f, startTop, targetTop);
            currentMidColor = (Integer) eval.evaluate(f, startMid, targetMid);
            applyAmbientGradient(currentTopColor, currentMidColor);
        });
        bgAnimator.start();
    }

    private void applyAmbientGradient(int top, int mid) {
        GradientDrawable gd = new GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            new int[] { top, mid, BOTTOM_DARK_COLOR }
        );
        setBackground(gd);
    }

    // -------------------------------------------------------------------------
    // UI Helpers & Vector Icons
    // -------------------------------------------------------------------------

    private LinearLayout buildUtilityButton() {
        LinearLayout btn = new LinearLayout(ctx);
        btn.setOrientation(LinearLayout.HORIZONTAL);
        btn.setGravity(Gravity.CENTER);
        btn.setClickable(true);
        btn.setFocusable(true);
        btn.setPadding(dp(8), 0, dp(8), 0);
        btn.setBackground(VortexGramAudioPlayer.createRippleDrawable(ctx, 0x1EFFFFFF, 0x40FFFFFF, 14));
        return btn;
    }

    private TextView buildUtilityLabel(String label) {
        TextView tv = new TextView(ctx);
        tv.setText(label);
        tv.setTextColor(0xDDFFFFFF);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setSingleLine(true);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        tv.setIncludeFontPadding(false);
        return tv;
    }

    private LinearLayout.LayoutParams buildUtilityLabelLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(6);
        return lp;
    }

    private TextView buildSegmentTab(String text) {
        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setGravity(Gravity.CENTER);
        tv.setSingleLine(true);
        tv.setPadding(dp(14), 0, dp(14), 0);
        return tv;
    }

    private ImageView buildGlassIconBtn(Drawable icon, int bgColor, float cornerDp) {
        ImageView iv = new ImageView(ctx);
        iv.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        iv.setPadding(dp(10), dp(10), dp(10), dp(10));
        iv.setImageDrawable(icon);
        iv.setClickable(true);
        iv.setFocusable(true);
        iv.setBackground(VortexGramAudioPlayer.createRippleDrawable(ctx, bgColor, 0x38FFFFFF, cornerDp));
        return iv;
    }

    private static String formatTrackTime(long ms) {
        if (ms < 0) ms = 0;
        long totalSec = ms / 1000L;
        long h = totalSec / 3600L;
        long m = (totalSec % 3600L) / 60L;
        long s = totalSec % 60L;
        if (h > 0) return String.format(Locale.US, "%d:%02d:%02d", h, m, s);
        return String.format(Locale.US, "%d:%02d", m, s);
    }

    private static String formatSpeedShort(float speed) {
        if (Math.abs(speed - Math.round(speed)) < 0.02f) {
            return Math.round(speed) + "x";
        }
        String s = String.format(Locale.US, "%.2f", speed).replaceAll("0+$", "");
        return s + "x";
    }

    private int getResourceBarHeight(String resName) {
        try {
            int resId = ctx.getResources().getIdentifier(resName, "dimen", "android");
            if (resId > 0) return ctx.getResources().getDimensionPixelSize(resId);
        } catch (Throwable ignored) {}
        return 0;
    }

    private int dp(float v) {
        return VortexGramAudioPlayer.dp(ctx, v);
    }

    private Drawable createChevronDownIcon(final int color) {
        final int size = dp(24);
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(color);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(dp(2.3f));
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        return new Drawable() {
            @Override
            public void draw(Canvas c) {
                int w = getBounds().width() > 0 ? getBounds().width() : size;
                int h = getBounds().height() > 0 ? getBounds().height() : size;
                Path path = new Path();
                path.moveTo(w * 0.22f, h * 0.36f);
                path.lineTo(w * 0.50f, h * 0.66f);
                path.lineTo(w * 0.78f, h * 0.36f);
                c.drawPath(path, p);
            }
            @Override public void setAlpha(int a) { p.setAlpha(a); }
            @Override public void setColorFilter(ColorFilter cf) { p.setColorFilter(cf); }
            @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
            @Override public int getIntrinsicWidth() { return size; }
            @Override public int getIntrinsicHeight() { return size; }
        };
    }

    private Drawable createMoreDotsIcon(final int color) {
        final int size = dp(24);
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(color);
        p.setStyle(Paint.Style.FILL);
        return new Drawable() {
            @Override
            public void draw(Canvas c) {
                int w = getBounds().width() > 0 ? getBounds().width() : size;
                int h = getBounds().height() > 0 ? getBounds().height() : size;
                float r = Math.min(w, h) * 0.085f;
                c.drawCircle(w * 0.5f, h * 0.24f, r, p);
                c.drawCircle(w * 0.5f, h * 0.50f, r, p);
                c.drawCircle(w * 0.5f, h * 0.76f, r, p);
            }
            @Override public void setAlpha(int a) { p.setAlpha(a); }
            @Override public void setColorFilter(ColorFilter cf) { p.setColorFilter(cf); }
            @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
            @Override public int getIntrinsicWidth() { return size; }
            @Override public int getIntrinsicHeight() { return size; }
        };
    }

    private Drawable createPlayIcon(final int color) {
        final int size = dp(28);
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(color);
        p.setStyle(Paint.Style.FILL);
        return new Drawable() {
            @Override
            public void draw(Canvas c) {
                int w = getBounds().width() > 0 ? getBounds().width() : size;
                int h = getBounds().height() > 0 ? getBounds().height() : size;
                Path path = new Path();
                path.moveTo(w * 0.26f, h * 0.16f);
                path.lineTo(w * 0.84f, h * 0.50f);
                path.lineTo(w * 0.26f, h * 0.84f);
                path.close();
                c.drawPath(path, p);
            }
            @Override public void setAlpha(int a) { p.setAlpha(a); }
            @Override public void setColorFilter(ColorFilter cf) { p.setColorFilter(cf); }
            @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
            @Override public int getIntrinsicWidth() { return size; }
            @Override public int getIntrinsicHeight() { return size; }
        };
    }

    private Drawable createPauseIcon(final int color) {
        final int size = dp(28);
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(color);
        p.setStyle(Paint.Style.FILL);
        return new Drawable() {
            @Override
            public void draw(Canvas c) {
                int w = getBounds().width() > 0 ? getBounds().width() : size;
                int h = getBounds().height() > 0 ? getBounds().height() : size;
                float rad = dp(2.5f);
                c.drawRoundRect(new RectF(w * 0.22f, h * 0.18f, w * 0.42f, h * 0.82f), rad, rad, p);
                c.drawRoundRect(new RectF(w * 0.58f, h * 0.18f, w * 0.78f, h * 0.82f), rad, rad, p);
            }
            @Override public void setAlpha(int a) { p.setAlpha(a); }
            @Override public void setColorFilter(ColorFilter cf) { p.setColorFilter(cf); }
            @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
            @Override public int getIntrinsicWidth() { return size; }
            @Override public int getIntrinsicHeight() { return size; }
        };
    }

    private Drawable createSkipIcon(final int color, final boolean prev) {
        final int size = dp(28);
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(color);
        p.setStyle(Paint.Style.FILL);
        return new Drawable() {
            @Override
            public void draw(Canvas c) {
                int w = getBounds().width() > 0 ? getBounds().width() : size;
                int h = getBounds().height() > 0 ? getBounds().height() : size;
                float rad = dp(1.8f);
                Path tri = new Path();
                if (prev) {
                    c.drawRoundRect(new RectF(w * 0.18f, h * 0.22f, w * 0.29f, h * 0.78f), rad, rad, p);
                    tri.moveTo(w * 0.80f, h * 0.22f);
                    tri.lineTo(w * 0.34f, h * 0.50f);
                    tri.lineTo(w * 0.80f, h * 0.78f);
                } else {
                    tri.moveTo(w * 0.20f, h * 0.22f);
                    tri.lineTo(w * 0.66f, h * 0.50f);
                    tri.lineTo(w * 0.20f, h * 0.78f);
                    c.drawRoundRect(new RectF(w * 0.71f, h * 0.22f, w * 0.82f, h * 0.78f), rad, rad, p);
                }
                tri.close();
                c.drawPath(tri, p);
            }
            @Override public void setAlpha(int a) { p.setAlpha(a); }
            @Override public void setColorFilter(ColorFilter cf) { p.setColorFilter(cf); }
            @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
            @Override public int getIntrinsicWidth() { return size; }
            @Override public int getIntrinsicHeight() { return size; }
        };
    }

    private Drawable createRepeatIcon(final int color) {
        final int size = dp(24);
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(color);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(dp(2.0f));
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        return new Drawable() {
            @Override
            public void draw(Canvas c) {
                int w = getBounds().width() > 0 ? getBounds().width() : size;
                int h = getBounds().height() > 0 ? getBounds().height() : size;
                Path top = new Path();
                top.moveTo(w * 0.22f, h * 0.44f);
                top.lineTo(w * 0.22f, h * 0.30f);
                top.lineTo(w * 0.78f, h * 0.30f);
                c.drawPath(top, p);
                c.drawLine(w * 0.68f, h * 0.20f, w * 0.78f, h * 0.30f, p);
                c.drawLine(w * 0.68f, h * 0.40f, w * 0.78f, h * 0.30f, p);

                Path bot = new Path();
                bot.moveTo(w * 0.78f, h * 0.56f);
                bot.lineTo(w * 0.78f, h * 0.70f);
                bot.lineTo(w * 0.22f, h * 0.70f);
                c.drawPath(bot, p);
                c.drawLine(w * 0.32f, h * 0.60f, w * 0.22f, h * 0.70f, p);
                c.drawLine(w * 0.32f, h * 0.80f, w * 0.22f, h * 0.70f, p);
            }
            @Override public void setAlpha(int a) { p.setAlpha(a); }
            @Override public void setColorFilter(ColorFilter cf) { p.setColorFilter(cf); }
            @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
            @Override public int getIntrinsicWidth() { return size; }
            @Override public int getIntrinsicHeight() { return size; }
        };
    }

    private Drawable createQueueIcon(final int color) {
        final int size = dp(24);
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(color);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(dp(2.0f));
        p.setStrokeCap(Paint.Cap.ROUND);
        return new Drawable() {
            @Override
            public void draw(Canvas c) {
                int w = getBounds().width() > 0 ? getBounds().width() : size;
                int h = getBounds().height() > 0 ? getBounds().height() : size;
                c.drawLine(w * 0.16f, h * 0.28f, w * 0.84f, h * 0.28f, p);
                c.drawLine(w * 0.16f, h * 0.50f, w * 0.84f, h * 0.50f, p);
                c.drawLine(w * 0.16f, h * 0.72f, w * 0.64f, h * 0.72f, p);
            }
            @Override public void setAlpha(int a) { p.setAlpha(a); }
            @Override public void setColorFilter(ColorFilter cf) { p.setColorFilter(cf); }
            @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
            @Override public int getIntrinsicWidth() { return size; }
            @Override public int getIntrinsicHeight() { return size; }
        };
    }

    private Drawable createMusicNotePlaceholderIcon(final int color) {
        final int size = dp(72);
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(color);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(dp(3.5f));
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        fill.setColor(color);
        fill.setStyle(Paint.Style.FILL);
        return new Drawable() {
            @Override
            public void draw(Canvas c) {
                int w = getBounds().width() > 0 ? getBounds().width() : size;
                int h = getBounds().height() > 0 ? getBounds().height() : size;
                c.drawCircle(w * 0.30f, h * 0.72f, w * 0.11f, fill);
                c.drawCircle(w * 0.68f, h * 0.64f, w * 0.11f, fill);
                Path stem = new Path();
                stem.moveTo(w * 0.39f, h * 0.70f);
                stem.lineTo(w * 0.39f, h * 0.24f);
                stem.lineTo(w * 0.77f, h * 0.16f);
                stem.lineTo(w * 0.77f, h * 0.62f);
                c.drawPath(stem, p);
            }
            @Override public void setAlpha(int a) { p.setAlpha(a); fill.setAlpha(a); }
            @Override public void setColorFilter(ColorFilter cf) { p.setColorFilter(cf); fill.setColorFilter(cf); }
            @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
            @Override public int getIntrinsicWidth() { return size; }
            @Override public int getIntrinsicHeight() { return size; }
        };
    }
}
