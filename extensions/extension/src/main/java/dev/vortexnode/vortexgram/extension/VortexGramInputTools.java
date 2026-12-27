package dev.vortexnode.vortexgram.extension;

import android.content.Context;
import android.net.Uri;
import android.view.View;
import android.view.ViewGroup;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.Locale;
import java.util.WeakHashMap;

/**
 * Modular QoL Pack #1 hooks:
 * - Normal paste (plain text without formatting)
 * - Open links without confirmation (with anti-phishing safety guards)
 * - Hide camera tile in attachment gallery
 * - Back button return after jumping to pinned message (or reply)
 */
public final class VortexGramInputTools {
    private static final int MAX_RETURN_STACK = 20;

    private static volatile Boolean cachedNormalPaste;
    private static volatile Boolean cachedOpenLinksNoConfirm;
    private static volatile Boolean cachedHideCameraTile;
    private static volatile Boolean cachedBackAfterPinnedJump;

    private static volatile String qolBridgeStatus = "none";
    private static volatile String chatScrollMethodName;

    private static volatile Field fragmentViewField;
    private static volatile Method cellGetMsgObjMethod;
    private static volatile Field msgObjOwnerField;
    private static volatile Field tlMsgIdField;
    private static volatile Method cachedScrollMethod;

    private static final WeakHashMap<Object, ArrayDeque<Integer>> returnStacks = new WeakHashMap<>();
    private static final ThreadLocal<Boolean> returningGuard = new ThreadLocal<>();

    private VortexGramInputTools() {}

    public static void registerQolBridge(String packed) {
        if (packed == null || packed.isEmpty()) return;
        int sep = packed.indexOf('|');
        if (sep >= 0) {
            String st = packed.substring(0, sep);
            String sm = packed.substring(sep + 1);
            if (!st.isEmpty()) qolBridgeStatus = st;
            if (!sm.isEmpty()) chatScrollMethodName = sm;
        } else {
            qolBridgeStatus = packed;
        }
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
     * Hooked at ChatActivity.scrollToMessageId(int id, int fromId, ...).
     * Records the reading position before jumping to a pinned message (or reply).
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
            }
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
                String cn = child.getClass().getName();
                if ("org.telegram.ui.Cells.ChatMessageCell".equals(cn)) {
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
