package dev.vortexnode.vortexgram.extension;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.PixelFormat;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkRequest;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ReplacementSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.lang.ref.WeakReference;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.WeakHashMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Modular runtime controller for Stage 5.1 (Chat List & Folders Pro):
 * - Live Downloads header button (circular progress ring + active counter)
 * - Live Proxy header button (event-only ping, tap re-check, long-tap ProxyListActivity)
 * - Unified Bottom Bar (Standard / Compact / Hide on scroll / Hidden + overflow fallback)
 * - Customizable Bottom Bar tabs (including simultaneous News + Contacts)
 * - Bottom Bar long-tap quick menus (Chats & Settings)
 * - Hide floating New Chat button (FAB)
 */
public final class VortexGramChatList {

    private static final String TAG = "[ChatListPro] ";
    private static final String TAG_HEADER_DL = "vg_header_downloads_btn";
    private static final String TAG_HEADER_PROXY = "vg_header_proxy_btn";
    private static final String TAG_CANCEL_ALL_DL = "vg_cancel_all_dl_btn";

    // Bottom bar modes
    public static final int BOTTOM_BAR_STANDARD = 0;
    public static final int BOTTOM_BAR_COMPACT = 1;
    public static final int BOTTOM_BAR_HIDE_ON_SCROLL = 2;
    public static final int BOTTOM_BAR_HIDDEN = 3;

    // Bottom bar tabs bitmask (default -1 = stock Telegram behavior)
    public static final int TAB_MASK_STOCK = -1;
    public static final int TAB_BIT_CHATS = 1 << 0;
    public static final int TAB_BIT_NEWS = 1 << 1;
    public static final int TAB_BIT_CONTACTS = 1 << 2;
    public static final int TAB_BIT_SETTINGS = 1 << 3;
    public static final int TAB_BIT_PROFILE = 1 << 4;
    public static final int[] DEFAULT_BOTTOM_BAR_TAB_ORDER = new int[] { 1, 0, 2, 3, 5 };

    // Stage 5.2a: Folder tab styles & unread counter modes
    public static final int FOLDER_STYLE_ICONS_TEXT = 0;
    public static final int FOLDER_STYLE_ICONS_ONLY = 1;
    public static final int FOLDER_STYLE_TEXT_ONLY = 2;

    public static final int FOLDER_UNREAD_STANDARD = 0;
    public static final int FOLDER_UNREAD_UNMUTED = 1;
    public static final int FOLDER_UNREAD_HIDDEN = 2;

    public static final int UNREAD_FIRST_OFF = 0;
    public static final int UNREAD_FIRST_ALL = 1;
    public static final int UNREAD_FIRST_UNMUTED = 2;

    private static volatile boolean chatListPatched = false;

    // Telemetry counters
    private static final AtomicInteger mtHookCount = new AtomicInteger(0);
    private static final AtomicInteger dlgHookCount = new AtomicInteger(0);
    private static final AtomicInteger dlBtnCount = new AtomicInteger(0);
    private static final AtomicInteger proxyBtnCount = new AtomicInteger(0);
    private static final AtomicInteger proxyPingCount = new AtomicInteger(0);
    private static final AtomicInteger overflowInjectCount = new AtomicInteger(0);
    private static final AtomicInteger fabHideCount = new AtomicInteger(0);
    private static final AtomicInteger unreadFirstSortCount = new AtomicInteger(0);
    private static final AtomicInteger bottomBarEqualizeCount = new AtomicInteger(0);
    private static volatile boolean bottomBarEqualizeLogged = false;
    private static volatile boolean lastKnownHasNews = false;

    public static int getEffectiveStockBottomBarMask() {
        int m = TAB_BIT_CHATS | TAB_BIT_SETTINGS | TAB_BIT_PROFILE;
        m |= lastKnownHasNews ? TAB_BIT_NEWS : TAB_BIT_CONTACTS;
        return m;
    }
    private static volatile Method cachedIsViewVisibleMethod = null;
    private static volatile int cachedUnreadFirstMode = -1;
    private static volatile Field cachedDlgPinnedField = null;

    // Parsed R8 metadata (injected at patch time)
    private static volatile boolean metaParsed = false;
    private static String mtWrapperField = "";
    private static String mtLayoutField = "";
    private static String mtTabsArrayField = "";
    private static String mtSetVisibleMethod = "";
    private static String mtHasNewsField = "";
    private static String mtHasCallsField = "";
    private static String mtNewsFragClass = "";
    private static String mtSettingsFragClass = "";
    private static String mtAccountSwitcherMethod = "";
    private static String mtFadeViewField = "";
    private static String mtIsVisibleMethod = "";

    private static String dlgDownloadsItemField = "";
    private static String dlgOverflowItemField = "";
    private static String dlgFabField = "";
    private static String dlgStoriesFabField = "";
    private static String dlgStoriesVisMethod = "";
    private static String dlListField = "";
    private static String dlSparseField = "";
    private static String itemOptAddMethod = "";
    private static String itemOptDividerMethod = "";
    private static String itemOptShowMethod = "";
    private static String chatActivityClass = "";
    private static String dlCancelMethod = "";
    private static String itemOptClass = "";
    private static String itemOptFactoryMethod = "";
    private static String dlMsgFileNameMethod = "";
    private static String dlFileLoaderIsLoadingMethod = "";

    // Weak references to active UI objects
    private static volatile WeakReference<Object> activeMainTabsRef = new WeakReference<>(null);
    private static volatile WeakReference<FrameLayout> activeBottomBarRef = new WeakReference<>(null);
    private static volatile WeakReference<View> activeBottomTabsViewRef = new WeakReference<>(null);
    private static volatile WeakReference<View> activeBottomFadeRef = new WeakReference<>(null);
    private static volatile WeakReference<Object> activeDialogsRef = new WeakReference<>(null);
    private static volatile WeakReference<DownloadsBadgeView> activeDlViewRef = new WeakReference<>(null);
    private static volatile WeakReference<ProxyBadgeView> activeProxyViewRef = new WeakReference<>(null);
    private static final int TAG_COMPACT_ORIG_LP = 0x5647434D;
    private static final int TAG_BOTTOM_BAR_LAYOUT_GUARD = 0x5647424C;
    private static final int TAG_BOTTOM_FOLDERS_PREDRAW = 0x56474246;
    private static final int TAG_BOTTOM_FOLDERS_FADE = 0x56474247;
    private static volatile WeakReference<View> activeBottomFoldersFadeRef = new WeakReference<>(null);
    private static volatile int lastBottomFoldersFadeColor = 0;
    private static volatile boolean allowBottomFoldersTyUpdate = false;
    private static volatile float currentBottomFoldersTy = 0f;
    private static volatile android.animation.ValueAnimator bottomFoldersTyAnimator = null;
    private static volatile int lastLoggedBottomFoldersMode = -1;
    private static volatile int lastLoggedBottomFoldersTargetTop = -1;
    private static final int[] tmpBottomLocA = new int[2];
    private static final int[] tmpBottomLocB = new int[2];
    private static volatile long lastCancelAllScanMs = 0L;
    private static final Map<Class<?>, Method> textMethodCache = new HashMap<>();

    // Event-only Proxy ping state (NO periodic polling!)
    private static final Handler mainHandler = new Handler(Looper.getMainLooper());
    private static volatile long cachedProxyPingMs = Long.MIN_VALUE; // MIN_VALUE = not yet checked, -1 = failed, -2 = proxy off
    private static volatile boolean proxyPingInFlight = false;
    private static volatile boolean networkCallbackRegistered = false;
    private static ConnectivityManager.NetworkCallback networkCallback = null;
    private static Runnable pendingNetworkPing = null;
    private static volatile boolean bottomBarHiddenByScroll = false;
    private static volatile boolean userDraggingDialogs = false;
    private static volatile int scrollDownAccumPx = 0;
    private static volatile int origBottomBarHeight = Integer.MIN_VALUE;
    private static volatile WeakReference<Object> stashedOverflowDialogsRef = new WeakReference<>(null);

    private VortexGramChatList() {}

    // --- Patch-time metadata getters (overwritten by ChatListAndFoldersProPatch.kt) ---

    private static String getMainTabsMeta() {
        String s = "";
        return s;
    }

    private static String getDialogsMeta() {
        String s = "";
        return s;
    }

    // Resolved R8 metadata for Stage 5.2a (Folders & Counters)
    private static volatile String fMsgCtrlClass = "";
    private static volatile String fMsgGetFiltersMethod = "";
    private static volatile String fMsgGetDialogsMethod = "";
    private static volatile String fMsgIsMutedMethod = "";
    private static volatile String fDfIdField = "";
    private static volatile String fDfNameField = "";
    private static volatile String fDfOrderField = "";
    private static volatile String fDfDialogsField = "";
    private static volatile String fDlgUpdateTabsMethod = "";
    private static volatile String fDlgScrollToFilterMethod = "";
    private static volatile String fDelegateDialogsField = "";
    private static volatile String fDfIncludesDialogMethod = "";
    private static volatile String fDfUnreadCountField = "";

    // Stage 5.2b: Virtual Archive tab, Folder quick actions, Blocked Users & Recount
    public static final int ARCHIVE_VIRTUAL_FILTER_ID = 99999;
    private static volatile String fDialogFilterClass = "";
    private static volatile String fDfFlagsField = "";
    private static volatile String fMsgMarkDialogAsReadMethod = "";
    private static volatile String fMsgMarkMentionsReadMethod = "";
    private static volatile String fMsgMarkDialogUnreadMethod = "";
    private static volatile String fMsgLoadDialogsMethod = "";
    private static volatile String fMsgUnblockPeerMethod = "";
    private static volatile String fMsgBlockedPeersField = "";
    private static volatile String fMsgLoadRemoteFiltersMethod = "";
    private static volatile String fPrivacyIsBlockedField = "";
    private static volatile String fDfDialogsOnlyField = "";
    private static volatile String fDlgFilterTabsField = "";
    private static volatile String fDlgUpdateTabsPosMethod = "";
    private static volatile String fDlgUpdateListPaddingMethod = "";
    private static volatile String fTlUpdateDialogFilterClass = "";
    private static volatile String fTlDialogFilterClass = "";

    private static volatile boolean archiveColdLoadRequested = false;
    private static final WeakHashMap<Object, Boolean> fsaButtonAttached = new WeakHashMap<>();
    private static final WeakHashMap<Object, Boolean> blockedButtonAttached = new WeakHashMap<>();

    private static final WeakHashMap<Object, Boolean> startFolderApplied = new WeakHashMap<>();
    private static volatile boolean folderTabsDirty = false;
    private static volatile Field cachedDlgUnreadCountField = null;
    private static volatile Field cachedDlgUnreadMarkField = null;
    private static volatile Field cachedDlgIdField = null;
    private static volatile Field cachedDfUnreadCountField = null;
    private static volatile Method cachedGetAccountInstMethod = null;
    private static volatile Method cachedGetDialogsMethod = null;
    private static volatile Method cachedIsMutedMethod = null;
    private static volatile Method cachedIncludesDialogMethod = null;

    private static String getFoldersMeta() {
        String s = "";
        return s;
    }

    private static void ensureMetaParsed() {
        if (metaParsed) return;
        metaParsed = true;
        try {
            String[] mt = getMainTabsMeta().split("\\|", -1);
            if (mt.length >= 9) {
                mtWrapperField = mt[0];
                mtLayoutField = mt[1];
                mtTabsArrayField = mt[2];
                mtSetVisibleMethod = mt[3];
                mtHasNewsField = mt[4];
                mtHasCallsField = mt[5];
                mtNewsFragClass = mt[6];
                mtSettingsFragClass = mt[7];
                mtAccountSwitcherMethod = mt[8];
                if (mt.length >= 10) mtFadeViewField = mt[9];
                if (mt.length >= 11) mtIsVisibleMethod = mt[10];
            }
            String[] dlg = getDialogsMeta().split("\\|", -1);
            if (dlg.length >= 9) {
                dlgDownloadsItemField = dlg[0];
                dlgOverflowItemField = dlg[1];
                dlgFabField = dlg[2];
                dlListField = dlg[3];
                dlSparseField = dlg[4];
                itemOptAddMethod = dlg[5];
                itemOptDividerMethod = dlg[6];
                itemOptShowMethod = dlg[7];
                chatActivityClass = dlg[8];
                if (dlg.length >= 10) dlCancelMethod = dlg[9];
                if (dlg.length >= 11) itemOptClass = dlg[10];
                if (dlg.length >= 12) itemOptFactoryMethod = dlg[11];
                if (dlg.length >= 13) dlMsgFileNameMethod = dlg[12];
                if (dlg.length >= 14) dlFileLoaderIsLoadingMethod = dlg[13];
                if (dlg.length >= 15) dlgStoriesFabField = dlg[14];
                if (dlg.length >= 16) dlgStoriesVisMethod = dlg[15];
            }
            String[] fl = getFoldersMeta().split("\\|", -1);
            if (fl.length >= 11) {
                fMsgCtrlClass = fl[0];
                fMsgGetFiltersMethod = fl[1];
                fMsgGetDialogsMethod = fl[2];
                fMsgIsMutedMethod = fl[3];
                fDfIdField = fl[4];
                fDfNameField = fl[5];
                fDfOrderField = fl[6];
                fDfDialogsField = fl[7];
                fDlgUpdateTabsMethod = fl[8];
                fDlgScrollToFilterMethod = fl[9];
                fDelegateDialogsField = fl[10];
                if (fl.length >= 12) fDfIncludesDialogMethod = fl[11];
                if (fl.length >= 13) fDfUnreadCountField = fl[12];
                if (fl.length >= 14) fDialogFilterClass = fl[13];
                if (fl.length >= 15) fDfFlagsField = fl[14];
                if (fl.length >= 16) fMsgMarkDialogAsReadMethod = fl[15];
                if (fl.length >= 17) fMsgMarkMentionsReadMethod = fl[16];
                if (fl.length >= 18) fMsgMarkDialogUnreadMethod = fl[17];
                if (fl.length >= 19) fMsgLoadDialogsMethod = fl[18];
                if (fl.length >= 20) fMsgUnblockPeerMethod = fl[19];
                if (fl.length >= 21) fMsgBlockedPeersField = fl[20];
                if (fl.length >= 22) fMsgLoadRemoteFiltersMethod = fl[21];
                if (fl.length >= 23) fPrivacyIsBlockedField = fl[22];
                if (fl.length >= 24) fDfDialogsOnlyField = fl[23];
                if (fl.length >= 25) fDlgFilterTabsField = fl[24];
                if (fl.length >= 26) fDlgUpdateTabsPosMethod = fl[25];
                if (fl.length >= 27) fDlgUpdateListPaddingMethod = fl[26];
                if (fl.length >= 28) fTlUpdateDialogFilterClass = fl[27];
                if (fl.length >= 29) fTlDialogFilterClass = fl[28];
            }
        } catch (Throwable ignored) {}
    }

    // --- Patch flag & telemetry ---

    public static void markChatListPatched() {
        chatListPatched = true;
    }

    public static boolean isChatListPatched() {
        return chatListPatched;
    }


    public static String getBridgeStatus() {
        return "mt=" + mtHookCount.get()
            + ",dlg=" + dlgHookCount.get()
            + ",dl=" + dlBtnCount.get()
            + ",px=" + proxyBtnCount.get()
            + ",pings=" + proxyPingCount.get()
            + ",ovf=" + overflowInjectCount.get()
            + ",fab=" + fabHideCount.get()
            + ",uf=" + unreadFirstSortCount.get()
            + ",eq=" + bottomBarEqualizeCount.get()
            + "," + VortexGramRecentChats.getBridgeStatus();
    }

    // =========================================================================
    // 1. MainTabsActivity Hooks (Bottom Bar mode, tabs mask, long-tap menus)
    // =========================================================================

    public static void onMainTabsCreated(Object mainTabsActivity) {
        if (mainTabsActivity == null || VortexGramPrefs.isHookBypassed()) return;
        ensureMetaParsed();
        mtHookCount.incrementAndGet();
        activeMainTabsRef = new WeakReference<>(mainTabsActivity);
        try {
            Context ctx = getFragmentContext(mainTabsActivity);
            if (ctx == null) return;
            applyBottomBarStyle(ctx, mainTabsActivity);
            applyBottomBarTabsMask(ctx, mainTabsActivity, false);
            installBottomBarLongTapMenus(ctx, mainTabsActivity);
            VortexGramLogManager.d(ctx, TAG + "onMainTabsCreated mode="
                + VortexGramPrefs.getBottomBarMode(ctx)
                + " mask=" + VortexGramPrefs.getBottomBarTabsMask(ctx)
                + " order=" + (VortexGramPrefs.getBottomBarTabsOrder(ctx).isEmpty() ? "stock" : VortexGramPrefs.getBottomBarTabsOrder(ctx))
                + " longTap=" + VortexGramPrefs.isBottomBarLongTapEnabled(ctx));
        } catch (Throwable t) {
            VortexGramLogManager.e(null, TAG + "onMainTabsCreated err", t);
        }
    }

    public static boolean shouldSuppressBottomFade(Object mainTabsActivity) {
        if (mainTabsActivity == null) return false;
        ensureMetaParsed();
        try {
            Context ctx = getFragmentContext(mainTabsActivity);
            if (ctx == null) return false;
            int mode = VortexGramPrefs.getBottomBarMode(ctx);
            boolean suppress = (mode == BOTTOM_BAR_HIDDEN)
                || (mode == BOTTOM_BAR_HIDE_ON_SCROLL && bottomBarHiddenByScroll);
            if (!suppress) return false;
            View fadeView = getFieldAs(mainTabsActivity, mtFadeViewField, View.class);
            if (fadeView != null) {
                activeBottomFadeRef = new WeakReference<>(fadeView);
                fadeView.setAlpha(0f);
                fadeView.setVisibility(View.GONE);
            }
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static void onMainTabsVisibilityUpdated(final Object mainTabsActivity, final boolean animated) {
        if (mainTabsActivity == null || VortexGramPrefs.isHookBypassed()) return;
        ensureMetaParsed();
        mainHandler.post(() -> {
            try {
                Context ctx = getFragmentContext(mainTabsActivity);
                if (ctx == null) return;
                applyBottomBarTabsMask(ctx, mainTabsActivity, animated);
            } catch (Throwable ignored) {}
        });
    }

    /**
     * Creates native ContactsActivity configured for MainTabsActivity's 5th ViewPager slot (position=4)
     * so simultaneous News + Contacts keeps the bottom bar visible and highlighted.
     */
    public static Object createContactsTabFragment() {
        try {
            Bundle args = new Bundle();
            args.putBoolean("needPhonebook", true);
            args.putBoolean("needFinishFragment", false);
            args.putBoolean("hasMainTabs", true);
            Class<?> cls = Class.forName("org.telegram.ui.ContactsActivity");
            return cls.getConstructor(Bundle.class).newInstance(args);
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** Called immediately when user changes bottom bar settings in VortexGramSettingsActivity. */
    public static void refreshActiveBottomBar(Context ctx) {
        if (ctx == null) return;
        mainHandler.post(() -> {
            try {
                Object mt = activeMainTabsRef.get();
                if (mt != null) {
                    applyBottomBarStyle(ctx, mt);
                    applyBottomBarTabsMask(ctx, mt, true);
                    installBottomBarLongTapMenus(ctx, mt);
                }
                Object dlg = activeDialogsRef.get();
                if (dlg != null) {
                    enforceFabVisibility(dlg);
                    ensureHeaderButtons(ctx, dlg);
                }
            } catch (Throwable ignored) {}
        });
    }

    private static void applyBottomBarStyle(Context ctx, Object mainTabsActivity) {
        FrameLayout wrapper = getFieldAs(mainTabsActivity, mtWrapperField, FrameLayout.class);
        if (wrapper == null) return;
        activeBottomBarRef = new WeakReference<>(wrapper);
        if (wrapper.getTag(TAG_BOTTOM_BAR_LAYOUT_GUARD) == null) {
            wrapper.setTag(TAG_BOTTOM_BAR_LAYOUT_GUARD, Boolean.TRUE);
            wrapper.addOnLayoutChangeListener((v, l, t, r, b, oldL, oldT, oldR, oldB) -> {
                if (t != oldT || b != oldB) {
                    Object dlg = activeDialogsRef.get();
                    if (dlg != null) {
                        mainHandler.post(() -> syncFilterTabsBottomPosition(dlg));
                    }
                }
            });
        }

        View fadeView = getFieldAs(mainTabsActivity, mtFadeViewField, View.class);
        if (fadeView != null) {
            activeBottomFadeRef = new WeakReference<>(fadeView);
        }

        // Always keep wrapper (Lff6;->I) at WRAP_CONTENT so One UI 8 bottom nav-bar inset padding
        // never crushes the inner glass tabs bar (Lff6;->J).
        ViewGroup.LayoutParams wrapperLp = wrapper.getLayoutParams();
        if (origBottomBarHeight == Integer.MIN_VALUE && wrapperLp != null) {
            origBottomBarHeight = wrapperLp.height;
        }
        if (wrapperLp != null && origBottomBarHeight != Integer.MIN_VALUE && wrapperLp.height != origBottomBarHeight) {
            wrapperLp.height = origBottomBarHeight;
            wrapper.setLayoutParams(wrapperLp);
        }

        int mode = VortexGramPrefs.getBottomBarMode(ctx);
        bottomBarHiddenByScroll = false;
        wrapper.animate().cancel();
        wrapper.setTranslationY(0f);
        wrapper.setAlpha(1f);

        if (fadeView != null) {
            fadeView.animate().cancel();
            fadeView.setTranslationY(0f);
            fadeView.setAlpha(1f);
        }

        if (mode == BOTTOM_BAR_HIDDEN) {
            wrapper.setVisibility(View.GONE);
            if (fadeView != null) {
                fadeView.setVisibility(View.GONE);
            }
            Object activeDlgHidden = activeDialogsRef.get();
            if (activeDlgHidden != null) {
                mainHandler.post(() -> syncFilterTabsBottomPosition(activeDlgHidden));
            }
            return;
        }
        wrapper.setVisibility(View.VISIBLE);
        if (fadeView != null) {
            fadeView.setVisibility(View.VISIBLE);
        }

        // Compact mode: resize inner GlassTabsView (Lhf6;) from 72dp -> 56dp (independent of nav bar insets),
        // hide tab text labels, and center icons vertically inside each tab (Lwv4;).
        boolean compact = (mode == BOTTOM_BAR_COMPACT);
        View tabsLayoutView = getFieldAs(mainTabsActivity, mtLayoutField, View.class);
        if (tabsLayoutView != null) {
            activeBottomTabsViewRef = new WeakReference<>(tabsLayoutView);
            ViewGroup.LayoutParams tlp = tabsLayoutView.getLayoutParams();
            int wantTabsH = compact ? dp(ctx, 56) : dp(ctx, 72);
            if (tlp != null && tlp.height != wantTabsH) {
                tlp.height = wantTabsH;
                tabsLayoutView.setLayoutParams(tlp);
            }
            int padH = dp(ctx, 12);
            int padV = compact ? dp(ctx, 8) : dp(ctx, 12);
            tabsLayoutView.setPadding(padH, padV, padH, padV);
        }

        Object tabsObj = getFieldRaw(mainTabsActivity, mtTabsArrayField);
        if (tabsObj instanceof View[]) {
            View[] tabs = (View[]) tabsObj;
            for (View tab : tabs) {
                if (tab instanceof ViewGroup) {
                    applyCompactTabChildren((ViewGroup) tab, compact);
                }
            }
        }
        if (tabsLayoutView != null) tabsLayoutView.requestLayout();
        wrapper.requestLayout();
        Object activeDlg = activeDialogsRef.get();
        if (activeDlg != null) {
            mainHandler.post(() -> syncFilterTabsBottomPosition(activeDlg));
        }
    }

    private static void applyCompactTabChildren(ViewGroup vg, boolean compact) {
        for (int i = 0; i < vg.getChildCount(); i++) {
            View child = vg.getChildAt(i);
            if (child instanceof TextView) {
                // Keep unread badge counters small if numeric, hide tab title labels
                CharSequence txt = ((TextView) child).getText();
                boolean looksLikeBadge = txt != null && txt.length() > 0 && txt.length() <= 4
                    && Character.isDigit(txt.charAt(0));
                if (!looksLikeBadge) {
                    child.setVisibility(compact ? View.GONE : View.VISIBLE);
                }
            } else {
                // Center icon / avatar vertically in compact mode, restore original margins otherwise
                ViewGroup.LayoutParams clp = child.getLayoutParams();
                if (clp instanceof FrameLayout.LayoutParams) {
                    FrameLayout.LayoutParams flp = (FrameLayout.LayoutParams) clp;
                    Object saved = child.getTag(TAG_COMPACT_ORIG_LP);
                    int[] orig;
                    if (saved instanceof int[] && ((int[]) saved).length == 3) {
                        orig = (int[]) saved;
                    } else {
                        orig = new int[] { flp.gravity, flp.topMargin, flp.bottomMargin };
                        child.setTag(TAG_COMPACT_ORIG_LP, orig);
                    }
                    if (compact) {
                        flp.gravity = Gravity.CENTER;
                        flp.topMargin = 0;
                        flp.bottomMargin = 0;
                    } else {
                        flp.gravity = orig[0];
                        flp.topMargin = orig[1];
                        flp.bottomMargin = orig[2];
                    }
                    child.setLayoutParams(flp);
                }
                if (child instanceof ViewGroup) {
                    applyCompactTabChildren((ViewGroup) child, compact);
                }
            }
        }
    }

    public static int[] parseBottomBarTabOrder(String raw) {
        int[] result = new int[DEFAULT_BOTTOM_BAR_TAB_ORDER.length];
        boolean[] seen = new boolean[6];
        int pos = 0;
        if (raw != null && !raw.isEmpty()) {
            String[] parts = raw.split(",");
            for (String p : parts) {
                try {
                    int id = Integer.parseInt(p.trim());
                    if ((id == 0 || id == 1 || id == 2 || id == 3 || id == 5) && !seen[id]) {
                        seen[id] = true;
                        result[pos++] = id;
                    }
                } catch (Throwable ignored) {}
            }
        }
        for (int defId : DEFAULT_BOTTOM_BAR_TAB_ORDER) {
            if (!seen[defId] && pos < result.length) {
                seen[defId] = true;
                result[pos++] = defId;
            }
        }
        return result;
    }

    public static String formatBottomBarTabOrder(int[] order) {
        if (order == null || order.length == 0) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < order.length; i++) {
            if (i > 0) sb.append(',');
            sb.append(order[i]);
        }
        return sb.toString();
    }

    private static boolean isTabVisibleInAnimatedLayout(ViewGroup tabsLayout, View child) {
        if (tabsLayout == null || child == null) return false;
        if (child.getVisibility() != View.VISIBLE) return false;
        if (!mtIsVisibleMethod.isEmpty()) {
            try {
                Method m = cachedIsViewVisibleMethod;
                if (m == null) {
                    m = findMethodInHierarchy(tabsLayout.getClass(), mtIsVisibleMethod, View.class);
                    if (m != null) cachedIsViewVisibleMethod = m;
                }
                if (m != null) {
                    Object res = m.invoke(tabsLayout, child);
                    if (res instanceof Boolean) return (Boolean) res;
                }
            } catch (Throwable ignored) {}
        }
        return child.getVisibility() == View.VISIBLE;
    }

    private static TextView findVisibleTabLabel(View tabView) {
        if (!(tabView instanceof ViewGroup)) return null;
        ViewGroup vg = (ViewGroup) tabView;
        for (int i = 0; i < vg.getChildCount(); i++) {
            View ch = vg.getChildAt(i);
            if (ch instanceof TextView && ch.getVisibility() == View.VISIBLE) {
                return (TextView) ch;
            }
        }
        return null;
    }

    /**
     * Hooked at the end of MainTabsLayout.onMeasure(II)V right before AnimatedLinearLayout.a()V.
     * Equalizes widths of all visible bottom bar tabs so icon-to-icon spacing and active capsule
     * margins are strictly uniform in both Standard and Compact modes.
     */
    public static void equalizeBottomBarTabWidths(ViewGroup tabsLayout) {
        if (tabsLayout == null) return;
        ensureMetaParsed();
        try {
            int count = tabsLayout.getChildCount();
            if (count <= 1) return;
            int padL = tabsLayout.getPaddingLeft();
            int padR = tabsLayout.getPaddingRight();
            int padT = tabsLayout.getPaddingTop();
            int padB = tabsLayout.getPaddingBottom();
            int contentW = tabsLayout.getMeasuredWidth() - padL - padR;
            int childH = tabsLayout.getMeasuredHeight() - padT - padB;
            if (contentW <= 0 || childH <= 0) return;

            boolean[] vis = new boolean[count];
            int visibleCount = 0;
            for (int i = 0; i < count; i++) {
                View c = tabsLayout.getChildAt(i);
                boolean v = isTabVisibleInAnimatedLayout(tabsLayout, c);
                vis[i] = v;
                if (v) visibleCount++;
            }
            if (visibleCount <= 1) return;

            int baseW = contentW / visibleCount;
            int rem = contentW % visibleCount;

            // Adaptive font fit for long locales (e.g. German/Ukrainian/Portuguese with 5 tabs in Standard mode):
            // if any visible tab label is wider than equalized cell width (baseW - 4dp), uniformly scale
            // visible labels down (floor 9.5dp) so they fit without ellipsis while keeping stock 12dp on RU/EN.
            float density = tabsLayout.getResources().getDisplayMetrics().density;
            float availTextW = baseW - (4f * density);
            if (availTextW > 0f) {
                float minScale = 1f;
                TextView[] labelViews = new TextView[count];
                for (int i = 0; i < count; i++) {
                    if (!vis[i]) continue;
                    View c = tabsLayout.getChildAt(i);
                    TextView tv = findVisibleTabLabel(c);
                    if (tv != null) {
                        labelViews[i] = tv;
                        CharSequence cs = tv.getText();
                        if (cs != null && cs.length() > 0) {
                            float tw = tv.getPaint().measureText(cs, 0, cs.length());
                            if (tw > availTextW) {
                                float s = availTextW / tw;
                                if (s < minScale) minScale = s;
                            }
                        }
                    }
                }
                if (minScale < 0.99f) {
                    float minTextPx = 9.5f * density;
                    for (int i = 0; i < count; i++) {
                        TextView tv = labelViews[i];
                        if (tv != null) {
                            float targetPx = Math.max(minTextPx, tv.getTextSize() * minScale);
                            if (targetPx < tv.getTextSize() - 0.25f) {
                                tv.setTextSize(TypedValue.COMPLEX_UNIT_PX, targetPx);
                            }
                        }
                    }
                }
            }

            int hSpec = View.MeasureSpec.makeMeasureSpec(childH, View.MeasureSpec.EXACTLY);
            int zeroWSpec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.EXACTLY);
            int visIdx = 0;
            for (int i = 0; i < count; i++) {
                View c = tabsLayout.getChildAt(i);
                if (c == null) continue;
                if (vis[i]) {
                    int w = baseW + (visIdx < rem ? 1 : 0);
                    c.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), hSpec);
                    visIdx++;
                } else {
                    c.measure(zeroWSpec, hSpec);
                }
            }
            bottomBarEqualizeCount.incrementAndGet();
            if (!bottomBarEqualizeLogged) {
                bottomBarEqualizeLogged = true;
                Context ctx = tabsLayout.getContext();
                if (ctx != null) {
                    VortexGramLogManager.i(ctx, TAG + "bottom_bar_equalized visible=" + visibleCount
                        + " contentW=" + contentW + "px tabW=" + baseW + "px");
                }
            }
        } catch (Throwable ignored) {}
    }

