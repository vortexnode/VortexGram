package dev.vortexnode.vortexgram.extension;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.provider.Settings;
import android.util.SparseIntArray;

import java.lang.reflect.Method;

/**
 * Unified Material You (Monet) dynamic system palette & AMOLED Black theme engine.
 *
 * Uses Android 12+ system tonal palettes (system_accent1..2, system_neutral1..2) when
 * enabled in the OS (including Samsung One UI Color Palette detection via wallpapertheme_state).
 * Combines cleanly with AMOLED Black in dark mode: pure black surfaces + full Monet accents.
 */
public final class VortexGramMonet {

    private static volatile String themeKeyClassName;
    private static volatile String themeKeyMethodName;

    private static volatile boolean overridesActive = false;
    private static volatile boolean mapsReady = false;
    private static volatile int lastSignature = 0;
    private static volatile SparseIntArray darkColorMap;
    private static volatile SparseIntArray lightColorMap;
    private static volatile ColorDrawable amoledWallpaperDrawable;
    private static volatile String lastLoggedSummary;

    private static final String[] AMOLED_PURE_BLACK_KEYS = new String[] {
        "windowBackgroundWhite",
        "windowBackgroundGray",
        "actionBarDefault",
        "actionBarActionModeDefault",
        "actionBarActionModeDefaultTop",
        "actionBarDefaultArchived",
        "actionBarBrowser",
        "dialogBackground",
        "dialogTopBackground",
        "chat_messagePanelBackground",
        "chat_topPanelBackground",
        "chat_emojiPanelBackground",
        "chat_stickersHintPanel",
        "chat_wallpaper",
        "chat_wallpaper_gradient_to",
        "key_chat_wallpaper_gradient_to2",
        "key_chat_wallpaper_gradient_to3",
        "chat_compact_background",
        "chat_compact_backgroundGradient",
        "chat_compact_fadeEdge",
        "chat_compact_fadeMiddle",
        "chats_menuBackground",
        "chats_menuTopBackground",
        "chats_menuTopBackgroundCats",
        "glass_targetMainTopPanel",
        "glass_targetMainTabs",
        "inappPlayerBackground",
        "iv_background",
        "iv_navigationBackground",
        "player_background",
        "voipgroup_actionBar",
        "voipgroup_actionBarUnscrolled",
        "voipgroup_dialogBackground",
        "voipgroup_listViewBackground",
        "voipgroup_listViewBackgroundUnscrolled"
    };

    private static final String[] AMOLED_DEEP_GRAY_KEYS = new String[] {
        "dialogBackgroundGray",
        "graySection",
        "actionBarDefaultSubmenuBackground",
        "chat_goDownButton",
        "chat_serviceBackground",
        "chat_serviceBackgroundSelected",
        "chat_emojiSearchBackground",
        "dialogSearchBackground",
        "voipgroup_searchBackground",
        "undo_background",
        "iv_backgroundGray"
    };

    private static final String[] AMOLED_DIVIDER_KEYS = new String[] {
        "actionBarDefaultSubmenuSeparator",
        "divider",
        "dialogGrayLine",
        "dialogShadowLine",
        "chat_emojiPanelShadowLine",
        "windowBackgroundGrayShadow"
    };

    private static final String[] MONET_MAIN_SURFACE_KEYS = new String[] {
        "windowBackgroundWhite",
        "actionBarDefault",
        "actionBarActionModeDefault",
        "actionBarActionModeDefaultTop",
        "actionBarDefaultArchived",
        "actionBarBrowser",
        "dialogBackground",
        "dialogTopBackground",
        "chat_messagePanelBackground",
        "chat_topPanelBackground",
        "chat_emojiPanelBackground",
        "chat_stickersHintPanel",
        "chats_menuBackground",
        "chats_menuTopBackground",
        "chats_menuTopBackgroundCats",
        "glass_targetMainTopPanel",
        "glass_targetMainTabs",
        "inappPlayerBackground",
        "iv_background",
        "iv_navigationBackground",
        "player_background",
        "chat_compact_background"
    };

    private static final String[] MONET_DARK_ONLY_MAIN_SURFACE_KEYS = new String[] {
        "voipgroup_actionBar",
        "voipgroup_actionBarUnscrolled",
        "voipgroup_dialogBackground",
        "voipgroup_listViewBackground",
        "voipgroup_listViewBackgroundUnscrolled"
    };

