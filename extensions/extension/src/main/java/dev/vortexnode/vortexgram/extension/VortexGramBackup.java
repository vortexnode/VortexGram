package dev.vortexnode.vortexgram.extension;

import android.content.Context;
import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;

/**
 * Full JSON backup and restore for VortexGram configuration:
 * all vg_* preferences (with strict type preservation), local bookmarks,
 * and local Hide for Me message IDs.
 */
public final class VortexGramBackup {

    public static final String FORMAT_ID = "vortexgram_backup";
    public static final int FORMAT_VERSION = 1;

    private static final String BOOKMARKS_FILE_NAME = "vortexgram_bookmarks.json";
    private static final String HIDDEN_MESSAGES_FILE_NAME = "vortexgram_hidden_messages.json";
    private static final String AUDIO_BOOKMARKS_FILE_NAME = VortexGramAudioPlayer.AUDIO_BOOKMARKS_FILE_NAME;
    private static final String FOLDER_EMOJIS_FILE_NAME = VortexGramHooks.FOLDER_EMOJIS_FILE_NAME;
    private static final int MAX_IMPORT_BYTES = 8 * 1024 * 1024;

    private VortexGramBackup() {}

    public static final class BackupSummary {
        public final int settingsCount;
        public final int bookmarksCount;
        public final int hiddenCount;
        public final String appVersion;
        public final String exportedAt;

        public BackupSummary(int settingsCount, int bookmarksCount, int hiddenCount,
                             String appVersion, String exportedAt) {
            this.settingsCount = settingsCount;
            this.bookmarksCount = bookmarksCount;
            this.hiddenCount = hiddenCount;
            this.appVersion = appVersion;
            this.exportedAt = exportedAt;
        }
    }

    public static final class ParsedBackup {
        public final BackupSummary summary;
        final Map<String, Object> prefsMap;
        final JSONArray bookmarksArr;
        final JSONObject hiddenObj;
        final JSONObject audioBookmarksObj;
        final boolean hasAudioBookmarksKey;
        final JSONObject folderEmojisObj;
        final boolean hasFolderEmojisKey;

        ParsedBackup(BackupSummary summary, Map<String, Object> prefsMap,
                     JSONArray bookmarksArr, JSONObject hiddenObj,
                     JSONObject audioBookmarksObj, boolean hasAudioBookmarksKey,
                     JSONObject folderEmojisObj, boolean hasFolderEmojisKey) {
            this.summary = summary;
            this.prefsMap = prefsMap;
            this.bookmarksArr = bookmarksArr;
            this.hiddenObj = hiddenObj;
            this.audioBookmarksObj = audioBookmarksObj;
            this.hasAudioBookmarksKey = hasAudioBookmarksKey;
            this.folderEmojisObj = folderEmojisObj;
            this.hasFolderEmojisKey = hasFolderEmojisKey;
        }
    }

