package dev.vortexnode.vortexgram.extension;

import android.app.Dialog;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.text.Editable;
import android.text.InputType;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.style.URLSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.Space;
import android.widget.TextView;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Extended Share Menu (ShareAlert enhancement):
 * - Preserves Telegram's native Search bar at the top of the sheet
 * - Compact bar below Search with Author (drop_author) and Caption (drop_media_captions) toggles
 * - Theme-matched custom overflow PopupWindow (Select all, Group messages, Remove link preview, 3/4-col grid)
 * - Horizontal folder tabs (auto-filters out default ALL_CHATS and empty read-only folders)
 * - Seamlessly matches AMOLED Black, Dark, and Light themes
 *
 * All Telegram class/field/method anchors are resolved structurally at patch/runtime
 * with zero hardcoded R8 names.
 */
public final class VortexGramShareMenu {

    private VortexGramShareMenu() {}

    private static volatile int sActiveExtraHeaderHeight = 0;
    private static volatile boolean sActiveLargeGrid = false;
    private static volatile int sActiveVisibleCount = 0;
    private static volatile float sActiveDensity = 3.0f;
    private static volatile boolean sLoggedContentSizeAdjust = false;

    private static final class ShareState {
        boolean includeAuthor = true;
        boolean includeCaption = true;
        boolean grouped = true;
        boolean removeLinkPreview = false;
        boolean largeGrid = false;
        boolean allSelected = false;
        int activeFolderIndex = -1; // -1 = All chats
        ArrayList<Object> fullDialogs = null;
        ArrayList<Object> customFilters = null;
        int currentAccount = 0;
        String editedText = null;
        ArrayList<HiddenLink> editedHiddenLinks = null;
        boolean forceHideCaptionOnce = false;
    }

    private static final class HiddenLink {
        final int offset;
        final int length;
        final String url;

        HiddenLink(int offset, int length, String url) {
            this.offset = offset;
            this.length = length;
            this.url = url;
        }
    }

    private static final class OriginalShareContent {
        final String text;
        final ArrayList<HiddenLink> hiddenLinks;

        OriginalShareContent(String text, ArrayList<HiddenLink> hiddenLinks) {
            this.text = text != null ? text : "";
            this.hiddenLinks = hiddenLinks != null ? hiddenLinks : new ArrayList<HiddenLink>();
        }
    }

    private static final class EditedLinkSpan extends URLSpan {
        final int accentColor;
        final boolean isHiddenTextUrl;

        EditedLinkSpan(String url, int accentColor, boolean isHiddenTextUrl) {
            super(url != null ? url : "");
            this.accentColor = accentColor;
            this.isHiddenTextUrl = isHiddenTextUrl;
        }

        @Override
        public void updateDrawState(TextPaint ds) {
            ds.setColor(accentColor);
            ds.setUnderlineText(true);
        }
    }

    private static final Pattern PLAIN_LINK_PATTERN = Pattern.compile(
        "(?i)(?:https?://\\S+|(?:www\\.|t\\.me/|telegram\\.me/)\\S+|@[A-Za-z0-9_]{3,})"
    );

    private static final class Palette {
        final int bg;
        final int chipBgOn;
        final int chipBgOff;
        final int accent;
        final int textPrimary;
        final int textMuted;
        final int divider;
        final int popupBg;
        final int popupBorder;
        final int secondaryBtnBg;
        final int secondaryBtnBorder;

        private static int blendRgb(int base, int overlay, float ratio) {
            float inv = 1f - ratio;
            int r = Math.round(Color.red(base) * inv + Color.red(overlay) * ratio);
            int g = Math.round(Color.green(base) * inv + Color.green(overlay) * ratio);
            int b = Math.round(Color.blue(base) * inv + Color.blue(overlay) * ratio);
            return Color.rgb(
                Math.max(0, Math.min(255, r)),
                Math.max(0, Math.min(255, g)),
                Math.max(0, Math.min(255, b))
            );
        }

        private static int resolveSheetThemedColor(Context ctx, Object shareAlert, String keyName, int fallback) {
            if (shareAlert != null && ctx != null && keyName != null) {
                try {
                    int keyId = VortexGramHooks.getTelegramThemeColorKeyId(ctx, keyName);
                    if (keyId >= 0) {
                        Method m = findMethodHierarchy(shareAlert.getClass(), "getThemedColor", int.class);
                        if (m != null) {
                            m.setAccessible(true);
                            Object res = m.invoke(shareAlert, keyId);
                            if (res instanceof Integer) {
                                int col = (Integer) res;
                                // Note: pure black AMOLED is 0xFF000000 (non-zero because alpha = 0xFF)
                                if ((col & 0xFF000000) != 0) {
                                    return 0xFF000000 | (col & 0x00FFFFFF);
                                }
                            }
                        }
                    }
                } catch (Throwable ignored) {}
            }
            return VortexGramHooks.getTelegramThemeColor(ctx, keyName, fallback);
        }

        private static Method findMethodHierarchy(Class<?> cls, String name, Class<?>... params) {
            Class<?> c = cls;
            while (c != null && c != Object.class) {
                try {
                    return c.getDeclaredMethod(name, params);
                } catch (NoSuchMethodException ignored) {
                    c = c.getSuperclass();
                }
            }
            return null;
        }

        Palette(Context ctx, Object shareAlert) {
            boolean dark = isDarkTheme(ctx);
            boolean amoled = dark && VortexGramPrefs.isAmoledBlack(ctx);
            int fallbackAccent = dark ? 0xFF64B5F6 : 0xFF2481CC;
            int liveAccent = resolveSheetThemedColor(ctx, shareAlert, "windowBackgroundWhiteBlueButton", fallbackAccent);
            accent = 0xFF000000 | (liveAccent & 0x00FFFFFF);
            if (amoled) {
                int sheetBg = resolveSheetThemedColor(ctx, shareAlert, "dialogBackground", 0xFF000000);
                bg = 0xFF000000 | (sheetBg & 0x00FFFFFF);
                boolean isPureBlack = (bg & 0x00FFFFFF) == 0x000000;
                chipBgOn = blendRgb(bg, accent, isPureBlack ? 0.24f : 0.26f);
                chipBgOff = isPureBlack ? 0xFF141416 : blendRgb(bg, 0xFFFFFFFF, 0.08f);
                textPrimary = 0xFFFFFFFF;
                textMuted = 0xFF8E8E93;
                divider = isPureBlack ? 0x18FFFFFF : 0x1FFFFFFF;
                popupBg = isPureBlack ? 0xFF121214 : blendRgb(bg, 0xFFFFFFFF, 0.04f);
                popupBorder = 0x26FFFFFF;
                secondaryBtnBg = isPureBlack ? 0xFF1E1E22 : blendRgb(bg, 0xFFFFFFFF, 0.10f);
                secondaryBtnBorder = 0x38FFFFFF;
            } else if (dark) {
                bg = resolveSheetThemedColor(ctx, shareAlert, "dialogBackground", 0xFF1F2936);
                chipBgOn = blendRgb(bg, accent, 0.26f);
                chipBgOff = blendRgb(bg, 0xFFFFFFFF, 0.08f);
                textPrimary = 0xFFECEFF1;
                textMuted = 0xFF8A99A8;
                divider = 0x22FFFFFF;
                popupBg = blendRgb(bg, 0xFFFFFFFF, 0.04f);
                popupBorder = 0x24FFFFFF;
                secondaryBtnBg = blendRgb(bg, 0xFFFFFFFF, 0.12f);
                secondaryBtnBorder = 0x30FFFFFF;
            } else {
                bg = resolveSheetThemedColor(ctx, shareAlert, "dialogBackground", 0xFFFFFFFF);
                chipBgOn = blendRgb(bg, accent, 0.14f);
                chipBgOff = blendRgb(bg, 0xFF000000, 0.05f);
                textPrimary = 0xFF212121;
                textMuted = 0xFF757575;
                divider = 0x16000000;
                popupBg = bg;
                popupBorder = 0x1A000000;
                secondaryBtnBg = blendRgb(bg, 0xFF000000, 0.07f);
                secondaryBtnBorder = 0x20000000;
            }
        }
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
    private static Field fFilterId;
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

