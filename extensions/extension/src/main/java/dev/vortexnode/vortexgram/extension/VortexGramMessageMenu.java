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
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.ThumbnailUtils;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.text.TextUtils;
import android.util.Size;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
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
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;

/**
 * Extended Message Context Menu (Stage 1: Copy part of text, Copy photo to clipboard,
 * Message details with Save video cover & redacted JSON viewer).
 * Invoked from ChatActivity.createMenu and ChatActivity.processSelectedOption.
 */
public final class VortexGramMessageMenu {

    public static final int OPTION_COPY_PART = 9001;
    public static final int OPTION_COPY_PHOTO = 9002;
    public static final int OPTION_DETAILS = 9003;

    private static volatile String sSelectedObjectField;
    private static volatile String sMessageOwnerField;
    private static volatile boolean sCreateMenuHooked;
    private static volatile boolean sProcessOptionHooked;

    private static volatile Method sFileProviderGetUriMethod;
    private static volatile boolean sFileProviderResolved;
    private static volatile Method sFileLoaderGetPathMsgMethod;
    private static volatile Method sFileLoaderGetPathAttachMethod;

    private VortexGramMessageMenu() {}

    public static void registerBridge(String packed) {
        if (packed == null) return;
        String[] parts = packed.split("\\|", -1);
        if (parts.length >= 1 && !parts[0].isEmpty()) sSelectedObjectField = parts[0];
        if (parts.length >= 2 && !parts[1].isEmpty()) sMessageOwnerField = parts[1];
        if (parts.length >= 3) sCreateMenuHooked = "1".equals(parts[2]);
        if (parts.length >= 4) sProcessOptionHooked = "1".equals(parts[3]);
    }

