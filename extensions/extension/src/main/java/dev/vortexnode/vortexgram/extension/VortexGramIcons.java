package dev.vortexnode.vortexgram.extension;

import android.app.Activity;
import android.app.Notification;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;

/**
 * VortexGram Stage 3.3 (0.1.0-test68-fix2):
 * - 15 native Adaptive App Icons (6 stock Telegram + 9 Graph Messenger colored variants)
 * - 8 exact original Graph Messenger notification icons (direct int resId, zero Bitmap hacks)
 */
public final class VortexGramIcons {

    // Verified 0-reference XML drawable slots in Telegram 13.4.6 overwritten with binary <adaptive-icon> XML
    public static final int RES_ICON_RED    = 0x7f0804fd; // drawable/mr_button_connected_dark
    public static final int RES_ICON_GREEN  = 0x7f0804fe; // drawable/mr_button_connected_light
    public static final int RES_ICON_YELLOW = 0x7f0804ff; // drawable/mr_button_connecting_dark
    public static final int RES_ICON_GRAY   = 0x7f080500; // drawable/mr_button_connecting_light
    public static final int RES_ICON_PURPLE = 0x7f080501; // drawable/mr_button_dark
    public static final int RES_ICON_PINK   = 0x7f080502; // drawable/mr_button_dark_static
    public static final int RES_ICON_ORANGE = 0x7f080503; // drawable/mr_button_light
    public static final int RES_ICON_BLACK  = 0x7f080504; // drawable/mr_button_light_static
    public static final int RES_ICON_WHITE  = 0x7f080506; // drawable/mr_cast_group_seekbar_track

    // Verified 0-reference PNG drawable slots in Telegram 13.4.6 overwritten with exact 72x72 Graph Messenger icons
    public static final int RES_NOTIF_0 = 0x7f080242; // ic_group_expand_00 -> notification.webp (Graph ring)
    public static final int RES_NOTIF_1 = 0x7f080243; // ic_group_expand_01 -> notification1.webp (White circle + dark plane)
    public static final int RES_NOTIF_2 = 0x7f080244; // ic_group_expand_02 -> notification2.webp (White circle + 3D plane 1)
    public static final int RES_NOTIF_3 = 0x7f080245; // ic_group_expand_03 -> notification3.webp (White circle + 3D plane 2)
    public static final int RES_NOTIF_4 = 0x7f080246; // ic_group_expand_04 -> notification4.webp (Ring 2)
    public static final int RES_NOTIF_5 = 0x7f080247; // ic_group_expand_05 -> notification5.webp (Ring 3)
    public static final int RES_NOTIF_6 = 0x7f080248; // ic_group_expand_06 -> notification6.webp (Squircle)
    public static final int RES_NOTIF_7 = 0x7f080249; // ic_group_expand_07 -> notification7.webp (Stock white plane)

    public static final class AppIconSpec {
        public final String key;
        public final String aliasClass;
        public final String labelKey;
        public final int fallbackResId;

        public AppIconSpec(String key, String aliasClass, String labelKey, int fallbackResId) {
            this.key = key;
            this.aliasClass = aliasClass;
            this.labelKey = labelKey;
            this.fallbackResId = fallbackResId;
        }
    }

    public static final class NotifIconSpec {
        public final String key;
        public final String labelKey;
        public final int resId;

        public NotifIconSpec(String key, String labelKey, int resId) {
            this.key = key;
            this.labelKey = labelKey;
            this.resId = resId;
        }
    }

    public static final AppIconSpec[] APP_ICONS = new AppIconSpec[] {
        new AppIconSpec("default", "org.telegram.messenger.DefaultIcon",  "icon_default", 0x7f0d0000),
        new AppIconSpec("ocean",   "org.telegram.messenger.AquaIcon",     "icon_ocean",   0x7f0d000c),
        new AppIconSpec("red",     "org.telegram.messenger.VgIconRed",    "icon_red",     RES_ICON_RED),
        new AppIconSpec("green",   "org.telegram.messenger.VgIconGreen",  "icon_green",   RES_ICON_GREEN),
        new AppIconSpec("yellow",  "org.telegram.messenger.VgIconYellow", "icon_yellow",  RES_ICON_YELLOW),
        new AppIconSpec("gray",    "org.telegram.messenger.VgIconGray",   "icon_gray",    RES_ICON_GRAY),
        new AppIconSpec("purple",  "org.telegram.messenger.VgIconPurple", "icon_purple",  RES_ICON_PURPLE),
        new AppIconSpec("pink",    "org.telegram.messenger.VgIconPink",   "icon_pink",    RES_ICON_PINK),
        new AppIconSpec("orange",  "org.telegram.messenger.VgIconOrange", "icon_orange",  RES_ICON_ORANGE),
        new AppIconSpec("black",   "org.telegram.messenger.VgIconBlack",  "icon_black",   RES_ICON_BLACK),
        new AppIconSpec("white",   "org.telegram.messenger.VgIconWhite",  "icon_white",   RES_ICON_WHITE),
        new AppIconSpec("premium", "org.telegram.messenger.PremiumIcon",  "icon_premium", 0x7f0d000f),
        new AppIconSpec("turbo",   "org.telegram.messenger.TurboIcon",    "icon_turbo",   0x7f0d0015),
        new AppIconSpec("nox",     "org.telegram.messenger.NoxIcon",      "icon_nox",     0x7f0d001b),
        new AppIconSpec("vintage", "org.telegram.messenger.VintageIcon",  "icon_vintage", 0x7f0d0006),
    };

