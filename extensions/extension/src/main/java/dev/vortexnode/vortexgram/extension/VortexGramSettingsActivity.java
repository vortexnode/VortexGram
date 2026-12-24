package dev.vortexnode.vortexgram.extension;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Process;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import java.util.Locale;

public class VortexGramSettingsActivity extends Activity {
    private static final String PAGE_HUB = "hub";
    private static final String PAGE_UI = "ui";
    private static final String PAGE_PRIVACY = "privacy";
    private static final String PAGE_UPDATES_LOGIN = "updates_login";
    private static final String PAGE_LOGS = "logs";

    private TextView headerTitleTv;
    private EditText searchEt;
    private FrameLayout pageHost;
    private LinearLayout restartBar;
    private boolean restartNeeded = false;
    private String currentPage = PAGE_HUB;
    private OnBackInvokedCallback backCallback;
    private boolean backCallbackRegistered = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        VortexGramPrefs.init(this);
        buildShell();
        setupPredictiveBack();
        showPage(PAGE_HUB, false, false);
    }

    @Override
    protected void onDestroy() {
        unregisterPredictiveBack();
        super.onDestroy();
    }

    private void setupPredictiveBack() {
        if (Build.VERSION.SDK_INT >= 33) {
            backCallback = () -> {
                if (!PAGE_HUB.equals(currentPage)) {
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

        // Centered header bar with back chevron on the left
        FrameLayout topBar = new FrameLayout(this);
        topBar.setPadding(
            VortexGramOneUi.dp(this, 8),
            VortexGramOneUi.dp(this, 10),
            VortexGramOneUi.dp(this, 8),
            VortexGramOneUi.dp(this, 8)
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
        FrameLayout.LayoutParams backLp = new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.START | Gravity.CENTER_VERTICAL
        );
        topBar.addView(backWrap, backLp);

        headerTitleTv = new TextView(this);
        headerTitleTv.setText(VortexGramLocales.t(this, "title_settings"));
        headerTitleTv.setGravity(Gravity.CENTER);
        headerTitleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
        headerTitleTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        headerTitleTv.setTextColor(VortexGramOneUi.textPrimary(this));
        headerTitleTv.setSingleLine(true);
        headerTitleTv.setPadding(VortexGramOneUi.dp(this, 48), 0, VortexGramOneUi.dp(this, 48), 0);
        FrameLayout.LayoutParams titleLp = new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER
        );
        topBar.addView(headerTitleTv, titleLp);
        root.addView(topBar);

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

        setContentView(root);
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

    private void navigateBack() {
        if (!PAGE_HUB.equals(currentPage)) {
            showPage(PAGE_HUB, true, true);
        } else {
            finish();
        }
    }

    @Override
    public void onBackPressed() {
        if (!PAGE_HUB.equals(currentPage)) {
            showPage(PAGE_HUB, true, true);
        } else {
            super.onBackPressed();
        }
    }

    private void showPage(String page, boolean animate, boolean reverse) {
        currentPage = page;
        updatePredictiveBackState();
        boolean isHub = PAGE_HUB.equals(page);
        searchEt.setVisibility(isHub ? View.VISIBLE : View.GONE);

        View content;
        switch (page) {
            case PAGE_UI:
                headerTitleTv.setText(VortexGramLocales.t(this, "sec_interface"));
                content = buildUiPage();
                break;
            case PAGE_PRIVACY:
                headerTitleTv.setText(VortexGramLocales.t(this, "sec_privacy"));
                content = buildPrivacyPage();
                break;
            case PAGE_UPDATES_LOGIN:
                headerTitleTv.setText(VortexGramLocales.t(this, "sec_updates_login"));
                content = buildUpdatesLoginPage();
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

        LinearLayout mainCard = VortexGramOneUi.createCard(this);
        mainCard.addView(VortexGramOneUi.createNavRow(
            this, VortexGramOneUi.ICON_INTERFACE, 0xFF7C4DFF,
            VortexGramLocales.t(this, "sec_interface"),
            VortexGramLocales.t(this, "sec_interface_sub"),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_CORE_SETTINGS)
                || VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_READABILITY)
                || VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_CHAT_ERGONOMICS)
                || VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_AMOLED)
                || VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_SWIPE_NEXT)
                || VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_MEDIA_BLOCK3)
                || (VortexGramHooks.isLocalPremiumPatched() && VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_LOCAL_PREMIUM)),
            v -> showPage(PAGE_UI, true, false)
        ));
        mainCard.addView(VortexGramOneUi.createDivider(this));
        mainCard.addView(VortexGramOneUi.createNavRow(
            this, VortexGramOneUi.ICON_PRIVACY, 0xFF00A884,
            VortexGramLocales.t(this, "sec_privacy"),
            VortexGramLocales.t(this, "sec_privacy_sub"),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_PRIVACY_CLEAN)
                || VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_CHAT_ERGONOMICS)
                || VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_FORWARD_NO_AUTHOR),
            v -> showPage(PAGE_PRIVACY, true, false)
        ));
        mainCard.addView(VortexGramOneUi.createDivider(this));
        mainCard.addView(VortexGramOneUi.createNavRow(
            this, VortexGramOneUi.ICON_UPDATES, 0xFF2196F3,
            VortexGramLocales.t(this, "sec_updates_login"),
            VortexGramLocales.t(this, "sec_updates_login_sub"),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_DISABLE_UPDATES)
                || VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_IN_APP_CODES),
            v -> showPage(PAGE_UPDATES_LOGIN, true, false)
        ));
        mainCard.addView(VortexGramOneUi.createDivider(this));
        mainCard.addView(VortexGramOneUi.createNavRow(
            this, VortexGramOneUi.ICON_LOGS, 0xFFFF9800,
            VortexGramLocales.t(this, "sec_logs"),
            VortexGramLocales.t(this, "sec_logs_sub"),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_DIAGNOSTIC_LOGS),
            v -> showPage(PAGE_LOGS, true, false)
        ));
        body.addView(mainCard);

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

    private View buildUiPage() {
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);

        LinearLayout readCard = VortexGramOneUi.createCard(this);
        readCard.addView(VortexGramOneUi.createSwitchRow(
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
        readCard.addView(VortexGramOneUi.createDivider(this));
        readCard.addView(VortexGramOneUi.createSwitchRow(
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
        readCard.addView(VortexGramOneUi.createDivider(this));
        readCard.addView(VortexGramOneUi.createSwitchRow(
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
        readCard.addView(VortexGramOneUi.createDivider(this));
        readCard.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "amoled_black"),
            VortexGramLocales.t(this, "amoled_black_sub"),
            VortexGramPrefs.isAmoledBlack(this),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_AMOLED),
            checked -> {
                VortexGramPrefs.setAmoledBlack(this, checked);
                VortexGramLogManager.i(this, "amoled=" + checked);
                markRestartNeeded();
            }
        ));
        readCard.addView(VortexGramOneUi.createDivider(this));
        readCard.addView(VortexGramOneUi.createSwitchRow(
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
        readCard.addView(VortexGramOneUi.createDivider(this));
        readCard.addView(VortexGramOneUi.createSwitchRow(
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
        if (VortexGramHooks.isLocalPremiumPatched()) {
            readCard.addView(VortexGramOneUi.createDivider(this));
            readCard.addView(VortexGramOneUi.createSwitchRow(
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
        }
        body.addView(readCard);

        LinearLayout mediaCard = VortexGramOneUi.createCard(this);
        mediaCard.addView(VortexGramOneUi.createSwitchRow(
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
        mediaCard.addView(VortexGramOneUi.createDivider(this));
        mediaCard.addView(VortexGramOneUi.createSwitchRow(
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
        mediaCard.addView(VortexGramOneUi.createDivider(this));
        mediaCard.addView(VortexGramOneUi.createSwitchRow(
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
        mediaCard.addView(VortexGramOneUi.createDivider(this));
        mediaCard.addView(VortexGramOneUi.createSwitchRow(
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
        body.addView(mediaCard);

        LinearLayout card = VortexGramOneUi.createCard(this);
        card.addView(VortexGramOneUi.createSliderRow(
            this,
            VortexGramLocales.t(this, "highlight_days"),
            1, 30,
            VortexGramPrefs.getHighlightDays(this),
            VortexGramLocales.t(this, "highlight_days_unit"),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_CORE_SETTINGS),
            value -> VortexGramPrefs.setHighlightDays(this, value)
        ));
        card.addView(VortexGramOneUi.createDivider(this));
        card.addView(VortexGramOneUi.createActionRow(
            this,
            VortexGramLocales.t(this, "mark_all_viewed"),
            VortexGramLocales.t(this, "mark_all_viewed_sub"),
            false,
            v -> {
                VortexGramPrefs.markAllFeaturesViewed(this);
                Toast.makeText(this, VortexGramLocales.t(this, "mark_all_viewed_done"), Toast.LENGTH_SHORT).show();
                showPage(PAGE_UI, false, false);
            }
        ));
        body.addView(card);
        return wrapScroll(body);
    }

    private View buildPrivacyPage() {
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        LinearLayout card = VortexGramOneUi.createCard(this);
        card.addView(VortexGramOneUi.createSwitchRow(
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
        card.addView(VortexGramOneUi.createDivider(this));
        card.addView(VortexGramOneUi.createSwitchRow(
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
        card.addView(VortexGramOneUi.createDivider(this));
        card.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "hide_stories"),
            VortexGramLocales.t(this, "hide_stories_sub"),
            VortexGramPrefs.isHideStories(this),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_PRIVACY_CLEAN),
            checked -> {
                VortexGramPrefs.setHideStories(this, checked);
                VortexGramLogManager.i(this, "hide_stories=" + checked);
                markRestartNeeded();
            }
        ));
        card.addView(VortexGramOneUi.createDivider(this));
        card.addView(VortexGramOneUi.createSwitchRow(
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
        card.addView(VortexGramOneUi.createDivider(this));
        card.addView(VortexGramOneUi.createSwitchRow(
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
        card.addView(VortexGramOneUi.createDivider(this));
        card.addView(VortexGramOneUi.createSwitchRow(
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
        body.addView(card);
        return wrapScroll(body);
    }

    private View buildUpdatesLoginPage() {
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        LinearLayout card = VortexGramOneUi.createCard(this);
        card.addView(VortexGramOneUi.createSwitchRow(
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
        card.addView(VortexGramOneUi.createDivider(this));
        card.addView(VortexGramOneUi.createSwitchRow(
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
        body.addView(card);
        return wrapScroll(body);
    }

    private View buildLogsPage() {
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        LinearLayout card = VortexGramOneUi.createCard(this);
        card.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "verbose_log"),
            VortexGramLocales.t(this, "verbose_log_sub"),
            VortexGramPrefs.isVerboseLogging(this),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_DIAGNOSTIC_LOGS),
            checked -> VortexGramPrefs.setVerboseLogging(this, checked)
        ));
        card.addView(VortexGramOneUi.createDivider(this));
        card.addView(VortexGramOneUi.createActionRow(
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
        card.addView(VortexGramOneUi.createDivider(this));
        card.addView(VortexGramOneUi.createActionRow(
            this, VortexGramLocales.t(this, "log_share"), VortexGramLocales.t(this, "log_share_sub"),
            false, v -> VortexGramLogManager.shareLog(this)
        ));
        card.addView(VortexGramOneUi.createDivider(this));
        card.addView(VortexGramOneUi.createActionRow(
            this, VortexGramLocales.t(this, "log_crash"), VortexGramLocales.t(this, "log_crash_sub"),
            false, v -> showLastCrashDialog()
        ));
        card.addView(VortexGramOneUi.createDivider(this));
        card.addView(VortexGramOneUi.createActionRow(
            this, VortexGramLocales.t(this, "log_clear"), null,
            false, v -> {
                VortexGramLogManager.clearLogs(this);
                Toast.makeText(this, VortexGramLocales.t(this, "log_cleared"), Toast.LENGTH_SHORT).show();
            }
        ));
        body.addView(card);
        return wrapScroll(body);
    }

    private View buildSearchResultsView(String rawQuery) {
        String q = rawQuery.toLowerCase(Locale.ROOT);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        LinearLayout card = VortexGramOneUi.createCard(this);
        int count = 0;

        String[][] items = new String[][] {
            { PAGE_UI, VortexGramLocales.t(this, "exact_counters"), "exact counters numbers 12k точные счетчики числа" },
            { PAGE_UI, VortexGramLocales.t(this, "show_seconds"), "seconds time timestamp секунды время" },
            { PAGE_UI, VortexGramLocales.t(this, "auto_expand_quotes"), "quote quotes expand цитаты разворачивать" },
            { PAGE_UI, VortexGramLocales.t(this, "amoled_black"), "amoled black dark theme черный темная тема" },
            { PAGE_UI, VortexGramLocales.t(this, "disable_chat_swipe"), "swipe archive chat свайп архив" },
            { PAGE_UI, VortexGramLocales.t(this, "disable_next_channel"), "next channel pull jump следующий канал автопереход" },
            { PAGE_UI, VortexGramLocales.t(this, "local_premium"), "premium translate autotranslate icons премиум автоперевод иконки" },
            { PAGE_PRIVACY, VortexGramLocales.t(this, "hide_phone_number"), "phone number hide номер телефона скрыть" },
            { PAGE_PRIVACY, VortexGramLocales.t(this, "forward_no_author"), "forward no author sender anonymous пересылка без автора" },
            { PAGE_UI, VortexGramLocales.t(this, "rear_camera_video_notes"), "rear back camera video notes round кружки задняя камера видеосообщения" },
            { PAGE_UI, VortexGramLocales.t(this, "original_filename"), "original filename document save file имя файла документы сохранение" },
            { PAGE_UI, VortexGramLocales.t(this, "voice_in_full_player"), "voice audio full player music голосовые полный плеер" },
            { PAGE_UI, VortexGramLocales.t(this, "faster_downloads"), "faster download speed boost 512 8 ускорение загрузок скорость" },
            { PAGE_UI, VortexGramLocales.t(this, "highlight_days"), "highlight dot days подсветка" },
            { PAGE_UI, VortexGramLocales.t(this, "mark_all_viewed"), "clear dots viewed просмотрено" },
            { PAGE_PRIVACY, VortexGramLocales.t(this, "disable_analytics"), "analytics telemetry log аналитика телеметрия" },
            { PAGE_PRIVACY, VortexGramLocales.t(this, "hide_ads"), "ads sponsored video реклама" },
            { PAGE_PRIVACY, VortexGramLocales.t(this, "hide_stories"), "stories истории" },
            { PAGE_PRIVACY, VortexGramLocales.t(this, "hide_upsells"), "premium stars gifts промо звезды подарки" },
            { PAGE_UPDATES_LOGIN, VortexGramLocales.t(this, "disable_updates"), "update telegram.org обновления" },
            { PAGE_UPDATES_LOGIN, VortexGramLocales.t(this, "in_app_codes"), "login passkey sms code вход коды" },
            { PAGE_LOGS, VortexGramLocales.t(this, "verbose_log"), "debug log battery логи батарея" },
            { PAGE_LOGS, VortexGramLocales.t(this, "log_save"), "download export log экспорт" },
            { PAGE_LOGS, VortexGramLocales.t(this, "log_share"), "share log поделиться" },
            { PAGE_LOGS, VortexGramLocales.t(this, "log_crash"), "crash error сбой ошибка" },
        };

        for (final String[] it : items) {
            if ((it[1] + " " + it[2]).toLowerCase(Locale.ROOT).contains(q)) {
                if (count > 0) card.addView(VortexGramOneUi.createDivider(this));
                card.addView(VortexGramOneUi.createActionRow(this, it[1], null, false, v -> showPage(it[0], true, false)));
                count++;
            }
        }
        if (count > 0) {
            body.addView(card);
        }
        return wrapScroll(body);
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
