package dev.vortexnode.vortexgram.extension;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;

import java.lang.ref.WeakReference;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Floating frosted-glass Recent Chats button & expandable bar for ChatActivity
 * (Stage 5.3 - One UI 8 + Telegram Liquid Glass aesthetic).
 *
 * Zero overhead when collapsed: ImageReceiver instances are created & attached
 * only while the bar is expanded and immediately detached/cleared on collapse.
 */
public final class VortexGramRecentChats {

    private static final String TAG = "[RecentChats] ";
    private static final int OVERLAY_TAG_KEY = 0x56475243; // "VGRC"
    private static final int MAX_STORED_HISTORY = 12;

    // -------------------------------------------------------------------------
    // R8 Metadata injected by ChatListAndFoldersProPatch
    // -------------------------------------------------------------------------
    private static volatile boolean metaParsed = false;
    private static volatile String chatActivityClass = "";
    private static volatile String chatDialogIdField = "";
    private static volatile String msgGetDialogsMethod = "";
    private static volatile String msgIsMutedMethod = "";
    private static volatile String msgGetUserMethod = "";
    private static volatile String msgGetChatMethod = "";
    private static volatile String imgSetForUserOrChat = "";
    private static volatile String imgDraw = "";
    private static volatile String imgSetCoords = "";
    private static volatile String imgAttach = "";
    private static volatile String imgDetach = "";
    private static volatile String imgClear = "";

    // Cached reflection handles
    private static volatile Field fChatDialogId;
    private static volatile Method mMsgGetDialogs;
    private static volatile Method mMsgIsMuted;
    private static volatile Method mMsgGetUser;
    private static volatile Method mMsgGetChat;
    private static volatile Class<?> cImageReceiver;
    private static volatile Constructor<?> ctorImageReceiver;
    private static volatile Method mImgSetForUserOrChat;
    private static volatile Method mImgDraw;
    private static volatile Method mImgSetCoords;
    private static volatile Method mImgAttach;
    private static volatile Method mImgDetach;
    private static volatile Method mImgClear;
    private static volatile Field fDlgId;
    private static volatile Field fDlgUnreadCount;
    private static volatile Field fDlgUnreadMark;
    private static volatile boolean imageReceiverResolved = false;

    // Telemetry counters
    private static final AtomicInteger attachCount = new AtomicInteger(0);
    private static final AtomicInteger expandCount = new AtomicInteger(0);
    private static final AtomicInteger switchCount = new AtomicInteger(0);
    private static final AtomicInteger dragSnapCount = new AtomicInteger(0);

    // Persistent in-memory recent history (most recent first)
    private static final LinkedList<Long> recentHistory = new LinkedList<>();
    private static volatile boolean historyLoaded = false;

    private static final int[] AVATAR_GRADIENTS_TOP = {
        0xFFE56555, 0xFFF28C48, 0xFF8E85EE, 0xFF76C84D,
        0xFF54C5C5, 0xFF549CDD, 0xFFEE7AAE
    };
    private static final int[] AVATAR_GRADIENTS_BOT = {
        0xFFCA483A, 0xFFDE6F2F, 0xFF6B62D6, 0xFF4EA62E,
        0xFF33A3A3, 0xFF367BC0, 0xFFD05288
    };

    private VortexGramRecentChats() {}

    /** Replaced at patch time by ChatListAndFoldersProPatch with 13 pipe-delimited R8 symbols. */
    private static String getRecentMeta() {
        return "";
    }

    private static void ensureMetaParsed() {
        if (metaParsed) return;
        synchronized (VortexGramRecentChats.class) {
            if (metaParsed) return;
            String raw = getRecentMeta();
            if (raw != null && !raw.isEmpty()) {
                String[] p = raw.split("\\|", -1);
                if (p.length >= 12) {
                    chatActivityClass = p[0];
                    chatDialogIdField = p[1];
                    msgGetDialogsMethod = p[2];
                    msgIsMutedMethod = p[3];
                    msgGetUserMethod = p[4];
                    msgGetChatMethod = p[5];
                    imgSetForUserOrChat = p[6];
                    imgDraw = p[7];
                    imgSetCoords = p[8];
                    imgAttach = p[9];
                    imgDetach = p[10];
                    imgClear = p[11];
                }
            }
            metaParsed = true;
        }
    }

    public static String getBridgeStatus() {
        return "rc=" + attachCount.get()
            + "/" + expandCount.get()
            + "/" + switchCount.get()
            + "/" + dragSnapCount.get();
    }

    // -------------------------------------------------------------------------
    // ChatActivity lifecycle hooks
    // -------------------------------------------------------------------------

    public static void onChatCreated(Object chatActivity, View fragmentView) {
        if (chatActivity == null || !(fragmentView instanceof FrameLayout)) return;
        ensureMetaParsed();
        try {
            Context ctx = fragmentView.getContext();
            if (ctx == null) return;
            long did = extractDialogId(chatActivity);
            if (did != 0L && !isEncryptedDialog(did) && !isSecretChatArgs(chatActivity)) {
                recordVisitedDialog(ctx, did);
            }
            if (!VortexGramPrefs.isRecentChatsBarEnabled(ctx)) return;
            if (isSecretChatArgs(chatActivity) || isEncryptedDialog(did)) return;
            attachOrUpdateOverlay((FrameLayout) fragmentView, chatActivity, did);
        } catch (Throwable t) {
            VortexGramLogManager.e(null, TAG + "onChatCreated err", t);
        }
    }

    public static void onChatResumed(Object chatActivity) {
        if (chatActivity == null) return;
        ensureMetaParsed();
        try {
            View fv = getFragmentView(chatActivity);
            if (!(fv instanceof FrameLayout)) return;
            Context ctx = fv.getContext();
            if (ctx == null) return;
            long did = extractDialogId(chatActivity);
            if (did != 0L && !isEncryptedDialog(did) && !isSecretChatArgs(chatActivity)) {
                recordVisitedDialog(ctx, did);
            }
            FrameLayout root = (FrameLayout) fv;
            Object existing = root.getTag(OVERLAY_TAG_KEY);
            boolean enabled = VortexGramPrefs.isRecentChatsBarEnabled(ctx)
                && !isSecretChatArgs(chatActivity) && !isEncryptedDialog(did);
            if (!enabled) {
                if (existing instanceof RecentChatsOverlay) {
                    ((RecentChatsOverlay) existing).collapseImmediate();
                    root.removeView((View) existing);
                    root.setTag(OVERLAY_TAG_KEY, null);
                }
                return;
            }
            if (existing instanceof RecentChatsOverlay) {
                ((RecentChatsOverlay) existing).onHostResumed(did);
            } else {
                attachOrUpdateOverlay(root, chatActivity, did);
            }
        } catch (Throwable t) {
            VortexGramLogManager.e(null, TAG + "onChatResumed err", t);
        }
    }

