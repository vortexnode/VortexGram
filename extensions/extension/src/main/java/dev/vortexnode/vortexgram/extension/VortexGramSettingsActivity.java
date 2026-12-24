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
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class VortexGramSettingsActivity extends Activity {

    private static final class SearchEntry {
        final View view;
        final String keywords;
        SearchEntry(View view, String keywords) {
            this.view = view;
            this.keywords = keywords.toLowerCase(Locale.ROOT);
        }
    }

    private LinearLayout contentContainer;
    private final List<SearchEntry> searchEntries = new ArrayList<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        VortexGramPrefs.init(this);
        VortexGramLogManager.d(this, "VortexGramSettingsActivity.onCreate");
        buildUi();
    }

    private void buildUi() {
        final LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(VortexGramOneUi.bgColor(this));
        root.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                v.setPadding(
                    insets.getSystemWindowInsetLeft(),
                    insets.getSystemWindowInsetTop(),
                    insets.getSystemWindowInsetRight(),
                    insets.getSystemWindowInsetBottom()
                );
                return insets;
            }
        });

        // Header bar
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(VortexGramOneUi.dp(this, 16), VortexGramOneUi.dp(this, 14), VortexGramOneUi.dp(this, 16), VortexGramOneUi.dp(this, 10));

        TextView backBtn = new TextView(this);
        backBtn.setText("<");
        backBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        backBtn.setTextColor(VortexGramOneUi.textPrimary(this));
        backBtn.setPadding(VortexGramOneUi.dp(this, 8), VortexGramOneUi.dp(this, 4), VortexGramOneUi.dp(this, 16), VortexGramOneUi.dp(this, 4));
        backBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });

        TextView titleTv = new TextView(this);
        titleTv.setText(VortexGramLocales.t(this, "title_settings"));
        titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        titleTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        titleTv.setTextColor(VortexGramOneUi.textPrimary(this));

        topBar.addView(backBtn);
        topBar.addView(titleTv);
        root.addView(topBar);

        // Live 20-locale search bar
        EditText searchEt = new EditText(this);
        searchEt.setHint(VortexGramLocales.t(this, "search_hint"));
        searchEt.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        searchEt.setTextColor(VortexGramOneUi.textPrimary(this));
        searchEt.setHintTextColor(VortexGramOneUi.textSecondary(this));
        searchEt.setSingleLine(true);
        GradientDrawable searchBg = new GradientDrawable();
        searchBg.setColor(VortexGramOneUi.cardColor(this));
        searchBg.setCornerRadius(VortexGramOneUi.dpf(this, 22f));
        searchEt.setBackground(searchBg);
        searchEt.setPadding(VortexGramOneUi.dp(this, 18), VortexGramOneUi.dp(this, 10), VortexGramOneUi.dp(this, 18), VortexGramOneUi.dp(this, 10));
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sLp.setMargins(VortexGramOneUi.dp(this, 14), 0, VortexGramOneUi.dp(this, 14), VortexGramOneUi.dp(this, 10));
        searchEt.setLayoutParams(sLp);
        searchEt.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                applySearch(s != null ? s.toString() : "");
            }
            @Override public void afterTextChanged(Editable s) {}
        });
        root.addView(searchEt);

        ScrollView scroll = new ScrollView(this);
        contentContainer = new LinearLayout(this);
        contentContainer.setOrientation(LinearLayout.VERTICAL);
        contentContainer.setPadding(0, 0, 0, VortexGramOneUi.dp(this, 24));
        scroll.addView(contentContainer);
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        populateSections();
        setContentView(root);
    }

    private void populateSections() {
        contentContainer.removeAllViews();
        searchEntries.clear();

        // 1. Interface & One UI 8
        contentContainer.addView(VortexGramOneUi.createSectionHeader(this, VortexGramLocales.t(this, "sec_interface")));
        LinearLayout uiCard = VortexGramOneUi.createCard(this);

        String hlTitle = VortexGramLocales.t(this, "highlight_days");
        View hlRow = VortexGramOneUi.createSliderRow(
            this,
            hlTitle,
            1, 30,
            VortexGramPrefs.getHighlightDays(this),
            VortexGramLocales.t(this, "highlight_days_unit"),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_CORE_SETTINGS),
            new VortexGramOneUi.OnSliderListener() {
                @Override
                public void onValueChanged(int value) {
                    VortexGramPrefs.setHighlightDays(VortexGramSettingsActivity.this, value);
                    VortexGramLogManager.d(VortexGramSettingsActivity.this, "highlight_days=" + value);
                }
            }
        );
        uiCard.addView(hlRow);
        searchEntries.add(new SearchEntry(hlRow, hlTitle + " dot highlight days"));

        uiCard.addView(VortexGramOneUi.createDivider(this));
        String markTitle = VortexGramLocales.t(this, "mark_all_viewed");
        String markSub = VortexGramLocales.t(this, "mark_all_viewed_sub");
        View markRow = VortexGramOneUi.createActionRow(this, markTitle, markSub, false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                VortexGramPrefs.markAllFeaturesViewed(VortexGramSettingsActivity.this);
                Toast.makeText(VortexGramSettingsActivity.this, VortexGramLocales.t(VortexGramSettingsActivity.this, "mark_all_viewed_done"), Toast.LENGTH_SHORT).show();
                populateSections();
            }
        });
        uiCard.addView(markRow);
        searchEntries.add(new SearchEntry(markRow, markTitle + " " + markSub));
        contentContainer.addView(uiCard);

        // 2. Updates
        contentContainer.addView(VortexGramOneUi.createSectionHeader(this, VortexGramLocales.t(this, "sec_updates")));
        LinearLayout updCard = VortexGramOneUi.createCard(this);
        String updTitle = VortexGramLocales.t(this, "disable_updates");
        String updSub = VortexGramLocales.t(this, "disable_updates_sub");
        View updRow = VortexGramOneUi.createSwitchRow(
            this, updTitle, updSub,
            VortexGramPrefs.isDisableUpdateChecks(this),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_DISABLE_UPDATES),
            new VortexGramOneUi.OnCheckedListener() {
                @Override
                public void onChanged(boolean checked) {
                    VortexGramPrefs.setDisableUpdateChecks(VortexGramSettingsActivity.this, checked);
                    VortexGramLogManager.i(VortexGramSettingsActivity.this, "disable_update_checks=" + checked);
                }
            }
        );
        updCard.addView(updRow);
        searchEntries.add(new SearchEntry(updRow, updTitle + " " + updSub + " update telegram.org"));
        contentContainer.addView(updCard);

        // 3. Login & Security
        contentContainer.addView(VortexGramOneUi.createSectionHeader(this, VortexGramLocales.t(this, "sec_login")));
        LinearLayout loginCard = VortexGramOneUi.createCard(this);
        String codeTitle = VortexGramLocales.t(this, "in_app_codes");
        String codeSub = VortexGramLocales.t(this, "in_app_codes_sub");
        View codeRow = VortexGramOneUi.createSwitchRow(
            this, codeTitle, codeSub,
            VortexGramPrefs.isPreferInAppLoginCodes(this),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_IN_APP_CODES),
            new VortexGramOneUi.OnCheckedListener() {
                @Override
                public void onChanged(boolean checked) {
                    VortexGramPrefs.setPreferInAppLoginCodes(VortexGramSettingsActivity.this, checked);
                    VortexGramLogManager.i(VortexGramSettingsActivity.this, "prefer_in_app_login_codes=" + checked);
                }
            }
        );
        loginCard.addView(codeRow);
        searchEntries.add(new SearchEntry(codeRow, codeTitle + " " + codeSub + " passkey login sms"));
        contentContainer.addView(loginCard);

        // 4. Debug & Logs
        contentContainer.addView(VortexGramOneUi.createSectionHeader(this, VortexGramLocales.t(this, "sec_logs")));
        LinearLayout logCard = VortexGramOneUi.createCard(this);

        String vlogTitle = VortexGramLocales.t(this, "verbose_log");
        String vlogSub = VortexGramLocales.t(this, "verbose_log_sub");
        View vlogRow = VortexGramOneUi.createSwitchRow(
            this, vlogTitle, vlogSub,
            VortexGramPrefs.isVerboseLogging(this),
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_DIAGNOSTIC_LOGS),
            new VortexGramOneUi.OnCheckedListener() {
                @Override
                public void onChanged(boolean checked) {
                    VortexGramPrefs.setVerboseLogging(VortexGramSettingsActivity.this, checked);
                    VortexGramLogManager.i(VortexGramSettingsActivity.this, "verbose_logging=" + checked);
                }
            }
        );
        logCard.addView(vlogRow);
        searchEntries.add(new SearchEntry(vlogRow, vlogTitle + " " + vlogSub + " debug log"));

        logCard.addView(VortexGramOneUi.createDivider(this));
        String saveTitle = VortexGramLocales.t(this, "log_save");
        String saveSub = VortexGramLocales.t(this, "log_save_sub");
        View saveRow = VortexGramOneUi.createActionRow(this, saveTitle, saveSub, false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String path = VortexGramLogManager.exportLogToDownloads(VortexGramSettingsActivity.this);
                String msg = path != null
                    ? VortexGramLocales.t(VortexGramSettingsActivity.this, "log_saved_ok") + path
                    : VortexGramLocales.t(VortexGramSettingsActivity.this, "log_saved_err");
                Toast.makeText(VortexGramSettingsActivity.this, msg, Toast.LENGTH_LONG).show();
            }
        });
        logCard.addView(saveRow);
        searchEntries.add(new SearchEntry(saveRow, saveTitle + " " + saveSub));

        logCard.addView(VortexGramOneUi.createDivider(this));
        String shareTitle = VortexGramLocales.t(this, "log_share");
        String shareSub = VortexGramLocales.t(this, "log_share_sub");
        View shareRow = VortexGramOneUi.createActionRow(this, shareTitle, shareSub, false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                VortexGramLogManager.shareLog(VortexGramSettingsActivity.this);
            }
        });
        logCard.addView(shareRow);
        searchEntries.add(new SearchEntry(shareRow, shareTitle + " " + shareSub));

        logCard.addView(VortexGramOneUi.createDivider(this));
        String crashTitle = VortexGramLocales.t(this, "log_crash");
        String crashSub = VortexGramLocales.t(this, "log_crash_sub");
        View crashRow = VortexGramOneUi.createActionRow(this, crashTitle, crashSub, false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showLastCrashDialog();
            }
        });
        logCard.addView(crashRow);
        searchEntries.add(new SearchEntry(crashRow, crashTitle + " " + crashSub + " crash"));

        logCard.addView(VortexGramOneUi.createDivider(this));
        String clearTitle = VortexGramLocales.t(this, "log_clear");
        View clearRow = VortexGramOneUi.createActionRow(this, clearTitle, null, false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                VortexGramLogManager.clearLogs(VortexGramSettingsActivity.this);
                Toast.makeText(VortexGramSettingsActivity.this, VortexGramLocales.t(VortexGramSettingsActivity.this, "log_cleared"), Toast.LENGTH_SHORT).show();
            }
        });
        logCard.addView(clearRow);
        searchEntries.add(new SearchEntry(clearRow, clearTitle));
        contentContainer.addView(logCard);

        // 5. About VortexGram
        contentContainer.addView(VortexGramOneUi.createSectionHeader(this, VortexGramLocales.t(this, "sec_about")));
        LinearLayout aboutCard = VortexGramOneUi.createCard(this);
        String aboutTitle = VortexGramLocales.t(this, "about_title");
        String aboutSub = VortexGramLocales.t(this, "about_sub");
        View aboutRow = VortexGramOneUi.createActionRow(
            this, aboutTitle, aboutSub,
            VortexGramPrefs.isFeatureNew(this, VortexGramPrefs.FEATURE_ABOUT_UPDATER),
            new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    startActivity(new Intent(VortexGramSettingsActivity.this, VortexGramAboutActivity.class));
                }
            }
        );
        aboutCard.addView(aboutRow);
        searchEntries.add(new SearchEntry(aboutRow, aboutTitle + " " + aboutSub + " version mpp github"));
        contentContainer.addView(aboutCard);
    }

    private void applySearch(String raw) {
        String q = raw.trim().toLowerCase(Locale.ROOT);
        for (SearchEntry e : searchEntries) {
            boolean vis = q.isEmpty() || e.keywords.contains(q);
            e.view.setVisibility(vis ? View.VISIBLE : View.GONE);
        }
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
