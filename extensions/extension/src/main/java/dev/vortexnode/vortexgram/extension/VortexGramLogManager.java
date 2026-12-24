package dev.vortexnode.vortexgram.extension;

import android.app.Activity;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public final class VortexGramLogManager {
    private static final String TAG = "VortexGram";
    private static final String LOG_DIR = "vortexgram_logs";
    private static final String CURRENT_LOG = "current.log";
    private static final String LAST_CRASH = "last_crash.txt";
    private static final long MAX_LOG_BYTES = 512 * 1024;
    private static final Object LOCK = new Object();

    private static volatile boolean crashHandlerInstalled = false;

    private VortexGramLogManager() {}

    public static void init(Context ctx) {
        if (ctx == null) return;
        Context app = ctx.getApplicationContext();
        installCrashHandler(app);
        i(app, "=== VortexGram startup ===");
        i(app, buildDeviceHeader(app));
    }

    private static void installCrashHandler(final Context app) {
        if (crashHandlerInstalled) return;
        crashHandlerInstalled = true;
        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            @Override
            public void uncaughtException(Thread t, Throwable e) {
                try {
                    String report = buildCrashReport(app, t, e);
                    writeCrashFile(app, report);
                    VortexGramPrefs.setPendingCrashDialog(app, true);
                    appendRaw(app, "CRASH", report);
                } catch (Throwable ignored) {
                }
                if (prev != null) {
                    prev.uncaughtException(t, e);
                }
            }
        });
    }

    public static String buildDeviceHeader(Context ctx) {
        String pkg = ctx.getPackageName();
        String appVer = "unknown";
        try {
            PackageInfo pi = ctx.getPackageManager().getPackageInfo(pkg, 0);
            long vc = Build.VERSION.SDK_INT >= 28 ? pi.getLongVersionCode() : pi.versionCode;
            appVer = pi.versionName + " (" + vc + ")";
        } catch (Throwable ignored) {
        }
        return "VortexGram=" + VortexGramPrefs.getBuildVersion(ctx)
            + " | Package=" + pkg
            + " | Telegram=" + appVer
            + " | Device=" + Build.MANUFACTURER + " " + Build.MODEL
            + " | Android=" + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")"
            + " | Locale=" + Locale.getDefault().toLanguageTag();
    }

    private static String buildCrashReport(Context ctx, Thread t, Throwable e) {
        StringWriter sw = new StringWriter();
        PrintWriter pw = new PrintWriter(sw);
        pw.println("=== VortexGram Crash Report ===");
        pw.println("Time: " + timestamp());
        pw.println(buildDeviceHeader(ctx));
        pw.println("Thread: " + (t != null ? t.getName() : "unknown"));
        pw.println();
        e.printStackTrace(pw);
        pw.flush();
        return sw.toString();
    }

    public static void d(Context ctx, String msg) {
        if (ctx != null && !VortexGramPrefs.isVerboseLogging(ctx)) return;
        Log.d(TAG, msg);
        appendRaw(ctx, "D", msg);
    }

    public static void i(Context ctx, String msg) {
        Log.i(TAG, msg);
        appendRaw(ctx, "I", msg);
    }

    public static void w(Context ctx, String msg) {
        Log.w(TAG, msg);
        appendRaw(ctx, "W", msg);
    }

    public static void e(Context ctx, String msg, Throwable t) {
        Log.e(TAG, msg, t);
        String full = msg;
        if (t != null) {
            StringWriter sw = new StringWriter();
            t.printStackTrace(new PrintWriter(sw));
            full = msg + "\n" + sw.toString();
        }
        appendRaw(ctx, "E", full);
    }

    private static String timestamp() {
        return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(new Date());
    }

    private static File getLogDir(Context ctx) {
        File dir = new File(ctx.getFilesDir(), LOG_DIR);
        if (!dir.exists()) {
            dir.mkdirs();
        }
        return dir;
    }

    private static void appendRaw(Context ctx, String level, String msg) {
        Context c = ctx != null ? ctx.getApplicationContext() : VortexGramPrefs.getAppContext();
        if (c == null) return;
        synchronized (LOCK) {
            try {
                File f = new File(getLogDir(c), CURRENT_LOG);
                if (f.exists() && f.length() > MAX_LOG_BYTES) {
                    File old = new File(getLogDir(c), "previous.log");
                    if (old.exists()) old.delete();
                    f.renameTo(old);
                }
                String line = timestamp() + " [" + level + "] " + msg + "\n";
                try (FileOutputStream fos = new FileOutputStream(f, true)) {
                    fos.write(line.getBytes(StandardCharsets.UTF_8));
                }
            } catch (Throwable ignored) {
            }
        }
    }

    private static void writeCrashFile(Context ctx, String content) {
        synchronized (LOCK) {
            try {
                File f = new File(getLogDir(ctx), LAST_CRASH);
                try (FileOutputStream fos = new FileOutputStream(f, false)) {
                    fos.write(content.getBytes(StandardCharsets.UTF_8));
                }
            } catch (Throwable ignored) {
            }
        }
    }

    public static String readLastCrash(Context ctx) {
        File f = new File(getLogDir(ctx), LAST_CRASH);
        if (!f.exists()) return null;
        return readFile(f);
    }

    public static String readFullLog(Context ctx) {
        StringBuilder sb = new StringBuilder();
        sb.append(buildDeviceHeader(ctx)).append("\n\n");
        String crash = readLastCrash(ctx);
        if (crash != null && !crash.isEmpty()) {
            sb.append(crash).append("\n");
        }
        File f = new File(getLogDir(ctx), CURRENT_LOG);
        if (f.exists()) {
            sb.append("=== Runtime Log ===\n");
            sb.append(readFile(f));
        }
        return sb.toString();
    }

    public static void clearLogs(Context ctx) {
        synchronized (LOCK) {
            File dir = getLogDir(ctx);
            File[] files = dir.listFiles();
            if (files != null) {
                for (File f : files) {
                    f.delete();
                }
            }
            VortexGramPrefs.setPendingCrashDialog(ctx, false);
        }
        i(ctx, "Logs cleared by user");
    }

    private static String readFile(File f) {
        StringBuilder sb = new StringBuilder();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) {
                sb.append(line).append("\n");
            }
        } catch (Throwable ignored) {
        }
        return sb.toString();
    }

    public static String exportLogToDownloads(Context ctx) {
        String fileName = "vortexgram-log-" + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date()) + ".txt";
        String content = readFullLog(ctx);
        byte[] bytes = content.getBytes(StandardCharsets.UTF_8);

        if (Build.VERSION.SDK_INT >= 29) {
            try {
                ContentResolver cr = ctx.getContentResolver();
                ContentValues cv = new ContentValues();
                cv.put(MediaStore.Downloads.DISPLAY_NAME, fileName);
                cv.put(MediaStore.Downloads.MIME_TYPE, "text/plain");
                cv.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/VortexGram-logs");
                Uri uri = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
                if (uri != null) {
                    try (OutputStream os = cr.openOutputStream(uri)) {
                        if (os != null) {
                            os.write(bytes);
                            os.flush();
                            return "Download/VortexGram-logs/" + fileName;
                        }
                    }
                }
            } catch (Throwable t) {
                e(ctx, "MediaStore export failed", t);
            }
        }

        try {
            File dl = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "VortexGram-logs");
            if (!dl.exists()) dl.mkdirs();
            File out = new File(dl, fileName);
            try (FileOutputStream fos = new FileOutputStream(out)) {
                fos.write(bytes);
            }
            return out.getAbsolutePath();
        } catch (Throwable t) {
            e(ctx, "Legacy export failed", t);
            return null;
        }
    }

    public static void shareLog(Activity activity) {
        String content = readFullLog(activity);
        if (content.length() > 80000) {
            content = content.substring(content.length() - 80000);
        }
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("text/plain");
        send.putExtra(Intent.EXTRA_SUBJECT, "VortexGram Diagnostic Log");
        send.putExtra(Intent.EXTRA_TEXT, content);
        activity.startActivity(Intent.createChooser(send, VortexGramLocales.t(activity, "log_share")));
    }
}
