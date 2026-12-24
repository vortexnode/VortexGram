package dev.vortexnode.vortexgram.extension;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.animation.DecelerateInterpolator;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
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
    private String currentPage = PAGE_HUB;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        VortexGramPrefs.init(this);
        buildShell();
        showPage(PAGE_HUB, false, false);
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

        // Header bar with vector One UI 8 back chevron
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(
            VortexGramOneUi.dp(this, 8),
            VortexGramOneUi.dp(this, 10),
            VortexGramOneUi.dp(this, 16),
            VortexGramOneUi.dp(this, 8)
        );

        LinearLayout backWrap = new LinearLayout(this);
        backWrap.setGravity(Gravity.CENTER);
        backWrap.setPadding(
            VortexGramOneUi.dp(this, 10),
            VortexGramOneUi.dp(this, 10),
            VortexGramOneUi.dp(this, 10),
            VortexGramOneUi.dp(this, 10)
        );
        backWrap.addView(new VortexGramOneUi.VectorChevron(this, true, VortexGramOneUi.textPrimary(this)));
        backWrap.setOnClickListener(v -> navigateBack());

        headerTitleTv = new TextView(this);
        headerTitleTv.setText(VortexGramLocales.t(this, "title_settings"));
        headerTitleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 21);
        headerTitleTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        headerTitleTv.setTextColor(VortexGramOneUi.textPrimary(this));
        headerTitleTv.setPadding(VortexGramOneUi.dp(this, 4), 0, 0, 0);

        topBar.addView(backWrap);
        topBar.addView(headerTitleTv);
        root.addView(topBar);

        // Search bar (visible on hub)
        searchEt = new EditText(this);
        searchEt.setHint(VortexGramLocales.t(this, "search_hint"));
        searchEt.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        searchEt.setTextColor(VortexGramOneUi.textPrimary(this));
        searchEt.setHintTextColor(VortexGramOneUi.textSecondary(this));
        searchEt.setSingleLine(true);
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
        setContentView(root);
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
        boolean isHub = PAGE_HUB.equals(page);
        searchEt.setVisibility(isHub ? View.VISIBLE : View.GONE);

        View content;
        switch (page) {
            case PAGE_UI:
                headerTitleTv.setText(VortexGramLocales.t(this, "sec_interface"));
                content = buildUiPage();
                break;
            case PAGE_PRIVACY:
                headerTitleTv.setText("Privacy & Hide Upsells");
                content = buildPrivacyPage();
                break;
            case PAGE_UPDATES_LOGIN:
                headerTitleTv.setText(VortexGramLocales.t(this, "sec_updates") + " / " + VortexGramLocales.t(this, "sec_login"));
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
            this, "✦", 0xFF7C4DFF,
            VortexGramLocales.t(this, "sec_interface"),
            VortexGramLocales.t(this, "highlight_days"),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_CORE_SETTINGS),
            v -> showPage(PAGE_UI, true, false)
        ));
        mainCard.addView(VortexGramOneUi.createDivider(this));
        mainCard.addView(VortexGramOneUi.createNavRow(
            this, "🛡", 0xFF00A884,
            "Privacy & Hide Upsells",
            "Analytics, ads, Stories, Premium / Stars / Gifts",
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_PRIVACY_CLEAN),
            v -> showPage(PAGE_PRIVACY, true, false)
        ));
        mainCard.addView(VortexGramOneUi.createDivider(this));
        mainCard.addView(VortexGramOneUi.createNavRow(
            this, "🔑", 0xFF2196F3,
            VortexGramLocales.t(this, "sec_updates") + " / " + VortexGramLocales.t(this, "sec_login"),
            VortexGramLocales.t(this, "disable_updates"),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_DISABLE_UPDATES)
                || VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_IN_APP_CODES),
            v -> showPage(PAGE_UPDATES_LOGIN, true, false)
        ));
        mainCard.addView(VortexGramOneUi.createDivider(this));
        mainCard.addView(VortexGramOneUi.createNavRow(
            this, "⌘", 0xFFFF9800,
            VortexGramLocales.t(this, "sec_logs"),
            VortexGramLocales.t(this, "log_save_sub"),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_DIAGNOSTIC_LOGS),
            v -> showPage(PAGE_LOGS, true, false)
        ));
        body.addView(mainCard);

        LinearLayout aboutCard = VortexGramOneUi.createCard(this);
        aboutCard.addView(VortexGramOneUi.createNavRow(
            this, "V", VortexGramOneUi.getAccentColor(this),
            VortexGramLocales.t(this, "about_title"),
            "v" + VortexGramPrefs.getBuildVersion(this) + " • " + VortexGramLocales.t(this, "about_sub"),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_ABOUT_UPDATER),
            v -> startActivity(new Intent(this, VortexGramAboutActivity.class))
        ));
        body.addView(aboutCard);

        return wrapScroll(body);
    }

    private View buildUiPage() {
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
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
            "Disable analytics & call debug logs",
            "Blocks TL_help_saveAppLog telemetry uploads",
            VortexGramPrefs.isDisableAnalytics(this),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_PRIVACY_CLEAN),
            checked -> {
                VortexGramPrefs.setDisableAnalytics(this, checked);
                VortexGramLogManager.i(this, "disable_analytics=" + checked);
            }
        ));
        card.addView(VortexGramOneUi.createDivider(this));
        card.addView(VortexGramOneUi.createSwitchRow(
            this,
            "Hide sponsored ads & video ads",
            "Blocks sponsored messages and VideoAds loading",
            VortexGramPrefs.isHideAds(this),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_PRIVACY_CLEAN),
            checked -> {
                VortexGramPrefs.setHideAds(this, checked);
                VortexGramLogManager.i(this, "hide_ads=" + checked);
            }
        ));
        card.addView(VortexGramOneUi.createDivider(this));
        card.addView(VortexGramOneUi.createSwitchRow(
            this,
            "Hide Stories bar",
            "Hides the Stories strip above chat list (opt-in)",
            VortexGramPrefs.isHideStories(this),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_PRIVACY_CLEAN),
            checked -> VortexGramPrefs.setHideStories(this, checked)
        ));
        card.addView(VortexGramOneUi.createDivider(this));
        card.addView(VortexGramOneUi.createSwitchRow(
            this,
            "Hide Premium / Stars / Gifts upsells",
            "Removes promo buttons from Settings (opt-in)",
            VortexGramPrefs.isHideUpsells(this),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_PRIVACY_CLEAN),
            checked -> VortexGramPrefs.setHideUpsells(this, checked)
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
            checked -> VortexGramPrefs.setDisableUpdateChecks(this, checked)
        ));
        card.addView(VortexGramOneUi.createDivider(this));
        card.addView(VortexGramOneUi.createSwitchRow(
            this,
            VortexGramLocales.t(this, "in_app_codes"),
            VortexGramLocales.t(this, "in_app_codes_sub"),
            VortexGramPrefs.isPreferInAppLoginCodes(this),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_IN_APP_CODES),
            checked -> VortexGramPrefs.setPreferInAppLoginCodes(this, checked)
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
            { PAGE_UI, VortexGramLocales.t(this, "highlight_days"), "highlight dot days" },
            { PAGE_UI, VortexGramLocales.t(this, "mark_all_viewed"), "clear dots viewed" },
            { PAGE_PRIVACY, "Disable analytics & call debug logs", "analytics telemetry log" },
            { PAGE_PRIVACY, "Hide sponsored ads & video ads", "ads sponsored video" },
            { PAGE_PRIVACY, "Hide Stories bar", "stories" },
            { PAGE_PRIVACY, "Hide Premium / Stars / Gifts upsells", "premium stars gifts" },
            { PAGE_UPDATES_LOGIN, VortexGramLocales.t(this, "disable_updates"), "update telegram.org" },
            { PAGE_UPDATES_LOGIN, VortexGramLocales.t(this, "in_app_codes"), "login passkey sms code" },
            { PAGE_LOGS, VortexGramLocales.t(this, "verbose_log"), "debug log" },
            { PAGE_LOGS, VortexGramLocales.t(this, "log_save"), "download export log" },
            { PAGE_LOGS, VortexGramLocales.t(this, "log_share"), "share log" },
            { PAGE_LOGS, VortexGramLocales.t(this, "log_crash"), "crash error" },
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