    private static void applyBottomBarTabsMask(Context ctx, Object mainTabsActivity, boolean animated) {
        Object tabsLayoutObj = getFieldRaw(mainTabsActivity, mtLayoutField);
        Object tabsObj = getFieldRaw(mainTabsActivity, mtTabsArrayField);
        if (!(tabsLayoutObj instanceof ViewGroup) || !(tabsObj instanceof View[])) return;
        ViewGroup tabsLayout = (ViewGroup) tabsLayoutObj;
        View[] tabs = (View[]) tabsObj;
        if (tabs.length < 6) return;

        int mask = VortexGramPrefs.getBottomBarTabsMask(ctx);
        boolean hasNews = getBooleanField(mainTabsActivity, mtHasNewsField, false);
        lastKnownHasNews = hasNews;
        boolean hasCalls = getBooleanField(mainTabsActivity, mtHasCallsField, false);

        boolean showNews;
        boolean showContacts;
        boolean showSettings;
        boolean showProfile;
        if (mask == TAB_MASK_STOCK) {
            showNews = hasNews;
            showContacts = !hasNews;
            showSettings = true;
            showProfile = true;
        } else {
            showNews = (mask & TAB_BIT_NEWS) != 0;
            showContacts = (mask & TAB_BIT_CONTACTS) != 0;
            showSettings = (mask & TAB_BIT_SETTINGS) != 0;
            showProfile = (mask & TAB_BIT_PROFILE) != 0;
        }

        // Apply custom tab order (or restore stock order when cleared via Reset)
        String rawOrder = VortexGramPrefs.getBottomBarTabsOrder(ctx);
        View[] desiredOrder = new View[6];
        if (rawOrder.isEmpty()) {
            // Stock MainTabsActivity.f0 order: [News(1), Chats(0), Contacts(2), SettingsNoCalls(3), SettingsCalls(4), Profile(5)]
            desiredOrder[0] = tabs[1];
            desiredOrder[1] = tabs[0];
            desiredOrder[2] = tabs[2];
            desiredOrder[3] = tabs[3];
            desiredOrder[4] = tabs[4];
            desiredOrder[5] = tabs[5];
        } else {
            int[] logicalOrder = parseBottomBarTabOrder(rawOrder);
            int idx = 0;
            for (int tabId : logicalOrder) {
                if (tabId == 3) {
                    if (idx < 6) desiredOrder[idx++] = tabs[3];
                    if (idx < 6) desiredOrder[idx++] = tabs[4];
                } else if (tabId >= 0 && tabId < tabs.length) {
                    if (idx < 6) desiredOrder[idx++] = tabs[tabId];
                }
            }
        }

        boolean orderMatches = (tabsLayout.getChildCount() == 6);
        if (orderMatches) {
            for (int i = 0; i < 6; i++) {
                if (desiredOrder[i] == null || tabsLayout.getChildAt(i) != desiredOrder[i]) {
                    orderMatches = false;
                    break;
                }
            }
        }

        boolean reordered = false;
        if (!orderMatches) {
            boolean allNonNull = true;
            for (int i = 0; i < 6; i++) {
                if (desiredOrder[i] == null) {
                    allNonNull = false;
                    break;
                }
            }
            if (allNonNull) {
                for (View v : desiredOrder) {
                    if (v.getParent() == tabsLayout) {
                        tabsLayout.removeView(v);
                    }
                }
                for (View v : desiredOrder) {
                    tabsLayout.addView(v);
                }
                reordered = true;
                VortexGramLogManager.i(ctx, TAG + "bottom_bar_order applied=" + (rawOrder.isEmpty() ? "stock" : rawOrder));
            }
        }

        boolean anim = animated && !reordered;
        invokeSetViewVisible(tabsLayout, tabs[0], true, anim);
        invokeSetViewVisible(tabsLayout, tabs[1], showNews, anim);
        invokeSetViewVisible(tabsLayout, tabs[2], showContacts, anim);
        invokeSetViewVisible(tabsLayout, tabs[3], showSettings && !hasCalls, anim);
        invokeSetViewVisible(tabsLayout, tabs[4], showSettings && hasCalls, anim);
        invokeSetViewVisible(tabsLayout, tabs[5], showProfile, anim);

        if (reordered) {
            tabsLayout.requestLayout();
            tabsLayout.invalidate();
        }


    }

    @SuppressWarnings("unchecked")
    private static void registerLongClickableInTabsLayout(Object tabsLayout, View tab) {
        if (tabsLayout == null || tab == null) return;
        try {
            Class<?> cur = tabsLayout.getClass();
            while (cur != null && cur != Object.class) {
                for (Field f : cur.getDeclaredFields()) {
                    if (f.getType() == HashSet.class) {
                        f.setAccessible(true);
                        Object setObj = f.get(tabsLayout);
                        if (setObj instanceof HashSet) {
                            ((HashSet<Object>) setObj).add(tab);
                            return;
                        }
                    }
                }
                cur = cur.getSuperclass();
            }
        } catch (Throwable ignored) {}
    }

    private static void installBottomBarLongTapMenus(final Context ctx, final Object mainTabsActivity) {
        if (!VortexGramPrefs.isBottomBarLongTapEnabled(ctx)) return;
        Object tabsLayout = getFieldRaw(mainTabsActivity, mtLayoutField);
        Object tabsObj = getFieldRaw(mainTabsActivity, mtTabsArrayField);
        if (!(tabsObj instanceof View[])) return;
        View[] tabs = (View[]) tabsObj;
        if (tabs.length < 4) return;

        // Chats tab (O[0]) keeps Telegram's native s0(View)Z folder picker;
        // VortexGram quick actions are injected directly into s0 via onChatsLongTapMenu().

        // Long-tap Settings tab (O[3] when Calls off, O[4] when Calls on):
        // Register BOTH in Lhf6;->Q HashSet so GlassTabsView does not switch tabs on long press!
        View.OnLongClickListener settingsLongClick = v -> {
            if (!VortexGramPrefs.isBottomBarLongTapEnabled(ctx)) return false;
            v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            showSettingsQuickMenu(ctx, mainTabsActivity, v);
            return true;
        };
        if (tabs[3] != null) {
            registerLongClickableInTabsLayout(tabsLayout, tabs[3]);
            tabs[3].setOnLongClickListener(settingsLongClick);
        }
        if (tabs.length >= 5 && tabs[4] != null) {
            registerLongClickableInTabsLayout(tabsLayout, tabs[4]);
            tabs[4].setOnLongClickListener(settingsLongClick);
        }
    }

    private static Object createNativeItemOptions(Object fragment, View anchor) {
        if (fragment == null || anchor == null || itemOptClass.isEmpty() || itemOptFactoryMethod.isEmpty()) return null;
        try {
            Class<?> optCls = Class.forName(itemOptClass);
            for (Method m : optCls.getDeclaredMethods()) {
                if (itemOptFactoryMethod.equals(m.getName())
                    && java.lang.reflect.Modifier.isStatic(m.getModifiers())
                    && m.getParameterTypes().length == 2
                    && m.getParameterTypes()[0].isInstance(fragment)
                    && m.getParameterTypes()[1] == View.class) {
                    m.setAccessible(true);
                    return m.invoke(null, fragment, anchor);
                }
            }
        } catch (Throwable t) {
            VortexGramLogManager.e(getFragmentContext(fragment), TAG + "createNativeItemOptions err", t);
        }
        return null;
    }

    private static void addNativeItemOption(Object itemOptions, int iconResId, CharSequence title, Runnable action) {
        if (itemOptions == null || itemOptAddMethod.isEmpty()) return;
        try {
            Method addM = itemOptions.getClass().getMethod(
                itemOptAddMethod, int.class, CharSequence.class, Runnable.class, boolean.class
            );
            addM.invoke(itemOptions, iconResId, title, action, false);
        } catch (Throwable ignored) {}
    }

    private static void showNativeItemOptions(Object itemOptions) {
        if (itemOptions == null || itemOptShowMethod.isEmpty()) return;
        try {
            Method showM = itemOptions.getClass().getMethod(itemOptShowMethod);
            showM.invoke(itemOptions);
        } catch (Throwable ignored) {}
    }

    private static int resolveTgDrawable(Context ctx, int fallbackId, String... names) {
        if (ctx != null && names != null) {
            String[] pkgs = new String[] {
                ctx.getPackageName(),
                "org.telegram.messenger.web",
                "org.telegram.messenger"
            };
            for (String name : names) {
                for (String pkg : pkgs) {
                    try {
                        int id = ctx.getResources().getIdentifier(name, "drawable", pkg);
                        if (id != 0) return id;
                    } catch (Throwable ignored) {}
                }
            }
        }
        return fallbackId;
    }

    private static void addNativeItemOptionDrawable(Object itemOptions, Drawable icon, CharSequence title, Runnable action, int fallbackIconResId) {
        if (itemOptions == null) return;
        addNativeItemOption(itemOptions, fallbackIconResId, title, action);
        if (icon != null && title != null) {
            replaceItemOptionIconByTitle(itemOptions, title.toString(), icon);
        }
    }

    private static void replaceItemOptionIconByTitle(Object itemOptions, String targetTitle, Drawable icon) {
        try {
            HashSet<Object> visited = new HashSet<>();
            if (scanObjectForItemIcon(itemOptions, targetTitle, icon, visited, 0)) return;
        } catch (Throwable ignored) {}
    }

    private static boolean scanObjectForItemIcon(Object obj, String targetTitle, Drawable icon, HashSet<Object> visited, int depth) {
        if (obj == null || depth > 2 || !visited.add(obj)) return false;
        if (obj instanceof ViewGroup) {
            if (replaceIconInViewTree((ViewGroup) obj, targetTitle, icon)) return true;
        }
        Class<?> cls = obj.getClass();
        while (cls != null && cls != Object.class) {
            for (Field f : cls.getDeclaredFields()) {
                if (java.lang.reflect.Modifier.isStatic(f.getModifiers())) continue;
                try {
                    f.setAccessible(true);
                    Object val = f.get(obj);
                    if (val instanceof ViewGroup) {
                        if (replaceIconInViewTree((ViewGroup) val, targetTitle, icon)) return true;
                    } else if (val != null && depth < 1
                        && !val.getClass().getName().startsWith("java.")
                        && !val.getClass().getName().startsWith("android.content.")
                        && !val.getClass().getName().startsWith("android.app.")) {
                        if (scanObjectForItemIcon(val, targetTitle, icon, visited, depth + 1)) return true;
                    }
                } catch (Throwable ignored) {}
            }
            cls = cls.getSuperclass();
        }
        return false;
    }

    private static boolean replaceIconInViewTree(ViewGroup group, String targetTitle, Drawable icon) {
        int count = group.getChildCount();
        for (int i = count - 1; i >= 0; i--) {
            View child = group.getChildAt(i);
            if (child instanceof ViewGroup) {
                ViewGroup row = (ViewGroup) child;
                TextView matchedTv = findMatchingTextView(row, targetTitle);
                if (matchedTv != null) {
                    ImageView iv = findFirstImageView(row);
                    if (iv != null) {
                        int tintColor = matchedTv.getCurrentTextColor();
                        icon.setColorFilter(tintColor, android.graphics.PorterDuff.Mode.SRC_IN);
                        iv.setImageDrawable(icon);
                        iv.setColorFilter(tintColor, android.graphics.PorterDuff.Mode.SRC_IN);
                        return true;
                    }
                }
                if (replaceIconInViewTree(row, targetTitle, icon)) return true;
            }
        }
        return false;
    }

    private static TextView findMatchingTextView(ViewGroup row, String targetTitle) {
        int n = row.getChildCount();
        for (int i = 0; i < n; i++) {
            View c = row.getChildAt(i);
            if (c instanceof TextView) {
                CharSequence cs = ((TextView) c).getText();
                if (cs != null && targetTitle.equals(cs.toString())) {
                    return (TextView) c;
                }
            }
        }
        return null;
    }

    private static ImageView findFirstImageView(ViewGroup row) {
        int n = row.getChildCount();
        for (int i = 0; i < n; i++) {
            View c = row.getChildAt(i);
            if (c instanceof ImageView) return (ImageView) c;
        }
        return null;
    }

    private static Drawable createVortexOutlineDrawable(final Context ctx) {
        final int size = dp(ctx, 24);
        final float stroke = dp(ctx, 1.8f);
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(stroke);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setColor(0xFFFFFFFF);
        return new Drawable() {
            @Override
            public void draw(Canvas canvas) {
                android.graphics.Rect b = getBounds();
                float w = b.width() > 0 ? b.width() : size;
                float h = b.height() > 0 ? b.height() : size;
                float l = b.left;
                float t = b.top;
                float pad = w * 0.12f;
                float rad = w * 0.26f;
                RectF box = new RectF(l + pad, t + pad, l + w - pad, t + h - pad);
                canvas.drawRoundRect(box, rad, rad, paint);
                Path vPath = new Path();
                vPath.moveTo(l + w * 0.30f, t + h * 0.33f);
                vPath.lineTo(l + w * 0.50f, t + h * 0.71f);
                vPath.lineTo(l + w * 0.70f, t + h * 0.33f);
                canvas.drawPath(vPath, paint);
            }
            @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
            @Override public void setColorFilter(ColorFilter cf) { paint.setColorFilter(cf); }
            @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
            @Override public int getIntrinsicWidth() { return size; }
            @Override public int getIntrinsicHeight() { return size; }
        };
    }

    private static Drawable createTerminalOutlineDrawable(final Context ctx) {
        final int size = dp(ctx, 24);
        final float stroke = dp(ctx, 1.8f);
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(stroke);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setColor(0xFFFFFFFF);
        return new Drawable() {
            @Override
            public void draw(Canvas canvas) {
                android.graphics.Rect b = getBounds();
                float w = b.width() > 0 ? b.width() : size;
                float h = b.height() > 0 ? b.height() : size;
                float l = b.left;
                float t = b.top;
                float padX = w * 0.10f;
                float padY = h * 0.16f;
                float rad = w * 0.18f;
                RectF box = new RectF(l + padX, t + padY, l + w - padX, t + h - padY);
                canvas.drawRoundRect(box, rad, rad, paint);
                // '>' chevron
                Path chevron = new Path();
                chevron.moveTo(l + w * 0.27f, t + h * 0.39f);
                chevron.lineTo(l + w * 0.43f, t + h * 0.51f);
                chevron.lineTo(l + w * 0.27f, t + h * 0.63f);
                canvas.drawPath(chevron, paint);
                // '_' underscore cursor
                canvas.drawLine(l + w * 0.51f, t + h * 0.63f, l + w * 0.72f, t + h * 0.63f, paint);
            }
            @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
            @Override public void setColorFilter(ColorFilter cf) { paint.setColorFilter(cf); }
            @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
            @Override public int getIntrinsicWidth() { return size; }
            @Override public int getIntrinsicHeight() { return size; }
        };
    }

    /**
     * Hooked inside MainTabsActivity.s0(View)Z right before ItemOptions.show().
     * Preserves Telegram's native folder picker and appends VortexGram quick actions below a divider.
     */
    public static void onChatsLongTapMenu(Object itemOptions) {
        if (itemOptions == null || VortexGramPrefs.isHookBypassed()) return;
        ensureMetaParsed();
        Object mt = activeMainTabsRef.get();
        if (mt == null) return;
        try {
            Context ctx = getFragmentContext(mt);
            if (ctx == null || !VortexGramPrefs.isBottomBarLongTapEnabled(ctx)) return;
            if (itemOptAddMethod.isEmpty()) return;

            if (!itemOptDividerMethod.isEmpty()) {
                try {
                    Method divMethod = itemOptions.getClass().getMethod(itemOptDividerMethod);
                    divMethod.invoke(itemOptions);
                } catch (Throwable ignored) {}
            }
            addNativeItemOption(itemOptions, resolveTgDrawable(ctx, 0x7f0805cd, "msg_archive", "msg_folder"),
                VortexGramLocales.t(ctx, "cl_quick_archive"), () -> openArchiveFragment(mt));
            addNativeItemOption(itemOptions, resolveTgDrawable(ctx, 0x7f08071c, "msg_saved", "msg_fave"),
                VortexGramLocales.t(ctx, "cl_quick_saved"), () -> openSavedMessagesFragment(mt));
            addNativeItemOption(itemOptions, resolveTgDrawable(ctx, 0x7f080578, "msg_contacts", "msg_addcontact"),
                VortexGramLocales.t(ctx, "cl_quick_new_chat"), () -> openContactsFragment(mt));
            VortexGramLogManager.d(ctx, TAG + "injected VortexGram quick actions into native Chats folder menu");
        } catch (Throwable t) {
            VortexGramLogManager.e(null, TAG + "onChatsLongTapMenu err", t);
        }
    }

    private static void showSettingsQuickMenu(Context ctx, Object mainTabsActivity, View anchor) {
        Activity act = getFragmentActivity(mainTabsActivity);
        if (act == null || act.isFinishing()) return;
        Object opts = createNativeItemOptions(mainTabsActivity, anchor);
        if (opts == null) return;
        addNativeItemOptionDrawable(opts, createVortexOutlineDrawable(ctx),
            VortexGramLocales.t(ctx, "title_settings"), () -> openVortexGramSettings(act, null),
            resolveTgDrawable(ctx, 0x7f08067d, "msg_settings", "msg_settings_old"));
        addNativeItemOptionDrawable(opts, createTerminalOutlineDrawable(ctx),
            VortexGramLocales.t(ctx, "sec_logs"), () -> openVortexGramSettings(act, "logs"),
            resolveTgDrawable(ctx, 0x7f0805cd, "msg_info", "msg_log"));
        showNativeItemOptions(opts);
        VortexGramLogManager.d(ctx, TAG + "opened native ItemOptions quick menu for Settings");
    }

    // =========================================================================
    // 2. DialogsActivity Hooks (Header buttons, Scroll-hide, FAB, 3-dots menu)
    // =========================================================================

    public static void onDialogsCreated(Object dialogsActivity) {
        if (dialogsActivity == null) return;
        ensureMetaParsed();
        if (!isMainDialogsList(dialogsActivity)) return;

        dlgHookCount.incrementAndGet();
        activeDialogsRef = new WeakReference<>(dialogsActivity);
        try {
            Context ctx = getFragmentContext(dialogsActivity);
            if (folderTabsDirty) {
                folderTabsDirty = false;
                invokeUpdateFilterTabs(dialogsActivity);
            }
            if (ctx == null) return;
            ensureSafeModeBanner(ctx, dialogsActivity);
            if (VortexGramPrefs.isHookBypassed()) return;
            ensureHeaderButtons(ctx, dialogsActivity);
            enforceFabVisibility(dialogsActivity);
            syncFilterTabsBottomPosition(dialogsActivity);

            if (VortexGramPrefs.isHeaderProxyButtonEnabled(ctx)) {
                registerNetworkCallback(ctx.getApplicationContext());
                if (cachedProxyPingMs == Long.MIN_VALUE) {
                    triggerProxyPing(ctx, dialogsActivity, false);
                }
            }
            VortexGramLogManager.d(ctx, TAG + "onDialogsCreated dlBtn="
                + VortexGramPrefs.isHeaderDownloadsButtonEnabled(ctx)
                + " proxyBtn=" + VortexGramPrefs.isHeaderProxyButtonEnabled(ctx)
                + " hideFab=" + VortexGramPrefs.isHideChatFabEnabled(ctx)
                + " hideStoriesFab=" + VortexGramPrefs.isHideStoriesFabEnabled(ctx));
        } catch (Throwable t) {
            VortexGramLogManager.e(null, TAG + "onDialogsCreated err", t);
        }
    }

    public static void onDialogsResume(Object dialogsActivity) {
        if (dialogsActivity == null || !isMainDialogsList(dialogsActivity)) return;
        ensureMetaParsed();
        activeDialogsRef = new WeakReference<>(dialogsActivity);
        try {
            Context ctx = getFragmentContext(dialogsActivity);
            if (ctx == null) return;
            ensureSafeModeBanner(ctx, dialogsActivity);
            if (VortexGramPrefs.isHookBypassed()) return;
            ensureHeaderButtons(ctx, dialogsActivity);
            updateDownloadsBadge(dialogsActivity);
            enforceFabVisibility(dialogsActivity);
            syncFilterTabsBottomPosition(dialogsActivity);
            Object mt = activeMainTabsRef.get();
            if (mt != null) {
                applyBottomBarStyle(ctx, mt);
            }

            if (VortexGramPrefs.isHeaderProxyButtonEnabled(ctx)) {
                registerNetworkCallback(ctx.getApplicationContext());
                updateProxyBadgeUi(ctx);
                if (cachedProxyPingMs == Long.MIN_VALUE) {
                    triggerProxyPing(ctx, dialogsActivity, false);
                }
            }
        } catch (Throwable ignored) {}
    }


    private static final int TAG_SAFE_MODE_BANNER = 0x5647534D;