    private static void attachOrUpdateOverlay(FrameLayout root, Object chatActivity, long did) {
        Object existing = root.getTag(OVERLAY_TAG_KEY);
        if (existing instanceof RecentChatsOverlay) {
            ((RecentChatsOverlay) existing).onHostResumed(did);
            return;
        }
        RecentChatsOverlay overlay = new RecentChatsOverlay(root.getContext(), chatActivity, root, did);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        );
        overlay.setElevation(dp(root.getContext(), 10));
        root.addView(overlay, lp);
        root.setTag(OVERLAY_TAG_KEY, overlay);
        attachCount.incrementAndGet();
    }

    // -------------------------------------------------------------------------
    // Recent Dialog History (persistent + memory)
    // -------------------------------------------------------------------------

    private static void ensureHistoryLoaded(Context ctx) {
        if (historyLoaded) return;
        synchronized (recentHistory) {
            if (historyLoaded) return;
            recentHistory.clear();
            String saved = VortexGramPrefs.getRecentChatsHistory(ctx);
            if (saved != null && !saved.isEmpty()) {
                String[] parts = saved.split(",");
                for (String s : parts) {
                    try {
                        long v = Long.parseLong(s.trim());
                        if (v != 0L && !isEncryptedDialog(v) && !recentHistory.contains(v)) {
                            recentHistory.add(v);
                            if (recentHistory.size() >= MAX_STORED_HISTORY) break;
                        }
                    } catch (Throwable ignored) {}
                }
            }
            historyLoaded = true;
        }
    }

    private static void recordVisitedDialog(Context ctx, long dialogId) {
        if (dialogId == 0L || isEncryptedDialog(dialogId)) return;
        ensureHistoryLoaded(ctx);
        boolean changed;
        String serialized = null;
        synchronized (recentHistory) {
            if (!recentHistory.isEmpty() && recentHistory.getFirst() == dialogId) {
                changed = false;
            } else {
                recentHistory.remove(Long.valueOf(dialogId));
                recentHistory.addFirst(dialogId);
                while (recentHistory.size() > MAX_STORED_HISTORY) {
                    recentHistory.removeLast();
                }
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < recentHistory.size(); i++) {
                    if (i > 0) sb.append(',');
                    sb.append(recentHistory.get(i));
                }
                serialized = sb.toString();
                changed = true;
            }
        }
        if (changed && serialized != null) {
            VortexGramPrefs.setRecentChatsHistory(ctx, serialized);
        }
    }

    private static boolean isEncryptedDialog(long did) {
        // DialogObject.isEncryptedDialog: (did & 0x2000000000000000L) != 0
        return (did & 0x2000000000000000L) != 0L;
    }

    private static boolean isSecretChatArgs(Object chatActivity) {
        try {
            Field f = findFieldInHierarchy(chatActivity.getClass(), "arguments");
            if (f != null) {
                Object b = f.get(chatActivity);
                if (b instanceof Bundle) {
                    return ((Bundle) b).getInt("enc_id", 0) != 0;
                }
            }
        } catch (Throwable ignored) {}
        return false;
    }

    // -------------------------------------------------------------------------
    // Dialog Entry Resolution (Avatar + Unread + Title)
    // -------------------------------------------------------------------------

    private static final class RecentEntry {
        final long dialogId;
        final Object tlPeer; // TLRPC$User or TLRPC$Chat
        final String title;
        final boolean isSavedMessages;
        final int unreadCount;
        final boolean unreadMark;
        final boolean muted;

        RecentEntry(long dialogId, Object tlPeer, String title, boolean isSavedMessages,
                    int unreadCount, boolean unreadMark, boolean muted) {
            this.dialogId = dialogId;
            this.tlPeer = tlPeer;
            this.title = title;
            this.isSavedMessages = isSavedMessages;
            this.unreadCount = unreadCount;
            this.unreadMark = unreadMark;
            this.muted = muted;
        }

        boolean hasUnread() {
            return unreadCount > 0 || unreadMark;
        }
    }

    private static List<RecentEntry> resolveRecentEntries(Context ctx, Object chatActivity,
                                                          long currentDialogId, int maxCount) {
        ensureHistoryLoaded(ctx);
        List<RecentEntry> result = new ArrayList<>(maxCount);
        Object mc = getMessagesController(chatActivity);
        if (mc == null) return result;
        long selfId = getMyUserId(chatActivity);

        // Build fast lookup map of current dialogs for unread counts
        HashMap<Long, Object> dialogMap = new HashMap<>();
        ArrayList<?> mainDialogs = invokeGetDialogs(mc, 0);
        if (mainDialogs != null) {
            for (int i = 0; i < mainDialogs.size(); i++) {
                Object d = mainDialogs.get(i);
                long id = getDialogIdFromObj(d);
                if (id != 0L) dialogMap.put(id, d);
            }
        }
        ArrayList<?> archDialogs = invokeGetDialogs(mc, 1);
        if (archDialogs != null) {
            for (int i = 0; i < archDialogs.size(); i++) {
                Object d = archDialogs.get(i);
                long id = getDialogIdFromObj(d);
                if (id != 0L && !dialogMap.containsKey(id)) dialogMap.put(id, d);
            }
        }

        List<Long> candidates = new ArrayList<>(MAX_STORED_HISTORY + maxCount);
        synchronized (recentHistory) {
            candidates.addAll(recentHistory);
        }
        // Backfill from top main dialogs if history has fewer than maxCount items
        if (candidates.size() < maxCount + 1 && mainDialogs != null) {
            for (int i = 0; i < mainDialogs.size() && candidates.size() < maxCount + 4; i++) {
                Object d = mainDialogs.get(i);
                if (isDialogFolderObj(d)) continue;
                long id = getDialogIdFromObj(d);
                if (id != 0L && !isEncryptedDialog(id) && !candidates.contains(id)) {
                    candidates.add(id);
                }
            }
        }

        for (int i = 0; i < candidates.size() && result.size() < maxCount; i++) {
            long did = candidates.get(i);
            if (did == 0L || did == currentDialogId || isEncryptedDialog(did)) continue;
            Object peer = resolvePeerObject(mc, did);
            if (peer == null) continue;
            boolean isSaved = (selfId > 0L && did == selfId);
            String title = extractPeerTitle(peer, did);
            Object dlgObj = dialogMap.get(did);
            int uc = (dlgObj != null) ? getDialogUnreadCount(dlgObj) : 0;
            boolean um = (dlgObj != null) && getDialogUnreadMark(dlgObj);
            boolean muted = (uc > 0 || um) && invokeIsDialogMuted(mc, did);
            result.add(new RecentEntry(did, peer, title, isSaved, uc, um, muted));
        }
        return result;
    }

    private static boolean hasAnyRecentUnread(Context ctx, Object chatActivity, long currentDialogId) {
        int maxCount = VortexGramPrefs.getRecentChatsCount(ctx);
        List<RecentEntry> list = resolveRecentEntries(ctx, chatActivity, currentDialogId, maxCount);
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).hasUnread()) return true;
        }
        return false;
    }

    // -------------------------------------------------------------------------
    // Floating Frosted-Glass Overlay (One UI 8 + Telegram Liquid Glass)
    // -------------------------------------------------------------------------

    private static final class RecentChatsOverlay extends FrameLayout {
        private final WeakReference<Object> chatActivityRef;
        private final WeakReference<FrameLayout> hostRootRef;
        private long currentDialogId;

        private final View dismissScrim;
        private final CollapsedGlassButton collapsedBtn;
        private final ExpandedGlassPanel expandedPanel;

        private final Handler uiHandler = new Handler(Looper.getMainLooper());
        private final Runnable restoreAlphaRunnable;

        private boolean expanded = false;
        private int side; // 0 = right, 1 = left
        private float yFrac; // 0.0f .. 1.0f within safe vertical band
        private int topSafeY;
        private int bottomSafeY;
        private boolean positionInitialized = false;
        private boolean scrollListenerAttached = false;

        private final View.OnLayoutChangeListener hostLayoutListener;

        RecentChatsOverlay(Context ctx, Object chatActivity, FrameLayout hostRoot, long dialogId) {
            super(ctx);
            this.chatActivityRef = new WeakReference<>(chatActivity);
            this.hostRootRef = new WeakReference<>(hostRoot);
            this.currentDialogId = dialogId;
            this.side = VortexGramPrefs.getRecentChatsSide(ctx);
            this.yFrac = VortexGramPrefs.getRecentChatsYFrac(ctx);

            setClipChildren(false);
            setClipToPadding(false);

            // 1. Transparent dismiss scrim (only visible while expanded)
            dismissScrim = new View(ctx);
            dismissScrim.setVisibility(GONE);
            dismissScrim.setOnClickListener(v -> collapseAnimated());
            addView(dismissScrim, new LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            ));

            // 2. Collapsed circular frosted-glass chevron button (38dp)
            int btnPx = dp(ctx, 38);
            collapsedBtn = new CollapsedGlassButton(ctx);
            collapsedBtn.setElevation(dp(ctx, 5));
            collapsedBtn.setOutlineProvider(new ViewOutlineProvider() {
                @Override
                public void getOutline(View view, Outline outline) {
                    outline.setOval(0, 0, view.getWidth(), view.getHeight());
                }
            });
            collapsedBtn.setClipToOutline(false);
            collapsedBtn.setSide(side);
            collapsedBtn.setOnTouchListener(createDragTouchListener(ctx));
            addView(collapsedBtn, new LayoutParams(btnPx, btnPx, Gravity.TOP | Gravity.LEFT));

            // 3. Expanded horizontal frosted-glass panel (46dp height)
            expandedPanel = new ExpandedGlassPanel(ctx);
            expandedPanel.setVisibility(GONE);
            expandedPanel.setElevation(dp(ctx, 7));
            expandedPanel.setOnCloseListener(this::collapseAnimated);
            expandedPanel.setOnSelectChatListener(entry -> {
                collapseImmediate();
                switchToChat(entry.dialogId);
            });
            addView(expandedPanel, new LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(ctx, 46), Gravity.TOP | Gravity.LEFT
            ));

            restoreAlphaRunnable = () -> {
                if (!expanded && collapsedBtn.getVisibility() == VISIBLE) {
                    collapsedBtn.animate().alpha(1f).setDuration(260).start();
                }
            };

            hostLayoutListener = (v, l, t, r, b, ol, ot, or2, ob) -> {
                if (!expanded) {
                    recomputeSafeBoundsAndPosition(false);
                }
                if (!scrollListenerAttached) {
                    tryAttachScrollDimmer(hostRoot);
                }
            };
            hostRoot.addOnLayoutChangeListener(hostLayoutListener);

            post(() -> {
                recomputeSafeBoundsAndPosition(false);
                refreshUnreadDot();
                tryAttachScrollDimmer(hostRoot);
            });
        }

        void onHostResumed(long dialogId) {
            this.currentDialogId = dialogId;
            this.side = VortexGramPrefs.getRecentChatsSide(getContext());
            this.yFrac = VortexGramPrefs.getRecentChatsYFrac(getContext());
            collapsedBtn.setSide(side);
            collapsedBtn.refreshTheme();
            expandedPanel.refreshTheme();
            if (!expanded) {
                recomputeSafeBoundsAndPosition(false);
            }
            refreshUnreadDot();
        }

        private void refreshUnreadDot() {
            Object ca = chatActivityRef.get();
            if (ca == null) return;
            try {
                boolean hasUnread = hasAnyRecentUnread(getContext(), ca, currentDialogId);
                collapsedBtn.setHasUnread(hasUnread);
            } catch (Throwable ignored) {}
        }

        private void tryAttachScrollDimmer(FrameLayout hostRoot) {
            if (scrollListenerAttached || Build.VERSION.SDK_INT < 23) return;
            View listChild = findChatListChild(hostRoot);
            if (listChild != null) {
                scrollListenerAttached = true;
                listChild.setOnScrollChangeListener((v, sx, sy, osx, osy) -> {
                    if (expanded || collapsedBtn.getVisibility() != VISIBLE) return;
                    if (Math.abs(sy - osy) > 2) {
                        uiHandler.removeCallbacks(restoreAlphaRunnable);
                        if (collapsedBtn.getAlpha() > 0.55f) {
                            collapsedBtn.animate().alpha(0.45f).setDuration(140).start();
                        }
                        uiHandler.postDelayed(restoreAlphaRunnable, 850);
                    }
                });
            }
        }

        private View findChatListChild(ViewGroup root) {
            int count = root.getChildCount();
            for (int i = 0; i < count; i++) {
                View c = root.getChildAt(i);
                if (c == this) continue;
                String cn = c.getClass().getName();
                if (cn.contains("ChatListView") || cn.contains("RecyclerListView")) {
                    return c;
                }
                if (c instanceof ViewGroup && c.getHeight() > root.getHeight() / 2) {
                    View nested = findChatListChild((ViewGroup) c);
                    if (nested != null) return nested;
                }
            }
            return null;
        }

        private void recomputeSafeBoundsAndPosition(boolean animate) {
            FrameLayout root = hostRootRef.get();
            if (root == null) return;
            int pw = root.getWidth();
            int ph = root.getHeight();
            if (pw <= 0 || ph <= 0) return;

            Context ctx = getContext();
            int btnSize = dp(ctx, 38);
            int marginX = dp(ctx, 10);

            // Accurate topSafeY anchored strictly to BaseFragment.actionBar + visible pinned/player bar
            int actionBarBottom = resolveActionBarBottom(chatActivityRef.get(), ctx);
            int topBound = actionBarBottom;
            int bottomBound = ph - dp(ctx, 76) - btnSize;
            int count = root.getChildCount();
            for (int i = 0; i < count; i++) {
                View c = root.getChildAt(i);
                if (c == this || c.getVisibility() != VISIBLE) continue;
                int ch = c.getHeight();
                if (ch <= 0) continue;
                String cn = c.getClass().getName();
                // Bottom input bar (ChatActivityEnterView)
                if (cn.endsWith("ChatActivityEnterView") || cn.contains("ChatActivityEnterView")) {
                    int enterTop = (int) (c.getTop() + c.getTranslationY());
                    if (enterTop > ph / 3) {
                        bottomBound = Math.min(bottomBound, enterTop - btnSize - dp(ctx, 8));
                    }
                    continue;
                }
                // Only actual slim top banners directly under ActionBar (pinned message ~48dp, player ~36dp)
                int cTop = (int) (c.getTop() + c.getTranslationY());
                int cBot = cTop + ch;
                if (cTop >= actionBarBottom - dp(ctx, 6)
                    && cTop <= actionBarBottom + dp(ctx, 56)
                    && ch >= dp(ctx, 28) && ch <= dp(ctx, 64)
                    && c.getWidth() >= pw * 0.8f
                    && c.getAlpha() > 0.5f) {
                    if (cBot > topBound) {
                        topBound = cBot;
                    }
                }
            }
            // Hard cap so invisible overlay children can never trap the button in the middle of the screen
            int maxTopBound = actionBarBottom + dp(ctx, 60);
            if (topBound > maxTopBound) topBound = maxTopBound;

            topSafeY = topBound + dp(ctx, 6);
            bottomSafeY = Math.max(topSafeY + dp(ctx, 8), bottomBound);

            float targetX = (side == 1) ? marginX : (pw - btnSize - marginX);
            float targetY = topSafeY + yFrac * (bottomSafeY - topSafeY);
            targetY = Math.max(topSafeY, Math.min(bottomSafeY, targetY));

            if (animate && positionInitialized) {
                collapsedBtn.animate()
                    .translationX(targetX)
                    .translationY(targetY)
                    .setDuration(220)
                    .setInterpolator(new DecelerateInterpolator())
                    .withEndAction(this::updateGestureExclusion)
                    .start();
            } else {
                collapsedBtn.setTranslationX(targetX);
                collapsedBtn.setTranslationY(targetY);
                positionInitialized = true;
                updateGestureExclusion();
            }
        }

        private OnTouchListener createDragTouchListener(final Context ctx) {
            final int touchSlop = ViewConfiguration.get(ctx).getScaledTouchSlop();
            return new OnTouchListener() {
                private float downRawX, downRawY;
                private float startTx, startTy;
                private boolean dragging = false;

                @Override
                public boolean onTouch(View v, MotionEvent ev) {
                    if (expanded) return false;
                    switch (ev.getActionMasked()) {
                        case MotionEvent.ACTION_DOWN:
                            if (v.getParent() != null) {
                                v.getParent().requestDisallowInterceptTouchEvent(true);
                            }
                            uiHandler.removeCallbacks(restoreAlphaRunnable);
                            v.animate().cancel();
                            v.setAlpha(1f);
                            downRawX = ev.getRawX();
                            downRawY = ev.getRawY();
                            startTx = v.getTranslationX();
                            startTy = v.getTranslationY();
                            dragging = false;
                            return true;

                        case MotionEvent.ACTION_MOVE: {
                            if (v.getParent() != null) {
                                v.getParent().requestDisallowInterceptTouchEvent(true);
                            }
                            float dx = ev.getRawX() - downRawX;
                            float dy = ev.getRawY() - downRawY;
                            if (!dragging && (dx * dx + dy * dy) > (touchSlop * touchSlop)) {
                                dragging = true;
                                v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                                v.animate().scaleX(1.08f).scaleY(1.08f).setDuration(100).start();
                            }
                            if (dragging) {
                                int pw = getWidth();
                                int btnSize = v.getWidth();
                                int pad = dp(ctx, 6);
                                float nx = Math.max(pad, Math.min(pw - btnSize - pad, startTx + dx));
                                float ny = Math.max(topSafeY, Math.min(bottomSafeY, startTy + dy));
                                v.setTranslationX(nx);
                                v.setTranslationY(ny);
                            }
                            return true;
                        }

                        case MotionEvent.ACTION_UP:
                        case MotionEvent.ACTION_CANCEL:
                            if (v.getParent() != null) {
                                v.getParent().requestDisallowInterceptTouchEvent(false);
                            }
                            if (dragging) {
                                v.animate().scaleX(1f).scaleY(1f).setDuration(140).start();
                                int pw = getWidth();
                                int btnSize = v.getWidth();
                                float centerX = v.getTranslationX() + btnSize * 0.5f;
                                int newSide = (centerX < pw * 0.5f) ? 1 : 0;
                                float span = Math.max(1f, (float) (bottomSafeY - topSafeY));
                                float newYFrac = Math.max(0f, Math.min(1f,
                                    (v.getTranslationY() - topSafeY) / span));
                                side = newSide;
                                yFrac = newYFrac;
                                collapsedBtn.setSide(side);
                                VortexGramPrefs.setRecentChatsPosition(ctx, side, yFrac);
                                dragSnapCount.incrementAndGet();
                                recomputeSafeBoundsAndPosition(true);
                                VortexGramLogManager.d(ctx, TAG + "snapped side="
                                    + (side == 1 ? "left" : "right")
                                    + " yFrac=" + String.format(Locale.US, "%.2f", yFrac));
                            } else if (ev.getActionMasked() == MotionEvent.ACTION_UP) {
                                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                                expandAnimated();
                            }
                            dragging = false;
                            return true;
                    }
                    return false;
                }
            };
        }

        private void expandAnimated() {
            if (expanded) return;
            Object ca = chatActivityRef.get();
            if (ca == null) return;
            Context ctx = getContext();
            int maxCount = VortexGramPrefs.getRecentChatsCount(ctx);
            List<RecentEntry> entries = resolveRecentEntries(ctx, ca, currentDialogId, maxCount);
            if (entries.isEmpty()) {
                VortexGramLogManager.d(ctx, TAG + "expand skipped: no recent chats");
                return;
            }

            expanded = true;
            expandCount.incrementAndGet();
            uiHandler.removeCallbacks(restoreAlphaRunnable);
            collapsedBtn.animate().cancel();
            collapsedBtn.setAlpha(1f);

            int pw = getWidth();
            int marginX = dp(ctx, 10);
            int maxPanelW = Math.max(dp(ctx, 120), pw - marginX * 2);
            expandedPanel.bind(entries, side, maxPanelW);

            // Measure panel to position it cleanly at the exact button height & edge
            expandedPanel.measure(
                MeasureSpec.makeMeasureSpec(maxPanelW, MeasureSpec.AT_MOST),
                MeasureSpec.makeMeasureSpec(dp(ctx, 46), MeasureSpec.EXACTLY)
            );
            int panelW = expandedPanel.getMeasuredWidth();
            int panelH = expandedPanel.getMeasuredHeight();

            float btnY = collapsedBtn.getTranslationY();
            float panelY = btnY - (panelH - collapsedBtn.getHeight()) * 0.5f;
            panelY = Math.max(topSafeY - dp(ctx, 4), Math.min(bottomSafeY, panelY));
            float panelX = (side == 1) ? marginX : (pw - panelW - marginX);

            dismissScrim.setVisibility(VISIBLE);
            collapsedBtn.setVisibility(INVISIBLE);

            expandedPanel.setTranslationX(panelX);
            expandedPanel.setTranslationY(panelY);
            expandedPanel.setPivotX(side == 1 ? dp(ctx, 19) : (panelW - dp(ctx, 19)));
            expandedPanel.setPivotY(panelH * 0.5f);
            expandedPanel.setScaleX(0.32f);
            expandedPanel.setScaleY(0.86f);
            expandedPanel.setAlpha(0f);
            expandedPanel.setVisibility(VISIBLE);

            expandedPanel.animate()
                .scaleX(1f)
                .scaleY(1f)
                .alpha(1f)
                .setDuration(230)
                .setInterpolator(new OvershootInterpolator(0.9f))
                .setListener(null)
                .start();
        }

        private void collapseAnimated() {
            if (!expanded) return;
            expanded = false;
            dismissScrim.setVisibility(GONE);

            int panelW = expandedPanel.getWidth();
            expandedPanel.setPivotX(side == 1 ? dp(getContext(), 19) : (panelW - dp(getContext(), 19)));
            expandedPanel.animate()
                .scaleX(0.32f)
                .scaleY(0.86f)
                .alpha(0f)
                .setDuration(180)
                .setInterpolator(new DecelerateInterpolator())
                .setListener(new AnimatorListenerAdapter() {
                    @Override
                    public void onAnimationEnd(Animator animation) {
                        expandedPanel.setVisibility(GONE);
                        expandedPanel.releaseReceivers();
                        collapsedBtn.setVisibility(VISIBLE);
                        collapsedBtn.setAlpha(1f);
                        refreshUnreadDot();
                    }
                })
                .start();
        }

        void collapseImmediate() {
            expanded = false;
            uiHandler.removeCallbacks(restoreAlphaRunnable);
            dismissScrim.setVisibility(GONE);
            expandedPanel.animate().cancel();
            expandedPanel.setVisibility(GONE);
            expandedPanel.releaseReceivers();
            collapsedBtn.setVisibility(VISIBLE);
            collapsedBtn.setAlpha(1f);
        }

        private void switchToChat(long targetDialogId) {
            Object hostFrag = chatActivityRef.get();
            if (hostFrag == null || chatActivityClass.isEmpty()) return;
            try {
                Bundle args = new Bundle();
                if (targetDialogId > 0L) {
                    args.putLong("user_id", targetDialogId);
                } else {
                    args.putLong("chat_id", -targetDialogId);
                }
                Class<?> cls = Class.forName(chatActivityClass);
                Constructor<?> ctor = cls.getDeclaredConstructor(Bundle.class);
                ctor.setAccessible(true);
                Object targetChat = ctor.newInstance(args);
                boolean ok = presentFragmentReplace(hostFrag, targetChat);
                if (ok) {
                    switchCount.incrementAndGet();
                    VortexGramLogManager.d(getContext(), TAG + "switch did=" + targetDialogId);
                } else {
                    VortexGramLogManager.w(getContext(), TAG + "switch failed did=" + targetDialogId);
                }
            } catch (Throwable t) {
                VortexGramLogManager.e(getContext(), TAG + "switch err", t);
            }
        }

        @Override
        public boolean dispatchTouchEvent(MotionEvent ev) {
            if (ev.getActionMasked() == MotionEvent.ACTION_DOWN) {
                boolean hit = false;
                if (!expanded && collapsedBtn.getVisibility() == VISIBLE) {
                    float bx = collapsedBtn.getTranslationX();
                    float by = collapsedBtn.getTranslationY();
                    int pad = dp(getContext(), 6);
                    float x = ev.getX();
                    float y = ev.getY();
                    if (x >= bx - pad && x <= bx + collapsedBtn.getWidth() + pad
                        && y >= by - pad && y <= by + collapsedBtn.getHeight() + pad) {
                        hit = true;
                    }
                } else if (expanded && expandedPanel.getVisibility() == VISIBLE) {
                    hit = true;
                }
                if (hit && getParent() != null) {
                    getParent().requestDisallowInterceptTouchEvent(true);
                }
            } else if (ev.getActionMasked() == MotionEvent.ACTION_UP
                || ev.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                if (getParent() != null) {
                    getParent().requestDisallowInterceptTouchEvent(false);
                }
            }
            return super.dispatchTouchEvent(ev);
        }

        private void updateGestureExclusion() {
            if (Build.VERSION.SDK_INT < 29) return;
            int w = collapsedBtn.getWidth();
            int h = collapsedBtn.getHeight();
            if (w <= 0 || h <= 0) return;
            int pad = dp(getContext(), 6);
            int l = Math.max(0, Math.round(collapsedBtn.getTranslationX()) - pad);
            int t = Math.max(0, Math.round(collapsedBtn.getTranslationY()) - pad);
            int r = l + w + pad * 2;
            int b = t + h + pad * 2;
            setSystemGestureExclusionRects(Collections.singletonList(new Rect(l, t, r, b)));
        }

        @Override
        protected void onDetachedFromWindow() {
            super.onDetachedFromWindow();
            uiHandler.removeCallbacksAndMessages(null);
            expandedPanel.releaseReceivers();
            FrameLayout root = hostRootRef.get();
            if (root != null) {
                root.removeOnLayoutChangeListener(hostLayoutListener);
            }
        }
    }

    // -------------------------------------------------------------------------
    // Collapsed Circular Frosted-Glass Chevron Button (One UI 8 style)
    // -------------------------------------------------------------------------

    private static final class CollapsedGlassButton extends View {
        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint chevronPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint dotStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path chevronPath = new Path();

        private int side = 0; // 0 = right (points '<'), 1 = left (points '>')
        private boolean hasUnread = false;
        private int lastShaderH = -1;

        CollapsedGlassButton(Context ctx) {
            super(ctx);
            rimPaint.setStyle(Paint.Style.STROKE);
            rimPaint.setStrokeWidth(dpF(ctx, 1.05f));

            chevronPaint.setStyle(Paint.Style.STROKE);
            chevronPaint.setStrokeWidth(dpF(ctx, 1.9f));
            chevronPaint.setStrokeCap(Paint.Cap.ROUND);
            chevronPaint.setStrokeJoin(Paint.Join.ROUND);

            dotPaint.setStyle(Paint.Style.FILL);
            dotStrokePaint.setStyle(Paint.Style.STROKE);
            dotStrokePaint.setStrokeWidth(dpF(ctx, 1.3f));

            refreshTheme();
        }

        void setSide(int side) {
            if (this.side != side) {
                this.side = side;
                invalidate();
            }
        }

        void setHasUnread(boolean hasUnread) {
            if (this.hasUnread != hasUnread) {
                this.hasUnread = hasUnread;
                invalidate();
            }
        }

        void refreshTheme() {
            Context ctx = getContext();
            boolean dark = VortexGramOneUi.isDark(ctx);
            int accent = VortexGramOneUi.getAccentColor(ctx);
            fillPaint.setColor(resolveGlassFillColor(ctx, dark));
            chevronPaint.setColor(accent);
            dotPaint.setColor(accent);
            dotStrokePaint.setColor(dark ? 0xE6181A1F : 0xF2FFFFFF);
            lastShaderH = -1;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;

            float cx = w * 0.5f;
            float cy = h * 0.5f;
            float r = Math.min(w, h) * 0.5f - dpF(getContext(), 0.7f);

            if (lastShaderH != h) {
                boolean dark = VortexGramOneUi.isDark(getContext());
                rimPaint.setShader(new LinearGradient(
                    0f, 0f, 0f, h,
                    dark ? 0x52FFFFFF : 0xCCFFFFFF,
                    dark ? 0x16FFFFFF : 0x26000000,
                    Shader.TileMode.CLAMP
                ));
                lastShaderH = h;
            }

            canvas.drawCircle(cx, cy, r, fillPaint);
            canvas.drawCircle(cx, cy, r, rimPaint);

            // Crisp One UI 8 thin chevron ('<' on right edge, '>' on left edge)
            float armW = dpF(getContext(), 4.5f);
            float armH = dpF(getContext(), 5.6f);
            chevronPath.reset();
            if (side == 0) {
                float tipX = cx - armW * 0.55f;
                float endX = cx + armW * 0.45f;
                chevronPath.moveTo(endX, cy - armH);
                chevronPath.lineTo(tipX, cy);
                chevronPath.lineTo(endX, cy + armH);
            } else {
                float tipX = cx + armW * 0.55f;
                float endX = cx - armW * 0.45f;
                chevronPath.moveTo(endX, cy - armH);
                chevronPath.lineTo(tipX, cy);
                chevronPath.lineTo(endX, cy + armH);
            }
            canvas.drawPath(chevronPath, chevronPaint);

            if (hasUnread) {
                float dotR = dpF(getContext(), 3.2f);
                float dotX = (side == 0) ? (w - dpF(getContext(), 7.5f)) : dpF(getContext(), 7.5f);
                float dotY = dpF(getContext(), 7.5f);
                canvas.drawCircle(dotX, dotY, dotR + dpF(getContext(), 0.7f), dotStrokePaint);
                canvas.drawCircle(dotX, dotY, dotR, dotPaint);
            }
        }
    }

    // -------------------------------------------------------------------------
    // Expanded Horizontal Frosted-Glass Panel (with lazy ImageReceiver avatars)
    // -------------------------------------------------------------------------

    private interface OnSelectChatListener {
        void onSelect(RecentEntry entry);
    }

    private static final class ExpandedGlassPanel extends LinearLayout {
        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF bgRect = new RectF();
        private int lastShaderH = -1;

        private final CloseChevronView closeBtn;
        private final HorizontalScrollView scrollView;
        private final LinearLayout avatarsRow;
        private final List<AvatarSlotView> activeSlots = new ArrayList<>();

        private Runnable closeListener;
        private OnSelectChatListener selectListener;

        ExpandedGlassPanel(Context ctx) {
            super(ctx);
            setOrientation(HORIZONTAL);
            setGravity(Gravity.CENTER_VERTICAL);
            setWillNotDraw(false);
            setClipToOutline(true);
            setOutlineProvider(new ViewOutlineProvider() {
                @Override
                public void getOutline(View view, Outline outline) {
                    int h = view.getHeight();
                    outline.setRoundRect(0, 0, view.getWidth(), h, h * 0.5f);
                }
            });

            rimPaint.setStyle(Paint.Style.STROKE);
            rimPaint.setStrokeWidth(dpF(ctx, 1.05f));

            closeBtn = new CloseChevronView(ctx);
            closeBtn.setOnClickListener(v -> {
                if (closeListener != null) closeListener.run();
            });

            scrollView = new HorizontalScrollView(ctx);
            scrollView.setHorizontalScrollBarEnabled(false);
            scrollView.setHorizontalFadingEdgeEnabled(true);
            scrollView.setFadingEdgeLength(dp(ctx, 12));
            scrollView.setOverScrollMode(OVER_SCROLL_IF_CONTENT_SCROLLS);

            avatarsRow = new LinearLayout(ctx);
            avatarsRow.setOrientation(HORIZONTAL);
            avatarsRow.setGravity(Gravity.CENTER_VERTICAL);
            avatarsRow.setPadding(dp(ctx, 5), 0, dp(ctx, 5), 0);
            scrollView.addView(avatarsRow, new LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT
            ));

            refreshTheme();
        }

        void setOnCloseListener(Runnable r) {
            this.closeListener = r;
        }

        void setOnSelectChatListener(OnSelectChatListener l) {
            this.selectListener = l;
        }

        void refreshTheme() {
            Context ctx = getContext();
            boolean dark = VortexGramOneUi.isDark(ctx);
            fillPaint.setColor(resolveGlassFillColor(ctx, dark));
            closeBtn.refreshTheme();
            lastShaderH = -1;
            invalidate();
        }

        void bind(List<RecentEntry> entries, int side, int maxPanelW) {
            releaseReceivers();
            removeAllViews();
            avatarsRow.removeAllViews();

            Context ctx = getContext();
            closeBtn.setSide(side);

            int slotW = dp(ctx, 40);
            int slotH = dp(ctx, 42);
            // Put most recent chat closest to the anchored arrow button
            boolean reverseOrder = (side == 0);
            int n = entries.size();
            for (int idx = 0; idx < n; idx++) {
                final RecentEntry entry = entries.get(reverseOrder ? (n - 1 - idx) : idx);
                AvatarSlotView slot = new AvatarSlotView(ctx, entry);
                slot.setOnClickListener(v -> {
                    v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                    if (selectListener != null) selectListener.onSelect(entry);
                });
                avatarsRow.addView(slot, new LinearLayout.LayoutParams(slotW, slotH));
                activeSlots.add(slot);
            }

            int closeW = dp(ctx, 36);
            int closeH = dp(ctx, 46);
            int scrollMaxW = Math.max(slotW, maxPanelW - closeW - dp(ctx, 4));
            int desiredScrollW = Math.min(scrollMaxW, n * slotW + dp(ctx, 10));

            LinearLayout.LayoutParams scrollLp = new LinearLayout.LayoutParams(desiredScrollW, ViewGroup.LayoutParams.MATCH_PARENT);
            LinearLayout.LayoutParams closeLp = new LinearLayout.LayoutParams(closeW, closeH);

            if (side == 1) {
                // Left edge: [ < ] [ avatars -> ]
                addView(closeBtn, closeLp);
                addView(scrollView, scrollLp);
                scrollView.post(() -> scrollView.scrollTo(0, 0));
            } else {
                // Right edge: [ <- avatars ] [ > ]
                addView(scrollView, scrollLp);
                addView(closeBtn, closeLp);
                scrollView.post(() -> scrollView.fullScroll(View.FOCUS_RIGHT));
            }

            // Lazily attach ImageReceivers only now
            for (int i = 0; i < activeSlots.size(); i++) {
                activeSlots.get(i).attachReceiver();
            }
        }

        void releaseReceivers() {
            for (int i = 0; i < activeSlots.size(); i++) {
                activeSlots.get(i).detachReceiver();
            }
            activeSlots.clear();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;
            float inset = dpF(getContext(), 0.7f);
            bgRect.set(inset, inset, w - inset, h - inset);
            float rad = h * 0.5f;

            if (lastShaderH != h) {
                boolean dark = VortexGramOneUi.isDark(getContext());
                rimPaint.setShader(new LinearGradient(
                    0f, 0f, 0f, h,
                    dark ? 0x52FFFFFF : 0xCCFFFFFF,
                    dark ? 0x16FFFFFF : 0x26000000,
                    Shader.TileMode.CLAMP
                ));
                lastShaderH = h;
            }
            canvas.drawRoundRect(bgRect, rad, rad, fillPaint);
            canvas.drawRoundRect(bgRect, rad, rad, rimPaint);
        }
    }

    private static final class CloseChevronView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private int side = 0;

        CloseChevronView(Context ctx) {
            super(ctx);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dpF(ctx, 1.9f));
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            refreshTheme();
        }

        void setSide(int side) {
            this.side = side;
            invalidate();
        }

        void refreshTheme() {
            paint.setColor(VortexGramOneUi.getAccentColor(getContext()));
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float cx = getWidth() * 0.5f;
            float cy = getHeight() * 0.5f;
            float armW = dpF(getContext(), 4.5f);
            float armH = dpF(getContext(), 5.4f);
            path.reset();
            // Rotated 180 deg relative to collapsed button: '>' on right edge, '<' on left edge
            if (side == 0) {
                float tipX = cx + armW * 0.55f;
                float endX = cx - armW * 0.45f;
                path.moveTo(endX, cy - armH);
                path.lineTo(tipX, cy);
                path.lineTo(endX, cy + armH);
            } else {
                float tipX = cx - armW * 0.55f;
                float endX = cx + armW * 0.45f;
                path.moveTo(endX, cy - armH);
                path.lineTo(tipX, cy);
                path.lineTo(endX, cy + armH);
            }
            canvas.drawPath(path, paint);
        }
    }

    // -------------------------------------------------------------------------
    // Circular Avatar Slot (uses real Telegram ImageReceiver + crisp fallback)
    // -------------------------------------------------------------------------

    private static final class AvatarSlotView extends FrameLayout {
        private final RecentEntry entry;
        private final AvatarImageView avatarView;
        private final Paint badgeBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint badgeStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint badgeTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF badgeRect = new RectF();

        AvatarSlotView(Context ctx, RecentEntry entry) {
            super(ctx);
            this.entry = entry;
            setWillNotDraw(false);
            setClipChildren(false);
            setClipToPadding(false);

            int avSize = dp(ctx, 34);
            avatarView = new AvatarImageView(ctx, entry);
            avatarView.setOutlineProvider(new ViewOutlineProvider() {
                @Override
                public void getOutline(View view, Outline outline) {
                    outline.setOval(0, 0, view.getWidth(), view.getHeight());
                }
            });
            avatarView.setClipToOutline(true);
            addView(avatarView, new LayoutParams(avSize, avSize, Gravity.CENTER));

            boolean dark = VortexGramOneUi.isDark(ctx);
            int accent = VortexGramOneUi.getAccentColor(ctx);
            badgeBgPaint.setColor(entry.muted
                ? (dark ? 0xFF6B707B : 0xFF9EA4B0)
                : accent);
            badgeStrokePaint.setStyle(Paint.Style.STROKE);
            badgeStrokePaint.setStrokeWidth(dpF(ctx, 1.3f));
            badgeStrokePaint.setColor(dark ? 0xE622252C : 0xF2F2F5FA);

            badgeTextPaint.setColor(0xFFFFFFFF);
            badgeTextPaint.setTextSize(dpF(ctx, 9.2f));
            badgeTextPaint.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
            badgeTextPaint.setTextAlign(Paint.Align.CENTER);
        }

        void attachReceiver() {
            avatarView.attachReceiver();
        }

        void detachReceiver() {
            avatarView.detachReceiver();
        }

        @Override
        protected void dispatchDraw(Canvas canvas) {
            super.dispatchDraw(canvas);
            if (!entry.hasUnread()) return;
            Context ctx = getContext();
            String label = entry.unreadCount > 99 ? "99+"
                : (entry.unreadCount > 0 ? String.valueOf(entry.unreadCount) : "");
            float bh = dpF(ctx, 14f);
            float bw = label.isEmpty() ? dpF(ctx, 9f)
                : Math.max(bh, badgeTextPaint.measureText(label) + dpF(ctx, 6.5f));
            if (label.isEmpty()) bh = bw;
            float right = getWidth() - dpF(ctx, 1.5f);
            float top = dpF(ctx, 2.5f);
            badgeRect.set(right - bw, top, right, top + bh);
            float rad = bh * 0.5f;
            canvas.drawRoundRect(badgeRect, rad, rad, badgeBgPaint);
            canvas.drawRoundRect(badgeRect, rad, rad, badgeStrokePaint);
            if (!label.isEmpty()) {
                Paint.FontMetrics fm = badgeTextPaint.getFontMetrics();
                float ty = badgeRect.centerY() - (fm.ascent + fm.descent) * 0.5f;
                canvas.drawText(label, badgeRect.centerX(), ty, badgeTextPaint);
            }
        }
    }

    private static final class AvatarImageView extends View {
        private final RecentEntry entry;
        private final Drawable fallbackDrawable;
        private Object imageReceiver;
        private boolean attached = false;

        AvatarImageView(Context ctx, RecentEntry entry) {
            super(ctx);
            this.entry = entry;
            this.fallbackDrawable = new InitialsAvatarDrawable(ctx, entry);
        }

        void attachReceiver() {
            if (attached) return;
            attached = true;
            if (entry.isSavedMessages) {
                invalidate();
                return;
            }
            ensureImageReceiverResolved();
            if (ctorImageReceiver != null && mImgSetForUserOrChat != null && mImgDraw != null
                && mImgSetCoords != null && entry.tlPeer != null) {
                try {
                    imageReceiver = ctorImageReceiver.newInstance(this);
                    if (mImgAttach != null) mImgAttach.invoke(imageReceiver);
                    mImgSetForUserOrChat.invoke(imageReceiver, entry.tlPeer, fallbackDrawable, entry.tlPeer);
                } catch (Throwable ignored) {
                    imageReceiver = null;
                }
            }
            invalidate();
        }

        void detachReceiver() {
            if (!attached) return;
            attached = false;
            if (imageReceiver != null) {
                try {
                    if (mImgDetach != null) mImgDetach.invoke(imageReceiver);
                    if (mImgClear != null) mImgClear.invoke(imageReceiver);
                } catch (Throwable ignored) {}
                imageReceiver = null;
            }
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;
            if (imageReceiver != null && mImgSetCoords != null && mImgDraw != null) {
                try {
                    mImgSetCoords.invoke(imageReceiver, 0f, 0f, (float) w, (float) h);
                    Object drew = mImgDraw.invoke(imageReceiver, canvas);
                    if (drew instanceof Boolean && (Boolean) drew) {
                        return;
                    }
                } catch (Throwable ignored) {}
            }
            fallbackDrawable.setBounds(0, 0, w, h);
            fallbackDrawable.draw(canvas);
        }
    }

    private static final class InitialsAvatarDrawable extends Drawable {
        private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path bookmarkPath = new Path();
        private final int topColor;
        private final int botColor;
        private final String initials;
        private final boolean isSaved;
        private int lastH = -1;

        InitialsAvatarDrawable(Context ctx, RecentEntry entry) {
            this.isSaved = entry.isSavedMessages;
            if (isSaved) {
                int accent = VortexGramOneUi.getAccentColor(ctx);
                this.topColor = accent;
                this.botColor = darkenColor(accent, 0.82f);
                this.initials = "";
            } else {
                int idx = (int) (Math.abs(entry.dialogId) % AVATAR_GRADIENTS_TOP.length);
                this.topColor = AVATAR_GRADIENTS_TOP[idx];
                this.botColor = AVATAR_GRADIENTS_BOT[idx];
                this.initials = extractInitials(entry.title);
            }
            fgPaint.setColor(0xFFFFFFFF);
            fgPaint.setTextAlign(Paint.Align.CENTER);
            fgPaint.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        }

        @Override
        public void draw(Canvas canvas) {
            Rect b = getBounds();
            int w = b.width();
            int h = b.height();
            if (w <= 0 || h <= 0) return;
            if (lastH != h) {
                bgPaint.setShader(new LinearGradient(
                    0f, b.top, 0f, b.bottom, topColor, botColor, Shader.TileMode.CLAMP
                ));
                fgPaint.setTextSize(h * 0.40f);
                lastH = h;
            }
            canvas.drawCircle(b.exactCenterX(), b.exactCenterY(), Math.min(w, h) * 0.5f, bgPaint);

            if (isSaved) {
                float cx = b.exactCenterX();
                float cy = b.exactCenterY();
                float bw = w * 0.34f;
                float bh = h * 0.44f;
                bookmarkPath.reset();
                bookmarkPath.moveTo(cx - bw * 0.5f, cy - bh * 0.5f);
                bookmarkPath.lineTo(cx + bw * 0.5f, cy - bh * 0.5f);
                bookmarkPath.lineTo(cx + bw * 0.5f, cy + bh * 0.5f);
                bookmarkPath.lineTo(cx, cy + bh * 0.20f);
                bookmarkPath.lineTo(cx - bw * 0.5f, cy + bh * 0.5f);
                bookmarkPath.close();
                canvas.drawPath(bookmarkPath, fgPaint);
            } else if (!initials.isEmpty()) {
                Paint.FontMetrics fm = fgPaint.getFontMetrics();
                float ty = b.exactCenterY() - (fm.ascent + fm.descent) * 0.5f;
                canvas.drawText(initials, b.exactCenterX(), ty, fgPaint);
            }
        }

        @Override public void setAlpha(int alpha) { bgPaint.setAlpha(alpha); fgPaint.setAlpha(alpha); }
        @Override public void setColorFilter(ColorFilter cf) { bgPaint.setColorFilter(cf); fgPaint.setColorFilter(cf); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    // -------------------------------------------------------------------------
    // Theme & Color Helpers
    // -------------------------------------------------------------------------

    private static int resolveGlassFillColor(Context ctx, boolean dark) {
        int card = VortexGramOneUi.cardColor(ctx);
        if (dark) {
            // Keep frosted glass subtly lifted even on pure #000000 AMOLED Black
            int r = Math.max(Color.red(card), 0x26);
            int g = Math.max(Color.green(card), 0x29);
            int b = Math.max(Color.blue(card), 0x30);
            return Color.argb(0xC6, r, g, b);
        }
        return withAlpha(card, 0xDF);
    }

    private static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | ((alpha & 0xFF) << 24);
    }

    private static int darkenColor(int color, float factor) {
        int a = Color.alpha(color);
        int r = Math.max(0, Math.min(255, Math.round(Color.red(color) * factor)));
        int g = Math.max(0, Math.min(255, Math.round(Color.green(color) * factor)));
        int b = Math.max(0, Math.min(255, Math.round(Color.blue(color) * factor)));
        return Color.argb(a, r, g, b);
    }

    private static String extractInitials(String title) {
        if (title == null) return "?";
        String trimmed = title.trim();
        if (trimmed.isEmpty()) return "?";
        String[] parts = trimmed.split("\\s+");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < parts.length && sb.length() < 2; i++) {
            String p = parts[i];
            if (p.isEmpty()) continue;
            int cp = p.codePointAt(0);
            if (Character.isLetterOrDigit(cp)) {
                sb.appendCodePoint(Character.toUpperCase(cp));
            }
        }
        if (sb.length() == 0) {
            int cp = trimmed.codePointAt(0);
            sb.appendCodePoint(Character.toUpperCase(cp));
        }
        return sb.toString();
    }

    private static int dp(Context ctx, float dp) {
        return Math.round(dp * ctx.getResources().getDisplayMetrics().density);
    }

    private static float dpF(Context ctx, float dp) {
        return dp * ctx.getResources().getDisplayMetrics().density;
    }

    // -------------------------------------------------------------------------
    // Reflection Helpers (R8-resilient)
    // -------------------------------------------------------------------------

    private static void ensureImageReceiverResolved() {
        if (imageReceiverResolved) return;
        synchronized (VortexGramRecentChats.class) {
            if (imageReceiverResolved) return;
            try {
                cImageReceiver = Class.forName("org.telegram.messenger.ImageReceiver");
                ctorImageReceiver = cImageReceiver.getDeclaredConstructor(View.class);
                ctorImageReceiver.setAccessible(true);
                Class<?> tlObjCls = Class.forName("org.telegram.tgnet.TLObject");
                if (!imgSetForUserOrChat.isEmpty()) {
                    mImgSetForUserOrChat = cImageReceiver.getDeclaredMethod(
                        imgSetForUserOrChat, tlObjCls, Drawable.class, Object.class);
                    mImgSetForUserOrChat.setAccessible(true);
                }
                if (!imgDraw.isEmpty()) {
                    mImgDraw = cImageReceiver.getDeclaredMethod(imgDraw, Canvas.class);
                    mImgDraw.setAccessible(true);
                }
                if (!imgSetCoords.isEmpty()) {
                    mImgSetCoords = cImageReceiver.getDeclaredMethod(
                        imgSetCoords, float.class, float.class, float.class, float.class);
                    mImgSetCoords.setAccessible(true);
                }
                if (!imgAttach.isEmpty()) {
                    mImgAttach = cImageReceiver.getDeclaredMethod(imgAttach);
                    mImgAttach.setAccessible(true);
                }
                if (!imgDetach.isEmpty()) {
                    mImgDetach = cImageReceiver.getDeclaredMethod(imgDetach);
                    mImgDetach.setAccessible(true);
                }
                if (!imgClear.isEmpty()) {
                    mImgClear = cImageReceiver.getDeclaredMethod(imgClear);
                    mImgClear.setAccessible(true);
                }
            } catch (Throwable ignored) {}
            imageReceiverResolved = true;
        }
    }

    private static long extractDialogId(Object chatActivity) {
        try {
            if (!chatDialogIdField.isEmpty()) {
                if (fChatDialogId == null) {
                    fChatDialogId = findFieldInHierarchy(chatActivity.getClass(), chatDialogIdField);
                }
                if (fChatDialogId != null) {
                    long v = fChatDialogId.getLong(chatActivity);
                    if (v != 0L) return v;
                }
            }
            Field argsF = findFieldInHierarchy(chatActivity.getClass(), "arguments");
            if (argsF != null) {
                Object b = argsF.get(chatActivity);
                if (b instanceof Bundle) {
                    Bundle args = (Bundle) b;
                    long uid = args.getLong("user_id", 0L);
                    if (uid != 0L) return uid;
                    long cid = args.getLong("chat_id", 0L);
                    if (cid != 0L) return -cid;
                }
            }
        } catch (Throwable ignored) {}
        return 0L;
    }

    private static int resolveActionBarBottom(Object chatActivity, Context ctx) {
        if (chatActivity != null) {
            try {
                Field f = findFieldInHierarchy(chatActivity.getClass(), "actionBar");
                if (f != null) {
                    Object ab = f.get(chatActivity);
                    if (ab instanceof View) {
                        View abv = (View) ab;
                        int bot = (int) (abv.getBottom() + abv.getTranslationY());
                        if (bot > dp(ctx, 40) && bot < dp(ctx, 180)) {
                            return bot;
                        }
                    }
                }
            } catch (Throwable ignored) {}
        }
        return dp(ctx, 88);
    }

    private static View getFragmentView(Object fragment) {
        try {
            Field f = findFieldInHierarchy(fragment.getClass(), "fragmentView");
            if (f != null) {
                Object v = f.get(fragment);
                if (v instanceof View) return (View) v;
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private static Object getMessagesController(Object fragment) {
        try {
            Method m = fragment.getClass().getMethod("getMessagesController");
            return m.invoke(fragment);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static long getMyUserId(Object fragment) {
        try {
            Method m = fragment.getClass().getMethod("getUserConfig");
            Object uc = m.invoke(fragment);
            if (uc != null) {
                Method gid = uc.getClass().getMethod("getClientUserId");
                Object v = gid.invoke(uc);
                if (v instanceof Long) return (Long) v;
            }
        } catch (Throwable ignored) {}
        return 0L;
    }

    private static ArrayList<?> invokeGetDialogs(Object mc, int folderId) {
        if (mc == null || msgGetDialogsMethod.isEmpty()) return null;
        try {
            if (mMsgGetDialogs == null) {
                mMsgGetDialogs = mc.getClass().getDeclaredMethod(msgGetDialogsMethod, int.class);
                mMsgGetDialogs.setAccessible(true);
            }
            Object r = mMsgGetDialogs.invoke(mc, folderId);
            return (r instanceof ArrayList) ? (ArrayList<?>) r : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static boolean invokeIsDialogMuted(Object mc, long dialogId) {
        if (mc == null || msgIsMutedMethod.isEmpty()) return false;
        try {
            if (mMsgIsMuted == null) {
                for (Method m : mc.getClass().getDeclaredMethods()) {
                    if (msgIsMutedMethod.equals(m.getName())) {
                        Class<?>[] pts = m.getParameterTypes();
                        if (pts.length == 3 && pts[0] == long.class && pts[1] == long.class) {
                            m.setAccessible(true);
                            mMsgIsMuted = m;
                            break;
                        }
                    }
                }
            }
            if (mMsgIsMuted == null) return false;
            Object r = mMsgIsMuted.invoke(mc, dialogId, 0L, null);
            return (r instanceof Boolean) && (Boolean) r;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static Object resolvePeerObject(Object mc, long dialogId) {
        try {
            if (dialogId > 0L && !msgGetUserMethod.isEmpty()) {
                if (mMsgGetUser == null) {
                    mMsgGetUser = mc.getClass().getDeclaredMethod(msgGetUserMethod, Long.class);
                    mMsgGetUser.setAccessible(true);
                }
                return mMsgGetUser.invoke(mc, Long.valueOf(dialogId));
            }
            if (dialogId < 0L && !msgGetChatMethod.isEmpty()) {
                if (mMsgGetChat == null) {
                    mMsgGetChat = mc.getClass().getDeclaredMethod(msgGetChatMethod, Long.class);
                    mMsgGetChat.setAccessible(true);
                }
                return mMsgGetChat.invoke(mc, Long.valueOf(-dialogId));
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private static String extractPeerTitle(Object peer, long dialogId) {
        if (peer == null) return String.valueOf(dialogId);
        try {
            Field titleF = findFieldInHierarchy(peer.getClass(), "title");
            if (titleF != null) {
                Object v = titleF.get(peer);
                if (v instanceof String && !((String) v).isEmpty()) return (String) v;
            }
            Field fnF = findFieldInHierarchy(peer.getClass(), "first_name");
            Field lnF = findFieldInHierarchy(peer.getClass(), "last_name");
            String fn = (fnF != null && fnF.get(peer) instanceof String) ? (String) fnF.get(peer) : "";
            String ln = (lnF != null && lnF.get(peer) instanceof String) ? (String) lnF.get(peer) : "";
            String full = (fn + " " + ln).trim();
            if (!full.isEmpty()) return full;
        } catch (Throwable ignored) {}
        return String.valueOf(dialogId);
    }

    private static boolean isDialogFolderObj(Object d) {
        if (d == null) return false;
        return findFieldInHierarchy(d.getClass(), "folder") != null;
    }

    private static long getDialogIdFromObj(Object d) {
        if (d == null) return 0L;
        try {
            if (fDlgId == null) fDlgId = findFieldInHierarchy(d.getClass(), "id");
            if (fDlgId != null) return fDlgId.getLong(d);
        } catch (Throwable ignored) {}
        return 0L;
    }

    private static int getDialogUnreadCount(Object d) {
        if (d == null) return 0;
        try {
            if (fDlgUnreadCount == null) fDlgUnreadCount = findFieldInHierarchy(d.getClass(), "unread_count");
            if (fDlgUnreadCount != null) return fDlgUnreadCount.getInt(d);
        } catch (Throwable ignored) {}
        return 0;
    }

    private static boolean getDialogUnreadMark(Object d) {
        if (d == null) return false;
        try {
            if (fDlgUnreadMark == null) fDlgUnreadMark = findFieldInHierarchy(d.getClass(), "unread_mark");
            if (fDlgUnreadMark != null) return fDlgUnreadMark.getBoolean(d);
        } catch (Throwable ignored) {}
        return false;
    }

    private static boolean presentFragmentReplace(Object hostFragment, Object targetFragment) {
        try {
            Class<?> c = hostFragment.getClass();
            while (c != null && c != Object.class) {
                for (Method m : c.getDeclaredMethods()) {
                    if ("presentFragment".equals(m.getName())) {
                        Class<?>[] pts = m.getParameterTypes();
                        if (pts.length == 2 && pts[1] == boolean.class
                            && pts[0].isAssignableFrom(targetFragment.getClass())) {
                            m.setAccessible(true);
                            m.invoke(hostFragment, targetFragment, Boolean.TRUE);
                            return true;
                        }
                    }
                }
                c = c.getSuperclass();
            }
            c = hostFragment.getClass();
            while (c != null && c != Object.class) {
                for (Method m : c.getDeclaredMethods()) {
                    if ("presentFragment".equals(m.getName())) {
                        Class<?>[] pts = m.getParameterTypes();
                        if (pts.length == 1 && pts[0].isAssignableFrom(targetFragment.getClass())) {
                            m.setAccessible(true);
                            m.invoke(hostFragment, targetFragment);
                            return true;
                        }
                    }
                }
                c = c.getSuperclass();
            }
        } catch (Throwable ignored) {}
        return false;
    }

    private static Field findFieldInHierarchy(Class<?> cls, String name) {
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
}