    public static String defaultFileName() {
        SimpleDateFormat sdf = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US);
        return "vortexgram-backup-" + sdf.format(new Date()) + ".json";
    }

    public static boolean isTransientPrefKey(String key) {
        if (key == null) return true;
        return VortexGramPrefs.KEY_PENDING_CRASH_DIALOG.equals(key)
            || VortexGramPrefs.KEY_ALL_VIEWED_AT.equals(key)
            || key.startsWith(VortexGramPrefs.KEY_FIRST_SEEN_PREFIX)
            || key.startsWith("vg_autodot_")
            || "vg_safe_mode_next_launch".equals(key);
    }

    public static BackupSummary exportToUri(Context ctx, Uri uri) throws Exception {
        Context app = ctx.getApplicationContext();
        String appVersion = VortexGramPrefs.getBuildVersion(app);
        SimpleDateFormat iso = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
        iso.setTimeZone(TimeZone.getTimeZone("UTC"));
        String exportedAt = iso.format(new Date());

        JSONObject settingsObj = new JSONObject();
        int settingsCount = 0;
        Map<String, ?> all = VortexGramPrefs.getAllPrefsMap(app);
        for (Map.Entry<String, ?> entry : all.entrySet()) {
            String key = entry.getKey();
            Object val = entry.getValue();
            if (key == null || val == null || isTransientPrefKey(key)) continue;
            JSONObject item = new JSONObject();
            if (val instanceof Boolean) {
                item.put("t", "b");
                item.put("v", ((Boolean) val).booleanValue());
            } else if (val instanceof Integer) {
                item.put("t", "i");
                item.put("v", ((Integer) val).intValue());
            } else if (val instanceof Long) {
                item.put("t", "l");
                item.put("v", ((Long) val).longValue());
            } else if (val instanceof Float) {
                item.put("t", "f");
                item.put("v", ((Float) val).doubleValue());
            } else if (val instanceof String) {
                item.put("t", "s");
                item.put("v", (String) val);
            } else if (val instanceof Set<?>) {
                item.put("t", "ss");
                JSONArray arr = new JSONArray();
                for (Object elem : (Set<?>) val) {
                    if (elem != null) arr.put(String.valueOf(elem));
                }
                item.put("v", arr);
            } else {
                continue;
            }
            settingsObj.put(key, item);
            settingsCount++;
        }

        JSONArray bookmarksArr = readBookmarksJson(app);
        int bookmarksCount = bookmarksArr.length();

        JSONObject hiddenObj = readHiddenJson(app);
        int hiddenCount = countHiddenMessages(hiddenObj);
        JSONObject audioBookmarksObj = readAudioBookmarksJson(app);
        JSONObject folderEmojisObj = readFolderEmojisJson(app);

        JSONObject root = new JSONObject();
        root.put("format", FORMAT_ID);
        root.put("format_version", FORMAT_VERSION);
        root.put("app_version", appVersion);
        root.put("exported_at", exportedAt);
        root.put("settings", settingsObj);
        root.put("bookmarks", bookmarksArr);
        root.put("hidden_messages", hiddenObj);
        root.put("audio_bookmarks", audioBookmarksObj);
        root.put("folder_emojis", folderEmojisObj);

        byte[] outBytes = root.toString(2).getBytes(StandardCharsets.UTF_8);
        OutputStream os = null;
        try {
            try {
                os = app.getContentResolver().openOutputStream(uri, "wt");
            } catch (Throwable ignored) {
                os = app.getContentResolver().openOutputStream(uri);
            }
            if (os == null) throw new IllegalStateException("Cannot open output stream");
            os.write(outBytes);
            os.flush();
        } finally {
            if (os != null) {
                try { os.close(); } catch (Throwable ignored) {}
            }
        }

        VortexGramLogManager.i(app, "Backup exported: settings=" + settingsCount
            + ", bookmarks=" + bookmarksCount + ", hidden=" + hiddenCount);
        return new BackupSummary(settingsCount, bookmarksCount, hiddenCount, appVersion, exportedAt);
    }

    public static ParsedBackup parseFromUri(Context ctx, Uri uri) throws Exception {
        Context app = ctx.getApplicationContext();
        byte[] rawBytes;
        try (InputStream is = app.getContentResolver().openInputStream(uri)) {
            if (is == null) throw new IllegalStateException("Cannot open input stream");
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int total = 0;
            int r;
            while ((r = is.read(buf)) > 0) {
                total += r;
                if (total > MAX_IMPORT_BYTES) {
                    throw new IllegalArgumentException("Backup file too large");
                }
                baos.write(buf, 0, r);
            }
            rawBytes = baos.toByteArray();
        }

        String text = new String(rawBytes, StandardCharsets.UTF_8);
        JSONObject root = new JSONObject(text);
        String format = root.optString("format", "");
        int fmtVer = root.optInt("format_version", 0);
        if (!FORMAT_ID.equals(format) || fmtVer < 1) {
            throw new IllegalArgumentException("Invalid VortexGram backup format");
        }

        String appVersion = root.optString("app_version", "unknown");
        String exportedAt = root.optString("exported_at", "");

        Map<String, Object> prefsMap = new LinkedHashMap<>();
        JSONObject settingsObj = root.optJSONObject("settings");
        if (settingsObj != null) {
            Iterator<String> keys = settingsObj.keys();
            while (keys.hasNext()) {
                String key = keys.next();
                if (key == null || isTransientPrefKey(key)) continue;
                JSONObject item = settingsObj.optJSONObject(key);
                if (item == null) continue;
                String type = item.optString("t", "");
                if ("b".equals(type)) {
                    prefsMap.put(key, item.optBoolean("v", false));
                } else if ("i".equals(type)) {
                    prefsMap.put(key, item.optInt("v", 0));
                } else if ("l".equals(type)) {
                    prefsMap.put(key, item.optLong("v", 0L));
                } else if ("f".equals(type)) {
                    prefsMap.put(key, (float) item.optDouble("v", 0.0));
                } else if ("s".equals(type)) {
                    prefsMap.put(key, item.optString("v", ""));
                } else if ("ss".equals(type)) {
                    JSONArray arr = item.optJSONArray("v");
                    Set<String> set = new HashSet<>();
                    if (arr != null) {
                        for (int i = 0; i < arr.length(); i++) {
                            String s = arr.optString(i, null);
                            if (s != null) set.add(s);
                        }
                    }
                    prefsMap.put(key, set);
                }
            }
        }

        JSONArray bookmarksArr = root.optJSONArray("bookmarks");
        if (bookmarksArr == null) bookmarksArr = new JSONArray();

        JSONObject hiddenObj = root.optJSONObject("hidden_messages");
        if (hiddenObj == null) hiddenObj = new JSONObject();
        boolean hasAudioBm = root.has("audio_bookmarks");
        JSONObject audioBookmarksObj = root.optJSONObject("audio_bookmarks");
        if (audioBookmarksObj == null) audioBookmarksObj = new JSONObject();
        boolean hasFolderEmojis = root.has("folder_emojis");
        JSONObject folderEmojisObj = root.optJSONObject("folder_emojis");
        if (folderEmojisObj == null) folderEmojisObj = new JSONObject();

        BackupSummary summary = new BackupSummary(
            prefsMap.size(),
            bookmarksArr.length(),
            countHiddenMessages(hiddenObj),
            appVersion,
            exportedAt
        );
        return new ParsedBackup(summary, prefsMap, bookmarksArr, hiddenObj, audioBookmarksObj, hasAudioBm, folderEmojisObj, hasFolderEmojis);
    }

    public static BackupSummary applyBackup(Context ctx, ParsedBackup backup) throws Exception {
        Context app = ctx.getApplicationContext();
        VortexGramPrefs.applyBackupMap(app, backup.prefsMap);

        File bookmarksFile = new File(app.getFilesDir(), BOOKMARKS_FILE_NAME);
        if (backup.bookmarksArr != null && backup.bookmarksArr.length() > 0) {
            writeUtf8File(bookmarksFile, backup.bookmarksArr.toString());
        } else if (bookmarksFile.exists()) {
            bookmarksFile.delete();
        }

        File hiddenFile = new File(app.getFilesDir(), HIDDEN_MESSAGES_FILE_NAME);
        if (backup.hiddenObj != null && backup.hiddenObj.length() > 0) {
            writeUtf8File(hiddenFile, backup.hiddenObj.toString());
        } else if (hiddenFile.exists()) {
            hiddenFile.delete();
        }
        VortexGramMessageMenu.invalidateHiddenCache();

        if (backup.hasAudioBookmarksKey) {
            File audioBmFile = new File(app.getFilesDir(), AUDIO_BOOKMARKS_FILE_NAME);
            if (backup.audioBookmarksObj != null && backup.audioBookmarksObj.length() > 0) {
                writeUtf8File(audioBmFile, backup.audioBookmarksObj.toString());
            } else if (audioBmFile.exists()) {
                audioBmFile.delete();
            }
            VortexGramAudioPlayer.invalidateAudioBookmarksCache();
        }

        if (backup.hasFolderEmojisKey) {
            File folderEmojiFile = new File(app.getFilesDir(), FOLDER_EMOJIS_FILE_NAME);
            if (backup.folderEmojisObj != null && backup.folderEmojisObj.length() > 0) {
                writeUtf8File(folderEmojiFile, backup.folderEmojisObj.toString());
            } else if (folderEmojiFile.exists()) {
                folderEmojiFile.delete();
            }
            VortexGramHooks.invalidateFolderEmojisCache();
        }

        VortexGramLogManager.i(app, "Backup restored: settings=" + backup.summary.settingsCount
            + ", bookmarks=" + backup.summary.bookmarksCount
            + ", hidden=" + backup.summary.hiddenCount
            + " (from v" + backup.summary.appVersion + ")");
        return backup.summary;
    }

    private static JSONArray readBookmarksJson(Context app) {
        File f = new File(app.getFilesDir(), BOOKMARKS_FILE_NAME);
        if (!f.exists() || f.length() <= 0) return new JSONArray();
        try {
            return new JSONArray(readUtf8File(f));
        } catch (Throwable ignored) {
            return new JSONArray();
        }
    }

    private static JSONObject readAudioBookmarksJson(Context app) {
        File f = new File(app.getFilesDir(), AUDIO_BOOKMARKS_FILE_NAME);
        if (!f.exists() || f.length() <= 0) return new JSONObject();
        try {
            return new JSONObject(readUtf8File(f));
        } catch (Throwable ignored) {
            return new JSONObject();
        }
    }

    private static JSONObject readFolderEmojisJson(Context app) {
        File f = new File(app.getFilesDir(), FOLDER_EMOJIS_FILE_NAME);
        if (!f.exists() || f.length() <= 0) return new JSONObject();
        try {
            return new JSONObject(readUtf8File(f));
        } catch (Throwable ignored) {
            return new JSONObject();
        }
    }

    private static JSONObject readHiddenJson(Context app) {
        File f = new File(app.getFilesDir(), HIDDEN_MESSAGES_FILE_NAME);
        if (!f.exists() || f.length() <= 0) return new JSONObject();
        try {
            return new JSONObject(readUtf8File(f));
        } catch (Throwable ignored) {
            return new JSONObject();
        }
    }

    private static int countHiddenMessages(JSONObject obj) {
        if (obj == null) return 0;
        int total = 0;
        Iterator<String> keys = obj.keys();
        while (keys.hasNext()) {
            JSONArray arr = obj.optJSONArray(keys.next());
            if (arr != null) total += arr.length();
        }
        return total;
    }

    private static String readUtf8File(File f) throws Exception {
        byte[] buf = new byte[(int) Math.min(f.length(), MAX_IMPORT_BYTES)];
        int read = 0;
        try (FileInputStream fis = new FileInputStream(f)) {
            while (read < buf.length) {
                int r = fis.read(buf, read, buf.length - read);
                if (r <= 0) break;
                read += r;
            }
        }
        return new String(buf, 0, read, StandardCharsets.UTF_8);
    }

    private static void writeUtf8File(File f, String content) throws Exception {
        byte[] data = content.getBytes(StandardCharsets.UTF_8);
        try (FileOutputStream fos = new FileOutputStream(f)) {
            fos.write(data);
            fos.flush();
        }
    }
}
