package dev.vortexnode.vortexgram.extension;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Built-in Core search filter ("Only in my chats" / "Только в моих чатах").
 *
 * Places a slim 36dp native checkbox strip directly beneath Telegram's search tabs
 * (Chats | Channels | Apps | Posts | ...) inside SearchViewPager and filters ALL 4
 * global search pipelines when checked:
 *  1. Chats tab (SearchAdapterHelper contacts.search)
 *  2. Channels tab (TL_contacts_found.results -> cleared; keeps my_results & messages in own channels)
 *  3. Apps/Bots tab (TL_contacts_found.results -> cleared; keeps my_results)
 *  4. Posts tab (channels.searchPosts -> skipped cleanly, preserving quota + localized placeholder)
 *
 * Default after install: OFF (unchecked). State is persisted across search sessions.
 */
public final class VortexGramSearchFilter {
    private static final String TAG = "[SearchFilter] ";
    private static final String BAR_TAG = "vg_search_filter_bar";
    private static final String POSTS_STUB_TAG = "vg_posts_disabled_stub";
    private static final int BAR_HEIGHT_DP = 36;

    /**
     * Populated at patch time by VortexGramCorePatch:
     * dialogsSearchHelperClass|searchMethodName|channelsField|botsField|postsField|channelsQueryField|botsQueryField|postsQueryField
     */
    private static volatile String SEARCH_META = "";

    public static void registerMeta(String meta) {
        if (meta != null && !meta.isEmpty()) {
            SEARCH_META = meta;
            metaParsed = false;
        }
    }

    private static volatile boolean metaParsed = false;
    private static volatile String fDialogsSearchHelperClass = "";
    private static volatile String fSearchMethodName = "";
    private static volatile String fChannelsField = "";
    private static volatile String fBotsField = "";
    private static volatile String fPostsField = "";
    private static volatile String fChannelsQueryField = "";
    private static volatile String fBotsQueryField = "";
    private static volatile String fPostsQueryField = "";
    private static volatile String fDialogsField = "";
    private static volatile String fDialogsQueryField = "";
    private static volatile String fDialogsMsgQueryField = "";

    private static volatile WeakReference<Object> lastPagerRef = null;
    private static volatile WeakReference<View> lastSearchViewRef = null;
    private static volatile int lastSearchPos = 0;
    private static volatile String lastSearchQuery = "";

    private static final AtomicInteger chatsHits = new AtomicInteger(0);
    private static final AtomicInteger peersHits = new AtomicInteger(0);
    private static final AtomicInteger postsHits = new AtomicInteger(0);
    private static volatile boolean chatsLogged = false;
    private static volatile boolean peersLogged = false;
    private static volatile boolean postsLogged = false;

    private static volatile Method cachedSearchMethod = null;
    private static volatile Method cachedGetTabsViewMethod = null;

    private VortexGramSearchFilter() {}

    private static void ensureMetaParsed() {
        if (metaParsed) return;
        metaParsed = true;
        try {
            String raw = SEARCH_META;
            if (raw == null || raw.isEmpty()) return;
            String[] p = raw.split("\\|", -1);
            if (p.length >= 1) fDialogsSearchHelperClass = p[0];
            if (p.length >= 2) fSearchMethodName = p[1];
            if (p.length >= 3) fChannelsField = p[2];
            if (p.length >= 4) fBotsField = p[3];
            if (p.length >= 5) fPostsField = p[4];
            if (p.length >= 6) fChannelsQueryField = p[5];
            if (p.length >= 7) fBotsQueryField = p[6];
            if (p.length >= 8) fPostsQueryField = p[7];
            if (p.length >= 9) fDialogsField = p[8];
            if (p.length >= 10) fDialogsQueryField = p[9];
            if (p.length >= 11) fDialogsMsgQueryField = p[10];
        } catch (Throwable ignored) {}
    }

    public static String getBridgeStatus() {
        ensureMetaParsed();
        boolean on = VortexGramPrefs.isSearchOnlyMyChatsEnabled(null);
        return "onlyMy=" + on
            + ",c=" + chatsHits.get()
            + ",p=" + peersHits.get()
            + ",po=" + postsHits.get();
    }

