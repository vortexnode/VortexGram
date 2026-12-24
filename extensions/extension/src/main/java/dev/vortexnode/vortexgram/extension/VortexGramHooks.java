package dev.vortexnode.vortexgram.extension;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.lang.reflect.Field;

public final class VortexGramHooks {
    private static final String ENTRY_TAG = "vortexgram_settings_entry_btn";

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


    private static final String OFFICIAL_CERT_SHA256 = "49C1522548EBACD46CE322B6FD47F6092BB745D0F88082145CAF35E14DCC38E1";

    public static String getSpoofedAppCertSha256(String actual) {
        try {
            boolean lower = false;
            if (actual != null) {
                for (int i = 0; i < actual.length(); i++) {
                    char c = actual.charAt(i);
                    if (c >= 'a' && c <= 'f') {
                        lower = true;
                        break;
                    }
                }
            }
            String spoofed = lower ? OFFICIAL_CERT_SHA256.toLowerCase(java.util.Locale.US) : OFFICIAL_CERT_SHA256;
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
            if (ctx == null) return true;
            boolean disabled = VortexGramPrefs.isDisableUpdateChecks(ctx);
            VortexGramLogManager.d(ctx, "LaunchActivity update check intercepted: disabled=" + disabled);
            return disabled;
        } catch (Throwable ignored) {
            return true;
        }
    }