    private static final String[] MONET_GRAY_SURFACE_KEYS = new String[] {
        "windowBackgroundGray",
        "dialogBackgroundGray",
        "graySection",
        "iv_backgroundGray",
        "chat_emojiSearchBackground",
        "dialogSearchBackground"
    };

    private static final String[] MONET_ELEVATED_SURFACE_KEYS = new String[] {
        "actionBarDefaultSubmenuBackground",
        "chat_goDownButton"
    };

    private static final String[] MONET_ACCENT_KEYS = new String[] {
        "actionBarTabActiveText",
        "actionBarTabLine",
        "glass_tabSelected",
        "glass_tabSelectedText",
        "profile_tabSelectedLine",
        "profile_tabSelectedText",
        "windowBackgroundWhiteBlueHeader",
        "windowBackgroundWhiteBlueText",
        "windowBackgroundWhiteBlueText2",
        "windowBackgroundWhiteBlueText3",
        "windowBackgroundWhiteBlueText4",
        "windowBackgroundWhiteBlueText5",
        "windowBackgroundWhiteBlueText6",
        "windowBackgroundWhiteBlueText7",
        "windowBackgroundWhiteBlueButton",
        "windowBackgroundWhiteBlueIcon",
        "windowBackgroundWhiteLinkText",
        "windowBackgroundWhiteValueText",
        "windowBackgroundWhiteInputFieldActivated",
        "dialogTextBlue",
        "dialogTextBlue2",
        "dialogTextBlue4",
        "dialogTextLink",
        "dialogButton",
        "dialogInputFieldActivated",
        "dialogLineProgress",
        "progressCircle",
        "fastScrollActive",
        "contextProgressInner1",
        "contextProgressOuter1",
        "switchTrackChecked",
        "switch2TrackChecked",
        "switchTrackBlue",
        "switchTrackBlueChecked",
        "switchTrackBlueThumbChecked",
        "checkbox",
        "checkboxSquareBackground",
        "dialogCheckboxSquareBackground",
        "dialogRoundCheckBox",
        "radioBackgroundChecked",
        "dialogRadioBackgroundChecked",
        "windowBackgroundChecked",
        "player_buttonActive",
        "player_progress",
        "inappPlayerPlayPause",
        "chat_messageLinkIn",
        "chat_inReplyNameText",
        "chat_inReplyLine",
        "chat_inForwardedNameText",
        "chat_inSiteNameText",
        "chat_inViaBotNameText",
        "chat_inPreviewLine",
        "chat_inPreviewInstantText",
        "chat_inInstant",
        "chat_inQuote",
        "chat_inAudioProgress",
        "chat_inAudioSeekbarFill",
        "chat_inVoiceSeekbarFill",
        "chat_inFileProgress",
        "chat_inLoader",
        "chat_inContactBackground",
        "chat_inLocationBackground",
        "chat_inReactionButtonTextSelected",
        "chat_replyPanelLine",
        "chat_replyPanelName",
        "chat_topPanelLine",
        "chat_topPanelTitle",
        "chat_messagePanelSend",
        "chat_recordVoiceCancel",
        "chat_messagePanelCursor",
        "chat_TextSelectionCursor",
        "chat_addContact",
        "chat_fieldOverlayText",
        "chat_emojiPanelIconSelected",
        "chat_emojiPanelStickerPackSelectorLine",
        "chat_emojiPanelStickerSetNameHighlight",
        "chat_attachActiveTab",
        "chat_compact_progress",
        "chat_compact_outAccent",
        "chat_compact_outAccentIcon",
        "chat_compact_outCheck",
        "chat_compact_outReplyLine",
        "chat_compact_outReplyText",
        "chats_sentCheck",
        "chats_sentReadCheck",
        "chats_onlineCircle",
        "chats_verifiedBackground",
        "profile_verifiedBackground",
        "chats_actionMessage",
        "chats_attachMessage",
        "chats_nameMessage",
        "chats_nameMessage_threeLines",
        "telegram_color_dialogsLogo",
        "telegram_color_text",
        "picker_badge",
        "picker_enabledButton",
        "featuredStickers_addedIcon",
        "featuredStickers_unread",
        "groupcreate_cursor"
    };

    private static final String[] MONET_ACCENT_CONTAINER_KEYS = new String[] {
        "chats_actionBackground",
        "dialogFloatingButton",
        "profile_actionBackground",
        "chats_unreadCounter",
        "chats_tabUnreadActiveBackground",
        "chat_goDownButtonCounterBackground",
        "chat_recordedVoiceBackground",
        "chat_messagePanelVoiceBackground",
        "chat_attachCheckBoxBackground",
        "chat_reactionServiceButtonBackgroundSelected",
        "chat_outReactionButtonBackground",
        "share_linkBackground",
        "featuredStickers_addButton",
        "featuredStickers_addButton2",
        "telegram_color"
    };

