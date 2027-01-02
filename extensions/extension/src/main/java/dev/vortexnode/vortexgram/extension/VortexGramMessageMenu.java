package dev.vortexnode.vortexgram.extension;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentValues;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.media.ThumbnailUtils;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.text.TextUtils;
import android.util.Size;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.nio.charset.StandardCharsets;
import java.util.Set;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Extended Message Context Menu (Stage 1 + Stage 2: Copy part of text, Copy photo(s) to clipboard
 * with multi-select album picker, Repeat message/album with/without author, Reply in PM from groups,
 * Local Bookmarks with jump-to-message manager, and clean sectioned Message details).
 * Invoked from ChatActivity.createMenu and ChatActivity.processSelectedOption.
 */
public final class VortexGramMessageMenu {

    public static final int OPTION_COPY_PART = 9001;
    public static final int OPTION_COPY_PHOTO = 9002;
    public static final int OPTION_DETAILS = 9003;
    public static final int OPTION_REPEAT = 9004;
    public static final int OPTION_REPLY_PM = 9005;
    public static final int OPTION_BOOKMARK = 9006;
    public static final int OPTION_HIDE_FOR_ME = 9007;
    // Must fit in signed byte (-128..127): ActionBarMenuItem lazy item stores id as byte
    public static final int OPTION_HEADER_ADD_TO_FOLDER = 124;
    private static volatile String sAddToFolderSheetClass;

    public static void registerAddToFolderSheet(String clsName) {
        if (clsName != null && !clsName.isEmpty()) sAddToFolderSheetClass = clsName;
    }

    public static final int OPTION_HEADER_BOOKMARKS = 125;
    public static final int OPTION_HEADER_TOGGLE_PINNED = 126;
    public static final int OPTION_HEADER_CLEAR_CACHE = VortexGramMediaTools.OPTION_CLEAR_CHAT_CACHE;
    private static final java.util.WeakHashMap<Object, Object> sPinnedToggleSubItems = new java.util.WeakHashMap<>();
    private static final java.util.WeakHashMap<Object, Boolean> sChatHasPinned = new java.util.WeakHashMap<>();
    private static volatile Method sGetDialogIdMethod;
    private static volatile boolean sDialogIdMethodResolved;

    // Positive non-resource sentinel IDs intercepted in ActionBarMenuSubItem.setTextAndIcon
    private static final int ICON_CUSTOM_COPY_PART = 0x7001;
    private static final int ICON_CUSTOM_COPY_PHOTO = 0x7002;
    private static final int ICON_CUSTOM_REPEAT = 0x7003;
    private static final int ICON_CUSTOM_REPLY_PM = 0x7004;
    private static final int ICON_CUSTOM_BOOKMARK_ADD = 0x7005;
    private static final int ICON_CUSTOM_BOOKMARK_REMOVE = 0x7006;
    private static final int ICON_CUSTOM_HIDE_FOR_ME = 0x7007;

    private static final String BOOKMARKS_FILE_NAME = "vortexgram_bookmarks.json";
    private static final String HIDDEN_MESSAGES_FILE_NAME = "vortexgram_hidden_messages.json";

    private static volatile String sSelectedObjectField;
    private static volatile String sSelectedGroupField;
    private static volatile String sGroupListField;
    private static volatile String sMessageOwnerField;
    private static volatile boolean sCreateMenuHooked;
    private static volatile boolean sProcessOptionHooked;
    private static volatile boolean sCustomIconHooked;
    private static volatile int sCustomIconHookCount;
    private static volatile String sChatActivityClassName;
    private static volatile String sReplyPanelMethodName;
    private static volatile String sForwardSelfMethodName;
    private static volatile String sHeaderItemFieldName;
    private static volatile String sAddSubItemMethodName;
    private static volatile String sSubItemSetTextMethodName;
    private static volatile String sSubItemSetIconMethodName;
    private static volatile String sSubItemSetVisMethodName;
    private static volatile String sScrollToMsgMethodName;
    private static volatile int sHeaderMenuHooks;
    private static volatile String sRemoveMsgsMethodName;
    private static volatile String sNotifCenterClassName;
    private static volatile String sMessagesDidLoadFieldName;
    private static volatile boolean sDidReceiveHooked;
    private static volatile int sMessagesDidLoadId = Integer.MIN_VALUE;
    private static volatile boolean sMessagesDidLoadResolved;
    private static volatile Method sRemoveMsgsMethod;
    private static volatile boolean sRemoveMsgsResolved;

    private static final Object HIDDEN_LOCK = new Object();
    private static final HashMap<Long, HashSet<Integer>> sHiddenMap = new HashMap<>();
    private static volatile boolean sHiddenLoaded;
    private static volatile int sHiddenTotalCount;

    private static volatile Method sFileProviderGetUriMethod;
    private static volatile boolean sFileProviderResolved;
    private static volatile Method sFileLoaderGetPathMsgMethod;
    private static volatile Method sFileLoaderGetPathAttachMethod;
    private static volatile Method sGetCurrentChatMethod;
    private static volatile Method sGetCurrentUserMethod;
    private static volatile boolean sChatGettersResolved;

    private VortexGramMessageMenu() {}

    public static void registerBridge(String packed) {
        if (packed == null) return;
        String[] parts = packed.split("\\|", -1);
        if (parts.length >= 1 && !parts[0].isEmpty()) sSelectedObjectField = parts[0];
        if (parts.length >= 2 && !parts[1].isEmpty()) sMessageOwnerField = parts[1];
        if (parts.length >= 3) sCreateMenuHooked = "1".equals(parts[2]);
        if (parts.length >= 4) sProcessOptionHooked = "1".equals(parts[3]);
        if (parts.length >= 5 && !parts[4].isEmpty()) sSelectedGroupField = parts[4];
        if (parts.length >= 6 && !parts[5].isEmpty()) sGroupListField = parts[5];
        if (parts.length >= 7 && !parts[6].isEmpty()) {
            try {
                sCustomIconHookCount = Integer.parseInt(parts[6]);
            } catch (Throwable ignored) {
                sCustomIconHookCount = "1".equals(parts[6]) ? 1 : 0;
            }
            sCustomIconHooked = sCustomIconHookCount > 0;
        }
        if (parts.length >= 8 && !parts[7].isEmpty()) sChatActivityClassName = parts[7];
        if (parts.length >= 9 && !parts[8].isEmpty()) sReplyPanelMethodName = parts[8];
        if (parts.length >= 10 && !parts[9].isEmpty()) sForwardSelfMethodName = parts[9];
        if (parts.length >= 11 && !parts[10].isEmpty()) sHeaderItemFieldName = parts[10];
        if (parts.length >= 12 && !parts[11].isEmpty()) sAddSubItemMethodName = parts[11];
        if (parts.length >= 13 && !parts[12].isEmpty()) sScrollToMsgMethodName = parts[12];
        if (parts.length >= 14 && !parts[13].isEmpty()) {
            try { sHeaderMenuHooks = Integer.parseInt(parts[13]); } catch (Throwable ignored) {}
        }
        if (parts.length >= 15 && !parts[14].isEmpty()) sRemoveMsgsMethodName = parts[14];
        if (parts.length >= 16 && !parts[15].isEmpty()) sNotifCenterClassName = parts[15];
        if (parts.length >= 17 && !parts[16].isEmpty()) sMessagesDidLoadFieldName = parts[16];
        if (parts.length >= 18) sDidReceiveHooked = "1".equals(parts[17]);
        if (parts.length >= 19 && !parts[18].isEmpty()) sSubItemSetTextMethodName = parts[18];
        if (parts.length >= 20 && !parts[19].isEmpty()) sSubItemSetIconMethodName = parts[19];
        if (parts.length >= 21 && !parts[20].isEmpty()) sSubItemSetVisMethodName = parts[20];
    }

    public static String getBridgeStatus() {
        String sel = sSelectedObjectField != null ? sSelectedObjectField : "null";
        String grp = sSelectedGroupField != null ? sSelectedGroupField : "null";
        String gl = sGroupListField != null ? sGroupListField : "null";
        String own = sMessageOwnerField != null ? sMessageOwnerField : "null";
        String rp = sReplyPanelMethodName != null ? sReplyPanelMethodName : "null";
        String fwd = sForwardSelfMethodName != null ? sForwardSelfMethodName : "null";
        String hm = (sHeaderItemFieldName != null ? sHeaderItemFieldName : "null")
            + "/" + (sAddSubItemMethodName != null ? sAddSubItemMethodName : "null")
            + "/" + (sScrollToMsgMethodName != null ? sScrollToMsgMethodName : "null")
            + ":" + sHeaderMenuHooks + "/2"
            + "(" + (sSubItemSetTextMethodName != null ? sSubItemSetTextMethodName : "null")
            + "/" + (sSubItemSetIconMethodName != null ? sSubItemSetIconMethodName : "null")
            + "/" + (sSubItemSetVisMethodName != null ? sSubItemSetVisMethodName : "null") + ")";
        String hide = (sRemoveMsgsMethodName != null ? sRemoveMsgsMethodName : "null")
            + "/" + (sNotifCenterClassName != null ? sNotifCenterClassName : "null")
            + "." + (sMessagesDidLoadFieldName != null ? sMessagesDidLoadFieldName : "null")
            + ":" + (sDidReceiveHooked ? 1 : 0);
        int hooks = (sCreateMenuHooked ? 1 : 0) + (sProcessOptionHooked ? 1 : 0);
        int ic = sCustomIconHookCount;
        boolean ok = sSelectedObjectField != null && sMessageOwnerField != null && hooks == 2;
        return (ok ? "ok" : "warn") + "(" + sel + "/" + grp + "/" + gl + "/" + own
            + ",hooks=" + hooks + "/2,ic=" + ic + ",rp=" + rp + ",fwd=" + fwd + ",hm=" + hm + ",hide=" + hide + ")";
    }

