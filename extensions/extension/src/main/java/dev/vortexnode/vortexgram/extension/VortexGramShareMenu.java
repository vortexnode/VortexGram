package dev.vortexnode.vortexgram.extension;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.Space;
import android.widget.TextView;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Extended Share Menu (ShareAlert enhancement):
 * - Compact top bar with Author (drop_author) and Caption (drop_media_captions) toggles
 * - Overflow menu (Select all, Group messages, Remove link preview, List/Grid view)
 * - Horizontal folder tabs (auto-hidden when the user has no custom folders)
 *
 * All Telegram class/field/method anchors are resolved structurally at patch/runtime
 * with zero hardcoded R8 names.
 */
public final class VortexGramShareMenu {

    private VortexGramShareMenu() {}

    private static final class ShareState {
        boolean includeAuthor = true;
        boolean includeCaption = true;
        boolean grouped = true;
        boolean removeLinkPreview = false;
        boolean listMode = false;
        boolean allSelected = false;
        int activeFolderIndex = -1; // -1 = All chats
        ArrayList<Object> fullDialogs = null;
        ArrayList<Object> customFilters = null;
        int currentAccount = 0;
    }

    private static final Map<Object, ShareState> STATES =
        Collections.synchronizedMap(new WeakHashMap<Object, ShareState>());
    private static final ThreadLocal<Object> ACTIVE_SHARE_ALERT = new ThreadLocal<>();

    // Structurally resolved anchor names injected from VortexGramCorePatch.kt
    private static volatile String anchorFrameLayoutField;
    private static volatile String anchorGridViewField;
    private static volatile String anchorGridLayoutManagerField;
    private static volatile String anchorListAdapterField;
    private static volatile String anchorSelectedDialogsField;
    private static volatile String anchorUpdateSelectedMethod;
    private static volatile String anchorAdapterDialogsField;
    private static volatile String anchorCurrentAccountField;
    private static volatile String anchorNotifyMethod;
    private static volatile String anchorSetSpanCountMethod;
    private static volatile boolean anchorsInitialized = false;

    // Cached reflection handles
    private static Field fFrameLayout;
    private static Field fGridView;
    private static Field fGridLayoutManager;
    private static Field fListAdapter;
    private static Field fSelectedDialogs;
    private static Method mUpdateSelected;
    private static Field fAdapterDialogs;
    private static Field fCurrentAccount;
    private static Method mNotifyDataSetChanged;
    private static Method mSetSpanCount;
    private static Method mSparsePut;
    private static Method mSparseClear;
    private static Method mSparseSize;
    private static Method mGetAccountInstance;
    private static Method mGetMessagesController;
    private static Method mGetDialogFilters;
    private static Method mFilterIncludesDialog;
    private static Field fFilterName;
    private static Field fDialogId;

    public static void configureAnchors(
        String frameLayoutField,
        String gridViewField,
        String gridLayoutManagerField,
        String listAdapterField,
        String selectedDialogsField,
        String updateSelectedMethod,
        String adapterDialogsField,
        String currentAccountField,
        String notifyMethod,
        String setSpanCountMethod
    ) {
        anchorFrameLayoutField = frameLayoutField;
        anchorGridViewField = gridViewField;
        anchorGridLayoutManagerField = gridLayoutManagerField;
        anchorListAdapterField = listAdapterField;
        anchorSelectedDialogsField = selectedDialogsField;
        anchorUpdateSelectedMethod = updateSelectedMethod;
        anchorAdapterDialogsField = adapterDialogsField;
        anchorCurrentAccountField = currentAccountField;
        anchorNotifyMethod = notifyMethod;
        anchorSetSpanCountMethod = setSpanCountMethod;
        anchorsInitialized = true;
    }

    /**
     * Single-string packed entry point called at the end of ShareAlert's primary constructor.
     */
    public static void onShareAlertCreated(final Object shareAlert, final String packedAnchors) {
        if (!anchorsInitialized && packedAnchors != null && !packedAnchors.isEmpty()) {
            String[] parts = packedAnchors.split("\\|", -1);
            if (parts.length >= 10) {
                configureAnchors(
                    parts[0], parts[1], parts[2], parts[3], parts[4],
                    parts[5], parts[6], parts[7], parts[8], parts[9]
                );
            }
        }
        onShareAlertCreated(shareAlert);
    }

    public static void beginSend(Object shareAlert) {
        ACTIVE_SHARE_ALERT.set(shareAlert);
    }