    private static final String[] MONET_ACCENT_PRESSED_KEYS = new String[] {
        "chats_actionPressedBackground",
        "dialogFloatingButtonPressed",
        "profile_actionPressedBackground",
        "featuredStickers_addButtonPressed",
        "chat_recordedVoiceDarkerBackground"
    };

    // Icons/text rendered on MONET_ACCENT_CONTAINER_KEYS (saturated container background)
    private static final String[] MONET_ON_ACCENT_CONTAINER_KEYS = new String[] {
        "chats_actionIcon",
        "dialogFloatingIcon",
        "profile_actionIcon",
        "chats_unreadCounterText",
        "chat_goDownButtonCounter",
        "chat_attachCheckBoxCheck",
        "chat_recordedVoicePlayPause",
        "chat_reactionServiceButtonTextSelected",
        "share_icon",
        "share_linkText",
        "chat_messagePanelVoicePressed",
        "featuredStickers_buttonText"
    };

    // Icons/text rendered directly on MONET_ACCENT_KEYS (e.g. a1_200 pastel accent in dark mode)
    private static final String[] MONET_ON_ACCENT_KEYS = new String[] {
        "checkboxCheck",
        "checkboxSquareCheck",
        "dialogCheckboxSquareCheck",
        "dialogRoundCheckBoxCheck",
        "chats_verifiedCheck",
        "profile_verifiedCheck",
        "picker_badgeText"
    };

    private static final String[] MONET_SELECTION_KEYS = new String[] {
        "windowBackgroundWhiteLinkSelection",
        "dialogLinkSelection",
        "chat_linkSelectBackground",
        "chat_outLinkSelectBackground",
        "chat_inTextSelectionHighlight",
        "chat_outTextSelectionHighlight",
        "chat_selectedBackground",
        "chat_inReactionButtonBackground"
    };

    private VortexGramMonet() {}

    public static void registerThemeKeyClass(String keyClassName, String keyMethodName) {
        themeKeyClassName = keyClassName;
        themeKeyMethodName = keyMethodName;
        invalidate();
    }

    public static void invalidate() {
        mapsReady = false;
        lastSignature = 0;
        VortexGramChatList.invalidateTabCounterColorCache();
        Context ctx = VortexGramPrefs.getAppContext();
        if (ctx != null) {
            overridesActive = VortexGramPrefs.isAmoledBlack(ctx) || VortexGramPrefs.isMaterialYou(ctx);
        }
    }

    /**
     * Checks whether the system Material You (Monet) palette is active on this device.
     * Requires Android 12+ (API 31+) with resolvable system_accent1_500/system_neutral1_900.
     * On Samsung One UI devices, also checks Settings.System "wallpapertheme_state":
     * if explicitly 0 (Color Palette turned OFF in Samsung Settings), returns false.
     */
    public static boolean isSystemMonetActive(Context ctx) {
        if (ctx == null || Build.VERSION.SDK_INT < 31) {
            return false;
        }
        try {
            if ("samsung".equalsIgnoreCase(Build.MANUFACTURER)) {
                int state = Settings.System.getInt(ctx.getContentResolver(), "wallpapertheme_state", -1);
                if (state == 0) {
                    return false;
                }
            }
            Resources res = ctx.getResources();
            res.getColor(android.R.color.system_accent1_500, null);
            res.getColor(android.R.color.system_neutral1_900, null);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static void checkAndRefreshIfNeeded(Context ctx) {
        if (ctx == null) return;
        try {
            boolean amoled = VortexGramPrefs.isAmoledBlack(ctx);
            boolean monetPref = VortexGramPrefs.isMaterialYou(ctx);
            overridesActive = amoled || monetPref;
            if (!overridesActive) {
                mapsReady = true;
                darkColorMap = null;
                lightColorMap = null;
                return;
            }
            int sig = computeSignature(ctx, amoled, monetPref);
            if (!mapsReady || sig != lastSignature) {
                rebuildMaps(ctx, amoled, monetPref, sig);
            }
        } catch (Throwable t) {
            VortexGramLogManager.e(ctx, "[Monet] checkAndRefreshIfNeeded failed", t);
        }
    }

    public static int getThemeOverrideColor(int key, boolean isDark) {
        if (!overridesActive) return 0;
        try {
            if (!mapsReady) {
                Context ctx = VortexGramPrefs.getAppContext();
                if (ctx == null) return 0;
                checkAndRefreshIfNeeded(ctx);
            }
            SparseIntArray map = isDark ? darkColorMap : lightColorMap;
            return map != null ? map.get(key, 0) : 0;
        } catch (Throwable ignored) {
            return 0;
        }
    }

    public static Drawable getAmoledWallpaperDrawable() {
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx == null || !VortexGramPrefs.isAmoledBlack(ctx)) {
                return null;
            }
            ColorDrawable d = amoledWallpaperDrawable;
            if (d == null) {
                d = new ColorDrawable(0xFF000000);
                amoledWallpaperDrawable = d;
            }
            return d;
        } catch (Throwable ignored) {}
        return null;
    }

