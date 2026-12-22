package com.lorong.vpn;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Penangkap crash framework murni (tanpa AndroidX/Material/Kotlin) supaya
 * tetap jalan walau UI utama crash total. Dipasang di
 * Application.attachBaseContext, sebelum provider dan activity dibuat.
 *
 * Saat crash: stack trace lengkap ditulis sinkron ke
 * filesDir/crash.log dan folder Download publik (Lorong-crash.log lewat
 * MediaStore, tanpa izin tambahan di API 29+), lalu notifikasi
 * "Lorong crash" membuka CrashLogActivity. Log juga bisa dibuka kapan
 * saja lewat shortcut "Log crash" (tekan lama ikon Lorong).
 */
public final class CrashLog {
    static final String FILE_NAME = "crash.log";
    static final String STAGE_FILE = "stage.log";
    static final String DOWNLOAD_NAME = "Lorong-crash.log";
    private static final String CHANNEL_ID = "lorong_crash";
    private static final int NOTIF_ID = 9001;
    private static boolean installed = false;

    private CrashLog() {}

    public static synchronized void install(final Context context) {
        if (installed) return;
        installed = true;
        final Context app = context.getApplicationContext();
        final Thread.UncaughtExceptionHandler previous =
                Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            @Override
            public void uncaughtException(Thread thread, Throwable error) {
                try {
                    String text = buildReport(app, thread, error);
                    writeSync(new File(app.getFilesDir(), FILE_NAME), text, true);
                    writeToDownloads(app, text);
                    notifyCrash(app);
                } catch (Throwable ignored) {
                    // Penangkap crash tidak boleh ikut crash.
                }
                if (previous != null) {
                    previous.uncaughtException(thread, error);
                } else {
                    android.os.Process.killProcess(android.os.Process.myPid());
                    System.exit(10);
                }
            }
        });
    }

    /** Penanda tahap start, untuk tahu crash terjadi sebelum/sesudah apa. */
    public static void breadcrumb(Context context, String stage) {
        try {
            String stamp = new SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(new Date());
            writeSync(new File(context.getFilesDir(), STAGE_FILE),
                    stamp + " " + stage + "\n", true);
        } catch (Throwable ignored) {
        }
    }

    public static void clearBreadcrumbs(Context context) {
        try {
            File f = new File(context.getFilesDir(), STAGE_FILE);
            if (f.exists()) f.delete();
        } catch (Throwable ignored) {
        }
    }

    public static String read(Context context) {
        String crash = readFile(new File(context.getFilesDir(), FILE_NAME));
        String stage = readFile(new File(context.getFilesDir(), STAGE_FILE));
        StringBuilder sb = new StringBuilder();
        if (!crash.isEmpty()) sb.append(crash);
        if (!stage.isEmpty()) {
            if (sb.length() > 0) sb.append("\n--- tahap start terakhir ---\n");
            sb.append(stage);
        }
        return sb.toString();
    }

    public static void clear(Context context) {
        try {
            File f = new File(context.getFilesDir(), FILE_NAME);
            if (f.exists()) f.delete();
            clearBreadcrumbs(context);
        } catch (Throwable ignored) {
        }
    }

    private static String buildReport(Context context, Thread thread, Throwable error) {
        StringWriter sw = new StringWriter();
        error.printStackTrace(new PrintWriter(sw));
        String stamp = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date());
        String version = "?";
        try {
            PackageInfo pi = context.getPackageManager()
                    .getPackageInfo(context.getPackageName(), 0);
            long code = Build.VERSION.SDK_INT >= 28
                    ? pi.getLongVersionCode() : pi.versionCode;
            version = pi.versionName + " (" + code + ")";
        } catch (Throwable ignored) {
        }
        return "Lorong crash " + stamp + "\n"
                + "Versi aplikasi: " + version + "\n"
                + "Perangkat: " + Build.MANUFACTURER + " " + Build.MODEL
                + ", Android " + Build.VERSION.RELEASE
                + " (SDK " + Build.VERSION.SDK_INT + ")\n"
                + "Thread: " + thread.getName() + "\n\n"
                + sw + "\n";
    }

    /** Tulis sinkron (flush + fsync) sebelum proses mati. Append, dibatasi 256 KB. */
    private static void writeSync(File file, String text, boolean append) {
        try {
            boolean doAppend = append && file.exists() && file.length() < 256 * 1024;
            FileOutputStream out = new FileOutputStream(file, doAppend);
            try {
                if (doAppend && file.length() > 0) {
                    out.write("\n==== crash berikutnya ====\n".getBytes(StandardCharsets.UTF_8));
                }
                out.write(text.getBytes(StandardCharsets.UTF_8));
                out.flush();
                out.getFD().sync();
            } finally {
                out.close();
            }
        } catch (Throwable ignored) {
        }
    }

    private static String readFile(File file) {
        try {
            if (!file.exists()) return "";
            FileInputStream in = new FileInputStream(file);
            try {
                byte[] buf = new byte[(int) Math.min(file.length(), 512 * 1024)];
                int n = in.read(buf);
                return n > 0 ? new String(buf, 0, n, StandardCharsets.UTF_8) : "";
            } finally {
                in.close();
            }
        } catch (Throwable ignored) {
            return "";
        }
    }

    /**
     * Salin log ke folder Download publik sebagai Lorong-crash.log.
     * API 29+: MediaStore tanpa izin. API 26-28: coba tulis langsung,
     * gagal diam-diam (tidak minta izin storage).
     */
    private static void writeToDownloads(Context context, String text) {
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                ContentResolver resolver = context.getContentResolver();
                Uri collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI;
                Uri existing = null;
                Cursor cursor = null;
                try {
                    cursor = resolver.query(collection,
                            new String[]{MediaStore.Downloads._ID},
                            MediaStore.Downloads.DISPLAY_NAME + "=?",
                            new String[]{DOWNLOAD_NAME}, null);
                    if (cursor != null && cursor.moveToFirst()) {
                        existing = Uri.withAppendedPath(collection,
                                String.valueOf(cursor.getLong(0)));
                    }
                } catch (Throwable ignored) {
                } finally {
                    if (cursor != null) cursor.close();
                }
                Uri target = existing;
                if (target == null) {
                    ContentValues values = new ContentValues();
                    values.put(MediaStore.Downloads.DISPLAY_NAME, DOWNLOAD_NAME);
                    values.put(MediaStore.Downloads.MIME_TYPE, "text/plain");
                    values.put(MediaStore.Downloads.RELATIVE_PATH,
                            Environment.DIRECTORY_DOWNLOADS);
                    target = resolver.insert(collection, values);
                }
                if (target != null) {
                    OutputStream out = resolver.openOutputStream(target, "wt");
                    if (out != null) {
                        try {
                            out.write(text.getBytes(StandardCharsets.UTF_8));
                            out.flush();
                        } finally {
                            out.close();
                        }
                    }
                }
            } else {
                File dir = Environment.getExternalStoragePublicDirectory(
                        Environment.DIRECTORY_DOWNLOADS);
                if (dir != null) writeSync(new File(dir, DOWNLOAD_NAME), text, false);
            }
        } catch (Throwable ignored) {
        }
    }

    private static void notifyCrash(Context context) {
        try {
            NotificationManager nm = (NotificationManager)
                    context.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID, "Log crash Lorong", NotificationManager.IMPORTANCE_HIGH);
            nm.createNotificationChannel(channel);
            Intent intent = new Intent(context, CrashLogActivity.class);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            PendingIntent pending = PendingIntent.getActivity(context, 0, intent,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            Notification notification = new Notification.Builder(context, CHANNEL_ID)
                    .setSmallIcon(android.R.drawable.stat_notify_error)
                    .setContentTitle("Lorong crash")
                    .setContentText("Ketuk untuk lihat log crash")
                    .setStyle(new Notification.BigTextStyle()
                            .bigText("Lorong crash. Ketuk untuk lihat log, lalu Salin/Bagikan. "
                                    + "Log juga tersimpan di Download/" + DOWNLOAD_NAME))
                    .setContentIntent(pending)
                    .setAutoCancel(true)
                    .build();
            nm.notify(NOTIF_ID, notification);
        } catch (Throwable ignored) {
        }
    }

    static void copyToClipboard(Context context, String text) {
        ClipboardManager cm = (ClipboardManager)
                context.getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("Lorong crash log", text));
    }
}