    public static boolean trySendEditedActive(Object sendHelper, ArrayList<?> messages, long peer) {
        Object sa = ACTIVE_SHARE_ALERT.get();
        if (sa == null) return false;
        ShareState state = STATES.get(sa);
        if (state == null || state.editedText == null) return false;
        ArrayList<Object> tlEntities = buildTlTextUrlEntities(state.editedHiddenLinks, state.editedText.length());
        boolean handled = VortexGramHooks.sendEditedMessages(
            sendHelper, messages, peer, state.editedText, tlEntities, state.includeCaption, state.grouped
        );
        if (!handled) {
            // Uncached media fallback: forward media without original caption
            state.forceHideCaptionOnce = true;
        }
        return handled;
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
    @SuppressWarnings("unchecked")
    public static void onShareAlertCreated(final Object shareAlert) {
        if (shareAlert == null) return;
        try {
            Context ctx = extractContext(shareAlert);
            if (ctx == null) return;
            if (!VortexGramPrefs.isExtendedShareMenuEnabled(ctx)) {
                sActiveExtraHeaderHeight = 0;
                sActiveLargeGrid = false;
                sActiveVisibleCount = 0;
                return;
            }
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
            state.largeGrid = VortexGramPrefs.isShareAsList(ctx);
            state.currentAccount = resolveAccount(shareAlert);
            STATES.put(shareAlert, state);

            ArrayList<Object> initialDialogs = null;
            try {
                Object rawList = fAdapterDialogs.get(listAdapter);
                if (rawList instanceof ArrayList<?>) {
                    initialDialogs = (ArrayList<Object>) rawList;
                }
            } catch (Throwable ignored) {}

            // Load user's custom folders, skipping default ALL_CHATS and empty read-only folders
            state.customFilters = loadNonEmptyCustomFilters(ctx, state.currentAccount, initialDialogs);
            final boolean hasFolders = state.customFilters != null && !state.customFilters.isEmpty();

            // Apply saved 3-col / 4-col grid mode immediately
            if (state.largeGrid && gridLM != null && mSetSpanCount != null) {
                try {
                    mSetSpanCount.invoke(gridLM, 3);
                } catch (Throwable ignored) {}
            }

            final Palette pal = new Palette(ctx, shareAlert);

            final LinearLayout barRoot = new TouchPassLinearLayout(ctx, gridView);
            barRoot.setOrientation(LinearLayout.VERTICAL);
            barRoot.setBackgroundColor(pal.bg);

            // Row 1: Compact action bar ([Author] [Caption] ... [⋮])
            final int row1Height = dp(ctx, 38);
            LinearLayout row1 = new LinearLayout(ctx);
            row1.setOrientation(LinearLayout.HORIZONTAL);
            row1.setGravity(Gravity.CENTER_VERTICAL);
            row1.setPadding(dp(ctx, 12), dp(ctx, 2), dp(ctx, 6), dp(ctx, 2));

            final TextView authorChip = buildToggleChip(
                ctx,
                VortexGramLocales.t(ctx, "share_toggle_author"),
                true, pal
            );
            authorChip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    state.includeAuthor = !state.includeAuthor;
                    styleToggleChip(authorChip, state.includeAuthor, pal);
                    VortexGramLogManager.d(ctx, "ExtendedShareMenu: includeAuthor=" + state.includeAuthor);
                }
            });
            LinearLayout.LayoutParams lpAuthor = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(ctx, 28)
            );
            lpAuthor.rightMargin = dp(ctx, 8);
            row1.addView(authorChip, lpAuthor);