    private static int computeSignature(Context ctx, boolean amoled, boolean monetPref) {
        int sig = (amoled ? 1 : 0) | (monetPref ? 2 : 0);
        if (monetPref && isSystemMonetActive(ctx)) {
            sig |= 4;
            try {
                Resources res = ctx.getResources();
                int a1 = res.getColor(android.R.color.system_accent1_500, null);
                int a2 = res.getColor(android.R.color.system_accent2_500, null);
                int n1 = res.getColor(android.R.color.system_neutral1_900, null);
                sig = sig * 31 + a1;
                sig = sig * 31 + a2;
                sig = sig * 31 + n1;
            } catch (Throwable ignored) {}
        }
        return sig;
    }

    private static synchronized void rebuildMaps(Context ctx, boolean amoled, boolean monetPref, int sig) {
        if (mapsReady && sig == lastSignature) return;
        String clsName = themeKeyClassName;
        String mName = themeKeyMethodName;
        if (clsName == null || mName == null) {
            return;
        }
        try {
            Class<?> cls = Class.forName(clsName, false, ctx.getClassLoader());
            Method lookup = cls.getMethod(mName, String.class);

            boolean monetActive = monetPref && isSystemMonetActive(ctx);
            SparseIntArray darkMap = (amoled || monetActive) ? new SparseIntArray(220) : null;
            SparseIntArray lightMap = monetActive ? new SparseIntArray(220) : null;

            String logSummary;
            if (monetActive && Build.VERSION.SDK_INT >= 31) {
                Resources res = ctx.getResources();

                int a1_50  = res.getColor(android.R.color.system_accent1_50, null);
                int a1_100 = res.getColor(android.R.color.system_accent1_100, null);
                int a1_200 = res.getColor(android.R.color.system_accent1_200, null);
                int a1_400 = res.getColor(android.R.color.system_accent1_400, null);
                int a1_500 = res.getColor(android.R.color.system_accent1_500, null);
                int a1_600 = res.getColor(android.R.color.system_accent1_600, null);
                int a1_700 = res.getColor(android.R.color.system_accent1_700, null);
                int a1_800 = res.getColor(android.R.color.system_accent1_800, null);

                int a2_100 = res.getColor(android.R.color.system_accent2_100, null);
                int a2_200 = res.getColor(android.R.color.system_accent2_200, null);
                int a2_700 = res.getColor(android.R.color.system_accent2_700, null);
                int a2_800 = res.getColor(android.R.color.system_accent2_800, null);

                int n1_0   = res.getColor(android.R.color.system_neutral1_0, null);
                int n1_10  = res.getColor(android.R.color.system_neutral1_10, null);
                int n1_50  = res.getColor(android.R.color.system_neutral1_50, null);
                int n1_800 = res.getColor(android.R.color.system_neutral1_800, null);
                int n1_900 = res.getColor(android.R.color.system_neutral1_900, null);

                int n2_50  = res.getColor(android.R.color.system_neutral2_50, null);
                int n2_100 = res.getColor(android.R.color.system_neutral2_100, null);
                int n2_300 = res.getColor(android.R.color.system_neutral2_300, null);
                int n2_600 = res.getColor(android.R.color.system_neutral2_600, null);
                int n2_800 = res.getColor(android.R.color.system_neutral2_800, null);

                // --- DARK PALETTE (Monet Dark or Monet + AMOLED) ---
                int darkMainSurface = blend(n1_900, 0xFF000000, 0.25f);
                int darkGraySurface = blend(n1_900, 0xFF000000, 0.50f);
                int darkElevated = blend(n1_900, n1_800, 0.55f);
                int darkDivider = blend(n2_800, n1_900, 0.45f);

                putAll(lookup, darkMap, MONET_MAIN_SURFACE_KEYS, darkMainSurface);
                putAll(lookup, darkMap, MONET_DARK_ONLY_MAIN_SURFACE_KEYS, darkMainSurface);
                putAll(lookup, darkMap, MONET_GRAY_SURFACE_KEYS, darkGraySurface);
                putOne(lookup, darkMap, "voipgroup_searchBackground", darkGraySurface);
                putAll(lookup, darkMap, MONET_ELEVATED_SURFACE_KEYS, darkElevated);
                putOne(lookup, darkMap, "undo_background", darkElevated);
                putOne(lookup, darkMap, "undo_cancelColor", a1_200);
                putAll(lookup, darkMap, AMOLED_DIVIDER_KEYS, darkDivider);

                putOne(lookup, darkMap, "chat_serviceBackground", withAlpha(darkElevated, 0xCC));
                putOne(lookup, darkMap, "chat_serviceBackgroundSelected", withAlpha(a1_800, 0xD8));
                putOne(lookup, darkMap, "chat_wallpaper", darkGraySurface);
                putOne(lookup, darkMap, "chat_wallpaper_gradient_to", blend(darkMainSurface, a2_800, 0.22f));
                putOne(lookup, darkMap, "key_chat_wallpaper_gradient_to2", darkGraySurface);
                putOne(lookup, darkMap, "key_chat_wallpaper_gradient_to3", blend(darkMainSurface, a1_800, 0.16f));

                // Dark Accents & Controls (vibrant One UI / SBrowserX match + automatic WCAG 2.1 contrast)
                int darkInk = blend(a1_800, 0xFF0E0E12, 0.55f);
                int darkContainer = ensureContrastWithWhite(a1_500, 4.5f);
                int darkMutedCounter = ensureContrastWithWhite(n2_600, 4.5f);
                putAll(lookup, darkMap, MONET_ACCENT_KEYS, a1_200);
                putAll(lookup, darkMap, MONET_ACCENT_CONTAINER_KEYS, darkContainer);
                putAll(lookup, darkMap, MONET_ACCENT_PRESSED_KEYS, a1_400);
                putAll(lookup, darkMap, MONET_ON_ACCENT_CONTAINER_KEYS, bestOnColor(darkContainer, darkInk));
                putAll(lookup, darkMap, MONET_ON_ACCENT_KEYS, bestOnColor(a1_200, darkInk));
                putAll(lookup, darkMap, MONET_SELECTION_KEYS, withAlpha(a1_200, 0x33));
                putOne(lookup, darkMap, "chats_unreadCounterMuted", darkMutedCounter);
                putOne(lookup, darkMap, "chats_tabUnreadUnactiveBackground", darkMutedCounter);
                putOne(lookup, darkMap, "chat_inAudioSeekbar", withAlpha(a1_200, 0x4D));
                putOne(lookup, darkMap, "chat_inVoiceSeekbar", withAlpha(a1_200, 0x4D));
                putOne(lookup, darkMap, "chat_inAudioCacheSeekbar", withAlpha(a1_200, 0x33));

                // Dark Chat Bubbles
                int darkInBubble = amoled ? blend(0xFF0E0E0E, n1_800, 0.28f) : darkElevated;
                int darkOutBubble = a1_800;
                int darkOutBubbleGrad = blend(a1_800, a1_700, 0.65f);
                putOne(lookup, darkMap, "chat_inBubble", darkInBubble);
                putOne(lookup, darkMap, "chat_inBubbleSelected", blend(darkInBubble, a1_200, 0.18f));
                putOne(lookup, darkMap, "chat_outBubble", darkOutBubble);
                putOne(lookup, darkMap, "chat_outBubbleGradient", darkOutBubbleGrad);
                putOne(lookup, darkMap, "chat_outBubbleGradient2", blend(a1_800, a2_800, 0.45f));
                putOne(lookup, darkMap, "chat_outBubbleGradient3", darkOutBubbleGrad);
                putOne(lookup, darkMap, "chat_outBubbleSelected", blend(a1_700, a1_500, 0.28f));
                putOne(lookup, darkMap, "chat_messageLinkOut", a1_100);
                putOne(lookup, darkMap, "chat_outTimeText", a1_200);
                putOne(lookup, darkMap, "chat_outTimeSelectedText", a1_100);
                putOne(lookup, darkMap, "chat_outViews", a1_200);
                putOne(lookup, darkMap, "chat_outViewsSelected", a1_100);
                putOne(lookup, darkMap, "chat_outSentCheck", a1_200);
                putOne(lookup, darkMap, "chat_outSentCheckRead", a1_100);
                putOne(lookup, darkMap, "chat_outSentCheckSelected", a1_100);
                putOne(lookup, darkMap, "chat_outSentCheckReadSelected", a1_50);
                putOne(lookup, darkMap, "chat_outReplyLine", a1_100);
                putOne(lookup, darkMap, "chat_outReplyNameText", a1_100);
                putOne(lookup, darkMap, "chat_outForwardedNameText", a1_100);
                putOne(lookup, darkMap, "chat_outSiteNameText", a1_100);
                putOne(lookup, darkMap, "chat_outViaBotNameText", a1_100);
                putOne(lookup, darkMap, "chat_outPreviewLine", a1_100);
                putOne(lookup, darkMap, "chat_outQuote", a1_100);
                putOne(lookup, darkMap, "chat_outAudioDurationText", a1_200);
                putOne(lookup, darkMap, "chat_outAudioSeekbarFill", a1_100);
                putOne(lookup, darkMap, "chat_outVoiceSeekbarFill", a1_100);
                putOne(lookup, darkMap, "chat_outAudioSeekbar", withAlpha(a1_200, 0x55));
                putOne(lookup, darkMap, "chat_outVoiceSeekbar", withAlpha(a1_200, 0x55));
                putOne(lookup, darkMap, "chat_outAudioCacheSeekbar", withAlpha(a1_200, 0x38));
                putOne(lookup, darkMap, "chat_outLoader", a1_100);
                putOne(lookup, darkMap, "chat_outFileProgress", a1_100);
                putOne(lookup, darkMap, "chat_outContactBackground", a1_500);
                putOne(lookup, darkMap, "chat_outReactionButtonTextSelected", 0xFFFFFFFF);
                putOne(lookup, darkMap, "chat_compact_outBackground", darkOutBubble);

                // --- LIGHT PALETTE (Monet Light) ---
                putAll(lookup, lightMap, MONET_MAIN_SURFACE_KEYS, n1_10);
                putAll(lookup, lightMap, MONET_GRAY_SURFACE_KEYS, n2_50);
                putAll(lookup, lightMap, MONET_ELEVATED_SURFACE_KEYS, n1_0);
                putAll(lookup, lightMap, AMOLED_DIVIDER_KEYS, n2_100);
                // Bulletins / UndoView always render white undo_infoColor text even in light theme.
                putOne(lookup, lightMap, "undo_background", withAlpha(blend(n1_900, n1_800, 0.35f), 0xEE));
                putOne(lookup, lightMap, "undo_cancelColor", a1_200);

                putOne(lookup, lightMap, "chat_serviceBackground", withAlpha(a2_700, 0xAA));
                putOne(lookup, lightMap, "chat_serviceBackgroundSelected", withAlpha(a1_700, 0xCC));
                putOne(lookup, lightMap, "chat_wallpaper", blend(n2_50, a2_100, 0.35f));
                putOne(lookup, lightMap, "chat_wallpaper_gradient_to", blend(n2_100, a1_100, 0.30f));
                putOne(lookup, lightMap, "key_chat_wallpaper_gradient_to2", blend(n1_50, a2_100, 0.25f));
                putOne(lookup, lightMap, "key_chat_wallpaper_gradient_to3", blend(n2_50, a1_100, 0.25f));

                // Light Accents & Controls (vibrant One UI / SBrowserX match + automatic WCAG 2.1 contrast)
                int lightAccent = a1_500;
                int lightContainer = ensureContrastWithWhite(blend(a1_400, a1_500, 0.30f), 4.5f);
                int lightMutedCounter = ensureContrastWithWhite(blend(n2_300, n2_600, 0.70f), 4.5f);
                putAll(lookup, lightMap, MONET_ACCENT_KEYS, lightAccent);
                putAll(lookup, lightMap, MONET_ACCENT_CONTAINER_KEYS, lightContainer);
                putAll(lookup, lightMap, MONET_ACCENT_PRESSED_KEYS, a1_600);
                putAll(lookup, lightMap, MONET_ON_ACCENT_CONTAINER_KEYS, bestOnColor(lightContainer, darkInk));
                putAll(lookup, lightMap, MONET_ON_ACCENT_KEYS, bestOnColor(lightAccent, darkInk));
                putAll(lookup, lightMap, MONET_SELECTION_KEYS, withAlpha(a1_400, 0x2B));
                putOne(lookup, lightMap, "chats_unreadCounterMuted", lightMutedCounter);
                putOne(lookup, lightMap, "chats_tabUnreadUnactiveBackground", lightMutedCounter);
                putOne(lookup, lightMap, "chat_inAudioSeekbar", withAlpha(lightAccent, 0x40));
                putOne(lookup, lightMap, "chat_inVoiceSeekbar", withAlpha(lightAccent, 0x40));
                putOne(lookup, lightMap, "chat_inAudioCacheSeekbar", withAlpha(lightAccent, 0x28));

                // Light Chat Bubbles
                int lightOutBubble = a1_100;
                int lightOutBubbleGrad = blend(a1_100, a2_100, 0.50f);
                putOne(lookup, lightMap, "chat_inBubble", n1_0);
                putOne(lookup, lightMap, "chat_inBubbleSelected", blend(n1_0, a1_200, 0.28f));
                putOne(lookup, lightMap, "chat_outBubble", lightOutBubble);
                putOne(lookup, lightMap, "chat_outBubbleGradient", lightOutBubbleGrad);
                putOne(lookup, lightMap, "chat_outBubbleGradient2", blend(a1_100, a1_50, 0.50f));
                putOne(lookup, lightMap, "chat_outBubbleGradient3", lightOutBubbleGrad);
                putOne(lookup, lightMap, "chat_outBubbleSelected", a1_200);
                putOne(lookup, lightMap, "chat_messageLinkOut", a1_700);
                putOne(lookup, lightMap, "chat_outTimeText", a1_700);
                putOne(lookup, lightMap, "chat_outTimeSelectedText", a1_800);
                putOne(lookup, lightMap, "chat_outViews", a1_700);
                putOne(lookup, lightMap, "chat_outViewsSelected", a1_800);
                putOne(lookup, lightMap, "chat_outSentCheck", a1_700);
                putOne(lookup, lightMap, "chat_outSentCheckRead", a1_600);
                putOne(lookup, lightMap, "chat_outSentCheckSelected", a1_800);
                putOne(lookup, lightMap, "chat_outSentCheckReadSelected", a1_700);
                putOne(lookup, lightMap, "chat_outReplyLine", a1_600);
                putOne(lookup, lightMap, "chat_outReplyNameText", a1_700);
                putOne(lookup, lightMap, "chat_outForwardedNameText", a1_700);
                putOne(lookup, lightMap, "chat_outSiteNameText", a1_700);
                putOne(lookup, lightMap, "chat_outViaBotNameText", a1_700);
                putOne(lookup, lightMap, "chat_outPreviewLine", a1_600);
                putOne(lookup, lightMap, "chat_outQuote", a1_600);
                putOne(lookup, lightMap, "chat_outAudioDurationText", a1_700);
                putOne(lookup, lightMap, "chat_outAudioSeekbarFill", a1_600);
                putOne(lookup, lightMap, "chat_outVoiceSeekbarFill", a1_600);
                putOne(lookup, lightMap, "chat_outAudioSeekbar", withAlpha(a1_600, 0x44));
                putOne(lookup, lightMap, "chat_outVoiceSeekbar", withAlpha(a1_600, 0x44));
                putOne(lookup, lightMap, "chat_outAudioCacheSeekbar", withAlpha(a1_600, 0x2C));
                putOne(lookup, lightMap, "chat_outLoader", a1_600);
                putOne(lookup, lightMap, "chat_outFileProgress", a1_600);
                putOne(lookup, lightMap, "chat_outContactBackground", a1_600);
                putOne(lookup, lightMap, "chat_outReactionButtonTextSelected", 0xFFFFFFFF);
                putOne(lookup, lightMap, "chat_compact_outBackground", lightOutBubble);

                logSummary = "active=true amoled=" + amoled
                    + " a1=" + hexRgb(a1_500)
                    + " a2=" + hexRgb(a2_200)
                    + " n1=" + hexRgb(n1_900)
                    + " darkKeys=" + darkMap.size()
                    + " lightKeys=" + lightMap.size();
            } else if (monetPref) {
                if (Build.VERSION.SDK_INT < 31) {
                    logSummary = "skipped(sdk=" + Build.VERSION.SDK_INT + "<31) amoled=" + amoled;
                } else {
                    logSummary = "skipped(system_palette_off) amoled=" + amoled;
                }
            } else {
                logSummary = null;
            }

            // Apply AMOLED Black surface overrides on top of darkMap (wins over Monet surfaces, keeps Monet accents!)
            if (amoled && darkMap != null) {
                putAll(lookup, darkMap, AMOLED_PURE_BLACK_KEYS, 0xFF000000);
                putAll(lookup, darkMap, AMOLED_DEEP_GRAY_KEYS, 0xFF0E0E0E);
                putAll(lookup, darkMap, AMOLED_DIVIDER_KEYS, 0xFF1A1A1A);
                if (!monetActive) {
                    putOne(lookup, darkMap, "profile_actionBackground", 0xFF000000);
                }
                VortexGramLogManager.recordAmoledActive(ctx, darkMap.size());
            }

            darkColorMap = darkMap;
            lightColorMap = lightMap;
            lastSignature = sig;
            mapsReady = true;

            if (logSummary != null && !logSummary.equals(lastLoggedSummary)) {
                lastLoggedSummary = logSummary;
                VortexGramLogManager.i(ctx, "[Monet] " + logSummary);
            }
        } catch (Throwable t) {
            mapsReady = true;
            VortexGramLogManager.e(ctx, "[Monet] rebuildMaps failed", t);
        }
    }