    public static final NotifIconSpec[] NOTIF_ICONS = new NotifIconSpec[] {
        new NotifIconSpec("default",        "icon_default",        RES_NOTIF_7),
        new NotifIconSpec("graph_ring",     "notif_icon_ring",     RES_NOTIF_0),
        new NotifIconSpec("circle_dark",    "notif_icon_circle",   RES_NOTIF_1),
        new NotifIconSpec("circle_3d",      "notif_icon_circle3d", RES_NOTIF_2),
        new NotifIconSpec("circle_classic", "notif_icon_plane",    RES_NOTIF_3),
        new NotifIconSpec("ring_2",         "notif_icon_ring2",    RES_NOTIF_4),
        new NotifIconSpec("ring_3",         "notif_icon_ring3",    RES_NOTIF_5),
        new NotifIconSpec("squircle",       "notif_icon_square",   RES_NOTIF_6),
    };

    private static volatile int cachedStockNotifResId = -1;
    private static volatile long lastNotifLogMs = 0L;
    private static volatile String bridgeStatus = "uninitialized";

    private VortexGramIcons() {}

    public static void registerBridge(String status) {
        if (status != null && !status.isEmpty()) bridgeStatus = status;
    }

    public static String getBridgeStatus() {
        return bridgeStatus;
    }

    private static volatile boolean loggedResetBlock = false;

