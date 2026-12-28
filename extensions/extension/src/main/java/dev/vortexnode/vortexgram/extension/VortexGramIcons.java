package dev.vortexnode.vortexgram.extension;

import android.app.Notification;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.os.SystemClock;

public final class VortexGramIcons {

    public static final class AppIconSpec {
        public final String key;
        public final String aliasClass;
        public final String labelKey;
        public final int topColor;
        public final int bottomColor;
        public final int planeColor;
        public final boolean isStar;

        public AppIconSpec(String key, String aliasClass, String labelKey,
                           int topColor, int bottomColor, int planeColor, boolean isStar) {
            this.key = key;
            this.aliasClass = aliasClass;
            this.labelKey = labelKey;
            this.topColor = topColor;
            this.bottomColor = bottomColor;
            this.planeColor = planeColor;
            this.isStar = isStar;
        }
    }

    public static final class NotifIconSpec {
        public final String key;
        public final String labelKey;

        public NotifIconSpec(String key, String labelKey) {
            this.key = key;
            this.labelKey = labelKey;
        }
    }

    public static final AppIconSpec[] APP_ICONS = new AppIconSpec[] {
        new AppIconSpec("default", "org.telegram.messenger.DefaultIcon", "icon_default", 0xFF37AEE2, 0xFF1E96C8, 0xFFFFFFFF, false),
        new AppIconSpec("ocean",   "org.telegram.messenger.VgIconOcean", "icon_ocean",   0xFF00C6D7, 0xFF0082C8, 0xFFFFFFFF, false),
        new AppIconSpec("red",     "org.telegram.messenger.VgIconRed",   "icon_red",     0xFFF64C3F, 0xFFD62828, 0xFFFFFFFF, false),
        new AppIconSpec("green",   "org.telegram.messenger.VgIconGreen", "icon_green",   0xFF00D45A, 0xFF00A340, 0xFFFFFFFF, false),
        new AppIconSpec("yellow",  "org.telegram.messenger.VgIconYellow","icon_yellow",  0xFFFFDF00, 0xFFFFB800, 0xFFFFFFFF, false),
        new AppIconSpec("gray",    "org.telegram.messenger.VgIconGray",  "icon_gray",    0xFF78909C, 0xFF546E7A, 0xFFFFFFFF, false),
        new AppIconSpec("purple",  "org.telegram.messenger.VgIconPurple","icon_purple",  0xFFBA4AC9, 0xFF8E24AA, 0xFFFFFFFF, false),
        new AppIconSpec("pink",    "org.telegram.messenger.VgIconPink",  "icon_pink",    0xFFFF2E78, 0xFFD81B60, 0xFFFFFFFF, false),
        new AppIconSpec("orange",  "org.telegram.messenger.VgIconOrange","icon_orange",  0xFFFFB300, 0xFFF57C00, 0xFFFFFFFF, false),
        new AppIconSpec("black",   "org.telegram.messenger.VgIconBlack", "icon_black",   0xFF222222, 0xFF0D0D0D, 0xFFFFFFFF, false),
        new AppIconSpec("white",   "org.telegram.messenger.VgIconWhite", "icon_white",   0xFFFBFBFB, 0xFFE9E9E9, 0xFF363636, false),
        new AppIconSpec("premium", "org.telegram.messenger.PremiumIcon", "icon_premium", 0xFFB06AB3, 0xFF4568DC, 0xFFFFFFFF, true),
        new AppIconSpec("turbo",   "org.telegram.messenger.TurboIcon",   "icon_turbo",   0xFF29B6F6, 0xFF2962FF, 0xFFFFFFFF, false),
        new AppIconSpec("nox",     "org.telegram.messenger.NoxIcon",     "icon_nox",     0xFF1A2A3A, 0xFF0B141D, 0xFFFFFFFF, false),
        new AppIconSpec("vintage", "org.telegram.messenger.VintageIcon", "icon_vintage", 0xFF5E8CA8, 0xFF3D6580, 0xFFFFFFFF, false),
    };