    public static void openSettings(Context ctx) {
        if (ctx == null) return;
        try {
            Intent intent = new Intent(ctx, VortexGramSettingsActivity.class);
            if (!(ctx instanceof Activity)) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            }
            ctx.startActivity(intent);
        } catch (Throwable t) {
            VortexGramLogManager.e(ctx, "openSettings failed", t);
        }
    }

    /**
     * Called from ProfileActivity.onResume()V (.registers 10).
     * Attaches a single One UI 8 VortexGram entry button when ProfileActivity is showing own Settings.
     */

    /**
     * Called from Telegram 13.4.6's dedicated Settings tab (R8-obfuscated SettingsActivity / Lg8a;).
     */
    public static void onSettingsResume(Object settingsActivity) {
        if (settingsActivity == null) return;
        try {
            View fragmentView = readField(settingsActivity, "fragmentView", View.class);
            if (!(fragmentView instanceof FrameLayout)) {
                VortexGramLogManager.d(VortexGramPrefs.getAppContext(),
                    "onSettingsResume: fragmentView is " + (fragmentView != null ? fragmentView.getClass().getName() : "null"));
                return;
            }
            attachEntryButton((FrameLayout) fragmentView, 108);
            VortexGramLogManager.d(fragmentView.getContext(), "onSettingsResume: VortexGram entry attached");
        } catch (Throwable t) {
            VortexGramLogManager.e(VortexGramPrefs.getAppContext(), "onSettingsResume failed", t);
        }
    }

    private static void attachEntryButton(FrameLayout container, int bottomMarginDp) {
        Context ctx = container.getContext();
        if (ctx == null) return;

        View existing = container.findViewWithTag(ENTRY_TAG);
        if (existing != null) {
            container.removeView(existing);
        }

        LinearLayout btn = new LinearLayout(ctx);
        btn.setTag(ENTRY_TAG);
        btn.setOrientation(LinearLayout.HORIZONTAL);
        btn.setGravity(Gravity.CENTER_VERTICAL);
        btn.setPadding(
            VortexGramOneUi.dp(ctx, 16),
            VortexGramOneUi.dp(ctx, 10),
            VortexGramOneUi.dp(ctx, 16),
            VortexGramOneUi.dp(ctx, 10)
        );
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(VortexGramOneUi.getAccentColor(ctx));
        bg.setCornerRadius(VortexGramOneUi.dpf(ctx, 22f));
        btn.setBackground(bg);
        btn.setElevation(VortexGramOneUi.dpf(ctx, 8f));

        TextView label = new TextView(ctx);
        label.setText(VortexGramLocales.t(ctx, "entry_btn"));
        label.setTextColor(Color.WHITE);
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        label.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        btn.addView(label);

        if (VortexGramPrefs.hasAnyNewFeatures(ctx)) {
            btn.addView(VortexGramOneUi.createTealDot(ctx));
        }

        btn.setOnClickListener(v -> openSettings(v.getContext()));

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM | Gravity.END
        );
        lp.setMargins(0, 0, VortexGramOneUi.dp(ctx, 18), VortexGramOneUi.dp(ctx, bottomMarginDp));
        container.addView(btn, lp);
        btn.bringToFront();

        if (VortexGramPrefs.hasPendingCrashDialog(ctx) && ctx instanceof Activity) {
            showPendingCrashPrompt((Activity) ctx);
        }
    }

    public static void onProfileResume(Object profileActivity) {
        if (profileActivity == null) return;
        try {
            Bundle args = readField(profileActivity, "arguments", Bundle.class);
            View fragmentView = readField(profileActivity, "fragmentView", View.class);
            if (fragmentView == null) return;
            Context ctx = fragmentView.getContext();
            if (ctx == null) return;

            boolean isSettingsProfile = false;
            if (args != null) {
                long chatId = args.getLong("chat_id", 0L);
                boolean myProfile = args.getBoolean("my_profile", false);
                boolean settingsFlag = args.getBoolean("settings", false);
                isSettingsProfile = (chatId == 0L) && (myProfile || settingsFlag);
                VortexGramLogManager.d(ctx, "ProfileActivity.onResume args: my_profile=" + myProfile
                    + " settings=" + settingsFlag + " chat_id=" + chatId + " keys=" + args.keySet());
            }

            if (!isSettingsProfile || !(fragmentView instanceof FrameLayout)) {
                return;
            }

            FrameLayout container = (FrameLayout) fragmentView;
            View existing = container.findViewWithTag(ENTRY_TAG);
            if (existing != null) {
                container.removeView(existing);
            }

            LinearLayout btn = new LinearLayout(ctx);
            btn.setTag(ENTRY_TAG);
            btn.setOrientation(LinearLayout.HORIZONTAL);
            btn.setGravity(Gravity.CENTER_VERTICAL);
            btn.setPadding(
                VortexGramOneUi.dp(ctx, 16),
                VortexGramOneUi.dp(ctx, 10),
                VortexGramOneUi.dp(ctx, 16),
                VortexGramOneUi.dp(ctx, 10)
            );
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(VortexGramOneUi.getAccentColor(ctx));
            bg.setCornerRadius(VortexGramOneUi.dpf(ctx, 22f));
            btn.setBackground(bg);
            btn.setElevation(VortexGramOneUi.dpf(ctx, 6f));

            TextView label = new TextView(ctx);
            label.setText(VortexGramLocales.t(ctx, "entry_btn"));
            label.setTextColor(Color.WHITE);
            label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            label.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            btn.addView(label);

            if (VortexGramPrefs.hasAnyNewFeatures(ctx)) {
                btn.addView(VortexGramOneUi.createTealDot(ctx));
            }

            btn.setOnClickListener(v -> openSettings(v.getContext()));

            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.END
            );
            lp.setMargins(0, 0, VortexGramOneUi.dp(ctx, 18), VortexGramOneUi.dp(ctx, 96));
            container.addView(btn, lp);

            if (VortexGramPrefs.hasPendingCrashDialog(ctx) && ctx instanceof Activity) {
                showPendingCrashPrompt((Activity) ctx);
            }
        } catch (Throwable t) {
            VortexGramLogManager.e(VortexGramPrefs.getAppContext(), "onProfileResume failed", t);
        }
    }

    private static void showPendingCrashPrompt(final Activity act) {
        VortexGramPrefs.setPendingCrashDialog(act, false);
        new AlertDialog.Builder(act)
            .setTitle(VortexGramLocales.t(act, "crash_prompt_title"))
            .setMessage(VortexGramLocales.t(act, "crash_prompt_msg"))
            .setPositiveButton(VortexGramLocales.t(act, "btn_open"), (d, w) -> openSettings(act))
            .setNegativeButton(VortexGramLocales.t(act, "btn_close"), null)
            .show();
    }

    @SuppressWarnings("unchecked")
    private static <T> T readField(Object target, String name, Class<T> type) {
        Class<?> cls = target.getClass();
        while (cls != null) {
            try {
                Field f = cls.getDeclaredField(name);
                f.setAccessible(true);
                Object val = f.get(target);
                if (type.isInstance(val)) return (T) val;
                return null;
            } catch (NoSuchFieldException ignored) {
                cls = cls.getSuperclass();
            } catch (Throwable ignored) {
                return null;
            }
        }
        return null;
    }
}