    public static void endSend() {
        ACTIVE_SHARE_ALERT.remove();
    }

    public static boolean overrideActiveDropAuthor(boolean currentDropAuthor) {
        Object sa = ACTIVE_SHARE_ALERT.get();
        return sa != null ? overrideDropAuthor(sa, currentDropAuthor) : currentDropAuthor;
    }

    public static boolean overrideActiveHideCaption(boolean currentHideCaption) {
        Object sa = ACTIVE_SHARE_ALERT.get();
        return sa != null ? overrideHideCaption(sa, currentHideCaption) : currentHideCaption;
    }

    public static void onBeforeSendParamsActive(Object sendParams) {
        Object sa = ACTIVE_SHARE_ALERT.get();
        if (sa != null) {
            onBeforeSendParams(sa, sendParams);
        }
    }

    /**
     * Called at the end of ShareAlert's primary constructor.
     */
    public static void onShareAlertCreated(final Object shareAlert) {
        if (shareAlert == null) return;
        try {
            Context ctx = extractContext(shareAlert);
            if (ctx == null) return;
            if (!VortexGramPrefs.isExtendedShareMenuEnabled(ctx)) return;
            if (!ensureReflection(shareAlert)) {
                VortexGramLogManager.w(ctx, "ExtendedShareMenu: reflection anchors unavailable");
                return;
            }

            final FrameLayout headerFrame = (FrameLayout) fFrameLayout.get(shareAlert);
            final View gridView = (View) fGridView.get(shareAlert);
            final Object gridLM = fGridLayoutManager.get(shareAlert);
            final Object listAdapter = fListAdapter.get(shareAlert);
            if (headerFrame == null || gridView == null || listAdapter == null) return;

            final ShareState state = new ShareState();
            state.listMode = VortexGramPrefs.isShareAsList(ctx);
            state.currentAccount = resolveAccount(shareAlert);
            STATES.put(shareAlert, state);

            // Load user's custom folders structurally from MessagesController.getDialogFilters()
            state.customFilters = loadCustomFilters(ctx, state.currentAccount);
            final boolean hasFolders = state.customFilters != null && !state.customFilters.isEmpty();

            // Apply saved List/Grid view mode immediately
            if (state.listMode && gridLM != null && mSetSpanCount != null) {
                try {
                    mSetSpanCount.invoke(gridLM, 1);
                } catch (Throwable ignored) {}
            }

            final boolean dark = isDarkTheme(ctx);
            final int bgColor = dark ? 0xFF1F2936 : 0xFFFFFFFF;
            final int chipBgOff = dark ? 0xFF2B3848 : 0xFFEFF2F5;
            final int chipBgOn = dark ? 0xFF244361 : 0xFFE3F2FD;
            final int accentColor = dark ? 0xFF64B5F6 : 0xFF2481CC;
            final int textPrimary = dark ? 0xFFECEFF1 : 0xFF212121;
            final int textMuted = dark ? 0xFF8A99A8 : 0xFF757575;
            final int dividerColor = dark ? 0x22FFFFFF : 0x16000000;

            final LinearLayout barRoot = new LinearLayout(ctx);
            barRoot.setOrientation(LinearLayout.VERTICAL);
            barRoot.setBackgroundColor(bgColor);
            barRoot.setClickable(true);

            // Subtle top hairline
            View topLine = new View(ctx);
            topLine.setBackgroundColor(dividerColor);
            barRoot.addView(topLine, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(ctx, 1))
            ));

            // Row 1: Compact action bar ([Author] [Caption] ... [⋮])
            final int row1Height = dp(ctx, 40);
            LinearLayout row1 = new LinearLayout(ctx);
            row1.setOrientation(LinearLayout.HORIZONTAL);
            row1.setGravity(Gravity.CENTER_VERTICAL);
            row1.setPadding(dp(ctx, 12), dp(ctx, 4), dp(ctx, 6), dp(ctx, 4));

