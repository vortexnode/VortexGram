package dev.vortexnode.vortexgram.extension;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.graphics.Color;
import android.graphics.Typeface;
import android.text.Layout;
import android.text.TextUtils;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Process;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import java.util.Locale;

public class VortexGramSettingsActivity extends Activity {
    private static final String PAGE_HUB = "hub";
    private static final String PAGE_APPEARANCE = "appearance";
    private static final String PAGE_CHAT_LIST = "chat_list";
    private static final String PAGE_BOTTOM_BAR = "bottom_bar";
    private static final String PAGE_CHATS = "chats";
    private static final String PAGE_MEDIA = "media";
    private static final String PAGE_AUTODL_WHITELIST = "autodl_whitelist";
    private static final String PAGE_VIDEO_QUALITY = "video_quality";
    private static final String PAGE_AUTOPAUSE_MEDIA = "autopause_media";
    private static final String PAGE_PRIVACY = "privacy";
    private static final String PAGE_CLEANUP = "cleanup";
    private static final String PAGE_SEND_CONFIRM = "send_confirm";
    private static final String PAGE_MESSAGE_MENU = "message_menu";
    private static final String PAGE_SYSTEM = "system";
    private static final String PAGE_LOGS = "logs";

    private static final int REQ_EXPORT_BACKUP = 9101;
    private static final int REQ_IMPORT_BACKUP = 9102;
    private static final int REQ_PICK_LOG_FOLDER = 9103;

