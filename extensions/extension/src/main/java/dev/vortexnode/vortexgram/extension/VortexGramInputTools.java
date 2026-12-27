package dev.vortexnode.vortexgram.extension;

import android.content.Context;
import android.net.Uri;
import android.text.format.DateFormat;
import android.view.View;
import android.view.ViewGroup;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.Locale;
import java.util.WeakHashMap;

/**
 * Modular QoL Pack #1 hooks:
 * - Normal paste (plain text without formatting)
 * - Open links without confirmation (with anti-phishing safety guards)
 * - Hide camera tile in attachment gallery
 * - Back button return chain after jumping to pinned messages, replies, or quotes
 * - Per-chat hide/show pinned message bar from the 3-dots header menu
 * - Full floating date & time badge while scrolling chats, groups, and channels
 */
public final class VortexGramInputTools {
    private static final int MAX_RETURN_STACK = 20;

    private static volatile Boolean cachedNormalPaste;
    private static volatile Boolean cachedOpenLinksNoConfirm;
    private static volatile Boolean cachedHideCameraTile;
    private static volatile Boolean cachedBackAfterPinnedJump;
    private static volatile Boolean cachedFloatingDateFull;

    private static volatile String qolBridgeStatus = "none";
    private static volatile String chatScrollMethodName;
    private static volatile String updatePinnedMethodName;
    private static volatile String currentChatFieldName;
    private static volatile String chatMessageCellClassName;
    private static volatile boolean loggedFloatingDateFull;

    private static volatile Field fragmentViewField;
    private static final WeakHashMap<Class<?>, Boolean> messageCellClassCache = new WeakHashMap<>();
    private static volatile Method cellGetMsgObjMethod;
    private static volatile Field msgObjOwnerField;
    private static volatile Field tlMsgIdField;
    private static volatile Method cachedScrollMethod;
    private static volatile Method cachedUpdatePinnedMethod;
    private static volatile Field cachedCurrentChatField;

    private static final Object DATE_FORMAT_LOCK = new Object();
    private static SimpleDateFormat cachedFloatFormat;
    private static Locale cachedFloatLocale;
    private static boolean cachedFloat24h;

    private static final WeakHashMap<Object, ArrayDeque<Integer>> returnStacks = new WeakHashMap<>();
    private static final ThreadLocal<Boolean> returningGuard = new ThreadLocal<>();

    private VortexGramInputTools() {}

    public static void registerQolBridge(String packed) {
        if (packed == null || packed.isEmpty()) return;
        String[] parts = packed.split("\\|", -1);
        if (parts.length >= 1 && !parts[0].isEmpty()) qolBridgeStatus = parts[0];
        if (parts.length >= 2 && !parts[1].isEmpty()) chatScrollMethodName = parts[1];
        if (parts.length >= 3 && !parts[2].isEmpty()) updatePinnedMethodName = parts[2];
        if (parts.length >= 4 && !parts[3].isEmpty()) currentChatFieldName = parts[3];
        if (parts.length >= 5 && !parts[4].isEmpty()) chatMessageCellClassName = parts[4];
    }

    public static String getQolBridgeStatus() {
        return qolBridgeStatus;
    }

    public static void setCachedNormalPaste(boolean value) {
        cachedNormalPaste = value;
    }

    public static void setCachedOpenLinksNoConfirm(boolean value) {
        cachedOpenLinksNoConfirm = value;
    }

    public static void setCachedHideCameraTile(boolean value) {
        cachedHideCameraTile = value;
    }

    public static void setCachedBackAfterPinnedJump(boolean value) {
        cachedBackAfterPinnedJump = value;
    }

    public static void setCachedFloatingDateFull(boolean value) {
        cachedFloatingDateFull = value;
    }

    public static boolean isNormalPasteActive() {
        Boolean cached = cachedNormalPaste;
        if (cached != null) return cached;
        Context ctx = VortexGramPrefs.getAppContext();
        if (ctx == null) return false;
        boolean val = VortexGramPrefs.isNormalPaste(ctx);
        cachedNormalPaste = val;
        return val;
    }

    public static boolean isOpenLinksNoConfirmActive() {
        Boolean cached = cachedOpenLinksNoConfirm;
        if (cached != null) return cached;
        Context ctx = VortexGramPrefs.getAppContext();
        if (ctx == null) return false;
        boolean val = VortexGramPrefs.isOpenLinksNoConfirm(ctx);
        cachedOpenLinksNoConfirm = val;
        return val;
    }

    public static boolean isHideCameraTileActive() {
        Boolean cached = cachedHideCameraTile;
        if (cached != null) return cached;
        Context ctx = VortexGramPrefs.getAppContext();
        if (ctx == null) return false;
        boolean val = VortexGramPrefs.isHideCameraTile(ctx);
        cachedHideCameraTile = val;
        return val;
    }