    /**
     * Hooked at index 0 of ActionBarMenuSubItem.setTextAndIcon(CharSequence, int, Drawable).
     * Returns an original 24dp Telegram-style vector Drawable for our sentinel icon IDs.
     */
    public static Drawable resolveCustomIcon(Object target, int iconResId) {
        if (iconResId < ICON_CUSTOM_COPY_PART || iconResId > ICON_CUSTOM_HIDE_FOR_ME) {
            return null;
        }
        Context ctx = (target instanceof View) ? ((View) target).getContext() : VortexGramPrefs.getAppContext();
        if (ctx == null) return null;
        final int sizePx = dp(ctx, 24);
        final int which = iconResId;
        return new Drawable() {
            private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            {
                strokePaint.setStyle(Paint.Style.STROKE);
                strokePaint.setColor(0xFFFFFFFF);
                strokePaint.setStrokeCap(Paint.Cap.ROUND);
                strokePaint.setStrokeJoin(Paint.Join.ROUND);

                fillPaint.setStyle(Paint.Style.FILL);
                fillPaint.setColor(0xFFFFFFFF);
            }

            @Override
            public void draw(Canvas canvas) {
                Rect b = getBounds();
                float w = b.width() > 0 ? b.width() : sizePx;
                float h = b.height() > 0 ? b.height() : sizePx;
                float s = Math.min(w, h) / 24f;
                float ox = b.left + (w - 24f * s) * 0.5f;
                float oy = b.top + (h - 24f * s) * 0.5f;

                canvas.save();
                canvas.translate(ox, oy);
                canvas.scale(s, s);
                strokePaint.setStrokeWidth(1.65f);

                if (which == ICON_CUSTOM_COPY_PHOTO) {
                    // Native fusion of Telegram msg_copy (back rounded L-corner) + msg_gallery (front photo frame with mountains, no arrow)
                    strokePaint.setStrokeWidth(1.72f);

                    // 1) Back rounded L-corner from msg_copy
                    Path backCorner = new Path();
                    backCorner.moveTo(3.4f, 15.8f);
                    backCorner.lineTo(3.4f, 6.2f);
                    backCorner.quadTo(3.4f, 3.4f, 6.2f, 3.4f);
                    backCorner.lineTo(15.2f, 3.4f);
                    canvas.drawPath(backCorner, strokePaint);

                    // 2) Front rounded square photo frame from msg_gallery
                    RectF frame = new RectF(6.8f, 6.8f, 20.6f, 20.6f);
                    canvas.drawRoundRect(frame, 2.8f, 2.8f, strokePaint);

                    // 3) Crisp two-peak mountains inside frame (matching msg_gallery geometry)
                    Path mountains = new Path();
                    mountains.moveTo(7.3f, 17.8f);
                    mountains.lineTo(10.7f, 13.7f);
                    mountains.lineTo(12.7f, 15.7f);
                    mountains.lineTo(15.6f, 12.2f);
                    mountains.lineTo(20.1f, 17.8f);
                    canvas.drawPath(mountains, strokePaint);
                } else if (which == ICON_CUSTOM_COPY_PART) {
                    // Text lines + I-beam text selection cursor
                    canvas.drawLine(3.6f, 6.6f, 13.6f, 6.6f, strokePaint);
                    canvas.drawLine(3.6f, 12.0f, 13.6f, 12.0f, strokePaint);
                    canvas.drawLine(3.6f, 17.4f, 10.4f, 17.4f, strokePaint);

                    canvas.drawLine(17.9f, 5.4f, 17.9f, 18.6f, strokePaint);
                    Path topSerif = new Path();
                    topSerif.moveTo(15.6f, 4.6f);
                    topSerif.quadTo(17.9f, 5.8f, 20.2f, 4.6f);
                    canvas.drawPath(topSerif, strokePaint);

                    Path botSerif = new Path();
                    botSerif.moveTo(15.6f, 19.4f);
                    botSerif.quadTo(17.9f, 18.2f, 20.2f, 19.4f);
                    canvas.drawPath(botSerif, strokePaint);
                } else if (which == ICON_CUSTOM_REPEAT) {
                    // Rounded repeat loop arrows
                    Path top = new Path();
                    top.moveTo(4.2f, 11.2f);
                    top.lineTo(4.2f, 9.2f);
                    top.quadTo(4.2f, 6.4f, 7.0f, 6.4f);
                    top.lineTo(19.2f, 6.4f);
                    canvas.drawPath(top, strokePaint);

                    Path topHead = new Path();
                    topHead.moveTo(16.4f, 3.8f);
                    topHead.lineTo(19.4f, 6.4f);
                    topHead.lineTo(16.4f, 9.0f);
                    canvas.drawPath(topHead, strokePaint);

                    Path bot = new Path();
                    bot.moveTo(19.8f, 12.8f);
                    bot.lineTo(19.8f, 14.8f);
                    bot.quadTo(19.8f, 17.6f, 17.0f, 17.6f);
                    bot.lineTo(4.8f, 17.6f);
                    canvas.drawPath(bot, strokePaint);

                    Path botHead = new Path();
                    botHead.moveTo(7.6f, 15.0f);
                    botHead.lineTo(4.6f, 17.6f);
                    botHead.lineTo(7.6f, 20.2f);
                    canvas.drawPath(botHead, strokePaint);
                } else if (which == ICON_CUSTOM_REPLY_PM) {
                    // Curved reply arrow on left + user silhouette on right
                    Path arrow = new Path();
                    arrow.moveTo(6.8f, 6.2f);
                    arrow.lineTo(3.4f, 9.4f);
                    arrow.lineTo(6.8f, 12.6f);
                    canvas.drawPath(arrow, strokePaint);

                    Path tail = new Path();
                    tail.moveTo(3.8f, 9.4f);
                    tail.lineTo(8.4f, 9.4f);
                    tail.quadTo(11.0f, 9.4f, 11.0f, 12.4f);
                    tail.lineTo(11.0f, 14.0f);
                    canvas.drawPath(tail, strokePaint);

                    // User head and shoulders
                    canvas.drawCircle(16.2f, 9.0f, 2.7f, strokePaint);
                    Path shoulders = new Path();
                    shoulders.moveTo(11.8f, 19.2f);
                    shoulders.quadTo(12.2f, 14.8f, 16.2f, 14.8f);
                    shoulders.quadTo(20.2f, 14.8f, 20.6f, 19.2f);
                    canvas.drawPath(shoulders, strokePaint);
                } else if (which == ICON_CUSTOM_HIDE_FOR_ME) {
                    // Eye-off icon matching Telegram 24dp stroke style
                    Path upperLid = new Path();
                    upperLid.moveTo(2.8f, 12.0f);
                    upperLid.quadTo(12.0f, 3.8f, 21.2f, 12.0f);
                    canvas.drawPath(upperLid, strokePaint);

                    Path lowerLid = new Path();
                    lowerLid.moveTo(2.8f, 12.0f);
                    lowerLid.quadTo(12.0f, 20.2f, 21.2f, 12.0f);
                    canvas.drawPath(lowerLid, strokePaint);

                    canvas.drawCircle(12.0f, 12.0f, 2.7f, strokePaint);
                    canvas.drawLine(4.0f, 4.0f, 20.0f, 20.0f, strokePaint);
                } else {
                    // Bookmark ribbon (outlined for Add, filled for Remove)
                    Path ribbon = new Path();
                    ribbon.moveTo(6.2f, 5.4f);
                    ribbon.quadTo(6.2f, 3.6f, 8.0f, 3.6f);
                    ribbon.lineTo(16.0f, 3.6f);
                    ribbon.quadTo(17.8f, 3.6f, 17.8f, 5.4f);
                    ribbon.lineTo(17.8f, 20.2f);
                    ribbon.lineTo(12.0f, 16.3f);
                    ribbon.lineTo(6.2f, 20.2f);
                    ribbon.close();
                    if (which == ICON_CUSTOM_BOOKMARK_REMOVE) {
                        canvas.drawPath(ribbon, fillPaint);
                    } else {
                        canvas.drawPath(ribbon, strokePaint);
                    }
                }

                canvas.restore();
            }

            @Override
            public void setAlpha(int alpha) {
                strokePaint.setAlpha(alpha);
                fillPaint.setAlpha(alpha);
                invalidateSelf();
            }

            @Override
            public void setColorFilter(ColorFilter colorFilter) {
                strokePaint.setColorFilter(colorFilter);
                fillPaint.setColorFilter(colorFilter);
                invalidateSelf();
            }

            @Override
            @SuppressWarnings("deprecation")
            public int getOpacity() {
                return PixelFormat.TRANSLUCENT;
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

    /**
     * Hooked at options.isEmpty() in ChatActivity.createMenu.
     */
    @SuppressWarnings("unchecked")
    public static void onCreateMenu(Object chatActivity, ArrayList<CharSequence> items,
                                    ArrayList<Integer> options, ArrayList<Integer> icons) {
        if (chatActivity == null || items == null || options == null || icons == null) return;
        Context ctx = resolveContext(chatActivity);
        if (ctx == null) {
            ctx = VortexGramPrefs.getAppContext();
            if (ctx == null) return;
        }

        boolean wantCopyPart = VortexGramPrefs.isMsgMenuCopyPartEnabled(ctx);
        boolean wantCopyPhoto = VortexGramPrefs.isMsgMenuCopyPhotoEnabled(ctx);
        boolean wantRepeat = VortexGramPrefs.isMsgMenuRepeatEnabled(ctx);
        boolean wantReplyPm = VortexGramPrefs.isMsgMenuReplyPmEnabled(ctx);
        boolean wantBookmarks = VortexGramPrefs.isMsgMenuBookmarksEnabled(ctx);
        boolean wantHideForMe = VortexGramPrefs.isMsgMenuHideForMeEnabled(ctx);
        boolean wantDetails = VortexGramPrefs.isMsgMenuDetailsEnabled(ctx);
        if (!wantCopyPart && !wantCopyPhoto && !wantRepeat && !wantReplyPm && !wantBookmarks && !wantHideForMe && !wantDetails) {
            VortexGramLogManager.d(ctx, "MessageMenu: createMenu skip(allOff, existing=" + options.size() + ")");
            return;
        }

        try {
            Object msgObj = getSelectedMessageObject(chatActivity);
            Object owner = extractMessageOwner(msgObj);
            if (owner == null) {
                VortexGramLogManager.w(ctx, "MessageMenu: onCreateMenu owner=null (msgObj=" + (msgObj != null) + ")");
                return;
            }

            int msgId = getIntField(owner, "id", 0);
            long dialogId = resolveDialogId(chatActivity, owner);
            List<Object> groupMsgs = getSelectedGroupMessages(chatActivity);
            int albumSize = groupMsgs.size();
            String text = extractMessageText(chatActivity, owner);
            boolean hasText = text != null && !text.trim().isEmpty();
            List<Object> albumPhotos = collectAlbumPhotoOwners(chatActivity, owner);
            boolean hasCopyablePhoto = !albumPhotos.isEmpty();
            boolean isVideo = isVideoOrGifMessage(owner);
            long replyPmUserId = wantReplyPm ? resolveReplyPmTargetUserId(chatActivity, owner) : 0L;

            VortexGramLogManager.recordMsgMenuOpened();
            StringBuilder diag = new StringBuilder();
            int injectedCount = 0;

            if (wantCopyPart) {
                if (hasText) {
                    items.add(VortexGramLocales.t(ctx, "msg_menu_copy_part"));
                    options.add(OPTION_COPY_PART);
                    icons.add(sCustomIconHooked
                        ? ICON_CUSTOM_COPY_PART
                        : resolveDrawableId(ctx, "msg_copy", 0x7f08057b));
                    injectedCount++;
                    diag.append("copyPart ");
                } else {
                    diag.append("copyPart:skip(emptyText) ");
                }
            }

            if (wantCopyPhoto) {
                if (hasCopyablePhoto) {
                    items.add(VortexGramLocales.t(ctx, "msg_menu_copy_photo"));
                    options.add(OPTION_COPY_PHOTO);
                    icons.add(sCustomIconHooked
                        ? ICON_CUSTOM_COPY_PHOTO
                        : resolveDrawableId(ctx, "msg_copy", 0x7f08057b));
                    injectedCount++;
                    diag.append("copyPhoto(").append(albumPhotos.size()).append(") ");
                } else {
                    diag.append("copyPhoto:skip(notPhoto) ");
                }
            }

            if (wantRepeat) {
                if (msgObj != null && sForwardSelfMethodName != null && !isServiceMessage(owner)) {
                    items.add(VortexGramLocales.t(ctx, "msg_menu_repeat"));
                    options.add(OPTION_REPEAT);
                    icons.add(sCustomIconHooked
                        ? ICON_CUSTOM_REPEAT
                        : resolveDrawableId(ctx, "msg_forward", 0x7f08059e));
                    injectedCount++;
                    diag.append("repeat ");
                } else {
                    diag.append("repeat:skip ");
                }
            }

            if (wantReplyPm) {
                if (replyPmUserId > 0L && sReplyPanelMethodName != null && sChatActivityClassName != null) {
                    items.add(VortexGramLocales.t(ctx, "msg_menu_reply_pm"));
                    options.add(OPTION_REPLY_PM);
                    icons.add(sCustomIconHooked
                        ? ICON_CUSTOM_REPLY_PM
                        : resolveDrawableId(ctx, "msg_reply", 0x7f0805f7));
                    injectedCount++;
                    diag.append("replyPm(").append(replyPmUserId).append(") ");
                }
            }

            if (wantBookmarks && dialogId != 0L && msgId > 0) {
                boolean bookmarked = isBookmarked(ctx, dialogId, msgId);
                items.add(VortexGramLocales.t(ctx, bookmarked ? "msg_menu_bookmark_remove" : "msg_menu_bookmark_add"));
                options.add(OPTION_BOOKMARK);
                icons.add(sCustomIconHooked
                    ? (bookmarked ? ICON_CUSTOM_BOOKMARK_REMOVE : ICON_CUSTOM_BOOKMARK_ADD)
                    : resolveDrawableId(ctx, "msg_saved", 0x7f080601));
                injectedCount++;
                diag.append(bookmarked ? "bmRemove " : "bmAdd ");
            }

            if (wantHideForMe && dialogId != 0L && msgId > 0 && !isServiceMessage(owner)) {
                items.add(VortexGramLocales.t(ctx, "msg_menu_hide_for_me"));
                options.add(OPTION_HIDE_FOR_ME);
                icons.add(sCustomIconHooked
                    ? ICON_CUSTOM_HIDE_FOR_ME
                    : resolveDrawableId(ctx, "msg_delete", 0x7f080582));
                injectedCount++;
                diag.append("hideForMe ");
            }

            if (wantDetails) {
                items.add(VortexGramLocales.t(ctx, "msg_menu_details"));
                options.add(OPTION_DETAILS);
                icons.add(resolveDrawableId(ctx, "msg_info", 0x7f0805cd));
                injectedCount++;
                diag.append("details ");
            }

            if (injectedCount > 0) {
                VortexGramLogManager.recordMsgMenuInjected(injectedCount);
            }
            VortexGramLogManager.d(ctx, "MessageMenu: opened msgId=" + msgId
                + " dialog=" + dialogId + " album=" + albumSize + " photos=" + albumPhotos.size()
                + " hasText=" + hasText + " isPhoto=" + hasCopyablePhoto + " isVideo=" + isVideo
                + " injected=" + injectedCount + " [" + diag.toString().trim() + "]");
            if (injectedCount > 0) {
                schedulePopupScrollFix(chatActivity, ctx, options.size());
            }
        } catch (Throwable t) {
            VortexGramLogManager.e(ctx, "MessageMenu: onCreateMenu failed", t);
        }
    }

    private static volatile java.util.List<Field> sChatPopupWindowFields;
    private static volatile Class<?> sChatPopupFieldsOwner;

    private static java.util.List<Field> getPopupWindowFields(Class<?> cls) {
        if (sChatPopupWindowFields != null && sChatPopupFieldsOwner == cls) {
            return sChatPopupWindowFields;
        }
        ArrayList<Field> list = new ArrayList<Field>();
        Class<?> cur = cls;
        while (cur != null && cur != Object.class) {
            try {
                for (Field f : cur.getDeclaredFields()) {
                    if (PopupWindow.class.isAssignableFrom(f.getType())) {
                        f.setAccessible(true);
                        list.add(f);
                    }
                }
            } catch (Throwable ignored) {}
            cur = cur.getSuperclass();
        }
        sChatPopupFieldsOwner = cls;
        sChatPopupWindowFields = list;
        return list;
    }

    private static ScrollView findTallestScrollView(View root, int depth) {
        if (root == null || depth > 8) return null;
        if (root instanceof ScrollView) {
            ScrollView sv = (ScrollView) root;
            if (sv.getChildCount() > 0) return sv;
        }
        if (root instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) root;
            ScrollView best = null;
            int bestH = -1;
            for (int i = 0; i < vg.getChildCount(); i++) {
                ScrollView cand = findTallestScrollView(vg.getChildAt(i), depth + 1);
                if (cand != null) {
                    int h = Math.max(cand.getHeight(), cand.getMeasuredHeight());
                    if (best == null || h > bestH) {
                        best = cand;
                        bestH = h;
                    }
                }
            }
            return best;
        }
        return null;
    }

    private static void schedulePopupScrollFix(final Object chatActivity, final Context ctx, final int itemCount) {
        try {
            final Handler h = new Handler(Looper.getMainLooper());
            final int[] delays = new int[] { 16, 80, 180 };
            final boolean[] done = new boolean[] { false };
            for (int d : delays) {
                h.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        if (done[0]) return;
                        if (tryFixActivePopupScroll(chatActivity, ctx, itemCount)) {
                            done[0] = true;
                        }
                    }
                }, d);
            }
        } catch (Throwable ignored) {}
    }

    private static boolean tryFixActivePopupScroll(Object chatActivity, Context ctx, int itemCount) {
        try {
            if (chatActivity == null) return true;
            Activity act = resolveActivity(chatActivity);
            if (act == null || act.isFinishing() || (Build.VERSION.SDK_INT >= 17 && act.isDestroyed())) {
                return true;
            }
            java.util.List<Field> pwFields = getPopupWindowFields(chatActivity.getClass());
            PopupWindow activePw = null;
            for (int i = 0; i < pwFields.size(); i++) {
                try {
                    Object val = pwFields.get(i).get(chatActivity);
                    if (val instanceof PopupWindow) {
                        PopupWindow pw = (PopupWindow) val;
                        if (pw.isShowing() && pw.getContentView() != null) {
                            activePw = pw;
                            break;
                        }
                    }
                } catch (Throwable ignored) {}
            }
            if (activePw == null) return false;

            View content = activePw.getContentView();
            ScrollView sv = findTallestScrollView(content, 0);
            if (sv == null) {
                VortexGramLogManager.d(ctx, "MessageMenu: scrollFix noScrollView root="
                    + content.getClass().getSimpleName() + " h=" + content.getHeight() + " items=" + itemCount);
                return true;
            }

            int svH = sv.getHeight();
            if (svH <= 0) return false; // Wait for next layout pass

            View decor = act.getWindow() != null ? act.getWindow().getDecorView() : null;
            if (decor == null) return true;
            Rect vis = new Rect();
            decor.getWindowVisibleDisplayFrame(vis);
            int decorH = decor.getHeight();
            int bottomLimit = vis.bottom > 0 ? vis.bottom : decorH;
            if (Build.VERSION.SDK_INT >= 30) {
                try {
                    WindowInsets insets = decor.getRootWindowInsets();
                    if (insets != null) {
                        int navBottom = insets.getInsets(
                            WindowInsets.Type.navigationBars() | WindowInsets.Type.displayCutout()).bottom;
                        if (decorH > 0 && navBottom > 0) {
                            bottomLimit = Math.min(bottomLimit, decorH - navBottom);
                        }
                    }
                } catch (Throwable ignored) {}
            }

            float density = ctx.getResources().getDisplayMetrics().density;
            int padBottom = Math.round(12f * density);
            int minSvH = Math.round(140f * density);
            int[] loc = new int[2];
            sv.getLocationOnScreen(loc);
            int svTop = loc[1];
            View child = sv.getChildAt(0);
            int childH = child != null ? Math.max(child.getHeight(), child.getMeasuredHeight()) : 0;
            int maxAllowedBottom = bottomLimit - padBottom;
            int maxSvH = maxAllowedBottom - svTop;

            if (maxSvH >= minSvH && (svH > maxSvH || (svTop + childH) > maxAllowedBottom)) {
                ViewGroup.LayoutParams lp = sv.getLayoutParams();
                if (lp != null && lp.height != maxSvH) {
                    lp.height = maxSvH;
                    sv.setLayoutParams(lp);
                }
                sv.setVerticalScrollBarEnabled(true);
                sv.setNestedScrollingEnabled(true);
                sv.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
                sv.setOnTouchListener(new View.OnTouchListener() {
                    @Override
                    public boolean onTouch(View v, MotionEvent ev) {
                        int a = ev.getActionMasked();
                        if (a == MotionEvent.ACTION_DOWN || a == MotionEvent.ACTION_MOVE) {
                            if (v.getParent() != null) {
                                v.getParent().requestDisallowInterceptTouchEvent(true);
                            }
                        }
                        return false;
                    }
                });
                sv.requestLayout();
                content.requestLayout();
                VortexGramLogManager.d(ctx, "MessageMenu: scrollFix applied svH=" + svH + "->" + maxSvH
                    + " childH=" + childH + " top=" + svTop + " bottomLimit=" + bottomLimit + " items=" + itemCount);
            }
            return true;
        } catch (Throwable t) {
            VortexGramLogManager.w(ctx, "MessageMenu: scrollFix error: " + t.getMessage());
            return true;
        }
    }

    /**
     * Hooked at index 0 of ChatActivity.processSelectedOption(I)V.
     * Returns true if handled (caller returns immediately).
     */
    public static boolean onOptionSelected(Object chatActivity, int option) {
        if (option != OPTION_COPY_PART && option != OPTION_COPY_PHOTO && option != OPTION_DETAILS
                && option != OPTION_REPEAT && option != OPTION_REPLY_PM && option != OPTION_BOOKMARK
                && option != OPTION_HIDE_FOR_ME) {
            return false;
        }
        Activity activity = resolveActivity(chatActivity);
        Context ctx = activity != null ? activity : resolveContext(chatActivity);
        if (ctx == null) return true;

        try {
            Object msgObj = getSelectedMessageObject(chatActivity);
            Object owner = extractMessageOwner(msgObj);
            int msgId = owner != null ? getIntField(owner, "id", 0) : 0;
            VortexGramLogManager.d(ctx, "MessageMenu: selected opt=" + option + " msgId=" + msgId);

            if (owner == null) {
                VortexGramLogManager.w(ctx, "MessageMenu: selected opt=" + option + " but owner=null");
                return true;
            }

            if (option == OPTION_COPY_PART) {
                if (activity != null) {
                    showCopyPartDialog(chatActivity, activity, owner);
                }
                return true;
            }
            if (option == OPTION_COPY_PHOTO) {
                handleCopyPhotoAction(chatActivity, activity, ctx, owner);
                return true;
            }
            if (option == OPTION_REPEAT) {
                handleRepeatAction(chatActivity, ctx, msgObj, owner);
                return true;
            }
            if (option == OPTION_REPLY_PM) {
                handleReplyInPmAction(chatActivity, ctx, msgObj, owner);
                return true;
            }
            if (option == OPTION_BOOKMARK) {
                handleToggleBookmarkAction(chatActivity, ctx, owner);
                return true;
            }
            if (option == OPTION_HIDE_FOR_ME) {
                handleHideForMeAction(chatActivity, ctx, owner);
                return true;
            }
            if (option == OPTION_DETAILS) {
                if (activity != null) {
                    showDetailsDialog(chatActivity, activity, owner);
                }
                return true;
            }
        } catch (Throwable t) {
            VortexGramLogManager.e(ctx, "MessageMenu: onOptionSelected opt=" + option + " failed", t);
        }
        return true;
    }

    // ==================== 1. Copy Part of Text ====================

    private static void showCopyPartDialog(Object chatActivity, final Activity activity, Object owner) {
        final String text = extractMessageText(chatActivity, owner);
        if (text == null || text.trim().isEmpty()) {
            showToast(activity, VortexGramLocales.t(activity, "msg_menu_no_text"));
            return;
        }
        VortexGramLogManager.recordMsgMenuCopyPart();
        VortexGramLogManager.d(activity, "MessageMenu.copyPart: opened len=" + text.length());

        final boolean dark = isDarkTheme(activity);
        final boolean amoled = dark && VortexGramPrefs.isAmoledBlack(activity);
        final int bgColor = amoled ? 0xFF000000 : (dark ? 0xFF1E242B : 0xFFFFFFFF);
        final int textColor = dark ? 0xFFF1F5F9 : 0xFF111827;
        final int subColor = dark ? 0xFF94A3B8 : 0xFF64748B;
        final int cardBg = amoled ? 0xFF121519 : (dark ? 0xFF262E38 : 0xFFF3F4F6);
        final int accent = 0xFF3B82F6;

        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(activity, 20), dp(activity, 18), dp(activity, 20), dp(activity, 14));
        root.setBackground(roundRect(bgColor, dp(activity, 18)));

        TextView titleTv = new TextView(activity);
        titleTv.setText(VortexGramLocales.t(activity, "msg_menu_copy_part"));
        titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        titleTv.setTypeface(Typeface.DEFAULT_BOLD);
        titleTv.setTextColor(textColor);
        root.addView(titleTv);

        TextView hintTv = new TextView(activity);
        hintTv.setText(VortexGramLocales.t(activity, "msg_menu_copy_part_hint"));
        hintTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        hintTv.setTextColor(subColor);
        LinearLayout.LayoutParams hintLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hintLp.topMargin = dp(activity, 4);
        hintLp.bottomMargin = dp(activity, 12);
        root.addView(hintTv, hintLp);

        ScrollView scroll = new ScrollView(activity);
        scroll.setBackground(roundRect(cardBg, dp(activity, 12)));
        int pad = dp(activity, 14);
        scroll.setPadding(pad, pad, pad, pad);

        TextView bodyTv = new TextView(activity);
        bodyTv.setText(text);
        bodyTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
        bodyTv.setTextColor(textColor);
        bodyTv.setTextIsSelectable(true);
        bodyTv.setLineSpacing(dp(activity, 3), 1.0f);
        scroll.addView(bodyTv, new ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        int maxH = Math.min(dp(activity, 380),
            (int) (activity.getResources().getDisplayMetrics().heightPixels * 0.52f));
        LinearLayout.LayoutParams scrollLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        scrollLp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
        root.addView(scroll, scrollLp);
        scroll.post(() -> {
            if (scroll.getHeight() > maxH) {
                ViewGroup.LayoutParams lp = scroll.getLayoutParams();
                lp.height = maxH;
                scroll.setLayoutParams(lp);
            }
        });

        LinearLayout btnRow = new LinearLayout(activity);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams btnRowLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        btnRowLp.topMargin = dp(activity, 14);
        root.addView(btnRow, btnRowLp);

        AlertDialog.Builder builder = new AlertDialog.Builder(activity);
        builder.setView(root);
        final AlertDialog dialog = builder.create();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        }

        TextView copyAllBtn = makeDialogButton(activity, VortexGramLocales.t(activity, "msg_menu_copy_all"), accent, false);
        copyAllBtn.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            copyPlainText(activity, text);
            VortexGramLogManager.d(activity, "MessageMenu.copyPart: copiedAll len=" + text.length());
            showToast(activity, VortexGramLocales.t(activity, "msg_menu_copied"));
            dialog.dismiss();
        });
        btnRow.addView(copyAllBtn);

        TextView closeBtn = makeDialogButton(activity, VortexGramLocales.t(activity, "msg_menu_close"), subColor, false);
        LinearLayout.LayoutParams closeLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        closeLp.leftMargin = dp(activity, 8);
        closeBtn.setOnClickListener(v -> dialog.dismiss());
        btnRow.addView(closeBtn, closeLp);

        dialog.show();
    }

    // ==================== 2. Copy Photo(s) to Clipboard (+ Multi-Select Album Picker) ====================

    private static void handleCopyPhotoAction(Object chatActivity, Activity activity, Context ctx, Object selectedOwner) {
        List<Object> albumPhotos = collectAlbumPhotoOwners(chatActivity, selectedOwner);
        if (albumPhotos.isEmpty()) {
            showToast(ctx, VortexGramLocales.t(ctx, "msg_menu_copy_photo_failed"));
            return;
        }
        if (albumPhotos.size() == 1 || activity == null) {
            copyPhotosToClipboard(chatActivity, ctx, Collections.singletonList(albumPhotos.get(0)));
            return;
        }
        int selectedMsgId = getIntField(selectedOwner, "id", 0);
        showAlbumPhotoPickerDialog(chatActivity, activity, albumPhotos, selectedMsgId);
    }

    private static void showAlbumPhotoPickerDialog(final Object chatActivity, final Activity activity,
                                                   final List<Object> photos, final int selectedMsgId) {
        VortexGramLogManager.d(activity, "MessageMenu.copyPhoto: album picker count=" + photos.size()
            + " selectedMsgId=" + selectedMsgId);

        final boolean dark = isDarkTheme(activity);
        final boolean amoled = dark && VortexGramPrefs.isAmoledBlack(activity);
        final int bgColor = amoled ? 0xFF000000 : (dark ? 0xFF1E242B : 0xFFFFFFFF);
        final int textColor = dark ? 0xFFF1F5F9 : 0xFF111827;
        final int subColor = dark ? 0xFF94A3B8 : 0xFF64748B;
        final int tileBg = amoled ? 0xFF121519 : (dark ? 0xFF262E38 : 0xFFE5E7EB);
        final int accent = 0xFF3B82F6;

        final Set<Integer> selectedIndices = new HashSet<>();
        for (int i = 0; i < photos.size(); i++) {
            int pid = getIntField(photos.get(i), "id", 0);
            if (pid != 0 && pid == selectedMsgId) {
                selectedIndices.add(i);
                break;
            }
        }

        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(activity, 18), dp(activity, 16), dp(activity, 18), dp(activity, 12));
        root.setBackground(roundRect(bgColor, dp(activity, 18)));

        TextView titleTv = new TextView(activity);
        titleTv.setText(VortexGramLocales.t(activity, "msg_menu_pick_photo_title"));
        titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17.5f);
        titleTv.setTypeface(Typeface.DEFAULT_BOLD);
        titleTv.setTextColor(textColor);
        root.addView(titleTv);

        TextView hintTv = new TextView(activity);
        hintTv.setText(VortexGramLocales.t(activity, "msg_menu_pick_photo_hint"));
        hintTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        hintTv.setTextColor(subColor);
        LinearLayout.LayoutParams hintLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hintLp.topMargin = dp(activity, 3);
        hintLp.bottomMargin = dp(activity, 12);
        root.addView(hintTv, hintLp);

        AlertDialog.Builder builder = new AlertDialog.Builder(activity);
        builder.setView(root);
        final AlertDialog dialog = builder.create();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        }

        ScrollView scroll = new ScrollView(activity);
        LinearLayout grid = new LinearLayout(activity);
        grid.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(grid, new ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        int gap = dp(activity, 8);
        int tileHeight = dp(activity, 126);
        final List<Bitmap> bitmapsToRecycle = new ArrayList<>();
        final FrameLayout[] tileViews = new FrameLayout[photos.size()];
        final TextView[] checkBadges = new TextView[photos.size()];
        final TextView[] numBadges = new TextView[photos.size()];

        // Bottom controls declared before tile click handlers
        final TextView selectAllBtn = makeDialogButton(activity, VortexGramLocales.t(activity, "msg_menu_select_all"), accent, false);
        final TextView copyBtn = makeDialogButton(activity, VortexGramLocales.t(activity, "msg_menu_copy_selected"), accent, true);

        final Runnable refreshUi = new Runnable() {
            @Override
            public void run() {
                int count = selectedIndices.size();
                boolean allSelected = (count == photos.size());
                selectAllBtn.setText(VortexGramLocales.t(activity, allSelected ? "msg_menu_deselect_all" : "msg_menu_select_all"));
                String copyLabel = VortexGramLocales.t(activity, "msg_menu_copy_selected");
                copyBtn.setText(count > 0 ? (copyLabel + " (" + count + ")") : copyLabel);
                copyBtn.setAlpha(count > 0 ? 1.0f : 0.42f);
                copyBtn.setEnabled(count > 0);

                for (int i = 0; i < photos.size(); i++) {
                    boolean sel = selectedIndices.contains(i);
                    FrameLayout tv = tileViews[i];
                    if (tv != null) {
                        GradientDrawable d = roundRect(tileBg, dp(activity, 12));
                        if (sel) d.setStroke(dp(activity, 2.5f), accent);
                        tv.setBackground(d);
                        int padPx = sel ? dp(activity, 2.5f) : 0;
                        tv.setPadding(padPx, padPx, padPx, padPx);
                    }
                    TextView cb = checkBadges[i];
                    if (cb != null) {
                        GradientDrawable cd = roundRect(sel ? accent : 0x88000000, dp(activity, 12));
                        if (!sel) cd.setStroke(dp(activity, 1.5f), 0xCCFFFFFF);
                        cb.setBackground(cd);
                        cb.setText(sel ? "\u2713" : "");
                    }
                    TextView nb = numBadges[i];
                    if (nb != null) {
                        nb.setBackground(roundRect(sel ? accent : 0xAA000000, dp(activity, 8)));
                    }
                }
            }
        };

        for (int i = 0; i < photos.size(); i += 2) {
            LinearLayout row = new LinearLayout(activity);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) rowLp.topMargin = gap;

            for (int col = 0; col < 2; col++) {
                final int idx = i + col;
                LinearLayout.LayoutParams cellLp = new LinearLayout.LayoutParams(0, tileHeight, 1f);
                if (col == 1) cellLp.leftMargin = gap;

                if (idx >= photos.size()) {
                    View spacer = new View(activity);
                    row.addView(spacer, cellLp);
                    continue;
                }

                final Object photoOwner = photos.get(idx);
                final int displayIdx = idx + 1;

                FrameLayout tile = new FrameLayout(activity);
                tile.setClipToOutline(true);
                tileViews[idx] = tile;

                File f = resolveMessageMediaFile(chatActivity, photoOwner);
                Bitmap thumb = (f != null && f.exists() && f.length() > 0) ? decodeThumbnail(f, 320) : null;
                if (thumb != null) {
                    bitmapsToRecycle.add(thumb);
                    ImageView iv = new ImageView(activity);
                    iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                    iv.setImageBitmap(thumb);
                    tile.addView(iv, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                } else {
                    TextView emptyTv = new TextView(activity);
                    emptyTv.setText("#" + displayIdx);
                    emptyTv.setTextColor(subColor);
                    emptyTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
                    emptyTv.setGravity(Gravity.CENTER);
                    tile.addView(emptyTv, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                }

                // Bottom-left index badge
                TextView badge = new TextView(activity);
                badge.setText("#" + displayIdx);
                badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
                badge.setTypeface(Typeface.DEFAULT_BOLD);
                badge.setTextColor(0xFFFFFFFF);
                badge.setPadding(dp(activity, 7), dp(activity, 2), dp(activity, 7), dp(activity, 2));
                FrameLayout.LayoutParams bLp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM | Gravity.START);
                bLp.leftMargin = dp(activity, 6);
                bLp.bottomMargin = dp(activity, 6);
                tile.addView(badge, bLp);
                numBadges[idx] = badge;

                // Top-right selection checkbox
                TextView checkTv = new TextView(activity);
                checkTv.setGravity(Gravity.CENTER);
                checkTv.setTextColor(0xFFFFFFFF);
                checkTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
                checkTv.setTypeface(Typeface.DEFAULT_BOLD);
                int cbSize = dp(activity, 24);
                FrameLayout.LayoutParams cbLp = new FrameLayout.LayoutParams(
                    cbSize, cbSize, Gravity.TOP | Gravity.END);
                cbLp.topMargin = dp(activity, 6);
                cbLp.rightMargin = dp(activity, 6);
                tile.addView(checkTv, cbLp);
                checkBadges[idx] = checkTv;

                tile.setOnClickListener(v -> {
                    v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                    if (selectedIndices.contains(idx)) {
                        selectedIndices.remove(idx);
                    } else {
                        selectedIndices.add(idx);
                    }
                    refreshUi.run();
                });

                row.addView(tile, cellLp);
            }
            grid.addView(row, rowLp);
        }

        int maxH = Math.min(dp(activity, 420),
            (int) (activity.getResources().getDisplayMetrics().heightPixels * 0.54f));
        root.addView(scroll, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        scroll.post(() -> {
            if (scroll.getHeight() > maxH) {
                ViewGroup.LayoutParams lp = scroll.getLayoutParams();
                lp.height = maxH;
                scroll.setLayoutParams(lp);
            }
        });

        // Bottom actions row: [Select all]   [Close] [Copy (N)]
        LinearLayout btnRow = new LinearLayout(activity);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams btnRowLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        btnRowLp.topMargin = dp(activity, 12);
        root.addView(btnRow, btnRowLp);

        selectAllBtn.setPadding(dp(activity, 6), dp(activity, 8), dp(activity, 8), dp(activity, 8));
        selectAllBtn.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            if (selectedIndices.size() == photos.size()) {
                selectedIndices.clear();
            } else {
                for (int i = 0; i < photos.size(); i++) selectedIndices.add(i);
            }
            refreshUi.run();
        });
        btnRow.addView(selectAllBtn);

        View flexSpacer = new View(activity);
        btnRow.addView(flexSpacer, new LinearLayout.LayoutParams(0, 1, 1f));

        TextView closeBtn = makeDialogButton(activity, VortexGramLocales.t(activity, "msg_menu_close"), subColor, false);
        closeBtn.setOnClickListener(v -> dialog.dismiss());
        btnRow.addView(closeBtn);

        LinearLayout.LayoutParams copyLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        copyLp.leftMargin = dp(activity, 6);
        copyBtn.setOnClickListener(v -> {
            if (selectedIndices.isEmpty()) return;
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            List<Object> chosen = new ArrayList<>();
            for (int i = 0; i < photos.size(); i++) {
                if (selectedIndices.contains(i)) chosen.add(photos.get(i));
            }
            copyPhotosToClipboard(chatActivity, activity, chosen);
            dialog.dismiss();
        });
        btnRow.addView(copyBtn, copyLp);

        refreshUi.run();

        dialog.setOnDismissListener(d -> {
            for (Bitmap b : bitmapsToRecycle) {
                try {
                    if (b != null && !b.isRecycled()) b.recycle();
                } catch (Throwable ignored) {}
            }
            bitmapsToRecycle.clear();
        });
        dialog.show();
    }

    private static Bitmap decodeThumbnail(File file, int reqSizePx) {
        try {
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getAbsolutePath(), opts);
            int w = opts.outWidth;
            int h = opts.outHeight;
            if (w <= 0 || h <= 0) return null;
            int sample = 1;
            while ((w / sample) > reqSizePx * 2 || (h / sample) > reqSizePx * 2) {
                sample *= 2;
            }
            BitmapFactory.Options decOpts = new BitmapFactory.Options();
            decOpts.inSampleSize = sample;
            decOpts.inPreferredConfig = Bitmap.Config.RGB_565;
            return BitmapFactory.decodeFile(file.getAbsolutePath(), decOpts);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void copyPhotosToClipboard(Object chatActivity, Context ctx, List<Object> owners) {
        if (owners == null || owners.isEmpty()) return;
        VortexGramLogManager.recordMsgMenuCopyPhoto();
        try {
            File shareDir = ctx.getExternalCacheDir();
            if (shareDir == null) shareDir = ctx.getCacheDir();
            File clipDir = new File(shareDir, "vgram_clip");
            if (!clipDir.exists()) clipDir.mkdirs();

            // Prune only old clipboard files (> 2h) so recent Gboard clipboard history items stay valid
            long nowMs = System.currentTimeMillis();
            long maxAgeMs = 2L * 60L * 60L * 1000L;
            File[] oldFiles = clipDir.listFiles();
            if (oldFiles != null) {
                for (File f : oldFiles) {
                    String n = f.getName();
                    if ((n.startsWith("clipboard_photo") || n.startsWith("clip_"))
                            && (nowMs - f.lastModified() > maxAgeMs)) {
                        f.delete();
                    }
                }
            }

            String authority = ctx.getPackageName() + ".provider";
            final List<Uri> uris = new ArrayList<>();
            int skipped = 0;
            String firstSrcName = "none";
            String batchTag = Long.toString(nowMs);

            for (int i = 0; i < owners.size(); i++) {
                File srcFile = resolveMessageMediaFile(chatActivity, owners.get(i));
                if (srcFile == null || !srcFile.exists() || srcFile.length() == 0) {
                    skipped++;
                    continue;
                }
                if ("none".equals(firstSrcName)) firstSrcName = srcFile.getName();

                String lower = srcFile.getName().toLowerCase(Locale.US);
                boolean needPngConvert = lower.endsWith(".webp") || lower.endsWith(".tgs");
                String outName = "clip_" + batchTag + "_" + (i + 1) + (needPngConvert ? ".png" : ".jpg");
                File targetFile = new File(clipDir, outName);

                if (needPngConvert) {
                    Bitmap bmp = BitmapFactory.decodeFile(srcFile.getAbsolutePath());
                    if (bmp == null) {
                        skipped++;
                        continue;
                    }
                    try (FileOutputStream fos = new FileOutputStream(targetFile)) {
                        bmp.compress(Bitmap.CompressFormat.PNG, 100, fos);
                    } finally {
                        bmp.recycle();
                    }
                } else {
                    copyFileBytes(srcFile, targetFile);
                }

                Uri uri = getFileProviderUri(ctx, authority, targetFile);
                if (uri == null) {
                    uri = getFileProviderUri(ctx, authority, srcFile);
                }
                if (uri != null) {
                    uris.add(uri);
                } else {
                    skipped++;
                }
            }

            if (uris.isEmpty()) {
                VortexGramLogManager.w(ctx, "MessageMenu.copyPhoto: no downloaded photos (requested=" + owners.size() + ")");
                showToast(ctx, VortexGramLocales.t(ctx, "msg_menu_photo_not_loaded"));
                return;
            }

            final ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm == null) {
                showToast(ctx, VortexGramLocales.t(ctx, "msg_menu_copy_photo_failed"));
                return;
            }

            final Context appCtx = ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx;
            if (uris.size() == 1) {
                ClipData clip = ClipData.newUri(appCtx.getContentResolver(), "Photo", uris.get(0));
                cm.setPrimaryClip(clip);
                VortexGramLogManager.d(appCtx, "MessageMenu.copyPhoto: ok count=1 skipped=" + skipped
                    + " mode=single first=" + firstSrcName);
                showToast(appCtx, VortexGramLocales.t(appCtx, "msg_menu_photo_copied"));
            } else {
                // Gboard and Samsung Keyboard clipboard history only read item[0] per setPrimaryClip event.
                // Push each URI sequentially in reverse order (N-1 down to 0) with 300ms stagger so all N
                // photos land as separate history tiles with #1 first (most recent).
                final int total = uris.size();
                final int skippedFinal = skipped;
                final String firstFinal = firstSrcName;
                final long staggerMs = 300L;
                final Handler mainHandler = new Handler(Looper.getMainLooper());
                for (int step = 0; step < total; step++) {
                    final int uriIdx = total - 1 - step;
                    final boolean isLast = (step == total - 1);
                    final Uri u = uris.get(uriIdx);
                    Runnable pushTask = () -> {
                        try {
                            ClipData singleClip = ClipData.newUri(appCtx.getContentResolver(), "Photo " + (uriIdx + 1), u);
                            cm.setPrimaryClip(singleClip);
                            if (isLast) {
                                VortexGramLogManager.d(appCtx, "MessageMenu.copyPhoto: ok count=" + total
                                    + " skipped=" + skippedFinal + " mode=sequential(" + staggerMs + "ms) first=" + firstFinal);
                                showToast(appCtx, VortexGramLocales.t(appCtx, "msg_menu_photos_copied") + " " + total);
                            }
                        } catch (Throwable inner) {
                            VortexGramLogManager.e(appCtx, "MessageMenu.copyPhoto: seq step=" + uriIdx + " failed", inner);
                        }
                    };
                    if (step == 0) {
                        pushTask.run();
                    } else {
                        mainHandler.postDelayed(pushTask, step * staggerMs);
                    }
                }
            }
        } catch (Throwable t) {
            VortexGramLogManager.e(ctx, "MessageMenu.copyPhoto: failed", t);
            showToast(ctx, VortexGramLocales.t(ctx, "msg_menu_copy_photo_failed"));
        }
    }

    // ==================== 3. Message Details (+ Save Video Cover + JSON) ====================

    private static final class DetailSection {
        final String title;
        final List<String[]> rows = new ArrayList<>();

        DetailSection(String title) {
            this.title = title;
        }

        void add(String label, String value) {
            if (!TextUtils.isEmpty(label) && !TextUtils.isEmpty(value)) {
                rows.add(new String[]{label, value});
            }
        }
    }

    private static void showDetailsDialog(final Object chatActivity, final Activity activity, final Object owner) {
        VortexGramLogManager.recordMsgMenuDetails();
        final SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US);
        final List<DetailSection> sections = new ArrayList<>();

        int msgId = getIntField(owner, "id", 0);
        int dateSec = getIntField(owner, "date", 0);
        int editDateSec = getIntField(owner, "edit_date", 0);
        long groupedId = getLongField(owner, "grouped_id", 0L);
        int views = getIntField(owner, "views", 0);
        int forwards = getIntField(owner, "forwards", 0);

        Object currentChat = resolveCurrentChat(chatActivity);
        Object currentUser = resolveCurrentUser(chatActivity);
        Object peerObj = getObjField(owner, "peer_id");
        String peerStr = formatPeer(peerObj);
        String fromStr = formatPeer(getObjField(owner, "from_id"));
        long channelId = peerObj != null ? getLongField(peerObj, "channel_id", 0L) : 0L;

        // Section 1: General
        DetailSection secGeneral = new DetailSection(VortexGramLocales.t(activity, "msg_det_sec_general"));
        secGeneral.add(VortexGramLocales.t(activity, "msg_det_id"), String.valueOf(msgId));
        String directLink = buildDirectMessageLink(currentChat, channelId, msgId);
        if (directLink != null) {
            secGeneral.add(VortexGramLocales.t(activity, "msg_det_link"), directLink);
        }
        if (dateSec > 0) {
            secGeneral.add(VortexGramLocales.t(activity, "msg_det_date"), sdf.format(new Date(dateSec * 1000L)));
        }
        if (editDateSec > 0) {
            secGeneral.add(VortexGramLocales.t(activity, "msg_det_edit_date"), sdf.format(new Date(editDateSec * 1000L)));
        }
        Object replyTo = getObjField(owner, "reply_to");
        if (replyTo != null) {
            int replyMsgId = getIntField(replyTo, "reply_to_msg_id", 0);
            int replyTopId = getIntField(replyTo, "reply_to_top_id", 0);
            if (replyMsgId > 0) {
                String rVal = "#" + replyMsgId + (replyTopId > 0 && replyTopId != replyMsgId ? " (topic #" + replyTopId + ")" : "");
                secGeneral.add(VortexGramLocales.t(activity, "msg_det_reply_to"), rVal);
            }
        }
        if (groupedId != 0L) {
            int albumCount = getSelectedGroupMessages(chatActivity).size();
            if (albumCount > 1) {
                secGeneral.add(VortexGramLocales.t(activity, "msg_det_album"), String.valueOf(albumCount));
            }
        }
        if (!secGeneral.rows.isEmpty()) sections.add(secGeneral);

        // Section 2: Chat & Author
        DetailSection secChat = new DetailSection(VortexGramLocales.t(activity, "msg_det_sec_chat"));
        String chatDisplay = formatChatOrUserDisplay(currentChat, currentUser);
        if (chatDisplay != null) {
            secChat.add(VortexGramLocales.t(activity, "msg_det_chat"), chatDisplay);
        }
        if (peerStr != null) {
            secChat.add(VortexGramLocales.t(activity, "msg_det_chat_id"), peerStr);
        }
        if (fromStr != null && !fromStr.equals(peerStr)) {
            secChat.add(VortexGramLocales.t(activity, "msg_det_sender_id"), fromStr);
        }
        String postAuthor = getStringField(owner, "post_author");
        if (!TextUtils.isEmpty(postAuthor)) {
            secChat.add(VortexGramLocales.t(activity, "msg_det_post_author"), postAuthor);
        }
        Object fwdFrom = getObjField(owner, "fwd_from");
        if (fwdFrom != null) {
            StringBuilder fb = new StringBuilder();
            String fwdName = getStringField(fwdFrom, "from_name");
            String fwdPeer = formatPeer(getObjField(fwdFrom, "from_id"));
            int fwdPost = getIntField(fwdFrom, "channel_post", 0);
            int fwdDate = getIntField(fwdFrom, "date", 0);
            if (!TextUtils.isEmpty(fwdName)) fb.append(fwdName);
            if (fwdPeer != null) {
                if (fb.length() > 0) fb.append(" ");
                fb.append("(").append(fwdPeer).append(")");
            }
            if (fwdPost > 0) fb.append(" #").append(fwdPost);
            if (fwdDate > 0) fb.append("\n").append(sdf.format(new Date(fwdDate * 1000L)));
            if (fb.length() > 0) {
                secChat.add(VortexGramLocales.t(activity, "msg_det_fwd"), fb.toString());
            }
        }
        if (!secChat.rows.isEmpty()) sections.add(secChat);

        // Section 3: Activity & Text
        DetailSection secActivity = new DetailSection(VortexGramLocales.t(activity, "msg_det_sec_activity"));
        if (views > 0) {
            secActivity.add(VortexGramLocales.t(activity, "msg_det_views"), formatGroupedInt(views));
        }
        if (forwards > 0) {
            secActivity.add(VortexGramLocales.t(activity, "msg_det_forwards"), formatGroupedInt(forwards));
        }
        Object repliesObj = getObjField(owner, "replies");
        if (repliesObj != null) {
            int repliesCount = getIntField(repliesObj, "replies", 0);
            if (repliesCount > 0) {
                secActivity.add(VortexGramLocales.t(activity, "msg_det_comments"), formatGroupedInt(repliesCount));
            }
        }
        int totalReactions = countTotalReactions(owner);
        if (totalReactions > 0) {
            secActivity.add(VortexGramLocales.t(activity, "msg_det_reactions"), formatGroupedInt(totalReactions));
        }
        String text = extractMessageText(chatActivity, owner);
        if (text != null && !text.trim().isEmpty()) {
            String trimmed = text.trim();
            int charCount = trimmed.length();
            int wordCount = trimmed.split("\\s+").length;
            String lang = Locale.getDefault().getLanguage();
            String stats = ("ru".equals(lang) || "uk".equals(lang))
                ? (charCount + " симв. | " + wordCount + " слов")
                : (charCount + " chars | " + wordCount + " words");
            secActivity.add(VortexGramLocales.t(activity, "msg_det_text_stats"), stats);
        }
        if (!secActivity.rows.isEmpty()) sections.add(secActivity);

        // Section 4: Media & File
        Object media = getObjField(owner, "media");
        String mediaTypeLog = "none";
        int dcIdLog = 0;
        boolean hasVideoCover = false;
        if (media != null && !media.getClass().getSimpleName().contains("Empty")) {
            DetailSection secMedia = new DetailSection(VortexGramLocales.t(activity, "msg_det_sec_media"));
            mediaTypeLog = resolveReadableMediaType(activity, owner, media);
            secMedia.add(VortexGramLocales.t(activity, "msg_det_media"), mediaTypeLog);

            Object photo = getObjField(media, "photo");
            if (photo != null) {
                int dc = getIntField(photo, "dc_id", 0);
                dcIdLog = dc;
                if (dc > 0) secMedia.add(VortexGramLocales.t(activity, "msg_det_dc"), formatDc(dc));
                int[] wh = extractLargestPhotoSize(photo);
                if (wh != null) {
                    secMedia.add(VortexGramLocales.t(activity, "msg_det_res"), wh[0] + " x " + wh[1]);
                    if (wh[2] > 0) {
                        secMedia.add(VortexGramLocales.t(activity, "msg_det_size"), formatBytes(wh[2]));
                    }
                }
            }

            Object doc = getObjField(media, "document");
            if (doc != null) {
                int dc = getIntField(doc, "dc_id", 0);
                dcIdLog = dc;
                long size = getLongField(doc, "size", 0L);
                String mime = getStringField(doc, "mime_type");
                if (dc > 0) secMedia.add(VortexGramLocales.t(activity, "msg_det_dc"), formatDc(dc));
                if (!TextUtils.isEmpty(mime)) secMedia.add("MIME", mime);
                if (size > 0L) secMedia.add(VortexGramLocales.t(activity, "msg_det_size"), formatBytes(size));

                extractDocumentAttributes(activity, doc, secMedia.rows);
                if (isVideoOrGifMessage(owner)) {
                    hasVideoCover = (getObjField(media, "video_cover") != null)
                        || hasUsableThumb(doc)
                        || (resolveMessageMediaFile(chatActivity, owner) != null);
                }
            }

            if (photo != null || doc != null) {
                File localFile = resolveMessageMediaFile(chatActivity, owner);
                boolean cached = localFile != null && localFile.exists() && localFile.length() > 0;
                secMedia.add(
                    VortexGramLocales.t(activity, "msg_det_storage"),
                    VortexGramLocales.t(activity, cached ? "msg_det_in_cache" : "msg_det_not_cached")
                );
            }
            if (!secMedia.rows.isEmpty()) sections.add(secMedia);
        }

        // Section 5: Special statuses / restrictions (only when actually present)
        DetailSection secTech = new DetailSection(VortexGramLocales.t(activity, "msg_det_sec_tech"));
        String flagsStr = collectMeaningfulFlags(activity, owner);
        if (!TextUtils.isEmpty(flagsStr)) {
            secTech.add(VortexGramLocales.t(activity, "msg_det_flags"), flagsStr);
        }
        Object restrObj = getObjField(owner, "restriction_reason");
        if (restrObj instanceof List && !((List<?>) restrObj).isEmpty()) {
            StringBuilder rb = new StringBuilder();
            for (Object r : (List<?>) restrObj) {
                String reason = getStringField(r, "reason");
                String rText = getStringField(r, "text");
                if (rb.length() > 0) rb.append("; ");
                if (!TextUtils.isEmpty(reason)) rb.append(reason).append(": ");
                if (!TextUtils.isEmpty(rText)) rb.append(rText);
            }
            if (rb.length() > 0) {
                secTech.add(VortexGramLocales.t(activity, "msg_det_restriction"), rb.toString());
            }
        }
        if (!secTech.rows.isEmpty()) sections.add(secTech);

        int totalRows = 0;
        for (DetailSection s : sections) totalRows += s.rows.size();
        VortexGramLogManager.d(activity, "MessageMenu.details: opened msgId=" + msgId
            + " media=" + mediaTypeLog + " dc=" + dcIdLog + " sections=" + sections.size()
            + " rows=" + totalRows + " hasCover=" + hasVideoCover);

        final boolean dark = isDarkTheme(activity);
        final boolean amoled = dark && VortexGramPrefs.isAmoledBlack(activity);
        final int bgColor = amoled ? 0xFF000000 : (dark ? 0xFF1E242B : 0xFFFFFFFF);
        final int textColor = dark ? 0xFFF1F5F9 : 0xFF111827;
        final int subColor = dark ? 0xFF94A3B8 : 0xFF64748B;
        final int cardBg = amoled ? 0xFF121519 : (dark ? 0xFF262E38 : 0xFFF3F4F6);
        final int divColor = dark ? 0xFF334155 : 0xFFE2E8F0;
        final int accent = 0xFF3B82F6;

        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(activity, 18), dp(activity, 16), dp(activity, 18), dp(activity, 12));
        root.setBackground(roundRect(bgColor, dp(activity, 18)));

        TextView titleTv = new TextView(activity);
        titleTv.setText(VortexGramLocales.t(activity, "msg_menu_details"));
        titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        titleTv.setTypeface(Typeface.DEFAULT_BOLD);
        titleTv.setTextColor(textColor);
        root.addView(titleTv);

        TextView hintTv = new TextView(activity);
        hintTv.setText(VortexGramLocales.t(activity, "msg_det_tap_copy"));
        hintTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        hintTv.setTextColor(subColor);
        LinearLayout.LayoutParams hintLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hintLp.topMargin = dp(activity, 3);
        hintLp.bottomMargin = dp(activity, 8);
        root.addView(hintTv, hintLp);

        ScrollView scroll = new ScrollView(activity);
        LinearLayout sectionsContainer = new LinearLayout(activity);
        sectionsContainer.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(sectionsContainer, new ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final StringBuilder fullCopy = new StringBuilder();
        for (int sIdx = 0; sIdx < sections.size(); sIdx++) {
            DetailSection sec = sections.get(sIdx);
            if (fullCopy.length() > 0) fullCopy.append("\n\n");
            fullCopy.append("[").append(sec.title).append("]");

            TextView secHeader = new TextView(activity);
            secHeader.setText(sec.title.toUpperCase(Locale.getDefault()));
            secHeader.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
            secHeader.setTypeface(Typeface.DEFAULT_BOLD);
            secHeader.setTextColor(accent);
            if (Build.VERSION.SDK_INT >= 21) {
                secHeader.setLetterSpacing(0.06f);
            }
            LinearLayout.LayoutParams shLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            shLp.topMargin = sIdx == 0 ? dp(activity, 2) : dp(activity, 12);
            shLp.bottomMargin = dp(activity, 5);
            shLp.leftMargin = dp(activity, 4);
            sectionsContainer.addView(secHeader, shLp);

            LinearLayout card = new LinearLayout(activity);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setBackground(roundRect(cardBg, dp(activity, 12)));
            card.setPadding(dp(activity, 12), dp(activity, 4), dp(activity, 12), dp(activity, 4));

            for (int i = 0; i < sec.rows.size(); i++) {
                final String label = sec.rows.get(i)[0];
                final String value = sec.rows.get(i)[1];
                fullCopy.append("\n").append(label).append(": ").append(value);

                LinearLayout row = new LinearLayout(activity);
                row.setOrientation(LinearLayout.VERTICAL);
                row.setPadding(dp(activity, 2), dp(activity, 7), dp(activity, 2), dp(activity, 7));
                row.setOnClickListener(v -> {
                    v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                    copyPlainText(activity, value);
                    showToast(activity, label + ": " + VortexGramLocales.t(activity, "msg_menu_copied"));
                });

                TextView kTv = new TextView(activity);
                kTv.setText(label);
                kTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
                kTv.setTextColor(subColor);
                row.addView(kTv);

                TextView vTv = new TextView(activity);
                vTv.setText(value);
                vTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.8f);
                vTv.setTextColor(textColor);
                row.addView(vTv);

                card.addView(row);
                if (i < sec.rows.size() - 1) {
                    View div = new View(activity);
                    div.setBackgroundColor(divColor);
                    card.addView(div, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1));
                }
            }
            sectionsContainer.addView(card, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        int maxH = Math.min(dp(activity, 500),
            (int) (activity.getResources().getDisplayMetrics().heightPixels * 0.60f));
        root.addView(scroll, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        scroll.post(() -> {
            if (scroll.getHeight() > maxH) {
                ViewGroup.LayoutParams lp = scroll.getLayoutParams();
                lp.height = maxH;
                scroll.setLayoutParams(lp);
            }
        });

        AlertDialog.Builder builder = new AlertDialog.Builder(activity);
        builder.setView(root);
        final AlertDialog dialog = builder.create();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        }

        // Extra actions row (Save Video Cover / JSON)
        boolean showJson = VortexGramPrefs.isMsgMenuDetailsJsonEnabled(activity);
        if (hasVideoCover || showJson) {
            LinearLayout extraRow = new LinearLayout(activity);
            extraRow.setOrientation(LinearLayout.HORIZONTAL);
            extraRow.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams exLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            exLp.topMargin = dp(activity, 10);
            root.addView(extraRow, exLp);

            if (hasVideoCover) {
                TextView coverBtn = makeChipButton(activity, VortexGramLocales.t(activity, "msg_det_save_cover"), cardBg, accent);
                coverBtn.setOnClickListener(v -> {
                    v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                    saveVideoCover(chatActivity, activity, owner);
                });
                extraRow.addView(coverBtn);
            }
            if (showJson) {
                TextView jsonBtn = makeChipButton(activity, "JSON", cardBg, accent);
                LinearLayout.LayoutParams jLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                if (hasVideoCover) jLp.leftMargin = dp(activity, 8);
                jsonBtn.setOnClickListener(v -> {
                    v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                    showJsonDialog(activity, owner);
                });
                extraRow.addView(jsonBtn, jLp);
            }
        }

        LinearLayout btnRow = new LinearLayout(activity);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams btnRowLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        btnRowLp.topMargin = dp(activity, 10);
        root.addView(btnRow, btnRowLp);

        TextView copyAllBtn = makeDialogButton(activity, VortexGramLocales.t(activity, "msg_menu_copy_all"), accent, false);
        copyAllBtn.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            copyPlainText(activity, fullCopy.toString());
            showToast(activity, VortexGramLocales.t(activity, "msg_menu_copied"));
            dialog.dismiss();
        });
        btnRow.addView(copyAllBtn);

        TextView closeBtn = makeDialogButton(activity, VortexGramLocales.t(activity, "msg_menu_close"), subColor, false);
        LinearLayout.LayoutParams closeLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        closeLp.leftMargin = dp(activity, 8);
        closeBtn.setOnClickListener(v -> dialog.dismiss());
        btnRow.addView(closeBtn, closeLp);

        dialog.show();
    }

    private static String resolveReadableMediaType(Context ctx, Object owner, Object media) {
        String simple = media.getClass().getSimpleName().replace("TL_messageMedia", "");
        if (simple.contains("Photo")) return VortexGramLocales.t(ctx, "msg_det_type_photo");
        if (simple.contains("WebPage")) return VortexGramLocales.t(ctx, "msg_det_type_webpage");
        if (simple.contains("Poll")) return VortexGramLocales.t(ctx, "msg_det_type_poll");
        if (simple.contains("Geo")) return VortexGramLocales.t(ctx, "msg_det_type_geo");
        if (simple.contains("Contact")) return VortexGramLocales.t(ctx, "msg_det_type_contact");
        if (simple.contains("Document")) {
            Object doc = getObjField(media, "document");
            if (doc != null) {
                Object attrs = getObjField(doc, "attributes");
                boolean isGif = false;
                boolean isSticker = false;
                boolean isRound = false;
                boolean isVideo = false;
                boolean isVoice = false;
                boolean isAudio = false;
                if (attrs instanceof List) {
                    for (Object a : (List<?>) attrs) {
                        if (a == null) continue;
                        String an = a.getClass().getSimpleName();
                        if (an.contains("Animated")) isGif = true;
                        else if (an.contains("Sticker")) isSticker = true;
                        else if (an.contains("Video")) {
                            isVideo = true;
                            if (getBoolField(a, "round_message", false)) isRound = true;
                        } else if (an.contains("Audio")) {
                            isAudio = true;
                            if (getBoolField(a, "voice", false)) isVoice = true;
                        }
                    }
                }
                if (isSticker) return VortexGramLocales.t(ctx, "msg_det_type_sticker");
                if (isRound) return VortexGramLocales.t(ctx, "msg_det_type_round");
                if (isGif) return VortexGramLocales.t(ctx, "msg_det_type_gif");
                if (isVideo) return VortexGramLocales.t(ctx, "msg_det_type_video");
                if (isVoice) return VortexGramLocales.t(ctx, "msg_det_type_voice");
                if (isAudio) return VortexGramLocales.t(ctx, "msg_det_type_audio");
                String mime = getStringField(doc, "mime_type");
                if (mime != null) {
                    String lm = mime.toLowerCase(Locale.US);
                    if (lm.startsWith("image/")) return VortexGramLocales.t(ctx, "msg_det_type_photo");
                    if (lm.startsWith("video/")) return VortexGramLocales.t(ctx, "msg_det_type_video");
                    if (lm.startsWith("audio/")) return VortexGramLocales.t(ctx, "msg_det_type_audio");
                }
            }
            return VortexGramLocales.t(ctx, "msg_det_type_file");
        }
        return simple;
    }

    private static String formatDc(int dc) {
        switch (dc) {
            case 1: return "DC 1 (Miami, US)";
            case 2: return "DC 2 (Amsterdam, NL)";
            case 3: return "DC 3 (Miami, US)";
            case 4: return "DC 4 (Amsterdam, NL)";
            case 5: return "DC 5 (Singapore, SG)";
            default: return "DC " + dc;
        }
    }

    private static String formatGroupedInt(int value) {
        try {
            DecimalFormatSymbols syms = new DecimalFormatSymbols(Locale.US);
            syms.setGroupingSeparator(' ');
            DecimalFormat df = new DecimalFormat("#,###", syms);
            return df.format(value);
        } catch (Throwable ignored) {
            return String.valueOf(value);
        }
    }

    private static String buildDirectMessageLink(Object currentChat, long channelId, int msgId) {
        if (msgId <= 0) return null;
        if (currentChat != null) {
            String username = getStringField(currentChat, "username");
            if (!TextUtils.isEmpty(username)) {
                return "https://t.me/" + username + "/" + msgId;
            }
            Object usernamesObj = getObjField(currentChat, "usernames");
            if (usernamesObj instanceof List) {
                for (Object u : (List<?>) usernamesObj) {
                    if (u == null) continue;
                    if (getBoolField(u, "active", true)) {
                        String un = getStringField(u, "username");
                        if (!TextUtils.isEmpty(un)) {
                            return "https://t.me/" + un + "/" + msgId;
                        }
                    }
                }
            }
        }
        if (channelId > 0L) {
            return "https://t.me/c/" + channelId + "/" + msgId;
        }
        return null;
    }

    private static String formatChatOrUserDisplay(Object chat, Object user) {
        if (chat != null) {
            String title = getStringField(chat, "title");
            String un = getStringField(chat, "username");
            if (!TextUtils.isEmpty(title)) {
                return !TextUtils.isEmpty(un) ? title + " (@" + un + ")" : title;
            }
        }
        if (user != null) {
            String fn = getStringField(user, "first_name");
            String ln = getStringField(user, "last_name");
            String un = getStringField(user, "username");
            StringBuilder sb = new StringBuilder();
            if (!TextUtils.isEmpty(fn)) sb.append(fn);
            if (!TextUtils.isEmpty(ln)) {
                if (sb.length() > 0) sb.append(" ");
                sb.append(ln);
            }
            if (!TextUtils.isEmpty(un)) {
                if (sb.length() > 0) sb.append(" ");
                sb.append("(@").append(un).append(")");
            }
            if (sb.length() > 0) return sb.toString();
        }
        return null;
    }

    private static int countTotalReactions(Object owner) {
        Object reactions = getObjField(owner, "reactions");
        if (reactions == null) return 0;
        Object results = getObjField(reactions, "results");
        if (!(results instanceof List)) return 0;
        int sum = 0;
        for (Object r : (List<?>) results) {
            if (r != null) {
                sum += getIntField(r, "count", 0);
            }
        }
        return sum;
    }

    private static String collectMeaningfulFlags(Context ctx, Object owner) {
        List<String> labels = new ArrayList<>();
        if (getBoolField(owner, "noforwards", false)) {
            labels.add(VortexGramLocales.t(ctx, "msg_det_flag_noforwards"));
        }
        if (getBoolField(owner, "silent", false)) {
            labels.add(VortexGramLocales.t(ctx, "msg_det_flag_silent"));
        }
        if (getBoolField(owner, "pinned", false)) {
            labels.add(VortexGramLocales.t(ctx, "msg_det_flag_pinned"));
        }
        if (getBoolField(owner, "from_scheduled", false)) {
            labels.add(VortexGramLocales.t(ctx, "msg_det_flag_scheduled"));
        }
        return TextUtils.join(", ", labels);
    }

    private static void saveVideoCover(Object chatActivity, Activity activity, Object owner) {
        VortexGramLogManager.recordMsgMenuCoverSave();
        try {
            Object media = getObjField(owner, "media");
            if (media == null) {
                showToast(activity, VortexGramLocales.t(activity, "msg_det_cover_failed"));
                return;
            }
            Object fileLoader = getFileLoader(chatActivity);
            File coverFile = null;
            String sourceKind = "none";

            Object videoCover = getObjField(media, "video_cover");
            if (videoCover != null && fileLoader != null) {
                Object bestSize = findLargestPhotoSizeObject(videoCover);
                if (bestSize != null) {
                    File f = invokeGetPathToAttach(fileLoader, bestSize);
                    if (f != null && f.exists() && f.length() > 0) {
                        coverFile = f;
                        sourceKind = "video_cover";
                    }
                }
            }

            Object doc = getObjField(media, "document");
            if (coverFile == null && doc != null && fileLoader != null) {
                Object bestThumb = findLargestThumbObject(doc);
                if (bestThumb != null) {
                    File f = invokeGetPathToAttach(fileLoader, bestThumb);
                    if (f != null && f.exists() && f.length() > 0) {
                        coverFile = f;
                        sourceKind = "doc_thumb";
                    }
                }
            }

            Bitmap extractedBmp = null;
            if (coverFile == null) {
                File videoFile = resolveMessageMediaFile(chatActivity, owner);
                if (videoFile != null && videoFile.exists() && videoFile.length() > 0) {
                    if (Build.VERSION.SDK_INT >= 29) {
                        extractedBmp = ThumbnailUtils.createVideoThumbnail(videoFile, new Size(1280, 1280), null);
                    }
                    if (extractedBmp != null) {
                        sourceKind = "video_frame";
                    }
                }
            }

            if (coverFile == null && extractedBmp == null) {
                VortexGramLogManager.w(activity, "MessageMenu.saveCover: no cached cover/thumb/video");
                showToast(activity, VortexGramLocales.t(activity, "msg_det_cover_not_loaded"));
                return;
            }

            int msgId = getIntField(owner, "id", 0);
            String filename = "VortexGram_cover_" + msgId + "_" + System.currentTimeMillis() + ".jpg";
            Uri savedUri = saveImageToGallery(activity, filename, coverFile, extractedBmp);
            if (extractedBmp != null) extractedBmp.recycle();

            if (savedUri != null) {
                VortexGramLogManager.d(activity, "MessageMenu.saveCover: ok source=" + sourceKind + " uri=" + savedUri);
                showToast(activity, VortexGramLocales.t(activity, "msg_det_cover_saved"));
            } else {
                VortexGramLogManager.w(activity, "MessageMenu.saveCover: MediaStore insert failed");
                showToast(activity, VortexGramLocales.t(activity, "msg_det_cover_failed"));
            }
        } catch (Throwable t) {
            VortexGramLogManager.e(activity, "MessageMenu.saveCover: failed", t);
            showToast(activity, VortexGramLocales.t(activity, "msg_det_cover_failed"));
        }
    }

    private static Uri saveImageToGallery(Context ctx, String filename, File srcFile, Bitmap bmp) throws Exception {
        ContentValues values = new ContentValues();
        values.put(MediaStore.Images.Media.DISPLAY_NAME, filename);
        values.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
        if (Build.VERSION.SDK_INT >= 29) {
            values.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/VortexGram");
            values.put(MediaStore.Images.Media.IS_PENDING, 1);
        }
        Uri uri = ctx.getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
        if (uri == null) return null;
        try (OutputStream os = ctx.getContentResolver().openOutputStream(uri)) {
            if (os == null) return null;
            if (bmp != null) {
                bmp.compress(Bitmap.CompressFormat.JPEG, 94, os);
            } else if (srcFile != null) {
                try (InputStream is = new FileInputStream(srcFile)) {
                    byte[] buf = new byte[16384];
                    int n;
                    while ((n = is.read(buf)) > 0) {
                        os.write(buf, 0, n);
                    }
                }
            }
        }
        if (Build.VERSION.SDK_INT >= 29) {
            ContentValues done = new ContentValues();
            done.put(MediaStore.Images.Media.IS_PENDING, 0);
            ctx.getContentResolver().update(uri, done, null, null);
        }
        return uri;
    }

    private static void showJsonDialog(final Activity activity, Object owner) {
        VortexGramLogManager.recordMsgMenuJson();
        final String json = serializeToJson(owner, 0, 4, new IdentityHashMap<>());
        VortexGramLogManager.d(activity, "MessageMenu.json: opened len=" + json.length() + " redacted=true");

        final boolean dark = isDarkTheme(activity);
        final boolean amoled = dark && VortexGramPrefs.isAmoledBlack(activity);
        final int bgColor = amoled ? 0xFF000000 : (dark ? 0xFF1E242B : 0xFFFFFFFF);
        final int textColor = dark ? 0xFFE2E8F0 : 0xFF0F172A;
        final int subColor = dark ? 0xFF94A3B8 : 0xFF64748B;
        final int cardBg = amoled ? 0xFF0D1117 : (dark ? 0xFF161B22 : 0xFFF1F5F9);
        final int accent = 0xFF3B82F6;

        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(activity, 18), dp(activity, 16), dp(activity, 18), dp(activity, 12));
        root.setBackground(roundRect(bgColor, dp(activity, 18)));

        TextView titleTv = new TextView(activity);
        titleTv.setText("JSON (TLRPC$Message)");
        titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        titleTv.setTypeface(Typeface.DEFAULT_BOLD);
        titleTv.setTextColor(textColor);
        root.addView(titleTv);

        TextView noteTv = new TextView(activity);
        noteTv.setText(VortexGramLocales.t(activity, "msg_det_json_redacted"));
        noteTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        noteTv.setTextColor(subColor);
        LinearLayout.LayoutParams noteLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        noteLp.topMargin = dp(activity, 3);
        noteLp.bottomMargin = dp(activity, 10);
        root.addView(noteTv, noteLp);

        ScrollView scroll = new ScrollView(activity);
        scroll.setBackground(roundRect(cardBg, dp(activity, 12)));
        int pad = dp(activity, 12);
        scroll.setPadding(pad, pad, pad, pad);

        TextView codeTv = new TextView(activity);
        codeTv.setText(json);
        codeTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        codeTv.setTypeface(Typeface.MONOSPACE);
        codeTv.setTextColor(textColor);
        codeTv.setTextIsSelectable(true);
        scroll.addView(codeTv, new ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        int maxH = Math.min(dp(activity, 420),
            (int) (activity.getResources().getDisplayMetrics().heightPixels * 0.56f));
        root.addView(scroll, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, maxH));

        AlertDialog.Builder builder = new AlertDialog.Builder(activity);
        builder.setView(root);
        final AlertDialog dialog = builder.create();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        }

        LinearLayout btnRow = new LinearLayout(activity);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams btnRowLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        btnRowLp.topMargin = dp(activity, 12);
        root.addView(btnRow, btnRowLp);

        TextView copyBtn = makeDialogButton(activity, VortexGramLocales.t(activity, "msg_menu_copy_all"), accent, false);
        copyBtn.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            copyPlainText(activity, json);
            showToast(activity, VortexGramLocales.t(activity, "msg_menu_copied"));
            dialog.dismiss();
        });
        btnRow.addView(copyBtn);

        TextView closeBtn = makeDialogButton(activity, VortexGramLocales.t(activity, "msg_menu_close"), subColor, false);
        LinearLayout.LayoutParams closeLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        closeLp.leftMargin = dp(activity, 8);
        closeBtn.setOnClickListener(v -> dialog.dismiss());
        btnRow.addView(closeBtn, closeLp);

        dialog.show();
    }

    private static String serializeToJson(Object obj, int depth, int maxDepth, IdentityHashMap<Object, Boolean> seen) {
        if (obj == null) return "null";
        if (obj instanceof Boolean || obj instanceof Number) return obj.toString();
        if (obj instanceof CharSequence) return quoteJson(obj.toString());
        if (obj instanceof byte[]) return "\"<bytes:" + ((byte[]) obj).length + ">\"";
        if (depth >= maxDepth) return quoteJson("<" + obj.getClass().getSimpleName() + ">");
        if (seen.containsKey(obj)) return "\"<ref>\"";
        seen.put(obj, Boolean.TRUE);

        String ind = indent(depth + 1);
        String indClose = indent(depth);

        if (obj instanceof List) {
            List<?> list = (List<?>) obj;
            if (list.isEmpty()) return "[]";
            StringBuilder sb = new StringBuilder("[\n");
            int limit = Math.min(list.size(), 25);
            for (int i = 0; i < limit; i++) {
                sb.append(ind).append(serializeToJson(list.get(i), depth + 1, maxDepth, seen));
                if (i < limit - 1 || list.size() > limit) sb.append(",");
                sb.append("\n");
            }
            if (list.size() > limit) {
                sb.append(ind).append("\"... +").append(list.size() - limit).append(" more\"\n");
            }
            sb.append(indClose).append("]");
            return sb.toString();
        }
        if (obj.getClass().isArray()) {
            int len = Array.getLength(obj);
            if (len == 0) return "[]";
            StringBuilder sb = new StringBuilder("[\n");
            int limit = Math.min(len, 25);
            for (int i = 0; i < limit; i++) {
                sb.append(ind).append(serializeToJson(Array.get(obj, i), depth + 1, maxDepth, seen));
                if (i < limit - 1) sb.append(",");
                sb.append("\n");
            }
            sb.append(indClose).append("]");
            return sb.toString();
        }

        StringBuilder sb = new StringBuilder("{\n");
        sb.append(ind).append("\"_type\": ").append(quoteJson(obj.getClass().getSimpleName()));
        Class<?> cls = obj.getClass();
        int fieldCount = 0;
        while (cls != null && cls != Object.class && fieldCount < 60) {
            for (Field f : cls.getDeclaredFields()) {
                int mod = f.getModifiers();
                if (Modifier.isStatic(mod) || Modifier.isTransient(mod)) continue;
                String name = f.getName();
                if (name.startsWith("this$")) continue;
                try {
                    f.setAccessible(true);
                    Object val = f.get(obj);
                    if (val == null) continue;
                    if (val instanceof Number && ((Number) val).longValue() == 0L) continue;
                    if (val instanceof Boolean && !((Boolean) val)) continue;
                    if (val instanceof List && ((List<?>) val).isEmpty()) continue;

                    sb.append(",\n").append(ind).append(quoteJson(name)).append(": ");
                    if ("access_hash".equals(name) || "file_reference".equals(name) || "bytes".equals(name)) {
                        sb.append("\"<redacted>\"");
                    } else {
                        sb.append(serializeToJson(val, depth + 1, maxDepth, seen));
                    }
                    fieldCount++;
                    if (fieldCount >= 60) break;
                } catch (Throwable ignored) {}
            }
            cls = cls.getSuperclass();
        }
        sb.append("\n").append(indClose).append("}");
        return sb.toString();
    }

    private static String indent(int n) {
        StringBuilder sb = new StringBuilder(n * 2);
        for (int i = 0; i < n; i++) sb.append("  ");
        return sb.toString();
    }

    private static String quoteJson(String s) {
        StringBuilder sb = new StringBuilder(s.length() + 2);
        sb.append('"');
        int len = Math.min(s.length(), 600);
        for (int i = 0; i < len; i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                default:
                    if (c < 0x20) sb.append(String.format(Locale.US, "\\u%04x", (int) c));
                    else sb.append(c);
            }
        }
        if (s.length() > len) sb.append("...");
        sb.append('"');
        return sb.toString();
    }

    // ==================== Reflection, Album & Media Helpers ====================

    private static Object getSelectedMessageObject(Object chatActivity) {
        String fieldName = sSelectedObjectField;
        if (fieldName == null) return null;
        try {
            Field f = findField(chatActivity.getClass(), fieldName);
            if (f != null) {
                f.setAccessible(true);
                return f.get(chatActivity);
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private static List<Object> getSelectedGroupMessages(Object chatActivity) {
        List<Object> result = new ArrayList<>();
        if (chatActivity == null || sSelectedGroupField == null) return result;
        try {
            Field gf = findField(chatActivity.getClass(), sSelectedGroupField);
            if (gf == null) return result;
            gf.setAccessible(true);
            Object group = gf.get(chatActivity);
            if (group == null) return result;

            Object listObj = null;
            if (sGroupListField != null) {
                Field lf = findField(group.getClass(), sGroupListField);
                if (lf != null) {
                    lf.setAccessible(true);
                    listObj = lf.get(group);
                }
            }
            if (!(listObj instanceof List)) {
                for (Field f : group.getClass().getDeclaredFields()) {
                    if (ArrayList.class.isAssignableFrom(f.getType())) {
                        f.setAccessible(true);
                        Object v = f.get(group);
                        if (v instanceof List && !((List<?>) v).isEmpty()) {
                            Object first = ((List<?>) v).get(0);
                            if (extractMessageOwner(first) != null) {
                                sGroupListField = f.getName();
                                listObj = v;
                                break;
                            }
                        }
                    }
                }
            }
            if (listObj instanceof List) {
                for (Object item : (List<?>) listObj) {
                    if (item != null) result.add(item);
                }
            }
        } catch (Throwable ignored) {}
        return result;
    }

    private static List<Object> collectAlbumPhotoOwners(Object chatActivity, Object selectedOwner) {
        List<Object> photos = new ArrayList<>();
        Set<Integer> seenIds = new HashSet<>();
        List<Object> group = getSelectedGroupMessages(chatActivity);
        if (group.size() > 1) {
            for (Object item : group) {
                Object itemOwner = extractMessageOwner(item);
                if (itemOwner != null && isCopyablePhotoMessage(itemOwner)) {
                    int id = getIntField(itemOwner, "id", 0);
                    if (id == 0 || seenIds.add(id)) {
                        photos.add(itemOwner);
                    }
                }
            }
        }
        if (photos.isEmpty() && selectedOwner != null && isCopyablePhotoMessage(selectedOwner)) {
            photos.add(selectedOwner);
        }
        return photos;
    }

    private static void resolveChatGetters(Object chatActivity) {
        if (sChatGettersResolved || chatActivity == null) return;
        sChatGettersResolved = true;
        try {
            Class<?> c = chatActivity.getClass();
            while (c != null && c != Object.class) {
                for (Method m : c.getDeclaredMethods()) {
                    if (m.getParameterTypes().length != 0) continue;
                    if (sGetCurrentChatMethod == null && VortexGramHooks.isTlChatClass(m.getReturnType())) {
                        m.setAccessible(true);
                        sGetCurrentChatMethod = m;
                    } else if (sGetCurrentUserMethod == null && VortexGramHooks.isTlUserClass(m.getReturnType())) {
                        m.setAccessible(true);
                        sGetCurrentUserMethod = m;
                    }
                }
                if (sGetCurrentChatMethod != null && sGetCurrentUserMethod != null) break;
                c = c.getSuperclass();
            }
        } catch (Throwable ignored) {}
    }

    private static Object resolveCurrentChat(Object chatActivity) {
        if (chatActivity == null) return null;
        resolveChatGetters(chatActivity);
        if (sGetCurrentChatMethod != null) {
            try {
                return sGetCurrentChatMethod.invoke(chatActivity);
            } catch (Throwable ignored) {}
        }
        return null;
    }

    private static Object resolveCurrentUser(Object chatActivity) {
        if (chatActivity == null) return null;
        resolveChatGetters(chatActivity);
        if (sGetCurrentUserMethod != null) {
            try {
                return sGetCurrentUserMethod.invoke(chatActivity);
            } catch (Throwable ignored) {}
        }
        return null;
    }

    private static Object extractMessageOwner(Object msgObj) {
        if (msgObj == null) return null;
        String fieldName = sMessageOwnerField;
        if (fieldName != null) {
            try {
                Field f = findField(msgObj.getClass(), fieldName);
                if (f != null) {
                    f.setAccessible(true);
                    Object v = f.get(msgObj);
                    if (v != null && v.getClass().getName().contains("TLRPC$Message")) return v;
                }
            } catch (Throwable ignored) {}
        }
        Class<?> c = msgObj.getClass();
        while (c != null && c != Object.class) {
            for (Field f : c.getDeclaredFields()) {
                if (f.getType().getName().endsWith("TLRPC$Message")) {
                    try {
                        f.setAccessible(true);
                        Object v = f.get(msgObj);
                        if (v != null) {
                            sMessageOwnerField = f.getName();
                            return v;
                        }
                    } catch (Throwable ignored) {}
                }
            }
            c = c.getSuperclass();
        }
        return null;
    }

    private static String extractMessageText(Object chatActivity, Object owner) {
        String ownText = getStringField(owner, "message");
        if (ownText != null && !ownText.trim().isEmpty()) {
            return ownText;
        }
        List<Object> group = getSelectedGroupMessages(chatActivity);
        for (Object item : group) {
            Object itemOwner = extractMessageOwner(item);
            if (itemOwner == null) continue;
            String t = getStringField(itemOwner, "message");
            if (t != null && !t.trim().isEmpty()) {
                return t;
            }
        }
        return ownText;
    }

    private static boolean isCopyablePhotoMessage(Object owner) {
        Object media = getObjField(owner, "media");
        if (media == null) return false;
        String mName = media.getClass().getSimpleName();
        if (mName.contains("Photo")) return getObjField(media, "photo") != null;
        if (mName.contains("Document")) {
            Object doc = getObjField(media, "document");
            if (doc != null) {
                String mime = getStringField(doc, "mime_type");
                if (mime != null) {
                    String lm = mime.toLowerCase(Locale.US);
                    return lm.equals("image/jpeg") || lm.equals("image/png") || lm.equals("image/webp");
                }
            }
        }
        return false;
    }

    private static boolean isVideoOrGifMessage(Object owner) {
        Object media = getObjField(owner, "media");
        if (media == null) return false;
        Object doc = getObjField(media, "document");
        if (doc == null) return false;
        String mime = getStringField(doc, "mime_type");
        if (mime != null && mime.toLowerCase(Locale.US).startsWith("video/")) return true;
        Object attrs = getObjField(doc, "attributes");
        if (attrs instanceof List) {
            for (Object a : (List<?>) attrs) {
                if (a != null && a.getClass().getSimpleName().contains("Video")) return true;
            }
        }
        return false;
    }

    private static Object getFileLoader(Object chatActivity) {
        try {
            Method m = chatActivity.getClass().getMethod("getFileLoader");
            return m.invoke(chatActivity);
        } catch (Throwable ignored) {}
        return null;
    }

    private static File resolveMessageMediaFile(Object chatActivity, Object owner) {
        Object fileLoader = getFileLoader(chatActivity);
        if (fileLoader == null || owner == null) return null;
        try {
            if (sFileLoaderGetPathMsgMethod == null) {
                for (Method m : fileLoader.getClass().getDeclaredMethods()) {
                    Class<?>[] pts = m.getParameterTypes();
                    if (Modifier.isStatic(m.getModifiers())
                        && pts.length == 1
                        && pts[0].getName().endsWith("TLRPC$Message")
                        && m.getReturnType() == File.class) {
                        m.setAccessible(true);
                        sFileLoaderGetPathMsgMethod = m;
                        break;
                    }
                }
            }
            if (sFileLoaderGetPathMsgMethod != null) {
                File f = (File) sFileLoaderGetPathMsgMethod.invoke(null, owner);
                if (f != null && f.exists() && f.length() > 0) return f;
            }
            Object media = getObjField(owner, "media");
            if (media != null) {
                Object doc = getObjField(media, "document");
                if (doc != null) {
                    File f = invokeGetPathToAttach(fileLoader, doc);
                    if (f != null && f.exists() && f.length() > 0) return f;
                }
                Object photo = getObjField(media, "photo");
                if (photo != null) {
                    Object best = findLargestPhotoSizeObject(photo);
                    if (best != null) {
                        File f = invokeGetPathToAttach(fileLoader, best);
                        if (f != null && f.exists() && f.length() > 0) return f;
                    }
                }
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private static File invokeGetPathToAttach(Object fileLoader, Object tlObj) {
        if (fileLoader == null || tlObj == null) return null;
        try {
            if (sFileLoaderGetPathAttachMethod == null) {
                for (Method m : fileLoader.getClass().getDeclaredMethods()) {
                    Class<?>[] pts = m.getParameterTypes();
                    if (pts.length == 2
                        && pts[0].getName().endsWith("TLObject")
                        && pts[1] == boolean.class
                        && m.getReturnType() == File.class) {
                        m.setAccessible(true);
                        sFileLoaderGetPathAttachMethod = m;
                        break;
                    }
                }
            }
            if (sFileLoaderGetPathAttachMethod != null) {
                Object receiver = Modifier.isStatic(sFileLoaderGetPathAttachMethod.getModifiers()) ? null : fileLoader;
                return (File) sFileLoaderGetPathAttachMethod.invoke(receiver, tlObj, Boolean.TRUE);
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private static Uri getFileProviderUri(Context ctx, String authority, File file) {
        try {
            if (!sFileProviderResolved) {
                sFileProviderResolved = true;
                Class<?> fpCls = Class.forName("androidx.core.content.FileProvider");
                for (Method m : fpCls.getDeclaredMethods()) {
                    Class<?>[] pts = m.getParameterTypes();
                    if (Modifier.isStatic(m.getModifiers())
                        && pts.length == 3
                        && pts[0] == Context.class
                        && pts[1] == String.class
                        && pts[2] == File.class
                        && m.getReturnType() == Uri.class) {
                        m.setAccessible(true);
                        sFileProviderGetUriMethod = m;
                        break;
                    }
                }
            }
            if (sFileProviderGetUriMethod != null) {
                return (Uri) sFileProviderGetUriMethod.invoke(null, ctx, authority, file);
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private static int[] extractLargestPhotoSize(Object photo) {
        Object best = findLargestPhotoSizeObject(photo);
        if (best == null) return null;
        int w = getIntField(best, "w", 0);
        int h = getIntField(best, "h", 0);
        int sz = getIntField(best, "size", 0);
        return (w > 0 && h > 0) ? new int[]{w, h, sz} : null;
    }

    private static Object findLargestPhotoSizeObject(Object photo) {
        Object sizesObj = getObjField(photo, "sizes");
        if (!(sizesObj instanceof List)) return null;
        Object best = null;
        int bestArea = -1;
        for (Object s : (List<?>) sizesObj) {
            if (s == null) continue;
            String sn = s.getClass().getSimpleName();
            if (sn.contains("Stripped") || sn.contains("Path") || sn.contains("Empty")) continue;
            int w = getIntField(s, "w", 0);
            int h = getIntField(s, "h", 0);
            int area = w * h;
            if (area > bestArea) {
                bestArea = area;
                best = s;
            }
        }
        return best;
    }

    private static boolean hasUsableThumb(Object doc) {
        return findLargestThumbObject(doc) != null;
    }

    private static Object findLargestThumbObject(Object doc) {
        Object thumbsObj = getObjField(doc, "thumbs");
        if (!(thumbsObj instanceof List)) return null;
        Object best = null;
        int bestArea = -1;
        for (Object s : (List<?>) thumbsObj) {
            if (s == null) continue;
            String sn = s.getClass().getSimpleName();
            if (sn.contains("Stripped") || sn.contains("Path") || sn.contains("Empty")) continue;
            int w = getIntField(s, "w", 0);
            int h = getIntField(s, "h", 0);
            int area = w * h;
            if (area > bestArea) {
                bestArea = area;
                best = s;
            }
        }
        return best;
    }

    private static void extractDocumentAttributes(Context ctx, Object doc, List<String[]> rows) {
        Object attrsObj = getObjField(doc, "attributes");
        if (!(attrsObj instanceof List)) return;
        for (Object a : (List<?>) attrsObj) {
            if (a == null) continue;
            String name = a.getClass().getSimpleName();
            if (name.contains("Filename")) {
                String fn = getStringField(a, "file_name");
                if (!TextUtils.isEmpty(fn)) {
                    rows.add(new String[]{VortexGramLocales.t(ctx, "msg_det_filename"), fn});
                }
            } else if (name.contains("Video") || name.contains("ImageSize")) {
                int w = getIntField(a, "w", 0);
                int h = getIntField(a, "h", 0);
                if (w > 0 && h > 0) {
                    rows.add(new String[]{VortexGramLocales.t(ctx, "msg_det_res"), w + " x " + h});
                }
                double dur = getDoubleOrIntField(a, "duration");
                if (dur > 0) {
                    rows.add(new String[]{VortexGramLocales.t(ctx, "msg_det_duration"), formatDuration((int) Math.round(dur))});
                }
            } else if (name.contains("Audio")) {
                double dur = getDoubleOrIntField(a, "duration");
                if (dur > 0) {
                    rows.add(new String[]{VortexGramLocales.t(ctx, "msg_det_duration"), formatDuration((int) Math.round(dur))});
                }
                String performer = getStringField(a, "performer");
                String title = getStringField(a, "title");
                if (!TextUtils.isEmpty(performer) || !TextUtils.isEmpty(title)) {
                    String track = (!TextUtils.isEmpty(performer) ? performer + " - " : "")
                        + (!TextUtils.isEmpty(title) ? title : "");
                    rows.add(new String[]{VortexGramLocales.t(ctx, "msg_det_audio"), track});
                }
            } else if (name.contains("Sticker")) {
                String alt = getStringField(a, "alt");
                if (!TextUtils.isEmpty(alt)) {
                    rows.add(new String[]{VortexGramLocales.t(ctx, "msg_det_type_sticker"), alt});
                }
            }
        }
    }

    private static String formatPeer(Object peer) {
        if (peer == null) return null;
        long uid = getLongField(peer, "user_id", 0L);
        if (uid != 0L) return String.valueOf(uid);
        long cid = getLongField(peer, "channel_id", 0L);
        if (cid != 0L) return "-100" + cid;
        long gid = getLongField(peer, "chat_id", 0L);
        if (gid != 0L) return "-" + gid;
        return null;
    }

    private static String formatBytes(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format(Locale.US, "%.1f KB", bytes / 1024.0);
        return String.format(Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0));
    }

    private static String formatDuration(int sec) {
        int m = sec / 60;
        int s = sec % 60;
        if (m >= 60) {
            int h = m / 60;
            m = m % 60;
            return String.format(Locale.US, "%d:%02d:%02d", h, m, s);
        }
        return String.format(Locale.US, "%d:%02d", m, s);
    }

    private static void copyFileBytes(File src, File dst) throws Exception {
        try (InputStream is = new FileInputStream(src); OutputStream os = new FileOutputStream(dst)) {
            byte[] buf = new byte[16384];
            int n;
            while ((n = is.read(buf)) > 0) os.write(buf, 0, n);
        }
    }

    private static void copyPlainText(Context ctx, String text) {
        ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("VortexGram", text));
        }
    }

    private static void showToast(Context ctx, String msg) {
        Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show();
    }

    private static Activity resolveActivity(Object chatActivity) {
        if (chatActivity == null) return null;
        try {
            Method m = chatActivity.getClass().getMethod("getParentActivity");
            Object act = m.invoke(chatActivity);
            if (act instanceof Activity) return (Activity) act;
        } catch (Throwable ignored) {}
        return null;
    }

    private static Context resolveContext(Object chatActivity) {
        Activity act = resolveActivity(chatActivity);
        if (act != null) return act;
        return VortexGramPrefs.getAppContext();
    }

    private static int resolveDrawableId(Context ctx, String name, int fallback) {
        try {
            int id = ctx.getResources().getIdentifier(name, "drawable", ctx.getPackageName());
            if (id != 0) return id;
        } catch (Throwable ignored) {}
        return fallback;
    }


    private static boolean isDarkTheme(Context ctx) {
        int mode = ctx.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return mode == Configuration.UI_MODE_NIGHT_YES;
    }

    private static int dp(Context ctx, float value) {
        return Math.round(value * ctx.getResources().getDisplayMetrics().density);
    }

    private static GradientDrawable roundRect(int color, int radiusPx) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(radiusPx);
        return d;
    }

    private static TextView makeDialogButton(Context ctx, String text, int color, boolean filled) {
        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTextColor(filled ? 0xFFFFFFFF : color);
        tv.setPadding(dp(ctx, 14), dp(ctx, 8), dp(ctx, 14), dp(ctx, 8));
        if (filled) tv.setBackground(roundRect(color, dp(ctx, 18)));
        return tv;
    }

    private static TextView makeChipButton(Context ctx, String text, int bgColor, int textColor) {
        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTextColor(textColor);
        tv.setPadding(dp(ctx, 12), dp(ctx, 7), dp(ctx, 12), dp(ctx, 7));
        tv.setBackground(roundRect(bgColor, dp(ctx, 14)));
        return tv;
    }

    private static Field findField(Class<?> cls, String name) {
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

    private static Object getObjField(Object obj, String name) {
        if (obj == null) return null;
        try {
            Field f = findField(obj.getClass(), name);
            if (f != null) {
                f.setAccessible(true);
                return f.get(obj);
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private static String getStringField(Object obj, String name) {
        Object v = getObjField(obj, name);
        return v instanceof String ? (String) v : null;
    }

    private static boolean getBoolField(Object obj, String name, boolean def) {
        Object v = getObjField(obj, name);
        return v instanceof Boolean ? (Boolean) v : def;
    }

    private static int getIntField(Object obj, String name, int def) {
        Object v = getObjField(obj, name);
        return v instanceof Number ? ((Number) v).intValue() : def;
    }

    private static long getLongField(Object obj, String name, long def) {
        Object v = getObjField(obj, name);
        return v instanceof Number ? ((Number) v).longValue() : def;
    }

    private static double getDoubleOrIntField(Object obj, String name) {
        Object v = getObjField(obj, name);
        return v instanceof Number ? ((Number) v).doubleValue() : 0.0;
    }

    // ==================== 4. Repeat Message / Album ====================

    private static void handleRepeatAction(Object chatActivity, Context ctx, Object msgObj, Object owner) {
        if (chatActivity == null || msgObj == null) return;
        try {
            ArrayList<Object> list = new ArrayList<>();
            List<Object> groupMsgs = getSelectedGroupMessages(chatActivity);
            if (groupMsgs.size() > 1) {
                list.addAll(groupMsgs);
            } else {
                list.add(msgObj);
            }
            boolean noQuote = VortexGramPrefs.isMsgMenuRepeatNoQuoteEnabled(ctx);
            boolean isAlbum = list.size() > 1;
            long dialogId = resolveDialogId(chatActivity, owner);
            if (dialogId != 0L) {
                VortexGramHooks.suppressSendConfirmForPeer(dialogId, 4500L);
            }

            // Protected (noforwards) chats/channels reject server-side forwardMessages with CHAT_FORWARDS_RESTRICTED.
            // Fall back to sending a clean local copy via SendMessagesHelper.
            int account = resolveAccount(chatActivity);
            int localCopyResult = VortexGramHooks.trySendLocalCopyForNoForwards(ctx, account, list, dialogId);
            if (localCopyResult >= 0) {
                if (localCopyResult > 0) {
                    VortexGramLogManager.recordMsgMenuRepeat();
                    VortexGramLogManager.d(ctx, "MessageMenu.repeat: sent via local copy (noforwards) count="
                        + localCopyResult + " dialog=" + dialogId);
                } else {
                    VortexGramLogManager.d(ctx, "MessageMenu.repeat: noforwards media not downloaded yet dialog=" + dialogId);
                    showToast(ctx, VortexGramLocales.t(ctx, "quick_save_download_first"));
                }
                return;
            }

            if (sForwardSelfMethodName == null) return;
            if (!noQuote) {
                VortexGramHooks.setForceQuoteOverride(4500L);
            }
            Method fwd = findMethodByNameAndParams(chatActivity.getClass(), sForwardSelfMethodName,
                ArrayList.class, boolean.class, boolean.class, boolean.class, int.class, long.class);
            if (fwd == null) {
                VortexGramLogManager.w(ctx, "MessageMenu.repeat: method not found (" + sForwardSelfMethodName + ")");
                return;
            }
            fwd.setAccessible(true);
            fwd.invoke(chatActivity, list, noQuote, isAlbum, isAlbum, 0, 0L);
            VortexGramLogManager.recordMsgMenuRepeat();
            VortexGramLogManager.d(ctx, "MessageMenu.repeat: sent count=" + list.size()
                + " noQuote=" + noQuote + " dialog=" + dialogId);
        } catch (Throwable t) {
            VortexGramLogManager.e(ctx, "MessageMenu.repeat failed", t);
        }
    }

    // ==================== 5. Reply in PM ====================

    private static long resolveReplyPmTargetUserId(Object chatActivity, Object owner) {
        try {
            if (owner == null) return 0L;
            // Never show Reply in PM on own outgoing messages
            if (getBoolField(owner, "out", false)) return 0L;
            Object currentChat = resolveCurrentChat(chatActivity);
            if (currentChat == null) return 0L;
            if (getBoolField(currentChat, "broadcast", false)) return 0L;
            Object fromId = getObjField(owner, "from_id");
            if (fromId == null) return 0L;
            long uid = getLongField(fromId, "user_id", 0L);
            if (uid <= 0L) return 0L;
            long myUid = resolveClientUserId(chatActivity);
            if (myUid > 0L && uid == myUid) return 0L;
            return uid;
        } catch (Throwable ignored) {
            return 0L;
        }
    }

    private static void handleReplyInPmAction(Object chatActivity, final Context ctx, final Object msgObj, Object owner) {
        if (chatActivity == null || msgObj == null || sChatActivityClassName == null || sReplyPanelMethodName == null) return;
        final long targetUserId = resolveReplyPmTargetUserId(chatActivity, owner);
        if (targetUserId <= 0L) return;
        try {
            Bundle args = new Bundle();
            args.putLong("user_id", targetUserId);
            Class<?> chatCls = Class.forName(sChatActivityClassName, false, chatActivity.getClass().getClassLoader());
            final Object pmChat = chatCls.getConstructor(Bundle.class).newInstance(args);
            if (!invokePresentFragment(chatActivity, pmChat, false)) {
                VortexGramLogManager.w(ctx, "MessageMenu.replyPm: presentFragment failed");
                return;
            }
            VortexGramLogManager.recordMsgMenuReplyPm();
            VortexGramLogManager.d(ctx, "MessageMenu.replyPm: opened PM user=" + targetUserId);
            new Handler(Looper.getMainLooper()).postDelayed(() -> {
                try {
                    Method m = findSingleArgMethod(pmChat.getClass(), sReplyPanelMethodName, msgObj.getClass());
                    if (m != null) {
                        m.setAccessible(true);
                        m.invoke(pmChat, msgObj);
                        VortexGramLogManager.d(ctx, "MessageMenu.replyPm: reply panel attached");
                    } else {
                        VortexGramLogManager.w(ctx, "MessageMenu.replyPm: reply method not found (" + sReplyPanelMethodName + ")");
                    }
                } catch (Throwable t) {
                    VortexGramLogManager.e(ctx, "MessageMenu.replyPm: attach reply panel failed", t);
                }
            }, 240L);
        } catch (Throwable t) {
            VortexGramLogManager.e(ctx, "MessageMenu.replyPm failed", t);
        }
    }

    // ==================== 6. Local Bookmarks & In-Chat 3-Dots Menu ====================

    /**
     * Hooked right before return-object in ChatActivity.createView(Context)View.
     * Injects the "Bookmarks" item into the chat/channel/group 3-dots overflow menu.
     */
    public static void onCreateChatHeaderMenu(Object chatActivity) {
        if (chatActivity == null || sHeaderItemFieldName == null || sAddSubItemMethodName == null) return;
        Context ctx = resolveContext(chatActivity);
        if (ctx == null) return;
        try {
            Object headerItem = getObjField(chatActivity, sHeaderItemFieldName);
            if (headerItem == null) return;
            Method addSub = findMethodByNameAndParams(
                headerItem.getClass(), sAddSubItemMethodName, int.class, int.class, String.class);
            if (addSub == null) return;
            addSub.setAccessible(true);
            long dialogId = resolveDialogId(chatActivity, null);
            if (VortexGramPrefs.isMsgMenuBookmarksEnabled(ctx)) {
                int iconRes = resolveDrawableId(ctx, "msg_saved", 0x7f080673);
                String label = VortexGramLocales.t(ctx, "msg_menu_bookmarks_menu");
                addSub.invoke(headerItem, OPTION_HEADER_BOOKMARKS, iconRes, label);
                VortexGramLogManager.d(ctx, "MessageMenu.bookmark: injected header menu item dialog=" + dialogId);
            }
            if (dialogId != 0 && (VortexGramPrefs.isPinnedMenuEnabled(ctx) || VortexGramPrefs.isHidePinnedMessages(ctx))) {
                boolean hidden = VortexGramInputTools.shouldHidePinnedForDialog(ctx, dialogId);
                int pinIcon = hidden
                    ? resolveDrawableId(ctx, "msg_pin", 0x7f080639)
                    : resolveDrawableId(ctx, "msg_unpin", 0x7f0806b1);
                String pinLabel = VortexGramLocales.t(
                    ctx, hidden ? "chat_menu_show_pinned" : "chat_menu_hide_pinned");
                Object subItem = addSub.invoke(headerItem, OPTION_HEADER_TOGGLE_PINNED, pinIcon, pinLabel);
                if (subItem != null) {
                    boolean knownHasPinned;
                    synchronized (sPinnedToggleSubItems) {
                        sPinnedToggleSubItems.put(chatActivity, subItem);
                        knownHasPinned = Boolean.TRUE.equals(sChatHasPinned.get(chatActivity));
                    }
                    applySubItemVisibility(subItem, knownHasPinned);
                }
            }
            if (dialogId != 0 && VortexGramPrefs.isAlwaysAddToFolder(ctx)
                && sAddToFolderSheetClass != null && !sAddToFolderSheetClass.isEmpty()
                && (dialogId > 0 || VortexGramChatList.isDialogInMyChats(0, dialogId))) {
                int folderIcon = resolveDrawableId(ctx, "msg_addfolder", 0x7f080542);
                String folderLabel = VortexGramLocales.t(ctx, "chat_menu_add_to_folder");
                addSub.invoke(headerItem, OPTION_HEADER_ADD_TO_FOLDER, folderIcon, folderLabel);
            }
            if (dialogId != 0 && VortexGramMediaTools.isMediaEnhancerPatched() && VortexGramPrefs.isClearChatCache(ctx)) {
                int cacheIcon = resolveDrawableId(ctx, "msg_clearcache", 0x7f080573);
                String cacheLabel = VortexGramLocales.t(ctx, "clear_chat_cache_menu");
                addSub.invoke(headerItem, OPTION_HEADER_CLEAR_CACHE, cacheIcon, cacheLabel);
            }
        } catch (Throwable t) {
            VortexGramLogManager.w(ctx, "MessageMenu.header: inject error: " + t.getMessage());
        }
    }

    /**
     * Hooked at index 0 of ChatActivity's ActionBarMenuOnItemClick.onItemClick(I)V.
     */
    /**
     * Dynamically shows or hides the 3-dots Hide/Show pinned item based on whether the dialog
     * actually has a pinned message (visible or hidden), and keeps its label/icon synchronized.
     */
    public static void updateHeaderPinnedItem(Object chatActivity, boolean hasPinned) {
        if (chatActivity == null) return;
        Object subItem;
        synchronized (sPinnedToggleSubItems) {
            sChatHasPinned.put(chatActivity, hasPinned);
            subItem = sPinnedToggleSubItems.get(chatActivity);
        }
        if (subItem == null) return;
        try {
            Context ctx = resolveContext(chatActivity);
            if (ctx == null) ctx = VortexGramPrefs.getAppContext();
            if (ctx == null) return;
            boolean featureEnabled = VortexGramPrefs.isPinnedMenuEnabled(ctx)
                || VortexGramPrefs.isHidePinnedMessages(ctx);
            boolean visible = hasPinned && featureEnabled;
            applySubItemVisibility(subItem, visible);
            if (visible) {
                long dialogId = resolveDialogId(chatActivity, null);
                boolean hidden = VortexGramInputTools.shouldHidePinnedForDialog(ctx, dialogId);
                int pinIcon = hidden
                    ? resolveDrawableId(ctx, "msg_pin", 0x7f080639)
                    : resolveDrawableId(ctx, "msg_unpin", 0x7f0806b1);
                String pinLabel = VortexGramLocales.t(
                    ctx, hidden ? "chat_menu_show_pinned" : "chat_menu_hide_pinned");
                applySubItemTextAndIcon(subItem, pinLabel, pinIcon);
            }
        } catch (Throwable ignored) {}
    }

    private static void applySubItemVisibility(Object subItem, boolean visible) {
        if (subItem == null) return;
        int vis = visible ? android.view.View.VISIBLE : android.view.View.GONE;
        try {
            if (subItem instanceof android.view.View) {
                ((android.view.View) subItem).setVisibility(vis);
                return;
            }
            Class<?> cls = subItem.getClass();
            Method visMethod = null;
            if (sSubItemSetVisMethodName != null) {
                visMethod = findMethodByNameAndParams(cls, sSubItemSetVisMethodName, int.class);
            }
            if (visMethod == null) {
                visMethod = findMethodByNameAndParams(cls, "setVisibility", int.class);
            }
            if (visMethod != null) {
                visMethod.setAccessible(true);
                visMethod.invoke(subItem, vis);
            }
        } catch (Throwable ignored) {}
    }

    private static void applySubItemTextAndIcon(Object subItem, String label, int iconResId) {
        if (subItem == null) return;
        try {
            Class<?> cls = subItem.getClass();
            Method textMethod = null;
            if (sSubItemSetTextMethodName != null) {
                textMethod = findMethodByNameAndParams(cls, sSubItemSetTextMethodName, CharSequence.class);
            }
            if (textMethod == null) {
                textMethod = findMethodByNameAndParams(cls, "setText", CharSequence.class);
            }
            if (textMethod == null) {
                Class<?> c = cls;
                while (c != null && c != Object.class && textMethod == null) {
                    for (Method m : c.getDeclaredMethods()) {
                        Class<?>[] p = m.getParameterTypes();
                        if (p.length == 1 && p[0] == CharSequence.class && m.getReturnType() == void.class) {
                            textMethod = m;
                            break;
                        }
                    }
                    c = c.getSuperclass();
                }
            }
            if (textMethod != null) {
                textMethod.setAccessible(true);
                textMethod.invoke(subItem, label);
            }

            if (iconResId != 0) {
                Method iconMethod = null;
                if (sSubItemSetIconMethodName != null) {
                    iconMethod = findMethodByNameAndParams(cls, sSubItemSetIconMethodName, int.class);
                }
                if (iconMethod == null) {
                    iconMethod = findMethodByNameAndParams(cls, "setIcon", int.class);
                }
                if (iconMethod != null) {
                    iconMethod.setAccessible(true);
                    iconMethod.invoke(subItem, iconResId);
                }
            }
        } catch (Throwable ignored) {}
    }

    public static boolean onHeaderMenuItemClick(Object menuClickListener, int itemId) {
        if (menuClickListener == null) return false;
        if (itemId == -1) {
            try {
                Object chatActivity = extractChatActivityFromListener(menuClickListener);
                if (chatActivity != null && VortexGramInputTools.handleChatBackPressed(chatActivity, true)) {
                    return true;
                }
            } catch (Throwable ignored) {}
            return false;
        }
        if (itemId == OPTION_HEADER_TOGGLE_PINNED) {
            try {
                Object chatActivity = extractChatActivityFromListener(menuClickListener);
                if (chatActivity == null) return true;
                Context ctx = resolveContext(chatActivity);
                if (ctx == null) ctx = VortexGramPrefs.getAppContext();
                if (ctx == null) return true;
                long dialogId = resolveDialogId(chatActivity, null);
                if (dialogId == 0) return true;
                boolean globalHide = VortexGramHooks.shouldHidePinnedMessages();
                boolean currentlyHidden = VortexGramInputTools.shouldHidePinnedForDialog(ctx, dialogId);
                boolean nextHidden = !currentlyHidden;
                if (globalHide) {
                    VortexGramPrefs.setPinnedGlobalShown(ctx, dialogId, !nextHidden);
                } else {
                    VortexGramPrefs.setPinnedManualHidden(ctx, dialogId, nextHidden);
                }
                VortexGramInputTools.refreshPinnedMessageView(chatActivity);
                int nextIcon = nextHidden
                    ? resolveDrawableId(ctx, "msg_pin", 0x7f080639)
                    : resolveDrawableId(ctx, "msg_unpin", 0x7f0806b1);
                String nextLabel = VortexGramLocales.t(
                    ctx, nextHidden ? "chat_menu_show_pinned" : "chat_menu_hide_pinned");
                Object subItem;
                synchronized (sPinnedToggleSubItems) {
                    subItem = sPinnedToggleSubItems.get(chatActivity);
                }
                if (subItem != null) {
                    applySubItemTextAndIcon(subItem, nextLabel, nextIcon);
                }
                VortexGramLogManager.d(ctx, "PinnedToggle: dialog=" + dialogId + " mode=" + (globalHide ? "global" : "manual") + " hidden=" + nextHidden);
            } catch (Throwable t) {
                Context ctx = VortexGramPrefs.getAppContext();
                if (ctx != null) VortexGramLogManager.e(ctx, "PinnedToggle: click failed", t);
            }
            return true;
        }
        if (itemId == OPTION_HEADER_ADD_TO_FOLDER) {
            try {
                Object chatActivity = extractChatActivityFromListener(menuClickListener);
                if (chatActivity != null) {
                    long dialogId = resolveDialogId(chatActivity, null);
                    Object dialogsAct = VortexGramChatList.getActiveDialogsActivity();
                    String meta = sAddToFolderSheetClass;
                    if (dialogId != 0 && dialogsAct != null && meta != null && !meta.isEmpty()) {
                        String[] parts = meta.split("\\|", -1);
                        String sheetClsName = parts[0];
                        String cbClsName = parts.length > 1 ? parts[1] : "";
                        String cbFieldName = parts.length > 2 ? parts[2] : "";
                        byte cbCase = 0;
                        if (parts.length > 3 && !parts[3].isEmpty()) {
                            try { cbCase = (byte) Integer.parseInt(parts[3]); } catch (Throwable ignored) {}
                        }
                        String ownerClsName = parts.length > 4 ? parts[4] : "";
                        String selectedFieldName = parts.length > 5 ? parts[5] : "";

                        ArrayList<Long> ids = new ArrayList<>(1);
                        ids.add(dialogId);

                        // Populate DialogsActivity's selectedDialogs list natively while sheet is open
                        Field selField = null;
                        ArrayList<Long> savedSelected = null;
                        ArrayList<Long> targetSelList = null;
                        if (!selectedFieldName.isEmpty()) {
                            try {
                                selField = findField(dialogsAct.getClass(), selectedFieldName);
                                if (selField != null) {
                                    selField.setAccessible(true);
                                    Object curSel = selField.get(dialogsAct);
                                    if (curSel instanceof ArrayList) {
                                        @SuppressWarnings("unchecked")
                                        ArrayList<Long> liveList = (ArrayList<Long>) curSel;
                                        savedSelected = new ArrayList<>(liveList);
                                        liveList.clear();
                                        liveList.add(dialogId);
                                        targetSelList = liveList;
                                    }
                                }
                            } catch (Throwable ignored) {}
                        }

                        ClassLoader cl = dialogsAct.getClass().getClassLoader();
                        Class<?> sheetCls = Class.forName(sheetClsName, false, cl);
                        java.lang.reflect.Constructor<?> ctor = sheetCls.getConstructor(dialogsAct.getClass(), ArrayList.class);
                        ctor.setAccessible(true);
                        Object dialog = ctor.newInstance(dialogsAct, ids);

                        // Wire native save callback (we4.s1 = new Lrj2(new Lyd2(dialogsAct, 0), cbCase))
                        boolean wiredCb = false;
                        if (!cbClsName.isEmpty() && !cbFieldName.isEmpty() && !ownerClsName.isEmpty()) {
                            try {
                                Class<?> ownerCls = Class.forName(ownerClsName, false, cl);
                                java.lang.reflect.Constructor<?> ownerCtor = ownerCls.getConstructor(Object.class, byte.class);
                                ownerCtor.setAccessible(true);
                                Object ownerObj = ownerCtor.newInstance(dialogsAct, (byte) 0);

                                Class<?> cbCls = Class.forName(cbClsName, false, cl);
                                java.lang.reflect.Constructor<?> cbCtor = cbCls.getConstructor(Object.class, byte.class);
                                cbCtor.setAccessible(true);
                                Object cbObj = cbCtor.newInstance(ownerObj, cbCase);

                                Field cbField = findField(sheetCls, cbFieldName);
                                if (cbField != null) {
                                    cbField.setAccessible(true);
                                    cbField.set(dialog, cbObj);
                                    wiredCb = true;
                                }
                            } catch (Throwable cbErr) {
                                Context appCtx = resolveContext(chatActivity);
                                if (appCtx != null) VortexGramLogManager.w(appCtx, "AddToFolder: cb wire warn: " + cbErr.getMessage());
                            }
                        }

                        Method showDlg = findMethodByNameAndParams(chatActivity.getClass(), "showDialog", android.app.Dialog.class);
                        if (showDlg != null && dialog instanceof android.app.Dialog) {
                            final android.app.Dialog dlg = (android.app.Dialog) dialog;
                            final ArrayList<Long> fTargetSel = targetSelList;
                            final ArrayList<Long> fSavedSel = savedSelected;
                            showDlg.setAccessible(true);
                            showDlg.invoke(chatActivity, dlg);
                            if (fTargetSel != null && fSavedSel != null) {
                                try {
                                    android.view.Window win = dlg.getWindow();
                                    android.view.View decor = (win != null) ? win.getDecorView() : null;
                                    if (decor != null) {
                                        decor.addOnAttachStateChangeListener(new android.view.View.OnAttachStateChangeListener() {
                                            @Override
                                            public void onViewAttachedToWindow(android.view.View v) {}
                                            @Override
                                            public void onViewDetachedFromWindow(android.view.View v) {
                                                v.removeOnAttachStateChangeListener(this);
                                                try {
                                                    fTargetSel.clear();
                                                    fTargetSel.addAll(fSavedSel);
                                                } catch (Throwable ignored) {}
                                            }
                                        });
                                    }
                                } catch (Throwable ignored) {}
                            }
                            Context appCtx = resolveContext(chatActivity);
                            if (appCtx != null) {
                                VortexGramLogManager.d(appCtx, "AddToFolder: opened native sheet from chat 3-dots dialog=" + dialogId + " cb=" + wiredCb);
                            }
                        }
                    }
                }
            } catch (Throwable t) {
                Context appCtx = VortexGramPrefs.getAppContext();
                if (appCtx != null) VortexGramLogManager.e(appCtx, "AddToFolder: header click failed", t);
            }
            return true;
        }
        if (itemId == OPTION_HEADER_CLEAR_CACHE) {
            try {
                Object chatActivity = extractChatActivityFromListener(menuClickListener);
                if (chatActivity != null) {
                    Context ctx = resolveContext(chatActivity);
                    long dialogId = resolveDialogId(chatActivity, null);
                    VortexGramMediaTools.triggerClearChatCacheFromChat(chatActivity, ctx, dialogId);
                }
            } catch (Throwable t) {
                Context ctx = VortexGramPrefs.getAppContext();
                if (ctx != null) VortexGramLogManager.e(ctx, "ClearChatCache: header click failed", t);
            }
            return true;
        }
        if (itemId != OPTION_HEADER_BOOKMARKS) return false;
        try {
            Object chatActivity = extractChatActivityFromListener(menuClickListener);
            if (chatActivity == null) {
                Context appCtx = VortexGramPrefs.getAppContext();
                if (appCtx != null) VortexGramLogManager.w(appCtx, "MessageMenu.bookmark: header click chatActivity=null");
                return true;
            }
            Activity activity = resolveActivity(chatActivity);
            if (activity == null || activity.isFinishing()) {
                Context appCtx = VortexGramPrefs.getAppContext();
                if (appCtx != null) VortexGramLogManager.w(appCtx, "MessageMenu.bookmark: header click activity=null");
                return true;
            }
            long dialogId = resolveDialogId(chatActivity, null);
            Object currentChat = resolveCurrentChat(chatActivity);
            Object currentUser = resolveCurrentUser(chatActivity);
            String chatTitle = formatChatOrUserDisplay(currentChat, currentUser);
            int chatScope;
            if (currentChat != null) {
                chatScope = getBoolField(currentChat, "broadcast", false)
                    ? BOOKMARK_SCOPE_CHANNEL : BOOKMARK_SCOPE_GROUP;
            } else {
                chatScope = BOOKMARK_SCOPE_DM;
            }
            VortexGramLogManager.d(activity, "MessageMenu.bookmark: opened chat sheet dialog=" + dialogId
                + " scope=" + chatScope);
            showBookmarksDialog(activity, chatActivity, dialogId, chatTitle, chatScope, null);
        } catch (Throwable t) {
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx != null) {
                VortexGramLogManager.e(ctx, "MessageMenu.bookmark: header click failed", t);
            }
        }
        return true;
    }

    private static Object extractChatActivityFromListener(Object listener) {
        if (listener == null) return null;
        String chatClsName = sChatActivityClassName;
        Class<?> c = listener.getClass();
        while (c != null && c != Object.class) {
            for (Field f : c.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers())) continue;
                if (chatClsName != null && chatClsName.equals(f.getType().getName())) {
                    try {
                        f.setAccessible(true);
                        Object v = f.get(listener);
                        if (v != null) return v;
                    } catch (Throwable ignored) {}
                }
            }
            c = c.getSuperclass();
        }
        return null;
    }

    private static final class BookmarkEntry {
        long dialogId;
        int msgId;
        String chatTitle;
        String preview;
        long savedAt;
    }

    private static void handleToggleBookmarkAction(Object chatActivity, Context ctx, Object owner) {
        long dialogId = resolveDialogId(chatActivity, owner);
        int msgId = getIntField(owner, "id", 0);
        if (dialogId == 0L || msgId <= 0) return;

        Object currentChat = resolveCurrentChat(chatActivity);
        Object currentUser = resolveCurrentUser(chatActivity);
        String chatTitle = formatChatOrUserDisplay(currentChat, currentUser);
        if (chatTitle == null || chatTitle.trim().isEmpty()) {
            chatTitle = "Chat " + dialogId;
        }
        String text = extractMessageText(chatActivity, owner);
        String preview;
        if (text != null && !text.trim().isEmpty()) {
            preview = text.trim().replace('\n', ' ');
            if (preview.length() > 110) preview = preview.substring(0, 107) + "...";
        } else {
            Object media = getObjField(owner, "media");
            String mt = resolveReadableMediaType(ctx, owner, media);
            preview = (mt != null && !mt.isEmpty()) ? ("[" + mt + "]") : ("#" + msgId);
        }

        boolean added = toggleBookmark(ctx, dialogId, msgId, chatTitle, preview);
        VortexGramLogManager.recordMsgMenuBookmark();
        VortexGramLogManager.d(ctx, "MessageMenu.bookmark: " + (added ? "added" : "removed")
            + " dialog=" + dialogId + " msgId=" + msgId);
        showToast(ctx, VortexGramLocales.t(ctx, added ? "msg_menu_bookmark_added" : "msg_menu_bookmark_removed"));
    }

    public static synchronized int getBookmarksCount(Context ctx) {
        if (ctx == null) return 0;
        return loadBookmarks(ctx).size();
    }

    private static synchronized boolean isBookmarked(Context ctx, long dialogId, int msgId) {
        List<BookmarkEntry> list = loadBookmarks(ctx);
        for (BookmarkEntry e : list) {
            if (e.dialogId == dialogId && e.msgId == msgId) return true;
        }
        return false;
    }

    private static synchronized boolean toggleBookmark(Context ctx, long dialogId, int msgId,
                                                       String chatTitle, String preview) {
        List<BookmarkEntry> list = loadBookmarks(ctx);
        for (int i = 0; i < list.size(); i++) {
            BookmarkEntry e = list.get(i);
            if (e.dialogId == dialogId && e.msgId == msgId) {
                list.remove(i);
                saveBookmarks(ctx, list);
                return false;
            }
        }
        BookmarkEntry entry = new BookmarkEntry();
        entry.dialogId = dialogId;
        entry.msgId = msgId;
        entry.chatTitle = chatTitle != null ? chatTitle : "";
        entry.preview = preview != null ? preview : "";
        entry.savedAt = System.currentTimeMillis();
        list.add(0, entry);
        saveBookmarks(ctx, list);
        return true;
    }

    private static synchronized void removeBookmarkAt(Context ctx, long dialogId, int msgId) {
        List<BookmarkEntry> list = loadBookmarks(ctx);
        boolean changed = false;
        for (int i = list.size() - 1; i >= 0; i--) {
            BookmarkEntry e = list.get(i);
            if (e.dialogId == dialogId && e.msgId == msgId) {
                list.remove(i);
                changed = true;
            }
        }
        if (changed) saveBookmarks(ctx, list);
    }

    private static synchronized void clearBookmarksForDialog(Context ctx, long filterDialogId) {
        if (filterDialogId == 0L) {
            saveBookmarks(ctx, new ArrayList<>());
            return;
        }
        List<BookmarkEntry> list = loadBookmarks(ctx);
        List<BookmarkEntry> kept = new ArrayList<>();
        for (BookmarkEntry e : list) {
            if (e.dialogId != filterDialogId) kept.add(e);
        }
        saveBookmarks(ctx, kept);
    }

    private static List<BookmarkEntry> loadBookmarks(Context ctx) {
        List<BookmarkEntry> out = new ArrayList<>();
        if (ctx == null) return out;
        File f = new File(ctx.getFilesDir(), BOOKMARKS_FILE_NAME);
        if (!f.exists() || f.length() <= 0) return out;
        try (FileInputStream fis = new FileInputStream(f)) {
            byte[] buf = new byte[(int) Math.min(f.length(), 2 * 1024 * 1024)];
            int n = fis.read(buf);
            if (n <= 0) return out;
            JSONArray arr = new JSONArray(new String(buf, 0, n, StandardCharsets.UTF_8));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                BookmarkEntry e = new BookmarkEntry();
                e.dialogId = o.optLong("dialogId", 0L);
                e.msgId = o.optInt("msgId", 0);
                e.chatTitle = o.optString("chatTitle", "");
                e.preview = o.optString("preview", "");
                e.savedAt = o.optLong("savedAt", 0L);
                if (e.dialogId != 0L && e.msgId > 0) out.add(e);
            }
        } catch (Throwable ignored) {}
        return out;
    }

    private static void saveBookmarks(Context ctx, List<BookmarkEntry> list) {
        if (ctx == null) return;
        File f = new File(ctx.getFilesDir(), BOOKMARKS_FILE_NAME);
        try {
            JSONArray arr = new JSONArray();
            for (BookmarkEntry e : list) {
                JSONObject o = new JSONObject();
                o.put("dialogId", e.dialogId);
                o.put("msgId", e.msgId);
                o.put("chatTitle", e.chatTitle != null ? e.chatTitle : "");
                o.put("preview", e.preview != null ? e.preview : "");
                o.put("savedAt", e.savedAt);
                arr.put(o);
            }
            try (FileOutputStream fos = new FileOutputStream(f)) {
                fos.write(arr.toString().getBytes(StandardCharsets.UTF_8));
            }
        } catch (Throwable t) {
            VortexGramLogManager.e(ctx, "MessageMenu.bookmark: save failed", t);
        }
    }

    private static final int BOOKMARK_SCOPE_ALL = 0;
    private static final int BOOKMARK_SCOPE_CHANNEL = 1;
    private static final int BOOKMARK_SCOPE_GROUP = 2;
    private static final int BOOKMARK_SCOPE_DM = 3;

    public static void showBookmarksDialog(final Activity activity, final long filterDialogId, final Runnable onChanged) {
        showBookmarksDialog(activity, null, filterDialogId, null, BOOKMARK_SCOPE_ALL, onChanged);
    }

    public static void showBookmarksDialog(final Activity activity,
                                           final Object currentChatActivity,
                                           final long filterDialogId,
                                           final String chatTitle,
                                           final int chatScope,
                                           final Runnable onChanged) {
        if (activity == null || activity.isFinishing()) return;
        final List<BookmarkEntry> all = loadBookmarks(activity);
        final List<BookmarkEntry> shown = new ArrayList<>();
        for (BookmarkEntry e : all) {
            if (filterDialogId == 0L || e.dialogId == filterDialogId) shown.add(e);
        }

        final boolean dark = isDarkTheme(activity);
        final boolean amoled = dark && VortexGramPrefs.isAmoledBlack(activity);
        final int popupBg = amoled ? 0xFF0A0D12 : (dark ? 0xFF1C232D : 0xFFFFFFFF);
        final int popupBorder = amoled ? 0xFF1F2937 : (dark ? 0xFF2D3748 : 0xFFE2E8F0);
        final int cardBg = amoled ? 0xFF141922 : (dark ? 0xFF252E3B : 0xFFF4F6FA);
        final int cardBorder = amoled ? 0xFF1E2633 : (dark ? 0xFF334155 : 0xFFE2E8F0);
        final int textPrimary = dark ? 0xFFF1F5F9 : 0xFF0F172A;
        final int textSecondary = dark ? 0xFF94A3B8 : 0xFF64748B;
        final int accent = 0xFF3B82F6;
        final int accentSoft = dark ? 0x263B82F6 : 0x1A3B82F6;
        final int danger = 0xFFEF4444;
        final int dangerSoft = dark ? 0x24EF4444 : 0x18EF4444;

        final Dialog dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(activity, 18), dp(activity, 16), dp(activity, 18), dp(activity, 14));
        GradientDrawable rootBg = new GradientDrawable();
        rootBg.setColor(popupBg);
        rootBg.setCornerRadius(dp(activity, 20));
        rootBg.setStroke(Math.max(1, dp(activity, 1)), popupBorder);
        root.setBackground(rootBg);

        // Header row: icon badge + title/subtitle + count badge
        LinearLayout headerRow = new LinearLayout(activity);
        headerRow.setOrientation(LinearLayout.HORIZONTAL);
        headerRow.setGravity(Gravity.CENTER_VERTICAL);

        FrameLayout iconBox = new FrameLayout(activity);
        iconBox.setBackground(roundRect(accentSoft, dp(activity, 11)));
        int iconBoxSize = dp(activity, 36);
        LinearLayout.LayoutParams ibLp = new LinearLayout.LayoutParams(iconBoxSize, iconBoxSize);
        ibLp.rightMargin = dp(activity, 12);
        Drawable bmIcon = resolveCustomIcon(root, ICON_CUSTOM_BOOKMARK_ADD);
        if (bmIcon != null) {
            bmIcon.setTint(accent);
            ImageView iv = new ImageView(activity);
            iv.setImageDrawable(bmIcon);
            int iconInner = dp(activity, 20);
            FrameLayout.LayoutParams ivLp = new FrameLayout.LayoutParams(iconInner, iconInner, Gravity.CENTER);
            iconBox.addView(iv, ivLp);
        }
        headerRow.addView(iconBox, ibLp);

        LinearLayout titleCol = new LinearLayout(activity);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        titleCol.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView titleTv = new TextView(activity);
        String headerTitle = (filterDialogId != 0L && chatTitle != null && !chatTitle.trim().isEmpty())
            ? VortexGramLocales.t(activity, "msg_menu_bookmarks_menu")
            : VortexGramLocales.t(activity, "msg_menu_bookmarks_title");
        titleTv.setText(headerTitle);
        titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f);
        titleTv.setTypeface(Typeface.DEFAULT_BOLD);
        titleTv.setTextColor(textPrimary);
        titleTv.setSingleLine(true);
        titleTv.setEllipsize(TextUtils.TruncateAt.END);
        titleCol.addView(titleTv);

        TextView subTv = new TextView(activity);
        String subText = (filterDialogId != 0L && chatTitle != null && !chatTitle.trim().isEmpty())
            ? chatTitle
            : VortexGramLocales.t(activity, "msg_menu_bookmarks_hint");
        subTv.setText(subText);
        subTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        subTv.setTextColor(textSecondary);
        subTv.setSingleLine(true);
        subTv.setEllipsize(TextUtils.TruncateAt.END);
        titleCol.addView(subTv);
        headerRow.addView(titleCol);

        if (!shown.isEmpty()) {
            TextView badgeTv = new TextView(activity);
            badgeTv.setText(String.valueOf(shown.size()));
            badgeTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            badgeTv.setTypeface(Typeface.DEFAULT_BOLD);
            badgeTv.setTextColor(accent);
            badgeTv.setBackground(roundRect(accentSoft, dp(activity, 10)));
            badgeTv.setPadding(dp(activity, 9), dp(activity, 3), dp(activity, 9), dp(activity, 3));
            LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            bLp.leftMargin = dp(activity, 8);
            headerRow.addView(badgeTv, bLp);
        }

        LinearLayout.LayoutParams hdrLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hdrLp.bottomMargin = dp(activity, 12);
        root.addView(headerRow, hdrLp);

        if (shown.isEmpty()) {
            LinearLayout emptyCard = new LinearLayout(activity);
            emptyCard.setOrientation(LinearLayout.VERTICAL);
            emptyCard.setGravity(Gravity.CENTER);
            emptyCard.setPadding(dp(activity, 20), dp(activity, 28), dp(activity, 20), dp(activity, 28));
            GradientDrawable ecBg = new GradientDrawable();
            ecBg.setColor(cardBg);
            ecBg.setCornerRadius(dp(activity, 14));
            ecBg.setStroke(Math.max(1, dp(activity, 1)), cardBorder);
            emptyCard.setBackground(ecBg);

            Drawable emptyIcon = resolveCustomIcon(root, ICON_CUSTOM_BOOKMARK_ADD);
            if (emptyIcon != null) {
                emptyIcon.setTint(textSecondary);
                emptyIcon.setAlpha(140);
                ImageView eiv = new ImageView(activity);
                eiv.setImageDrawable(emptyIcon);
                LinearLayout.LayoutParams eivLp = new LinearLayout.LayoutParams(dp(activity, 38), dp(activity, 38));
                eivLp.bottomMargin = dp(activity, 10);
                emptyCard.addView(eiv, eivLp);
            }

            String emptyKey;
            if (filterDialogId != 0L) {
                if (chatScope == BOOKMARK_SCOPE_CHANNEL) {
                    emptyKey = "msg_menu_bookmarks_channel_empty";
                } else if (chatScope == BOOKMARK_SCOPE_GROUP) {
                    emptyKey = "msg_menu_bookmarks_group_empty";
                } else {
                    emptyKey = "msg_menu_bookmarks_dm_empty";
                }
            } else {
                emptyKey = "msg_menu_bookmarks_empty";
            }
            TextView emptyTv = new TextView(activity);
            emptyTv.setText(VortexGramLocales.t(activity, emptyKey));
            emptyTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
            emptyTv.setTextColor(textSecondary);
            emptyTv.setGravity(Gravity.CENTER);
            emptyTv.setLineSpacing(dp(activity, 2), 1.0f);
            emptyCard.addView(emptyTv);

            root.addView(emptyCard, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        } else {
            final ScrollView scroll = new ScrollView(activity);
            scroll.setVerticalScrollBarEnabled(true);
            scroll.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);

            LinearLayout listBox = new LinearLayout(activity);
            listBox.setOrientation(LinearLayout.VERTICAL);
            SimpleDateFormat sdf = new SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault());
            final boolean singleChatMode = filterDialogId != 0L;

            for (int i = 0; i < shown.size(); i++) {
                final BookmarkEntry e = shown.get(i);
                LinearLayout row = new LinearLayout(activity);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                GradientDrawable rowBg = new GradientDrawable();
                rowBg.setColor(cardBg);
                rowBg.setCornerRadius(dp(activity, 14));
                rowBg.setStroke(Math.max(1, dp(activity, 1)), cardBorder);
                row.setBackground(rowBg);
                row.setPadding(dp(activity, 14), dp(activity, 11), dp(activity, 10), dp(activity, 11));
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                if (i > 0) rlp.topMargin = dp(activity, 8);
                row.setLayoutParams(rlp);

                LinearLayout info = new LinearLayout(activity);
                info.setOrientation(LinearLayout.VERTICAL);
                info.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                if (!singleChatMode) {
                    TextView headTv = new TextView(activity);
                    headTv.setText(e.chatTitle);
                    headTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
                    headTv.setTypeface(Typeface.DEFAULT_BOLD);
                    headTv.setTextColor(textPrimary);
                    headTv.setSingleLine(true);
                    headTv.setEllipsize(TextUtils.TruncateAt.END);
                    info.addView(headTv);
                }

                TextView prevTv = new TextView(activity);
                prevTv.setText(e.preview);
                prevTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, singleChatMode ? 14.5f : 13f);
                prevTv.setTextColor(singleChatMode ? textPrimary : textSecondary);
                prevTv.setMaxLines(singleChatMode ? 3 : 2);
                prevTv.setEllipsize(TextUtils.TruncateAt.END);
                prevTv.setPadding(0, singleChatMode ? 0 : dp(activity, 2), 0, dp(activity, 3));
                info.addView(prevTv);

                TextView metaTv = new TextView(activity);
                metaTv.setText("#" + e.msgId + "  ·  " + (e.savedAt > 0 ? sdf.format(new Date(e.savedAt)) : ""));
                metaTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
                metaTv.setTextColor(accent);
                info.addView(metaTv);

                info.setOnClickListener(v -> {
                    v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                    dialog.dismiss();
                    if (currentChatActivity != null && e.dialogId == filterDialogId
                            && scrollChatToMessage(currentChatActivity, activity, e.msgId)) {
                        return;
                    }
                    openChatAtMessage(activity, e.dialogId, e.msgId);
                });
                row.addView(info);

                TextView delBtn = new TextView(activity);
                delBtn.setText("\u00D7");
                delBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f);
                delBtn.setTypeface(Typeface.DEFAULT_BOLD);
                delBtn.setTextColor(danger);
                delBtn.setGravity(Gravity.CENTER);
                delBtn.setBackground(roundRect(dangerSoft, dp(activity, 10)));
                int delSize = dp(activity, 32);
                LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(delSize, delSize);
                dlp.leftMargin = dp(activity, 10);
                delBtn.setOnClickListener(v -> {
                    v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                    removeBookmarkAt(activity, e.dialogId, e.msgId);
                    if (onChanged != null) onChanged.run();
                    dialog.dismiss();
                    showBookmarksDialog(activity, currentChatActivity, filterDialogId, chatTitle, chatScope, onChanged);
                });
                row.addView(delBtn, dlp);

                listBox.addView(row);
            }
            scroll.addView(listBox, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            final int maxH = Math.min(dp(activity, 420),
                (int) (activity.getResources().getDisplayMetrics().heightPixels * 0.56f));
            root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            scroll.post(() -> {
                if (scroll.getHeight() > maxH) {
                    ViewGroup.LayoutParams lp = scroll.getLayoutParams();
                    lp.height = maxH;
                    scroll.setLayoutParams(lp);
                }
            });
        }

        // Footer buttons (matching Photo Copy / Edit-before-forward sheet style)
        LinearLayout footer = new LinearLayout(activity);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        flp.topMargin = dp(activity, 14);

        if (!shown.isEmpty()) {
            String clearKey = filterDialogId != 0L ? "msg_menu_bookmarks_clear_chat" : "msg_menu_bookmarks_clear";
            TextView clearBtn = makeDialogButton(activity, VortexGramLocales.t(activity, clearKey), danger, false);
            clearBtn.setBackground(roundRect(dangerSoft, dp(activity, 12)));
            clearBtn.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                clearBookmarksForDialog(activity, filterDialogId);
                if (onChanged != null) onChanged.run();
                dialog.dismiss();
                showToast(activity, VortexGramLocales.t(activity, "msg_menu_bookmarks_cleared"));
            });
            footer.addView(clearBtn);
        }

        View spacer = new View(activity);
        footer.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));

        TextView closeBtn = makeDialogButton(activity, VortexGramLocales.t(activity, "btn_close"), accent, true);
        closeBtn.setBackground(roundRect(accent, dp(activity, 12)));
        closeBtn.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            dialog.dismiss();
        });
        footer.addView(closeBtn);
        root.addView(footer, flp);

        dialog.setContentView(root);
        Window win = dialog.getWindow();
        if (win != null) {
            win.setBackgroundDrawableResource(android.R.color.transparent);
            int width = (int) (activity.getResources().getDisplayMetrics().widthPixels * 0.92f);
            win.setLayout(width, WindowManager.LayoutParams.WRAP_CONTENT);
            win.setGravity(Gravity.CENTER);
        }
        dialog.show();
    }

    private static boolean scrollChatToMessage(Object chatActivity, Context ctx, int msgId) {
        if (chatActivity == null || msgId <= 0 || sScrollToMsgMethodName == null) return false;
        try {
            Method m = findMethodByNameAndParams(
                chatActivity.getClass(), sScrollToMsgMethodName,
                int.class, int.class, boolean.class, int.class, boolean.class, int.class);
            if (m == null) return false;
            m.setAccessible(true);
            m.invoke(chatActivity, msgId, 0, false, 0, true, 0);
            VortexGramLogManager.d(ctx, "MessageMenu.bookmark: scrolled in-chat msgId=" + msgId);
            return true;
        } catch (Throwable t) {
            VortexGramLogManager.w(ctx, "MessageMenu.bookmark: scrollChatToMessage error: " + t.getMessage());
            return false;
        }
    }

    private static void openChatAtMessage(Activity callerActivity, long dialogId, int msgId) {
        Context ctx = callerActivity != null ? callerActivity : VortexGramPrefs.getAppContext();
        if (ctx == null || dialogId == 0L || msgId <= 0) return;
        try {
            Object hostFragment = VortexGramHooks.getLastTelegramFragment();
            if (hostFragment == null) {
                VortexGramLogManager.w(ctx, "MessageMenu.bookmark: jump hostFragment=null");
                showToast(ctx, VortexGramLocales.t(ctx, "msg_menu_bookmarks_open_err"));
                return;
            }
            String chatClsName = sChatActivityClassName;
            if (chatClsName == null || chatClsName.isEmpty()) {
                VortexGramLogManager.w(ctx, "MessageMenu.bookmark: jump chatClsName=null");
                showToast(ctx, VortexGramLocales.t(ctx, "msg_menu_bookmarks_open_err"));
                return;
            }
            Bundle args = new Bundle();
            if (dialogId >= 0L) {
                args.putLong("user_id", dialogId);
            } else {
                args.putLong("chat_id", -dialogId);
            }
            args.putInt("message_id", msgId);
            Class<?> chatCls = Class.forName(chatClsName, false, hostFragment.getClass().getClassLoader());
            Object targetChat = chatCls.getConstructor(Bundle.class).newInstance(args);
            // When jumping from VortexGramSettingsActivity:
            // - If hostFragment sits on top of another fragment (stackSize > 1, e.g. pushed SettingsActivity),
            //   replace it (removeLast=true) so Back returns directly to the Chats list.
            // - If hostFragment is the sole root fragment (stackSize <= 1, i.e. MainTabsActivity in Telegram 13.5.0),
            //   NEVER remove it (or Back closes the app); keep it and switch its bottom tab to 0 (Chats).
            boolean fromSettings = callerActivity instanceof VortexGramSettingsActivity;
            int stackSize = resolveFragmentStackSize(hostFragment);
            boolean removeHost = fromSettings && stackSize > 1;
            int switchedTabPos = -1;
            if (fromSettings && !removeHost) {
                switchedTabPos = switchMainTabsToChats(hostFragment);
            }
            boolean ok = invokePresentFragment(hostFragment, targetChat, removeHost);
            VortexGramLogManager.d(ctx, "MessageMenu.bookmark: jump dialog=" + dialogId
                + " msgId=" + msgId + " stack=" + stackSize
                + " removeHost=" + removeHost + " chatsTab=" + switchedTabPos + " ok=" + ok);
            if (ok && fromSettings) {
                callerActivity.finish();
            } else if (!ok) {
                showToast(ctx, VortexGramLocales.t(ctx, "msg_menu_bookmarks_open_err"));
            }
        } catch (Throwable t) {
            VortexGramLogManager.e(ctx, "MessageMenu.bookmark: jump failed", t);
            showToast(ctx, VortexGramLocales.t(ctx, "msg_menu_bookmarks_open_err"));
        }
    }

    private static int resolveFragmentStackSize(Object fragment) {
        if (fragment == null) return 0;
        try {
            Method getLayout = fragment.getClass().getMethod("getParentLayout");
            Object layout = getLayout.invoke(fragment);
            if (layout == null) return 0;
            Method getStack = layout.getClass().getMethod("getFragmentStack");
            Object stack = getStack.invoke(layout);
            if (stack instanceof List) {
                return ((List<?>) stack).size();
            }
        } catch (Throwable ignored) {}
        return 0;
    }

    private static int switchMainTabsToChats(Object rootFragment) {
        if (rootFragment == null) return -1;
        int chatsPos = 0;
        boolean switched = false;
        try {
            // In Telegram 13.5.0 MainTabsActivity, logical tab 0 (Chats) maps to position 1 when the News tab
            // is enabled at position 0, or position 0 otherwise. Resolve via its unique (int) -> int mapper.
            Method tabPosMapper = null;
            int mapperCount = 0;
            for (Method m : rootFragment.getClass().getDeclaredMethods()) {
                if (Modifier.isStatic(m.getModifiers())) continue;
                Class<?>[] pts = m.getParameterTypes();
                if (m.getReturnType() == int.class && pts.length == 1 && pts[0] == int.class) {
                    tabPosMapper = m;
                    mapperCount++;
                }
            }
            if (mapperCount == 1 && tabPosMapper != null) {
                tabPosMapper.setAccessible(true);
                Object mapped = tabPosMapper.invoke(rootFragment, 0);
                if (mapped instanceof Number) {
                    int p = ((Number) mapped).intValue();
                    if (p >= 0 && p <= 3) chatsPos = p;
                }
            }

            Class<?> c = rootFragment.getClass();
            while (c != null && c != Object.class) {
                for (Field f : c.getDeclaredFields()) {
                    if (Modifier.isStatic(f.getModifiers())) continue;
                    Class<?> ft = f.getType();
                    if (ft.isPrimitive() || ft.getName().startsWith("java.") || ft.getName().startsWith("android.")) {
                        continue;
                    }
                    Method setPos = findMethodByNameAndParams(ft, "setPosition", int.class);
                    Method getPos = findMethodByNameAndParams(ft, "getCurrentPosition");
                    if (setPos != null && getPos != null) {
                        f.setAccessible(true);
                        Object vp = f.get(rootFragment);
                        if (vp != null) {
                            getPos.setAccessible(true);
                            Object cur = getPos.invoke(vp);
                            if (!(cur instanceof Number) || ((Number) cur).intValue() != chatsPos) {
                                setPos.setAccessible(true);
                                setPos.invoke(vp, chatsPos);
                            }
                            switched = true;
                            break;
                        }
                    }
                }
                if (switched) break;
                c = c.getSuperclass();
            }
            if (switched) {
                // Sync bottom tab bar indicator if rootFragment declares a unique (int, boolean) -> void method
                Method tabBarMethod = null;
                int count = 0;
                for (Method m : rootFragment.getClass().getDeclaredMethods()) {
                    if (Modifier.isStatic(m.getModifiers())) continue;
                    Class<?>[] pts = m.getParameterTypes();
                    if (m.getReturnType() == void.class && pts.length == 2
                            && pts[0] == int.class && pts[1] == boolean.class) {
                        tabBarMethod = m;
                        count++;
                    }
                }
                if (count == 1 && tabBarMethod != null) {
                    tabBarMethod.setAccessible(true);
                    tabBarMethod.invoke(rootFragment, chatsPos, Boolean.FALSE);
                }
            }
        } catch (Throwable ignored) {}
        return switched ? chatsPos : -1;
    }

    private static boolean isServiceMessage(Object owner) {
        if (owner == null) return true;
        return getObjField(owner, "action") != null;
    }

    static long resolveDialogId(Object chatActivity, Object owner) {
        if (owner != null) {
            long d = getLongField(owner, "dialog_id", 0L);
            if (d != 0L) return d;
            Object peer = getObjField(owner, "peer_id");
            if (peer != null) {
                long ch = getLongField(peer, "channel_id", 0L);
                if (ch != 0L) return -ch;
                long cg = getLongField(peer, "chat_id", 0L);
                if (cg != 0L) return -cg;
                long u = getLongField(peer, "user_id", 0L);
                if (u != 0L) return u;
            }
        }
        if (chatActivity != null) {
            try {
                if (!sDialogIdMethodResolved) {
                    sDialogIdMethodResolved = true;
                    Class<?> c = chatActivity.getClass();
                    while (c != null && c != Object.class) {
                        try {
                            Method gm = c.getDeclaredMethod("getDialogId");
                            if (gm.getReturnType() == long.class) {
                                gm.setAccessible(true);
                                sGetDialogIdMethod = gm;
                                break;
                            }
                        } catch (NoSuchMethodException ignored) {}
                        c = c.getSuperclass();
                    }
                }
                Method gm = sGetDialogIdMethod;
                if (gm != null) {
                    Object res = gm.invoke(chatActivity);
                    if (res instanceof Long) {
                        long did = ((Long) res).longValue();
                        if (did != 0L) return did;
                    }
                }
            } catch (Throwable ignored) {}
        }
        Object chat = resolveCurrentChat(chatActivity);
        if (chat != null) {
            long id = getLongField(chat, "id", 0L);
            if (id != 0L) return -Math.abs(id);
        }
        Object user = resolveCurrentUser(chatActivity);
        if (user != null) {
            long id = getLongField(user, "id", 0L);
            if (id != 0L) return id;
        }
        return 0L;
    }

    private static int resolveAccount(Object chatActivity) {
        if (chatActivity != null) {
            try {
                Method m = chatActivity.getClass().getMethod("getCurrentAccount");
                Object r = m.invoke(chatActivity);
                if (r instanceof Number) return ((Number) r).intValue();
            } catch (Throwable ignored) {}
        }
        try {
            ClassLoader cl = chatActivity != null ? chatActivity.getClass().getClassLoader() : VortexGramMessageMenu.class.getClassLoader();
            Class<?> uc = Class.forName("org.telegram.messenger.UserConfig", false, cl);
            Field sel = uc.getField("selectedAccount");
            return sel.getInt(null);
        } catch (Throwable ignored) {}
        return 0;
    }

    private static long resolveClientUserId(Object chatActivity) {
        try {
            int acc = resolveAccount(chatActivity);
            Class<?> uc = Class.forName("org.telegram.messenger.UserConfig", false, chatActivity.getClass().getClassLoader());
            Method getInst = uc.getDeclaredMethod("getInstance", int.class);
            getInst.setAccessible(true);
            Object inst = getInst.invoke(null, acc);
            if (inst != null) {
                try {
                    Method getUid = uc.getDeclaredMethod("getClientUserId");
                    getUid.setAccessible(true);
                    Object r = getUid.invoke(inst);
                    if (r instanceof Number && ((Number) r).longValue() > 0L) {
                        return ((Number) r).longValue();
                    }
                } catch (Throwable ignored) {}
                long cid = getLongField(inst, "clientUserId", 0L);
                if (cid > 0L) return cid;
                for (Field f : inst.getClass().getDeclaredFields()) {
                    if (VortexGramHooks.isTlUserClass(f.getType())) {
                        f.setAccessible(true);
                        Object u = f.get(inst);
                        if (u != null) {
                            long uid = getLongField(u, "id", 0L);
                            if (uid > 0L) return uid;
                        }
                    }
                }
            }
        } catch (Throwable ignored) {}
        return 0L;
    }

    private static boolean invokePresentFragment(Object hostFragment, Object targetFragment, boolean removeLast) {
        Class<?> c = hostFragment.getClass();
        if (removeLast) {
            while (c != null && c != Object.class) {
                for (Method m : c.getDeclaredMethods()) {
                    Class<?>[] pts = m.getParameterTypes();
                    if ("presentFragment".equals(m.getName()) && pts.length == 2
                            && pts[0].isInstance(targetFragment) && pts[1] == boolean.class) {
                        try {
                            m.setAccessible(true);
                            Object res = m.invoke(hostFragment, targetFragment, Boolean.TRUE);
                            return !(res instanceof Boolean) || (Boolean) res;
                        } catch (Throwable ignored) {}
                    }
                }
                c = c.getSuperclass();
            }
        }
        c = hostFragment.getClass();
        while (c != null && c != Object.class) {
            for (Method m : c.getDeclaredMethods()) {
                if ("presentFragment".equals(m.getName()) && m.getParameterTypes().length == 1
                        && m.getParameterTypes()[0].isInstance(targetFragment)) {
                    try {
                        m.setAccessible(true);
                        Object res = m.invoke(hostFragment, targetFragment);
                        return !(res instanceof Boolean) || (Boolean) res;
                    } catch (Throwable ignored) {}
                }
            }
            c = c.getSuperclass();
        }
        return false;
    }

    private static Method findMethodByNameAndParams(Class<?> cls, String name, Class<?>... params) {
        Class<?> c = cls;
        while (c != null && c != Object.class) {
            try {
                return c.getDeclaredMethod(name, params);
            } catch (NoSuchMethodException ignored) {
                c = c.getSuperclass();
            }
        }
        return null;
    }

    private static Method findSingleArgMethod(Class<?> cls, String name, Class<?> argClass) {
        Class<?> c = cls;
        while (c != null && c != Object.class) {
            for (Method m : c.getDeclaredMethods()) {
                if (name.equals(m.getName()) && m.getParameterTypes().length == 1
                        && m.getParameterTypes()[0].isAssignableFrom(argClass)) {
                    return m;
                }
            }
            c = c.getSuperclass();
        }
        return null;
    }
    // ==================== Stage 3: Hide for Me (Local Message Hiding) ====================

    /**
     * Hooked at index 0 of ChatActivity.didReceivedNotification(int id, int account, Object[] args).
     * Filters locally hidden messages out of messagesDidLoad (args[2]) and didReceiveNewMessages (args[1])
     * by replacing the slot with a filtered copy so Telegram's underlying DB/cache remain untouched.
     */
    @SuppressWarnings("unchecked")
    public static void onChatDidReceivedNotification(Object chatActivity, int id, int account, Object[] args) {
        if (args == null || args.length < 2) return;
        if (!sHiddenLoaded) {
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx == null) ctx = resolveContext(chatActivity);
            if (ctx != null) ensureHiddenLoaded(ctx);
        }
        if (sHiddenTotalCount <= 0) return;

        int messagesDidLoadId = resolveMessagesDidLoadId(chatActivity);
        int listIdx = -1;
        if (id == messagesDidLoadId && args.length > 2 && args[0] instanceof Long && args[2] instanceof ArrayList) {
            listIdx = 2;
        } else if (id == 1 && args[0] instanceof Long && args[1] instanceof ArrayList) {
            listIdx = 1;
        }
        if (listIdx < 0) return;

        long dialogId = ((Long) args[0]).longValue();
        ArrayList<?> orig = (ArrayList<?>) args[listIdx];
        if (orig == null || orig.isEmpty()) return;

        boolean hasAnyMatch = false;
        synchronized (HIDDEN_LOCK) {
            if (sHiddenMap.isEmpty()) return;
            HashSet<Integer> dialogSet = sHiddenMap.get(dialogId);
            for (int i = 0; i < orig.size(); i++) {
                Object msgObj = orig.get(i);
                Object owner = extractMessageOwner(msgObj);
                if (owner == null) continue;
                int msgId = getIntField(owner, "id", 0);
                if (msgId <= 0) continue;
                if (dialogSet != null && dialogSet.contains(msgId)) {
                    hasAnyMatch = true;
                    break;
                }
                long msgDlg = resolveDialogId(null, owner);
                if (msgDlg != 0L && msgDlg != dialogId) {
                    HashSet<Integer> altSet = sHiddenMap.get(msgDlg);
                    if (altSet != null && altSet.contains(msgId)) {
                        hasAnyMatch = true;
                        break;
                    }
                }
            }
            if (!hasAnyMatch) return;

            ArrayList<Object> filtered = new ArrayList<>(orig.size());
            int removed = 0;
            for (int i = 0; i < orig.size(); i++) {
                Object msgObj = orig.get(i);
                Object owner = extractMessageOwner(msgObj);
                boolean hide = false;
                if (owner != null) {
                    int msgId = getIntField(owner, "id", 0);
                    if (msgId > 0) {
                        if (dialogSet != null && dialogSet.contains(msgId)) {
                            hide = true;
                        } else {
                            long msgDlg = resolveDialogId(null, owner);
                            if (msgDlg != 0L && msgDlg != dialogId) {
                                HashSet<Integer> altSet = sHiddenMap.get(msgDlg);
                                if (altSet != null && altSet.contains(msgId)) {
                                    hide = true;
                                }
                            }
                        }
                    }
                }
                if (hide) {
                    removed++;
                } else {
                    filtered.add(msgObj);
                }
            }
            if (removed > 0) {
                args[listIdx] = filtered;
                Context ctx = VortexGramPrefs.getAppContext();
                if (ctx != null) {
                    VortexGramLogManager.d(ctx, "MessageMenu.hideForMe: filtered " + removed
                        + " hidden message(s) on load (dialog=" + dialogId + ", id=" + id + ")");
                }
            }
        }
    }

    private static int resolveMessagesDidLoadId(Object chatActivity) {
        if (sMessagesDidLoadResolved) return sMessagesDidLoadId;
        sMessagesDidLoadResolved = true;
        if (sNotifCenterClassName == null || sMessagesDidLoadFieldName == null) return sMessagesDidLoadId;
        try {
            ClassLoader cl = chatActivity != null
                ? chatActivity.getClass().getClassLoader()
                : VortexGramMessageMenu.class.getClassLoader();
            Class<?> ncCls = Class.forName(sNotifCenterClassName, false, cl);
            Field f = ncCls.getDeclaredField(sMessagesDidLoadFieldName);
            f.setAccessible(true);
            sMessagesDidLoadId = f.getInt(null);
        } catch (Throwable t) {
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx != null) VortexGramLogManager.w(ctx, "MessageMenu.hideForMe: failed to resolve messagesDidLoad id: " + t);
        }
        return sMessagesDidLoadId;
    }

    private static void handleHideForMeAction(Object chatActivity, Context ctx, Object selectedOwner) {
        if (ctx == null || selectedOwner == null) return;
        long chatDialogId = resolveDialogId(chatActivity, selectedOwner);
        if (chatDialogId == 0L) return;

        // Collect all messages in the selected album (if album) or just the tapped message
        List<Object> targets = new ArrayList<>();
        List<Object> groupMsgs = getSelectedGroupMessages(chatActivity);
        HashSet<Integer> seenIds = new HashSet<>();
        if (groupMsgs != null && groupMsgs.size() > 1) {
            for (Object mo : groupMsgs) {
                Object ow = extractMessageOwner(mo);
                if (ow != null) {
                    int id = getIntField(ow, "id", 0);
                    if (id > 0 && seenIds.add(id)) {
                        targets.add(ow);
                    }
                }
            }
        }
        int selId = getIntField(selectedOwner, "id", 0);
        if (selId > 0 && seenIds.add(selId)) {
            targets.add(selectedOwner);
        }
        if (targets.isEmpty()) return;

        // Persist locally & group IDs by channelId for native ChatActivity.removeMessages(ids, channelId, false, true)
        Map<Long, ArrayList<Integer>> byChannel = new HashMap<>();
        int newlyHidden = 0;
        synchronized (HIDDEN_LOCK) {
            ensureHiddenLoaded(ctx);
            for (Object ow : targets) {
                int msgId = getIntField(ow, "id", 0);
                if (msgId <= 0) continue;
                long dlgId = resolveDialogId(chatActivity, ow);
                if (dlgId == 0L) dlgId = chatDialogId;
                HashSet<Integer> set = sHiddenMap.get(dlgId);
                if (set == null) {
                    set = new HashSet<>();
                    sHiddenMap.put(dlgId, set);
                }
                if (set.add(msgId)) {
                    newlyHidden++;
                    sHiddenTotalCount++;
                }
                // Also index under chatDialogId if merged basic-group message inside supergroup
                if (dlgId != chatDialogId) {
                    HashSet<Integer> chatSet = sHiddenMap.get(chatDialogId);
                    if (chatSet == null) {
                        chatSet = new HashSet<>();
                        sHiddenMap.put(chatDialogId, chatSet);
                    }
                    chatSet.add(msgId);
                }
                long peerChannelId = resolvePeerChannelId(ow);
                ArrayList<Integer> chIds = byChannel.get(peerChannelId);
                if (chIds == null) {
                    chIds = new ArrayList<>();
                    byChannel.put(peerChannelId, chIds);
                }
                chIds.add(msgId);
            }
            saveHiddenMessagesLocked(ctx);
        }

        boolean removedFromUi = false;
        for (Map.Entry<Long, ArrayList<Integer>> e : byChannel.entrySet()) {
            if (invokeChatRemoveMessages(chatActivity, e.getValue(), e.getKey())) {
                removedFromUi = true;
            }
        }

        int count = targets.size();
        VortexGramLogManager.i(ctx, "MessageMenu.hideForMe: dialog=" + chatDialogId
            + " count=" + count + " newlyHidden=" + newlyHidden
            + " removedFromUi=" + removedFromUi + " totalHidden=" + sHiddenTotalCount);

        String toast = (count > 1)
            ? VortexGramLocales.t(ctx, "msg_menu_hidden_album_done").replace("%d", Integer.toString(count))
            : VortexGramLocales.t(ctx, "msg_menu_hidden_done");
        showToast(ctx, toast);
    }

    private static long resolvePeerChannelId(Object owner) {
        if (owner == null) return 0L;
        Object peer = getObjField(owner, "peer_id");
        if (peer == null) return 0L;
        long ch = getLongField(peer, "channel_id", 0L);
        return ch > 0L ? ch : 0L;
    }

    private static boolean invokeChatRemoveMessages(Object chatActivity, ArrayList<Integer> ids, long channelId) {
        if (chatActivity == null || ids == null || ids.isEmpty() || sRemoveMsgsMethodName == null) return false;
        try {
            if (!sRemoveMsgsResolved) {
                sRemoveMsgsResolved = true;
                sRemoveMsgsMethod = findMethodByNameAndParams(
                    chatActivity.getClass(),
                    sRemoveMsgsMethodName,
                    ArrayList.class, long.class, boolean.class, boolean.class
                );
                if (sRemoveMsgsMethod != null) {
                    sRemoveMsgsMethod.setAccessible(true);
                }
            }
            if (sRemoveMsgsMethod != null) {
                sRemoveMsgsMethod.invoke(chatActivity, ids, channelId, Boolean.FALSE, Boolean.TRUE);
                return true;
            }
        } catch (Throwable t) {
            Context ctx = VortexGramPrefs.getAppContext();
            if (ctx != null) VortexGramLogManager.e(ctx, "MessageMenu.hideForMe: removeMessages failed", t);
        }
        return false;
    }

    public static void invalidateHiddenCache() {
        synchronized (HIDDEN_LOCK) {
            sHiddenLoaded = false;
            sHiddenMap.clear();
            sHiddenTotalCount = 0;
        }
    }

    private static void ensureHiddenLoaded(Context ctx) {
        synchronized (HIDDEN_LOCK) {
            if (sHiddenLoaded) return;
            sHiddenLoaded = true;
            sHiddenMap.clear();
            sHiddenTotalCount = 0;
            if (ctx == null) return;
            File f = new File(ctx.getApplicationContext().getFilesDir(), HIDDEN_MESSAGES_FILE_NAME);
            if (!f.exists() || f.length() <= 0) return;
            try (FileInputStream fis = new FileInputStream(f)) {
                byte[] buf = new byte[(int) Math.min(f.length(), 4 * 1024 * 1024)];
                int read = 0;
                while (read < buf.length) {
                    int r = fis.read(buf, read, buf.length - read);
                    if (r <= 0) break;
                    read += r;
                }
                String jsonStr = new String(buf, 0, read, StandardCharsets.UTF_8);
                JSONObject root = new JSONObject(jsonStr);
                Iterator<String> keys = root.keys();
                while (keys.hasNext()) {
                    String k = keys.next();
                    long dlgId;
                    try {
                        dlgId = Long.parseLong(k);
                    } catch (Throwable ignored) {
                        continue;
                    }
                    JSONArray arr = root.optJSONArray(k);
                    if (arr == null || arr.length() == 0) continue;
                    HashSet<Integer> set = new HashSet<>(arr.length());
                    for (int i = 0; i < arr.length(); i++) {
                        int id = arr.optInt(i, 0);
                        if (id > 0) set.add(id);
                    }
                    if (!set.isEmpty()) {
                        sHiddenMap.put(dlgId, set);
                        sHiddenTotalCount += set.size();
                    }
                }
            } catch (Throwable t) {
                VortexGramLogManager.w(ctx, "MessageMenu.hideForMe: load failed: " + t);
            }
        }
    }

    private static void saveHiddenMessagesLocked(Context ctx) {
        if (ctx == null) return;
        File f = new File(ctx.getApplicationContext().getFilesDir(), HIDDEN_MESSAGES_FILE_NAME);
        try {
            if (sHiddenMap.isEmpty()) {
                if (f.exists()) f.delete();
                return;
            }
            JSONObject root = new JSONObject();
            for (Map.Entry<Long, HashSet<Integer>> e : sHiddenMap.entrySet()) {
                HashSet<Integer> set = e.getValue();
                if (set == null || set.isEmpty()) continue;
                JSONArray arr = new JSONArray();
                for (Integer id : set) {
                    if (id != null && id > 0) arr.put(id.intValue());
                }
                if (arr.length() > 0) {
                    root.put(Long.toString(e.getKey()), arr);
                }
            }
            byte[] data = root.toString().getBytes(StandardCharsets.UTF_8);
            try (FileOutputStream fos = new FileOutputStream(f)) {
                fos.write(data);
                fos.flush();
            }
        } catch (Throwable t) {
            VortexGramLogManager.e(ctx, "MessageMenu.hideForMe: save failed", t);
        }
    }

    public static int getHiddenMessagesCount(Context ctx) {
        if (ctx != null && !sHiddenLoaded) {
            ensureHiddenLoaded(ctx);
        }
        return sHiddenTotalCount;
    }

    public static int clearAllHiddenMessages(Context ctx) {
        int cleared;
        synchronized (HIDDEN_LOCK) {
            if (ctx != null && !sHiddenLoaded) ensureHiddenLoaded(ctx);
            cleared = sHiddenTotalCount;
            sHiddenMap.clear();
            sHiddenTotalCount = 0;
            saveHiddenMessagesLocked(ctx);
        }
        if (ctx != null) {
            VortexGramLogManager.i(ctx, "MessageMenu.hideForMe: cleared all hidden messages (count=" + cleared + ")");
        }
        return cleared;
    }

    public static void showResetHiddenMessagesDialog(final Activity activity, final Runnable onChanged) {
        if (activity == null) return;
        final int count = getHiddenMessagesCount(activity);
        if (count <= 0) {
            showToast(activity, VortexGramLocales.t(activity, "msg_menu_hide_empty"));
            return;
        }

        final boolean dark = isDarkTheme(activity);
        final boolean amoled = dark && VortexGramPrefs.isAmoledBlack(activity);
        final int bgColor = amoled ? 0xFF000000 : (dark ? 0xFF1E242B : 0xFFFFFFFF);
        final int textColor = dark ? 0xFFF1F5F9 : 0xFF111827;
        final int subColor = dark ? 0xFF94A3B8 : 0xFF64748B;
        final int accent = 0xFF3B82F6;

        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(activity, 20), dp(activity, 18), dp(activity, 20), dp(activity, 14));
        root.setBackground(roundRect(bgColor, dp(activity, 18)));

        TextView titleTv = new TextView(activity);
        titleTv.setText(VortexGramLocales.t(activity, "msg_menu_hide_for_me"));
        titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        titleTv.setTypeface(Typeface.DEFAULT_BOLD);
        titleTv.setTextColor(textColor);
        root.addView(titleTv);

        TextView bodyTv = new TextView(activity);
        bodyTv.setText(VortexGramLocales.t(activity, "msg_menu_hide_reset_confirm")
            .replace("%d", Integer.toString(count)));
        bodyTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        bodyTv.setTextColor(subColor);
        bodyTv.setLineSpacing(dp(activity, 2), 1.0f);
        LinearLayout.LayoutParams bodyLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bodyLp.topMargin = dp(activity, 10);
        bodyLp.bottomMargin = dp(activity, 16);
        root.addView(bodyTv, bodyLp);

        LinearLayout btnRow = new LinearLayout(activity);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        root.addView(btnRow, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        AlertDialog.Builder builder = new AlertDialog.Builder(activity);
        builder.setView(root);
        final AlertDialog dialog = builder.create();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        }

        TextView cancelBtn = makeDialogButton(activity, VortexGramLocales.t(activity, "msg_menu_close"), subColor, false);
        cancelBtn.setOnClickListener(v -> dialog.dismiss());
        btnRow.addView(cancelBtn);

        TextView resetBtn = makeDialogButton(activity, VortexGramLocales.t(activity, "msg_menu_hide_reset_btn"), accent, true);
        LinearLayout.LayoutParams resetLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        resetLp.leftMargin = dp(activity, 8);
        resetBtn.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            clearAllHiddenMessages(activity);
            showToast(activity, VortexGramLocales.t(activity, "msg_menu_hide_reset_done"));
            dialog.dismiss();
            if (onChanged != null) onChanged.run();
        });
        btnRow.addView(resetBtn, resetLp);

        dialog.show();
    }
}