    public static String getBridgeStatus() {
        String sel = sSelectedObjectField != null ? sSelectedObjectField : "null";
        String own = sMessageOwnerField != null ? sMessageOwnerField : "null";
        int hooks = (sCreateMenuHooked ? 1 : 0) + (sProcessOptionHooked ? 1 : 0);
        boolean ok = sSelectedObjectField != null && sMessageOwnerField != null && hooks == 2;
        return (ok ? "ok" : "warn") + "(" + sel + "/" + own + ",hooks=" + hooks + "/2)";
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
            String text = extractMessageText(owner);
            boolean hasText = text != null && !text.trim().isEmpty();
            boolean isCopyablePhoto = isCopyablePhotoMessage(owner);
            boolean isVideo = isVideoOrGifMessage(owner);

            VortexGramLogManager.recordMsgMenuOpened();
            StringBuilder diag = new StringBuilder();
            int injectedCount = 0;

            if (wantCopyPart) {
                if (hasText) {
                    items.add(VortexGramLocales.t(ctx, "msg_menu_copy_part"));
                    options.add(OPTION_COPY_PART);
                    icons.add(resolveDrawableId(ctx, "msg_copy", 0x7f080574));
                    injectedCount++;
                    diag.append("copyPart ");
                } else {
                    diag.append("copyPart:skip(emptyText) ");
                }
            }

            if (wantCopyPhoto) {
                if (isCopyablePhoto) {
                    items.add(VortexGramLocales.t(ctx, "msg_menu_copy_photo"));
                    options.add(OPTION_COPY_PHOTO);
                    icons.add(resolveDrawableId(ctx, "msg_gallery", 0x7f0805b4));
                    injectedCount++;
                    diag.append("copyPhoto ");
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
                + " hasText=" + hasText + " isPhoto=" + isCopyablePhoto + " isVideo=" + isVideo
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
                    showCopyPartDialog(activity, owner);
                }
                return true;
            }
            if (option == OPTION_COPY_PHOTO) {
                copyPhotoToClipboard(chatActivity, ctx, owner);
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

    private static void showCopyPartDialog(final Activity activity, Object owner) {
        final String text = extractMessageText(owner);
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

    // ==================== 2. Copy Photo to Clipboard ====================

    private static void copyPhotoToClipboard(Object chatActivity, Context ctx, Object owner) {
        VortexGramLogManager.recordMsgMenuCopyPhoto();
        File srcFile = resolveMessageMediaFile(chatActivity, owner);
        if (srcFile == null || !srcFile.exists() || srcFile.length() == 0) {
            VortexGramLogManager.w(ctx, "MessageMenu.copyPhoto: file not downloaded (file="
                + (srcFile != null ? srcFile.getAbsolutePath() : "null") + ")");
            showToast(ctx, VortexGramLocales.t(ctx, "msg_menu_photo_not_loaded"));
            return;
        }

        try {
            File shareDir = ctx.getExternalCacheDir();
            if (shareDir == null) shareDir = ctx.getCacheDir();
            File clipDir = new File(shareDir, "vgram_clip");
            if (!clipDir.exists()) clipDir.mkdirs();

            String lower = srcFile.getName().toLowerCase(Locale.US);
            boolean needPngConvert = lower.endsWith(".webp") || lower.endsWith(".tgs");
            File targetFile = new File(clipDir, needPngConvert ? "clipboard_photo.png" : "clipboard_photo.jpg");

            if (needPngConvert) {
                Bitmap bmp = BitmapFactory.decodeFile(srcFile.getAbsolutePath());
                if (bmp == null) {
                    VortexGramLogManager.w(ctx, "MessageMenu.copyPhoto: BitmapFactory.decodeFile returned null for " + srcFile.getName());
                    showToast(ctx, VortexGramLocales.t(ctx, "msg_menu_copy_photo_failed"));
                    return;
                }
                try (FileOutputStream fos = new FileOutputStream(targetFile)) {
                    bmp.compress(Bitmap.CompressFormat.PNG, 100, fos);
                } finally {
                    bmp.recycle();
                }
            } else {
                copyFileBytes(srcFile, targetFile);
            }

            String authority = ctx.getPackageName() + ".provider";
            Uri uri = getFileProviderUri(ctx, authority, targetFile);
            if (uri == null) {
                // Fallback: try original file directly with FileProvider
                uri = getFileProviderUri(ctx, authority, srcFile);
            }
            if (uri == null) {
                VortexGramLogManager.w(ctx, "MessageMenu.copyPhoto: FileProvider URI null (authority="
                    + authority + ", file=" + targetFile.getAbsolutePath() + ")");
                showToast(ctx, VortexGramLocales.t(ctx, "msg_menu_copy_photo_failed"));
                return;
            }

            ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm == null) {
                showToast(ctx, VortexGramLocales.t(ctx, "msg_menu_copy_photo_failed"));
                return;
            }
            ClipData clip = ClipData.newUri(ctx.getContentResolver(), "Photo", uri);
            cm.setPrimaryClip(clip);
            VortexGramLogManager.d(ctx, "MessageMenu.copyPhoto: ok src=" + srcFile.getName()
                + " size=" + targetFile.length() + " converted=" + needPngConvert + " uri=" + uri);
            showToast(ctx, VortexGramLocales.t(ctx, "msg_menu_photo_copied"));
        } catch (Throwable t) {
            VortexGramLogManager.e(ctx, "MessageMenu.copyPhoto: failed", t);
            showToast(ctx, VortexGramLocales.t(ctx, "msg_menu_copy_photo_failed"));
        }
    }

    // ==================== 3. Message Details (+ Save Video Cover + JSON) ====================

    private static void showDetailsDialog(final Object chatActivity, final Activity activity, final Object owner) {
        VortexGramLogManager.recordMsgMenuDetails();
        final List<String[]> rows = new ArrayList<>();
        final SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US);

        int msgId = getIntField(owner, "id", 0);
        int dateSec = getIntField(owner, "date", 0);
        int editDateSec = getIntField(owner, "edit_date", 0);
        long groupedId = getLongField(owner, "grouped_id", 0L);
        int views = getIntField(owner, "views", 0);
        int forwards = getIntField(owner, "forwards", 0);

        rows.add(new String[]{VortexGramLocales.t(activity, "msg_det_id"), String.valueOf(msgId)});
        if (dateSec > 0) {
            rows.add(new String[]{VortexGramLocales.t(activity, "msg_det_date"), sdf.format(new Date(dateSec * 1000L))});
        }
        if (editDateSec > 0) {
            rows.add(new String[]{VortexGramLocales.t(activity, "msg_det_edit_date"), sdf.format(new Date(editDateSec * 1000L))});
        }

        String peerStr = formatPeer(getObjField(owner, "peer_id"));
        if (peerStr != null) {
            rows.add(new String[]{VortexGramLocales.t(activity, "msg_det_chat_id"), peerStr});
        }
        String fromStr = formatPeer(getObjField(owner, "from_id"));
        if (fromStr != null) {
            rows.add(new String[]{VortexGramLocales.t(activity, "msg_det_sender_id"), fromStr});
        }
        if (groupedId != 0L) {
            rows.add(new String[]{VortexGramLocales.t(activity, "msg_det_group_id"), String.valueOf(groupedId)});
        }
        if (views > 0) {
            rows.add(new String[]{VortexGramLocales.t(activity, "msg_det_views"), String.valueOf(views)});
        }
        if (forwards > 0) {
            rows.add(new String[]{VortexGramLocales.t(activity, "msg_det_forwards"), String.valueOf(forwards)});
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
                rows.add(new String[]{VortexGramLocales.t(activity, "msg_det_fwd"), fb.toString()});
            }
        }

        Object media = getObjField(owner, "media");
        String mediaTypeLog = "none";
        int dcIdLog = 0;
        boolean hasVideoCover = false;

        if (media != null && !media.getClass().getSimpleName().contains("Empty")) {
            mediaTypeLog = media.getClass().getSimpleName().replace("TL_messageMedia", "");
            rows.add(new String[]{VortexGramLocales.t(activity, "msg_det_media"), mediaTypeLog});

            Object photo = getObjField(media, "photo");
            if (photo != null) {
                long pid = getLongField(photo, "id", 0L);
                int dc = getIntField(photo, "dc_id", 0);
                dcIdLog = dc;
                if (pid != 0L) rows.add(new String[]{"Photo ID", String.valueOf(pid)});
                if (dc > 0) rows.add(new String[]{VortexGramLocales.t(activity, "msg_det_dc"), "DC" + dc});
                int[] wh = extractLargestPhotoSize(photo);
                if (wh != null) {
                    rows.add(new String[]{VortexGramLocales.t(activity, "msg_det_res"), wh[0] + " x " + wh[1]});
                    if (wh[2] > 0) {
                        rows.add(new String[]{VortexGramLocales.t(activity, "msg_det_size"), formatBytes(wh[2])});
                    }
                }
            }

            Object doc = getObjField(media, "document");
            if (doc != null) {
                long did = getLongField(doc, "id", 0L);
                int dc = getIntField(doc, "dc_id", 0);
                dcIdLog = dc;
                long size = getLongField(doc, "size", 0L);
                String mime = getStringField(doc, "mime_type");
                if (did != 0L) rows.add(new String[]{"Document ID", String.valueOf(did)});
                if (dc > 0) rows.add(new String[]{VortexGramLocales.t(activity, "msg_det_dc"), "DC" + dc});
                if (!TextUtils.isEmpty(mime)) rows.add(new String[]{"MIME", mime});
                if (size > 0L) rows.add(new String[]{VortexGramLocales.t(activity, "msg_det_size"), formatBytes(size)});

                extractDocumentAttributes(activity, doc, rows);
                if (isVideoOrGifMessage(owner)) {
                    hasVideoCover = (getObjField(media, "video_cover") != null)
                        || hasUsableThumb(doc)
                        || (resolveMessageMediaFile(chatActivity, owner) != null);
                }
            }

            File localFile = resolveMessageMediaFile(chatActivity, owner);
            if (localFile != null && localFile.exists()) {
                rows.add(new String[]{VortexGramLocales.t(activity, "msg_det_path"), localFile.getAbsolutePath()});
            }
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
                rows.add(new String[]{VortexGramLocales.t(activity, "msg_det_restriction"), rb.toString()});
            }
        }