    public static boolean isBackAfterPinnedJumpActive() {
        Boolean cached = cachedBackAfterPinnedJump;
        if (cached != null) return cached;
        Context ctx = VortexGramPrefs.getAppContext();
        if (ctx == null) return false;
        boolean val = VortexGramPrefs.isBackAfterPinnedJump(ctx);
        cachedBackAfterPinnedJump = val;
        return val;
    }

    public static boolean isFloatingDateFullActive() {
        Boolean cached = cachedFloatingDateFull;
        if (cached != null) return cached;
        Context ctx = VortexGramPrefs.getAppContext();
        if (ctx == null) return false;
        boolean val = VortexGramPrefs.isFloatingDateFull(ctx);
        cachedFloatingDateFull = val;
        return val;
    }

    /**
     * Hooked at EditTextCaption.onTextContextMenuItem(int id).
     * Remaps android.R.id.paste to android.R.id.pasteAsPlainText when enabled.
     */
    public static int remapTextContextMenuItem(int id) {
        if (id == android.R.id.paste && isNormalPasteActive()) {
            return android.R.id.pasteAsPlainText;
        }
        return id;
    }

    /**
     * Hooked at AlertsCreator.showOpenUrlAlert inner method.
     * Bypasses confirmation dialog for safe HTTP(S) links while preserving
     * Telegram's warning for punycode/IDN homographs, @-authority phishing,
     * and non-HTTP(S) schemes.
     */
    public static boolean shouldBypassOpenUrlConfirm(String url) {
        if (!isOpenLinksNoConfirmActive() || url == null) return false;
        String trimmed = url.trim();
        if (trimmed.isEmpty()) return false;
        try {
            Uri uri = Uri.parse(trimmed);
            if (uri == null) return false;
            String scheme = uri.getScheme();
            if (scheme == null) return false;
            if (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme)) {
                return false;
            }
            String authority = uri.getAuthority();
            if (authority == null || authority.isEmpty() || authority.indexOf('@') >= 0) {
                return false;
            }
            String host = uri.getHost();
            if (host == null || host.isEmpty()) return false;
            String lowerHost = host.toLowerCase(Locale.ROOT);
            if (lowerHost.contains("xn--")) {
                return false;
            }
            for (int i = 0; i < host.length(); i++) {
                char c = host.charAt(i);
                if (c < 0x21 || c > 0x7E) {
                    return false;
                }
            }
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * Hooked at ChatAttachAlertPhotoLayout.<init> to hide the camera tile
     * and prevent background camera initialization.
     */
    public static boolean shouldHideCameraTile() {
        return isHideCameraTileActive();
    }

    /**
     * Hooked at ChatActionCell.setCustomDate(int date, boolean scheduled, boolean inLayout).
     * Returns full "day month year, HH:mm" text when floating_date_full is enabled,
     * or null to let stock formatting run.
     */
    public static String formatFloatingDateIfEnabled(int dateSeconds) {
        if (!isFloatingDateFullActive() || dateSeconds <= 0 || dateSeconds == 0x7ffffffe) {
            return null;
        }
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            boolean is24h = ctx == null || DateFormat.is24HourFormat(ctx);
            Locale loc = Locale.getDefault();
            synchronized (DATE_FORMAT_LOCK) {
                if (cachedFloatFormat == null || cachedFloat24h != is24h
                    || cachedFloatLocale == null || !cachedFloatLocale.equals(loc)) {
                    String pattern = is24h ? "d MMMM yyyy, HH:mm" : "d MMMM yyyy, h:mm a";
                    cachedFloatFormat = new SimpleDateFormat(pattern, loc);
                    cachedFloatLocale = loc;
                    cachedFloat24h = is24h;
                    if (!loggedFloatingDateFull && ctx != null) {
                        loggedFloatingDateFull = true;
                        VortexGramLogManager.i(ctx, "Floating date full hook active (pattern=" + pattern + ")");
                    }
                }
                return cachedFloatFormat.format(new Date(dateSeconds * 1000L));
            }
        } catch (Throwable ignored) {
            return null;
        }
    }

    /**
     * Determines whether the pinned message bar should be hidden for a given dialogId.
     * Global hide uses an independent exception list (global_show) so turning global hide off
     * restores the exact manual per-chat state (manual_hide) intact.
     */
    public static boolean shouldHidePinnedForDialog(Context ctx, long dialogId) {
        if (ctx == null || dialogId == 0L) return false;
        if (VortexGramHooks.shouldHidePinnedMessages()) {
            return !VortexGramPrefs.isPinnedGlobalShown(ctx, dialogId);
        }
        if (VortexGramPrefs.isPinnedMenuEnabled(ctx)) {
            return VortexGramPrefs.isPinnedManualHidden(ctx, dialogId);
        }
        return false;
    }