    private TextView headerTitleTv;
    private EditText searchEt;
    private FrameLayout pageHost;
    private LinearLayout restartBar;
    private boolean restartNeeded = false;
    private String currentPage = PAGE_HUB;
    private boolean openedFromSearch = false;
    private OnBackInvokedCallback backCallback;
    private boolean backCallbackRegistered = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        VortexGramPrefs.init(this);
        VortexGramPrefs.beginRawRead();
        try {
            buildShell();
        } finally {
            VortexGramPrefs.endRawRead();
        }
        setupPredictiveBack();
        String initPage = getIntent() != null ? getIntent().getStringExtra("vg_initial_page") : null;
        if (PAGE_LOGS.equals(initPage)) {
            showPage(PAGE_LOGS, false, false);
        } else if (PAGE_CHAT_LIST.equals(initPage)) {
            showPage(PAGE_CHAT_LIST, false, false);
        } else {
            showPage(PAGE_HUB, false, false);
        }
        if (getIntent() != null && getIntent().getBooleanExtra("vg_open_safe_mode_dialog", false)) {
            showSafeModeDialog();
        }
    }

    @Override
    protected void onDestroy() {
        unregisterPredictiveBack();
        super.onDestroy();
    }

    private void setupPredictiveBack() {
        if (Build.VERSION.SDK_INT >= 33) {
            backCallback = () -> {
                if (openedFromSearch && !PAGE_HUB.equals(currentPage)) {
                    openedFromSearch = false;
                    showPage(PAGE_HUB, true, true);
                } else if (PAGE_AUTODL_WHITELIST.equals(currentPage) || PAGE_VIDEO_QUALITY.equals(currentPage) || PAGE_AUTOPAUSE_MEDIA.equals(currentPage)) {
                    showPage(PAGE_MEDIA, true, true);
                } else if (PAGE_BOTTOM_BAR.equals(currentPage)) {
                    showPage(PAGE_CHAT_LIST, true, true);
                } else if (PAGE_CLEANUP.equals(currentPage)) {
                    showPage(PAGE_APPEARANCE, true, true);
                } else if (PAGE_SEND_CONFIRM.equals(currentPage) || PAGE_MESSAGE_MENU.equals(currentPage)) {
                    showPage(PAGE_CHATS, true, true);
                } else if (!PAGE_HUB.equals(currentPage)) {
                    showPage(PAGE_HUB, true, true);
                } else {
                    unregisterPredictiveBack();
                    finish();
                }
            };
        }
    }

    private void updatePredictiveBackState() {
        if (Build.VERSION.SDK_INT >= 33 && backCallback != null) {
            boolean needCallback = !PAGE_HUB.equals(currentPage);
            if (needCallback && !backCallbackRegistered) {
                getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT, backCallback
                );
                backCallbackRegistered = true;
            } else if (!needCallback && backCallbackRegistered) {
                getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(backCallback);
                backCallbackRegistered = false;
            }
        }
    }

    private void unregisterPredictiveBack() {
        if (Build.VERSION.SDK_INT >= 33 && backCallback != null && backCallbackRegistered) {
            try {
                getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(backCallback);
            } catch (Throwable ignored) {}
            backCallbackRegistered = false;
        }
    }

    private void buildShell() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(VortexGramOneUi.bgColor(this));
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            v.setPadding(
                insets.getSystemWindowInsetLeft(),
                insets.getSystemWindowInsetTop(),
                insets.getSystemWindowInsetRight(),
                insets.getSystemWindowInsetBottom()
            );
            return insets;
        });

        // One UI 8 header bar with back chevron and multi-line wrapping title
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setMinimumHeight(VortexGramOneUi.dp(this, 56));
        topBar.setPadding(
            VortexGramOneUi.dp(this, 8),
            VortexGramOneUi.dp(this, 10),
            VortexGramOneUi.dp(this, 16),
            VortexGramOneUi.dp(this, 10)
        );

        LinearLayout backWrap = new LinearLayout(this);
        backWrap.setGravity(Gravity.CENTER);
        backWrap.setClickable(true);
        backWrap.setFocusable(true);
        backWrap.setBackground(VortexGramOneUi.createRoundedRipple(this, Color.TRANSPARENT, 24f));
        backWrap.setPadding(
            VortexGramOneUi.dp(this, 10),
            VortexGramOneUi.dp(this, 10),
            VortexGramOneUi.dp(this, 10),
            VortexGramOneUi.dp(this, 10)
        );
        backWrap.addView(new VortexGramOneUi.VectorChevron(this, true, VortexGramOneUi.textPrimary(this)));
        backWrap.setOnClickListener(v -> navigateBack());
        LinearLayout.LayoutParams backLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        );
        backLp.gravity = Gravity.CENTER_VERTICAL;
        topBar.addView(backWrap, backLp);

        headerTitleTv = new TextView(this);
        headerTitleTv.setText(VortexGramLocales.t(this, "title_settings"));
        headerTitleTv.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        headerTitleTv.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        headerTitleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
        headerTitleTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        headerTitleTv.setTextColor(VortexGramOneUi.textPrimary(this));
        headerTitleTv.setSingleLine(false);
        headerTitleTv.setMaxLines(3);
        headerTitleTv.setEllipsize(TextUtils.TruncateAt.END);
        headerTitleTv.setLineSpacing(VortexGramOneUi.dpf(this, 2f), 1.0f);
        if (Build.VERSION.SDK_INT >= 23) {
            headerTitleTv.setBreakStrategy(Layout.BREAK_STRATEGY_BALANCED);
            headerTitleTv.setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE);
        }
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
        );
        titleLp.gravity = Gravity.CENTER_VERTICAL;
        titleLp.setMarginStart(VortexGramOneUi.dp(this, 4));
        titleLp.setMarginEnd(VortexGramOneUi.dp(this, 4));
        topBar.addView(headerTitleTv, titleLp);
        root.addView(topBar, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ));

        // Search bar with visible accent cursor
        searchEt = new EditText(this);
        searchEt.setHint(VortexGramLocales.t(this, "search_hint"));
        searchEt.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        searchEt.setTextColor(VortexGramOneUi.textPrimary(this));
        searchEt.setHintTextColor(VortexGramOneUi.textSecondary(this));
        searchEt.setSingleLine(true);
        searchEt.setCursorVisible(true);
        if (Build.VERSION.SDK_INT >= 29) {
            GradientDrawable cursor = new GradientDrawable();
            cursor.setShape(GradientDrawable.RECTANGLE);
            cursor.setSize(VortexGramOneUi.dp(this, 2), VortexGramOneUi.dp(this, 20));
            cursor.setColor(VortexGramOneUi.getAccentColor(this));
            searchEt.setTextCursorDrawable(cursor);
        }
        GradientDrawable searchBg = new GradientDrawable();
        searchBg.setColor(VortexGramOneUi.cardColor(this));
        searchBg.setCornerRadius(VortexGramOneUi.dpf(this, 22f));
        searchEt.setBackground(searchBg);
        searchEt.setPadding(
            VortexGramOneUi.dp(this, 18),
            VortexGramOneUi.dp(this, 10),
            VortexGramOneUi.dp(this, 18),
            VortexGramOneUi.dp(this, 10)
        );
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        );
        sLp.setMargins(VortexGramOneUi.dp(this, 14), 0, VortexGramOneUi.dp(this, 14), VortexGramOneUi.dp(this, 10));
        searchEt.setLayoutParams(sLp);
        searchEt.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (PAGE_HUB.equals(currentPage)) {
                    String q = s != null ? s.toString().trim() : "";
                    replaceHostView(q.isEmpty() ? buildHubView() : buildSearchResultsView(q), false, false);
                }
            }
            @Override public void afterTextChanged(Editable s) {}
        });
        root.addView(searchEt);

        pageHost = new FrameLayout(this);
        root.addView(pageHost, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // Restart required notification bar (shown after changing restart-sensitive settings)
        restartBar = buildRestartBar();
        restartBar.setVisibility(View.GONE);
        root.addView(restartBar);

        root.setLayoutDirection(VortexGramLocales.isRtl(this) ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        setContentView(root);
        VortexGramOneUi.applySystemBars(this);
    }

    @Override
    protected void onResume() {
        super.onResume();
        VortexGramPrefs.beginRawRead();
        try {
            VortexGramOneUi.applySystemBars(this);
        } finally {
            VortexGramPrefs.endRawRead();
        }
    }

    private LinearLayout buildRestartBar() {
        boolean dark = VortexGramOneUi.isDark(this);
        int accent = VortexGramOneUi.getAccentColor(this);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(
            VortexGramOneUi.dp(this, 16),
            VortexGramOneUi.dp(this, 12),
            VortexGramOneUi.dp(this, 12),
            VortexGramOneUi.dp(this, 12)
        );
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(dark ? 0xFF232230 : 0xFFEEEBF8);
        bg.setCornerRadius(VortexGramOneUi.dpf(this, 20f));
        bg.setStroke(Math.max(1, VortexGramOneUi.dp(this, 1)), dark ? 0xFF474363 : 0xFFD0C9EA);
        bar.setBackground(bg);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        );
        lp.setMargins(VortexGramOneUi.dp(this, 14), VortexGramOneUi.dp(this, 6), VortexGramOneUi.dp(this, 14), VortexGramOneUi.dp(this, 14));
        bar.setLayoutParams(lp);

        TextView msg = new TextView(this);
        msg.setText(VortexGramLocales.t(this, "restart_required_msg"));
        msg.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        msg.setTextColor(VortexGramOneUi.textPrimary(this));
        msg.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        msg.setPadding(0, 0, VortexGramOneUi.dp(this, 10), 0);
        bar.addView(msg);

        TextView btn = new TextView(this);
        btn.setText(VortexGramLocales.t(this, "btn_restart"));
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        btn.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        btn.setTextColor(dark ? 0xFF13111E : Color.WHITE);
        btn.setPadding(
            VortexGramOneUi.dp(this, 14),
            VortexGramOneUi.dp(this, 8),
            VortexGramOneUi.dp(this, 14),
            VortexGramOneUi.dp(this, 8)
        );
        GradientDrawable btnBg = new GradientDrawable();
        btnBg.setColor(accent);
        btnBg.setCornerRadius(VortexGramOneUi.dpf(this, 16f));
        btn.setBackground(btnBg);
        btn.setOnClickListener(v -> restartTelegram());
        bar.addView(btn);

        return bar;
    }

    private void markRestartNeeded() {
        if (!restartNeeded) {
            restartNeeded = true;
            restartBar.setVisibility(View.VISIBLE);
            restartBar.setAlpha(0f);
            restartBar.setTranslationY(VortexGramOneUi.dpf(this, 16f));
            restartBar.animate().alpha(1f).translationY(0f).setDuration(200).setInterpolator(new DecelerateInterpolator()).start();
        }
    }

    private void restartTelegram() {
        try {
            Intent launch = getPackageManager().getLaunchIntentForPackage(getPackageName());
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                startActivity(launch);
            }
            finishAffinity();
            Process.killProcess(Process.myPid());
        } catch (Throwable t) {
            VortexGramLogManager.e(this, "restartTelegram failed", t);
        }
    }

    private void hideKeyboard() {
        try {
            if (searchEt != null) searchEt.clearFocus();
            InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            View focus = getCurrentFocus();
            if (focus == null) focus = searchEt;
            if (imm != null && focus != null) {
                imm.hideSoftInputFromWindow(focus.getWindowToken(), 0);
            }
        } catch (Throwable ignored) {}
    }

    private void navigateBack() {
        if (openedFromSearch && !PAGE_HUB.equals(currentPage)) {
            openedFromSearch = false;
            showPage(PAGE_HUB, true, true);
        } else if (PAGE_AUTODL_WHITELIST.equals(currentPage) || PAGE_VIDEO_QUALITY.equals(currentPage) || PAGE_AUTOPAUSE_MEDIA.equals(currentPage)) {
            showPage(PAGE_MEDIA, true, true);
        } else if (PAGE_BOTTOM_BAR.equals(currentPage)) {
            showPage(PAGE_CHAT_LIST, true, true);
        } else if (PAGE_CLEANUP.equals(currentPage)) {
            showPage(PAGE_APPEARANCE, true, true);
        } else if (PAGE_SEND_CONFIRM.equals(currentPage) || PAGE_MESSAGE_MENU.equals(currentPage)) {
            showPage(PAGE_CHATS, true, true);
        } else if (!PAGE_HUB.equals(currentPage)) {
            showPage(PAGE_HUB, true, true);
        } else {
            finish();
        }
    }

    @Override
    public void onBackPressed() {
        if (openedFromSearch && !PAGE_HUB.equals(currentPage)) {
            openedFromSearch = false;
            showPage(PAGE_HUB, true, true);
        } else if (PAGE_AUTODL_WHITELIST.equals(currentPage) || PAGE_VIDEO_QUALITY.equals(currentPage) || PAGE_AUTOPAUSE_MEDIA.equals(currentPage)) {
            showPage(PAGE_MEDIA, true, true);
        } else if (PAGE_BOTTOM_BAR.equals(currentPage)) {
            showPage(PAGE_CHAT_LIST, true, true);
        } else if (PAGE_CLEANUP.equals(currentPage)) {
            showPage(PAGE_APPEARANCE, true, true);
        } else if (PAGE_SEND_CONFIRM.equals(currentPage) || PAGE_MESSAGE_MENU.equals(currentPage)) {
            showPage(PAGE_CHATS, true, true);
        } else if (!PAGE_HUB.equals(currentPage)) {
            showPage(PAGE_HUB, true, true);
        } else {
            super.onBackPressed();
        }
    }

    private void showPage(String page, boolean animate, boolean reverse) {
        showPage(page, animate, reverse, null);
    }

    private void showPage(String page, boolean animate, boolean reverse, final String highlightTitle) {
        VortexGramPrefs.beginRawRead();
        try {
            showPageInternal(page, animate, reverse, highlightTitle);
        } finally {
            VortexGramPrefs.endRawRead();
        }
    }

    private void showPageInternal(String page, boolean animate, boolean reverse, final String highlightTitle) {
        currentPage = page;
        updatePredictiveBackState();
        boolean isHub = PAGE_HUB.equals(page);
        if (isHub) {
            openedFromSearch = false;
        } else {
            hideKeyboard();
        }
        searchEt.setVisibility(isHub ? View.VISIBLE : View.GONE);

        View content;
        switch (page) {
            case PAGE_APPEARANCE:
                headerTitleTv.setText(VortexGramLocales.t(this, "sec_appearance"));
                content = buildAppearancePage();
                break;
            case PAGE_CHAT_LIST:
                headerTitleTv.setText(VortexGramLocales.t(this, "sec_chat_list"));
                content = buildChatListPage();
                break;
            case PAGE_BOTTOM_BAR:
                headerTitleTv.setText(VortexGramLocales.t(this, "cl_bottom_bar"));
                content = buildBottomBarPage();
                break;
            case PAGE_CHATS:
                headerTitleTv.setText(VortexGramLocales.t(this, "sec_chats"));
                content = buildChatsPage();
                break;
            case PAGE_MEDIA:
                headerTitleTv.setText(VortexGramLocales.t(this, "sec_media"));
                content = buildMediaPage();
                break;
            case PAGE_AUTODL_WHITELIST:
                headerTitleTv.setText(VortexGramLocales.t(this, "autodownload_whitelist"));
                content = buildAutoDownloadWhitelistPage();
                break;
            case PAGE_VIDEO_QUALITY:
                headerTitleTv.setText(VortexGramLocales.t(this, "default_video_quality"));
                content = buildVideoQualityPage();
                break;
            case PAGE_AUTOPAUSE_MEDIA:
                headerTitleTv.setText(VortexGramLocales.t(this, "autopause_media"));
                content = buildAutoPauseMediaPage();
                break;
            case PAGE_PRIVACY:
                headerTitleTv.setText(VortexGramLocales.t(this, "sec_privacy"));
                content = buildPrivacyPage();
                break;
            case PAGE_CLEANUP:
                headerTitleTv.setText(VortexGramLocales.t(this, "page_cleanup"));
                content = buildCleanupPage();
                break;
            case PAGE_SEND_CONFIRM:
                headerTitleTv.setText(VortexGramLocales.t(this, "page_send_confirm"));
                content = buildSendConfirmPage();
                break;
            case PAGE_MESSAGE_MENU:
                headerTitleTv.setText(VortexGramLocales.t(this, "page_message_menu"));
                content = buildMessageMenuPage();
                break;
            case PAGE_SYSTEM:
                headerTitleTv.setText(VortexGramLocales.t(this, "sec_system"));
                content = buildSystemPage();
                break;
            case PAGE_LOGS:
                headerTitleTv.setText(VortexGramLocales.t(this, "sec_logs"));
                content = buildLogsPage();
                break;
            case PAGE_HUB:
            default:
                headerTitleTv.setText(VortexGramLocales.t(this, "title_settings"));
                String q = searchEt.getText() != null ? searchEt.getText().toString().trim() : "";
                content = q.isEmpty() ? buildHubView() : buildSearchResultsView(q);
                break;
        }
        replaceHostView(content, animate, reverse);
        if (highlightTitle != null && !highlightTitle.isEmpty() && content instanceof ScrollView) {
            scrollToAndHighlightRow((ScrollView) content, highlightTitle);
        }
    }

    private void scrollToAndHighlightRow(final ScrollView scroll, final String targetTitle) {
        final String needle = targetTitle.trim();
        if (needle.isEmpty()) return;
        scroll.postDelayed(() -> {
            try {
                View targetRow = findSettingRowByTitle(scroll, needle);
                if (targetRow == null) return;
                int top = 0;
                View cur = targetRow;
                while (cur != null && cur != scroll) {
                    top += cur.getTop();
                    Object parent = cur.getParent();
                    cur = (parent instanceof View) ? (View) parent : null;
                }
                int desiredY = Math.max(0, top - Math.max(0, (scroll.getHeight() - targetRow.getHeight()) / 3));
                scroll.smoothScrollTo(0, desiredY);
                final Drawable origBg = targetRow.getBackground();
                final int accentRgb = VortexGramOneUi.getAccentColor(this) & 0x00FFFFFF;
                final GradientDrawable hl = new GradientDrawable();
                hl.setColor(accentRgb | 0x38000000);
                hl.setCornerRadius(VortexGramOneUi.dpf(this, 16f));
                targetRow.setBackground(hl);
                targetRow.postDelayed(() -> {
                    try {
                        ValueAnimator anim = ValueAnimator.ofInt(0x38, 0x00);
                        anim.setDuration(550L);
                        anim.setInterpolator(new DecelerateInterpolator());
                        anim.addUpdateListener(a -> {
                            int alpha = ((Integer) a.getAnimatedValue()).intValue();
                            hl.setColor(accentRgb | (alpha << 24));
                        });
                        anim.addListener(new AnimatorListenerAdapter() {
                            @Override
                            public void onAnimationEnd(Animator animation) {
                                try {
                                    targetRow.setBackground(origBg);
                                } catch (Throwable ignored) {}
                            }
                        });
                        anim.start();
                    } catch (Throwable ignored) {
                        try { targetRow.setBackground(origBg); } catch (Throwable ignored2) {}
                    }
                }, 700L);
            } catch (Throwable ignored) {}
        }, 120L);
    }

    private View findSettingRowByTitle(View root, String needle) {
        if (!(root instanceof ViewGroup)) return null;
        ViewGroup vg = (ViewGroup) root;
        for (int i = 0; i < vg.getChildCount(); i++) {
            View child = vg.getChildAt(i);
            if (child instanceof TextView) {
                CharSequence cs = ((TextView) child).getText();
                if (cs != null) {
                    String s = cs.toString().trim();
                    if (s.equals(needle) || s.startsWith(needle)) {
                        // Walk up to the direct row child inside the GradientDrawable card container
                        View row = child;
                        while (row.getParent() instanceof View) {
                            View p = (View) row.getParent();
                            if (p instanceof LinearLayout
                                    && p.getBackground() instanceof GradientDrawable
                                    && ((LinearLayout) p).getOrientation() == LinearLayout.VERTICAL
                                    && p.getParent() instanceof LinearLayout) {
                                return row;
                            }
                            row = p;
                        }
                        return child;
                    }
                }
            } else if (child instanceof ViewGroup) {
                View found = findSettingRowByTitle(child, needle);
                if (found != null) return found;
            }
        }
        return null;
    }

    private String getSearchPageLabel(String page) {
        if (PAGE_APPEARANCE.equals(page)) return VortexGramLocales.t(this, "sec_appearance");
        if (PAGE_CHAT_LIST.equals(page)) return VortexGramLocales.t(this, "sec_chat_list");
        if (PAGE_BOTTOM_BAR.equals(page)) return VortexGramLocales.t(this, "cl_bottom_bar");
        if (PAGE_CHATS.equals(page)) return VortexGramLocales.t(this, "sec_chats");
        if (PAGE_MEDIA.equals(page)) return VortexGramLocales.t(this, "sec_media");
        if (PAGE_AUTODL_WHITELIST.equals(page)) return VortexGramLocales.t(this, "autodownload_whitelist");
        if (PAGE_VIDEO_QUALITY.equals(page)) return VortexGramLocales.t(this, "default_video_quality");
        if (PAGE_AUTOPAUSE_MEDIA.equals(page)) return VortexGramLocales.t(this, "autopause_media");
        if (PAGE_PRIVACY.equals(page)) return VortexGramLocales.t(this, "sec_privacy");
        if (PAGE_CLEANUP.equals(page)) return VortexGramLocales.t(this, "page_cleanup");
        if (PAGE_SEND_CONFIRM.equals(page)) return VortexGramLocales.t(this, "page_send_confirm");
        if (PAGE_MESSAGE_MENU.equals(page)) return VortexGramLocales.t(this, "page_message_menu");
        if (PAGE_SYSTEM.equals(page)) return VortexGramLocales.t(this, "sec_system");
        if (PAGE_LOGS.equals(page)) return VortexGramLocales.t(this, "sec_logs");
        return null;
    }

    private void replaceHostView(View next, boolean animate, boolean reverse) {
        final View prev = pageHost.getChildCount() > 0 ? pageHost.getChildAt(0) : null;
        pageHost.addView(next, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ));

        if (!animate || prev == null) {
            if (prev != null) pageHost.removeView(prev);
            return;
        }

        float dist = VortexGramOneUi.dpf(this, 42f) * (reverse ? -1f : 1f);
        next.setAlpha(0f);
        next.setTranslationX(dist);
        next.animate()
            .alpha(1f)
            .translationX(0f)
            .setDuration(230)
            .setInterpolator(new DecelerateInterpolator(1.6f))
            .start();

        prev.animate()
            .alpha(0f)
            .translationX(-dist * 0.6f)
            .setDuration(190)
            .setInterpolator(new DecelerateInterpolator(1.4f))
            .withEndAction(() -> pageHost.removeView(prev))
            .start();
    }

    private ScrollView wrapScroll(LinearLayout inner) {
        ScrollView sv = new ScrollView(this);
        sv.addView(inner);
        return sv;
    }

    private View buildHubView() {
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(0, VortexGramOneUi.dp(this, 4), 0, VortexGramOneUi.dp(this, 24));

        // Card 1: Main feature categories
        LinearLayout featuresCard = VortexGramOneUi.createCard(this);
        featuresCard.addView(VortexGramOneUi.createNavRow(
            this, VortexGramOneUi.ICON_INTERFACE, 0xFF7C4DFF,
            VortexGramLocales.t(this, "sec_appearance"),
            VortexGramLocales.t(this, "sec_appearance_sub"),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_CORE_SETTINGS)
                || VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_READABILITY)
                || VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_AMOLED)
                || VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_MATERIAL_YOU_092)
                || VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_SYSTEM_FONT_139)
                || VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_WAVE2_B6_APPEARANCE)
                || VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_STICKERS_STAGE4)
                || VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_QOL_PACK1_063)
                || VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_ICONS_068)
                || VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_CLEANUP_PACK)
                || VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_PRIVACY_CLEAN)
                || VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_STORIES_PRO_138)
                || (VortexGramHooks.isLocalPremiumPatched() && (VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_LOCAL_PREMIUM) || VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_TRANSLATE_OWN)))
                || hasAutoDotForSection(this, PAGE_APPEARANCE),
            v -> showPage(PAGE_APPEARANCE, true, false)
        ));
        featuresCard.addView(VortexGramOneUi.createDivider(this));
        featuresCard.addView(VortexGramOneUi.createNavRow(
            this, VortexGramOneUi.ICON_CHAT_LIST, 0xFF00BCD4,
            VortexGramLocales.t(this, "sec_chat_list"),
            VortexGramLocales.t(this, "sec_chat_list_sub"),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_WAVE2_B3_CHATS)
                || VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_WAVE2_B4_CHATS)
                || VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_MESSAGE_MENU_STAGE2)
                || VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_ONEUI_FOLDER_CHIP_089)
                || VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_FORUM_VIEW_141)
                || (VortexGramChatList.isChatListPatched() && (VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_CHAT_LIST_PRO_090) || VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_CHAT_LIST_FOLDERS_091) || VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_CHAT_LIST_STAGE53_129) || VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_BOTTOM_BAR_REORDER_134) || VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_STORIES_PRO_138)))
                || hasAutoDotForSection(this, PAGE_CHAT_LIST),
            v -> showPage(PAGE_CHAT_LIST, true, false)
        ));
        featuresCard.addView(VortexGramOneUi.createDivider(this));
        featuresCard.addView(VortexGramOneUi.createNavRow(
            this, VortexGramOneUi.ICON_CHATS, 0xFF00A8E8,
            VortexGramLocales.t(this, "sec_chats"),
            VortexGramLocales.t(this, "sec_chats_sub"),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_CHAT_ERGONOMICS)
                || VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_SWIPE_NEXT)
                || VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_FORWARD_NO_AUTHOR)
                || VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_WAVE2_CHATS)
                || VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_WAVE2_B2_CHATS)
                || VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_WAVE2_B5_CHATS)
                || VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_SEND_CONFIRM)
                || VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_QUICK_SHARE)
                || VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_EXTENDED_SHARE)
                || VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_COLLAPSE_LONG_POSTS)
                || VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_MESSAGE_MENU_STAGE2)
                || VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_MESSAGE_MENU_STAGE3)
                || VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_CHANNEL_BLOCKED_141)
                || (VortexGramHooks.isExtendedMessageActionsPatched() && VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_MESSAGE_MENU_STAGE1))
                || hasAutoDotForSection(this, PAGE_CHATS),
            v -> showPage(PAGE_CHATS, true, false)
        ));
        if (VortexGramMediaTools.isMediaEnhancerPatched()) {
            featuresCard.addView(VortexGramOneUi.createDivider(this));
            featuresCard.addView(VortexGramOneUi.createNavRow(
                this, VortexGramOneUi.ICON_MEDIA, 0xFFE91E63,
                VortexGramLocales.t(this, "sec_media"),
                VortexGramLocales.t(this, "sec_media_sub"),
                VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_MEDIA_BLOCK3)
                    || VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_WAVE2_MEDIA)
                    || VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_WAVE2_B3_MEDIA)
                    || VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_VIDEO_QUALITY)
                    || VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_QOL_PACK1_063)
                    || VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_MEDIA_ENHANCER_064)
                    || VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_MEDIA_STAGE3_066)
                    || VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_MEDIA_STAGE32_067)
                    || VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_ROUND_VIDEO_140)
                    || VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_FAST_UPLOAD_142)
                    || hasAutoDotForSection(this, PAGE_MEDIA),
                v -> showPage(PAGE_MEDIA, true, false)
            ));
        }
        featuresCard.addView(VortexGramOneUi.createDivider(this));
        featuresCard.addView(VortexGramOneUi.createNavRow(
            this, VortexGramOneUi.ICON_PRIVACY, 0xFF00A884,
            VortexGramLocales.t(this, "sec_privacy"),
            VortexGramLocales.t(this, "sec_privacy_sub"),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_PRIVACY_CLEAN)
                || VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_CHAT_ERGONOMICS)
                || VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_WAVE2_PRIVACY)
                || VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_WAVE2_B2_PRIVACY)
                || VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_WAVE2_B5_PRIVACY)
                || VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_ROUND_VIDEO_140)
                || (VortexGramHooks.isRestrictionsPatched() && (VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_RESTRICTIONS_PATCH) || VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_ANTI_DELETE)))
                || hasAutoDotForSection(this, PAGE_PRIVACY),
            v -> showPage(PAGE_PRIVACY, true, false)
        ));
        body.addView(featuresCard);

        // Card 2: Backup, system & diagnostics
        LinearLayout systemCard = VortexGramOneUi.createCard(this);
        systemCard.addView(VortexGramOneUi.createNavRow(
            this, VortexGramOneUi.ICON_UPDATES, 0xFF2196F3,
            VortexGramLocales.t(this, "sec_system"),
            VortexGramLocales.t(this, "sec_system_sub"),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_MENU_BACKUP_062)
                || VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_DISABLE_UPDATES)
                || VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_IN_APP_CODES)
                || hasAutoDotForSection(this, PAGE_SYSTEM),
            v -> showPage(PAGE_SYSTEM, true, false)
        ));
        systemCard.addView(VortexGramOneUi.createDivider(this));
        systemCard.addView(VortexGramOneUi.createNavRow(
            this, VortexGramOneUi.ICON_LOGS, 0xFFFF9800,
            VortexGramLocales.t(this, "sec_logs"),
            VortexGramLocales.t(this, "sec_logs_sub"),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_DIAGNOSTIC_LOGS)
                || VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_SAFE_MODE_142)
                || hasAutoDotForSection(this, PAGE_LOGS),
            v -> showPage(PAGE_LOGS, true, false)
        ));
        body.addView(systemCard);

        // Card 3: About
        LinearLayout aboutCard = VortexGramOneUi.createCard(this);
        aboutCard.addView(VortexGramOneUi.createNavRow(
            this, VortexGramOneUi.ICON_ABOUT, VortexGramOneUi.getAccentColor(this),
            VortexGramLocales.t(this, "about_title"),
            "v" + VortexGramPrefs.getBuildVersion(this) + " \u00B7 " + VortexGramLocales.t(this, "about_sub"),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_ABOUT_UPDATER),
            v -> startActivity(new Intent(this, VortexGramAboutActivity.class))
        ));
        body.addView(aboutCard);

        return wrapScroll(body);
    }

    private View buildIconRowTitle(String titleText, boolean showNewDot) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(
            VortexGramOneUi.dp(this, 18),
            VortexGramOneUi.dp(this, 14),
            VortexGramOneUi.dp(this, 18),
            VortexGramOneUi.dp(this, 8)
        );
        TextView tv = new TextView(this);
        tv.setText(titleText);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tv.setTextColor(VortexGramOneUi.textPrimary(this));
        row.addView(tv);
        if (showNewDot) {
            View dot = new View(this);
            int d = VortexGramOneUi.dp(this, 7);
            GradientDrawable gd = new GradientDrawable();
            gd.setShape(GradientDrawable.OVAL);
            gd.setColor(0xFF00A884);
            dot.setBackground(gd);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(d, d);
            lp.leftMargin = VortexGramOneUi.dp(this, 7);
            row.addView(dot, lp);
        }
        return row;
    }

    private View buildAppIconPickerRow() {
        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        boolean isNew = VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_ICONS_068);
        container.addView(buildIconRowTitle(VortexGramLocales.t(this, "app_icon"), isNew));

        HorizontalScrollView hsv = new HorizontalScrollView(this);
        hsv.setHorizontalScrollBarEnabled(false);
        LinearLayout strip = new LinearLayout(this);
        strip.setOrientation(LinearLayout.HORIZONTAL);
        strip.setPadding(
            VortexGramOneUi.dp(this, 12),
            VortexGramOneUi.dp(this, 4),
            VortexGramOneUi.dp(this, 12),
            VortexGramOneUi.dp(this, 14)
        );
        hsv.addView(strip);
        container.addView(hsv);

        final VortexGramIcons.AppIconSpec[] specs = VortexGramIcons.APP_ICONS;
        final FrameLayout[] boxes = new FrameLayout[specs.length];
        final TextView[] labels = new TextView[specs.length];
        final String[] selectedKey = new String[] { VortexGramIcons.getActiveAppIconKey(this) };

        final Runnable refreshSelection = () -> {
            int normalStroke = VortexGramOneUi.isDark(this) ? 0x26FFFFFF : 0x22000000;
            int boxBg = VortexGramOneUi.isDark(this) ? 0x14FFFFFF : 0x0A000000;
            int primaryColor = VortexGramOneUi.textPrimary(this);
            for (int i = 0; i < specs.length; i++) {
                boolean active = specs[i].key.equals(selectedKey[0]);
                GradientDrawable bg = new GradientDrawable();
                bg.setShape(GradientDrawable.RECTANGLE);
                bg.setCornerRadius(VortexGramOneUi.dp(this, 18));
                bg.setColor(boxBg);
                int accent = VortexGramOneUi.getAccentColor(this);
                bg.setStroke(VortexGramOneUi.dp(this, active ? 2 : 1), active ? accent : normalStroke);
                boxes[i].setBackground(bg);
                labels[i].setTextColor(active ? accent : primaryColor);
                labels[i].setTypeface(active ? Typeface.create("sans-serif-medium", Typeface.BOLD) : Typeface.DEFAULT);
            }
        };

        int boxSize = VortexGramOneUi.dp(this, 58);
        int imgSize = VortexGramOneUi.dp(this, 46);
        int colW = VortexGramOneUi.dp(this, 68);
        int colMargin = VortexGramOneUi.dp(this, 3);

        for (int i = 0; i < specs.length; i++) {
            final VortexGramIcons.AppIconSpec spec = specs[i];
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setGravity(Gravity.CENTER_HORIZONTAL);
            LinearLayout.LayoutParams colLp = new LinearLayout.LayoutParams(colW, ViewGroup.LayoutParams.WRAP_CONTENT);
            colLp.setMargins(colMargin, 0, colMargin, 0);

            FrameLayout box = new FrameLayout(this);
            LinearLayout.LayoutParams boxLp = new LinearLayout.LayoutParams(boxSize, boxSize);
            ImageView iv = new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            iv.setImageDrawable(VortexGramIcons.loadAppIconPreview(this, spec));
            FrameLayout.LayoutParams imgLp = new FrameLayout.LayoutParams(imgSize, imgSize, Gravity.CENTER);
            box.addView(iv, imgLp);

            TextView lbl = new TextView(this);
            lbl.setText(VortexGramLocales.t(this, spec.labelKey));
            lbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            lbl.setSingleLine(true);
            lbl.setEllipsize(TextUtils.TruncateAt.END);
            lbl.setGravity(Gravity.CENTER_HORIZONTAL);
            LinearLayout.LayoutParams lblLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            );
            lblLp.topMargin = VortexGramOneUi.dp(this, 5);

            col.addView(box, boxLp);
            col.addView(lbl, lblLp);

            boxes[i] = box;
            labels[i] = lbl;

            col.setOnClickListener(v -> {
                if (spec.key.equals(selectedKey[0])) return;
                showAppIconConfirmDialog(spec, () -> {
                    if (VortexGramIcons.applyAppIcon(this, spec.key)) {
                        selectedKey[0] = spec.key;
                        refreshSelection.run();
                    }
                });
            });
            strip.addView(col, colLp);
        }

        refreshSelection.run();
        return container;
    }

    private void showAppIconConfirmDialog(VortexGramIcons.AppIconSpec spec, Runnable onConfirm) {
        final android.app.Dialog dialog = new android.app.Dialog(this);
        dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);

        final boolean dark = VortexGramOneUi.isDark(this);
        final int accent = VortexGramOneUi.getAccentColor(this);
        final double lum = (0.299 * ((accent >> 16) & 0xFF)
            + 0.587 * ((accent >> 8) & 0xFF)
            + 0.114 * (accent & 0xFF)) / 255.0;
        final int applyTextColor = lum > 0.60 ? 0xFF111114 : 0xFFFFFFFF;
        final int applyRippleColor = lum > 0.60 ? 0x26000000 : 0x33FFFFFF;

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        int padH = VortexGramOneUi.dp(this, 24);
        int padV = VortexGramOneUi.dp(this, 22);
        card.setPadding(padH, padV, padH, padV);

        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setColor(VortexGramOneUi.cardColor(this));
        cardBg.setCornerRadius(VortexGramOneUi.dpf(this, 26f));
        cardBg.setStroke(VortexGramOneUi.dp(this, 1), VortexGramOneUi.dividerColor(this));
        card.setBackground(cardBg);

        // Selected icon 56dp preview badge
        int boxSize = VortexGramOneUi.dp(this, 68);
        int imgSize = VortexGramOneUi.dp(this, 56);
        FrameLayout iconBox = new FrameLayout(this);
        GradientDrawable boxBg = new GradientDrawable();
        boxBg.setColor(dark ? 0xFF232328 : 0xFFF2F3F5);
        boxBg.setCornerRadius(VortexGramOneUi.dpf(this, 20f));
        boxBg.setStroke(VortexGramOneUi.dp(this, 2), accent);
        iconBox.setBackground(boxBg);
        ImageView previewIv = new ImageView(this);
        previewIv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        previewIv.setImageDrawable(VortexGramIcons.loadAppIconPreview(this, spec));
        iconBox.addView(previewIv, new FrameLayout.LayoutParams(imgSize, imgSize, Gravity.CENTER));
        LinearLayout.LayoutParams iconBoxLp = new LinearLayout.LayoutParams(boxSize, boxSize);
        iconBoxLp.bottomMargin = VortexGramOneUi.dp(this, 8);
        card.addView(iconBox, iconBoxLp);

        // Icon name label
        TextView nameTv = new TextView(this);
        nameTv.setText(VortexGramLocales.t(this, spec.labelKey));
        nameTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        nameTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        nameTv.setTextColor(accent);
        nameTv.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams nameLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        );
        nameLp.bottomMargin = VortexGramOneUi.dp(this, 10);
        card.addView(nameTv, nameLp);

        // Title
        TextView titleTv = new TextView(this);
        titleTv.setText(VortexGramLocales.t(this, "app_icon_restart_title"));
        titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18.5f);
        titleTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        titleTv.setTextColor(VortexGramOneUi.textPrimary(this));
        titleTv.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        );
        titleLp.bottomMargin = VortexGramOneUi.dp(this, 8);
        card.addView(titleTv, titleLp);

        // Subtitle
        TextView msgTv = new TextView(this);
        msgTv.setText(VortexGramLocales.t(this, "app_icon_restart_msg"));
        msgTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        msgTv.setTextColor(VortexGramOneUi.textSecondary(this));
        msgTv.setGravity(Gravity.CENTER);
        msgTv.setLineSpacing(0f, 1.25f);
        LinearLayout.LayoutParams msgLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        );
        msgLp.bottomMargin = VortexGramOneUi.dp(this, 20);
        card.addView(msgTv, msgLp);

        // Symmetrical side-by-side buttons with Material You / Telegram Blue accent
        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setGravity(Gravity.CENTER);
        int btnHeight = VortexGramOneUi.dp(this, 44);
        int btnGap = VortexGramOneUi.dp(this, 10);

        TextView cancelBtn = new TextView(this);
        cancelBtn.setText(VortexGramLocales.t(this, "app_icon_restart_cancel"));
        cancelBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        cancelBtn.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        cancelBtn.setTextColor(VortexGramOneUi.textPrimary(this));
        cancelBtn.setGravity(Gravity.CENTER);
        cancelBtn.setSingleLine(true);
        cancelBtn.setEllipsize(TextUtils.TruncateAt.END);
        GradientDrawable cancelBg = new GradientDrawable();
        cancelBg.setColor(dark ? 0xFF2A2A2F : 0xFFEAECEF);
        cancelBg.setCornerRadius(VortexGramOneUi.dpf(this, 22f));
        cancelBtn.setBackground(new android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(VortexGramOneUi.rippleColor(this)),
            cancelBg,
            null
        ));
        cancelBtn.setOnClickListener(v -> dialog.dismiss());
        LinearLayout.LayoutParams cancelLp = new LinearLayout.LayoutParams(0, btnHeight, 1f);
        cancelLp.rightMargin = btnGap / 2;
        btnRow.addView(cancelBtn, cancelLp);

        TextView applyBtn = new TextView(this);
        applyBtn.setText(VortexGramLocales.t(this, "app_icon_restart_btn"));
        applyBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        applyBtn.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        applyBtn.setTextColor(applyTextColor);
        applyBtn.setGravity(Gravity.CENTER);
        applyBtn.setSingleLine(true);
        applyBtn.setEllipsize(TextUtils.TruncateAt.END);
        GradientDrawable applyBg = new GradientDrawable();
        applyBg.setColor(accent);
        applyBg.setCornerRadius(VortexGramOneUi.dpf(this, 22f));
        applyBtn.setBackground(new android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(applyRippleColor),
            applyBg,
            null
        ));
        applyBtn.setOnClickListener(v -> {
            dialog.dismiss();
            if (onConfirm != null) onConfirm.run();
        });
        LinearLayout.LayoutParams applyLp = new LinearLayout.LayoutParams(0, btnHeight, 1f);
        applyLp.leftMargin = btnGap / 2;
        btnRow.addView(applyBtn, applyLp);

        card.addView(btnRow, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ));

        dialog.setContentView(card);
        android.view.Window w = dialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT));
            int maxW = Math.min(
                (int) (getResources().getDisplayMetrics().widthPixels * 0.88f),
                VortexGramOneUi.dp(this, 360)
            );
            w.setLayout(maxW, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        dialog.show();
    }

    private View buildNotifIconPickerRow() {
        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        boolean isNew = VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_ICONS_068);
        container.addView(buildIconRowTitle(VortexGramLocales.t(this, "notif_icon"), isNew));

        HorizontalScrollView hsv = new HorizontalScrollView(this);
        hsv.setHorizontalScrollBarEnabled(false);
        LinearLayout strip = new LinearLayout(this);
        strip.setOrientation(LinearLayout.HORIZONTAL);
        strip.setPadding(
            VortexGramOneUi.dp(this, 12),
            VortexGramOneUi.dp(this, 4),
            VortexGramOneUi.dp(this, 12),
            VortexGramOneUi.dp(this, 16)
        );
        hsv.addView(strip);
        container.addView(hsv);

        final VortexGramIcons.NotifIconSpec[] specs = VortexGramIcons.NOTIF_ICONS;
        final FrameLayout[] boxes = new FrameLayout[specs.length];
        final String[] selectedKey = new String[] { VortexGramPrefs.getNotifIcon(this) };

        final Runnable refreshSelection = () -> {
            for (int i = 0; i < specs.length; i++) {
                boolean active = specs[i].key.equals(selectedKey[0]);
                GradientDrawable bg = new GradientDrawable();
                bg.setShape(GradientDrawable.RECTANGLE);
                bg.setCornerRadius(VortexGramOneUi.dp(this, 16));
                bg.setColor(0xFF141416);
                bg.setStroke(VortexGramOneUi.dp(this, active ? 2 : 1), active ? VortexGramOneUi.getAccentColor(this) : 0x33FFFFFF);
                boxes[i].setBackground(bg);
            }
        };

        int boxSize = VortexGramOneUi.dp(this, 52);
        int imgSize = VortexGramOneUi.dp(this, 30);
        int margin = VortexGramOneUi.dp(this, 5);

        for (int i = 0; i < specs.length; i++) {
            final VortexGramIcons.NotifIconSpec spec = specs[i];
            FrameLayout box = new FrameLayout(this);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(boxSize, boxSize);
            lp.setMargins(margin, 0, margin, 0);

            ImageView iv = new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            iv.setImageDrawable(VortexGramIcons.loadNotifIconPreview(this, spec));
            FrameLayout.LayoutParams imgLp = new FrameLayout.LayoutParams(imgSize, imgSize, Gravity.CENTER);
            box.addView(iv, imgLp);

            boxes[i] = box;
            box.setOnClickListener(v -> {
                VortexGramPrefs.setNotifIcon(this, spec.key);
                VortexGramLogManager.i(this, "notif_icon=" + spec.key);
                selectedKey[0] = spec.key;
                refreshSelection.run();
            });
            strip.addView(box, lp);
        }

        refreshSelection.run();
        return container;
    }

    private View buildAppearancePage() {
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(0, 0, 0, VortexGramOneUi.dp(this, 24));
        if (VortexGramPrefs.isSafeModeActive()) {
            LinearLayout safeBanner = VortexGramOneUi.createCard(this);
            safeBanner.addView(VortexGramOneUi.createActionRow(
                this,
                VortexGramLocales.t(this, "safe_mode_active_title"),
                VortexGramLocales.t(this, "safe_mode_active_sub"),
                false,
                v -> restartTelegram()
            ));
            body.addView(safeBanner);
        }

        body.addView(VortexGramOneUi.createSectionHeader(this, VortexGramLocales.t(this, "grp_icons")));
        LinearLayout iconsCard = VortexGramOneUi.createCard(this);
        iconsCard.addView(buildAppIconPickerRow());
        iconsCard.addView(VortexGramOneUi.createDivider(this));
        iconsCard.addView(buildNotifIconPickerRow());
        body.addView(iconsCard);

        body.addView(VortexGramOneUi.createSectionHeader(this, VortexGramLocales.t(this, "grp_visual")));
        LinearLayout visualCard = VortexGramOneUi.createCard(this);
        String monetSub = VortexGramMonet.isSystemMonetActive(this)
            ? VortexGramLocales.t(this, "material_you_sub")
            : VortexGramLocales.t(this, "material_you_sub_inactive");
        visualCard.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "material_you"),
            monetSub,
            VortexGramPrefs.isMaterialYou(this),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_MATERIAL_YOU_092),
            checked -> {
                VortexGramPrefs.setMaterialYou(this, checked);
                VortexGramMonet.invalidate();
                VortexGramLogManager.i(this, "material_you=" + checked + " monet_sys=" + VortexGramMonet.isSystemMonetActive(this));
                markRestartNeeded();
            }
        ));
        visualCard.addView(VortexGramOneUi.createDivider(this));
        visualCard.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "amoled_black"),
            VortexGramLocales.t(this, "amoled_black_sub"),
            VortexGramPrefs.isAmoledBlack(this),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_AMOLED),
            checked -> {
                VortexGramPrefs.setAmoledBlack(this, checked);
                VortexGramMonet.invalidate();
                VortexGramLogManager.i(this, "amoled=" + checked);
                markRestartNeeded();
            }
        ));
        visualCard.addView(VortexGramOneUi.createDivider(this));
        visualCard.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "use_system_font"),
            VortexGramLocales.t(this, "use_system_font_sub"),
            VortexGramPrefs.isUseSystemFont(this),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_SYSTEM_FONT_139),
            checked -> {
                VortexGramPrefs.setUseSystemFont(this, checked);
                VortexGramLogManager.i(this, "use_system_font=" + checked);
                markRestartNeeded();
            }
        ));
        visualCard.addView(VortexGramOneUi.createDivider(this));
        visualCard.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "exact_counters"),
            VortexGramLocales.t(this, "exact_counters_sub"),
            VortexGramPrefs.isExactCounters(this),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_READABILITY),
            checked -> {
                VortexGramPrefs.setExactCounters(this, checked);
                VortexGramLogManager.i(this, "exact_counters=" + checked);
                markRestartNeeded();
            }
        ));
        visualCard.addView(VortexGramOneUi.createDivider(this));
        visualCard.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "show_seconds"),
            VortexGramLocales.t(this, "show_seconds_sub"),
            VortexGramPrefs.isShowSeconds(this),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_READABILITY),
            checked -> {
                VortexGramPrefs.setShowSeconds(this, checked);
                VortexGramLogManager.i(this, "show_seconds=" + checked);
            }
        ));
        visualCard.addView(VortexGramOneUi.createDivider(this));
        visualCard.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "floating_date_full"),
            VortexGramLocales.t(this, "floating_date_full_sub"),
            VortexGramPrefs.isFloatingDateFull(this),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_QOL_PACK1_063),
            checked -> {
                VortexGramPrefs.setFloatingDateFull(this, checked);
                VortexGramLogManager.i(this, "floating_date_full=" + checked);
            }
        ));
        visualCard.addView(VortexGramOneUi.createDivider(this));
        visualCard.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "show_peer_id"),
            VortexGramLocales.t(this, "show_peer_id_sub"),
            VortexGramPrefs.isShowPeerId(this),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_WAVE2_B6_APPEARANCE),
            checked -> {
                VortexGramPrefs.setShowPeerId(this, checked);
                VortexGramLogManager.i(this, "show_peer_id=" + checked);
            }
        ));
        visualCard.addView(VortexGramOneUi.createDivider(this));
        visualCard.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "show_dc_in_profile"),
            VortexGramLocales.t(this, "show_dc_in_profile_sub"),
            VortexGramPrefs.isShowDcInProfile(this),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_QOL_PACK1_063),
            checked -> {
                VortexGramPrefs.setShowDcInProfile(this, checked);
                VortexGramLogManager.i(this, "show_dc_in_profile=" + checked);
            }
        ));
        if (VortexGramHooks.isLocalPremiumPatched()) {
            visualCard.addView(VortexGramOneUi.createDivider(this));
            visualCard.addView(VortexGramOneUi.createSwitchRow(
                this,
                VortexGramLocales.t(this, "local_premium"),
                VortexGramLocales.t(this, "local_premium_sub"),
                VortexGramPrefs.isLocalPremium(this),
                VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_LOCAL_PREMIUM),
                checked -> {
                    VortexGramPrefs.setLocalPremium(this, checked);
                    VortexGramLogManager.i(this, "local_premium=" + checked);
                    markRestartNeeded();
                }
            ));
            visualCard.addView(VortexGramOneUi.createDivider(this));
            visualCard.addView(VortexGramOneUi.createSwitchRow(
                this,
                VortexGramLocales.t(this, "translate_own_messages"),
                VortexGramLocales.t(this, "translate_own_messages_sub"),
                VortexGramPrefs.isTranslateOwnMessages(this),
                VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_TRANSLATE_OWN),
                checked -> {
                    VortexGramPrefs.setTranslateOwnMessages(this, checked);
                    VortexGramLogManager.i(this, "translate_own_messages=" + checked);
                }
            ));
        }
        body.addView(visualCard);

        body.addView(VortexGramOneUi.createSectionHeader(this, VortexGramLocales.t(this, "grp_stickers")));
        LinearLayout stickersCard = VortexGramOneUi.createCard(this);
        boolean isStickersNew = VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_STICKERS_STAGE4);
        stickersCard.addView(VortexGramOneUi.createSliderRow(
            this,
            VortexGramLocales.t(this, "sticker_size"),
            50, 150, 5,
            VortexGramPrefs.getStickerSize(this),
            "%",
            isStickersNew,
            val -> {
                VortexGramPrefs.setStickerSize(this, val);
                VortexGramLogManager.i(this, "sticker_size=" + val + "%");
            }
        ));
        stickersCard.addView(VortexGramOneUi.createDivider(this));
        stickersCard.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "hide_time_on_stickers"),
            VortexGramLocales.t(this, "hide_time_on_stickers_sub"),
            VortexGramPrefs.isHideTimeOnStickersEnabled(this),
            isStickersNew,
            checked -> {
                VortexGramPrefs.setHideTimeOnStickersEnabled(this, checked);
                VortexGramLogManager.i(this, "hide_time_on_stickers=" + checked);
            }
        ));
        body.addView(stickersCard);

        body.addView(VortexGramOneUi.createSectionHeader(this, VortexGramLocales.t(this, "grp_cleanup_ui")));
        LinearLayout cleanupUiCard = VortexGramOneUi.createCard(this);
        int cleanupCount = VortexGramPrefs.getActiveCleanupCount(this);
        String cleanupSub = VortexGramLocales.t(this, "cleanup_active_count")
            .replace("%d", Integer.toString(cleanupCount));
        cleanupUiCard.addView(VortexGramOneUi.createSubNavRow(
            this,
            VortexGramLocales.t(this, "page_cleanup"),
            cleanupSub,
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_CLEANUP_PACK),
            v -> showPage(PAGE_CLEANUP, true, false)
        ));
        cleanupUiCard.addView(VortexGramOneUi.createDivider(this));
        cleanupUiCard.addView(VortexGramOneUi.createActionRow(
            this,
            VortexGramLocales.t(this, "hide_stories"),
            getStoriesModeLabel(),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_STORIES_PRO_138),
            v -> showStoriesModeDialog()
        ));
        cleanupUiCard.addView(VortexGramOneUi.createDivider(this));
        cleanupUiCard.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "hide_upsells"),
            VortexGramLocales.t(this, "hide_upsells_sub"),
            VortexGramPrefs.isHideUpsells(this),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_PRIVACY_CLEAN),
            checked -> {
                VortexGramPrefs.setHideUpsells(this, checked);
                VortexGramLogManager.i(this, "hide_upsells=" + checked);
                markRestartNeeded();
            }
        ));
        body.addView(cleanupUiCard);

        body.addView(VortexGramOneUi.createSectionHeader(this, VortexGramLocales.t(this, "grp_highlights")));
        LinearLayout dotsCard = VortexGramOneUi.createCard(this);
        dotsCard.addView(VortexGramOneUi.createSliderRow(
            this,
            VortexGramLocales.t(this, "highlight_days"),
            1, 30,
            VortexGramPrefs.getHighlightDays(this),
            VortexGramLocales.t(this, "highlight_days_unit"),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_CORE_SETTINGS),
            value -> VortexGramPrefs.setHighlightDays(this, value)
        ));
        dotsCard.addView(VortexGramOneUi.createDivider(this));
        dotsCard.addView(VortexGramOneUi.createActionRow(
            this,
            VortexGramLocales.t(this, "mark_all_viewed"),
            VortexGramLocales.t(this, "mark_all_viewed_sub"),
            false,
            v -> {
                VortexGramPrefs.markAllFeaturesViewed(this);
                Toast.makeText(this, VortexGramLocales.t(this, "mark_all_viewed_done"), Toast.LENGTH_SHORT).show();
                showPage(PAGE_APPEARANCE, false, false);
            }
        ));
        body.addView(dotsCard);
        return wrapScroll(body);
    }

    private View buildChatListPage() {
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(0, 0, 0, VortexGramOneUi.dp(this, 24));

        if (VortexGramChatList.isChatListPatched()) {
            boolean isNew51 = VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_CHAT_LIST_PRO_090);
            body.addView(VortexGramOneUi.createSectionHeader(this, VortexGramLocales.t(this, "grp_header_bottom_bar")));
            LinearLayout hbCard = VortexGramOneUi.createCard(this);

            hbCard.addView(VortexGramOneUi.createSwitchRow(
                this,
                VortexGramLocales.t(this, "cl_header_downloads"),
                VortexGramLocales.t(this, "cl_header_downloads_sub"),
                VortexGramPrefs.isHeaderDownloadsButtonEnabled(this),
                isNew51,
                checked -> {
                    VortexGramPrefs.setHeaderDownloadsButtonEnabled(this, checked);
                    VortexGramLogManager.i(this, "header_downloads_btn=" + checked);
                    VortexGramChatList.refreshActiveBottomBar(this);
                }
            ));
            hbCard.addView(VortexGramOneUi.createDivider(this));
            hbCard.addView(VortexGramOneUi.createSwitchRow(
                this,
                VortexGramLocales.t(this, "cl_header_proxy"),
                VortexGramLocales.t(this, "cl_header_proxy_sub"),
                VortexGramPrefs.isHeaderProxyButtonEnabled(this),
                isNew51,
                checked -> {
                    VortexGramPrefs.setHeaderProxyButtonEnabled(this, checked);
                    VortexGramLogManager.i(this, "header_proxy_btn=" + checked);
                    VortexGramChatList.refreshActiveBottomBar(this);
                }
            ));
            hbCard.addView(VortexGramOneUi.createDivider(this));
            hbCard.addView(VortexGramOneUi.createSubNavRow(
                this,
                VortexGramLocales.t(this, "cl_bottom_bar"),
                getBottomBarSummaryText(),
                isNew51 || VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_BOTTOM_BAR_REORDER_134),
                v -> showPage(PAGE_BOTTOM_BAR, true, false)
            ));
            hbCard.addView(VortexGramOneUi.createDivider(this));
            hbCard.addView(VortexGramOneUi.createSwitchRow(
                this,
                VortexGramLocales.t(this, "cl_bottom_bar_long_tap"),
                VortexGramLocales.t(this, "cl_bottom_bar_long_tap_sub"),
                VortexGramPrefs.isBottomBarLongTapEnabled(this),
                isNew51,
                checked -> {
                    VortexGramPrefs.setBottomBarLongTapEnabled(this, checked);
                    VortexGramLogManager.i(this, "bottom_bar_long_tap=" + checked);
                    VortexGramChatList.refreshActiveBottomBar(this);
                }
            ));
            hbCard.addView(VortexGramOneUi.createDivider(this));
            hbCard.addView(VortexGramOneUi.createSwitchRow(
                this,
                VortexGramLocales.t(this, "cl_hide_chat_fab"),
                VortexGramLocales.t(this, "cl_hide_chat_fab_sub"),
                VortexGramPrefs.isHideChatFabEnabled(this),
                isNew51,
                checked -> {
                    VortexGramPrefs.setHideChatFabEnabled(this, checked);
                    VortexGramLogManager.i(this, "hide_chat_fab=" + checked);
                    VortexGramChatList.refreshActiveBottomBar(this);
                }
            ));
            hbCard.addView(VortexGramOneUi.createDivider(this));
            hbCard.addView(VortexGramOneUi.createSwitchRow(
                this,
                VortexGramLocales.t(this, "cl_hide_stories_fab"),
                VortexGramLocales.t(this, "cl_hide_stories_fab_sub"),
                VortexGramPrefs.isHideStoriesFabEnabled(this),
                VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_STORIES_PRO_138),
                checked -> {
                    VortexGramPrefs.setHideStoriesFabEnabled(this, checked);
                    VortexGramLogManager.i(this, "hide_stories_fab=" + checked);
                    VortexGramChatList.refreshActiveBottomBar(this);
                }
            ));
            body.addView(hbCard);
            body.addView(VortexGramOneUi.createSectionHeader(this, VortexGramLocales.t(this, "grp_folders_list")));
        }

        LinearLayout card = VortexGramOneUi.createCard(this);
        if (VortexGramChatList.isChatListPatched()) {
            boolean isNew52 = VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_CHAT_LIST_FOLDERS_091);
            card.addView(VortexGramOneUi.createActionRow(
                this,
                VortexGramLocales.t(this, "cl_folder_tab_style"),
                getFolderTabStyleLabel(),
                isNew52,
                v -> showFolderTabStyleDialog()
            ));
            card.addView(VortexGramOneUi.createDivider(this));
            card.addView(VortexGramOneUi.createActionRow(
                this,
                VortexGramLocales.t(this, "cl_start_folder"),
                getStartFolderLabel(),
                isNew52,
                v -> showStartFolderDialog()
            ));
            card.addView(VortexGramOneUi.createDivider(this));
            card.addView(VortexGramOneUi.createSwitchRow(
                this,
                VortexGramLocales.t(this, "cl_hide_all_chats"),
                VortexGramLocales.t(this, "cl_hide_all_chats_sub"),
                VortexGramPrefs.isHideAllChatsEnabled(this),
                isNew52,
                checked -> {
                    VortexGramPrefs.setHideAllChatsEnabled(this, checked);
                    VortexGramLogManager.i(this, "hide_all_chats=" + checked);
                    VortexGramChatList.refreshFolderTabs(this);
                }
            ));
            card.addView(VortexGramOneUi.createDivider(this));
            card.addView(VortexGramOneUi.createSwitchRow(
                this,
                VortexGramLocales.t(this, "cl_archive_as_tab"),
                VortexGramLocales.t(this, "cl_archive_as_tab_sub"),
                VortexGramPrefs.isArchiveAsTabEnabled(this),
                isNew52,
                checked -> {
                    VortexGramPrefs.setArchiveAsTabEnabled(this, checked);
                    VortexGramLogManager.i(this, "archive_as_tab=" + checked);
                    VortexGramChatList.refreshFolderTabs(this);
                }
            ));
            card.addView(VortexGramOneUi.createDivider(this));
            card.addView(VortexGramOneUi.createActionRow(
                this,
                VortexGramLocales.t(this, "cl_folder_unread_mode"),
                getFolderUnreadModeLabel(),
                isNew52,
                v -> showFolderUnreadModeDialog()
            ));
            card.addView(VortexGramOneUi.createDivider(this));
            card.addView(VortexGramOneUi.createSwitchRow(
                this,
                VortexGramLocales.t(this, "cl_folders_at_bottom"),
                VortexGramLocales.t(this, "cl_folders_at_bottom_sub"),
                VortexGramPrefs.isFoldersAtBottomEnabled(this),
                isNew52,
                checked -> {
                    VortexGramPrefs.setFoldersAtBottomEnabled(this, checked);
                    VortexGramLogManager.i(this, "folders_at_bottom=" + checked);
                    VortexGramChatList.refreshBottomFoldersLayout(this);
                }
            ));
            card.addView(VortexGramOneUi.createDivider(this));
            boolean isNew53 = VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_CHAT_LIST_STAGE53_129);
            card.addView(VortexGramOneUi.createActionRow(
                this,
                VortexGramLocales.t(this, "cl_unread_first"),
                getUnreadFirstLabel(),
                isNew53,
                v -> showUnreadFirstDialog()
            ));
            card.addView(VortexGramOneUi.createDivider(this));
            card.addView(VortexGramOneUi.createSwitchRow(
                this,
                VortexGramLocales.t(this, "cl_recent_chats_bar"),
                VortexGramLocales.t(this, "cl_recent_chats_bar_sub"),
                VortexGramPrefs.isRecentChatsBarEnabled(this),
                isNew53,
                checked -> {
                    VortexGramPrefs.setRecentChatsBarEnabled(this, checked);
                    VortexGramLogManager.i(this, "recent_chats_bar=" + checked);
                }
            ));
            card.addView(VortexGramOneUi.createDivider(this));
            card.addView(VortexGramOneUi.createActionRow(
                this,
                VortexGramLocales.t(this, "cl_recent_chats_count"),
                getRecentChatsCountLabel(),
                isNew53,
                v -> showRecentChatsCountDialog()
            ));
            card.addView(VortexGramOneUi.createDivider(this));
        }
        card.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "disable_pull_to_archive"),
            VortexGramLocales.t(this, "disable_pull_to_archive_sub"),
            VortexGramPrefs.isDisablePullToArchive(this),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_MESSAGE_MENU_STAGE2),
            checked -> {
                VortexGramPrefs.setDisablePullToArchive(this, checked);
                VortexGramLogManager.i(this, "disable_pull_to_archive=" + checked);
            }
        ));
        card.addView(VortexGramOneUi.createDivider(this));
        card.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "always_add_to_folder"),
            VortexGramLocales.t(this, "always_add_to_folder_sub"),
            VortexGramPrefs.isAlwaysAddToFolder(this),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_WAVE2_B3_CHATS),
            checked -> {
                VortexGramPrefs.setAlwaysAddToFolder(this, checked);
                VortexGramLogManager.i(this, "always_add_to_folder=" + checked);
            }
        ));
        card.addView(VortexGramOneUi.createDivider(this));
        card.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "cyclic_folders"),
            VortexGramLocales.t(this, "cyclic_folders_sub"),
            VortexGramPrefs.isCyclicFoldersEnabled(this),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_WAVE2_B4_CHATS),
            checked -> {
                VortexGramPrefs.setCyclicFoldersEnabled(this, checked);
                VortexGramLogManager.i(this, "cyclic_folders=" + checked);
            }
        ));
        card.addView(VortexGramOneUi.createDivider(this));
        card.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "oneui_folder_chip"),
            VortexGramLocales.t(this, "oneui_folder_chip_sub"),
            VortexGramPrefs.isOneUiFolderChipEnabled(this),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_ONEUI_FOLDER_CHIP_089),
            checked -> {
                VortexGramPrefs.setOneUiFolderChipEnabled(this, checked);
                VortexGramLogManager.i(this, "oneui_folder_chip=" + checked);
            }
        ));
        card.addView(VortexGramOneUi.createDivider(this));
        card.addView(VortexGramOneUi.createActionRow(
            this,
            VortexGramLocales.t(this, "forum_view_mode"),
            getForumViewModeLabel(),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_FORUM_VIEW_141),
            v -> showForumViewModeDialog()
        ));
        body.addView(card);

        body.addView(VortexGramOneUi.createSectionHeader(this, VortexGramLocales.t(this, "grp_maintenance")));
        LinearLayout maintCard = VortexGramOneUi.createCard(this);
        maintCard.addView(VortexGramOneUi.createActionRow(
            this,
            VortexGramLocales.t(this, "cl_recount_counters"),
            VortexGramLocales.t(this, "cl_recount_counters_sub"),
            false,
            v -> VortexGramChatList.recalculateCounters(this)
        ));
        body.addView(maintCard);
        return wrapScroll(body);
    }

    private String getBottomBarSummaryText() {
        int mode = VortexGramPrefs.getBottomBarMode(this);
        String modeLabel;
        switch (mode) {
            case VortexGramChatList.BOTTOM_BAR_COMPACT:
                modeLabel = VortexGramLocales.t(this, "cl_bar_mode_compact");
                break;
            case VortexGramChatList.BOTTOM_BAR_HIDE_ON_SCROLL:
                modeLabel = VortexGramLocales.t(this, "cl_bar_mode_scroll");
                break;
            case VortexGramChatList.BOTTOM_BAR_HIDDEN:
                modeLabel = VortexGramLocales.t(this, "cl_bar_mode_hidden");
                break;
            default:
                modeLabel = VortexGramLocales.t(this, "cl_bar_mode_standard");
                break;
        }
        int mask = VortexGramPrefs.getBottomBarTabsMask(this);
        String order = VortexGramPrefs.getBottomBarTabsOrder(this);
        if (mask == VortexGramChatList.TAB_MASK_STOCK && order.isEmpty()) {
            return modeLabel;
        }
        return modeLabel + " (" + VortexGramLocales.t(this, "cl_bar_tabs_custom") + ")";
    }

    private View buildBottomBarPage() {
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(0, 0, 0, VortexGramOneUi.dp(this, 24));

        // Card 1: Display mode (One UI 8 accent radio rows)
        body.addView(VortexGramOneUi.createSectionHeader(this, VortexGramLocales.t(this, "cl_bar_mode_title")));
        LinearLayout modeCard = VortexGramOneUi.createCard(this);
        int curMode = VortexGramPrefs.getBottomBarMode(this);
        int accent = VortexGramOneUi.getAccentColor(this);
        int secondary = VortexGramOneUi.textSecondary(this);
        int primary = VortexGramOneUi.textPrimary(this);

        String[] modeLabels = new String[] {
            VortexGramLocales.t(this, "cl_bar_mode_standard"),
            VortexGramLocales.t(this, "cl_bar_mode_compact"),
            VortexGramLocales.t(this, "cl_bar_mode_scroll"),
            VortexGramLocales.t(this, "cl_bar_mode_hidden")
        };

        for (int i = 0; i < modeLabels.length; i++) {
            if (i > 0) modeCard.addView(VortexGramOneUi.createDivider(this));
            final int modeVal = i;
            boolean selected = (curMode == modeVal);

            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(
                VortexGramOneUi.dp(this, 18),
                VortexGramOneUi.dp(this, 15),
                VortexGramOneUi.dp(this, 18),
                VortexGramOneUi.dp(this, 15)
            );
            row.setClickable(true);
            row.setFocusable(true);
            TypedValue outVal = new TypedValue();
            getTheme().resolveAttribute(android.R.attr.selectableItemBackground, outVal, true);
            row.setBackgroundResource(outVal.resourceId);

            int outerSize = VortexGramOneUi.dp(this, 20);
            FrameLayout radio = new FrameLayout(this);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(outerSize, outerSize);
            rlp.setMarginEnd(VortexGramOneUi.dp(this, 14));
            radio.setLayoutParams(rlp);
            GradientDrawable ring = new GradientDrawable();
            ring.setShape(GradientDrawable.OVAL);
            ring.setColor(Color.TRANSPARENT);
            ring.setStroke(VortexGramOneUi.dp(this, 2), selected ? accent : secondary);
            radio.setBackground(ring);
            if (selected) {
                View dot = new View(this);
                int dotSize = VortexGramOneUi.dp(this, 10);
                FrameLayout.LayoutParams dlp = new FrameLayout.LayoutParams(dotSize, dotSize, Gravity.CENTER);
                dot.setLayoutParams(dlp);
                GradientDrawable dotBg = new GradientDrawable();
                dotBg.setShape(GradientDrawable.OVAL);
                dotBg.setColor(accent);
                dot.setBackground(dotBg);
                radio.addView(dot);
            }
            row.addView(radio);

            TextView tv = new TextView(this);
            tv.setText(modeLabels[i]);
            tv.setTextSize(15.5f);
            tv.setTextColor(primary);
            row.addView(tv);

            row.setOnClickListener(v -> {
                VortexGramPrefs.setBottomBarMode(this, modeVal);
                VortexGramLogManager.i(this, "bottom_bar_mode=" + modeVal);
                VortexGramChatList.refreshActiveBottomBar(this);
                showPage(PAGE_BOTTOM_BAR, false, false);
            });
            modeCard.addView(row);
        }
        body.addView(modeCard);

        // Card 2: Visible tabs & drag-and-drop reorder (One UI 8 switches + drag handle)
        TextView tabsHeader = VortexGramOneUi.createSectionHeader(this, VortexGramLocales.t(this, "cl_bar_tabs_title"));
        if (VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_BOTTOM_BAR_REORDER_134)) {
            tabsHeader.setText(VortexGramOneUi.titleWithOptionalDot(VortexGramLocales.t(this, "cl_bar_tabs_title"), true));
        }
        body.addView(tabsHeader);

        TextView dragHint = new TextView(this);
        dragHint.setText(VortexGramLocales.t(this, "cl_bar_tabs_drag_hint"));
        dragHint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        dragHint.setTextColor(secondary);
        dragHint.setPadding(VortexGramOneUi.dp(this, 24), 0, VortexGramOneUi.dp(this, 24), VortexGramOneUi.dp(this, 8));
        body.addView(dragHint);

        final LinearLayout tabsCard = VortexGramOneUi.createCard(this);
        tabsCard.setClipChildren(false);
        tabsCard.setClipToPadding(false);
        int curMask = VortexGramPrefs.getBottomBarTabsMask(this);
        boolean isStock = (curMask == VortexGramChatList.TAB_MASK_STOCK);
        final int effectiveMask = isStock
            ? VortexGramChatList.getEffectiveStockBottomBarMask()
            : curMask;

        final int[] curOrder = VortexGramChatList.parseBottomBarTabOrder(VortexGramPrefs.getBottomBarTabsOrder(this));
        final int dragHighlightColor = VortexGramOneUi.isDark(this) ? 0xFF28282E : 0xFFEBF2FC;
        final int divColor = VortexGramOneUi.dividerColor(this);

        for (int i = 0; i < curOrder.length; i++) {
            final int tabId = curOrder[i];
            final boolean isChats = (tabId == 0);
            final int bit;
            final String labelKey;
            switch (tabId) {
                case 1:
                    bit = VortexGramChatList.TAB_BIT_NEWS;
                    labelKey = "cl_tab_news";
                    break;
                case 2:
                    bit = VortexGramChatList.TAB_BIT_CONTACTS;
                    labelKey = "cl_tab_contacts";
                    break;
                case 3:
                    bit = VortexGramChatList.TAB_BIT_SETTINGS;
                    labelKey = "cl_tab_settings";
                    break;
                case 5:
                    bit = VortexGramChatList.TAB_BIT_PROFILE;
                    labelKey = "cl_tab_profile";
                    break;
                default:
                    bit = VortexGramChatList.TAB_BIT_CHATS;
                    labelKey = "cl_tab_chats";
                    break;
            }
            boolean on = isChats || ((effectiveMask & bit) != 0);

            final LinearLayout rowWrap = new LinearLayout(this);
            rowWrap.setOrientation(LinearLayout.VERTICAL);
            rowWrap.setTag(Integer.valueOf(tabId));
            rowWrap.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ));

            LinearLayout rowContent = new LinearLayout(this);
            rowContent.setOrientation(LinearLayout.HORIZONTAL);
            rowContent.setGravity(Gravity.CENTER_VERTICAL);
            rowContent.setPadding(
                VortexGramOneUi.dp(this, 20),
                VortexGramOneUi.dp(this, 10),
                VortexGramOneUi.dp(this, 4),
                VortexGramOneUi.dp(this, 10)
            );
            rowContent.setBackground(VortexGramOneUi.createRoundedRipple(this, Color.TRANSPARENT, 18f));

            final TextView tvTitle = new TextView(this);
            tvTitle.setText(VortexGramLocales.t(this, labelKey));
            tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
            tvTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            tvTitle.setTextColor(primary);
            tvTitle.setAlpha(on ? 1f : 0.45f);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            tlp.setMarginEnd(VortexGramOneUi.dp(this, 10));
            tvTitle.setLayoutParams(tlp);
            rowContent.addView(tvTitle);

            final VortexGramOneUi.OneUiSwitch sw = new VortexGramOneUi.OneUiSwitch(this, on);
            if (isChats) {
                sw.setEnabled(false);
                sw.setAlpha(0.45f);
            } else {
                sw.setOnCheckedChangeListener(checked -> {
                    tvTitle.setAlpha(checked ? 1f : 0.45f);
                    int m = VortexGramPrefs.getBottomBarTabsMask(this);
                    if (m == VortexGramChatList.TAB_MASK_STOCK) m = effectiveMask;
                    m = checked ? (m | bit) : (m & ~bit);
                    m |= VortexGramChatList.TAB_BIT_CHATS;
                    VortexGramPrefs.setBottomBarTabsMask(this, m);
                    VortexGramLogManager.i(this, "bottom_bar_tabs_mask=" + m);
                    VortexGramChatList.refreshActiveBottomBar(this);
                });
                rowContent.setClickable(true);
                rowContent.setFocusable(true);
                rowContent.setOnClickListener(v -> sw.setChecked(!sw.isChecked(), true));
            }
            rowContent.addView(sw);

            TextView handleView = new TextView(this);
            handleView.setText("\u2630");
            handleView.setGravity(Gravity.CENTER);
            handleView.setTextColor(secondary);
            handleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f);
            handleView.setTypeface(Typeface.DEFAULT_BOLD);
            handleView.setMinWidth(VortexGramOneUi.dp(this, 56));
            handleView.setMinHeight(VortexGramOneUi.dp(this, 48));
            LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                VortexGramOneUi.dp(this, 56), VortexGramOneUi.dp(this, 48)
            );
            hlp.setMarginStart(VortexGramOneUi.dp(this, 2));
            handleView.setLayoutParams(hlp);
            rowContent.addView(handleView);

            rowWrap.addView(rowContent);

            View div = new View(this);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1);
            dlp.setMarginStart(VortexGramOneUi.dp(this, 20));
            dlp.setMarginEnd(VortexGramOneUi.dp(this, 20));
            div.setLayoutParams(dlp);
            div.setBackgroundColor(divColor);
            div.setVisibility(i < curOrder.length - 1 ? View.VISIBLE : View.GONE);
            rowWrap.addView(div);

            final float[] dragState = new float[2]; // [0]=lastRawY, [1]=translationY
            final boolean[] dragging = new boolean[] { false };
            handleView.setOnTouchListener((v, event) -> {
                if (event == null) return false;
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        dragging[0] = true;
                        dragState[0] = event.getRawY();
                        dragState[1] = 0f;
                        v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                        tabsCard.requestDisallowInterceptTouchEvent(true);
                        rowWrap.animate().cancel();
                        rowWrap.setTranslationZ(VortexGramOneUi.dp(this, 8));
                        rowWrap.setScaleX(1.02f);
                        rowWrap.setScaleY(1.02f);
                        GradientDrawable liftBg = new GradientDrawable();
                        liftBg.setColor(dragHighlightColor);
                        liftBg.setCornerRadius(VortexGramOneUi.dp(this, 16));
                        rowWrap.setBackground(liftBg);
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        if (!dragging[0]) return false;
                        float dy = event.getRawY() - dragState[0];
                        dragState[0] = event.getRawY();
                        dragState[1] += dy;
                        int idx = tabsCard.indexOfChild(rowWrap);
                        if (idx < 0) return true;
                        int count = tabsCard.getChildCount();
                        // Soft clamp within card bounds
                        float minTy = -rowWrap.getTop() - VortexGramOneUi.dp(this, 8);
                        float maxTy = (tabsCard.getHeight() - rowWrap.getBottom()) + VortexGramOneUi.dp(this, 8);
                        if (dragState[1] < minTy) dragState[1] = minTy;
                        if (dragState[1] > maxTy) dragState[1] = maxTy;
                        rowWrap.setTranslationY(dragState[1]);

                        float centerY = rowWrap.getTop() + rowWrap.getHeight() * 0.5f + dragState[1];
                        if (idx < count - 1) {
                            View next = tabsCard.getChildAt(idx + 1);
                            if (next != null && centerY > next.getTop() + next.getHeight() * 0.5f) {
                                int h = next.getHeight();
                                tabsCard.removeViewAt(idx + 1);
                                tabsCard.addView(next, idx);
                                dragState[1] -= h;
                                rowWrap.setTranslationY(dragState[1]);
                                next.setTranslationY(h);
                                next.animate().translationY(0f).setDuration(140)
                                    .setInterpolator(new DecelerateInterpolator()).start();
                                updateBottomBarCardDividers(tabsCard);
                                v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                                return true;
                            }
                        }
                        if (idx > 0) {
                            View prev = tabsCard.getChildAt(idx - 1);
                            if (prev != null && centerY < prev.getTop() + prev.getHeight() * 0.5f) {
                                int h = prev.getHeight();
                                tabsCard.removeViewAt(idx - 1);
                                tabsCard.addView(prev, idx);
                                dragState[1] += h;
                                rowWrap.setTranslationY(dragState[1]);
                                prev.setTranslationY(-h);
                                prev.animate().translationY(0f).setDuration(140)
                                    .setInterpolator(new DecelerateInterpolator()).start();
                                updateBottomBarCardDividers(tabsCard);
                                v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                            }
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        if (!dragging[0]) return false;
                        dragging[0] = false;
                        tabsCard.requestDisallowInterceptTouchEvent(false);
                        rowWrap.animate()
                            .translationY(0f)
                            .scaleX(1f)
                            .scaleY(1f)
                            .setDuration(150)
                            .setInterpolator(new DecelerateInterpolator())
                            .withEndAction(() -> {
                                rowWrap.setTranslationZ(0f);
                                rowWrap.setBackground(null);
                            })
                            .start();
                        int n = tabsCard.getChildCount();
                        int[] newOrder = new int[n];
                        for (int k = 0; k < n; k++) {
                            Object tag = tabsCard.getChildAt(k).getTag();
                            newOrder[k] = (tag instanceof Integer) ? (Integer) tag : 0;
                        }
                        String formatted = VortexGramChatList.formatBottomBarTabOrder(newOrder);
                        VortexGramPrefs.setBottomBarTabsOrder(this, formatted);
                        VortexGramLogManager.i(this, "bottom_bar_tabs_order=" + formatted);
                        VortexGramChatList.refreshActiveBottomBar(this);
                        return true;
                    default:
                        return false;
                }
            });

            tabsCard.addView(rowWrap);
        }
        body.addView(tabsCard);

        // Card 3: Reset to default
        LinearLayout resetCard = VortexGramOneUi.createCard(this);
        LinearLayout.LayoutParams rcp = (LinearLayout.LayoutParams) resetCard.getLayoutParams();
        if (rcp != null) rcp.topMargin = VortexGramOneUi.dp(this, 14);
        resetCard.addView(VortexGramOneUi.createActionRow(
            this,
            VortexGramLocales.t(this, "cl_bar_reset"),
            null,
            false,
            v -> {
                VortexGramPrefs.setBottomBarMode(this, VortexGramChatList.BOTTOM_BAR_STANDARD);
                VortexGramPrefs.setBottomBarTabsMask(this, VortexGramChatList.TAB_MASK_STOCK);
                VortexGramPrefs.setBottomBarTabsOrder(this, "");
                VortexGramLogManager.i(this, "bottom_bar reset to stock");
                VortexGramChatList.refreshActiveBottomBar(this);
                showPage(PAGE_BOTTOM_BAR, false, false);
            }
        ));
        body.addView(resetCard);

        return wrapScroll(body);
    }

    private void updateBottomBarCardDividers(LinearLayout tabsCard) {
        if (tabsCard == null) return;
        int n = tabsCard.getChildCount();
        for (int i = 0; i < n; i++) {
            View child = tabsCard.getChildAt(i);
            if (child instanceof ViewGroup && ((ViewGroup) child).getChildCount() >= 2) {
                ((ViewGroup) child).getChildAt(1).setVisibility(i < n - 1 ? View.VISIBLE : View.GONE);
            }
        }
    }

    private View buildChatsPage() {
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(0, 0, 0, VortexGramOneUi.dp(this, 24));

        // Card 1: Reading & navigation
        body.addView(VortexGramOneUi.createSectionHeader(this, VortexGramLocales.t(this, "grp_reading_nav")));
        LinearLayout navCard = VortexGramOneUi.createCard(this);
        navCard.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "auto_expand_quotes"),
            VortexGramLocales.t(this, "auto_expand_quotes_sub"),
            VortexGramPrefs.isAutoExpandQuotes(this),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_CHAT_ERGONOMICS),
            checked -> {
                VortexGramPrefs.setAutoExpandQuotes(this, checked);
                VortexGramLogManager.i(this, "auto_expand_quotes=" + checked);
                markRestartNeeded();
            }
        ));
        navCard.addView(VortexGramOneUi.createDivider(this));
        final View collapseLinesDiv = VortexGramOneUi.createDivider(this);
        final LinearLayout collapseLinesRow = VortexGramOneUi.createSliderRow(
            this,
            VortexGramLocales.t(this, "collapse_long_posts_lines"),
            5, 30,
            VortexGramPrefs.getCollapseLongPostsLines(this),
            VortexGramLocales.t(this, "collapse_long_posts_lines_unit"),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_COLLAPSE_LONG_POSTS),
            val -> {
                VortexGramPrefs.setCollapseLongPostsLines(this, val);
                VortexGramLogManager.i(this, "collapse_long_posts_lines=" + val);
            }
        );
        boolean collapseOn = VortexGramPrefs.isCollapseLongPostsEnabled(this);
        collapseLinesDiv.setVisibility(collapseOn ? View.VISIBLE : View.GONE);
        collapseLinesRow.setVisibility(collapseOn ? View.VISIBLE : View.GONE);
        navCard.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "collapse_long_posts"),
            VortexGramLocales.t(this, "collapse_long_posts_sub"),
            collapseOn,
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_COLLAPSE_LONG_POSTS),
            checked -> {
                VortexGramPrefs.setCollapseLongPostsEnabled(this, checked);
                collapseLinesDiv.setVisibility(checked ? View.VISIBLE : View.GONE);
                collapseLinesRow.setVisibility(checked ? View.VISIBLE : View.GONE);
                VortexGramLogManager.i(this, "collapse_long_posts=" + checked);
            }
        ));
        navCard.addView(collapseLinesDiv);
        navCard.addView(collapseLinesRow);
        navCard.addView(VortexGramOneUi.createDivider(this));
        navCard.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "pinned_menu_enabled"),
            VortexGramLocales.t(this, "pinned_menu_enabled_sub"),
            VortexGramPrefs.isPinnedMenuEnabled(this),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_MEDIA_ENHANCER_064),
            checked -> {
                VortexGramPrefs.setPinnedMenuEnabled(this, checked);
                VortexGramLogManager.i(this, "pinned_menu_enabled=" + checked);
            }
        ));
        navCard.addView(VortexGramOneUi.createDivider(this));
        navCard.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "hide_pinned_messages"),
            VortexGramLocales.t(this, "hide_pinned_messages_sub"),
            VortexGramPrefs.isHidePinnedMessages(this),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_WAVE2_B2_CHATS),
            checked -> {
                VortexGramPrefs.setHidePinnedMessages(this, checked);
                VortexGramLogManager.i(this, "hide_pinned_messages=" + checked);
            }
        ));
        navCard.addView(VortexGramOneUi.createDivider(this));
        navCard.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "disable_chat_swipe"),
            VortexGramLocales.t(this, "disable_chat_swipe_sub"),
            VortexGramPrefs.isDisableChatSwipe(this),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_SWIPE_NEXT),
            checked -> {
                VortexGramPrefs.setDisableChatSwipe(this, checked);
                VortexGramLogManager.i(this, "disable_chat_swipe=" + checked);
            }
        ));
        navCard.addView(VortexGramOneUi.createDivider(this));
        navCard.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "disable_next_channel"),
            VortexGramLocales.t(this, "disable_next_channel_sub"),
            VortexGramPrefs.isDisableNextChannel(this),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_SWIPE_NEXT),
            checked -> {
                VortexGramPrefs.setDisableNextChannel(this, checked);
                VortexGramLogManager.i(this, "disable_next_channel=" + checked);
            }
        ));
        navCard.addView(VortexGramOneUi.createDivider(this));
        navCard.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "disable_next_topic"),
            VortexGramLocales.t(this, "disable_next_topic_sub"),
            VortexGramPrefs.isDisableNextTopic(this),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_MESSAGE_MENU_STAGE2),
            checked -> {
                VortexGramPrefs.setDisableNextTopic(this, checked);
                VortexGramLogManager.i(this, "disable_next_topic=" + checked);
            }
        ));
        navCard.addView(VortexGramOneUi.createDivider(this));
        navCard.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "disable_double_tap"),
            VortexGramLocales.t(this, "disable_double_tap_sub"),
            VortexGramPrefs.isDisableDoubleTapReaction(this),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_WAVE2_CHATS),
            checked -> {
                VortexGramPrefs.setDisableDoubleTapReaction(this, checked);
                VortexGramLogManager.i(this, "disable_double_tap=" + checked);
            }
        ));
        navCard.addView(VortexGramOneUi.createDivider(this));
        navCard.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "open_links_no_confirm"),
            VortexGramLocales.t(this, "open_links_no_confirm_sub"),
            VortexGramPrefs.isOpenLinksNoConfirm(this),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_QOL_PACK1_063),
            checked -> {
                VortexGramPrefs.setOpenLinksNoConfirm(this, checked);
                VortexGramLogManager.i(this, "open_links_no_confirm=" + checked);
            }
        ));
        navCard.addView(VortexGramOneUi.createDivider(this));
        navCard.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "back_after_pinned_jump"),
            VortexGramLocales.t(this, "back_after_pinned_jump_sub"),
            VortexGramPrefs.isBackAfterPinnedJump(this),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_QOL_PACK1_063),
            checked -> {
                VortexGramPrefs.setBackAfterPinnedJump(this, checked);
                VortexGramLogManager.i(this, "back_after_pinned_jump=" + checked);
            }
        ));
        body.addView(navCard);

        body.addView(VortexGramOneUi.createSectionHeader(this, VortexGramLocales.t(this, "grp_channels_groups")));
        LinearLayout chGrpCard = VortexGramOneUi.createCard(this);
        boolean isNewChGrp = VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_CHANNEL_BLOCKED_141);
        chGrpCard.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "disable_channel_mute_btn"),
            VortexGramLocales.t(this, "disable_channel_mute_btn_sub"),
            VortexGramPrefs.isDisableChannelMuteBtn(this),
            isNewChGrp,
            checked -> {
                VortexGramPrefs.setDisableChannelMuteBtn(this, checked);
                VortexGramLogManager.i(this, "disable_channel_mute_btn=" + checked);
            }
        ));
        chGrpCard.addView(VortexGramOneUi.createDivider(this));
        chGrpCard.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "hide_channel_search_btn"),
            VortexGramLocales.t(this, "hide_channel_search_btn_sub"),
            VortexGramPrefs.isHideChannelSearchBtn(this),
            isNewChGrp,
            checked -> {
                VortexGramPrefs.setHideChannelSearchBtn(this, checked);
                VortexGramLogManager.i(this, "hide_channel_search_btn=" + checked);
            }
        ));
        chGrpCard.addView(VortexGramOneUi.createDivider(this));
        chGrpCard.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "hide_channel_gift_btn"),
            VortexGramLocales.t(this, "hide_channel_gift_btn_sub"),
            VortexGramPrefs.isHideChannelGiftBtn(this),
            isNewChGrp,
            checked -> {
                VortexGramPrefs.setHideChannelGiftBtn(this, checked);
                VortexGramLogManager.i(this, "hide_channel_gift_btn=" + checked);
            }
        ));
        chGrpCard.addView(VortexGramOneUi.createDivider(this));
        chGrpCard.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "hide_channel_suggest_btn"),
            VortexGramLocales.t(this, "hide_channel_suggest_btn_sub"),
            VortexGramPrefs.isHideChannelSuggestBtn(this),
            isNewChGrp,
            checked -> {
                VortexGramPrefs.setHideChannelSuggestBtn(this, checked);
                VortexGramLogManager.i(this, "hide_channel_suggest_btn=" + checked);
            }
        ));
        chGrpCard.addView(VortexGramOneUi.createDivider(this));
        chGrpCard.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "hide_blocked_messages"),
            VortexGramLocales.t(this, "hide_blocked_messages_sub"),
            VortexGramPrefs.isHideBlockedMessages(this),
            isNewChGrp,
            checked -> {
                VortexGramPrefs.setHideBlockedMessages(this, checked);
                VortexGramLogManager.i(this, "hide_blocked_messages=" + checked);
            }
        ));
        body.addView(chGrpCard);

        // Card 2: Input & sending
        body.addView(VortexGramOneUi.createSectionHeader(this, VortexGramLocales.t(this, "grp_input_send")));
        LinearLayout inputCard = VortexGramOneUi.createCard(this);
        inputCard.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "hide_keyboard_on_scroll"),
            VortexGramLocales.t(this, "hide_keyboard_on_scroll_sub"),
            VortexGramPrefs.isHideKeyboardOnScroll(this),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_WAVE2_B2_CHATS),
            checked -> {
                VortexGramPrefs.setHideKeyboardOnScroll(this, checked);
                VortexGramLogManager.i(this, "hide_keyboard_on_scroll=" + checked);
            }
        ));
        inputCard.addView(VortexGramOneUi.createDivider(this));
        inputCard.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "normal_paste"),
            VortexGramLocales.t(this, "normal_paste_sub"),
            VortexGramPrefs.isNormalPaste(this),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_QOL_PACK1_063),
            checked -> {
                VortexGramPrefs.setNormalPaste(this, checked);
                VortexGramLogManager.i(this, "normal_paste=" + checked);
            }
        ));
        inputCard.addView(VortexGramOneUi.createDivider(this));
        inputCard.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "forward_no_author"),
            VortexGramLocales.t(this, "forward_no_author_sub"),
            VortexGramPrefs.isForwardNoAuthor(this),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_FORWARD_NO_AUTHOR),
            checked -> {
                VortexGramPrefs.setForwardNoAuthor(this, checked);
                VortexGramLogManager.i(this, "forward_no_author=" + checked);
            }
        ));
        inputCard.addView(VortexGramOneUi.createDivider(this));
        int scCount = VortexGramPrefs.getSendConfirmEnabledCount(this);
        String scSub = scCount > 0
            ? VortexGramLocales.t(this, "send_confirm_sub_count").replace("%d", Integer.toString(scCount))
            : VortexGramLocales.t(this, "send_confirm_sub_none");
        inputCard.addView(VortexGramOneUi.createSubNavRow(
            this,
            VortexGramLocales.t(this, "page_send_confirm"),
            scSub,
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_SEND_CONFIRM),
            v -> showPage(PAGE_SEND_CONFIRM, true, false)
        ));
        body.addView(inputCard);

        // Card 3: Message menu & quick actions
        if (VortexGramHooks.isExtendedMessageActionsPatched()) {
            body.addView(VortexGramOneUi.createSectionHeader(this, VortexGramLocales.t(this, "grp_msg_actions")));
            LinearLayout msgCard = VortexGramOneUi.createCard(this);
            msgCard.addView(VortexGramOneUi.createSwitchRow(
                this,
                VortexGramLocales.t(this, "quick_save_button"),
                VortexGramLocales.t(this, "quick_save_button_sub"),
                VortexGramPrefs.isQuickSaveButtonEnabled(this),
                VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_WAVE2_B5_CHATS),
                checked -> {
                    VortexGramPrefs.setQuickSaveButtonEnabled(this, checked);
                    VortexGramLogManager.i(this, "smart_action_button=" + checked);
                }
            ));
            msgCard.addView(VortexGramOneUi.createDivider(this));
            String smartIconSub = VortexGramPrefs.getSmartBtnIcon(this) == VortexGramPrefs.SMART_ICON_OUTLINE_ARROW
                ? VortexGramLocales.t(this, "smart_btn_icon_outline")
                : VortexGramLocales.t(this, "smart_btn_icon_solid");
            msgCard.addView(VortexGramOneUi.createActionRow(
                this,
                VortexGramLocales.t(this, "smart_btn_icon"),
                smartIconSub,
                false,
                v -> showSmartBtnIconDialog()
            ));
            msgCard.addView(VortexGramOneUi.createDivider(this));
            String smartGlassSub = VortexGramPrefs.getSmartBtnSurface(this) == VortexGramPrefs.SMART_SURFACE_MONET_GLASS
                ? VortexGramLocales.t(this, "smart_btn_surface_monet")
                : VortexGramLocales.t(this, "smart_btn_surface_neutral");
            msgCard.addView(VortexGramOneUi.createActionRow(
                this,
                VortexGramLocales.t(this, "smart_btn_surface"),
                smartGlassSub,
                false,
                v -> showSmartBtnSurfaceDialog()
            ));
            msgCard.addView(VortexGramOneUi.createDivider(this));
            msgCard.addView(VortexGramOneUi.createSwitchRow(
                this,
                VortexGramLocales.t(this, "extended_share_menu"),
                VortexGramLocales.t(this, "extended_share_menu_sub"),
                VortexGramPrefs.isExtendedShareMenuEnabled(this),
                VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_EXTENDED_SHARE),
                checked -> {
                    VortexGramPrefs.setExtendedShareMenuEnabled(this, checked);
                    VortexGramLogManager.i(this, "extended_share_menu=" + checked);
                }
            ));
            msgCard.addView(VortexGramOneUi.createDivider(this));
            int mmCount = VortexGramPrefs.getMsgMenuEnabledCount(this);
            String mmSub = mmCount > 0
                ? VortexGramLocales.t(this, "msg_menu_sub_count")
                    .replace("%d", Integer.toString(mmCount))
                    .replace("%t", Integer.toString(VortexGramPrefs.MSG_MENU_TOTAL_COUNT))
                : VortexGramLocales.t(this, "send_confirm_sub_none");
            msgCard.addView(VortexGramOneUi.createSubNavRow(
                this,
                VortexGramLocales.t(this, "page_message_menu"),
                mmSub,
                VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_MESSAGE_MENU_STAGE1)
                    || VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_MESSAGE_MENU_STAGE2)
                    || VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_MESSAGE_MENU_STAGE3)
                || VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_QOL_PACK1_063),
                v -> showPage(PAGE_MESSAGE_MENU, true, false)
            ));
            body.addView(msgCard);
        }

        return wrapScroll(body);
    }

    private View buildMessageMenuPage() {
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(0, 0, 0, VortexGramOneUi.dp(this, 24));

        LinearLayout card = VortexGramOneUi.createCard(this);
        boolean isNew = VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_MESSAGE_MENU_STAGE1);

        card.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "msg_menu_copy_part"),
            VortexGramLocales.t(this, "msg_menu_copy_part_sub"),
            VortexGramPrefs.isMsgMenuCopyPartEnabled(this),
            isNew,
            checked -> {
                VortexGramPrefs.setMsgMenuCopyPartEnabled(this, checked);
                VortexGramLogManager.i(this, "msg_menu_copy_part=" + checked);
            }
        ));
        card.addView(VortexGramOneUi.createDivider(this));
        card.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "msg_menu_copy_photo"),
            VortexGramLocales.t(this, "msg_menu_copy_photo_sub"),
            VortexGramPrefs.isMsgMenuCopyPhotoEnabled(this),
            isNew,
            checked -> {
                VortexGramPrefs.setMsgMenuCopyPhotoEnabled(this, checked);
                VortexGramLogManager.i(this, "msg_menu_copy_photo=" + checked);
            }
        ));
        card.addView(VortexGramOneUi.createDivider(this));

        final View jsonDiv = VortexGramOneUi.createDivider(this);
        final LinearLayout jsonRow = VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "msg_menu_details_json"),
            VortexGramLocales.t(this, "msg_menu_details_json_sub"),
            VortexGramPrefs.isMsgMenuDetailsJsonEnabled(this),
            isNew,
            checked -> {
                VortexGramPrefs.setMsgMenuDetailsJsonEnabled(this, checked);
                VortexGramLogManager.i(this, "msg_menu_details_json=" + checked);
            }
        );
        boolean detailsOn = VortexGramPrefs.isMsgMenuDetailsEnabled(this);
        jsonDiv.setVisibility(detailsOn ? View.VISIBLE : View.GONE);
        jsonRow.setVisibility(detailsOn ? View.VISIBLE : View.GONE);

        card.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "msg_menu_details"),
            VortexGramLocales.t(this, "msg_menu_details_sub"),
            detailsOn,
            isNew,
            checked -> {
                VortexGramPrefs.setMsgMenuDetailsEnabled(this, checked);
                jsonDiv.setVisibility(checked ? View.VISIBLE : View.GONE);
                jsonRow.setVisibility(checked ? View.VISIBLE : View.GONE);
                VortexGramLogManager.i(this, "msg_menu_details=" + checked);
            }
        ));
        card.addView(jsonDiv);
        card.addView(jsonRow);

        boolean isNew2 = VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_MESSAGE_MENU_STAGE2);

        card.addView(VortexGramOneUi.createDivider(this));
        final View repeatNoQuoteDiv = VortexGramOneUi.createDivider(this);
        final LinearLayout repeatNoQuoteRow = VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "msg_menu_repeat_no_quote"),
            VortexGramLocales.t(this, "msg_menu_repeat_no_quote_sub"),
            VortexGramPrefs.isMsgMenuRepeatNoQuoteEnabled(this),
            isNew2,
            checked -> {
                VortexGramPrefs.setMsgMenuRepeatNoQuoteEnabled(this, checked);
                VortexGramLogManager.i(this, "msg_menu_repeat_no_quote=" + checked);
            }
        );
        boolean repeatOn = VortexGramPrefs.isMsgMenuRepeatEnabled(this);
        repeatNoQuoteDiv.setVisibility(repeatOn ? View.VISIBLE : View.GONE);
        repeatNoQuoteRow.setVisibility(repeatOn ? View.VISIBLE : View.GONE);
        card.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "msg_menu_repeat"),
            VortexGramLocales.t(this, "msg_menu_repeat_sub"),
            repeatOn,
            isNew2,
            checked -> {
                VortexGramPrefs.setMsgMenuRepeatEnabled(this, checked);
                repeatNoQuoteDiv.setVisibility(checked ? View.VISIBLE : View.GONE);
                repeatNoQuoteRow.setVisibility(checked ? View.VISIBLE : View.GONE);
                VortexGramLogManager.i(this, "msg_menu_repeat=" + checked);
            }
        ));
        card.addView(repeatNoQuoteDiv);
        card.addView(repeatNoQuoteRow);

        card.addView(VortexGramOneUi.createDivider(this));
        card.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "msg_menu_reply_pm"),
            VortexGramLocales.t(this, "msg_menu_reply_pm_sub"),
            VortexGramPrefs.isMsgMenuReplyPmEnabled(this),
            isNew2,
            checked -> {
                VortexGramPrefs.setMsgMenuReplyPmEnabled(this, checked);
                VortexGramLogManager.i(this, "msg_menu_reply_pm=" + checked);
            }
        ));

        card.addView(VortexGramOneUi.createDivider(this));
        final View bmOpenDiv = VortexGramOneUi.createDivider(this);
        int bmCount = VortexGramMessageMenu.getBookmarksCount(this);
        String bmOpenTitle = VortexGramLocales.t(this, "msg_menu_bookmarks_open")
            .replace("%d", Integer.toString(bmCount));
        final LinearLayout bmOpenRow = VortexGramOneUi.createActionRow(
            this,
            bmOpenTitle,
            VortexGramLocales.t(this, "msg_menu_bookmarks_open_sub"),
            isNew2,
            v -> VortexGramMessageMenu.showBookmarksDialog(this, 0L, () -> showPage(PAGE_MESSAGE_MENU, false, false))
        );
        boolean bmOn = VortexGramPrefs.isMsgMenuBookmarksEnabled(this);
        bmOpenDiv.setVisibility(bmOn ? View.VISIBLE : View.GONE);
        bmOpenRow.setVisibility(bmOn ? View.VISIBLE : View.GONE);
        card.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "msg_menu_bookmarks"),
            VortexGramLocales.t(this, "msg_menu_bookmarks_sub"),
            bmOn,
            isNew2,
            checked -> {
                VortexGramPrefs.setMsgMenuBookmarksEnabled(this, checked);
                bmOpenDiv.setVisibility(checked ? View.VISIBLE : View.GONE);
                bmOpenRow.setVisibility(checked ? View.VISIBLE : View.GONE);
                VortexGramLogManager.i(this, "msg_menu_bookmarks=" + checked);
            }
        ));
        card.addView(bmOpenDiv);
        card.addView(bmOpenRow);

        boolean isNew3 = VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_MESSAGE_MENU_STAGE3);
        card.addView(VortexGramOneUi.createDivider(this));
        final View hideResetDiv = VortexGramOneUi.createDivider(this);
        final int hiddenCount = VortexGramMessageMenu.getHiddenMessagesCount(this);
        String hideResetTitle = VortexGramLocales.t(this, "msg_menu_hide_reset")
            .replace("%d", Integer.toString(hiddenCount));
        final LinearLayout hideResetRow = VortexGramOneUi.createActionRow(
            this,
            hideResetTitle,
            VortexGramLocales.t(this, "msg_menu_hide_reset_sub"),
            isNew3,
            v -> VortexGramMessageMenu.showResetHiddenMessagesDialog(this, () -> showPage(PAGE_MESSAGE_MENU, false, false))
        );
        boolean hideOn = VortexGramPrefs.isMsgMenuHideForMeEnabled(this);
        boolean showHideReset = hideOn || hiddenCount > 0;
        hideResetDiv.setVisibility(showHideReset ? View.VISIBLE : View.GONE);
        hideResetRow.setVisibility(showHideReset ? View.VISIBLE : View.GONE);
        card.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "msg_menu_hide_for_me"),
            VortexGramLocales.t(this, "msg_menu_hide_for_me_sub"),
            hideOn,
            isNew3,
            checked -> {
                VortexGramPrefs.setMsgMenuHideForMeEnabled(this, checked);
                boolean show = checked || VortexGramMessageMenu.getHiddenMessagesCount(this) > 0;
                hideResetDiv.setVisibility(show ? View.VISIBLE : View.GONE);
                hideResetRow.setVisibility(show ? View.VISIBLE : View.GONE);
                VortexGramLogManager.i(this, "msg_menu_hide_for_me=" + checked);
            }
        ));
        card.addView(hideResetDiv);
        card.addView(hideResetRow);

        body.addView(card);
        return wrapScroll(body);
    }

    private View buildSendConfirmPage() {
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(0, 0, 0, VortexGramOneUi.dp(this, 24));

        LinearLayout card = VortexGramOneUi.createCard(this);
        boolean isNew = VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_SEND_CONFIRM);
        card.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "confirm_send_sticker"),
            VortexGramLocales.t(this, "confirm_send_sticker_sub"),
            VortexGramPrefs.isConfirmSendSticker(this),
            isNew,
            checked -> {
                VortexGramPrefs.setConfirmSendSticker(this, checked);
                VortexGramLogManager.i(this, "confirm_send_sticker=" + checked);
            }
        ));
        card.addView(VortexGramOneUi.createDivider(this));
        card.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "confirm_send_gif"),
            VortexGramLocales.t(this, "confirm_send_gif_sub"),
            VortexGramPrefs.isConfirmSendGif(this),
            isNew,
            checked -> {
                VortexGramPrefs.setConfirmSendGif(this, checked);
                VortexGramLogManager.i(this, "confirm_send_gif=" + checked);
            }
        ));
        card.addView(VortexGramOneUi.createDivider(this));
        card.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "confirm_send_voice"),
            VortexGramLocales.t(this, "confirm_send_voice_sub"),
            VortexGramPrefs.isConfirmSendVoice(this),
            isNew,
            checked -> {
                VortexGramPrefs.setConfirmSendVoice(this, checked);
                VortexGramLogManager.i(this, "confirm_send_voice=" + checked);
            }
        ));
        card.addView(VortexGramOneUi.createDivider(this));
        card.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "confirm_send_video_note"),
            VortexGramLocales.t(this, "confirm_send_video_note_sub"),
            VortexGramPrefs.isConfirmSendVideoNote(this),
            isNew,
            checked -> {
                VortexGramPrefs.setConfirmSendVideoNote(this, checked);
                VortexGramLogManager.i(this, "confirm_send_video_note=" + checked);
            }
        ));
        card.addView(VortexGramOneUi.createDivider(this));
        card.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "confirm_send_photo"),
            VortexGramLocales.t(this, "confirm_send_photo_sub"),
            VortexGramPrefs.isConfirmSendPhoto(this),
            isNew,
            checked -> {
                VortexGramPrefs.setConfirmSendPhoto(this, checked);
                VortexGramLogManager.i(this, "confirm_send_photo=" + checked);
            }
        ));
        body.addView(card);
        return wrapScroll(body);
    }

    private String formatRoundVideoCamRes(String code) {
        if ("MEDIUM".equals(code)) return VortexGramLocales.t(this, "rv_cam_medium");
        if ("LOW".equals(code)) return VortexGramLocales.t(this, "rv_cam_low");
        return VortexGramLocales.t(this, "rv_cam_high");
    }

    private String formatRoundVideoBitrate(int bps) {
        if (bps <= 1_050_000) return "1.0 Mbps";
        if (bps <= 1_350_000) return "1.2 Mbps";
        if (bps <= 1_750_000) return "1.5 Mbps";
        if (bps <= 2_250_000) return "2.0 Mbps";
        return "2.5 Mbps";
    }

    private View buildMediaPage() {
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(0, 0, 0, VortexGramOneUi.dp(this, 24));

        body.addView(VortexGramOneUi.createSectionHeader(this, VortexGramLocales.t(this, "grp_round_video_camera")));
        LinearLayout rvCard = VortexGramOneUi.createCard(this);
        rvCard.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "rv_native_60fps"),
            VortexGramLocales.t(this, "rv_native_60fps_sub"),
            VortexGramPrefs.isRoundVideoNative60Fps(this),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_ROUND_VIDEO_140),
            checked -> {
                VortexGramPrefs.setRoundVideoNative60Fps(this, checked);
                if (checked) {
                    VortexGramMediaTools.setRoundVideoFps(this, "FPS_60");
                }
                VortexGramLogManager.i(this, "rv_native_60fps=" + checked
                    + " fps=" + VortexGramMediaTools.getRoundVideoFps(this));
                showPage(PAGE_MEDIA, false, false);
            }
        ));
        rvCard.addView(VortexGramOneUi.createDivider(this));
        String curFps = VortexGramMediaTools.getRoundVideoFps(this);
        String curFpsLabel = "FPS_60".equals(curFps) ? "60 FPS" : "30 FPS";
        rvCard.addView(VortexGramOneUi.createActionRow(
            this,
            VortexGramLocales.t(this, "rv_fps_setting"),
            VortexGramLocales.t(this, "rv_fps_setting_sub") + ": " + curFpsLabel,
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_ROUND_VIDEO_140),
            v -> {
                String[] labels = new String[] { "30 FPS", "60 FPS" };
                String[] vals = new String[] { "FPS_30", "FPS_60" };
                int sel = "FPS_60".equals(VortexGramMediaTools.getRoundVideoFps(this)) ? 1 : 0;
                new AlertDialog.Builder(this)
                    .setTitle(VortexGramLocales.t(this, "rv_fps_setting"))
                    .setSingleChoiceItems(labels, sel, (d, which) -> {
                        VortexGramMediaTools.setRoundVideoFps(this, vals[which]);
                        VortexGramLogManager.i(this, "rv_fps=" + vals[which]);
                        d.dismiss();
                        showPage(PAGE_MEDIA, false, false);
                    })
                    .setNegativeButton(VortexGramLocales.t(this, "cancel"), null)
                    .show();
            }
        ));
        rvCard.addView(VortexGramOneUi.createDivider(this));
        String curOut = VortexGramMediaTools.getRoundVideoOutputRes(this);
        String curOutLabel = "P360".equals(curOut) ? "360p" : "480p";
        rvCard.addView(VortexGramOneUi.createActionRow(
            this,
            VortexGramLocales.t(this, "rv_output_res"),
            VortexGramLocales.t(this, "rv_output_res_sub") + ": " + curOutLabel,
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_ROUND_VIDEO_140),
            v -> {
                String[] labels = new String[] { "480p", "360p" };
                String[] vals = new String[] { "P480", "P360" };
                int sel = "P360".equals(VortexGramMediaTools.getRoundVideoOutputRes(this)) ? 1 : 0;
                new AlertDialog.Builder(this)
                    .setTitle(VortexGramLocales.t(this, "rv_output_res"))
                    .setSingleChoiceItems(labels, sel, (d, which) -> {
                        VortexGramMediaTools.setRoundVideoOutputRes(this, vals[which]);
                        VortexGramLogManager.i(this, "rv_output_res=" + vals[which]);
                        d.dismiss();
                        showPage(PAGE_MEDIA, false, false);
                    })
                    .setNegativeButton(VortexGramLocales.t(this, "cancel"), null)
                    .show();
            }
        ));
        rvCard.addView(VortexGramOneUi.createDivider(this));
        String curCam = VortexGramMediaTools.getRoundVideoCameraRes(this);
        rvCard.addView(VortexGramOneUi.createActionRow(
            this,
            VortexGramLocales.t(this, "rv_camera_res"),
            VortexGramLocales.t(this, "rv_camera_res_sub") + ": " + formatRoundVideoCamRes(curCam),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_ROUND_VIDEO_140),
            v -> {
                String[] labels = new String[] {
                    VortexGramLocales.t(this, "rv_cam_high"),
                    VortexGramLocales.t(this, "rv_cam_medium"),
                    VortexGramLocales.t(this, "rv_cam_low")
                };
                String[] vals = new String[] { "HIGH", "MEDIUM", "LOW" };
                String c = VortexGramMediaTools.getRoundVideoCameraRes(this);
                int sel = "MEDIUM".equals(c) ? 1 : ("LOW".equals(c) ? 2 : 0);
                new AlertDialog.Builder(this)
                    .setTitle(VortexGramLocales.t(this, "rv_camera_res"))
                    .setSingleChoiceItems(labels, sel, (d, which) -> {
                        VortexGramMediaTools.setRoundVideoCameraRes(this, vals[which]);
                        VortexGramLogManager.i(this, "rv_camera_res=" + vals[which]);
                        d.dismiss();
                        showPage(PAGE_MEDIA, false, false);
                    })
                    .setNegativeButton(VortexGramLocales.t(this, "cancel"), null)
                    .show();
            }
        ));
        rvCard.addView(VortexGramOneUi.createDivider(this));
        int curBr = VortexGramMediaTools.getRoundVideoBitrate(this);
        rvCard.addView(VortexGramOneUi.createActionRow(
            this,
            VortexGramLocales.t(this, "rv_bitrate"),
            VortexGramLocales.t(this, "rv_bitrate_sub") + ": " + formatRoundVideoBitrate(curBr),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_ROUND_VIDEO_140),
            v -> {
                String[] labels = new String[] { "1.0 Mbps", "1.2 Mbps", "1.5 Mbps", "2.0 Mbps", "2.5 Mbps" };
                int[] vals = new int[] { 1_000_000, 1_200_000, 1_500_000, 2_000_000, 2_500_000 };
                int b = VortexGramMediaTools.getRoundVideoBitrate(this);
                int sel = b <= 1_050_000 ? 0 : (b <= 1_350_000 ? 1 : (b <= 1_750_000 ? 2 : (b <= 2_250_000 ? 3 : 4)));
                new AlertDialog.Builder(this)
                    .setTitle(VortexGramLocales.t(this, "rv_bitrate"))
                    .setSingleChoiceItems(labels, sel, (d, which) -> {
                        VortexGramMediaTools.setRoundVideoBitrate(this, vals[which]);
                        VortexGramLogManager.i(this, "rv_bitrate=" + vals[which]);
                        d.dismiss();
                        showPage(PAGE_MEDIA, false, false);
                    })
                    .setNegativeButton(VortexGramLocales.t(this, "cancel"), null)
                    .show();
            }
        ));
        rvCard.addView(VortexGramOneUi.createDivider(this));
        rvCard.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "voice_rnnoise"),
            VortexGramLocales.t(this, "voice_rnnoise_sub"),
            VortexGramMediaTools.isVoiceNoiseSuppressionRnnoise(this),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_ROUND_VIDEO_140),
            checked -> {
                VortexGramMediaTools.setVoiceNoiseSuppressionRnnoise(this, checked);
                VortexGramLogManager.i(this, "voice_rnnoise=" + checked);
            }
        ));
        body.addView(rvCard);

        LinearLayout card = VortexGramOneUi.createCard(this);
        card.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "rear_camera_video_notes"),
            VortexGramLocales.t(this, "rear_camera_video_notes_sub"),
            VortexGramPrefs.isRearCameraVideoNotes(this),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_MEDIA_BLOCK3),
            checked -> {
                VortexGramPrefs.setRearCameraVideoNotes(this, checked);
                VortexGramLogManager.i(this, "rear_camera_video_notes=" + checked);
            }
        ));
        card.addView(VortexGramOneUi.createDivider(this));
        card.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "hide_camera_tile"),
            VortexGramLocales.t(this, "hide_camera_tile_sub"),
            VortexGramPrefs.isHideCameraTile(this),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_QOL_PACK1_063),
            checked -> {
                VortexGramPrefs.setHideCameraTile(this, checked);
                VortexGramLogManager.i(this, "hide_camera_tile=" + checked);
            }
        ));
        card.addView(VortexGramOneUi.createDivider(this));
        card.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "original_filename"),
            VortexGramLocales.t(this, "original_filename_sub"),
            VortexGramPrefs.isOriginalFilename(this),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_MEDIA_BLOCK3),
            checked -> {
                VortexGramPrefs.setOriginalFilename(this, checked);
                VortexGramLogManager.i(this, "original_filename=" + checked);
            }
        ));
        card.addView(VortexGramOneUi.createDivider(this));
        card.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "voice_in_full_player"),
            VortexGramLocales.t(this, "voice_in_full_player_sub"),
            VortexGramPrefs.isVoiceInFullPlayer(this),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_MEDIA_BLOCK3),
            checked -> {
                VortexGramPrefs.setVoiceInFullPlayer(this, checked);
                VortexGramLogManager.i(this, "voice_in_full_player=" + checked);
            }
        ));
        card.addView(VortexGramOneUi.createDivider(this));
        card.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "disable_auto_next_voice"),
            VortexGramLocales.t(this, "disable_auto_next_voice_sub"),
            VortexGramPrefs.isDisableAutoNextVoice(this),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_MEDIA_STAGE32_067),
            checked -> {
                VortexGramPrefs.setDisableAutoNextVoice(this, checked);
                VortexGramLogManager.i(this, "disable_auto_next_voice=" + checked);
            }
        ));
        card.addView(VortexGramOneUi.createDivider(this));
        card.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "disable_proximity_sensor"),
            VortexGramLocales.t(this, "disable_proximity_sensor_sub"),
            VortexGramPrefs.isDisableProximitySensor(this),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_MEDIA_STAGE32_067),
            checked -> {
                VortexGramPrefs.setDisableProximitySensor(this, checked);
                VortexGramLogManager.i(this, "disable_proximity_sensor=" + checked);
            }
        ));
        card.addView(VortexGramOneUi.createDivider(this));
        card.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "vortex_audio_player_setting"),
            VortexGramLocales.t(this, "vortex_audio_player_setting_sub"),
            VortexGramPrefs.isVortexAudioPlayer(this),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_VORTEX_PLAYER_072),
            checked -> {
                VortexGramPrefs.setVortexAudioPlayer(this, checked);
                VortexGramLogManager.i(this, "vortex_audio_player=" + checked);
            }
        ));
        card.addView(VortexGramOneUi.createDivider(this));
        card.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "audio_wave_reactive_setting"),
            VortexGramLocales.t(this, "audio_wave_reactive_setting_sub"),
            VortexGramPrefs.isAudioWaveReactive(this),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_VORTEX_PLAYER_072),
            checked -> {
                VortexGramPrefs.setAudioWaveReactive(this, checked);
                VortexGramLogManager.i(this, "audio_wave_reactive=" + checked);
            }
        ));
        card.addView(VortexGramOneUi.createDivider(this));
        card.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "lockscreen_player_setting"),
            VortexGramLocales.t(this, "lockscreen_player_setting_sub"),
            VortexGramPrefs.isLockscreenPlayerEnabled(this),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_LOCKSCREEN_PLAYER_086),
            checked -> {
                VortexGramPrefs.setLockscreenPlayerEnabled(this, checked);
                VortexLockPlayerActivity.syncReceiverState(this);
                VortexGramLogManager.i(this, "lockscreen_player=" + checked
                    + " overlay=" + VortexLockPlayerActivity.hasOverlayPermission(this)
                    + " fsi=" + VortexLockPlayerActivity.canUseFullScreenIntent(this));
                if (checked && !VortexLockPlayerActivity.hasOverlayPermission(this)) {
                    new AlertDialog.Builder(this)
                        .setTitle(VortexGramLocales.t(this, "lockscreen_player_perm_title"))
                        .setMessage(VortexGramLocales.t(this, "lockscreen_player_perm_msg"))
                        .setNegativeButton(VortexGramLocales.t(this, "cancel"), null)
                        .setPositiveButton(VortexGramLocales.t(this, "lockscreen_player_perm_open"), (d, w) ->
                            VortexLockPlayerActivity.openOverlayPermissionSettings(this)
                        )
                        .show();
                }
            }
        ));
        card.addView(VortexGramOneUi.createDivider(this));
        card.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "audio_sleep_timer_setting"),
            VortexGramLocales.t(this, "audio_sleep_timer_setting_sub"),
            VortexGramPrefs.isAudioSleepTimer(this),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_AUDIO_PLAYER_069),
            checked -> {
                VortexGramPrefs.setAudioSleepTimer(this, checked);
                VortexGramLogManager.i(this, "audio_sleep_timer=" + checked);
            }
        ));
        card.addView(VortexGramOneUi.createDivider(this));
        card.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "audio_lyrics_setting"),
            VortexGramLocales.t(this, "audio_lyrics_setting_sub"),
            VortexGramPrefs.isAudioLyrics(this),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_AUDIO_PLAYER_069),
            checked -> {
                VortexGramPrefs.setAudioLyrics(this, checked);
                VortexGramLogManager.i(this, "audio_lyrics=" + checked);
            }
        ));
        card.addView(VortexGramOneUi.createDivider(this));
        card.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "faster_downloads"),
            VortexGramLocales.t(this, "faster_downloads_sub"),
            VortexGramPrefs.isFasterDownloads(this),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_MEDIA_BLOCK3),
            checked -> {
                VortexGramPrefs.setFasterDownloads(this, checked);
                VortexGramLogManager.i(this, "faster_downloads=" + checked);
            }
        ));
        card.addView(VortexGramOneUi.createDivider(this));
        card.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "fast_upload"),
            VortexGramLocales.t(this, "fast_upload_sub"),
            VortexGramPrefs.isFastUploadEnabled(this),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_FAST_UPLOAD_142),
            checked -> {
                VortexGramPrefs.setFastUploadEnabled(this, checked);
                VortexGramLogManager.i(this, "fast_upload=" + checked);
            }
        ));
        card.addView(VortexGramOneUi.createDivider(this));
        card.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "photo_hd_default"),
            VortexGramLocales.t(this, "photo_hd_default_sub"),
            VortexGramPrefs.isPhotoHdDefault(this),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_WAVE2_B3_MEDIA),
            checked -> {
                VortexGramPrefs.setPhotoHdDefault(this, checked);
                VortexGramHooks.applyPhotoHdDefaultNow(this, checked);
                VortexGramLogManager.i(this, "photo_hd_default=" + checked);
            }
        ));
        card.addView(VortexGramOneUi.createDivider(this));
        int wlCount = VortexGramPrefs.getAutoDownloadWhitelistCount(this);
        String wlSub = wlCount > 0
            ? VortexGramLocales.t(this, "autodownload_whitelist_count").replace("%d", Integer.toString(wlCount))
            : VortexGramLocales.t(this, "autodownload_whitelist_empty");
        card.addView(VortexGramOneUi.createSubNavRow(
            this,
            VortexGramLocales.t(this, "autodownload_whitelist"),
            wlSub,
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_WAVE2_B3_MEDIA),
            v -> showPage(PAGE_AUTODL_WHITELIST, true, false)
        ));
        card.addView(VortexGramOneUi.createDivider(this));
        if (VortexGramMediaTools.isMediaEnhancerPatched()) {
            card.addView(VortexGramOneUi.createSwitchRow(
                this,
                VortexGramLocales.t(this, "keep_videos_muted"),
                VortexGramLocales.t(this, "keep_videos_muted_sub"),
                VortexGramPrefs.isKeepVideosMuted(this),
                VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_MEDIA_ENHANCER_064),
                checked -> {
                    VortexGramPrefs.setKeepVideosMuted(this, checked);
                    VortexGramLogManager.i(this, "keep_videos_muted=" + checked);
                }
            ));
            card.addView(VortexGramOneUi.createDivider(this));
            card.addView(VortexGramOneUi.createSubNavRow(
                this,
                VortexGramLocales.t(this, "autopause_media"),
                formatAutoPauseSummary(),
                VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_MEDIA_ENHANCER_064),
                v -> showPage(PAGE_AUTOPAUSE_MEDIA, true, false)
            ));
            card.addView(VortexGramOneUi.createDivider(this));
            card.addView(VortexGramOneUi.createSwitchRow(
                this,
                VortexGramLocales.t(this, "enhanced_media_send_menu"),
                VortexGramLocales.t(this, "enhanced_media_send_menu_sub"),
                VortexGramPrefs.isEnhancedMediaSendMenu(this),
                VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_MEDIA_STAGE2_065),
                checked -> {
                    VortexGramPrefs.setEnhancedMediaSendMenu(this, checked);
                    VortexGramLogManager.i(this, "enhanced_media_send_menu=" + checked);
                }
            ));
            card.addView(VortexGramOneUi.createDivider(this));
            card.addView(VortexGramOneUi.createSwitchRow(
                this,
                VortexGramLocales.t(this, "clear_chat_cache"),
                VortexGramLocales.t(this, "clear_chat_cache_sub"),
                VortexGramPrefs.isClearChatCache(this),
                VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_MEDIA_STAGE2_065),
                checked -> {
                    VortexGramPrefs.setClearChatCache(this, checked);
                    VortexGramLogManager.i(this, "clear_chat_cache=" + checked);
                }
            ));
            card.addView(VortexGramOneUi.createDivider(this));
            card.addView(VortexGramOneUi.createSwitchRow(
                this,
                VortexGramLocales.t(this, "pause_video_prefetch"),
                VortexGramLocales.t(this, "pause_video_prefetch_sub"),
                VortexGramPrefs.isPauseVideoPrefetch(this),
                VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_MEDIA_STAGE3_066),
                checked -> {
                    VortexGramPrefs.setPauseVideoPrefetch(this, checked);
                    VortexGramLogManager.i(this, "pause_video_prefetch=" + checked);
                }
            ));
            card.addView(VortexGramOneUi.createDivider(this));
            card.addView(VortexGramOneUi.createSwitchRow(
                this,
                VortexGramLocales.t(this, "video_player_hud"),
                VortexGramLocales.t(this, "video_player_hud_sub"),
                VortexGramPrefs.isVideoPlayerHud(this),
                VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_MEDIA_STAGE3_066),
                checked -> {
                    VortexGramPrefs.setVideoPlayerHud(this, checked);
                    VortexGramLogManager.i(this, "video_player_hud=" + checked);
                }
            ));
            card.addView(VortexGramOneUi.createDivider(this));
            card.addView(VortexGramOneUi.createActionRow(
                this,
                VortexGramLocales.t(this, "double_tap_seek_step"),
                VortexGramLocales.t(this, "double_tap_seek_sec_fmt").replace("%d", String.valueOf(VortexGramPrefs.getDoubleTapSeekSec(this))),
                VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_MEDIA_STAGE3_066),
                v -> showDoubleTapSeekDialog()
            ));
            card.addView(VortexGramOneUi.createDivider(this));
            card.addView(VortexGramOneUi.createSwitchRow(
                this,
                VortexGramLocales.t(this, "media_play_gif_as_video"),
                VortexGramLocales.t(this, "media_play_gif_as_video_sub"),
                VortexGramPrefs.isPlayGifAsVideoEnabled(this),
                VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_CHAT_LIST_FOLDERS_091),
                checked -> {
                    VortexGramPrefs.setPlayGifAsVideoEnabled(this, checked);
                    VortexGramLogManager.i(this, "play_gif_as_video=" + checked);
                }
            ));
            card.addView(VortexGramOneUi.createDivider(this));
        }
        card.addView(VortexGramOneUi.createSubNavRow(
            this,
            VortexGramLocales.t(this, "default_video_quality"),
            formatVideoQualityLabel(VortexGramPrefs.getDefaultVideoQuality(this)),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_VIDEO_QUALITY),
            v -> showPage(PAGE_VIDEO_QUALITY, true, false)
        ));
        body.addView(card);
        return wrapScroll(body);
    }

    private String formatAutoPauseSummary() {
        java.util.ArrayList<String> active = new java.util.ArrayList<>();
        if (VortexGramPrefs.isAutoPauseVideoBg(this) || VortexGramPrefs.isAutoPauseVideoLock(this)) {
            active.add(VortexGramLocales.t(this, "autopause_video"));
        }
        if (VortexGramPrefs.isAutoPauseRoundBg(this) || VortexGramPrefs.isAutoPauseRoundLock(this)) {
            active.add(VortexGramLocales.t(this, "autopause_round"));
        }
        if (VortexGramPrefs.isAutoPauseVoiceBg(this) || VortexGramPrefs.isAutoPauseVoiceLock(this)) {
            active.add(VortexGramLocales.t(this, "autopause_voice"));
        }
        if (active.isEmpty()) return VortexGramLocales.t(this, "autopause_media_off");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < active.size(); i++) {
            if (i > 0) sb.append(", ");
            sb.append(active.get(i));
        }
        return sb.toString();
    }

    private View buildAutoPauseMediaPage() {
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(0, 0, 0, VortexGramOneUi.dp(this, 24));
        boolean isNew = VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_MEDIA_ENHANCER_064);

        // 1. Videos card
        body.addView(VortexGramOneUi.createSectionHeader(this, VortexGramLocales.t(this, "autopause_video")));
        LinearLayout vidCard = VortexGramOneUi.createCard(this);
        vidCard.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "autopause_on_bg"),
            VortexGramLocales.t(this, "autopause_on_bg_sub"),
            VortexGramPrefs.isAutoPauseVideoBg(this),
            isNew,
            checked -> {
                VortexGramPrefs.setAutoPauseVideoBg(this, checked);
                VortexGramLogManager.i(this, "autopause_video_bg=" + checked);
            }
        ));
        vidCard.addView(VortexGramOneUi.createDivider(this));
        vidCard.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "autopause_on_lock"),
            VortexGramLocales.t(this, "autopause_on_lock_sub"),
            VortexGramPrefs.isAutoPauseVideoLock(this),
            isNew,
            checked -> {
                VortexGramPrefs.setAutoPauseVideoLock(this, checked);
                VortexGramLogManager.i(this, "autopause_video_lock=" + checked);
            }
        ));
        body.addView(vidCard);

        // 2. Video notes card
        body.addView(VortexGramOneUi.createSectionHeader(this, VortexGramLocales.t(this, "autopause_round")));
        LinearLayout rndCard = VortexGramOneUi.createCard(this);
        rndCard.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "autopause_on_bg"),
            VortexGramLocales.t(this, "autopause_on_bg_sub"),
            VortexGramPrefs.isAutoPauseRoundBg(this),
            isNew,
            checked -> {
                VortexGramPrefs.setAutoPauseRoundBg(this, checked);
                VortexGramLogManager.i(this, "autopause_round_bg=" + checked);
            }
        ));
        rndCard.addView(VortexGramOneUi.createDivider(this));
        rndCard.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "autopause_on_lock"),
            VortexGramLocales.t(this, "autopause_on_lock_sub"),
            VortexGramPrefs.isAutoPauseRoundLock(this),
            isNew,
            checked -> {
                VortexGramPrefs.setAutoPauseRoundLock(this, checked);
                VortexGramLogManager.i(this, "autopause_round_lock=" + checked);
            }
        ));
        body.addView(rndCard);

        // 3. Voice messages card
        body.addView(VortexGramOneUi.createSectionHeader(this, VortexGramLocales.t(this, "autopause_voice")));
        LinearLayout vceCard = VortexGramOneUi.createCard(this);
        vceCard.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "autopause_on_bg"),
            VortexGramLocales.t(this, "autopause_on_bg_sub"),
            VortexGramPrefs.isAutoPauseVoiceBg(this),
            isNew,
            checked -> {
                VortexGramPrefs.setAutoPauseVoiceBg(this, checked);
                VortexGramLogManager.i(this, "autopause_voice_bg=" + checked);
            }
        ));
        vceCard.addView(VortexGramOneUi.createDivider(this));
        vceCard.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "autopause_on_lock"),
            VortexGramLocales.t(this, "autopause_on_lock_sub"),
            VortexGramPrefs.isAutoPauseVoiceLock(this),
            isNew,
            checked -> {
                VortexGramPrefs.setAutoPauseVoiceLock(this, checked);
                VortexGramLogManager.i(this, "autopause_voice_lock=" + checked);
            }
        ));
        body.addView(vceCard);

        TextView noteTv = new TextView(this);
        noteTv.setText(VortexGramLocales.t(this, "autopause_media_note"));
        noteTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        noteTv.setTextColor(VortexGramOneUi.textSecondary(this));
        noteTv.setPadding(VortexGramOneUi.dp(this, 24), VortexGramOneUi.dp(this, 12), VortexGramOneUi.dp(this, 24), VortexGramOneUi.dp(this, 8));
        body.addView(noteTv);
        return wrapScroll(body);
    }

    private String formatVideoQualityLabel(String value) {
        if (VortexGramPrefs.VIDEO_QUALITY_BEST.equals(value)) {
            return VortexGramLocales.t(this, "video_quality_best");
        }
        if (VortexGramPrefs.VIDEO_QUALITY_AUTO.equals(value)) {
            return VortexGramLocales.t(this, "video_quality_auto");
        }
        return value + "p";
    }

    private View buildVideoQualityPage() {
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(0, 0, 0, VortexGramOneUi.dp(this, 24));

        LinearLayout card = VortexGramOneUi.createCard(this);
        String current = VortexGramPrefs.getDefaultVideoQuality(this);
        String[][] opts = new String[][] {
            { VortexGramPrefs.VIDEO_QUALITY_BEST, VortexGramLocales.t(this, "video_quality_best"), VortexGramLocales.t(this, "video_quality_best_sub") },
            { VortexGramPrefs.VIDEO_QUALITY_AUTO, VortexGramLocales.t(this, "video_quality_auto"), VortexGramLocales.t(this, "video_quality_auto_sub") },
            { VortexGramPrefs.VIDEO_QUALITY_1080, "1080p", null },
            { VortexGramPrefs.VIDEO_QUALITY_720, "720p", null },
            { VortexGramPrefs.VIDEO_QUALITY_480, "480p", null },
            { VortexGramPrefs.VIDEO_QUALITY_360, "360p", null },
            { VortexGramPrefs.VIDEO_QUALITY_240, "240p", null },
        };

        int accent = VortexGramOneUi.getAccentColor(this);
        int secondary = VortexGramOneUi.textSecondary(this);
        int primary = VortexGramOneUi.textPrimary(this);

        for (int i = 0; i < opts.length; i++) {
            if (i > 0) card.addView(VortexGramOneUi.createDivider(this));
            final String val = opts[i][0];
            final String label = opts[i][1];
            final String sub = opts[i][2];
            boolean selected = val.equals(current);

            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(
                VortexGramOneUi.dp(this, 18),
                VortexGramOneUi.dp(this, 14),
                VortexGramOneUi.dp(this, 18),
                VortexGramOneUi.dp(this, 14)
            );
            row.setClickable(true);
            row.setFocusable(true);
            TypedValue outVal = new TypedValue();
            getTheme().resolveAttribute(android.R.attr.selectableItemBackground, outVal, true);
            row.setBackgroundResource(outVal.resourceId);

            // One UI 8 style radio indicator
            int outerSize = VortexGramOneUi.dp(this, 20);
            FrameLayout radio = new FrameLayout(this);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(outerSize, outerSize);
            rlp.setMarginEnd(VortexGramOneUi.dp(this, 14));
            radio.setLayoutParams(rlp);
            GradientDrawable ring = new GradientDrawable();
            ring.setShape(GradientDrawable.OVAL);
            ring.setColor(Color.TRANSPARENT);
            ring.setStroke(VortexGramOneUi.dp(this, 2), selected ? accent : secondary);
            radio.setBackground(ring);
            if (selected) {
                View dot = new View(this);
                int dotSize = VortexGramOneUi.dp(this, 10);
                FrameLayout.LayoutParams dlp = new FrameLayout.LayoutParams(dotSize, dotSize, Gravity.CENTER);
                dot.setLayoutParams(dlp);
                GradientDrawable dotBg = new GradientDrawable();
                dotBg.setShape(GradientDrawable.OVAL);
                dotBg.setColor(accent);
                dot.setBackground(dotBg);
                radio.addView(dot);
            }
            row.addView(radio);

            LinearLayout textCol = new LinearLayout(this);
            textCol.setOrientation(LinearLayout.VERTICAL);
            textCol.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView titleTv = new TextView(this);
            titleTv.setText(label);
            titleTv.setTextColor(primary);
            titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
            textCol.addView(titleTv);

            if (sub != null && !sub.isEmpty()) {
                TextView subTv = new TextView(this);
                subTv.setText(sub);
                subTv.setTextColor(secondary);
                subTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
                subTv.setPadding(0, VortexGramOneUi.dp(this, 2), 0, 0);
                textCol.addView(subTv);
            }
            row.addView(textCol);

            row.setOnClickListener(v -> {
                VortexGramPrefs.setDefaultVideoQuality(this, val);
                VortexGramLogManager.i(this, "default_video_quality=" + val);
                showPage(PAGE_VIDEO_QUALITY, false, false);
            });
            card.addView(row);
        }
        body.addView(card);

        TextView hint = new TextView(this);
        hint.setText(VortexGramLocales.t(this, "default_video_quality_hint"));
        hint.setTextColor(secondary);
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        hint.setPadding(
            VortexGramOneUi.dp(this, 22),
            VortexGramOneUi.dp(this, 12),
            VortexGramOneUi.dp(this, 22),
            VortexGramOneUi.dp(this, 8)
        );
        body.addView(hint);

        return wrapScroll(body);
    }

    private View buildAutoDownloadWhitelistPage() {
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(0, 0, 0, VortexGramOneUi.dp(this, 24));

        java.util.Set<String> idsSet = VortexGramPrefs.getAutoDownloadWhitelist(this);
        if (idsSet.isEmpty()) {
            LinearLayout emptyCard = VortexGramOneUi.createCard(this);
            TextView tv = new TextView(this);
            tv.setText(VortexGramLocales.t(this, "autodownload_whitelist_empty_hint"));
            tv.setTextColor(VortexGramOneUi.textSecondary(this));
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            tv.setGravity(Gravity.CENTER);
            int pad = VortexGramOneUi.dp(this, 24);
            tv.setPadding(pad, pad, pad, pad);
            emptyCard.addView(tv);
            body.addView(emptyCard);
            return wrapScroll(body);
        }

        java.util.List<String> sortedIds = new java.util.ArrayList<>(idsSet);
        java.util.Collections.sort(sortedIds, (a, b) -> {
            String ta = VortexGramPrefs.getAutoDownloadTitle(this, a);
            String tb = VortexGramPrefs.getAutoDownloadTitle(this, b);
            String la = ta != null ? ta : a;
            String lb = tb != null ? tb : b;
            return la.compareToIgnoreCase(lb);
        });

        LinearLayout listCard = VortexGramOneUi.createCard(this);
        for (int i = 0; i < sortedIds.size(); i++) {
            final String idStr = sortedIds.get(i);
            if (i > 0) listCard.addView(VortexGramOneUi.createDivider(this));

            String savedTitle = VortexGramPrefs.getAutoDownloadTitle(this, idStr);
            String displayTitle = (savedTitle != null && !savedTitle.isEmpty()) ? savedTitle : ("ID " + idStr);
            String displaySub = "ID: " + idStr;

            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            int ph = VortexGramOneUi.dp(this, 20);
            int pv = VortexGramOneUi.dp(this, 14);
            row.setPadding(ph, pv, VortexGramOneUi.dp(this, 12), pv);

            LinearLayout textCol = new LinearLayout(this);
            textCol.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            textCol.setLayoutParams(tlp);

            TextView titleTv = new TextView(this);
            titleTv.setText(displayTitle);
            titleTv.setTextColor(VortexGramOneUi.textPrimary(this));
            titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
            titleTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            textCol.addView(titleTv);

            TextView subTv = new TextView(this);
            subTv.setText(displaySub);
            subTv.setTextColor(VortexGramOneUi.textSecondary(this));
            subTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            subTv.setPadding(0, VortexGramOneUi.dp(this, 2), 0, 0);
            textCol.addView(subTv);
            row.addView(textCol);

            TextView delBtn = new TextView(this);
            delBtn.setText("✕");
            delBtn.setTextColor(Color.parseColor("#E05A5A"));
            delBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
            delBtn.setGravity(Gravity.CENTER);
            int btnSize = VortexGramOneUi.dp(this, 40);
            delBtn.setLayoutParams(new LinearLayout.LayoutParams(btnSize, btnSize));
            delBtn.setOnClickListener(v -> {
                VortexGramPrefs.removeAutoDownloadWhitelistId(this, idStr);
                VortexGramLogManager.i(this, "autodownload_whitelist removed id=" + idStr);
                Toast.makeText(this, VortexGramLocales.t(this, "autodownload_whitelist_removed"), Toast.LENGTH_SHORT).show();
                showPage(PAGE_AUTODL_WHITELIST, false, false);
            });
            row.addView(delBtn);

            listCard.addView(row);
        }
        body.addView(listCard);

        LinearLayout clearCard = VortexGramOneUi.createCard(this);
        LinearLayout.LayoutParams clp = (LinearLayout.LayoutParams) clearCard.getLayoutParams();
        if (clp == null) {
            clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        clp.topMargin = VortexGramOneUi.dp(this, 14);
        clearCard.setLayoutParams(clp);
        clearCard.addView(VortexGramOneUi.createActionRow(
            this,
            VortexGramLocales.t(this, "autodownload_whitelist_clear_all"),
            VortexGramLocales.t(this, "autodownload_whitelist_count").replace("%d", Integer.toString(sortedIds.size())),
            false,
            v -> {
                int cur = VortexGramPrefs.getAutoDownloadWhitelistCount(this);
                new AlertDialog.Builder(this)
                    .setTitle(VortexGramLocales.t(this, "autodownload_whitelist_clear_title"))
                    .setMessage(VortexGramLocales.t(this, "autodownload_whitelist_clear_msg").replace("%d", Integer.toString(cur)))
                    .setPositiveButton(VortexGramLocales.t(this, "btn_clear"), (d, w) -> {
                        VortexGramPrefs.clearAutoDownloadWhitelist(this);
                        VortexGramLogManager.i(this, "autodownload_whitelist cleared");
                        Toast.makeText(this, VortexGramLocales.t(this, "autodownload_whitelist_cleared"), Toast.LENGTH_SHORT).show();
                        showPage(PAGE_AUTODL_WHITELIST, false, false);
                    })
                    .setNegativeButton(VortexGramLocales.t(this, "btn_cancel"), null)
                    .show();
            }
        ));
        body.addView(clearCard);
        return wrapScroll(body);
    }

    private View buildCleanupPage() {
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(0, 0, 0, VortexGramOneUi.dp(this, 24));

        body.addView(VortexGramOneUi.createSectionHeader(this, VortexGramLocales.t(this, "grp_cleanup_ads")));
        LinearLayout adsCard = VortexGramOneUi.createCard(this);
        adsCard.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "hide_ads"),
            VortexGramLocales.t(this, "hide_ads_sub"),
            VortexGramPrefs.isHideAds(this),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_PRIVACY_CLEAN),
            checked -> {
                VortexGramPrefs.setHideAds(this, checked);
                VortexGramLogManager.i(this, "hide_ads=" + checked);
                markRestartNeeded();
            }
        ));
        adsCard.addView(VortexGramOneUi.createDivider(this));
        adsCard.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "hide_search_ads"),
            VortexGramLocales.t(this, "hide_search_ads_sub"),
            VortexGramPrefs.isHideSearchAds(this),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_CLEANUP_PACK),
            checked -> {
                VortexGramPrefs.setHideSearchAds(this, checked);
                VortexGramLogManager.i(this, "hide_search_ads=" + checked);
            }
        ));
        adsCard.addView(VortexGramOneUi.createDivider(this));
        adsCard.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "hide_promo_banners"),
            VortexGramLocales.t(this, "hide_promo_banners_sub"),
            VortexGramPrefs.isHidePromoBanners(this),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_CLEANUP_PACK),
            checked -> {
                VortexGramPrefs.setHidePromoBanners(this, checked);
                VortexGramLogManager.i(this, "hide_promo_banners=" + checked);
                markRestartNeeded();
            }
        ));
        body.addView(adsCard);

        body.addView(VortexGramOneUi.createSectionHeader(this, VortexGramLocales.t(this, "grp_cleanup_noise")));
        LinearLayout noiseCard = VortexGramOneUi.createCard(this);
        noiseCard.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "hide_similar_channels"),
            VortexGramLocales.t(this, "hide_similar_channels_sub"),
            VortexGramPrefs.isHideSimilarChannels(this),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_CLEANUP_PACK),
            checked -> {
                VortexGramPrefs.setHideSimilarChannels(this, checked);
                VortexGramLogManager.i(this, "hide_similar_channels=" + checked);
            }
        ));
        noiseCard.addView(VortexGramOneUi.createDivider(this));
        noiseCard.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "hide_popular_apps"),
            VortexGramLocales.t(this, "hide_popular_apps_sub"),
            VortexGramPrefs.isHidePopularApps(this),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_CLEANUP_PACK),
            checked -> {
                VortexGramPrefs.setHidePopularApps(this, checked);
                VortexGramLogManager.i(this, "hide_popular_apps=" + checked);
            }
        ));
        noiseCard.addView(VortexGramOneUi.createDivider(this));
        noiseCard.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "hide_greeting_sticker"),
            VortexGramLocales.t(this, "hide_greeting_sticker_sub"),
            VortexGramPrefs.isHideGreetingSticker(this),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_CLEANUP_PACK),
            checked -> {
                VortexGramPrefs.setHideGreetingSticker(this, checked);
                VortexGramLogManager.i(this, "hide_greeting_sticker=" + checked);
            }
        ));
        noiseCard.addView(VortexGramOneUi.createDivider(this));
        noiseCard.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "hide_contacts_nag"),
            VortexGramLocales.t(this, "hide_contacts_nag_sub"),
            VortexGramPrefs.isHideContactsNag(this),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_CLEANUP_PACK),
            checked -> {
                VortexGramPrefs.setHideContactsNag(this, checked);
                VortexGramLogManager.i(this, "hide_contacts_nag=" + checked);
                markRestartNeeded();
            }
        ));
        noiseCard.addView(VortexGramOneUi.createDivider(this));
        noiseCard.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "hide_drawer_promo"),
            VortexGramLocales.t(this, "hide_drawer_promo_sub"),
            VortexGramPrefs.isHideDrawerPromo(this),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_CLEANUP_PACK),
            checked -> {
                VortexGramPrefs.setHideDrawerPromo(this, checked);
                VortexGramLogManager.i(this, "hide_drawer_promo=" + checked);
                markRestartNeeded();
            }
        ));
        body.addView(noiseCard);

        return wrapScroll(body);
    }

    private View buildPrivacyPage() {
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(0, 0, 0, VortexGramOneUi.dp(this, 24));

        body.addView(VortexGramOneUi.createSectionHeader(this, VortexGramLocales.t(this, "grp_privacy_guard")));
        LinearLayout privCard = VortexGramOneUi.createCard(this);
        privCard.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "disable_analytics"),
            VortexGramLocales.t(this, "disable_analytics_sub"),
            VortexGramPrefs.isDisableAnalytics(this),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_PRIVACY_CLEAN),
            checked -> {
                VortexGramPrefs.setDisableAnalytics(this, checked);
                VortexGramLogManager.i(this, "disable_analytics=" + checked);
                markRestartNeeded();
            }
        ));
        privCard.addView(VortexGramOneUi.createDivider(this));
        privCard.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "hide_phone_number"),
            VortexGramLocales.t(this, "hide_phone_number_sub"),
            VortexGramPrefs.isHidePhoneNumber(this),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_CHAT_ERGONOMICS),
            checked -> {
                VortexGramPrefs.setHidePhoneNumber(this, checked);
                VortexGramLogManager.i(this, "hide_phone_number=" + checked);
                markRestartNeeded();
            }
        ));
        privCard.addView(VortexGramOneUi.createDivider(this));
        privCard.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "clean_url_trackers"),
            VortexGramLocales.t(this, "clean_url_trackers_sub"),
            VortexGramPrefs.isCleanUrlTrackers(this),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_WAVE2_PRIVACY),
            checked -> {
                VortexGramPrefs.setCleanUrlTrackers(this, checked);
                VortexGramLogManager.i(this, "clean_url_trackers=" + checked);
            }
        ));
        privCard.addView(VortexGramOneUi.createDivider(this));
        privCard.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "open_links_external"),
            VortexGramLocales.t(this, "open_links_external_sub"),
            VortexGramPrefs.isOpenLinksExternal(this),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_WAVE2_B2_PRIVACY),
            checked -> {
                VortexGramPrefs.setOpenLinksExternal(this, checked);
                VortexGramLogManager.i(this, "open_links_external=" + checked);
            }
        ));
        privCard.addView(VortexGramOneUi.createDivider(this));
        privCard.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "confirm_before_call"),
            VortexGramLocales.t(this, "confirm_before_call_sub"),
            VortexGramPrefs.isConfirmBeforeCall(this),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_WAVE2_B2_PRIVACY),
            checked -> {
                VortexGramPrefs.setConfirmBeforeCall(this, checked);
                VortexGramLogManager.i(this, "confirm_before_call=" + checked);
            }
        ));
        body.addView(privCard);

        if (VortexGramHooks.isRestrictionsPatched()) {
            body.addView(VortexGramOneUi.createSectionHeader(this, VortexGramLocales.t(this, "group_restrictions_bypass")));
            LinearLayout restCard = VortexGramOneUi.createCard(this);
            restCard.addView(VortexGramOneUi.createSwitchRow(
                this,
                VortexGramLocales.t(this, "bypass_restrictions"),
                VortexGramLocales.t(this, "bypass_restrictions_sub"),
                VortexGramPrefs.isBypassRestrictions(this),
                VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_RESTRICTIONS_PATCH),
                checked -> {
                    VortexGramPrefs.setBypassRestrictions(this, checked);
                    VortexGramLogManager.i(this, "bypass_restrictions=" + checked);
                }
            ));
            restCard.addView(VortexGramOneUi.createDivider(this));
            restCard.addView(VortexGramOneUi.createSwitchRow(
                this,
                VortexGramLocales.t(this, "anti_delete_messages"),
                VortexGramLocales.t(this, "anti_delete_messages_sub"),
                VortexGramPrefs.isAntiDeleteMessages(this),
                VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_ANTI_DELETE),
                checked -> {
                    VortexGramPrefs.setAntiDeleteMessages(this, checked);
                    VortexGramLogManager.i(this, "anti_delete_messages=" + checked);
                }
            ));
            restCard.addView(VortexGramOneUi.createDivider(this));
            restCard.addView(VortexGramOneUi.createSwitchRow(
                this,
                VortexGramLocales.t(this, "allow_screenshots"),
                VortexGramLocales.t(this, "allow_screenshots_sub"),
                VortexGramPrefs.isAllowScreenshotsEnabled(this),
                VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_WAVE2_B5_PRIVACY),
                checked -> {
                    VortexGramPrefs.setAllowScreenshotsEnabled(this, checked);
                    VortexGramLogManager.i(this, "allow_screenshots=" + checked);
                }
            ));
            restCard.addView(VortexGramOneUi.createDivider(this));
            restCard.addView(VortexGramOneUi.createSwitchRow(
                this,
                VortexGramLocales.t(this, "disable_screenshot_notice"),
                VortexGramLocales.t(this, "disable_screenshot_notice_sub"),
                VortexGramPrefs.isDisableScreenshotNotification(this),
                VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_WAVE2_PRIVACY),
                checked -> {
                    VortexGramPrefs.setDisableScreenshotNotification(this, checked);
                    VortexGramLogManager.i(this, "disable_screenshot_notice=" + checked);
                }
            ));
            body.addView(restCard);
        }
        LinearLayout webCard = VortexGramOneUi.createCard(this);
        webCard.addView(VortexGramOneUi.createActionRow(
            this,
            VortexGramLocales.t(this, "clear_webview_cookies"),
            VortexGramLocales.t(this, "clear_webview_cookies_sub"),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_ROUND_VIDEO_140),
            v -> {
                boolean ok = VortexGramMediaTools.clearWebViewCookies(this);
                Toast.makeText(
                    this,
                    ok ? VortexGramLocales.t(this, "clear_webview_cookies_done") : "WebView error",
                    Toast.LENGTH_SHORT
                ).show();
            }
        ));
        body.addView(webCard);
        return wrapScroll(body);
    }

    private View buildSystemPage() {
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(0, 0, 0, VortexGramOneUi.dp(this, 24));

        body.addView(VortexGramOneUi.createSectionHeader(this, VortexGramLocales.t(this, "grp_backup")));
        LinearLayout backupCard = VortexGramOneUi.createCard(this);
        boolean isBackupNew = VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_MENU_BACKUP_062);
        backupCard.addView(VortexGramOneUi.createActionRow(
            this,
            VortexGramLocales.t(this, "backup_export"),
            VortexGramLocales.t(this, "backup_export_sub"),
            isBackupNew,
            v -> startBackupExport()
        ));
        backupCard.addView(VortexGramOneUi.createDivider(this));
        backupCard.addView(VortexGramOneUi.createActionRow(
            this,
            VortexGramLocales.t(this, "backup_import"),
            VortexGramLocales.t(this, "backup_import_sub"),
            isBackupNew,
            v -> startBackupImport()
        ));
        body.addView(backupCard);

        body.addView(VortexGramOneUi.createSectionHeader(this, VortexGramLocales.t(this, "grp_updates_login")));
        LinearLayout updCard = VortexGramOneUi.createCard(this);
        updCard.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "disable_updates"),
            VortexGramLocales.t(this, "disable_updates_sub"),
            VortexGramPrefs.isDisableUpdateChecks(this),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_DISABLE_UPDATES),
            checked -> {
                VortexGramPrefs.setDisableUpdateChecks(this, checked);
                markRestartNeeded();
            }
        ));
        updCard.addView(VortexGramOneUi.createDivider(this));
        updCard.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "in_app_codes"),
            VortexGramLocales.t(this, "in_app_codes_sub"),
            VortexGramPrefs.isPreferInAppLoginCodes(this),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_IN_APP_CODES),
            checked -> {
                VortexGramPrefs.setPreferInAppLoginCodes(this, checked);
                markRestartNeeded();
            }
        ));
        body.addView(updCard);
        return wrapScroll(body);
    }

    private void startBackupExport() {
        try {
            Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("application/json");
            intent.putExtra(Intent.EXTRA_TITLE, VortexGramBackup.defaultFileName());
            startActivityForResult(intent, REQ_EXPORT_BACKUP);
        } catch (Throwable t) {
            VortexGramLogManager.w(this, "Backup export picker failed: " + t);
            Toast.makeText(this, VortexGramLocales.t(this, "backup_export_err"), Toast.LENGTH_LONG).show();
        }
    }

    private void startBackupImport() {
        try {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("*/*");
            intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[] { "application/json", "text/plain", "application/octet-stream" });
            startActivityForResult(intent, REQ_IMPORT_BACKUP);
        } catch (Throwable t) {
            VortexGramLogManager.w(this, "Backup import picker failed: " + t);
            Toast.makeText(this, VortexGramLocales.t(this, "backup_import_err"), Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (requestCode == REQ_EXPORT_BACKUP) {
            try {
                VortexGramBackup.BackupSummary s = VortexGramBackup.exportToUri(this, uri);
                String msg = VortexGramLocales.t(this, "backup_export_ok")
                    .replace("%d1", Integer.toString(s.settingsCount))
                    .replace("%d2", Integer.toString(s.bookmarksCount))
                    .replace("%d3", Integer.toString(s.hiddenCount));
                Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
            } catch (Throwable t) {
                VortexGramLogManager.w(this, "Backup export failed: " + t);
                Toast.makeText(this, VortexGramLocales.t(this, "backup_export_err"), Toast.LENGTH_LONG).show();
            }
        } else if (requestCode == REQ_IMPORT_BACKUP) {
            try {
                final VortexGramBackup.ParsedBackup parsed = VortexGramBackup.parseFromUri(this, uri);
                showImportConfirmDialog(parsed);
            } catch (Throwable t) {
                VortexGramLogManager.w(this, "Backup import parse failed: " + t);
                Toast.makeText(this, VortexGramLocales.t(this, "backup_import_err"), Toast.LENGTH_LONG).show();
            }
        } else if (requestCode == REQ_PICK_LOG_FOLDER) {
            try {
                int takeFlags = data.getFlags()
                    & (Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                if (takeFlags == 0) {
                    takeFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION;
                }
                getContentResolver().takePersistableUriPermission(uri, takeFlags);
                VortexGramPrefs.setLogExportTreeUri(this, uri.toString());
                Toast.makeText(
                    this,
                    VortexGramLocales.t(this, "log_folder_updated") + VortexGramLogManager.getLogExportFolderDisplay(this),
                    Toast.LENGTH_LONG
                ).show();
                showPage(PAGE_LOGS, false, false);
            } catch (Throwable t) {
                VortexGramLogManager.w(this, "Log folder picker persist failed: " + t);
                Toast.makeText(this, VortexGramLocales.t(this, "log_folder_err"), Toast.LENGTH_LONG).show();
            }
        }
    }

    private void showImportConfirmDialog(final VortexGramBackup.ParsedBackup parsed) {
        VortexGramBackup.BackupSummary s = parsed.summary;
        String dateText = (s.exportedAt != null && !s.exportedAt.isEmpty()) ? s.exportedAt : "-";
        String msg = VortexGramLocales.t(this, "backup_confirm_msg")
            .replace("%s1", s.appVersion)
            .replace("%s2", dateText)
            .replace("%d1", Integer.toString(s.settingsCount))
            .replace("%d2", Integer.toString(s.bookmarksCount))
            .replace("%d3", Integer.toString(s.hiddenCount));
        new AlertDialog.Builder(this)
            .setTitle(VortexGramLocales.t(this, "backup_confirm_title"))
            .setMessage(msg)
            .setPositiveButton(VortexGramLocales.t(this, "backup_confirm_btn"), (d, w) -> {
                try {
                    VortexGramBackup.BackupSummary applied = VortexGramBackup.applyBackup(this, parsed);
                    String ok = VortexGramLocales.t(this, "backup_import_ok")
                        .replace("%d1", Integer.toString(applied.settingsCount))
                        .replace("%d2", Integer.toString(applied.bookmarksCount))
                        .replace("%d3", Integer.toString(applied.hiddenCount));
                    Toast.makeText(this, ok, Toast.LENGTH_LONG).show();
                    markRestartNeeded();
                    showPage(PAGE_SYSTEM, false, false);
                } catch (Throwable t) {
                    VortexGramLogManager.w(this, "Backup apply failed: " + t);
                    Toast.makeText(this, VortexGramLocales.t(this, "backup_import_err"), Toast.LENGTH_LONG).show();
                }
            })
            .setNegativeButton(VortexGramLocales.t(this, "backup_cancel"), null)
            .show();
    }

    private View buildLogsPage() {
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(0, 0, 0, VortexGramOneUi.dp(this, 24));

        // Block 1: Diagnostics
        body.addView(VortexGramOneUi.createSectionHeader(this, VortexGramLocales.t(this, "grp_diagnostics")));
        LinearLayout diagCard = VortexGramOneUi.createCard(this);
        diagCard.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "verbose_log"),
            VortexGramLocales.t(this, "verbose_log_sub"),
            VortexGramPrefs.isVerboseLogging(this),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_DIAGNOSTIC_LOGS),
            checked -> VortexGramPrefs.setVerboseLogging(this, checked)
        ));
        diagCard.addView(VortexGramOneUi.createDivider(this));
        diagCard.addView(VortexGramOneUi.createActionRow(
            this,
            VortexGramLocales.t(this, "log_crash"),
            VortexGramLocales.t(this, "log_crash_sub"),
            false,
            v -> showLastCrashDialog()
        ));
        body.addView(diagCard);

        // Block 2: Log files
        body.addView(VortexGramOneUi.createSectionHeader(this, VortexGramLocales.t(this, "grp_log_files")));
        LinearLayout filesCard = VortexGramOneUi.createCard(this);
        filesCard.addView(VortexGramOneUi.createFolderBadgeRow(
            this,
            VortexGramLocales.t(this, "log_folder"),
            VortexGramLogManager.getLogExportFolderDisplay(this),
            v -> {
                try {
                    Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
                    pick.addFlags(
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                            | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                            | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
                            | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
                    );
                    startActivityForResult(pick, REQ_PICK_LOG_FOLDER);
                } catch (Throwable t) {
                    VortexGramLogManager.w(this, "Log folder picker launch failed: " + t);
                    Toast.makeText(this, VortexGramLocales.t(this, "log_folder_err"), Toast.LENGTH_LONG).show();
                }
            },
            v -> {
                VortexGramPrefs.setLogExportTreeUri(this, "");
                Toast.makeText(this, VortexGramLocales.t(this, "log_folder_reset"), Toast.LENGTH_SHORT).show();
                showPage(PAGE_LOGS, false, false);
                return true;
            }
        ));
        filesCard.addView(VortexGramOneUi.createDivider(this));
        filesCard.addView(VortexGramOneUi.createActionRow(
            this,
            VortexGramLocales.t(this, "log_save"),
            VortexGramLocales.t(this, "log_save_sub"),
            false,
            v -> {
                String path = VortexGramLogManager.exportLogToDownloads(this);
                String msg = path != null
                    ? VortexGramLocales.t(this, "log_saved_ok") + path
                    : VortexGramLocales.t(this, "log_saved_err");
                Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
            }
        ));
        filesCard.addView(VortexGramOneUi.createDivider(this));
        filesCard.addView(VortexGramOneUi.createActionRow(
            this,
            VortexGramLocales.t(this, "log_share"),
            VortexGramLocales.t(this, "log_share_sub"),
            false,
            v -> VortexGramLogManager.shareLog(this)
        ));
        filesCard.addView(VortexGramOneUi.createDivider(this));
        filesCard.addView(VortexGramOneUi.createActionRow(
            this,
            VortexGramLocales.t(this, "log_clear"),
            null,
            false,
            v -> {
                VortexGramLogManager.clearLogs(this);
                Toast.makeText(this, VortexGramLocales.t(this, "log_cleared"), Toast.LENGTH_SHORT).show();
            }
        ));
        body.addView(filesCard);

        // Block 3: Recovery (Safe Mode, bottom-most standalone block)
        body.addView(VortexGramOneUi.createSectionHeader(this, VortexGramLocales.t(this, "grp_recovery")));
        LinearLayout recoveryCard = VortexGramOneUi.createCard(this);
        recoveryCard.addView(VortexGramOneUi.createActionRow(
            this,
            VortexGramLocales.t(this, "safe_mode_title"),
            VortexGramPrefs.isSafeModeActive()
                ? VortexGramLocales.t(this, "safe_mode_active_sub")
                : VortexGramLocales.t(this, "safe_mode_sub"),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_SAFE_MODE_142),
            v -> showSafeModeDialog()
        ));
        body.addView(recoveryCard);

        return wrapScroll(body);
    }

    private static final String[][] AUTO_DOT_SETTINGS_CATALOG = new String[][] {
        { PAGE_APPEARANCE, "app_icon" },
        { PAGE_APPEARANCE, "notif_icon" },
        { PAGE_APPEARANCE, "material_you" },
        { PAGE_APPEARANCE, "amoled_black" },
        { PAGE_APPEARANCE, "use_system_font" },
        { PAGE_APPEARANCE, "exact_counters" },
        { PAGE_APPEARANCE, "show_seconds" },
        { PAGE_APPEARANCE, "floating_date_full" },
        { PAGE_APPEARANCE, "show_peer_id" },
        { PAGE_APPEARANCE, "show_dc_in_profile" },
        { PAGE_CHATS, "normal_paste" },
        { PAGE_CHATS, "open_links_no_confirm" },
        { PAGE_CHATS, "back_after_pinned_jump" },
        { PAGE_MEDIA, "hide_camera_tile" },
        { PAGE_APPEARANCE, "local_premium" },
        { PAGE_APPEARANCE, "translate_own_messages" },
        { PAGE_APPEARANCE, "highlight_days" },
        { PAGE_APPEARANCE, "mark_all_viewed" },
        { PAGE_CHATS, "auto_expand_quotes" },
        { PAGE_CHATS, "disable_chat_swipe" },
        { PAGE_CHATS, "disable_next_channel" },
        { PAGE_CHATS, "disable_next_topic" },
        { PAGE_CHAT_LIST, "disable_pull_to_archive" },
        { PAGE_CHATS, "disable_double_tap" },
        { PAGE_CHATS, "forward_no_author" },
        { PAGE_CHATS, "pinned_menu_enabled" },
        { PAGE_CHATS, "hide_pinned_messages" },
        { PAGE_CHATS, "hide_keyboard_on_scroll" },
        { PAGE_CHAT_LIST, "always_add_to_folder" },
        { PAGE_CHAT_LIST, "cyclic_folders" },
        { PAGE_CHAT_LIST, "oneui_folder_chip" },
        { PAGE_CHAT_LIST, "cl_header_downloads" },
        { PAGE_CHAT_LIST, "cl_header_proxy" },
        { PAGE_CHAT_LIST, "cl_bottom_bar" },
        { PAGE_CHAT_LIST, "cl_bottom_bar_long_tap" },
        { PAGE_CHAT_LIST, "cl_hide_chat_fab" },
        { PAGE_CHAT_LIST, "cl_hide_stories_fab" },
        { PAGE_CHAT_LIST, "cl_folder_tab_style" },
        { PAGE_CHAT_LIST, "cl_start_folder" },
        { PAGE_CHAT_LIST, "cl_hide_all_chats" },
        { PAGE_CHAT_LIST, "cl_archive_as_tab" },
        { PAGE_CHAT_LIST, "cl_folder_unread_mode" },
        { PAGE_CHAT_LIST, "cl_folders_at_bottom" },
        { PAGE_CHAT_LIST, "cl_unread_first" },
        { PAGE_CHAT_LIST, "cl_recent_chats_bar" },
        { PAGE_CHAT_LIST, "cl_recent_chats_count" },
        { PAGE_SEND_CONFIRM, "page_send_confirm" },
        { PAGE_SEND_CONFIRM, "confirm_send_sticker" },
        { PAGE_SEND_CONFIRM, "confirm_send_gif" },
        { PAGE_SEND_CONFIRM, "confirm_send_voice" },
        { PAGE_SEND_CONFIRM, "confirm_send_video_note" },
        { PAGE_SEND_CONFIRM, "confirm_send_photo" },
        { PAGE_CHATS, "collapse_long_posts" },
        { PAGE_CHATS, "collapse_long_posts_lines" },
        { PAGE_APPEARANCE, "sticker_size" },
        { PAGE_APPEARANCE, "hide_time_on_stickers" },
        { PAGE_MEDIA, "rear_camera_video_notes" },
        { PAGE_MEDIA, "rv_native_60fps" },
        { PAGE_MEDIA, "rv_fps_setting" },
        { PAGE_MEDIA, "rv_output_res" },
        { PAGE_MEDIA, "rv_camera_res" },
        { PAGE_MEDIA, "rv_bitrate" },
        { PAGE_MEDIA, "voice_rnnoise" },
        { PAGE_CHAT_LIST, "forum_view_mode" },
        { PAGE_CHATS, "disable_channel_mute_btn" },
        { PAGE_CHATS, "hide_channel_search_btn" },
        { PAGE_CHATS, "hide_channel_gift_btn" },
        { PAGE_CHATS, "hide_channel_suggest_btn" },
        { PAGE_CHATS, "hide_blocked_messages" },
        { PAGE_PRIVACY, "clear_webview_cookies" },
        { PAGE_MEDIA, "original_filename" },
        { PAGE_MEDIA, "voice_in_full_player" },
        { PAGE_MEDIA, "disable_auto_next_voice" },
        { PAGE_MEDIA, "disable_proximity_sensor" },
        { PAGE_MEDIA, "vortex_audio_player_setting" },
        { PAGE_MEDIA, "audio_wave_reactive_setting" },
        { PAGE_MEDIA, "lockscreen_player_setting" },
        { PAGE_MEDIA, "audio_sleep_timer_setting" },
        { PAGE_MEDIA, "audio_lyrics_setting" },
        { PAGE_MEDIA, "faster_downloads" },
        { PAGE_MEDIA, "fast_upload" },
        { PAGE_LOGS, "safe_mode_title" },
        { PAGE_MEDIA, "photo_hd_default" },
        { PAGE_MEDIA, "autodownload_whitelist" },
        { PAGE_VIDEO_QUALITY, "default_video_quality" },
        { PAGE_PRIVACY, "disable_analytics" },
        { PAGE_CLEANUP, "page_cleanup" },
        { PAGE_CLEANUP, "hide_ads" },
        { PAGE_CLEANUP, "hide_search_ads" },
        { PAGE_CLEANUP, "hide_promo_banners" },
        { PAGE_CLEANUP, "hide_similar_channels" },
        { PAGE_CLEANUP, "hide_popular_apps" },
        { PAGE_CLEANUP, "hide_greeting_sticker" },
        { PAGE_CLEANUP, "hide_contacts_nag" },
        { PAGE_CLEANUP, "hide_drawer_promo" },
        { PAGE_APPEARANCE, "hide_stories" },
        { PAGE_APPEARANCE, "hide_upsells" },
        { PAGE_PRIVACY, "hide_phone_number" },
        { PAGE_PRIVACY, "clean_url_trackers" },
        { PAGE_PRIVACY, "open_links_external" },
        { PAGE_PRIVACY, "confirm_before_call" },
        { PAGE_SYSTEM, "backup_export" },
        { PAGE_SYSTEM, "backup_import" },
        { PAGE_SYSTEM, "disable_updates" },
        { PAGE_SYSTEM, "in_app_codes" },
        { PAGE_LOGS, "verbose_log" },
        { PAGE_LOGS, "log_save" },
        { PAGE_LOGS, "log_folder" },
        { PAGE_LOGS, "log_share" },
        { PAGE_LOGS, "log_crash" },
        { PAGE_CHAT_LIST, "cl_recount_counters" },
        { PAGE_LOGS, "log_clear" },
        { PAGE_CHATS, "quick_save_button" },
        { PAGE_CHATS, "smart_btn_icon" },
        { PAGE_CHATS, "smart_btn_surface" },
        { PAGE_CHATS, "extended_share_menu" },
        { PAGE_MESSAGE_MENU, "page_message_menu" },
        { PAGE_MESSAGE_MENU, "msg_menu_copy_part" },
        { PAGE_MESSAGE_MENU, "msg_menu_copy_photo" },
        { PAGE_MESSAGE_MENU, "msg_menu_details" },
        { PAGE_MESSAGE_MENU, "msg_menu_details_json" },
        { PAGE_MESSAGE_MENU, "msg_menu_repeat" },
        { PAGE_MESSAGE_MENU, "msg_menu_repeat_no_quote" },
        { PAGE_MESSAGE_MENU, "msg_menu_reply_pm" },
        { PAGE_MESSAGE_MENU, "msg_menu_bookmarks" },
        { PAGE_MESSAGE_MENU, "msg_menu_bookmarks_open" },
        { PAGE_MESSAGE_MENU, "msg_menu_hide_for_me" },
        { PAGE_MESSAGE_MENU, "msg_menu_hide_reset" },
        { PAGE_PRIVACY, "bypass_restrictions" },
        { PAGE_PRIVACY, "anti_delete_messages" },
        { PAGE_PRIVACY, "allow_screenshots" },
        { PAGE_PRIVACY, "disable_screenshot_notice" },
        { PAGE_MEDIA, "keep_videos_muted" },
        { PAGE_MEDIA, "enhanced_media_send_menu" },
        { PAGE_MEDIA, "clear_chat_cache" },
        { PAGE_MEDIA, "pause_video_prefetch" },
        { PAGE_MEDIA, "video_player_hud" },
        { PAGE_MEDIA, "double_tap_seek_step" },
        { PAGE_MEDIA, "media_play_gif_as_video" },
        { PAGE_AUTOPAUSE_MEDIA, "autopause_media" },
        { PAGE_AUTOPAUSE_MEDIA, "autopause_video" },
        { PAGE_AUTOPAUSE_MEDIA, "autopause_round" },
        { PAGE_AUTOPAUSE_MEDIA, "autopause_voice" },
        { PAGE_AUTOPAUSE_MEDIA, "autopause_on_bg" },
        { PAGE_AUTOPAUSE_MEDIA, "autopause_on_lock" },
    };

    private static String mapToHubSection(String pageId) {
        if (PAGE_CLEANUP.equals(pageId)) return PAGE_APPEARANCE;
        if (PAGE_BOTTOM_BAR.equals(pageId)) return PAGE_CHAT_LIST;
        if (PAGE_SEND_CONFIRM.equals(pageId) || PAGE_MESSAGE_MENU.equals(pageId)) return PAGE_CHATS;
        if (PAGE_AUTODL_WHITELIST.equals(pageId) || PAGE_VIDEO_QUALITY.equals(pageId) || PAGE_AUTOPAUSE_MEDIA.equals(pageId)) return PAGE_MEDIA;
        return pageId;
    }

    private static boolean hasAutoDotForSection(Context ctx, String sectionPage) {
        if (ctx == null || sectionPage == null) return false;
        for (String[] entry : AUTO_DOT_SETTINGS_CATALOG) {
            if (sectionPage.equals(mapToHubSection(entry[0]))
                    && VortexGramPrefs.isAutoDotActiveForKey(ctx, entry[1])) {
                return true;
            }
        }
        return false;
    }

    public static boolean hasAnyAutoDotInSettings(Context ctx) {
        if (ctx == null) return false;
        for (String[] entry : AUTO_DOT_SETTINGS_CATALOG) {
            if (VortexGramPrefs.isAutoDotActiveForKey(ctx, entry[1])) {
                return true;
            }
        }
        return false;
    }

    private View buildSearchResultsView(String rawQuery) {
        String q = rawQuery.toLowerCase(Locale.ROOT);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        LinearLayout card = VortexGramOneUi.createCard(this);
        int count = 0;

        String[][] items = new String[][] {
            { PAGE_APPEARANCE, VortexGramLocales.t(this, "app_icon"), "app icon launcher color иконка приложения значок лаунчер цвет" },
            { PAGE_APPEARANCE, VortexGramLocales.t(this, "notif_icon"), "notification icon status bar значок уведомлений статус бар" },
            { PAGE_APPEARANCE, VortexGramLocales.t(this, "material_you"), "material you monet dynamic system colors palette цвета системы палитра обоев" },
            { PAGE_APPEARANCE, VortexGramLocales.t(this, "amoled_black"), "amoled black dark theme черный темная тема" },
            { PAGE_APPEARANCE, VortexGramLocales.t(this, "use_system_font"), "system font typeface roboto samsungone системный шрифт" },
            { PAGE_APPEARANCE, VortexGramLocales.t(this, "exact_counters"), "exact counters numbers 12k точные счетчики числа" },
            { PAGE_APPEARANCE, VortexGramLocales.t(this, "show_seconds"), "seconds time timestamp секунды время" },
            { PAGE_APPEARANCE, VortexGramLocales.t(this, "floating_date_full"), "floating date time scroll year month day hour minute плавающая дата время прокрутка год месяц день часы минуты" },
            { PAGE_APPEARANCE, VortexGramLocales.t(this, "show_peer_id"), "peer id user chat channel profile copy айди профиль копировать" },
            { PAGE_APPEARANCE, VortexGramLocales.t(this, "show_dc_in_profile"), "dc datacenter server profile датацентр сервер профиль" },
            { PAGE_CHATS, VortexGramLocales.t(this, "normal_paste"), "paste plain text format formatting clipboard вставка обычный текст форматирование буфер" },
            { PAGE_CHATS, VortexGramLocales.t(this, "open_links_no_confirm"), "link url open confirm dialog phishing ссылка открыть подтверждение фишинг" },
            { PAGE_CHATS, VortexGramLocales.t(this, "back_after_pinned_jump"), "back pinned message reply quote chain jump return назад закреп закрепленное ответ цитата цепочка возврат" },
            { PAGE_MEDIA, VortexGramLocales.t(this, "hide_camera_tile"), "camera tile gallery attach photo скрыть камера галерея вложения" },
            { PAGE_APPEARANCE, VortexGramLocales.t(this, "local_premium"), "premium translate autotranslate icons премиум автоперевод иконки" },
            { PAGE_APPEARANCE, VortexGramLocales.t(this, "translate_own_messages"), "translate own outgoing my messages перевод мои исходящие сообщения автоперевод" },
            { PAGE_APPEARANCE, VortexGramLocales.t(this, "highlight_days"), "highlight dot days подсветка" },
            { PAGE_APPEARANCE, VortexGramLocales.t(this, "mark_all_viewed"), "clear dots viewed просмотрено" },
            { PAGE_CHATS, VortexGramLocales.t(this, "auto_expand_quotes"), "quote quotes expand цитаты разворачивать" },
            { PAGE_CHATS, VortexGramLocales.t(this, "disable_chat_swipe"), "swipe archive chat свайп архив" },
            { PAGE_CHATS, VortexGramLocales.t(this, "disable_next_channel"), "next channel pull jump следующий канал автопереход" },
            { PAGE_CHATS, VortexGramLocales.t(this, "disable_next_topic"), "next topic forum pull jump следующий топик форум автопереход" },
            { PAGE_CHAT_LIST, VortexGramLocales.t(this, "disable_pull_to_archive"), "pull archive hidden chats потягивание архив скрытый" },
            { PAGE_CHATS, VortexGramLocales.t(this, "disable_double_tap"), "double tap reaction emoji реакции двойной тап" },
            { PAGE_CHATS, VortexGramLocales.t(this, "forward_no_author"), "forward no author sender anonymous пересылка без автора" },
            { PAGE_CHATS, VortexGramLocales.t(this, "pinned_menu_enabled"), "pinned menu chat toggle hide show закреп меню чата скрыть показать" },
            { PAGE_CHATS, VortexGramLocales.t(this, "hide_pinned_messages"), "pinned message hide all global group channel закрепленные сообщения скрыть все глобально" },
            { PAGE_CHATS, VortexGramLocales.t(this, "hide_keyboard_on_scroll"), "keyboard hide scroll chat клавиатура скрыть прокрутка" },
            { PAGE_CHAT_LIST, VortexGramLocales.t(this, "always_add_to_folder"), "folder add to folder папка добавить в папку" },
            { PAGE_CHAT_LIST, VortexGramLocales.t(this, "cyclic_folders"), "cyclic folders loop tabs swipe циклическая смена папок папки" },
            { PAGE_CHAT_LIST, VortexGramLocales.t(this, "oneui_folder_chip"), "one ui folder tab chip border glass active highlight стиль папок обводка чип активная вкладка" },
            { PAGE_CHAT_LIST, VortexGramLocales.t(this, "cl_header_downloads"), "downloads header button ring counter загрузки кнопка шапка" },
            { PAGE_CHAT_LIST, VortexGramLocales.t(this, "cl_header_proxy"), "proxy ping header button speed прокси пинг кнопка шапка" },
            { PAGE_CHAT_LIST, VortexGramLocales.t(this, "cl_bottom_bar"), "bottom bar navigation tabs compact scroll hide contacts news reorder order drag spacing нижняя панель вкладки контакты новости скрыть компактная порядок перетаскивание расстояния" },
            { PAGE_CHAT_LIST, VortexGramLocales.t(this, "cl_bottom_bar_long_tap"), "bottom bar long tap quick menu archive folders accounts долгий тап быстрые действия" },
            { PAGE_CHAT_LIST, VortexGramLocales.t(this, "cl_hide_chat_fab"), "hide fab floating button new chat pencil скрыть кнопку нового чата карандаш" },
            { PAGE_CHAT_LIST, VortexGramLocales.t(this, "cl_hide_stories_fab"), "hide stories camera fab floating button скрыть кнопку камеры историй" },
            { PAGE_CHAT_LIST, VortexGramLocales.t(this, "cl_folder_tab_style"), "folder tab style icons text emoji папки вкладки стиль иконки текст" },
            { PAGE_CHAT_LIST, VortexGramLocales.t(this, "cl_start_folder"), "start default folder open launch стартовая папка по умолчанию" },
            { PAGE_CHAT_LIST, VortexGramLocales.t(this, "cl_hide_all_chats"), "hide all chats folder tab скрыть все чаты вкладка" },
            { PAGE_CHAT_LIST, VortexGramLocales.t(this, "cl_archive_as_tab"), "archive tab folder separate архив отдельная вкладка папка" },
            { PAGE_CHAT_LIST, VortexGramLocales.t(this, "cl_folder_unread_mode"), "unread counter badge muted folders счетчики непрочитанные заглушенные папки" },
            { PAGE_CHAT_LIST, VortexGramLocales.t(this, "cl_folders_at_bottom"), "folder tabs bottom bar layout вкладки папок внизу экрана" },
            { PAGE_CHAT_LIST, VortexGramLocales.t(this, "cl_unread_first"), "unread chats first top unmuted непрочитанные первыми сверху незаглушенные" },
            { PAGE_CHAT_LIST, VortexGramLocales.t(this, "cl_recent_chats_bar"), "recent chats floating glass button switch недавние чаты парящая кнопка переключение" },
            { PAGE_CHAT_LIST, VortexGramLocales.t(this, "cl_recent_chats_count"), "recent chats count limit avatars количество недавних чатов аватарки" },
            { PAGE_SEND_CONFIRM, VortexGramLocales.t(this, "page_send_confirm"), "confirm send accidental tap подтверждение отправки случайные тапы" },
            { PAGE_SEND_CONFIRM, VortexGramLocales.t(this, "confirm_send_sticker"), "confirm sticker send подтверждение стикеры" },
            { PAGE_SEND_CONFIRM, VortexGramLocales.t(this, "confirm_send_gif"), "confirm gif animation send подтверждение гиф анимация" },
            { PAGE_SEND_CONFIRM, VortexGramLocales.t(this, "confirm_send_voice"), "confirm voice audio record send подтверждение голосовые аудио" },
            { PAGE_SEND_CONFIRM, VortexGramLocales.t(this, "confirm_send_video_note"), "confirm video note round circle send подтверждение кружки видеосообщения" },
            { PAGE_SEND_CONFIRM, VortexGramLocales.t(this, "confirm_send_photo"), "confirm photo image picture send подтверждение фото картинка" },
            { PAGE_CHATS, VortexGramLocales.t(this, "collapse_long_posts"), "collapse long posts read more show more fold lines сворачивать длинные посты показать полностью свернуть строки" },
            { PAGE_CHATS, VortexGramLocales.t(this, "collapse_long_posts_lines"), "collapse long posts threshold lines count порог строк сворачивание длинные посты" },
            { PAGE_APPEARANCE, VortexGramLocales.t(this, "sticker_size"), "sticker size scale percent slider стикер размер масштаб ползунок проценты" },
            { PAGE_APPEARANCE, VortexGramLocales.t(this, "hide_time_on_stickers"), "hide time stickers date checkmarks views скрыть время стикеры дата галочки просмотры" },
            { PAGE_MEDIA, VortexGramLocales.t(this, "rear_camera_video_notes"), "rear back camera video notes round кружки задняя камера видеосообщения" },
            { PAGE_MEDIA, VortexGramLocales.t(this, "rv_native_60fps"), "60 fps round video notes native camera кружки 60 кадров частота камера" },
            { PAGE_MEDIA, VortexGramLocales.t(this, "rv_fps_setting"), "fps 30 60 frame rate round video кружки частота кадров" },
            { PAGE_MEDIA, VortexGramLocales.t(this, "rv_output_res"), "480p 360p resolution round video кружки разрешение выхода" },
            { PAGE_MEDIA, VortexGramLocales.t(this, "rv_camera_res"), "camera resolution high medium low round video кружки разрешение камеры" },
            { PAGE_MEDIA, VortexGramLocales.t(this, "rv_bitrate"), "bitrate mbps round video кружки битрейт видео" },
            { PAGE_MEDIA, VortexGramLocales.t(this, "voice_rnnoise"), "rnnoise noise suppression voice audio шумоподавление голосовые гс" },
            { PAGE_CHAT_LIST, VortexGramLocales.t(this, "forum_view_mode"), "forum tabs topics list normal chat вид форумов вкладки список тем обычный чат" },
            { PAGE_CHATS, VortexGramLocales.t(this, "disable_channel_mute_btn"), "channel mute unmute button disable звук канала кнопка неактивная" },
            { PAGE_CHATS, VortexGramLocales.t(this, "hide_channel_search_btn"), "channel search button bottom bar hide поиск кнопка канал нижняя панель скрыть" },
            { PAGE_CHATS, VortexGramLocales.t(this, "hide_channel_gift_btn"), "channel gift stars button hide подарок звёзды канал скрыть" },
            { PAGE_CHATS, VortexGramLocales.t(this, "hide_channel_suggest_btn"), "channel suggest direct messages hide предложить сообщения канал скрыть" },
            { PAGE_CHATS, VortexGramLocales.t(this, "hide_blocked_messages"), "blocked users messages groups hide заблокированные сообщения группы скрыть" },
            { PAGE_PRIVACY, VortexGramLocales.t(this, "clear_webview_cookies"), "webview cookies mini apps cache очистить куки вебвью мини приложения" },
            { PAGE_MEDIA, VortexGramLocales.t(this, "original_filename"), "original filename document save file имя файла документы сохранение" },
            { PAGE_MEDIA, VortexGramLocales.t(this, "voice_in_full_player"), "voice audio full player music голосовые полный плеер" },
            { PAGE_MEDIA, VortexGramLocales.t(this, "disable_auto_next_voice"), "voice round video note auto next play stop автопереход голосовые кружки видеокружки" },
            { PAGE_MEDIA, VortexGramLocales.t(this, "disable_proximity_sensor"), "proximity sensor ear screen voice round датчик приближения ухо экран голосовые кружки" },
            { PAGE_MEDIA, VortexGramLocales.t(this, "vortex_audio_player_setting"), "vortex player music audio spotify fullscreen speed queue плеер музыка скорость очередь обложка" },
            { PAGE_MEDIA, VortexGramLocales.t(this, "audio_wave_reactive_setting"), "wave seekbar beat audio reactive visualizer music player волна ползунок ритм бас звук плеер" },
            { PAGE_MEDIA, VortexGramLocales.t(this, "lockscreen_player_setting"), "lockscreen player samsung music screen off cover lyrics экран блокировки плеер музыка обложка" },
            { PAGE_MEDIA, VortexGramLocales.t(this, "audio_sleep_timer_setting"), "sleep timer audio music player fade pause таймер сна музыка плеер пауза затухание" },
            { PAGE_MEDIA, VortexGramLocales.t(this, "audio_lyrics_setting"), "lyrics song text lrclib synced audio player текст песни слова музыка плеер" },
            { PAGE_MEDIA, VortexGramLocales.t(this, "faster_downloads"), "faster download speed boost 512 8 ускорение загрузок скорость" },
            { PAGE_MEDIA, VortexGramLocales.t(this, "fast_upload"), "fast upload 4x speed boost 512 8 ускорение отправки загрузка файлов" },
            { PAGE_LOGS, VortexGramLocales.t(this, "safe_mode_title"), "safe mode pause disable recovery troubleshooting безопасный режим пауза восстановление" },
            { PAGE_MEDIA, VortexGramLocales.t(this, "photo_hd_default"), "hd photo quality 2560 high resolution фото качество оригинал" },
            { PAGE_MEDIA, VortexGramLocales.t(this, "autodownload_whitelist"), "auto download whitelist channel media автозагрузка каналы белый список" },
            { PAGE_VIDEO_QUALITY, VortexGramLocales.t(this, "default_video_quality"), "video quality best auto 1080p 720p 480p 360p 240p качество видео лучшее авто" },
            { PAGE_PRIVACY, VortexGramLocales.t(this, "disable_analytics"), "analytics telemetry log аналитика телеметрия" },
            { PAGE_CLEANUP, VortexGramLocales.t(this, "page_cleanup"), "cleanup ads promo noise чистка реклама промо шум" },
            { PAGE_CLEANUP, VortexGramLocales.t(this, "hide_ads"), "ads sponsored video channel реклама каналы" },
            { PAGE_CLEANUP, VortexGramLocales.t(this, "hide_search_ads"), "search ads sponsored peers реклама поиск" },
            { PAGE_CLEANUP, VortexGramLocales.t(this, "hide_promo_banners"), "promo banner proxy channel sponsor промо баннеры прокси канал" },
            { PAGE_CLEANUP, VortexGramLocales.t(this, "hide_similar_channels"), "similar channels recommendations похожие каналы рекомендации" },
            { PAGE_CLEANUP, VortexGramLocales.t(this, "hide_popular_apps"), "popular apps mini apps bots популярные приложения мини боты" },
            { PAGE_CLEANUP, VortexGramLocales.t(this, "hide_greeting_sticker"), "greeting sticker empty new chat стикер приветствие новый чат" },
            { PAGE_CLEANUP, VortexGramLocales.t(this, "hide_contacts_nag"), "contacts sync banner nag контакты синхронизация баннер" },
            { PAGE_CLEANUP, VortexGramLocales.t(this, "hide_drawer_promo"), "invite friends telegram features menu пригласить друзей возможности" },
            { PAGE_APPEARANCE, VortexGramLocales.t(this, "hide_stories"), "stories истории" },
            { PAGE_APPEARANCE, VortexGramLocales.t(this, "hide_upsells"), "premium stars gifts промо звезды подарки" },
            { PAGE_PRIVACY, VortexGramLocales.t(this, "hide_phone_number"), "phone number hide номер телефона скрыть" },
            { PAGE_PRIVACY, VortexGramLocales.t(this, "clean_url_trackers"), "utm url link tracker fbclid gclid ссылки трекеры очистка" },
            { PAGE_PRIVACY, VortexGramLocales.t(this, "open_links_external"), "external browser links url внешний браузер ссылки" },
            { PAGE_PRIVACY, VortexGramLocales.t(this, "confirm_before_call"), "confirm call audio video звонок подтверждение" },
            { PAGE_SYSTEM, VortexGramLocales.t(this, "backup_export"), "backup export json save settings bookmarks hidden бэкап экспорт сохранить настройки закладки скрытые" },
            { PAGE_SYSTEM, VortexGramLocales.t(this, "backup_import"), "backup import restore json load settings bookmarks hidden бэкап импорт восстановить настройки закладки скрытые" },
            { PAGE_SYSTEM, VortexGramLocales.t(this, "disable_updates"), "update telegram.org обновления" },
            { PAGE_SYSTEM, VortexGramLocales.t(this, "in_app_codes"), "login passkey sms code вход коды" },
            { PAGE_LOGS, VortexGramLocales.t(this, "verbose_log"), "debug log battery логи батарея" },
            { PAGE_LOGS, VortexGramLocales.t(this, "log_save"), "download export log экспорт" },
            { PAGE_LOGS, VortexGramLocales.t(this, "log_folder"), "folder path crash emergency папка путь лог аварийный" },
            { PAGE_LOGS, VortexGramLocales.t(this, "log_share"), "share log поделиться" },
            { PAGE_LOGS, VortexGramLocales.t(this, "log_crash"), "crash error сбой ошибка" },
            { PAGE_CHAT_LIST, VortexGramLocales.t(this, "cl_recount_counters"), "recalculate counters unread badge folders пересчитать счётчики непрочитанные папки" },
            { PAGE_LOGS, VortexGramLocales.t(this, "log_clear"), "clear delete logs очистить удалить логи" },
        };

        if (VortexGramHooks.isExtendedMessageActionsPatched()) {
            String[][] extMsgItems = new String[][] {
                { PAGE_CHATS, VortexGramLocales.t(this, "quick_save_button"), "smart action button quick save share cloud saved messages forward умная кнопка избранное облачко поделиться" },
                { PAGE_CHATS, VortexGramLocales.t(this, "smart_btn_icon"), "smart button icon cloud arrow solid outline иконка умной кнопки облачко стрелка" },
                { PAGE_CHATS, VortexGramLocales.t(this, "smart_btn_surface"), "smart button glass liquid monet surface color стекло цвет кнопки жидкое" },
                { PAGE_CHATS, VortexGramLocales.t(this, "extended_share_menu"), "extended share menu forward author caption folders list grid расширенное меню поделиться пересылка автор текст папки список сетка" },
                { PAGE_MESSAGE_MENU, VortexGramLocales.t(this, "page_message_menu"), "message menu context actions copy part photo details json меню сообщения контекстное" },
                { PAGE_MESSAGE_MENU, VortexGramLocales.t(this, "msg_menu_copy_part"), "copy part selection text fragment копировать часть текста фрагмент" },
                { PAGE_MESSAGE_MENU, VortexGramLocales.t(this, "msg_menu_copy_photo"), "copy photo image clipboard копировать фото картинку буфер обмена" },
                { PAGE_MESSAGE_MENU, VortexGramLocales.t(this, "msg_menu_details"), "message details id date dc cover video детали сообщения дата обложка видео" },
                { PAGE_MESSAGE_MENU, VortexGramLocales.t(this, "msg_menu_details_json"), "json dump mtproto tlrpc details дамп детали" },
                { PAGE_MESSAGE_MENU, VortexGramLocales.t(this, "msg_menu_repeat"), "repeat message resend album повторить сообщение альбом" },
                { PAGE_MESSAGE_MENU, VortexGramLocales.t(this, "msg_menu_repeat_no_quote"), "repeat without author quote без автора цитата повторить" },
                { PAGE_MESSAGE_MENU, VortexGramLocales.t(this, "msg_menu_reply_pm"), "reply private message pm dm group ответить в личку лс группа" },
                { PAGE_MESSAGE_MENU, VortexGramLocales.t(this, "msg_menu_bookmarks"), "bookmarks local save message jump закладки локальные сохранить" },
                { PAGE_MESSAGE_MENU, VortexGramLocales.t(this, "msg_menu_bookmarks_open").replace("%d", Integer.toString(VortexGramMessageMenu.getBookmarksCount(this))), "open bookmarks list manager открыть закладки список менеджер" },
                { PAGE_MESSAGE_MENU, VortexGramLocales.t(this, "msg_menu_hide_for_me"), "hide for me local delete message album скрыть для меня локально удалить сообщение альбом" },
                { PAGE_MESSAGE_MENU, VortexGramLocales.t(this, "msg_menu_hide_reset").replace("%d", Integer.toString(VortexGramMessageMenu.getHiddenMessagesCount(this))), "reset hidden messages unhide restore show сбросить скрытые сообщения показать вернуть" },
            };
            for (final String[] it : extMsgItems) {
                if ((it[1] + " " + it[2]).toLowerCase(Locale.ROOT).contains(q)) {
                    if (count > 0) card.addView(VortexGramOneUi.createDivider(this));
                    card.addView(VortexGramOneUi.createActionRow(this, it[1], getSearchPageLabel(it[0]), false, v -> { hideKeyboard(); openedFromSearch = true; showPage(it[0], true, false, it[1]); }));
                    count++;
                }
            }
        }

        if (VortexGramHooks.isRestrictionsPatched()) {
            String[][] restItems = new String[][] {
                { PAGE_PRIVACY, VortexGramLocales.t(this, "bypass_restrictions"), "bypass restrictions noforwards copy save forward channel обход ограничений копирование сохранение пересылка каналы" },
                { PAGE_PRIVACY, VortexGramLocales.t(this, "anti_delete_messages"), "anti delete deleted messages history mark антиудаление удаленные сообщения пометка" },
                { PAGE_PRIVACY, VortexGramLocales.t(this, "allow_screenshots"), "screenshots flag secure screen record protected скриншоты запись экрана запрет" },
                { PAGE_PRIVACY, VortexGramLocales.t(this, "disable_screenshot_notice"), "screenshot notification anti скриншот уведомление" },
            };
            for (final String[] it : restItems) {
                if ((it[1] + " " + it[2]).toLowerCase(Locale.ROOT).contains(q)) {
                    if (count > 0) card.addView(VortexGramOneUi.createDivider(this));
                    card.addView(VortexGramOneUi.createActionRow(this, it[1], getSearchPageLabel(it[0]), false, v -> { hideKeyboard(); openedFromSearch = true; showPage(it[0], true, false, it[1]); }));
                    count++;
                }
            }
        }

        if (VortexGramMediaTools.isMediaEnhancerPatched()) {
            String[][] mediaEnhItems = new String[][] {
                { PAGE_MEDIA, VortexGramLocales.t(this, "keep_videos_muted"), "mute video silent start muted volume photo viewer без звука открывать видео громкость" },
            { PAGE_MEDIA, VortexGramLocales.t(this, "enhanced_media_send_menu"), "send video as round video note circle кружок видеокружок отправить видео кружком" },
            { PAGE_MEDIA, VortexGramLocales.t(this, "clear_chat_cache"), "clear chat cache profile storage clean очистить кэш чата профиль память" },
            { PAGE_MEDIA, VortexGramLocales.t(this, "pause_video_prefetch"), "pause video prefetch stop buffering traffic battery пауза видео предзагрузка буфер трафик" },
            { PAGE_MEDIA, VortexGramLocales.t(this, "video_player_hud"), "video player hud speed buffer overlay индикатор скорость буфер видео плеер" },
            { PAGE_MEDIA, VortexGramLocales.t(this, "double_tap_seek_step"), "double tap seek step rewind forward 5 10 15 30 шаг перемотки двойной тап видео" },
            { PAGE_MEDIA, VortexGramLocales.t(this, "media_play_gif_as_video"), "gif video player seekbar pause speed гиф видеоплеер перемотка пауза скорость" },
                { PAGE_AUTOPAUSE_MEDIA, VortexGramLocales.t(this, "autopause_media"), "autopause pause background lock minimize автопауза сворачивание блокировка выход" },
                { PAGE_AUTOPAUSE_MEDIA, VortexGramLocales.t(this, "autopause_video"), "autopause video pip viewer автопауза видео" },
                { PAGE_AUTOPAUSE_MEDIA, VortexGramLocales.t(this, "autopause_round"), "autopause round video note кружок кружки видеосообщения автопауза" },
                { PAGE_AUTOPAUSE_MEDIA, VortexGramLocales.t(this, "autopause_voice"), "autopause voice audio голосовые сообщения автопауза" },
                { PAGE_AUTOPAUSE_MEDIA, VortexGramLocales.t(this, "autopause_on_bg"), "autopause minimize background home switch app сворачивание фон выход" },
                { PAGE_AUTOPAUSE_MEDIA, VortexGramLocales.t(this, "autopause_on_lock"), "autopause screen lock off power button блокировка экран выключение" },
            };
            for (final String[] it : mediaEnhItems) {
                if ((it[1] + " " + it[2]).toLowerCase(Locale.ROOT).contains(q)) {
                    if (count > 0) card.addView(VortexGramOneUi.createDivider(this));
                    card.addView(VortexGramOneUi.createActionRow(this, it[1], getSearchPageLabel(it[0]), false, v -> { hideKeyboard(); openedFromSearch = true; showPage(it[0], true, false, it[1]); }));
                    count++;
                }
            }
        }
                for (final String[] it : items) {
            if ((it[1] + " " + it[2]).toLowerCase(Locale.ROOT).contains(q)) {
                if (count > 0) card.addView(VortexGramOneUi.createDivider(this));
                card.addView(VortexGramOneUi.createActionRow(this, it[1], getSearchPageLabel(it[0]), false, v -> { hideKeyboard(); openedFromSearch = true; showPage(it[0], true, false, it[1]); }));
                count++;
            }
        }
        if (count > 0) {
            body.addView(card);
        }
        return wrapScroll(body);
    }

    private String getFolderTabStyleLabel() {
        int s = VortexGramPrefs.getFolderTabStyle(this);
        if (s == VortexGramChatList.FOLDER_STYLE_ICONS_ONLY) return VortexGramLocales.t(this, "cl_folder_style_icons");
        if (s == VortexGramChatList.FOLDER_STYLE_TEXT_ONLY) return VortexGramLocales.t(this, "cl_folder_style_text");
        return VortexGramLocales.t(this, "cl_folder_style_both");
    }

    private void showSmartBtnIconDialog() {
        final String[] labels = {
            VortexGramLocales.t(this, "smart_btn_icon_solid"),
            VortexGramLocales.t(this, "smart_btn_icon_outline")
        };
        VortexGramPrefs.beginRawRead(); int cur; try { cur = VortexGramPrefs.getSmartBtnIcon(this); } finally { VortexGramPrefs.endRawRead(); }
        new AlertDialog.Builder(this)
            .setTitle(VortexGramLocales.t(this, "smart_btn_icon"))
            .setSingleChoiceItems(labels, cur, (d, which) -> {
                if (which == VortexGramPrefs.SMART_ICON_SOLID_CUTOUT || which == VortexGramPrefs.SMART_ICON_OUTLINE_ARROW) {
                    VortexGramPrefs.setSmartBtnIcon(this, which);
                    VortexGramLogManager.i(this, "smart_btn_icon=" + (which == VortexGramPrefs.SMART_ICON_OUTLINE_ARROW ? "outline" : "solid"));
                    d.dismiss();
                    showPage(PAGE_CHATS, false, false);
                }
            })
            .setNegativeButton(VortexGramLocales.t(this, "btn_close"), null)
            .show();
    }

    private void showSmartBtnSurfaceDialog() {
        final String[] labels = {
            VortexGramLocales.t(this, "smart_btn_surface_neutral"),
            VortexGramLocales.t(this, "smart_btn_surface_monet")
        };
        VortexGramPrefs.beginRawRead(); int cur; try { cur = VortexGramPrefs.getSmartBtnSurface(this); } finally { VortexGramPrefs.endRawRead(); }
        new AlertDialog.Builder(this)
            .setTitle(VortexGramLocales.t(this, "smart_btn_surface"))
            .setSingleChoiceItems(labels, cur, (d, which) -> {
                if (which == VortexGramPrefs.SMART_SURFACE_LIQUID_GLASS || which == VortexGramPrefs.SMART_SURFACE_MONET_GLASS) {
                    VortexGramPrefs.setSmartBtnSurface(this, which);
                    VortexGramLogManager.i(this, "smart_btn_surface=" + (which == VortexGramPrefs.SMART_SURFACE_MONET_GLASS ? "monet" : "neutral"));
                    d.dismiss();
                    showPage(PAGE_CHATS, false, false);
                }
            })
            .setNegativeButton(VortexGramLocales.t(this, "btn_close"), null)
            .show();
    }


    private String getStoriesModeLabel() {
        int m = VortexGramPrefs.getStoriesMode(this);
        if (m == VortexGramPrefs.STORIES_MODE_MENU) return VortexGramLocales.t(this, "stories_mode_menu");
        if (m == VortexGramPrefs.STORIES_MODE_HIDE) return VortexGramLocales.t(this, "stories_mode_hide");
        return VortexGramLocales.t(this, "stories_mode_show");
    }

    private void showStoriesModeDialog() {
        final String[] labels = {
            VortexGramLocales.t(this, "stories_mode_show"),
            VortexGramLocales.t(this, "stories_mode_menu"),
            VortexGramLocales.t(this, "stories_mode_hide")
        };
        VortexGramPrefs.beginRawRead(); int cur; try { cur = VortexGramPrefs.getStoriesMode(this); } finally { VortexGramPrefs.endRawRead(); }
        new AlertDialog.Builder(this)
            .setTitle(VortexGramLocales.t(this, "hide_stories"))
            .setSingleChoiceItems(labels, cur, (d, which) -> {
                if (which >= 0 && which < labels.length) {
                    VortexGramPrefs.setStoriesMode(this, which);
                    VortexGramHooks.resetStoriesTempRevealed();
                    VortexGramLogManager.i(this, "stories_mode=" + which);
                    VortexGramChatList.refreshDialogsStoriesVisibility();
                    d.dismiss();
                    showPage(PAGE_APPEARANCE, false, false);
                }
            })
            .setNegativeButton(VortexGramLocales.t(this, "btn_close"), null)
            .show();
    }

    private String getForumViewModeLabel() {
        switch (VortexGramPrefs.getForumViewMode(this)) {
            case VortexGramPrefs.FORUM_VIEW_TOPICS_LIST:
                return VortexGramLocales.t(this, "forum_view_topics_list");
            case VortexGramPrefs.FORUM_VIEW_NORMAL_CHAT:
                return VortexGramLocales.t(this, "forum_view_normal_chat");
            case VortexGramPrefs.FORUM_VIEW_TABS:
                return VortexGramLocales.t(this, "forum_view_tabs");
            case VortexGramPrefs.FORUM_VIEW_DEFAULT:
            default:
                return VortexGramLocales.t(this, "forum_view_default");
        }
    }

    private void showSafeModeDialog() {
        if (VortexGramPrefs.isSafeModeActive()) {
            new AlertDialog.Builder(this)
                .setTitle(VortexGramLocales.t(this, "safe_mode_active_title"))
                .setMessage(VortexGramLocales.t(this, "safe_mode_exit_confirm"))
                .setPositiveButton(VortexGramLocales.t(this, "safe_mode_restart_btn"), (d, w) -> restartTelegram())
                .setNegativeButton(VortexGramLocales.t(this, "btn_close"), null)
                .show();
            return;
        }
        new AlertDialog.Builder(this)
            .setTitle(VortexGramLocales.t(this, "safe_mode_title"))
            .setMessage(VortexGramLocales.t(this, "safe_mode_confirm"))
            .setPositiveButton(VortexGramLocales.t(this, "safe_mode_enable_btn"), (d, w) -> {
                VortexGramPrefs.armSafeModeNextLaunch(this);
                VortexGramLogManager.i(this, "[SafeMode] armed for next launch");
                restartTelegram();
            })
            .setNegativeButton(VortexGramLocales.t(this, "btn_close"), null)
            .show();
    }

    private void showForumViewModeDialog() {
        final String[] labels = {
            VortexGramLocales.t(this, "forum_view_default"),
            VortexGramLocales.t(this, "forum_view_topics_list"),
            VortexGramLocales.t(this, "forum_view_normal_chat"),
            VortexGramLocales.t(this, "forum_view_tabs")
        };
        VortexGramPrefs.beginRawRead(); int cur; try { cur = VortexGramPrefs.getForumViewMode(this); } finally { VortexGramPrefs.endRawRead(); }
        new AlertDialog.Builder(this)
            .setTitle(VortexGramLocales.t(this, "forum_view_mode"))
            .setSingleChoiceItems(labels, cur, (d, which) -> {
                if (which >= 0 && which < labels.length) {
                    VortexGramPrefs.setForumViewMode(this, which);
                    VortexGramMediaTools.setForceForumTabs(this, which == VortexGramPrefs.FORUM_VIEW_TABS);
                    VortexGramLogManager.i(this, "forum_view_mode=" + which);
                    d.dismiss();
                    showPage(PAGE_CHAT_LIST, false, false);
                }
            })
            .setNegativeButton(VortexGramLocales.t(this, "btn_close"), null)
            .show();
    }

    private void showFolderTabStyleDialog() {
        final String[] labels = {
            VortexGramLocales.t(this, "cl_folder_style_both"),
            VortexGramLocales.t(this, "cl_folder_style_icons"),
            VortexGramLocales.t(this, "cl_folder_style_text")
        };
        VortexGramPrefs.beginRawRead(); int cur; try { cur = VortexGramPrefs.getFolderTabStyle(this); } finally { VortexGramPrefs.endRawRead(); }
        new AlertDialog.Builder(this)
            .setTitle(VortexGramLocales.t(this, "cl_folder_tab_style"))
            .setSingleChoiceItems(labels, cur, (d, which) -> {
                if (which >= 0 && which < labels.length) {
                    VortexGramPrefs.setFolderTabStyle(this, which);
                    VortexGramLogManager.i(this, "folder_tab_style=" + which);
                    VortexGramChatList.refreshFolderTabs(this);
                    d.dismiss();
                    showPage(PAGE_CHAT_LIST, false, false);
                }
            })
            .setNegativeButton(VortexGramLocales.t(this, "btn_close"), null)
            .show();
    }

    private String getStartFolderLabel() {
        int id = VortexGramPrefs.getStartFolderId(this);
        if (id < 0) return VortexGramLocales.t(this, "cl_start_folder_default");
        java.util.ArrayList<VortexGramChatList.FolderEntry> list = VortexGramChatList.getAvailableFoldersForSettings(this);
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).id == id) return list.get(i).name;
        }
        return VortexGramLocales.t(this, "cl_start_folder_default");
    }

    private void showStartFolderDialog() {
        final java.util.ArrayList<VortexGramChatList.FolderEntry> folders = VortexGramChatList.getAvailableFoldersForSettings(this);
        final String[] labels = new String[folders.size() + 1];
        final int[] ids = new int[folders.size() + 1];
        labels[0] = VortexGramLocales.t(this, "cl_start_folder_default");
        ids[0] = -1;
        VortexGramPrefs.beginRawRead(); int cur; try { cur = VortexGramPrefs.getStartFolderId(this); } finally { VortexGramPrefs.endRawRead(); }
        int checkedIdx = 0;
        for (int i = 0; i < folders.size(); i++) {
            labels[i + 1] = folders.get(i).name;
            ids[i + 1] = folders.get(i).id;
            if (ids[i + 1] == cur) checkedIdx = i + 1;
        }
        new AlertDialog.Builder(this)
            .setTitle(VortexGramLocales.t(this, "cl_start_folder"))
            .setSingleChoiceItems(labels, checkedIdx, (d, which) -> {
                if (which >= 0 && which < ids.length) {
                    VortexGramPrefs.setStartFolderId(this, ids[which]);
                    VortexGramLogManager.i(this, "start_folder_id=" + ids[which]);
                    d.dismiss();
                    showPage(PAGE_CHAT_LIST, false, false);
                }
            })
            .setNegativeButton(VortexGramLocales.t(this, "btn_close"), null)
            .show();
    }

    private String getFolderUnreadModeLabel() {
        int m = VortexGramPrefs.getFolderUnreadMode(this);
        if (m == VortexGramChatList.FOLDER_UNREAD_UNMUTED) return VortexGramLocales.t(this, "cl_folder_unread_unmuted");
        if (m == VortexGramChatList.FOLDER_UNREAD_HIDDEN) return VortexGramLocales.t(this, "cl_folder_unread_hidden");
        return VortexGramLocales.t(this, "cl_folder_unread_std");
    }

    private void showFolderUnreadModeDialog() {
        final String[] labels = {
            VortexGramLocales.t(this, "cl_folder_unread_std"),
            VortexGramLocales.t(this, "cl_folder_unread_unmuted"),
            VortexGramLocales.t(this, "cl_folder_unread_hidden")
        };
        VortexGramPrefs.beginRawRead(); int cur; try { cur = VortexGramPrefs.getFolderUnreadMode(this); } finally { VortexGramPrefs.endRawRead(); }
        new AlertDialog.Builder(this)
            .setTitle(VortexGramLocales.t(this, "cl_folder_unread_mode"))
            .setSingleChoiceItems(labels, cur, (d, which) -> {
                if (which >= 0 && which < labels.length) {
                    VortexGramPrefs.setFolderUnreadMode(this, which);
                    VortexGramLogManager.i(this, "folder_unread_mode=" + which);
                    VortexGramChatList.refreshFolderTabs(this);
                    d.dismiss();
                    showPage(PAGE_CHAT_LIST, false, false);
                }
            })
            .setNegativeButton(VortexGramLocales.t(this, "btn_close"), null)
            .show();
    }

    private String getUnreadFirstLabel() {
        int m = VortexGramPrefs.getUnreadChatsFirstMode(this);
        if (m == VortexGramChatList.UNREAD_FIRST_ALL) return VortexGramLocales.t(this, "cl_unread_first_all");
        if (m == VortexGramChatList.UNREAD_FIRST_UNMUTED) return VortexGramLocales.t(this, "cl_unread_first_unmuted");
        return VortexGramLocales.t(this, "cl_unread_first_off");
    }

    private void showUnreadFirstDialog() {
        final String[] labels = {
            VortexGramLocales.t(this, "cl_unread_first_off"),
            VortexGramLocales.t(this, "cl_unread_first_all"),
            VortexGramLocales.t(this, "cl_unread_first_unmuted")
        };
        VortexGramPrefs.beginRawRead(); int cur; try { cur = VortexGramPrefs.getUnreadChatsFirstMode(this); } finally { VortexGramPrefs.endRawRead(); }
        new AlertDialog.Builder(this)
            .setTitle(VortexGramLocales.t(this, "cl_unread_first"))
            .setSingleChoiceItems(labels, cur, (d, which) -> {
                if (which >= 0 && which < labels.length) {
                    VortexGramPrefs.setUnreadChatsFirstMode(this, which);
                    VortexGramLogManager.i(this, "unread_chats_first=" + which);
                    VortexGramChatList.refreshUnreadFirst(this);
                    d.dismiss();
                    showPage(PAGE_CHAT_LIST, false, false);
                }
            })
            .setNegativeButton(VortexGramLocales.t(this, "btn_close"), null)
            .show();
    }

    private String getRecentChatsCountLabel() {
        int c = VortexGramPrefs.getRecentChatsCount(this);
        return VortexGramLocales.t(this, "cl_recent_chats_count_val").replace("%d", String.valueOf(c));
    }

    private void showRecentChatsCountDialog() {
        final int[] counts = { 5, 7, 10 };
        final String fmt = VortexGramLocales.t(this, "cl_recent_chats_count_val");
        final String[] labels = new String[counts.length];
        VortexGramPrefs.beginRawRead(); int cur; try { cur = VortexGramPrefs.getRecentChatsCount(this); } finally { VortexGramPrefs.endRawRead(); }
        int checkedIdx = 1;
        for (int i = 0; i < counts.length; i++) {
            labels[i] = fmt.replace("%d", String.valueOf(counts[i]));
            if (counts[i] == cur) checkedIdx = i;
        }
        new AlertDialog.Builder(this)
            .setTitle(VortexGramLocales.t(this, "cl_recent_chats_count"))
            .setSingleChoiceItems(labels, checkedIdx, (d, which) -> {
                if (which >= 0 && which < counts.length) {
                    VortexGramPrefs.setRecentChatsCount(this, counts[which]);
                    VortexGramLogManager.i(this, "recent_chats_count=" + counts[which]);
                    d.dismiss();
                    showPage(PAGE_CHAT_LIST, false, false);
                }
            })
            .setNegativeButton(VortexGramLocales.t(this, "btn_close"), null)
            .show();
    }

    private void showDoubleTapSeekDialog() {
        final int[] steps = { 5, 10, 15, 30 };
        final String fmt = VortexGramLocales.t(this, "double_tap_seek_sec_fmt");
        final String[] labels = new String[steps.length];
        VortexGramPrefs.beginRawRead(); int current; try { current = VortexGramPrefs.getDoubleTapSeekSec(this); } finally { VortexGramPrefs.endRawRead(); }
        int checkedIdx = 1;
        for (int i = 0; i < steps.length; i++) {
            labels[i] = fmt.replace("%d", String.valueOf(steps[i]));
            if (steps[i] == current) checkedIdx = i;
        }
        new AlertDialog.Builder(this)
            .setTitle(VortexGramLocales.t(this, "double_tap_seek_step"))
            .setSingleChoiceItems(labels, checkedIdx, (d, which) -> {
                if (which >= 0 && which < steps.length) {
                    VortexGramPrefs.setDoubleTapSeekSec(this, steps[which]);
                    VortexGramLogManager.i(this, "double_tap_seek_sec=" + steps[which]);
                    d.dismiss();
                    showPage(PAGE_MEDIA, false, false);
                }
            })
            .setNegativeButton(VortexGramLocales.t(this, "btn_close"), null)
            .show();
    }

    private void showLastCrashDialog() {
        String report = VortexGramLogManager.readLastCrash(this);
        VortexGramPrefs.setPendingCrashDialog(this, false);
        if (report == null || report.isEmpty()) {
            Toast.makeText(this, VortexGramLocales.t(this, "log_crash_empty"), Toast.LENGTH_SHORT).show();
            return;
        }
        new AlertDialog.Builder(this)
            .setTitle(VortexGramLocales.t(this, "log_crash"))
            .setMessage(report)
            .setPositiveButton(VortexGramLocales.t(this, "log_share"), (d, w) -> VortexGramLogManager.shareLog(this))
            .setNegativeButton(VortexGramLocales.t(this, "btn_close"), null)
            .show();
    }
}