    // =========================================================================
    // 1. Search Pipeline Filter Hooks
    // =========================================================================

    /**
     * Tab 1 ("Chats"): SearchAdapterHelper contacts.search callback.
     * Scoped strictly to DialogsSearchAdapter's SearchAdapterHelper subclass.
     */
    public static boolean filterAllowGlobalResults(boolean stockAllow, Object helper) {
        if (!stockAllow) return false;
        if (helper == null) return true;
        try {
            ensureMetaParsed();
            if (!fDialogsSearchHelperClass.isEmpty()
                && !helper.getClass().getName().equals(fDialogsSearchHelperClass)) {
                return true;
            }
            if (VortexGramPrefs.isSearchOnlyMyChatsEnabled(null)) {
                int cnt = chatsHits.incrementAndGet();
                if (!chatsLogged) {
                    chatsLogged = true;
                    VortexGramLogManager.i(null, TAG + "Chats tab: suppressed global results (hits=" + cnt + ")");
                }
                return false;
            }
        } catch (Throwable ignored) {}
        return true;
    }

    /**
     * Tab 2 ("Channels") & Tab 3 ("Apps"): TL_contacts_found.results (global unsubscribed peers).
     * Keeps TL_contacts_found.my_results (subscribed channels/bots) and own messages intact.
     */
    private static volatile boolean leftPeersLogged = false;

    public static ArrayList<?> filterGlobalPeersList(ArrayList<?> results) {
        if (results == null || results.isEmpty()) return results;
        try {
            if (VortexGramPrefs.isSearchOnlyMyChatsEnabled(null)) {
                int cnt = peersHits.incrementAndGet();
                if (!peersLogged) {
                    peersLogged = true;
                    VortexGramLogManager.i(null, TAG + "Channels/Apps tab: filtered " + results.size() + " global peer(s) (hits=" + cnt + ")");
                }
                return new ArrayList<>();
            }
        } catch (Throwable ignored) {}
        return results;
    }

    /**
     * Tab 2 ("Channels") & Tab 3 ("Apps"): TL_contacts_found.my_results.
     * Strips channels/chats that the user has unsubscribed from (chat.left == true)
     * when "Only in my chats" is checked.
     */
    public static ArrayList<?> filterMyPeersList(Object tlFound, ArrayList<?> myResults) {
        if (tlFound == null || myResults == null || myResults.isEmpty()) return myResults;
        try {
            if (!VortexGramPrefs.isSearchOnlyMyChatsEnabled(null)) return myResults;

            java.util.HashSet<Long> leftChatIds = null;
            Field chatsF = findFieldInHierarchy(tlFound.getClass(), "chats");
            if (chatsF != null) {
                Object chatsObj = chatsF.get(tlFound);
                if (chatsObj instanceof ArrayList) {
                    ArrayList<?> chats = (ArrayList<?>) chatsObj;
                    for (int i = 0; i < chats.size(); i++) {
                        Object ch = chats.get(i);
                        if (ch == null) continue;
                        Field leftF = findFieldInHierarchy(ch.getClass(), "left");
                        if (leftF != null && leftF.getBoolean(ch)) {
                            Field idF = findFieldInHierarchy(ch.getClass(), "id");
                            if (idF != null) {
                                long cid = idF.getLong(ch);
                                if (cid != 0L) {
                                    if (leftChatIds == null) leftChatIds = new java.util.HashSet<>();
                                    leftChatIds.add(cid);
                                }
                            }
                        }
                    }
                }
            }

            ArrayList<Object> filtered = new ArrayList<>(myResults.size());
            int removed = 0;
            for (int i = 0; i < myResults.size(); i++) {
                Object peer = myResults.get(i);
                if (peer == null) continue;
                long rawChatId = 0L;
                long dialogId = 0L;
                Field chIdF = findFieldInHierarchy(peer.getClass(), "channel_id");
                if (chIdF != null) rawChatId = chIdF.getLong(peer);
                if (rawChatId == 0L) {
                    Field chatIdF = findFieldInHierarchy(peer.getClass(), "chat_id");
                    if (chatIdF != null) rawChatId = chatIdF.getLong(peer);
                }
                if (rawChatId != 0L) {
                    dialogId = -rawChatId;
                } else {
                    Field userIdF = findFieldInHierarchy(peer.getClass(), "user_id");
                    if (userIdF != null) dialogId = userIdF.getLong(peer);
                }
                boolean isLeft = (rawChatId != 0L && leftChatIds != null && leftChatIds.contains(rawChatId));
                boolean notInDialogs = (dialogId != 0L && !VortexGramChatList.isDialogInMyChats(0, dialogId));
                if (isLeft || notInDialogs) {
                    removed++;
                } else {
                    filtered.add(peer);
                }
            }
            if (removed > 0) {
                if (!leftPeersLogged) {
                    leftPeersLogged = true;
                    VortexGramLogManager.i(null, TAG + "Channels/Apps tab: filtered " + removed + " unsubscribed peer(s)");
                }
                return filtered;
            }
        } catch (Throwable ignored) {}
        return myResults;
    }

