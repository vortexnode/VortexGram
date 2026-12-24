package dev.vortexnode.vortexgram.extension;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

public class VortexGramAboutActivity extends Activity {
    private static final String BUNDLE_URL = "https://raw.githubusercontent.com/vortexnode/VortexGram/main/patches-bundle.json";
    private static final String GITHUB_URL = "https://github.com/vortexnode/VortexGram";
    private static final String TELEGRAM_URL = "https://t.me/VortexNode";

    private TextView statusTv;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        VortexGramPrefs.init(this);
        buildUi();
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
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

        // Header
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(VortexGramOneUi.dp(this, 16), VortexGramOneUi.dp(this, 14), VortexGramOneUi.dp(this, 16), VortexGramOneUi.dp(this, 10));

        TextView backBtn = new TextView(this);
        backBtn.setText("<");
        backBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        backBtn.setTextColor(VortexGramOneUi.textPrimary(this));
        backBtn.setPadding(VortexGramOneUi.dp(this, 8), VortexGramOneUi.dp(this, 4), VortexGramOneUi.dp(this, 16), VortexGramOneUi.dp(this, 4));
        backBtn.setOnClickListener(v -> finish());

        TextView titleTv = new TextView(this);
        titleTv.setText(VortexGramLocales.t(this, "about_title"));
        titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        titleTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        titleTv.setTextColor(VortexGramOneUi.textPrimary(this));

        topBar.addView(backBtn);
        topBar.addView(titleTv);
        root.addView(topBar);

        ScrollView scroll = new ScrollView(this);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(0, VortexGramOneUi.dp(this, 12), 0, VortexGramOneUi.dp(this, 24));

        // Hero title
        TextView brand = new TextView(this);
        brand.setText("VortexGram");
        brand.setGravity(Gravity.CENTER_HORIZONTAL);
        brand.setTextSize(TypedValue.COMPLEX_UNIT_SP, 30);
        brand.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        brand.setTextColor(VortexGramOneUi.getAccentColor(this));
        body.addView(brand);

        final String ver = VortexGramPrefs.getBuildVersion(this);
        final String infoLine = "v" + ver + " | " + getPackageName();
        TextView verTv = new TextView(this);
        verTv.setText(infoLine);
        verTv.setGravity(Gravity.CENTER_HORIZONTAL);
        verTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        verTv.setTextColor(VortexGramOneUi.textSecondary(this));
        verTv.setPadding(0, VortexGramOneUi.dp(this, 6), 0, VortexGramOneUi.dp(this, 16));
        verTv.setOnClickListener(v -> {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("VortexGram", VortexGramLogManager.buildDeviceHeader(this)));
                Toast.makeText(this, VortexGramLocales.t(this, "version_copied"), Toast.LENGTH_SHORT).show();
            }
        });
        body.addView(verTv);

        // Update check card
        LinearLayout updCard = VortexGramOneUi.createCard(this);
        LinearLayout checkRow = VortexGramOneUi.createActionRow(
            this,
            VortexGramLocales.t(this, "check_updates"),
            "patches-bundle.json",
            false,
            v -> checkUpdates()
        );
        updCard.addView(checkRow);
        statusTv = new TextView(this);
        statusTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        statusTv.setTextColor(VortexGramOneUi.getAccentColor(this));
        statusTv.setPadding(VortexGramOneUi.dp(this, 20), 0, VortexGramOneUi.dp(this, 20), VortexGramOneUi.dp(this, 14));
        statusTv.setVisibility(View.GONE);
        updCard.addView(statusTv);
        body.addView(updCard);

        // Info & links card
        LinearLayout linksCard = VortexGramOneUi.createCard(this);
        linksCard.addView(VortexGramOneUi.createActionRow(this, VortexGramLocales.t(this, "whats_new"), "v" + ver, false, v -> showWhatsNew()));
        linksCard.addView(VortexGramOneUi.createDivider(this));
        linksCard.addView(VortexGramOneUi.createActionRow(this, VortexGramLocales.t(this, "links_github"), GITHUB_URL, false, v -> openUrl(GITHUB_URL)));
        linksCard.addView(VortexGramOneUi.createDivider(this));
        linksCard.addView(VortexGramOneUi.createActionRow(this, VortexGramLocales.t(this, "links_telegram"), TELEGRAM_URL, false, v -> openUrl(TELEGRAM_URL)));
        body.addView(linksCard);

        scroll.addView(body);
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
    }

    private void checkUpdates() {
        statusTv.setVisibility(View.VISIBLE);
        statusTv.setText(VortexGramLocales.t(this, "checking_updates"));
        new Thread(() -> {
            String resultMsg;
            try {
                HttpURLConnection conn = (HttpURLConnection) new URL(BUNDLE_URL).openConnection();
                conn.setConnectTimeout(8000);
                conn.setReadTimeout(8000);
                conn.setRequestProperty("User-Agent", "VortexGram/" + VortexGramPrefs.getBuildVersion(this));
                int code = conn.getResponseCode();
                if (code == 200) {
                    StringBuilder sb = new StringBuilder();
                    try (BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                        String line;
                        while ((line = br.readLine()) != null) sb.append(line);
                    }
                    JSONObject obj = new JSONObject(sb.toString());
                    String remoteVer = obj.optString("version", "").replaceFirst("^v", "");
                    String localVer = VortexGramPrefs.getBuildVersion(this);
                    if (!remoteVer.isEmpty() && !localVer.startsWith(remoteVer)) {
                        resultMsg = VortexGramLocales.t(this, "update_available") + "v" + remoteVer;
                    } else {
                        resultMsg = VortexGramLocales.t(this, "update_latest") + " (v" + localVer + ")";
                    }
                } else {
                    resultMsg = VortexGramLocales.t(this, "update_failed") + " (HTTP " + code + ")";
                }
            } catch (Throwable t) {
                VortexGramLogManager.e(this, "Update check error", t);
                resultMsg = VortexGramLocales.t(this, "update_failed");
            }
            final String msg = resultMsg;
            new Handler(Looper.getMainLooper()).post(() -> statusTv.setText(msg));
        }).start();
    }

    private void showWhatsNew() {
        new AlertDialog.Builder(this)
            .setTitle(VortexGramLocales.t(this, "whats_new") + " (v" + VortexGramPrefs.getBuildVersion(this) + ")")
            .setMessage(
                "- " + VortexGramLocales.t(this, "title_settings") + "\n"
                + "- " + VortexGramLocales.t(this, "about_title") + "\n"
                + "- " + VortexGramLocales.t(this, "sec_logs") + "\n"
                + "- " + VortexGramLocales.t(this, "disable_updates")
            )
            .setPositiveButton(VortexGramLocales.t(this, "btn_close"), null)
            .show();
    }

    private void openUrl(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Throwable ignored) {
        }
    }
}