            final TextView authorChip = buildToggleChip(
                ctx,
                VortexGramLocales.t(ctx, "share_toggle_author"),
                true, chipBgOn, chipBgOff, accentColor, textMuted
            );
            authorChip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    state.includeAuthor = !state.includeAuthor;
                    styleToggleChip(authorChip, state.includeAuthor, chipBgOn, chipBgOff, accentColor, textMuted);
                    VortexGramLogManager.d(ctx, "ExtendedShareMenu: includeAuthor=" + state.includeAuthor);
                }
            });
            LinearLayout.LayoutParams lpAuthor = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(ctx, 30)
            );
            lpAuthor.rightMargin = dp(ctx, 8);
            row1.addView(authorChip, lpAuthor);

            final TextView captionChip = buildToggleChip(
                ctx,
                VortexGramLocales.t(ctx, "share_toggle_caption"),
                true, chipBgOn, chipBgOff, accentColor, textMuted
            );
            captionChip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    state.includeCaption = !state.includeCaption;
                    styleToggleChip(captionChip, state.includeCaption, chipBgOn, chipBgOff, accentColor, textMuted);
                    VortexGramLogManager.d(ctx, "ExtendedShareMenu: includeCaption=" + state.includeCaption);
                }
            });
            LinearLayout.LayoutParams lpCaption = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(ctx, 30)
            );
            row1.addView(captionChip, lpCaption);

            Space spacer = new Space(ctx);
            row1.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));

            // Overflow button (⋮)
            final TextView moreBtn = new TextView(ctx);
            moreBtn.setText("\u22EE");
            moreBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
            moreBtn.setTypeface(Typeface.DEFAULT_BOLD);
            moreBtn.setTextColor(textPrimary);
            moreBtn.setGravity(Gravity.CENTER);
            moreBtn.setContentDescription(VortexGramLocales.t(ctx, "share_more_options"));
            moreBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View anchor) {
                    showOverflowMenu(ctx, anchor, shareAlert, state, gridLM, listAdapter);
                }
            });
            row1.addView(moreBtn, new LinearLayout.LayoutParams(dp(ctx, 36), dp(ctx, 32)));

            barRoot.addView(row1, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, row1Height
            ));

            // Row 2: Horizontal Folder Tabs (only when user has custom folders)
            int row2Height = 0;
            if (hasFolders) {
                row2Height = dp(ctx, 36);
                HorizontalScrollView hScroll = new HorizontalScrollView(ctx);
                hScroll.setHorizontalScrollBarEnabled(false);
                hScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);

                final LinearLayout tabsRow = new LinearLayout(ctx);
                tabsRow.setOrientation(LinearLayout.HORIZONTAL);
                tabsRow.setGravity(Gravity.CENTER_VERTICAL);
                tabsRow.setPadding(dp(ctx, 10), dp(ctx, 2), dp(ctx, 10), dp(ctx, 4));

                final ArrayList<TextView> tabViews = new ArrayList<>();
                // Tab 0: "All"
                TextView allTab = buildFolderTab(
                    ctx, VortexGramLocales.t(ctx, "share_folder_all"),
                    true, chipBgOn, accentColor, textMuted
                );
                tabViews.add(allTab);
                allTab.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        applyFolderFilter(ctx, shareAlert, state, listAdapter, -1, tabViews, chipBgOn, accentColor, textMuted);
                    }
                });
                LinearLayout.LayoutParams lpTab = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(ctx, 28)
                );
                lpTab.rightMargin = dp(ctx, 6);
                tabsRow.addView(allTab, lpTab);

                for (int i = 0; i < state.customFilters.size(); i++) {
                    final int filterIdx = i;
                    String title = getFilterName(state.customFilters.get(i));
                    if (TextUtils.isEmpty(title)) continue;
                    TextView tab = buildFolderTab(ctx, title, false, chipBgOn, accentColor, textMuted);
                    tabViews.add(tab);
                    tab.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            applyFolderFilter(ctx, shareAlert, state, listAdapter, filterIdx, tabViews, chipBgOn, accentColor, textMuted);
                        }
                    });
                    LinearLayout.LayoutParams lpF = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, dp(ctx, 28)
                    );
                    lpF.rightMargin = dp(ctx, 6);
                    tabsRow.addView(tab, lpF);
                }

                hScroll.addView(tabsRow, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT
                ));
                barRoot.addView(hScroll, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, row2Height
                ));
            }

            View bottomLine = new View(ctx);
            bottomLine.setBackgroundColor(dividerColor);
            barRoot.addView(bottomLine, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(ctx, 1))
            ));

            final int extraHeight = row1Height + row2Height + Math.max(2, dp(ctx, 2));

            // Attach cleanly at the bottom of headerFrame and shift gridView top padding down
            int origHeaderH = dp(ctx, 58);
            ViewGroup.LayoutParams headerLp = headerFrame.getLayoutParams();
            if (headerLp != null && headerLp.height > 0) {
                origHeaderH = headerLp.height;
                headerLp.height = origHeaderH + extraHeight;
                headerFrame.setLayoutParams(headerLp);
            }

            FrameLayout.LayoutParams barLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                extraHeight,
                Gravity.BOTTOM | Gravity.START
            );
            headerFrame.addView(barRoot, barLp);

            // Shift gridView content down so the first row of chats never sits under our bar
            gridView.setPadding(
                gridView.getPaddingLeft(),
                gridView.getPaddingTop() + extraHeight,
                gridView.getPaddingRight(),
                gridView.getPaddingBottom()
            );

            VortexGramLogManager.d(
                ctx,
                "ExtendedShareMenu: attached (folders=" + (hasFolders ? state.customFilters.size() : 0)
                    + ", listMode=" + state.listMode + ")"
            );
        } catch (Throwable t) {
            try {
                Context ctx = extractContext(shareAlert);
                if (ctx != null) {
                    VortexGramLogManager.w(ctx, "ExtendedShareMenu init error: " + t.getMessage());
                }
            } catch (Throwable ignored) {}
        }
    }

    /**
     * Hooked right before SendMessagesHelper.forwardMessages (p0) in ShareAlert's send lambda.
     */
    public static boolean overrideDropAuthor(Object shareAlert, boolean currentDropAuthor) {
        if (shareAlert == null) return currentDropAuthor;
        ShareState state = STATES.get(shareAlert);
        if (state == null) return currentDropAuthor;
        return !state.includeAuthor;
    }

    /**
     * Hooked right before SendMessagesHelper.forwardMessages (p0) in ShareAlert's send lambda.
     */
    public static boolean overrideHideCaption(Object shareAlert, boolean currentHideCaption) {
        if (shareAlert == null) return currentHideCaption;
        ShareState state = STATES.get(shareAlert);
        if (state == null) return currentHideCaption;
        return !state.includeCaption;
    }

    /**
     * Hooked right before SendMessagesHelper.sendMessage(SendMessageParams) in ShareAlert's send lambda
     * so "Remove link preview" strips webpage preview on shared links/comments.
     */
    public static void onBeforeSendParams(Object shareAlert, Object sendParams) {
        if (shareAlert == null || sendParams == null) return;
        ShareState state = STATES.get(shareAlert);
        if (state == null || !state.removeLinkPreview) return;
        try {
            for (Field f : sendParams.getClass().getDeclaredFields()) {
                String tName = f.getType().getName();
                if (tName.endsWith("TLRPC$WebPage")) {
                    f.setAccessible(true);
                    f.set(sendParams, null);
                }
            }
        } catch (Throwable ignored) {}
    }

    /**
     * Hooked right before SendMessagesHelper.forwardMessages (p0):
     * when "Group messages" is toggled OFF and multiple messages are selected,
     * sends them individually instead of grouped. Returns true if handled individually.
     */
    public static boolean shouldForwardIndividually(Object shareAlert) {
        if (shareAlert == null) return false;
        ShareState state = STATES.get(shareAlert);
        return state != null && !state.grouped;
    }

    private static void showOverflowMenu(
        final Context ctx,
        final View anchor,
        final Object shareAlert,
        final ShareState state,
        final Object gridLM,
        final Object listAdapter
    ) {
        PopupMenu popup = new PopupMenu(ctx, anchor);
        Menu menu = popup.getMenu();

        final int ID_SELECT_ALL = 1;
        final int ID_GROUP = 2;
        final int ID_NO_PREVIEW = 3;
        final int ID_VIEW_MODE = 4;

        menu.add(0, ID_SELECT_ALL, 0, VortexGramLocales.t(
            ctx, state.allSelected ? "share_deselect_all" : "share_select_all"
        ));

        MenuItem groupItem = menu.add(0, ID_GROUP, 1, VortexGramLocales.t(ctx, "share_group_messages"));
        groupItem.setCheckable(true);
        groupItem.setChecked(state.grouped);

        MenuItem previewItem = menu.add(0, ID_NO_PREVIEW, 2, VortexGramLocales.t(ctx, "share_remove_link_preview"));
        previewItem.setCheckable(true);
        previewItem.setChecked(state.removeLinkPreview);

        menu.add(0, ID_VIEW_MODE, 3, VortexGramLocales.t(
            ctx, state.listMode ? "share_view_grid" : "share_view_list"
        ));

        popup.setOnMenuItemClickListener(new PopupMenu.OnMenuItemClickListener() {
            @Override
            public boolean onMenuItemClick(MenuItem item) {
                int id = item.getItemId();
                if (id == ID_SELECT_ALL) {
                    toggleSelectAll(ctx, shareAlert, state, listAdapter);
                    return true;
                } else if (id == ID_GROUP) {
                    state.grouped = !state.grouped;
                    VortexGramLogManager.d(ctx, "ExtendedShareMenu: grouped=" + state.grouped);
                    return true;
                } else if (id == ID_NO_PREVIEW) {
                    state.removeLinkPreview = !state.removeLinkPreview;
                    VortexGramLogManager.d(ctx, "ExtendedShareMenu: removeLinkPreview=" + state.removeLinkPreview);
                    return true;
                } else if (id == ID_VIEW_MODE) {
                    state.listMode = !state.listMode;
                    VortexGramPrefs.setShareAsList(ctx, state.listMode);
                    if (gridLM != null && mSetSpanCount != null) {
                        try {
                            mSetSpanCount.invoke(gridLM, state.listMode ? 1 : 4);
                            if (mNotifyDataSetChanged != null) {
                                mNotifyDataSetChanged.invoke(listAdapter);
                            }
                        } catch (Throwable ignored) {}
                    }
                    VortexGramLogManager.d(ctx, "ExtendedShareMenu: listMode=" + state.listMode);
                    return true;
                }
                return false;
            }
        });
        popup.show();
    }

    @SuppressWarnings("unchecked")
    private static void toggleSelectAll(Context ctx, Object shareAlert, ShareState state, Object listAdapter) {
        try {
            Object selectedMap = fSelectedDialogs.get(shareAlert);
            ArrayList<Object> dialogs = (ArrayList<Object>) fAdapterDialogs.get(listAdapter);
            if (selectedMap == null || dialogs == null) return;
            ensureSparseArrayMethods(selectedMap);
            if (mSparseClear == null || mSparsePut == null) return;

            if (state.allSelected) {
                mSparseClear.invoke(selectedMap);
                state.allSelected = false;
            } else {
                for (Object dlg : dialogs) {
                    if (dlg == null) continue;
                    long did = getDialogId(dlg);
                    if (did == 0L || did == Long.MAX_VALUE) continue;
                    mSparsePut.invoke(selectedMap, did, dlg);
                }
                state.allSelected = true;
            }
            if (mUpdateSelected != null) {
                mUpdateSelected.invoke(shareAlert, 0);
            }
            if (mNotifyDataSetChanged != null) {
                mNotifyDataSetChanged.invoke(listAdapter);
            }
            VortexGramLogManager.d(ctx, "ExtendedShareMenu: selectAll=" + state.allSelected);
        } catch (Throwable t) {
            VortexGramLogManager.w(ctx, "ExtendedShareMenu selectAll error: " + t.getMessage());
        }
    }

    @SuppressWarnings("unchecked")
    private static void applyFolderFilter(
        Context ctx,
        Object shareAlert,
        ShareState state,
        Object listAdapter,
        int filterIndex,
        ArrayList<TextView> tabViews,
        int activeBg,
        int accentColor,
        int mutedColor
    ) {
        try {
            ArrayList<Object> adapterList = (ArrayList<Object>) fAdapterDialogs.get(listAdapter);
            if (adapterList == null) return;
            if (state.fullDialogs == null || (state.activeFolderIndex == -1 && adapterList.size() > state.fullDialogs.size())) {
                state.fullDialogs = new ArrayList<>(adapterList);
            }
            state.activeFolderIndex = filterIndex;

            // Update tab visuals
            int selectedTabPos = filterIndex + 1;
            for (int i = 0; i < tabViews.size(); i++) {
                styleFolderTab(tabViews.get(i), i == selectedTabPos, activeBg, accentColor, mutedColor);
            }

            if (filterIndex < 0 || state.customFilters == null || filterIndex >= state.customFilters.size()) {
                adapterList.clear();
                adapterList.addAll(state.fullDialogs);
            } else {
                Object filter = state.customFilters.get(filterIndex);
                Object accInst = getAccountInstance(state.currentAccount);
                ArrayList<Object> filtered = new ArrayList<>();
                for (Object dlg : state.fullDialogs) {
                    if (dlg == null) continue;
                    long did = getDialogId(dlg);
                    if (did == Long.MAX_VALUE) {
                        filtered.add(dlg);
                        continue;
                    }
                    if (filterIncludesDialog(filter, accInst, did)) {
                        filtered.add(dlg);
                    }
                }
                adapterList.clear();
                adapterList.addAll(filtered);
            }

            if (mNotifyDataSetChanged != null) {
                mNotifyDataSetChanged.invoke(listAdapter);
            }
            VortexGramLogManager.d(ctx, "ExtendedShareMenu: folderIndex=" + filterIndex + ", visible=" + adapterList.size());
        } catch (Throwable t) {
            VortexGramLogManager.w(ctx, "ExtendedShareMenu folder filter error: " + t.getMessage());
        }
    }

    private static TextView buildToggleChip(
        Context ctx,
        String label,
        boolean active,
        int bgOn,
        int bgOff,
        int accentColor,
        int mutedColor
    ) {
        TextView tv = new TextView(ctx);
        tv.setText(label);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setGravity(Gravity.CENTER);
        tv.setSingleLine(true);
        tv.setPadding(dp(ctx, 11), 0, dp(ctx, 11), 0);
        styleToggleChip(tv, active, bgOn, bgOff, accentColor, mutedColor);
        return tv;
    }

    private static void styleToggleChip(
        TextView tv,
        boolean active,
        int bgOn,
        int bgOff,
        int accentColor,
        int mutedColor
    ) {
        GradientDrawable gd = new GradientDrawable();
        gd.setCornerRadius(dp(tv.getContext(), 14));
        gd.setColor(active ? bgOn : bgOff);
        tv.setBackground(gd);
        tv.setTextColor(active ? accentColor : mutedColor);
        if (active) {
            tv.setPaintFlags(tv.getPaintFlags() & ~Paint.STRIKE_THRU_TEXT_FLAG);
        } else {
            tv.setPaintFlags(tv.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG);
        }
    }

    private static TextView buildFolderTab(
        Context ctx,
        String title,
        boolean active,
        int activeBg,
        int accentColor,
        int mutedColor
    ) {
        TextView tv = new TextView(ctx);
        tv.setText(title);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        tv.setGravity(Gravity.CENTER);
        tv.setSingleLine(true);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        tv.setMaxWidth(dp(ctx, 120));
        tv.setPadding(dp(ctx, 10), 0, dp(ctx, 10), 0);
        styleFolderTab(tv, active, activeBg, accentColor, mutedColor);
        return tv;
    }

    private static void styleFolderTab(
        TextView tv,
        boolean active,
        int activeBg,
        int accentColor,
        int mutedColor
    ) {
        if (active) {
            GradientDrawable gd = new GradientDrawable();
            gd.setCornerRadius(dp(tv.getContext(), 12));
            gd.setColor(activeBg);
            tv.setBackground(gd);
            tv.setTextColor(accentColor);
            tv.setTypeface(Typeface.DEFAULT_BOLD);
        } else {
            tv.setBackgroundColor(Color.TRANSPARENT);
            tv.setTextColor(mutedColor);
            tv.setTypeface(Typeface.DEFAULT);
        }
    }

    private static boolean ensureReflection(Object shareAlert) {
        if (fFrameLayout != null && fGridView != null && fListAdapter != null && fAdapterDialogs != null) {
            return true;
        }
        try {
            Class<?> cls = shareAlert.getClass();
            if (anchorsInitialized) {
                if (anchorFrameLayoutField != null && !anchorFrameLayoutField.isEmpty()) {
                    fFrameLayout = findField(cls, anchorFrameLayoutField);
                }
                if (anchorGridViewField != null && !anchorGridViewField.isEmpty()) {
                    fGridView = findField(cls, anchorGridViewField);
                }
                if (anchorGridLayoutManagerField != null && !anchorGridLayoutManagerField.isEmpty()) {
                    fGridLayoutManager = findField(cls, anchorGridLayoutManagerField);
                }
                if (anchorListAdapterField != null && !anchorListAdapterField.isEmpty()) {
                    fListAdapter = findField(cls, anchorListAdapterField);
                }
                if (anchorSelectedDialogsField != null && !anchorSelectedDialogsField.isEmpty()) {
                    fSelectedDialogs = findField(cls, anchorSelectedDialogsField);
                }
                if (anchorUpdateSelectedMethod != null && !anchorUpdateSelectedMethod.isEmpty()) {
                    mUpdateSelected = findMethod(cls, anchorUpdateSelectedMethod, int.class);
                }
                if (anchorCurrentAccountField != null && !anchorCurrentAccountField.isEmpty()) {
                    fCurrentAccount = findField(cls, anchorCurrentAccountField);
                }
            }
            if (fListAdapter != null) {
                Object adapterObj = fListAdapter.get(shareAlert);
                if (adapterObj != null) {
                    if (anchorAdapterDialogsField != null && !anchorAdapterDialogsField.isEmpty()) {
                        fAdapterDialogs = findField(adapterObj.getClass(), anchorAdapterDialogsField);
                    }
                    if (fAdapterDialogs == null) {
                        for (Field f : adapterObj.getClass().getDeclaredFields()) {
                            if (ArrayList.class.isAssignableFrom(f.getType())) {
                                f.setAccessible(true);
                                fAdapterDialogs = f;
                                break;
                            }
                        }
                    }
                    if (anchorNotifyMethod != null && !anchorNotifyMethod.isEmpty()) {
                        mNotifyDataSetChanged = findMethod(adapterObj.getClass(), anchorNotifyMethod);
                    }
                    if (mNotifyDataSetChanged == null) {
                        mNotifyDataSetChanged = findNotifyDataSetChanged(adapterObj.getClass());
                    }
                }
            }
            if (fGridLayoutManager != null) {
                Object lmObj = fGridLayoutManager.get(shareAlert);
                if (lmObj != null) {
                    if (anchorSetSpanCountMethod != null && !anchorSetSpanCountMethod.isEmpty()) {
                        mSetSpanCount = findMethod(lmObj.getClass(), anchorSetSpanCountMethod, int.class);
                    }
                    if (mSetSpanCount == null) {
                        mSetSpanCount = findSetSpanCount(lmObj.getClass());
                    }
                }
            }
            return fFrameLayout != null && fGridView != null && fListAdapter != null && fAdapterDialogs != null;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static ArrayList<Object> loadCustomFilters(Context ctx, int account) {
        ArrayList<Object> result = new ArrayList<>();
        try {
            Object mc = getMessagesController(account);
            if (mc == null) return result;
            if (mGetDialogFilters == null) {
                for (Method m : mc.getClass().getDeclaredMethods()) {
                    if (m.getParameterTypes().length == 0
                        && ArrayList.class.isAssignableFrom(m.getReturnType())) {
                        m.setAccessible(true);
                        mGetDialogFilters = m;
                        break;
                    }
                }
            }
            if (mGetDialogFilters == null) return result;
            Object raw = mGetDialogFilters.invoke(mc);
            if (!(raw instanceof ArrayList<?>)) return result;
            for (Object f : (ArrayList<?>) raw) {
                if (f == null) continue;
                String name = getFilterName(f);
                if (!TextUtils.isEmpty(name)) {
                    result.add(f);
                }
            }
        } catch (Throwable t) {
            VortexGramLogManager.w(ctx, "ExtendedShareMenu loadFilters error: " + t.getMessage());
        }
        return result;
    }

    private static String getFilterName(Object filter) {
        if (filter == null) return null;
        try {
            if (fFilterName == null) {
                for (Field f : filter.getClass().getDeclaredFields()) {
                    if (f.getType() == String.class) {
                        f.setAccessible(true);
                        fFilterName = f;
                        break;
                    }
                }
            }
            if (fFilterName != null) {
                Object val = fFilterName.get(filter);
                return val instanceof String ? ((String) val).trim() : null;
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private static boolean filterIncludesDialog(Object filter, Object accInst, long dialogId) {
        if (filter == null || accInst == null) return false;
        try {
            if (mFilterIncludesDialog == null) {
                for (Method m : filter.getClass().getDeclaredMethods()) {
                    Class<?>[] pts = m.getParameterTypes();
                    if (pts.length == 2
                        && pts[0].isInstance(accInst)
                        && pts[1] == long.class
                        && m.getReturnType() == boolean.class) {
                        m.setAccessible(true);
                        mFilterIncludesDialog = m;
                        break;
                    }
                }
            }
            if (mFilterIncludesDialog != null) {
                Object r = mFilterIncludesDialog.invoke(filter, accInst, dialogId);
                return r instanceof Boolean && (Boolean) r;
            }
        } catch (Throwable ignored) {}
        return false;
    }

    private static Object getMessagesController(int account) {
        try {
            Object helper = VortexGramHooks.getSendMessagesHelperInstance(account);
            if (helper == null) return null;
            if (mGetMessagesController == null) {
                mGetMessagesController = findMethod(helper.getClass(), "getMessagesController");
            }
            if (mGetMessagesController != null) {
                return mGetMessagesController.invoke(helper);
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private static Object getAccountInstance(int account) {
        try {
            Object helper = VortexGramHooks.getSendMessagesHelperInstance(account);
            if (helper == null) return null;
            if (mGetAccountInstance == null) {
                mGetAccountInstance = findMethod(helper.getClass(), "getAccountInstance");
            }
            if (mGetAccountInstance != null) {
                return mGetAccountInstance.invoke(helper);
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private static void ensureSparseArrayMethods(Object sparse) {
        if (mSparsePut != null && mSparseClear != null) return;
        for (Method m : sparse.getClass().getMethods()) {
            Class<?>[] pts = m.getParameterTypes();
            if (pts.length == 2 && pts[0] == long.class && pts[1] == Object.class && m.getReturnType() == void.class) {
                mSparsePut = m;
            } else if (pts.length == 0 && m.getReturnType() == void.class) {
                // clear() is a 0-arg void method (we also check name if available)
                String n = m.getName();
                if ("clear".equals(n) || "b".equals(n)) {
                    mSparseClear = m;
                }
            } else if (pts.length == 0 && m.getReturnType() == int.class) {
                String n = m.getName();
                if ("size".equals(n) || "m".equals(n)) {
                    mSparseSize = m;
                }
            }
        }
    }

    private static long getDialogId(Object dialog) {
        try {
            if (fDialogId == null) {
                fDialogId = findField(dialog.getClass(), "id");
            }
            if (fDialogId != null) {
                return fDialogId.getLong(dialog);
            }
        } catch (Throwable ignored) {}
        return 0L;
    }

    private static int resolveAccount(Object shareAlert) {
        try {
            if (fCurrentAccount != null) {
                return fCurrentAccount.getInt(shareAlert);
            }
        } catch (Throwable ignored) {}
        return 0;
    }

    private static Context extractContext(Object dialogObj) {
        try {
            Method m = dialogObj.getClass().getMethod("getContext");
            Object c = m.invoke(dialogObj);
            if (c instanceof Context) return (Context) c;
        } catch (Throwable ignored) {}
        return null;
    }

    private static boolean isDarkTheme(Context ctx) {
        try {
            int uiMode = ctx.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
            return uiMode == Configuration.UI_MODE_NIGHT_YES;
        } catch (Throwable ignored) {
            return true;
        }
    }

    private static Method findNotifyDataSetChanged(Class<?> adapterCls) {
        try {
            return adapterCls.getMethod("notifyDataSetChanged");
        } catch (Throwable ignored) {}
        Class<?> c = adapterCls;
        while (c != null && c != Object.class) {
            for (Method m : c.getDeclaredMethods()) {
                if ("notifyDataSetChanged".equals(m.getName()) && m.getParameterTypes().length == 0) {
                    m.setAccessible(true);
                    return m;
                }
            }
            c = c.getSuperclass();
        }
        return null;
    }

    private static Method findSetSpanCount(Class<?> lmCls) {
        Class<?> c = lmCls;
        while (c != null && c != Object.class) {
            for (Method m : c.getDeclaredMethods()) {
                if ("setSpanCount".equals(m.getName())
                    && m.getParameterTypes().length == 1
                    && m.getParameterTypes()[0] == int.class) {
                    m.setAccessible(true);
                    return m;
                }
            }
            c = c.getSuperclass();
        }
        // R8 fallback: find void(int) method on GridLayoutManager subclass
        for (Method m : lmCls.getDeclaredMethods()) {
            if (m.getParameterTypes().length == 1
                && m.getParameterTypes()[0] == int.class
                && m.getReturnType() == void.class) {
                m.setAccessible(true);
                return m;
            }
        }
        return null;
    }

    private static Field findField(Class<?> cls, String name) {
        Class<?> c = cls;
        while (c != null && c != Object.class) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                return f;
            } catch (NoSuchFieldException ignored) {}
            c = c.getSuperclass();
        }
        return null;
    }

    private static Method findMethod(Class<?> cls, String name, Class<?>... params) {
        Class<?> c = cls;
        while (c != null && c != Object.class) {
            try {
                Method m = c.getDeclaredMethod(name, params);
                m.setAccessible(true);
                return m;
            } catch (NoSuchMethodException ignored) {}
            c = c.getSuperclass();
        }
        return null;
    }

    private static int dp(Context ctx, float dp) {
        return Math.round(dp * ctx.getResources().getDisplayMetrics().density);
    }
}