    /**
     * Tab 4 ("Posts"): channels.searchPosts (global public channel posts).
     */
    public static boolean shouldBlockGlobalPostsSearch() {
        try {
            if (VortexGramPrefs.isSearchOnlyMyChatsEnabled(null)) {
                int cnt = postsHits.incrementAndGet();
                if (!postsLogged) {
                    postsLogged = true;
                    VortexGramLogManager.i(null, TAG + "Posts tab: blocked global channels.searchPosts (hits=" + cnt + ")");
                }
                return true;
            }
        } catch (Throwable ignored) {}
        return false;
    }

    // =========================================================================
    // 2. SearchViewPager Layout, Inline Checkbox Bar (Variant B) & Posts Stub
    // =========================================================================

    /**
     * Hooked in DialogsActivity's SearchViewPager padding updater right before writing SearchViewPager.topPadding.
     * Adds 36dp to topPad so EVERY search tab (Chats, Channels, Apps, Posts, Media, Downloads, Links, Files, Music, Voice)
     * sits cleanly below the inline filter strip with zero clipping.
     */
    public static int adjustSearchPageTopPadding(View container, int topPad) {
        try {
            if (container != null && container.getContext() != null) {
                return topPad + dp(container.getContext(), BAR_HEIGHT_DP);
            }
        } catch (Throwable ignored) {}
        return topPad;
    }

    /**
     * Hooked at index 0 of SearchViewPager.search(View, int, String, boolean) to track the active tab and query
     * so tapping the checkbox immediately re-runs the current search and keeps the Posts tab placeholder synced.
     */
    public static void onSearchDispatched(Object pager, View view, int position, String query) {
        try {
            if (pager != null) {
                lastPagerRef = new WeakReference<>(pager);
                if (pager instanceof ViewGroup) {
                    View existingBar = ((ViewGroup) pager).findViewWithTag(BAR_TAG);
                    if (existingBar instanceof FilterBarView) {
                        ((FilterBarView) existingBar).syncThemeIfNeeded();
                    }
                }
                syncPostsPlaceholder(pager);
            }
            if (view != null) lastSearchViewRef = new WeakReference<>(view);
            lastSearchPos = position;
            lastSearchQuery = (query != null) ? query : "";
        } catch (Throwable ignored) {}
    }

