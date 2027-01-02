package dev.vortexnode.vortexgram.extension;

import android.app.Activity;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.Set;
import java.util.IdentityHashMap;
import java.util.Collections;
import java.lang.ref.WeakReference;
import android.app.Application;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.HapticFeedbackConstants;
import android.view.WindowInsets;
import android.graphics.Bitmap;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.PorterDuffXfermode;
import android.graphics.PorterDuff;
import android.graphics.LinearGradient;
import android.view.Choreographer;
import android.content.ContextWrapper;
import android.graphics.Typeface;
import android.text.Spannable;
import android.text.SpannableStringBuilder;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.util.SparseIntArray;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.SoundEffectConstants;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.Iterator;
import java.util.Locale;
import java.util.WeakHashMap;

public final class VortexGramHooks {
    private static final String OFFICIAL_PACKAGE_NAME = "org.telegram.messenger.web";
    private static final String OFFICIAL_CERT_SHA1 = "9723E5838612E9C7C08CA2C6573B6026D7A51F8F";
    private static final String OFFICIAL_CERT_SHA256 = "49C1522548EBACD46CE322B6FD47F6092BB745D0F88082145CAF35E14DCC38E1";
    private static volatile boolean firebasePkgLogged = false;
    private static volatile boolean firebaseCertLogged = false;
    private static final String CARD_TAG = "vortexgram_native_settings_card";

    // R8-proof structural predicates for repackaged TL classes (Telegram 13.5.0+)
    private static boolean hasPublicField(Class<?> cls, String name) {
        if (cls == null || cls.isPrimitive()) return false;
        try {
            cls.getField(name);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean isTlUserClass(Class<?> cls) {
        if (cls == null || cls.isPrimitive()) return false;
        return cls.getName().endsWith("TLRPC$User")
            || (hasPublicField(cls, "first_name") && hasPublicField(cls, "phone") && hasPublicField(cls, "premium"));
    }

    public static boolean isTlChatClass(Class<?> cls) {
        if (cls == null || cls.isPrimitive()) return false;
        return cls.getName().endsWith("TLRPC$Chat")
            || (hasPublicField(cls, "noforwards") && hasPublicField(cls, "megagroup") && hasPublicField(cls, "broadcast"));
    }

    public static boolean isTlDialogClass(Class<?> cls) {
        if (cls == null || cls.isPrimitive()) return false;
        return cls.getName().endsWith("TLRPC$Dialog")
            || (hasPublicField(cls, "unread_count") && hasPublicField(cls, "folder_id") && hasPublicField(cls, "top_message"));
    }

    public static boolean isTlWebPageClass(Class<?> cls) {
        if (cls == null || cls.isPrimitive()) return false;
        return cls.getName().endsWith("TLRPC$WebPage")
            || (hasPublicField(cls, "display_url") && hasPublicField(cls, "site_name") && hasPublicField(cls, "embed_url"));
    }

    private static final String[] FEATURES_KEYWORDS = new String[] {
        "telegram features",
        "возможности telegram",
        "можливості telegram",
        "funciones de telegram",
        "recursos do telegram",
        "telegram-funktionen",
        "fonctionnalités de telegram",
        "funzioni di telegram",
        "funkcje telegrama",
        "telegram özellikleri",
        "ميزات تيليجرام",
        "ویژگی‌های تلگرام",
        "telegram की विशेषताएँ",
        "telegram 功能",
        "telegram の機能",
        "telegram 기능",
        "fitur telegram",
        "tính năng telegram",
        "telegram-functies",
        "vipengele vya telegram"
    };

    private static volatile Method cachedSendRequestMethod;

    private static final String[] UPSELL_KEYWORDS = new String[] {
        "telegram premium",
        "telegram stars",
        "звёзды telegram",
        "звезды telegram",
        "зірки telegram",
        "estrellas de telegram",
        "estrelas do telegram",
        "telegram-sterne",
        "étoiles telegram",
        "stelle telegram",
        "gwiazdki telegram",
        "telegram yıldızları",
        "نجوم تيليجرام",
        "ستاره‌های تلگرام",
        "telegram 星星",
        "telegram スター",
        "telegram 별",
        "bintang telegram",
        "sao telegram",
        "telegram-sterren",
        "nyota za telegram",
        "telegram business",
        "telegram для бизнеса",
        "telegram для бізнесу",
        "telegram para empresas",
        "telegram für unternehmen",
        "telegram pour entreprises",
        "telegram per aziende",
        "telegram dla firm",
        "telegram işletme",
        "تيليجرام للأعمال",
        "تلگرام برای کسب‌وکار",
        "telegram 商业版",
        "telegram ビジネス",
        "telegram 비즈니스",
        "telegram bisnis",
        "telegram doanh nghiệp",
        "telegram voor bedrijven",
        "send a gift",
        "отправить подарок",
        "надіслати подарунок",
        "enviar un regalo",
        "enviar presente",
        "geschenk senden",
        "envoyer un cadeau",
        "invia un regalo",
        "wyślij prezent",
        "hediye gönder",
        "إرسال هدية",
        "ارسال هدیه",
        "उपहार भेजें",
        "发送礼物",
        "ギフトを贈る",
        "선물 보내기",
        "kirim hadiah",
        "gửi quà",
        "cadeau sturen",
        "tuma zawadi"
    };

    private static volatile Object lastOrigFormatter;
    private static volatile Object lastSecFormatter;
    private static volatile Method fastDateGetPattern;
    private static volatile Method fastDateGetLocale;
    private static volatile Method fastDateGetInstance;
    private static volatile Field userSelfField;
    private static volatile String themeKeyClassName;
    private static volatile String themeKeyMethodName;
    private static volatile String themeClassName;
    private static volatile String themeGetColorMethodName;
    private static volatile String themeIsDarkMethodName;
    private static volatile Method cachedThemeKeyLookup;
    private static volatile Method cachedThemeGetColor;
    private static volatile Method cachedThemeIsDark;


    private static volatile boolean localPremiumPatched = false;

    private VortexGramHooks() {}

    public static void onApplicationCreate(Context ctx) {
        try {
            VortexGramPrefs.init(ctx);
            VortexGramLogManager.init(ctx);
            VortexGramLogManager.i(ctx, "onApplicationCreate hook active");
            registerActivityTracker(ctx);
            VortexLockPlayerActivity.syncReceiverState(ctx);
            VortexGramMonet.invalidate();
        } catch (Throwable t) {
            VortexGramLogManager.e(ctx, "onApplicationCreate failed", t);
        }
    }

    public static String resolveFirebasePackage(String original) {
        if (!firebasePkgLogged) {
            firebasePkgLogged = true;
            VortexGramLogManager.i(
                VortexGramPrefs.getAppContext(),
                "Firebase X-Android-Package mapped (" + original + " -> " + OFFICIAL_PACKAGE_NAME + ")"
            );
        }
        return OFFICIAL_PACKAGE_NAME;
    }

    public static String resolveFirebaseCertSha1(String original) {
        if (!firebaseCertLogged) {
            firebaseCertLogged = true;
            VortexGramLogManager.i(
                VortexGramPrefs.getAppContext(),
                "Firebase X-Android-Cert SHA-1 mapped"
            );
        }
        return OFFICIAL_CERT_SHA1;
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
                "ConnectionsManager cert SHA-256 spoofed");
            return spoofed;
        } catch (Throwable t) {
            return OFFICIAL_CERT_SHA256;
        }
    }

