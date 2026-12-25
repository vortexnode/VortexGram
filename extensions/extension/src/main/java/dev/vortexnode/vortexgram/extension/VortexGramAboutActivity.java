package dev.vortexnode.vortexgram.extension;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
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
    private static final String TELEGRAM_URL = "https://t.me/vortex_node";

    private TextView statusTv;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        VortexGramPrefs.init(this);
        buildUi();
    }

    private void buildUi() {
        final boolean dark = VortexGramOneUi.isDark(this);
        final int accent = VortexGramOneUi.getAccentColor(this);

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

        LinearLayout topBar = new LinearLayout(this);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(
            VortexGramOneUi.dp(this, 10),
            VortexGramOneUi.dp(this, 10),
            VortexGramOneUi.dp(this, 10),
            VortexGramOneUi.dp(this, 4)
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
        backWrap.addView(new VortexGramOneUi.VectorChevron(this, true, accent));
        backWrap.setOnClickListener(v -> finish());
        topBar.addView(backWrap);
        root.addView(topBar);

        // Centered hero + info card
        LinearLayout center = new LinearLayout(this);
        center.setOrientation(LinearLayout.VERTICAL);
        center.setGravity(Gravity.CENTER);
        center.setPadding(VortexGramOneUi.dp(this, 22), 0, VortexGramOneUi.dp(this, 22), 0);
        LinearLayout.LayoutParams centerLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
        );

        View heroIcon = VortexGramOneUi.createVortexSquircleIcon(this, 56, 0);
        LinearLayout.LayoutParams heroLp = (LinearLayout.LayoutParams) heroIcon.getLayoutParams();
        heroLp.gravity = Gravity.CENTER_HORIZONTAL;
        heroLp.bottomMargin = VortexGramOneUi.dp(this, 12);
        center.addView(heroIcon, heroLp);

        TextView brand = new TextView(this);
        brand.setText("VortexGram");
        brand.setGravity(Gravity.CENTER_HORIZONTAL);
        brand.setTextSize(TypedValue.COMPLEX_UNIT_SP, 32);
        brand.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        brand.setTextColor(accent);
        center.addView(brand, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ));

        String ver = VortexGramPrefs.getBuildVersion(this);
        TextView verTitle = new TextView(this);
        verTitle.setText(VortexGramLocales.t(this, "about_version_label") + " v" + ver);
        verTitle.setGravity(Gravity.CENTER_HORIZONTAL);
        verTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        verTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        verTitle.setTextColor(VortexGramOneUi.textPrimary(this));
        verTitle.setPadding(0, VortexGramOneUi.dp(this, 8), 0, 0);
        center.addView(verTitle, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ));

        statusTv = new TextView(this);
        statusTv.setText(VortexGramLocales.t(this, "update_latest"));
        statusTv.setGravity(Gravity.CENTER_HORIZONTAL);
        statusTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        statusTv.setTextColor(VortexGramOneUi.textSecondary(this));
        statusTv.setPadding(0, VortexGramOneUi.dp(this, 6), 0, VortexGramOneUi.dp(this, 24));
        center.addView(statusTv, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ));

        // Bordered info card with crisp divider
        LinearLayout infoCard = new LinearLayout(this);
        infoCard.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setColor(dark ? 0xFF0E0E11 : 0xFFFFFFFF);
        cardBg.setCornerRadius(VortexGramOneUi.dpf(this, 18f));
        cardBg.setStroke(Math.max(1, VortexGramOneUi.dp(this, 1)), dark ? 0xFF2B2B30 : 0xFFDADAE0);
        infoCard.setBackground(cardBg);
        infoCard.setPadding(
            VortexGramOneUi.dp(this, 18),
            VortexGramOneUi.dp(this, 14),
            VortexGramOneUi.dp(this, 18),
            VortexGramOneUi.dp(this, 14)
        );
        infoCard.addView(makeInfoRow(VortexGramLocales.t(this, "about_base_telegram"), "13.4.6"));
        View sep = new View(this);
        sep.setBackgroundColor(dark ? 0xFF2F2F36 : 0xFFE2E2E8);
        LinearLayout.LayoutParams sepLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, VortexGramOneUi.dp(this, 0.8f))
        );
        sepLp.setMargins(0, VortexGramOneUi.dp(this, 12), 0, VortexGramOneUi.dp(this, 12));
        infoCard.addView(sep, sepLp);
        infoCard.addView(makeInfoRow(VortexGramLocales.t(this, "about_package"), getPackageName()));
        infoCard.setOnClickListener(v -> {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("VortexGram", VortexGramLogManager.buildDeviceHeader(this)));
                Toast.makeText(this, VortexGramLocales.t(this, "version_copied"), Toast.LENGTH_SHORT).show();
            }
        });
        center.addView(infoCard, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ));
        root.addView(center, centerLp);

        // Bottom 4 rounded tinted buttons matching SBrowserX
        LinearLayout btns = new LinearLayout(this);
        btns.setOrientation(LinearLayout.VERTICAL);
        btns.setPadding(
            VortexGramOneUi.dp(this, 22),
            VortexGramOneUi.dp(this, 8),
            VortexGramOneUi.dp(this, 22),
            VortexGramOneUi.dp(this, 28)
        );
        btns.addView(makeRoundedBtn(VortexGramLocales.t(this, "about_check_updates"), dark ? 0xFF1E1E22 : 0xFFE8E8EE, Color.TRANSPARENT, accent, v -> checkUpdates()));
        btns.addView(makeRoundedBtn("GitHub (vortexnode/VortexGram)", dark ? 0xFF1E172E : 0xFFEDE8F8, dark ? 0xFF5A4296 : 0xFFB8A2EA, dark ? 0xFFC5B3FF : 0xFF5A3DB8, v -> openUrl(GITHUB_URL)));
        btns.addView(makeRoundedBtn("Telegram (@vortex_node)", dark ? 0xFF0E2030 : 0xFFE4F1FC, dark ? 0xFF285F8A : 0xFF9AC6EA, dark ? 0xFF64B5F6 : 0xFF1565C0, v -> openUrl(TELEGRAM_URL)));
        btns.addView(makeRoundedBtn(VortexGramLocales.t(this, "about_morphe_source"), dark ? 0xFF0C2319 : 0xFFE3F5ED, dark ? 0xFF1D6A4A : 0xFF8CD4B4, dark ? 0xFF4ADE80 : 0xFF127A48, v -> {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("Morphe Source", GITHUB_URL));
                Toast.makeText(this, VortexGramLocales.t(this, "version_copied"), Toast.LENGTH_SHORT).show();
            }
        }));
        root.addView(btns);
        root.setLayoutDirection(VortexGramLocales.isRtl(this) ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        setContentView(root);
        VortexGramOneUi.applySystemBars(this);
    }

    @Override
    protected void onResume() {
        super.onResume();
        VortexGramOneUi.applySystemBars(this);
    }

    private LinearLayout makeInfoRow(String label, String value) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView tvL = new TextView(this);
        tvL.setText(label);
        tvL.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        tvL.setTextColor(VortexGramOneUi.textSecondary(this));
        tvL.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView tvV = new TextView(this);
        tvV.setText(value);
        tvV.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        tvV.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvV.setTextColor(VortexGramOneUi.textPrimary(this));
        row.addView(tvL);
        row.addView(tvV);
        return row;
    }

    private TextView makeRoundedBtn(String text, int bgColor, int strokeColor, int textColor, View.OnClickListener onClick) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setGravity(Gravity.CENTER);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tv.setTextColor(textColor);
        tv.setPadding(0, VortexGramOneUi.dp(this, 14), 0, VortexGramOneUi.dp(this, 14));
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(bgColor);
        gd.setCornerRadius(VortexGramOneUi.dpf(this, 26f));
        if (strokeColor != Color.TRANSPARENT) {
            gd.setStroke(Math.max(1, VortexGramOneUi.dp(this, 1)), strokeColor);
        }
        tv.setBackground(gd);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        );
        lp.setMargins(0, 0, 0, VortexGramOneUi.dp(this, 10));
        tv.setLayoutParams(lp);
        tv.setOnClickListener(onClick);
        return tv;
    }

    private void checkUpdates() {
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
                        resultMsg = VortexGramLocales.t(this, "update_latest");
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

    private void openUrl(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Throwable ignored) {}
    }
}