    /**
     * Hooked inside ChatActivity.updatePinnedMessageView(int, boolean) before null-check on pinnedMessageObj.
     * Updates the dynamic visibility of the 3-dots Hide/Show pinned menu item and returns whether
     * the pinned bar should be hidden.
     */
    public static boolean onPinnedMessageCheck(Object chatActivity, Object pinnedMessageObj) {
        if (chatActivity == null) return false;
        boolean hasPinned = (pinnedMessageObj != null);
        try {
            VortexGramMessageMenu.updateHeaderPinnedItem(chatActivity, hasPinned);
        } catch (Throwable ignored) {}
        if (!hasPinned) return false;
        return shouldHidePinnedForChat(chatActivity);
    }

    /**
     * Fallback hook / helper returning whether the pinned bar should be hidden for this ChatActivity.
     */
    public static boolean shouldHidePinnedForChat(Object chatActivity) {
        if (chatActivity == null) return false;
        try {
            Context ctx = VortexGramPrefs.getAppContext();
            long dialogId = VortexGramMessageMenu.resolveDialogId(chatActivity, null);
            return shouldHidePinnedForDialog(ctx, dialogId);
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * Triggers ChatActivity.updatePinnedMessageView(0, true) so the pinned bar
     * hides or reappears immediately with layout & animation updates.
     */
    public static void refreshPinnedMessageView(Object chatActivity) {
        if (chatActivity == null) return;
        String mName = updatePinnedMethodName;
        if (mName == null || mName.isEmpty()) return;
        try {
            Method m = cachedUpdatePinnedMethod;
            if (m == null || !m.getDeclaringClass().isInstance(chatActivity)) {
                m = chatActivity.getClass().getDeclaredMethod(mName, int.class, boolean.class);
                m.setAccessible(true);
                cachedUpdatePinnedMethod = m;
            }
            m.invoke(chatActivity, 0, true);
        } catch (Throwable t) {
            VortexGramLogManager.e(VortexGramPrefs.getAppContext(), "refreshPinnedMessageView failed", t);
        }
    }

    private static boolean hasCurrentChat(Object chatActivity) {
        String fName = currentChatFieldName;
        if (fName == null || fName.isEmpty()) return false;
        try {
            Field f = cachedCurrentChatField;
            if (f == null || !f.getDeclaringClass().isInstance(chatActivity)) {
                f = chatActivity.getClass().getDeclaredField(fName);
                f.setAccessible(true);
                cachedCurrentChatField = f;
            }
            return f.get(chatActivity) != null;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * Hooked at ChatActivity.scrollToMessageId main method (9 params).
     * Records the reading position before jumping to a pinned message, reply, quote, or link.
     */
    public static void onChatScrollToMessage(Object chatActivity, int targetMsgId, int fromMsgId) {
        if (chatActivity == null || targetMsgId <= 0) return;
        if (Boolean.TRUE.equals(returningGuard.get())) return;
        if (!isBackAfterPinnedJumpActive()) return;
        try {
            int anchorId = (fromMsgId > 0 && fromMsgId != targetMsgId)
                ? fromMsgId
                : findCurrentVisibleMessageId(chatActivity);
            if (anchorId <= 0 || anchorId == targetMsgId) return;
            int depth;
            synchronized (returnStacks) {
                ArrayDeque<Integer> stack = returnStacks.get(chatActivity);
                if (stack == null) {
                    stack = new ArrayDeque<>();
                    returnStacks.put(chatActivity, stack);
                }
                Integer top = stack.peek();
                if (top != null && top == anchorId) return;
                stack.push(anchorId);
                while (stack.size() > MAX_RETURN_STACK) {
                    stack.removeLast();
                }
                depth = stack.size();
            }
            VortexGramLogManager.d(
                VortexGramPrefs.getAppContext(),
                "BackChain: push anchor=" + anchorId + " target=" + targetMsgId + " depth=" + depth
            );
        } catch (Throwable ignored) {}
    }

    /**
     * Hooked at ChatActivity.onBackPressed(boolean invoked) right before closing the chat.
     * Returns true if Back was consumed (jumping back to the saved reading position).
     */
    public static boolean handleChatBackPressed(Object chatActivity, boolean invoked) {
        if (chatActivity == null || !isBackAfterPinnedJumpActive()) return false;
        String methodName = chatScrollMethodName;
        if (methodName == null || methodName.isEmpty()) return false;

        int returnId = 0;
        int remaining = 0;
        synchronized (returnStacks) {
            ArrayDeque<Integer> stack = returnStacks.get(chatActivity);
            if (stack == null || stack.isEmpty()) return false;
            if (!invoked) {
                // Predictive back query: report that Back will be handled inside the chat.
                return true;
            }
            Integer popped = stack.pop();
            if (popped == null || popped <= 0) return false;
            returnId = popped;
            remaining = stack.size();
        }

        try {
            Method m = cachedScrollMethod;
            if (m == null || !m.getDeclaringClass().isInstance(chatActivity)) {
                m = chatActivity.getClass().getMethod(
                    methodName,
                    int.class, int.class, boolean.class, int.class, boolean.class, int.class
                );
                m.setAccessible(true);
                cachedScrollMethod = m;
            }
            VortexGramLogManager.d(
                VortexGramPrefs.getAppContext(),
                "BackChain: pop returnTo=" + returnId + " remaining=" + remaining
            );
            returningGuard.set(Boolean.TRUE);
            try {
                m.invoke(chatActivity, returnId, 0, false, 0, false, 0);
            } finally {
                returningGuard.set(Boolean.FALSE);
            }
            return true;
        } catch (Throwable t) {
            VortexGramLogManager.e(VortexGramPrefs.getAppContext(), "handleChatBackPressed failed", t);
            return false;
        }
    }

    private static int findCurrentVisibleMessageId(Object chatActivity) {
        try {
            View root = resolveFragmentView(chatActivity);
            if (!(root instanceof ViewGroup)) return 0;
            View bestCell = findBottomMostMessageCell((ViewGroup) root);
            if (bestCell == null) return 0;
            return extractMessageIdFromCell(bestCell);
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private static View resolveFragmentView(Object fragment) {
        try {
            Field f = fragmentViewField;
            if (f == null) {
                Class<?> c = fragment.getClass();
                while (c != null && f == null) {
                    try {
                        f = c.getDeclaredField("fragmentView");
                        f.setAccessible(true);
                    } catch (NoSuchFieldException ignored) {
                        c = c.getSuperclass();
                    }
                }
                fragmentViewField = f;
            }
            if (f == null) return null;
            Object v = f.get(fragment);
            return (v instanceof View) ? (View) v : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static View findBottomMostMessageCell(ViewGroup root) {
        ArrayDeque<ViewGroup> queue = new ArrayDeque<>();
        queue.add(root);
        while (!queue.isEmpty()) {
            ViewGroup vg = queue.poll();
            int count = vg.getChildCount();
            View bestCell = null;
            int bestBottom = Integer.MIN_VALUE;
            int parentH = vg.getHeight();
            for (int i = 0; i < count; i++) {
                View child = vg.getChildAt(i);
                if (child == null || child.getVisibility() != View.VISIBLE) continue;
                if (isChatMessageCell(child)) {
                    int b = child.getBottom();
                    if (parentH > 0 && child.getTop() < parentH && b > bestBottom) {
                        bestBottom = b;
                        bestCell = child;
                    }
                } else if (child instanceof ViewGroup) {
                    queue.add((ViewGroup) child);
                }
            }
            if (bestCell != null) return bestCell;
        }
        return null;
    }

    private static boolean isChatMessageCell(View v) {
        if (v == null) return false;
        Class<?> cls = v.getClass();
        String cn = cls.getName();
        String expected = chatMessageCellClassName;
        if (expected != null && !expected.isEmpty()) {
            return expected.equals(cn);
        }
        if ("org.telegram.ui.Cells.ChatMessageCell".equals(cn)) return true;
        synchronized (messageCellClassCache) {
            Boolean cached = messageCellClassCache.get(cls);
            if (cached != null) return cached;
        }
        boolean match = false;
        try {
            cls.getMethod("getMessageObject");
            cls.getMethod("getCaptionLayout");
            match = true;
        } catch (Throwable ignored) {}
        synchronized (messageCellClassCache) {
            messageCellClassCache.put(cls, match);
        }
        return match;
    }

    private static int extractMessageIdFromCell(View cell) {
        try {
            Method getMo = cellGetMsgObjMethod;
            if (getMo == null) {
                getMo = cell.getClass().getMethod("getMessageObject");
                getMo.setAccessible(true);
                cellGetMsgObjMethod = getMo;
            }
            Object mo = getMo.invoke(cell);
            if (mo == null) return 0;

            Field ownerF = msgObjOwnerField;
            if (ownerF == null) {
                for (Field f : mo.getClass().getFields()) {
                    if (f.getType().getName().endsWith("TLRPC$Message")) {
                        f.setAccessible(true);
                        ownerF = f;
                        break;
                    }
                }
                msgObjOwnerField = ownerF;
            }
            if (ownerF == null) return 0;
            Object tlMsg = ownerF.get(mo);
            if (tlMsg == null) return 0;

            Field idF = tlMsgIdField;
            if (idF == null) {
                idF = tlMsg.getClass().getField("id");
                idF.setAccessible(true);
                tlMsgIdField = idF;
            }
            return idF.getInt(tlMsg);
        } catch (Throwable ignored) {
            return 0;
        }
    }
}
