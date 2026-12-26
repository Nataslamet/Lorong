package com.lorong.vpn;

import android.content.Context;
import android.content.SharedPreferences;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/** Log koneksi sederhana: di memori + tersimpan, bisa disalin dari UI. */
public final class LogBus {
    private static final String PREF = "lorong_log";
    private static final String KEY = "text";
    private static final int MAX_CHARS = 60_000;
    /**
     * Jeda debounce persist. Dulu persist() membangun ulang string
     * sampai 60.000 char + edit SharedPreferences di thread pemanggil
     * (sering UI thread) untuk SETIAP baris log; saat connect/ping
     * beruntun itu kerja berulang yang ikut menyumbang jeda UI
     * (lag halaman Log, v1.3.3). Sekarang ledakan baris digabung
     * jadi satu persist di thread latar. Trade-off: bila proses
     * dibunuh mendadak, baris dalam jendela debounce terakhir
     * (maks ~1,5 detik) bisa belum tersimpan; log di memori dan
     * crash log terpisah tidak terpengaruh.
     */
    private static final long PERSIST_DEBOUNCE_MS = 1_500;
    private static final List<String> LINES = new ArrayList<>();
    private static final ScheduledExecutorService PERSISTER =
            Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "lorong-log-persist");
                t.setDaemon(true);
                return t;
            });
    private static ScheduledFuture<?> pendingPersist;
    private static Context appContext;

    private LogBus() {}

    public static synchronized void init(Context context) {
        appContext = context.getApplicationContext();
        if (LINES.isEmpty()) {
            String saved = prefs().getString(KEY, "");
            if (saved != null && !saved.isEmpty()) {
                for (String line : saved.split("\n")) LINES.add(line);
            }
        }
    }

    public static synchronized void log(String message) {
        String stamp = new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date());
        LINES.add(stamp + "  " + message);
        while (LINES.size() > 400) LINES.remove(0);
        schedulePersist();
    }

    public static synchronized String text() {
        StringBuilder sb = new StringBuilder();
        for (String line : LINES) sb.append(line).append('\n');
        return sb.toString();
    }

    public static synchronized void clear() {
        LINES.clear();
        // Hapus harus langsung tersimpan, tidak menunggu debounce,
        // supaya log lama tidak bangkit lagi setelah restart.
        if (pendingPersist != null) {
            pendingPersist.cancel(false);
            pendingPersist = null;
        }
        persistNow();
    }

    private static SharedPreferences prefs() {
        return appContext.getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    /** Gabungkan ledakan baris jadi satu persist tertunda di latar. */
    private static void schedulePersist() {
        if (appContext == null) return;
        if (pendingPersist != null && !pendingPersist.isDone()) return;
        pendingPersist = PERSISTER.schedule(() -> {
            synchronized (LogBus.class) {
                pendingPersist = null;
                persistNow();
            }
        }, PERSIST_DEBOUNCE_MS, TimeUnit.MILLISECONDS);
    }

    /** Format tersimpan tidak berubah: teks baris dipisah '\n'. */
    private static void persistNow() {
        if (appContext == null) return;
        String text = text();
        if (text.length() > MAX_CHARS) text = text.substring(text.length() - MAX_CHARS);
        prefs().edit().putString(KEY, text).apply();
    }
}
