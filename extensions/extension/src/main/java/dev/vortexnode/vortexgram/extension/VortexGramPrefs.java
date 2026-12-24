package dev.vortexnode.vortexgram.extension;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

public final class VortexGramPrefs {
    private static final String PREFS_NAME = "vortexgram_prefs";

    public static final String KEY_DISABLE_UPDATE_CHECKS = "vg_disable_update_checks";
    public static final String KEY_PREFER_IN_APP_LOGIN_CODES = "vg_prefer_in_app_login_codes";
    public static final String KEY_VERBOSE_LOGGING = "vg_verbose_logging";
    public static final String KEY_HIGHLIGHT_DAYS = "vg_highlight_days";
    public static final String KEY_ALL_VIEWED_AT = "vg_all_viewed_at";
    public static final String KEY_FIRST_SEEN_PREFIX = "vg_feat_seen_";
    public static final String KEY_PENDING_CRASH_DIALOG = "vg_pending_crash_dialog";

    public static final String FEATURE_CORE_SETTINGS = "feat_core_settings_010";
    public static final String FEATURE_DISABLE_UPDATES = "feat_disable_updates_010";
    public static final String FEATURE_IN_APP_CODES = "feat_in_app_codes_010";
    public static final String FEATURE_DIAGNOSTIC_LOGS = "feat_diagnostic_logs_010";
    public static final String FEATURE_ABOUT_UPDATER = "feat_about_updater_010";

    public static final String[] ALL_FEATURES = new String[] {
        FEATURE_CORE_SETTINGS,
        FEATURE_DISABLE_UPDATES,
        FEATURE_IN_APP_CODES,
        FEATURE_DIAGNOSTIC_LOGS,
        FEATURE_ABOUT_UPDATER
    };

    private static volatile Context appContext;
    private static volatile String cachedVersion;

    private VortexGramPrefs() {}

    public static void init(Context ctx) {
        if (ctx != null && appContext == null) {
            appContext = ctx.getApplicationContext();
            ensureFeatureTimestamps(appContext);
        }
    }

    public static Context getAppContext() {
        return appContext;
    }

    private static SharedPreferences prefs(Context ctx) {
        Context c = ctx != null ? ctx.getApplicationContext() : appContext;
        return c.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    private static void ensureFeatureTimestamps(Context ctx) {
        SharedPreferences sp = prefs(ctx);
        SharedPreferences.Editor ed = sp.edit();
        long now = System.currentTimeMillis();
        boolean changed = false;
        for (String feat : ALL_FEATURES) {
            String key = KEY_FIRST_SEEN_PREFIX + feat;
            if (!sp.contains(key)) {
                ed.putLong(key, now);
                changed = true;
            }
        }
        if (changed) {
            ed.apply();
        }
    }

    public static boolean isDisableUpdateChecks(Context ctx) {
        return prefs(ctx).getBoolean(KEY_DISABLE_UPDATE_CHECKS, true);
    }

    public static void setDisableUpdateChecks(Context ctx, boolean enabled) {
        prefs(ctx).edit().putBoolean(KEY_DISABLE_UPDATE_CHECKS, enabled).apply();
    }

    public static boolean isPreferInAppLoginCodes(Context ctx) {
        return prefs(ctx).getBoolean(KEY_PREFER_IN_APP_LOGIN_CODES, false);
    }

    public static void setPreferInAppLoginCodes(Context ctx, boolean enabled) {
        prefs(ctx).edit().putBoolean(KEY_PREFER_IN_APP_LOGIN_CODES, enabled).apply();
    }

    public static boolean isVerboseLogging(Context ctx) {
        return prefs(ctx).getBoolean(KEY_VERBOSE_LOGGING, true);
    }

    public static void setVerboseLogging(Context ctx, boolean enabled) {
        prefs(ctx).edit().putBoolean(KEY_VERBOSE_LOGGING, enabled).apply();
    }

    public static int getHighlightDays(Context ctx) {
        int val = prefs(ctx).getInt(KEY_HIGHLIGHT_DAYS, 7);
        if (val < 1) return 1;
        if (val > 30) return 30;
        return val;
    }

    public static void setHighlightDays(Context ctx, int days) {
        int clamped = Math.max(1, Math.min(30, days));
        prefs(ctx).edit().putInt(KEY_HIGHLIGHT_DAYS, clamped).apply();
    }

    public static boolean hasPendingCrashDialog(Context ctx) {
        return prefs(ctx).getBoolean(KEY_PENDING_CRASH_DIALOG, false);
    }

    public static void setPendingCrashDialog(Context ctx, boolean pending) {
        prefs(ctx).edit().putBoolean(KEY_PENDING_CRASH_DIALOG, pending).apply();
    }

    /**
     * Strictly 2 teal-dot dismissal rules:
     * 1) Expiry of highlight_days since feature first appeared.
     * 2) User explicitly tapped "Mark all as viewed".
     * Never cleared on toggling switches, scrolling, or opening screens.
     */
    public static boolean isFeatureNew(Context ctx, String featureId) {
        SharedPreferences sp = prefs(ctx);
        long now = System.currentTimeMillis();
        long firstSeen = sp.getLong(KEY_FIRST_SEEN_PREFIX + featureId, 0L);
        if (firstSeen == 0L) {
            sp.edit().putLong(KEY_FIRST_SEEN_PREFIX + featureId, now).apply();
            firstSeen = now;
        }
        long allViewedAt = sp.getLong(KEY_ALL_VIEWED_AT, 0L);
        if (allViewedAt >= firstSeen) {
            return false;
        }
        long ttlMs = (long) getHighlightDays(ctx) * 24L * 60L * 60L * 1000L;
        return (now - firstSeen) < ttlMs;
    }

    public static boolean hasAnyNewFeatures(Context ctx) {
        for (String feat : ALL_FEATURES) {
            if (isFeatureNew(ctx, feat)) {
                return true;
            }
        }
        return false;
    }

    public static void markAllFeaturesViewed(Context ctx) {
        prefs(ctx).edit().putLong(KEY_ALL_VIEWED_AT, System.currentTimeMillis()).apply();
    }

    public static String getBuildVersion(Context ctx) {
        if (cachedVersion != null) return cachedVersion;
        Context c = ctx != null ? ctx.getApplicationContext() : appContext;
        if (c != null) {
            try (InputStream is = c.getAssets().open("vortexgram_build_meta.properties");
                 BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) {
                    if (line.startsWith("version=")) {
                        cachedVersion = line.substring("version=".length()).trim();
                        return cachedVersion;
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        cachedVersion = "0.1.0-test1";
        return cachedVersion;
    }

    public static boolean isTestBuild(Context ctx) {
        return getBuildVersion(ctx).contains("-test");
    }
}
