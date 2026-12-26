package dev.vortexnode.vortexgram.extension;

import android.content.Context;
import android.os.Looper;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.view.Choreographer;
import android.view.MotionEvent;
import android.view.SoundEffectConstants;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.view.animation.PathInterpolator;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Native-style collapsing of long posts (both text messages and media captions)
 * with a configurable line threshold, smooth bubble-color fade gradient,
 * and "Show more" / "Collapse" button.
 */
public final class VortexGramLongPosts {

    private static final int MIN_EXTRA_LINES_TO_COLLAPSE = 2;

    // Bridge field/method names populated by VortexGramCorePatch from structural fingerprints
    private static volatile String msgBlocksFieldName;
    private static volatile String captionBlocksFieldName;
    private static volatile String blockLayoutFieldName;
    private static volatile String blockPadTopFieldName;
    private static volatile String blockPadBottomFieldName;
    private static volatile String blockHeightFieldName;
    private static volatile String blockMsgFieldName;
    private static volatile String cellLastScreenHeightFieldName;
    private static volatile String msgIsOutOwnerMethodName;
    private static volatile String cellMessagesGroupFieldName;

    // Cached reflection handles
    private static volatile Field cachedMsgBlocksField;
    private static volatile Field cachedMsgOwnerField;
    private static volatile Field cachedCaptionBlocksField;
    private static volatile Field cachedBlockLayoutField;
    private static volatile Field cachedBlockPadTopField;
    private static volatile Field cachedBlockPadBottomField;
    private static volatile Field cachedBlockHeightField;
    private static volatile Field cachedBlockMsgField;
    private static volatile Field cachedCellLastScreenHeightField;
    private static volatile Field cachedCellMessagesGroupField;
    private static volatile Method cachedMsgIsOutOwnerMethod;

    private static volatile Method cachedGetMessageObject;
    private static volatile Method cachedGetCaptionLayout;
    private static volatile Method cachedGetTextX;
    private static volatile Method cachedGetTextY;
    private static volatile Method cachedGetCaptionX;
    private static volatile Method cachedGetCaptionY;
    private static volatile Method cachedGetBgLeft;
    private static volatile Method cachedGetBgRight;