    public static boolean shouldBlockStockIconReset() {
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx == null) return false;
            String saved = VortexGramPrefs.getAppIcon(ctx);
            if (saved == null || saved.isEmpty()) return false;
            AppIconSpec custom = null;
            for (AppIconSpec spec : APP_ICONS) {
                if (spec.key.equals(saved) && spec.aliasClass.contains("VgIcon")) {
                    custom = spec;
                    break;
                }
            }
            if (custom == null) return false;
            PackageManager pm = ctx.getPackageManager();
            String pkg = ctx.getPackageName();
            ComponentName customCn = new ComponentName(pkg, custom.aliasClass);
            if (pm.getComponentEnabledSetting(customCn) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED) {
                try {
                    ComponentName defaultCn = new ComponentName(pkg, "org.telegram.messenger.DefaultIcon");
                    if (pm.getComponentEnabledSetting(defaultCn) != PackageManager.COMPONENT_ENABLED_STATE_DISABLED) {
                        pm.setComponentEnabledSetting(
                            defaultCn,
                            PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                            PackageManager.DONT_KILL_APP
                        );
                    }
                } catch (Throwable ignored) {}
                if (!loggedResetBlock) {
                    loggedResetBlock = true;
                    VortexGramLogManager.i(ctx, "[Icons] Blocked stock DefaultIcon reset (active custom: " + saved + ")");
                }
                return true;
            }
        } catch (Throwable ignored) {}
        return false;
    }

    public static String getActiveAppIconKey(Context ctx) {
        if (ctx == null) return "default";
        try {
            PackageManager pm = ctx.getPackageManager();
            String pkg = ctx.getPackageName();
            // Check non-default aliases first so a custom alias always wins over a stale DefaultIcon
            for (AppIconSpec spec : APP_ICONS) {
                if ("default".equals(spec.key)) continue;
                ComponentName cn = new ComponentName(pkg, spec.aliasClass);
                if (pm.getComponentEnabledSetting(cn) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED) {
                    return spec.key;
                }
            }
            ComponentName defCn = new ComponentName(pkg, "org.telegram.messenger.DefaultIcon");
            int defState = pm.getComponentEnabledSetting(defCn);
            if (defState == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                    || defState == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT) {
                return "default";
            }
        } catch (Throwable ignored) {}
        String saved = VortexGramPrefs.getAppIcon(ctx);
        return saved != null && !saved.isEmpty() ? saved : "default";
    }

    public static Drawable loadAppIconPreview(Context ctx, AppIconSpec spec) {
        if (ctx == null || spec == null) return null;
        try {
            PackageManager pm = ctx.getPackageManager();
            ComponentName cn = new ComponentName(ctx.getPackageName(), spec.aliasClass);
            ActivityInfo info = pm.getActivityInfo(cn, PackageManager.MATCH_DISABLED_COMPONENTS);
            if (info != null) {
                Drawable d = info.loadIcon(pm);
                if (d != null) return d;
            }
        } catch (Throwable ignored) {}
        try {
            if (spec.fallbackResId != 0) {
                return ctx.getDrawable(spec.fallbackResId);
            }
        } catch (Throwable ignored) {}
        return null;
    }

    public static Drawable loadNotifIconPreview(Context ctx, NotifIconSpec spec) {
        if (ctx == null || spec == null || spec.resId == 0) return null;
        try {
            return ctx.getDrawable(spec.resId);
        } catch (Throwable ignored) {
            return null;
        }
    }

    /**
     * Switches the active launcher activity-alias and cleanly restarts the app
     * so One UI / Android Launcher immediately updates the home screen icon.
     */
    public static boolean applyAppIconAndRestart(Activity activity, String iconKey) {
        if (activity == null || iconKey == null) return false;
        Context ctx = activity.getApplicationContext();
        AppIconSpec target = null;
        for (AppIconSpec spec : APP_ICONS) {
            if (spec.key.equals(iconKey)) {
                target = spec;
                break;
            }
        }
        if (target == null) return false;

        try {
            PackageManager pm = ctx.getPackageManager();
            String pkg = ctx.getPackageName();
            ComponentName targetCn = new ComponentName(pkg, target.aliasClass);

            ActivityInfo targetInfo = pm.getActivityInfo(targetCn, PackageManager.MATCH_DISABLED_COMPONENTS);
            if (targetInfo == null) {
                VortexGramLogManager.w(ctx, "[Icons] AppIcon alias missing: " + target.aliasClass);
                return false;
            }

            VortexGramPrefs.setAppIcon(ctx, target.key);
            VortexGramLogManager.i(ctx, "[Icons] AppIcon switched -> " + target.key + " (" + target.aliasClass + "), restarting");

            // 1. Enable target alias FIRST so launcher always has an enabled entry
            pm.setComponentEnabledSetting(
                targetCn,
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP
            );

            // 2. Disable all other aliases
            for (AppIconSpec other : APP_ICONS) {
                if (other.key.equals(target.key)) continue;
                try {
                    ComponentName otherCn = new ComponentName(pkg, other.aliasClass);
                    if (pm.getActivityInfo(otherCn, PackageManager.MATCH_DISABLED_COMPONENTS) != null) {
                        pm.setComponentEnabledSetting(
                            otherCn,
                            PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                            PackageManager.DONT_KILL_APP
                        );
                    }
                } catch (Throwable ignored) {}
            }

            // 3. Relaunch cleanly on the newly enabled alias without killing the newly launched task
            new Handler(Looper.getMainLooper()).postDelayed(() -> {
                try {
                    Intent restart = Intent.makeRestartActivityTask(targetCn);
                    restart.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                    ctx.startActivity(restart);
                } catch (Throwable t) {
                    VortexGramLogManager.w(ctx, "[Icons] Relaunch intent warning: " + t.getMessage());
                }
                try {
                    activity.finishAffinity();
                } catch (Throwable ignored) {}
            }, 150L);

            return true;
        } catch (Throwable t) {
            VortexGramLogManager.w(ctx, "[Icons] AppIcon switch error: " + t.getMessage());
            return false;
        }
    }

    private static int getStockNotifResId(Context ctx) {
        int cached = cachedStockNotifResId;
        if (cached >= 0) return cached;
        int resolved = 0x7f0806e1; // Telegram 13.4.6 drawable/notification
        if (ctx != null) {
            try {
                int id = ctx.getResources().getIdentifier("notification", "drawable", ctx.getPackageName());
                if (id != 0) resolved = id;
            } catch (Throwable ignored) {}
        }
        cachedStockNotifResId = resolved;
        return resolved;
    }

    private static int resolveCustomNotifResId(Context ctx) {
        if (ctx == null) return 0;
        String key = VortexGramPrefs.getNotifIcon(ctx);
        if (key == null || key.isEmpty() || "default".equals(key)) return 0;
        for (NotifIconSpec spec : NOTIF_ICONS) {
            if (spec.key.equals(key)) {
                return spec.resId;
            }
        }
        return 0;
    }

    /**
     * Hooked replacement for Notification.Builder.setSmallIcon(int).
     */
    public static Notification.Builder applySmallIcon(Notification.Builder builder, int icon) {
        if (builder == null) return null;
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx != null && icon == getStockNotifResId(ctx)) {
                int customResId = resolveCustomNotifResId(ctx);
                if (customResId != 0) {
                    long now = System.currentTimeMillis();
                    if (now - lastNotifLogMs > 15000L) {
                        lastNotifLogMs = now;
                        VortexGramLogManager.i(ctx, "[Icons] NotifIcon applied -> " + VortexGramPrefs.getNotifIcon(ctx)
                            + " (0x" + Integer.toHexString(customResId) + ")");
                    }
                    return builder.setSmallIcon(customResId);
                }
            }
        } catch (Throwable ignored) {}
        return builder.setSmallIcon(icon);
    }

    /**
     * Hooked replacement for Notification.Builder.setSmallIcon(int, int).
     */
    public static Notification.Builder applySmallIcon(Notification.Builder builder, int icon, int level) {
        if (builder == null) return null;
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx != null && icon == getStockNotifResId(ctx)) {
                int customResId = resolveCustomNotifResId(ctx);
                if (customResId != 0) {
                    return builder.setSmallIcon(customResId, level);
                }
            }
        } catch (Throwable ignored) {}
        return builder.setSmallIcon(icon, level);
    }
}