    public static final NotifIconSpec[] NOTIF_ICONS = new NotifIconSpec[] {
        new NotifIconSpec("default",   "icon_default"),
        new NotifIconSpec("plane",     "notif_icon_plane"),
        new NotifIconSpec("circle",    "notif_icon_circle"),
        new NotifIconSpec("ring",      "notif_icon_ring"),
        new NotifIconSpec("circle_3d", "notif_icon_circle3d"),
        new NotifIconSpec("square",    "notif_icon_square"),
        new NotifIconSpec("ring_2",    "notif_icon_ring2"),
        new NotifIconSpec("ring_3",    "notif_icon_ring3"),
    };

    private static volatile int cachedNotifResId = -1;
    private static volatile String cachedNotifBmpKey = null;
    private static volatile Bitmap cachedNotifBmp = null;
    private static volatile long lastNotifLogMs = 0L;
    private static volatile String bridgeStatus = "uninitialized";

    public static void registerBridge(String status) {
        if (status != null && !status.isEmpty()) bridgeStatus = status;
    }

    public static String getBridgeStatus() {
        return bridgeStatus;
    }

    private VortexGramIcons() {}

    public static String getActiveAppIconKey(Context ctx) {
        if (ctx == null) return "default";
        try {
            PackageManager pm = ctx.getPackageManager();
            String pkg = ctx.getPackageName();
            for (AppIconSpec spec : APP_ICONS) {
                ComponentName cn = new ComponentName(pkg, spec.aliasClass);
                int state = pm.getComponentEnabledSetting(cn);
                if (state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED) {
                    return spec.key;
                }
            }
        } catch (Throwable ignored) {}
        String saved = VortexGramPrefs.getAppIcon(ctx);
        return saved != null && !saved.isEmpty() ? saved : "default";
    }

    public static boolean isAppIconAliasAvailable(Context ctx, AppIconSpec spec) {
        if (ctx == null || spec == null) return false;
        try {
            PackageManager pm = ctx.getPackageManager();
            ComponentName cn = new ComponentName(ctx.getPackageName(), spec.aliasClass);
            ActivityInfo info = pm.getActivityInfo(cn, PackageManager.MATCH_DISABLED_COMPONENTS);
            return info != null;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean applyAppIcon(Context ctx, String iconKey) {
        if (ctx == null || iconKey == null) return false;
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
            // Verify target alias exists before disabling anything
            if (pm.getActivityInfo(targetCn, PackageManager.MATCH_DISABLED_COMPONENTS) == null) {
                VortexGramLogManager.w(ctx, "[Icons] AppIcon alias missing: " + target.aliasClass);
                return false;
            }
            // Enable target FIRST so launcher always has an enabled icon
            pm.setComponentEnabledSetting(
                targetCn,
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP
            );
            // Disable all other existing aliases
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
            VortexGramPrefs.setAppIcon(ctx, target.key);
            VortexGramLogManager.i(ctx, "[Icons] AppIcon switched -> " + target.key + " (" + target.aliasClass + ")");
            return true;
        } catch (Throwable t) {
            VortexGramLogManager.w(ctx, "[Icons] AppIcon switch error: " + t.getMessage());
            return false;
        }
    }

    public static Drawable loadAppIconPreview(Context ctx, AppIconSpec spec, int sizePx) {
        if (ctx != null && spec != null) {
            // For stock Telegram icons (premium/turbo/nox/vintage/default), try real PackageManager icon first
            if ("premium".equals(spec.key) || "turbo".equals(spec.key)
                || "nox".equals(spec.key) || "vintage".equals(spec.key)
                || "default".equals(spec.key)) {
                try {
                    PackageManager pm = ctx.getPackageManager();
                    ComponentName cn = new ComponentName(ctx.getPackageName(), spec.aliasClass);
                    ActivityInfo info = pm.getActivityInfo(cn, PackageManager.MATCH_DISABLED_COMPONENTS);
                    if (info != null) {
                        Drawable d = info.loadIcon(pm);
                        if (d != null) return d;
                    }
                } catch (Throwable ignored) {}
            }
        }
        return new BitmapDrawable(ctx != null ? ctx.getResources() : null, renderAppIconPreviewBitmap(spec, sizePx));
    }

    public static Bitmap renderAppIconPreviewBitmap(AppIconSpec spec, int sizePx) {
        int s = Math.max(48, sizePx);
        Bitmap bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new LinearGradient(0f, 0f, 0f, s, spec.topColor, spec.bottomColor, Shader.TileMode.CLAMP));
        float r = s * 0.46f;
        c.drawCircle(s * 0.5f, s * 0.5f, r, p);
        p.setShader(null);

        if ("white".equals(spec.key)) {
            Paint border = new Paint(Paint.ANTI_ALIAS_FLAG);
            border.setStyle(Paint.Style.STROKE);
            border.setStrokeWidth(Math.max(1.5f, s * 0.02f));
            border.setColor(0x28000000);
            c.drawCircle(s * 0.5f, s * 0.5f, r - border.getStrokeWidth() * 0.5f, border);
        }

        if (spec.isStar) {
            Paint sp = new Paint(Paint.ANTI_ALIAS_FLAG);
            sp.setColor(spec.planeColor);
            Path star = new Path();
            float cx = s * 0.5f, cy = s * 0.5f;
            float outer = s * 0.28f, inner = s * 0.12f;
            for (int i = 0; i < 10; i++) {
                double ang = Math.toRadians(-90 + i * 36);
                float rad = (i % 2 == 0) ? outer : inner;
                float x = (float) (cx + Math.cos(ang) * rad);
                float y = (float) (cy + Math.sin(ang) * rad);
                if (i == 0) star.moveTo(x, y); else star.lineTo(x, y);
            }
            star.close();
            c.drawPath(star, sp);
        } else {
            drawTelegramPlane(c, s, 0.22f, 0.78f, 0.25f, 0.75f, spec.planeColor, true);
        }
        return bmp;
    }