    /**
     * Hooked at index 0 of SearchViewPager.onAttachedToWindow()V.
     * Injects the slim 36dp native checkbox strip directly under the search tabs bar.
     */
    public static void attachFilterBar(final FrameLayout pager) {
        if (pager == null) return;
        try {
            ensureMetaParsed();
            lastPagerRef = new WeakReference<>(pager);
            final Context ctx = pager.getContext();
            if (ctx == null) return;

            View existing = pager.findViewWithTag(BAR_TAG);
            if (existing instanceof FilterBarView) {
                ((FilterBarView) existing).syncState();
                existing.bringToFront();
                positionBarBelowTabs(pager, existing);
                syncPostsPlaceholder(pager);
                return;
            }

            final FilterBarView bar = new FilterBarView(ctx, pager);
            bar.setTag(BAR_TAG);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(ctx, BAR_HEIGHT_DP),
                Gravity.TOP
            );
            pager.addView(bar, lp);
            bar.bringToFront();

            final Runnable reposition = () -> {
                positionBarBelowTabs(pager, bar);
                syncPostsPlaceholder(pager);
            };
            pager.post(reposition);
            pager.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or2, ob) -> positionBarBelowTabs(pager, bar));

            final View tabsView = resolveTabsView(pager);
            if (tabsView != null) {
                tabsView.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or2, ob) -> positionBarBelowTabs(pager, bar));
            }
            syncPostsPlaceholder(pager);
        } catch (Throwable t) {
            VortexGramLogManager.w(null, TAG + "attachFilterBar error: " + t.getMessage());
        }
    }

    /**
     * Shows a clean localized placeholder covering the Posts tab's native global-search stub
     * whenever "Only in my chats" is checked, and restores the native stub immediately when unchecked.
     */
    private static void syncPostsPlaceholder(Object pager) {
        if (pager == null) return;
        try {
            ensureMetaParsed();
            if (fPostsField.isEmpty()) return;
            Field pf = findFieldInHierarchy(pager.getClass(), fPostsField);
            if (pf == null) return;
            Object postsObj = pf.get(pager);
            if (!(postsObj instanceof FrameLayout)) return;
            final FrameLayout postsView = (FrameLayout) postsObj;
            final Context ctx = postsView.getContext();
            if (ctx == null) return;

            boolean enabled = VortexGramPrefs.isSearchOnlyMyChatsEnabled(ctx);
            View existing = postsView.findViewWithTag(POSTS_STUB_TAG);
            if (existing instanceof PostsDisabledStubView) {
                PostsDisabledStubView stub = (PostsDisabledStubView) existing;
                stub.syncThemeAndInsets(postsView);
                stub.setVisibility(enabled ? View.VISIBLE : View.GONE);
                if (enabled) stub.bringToFront();
                return;
            }
            if (!enabled) return;

            final PostsDisabledStubView stub = new PostsDisabledStubView(ctx);
            stub.setTag(POSTS_STUB_TAG);
            stub.syncThemeAndInsets(postsView);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            );
            postsView.addView(stub, lp);
            stub.setVisibility(View.VISIBLE);
            stub.bringToFront();

            postsView.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or2, ob) -> {
                if (stub.getVisibility() == View.VISIBLE) {
                    stub.syncThemeAndInsets(postsView);
                    stub.bringToFront();
                }
            });
        } catch (Throwable ignored) {}
    }

    private static View resolveTabsView(Object pager) {
        if (pager == null) return null;
        try {
            if (cachedGetTabsViewMethod == null) {
                Method m = pager.getClass().getMethod("getTabsView");
                m.setAccessible(true);
                cachedGetTabsViewMethod = m;
            }
            Object tv = cachedGetTabsViewMethod.invoke(pager);
            if (tv instanceof View) return (View) tv;
        } catch (Throwable ignored) {}
        return null;
    }

    private static void positionBarBelowTabs(FrameLayout pager, View bar) {
        if (pager == null || bar == null) return;
        try {
            View tabs = resolveTabsView(pager);
            if (tabs != null && tabs.getHeight() > 0 && tabs.isAttachedToWindow() && pager.isAttachedToWindow()) {
                int[] tabsLoc = new int[2];
                int[] pagerLoc = new int[2];
                tabs.getLocationInWindow(tabsLoc);
                pager.getLocationInWindow(pagerLoc);
                float targetY = (tabsLoc[1] + tabs.getHeight()) - pagerLoc[1];
                if (targetY >= 0f && Math.abs(bar.getTranslationY() - targetY) > 0.5f) {
                    bar.setTranslationY(targetY);
                }
            }
            bar.bringToFront();
        } catch (Throwable ignored) {}
    }

    private static void retriggerActiveSearch(FrameLayout pager) {
        if (pager == null) return;
        try {
            ensureMetaParsed();
            if (fSearchMethodName.isEmpty()) return;

            // Clear cached query strings on Channels / Apps / Posts adapters so identical query always refreshes
            clearNestedQueryField(pager, fChannelsField, fChannelsQueryField);
            clearNestedQueryField(pager, fBotsField, fBotsQueryField);
            clearNestedQueryField(pager, fPostsField, fPostsQueryField);
            clearNestedQueryField(pager, fDialogsField, fDialogsQueryField);
            clearNestedQueryField(pager, fDialogsField, fDialogsMsgQueryField);

            View activeView = (lastSearchViewRef != null) ? lastSearchViewRef.get() : null;
            int pos = lastSearchPos;
            String q = lastSearchQuery;
            if (q == null || q.isEmpty()) return;

            if (cachedSearchMethod == null) {
                Method m = findMethodInHierarchy(pager.getClass(), fSearchMethodName,
                    View.class, int.class, String.class, boolean.class);
                if (m != null) {
                    m.setAccessible(true);
                    cachedSearchMethod = m;
                }
            }
            if (cachedSearchMethod != null && activeView != null) {
                cachedSearchMethod.invoke(pager, activeView, pos, q, true);
            }
        } catch (Throwable t) {
            VortexGramLogManager.w(null, TAG + "retriggerActiveSearch error: " + t.getMessage());
        }
    }

    private static void clearNestedQueryField(Object pager, String adapterFieldName, String queryFieldName) {
        if (pager == null || adapterFieldName.isEmpty() || queryFieldName.isEmpty()) return;
        try {
            Field af = findFieldInHierarchy(pager.getClass(), adapterFieldName);
            if (af == null) return;
            Object adapter = af.get(pager);
            if (adapter == null) return;
            Field qf = findFieldInHierarchy(adapter.getClass(), queryFieldName);
            if (qf != null && qf.getType() == String.class) {
                qf.set(adapter, null);
            }
        } catch (Throwable ignored) {}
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

    private static Method findMethodInHierarchy(Class<?> cls, String name, Class<?>... params) {
        Class<?> c = cls;
        while (c != null && c != Object.class) {
            try {
                Method m = c.getDeclaredMethod(name, params);
                m.setAccessible(true);
                return m;
            } catch (NoSuchMethodException ignored) {
                c = c.getSuperclass();
            }
        }
        return null;
    }

    private static int dp(Context ctx, float dp) {
        return Math.round(dp * ctx.getResources().getDisplayMetrics().density);
    }

    private static volatile String sGraySectionClass = "";
    private static volatile Method sGraySectionUpdateColors = null;

    public static void registerGraySectionClass(String clsName) {
        if (clsName != null && !clsName.isEmpty()) {
            sGraySectionClass = clsName;
            sGraySectionUpdateColors = null;
        }
    }

    private static void refreshPagerGraySections(View root) {
        if (root == null) return;
        try {
            refreshGraySectionsWalk(root, 0);
        } catch (Throwable ignored) {}
    }

    private static void refreshGraySectionsWalk(View v, int depth) {
        if (v == null || depth > 10) return;
        String clsName = v.getClass().getName();
        String target = sGraySectionClass;
        boolean isGraySection = (!target.isEmpty() && target.equals(clsName))
                || clsName.contains("GraySectionCell");
        if (isGraySection) {
            try {
                Method m = sGraySectionUpdateColors;
                if (m == null) {
                    m = v.getClass().getMethod("updateColors");
                    m.setAccessible(true);
                    sGraySectionUpdateColors = m;
                }
                m.invoke(v);
            } catch (Throwable ignored) {}
            return;
        }
        if (v instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) v;
            int n = vg.getChildCount();
            for (int i = 0; i < n; i++) {
                refreshGraySectionsWalk(vg.getChildAt(i), depth + 1);
            }
        }
    }

    private static int resolveLiveBgColor(Context ctx) {
        int fallbackDark = VortexGramHooks.isTelegramThemeDark(ctx) ? 0xFF17181C : 0xFFFFFFFF;
        int live = VortexGramHooks.getTelegramThemeColor(ctx, "windowBackgroundWhite", fallbackDark);
        if (isColorDark(live) && VortexGramPrefs.isAmoledBlack(ctx)) {
            return 0xFF000000;
        }
        return live;
    }

    private static boolean isColorDark(int color) {
        double lum = (0.2126 * Color.red(color) + 0.7152 * Color.green(color) + 0.0722 * Color.blue(color)) / 255.0;
        return lum < 0.5;
    }

    private static boolean isDarkTheme(Context ctx) {
        try {
            return isColorDark(resolveLiveBgColor(ctx));
        } catch (Throwable ignored) {
            try {
                int uiMode = ctx.getResources().getConfiguration().uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK;
                return uiMode == android.content.res.Configuration.UI_MODE_NIGHT_YES;
            } catch (Throwable ignored2) {
                return false;
            }
        }
    }

    private static int resolveAccentColor(Context ctx) {
        try {
            int c = VortexGramOneUi.getAccentColor(ctx);
            if (c != 0) return c;
        } catch (Throwable ignored) {}
        return 0xFF6C9FFF;
    }

    // =========================================================================
    // 3. Slim Native Checkbox Bar View (Variant B)
    // =========================================================================

    private static final class FilterBarView extends LinearLayout {
        private final FrameLayout pager;
        private final CheckBoxView checkBox;
        private final TextView label;
        private final Paint dividerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int lastAppliedBg = 0;
        private int lastAppliedAccent = 0;
        private int lastAppliedChecked = -1;

        FilterBarView(Context ctx, FrameLayout pager) {
            super(ctx);
            this.pager = pager;
            setOrientation(HORIZONTAL);
            setGravity(Gravity.CENTER_VERTICAL);
            setClickable(true);
            setFocusable(true);
            setWillNotDraw(false);
            setPadding(dp(ctx, 16), 0, dp(ctx, 16), 0);

            dividerPaint.setStrokeWidth(Math.max(1f, ctx.getResources().getDisplayMetrics().density * 0.5f));

            checkBox = new CheckBoxView(ctx);
            int cbSize = dp(ctx, 18);
            LayoutParams cbLp = new LayoutParams(cbSize, cbSize);
            cbLp.rightMargin = dp(ctx, 10);
            addView(checkBox, cbLp);

            label = new TextView(ctx);
            label.setText(VortexGramLocales.t(ctx, "search_only_my_chats_inline"));
            label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
            label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            label.setSingleLine(true);
            addView(label, new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            syncState();

            setOnClickListener(v -> {
                boolean next = !VortexGramPrefs.isSearchOnlyMyChatsEnabled(ctx);
                VortexGramPrefs.setSearchOnlyMyChatsEnabled(ctx, next);
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                syncState();
                syncPostsPlaceholder(this.pager);
                VortexGramLogManager.i(ctx, TAG + "toggled onlyMyChats=" + next + " queryLen=" + (lastSearchQuery != null ? lastSearchQuery.length() : 0));
                retriggerActiveSearch(this.pager);
            });
        }

        void syncThemeIfNeeded() {
            Context ctx = getContext();
            if (ctx == null) return;
            int bg = resolveLiveBgColor(ctx);
            int accent = resolveAccentColor(ctx);
            int chk = VortexGramPrefs.isSearchOnlyMyChatsEnabled(ctx) ? 1 : 0;
            if (bg != lastAppliedBg || accent != lastAppliedAccent || chk != lastAppliedChecked) {
                syncState();
            }
        }

        void syncState() {
            Context ctx = getContext();
            boolean checked = VortexGramPrefs.isSearchOnlyMyChatsEnabled(ctx);
            int bg = resolveLiveBgColor(ctx);
            boolean dark = isColorDark(bg);
            int accent = resolveAccentColor(ctx);
            boolean themeSwitched = (lastAppliedBg != 0 && (lastAppliedBg != bg || lastAppliedAccent != accent));
            lastAppliedBg = bg;
            lastAppliedAccent = accent;
            lastAppliedChecked = checked ? 1 : 0;
            if (themeSwitched && pager != null) {
                refreshPagerGraySections(pager);
            }
            setBackgroundColor(bg);
            int divCol = VortexGramHooks.getTelegramThemeColor(ctx, "divider", dark ? 0x22FFFFFF : 0x18000000);
            dividerPaint.setColor(divCol);
            checkBox.setChecked(checked, accent, dark);
            if (checked) {
                int activeTxt = VortexGramHooks.getTelegramThemeColor(ctx, "windowBackgroundWhiteBlackText", dark ? 0xFFF2F2F7 : 0xFF111114);
                label.setTextColor(activeTxt);
            } else {
                int inactiveTxt = VortexGramHooks.getTelegramThemeColor(ctx, "windowBackgroundWhiteGrayText2", dark ? 0xAAFFFFFF : 0x99000000);
                label.setTextColor(inactiveTxt);
            }
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            syncThemeIfNeeded();
        }

        @Override
        protected void onVisibilityChanged(View changedView, int visibility) {
            super.onVisibilityChanged(changedView, visibility);
            if (visibility == View.VISIBLE) {
                syncThemeIfNeeded();
            }
        }

        @Override
        protected void dispatchDraw(Canvas canvas) {
            syncThemeIfNeeded();
            super.dispatchDraw(canvas);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float y = getHeight() - dividerPaint.getStrokeWidth() * 0.5f;
            canvas.drawLine(0f, y, getWidth(), y, dividerPaint);
        }
    }

    private static final class CheckBoxView extends View {
        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint checkPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private final Path checkPath = new Path();
        private boolean checked = false;
        private int accentColor = 0xFF6C9FFF;
        private boolean dark = true;

        CheckBoxView(Context ctx) {
            super(ctx);
            float d = ctx.getResources().getDisplayMetrics().density;
            fillPaint.setStyle(Paint.Style.FILL);
            strokePaint.setStyle(Paint.Style.STROKE);
            strokePaint.setStrokeWidth(1.6f * d);
            checkPaint.setStyle(Paint.Style.STROKE);
            checkPaint.setStrokeWidth(2.0f * d);
            checkPaint.setStrokeCap(Paint.Cap.ROUND);
            checkPaint.setStrokeJoin(Paint.Join.ROUND);
        }

        void setChecked(boolean checked, int accentColor, boolean dark) {
            this.checked = checked;
            this.accentColor = accentColor;
            this.dark = dark;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth();
            float h = getHeight();
            if (w <= 0f || h <= 0f) return;
            float inset = strokePaint.getStrokeWidth() * 0.5f;
            float r = w * 0.24f;
            rect.set(inset, inset, w - inset, h - inset);

            if (checked) {
                fillPaint.setColor(accentColor);
                canvas.drawRoundRect(rect, r, r, fillPaint);

                int lum = (int) (0.299 * Color.red(accentColor) + 0.587 * Color.green(accentColor) + 0.114 * Color.blue(accentColor));
                checkPaint.setColor(lum > 150 ? 0xFF0E0E12 : 0xFFFFFFFF);
                checkPath.reset();
                checkPath.moveTo(w * 0.25f, h * 0.52f);
                checkPath.lineTo(w * 0.43f, h * 0.70f);
                checkPath.lineTo(w * 0.76f, h * 0.32f);
                canvas.drawPath(checkPath, checkPaint);
            } else {
                strokePaint.setColor(dark ? 0x77FFFFFF : 0x66000000);
                canvas.drawRoundRect(rect, r, r, strokePaint);
            }
        }
    }

    // =========================================================================
    // 4. Localized Posts Tab Disabled Placeholder
    // =========================================================================

    private static final class PostsDisabledStubView extends FrameLayout {
        private final LinearLayout content;
        private final SearchOffIconView iconView;
        private final TextView titleView;
        private final TextView subtitleView;
        private int lastStubBg = 0;
        private int lastStubAccent = 0;

        @Override
        protected void dispatchDraw(Canvas canvas) {
            Context ctx = getContext();
            if (ctx != null) {
                int bg = resolveLiveBgColor(ctx);
                int accent = resolveAccentColor(ctx);
                if (bg != lastStubBg || accent != lastStubAccent) {
                    syncThemeAndInsets(getParent() instanceof FrameLayout ? (FrameLayout) getParent() : null);
                }
            }
            super.dispatchDraw(canvas);
        }

        PostsDisabledStubView(Context ctx) {
            super(ctx);
            setClickable(true);
            setFocusable(true);

            content = new LinearLayout(ctx);
            content.setOrientation(LinearLayout.VERTICAL);
            content.setGravity(Gravity.CENTER_HORIZONTAL);
            int sidePad = dp(ctx, 32);
            content.setPadding(sidePad, dp(ctx, 24), sidePad, dp(ctx, 24));

            iconView = new SearchOffIconView(ctx);
            int iconSize = dp(ctx, 56);
            LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(iconSize, iconSize);
            iconLp.bottomMargin = dp(ctx, 16);
            content.addView(iconView, iconLp);

            titleView = new TextView(ctx);
            titleView.setText(VortexGramLocales.t(ctx, "search_posts_disabled_title"));
            titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f);
            titleView.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            titleView.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            );
            titleLp.bottomMargin = dp(ctx, 8);
            content.addView(titleView, titleLp);

            subtitleView = new TextView(ctx);
            subtitleView.setText(VortexGramLocales.t(ctx, "search_posts_disabled_subtitle"));
            subtitleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
            subtitleView.setLineSpacing(dp(ctx, 2), 1.0f);
            subtitleView.setGravity(Gravity.CENTER);
            subtitleView.setMaxWidth(dp(ctx, 300));
            content.addView(subtitleView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ));

            FrameLayout.LayoutParams cLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            );
            addView(content, cLp);
        }

        void syncThemeAndInsets(FrameLayout parentPostsView) {
            Context ctx = getContext();
            int bg = resolveLiveBgColor(ctx);
            boolean dark = isColorDark(bg);
            int accent = resolveAccentColor(ctx);
            lastStubBg = bg;
            lastStubAccent = accent;
            setBackgroundColor(bg);
            titleView.setTextColor(VortexGramHooks.getTelegramThemeColor(ctx, "windowBackgroundWhiteBlackText", dark ? 0xFFF2F2F7 : 0xFF111114));
            subtitleView.setTextColor(VortexGramHooks.getTelegramThemeColor(ctx, "windowBackgroundWhiteGrayText2", dark ? 0x99FFFFFF : 0x88000000));
            iconView.setColors(accent, dark);
            // Refresh localized text in case user switched app language
            titleView.setText(VortexGramLocales.t(ctx, "search_posts_disabled_title"));
            subtitleView.setText(VortexGramLocales.t(ctx, "search_posts_disabled_subtitle"));
            // Offset downward slightly so centering matches Telegram's visible area below top bar
            int topPad = (parentPostsView != null) ? parentPostsView.getPaddingTop() : 0;
            int botPad = (parentPostsView != null) ? parentPostsView.getPaddingBottom() : 0;
            if (getPaddingTop() != 0 || getPaddingBottom() != botPad) {
                setPadding(0, 0, 0, botPad);
            }
            if (topPad > 0 && content.getTranslationY() != 0f) {
                content.setTranslationY(0f);
            }
        }
    }

    private static final class SearchOffIconView extends View {
        private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint slashPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        SearchOffIconView(Context ctx) {
            super(ctx);
            float d = ctx.getResources().getDisplayMetrics().density;
            bgPaint.setStyle(Paint.Style.FILL);
            strokePaint.setStyle(Paint.Style.STROKE);
            strokePaint.setStrokeWidth(2.4f * d);
            strokePaint.setStrokeCap(Paint.Cap.ROUND);
            slashPaint.setStyle(Paint.Style.STROKE);
            slashPaint.setStrokeWidth(2.4f * d);
            slashPaint.setStrokeCap(Paint.Cap.ROUND);
        }

        void setColors(int accent, boolean dark) {
            bgPaint.setColor((accent & 0x00FFFFFF) | (dark ? 0x24000000 : 0x1A000000));
            strokePaint.setColor(accent);
            slashPaint.setColor(accent);
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth();
            float h = getHeight();
            if (w <= 0f || h <= 0f) return;
            float cx = w * 0.5f;
            float cy = h * 0.5f;
            float radius = Math.min(w, h) * 0.48f;
            canvas.drawCircle(cx, cy, radius, bgPaint);

            // Magnifying glass circle + handle
            float glassR = radius * 0.34f;
            float gx = cx - radius * 0.08f;
            float gy = cy - radius * 0.08f;
            canvas.drawCircle(gx, gy, glassR, strokePaint);
            float handleStart = glassR * 0.72f;
            canvas.drawLine(gx + handleStart, gy + handleStart, gx + glassR * 1.45f, gy + glassR * 1.45f, strokePaint);

            // Diagonal slash across magnifying glass
            canvas.drawLine(cx - radius * 0.42f, cy + radius * 0.36f, cx + radius * 0.36f, cy - radius * 0.42f, slashPaint);
        }
    }
}