        VortexGramLogManager.d(activity, "MessageMenu.details: opened msgId=" + msgId
            + " media=" + mediaTypeLog + " dc=" + dcIdLog + " rows=" + rows.size()
            + " hasCover=" + hasVideoCover);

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
        root.setPadding(dp(activity, 20), dp(activity, 18), dp(activity, 20), dp(activity, 14));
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
        hintLp.bottomMargin = dp(activity, 10);
        root.addView(hintTv, hintLp);

        ScrollView scroll = new ScrollView(activity);
        scroll.setBackground(roundRect(cardBg, dp(activity, 12)));
        LinearLayout listBox = new LinearLayout(activity);
        listBox.setOrientation(LinearLayout.VERTICAL);
        listBox.setPadding(dp(activity, 12), dp(activity, 6), dp(activity, 12), dp(activity, 6));
        scroll.addView(listBox, new ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final StringBuilder fullCopy = new StringBuilder();
        for (int i = 0; i < rows.size(); i++) {
            final String label = rows.get(i)[0];
            final String value = rows.get(i)[1];
            if (fullCopy.length() > 0) fullCopy.append("\n");
            fullCopy.append(label).append(": ").append(value);

            LinearLayout row = new LinearLayout(activity);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(dp(activity, 4), dp(activity, 7), dp(activity, 4), dp(activity, 7));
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
            vTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
            vTv.setTextColor(textColor);
            row.addView(vTv);

            listBox.addView(row);
            if (i < rows.size() - 1) {
                View div = new View(activity);
                div.setBackgroundColor(divColor);
                listBox.addView(div, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1));
            }
        }

        int maxH = Math.min(dp(activity, 370),
            (int) (activity.getResources().getDisplayMetrics().heightPixels * 0.50f));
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
        btnRowLp.topMargin = dp(activity, 12);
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

            // 1. Try custom video_cover (TLRPC$Photo)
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

            // 2. Try document.thumbs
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

            // 3. Fallback: extract frame from local downloaded video file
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

    // ==================== Reflection & Media Helpers ====================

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
        // Fallback structural scan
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

    private static String extractMessageText(Object owner) {
        return getStringField(owner, "message");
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
                    rows.add(new String[]{"Sticker", alt});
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
        if (bytes < 1024 * 1024) return String.format(Locale.US, "%.1f KB (%d B)", bytes / 1024.0, bytes);
        return String.format(Locale.US, "%.2f MB (%d B)", bytes / (1024.0 * 1024.0), bytes);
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