    private static void drawTelegramPlane(Canvas c, float s, float left, float right, float top, float bottom, int color, boolean withShadow) {
        float w = (right - left) * s;
        float h = (bottom - top) * s;
        float ox = left * s;
        float oy = top * s;

        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.FILL);
        p.setColor(color);

        Path body = new Path();
        body.moveTo(ox + 0.00f * w, oy + 0.48f * h);
        body.lineTo(ox + 1.00f * w, oy + 0.04f * h);
        body.lineTo(ox + 0.84f * w, oy + 0.96f * h);
        body.lineTo(ox + 0.34f * w, oy + 0.62f * h);
        body.close();
        c.drawPath(body, p);

        if (withShadow) {
            int shadow = (color == 0xFFFFFFFF) ? 0x33000000 : 0x33FFFFFF;
            p.setColor(shadow);
            Path fold = new Path();
            fold.moveTo(ox + 0.34f * w, oy + 0.62f * h);
            fold.lineTo(ox + 0.83f * w, oy + 0.22f * h);
            fold.lineTo(ox + 0.56f * w, oy + 0.73f * h);
            fold.lineTo(ox + 0.45f * w, oy + 0.89f * h);
            fold.close();
            c.drawPath(fold, p);
        }
    }

    public static Bitmap renderNotificationIconBitmap(String key, int sizePx) {
        int s = Math.max(48, sizePx);
        Bitmap bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        Paint white = new Paint(Paint.ANTI_ALIAS_FLAG);
        white.setColor(Color.WHITE);
        white.setStyle(Paint.Style.FILL);

        Paint clear = new Paint(Paint.ANTI_ALIAS_FLAG);
        clear.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.CLEAR));
        clear.setStyle(Paint.Style.FILL);

        if ("plane".equals(key)) {
            drawMonochromePlanePath(c, s, 0.08f, 0.92f, 0.12f, 0.88f, white, clear);
        } else if ("circle".equals(key) || "default".equals(key)) {
            c.drawCircle(s * 0.5f, s * 0.5f, s * 0.44f, white);
            drawCutoutPlane(c, s, 0.22f, 0.76f, 0.26f, 0.74f, clear);
        } else if ("ring".equals(key)) {
            Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
            stroke.setColor(Color.WHITE);
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeWidth(s * 0.065f);
            c.drawCircle(s * 0.5f, s * 0.5f, s * 0.43f, stroke);
            c.drawCircle(s * 0.5f, s * 0.5f, s * 0.34f, white);
            drawCutoutPlane(c, s, 0.28f, 0.71f, 0.31f, 0.69f, clear);
        } else if ("circle_3d".equals(key)) {
            c.drawCircle(s * 0.5f, s * 0.5f, s * 0.44f, white);
            drawCutoutPlaneWithFold(c, s, 0.20f, 0.77f, 0.24f, 0.76f, clear, white);
        } else if ("square".equals(key)) {
            float pad = s * 0.09f;
            float cr = s * 0.22f;
            c.drawRoundRect(new RectF(pad, pad, s - pad, s - pad), cr, cr, white);
            drawCutoutPlane(c, s, 0.22f, 0.76f, 0.26f, 0.74f, clear);
        } else if ("ring_2".equals(key) || "ring_3".equals(key)) {
            Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
            stroke.setColor(Color.WHITE);
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeWidth(s * 0.06f);
            c.drawCircle(s * 0.5f, s * 0.5f, s * 0.43f, stroke);
            c.drawCircle(s * 0.5f, s * 0.5f, s * 0.33f, white);
            drawCutoutPlane(c, s, 0.29f, 0.71f, 0.30f, 0.68f, clear);
            // Small badge digit at bottom-left
            float bx = s * 0.28f, by = s * 0.75f, br = s * 0.17f;
            c.drawCircle(bx, by, br + s * 0.03f, clear);
            Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
            tp.setColor(Color.WHITE);
            tp.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
            tp.setTextSize(s * 0.28f);
            tp.setTextAlign(Paint.Align.CENTER);
            Paint.FontMetrics fm = tp.getFontMetrics();
            float ty = by - (fm.ascent + fm.descent) * 0.5f;
            c.drawText("ring_2".equals(key) ? "2" : "3", bx, ty, tp);
        } else {
            drawMonochromePlanePath(c, s, 0.08f, 0.92f, 0.12f, 0.88f, white, clear);
        }
        return bmp;
    }

    private static void drawMonochromePlanePath(Canvas c, float s, float l, float r, float t, float b, Paint fill, Paint cut) {
        float w = (r - l) * s, h = (b - t) * s, ox = l * s, oy = t * s;
        Path p = new Path();
        p.moveTo(ox + 0.00f * w, oy + 0.47f * h);
        p.lineTo(ox + 1.00f * w, oy + 0.04f * h);
        p.lineTo(ox + 0.83f * w, oy + 0.96f * h);
        p.lineTo(ox + 0.53f * w, oy + 0.72f * h);
        p.lineTo(ox + 0.39f * w, oy + 0.86f * h);
        p.lineTo(ox + 0.35f * w, oy + 0.61f * h);
        p.close();
        c.drawPath(p, fill);

        // Crisp inner fold cut line
        Path slit = new Path();
        slit.moveTo(ox + 0.38f * w, oy + 0.61f * h);
        slit.lineTo(ox + 0.82f * w, oy + 0.22f * h);
        slit.lineTo(ox + 0.46f * w, oy + 0.68f * h);
        slit.close();
        c.drawPath(slit, cut);
    }

    private static void drawCutoutPlane(Canvas c, float s, float l, float r, float t, float b, Paint cut) {
        float w = (r - l) * s, h = (b - t) * s, ox = l * s, oy = t * s;
        Path p = new Path();
        p.moveTo(ox + 0.00f * w, oy + 0.47f * h);
        p.lineTo(ox + 1.00f * w, oy + 0.04f * h);
        p.lineTo(ox + 0.83f * w, oy + 0.96f * h);
        p.lineTo(ox + 0.52f * w, oy + 0.72f * h);
        p.lineTo(ox + 0.39f * w, oy + 0.87f * h);
        p.lineTo(ox + 0.35f * w, oy + 0.61f * h);
        p.close();
        c.drawPath(p, cut);
    }

    private static void drawCutoutPlaneWithFold(Canvas c, float s, float l, float r, float t, float b, Paint cut, Paint white) {
        float w = (r - l) * s, h = (b - t) * s, ox = l * s, oy = t * s;
        drawCutoutPlane(c, s, l, r, t, b, cut);
        // Subtle white highlight ridge along wing fold
        Paint ridge = new Paint(Paint.ANTI_ALIAS_FLAG);
        ridge.setColor(Color.WHITE);
        ridge.setStyle(Paint.Style.STROKE);
        ridge.setStrokeWidth(Math.max(1.8f, s * 0.032f));
        ridge.setStrokeCap(Paint.Cap.ROUND);
        c.drawLine(ox + 0.39f * w, oy + 0.63f * h, ox + 0.80f * w, oy + 0.24f * h, ridge);
    }

    private static int getNotificationDrawableResId(Context ctx) {
        int cached = cachedNotifResId;
        if (cached != -1) return cached;
        try {
            int id = ctx.getResources().getIdentifier("notification", "drawable", ctx.getPackageName());
            cachedNotifResId = id;
            return id;
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private static Bitmap getActiveNotificationBitmap(String key) {
        if (key == null || "default".equals(key)) return null;
        if (key.equals(cachedNotifBmpKey) && cachedNotifBmp != null && !cachedNotifBmp.isRecycled()) {
            return cachedNotifBmp;
        }
        Bitmap bmp = renderNotificationIconBitmap(key, 96);
        cachedNotifBmpKey = key;
        cachedNotifBmp = bmp;
        return bmp;
    }

    public static Notification.Builder applySmallIcon(Notification.Builder builder, int iconResId) {
        if (builder == null) return null;
        try {
            if (Build.VERSION.SDK_INT >= 23) {
                Context ctx = VortexGramPrefs.getAppContext();
                if (ctx != null) {
                    String key = VortexGramPrefs.getNotifIcon(ctx);
                    if (key != null && !"default".equals(key)) {
                        int notifId = getNotificationDrawableResId(ctx);
                        if (notifId != 0 && iconResId == notifId) {
                            Bitmap bmp = getActiveNotificationBitmap(key);
                            if (bmp != null) {
                                long now = SystemClock.elapsedRealtime();
                                if (now - lastNotifLogMs >= 60000L) {
                                    lastNotifLogMs = now;
                                    VortexGramLogManager.i(ctx, "[Icons] NotifIcon applied: " + key);
                                }
                                return builder.setSmallIcon(Icon.createWithBitmap(bmp));
                            }
                        }
                    }
                }
            }
        } catch (Throwable ignored) {}
        return builder.setSmallIcon(iconResId);
    }

    public static Notification.Builder applySmallIcon(Notification.Builder builder, int iconResId, int iconLevel) {
        if (builder == null) return null;
        try {
            if (Build.VERSION.SDK_INT >= 23) {
                Context ctx = VortexGramPrefs.getAppContext();
                if (ctx != null) {
                    String key = VortexGramPrefs.getNotifIcon(ctx);
                    if (key != null && !"default".equals(key)) {
                        int notifId = getNotificationDrawableResId(ctx);
                        if (notifId != 0 && iconResId == notifId) {
                            Bitmap bmp = getActiveNotificationBitmap(key);
                            if (bmp != null) {
                                long now = SystemClock.elapsedRealtime();
                                if (now - lastNotifLogMs >= 60000L) {
                                    lastNotifLogMs = now;
                                    VortexGramLogManager.i(ctx, "[Icons] NotifIcon applied: " + key);
                                }
                                return builder.setSmallIcon(Icon.createWithBitmap(bmp));
                            }
                        }
                    }
                }
            }
        } catch (Throwable ignored) {}
        return builder.setSmallIcon(iconResId, iconLevel);
    }
}
