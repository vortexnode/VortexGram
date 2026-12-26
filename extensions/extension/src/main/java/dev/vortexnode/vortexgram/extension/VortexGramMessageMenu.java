package dev.vortexnode.vortexgram.extension;

import android.app.Activity;
import android.app.AlertDialog;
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
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.text.TextUtils;
import android.util.Size;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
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
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Extended Message Context Menu (Stage 1: Copy part of text with album caption support,
 * Copy photo(s) to clipboard with multi-select album picker, and clean sectioned Message
 * details with DC locations, human-readable media/status info, Save video cover, and JSON).
 * Invoked from ChatActivity.createMenu and ChatActivity.processSelectedOption.
 */
public final class VortexGramMessageMenu {

    public static final int OPTION_COPY_PART = 9001;
    public static final int OPTION_COPY_PHOTO = 9002;
    public static final int OPTION_DETAILS = 9003;

    // Positive non-resource sentinel IDs intercepted in ActionBarMenuSubItem.setTextAndIcon
    private static final int ICON_CUSTOM_COPY_PART = 0x7001;
    private static final int ICON_CUSTOM_COPY_PHOTO = 0x7002;

    private static volatile String sSelectedObjectField;
    private static volatile String sSelectedGroupField;
    private static volatile String sGroupListField;
    private static volatile String sMessageOwnerField;
    private static volatile boolean sCreateMenuHooked;
    private static volatile boolean sProcessOptionHooked;
    private static volatile boolean sCustomIconHooked;
    private static volatile int sCustomIconHookCount;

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
    }

    public static String getBridgeStatus() {
        String sel = sSelectedObjectField != null ? sSelectedObjectField : "null";
        String grp = sSelectedGroupField != null ? sSelectedGroupField : "null";
        String gl = sGroupListField != null ? sGroupListField : "null";
        String own = sMessageOwnerField != null ? sMessageOwnerField : "null";
        int hooks = (sCreateMenuHooked ? 1 : 0) + (sProcessOptionHooked ? 1 : 0);
        int ic = sCustomIconHookCount;
        boolean ok = sSelectedObjectField != null && sMessageOwnerField != null && hooks == 2;
        return (ok ? "ok" : "warn") + "(" + sel + "/" + grp + "/" + gl + "/" + own + ",hooks=" + hooks + "/2,ic=" + ic + ")";
    }

    /**
     * Hooked at index 0 of ActionBarMenuSubItem.setTextAndIcon(CharSequence, int, Drawable).
     * Returns an original 24dp Telegram-style vector Drawable for our sentinel icon IDs.
     */
    public static Drawable resolveCustomIcon(Object target, int iconResId) {
        if (iconResId != ICON_CUSTOM_COPY_PART && iconResId != ICON_CUSTOM_COPY_PHOTO) {
            return null;
        }
        Context ctx = (target instanceof View) ? ((View) target).getContext() : VortexGramPrefs.getAppContext();
        if (ctx == null) return null;
        final int sizePx = dp(ctx, 24);
        final boolean isCopyPhoto = (iconResId == ICON_CUSTOM_COPY_PHOTO);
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
                strokePaint.setStrokeWidth(1.75f);

                if (isCopyPhoto) {
                    // Clipboard with top clip + photo landscape & sun inside
                    // Top clipboard clip clamp
                    RectF clipRect = new RectF(8.6f, 2.2f, 15.4f, 5.4f);
                    canvas.drawRoundRect(clipRect, 1.3f, 1.3f, strokePaint);

                    // Clipboard board outline (open at top where clip sits)
                    Path board = new Path();
                    board.moveTo(15.4f, 4.0f);
                    board.lineTo(17.5f, 4.0f);
                    board.quadTo(19.6f, 4.0f, 19.6f, 6.1f);
                    board.lineTo(19.6f, 19.1f);
                    board.quadTo(19.6f, 21.2f, 17.5f, 21.2f);
                    board.lineTo(6.5f, 21.2f);
                    board.quadTo(4.4f, 21.2f, 4.4f, 19.1f);
                    board.lineTo(4.4f, 6.1f);
                    board.quadTo(4.4f, 4.0f, 6.5f, 4.0f);
                    board.lineTo(8.6f, 4.0f);
                    canvas.drawPath(board, strokePaint);

                    // Photo mountain silhouette inside clipboard
                    Path mtn = new Path();
                    mtn.moveTo(5.6f, 18.0f);
                    mtn.lineTo(9.4f, 13.4f);
                    mtn.lineTo(12.5f, 16.6f);
                    mtn.lineTo(14.9f, 14.3f);
                    mtn.lineTo(18.4f, 18.0f);
                    canvas.drawPath(mtn, strokePaint);

                    // Small sun dot
                    canvas.drawCircle(15.2f, 10.0f, 1.25f, fillPaint);
                } else {
                    // Text lines + I-beam text selection cursor (Copy part of text)
                    canvas.drawLine(3.6f, 6.6f, 13.6f, 6.6f, strokePaint);
                    canvas.drawLine(3.6f, 12.0f, 13.6f, 12.0f, strokePaint);
                    canvas.drawLine(3.6f, 17.4f, 10.4f, 17.4f, strokePaint);

                    // Classic I-beam selection cursor on the right
                    canvas.drawLine(17.9f, 5.4f, 17.9f, 18.6f, strokePaint);
                    Path topSerif = new Path();
                    topSerif.moveTo(15.6f, 4.6f);
                    topSerif.quadTo(17.9f, 5.8f, 20.2f, 4.6f);
                    canvas.drawPath(topSerif, strokePaint);

                    Path botSerif = new Path();
                    botSerif.moveTo(15.6f, 19.4f);
                    botSerif.quadTo(17.9f, 18.2f, 20.2f, 19.4f);
                    canvas.drawPath(botSerif, strokePaint);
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
        boolean wantDetails = VortexGramPrefs.isMsgMenuDetailsEnabled(ctx);
        if (!wantCopyPart && !wantCopyPhoto && !wantDetails) {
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
            List<Object> groupMsgs = getSelectedGroupMessages(chatActivity);
            int albumSize = groupMsgs.size();
            String text = extractMessageText(chatActivity, owner);
            boolean hasText = text != null && !text.trim().isEmpty();
            List<Object> albumPhotos = collectAlbumPhotoOwners(chatActivity, owner);
            boolean hasCopyablePhoto = !albumPhotos.isEmpty();
            boolean isVideo = isVideoOrGifMessage(owner);

            VortexGramLogManager.recordMsgMenuOpened();
            StringBuilder diag = new StringBuilder();
            int injectedCount = 0;

            if (wantCopyPart) {
                if (hasText) {
                    items.add(VortexGramLocales.t(ctx, "msg_menu_copy_part"));
                    options.add(OPTION_COPY_PART);
                    icons.add(sCustomIconHooked
                        ? ICON_CUSTOM_COPY_PART
                        : resolveDrawableId(ctx, "msg_copy", 0x7f080574));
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
                        : resolveDrawableId(ctx, "msg_copy", 0x7f080574));
                    injectedCount++;
                    diag.append("copyPhoto(").append(albumPhotos.size()).append(") ");
                } else {
                    diag.append("copyPhoto:skip(notPhoto) ");
                }
            }

            if (wantDetails) {
                items.add(VortexGramLocales.t(ctx, "msg_menu_details"));
                options.add(OPTION_DETAILS);
                icons.add(resolveDrawableId(ctx, "msg_info", 0x7f0805c6));
                injectedCount++;
                diag.append("details ");
            }

            if (injectedCount > 0) {
                VortexGramLogManager.recordMsgMenuInjected(injectedCount);
            }
            VortexGramLogManager.d(ctx, "MessageMenu: opened msgId=" + msgId
                + " album=" + albumSize + " photos=" + albumPhotos.size()
                + " hasText=" + hasText + " isPhoto=" + hasCopyablePhoto + " isVideo=" + isVideo
                + " injected=" + injectedCount + " [" + diag.toString().trim() + "]");
        } catch (Throwable t) {
            VortexGramLogManager.e(ctx, "MessageMenu: onCreateMenu failed", t);
        }
    }

    /**
     * Hooked at index 0 of ChatActivity.processSelectedOption(I)V.
     * Returns true if handled (caller returns immediately).
     */
    public static boolean onOptionSelected(Object chatActivity, int option) {
        if (option != OPTION_COPY_PART && option != OPTION_COPY_PHOTO && option != OPTION_DETAILS) {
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
                    String retName = m.getReturnType().getName();
                    if (sGetCurrentChatMethod == null && retName.endsWith("TLRPC$Chat")) {
                        m.setAccessible(true);
                        sGetCurrentChatMethod = m;
                    } else if (sGetCurrentUserMethod == null && retName.endsWith("TLRPC$User")) {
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
}