    private static int resolveKey(Method lookup, String name) {
        try {
            Object res = lookup.invoke(null, name);
            if (res instanceof Integer) return (Integer) res;
        } catch (Throwable ignored) {}
        return -1;
    }

    private static void putOne(Method lookup, SparseIntArray map, String name, int color) {
        int id = resolveKey(lookup, name);
        if (id >= 0) map.put(id, color);
    }

    private static void putAll(Method lookup, SparseIntArray map, String[] names, int color) {
        for (String k : names) {
            int id = resolveKey(lookup, k);
            if (id >= 0) map.put(id, color);
        }
    }

    private static int blend(int c1, int c2, float ratio) {
        float inv = 1f - ratio;
        int a = Math.round(Color.alpha(c1) * inv + Color.alpha(c2) * ratio);
        int r = Math.round(Color.red(c1) * inv + Color.red(c2) * ratio);
        int g = Math.round(Color.green(c1) * inv + Color.green(c2) * ratio);
        int b = Math.round(Color.blue(c1) * inv + Color.blue(c2) * ratio);
        return Color.argb(a, r, g, b);
    }

    private static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | ((alpha & 0xFF) << 24);
    }

    /** W3C WCAG 2.1 relative luminance for opaque sRGB color. */
    private static double relativeLuminance(int color) {
        double r = linearizeChannel(Color.red(color) / 255.0);
        double g = linearizeChannel(Color.green(color) / 255.0);
        double b = linearizeChannel(Color.blue(color) / 255.0);
        return 0.2126 * r + 0.7152 * g + 0.0722 * b;
    }

    private static double linearizeChannel(double c) {
        return (c <= 0.03928) ? (c / 12.92) : Math.pow((c + 0.055) / 1.055, 2.4);
    }

    public static double contrastRatio(int c1, int c2) {
        double l1 = relativeLuminance(c1);
        double l2 = relativeLuminance(c2);
        double hi = Math.max(l1, l2);
        double lo = Math.min(l1, l2);
        return (hi + 0.05) / (lo + 0.05);
    }

    /** Automatically picks white or dark ink with higher WCAG 2.1 contrast against bgColor. */
    public static int bestOnColor(int bgColor, int darkInk) {
        double cWhite = contrastRatio(bgColor, 0xFFFFFFFF);
        double cDark = contrastRatio(bgColor, darkInk);
        return (cWhite >= cDark) ? 0xFFFFFFFF : darkInk;
    }

    /** Gently darkens an overly bright container tone until white text meets minRatio (e.g. 4.5:1). */
    private static int ensureContrastWithWhite(int color, float minRatio) {
        int cur = color | 0xFF000000;
        if (contrastRatio(cur, 0xFFFFFFFF) >= minRatio) return cur;
        for (int i = 1; i <= 14; i++) {
            int candidate = blend(cur, 0xFF101016, i * 0.06f);
            if (contrastRatio(candidate, 0xFFFFFFFF) >= minRatio) return candidate;
        }
        return blend(cur, 0xFF101016, 0.84f);
    }

    private static String hexRgb(int color) {
        return String.format("#%06X", color & 0x00FFFFFF);
    }
}