    // Expanded message state (LRU bounded to 500 entries)
    private static final Map<String, Boolean> expandedPosts = new LinkedHashMap<String, Boolean>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Boolean> eldest) {
            return size() > 500;
        }
    };

    private static final PathInterpolator SMOOTH_INTERPOLATOR = new PathInterpolator(0.4f, 0.0f, 0.2f, 1.0f);

    // Native Telegram OpenGL ES 3.0 ThanosEffect bridge (structurally resolved in VortexGramCorePatch)
    private static volatile String thanosEffectClassName;
    private static volatile String thanosSupportsMethodName;
    private static volatile String thanosDrawingThreadFieldName;
    private static volatile String thanosFrameCbFieldName;
    private static volatile String thanosToSetFieldName;
    private static volatile String thanosAnimateBitmapMethodName;
    private static volatile String thanosToSetClassName;

    private static volatile boolean thanosInitAttempted;
    private static volatile boolean thanosReady;
    private static volatile Constructor<?> cachedThanosCtor;
    private static volatile Method cachedThanosSupports;
    private static volatile Field cachedThanosDtField;
    private static volatile Field cachedThanosCbField;
    private static volatile Field cachedThanosToSetField;
    private static volatile Method cachedThanosAnimateBitmap;
    private static volatile Constructor<?> cachedToSetCtor;
    private static volatile boolean loggedThanosOnce;
    private static final WeakHashMap<ViewGroup, View> activeThanosOverlays = new WeakHashMap<>();

    private static final class AnimState {
        ValueAnimator animator;
        float progress;
        boolean expanding;
        int animMode;
        int lastAppliedStep = -1;
        ViewTreeObserver.OnPreDrawListener preDrawListener;
        View attachedCell;
        View thanosView;
    }

    private static final Map<String, AnimState> activeAnims = new HashMap<>();

    private static final class CellButtons {
        final RectF textBtnRect = new RectF();
        String textPostKey;
        boolean textActive;
        boolean textPressed;
        float textDownX;
        float textDownY;
        int textOriginX;
        int textOriginY;
        int textCollapsedH;
        int textFullH;

        final RectF captionBtnRect = new RectF();
        String captionPostKey;
        boolean captionActive;
        boolean captionPressed;
        float captionDownX;
        float captionDownY;
        int captionOriginX;
        int captionOriginY;
        int captionCollapsedH;
        int captionFullH;
    }

    private static final WeakHashMap<View, CellButtons> cellButtonsMap = new WeakHashMap<>();
    private static final WeakHashMap<Object, Object> captionOwnerMap = new WeakHashMap<>();

    private static float getVisualProgress(String key, boolean expanded, View cell) {
        AnimState a = activeAnims.get(key);
        if (a == null) {
            return expanded ? 1f : 0f;
        }
        return a.progress;
    }

    private static boolean isParticlesCollapsing(String key) {
        AnimState a = activeAnims.get(key);
        return a != null && !a.expanding && a.animMode == VortexGramPrefs.LONG_POST_ANIM_PARTICLES;
    }

    private static boolean isParticlesExpanding(String key) {
        AnimState a = activeAnims.get(key);
        return a != null && a.expanding && a.animMode == VortexGramPrefs.LONG_POST_ANIM_PARTICLES;
    }

    private static void syncThanosCollapseClip(View cell, View thanosView, int originY, int collapsedH, int fullH, float progress, float density) {
        if (thanosView == null || cell == null) return;
        try {
            if (!thanosView.isAttachedToWindow() || !cell.isAttachedToWindow()) return;
            float p = Math.max(0f, Math.min(1f, progress));
            cell.getLocationInWindow(tmpCellLoc);
            thanosView.getLocationInWindow(tmpOverlayLoc);
            int cellTopInOverlay = tmpCellLoc[1] - tmpOverlayLoc[1];
            int curVisH = Math.round(collapsedH + (fullH - collapsedH) * p);
            int safeTop = Math.max(0, cellTopInOverlay + originY + collapsedH);
            int safeBottom = Math.min(thanosView.getHeight(), cellTopInOverlay + originY + curVisH + Math.round(6f * density));
            if (safeBottom <= safeTop) {
                thanosClipRect.set(0, 0, 0, 0);
            } else {
                thanosClipRect.set(0, safeTop, thanosView.getWidth(), safeBottom);
            }
            thanosView.setClipBounds(thanosClipRect);
            float overlayAlpha = p >= 0.40f ? 1f : (p / 0.40f);
            thanosView.setAlpha(overlayAlpha);
        } catch (Throwable ignored) {
        }
    }

    private static void clearThanosOverlayVisual(View thanosView) {
        if (thanosView == null) return;
        try {
            thanosView.setAlpha(0f);
            thanosClipRect.set(0, 0, 0, 0);
            thanosView.setClipBounds(thanosClipRect);
        } catch (Throwable ignored) {
        }
    }

    private static int computeVisibleHeight(BlockMetrics m, boolean expanded, float progress) {
        if (progress <= 0.002f) {
            return m.collapsedHeight;
        }
        if (progress >= 0.998f) {
            return m.fullHeight;
        }
        return Math.round(m.collapsedHeight + (m.fullHeight - m.collapsedHeight) * progress);
    }

    private static void detachAnimListener(AnimState a) {
        if (a != null && a.preDrawListener != null && a.attachedCell != null) {
            try {
                ViewTreeObserver vto = a.attachedCell.getViewTreeObserver();
                if (vto != null && vto.isAlive()) {
                    vto.removeOnPreDrawListener(a.preDrawListener);
                }
            } catch (Throwable ignored) {
            }
            a.preDrawListener = null;
            a.attachedCell = null;
        }
    }

    private static Object getCellMessagesGroup(View cell) {
        if (cell == null || cellMessagesGroupFieldName == null) return null;
        try {
            Field gf = cachedCellMessagesGroupField;
            if (gf == null) {
                gf = findField(cell.getClass(), cellMessagesGroupFieldName);
                cachedCellMessagesGroupField = gf;
            }
            return gf != null ? gf.get(cell) : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void markCellDirtyForRemeasure(View cell) {
        if (cell == null) return;
        try {
            if (cellLastScreenHeightFieldName != null) {
                Field hf = cachedCellLastScreenHeightField;
                if (hf == null) {
                    hf = findField(cell.getClass(), cellLastScreenHeightFieldName);
                    cachedCellLastScreenHeightField = hf;
                }
                if (hf != null) {
                    hf.setInt(cell, -1);
                }
            }
        } catch (Throwable ignored) {
        }
        cell.requestLayout();
        cell.invalidate();
    }

    private static void forceInPlaceRemeasure(View cell) {
        if (cell == null) return;
        markCellDirtyForRemeasure(cell);
        ViewParent parent = cell.getParent();
        if (parent instanceof ViewGroup) {
            ViewGroup parentRv = (ViewGroup) parent;
            Object group = getCellMessagesGroup(cell);
            if (group != null) {
                int count = parentRv.getChildCount();
                Class<?> cellCls = cell.getClass();
                for (int i = 0; i < count; i++) {
                    View sibling = parentRv.getChildAt(i);
                    if (sibling != null && sibling != cell && sibling.getClass() == cellCls
                        && getCellMessagesGroup(sibling) == group) {
                        markCellDirtyForRemeasure(sibling);
                    }
                }
            }
            parentRv.invalidate();
        }
    }

    private static void startSmoothToggleAnimation(
        final View cell,
        final String key,
        final boolean nowExpanded,
        final int originY,
        final int collapsedH,
        final int fullH,
        final long startDelayMs,
        final View thanosView
    ) {
        Context ctx = cell.getContext();
        final float density = ctx != null ? ctx.getResources().getDisplayMetrics().density : 3f;
        int animMode = ctx != null ? VortexGramPrefs.getCollapseLongPostsAnim(ctx) : VortexGramPrefs.LONG_POST_ANIM_SLIDE;
        final int deltaPx = Math.max(0, fullH - collapsedH);

        float startProgress = nowExpanded ? 0f : 1f;
        AnimState prev = activeAnims.remove(key);
        if (prev != null) {
            startProgress = prev.progress;
            detachAnimListener(prev);
            if (prev.thanosView != null && prev.thanosView != thanosView) {
                clearThanosOverlayVisual(prev.thanosView);
            }
            if (prev.animator != null) {
                try {
                    prev.animator.cancel();
                } catch (Throwable ignored) {
                }
            }
        }

        final float targetProgress = nowExpanded ? 1f : 0f;
        final int anchorTop = cell.getTop();
        final int anchorBottom = cell.getBottom();
        final ViewGroup parentRv = (cell.getParent() instanceof ViewGroup) ? (ViewGroup) cell.getParent() : null;
        final int desiredTop = parentRv != null
            ? Math.max(parentRv.getPaddingTop() + Math.round(12f * density), Math.round(76f * density))
            : Math.round(76f * density);
        // Anchor the top whenever the text start itself is already visible on screen (even if a photo/video
        // above the text is partially scrolled off top), so posts consistently collapse upward unless the
        // text start is truly scrolled off-screen above.
        final int textTopInRv = anchorTop + originY;
        final boolean pinTop = nowExpanded || textTopInRv >= desiredTop;

        // For collapsing a tall post whose text start is off-screen above, precompute the final bottom
        // position so both the collapsing post and the post below glide along ONE continuous
        // ease-in-out curve from start to finish (zero midpoint kink, zero end jerk).
        final int startCellH = Math.max(0, anchorBottom - anchorTop);
        final int collapsedCellH = Math.max(0, startCellH - deltaPx);
        final int targetBottom = (anchorBottom - collapsedCellH > desiredTop)
            ? (desiredTop + collapsedCellH)
            : anchorBottom;

        float deltaDp = Math.max(0f, deltaPx / Math.max(1f, density));
        long durationMs;
        if (animMode == VortexGramPrefs.LONG_POST_ANIM_PARTICLES) {
            durationMs = nowExpanded ? 420L : 520L;
        } else {
            // Distance-adaptive duration so short and very tall posts both glide smoothly without jerks
            durationMs = Math.max(340L, Math.min(500L, Math.round(290f + deltaDp * 0.20f)));
        }

        final AnimState state = new AnimState();
        state.progress = startProgress;
        state.expanding = nowExpanded;
        state.animMode = animMode;
        state.attachedCell = cell;
        state.thanosView = thanosView;

        if (thanosView != null && !nowExpanded) {
            syncThanosCollapseClip(cell, thanosView, originY, collapsedH, fullH, startProgress, density);
        }

        if (parentRv != null) {
            state.preDrawListener = new ViewTreeObserver.OnPreDrawListener() {
                @Override
                public boolean onPreDraw() {
                    if (!cell.isAttachedToWindow()) {
                        detachAnimListener(state);
                        return true;
                    }
                    try {
                        int curTop = cell.getTop();
                        int wantedTop;
                        if (pinTop) {
                            wantedTop = anchorTop;
                        } else {
                            float t = Math.max(0f, Math.min(1f, state.progress));
                            int wantedBottom = Math.round(targetBottom + (anchorBottom - targetBottom) * t);
                            int curHeight = cell.getBottom() - curTop;
                            wantedTop = wantedBottom - curHeight;
                        }
                        int dy = curTop - wantedTop;
                        if (dy != 0) {
                            parentRv.scrollBy(0, dy);
                        }
                        if (state.thanosView != null && !state.expanding) {
                            syncThanosCollapseClip(cell, state.thanosView, originY, collapsedH, fullH, state.progress, density);
                        }
                    } catch (Throwable ignored) {
                    }
                    return true;
                }
            };
            try {
                ViewTreeObserver vto = cell.getViewTreeObserver();
                if (vto != null && vto.isAlive()) {
                    vto.addOnPreDrawListener(state.preDrawListener);
                }
            } catch (Throwable ignored) {
                state.preDrawListener = null;
            }
        }

        final int totalDelta = Math.max(1, deltaPx);
        ValueAnimator va = ValueAnimator.ofFloat(startProgress, targetProgress);
        va.setDuration(durationMs);
        if (startDelayMs > 0L) {
            va.setStartDelay(startDelayMs);
        }
        va.setInterpolator(SMOOTH_INTERPOLATOR);
        va.addUpdateListener(animation -> {
            if (activeAnims.get(key) != state) return;
            if (!cell.isAttachedToWindow()) {
                animation.cancel();
                return;
            }
            float p = (Float) animation.getAnimatedValue();
            state.progress = p;
            int step = Math.round(p * totalDelta);
            if (step != state.lastAppliedStep) {
                state.lastAppliedStep = step;
                forceInPlaceRemeasure(cell);
            } else if (state.expanding && state.animMode == VortexGramPrefs.LONG_POST_ANIM_PARTICLES) {
                cell.invalidate();
            }
            if (state.thanosView != null && !state.expanding) {
                syncThanosCollapseClip(cell, state.thanosView, originY, collapsedH, fullH, p, density);
            }
        });
        va.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                if (activeAnims.get(key) == state) {
                    state.progress = targetProgress;
                    activeAnims.remove(key);
                    forceInPlaceRemeasure(cell);
                }
                if (state.thanosView != null) {
                    clearThanosOverlayVisual(state.thanosView);
                }
                detachAnimListener(state);
            }

            @Override
            public void onAnimationCancel(Animator animation) {
                if (activeAnims.get(key) == state) {
                    activeAnims.remove(key);
                }
                if (state.thanosView != null) {
                    clearThanosOverlayVisual(state.thanosView);
                }
                detachAnimListener(state);
            }
        });
        state.animator = va;
        activeAnims.put(key, state);
        va.start();
    }

    // UI-thread-only active Canvas save counts for nested-safe restore
    private static int activeTextSaveCount = -1;
    private static int activeCaptionSaveCount = -1;

    // Reusable UI-thread drawing objects
    private static final Paint gradientPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Paint buttonBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final TextPaint buttonTextPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private static final Paint chevronPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Path chevronPath = new Path();
    private static final RectF drawRect = new RectF();
    private static final Paint particlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Rect thanosClipRect = new Rect();
    private static final int[] tmpCellLoc = new int[2];
    private static final int[] tmpOverlayLoc = new int[2];

    private static volatile boolean loggedActive;

    static {
        buttonTextPaint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        chevronPaint.setStyle(Paint.Style.STROKE);
        chevronPaint.setStrokeCap(Paint.Cap.ROUND);
        chevronPaint.setStrokeJoin(Paint.Join.ROUND);
    }

    private VortexGramLongPosts() {}

    /**
     * Called once from ApplicationLoader.onCreate with pipe-separated structural names.
     */
    public static void registerBridge(String packed) {
        if (packed == null || packed.isEmpty()) return;
        String[] parts = packed.split("\\|", -1);
        if (parts.length < 9) return;
        msgBlocksFieldName = nonEmpty(parts[0]);
        captionBlocksFieldName = nonEmpty(parts[1]);
        blockLayoutFieldName = nonEmpty(parts[2]);
        blockPadTopFieldName = nonEmpty(parts[3]);
        blockPadBottomFieldName = nonEmpty(parts[4]);
        blockHeightFieldName = nonEmpty(parts[5]);
        blockMsgFieldName = nonEmpty(parts[6]);
        cellLastScreenHeightFieldName = nonEmpty(parts[7]);
        msgIsOutOwnerMethodName = nonEmpty(parts[8]);
        if (parts.length > 9) cellMessagesGroupFieldName = nonEmpty(parts[9]);
    }

    /**
     * Called once from ApplicationLoader.onCreate with pipe-separated ThanosEffect structural names.
     */
    public static void registerThanosBridge(String packed) {
        if (packed == null || packed.isEmpty()) return;
        String[] parts = packed.split("\\|", -1);
        if (parts.length < 7) return;
        thanosEffectClassName = nonEmpty(parts[0]);
        thanosSupportsMethodName = nonEmpty(parts[1]);
        thanosDrawingThreadFieldName = nonEmpty(parts[2]);
        thanosFrameCbFieldName = nonEmpty(parts[3]);
        thanosToSetFieldName = nonEmpty(parts[4]);
        thanosAnimateBitmapMethodName = nonEmpty(parts[5]);
        thanosToSetClassName = nonEmpty(parts[6]);
        thanosInitAttempted = false;
        thanosReady = false;
    }

    private static String nonEmpty(String s) {
        return (s != null && !s.isEmpty()) ? s : null;
    }

    /**
     * Hooked from TextLayoutBlocks.<init>(MessageObject, CharSequence, TextPaint, int).
     */
    public static void registerCaptionOwner(Object captionLayout, Object msgObj) {
        if (captionLayout != null && msgObj != null) {
            synchronized (captionOwnerMap) {
                captionOwnerMap.put(captionLayout, msgObj);
            }
        }
    }

    private static Object getCaptionOwner(Object captionLayout, ArrayList<?> blocks) {
        if (captionLayout != null) {
            synchronized (captionOwnerMap) {
                Object owner = captionOwnerMap.get(captionLayout);
                if (owner != null) return owner;
            }
        }
        if (blocks != null && !blocks.isEmpty()) {
            return getBlockMessageObject(blocks.get(0));
        }
        return null;
    }

    private static final class BlockMetrics {
        int totalLines;
        int collapsedHeight;
        int fullHeight;
        boolean shortLastLine;
        int maxLayoutWidth;
        boolean eligible;
    }

    /**
     * Hook for MessageObject.textHeight(TransitionParams)I (X5).
     */
    public static int adjustMessageTextHeight(Object msgObj, int origHeight) {
        if (msgObj == null || origHeight <= 0) return origHeight;
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx == null || !VortexGramPrefs.isCollapseLongPostsEnabled(ctx)) return origHeight;
            ArrayList<?> blocks = getMessageBlocks(msgObj);
            if (blocks == null || blocks.isEmpty()) return origHeight;
            int threshold = VortexGramPrefs.getCollapseLongPostsLines(ctx);
            float density = ctx.getResources().getDisplayMetrics().density;
            BlockMetrics m = measureBlocks(blocks, threshold, density);
            if (!m.eligible) return origHeight;

            logOnce(ctx, threshold);
            String key = buildPostKey(msgObj, false);
            boolean expanded = isExpanded(key);
            float progress = getVisualProgress(key, expanded, null);
            int reserve = computeButtonReservePx(density, m.shortLastLine);
            int collapsed = Math.min(origHeight, m.collapsedHeight);
            if (progress <= 0.002f) {
                return collapsed + reserve;
            }
            if (progress >= 0.998f) {
                return origHeight + reserve;
            }
            return Math.round(collapsed + (origHeight - collapsed) * progress) + reserve;
        } catch (Throwable ignored) {
            return origHeight;
        }
    }

    /**
     * Hook for TextLayoutBlocks.getHeight()I (b) and getHeight(TransitionParams)I (c).
     */
    public static int adjustCaptionHeight(Object captionLayout, int origHeight) {
        if (captionLayout == null || origHeight <= 0) return origHeight;
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx == null || !VortexGramPrefs.isCollapseLongPostsEnabled(ctx)) return origHeight;
            ArrayList<?> blocks = getCaptionBlocks(captionLayout);
            if (blocks == null || blocks.isEmpty()) return origHeight;
            Object msgObj = getCaptionOwner(captionLayout, blocks);
            if (msgObj == null) return origHeight;
            int threshold = VortexGramPrefs.getCollapseLongPostsLines(ctx);
            float density = ctx.getResources().getDisplayMetrics().density;
            BlockMetrics m = measureBlocks(blocks, threshold, density);
            if (!m.eligible) return origHeight;

            logOnce(ctx, threshold);
            String key = buildPostKey(msgObj, true);
            boolean expanded = isExpanded(key);
            float progress = getVisualProgress(key, expanded, null);
            int reserve = computeButtonReservePx(density, m.shortLastLine);
            int collapsed = Math.min(origHeight, m.collapsedHeight);
            if (progress <= 0.002f) {
                return collapsed + reserve;
            }
            if (progress >= 0.998f) {
                return origHeight + reserve;
            }
            return Math.round(collapsed + (origHeight - collapsed) * progress) + reserve;
        } catch (Throwable ignored) {
            return origHeight;
        }
    }

    /**
     * Hook at entry of ChatMessageCell.drawMessageText(Canvas) (f1).
     */
    public static void beforeDrawMessageText(Object cellObj, Canvas canvas) {
        activeTextSaveCount = -1;
        if (!(cellObj instanceof View) || canvas == null) return;
        View cell = (View) cellObj;
        try {
            Context ctx = cell.getContext();
            if (ctx == null) ctx = VortexGramPrefs.getAppContext();
            if (ctx == null || !VortexGramPrefs.isCollapseLongPostsEnabled(ctx)) {
                clearButtonState(cell, false);
                return;
            }
            Object msgObj = callGetMessageObject(cell);
            if (msgObj == null) {
                clearButtonState(cell, false);
                return;
            }
            ArrayList<?> blocks = getMessageBlocks(msgObj);
            if (blocks == null || blocks.isEmpty()) {
                clearButtonState(cell, false);
                return;
            }
            int threshold = VortexGramPrefs.getCollapseLongPostsLines(ctx);
            float density = ctx.getResources().getDisplayMetrics().density;
            BlockMetrics m = measureBlocks(blocks, threshold, density);
            if (!m.eligible) {
                clearButtonState(cell, false);
                return;
            }
            String key = buildPostKey(msgObj, false);
            boolean expanded = isExpanded(key);
            float progress = getVisualProgress(key, expanded, cell);
            int visibleH = computeVisibleHeight(m, expanded, progress);
            boolean particlesCollapsing = isParticlesCollapsing(key);
            if (particlesCollapsing || !expanded || progress < 0.995f) {
                int textY = callGetInt(cell, "getTextY", 0);
                int clipH = particlesCollapsing ? m.collapsedHeight : visibleH;
                int clipBottom = textY + clipH + Math.round(2f * density);
                activeTextSaveCount = canvas.save();
                canvas.clipRect(-10000, -10000, cell.getWidth() + 10000, clipBottom);
            }
        } catch (Throwable ignored) {
            activeTextSaveCount = -1;
        }
    }

    /**
     * Hook before early return-void of ChatMessageCell.drawMessageText(Canvas) (f1): restore clip only.
     */
    public static void restoreMessageTextClip(Object cellObj, Canvas canvas) {
        int save = activeTextSaveCount;
        activeTextSaveCount = -1;
        if (save >= 0 && canvas != null) {
            try {
                canvas.restoreToCount(save);
            } catch (Throwable ignored) {
            }
        }
    }

    /**
     * Hook before early return-void of ChatMessageCell.drawCaptionLayout (Q0): restore clip only.
     */
    public static void restoreCaptionClip(Object cellObj, Canvas canvas, Object captionLayout, boolean p3, boolean p4, float alpha) {
        int save = activeCaptionSaveCount;
        activeCaptionSaveCount = -1;
        if (save >= 0 && canvas != null) {
            try {
                canvas.restoreToCount(save);
            } catch (Throwable ignored) {
            }
        }
    }

    /**
     * Hook right before return-void of ChatMessageCell.drawMessageText(Canvas) (f1).
     */
    public static void afterDrawMessageText(Object cellObj, Canvas canvas) {
        int save = activeTextSaveCount;
        activeTextSaveCount = -1;
        try {
            if (save >= 0 && canvas != null) {
                canvas.restoreToCount(save);
            }
            if (!(cellObj instanceof View) || canvas == null) return;
            View cell = (View) cellObj;
            Context ctx = cell.getContext();
            if (ctx == null) ctx = VortexGramPrefs.getAppContext();
            if (ctx == null || !VortexGramPrefs.isCollapseLongPostsEnabled(ctx)) return;
            Object msgObj = callGetMessageObject(cell);
            if (msgObj == null) return;
            ArrayList<?> blocks = getMessageBlocks(msgObj);
            if (blocks == null || blocks.isEmpty()) return;
            int threshold = VortexGramPrefs.getCollapseLongPostsLines(ctx);
            float density = ctx.getResources().getDisplayMetrics().density;
            BlockMetrics m = measureBlocks(blocks, threshold, density);
            if (!m.eligible) return;

            String key = buildPostKey(msgObj, false);
            boolean expanded = isExpanded(key);
            float progress = getVisualProgress(key, expanded, cell);
            int textX = callGetInt(cell, "getTextX", 0);
            int textY = callGetInt(cell, "getTextY", 0);
            int visibleH = computeVisibleHeight(m, expanded, progress);
            drawFadeAndButton(cell, ctx, canvas, msgObj, key, false, expanded, progress, textX, textY, visibleH, m, 1.0f);
        } catch (Throwable ignored) {
        }
    }

    /**
     * Hook at entry of ChatMessageCell.drawCaptionLayout(Canvas, TextLayoutBlocks, boolean, boolean, float) (Q0).
     */
    public static void beforeDrawCaption(Object cellObj, Canvas canvas, Object captionLayout, boolean p3, boolean p4, float alpha) {
        activeCaptionSaveCount = -1;
        if (!(cellObj instanceof View) || canvas == null || captionLayout == null) return;
        View cell = (View) cellObj;
        try {
            Object currentCaption = callGetCaptionLayout(cell);
            if (currentCaption != captionLayout) return;
            Context ctx = cell.getContext();
            if (ctx == null) ctx = VortexGramPrefs.getAppContext();
            if (ctx == null || !VortexGramPrefs.isCollapseLongPostsEnabled(ctx)) {
                clearButtonState(cell, true);
                return;
            }
            ArrayList<?> blocks = getCaptionBlocks(captionLayout);
            if (blocks == null || blocks.isEmpty()) {
                clearButtonState(cell, true);
                return;
            }
            Object msgObj = getCaptionOwner(captionLayout, blocks);
            if (msgObj == null) msgObj = callGetMessageObject(cell);
            if (msgObj == null) {
                clearButtonState(cell, true);
                return;
            }
            int threshold = VortexGramPrefs.getCollapseLongPostsLines(ctx);
            float density = ctx.getResources().getDisplayMetrics().density;
            BlockMetrics m = measureBlocks(blocks, threshold, density);
            if (!m.eligible) {
                clearButtonState(cell, true);
                return;
            }
            String key = buildPostKey(msgObj, true);
            boolean expanded = isExpanded(key);
            float progress = getVisualProgress(key, expanded, cell);
            int visibleH = computeVisibleHeight(m, expanded, progress);
            boolean particlesCollapsing = isParticlesCollapsing(key);
            if (particlesCollapsing || !expanded || progress < 0.995f) {
                int capY = Math.round(callGetFloat(cell, "getCaptionY", 0f));
                int clipH = particlesCollapsing ? m.collapsedHeight : visibleH;
                int clipBottom = capY + clipH + Math.round(2f * density);
                activeCaptionSaveCount = canvas.save();
                canvas.clipRect(-10000, -10000, cell.getWidth() + 10000, clipBottom);
            }
        } catch (Throwable ignored) {
            activeCaptionSaveCount = -1;
        }
    }

    /**
     * Hook right before return-void of ChatMessageCell.drawCaptionLayout(Canvas, TextLayoutBlocks, boolean, boolean, float) (Q0).
     */
    public static void afterDrawCaption(Object cellObj, Canvas canvas, Object captionLayout, boolean p3, boolean p4, float alpha) {
        int save = activeCaptionSaveCount;
        activeCaptionSaveCount = -1;
        try {
            if (save >= 0 && canvas != null) {
                canvas.restoreToCount(save);
            }
            if (!(cellObj instanceof View) || canvas == null || captionLayout == null) return;
            View cell = (View) cellObj;
            Object currentCaption = callGetCaptionLayout(cell);
            if (currentCaption != captionLayout) return;
            Context ctx = cell.getContext();
            if (ctx == null) ctx = VortexGramPrefs.getAppContext();
            if (ctx == null || !VortexGramPrefs.isCollapseLongPostsEnabled(ctx)) return;
            ArrayList<?> blocks = getCaptionBlocks(captionLayout);
            if (blocks == null || blocks.isEmpty()) return;
            Object msgObj = getCaptionOwner(captionLayout, blocks);
            if (msgObj == null) msgObj = callGetMessageObject(cell);
            if (msgObj == null) return;
            int threshold = VortexGramPrefs.getCollapseLongPostsLines(ctx);
            float density = ctx.getResources().getDisplayMetrics().density;
            BlockMetrics m = measureBlocks(blocks, threshold, density);
            if (!m.eligible) return;

            String key = buildPostKey(msgObj, true);
            boolean expanded = isExpanded(key);
            float progress = getVisualProgress(key, expanded, cell);
            int capX = Math.round(callGetFloat(cell, "getCaptionX", 0f));
            int capY = Math.round(callGetFloat(cell, "getCaptionY", 0f));
            int visibleH = computeVisibleHeight(m, expanded, progress);
            drawFadeAndButton(cell, ctx, canvas, msgObj, key, true, expanded, progress, capX, capY, visibleH, m, alpha);
        } catch (Throwable ignored) {
        }
    }

    private static void drawFadeAndButton(
        View cell,
        Context ctx,
        Canvas canvas,
        Object msgObj,
        String postKey,
        boolean isCaption,
        boolean expanded,
        float progress,
        int contentX,
        int contentY,
        int visibleHeight,
        BlockMetrics metrics,
        float alpha
    ) {
        float density = ctx.getResources().getDisplayMetrics().density;
        float clampedAlpha = Math.max(0f, Math.min(1f, alpha));
        if (clampedAlpha <= 0.01f) return;

        int maxLayoutWidth = metrics.maxLayoutWidth;
        int bgLeft = callGetInt(cell, "getBackgroundDrawableLeft", 0);
        int bgRight = callGetInt(cell, "getBackgroundDrawableRight", cell.getWidth());
        int minExpectedW = Math.max(Math.round(40f * density), maxLayoutWidth);
        if (bgRight - bgLeft < minExpectedW && maxLayoutWidth > 0) {
            // Multi-column media album: single photo cell bgRight is narrower than full caption width
            bgLeft = Math.max(0, contentX - Math.round(10f * density));
            bgRight = contentX + maxLayoutWidth + Math.round(10f * density);
        } else if (bgRight <= bgLeft + Math.round(40f * density)) {
            bgLeft = Math.max(0, contentX - Math.round(10f * density));
            bgRight = Math.min(cell.getWidth(), bgLeft + Math.round(240f * density));
        }

        boolean isOut = isMessageOut(msgObj);
        boolean dark = VortexGramHooks.isTelegramThemeDark(ctx);

        float btnTop = contentY + visibleHeight + 4f * density;
        float btnH = 28f * density;
        float btnBottom = btnTop + btnH;
        float horizInset = 11f * density;
        float btnLeft = bgLeft + horizInset;
        float btnRight = bgRight - horizInset;
        if (btnRight <= btnLeft + 60f * density) {
            btnLeft = bgLeft + 8f * density;
            btnRight = bgRight - 8f * density;
        }

        int fallbackBubble = dark
            ? (isOut ? 0xFF2B5278 : 0xFF182533)
            : (isOut ? 0xFFEFFFDE : 0xFFFFFFFF);
        int bubbleColor = VortexGramHooks.getTelegramThemeColor(
            ctx, isOut ? "chat_outBubble" : "chat_inBubble", fallbackBubble
        );

        // 1. Smooth 3-stop vertical gradient fade over bottom of collapsed text
        boolean particlesCollapsing = isParticlesCollapsing(postKey);
        int textVisH = particlesCollapsing ? metrics.collapsedHeight : visibleHeight;
        float fadeStrength = particlesCollapsing
            ? clampedAlpha
            : (clampedAlpha * Math.max(0f, Math.min(1f, 1f - progress)));
        if (fadeStrength > 0.01f) {
            int rgb = bubbleColor & 0x00FFFFFF;
            float fadeH = Math.min(44f * density, Math.max(24f * density, textVisH * 0.45f));
            float gradBottom = contentY + textVisH + 2f * density;
            float gradTop = gradBottom - fadeH;
            if (btnRight > btnLeft) {
                int c0 = rgb;
                int c1 = (Math.round(188 * fadeStrength) << 24) | rgb;
                int c2 = (Math.round(255 * fadeStrength) << 24) | rgb;
                gradientPaint.setShader(new LinearGradient(
                    0f, gradTop, 0f, gradBottom,
                    new int[]{c0, c1, c2},
                    new float[]{0f, 0.58f, 1f},
                    Shader.TileMode.CLAMP
                ));
                canvas.drawRect(btnLeft, gradTop, btnRight, gradBottom, gradientPaint);
                gradientPaint.setShader(null);
            }
        }

        // 2. Native Telegram-style "Show more" / "Collapse" button
        int accentFallback = dark ? 0xFF64B5F6 : 0xFF168ACD;
        int accentColor = VortexGramHooks.getTelegramThemeColor(
            ctx, isOut ? "chat_messageLinkOut" : "chat_messageLinkIn", accentFallback
        );
        int accentRgb = accentColor & 0x00FFFFFF;

        // 1b. Particles mode expand: moving Telegram Spoiler-style sparkle wave riding the reveal edge
        if (isParticlesExpanding(postKey) && progress > 0.005f && progress < 0.995f && btnRight > btnLeft) {
            float edgeY = contentY + visibleHeight;
            float bandH = Math.min(54f * density, Math.max(24f * density, visibleHeight * 0.40f));
            float env = progress < 0.14f
                ? (progress / 0.14f)
                : (progress > 0.72f ? ((1f - progress) / 0.28f) : 1f);
            if (env > 0.01f) {
                float spanW = btnRight - btnLeft;
                int sparkleAltRgb = dark ? 0xFFFFFF : accentRgb;
                particlePaint.setStyle(Paint.Style.FILL);
                for (int i = 0; i < 64; i++) {
                    int h1 = (i * 1103515245 + 12345) & 0x7FFFFFFF;
                    int h2 = (h1 * 1103515245 + 12345) & 0x7FFFFFFF;
                    int h3 = (h2 * 1103515245 + 12345) & 0x7FFFFFFF;
                    float rx = (h1 % 1000) / 1000f;
                    float ry = (h2 % 1000) / 1000f;
                    float phase = ((h3 % 628) / 100f);
                    float drift = ((h3 >> 10) % 100) / 100f;
                    float px = btnLeft + rx * spanW;
                    float py = edgeY - ry * bandH - drift * progress * 12f * density;
                    if (py < contentY) continue;
                    float tw = 0.45f + 0.55f * (float) Math.sin(phase + progress * 11.5f);
                    float edgeFade = 1f - ry * 0.72f;
                    int pAlpha = Math.round(env * tw * edgeFade * clampedAlpha * ((i % 3 == 0) ? 210f : 145f));
                    if (pAlpha <= 4) continue;
                    int rgb = (i % 4 == 0) ? sparkleAltRgb : accentRgb;
                    particlePaint.setColor((pAlpha << 24) | rgb);
                    float rad = (1.0f + ((h2 >> 12) % 13) * 0.10f) * density;
                    canvas.drawCircle(px, py, rad, particlePaint);
                }
            }
        }

        CellButtons state = getOrCreateButtons(cell);
        boolean pressed;
        if (isCaption) {
            state.captionBtnRect.set(btnLeft, btnTop, btnRight, btnBottom);
            state.captionPostKey = postKey;
            state.captionActive = true;
            state.textActive = false;
            state.captionOriginX = contentX;
            state.captionOriginY = contentY;
            state.captionCollapsedH = metrics.collapsedHeight;
            state.captionFullH = metrics.fullHeight;
            pressed = state.captionPressed;
        } else {
            state.textBtnRect.set(btnLeft, btnTop, btnRight, btnBottom);
            state.textPostKey = postKey;
            state.textActive = true;
            state.captionActive = false;
            state.textOriginX = contentX;
            state.textOriginY = contentY;
            state.textCollapsedH = metrics.collapsedHeight;
            state.textFullH = metrics.fullHeight;
            pressed = state.textPressed;
        }

        int bgAlpha = Math.round((pressed ? 58 : 30) * clampedAlpha);
        buttonBgPaint.setColor((bgAlpha << 24) | accentRgb);
        drawRect.set(btnLeft, btnTop, btnRight, btnBottom);
        float radius = 8f * density;
        canvas.drawRoundRect(drawRect, radius, radius, buttonBgPaint);

        String label = VortexGramLocales.t(ctx, expanded ? "long_post_collapse" : "long_post_show_more");
        buttonTextPaint.setTextSize(13.5f * density);
        buttonTextPaint.setColor((Math.round(255 * clampedAlpha) << 24) | accentRgb);

        float textW = buttonTextPaint.measureText(label);
        float gap = 5f * density;
        float chevW = 9f * density;
        float chevH = 5f * density;
        float totalW = textW + gap + chevW;
        float centerX = (btnLeft + btnRight) * 0.5f;
        float startX = centerX - totalW * 0.5f;
        if (startX < btnLeft + 8f * density) {
            startX = btnLeft + 8f * density;
        }

        Paint.FontMetrics fm = buttonTextPaint.getFontMetrics();
        float centerY = (btnTop + btnBottom) * 0.5f;
        float baseline = centerY - (fm.ascent + fm.descent) * 0.5f;
        canvas.drawText(label, startX, baseline, buttonTextPaint);

        // Crisp vector chevron with smooth 0..180 deg rotation during expand/collapse
        float cx = startX + textW + gap + chevW * 0.5f;
        float halfW = chevW * 0.5f;
        float halfH = chevH * 0.5f;
        chevronPaint.setStrokeWidth(1.75f * density);
        chevronPaint.setColor((Math.round(255 * clampedAlpha) << 24) | accentRgb);
        chevronPath.reset();
        chevronPath.moveTo(cx - halfW, centerY - halfH * 0.85f);
        chevronPath.lineTo(cx, centerY + halfH * 0.85f);
        chevronPath.lineTo(cx + halfW, centerY - halfH * 0.85f);
        canvas.save();
        canvas.rotate(180f * progress, cx, centerY);
        canvas.drawPath(chevronPath, chevronPaint);
        canvas.restore();
    }

    /**
     * Dispatched from ChatMessageCell.onTouchEvent(MotionEvent)Z.
     */
    public static boolean onTouchEvent(View cell, MotionEvent ev) {
        if (cell == null || ev == null) return false;
        try {
            Context ctx = cell.getContext();
            if (ctx == null || !VortexGramPrefs.isCollapseLongPostsEnabled(ctx)) return false;
            float density = ctx.getResources().getDisplayMetrics().density;
            float downSlop = 10f * density;
            float moveSlop = 18f * density;
            float x = ev.getX();
            float y = ev.getY();
            int action = ev.getActionMasked();

            CellButtons state = cellButtonsMap.get(cell);
            if (state != null && (state.textActive || state.captionActive)) {
                if (handleCellButtons(cell, state, x, y, downSlop, moveSlop, action)) {
                    return true;
                }
            }

            // Multi-column media albums (GroupedMessages): the right-column cell receives
            // touches on the right half of the full-width caption button owned by the left cell.
            // Forward through parent coordinates to any visible sibling cell with an active button.
            ViewParent parent = cell.getParent();
            if (parent instanceof ViewGroup) {
                ViewGroup vg = (ViewGroup) parent;
                float parentX = x + cell.getLeft() + cell.getTranslationX();
                float parentY = y + cell.getTop() + cell.getTranslationY();
                int count = vg.getChildCount();
                for (int i = 0; i < count; i++) {
                    View sibling = vg.getChildAt(i);
                    if (sibling == null || sibling == cell || sibling.getVisibility() != View.VISIBLE) {
                        continue;
                    }
                    CellButtons sState = cellButtonsMap.get(sibling);
                    if (sState == null || (!sState.textActive && !sState.captionActive)) {
                        continue;
                    }
                    float sx = parentX - sibling.getLeft() - sibling.getTranslationX();
                    float sy = parentY - sibling.getTop() - sibling.getTranslationY();
                    if (handleCellButtons(sibling, sState, sx, sy, downSlop, moveSlop, action)) {
                        return true;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static boolean handleCellButtons(
        View targetCell,
        CellButtons state,
        float x,
        float y,
        float downSlop,
        float moveSlop,
        int action
    ) {
        if (state.textActive && handleSingleButtonTouch(targetCell, state, false, x, y, downSlop, moveSlop, action)) {
            return true;
        }
        if (state.captionActive && handleSingleButtonTouch(targetCell, state, true, x, y, downSlop, moveSlop, action)) {
            return true;
        }
        return false;
    }

    private static boolean handleSingleButtonTouch(
        View cell,
        CellButtons state,
        boolean isCaption,
        float x,
        float y,
        float downSlop,
        float moveSlop,
        int action
    ) {
        RectF rect = isCaption ? state.captionBtnRect : state.textBtnRect;
        boolean pressed = isCaption ? state.captionPressed : state.textPressed;
        String key = isCaption ? state.captionPostKey : state.textPostKey;
        if (key == null) return false;

        boolean insideDown = x >= (rect.left - downSlop) && x <= (rect.right + downSlop)
            && y >= (rect.top - downSlop) && y <= (rect.bottom + downSlop);
        boolean insideMove = x >= (rect.left - moveSlop) && x <= (rect.right + moveSlop)
            && y >= (rect.top - moveSlop) && y <= (rect.bottom + moveSlop);

        if (action == MotionEvent.ACTION_DOWN) {
            if (insideDown) {
                setPressed(state, isCaption, true);
                if (isCaption) {
                    state.captionDownX = x;
                    state.captionDownY = y;
                } else {
                    state.textDownX = x;
                    state.textDownY = y;
                }
                cell.invalidate();
                return true;
            }
            return false;
        }
        if (!pressed) return false;

        if (action == MotionEvent.ACTION_MOVE) {
            float dx = Math.abs(x - (isCaption ? state.captionDownX : state.textDownX));
            float dy = Math.abs(y - (isCaption ? state.captionDownY : state.textDownY));
            if (!insideMove || dx > moveSlop * 1.5f || dy > moveSlop) {
                setPressed(state, isCaption, false);
                cell.invalidate();
                return false;
            }
            return true;
        }
        if (action == MotionEvent.ACTION_CANCEL) {
            setPressed(state, isCaption, false);
            cell.invalidate();
            return true;
        }
        if (action == MotionEvent.ACTION_UP) {
            setPressed(state, isCaption, false);
            cell.invalidate();
            if (insideMove) {
                boolean wasExpanded = isExpanded(key);
                boolean nowExpanded = !wasExpanded;
                int originY = isCaption ? state.captionOriginY : state.textOriginY;
                int collapsedH = isCaption ? state.captionCollapsedH : state.textCollapsedH;
                int fullH = isCaption ? state.captionFullH : state.textFullH;
                Context ctx = cell.getContext();
                cell.playSoundEffect(SoundEffectConstants.CLICK);
                if (!nowExpanded && ctx != null && VortexGramPrefs.getCollapseLongPostsAnim(ctx) == VortexGramPrefs.LONG_POST_ANIM_PARTICLES) {
                    final boolean[] started = new boolean[]{false};
                    final View[] thanosHolder = new View[1];
                    Runnable launchCollapse = () -> {
                        if (started[0]) return;
                        started[0] = true;
                        toggleExpanded(key);
                        startSmoothToggleAnimation(cell, key, false, originY, collapsedH, fullH, 55L, thanosHolder[0]);
                        // Immediately clip hidden text on the exact frame ThanosEffect takes over
                        cell.invalidate();
                    };
                    Runnable onThanosFirstFrame = () -> {
                        if (Looper.myLooper() == Looper.getMainLooper()) {
                            launchCollapse.run();
                        } else {
                            cell.post(launchCollapse);
                        }
                    };
                    View launchedView = fireNativeThanosForCollapse(cell, state, isCaption, onThanosFirstFrame);
                    thanosHolder[0] = launchedView;
                    if (launchedView != null) {
                        cell.postDelayed(launchCollapse, 100L);
                    } else {
                        launchCollapse.run();
                    }
                } else {
                    toggleExpanded(key);
                    startSmoothToggleAnimation(cell, key, nowExpanded, originY, collapsedH, fullH, 0L, null);
                }
            }
            return true;
        }
        return false;
    }

    private static void setPressed(CellButtons state, boolean isCaption, boolean pressed) {
        if (isCaption) {
            state.captionPressed = pressed;
        } else {
            state.textPressed = pressed;
        }
    }

    private static boolean ensureThanosReady(Context ctx) {
        if (thanosInitAttempted) return thanosReady;
        thanosInitAttempted = true;
        if (thanosEffectClassName == null || thanosSupportsMethodName == null
            || thanosDrawingThreadFieldName == null || thanosFrameCbFieldName == null
            || thanosToSetFieldName == null || thanosAnimateBitmapMethodName == null
            || thanosToSetClassName == null) {
            return false;
        }
        try {
            ClassLoader cl = ctx != null ? ctx.getClassLoader() : VortexGramLongPosts.class.getClassLoader();
            Class<?> thanosCls = Class.forName(thanosEffectClassName, false, cl);
            Class<?> toSetCls = Class.forName(thanosToSetClassName, false, cl);

            Constructor<?> tCtor = thanosCls.getDeclaredConstructor(Context.class, Runnable.class);
            tCtor.setAccessible(true);
            Method tSupports = thanosCls.getDeclaredMethod(thanosSupportsMethodName);
            tSupports.setAccessible(true);
            Field dtField = thanosCls.getDeclaredField(thanosDrawingThreadFieldName);
            dtField.setAccessible(true);
            Field cbField = thanosCls.getDeclaredField(thanosFrameCbFieldName);
            cbField.setAccessible(true);
            Field toSetField = thanosCls.getDeclaredField(thanosToSetFieldName);
            toSetField.setAccessible(true);

            Class<?> dtCls = dtField.getType();
            Method animateM = dtCls.getDeclaredMethod(
                thanosAnimateBitmapMethodName, Matrix.class, Bitmap.class, Runnable.class, Runnable.class
            );
            animateM.setAccessible(true);

            Constructor<?> toSetCtor = toSetCls.getDeclaredConstructor(
                Matrix.class, Bitmap.class, Runnable.class, Runnable.class
            );
            toSetCtor.setAccessible(true);

            cachedThanosCtor = tCtor;
            cachedThanosSupports = tSupports;
            cachedThanosDtField = dtField;
            cachedThanosCbField = cbField;
            cachedThanosToSetField = toSetField;
            cachedThanosAnimateBitmap = animateM;
            cachedToSetCtor = toSetCtor;
            thanosReady = true;
            return true;
        } catch (Throwable t) {
            if (ctx != null) {
                VortexGramLogManager.i(ctx, "LongPosts ThanosEffect init failed: " + t.getClass().getSimpleName() + ": " + t.getMessage());
            }
            return false;
        }
    }

    private static View fireNativeThanosForCollapse(View cell, CellButtons state, boolean isCaption, Runnable onStart) {
        try {
            Context ctx = cell.getContext();
            if (ctx == null || !ensureThanosReady(ctx)) return null;
            Object supported = cachedThanosSupports.invoke(null);
            if (!(supported instanceof Boolean) || !((Boolean) supported)) return null;

            ViewParent p1 = cell.getParent();
            if (!(p1 instanceof ViewGroup)) return null;
            ViewGroup parentRv = (ViewGroup) p1;
            ViewParent p2 = parentRv.getParent();
            if (!(p2 instanceof ViewGroup)) return null;
            final ViewGroup container = (ViewGroup) p2;

            float density = ctx.getResources().getDisplayMetrics().density;
            int originX = isCaption ? state.captionOriginX : state.textOriginX;
            int originY = isCaption ? state.captionOriginY : state.textOriginY;
            int collapsedH = isCaption ? state.captionCollapsedH : state.textCollapsedH;
            int fullH = isCaption ? state.captionFullH : state.textFullH;
            RectF btnRect = isCaption ? state.captionBtnRect : state.textBtnRect;

            // Shatter the actual visible disappearing text lines into Telegram GPU dust
            ArrayList<?> blocks = null;
            if (isCaption) {
                Object capLayout = callGetCaptionLayout(cell);
                if (capLayout != null) blocks = getCaptionBlocks(capLayout);
            } else {
                Object msgObj = callGetMessageObject(cell);
                if (msgObj != null) blocks = getMessageBlocks(msgObj);
            }
            if (blocks == null || blocks.isEmpty() || fullH <= collapsedH) return null;

            float sliceLeft = btnRect.left;
            int sliceW = Math.round(btnRect.right - btnRect.left);
            int rawTop = originY + collapsedH;
            int rawBottom = originY + fullH;
            int visTop = Math.max(rawTop, -cell.getTop());
            int visBottom = Math.min(rawBottom, parentRv.getHeight() - cell.getTop());
            int maxH = Math.round(240f * density);
            if (visBottom - visTop > maxH) {
                visTop = visBottom - maxH;
            }
            float sliceTop = visTop;
            int sliceH = visBottom - visTop;
            if (sliceW < 16 || sliceH < 16) return null;

            Bitmap bmp = Bitmap.createBitmap(sliceW, sliceH, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(bmp);
            c.save();
            c.translate(-sliceLeft, -sliceTop);
            int yCursor = originY;
            for (int i = 0; i < blocks.size(); i++) {
                Object block = blocks.get(i);
                if (block == null) continue;
                StaticLayout sl = getBlockLayout(block);
                int padTop = getBlockInt(block, true);
                int padBottom = getBlockInt(block, false);
                int bh = getBlockHeight(block, sl);
                if (sl != null) {
                    int bTop = yCursor + padTop;
                    int bBot = bTop + bh;
                    if (bBot > visTop && bTop < visBottom) {
                        c.save();
                        c.translate(originX, bTop);
                        sl.draw(c);
                        c.restore();
                    }
                }
                yCursor += padTop + bh + padBottom;
            }
            c.restore();

            // Soft top/bottom alpha feather so dissolving ink blends cleanly inside the closing bubble
            Paint maskPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            maskPaint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
            float topStop = Math.min(0.22f, (20f * density) / sliceH);
            float botStop = Math.max(topStop + 0.15f, 1f - Math.min(0.35f, (36f * density) / sliceH));
            maskPaint.setShader(new LinearGradient(
                0f, 0f, 0f, sliceH,
                new int[]{0x00000000, 0xFF000000, 0xFF000000, 0x00000000},
                new float[]{0f, topStop, botStop, 1f},
                Shader.TileMode.CLAMP
            ));
            c.drawRect(0f, 0f, sliceW, sliceH, maskPaint);

            int[] cellLoc = new int[2];
            int[] containerLoc = new int[2];
            cell.getLocationInWindow(cellLoc);
            container.getLocationInWindow(containerLoc);
            float offsetX = (cellLoc[0] - containerLoc[0]) + sliceLeft;
            float offsetY = (cellLoc[1] - containerLoc[1]) + sliceTop;

            Matrix matrix = new Matrix();
            matrix.postScale((float) sliceW, (float) sliceH);
            matrix.postTranslate(offsetX, offsetY);

            View thanosView = activeThanosOverlays.get(container);
            if (thanosView != null && thanosView.getParent() == container) {
                thanosView.setTranslationY(0f);
                thanosView.setAlpha(1f);
                thanosView.setClipBounds(null);
            }
            if (thanosView == null || thanosView.getParent() != container) {
                final View[] holder = new View[1];
                Runnable whenDone = () -> {
                    View tv = holder[0];
                    if (tv != null) {
                        if (activeThanosOverlays.get(container) == tv) {
                            activeThanosOverlays.remove(container);
                        }
                        if (tv.getParent() instanceof ViewGroup) {
                            ((ViewGroup) tv.getParent()).removeView(tv);
                        }
                    }
                };
                thanosView = (View) cachedThanosCtor.newInstance(ctx, whenDone);
                holder[0] = thanosView;
                thanosView.setClickable(false);
                thanosView.setFocusable(false);
                int rvIndex = container.indexOfChild(parentRv);
                int insertIdx = rvIndex >= 0 ? rvIndex + 1 : container.getChildCount();
                container.addView(
                    thanosView,
                    insertIdx,
                    new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                );
                activeThanosOverlays.put(container, thanosView);
            }

            Object dt = cachedThanosDtField.get(thanosView);
            if (dt != null) {
                cachedThanosAnimateBitmap.invoke(dt, matrix, bmp, onStart, null);
                Object cb = cachedThanosCbField.get(thanosView);
                if (cb instanceof Choreographer.FrameCallback) {
                    Choreographer.getInstance().postFrameCallback((Choreographer.FrameCallback) cb);
                }
            } else {
                Object toSetList = cachedThanosToSetField.get(thanosView);
                if (toSetList instanceof ArrayList) {
                    Object toSet = cachedToSetCtor.newInstance(matrix, bmp, onStart, null);
                    @SuppressWarnings("unchecked")
                    ArrayList<Object> list = (ArrayList<Object>) toSetList;
                    list.add(toSet);
                }
            }
            if (!loggedThanosOnce) {
                loggedThanosOnce = true;
                VortexGramLogManager.i(ctx, "LongPosts native ThanosEffect active (" + sliceW + "x" + sliceH + ", collapse)");
            }
            return thanosView;
        } catch (Throwable t) {
            Context ctx = cell.getContext();
            if (ctx != null) {
                VortexGramLogManager.i(ctx, "LongPosts ThanosEffect trigger error: " + t.getClass().getSimpleName() + ": " + t.getMessage());
            }
            return null;
        }
    }

    private static int computeButtonReservePx(float density, boolean shortLastLine) {
        // Button is 28dp tall (at +4dp..+32dp). When Telegram places time on the same line
        // as a short last line, reserve 50dp so time sits cleanly below the button.
        return Math.round((shortLastLine ? 50f : 36f) * density);
    }

    private static BlockMetrics measureBlocks(ArrayList<?> blocks, int threshold, float density) {
        BlockMetrics out = new BlockMetrics();
        int lineCount = 0;
        int collapsedH = 0;
        int fullH = 0;
        boolean reachedCutoff = false;
        StaticLayout lastLayout = null;

        int size = blocks.size();
        for (int i = 0; i < size; i++) {
            Object block = blocks.get(i);
            if (block == null) continue;
            StaticLayout sl = getBlockLayout(block);
            int padTop = getBlockInt(block, true);
            int padBottom = getBlockInt(block, false);
            int bh = getBlockHeight(block, sl);
            int blockTotal = padTop + bh + padBottom;
            fullH += blockTotal;

            if (sl == null) {
                if (!reachedCutoff) collapsedH += blockTotal;
                continue;
            }
            lastLayout = sl;
            int slW = sl.getWidth();
            if (slW > out.maxLayoutWidth) out.maxLayoutWidth = slW;
            int slLines = sl.getLineCount();
            if (!reachedCutoff) {
                if (lineCount + slLines <= threshold) {
                    collapsedH += blockTotal;
                } else {
                    int remain = threshold - lineCount;
                    if (remain > 0) {
                        int cutIdx = Math.min(slLines - 1, remain - 1);
                        collapsedH += padTop + sl.getLineBottom(cutIdx);
                    }
                    reachedCutoff = true;
                }
            }
            lineCount += slLines;
        }

        out.totalLines = lineCount;
        out.collapsedHeight = collapsedH;
        out.fullHeight = fullH;
        out.eligible = lineCount > (threshold + MIN_EXTRA_LINES_TO_COLLAPSE) && collapsedH > 0;
        if (lastLayout != null && lastLayout.getLineCount() > 0) {
            int lastIdx = lastLayout.getLineCount() - 1;
            float lastW = lastLayout.getLineWidth(lastIdx);
            float availW = lastLayout.getWidth();
            out.shortLastLine = availW > 0f && lastW < (availW - 96f * density);
        }
        return out;
    }

    private static String buildPostKey(Object msgObj, boolean isCaption) {
        long dialogId = 0L;
        int msgId = 0;
        try {
            Object owner = getMessageOwner(msgObj);
            if (owner != null) {
                Field idF = owner.getClass().getField("id");
                msgId = idF.getInt(owner);
                try {
                    Field dF = owner.getClass().getField("dialog_id");
                    dialogId = dF.getLong(owner);
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable ignored) {
        }
        if (msgId == 0) {
            msgId = System.identityHashCode(msgObj);
        }
        return dialogId + ":" + msgId + (isCaption ? ":c" : ":t");
    }

    private static boolean isMessageOut(Object msgObj) {
        if (msgObj == null) return false;
        // 1. Prefer Telegram's native MessageObject.isOutOwner() (handles Saved Messages, channels, forwards)
        try {
            if (msgIsOutOwnerMethodName != null) {
                Method m = cachedMsgIsOutOwnerMethod;
                if (m == null) {
                    m = msgObj.getClass().getMethod(msgIsOutOwnerMethodName);
                    m.setAccessible(true);
                    cachedMsgIsOutOwnerMethod = m;
                }
                Object res = m.invoke(msgObj);
                if (res instanceof Boolean) return (Boolean) res;
            }
        } catch (Throwable ignored) {
        }
        // 2. Fallback to TLRPC$Message.out
        try {
            Object owner = getMessageOwner(msgObj);
            if (owner != null) {
                Field outF = owner.getClass().getField("out");
                return outF.getBoolean(owner);
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static synchronized boolean isExpanded(String key) {
        Boolean v = expandedPosts.get(key);
        return v != null && v;
    }

    private static synchronized void toggleExpanded(String key) {
        Boolean v = expandedPosts.get(key);
        if (v != null && v) {
            expandedPosts.remove(key);
        } else {
            expandedPosts.put(key, Boolean.TRUE);
        }
    }

    private static CellButtons getOrCreateButtons(View cell) {
        CellButtons b = cellButtonsMap.get(cell);
        if (b == null) {
            b = new CellButtons();
            cellButtonsMap.put(cell, b);
        }
        return b;
    }

    private static void clearButtonState(View cell, boolean isCaption) {
        CellButtons b = cellButtonsMap.get(cell);
        if (b == null) return;
        if (isCaption) {
            b.captionActive = false;
            b.captionPressed = false;
            b.captionPostKey = null;
        } else {
            b.textActive = false;
            b.textPressed = false;
            b.textPostKey = null;
        }
    }

    private static ArrayList<?> getMessageBlocks(Object msgObj) {
        if (msgBlocksFieldName == null) return null;
        try {
            Field f = cachedMsgBlocksField;
            if (f == null) {
                f = findField(msgObj.getClass(), msgBlocksFieldName);
                cachedMsgBlocksField = f;
            }
            if (f == null) return null;
            Object val = f.get(msgObj);
            return (val instanceof ArrayList) ? (ArrayList<?>) val : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static ArrayList<?> getCaptionBlocks(Object captionLayout) {
        if (captionBlocksFieldName == null) return null;
        try {
            Field f = cachedCaptionBlocksField;
            if (f == null) {
                f = findField(captionLayout.getClass(), captionBlocksFieldName);
                cachedCaptionBlocksField = f;
            }
            if (f == null) return null;
            Object val = f.get(captionLayout);
            return (val instanceof ArrayList) ? (ArrayList<?>) val : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Object getMessageOwner(Object msgObj) {
        try {
            Field f = cachedMsgOwnerField;
            if (f == null) {
                Class<?> c = msgObj.getClass();
                while (c != null && c != Object.class) {
                    for (Field cand : c.getDeclaredFields()) {
                        if ("org.telegram.tgnet.TLRPC$Message".equals(cand.getType().getName())) {
                            cand.setAccessible(true);
                            f = cand;
                            break;
                        }
                    }
                    if (f != null) break;
                    c = c.getSuperclass();
                }
                cachedMsgOwnerField = f;
            }
            return f != null ? f.get(msgObj) : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static StaticLayout getBlockLayout(Object block) {
        if (blockLayoutFieldName == null) return null;
        try {
            Field f = cachedBlockLayoutField;
            if (f == null) {
                f = findField(block.getClass(), blockLayoutFieldName);
                cachedBlockLayoutField = f;
            }
            if (f == null) return null;
            Object val = f.get(block);
            return (val instanceof StaticLayout) ? (StaticLayout) val : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static int getBlockInt(Object block, boolean top) {
        String name = top ? blockPadTopFieldName : blockPadBottomFieldName;
        if (name == null) return 0;
        try {
            Field f = top ? cachedBlockPadTopField : cachedBlockPadBottomField;
            if (f == null) {
                f = findField(block.getClass(), name);
                if (top) cachedBlockPadTopField = f; else cachedBlockPadBottomField = f;
            }
            return f != null ? f.getInt(block) : 0;
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private static int getBlockHeight(Object block, StaticLayout sl) {
        if (blockHeightFieldName != null) {
            try {
                Field f = cachedBlockHeightField;
                if (f == null) {
                    f = findField(block.getClass(), blockHeightFieldName);
                    cachedBlockHeightField = f;
                }
                if (f != null) {
                    int h = f.getInt(block);
                    if (h > 0) return h;
                }
            } catch (Throwable ignored) {
            }
        }
        return sl != null ? sl.getHeight() : 0;
    }

    private static Object getBlockMessageObject(Object block) {
        if (block == null || blockMsgFieldName == null) return null;
        try {
            Field f = cachedBlockMsgField;
            if (f == null) {
                f = findField(block.getClass(), blockMsgFieldName);
                cachedBlockMsgField = f;
            }
            return f != null ? f.get(block) : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Object callGetMessageObject(View cell) {
        try {
            Method m = cachedGetMessageObject;
            if (m == null) {
                m = cell.getClass().getMethod("getMessageObject");
                cachedGetMessageObject = m;
            }
            return m.invoke(cell);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Object callGetCaptionLayout(View cell) {
        try {
            Method m = cachedGetCaptionLayout;
            if (m == null) {
                m = cell.getClass().getMethod("getCaptionLayout");
                cachedGetCaptionLayout = m;
            }
            return m.invoke(cell);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static int callGetInt(View cell, String name, int fallback) {
        try {
            Method m = null;
            if ("getTextX".equals(name)) {
                m = cachedGetTextX;
                if (m == null) { m = cell.getClass().getMethod(name); cachedGetTextX = m; }
            } else if ("getTextY".equals(name)) {
                m = cachedGetTextY;
                if (m == null) { m = cell.getClass().getMethod(name); cachedGetTextY = m; }
            } else if ("getBackgroundDrawableLeft".equals(name)) {
                m = cachedGetBgLeft;
                if (m == null) { m = cell.getClass().getMethod(name); cachedGetBgLeft = m; }
            } else if ("getBackgroundDrawableRight".equals(name)) {
                m = cachedGetBgRight;
                if (m == null) { m = cell.getClass().getMethod(name); cachedGetBgRight = m; }
            }
            if (m != null) {
                Object r = m.invoke(cell);
                if (r instanceof Integer) return (Integer) r;
            }
        } catch (Throwable ignored) {
        }
        return fallback;
    }

    private static float callGetFloat(View cell, String name, float fallback) {
        try {
            Method m = null;
            if ("getCaptionX".equals(name)) {
                m = cachedGetCaptionX;
                if (m == null) { m = cell.getClass().getMethod(name); cachedGetCaptionX = m; }
            } else if ("getCaptionY".equals(name)) {
                m = cachedGetCaptionY;
                if (m == null) { m = cell.getClass().getMethod(name); cachedGetCaptionY = m; }
            }
            if (m != null) {
                Object r = m.invoke(cell);
                if (r instanceof Float) return (Float) r;
            }
        } catch (Throwable ignored) {
        }
        return fallback;
    }

    private static Field findField(Class<?> cls, String name) {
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

    private static void logOnce(Context ctx, int threshold) {
        if (!loggedActive) {
            loggedActive = true;
            VortexGramLogManager.i(ctx, "Long posts collapse active (threshold=" + threshold + " lines)");
        }
    }
}