            final TextView captionChip = buildToggleChip(
                ctx,
                VortexGramLocales.t(ctx, "share_toggle_caption"),
                true, pal
            );
            captionChip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    state.includeCaption = !state.includeCaption;
                    styleToggleChip(captionChip, state.includeCaption, pal);
                    VortexGramLogManager.d(ctx, "ExtendedShareMenu: includeCaption=" + state.includeCaption);
                }
            });
            LinearLayout.LayoutParams lpCaption = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(ctx, 28)
            );
            lpCaption.rightMargin = dp(ctx, 8);
            row1.addView(captionChip, lpCaption);

            final TextView editChip = buildToggleChip(
                ctx,
                VortexGramLocales.t(ctx, "share_toggle_edit"),
                false, pal
            );
            editChip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    showEditDialog(ctx, shareAlert, state, authorChip, captionChip, editChip, pal);
                }
            });
            LinearLayout.LayoutParams lpEdit = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(ctx, 28)
            );
            row1.addView(editChip, lpEdit);

            Space spacer = new Space(ctx);
            row1.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));

            // Overflow button (⋮)
            final TextView moreBtn = new TextView(ctx);
            moreBtn.setText("\u22EE");
            moreBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
            moreBtn.setTypeface(Typeface.DEFAULT_BOLD);
            moreBtn.setTextColor(pal.textPrimary);
            moreBtn.setGravity(Gravity.CENTER);
            moreBtn.setContentDescription(VortexGramLocales.t(ctx, "share_more_options"));
            moreBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View anchor) {
                    showOverflowMenu(ctx, anchor, shareAlert, state, gridLM, listAdapter, pal);
                }
            });
            row1.addView(moreBtn, new LinearLayout.LayoutParams(dp(ctx, 36), dp(ctx, 32)));

            barRoot.addView(row1, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, row1Height
            ));

            // Row 2: Horizontal Folder Tabs (only when user has non-empty writable folders)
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
                    ctx, VortexGramLocales.t(ctx, "share_folder_all"), true, pal
                );
                tabViews.add(allTab);
                allTab.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        applyFolderFilter(ctx, state, listAdapter, gridView, -1, tabViews, pal);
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
                    TextView tab = buildFolderTab(ctx, title, false, pal);
                    tabViews.add(tab);
                    tab.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            applyFolderFilter(ctx, state, listAdapter, gridView, filterIdx, tabViews, pal);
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
            bottomLine.setBackgroundColor(pal.divider);
            barRoot.addView(bottomLine, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(ctx, 1))
            ));

            final int extraHeight = row1Height + row2Height + Math.max(1, dp(ctx, 1));

            // 1. Preserve Telegram's native Search bar (p2) at the top of headerFrame.
            // ShareAlert adds FragmentSearchField with Gravity.BOTTOM inside the 58dp headerFrame;
            // re-anchor any bottom-aligned existing child to Gravity.TOP at its exact original Y
            // before expanding headerFrame so our bar sits cleanly BELOW the Search bar.
            int origHeaderH = dp(ctx, 58);
            ViewGroup.LayoutParams headerLp = headerFrame.getLayoutParams();
            if (headerLp != null && headerLp.height > 0) {
                origHeaderH = headerLp.height;
            }
            for (int i = 0; i < headerFrame.getChildCount(); i++) {
                View child = headerFrame.getChildAt(i);
                ViewGroup.LayoutParams clpRaw = child.getLayoutParams();
                if (clpRaw instanceof FrameLayout.LayoutParams) {
                    FrameLayout.LayoutParams clp = (FrameLayout.LayoutParams) clpRaw;
                    if ((clp.gravity & Gravity.VERTICAL_GRAVITY_MASK) == Gravity.BOTTOM) {
                        int childH = clp.height > 0 ? clp.height : dp(ctx, 40);
                        int preservedTop = Math.max(dp(ctx, 4), origHeaderH - childH - clp.bottomMargin);
                        clp.gravity = (clp.gravity & ~Gravity.VERTICAL_GRAVITY_MASK) | Gravity.TOP;
                        clp.topMargin = preservedTop;
                        clp.bottomMargin = 0;
                        child.setLayoutParams(clp);
                    }
                }
            }

            if (headerLp != null) {
                headerLp.height = origHeaderH + extraHeight;
                headerFrame.setLayoutParams(headerLp);
            }

            FrameLayout.LayoutParams barLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                extraHeight,
                Gravity.BOTTOM | Gravity.START
            );
            headerFrame.addView(barRoot, barLp);

            // 2. Record exact extra header height so ShareDialogsAdapter / ShareSearchAdapter
            // create their native position-0 spacer View at (56dp + extraHeight + 4dp).
            sActiveDensity = ctx.getResources().getDisplayMetrics().density;
            sActiveLargeGrid = state.largeGrid;
            sActiveVisibleCount = 0;
            try {
                if (listAdapter != null && fAdapterDialogs != null) {
                    Object rawList = fAdapterDialogs.get(listAdapter);
                    if (rawList instanceof ArrayList) {
                        sActiveVisibleCount = ((ArrayList<?>) rawList).size();
                    }
                }
            } catch (Throwable ignored) {}
            sActiveExtraHeaderHeight = extraHeight + dp(ctx, 4);
            sLoggedContentSizeAdjust = false;

            VortexGramLogManager.d(
                ctx,
                "ExtendedShareMenu: attached (folders=" + (hasFolders ? state.customFilters.size() : 0)
                    + ", largeGrid=" + state.largeGrid + ", visible=" + sActiveVisibleCount + ")"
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
     * Called directly from ShareDialogsAdapter.onCreateViewHolder and ShareSearchAdapter.onCreateViewHolder
     * when creating the position-0 top spacer View, so Row 0 starts cleanly below our expanded headerFrame.
     */
    public static int adjustTopSpacerHeight(int baseHeightPx) {
        int extra = sActiveExtraHeaderHeight;
        return extra > 0 ? baseHeightPx + extra : baseHeightPx;
    }

    /**
     * Called from ShareAlert ContainerView.onMeasure after contentSize is calculated,
     * so small folders (few rows) reserve our expanded header height and never clip
     * bottom rows behind the Copy Link bar.
     */
    public static int adjustContentSize(int contentSizePx) {
        int extra = sActiveExtraHeaderHeight;
        if (extra <= 0) return contentSizePx;
        float density = sActiveDensity > 0f ? sActiveDensity : 3.0f;
        int totalExtra = extra + Math.round(16f * density);
        if (sActiveLargeGrid && sActiveVisibleCount > 0) {
            int rows4 = Math.max(2, (sActiveVisibleCount + 3) / 4);
            int rows3 = Math.max(2, (sActiveVisibleCount + 2) / 3);
            if (rows3 > rows4) {
                totalExtra += (rows3 - rows4) * Math.round(103f * density);
            }
        }
        if (!sLoggedContentSizeAdjust) {
            sLoggedContentSizeAdjust = true;
            try {
                android.util.Log.d("VortexGram", "ExtendedShareMenu: onMeasure contentSize +" + totalExtra + "px (largeGrid=" + sActiveLargeGrid + ", visible=" + sActiveVisibleCount + ")");
            } catch (Throwable ignored) {}
        }
        return contentSizePx + totalExtra;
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
        if (state.forceHideCaptionOnce) {
            state.forceHideCaptionOnce = false;
            return true;
        }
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
                if (VortexGramHooks.isTlWebPageClass(f.getType())) {
                    f.setAccessible(true);
                    f.set(sendParams, null);
                }
            }
        } catch (Throwable ignored) {}
    }

    /**
     * Hooked right before SendMessagesHelper.forwardMessages (p0):
     * when "Group messages" is toggled OFF and multiple messages are selected,
     * sends them individually instead of grouped.
     */
    public static boolean shouldForwardIndividually(Object shareAlert) {
        if (shareAlert == null) return false;
        ShareState state = STATES.get(shareAlert);
        return state != null && !state.grouped;
    }

    private static OriginalShareContent extractOriginalShareContent(Object shareAlert) {
        ArrayList<HiddenLink> links = new ArrayList<>();
        if (shareAlert == null) return new OriginalShareContent("", links);
        try {
            Class<?> c = shareAlert.getClass();
            while (c != null && c != Object.class) {
                for (Field f : c.getDeclaredFields()) {
                    if (f.getType() != ArrayList.class) continue;
                    f.setAccessible(true);
                    Object val = f.get(shareAlert);
                    if (!(val instanceof ArrayList<?>)) continue;
                    ArrayList<?> list = (ArrayList<?>) val;
                    if (list.isEmpty()) continue;
                    Object first = list.get(0);
                    if (first == null) continue;
                    boolean isMsgList = false;
                    for (Field mf : first.getClass().getDeclaredFields()) {
                        if (mf.getType().getName().endsWith("TLRPC$Message")) {
                            isMsgList = true;
                            break;
                        }
                    }
                    if (!isMsgList) continue;
                    for (Object item : list) {
                        if (item == null) continue;
                        for (Field mf : item.getClass().getDeclaredFields()) {
                            if (mf.getType().getName().endsWith("TLRPC$Message")) {
                                mf.setAccessible(true);
                                Object owner = mf.get(item);
                                if (owner != null) {
                                    Object msgText = owner.getClass().getField("message").get(owner);
                                    if (msgText instanceof String && !((String) msgText).isEmpty()) {
                                        String text = (String) msgText;
                                        try {
                                            Object entObj = owner.getClass().getField("entities").get(owner);
                                            if (entObj instanceof ArrayList<?>) {
                                                for (Object ent : (ArrayList<?>) entObj) {
                                                    if (ent == null) continue;
                                                    String eName = ent.getClass().getSimpleName();
                                                    if (eName.contains("TextUrl")) {
                                                        int off = ent.getClass().getField("offset").getInt(ent);
                                                        int len = ent.getClass().getField("length").getInt(ent);
                                                        Object urlObj = ent.getClass().getField("url").get(ent);
                                                        String url = urlObj instanceof String ? (String) urlObj : "";
                                                        if (off >= 0 && len > 0 && off + len <= text.length() && !url.isEmpty()) {
                                                            links.add(new HiddenLink(off, len, url));
                                                        }
                                                    }
                                                }
                                            }
                                        } catch (Throwable ignored) {}
                                        return new OriginalShareContent(text, links);
                                    }
                                }
                                break;
                            }
                        }
                    }
                    return new OriginalShareContent("", links);
                }
                c = c.getSuperclass();
            }
        } catch (Throwable ignored) {}
        return new OriginalShareContent("", links);
    }

    private static SpannableStringBuilder buildHighlightedSpannable(
        String text,
        ArrayList<HiddenLink> hiddenLinks,
        int accentColor
    ) {
        SpannableStringBuilder ssb = new SpannableStringBuilder(text != null ? text : "");
        if (hiddenLinks != null) {
            int max = ssb.length();
            for (HiddenLink hl : hiddenLinks) {
                if (hl == null) continue;
                int start = hl.offset;
                int end = hl.offset + hl.length;
                if (start >= 0 && end > start && end <= max) {
                    ssb.setSpan(
                        new EditedLinkSpan(hl.url, accentColor, true),
                        start,
                        end,
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                    );
                }
            }
        }
        applyLivePlainLinkHighlights(ssb, accentColor);
        return ssb;
    }

    private static void applyLivePlainLinkHighlights(Editable s, int accentColor) {
        if (s == null) return;
        EditedLinkSpan[] existing = s.getSpans(0, s.length(), EditedLinkSpan.class);
        for (EditedLinkSpan sp : existing) {
            if (!sp.isHiddenTextUrl) {
                s.removeSpan(sp);
            }
        }
        String raw = s.toString();
        if (raw.isEmpty()) return;
        Matcher m = PLAIN_LINK_PATTERN.matcher(raw);
        while (m.find()) {
            int start = m.start();
            int end = m.end();
            // Skip if already covered by an explicit hidden TextUrl span
            EditedLinkSpan[] overlapping = s.getSpans(start, end, EditedLinkSpan.class);
            boolean covered = false;
            for (EditedLinkSpan sp : overlapping) {
                if (sp.isHiddenTextUrl) {
                    covered = true;
                    break;
                }
            }
            if (!covered) {
                s.setSpan(
                    new EditedLinkSpan(m.group(), accentColor, false),
                    start,
                    end,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                );
            }
        }
    }

    private static ArrayList<HiddenLink> collectHiddenLinks(Editable s) {
        ArrayList<HiddenLink> result = new ArrayList<>();
        if (s == null || s.length() == 0) return result;
        EditedLinkSpan[] spans = s.getSpans(0, s.length(), EditedLinkSpan.class);
        for (EditedLinkSpan sp : spans) {
            if (!sp.isHiddenTextUrl) continue;
            int start = s.getSpanStart(sp);
            int end = s.getSpanEnd(sp);
            if (start >= 0 && end > start && end <= s.length()) {
                result.add(new HiddenLink(start, end - start, sp.getURL()));
            }
        }
        Collections.sort(result, new Comparator<HiddenLink>() {
            @Override
            public int compare(HiddenLink a, HiddenLink b) {
                return Integer.compare(a.offset, b.offset);
            }
        });
        return result;
    }

    private static ArrayList<Object> buildTlTextUrlEntities(ArrayList<HiddenLink> links, int textLen) {
        if (links == null || links.isEmpty() || textLen <= 0) return null;
        ArrayList<Object> out = new ArrayList<>();
        try {
            Class<?> entCls = Class.forName("org.telegram.tgnet.TLRPC$TL_messageEntityTextUrl");
            Field fOffset = entCls.getField("offset");
            Field fLength = entCls.getField("length");
            Field fUrl = entCls.getField("url");
            for (HiddenLink hl : links) {
                if (hl == null || hl.url == null || hl.url.isEmpty()) continue;
                if (hl.offset < 0 || hl.length <= 0 || hl.offset + hl.length > textLen) continue;
                Object ent = entCls.getDeclaredConstructor().newInstance();
                fOffset.setInt(ent, hl.offset);
                fLength.setInt(ent, hl.length);
                fUrl.set(ent, hl.url);
                out.add(ent);
            }
        } catch (Throwable ignored) {}
        return out.isEmpty() ? null : out;
    }

    private static boolean hasRealMediaInShareAlert(Object shareAlert) {
        if (shareAlert == null) return false;
        try {
            Class<?> c = shareAlert.getClass();
            while (c != null && c != Object.class) {
                for (Field f : c.getDeclaredFields()) {
                    if (f.getType() != ArrayList.class) continue;
                    f.setAccessible(true);
                    Object val = f.get(shareAlert);
                    if (!(val instanceof ArrayList<?>)) continue;
                    ArrayList<?> list = (ArrayList<?>) val;
                    if (list.isEmpty()) continue;
                    Object first = list.get(0);
                    if (first == null) continue;
                    boolean isMsgList = false;
                    for (Field mf : first.getClass().getDeclaredFields()) {
                        if (mf.getType().getName().endsWith("TLRPC$Message")) {
                            isMsgList = true;
                            break;
                        }
                    }
                    if (!isMsgList) continue;
                    for (Object item : list) {
                        if (item == null) continue;
                        for (Field mf : item.getClass().getDeclaredFields()) {
                            if (mf.getType().getName().endsWith("TLRPC$Message")) {
                                mf.setAccessible(true);
                                Object owner = mf.get(item);
                                if (owner != null) {
                                    Object media = null;
                                    try { media = owner.getClass().getField("media").get(owner); } catch (Throwable ignored) {}
                                    if (media != null) {
                                        String mName = media.getClass().getSimpleName();
                                        if (!mName.contains("Empty") && !mName.contains("WebPage")) {
                                            return true;
                                        }
                                    }
                                }
                                break;
                            }
                        }
                    }
                    return false;
                }
                c = c.getSuperclass();
            }
        } catch (Throwable ignored) {}
        return false;
    }

    private static void stripLastNonEmptyLineInPlace(Editable s) {
        if (s == null || s.length() == 0) return;
        int end = s.length();
        while (end > 0) {
            char ch = s.charAt(end - 1);
            if (ch == ' ' || ch == '\t' || ch == '\r' || ch == '\n') {
                end--;
            } else {
                break;
            }
        }
        if (end == 0) {
            s.clear();
            return;
        }
        int nl = -1;
        for (int i = end - 1; i >= 0; i--) {
            if (s.charAt(i) == '\n') {
                nl = i;
                break;
            }
        }
        if (nl < 0) {
            s.clear();
            return;
        }
        int cut = nl;
        while (cut > 0) {
            char ch = s.charAt(cut - 1);
            if (ch == ' ' || ch == '\t' || ch == '\r' || ch == '\n') {
                cut--;
            } else {
                break;
            }
        }
        s.delete(cut, s.length());
    }

    private static void stripLinksAndMentionsInPlace(Editable s) {
        if (s == null || s.length() == 0) return;
        // 1. Remove all highlighted link spans (both hidden TextUrl links and plain URLs/mentions)
        EditedLinkSpan[] spans = s.getSpans(0, s.length(), EditedLinkSpan.class);
        if (spans != null && spans.length > 0) {
            ArrayList<int[]> ranges = new ArrayList<>();
            for (EditedLinkSpan sp : spans) {
                int st = s.getSpanStart(sp);
                int en = s.getSpanEnd(sp);
                if (st >= 0 && en > st && en <= s.length()) {
                    ranges.add(new int[]{st, en});
                }
            }
            Collections.sort(ranges, new Comparator<int[]>() {
                @Override
                public int compare(int[] a, int[] b) {
                    return Integer.compare(b[0], a[0]);
                }
            });
            for (int[] r : ranges) {
                int st = Math.max(0, Math.min(r[0], s.length()));
                int en = Math.max(st, Math.min(r[1], s.length()));
                if (en > st) {
                    s.delete(st, en);
                }
            }
        }
        // 2. Also remove any plain URLs / @mentions not covered by spans
        Matcher m = PLAIN_LINK_PATTERN.matcher(s.toString());
        ArrayList<int[]> extra = new ArrayList<>();
        while (m.find()) {
            extra.add(new int[]{m.start(), m.end()});
        }
        for (int i = extra.size() - 1; i >= 0; i--) {
            int[] r = extra.get(i);
            if (r[1] <= s.length() && r[1] > r[0]) {
                s.delete(r[0], r[1]);
            }
        }
        // 3. Clean up leftover double spaces, trailing spaces, and excessive blank lines
        int i = 0;
        while (i < s.length() - 1) {
            char a = s.charAt(i);
            char b = s.charAt(i + 1);
            if ((a == ' ' || a == '\t') && (b == ' ' || b == '\t')) {
                s.delete(i + 1, i + 2);
            } else {
                i++;
            }
        }
        int nlRun = 0;
        for (int k = s.length() - 1; k >= 0; k--) {
            if (s.charAt(k) == '\n') {
                nlRun++;
                if (nlRun > 2) {
                    s.delete(k, k + 1);
                }
            } else if (s.charAt(k) != ' ' && s.charAt(k) != '\t') {
                nlRun = 0;
            }
        }
        // Trim leading/trailing whitespace
        while (s.length() > 0 && Character.isWhitespace(s.charAt(0))) {
            s.delete(0, 1);
        }
        while (s.length() > 0 && Character.isWhitespace(s.charAt(s.length() - 1))) {
            s.delete(s.length() - 1, s.length());
        }
    }

    private static void showEditDialog(
        final Context ctx,
        final Object shareAlert,
        final ShareState state,
        final TextView authorChip,
        final TextView captionChip,
        final TextView editChip,
        final Palette pal
    ) {
        try {
            final OriginalShareContent original = extractOriginalShareContent(shareAlert);
            final String originalText = original.text;
            final String initialText = state.editedText != null ? state.editedText : originalText;
            final ArrayList<HiddenLink> initialLinks = state.editedText != null
                ? state.editedHiddenLinks
                : original.hiddenLinks;
            final boolean hasMedia = hasRealMediaInShareAlert(shareAlert);
            final int maxLimit = hasMedia ? 1024 : 4096;

            final Dialog dialog = new Dialog(ctx);
            dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

            LinearLayout root = new LinearLayout(ctx);
            root.setOrientation(LinearLayout.VERTICAL);
            int pad = dp(ctx, 18);
            root.setPadding(pad, dp(ctx, 16), pad, dp(ctx, 14));
            GradientDrawable cardBg = new GradientDrawable();
            cardBg.setColor(pal.popupBg);
            cardBg.setCornerRadius(dp(ctx, 20));
            cardBg.setStroke(Math.max(1, dp(ctx, 1)), pal.popupBorder);
            root.setBackground(cardBg);

            // Header row: title + live limit counter (X / 1024 or X / 4096)
            LinearLayout headerRow = new LinearLayout(ctx);
            headerRow.setOrientation(LinearLayout.HORIZONTAL);
            headerRow.setGravity(Gravity.CENTER_VERTICAL);

            TextView title = new TextView(ctx);
            title.setText(VortexGramLocales.t(ctx, "share_edit_title"));
            title.setTextColor(pal.textPrimary);
            title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16.5f);
            title.setTypeface(Typeface.DEFAULT_BOLD);
            title.setSingleLine(true);
            title.setEllipsize(TextUtils.TruncateAt.END);
            headerRow.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            final TextView counter = new TextView(ctx);
            counter.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
            counter.setTypeface(Typeface.DEFAULT_BOLD);
            LinearLayout.LayoutParams lpCnt = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            );
            lpCnt.leftMargin = dp(ctx, 10);
            headerRow.addView(counter, lpCnt);

            LinearLayout.LayoutParams lpHdr = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            );
            lpHdr.bottomMargin = dp(ctx, 12);
            root.addView(headerRow, lpHdr);

            // Multi-line text editor with highlighted links & hidden TextUrl entities
            final EditText editText = new EditText(ctx);
            editText.setLinkTextColor(pal.accent);
            SpannableStringBuilder initialSsb = buildHighlightedSpannable(initialText, initialLinks, pal.accent);
            editText.setText(initialSsb, TextView.BufferType.EDITABLE);
            editText.setSelection(editText.getText().length());
            editText.setHint(VortexGramLocales.t(ctx, "share_edit_hint"));
            editText.setHintTextColor(pal.textMuted);
            editText.setTextColor(pal.textPrimary);
            editText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
            editText.setGravity(Gravity.TOP | Gravity.START);
            editText.setInputType(
                InputType.TYPE_CLASS_TEXT
                    | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                    | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            );
            editText.setMinLines(4);
            editText.setMaxLines(9);
            editText.setVerticalScrollBarEnabled(true);
            int etPadH = dp(ctx, 14);
            int etPadV = dp(ctx, 11);
            editText.setPadding(etPadH, etPadV, etPadH, etPadV);
            GradientDrawable etBg = new GradientDrawable();
            etBg.setColor(pal.chipBgOff);
            etBg.setCornerRadius(dp(ctx, 14));
            etBg.setStroke(Math.max(1, dp(ctx, 1)), pal.divider);
            editText.setBackground(etBg);
            root.addView(editText, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ));

            // Quick-clean helper bar (1-tap channel footer / link removal / clear / restore)
            HorizontalScrollView quickScroll = new HorizontalScrollView(ctx);
            quickScroll.setHorizontalScrollBarEnabled(false);
            quickScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
            LinearLayout quickRow = new LinearLayout(ctx);
            quickRow.setOrientation(LinearLayout.HORIZONTAL);
            quickRow.setGravity(Gravity.CENTER_VERTICAL);

            TextView stripTailChip = buildQuickEditChip(ctx, VortexGramLocales.t(ctx, "share_edit_strip_tail"), pal);
            stripTailChip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                    Editable ed = editText.getText();
                    stripLastNonEmptyLineInPlace(ed);
                    editText.setSelection(ed.length());
                }
            });
            quickRow.addView(stripTailChip);

            TextView stripLinksChip = buildQuickEditChip(ctx, VortexGramLocales.t(ctx, "share_edit_strip_links"), pal);
            stripLinksChip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                    Editable ed = editText.getText();
                    stripLinksAndMentionsInPlace(ed);
                    editText.setSelection(ed.length());
                }
            });
            quickRow.addView(stripLinksChip);

            TextView clearChip = buildQuickEditChip(ctx, VortexGramLocales.t(ctx, "share_edit_clear"), pal);
            clearChip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                    editText.setText("");
                }
            });
            quickRow.addView(clearChip);

            final TextView restoreChip = buildQuickEditChip(ctx, VortexGramLocales.t(ctx, "share_edit_restore"), pal);
            restoreChip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                    SpannableStringBuilder restored = buildHighlightedSpannable(
                        originalText, original.hiddenLinks, pal.accent
                    );
                    editText.setText(restored, TextView.BufferType.EDITABLE);
                    editText.setSelection(editText.getText().length());
                }
            });
            quickRow.addView(restoreChip);

            quickScroll.addView(quickRow);
            LinearLayout.LayoutParams lpQuick = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            );
            lpQuick.topMargin = dp(ctx, 10);
            lpQuick.bottomMargin = dp(ctx, 14);
            root.addView(quickScroll, lpQuick);

            final Runnable updateUiState = new Runnable() {
                @Override
                public void run() {
                    String cur = editText.getText() != null ? editText.getText().toString() : "";
                    int len = cur.length();
                    counter.setText(len + " / " + maxLimit);
                    if (len > maxLimit) {
                        counter.setTextColor(0xFFEF5350);
                    } else if (len >= (int) (maxLimit * 0.9f)) {
                        counter.setTextColor(0xFFFFB300);
                    } else {
                        counter.setTextColor(pal.textMuted);
                    }
                    restoreChip.setVisibility(!cur.equals(originalText) ? View.VISIBLE : View.GONE);
                }
            };
            updateUiState.run();

            final boolean[] updatingSpans = new boolean[]{false};
            editText.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
                @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                    updateUiState.run();
                }
                @Override public void afterTextChanged(Editable s) {
                    if (updatingSpans[0]) return;
                    updatingSpans[0] = true;
                    try {
                        applyLivePlainLinkHighlights(s, pal.accent);
                    } finally {
                        updatingSpans[0] = false;
                    }
                }
            });

            // Bottom action bar
            LinearLayout btnRow = new LinearLayout(ctx);
            btnRow.setOrientation(LinearLayout.HORIZONTAL);
            btnRow.setGravity(Gravity.CENTER_VERTICAL);

            if (state.editedText != null) {
                TextView resetBtn = buildSecondaryDialogButton(ctx, VortexGramLocales.t(ctx, "share_edit_reset"), pal);
                resetBtn.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        state.editedText = null;
                        state.editedHiddenLinks = null;
                        styleToggleChip(editChip, false, pal);
                        dialog.dismiss();
                    }
                });
                btnRow.addView(resetBtn);
            }

            btnRow.addView(new Space(ctx), new LinearLayout.LayoutParams(0, 1, 1f));

            TextView cancelBtn = buildSecondaryDialogButton(ctx, VortexGramLocales.t(ctx, "share_edit_cancel"), pal);
            cancelBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    dialog.dismiss();
                }
            });
            btnRow.addView(cancelBtn);

            TextView applyBtn = buildPrimaryDialogButton(ctx, VortexGramLocales.t(ctx, "share_edit_apply"), pal.accent);
            applyBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Editable ed = editText.getText();
                    state.editedText = ed != null ? ed.toString() : "";
                    state.editedHiddenLinks = collectHiddenLinks(ed);
                    state.includeAuthor = false;
                    state.includeCaption = true;
                    styleToggleChip(authorChip, false, pal);
                    styleToggleChip(captionChip, true, pal);
                    styleToggleChip(editChip, true, pal);
                    VortexGramLogManager.d(
                        ctx,
                        "ExtendedShareMenu: editedText len=" + state.editedText.length()
                            + " hiddenLinks=" + state.editedHiddenLinks.size()
                    );
                    dialog.dismiss();
                }
            });
            LinearLayout.LayoutParams lpApply = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            );
            lpApply.leftMargin = dp(ctx, 8);
            btnRow.addView(applyBtn, lpApply);

            root.addView(btnRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ));

            dialog.setContentView(root);
            Window win = dialog.getWindow();
            if (win != null) {
                win.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
                int w = Math.min(dp(ctx, 370), ctx.getResources().getDisplayMetrics().widthPixels - dp(ctx, 28));
                win.setLayout(w, ViewGroup.LayoutParams.WRAP_CONTENT);
                win.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE | WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
            }
            dialog.show();
            editText.requestFocus();
        } catch (Throwable t) {
            VortexGramLogManager.w(ctx, "ExtendedShareMenu showEditDialog error: " + t.getMessage());
        }
    }

    private static TextView buildQuickEditChip(Context ctx, String text, Palette pal) {
        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextColor(pal.textPrimary);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setSingleLine(true);
        tv.setPadding(dp(ctx, 11), dp(ctx, 6), dp(ctx, 11), dp(ctx, 6));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(pal.chipBgOff);
        bg.setCornerRadius(dp(ctx, 14));
        bg.setStroke(Math.max(1, dp(ctx, 1)), pal.popupBorder);
        tv.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        );
        lp.rightMargin = dp(ctx, 7);
        tv.setLayoutParams(lp);
        tv.setClickable(true);
        tv.setFocusable(true);
        return tv;
    }

    private static TextView buildPrimaryDialogButton(Context ctx, String text, int accentColor) {
        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextColor(0xFFFFFFFF);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setPadding(dp(ctx, 18), dp(ctx, 9), dp(ctx, 18), dp(ctx, 9));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(accentColor);
        bg.setCornerRadius(dp(ctx, 18));
        tv.setBackground(bg);
        tv.setClickable(true);
        tv.setFocusable(true);
        return tv;
    }

    private static TextView buildSecondaryDialogButton(Context ctx, String text, Palette pal) {
        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextColor(pal.textPrimary);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setSingleLine(true);
        tv.setPadding(dp(ctx, 16), dp(ctx, 9), dp(ctx, 16), dp(ctx, 9));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(pal.secondaryBtnBg);
        bg.setCornerRadius(dp(ctx, 18));
        bg.setStroke(Math.max(1, dp(ctx, 1)), pal.secondaryBtnBorder);
        tv.setBackground(bg);
        tv.setClickable(true);
        tv.setFocusable(true);
        return tv;
    }

    private static void showOverflowMenu(
        final Context ctx,
        final View anchor,
        final Object shareAlert,
        final ShareState state,
        final Object gridLM,
        final Object listAdapter,
        final Palette pal
    ) {
        LinearLayout container = new LinearLayout(ctx);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(0, dp(ctx, 6), 0, dp(ctx, 6));

        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setColor(pal.popupBg);
        cardBg.setCornerRadius(dp(ctx, 14));
        cardBg.setStroke(Math.max(1, dp(ctx, 1)), pal.popupBorder);
        container.setBackground(cardBg);

        final PopupWindow popup = new PopupWindow(
            container,
            dp(ctx, 232),
            ViewGroup.LayoutParams.WRAP_CONTENT,
            true
        );
        popup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        popup.setOutsideTouchable(true);
        if (Build.VERSION.SDK_INT >= 21) {
            popup.setElevation(dp(ctx, 12));
        }

        // 1. Select all / Deselect all
        container.addView(buildPopupRow(
            ctx,
            VortexGramLocales.t(ctx, state.allSelected ? "share_deselect_all" : "share_select_all"),
            false,
            false,
            pal,
            new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    popup.dismiss();
                    toggleSelectAll(ctx, shareAlert, state, listAdapter);
                }
            }
        ));

        // 2. Group messages
        container.addView(buildPopupRow(
            ctx,
            VortexGramLocales.t(ctx, "share_group_messages"),
            true,
            state.grouped,
            pal,
            new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    popup.dismiss();
                    state.grouped = !state.grouped;
                    VortexGramLogManager.d(ctx, "ExtendedShareMenu: grouped=" + state.grouped);
                }
            }
        ));

        // 3. Remove link preview
        container.addView(buildPopupRow(
            ctx,
            VortexGramLocales.t(ctx, "share_remove_link_preview"),
            true,
            state.removeLinkPreview,
            pal,
            new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    popup.dismiss();
                    state.removeLinkPreview = !state.removeLinkPreview;
                    VortexGramLogManager.d(ctx, "ExtendedShareMenu: removeLinkPreview=" + state.removeLinkPreview);
                }
            }
        ));

        // 4. Grid density: 3-column large grid vs 4-column standard grid
        container.addView(buildPopupRow(
            ctx,
            VortexGramLocales.t(ctx, state.largeGrid ? "share_view_grid" : "share_view_list"),
            false,
            false,
            pal,
            new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    popup.dismiss();
                    state.largeGrid = !state.largeGrid;
                    sActiveLargeGrid = state.largeGrid;
                    VortexGramPrefs.setShareAsList(ctx, state.largeGrid);
                    if (gridLM != null && mSetSpanCount != null) {
                        try {
                            mSetSpanCount.invoke(gridLM, state.largeGrid ? 3 : 4);
                            if (mNotifyDataSetChanged != null) {
                                mNotifyDataSetChanged.invoke(listAdapter);
                            }
                        } catch (Throwable ignored) {}
                    }
                    VortexGramLogManager.d(ctx, "ExtendedShareMenu: largeGrid=" + state.largeGrid);
                }
            }
        ));

        int xOff = -dp(ctx, 232) + anchor.getWidth() - dp(ctx, 6);
        int yOff = dp(ctx, 4);
        popup.showAsDropDown(anchor, xOff, yOff);
    }

    private static View buildPopupRow(
        Context ctx,
        String label,
        boolean checkable,
        boolean checked,
        Palette pal,
        View.OnClickListener onClick
    ) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(ctx, 16), dp(ctx, 11), dp(ctx, 16), dp(ctx, 11));
        row.setLayoutParams(new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ));
        TypedValue ripple = new TypedValue();
        if (ctx.getTheme().resolveAttribute(android.R.attr.selectableItemBackground, ripple, true)) {
            row.setBackgroundResource(ripple.resourceId);
        }

        TextView title = new TextView(ctx);
        title.setText(label);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        title.setTextColor(pal.textPrimary);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        row.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (checkable) {
            TextView check = new TextView(ctx);
            check.setText(checked ? "\u2713" : "");
            check.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
            check.setTypeface(Typeface.DEFAULT_BOLD);
            check.setTextColor(pal.accent);
            check.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams lpCheck = new LinearLayout.LayoutParams(dp(ctx, 24), ViewGroup.LayoutParams.WRAP_CONTENT);
            lpCheck.leftMargin = dp(ctx, 8);
            row.addView(check, lpCheck);
        }

        row.setOnClickListener(onClick);
        return row;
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
        ShareState state,
        Object listAdapter,
        View gridView,
        int filterIndex,
        ArrayList<TextView> tabViews,
        Palette pal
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
                styleFolderTab(tabViews.get(i), i == selectedTabPos, pal);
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
                    if (did == Long.MAX_VALUE) continue;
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
            sActiveVisibleCount = adapterList.size();
            if (gridView != null) {
                try {
                    Method scrollToPos = gridView.getClass().getMethod("scrollToPosition", int.class);
                    scrollToPos.invoke(gridView, 0);
                } catch (Throwable ignored) {}
                gridView.requestLayout();
                ViewParent p1 = gridView.getParent();
                if (p1 instanceof View) {
                    ((View) p1).requestLayout();
                    ViewParent p2 = p1.getParent();
                    if (p2 instanceof View) {
                        ((View) p2).requestLayout();
                    }
                }
            }
            VortexGramLogManager.d(ctx, "ExtendedShareMenu: folderIndex=" + filterIndex + ", visible=" + adapterList.size());
        } catch (Throwable t) {
            VortexGramLogManager.w(ctx, "ExtendedShareMenu folder filter error: " + t.getMessage());
        }
    }

    private static TextView buildToggleChip(Context ctx, String label, boolean active, Palette pal) {
        TextView tv = new TextView(ctx);
        tv.setText(label);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setGravity(Gravity.CENTER);
        tv.setSingleLine(true);
        tv.setPadding(dp(ctx, 11), 0, dp(ctx, 11), 0);
        styleToggleChip(tv, active, pal);
        return tv;
    }

    private static void styleToggleChip(TextView tv, boolean active, Palette pal) {
        GradientDrawable gd = new GradientDrawable();
        gd.setCornerRadius(dp(tv.getContext(), 14));
        gd.setColor(active ? pal.chipBgOn : pal.chipBgOff);
        tv.setBackground(gd);
        tv.setTextColor(active ? pal.accent : pal.textMuted);
        if (active) {
            tv.setPaintFlags(tv.getPaintFlags() & ~Paint.STRIKE_THRU_TEXT_FLAG);
        } else {
            tv.setPaintFlags(tv.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG);
        }
    }

    private static TextView buildFolderTab(Context ctx, String title, boolean active, Palette pal) {
        TextView tv = new TextView(ctx);
        tv.setText(title);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        tv.setGravity(Gravity.CENTER);
        tv.setSingleLine(true);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        tv.setMaxWidth(dp(ctx, 120));
        tv.setPadding(dp(ctx, 10), 0, dp(ctx, 10), 0);
        styleFolderTab(tv, active, pal);
        return tv;
    }

    private static void styleFolderTab(TextView tv, boolean active, Palette pal) {
        if (active) {
            GradientDrawable gd = new GradientDrawable();
            gd.setCornerRadius(dp(tv.getContext(), 12));
            gd.setColor(pal.chipBgOn);
            tv.setBackground(gd);
            tv.setTextColor(pal.accent);
            tv.setTypeface(Typeface.DEFAULT_BOLD);
        } else {
            tv.setBackgroundColor(Color.TRANSPARENT);
            tv.setTextColor(pal.textMuted);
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

    private static ArrayList<Object> loadNonEmptyCustomFilters(
        Context ctx,
        int account,
        ArrayList<Object> availableDialogs
    ) {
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

            Object accInst = getAccountInstance(account);
            boolean canPreCount = availableDialogs != null && !availableDialogs.isEmpty() && accInst != null;

            for (Object f : (ArrayList<?>) raw) {
                if (f == null) continue;
                String name = getFilterName(f);
                if (TextUtils.isEmpty(name)) continue;
                if (isDefaultFilter(f, name)) continue;
                if (canPreCount && !hasAnyMatchingDialog(f, accInst, availableDialogs)) {
                    continue;
                }
                result.add(f);
            }
        } catch (Throwable t) {
            VortexGramLogManager.w(ctx, "ExtendedShareMenu loadFilters error: " + t.getMessage());
        }
        return result;
    }

    private static boolean isDefaultFilter(Object filter, String name) {
        if ("ALL_CHATS".equalsIgnoreCase(name)) return true;
        try {
            if (fFilterId == null) {
                for (Field f : filter.getClass().getDeclaredFields()) {
                    if (f.getType() == int.class && !java.lang.reflect.Modifier.isStatic(f.getModifiers())) {
                        f.setAccessible(true);
                        fFilterId = f;
                        break;
                    }
                }
            }
            if (fFilterId != null && fFilterId.getInt(filter) == 0) {
                return true;
            }
        } catch (Throwable ignored) {}
        return false;
    }

    private static boolean hasAnyMatchingDialog(Object filter, Object accInst, ArrayList<Object> dialogs) {
        for (Object dlg : dialogs) {
            if (dlg == null) continue;
            long did = getDialogId(dlg);
            if (did == 0L || did == Long.MAX_VALUE) continue;
            if (filterIncludesDialog(filter, accInst, did)) {
                return true;
            }
        }
        return false;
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

    /**
     * Header bar container that preserves normal taps on chips/tabs and horizontal
     * scrolling of folder tabs, while handing off any vertical swipe directly to
     * ShareAlert's gridView so dragging the sheet up/down feels identical to stock Telegram.
     */
    private static final class TouchPassLinearLayout extends LinearLayout {
        private final View targetGrid;
        private final int touchSlop;
        private float downRawX;
        private float downRawY;
        private boolean forwarding;
        private final int[] gridLoc = new int[2];

        TouchPassLinearLayout(Context ctx, View targetGrid) {
            super(ctx);
            this.targetGrid = targetGrid;
            this.touchSlop = ViewConfiguration.get(ctx).getScaledTouchSlop();
        }

        private MotionEvent toGridEvent(MotionEvent src, int overrideAction, float rawX, float rawY) {
            targetGrid.getLocationOnScreen(gridLoc);
            MotionEvent copy = MotionEvent.obtain(src);
            if (overrideAction >= 0) {
                copy.setAction(overrideAction);
            }
            copy.setLocation(rawX - gridLoc[0], rawY - gridLoc[1]);
            return copy;
        }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent ev) {
            if (targetGrid == null) return false;
            int action = ev.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                downRawX = ev.getRawX();
                downRawY = ev.getRawY();
                forwarding = false;
                return false;
            }
            if (action == MotionEvent.ACTION_MOVE && !forwarding) {
                float dx = Math.abs(ev.getRawX() - downRawX);
                float dy = Math.abs(ev.getRawY() - downRawY);
                if (dy > touchSlop && dy > dx) {
                    forwarding = true;
                    MotionEvent down = toGridEvent(ev, MotionEvent.ACTION_DOWN, downRawX, downRawY);
                    targetGrid.dispatchTouchEvent(down);
                    down.recycle();
                    MotionEvent move = toGridEvent(ev, -1, ev.getRawX(), ev.getRawY());
                    targetGrid.dispatchTouchEvent(move);
                    move.recycle();
                    return true;
                }
            }
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                forwarding = false;
            }
            return false;
        }

        @Override
        public boolean onTouchEvent(MotionEvent ev) {
            if (targetGrid == null || !forwarding) {
                return false;
            }
            MotionEvent copy = toGridEvent(ev, -1, ev.getRawX(), ev.getRawY());
            targetGrid.dispatchTouchEvent(copy);
            copy.recycle();
            int action = ev.getActionMasked();
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                forwarding = false;
            }
            return true;
        }
    }
}