    public static boolean isDisableUpdateChecksEnabled() {
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            boolean enabled = ctx == null || VortexGramPrefs.isDisableUpdateChecks(ctx);
            if (enabled) VortexGramLogManager.recordUpdateBlocked();
            return enabled;
        } catch (Throwable ignored) { return true; }
    }

    public static boolean isDisableAnalyticsEnabled() {
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            boolean enabled = ctx == null || VortexGramPrefs.isDisableAnalytics(ctx);
            if (enabled) VortexGramLogManager.recordAnalyticsBlocked("saveAppLog");
            return enabled;
        } catch (Throwable ignored) { return true; }
    }

    public static boolean isHideAdsEnabled() {
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            boolean enabled = ctx == null || VortexGramPrefs.isHideAds(ctx);
            if (enabled) VortexGramLogManager.recordAdBlocked("VideoAds");
            return enabled;
        } catch (Throwable ignored) { return true; }
    }

    public static boolean isHideChannelAdsEnabled() {
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            boolean enabled = ctx == null || VortexGramPrefs.isHideAds(ctx);
            if (enabled) VortexGramLogManager.recordAdBlocked("SponsoredMessages");
            return enabled;
        } catch (Throwable ignored) { return true; }
    }

    private static volatile boolean storiesTempRevealed = false;

    public static boolean isStoriesTempRevealed() {
        return storiesTempRevealed;
    }

    public static void setStoriesTempRevealed(boolean revealed) {
        storiesTempRevealed = revealed;
    }

    public static void resetStoriesTempRevealed() {
        storiesTempRevealed = false;
    }

    private static boolean isStoriesCurrentlyHidden(Context ctx) {
        if (ctx == null) return false;
        int mode = VortexGramPrefs.getStoriesMode(ctx);
        if (mode == VortexGramPrefs.STORIES_MODE_HIDE) return true;
        if (mode == VortexGramPrefs.STORIES_MODE_MENU) return !storiesTempRevealed;
        return false;
    }

    public static boolean isHideStoriesEnabled() {
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            boolean enabled = isStoriesCurrentlyHidden(ctx);
            if (enabled) VortexGramLogManager.recordStoriesHidden(ctx, "DialogsActivity");
            return enabled;
        } catch (Throwable ignored) { return false; }
    }

    public static boolean shouldHideDialogStoriesCell(View cell) {
        try {
            Context ctx = cell != null ? cell.getContext() : VortexGramPrefs.getAppContext();
            if (isStoriesCurrentlyHidden(ctx)) {
                if (cell != null && cell.getVisibility() != View.GONE) {
                    cell.setVisibility(View.GONE);
                }
                VortexGramLogManager.recordStoriesHidden(ctx, "DialogStoriesCell");
                return true;
            }
        } catch (Throwable ignored) {}
        return false;
    }

    public static boolean filterAllowAppHash(boolean original) {
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx != null && VortexGramPrefs.isPreferInAppLoginCodes(ctx)) {
                VortexGramLogManager.i(ctx, "Prefer in-app login codes: allow_firebase/allow_app_hash forced false");
                return false;
            }
        } catch (Throwable ignored) {}
        return original;
    }

    public static boolean isHideUpsellsEnabled() {
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            return ctx != null && VortexGramPrefs.isHideUpsells(ctx);
        } catch (Throwable ignored) { return false; }
    }

    public static String formatExactCounter(int[] rounded, int number) {
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx != null && VortexGramPrefs.isExactCounters(ctx)) {
                if (rounded != null && rounded.length > 0) {
                    rounded[0] = number;
                }
                VortexGramLogManager.recordExactCountersActive(ctx);
                return String.valueOf(number);
            }
        } catch (Throwable ignored) {}
        return null;
    }

    public static Object maybeWrapDayFormatter(Object original) {
        if (original == null) return null;
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx == null || !VortexGramPrefs.isShowSeconds(ctx)) {
                return original;
            }
            if (original == lastOrigFormatter && lastSecFormatter != null) {
                return lastSecFormatter;
            }
            Class<?> cls = original.getClass();
            if (fastDateGetPattern == null) {
                fastDateGetPattern = cls.getMethod("getPattern");
                fastDateGetLocale = cls.getMethod("getLocale");
                fastDateGetInstance = cls.getMethod("getInstance", String.class, Locale.class);
            }
            Object patObj = fastDateGetPattern.invoke(original);
            if (!(patObj instanceof String)) return original;
            String pat = (String) patObj;
            if (!pat.contains("mm") || pat.contains("ss")) {
                return original;
            }
            String secPat = pat.replaceFirst("mm", "mm:ss");
            Locale loc = (Locale) fastDateGetLocale.invoke(original);
            Object wrapped = fastDateGetInstance.invoke(null, secPat, loc != null ? loc : Locale.US);
            if (wrapped != null) {
                lastOrigFormatter = original;
                lastSecFormatter = wrapped;
                VortexGramLogManager.recordShowSecondsActive(ctx, secPat);
                return wrapped;
            }
        } catch (Throwable ignored) {}
        return original;
    }

    public static CharSequence filterSettingsHeaderSubtitle(CharSequence text) {
        if (text == null) return null;
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx == null || !VortexGramPrefs.isHidePhoneNumber(ctx)) {
                return text;
            }
            String s = text.toString();
            VortexGramLogManager.recordHidePhoneActive(ctx, "SettingsHeader");
            int bulletAt = s.indexOf(" • @");
            if (bulletAt >= 0) {
                return s.substring(bulletAt + 3);
            }
            int atIdx = s.indexOf('@');
            if (atIdx >= 0) {
                return s.substring(atIdx);
            }
            return "";
        } catch (Throwable ignored) {
            return text;
        }
    }

    public static String filterOwnProfilePhone(Object user, String phone) {
        if (phone == null || phone.isEmpty() || user == null) return phone;
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx == null || !VortexGramPrefs.isHidePhoneNumber(ctx)) {
                return phone;
            }
            if (userSelfField == null) {
                userSelfField = user.getClass().getField("self");
            }
            if (userSelfField.getBoolean(user)) {
                VortexGramLogManager.recordHidePhoneActive(ctx, "OwnProfile");
                return null;
            }
        } catch (Throwable ignored) {}
        return phone;
    }

    public static boolean shouldAutoExpandQuotes() {
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx != null && VortexGramPrefs.isAutoExpandQuotes(ctx)) {
                VortexGramLogManager.recordAutoExpandQuotesActive(ctx);
                return true;
            }
        } catch (Throwable ignored) {}
        return false;
    }

    public static void registerThemeAccess(
            String keyClassName,
            String keyMethodName,
            String tClassName,
            String getColorMethod,
            String isDarkMethod) {
        themeKeyClassName = keyClassName;
        themeKeyMethodName = keyMethodName;
        themeClassName = tClassName;
        themeGetColorMethodName = getColorMethod;
        themeIsDarkMethodName = isDarkMethod;
        VortexGramMonet.registerThemeKeyClass(keyClassName, keyMethodName);
    }

    public static android.graphics.drawable.Drawable getAmoledWallpaperDrawable() {
        return VortexGramMonet.getAmoledWallpaperDrawable();
    }

    public static Boolean getTelegramThemeDarkOrNull(Context ctx) {
        try {
            if (ctx != null && themeClassName != null && themeIsDarkMethodName != null) {
                Method m = cachedThemeIsDark;
                if (m == null) {
                    Class<?> cls = Class.forName(themeClassName, false, ctx.getClassLoader());
                    m = cls.getMethod(themeIsDarkMethodName);
                    cachedThemeIsDark = m;
                }
                Object res = m.invoke(null);
                if (res instanceof Boolean) return (Boolean) res;
            }
        } catch (Throwable ignored) {}
        return null;
    }

    public static boolean isTelegramThemeDark(Context ctx) {
        Boolean b = getTelegramThemeDarkOrNull(ctx);
        return b != null ? b : VortexGramOneUi.isSystemDark(ctx);
    }

    public static int getTelegramThemeColorKeyId(Context ctx, String keyName) {
        try {
            if (ctx == null || keyName == null) return -1;
            if (themeKeyClassName == null || themeKeyMethodName == null) return -1;
            Method keyLookup = cachedThemeKeyLookup;
            if (keyLookup == null) {
                Class<?> kCls = Class.forName(themeKeyClassName, false, ctx.getClassLoader());
                keyLookup = kCls.getMethod(themeKeyMethodName, String.class);
                cachedThemeKeyLookup = keyLookup;
            }
            Object idObj = keyLookup.invoke(null, keyName);
            if (idObj instanceof Integer) {
                return (Integer) idObj;
            }
        } catch (Throwable ignored) {}
        return -1;
    }

    public static int getTelegramThemeColor(Context ctx, String keyName, int fallback) {
        try {
            if (ctx == null || keyName == null) return fallback;
            if (themeKeyClassName == null || themeKeyMethodName == null
                    || themeClassName == null || themeGetColorMethodName == null) {
                return fallback;
            }
            Method keyLookup = cachedThemeKeyLookup;
            if (keyLookup == null) {
                Class<?> kCls = Class.forName(themeKeyClassName, false, ctx.getClassLoader());
                keyLookup = kCls.getMethod(themeKeyMethodName, String.class);
                cachedThemeKeyLookup = keyLookup;
            }
            Object idObj = keyLookup.invoke(null, keyName);
            if (!(idObj instanceof Integer)) return fallback;
            int id = (Integer) idObj;
            if (id < 0) return fallback;

            Method getColor = cachedThemeGetColor;
            if (getColor == null) {
                Class<?> tCls = Class.forName(themeClassName, false, ctx.getClassLoader());
                getColor = tCls.getMethod(themeGetColorMethodName, int.class);
                cachedThemeGetColor = getColor;
            }
            Object colObj = getColor.invoke(null, id);
            if (colObj instanceof Integer) {
                int col = (Integer) colObj;
                if (col != 0) return col;
            }
        } catch (Throwable ignored) {}
        return fallback;
    }

    public static int getThemeOverrideColor(int key, boolean isDark) {
        return VortexGramMonet.getThemeOverrideColor(key, isDark);
    }


    public static boolean shouldDisableChatSwipe() {
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx != null && VortexGramPrefs.isDisableChatSwipe(ctx)) {
                VortexGramLogManager.recordDisableChatSwipeActive(ctx);
                return true;
            }
        } catch (Throwable ignored) {}
        return false;
    }

    public static boolean shouldDisableNextChannel() {
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx != null && VortexGramPrefs.isDisableNextChannel(ctx)) {
                VortexGramLogManager.recordDisableNextChannelActive(ctx);
                return true;
            }
        } catch (Throwable ignored) {}
        return false;
    }

    private static volatile Boolean cachedDisablePullToArchive = null;

    public static void setCachedDisablePullToArchive(boolean enabled) {
        cachedDisablePullToArchive = Boolean.valueOf(enabled);
    }

    private static volatile java.lang.reflect.Method cachedRvGetViewOffset;
    private static volatile java.lang.reflect.Method cachedRvSetViewsOffset;
    private static volatile java.lang.reflect.Method cachedRvGetScrollState;
    private static volatile boolean dialogsGapDiagLogged = false;

    /**
     * Guard hooked at index 0 of DialogsRecyclerView.onMeasure(II)V.
     * Resets any stuck pull-to-archive / overscroll viewsOffset when idle (scrollState == 0)
     * and logs diagnostic details if an unexpected top gap ever appears above the first chat row.
     */
    public static void guardDialogsRecyclerViewOffset(View rv) {
        if (rv == null) return;
        try {
            if (cachedRvGetScrollState == null) {
                cachedRvGetScrollState = rv.getClass().getMethod("getScrollState");
            }
            Object stObj = cachedRvGetScrollState.invoke(rv);
            int scrollState = (stObj instanceof Integer) ? ((Integer) stObj).intValue() : 0;
            if (scrollState != 0) return;

            if (cachedRvGetViewOffset == null) {
                cachedRvGetViewOffset = rv.getClass().getMethod("getViewOffset");
            }
            Object offObj = cachedRvGetViewOffset.invoke(rv);
            float offset = (offObj instanceof Float) ? ((Float) offObj).floatValue() : 0f;
            if (offset > 1f && shouldDisablePullToArchive()) {
                if (cachedRvSetViewsOffset == null) {
                    cachedRvSetViewsOffset = rv.getClass().getMethod("setViewsOffset", float.class);
                }
                cachedRvSetViewsOffset.invoke(rv, 0f);
                VortexGramLogManager.i(rv.getContext(), "[DialogsGuard] Reset stuck viewsOffset=" + Math.round(offset) + "px");
            } else if (!dialogsGapDiagLogged && rv instanceof android.view.ViewGroup) {
                android.view.ViewGroup vg = (android.view.ViewGroup) rv;
                if (vg.getChildCount() > 0) {
                    View c0 = vg.getChildAt(0);
                    int padTop = rv.getPaddingTop();
                    int gap = (c0 != null) ? (c0.getTop() - padTop) : 0;
                    int threshold = Math.round(36f * rv.getResources().getDisplayMetrics().density);
                    if (c0 != null && gap > threshold) {
                        dialogsGapDiagLogged = true;
                        VortexGramLogManager.w(rv.getContext(),
                            "[DialogsGuard] Top gap detected: gap=" + gap
                            + "px padTop=" + padTop
                            + " c0Top=" + c0.getTop()
                            + " c0Ty=" + Math.round(c0.getTranslationY())
                            + " viewOffset=" + Math.round(offset)
                            + " c0=" + c0.getClass().getSimpleName());
                    }
                }
            }
        } catch (Throwable ignored) {}
    }

    public static boolean shouldDisablePullToArchive() {
        try {
            Boolean cached = cachedDisablePullToArchive;
            if (cached != null) {
                return cached.booleanValue();
            }
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx != null) {
                boolean enabled = VortexGramPrefs.isDisablePullToArchive(ctx);
                cachedDisablePullToArchive = Boolean.valueOf(enabled);
                if (enabled) {
                    VortexGramLogManager.recordDisablePullToArchiveActive(ctx);
                }
                return enabled;
            }
        } catch (Throwable ignored) {}
        return false;
    }

    public static boolean shouldDisableNextTopic() {
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx != null && VortexGramPrefs.isDisableNextTopic(ctx)) {
                VortexGramLogManager.recordDisableNextTopicActive(ctx);
                return true;
            }
        } catch (Throwable ignored) {}
        return false;
    }

    public static void markLocalPremiumPatched() {
        localPremiumPatched = true;
    }

    public static boolean isLocalPremiumPatched() {
        return localPremiumPatched;
    }

    private static volatile boolean restrictionsPatched = false;

    public static void markRestrictionsPatched() {
        restrictionsPatched = true;
    }

    public static boolean isRestrictionsPatched() {
        return restrictionsPatched;
    }

    private static volatile boolean extendedMessageActionsPatched = false;

    public static void markExtendedMessageActionsPatched() {
        extendedMessageActionsPatched = true;
    }

    public static boolean isExtendedMessageActionsPatched() {
        return extendedMessageActionsPatched;
    }

    public static boolean shouldBypassRestrictions() {
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx != null && VortexGramPrefs.isBypassRestrictions(ctx)) {
                VortexGramLogManager.recordBypassRestrictionsActive(ctx);
                return true;
            }
        } catch (Throwable ignored) {}
        return false;
    }

    private static volatile boolean lastRealServerPremium = false;

    public static boolean isLocalPremiumEnabled() {
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx != null && VortexGramPrefs.isLocalPremium(ctx)) {
                VortexGramLogManager.recordLocalPremiumActive(ctx);
                return true;
            }
        } catch (Throwable ignored) {}
        return false;
    }

    public static boolean resolveLocalPremium(boolean realPremium) {
        lastRealServerPremium = realPremium;
        return realPremium || isLocalPremiumEnabled();
    }

    public static boolean shouldForceLocalTranscription() {
        return !lastRealServerPremium && isLocalPremiumEnabled();
    }

    public static boolean shouldAllowServerPremiumUi(boolean reportedPremium) {
        if (!reportedPremium) return false;
        return !shouldForceLocalTranscription();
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
     * Injects a standalone VortexGram card at the top of Telegram's Settings tab (above Account),
     * aligned with Telegram 13.5.0 native rows and using a fixed-brand Telegram-style squircle icon.
     * Also removes Premium / Stars / Business / Gift promo items when hide_upsells is enabled.
     */
    private static volatile String uItemClassName = null;
    private static volatile String uItemAsCustomMethod = null;
    private static volatile String uItemTitleField = null;
    private static volatile String uItemSubField = null;
    private static volatile String uItemViewTypeField = null;

    public static void registerUItemBridge(String packed) {
        if (packed == null || packed.isEmpty()) return;
        String[] parts = packed.split("\\|", -1);
        if (parts.length < 5) return;
        if (!parts[0].isEmpty()) uItemClassName = parts[0];
        if (!parts[1].isEmpty()) uItemAsCustomMethod = parts[1];
        if (!parts[2].isEmpty()) uItemTitleField = parts[2];
        if (!parts[3].isEmpty()) uItemSubField = parts[3];
        if (!parts[4].isEmpty()) uItemViewTypeField = parts[4];
    }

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

            boolean hideUpsells = VortexGramPrefs.isHideUpsells(ctx);
            boolean hideDrawerPromo = VortexGramPrefs.isHideDrawerPromo(ctx);
            if (hideUpsells || hideDrawerPromo) {
                filterUpsellItems(ctx, items, hideUpsells, hideDrawerPromo);
            }

            String clsName = uItemClassName;
            String customMethod = uItemAsCustomMethod;
            if (clsName == null || customMethod == null) {
                VortexGramLogManager.e(ctx, "injectSettingsCard: UItem bridge not registered", null);
                return;
            }
            View cardView = buildNativeTopCard(ctx);
            Class<?> uItemClass = Class.forName(clsName, false, settingsActivity.getClass().getClassLoader());
            Method asCustom = uItemClass.getMethod(customMethod, View.class);
            Object customItem = asCustom.invoke(null, cardView);

            int insertIdx = items.size() > 1 ? 1 : 0;
            items.add(insertIdx, customItem);
            VortexGramLogManager.dInjectSettingsCard(ctx, insertIdx, items.size());
        } catch (Throwable t) {
            VortexGramLogManager.e(VortexGramPrefs.getAppContext(), "injectSettingsCard failed", t);
        }
    }

    @SuppressWarnings({"rawtypes"})
    private static void filterUpsellItems(Context ctx, ArrayList items, boolean hideUpsells, boolean hideDrawerPromo) {
        java.util.ArrayList<String> removedTitles = new java.util.ArrayList<>();
        Field titleField = null;
        Field subField = null;
        Field viewTypeField = null;
        try {
            Iterator it = items.iterator();
            while (it.hasNext()) {
                Object item = it.next();
                if (item == null) continue;
                if (titleField == null && subField == null && viewTypeField == null) {
                    String tf = uItemTitleField;
                    String sf = uItemSubField;
                    String vtf = uItemViewTypeField;
                    if (tf != null) {
                        try { titleField = item.getClass().getField(tf); } catch (Throwable ignored) {}
                    }
                    if (sf != null) {
                        try { subField = item.getClass().getField(sf); } catch (Throwable ignored) {}
                    }
                    if (vtf != null) {
                        try { viewTypeField = item.getClass().getField(vtf); } catch (Throwable ignored) {}
                    }
                }
                String title = null;
                if (titleField != null) {
                    Object tv = titleField.get(item);
                    if (tv != null) title = tv.toString();
                }
                if (title == null && subField != null) {
                    Object sv = subField.get(item);
                    if (sv != null) title = sv.toString();
                }
                if (title != null && ((hideUpsells && isUpsellTitle(title)) || (hideDrawerPromo && isFeaturesTitle(title)))) {
                    it.remove();
                    removedTitles.add(title);
                }
            }
            // Collapse adjacent shadow/divider items left behind after removing the promo block
            if (!removedTitles.isEmpty() && viewTypeField != null) {
                Object prev = null;
                Iterator it2 = items.iterator();
                while (it2.hasNext()) {
                    Object cur = it2.next();
                    if (cur != null && prev != null) {
                        int vtPrev = viewTypeField.getInt(prev);
                        int vtCur = viewTypeField.getInt(cur);
                        Object tPrev = titleField != null ? titleField.get(prev) : null;
                        Object tCur = titleField != null ? titleField.get(cur) : null;
                        if (vtPrev == vtCur && tPrev == null && tCur == null) {
                            it2.remove();
                            continue;
                        }
                    }
                    prev = cur;
                }
            }
            if (!removedTitles.isEmpty()) {
                VortexGramLogManager.recordUpsellBatch(ctx, removedTitles);
            }
        } catch (Throwable t) {
            VortexGramLogManager.e(ctx, "filterUpsellItems failed", t);
        }
    }

    private static boolean isUpsellTitle(String raw) {
        String low = raw.trim().toLowerCase(Locale.ROOT);
        for (String kw : UPSELL_KEYWORDS) {
            if (low.equals(kw) || low.startsWith(kw + " ") || low.startsWith(kw + "\n")) {
                return true;
            }
        }
        return false;
    }

    private static boolean isFeaturesTitle(String raw) {
        String low = raw.trim().toLowerCase(Locale.ROOT);
        for (String kw : FEATURES_KEYWORDS) {
            if (low.equals(kw) || low.startsWith(kw + " ") || low.startsWith(kw + "\n")) {
                return true;
            }
        }
        return false;
    }

    private static View buildNativeTopCard(Context ctx) {
        final View.OnClickListener openClick = v -> openSettings(v.getContext());

        FrameLayout wrap = new FrameLayout(ctx);
        wrap.setTag(CARD_TAG);
        wrap.setLayoutParams(new ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ));
        // Outer horizontal margin aligned with native Telegram Settings card
        wrap.setPadding(
            VortexGramOneUi.dp(ctx, 12),
            VortexGramOneUi.dp(ctx, 6),
            VortexGramOneUi.dp(ctx, 12),
            VortexGramOneUi.dp(ctx, 8)
        );
        wrap.setClickable(true);
        wrap.setFocusable(true);
        wrap.setOnClickListener(openClick);

        boolean dark = isTelegramThemeDark(ctx);
        int cardBg = getTelegramThemeColor(ctx, "windowBackgroundWhite", dark ? 0xFF1F2A36 : 0xFFFFFFFF);
        int titleColor = getTelegramThemeColor(ctx, "windowBackgroundWhiteBlackText", dark ? 0xFFFFFFFF : 0xFF010102);
        int subColor = getTelegramThemeColor(ctx, "windowBackgroundWhiteGrayText2", dark ? 0xFF8393A3 : 0xFF6B6B73);
        int chevronColor = getTelegramThemeColor(ctx, "windowBackgroundWhiteGrayIcon", dark ? 0xFF7D90A4 : 0xFF8C8C96);

        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        // Inner padding pixel-aligned with Telegram's Account / Chat Settings icons (x=80px @ 411dp)
        card.setPadding(
            VortexGramOneUi.dp(ctx, 6),
            VortexGramOneUi.dp(ctx, 10),
            VortexGramOneUi.dp(ctx, 14),
            VortexGramOneUi.dp(ctx, 10)
        );
        card.setBackground(VortexGramOneUi.createRoundedRipple(ctx, cardBg, 16f));
        card.setClickable(true);
        card.setFocusable(true);
        card.setOnClickListener(openClick);

        // Fixed-brand Telegram-style squircle icon (28dp, blue-cyan gradient, never Material You tinted)
        View badge = VortexGramOneUi.createVortexSquircleIcon(ctx, 28, 18);
        badge.setClickable(false);
        badge.setFocusable(false);
        card.addView(badge);

        LinearLayout col = new LinearLayout(ctx);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        col.setClickable(false);
        col.setFocusable(false);

        LinearLayout titleRow = new LinearLayout(ctx);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        titleRow.setClickable(false);
        titleRow.setFocusable(false);

        TextView title = new TextView(ctx);
        title.setText("VortexGram");
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        title.setTextColor(titleColor);
        title.setClickable(false);
        title.setFocusable(false);
        titleRow.addView(title);
        if (VortexGramPrefs.hasAnyNewFeatures(ctx)) {
            titleRow.addView(VortexGramOneUi.createTealDot(ctx));
        }
        col.addView(titleRow);

        TextView sub = new TextView(ctx);
        sub.setText("v" + VortexGramPrefs.getBuildVersion(ctx) + " \u00B7 " + VortexGramLocales.t(ctx, "title_settings"));
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        sub.setTextColor(subColor);
        sub.setPadding(0, VortexGramOneUi.dp(ctx, 1), 0, 0);
        sub.setClickable(false);
        sub.setFocusable(false);
        col.addView(sub);

        card.addView(col);
        View chevron = new VortexGramOneUi.VectorChevron(ctx, false, chevronColor);
        chevron.setClickable(false);
        chevron.setFocusable(false);
        card.addView(chevron);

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


    private static volatile long sForceQuoteOverrideUntilMs = 0L;

    public static void setForceQuoteOverride(long durationMs) {
        sForceQuoteOverrideUntilMs = android.os.SystemClock.uptimeMillis() + Math.max(0L, durationMs);
    }

    public static void suppressSendConfirmForPeer(long peer, long durationMs) {
        sQuickSaveBypassPeer = peer;
        sQuickSaveBypassUntilMs = android.os.SystemClock.uptimeMillis() + Math.max(0L, durationMs);
    }

    private static volatile boolean qsLaunchGetFragTried = false;

    public static Object getLastTelegramFragment() {
        try {
            Class<?> la = Class.forName("org.telegram.ui.LaunchActivity");
            // Tier 1: unobfuscated static LaunchActivity.getLastFragment() if present
            if (!qsLaunchGetFragTried) {
                qsLaunchGetFragTried = true;
                try {
                    Method m = la.getDeclaredMethod("getLastFragment");
                    m.setAccessible(true);
                    qsLaunchGetFragMethod = m;
                } catch (Throwable ignored) {}
            }
            if (qsLaunchGetFragMethod != null) {
                Object frag = qsLaunchGetFragMethod.invoke(null);
                if (frag != null) return frag;
            }

            // Tier 2: static LaunchActivity instance -> ActionBarLayout / layers list -> getLastFragment()
            Object launchInstance = null;
            for (Field f : la.getDeclaredFields()) {
                if (!Modifier.isStatic(f.getModifiers())) continue;
                if (f.getType() != la) continue;
                try {
                    f.setAccessible(true);
                    Object v = f.get(null);
                    if (v != null) {
                        launchInstance = v;
                        break;
                    }
                } catch (Throwable ignored) {}
            }
            if (launchInstance != null) {
                // 2a: check List fields (e.g. layersActionBarLayout / Q) from tail
                for (Field f : la.getDeclaredFields()) {
                    if (Modifier.isStatic(f.getModifiers())) continue;
                    if (!List.class.isAssignableFrom(f.getType())) continue;
                    try {
                        f.setAccessible(true);
                        Object v = f.get(launchInstance);
                        if (v instanceof List) {
                            List<?> list = (List<?>) v;
                            for (int i = list.size() - 1; i >= 0; i--) {
                                Object item = list.get(i);
                                Object frag = invokeGetLastFragmentOnLayout(item);
                                if (frag != null) return frag;
                            }
                        }
                    } catch (Throwable ignored) {}
                }
                // 2b: check direct ActionBarLayout fields (e.g. p0, q0, r0)
                for (Field f : la.getDeclaredFields()) {
                    if (Modifier.isStatic(f.getModifiers())) continue;
                    String tn = f.getType().getName();
                    if (!tn.contains("ActionBarLayout") && !tn.contains("NavigationLayout")) continue;
                    try {
                        f.setAccessible(true);
                        Object layout = f.get(launchInstance);
                        Object frag = invokeGetLastFragmentOnLayout(layout);
                        if (frag != null) return frag;
                    } catch (Throwable ignored) {}
                }
            }

            // Tier 3: public static zero-arg methods on LaunchActivity returning BaseFragment (e.g. P()/R())
            for (Method m : la.getDeclaredMethods()) {
                if (!Modifier.isStatic(m.getModifiers())) continue;
                if (m.getParameterTypes().length != 0) continue;
                Class<?> rt = m.getReturnType();
                if (rt == null || rt.isPrimitive() || rt == Object.class) continue;
                String rn = rt.getName();
                if (!rn.startsWith("org.telegram.ui.ActionBar.")) continue;
                try {
                    m.setAccessible(true);
                    Object frag = m.invoke(null);
                    if (frag != null) {
                        try {
                            frag.getClass().getMethod("getParentLayout");
                            qsLaunchGetFragMethod = m;
                            return frag;
                        } catch (Throwable ignored) {}
                    }
                } catch (Throwable ignored) {}
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private static Object invokeGetLastFragmentOnLayout(Object layout) {
        if (layout == null) return null;
        try {
            Method m = layout.getClass().getMethod("getLastFragment");
            Object frag = m.invoke(layout);
            if (frag != null) return frag;
        } catch (Throwable ignored) {}
        return null;
    }

    public static boolean isForwardNoAuthor() {
        try {
            if (sForceQuoteOverrideUntilMs > android.os.SystemClock.uptimeMillis()) {
                return false;
            }
            Context ctx = VortexGramPrefs.getAppContext();
            boolean enabled = ctx != null && VortexGramPrefs.isForwardNoAuthor(ctx);
            if (enabled) VortexGramLogManager.recordForwardNoAuthorActive(ctx);
            return enabled;
        } catch (Throwable ignored) { return false; }
    }

    public static boolean isRearCameraVideoNotes() {
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            boolean enabled = ctx != null && VortexGramPrefs.isRearCameraVideoNotes(ctx);
            if (enabled) VortexGramLogManager.recordRearCameraActive(ctx);
            return enabled;
        } catch (Throwable ignored) { return false; }
    }

    public static boolean isOriginalFilename() {
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            return ctx != null && VortexGramPrefs.isOriginalFilename(ctx);
        } catch (Throwable ignored) { return false; }
    }

    public static String resolveOriginalDocumentFileName(Object document, String rawName) {
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx == null || !VortexGramPrefs.isOriginalFilename(ctx)) return null;
            if (document == null || rawName == null) return null;
            String name = rawName.trim();
            if (name.isEmpty() || name.indexOf('/') >= 0 || name.indexOf('\\') >= 0 || name.contains("..")) {
                return null;
            }
            if (name.indexOf('.') <= 0 || name.endsWith(".")) {
                return null;
            }
            // Skip stickers, animated GIFs, custom emojis, voice notes, and round videos to avoid cache collisions
            Field attrsField = document.getClass().getField("attributes");
            Object attrsObj = attrsField.get(document);
            if (attrsObj instanceof java.util.List) {
                java.util.List<?> attrs = (java.util.List<?>) attrsObj;
                for (int i = 0; i < attrs.size(); i++) {
                    Object attr = attrs.get(i);
                    if (attr == null) continue;
                    String cn = attr.getClass().getName();
                    if (cn.contains("DocumentAttributeSticker")
                        || cn.contains("documentAttributeSticker")
                        || cn.contains("documentAttributeAnimated")
                        || cn.contains("documentAttributeCustomEmoji")) {
                        return null;
                    }
                    if (cn.contains("documentAttributeAudio")) {
                        try {
                            if (attr.getClass().getField("voice").getBoolean(attr)) return null;
                        } catch (Throwable ignored) {}
                    }
                    if (cn.contains("documentAttributeVideo")) {
                        try {
                            if (attr.getClass().getField("round_message").getBoolean(attr)) return null;
                        } catch (Throwable ignored) {}
                    }
                }
            }
            if (name.length() > 120) {
                int dot = name.lastIndexOf('.');
                String ext = dot > 0 ? name.substring(dot) : "";
                int maxBase = Math.max(1, 120 - ext.length());
                name = name.substring(0, Math.min(dot > 0 ? dot : name.length(), maxBase)) + ext;
            }
            VortexGramLogManager.recordOriginalFilenameActive(ctx);
            return name;
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static boolean isVoiceInFullPlayer() {
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            boolean enabled = ctx != null && VortexGramPrefs.isVoiceInFullPlayer(ctx);
            if (enabled) VortexGramLogManager.recordVoiceFullPlayerActive(ctx);
            return enabled;
        } catch (Throwable ignored) { return false; }
    }

    public static boolean isFasterDownloads() {
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            boolean enabled = ctx != null && VortexGramPrefs.isFasterDownloads(ctx);
            if (enabled) VortexGramLogManager.recordFasterDownloadsActive(ctx);
            return enabled;
        } catch (Throwable ignored) { return false; }
    }

    public static boolean shouldDisableDoubleTapReaction() {
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            boolean enabled = ctx != null && VortexGramPrefs.isDisableDoubleTapReaction(ctx);
            if (enabled) VortexGramLogManager.recordDisableDoubleTapActive(ctx);
            return enabled;
        } catch (Throwable ignored) { return false; }
    }

    public static boolean shouldDisableAutoNextVoice() {
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            boolean enabled = ctx != null && VortexGramPrefs.isDisableAutoNextVoice(ctx);
            if (enabled) VortexGramLogManager.recordDisableAutoNextVoiceActive(ctx);
            return enabled;
        } catch (Throwable ignored) { return false; }
    }

    public static int filterAutoNextIndex(int idx) {
        if (idx < 0) return idx;
        if (shouldDisableAutoNextVoice()) {
            try {
                Context ctx = VortexGramPrefs.getAppContext();
                if (ctx != null) {
                    VortexGramLogManager.i(ctx, "[MediaTools] AutoNext: blocked auto-advance (voice/round)");
                }
            } catch (Throwable ignored) {}
            return -1;
        }
        return idx;
    }

    public static boolean shouldBlockScreenshotNotification() {
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            boolean enabled = ctx != null && VortexGramPrefs.isDisableScreenshotNotification(ctx);
            if (enabled) VortexGramLogManager.recordDisableScreenshotNoticeActive(ctx);
            return enabled;
        } catch (Throwable ignored) { return false; }
    }

    private static boolean isTrackingQueryParam(String host, String key) {
        if (key == null || key.isEmpty()) return false;
        String k = key.toLowerCase(java.util.Locale.ROOT);
        if (k.startsWith("utm_")) return true;
        if (k.equals("fbclid") || k.equals("gclid") || k.equals("dclid")
            || k.equals("gbraid") || k.equals("wbraid")
            || k.equals("yclid") || k.equals("ysclid")
            || k.equals("igshid") || k.equals("igsh")
            || k.equals("mc_cid") || k.equals("mc_eid")
            || k.equals("rb_clickid") || k.equals("mkt_tok")
            || k.equals("_hsenc") || k.equals("_hsmi")
            || k.equals("ref_src") || k.equals("ref_url")
            || k.equals("spm") || k.equals("scm")
            || k.equals("tracking_id") || k.equals("tt_medium") || k.equals("tt_content")) {
            return true;
        }
        if (host != null) {
            if ((host.endsWith("youtu.be") || host.endsWith("youtube.com") || host.endsWith("spotify.com"))
                && (k.equals("si") || k.equals("feature"))) {
                return true;
            }
            if ((host.equals("x.com") || host.endsWith(".x.com") || host.equals("twitter.com") || host.endsWith(".twitter.com"))
                && (k.equals("s") || k.equals("t"))) {
                return true;
            }
        }
        return false;
    }

    public static android.net.Uri cleanUrlTrackers(android.net.Uri uri) {
        if (uri == null) return null;
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx == null || !VortexGramPrefs.isCleanUrlTrackers(ctx)) return uri;
            String scheme = uri.getScheme();
            if (scheme == null || (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme))) {
                return uri;
            }
            String host = uri.getHost();
            if (host != null) {
                String h = host.toLowerCase(java.util.Locale.ROOT);
                if (h.equals("t.me") || h.endsWith(".t.me") || h.equals("telegram.me") || h.equals("telegram.dog")) {
                    return uri;
                }
            }
            String rawQuery = uri.getEncodedQuery();
            if (rawQuery == null || rawQuery.isEmpty()) return uri;
            String hostLower = host != null ? host.toLowerCase(java.util.Locale.ROOT) : null;
            String[] pairs = rawQuery.split("&");
            StringBuilder cleaned = new StringBuilder(rawQuery.length());
            int removed = 0;
            for (String pair : pairs) {
                if (pair.isEmpty()) continue;
                int eq = pair.indexOf('=');
                String key = eq >= 0 ? android.net.Uri.decode(pair.substring(0, eq)) : android.net.Uri.decode(pair);
                if (isTrackingQueryParam(hostLower, key)) {
                    removed++;
                } else {
                    if (cleaned.length() > 0) cleaned.append('&');
                    cleaned.append(pair);
                }
            }
            if (removed == 0) return uri;
            android.net.Uri.Builder builder = uri.buildUpon();
            builder.encodedQuery(cleaned.length() > 0 ? cleaned.toString() : null);
            android.net.Uri result = builder.build();
            VortexGramLogManager.recordCleanUrlTrackersActive(ctx, removed);
            return result;
        } catch (Throwable ignored) {
            return uri;
        }
    }

    private static volatile String voipStartCallClassName;
    private static volatile String voipStartCallMethodName;
    private static volatile boolean callConfirmedOnce = false;

    public static void registerVoIPStartCall(String className, String methodName) {
        voipStartCallClassName = className;
        voipStartCallMethodName = methodName;
    }

    public static boolean shouldHidePinnedMessages() {
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            boolean enabled = ctx != null && VortexGramPrefs.isHidePinnedMessages(ctx);
            if (enabled) VortexGramLogManager.recordHidePinnedMessagesActive(ctx);
            return enabled;
        } catch (Throwable ignored) { return false; }
    }

    public static void onChatListScrollStateChanged(View recyclerView, int newState) {
        if (newState != 1 || recyclerView == null) return;
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx == null || !VortexGramPrefs.isHideKeyboardOnScroll(ctx)) return;
            android.os.IBinder token = recyclerView.getWindowToken();
            if (token == null) return;
            android.view.inputmethod.InputMethodManager imm =
                (android.view.inputmethod.InputMethodManager) recyclerView.getContext()
                    .getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null && imm.isAcceptingText()) {
                imm.hideSoftInputFromWindow(token, 0);
                VortexGramLogManager.recordHideKeyboardOnScrollActive(ctx);
            }
        } catch (Throwable ignored) {}
    }

    public static boolean shouldOpenUrlExternally(android.net.Uri uri) {
        if (uri == null) return false;
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx == null || !VortexGramPrefs.isOpenLinksExternal(ctx)) return false;
            String scheme = uri.getScheme();
            if (scheme == null || (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme))) {
                return false;
            }
            String host = uri.getHost();
            if (host != null) {
                String h = host.toLowerCase(java.util.Locale.ROOT);
                if (h.equals("t.me") || h.endsWith(".t.me")
                    || h.equals("telegram.me") || h.endsWith(".telegram.me")
                    || h.equals("telegram.dog") || h.endsWith(".telegram.dog")
                    || h.equals("telegra.ph") || h.endsWith(".telegra.ph")) {
                    return false;
                }
            }
            VortexGramLogManager.recordOpenLinksExternalActive(ctx);
            return true;
        } catch (Throwable ignored) { return false; }
    }

    public static boolean interceptCallForConfirmation(
            final Object userObj,
            final boolean isVideo,
            final boolean canVideo,
            final Activity activity,
            final Object userFullObj,
            final Object accountObj) {
        try {
            if (callConfirmedOnce) {
                callConfirmedOnce = false;
                return false;
            }
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx == null || !VortexGramPrefs.isConfirmBeforeCall(ctx)) return false;
            if (activity == null || activity.isFinishing()) return false;
            final String clsName = voipStartCallClassName;
            final String mName = voipStartCallMethodName;
            if (clsName == null || mName == null) return false;

            final Class<?> voipCls = Class.forName(clsName, false, activity.getClassLoader());
            Method targetMethod = null;
            for (Method m : voipCls.getDeclaredMethods()) {
                if (m.getName().equals(mName) && m.getParameterTypes().length == 6) {
                    targetMethod = m;
                    break;
                }
            }
            if (targetMethod == null) return false;
            targetMethod.setAccessible(true);
            final Method startCallMethod = targetMethod;

            String peerName = "";
            if (userObj != null) {
                try {
                    Object fn = userObj.getClass().getField("first_name").get(userObj);
                    Object ln = userObj.getClass().getField("last_name").get(userObj);
                    StringBuilder sb = new StringBuilder();
                    if (fn instanceof String && !((String) fn).isEmpty()) sb.append((String) fn);
                    if (ln instanceof String && !((String) ln).isEmpty()) {
                        if (sb.length() > 0) sb.append(' ');
                        sb.append((String) ln);
                    }
                    peerName = sb.toString().trim();
                } catch (Throwable ignored) {}
            }
            final String title = VortexGramLocales.t(activity, "confirm_call_title");
            final String baseMsg = VortexGramLocales.t(activity, isVideo ? "confirm_call_video" : "confirm_call_audio");
            final String message = peerName.isEmpty() ? baseMsg : (baseMsg + "\n" + peerName);
            final String btnCall = VortexGramLocales.t(activity, "btn_call");
            final String btnCancel = VortexGramLocales.t(activity, "btn_cancel");

            activity.runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    if (activity.isFinishing()) return;
                    try {
                        boolean dark = isTelegramThemeDark(activity);
                        int themeRes = dark
                            ? android.R.style.Theme_DeviceDefault_Dialog_Alert
                            : android.R.style.Theme_DeviceDefault_Light_Dialog_Alert;
                        new android.app.AlertDialog.Builder(activity, themeRes)
                            .setTitle(title)
                            .setMessage(message)
                            .setPositiveButton(btnCall, new android.content.DialogInterface.OnClickListener() {
                                @Override
                                public void onClick(android.content.DialogInterface dialog, int which) {
                                    callConfirmedOnce = true;
                                    VortexGramLogManager.recordConfirmBeforeCallActive(activity, true);
                                    try {
                                        startCallMethod.invoke(null, userObj, isVideo, canVideo, activity, userFullObj, accountObj);
                                    } catch (Throwable t) {
                                        callConfirmedOnce = false;
                                        VortexGramLogManager.e(activity, "Confirmed call invoke failed", t);
                                    }
                                }
                            })
                            .setNegativeButton(btnCancel, new android.content.DialogInterface.OnClickListener() {
                                @Override
                                public void onClick(android.content.DialogInterface dialog, int which) {
                                    VortexGramLogManager.recordConfirmBeforeCallActive(activity, false);
                                }
                            })
                            .show();
                    } catch (Throwable t) {
                        VortexGramLogManager.e(activity, "Confirm call dialog failed", t);
                    }
                }
            });
            return true;
        } catch (Throwable t) {
            callConfirmedOnce = false;
            return false;
        }
    }

    private static volatile String sharedConfigClassName;
    private static volatile String photoHdFieldName;
    private static volatile String menuAddSubItemMethodName;
    private static volatile String dialogsHideActionModeMethodName;
    private static volatile java.lang.ref.WeakReference<Object> autoDownloadMenuSubItemRef;

    public static void registerPhotoHdField(String clsName, String fieldName) {
        sharedConfigClassName = clsName;
        photoHdFieldName = fieldName;
    }

    public static boolean isPhotoHdDefault() {
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            boolean enabled = ctx != null && VortexGramPrefs.isPhotoHdDefault(ctx);
            if (enabled) VortexGramLogManager.recordPhotoHdDefaultActive(ctx);
            return enabled;
        } catch (Throwable ignored) { return false; }
    }

    public static void applyPhotoHdDefaultNow(Context ctx, boolean enabled) {
        try {
            String clsName = sharedConfigClassName;
            String fName = photoHdFieldName;
            if (clsName == null || fName == null) return;
            ClassLoader cl = ctx != null ? ctx.getClassLoader() : VortexGramHooks.class.getClassLoader();
            Class<?> cls = Class.forName(clsName, false, cl);
            java.lang.reflect.Field f = cls.getDeclaredField(fName);
            f.setAccessible(true);
            f.setBoolean(null, enabled);
            if (enabled && ctx != null) VortexGramLogManager.recordPhotoHdDefaultActive(ctx);
        } catch (Throwable t) {
            if (ctx != null) VortexGramLogManager.e(ctx, "applyPhotoHdDefaultNow failed", t);
        }
    }

    public static boolean shouldAlwaysShowAddToFolder() {
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            boolean enabled = ctx != null && VortexGramPrefs.isAlwaysAddToFolder(ctx);
            if (enabled) VortexGramLogManager.recordAlwaysAddToFolderActive(ctx);
            return enabled;
        } catch (Throwable ignored) { return false; }
    }

    public static void registerDialogsMenuApi(String addSubItemMethod, String hideActionModeMethod) {
        menuAddSubItemMethodName = addSubItemMethod;
        dialogsHideActionModeMethodName = hideActionModeMethod;
    }

    private static android.graphics.drawable.Drawable createAutoDownloadIconDrawable(Context ctx, boolean active) {
        final float d = ctx.getResources().getDisplayMetrics().density;
        final int sizePx = Math.max(1, Math.round(24f * d));
        final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        p.setStyle(android.graphics.Paint.Style.STROKE);
        p.setColor(0xFFFFFFFF);
        p.setStrokeWidth(1.85f * d);
        p.setStrokeCap(android.graphics.Paint.Cap.ROUND);
        p.setStrokeJoin(android.graphics.Paint.Join.ROUND);

        return new android.graphics.drawable.Drawable() {
            @Override
            public void draw(android.graphics.Canvas canvas) {
                android.graphics.Rect b = getBounds();
                float w = b.width() > 0 ? b.width() : sizePx;
                float h = b.height() > 0 ? b.height() : sizePx;
                float s = Math.min(w, h) / 24f;
                float ox = b.left + (w - 24f * s) * 0.5f;
                float oy = b.top + (h - 24f * s) * 0.5f;

                canvas.save();
                canvas.translate(ox, oy);
                p.setStrokeWidth(1.85f * s);

                // Downward arrow shaft + head (matching Telegram 24dp outline icon geometry)
                canvas.drawLine(12f * s, 4f * s, 12f * s, 14.5f * s, p);
                android.graphics.Path arrow = new android.graphics.Path();
                arrow.moveTo(8.2f * s, 11.2f * s);
                arrow.lineTo(12f * s, 15.0f * s);
                arrow.lineTo(15.8f * s, 11.2f * s);
                canvas.drawPath(arrow, p);

                // Rounded bottom tray
                android.graphics.Path tray = new android.graphics.Path();
                tray.moveTo(4.5f * s, 15.5f * s);
                tray.lineTo(4.5f * s, 17.5f * s);
                tray.quadTo(4.5f * s, 19.5f * s, 6.5f * s, 19.5f * s);
                tray.lineTo(17.5f * s, 19.5f * s);
                tray.quadTo(19.5f * s, 19.5f * s, 19.5f * s, 17.5f * s);
                tray.lineTo(19.5f * s, 15.5f * s);
                canvas.drawPath(tray, p);

                // Diagonal slash when already enabled (tap will disable)
                if (active) {
                    canvas.drawLine(4.5f * s, 4.5f * s, 19.5f * s, 19.5f * s, p);
                }

                canvas.restore();
            }

            @Override
            public void setAlpha(int alpha) {
                p.setAlpha(alpha);
                invalidateSelf();
            }

            @Override
            public void setColorFilter(android.graphics.ColorFilter colorFilter) {
                p.setColorFilter(colorFilter);
                invalidateSelf();
            }

            @Override
            @SuppressWarnings("deprecation")
            public int getOpacity() {
                return android.graphics.PixelFormat.TRANSLUCENT;
            }

            @Override
            public int getIntrinsicWidth() {
                return sizePx;
            }

            @Override
            public int getIntrinsicHeight() {
                return sizePx;
            }
        };
    }

    private static void applyAutoDownloadSubItemVisual(Context ctx, Object subItem, String title, boolean active) {
        if (subItem == null || ctx == null) return;
        android.graphics.drawable.Drawable icon = createAutoDownloadIconDrawable(ctx, active);
        try {
            // Find ActionBarMenuSubItem.setTextAndIcon(CharSequence, int, Drawable) dynamically (R8-safe)
            for (Method m : subItem.getClass().getDeclaredMethods()) {
                Class<?>[] pts = m.getParameterTypes();
                if (pts.length == 3
                        && pts[0] == CharSequence.class
                        && pts[1] == int.class
                        && pts[2] == android.graphics.drawable.Drawable.class) {
                    m.setAccessible(true);
                    m.invoke(subItem, title, 0, icon);
                    return;
                }
            }
            Method setText = subItem.getClass().getMethod("setText", CharSequence.class);
            setText.invoke(subItem, title);
            Method setIcon = subItem.getClass().getMethod("setIcon", android.graphics.drawable.Drawable.class);
            setIcon.invoke(subItem, icon);
        } catch (Throwable ignored) {}
    }

    public static void attachAutoDownloadMenuItem(Object menuItemObj) {
        if (menuItemObj == null) return;
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx == null) return;
            String addMethod = menuAddSubItemMethodName;
            if (addMethod == null) return;
            String title = VortexGramLocales.t(ctx, "autodownload_menu_enable");
            Method m = menuItemObj.getClass().getMethod(addMethod, int.class, int.class, String.class);
            Object subItem = m.invoke(menuItemObj, 0x77, 0, title);
            if (subItem != null) {
                applyAutoDownloadSubItemVisual(ctx, subItem, title, false);
                autoDownloadMenuSubItemRef = new java.lang.ref.WeakReference<>(subItem);
            }
        } catch (Throwable t) {
            VortexGramLogManager.e(VortexGramPrefs.getAppContext(), "attachAutoDownloadMenuItem failed", t);
        }
    }

    public static void updateAutoDownloadMenuLabel(ArrayList<?> selectedDialogs) {
        try {
            java.lang.ref.WeakReference<Object> ref = autoDownloadMenuSubItemRef;
            Object subItem = ref != null ? ref.get() : null;
            if (subItem == null) return;
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx == null) return;
            boolean allWhitelisted = selectedDialogs != null && !selectedDialogs.isEmpty();
            if (allWhitelisted) {
                for (Object o : selectedDialogs) {
                    if (!(o instanceof Number) || !VortexGramPrefs.isAutoDownloadWhitelisted(ctx, ((Number) o).longValue())) {
                        allWhitelisted = false;
                        break;
                    }
                }
            }
            String label = VortexGramLocales.t(ctx, allWhitelisted ? "autodownload_menu_disable" : "autodownload_menu_enable");
            applyAutoDownloadSubItemVisual(ctx, subItem, label, allWhitelisted);
        } catch (Throwable ignored) {}
    }

    public static void onToggleAutoDownloadWhitelist(Object dialogsActivity, ArrayList<?> selectedDialogs) {
        try {
            Context ctx = null;
            if (dialogsActivity != null) {
                try {
                    Object act = dialogsActivity.getClass().getMethod("getParentActivity").invoke(dialogsActivity);
                    if (act instanceof Context) ctx = (Context) act;
                } catch (Throwable ignored) {}
            }
            if (ctx == null) ctx = VortexGramPrefs.getAppContext();
            if (ctx == null || selectedDialogs == null || selectedDialogs.isEmpty()) return;

            java.util.Set<String> set = VortexGramPrefs.getAutoDownloadWhitelist(ctx);
            boolean allPresent = true;
            int validCount = 0;
            for (Object o : selectedDialogs) {
                if (o instanceof Number) {
                    validCount++;
                    if (!set.contains(Long.toString(((Number) o).longValue()))) {
                        allPresent = false;
                    }
                }
            }
            if (validCount == 0) return;

            if (allPresent) {
                for (Object o : selectedDialogs) {
                    if (o instanceof Number) {
                        long id = ((Number) o).longValue();
                        set.remove(Long.toString(id));
                    }
                }
            } else {
                for (Object o : selectedDialogs) {
                    if (o instanceof Number) {
                        long id = ((Number) o).longValue();
                        set.add(Long.toString(id));
                        String resolvedTitle = resolveDialogTitle(dialogsActivity, id);
                        if (resolvedTitle != null && !resolvedTitle.isEmpty()) {
                            VortexGramPrefs.setAutoDownloadTitle(ctx, id, resolvedTitle);
                        }
                    }
                }
            }
            VortexGramPrefs.setAutoDownloadWhitelist(ctx, set);
            VortexGramLogManager.i(ctx, "Auto-download whitelist updated (enabled=" + (!allPresent) + ", count=" + validCount + ", total=" + set.size() + ")");

            String msgKey = allPresent ? "autodownload_toast_disabled" : "autodownload_toast_enabled";
            String msg = VortexGramLocales.t(ctx, msgKey).replace("%d", Integer.toString(validCount));
            android.widget.Toast.makeText(ctx, msg, android.widget.Toast.LENGTH_SHORT).show();

            // Close selection ActionMode cleanly via DialogsActivity.hideActionMode(boolean)
            String hideMethod = dialogsHideActionModeMethodName;
            if (dialogsActivity != null && hideMethod != null && !hideMethod.isEmpty()) {
                try {
                    Method hm = dialogsActivity.getClass().getMethod(hideMethod, boolean.class);
                    hm.invoke(dialogsActivity, true);
                } catch (Throwable ignored) {}
            }
        } catch (Throwable t) {
            VortexGramLogManager.e(VortexGramPrefs.getAppContext(), "onToggleAutoDownloadWhitelist failed", t);
        }
    }

    public static boolean shouldForceAutoDownloadMedia(Object tlMessage) {
        if (tlMessage == null) return false;
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx == null || VortexGramPrefs.getAutoDownloadWhitelistCount(ctx) == 0) return false;

            Object peer = tlMessage.getClass().getField("peer_id").get(tlMessage);
            if (peer == null) return false;
            long dialogId = 0L;
            long channelId = peer.getClass().getField("channel_id").getLong(peer);
            if (channelId != 0L) {
                dialogId = -channelId;
            } else {
                long chatId = peer.getClass().getField("chat_id").getLong(peer);
                if (chatId != 0L) {
                    dialogId = -chatId;
                } else {
                    dialogId = peer.getClass().getField("user_id").getLong(peer);
                }
            }
            if (dialogId == 0L || !VortexGramPrefs.isAutoDownloadWhitelisted(ctx, dialogId)) {
                return false;
            }

            Object media = tlMessage.getClass().getField("media").get(tlMessage);
            if (media == null) return false;
            String mediaCls = media.getClass().getName();
            if (mediaCls.contains("TL_messageMediaPhoto")) {
                VortexGramLogManager.recordAutoDownloadWhitelistActive(ctx, dialogId);
                return true;
            }
            try {
                Object photoObj = media.getClass().getField("photo").get(media);
                if (photoObj != null) {
                    VortexGramLogManager.recordAutoDownloadWhitelistActive(ctx, dialogId);
                    return true;
                }
            } catch (Throwable ignored) {}
            if (mediaCls.contains("TL_messageMediaDocument")) {
                Object doc = media.getClass().getField("document").get(media);
                if (doc != null) {
                    Object mimeObj = doc.getClass().getField("mime_type").get(doc);
                    if (mimeObj instanceof String) {
                        String mime = ((String) mimeObj).toLowerCase(java.util.Locale.ROOT);
                        if (mime.startsWith("video/") || mime.startsWith("image/")) {
                            VortexGramLogManager.recordAutoDownloadWhitelistActive(ctx, dialogId);
                            return true;
                        }
                    }
                    Object attrsObj = doc.getClass().getField("attributes").get(doc);
                    if (attrsObj instanceof java.util.List) {
                        for (Object attr : (java.util.List<?>) attrsObj) {
                            if (attr != null && attr.getClass().getName().contains("documentAttributeVideo")) {
                                VortexGramLogManager.recordAutoDownloadWhitelistActive(ctx, dialogId);
                                return true;
                            }
                        }
                    }
                }
            }
            return false;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static void onProfileResume(Object profileActivity) {}

    private static String resolveDialogTitle(Object dialogsActivity, long dialogId) {
        if (dialogsActivity == null) return null;
        try {
            Object mc = dialogsActivity.getClass().getMethod("getMessagesController").invoke(dialogsActivity);
            if (mc == null) return null;
            if (dialogId < 0) {
                long chatId = -dialogId;
                for (Method m : mc.getClass().getMethods()) {
                    Class<?>[] pts = m.getParameterTypes();
                    if (pts.length == 1 && pts[0] == Long.class && isTlChatClass(m.getReturnType())) {
                        Object chat = m.invoke(mc, Long.valueOf(chatId));
                        if (chat != null) {
                            Object title = chat.getClass().getField("title").get(chat);
                            if (title instanceof String && !((String) title).trim().isEmpty()) {
                                return ((String) title).trim();
                            }
                        }
                        break;
                    }
                }
            } else if (dialogId > 0) {
                for (Method m : mc.getClass().getMethods()) {
                    Class<?>[] pts = m.getParameterTypes();
                    if (pts.length == 1 && pts[0] == Long.class && isTlUserClass(m.getReturnType())) {
                        Object user = m.invoke(mc, Long.valueOf(dialogId));
                        if (user != null) {
                            Object fn = user.getClass().getField("first_name").get(user);
                            Object ln = user.getClass().getField("last_name").get(user);
                            String s = ((fn instanceof String ? ((String) fn).trim() : "") + " " + (ln instanceof String ? ((String) ln).trim() : "")).trim();
                            if (!s.isEmpty()) return s;
                        }
                        break;
                    }
                }
            }
        } catch (Throwable ignored) {}
        return null;
    }

    public static int resolveNextFolderTabPos(android.util.SparseIntArray positionToId, int nextPos) {
        if (positionToId == null) return nextPos;
        int result = nextPos;
        boolean cyclic = false;
        int count = 0;
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            count = positionToId.size();
            cyclic = (ctx != null && VortexGramPrefs.isCyclicFoldersEnabled(ctx));
            if (cyclic && count > 1) {
                if (nextPos < 0) {
                    VortexGramLogManager.recordCyclicFoldersActive(ctx);
                    result = count - 1;
                } else if (nextPos >= count) {
                    VortexGramLogManager.recordCyclicFoldersActive(ctx);
                    result = 0;
                }
            }
            if (ctx != null && count > 1) {
                startFolderSwipeFrameMonitor(ctx, result, count, cyclic);
            }
        } catch (Throwable ignored) {}
        return result;
    }

    public static boolean isCyclicFoldersEnabled() {
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            return ctx != null && VortexGramPrefs.isCyclicFoldersEnabled(ctx);
        } catch (Throwable ignored) {}
        return false;
    }

    public static int filterWindowFlags(int flags) {
        if ((flags & 0x2000) == 0) return flags;
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx != null && VortexGramPrefs.isAllowScreenshotsEnabled(ctx)) {
                VortexGramLogManager.recordAllowScreenshotsActive(ctx);
                return flags & ~0x2000;
            }
        } catch (Throwable ignored) {}
        return flags;
    }

    // Quick Save to Saved Messages ("cloud" button above Share button on posts)
    private static volatile String qsSendHelperClassName;
    private static volatile String qsSendHelperGetInstanceName;
    private static volatile String qsSendHelperForwardName;
    private static volatile String qsUserConfigGetIdName;
    private static volatile String qsCellAccountFieldName;
    private static volatile String qsGroupMessagesFieldName;
    private static volatile String qsShareXFieldName;
    private static volatile String qsShareYFieldName;
    private static volatile String qsCellPaintMethodName;
    private static volatile String qsBulletinFactoryClassName;
    private static volatile String qsBulletinOfMethodName;
    private static volatile String qsBulletinShowSavedMethodName;
    private static volatile String qsLaunchGetFragMethodName;
    private static volatile String qsDrawShareFieldName;

    private static final WeakHashMap<View, RectF> quickSaveRects = new WeakHashMap<>();
    private static final WeakHashMap<View, Boolean> quickSavePressed = new WeakHashMap<>();
    private static Paint qsFallbackBgPaint;
    private static Paint qsIconPaint;
    private static Paint qsPressedOverlayPaint;
    private static Method qsGetMessageObjMethod;
    private static Method qsGetGroupMethod;
    private static Method qsGetPaintMethod;
    private static Field qsAccountField;
    private static Field qsShareXField;
    private static Field qsShareYField;
    private static Field qsGroupListField;
    private static Field qsMsgOwnerField;
    private static Field qsPeerIdField;
    private static Field qsPeerUserIdField;
    private static Method qsSendHelperGetInstMethod;
    private static Method qsSendHelperGetUserCfgMethod;
    private static Method qsUserCfgGetIdMethod;
    private static Method qsSendHelperFwdMethod;
    private static Method qsBulletinOfMethod;
    private static Method qsBulletinShowSavedMethod;
    private static Method qsLaunchGetFragMethod;
    private static volatile boolean qsReflectionReady = false;

    private static String nonEmpty(String s) {
        return (s != null && !s.isEmpty()) ? s : null;
    }

    public static void registerQuickSaveBridge(String packed) {
        if (packed == null) return;
        String[] parts = packed.split("\\|", -1);
        if (parts.length < 6) return;
        qsSendHelperClassName = nonEmpty(parts[0]);
        qsSendHelperGetInstanceName = nonEmpty(parts[1]);
        qsSendHelperForwardName = nonEmpty(parts[2]);
        qsUserConfigGetIdName = nonEmpty(parts[3]);
        qsCellAccountFieldName = nonEmpty(parts[4]);
        qsGroupMessagesFieldName = nonEmpty(parts[5]);
        if (parts.length >= 9) {
            qsShareXFieldName = nonEmpty(parts[6]);
            qsShareYFieldName = nonEmpty(parts[7]);
            qsCellPaintMethodName = nonEmpty(parts[8]);
        }
        if (parts.length >= 13) {
            qsBulletinFactoryClassName = nonEmpty(parts[9]);
            qsBulletinOfMethodName = nonEmpty(parts[10]);
            qsBulletinShowSavedMethodName = nonEmpty(parts[11]);
            qsLaunchGetFragMethodName = nonEmpty(parts[12]);
        }
        if (parts.length >= 14) {
            qsDrawShareFieldName = nonEmpty(parts[13]);
        }
    }

    private static void ensureQuickSaveReflection(View cell) {
        if (qsReflectionReady) return;
        try {
            ClassLoader cl = cell.getClass().getClassLoader();
            if (cl == null) cl = VortexGramHooks.class.getClassLoader();
            Class<?> cellCls = cell.getClass();
            if (qsGetMessageObjMethod == null) {
                try {
                    qsGetMessageObjMethod = cellCls.getMethod("getMessageObject");
                } catch (Throwable ignored) {}
            }
            if (qsGetGroupMethod == null) {
                try {
                    qsGetGroupMethod = cellCls.getMethod("getCurrentMessagesGroup");
                } catch (Throwable ignored) {}
            }
            if (qsGetPaintMethod == null && qsCellPaintMethodName != null) {
                try {
                    qsGetPaintMethod = cellCls.getDeclaredMethod(qsCellPaintMethodName, String.class);
                    qsGetPaintMethod.setAccessible(true);
                } catch (Throwable ignored) {}
            }
            if (qsAccountField == null && qsCellAccountFieldName != null) {
                try {
                    qsAccountField = cellCls.getDeclaredField(qsCellAccountFieldName);
                    qsAccountField.setAccessible(true);
                } catch (Throwable ignored) {}
            }
            if (qsShareXField == null && qsShareXFieldName != null) {
                try {
                    qsShareXField = cellCls.getDeclaredField(qsShareXFieldName);
                    qsShareXField.setAccessible(true);
                } catch (Throwable ignored) {}
            }
            if (qsShareYField == null && qsShareYFieldName != null) {
                try {
                    qsShareYField = cellCls.getDeclaredField(qsShareYFieldName);
                    qsShareYField.setAccessible(true);
                } catch (Throwable ignored) {}
            }
            if (qsSendHelperGetInstMethod == null && qsSendHelperClassName != null && qsSendHelperGetInstanceName != null) {
                Class<?> shCls = cl.loadClass(qsSendHelperClassName);
                qsSendHelperGetInstMethod = shCls.getDeclaredMethod(qsSendHelperGetInstanceName, int.class);
                qsSendHelperGetInstMethod.setAccessible(true);
                qsSendHelperGetUserCfgMethod = shCls.getMethod("getUserConfig");
                for (Method m : shCls.getDeclaredMethods()) {
                    if (m.getName().equals(qsSendHelperForwardName)) {
                        Class<?>[] pts = m.getParameterTypes();
                        if (pts.length == 12 && pts[0] == ArrayList.class && pts[1] == long.class) {
                            m.setAccessible(true);
                            qsSendHelperFwdMethod = m;
                            break;
                        }
                    }
                }
            }
            if (qsBulletinOfMethod == null && qsBulletinFactoryClassName != null
                    && qsBulletinOfMethodName != null && qsBulletinShowSavedMethodName != null) {
                try {
                    Class<?> bfCls = cl.loadClass(qsBulletinFactoryClassName);
                    Class<?> baseFragCls = cl.loadClass("org.telegram.ui.ActionBar.e");
                    qsBulletinOfMethod = bfCls.getDeclaredMethod(qsBulletinOfMethodName, baseFragCls);
                    qsBulletinOfMethod.setAccessible(true);
                    qsBulletinShowSavedMethod = bfCls.getDeclaredMethod(qsBulletinShowSavedMethodName, int.class, long.class);
                    qsBulletinShowSavedMethod.setAccessible(true);
                } catch (Throwable ignored) {}
            }
            if (qsLaunchGetFragMethod == null && qsLaunchGetFragMethodName != null) {
                try {
                    Class<?> laCls = cl.loadClass("org.telegram.ui.LaunchActivity");
                    qsLaunchGetFragMethod = laCls.getDeclaredMethod(qsLaunchGetFragMethodName);
                    qsLaunchGetFragMethod.setAccessible(true);
                } catch (Throwable ignored) {}
            }
            qsReflectionReady = (qsGetMessageObjMethod != null && qsSendHelperGetInstMethod != null && qsSendHelperFwdMethod != null);
        } catch (Throwable ignored) {}
    }

    private static int resolveSafeAccount(View cell) {
        try {
            if (qsAccountField != null && cell != null) {
                int acc = qsAccountField.getInt(cell);
                if (acc >= 0 && acc < 4) return acc;
            }
        } catch (Throwable ignored) {}
        try {
            if (qsLaunchGetFragMethod != null) {
                Object frag = qsLaunchGetFragMethod.invoke(null);
                if (frag != null) {
                    try {
                        Object res = frag.getClass().getMethod("getCurrentAccount").invoke(frag);
                        if (res instanceof Integer) {
                            int acc = (Integer) res;
                            if (acc >= 0 && acc < 4) return acc;
                        }
                    } catch (Throwable ignored) {}
                }
            }
        } catch (Throwable ignored) {}
        return 0;
    }

    private static long getClientUserIdForCell(View cell) {
        try {
            ensureQuickSaveReflection(cell);
            if (qsSendHelperGetInstMethod == null || qsSendHelperGetUserCfgMethod == null) return 0L;
            int acc = resolveSafeAccount(cell);
            Object helper = qsSendHelperGetInstMethod.invoke(null, acc);
            if (helper == null) return 0L;
            Object userCfg = qsSendHelperGetUserCfgMethod.invoke(helper);
            if (userCfg == null) return 0L;
            if (qsUserCfgGetIdMethod == null && qsUserConfigGetIdName != null) {
                qsUserCfgGetIdMethod = userCfg.getClass().getDeclaredMethod(qsUserConfigGetIdName);
                qsUserCfgGetIdMethod.setAccessible(true);
            }
            if (qsUserCfgGetIdMethod != null) {
                Object res = qsUserCfgGetIdMethod.invoke(userCfg);
                if (res instanceof Long) return (Long) res;
            }
        } catch (Throwable ignored) {}
        return 0L;
    }

    private static boolean isSavedMessagesCell(View cell) {
        try {
            ensureQuickSaveReflection(cell);
            if (qsGetMessageObjMethod == null) return false;
            Object msgObj = qsGetMessageObjMethod.invoke(cell);
            if (msgObj == null) return true;
            if (qsMsgOwnerField == null) {
                for (Field f : msgObj.getClass().getDeclaredFields()) {
                    if (f.getType().getName().endsWith("TLRPC$Message")) {
                        f.setAccessible(true);
                        qsMsgOwnerField = f;
                        break;
                    }
                }
            }
            if (qsMsgOwnerField == null) return false;
            Object owner = qsMsgOwnerField.get(msgObj);
            if (owner == null) return false;
            if (qsPeerIdField == null) {
                qsPeerIdField = owner.getClass().getField("peer_id");
            }
            Object peer = qsPeerIdField.get(owner);
            if (peer == null) return false;
            if (qsPeerUserIdField == null) {
                qsPeerUserIdField = peer.getClass().getField("user_id");
            }
            long peerUid = qsPeerUserIdField.getLong(peer);
            if (peerUid == 0L) return false;
            long myUid = getClientUserIdForCell(cell);
            return myUid != 0L && peerUid == myUid;
        } catch (Throwable ignored) {}
        return false;
    }

    private static boolean isGroupedMessageCell(View cell) {
        if (cell == null) return false;
        try {
            ensureQuickSaveReflection(cell);
            if (qsGetGroupMethod != null) {
                return qsGetGroupMethod.invoke(cell) != null;
            }
        } catch (Throwable ignored) {}
        return false;
    }

    private static boolean isOutgoingCell(View cell) {
        if (cell == null) return false;
        try {
            ensureQuickSaveReflection(cell);
            if (qsGetMessageObjMethod == null) return false;
            Object msgObj = qsGetMessageObjMethod.invoke(cell);
            Object owner = extractMessageOwner(msgObj);
            if (owner != null) {
                return owner.getClass().getField("out").getBoolean(owner);
            }
        } catch (Throwable ignored) {}
        return false;
    }

    // Unified Smart Action Button: Liquid Glass (Neutral / Monet) + Vector Icons (1: Cutout, 3: Outline)
    // + Full-screen 120 FPS ThanosEffect-inspired Stardust Cloud Overlay
    private static final long SMART_HOLD_MS = 260L;
    private static final long SMART_TRIGGER_PULSE_MS = 420L;

    private static final class SmartTouchState {
        float downX;
        float downY;
        long downTime;
        boolean pressing;
        boolean holding;
        boolean triggered;
        long triggerTime;
        Runnable holdRunnable;
    }

    private static final WeakHashMap<View, SmartTouchState> qsSmartStates = new WeakHashMap<>();
    private static boolean qsDispatchingCancel = false;

    private static Paint qsGlassFillPaint;
    private static Paint qsGlassSheenPaint;
    private static Paint qsGlassRimPaint;
    private static Paint qsCloudFillPaint;
    private static Paint qsCloudStrokePaint;
    private static Paint qsCutoutPaint;
    private static Paint qsHoldArcPaint;
    private static final Path qsCloudPath = new Path();
    private static final Path qsArrowPath = new Path();
    private static final RectF qsTmpRect = new RectF();

    private static int applyAlpha(int color, int alpha) {
        int a = Math.max(0, Math.min(255, alpha));
        return (color & 0x00FFFFFF) | (a << 24);
    }

    private static void buildCloudContourPath(Path p, float cx, float cy, float u) {
        p.reset();
        p.moveTo(cx - 5.6f * u, cy + 4.8f * u);
        p.lineTo(cx + 5.8f * u, cy + 4.8f * u);
        p.cubicTo(
            cx + 8.9f * u, cy + 4.8f * u,
            cx + 9.4f * u, cy + 0.8f * u,
            cx + 6.5f * u, cy - 0.3f * u
        );
        p.cubicTo(
            cx + 6.5f * u, cy - 4.7f * u,
            cx + 1.8f * u, cy - 6.4f * u,
            cx - 0.9f * u, cy - 4.1f * u
        );
        p.cubicTo(
            cx - 2.8f * u, cy - 5.0f * u,
            cx - 5.7f * u, cy - 3.4f * u,
            cx - 5.6f * u, cy - 0.7f * u
        );
        p.cubicTo(
            cx - 8.8f * u, cy - 0.4f * u,
            cx - 9.2f * u, cy + 4.8f * u,
            cx - 5.6f * u, cy + 4.8f * u
        );
        p.close();
    }

    private static void buildShareArrowPath(Path p, float cx, float cy, float u) {
        p.reset();
        p.moveTo(cx + 4.6f * u, cy - 0.3f * u);
        p.lineTo(cx + 0.7f * u, cy - 3.7f * u);
        p.lineTo(cx + 0.7f * u, cy - 1.6f * u);
        p.cubicTo(
            cx - 2.4f * u, cy - 1.6f * u,
            cx - 4.2f * u, cy + 0.3f * u,
            cx - 4.6f * u, cy + 3.4f * u
        );
        p.cubicTo(
            cx - 3.3f * u, cy + 1.5f * u,
            cx - 1.5f * u, cy + 0.8f * u,
            cx + 0.7f * u, cy + 0.8f * u
        );
        p.lineTo(cx + 0.7f * u, cy + 2.9f * u);
        p.close();
    }

    private static Activity unwrapActivity(Context ctx) {
        int guard = 0;
        while (ctx instanceof ContextWrapper && guard++ < 12) {
            if (ctx instanceof Activity) return (Activity) ctx;
            ctx = ((ContextWrapper) ctx).getBaseContext();
        }
        return (ctx instanceof Activity) ? (Activity) ctx : null;
    }

    /**
     * Prevents outgoing wide albums/media from pushing the Smart Button off the left edge
     * or straddling the left border of the media bubble.
     * When raw shareX (= bubbleLeft - 40dp) is < 4dp, tucks the Liquid Glass button cleanly
     * inside the bottom-left corner of the media bubble at bubbleLeft + 8dp (= shareX + 48dp).
     */
    public static void clampSmartShareX(View cell) {
        if (cell == null) return;
        try {
            Context ctx = cell.getContext();
            if (ctx == null || !VortexGramPrefs.isQuickSaveButtonEnabled(ctx)) return;
            ensureQuickSaveReflection(cell);
            if (qsShareXField == null) return;
            float shareX = qsShareXField.getFloat(cell);
            float density = ctx.getResources().getDisplayMetrics().density;
            if (shareX < 4f * density) {
                float tuckedX = Math.max(14f * density, shareX + 48f * density);
                qsShareXField.setFloat(cell, tuckedX);
            }
        } catch (Throwable ignored) {}
    }

    /**
     * Full-screen 120 FPS autonomous 3D Hybrid Vortex-Comet Overlay v15 (Final, zero-GC):
     * - Plump curved teardrop wedge stretching along the trajectory from the button (no thin string / no flash)
     * - Smooth detachment & seamless transition into wide 3D gas ribbons, 3,400 sand grains & 6 outline clouds
     * - Finalized constants: size=1.50, width=1.50, dur=1.50, cloud=1.20, elastic=1.50, startThickness=0.60
     */
    private static final class VortexQuickSaveOverlay extends View {
        private static final int SAND_COUNT = 3400;
        private static final int MOTE_COUNT = 170;
        private static final int CLOUD_COUNT = 6;
        private static final int NECK_DROPS_COUNT = 220;
        private static final int BUCKETS = 5;
        private static final int RIBBON_SAMPLES = 28;
        private static final int TEARDROP_SAMPLES = 18;
        private static final int CONE_SEGMENTS = 14;

        private static final float SIZE_SCALE = 1.50f;
        private static final float WIDTH_SCALE = 1.50f;
        private static final float DURATION_SCALE = 1.50f;
        private static final float CLOUD_SCALE_MUL = 1.20f;
        private static final float ELASTIC_SCALE = 1.50f;
        private static final float START_THICKNESS_SCALE = 0.60f;

        private final float startX;
        private final float startY;
        private final float density;
        private final boolean isDark;
        private final long startTime;

        private boolean initialized = false;
        private boolean removing = false;
        private float ctrlX;
        private float ctrlY;
        private float anchorX;
        private float anchorY;
        private float swirlDir = 1f;
        private float curlBaseAngle = 0f;
        private float curlMaxRadiusPx;
        private float windX;
        private float windY;
        private float headDurationSec;
        private float totalDurationSec;
        private float elasticSnapS;

        // Reusable geometry buffers (zero-GC in onDraw)
        private final float[] headPos = new float[4]; // [x, y, tx, ty]
        private final float[] rX = new float[RIBBON_SAMPLES + 1];
        private final float[] rY = new float[RIBBON_SAMPLES + 1];
        private final float[] rNx = new float[RIBBON_SAMPLES + 1];
        private final float[] rNy = new float[RIBBON_SAMPLES + 1];
        private final float[] rLeftX = new float[RIBBON_SAMPLES + 1];
        private final float[] rLeftY = new float[RIBBON_SAMPLES + 1];
        private final float[] rRightX = new float[RIBBON_SAMPLES + 1];
        private final float[] rRightY = new float[RIBBON_SAMPLES + 1];

        // Pre-baked 3D micro-sand arrays (zero-GC)
        private final float[] spawnT = new float[SAND_COUNT];
        private final float[] life = new float[SAND_COUNT];
        private final float[] originX = new float[SAND_COUNT];
        private final float[] originY = new float[SAND_COUNT];
        private final float[] velX = new float[SAND_COUNT];
        private final float[] velY = new float[SAND_COUNT];
        private final float[] helixPhase = new float[SAND_COUNT];
        private final float[] helixRadius = new float[SAND_COUNT];
        private final float[] helixSpeed = new float[SAND_COUNT];
        private final float[] windScale = new float[SAND_COUNT];
        private final byte[] baseBucket = new byte[SAND_COUNT];

        // Pre-baked soft bokeh dust motes (cached 16x16 Bitmap)
        private final float[] moteSpawnT = new float[MOTE_COUNT];
        private final float[] moteLife = new float[MOTE_COUNT];
        private final float[] moteOx = new float[MOTE_COUNT];
        private final float[] moteOy = new float[MOTE_COUNT];
        private final float[] moteVx = new float[MOTE_COUNT];
        private final float[] moteVy = new float[MOTE_COUNT];
        private final float[] motePhase = new float[MOTE_COUNT];
        private final float[] moteOrbit = new float[MOTE_COUNT];
        private final float[] moteSize = new float[MOTE_COUNT];

        // Pre-baked airy Saved-Messages outline clouds emerging in the dissolve phase
        private final float[] cloudSpawnT = new float[CLOUD_COUNT];
        private final float[] cloudLife = new float[CLOUD_COUNT];
        private final float[] cloudOx = new float[CLOUD_COUNT];
        private final float[] cloudOy = new float[CLOUD_COUNT];
        private final float[] cloudVx = new float[CLOUD_COUNT];
        private final float[] cloudVy = new float[CLOUD_COUNT];
        private final float[] cloudScale = new float[CLOUD_COUNT];
        private final float[] cloudRot = new float[CLOUD_COUNT];

        // Batched drawPoints buffers split by 3D depth (back vs front)
        private final float[][] backPts = new float[BUCKETS][SAND_COUNT * 2];
        private final int[] backCounts = new int[BUCKETS];
        private final Paint[] backPaints = new Paint[BUCKETS];

        private final float[][] frontPts = new float[BUCKETS][SAND_COUNT * 2];
        private final int[] frontCounts = new int[BUCKETS];
        private final Paint[] frontPaints = new Paint[BUCKETS];

        // Plump teardrop start, soft volumetric ribbon, blended wake cone & diffused head paints
        private final Path teardropPath = new Path();
        private final Path ribbonPolyPath = new Path();
        private final Path conePath = new Path();
        private final Path miniCloudPath = new Path();
        private final RectF moteDstRect = new RectF();

        private final Paint teardropOuterPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint teardropInnerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint ribbonFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint coneOuterPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint coneInnerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint headOuterHaloPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint headInnerMistPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint motePaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Paint miniCloudStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint miniCloudFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        private Bitmap softMoteBitmap;
        private float headHaloRadiusPx;
        private float headInnerRadiusPx;
        private int depthLayerColor;
        private int vividAccentColor;
        private int brightCoreColor;

        VortexQuickSaveOverlay(Context ctx, float btnX, float btnY, int accent, boolean dark) {
            super(ctx);
            this.startX = btnX;
            this.startY = btnY;
            this.density = ctx.getResources().getDisplayMetrics().density;
            this.isDark = dark;
            this.startTime = SystemClock.uptimeMillis();

            setClickable(false);
            setFocusable(false);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            if (Build.VERSION.SDK_INT >= 21) {
                setElevation(1000f);
            }

            initPaints(tuneAccent(accent, dark), dark);
        }

        private static int tuneAccent(int color, boolean dark) {
            float[] hsv = new float[3];
            Color.colorToHSV(color, hsv);
            hsv[1] = Math.min(1f, Math.max(hsv[1] * 1.24f, dark ? 0.62f : 0.68f));
            hsv[2] = dark ? Math.max(hsv[2], 0.92f) : Math.max(hsv[2], 0.84f);
            return Color.HSVToColor(hsv);
        }

        private static int shiftHueLuminous(int color, float degDelta, float satMin, float valMin) {
            float[] hsv = new float[3];
            Color.colorToHSV(color, hsv);
            hsv[0] = (hsv[0] + degDelta + 360f) % 360f;
            hsv[1] = Math.min(1f, Math.max(hsv[1], satMin));
            hsv[2] = Math.min(1f, Math.max(hsv[2], valMin));
            return Color.HSVToColor(hsv);
        }

        private static int blendColor(int c1, int c2, float ratio) {
            float inv = 1f - ratio;
            int r = Math.round(Color.red(c1) * inv + Color.red(c2) * ratio);
            int g = Math.round(Color.green(c1) * inv + Color.green(c2) * ratio);
            int b = Math.round(Color.blue(c1) * inv + Color.blue(c2) * ratio);
            return Color.rgb(
                Math.max(0, Math.min(255, r)),
                Math.max(0, Math.min(255, g)),
                Math.max(0, Math.min(255, b))
            );
        }

        private void initSoftMoteBitmap(int coreColor, int edgeColor) {
            int sz = 16;
            Bitmap bmp = Bitmap.createBitmap(sz, sz, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(bmp);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setShader(new android.graphics.RadialGradient(
                sz * 0.5f, sz * 0.5f, sz * 0.5f,
                new int[] {
                    applyAlpha(coreColor, 225),
                    applyAlpha(edgeColor, 130),
                    applyAlpha(edgeColor, 0)
                },
                new float[] { 0f, 0.48f, 1f },
                Shader.TileMode.CLAMP
            ));
            c.drawCircle(sz * 0.5f, sz * 0.5f, sz * 0.5f, p);
            this.softMoteBitmap = bmp;
        }

        private void initPaints(int accentColor, boolean dark) {
            int brightCore = blendColor(accentColor, Color.WHITE, dark ? 0.84f : 0.76f);
            int vividAccent = dark
                ? blendColor(accentColor, Color.WHITE, 0.20f)
                : accentColor;
            int depthLayer = dark
                ? shiftHueLuminous(accentColor, 22f, 0.68f, 0.76f)
                : shiftHueLuminous(accentColor, -16f, 0.72f, 0.66f);

            this.vividAccentColor = vividAccent;
            this.brightCoreColor = brightCore;
            this.depthLayerColor = depthLayer;

            this.headHaloRadiusPx = 44f * density * SIZE_SCALE;
            this.headInnerRadiusPx = 18f * density * SIZE_SCALE;

            initSoftMoteBitmap(dark ? Color.WHITE : brightCore, vividAccent);

            teardropOuterPaint.setStyle(Paint.Style.FILL);
            teardropInnerPaint.setStyle(Paint.Style.FILL);
            ribbonFillPaint.setStyle(Paint.Style.FILL);

            coneOuterPaint.setStyle(Paint.Style.STROKE);
            coneOuterPaint.setStrokeCap(Paint.Cap.ROUND);
            coneOuterPaint.setStrokeJoin(Paint.Join.ROUND);

            coneInnerPaint.setStyle(Paint.Style.STROKE);
            coneInnerPaint.setStrokeCap(Paint.Cap.ROUND);
            coneInnerPaint.setStrokeJoin(Paint.Join.ROUND);

            miniCloudStrokePaint.setStyle(Paint.Style.STROKE);
            miniCloudStrokePaint.setStrokeCap(Paint.Cap.ROUND);
            miniCloudStrokePaint.setStrokeJoin(Paint.Join.ROUND);
            miniCloudStrokePaint.setStrokeWidth(1.45f * density);
            miniCloudFillPaint.setStyle(Paint.Style.FILL);

            PorterDuffXfermode addMode = dark ? new PorterDuffXfermode(PorterDuff.Mode.ADD) : null;
            if (addMode != null) {
                headOuterHaloPaint.setXfermode(addMode);
                headInnerMistPaint.setXfermode(addMode);
                coneInnerPaint.setXfermode(addMode);
                motePaint.setXfermode(addMode);
            }

            headOuterHaloPaint.setStyle(Paint.Style.FILL);
            headOuterHaloPaint.setShader(new android.graphics.RadialGradient(
                0f, 0f, headHaloRadiusPx,
                new int[] {
                    applyAlpha(vividAccent, dark ? 112 : 96),
                    applyAlpha(accentColor, dark ? 48 : 42),
                    applyAlpha(accentColor, 0)
                },
                new float[] { 0f, 0.45f, 1f },
                Shader.TileMode.CLAMP
            ));

            headInnerMistPaint.setStyle(Paint.Style.FILL);
            headInnerMistPaint.setShader(new android.graphics.RadialGradient(
                0f, 0f, headInnerRadiusPx,
                new int[] {
                    applyAlpha(Color.WHITE, dark ? 168 : 220),
                    applyAlpha(brightCore, dark ? 122 : 150),
                    applyAlpha(vividAccent, 0)
                },
                new float[] { 0f, 0.42f, 1f },
                Shader.TileMode.CLAMP
            ));

            int[] frontColors;
            int[] backColors;
            if (dark) {
                frontColors = new int[] {
                    applyAlpha(Color.WHITE, 248),
                    applyAlpha(brightCore, 236),
                    applyAlpha(vividAccent, 218),
                    applyAlpha(depthLayer, 168),
                    applyAlpha(brightCore, 68)
                };
                backColors = new int[] {
                    applyAlpha(brightCore, 212),
                    applyAlpha(vividAccent, 198),
                    applyAlpha(depthLayer, 186),
                    applyAlpha(depthLayer, 136),
                    applyAlpha(vividAccent, 56)
                };
            } else {
                frontColors = new int[] {
                    applyAlpha(vividAccent, 242),
                    applyAlpha(depthLayer, 224),
                    applyAlpha(vividAccent, 195),
                    applyAlpha(depthLayer, 135),
                    applyAlpha(vividAccent, 52)
                };
                backColors = new int[] {
                    applyAlpha(depthLayer, 192),
                    applyAlpha(vividAccent, 174),
                    applyAlpha(depthLayer, 146),
                    applyAlpha(vividAccent, 102),
                    applyAlpha(vividAccent, 40)
                };
            }

            float grainMul = 0.85f + 0.15f * SIZE_SCALE;
            float[] frontSizesDp = dark
                ? new float[] { 2.10f, 1.84f, 1.58f, 1.32f, 1.04f }
                : new float[] { 1.96f, 1.70f, 1.46f, 1.20f, 0.96f };
            float[] backSizesDp  = dark
                ? new float[] { 1.72f, 1.52f, 1.32f, 1.10f, 0.90f }
                : new float[] { 1.50f, 1.32f, 1.14f, 0.96f, 0.84f };

            for (int b = 0; b < BUCKETS; b++) {
                Paint fp = new Paint(Paint.ANTI_ALIAS_FLAG);
                fp.setStyle(Paint.Style.STROKE);
                fp.setStrokeCap(b == 0 ? Paint.Cap.ROUND : Paint.Cap.SQUARE);
                fp.setStrokeWidth(frontSizesDp[b] * density * grainMul);
                fp.setColor(frontColors[b]);
                frontPaints[b] = fp;

                Paint bp = new Paint(Paint.ANTI_ALIAS_FLAG);
                bp.setStyle(Paint.Style.STROKE);
                bp.setStrokeCap(Paint.Cap.SQUARE);
                bp.setStrokeWidth(backSizesDp[b] * density * grainMul);
                bp.setColor(backColors[b]);
                backPaints[b] = bp;
            }
        }

        private static long nextRand(long s) {
            return s * 6364136223846793005L + 1442695040888963407L;
        }

        private static float rand01(long s) {
            return ((s >>> 33) & 0x7FFFFFFFL) / (float) 0x7FFFFFFFL;
        }

        private float elasticCrawlGlide(float s) {
            float s2 = s * s;
            float s3 = s2 * s;
            float smoother = s3 * (s * (s * 6f - 15f) + 10f);
            float smooth = s2 * (3f - 2f * s);
            float elasticWeight = Math.min(1f, Math.max(0f, (ELASTIC_SCALE - 0.50f) / 1.40f));
            return smoother * (0.45f + 0.45f * elasticWeight) + smooth * (0.55f - 0.45f * elasticWeight);
        }

        private void evaluateHead(float s, float[] out) {
            if (s < 0f) s = 0f;
            if (s > 1f) s = 1f;

            float u = elasticCrawlGlide(s);
            float invU = 1f - u;

            float bx = invU * invU * startX + 2f * invU * u * ctrlX + u * u * anchorX;
            float by = invU * invU * startY + 2f * invU * u * ctrlY + u * u * anchorY;

            float curlStart = 0.22f;
            float curlProg = Math.max(0f, (s - curlStart) / (1f - curlStart));
            float curlSmooth = curlProg * curlProg * (3f - 2f * curlProg);
            float curlRadius = curlMaxRadiusPx * (float) Math.sin(Math.PI * Math.pow(curlProg, 0.72));
            float curlAngle = curlBaseAngle + swirlDir * curlSmooth * 4.62f;

            float hx = bx + (float) Math.cos(curlAngle) * curlRadius;
            float hy = by + (float) Math.sin(curlAngle) * curlRadius;

            float eps = 0.01f;
            float s2 = Math.min(1f, s + eps);
            float u2 = elasticCrawlGlide(s2);
            float invU2 = 1f - u2;
            float bx2 = invU2 * invU2 * startX + 2f * invU2 * u2 * ctrlX + u2 * u2 * anchorX;
            float by2 = invU2 * invU2 * startY + 2f * invU2 * u2 * ctrlY + u2 * u2 * anchorY;
            float cp2 = Math.max(0f, (s2 - curlStart) / (1f - curlStart));
            float cs2 = cp2 * cp2 * (3f - 2f * cp2);
            float cr2 = curlMaxRadiusPx * (float) Math.sin(Math.PI * Math.pow(cp2, 0.72));
            float ca2 = curlBaseAngle + swirlDir * cs2 * 4.62f;
            float hx2 = bx2 + (float) Math.cos(ca2) * cr2;
            float hy2 = by2 + (float) Math.sin(ca2) * cr2;

            float tx = hx2 - hx;
            float ty = hy2 - hy;
            float len = (float) Math.hypot(tx, ty);
            if (len < 0.001f) {
                tx = ctrlX - startX;
                ty = ctrlY - startY;
                float cl = (float) Math.hypot(tx, ty);
                if (cl > 0.001f) { tx /= cl; ty /= cl; } else { tx = 0f; ty = -1f; }
            } else {
                tx /= len;
                ty /= len;
            }

            out[0] = hx;
            out[1] = hy;
            out[2] = tx;
            out[3] = ty;
        }

        private void ensureInitialized(int w, int h) {
            if (initialized || w <= 0 || h <= 0) return;
            initialized = true;

            boolean fromLeft = startX < (w * 0.50f);
            this.anchorX = fromLeft ? (w * 0.52f) : (w * 0.48f);

            float targetY = startY * 0.35f + (h * 0.45f) * 0.65f;
            if (Math.abs(startY - h * 0.45f) < 60f * density) {
                targetY -= 48f * density;
            }
            this.anchorY = Math.max(h * 0.24f, Math.min(h * 0.66f, targetY));

            float dx = anchorX - startX;
            float dy = anchorY - startY;
            float dist = (float) Math.hypot(dx, dy);
            if (dist < 120f * density) {
                this.anchorX = fromLeft ? (w * 0.64f) : (w * 0.36f);
                this.anchorY = Math.max(h * 0.24f, startY - 105f * density);
                dx = anchorX - startX;
                dy = anchorY - startY;
                dist = (float) Math.hypot(dx, dy);
            }

            this.swirlDir = fromLeft ? -1f : 1f;
            this.windX = (fromLeft ? 32f : -32f) * density * (0.8f + 0.2f * SIZE_SCALE);
            this.windY = -52f * density * (0.8f + 0.2f * SIZE_SCALE);

            float nx = -dy / dist;
            float ny = dx / dist;
            float midX = (startX + anchorX) * 0.5f;
            float midY = (startY + anchorY) * 0.5f;
            float bendMag = Math.min(dist * 0.40f, 120f * density);

            float cand1Y = midY + ny * bendMag;
            float cand2Y = midY - ny * bendMag;
            float bendSign = (cand1Y <= cand2Y) ? 1f : -1f;

            this.ctrlX = midX + nx * bendMag * bendSign;
            this.ctrlY = midY + ny * bendMag * bendSign;

            this.curlMaxRadiusPx = Math.min(126f * density, Math.max(90f * density, dist * 0.48f))
                * (0.82f + 0.18f * SIZE_SCALE);
            this.curlBaseAngle = (float) Math.atan2(anchorY - ctrlY, anchorX - ctrlX) - swirlDir * 1.5707963f;

            this.elasticSnapS = Math.min(0.46f, 0.20f * ELASTIC_SCALE);
            float crawlExtra = 0.08f * ELASTIC_SCALE;
            this.headDurationSec = (1.05f + crawlExtra) * DURATION_SCALE;
            this.totalDurationSec = (1.82f + crawlExtra) * DURATION_SCALE;

            long seed = startTime ^ 0x5DEECE66DL;
            float[] tmp = new float[4];
            float swScale = SIZE_SCALE * WIDTH_SCALE;

            // 1. Pre-bake 3,400 airy micro-sand grains
            for (int i = 0; i < SAND_COUNT; i++) {
                seed = nextRand(seed);
                float r1 = rand01(seed);
                seed = nextRand(seed);
                float r2 = rand01(seed);
                seed = nextRand(seed);
                float r3 = rand01(seed);
                seed = nextRand(seed);
                float r4 = rand01(seed);
                seed = nextRand(seed);
                float r5 = rand01(seed);

                if (i < NECK_DROPS_COUNT) {
                    // Plump teardrop edge droplets peeling off as the drop stretches away from the button
                    float s = 0.02f + r1 * elasticSnapS;
                    spawnT[i] = s * headDurationSec;
                    life[i] = (0.44f + r2 * 0.36f) * DURATION_SCALE;
                    evaluateHead(s, tmp);
                    float pnx = -tmp[3];
                    float pny = tmp[2];
                    float side = (r4 - 0.5f) * 2f;
                    float dropHalfW = (9f + 6f * (s / Math.max(0.15f, elasticSnapS))) * density * START_THICKNESS_SCALE;
                    originX[i] = tmp[0] + pnx * side * dropHalfW;
                    originY[i] = tmp[1] + pny * side * dropHalfW;
                    velX[i] = tmp[2] * (10f + r5 * 20f) * density + pnx * side * (8f + r3 * 14f) * density;
                    velY[i] = tmp[3] * (10f + r5 * 20f) * density + pny * side * (8f + r3 * 14f) * density;
                    helixPhase[i] = r3 * 6.2831853f;
                    helixRadius[i] = (4f + r4 * 8f) * density * swScale;
                    helixSpeed[i] = 2.2f + r5 * 1.5f;
                    windScale[i] = 0.38f + r4 * 0.55f;
                    baseBucket[i] = (byte) (r5 < 0.35f ? 0 : (r5 < 0.72f ? 1 : 2));
                } else {
                    float s = 0.06f + r1 * 0.92f;
                    spawnT[i] = s * headDurationSec;
                    life[i] = (0.62f + r2 * 0.54f) * DURATION_SCALE;

                    evaluateHead(s, tmp);
                    float hx = tmp[0];
                    float hy = tmp[1];
                    float tx = tmp[2];
                    float ty = tmp[3];
                    float pnx = -ty;
                    float pny = tx;

                    int strand = i % 3;
                    float strandBaseAngle = strand * 2.0943951f + s * 11.0f;
                    float jitterAngle = (r3 - 0.5f) * 0.42f;
                    float phase = strandBaseAngle + jitterAngle;

                    float emergeFactor = Math.min(1f, s / Math.max(0.14f, elasticSnapS));
                    float radialBand = (r4 < 0.74f)
                        ? (0.42f + 0.58f * (r4 / 0.74f))
                        : (0.10f + 0.48f * ((r4 - 0.74f) / 0.26f));
                    float spawnR = (17f * (1f - s * 0.12f)) * density * swScale * radialBand * (0.35f + 0.65f * emergeFactor);

                    originX[i] = hx + pnx * (float) Math.cos(phase) * spawnR + tx * ((r5 - 0.5f) * 6f * density);
                    originY[i] = hy + pny * (float) Math.cos(phase) * spawnR + ty * ((r5 - 0.5f) * 6f * density);

                    float whipBoost = 1f + (s > 0.50f ? ((s - 0.50f) / 0.50f) * 0.90f : 0f);
                    float outSpeed = (float) Math.cos(phase) * (11f + r5 * 22f) * density * swScale * whipBoost;
                    float alongSpeed = (s > 0.58f ? (9f + r4 * 16f) : -(3f + r4 * 8f)) * density;
                    velX[i] = pnx * outSpeed + tx * alongSpeed;
                    velY[i] = pny * outSpeed + ty * alongSpeed;

                    helixPhase[i] = phase;
                    helixRadius[i] = (11f + radialBand * 18f) * density * swScale * (0.86f + 0.32f * s);
                    helixSpeed[i] = 2.8f + (strand * 0.30f) + r5 * 0.72f;
                    windScale[i] = 0.55f + r4 * 1.12f;

                    if (radialBand < 0.45f) {
                        baseBucket[i] = 0;
                    } else if (radialBand < 0.68f) {
                        baseBucket[i] = 1;
                    } else if (radialBand < 0.86f) {
                        baseBucket[i] = 2;
                    } else {
                        baseBucket[i] = 3;
                    }
                }
            }

            // 2. Pre-bake 170 soft luminous bokeh motes
            for (int i = 0; i < MOTE_COUNT; i++) {
                seed = nextRand(seed);
                float r1 = rand01(seed);
                seed = nextRand(seed);
                float r2 = rand01(seed);
                seed = nextRand(seed);
                float r3 = rand01(seed);
                seed = nextRand(seed);
                float r4 = rand01(seed);

                float s = 0.08f + r1 * 0.88f;
                moteSpawnT[i] = s * headDurationSec;
                moteLife[i] = (0.58f + r2 * 0.50f) * DURATION_SCALE;

                evaluateHead(s, tmp);
                float pnx = -tmp[3];
                float pny = tmp[2];
                float ang = (i % 3) * 2.0943951f + s * 11.0f + (r3 - 0.5f) * 0.60f;
                float rOff = (9f + r4 * 16f) * density * swScale;

                moteOx[i] = tmp[0] + pnx * (float) Math.cos(ang) * rOff;
                moteOy[i] = tmp[1] + pny * (float) Math.cos(ang) * rOff;
                moteVx[i] = pnx * (float) Math.cos(ang) * (11f + r3 * 18f) * density + tmp[2] * (5f * density);
                moteVy[i] = pny * (float) Math.cos(ang) * (11f + r3 * 18f) * density + tmp[3] * (5f * density);
                motePhase[i] = ang;
                moteOrbit[i] = (9f + r4 * 16f) * density * swScale;
                moteSize[i] = (3.4f + r2 * 4.6f) * density * (0.85f + 0.15f * SIZE_SCALE);
            }

            // 3. Pre-bake 6 airy Saved-Messages outline clouds emerging in the dissolve phase
            for (int i = 0; i < CLOUD_COUNT; i++) {
                seed = nextRand(seed);
                float r1 = rand01(seed);
                seed = nextRand(seed);
                float r2 = rand01(seed);
                seed = nextRand(seed);
                float r3 = rand01(seed);

                float s = 0.58f + (i / (float) CLOUD_COUNT) * 0.38f;
                cloudSpawnT[i] = s * headDurationSec + 0.16f * DURATION_SCALE;
                cloudLife[i] = (0.68f + r1 * 0.32f) * DURATION_SCALE;

                evaluateHead(s, tmp);
                float pnx = -tmp[3];
                float pny = tmp[2];
                float spread = ((i % 2 == 0 ? 1f : -1f) * (14f + r2 * 22f)) * density * SIZE_SCALE;

                cloudOx[i] = tmp[0] + pnx * spread;
                cloudOy[i] = tmp[1] + pny * spread;
                cloudVx[i] = windX * (0.60f + r3 * 0.45f) + pnx * (spread * 0.38f);
                cloudVy[i] = windY * (0.72f + r1 * 0.45f) - (16f * density);
                cloudScale[i] = (0.82f + r2 * 0.42f) * density * CLOUD_SCALE_MUL;
                cloudRot[i] = (r3 - 0.5f) * 16f;
            }
        }

        /**
         * Builds a plump, curved teardrop wedge along the trajectory from sTail to sHead.
         * Tail stays anchored at the button while the drop stretches out wide & full,
         * then detaches smoothly and dissolves into the 3D comet wake.
         */
        private void drawPlumpTeardropStart(Canvas canvas, float sNow) {
            if (sNow <= 0.004f || sNow >= elasticSnapS) return;
            float p = sNow / elasticSnapS; // 0 = start at button, 1 = fully detached into comet
            float fade = (p < 0.65f) ? 1f : (1f - (p - 0.65f) / 0.35f);
            if (fade <= 0.02f) return;

            // Tail stays anchored at s=0 for first 45% of launch, then smoothly detaches
            float tailDetach = Math.max(0f, (p - 0.45f) / 0.55f);
            float sTail = sNow * (tailDetach * tailDetach * 0.72f);
            float sSpan = sNow - sTail;
            if (sSpan < 0.003f) return;

            float baseHalfW = 9.5f * density * START_THICKNESS_SCALE * (1f - 0.55f * tailDetach);
            float domeHalfW = (11.5f + 6.5f * p) * density * START_THICKNESS_SCALE;

            for (int k = 0; k <= TEARDROP_SAMPLES; k++) {
                float u = k / (float) TEARDROP_SAMPLES; // 0 = tail near button, 1 = rounded front dome
                float sSample = sTail + u * sSpan;
                evaluateHead(sSample, headPos);
                rX[k] = headPos[0];
                rY[k] = headPos[1];
                rNx[k] = -headPos[3];
                rNy[k] = headPos[2];

                // Plump teardrop profile: wide soft base -> full body -> rounded dome tip
                float halfW;
                if (u < 0.80f) {
                    float tBody = u / 0.80f;
                    // Gentle organic waist (never pinched thin) swelling into dome
                    float swell = tBody * tBody * (3f - 2f * tBody);
                    halfW = baseHalfW * (1f - 0.14f * (float) Math.sin(Math.PI * tBody))
                        + (domeHalfW - baseHalfW) * swell;
                } else {
                    float tTip = (u - 0.80f) / 0.20f;
                    halfW = domeHalfW * (float) Math.sqrt(Math.max(0f, 1f - tTip * tTip));
                }

                rLeftX[k] = rX[k] + rNx[k] * halfW;
                rLeftY[k] = rY[k] + rNy[k] * halfW;
                rRightX[k] = rX[k] - rNx[k] * halfW;
                rRightY[k] = rY[k] - rNy[k] * halfW;
            }

            // Outer soft teardrop body
            teardropPath.reset();
            teardropPath.moveTo(rLeftX[0], rLeftY[0]);
            for (int k = 1; k <= TEARDROP_SAMPLES; k++) {
                teardropPath.lineTo(rLeftX[k], rLeftY[k]);
            }
            for (int k = TEARDROP_SAMPLES - 1; k >= 0; k--) {
                teardropPath.lineTo(rRightX[k], rRightY[k]);
            }
            teardropPath.close();

            int outerAlpha = Math.round((isDark ? 132f : 118f) * fade);
            if (outerAlpha > 4) {
                teardropOuterPaint.setColor(applyAlpha(vividAccentColor, outerAlpha));
                canvas.drawPath(teardropPath, teardropOuterPaint);
            }

            // Inner luminous volume (slightly inset for soft 3D depth without harsh white flash)
            teardropPath.reset();
            for (int k = 0; k <= TEARDROP_SAMPLES; k++) {
                float u = k / (float) TEARDROP_SAMPLES;
                float cx = (rLeftX[k] + rRightX[k]) * 0.5f;
                float cy = (rLeftY[k] + rRightY[k]) * 0.5f;
                float lx = cx + (rLeftX[k] - cx) * 0.58f;
                float ly = cy + (rLeftY[k] - cy) * 0.58f;
                if (k == 0) teardropPath.moveTo(lx, ly);
                else teardropPath.lineTo(lx, ly);
            }
            for (int k = TEARDROP_SAMPLES - 1; k >= 0; k--) {
                float cx = (rLeftX[k] + rRightX[k]) * 0.5f;
                float cy = (rLeftY[k] + rRightY[k]) * 0.5f;
                float rx = cx + (rRightX[k] - cx) * 0.58f;
                float ry = cy + (rRightY[k] - cy) * 0.58f;
                teardropPath.lineTo(rx, ry);
            }
            teardropPath.close();

            int innerAlpha = Math.round((isDark ? 105f : 95f) * fade * (0.45f + 0.55f * p));
            if (innerAlpha > 4) {
                teardropInnerPaint.setColor(applyAlpha(brightCoreColor, innerAlpha));
                canvas.drawPath(teardropPath, teardropInnerPaint);
            }
        }

        private void drawSoftGasRibbons(Canvas canvas, float sNow, float wakeFade, float tSec) {
            float ribbonSpan = 0.54f;
            float sHead = Math.min(1f, sNow);
            int valid = 0;
            for (int k = 0; k <= RIBBON_SAMPLES; k++) {
                float frac = k / (float) RIBBON_SAMPLES;
                float sSample = sHead - frac * ribbonSpan;
                if (sSample <= 0.005f) break;
                evaluateHead(sSample, headPos);
                rX[valid] = headPos[0];
                rY[valid] = headPos[1];
                rNx[valid] = -headPos[3];
                rNy[valid] = headPos[2];
                valid++;
            }
            if (valid < 3) return;

            float swScale = SIZE_SCALE * WIDTH_SCALE;
            for (int strand = 0; strand < 3; strand++) {
                float strandPhase = strand * 2.0943951f;
                float maxHalfW = (strand == 0 ? 20f : (strand == 1 ? 16f : 11f)) * density * swScale;
                float orbitAmp = (strand == 0 ? 12f : (strand == 1 ? 9.5f : 6.5f)) * density * swScale;

                for (int k = 0; k < valid; k++) {
                    float frac = k / (float) RIBBON_SAMPLES;
                    float env = (float) Math.sin(Math.PI * Math.pow(frac, 0.72));
                    float twist = strandPhase + frac * 7.0f - tSec * 3.2f * swirlDir;
                    float cosT = (float) Math.cos(twist);
                    float sinT = (float) Math.sin(twist);

                    float centerShift = sinT * orbitAmp * (0.25f + 0.75f * frac);
                    float halfW = maxHalfW * env * (0.22f + 0.78f * Math.abs(cosT));

                    float cx = rX[k] + rNx[k] * centerShift;
                    float cy = rY[k] + rNy[k] * centerShift;

                    rLeftX[k] = cx + rNx[k] * halfW;
                    rLeftY[k] = cy + rNy[k] * halfW;
                    rRightX[k] = cx - rNx[k] * halfW;
                    rRightY[k] = cy - rNy[k] * halfW;
                }

                ribbonPolyPath.reset();
                ribbonPolyPath.moveTo(rLeftX[0], rLeftY[0]);
                for (int k = 1; k < valid; k++) {
                    ribbonPolyPath.lineTo(rLeftX[k], rLeftY[k]);
                }
                for (int k = valid - 1; k >= 0; k--) {
                    ribbonPolyPath.lineTo(rRightX[k], rRightY[k]);
                }
                ribbonPolyPath.close();

                int fillColor;
                int fillAlpha;
                if (strand == 0) {
                    fillColor = depthLayerColor;
                    fillAlpha = Math.round((isDark ? 56f : 38f) * wakeFade);
                } else if (strand == 1) {
                    fillColor = vividAccentColor;
                    fillAlpha = Math.round((isDark ? 52f : 36f) * wakeFade);
                } else {
                    fillColor = brightCoreColor;
                    fillAlpha = Math.round((isDark ? 42f : 30f) * wakeFade);
                }

                if (fillAlpha > 3) {
                    ribbonFillPaint.setColor(applyAlpha(fillColor, fillAlpha));
                    canvas.drawPath(ribbonPolyPath, ribbonFillPaint);
                }
            }
        }

        private void drawBlendedPlasmaWake(Canvas canvas, float sNow, float headScale, float headFade) {
            float coneSpan = 0.26f;
            int valid = 0;
            for (int k = 0; k <= CONE_SEGMENTS; k++) {
                float frac = k / (float) CONE_SEGMENTS;
                float sSample = sNow - frac * coneSpan;
                if (sSample <= 0f) break;
                evaluateHead(sSample, headPos);
                rX[valid] = headPos[0];
                rY[valid] = headPos[1];
                valid++;
            }
            if (valid < 2) return;

            float swScale = SIZE_SCALE * WIDTH_SCALE;
            for (int i = valid - 1; i >= 1; i--) {
                float frac = i / (float) CONE_SEGMENTS;
                float w = 1f - frac;
                float w2 = w * w;
                float w3 = w2 * w;

                conePath.reset();
                conePath.moveTo(rX[i], rY[i]);
                conePath.lineTo(rX[i - 1], rY[i - 1]);

                int outerAlpha = Math.round((isDark ? 105f : 86f) * w2 * headFade);
                if (outerAlpha > 3) {
                    coneOuterPaint.setColor(applyAlpha(vividAccentColor, outerAlpha));
                    coneOuterPaint.setStrokeWidth((3.0f + 22f * w2) * density * swScale * headScale);
                    canvas.drawPath(conePath, coneOuterPaint);
                }

                int innerAlpha = Math.round((isDark ? 155f : 140f) * w3 * headFade);
                if (innerAlpha > 4) {
                    coneInnerPaint.setColor(applyAlpha(brightCoreColor, innerAlpha));
                    coneInnerPaint.setStrokeWidth((1.4f + 9.0f * w3) * density * swScale * headScale);
                    canvas.drawPath(conePath, coneInnerPaint);
                }
            }
        }

        @Override
        protected void onDraw(Canvas canvas) {
            if (removing) return;
            int w = getWidth();
            int h = getHeight();
            ensureInitialized(w, h);

            float t = (SystemClock.uptimeMillis() - startTime) / 1000f;
            if (t >= totalDurationSec) {
                removing = true;
                post(new Runnable() {
                    @Override
                    public void run() {
                        removeSelf();
                    }
                });
                return;
            }

            float sNow = t / headDurationSec;

            // 1. Plump curved teardrop stretching out of the button
            if (sNow < elasticSnapS) {
                drawPlumpTeardropStart(canvas, sNow);
            }

            // 2. Compute 3D positions for 3,400 micro-sand grains with Thanos wind-dissolve
            for (int b = 0; b < BUCKETS; b++) {
                backCounts[b] = 0;
                frontCounts[b] = 0;
            }

            for (int i = 0; i < SAND_COUNT; i++) {
                float age = t - spawnT[i];
                if (age <= 0f) continue;

                float lf = life[i];
                if (age >= lf) continue;

                float p = age / lf;
                float dragT = age * (1f - 0.36f * p);

                float windCurve = p * p * p * windScale[i];
                float ang = helixPhase[i] + swirlDir * p * helixSpeed[i];
                float zDepth = (float) Math.sin(ang);
                float orbitR = helixRadius[i] * (0.20f + 0.80f * p);

                float px = originX[i] + velX[i] * dragT + (float) Math.cos(ang) * orbitR + windX * windCurve;
                float py = originY[i] + velY[i] * dragT + zDepth * orbitR * 0.50f + windY * windCurve;

                int b = baseBucket[i];
                if (p > 0.80f) {
                    b = 4;
                } else if (p > 0.56f) {
                    b = Math.max(b, 3);
                } else if (p > 0.34f) {
                    b = Math.max(b, 2);
                }

                if (zDepth < 0f) {
                    int idx = backCounts[b] * 2;
                    if (idx + 2 <= backPts[b].length) {
                        backPts[b][idx] = px;
                        backPts[b][idx + 1] = py;
                        backCounts[b]++;
                    }
                } else {
                    int idx = frontCounts[b] * 2;
                    if (idx + 2 <= frontPts[b].length) {
                        frontPts[b][idx] = px;
                        frontPts[b][idx + 1] = py;
                        frontCounts[b]++;
                    }
                }
            }

            // 3. Layer 1: BACK 3D sand grains
            for (int b = BUCKETS - 1; b >= 0; b--) {
                int count = backCounts[b];
                if (count > 0) {
                    canvas.drawPoints(backPts[b], 0, count * 2, backPaints[b]);
                }
            }

            // 4. Layer 2: Soft translucent 3D gas ribbons (fade in smoothly as teardrop detaches)
            float ribbonIntro = Math.min(1f, Math.max(0f, (sNow - elasticSnapS * 0.25f) / Math.max(0.12f, elasticSnapS * 0.75f)));
            float ribbonFade = (t > headDurationSec * 0.84f)
                ? Math.max(0f, 1f - (t - headDurationSec * 0.84f) / (totalDurationSec * 0.55f - headDurationSec * 0.38f))
                : 1f;
            float ribbonAlpha = ribbonIntro * ribbonFade;
            if (ribbonAlpha > 0.02f) {
                drawSoftGasRibbons(canvas, sNow, ribbonAlpha, t);
            }

            // 5. Layer 3: Seamlessly blended wake cone + diffused head (delayed until teardrop pulls out)
            if (t < headDurationSec) {
                float headFade = (sNow > 0.72f) ? (1f - (sNow - 0.72f) / 0.28f) : 1f;
                float glowStart = elasticSnapS * 0.35f;
                float glowSpan = Math.max(0.14f, elasticSnapS * 0.75f);
                float rawIntro = Math.min(1f, Math.max(0f, (sNow - glowStart) / glowSpan));
                float headIntro = rawIntro * rawIntro;
                float headScale = (0.35f + 0.65f * headIntro) * (0.45f + 0.55f * headFade);
                float headAlphaFactor = headIntro * headFade;

                if (headAlphaFactor > 0.02f) {
                    drawBlendedPlasmaWake(canvas, sNow, headScale, headAlphaFactor);

                    evaluateHead(sNow, headPos);
                    int glowAlpha = Math.round(230f * headAlphaFactor);
                    if (glowAlpha > 4) {
                        canvas.save();
                        canvas.translate(headPos[0], headPos[1]);
                        canvas.scale(headScale, headScale);

                        headOuterHaloPaint.setAlpha(glowAlpha);
                        canvas.drawCircle(0f, 0f, headHaloRadiusPx, headOuterHaloPaint);

                        headInnerMistPaint.setAlpha(Math.round((isDark ? 180f : 220f) * headAlphaFactor));
                        canvas.drawCircle(0f, 0f, headInnerRadiusPx, headInnerMistPaint);

                        canvas.restore();
                    }
                }
            }

            // 6. Layer 4: FRONT 3D sand grains wrapping over the wake
            for (int b = BUCKETS - 1; b >= 0; b--) {
                int count = frontCounts[b];
                if (count > 0) {
                    canvas.drawPoints(frontPts[b], 0, count * 2, frontPaints[b]);
                }
            }

            // 7. Layer 5: Soft luminous bokeh motes drifting on the breeze
            if (softMoteBitmap != null && !softMoteBitmap.isRecycled()) {
                for (int i = 0; i < MOTE_COUNT; i++) {
                    float age = t - moteSpawnT[i];
                    if (age <= 0f) continue;
                    float lf = moteLife[i];
                    if (age >= lf) continue;

                    float p = age / lf;
                    float dragT = age * (1f - 0.34f * p);
                    float windCurve = p * p * p * 0.88f;
                    float ang = motePhase[i] + swirlDir * p * 2.8f;
                    float orbitR = moteOrbit[i] * (0.25f + 0.75f * p);

                    float mx = moteOx[i] + moteVx[i] * dragT + (float) Math.cos(ang) * orbitR + windX * windCurve;
                    float my = moteOy[i] + moteVy[i] * dragT + (float) Math.sin(ang) * orbitR * 0.55f + windY * windCurve;

                    float alphaCurve = (p < 0.16f) ? (p / 0.16f) : (1f - (p - 0.16f) / 0.84f);
                    int mAlpha = Math.round((isDark ? 195f : 145f) * alphaCurve * alphaCurve);
                    if (mAlpha > 6) {
                        float r = moteSize[i] * (0.55f + 0.45f * alphaCurve);
                        moteDstRect.set(mx - r, my - r, mx + r, my + r);
                        motePaint.setAlpha(mAlpha);
                        canvas.drawBitmap(softMoteBitmap, null, moteDstRect, motePaint);
                    }
                }
            }

            // 8. Layer 6: 6 airy Saved-Messages outline clouds emerging from the mist
            if (CLOUD_SCALE_MUL > 0.05f) {
                for (int i = 0; i < CLOUD_COUNT; i++) {
                    float age = t - cloudSpawnT[i];
                    if (age <= 0f) continue;
                    float lf = cloudLife[i];
                    if (age >= lf) continue;

                    float p = age / lf;
                    float easeOut = 1f - (1f - p) * (1f - p);
                    float cx = cloudOx[i] + cloudVx[i] * easeOut;
                    float cy = cloudOy[i] + cloudVy[i] * easeOut;

                    float fade = (p < 0.22f) ? (p / 0.22f) : (1f - (p - 0.22f) / 0.78f);
                    int strokeAlpha = Math.round((isDark ? 220f : 205f) * fade);
                    if (strokeAlpha > 6) {
                        float u = cloudScale[i] * (0.76f + 0.34f * easeOut);
                        buildCloudContourPath(miniCloudPath, 0f, 0f, u);
                        canvas.save();
                        canvas.translate(cx, cy);
                        canvas.rotate(cloudRot[i] * (0.35f + 0.65f * p));
                        miniCloudFillPaint.setColor(applyAlpha(
                            isDark ? brightCoreColor : Color.WHITE,
                            Math.round(strokeAlpha * (isDark ? 0.28f : 0.65f))
                        ));
                        canvas.drawPath(miniCloudPath, miniCloudFillPaint);
                        miniCloudStrokePaint.setColor(applyAlpha(isDark ? Color.WHITE : vividAccentColor, strokeAlpha));
                        canvas.drawPath(miniCloudPath, miniCloudStrokePaint);
                        canvas.restore();
                    }
                }
            }

            postInvalidateOnAnimation();
        }

        private void recycleBitmap() {
            if (softMoteBitmap != null) {
                try {
                    if (!softMoteBitmap.isRecycled()) softMoteBitmap.recycle();
                } catch (Throwable ignored) {}
                softMoteBitmap = null;
            }
        }

        @Override
        protected void onDetachedFromWindow() {
            super.onDetachedFromWindow();
            recycleBitmap();
        }

        private void removeSelf() {
            recycleBitmap();
            try {
                if (getParent() instanceof ViewGroup) {
                    ((ViewGroup) getParent()).removeView(this);
                }
            } catch (Throwable ignored) {}
        }
    }

    private static int resolveTelegramCometAccent(Context ctx, boolean dark) {
        int fallback = VortexGramOneUi.getAccentColor(ctx);
        int col = getTelegramThemeColor(ctx, "chats_actionBackground", 0);
        if (col == 0) col = getTelegramThemeColor(ctx, "actionBarTabLine", 0);
        if (col == 0) col = getTelegramThemeColor(ctx, "windowBackgroundWhiteBlueText4", fallback);
        return (col != 0) ? col : fallback;
    }

    private static void launchThanosCloudOverlay(View cell, float shareX, float shareY, float density) {
        try {
            Context ctx = cell.getContext();
            Activity act = unwrapActivity(ctx);
            if (act == null || act.getWindow() == null) {
                VortexGramLogManager.w(ctx, "[SmartSaveAnim] skip: activity/window null");
                return;
            }
            View decor = act.getWindow().getDecorView();
            if (!(decor instanceof ViewGroup)) {
                VortexGramLogManager.w(ctx, "[SmartSaveAnim] skip: decorView not ViewGroup");
                return;
            }
            ViewGroup decorGroup = (ViewGroup) decor;

            int[] loc = new int[2];
            cell.getLocationInWindow(loc);
            float btnScreenX = loc[0] + shareX + 16f * density;
            float btnScreenY = loc[1] + shareY + 16f * density;
            boolean dark = isTelegramThemeDark(ctx);
            int accent = resolveTelegramCometAccent(ctx, dark);
            VortexQuickSaveOverlay overlay = new VortexQuickSaveOverlay(
                ctx, btnScreenX, btnScreenY, accent, dark
            );
            decorGroup.addView(overlay, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            ));
            overlay.postInvalidateOnAnimation();
            VortexGramLogManager.d(ctx, "[SmartSaveAnim] launched (comet_vortex_v15_final, sand=3400, motes=170, clouds=6"
                + ", theme=" + (dark ? "dark" : "light")
                + ", accent=#" + String.format(Locale.US, "%06X", (accent & 0x00FFFFFF))
                + ", start=(" + Math.round(btnScreenX) + "," + Math.round(btnScreenY) + "))");
        } catch (Throwable t) {
            try {
                VortexGramLogManager.w(cell.getContext(), "[SmartSaveAnim] error: " + t.getClass().getSimpleName() + ": " + t.getMessage());
            } catch (Throwable ignored) {}
        }
    }

    /**
     * Renders the unified Smart Action Button (Liquid Glass surface + Vector Icon 1 or 3).
     * Returns true when rendered (suppressing Telegram's native Drawable.draw arrow),
     * or false to let Telegram draw its native Share icon untouched.
     */
    public static boolean drawSmartActionButton(View cell, Canvas canvas) {
        if (cell == null || canvas == null) return false;
        try {
            Context ctx = cell.getContext();
            if (ctx == null || !VortexGramPrefs.isQuickSaveButtonEnabled(ctx)) return false;
            ensureQuickSaveReflection(cell);
            if (qsShareXField == null || qsShareYField == null || isSavedMessagesCell(cell)) return false;

            float shareX = qsShareXField.getFloat(cell);
            float shareY = qsShareYField.getFloat(cell);
            float density = ctx.getResources().getDisplayMetrics().density;
            float size = 32f * density;
            float r = size * 0.5f;
            float cx = shareX + r;
            float cy = shareY + r;

            int accent = VortexGramOneUi.getAccentColor(ctx);
            int iconMode = VortexGramPrefs.getSmartBtnIcon(ctx);
            int surfaceMode = VortexGramPrefs.getSmartBtnSurface(ctx);
            boolean monetGlass = (surfaceMode == VortexGramPrefs.SMART_SURFACE_MONET_GLASS);

            long now = SystemClock.uptimeMillis();
            SmartTouchState st = qsSmartStates.get(cell);

            // Compute smooth micro-scale & hold/pulse state
            float scale = 1.0f;
            float holdProg = 0f;
            float pulseAlpha = 0f;
            boolean needNextFrame = false;

            if (st != null) {
                if (st.holding && !st.triggered) {
                    long held = now - st.downTime;
                    if (held > 45L) {
                        holdProg = Math.min(1f, (held - 45L) / (float) (SMART_HOLD_MS - 45L));
                        scale = 1.0f + 0.08f * holdProg;
                    } else {
                        scale = 0.93f;
                    }
                    needNextFrame = true;
                } else if (st.pressing && !st.triggered) {
                    scale = 0.92f;
                } else if (st.triggerTime > 0L) {
                    long dt = now - st.triggerTime;
                    if (dt >= 0L && dt < SMART_TRIGGER_PULSE_MS) {
                        float tp = dt / (float) SMART_TRIGGER_PULSE_MS;
                        scale = tp < 0.35f
                            ? (1.08f - 0.16f * (tp / 0.35f))
                            : (0.92f + 0.08f * ((tp - 0.35f) / 0.65f));
                        pulseAlpha = 1f - tp;
                        needNextFrame = true;
                    } else {
                        st.triggerTime = 0L;
                    }
                }
            }

            canvas.save();
            if (Math.abs(scale - 1f) > 0.002f) {
                canvas.scale(scale, scale, cx, cy);
            }

            // 1. Liquid Glass Surface (layered seamlessly over Telegram's paintChatActionBackground circle)
            if (qsGlassFillPaint == null) {
                qsGlassFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
                qsGlassFillPaint.setStyle(Paint.Style.FILL);
            }
            if (qsGlassSheenPaint == null) {
                qsGlassSheenPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
                qsGlassSheenPaint.setStyle(Paint.Style.FILL);
            }
            if (qsGlassRimPaint == null) {
                qsGlassRimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
                qsGlassRimPaint.setStyle(Paint.Style.STROKE);
            }

            if (monetGlass) {
                // Monet-tinted Liquid Glass: deep frosted core + subtle Monet wash + crisp diagonal specular rim
                qsGlassFillPaint.setColor(0x28101218);
                canvas.drawCircle(cx, cy, r, qsGlassFillPaint);
                qsGlassFillPaint.setColor(applyAlpha(accent, 44));
                canvas.drawCircle(cx, cy, r, qsGlassFillPaint);

                int topHighlight = applyAlpha(blendWithWhite(accent, 0.58f), 58);
                qsGlassSheenPaint.setShader(new LinearGradient(
                    shareX + size * 0.12f, shareY, shareX + size * 0.72f, shareY + size * 0.72f,
                    topHighlight, 0x00FFFFFF, Shader.TileMode.CLAMP));
                canvas.drawCircle(cx, cy, r - 0.5f * density, qsGlassSheenPaint);

                int rimTop = applyAlpha(blendWithWhite(accent, 0.60f), 138);
                int rimBot = applyAlpha(accent, 38);
                qsGlassRimPaint.setStrokeWidth(0.85f * density);
                qsGlassRimPaint.setShader(new LinearGradient(shareX, shareY, shareX + size, shareY + size,
                    rimTop, rimBot, Shader.TileMode.CLAMP));
                canvas.drawCircle(cx, cy, r - 0.45f * density, qsGlassRimPaint);
            } else {
                // Neutral Liquid Glass: deeper frosted core + focused diagonal top-left sheen matching Telegram 13.5.0 header Back button
                qsGlassFillPaint.setColor(0x3612141A);
                canvas.drawCircle(cx, cy, r, qsGlassFillPaint);

                qsGlassSheenPaint.setShader(new LinearGradient(
                    shareX + size * 0.12f, shareY, shareX + size * 0.70f, shareY + size * 0.70f,
                    0x34FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
                canvas.drawCircle(cx, cy, r - 0.5f * density, qsGlassSheenPaint);

                qsGlassRimPaint.setStrokeWidth(0.85f * density);
                qsGlassRimPaint.setShader(new LinearGradient(shareX, shareY, shareX + size, shareY + size,
                    0x62FFFFFF, 0x14FFFFFF, Shader.TileMode.CLAMP));
                canvas.drawCircle(cx, cy, r - 0.45f * density, qsGlassRimPaint);
            }

            // Soft Monet inner glow during hold or post-save pulse
            float glowLevel = Math.max(holdProg * 0.85f, pulseAlpha);
            if (glowLevel > 0.01f) {
                qsGlassFillPaint.setColor(applyAlpha(accent, Math.round(78f * glowLevel)));
                canvas.drawCircle(cx, cy, r, qsGlassFillPaint);
            }

            // 2. Crisp Vector Icon (Icon 1: Solid Cloud + Cutout Arrow, or Icon 3: Outline Cloud + Solid Arrow)
            if (qsCloudFillPaint == null) {
                qsCloudFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
                qsCloudFillPaint.setStyle(Paint.Style.FILL);
                qsCloudFillPaint.setColor(0xF6FFFFFF);
            }

            if (iconMode == VortexGramPrefs.SMART_ICON_OUTLINE_ARROW) {
                // Concept 3: Refined ~17.5dp airy outline cloud (1.35dp stroke) + balanced centered Share arrow
                float u3 = 0.94f * density;
                if (qsCloudStrokePaint == null) {
                    qsCloudStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
                    qsCloudStrokePaint.setStyle(Paint.Style.STROKE);
                    qsCloudStrokePaint.setStrokeCap(Paint.Cap.ROUND);
                    qsCloudStrokePaint.setStrokeJoin(Paint.Join.ROUND);
                    qsCloudStrokePaint.setColor(0xF2FFFFFF);
                }
                qsCloudStrokePaint.setStrokeWidth(1.35f * density);
                buildCloudContourPath(qsCloudPath, cx, cy + 0.35f * density, u3);
                canvas.drawPath(qsCloudPath, qsCloudStrokePaint);

                buildShareArrowPath(qsArrowPath, cx + 0.15f * density, cy + 0.75f * density, u3 * 0.84f);
                canvas.drawPath(qsArrowPath, qsCloudFillPaint);
            } else {
                // Concept 1 (default): Balanced ~18.5dp solid white cloud with razor-sharp negative-space Share arrow cutout
                float u1 = 0.98f * density;
                if (qsCutoutPaint == null) {
                    qsCutoutPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
                    qsCutoutPaint.setStyle(Paint.Style.FILL);
                    qsCutoutPaint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_OUT));
                }
                int layer = canvas.saveLayer(shareX, shareY, shareX + size, shareY + size, null);
                buildCloudContourPath(qsCloudPath, cx, cy + 0.40f * density, u1 * 1.02f);
                canvas.drawPath(qsCloudPath, qsCloudFillPaint);
                buildShareArrowPath(qsArrowPath, cx + 0.20f * density, cy + 0.90f * density, u1 * 0.88f);
                canvas.drawPath(qsArrowPath, qsCutoutPaint);
                canvas.restoreToCount(layer);
            }

            // 3. Glowing Monet progress arc along the glass rim during short hold (260ms)
            if (holdProg > 0.01f) {
                if (qsHoldArcPaint == null) {
                    qsHoldArcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
                    qsHoldArcPaint.setStyle(Paint.Style.STROKE);
                    qsHoldArcPaint.setStrokeCap(Paint.Cap.ROUND);
                }
                qsHoldArcPaint.setColor(applyAlpha(accent, 240));
                qsHoldArcPaint.setStrokeWidth(2.15f * density);
                qsTmpRect.set(shareX + 0.6f * density, shareY + 0.6f * density,
                    shareX + size - 0.6f * density, shareY + size - 0.6f * density);
                canvas.drawArc(qsTmpRect, -90f, 360f * holdProg, false, qsHoldArcPaint);
            }

            canvas.restore();

            if (needNextFrame) {
                cell.postInvalidateOnAnimation();
            }
            VortexGramLogManager.recordQuickSaveRendered(ctx);
            return true;
        } catch (Throwable ignored) {}
        return false;
    }

    private static void cancelSmartHold(View cell, SmartTouchState st) {
        if (st == null) return;
        if (st.holdRunnable != null) {
            try { cell.removeCallbacks(st.holdRunnable); } catch (Throwable ignored) {}
            st.holdRunnable = null;
        }
        st.holding = false;
        st.pressing = false;
    }

    private static void triggerSmartQuickSave(View cell, SmartTouchState st) {
        if (cell == null || st == null || st.triggered) return;
        st.triggered = true;
        st.triggerTime = SystemClock.uptimeMillis();
        cancelSmartHold(cell, st);

        // Cancel Telegram's native Share press state cleanly without re-entering onQuickSaveTouch
        qsDispatchingCancel = true;
        try {
            long now = SystemClock.uptimeMillis();
            MotionEvent cancelEv = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, st.downX, st.downY, 0);
            try {
                cell.onTouchEvent(cancelEv);
            } finally {
                cancelEv.recycle();
            }
        } catch (Throwable ignored) {
        } finally {
            qsDispatchingCancel = false;
        }

        try {
            cell.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        } catch (Throwable ignored) {}

        try {
            float shareX = qsShareXField.getFloat(cell);
            float shareY = qsShareYField.getFloat(cell);
            float density = cell.getContext().getResources().getDisplayMetrics().density;
            launchThanosCloudOverlay(cell, shareX, shareY, density);
        } catch (Throwable ignored) {}

        cell.postInvalidateOnAnimation();
        performQuickSave(cell);
    }

    public static boolean onQuickSaveTouch(View cell, MotionEvent ev) {
        if (cell == null || ev == null) return false;
        if (qsDispatchingCancel) return false;
        if (VortexGramLongPosts.onTouchEvent(cell, ev)) return true;
        try {
            Context ctx = cell.getContext();
            if (ctx == null || !VortexGramPrefs.isQuickSaveButtonEnabled(ctx)) return false;

            ensureQuickSaveReflection(cell);
            if (qsShareXField == null || qsShareYField == null || isSavedMessagesCell(cell)) return false;

            float density = ctx.getResources().getDisplayMetrics().density;
            float shareX = qsShareXField.getFloat(cell);
            float shareY = qsShareYField.getFloat(cell);
            float shareSize = 32f * density;
            float slop = 6f * density;
            float x = ev.getX();
            float y = ev.getY();
            int action = ev.getActionMasked();
            boolean inShare = x >= (shareX - slop) && x <= (shareX + shareSize + slop)
                && y >= (shareY - slop) && y <= (shareY + shareSize + slop);

            SmartTouchState st = qsSmartStates.get(cell);
            if (action == MotionEvent.ACTION_DOWN) {
                if (st != null) cancelSmartHold(cell, st);
                if (!inShare) {
                    qsSmartStates.remove(cell);
                    return false;
                }
                if (st == null) {
                    st = new SmartTouchState();
                    qsSmartStates.put(cell, st);
                }
                st.downX = x;
                st.downY = y;
                st.downTime = SystemClock.uptimeMillis();
                st.pressing = true;
                st.holding = true;
                st.triggered = false;
                final SmartTouchState fSt = st;
                st.holdRunnable = () -> {
                    if (fSt.holding && !fSt.triggered) {
                        triggerSmartQuickSave(cell, fSt);
                    }
                };
                cell.postDelayed(st.holdRunnable, SMART_HOLD_MS);
                cell.postInvalidateOnAnimation();
                // Return false so Telegram keeps native tap -> ShareAlert
                return false;
            }

            if (st == null) return false;

            if (action == MotionEvent.ACTION_MOVE) {
                if (st.triggered) return true;
                if (!st.holding) return false;
                float dx = x - st.downX;
                float dy = y - st.downY;
                // No swipe-up gesture: moving off the button cancels the hold cleanly
                if (dx * dx + dy * dy > (18f * density) * (18f * density)) {
                    cancelSmartHold(cell, st);
                    cell.invalidate();
                }
                return false;
            }

            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                boolean wasTriggered = st.triggered;
                cancelSmartHold(cell, st);
                st.triggered = false;
                cell.invalidate();
                return wasTriggered;
            }
        } catch (Throwable ignored) {}
        return false;
    }

    private static void performQuickSave(View cell) {
        try {
            Context ctx = cell.getContext();
            ensureQuickSaveReflection(cell);
            if (!qsReflectionReady) {
                VortexGramLogManager.w(ctx, "performQuickSave: reflection not ready");
                return;
            }
            Object msgObj = qsGetMessageObjMethod.invoke(cell);
            ArrayList<Object> toForward = new ArrayList<>();
            Object group = (qsGetGroupMethod != null) ? qsGetGroupMethod.invoke(cell) : null;
            if (group != null && msgObj != null) {
                Class<?> msgCls = msgObj.getClass();
                if (qsGroupListField == null) {
                    if (qsGroupMessagesFieldName != null) {
                        try {
                            Field cand = group.getClass().getDeclaredField(qsGroupMessagesFieldName);
                            cand.setAccessible(true);
                            Object val = cand.get(group);
                            if (val instanceof ArrayList<?> && !((ArrayList<?>) val).isEmpty()
                                && msgCls.isInstance(((ArrayList<?>) val).get(0))) {
                                qsGroupListField = cand;
                            }
                        } catch (Throwable ignored) {}
                    }
                    if (qsGroupListField == null) {
                        for (Field f : group.getClass().getDeclaredFields()) {
                            if (ArrayList.class.isAssignableFrom(f.getType())) {
                                try {
                                    f.setAccessible(true);
                                    Object val = f.get(group);
                                    if (val instanceof ArrayList<?> && !((ArrayList<?>) val).isEmpty()
                                        && msgCls.isInstance(((ArrayList<?>) val).get(0))) {
                                        qsGroupListField = f;
                                        break;
                                    }
                                } catch (Throwable ignored) {}
                            }
                        }
                    }
                }
                if (qsGroupListField != null) {
                    try {
                        Object listObj = qsGroupListField.get(group);
                        if (listObj instanceof ArrayList<?>) {
                            for (Object elem : (ArrayList<?>) listObj) {
                                if (msgCls.isInstance(elem)) {
                                    toForward.add(elem);
                                }
                            }
                        }
                    } catch (Throwable ignored) {}
                }
            }
            if (toForward.isEmpty() && msgObj != null) {
                toForward.add(msgObj);
            }
            if (toForward.isEmpty()) return;

            int acc = resolveSafeAccount(cell);
            Object helper = qsSendHelperGetInstMethod.invoke(null, acc);
            long myUid = getClientUserIdForCell(cell);
            if (helper == null || myUid == 0L) return;

            if (isAnyMessageNoForwards(helper, toForward)) {
                int savedCount = performNoForwardsQuickSave(ctx, helper, toForward, myUid);
                if (savedCount > 0) {
                    VortexGramLogManager.recordQuickSaveActive(ctx);
                    VortexGramLogManager.d(ctx, "Quick saved " + savedCount + " noforwards message(s) via local copy (silent_ui=true)");
                } else {
                    VortexGramLogManager.d(ctx, "Quick save noforwards: media not downloaded locally yet");
                    Toast.makeText(ctx, VortexGramLocales.t(ctx, "quick_save_download_first"), Toast.LENGTH_SHORT).show();
                }
                return;
            }

            qsSendHelperFwdMethod.invoke(
                helper,
                toForward,
                myUid,
                Boolean.FALSE,
                Boolean.FALSE,
                Boolean.TRUE,
                0,
                0,
                null,
                -1,
                0L,
                0L,
                null
            );

            // Smart Action Button uses the 120 FPS comet animation as visual confirmation (no toast/bulletin clutter)
            VortexGramLogManager.recordQuickSaveActive(ctx);
            VortexGramLogManager.d(ctx, "Quick saved " + toForward.size() + " message(s) to Saved Messages (silent_ui=true)");
        } catch (Throwable t) {
            try {
                Throwable cause = t;
                while (cause instanceof java.lang.reflect.InvocationTargetException && cause.getCause() != null) {
                    cause = cause.getCause();
                }
                String loc = "";
                StackTraceElement[] st = cause.getStackTrace();
                if (st != null && st.length > 0) {
                    loc = " @ " + st[0].getClassName() + "." + st[0].getMethodName() + ":" + st[0].getLineNumber();
                }
                VortexGramLogManager.w(cell.getContext(), "performQuickSave failed: "
                    + cause.getClass().getSimpleName() + ": " + cause.getMessage() + loc);
            } catch (Throwable ignored) {}
        }
    }

    // 35. Appearance: Copyable Peer ID badge in ProfileActivity
    private static final String PEER_ID_BADGE_TAG = "vortexgram_peer_id_badge";
    private static Field pfArgumentsField;
    private static Method pfGetMessagesControllerMethod;
    private static Method pfGetChatMethod;

    public static void attachProfilePeerIdBadge(Object fragment, View rootView) {
        if (fragment == null || !(rootView instanceof FrameLayout)) return;
        try {
            Context ctx = rootView.getContext();
            if (ctx == null) return;
            boolean showPeerId = VortexGramPrefs.isShowPeerId(ctx);
            boolean showDc = VortexGramPrefs.isShowDcInProfile(ctx);
            if (!showPeerId && !showDc) return;
            FrameLayout root = (FrameLayout) rootView;
            if (root.findViewWithTag(PEER_ID_BADGE_TAG) != null) return;

            if (pfArgumentsField == null) {
                Class<?> c = fragment.getClass();
                while (c != null && pfArgumentsField == null) {
                    try {
                        Field f = c.getDeclaredField("arguments");
                        f.setAccessible(true);
                        pfArgumentsField = f;
                    } catch (NoSuchFieldException ignored) {
                        c = c.getSuperclass();
                    }
                }
            }
            if (pfArgumentsField == null) return;
            Object argsObj = pfArgumentsField.get(fragment);
            if (!(argsObj instanceof Bundle)) return;
            Bundle args = (Bundle) argsObj;

            long userId = args.getLong("user_id", 0L);
            long chatId = args.getLong("chat_id", 0L);
            if (userId == 0L && chatId == 0L) return;

            final String displayId;
            final String altId;
            int resolvedDcId = 0;
            if (userId != 0L) {
                displayId = String.valueOf(userId);
                altId = null;
                if (showDc) {
                    resolvedDcId = resolveProfileDcId(fragment, userId, 0L, null);
                }
            } else {
                boolean isChannel = false;
                boolean resolvedChat = false;
                Object resolvedChatObj = null;
                try {
                    if (pfGetMessagesControllerMethod == null) {
                        pfGetMessagesControllerMethod = fragment.getClass().getMethod("getMessagesController");
                    }
                    Object mc = pfGetMessagesControllerMethod.invoke(fragment);
                    if (mc != null) {
                        if (pfGetChatMethod == null) {
                            for (Method m : mc.getClass().getMethods()) {
                                Class<?>[] pts = m.getParameterTypes();
                                if (pts.length == 1 && pts[0] == Long.class
                                        && isTlChatClass(m.getReturnType())) {
                                    pfGetChatMethod = m;
                                    break;
                                }
                            }
                        }
                        if (pfGetChatMethod != null) {
                            Object chat = pfGetChatMethod.invoke(mc, Long.valueOf(chatId));
                            if (chat != null) {
                                resolvedChatObj = chat;
                                resolvedChat = true;
                                String cn = chat.getClass().getSimpleName().toLowerCase(Locale.ROOT);
                                isChannel = cn.contains("channel");
                            }
                        }
                    }
                } catch (Throwable ignored) {}
                if (!resolvedChat) {
                    isChannel = chatId >= 1000000000L;
                }
                displayId = (isChannel ? "-100" : "-") + chatId;
                altId = String.valueOf(chatId);
                if (showDc) {
                    resolvedDcId = resolveProfileDcId(fragment, 0L, chatId, resolvedChatObj);
                }
            }

            if (!showPeerId && resolvedDcId <= 0) return;
            final String badgeText;
            final String primaryCopy;
            final String secondaryCopy;
            if (showPeerId && showDc && resolvedDcId > 0) {
                badgeText = "ID: " + displayId + " \u00B7 DC " + resolvedDcId;
                primaryCopy = displayId;
                secondaryCopy = altId;
            } else if (showPeerId) {
                badgeText = "ID: " + displayId;
                primaryCopy = displayId;
                secondaryCopy = altId;
            } else {
                badgeText = "DC " + resolvedDcId;
                primaryCopy = badgeText;
                secondaryCopy = null;
            }

            final float d = ctx.getResources().getDisplayMetrics().density;
            boolean dark = VortexGramOneUi.isDark(ctx);
            int bgColor = dark ? 0x29FFFFFF : 0x1A000000;
            int strokeColor = dark ? 0x26FFFFFF : 0x18000000;
            int textColor = dark ? 0xDCFFFFFF : 0xCC1A1D24;
            int accentColor = dark ? 0xFF64B5F6 : 0xFF2481CC;

            final LinearLayout badge = new LinearLayout(ctx);
            badge.setTag(PEER_ID_BADGE_TAG);
            badge.setOrientation(LinearLayout.HORIZONTAL);
            badge.setGravity(Gravity.CENTER_VERTICAL);
            int padH = Math.round(8f * d);
            int padV = Math.round(2f * d);
            badge.setPadding(padH, padV, padH, padV);

            GradientDrawable gd = new GradientDrawable();
            gd.setShape(GradientDrawable.RECTANGLE);
            gd.setCornerRadius(10f * d);
            gd.setColor(bgColor);
            gd.setStroke(Math.max(1, Math.round(0.75f * d)), strokeColor);
            badge.setBackground(gd);

            View copyIcon = new View(ctx) {
                private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
                @Override
                protected void onDraw(Canvas canvas) {
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(1.25f * d);
                    p.setStrokeJoin(Paint.Join.ROUND);
                    p.setStrokeCap(Paint.Cap.ROUND);
                    p.setColor(accentColor);
                    float w = getWidth();
                    float h = getHeight();
                    canvas.drawRoundRect(new RectF(w * 0.34f, h * 0.28f, w * 0.86f, h * 0.88f), 1.5f * d, 1.5f * d, p);
                    Path back = new Path();
                    back.moveTo(w * 0.66f, h * 0.28f);
                    back.lineTo(w * 0.66f, h * 0.14f);
                    back.lineTo(w * 0.16f, h * 0.14f);
                    back.lineTo(w * 0.16f, h * 0.72f);
                    back.lineTo(w * 0.34f, h * 0.72f);
                    canvas.drawPath(back, p);
                }
            };
            int iconSz = Math.round(11f * d);
            LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(iconSz, iconSz);
            iconLp.rightMargin = Math.round(4.5f * d);
            badge.addView(copyIcon, iconLp);

            TextView tv = new TextView(ctx);
            tv.setText(badgeText);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
            tv.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
            tv.setTextColor(textColor);
            tv.setSingleLine(true);
            tv.setIncludeFontPadding(false);
            badge.addView(tv);

            badge.setClickable(true);
            badge.setFocusable(true);
            badge.setOnClickListener(v -> copyPeerIdToClipboard(v, primaryCopy));
            if (secondaryCopy != null) {
                badge.setOnLongClickListener(v -> {
                    copyPeerIdToClipboard(v, secondaryCopy);
                    return true;
                });
            }

            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL
            );
            badge.setLayoutParams(lp);
            badge.setVisibility(View.INVISIBLE);
            root.addView(badge);

            // Anchor cleanly under ProfileActivity status line ("last seen recently" / subscribers)
            // and above the 4-button action row; fade smoothly as the header collapses on scroll.
            final View statusAnchor = resolveFragmentViewField(fragment, "r");
            final View actionsAnchor = resolveFragmentViewField(fragment, "N");
            final int statusBarH = resolveStatusBarHeight(ctx, d);
            final int[] locR = new int[2];
            final int[] locS = new int[2];
            final int[] locA = new int[2];
            final float[] expandedBottom = new float[] { -1f };

            final ViewTreeObserver.OnPreDrawListener preDrawListener = () -> {
                try {
                    int bh = badge.getHeight();
                    if (bh <= 0 || root.getWidth() <= 0) return true;
                    root.getLocationInWindow(locR);

                    if (statusAnchor != null && statusAnchor.isShown() && statusAnchor.getHeight() > 0) {
                        statusAnchor.getLocationInWindow(locS);
                        float sTop = locS[1] - locR[1];
                        float sBottom = sTop + statusAnchor.getHeight() * statusAnchor.getScaleY();
                        if (sBottom > expandedBottom[0]) {
                            expandedBottom[0] = sBottom;
                        }

                        float targetY = sBottom + 2f * d;
                        if (actionsAnchor != null && actionsAnchor.isShown() && actionsAnchor.getHeight() > 0) {
                            actionsAnchor.getLocationInWindow(locA);
                            float aTop = locA[1] - locR[1];
                            float gap = aTop - sBottom;
                            if (gap > 4f * d && gap < 64f * d) {
                                targetY = sBottom + (gap - bh) * 0.5f;
                                if (targetY < sBottom + 1f * d) {
                                    targetY = sBottom + 1f * d;
                                }
                            }
                        }

                        float scrollDelta = Math.max(0f, expandedBottom[0] - sBottom);
                        float fadeRange = 28f * d;
                        float alpha = Math.max(0f, Math.min(1f, 1f - (scrollDelta / fadeRange))) * statusAnchor.getAlpha();
                        if (sBottom < statusBarH + 92f * d) {
                            alpha = 0f;
                        }

                        badge.setTranslationY(targetY);
                        badge.setAlpha(alpha);
                        boolean interactive = alpha >= 0.08f;
                        badge.setVisibility(interactive ? View.VISIBLE : View.INVISIBLE);
                        badge.setClickable(interactive);
                        badge.setLongClickable(interactive && altId != null);
                    } else {
                        badge.setTranslationY(statusBarH + 56f * d);
                        badge.setAlpha(1f);
                        badge.setVisibility(View.VISIBLE);
                        badge.setClickable(true);
                    }
                } catch (Throwable ignored) {}
                return true;
            };

            root.getViewTreeObserver().addOnPreDrawListener(preDrawListener);
            badge.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                @Override
                public void onViewAttachedToWindow(View v) {}
                @Override
                public void onViewDetachedFromWindow(View v) {
                    try {
                        ViewTreeObserver vto = root.getViewTreeObserver();
                        if (vto != null && vto.isAlive()) {
                            vto.removeOnPreDrawListener(preDrawListener);
                        }
                    } catch (Throwable ignored) {}
                }
            });
            VortexGramLogManager.recordPeerIdActive(ctx);
        } catch (Throwable ignored) {}
    }

    private static View resolveFragmentViewField(Object fragment, String fieldName) {
        try {
            Class<?> c = fragment.getClass();
            while (c != null) {
                try {
                    Field f = c.getDeclaredField(fieldName);
                    f.setAccessible(true);
                    Object val = f.get(fragment);
                    if (val instanceof View) return (View) val;
                    return null;
                } catch (NoSuchFieldException ignored) {
                    c = c.getSuperclass();
                }
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private static int resolveStatusBarHeight(Context ctx, float density) {
        try {
            int resId = ctx.getResources().getIdentifier("status_bar_height", "dimen", "android");
            if (resId > 0) {
                int h = ctx.getResources().getDimensionPixelSize(resId);
                if (h > 0) return h;
            }
        } catch (Throwable ignored) {}
        return Math.round(24f * density);
    }

    private static int resolveProfileDcId(Object fragment, long userId, long chatId, Object chatObj) {
        try {
            if (chatObj != null) {
                int dc = extractPhotoDcId(chatObj);
                if (dc > 0) return dc;
            }
            if (userId != 0L) {
                if (pfGetMessagesControllerMethod == null) {
                    pfGetMessagesControllerMethod = fragment.getClass().getMethod("getMessagesController");
                }
                Object mc = pfGetMessagesControllerMethod.invoke(fragment);
                if (mc != null) {
                    for (Method m : mc.getClass().getMethods()) {
                        Class<?>[] pts = m.getParameterTypes();
                        if (pts.length == 1 && pts[0] == Long.class
                                && isTlUserClass(m.getReturnType())) {
                            Object user = m.invoke(mc, Long.valueOf(userId));
                            int dc = extractPhotoDcId(user);
                            if (dc > 0) return dc;
                            break;
                        }
                    }
                }
                try {
                    Method getUc = fragment.getClass().getMethod("getUserConfig");
                    Object uc = getUc.invoke(fragment);
                    if (uc != null) {
                        Method getClientId = uc.getClass().getMethod("getClientUserId");
                        Object cid = getClientId.invoke(uc);
                        if (cid instanceof Long && ((Long) cid) == userId) {
                            Method getCurAcc = fragment.getClass().getMethod("getCurrentAccount");
                            int acc = (Integer) getCurAcc.invoke(fragment);
                            Class<?> cmCls = Class.forName("org.telegram.tgnet.ConnectionsManager");
                            Object cm = cmCls.getMethod("getInstance", int.class).invoke(null, acc);
                            if (cm != null) {
                                int dc = (Integer) cmCls.getMethod("getCurrentDatacenterId").invoke(cm);
                                if (dc > 0) return dc;
                            }
                        }
                    }
                } catch (Throwable ignored) {}
            }
        } catch (Throwable ignored) {}
        return 0;
    }

    private static int extractPhotoDcId(Object peerObj) {
        if (peerObj == null) return 0;
        try {
            Field photoF = peerObj.getClass().getField("photo");
            Object photo = photoF.get(peerObj);
            if (photo == null) return 0;
            Field dcF = photo.getClass().getField("dc_id");
            int dc = dcF.getInt(photo);
            return dc > 0 ? dc : 0;
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private static void copyPeerIdToClipboard(View v, String idStr) {
        try {
            Context ctx = v.getContext();
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("Telegram ID", idStr));
            }
            String msg = String.format(Locale.ROOT, VortexGramLocales.t(ctx, "peer_id_copied"), idStr);
            Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show();
        } catch (Throwable ignored) {}
    }

    // 36. Media: Default Video Quality selector (VideoPlayer.j0)
    private static String vqOriginalFieldName;
    private static String vqWidthFieldName;
    private static String vqHeightFieldName;
    private static String vqUrisFieldName;
    private static Field vqOriginalField;
    private static Field vqWidthField;
    private static Field vqHeightField;
    private static Field vqUrisField;
    private static Field vuDocField;
    private static Field vuM3u8DocField;
    private static Field docAttrsField;
    private static Field attrStreamingField;
    private static boolean vuFieldsScanned = false;

    public static void registerVideoQualityBridge(String packed) {
        if (packed == null || packed.isEmpty()) return;
        String[] parts = packed.split("\\|", -1);
        if (parts.length >= 3) {
            vqOriginalFieldName = nonEmpty(parts[0]);
            vqWidthFieldName = nonEmpty(parts[1]);
            vqHeightFieldName = nonEmpty(parts[2]);
        }
        if (parts.length >= 4) {
            vqUrisFieldName = nonEmpty(parts[3]);
        }
    }

    private static int standardizeVideoHeight(int w, int h) {
        int m = Math.min(w, h);
        int[] std = { 2160, 1440, 1080, 720, 480, 360, 240, 144 };
        for (int s : std) {
            if (Math.abs(m - s) < 55) return s;
        }
        return m;
    }

    private static void ensureVideoQualityFields(Class<?> qCls) {
        if (vqWidthField != null && vqHeightField != null) return;
        try {
            if (vqOriginalFieldName != null && vqOriginalField == null) {
                vqOriginalField = qCls.getDeclaredField(vqOriginalFieldName);
                vqOriginalField.setAccessible(true);
            }
            if (vqWidthFieldName != null && vqWidthField == null) {
                vqWidthField = qCls.getDeclaredField(vqWidthFieldName);
                vqWidthField.setAccessible(true);
            }
            if (vqHeightFieldName != null && vqHeightField == null) {
                vqHeightField = qCls.getDeclaredField(vqHeightFieldName);
                vqHeightField.setAccessible(true);
            }
            if (vqUrisFieldName != null && vqUrisField == null) {
                vqUrisField = qCls.getDeclaredField(vqUrisFieldName);
                vqUrisField.setAccessible(true);
            }
        } catch (Throwable ignored) {}
        if (vqUrisField == null) {
            for (Field f : qCls.getDeclaredFields()) {
                if (java.util.ArrayList.class.isAssignableFrom(f.getType())) {
                    f.setAccessible(true);
                    vqUrisField = f;
                    break;
                }
            }
        }
        if (vqWidthField == null || vqHeightField == null) {
            Field[] ints = new Field[2];
            int idx = 0;
            for (Field f : qCls.getDeclaredFields()) {
                if (f.getType() == boolean.class && vqOriginalField == null) {
                    f.setAccessible(true);
                    vqOriginalField = f;
                } else if (f.getType() == int.class && idx < 2) {
                    f.setAccessible(true);
                    ints[idx++] = f;
                }
            }
            if (idx == 2) {
                vqWidthField = ints[0];
                vqHeightField = ints[1];
            }
        }
    }

    private static boolean isQualityStreamable(Object q, boolean orig) {
        if (!orig) return true;
        if (q == null || vqUrisField == null) return false;
        try {
            Object listObj = vqUrisField.get(q);
            if (!(listObj instanceof java.util.List)) return false;
            java.util.List<?> uris = (java.util.List<?>) listObj;
            for (Object u : uris) {
                if (u == null) continue;
                if (!vuFieldsScanned) {
                    vuFieldsScanned = true;
                    Field firstDoc = null;
                    Field secondDoc = null;
                    for (Field f : u.getClass().getDeclaredFields()) {
                        if ("org.telegram.tgnet.TLRPC$Document".equals(f.getType().getName())) {
                            f.setAccessible(true);
                            if (firstDoc == null) firstDoc = f;
                            else if (secondDoc == null) secondDoc = f;
                        }
                    }
                    vuDocField = firstDoc;
                    vuM3u8DocField = secondDoc;
                }
                if (vuM3u8DocField != null && vuM3u8DocField.get(u) != null) return true;
                if (vuDocField != null) {
                    Object doc = vuDocField.get(u);
                    if (doc != null) {
                        if (docAttrsField == null) {
                            docAttrsField = doc.getClass().getField("attributes");
                            docAttrsField.setAccessible(true);
                        }
                        Object attrsObj = docAttrsField.get(doc);
                        if (attrsObj instanceof java.util.List) {
                            for (Object attr : (java.util.List<?>) attrsObj) {
                                if (attr == null) continue;
                                if (attrStreamingField == null) {
                                    try {
                                        attrStreamingField = attr.getClass().getField("supports_streaming");
                                        attrStreamingField.setAccessible(true);
                                    } catch (Throwable ignored) {}
                                }
                                if (attrStreamingField != null && attrStreamingField.getBoolean(attr)) {
                                    return true;
                                }
                            }
                        }
                    }
                }
            }
        } catch (Throwable ignored) {}
        return false;
    }

    public static Object resolveDefaultVideoQuality(ArrayList<?> qualities, Object currentSelected) {
        try {
            if (qualities == null || qualities.isEmpty()) return currentSelected;
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx == null) return currentSelected;
            String pref = VortexGramPrefs.getDefaultVideoQuality(ctx);
            if (VortexGramPrefs.VIDEO_QUALITY_AUTO.equals(pref)) return currentSelected;
            if (currentSelected != null) return currentSelected;

            Object first = qualities.get(0);
            if (first == null) return null;
            ensureVideoQualityFields(first.getClass());
            if (vqWidthField == null || vqHeightField == null) return null;

            boolean wantBest = VortexGramPrefs.VIDEO_QUALITY_BEST.equals(pref);
            int targetRes = -1;
            if (!wantBest) {
                try {
                    targetRes = Integer.parseInt(pref);
                } catch (Throwable ignored) {
                    return null;
                }
            }

            Object bestStreamObj = null;
            int bestStreamStd = -1;
            long bestStreamArea = -1L;
            boolean bestStreamOrig = true;

            Object bestAnyObj = null;
            int bestAnyStd = -1;
            long bestAnyArea = -1L;
            boolean bestAnyOrig = true;

            Object exactObj = null;
            long exactArea = -1L;
            boolean exactStream = false;
            boolean exactOrig = true;

            Object lowerObj = null;
            int lowerStd = -1;
            long lowerArea = -1L;

            Object aboveObj = null;
            int aboveStd = Integer.MAX_VALUE;
            long aboveArea = Long.MAX_VALUE;

            for (Object q : qualities) {
                if (q == null) continue;
                int w = vqWidthField.getInt(q);
                int h = vqHeightField.getInt(q);
                boolean orig = vqOriginalField != null && vqOriginalField.getBoolean(q);
                boolean streamable = isQualityStreamable(q, orig);
                int std = standardizeVideoHeight(w, h);
                long area = (long) w * (long) h;

                if (wantBest) {
                    if (streamable && (std > bestStreamStd || (std == bestStreamStd && (area > bestStreamArea || (area == bestStreamArea && !orig && bestStreamOrig))))) {
                        bestStreamObj = q;
                        bestStreamStd = std;
                        bestStreamArea = area;
                        bestStreamOrig = orig;
                    }
                    if (std > bestAnyStd || (std == bestAnyStd && (area > bestAnyArea || (area == bestAnyArea && !orig && bestAnyOrig)))) {
                        bestAnyObj = q;
                        bestAnyStd = std;
                        bestAnyArea = area;
                        bestAnyOrig = orig;
                    }
                } else {
                    if (std == targetRes) {
                        if (exactObj == null
                                || (streamable && !exactStream)
                                || (streamable == exactStream && (area > exactArea || (area == exactArea && !orig && exactOrig)))) {
                            exactObj = q;
                            exactArea = area;
                            exactStream = streamable;
                            exactOrig = orig;
                        }
                    } else if (std < targetRes) {
                        if (std > lowerStd || (std == lowerStd && area > lowerArea)) {
                            lowerObj = q;
                            lowerStd = std;
                            lowerArea = area;
                        }
                    } else {
                        if (std < aboveStd || (std == aboveStd && area < aboveArea)) {
                            aboveObj = q;
                            aboveStd = std;
                            aboveArea = area;
                        }
                    }
                }
            }

            Object bestObj = bestStreamObj != null ? bestStreamObj : bestAnyObj;
            Object chosen = wantBest ? bestObj : (exactObj != null ? exactObj : (lowerObj != null ? lowerObj : aboveObj));
            if (chosen != null) {
                int cw = vqWidthField.getInt(chosen);
                int ch = vqHeightField.getInt(chosen);
                VortexGramLogManager.recordDefaultVideoQualityActive(ctx, pref, standardizeVideoHeight(cw, ch) + "p");
                return chosen;
            }
        } catch (Throwable t) {
            try {
                VortexGramLogManager.w(VortexGramPrefs.getAppContext(), "resolveDefaultVideoQuality failed: " + t.getMessage());
            } catch (Throwable ignored) {}
        }
        return currentSelected;
    }

    private static Paint vqCheckWhitePaint;

    public static void fixQualityMenuCheckColor(View itemView) {
        if (!(itemView instanceof ViewGroup)) return;
        try {
            ViewGroup vg = (ViewGroup) itemView;
            for (int i = 0; i < vg.getChildCount(); i++) {
                View child = vg.getChildAt(i);
                if (child == null) continue;
                try {
                    child.getClass().getMethod("getCheckBoxBase");
                    if (vqCheckWhitePaint == null) {
                        vqCheckWhitePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
                        vqCheckWhitePaint.setColorFilter(
                            new android.graphics.PorterDuffColorFilter(0xFFFAFAFA, android.graphics.PorterDuff.Mode.SRC_IN)
                        );
                    }
                    child.setLayerType(View.LAYER_TYPE_HARDWARE, vqCheckWhitePaint);
                    break;
                } catch (NoSuchMethodException ignored) {}
            }
        } catch (Throwable ignored) {}
    }

    public static boolean shouldTranslateOwnMessages() {
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx == null) return false;
            return VortexGramPrefs.isTranslateOwnMessages(ctx);
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static volatile long translateAltLastLogMs = 0L;

    public static boolean shouldUseAltTranslateNow() {
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx == null || !VortexGramPrefs.isLocalPremium(ctx)) return false;
            long now = android.os.SystemClock.elapsedRealtime();
            if (now - translateAltLastLogMs >= 5000L) {
                translateAltLastLogMs = now;
                VortexGramLogManager.i(ctx, "[TranslateDiag] dispatch google-alt (LocalPremium)");
            }
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean isAntiDeleteEnabled() {
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx == null) return false;
            return VortexGramPrefs.isAntiDeleteMessages(ctx);
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static String sampleIds(java.util.List<Integer> ids) {
        if (ids == null || ids.isEmpty()) return "[]";
        StringBuilder sb = new StringBuilder("[");
        int lim = Math.min(5, ids.size());
        for (int i = 0; i < lim; i++) {
            if (i > 0) sb.append(",");
            sb.append(ids.get(i));
        }
        if (ids.size() > lim) sb.append(",...");
        sb.append("]");
        return sb.toString();
    }

    public static java.util.ArrayList<Integer> filterDeletedMessages(java.util.ArrayList<Integer> messages) {
        if (messages == null || messages.isEmpty()) return messages;
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx == null || !VortexGramPrefs.isAntiDeleteMessages(ctx)) return messages;
            VortexGramPrefs.recordDeletedMessages(ctx, 0L, messages);
            VortexGramLogManager.recordAntiDeleteBlocked(ctx, 0L, messages.size(), sampleIds(messages));
            return new java.util.ArrayList<>();
        } catch (Throwable t) {
            VortexGramLogManager.e(VortexGramPrefs.getAppContext(), "filterDeletedMessages failed", t);
            return messages;
        }
    }

    public static java.util.ArrayList<Integer> filterDeletedChannelMessages(long negChannelId, java.util.ArrayList<Integer> messages) {
        if (messages == null || messages.isEmpty()) return messages;
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx == null || !VortexGramPrefs.isAntiDeleteMessages(ctx)) return messages;
            VortexGramPrefs.recordDeletedMessages(ctx, negChannelId, messages);
            VortexGramLogManager.recordAntiDeleteBlocked(ctx, negChannelId, messages.size(), sampleIds(messages));
            return new java.util.ArrayList<>();
        } catch (Throwable t) {
            VortexGramLogManager.e(VortexGramPrefs.getAppContext(), "filterDeletedChannelMessages failed", t);
            return messages;
        }
    }

    private static volatile Method antiDelGetMsgObjMethod;
    private static volatile Field antiDelMsgOwnerField;
    private static volatile Field antiDelMsgIdField;
    private static volatile Field antiDelMsgOutField;
    private static volatile Field antiDelMsgTextField;
    private static volatile Field antiDelMsgMediaField;
    private static volatile Field antiDelPeerIdField;
    private static volatile Field antiDelPeerChanField;
    private static volatile boolean antiDelDecorateActiveLogged = false;
    private static volatile boolean antiDelDecorateErrorLogged = false;

    private static int resolveDeletedMarkColor(Context ctx, boolean isOut, boolean mediaOverlay) {
        if (mediaOverlay) {
            return 0xFFFF7A7A;
        }
        boolean dark = isTelegramThemeDark(ctx);
        int fallbackBubble = dark ? 0xFF182533 : 0xFFFFFFFF;
        int bubbleColor = getTelegramThemeColor(ctx, isOut ? "chat_outBubble" : "chat_inBubble", fallbackBubble);
        double r = Color.red(bubbleColor) / 255.0;
        double g = Color.green(bubbleColor) / 255.0;
        double b = Color.blue(bubbleColor) / 255.0;
        double lum = 0.2126 * r + 0.7152 * g + 0.0722 * b;
        boolean reddishBubble = r > 0.45 && r > g * 1.35 && r > b * 1.35;
        if (lum > 0.55) {
            return reddishBubble ? 0xFF1A237E : 0xFFD32F2F;
        } else {
            return reddishBubble ? 0xFFFFD54F : 0xFFFF6B6B;
        }
    }

    public static CharSequence decorateDeletedTimeCharSequence(Object cellObj, CharSequence timeCs) {
        if (cellObj == null || timeCs == null || timeCs.length() == 0) return timeCs;
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx == null || !VortexGramPrefs.isAntiDeleteMessages(ctx)) return timeCs;
            if (!antiDelDecorateActiveLogged) {
                antiDelDecorateActiveLogged = true;
                VortexGramLogManager.i(ctx, "Anti-Delete UI mark hook active (ChatMessageCell)");
            }

            Method getMsgM = antiDelGetMsgObjMethod;
            if (getMsgM == null) {
                getMsgM = cellObj.getClass().getMethod("getMessageObject");
                getMsgM.setAccessible(true);
                antiDelGetMsgObjMethod = getMsgM;
            }
            Object msgObj = getMsgM.invoke(cellObj);
            if (msgObj == null) return timeCs;

            Field mf = antiDelMsgOwnerField;
            if (mf == null) {
                for (Field f : msgObj.getClass().getFields()) {
                    if ("org.telegram.tgnet.TLRPC$Message".equals(f.getType().getName())) {
                        f.setAccessible(true);
                        mf = f;
                        antiDelMsgOwnerField = f;
                        break;
                    }
                }
            }
            if (mf == null) return timeCs;
            Object tlMsg = mf.get(msgObj);
            if (tlMsg == null) return timeCs;

            Field idF = antiDelMsgIdField;
            Field peerF = antiDelPeerIdField;
            Field outF = antiDelMsgOutField;
            Field textF = antiDelMsgTextField;
            Field mediaF = antiDelMsgMediaField;
            if (idF == null || peerF == null || outF == null || textF == null || mediaF == null) {
                Class<?> msgCls = tlMsg.getClass();
                idF = msgCls.getField("id");
                peerF = msgCls.getField("peer_id");
                outF = msgCls.getField("out");
                textF = msgCls.getField("message");
                mediaF = msgCls.getField("media");
                antiDelMsgIdField = idF;
                antiDelPeerIdField = peerF;
                antiDelMsgOutField = outF;
                antiDelMsgTextField = textF;
                antiDelMsgMediaField = mediaF;
            }
            int msgId = idF.getInt(tlMsg);
            long chanKey = 0L;
            Object peerObj = peerF.get(tlMsg);
            if (peerObj != null) {
                Field cf = antiDelPeerChanField;
                if (cf == null) {
                    Class<?> peerCls = peerObj.getClass();
                    while (peerCls != null && cf == null) {
                        try {
                            cf = peerCls.getDeclaredField("channel_id");
                            cf.setAccessible(true);
                        } catch (NoSuchFieldException ignored) {
                            peerCls = peerCls.getSuperclass();
                        }
                    }
                    antiDelPeerChanField = cf;
                }
                if (cf != null) {
                    long cid = cf.getLong(peerObj);
                    if (cid != 0L) chanKey = -cid;
                }
            }
            if (VortexGramPrefs.isMessageDeleted(ctx, chanKey, msgId)) {
                VortexGramLogManager.recordAntiDeleteMarked(ctx, chanKey, msgId);
                String mark = VortexGramLocales.t(ctx, "deleted_mark");
                if (mark != null && !mark.isEmpty() && !timeCs.toString().startsWith(mark)) {
                    boolean isOut = outF.getBoolean(tlMsg);
                    String msgText = (String) textF.get(tlMsg);
                    Object mediaObj = mediaF.get(tlMsg);
                    boolean mediaOverlay = false;
                    if (mediaObj != null && (msgText == null || msgText.isEmpty())) {
                        String mName = mediaObj.getClass().getSimpleName();
                        if (!mName.contains("Empty") && !mName.contains("WebPage")) {
                            mediaOverlay = true;
                        }
                    }
                    int markColor = resolveDeletedMarkColor(ctx, isOut, mediaOverlay);
                    SpannableStringBuilder ssb = new SpannableStringBuilder();
                    ssb.append(mark);
                    ssb.setSpan(new ForegroundColorSpan(markColor), 0, mark.length(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
                    ssb.setSpan(new StyleSpan(Typeface.BOLD), 0, mark.length(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
                    ssb.append(" · ");
                    ssb.append(timeCs);
                    return ssb;
                }
            }
        } catch (Throwable t) {
            if (!antiDelDecorateErrorLogged) {
                antiDelDecorateErrorLogged = true;
                VortexGramLogManager.e(VortexGramPrefs.getAppContext(), "decorateDeletedTimeCharSequence failed", t);
            }
        }
        return timeCs;
    }

    public static void onPushRegistration(int pushType, String token) {
        try {
            VortexGramLogManager.recordPushRegistration(pushType, token);
        } catch (Throwable ignored) {}
    }

    public static void onPushReceived(int pushType, long sentTime) {
        try {
            VortexGramLogManager.recordPushReceived(pushType, sentTime);
        } catch (Throwable ignored) {}
    }

    public static void onNativeNotificationsServiceCreate() {
        try {
            VortexGramLogManager.recordNativePushServiceEvent(true);
        } catch (Throwable ignored) {}
    }

    public static void onNativeNotificationsServiceDestroy() {
        try {
            VortexGramLogManager.recordNativePushServiceEvent(false);
        } catch (Throwable ignored) {}
    }

    public static void onKeepAliveWakeup() {
        try {
            VortexGramLogManager.recordKeepAliveWakeup();
        } catch (Throwable ignored) {}
    }

    public static void onPasskeyError(Object errorObj) {
        try {
            VortexGramLogManager.recordPasskeyError(errorObj);
        } catch (Throwable ignored) {}
    }

    // === Stage 2 (0.1.0-test33): Extended Cleanup Hooks ===

    public static boolean isHideSearchAdsEnabled() {
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            return ctx != null && VortexGramPrefs.isHideSearchAds(ctx);
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static int sendSearchAdsRequest(Object connMgr, Object tlReq, Object delegate) {
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx != null && VortexGramPrefs.isHideSearchAds(ctx)) {
                VortexGramLogManager.d(ctx, "Cleanup: blocked search ads request");
                return 0;
            }
            if (connMgr == null || tlReq == null) return 0;
            Method m = cachedSendRequestMethod;
            if (m == null) {
                for (Method cand : connMgr.getClass().getMethods()) {
                    if ("sendRequest".equals(cand.getName()) && cand.getParameterTypes().length == 2
                            && cand.getReturnType() == int.class) {
                        m = cand;
                        cachedSendRequestMethod = m;
                        break;
                    }
                }
            }
            if (m != null) {
                Object res = m.invoke(connMgr, tlReq, delegate);
                if (res instanceof Integer) return (Integer) res;
            }
        } catch (Throwable t) {
            VortexGramLogManager.e(VortexGramPrefs.getAppContext(), "sendSearchAdsRequest failed", t);
        }
        return 0;
    }

    public static boolean isHidePromoBannersEnabled() {
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            boolean enabled = ctx != null && VortexGramPrefs.isHidePromoBanners(ctx);
            if (enabled && sPromoBannerBlockedLogged.compareAndSet(false, true)) VortexGramLogManager.d(ctx, "Cleanup: blocked promo banner / proxy channel check");
            return enabled;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean isHideSimilarChannelsEnabled() {
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            boolean enabled = ctx != null && VortexGramPrefs.isHideSimilarChannels(ctx);
            if (enabled && sSimilarChannelsBlockedLogged.compareAndSet(false, true)) VortexGramLogManager.d(ctx, "Cleanup: blocked similar channels recommendations");
            return enabled;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean isHidePopularAppsEnabled() {
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            boolean enabled = ctx != null && VortexGramPrefs.isHidePopularApps(ctx);
            if (enabled && sPopularAppsBlockedLogged.compareAndSet(false, true)) VortexGramLogManager.d(ctx, "Cleanup: blocked popular apps fetch");
            return enabled;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean isHideGreetingStickerEnabled() {
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            return ctx != null && VortexGramPrefs.isHideGreetingSticker(ctx);
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static volatile int sCachedStickerSize = -1;
    private static volatile int sCachedHideTimeOnStickers = -1;
    private static volatile String sStickersBridgeStatus = "none";

    public static void registerStickersBridge(String status) {
        sStickersBridgeStatus = status != null ? status : "none";
    }

    public static String getStickersBridgeStatus() {
        return sStickersBridgeStatus;
    }

    private static volatile String sSystemFontBridgeStatus = "none";
    private static volatile int sCachedUseSystemFont = -1;
    private static final java.util.concurrent.ConcurrentHashMap<String, Typeface> SYSTEM_TYPEFACE_CACHE =
        new java.util.concurrent.ConcurrentHashMap<>();

    public static void registerSystemFontBridge(String status) {
        sSystemFontBridgeStatus = status != null ? status : "none";
    }

    public static String getSystemFontBridgeStatus() {
        return sSystemFontBridgeStatus;
    }

    public static void setCachedUseSystemFont(boolean enabled) {
        sCachedUseSystemFont = enabled ? 1 : 0;
    }

    public static Typeface getSystemTypefaceOrNull(String assetPath) {
        try {
            int flag = sCachedUseSystemFont;
            if (flag < 0) {
                Context ctx = VortexGramPrefs.getAppContext();
                if (ctx == null) return null;
                flag = VortexGramPrefs.isUseSystemFont(ctx) ? 1 : 0;
                sCachedUseSystemFont = flag;
            }
            if (flag == 0) return null;
            if (assetPath == null || assetPath.isEmpty()) return null;
            String low = assetPath.toLowerCase(Locale.US);
            // Keep special icon/decorative/numeric glyph fonts untouched
            if (low.contains("gram.ttf") || low.contains("num.otf") || low.contains("username.ttf")) {
                return null;
            }
            Typeface cached = SYSTEM_TYPEFACE_CACHE.get(low);
            if (cached != null) return cached;
            Typeface tf;
            if (low.contains("mono")) {
                tf = Typeface.MONOSPACE;
            } else if (low.contains("mw_")) {
                tf = Typeface.create(Typeface.SERIF, low.contains("italic") ? Typeface.BOLD_ITALIC : Typeface.BOLD);
            } else {
                boolean italic = low.contains("italic");
                Typeface base = low.contains("condensed")
                    ? Typeface.create("sans-serif-condensed", Typeface.NORMAL)
                    : Typeface.DEFAULT;
                if (Build.VERSION.SDK_INT >= 28) {
                    int weight = 400;
                    if (low.contains("extrabold")) {
                        weight = 800;
                    } else if (low.contains("bold")) {
                        weight = 700;
                    } else if (low.contains("medium")) {
                        weight = 500;
                    }
                    tf = Typeface.create(base, weight, italic);
                } else {
                    boolean bold = low.contains("bold") || low.contains("medium");
                    int style = (bold && italic) ? Typeface.BOLD_ITALIC
                        : (bold ? Typeface.BOLD : (italic ? Typeface.ITALIC : Typeface.NORMAL));
                    tf = Typeface.create(base, style);
                }
            }
            if (tf != null) {
                SYSTEM_TYPEFACE_CACHE.put(low, tf);
            }
            return tf;
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static void setCachedStickerSize(int percent) {
        sCachedStickerSize = Math.max(50, Math.min(150, percent));
    }

    public static void setCachedHideTimeOnStickers(boolean enabled) {
        sCachedHideTimeOnStickers = enabled ? 1 : 0;
    }

    public static int scaleStickerSize(int baseSize) {
        if (baseSize <= 0) return baseSize;
        try {
            int pct = sCachedStickerSize;
            if (pct < 0) {
                Context ctx = VortexGramPrefs.getAppContext();
                pct = ctx != null ? VortexGramPrefs.getStickerSize(ctx) : 100;
            }
            if (pct == 100) return baseSize;
            int scaled = Math.round(baseSize * (pct / 100.0f));
            return Math.max(1, scaled);
        } catch (Throwable ignored) {
            return baseSize;
        }
    }

    public static boolean isHideTimeOnStickersEnabled() {
        try {
            int cached = sCachedHideTimeOnStickers;
            if (cached >= 0) return cached == 1;
            Context ctx = VortexGramPrefs.getAppContext();
            return ctx != null && VortexGramPrefs.isHideTimeOnStickersEnabled(ctx);
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean filterAskAboutContacts(boolean orig) {
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx != null && VortexGramPrefs.isHideContactsNag(ctx)) {
                return false;
            }
        } catch (Throwable ignored) {}
        return orig;
    }

    public static boolean filterNeedPhonebook(boolean orig) {
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx != null && VortexGramPrefs.isHideDrawerPromo(ctx)) {
                return false;
            }
        } catch (Throwable ignored) {}
        return orig;
    }

    private static final AtomicBoolean sPromoBannerBlockedLogged = new AtomicBoolean(false);
    private static final AtomicBoolean sSimilarChannelsBlockedLogged = new AtomicBoolean(false);
    private static final AtomicBoolean sPopularAppsBlockedLogged = new AtomicBoolean(false);

    private static volatile WeakReference<Activity> sCurrentActivityRef;
    private static final AtomicBoolean sActivityTrackerRegistered = new AtomicBoolean(false);

    private static final Set<Object> sApprovedSendParams =
        Collections.synchronizedSet(Collections.newSetFromMap(new IdentityHashMap<Object, Boolean>()));
    private static volatile long sQuickSaveBypassPeer = 0L;
    private static volatile long sQuickSaveBypassUntilMs = 0L;
    private static volatile Field sSendDocField;
    private static volatile Field sSendMediaField;
    private static volatile Method sSendMessageMethod;

    private static final class PendingSendItem {
        final Object helper;
        final Object params;
        final Method invokeSend;
        final String kind;

        PendingSendItem(Object helper, Object params, Method invokeSend, String kind) {
            this.helper = helper;
            this.params = params;
            this.invokeSend = invokeSend;
            this.kind = kind;
        }
    }

    private static final Object sSendConfirmLock = new Object();
    private static final long SEND_BATCH_TTL_MS = 60_000L;
    private static int sBatchTotal = 0;
    private static int sBatchRemaining = 0;
    private static boolean sBatchHasPhoto = false;
    private static long sBatchCreatedMs = 0L;
    private static int sBatchDecision = 0; // 0 = none, 1 = approved, -1 = cancelled
    private static long sBatchDecisionUntilMs = 0L;
    private static boolean sSendConfirmDialogOpen = false;
    private static final ArrayList<PendingSendItem> sPendingSendQueue = new ArrayList<PendingSendItem>();
    private static AlertDialog sActiveConfirmDialog = null;

    public static void onPrepareSendingMediaBatch(int totalCount, boolean hasPhoto) {
        synchronized (sSendConfirmLock) {
            long now = android.os.SystemClock.uptimeMillis();
            sBatchTotal = Math.max(0, totalCount);
            sBatchRemaining = Math.max(0, totalCount);
            sBatchHasPhoto = hasPhoto;
            sBatchCreatedMs = now;
            sBatchDecision = 0;
            sBatchDecisionUntilMs = 0L;
        }
        Context ctx = VortexGramPrefs.getAppContext();
        if (ctx != null && totalCount > 1) {
            VortexGramLogManager.d(ctx, "SendConfirm: batch prepared count=" + totalCount + " hasPhoto=" + hasPhoto);
        }
    }

    private static void resetBatchLocked() {
        sBatchTotal = 0;
        sBatchRemaining = 0;
        sBatchHasPhoto = false;
        sBatchCreatedMs = 0L;
        sBatchDecision = 0;
        sBatchDecisionUntilMs = 0L;
    }

    private static void dispatchQueuedItemsFifo(Context ctx, ArrayList<PendingSendItem> items) {
        if (items == null || items.isEmpty()) return;
        int ok = 0;
        for (int i = 0; i < items.size(); i++) {
            PendingSendItem item = items.get(i);
            sApprovedSendParams.add(item.params);
            try {
                item.invokeSend.invoke(item.helper, item.params);
                ok++;
            } catch (Throwable t) {
                sApprovedSendParams.remove(item.params);
                VortexGramLogManager.e(ctx, "SendConfirm: re-invoke failed (" + item.kind + ")", t);
            }
        }
        if (ctx != null && items.size() > 1) {
            VortexGramLogManager.d(ctx, "SendConfirm: dispatch_done ok=" + ok + "/" + items.size());
        }
    }

    private static void registerActivityTracker(Context ctx) {
        if (ctx == null || !sActivityTrackerRegistered.compareAndSet(false, true)) return;
        Context app = ctx.getApplicationContext();
        if (!(app instanceof Application)) return;
        ((Application) app).registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
            @Override
            public void onActivityCreated(Activity activity, Bundle savedInstanceState) {
                sCurrentActivityRef = new WeakReference<>(activity);
            }
            @Override
            public void onActivityStarted(Activity activity) {
                sCurrentActivityRef = new WeakReference<>(activity);
            }
            @Override
            public void onActivityResumed(Activity activity) {
                sCurrentActivityRef = new WeakReference<>(activity);
                VortexGramMonet.checkAndRefreshIfNeeded(activity);
            }
            @Override
            public void onActivityPaused(Activity activity) {}
            @Override
            public void onActivityStopped(Activity activity) {}
            @Override
            public void onActivitySaveInstanceState(Activity activity, Bundle outState) {}
            @Override
            public void onActivityDestroyed(Activity activity) {
                WeakReference<Activity> ref = sCurrentActivityRef;
                if (ref != null && ref.get() == activity) {
                    sCurrentActivityRef = null;
                }
            }
        });
    }

    private static Activity getCurrentActivity() {
        WeakReference<Activity> ref = sCurrentActivityRef;
        Activity act = ref != null ? ref.get() : null;
        if (act == null || act.isFinishing()) return null;
        if (Build.VERSION.SDK_INT >= 17 && act.isDestroyed()) return null;
        return act;
    }

    public static boolean interceptSendMessage(
            final Object helper,
            final Object params,
            final String sendMethodName,
            final String docFieldName,
            final String mediaFieldName) {
        try {
            if (helper == null || params == null) return false;
            VortexGramShareMenu.onBeforeSendParamsActive(params);
            if (sApprovedSendParams.remove(params)) {
                return false;
            }
            long now = android.os.SystemClock.uptimeMillis();
            if (sQuickSaveBypassUntilMs > now
                    && hasMatchingLongField(params, sQuickSaveBypassPeer)) {
                return false;
            }
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx == null || !VortexGramPrefs.isAnySendConfirmEnabled(ctx)) return false;

            long selfUid = resolveClientUserIdFromSendHelper(helper);
            if (selfUid > 0L && hasMatchingLongField(params, selfUid)) {
                synchronized (sSendConfirmLock) {
                    if (sBatchRemaining > 0) {
                        sBatchRemaining--;
                        if (sBatchRemaining <= 0) resetBatchLocked();
                    }
                }
                VortexGramLogManager.d(ctx, "SendConfirm: skip(savedMessages)");
                return false;
            }

            Object doc = readParamField(params, docFieldName, true);
            if (doc == null && mediaFieldName != null && !mediaFieldName.isEmpty()) {
                Object media = readParamField(params, mediaFieldName, false);
                if (media != null) {
                    try {
                        Field mediaDocF = media.getClass().getField("document");
                        doc = mediaDocF.get(media);
                    } catch (Throwable ignored) {}
                }
            }
            boolean isPhoto = false;
            boolean isSticker = false;
            boolean isGif = false;
            boolean isVoice = false;
            boolean isVideoNote = false;
            boolean isVideo = false;
            boolean isMediaDoc = (doc != null);

            if (doc == null) {
                Object photo = readPhotoField(params);
                if (photo == null) return false;
                isPhoto = true;
            } else {
                Object attrsObj = null;
                try {
                    attrsObj = doc.getClass().getField("attributes").get(doc);
                } catch (Throwable ignored) {}
                if (attrsObj instanceof java.util.List) {
                    java.util.List<?> attrs = (java.util.List<?>) attrsObj;
                    for (int i = 0; i < attrs.size(); i++) {
                        Object attr = attrs.get(i);
                        if (attr == null) continue;
                        String clsName = attr.getClass().getName();
                        if (clsName.contains("TL_documentAttributeSticker")) {
                            isSticker = true;
                        } else if (clsName.contains("TL_documentAttributeAnimated")) {
                            isGif = true;
                        } else if (clsName.contains("TL_documentAttributeAudio")) {
                            try {
                                if (attr.getClass().getField("voice").getBoolean(attr)) {
                                    isVoice = true;
                                }
                            } catch (Throwable ignored) {}
                        } else if (clsName.contains("TL_documentAttributeVideo")) {
                            try {
                                if (attr.getClass().getField("round_message").getBoolean(attr)) {
                                    isVideoNote = true;
                                } else {
                                    isVideo = true;
                                }
                            } catch (Throwable ignored) {
                                isVideo = true;
                            }
                        }
                    }
                }
            }

            final boolean isGalleryMedia = isPhoto || isVideo || (isMediaDoc && !isSticker && !isGif && !isVoice && !isVideoNote);

            Method targetMethod = sSendMessageMethod;
            if (targetMethod == null || targetMethod.getDeclaringClass() != helper.getClass()) {
                targetMethod = helper.getClass().getDeclaredMethod(sendMethodName, params.getClass());
                targetMethod.setAccessible(true);
                sSendMessageMethod = targetMethod;
            }
            final Method invokeSend = targetMethod;

            final boolean confirmPhoto = VortexGramPrefs.isConfirmSendPhoto(ctx);
            String matchedKind = null;
            String matchedMsgKey = null;
            if (isPhoto && confirmPhoto) {
                matchedKind = "photo";
                matchedMsgKey = "confirm_send_photo_msg";
            } else if (isSticker && VortexGramPrefs.isConfirmSendSticker(ctx)) {
                matchedKind = "sticker";
                matchedMsgKey = "confirm_send_sticker_msg";
            } else if (isVideoNote && VortexGramPrefs.isConfirmSendVideoNote(ctx)) {
                matchedKind = "video_note";
                matchedMsgKey = "confirm_send_video_note_msg";
            } else if (isVoice && VortexGramPrefs.isConfirmSendVoice(ctx)) {
                matchedKind = "voice";
                matchedMsgKey = "confirm_send_voice_msg";
            } else if (isGif && VortexGramPrefs.isConfirmSendGif(ctx)) {
                matchedKind = "gif";
                matchedMsgKey = "confirm_send_gif_msg";
            }

            final Activity act = getCurrentActivity();
            int initialDisplayCount = 1;
            int updatedQueuedCount = 0;
            boolean queuedToExistingDialog = false;

            synchronized (sSendConfirmLock) {
                // Expire stale batch state when no dialog is currently open
                if (!sSendConfirmDialogOpen && sBatchCreatedMs > 0L && (now - sBatchCreatedMs) > SEND_BATCH_TTL_MS) {
                    resetBatchLocked();
                }

                // 1. Active batch already approved or cancelled: apply same decision in strict native order
                if (isGalleryMedia && sBatchRemaining > 0 && sBatchDecision != 0 && now <= sBatchDecisionUntilMs) {
                    int decision = sBatchDecision;
                    sBatchRemaining--;
                    if (sBatchRemaining <= 0) {
                        resetBatchLocked();
                    }
                    return (decision < 0); // approved -> false (send immediately), cancelled -> true (drop)
                }

                // 2. Confirmation dialog already open: coalesce subsequent items in strict FIFO order
                //    (also holds videos/media from the same album so final=true never overtakes photos!)
                if (sSendConfirmDialogOpen && (matchedKind != null || (isGalleryMedia && (confirmPhoto || sBatchRemaining > 0)))) {
                    String qKind = matchedKind != null ? matchedKind : (isVideo ? "video" : "media");
                    sPendingSendQueue.add(new PendingSendItem(helper, params, invokeSend, qKind));
                    if (isGalleryMedia && sBatchRemaining > 0) {
                        sBatchRemaining--;
                    }
                    if (sBatchTotal <= 1 && sPendingSendQueue.size() > 1) {
                        updatedQueuedCount = sPendingSendQueue.size();
                    }
                    queuedToExistingDialog = true;
                } else {
                    // 3. No dialog open yet: check if this item starts a confirmation
                    if (matchedKind == null) {
                        // Mixed photo+video batch where a video finishes compression before the first photo:
                        // hold it behind the same single batch dialog so album ordering stays intact.
                        if (isGalleryMedia && confirmPhoto && sBatchHasPhoto && sBatchRemaining > 1) {
                            matchedKind = "media_batch";
                            matchedMsgKey = "confirm_send_photo_msg";
                        } else {
                            if (isGalleryMedia && sBatchRemaining > 0) {
                                sBatchRemaining--;
                                if (sBatchRemaining <= 0) resetBatchLocked();
                            }
                            return false;
                        }
                    }

                    if (act == null) {
                        if (isGalleryMedia && sBatchRemaining > 0) {
                            sBatchRemaining--;
                            if (sBatchRemaining <= 0) resetBatchLocked();
                        }
                        return false;
                    }

                    sSendConfirmDialogOpen = true;
                    sPendingSendQueue.clear();
                    sPendingSendQueue.add(new PendingSendItem(helper, params, invokeSend, matchedKind));
                    if (isGalleryMedia && sBatchRemaining > 0) {
                        sBatchRemaining--;
                    }
                    if (isGalleryMedia && sBatchTotal > 1) {
                        initialDisplayCount = sBatchTotal;
                    }
                }
            }

            if (queuedToExistingDialog) {
                if (updatedQueuedCount > 0 && act != null) {
                    final int countForUi = updatedQueuedCount;
                    act.runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            try {
                                AlertDialog dlg;
                                synchronized (sSendConfirmLock) {
                                    dlg = sActiveConfirmDialog;
                                }
                                if (dlg != null && dlg.isShowing()) {
                                    dlg.setMessage(VortexGramLocales.t(act, "confirm_send_media_batch_msg")
                                        .replace("%d", String.valueOf(countForUi)));
                                }
                            } catch (Throwable ignored) {}
                        }
                    });
                }
                return true;
            }

            final String kind = initialDisplayCount > 1 ? "media_batch" : matchedKind;
            final String title = VortexGramLocales.t(act, "confirm_send_title");
            final String message = initialDisplayCount > 1
                ? VortexGramLocales.t(act, "confirm_send_media_batch_msg").replace("%d", String.valueOf(initialDisplayCount))
                : VortexGramLocales.t(act, matchedMsgKey);
            final String btnSend = VortexGramLocales.t(act, "btn_send");
            final String btnCancel = VortexGramLocales.t(act, "btn_cancel");
            final AtomicBoolean decisionHandled = new AtomicBoolean(false);

            final Runnable cancelAction = new Runnable() {
                @Override
                public void run() {
                    if (!decisionHandled.compareAndSet(false, true)) return;
                    int dropped;
                    int remaining;
                    synchronized (sSendConfirmLock) {
                        dropped = sPendingSendQueue.size();
                        sPendingSendQueue.clear();
                        sSendConfirmDialogOpen = false;
                        sActiveConfirmDialog = null;
                        remaining = sBatchRemaining;
                        if (sBatchRemaining > 0) {
                            sBatchDecision = -1;
                            sBatchDecisionUntilMs = android.os.SystemClock.uptimeMillis() + SEND_BATCH_TTL_MS;
                        } else {
                            resetBatchLocked();
                        }
                    }
                    VortexGramLogManager.d(act, "SendConfirm: cancelled " + kind
                        + " (dropped=" + dropped + ", remaining=" + remaining + ")");
                }
            };

            act.runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    if (act.isFinishing() || (Build.VERSION.SDK_INT >= 17 && act.isDestroyed())) {
                        ArrayList<PendingSendItem> fallbackItems;
                        synchronized (sSendConfirmLock) {
                            fallbackItems = new ArrayList<PendingSendItem>(sPendingSendQueue);
                            sPendingSendQueue.clear();
                            sSendConfirmDialogOpen = false;
                            sActiveConfirmDialog = null;
                            if (sBatchRemaining > 0) {
                                sBatchDecision = 1;
                                sBatchDecisionUntilMs = android.os.SystemClock.uptimeMillis() + SEND_BATCH_TTL_MS;
                            } else {
                                resetBatchLocked();
                            }
                        }
                        dispatchQueuedItemsFifo(act, fallbackItems);
                        return;
                    }
                    try {
                        boolean dark = isTelegramThemeDark(act);
                        int themeRes = dark
                            ? android.R.style.Theme_DeviceDefault_Dialog_Alert
                            : android.R.style.Theme_DeviceDefault_Light_Dialog_Alert;
                        AlertDialog dlg = new AlertDialog.Builder(act, themeRes)
                            .setTitle(title)
                            .setMessage(message)
                            .setPositiveButton(btnSend, new android.content.DialogInterface.OnClickListener() {
                                @Override
                                public void onClick(android.content.DialogInterface dialog, int which) {
                                    if (!decisionHandled.compareAndSet(false, true)) return;
                                    ArrayList<PendingSendItem> toSend;
                                    int remaining;
                                    synchronized (sSendConfirmLock) {
                                        toSend = new ArrayList<PendingSendItem>(sPendingSendQueue);
                                        sPendingSendQueue.clear();
                                        sSendConfirmDialogOpen = false;
                                        sActiveConfirmDialog = null;
                                        remaining = sBatchRemaining;
                                        if (sBatchRemaining > 0) {
                                            sBatchDecision = 1;
                                            sBatchDecisionUntilMs = android.os.SystemClock.uptimeMillis() + SEND_BATCH_TTL_MS;
                                        } else {
                                            resetBatchLocked();
                                        }
                                    }
                                    VortexGramLogManager.d(act, "SendConfirm: confirmed " + kind
                                        + " (queued=" + toSend.size() + ", remaining=" + remaining + ")");
                                    dispatchQueuedItemsFifo(act, toSend);
                                }
                            })
                            .setNegativeButton(btnCancel, new android.content.DialogInterface.OnClickListener() {
                                @Override
                                public void onClick(android.content.DialogInterface dialog, int which) {
                                    cancelAction.run();
                                }
                            })
                            .setOnCancelListener(new android.content.DialogInterface.OnCancelListener() {
                                @Override
                                public void onCancel(android.content.DialogInterface dialog) {
                                    cancelAction.run();
                                }
                            })
                            .setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
                                @Override
                                public void onDismiss(android.content.DialogInterface dialog) {
                                    cancelAction.run();
                                }
                            })
                            .setCancelable(true)
                            .create();
                        synchronized (sSendConfirmLock) {
                            sActiveConfirmDialog = dlg;
                            if (sBatchTotal <= 1 && sPendingSendQueue.size() > 1) {
                                dlg.setMessage(VortexGramLocales.t(act, "confirm_send_media_batch_msg")
                                    .replace("%d", String.valueOf(sPendingSendQueue.size())));
                            }
                        }
                        dlg.show();
                    } catch (Throwable t) {
                        VortexGramLogManager.e(act, "SendConfirm: dialog failed, sending directly", t);
                        ArrayList<PendingSendItem> fallbackItems;
                        synchronized (sSendConfirmLock) {
                            fallbackItems = new ArrayList<PendingSendItem>(sPendingSendQueue);
                            sPendingSendQueue.clear();
                            sSendConfirmDialogOpen = false;
                            sActiveConfirmDialog = null;
                            if (sBatchRemaining > 0) {
                                sBatchDecision = 1;
                                sBatchDecisionUntilMs = android.os.SystemClock.uptimeMillis() + SEND_BATCH_TTL_MS;
                            } else {
                                resetBatchLocked();
                            }
                        }
                        dispatchQueuedItemsFifo(act, fallbackItems);
                    }
                }
            });
            return true;
        } catch (Throwable t) {
            VortexGramLogManager.e(VortexGramPrefs.getAppContext(), "interceptSendMessage failed", t);
            return false;
        }
    }

    private static Object readParamField(Object params, String fieldName, boolean isDoc) {
        if (fieldName == null || fieldName.isEmpty()) return null;
        try {
            Field f = isDoc ? sSendDocField : sSendMediaField;
            if (f == null || f.getDeclaringClass() != params.getClass()) {
                f = params.getClass().getDeclaredField(fieldName);
                f.setAccessible(true);
                if (isDoc) sSendDocField = f; else sSendMediaField = f;
            }
            return f.get(params);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static volatile Field sSendPhotoField;
    private static volatile boolean sSendPhotoFieldChecked = false;
    private static volatile Field sQuickShareByteField;
    private static volatile Field sQuickShareMsgOwnerField;
    private static volatile Field sQuickShareMsgIdField;
    private static volatile boolean sQuickShareFilterFieldsInit;
    private static volatile Field sQuickShareMsgPostField;
    private static volatile Field sQuickShareMsgFwdField;
    private static volatile Field sQuickShareMsgMediaField;
    private static volatile Field sQuickShareMsgEntitiesField;
    private static volatile Field sQuickShareMsgTextField;
    private static volatile Field sQuickShareMediaDocField;
    private static volatile Field sQuickShareDocAttrsField;
    private static volatile Field sQuickShareDocMimeField;
    private static final AtomicBoolean sQuickShareLogged = new AtomicBoolean(false);

    private static Object readPhotoField(Object params) {
        if (params == null) return null;
        try {
            Field f = sSendPhotoField;
            if (f == null && !sSendPhotoFieldChecked) {
                for (Field cand : params.getClass().getDeclaredFields()) {
                    if (cand.getType().getName().endsWith("TLRPC$TL_photo")) {
                        cand.setAccessible(true);
                        f = cand;
                        sSendPhotoField = cand;
                        break;
                    }
                }
                sSendPhotoFieldChecked = true;
            }
            if (f != null && f.getDeclaringClass() == params.getClass()) {
                return f.get(params);
            }
        } catch (Throwable ignored) {}
        return null;
    }

    /**
     * Tri-state resolver for MessageObject.needDrawShareButton():
     * -1 = feature disabled / service message (fall through to stock Telegram)
     *  0 = force hide (filtered out as short low-value message in DM/group)
     *  1 = force show (passed smart filter)
     */
    public static int resolveNeedDrawShareButton(Object msgObj) {
        if (msgObj == null) return -1;
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx == null || !VortexGramPrefs.isQuickShareButtonEnabled(ctx)) return -1;
            Field ownerF = sQuickShareMsgOwnerField;
            if (ownerF == null || ownerF.getDeclaringClass() != msgObj.getClass()) {
                for (Field cand : msgObj.getClass().getDeclaredFields()) {
                    if (cand.getType().getName().endsWith("TLRPC$Message")) {
                        cand.setAccessible(true);
                        ownerF = cand;
                        sQuickShareMsgOwnerField = cand;
                        break;
                    }
                }
            }
            if (ownerF == null) return -1;
            Object owner = ownerF.get(msgObj);
            if (owner == null) return -1;
            if (owner.getClass().getName().contains("TL_messageService")) return -1;
            Field idF = sQuickShareMsgIdField;
            if (idF == null) {
                idF = owner.getClass().getField("id");
                sQuickShareMsgIdField = idF;
            }
            if (idF.getInt(owner) <= 0) return -1;
            return shouldPassSmartActionFilter(owner) ? 1 : 0;
        } catch (Throwable ignored) {
            return -1;
        }
    }

    private static boolean shouldPassSmartActionFilter(Object owner) {
        try {
            if (!sQuickShareFilterFieldsInit) {
                Class<?> cls = owner.getClass();
                try { sQuickShareMsgPostField = cls.getField("post"); } catch (Throwable ignored) {}
                try { sQuickShareMsgFwdField = cls.getField("fwd_from"); } catch (Throwable ignored) {}
                try { sQuickShareMsgMediaField = cls.getField("media"); } catch (Throwable ignored) {}
                try { sQuickShareMsgEntitiesField = cls.getField("entities"); } catch (Throwable ignored) {}
                try { sQuickShareMsgTextField = cls.getField("message"); } catch (Throwable ignored) {}
                sQuickShareFilterFieldsInit = true;
            }
            // 1. Channel posts: always show
            if (sQuickShareMsgPostField != null && sQuickShareMsgPostField.getBoolean(owner)) {
                return true;
            }
            // 2. Forwarded messages: always show
            if (sQuickShareMsgFwdField != null && sQuickShareMsgFwdField.get(owner) != null) {
                return true;
            }
            // 3. Media messages: show for all useful media, hide for stickers & dice in DMs/groups
            Object media = (sQuickShareMsgMediaField != null) ? sQuickShareMsgMediaField.get(owner) : null;
            if (media != null) {
                String mediaName = media.getClass().getName();
                if (!mediaName.endsWith("TL_messageMediaEmpty")) {
                    if (mediaName.contains("TL_messageMediaDice")) {
                        return false;
                    }
                    if (mediaName.contains("TL_messageMediaDocument")) {
                        if (isStickerMediaDocument(media)) {
                            return false;
                        }
                    }
                    return true;
                }
            }
            // 4. Valuable entities (links, code, quotes, mentions, hashtags, commands, email, phone)
            Object entitiesObj = (sQuickShareMsgEntitiesField != null) ? sQuickShareMsgEntitiesField.get(owner) : null;
            if (entitiesObj instanceof java.util.List) {
                java.util.List<?> list = (java.util.List<?>) entitiesObj;
                for (int i = 0, n = list.size(); i < n; i++) {
                    Object ent = list.get(i);
                    if (ent == null) continue;
                    String en = ent.getClass().getName();
                    if (en.contains("EntityUrl")
                            || en.contains("EntityTextUrl")
                            || en.contains("EntityCode")
                            || en.contains("EntityPre")
                            || en.contains("EntityBlockquote")
                            || en.contains("EntityEmail")
                            || en.contains("EntityPhone")
                            || en.contains("EntityMention")
                            || en.contains("EntityHashtag")
                            || en.contains("EntityBotCommand")
                            || en.contains("EntityCashtag")) {
                        return true;
                    }
                }
            }
            // 5. Plain text evaluation (zero-allocation, Unicode-aware for all major scripts incl. CJK/Thai/Arabic/Cyrillic/Latin)
            Object textObj = (sQuickShareMsgTextField != null) ? sQuickShareMsgTextField.get(owner) : null;
            if (!(textObj instanceof String)) return false;
            String text = (String) textObj;
            int len = text.length();
            int start = 0;
            while (start < len && Character.isWhitespace(text.charAt(start))) start++;
            int end = len;
            while (end > start && Character.isWhitespace(text.charAt(end - 1))) end--;
            if (start >= end) return false;

            int baseCpCount = 0;
            int letterOrDigitCount = 0;
            int hanziCount = 0;
            int kanaHangulCount = 0;
            int seaCount = 0;
            int consecutiveDigits = 0;

            for (int i = start; i < end; ) {
                int cp = text.codePointAt(i);
                i += Character.charCount(cp);
                // Multi-line text (2+ lines): always show
                if (cp == '\n' || cp == '\r') {
                    return true;
                }
                // Skip combining marks (Indic matras, Thai tones, Arabic/Vietnamese diacritics)
                int type = Character.getType(cp);
                if (type == Character.NON_SPACING_MARK || type == Character.COMBINING_SPACING_MARK) {
                    continue;
                }
                baseCpCount++;
                if (Character.isDigit(cp)) {
                    consecutiveDigits++;
                    if (consecutiveDigits >= 2) {
                        return true;
                    }
                } else {
                    consecutiveDigits = 0;
                }
                if (Character.isLetterOrDigit(cp)) {
                    letterOrDigitCount++;
                    if (isHanziCodePoint(cp)) {
                        hanziCount++;
                    } else if (isKanaOrHangulCodePoint(cp)) {
                        kanaHangulCount++;
                    } else if (isSeaScriptCodePoint(cp)) {
                        seaCount++;
                    }
                }
            }

            if (letterOrDigitCount == 0) {
                return false;
            }
            if (hanziCount >= 2) {
                return baseCpCount > 8;
            }
            if (kanaHangulCount >= 2) {
                return baseCpCount > 11;
            }
            if (seaCount >= 2) {
                return baseCpCount > 14;
            }
            return baseCpCount > 22;
        } catch (Throwable ignored) {
            return true;
        }
    }

    private static boolean isStickerMediaDocument(Object media) {
        try {
            Field docF = sQuickShareMediaDocField;
            if (docF == null || docF.getDeclaringClass() != media.getClass()) {
                docF = media.getClass().getField("document");
                sQuickShareMediaDocField = docF;
            }
            Object doc = docF.get(media);
            if (doc == null) return false;
            Field mimeF = sQuickShareDocMimeField;
            if (mimeF == null || mimeF.getDeclaringClass() != doc.getClass()) {
                mimeF = doc.getClass().getField("mime_type");
                sQuickShareDocMimeField = mimeF;
            }
            Object mimeObj = mimeF.get(doc);
            if (mimeObj instanceof String) {
                String mime = (String) mimeObj;
                if ("image/webp".equals(mime) || "application/x-tgsticker".equals(mime)) {
                    return true;
                }
            }
            Field attrsF = sQuickShareDocAttrsField;
            if (attrsF == null || attrsF.getDeclaringClass() != doc.getClass()) {
                attrsF = doc.getClass().getField("attributes");
                sQuickShareDocAttrsField = attrsF;
            }
            Object attrsObj = attrsF.get(doc);
            if (attrsObj instanceof java.util.List) {
                java.util.List<?> attrs = (java.util.List<?>) attrsObj;
                for (int i = 0, n = attrs.size(); i < n; i++) {
                    Object a = attrs.get(i);
                    if (a != null && a.getClass().getName().contains("TL_documentAttributeSticker")) {
                        return true;
                    }
                }
            }
        } catch (Throwable ignored) {}
        return false;
    }

    private static boolean isHanziCodePoint(int cp) {
        return (cp >= 0x4E00 && cp <= 0x9FFF)       // CJK Unified Ideographs
            || (cp >= 0x3400 && cp <= 0x4DBF);      // CJK Extension A
    }

    private static boolean isKanaOrHangulCodePoint(int cp) {
        return (cp >= 0x3040 && cp <= 0x30FF)       // Hiragana & Katakana
            || (cp >= 0xAC00 && cp <= 0xD7AF)       // Hangul Syllables
            || (cp >= 0x1100 && cp <= 0x11FF)       // Hangul Jamo
            || (cp >= 0x3130 && cp <= 0x318F);      // Hangul Compatibility Jamo
    }

    private static boolean isSeaScriptCodePoint(int cp) {
        return (cp >= 0x0E00 && cp <= 0x0EFF)       // Thai & Lao
            || (cp >= 0x1780 && cp <= 0x17FF)       // Khmer
            || (cp >= 0x1000 && cp <= 0x109F);      // Myanmar
    }

    public static int adjustReplyMaxWidthForQuickShare(View cell, int maxWidth) {
        if (cell == null || maxWidth <= 0) return maxWidth;
        try {
            Context ctx = cell.getContext();
            if (ctx == null) ctx = VortexGramPrefs.getAppContext();
            if (ctx == null) return maxWidth;
            if (!VortexGramPrefs.isQuickShareButtonEnabled(ctx) && !VortexGramPrefs.isQuickSaveButtonEnabled(ctx)) {
                return maxWidth;
            }
            if (qsDrawShareFieldName == null || qsDrawShareFieldName.isEmpty()) return maxWidth;
            Field f = sQuickShareByteField;
            if (f == null || f.getDeclaringClass() != cell.getClass()) {
                f = cell.getClass().getDeclaredField(qsDrawShareFieldName);
                f.setAccessible(true);
                sQuickShareByteField = f;
            }
            if (f.getByte(cell) == 0) return maxWidth;
            android.util.DisplayMetrics dm = ctx.getResources().getDisplayMetrics();
            int baseW = cell.getMeasuredWidth() > 0 ? cell.getMeasuredWidth() : dm.widthPixels;
            int minW = Math.round(140f * dm.density);
            int maxAllowed = baseW - Math.round(156f * dm.density);
            if (maxAllowed > minW && maxWidth > maxAllowed) {
                return maxAllowed;
            }
        } catch (Throwable ignored) {}
        return maxWidth;
    }

    public static void maybeEnableQuickShareCell(View cell, Object msgObj) {
        String fieldName = qsDrawShareFieldName;
        if (cell == null || msgObj == null || fieldName == null || fieldName.isEmpty()) return;
        try {
            Context ctx = cell.getContext();
            if (ctx == null || !VortexGramPrefs.isQuickShareButtonEnabled(ctx)) return;
            Field f = sQuickShareByteField;
            if (f == null || f.getDeclaringClass() != cell.getClass()) {
                f = cell.getClass().getDeclaredField(fieldName);
                f.setAccessible(true);
                sQuickShareByteField = f;
            }
            if (isGroupedMessageCell(cell)) return;

            Field ownerF = sQuickShareMsgOwnerField;
            if (ownerF == null || ownerF.getDeclaringClass() != msgObj.getClass()) {
                for (Field cand : msgObj.getClass().getDeclaredFields()) {
                    if (cand.getType().getName().endsWith("TLRPC$Message")) {
                        cand.setAccessible(true);
                        ownerF = cand;
                        sQuickShareMsgOwnerField = cand;
                        break;
                    }
                }
            }
            if (ownerF == null) return;
            Object owner = ownerF.get(msgObj);
            if (owner == null) return;
            String ownerName = owner.getClass().getName();
            if (ownerName.contains("TL_messageService")) return;

            Field idF = sQuickShareMsgIdField;
            if (idF == null) {
                idF = owner.getClass().getField("id");
                sQuickShareMsgIdField = idF;
            }
            if (idF.getInt(owner) <= 0) return;

            if (!shouldPassSmartActionFilter(owner)) {
                if (f.getByte(cell) != 0) {
                    f.setByte(cell, (byte) 0);
                }
                return;
            }

            if (f.getByte(cell) == 0) {
                f.setByte(cell, (byte) 1);
            }
            if (sQuickShareLogged.compareAndSet(false, true)) {
                VortexGramLogManager.i(ctx, "Quick share button hook active");
            }
        } catch (Throwable ignored) {}
    }

    public static Object getSendMessagesHelperInstance(int account) {
        try {
            if (qsSendHelperGetInstMethod != null) {
                return qsSendHelperGetInstMethod.invoke(null, account);
            }
            if (qsSendHelperClassName != null && !qsSendHelperClassName.isEmpty()) {
                Class<?> cls = Class.forName(qsSendHelperClassName);
                for (Method m : cls.getDeclaredMethods()) {
                    if (java.lang.reflect.Modifier.isStatic(m.getModifiers())
                        && m.getParameterTypes().length == 1
                        && m.getParameterTypes()[0] == int.class
                        && m.getReturnType() == cls) {
                        m.setAccessible(true);
                        qsSendHelperGetInstMethod = m;
                        return m.invoke(null, account);
                    }
                }
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private static Method qsFileLoaderGetPathMethod;
    private static Method qsPreparePhotoMethod;
    private static Method qsPrepareDocsMethod;
    private static Method qsSendParamsSendMethod;
    private static Method qsSendParamsOfTextMethod;
    private static Method qsSendParamsOfSimpleMethod;
    private static Method qsSendParamsMasterOfMethod;

    private static Object extractMessageOwner(Object msgObj) {
        if (msgObj == null) return null;
        try {
            if (qsMsgOwnerField == null) {
                for (Field f : msgObj.getClass().getDeclaredFields()) {
                    if (f.getType().getName().endsWith("TLRPC$Message")) {
                        f.setAccessible(true);
                        qsMsgOwnerField = f;
                        break;
                    }
                }
            }
            return qsMsgOwnerField != null ? qsMsgOwnerField.get(msgObj) : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static boolean isAnyMessageNoForwards(Object sendHelper, ArrayList<Object> messages) {
        try {
            Object mc = null;
            Method getChatLong = null;
            for (Object msgObj : messages) {
                Object owner = extractMessageOwner(msgObj);
                if (owner == null) continue;
                try {
                    Field nf = owner.getClass().getField("noforwards");
                    if (nf.getBoolean(owner)) return true;
                } catch (Throwable ignored) {}

                // Also check source chat/channel noforwards flag
                try {
                    Field peerF = owner.getClass().getField("peer_id");
                    Object peer = peerF.get(owner);
                    if (peer != null) {
                        long chatId = 0L;
                        try {
                            long chId = peer.getClass().getField("channel_id").getLong(peer);
                            if (chId != 0L) chatId = chId;
                        } catch (Throwable ignored) {}
                        if (chatId == 0L) {
                            try {
                                long cId = peer.getClass().getField("chat_id").getLong(peer);
                                if (cId != 0L) chatId = cId;
                            } catch (Throwable ignored) {}
                        }
                        if (chatId != 0L) {
                            if (mc == null) {
                                Method gmc = sendHelper.getClass().getMethod("getMessagesController");
                                mc = gmc.invoke(sendHelper);
                            }
                            if (mc != null && getChatLong == null) {
                                for (Method m : mc.getClass().getDeclaredMethods()) {
                                    Class<?>[] pts = m.getParameterTypes();
                                    if (pts.length == 1 && pts[0] == Long.class
                                        && isTlChatClass(m.getReturnType())) {
                                        m.setAccessible(true);
                                        getChatLong = m;
                                        break;
                                    }
                                }
                            }
                            if (mc != null && getChatLong != null) {
                                Object chat = getChatLong.invoke(mc, Long.valueOf(chatId));
                                if (chat != null) {
                                    Field cnf = chat.getClass().getField("noforwards");
                                    if (cnf.getBoolean(chat)) return true;
                                }
                            }
                        }
                    }
                } catch (Throwable ignored) {}
            }
        } catch (Throwable ignored) {}
        return false;
    }

    private static volatile Method sSendConfirmGetUserCfgMethod;

    private static long resolveClientUserIdFromSendHelper(Object sendHelper) {
        if (sendHelper == null) return 0L;
        try {
            Method getUserCfg = sSendConfirmGetUserCfgMethod;
            if (getUserCfg == null) {
                getUserCfg = sendHelper.getClass().getMethod("getUserConfig");
                sSendConfirmGetUserCfgMethod = getUserCfg;
            }
            Object userCfg = getUserCfg.invoke(sendHelper);
            if (userCfg == null) return 0L;
            if (qsUserCfgGetIdMethod == null && qsUserConfigGetIdName != null) {
                try {
                    qsUserCfgGetIdMethod = userCfg.getClass().getDeclaredMethod(qsUserConfigGetIdName);
                    qsUserCfgGetIdMethod.setAccessible(true);
                } catch (Throwable ignored) {}
            }
            if (qsUserCfgGetIdMethod != null) {
                Object res = qsUserCfgGetIdMethod.invoke(userCfg);
                if (res instanceof Long && ((Long) res) > 0L) return (Long) res;
            }
            // Fallback: scan TLRPC$User field on UserConfig and read its id
            for (Field f : userCfg.getClass().getDeclaredFields()) {
                if (isTlUserClass(f.getType())) {
                    f.setAccessible(true);
                    Object u = f.get(userCfg);
                    if (u != null) {
                        Field idF = u.getClass().getField("id");
                        long uid = idF.getLong(u);
                        if (uid > 0L) return uid;
                    }
                }
            }
        } catch (Throwable ignored) {}
        return 0L;
    }

    private static boolean hasMatchingLongField(Object obj, long target) {
        if (obj == null || target == 0L) return false;
        try {
            for (Field f : obj.getClass().getDeclaredFields()) {
                if (f.getType() == long.class && !java.lang.reflect.Modifier.isStatic(f.getModifiers())) {
                    f.setAccessible(true);
                    if (f.getLong(obj) == target) return true;
                }
            }
        } catch (Throwable ignored) {}
        return false;
    }

    private static boolean sendTextChunked(Object sendHelper, String text, ArrayList<Object> entities, long peer) {
        if (text == null || text.isEmpty()) return false;
        final int maxChunk = 4096;
        if (text.length() <= maxChunk) {
            return invokeSendTextToPeer(sendHelper, text, entities, peer);
        }
        boolean anySent = false;
        int offset = 0;
        int len = text.length();
        while (offset < len) {
            int end = Math.min(offset + maxChunk, len);
            if (end < len) {
                int nl = text.lastIndexOf('\n', end);
                if (nl > offset + 2048) {
                    end = nl + 1;
                } else {
                    int sp = text.lastIndexOf(' ', end);
                    if (sp > offset + 2048) end = sp + 1;
                }
            }
            String chunk = text.substring(offset, end);
            if (!chunk.isEmpty() && invokeSendTextToPeer(sendHelper, chunk, null, peer)) {
                anySent = true;
            }
            offset = end;
        }
        return anySent;
    }

    @SuppressWarnings("unchecked")
    /**
     * Sends messages with an on-the-fly edited text/caption from Extended Share Menu.
     * Uses Telegram's native SendMessageParams with existing server-side TLRPC$TL_photo /
     * TLRPC$TL_document references first (instant, zero re-upload, works even for uncached
     * videos/media), falling back to local cached files only if needed.
     * Returns true if fully handled (original forwardMessages should be skipped),
     * or false if unsupported media requires native forwardMessages fallback.
     */
    public static boolean sendEditedMessages(
        Object sendHelper,
        ArrayList<?> messages,
        long peer,
        String editedText,
        ArrayList<Object> editedEntities,
        boolean includeCaption,
        boolean grouped
    ) {
        if (sendHelper == null || messages == null || messages.isEmpty()) return false;
        String finalText = (includeCaption && editedText != null) ? editedText : "";
        ArrayList<Object> finalEntities = (includeCaption && editedEntities != null && !editedEntities.isEmpty())
            ? editedEntities : null;
        Context logCtx = VortexGramPrefs.getAppContext();
        // Suppress SendConfirm dialog for edited forwards already confirmed in ShareAlert
        sQuickSaveBypassPeer = peer;
        sQuickSaveBypassUntilMs = android.os.SystemClock.uptimeMillis() + 8000L;
        try {
            Method getAccInst = sendHelper.getClass().getMethod("getAccountInstance");
            Object accInst = getAccInst.invoke(sendHelper);
            Method getFileLoader = sendHelper.getClass().getMethod("getFileLoader");
            Object fileLoader = getFileLoader.invoke(sendHelper);

            if (qsFileLoaderGetPathMethod == null && fileLoader != null) {
                for (Method m : fileLoader.getClass().getDeclaredMethods()) {
                    Class<?>[] pts = m.getParameterTypes();
                    if (java.lang.reflect.Modifier.isStatic(m.getModifiers())
                        && pts.length == 1
                        && pts[0].getName().endsWith("TLRPC$Message")
                        && m.getReturnType() == java.io.File.class) {
                        m.setAccessible(true);
                        qsFileLoaderGetPathMethod = m;
                        break;
                    }
                }
            }

            ArrayList<Object> mediaMsgObjs = new ArrayList<>();
            ArrayList<Object> mediaOwners = new ArrayList<>();
            ArrayList<Object> mediaPhotos = new ArrayList<>();
            ArrayList<Object> mediaDocs = new ArrayList<>();
            ArrayList<Boolean> mediaIsPhoto = new ArrayList<>();
            ArrayList<String> mediaMimes = new ArrayList<>();
            ArrayList<Long> mediaGroupIds = new ArrayList<>();

            for (Object msgObj : messages) {
                Object owner = extractMessageOwner(msgObj);
                if (owner == null) continue;
                Object media = null;
                try { media = owner.getClass().getField("media").get(owner); } catch (Throwable ignored) {}
                if (media != null) {
                    String mName = media.getClass().getSimpleName();
                    if (!mName.contains("Empty") && !mName.contains("WebPage")) {
                        boolean isPhoto = mName.contains("Photo");
                        Object tlPhoto = null;
                        Object tlDoc = null;
                        String mime = null;
                        long srcGroupId = 0L;
                        if (isPhoto) {
                            try { tlPhoto = media.getClass().getField("photo").get(media); } catch (Throwable ignored) {}
                        }
                        try {
                            tlDoc = media.getClass().getField("document").get(media);
                            if (tlDoc != null) {
                                mime = (String) tlDoc.getClass().getField("mime_type").get(tlDoc);
                            }
                        } catch (Throwable ignored) {}
                        try { srcGroupId = owner.getClass().getField("grouped_id").getLong(owner); } catch (Throwable ignored) {}
                        mediaMsgObjs.add(msgObj);
                        mediaOwners.add(owner);
                        mediaPhotos.add(tlPhoto);
                        mediaDocs.add(tlDoc);
                        mediaIsPhoto.add(isPhoto);
                        mediaMimes.add(mime);
                        mediaGroupIds.add(Long.valueOf(srcGroupId));
                    }
                }
            }

            if (mediaOwners.isEmpty()) {
                if (!finalText.isEmpty()) {
                    sendTextChunked(sendHelper, finalText, finalEntities, peer);
                }
                if (logCtx != null) {
                    VortexGramLogManager.d(logCtx, "sendEditedMessages: textOnly len=" + finalText.length());
                }
                return true;
            }

            // Precompute album groupId + final flags for contiguous direct-media runs sharing srcGroupId != 0
            int n = mediaOwners.size();
            long[] assignedGroupIds = new long[n];
            boolean[] isGroupFinal = new boolean[n];
            int groupedAlbums = 0;
            if (grouped && n > 1) {
                java.security.SecureRandom rng = new java.security.SecureRandom();
                int idx = 0;
                while (idx < n) {
                    long srcGid = mediaGroupIds.get(idx).longValue();
                    boolean hasDirect = mediaPhotos.get(idx) != null || mediaDocs.get(idx) != null;
                    if (srcGid != 0L && hasDirect) {
                        int runEnd = idx + 1;
                        while (runEnd < n
                            && (runEnd - idx) < 10
                            && mediaGroupIds.get(runEnd).longValue() == srcGid
                            && (mediaPhotos.get(runEnd) != null || mediaDocs.get(runEnd) != null)) {
                            runEnd++;
                        }
                        if (runEnd - idx >= 2) {
                            long newGid = Math.abs(rng.nextLong());
                            if (newGid == 0L) newGid = 1L;
                            for (int k = idx; k < runEnd; k++) {
                                assignedGroupIds[k] = newGid;
                            }
                            isGroupFinal[runEnd - 1] = true;
                            groupedAlbums++;
                        }
                        idx = runEnd;
                    } else {
                        idx++;
                    }
                }
            }

            boolean splitLongCaption = finalText.length() > 1024;
            boolean captionAttached = false;
            int sentDirect = 0;
            int sentLocal = 0;

            for (int i = 0; i < n; i++) {
                String cap = (!captionAttached && !splitLongCaption && !finalText.isEmpty()) ? finalText : null;
                ArrayList<Object> capEntities = (cap != null) ? finalEntities : null;
                boolean sent = false;

                // Path A: Direct server-side TLRPC$TL_photo / TLRPC$TL_document via SendMessageParams
                Object tlPhoto = mediaPhotos.get(i);
                Object tlDoc = mediaDocs.get(i);
                if (tlPhoto != null || tlDoc != null) {
                    java.util.HashMap<String, String> paramsMap = null;
                    if (assignedGroupIds[i] != 0L) {
                        paramsMap = new java.util.HashMap<>();
                        paramsMap.put("groupId", String.valueOf(assignedGroupIds[i]));
                        if (isGroupFinal[i]) {
                            paramsMap.put("final", "1");
                        }
                    }
                    sent = invokeSendExistingMediaToPeer(
                        sendHelper, tlPhoto, tlDoc, cap, capEntities, paramsMap, peer, mediaMsgObjs.get(i)
                    );
                    if (sent) sentDirect++;
                }

                // Path B: Fallback to locally cached file if server-side reference was unavailable
                if (!sent && accInst != null && qsFileLoaderGetPathMethod != null) {
                    java.io.File localFile = (java.io.File) qsFileLoaderGetPathMethod.invoke(null, mediaOwners.get(i));
                    if (localFile != null && localFile.exists() && localFile.length() > 0L) {
                        String path = localFile.getAbsolutePath();
                        if (mediaIsPhoto.get(i)) {
                            sent = invokePrepareSendingPhoto(sendHelper.getClass(), accInst, path, peer, cap, capEntities);
                        }
                        if (!sent) {
                            sent = invokePrepareSendingDocuments(sendHelper.getClass(), accInst, path, cap, mediaMimes.get(i), peer);
                        }
                        if (sent) sentLocal++;
                    }
                }

                if (sent && cap != null) {
                    captionAttached = true;
                }
            }

            if (sentDirect + sentLocal == 0) {
                // Unsupported media (e.g. poll/location/contact): let native forwardMessages carry it
                // with hideCaption=true, and follow up with our edited text.
                if (!finalText.isEmpty()) {
                    final Object shFinal = sendHelper;
                    final String txtFinal = finalText;
                    final ArrayList<Object> entFinal = finalEntities;
                    final long peerFinal = peer;
                    new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(
                        () -> sendTextChunked(shFinal, txtFinal, entFinal, peerFinal),
                        250L
                    );
                }
                if (logCtx != null) {
                    VortexGramLogManager.d(logCtx, "sendEditedMessages: fallback-forward count=" + n);
                }
                return false;
            }

            if (!finalText.isEmpty() && (!captionAttached || splitLongCaption)) {
                sendTextChunked(sendHelper, finalText, finalEntities, peer);
            }
            if (logCtx != null) {
                VortexGramLogManager.d(
                    logCtx,
                    "sendEditedMessages: direct=" + sentDirect + " local=" + sentLocal
                        + " albums=" + groupedAlbums
                        + " capLen=" + finalText.length()
                        + " ent=" + (finalEntities != null ? finalEntities.size() : 0)
                        + " attached=" + captionAttached
                );
            }
            return true;
        } catch (Throwable t) {
            if (logCtx != null) {
                VortexGramLogManager.w(logCtx, "sendEditedMessages error: " + t.getMessage());
            }
            return false;
        }
    }

    /**
     * Checks whether any message (or its source chat/channel) has the noforwards restriction.
     * If unrestricted, returns -1 so callers can use native forwardMessages.
     * If restricted, sends a local copy via SendMessagesHelper and returns the count sent (>= 0).
     */
    public static int trySendLocalCopyForNoForwards(Context ctx, int account, ArrayList<Object> messages, long targetDialogId) {
        if (ctx == null || messages == null || messages.isEmpty() || targetDialogId == 0L) return -1;
        try {
            Object helper = getSendMessagesHelperInstance(account);
            if (helper == null) return -1;
            if (!isAnyMessageNoForwards(helper, messages)) {
                return -1;
            }
            return performNoForwardsQuickSave(ctx, helper, messages, targetDialogId);
        } catch (Throwable t) {
            VortexGramLogManager.w(ctx, "trySendLocalCopyForNoForwards error: " + t.getMessage());
            return -1;
        }
    }

    private static int performNoForwardsQuickSave(Context ctx, Object sendHelper, ArrayList<Object> messages, long myUid) {
        int saved = 0;
        sQuickSaveBypassPeer = myUid;
        sQuickSaveBypassUntilMs = android.os.SystemClock.uptimeMillis() + 8000L;
        try {
            Method getAccInst = sendHelper.getClass().getMethod("getAccountInstance");
            Object accInst = getAccInst.invoke(sendHelper);
            Method getFileLoader = sendHelper.getClass().getMethod("getFileLoader");
            Object fileLoader = getFileLoader.invoke(sendHelper);

            if (qsFileLoaderGetPathMethod == null && fileLoader != null) {
                for (Method m : fileLoader.getClass().getDeclaredMethods()) {
                    Class<?>[] pts = m.getParameterTypes();
                    if (java.lang.reflect.Modifier.isStatic(m.getModifiers())
                        && pts.length == 1
                        && pts[0].getName().endsWith("TLRPC$Message")
                        && m.getReturnType() == java.io.File.class) {
                        m.setAccessible(true);
                        qsFileLoaderGetPathMethod = m;
                        break;
                    }
                }
            }

            for (Object msgObj : messages) {
                Object owner = extractMessageOwner(msgObj);
                if (owner == null) continue;

                String text = null;
                ArrayList<Object> entities = null;
                Object media = null;
                try { text = (String) owner.getClass().getField("message").get(owner); } catch (Throwable ignored) {}
                try { entities = (ArrayList<Object>) owner.getClass().getField("entities").get(owner); } catch (Throwable ignored) {}
                try { media = owner.getClass().getField("media").get(owner); } catch (Throwable ignored) {}

                boolean hasRealMedia = false;
                boolean isPhoto = false;
                String mime = null;
                if (media != null) {
                    String mName = media.getClass().getSimpleName();
                    if (!mName.contains("Empty") && !mName.contains("WebPage")) {
                        hasRealMedia = true;
                        isPhoto = mName.contains("Photo");
                        try {
                            Object doc = media.getClass().getField("document").get(media);
                            if (doc != null) {
                                mime = (String) doc.getClass().getField("mime_type").get(doc);
                            }
                        } catch (Throwable ignored) {}
                    }
                }

                if (hasRealMedia && qsFileLoaderGetPathMethod != null && accInst != null) {
                    java.io.File localFile = (java.io.File) qsFileLoaderGetPathMethod.invoke(null, owner);
                    if (localFile != null && localFile.exists() && localFile.length() > 0L) {
                        String path = localFile.getAbsolutePath();
                        // Telegram server enforces a 1024-char caption limit for non-Premium accounts
                        // (MEDIA_CAPTION_TOO_LONG). Split long captions into media + separate text message.
                        boolean splitLongCaption = text != null && text.length() > 1024;
                        String mediaCaption = splitLongCaption ? null : text;
                        ArrayList<Object> mediaEntities = splitLongCaption ? null : entities;
                        boolean sentMedia = false;
                        if (isPhoto) {
                            sentMedia = invokePrepareSendingPhoto(
                                sendHelper.getClass(), accInst, path, myUid, mediaCaption, mediaEntities
                            );
                        }
                        if (!sentMedia) {
                            sentMedia = invokePrepareSendingDocuments(
                                sendHelper.getClass(), accInst, path, mediaCaption, mime, myUid
                            );
                        }
                        if (sentMedia) {
                            if (splitLongCaption) {
                                sendTextChunked(sendHelper, text, entities, myUid);
                            }
                            saved++;
                            continue;
                        }
                    } else if (text != null && !text.isEmpty()) {
                        if (sendTextChunked(sendHelper, text, entities, myUid)) {
                            saved++;
                        }
                    }
                } else if (text != null && !text.isEmpty()) {
                    if (sendTextChunked(sendHelper, text, entities, myUid)) {
                        saved++;
                    }
                }
            }
        } catch (Throwable t) {
            VortexGramLogManager.w(ctx, "performNoForwardsQuickSave error: " + t.getMessage());
        }
        sQuickSaveBypassPeer = myUid;
        sQuickSaveBypassUntilMs = android.os.SystemClock.uptimeMillis() + 8000L;
        return saved;
    }

    private static boolean invokePrepareSendingPhoto(
        Class<?> helperCls, Object accInst, String path, long peer, String caption, ArrayList<Object> entities
    ) {
        try {
            if (qsPreparePhotoMethod == null) {
                for (Method m : helperCls.getDeclaredMethods()) {
                    if (!java.lang.reflect.Modifier.isStatic(m.getModifiers())) continue;
                    Class<?>[] pts = m.getParameterTypes();
                    if (pts.length >= 18
                        && pts[0].isInstance(accInst)
                        && pts[1] == String.class
                        && pts[2] == String.class
                        && pts[3] == android.net.Uri.class
                        && pts[4] == long.class) {
                        m.setAccessible(true);
                        qsPreparePhotoMethod = m;
                        break;
                    }
                }
            }
            if (qsPreparePhotoMethod == null) return false;
            Class<?>[] pts = qsPreparePhotoMethod.getParameterTypes();
            Object[] args = new Object[pts.length];
            boolean notifySet = false;
            for (int i = 0; i < pts.length; i++) {
                Class<?> pt = pts[i];
                if (i == 0) args[i] = accInst;
                else if (i == 1 || i == 2) args[i] = path;
                else if (i == 4) args[i] = Long.valueOf(peer);
                else if (pt == CharSequence.class) args[i] = caption;
                else if (pt == ArrayList.class) {
                    args[i] = null;
                } else if (pt == boolean.class) {
                    if (!notifySet) {
                        args[i] = Boolean.TRUE;
                        notifySet = true;
                    } else {
                        args[i] = Boolean.FALSE;
                    }
                } else if (pt == int.class) args[i] = Integer.valueOf(0);
                else if (pt == long.class) args[i] = Long.valueOf(0L);
            }
            qsPreparePhotoMethod.invoke(null, args);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean invokePrepareSendingDocuments(
        Class<?> helperCls, Object accInst, String path, String caption, String mime, long peer
    ) {
        try {
            if (qsPrepareDocsMethod == null) {
                for (Method m : helperCls.getDeclaredMethods()) {
                    if (!java.lang.reflect.Modifier.isStatic(m.getModifiers())) continue;
                    Class<?>[] pts = m.getParameterTypes();
                    if (pts.length == 11
                        && pts[0].isInstance(accInst)
                        && pts[1] == ArrayList.class
                        && pts[2] == ArrayList.class
                        && pts[3] == ArrayList.class
                        && pts[4] == CharSequence.class
                        && pts[5] == String.class
                        && pts[6] == long.class) {
                        m.setAccessible(true);
                        qsPrepareDocsMethod = m;
                        break;
                    }
                }
            }
            if (qsPrepareDocsMethod == null) return false;
            ArrayList<String> paths = new ArrayList<>();
            paths.add(path);
            ArrayList<String> origPaths = new ArrayList<>();
            origPaths.add(path);
            qsPrepareDocsMethod.invoke(
                null,
                accInst,
                paths,
                origPaths,
                null,
                caption,
                mime != null ? mime : "application/octet-stream",
                Long.valueOf(peer),
                null,
                null,
                Boolean.TRUE,
                Integer.valueOf(0)
            );
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void ensureSendParamsMethods(Object sendHelper) {
        if (qsSendParamsSendMethod != null || sendHelper == null) return;
        for (Method m : sendHelper.getClass().getDeclaredMethods()) {
            Class<?>[] pts = m.getParameterTypes();
            if (pts.length == 1 && m.getReturnType() == void.class) {
                Class<?> pCls = pts[0];
                if (pCls.isPrimitive() || pCls.getName().startsWith("java.") || pCls.getName().startsWith("android.")) continue;
                boolean hasPhoto = false, hasDoc = false;
                for (Field f : pCls.getDeclaredFields()) {
                    String tn = f.getType().getName();
                    if (tn.endsWith("TLRPC$TL_photo")) hasPhoto = true;
                    if (tn.endsWith("TLRPC$TL_document")) hasDoc = true;
                }
                if (hasPhoto && hasDoc) {
                    m.setAccessible(true);
                    qsSendParamsSendMethod = m;
                    for (Method sm : pCls.getDeclaredMethods()) {
                        if (!java.lang.reflect.Modifier.isStatic(sm.getModifiers()) || sm.getReturnType() != pCls) continue;
                        Class<?>[] spts = sm.getParameterTypes();
                        if (spts.length == 2 && spts[0] == long.class && spts[1] == String.class) {
                            sm.setAccessible(true);
                            qsSendParamsOfSimpleMethod = sm;
                        } else if (spts.length >= 25
                            && spts[0] == String.class
                            && spts[1] == String.class
                            && spts[3].getName().endsWith("TLRPC$TL_photo")
                            && spts[6].getName().endsWith("TLRPC$TL_document")
                            && spts[10] == long.class
                            && spts[11] == String.class) {
                            sm.setAccessible(true);
                            qsSendParamsMasterOfMethod = sm;
                        } else if (spts.length >= 10 && spts.length < 25 && spts[0] == String.class && spts[1] == long.class) {
                            sm.setAccessible(true);
                            qsSendParamsOfTextMethod = sm;
                        }
                    }
                    break;
                }
            }
        }
    }

    private static boolean invokeSendExistingMediaToPeer(
        Object sendHelper,
        Object tlPhoto,
        Object tlDocument,
        String caption,
        ArrayList<Object> entities,
        java.util.HashMap<String, String> paramsMap,
        long peer,
        Object parentObject
    ) {
        try {
            ensureSendParamsMethods(sendHelper);
            if (qsSendParamsSendMethod == null || qsSendParamsMasterOfMethod == null) return false;
            Class<?>[] spts = qsSendParamsMasterOfMethod.getParameterTypes();
            Object photoArg = (tlPhoto != null && spts[3].isInstance(tlPhoto)) ? tlPhoto : null;
            Object docArg = (tlDocument != null && spts[6].isInstance(tlDocument)) ? tlDocument : null;
            if (photoArg == null && docArg == null) return false;

            Object[] args = new Object[spts.length];
            for (int i = 0; i < spts.length; i++) {
                Class<?> pt = spts[i];
                if (i == 1) {
                    args[i] = caption;
                } else if (i == 3) {
                    args[i] = photoArg;
                } else if (i == 6) {
                    args[i] = docArg;
                } else if (i == 10) {
                    args[i] = Long.valueOf(peer);
                } else if (i == 15) {
                    // searchLinks
                    args[i] = Boolean.TRUE;
                } else if (pt == ArrayList.class) {
                    args[i] = entities;
                } else if (pt == java.util.HashMap.class) {
                    args[i] = paramsMap;
                } else if (i == 20) {
                    // notify
                    args[i] = Boolean.TRUE;
                } else if (i == 24) {
                    // parentObject (for FileRefController refresh if needed)
                    args[i] = parentObject;
                } else if (pt == boolean.class) {
                    args[i] = Boolean.FALSE;
                } else if (pt == int.class) {
                    args[i] = Integer.valueOf(0);
                } else if (pt == long.class) {
                    args[i] = Long.valueOf(0L);
                }
            }
            Object params = qsSendParamsMasterOfMethod.invoke(null, args);
            if (params != null) {
                qsSendParamsSendMethod.invoke(sendHelper, params);
                return true;
            }
        } catch (Throwable t) {
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx != null) {
                VortexGramLogManager.w(ctx, "invokeSendExistingMediaToPeer error: " + t.getMessage());
            }
        }
        return false;
    }

    private static boolean invokeSendTextToPeer(Object sendHelper, String text, ArrayList<Object> entities, long peer) {
        try {
            ensureSendParamsMethods(sendHelper);
            if (qsSendParamsSendMethod == null) return false;
            Object params = null;
            if (qsSendParamsOfTextMethod != null) {
                Class<?>[] spts = qsSendParamsOfTextMethod.getParameterTypes();
                Object[] args = new Object[spts.length];
                int boolIdx = 0;
                for (int i = 0; i < spts.length; i++) {
                    Class<?> pt = spts[i];
                    if (i == 0) args[i] = text;
                    else if (i == 1) args[i] = Long.valueOf(peer);
                    else if (pt == ArrayList.class) args[i] = entities;
                    else if (pt == boolean.class) {
                        // First boolean is searchLinks (true), second is notify (true), rest false
                        args[i] = (boolIdx < 2) ? Boolean.TRUE : Boolean.FALSE;
                        boolIdx++;
                    } else if (pt == int.class) args[i] = Integer.valueOf(0);
                    else if (pt == long.class) args[i] = Long.valueOf(0L);
                }
                params = qsSendParamsOfTextMethod.invoke(null, args);
            } else if (qsSendParamsOfSimpleMethod != null) {
                params = qsSendParamsOfSimpleMethod.invoke(null, Long.valueOf(peer), text);
            }
            if (params != null) {
                qsSendParamsSendMethod.invoke(sendHelper, params);
                return true;
            }
        } catch (Throwable ignored) {}
        return false;
    }

    // =========================================================================
    // Folder Custom Emoji Persistence (Local Premium) + Folder Swipe Diagnostics
    // =========================================================================

    public static final String FOLDER_EMOJIS_FILE_NAME = "vortexgram_folder_emojis.json";

    private static final Object sFolderEmojiLock = new Object();
    private static volatile boolean sFolderEmojiLoaded = false;
    private static volatile int sFolderEmojiCount = 0;
    private static org.json.JSONObject sFolderEmojiStore = new org.json.JSONObject();
    private static final java.util.HashMap<Integer, Long> sFolderEmojiRestoreLogAt = new java.util.HashMap<>();

    private static volatile Field sDfReqIdField;
    private static volatile Field sDfReqFlagsField;
    private static volatile Field sDfReqFilterField;
    private static volatile Field sDfIdField;
    private static volatile Field sDfFlagsField;
    private static volatile Field sDfTitleField;
    private static volatile Field sDfNoAnimateField;
    private static volatile Field sTweTextField;
    private static volatile Field sTweEntitiesField;
    private static volatile Class<?> sCustomEmojiEntityClass;
    private static volatile Field sCeOffsetField;
    private static volatile Field sCeLengthField;
    private static volatile Field sCeDocIdField;

    private static final Object sFolderSwipeLock = new Object();
    private static android.view.Choreographer.FrameCallback sActiveFolderSwipeCb;
    private static int sFolderSwipeTotal = 0;
    private static int sFolderSwipeJankSwipes = 0;
    private static long sFolderSwipeWorstMs = 0L;
    private static long sLastFolderSwipeLogMs = 0L;

    public static void invalidateFolderEmojisCache() {
        synchronized (sFolderEmojiLock) {
            sFolderEmojiLoaded = false;
            sFolderEmojiCount = 0;
            sFolderEmojiStore = new org.json.JSONObject();
            sFolderEmojiRestoreLogAt.clear();
        }
    }

    public static int getSavedFolderEmojisCount(Context ctx) {
        if (ctx == null) return sFolderEmojiCount;
        ensureFolderEmojisLoaded(ctx);
        return sFolderEmojiCount;
    }

    public static String getFolderSwipeDiagSummary() {
        synchronized (sFolderSwipeLock) {
            return sFolderSwipeTotal + "/" + sFolderSwipeJankSwipes + "/" + sFolderSwipeWorstMs + "ms";
        }
    }

    private static void ensureFolderEmojisLoaded(Context ctx) {
        if (sFolderEmojiLoaded || ctx == null) return;
        synchronized (sFolderEmojiLock) {
            if (sFolderEmojiLoaded) return;
            org.json.JSONObject loaded = new org.json.JSONObject();
            try {
                java.io.File f = new java.io.File(ctx.getApplicationContext().getFilesDir(), FOLDER_EMOJIS_FILE_NAME);
                if (f.exists() && f.length() > 0L && f.length() <= 512L * 1024L) {
                    byte[] buf = new byte[(int) f.length()];
                    int off = 0;
                    try (java.io.FileInputStream fis = new java.io.FileInputStream(f)) {
                        while (off < buf.length) {
                            int r = fis.read(buf, off, buf.length - off);
                            if (r <= 0) break;
                            off += r;
                        }
                    }
                    String raw = new String(buf, 0, off, java.nio.charset.StandardCharsets.UTF_8);
                    loaded = new org.json.JSONObject(raw);
                }
            } catch (Throwable ignored) {
                loaded = new org.json.JSONObject();
            }
            sFolderEmojiStore = loaded;
            sFolderEmojiCount = loaded.length();
            sFolderEmojiLoaded = true;
        }
    }

    private static void persistFolderEmojisLocked(Context ctx) {
        if (ctx == null) return;
        try {
            java.io.File f = new java.io.File(ctx.getApplicationContext().getFilesDir(), FOLDER_EMOJIS_FILE_NAME);
            if (sFolderEmojiStore.length() == 0) {
                if (f.exists()) f.delete();
                sFolderEmojiCount = 0;
                return;
            }
            byte[] data = sFolderEmojiStore.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
            try (java.io.FileOutputStream fos = new java.io.FileOutputStream(f)) {
                fos.write(data);
                fos.flush();
            }
            sFolderEmojiCount = sFolderEmojiStore.length();
        } catch (Throwable t) {
            VortexGramLogManager.w(ctx, "[FolderEmoji] persist error: " + t.getMessage());
        }
    }

    private static void ensureDialogFilterFields(Object filter) throws Exception {
        if (sDfIdField == null) {
            Class<?> cls = filter.getClass();
            sDfIdField = cls.getField("id");
            sDfFlagsField = cls.getField("flags");
            sDfTitleField = cls.getField("title");
            sDfNoAnimateField = cls.getField("title_noanimate");
        }
    }

    private static void ensureTextWithEntitiesFields(Object twe) throws Exception {
        if (sTweTextField == null) {
            Class<?> cls = twe.getClass();
            sTweTextField = cls.getField("text");
            sTweEntitiesField = cls.getField("entities");
        }
    }

    private static void ensureCustomEmojiEntityClass(ClassLoader cl) throws Exception {
        if (sCustomEmojiEntityClass == null) {
            Class<?> ceCls = Class.forName("org.telegram.tgnet.TLRPC$TL_messageEntityCustomEmoji", false, cl);
            sCeOffsetField = ceCls.getField("offset");
            sCeLengthField = ceCls.getField("length");
            sCeDocIdField = ceCls.getField("document_id");
            sCustomEmojiEntityClass = ceCls;
        }
    }

    private static void saveOrRemoveFolderEmojiFromFilter(Context ctx, int filterId, Object filter, boolean allowRemove) {
        if (ctx == null || filterId <= 0) return;
        try {
            ensureFolderEmojisLoaded(ctx);
            String key = String.valueOf(filterId);
            if (filter == null) {
                if (!allowRemove) return;
                boolean removed;
                synchronized (sFolderEmojiLock) {
                    removed = (sFolderEmojiStore.remove(key) != null);
                    if (removed) persistFolderEmojisLocked(ctx);
                }
                if (removed) {
                    VortexGramLogManager.d(ctx, "[FolderEmoji] removed id=" + filterId + " (folder deleted)");
                }
                return;
            }
            ensureDialogFilterFields(filter);
            Object titleObj = sDfTitleField.get(filter);
            if (titleObj == null) return;
            ensureTextWithEntitiesFields(titleObj);
            String text = (String) sTweTextField.get(titleObj);
            Object entsObj = sTweEntitiesField.get(titleObj);
            boolean noAnimate = sDfNoAnimateField.getBoolean(filter);

            org.json.JSONArray customArr = new org.json.JSONArray();
            if (entsObj instanceof java.util.List<?>) {
                java.util.List<?> list = (java.util.List<?>) entsObj;
                ensureCustomEmojiEntityClass(filter.getClass().getClassLoader());
                for (int i = 0; i < list.size(); i++) {
                    Object e = list.get(i);
                    if (e != null && sCustomEmojiEntityClass.isInstance(e)) {
                        int offset = sCeOffsetField.getInt(e);
                        int length = sCeLengthField.getInt(e);
                        long docId = sCeDocIdField.getLong(e);
                        if (docId != 0L && offset >= 0 && length > 0) {
                            org.json.JSONObject item = new org.json.JSONObject();
                            item.put("o", offset);
                            item.put("l", length);
                            item.put("d", docId);
                            customArr.put(item);
                        }
                    }
                }
            }

            if (customArr.length() > 0 && text != null && !text.isEmpty()) {
                org.json.JSONObject entry = new org.json.JSONObject();
                entry.put("text", text);
                entry.put("noanimate", noAnimate);
                entry.put("entities", customArr);
                synchronized (sFolderEmojiLock) {
                    sFolderEmojiStore.put(key, entry);
                    persistFolderEmojisLocked(ctx);
                }
                VortexGramLogManager.d(ctx, "[FolderEmoji] saved id=" + filterId
                    + " emojis=" + customArr.length() + " totalFolders=" + sFolderEmojiCount);
            } else if (allowRemove) {
                boolean removed;
                synchronized (sFolderEmojiLock) {
                    removed = (sFolderEmojiStore.remove(key) != null);
                    if (removed) persistFolderEmojisLocked(ctx);
                }
                if (removed) {
                    VortexGramLogManager.d(ctx, "[FolderEmoji] removed id=" + filterId + " (plain title)");
                }
            }
        } catch (Throwable t) {
            VortexGramLogManager.w(ctx, "[FolderEmoji] save error: " + t.getMessage());
        }
    }

    public static void onUpdateDialogFilterSend(Object req) {
        if (req == null) return;
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx == null) return;
            if (sDfReqIdField == null || sDfReqFilterField == null) {
                Class<?> cls = req.getClass();
                sDfReqIdField = cls.getField("id");
                sDfReqFilterField = cls.getField("filter");
                try {
                    sDfReqFlagsField = cls.getField("flags");
                } catch (NoSuchFieldException ignored) {
                    sDfReqFlagsField = null;
                }
            }
            int id = sDfReqIdField.getInt(req);
            Object filter = sDfReqFilterField.get(req);
            if (sDfReqFlagsField != null && (sDfReqFlagsField.getInt(req) & 1) == 0) {
                filter = null;
            }
            saveOrRemoveFolderEmojiFromFilter(ctx, id, filter, true);
        } catch (Throwable t) {
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx != null) VortexGramLogManager.w(ctx, "[FolderEmoji] onUpdateSend error: " + t.getMessage());
        }
    }

    public static void onDialogFilterChatlistSend(Object filter) {
        if (filter == null) return;
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx == null) return;
            ensureDialogFilterFields(filter);
            int id = sDfIdField.getInt(filter);
            saveOrRemoveFolderEmojiFromFilter(ctx, id, filter, false);
        } catch (Throwable ignored) {}
    }

    @SuppressWarnings("unchecked")
    public static void onDialogFilterDeserialized(Object filter) {
        if (filter == null) return;
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx == null) return;
            ensureFolderEmojisLoaded(ctx);
            if (sFolderEmojiCount <= 0) return;

            ensureDialogFilterFields(filter);
            int id = sDfIdField.getInt(filter);
            if (id <= 0) return;

            org.json.JSONObject saved;
            synchronized (sFolderEmojiLock) {
                saved = sFolderEmojiStore.optJSONObject(String.valueOf(id));
            }
            if (saved == null) return;

            Object titleObj = sDfTitleField.get(filter);
            if (titleObj == null) return;
            ensureTextWithEntitiesFields(titleObj);
            String text = (String) sTweTextField.get(titleObj);
            String savedText = saved.optString("text", null);
            if (text == null || savedText == null || !savedText.equals(text)) return;

            ensureCustomEmojiEntityClass(filter.getClass().getClassLoader());
            Object entsObj = sTweEntitiesField.get(titleObj);
            java.util.ArrayList<Object> entities;
            if (entsObj instanceof java.util.ArrayList<?>) {
                entities = (java.util.ArrayList<Object>) entsObj;
            } else {
                entities = new java.util.ArrayList<>();
                sTweEntitiesField.set(titleObj, entities);
            }

            // If server already returned custom emoji entities (real Premium), keep them untouched
            for (int i = 0; i < entities.size(); i++) {
                Object e = entities.get(i);
                if (e != null && sCustomEmojiEntityClass.isInstance(e)) {
                    return;
                }
            }

            org.json.JSONArray arr = saved.optJSONArray("entities");
            if (arr == null || arr.length() == 0) return;

            int restored = 0;
            int textLen = text.length();
            for (int i = 0; i < arr.length(); i++) {
                org.json.JSONObject item = arr.optJSONObject(i);
                if (item == null) continue;
                int offset = item.optInt("o", -1);
                int length = item.optInt("l", 0);
                long docId = item.optLong("d", 0L);
                if (docId == 0L || offset < 0 || length <= 0 || offset + length > textLen) continue;
                Object ce = sCustomEmojiEntityClass.getDeclaredConstructor().newInstance();
                sCeOffsetField.setInt(ce, offset);
                sCeLengthField.setInt(ce, length);
                sCeDocIdField.setLong(ce, docId);
                entities.add(ce);
                restored++;
            }

            if (restored > 0) {
                boolean noAnimate = saved.optBoolean("noanimate", false);
                if (noAnimate) {
                    sDfNoAnimateField.setBoolean(filter, true);
                    int curFlags = sDfFlagsField.getInt(filter);
                    sDfFlagsField.setInt(filter, curFlags | 0x10000000);
                }
                long now = android.os.SystemClock.uptimeMillis();
                boolean shouldLog;
                synchronized (sFolderEmojiLock) {
                    Long last = sFolderEmojiRestoreLogAt.get(id);
                    shouldLog = (last == null || (now - last) > 15_000L);
                    if (shouldLog) sFolderEmojiRestoreLogAt.put(id, now);
                }
                if (shouldLog) {
                    VortexGramLogManager.d(ctx, "[FolderEmoji] restored id=" + id + " emojis=" + restored);
                }
            }
        } catch (Throwable t) {
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx != null) VortexGramLogManager.w(ctx, "[FolderEmoji] restore error: " + t.getMessage());
        }
    }

    private static void startFolderSwipeFrameMonitor(
            final Context ctx, final int targetPos, final int tabCount, final boolean cyclic) {
        if (android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) return;
        try {
            final android.view.Choreographer ch = android.view.Choreographer.getInstance();
            final long startMs = android.os.SystemClock.uptimeMillis();
            final long[] prevFrameNs = new long[] { 0L };
            final int[] frames = new int[] { 0 };
            final int[] jankFrames = new int[] { 0 };
            final long[] maxFrameMs = new long[] { 0L };

            final android.view.Choreographer.FrameCallback cb = new android.view.Choreographer.FrameCallback() {
                @Override
                public void doFrame(long frameTimeNanos) {
                    synchronized (sFolderSwipeLock) {
                        if (sActiveFolderSwipeCb != this) return;
                    }
                    if (prevFrameNs[0] > 0L) {
                        long dtMs = (frameTimeNanos - prevFrameNs[0]) / 1_000_000L;
                        if (dtMs > maxFrameMs[0]) maxFrameMs[0] = dtMs;
                        if (dtMs >= 28L) jankFrames[0]++;
                    }
                    prevFrameNs[0] = frameTimeNanos;
                    frames[0]++;

                    long elapsed = android.os.SystemClock.uptimeMillis() - startMs;
                    if (elapsed < 600L) {
                        ch.postFrameCallback(this);
                    } else {
                        boolean logNow = false;
                        long worst;
                        synchronized (sFolderSwipeLock) {
                            if (sActiveFolderSwipeCb == this) sActiveFolderSwipeCb = null;
                            sFolderSwipeTotal++;
                            if (maxFrameMs[0] >= 36L) sFolderSwipeJankSwipes++;
                            if (maxFrameMs[0] > sFolderSwipeWorstMs) sFolderSwipeWorstMs = maxFrameMs[0];
                            worst = sFolderSwipeWorstMs;
                            long now = android.os.SystemClock.uptimeMillis();
                            if ((maxFrameMs[0] >= 36L || VortexGramPrefs.isVerboseLogging(ctx))
                                    && (now - sLastFolderSwipeLogMs) >= 1000L) {
                                sLastFolderSwipeLogMs = now;
                                logNow = true;
                            }
                        }
                        if (logNow) {
                            String msg = "[FolderSwipeDiag] tab=" + targetPos + "/" + tabCount
                                + " maxFrame=" + maxFrameMs[0] + "ms jank=" + jankFrames[0] + "/" + frames[0]
                                + " cyclic=" + cyclic + " folderEmojis=" + getSavedFolderEmojisCount(ctx)
                                + " worst=" + worst + "ms";
                            if (maxFrameMs[0] >= 60L) {
                                VortexGramLogManager.w(ctx, msg);
                            } else {
                                VortexGramLogManager.d(ctx, msg);
                            }
                        }
                    }
                }
            };

            synchronized (sFolderSwipeLock) {
                if (sActiveFolderSwipeCb != null) {
                    ch.removeFrameCallback(sActiveFolderSwipeCb);
                }
                sActiveFolderSwipeCb = cb;
            }
            ch.postFrameCallback(cb);
        } catch (Throwable ignored) {}
    }

    // =========================================================================
    // One UI 8 Glass Active Folder Tab Chip (FilterTabsView.drawChild)
    // =========================================================================

    private static final Paint sFolderChipFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Paint sFolderChipStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final RectF sFolderChipRect = new RectF();
    private static int sFolderChipLastAccent = 0;
    private static boolean sFolderChipLastDark = false;
    private static float sFolderChipLastTop = Float.NaN;
    private static float sFolderChipLastBottom = Float.NaN;
    private static volatile boolean sFolderChipLogged = false;

    static {
        sFolderChipFillPaint.setStyle(Paint.Style.FILL);
        sFolderChipStrokePaint.setStyle(Paint.Style.STROKE);
    }

    private static int blendWithWhite(int rgb, float ratio) {
        int r = Color.red(rgb);
        int g = Color.green(rgb);
        int b = Color.blue(rgb);
        r = Math.min(255, Math.round(r + (255 - r) * ratio));
        g = Math.min(255, Math.round(g + (255 - g) * ratio));
        b = Math.min(255, Math.round(b + (255 - b) * ratio));
        return Color.rgb(r, g, b);
    }

    private static int withAlpha(int rgb, int alpha) {
        return (Math.max(0, Math.min(255, alpha)) << 24) | (rgb & 0x00FFFFFF);
    }

    public static void drawFolderTabSelector(GradientDrawable dr, Canvas canvas) {
        if (dr == null || canvas == null) return;
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx == null || !VortexGramPrefs.isOneUiFolderChipEnabled(ctx)) {
                dr.draw(canvas);
                return;
            }
            android.graphics.Rect b = dr.getBounds();
            if (b == null || b.width() <= 2 || b.height() <= 2) {
                dr.draw(canvas);
                return;
            }

            boolean dark = isTelegramThemeDark(ctx);
            int accent = 0;
            if (Build.VERSION.SDK_INT >= 24) {
                try {
                    android.content.res.ColorStateList csl = dr.getColor();
                    if (csl != null) accent = csl.getDefaultColor();
                } catch (Throwable ignored) {}
            }
            if ((accent & 0x00FFFFFF) == 0) {
                accent = getTelegramThemeColor(ctx, "actionBarTabLine", dark ? 0xFF52A8E8 : 0xFF2481CC);
            }
            accent = accent | 0xFF000000;

            float density = ctx.getResources().getDisplayMetrics().density;
            float strokeW = Math.max(1.5f, 1.25f * density);
            float inset = strokeW * 0.5f;
            float left = b.left + inset;
            float top = b.top + inset;
            float right = b.right - inset;
            float bottom = b.bottom - inset;
            if (right <= left || bottom <= top) {
                dr.draw(canvas);
                return;
            }

            if (accent != sFolderChipLastAccent
                    || dark != sFolderChipLastDark
                    || top != sFolderChipLastTop
                    || bottom != sFolderChipLastBottom) {
                sFolderChipLastAccent = accent;
                sFolderChipLastDark = dark;
                sFolderChipLastTop = top;
                sFolderChipLastBottom = bottom;

                int fillTop = dark ? withAlpha(blendWithWhite(accent, 0.12f), 0x42) : withAlpha(accent, 0x2E);
                int fillBot = dark ? withAlpha(accent, 0x24) : withAlpha(accent, 0x18);
                sFolderChipFillPaint.setShader(new android.graphics.LinearGradient(
                    0f, top, 0f, bottom, fillTop, fillBot, android.graphics.Shader.TileMode.CLAMP));

                int strokeTop = dark ? withAlpha(blendWithWhite(accent, 0.36f), 0xCC) : withAlpha(accent, 0xA8);
                int strokeMid = dark ? withAlpha(accent, 0x99) : withAlpha(accent, 0x78);
                int strokeBot = dark ? withAlpha(accent, 0x5E) : withAlpha(accent, 0x4A);
                sFolderChipStrokePaint.setStrokeWidth(strokeW);
                sFolderChipStrokePaint.setShader(new android.graphics.LinearGradient(
                    0f, top, 0f, bottom,
                    new int[] { strokeTop, strokeMid, strokeBot },
                    new float[] { 0f, 0.45f, 1f },
                    android.graphics.Shader.TileMode.CLAMP));
            }

            sFolderChipRect.set(left, top, right, bottom);
            float radius = (bottom - top) * 0.5f;
            canvas.drawRoundRect(sFolderChipRect, radius, radius, sFolderChipFillPaint);
            canvas.drawRoundRect(sFolderChipRect, radius, radius, sFolderChipStrokePaint);

            if (!sFolderChipLogged) {
                sFolderChipLogged = true;
                VortexGramLogManager.d(ctx, "[FolderTabChip] oneui_glass active dark=" + dark
                    + " accent=#" + String.format(Locale.US, "%06X", (accent & 0x00FFFFFF)));
            }
        } catch (Throwable t) {
            try { dr.draw(canvas); } catch (Throwable ignored) {}
        }
    }


    // =========================================================================
    // Stage 5.3: 4-mode Forum View, Channel Bottom Buttons, Hide Blocked Users
    // =========================================================================
    private static volatile String sStage53BridgeStatus = "none";
    private static volatile String sBlockedChatField = "";
    private static volatile String sBlockedPeersField = "";
    private static volatile String sBlockedFromChatIdMethod = "";
    private static volatile boolean sStage53LoggedForum = false;
    private static volatile boolean sStage53LoggedMute = false;
    private static volatile boolean sStage53LoggedGift = false;
    private static volatile boolean sStage53LoggedSuggest = false;
    private static volatile boolean sStage53LoggedSearch = false;
    private static volatile int sBlockedHiddenTotal = 0;

    private static volatile java.lang.reflect.Field sCachedChatForumField;
    private static volatile java.lang.reflect.Field sCachedChatMonoforumField;
    private static volatile java.lang.reflect.Field sCachedChatActivityChatField;
    private static volatile java.lang.reflect.Field sCachedChatBroadcastField;
    private static volatile java.lang.reflect.Field sCachedChatMegagroupField;
    private static volatile java.lang.reflect.Method sCachedGetMessagesController;
    private static volatile java.lang.reflect.Field sCachedBlockedPeersField;
    private static volatile java.lang.reflect.Method sCachedLsiSizeMethod;
    private static volatile java.lang.reflect.Method sCachedLsiIndexOfKeyMethod;
    private static volatile java.lang.reflect.Method sCachedMsgFromChatIdMethod;
    private static volatile boolean sBlockedReflectionFailed = false;

    public static void registerStage53Bridge(String packed) {
        if (packed == null || packed.isEmpty()) return;
        String[] p = packed.split("\\|", -1);
        if (p.length >= 1 && !p[0].isEmpty()) sStage53BridgeStatus = p[0];
        if (p.length >= 2) sBlockedChatField = p[1];
        if (p.length >= 3) sBlockedPeersField = p[2];
        if (p.length >= 4) sBlockedFromChatIdMethod = p[3];
    }

    public static String getStage53BridgeStatus() {
        return sStage53BridgeStatus;
    }

    public static int resolveForumTabsEarly(Object chatObj) {
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx == null) return -1;
            int mode = VortexGramPrefs.getForumViewMode(ctx);
            if (mode == VortexGramPrefs.FORUM_VIEW_DEFAULT) return -1;
            if (mode == VortexGramPrefs.FORUM_VIEW_TOPICS_LIST || mode == VortexGramPrefs.FORUM_VIEW_NORMAL_CHAT) {
                if (!sStage53LoggedForum) {
                    sStage53LoggedForum = true;
                    VortexGramLogManager.i(ctx, "[ForumView] mode=" + mode + " isForumTabs=false");
                }
                return 0;
            }
            if (mode == VortexGramPrefs.FORUM_VIEW_TABS) {
                if (chatObj != null) {
                    java.lang.reflect.Field fForum = sCachedChatForumField;
                    java.lang.reflect.Field fMono = sCachedChatMonoforumField;
                    if (fForum == null) {
                        fForum = chatObj.getClass().getField("forum");
                        sCachedChatForumField = fForum;
                    }
                    if (fMono == null) {
                        try {
                            fMono = chatObj.getClass().getField("monoforum");
                            sCachedChatMonoforumField = fMono;
                        } catch (Throwable ignored) {}
                    }
                    boolean isForum = fForum.getBoolean(chatObj);
                    boolean isMono = fMono != null && fMono.getBoolean(chatObj);
                    if (isForum && !isMono) {
                        if (!sStage53LoggedForum) {
                            sStage53LoggedForum = true;
                            VortexGramLogManager.i(ctx, "[ForumView] mode=3 isForumTabs=true");
                        }
                        return 1;
                    }
                }
            }
        } catch (Throwable ignored) {}
        return -1;
    }

    public static boolean resolveViewForumAsMessages(boolean stockResult) {
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx == null) return stockResult;
            int mode = VortexGramPrefs.getForumViewMode(ctx);
            if (mode == VortexGramPrefs.FORUM_VIEW_DEFAULT) return stockResult;
            if (mode == VortexGramPrefs.FORUM_VIEW_NORMAL_CHAT) {
                if (!sStage53LoggedForum) {
                    sStage53LoggedForum = true;
                    VortexGramLogManager.i(ctx, "[ForumView] mode=2 view_as_messages=true");
                }
                return true;
            }
            if (mode == VortexGramPrefs.FORUM_VIEW_TOPICS_LIST || mode == VortexGramPrefs.FORUM_VIEW_TABS) {
                return false;
            }
        } catch (Throwable ignored) {}
        return stockResult;
    }

    public static void resetChannelBottomButton(View v) {
        if (v != null) {
            try {
                if (!v.isClickable()) {
                    v.setClickable(true);
                }
            } catch (Throwable ignored) {}
        }
    }

    public static void applyChannelMuteProtection(View v) {
        if (v == null) return;
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx != null && VortexGramPrefs.isDisableChannelMuteBtn(ctx)) {
                v.setClickable(false);
                if (!sStage53LoggedMute) {
                    sStage53LoggedMute = true;
                    VortexGramLogManager.i(ctx, "[ChannelBtn] mute_protection=active (clickable=false)");
                }
            }
        } catch (Throwable ignored) {}
    }

    public static boolean filterChannelGiftButton(boolean stockAvailable) {
        if (!stockAvailable) return false;
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx != null && VortexGramPrefs.isHideChannelGiftBtn(ctx)) {
                if (!sStage53LoggedGift) {
                    sStage53LoggedGift = true;
                    VortexGramLogManager.i(ctx, "[ChannelBtn] hide_gift=applied");
                }
                return false;
            }
        } catch (Throwable ignored) {}
        return true;
    }

    public static boolean filterChannelSuggestButton(boolean stockAllowed) {
        if (!stockAllowed) return false;
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx != null && VortexGramPrefs.isHideChannelSuggestBtn(ctx)) {
                if (!sStage53LoggedSuggest) {
                    sStage53LoggedSuggest = true;
                    VortexGramLogManager.i(ctx, "[ChannelBtn] hide_suggest=applied");
                }
                return false;
            }
        } catch (Throwable ignored) {}
        return true;
    }

    public static boolean filterChannelSearchButton(int buttonIndex, boolean stockVisible) {
        if (buttonIndex != 0 || !stockVisible) return stockVisible;
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx != null && VortexGramPrefs.isHideChannelSearchBtn(ctx)) {
                if (!sStage53LoggedSearch) {
                    sStage53LoggedSearch = true;
                    VortexGramLogManager.i(ctx, "[ChannelBtn] hide_search=applied");
                }
                return false;
            }
        } catch (Throwable ignored) {}
        return true;
    }

    @SuppressWarnings("unchecked")
    public static java.util.ArrayList<?> filterBlockedGroupMessages(Object chatActivity, java.util.ArrayList<?> list) {
        if (chatActivity == null || list == null || list.isEmpty() || sBlockedReflectionFailed) {
            return list;
        }
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx == null || !VortexGramPrefs.isHideBlockedMessages(ctx)) {
                return list;
            }
            if (sBlockedChatField.isEmpty() || sBlockedPeersField.isEmpty() || sBlockedFromChatIdMethod.isEmpty()) {
                return list;
            }
            java.lang.reflect.Field chatF = sCachedChatActivityChatField;
            if (chatF == null) {
                chatF = findFieldInHierarchy(chatActivity.getClass(), sBlockedChatField);
                if (chatF == null) {
                    sBlockedReflectionFailed = true;
                    return list;
                }
                chatF.setAccessible(true);
                sCachedChatActivityChatField = chatF;
            }
            Object currentChat = chatF.get(chatActivity);
            if (currentChat == null) {
                return list;
            }
            java.lang.reflect.Field fBroadcast = sCachedChatBroadcastField;
            java.lang.reflect.Field fMega = sCachedChatMegagroupField;
            if (fBroadcast == null) {
                fBroadcast = currentChat.getClass().getField("broadcast");
                sCachedChatBroadcastField = fBroadcast;
            }
            if (fMega == null) {
                fMega = currentChat.getClass().getField("megagroup");
                sCachedChatMegagroupField = fMega;
            }
            boolean isBroadcast = fBroadcast.getBoolean(currentChat);
            boolean isMegagroup = fMega.getBoolean(currentChat);
            if (isBroadcast && !isMegagroup) {
                return list;
            }

            java.lang.reflect.Method getMc = sCachedGetMessagesController;
            if (getMc == null) {
                getMc = findMethodInHierarchy(chatActivity.getClass(), "getMessagesController");
                if (getMc == null) {
                    sBlockedReflectionFailed = true;
                    return list;
                }
                getMc.setAccessible(true);
                sCachedGetMessagesController = getMc;
            }
            Object mc = getMc.invoke(chatActivity);
            if (mc == null) return list;

            java.lang.reflect.Field bpF = sCachedBlockedPeersField;
            if (bpF == null) {
                bpF = findFieldInHierarchy(mc.getClass(), sBlockedPeersField);
                if (bpF == null) {
                    sBlockedReflectionFailed = true;
                    return list;
                }
                bpF.setAccessible(true);
                sCachedBlockedPeersField = bpF;
            }
            Object blockedPeers = bpF.get(mc);
            if (blockedPeers == null) return list;

            java.lang.reflect.Method sizeM = sCachedLsiSizeMethod;
            java.lang.reflect.Method idxM = sCachedLsiIndexOfKeyMethod;
            if (sizeM == null || idxM == null) {
                sizeM = blockedPeers.getClass().getMethod("size");
                idxM = blockedPeers.getClass().getMethod("indexOfKey", long.class);
                sCachedLsiSizeMethod = sizeM;
                sCachedLsiIndexOfKeyMethod = idxM;
            }
            int blockedCount = ((Integer) sizeM.invoke(blockedPeers)).intValue();
            if (blockedCount <= 0) return list;

            java.lang.reflect.Method fromIdM = sCachedMsgFromChatIdMethod;
            java.util.ArrayList<Object> filtered = null;
            int hidden = 0;
            int n = list.size();
            for (int i = 0; i < n; i++) {
                Object msg = list.get(i);
                if (msg == null) continue;
                if (fromIdM == null) {
                    fromIdM = findMethodInHierarchy(msg.getClass(), sBlockedFromChatIdMethod);
                    if (fromIdM == null) {
                        sBlockedReflectionFailed = true;
                        return list;
                    }
                    fromIdM.setAccessible(true);
                    sCachedMsgFromChatIdMethod = fromIdM;
                }
                long fromId = ((Long) fromIdM.invoke(msg)).longValue();
                boolean isBlocked = fromId > 0L && ((Integer) idxM.invoke(blockedPeers, Long.valueOf(fromId))).intValue() >= 0;
                if (isBlocked) {
                    if (filtered == null) {
                        filtered = new java.util.ArrayList<>(n);
                        for (int j = 0; j < i; j++) {
                            filtered.add(list.get(j));
                        }
                    }
                    hidden++;
                } else if (filtered != null) {
                    filtered.add(msg);
                }
            }
            if (hidden > 0 && filtered != null) {
                sBlockedHiddenTotal += hidden;
                VortexGramLogManager.i(ctx, "[BlockedFilter] hid=" + hidden + " total=" + sBlockedHiddenTotal);
                return filtered;
            }
        } catch (Throwable ignored) {}
        return list;
    }

    private static java.lang.reflect.Field findFieldInHierarchy(Class<?> cls, String name) {
        Class<?> c = cls;
        while (c != null && c != Object.class) {
            try {
                return c.getDeclaredField(name);
            } catch (NoSuchFieldException ignored) {
                c = c.getSuperclass();
            }
        }
        return null;
    }

    private static java.lang.reflect.Method findMethodInHierarchy(Class<?> cls, String name) {
        Class<?> c = cls;
        while (c != null && c != Object.class) {
            try {
                return c.getDeclaredMethod(name);
            } catch (NoSuchMethodException ignored) {
                c = c.getSuperclass();
            }
        }
        return null;
    }


    // =========================================================================
    // Stage 5.3 Final: Fast Upload 4x (512 KB chunks x 8 parallel connections)
    // =========================================================================
    private static volatile boolean sFastUploadLogged = false;

    public static long resolveFastUploadChunkKb(long stockKb) {
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx != null && VortexGramPrefs.isFastUploadEnabled(ctx)) {
                return Math.max(stockKb, 512L);
            }
        } catch (Throwable ignored) {}
        return stockKb;
    }

    public static int resolveFastUploadConnections(int stockConns) {
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx != null && VortexGramPrefs.isFastUploadEnabled(ctx)) {
                int boosted = Math.max(stockConns, 8);
                if (!sFastUploadLogged) {
                    sFastUploadLogged = true;
                    VortexGramLogManager.i(ctx, "[FastUpload] active: chunk=512KB conns=" + boosted);
                }
                return boosted;
            }
        } catch (Throwable ignored) {}
        return stockConns;
    }

}