    private static void ensureSafeModeBanner(final Context ctx, final Object dialogsActivity) {
        if (!VortexGramPrefs.isSafeModeActive() || ctx == null || dialogsActivity == null) return;
        try {
            final View root = getFragmentView(dialogsActivity);
            if (!(root instanceof ViewGroup)) return;
            final ViewGroup vg = (ViewGroup) root;
            View existing = vg.findViewWithTag(TAG_SAFE_MODE_BANNER);
            if (existing != null) {
                existing.bringToFront();
                return;
            }

            boolean dark = VortexGramOneUi.isDark(ctx);
            int amber = dark ? 0xFFFBBF24 : 0xFFB45309;
            int bgColor = dark ? 0xEB2A1E08 : 0xF2FEF3C7;
            int strokeColor = dark ? 0xCCF59E0B : 0xFFD97706;

            final LinearLayout banner = new LinearLayout(ctx);
            banner.setTag(TAG_SAFE_MODE_BANNER);
            banner.setOrientation(LinearLayout.HORIZONTAL);
            banner.setGravity(Gravity.CENTER_VERTICAL);
            int padH = VortexGramOneUi.dp(ctx, 14);
            int padV = VortexGramOneUi.dp(ctx, 8);
            banner.setPadding(padH, padV, padH, padV);

            android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
            bg.setColor(bgColor);
            bg.setCornerRadius(VortexGramOneUi.dpf(ctx, 14f));
            bg.setStroke(Math.max(1, VortexGramOneUi.dp(ctx, 1)), strokeColor);
            banner.setBackground(bg);
            banner.setElevation(VortexGramOneUi.dpf(ctx, 8f));
            banner.setClickable(true);
            banner.setFocusable(true);

            // Warning dot
            View dot = new View(ctx);
            android.graphics.drawable.GradientDrawable dotBg = new android.graphics.drawable.GradientDrawable();
            dotBg.setShape(android.graphics.drawable.GradientDrawable.OVAL);
            dotBg.setColor(amber);
            dot.setBackground(dotBg);
            LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(
                VortexGramOneUi.dp(ctx, 8), VortexGramOneUi.dp(ctx, 8)
            );
            dotLp.setMarginEnd(VortexGramOneUi.dp(ctx, 10));
            dot.setLayoutParams(dotLp);
            banner.addView(dot);

            TextView tv = new TextView(ctx);
            tv.setText(VortexGramLocales.t(ctx, "safe_mode_banner"));
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            tv.setTextColor(amber);
            tv.setMaxLines(2);
            tv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            banner.addView(tv);

            banner.setOnClickListener(v -> {
                try {
                    Intent intent = new Intent(ctx, VortexGramSettingsActivity.class);
                    intent.putExtra("vg_initial_page", "logs");
                    intent.putExtra("vg_open_safe_mode_dialog", true);
                    if (!(ctx instanceof Activity)) {
                        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    }
                    ctx.startActivity(intent);
                } catch (Throwable ignored) {}
            });

            int statusBarH = 0;
            try {
                int resId = ctx.getResources().getIdentifier("status_bar_height", "dimen", "android");
                if (resId > 0) statusBarH = ctx.getResources().getDimensionPixelSize(resId);
            } catch (Throwable ignored) {}
            final int fallbackTop = statusBarH + VortexGramOneUi.dp(ctx, 54);

            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP
            );
            int marginH = VortexGramOneUi.dp(ctx, 12);
            lp.setMargins(marginH, fallbackTop, marginH, 0);
            vg.addView(banner, lp);
            banner.bringToFront();

            // Align cleanly right below ActionBar once measured
            vg.post(() -> {
                try {
                    Method getAb = dialogsActivity.getClass().getMethod("getActionBar");
                    Object abObj = getAb.invoke(dialogsActivity);
                    if (abObj instanceof View) {
                        int abBottom = ((View) abObj).getBottom();
                        if (abBottom > 0) {
                            ViewGroup.MarginLayoutParams mlp = (ViewGroup.MarginLayoutParams) banner.getLayoutParams();
                            mlp.topMargin = abBottom + VortexGramOneUi.dp(ctx, 2);
                            banner.setLayoutParams(mlp);
                        }
                    }
                    banner.bringToFront();
                } catch (Throwable ignored) {}
            });
        } catch (Throwable t) {
            VortexGramLogManager.w(ctx, TAG + "ensureSafeModeBanner err: " + t);
        }
    }

    public static void onDialogsPause(Object dialogsActivity) {
        // Nothing heavy needed; cached proxy ping stays preserved across chats
    }

    public static void onDialogsDestroy(Object dialogsActivity) {
        if (dialogsActivity == null) return;
        Object current = activeDialogsRef.get();
        if (current == dialogsActivity) {
            activeDialogsRef = new WeakReference<>(null);
            activeDlViewRef = new WeakReference<>(null);
            activeProxyViewRef = new WeakReference<>(null);
        }
    }

    public static void onDownloadsStateChanged(final Object dialogsActivity) {
        if (dialogsActivity == null || !isMainDialogsList(dialogsActivity)) return;
        ensureMetaParsed();
        mainHandler.post(() -> {
            try {
                Context ctx = getFragmentContext(dialogsActivity);
                if (ctx == null || !VortexGramPrefs.isHeaderDownloadsButtonEnabled(ctx)) return;
                View nativeDl = getFieldAs(dialogsActivity, dlgDownloadsItemField, View.class);
                if (nativeDl != null && nativeDl.getVisibility() == View.VISIBLE) {
                    nativeDl.setVisibility(View.GONE);
                }
                updateDownloadsBadge(dialogsActivity);
            } catch (Throwable ignored) {}
        });
    }

    private static final WeakHashMap<View, Boolean> guardedFabs = new WeakHashMap<>();

    private static void applySingleFabGuard(final View fab, final boolean isStoriesFab, final boolean hide) {
        if (fab == null) return;
        if (!Boolean.TRUE.equals(guardedFabs.get(fab))) {
            guardedFabs.put(fab, Boolean.TRUE);
            fab.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
                Context c = v.getContext();
                boolean shouldHide = c != null && (isStoriesFab
                    ? VortexGramPrefs.isHideStoriesFabEnabled(c)
                    : VortexGramPrefs.isHideChatFabEnabled(c));
                if (shouldHide) {
                    if (v.getVisibility() != View.GONE) v.setVisibility(View.GONE);
                    if (v.getAlpha() != 0f) v.setAlpha(0f);
                    if (v.isClickable()) v.setClickable(false);
                }
            });
        }
        if (hide) {
            if (fab.getVisibility() != View.GONE) {
                fabHideCount.incrementAndGet();
            }
            fab.setVisibility(View.GONE);
            fab.setAlpha(0f);
            fab.setClickable(false);
        } else {
            if (fab.getVisibility() == View.GONE) {
                fab.setVisibility(View.VISIBLE);
            }
            if (fab.getAlpha() == 0f) {
                fab.setAlpha(1f);
            }
            fab.setClickable(true);
        }
    }

    public static void enforceFabVisibility(final Object dialogsActivity) {
        if (dialogsActivity == null || !isMainDialogsList(dialogsActivity)) return;
        ensureMetaParsed();
        mainHandler.post(() -> {
            try {
                Context ctx = getFragmentContext(dialogsActivity);
                if (ctx == null) return;
                if (!dlgFabField.isEmpty()) {
                    applySingleFabGuard(
                        getFieldAs(dialogsActivity, dlgFabField, View.class),
                        false,
                        VortexGramPrefs.isHideChatFabEnabled(ctx)
                    );
                }
                if (!dlgStoriesFabField.isEmpty()) {
                    applySingleFabGuard(
                        getFieldAs(dialogsActivity, dlgStoriesFabField, View.class),
                        true,
                        VortexGramPrefs.isHideStoriesFabEnabled(ctx)
                    );
                }
            } catch (Throwable ignored) {}
        });
    }

    public static void refreshDialogsStoriesVisibility() {
        refreshDialogsStoriesVisibility(activeDialogsRef.get());
    }

    public static void refreshDialogsStoriesVisibility(final Object dialogsActivity) {
        if (dialogsActivity == null) return;
        ensureMetaParsed();
        if (dlgStoriesVisMethod.isEmpty()) return;
        mainHandler.post(() -> {
            try {
                Method m = dialogsActivity.getClass().getDeclaredMethod(dlgStoriesVisMethod, boolean.class);
                m.setAccessible(true);
                m.invoke(dialogsActivity, true);
                View fragView = getFragmentView(dialogsActivity);
                if (fragView != null) {
                    fragView.requestLayout();
                }
            } catch (Throwable t) {
                VortexGramLogManager.e(null, TAG + "refreshDialogsStoriesVisibility err", t);
            }
        });
    }

    /**
     * Hooked inside DialogsActivity.g5()V right before ItemOptions.show().
     * When bottom bar is completely hidden (mode == 3), automatically adds
     * Contacts, News, Saved Messages, Archive, Settings, and Accounts so nothing is lost.
     */
    public static void stashDialogsForOverflow(Object dialogsActivity) {
        stashedOverflowDialogsRef = new WeakReference<>(dialogsActivity);
    }

    public static void onDialogsOverflowMenu(Object itemOptions) {
        if (VortexGramPrefs.isHookBypassed()) return;
        Object dialogsActivity = stashedOverflowDialogsRef.get();
        if (dialogsActivity == null) dialogsActivity = activeDialogsRef.get();
        if (dialogsActivity == null || itemOptions == null) return;
        ensureMetaParsed();
        if (!isMainDialogsList(dialogsActivity)) return;
        try {
            Context ctx = getFragmentContext(dialogsActivity);
            if (ctx == null) return;
            int mode = VortexGramPrefs.getBottomBarMode(ctx);
            boolean needBottomBarFallback = (mode == BOTTOM_BAR_HIDDEN);
            boolean needStoriesEntry = (VortexGramPrefs.getStoriesMode(ctx) == VortexGramPrefs.STORIES_MODE_MENU);
            if (!needBottomBarFallback && !needStoriesEntry) return;
            if (itemOptAddMethod.isEmpty()) return;

            Method addMethod = itemOptions.getClass().getMethod(
                itemOptAddMethod, int.class, CharSequence.class, Runnable.class, boolean.class
            );
            if (!itemOptDividerMethod.isEmpty()) {
                try {
                    Method divMethod = itemOptions.getClass().getMethod(itemOptDividerMethod);
                    divMethod.invoke(itemOptions);
                } catch (Throwable ignored) {}
            }

            if (needStoriesEntry) {
                final boolean currentlyRevealed = VortexGramHooks.isStoriesTempRevealed();
                final Object targetDlg = dialogsActivity;
                String storiesLabel = VortexGramLocales.t(ctx, currentlyRevealed ? "stories_menu_hide" : "stories_menu_show");
                int storiesIcon = resolveTgDrawable(ctx, 0x7f0805cd, "msg_stories_archive", "menu_story", "msg_camera", "msg_photos");
                addMethod.invoke(itemOptions, storiesIcon, storiesLabel, (Runnable) () -> {
                    boolean next = !VortexGramHooks.isStoriesTempRevealed();
                    VortexGramHooks.setStoriesTempRevealed(next);
                    VortexGramLogManager.i(ctx, TAG + "stories_menu_toggle revealed=" + next);
                    refreshDialogsStoriesVisibility(targetDlg);
                }, false);
                if (!needBottomBarFallback) {
                    overflowInjectCount.incrementAndGet();
                    return;
                }
            }

            Object mt = activeMainTabsRef.get();
            final Object navHost = (mt != null) ? mt : dialogsActivity;

            // Contacts & Saved Messages are already natively at the top of Telegram's overflow menu;
            // inject only non-duplicated bottom-bar items with native Telegram icons.
            if (!mtNewsFragClass.isEmpty()) {
                addMethod.invoke(itemOptions, resolveTgDrawable(ctx, 0x7f0805cd, "msg_channel", "msg_news", "msg_media"),
                    VortexGramLocales.t(ctx, "cl_tab_news"),
                    (Runnable) () -> openFragmentByClassName(navHost, mtNewsFragClass, false), false);
            }
            addMethod.invoke(itemOptions, resolveTgDrawable(ctx, 0x7f0805cd, "msg_archive", "msg_folder"),
                VortexGramLocales.t(ctx, "cl_quick_archive"),
                (Runnable) () -> openArchiveFragment(navHost), false);
            if (!mtSettingsFragClass.isEmpty()) {
                addMethod.invoke(itemOptions, resolveTgDrawable(ctx, 0x7f08067d, "msg_settings", "msg_settings_old"),
                    VortexGramLocales.t(ctx, "cl_tab_settings"),
                    (Runnable) () -> openFragmentByClassName(navHost, mtSettingsFragClass, true), false);
            }
            if (mt != null && !mtAccountSwitcherMethod.isEmpty()) {
                final View anchor = getFieldAs(dialogsActivity, dlgOverflowItemField, View.class);
                addMethod.invoke(itemOptions, resolveTgDrawable(ctx, 0x7f080707, "msg_groups", "msg_contacts"),
                    VortexGramLocales.t(ctx, "cl_quick_accounts"),
                    (Runnable) () -> openAccountSwitcher(mt, anchor), false);
            }
            addNativeItemOptionDrawable(itemOptions, createVortexOutlineDrawable(ctx),
                VortexGramLocales.t(ctx, "title_settings"),
                () -> {
                    Activity act = getFragmentActivity(navHost);
                    if (act != null) openVortexGramSettings(act, null);
                },
                resolveTgDrawable(ctx, 0x7f08067d, "msg_settings", "msg_settings_old"));

            overflowInjectCount.incrementAndGet();
            VortexGramLogManager.d(ctx, TAG + "injected hidden-bottom-bar fallback items into overflow menu");
        } catch (Throwable t) {
            VortexGramLogManager.e(null, TAG + "onDialogsOverflowMenu err", t);
        }
    }

    // =========================================================================
    // 3. Header Buttons Implementation (Live Downloads + Live Proxy)
    // =========================================================================

    private static void ensureHeaderButtons(Context ctx, Object dialogsActivity) {
        View overflowItem = getFieldAs(dialogsActivity, dlgOverflowItemField, View.class);
        if (overflowItem == null || !(overflowItem.getParent() instanceof LinearLayout)) return;
        LinearLayout menu = (LinearLayout) overflowItem.getParent();

        boolean showDl = VortexGramPrefs.isHeaderDownloadsButtonEnabled(ctx);
        boolean showProxy = VortexGramPrefs.isHeaderProxyButtonEnabled(ctx);

        // --- Downloads button ---
        View existingDl = menu.findViewWithTag(TAG_HEADER_DL);
        if (showDl) {
            View nativeDl = getFieldAs(dialogsActivity, dlgDownloadsItemField, View.class);
            if (nativeDl != null) nativeDl.setVisibility(View.GONE);

            DownloadsBadgeView dlView;
            if (existingDl instanceof DownloadsBadgeView) {
                dlView = (DownloadsBadgeView) existingDl;
                dlView.setVisibility(View.VISIBLE);
            } else {
                dlView = new DownloadsBadgeView(ctx);
                dlView.setTag(TAG_HEADER_DL);
                dlView.setContentDescription(VortexGramLocales.t(ctx, "cl_header_downloads"));
                dlView.setOnClickListener(v -> {
                    v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                    openNativeDownloads(dialogsActivity);
                });
                int insertIdx = Math.max(0, menu.indexOfChild(overflowItem));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(ctx, 46), dp(ctx, 44));
                lp.gravity = Gravity.CENTER_VERTICAL;
                menu.addView(dlView, insertIdx, lp);
                dlBtnCount.incrementAndGet();
            }
            activeDlViewRef = new WeakReference<>(dlView);
            updateDownloadsBadge(dialogsActivity);
        } else if (existingDl != null) {
            existingDl.setVisibility(View.GONE);
        }

        // --- Proxy button ---
        View existingProxy = menu.findViewWithTag(TAG_HEADER_PROXY);
        if (showProxy) {
            ProxyBadgeView pxView;
            if (existingProxy instanceof ProxyBadgeView) {
                pxView = (ProxyBadgeView) existingProxy;
                pxView.setVisibility(View.VISIBLE);
            } else {
                pxView = new ProxyBadgeView(ctx);
                pxView.setTag(TAG_HEADER_PROXY);
                pxView.setContentDescription(VortexGramLocales.t(ctx, "cl_header_proxy"));
                pxView.setOnClickListener(v -> {
                    v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                    if (isProxyEnabledInMainConfig(ctx)) {
                        triggerProxyPing(ctx, dialogsActivity, true);
                    } else {
                        openProxySettingsFragment(dialogsActivity);
                    }
                });
                pxView.setOnLongClickListener(v -> {
                    v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                    openProxySettingsFragment(dialogsActivity);
                    return true;
                });
                int insertIdx = Math.max(0, menu.indexOfChild(overflowItem));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(ctx, 54), dp(ctx, 44));
                lp.gravity = Gravity.CENTER_VERTICAL;
                menu.addView(pxView, insertIdx, lp);
                proxyBtnCount.incrementAndGet();
            }
            activeProxyViewRef = new WeakReference<>(pxView);
            updateProxyBadgeUi(ctx);
        } else if (existingProxy != null) {
            existingProxy.setVisibility(View.GONE);
        }

        // Sync visibility of our custom header buttons with Telegram's search/action mode
        // so no edge ever peeks behind the "Search chats" bar.
        syncHeaderButtonsVisibility(ctx, dialogsActivity, overflowItem);
        installSearchVisibilityObserver(ctx, dialogsActivity, overflowItem);
    }

    private static void installSearchVisibilityObserver(final Context ctx, final Object dialogsActivity, final View overflowItem) {
        if (overflowItem == null) return;
        if (Boolean.TRUE.equals(overflowItem.getTag(0x56475356))) return; // already attached
        overflowItem.setTag(0x56475356, Boolean.TRUE);
        try {
            overflowItem.getViewTreeObserver().addOnPreDrawListener(() -> {
                try {
                    syncHeaderButtonsVisibility(ctx, dialogsActivity, overflowItem);
                } catch (Throwable ignored) {}
                return true;
            });
        } catch (Throwable ignored) {}
    }

    private static void syncHeaderButtonsVisibility(Context ctx, Object dialogsActivity, View overflowItem) {
        boolean searchOpen = isSearchOpen(dialogsActivity, overflowItem);
        DownloadsBadgeView dl = activeDlViewRef.get();
        if (dl != null) {
            int want = (!searchOpen && VortexGramPrefs.isHeaderDownloadsButtonEnabled(ctx)) ? View.VISIBLE : View.GONE;
            if (dl.getVisibility() != want) dl.setVisibility(want);
        }
        ProxyBadgeView px = activeProxyViewRef.get();
        if (px != null) {
            int want = (!searchOpen && VortexGramPrefs.isHeaderProxyButtonEnabled(ctx)) ? View.VISIBLE : View.GONE;
            if (px.getVisibility() != want) px.setVisibility(want);
        }
        if (searchOpen) {
            long now = android.os.SystemClock.uptimeMillis();
            if (now - lastCancelAllScanMs >= 250L) {
                lastCancelAllScanMs = now;
                maybeInjectCancelAllDownloadsButton(ctx, dialogsActivity);
            }
        }
    }

    private static boolean isSearchOpen(Object dialogsActivity, View overflowItem) {
        if (overflowItem != null && (overflowItem.getVisibility() != View.VISIBLE || overflowItem.getAlpha() < 0.5f)) {
            return true;
        }
        try {
            Method getAb = dialogsActivity.getClass().getMethod("getActionBar");
            Object ab = getAb.invoke(dialogsActivity);
            if (ab != null) {
                Method isSearch = ab.getClass().getMethod("isSearchFieldVisible");
                Object res = isSearch.invoke(ab);
                if (res instanceof Boolean && ((Boolean) res).booleanValue()) return true;
                Method isActionMode = ab.getClass().getMethod("isActionModeShowed");
                Object am = isActionMode.invoke(ab);
                if (am instanceof Boolean && ((Boolean) am).booleanValue()) return true;
            }
        } catch (Throwable ignored) {}
        return false;
    }

    // --- Native "Cancel all" button next to "Resume all" / "Pause all" on Downloads tab ---

    private static void maybeInjectCancelAllDownloadsButton(final Context ctx, final Object dialogsActivity) {
        try {
            View root = getFragmentView(dialogsActivity);
            if (!(root instanceof ViewGroup)) return;
            if (countActiveDownloads(dialogsActivity) <= 0) return;
            scanAndInjectCancelAll(ctx, dialogsActivity, (ViewGroup) root);
        } catch (Throwable ignored) {}
    }

    private static CharSequence extractViewText(View v) {
        if (v instanceof TextView) {
            return ((TextView) v).getText();
        }
        if (v instanceof ViewGroup) return null;
        Class<?> cls = v.getClass();
        String name = cls.getName();
        if (name.startsWith("android.")) return null;
        Method m;
        synchronized (textMethodCache) {
            if (textMethodCache.containsKey(cls)) {
                m = textMethodCache.get(cls);
            } else {
                m = null;
                try {
                    Method cand = cls.getMethod("getText");
                    if (CharSequence.class.isAssignableFrom(cand.getReturnType())) {
                        m = cand;
                    }
                } catch (Throwable ignored) {}
                textMethodCache.put(cls, m);
            }
        }
        if (m == null) return null;
        try {
            Object res = m.invoke(v);
            return (res instanceof CharSequence) ? (CharSequence) res : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void scanAndInjectCancelAll(final Context ctx, final Object dialogsActivity, ViewGroup vg) {
        int childCount = vg.getChildCount();
        for (int i = 0; i < childCount; i++) {
            View child = vg.getChildAt(i);
            if (child instanceof ViewGroup) {
                scanAndInjectCancelAll(ctx, dialogsActivity, (ViewGroup) child);
                continue;
            }
            CharSequence cs = extractViewText(child);
            if (cs != null && isResumeOrPauseAllLabel(cs.toString())) {
                View existing = vg.findViewWithTag(TAG_CANCEL_ALL_DL);
                if (existing != null) {
                    existing.setVisibility(View.VISIBLE);
                    return;
                }
                TextView cancelBtn = new TextView(ctx);
                cancelBtn.setTag(TAG_CANCEL_ALL_DL);
                cancelBtn.setText(VortexGramLocales.t(ctx, "cl_cancel_all_dl"));
                cancelBtn.setTextSize(14f);
                cancelBtn.setTextColor(0xFFEF5350);
                cancelBtn.setTypeface(Typeface.DEFAULT_BOLD);
                cancelBtn.setGravity(Gravity.CENTER_VERTICAL);
                cancelBtn.setClickable(true);
                cancelBtn.setFocusable(true);
                cancelBtn.setPadding(dp(ctx, 10), dp(ctx, 4), dp(ctx, 10), dp(ctx, 4));
                cancelBtn.setOnClickListener(v -> {
                    v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                    cancelAllActiveDownloads(ctx, dialogsActivity);
                    v.setVisibility(View.GONE);
                });
                if (vg instanceof FrameLayout) {
                    FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT,
                        Gravity.END | Gravity.CENTER_VERTICAL
                    );
                    int rightWidth = child.getWidth() > 0 ? child.getWidth() : dp(ctx, 124);
                    lp.rightMargin = rightWidth + dp(ctx, 20);
                    vg.addView(cancelBtn, lp);
                } else if (vg instanceof LinearLayout) {
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
                    );
                    lp.gravity = Gravity.CENTER_VERTICAL;
                    lp.setMarginEnd(dp(ctx, 8));
                    vg.addView(cancelBtn, Math.max(0, vg.indexOfChild(child)), lp);
                }
                VortexGramLogManager.d(ctx, TAG + "injected Cancel All button next to " + cs);
                return;
            }
        }
    }

    private static boolean isResumeOrPauseAllLabel(String s) {
        String low = s.trim().toLowerCase(java.util.Locale.ROOT);
        return low.equals("запустить все")
            || low.equals("приостановить все")
            || low.equals("resume all")
            || low.equals("pause all")
            || low.equals("продовжити все")
            || low.equals("призупинити все");
    }

    private static void cancelAllActiveDownloads(Context ctx, Object dialogsActivity) {
        try {
            Method getDlCtrl = dialogsActivity.getClass().getMethod("getDownloadController");
            Object dlCtrl = getDlCtrl.invoke(dialogsActivity);
            if (dlCtrl == null || dlListField.isEmpty()) return;
            Object rawList = getFieldRaw(dlCtrl, dlListField);
            if (!(rawList instanceof ArrayList)) return;
            ArrayList<?> activeCopy = new ArrayList<>((ArrayList<?>) rawList);
            if (activeCopy.isEmpty()) return;
            if (!dlCancelMethod.isEmpty()) {
                Method cancelM = dlCtrl.getClass().getMethod(dlCancelMethod, ArrayList.class);
                cancelM.invoke(dlCtrl, activeCopy);
                VortexGramLogManager.i(ctx, TAG + "cancelled all active downloads: count=" + activeCopy.size());
                updateDownloadsBadge(dialogsActivity);
            }
        } catch (Throwable t) {
            VortexGramLogManager.e(ctx, TAG + "cancelAllActiveDownloads err", t);
        }
    }

    private static void updateDownloadsBadge(Object dialogsActivity) {
        DownloadsBadgeView view = activeDlViewRef.get();
        if (view == null) return;
        int count = countActiveDownloads(dialogsActivity);
        mainHandler.post(() -> {
            DownloadsBadgeView v = activeDlViewRef.get();
            if (v != null) v.setActiveCount(count);
        });
    }

    private static int countActiveDownloads(Object dialogsActivity) {
        try {
            Method getDlCtrl = dialogsActivity.getClass().getMethod("getDownloadController");
            Object dlCtrl = getDlCtrl.invoke(dialogsActivity);
            if (dlCtrl == null) return 0;
            int total = 0;
            if (!dlListField.isEmpty()) {
                Object list = getFieldRaw(dlCtrl, dlListField);
                if (list instanceof ArrayList) {
                    ArrayList<?> items = (ArrayList<?>) list;
                    if (!items.isEmpty() && !dlMsgFileNameMethod.isEmpty() && !dlFileLoaderIsLoadingMethod.isEmpty()) {
                        Method getFl = findMethodInHierarchy(dialogsActivity.getClass(), "getFileLoader");
                        Object fl = getFl != null ? getFl.invoke(dialogsActivity) : null;
                        Method isLoadingM = fl != null ? findMethodInHierarchy(fl.getClass(), dlFileLoaderIsLoadingMethod, String.class) : null;
                        Method getFnameM = null;
                        for (int i = 0; i < items.size(); i++) {
                            Object msg = items.get(i);
                            if (msg == null) continue;
                            if (getFnameM == null) {
                                getFnameM = findMethodInHierarchy(msg.getClass(), dlMsgFileNameMethod);
                            }
                            if (getFnameM != null && isLoadingM != null) {
                                Object fn = getFnameM.invoke(msg);
                                if (fn instanceof String && !((String) fn).isEmpty()) {
                                    Object active = isLoadingM.invoke(fl, fn);
                                    if (Boolean.TRUE.equals(active)) {
                                        total++;
                                    }
                                }
                            }
                        }
                    } else {
                        total += items.size();
                    }
                }
            }
            if (!dlSparseField.isEmpty()) {
                Object sp = getFieldRaw(dlCtrl, dlSparseField);
                if (sp instanceof android.util.SparseArray) {
                    total = Math.max(total, ((android.util.SparseArray<?>) sp).size());
                }
            }
            return total;
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private static void openNativeDownloads(Object dialogsActivity) {
        try {
            View nativeDl = getFieldAs(dialogsActivity, dlgDownloadsItemField, View.class);
            if (nativeDl != null) {
                nativeDl.performClick();
                return;
            }
        } catch (Throwable ignored) {}
    }

    // =========================================================================
    // 4. Event-Only Proxy Ping Engine (Cold start, Network change, Manual tap)
    // =========================================================================

    private static boolean isProxyEnabledInMainConfig(Context ctx) {
        try {
            SharedPreferences sp = ctx.getSharedPreferences("mainconfig", Context.MODE_PRIVATE);
            boolean enabled = sp.getBoolean("proxy_enabled", false);
            String ip = sp.getString("proxy_ip", "");
            return enabled && ip != null && !ip.trim().isEmpty();
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void registerNetworkCallback(final Context appCtx) {
        if (networkCallbackRegistered || appCtx == null) return;
        try {
            ConnectivityManager cm = (ConnectivityManager) appCtx.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return;
            networkCallback = new ConnectivityManager.NetworkCallback() {
                @Override
                public void onAvailable(Network network) {
                    scheduleDebouncedNetworkPing(appCtx);
                }

                @Override
                public void onLost(Network network) {
                    scheduleDebouncedNetworkPing(appCtx);
                }
            };
            cm.registerNetworkCallback(new NetworkRequest.Builder().build(), networkCallback);
            networkCallbackRegistered = true;
        } catch (Throwable ignored) {}
    }

    private static void scheduleDebouncedNetworkPing(final Context appCtx) {
        if (!VortexGramPrefs.isHeaderProxyButtonEnabled(appCtx)) return;
        if (pendingNetworkPing != null) {
            mainHandler.removeCallbacks(pendingNetworkPing);
        }
        pendingNetworkPing = () -> {
            Object dlg = activeDialogsRef.get();
            if (dlg != null && VortexGramPrefs.isHeaderProxyButtonEnabled(appCtx)) {
                triggerProxyPing(appCtx, dlg, false);
            }
        };
        mainHandler.postDelayed(pendingNetworkPing, 1500L);
    }

    private static void triggerProxyPing(final Context ctx, final Object dialogsActivity, final boolean manual) {
        if (!isProxyEnabledInMainConfig(ctx)) {
            cachedProxyPingMs = -2L;
            proxyPingInFlight = false;
            updateProxyBadgeUi(ctx);
            return;
        }
        if (proxyPingInFlight && !manual) return;
        proxyPingInFlight = true;
        updateProxyBadgeUi(ctx);
        proxyPingCount.incrementAndGet();

        try {
            int account = getCurrentAccount(dialogsActivity);
            Class<?> cmClass = Class.forName("org.telegram.tgnet.ConnectionsManager");
            Method getInst = cmClass.getMethod("getInstance", int.class);
            Object cm = getInst.invoke(null, account);
            if (cm == null) {
                finishProxyPing(ctx, -1L);
                return;
            }

            // Structurally locate checkProxy(ProxyInfo, RequestTimeDelegate)J
            Method checkProxyMethod = null;
            for (Method m : cmClass.getMethods()) {
                if ("checkProxy".equals(m.getName()) && m.getParameterTypes().length == 2
                    && m.getParameterTypes()[1].getName().contains("RequestTimeDelegate")) {
                    checkProxyMethod = m;
                    break;
                }
            }
            if (checkProxyMethod == null) {
                finishProxyPing(ctx, -1L);
                return;
            }

            Class<?> proxyInfoClass = checkProxyMethod.getParameterTypes()[0];
            Class<?> delegateClass = checkProxyMethod.getParameterTypes()[1];

            // Load current ProxyInfo from "mainconfig" via static factory(SharedPreferences)
            SharedPreferences sp = ctx.getSharedPreferences("mainconfig", Context.MODE_PRIVATE);
            Object proxyInfo = null;
            for (Method m : proxyInfoClass.getDeclaredMethods()) {
                if (java.lang.reflect.Modifier.isStatic(m.getModifiers())
                    && m.getReturnType() == proxyInfoClass
                    && m.getParameterTypes().length == 1
                    && m.getParameterTypes()[0] == SharedPreferences.class) {
                    m.setAccessible(true);
                    proxyInfo = m.invoke(null, sp);
                    break;
                }
            }
            if (proxyInfo == null) {
                finishProxyPing(ctx, -1L);
                return;
            }

            Object delegate = Proxy.newProxyInstance(
                delegateClass.getClassLoader(),
                new Class<?>[] { delegateClass },
                (proxy, method, args) -> {
                    if ("run".equals(method.getName()) && args != null && args.length == 1 && args[0] instanceof Long) {
                        long ms = ((Long) args[0]).longValue();
                        finishProxyPing(ctx, ms);
                    }
                    return null;
                }
            );

            checkProxyMethod.invoke(cm, proxyInfo, delegate);
            VortexGramLogManager.d(ctx, TAG + "proxy ping triggered (manual=" + manual + ")");

            // Safety timeout (8s) so spinner never gets stuck
            mainHandler.postDelayed(() -> {
                if (proxyPingInFlight) {
                    finishProxyPing(ctx, -1L);
                }
            }, 8000L);
        } catch (Throwable t) {
            VortexGramLogManager.e(ctx, TAG + "triggerProxyPing err", t);
            finishProxyPing(ctx, -1L);
        }
    }

    private static void finishProxyPing(Context ctx, long ms) {
        cachedProxyPingMs = ms;
        proxyPingInFlight = false;
        updateProxyBadgeUi(ctx);
    }

    private static void updateProxyBadgeUi(Context ctx) {
        mainHandler.post(() -> {
            ProxyBadgeView view = activeProxyViewRef.get();
            if (view != null) {
                view.updateState(proxyPingInFlight, cachedProxyPingMs);
            }
        });
    }

    // =========================================================================
    // 5. Native Scroll-to-Hide Bottom Bar (hooked on DialogsActivity OnScrollListener)
    // =========================================================================

    public static void onDialogsScrollStateChanged(int newState) {
        // 1 = RecyclerView.SCROLL_STATE_DRAGGING
        userDraggingDialogs = (newState == 1);
        if (newState == 0) {
            scrollDownAccumPx = 0;
        }
    }

    public static void onDialogsScrolled(View recyclerView, int dx, int dy) {
        if (recyclerView == null) return;
        try {
            Context ctx = recyclerView.getContext();
            if (ctx == null || VortexGramPrefs.getBottomBarMode(ctx) != BOTTOM_BAR_HIDE_ON_SCROLL) return;
            // Always restore when near top of list
            if (!recyclerView.canScrollVertically(-1)) {
                scrollDownAccumPx = 0;
                if (bottomBarHiddenByScroll) animateBottomBarHidden(false);
                return;
            }
            if (dy < -4) {
                scrollDownAccumPx = 0;
                if (bottomBarHiddenByScroll) animateBottomBarHidden(false);
                return;
            }
            // Only hide when user is actively dragging down (ignore programmatic startup scroll!)
            if (userDraggingDialogs && dy > 0) {
                scrollDownAccumPx += dy;
                if (scrollDownAccumPx > dp(ctx, 24) && !bottomBarHiddenByScroll) {
                    animateBottomBarHidden(true);
                }
            }
        } catch (Throwable ignored) {}
    }

    private static void animateBottomBarHidden(boolean hide) {
        FrameLayout bar = activeBottomBarRef.get();
        if (bar == null || bar.getVisibility() != View.VISIBLE) return;
        bottomBarHiddenByScroll = hide;
        int h = bar.getHeight() > 0 ? bar.getHeight() : dp(bar.getContext(), 72);
        float targetY = hide ? (h + dp(bar.getContext(), 44)) : 0f;
        bar.animate()
            .translationY(targetY)
            .alpha(hide ? 0f : 1f)
            .setDuration(180L)
            .setInterpolator(new DecelerateInterpolator())
            .start();
        animateBottomFoldersForBarScroll(hide);
        View fadeView = activeBottomFadeRef.get();
        if (fadeView != null) {
            fadeView.animate().cancel();
            if (!hide && fadeView.getVisibility() != View.VISIBLE) {
                fadeView.setVisibility(View.VISIBLE);
            }
            fadeView.animate()
                .translationY(targetY)
                .alpha(hide ? 0f : 1f)
                .setDuration(180L)
                .setInterpolator(new DecelerateInterpolator())
                .withEndAction(() -> {
                    if (bottomBarHiddenByScroll) {
                        fadeView.setVisibility(View.GONE);
                    }
                })
                .start();
        }
    }

    // =========================================================================
    // 6. Navigation Helpers (100% Native Fragments)
    // =========================================================================

    private static void openProxySettingsFragment(Object fragment) {
        openFragmentByClassName(fragment, "org.telegram.ui.ProxyListActivity", false);
    }

    private static void openContactsFragment(Object fragment) {
        openFragmentByClassName(fragment, "org.telegram.ui.ContactsActivity", true);
    }

    private static void openArchiveFragment(Object fragment) {
        try {
            Object dlg = activeDialogsRef.get();
            Class<?> dlgCls = (dlg != null) ? dlg.getClass() : fragment.getClass();
            Bundle args = new Bundle();
            args.putInt("folderId", 1);
            Constructor<?> ctor = dlgCls.getConstructor(Bundle.class);
            Object archiveFrag = ctor.newInstance(args);
            presentFragment(fragment, archiveFrag);
        } catch (Throwable ignored) {}
    }

    private static void openSavedMessagesFragment(Object fragment) {
        if (fragment == null) return;
        if (chatActivityClass.isEmpty()) {
            VortexGramLogManager.w(getFragmentContext(fragment), TAG + "openSavedMessages: chatActivityClass is empty");
            return;
        }
        try {
            long myId = getMyUserId(fragment);
            if (myId <= 0) {
                VortexGramLogManager.w(getFragmentContext(fragment), TAG + "openSavedMessages: could not resolve client user_id");
                return;
            }
            Bundle args = new Bundle();
            args.putLong("user_id", myId);
            Class<?> cls = Class.forName(chatActivityClass);
            Constructor<?> ctor = cls.getDeclaredConstructor(Bundle.class);
            ctor.setAccessible(true);
            Object chatFrag = ctor.newInstance(args);
            presentFragment(fragment, chatFrag);
        } catch (Throwable t) {
            VortexGramLogManager.e(getFragmentContext(fragment), TAG + "openSavedMessages err", t);
        }
    }

    private static void openFragmentByClassName(Object hostFragment, String className, boolean passNullBundle) {
        if (hostFragment == null || className == null || className.isEmpty()) return;
        try {
            Class<?> cls = Class.forName(className);
            Object target = null;
            if (passNullBundle) {
                try {
                    Constructor<?> ctor = cls.getDeclaredConstructor(Bundle.class);
                    ctor.setAccessible(true);
                    target = ctor.newInstance((Bundle) null);
                } catch (Throwable ignored) {}
            }
            if (target == null) {
                try {
                    Constructor<?> ctor = cls.getDeclaredConstructor();
                    ctor.setAccessible(true);
                    target = ctor.newInstance();
                } catch (Throwable ignored) {}
            }
            if (target == null) {
                Constructor<?> ctor = cls.getDeclaredConstructor(Bundle.class);
                ctor.setAccessible(true);
                target = ctor.newInstance((Bundle) null);
            }
            presentFragment(hostFragment, target);
        } catch (Throwable t) {
            VortexGramLogManager.e(getFragmentContext(hostFragment), TAG + "openFragment err: " + className, t);
        }
    }

    private static void openAccountSwitcher(Object mainTabsActivity, View anchor) {
        if (mainTabsActivity == null || mtAccountSwitcherMethod.isEmpty()) return;
        try {
            Method m = mainTabsActivity.getClass().getDeclaredMethod(mtAccountSwitcherMethod, View.class);
            m.setAccessible(true);
            m.invoke(mainTabsActivity, anchor);
        } catch (Throwable ignored) {}
    }

    private static void openVortexGramSettings(Activity act, String page) {
        try {
            Intent intent = new Intent(act, VortexGramSettingsActivity.class);
            if (page != null) intent.putExtra("vg_initial_page", page);
            act.startActivity(intent);
        } catch (Throwable ignored) {}
    }

    private static void presentFragment(Object hostFragment, Object targetFragment) {
        if (hostFragment == null || targetFragment == null) return;
        // 1. Try MainTabsActivity first if active (DialogsActivity inside MainTabsActivity delegates to parent)
        Object mt = activeMainTabsRef.get();
        if (mt != null && tryInvokePresent(mt, targetFragment)) return;
        // 2. Try hostFragment directly
        if (tryInvokePresent(hostFragment, targetFragment)) return;
        // 3. Fallback to LaunchActivity.presentFragment(BaseFragment)
        Activity act = getFragmentActivity(hostFragment);
        if (act == null && mt != null) act = getFragmentActivity(mt);
        if (act != null && tryInvokePresent(act, targetFragment)) return;
        VortexGramLogManager.i(getFragmentContext(hostFragment), TAG + "presentFragment fallback failed for " + targetFragment.getClass().getName());
    }

    private static boolean tryInvokePresent(Object host, Object target) {
        if (host == null || target == null) return false;
        try {
            for (Method m : host.getClass().getMethods()) {
                if ("presentFragment".equals(m.getName()) && m.getParameterTypes().length == 1
                    && m.getParameterTypes()[0].isInstance(target)) {
                    Object res = m.invoke(host, target);
                    if (res instanceof Boolean) {
                        if (((Boolean) res).booleanValue()) return true;
                    } else {
                        return true;
                    }
                }
            }
        } catch (Throwable ignored) {}
        return false;
    }

    // =========================================================================
    // 7. Custom One UI 8 Header Badge Views (Downloads + Proxy)
    // =========================================================================

    private static final class DownloadsBadgeView extends FrameLayout {
        private final Paint iconPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint ringTrackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint ringProgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint badgeBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint badgeTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF ringRect = new RectF();
        private final Path arrowPath = new Path();
        private int activeCount = 0;
        private float sweepAngle = 0f;

        DownloadsBadgeView(Context ctx) {
            super(ctx);
            setWillNotDraw(false);
            setClickable(true);
            setFocusable(true);
            iconPaint.setStyle(Paint.Style.STROKE);
            iconPaint.setStrokeCap(Paint.Cap.ROUND);
            iconPaint.setStrokeJoin(Paint.Join.ROUND);
            iconPaint.setStrokeWidth(dpf(ctx, 2.15f));

            ringTrackPaint.setStyle(Paint.Style.STROKE);
            ringTrackPaint.setStrokeWidth(dpf(ctx, 2.2f));
            ringTrackPaint.setColor(0x3300A8E8);

            ringProgPaint.setStyle(Paint.Style.STROKE);
            ringProgPaint.setStrokeCap(Paint.Cap.ROUND);
            ringProgPaint.setStrokeWidth(dpf(ctx, 2.2f));
            ringProgPaint.setColor(0xFF00A8E8);

            badgeBgPaint.setStyle(Paint.Style.FILL);
            badgeBgPaint.setColor(0xFF00A8E8);

            badgeTextPaint.setColor(0xFFFFFFFF);
            badgeTextPaint.setTextAlign(Paint.Align.CENTER);
            badgeTextPaint.setTypeface(Typeface.DEFAULT_BOLD);
            badgeTextPaint.setTextSize(dpf(ctx, 10.0f));
        }

        void setActiveCount(int count) {
            this.activeCount = Math.max(0, count);
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            Context ctx = getContext();
            boolean dark = VortexGramOneUi.isDark(ctx);
            iconPaint.setColor(dark ? 0xFFF2F4F8 : 0xFF22262C);

            float cx = getWidth() * 0.5f;
            float cy = getHeight() * 0.53f;
            // Exact top-to-bottom span match with ProxyBadgeView (shield top 5.5dp .. ping chip bottom 41.0dp)
            float r = dpf(ctx, 16.6f);

            if (activeCount > 0) {
                ringRect.set(cx - r, cy - r, cx + r, cy + r);
                canvas.drawOval(ringRect, ringTrackPaint);
                sweepAngle = (sweepAngle + 12f) % 360f;
                canvas.drawArc(ringRect, sweepAngle - 90f, 110f, false, ringProgPaint);
                postInvalidateDelayed(40L);
            }

            // Minimalist One UI download arrow
            float s = dpf(ctx, 7.0f);
            arrowPath.reset();
            arrowPath.moveTo(cx, cy - s);
            arrowPath.lineTo(cx, cy + s * 0.55f);
            arrowPath.moveTo(cx - s * 0.65f, cy + s * 0.05f);
            arrowPath.lineTo(cx, cy + s * 0.65f);
            arrowPath.lineTo(cx + s * 0.65f, cy + s * 0.05f);
            arrowPath.moveTo(cx - s * 0.8f, cy + s * 1.05f);
            arrowPath.lineTo(cx + s * 0.8f, cy + s * 1.05f);
            canvas.drawPath(arrowPath, iconPaint);

            if (activeCount > 0) {
                String label = activeCount > 9 ? "9+" : String.valueOf(activeCount);
                float bx = cx + dpf(ctx, 11.6f);
                float by = cy - dpf(ctx, 11.8f);
                float br = dpf(ctx, 7.8f);
                canvas.drawCircle(bx, by, br, badgeBgPaint);
                Paint.FontMetrics fm = badgeTextPaint.getFontMetrics();
                float textY = by - (fm.ascent + fm.descent) * 0.5f;
                canvas.drawText(label, bx, textY, badgeTextPaint);
            }
        }
    }

    private static final class ProxyBadgeView extends FrameLayout {
        private final Paint shieldPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint badgeBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint badgeTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path shieldPath = new Path();
        private final RectF chipRect = new RectF();
        private boolean checking = false;
        private long pingMs = Long.MIN_VALUE;

        ProxyBadgeView(Context ctx) {
            super(ctx);
            setWillNotDraw(false);
            setClickable(true);
            setLongClickable(true);
            setFocusable(true);

            shieldPaint.setStyle(Paint.Style.STROKE);
            shieldPaint.setStrokeCap(Paint.Cap.ROUND);
            shieldPaint.setStrokeJoin(Paint.Join.ROUND);
            shieldPaint.setStrokeWidth(dpf(ctx, 2.15f));

            badgeBgPaint.setStyle(Paint.Style.FILL);

            badgeTextPaint.setColor(0xFFFFFFFF);
            badgeTextPaint.setTextAlign(Paint.Align.CENTER);
            badgeTextPaint.setTypeface(Typeface.DEFAULT_BOLD);
            badgeTextPaint.setTextSize(dpf(ctx, 10.2f));
        }

        void updateState(boolean checking, long pingMs) {
            this.checking = checking;
            this.pingMs = pingMs;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            Context ctx = getContext();
            boolean dark = VortexGramOneUi.isDark(ctx);

            int statusColor;
            String label;
            if (checking) {
                statusColor = 0xFF00A8E8;
                label = "...";
            } else if (pingMs == -2L) {
                statusColor = dark ? 0xFF6B7280 : 0xFF9CA3AF;
                label = "OFF";
            } else if (pingMs == Long.MIN_VALUE) {
                statusColor = dark ? 0xFF6B7280 : 0xFF9CA3AF;
                label = "--";
            } else if (pingMs < 0L) {
                statusColor = 0xFFEF4444;
                label = "!";
            } else if (pingMs < 120L) {
                statusColor = 0xFF22C55E;
                label = pingMs + "ms";
            } else if (pingMs <= 350L) {
                statusColor = 0xFFF59E0B;
                label = pingMs + "ms";
            } else {
                statusColor = 0xFFEF4444;
                label = pingMs > 999L ? "999+" : (pingMs + "ms");
            }

            float cx = getWidth() * 0.5f;
            float cy = getHeight() * 0.34f;
            float w = dpf(ctx, 7.4f);
            float h = dpf(ctx, 8.4f);

            shieldPaint.setColor(pingMs > 0L ? statusColor : (dark ? 0xFFF2F4F8 : 0xFF22262C));
            shieldPath.reset();
            shieldPath.moveTo(cx, cy - h);
            shieldPath.lineTo(cx + w, cy - h * 0.55f);
            shieldPath.lineTo(cx + w * 0.85f, cy + h * 0.35f);
            shieldPath.quadTo(cx, cy + h * 1.05f, cx, cy + h * 1.05f);
            shieldPath.quadTo(cx, cy + h * 1.05f, cx - w * 0.85f, cy + h * 0.35f);
            shieldPath.lineTo(cx - w, cy - h * 0.55f);
            shieldPath.close();
            canvas.drawPath(shieldPath, shieldPaint);

            // Compact ping chip under shield
            float textW = badgeTextPaint.measureText(label);
            float chipW = Math.max(dpf(ctx, 26f), textW + dpf(ctx, 8f));
            float chipH = dpf(ctx, 14.0f);
            float chipTop = getHeight() - chipH - dpf(ctx, 3.0f);
            chipRect.set(cx - chipW * 0.5f, chipTop, cx + chipW * 0.5f, chipTop + chipH);
            badgeBgPaint.setColor(statusColor);
            canvas.drawRoundRect(chipRect, chipH * 0.5f, chipH * 0.5f, badgeBgPaint);

            Paint.FontMetrics fm = badgeTextPaint.getFontMetrics();
            float textY = chipRect.centerY() - (fm.ascent + fm.descent) * 0.5f;
            canvas.drawText(label, cx, textY, badgeTextPaint);
        }
    }

    // =========================================================================
    // 8. Reflection & Fragment Utilities
    // =========================================================================

    private static boolean isMainDialogsList(Object dialogsActivity) {
        try {
            Method getArgs = dialogsActivity.getClass().getMethod("getArguments");
            Object argsObj = getArgs.invoke(dialogsActivity);
            if (!(argsObj instanceof Bundle)) return true;
            Bundle b = (Bundle) argsObj;
            if (b.getBoolean("onlySelect", false)) return false;
            if (b.getInt("folderId", 0) != 0) return false;
            return true;
        } catch (Throwable ignored) {
            return true;
        }
    }

    private static View getFragmentView(Object fragment) {
        try {
            Method m = fragment.getClass().getMethod("getFragmentView");
            Object v = m.invoke(fragment);
            if (v instanceof View) return (View) v;
        } catch (Throwable ignored) {}
        return getFieldAs(fragment, "fragmentView", View.class);
    }

    private static Context getFragmentContext(Object fragment) {
        try {
            Method m = fragment.getClass().getMethod("getContext");
            Object c = m.invoke(fragment);
            if (c instanceof Context) return (Context) c;
        } catch (Throwable ignored) {}
        return getFragmentActivity(fragment);
    }

    private static Activity getFragmentActivity(Object fragment) {
        try {
            Method m = fragment.getClass().getMethod("getParentActivity");
            Object a = m.invoke(fragment);
            if (a instanceof Activity) return (Activity) a;
        } catch (Throwable ignored) {}
        return null;
    }

    private static int getCurrentAccount(Object fragment) {
        try {
            Method m = fragment.getClass().getMethod("getCurrentAccount");
            Object r = m.invoke(fragment);
            if (r instanceof Integer) return ((Integer) r).intValue();
        } catch (Throwable ignored) {}
        return 0;
    }

    private static long getMyUserId(Object fragment) {
        try {
            Method getUc = fragment.getClass().getMethod("getUserConfig");
            Object uc = getUc.invoke(fragment);
            if (uc != null) {
                // R8-proof: detect TLRPC$User structurally even when repackaged by R8
                for (Field f : uc.getClass().getDeclaredFields()) {
                    if (java.lang.reflect.Modifier.isStatic(f.getModifiers())) continue;
                    if (VortexGramHooks.isTlUserClass(f.getType())) {
                        f.setAccessible(true);
                        Object user = f.get(uc);
                        if (user != null) {
                            Field idField = user.getClass().getField("id");
                            long uid = idField.getLong(user);
                            if (uid > 0) return uid;
                        }
                    }
                }
                for (Method m : uc.getClass().getDeclaredMethods()) {
                    if (m.getParameterTypes().length == 0 && VortexGramHooks.isTlUserClass(m.getReturnType())) {
                        m.setAccessible(true);
                        Object user = m.invoke(uc);
                        if (user != null) {
                            Field idField = user.getClass().getField("id");
                            long uid = idField.getLong(user);
                            if (uid > 0) return uid;
                        }
                    }
                }
            }
        } catch (Throwable t) {
            VortexGramLogManager.e(getFragmentContext(fragment), TAG + "getMyUserId err", t);
        }
        return 0L;
    }

    private static void invokeSetViewVisible(Object tabsLayout, View view, boolean visible, boolean animated) {
        if (tabsLayout == null || view == null || mtSetVisibleMethod.isEmpty()) return;
        try {
            Method m = findMethodInHierarchy(tabsLayout.getClass(), mtSetVisibleMethod,
                View.class, boolean.class, boolean.class);
            if (m != null) {
                m.setAccessible(true);
                m.invoke(tabsLayout, view, visible, animated);
            }
        } catch (Throwable ignored) {}
    }

    private static Method findMethodInHierarchy(Class<?> cls, String name, Class<?>... params) {
        Class<?> cur = cls;
        while (cur != null && cur != Object.class) {
            try {
                Method m = cur.getDeclaredMethod(name, params);
                m.setAccessible(true);
                return m;
            } catch (NoSuchMethodException ignored) {
                cur = cur.getSuperclass();
            }
        }
        return null;
    }

    private static Field findFieldInHierarchy(Class<?> cls, String fieldName) {
        if (cls == null || fieldName == null || fieldName.isEmpty()) return null;
        Class<?> cur = cls;
        while (cur != null && cur != Object.class) {
            try {
                Field f = cur.getDeclaredField(fieldName);
                f.setAccessible(true);
                return f;
            } catch (NoSuchFieldException ignored) {
                cur = cur.getSuperclass();
            }
        }
        return null;
    }

    private static Object getFieldRaw(Object obj, String fieldName) {
        if (obj == null || fieldName == null || fieldName.isEmpty()) return null;
        try {
            Field f = findFieldInHierarchy(obj.getClass(), fieldName);
            return f != null ? f.get(obj) : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    private static <T> T getFieldAs(Object obj, String fieldName, Class<T> type) {
        Object raw = getFieldRaw(obj, fieldName);
        return type.isInstance(raw) ? (T) raw : null;
    }

    private static boolean getBooleanField(Object obj, String fieldName, boolean def) {
        Object raw = getFieldRaw(obj, fieldName);
        return (raw instanceof Boolean) ? ((Boolean) raw).booleanValue() : def;
    }

    private static int dp(Context ctx, float value) {
        return Math.round(dpf(ctx, value));
    }

    private static float dpf(Context ctx, float value) {
        return value * ctx.getResources().getDisplayMetrics().density;
    }

    // =========================================================================
    // 6. Stage 5.2a: Folders, Reorder All Chats, Tab Style, Start Folder, Counters
    // =========================================================================

    public static final class FolderEntry {
        public final int id;
        public final String name;

        public FolderEntry(int id, String name) {
            this.id = id;
            this.name = name;
        }
    }

    private static Object getMessagesControllerFromFragment(Object fragment) {
        if (fragment == null) return null;
        try {
            Method m = findMethodInHierarchy(fragment.getClass(), "getMessagesController");
            if (m != null) return m.invoke(fragment);
        } catch (Throwable ignored) {}
        return null;
    }

    private static Object getActiveMessagesController() {
        ensureMetaParsed();
        Object dlg = activeDialogsRef.get();
        if (dlg != null) {
            Object mc = getMessagesControllerFromFragment(dlg);
            if (mc != null) return mc;
        }
        if (!fMsgCtrlClass.isEmpty()) {
            try {
                Class<?> mcCls = Class.forName(fMsgCtrlClass);
                int acc = 0;
                for (Method m : mcCls.getDeclaredMethods()) {
                    if (java.lang.reflect.Modifier.isStatic(m.getModifiers())
                            && m.getParameterTypes().length == 1
                            && m.getParameterTypes()[0] == int.class
                            && m.getReturnType() == mcCls) {
                        m.setAccessible(true);
                        return m.invoke(null, acc);
                    }
                }
            } catch (Throwable ignored) {}
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private static ArrayList<Object> getFiltersList(Object msgCtrl) {
        if (msgCtrl == null || fMsgGetFiltersMethod.isEmpty()) return null;
        try {
            Method m = findMethodInHierarchy(msgCtrl.getClass(), fMsgGetFiltersMethod);
            if (m != null) {
                Object res = m.invoke(msgCtrl);
                if (res instanceof ArrayList) return (ArrayList<Object>) res;
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private static int getFilterId(Object filter) {
        if (filter == null || fDfIdField.isEmpty()) return -1;
        Object v = getFieldRaw(filter, fDfIdField);
        return (v instanceof Integer) ? (Integer) v : -1;
    }

    private static String getFilterName(Object filter) {
        if (filter == null || fDfNameField.isEmpty()) return "";
        Object v = getFieldRaw(filter, fDfNameField);
        return (v instanceof String) ? (String) v : "";
    }

    private static void setFilterOrder(Object filter, int order) {
        if (filter == null || fDfOrderField.isEmpty()) return;
        try {
            Field f = findFieldInHierarchy(filter.getClass(), fDfOrderField);
            if (f != null) f.setInt(filter, order);
        } catch (Throwable ignored) {}
    }

    public static void refreshFolderTabs(Context ctx) {
        ensureMetaParsed();
        folderTabsDirty = true;
        final Object dlg = activeDialogsRef.get();
        if (dlg != null) {
            mainHandler.post(() -> {
                folderTabsDirty = false;
                invokeUpdateFilterTabs(dlg);
            });
        }
    }

    private static void invokeUpdateFilterTabs(Object dialogsActivity) {
        if (dialogsActivity == null || fDlgUpdateTabsMethod.isEmpty()) return;
        try {
            Method m = findMethodInHierarchy(dialogsActivity.getClass(), fDlgUpdateTabsMethod, boolean.class, boolean.class);
            if (m != null) {
                m.invoke(dialogsActivity, true, false);
            }
        } catch (Throwable t) {
            VortexGramLogManager.e(null, TAG + "invokeUpdateFilterTabs err", t);
        }
    }

    /**
     * Hooked at index 0 of FilterTabsView.addTab(..., isDefault, isLocked) when isDefault == true.
     * Skips adding "All Chats" tab when Hide All Chats is enabled AND the user has at least 1 custom folder.
     */
    public static boolean shouldSkipAllChatsTab(View filterTabsView) {
        if (filterTabsView == null) return false;
        ensureMetaParsed();
        try {
            Context ctx = filterTabsView.getContext();
            if (ctx == null || !VortexGramPrefs.isHideAllChatsEnabled(ctx)) return false;
            Object mc = getActiveMessagesController();
            ArrayList<Object> filters = getFiltersList(mc);
            if (filters == null || filters.size() <= 1) return false;
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * Hooked inside FilterTabsView.addTab right after Emoji + AnimatedEmoji spans are applied.
     * Applies user-selected folder tab style: 0 = Icons+Text, 1 = Icons only, 2 = Text only.
     * Always falls back to non-empty title so no tab ever becomes blank.
     */
    public static CharSequence formatFolderTabTitle(View filterTabsView, CharSequence title, boolean isDefault) {
        if (filterTabsView == null || title == null || title.length() == 0) return title;
        try {
            Context ctx = filterTabsView.getContext();
            if (ctx == null) return title;
            int style = VortexGramPrefs.getFolderTabStyle(ctx);
            if (style == FOLDER_STYLE_ICONS_TEXT) return title;

            if (style == FOLDER_STYLE_ICONS_ONLY) {
                SpannableStringBuilder icons = new SpannableStringBuilder();
                if (title instanceof Spanned) {
                    Spanned sp = (Spanned) title;
                    ReplacementSpan[] spans = sp.getSpans(0, sp.length(), ReplacementSpan.class);
                    if (spans != null && spans.length > 0) {
                        java.util.Arrays.sort(spans, (a, b) -> Integer.compare(sp.getSpanStart(a), sp.getSpanStart(b)));
                        int lastEnd = -1;
                        for (ReplacementSpan span : spans) {
                            int s = sp.getSpanStart(span);
                            int e = sp.getSpanEnd(span);
                            if (s >= lastEnd && e > s) {
                                int dstStart = icons.length();
                                icons.append(sp.subSequence(s, e));
                                icons.setSpan(span, dstStart, icons.length(), sp.getSpanFlags(span));
                                lastEnd = e;
                            }
                        }
                    }
                }
                if (icons.length() > 0) return icons;
                StringBuilder rawEmoji = new StringBuilder();
                String s = title.toString();
                for (int i = 0; i < s.length(); ) {
                    int cp = s.codePointAt(i);
                    int count = Character.charCount(cp);
                    if (isEmojiCodePoint(cp)) {
                        rawEmoji.appendCodePoint(cp);
                    }
                    i += count;
                }
                if (rawEmoji.length() > 0) return rawEmoji.toString();
                if (isDefault) return "\uD83D\uDCAC";
                if (title.toString().equals(VortexGramLocales.t(ctx, "cl_archive_tab_title"))) return "\uD83D\uDCE5";
                return title;
            }

            if (style == FOLDER_STYLE_TEXT_ONLY) {
                SpannableStringBuilder textOnly = new SpannableStringBuilder(title);
                ReplacementSpan[] spans = textOnly.getSpans(0, textOnly.length(), ReplacementSpan.class);
                if (spans != null && spans.length > 0) {
                    java.util.Arrays.sort(spans, (a, b) -> Integer.compare(textOnly.getSpanStart(b), textOnly.getSpanStart(a)));
                    for (ReplacementSpan span : spans) {
                        int s = textOnly.getSpanStart(span);
                        int e = textOnly.getSpanEnd(span);
                        if (s >= 0 && e > s && e <= textOnly.length()) {
                            textOnly.delete(s, e);
                        }
                    }
                }
                StringBuilder cleaned = new StringBuilder();
                String rem = textOnly.toString();
                for (int i = 0; i < rem.length(); ) {
                    int cp = rem.codePointAt(i);
                    int count = Character.charCount(cp);
                    if (!isEmojiCodePoint(cp) && cp != 0xFE0F && cp != 0x200D) {
                        cleaned.appendCodePoint(cp);
                    }
                    i += count;
                }
                String trimmed = cleaned.toString().trim();
                return trimmed.isEmpty() ? title : trimmed;
            }
        } catch (Throwable t) {
            VortexGramLogManager.e(null, TAG + "formatFolderTabTitle err", t);
        }
        return title;
    }

    private static boolean isEmojiCodePoint(int cp) {
        return (cp >= 0x1F300 && cp <= 0x1FAFF)
                || (cp >= 0x2600 && cp <= 0x27BF)
                || (cp >= 0x1F1E6 && cp <= 0x1F1FF)
                || (cp >= 0x2300 && cp <= 0x23FF);
    }

    /**
     * Hooked at index 0 of DialogsActivity$FilterTabsViewDelegate.getTabCounter(int tabId).
     * Returns -1 to use stock Telegram counter, 0 to hide badge, or exact unmuted unread count.
     */
    public static int overrideTabCounter(Object delegate, int tabId) {
        if (delegate == null) return -1;
        ensureMetaParsed();
        try {
            if (fDelegateDialogsField.isEmpty()) return -1;
            Object dlg = getFieldRaw(delegate, fDelegateDialogsField);
            if (dlg == null) return -1;
            Context ctx = getFragmentContext(dlg);
            if (ctx == null) return -1;
            int mode = VortexGramPrefs.getFolderUnreadMode(ctx);
            if (mode == FOLDER_UNREAD_HIDDEN) return 0;

            Object mc = getMessagesControllerFromFragment(dlg);
            if (mc == null) return -1;
            ArrayList<Object> filters = getFiltersList(mc);
            if (filters == null || tabId < 0 || tabId >= filters.size()) return -1;

            Object filter = filters.get(tabId);
            if (filter == null) return -1;
            int filterId = getFilterId(filter);

            if (filterId == ARCHIVE_VIRTUAL_FILTER_ID) {
                ArrayList<?> archDialogs = getDialogsByFolderId(mc, 1);
                if (archDialogs == null) return 0;
                if (mode == FOLDER_UNREAD_STANDARD) {
                    return countAllUnreadInList(archDialogs);
                }
                if (fMsgIsMutedMethod.isEmpty()) return 0;
                if (cachedIsMutedMethod == null) {
                    cachedIsMutedMethod = findIsMutedMethod(mc.getClass(), fMsgIsMutedMethod);
                }
                if (cachedIsMutedMethod == null) return 0;
                int c = countUnmutedUnreadInList(mc, cachedIsMutedMethod, archDialogs, null, null, null);
                return Math.max(0, c);
            }

            if (mode == FOLDER_UNREAD_STANDARD) return -1;
            if (fMsgIsMutedMethod.isEmpty()) return -1;

            if (cachedIsMutedMethod == null) {
                cachedIsMutedMethod = findIsMutedMethod(mc.getClass(), fMsgIsMutedMethod);
            }
            Method isMuted = cachedIsMutedMethod;
            if (isMuted == null) return -1;

            if (filterId == 0) {
                ArrayList<?> mainDialogs = getDialogsByFolderId(mc, 0);
                if (mainDialogs == null) return -1;
                return countUnmutedUnreadInList(mc, isMuted, mainDialogs, null, null, null);
            }

            // Fast-path: if stock total unread count for this folder is 0, unmuted count is guaranteed 0.
            if (!fDfUnreadCountField.isEmpty()) {
                if (cachedDfUnreadCountField == null) {
                    cachedDfUnreadCountField = findFieldInHierarchy(filter.getClass(), fDfUnreadCountField);
                }
                if (cachedDfUnreadCountField != null && cachedDfUnreadCountField.getInt(filter) == 0) {
                    return 0;
                }
            }

            ArrayList<?> filterDialogs = null;
            if (!fDfDialogsField.isEmpty()) {
                Object res = getFieldRaw(filter, fDfDialogsField);
                if (res instanceof ArrayList) filterDialogs = (ArrayList<?>) res;
            }
            if (filterDialogs != null && !filterDialogs.isEmpty()) {
                return countUnmutedUnreadInList(mc, isMuted, filterDialogs, null, null, null);
            }

            // Cold-start fallback: Telegram lazily populates DialogFilter.dialogs only when a folder is visited.
            // Scan already-loaded main (0) and archived (1) dialogs and test unread+unmuted chats with includesDialog.
            if (!fDfIncludesDialogMethod.isEmpty()) {
                if (cachedGetAccountInstMethod == null) {
                    cachedGetAccountInstMethod = findMethodInHierarchy(dlg.getClass(), "getAccountInstance");
                }
                Object accInst = (cachedGetAccountInstMethod != null) ? cachedGetAccountInstMethod.invoke(dlg) : null;
                if (accInst != null) {
                    if (cachedIncludesDialogMethod == null) {
                        cachedIncludesDialogMethod = findIncludesDialogMethod(filter.getClass(), fDfIncludesDialogMethod, accInst.getClass());
                    }
                    if (cachedIncludesDialogMethod != null) {
                        int count = 0;
                        ArrayList<?> mainDialogs = getDialogsByFolderId(mc, 0);
                        if (mainDialogs != null) {
                            int c0 = countUnmutedUnreadInList(mc, isMuted, mainDialogs, filter, cachedIncludesDialogMethod, accInst);
                            if (c0 < 0) return -1;
                            count += c0;
                        }
                        ArrayList<?> archDialogs = getDialogsByFolderId(mc, 1);
                        if (archDialogs != null && !archDialogs.isEmpty()) {
                            int c1 = countUnmutedUnreadInList(mc, isMuted, archDialogs, filter, cachedIncludesDialogMethod, accInst);
                            if (c1 > 0) count += c1;
                        }
                        return count;
                    }
                }
            }
            return (filterDialogs != null) ? 0 : -1;
        } catch (Throwable t) {
            return -1;
        }
    }

    private static ArrayList<?> getDialogsByFolderId(Object mc, int folderId) {
        if (mc == null || fMsgGetDialogsMethod.isEmpty()) return null;
        try {
            if (cachedGetDialogsMethod == null) {
                cachedGetDialogsMethod = findMethodInHierarchy(mc.getClass(), fMsgGetDialogsMethod, int.class);
            }
            if (cachedGetDialogsMethod != null) {
                Object res = cachedGetDialogsMethod.invoke(mc, folderId);
                if (res instanceof ArrayList) return (ArrayList<?>) res;
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private static int countUnmutedUnreadInList(
            Object mc,
            Method isMuted,
            ArrayList<?> dialogs,
            Object filter,
            Method includesDialog,
            Object accInst
    ) throws Throwable {
        int count = 0;
        for (int i = 0; i < dialogs.size(); i++) {
            Object d = dialogs.get(i);
            if (d == null) continue;
            if (cachedDlgUnreadCountField == null) {
                cachedDlgUnreadCountField = findFieldInHierarchy(d.getClass(), "unread_count");
                cachedDlgUnreadMarkField = findFieldInHierarchy(d.getClass(), "unread_mark");
                cachedDlgIdField = findFieldInHierarchy(d.getClass(), "id");
            }
            if (cachedDlgUnreadCountField == null || cachedDlgIdField == null) return -1;
            int unread = cachedDlgUnreadCountField.getInt(d);
            boolean mark = cachedDlgUnreadMarkField != null && cachedDlgUnreadMarkField.getBoolean(d);
            if (unread > 0 || mark) {
                long did = cachedDlgIdField.getLong(d);
                Object mutedObj = isMuted.invoke(mc, did, 0L, null);
                boolean muted = (mutedObj instanceof Boolean) && (Boolean) mutedObj;
                if (!muted) {
                    if (filter != null && includesDialog != null && accInst != null) {
                        Object incObj = includesDialog.invoke(filter, accInst, did, d, Boolean.FALSE);
                        if (!(incObj instanceof Boolean) || !((Boolean) incObj)) continue;
                    }
                    count++;
                }
            }
        }
        return count;
    }

    /**
     * Hooked at index 0 of DialogsActivity.updateFilterTabs(boolean, boolean).
     * 1) Restores local custom folder order (including moved "All Chats") if server sync reset it.
     * 2) Schedules one-time Starting Folder jump on cold start per DialogsActivity instance.
     */
    public static void onBeforeUpdateFilterTabs(Object dialogsActivity) {
        if (dialogsActivity == null || !isMainDialogsList(dialogsActivity)) return;
        ensureMetaParsed();
        try {
            Context ctx = getFragmentContext(dialogsActivity);
            if (ctx == null) return;

            Object mcTabs = getMessagesControllerFromFragment(dialogsActivity);
            ArrayList<Object> filtersTabs = getFiltersList(mcTabs);
            if (mcTabs != null && filtersTabs != null) {
                ensureVirtualArchiveFilter(ctx, dialogsActivity, mcTabs, filtersTabs);
                String savedOrder = VortexGramPrefs.getCustomFolderOrder(ctx);
                if (savedOrder != null && !savedOrder.isEmpty() && filtersTabs.size() > 1) {
                    applySavedFolderOrder(ctx, filtersTabs, savedOrder);
                }
            }

            synchronized (startFolderApplied) {
                if (Boolean.TRUE.equals(startFolderApplied.get(dialogsActivity))) return;
                int startId = VortexGramPrefs.getStartFolderId(ctx);
                if (startId < 0) return;
                if (startId == 0 && VortexGramPrefs.isHideAllChatsEnabled(ctx)) return;
                Object mc = getMessagesControllerFromFragment(dialogsActivity);
                ArrayList<Object> filters = getFiltersList(mc);
                if (filters == null || filters.size() <= 1) return;
                boolean exists = false;
                for (int i = 0; i < filters.size(); i++) {
                    if (getFilterId(filters.get(i)) == startId) {
                        exists = true;
                        break;
                    }
                }
                if (!exists) return;
                startFolderApplied.put(dialogsActivity, Boolean.TRUE);
                final int targetId = startId;
                final WeakReference<Object> dlgRef = new WeakReference<>(dialogsActivity);
                mainHandler.post(() -> {
                    Object dlg = dlgRef.get();
                    if (dlg == null || fDlgScrollToFilterMethod.isEmpty()) return;
                    try {
                        Method m = findMethodInHierarchy(dlg.getClass(), fDlgScrollToFilterMethod, int.class);
                        if (m != null) {
                            m.invoke(dlg, targetId);
                            VortexGramLogManager.i(ctx, TAG + "start_folder applied id=" + targetId);
                        }
                    } catch (Throwable t) {
                        VortexGramLogManager.e(ctx, TAG + "start_folder err", t);
                    }
                });
            }
        } catch (Throwable t) {
            VortexGramLogManager.e(null, TAG + "onBeforeUpdateFilterTabs err", t);
        }
    }

    private static void applySavedFolderOrder(Context ctx, ArrayList<Object> filters, String csv) {
        String[] parts = csv.split(",");
        if (parts.length < 2) return;
        HashMap<Integer, Integer> posMap = new HashMap<>();
        for (int i = 0; i < parts.length; i++) {
            try {
                posMap.put(Integer.parseInt(parts[i].trim()), i);
            } catch (NumberFormatException ignored) {}
        }
        if (posMap.isEmpty()) return;

        boolean needsReorder = false;
        int prevRank = -1;
        for (int i = 0; i < filters.size(); i++) {
            int fid = getFilterId(filters.get(i));
            Integer r = posMap.get(fid);
            int rank = (r != null) ? r : (1000 + i);
            if (rank < prevRank) {
                needsReorder = true;
                break;
            }
            prevRank = rank;
        }
        if (!needsReorder) return;

        ArrayList<Object> copy = new ArrayList<>(filters);
        java.util.Collections.sort(copy, (a, b) -> {
            int idA = getFilterId(a);
            int idB = getFilterId(b);
            Integer rA = posMap.get(idA);
            Integer rB = posMap.get(idB);
            int kA = (rA != null) ? rA : 10000;
            int kB = (rB != null) ? rB : 10000;
            return Integer.compare(kA, kB);
        });
        filters.clear();
        for (int i = 0; i < copy.size(); i++) {
            Object f = copy.get(i);
            setFilterOrder(f, i);
            filters.add(f);
        }
        VortexGramLogManager.i(ctx, TAG + "restored custom folder order (" + csv + ")");
    }

    /**
     * Called after user drags folders in FilterTabsView or saves order in FiltersSetupActivity.
     * Persists the current folder ID sequence locally so non-Premium "All Chats" position survives restarts.
     */
    public static void onLocalFolderOrderChanged(Object source) {
        ensureMetaParsed();
        try {
            Context ctx = null;
            Object mc = null;
            if (source instanceof View) {
                ctx = ((View) source).getContext();
                mc = getActiveMessagesController();
            } else if (source != null) {
                ctx = getFragmentContext(source);
                mc = getMessagesControllerFromFragment(source);
            }
            if (mc == null) mc = getActiveMessagesController();
            if (ctx == null) {
                Object dlg = activeDialogsRef.get();
                if (dlg != null) ctx = getFragmentContext(dlg);
            }
            if (ctx == null || mc == null) return;
            ArrayList<Object> filters = getFiltersList(mc);
            if (filters == null || filters.size() < 2) return;
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < filters.size(); i++) {
                int fid = getFilterId(filters.get(i));
                if (fid == ARCHIVE_VIRTUAL_FILTER_ID) continue;
                if (sb.length() > 0) sb.append(',');
                sb.append(fid);
            }
            String csv = sb.toString();
            VortexGramPrefs.setCustomFolderOrder(ctx, csv);
            VortexGramLogManager.i(ctx, TAG + "saved custom folder order=" + csv);
        } catch (Throwable t) {
            VortexGramLogManager.e(null, TAG + "onLocalFolderOrderChanged err", t);
        }
    }

    /**
     * Returns user's live folders for the Starting Folder selector in VortexGram Settings.
     */
    public static ArrayList<FolderEntry> getAvailableFoldersForSettings(Context ctx) {
        ensureMetaParsed();
        ArrayList<FolderEntry> result = new ArrayList<>();
        try {
            Object mc = getActiveMessagesController();
            ArrayList<Object> filters = getFiltersList(mc);
            if (filters != null) {
                for (int i = 0; i < filters.size(); i++) {
                    Object f = filters.get(i);
                    int fid = getFilterId(f);
                    if (fid < 0 || fid == ARCHIVE_VIRTUAL_FILTER_ID) continue;
                    String name = (fid == 0)
                            ? VortexGramLocales.t(ctx, "cl_folder_all_chats")
                            : getFilterName(f);
                    if (name == null || name.trim().isEmpty()) {
                        name = "#" + fid;
                    }
                    result.add(new FolderEntry(fid, name));
                }
            }
        } catch (Throwable ignored) {}
        return result;
    }

    /**
     * Stage 5.2a fix2: Hooked in MainTabsActivity.s0(View)Z right after getMessagesController().getDialogFilters().
     * Returns a shallow copy without "All Chats" (id == 0) when Hide All Chats is enabled and >1 folders exist.
     */
    public static ArrayList<Object> filterFoldersForLongTap(Object mainTabsActivity, ArrayList<Object> filters) {
        if (filters == null || filters.size() <= 1 || mainTabsActivity == null) return filters;
        ensureMetaParsed();
        try {
            Context ctx = getFragmentContext(mainTabsActivity);
            boolean hideAll = (ctx != null) && VortexGramPrefs.isHideAllChatsEnabled(ctx);
            ArrayList<Object> out = new ArrayList<>(filters.size());
            for (int i = 0; i < filters.size(); i++) {
                Object f = filters.get(i);
                int fid = getFilterId(f);
                if (fid == ARCHIVE_VIRTUAL_FILTER_ID) continue;
                if (hideAll && fid == 0) continue;
                out.add(f);
            }
            return out.isEmpty() ? filters : out;
        } catch (Throwable ignored) {
            return filters;
        }
    }

    /**
     * Stage 5.2a fix2: Smart Back press from Starting Folder (invoked == true).
     */
    public static int handleFolderBackPressed(Object dialogsActivity, int curTabId, int firstTabId) {
        return evalFolderBackPressed(dialogsActivity, true, curTabId, firstTabId);
    }

    /**
     * Stage 5.2a fix2: Smart Back press probe for Android 16 predictive back (invoked == false).
     */
    public static int probeFolderBackPressed(Object dialogsActivity, int curTabId, int firstTabId) {
        return evalFolderBackPressed(dialogsActivity, false, curTabId, firstTabId);
    }

    private static int evalFolderBackPressed(Object dialogsActivity, boolean invoked, int curTabId, int firstTabId) {
        if (dialogsActivity == null || !isMainDialogsList(dialogsActivity)) return 0;
        ensureMetaParsed();
        try {
            Context ctx = getFragmentContext(dialogsActivity);
            if (ctx == null) return 0;
            int startId = VortexGramPrefs.getStartFolderId(ctx);
            if (startId < 0) return 0;
            if (startId == 0 && VortexGramPrefs.isHideAllChatsEnabled(ctx)) return 0;
            Object mc = getMessagesControllerFromFragment(dialogsActivity);
            ArrayList<Object> filters = getFiltersList(mc);
            if (filters == null || filters.size() <= 1) return 0;

            boolean startExists = false;
            for (int i = 0; i < filters.size(); i++) {
                if (getFilterId(filters.get(i)) == startId) {
                    startExists = true;
                    break;
                }
            }
            if (!startExists) return 0;

            int curFilterId = (curTabId >= 0 && curTabId < filters.size())
                    ? getFilterId(filters.get(curTabId))
                    : -1;
            if (curFilterId == startId) {
                return -1;
            }
            if (invoked && !fDlgScrollToFilterMethod.isEmpty()) {
                Method m = findMethodInHierarchy(dialogsActivity.getClass(), fDlgScrollToFilterMethod, int.class);
                if (m != null) {
                    m.invoke(dialogsActivity, startId);
                    return 1;
                }
            }
            return 1;
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private static volatile int cachedTabCounterActiveColor = 0;
    private static volatile int cachedTabCounterInactiveColor = 0;
    private static volatile long cachedTabCounterColorAtMs = 0L;

    public static void invalidateTabCounterColorCache() {
        cachedTabCounterColorAtMs = 0L;
    }

    /**
     * Hooked in FilterTabsView$TabView.onDraw(Canvas) right before drawRoundRect.
     * In "Unmuted only" mode, softly tints inactive folder counter badges toward the live
     * theme active counter color (68% active + 32% inactive, preserving alpha and swipe
     * interpolation progress) using real Theme.getColor values instead of chroma heuristics,
     * so Monet palettes, stock Telegram accent changes, and folder swipes never wash out or
     * drift the badge colors.
     */
    public static void tintUnmutedTabCounter(View tabView, Paint counterPaint) {
        if (tabView == null || counterPaint == null) return;
        try {
            Context ctx = tabView.getContext();
            if (ctx == null || VortexGramPrefs.getFolderUnreadMode(ctx) != FOLDER_UNREAD_UNMUTED) return;

            long now = android.os.SystemClock.uptimeMillis();
            int activeColor = cachedTabCounterActiveColor;
            int inactiveColor = cachedTabCounterInactiveColor;
            if (now - cachedTabCounterColorAtMs >= 120L || activeColor == 0 || inactiveColor == 0) {
                activeColor = VortexGramHooks.getTelegramThemeColor(ctx, "chats_tabUnreadActiveBackground", 0);
                inactiveColor = VortexGramHooks.getTelegramThemeColor(ctx, "chats_tabUnreadUnactiveBackground", 0);
                cachedTabCounterActiveColor = activeColor;
                cachedTabCounterInactiveColor = inactiveColor;
                cachedTabCounterColorAtMs = now;
            }
            if (activeColor == 0 || inactiveColor == 0) return;

            int aR = (activeColor >> 16) & 0xFF;
            int aG = (activeColor >> 8) & 0xFF;
            int aB = activeColor & 0xFF;
            int iR = (inactiveColor >> 16) & 0xFF;
            int iG = (inactiveColor >> 8) & 0xFF;
            int iB = inactiveColor & 0xFF;

            int dr = aR - iR;
            int dg = aG - iG;
            int db = aB - iB;
            int len2 = dr * dr + dg * dg + db * db;
            if (len2 == 0) return;

            int cur = counterPaint.getColor();
            int alpha = counterPaint.getAlpha();
            int cR = (cur >> 16) & 0xFF;
            int cG = (cur >> 8) & 0xFF;
            int cB = cur & 0xFF;

            float t = ((cR - iR) * dr + (cG - iG) * dg + (cB - iB) * db) / (float) len2;
            if (t < 0f) t = 0f;
            else if (t > 1f) t = 1f;

            // Inactive (t=0) -> 68% active + 32% inactive; Active (t=1) -> 100% active.
            float w = 0.68f + 0.32f * t;
            int nr = Math.round(iR + dr * w);
            int ng = Math.round(iG + dg * w);
            int nb = Math.round(iB + db * w);
            if (nr < 0) nr = 0; else if (nr > 255) nr = 255;
            if (ng < 0) ng = 0; else if (ng > 255) ng = 255;
            if (nb < 0) nb = 0; else if (nb > 255) nb = 255;
            counterPaint.setColor((alpha << 24) | (nr << 16) | (ng << 8) | nb);
        } catch (Throwable ignored) {}
    }

    // =========================================================================
    // Stage 5.2b: Virtual Archive Tab, 1-Tap Folder Utilities, Blocked Users & Recount
    // =========================================================================

    private static int countAllUnreadInList(ArrayList<?> dialogs) {
        if (dialogs == null) return 0;
        int count = 0;
        try {
            for (int i = 0; i < dialogs.size(); i++) {
                Object d = dialogs.get(i);
                if (d == null) continue;
                if (cachedDlgUnreadCountField == null) {
                    cachedDlgUnreadCountField = findFieldInHierarchy(d.getClass(), "unread_count");
                    cachedDlgUnreadMarkField = findFieldInHierarchy(d.getClass(), "unread_mark");
                    cachedDlgIdField = findFieldInHierarchy(d.getClass(), "id");
                }
                if (cachedDlgUnreadCountField == null) return 0;
                int unread = cachedDlgUnreadCountField.getInt(d);
                boolean mark = cachedDlgUnreadMarkField != null && cachedDlgUnreadMarkField.getBoolean(d);
                if (unread > 0 || mark) count++;
            }
        } catch (Throwable ignored) {}
        return count;
    }

    private static void ensureVirtualArchiveFilter(Context ctx, Object dialogsActivity, Object mc, ArrayList<Object> filters) {
        boolean enabled = VortexGramPrefs.isArchiveAsTabEnabled(ctx);
        int existingIdx = -1;
        for (int i = 0; i < filters.size(); i++) {
            if (getFilterId(filters.get(i)) == ARCHIVE_VIRTUAL_FILTER_ID) {
                existingIdx = i;
                break;
            }
        }
        if (!enabled) {
            if (existingIdx >= 0) {
                filters.remove(existingIdx);
            }
            return;
        }
        if (fDialogFilterClass.isEmpty() || fDfIdField.isEmpty() || fDfNameField.isEmpty()) return;

        ArrayList<?> archDialogs = getDialogsByFolderId(mc, 1);
        if ((archDialogs == null || archDialogs.isEmpty()) && !archiveColdLoadRequested) {
            archiveColdLoadRequested = true;
            triggerArchiveColdLoad(mc);
        }

        Object virtFilter = null;
        if (existingIdx >= 0) {
            virtFilter = filters.get(existingIdx);
        } else {
            try {
                Class<?> dfCls = Class.forName(fDialogFilterClass);
                Constructor<?> ctor = dfCls.getDeclaredConstructor();
                ctor.setAccessible(true);
                virtFilter = ctor.newInstance();
                Field idF = findFieldInHierarchy(dfCls, fDfIdField);
                if (idF != null) idF.setInt(virtFilter, ARCHIVE_VIRTUAL_FILTER_ID);
                if (!fDfFlagsField.isEmpty()) {
                    Field flF = findFieldInHierarchy(dfCls, fDfFlagsField);
                    if (flF != null) flF.setInt(virtFilter, 0);
                }
                setFilterOrder(virtFilter, filters.size());
                filters.add(virtFilter);
            } catch (Throwable t) {
                VortexGramLogManager.e(ctx, TAG + "createVirtualArchive err", t);
                return;
            }
        }

        if (virtFilter != null) {
            try {
                String title = VortexGramLocales.t(ctx, "cl_archive_tab_title");
                Field nameF = findFieldInHierarchy(virtFilter.getClass(), fDfNameField);
                if (nameF != null && !title.equals(nameF.get(virtFilter))) {
                    nameF.set(virtFilter, title);
                }
                if (!fDfUnreadCountField.isEmpty()) {
                    Field ucF = findFieldInHierarchy(virtFilter.getClass(), fDfUnreadCountField);
                    if (ucF != null) {
                        ucF.setInt(virtFilter, countAllUnreadInList(archDialogs));
                    }
                }
                populateFilterDialogLists(virtFilter, archDialogs);
            } catch (Throwable ignored) {}
        }
    }

    @SuppressWarnings("unchecked")
    private static void populateFilterDialogLists(Object filter, ArrayList<?> archDialogs) {
        if (filter == null) return;
        ArrayList<Object> copy = (archDialogs != null) ? new ArrayList<>(archDialogs) : new ArrayList<>();
        try {
            if (!fDfDialogsField.isEmpty()) {
                Field kF = findFieldInHierarchy(filter.getClass(), fDfDialogsField);
                if (kF != null) {
                    Object cur = kF.get(filter);
                    if (cur instanceof ArrayList) {
                        ArrayList<Object> list = (ArrayList<Object>) cur;
                        list.clear();
                        list.addAll(copy);
                    } else {
                        kF.set(filter, new ArrayList<>(copy));
                    }
                }
            }
            if (!fDfDialogsOnlyField.isEmpty()) {
                Field lF = findFieldInHierarchy(filter.getClass(), fDfDialogsOnlyField);
                if (lF != null) {
                    Object cur = lF.get(filter);
                    if (cur instanceof ArrayList) {
                        ArrayList<Object> list = (ArrayList<Object>) cur;
                        list.clear();
                        list.addAll(copy);
                    } else {
                        lF.set(filter, new ArrayList<>(copy));
                    }
                }
            }
        } catch (Throwable ignored) {}
    }

    private static void triggerArchiveColdLoad(Object mc) {
        if (mc == null || fMsgLoadDialogsMethod.isEmpty()) return;
        try {
            for (Method m : mc.getClass().getDeclaredMethods()) {
                if (!fMsgLoadDialogsMethod.equals(m.getName())) continue;
                Class<?>[] p = m.getParameterTypes();
                if (p.length == 5 && p[0] == int.class && p[1] == int.class && p[2] == int.class && p[3] == boolean.class) {
                    m.setAccessible(true);
                    m.invoke(mc, 1, 0, 100, true, null);
                    return;
                }
            }
        } catch (Throwable ignored) {}
    }

    /**
     * Hooked inside DialogsActivity.getDialogsArray(IIIZ) right after reading filter.k / filter.l.
     * For our local virtual Archive tab (id == 99999), syncs filter lists and returns live getDialogs(1).
     */
    public static ArrayList<?> resolveVirtualArchiveDialogs(Object filter) {
        if (filter == null) return null;
        ensureMetaParsed();
        try {
            if (getFilterId(filter) != ARCHIVE_VIRTUAL_FILTER_ID) return null;
            Object mc = getActiveMessagesController();
            ArrayList<?> arch = getDialogsByFolderId(mc, 1);
            if ((arch == null || arch.isEmpty()) && !archiveColdLoadRequested) {
                archiveColdLoadRequested = true;
                triggerArchiveColdLoad(mc);
            }
            populateFilterDialogLists(filter, arch);
            return applyUnreadFirst((arch != null) ? arch : new ArrayList<>());
        } catch (Throwable ignored) {
            return null;
        }
    }

    /**
     * Hooked at index 0 of FiltersSetupActivity.updateRows(Z)V and saveOrder(...)V.
     * Guarantees virtual Archive (99999) never appears in FiltersSetupActivity or writes to cache4.db / server.
     */
    public static void stripVirtualArchiveFromFilters(Object fragment) {
        ensureMetaParsed();
        try {
            Object mc = (fragment != null) ? getMessagesControllerFromFragment(fragment) : null;
            if (mc == null) mc = getActiveMessagesController();
            ArrayList<Object> filters = getFiltersList(mc);
            if (filters == null) return;
            for (int i = filters.size() - 1; i >= 0; i--) {
                if (getFilterId(filters.get(i)) == ARCHIVE_VIRTUAL_FILTER_ID) {
                    filters.remove(i);
                }
            }
        } catch (Throwable ignored) {}
    }

    /**
     * Hooked right before sending TL_messages_updateDialogFiltersOrder to Telegram servers.
     * Double-guard: strips virtual Archive ID 99999 from request.order.
     */
    public static void stripVirtualArchiveOrder(Object updateOrderReq) {
        if (updateOrderReq == null) return;
        try {
            Field orderF = findFieldInHierarchy(updateOrderReq.getClass(), "order");
            if (orderF == null) return;
            Object listObj = orderF.get(updateOrderReq);
            if (listObj instanceof ArrayList) {
                ArrayList<?> list = (ArrayList<?>) listObj;
                for (int i = list.size() - 1; i >= 0; i--) {
                    Object item = list.get(i);
                    if (item instanceof Integer && ((Integer) item) == ARCHIVE_VIRTUAL_FILTER_ID) {
                        list.remove(i);
                    }
                }
            }
        } catch (Throwable ignored) {}
    }

    /**
     * Hooked at index 0 of DialogsActivity$FilterTabsViewDelegate.onTabLongPressed(TabView)Z.
     * For virtual Archive tab, opens a dedicated local menu (Mark all read + Hide Archive tab)
     * so Telegram's server Edit/Delete Folder menu is never shown for 99999.
     */
    public static boolean handleVirtualArchiveLongPress(Object delegate, Object tabViewObj) {
        if (delegate == null || !(tabViewObj instanceof View)) return false;
        ensureMetaParsed();
        try {
            if (fDelegateDialogsField.isEmpty()) return false;
            Object dlg = getFieldRaw(delegate, fDelegateDialogsField);
            if (dlg == null) return false;
            Object mc = getMessagesControllerFromFragment(dlg);
            ArrayList<Object> filters = getFiltersList(mc);
            int tabId = ((View) tabViewObj).getId();
            if (filters == null || tabId < 0 || tabId >= filters.size()) return false;
            Object filter = filters.get(tabId);
            if (getFilterId(filter) != ARCHIVE_VIRTUAL_FILTER_ID) return false;

            final Context ctx = getFragmentContext(dlg);
            if (ctx == null) return true;
            View anchor = (View) tabViewObj;
            anchor.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);

            Object opt = createNativeItemOptions(dlg, anchor);
            if (opt != null) {
                applyTabScrimBackground(ctx, opt);
                int readIcon = resolveTgDrawable(ctx, 0, "msg_markread", "msg_select");
                int hideIcon = resolveTgDrawable(ctx, 0, "msg_archive_hide", "msg_delete", "msg_cancel");
                addNativeItemOption(opt, readIcon, VortexGramLocales.t(ctx, "cl_mark_folder_read"), () -> {
                    markFolderAllRead(ctx, dlg, mc, filter);
                });
                addNativeItemOption(opt, hideIcon, VortexGramLocales.t(ctx, "cl_hide_archive_tab"), () -> {
                    VortexGramPrefs.setArchiveAsTabEnabled(ctx, false);
                    stripVirtualArchiveFromFilters(dlg);
                    invokeUpdateFilterTabs(dlg);
                });
                showNativeItemOptions(opt);
            }
            return true;
        } catch (Throwable t) {
            VortexGramLogManager.e(null, TAG + "handleVirtualArchiveLongPress err", t);
            return false;
        }
    }

    private static void applyTabScrimBackground(Context ctx, Object itemOptions) {
        if (ctx == null || itemOptions == null) return;
        try {
            int bgColor = VortexGramHooks.getTelegramThemeColor(ctx, "windowBackgroundWhite", 0xFFFFFFFF);
            android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
            bg.setColor(bgColor);
            bg.setCornerRadius(dp(ctx, 16));
            for (Method m : itemOptions.getClass().getDeclaredMethods()) {
                Class<?>[] p = m.getParameterTypes();
                if (p.length == 1 && p[0] == Drawable.class) {
                    m.setAccessible(true);
                    m.invoke(itemOptions, bg);
                    return;
                }
            }
        } catch (Throwable ignored) {}
    }

    private static void markFolderAllRead(final Context ctx, final Object dlg, final Object mc, final Object filter) {
        if (ctx == null || mc == null || filter == null) return;
        try {
            int filterId = getFilterId(filter);
            ArrayList<?> targetDialogs = null;
            if (filterId == ARCHIVE_VIRTUAL_FILTER_ID) {
                targetDialogs = getDialogsByFolderId(mc, 1);
            } else if (filterId == 0) {
                targetDialogs = getDialogsByFolderId(mc, 0);
            } else {
                Object res = !fDfDialogsField.isEmpty() ? getFieldRaw(filter, fDfDialogsField) : null;
                if (res instanceof ArrayList && !((ArrayList<?>) res).isEmpty()) {
                    targetDialogs = (ArrayList<?>) res;
                } else if (!fDfIncludesDialogMethod.isEmpty()) {
                    if (cachedGetAccountInstMethod == null) {
                        cachedGetAccountInstMethod = findMethodInHierarchy(dlg.getClass(), "getAccountInstance");
                    }
                    Object accInst = (cachedGetAccountInstMethod != null) ? cachedGetAccountInstMethod.invoke(dlg) : null;
                    if (accInst != null) {
                        if (cachedIncludesDialogMethod == null) {
                            cachedIncludesDialogMethod = findIncludesDialogMethod(filter.getClass(), fDfIncludesDialogMethod, accInst.getClass());
                        }
                        if (cachedIncludesDialogMethod != null) {
                            ArrayList<Object> matched = new ArrayList<>();
                            ArrayList<?> mainD = getDialogsByFolderId(mc, 0);
                            if (mainD != null) collectMatchingDialogs(mainD, filter, cachedIncludesDialogMethod, accInst, matched);
                            ArrayList<?> archD = getDialogsByFolderId(mc, 1);
                            if (archD != null) collectMatchingDialogs(archD, filter, cachedIncludesDialogMethod, accInst, matched);
                            targetDialogs = matched;
                        }
                    }
                }
            }

            if (targetDialogs == null || targetDialogs.isEmpty()) {
                android.widget.Toast.makeText(ctx, VortexGramLocales.t(ctx, "cl_mark_folder_read_none"), android.widget.Toast.LENGTH_SHORT).show();
                return;
            }

            Method markReadM = !fMsgMarkDialogAsReadMethod.isEmpty()
                ? findMethodInHierarchy(mc.getClass(), fMsgMarkDialogAsReadMethod,
                    long.class, int.class, int.class, int.class, boolean.class, long.class, int.class, boolean.class, int.class)
                : null;
            Method markMentionsM = !fMsgMarkMentionsReadMethod.isEmpty()
                ? findMethodInHierarchy(mc.getClass(), fMsgMarkMentionsReadMethod, long.class, long.class)
                : null;
            Method markUnreadM = !fMsgMarkDialogUnreadMethod.isEmpty()
                ? findMethodInHierarchy(mc.getClass(), fMsgMarkDialogUnreadMethod, long.class, boolean.class)
                : null;

            ArrayList<Object> snapshot = new ArrayList<>(targetDialogs);
            int marked = 0;
            for (int i = 0; i < snapshot.size(); i++) {
                Object d = snapshot.get(i);
                if (d == null) continue;
                Field idF = findFieldInHierarchy(d.getClass(), "id");
                Field ucF = findFieldInHierarchy(d.getClass(), "unread_count");
                Field umF = findFieldInHierarchy(d.getClass(), "unread_mark");
                Field umnF = findFieldInHierarchy(d.getClass(), "unread_mentions_count");
                Field topF = findFieldInHierarchy(d.getClass(), "top_message");
                Field dateF = findFieldInHierarchy(d.getClass(), "last_message_date");
                if (idF == null || ucF == null) continue;

                long did = idF.getLong(d);
                int unread = ucF.getInt(d);
                boolean mark = (umF != null) && umF.getBoolean(d);
                int mentions = (umnF != null) ? umnF.getInt(d) : 0;
                if (unread <= 0 && !mark && mentions <= 0) continue;

                if ((unread > 0 || (mark && markUnreadM == null)) && markReadM != null) {
                    int topMsg = (topF != null) ? topF.getInt(d) : 0;
                    int lastDate = (dateF != null) ? dateF.getInt(d) : 0;
                    if (topMsg > 0) {
                        markReadM.invoke(mc, did, topMsg, topMsg, lastDate, false, 0L, 0, true, 0);
                    }
                }
                if (mentions > 0 && markMentionsM != null) {
                    markMentionsM.invoke(mc, did, 0L);
                }
                if (mark && markUnreadM != null) {
                    markUnreadM.invoke(mc, did, false);
                }
                marked++;
            }

            if (marked == 0) {
                android.widget.Toast.makeText(ctx, VortexGramLocales.t(ctx, "cl_mark_folder_read_none"), android.widget.Toast.LENGTH_SHORT).show();
            } else {
                String msg = VortexGramLocales.t(ctx, "cl_mark_folder_read_done").replace("%d", String.valueOf(marked));
                android.widget.Toast.makeText(ctx, msg, android.widget.Toast.LENGTH_SHORT).show();
                mainHandler.postDelayed(() -> invokeUpdateFilterTabs(dlg), 250L);
                VortexGramLogManager.i(ctx, TAG + "markFolderAllRead filterId=" + filterId + " marked=" + marked);
            }
        } catch (Throwable t) {
            VortexGramLogManager.e(ctx, TAG + "markFolderAllRead err", t);
        }
    }

    private static void collectMatchingDialogs(ArrayList<?> src, Object filter, Method includesDialog, Object accInst, ArrayList<Object> out) {
        try {
            for (int i = 0; i < src.size(); i++) {
                Object d = src.get(i);
                if (d == null) continue;
                Field idF = findFieldInHierarchy(d.getClass(), "id");
                if (idF == null) continue;
                long did = idF.getLong(d);
                Object inc = includesDialog.invoke(filter, accInst, did, d, Boolean.FALSE);
                if (inc instanceof Boolean && (Boolean) inc) {
                    out.add(d);
                }
            }
        } catch (Throwable ignored) {}
    }

    // --- 1-Tap "Create folders by type" in FiltersSetupActivity ---

    private static final class TypeFolderSpec {
        final String title;
        final boolean contacts;
        final boolean nonContacts;
        final boolean groups;
        final boolean broadcasts;
        final boolean bots;
        final boolean excludeRead;
        final boolean excludeArchived;

        TypeFolderSpec(String title, boolean contacts, boolean nonContacts, boolean groups,
                       boolean broadcasts, boolean bots, boolean excludeRead, boolean excludeArchived) {
            this.title = title;
            this.contacts = contacts;
            this.nonContacts = nonContacts;
            this.groups = groups;
            this.broadcasts = broadcasts;
            this.bots = bots;
            this.excludeRead = excludeRead;
            this.excludeArchived = excludeArchived;
        }
    }

    /**
     * Hooked at index 0 of FiltersSetupActivity.onResume()V.
     * Attaches a native right-aligned ActionBar icon button for 1-tap "Create folders by type".
     */
    public static void onFiltersSetupResumed(final Object fragment) {
        if (fragment == null || VortexGramPrefs.isHookBypassed()) return;
        ensureMetaParsed();
        stripVirtualArchiveFromFilters(fragment);
        mainHandler.post(() -> {
            try {
                synchronized (fsaButtonAttached) {
                    if (Boolean.TRUE.equals(fsaButtonAttached.get(fragment))) return;
                }
                final Context ctx = getFragmentContext(fragment);
                ViewGroup ab = getFragmentActionBarView(fragment);
                if (ctx == null || ab == null) return;

                synchronized (fsaButtonAttached) {
                    fsaButtonAttached.put(fragment, Boolean.TRUE);
                }

                ImageView btn = createActionBarIconButton(
                    ctx,
                    resolveTgDrawable(ctx, 0, "msg_folders", "msg_addfolder", "msg_folder_add"),
                    VortexGramLocales.t(ctx, "cl_create_type_folders")
                );
                btn.setOnClickListener(v -> showCreateTypeFoldersDialog(ctx, fragment));
                ab.addView(btn);
            } catch (Throwable t) {
                VortexGramLogManager.e(null, TAG + "onFiltersSetupResumed err", t);
            }
        });
    }

    private static void showCreateTypeFoldersDialog(final Context ctx, final Object fragment) {
        try {
            final Object mc = getMessagesControllerFromFragment(fragment);
            ArrayList<Object> existing = getFiltersList(mc);
            HashSet<String> existingNames = new HashSet<>();
            int maxId = 1;
            if (existing != null) {
                for (int i = 0; i < existing.size(); i++) {
                    Object f = existing.get(i);
                    int fid = getFilterId(f);
                    if (fid > maxId && fid < 255) maxId = fid;
                    String n = getFilterName(f);
                    if (n != null) existingNames.add(n.trim().toLowerCase(java.util.Locale.ROOT));
                }
            }

            TypeFolderSpec[] allSpecs = new TypeFolderSpec[] {
                new TypeFolderSpec(VortexGramLocales.t(ctx, "cl_folder_type_private"), true, true, false, false, false, false, true),
                new TypeFolderSpec(VortexGramLocales.t(ctx, "cl_folder_type_groups"), false, false, true, false, false, false, true),
                new TypeFolderSpec(VortexGramLocales.t(ctx, "cl_folder_type_channels"), false, false, false, true, false, false, true),
                new TypeFolderSpec(VortexGramLocales.t(ctx, "cl_folder_type_bots"), false, false, false, false, true, false, true),
                new TypeFolderSpec(VortexGramLocales.t(ctx, "cl_folder_type_unread"), true, true, true, true, true, true, true),
            };

            final ArrayList<TypeFolderSpec> missing = new ArrayList<>();
            StringBuilder listSb = new StringBuilder();
            for (TypeFolderSpec spec : allSpecs) {
                if (!existingNames.contains(spec.title.trim().toLowerCase(java.util.Locale.ROOT))) {
                    missing.add(spec);
                    if (listSb.length() > 0) listSb.append(", ");
                    listSb.append(spec.title);
                }
            }

            if (missing.isEmpty()) {
                android.widget.Toast.makeText(ctx, VortexGramLocales.t(ctx, "cl_create_type_folders_all_exist"), android.widget.Toast.LENGTH_SHORT).show();
                return;
            }

            final int startId = maxId + 1;
            String msg = VortexGramLocales.t(ctx, "cl_create_type_folders_msg").replace("%s", listSb.toString());
            showStyledConfirmDialog(
                ctx,
                VortexGramLocales.t(ctx, "cl_create_type_folders"),
                msg,
                () -> createMissingTypeFolders(ctx, fragment, mc, missing, startId)
            );
        } catch (Throwable t) {
            VortexGramLogManager.e(ctx, TAG + "showCreateTypeFoldersDialog err", t);
        }
    }

    private static void createMissingTypeFolders(final Context ctx, final Object fragment, final Object mc,
                                                 final ArrayList<TypeFolderSpec> missing, final int startId) {
        try {
            Method getCmM = findMethodInHierarchy(fragment.getClass(), "getConnectionsManager");
            final Object cm = (getCmM != null) ? getCmM.invoke(fragment) : null;
            if (cm == null) return;

            Method sendReqM = null;
            Class<?> reqDelegateCls = null;
            for (Method m : cm.getClass().getMethods()) {
                if ("sendRequest".equals(m.getName()) && m.getParameterTypes().length == 2) {
                    sendReqM = m;
                    reqDelegateCls = m.getParameterTypes()[1];
                    break;
                }
            }
            if (sendReqM == null || reqDelegateCls == null) return;

            final Method finalSendReq = sendReqM;
            final Object dummyDelegate = Proxy.newProxyInstance(
                reqDelegateCls.getClassLoader(),
                new Class<?>[] { reqDelegateCls },
                (proxy, method, args) -> null
            );

            for (int i = 0; i < missing.size(); i++) {
                final TypeFolderSpec spec = missing.get(i);
                final int filterId = startId + i;
                final boolean isLast = (i == missing.size() - 1);
                mainHandler.postDelayed(() -> {
                    try {
                        Class<?> reqCls = Class.forName(!fTlUpdateDialogFilterClass.isEmpty()
                            ? fTlUpdateDialogFilterClass : "org.telegram.tgnet.TLRPC$TL_messages_updateDialogFilter");
                        Class<?> dfCls = Class.forName(!fTlDialogFilterClass.isEmpty()
                            ? fTlDialogFilterClass : "org.telegram.tgnet.TLRPC$TL_dialogFilter");
                        Object req = reqCls.getDeclaredConstructor().newInstance();
                        Object tlFilter = dfCls.getDeclaredConstructor().newInstance();

                        setFieldSafe(tlFilter, "id", filterId);
                        int flags = 0;
                        if (spec.contacts) { setFieldSafe(tlFilter, "contacts", true); flags |= 1; }
                        if (spec.nonContacts) { setFieldSafe(tlFilter, "non_contacts", true); flags |= 2; }
                        if (spec.groups) { setFieldSafe(tlFilter, "groups", true); flags |= 4; }
                        if (spec.broadcasts) { setFieldSafe(tlFilter, "broadcasts", true); flags |= 8; }
                        if (spec.bots) { setFieldSafe(tlFilter, "bots", true); flags |= 16; }
                        if (spec.excludeRead) { setFieldSafe(tlFilter, "exclude_read", true); flags |= 4096; }
                        if (spec.excludeArchived) { setFieldSafe(tlFilter, "exclude_archived", true); flags |= 8192; }
                        setFieldSafe(tlFilter, "flags", flags);

                        Field titleF = findFieldInHierarchy(dfCls, "title");
                        if (titleF != null) {
                            if (titleF.getType() == String.class) {
                                titleF.set(tlFilter, spec.title);
                            } else {
                                Object twe = titleF.getType().getDeclaredConstructor().newInstance();
                                setFieldSafe(twe, "text", spec.title);
                                titleF.set(tlFilter, twe);
                            }
                        }

                        setFieldSafe(req, "id", filterId);
                        setFieldSafe(req, "flags", 1);
                        setFieldSafe(req, "filter", tlFilter);

                        finalSendReq.invoke(cm, req, dummyDelegate);

                        if (isLast) {
                            mainHandler.postDelayed(() -> {
                                triggerLoadRemoteFilters(mc);
                                String done = VortexGramLocales.t(ctx, "cl_create_type_folders_done")
                                    .replace("%d", String.valueOf(missing.size()));
                                android.widget.Toast.makeText(ctx, done, android.widget.Toast.LENGTH_SHORT).show();
                                VortexGramLogManager.i(ctx, TAG + "created type folders count=" + missing.size());
                            }, 500L);
                        }
                    } catch (Throwable t) {
                        VortexGramLogManager.e(ctx, TAG + "createTypeFolder err", t);
                    }
                }, i * 250L);
            }
        } catch (Throwable t) {
            VortexGramLogManager.e(ctx, TAG + "createMissingTypeFolders err", t);
        }
    }

    private static Method findIsMutedMethod(Class<?> mcCls, String name) {
        for (Class<?> c = mcCls; c != null && c != Object.class; c = c.getSuperclass()) {
            for (Method m : c.getDeclaredMethods()) {
                if (!m.getName().equals(name)) continue;
                Class<?>[] pts = m.getParameterTypes();
                if (pts.length == 3 && pts[0] == long.class && pts[1] == long.class && !pts[2].isPrimitive()) {
                    m.setAccessible(true);
                    return m;
                }
            }
        }
        return null;
    }

    private static Method findIncludesDialogMethod(Class<?> filterCls, String name, Class<?> accCls) {
        for (Class<?> c = filterCls; c != null && c != Object.class; c = c.getSuperclass()) {
            for (Method m : c.getDeclaredMethods()) {
                if (!m.getName().equals(name)) continue;
                Class<?>[] pts = m.getParameterTypes();
                if (pts.length == 4 && pts[0].isAssignableFrom(accCls) && pts[1] == long.class && !pts[2].isPrimitive() && pts[3] == boolean.class) {
                    m.setAccessible(true);
                    return m;
                }
            }
        }
        return null;
    }

    private static void triggerLoadRemoteFilters(Object mc) {
        if (mc == null || fMsgLoadRemoteFiltersMethod.isEmpty()) return;
        try {
            Method m = findMethodInHierarchy(mc.getClass(), fMsgLoadRemoteFiltersMethod, boolean.class);
            if (m != null) {
                m.invoke(mc, true);
                return;
            }
            for (Class<?> c = mc.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
                for (Method cand : c.getDeclaredMethods()) {
                    if (!cand.getName().equals(fMsgLoadRemoteFiltersMethod)) continue;
                    Class<?>[] pts = cand.getParameterTypes();
                    if (pts.length == 2 && pts[0] == boolean.class && !pts[1].isPrimitive()) {
                        cand.setAccessible(true);
                        cand.invoke(mc, true, null);
                        return;
                    }
                }
            }
        } catch (Throwable ignored) {}
    }

    // --- "Unblock all" in PrivacyUsersActivity (Blocked Users) ---

    /**
     * Hooked at index 0 of PrivacyUsersActivity.onResume()V.
     * When isBlocked == true and blockedPeers.size() > 0, attaches an ActionBar button to unblock all users.
     */
    public static void onBlockedUsersResumed(final Object fragment) {
        if (fragment == null || VortexGramPrefs.isHookBypassed()) return;
        ensureMetaParsed();
        mainHandler.post(() -> {
            try {
                if (!fPrivacyIsBlockedField.isEmpty()) {
                    if (!getBooleanField(fragment, fPrivacyIsBlockedField, false)) return;
                }
                final Context ctx = getFragmentContext(fragment);
                final Object mc = getMessagesControllerFromFragment(fragment);
                if (ctx == null || mc == null || fMsgBlockedPeersField.isEmpty()) return;

                long[] peerIds = readBlockedPeerIds(mc);
                ViewGroup ab = getFragmentActionBarView(fragment);
                if (ab == null) return;

                View existingBtn = ab.findViewWithTag("vg_unblock_all_btn");
                if (peerIds.length == 0) {
                    if (existingBtn != null) existingBtn.setVisibility(View.GONE);
                    return;
                }
                if (existingBtn != null) {
                    existingBtn.setVisibility(View.VISIBLE);
                    return;
                }

                synchronized (blockedButtonAttached) {
                    if (Boolean.TRUE.equals(blockedButtonAttached.get(fragment))) return;
                    blockedButtonAttached.put(fragment, Boolean.TRUE);
                }

                ImageView btn = createActionBarIconButton(
                    ctx,
                    resolveTgDrawable(ctx, 0, "msg_clear", "msg_delete", "msg_block"),
                    VortexGramLocales.t(ctx, "cl_unblock_all")
                );
                btn.setTag("vg_unblock_all_btn");
                btn.setOnClickListener(v -> showUnblockAllDialog(ctx, fragment, mc));
                ab.addView(btn);
            } catch (Throwable t) {
                VortexGramLogManager.e(null, TAG + "onBlockedUsersResumed err", t);
            }
        });
    }

    private static long[] readBlockedPeerIds(Object mc) {
        try {
            Object sparse = getFieldRaw(mc, fMsgBlockedPeersField);
            if (sparse == null) return new long[0];
            Method sizeM = sparse.getClass().getMethod("size");
            Method keyAtM = sparse.getClass().getMethod("keyAt", int.class);
            int n = (Integer) sizeM.invoke(sparse);
            if (n <= 0) return new long[0];
            long[] ids = new long[n];
            for (int i = 0; i < n; i++) {
                ids[i] = (Long) keyAtM.invoke(sparse, i);
            }
            return ids;
        } catch (Throwable ignored) {
            return new long[0];
        }
    }

    private static void showUnblockAllDialog(final Context ctx, final Object fragment, final Object mc) {
        final long[] ids = readBlockedPeerIds(mc);
        if (ids.length == 0) return;
        String msg = VortexGramLocales.t(ctx, "cl_unblock_all_msg").replace("%d", String.valueOf(ids.length));
        showStyledConfirmDialog(
            ctx,
            VortexGramLocales.t(ctx, "cl_unblock_all"),
            msg,
            () -> {
                try {
                    if (fMsgUnblockPeerMethod.isEmpty()) return;
                    Method u1 = findMethodInHierarchy(mc.getClass(), fMsgUnblockPeerMethod, long.class);
                    Method u2 = (u1 == null) ? findMethodInHierarchy(mc.getClass(), fMsgUnblockPeerMethod, Runnable.class, long.class) : null;
                    if (u1 == null && u2 == null) return;
                    final Method unblockM1 = u1;
                    final Method unblockM2 = u2;
                    for (int i = 0; i < ids.length; i++) {
                        final long pid = ids[i];
                        final boolean isLast = (i == ids.length - 1);
                        mainHandler.postDelayed(() -> {
                            try {
                                if (unblockM1 != null) {
                                    unblockM1.invoke(mc, pid);
                                } else {
                                    unblockM2.invoke(mc, (Runnable) () -> {}, pid);
                                }
                                if (isLast) {
                                    String done = VortexGramLocales.t(ctx, "cl_unblock_all_done")
                                        .replace("%d", String.valueOf(ids.length));
                                    android.widget.Toast.makeText(ctx, done, android.widget.Toast.LENGTH_SHORT).show();
                                    ViewGroup ab = getFragmentActionBarView(fragment);
                                    if (ab != null) {
                                        View b = ab.findViewWithTag("vg_unblock_all_btn");
                                        if (b != null) b.setVisibility(View.GONE);
                                    }
                                    VortexGramLogManager.i(ctx, TAG + "unblockAll count=" + ids.length);
                                }
                            } catch (Throwable t) {
                                VortexGramLogManager.e(ctx, TAG + "unblockPeer err", t);
                            }
                        }, i * 200L);
                    }
                } catch (Throwable t) {
                    VortexGramLogManager.e(ctx, TAG + "showUnblockAllDialog err", t);
                }
            }
        );
    }

    // --- "Recalculate counters" action in Settings -> Logs & Diagnostics ---

    public static void recalculateCounters(final Context ctx) {
        if (ctx == null) return;
        ensureMetaParsed();
        invalidateTabCounterColorCache();
        try {
            Object mc = getActiveMessagesController();
            if (mc != null) {
                ArrayList<Object> filters = getFiltersList(mc);
                if (filters != null && !fDfUnreadCountField.isEmpty()) {
                    for (int i = 0; i < filters.size(); i++) {
                        Object f = filters.get(i);
                        if (f == null) continue;
                        try {
                            Field ucF = findFieldInHierarchy(f.getClass(), fDfUnreadCountField);
                            if (ucF != null) {
                                if (getFilterId(f) == ARCHIVE_VIRTUAL_FILTER_ID) {
                                    ucF.setInt(f, countAllUnreadInList(getDialogsByFolderId(mc, 1)));
                                } else {
                                    ucF.setInt(f, -1);
                                }
                            }
                        } catch (Throwable ignored) {}
                    }
                }
                triggerLoadRemoteFilters(mc);
            }
            refreshFolderTabs(ctx);
            android.widget.Toast.makeText(ctx, VortexGramLocales.t(ctx, "cl_recount_counters_done"), android.widget.Toast.LENGTH_SHORT).show();
            VortexGramLogManager.i(ctx, TAG + "recalculateCounters triggered");
        } catch (Throwable t) {
            VortexGramLogManager.e(ctx, TAG + "recalculateCounters err", t);
        }
    }

    private static ViewGroup getFragmentActionBarView(Object fragment) {
        if (fragment == null) return null;
        try {
            Object sab = getFieldRaw(fragment, "simpleActionBar");
            if (sab instanceof ViewGroup) return (ViewGroup) sab;
            Object ab = getFieldRaw(fragment, "actionBar");
            if (ab instanceof ViewGroup) return (ViewGroup) ab;
        } catch (Throwable ignored) {}
        return null;
    }

    private static ImageView createActionBarIconButton(Context ctx, int iconResId, String contentDesc) {
        ImageView btn = new ImageView(ctx);
        btn.setContentDescription(contentDesc);
        btn.setScaleType(ImageView.ScaleType.CENTER);
        int size = dp(ctx, 48);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(size, size, Gravity.END | Gravity.BOTTOM);
        lp.rightMargin = dp(ctx, 4);
        lp.bottomMargin = dp(ctx, 4);
        btn.setLayoutParams(lp);
        if (iconResId != 0) {
            btn.setImageResource(iconResId);
        }
        int iconColor = VortexGramHooks.getTelegramThemeColor(ctx, "actionBarDefaultIcon", 0xFF333333);
        btn.setColorFilter(iconColor, android.graphics.PorterDuff.Mode.SRC_IN);
        android.util.TypedValue outValue = new android.util.TypedValue();
        if (ctx.getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, outValue, true)) {
            btn.setBackgroundResource(outValue.resourceId);
        }
        return btn;
    }

    private static void setFieldSafe(Object obj, String fieldName, Object value) {
        if (obj == null || fieldName == null) return;
        try {
            Field f = findFieldInHierarchy(obj.getClass(), fieldName);
            if (f != null) f.set(obj, value);
        } catch (Throwable ignored) {}
    }

    private static void showStyledConfirmDialog(Context ctx, String title, String message, final Runnable onConfirm) {
        if (ctx == null) return;
        try {
            final android.app.Dialog dlg = new android.app.Dialog(ctx);
            dlg.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
            if (dlg.getWindow() != null) {
                dlg.getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0));
            }
            int bgColor = VortexGramHooks.getTelegramThemeColor(ctx, "dialogBackground", 0xFFFFFFFF);
            int titleColor = VortexGramHooks.getTelegramThemeColor(ctx, "dialogTextBlack", 0xFF1C1C1E);
            int msgColor = VortexGramHooks.getTelegramThemeColor(ctx, "dialogTextGray3", 0xFF666666);
            int accentColor = VortexGramHooks.getTelegramThemeColor(ctx, "dialogTextBlue2", 0xFF2196F3);

            LinearLayout card = new LinearLayout(ctx);
            card.setOrientation(LinearLayout.VERTICAL);
            int pad = dp(ctx, 22);
            card.setPadding(pad, pad, pad, dp(ctx, 14));
            android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
            bg.setColor(bgColor);
            bg.setCornerRadius(dp(ctx, 24));
            card.setBackground(bg);

            TextView tvTitle = new TextView(ctx);
            tvTitle.setText(title);
            tvTitle.setTextColor(titleColor);
            tvTitle.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 18);
            tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
            card.addView(tvTitle);

            TextView tvMsg = new TextView(ctx);
            tvMsg.setText(message);
            tvMsg.setTextColor(msgColor);
            tvMsg.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 14);
            tvMsg.setPadding(0, dp(ctx, 10), 0, dp(ctx, 18));
            card.addView(tvMsg);

            LinearLayout btnRow = new LinearLayout(ctx);
            btnRow.setOrientation(LinearLayout.HORIZONTAL);
            btnRow.setGravity(Gravity.END);

            TextView btnCancel = new TextView(ctx);
            btnCancel.setText(android.R.string.cancel);
            btnCancel.setTextColor(msgColor);
            btnCancel.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 14);
            btnCancel.setTypeface(Typeface.DEFAULT_BOLD);
            btnCancel.setPadding(dp(ctx, 16), dp(ctx, 10), dp(ctx, 16), dp(ctx, 10));
            btnCancel.setOnClickListener(v -> dlg.dismiss());
            btnRow.addView(btnCancel);

            TextView btnOk = new TextView(ctx);
            btnOk.setText(android.R.string.ok);
            btnOk.setTextColor(accentColor);
            btnOk.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 14);
            btnOk.setTypeface(Typeface.DEFAULT_BOLD);
            btnOk.setPadding(dp(ctx, 16), dp(ctx, 10), dp(ctx, 16), dp(ctx, 10));
            btnOk.setOnClickListener(v -> {
                dlg.dismiss();
                if (onConfirm != null) onConfirm.run();
            });
            btnRow.addView(btnOk);

            card.addView(btnRow);

            FrameLayout wrap = new FrameLayout(ctx);
            int m = dp(ctx, 20);
            wrap.setPadding(m, m, m, m);
            wrap.addView(card, new FrameLayout.LayoutParams(
                Math.min(ctx.getResources().getDisplayMetrics().widthPixels - dp(ctx, 48), dp(ctx, 340)),
                ViewGroup.LayoutParams.WRAP_CONTENT
            ));
            dlg.setContentView(wrap);
            dlg.show();
        } catch (Throwable t) {
            VortexGramLogManager.e(ctx, TAG + "showStyledConfirmDialog err", t);
        }
    }

    // =========================================================================
    // 10. Stage 5.2b Part 2: Bottom Folder Tabs (DialogsActivity.filterTabsView)
    // =========================================================================

    private static int getNavBarInsetPx(Context ctx, View anchor) {
        try {
            if (android.os.Build.VERSION.SDK_INT >= 23 && anchor != null) {
                android.view.WindowInsets wi = anchor.getRootWindowInsets();
                if (wi != null) {
                    int b = wi.getSystemWindowInsetBottom();
                    if (b >= 0) return b;
                }
            }
        } catch (Throwable ignored) {}
        try {
            int resId = ctx.getResources().getIdentifier("navigation_bar_height", "dimen", "android");
            if (resId > 0) return ctx.getResources().getDimensionPixelSize(resId);
        } catch (Throwable ignored) {}
        return dp(ctx, 24);
    }

    public static float interceptFilterTabsTranslationY(View filterTabs, float origTy) {
        if (allowBottomFoldersTyUpdate) return origTy;
        try {
            Context ctx = filterTabs != null ? filterTabs.getContext() : VortexGramPrefs.getAppContext();
            if (ctx != null && VortexGramPrefs.isFoldersAtBottomEnabled(ctx)) {
                return currentBottomFoldersTy;
            }
        } catch (Throwable ignored) {}
        return origTy;
    }

    private static void setBottomFoldersTranslationYDirect(View filterTabs, float ty) {
        if (filterTabs == null) return;
        currentBottomFoldersTy = ty;
        allowBottomFoldersTyUpdate = true;
        try {
            filterTabs.setTranslationY(ty);
        } finally {
            allowBottomFoldersTyUpdate = false;
        }
    }

    private static float computeTargetBottomFoldersTy(Context ctx, View filterTabs, boolean hiddenScrollState, int[] outDebug) {
        if (filterTabs == null || !filterTabs.isShown() || !filterTabs.isAttachedToWindow() || filterTabs.getHeight() <= 0) {
            if (outDebug != null && outDebug.length >= 5) {
                outDebug[0] = -1;
            }
            return currentBottomFoldersTy;
        }
        View root = filterTabs.getRootView();
        int screenH = (root != null && root.getHeight() > 0)
            ? root.getHeight()
            : ctx.getResources().getDisplayMetrics().heightPixels;
        int navH = getNavBarInsetPx(ctx, filterTabs);
        int mode = VortexGramPrefs.getBottomBarMode(ctx);
        int ftH = filterTabs.getHeight();
        int ftPadBottom = filterTabs.getPaddingBottom();

        int barVisualTop = -1;
        int targetWindowBottom;
        if (mode == BOTTOM_BAR_HIDDEN || hiddenScrollState) {
            targetWindowBottom = screenH - navH - dp(ctx, 4) + ftPadBottom;
        } else {
            View tabsView = activeBottomTabsViewRef.get();
            FrameLayout wrapper = activeBottomBarRef.get();
            if (tabsView != null && tabsView.getVisibility() == View.VISIBLE && tabsView.getHeight() > 0 && tabsView.isAttachedToWindow()) {
                tabsView.getLocationInWindow(tmpBottomLocA);
                float ancTy = (wrapper != null ? wrapper.getTranslationY() : 0f) + tabsView.getTranslationY();
                int restTop = tmpBottomLocA[1] - Math.round(ancTy) + tabsView.getPaddingTop();
                if (restTop > screenH / 2 && restTop < screenH) {
                    barVisualTop = restTop;
                }
            }
            if (barVisualTop < 0 && wrapper != null && wrapper.getVisibility() == View.VISIBLE && wrapper.getHeight() > 0 && wrapper.isAttachedToWindow()) {
                wrapper.getLocationInWindow(tmpBottomLocA);
                int restTop = tmpBottomLocA[1] - Math.round(wrapper.getTranslationY()) + wrapper.getPaddingTop();
                if (restTop > screenH / 2 && restTop < screenH) {
                    barVisualTop = restTop;
                }
            }
            if (barVisualTop > 0) {
                int compactVisualCompensation = (mode == BOTTOM_BAR_COMPACT) ? dp(ctx, 4) : 0;
                targetWindowBottom = barVisualTop + compactVisualCompensation - dp(ctx, 3);
            } else {
                int fallbackBarDp = (mode == BOTTOM_BAR_COMPACT) ? 60 : 76;
                targetWindowBottom = screenH - navH - dp(ctx, fallbackBarDp);
            }
        }

        android.view.ViewParent vp = filterTabs.getParent();
        float laidOutWindowTop;
        if (vp instanceof View) {
            ((View) vp).getLocationInWindow(tmpBottomLocB);
            laidOutWindowTop = tmpBottomLocB[1] + filterTabs.getTop();
        } else {
            filterTabs.getLocationInWindow(tmpBottomLocB);
            laidOutWindowTop = tmpBottomLocB[1] - filterTabs.getTranslationY();
        }
        float targetWindowTop = targetWindowBottom - ftH;
        float wantTy = targetWindowTop - laidOutWindowTop;
        if (outDebug != null && outDebug.length >= 5) {
            outDebug[0] = screenH;
            outDebug[1] = navH;
            outDebug[2] = barVisualTop;
            outDebug[3] = Math.round(laidOutWindowTop);
            outDebug[4] = Math.round(targetWindowTop);
        }
        return wantTy;
    }

    private static View findOrCreateBottomFoldersFadeView(Context ctx, View filterTabs, boolean createIfMissing) {
        if (filterTabs == null) return null;
        android.view.ViewParent vp = filterTabs.getParent();
        if (!(vp instanceof ViewGroup)) return null;
        ViewGroup parent = (ViewGroup) vp;
        View fade = activeBottomFoldersFadeRef.get();
        if (fade != null && fade.getParent() != parent) {
            fade = null;
        }
        if (fade == null) {
            for (int i = 0; i < parent.getChildCount(); i++) {
                View child = parent.getChildAt(i);
                if (child != null && Boolean.TRUE.equals(child.getTag(TAG_BOTTOM_FOLDERS_FADE))) {
                    fade = child;
                    activeBottomFoldersFadeRef = new WeakReference<>(fade);
                    break;
                }
            }
        }
        if (fade == null && createIfMissing && ctx != null) {
            fade = new View(ctx);
            fade.setTag(TAG_BOTTOM_FOLDERS_FADE, Boolean.TRUE);
            fade.setClickable(false);
            fade.setFocusable(false);
            fade.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            fade.setVisibility(View.GONE);
            int navH = getNavBarInsetPx(ctx, filterTabs);
            int fadeH = navH + dp(ctx, 108);
            FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, fadeH, Gravity.TOP
            );
            int ftIdx = parent.indexOfChild(filterTabs);
            parent.addView(fade, Math.max(0, ftIdx), flp);
            activeBottomFoldersFadeRef = new WeakReference<>(fade);
            lastBottomFoldersFadeColor = 0;
        }
        return fade;
    }

    private static void syncBottomFoldersFadeView(Context ctx, View filterTabs, boolean shouldShow, boolean animate) {
        try {
            View fade = findOrCreateBottomFoldersFadeView(ctx, filterTabs, shouldShow);
            if (fade == null) return;
            if (!shouldShow) {
                fade.animate().cancel();
                if (animate && fade.getVisibility() == View.VISIBLE) {
                    fade.animate()
                        .alpha(0f)
                        .setDuration(180L)
                        .setInterpolator(new DecelerateInterpolator())
                        .withEndAction(() -> {
                            if (!bottomBarHiddenByScroll) {
                                fade.setVisibility(View.GONE);
                            }
                        })
                        .start();
                } else {
                    fade.setAlpha(0f);
                    fade.setVisibility(View.GONE);
                }
                return;
            }
            if (ctx == null || filterTabs == null || !filterTabs.isAttachedToWindow()) return;
            View root = filterTabs.getRootView();
            int screenH = (root != null && root.getHeight() > 0)
                ? root.getHeight()
                : ctx.getResources().getDisplayMetrics().heightPixels;
            int navH = getNavBarInsetPx(ctx, filterTabs);
            int fadeH = navH + dp(ctx, 108);
            ViewGroup.LayoutParams flp = fade.getLayoutParams();
            if (flp != null && flp.height != fadeH) {
                flp.height = fadeH;
                fade.setLayoutParams(flp);
            }
            android.view.ViewParent vp = filterTabs.getParent();
            if (vp instanceof ViewGroup) {
                ViewGroup parent = (ViewGroup) vp;
                int fadeIdx = parent.indexOfChild(fade);
                int ftIdx = parent.indexOfChild(filterTabs);
                if (fadeIdx > ftIdx && ftIdx >= 0) {
                    parent.removeView(fade);
                    parent.addView(fade, ftIdx);
                }
                parent.getLocationInWindow(tmpBottomLocB);
                float wantFadeTy = (screenH - fadeH) - tmpBottomLocB[1];
                if (Math.abs(fade.getTranslationY() - wantFadeTy) > 0.5f) {
                    fade.setTranslationY(wantFadeTy);
                }
            }
            int bg = VortexGramHooks.getTelegramThemeColor(ctx, "windowBackgroundWhite", 0xFFFFFFFF);
            if (bg != lastBottomFoldersFadeColor || fade.getBackground() == null) {
                lastBottomFoldersFadeColor = bg;
                int rgb = bg & 0x00FFFFFF;
                GradientDrawable gd = new GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[] { rgb, rgb | 0xB8000000, rgb | 0xF5000000 }
                );
                fade.setBackground(gd);
            }
            fade.animate().cancel();
            if (animate) {
                if (fade.getVisibility() != View.VISIBLE) {
                    fade.setAlpha(0f);
                    fade.setVisibility(View.VISIBLE);
                }
                fade.animate()
                    .alpha(1f)
                    .setDuration(180L)
                    .setInterpolator(new DecelerateInterpolator())
                    .start();
            } else {
                fade.setAlpha(1f);
                if (fade.getVisibility() != View.VISIBLE) {
                    fade.setVisibility(View.VISIBLE);
                }
            }
        } catch (Throwable ignored) {}
    }

    private static void ensureBottomFoldersPreDrawGuard(final View filterTabs) {
        if (filterTabs == null || filterTabs.getTag(TAG_BOTTOM_FOLDERS_PREDRAW) != null) return;
        filterTabs.setTag(TAG_BOTTOM_FOLDERS_PREDRAW, Boolean.TRUE);
        try {
            filterTabs.getViewTreeObserver().addOnPreDrawListener(() -> {
                try {
                    if (!filterTabs.isShown() || !filterTabs.isAttachedToWindow() || filterTabs.getHeight() <= 0) return true;
                    Context c = filterTabs.getContext();
                    if (c == null || !VortexGramPrefs.isFoldersAtBottomEnabled(c)) return true;
                    if (bottomFoldersTyAnimator != null && bottomFoldersTyAnimator.isRunning()) return true;
                    int mode = VortexGramPrefs.getBottomBarMode(c);
                    boolean hiddenScroll = (mode == BOTTOM_BAR_HIDE_ON_SCROLL && bottomBarHiddenByScroll);
                    float want = computeTargetBottomFoldersTy(c, filterTabs, hiddenScroll, null);
                    if (Math.abs(filterTabs.getTranslationY() - want) > 0.5f) {
                        setBottomFoldersTranslationYDirect(filterTabs, want);
                    }
                    boolean wantFade = (mode == BOTTOM_BAR_HIDDEN || hiddenScroll);
                    View fade = activeBottomFoldersFadeRef.get();
                    if (wantFade && fade != null && fade.getVisibility() == View.VISIBLE) {
                        android.view.ViewParent vp = filterTabs.getParent();
                        if (vp instanceof View) {
                            View root = filterTabs.getRootView();
                            int screenH = (root != null && root.getHeight() > 0)
                                ? root.getHeight()
                                : c.getResources().getDisplayMetrics().heightPixels;
                            int navH = getNavBarInsetPx(c, filterTabs);
                            int fadeH = navH + dp(c, 108);
                            ((View) vp).getLocationInWindow(tmpBottomLocB);
                            float wantFadeTy = (screenH - fadeH) - tmpBottomLocB[1];
                            if (Math.abs(fade.getTranslationY() - wantFadeTy) > 0.5f) {
                                fade.setTranslationY(wantFadeTy);
                            }
                        }
                    }
                } catch (Throwable ignored) {}
                return true;
            });
        } catch (Throwable ignored) {}
    }

    public static void syncFilterTabsBottomPosition(Object dialogsActivity) {
        if (dialogsActivity == null || !isMainDialogsList(dialogsActivity)) return;
        ensureMetaParsed();
        if (fDlgFilterTabsField.isEmpty()) return;
        try {
            Context ctx = getFragmentContext(dialogsActivity);
            if (ctx == null) return;
            View filterTabs = getFieldAs(dialogsActivity, fDlgFilterTabsField, View.class);
            if (filterTabs == null) return;
            ViewGroup.LayoutParams rawLp = filterTabs.getLayoutParams();
            if (!(rawLp instanceof FrameLayout.LayoutParams)) return;
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) rawLp;

            boolean atBottom = VortexGramPrefs.isFoldersAtBottomEnabled(ctx);
            if (atBottom) {
                ensureBottomFoldersPreDrawGuard(filterTabs);
                // Keep stock Gravity.TOP layout (0 margins) and position via exact window-space translationY,
                // completely immune to parent ContentView height/offset differences.
                if (lp.gravity != Gravity.TOP || lp.topMargin != 0 || lp.bottomMargin != 0) {
                    lp.gravity = Gravity.TOP;
                    lp.topMargin = 0;
                    lp.bottomMargin = 0;
                    filterTabs.setLayoutParams(lp);
                }
                if (!filterTabs.isShown() || !filterTabs.isAttachedToWindow() || filterTabs.getHeight() <= 0) {
                    return;
                }
                int mode = VortexGramPrefs.getBottomBarMode(ctx);
                boolean hiddenScroll = (mode == BOTTOM_BAR_HIDE_ON_SCROLL && bottomBarHiddenByScroll);
                int[] dbg = new int[5];
                float wantTy = computeTargetBottomFoldersTy(ctx, filterTabs, hiddenScroll, dbg);
                if (dbg[0] < 0) return;
                if (bottomFoldersTyAnimator == null || !bottomFoldersTyAnimator.isRunning()) {
                    setBottomFoldersTranslationYDirect(filterTabs, wantTy);
                }
                syncBottomFoldersFadeView(ctx, filterTabs, mode == BOTTOM_BAR_HIDDEN || hiddenScroll, false);
                if (mode != lastLoggedBottomFoldersMode || dbg[4] != lastLoggedBottomFoldersTargetTop) {
                    lastLoggedBottomFoldersMode = mode;
                    lastLoggedBottomFoldersTargetTop = dbg[4];
                    VortexGramLogManager.d(ctx, TAG + "bottomFolders mode=" + mode
                        + " screenH=" + dbg[0] + " navH=" + dbg[1]
                        + " barTop=" + dbg[2] + " laidTop=" + dbg[3]
                        + " targetTop=" + dbg[4] + " ty=" + Math.round(wantTy)
                        + " h=" + filterTabs.getHeight() + " padB=" + filterTabs.getPaddingBottom());
                }
            } else {
                if (bottomFoldersTyAnimator != null) {
                    bottomFoldersTyAnimator.cancel();
                    bottomFoldersTyAnimator = null;
                }
                syncBottomFoldersFadeView(ctx, filterTabs, false, false);
                currentBottomFoldersTy = 0f;
                lastLoggedBottomFoldersMode = -1;
                lastLoggedBottomFoldersTargetTop = -1;
                if (lp.gravity != Gravity.TOP || lp.bottomMargin != 0) {
                    lp.gravity = Gravity.TOP;
                    lp.topMargin = 0;
                    lp.bottomMargin = 0;
                    filterTabs.setLayoutParams(lp);
                }
            }
        } catch (Throwable ignored) {}
    }

    private static void animateBottomFoldersForBarScroll(boolean hide) {
        try {
            Object dlg = activeDialogsRef.get();
            if (dlg == null || fDlgFilterTabsField.isEmpty()) return;
            Context ctx = getFragmentContext(dlg);
            if (ctx == null || !VortexGramPrefs.isFoldersAtBottomEnabled(ctx)) return;
            View filterTabs = getFieldAs(dlg, fDlgFilterTabsField, View.class);
            if (filterTabs == null || filterTabs.getVisibility() != View.VISIBLE) return;
            syncBottomFoldersFadeView(ctx, filterTabs, hide, true);
            float targetY = computeTargetBottomFoldersTy(ctx, filterTabs, hide, null);
            if (bottomFoldersTyAnimator != null) {
                bottomFoldersTyAnimator.cancel();
                bottomFoldersTyAnimator = null;
            }
            float startY = filterTabs.getTranslationY();
            if (Math.abs(startY - targetY) < 0.5f) {
                setBottomFoldersTranslationYDirect(filterTabs, targetY);
                return;
            }
            android.animation.ValueAnimator va = android.animation.ValueAnimator.ofFloat(startY, targetY);
            va.setDuration(180L);
            va.setInterpolator(new DecelerateInterpolator());
            va.addUpdateListener(anim -> {
                float v = (Float) anim.getAnimatedValue();
                setBottomFoldersTranslationYDirect(filterTabs, v);
            });
            bottomFoldersTyAnimator = va;
            va.start();
        } catch (Throwable ignored) {}
    }

    public static float adjustTopTabsOffset(float origOffset) {
        if (origOffset == 0f) return 0f;
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx != null && VortexGramPrefs.isFoldersAtBottomEnabled(ctx)) {
                return 0f;
            }
        } catch (Throwable ignored) {}
        return origOffset;
    }

    public static int adjustRecyclerTopTabsPadding(int extraTopPx) {
        if (extraTopPx == 0) return 0;
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx != null && VortexGramPrefs.isFoldersAtBottomEnabled(ctx)) {
                return 0;
            }
        } catch (Throwable ignored) {}
        return extraTopPx;
    }

    public static int getExtraBottomFoldersPadding() {
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx == null || !VortexGramPrefs.isFoldersAtBottomEnabled(ctx)) return 0;
            Object dlg = activeDialogsRef.get();
            if (dlg == null || fDlgFilterTabsField.isEmpty()) return 0;
            View filterTabs = getFieldAs(dlg, fDlgFilterTabsField, View.class);
            if (filterTabs == null || filterTabs.getVisibility() != View.VISIBLE) return 0;
            int h = filterTabs.getMeasuredHeight();
            return (h > 0 ? h : dp(ctx, 44)) + dp(ctx, 8);
        } catch (Throwable ignored) {}
        return 0;
    }

    public static void refreshBottomFoldersLayout(Context ctx) {
        mainHandler.post(() -> {
            try {
                Object mt = activeMainTabsRef.get();
                if (mt != null && ctx != null) {
                    applyBottomBarStyle(ctx, mt);
                }
                Object dlg = activeDialogsRef.get();
                if (dlg == null) return;
                ensureMetaParsed();
                syncFilterTabsBottomPosition(dlg);
                if (!fDlgUpdateTabsPosMethod.isEmpty()) {
                    try {
                        Method p5 = dlg.getClass().getDeclaredMethod(fDlgUpdateTabsPosMethod);
                        p5.setAccessible(true);
                        p5.invoke(dlg);
                    } catch (Throwable ignored) {}
                }
                if (!fDlgUpdateListPaddingMethod.isEmpty()) {
                    try {
                        Method n2 = dlg.getClass().getDeclaredMethod(fDlgUpdateListPaddingMethod);
                        n2.setAccessible(true);
                        n2.invoke(dlg);
                    } catch (Throwable ignored) {}
                }
                View fragView = getFragmentView(dlg);
                if (fragView != null) {
                    fragView.requestLayout();
                }
            } catch (Throwable ignored) {}
        });
    }


    // =========================================================================
    // Stage 5.3.1: Unread Chats First (right below pinned & folder rows)
    // =========================================================================

    public static void refreshUnreadFirst(Context ctx) {
        cachedUnreadFirstMode = (ctx != null) ? VortexGramPrefs.getUnreadChatsFirstMode(ctx) : -1;
        refreshFolderTabs(ctx);
    }

    private static volatile Field cachedDfPinnedDialogsField = null;
    private static volatile Method cachedLongSparseIndexOfKey = null;

    public static ArrayList<?> applyUnreadFirst(ArrayList<?> source) {
        return applyUnreadFirstForFilter(null, source);
    }

    public static ArrayList<?> applyUnreadFirstForFilter(Object filter, ArrayList<?> source) {
        if (source == null || source.size() <= 1) return source;
        int mode = cachedUnreadFirstMode;
        if (mode < 0) {
            Context ctx = getActiveDialogsContext();
            if (ctx == null) return source;
            mode = VortexGramPrefs.getUnreadChatsFirstMode(ctx);
            cachedUnreadFirstMode = mode;
        }
        if (mode == UNREAD_FIRST_OFF) return source;

        ensureMetaParsed();
        try {
            Object mc = (mode == UNREAD_FIRST_UNMUTED) ? getActiveMessagesController() : null;
            Object filterPinned = resolveFilterPinnedDialogs(filter);
            int n = source.size();
            boolean seenNonPinnedRead = false;
            boolean needsSort = false;
            boolean[] unreadFlags = new boolean[n];
            boolean[] topFlags = new boolean[n];

            for (int i = 0; i < n; i++) {
                Object d = source.get(i);
                if (d == null) continue;
                boolean isTop = isDialogPinnedOrFolder(d, filterPinned);
                topFlags[i] = isTop;
                if (isTop) {
                    if (seenNonPinnedRead) needsSort = true;
                    continue;
                }
                boolean unread = isDialogUnreadMatching(d, mc, mode);
                unreadFlags[i] = unread;
                if (unread) {
                    if (seenNonPinnedRead) needsSort = true;
                } else {
                    seenNonPinnedRead = true;
                }
            }
            if (!needsSort) return source;

            ArrayList<Object> sorted = new ArrayList<>(n);
            for (int i = 0; i < n; i++) {
                if (topFlags[i]) sorted.add(source.get(i));
            }
            for (int i = 0; i < n; i++) {
                if (!topFlags[i] && unreadFlags[i]) sorted.add(source.get(i));
            }
            for (int i = 0; i < n; i++) {
                if (!topFlags[i] && !unreadFlags[i]) sorted.add(source.get(i));
            }
            int c = unreadFirstSortCount.incrementAndGet();
            if (c == 1) {
                VortexGramLogManager.i(getActiveDialogsContext(), TAG + "UnreadFirst active (mode=" + mode + ", size=" + n + ")");
            }
            return sorted;
        } catch (Throwable ignored) {
            return source;
        }
    }

    public static Object getActiveDialogsActivity() {
        return (activeDialogsRef != null) ? activeDialogsRef.get() : null;
    }

    private static Context getActiveDialogsContext() {
        Object dlg = (activeDialogsRef != null) ? activeDialogsRef.get() : null;
        if (dlg != null) {
            Context c = getFragmentContext(dlg);
            if (c != null) return c;
        }
        Object mt = (activeMainTabsRef != null) ? activeMainTabsRef.get() : null;
        if (mt != null) {
            return getFragmentContext(mt);
        }
        return null;
    }

    private static Object resolveFilterPinnedDialogs(Object filter) {
        if (filter == null) return null;
        try {
            if (cachedDfPinnedDialogsField == null) {
                for (Field f : filter.getClass().getDeclaredFields()) {
                    if (f.getType().getName().endsWith("LongSparseIntArray")) {
                        f.setAccessible(true);
                        cachedDfPinnedDialogsField = f;
                        break;
                    }
                }
            }
            if (cachedDfPinnedDialogsField != null) {
                return cachedDfPinnedDialogsField.get(filter);
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private static boolean isDialogPinnedInFilter(Object filterPinned, Object d) {
        if (filterPinned == null || d == null) return false;
        try {
            if (cachedDlgIdField == null) {
                cachedDlgIdField = findFieldInHierarchy(d.getClass(), "id");
            }
            if (cachedDlgIdField == null) return false;
            long did = cachedDlgIdField.getLong(d);
            if (cachedLongSparseIndexOfKey == null) {
                cachedLongSparseIndexOfKey = filterPinned.getClass().getMethod("indexOfKey", long.class);
            }
            Object idx = cachedLongSparseIndexOfKey.invoke(filterPinned, did);
            return (idx instanceof Integer) && ((Integer) idx) >= 0;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean isDialogPinnedOrFolder(Object d, Object filterPinned) {
        if (findFieldInHierarchy(d.getClass(), "folder") != null) return true;
        if (filterPinned != null) {
            return isDialogPinnedInFilter(filterPinned, d);
        }
        try {
            if (cachedDlgPinnedField == null) {
                cachedDlgPinnedField = findFieldInHierarchy(d.getClass(), "pinned");
            }
            if (cachedDlgPinnedField != null && cachedDlgPinnedField.getBoolean(d)) {
                return true;
            }
        } catch (Throwable ignored) {}
        return false;
    }

    private static volatile Method cachedIsMuted3Method = null;

    private static boolean isDialogMutedInternal(Object mc, long did) {
        if (mc == null || fMsgIsMutedMethod.isEmpty()) return false;
        try {
            if (cachedIsMuted3Method == null) {
                for (Method m : mc.getClass().getDeclaredMethods()) {
                    if (fMsgIsMutedMethod.equals(m.getName())) {
                        Class<?>[] pts = m.getParameterTypes();
                        if (pts.length == 3 && pts[0] == long.class && pts[1] == long.class) {
                            m.setAccessible(true);
                            cachedIsMuted3Method = m;
                            break;
                        }
                    }
                }
            }
            if (cachedIsMuted3Method == null) return false;
            Object res = cachedIsMuted3Method.invoke(mc, did, 0L, null);
            return (res instanceof Boolean) && (Boolean) res;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean isDialogUnreadMatching(Object d, Object mc, int mode) {
        try {
            if (cachedDlgUnreadCountField == null) {
                cachedDlgUnreadCountField = findFieldInHierarchy(d.getClass(), "unread_count");
            }
            if (cachedDlgUnreadMarkField == null) {
                cachedDlgUnreadMarkField = findFieldInHierarchy(d.getClass(), "unread_mark");
            }
            int uc = (cachedDlgUnreadCountField != null) ? cachedDlgUnreadCountField.getInt(d) : 0;
            boolean um = (cachedDlgUnreadMarkField != null) && cachedDlgUnreadMarkField.getBoolean(d);
            if (uc <= 0 && !um) return false;
            if (mode == UNREAD_FIRST_UNMUTED && mc != null) {
                if (cachedDlgIdField == null) {
                    cachedDlgIdField = findFieldInHierarchy(d.getClass(), "id");
                }
                if (cachedDlgIdField != null) {
                    long did = cachedDlgIdField.getLong(d);
                    if (isDialogMutedInternal(mc, did)) return false;
                }
            }
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    // =========================================================================
    // Blank Channel Preview Self-Heal + [DialogPreviewDiag] (DialogCell.v())
    // =========================================================================

    private static volatile boolean dpMetaParsed = false;
    private static volatile String dpMcClass = "";
    private static volatile String dpMcGetInstance = "";
    private static volatile String dpMcGetInputPeer = "";
    private static volatile String dpMcLoadUnknownDialog = "";
    private static volatile String dpMcGetDialog = "";
    private static volatile Method cachedDpGetDialogMethod;
    private static volatile String dpDcAccountField = "";
    private static volatile String dpDcDialogIdField = "";
    private static volatile String dpDcFolderIdField = "";
    private static volatile String dpDcTopicIdField = "";
    private static volatile String dpDcLastDateField = "";
    private static volatile String dpDcMessageField = "";
    private static volatile String dpDcMsgLayoutField = "";

    private static volatile Field cachedDpAccountField;
    private static volatile Field cachedDpDialogIdField;
    private static volatile Field cachedDpFolderIdField;
    private static volatile Field cachedDpTopicIdField;
    private static volatile Field cachedDpLastDateField;
    private static volatile Field cachedDpMessageField;
    private static volatile Field cachedDpMsgLayoutField;
    private static volatile Method cachedDpGetInstanceMethod;
    private static volatile Method cachedDpGetInputPeerMethod;
    private static volatile Method cachedDpLoadUnknownDialogMethod;
    private static volatile boolean dpFieldsResolved = false;
    private static volatile boolean dpMethodsResolved = false;

    private static final java.util.concurrent.ConcurrentHashMap<Long, Long> dpHealCooldown =
            new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.concurrent.ConcurrentHashMap<Long, Boolean> dpEmptyLayoutLogged =
            new java.util.concurrent.ConcurrentHashMap<>();
    private static volatile int dpHealSessionCount = 0;
    private static volatile int dpEmptyLayoutLogCount = 0;
    private static final long DP_HEAL_COOLDOWN_MS = 10L * 60L * 1000L;
    private static final int DP_HEAL_MAX_PER_SESSION = 30;

    private static String getDialogPreviewMeta() {
        return "";
    }

    private static void ensureDialogPreviewMeta() {
        if (dpMetaParsed) return;
        dpMetaParsed = true;
        String raw = getDialogPreviewMeta();
        if (raw == null || raw.isEmpty()) return;
        String[] p = raw.split("\\|", -1);
        if (p.length >= 11) {
            dpMcClass = p[0];
            dpMcGetInstance = p[1];
            dpMcGetInputPeer = p[2];
            dpMcLoadUnknownDialog = p[3];
            dpDcAccountField = p[4];
            dpDcDialogIdField = p[5];
            dpDcFolderIdField = p[6];
            dpDcTopicIdField = p[7];
            dpDcLastDateField = p[8];
            dpDcMessageField = p[9];
            dpDcMsgLayoutField = p[10];
            if (p.length >= 12) dpMcGetDialog = p[11];
        }
    }

    public static void onDialogCellLayoutBuilt(Object cell) {
        if (cell == null) return;
        try {
            ensureDialogPreviewMeta();
            if (dpDcDialogIdField.isEmpty() || dpDcMessageField.isEmpty()) return;
            if (!dpFieldsResolved) {
                Class<?> cls = cell.getClass();
                cachedDpAccountField = dpDcAccountField.isEmpty() ? null : findFieldInHierarchy(cls, dpDcAccountField);
                cachedDpDialogIdField = findFieldInHierarchy(cls, dpDcDialogIdField);
                cachedDpFolderIdField = dpDcFolderIdField.isEmpty() ? null : findFieldInHierarchy(cls, dpDcFolderIdField);
                cachedDpTopicIdField = dpDcTopicIdField.isEmpty() ? null : findFieldInHierarchy(cls, dpDcTopicIdField);
                cachedDpLastDateField = dpDcLastDateField.isEmpty() ? null : findFieldInHierarchy(cls, dpDcLastDateField);
                cachedDpMessageField = findFieldInHierarchy(cls, dpDcMessageField);
                cachedDpMsgLayoutField = dpDcMsgLayoutField.isEmpty() ? null : findFieldInHierarchy(cls, dpDcMsgLayoutField);
                dpFieldsResolved = true;
            }
            if (cachedDpDialogIdField == null || cachedDpMessageField == null) return;

            final long dialogId = cachedDpDialogIdField.getLong(cell);
            if (dialogId == 0L) return;
            if (cachedDpFolderIdField != null && cachedDpFolderIdField.getInt(cell) != 0) return;
            if (cachedDpTopicIdField != null && cachedDpTopicIdField.getLong(cell) != 0L) return;
            final int lastDate = (cachedDpLastDateField != null) ? cachedDpLastDateField.getInt(cell) : 0;
            if (lastDate <= 0) return;

            final Object msgObj = cachedDpMessageField.get(cell);
            if (msgObj == null) {
                // Case A: Dialog has last_message_date > 0, but MessagesController.dialogMessage(dialogId) is null.
                long now = System.currentTimeMillis();
                Long prev = dpHealCooldown.get(dialogId);
                if (prev != null && (now - prev) < DP_HEAL_COOLDOWN_MS) return;
                if (dpHealSessionCount >= DP_HEAL_MAX_PER_SESSION) return;
                dpHealCooldown.put(dialogId, now);
                final int attempt = ++dpHealSessionCount;
                final int account = (cachedDpAccountField != null) ? cachedDpAccountField.getInt(cell) : 0;
                Context ctx = VortexGramPrefs.getAppContext();
                if (ctx != null) {
                    VortexGramLogManager.i(ctx,
                            "[DialogPreviewDiag] BLANK(msg=null) dialog=" + dialogId
                                    + " date=" + lastDate + " acc=" + account
                                    + " -> loadUnknownDialog queued (#" + attempt + ")");
                }
                long delayMs = Math.min(3000L, 150L * attempt);
                new Handler(Looper.getMainLooper()).postDelayed(() -> triggerLoadUnknownDialog(account, dialogId), delayMs);
                return;
            }

            // Case B: msgObj != null, yet StaticLayout is null or empty -> log once per dialog for verification.
            if (cachedDpMsgLayoutField != null && dpEmptyLayoutLogCount < 20) {
                Object slObj = cachedDpMsgLayoutField.get(cell);
                boolean emptyLayout = (slObj == null);
                if (!emptyLayout && slObj instanceof android.text.StaticLayout) {
                    CharSequence txt = ((android.text.StaticLayout) slObj).getText();
                    if (txt == null || txt.length() == 0) emptyLayout = true;
                }
                if (emptyLayout && dpEmptyLayoutLogged.putIfAbsent(dialogId, Boolean.TRUE) == null) {
                    dpEmptyLayoutLogCount++;
                    Context ctx = VortexGramPrefs.getAppContext();
                    if (ctx != null) {
                        VortexGramLogManager.i(ctx,
                                "[DialogPreviewDiag] BLANK(layout=empty) dialog=" + dialogId
                                        + " date=" + lastDate + " layoutNull=" + (slObj == null)
                                        + " msgCls=" + msgObj.getClass().getSimpleName());
                    }
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static void triggerLoadUnknownDialog(int account, long dialogId) {
        try {
            if (dpMcClass.isEmpty() || dpMcGetInstance.isEmpty()
                    || dpMcGetInputPeer.isEmpty() || dpMcLoadUnknownDialog.isEmpty()) {
                return;
            }
            if (!dpMethodsResolved) {
                ClassLoader cl = VortexGramChatList.class.getClassLoader();
                Class<?> mcCls = Class.forName(dpMcClass, false, cl);
                cachedDpGetInstanceMethod = mcCls.getDeclaredMethod(dpMcGetInstance, int.class);
                cachedDpGetInstanceMethod.setAccessible(true);
                cachedDpGetInputPeerMethod = mcCls.getDeclaredMethod(dpMcGetInputPeer, long.class);
                cachedDpGetInputPeerMethod.setAccessible(true);
                Class<?> inputPeerCls = cachedDpGetInputPeerMethod.getReturnType();
                cachedDpLoadUnknownDialogMethod = mcCls.getDeclaredMethod(dpMcLoadUnknownDialog, inputPeerCls, long.class);
                cachedDpLoadUnknownDialogMethod.setAccessible(true);
                dpMethodsResolved = true;
            }
            if (cachedDpGetInstanceMethod == null || cachedDpGetInputPeerMethod == null
                    || cachedDpLoadUnknownDialogMethod == null) {
                return;
            }
            Object mc = cachedDpGetInstanceMethod.invoke(null, account);
            if (mc == null) return;
            Object peer = cachedDpGetInputPeerMethod.invoke(mc, dialogId);
            if (peer == null) return;
            cachedDpLoadUnknownDialogMethod.invoke(mc, peer, 0L);
        } catch (Throwable t) {
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx != null) {
                VortexGramLogManager.w(ctx, "[DialogPreviewDiag] loadUnknownDialog failed for " + dialogId + ": " + t);
            }
        }
    }

    /**
     * Native single-source-of-truth check: returns true iff {@code dialogId} exists in
     * MessagesController's active dialogs_dict (i.e. subscribed channel, joined group, or active chat).
     * Returns true as a safe fallback only if reflection metadata is unavailable.
     */
    public static boolean isDialogInMyChats(int account, long dialogId) {
        if (dialogId == 0L) return false;
        try {
            ensureDialogPreviewMeta();
            if (dpMcClass.isEmpty() || dpMcGetInstance.isEmpty() || dpMcGetDialog.isEmpty()) {
                return true;
            }
            Method getInst = cachedDpGetInstanceMethod;
            Method getDlg = cachedDpGetDialogMethod;
            if (getInst == null || getDlg == null) {
                ClassLoader cl = VortexGramChatList.class.getClassLoader();
                Class<?> mcCls = Class.forName(dpMcClass, false, cl);
                if (getInst == null) {
                    getInst = mcCls.getDeclaredMethod(dpMcGetInstance, int.class);
                    getInst.setAccessible(true);
                    cachedDpGetInstanceMethod = getInst;
                }
                if (getDlg == null) {
                    getDlg = mcCls.getDeclaredMethod(dpMcGetDialog, long.class);
                    getDlg.setAccessible(true);
                    cachedDpGetDialogMethod = getDlg;
                }
            }
            Object mc = getInst.invoke(null, account);
            if (mc == null) return true;
            Object dlg = getDlg.invoke(mc, dialogId);
            return dlg != null;
        } catch (Throwable ignored) {
            return true;
        }
    }
}
