package dev.vortexnode.vortexgram.extension;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Locale;

public final class VortexGramHooks {
    private static final String OFFICIAL_CERT_SHA256 = "49C1522548EBACD46CE322B6FD47F6092BB745D0F88082145CAF35E14DCC38E1";
    private static final String CARD_TAG = "vortexgram_native_settings_card";

    private VortexGramHooks() {}

    public static void onApplicationCreate(Context ctx) {
        try {
            VortexGramPrefs.init(ctx);
            VortexGramLogManager.init(ctx);
            VortexGramLogManager.i(ctx, "onApplicationCreate hook active");
        } catch (Throwable t) {
            VortexGramLogManager.e(ctx, "onApplicationCreate failed", t);
        }
    }

    public static String getSpoofedAppCertSha256(String actual) {
        try {
            boolean lower = false;
            if (actual != null) {
                for (int i = 0; i < actual.length(); i++) {
                    char c = actual.charAt(i);
                    if (c >= 'a' && c <= 'f') { lower = true; break; }
                }
            }
            String spoofed = lower ? OFFICIAL_CERT_SHA256.toLowerCase(Locale.US) : OFFICIAL_CERT_SHA256;
            VortexGramLogManager.i(VortexGramPrefs.getAppContext(),
                "ConnectionsManager cert SHA-256 spoofed (actual=" + actual + " -> spoofed=" + spoofed + ")");
            return spoofed;
        } catch (Throwable t) {
            return OFFICIAL_CERT_SHA256;
        }
    }

    public static boolean isDisableUpdateChecksEnabled() {
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            return ctx == null || VortexGramPrefs.isDisableUpdateChecks(ctx);
        } catch (Throwable ignored) { return true; }
    }

    public static boolean isDisableAnalyticsEnabled() {
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            return ctx == null || VortexGramPrefs.isDisableAnalytics(ctx);
        } catch (Throwable ignored) { return true; }
    }

    public static boolean isHideAdsEnabled() {
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            return ctx == null || VortexGramPrefs.isHideAds(ctx);
        } catch (Throwable ignored) { return true; }
    }

    public static void openSettings(Context ctx) {
        if (ctx == null) return;
        try {
            Intent intent = new Intent(ctx, VortexGramSettingsActivity.class);
            if (!(ctx instanceof Activity)) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(intent);
        } catch (Throwable t) {
            VortexGramLogManager.e(ctx, "openSettings failed", t);
        }
    }

    /**
     * Injects a standalone rounded VortexGram card at the top of Telegram's Settings tab (above Account).
     * Called from g8a.b0(ArrayList items) right before return-void.
     */
    @SuppressWarnings({"rawtypes", "unchecked"})
    public static void injectSettingsCard(Object settingsActivity, ArrayList items) {
        if (settingsActivity == null || items == null) return;
        try {
            Context ctx = null;
            try {
                Method m = settingsActivity.getClass().getMethod("getParentActivity");
                Object act = m.invoke(settingsActivity);
                if (act instanceof Context) ctx = (Context) act;
            } catch (Throwable ignored) {}
            if (ctx == null) ctx = VortexGramPrefs.getAppContext();
            if (ctx == null) return;

            View cardView = buildNativeTopCard(ctx);
            Class<?> uItemClass = Class.forName("g4c", false, settingsActivity.getClass().getClassLoader());
            Method asCustom = uItemClass.getMethod("k", View.class);
            Object customItem = asCustom.invoke(null, cardView);

            int insertIdx = items.size() > 1 ? 1 : 0;
            items.add(insertIdx, customItem);
            VortexGramLogManager.d(ctx, "injectSettingsCard: inserted at idx=" + insertIdx + " (total=" + items.size() + ")");
        } catch (Throwable t) {
            VortexGramLogManager.e(VortexGramPrefs.getAppContext(), "injectSettingsCard failed", t);
        }
    }

    private static View buildNativeTopCard(Context ctx) {
        FrameLayout wrap = new FrameLayout(ctx);
        wrap.setTag(CARD_TAG);
        wrap.setLayoutParams(new ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ));
        wrap.setPadding(
            VortexGramOneUi.dp(ctx, 12),
            VortexGramOneUi.dp(ctx, 8),
            VortexGramOneUi.dp(ctx, 12),
            VortexGramOneUi.dp(ctx, 10)
        );

        boolean dark = VortexGramOneUi.isDark(ctx);
        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(
            VortexGramOneUi.dp(ctx, 16),
            VortexGramOneUi.dp(ctx, 13),
            VortexGramOneUi.dp(ctx, 16),
            VortexGramOneUi.dp(ctx, 13)
        );
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(dark ? 0xFF1F2A36 : 0xFFFFFFFF);
        bg.setCornerRadius(VortexGramOneUi.dpf(ctx, 16f));
        card.setBackground(bg);

        card.addView(VortexGramOneUi.createIconBadge(ctx, "V", VortexGramOneUi.getAccentColor(ctx)));

        LinearLayout col = new LinearLayout(ctx);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout titleRow = new LinearLayout(ctx);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(ctx);
        title.setText("VortexGram");
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        title.setTextColor(dark ? 0xFFFFFFFF : 0xFF010102);
        titleRow.addView(title);
        if (VortexGramPrefs.hasAnyNewFeatures(ctx)) {
            titleRow.addView(VortexGramOneUi.createTealDot(ctx));
        }
        col.addView(titleRow);

        TextView sub = new TextView(ctx);
        sub.setText("v" + VortexGramPrefs.getBuildVersion(ctx) + " • " + VortexGramLocales.t(ctx, "title_settings"));
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        sub.setTextColor(dark ? 0xFF9EB0C2 : 0xFF6B6B73);
        col.addView(sub);

        card.addView(col);
        card.addView(new VortexGramOneUi.VectorChevron(ctx, false, dark ? 0xFF7D90A4 : 0xFF8C8C96));
        card.setOnClickListener(v -> openSettings(v.getContext()));
        wrap.addView(card);
        return wrap;
    }

    public static void onSettingsResume(Object settingsActivity) {
        if (settingsActivity == null) return;
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx != null && VortexGramPrefs.hasPendingCrashDialog(ctx) && settingsActivity instanceof Activity) {
                VortexGramPrefs.setPendingCrashDialog(ctx, false);
                Activity act = (Activity) settingsActivity;
                new AlertDialog.Builder(act)
                    .setTitle(VortexGramLocales.t(act, "crash_prompt_title"))
                    .setMessage(VortexGramLocales.t(act, "crash_prompt_msg"))
                    .setPositiveButton(VortexGramLocales.t(act, "btn_open"), (d, w) -> openSettings(act))
                    .setNegativeButton(VortexGramLocales.t(act, "btn_close"), null)
                    .show();
            }
        } catch (Throwable ignored) {}
    }

    public static void onProfileResume(Object profileActivity) {
        // Entry point moved to top card inside Telegram Settings tab (Lg8a;) above Account.
    }
}
